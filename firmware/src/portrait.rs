//! Native 172x320 map dashboard; keep non-map upstream faces undistorted.
use crate::{
    map::MapTexture,
    navigation::{DEMO, GUIDANCE, SPEED, LIMIT, Maneuver, Navigation},
    screen::{blend, color, draw_portrait_map, DisplayState, Framebuffer, MapLayer, Update, SIZE},
    settings::View,
    text::{self, Face},
    views,
};
use embedded_graphics::{
    geometry::{OriginDimensions, Point, Size}, mono_font::{ascii::{FONT_10X20, FONT_6X10, FONT_8X13_BOLD}, MonoTextStyle},
    pixelcolor::Rgb565, prelude::*, text::{Alignment, Baseline, Text, TextStyleBuilder},
};
use std::convert::Infallible;

pub const WIDTH: u16 = 172;
pub const HEIGHT: u16 = 320;
pub const TOP: u16 = 74; // square face / bike layout
const MAP_TOP: usize = 72;
const MAP_END: usize = 302;
const SCENE_TOP: usize = 151;
const SCENE_FADE: usize = 24;
const BLACK: Rgb565 = color(0x0000);
const DIAL: Rgb565 = color(0x10a4);
const RIM: Rgb565 = color(0x3a6b);
const GREEN: Rgb565 = color(0x0d29);
const CYAN: Rgb565 = color(0x3f1f);
const AMBER: Rgb565 = color(0xfda6);
const RED: Rgb565 = color(0xf9a6);
const BG: Rgb565 = color(0x0022);
const WHITE: Rgb565 = color(0xffff);
const MUTED: Rgb565 = color(0x9d97);
const ACTIVE: Rgb565 = color(0x57d6);
/// Reuse the inactive square framebuffer. Return inclusive LCD row bounds.
/// A full frame is mandatory after any other consumer has used the scratch area.
pub fn dirty_rows(scratch: &mut [Rgb565], pixels: &[Rgb565], valid: bool) -> Option<(u16,u16)> {
    let w = WIDTH as usize;
    let old = &mut scratch[..pixels.len()];
    let (first, last) = if valid {
        let mut rows = old.chunks_exact(w).zip(pixels.chunks_exact(w)).enumerate();
        let first = rows.find(|(_, (a,b))| a != b)?.0;
        let last = rows.rfind(|(_, (a,b))| a != b).map_or(first, |(i,_)| i);
        (first, last)
    } else {
        (0, HEIGHT as usize - 1)
    };
    let span = first*w..(last+1)*w;
    old[span.clone()].copy_from_slice(&pixels[span]);
    Some((first as u16, last as u16))
}

pub struct Portrait { pub pixels: Vec<Rgb565>, now: u64, pin_label: String, pin_since:u64, street_label: String, street_since: u64, pub scrolling:bool, p: crate::custom::ThemePalette }
impl Default for Portrait {
    fn default() -> Self {
        let p = *crate::custom::palette(0);
        Self { pixels: vec![p.bg; usize::from(WIDTH) * usize::from(HEIGHT)], now: 0, pin_label:String::new(), pin_since:0, street_label:String::new(), street_since:0, scrolling:false, p }
    }
}
impl OriginDimensions for Portrait {
    fn size(&self) -> Size { Size::new(WIDTH.into(),HEIGHT.into()) }
}
impl DrawTarget for Portrait {
    type Color=Rgb565;
    type Error=Infallible;
    fn draw_iter<I: IntoIterator<Item=Pixel<Rgb565>>>(&mut self, pixels:I)->Result<(),Self::Error>{
        for Pixel(p,c) in pixels {
            if p.x>=0 && p.x<i32::from(WIDTH) && p.y>=0 && p.y<i32::from(HEIGHT) {
                self.pixels[p.y as usize*usize::from(WIDTH)+p.x as usize]=c;
            }
        }
        Ok(())
    }
}
impl Portrait {
    fn label(&mut self, s:&str, y:i32, font:&'static embedded_graphics::mono_font::MonoFont<'static>, ink:Rgb565) {
        let style=TextStyleBuilder::new().alignment(Alignment::Center).baseline(Baseline::Middle).build();
        let _=Text::with_text_style(s,Point::new(i32::from(WIDTH)/2,y),MonoTextStyle::new(font,ink),style).draw(self);
    }
    pub fn compose(&mut self, logical:&Framebuffer, state:&DisplayState, map:Option<&MapTexture>, has_scene:bool, now: u64){
        self.compose_with_sd(logical, state, map, has_scene, now, None);
    }

