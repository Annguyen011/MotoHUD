//! Persistent motorcycle trip computer, oil-change tracker, blackbox CSV formatter,
//! lossless 24-bit BMP screenshot encoder, and SD wallpaper decoder.
//! Pure Rust (host-testable without ESP-IDF).

use embedded_graphics::pixelcolor::Rgb565;
use embedded_graphics::prelude::RgbColor;
use serde_json::{json, Value};

pub const DEFAULT_OIL_INTERVAL_M: u64 = 1_500_000; // 1,500 km
pub const PORTRAIT_W: usize = 172;
pub const PORTRAIT_H: usize = 320;
pub const PORTRAIT_PIXELS: usize = PORTRAIT_W * PORTRAIT_H;

/// Persisted on `/sdcard/motohud/stats.json`.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct TripStats {
    pub odometer_m: u64,
    pub oil_since_m: u64,
    pub oil_interval_m: u64,
    pub best_kmh: u16,
    pub trips_count: u32,
    pub shots_count: u32,
    pub total_ride_sec: u64,
}

impl Default for TripStats {
    fn default() -> Self {
        Self {
            odometer_m: 0,
            oil_since_m: 0,
            oil_interval_m: DEFAULT_OIL_INTERVAL_M,
            best_kmh: 0,
            trips_count: 0,
            shots_count: 0,
            total_ride_sec: 0,
        }
    }
}

impl TripStats {
    pub fn to_json(&self) -> String {
        json!({
            "v": 1,
            "odometer_m": self.odometer_m,
            "oil_since_m": self.oil_since_m,
            "oil_interval_m": self.oil_interval_m,
            "best_kmh": self.best_kmh,
            "trips_count": self.trips_count,
            "shots_count": self.shots_count,
            "total_ride_sec": self.total_ride_sec,
        })
        .to_string()
    }

    pub fn from_json(raw: &str) -> Option<Self> {
        let v: Value = serde_json::from_str(raw).ok()?;
        let interval = v["oil_interval_m"]
            .as_u64()
            .filter(|&m| (100_000..=20_000_000).contains(&m))
            .unwrap_or(DEFAULT_OIL_INTERVAL_M);
        Some(Self {
            odometer_m: v["odometer_m"].as_u64().unwrap_or(0),
            oil_since_m: v["oil_since_m"].as_u64().unwrap_or(0),
            oil_interval_m: interval,
            best_kmh: v["best_kmh"].as_u64().unwrap_or(0).min(400) as u16,
            trips_count: v["trips_count"].as_u64().unwrap_or(0).min(u32::MAX as u64) as u32,
            shots_count: v["shots_count"].as_u64().unwrap_or(0).min(u32::MAX as u64) as u32,
            total_ride_sec: v["total_ride_sec"].as_u64().unwrap_or(0),
        })
    }

    /// Kilometers left until next oil change (negative when overdue).
    pub fn oil_remaining_km(&self) -> i32 {
        let diff = self.oil_interval_m as i64 - self.oil_since_m as i64;
        (diff / 1000).clamp(i32::MIN as i64, i32::MAX as i64) as i32
    }
}

/// Live ESP32-S3 hardware health & performance snapshot.
#[derive(Clone, Copy, Debug, Default, Eq, PartialEq)]
pub struct HwTelemetry {
    pub fps: u8,
    pub chip_temp_c: i8, // i8::MIN = sensor unavailable
    pub internal_kb: u16,
    pub psram_kb: u16,
    pub thermal_throttled: bool,
}

/// Thermal protection hysteresis: keeps the LCD & ESP32-S3 safe in hot sunlight
/// without flickering brightness.
#[derive(Clone, Copy, Debug, Default)]
pub struct ThermalGuard {
    level: u8, // 0 = normal, 1 = warm (>= 70 C), 2 = hot (>= 78 C)
}

impl ThermalGuard {
    /// Update thermal state from die temperature (°C) and return max safe backlight level (1..=levels).
    pub fn update(&mut self, temp_c: i8, max_levels: u8) -> u8 {
        if temp_c == i8::MIN {
            return max_levels;
        }
        self.level = match self.level {
            0 => {
                if temp_c >= 78 { 2 } else if temp_c >= 70 { 1 } else { 0 }
            }
            1 => {
                if temp_c >= 78 { 2 } else if temp_c <= 65 { 0 } else { 1 }
            }
            _ => {
                if temp_c <= 65 { 0 } else if temp_c <= 73 { 1 } else { 2 }
            }
        };
        match self.level {
            0 => max_levels,
            1 => 3.min(max_levels),
            _ => 2.min(max_levels),
        }
    }

