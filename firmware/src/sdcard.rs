//! Non-blocking SDMMC background worker for Waveshare ESP32-S3-Touch-LCD-1.47.
//! Verified TF slot pins (SDMMC slot 1):
//!   CLK=16, CMD=15, D0=17, D1=18, D2=13, D3=14.
//! Never formats the card; all I/O runs off the display/BLE threads.

use crate::bluetooth::Swiper;
use embedded_graphics::pixelcolor::Rgb565;
use esp_idf_svc::{
    fs::fatfs::Fatfs,
    hal::{
        delay::FreeRtos,
        gpio::{AnyIOPin, Gpio13, Gpio14, Gpio15, Gpio16, Gpio17, Gpio18},
        sd::{
            mmc::{SdMmcHostConfiguration, SdMmcHostDriver, SDMMC1},
            SdCardConfiguration, SdCardDriver,
        },
    },
    io::vfs::MountedFatfs,
};
use std::{
    fs::{self, File, OpenOptions},
    io::{Read, Write},
    path::{Path, PathBuf},
    sync::{
        mpsc::{self, Receiver, SyncSender},
        Arc, Mutex,
    },
};
use waydial_firmware::trip::{
    compress_shot_bmp_to_zlib_rgb565, decode_wallpaper, encode_bmp_172x320, format_csv_line,
    is_safe_shot_name, SdHudInfo, TripStats, TripTracker, PORTRAIT_PIXELS,
};

const ROOT: &str = "/sdcard/motohud";
const STATS_PATH: &str = "/sdcard/motohud/stats.json";
const STATS_TMP: &str = "/sdcard/motohud/stats.tmp";
const TRIPS_DIR: &str = "/sdcard/motohud/trips";
const SHOTS_DIR: &str = "/sdcard/motohud/shots";
const FACES_DIR: &str = "/sdcard/motohud/faces";
const BOOT_LOG: &str = "/sdcard/motohud/boot.log";
const README_PATH: &str = "/sdcard/motohud/README.txt";

pub struct SdPins {
    pub slot: SDMMC1<'static>,
    pub cmd: Gpio15<'static>,
    pub clk: Gpio16<'static>,
    pub d0: Gpio17<'static>,
    pub d1: Gpio18<'static>,
    pub d2: Gpio13<'static>,
    pub d3: Gpio14<'static>,
}

#[derive(Default)]
struct Shared {
    info: SdHudInfo,
    wallpaper: Option<Arc<Vec<Rgb565>>>,
    wallpaper_name: String,
}

pub enum SdCmd {
    Tick {
        now_ms: u64,
        speed_tenths: u16,
        has_speed: bool,
        demo: bool,
        limit_kmh: u8,
        turn: u8,
        dist_m: u32,
        clock_hhmm: [u8; 5],
        street: String,
    },
    SaveScreenshot {
        now_ms: u64,
        pixels: Vec<Rgb565>,
        notify_ble: bool,
    },
    ListForBle,
    DownloadShot(String),
    DeleteShot(String),
    ResetOil,
    ResetTrip,
    CycleFace,
}

#[derive(Clone)]
pub struct SdHandle {
    tx: SyncSender<SdCmd>,
    shared: Arc<Mutex<Shared>>,
}

impl SdHandle {
    pub fn info(&self) -> SdHudInfo {
        self.shared.lock().unwrap().info
    }

    pub fn wallpaper(&self) -> Option<(Arc<Vec<Rgb565>>, String)> {
        let g = self.shared.lock().unwrap();
        g.wallpaper.as_ref().map(|w| (Arc::clone(w), g.wallpaper_name.clone()))
    }

    pub fn send(&self, cmd: SdCmd) {
        let _ = self.tx.try_send(cmd);
    }
}

pub fn start(pins: SdPins, ble: Swiper) -> anyhow::Result<SdHandle> {
    let (tx, rx) = mpsc::sync_channel::<SdCmd>(24);
    let shared = Arc::new(Mutex::new(Shared::default()));
    let worker_shared = Arc::clone(&shared);
    std::thread::Builder::new()
        .name("sd-worker".into())
        .stack_size(16384)
        .spawn(move || worker_loop(pins, rx, worker_shared, ble))?;
    Ok(SdHandle { tx, shared })
}

const PROBE_PATH: &str = "/sdcard/motohud/.probe";
const DMA_CHUNK: usize = 4096;

