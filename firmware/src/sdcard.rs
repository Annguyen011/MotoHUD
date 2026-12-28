//! Non-blocking SDMMC background worker for Waveshare ESP32-S3-Touch-LCD-1.47.
//! Verified TF slot pins (SDMMC slot 1):
//!   CLK=16, CMD=15, D0=17, D1=18, D2=13, D3=14.
//! Uses ESP-IDF's direct `esp_vfs_fat_sdmmc_mount` + POSIX VFS `sys::` calls
//! (never formats the card; all I/O streams through a 4 KB internal DMA SRAM buffer).

use crate::bluetooth::Swiper;
use core::ffi::{c_char, c_int};
use embedded_graphics::pixelcolor::Rgb565;
use esp_idf_svc::{
    hal::{
        delay::FreeRtos,
        gpio::{Gpio13, Gpio14, Gpio15, Gpio16, Gpio17, Gpio18},
        sd::mmc::SDMMC1,
    },
    sys,
};
use std::{
    ffi::{CStr, CString},
    path::PathBuf,
    sync::{
        mpsc::{self, Receiver, SyncSender},
        Arc, Mutex,
    },
    time::{Duration, Instant},
};
use waydial_firmware::trip::{
    compress_pixels_to_zlib_rgb565, compress_shot_bmp_to_zlib_rgb565, decode_wallpaper,
    encode_bmp_172x320, format_csv_line, is_safe_shot_name, SdHudInfo, TripStats, TripTracker,
    PORTRAIT_PIXELS,
};

const SD_BASE: &str = "/sdcard";
const ROOT: &str = "/sdcard/motohud";
const STATS_PATH: &str = "/sdcard/motohud/stats.json";
const STATS_TMP: &str = "/sdcard/motohud/stats.tmp";
const TRIPS_DIR: &str = "/sdcard/motohud/trips";
const SHOTS_DIR: &str = "/sdcard/motohud/shots";
const FACES_DIR: &str = "/sdcard/motohud/faces";
const BOOT_LOG: &str = "/sdcard/motohud/boot.log";
const README_PATH: &str = "/sdcard/motohud/README.txt";
const PROBE_SUB_PATH: &str = "/sdcard/motohud/probe.tmp";
const PROBE_ROOT_PATH: &str = "/sdcard/probe.tmp";

/// Holds exclusive ownership of SDMMC1 and TF slot GPIO pins (13..=18)
/// for the lifetime of the SD worker while ESP-IDF's native C SDMMC driver runs.
#[allow(dead_code)]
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
        .stack_size(24576)
        .spawn(move || worker_loop(pins, rx, worker_shared, ble))?;
    Ok(SdHandle { tx, shared })
}

const MOUNT_BASE_CSTR: &[u8] = b"/sdcard\0";
const DMA_CHUNK: usize = 4096;

// Exact ESP-IDF v5.5.3 SDMMC bitflags (defined as BIT(n) C macros in sd_protocol_types.h / sdmmc_host.h).
const SDMMC_HOST_FLAG_1BIT: u32 = 1 << 0;
const SDMMC_HOST_FLAG_4BIT: u32 = 1 << 1;
const SDMMC_HOST_FLAG_8BIT: u32 = 1 << 2;
const SDMMC_HOST_FLAG_DDR: u32 = 1 << 4;
const SDMMC_HOST_FLAG_DEINIT_ARG: u32 = 1 << 5;
const SDMMC_SLOT_FLAG_INTERNAL_PULLUP: u32 = 1 << 0;

/// 4 KB buffer guaranteed to reside in ESP32-S3 internal DMA-capable SRAM.
/// Keeps multi-block SDMMC reads/writes on the fast DMA path without PSRAM bouncing.
struct DmaBuf {
    ptr: *mut u8,
    len: usize,
}