    pub fn is_throttled(&self) -> bool {
        self.level > 0
    }
}

/// Snapshot passed to `DisplayState` for rendering on the 172x320 HUD.
#[derive(Clone, Copy, Debug, Default, Eq, PartialEq)]
pub struct SdHudInfo {
    pub sd_ready: bool,
    pub sd_total_mb: u32,
    pub recording: bool,
    pub odometer_m: u64,
    pub trip_m: u64,
    pub trip_sec: u32,
    pub trip_max_kmh: u16,
    pub best_kmh: u16,
    pub oil_rem_km: i32,
    pub trips_count: u32,
    pub shots_count: u32,
    pub sd_faces_count: u16,
    pub sd_face_active: u16, // 0 = normal dial, 1..=N = SD wallpaper slot
    pub shot_flash_until: u64,
}

impl SdHudInfo {
    pub fn avg_kmh(&self) -> u16 {
        if self.trip_sec < 10 {
            return 0;
        }
        ((self.trip_m * 36) / (u64::from(self.trip_sec) * 10)).min(400) as u16
    }
}

#[derive(Clone, Copy, Debug, Default, Eq, PartialEq)]
pub struct TickAction {
    pub start_ride: bool,
    pub log_csv: bool,
    pub save_stats: bool,
}

/// Stateful real-time trip computer (ignores demo mode & parked GPS jitter).
#[derive(Clone, Debug, Default)]
pub struct TripTracker {
    pub stats: TripStats,
    pub trip_m: u64,
    pub trip_sec: u32,
    pub trip_max_kmh: u16,
    pub recording: bool,
    last_tick_ms: Option<u64>,
    last_log_ms: u64,
    last_save_ms: u64,
    last_moving_ms: u64,
    frac_mm: u64,
    sec_ms: u64,
    dirty: bool,
}

impl TripTracker {
    pub fn new(stats: TripStats) -> Self {
        Self {
            stats,
            ..Default::default()
        }
    }

    pub fn snapshot(&self, sd_ready: bool, sd_total_mb: u32, sd_faces_count: u16, sd_face_active: u16, shot_flash_until: u64) -> SdHudInfo {
        SdHudInfo {
            sd_ready,
            sd_total_mb,
            recording: self.recording,
            odometer_m: self.stats.odometer_m,
            trip_m: self.trip_m,
            trip_sec: self.trip_sec,
            trip_max_kmh: self.trip_max_kmh,
            best_kmh: self.stats.best_kmh,
            oil_rem_km: self.stats.oil_remaining_km(),
            trips_count: self.stats.trips_count,
            shots_count: self.stats.shots_count,
            sd_faces_count,
            sd_face_active,
            shot_flash_until,
        }
    }

    pub fn reset_oil(&mut self) {
        self.stats.oil_since_m = 0;
        self.dirty = true;
    }

    pub fn reset_trip(&mut self) {
        self.trip_m = 0;
        self.trip_sec = 0;
        self.trip_max_kmh = 0;
        self.recording = false;
        self.frac_mm = 0;
        self.sec_ms = 0;
    }