/// 4 KB buffer guaranteed to reside in ESP32-S3 internal DMA-capable SRAM.
/// Prevents passing external Octal PSRAM pointers (> 4 KB) directly to SDMMC DMA.
struct DmaBuf {
    ptr: *mut u8,
    len: usize,
}

impl DmaBuf {
    fn new(len: usize) -> Self {
        let ptr = unsafe {
            esp_idf_svc::sys::heap_caps_malloc(
                len,
                (esp_idf_svc::sys::MALLOC_CAP_DMA | esp_idf_svc::sys::MALLOC_CAP_INTERNAL) as u32,
            ) as *mut u8
        };
        assert!(!ptr.is_null(), "SD internal DMA buffer allocation failed");
        Self { ptr, len }
    }

    fn as_mut_slice(&mut self) -> &mut [u8] {
        unsafe { core::slice::from_raw_parts_mut(self.ptr, self.len) }
    }
}

impl Drop for DmaBuf {
    fn drop(&mut self) {
        if !self.ptr.is_null() {
            unsafe { esp_idf_svc::sys::heap_caps_free(self.ptr.cast()) };
        }
    }
}

fn dma_write_file(dma: &mut DmaBuf, path: &str, data: &[u8]) -> std::io::Result<()> {
    if let Some(parent) = Path::new(path).parent() {
        let _ = fs::create_dir_all(parent);
    }
    let mut file = File::create(path)?;
    let buf = dma.as_mut_slice();
    for chunk in data.chunks(buf.len()) {
        buf[..chunk.len()].copy_from_slice(chunk);
        file.write_all(&buf[..chunk.len()])?;
    }
    file.flush()?;
    file.sync_all()?;
    Ok(())
}

fn dma_read_file(dma: &mut DmaBuf, path: &str, max_bytes: usize) -> std::io::Result<Vec<u8>> {
    let mut file = File::open(path)?;
    let meta_len = file.metadata().map(|m| m.len() as usize).unwrap_or(0);
    if meta_len > max_bytes {
        return Err(std::io::Error::new(std::io::ErrorKind::InvalidData, "file too large"));
    }
    let mut out = Vec::with_capacity(meta_len.min(max_bytes));
    let buf = dma.as_mut_slice();
    loop {
        let n = file.read(buf)?;
        if n == 0 {
            break;
        }
        if out.len().saturating_add(n) > max_bytes {
            return Err(std::io::Error::new(std::io::ErrorKind::InvalidData, "file exceeds limit"));
        }
        out.extend_from_slice(&buf[..n]);
    }
    Ok(out)
}

fn probe_write(dma: &mut DmaBuf) -> std::io::Result<()> {
    fs::create_dir_all(SHOTS_DIR)?;
    let sample = [0x5Au8; 512];
    dma_write_file(dma, PROBE_PATH, &sample)?;
    let back = dma_read_file(dma, PROBE_PATH, 1024)?;
    let _ = fs::remove_file(PROBE_PATH);
    if back.len() == sample.len() && back[0] == 0x5A && back[511] == 0x5A {
        Ok(())
    } else {
        Err(std::io::Error::new(std::io::ErrorKind::Other, "probe mismatch"))
    }
}

fn errno_byte(err: &std::io::Error) -> u8 {
    err.raw_os_error().unwrap_or(0).clamp(0, 255) as u8
}