    pub fn compose_with_sd(
        &mut self,
        logical: &Framebuffer,
        state: &DisplayState,
        map: Option<&MapTexture>,
        has_scene: bool,
        now: u64,
        sd_wallpaper: Option<&[Rgb565]>,
    ) {
        self.now = now;
        self.scrolling = false;
        self.p = *state.custom.palette();
        let p = self.p;
        if state.destination.is_none() { self.pin_label.clear(); }
        if !state.navigation.is_some_and(|n| n.has(GUIDANCE)) { self.street_label.clear(); }
        if let Some(selected)=state.faces.launcher {
            self.pixels.fill(p.bg);
            let t = crate::faces::Time::new(state.faces.now);
            let head = if t.known { format!("{:02}:{:02} · Menu", t.hour, t.minute) } else { "MotoHUD Menu".into() };
            self.centered(Face::Medium, &head, 86, 22, 164, p.text);
            let sub = if !state.custom.rider_tag.is_empty() {
                state.custom.rider_tag.clone()
            } else {
                state.faces.phone_battery
                    .map(|b| format!("Pin ĐT {b}% · {}", if state.connected { "BLE" } else { "Chờ" }))
                    .unwrap_or_else(|| if state.connected { "BLE đã nối".into() } else { "Chạm để mở".into() })
            };
            self.centered_scrolled(Face::Small, &sub, 86, 46, 164, if state.connected { p.accent } else { p.muted });
            self.h_line(62, 12, p.rim);
            let labels = ["Bản đồ", "Chỉ đường", "Xe 3D", "Đồng hồ", "Thời tiết", "Nhạc"];
            let codes = ["01", "02", "03", "04", "05", "06"];
            let accents = [p.secondary, p.accent, p.warn, p.text, p.secondary, p.accent];
            for i in 0..6usize {
                let x = 4 + 84 * (i % 2);
                let y = 74 + 57 * (i / 2);
                let on = i == selected as usize;
                self.card_framed(x, y, x + 80, y + 51, 11, if on { p.primary } else { p.dial }, if on { p.accent } else { p.rim });
                self.centered(Face::Small, codes[i], x as i32 + 40, y as i32 + 15, 74, if on { p.text } else { accents[i] });
                self.centered(Face::Small, labels[i], x as i32 + 40, y as i32 + 35, 76, p.text);
            }
            let pct = (u32::from(state.light) * 100 / u32::from(crate::light::LEVELS.max(1))).min(100);
            self.card_framed(10, 260, 162, 304, 12, p.dial, p.rim);
            self.centered(Face::Small, &format!("Sáng {pct}% · Vuốt đóng"), 86, 282, 146, p.secondary);
            return;
        }
        if state.faces.panel && state.passkey.is_none() && state.update==Update::Idle {
            self.pixels.fill(p.bg);
            self.plate(64,7,108,11,2,p.rim);
            // 4-dot page indicator at top
            for dot in 0..4usize {
                let cx = 66 + dot * 13;
                self.plate(cx, 13, cx + 6, 16, 1, if dot == usize::from(state.panel_page) { p.accent } else { p.rim });
            }
            if state.panel_page == 1 {
                // Page 2: HÀNH TRÌNH · THẺ SD (Trip Computer, 0-60 Sprint, Oil Countdown & Blackbox)
                let head = if state.sd.recording { "● REC · HÀNH TRÌNH" } else { "HÀNH TRÌNH · SD" };
                self.centered(Face::Small, head, 86, 28, 164, if state.sd.recording { p.danger } else { p.accent });

                // ODO + Session Trip card
                self.card_framed(6, 40, 166, 112, 14, p.dial, p.accent);
                let odo = crate::trip::format_km(state.sd.odometer_m);
                self.centered(Face::Small, "ODO TỔNG", 86, 55, 148, p.muted);
                self.centered(Face::Medium, &odo, 86, 76, 150, p.text);
                let trip = crate::trip::format_km(state.sd.trip_m);
                let mins = state.sd.trip_sec / 60;
                self.centered(Face::Small, &format!("Chuyến {trip} · {mins}p"), 86, 98, 150, p.secondary);

                // 2-column telemetry: Max speed + 0-60 sprint | Oil change countdown
                self.card_framed(6, 118, 83, 188, 12, p.dial, p.rim);
                self.centered(Face::Small, "Max / 0-60", 44, 132, 72, p.muted);
                let vmax = state.sd.trip_max_kmh.max(state.sd.best_kmh);
                self.centered(Face::Medium, &format!("{vmax}"), 44, 154, 70, p.text);
                let sprint = if state.drag.live_ds > 0 {
                    crate::custom::DragSnapshot::format_ds(state.drag.live_ds)
                } else if state.drag.best_0_60_ds > 0 {
                    crate::custom::DragSnapshot::format_ds(state.drag.best_0_60_ds)
                } else if state.drag.last_0_60_ds > 0 {
                    crate::custom::DragSnapshot::format_ds(state.drag.last_0_60_ds)
                } else {
                    format!("TB {}", state.sd.avg_kmh())
                };
                self.centered(Face::Small, &sprint, 44, 176, 72, p.secondary);

                let oil_km = state.sd.oil_rem_km;
                let oil_col = if oil_km <= 0 { p.danger } else if oil_km <= 150 { p.warn } else { p.accent };
                self.card_framed(89, 118, 166, 188, 12, p.dial, if oil_km <= 150 { oil_col } else { p.rim });
                self.centered(Face::Small, "Thay nhớt", 127, 132, 70, p.muted);
                let oil_val = if oil_km <= 0 { "THAY!".into() } else { format!("{oil_km}km") };
                self.centered(Face::Medium, &oil_val, 127, 154, 70, oil_col);
                self.centered(Face::Small, "Chu kỳ 1500", 127, 176, 70, p.muted);

                // SD Storage & Blackbox summary card
                self.card_framed(6, 195, 166, 250, 12, p.dial, p.rim);
                let sd_line1 = if state.sd.sd_ready {
                    let gb = (state.sd.sd_total_mb + 512) / 1024;
                    if gb > 0 {
                        format!("SD {gb}GB · {} chuyến", state.sd.trips_count)
                    } else {
                        format!("SD {}MB · {} chuyến", state.sd.sd_total_mb, state.sd.trips_count)
                    }
                } else {
                    "Chưa gắn thẻ SD FAT32".into()
                };
                self.centered(Face::Small, &sd_line1, 86, 213, 152, if state.sd.sd_ready { p.accent } else { p.warn });
                let sd_line2 = format!("Ảnh nền: {} · Chụp: {}", state.sd.sd_faces_count, state.sd.shots_count);
                self.centered(Face::Small, &sd_line2, 86, 234, 152, p.muted);

                // Bottom action buttons: Custom Pro | Reset Oil
                self.card_framed(6, 258, 83, 308, 12, p.dial, p.secondary);
                self.centered(Face::Small, "Tùy biến ›", 44, 283, 72, p.secondary);
                self.card_framed(89, 258, 166, 308, 12, p.primary, p.accent);
                self.centered(Face::Small, "Reset nhớt", 127, 283, 72, p.text);
                return;
            }
            if state.panel_page == 2 {
                // Page 3: TÙY BIẾN · PRO (Interactive on-device theme, clock, gauge, unit & speed ceiling!)
                self.centered(Face::Small, "TÙY BIẾN · PRO", 86, 28, 164, p.accent);

                // Row 1 (y 40..106): Theme switcher with 6 live color dots
                self.card_framed(6, 40, 166, 106, 13, p.dial, p.accent);
                self.centered(Face::Small, "CHỦ ĐỀ MÀU (CHẠM)", 86, 54, 152, p.muted);
                self.centered(Face::Medium, p.name, 86, 75, 152, p.text);
                for i in 0..crate::custom::THEME_COUNT {
                    let sw = crate::custom::palette(i);
                    let x0 = 26 + usize::from(i) * 21;
                    let on = i == state.custom.theme;
                    self.plate(x0, 91, x0 + 15, 100, 3, if on { p.text } else { sw.rim });
                    self.plate(x0 + 2, 93, x0 + 13, 98, 2, sw.accent);
                }

                // Row 2 (y 113..176): Native Clock Style | Speed Gauge Style
                self.card_framed(6, 113, 83, 176, 12, p.dial, p.rim);
                self.centered(Face::Small, "Mặt đồng hồ", 44, 130, 72, p.muted);
                self.centered_scrolled(Face::Small, crate::custom::clock_style_name(state.custom.clock_style), 44, 154, 72, p.secondary);

                self.card_framed(89, 113, 166, 176, 12, p.dial, p.rim);
                self.centered(Face::Small, "Thanh tốc độ", 127, 130, 72, p.muted);
                self.centered_scrolled(Face::Small, crate::custom::gauge_style_name(state.custom.gauge_style), 127, 154, 72, p.accent);

                // Row 3 (y 183..246): Unit km/h-mph | Personal Speed Ceiling
                self.card_framed(6, 183, 83, 246, 12, p.dial, p.rim);
                self.centered(Face::Small, "Đơn vị", 44, 200, 72, p.muted);
                self.centered(Face::Medium, state.custom.unit_label(), 44, 224, 72, p.text);

                let warn_on = state.custom.speed_warn_kmh >= 30;
                self.card_framed(89, 183, 166, 246, 12, p.dial, if warn_on { p.warn } else { p.rim });
                self.centered(Face::Small, "Trần tốc độ", 127, 200, 72, p.muted);
                let ceil = if warn_on { format!("{}", state.custom.speed_warn_kmh) } else { "Tắt".into() };
                self.centered(Face::Medium, &ceil, 127, 224, 72, if warn_on { p.warn } else { p.muted });

                // Bottom action buttons: Back to Trip | System Pro
                self.card_framed(6, 258, 83, 308, 12, p.dial, p.rim);
                self.centered(Face::Small, "‹ Hành trình", 44, 283, 72, p.text);
                self.card_framed(89, 258, 166, 308, 12, p.primary, p.accent);
                self.centered(Face::Small, "Hệ thống ›", 127, 283, 72, p.text);
                return;
            }
            if state.panel_page == 3 {
                // Page 4: HỆ THỐNG PRO (Live FPS, Die Temp, RAM/PSRAM, Thermal Guard)
                self.centered(Face::Small, "HỆ THỐNG · PRO", 86, 28, 164, p.secondary);

                // 2-column hero metrics: Live FPS + Chip Die Temperature
                self.card_framed(6, 40, 83, 114, 14, p.dial, p.accent);
                self.centered(Face::Small, "Tốc độ hình", 44, 58, 70, p.muted);
                let fps_txt = if state.hw.fps > 0 { format!("{} FPS", state.hw.fps) } else { "60 Hz".into() };
                self.centered(Face::Medium, &fps_txt, 44, 86, 70, p.accent);

                let has_temp = state.hw.chip_temp_c != i8::MIN;
                let temp_col = if !has_temp { p.muted }
                    else if state.hw.chip_temp_c >= 75 { p.danger }
                    else if state.hw.chip_temp_c >= 68 { p.warn }
                    else { p.accent };
                self.card_framed(89, 40, 166, 114, 14, p.dial, if state.hw.thermal_throttled { temp_col } else { p.rim });
                self.centered(Face::Small, "Nhiệt độ", 127, 58, 70, p.muted);
                let temp_txt = if has_temp { format!("{}°C", state.hw.chip_temp_c) } else { "--°C".into() };
                self.centered(Face::Medium, &temp_txt, 127, 86, 70, temp_col);

                // Memory card: Internal SRAM + 8MB Octal PSRAM
                self.card_framed(6, 122, 166, 184, 12, p.dial, p.rim);
                self.centered(Face::Small, "ESP32-S3 · 240MHz · 2 nhân", 86, 140, 154, p.text);
                let psram_mb_t = (u32::from(state.hw.psram_kb) * 10) / 1024;
                let mem_txt = format!("RAM {}KB · PSRAM {}.{}MB", state.hw.internal_kb, psram_mb_t / 10, psram_mb_t % 10);
                self.centered(Face::Small, &mem_txt, 86, 165, 154, p.secondary);

                // Hardware protection & DMA status card
                self.card_framed(6, 192, 166, 250, 12, p.dial, if state.hw.thermal_throttled { p.warn } else { p.accent });
                let prot = if state.hw.thermal_throttled {
                    "⚠ Giảm sáng bảo vệ nhiệt"
                } else {
                    "● Chạm 2 lần mở màn hình"
                };
                self.centered(Face::Small, prot, 86, 211, 154, if state.hw.thermal_throttled { p.warn } else { p.accent });
                self.centered(Face::Small, "DMA 16KB · Bảo vệ nhiệt", 86, 234, 154, p.muted);

                // Bottom action buttons: Back to Status | Auto-Sleep preset cycle
                self.card_framed(6, 258, 83, 308, 12, p.primary, p.accent);
                self.centered(Face::Small, "‹ Trạng thái", 44, 283, 72, p.text);
                let slp_lbl = format!("Ngủ: {}", crate::touch::sleep_preset_label(state.auto_sleep_s));
                self.card_framed(89, 258, 166, 308, 12, p.dial, if state.auto_sleep_s > 0 { p.secondary } else { p.rim });
                self.centered(Face::Small, &slp_lbl, 127, 283, 72, if state.auto_sleep_s > 0 { p.secondary } else { p.muted });
                return;
            }
            // Page 0: TRẠNG THÁI + Quick Sleep & SD actions
            self.centered(Face::Small,"TRẠNG THÁI",86,28,160,p.secondary);
            self.card_framed(6,40,166,108,14,p.dial,if state.connected{p.accent}else{p.rim});
            let info=state.faces.phone.as_deref();
            let model=if !state.custom.rider_tag.is_empty() {
                state.custom.rider_tag.as_str()
            } else if state.connected {
                info.map_or("Chờ tên máy",|p|p.1.as_str())
            } else {
                "Chưa kết nối"
            };
            self.centered_scrolled(Face::Medium,model,86,64,150,p.text);
            self.centered(Face::Small,if state.connected{"● BLE đã kết nối"}else{"○ Mở app MotoHUD"},86,91,150,
                if state.connected{p.accent}else{p.warn});
            // 2-column cards: Phone Battery | Instant Sleep button (tap to sleep, double-tap to wake)
            let pin=state.faces.phone_battery.map(|b|format!("{b}%")).unwrap_or_else(||"--".into());
            let pct = (u32::from(state.light) * 100 / u32::from(crate::light::LEVELS.max(1))).min(100);
            self.card_framed(6,116,83,178,12,p.dial,p.rim);
            self.centered(Face::Small,"Pin ĐT",44,132,70,p.muted);
            self.centered(Face::Medium,&pin,44,158,70,p.accent);
            self.card_framed(89,116,166,178,12,p.primary,p.secondary);
            self.centered(Face::Small,"Tiết kiệm",127,132,70,p.secondary);
            self.centered(Face::Medium,"Ngủ",127,158,70,p.text);
            // SD card + Brightness + Date/Time card
            self.card_framed(6,186,166,250,12,p.dial,if state.sd.sd_ready { p.accent } else { p.rim });
            let sd_badge = if state.sd.sd_ready {
                let gb = (state.sd.sd_total_mb + 512) / 1024;
                let cap = if gb > 0 { format!("{gb}GB") } else { format!("{}MB", state.sd.sd_total_mb) };
                format!("SD {cap} · ODO {}", crate::trip::format_km(state.sd.odometer_m))
            } else {
                format!("Sáng {pct}% · {}", p.name)
            };
            self.centered_scrolled(Face::Small,&sd_badge,86,206,152,if state.sd.sd_ready { p.accent } else { p.text });
            let t = crate::faces::Time::new(state.faces.now);
            let dt = if t.known {
                format!("{:02}:{:02} · {:02}/{:02} · {pct}%", t.hour, t.minute, t.day, t.month)
            } else { format!("Sáng {pct}% · Chờ giờ") };
            self.centered(Face::Small,&dt,86,231,152,p.secondary);
            // Bottom 2 action buttons: Trip/SD Dashboard | Capture BMP Screenshot
            self.card_framed(6,258,83,308,12,p.primary,p.accent);
            self.centered(Face::Small,"Hành trình ›",44,283,72,p.text);
            self.card_framed(89,258,166,308,12,p.dial,p.secondary);
            self.centered(Face::Small,if state.sd.sd_ready {"Chụp SD"} else {"Tùy biến"},127,283,72,p.secondary);
            return;
        }
        if matches!(state.view,View::Map|View::Bike|View::Turn) && state.update == Update::Idle && state.passkey.is_none() && !state.lighting {
            let nav=state.navigation.unwrap_or_default();
            if let Some(pin)=state.destination.as_deref() {
                self.destination_card(pin,map);
            } else if !nav.has(GUIDANCE) && !nav.has(DEMO) && (!nav.has(SPEED)||nav.speed_tenths<40)
                && (state.view==View::Turn || nav.pose.is_none()) {
                self.pixels.fill(BG);
                let t = crate::faces::Time::new(state.faces.now);
                let top_status = if t.known {
                    format!("{:02}:{:02} · {}", t.hour, t.minute, if state.connected { "BLE" } else { "Độc lập" })
                } else if state.connected {
                    "BLE đã nối".into()
                } else {
                    "Chờ kết nối".into()
                };
                self.centered(Face::Small,&top_status,86,22,164,if state.connected {ACTIVE} else {MUTED});
                self.card_framed(8,52,164,230,16,DIAL,RIM);
                self.centered(Face::Small,"CHẾ ĐỘ LÁI",86,82,148,ACTIVE);
                self.centered(Face::Medium,state.view.label(),86,120,148,WHITE);
                self.h_line(148, 24, RIM);
                self.centered(Face::Small,"Chọn đích trên app",86,174,148,CYAN);
                self.centered(Face::Small,"hoặc chạy demo",86,200,148,MUTED);
                self.card_framed(16,262,156,304,14,DIAL,RIM);
                self.centered(Face::Small,"Chạm đáy · Menu",86,283,134,WHITE);
            } else if state.navigation.is_none() {
                self.waiting(state,nav);
            } else if state.view==View::Turn {
                self.native_turn(state,nav);
            } else {
                self.native_map(state,nav,map,(state.view==View::Bike && has_scene).then_some(logical));
            }
            self.shot_toast(state, now);
            return;
        }
        if state.update == Update::Idle && state.passkey.is_none() && !state.lighting {
            let nav = state.navigation.unwrap_or_default();
            if state.view == View::Clock {
                if let Some(wp) = sd_wallpaper.filter(|p| p.len() >= crate::trip::PORTRAIT_PIXELS) {
                    self.native_sd_wallpaper(state, wp);
                    self.shot_toast(state, now);
                    return;
                }
            }
            if state.view == View::Clock && state.faces.dial == crate::faces::Dial::Digital && state.faces.now.is_some() {
                self.native_digital_clock(state);
                self.shot_toast(state, now);
                return;
            }
            if !nav.has(GUIDANCE) && state.view == View::Weather {
                self.native_weather(state);
                self.shot_toast(state, now);
                return;
            }
            if !nav.has(GUIDANCE) && state.view == View::Music {
                self.native_music(state);
                self.shot_toast(state, now);
                return;
            }
        }
        self.pixels.fill(BG);
        // Interpolate without any second source image allocation. Each output
        // coordinate maps exactly into a square; no stretched roads or icons.
        let n=usize::from(SIZE);
        let w=usize::from(WIDTH);
        for y in 0..w {
            let sy=y*(n-1)*256/(w-1);
            let y0=sy/256; let y1=(y0+1).min(n-1);
            for x in 0..w {
                let sx=x*(n-1)*256/(w-1);
                let x0=sx/256; let x1=(x0+1).min(n-1);
                let a=blend(logical.pixels[y0*n+x1],logical.pixels[y0*n+x0],(sx%256) as u32);
                let b=blend(logical.pixels[y1*n+x1],logical.pixels[y1*n+x0],(sx%256) as u32);
                self.pixels[(usize::from(TOP)+y)*w+x]=blend(b,a,(sy%256) as u32);
            }
        }
        if state.lighting {
            let pct = (u32::from(state.light) * 100 / u32::from(crate::light::LEVELS.max(1))).min(100);
            let title = if state.auto_bright { "Độ sáng · Tự động" } else { "Độ sáng" };
            self.centered(Face::Medium, title, 86, 20, 164, ACTIVE);
            self.centered(Face::Medium, &format!("{pct}%"), 86, 44, 164, WHITE);
            self.plate(16, 58, 156, 65, 3, DIAL);
            let fill_w = (140 * pct as usize / 100).max(6);
            self.plate(16, 58, 16 + fill_w, 65, 3, CYAN);
            self.card_framed(10, 256, 162, 308, 12, DIAL, RIM);
            self.centered(Face::Small, "Chạm trên / dưới", 86, 272, 146, CYAN);
            self.centered(Face::Small, "Vuốt xuống để đóng", 86, 294, 146, MUTED);
            return;
        }
        if state.passkey.is_some() {
            self.card_framed(10, 12, 162, 56, 12, DIAL, ACTIVE);
            self.centered(Face::Medium, "Ghép đôi BLE", 86, 34, 146, ACTIVE);
            self.card_framed(10, 264, 162, 308, 12, DIAL, RIM);
            self.centered(Face::Small, "Nhập mã trên điện thoại", 86, 286, 146, CYAN);
            return;
        }
        if state.update != Update::Idle {
            self.card_framed(10, 12, 162, 56, 12, DIAL, AMBER);
            self.centered(Face::Medium, "Cập nhật OTA", 86, 34, 146, AMBER);
            self.card_framed(10, 264, 162, 308, 12, DIAL, RIM);
            self.centered(Face::Small, "Không tắt nguồn ESP32", 86, 286, 146, WHITE);
            return;
        }
        if state.view == View::Clock {
            self.card_framed(12, 10, 160, 56, 12, DIAL, RIM);
            self.centered(Face::Small, if state.connected { "● BLE · Chạm đổi mặt" } else { "Chạm giữa · Đổi mặt" }, 86, 24, 144, if state.connected { ACTIVE } else { CYAN });
            let sub_top = state.faces.phone_battery.map(|b| format!("Pin ĐT {b}%"))
                .unwrap_or_else(|| if state.connected { "Đã đồng bộ".into() } else { "Chạy giờ độc lập".into() });
            self.centered(Face::Small, &sub_top, 86, 44, 144, MUTED);
            self.card_framed(12, 256, 160, 310, 12, DIAL, RIM);
            if let Some(w) = &state.faces.weather {
                self.centered(Face::Small, &format!("{}°C · Mưa {}%", w.temperature, w.rain), 86, 272, 144, ACTIVE);
            } else {
                self.centered(Face::Small, "Vuốt trái/phải · Đổi app", 86, 272, 144, WHITE);
            }
            self.centered(Face::Small, "Chạm đáy · Menu", 86, 296, 144, CYAN);
            return;
        }
        let nav=state.navigation.unwrap_or_default();
        if !nav.has(GUIDANCE) && state.view==View::Weather {
            self.centered(Face::Medium,"Thời tiết",86,22,164,ACTIVE);
            if let Some(w)=&state.faces.weather {
                self.centered_scrolled(Face::Small,&w.place,86,50,164,WHITE);
                self.centered(Face::Medium,&format!("Mưa {}%",w.rain),86,269,164,CYAN);
            }else{
                self.centered(Face::Small,"GPS hoặc chọn nơi",86,270,164,AMBER);
            }
            self.centered(Face::Small,if state.connected {"Chạm để cập nhật"}else{"Kết nối MotoHUD"},86,298,166,MUTED);
            return;
        }
        if !nav.has(GUIDANCE) && state.view==View::Music {
            if let Some(song)=&state.faces.song {
                self.centered_scrolled(Face::Medium,&song.title,86,23,164,WHITE);
                self.centered_scrolled(Face::Small,&song.artist,86,51,164,ACTIVE);
                let t=state.faces.position;
                let status=if song.playing {"Đang phát"}else{"Tạm dừng"};
                self.centered(Face::Small,&format!("{status} · {}:{:02}",t/60,t%60),86,270,164,WHITE);
                self.centered(Face::Small,"Chạm nút để điều khiển",86,298,166,MUTED);
            }else{
                self.centered(Face::Medium,"Nhạc",86,34,164,ACTIVE);
                self.centered(Face::Small,"Cấp quyền trong app",86,273,164,AMBER);
                self.centered(Face::Small,"rồi phát một bài",86,297,164,WHITE);
            }
            return;
        }
        if nav.has(GUIDANCE){
            if nav.has(DEMO) {
                self.label(&format!("DEMO {}",nav.maneuver.label()),20,&FONT_8X13_BOLD,ACTIVE);
            } else {
                self.label(nav.maneuver.label(),20,&FONT_8X13_BOLD,ACTIVE);
            }
            let dist=if nav.meters>=1000 { format!("{:.1} km",nav.meters as f32/1000.0).replace(".",",") } else { format!("{} m",nav.meters) };
            self.label(&dist,47,&FONT_10X20,WHITE);
        }else{
            self.label("MOTOHUD",23,&FONT_10X20,WHITE);
            self.label(if state.waydial {"MAP LINK"} else if state.connected {"BLE LINK"} else {"CHO KET NOI"},49,&FONT_8X13_BOLD,if state.connected {ACTIVE}else{MUTED});
        }
        if nav.has(SPEED) {
            self.label(&format!("{} km/h",(u32::from(nav.speed_tenths)+5)/10),269,&FONT_10X20,WHITE);
        } else { self.label("-- km/h",269,&FONT_10X20,MUTED); }
        let status=if nav.has(DEMO) {"DEMO - KHONG GPS".to_string()} else if nav.has(LIMIT) && nav.speed_limit>0 {format!("GIOI HAN {} km/h",nav.speed_limit)} else if state.waydial {"OSM / MOTOHUD".to_string()} else if state.connected {"BLE DA KET NOI".to_string()} else {"MO APP MOTOHUD".to_string()};
        self.label(&status,299,&FONT_6X10,MUTED);
    }