    /// Integrate speed (`speed_tenths` = km/h * 10) at `now_ms`.
    pub fn tick(&mut self, now_ms: u64, speed_tenths: u16, has_speed: bool, demo: bool) -> TickAction {
        let mut out = TickAction::default();
        let prev = self.last_tick_ms.replace(now_ms);
        let Some(prev_ms) = prev else {
            return out;
        };
        let dt_ms = now_ms.saturating_sub(prev_ms);
        if dt_ms == 0 || dt_ms > 3000 || demo || !has_speed {
            if self.dirty && now_ms.saturating_sub(self.last_save_ms) >= 15_000 {
                self.dirty = false;
                self.last_save_ms = now_ms;
                out.save_stats = true;
            }
            return out;
        }

        // Ignore stationary GPS noise (< 4.0 km/h) and impossible spikes (> 299.9 km/h).
        if speed_tenths < 40 || speed_tenths > 2999 {
            if self.recording && now_ms.saturating_sub(self.last_moving_ms) >= 90_000 {
                self.recording = false;
                if self.dirty {
                    self.dirty = false;
                    self.last_save_ms = now_ms;
                    out.save_stats = true;
                }
            }
            return out;
        }

        self.last_moving_ms = now_ms;
        // Exact integer millimeter integration:
        // distance_mm = (speed_tenths / 10 km/h) * (dt_ms / 3600000 h) * 1_000_000 mm
        //             = speed_tenths * dt_ms / 36
        self.frac_mm += u64::from(speed_tenths) * dt_ms / 36;
        let meters = self.frac_mm / 1000;
        if meters > 0 {
            self.frac_mm %= 1000;
            self.trip_m = self.trip_m.saturating_add(meters);
            self.stats.odometer_m = self.stats.odometer_m.saturating_add(meters);
            self.stats.oil_since_m = self.stats.oil_since_m.saturating_add(meters);
            self.dirty = true;
        }

        self.sec_ms += dt_ms;
        if self.sec_ms >= 1000 {
            let secs = self.sec_ms / 1000;
            self.sec_ms %= 1000;
            self.trip_sec = self.trip_sec.saturating_add(secs as u32);
            self.stats.total_ride_sec = self.stats.total_ride_sec.saturating_add(secs);
            self.dirty = true;
        }

        let kmh = (speed_tenths + 5) / 10;
        if kmh > self.trip_max_kmh {
            self.trip_max_kmh = kmh;
        }
        if kmh > self.stats.best_kmh {
            self.stats.best_kmh = kmh;
            self.dirty = true;
        }

        // Start a new blackbox ride log once real riding begins (>= 6.0 km/h).
        if !self.recording && speed_tenths >= 60 {
            self.recording = true;
            self.stats.trips_count = self.stats.trips_count.saturating_add(1);
            self.dirty = true;
            self.last_log_ms = now_ms;
            out.start_ride = true;
            out.log_csv = true;
        } else if self.recording && now_ms.saturating_sub(self.last_log_ms) >= 2000 {
            self.last_log_ms = now_ms;
            out.log_csv = true;
        }

        if self.dirty && now_ms.saturating_sub(self.last_save_ms) >= 30_000 {
            self.dirty = false;
            self.last_save_ms = now_ms;
            out.save_stats = true;
        }

        out
    }
}

/// Format a safe CSV row for `/sdcard/motohud/trips/ride_XXXXXX.csv`.
pub fn format_csv_line(
    elapsed_s: u32,
    clock_hhmm: &str,
    speed_kmh: u16,
    limit_kmh: u8,
    turn: u8,
    dist_m: u32,
    trip_m: u64,
    street: &str,
) -> String {
    let clean: String = street
        .chars()
        .map(|c| if c == ',' || c == '\n' || c == '\r' || c == '"' { ' ' } else { c })
        .take(64)
        .collect();
    format!("{elapsed_s},{clock_hhmm},{speed_kmh},{limit_kmh},{turn},{dist_m},{trip_m},\"{clean}\"\n")
}

/// Format meters as compact Vietnamese km string (e.g. `12.4 km` or `1245 km`).
pub fn format_km(meters: u64) -> String {
    if meters >= 1_000_000 {
        format!("{} km", meters / 1000)
    } else {
        let tenths = meters / 100;
        format!("{}.{} km", tenths / 10, tenths % 10)
    }
}

/// Strict allowlist for screenshot filenames inside `/sdcard/motohud/shots/`.
/// Prevents path traversal (`..`, `/`, `\`) or unexpected file access.
pub fn is_safe_shot_name(name: &str) -> bool {
    let len = name.len();
    if !(5..=32).contains(&len) || name.contains("..") {
        return false;
    }
    let lower = name.to_ascii_lowercase();
    if !lower.ends_with(".bmp") {
        return false;
    }
    name.bytes()
        .all(|b| b.is_ascii_alphanumeric() || b == b'_' || b == b'-' || b == b'.')
}