fn mount_card(
    pins: SdPins,
    dma: &mut DmaBuf,
) -> Option<(
    MountedFatfs<Fatfs<SdCardDriver<SdMmcHostDriver<'static>>>>,
    u32,
)> {
    // Keep ownership of pins so we can safely drop and retry 4-bit -> 1-bit without formatting.
    let mut pins_opt = Some(pins);
    for attempt in 0..4u8 {
        let host_cfg = SdMmcHostConfiguration::new(); // internal pull-ups enabled
        let mut card_cfg = SdCardConfiguration::new();
        // Conservative clocks ensure rock-solid multi-block writes across all SD cards.
        card_cfg.speed_khz = match attempt {
            0 => 10_000,
            1 => 5_000,
            2 => 10_000,
            _ => 5_000,
        };

        // On first 2 attempts try 4-bit SDMMC; on attempts 2-3 fall back to 1-bit SDMMC.
        let host_res = if attempt < 2 {
            let p = unsafe {
                // Re-acquire pins only after previous failed driver was dropped.
                if let Some(owned) = pins_opt.take() {
                    SdMmcHostDriver::new_4bits(
                        owned.slot,
                        owned.cmd,
                        owned.clk,
                        owned.d0,
                        owned.d1,
                        owned.d2,
                        owned.d3,
                        None::<AnyIOPin<'static>>,
                        None::<AnyIOPin<'static>>,
                        &host_cfg,
                    )
                } else {
                    SdMmcHostDriver::new_4bits(
                        SDMMC1::steal(),
                        Gpio15::steal(),
                        Gpio16::steal(),
                        Gpio17::steal(),
                        Gpio18::steal(),
                        Gpio13::steal(),
                        Gpio14::steal(),
                        None::<AnyIOPin<'static>>,
                        None::<AnyIOPin<'static>>,
                        &host_cfg,
                    )
                }
            };
            p
        } else {
            unsafe {
                SdMmcHostDriver::new_1bit(
                    SDMMC1::steal(),
                    Gpio15::steal(),
                    Gpio16::steal(),
                    Gpio17::steal(),
                    None::<AnyIOPin<'static>>,
                    None::<AnyIOPin<'static>>,
                    &host_cfg,
                )
            }
        };

        let host = match host_res {
            Ok(h) => h,
            Err(e) => {
                log::warn!("SDMMC host attempt {} failed: {e:?}", attempt + 1);
                FreeRtos::delay_ms(200);
                continue;
            }
        };

        let card = match SdCardDriver::new_mmc(host, &card_cfg) {
            Ok(c) => c,
            Err(e) => {
                log::warn!("SD card init attempt {} failed: {e:?}", attempt + 1);
                FreeRtos::delay_ms(200);
                continue;
            }
        };

        let capacity_mb = {
            let raw = card.card();
            let bytes = (raw.csd.capacity.max(0) as u64) * (raw.csd.sector_size.max(0) as u64);
            (bytes / (1024 * 1024)).min(u32::MAX as u64) as u32
        };

        let fatfs = match Fatfs::new_sdcard(0, card) {
            Ok(f) => f,
            Err(e) => {
                log::warn!("Fatfs register failed: {e:?}");
                FreeRtos::delay_ms(200);
                continue;
            }
        };

        match MountedFatfs::mount(fatfs, "/sdcard", 6) {
            Ok(mounted) => {
                let width = if attempt < 2 { 4 } else { 1 };
                match probe_write(dma) {
                    Ok(()) => {
                        log::info!(
                            "SD card mounted & write-verified at /sdcard ({} MB, {}-bit, {} kHz)",
                            capacity_mb,
                            width,
                            card_cfg.speed_khz
                        );
                        return Some((mounted, capacity_mb));
                    }
                    Err(e) => {
                        log::warn!(
                            "SD write probe failed on {}-bit {} kHz: {e} (os_err={:?})",
                            width,
                            card_cfg.speed_khz,
                            e.raw_os_error()
                        );
                        if attempt < 3 {
                            drop(mounted);
                            FreeRtos::delay_ms(200);
                            continue;
                        }
                        log::warn!("Keeping SD mounted read-only after final probe failure");
                        return Some((mounted, capacity_mb));
                    }
                }
            }
            Err(e) => {
                log::warn!("VFS FAT mount attempt {} failed: {e:?}", attempt + 1);
                FreeRtos::delay_ms(200);
            }
        }
    }
    log::info!("No FAT32 SD card mounted on LCD147 TF slot");
    None
}

fn ensure_dirs(dma: &mut DmaBuf) {
    for dir in [ROOT, TRIPS_DIR, SHOTS_DIR, FACES_DIR] {
        if let Err(e) = fs::create_dir_all(dir) {
            log::warn!("SD create_dir_all({dir}) failed: {e}");
        }
    }
    if !Path::new(README_PATH).exists() {
        let _ = dma_write_file(
            dma,
            README_PATH,
            b"MotoHUD ESP32-S3 SD Card Storage\r\n\
             ================================\r\n\
             - stats.json : ODO tong, ky bao duong nhot, toc do max.\r\n\
             - trips/     : Hop den hanh trinh tu dong ghi file CSV moi chuyen di.\r\n\
             - shots/     : Anh chup man hinh HUD (.bmp 172x320).\r\n\
             - faces/     : Chep anh .bmp (24-bit) hoac .rgb565 (172x320) vao day\r\n\
                            de doi lam anh nen mat dong ho tren ESP32-S3.\r\n",
        );
    }
}

