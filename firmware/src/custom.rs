//! ESP32-S3 MotoHUD deep customization engine:
//! - 6 rider color themes (OLED-tuned RGB565 palettes)
//! - 4 native 172x320 portrait clock/idle styles
//! - 3 speed-bar gauge styles
//! - Units (km/h vs mph), personal speed ceiling alert, overspeed pulse toggle, custom rider tag
//! - Real-time 0-60 km/h acceleration timer (real GPS isolated from DEMO mode)
//! Pure Rust and fully host-testable.

use crate::navigation::{Navigation, SPEED, WARNING};
use crate::screen::color;
use embedded_graphics::pixelcolor::Rgb565;

pub const THEME_COUNT: u8 = 6;
pub const CLOCK_STYLE_COUNT: u8 = 4;
pub const GAUGE_STYLE_COUNT: u8 = 3;
pub const MAX_TAG_BYTES: usize = 24;

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct ThemePalette {
    pub name: &'static str,
    pub bg: Rgb565,
    pub dial: Rgb565,
    pub rim: Rgb565,
    pub primary: Rgb565,
    pub accent: Rgb565,
    pub secondary: Rgb565,
    pub warn: Rgb565,
    pub danger: Rgb565,
    pub text: Rgb565,
    pub muted: Rgb565,
    pub banner_bg: Rgb565,
    pub urgent_bg: Rgb565,
}

const THEMES: [ThemePalette; 6] = [
    // 0: Lucian Labs (deep slate #131621 + cobalt panel #202C4A + signature lime #D7FA68 + periwinkle #96B3FF)
    ThemePalette {
        name: "Lucian Labs",
        bg: color(0x10a4),
        dial: color(0x1926),
        rim: color(0x31a9),
        primary: color(0x227e),
        accent: color(0xd7cd),
        secondary: color(0x959f),
        warn: color(0xfda6),
        danger: color(0xf9a6),
        text: color(0xf7bf),
        muted: color(0xa578),
        banner_bg: color(0x2169),
        urgent_bg: color(0x227e),
    },
    // 1: Cyber Neon (deep midnight violet + hot magenta + laser cyan)
    ThemePalette {
        name: "Cyber Neon",
        bg: color(0x0802),
        dial: color(0x1825),
        rim: color(0x514d),
        primary: color(0x506b),
        accent: color(0x07ff),
        secondary: color(0xf9f5),
        warn: color(0xfee0),
        danger: color(0xf8a6),
        text: color(0xffff),
        muted: color(0xb539),
        banner_bg: color(0x3048),
        urgent_bg: color(0x8829),
    },
    // 2: Ducati Corsa (carbon black + racing crimson + warm gold)
    ThemePalette {
        name: "Ducati Corsa",
        bg: color(0x0800),
        dial: color(0x1842),
        rim: color(0x5904),
        primary: color(0x7842),
        accent: color(0xf9c6),
        secondary: color(0xfdc4),
        warn: color(0xfee4),
        danger: color(0xf800),
        text: color(0xffff),
        muted: color(0xb534),
        banner_bg: color(0x5021),
        urgent_bg: color(0xa000),
    },
    // 3: Porsche Amber (low-glare night cockpit + classic amber + warm cream)
    ThemePalette {
        name: "Porsche Amber",
        bg: color(0x0820),
        dial: color(0x18a2),
        rim: color(0x5245),
        primary: color(0x6241),
        accent: color(0xfd63),
        secondary: color(0xff52),
        warn: color(0xfee0),
        danger: color(0xf944),
        text: color(0xffdc),
        muted: color(0xb4ee),
        banner_bg: color(0x41a1),
        urgent_bg: color(0x8960),
    },
    // 4: Emerald Pro (OLED deep slate + emerald + crisp mint)
    ThemePalette {
        name: "Emerald Pro",
        bg: color(0x0022),
        dial: color(0x10a4),
        rim: color(0x3a6b),
        primary: color(0x0d29),
        accent: color(0x57d6),
        secondary: color(0x3f1f),
        warn: color(0xfda6),
        danger: color(0xf9a6),
        text: color(0xffff),
        muted: color(0x9d97),
        banner_bg: color(0x09e6),
        urgent_bg: color(0x036e),
    },
    // 5: Stealth Ghost (pure OLED black + subtle night-vision mint)
    ThemePalette {
        name: "Stealth Ghost",
        bg: color(0x0000),
        dial: color(0x0841),
        rim: color(0x2185),
        primary: color(0x0984),
        accent: color(0x4f4e),
        secondary: color(0x7e37),
        warn: color(0xd585),
        danger: color(0xd105),
        text: color(0xdefb),
        muted: color(0x7bef),
        banner_bg: color(0x0142),
        urgent_bg: color(0x30a2),
    },
];