/// Low-stack RFC 1950/1951 (zlib + Fixed-Huffman LZ77) encoder.
/// Uses < 1 KB stack and a single 16 KB heap hash table so ESP32-S3 worker threads
/// never overflow their stack (unlike `miniz_oxide::deflate::compress_to_vec_zlib`,
/// whose `CompressorOxide` puts ~150 KB inline on the stack).
pub fn compress_zlib_low_stack(input: &[u8]) -> Vec<u8> {
    const LEN_BASE: [u16; 29] = [
        3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 15, 17, 19, 23, 27, 31, 35, 43, 51, 59, 67, 83, 99, 115,
        131, 163, 195, 227, 258,
    ];
    const LEN_EXTRA: [u8; 29] = [
        0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 0,
    ];
    const DIST_BASE: [u16; 30] = [
        1, 2, 3, 4, 5, 7, 9, 13, 17, 25, 33, 49, 65, 97, 129, 193, 257, 385, 513, 769, 1025, 1537,
        2049, 3073, 4097, 6145, 8193, 12289, 16385, 24577,
    ];
    const DIST_EXTRA: [u8; 30] = [
        0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12,
        13, 13,
    ];
    const HASH_BITS: u32 = 12;
    const HASH_SIZE: usize = 1 << HASH_BITS;
    const ROW_STRIDE: usize = PORTRAIT_W * 2; // 344 bytes for 172px RGB565 scanline

    struct BitWriter {
        out: Vec<u8>,
        acc: u32,
        bits: u8,
    }
    impl BitWriter {
        fn new(cap: usize) -> Self {
            let mut out = Vec::with_capacity(cap);
            // Zlib header: CMF=0x78 (deflate, 32K window), FLG=0x01 ((0x7801 % 31) == 0).
            out.push(0x78);
            out.push(0x01);
            Self { out, acc: 0, bits: 0 }
        }
        #[inline]
        fn put_lsb(&mut self, val: u32, nbits: u8) {
            self.acc |= val << self.bits;
            self.bits += nbits;
            while self.bits >= 8 {
                self.out.push(self.acc as u8);
                self.acc >>= 8;
                self.bits -= 8;
            }
        }
        #[inline]
        fn put_huff(&mut self, code: u16, nbits: u8) {
            let mut rev = 0u32;
            for i in 0..nbits {
                rev = (rev << 1) | u32::from((code >> i) & 1);
            }
            self.put_lsb(rev, nbits);
        }
        #[inline]
        fn put_lit_len(&mut self, sym: u16) {
            if sym <= 143 {
                self.put_huff(0x30 + sym, 8);
            } else if sym <= 255 {
                self.put_huff(0x190 + (sym - 144), 9);
            } else if sym <= 279 {
                self.put_huff(sym - 256, 7);
            } else {
                self.put_huff(0xC0 + (sym - 280), 8);
            }
        }
        fn finish(mut self, adler: u32) -> Vec<u8> {
            self.put_lit_len(256); // End-of-block
            if self.bits > 0 {
                self.out.push(self.acc as u8);
            }
            self.out.extend_from_slice(&adler.to_be_bytes());
            self.out
        }
    }

    #[inline]
    fn hash3(b: &[u8], pos: usize) -> usize {
        let v = u32::from(b[pos]) | (u32::from(b[pos + 1]) << 8) | (u32::from(b[pos + 2]) << 16);
        ((v.wrapping_mul(0x1E35_A7BD)) >> (32 - HASH_BITS)) as usize
    }

    #[inline]
    fn match_len(data: &[u8], cand: usize, pos: usize, max_len: usize) -> usize {
        let mut l = 0usize;
        while l < max_len && data[cand + l] == data[pos + l] {
            l += 1;
        }
        l
    }

    let mut bw = BitWriter::new((input.len() / 4).max(64));
    // Single final DEFLATE block with fixed Huffman codes: BFINAL=1, BTYPE=01 -> 0b011 = 3.
    bw.put_lsb(0b011, 3);

    let mut head = vec![u32::MAX; HASH_SIZE];
    let n = input.len();
    let mut pos = 0usize;

    while pos < n {
        let mut best_len = 0usize;
        let mut best_dist = 0usize;

        if pos + 3 <= n {
            let max_len = (n - pos).min(258);
            let h = hash3(input, pos);
            let h_cand = head[h];
            head[h] = pos as u32;

            // Check 3 high-hit RGB565 candidates: hash match, repeating 16-bit pixel (-2), and scanline above (-344).
            let cands = [
                if h_cand != u32::MAX { Some(h_cand as usize) } else { None },
                pos.checked_sub(2),
                pos.checked_sub(ROW_STRIDE),
            ];
            for cand_opt in cands {
                let Some(cand) = cand_opt else { continue };
                let dist = pos - cand;
                if dist == 0 || dist > 32_768 {
                    continue;
                }
                if best_len >= 3 && input[cand + best_len] != input[pos + best_len] {
                    continue;
                }
                let l = match_len(input, cand, pos, max_len);
                if l > best_len {
                    best_len = l;
                    best_dist = dist;
                    if best_len == max_len {
                        break;
                    }
                }
            }
        }

        if best_len >= 3 {
            let mut li = 28usize;
            for i in 0..28 {
                if (best_len as u16) < LEN_BASE[i + 1] {
                    li = i;
                    break;
                }
            }
            bw.put_lit_len(257 + li as u16);
            let lex = LEN_EXTRA[li];
            if lex > 0 {
                bw.put_lsb(u32::from(best_len as u16 - LEN_BASE[li]), lex);
            }

            let mut di = 29usize;
            for i in 0..29 {
                if (best_dist as u16) < DIST_BASE[i + 1] {
                    di = i;
                    break;
                }
            }
            bw.put_huff(di as u16, 5);
            let dex = DIST_EXTRA[di];
            if dex > 0 {
                bw.put_lsb(u32::from(best_dist as u16 - DIST_BASE[di]), dex);
            }

            let end = pos + best_len;
            let mut p = pos + 1;
            let limit = end.min(n.saturating_sub(2));
            while p < limit {
                head[hash3(input, p)] = p as u32;
                p += 1;
            }
            pos = end;
        } else {
            bw.put_lit_len(u16::from(input[pos]));
            pos += 1;
        }
    }

    // Standard RFC 1950 Adler-32 checksum.
    let mut s1: u32 = 1;
    let mut s2: u32 = 0;
    for chunk in input.chunks(5552) {
        for &b in chunk {
            s1 += u32::from(b);
            s2 += s1;
        }
        s1 %= 65_521;
        s2 %= 65_521;
    }
    bw.finish((s2 << 16) | s1)
}