fn scan_faces() -> Vec<PathBuf> {
    let mut files = Vec::new();
    if let Ok(entries) = fs::read_dir(FACES_DIR) {
        for entry in entries.flatten() {
            let path = entry.path();
            if !path.is_file() {
                continue;
            }
            let ok = path
                .extension()
                .and_then(|e| e.to_str())
                .map(|e| {
                    let low = e.to_ascii_lowercase();
                    low == "bmp" || low == "rgb565" || low == "raw"
                })
                .unwrap_or(false);
            if ok {
                files.push(path);
                if files.len() >= 32 {
                    break;
                }
            }
        }
    }
    files.sort();
    files
}

fn load_stats(dma: &mut DmaBuf) -> TripStats {
    dma_read_file(dma, STATS_PATH, 16 * 1024)
        .ok()
        .and_then(|b| String::from_utf8(b).ok())
        .and_then(|s| TripStats::from_json(&s))
        .unwrap_or_default()
}

fn save_stats(dma: &mut DmaBuf, stats: &TripStats) {
    let payload = stats.to_json();
    if dma_write_file(dma, STATS_TMP, payload.as_bytes()).is_ok() {
        let _ = fs::rename(STATS_TMP, STATS_PATH);
    }
}

fn append_boot_log(sd_mb: u32, trips: u32, odo_m: u64) {
    if let Ok(meta) = fs::metadata(BOOT_LOG) {
        if meta.len() > 65_536 {
            let _ = fs::remove_file(BOOT_LOG);
        }
    }
    if let Ok(mut f) = OpenOptions::new().create(true).append(true).open(BOOT_LOG) {
        let _ = writeln!(f, "boot sd_mb={sd_mb} trips={trips} odo_m={odo_m}");
    }
}

fn scan_shots() -> Vec<String> {
    let mut names = Vec::new();
    if let Ok(entries) = fs::read_dir(SHOTS_DIR) {
        for entry in entries.flatten() {
            let path = entry.path();
            if !path.is_file() {
                continue;
            }
            if let Some(name) = path.file_name().and_then(|s| s.to_str()) {
                if is_safe_shot_name(name) {
                    names.push(name.to_owned());
                }
            }
        }
    }
    // Newest screenshots first (e.g. shot_0012.bmp before shot_0011.bmp).
    names.sort_by(|a, b| b.cmp(a));
    names.truncate(40);
    names
}

fn build_ble_list_json(sd_ready: bool, sd_total_mb: u32, face_count: u16, tracker: &TripTracker) -> Vec<u8> {
    let shots = if sd_ready { scan_shots() } else { Vec::new() };
    serde_json::json!({
        "ready": sd_ready,
        "mb": sd_total_mb,
        "odo": tracker.stats.odometer_m,
        "oil": tracker.stats.oil_remaining_km(),
        "trips": tracker.stats.trips_count,
        "best": tracker.stats.best_kmh.max(tracker.trip_max_kmh),
        "faces": face_count,
        "shots": shots,
    })
    .to_string()
    .into_bytes()
}

