#[cfg(target_os = "espidf")]
mod bluetooth;
#[cfg(target_os = "espidf")]
mod ota;
#[cfg(target_os = "espidf")]
mod sdcard;

#[cfg(target_os = "espidf")]
mod device {
    use crate::bluetooth::{self, Link, Swiper};
    use crate::sdcard::{self, SdCmd, SdPins};
    use anyhow::{anyhow, Result};
    use esp_idf_svc::{
        hal::{
            delay::{Delay, FreeRtos, TickType},
            gpio::{AnyIOPin, PinDriver, Pull},
            i2c::{I2cConfig, I2cDriver},
            ledc::{config::TimerConfig, LedcDriver, LedcTimerDriver},
            peripherals::Peripherals,
            spi::{config, Dma, SpiDeviceDriver},
            units::FromValueType,
        },
        log::EspLogger,
        sys,
    };
    use mipidsi::{
        interface::SpiInterface,
        models::ST7789,
        options::{ColorInversion, ColorOrder, Orientation},
        Builder,
    };
    use embedded_graphics::pixelcolor::Rgb565;
    use std::sync::{mpsc, Arc, Mutex};
    use waydial_firmware::{
        custom::DragTimer,
        light,
        navigation::{Maneuver, CAMERA, DEMO, GUIDANCE, HAZARD, LIMIT, SPEED},
        scene,
        settings::View,
        screen::{self, Framebuffer, Update},
        portrait::{self, Portrait, WIDTH, HEIGHT},
        touch::Swipes,
        trip::{HwTelemetry, ThermalGuard},
    };

    // Waveshare-compatible ESP32-S3-Touch-LCD-1.47 (JD9853/AXS5106L).
    const TOUCH: u8 = 0x63;
    use std::sync::atomic::{AtomicBool, AtomicU32, Ordering};
    // One-way feedback from the touch and DMA tasks. Never block the LCD on I2C.
    static TOUCH_EVENTS: AtomicU32 = AtomicU32::new(0);
    static TOUCH_FAULT: AtomicU32 = AtomicU32::new(0);
    static DMA_FRAMES: AtomicU32 = AtomicU32::new(0);
    static DMA_ROWS: AtomicU32 = AtomicU32::new(0);
    static DMA_SPI_MS: AtomicU32 = AtomicU32::new(0);
    static IS_SLEEPING: AtomicBool = AtomicBool::new(false);

    enum LcdJob {
        Frame {
            first: u16,
            last: u16,
            pixels: Vec<Rgb565>,
        },
        Sleep,
        Wake,
    }

    fn init_temp_sensor() -> sys::temperature_sensor_handle_t {
        let mut handle: sys::temperature_sensor_handle_t = core::ptr::null_mut();
        let cfg = sys::temperature_sensor_config_t {
            range_min: -10,
            range_max: 80,
            ..Default::default()
        };
        unsafe {
            if sys::temperature_sensor_install(&cfg, &mut handle) == sys::ESP_OK
                && sys::temperature_sensor_enable(handle) == sys::ESP_OK
            {
                handle
            } else {
                core::ptr::null_mut()
            }
        }
    }

    fn read_temp_c(handle: sys::temperature_sensor_handle_t) -> i8 {
        if handle.is_null() {
            return i8::MIN;
        }
        let mut c = 0.0f32;
        if unsafe { sys::temperature_sensor_get_celsius(handle, &mut c) } == sys::ESP_OK
            && c.is_finite()
        {
            c.round().clamp(-40.0, 125.0) as i8
        } else {
            i8::MIN
        }
    }