/// Compresses a 172x320 RGB565 framebuffer directly into zlib little-endian RGB565 bytes.
pub fn compress_pixels_to_zlib_rgb565(pixels: &[Rgb565]) -> Option<Vec<u8>> {
    if pixels.len() < PORTRAIT_PIXELS {
        return None;
    }
    let mut raw = Vec::with_capacity(PORTRAIT_PIXELS * 2);
    for px in &pixels[..PORTRAIT_PIXELS] {
        let v: u16 = ((u16::from(px.r()) & 31) << 11)
            | ((u16::from(px.g()) & 63) << 5)
            | (u16::from(px.b()) & 31);
        raw.extend_from_slice(&v.to_le_bytes());
    }
    Some(compress_zlib_low_stack(&raw))
}

/// Converts a 24-bit BMP screenshot (172x320) to zlib-compressed little-endian RGB565
/// for fast BLE streaming (~6-22 KB vs 165 KB uncompressed BMP).
pub fn compress_shot_bmp_to_zlib_rgb565(bmp: &[u8]) -> Option<Vec<u8>> {
    let pixels = decode_wallpaper(bmp)?;
    compress_pixels_to_zlib_rgb565(&pixels)
}

/// Splits a binary/JSON payload into TAPS BLE notify frames:
/// `[kind (0x60/0x61), xfer_id, idx_lo, idx_hi, total_lo, total_hi, chunk_bytes...]`
pub fn encode_ble_chunks(kind: u8, xfer_id: u8, payload: &[u8], max_packet: usize) -> Vec<Vec<u8>> {
    let chunk_cap = max_packet.saturating_sub(6).max(14);
    let total = payload.len().div_ceil(chunk_cap).max(1).min(u16::MAX as usize);
    let total_u16 = total as u16;
    let mut packets = Vec::with_capacity(total);
    for idx in 0..total {
        let start = idx * chunk_cap;
        let end = (start + chunk_cap).min(payload.len());
        let slice = if start < payload.len() { &payload[start..end] } else { &[] };
        let mut pkt = Vec::with_capacity(6 + slice.len());
        pkt.push(kind);
        pkt.push(xfer_id);
        pkt.extend_from_slice(&(idx as u16).to_le_bytes());
        pkt.extend_from_slice(&total_u16.to_le_bytes());
        pkt.extend_from_slice(slice);
        packets.push(pkt);
    }
    packets
}