fn worker_loop(pins: SdPins, rx: Receiver<SdCmd>, shared: Arc<Mutex<Shared>>, ble: Swiper) {
    // Give display & BLE 350 ms head-start on power rails before probing SDMMC.
    FreeRtos::delay_ms(350);

    let mut dma = DmaBuf::new(DMA_CHUNK);
    let mounted = mount_card(pins, &mut dma);
    let sd_ready = mounted.is_some();
    let sd_total_mb = mounted.as_ref().map_or(0, |(_, mb)| *mb);

    let mut tracker = if sd_ready {
        ensure_dirs(&mut dma);
        let stats = load_stats(&mut dma);
        append_boot_log(sd_total_mb, stats.trips_count, stats.odometer_m);
        TripTracker::new(stats)
    } else {
        TripTracker::default()
    };

    let face_files = if sd_ready { scan_faces() } else { Vec::new() };
    let face_count = face_files.len().min(u16::MAX as usize) as u16;
    let mut active_face: u16 = 0; // 0 = built-in dials, 1..=face_count = SD wallpaper
    let mut shot_flash_until: u64 = 0;
    let mut current_csv: Option<PathBuf> = None;
    let mut csv_buf = String::with_capacity(512);
    let mut csv_lines = 0usize;
    let mut last_shot_cache: Option<(String, Vec<u8>)> = None;

    let publish = |tracker: &TripTracker, active_face: u16, flash_until: u64| {
        shared.lock().unwrap().info =
            tracker.snapshot(sd_ready, sd_total_mb, face_count, active_face, flash_until);
    };
    publish(&tracker, active_face, shot_flash_until);

    for cmd in rx {
        match cmd {
            SdCmd::Tick {
                now_ms,
                speed_tenths,
                has_speed,
                demo,
                limit_kmh,
                turn,
                dist_m,
                clock_hhmm,
                street,
            } => {
                let act = tracker.tick(now_ms, speed_tenths, has_speed, demo);
                if sd_ready {
                    if act.start_ride {
                        let path = PathBuf::from(format!(
                            "{TRIPS_DIR}/ride_{:06}.csv",
                            tracker.stats.trips_count
                        ));
                        let _ = fs::write(
                            &path,
                            "elapsed_s,clock,speed_kmh,limit_kmh,turn,dist_m,trip_m,street\n",
                        );
                        current_csv = Some(path);
                        csv_buf.clear();
                        csv_lines = 0;
                    }
                    if act.log_csv {
                        if let Some(path) = &current_csv {
                            let clock_str = std::str::from_utf8(&clock_hhmm).unwrap_or("--:--");
                            let kmh = (speed_tenths + 5) / 10;
                            csv_buf.push_str(&format_csv_line(
                                tracker.trip_sec,
                                clock_str,
                                kmh,
                                limit_kmh,
                                turn,
                                dist_m,
                                tracker.trip_m,
                                &street,
                            ));
                            csv_lines += 1;
                            if csv_lines >= 5 || csv_buf.len() >= 384 {
                                if let Ok(mut f) =
                                    OpenOptions::new().create(true).append(true).open(path)
                                {
                                    let _ = f.write_all(csv_buf.as_bytes());
                                }
                                csv_buf.clear();
                                csv_lines = 0;
                            }
                        }
                    }
                    if act.save_stats {
                        if !csv_buf.is_empty() {
                            if let Some(path) = &current_csv {
                                if let Ok(mut f) =
                                    OpenOptions::new().create(true).append(true).open(path)
                                {
                                    let _ = f.write_all(csv_buf.as_bytes());
                                }
                            }
                            csv_buf.clear();
                            csv_lines = 0;
                        }
                        save_stats(&mut dma, &tracker.stats);
                    }
                }
                publish(&tracker, active_face, shot_flash_until);
            }
            SdCmd::SaveScreenshot { now_ms, pixels, notify_ble } => {
                let mut saved = false;
                let mut last_err_no = 0u8;
                if sd_ready && pixels.len() >= PORTRAIT_PIXELS {
                    if let Some(bmp) = encode_bmp_172x320(&pixels) {
                        // Pick next unused 8.3-compatible filename (shot0001.bmp) so reboots never collide.
                        let mut num = tracker.stats.shots_count.saturating_add(1);
                        let mut name = format!("shot{num:04}.bmp");
                        let mut path = format!("{SHOTS_DIR}/{name}");
                        for _ in 0..1000 {
                            if !Path::new(&path).exists() {
                                break;
                            }
                            num = num.saturating_add(1);
                            name = format!("shot{num:04}.bmp");
                            path = format!("{SHOTS_DIR}/{name}");
                        }
                        match dma_write_file(&mut dma, &path, &bmp) {
                            Ok(()) => {
                                tracker.stats.shots_count = num;
                                log::info!("Saved HUD screenshot via DMA: {path} ({} bytes)", bmp.len());
                                save_stats(&mut dma, &tracker.stats);
                                shot_flash_until = now_ms + 2400;
                                saved = true;
                                if let Some(z) = compress_shot_bmp_to_zlib_rgb565(&bmp) {
                                    last_shot_cache = Some((name, z));
                                }
                            }
                            Err(e) => {
                                last_err_no = errno_byte(&e);
                                log::warn!(
                                    "SaveScreenshot DMA write failed path={path}: {e} (os_err={:?})",
                                    e.raw_os_error()
                                );
                            }
                        }
                    }
                }
                publish(&tracker, active_face, shot_flash_until);
                if notify_ble {
                    if !sd_ready {
                        ble.send_sd_notice_err(1, 0);
                    } else if saved {
                        ble.send_sd_notice_err(4, 0);
                        ble.send_sd_reply(0x60, build_ble_list_json(sd_ready, sd_total_mb, face_count, &tracker));
                    } else {
                        ble.send_sd_notice_err(3, last_err_no);
                    }
                }
            }
            SdCmd::ListForBle => {
                ble.send_sd_reply(0x60, build_ble_list_json(sd_ready, sd_total_mb, face_count, &tracker));
            }
            SdCmd::DownloadShot(name) => {
                if !sd_ready {
                    ble.send_sd_notice_err(1, 0);
                    continue;
                }
                if !is_safe_shot_name(&name) {
                    ble.send_sd_notice_err(2, 0);
                    continue;
                }
                if let Some((cached_name, cached_zlib)) = &last_shot_cache {
                    if cached_name == &name {
                        log::info!("Sending cached SD shot {name} compressed={} bytes", cached_zlib.len());
                        ble.send_sd_reply(0x61, cached_zlib.clone());
                        continue;
                    }
                }
                let path = format!("{SHOTS_DIR}/{name}");
                match dma_read_file(&mut dma, &path, 512 * 1024) {
                    Ok(bmp) => match compress_shot_bmp_to_zlib_rgb565(&bmp) {
                        Some(zlib_rgb565) => {
                            log::info!("Sending SD shot {name} compressed={} bytes", zlib_rgb565.len());
                            last_shot_cache = Some((name, zlib_rgb565.clone()));
                            ble.send_sd_reply(0x61, zlib_rgb565);
                        }
                        None => {
                            log::warn!("SD shot invalid BMP: {path} ({} bytes)", bmp.len());
                            ble.send_sd_notice_err(2, 22);
                        }
                    },
                    Err(e) => {
                        let code = errno_byte(&e);
                        log::warn!("SD shot DMA read failed {path}: {e} (os_err={:?})", e.raw_os_error());
                        ble.send_sd_notice_err(2, code);
                    }
                }
            }
            SdCmd::DeleteShot(name) => {
                if !sd_ready {
                    ble.send_sd_notice_err(1, 0);
                    continue;
                }
                if is_safe_shot_name(&name) {
                    let path = format!("{SHOTS_DIR}/{name}");
                    let _ = fs::remove_file(&path);
                    if last_shot_cache.as_ref().is_some_and(|(n, _)| n == &name) {
                        last_shot_cache = None;
                    }
                    log::info!("Deleted SD shot: {path}");
                }
                ble.send_sd_reply(0x60, build_ble_list_json(sd_ready, sd_total_mb, face_count, &tracker));
            }
            SdCmd::ResetOil => {
                tracker.reset_oil();
                if sd_ready {
                    save_stats(&mut dma, &tracker.stats);
                }
                publish(&tracker, active_face, shot_flash_until);
            }
            SdCmd::ResetTrip => {
                tracker.reset_trip();
                current_csv = None;
                csv_buf.clear();
                csv_lines = 0;
                publish(&tracker, active_face, shot_flash_until);
            }
            SdCmd::CycleFace => {
                if face_count == 0 {
                    active_face = 0;
                    let mut g = shared.lock().unwrap();
                    g.wallpaper = None;
                    g.wallpaper_name.clear();
                    g.info = tracker.snapshot(sd_ready, sd_total_mb, 0, 0, shot_flash_until);
                    continue;
                }
                active_face = (active_face + 1) % (face_count + 1);
                if active_face == 0 {
                    let mut g = shared.lock().unwrap();
                    g.wallpaper = None;
                    g.wallpaper_name.clear();
                    g.info =
                        tracker.snapshot(sd_ready, sd_total_mb, face_count, 0, shot_flash_until);
                } else {
                    let path = &face_files[(active_face - 1) as usize];
                    let name = path
                        .file_stem()
                        .and_then(|s| s.to_str())
                        .unwrap_or("SD")
                        .to_string();
                    let loaded = dma_read_file(&mut dma, &path.to_string_lossy(), 4 * 1024 * 1024)
                        .ok()
                        .and_then(|b| decode_wallpaper(&b))
                        .map(Arc::new);
                    let mut g = shared.lock().unwrap();
                    if loaded.is_some() {
                        g.wallpaper = loaded;
                        g.wallpaper_name = name;
                    } else {
                        log::warn!("Skipping unreadable SD wallpaper: {:?}", path);
                        active_face = 0;
                        g.wallpaper = None;
                        g.wallpaper_name.clear();
                    }
                    g.info = tracker.snapshot(
                        sd_ready,
                        sd_total_mb,
                        face_count,
                        active_face,
                        shot_flash_until,
                    );
                }
            }
        }
    }
    drop(mounted);
}