    fn band(&mut self, top: usize, end: usize, ink: Rgb565) {
        let w=usize::from(WIDTH);
        self.pixels[top*w..end*w].fill(ink);
    }

    fn centered(&mut self, face: Face, value: &str, x:i32, y:i32, room:i32, ink:Rgb565) {
        let value=text::fit(face,value,room);
        let left=x-text::width(face,&value)/2;
        text::draw_into(&mut self.pixels, WIDTH as usize,face,&value,left,y,ink);
    }

    /// Like `centered`, but a value wider than `room` slides left instead of being cut with
    /// `…`, so a long street or alert name can be read entirely. Advances with `self.now`.
    fn centered_scrolled(&mut self, face: Face, value: &str, x: i32, y: i32, room: i32, ink: Rgb565) {
        let tw = text::width(face, value);
        if tw <= room {
            self.centered(face, value, x, y, room, ink);
            return;
        }
        let left = x - room / 2;
        let span = tw - room;
        self.scrolling=true;
        let phase = self.now % (span as u64 * 28 + 2200);
        let offset = (phase.saturating_sub(900) / 28).min(span as u64) as i32;
        text::draw_window(&mut self.pixels, WIDTH as usize, face, value, left-offset, y, ink,left,left+room);
    }

    fn number(&mut self, value: &str, x: i32, y: i32, room: i32, ink: Rgb565) {
        let face = [Face::Huge, Face::Large, Face::Medium, Face::Small].into_iter()
            .find(|face| text::width(*face, value) <= room).unwrap_or(Face::Small);
        self.centered(face, value, x, y, room, ink);
    }

    // Fast rounded rectangular surface using integer isqrt (no float sqrt per row).
    fn plate(&mut self, left: usize, top: usize, right: usize, bottom: usize, radius: usize, ink: Rgb565) {
        if left >= right || top >= bottom { return; }
        let w=WIDTH as usize;
        let r=radius.min((right-left)/2).min((bottom-top)/2);
        let r2 = r * r;
        for y in top..bottom {
            let dy=if y<top+r {top+r-y} else {(y+1).saturating_sub(bottom-r)};
            let inset=if dy==0 {0} else {r - (r2 - dy * dy).isqrt()};
            self.pixels[y*w+left+inset..y*w+right-inset].fill(ink);
        }
    }