/// Encode a 172x320 RGB565 framebuffer into a standard 24-bit uncompressed BMP file.
pub fn encode_bmp_172x320(pixels: &[Rgb565]) -> Option<Vec<u8>> {
    if pixels.len() < PORTRAIT_PIXELS {
        return None;
    }
    let row_bytes = PORTRAIT_W * 3; // 516 bytes — exact multiple of 4
    let img_bytes = row_bytes * PORTRAIT_H;
    let file_size = 54 + img_bytes;
    let mut out = Vec::with_capacity(file_size);

    // BITMAPFILEHEADER (14 bytes)
    out.extend_from_slice(b"BM");
    out.extend_from_slice(&(file_size as u32).to_le_bytes());
    out.extend_from_slice(&0u32.to_le_bytes());
    out.extend_from_slice(&54u32.to_le_bytes());

    // BITMAPINFOHEADER (40 bytes)
    out.extend_from_slice(&40u32.to_le_bytes());
    out.extend_from_slice(&(PORTRAIT_W as i32).to_le_bytes());
    out.extend_from_slice(&(PORTRAIT_H as i32).to_le_bytes()); // bottom-up
    out.extend_from_slice(&1u16.to_le_bytes());
    out.extend_from_slice(&24u16.to_le_bytes());
    out.extend_from_slice(&0u32.to_le_bytes()); // BI_RGB
    out.extend_from_slice(&(img_bytes as u32).to_le_bytes());
    out.extend_from_slice(&2835u32.to_le_bytes());
    out.extend_from_slice(&2835u32.to_le_bytes());
    out.extend_from_slice(&0u32.to_le_bytes());
    out.extend_from_slice(&0u32.to_le_bytes());

    for y in (0..PORTRAIT_H).rev() {
        let row = &pixels[y * PORTRAIT_W..(y + 1) * PORTRAIT_W];
        for px in row {
            let r = (px.r() as u16 * 255 / 31) as u8;
            let g = (px.g() as u16 * 255 / 63) as u8;
            let b = (px.b() as u16 * 255 / 31) as u8;
            out.push(b);
            out.push(g);
            out.push(r);
        }
    }
    Some(out)
}