pub fn palette(theme: u8) -> &'static ThemePalette {
    &THEMES[usize::from(theme % THEME_COUNT)]
}

pub fn theme_name(theme: u8) -> &'static str {
    palette(theme).name
}

pub fn clock_style_name(style: u8) -> &'static str {
    match style % CLOCK_STYLE_COUNT {
        0 => "Số lớn Pro",
        1 => "Tua máy Moto",
        2 => "Tối giản Ultra",
        _ => "Thể thao ODO",
    }
}

pub fn gauge_style_name(style: u8) -> &'static str {
    match style % GAUGE_STYLE_COUNT {
        0 => "16 vạch Sport",
        1 => "Thanh Neon",
        _ => "Tối giản",
    }
}

/// Rider-customizable ESP32 HUD profile persisted to NVS & synced via BLE extras opcode 12.
#[derive(Clone, Debug, Eq, PartialEq)]
pub struct CustomConfig {
    pub theme: u8,
    pub clock_style: u8,
    pub gauge_style: u8,
    pub unit_mph: bool,
    pub overspeed_pulse: bool,
    pub show_clock_hud: bool,
    /// Personal speed alert ceiling in km/h (0 = follow road limit only, 30..=150 = active ceiling).
    pub speed_warn_kmh: u8,
    /// Short rider callsign / bike plate (max 24 UTF-8 bytes), e.g. "SH150i · 43-D1".
    pub rider_tag: String,
}

impl Default for CustomConfig {
    fn default() -> Self {
        Self {
            theme: 0,
            clock_style: 0,
            gauge_style: 0,
            unit_mph: false,
            overspeed_pulse: true,
            show_clock_hud: true,
            speed_warn_kmh: 0,
            rider_tag: String::new(),
        }
    }
}

impl CustomConfig {
    pub fn palette(&self) -> &'static ThemePalette {
        palette(self.theme)
    }

    pub fn unit_label(&self) -> &'static str {
        if self.unit_mph { "mph" } else { "km/h" }
    }

    /// Formats speed from tenths of km/h into integer km/h or mph.
    pub fn format_speed(&self, nav: Navigation) -> String {
        if !nav.has(SPEED) {
            return "--".into();
        }
        let val = if self.unit_mph {
            // 1 km/h = 0.621371 mph -> tenths * 6214 / 100_000 (rounded)
            ((u32::from(nav.speed_tenths) * 6214 + 50_000) / 100_000) as u16
        } else {
            (nav.speed_tenths + 5) / 10
        };
        val.to_string()
    }

    /// True if road-limit warning is active OR speed exceeds rider's custom speed ceiling.
    pub fn is_overspeed(&self, nav: Navigation) -> bool {
        if nav.has(WARNING) {
            return true;
        }
        if self.speed_warn_kmh >= 30 && nav.has(SPEED) {
            return nav.speed_tenths > u16::from(self.speed_warn_kmh) * 10;
        }
        false
    }

    /// Packs the compact binary flags byte stored in NVS alongside scalar fields.
    pub fn flags_byte(&self, rain_lock: bool, auto_bright: bool) -> u8 {
        (u8::from(self.unit_mph))
            | (u8::from(self.overspeed_pulse) << 1)
            | (u8::from(self.show_clock_hud) << 2)
            | (u8::from(auto_bright) << 3)
            | (u8::from(rain_lock) << 4)
    }

    /// Sanitize a rider tag to clean printable UTF-8 <= MAX_TAG_BYTES.
    pub fn sanitize_tag(raw: &str) -> String {
        let mut out = String::new();
        for ch in raw.trim().chars() {
            if ch.is_control() {
                continue;
            }
            if out.len() + ch.len_utf8() > MAX_TAG_BYTES {
                break;
            }
            out.push(ch);
        }
        out.trim().to_owned()
    }

    /// Decodes BLE extras opcode 12 payload (everything after the leading byte `12`):
    /// `[version=1, theme, clock_style, gauge_style, flags, speed_warn_kmh, tag_len, tag_utf8...]`
    /// Returns `(config, rain_lock, auto_bright)`.
    pub fn decode_ble(data: &[u8]) -> Option<(Self, bool, bool)> {
        let (&[version, theme, clock_style, gauge_style, flags, warn_kmh, tag_len], rest) =
            data.split_first_chunk()?;
        if version != 1 || usize::from(tag_len) != rest.len() || usize::from(tag_len) > MAX_TAG_BYTES {
            return None;
        }
        let tag_str = std::str::from_utf8(rest).ok()?;
        if tag_str.chars().any(char::is_control) {
            return None;
        }
        let speed_warn = if warn_kmh == 0 {
            0
        } else {
            warn_kmh.clamp(30, 150)
        };
        let cfg = Self {
            theme: theme % THEME_COUNT,
            clock_style: clock_style % CLOCK_STYLE_COUNT,
            gauge_style: gauge_style % GAUGE_STYLE_COUNT,
            unit_mph: (flags & 1) != 0,
            overspeed_pulse: (flags & 2) != 0,
            show_clock_hud: (flags & 4) != 0,
            speed_warn_kmh: speed_warn,
            rider_tag: tag_str.trim().to_owned(),
        };
        let auto_bright = (flags & 8) != 0;
        let rain_lock = (flags & 16) != 0;
        Some((cfg, rain_lock, auto_bright))
    }

    /// Encodes a full BLE extras opcode 12 packet.
    pub fn encode_ble(&self, rain_lock: bool, auto_bright: bool) -> Vec<u8> {
        let tag = Self::sanitize_tag(&self.rider_tag);
        let bytes = tag.as_bytes();
        let mut out = Vec::with_capacity(8 + bytes.len());
        out.push(12);
        out.push(1);
        out.push(self.theme % THEME_COUNT);
        out.push(self.clock_style % CLOCK_STYLE_COUNT);
        out.push(self.gauge_style % GAUGE_STYLE_COUNT);
        out.push(self.flags_byte(rain_lock, auto_bright));
        out.push(if self.speed_warn_kmh == 0 { 0 } else { self.speed_warn_kmh.clamp(30, 150) });
        out.push(bytes.len() as u8);
        out.extend_from_slice(bytes);
        out
    }
}