    fn card_framed(&mut self, left: usize, top: usize, right: usize, bottom: usize, radius: usize, fill: Rgb565, border: Rgb565) {
        self.plate(left, top, right, bottom, radius, border);
        if right > left + 2 && bottom > top + 2 {
            self.plate(left + 1, top + 1, right - 1, bottom - 1, radius.saturating_sub(1), fill);
        }
    }

    fn h_line(&mut self, y: usize, inset: usize, ink: Rgb565) {
        let w = WIDTH as usize;
        if y < HEIGHT as usize && inset * 2 < w {
            self.pixels[y * w + inset..y * w + w - inset].fill(ink);
        }
    }

    fn native_digital_clock(&mut self, state: &DisplayState) {
        let p = self.p;
        self.pixels.fill(p.bg);
        let t = crate::faces::Time::new(state.faces.now);
        // Top status pill
        self.card_framed(8, 8, 164, 42, 11, p.dial, if state.rain_lock { p.warn } else if state.connected { p.accent } else { p.rim });
        let top = if state.rain_lock {
            "KHÓA MƯA · BLE".into()
        } else if !state.custom.rider_tag.is_empty() {
            state.custom.rider_tag.clone()
        } else if let Some(b) = state.faces.phone_battery {
            format!("● BLE · Pin {b}%")
        } else if state.connected {
            "● BLE đã kết nối".into()
        } else {
            "Chạy giờ độc lập".into()
        };
        self.centered_scrolled(Face::Small, &top, 86, 25, 148, if state.rain_lock { p.warn } else if state.connected { p.accent } else { p.muted });

        let hh = format!("{:02}", t.hour);
        let mm = format!("{:02}", t.minute);
        let date_str = t.date();

        match state.custom.clock_style % crate::custom::CLOCK_STYLE_COUNT {
            1 => {
                // Style 1: Tua máy Moto — Circular tachometer arc around digital time
                let cx = 86.0f32;
                let cy = 134.0f32;
                let mut layer = MapLayer { pixels: &mut self.pixels, width: WIDTH as i32 };
                layer.disc((cx, cy), 75.0, p.rim, 1.0);
                layer.disc((cx, cy), 72.0, p.dial, 1.0);
                layer.disc((cx, cy), 58.0, p.bg, 1.0);
                // 60 tachometer ticks around the bezel
                for i in 0..60usize {
                    let ang = (i as f32) * std::f32::consts::TAU / 60.0;
                    let (s, c) = ang.sin_cos();
                    let r_out = 70.0;
                    let r_in = if i % 5 == 0 { 60.0 } else { 64.0 };
                    let past = t.known && i <= t.second as usize;
                    let ink = if past {
                        if i >= 45 { p.warn } else { p.accent }
                    } else {
                        p.rim
                    };
                    let steps = if i % 5 == 0 { 5 } else { 3 };
                    for st in 0..=steps {
                        let r = r_in + (r_out - r_in) * (st as f32 / steps as f32);
                        let px = (cx + s * r).round() as i32;
                        let py = (cy - c * r).round() as i32;
                        if (0..i32::from(WIDTH)).contains(&px) && (0..i32::from(HEIGHT)).contains(&py) {
                            self.pixels[py as usize * usize::from(WIDTH) + px as usize] = ink;
                        }
                    }
                }
                self.centered(Face::Huge, &format!("{hh}:{mm}"), 86, 124, 108, p.text);
                self.centered(Face::Small, &format!("{:02}s · {}", t.second, p.name), 86, 155, 104, p.secondary);
                self.centered_scrolled(Face::Small, &date_str, 86, 224, 152, p.text);
                let sub = if let Some(w) = &state.faces.weather {
                    format!("{}°C · Mưa {}%", w.temperature, w.rain)
                } else if state.sd.sd_ready {
                    format!("ODO {}", crate::trip::format_km(state.sd.odometer_m))
                } else {
                    "Vuốt xuống · Tùy biến".into()
                };
                self.centered(Face::Small, &sub, 86, 248, 152, p.accent);
            }
            2 => {
                // Style 2: Tối giản Ultra — Apple Watch Ultra / Ducati stacked giant digits + vertical seconds bar
                self.card_framed(10, 52, 146, 222, 18, p.dial, p.rim);
                self.centered(Face::Giant, &hh, 78, 96, 120, p.text);
                self.centered(Face::Giant, &mm, 78, 154, 120, p.accent);
                self.centered_scrolled(Face::Small, &date_str, 78, 198, 124, p.secondary);
                // Sleek vertical 60-second rail on the right edge
                self.plate(154, 56, 162, 218, 3, p.dial);
                let fill_h = (162 * (t.second as usize + 1) / 60).clamp(6, 162);
                self.plate(154, 218 - fill_h, 162, 218, 3, p.secondary);

                let foot = if let Some(w) = &state.faces.weather {
                    format!("{}°C · Mưa {}% · Pin {}", w.temperature, w.rain,
                        state.faces.phone_battery.map(|b| format!("{b}%")).unwrap_or_else(|| "--".into()))
                } else if state.sd.sd_ready {
                    format!("ODO {} · Nhớt {}km", crate::trip::format_km(state.sd.odometer_m), state.sd.oil_rem_km)
                } else {
                    format!("Chủ đề: {}", p.name)
                };
                self.card_framed(10, 232, 162, 266, 11, p.dial, p.rim);
                self.centered_scrolled(Face::Small, &foot, 86, 249, 144, p.text);
            }
            3 => {
                // Style 3: Thể thao ODO — Moto Cockpit Telemetry Dashboard
                self.card_framed(8, 50, 164, 118, 14, p.dial, p.accent);
                self.centered(Face::Huge, &format!("{hh}:{mm}"), 62, 80, 100, p.text);
                let sec_pill = format!(":{:02}", t.second);
                self.centered(Face::Medium, &sec_pill, 134, 82, 46, p.secondary);
                self.centered_scrolled(Face::Small, &date_str, 86, 105, 146, p.muted);

                // 2x2 Moto Telemetry Grid: ODO | Oil | Max km/h | 0-60 Sprint
                self.card_framed(8, 125, 83, 192, 12, p.dial, p.rim);
                self.centered(Face::Small, "ODO", 45, 141, 68, p.muted);
                self.centered_scrolled(Face::Small, &crate::trip::format_km(state.sd.odometer_m), 45, 168, 68, p.text);

                let oil_col = if state.sd.oil_rem_km <= 0 { p.danger } else if state.sd.oil_rem_km <= 150 { p.warn } else { p.accent };
                self.card_framed(89, 125, 164, 192, 12, p.dial, if state.sd.oil_rem_km <= 150 { oil_col } else { p.rim });
                self.centered(Face::Small, "Nhớt còn", 126, 141, 68, p.muted);
                let oil_txt = if state.sd.sd_ready { format!("{}km", state.sd.oil_rem_km) } else { "Không SD".into() };
                self.centered(Face::Small, &oil_txt, 126, 168, 68, oil_col);

                self.card_framed(8, 198, 83, 264, 12, p.dial, p.rim);
                self.centered(Face::Small, "Max km/h", 45, 214, 68, p.muted);
                let vmax = state.sd.trip_max_kmh.max(state.sd.best_kmh);
                self.centered(Face::Medium, &format!("{vmax}"), 45, 240, 68, p.secondary);

                self.card_framed(89, 198, 164, 264, 12, p.dial, p.rim);
                self.centered(Face::Small, "0-60 km/h", 126, 214, 68, p.muted);
                let best_ds = if state.drag.best_0_60_ds > 0 { state.drag.best_0_60_ds } else { state.drag.last_0_60_ds };
                self.centered(Face::Small, &crate::custom::DragSnapshot::format_ds(best_ds), 126, 240, 68, p.accent);
            }
            _ => {
                // Style 0: Số lớn Pro (Default flagship)
                self.card_framed(8, 50, 164, 212, 18, p.dial, p.rim);
                self.centered(Face::Giant, &hh, 52, 104, 72, p.text);
                self.centered(Face::Giant, ":", 86, 100, 16, p.accent);
                self.centered(Face::Giant, &mm, 120, 104, 72, p.secondary);

                // Live 60-second progress bar
                self.plate(20, 142, 152, 147, 2, p.bg);
                let sec_w = (132 * (t.second as usize + 1) / 60).clamp(4, 132);
                self.plate(20, 142, 20 + sec_w, 147, 2, p.secondary);

                self.centered_scrolled(Face::Small, &date_str, 86, 168, 144, p.text);
                if let Some(w) = &state.faces.weather {
                    self.centered(Face::Small, &format!("{}°C · Mưa {}%", w.temperature, w.rain), 86, 193, 144, p.accent);
                } else {
                    self.centered(Face::Small, if state.auto_bright { "Tự sáng Ngày/Đêm" } else { "Chạm giữa: Đổi mặt" }, 86, 193, 144, p.muted);
                }

                // Bottom smart hint / ODO & Oil reminder card
                let oil_warn = state.sd.sd_ready && state.sd.oil_rem_km <= 150;
                self.card_framed(12, 222, 160, 264, 12, p.dial, if oil_warn { p.warn } else { p.rim });
                let mid_hint = if oil_warn {
                    if state.sd.oil_rem_km <= 0 {
                        "⚠ ĐẾN HẠN THAY NHỚT!".into()
                    } else {
                        format!("Nhớt còn {} km", state.sd.oil_rem_km)
                    }
                } else if state.sd.sd_ready {
                    format!("SD · ODO {}", crate::trip::format_km(state.sd.odometer_m))
                } else {
                    format!("{} · Vuốt xuống", p.name)
                };
                self.centered_scrolled(Face::Small, &mid_hint, 86, 243, 142, if oil_warn { p.warn } else if state.sd.sd_ready { p.accent } else { p.text });
            }
        }
        self.card_framed(16, 272, 156, 312, 12, p.primary, p.accent);
        self.centered(Face::Small, "Chạm đáy · Menu", 86, 292, 134, p.text);
    }

    fn native_sd_wallpaper(&mut self, state: &DisplayState, wp: &[Rgb565]) {
        self.pixels.copy_from_slice(&wp[..crate::trip::PORTRAIT_PIXELS]);
        // Dim top & bottom glass bands for crisp readability over any photo
        let w = WIDTH as usize;
        for y in 0..84 {
            for x in 0..w {
                self.pixels[y * w + x] = blend(BLACK, self.pixels[y * w + x], 150);
            }
        }
        for y in 262..HEIGHT as usize {
            for x in 0..w {
                self.pixels[y * w + x] = blend(BLACK, self.pixels[y * w + x], 165);
            }
        }
        let t = crate::faces::Time::new(state.faces.now);
        if t.known {
            self.centered(Face::Giant, &format!("{:02}:{:02}", t.hour, t.minute), 86, 36, 160, WHITE);
            let date = t.date();
            self.centered(Face::Small, &date, 86, 68, 156, ACTIVE);
        } else {
            self.centered(Face::Medium, "MotoHUD SD", 86, 40, 156, WHITE);
        }
        let sub = format!("Ảnh SD {}/{} · ODO {}", state.sd.sd_face_active, state.sd.sd_faces_count.max(1), crate::trip::format_km(state.sd.odometer_m));
        self.centered(Face::Small, &sub, 86, 280, 158, WHITE);
        self.centered(Face::Small, "Chạm giữa đổi ảnh · Đáy Menu", 86, 302, 158, CYAN);
    }