/// Decode an uncompressed 24-bit BMP (any size up to 2048x2048) or raw 172x320 RGB565
/// into a center-cropped 172x320 `Vec<Rgb565>` wallpaper for the ESP32-S3 screen.
pub fn decode_wallpaper(data: &[u8]) -> Option<Vec<Rgb565>> {
    // Fast path: raw little-endian 172x320 RGB565
    if data.len() == PORTRAIT_PIXELS * 2 {
        let mut out = Vec::with_capacity(PORTRAIT_PIXELS);
        for chunk in data.chunks_exact(2) {
            let raw = u16::from_le_bytes([chunk[0], chunk[1]]);
            out.push(Rgb565::new((raw >> 11) as u8, ((raw >> 5) & 63) as u8, (raw & 31) as u8));
        }
        return Some(out);
    }

    // Standard 24-bit uncompressed Windows BMP
    if data.len() < 54 || &data[0..2] != b"BM" {
        return None;
    }
    let pixel_offset = u32::from_le_bytes(data[10..14].try_into().ok()?) as usize;
    let dib_size = u32::from_le_bytes(data[14..18].try_into().ok()?) as usize;
    if dib_size < 40 || pixel_offset >= data.len() {
        return None;
    }
    let width = i32::from_le_bytes(data[18..22].try_into().ok()?);
    let height_signed = i32::from_le_bytes(data[22..26].try_into().ok()?);
    let planes = u16::from_le_bytes(data[26..28].try_into().ok()?);
    let bpp = u16::from_le_bytes(data[28..30].try_into().ok()?);
    let compression = u32::from_le_bytes(data[30..34].try_into().ok()?);
    let top_down = height_signed < 0;
    let height = height_signed.unsigned_abs() as usize;
    if width <= 0 || height == 0 || width > 2048 || height > 2048 || planes != 1 || bpp != 24 || compression != 0 {
        return None;
    }
    let w = width as usize;
    let stride = (w * 3 + 3) & !3;
    let needed = pixel_offset.checked_add(stride.checked_mul(height)?)?;
    if needed > data.len() {
        return None;
    }

    // Center-crop source rectangle to match 172:320 aspect ratio
    let (crop_w, crop_h) = if w * PORTRAIT_H >= height * PORTRAIT_W {
        ((height * PORTRAIT_W / PORTRAIT_H).max(1), height)
    } else {
        (w, (w * PORTRAIT_H / PORTRAIT_W).max(1))
    };
    let crop_x = (w - crop_w) / 2;
    let crop_y = (height - crop_h) / 2;

    let mut out = Vec::with_capacity(PORTRAIT_PIXELS);
    for dy in 0..PORTRAIT_H {
        let sy = crop_y + (dy * crop_h) / PORTRAIT_H;
        let bmp_row = if top_down { sy } else { height - 1 - sy };
        let row_off = pixel_offset + bmp_row * stride;
        for dx in 0..PORTRAIT_W {
            let sx = crop_x + (dx * crop_w) / PORTRAIT_W;
            let p = row_off + sx * 3;
            let b = data[p];
            let g = data[p + 1];
            let r = data[p + 2];
            out.push(Rgb565::new(r >> 3, g >> 2, b >> 3));
        }
    }
    Some(out)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn stats_json_roundtrip_and_oil_countdown() {
        let s = TripStats {
            odometer_m: 1_234_500,
            oil_since_m: 1_380_000,
            oil_interval_m: 1_500_000,
            best_kmh: 92,
            trips_count: 14,
            shots_count: 3,
            total_ride_sec: 42_000,
        };
        let encoded = s.to_json();
        let decoded = TripStats::from_json(&encoded).unwrap();
        assert_eq!(decoded, s);
        assert_eq!(decoded.oil_remaining_km(), 120);
    }

    #[test]
    fn tracker_integrates_real_speed_and_ignores_demo_and_jitter() {
        let mut t = TripTracker::new(TripStats::default());
        // First tick initializes timestamp
        assert!(!t.tick(1000, 360, true, false).start_ride);
        // 36.0 km/h = 10 m/s for 1 second -> 10 m, starts ride
        let a = t.tick(2000, 360, true, false);
        assert!(a.start_ride);
        assert!(a.log_csv);
        assert_eq!(t.trip_m, 10);
        assert_eq!(t.stats.odometer_m, 10);
        assert_eq!(t.trip_max_kmh, 36);
        assert_eq!(t.stats.trips_count, 1);

        // Demo must not count
        t.tick(3000, 720, true, true);
        assert_eq!(t.trip_m, 10);

        // Stationary jitter (< 4 km/h) must not count
        t.tick(4000, 25, true, false);
        assert_eq!(t.trip_m, 10);

        // Oil reset clears oil_since_m but preserves odometer
        t.reset_oil();
        assert_eq!(t.stats.oil_since_m, 0);
        assert_eq!(t.stats.odometer_m, 10);
    }

    #[test]
    fn bmp_encode_and_decode_roundtrip() {
        let mut frame = vec![Rgb565::new(0, 0, 0); PORTRAIT_PIXELS];
        frame[0] = Rgb565::new(31, 0, 0); // top-left pure red
        frame[PORTRAIT_W - 1] = Rgb565::new(0, 63, 0); // top-right pure green
        frame[PORTRAIT_PIXELS - 1] = Rgb565::new(0, 0, 31); // bottom-right pure blue

        let bmp = encode_bmp_172x320(&frame).unwrap();
        assert_eq!(bmp.len(), 54 + PORTRAIT_W * 3 * PORTRAIT_H);
        let decoded = decode_wallpaper(&bmp).unwrap();
        assert_eq!(decoded.len(), PORTRAIT_PIXELS);
        assert_eq!(decoded[0], frame[0]);
        assert_eq!(decoded[PORTRAIT_W - 1], frame[PORTRAIT_W - 1]);
        assert_eq!(decoded[PORTRAIT_PIXELS - 1], frame[PORTRAIT_PIXELS - 1]);
    }

    #[test]
    fn csv_sanitizes_street_names() {
        let line = format_csv_line(42, "18:30", 48, 60, 2, 120, 3450, "Lê Lợi, Q.1\n\"Đà Nẵng\"");
        assert!(line.starts_with("42,18:30,48,60,2,120,3450,\"Lê Lợi  Q.1"));
        assert!(line.ends_with("\"\n"));
        assert_eq!(line.matches('\n').count(), 1);
    }

    #[test]
    fn thermal_guard_hysteresis_protects_without_flicker() {
        let mut g = ThermalGuard::default();
        assert_eq!(g.update(45, 5), 5);
        assert!(!g.is_throttled());
        // Cross 70 C -> warm cap (3)
        assert_eq!(g.update(71, 5), 3);
        assert!(g.is_throttled());
        // Slight drop to 68 C stays capped (hysteresis)
        assert_eq!(g.update(68, 5), 3);
        // Cross 78 C -> hot cap (2)
        assert_eq!(g.update(79, 5), 2);
        // Cool to 64 C -> restores full brightness (5)
        assert_eq!(g.update(64, 5), 5);
        assert!(!g.is_throttled());
    }

    #[test]
    fn shot_name_validation_and_ble_compression_chunking() {
        assert!(is_safe_shot_name("shot_0001.bmp"));
        assert!(is_safe_shot_name("HUD-01.BMP"));
        assert!(!is_safe_shot_name("../stats.json"));
        assert!(!is_safe_shot_name("a/b.bmp"));
        assert!(!is_safe_shot_name("shot.txt"));
        assert!(!is_safe_shot_name(".bmp"));

        let mut frame = vec![Rgb565::new(1, 2, 3); PORTRAIT_PIXELS];
        frame[0] = Rgb565::new(31, 0, 0);
        frame[PORTRAIT_PIXELS - 1] = Rgb565::new(0, 63, 31);
        let bmp = encode_bmp_172x320(&frame).unwrap();
        let compressed = compress_shot_bmp_to_zlib_rgb565(&bmp).unwrap();
        assert!(compressed.len() < 2000, "solid HUD frame should compress tightly, got {}", compressed.len());

        let chunks = encode_ble_chunks(0x61, 7, &compressed, 240);
        assert!(!chunks.is_empty());
        let mut rebuilt = Vec::new();
        for (i, pkt) in chunks.iter().enumerate() {
            assert!(pkt.len() <= 240);
            assert_eq!(pkt[0], 0x61);
            assert_eq!(pkt[1], 7);
            assert_eq!(u16::from_le_bytes([pkt[2], pkt[3]]) as usize, i);
            assert_eq!(u16::from_le_bytes([pkt[4], pkt[5]]) as usize, chunks.len());
            rebuilt.extend_from_slice(&pkt[6..]);
        }
        assert_eq!(rebuilt, compressed);
        let raw = miniz_oxide::inflate::decompress_to_vec_zlib(&rebuilt).unwrap();
        assert_eq!(raw.len(), PORTRAIT_PIXELS * 2);
        let first = u16::from_le_bytes([raw[0], raw[1]]);
        assert_eq!(first, 31 << 11);
    }

    #[test]
    fn low_stack_zlib_roundtrips_edge_cases_and_entropy() {
        // Empty input
        assert_eq!(
            miniz_oxide::inflate::decompress_to_vec_zlib(&compress_zlib_low_stack(&[])).unwrap(),
            Vec::<u8>::new()
        );
        // All 256 byte literals + long repeats + distant matches (> 16 KB)
        let mut mixed = Vec::with_capacity(40_000);
        for b in 0..=255u8 {
            mixed.push(b);
        }
        mixed.extend(std::iter::repeat(0xAA).take(1024));
        let mut x: u32 = 0x1234_5678;
        for _ in 0..20_000 {
            x = x.wrapping_mul(1664525).wrapping_add(1013904223);
            mixed.push((x >> 24) as u8);
        }
        let copy = mixed[..500].to_vec();
        mixed.extend_from_slice(&copy);
        let packed = compress_zlib_low_stack(&mixed);
        let unpacked = miniz_oxide::inflate::decompress_to_vec_zlib(&packed).unwrap();
        assert_eq!(unpacked, mixed);

        // Realistic 172x320 striped HUD pattern compresses well under 15 KB.
        let mut hud = vec![Rgb565::new(0, 0, 0); PORTRAIT_PIXELS];
        for y in 0..PORTRAIT_H {
            for x in 0..PORTRAIT_W {
                if y < 60 {
                    hud[y * PORTRAIT_W + x] = Rgb565::new(0, 20, 12);
                } else if (x as i32 - 86).abs() < 12 && y > 100 && y < 260 {
                    hud[y * PORTRAIT_W + x] = Rgb565::new(0, 63, 28);
                }
            }
        }
        let z = compress_pixels_to_zlib_rgb565(&hud).unwrap();
        assert!(z.len() < 4000, "HUD pattern should compress tightly, got {}", z.len());
        let dec = miniz_oxide::inflate::decompress_to_vec_zlib(&z).unwrap();
        assert_eq!(dec.len(), PORTRAIT_PIXELS * 2);
    }
}