/// Snapshot of 0-60 km/h acceleration telemetry shown on the HUD.
#[derive(Clone, Copy, Debug, Default, Eq, PartialEq)]
pub struct DragSnapshot {
    /// Best real-ride 0-60 km/h time in tenths of a second (e.g. 48 = 4.8s), 0 = none.
    pub best_0_60_ds: u16,
    /// Last measured 0-60 km/h time in tenths of a second (includes demo when demo active).
    pub last_0_60_ds: u16,
    /// Currently running sprint time in tenths of a second, 0 when idle.
    pub live_ds: u16,
    /// True when standing still (<= 3 km/h) and ready for a launch.
    pub armed: bool,
}

impl DragSnapshot {
    pub fn format_ds(ds: u16) -> String {
        if ds == 0 {
            "--.-s".into()
        } else {
            format!("{}.{}s", ds / 10, ds % 10)
        }
    }
}

/// Real-time 0-60 km/h acceleration timer derived strictly from actual speed telemetry.
/// Real personal bests are strictly isolated from DEMO packets.
#[derive(Clone, Copy, Debug, Default)]
pub struct DragTimer {
    armed: bool,
    running: bool,
    run_demo: bool,
    start_ms: u64,
    live_ds: u16,
    last_0_60_ds: u16,
    best_0_60_ds: u16,
}

impl DragTimer {
    pub fn new(best_0_60_ds: u16) -> Self {
        Self {
            best_0_60_ds,
            ..Default::default()
        }
    }

    pub fn best_0_60_ds(&self) -> u16 {
        self.best_0_60_ds
    }