    fn shot_toast(&mut self, state: &DisplayState, now: u64) {
        if now < state.sd.shot_flash_until {
            self.card_framed(16, 6, 156, 36, 10, GREEN, ACTIVE);
            self.centered(Face::Small, &format!("✓ Lưu shot_{:04}.bmp", state.sd.shots_count), 86, 21, 134, WHITE);
        }
    }

    fn native_weather(&mut self, state: &DisplayState) {
        self.pixels.fill(BG);
        let t = crate::faces::Time::new(state.faces.now);
        let top = if state.rain_lock {
            "KHÓA MƯA".into()
        } else if t.known {
            format!("{:02}:{:02} · Thời tiết", t.hour, t.minute)
        } else {
            "Thời tiết".into()
        };
        self.centered(Face::Small, &top, 86, 16, 160, if state.rain_lock { AMBER } else { ACTIVE });

        if let Some(w) = &state.faces.weather {
            self.card_framed(8, 30, 164, 174, 16, DIAL, RIM);
            self.centered_scrolled(Face::Small, &w.place, 86, 48, 146, CYAN);
            self.centered(Face::Giant, &format!("{}°", w.temperature), 86, 94, 146, WHITE);
            self.centered_scrolled(Face::Small, &w.name, 86, 134, 146, WHITE);
            self.centered(Face::Small, &format!("{}°–{}° · Mưa {}%", w.low, w.high, w.rain), 86, 156, 146, if w.rain >= 50 { AMBER } else { ACTIVE });

            // 3-column native hourly forecast cards
            for (i, h) in w.hours.iter().enumerate() {
                let x = 6 + i * 54;
                self.card_framed(x, 184, x + 50, 266, 11, DIAL, RIM);
                self.centered(Face::Small, &format!("{}h", h.hour), x as i32 + 25, 204, 46, MUTED);
                self.centered(Face::Medium, &format!("{}°", h.temperature), x as i32 + 25, 240, 46, WHITE);
            }
        } else {
            self.card_framed(8, 48, 164, 240, 16, DIAL, RIM);
            self.centered(Face::Medium, "Chưa có dữ liệu", 86, 116, 148, WHITE);
            self.centered(Face::Small, "Bật GPS hoặc chọn nơi", 86, 150, 148, AMBER);
            self.centered(Face::Small, "trong app MotoHUD", 86, 174, 148, MUTED);
        }

        self.card_framed(12, 276, 160, 312, 12, DIAL, RIM);
        self.centered(Face::Small, if state.connected { "Chạm giữa · Cập nhật" } else { "Kết nối MotoHUD" }, 86, 294, 144, CYAN);
    }

    fn native_music(&mut self, state: &DisplayState) {
        self.pixels.fill(BG);
        let t = crate::faces::Time::new(state.faces.now);
        let top = if state.rain_lock {
            "KHÓA MƯA · Nhạc".into()
        } else if t.known {
            format!("{:02}:{:02} · Nhạc", t.hour, t.minute)
        } else {
            "Trình phát nhạc".into()
        };
        self.centered(Face::Small, &top, 86, 16, 160, if state.rain_lock { AMBER } else { ACTIVE });

        if let Some(song) = &state.faces.song {
            // Song title + artist card
            self.card_framed(8, 30, 164, 126, 14, DIAL, RIM);
            self.centered_scrolled(Face::Medium, &song.title, 86, 54, 146, WHITE);
            self.centered_scrolled(Face::Small, &song.artist, 86, 80, 146, ACTIVE);
            // Repeat pill aligned with button code 6 (logical y=45 -> screen_y ~ 106)
            let rep_label = if song.repeat { "Lặp: Bật (1)" } else { "Lặp: Tắt" };
            self.card_framed(36, 94, 136, 118, 9, if song.repeat { GREEN } else { BG }, if song.repeat { ACTIVE } else { RIM });
            self.centered(Face::Small, rep_label, 86, 106, 94, WHITE);

            // Progress bar & time
            let pos = state.faces.position;
            let dur = song.duration.max(1);
            self.plate(12, 134, 160, 140, 3, DIAL);
            let bar_w = ((148 * pos.min(dur) as usize) / dur as usize).max(4);
            self.plate(12, 134, 12 + bar_w, 140, 3, CYAN);
            self.centered(Face::Small, &format!("{}:{:02} / {}:{:02}", pos / 60, pos % 60, song.duration / 60, song.duration % 60), 86, 152, 154, MUTED);

            // Tactile glove-sized transport buttons aligned 1:1 with faces::button(x, y):
            // Prev (x=50->36, y=147->179), Play/Pause (x=120->86, y=147->179), Next (x=189->136, y=147->179)
            self.card_framed(8, 164, 58, 204, 12, DIAL, RIM);
            self.centered(Face::Medium, "<<", 33, 184, 46, WHITE);
            self.card_framed(62, 160, 110, 208, 14, GREEN, ACTIVE);
            self.centered(Face::Medium, if song.playing { "||" } else { ">" }, 86, 184, 44, WHITE);
            self.card_framed(114, 164, 164, 204, 12, DIAL, RIM);
            self.centered(Face::Medium, ">>", 139, 184, 46, WHITE);

            // Volume buttons aligned with faces::button(66, 198 -> x=47, y=216) & (173, 198 -> x=124, y=216)
            self.card_framed(12, 214, 80, 250, 11, DIAL, RIM);
            self.centered(Face::Small, "Âm -", 46, 232, 62, CYAN);
            self.card_framed(92, 214, 160, 250, 11, DIAL, RIM);
            self.centered(Face::Small, "Âm +", 126, 232, 62, CYAN);

            self.centered(Face::Small, &format!("Âm lượng {}%", song.volume), 86, 272, 154, MUTED);
            self.centered(Face::Small, "Chạm đáy · Menu", 86, 298, 154, CYAN);
        } else {
            self.card_framed(8, 48, 164, 240, 16, DIAL, RIM);
            self.centered(Face::Medium, "Chưa phát nhạc", 86, 114, 148, WHITE);
            self.centered(Face::Small, "Cấp quyền thông báo", 86, 148, 148, AMBER);
            self.centered(Face::Small, "rồi phát một bài", 86, 172, 148, MUTED);
            self.card_framed(16, 274, 156, 312, 12, DIAL, RIM);
            self.centered(Face::Small, "Chạm đáy · Menu", 86, 293, 134, CYAN);
        }
    }

    fn status(&mut self, state: &DisplayState, nav: Navigation) {
        let p = self.p;
        self.band(0, 19, BLACK);
        if nav.has(DEMO) {
            let txt = if state.drag.live_ds > 0 {
                format!("DEMO · 0-60: {}", crate::custom::DragSnapshot::format_ds(state.drag.live_ds))
            } else {
                "DEMO · KHÔNG GPS".into()
            };
            self.centered(Face::Small, &txt, 86, 9, 164, p.warn);
            return;
        }
        if state.hw.thermal_throttled {
            let txt = if state.hw.chip_temp_c != i8::MIN {
                format!("⚠ NÓNG {}°C · GIẢM SÁNG", state.hw.chip_temp_c)
            } else { "⚠ BẢO VỆ NHIỆT".into() };
            self.centered(Face::Small, &txt, 86, 9, 164, p.warn);
            return;
        }
        if state.drag.live_ds > 0 {
            let txt = format!("⚡ 0-60: {}", crate::custom::DragSnapshot::format_ds(state.drag.live_ds));
            self.centered(Face::Small, &txt, 86, 9, 164, p.secondary);
            return;
        }
        if state.rain_lock {
            let clock = crate::faces::Time::new(state.faces.now);
            let txt = if clock.known {
                format!("{:02}:{:02} · KHÓA MƯA", clock.hour, clock.minute)
            } else { "KHÓA MƯA · BLE".into() };
            self.centered(Face::Small, &txt, 86, 9, 164, p.warn);
            return;
        }
        if !state.custom.show_clock_hud && !state.custom.rider_tag.is_empty() {
            self.centered_scrolled(Face::Small, &state.custom.rider_tag, 86, 9, 164, p.accent);
            return;
        }
        let clock = crate::faces::Time::new(state.faces.now);
        let bat = state.faces.phone_battery;
        let (text, ink) = match (clock.known, bat) {
            (true, Some(b)) => (format!("{:02}:{:02} · Pin {b}%", clock.hour, clock.minute), if b <= 15 { p.warn } else { p.accent }),
            (true, None) => (format!("{:02}:{:02} · {}", clock.hour, clock.minute, if state.connected { "BLE" } else { "CHỜ" }), if state.connected { p.accent } else { p.muted }),
            (false, Some(b)) => (format!("BLE · Pin ĐT {b}%"), if b <= 15 { p.warn } else { p.accent }),
            (false, None) => (if state.connected { "MOTOHUD · BLE".into() } else { "CHƯA KẾT NỐI".into() }, p.muted),
        };
        self.centered(Face::Small, &text, 86, 9, 164, ink);
    }