    pub fn run() -> Result<()> {
        sys::link_patches();
        EspLogger::initialize_default();
        let peripherals = Peripherals::take()?;
        let pins = peripherals.pins;

        // Fast enough not to flicker in a camera or a moving glance.
        let timer = LedcTimerDriver::new(peripherals.ledc.timer0, &TimerConfig::new().frequency(12.kHz().into()))?;
        let mut backlight = LedcDriver::new(peripherals.ledc.channel0, timer, pins.gpio46)?;
        backlight.set_duty(0)?;
        let spi = SpiDeviceDriver::new_single(
            peripherals.spi2,
            pins.gpio38,
            pins.gpio39,
            None::<AnyIOPin<'_>>,
            Some(pins.gpio21),
            &config::DriverConfig::new().dma(Dma::Auto(16384)),
            &config::Config::new().baudrate(40.MHz().into()).data_mode(config::MODE_3),
        )?;
        // Static 16 KB DMA staging buffer owned for the lifetime of the LCD task.
        let spi_buffer: &'static mut [u8] = Box::leak(vec![0u8; 16384].into_boxed_slice());
        let bus = SpiInterface::new(spi, PinDriver::output(pins.gpio45)?, spi_buffer);
        // Existing LCD147 port: panel window 172x320 in 240x320 GRAM, X offset 34,
        // portrait rotation 4 (vertical mirror), RGB, normal inversion.
        let mut display = Builder::new(ST7789, bus)
            .reset_pin(PinDriver::output(pins.gpio40)?)
            .display_size(WIDTH, HEIGHT)
            .display_offset(34, 0)
            .orientation(Orientation::new().flip_vertical())
            .color_order(ColorOrder::Rgb)
            .invert_colors(ColorInversion::Normal)
            .init(&mut Delay::new_default())
            .map_err(|err| anyhow!("LCD147 initialization: {err:?}"))?;
        let mut canvas = Framebuffer::default();
        let mut portrait = Portrait::default();
        let initial = Default::default();
        screen::paint(&mut canvas, initial, false, None, 0);
        portrait.compose(&canvas, &Default::default(), None, false, 0);
        display
            .set_pixels(0, 0, WIDTH - 1, HEIGHT - 1, portrait.pixels.iter().copied())
            .map_err(|err| anyhow!("LCD147 first frame: {err:?}"))?;
        log::info!("LCD147 portrait {}x{} initialized (16KB DMA dual-core pipeline)", WIDTH, HEIGHT);

        // Spawn dedicated SPI DMA flush thread so frame N+1 renders in parallel with SPI TX of frame N.
        let (frame_tx, frame_rx) = mpsc::sync_channel::<LcdJob>(1);
        let (recycle_tx, recycle_rx) = mpsc::sync_channel::<Vec<Rgb565>>(1);
        let mut spare_buf = vec![Rgb565::new(0, 0, 0); portrait.pixels.len()];
        let mut dma_in_flight = false;
        std::thread::Builder::new()
            .name("lcd-dma".into())
            .stack_size(6144)
            .spawn(move || {
                let mut delay = Delay::new_default();
                for job in frame_rx {
                    match job {
                        LcdJob::Frame { first, last, pixels } => {
                            let t0 = bluetooth::millis();
                            let start = first as usize * WIDTH as usize;
                            let end = (last as usize + 1) as usize * WIDTH as usize;
                            if let Err(err) = display.set_pixels(
                                0,
                                first,
                                WIDTH - 1,
                                last,
                                pixels[start..end].iter().copied(),
                            ) {
                                log::warn!("LCD147 SPI flush error: {err:?}");
                            }
                            let dt = bluetooth::millis().saturating_sub(t0) as u32;
                            DMA_SPI_MS.fetch_add(dt, Ordering::Relaxed);
                            DMA_FRAMES.fetch_add(1, Ordering::Relaxed);
                            DMA_ROWS.fetch_add(u32::from(last - first + 1), Ordering::Relaxed);
                            let _ = recycle_tx.send(pixels);
                        }
                        LcdJob::Sleep => {
                            if let Err(err) = display.sleep(&mut delay) {
                                log::warn!("LCD147 sleep command error: {err:?}");
                            }
                        }
                        LcdJob::Wake => {
                            if let Err(err) = display.wake(&mut delay) {
                                log::warn!("LCD147 wake command error: {err:?}");
                            }
                        }
                    }
                }
            })?;

        let max_duty = backlight.get_max_duty();
        let mut target_duty = light::duty(bluetooth::stored_light(), max_duty);
        let mut current_duty = target_duty;
        backlight.set_duty(current_duty)?;

        let temp_sensor = init_temp_sensor();
        let mut thermal = ThermalGuard::default();
        let mut hw_info = HwTelemetry {
            chip_temp_c: read_temp_c(temp_sensor),
            ..Default::default()
        };
        let mut thermal_cap = thermal.update(hw_info.chip_temp_c, light::LEVELS);
        hw_info.thermal_throttled = thermal.is_throttled();

        let link = Arc::new(Mutex::new(Link::default()));
        let swiper = bluetooth::start(Arc::clone(&link))?;
        let mut drag = DragTimer::new(bluetooth::stored_best_0_60());
        let drag_reporter = swiper.clone();
        let sd = sdcard::start(SdPins {
            slot: peripherals.sdmmc1,
            cmd: pins.gpio15,
            clk: pins.gpio16,
            d0: pins.gpio17,
            d1: pins.gpio18,
            d2: pins.gpio13,
            d3: pins.gpio14,
        }, swiper.clone())?;
        confirm_boot();

        // Poll AXS5106L register 0x01 (14 bytes). A failed touch controller
        // does not prevent BLE or changing views from the app.
        let mut touch_reset = PinDriver::output(pins.gpio47)?;
        touch_reset.set_low()?;
        FreeRtos::delay_ms(200);
        touch_reset.set_high()?;
        FreeRtos::delay_ms(300);
        // Same idle level on TP_INT as the original LCD147 board port.
        // esp-idf-hal 0.48 configures the pull in input(). Keep the driver
        // alive for the entire display loop, even though touch is polled.
        let _touch_int = match PinDriver::input(pins.gpio48, Pull::Up) {
            Ok(pin) => Some(pin),
            Err(err) => {
                log::warn!("AXS5106L INT pull-up unavailable: {err}");
                None
            }
        };
        log::info!("LCD147 v{} touch SDA42 SCL41 INT48 RST47",env!("CARGO_PKG_VERSION"));
        match I2cDriver::new(
            peripherals.i2c0,
            pins.gpio42,
            pins.gpio41,
            &I2cConfig::new().baudrate(400.kHz().into()),
        ) {
            Ok(i2c) => {
                std::thread::Builder::new()
                    .name("touch-lcd147".into())
                    .stack_size(6144)
                    .spawn(move || watch_touch(i2c, swiper))?;
            }
            Err(err) => {
                TOUCH_FAULT.store(1,Ordering::Relaxed);
                log::warn!("Touch I2C unavailable: {err}");
            }
        }
        let mut heartbeat_at=bluetooth::millis();
        let mut hw_sample_at = heartbeat_at;
        let mut cached_scene = None;
        let mut cache_valid = false;
        let mut render_ms = 0u64;
        let mut fps_frames = 0u32;
        let mut last_state = None;
        let mut seen=0;
        let mut feedback_until=0;
        let mut last_feedback=0;
        let mut last_frame = None;
        let mut last_map_id = None;
        let mut last_scroll_paint = 0;
        let mut last_sd_tick = 0u64;
        let mut pending_shot = false;
        let mut pending_shot_ble = false;
        let mut panel_asleep = false;
        let mut frames = scene::Frames::default();
        loop {
            let now = bluetooth::millis();
            if now.saturating_sub(hw_sample_at) >= 2000 {
                let dt = now.saturating_sub(hw_sample_at).max(1);
                hw_sample_at = now;
                let done = DMA_FRAMES.load(Ordering::Relaxed);
                let delta_f = done.wrapping_sub(fps_frames);
                fps_frames = done;
                let fps = ((u64::from(delta_f) * 1000) / dt).min(99) as u8;
                let internal = unsafe { sys::heap_caps_get_free_size(sys::MALLOC_CAP_INTERNAL | sys::MALLOC_CAP_8BIT) };
                let psram = unsafe { sys::heap_caps_get_free_size(sys::MALLOC_CAP_SPIRAM) };
                let temp_c = read_temp_c(temp_sensor);
                thermal_cap = thermal.update(temp_c, light::LEVELS);
                hw_info = HwTelemetry {
                    fps,
                    chip_temp_c: temp_c,
                    internal_kb: (internal / 1024).min(u16::MAX as usize) as u16,
                    psram_kb: (psram / 1024).min(u16::MAX as usize) as u16,
                    thermal_throttled: thermal.is_throttled(),
                };
            }
            if now.saturating_sub(heartbeat_at) >= 5000 {
                let elapsed = now.saturating_sub(heartbeat_at);
                heartbeat_at=now;
                let sent = DMA_FRAMES.swap(0, Ordering::Relaxed);
                fps_frames = 0;
                let rows = DMA_ROWS.swap(0, Ordering::Relaxed);
                let spi_ms = DMA_SPI_MS.swap(0, Ordering::Relaxed);
                let sd_info = sd.info();
                log::info!("LCD147 alive internal={}k psram={}k temp={}C fps={} sd={}mb odo={}m sent={} window_ms={} rows={} render_ms={} spi_ms={}",
                    hw_info.internal_kb,hw_info.psram_kb,hw_info.chip_temp_c,hw_info.fps,sd_info.sd_total_mb,sd_info.odometer_m,sent,elapsed,rows,render_ms,spi_ms);
                render_ms=0;
            }
            let sd_info = sd.info();
            let (mut state, reboot, map, sd_action, sd_ble_req) = {
                let mut guard = link.lock().unwrap();
                guard.sync_sd_faces(sd_info.sd_ready, sd_info.sd_faces_count, sd_info.sd_face_active);
                let action = guard.take_sd_action();
                let ble_req = guard.take_sd_ble_req();
                let (st, rb, mp) = guard.snapshot(now);
                (st, rb, mp, action, ble_req)
            };
            state.sd = sd_info;
            if let Some(nav) = state.navigation {
                if let Some(new_best) = drag.update(now, nav.speed_tenths, nav.has(SPEED), nav.has(DEMO)) {
                    drag_reporter.record_best_drag(new_best);
                }
            }
            state.drag = drag.snapshot();
            state.hw = if state.faces.panel && state.panel_page == 3 {
                hw_info
            } else if hw_info.thermal_throttled {
                HwTelemetry {
                    chip_temp_c: hw_info.chip_temp_c,
                    thermal_throttled: true,
                    ..Default::default()
                }
            } else {
                HwTelemetry::default()
            };
            match sd_action {
                1 => pending_shot = true,
                2 => sd.send(SdCmd::ResetOil),
                3 => sd.send(SdCmd::ResetTrip),
                4 => sd.send(SdCmd::CycleFace),
                _ => {}
            }
            if let Some((sub, name)) = sd_ble_req {
                match sub {
                    1 => sd.send(SdCmd::ListForBle),
                    2 => {
                        pending_shot = true;
                        pending_shot_ble = true;
                    }
                    3 => sd.send(SdCmd::DownloadShot(name)),
                    4 => sd.send(SdCmd::DeleteShot(name)),
                    _ => {}
                }
            }
            if now.saturating_sub(last_sd_tick) >= 1000 {
                last_sd_tick = now;
                let nav = state.navigation.unwrap_or_default();
                let t = waydial_firmware::faces::Time::new(state.faces.now);
                let mut hhmm = *b"--:--";
                if t.known {
                    hhmm[0] = b'0' + ((t.hour / 10) % 10) as u8;
                    hhmm[1] = b'0' + (t.hour % 10) as u8;
                    hhmm[3] = b'0' + ((t.minute / 10) % 10) as u8;
                    hhmm[4] = b'0' + (t.minute % 10) as u8;
                }
                let street = state
                    .guide
                    .as_deref()
                    .map(|g| g.street.clone())
                    .filter(|s| !s.is_empty())
                    .or_else(|| state.waze.as_deref().map(|w| w.next_street.clone()))
                    .unwrap_or_default();
                sd.send(SdCmd::Tick {
                    now_ms: now,
                    speed_tenths: nav.speed_tenths,
                    has_speed: nav.has(SPEED),
                    demo: nav.has(waydial_firmware::navigation::DEMO),
                    limit_kmh: if nav.has(LIMIT) { nav.speed_limit } else { 0 },
                    turn: nav.maneuver as u8,
                    dist_m: nav.meters,
                    clock_hhmm: hhmm,
                    street,
                });
            }
            if !matches!(state.view, View::Map | View::Bike) {
                state.travelled_dm = 0;
            }
            if reboot {
                unsafe { sys::esp_restart() };
            }
            // Battery-saving sleep mode: shut off backlight PWM + JD9853 SLPIN and halt render/SPI loop.
            if state.sleeping {
                if !panel_asleep {
                    current_duty = 0;
                    backlight.set_duty(0)?;
                    if dma_in_flight {
                        if let Ok(recycled) = recycle_rx.recv() {
                            spare_buf = recycled;
                        }
                        dma_in_flight = false;
                    }
                    let _ = frame_tx.send(LcdJob::Sleep);
                    panel_asleep = true;
                    IS_SLEEPING.store(true, Ordering::Relaxed);
                    cache_valid = false;
                    last_state = None;
                    log::info!("LCD147 sleep mode active (backlight=0, SLPIN, double-tap to wake)");
                }
                FreeRtos::delay_ms(80);
                continue;
            } else if panel_asleep {
                IS_SLEEPING.store(false, Ordering::Relaxed);
                let _ = frame_tx.send(LcdJob::Wake);
                panel_asleep = false;
                cache_valid = false;
                last_state = None;
                current_duty = 0;
                log::info!("LCD147 woken from sleep mode");
            }
            // Thermal-protected smooth PWM backlight ramp (~200 ms OLED-style fade).
            let safe_light = state.light.min(thermal_cap);
            target_duty = light::duty(safe_light, max_duty);
            if current_duty != target_duty {
                let diff = target_duty.abs_diff(current_duty);
                let step = (diff / 4).max(1);
                if current_duty < target_duty {
                    current_duty = (current_duty + step).min(target_duty);
                } else {
                    current_duty = current_duty.saturating_sub(step).max(target_duty);
                }
                backlight.set_duty(current_duty)?;
            }
            let frame = state
                .navigation
                .filter(|nav| {
                    state.view == View::Bike
                        && (nav.has(GUIDANCE | SPEED | LIMIT | CAMERA | HAZARD) || nav.pose.is_some())
                        && nav.maneuver != Maneuver::Arrived
                        && state.update == Update::Idle
                        && state.passkey.is_none()
                })
                .map(|nav| screen::scene_index(nav, if nav.has(SPEED) && nav.speed_tenths > 5 { now } else { 0 }));
            let map_id = map.as_ref().map(|map| map.id());
            let count=TOUCH_EVENTS.load(Ordering::Relaxed);
            if count!=seen { seen=count; feedback_until=now+420; }
            let feedback=if state.passkey.is_some() || state.update!=Update::Idle {0}
                else if now<feedback_until {3}
                else {TOUCH_FAULT.load(Ordering::Relaxed)};
            // Only schedule animation when text is scrolling or overspeed edge pulse is active.
            let pulse_due = state.custom.overspeed_pulse
                && state.navigation.is_some_and(|n| state.custom.is_overspeed(n))
                && now.saturating_sub(last_scroll_paint) >= 130;
            let scroll_due = (portrait.scrolling && now.saturating_sub(last_scroll_paint) >= 18) || pulse_due || pending_shot_ble;
            if last_state.as_ref() != Some(&state) || last_frame != frame || last_map_id != map_id || feedback != last_feedback || scroll_due {
                last_feedback=feedback;
                last_scroll_paint=now;
                let sd_wp = (state.view == View::Clock && state.sd.sd_face_active > 0)
                    .then(|| sd.wallpaper())
                    .flatten();
                let free = state.update == Update::Idle && state.passkey.is_none() && !state.lighting;
                let native_face = free && (
                    matches!(state.view, View::Map | View::Bike | View::Turn)
                    || (state.view == View::Clock && (sd_wp.is_some() || (state.faces.dial == waydial_firmware::faces::Dial::Digital && state.faces.now.is_some())))
                    || (!state.navigation.is_some_and(|n| n.has(GUIDANCE)) && matches!(state.view, View::Weather | View::Music))
                );
                let scene = free && state.view == View::Bike && frame.is_some_and(|index| {
                    let key = (state.vehicle, index);
                    if cached_scene == Some(key) { return true; }
                    cached_scene = frames.paint(state.vehicle,index,&mut canvas).then_some(key);
                    cached_scene.is_some()
                });
                if !scene { cached_scene = None; }
                if !native_face && state.faces.launcher.is_none() && !(state.faces.panel && free) {
                    screen::paint(&mut canvas, state.clone(), scene, map.as_deref(), now);
                }
                portrait.compose_with_sd(&canvas, &state, map.as_deref(), scene, now, sd_wp.as_ref().map(|(w, _)| w.as_slice()));
                if pending_shot && (!state.faces.panel || pending_shot_ble) {
                    let notify_ble = pending_shot_ble;
                    pending_shot = false;
                    pending_shot_ble = false;
                    sd.send(SdCmd::SaveScreenshot {
                        now_ms: now,
                        pixels: portrait.pixels.clone(),
                        notify_ble,
                    });
                }
                portrait.touch_feedback(feedback);
                let can_cache = (native_face && state.view != View::Bike)
                    || state.faces.launcher.is_some()
                    || (state.faces.panel && free);
                let dirty = if can_cache {
                    portrait::dirty_rows(&mut canvas.pixels, &portrait.pixels, cache_valid)
                } else {
                    Some((0, HEIGHT - 1))
                };
                cache_valid = can_cache;
                let rendered = bluetooth::millis();
                render_ms += rendered.saturating_sub(now);
                if let Some((first,last)) = dirty {
                    // Wait for previous DMA buffer to recycle ONLY right before handing off the new frame!
                    if dma_in_flight {
                        if let Ok(recycled) = recycle_rx.recv() {
                            spare_buf = recycled;
                        }
                        dma_in_flight = false;
                    }
                    let send_pixels = std::mem::replace(&mut portrait.pixels, spare_buf);
                    spare_buf = Vec::new();
                    if frame_tx.send(LcdJob::Frame { first, last, pixels: send_pixels }).is_ok() {
                        dma_in_flight = true;
                    } else {
                        spare_buf = vec![Rgb565::new(0, 0, 0); portrait.pixels.len()];
                    }
                }
                last_state = Some(state);
                last_frame = frame;
                last_map_id = map_id;
            }
            // Always yield at least 1 FreeRTOS tick so NimBLE, Touch I2C, and SD never starve.
            let spent = bluetooth::millis().saturating_sub(now);
            let busy = last_state.as_ref().is_some_and(|s| matches!(s.view, View::Map | View::Bike)
                && !s.lighting && s.destination.is_none() && s.navigation.is_some());
            let fading = current_duty != target_duty;
            let budget = if busy { 12u64 } else if fading { 16u64 } else { 24u64 };
            FreeRtos::delay_ms(budget.saturating_sub(spent).max(1) as u32);
        }
    }