    /// Updates state from current speed (`speed_tenths` = km/h * 10).
    /// Returns `Some(new_best_ds)` whenever a real-ride personal record is broken.
    pub fn update(&mut self, now_ms: u64, speed_tenths: u16, has_speed: bool, demo: bool) -> Option<u16> {
        if !has_speed {
            self.running = false;
            self.live_ds = 0;
            return None;
        }
        // Stopped (<= 3.0 km/h): arm for next launch.
        if speed_tenths <= 30 {
            self.armed = true;
            self.running = false;
            self.live_ds = 0;
            return None;
        }
        // Launch detected (>= 6.0 km/h from armed standstill).
        if self.armed && !self.running && speed_tenths >= 60 {
            self.armed = false;
            self.running = true;
            self.run_demo = demo;
            self.start_ms = now_ms;
            self.live_ds = 0;
            return None;
        }
        if self.running {
            // Abort if mode switched mid-run or exceeded 25 seconds.
            if self.run_demo != demo {
                self.running = false;
                self.live_ds = 0;
                return None;
            }
            let elapsed_ms = now_ms.saturating_sub(self.start_ms);
            if elapsed_ms > 25_000 {
                self.running = false;
                self.live_ds = 0;
                return None;
            }
            let ds = ((elapsed_ms + 50) / 100).clamp(1, 250) as u16;
            self.live_ds = ds;
            if speed_tenths >= 600 {
                self.running = false;
                self.live_ds = 0;
                self.last_0_60_ds = ds;
                if !demo && (self.best_0_60_ds == 0 || ds < self.best_0_60_ds) {
                    self.best_0_60_ds = ds;
                    return Some(ds);
                }
            }
        }
        None
    }

    pub fn snapshot(&self) -> DragSnapshot {
        DragSnapshot {
            best_0_60_ds: self.best_0_60_ds,
            last_0_60_ds: self.last_0_60_ds,
            live_ds: self.live_ds,
            armed: self.armed,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn custom_ble_round_trip_and_sanitization() {
        let cfg = CustomConfig {
            theme: 2,
            clock_style: 3,
            gauge_style: 1,
            unit_mph: true,
            overspeed_pulse: false,
            show_clock_hud: true,
            speed_warn_kmh: 70,
            rider_tag: "SH150i · 43-D1".into(),
        };
        let encoded = cfg.encode_ble(true, false);
        assert_eq!(encoded[0], 12);
        let (decoded, rain, auto_b) = CustomConfig::decode_ble(&encoded[1..]).unwrap();
        assert_eq!(decoded, cfg);
        assert!(rain);
        assert!(!auto_b);
        // Reject bad version or control characters in tag.
        let mut bad = encoded.clone();
        bad[1] = 9;
        assert!(CustomConfig::decode_ble(&bad[1..]).is_none());
        let mut ctrl = encoded.clone();
        let last = ctrl.len() - 1;
        ctrl[last] = b'\n';
        assert!(CustomConfig::decode_ble(&ctrl[1..]).is_none());
    }

    #[test]
    fn speed_conversion_and_personal_overspeed() {
        let mut cfg = CustomConfig::default();
        cfg.speed_warn_kmh = 60;
        let slow = Navigation { flags: SPEED, speed_tenths: 580, ..Default::default() };
        let fast = Navigation { flags: SPEED, speed_tenths: 650, ..Default::default() };
        assert!(!cfg.is_overspeed(slow));
        assert!(cfg.is_overspeed(fast));
        assert_eq!(cfg.format_speed(fast), "65");
        cfg.unit_mph = true;
        assert_eq!(cfg.format_speed(fast), "40");
        assert_eq!(cfg.unit_label(), "mph");
    }

    #[test]
    fn drag_timer_measures_real_and_isolates_demo() {
        let mut timer = DragTimer::default();
        assert_eq!(timer.update(1000, 0, true, false), None);
        assert!(timer.snapshot().armed);
        assert_eq!(timer.update(1500, 80, true, false), None); // launch
        assert_eq!(timer.update(3500, 380, true, false), None);
        assert_eq!(timer.snapshot().live_ds, 20);
        assert_eq!(timer.update(6200, 610, true, false), Some(47)); // 4.7s real PR
        assert_eq!(timer.best_0_60_ds(), 47);

        // Demo run is faster (3.0s) -> updates last_0_60_ds only, never overwrites real PR!
        assert_eq!(timer.update(10_000, 0, true, true), None);
        assert_eq!(timer.update(10_500, 100, true, true), None);
        assert_eq!(timer.update(13_500, 620, true, true), None);
        assert_eq!(timer.snapshot().last_0_60_ds, 30);
        assert_eq!(timer.best_0_60_ds(), 47);
    }

    #[test]
    fn all_themes_and_names_are_valid() {
        for i in 0..THEME_COUNT {
            assert!(!theme_name(i).is_empty());
            assert_ne!(palette(i).accent, palette(i).bg);
        }
        for i in 0..CLOCK_STYLE_COUNT {
            assert!(!clock_style_name(i).is_empty());
        }
        for i in 0..GAUGE_STYLE_COUNT {
            assert!(!gauge_style_name(i).is_empty());
        }
    }
}