    fn street<'a>(&self, state: &'a DisplayState, nav: Navigation) -> &'a str {
        if !nav.has(DEMO) {
            if let Some(street)=state.waze.as_deref().map(|w|w.next_street.as_str()).filter(|v|!v.is_empty()) {
                return street;
            }
        }
        if let Some(guide) = state.guide.as_deref() {
            if (!nav.has(DEMO) || guide.source == 2) && !guide.street.is_empty() {
                return guide.street.as_str();
            }
        }
        match nav.maneuver {
            Maneuver::Straight=>"Đi thẳng", Maneuver::Left=>"Rẽ trái", Maneuver::Right=>"Rẽ phải",
            Maneuver::Roundabout=>"Vòng xuyến", Maneuver::UTurnLeft|Maneuver::UTurnRight=>"Quay đầu",
            Maneuver::Arrived=>"Đã đến nơi",
        }
    }

    /// Scrolls a street label smoothly while preserving its phase across BLE updates.
    fn street_scrolled(&mut self, face: Face, text: &str, x: i32, y: i32, room: i32, ink: Rgb565) {
        if self.street_label != text {
            self.street_label.clear();
            self.street_label.push_str(text);
            self.street_since = self.now;
        }
        let saved = self.now;
        self.now = saved.saturating_sub(self.street_since);
        self.centered_scrolled(face, text, x, y, room, ink);
        self.now = saved;
    }

    fn arrow(&mut self,state:&DisplayState,nav:Navigation,x:f32,y:f32,r:f32) {
        let waze=if nav.has(DEMO) {None} else {state.waze.as_deref()};
        let code = if waze.is_some_and(|w| w.turn != 0) {
            views::turn_code(waze, nav)
        } else if !nav.has(DEMO) {
            match state.guide.as_deref().map(|g| g.detail_turn) {
                Some(c) if (1..=20).contains(&c) => c,
                _ => views::turn_code(waze, nav),
            }
        } else {
            views::turn_code(waze, nav)
        };
        views::turn_arrow_into(&mut self.pixels,WIDTH as usize,code,0,x,y,r);
    }

    fn header(&mut self, state:&DisplayState, nav:Navigation) {
        self.band(19,MAP_TOP,BLACK);
        if nav.has(GUIDANCE) {
            self.arrow(state,nav,29.0,37.0,19.0);
            if nav.maneuver==Maneuver::Arrived {
                self.centered(Face::Medium,"Đã đến nơi",106,38,117,WHITE);
            } else {
                if nav.meters==0 && matches!(nav.maneuver,Maneuver::Left|Maneuver::Right|Maneuver::UTurnLeft|Maneuver::UTurnRight){
                    self.centered(Face::Medium,"Ngay",106,37,116,ACTIVE);
                }else{
                    self.number(&views::metres(nav.meters),106,37,116,WHITE);
                }
            }
            let st = self.street(state,nav).to_owned();
            self.street_scrolled(Face::Small,&st,86,62,164,CYAN);
        } else {
            self.centered(Face::Medium,if nav.has(SPEED) {"Đang di chuyển"}else{"Chờ GPS"},86,39,164,WHITE);
        }
    }

    fn limit(&mut self, nav:Navigation,x:i32,y:i32,r:f32) {
        if nav.has(LIMIT) && nav.speed_limit>0 {
            views::limit_into(&mut self.pixels,WIDTH as usize,x,y,nav.speed_limit,r,false);
        }
    }

    fn speed_value(&mut self, state: &DisplayState, nav: Navigation, x: i32, y: i32, unit_y: i32, room: i32, ink: Rgb565) {
        let val = state.custom.format_speed(nav);
        self.number(&val, x, y, room, ink);
        self.centered(Face::Small, state.custom.unit_label(), x, unit_y, room, self.p.muted);
    }

    fn dial(&mut self, state: &DisplayState, nav: Navigation, x: i32, y: i32, r: f32) {
        let p = self.p;
        let over = state.custom.is_overspeed(nav);
        let mut layer = MapLayer { pixels: &mut self.pixels, width: WIDTH as i32 };
        layer.disc((x as f32, y as f32 + 2.0), r + 1.0, BLACK, 0.5);
        layer.disc((x as f32, y as f32), r, if over { p.text } else { p.rim }, 1.0);
        layer.disc((x as f32, y as f32), r - 2.0, if over { p.danger } else { p.dial }, 1.0);
        self.speed_value(state, nav, x, y - 7, y + 20, (r * 1.7) as i32, p.text);
    }

    fn alert_icon(&mut self,alert:&views::Ahead,x:i32,y:i32,r:f32) {
        alert.icon_into(&mut self.pixels,WIDTH as usize,x,y,r);
    }

    fn alert_distance(&mut self,alert:&views::Ahead,x:i32,y:i32,room:i32) {
        if let Some(distance)=alert.distance() {
            self.number(&distance,x,y,room,WHITE);
        } else {
            self.centered_scrolled(Face::Small,&alert.label,x,y,room,AMBER);
        }
    }

    fn small_alert(&mut self,alert:&views::Ahead,y:usize) {
        self.plate(8,y,164,y+29,12,DIAL);
        self.alert_icon(alert,25,y as i32+14,11.0);
        let distance=alert.distance().unwrap_or_default();
        let room=121-text::width(Face::Small,&distance)-5;
        let name=text::fit(Face::Small,&alert.label,room.max(10));
        self.centered_scrolled(Face::Small,&format!("{name} {distance}"),100,y as i32+14,124,WHITE);
    }

    pub fn touch_feedback(&mut self,status:u32) {
        match status {
            1|2=>{
                self.plate(16,286,155,311,8,BLACK);
                self.label(if status==1 {"TOUCH I2C"}else{"TOUCH XY"},299,&FONT_8X13_BOLD,AMBER);
            }
            3=>self.plate(56,1,115,5,2,ACTIVE),
            _=>{}
        }
    }

    fn destination_card(&mut self, pin:&(u8,Option<u8>,String), map:Option<&MapTexture>){
        self.pixels.fill(BG);
        self.centered(Face::Small,"ĐIỂM ĐẾN",86,17,164,ACTIVE);
        // Repeated BLE heartbeats and map/stage changes keep the same scroll position.
        if self.pin_label != pin.2 {
            self.pin_label.clone_from(&pin.2);
            self.pin_since=self.now;
        }
        let now=self.now;
        self.now=now.saturating_sub(self.pin_since);
        self.centered_scrolled(Face::Medium,&pin.2,86,45,164,WHITE);
        self.now=now;
        let ground=map.filter(|m|pin.1==Some(m.id()));
        if let Some(tex)=ground {
            for y in 0..200usize {
                for x in 0..172usize {
                    self.pixels[(y+66)*172+x]=color(tex.preview_pixel(x+26,y+12));
                }
            }
        }
        let mut layer=MapLayer{pixels:&mut self.pixels,width:172};
        layer.triangles(&[[ (70.0,150.0),(102.0,150.0),(86.0,166.0) ]],RED);
        layer.disc((86.0,140.0),19.0,RED,1.0);
        layer.disc((86.0,140.0),8.0,WHITE,1.0);
        if ground.is_none(){self.centered(Face::Small,"Chưa có nền bản đồ",86,204,166,MUTED);}
        let status=match pin.0 {
            1=>"Xem trước",2=>"Chờ GPS",3=>"Đang tính tuyến",4=>"Lỗi tính tuyến",_=>"Kiểm tra vị trí",
        };
        self.centered(Face::Medium,status,86,281,164,if pin.0==4 {AMBER}else{CYAN});
        self.centered(Face::Small,if ground.is_some(){"© OpenStreetMap"}else{"MOTOHUD"},86,307,166,MUTED);
    }

    fn waiting(&mut self,state:&DisplayState,nav:Navigation) {
        self.pixels.fill(BLACK);
        self.status(state,nav);
        self.arrow(state,Navigation{maneuver:Maneuver::Straight,..Default::default()},86.0,101.0,36.0);
        self.centered(Face::Medium,if state.connected {"Chờ dữ liệu"} else {"Chưa kết nối"},86,167,164,WHITE);
        self.centered(Face::Small,"Mở MotoHUD",86,193,164,CYAN);
        self.centered(Face::Small,"trên điện thoại",86,210,164,MUTED);
    }

    fn footer(&mut self,state:&DisplayState,nav:Navigation,matching:bool,map_view:bool) {
        let p = self.p;
        self.band(MAP_END,HEIGHT as usize,BLACK);
        self.h_line(MAP_END, 0, p.rim);
        if nav.has(GUIDANCE) {
            if let Some(guide) = state.guide.as_deref().filter(|g| (!nav.has(DEMO) || g.source == 2) && !g.eta.is_empty()) {
                self.centered_scrolled(Face::Small, &guide.eta, 86, 311, 164, p.accent);
                return;
            }
        }
        let label=if nav.has(DEMO) {"TUYẾN MÔ PHỎNG"} else if map_view && matching {"© OpenStreetMap"} else if map_view {
            if nav.pose.is_none() && nav.route.is_empty() {"Chờ GPS / bản đồ"} else {"Chờ nền bản đồ"}
        } else if !state.custom.rider_tag.is_empty() {
            state.custom.rider_tag.as_str()
        } else if state.connected {"BLE · MOTOHUD"} else {"Chưa kết nối"};
        self.centered_scrolled(Face::Small,label,86,311,164,p.muted);
    }

    fn native_turn(&mut self,state:&DisplayState,nav:Navigation) {
        let p = self.p;
        self.pixels.fill(BLACK);
        self.status(state,nav);
        self.header(state,nav);
        let signs=views::Signs::of(state,nav);
        let primary=signs.main.as_ref().or(signs.small.as_ref());
        let secondary=if signs.main.is_some(){signs.small.as_ref()}else{None};
        let limit=nav.has(LIMIT) && nav.speed_limit>0;
        let over=state.custom.is_overspeed(nav);
        let speed_ink=if over{p.danger}else{p.text};
        if let Some(a)=primary {
            if limit {
                self.limit(nav,43,130,37.0);
                self.speed_value(state,nav,43,194,225,77,speed_ink);
            } else {
                self.speed_value(state,nav,43,129,158,77,speed_ink);
            }
            self.alert_icon(a,129,130,37.0);
            self.alert_distance(a,129,194,81);
            if a.distance().is_some() {
                self.centered_scrolled(Face::Small,&a.label,129,225,81,p.warn);
            }
        } else if limit {
            self.limit(nav,86,130,45.0);
            self.speed_value(state,nav,86,218,252,145,speed_ink);
        } else {
            let speed=state.custom.format_speed(nav);
            let face=if text::width(Face::Giant,&speed)<=158 {Face::Giant}else{Face::Huge};
            self.centered(face,&speed,86,162,158,speed_ink);
            self.centered(Face::Medium,state.custom.unit_label(),86,213,100,p.muted);
        }
        if let Some(a)=secondary {self.small_alert(a,267);}
        self.speed_bar(state, nav, 296);
        self.overspeed_pulse(state, nav);
        self.footer(state,nav,false,false);
    }

    /// Customizable speed bar (0..100 km/h): 0 = 16-segment Sport, 1 = Smooth Neon racing bar, 2 = Minimal (off).
    fn speed_bar(&mut self, state: &DisplayState, nav: Navigation, y: usize) {
        if !nav.has(SPEED) || y + 4 >= HEIGHT as usize { return; }
        let style = state.custom.gauge_style % crate::custom::GAUGE_STYLE_COUNT;
        if style == 2 { return; }
        let p = self.p;
        let kmh = ((nav.speed_tenths + 5) / 10).min(100) as usize;
        let over = state.custom.is_overspeed(nav);
        let w = WIDTH as usize;
        if style == 1 {
            // Smooth Neon continuous racing bar with crisp white peak tip
            let x0 = 6usize;
            let bar_len = 160usize;
            let fill = (kmh * bar_len / 100).min(bar_len);
            for row in y..y + 4 {
                self.pixels[row * w + x0..row * w + x0 + bar_len].fill(p.dial);
                for dx in 0..fill {
                    let ink = if over || dx >= 130 { p.danger }
                        else if dx >= 92 { p.warn }
                        else if dx >= 50 { p.secondary }
                        else { p.accent };
                    self.pixels[row * w + x0 + dx] = ink;
                }
                if fill >= 3 {
                    self.pixels[row * w + x0 + fill - 2..row * w + x0 + fill].fill(p.text);
                }
            }
            return;
        }
        let segments = 16usize;
        let lit = (kmh * segments + 50) / 100;
        for i in 0..segments {
            let x0 = 6 + i * 10;
            let x1 = x0 + 8;
            let ink = if i < lit {
                if over || i >= 13 { p.danger }
                else if i >= 9 { p.warn }
                else if i >= 5 { p.secondary }
                else { p.accent }
            } else {
                p.dial
            };
            for row in y..y + 4 {
                self.pixels[row * w + x0..row * w + x1].fill(ink);
            }
        }
    }

    /// Peripheral-vision crimson edge pulse when exceeding a road limit or personal speed ceiling.
    fn overspeed_pulse(&mut self, state: &DisplayState, nav: Navigation) {
        if !state.custom.overspeed_pulse || !state.custom.is_overspeed(nav) || (self.now / 260) % 2 != 0 { return; }
        let danger = self.p.danger;
        let w = WIDTH as usize;
        for y in 20..MAP_END {
            let row = y * w;
            self.pixels[row] = danger;
            self.pixels[row + 1] = danger;
            self.pixels[row + w - 2] = danger;
            self.pixels[row + w - 1] = danger;
        }
    }

    fn native_map(&mut self,state:&DisplayState,nav:Navigation,map:Option<&MapTexture>,scene:Option<&Framebuffer>) {
        if !nav.has(DEMO) && nav.route.is_empty() && !nav.pose.is_some_and(|pose| map.is_some_and(|m| pose.id==m.id())) {
            self.native_turn(state,nav);
            return;
        }
        let matching=map.filter(|map| nav.pose.is_some_and(|pose| pose.id==map.id()));
        let w=WIDTH as usize;
        let bike=scene.is_some();
        let start=if !bike && nav.has(GUIDANCE) { 62 } else { 19 };
        let end=if bike {SCENE_TOP+SCENE_FADE}else{MAP_END};
        draw_portrait_map(&mut self.pixels[start*w..end*w],w,nav,f32::from(state.travelled_dm)/10.0,matching);
        if let Some(scene)=scene {
            // Keep the portrait ground in the upper viewport. Blend it into the
            // original moving road/vehicle frames with no hard rectangular seam.
            let n=SIZE as usize;
            for y in SCENE_TOP..MAP_END {
                let sy=(n-1)*256-(MAP_END-1-y)*n*256/w;
                let y0=sy/256; let y1=(y0+1).min(n-1);
                let alpha=((y-SCENE_TOP)*256/SCENE_FADE).min(256) as u32;
                for x in 0..w {
                    let sx=x*(n-1)*256/(w-1);
                    let x0=sx/256; let x1=(x0+1).min(n-1);
                    let a=blend(scene.pixels[y0*n+x1],scene.pixels[y0*n+x0],(sx%256) as u32);
                    let b=blend(scene.pixels[y1*n+x1],scene.pixels[y1*n+x0],(sx%256) as u32);
                    let p=y*w+x;
                    self.pixels[p]=blend(blend(b,a,(sy%256) as u32),self.pixels[p],alpha);
                }
            }
        }
        self.status(state,nav);
        let signs=views::Signs::of(state,nav);
        let primary=signs.main.as_ref().or(signs.small.as_ref());
        let secondary=if signs.main.is_some(){signs.small.as_ref()}else{None};
        let p = self.p;
        if bike {
            self.limit(nav,37,76,32.0);
            if let Some(a)=primary {
                self.alert_icon(a,37,151,32.0);
                self.plate(3,188,71,231,9,p.dial);
                self.alert_distance(a,37,200,64);
                if a.distance().is_some(){self.centered_scrolled(Face::Small,&a.label,37,221,64,p.warn);}
            }
            if nav.has(GUIDANCE) {
                self.card_framed(103,43,169,128,10,p.primary,p.accent);
                self.arrow(state,nav,136.0,67.0,16.0);
                if nav.maneuver==Maneuver::Arrived {
                    self.centered(Face::Small,"Đến nơi",136,101,60,p.text);
                } else {
                    self.number(&views::metres(nav.meters),136,101,60,p.text);
                }
                self.card_framed(5,20,167,37,7,p.dial,p.rim);
                let st = self.street(state,nav).to_owned();
                self.street_scrolled(Face::Small,&st,86,28,154,p.secondary);
            }
            let over = state.custom.is_overspeed(nav);
            self.card_framed(103,213,169,273,10,if over{p.danger}else{p.primary},if over{p.text}else{p.accent});
            self.speed_value(state,nav,136,235,260,62,p.text);
            if let Some(a)=secondary {self.small_alert(a,273);}
        } else {
            if nav.has(GUIDANCE) {
                let fast = nav.has(SPEED) && nav.speed_tenths >= 450;
                let urgent_dist = if fast { 100 } else { 50 };
                let urgent=nav.meters<=urgent_dist && nav.maneuver!=Maneuver::Straight && nav.maneuver!=Maneuver::Arrived;
                self.band(19,62,if urgent {p.urgent_bg} else {p.banner_bg});
                self.arrow(state,nav,22.0,40.0,18.0);
                let name=match nav.maneuver {
                    Maneuver::Straight=>"Đi thẳng", Maneuver::Left=>"Rẽ trái", Maneuver::Right=>"Rẽ phải",
                    Maneuver::Roundabout=>"Vòng xuyến", Maneuver::UTurnLeft|Maneuver::UTurnRight=>"Quay đầu",
                    Maneuver::Arrived=>"Đã đến nơi",
                };
                if nav.maneuver==Maneuver::Arrived {
                    self.centered(Face::Medium,name,104,40,125,p.text);
                } else {
                    self.centered(Face::Small,name,71,40,60,p.text);
                    self.number(&views::metres(nav.meters),136,40,66,if urgent {p.warn}else{p.text});
                }
                let bar_w = if nav.maneuver == Maneuver::Arrived {
                    172
                } else {
                    (172 * (300 - nav.meters.min(300) as usize)) / 300
                }.max(12);
                let bar_ink = if urgent { p.warn } else if nav.meters <= 180 { p.accent } else { p.secondary };
                self.pixels[60 * w..60 * w + bar_w].fill(bar_ink);
                self.pixels[61 * w..61 * w + bar_w].fill(bar_ink);
                let show_street_top = !nav.has(DEMO) || state.guide.as_deref().is_some_and(|g| g.source == 2 && !g.street.is_empty());
                if show_street_top {
                    self.band(0,19,BLACK);
                    let st = self.street(state,nav).to_owned();
                    self.street_scrolled(Face::Small,&st,86,9,164,p.secondary);
                }
            }
            // Leave the upper part of the route clear for distant bends.
            self.limit(nav,36,131,31.0);
            if let Some(a)=primary {
                self.alert_icon(a,136,125,31.0);
                self.plate(101,160,171,195,11,p.dial);
                self.alert_distance(a,136,177,66);
            }
            self.dial(state,nav,37,233,34.0);
            if let Some(a)=secondary {
                self.plate(99,263,171,296,10,p.dial);
                self.alert_icon(a,113,279,12.0);
                self.centered(Face::Small,&a.distance().unwrap_or_else(||a.label.clone()),148,279,42,p.text);
            }
        }
        self.speed_bar(state, nav, 297);
        self.overspeed_pulse(state, nav);
        self.footer(state,nav,matching.is_some(),true);
    }

}
/// Parse the existing board's AXS5106L register 0x01 report. Coordinates
/// are normalized to the original 240 logical grid for its gesture engine.
pub fn axs_point(report:&[u8;14])->Option<(i32,i32)>{
    if report[1]&15!=1 || report[2]>>6==1 {return None}
    let rx=i32::from(report[2]&15)*256+i32::from(report[3]);
    let ry=i32::from(report[4]&15)*256+i32::from(report[5]);
    if rx>=i32::from(WIDTH)||ry>=i32::from(HEIGHT){return None}
    // Existing landscape fallback combined with portrait rotation 4.
    let x=rx*(i32::from(SIZE)-1)/(i32::from(WIDTH)-1);
    let y=((i32::from(HEIGHT)-1-ry-i32::from(TOP))*(i32::from(SIZE)-1)/(i32::from(WIDTH)-1)).clamp(0,i32::from(SIZE)-1);
    Some((x,y))
}
pub fn touch_sample(x:i32,y:i32,down:bool)->[u8;5]{
    [u8::from(down),((x>>8)as u8&15)|if down {0x80}else{0x40},x as u8,(y>>8)as u8&15,y as u8]
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test] fn square_fits_exactly_and_preserves_edges(){
        let mut src=Framebuffer::default();
        src.pixels.fill(Rgb565::RED); src.pixels[usize::from(SIZE).pow(2)-1]=Rgb565::BLUE;
        let mut out=Portrait::default();out.compose(&src,&DisplayState{view:View::Clock,..Default::default()},None,false,0);
        assert_eq!(out.pixels.len(),172*320);
        assert_eq!(out.pixels[74*172],Rgb565::RED);
        assert_eq!(out.pixels[(74+171)*172+171],Rgb565::BLUE);
    }
    fn demo_fixture() -> (DisplayState, MapTexture) {
        use crate::navigation::{Navigation, MapPose, RouteShape};
        use miniz_oxide::deflate::compress_to_vec_zlib;
        let mut packed=vec![0x00;crate::map::SIZE*crate::map::SIZE/2];
        // Synthetic texture for this host test, not a real street.
        for y in 0..crate::map::SIZE {
            for x in 0..crate::map::SIZE/2 {
                if y%80<8 || x%40<4 {packed[y*crate::map::SIZE/2+x]=0x77;}
            }
        }
        let map=MapTexture::decode(3,&compress_to_vec_zlib(&packed,6),&mut Default::default()).unwrap();
        let nav=Navigation{
            flags:GUIDANCE|SPEED|DEMO|LIMIT|crate::navigation::CAMERA, speed_tenths:470, speed_limit:50, sign_type:6, sign_meters:300, maneuver:Maneuver::Right, meters:350,
            pose:Some(MapPose::new(3,(224.0,260.0),0.0)),
            route:RouteShape::from_meters(&[(0.0,-20.0),(0.0,90.0),(70.0,90.0)]),
            ..Default::default()
        };
        (DisplayState{connected:true,waydial:true,navigation:Some(nav),view:View::Map,..Default::default()},map)
    }

    fn preview(out:&Portrait,name:&str){
        // Optional host preview of the actual rectangular RGB565 framebuffer.
        if let Ok(dir)=std::env::var("WAYDIAL_PREVIEW"){
            let mut ppm=format!("P6 {WIDTH} {HEIGHT} 255\n").into_bytes();
            for p in &out.pixels {ppm.extend([p.r()<<3,p.g()<<2,p.b()<<3]);}
            std::fs::write(format!("{dir}/{name}.ppm"),ppm).unwrap();
        }
    }

    #[test] fn clipped_discs_match_capsules() {
        let mut a = Portrait::default();
        let mut b = Portrait::default();
        for c in [(37.0,247.0), (0.5,0.5), (170.0,316.0)] {
            for opacity in [0.5,1.0] {
                MapLayer{pixels:&mut a.pixels,width:172}.disc(c,34.0,WHITE,opacity);
                MapLayer{pixels:&mut b.pixels,width:172}.capsule(c,c,34.0,34.0,WHITE,opacity);
                assert_eq!(a.pixels,b.pixels);
            }
        }
    }

    #[test] fn lcd_rows_cache_and_invalidation() {
        let mut src=Framebuffer::default();
        let mut out=Portrait::default();
        assert_eq!(dirty_rows(&mut src.pixels,&out.pixels,false),Some((0,319)));
        assert_eq!(dirty_rows(&mut src.pixels,&out.pixels,true),None);
        out.pixels[172*82+171]=WHITE;
        assert_eq!(dirty_rows(&mut src.pixels,&out.pixels,true),Some((82,82)));
        out.pixels[0]=BLACK;
        *out.pixels.last_mut().unwrap()=BLACK;
        assert_eq!(dirty_rows(&mut src.pixels,&out.pixels,true),Some((0,319)));
        assert_eq!(dirty_rows(&mut src.pixels,&out.pixels,true),None);
    }

    #[test] fn far_bend_visible_on_portrait() {
        let mut out=Portrait::default();
        let nav=Navigation{route:crate::navigation::RouteShape::from_meters(
            &[(0.0,0.0),(0.0,320.0),(-90.0,320.0)]),..Default::default()};
        draw_portrait_map(&mut out.pixels[..230*172],172,nav,0.0,None);
        assert!(out.pixels[6*172+65..6*172+72].contains(&color(0x229f)));
    }

    #[test] fn portrait_map_and_bike_have_independent_viewports(){
        let (mut state,map)=demo_fixture();
        let mut src=Framebuffer::default();
        src.pixels.fill(Rgb565::RED);
        let mut out=Portrait::default();
        out.compose(&src,&state,Some(&map),false,0);
        assert_eq!(out.pixels.len(),172*320);
        // Real native map does not copy the sentinel square framebuffer.
        assert_ne!(out.pixels[MAP_TOP*172+86],Rgb565::RED);
        assert!(out.pixels[82*172..155*172].contains(&Rgb565::RED));
        assert!(out.pixels[MAP_TOP*172..(MAP_END-20)*172].contains(&color(0x229f)));
        preview(&out,"lcd147-map");
        state.view=View::Bike;
        assert!(crate::scene::Frames::default().paint(state.vehicle,3,&mut src));
        out.compose(&src,&state,Some(&map),true,0);
        // The last scene scan line is copied without stretching either axis.
        assert_eq!(out.pixels[(MAP_END-1)*172],src.pixels[239*240]);
        preview(&out,"lcd147-bike");
        state.view=View::Turn;
        out.compose(&src,&state,Some(&map),false,0);
        assert!(out.pixels[93*172..168*172].contains(&Rgb565::RED));
        assert_eq!(out.pixels[280*172],BLACK);
        preview(&out,"lcd147-turn");
    }

    #[test] fn short_demo_packet_has_a_course_but_real_packet_does_not() {
        let mut out=Portrait::default();
        let mut nav=Navigation{flags:GUIDANCE|DEMO,meters:100,maneuver:Maneuver::Left,..Default::default()};
        draw_portrait_map(&mut out.pixels,172,nav,0.0,None);
        assert!(out.pixels.contains(&color(0x229f)));
        nav.flags=GUIDANCE;
        draw_portrait_map(&mut out.pixels,172,nav,0.0,None);
        assert!(!out.pixels.contains(&color(0x229f)));
    }

    #[test] fn absent_or_mismatched_map_never_fabricates_route(){
        let (mut state,map)=demo_fixture();
        let mut nav=state.navigation.unwrap();
        nav.route=Default::default();
        nav.pose=Some(crate::navigation::MapPose::new(9,(224.0,260.0),0.0));
        state.navigation=Some(nav);
        let mut out=Portrait::default();
        out.compose(&Framebuffer::default(),&state,Some(&map),false,0);
        assert!(!out.pixels[MAP_TOP*172..(MAP_END-20)*172].contains(&color(0x229f)));
        let mismatched=out.pixels.clone();
        out.compose(&Framebuffer::default(),&state,None,false,0);
        assert_eq!(out.pixels,mismatched);
        preview(&out,"lcd147-no-map");
    }

    #[test]
    fn destination_scroll_follows_label_not_ble_refresh() {
        let (mut state,_)=demo_fixture();
        state.navigation=None;
        let mut out=Portrait::default();
        let src=Framebuffer::default();
        let long="VKU · Đường Trần Đại Nghĩa · Đại học Việt Hàn";
        state.destination=Some(std::sync::Arc::new((1,None,long.into())));
        out.compose(&src,&state,None,false,7111);
        let first=out.pixels[30*172..60*172].to_vec();
        assert!(out.scrolling);
        out.compose(&src,&state,None,false,7900);
        assert_eq!(first,out.pixels[30*172..60*172]);
        state.destination=Some(std::sync::Arc::new((2,None,long.into())));
        out.compose(&src,&state,None,false,9111);
        assert_ne!(first,out.pixels[30*172..60*172]);
        for line in out.pixels[30*172..60*172].chunks_exact(172) {
            assert!(line[..4].iter().chain(&line[168..]).all(|c|*c==BG));
        }
        state.destination=Some(std::sync::Arc::new((1,None,"VKU".into())));
        out.compose(&src,&state,None,false,10111);
        assert!(!out.scrolling);
    }

    #[test]
    fn guide_info_scrolls_street_and_shows_eta_in_footer() {
        let mut state = DisplayState {
            connected: true,
            view: View::Turn,
            navigation: Some(Navigation {
                flags: GUIDANCE | SPEED,
                maneuver: Maneuver::Left,
                meters: 120,
                speed_tenths: 320,
                ..Default::default()
            }),
            guide: Some(std::sync::Arc::new(crate::faces::GuideInfo {
                source: 1,
                detail_turn: 4,
                street: "Đường Trần Đại Nghĩa hướng về Hòa Quý rất dài".into(),
                eta: "12p · 4,8km".into(),
            })),
            ..Default::default()
        };
        let mut out = Portrait::default();
        let src = Framebuffer::default();
        out.compose(&src, &state, None, false, 1000);
        assert!(out.scrolling);
        let strip_start = out.pixels[52*172..72*172].to_vec();
        // Refreshing guide timestamp keeps scroll position continuous.
        out.compose(&src, &state, None, false, 3000);
        assert_ne!(strip_start, out.pixels[52*172..72*172]);
        // Footer renders ETA text instead of default "BLE · MOTOHUD".
        let with_eta = out.pixels[302*172..].to_vec();
        state.guide = None;
        out.compose(&src, &state, None, false, 3000);
        assert_ne!(with_eta, out.pixels[302*172..]);
    }

    #[test] fn destination_pin_without_gps_is_not_a_rider() {
        let (mut state,map)=demo_fixture();
        state.navigation=None;
        state.destination=Some(std::sync::Arc::new((1,Some(map.id()),"Hà Nội".into())));
        let mut out=Portrait::default();
        out.compose(&Framebuffer::default(),&state,Some(&map),false,0);
        assert_eq!(out.pixels[140*172+86],WHITE);
        assert_eq!(out.pixels[66*172],color(map.preview_pixel(26,12)));
        preview(&out,"lcd147-pin");
    }

    #[test]
    fn long_street_scrolls_but_short_stays_put() {
        let mut out = Portrait::default();
        let src = Framebuffer::default();
        let mut rendered = |street: &str, now: u64| {
            let nav = Navigation {
                flags: GUIDANCE | SPEED,
                maneuver: Maneuver::Straight,
                meters: 500,
                speed_tenths: 470,
                speed_limit: 50,
                route: crate::navigation::RouteShape::from_meters(&[(0.0, -25.0), (0.0, 130.0)]),
                ..Default::default()
            };
            let state = DisplayState {
                connected: true,
                waydial: true,
                navigation: Some(nav),
                waze: Some(std::sync::Arc::new(crate::hlp::Waze {
                    next_street: street.into(),
                    ..Default::default()
                })),
                view: View::Map,
                ..Default::default()
            };
            out.compose(&src, &state, None, false, now);
            out.pixels.clone()
        };
        let long = "Đại lộ Võ Nguyên Giáp kéo dài";
        assert_ne!(rendered(long, 0), rendered(long, 1000), "a long street name should slide over time");
        assert_eq!(rendered("Đường", 0), rendered("Đường", 1000), "a short street name stays put");
    }

    #[test] fn raw_touch_bounds_and_orientation(){
        let mut r=[0u8;14];
        assert!(axs_point(&r).is_none());
        r[1]=1;r[3]=171;r[4]=1;r[5]=63;
        assert_eq!(axs_point(&r),Some((239,0)));
        r[2]=0x40;assert!(axs_point(&r).is_none());
        r[2]=0x80;r[3]=86;r[4]=0;r[5]=159;
        let (x,y)=axs_point(&r).unwrap();
        assert!(crate::touch::center_tap(x,y,None,0));
        let mut taps=crate::touch::Swipes::default();
        taps.sample(0,touch_sample(x,y,true));
        taps.sample(80,touch_sample(x,y,false));
        assert_eq!(taps.tapped(80),Some((x,y)));
        r[3]=172;assert!(axs_point(&r).is_none());
        assert_eq!(touch_sample(23,45,false),[0,0x40,23,0,45]);
    }

    #[test]
    fn custom_themes_clocks_gauges_and_panel_pages_render() {
        let mut out = Portrait::default();
        let src = Framebuffer::default();
        let mut base = DisplayState {
            connected: true,
            view: View::Clock,
            faces: crate::faces::Faces {
                now: Some(1_750_000_000),
                dial: crate::faces::Dial::Digital,
                ..Default::default()
            },
            ..Default::default()
        };
        // Each clock style renders a distinct native 172x320 layout.
        let mut clock_frames = Vec::new();
        for style in 0..crate::custom::CLOCK_STYLE_COUNT {
            base.custom.clock_style = style;
            base.custom.theme = style;
            base.custom.rider_tag = "SH150i".into();
            out.compose(&src, &base, None, false, 1000);
            clock_frames.push(out.pixels.clone());
        }
        assert_ne!(clock_frames[0], clock_frames[1]);
        assert_ne!(clock_frames[1], clock_frames[2]);
        assert_ne!(clock_frames[2], clock_frames[3]);

        // All 4 Control Center pages render distinctly.
        base.faces.panel = true;
        let mut pages = Vec::new();
        for page in 0..4u8 {
            base.panel_page = page;
            out.compose(&src, &base, None, false, 1000);
            pages.push(out.pixels.clone());
        }
        for i in 0..4 {
            for j in (i + 1)..4 {
                assert_ne!(pages[i], pages[j], "panel page {i} and {j} must differ");
            }
        }
    }
}