impl DmaBuf {
    fn new(len: usize) -> Self {
        let ptr = unsafe {
            sys::heap_caps_malloc(
                len,
                (sys::MALLOC_CAP_DMA | sys::MALLOC_CAP_INTERNAL) as u32,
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
            unsafe { sys::heap_caps_free(self.ptr.cast()) };
        }
    }
}

/// RAII handle for a FAT32 SD card mounted via ESP-IDF's `esp_vfs_fat_sdmmc_mount`.
struct MountedSd {
    card: *mut sys::sdmmc_card_t,
    capacity_mb: u32,
}

impl Drop for MountedSd {
    fn drop(&mut self) {
        if !self.card.is_null() {
            unsafe {
                let _ = sys::esp_vfs_fat_sdcard_unmount(
                    MOUNT_BASE_CSTR.as_ptr().cast(),
                    self.card,
                );
            }
            self.card = core::ptr::null_mut();
        }
    }
}

fn c_path(path: &str) -> std::io::Result<CString> {
    CString::new(path).map_err(|_| std::io::Error::new(std::io::ErrorKind::InvalidInput, "bad path"))
}

fn c_mkdir_one(path: &str) -> std::io::Result<()> {
    let cp = c_path(path)?;
    let rc = unsafe { sys::mkdir(cp.as_ptr(), 0o777) };
    if rc == 0 {
        return Ok(());
    }
    let err = std::io::Error::last_os_error();
    if err.raw_os_error() == Some(sys::EEXIST as i32) {
        return Ok(());
    }
    Err(err)
}

fn ensure_sd_tree() -> std::io::Result<()> {
    c_mkdir_one(ROOT)?;
    let _ = c_mkdir_one(TRIPS_DIR);
    let _ = c_mkdir_one(FACES_DIR);
    c_mkdir_one(SHOTS_DIR)
}

fn c_stat_size(path: &str) -> Option<usize> {
    let cp = CString::new(path).ok()?;
    let mut st: sys::stat = unsafe { core::mem::zeroed() };
    if unsafe { sys::stat(cp.as_ptr(), &mut st) } == 0 {
        Some(st.st_size.max(0) as usize)
    } else {
        None
    }
}

fn c_exists(path: &str) -> bool {
    c_stat_size(path).is_some()
}

fn c_unlink(path: &str) {
    if let Ok(cp) = CString::new(path) {
        unsafe {
            let _ = sys::unlink(cp.as_ptr());
        }
    }
}

fn c_rename(src: &str, dst: &str) {
    if let (Ok(cs), Ok(cd)) = (CString::new(src), CString::new(dst)) {
        unsafe {
            let _ = sys::unlink(cd.as_ptr());
            let _ = sys::rename(cs.as_ptr(), cd.as_ptr());
        }
    }
}

fn c_list_dir(dir: &str) -> Vec<String> {
    let mut names = Vec::new();
    let Ok(cp) = CString::new(dir) else {
        return names;
    };
    let dp = unsafe { sys::opendir(cp.as_ptr()) };
    if dp.is_null() {
        return names;
    }
    loop {
        let ent = unsafe { sys::readdir(dp) };
        if ent.is_null() {
            break;
        }
        let raw = unsafe { CStr::from_ptr((*ent).d_name.as_ptr() as *const c_char) };
        if let Ok(name) = raw.to_str() {
            if name != "." && name != ".." {
                names.push(name.to_owned());
            }
        }
    }
    unsafe {
        let _ = sys::closedir(dp);
    }
    names
}

fn dma_write_fd(dma: &mut DmaBuf, fd: c_int, data: &[u8]) -> std::io::Result<()> {
    let buf = dma.as_mut_slice();
    for chunk in data.chunks(buf.len()) {
        buf[..chunk.len()].copy_from_slice(chunk);
        let mut off = 0usize;
        while off < chunk.len() {
            let n = unsafe {
                sys::write(fd, buf.as_ptr().add(off).cast(), chunk.len() - off)
            };
            if n <= 0 {
                return Err(std::io::Error::last_os_error());
            }
            off += n as usize;
        }
    }
    Ok(())
}

fn dma_write_file(dma: &mut DmaBuf, path: &str, data: &[u8]) -> std::io::Result<()> {
    let cp = c_path(path)?;
    let flags = (sys::O_WRONLY | sys::O_CREAT | sys::O_TRUNC) as c_int;
    let fd = unsafe { sys::open(cp.as_ptr(), flags, 0o666 as c_int) };
    if fd < 0 {
        return Err(std::io::Error::last_os_error());
    }
    let res = dma_write_fd(dma, fd, data);
    unsafe {
        let _ = sys::fsync(fd);
        let _ = sys::close(fd);
    }
    res
}

fn dma_append_file(dma: &mut DmaBuf, path: &str, data: &[u8]) -> std::io::Result<()> {
    let cp = c_path(path)?;
    let flags = (sys::O_WRONLY | sys::O_CREAT | sys::O_APPEND) as c_int;
    let fd = unsafe { sys::open(cp.as_ptr(), flags, 0o666 as c_int) };
    if fd < 0 {
        return Err(std::io::Error::last_os_error());
    }
    let res = dma_write_fd(dma, fd, data);
    unsafe {
        let _ = sys::close(fd);
    }
    res
}

fn dma_read_file(dma: &mut DmaBuf, path: &str, max_bytes: usize) -> std::io::Result<Vec<u8>> {
    let cp = c_path(path)?;
    let fd = unsafe { sys::open(cp.as_ptr(), sys::O_RDONLY as c_int, 0 as c_int) };
    if fd < 0 {
        return Err(std::io::Error::last_os_error());
    }
    let hint = c_stat_size(path).unwrap_or(0);
    if hint > max_bytes {
        unsafe { let _ = sys::close(fd); }
        return Err(std::io::Error::new(std::io::ErrorKind::InvalidData, "file too large"));
    }
    let mut out = Vec::with_capacity(hint.min(max_bytes));
    let buf = dma.as_mut_slice();
    loop {
        let n = unsafe { sys::read(fd, buf.as_mut_ptr().cast(), buf.len()) };
        if n < 0 {
            let err = std::io::Error::last_os_error();
            unsafe { let _ = sys::close(fd); }
            return Err(err);
        }
        if n == 0 {
            break;
        }
        let got = n as usize;
        if out.len().saturating_add(got) > max_bytes {
            unsafe { let _ = sys::close(fd); }
            return Err(std::io::Error::new(std::io::ErrorKind::InvalidData, "file exceeds limit"));
        }
        out.extend_from_slice(&buf[..got]);
    }
    unsafe { let _ = sys::close(fd); }
    Ok(out)
}

fn probe_one(dma: &mut DmaBuf, path: &str) -> std::io::Result<()> {
    let sample = [0x5Au8; 512];
    dma_write_file(dma, path, &sample)?;
    let back = dma_read_file(dma, path, 1024)?;
    c_unlink(path);
    if back.len() == sample.len() && back[0] == 0x5A && back[511] == 0x5A {
        Ok(())
    } else {
        Err(std::io::Error::new(std::io::ErrorKind::Other, "probe mismatch"))
    }
}

fn probe_write(dma: &mut DmaBuf) -> std::io::Result<()> {
    if ensure_sd_tree().is_ok() && probe_one(dma, PROBE_SUB_PATH).is_ok() {
        return Ok(());
    }
    // Fallback: verify root directory write even if a conflicting entry exists for /motohud.
    probe_one(dma, PROBE_ROOT_PATH)
}

fn errno_byte(err: &std::io::Error) -> u8 {
    err.raw_os_error().unwrap_or(0).clamp(0, 255) as u8
}

fn build_host_config(width: u8, max_freq_khz: i32) -> sys::sdmmc_host_t {
    let flags = if width == 4 {
        SDMMC_HOST_FLAG_8BIT
            | SDMMC_HOST_FLAG_4BIT
            | SDMMC_HOST_FLAG_1BIT
            | SDMMC_HOST_FLAG_DDR
            | SDMMC_HOST_FLAG_DEINIT_ARG
    } else {
        SDMMC_HOST_FLAG_1BIT | SDMMC_HOST_FLAG_DEINIT_ARG
    };
    sys::sdmmc_host_t {
        flags,
        slot: sys::SDMMC_HOST_SLOT_1 as i32,
        max_freq_khz,
        io_voltage: 3.3,
        driver_strength: sys::sdmmc_driver_strength_t_SDMMC_DRIVER_STRENGTH_B,
        current_limit: sys::sdmmc_current_limit_t_SDMMC_CURRENT_LIMIT_200MA,
        init: Some(sys::sdmmc_host_init),
        set_bus_width: Some(sys::sdmmc_host_set_bus_width),
        get_bus_width: Some(sys::sdmmc_host_get_slot_width),
        set_bus_ddr_mode: Some(sys::sdmmc_host_set_bus_ddr_mode),
        set_card_clk: Some(sys::sdmmc_host_set_card_clk),
        set_cclk_always_on: Some(sys::sdmmc_host_set_cclk_always_on),
        do_transaction: Some(sys::sdmmc_host_do_transaction),
        __bindgen_anon_1: sys::sdmmc_host_t__bindgen_ty_1 {
            deinit_p: Some(sys::sdmmc_host_deinit_slot),
        },
        io_int_enable: Some(sys::sdmmc_host_io_int_enable),
        io_int_wait: Some(sys::sdmmc_host_io_int_wait),
        command_timeout_ms: 0,
        get_real_freq: Some(sys::sdmmc_host_get_real_freq),
        input_delay_phase: sys::sdmmc_delay_phase_t_SDMMC_DELAY_PHASE_0,
        set_input_delay: Some(sys::sdmmc_host_set_input_delay),
        dma_aligned_buffer: core::ptr::null_mut(),
        pwr_ctrl_handle: core::ptr::null_mut(),
        get_dma_info: None,
        check_buffer_alignment: Some(sys::sdmmc_host_check_buffer_alignment),
        is_slot_set_to_uhs1: Some(sys::sdmmc_host_is_slot_set_to_uhs1),
    }
}

fn build_slot_config(width: u8) -> sys::sdmmc_slot_config_t {
    let nc = sys::gpio_num_t_GPIO_NUM_NC;
    sys::sdmmc_slot_config_t {
        clk: 16,
        cmd: 15,
        d0: 17,
        d1: if width == 4 { 18 } else { nc },
        d2: if width == 4 { 13 } else { nc },
        d3: if width == 4 { 14 } else { nc },
        d4: nc,
        d5: nc,
        d6: nc,
        d7: nc,
        __bindgen_anon_1: sys::sdmmc_slot_config_t__bindgen_ty_1 { cd: nc },
        __bindgen_anon_2: sys::sdmmc_slot_config_t__bindgen_ty_2 { wp: nc },
        width,
        flags: SDMMC_SLOT_FLAG_INTERNAL_PULLUP,
    }
}

fn mount_card(dma: &mut DmaBuf) -> Option<MountedSd> {
    let mount_cfg = sys::esp_vfs_fat_mount_config_t {
        format_if_mount_failed: false, // Never format the user's MicroSD card.
        max_files: 6,
        allocation_unit_size: 0,
        disk_status_check_enable: false,
        use_one_fat: false,
    };

    const ATTEMPTS: [(u8, i32); 4] = [
        (4, 20_000),
        (4, 10_000),
        (1, 20_000),
        (1, 10_000),
    ];

    for (idx, &(width, freq_khz)) in ATTEMPTS.iter().enumerate() {
        let host = build_host_config(width, freq_khz);
        let slot = build_slot_config(width);
        let mut card: *mut sys::sdmmc_card_t = core::ptr::null_mut();

        let err = unsafe {
            sys::esp_vfs_fat_sdmmc_mount(
                MOUNT_BASE_CSTR.as_ptr().cast(),
                &host,
                (&slot as *const sys::sdmmc_slot_config_t).cast(),
                &mount_cfg,
                &mut card,
            )
        };

        if err != sys::ESP_OK || card.is_null() {
            log::warn!(
                "esp_vfs_fat_sdmmc_mount attempt {}/4 ({}-bit {} kHz) failed: err=0x{:x}",
                idx + 1,
                width,
                freq_khz,
                err
            );
            FreeRtos::delay_ms(200);
            continue;
        }

        let capacity_mb = unsafe {
            let csd = &(*card).csd;
            let bytes = (csd.capacity.max(0) as u64) * (csd.sector_size.max(0) as u64);
            (bytes / (1024 * 1024)).min(u32::MAX as u64) as u32
        };
        let mounted = MountedSd { card, capacity_mb };

        match probe_write(dma) {
            Ok(()) => {
                log::info!(
                    "SD card mounted & write-verified at /sdcard ({} MB, {}-bit, {} kHz)",
                    capacity_mb,
                    width,
                    freq_khz
                );
                return Some(mounted);
            }
            Err(e) => {
                log::warn!(
                    "SD write probe failed on {}-bit {} kHz: {e} (os_err={:?})",
                    width,
                    freq_khz,
                    e.raw_os_error()
                );
                if idx + 1 < ATTEMPTS.len() {
                    drop(mounted);
                    FreeRtos::delay_ms(200);
                    continue;
                }
                log::warn!("Keeping SD mounted read-only after final probe failure");
                return Some(mounted);
            }
        }
    }

    log::info!("No FAT32 SD card mounted on LCD147 TF slot");
    None
}

fn ensure_dirs(dma: &mut DmaBuf) {
    if let Err(e) = ensure_sd_tree() {
        log::warn!("SD ensure_sd_tree failed: {e} (os_err={:?})", e.raw_os_error());
        return;
    }
    if !c_exists(README_PATH) {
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
    for name in c_list_dir(FACES_DIR) {
        let low = name.to_ascii_lowercase();
        if low.ends_with(".bmp") || low.ends_with(".rgb565") || low.ends_with(".raw") {
            files.push(PathBuf::from(format!("{FACES_DIR}/{name}")));
            if files.len() >= 32 {
                break;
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
    let _ = c_mkdir_one(ROOT);
    if dma_write_file(dma, STATS_TMP, payload.as_bytes()).is_ok() {
        c_rename(STATS_TMP, STATS_PATH);
    }
}

fn append_boot_log(dma: &mut DmaBuf, sd_mb: u32, trips: u32, odo_m: u64) {
    if c_stat_size(BOOT_LOG).is_some_and(|len| len > 65_536) {
        c_unlink(BOOT_LOG);
    }
    let line = format!("boot sd_mb={sd_mb} trips={trips} odo_m={odo_m}\n");
    let _ = dma_append_file(dma, BOOT_LOG, line.as_bytes());
}

fn scan_shots() -> Vec<String> {
    let mut names = Vec::new();
    for name in c_list_dir(SHOTS_DIR) {
        if is_safe_shot_name(&name) && !names.iter().any(|n| n == &name) {
            names.push(name);
        }
    }
    // Also check root fallback `/sdcard/shot*.bmp` in case `/motohud/shots` could not be created.
    for name in c_list_dir(SD_BASE) {
        let low = name.to_ascii_lowercase();
        if low.starts_with("shot") && is_safe_shot_name(&name) && !names.iter().any(|n| n == &name)
        {
            names.push(name);
        }
    }
    // Newest screenshots first (e.g. shot0012.bmp before shot0011.bmp).
    names.sort_by(|a, b| b.cmp(a));
    names.truncate(40);
    names
}

fn resolve_shot_path(name: &str) -> String {
    let primary = format!("{SHOTS_DIR}/{name}");
    if c_exists(&primary) {
        return primary;
    }
    let fallback = format!("{SD_BASE}/{name}");
    if c_exists(&fallback) {
        return fallback;
    }
    primary
}

fn build_ble_list_json(
    sd_ready: bool,
    sd_total_mb: u32,
    face_count: u16,
    tracker: &TripTracker,
) -> Vec<u8> {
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

fn worker_loop(_pins: SdPins, rx: Receiver<SdCmd>, shared: Arc<Mutex<Shared>>, ble: Swiper) {
    // Give display & BLE 350 ms head-start on power rails before probing SDMMC.
    FreeRtos::delay_ms(350);

    let mut dma = DmaBuf::new(DMA_CHUNK);
    let mut mounted = mount_card(&mut dma);
    let mut last_mount_try = Instant::now();
    let mut sd_ready = mounted.is_some();
    let mut sd_total_mb = mounted.as_ref().map_or(0, |m| m.capacity_mb);

    let mut tracker = if sd_ready {
        ensure_dirs(&mut dma);
        let stats = load_stats(&mut dma);
        append_boot_log(&mut dma, sd_total_mb, stats.trips_count, stats.odometer_m);
        TripTracker::new(stats)
    } else {
        TripTracker::default()
    };

    let mut face_files = if sd_ready { scan_faces() } else { Vec::new() };
    let mut face_count = face_files.len().min(u16::MAX as usize) as u16;
    let mut active_face: u16 = 0; // 0 = built-in dials, 1..=face_count = SD wallpaper
    let mut shot_flash_until: u64 = 0;
    let mut current_csv: Option<String> = None;
    let mut csv_buf = String::with_capacity(512);
    let mut csv_lines = 0usize;
    let mut last_shot_cache: Option<(String, Vec<u8>)> = None;

    let publish = |sd_ready: bool,
                   sd_total_mb: u32,
                   face_count: u16,
                   tracker: &TripTracker,
                   active_face: u16,
                   flash_until: u64| {
        shared.lock().unwrap().info =
            tracker.snapshot(sd_ready, sd_total_mb, face_count, active_face, flash_until);
    };
    publish(sd_ready, sd_total_mb, face_count, &tracker, active_face, shot_flash_until);

    let try_remount = |mounted: &mut Option<MountedSd>,
                       last_try: &mut Instant,
                       dma: &mut DmaBuf,
                       sd_ready: &mut bool,
                       sd_total_mb: &mut u32,
                       tracker: &mut TripTracker,
                       face_files: &mut Vec<PathBuf>,
                       face_count: &mut u16| {
        if mounted.is_some() || last_try.elapsed() < Duration::from_secs(3) {
            return;
        }
        *last_try = Instant::now();
        if let Some(m) = mount_card(dma) {
            *sd_total_mb = m.capacity_mb;
            *mounted = Some(m);
            *sd_ready = true;
            ensure_dirs(dma);
            if tracker.stats.trips_count == 0 && tracker.stats.odometer_m == 0 {
                let stats = load_stats(dma);
                append_boot_log(dma, *sd_total_mb, stats.trips_count, stats.odometer_m);
                *tracker = TripTracker::new(stats);
            }
            *face_files = scan_faces();
            *face_count = face_files.len().min(u16::MAX as usize) as u16;
        }
    };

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
                        let _ = ensure_sd_tree();
                        let path = format!("{TRIPS_DIR}/ride_{:06}.csv", tracker.stats.trips_count);
                        let _ = dma_write_file(
                            &mut dma,
                            &path,
                            b"elapsed_s,clock,speed_kmh,limit_kmh,turn,dist_m,trip_m,street\n",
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
                                let _ = dma_append_file(&mut dma, path, csv_buf.as_bytes());
                                csv_buf.clear();
                                csv_lines = 0;
                            }
                        }
                    }
                    if act.save_stats {
                        if !csv_buf.is_empty() {
                            if let Some(path) = &current_csv {
                                let _ = dma_append_file(&mut dma, path, csv_buf.as_bytes());
                            }
                            csv_buf.clear();
                            csv_lines = 0;
                        }
                        save_stats(&mut dma, &tracker.stats);
                    }
                }
                publish(sd_ready, sd_total_mb, face_count, &tracker, active_face, shot_flash_until);
            }
            SdCmd::SaveScreenshot { now_ms, pixels, notify_ble } => {
                try_remount(
                    &mut mounted,
                    &mut last_mount_try,
                    &mut dma,
                    &mut sd_ready,
                    &mut sd_total_mb,
                    &mut tracker,
                    &mut face_files,
                    &mut face_count,
                );
                let mut saved = false;
                let mut last_err_no = 0u8;
                if sd_ready && pixels.len() >= PORTRAIT_PIXELS {
                    if let Some(bmp) = encode_bmp_172x320(&pixels) {
                        let sub_ok = ensure_sd_tree().is_ok();
                        // Pick next unused 8.3-compatible filename (shot0001.bmp) so reboots never collide.
                        let mut num = tracker.stats.shots_count.saturating_add(1);
                        let mut name = format!("shot{num:04}.bmp");
                        for _ in 0..1000 {
                            let p1 = format!("{SHOTS_DIR}/{name}");
                            let p2 = format!("{SD_BASE}/{name}");
                            if !c_exists(&p1) && !c_exists(&p2) {
                                break;
                            }
                            num = num.saturating_add(1);
                            name = format!("shot{num:04}.bmp");
                        }
                        let primary = format!("{SHOTS_DIR}/{name}");
                        let fallback = format!("{SD_BASE}/{name}");
                        let write_res = if sub_ok {
                            dma_write_file(&mut dma, &primary, &bmp).or_else(|e| {
                                log::warn!(
                                    "Primary shot path failed ({primary}): {e} (os_err={:?}), trying root fallback {fallback}",
                                    e.raw_os_error()
                                );
                                dma_write_file(&mut dma, &fallback, &bmp)
                            })
                        } else {
                            dma_write_file(&mut dma, &fallback, &bmp)
                        };
                        match write_res {
                            Ok(()) => {
                                tracker.stats.shots_count = num;
                                log::info!("Saved HUD screenshot via DMA: {name} ({} bytes)", bmp.len());
                                save_stats(&mut dma, &tracker.stats);
                                shot_flash_until = now_ms + 2400;
                                saved = true;
                                if let Some(z) = compress_pixels_to_zlib_rgb565(&pixels) {
                                    last_shot_cache = Some((name, z));
                                }
                            }
                            Err(e) => {
                                last_err_no = errno_byte(&e);
                                log::warn!(
                                    "SaveScreenshot DMA write failed name={name}: {e} (os_err={:?})",
                                    e.raw_os_error()
                                );
                            }
                        }
                    }
                }
                publish(sd_ready, sd_total_mb, face_count, &tracker, active_face, shot_flash_until);
                if notify_ble {
                    if !sd_ready {
                        ble.send_sd_notice_err(1, 0);
                    } else if saved {
                        ble.send_sd_notice_err(4, 0);
                        ble.send_sd_reply(
                            0x60,
                            build_ble_list_json(sd_ready, sd_total_mb, face_count, &tracker),
                        );
                    } else {
                        ble.send_sd_notice_err(3, last_err_no);
                    }
                }
            }
            SdCmd::ListForBle => {
                try_remount(
                    &mut mounted,
                    &mut last_mount_try,
                    &mut dma,
                    &mut sd_ready,
                    &mut sd_total_mb,
                    &mut tracker,
                    &mut face_files,
                    &mut face_count,
                );
                publish(sd_ready, sd_total_mb, face_count, &tracker, active_face, shot_flash_until);
                ble.send_sd_reply(
                    0x60,
                    build_ble_list_json(sd_ready, sd_total_mb, face_count, &tracker),
                );
            }
            SdCmd::DownloadShot(name) => {
                try_remount(
                    &mut mounted,
                    &mut last_mount_try,
                    &mut dma,
                    &mut sd_ready,
                    &mut sd_total_mb,
                    &mut tracker,
                    &mut face_files,
                    &mut face_count,
                );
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
                        log::info!(
                            "Sending cached SD shot {name} compressed={} bytes",
                            cached_zlib.len()
                        );
                        ble.send_sd_reply(0x61, cached_zlib.clone());
                        continue;
                    }
                }
                let path = resolve_shot_path(&name);
                match dma_read_file(&mut dma, &path, 512 * 1024) {
                    Ok(bmp) => match compress_shot_bmp_to_zlib_rgb565(&bmp) {
                        Some(zlib_rgb565) => {
                            log::info!(
                                "Sending SD shot {name} compressed={} bytes",
                                zlib_rgb565.len()
                            );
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
                        log::warn!(
                            "SD shot DMA read failed {path}: {e} (os_err={:?})",
                            e.raw_os_error()
                        );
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
                    c_unlink(&format!("{SHOTS_DIR}/{name}"));
                    if name.to_ascii_lowercase().starts_with("shot") {
                        c_unlink(&format!("{SD_BASE}/{name}"));
                    }
                    if last_shot_cache.as_ref().is_some_and(|(n, _)| n == &name) {
                        last_shot_cache = None;
                    }
                    log::info!("Deleted SD shot: {name}");
                }
                ble.send_sd_reply(
                    0x60,
                    build_ble_list_json(sd_ready, sd_total_mb, face_count, &tracker),
                );
            }
            SdCmd::ResetOil => {
                tracker.reset_oil();
                if sd_ready {
                    save_stats(&mut dma, &tracker.stats);
                }
                publish(sd_ready, sd_total_mb, face_count, &tracker, active_face, shot_flash_until);
            }
            SdCmd::ResetTrip => {
                tracker.reset_trip();
                current_csv = None;
                csv_buf.clear();
                csv_lines = 0;
                publish(sd_ready, sd_total_mb, face_count, &tracker, active_face, shot_flash_until);
            }
            SdCmd::CycleFace => {
                try_remount(
                    &mut mounted,
                    &mut last_mount_try,
                    &mut dma,
                    &mut sd_ready,
                    &mut sd_total_mb,
                    &mut tracker,
                    &mut face_files,
                    &mut face_count,
                );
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