    fn watch_touch(mut i2c: I2cDriver<'_>, swiper: Swiper) {
        let timeout = TickType::new_millis(20).ticks();
        let mut swipes = Swipes::default();
        let mut active = false;
        let mut last = (0, 0);
        let mut errors = 0u32;
        let mut split=true;
        let mut connected=false;
        let mut invalid=false;
        loop {
            let sleeping = IS_SLEEPING.load(Ordering::Relaxed);
            let poll_ms = if active {
                8
            } else if sleeping {
                if swiper.wake_pending(bluetooth::millis()) { 10 } else { 42 }
            } else {
                12
            };
            FreeRtos::delay_ms(poll_ms);
            let mut packet = [0u8; 14];
            let now = bluetooth::millis();
            // The original panel driver explicitly sent STOP before requestFrom.
            // Switch to repeated START on boards refusing separate transactions.
            let result=if split {
                i2c.write(TOUCH,&[0x01],timeout)
                    .and_then(|_|i2c.read(TOUCH,&mut packet,timeout))
            } else { i2c.write_read(TOUCH,&[0x01],&mut packet,timeout) };
            match result {
                Ok(()) => {
                    if !connected {
                        log::info!("AXS5106L 0x63 OK split={split}");
                        connected=true;
                    }
                    errors = 0;
                    if let Some((x,y)) = portrait::axs_point(&packet) {
                        TOUCH_FAULT.store(0,Ordering::Relaxed);
                        invalid=false;
                        if !active {
                            TOUCH_EVENTS.fetch_add(1,Ordering::Relaxed);
                            log::info!("AXS5106L down x={x} y={y}");
                        }
                        active = true;
                        last = (x,y);
                        if let Some(swipe) = swipes.sample(now, portrait::touch_sample(x,y,true)) {
                            swiper.swipe(swipe);
                        }
                    } else if packet[1]&15!=0 && packet[2]>>6!=1 {
                        if !invalid { log::warn!("AXS5106L invalid report {:?}",&packet[..6]); }
                        invalid=true;
                        TOUCH_FAULT.store(2,Ordering::Relaxed);
                        active=false;
                        swipes=Swipes::default();
                    } else if active {
                        active = false;
                        if let Some(swipe) = swipes.sample(now, portrait::touch_sample(last.0,last.1,false)) {
                            swiper.swipe(swipe);
                        }
                    }
                    if !invalid { TOUCH_FAULT.store(0,Ordering::Relaxed); }
                }
                Err(err) => {
                    errors=errors.saturating_add(1);
                    if errors==1 || errors==10 {log::warn!("AXS5106L I2C split={split} error={err:?}");}
                    if errors%3==0 {split=!split;}
                    if errors>=6 {
                        connected=false;
                        TOUCH_FAULT.store(1,Ordering::Relaxed);
                        FreeRtos::delay_ms(150);
                    }
                    // A bus failure is never a finger release.
                    active=false;
                    swipes=Swipes::default();
                }
            }
            if let Some((x,y)) = swipes.tapped(now) {
                log::info!("AXS5106L tap x={x} y={y}");
                swiper.tap(x,y);
            }
        }
    }

    fn confirm_boot() {
        let mut state = 0;
        // Only a bootloader configured for rollback creates the pending-verification state.
        unsafe {
            let running = sys::esp_ota_get_running_partition();
            if !running.is_null()
                && sys::esp_ota_get_state_partition(running, &mut state) == sys::ESP_OK
                && state == sys::esp_ota_img_states_t_ESP_OTA_IMG_PENDING_VERIFY
            {
                sys::esp_ota_mark_app_valid_cancel_rollback();
            }
        }
    }
}

#[cfg(target_os = "espidf")]
fn main() -> anyhow::Result<()> {
    device::run()
}

#[cfg(not(target_os = "espidf"))]
fn main() {}
