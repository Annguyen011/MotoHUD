#[cfg(target_os = "espidf")]
mod bluetooth;
#[cfg(target_os = "espidf")]
mod ota;

#[cfg(target_os = "espidf")]
mod device {
    use crate::bluetooth::{self, Link, Swiper};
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
    use std::sync::{Arc, Mutex};
    use waydial_firmware::{
        light,
        navigation::{Maneuver, CAMERA, GUIDANCE, HAZARD, LIMIT, SPEED},
        scene,
        settings::View,
        screen::{self, Framebuffer, Update},
        portrait::{self, Portrait, WIDTH, HEIGHT},
        touch::Swipes,
    };

    // Waveshare-compatible ESP32-S3-Touch-LCD-1.47 (JD9853/AXS5106L).
    const TOUCH: u8 = 0x63;
    use std::sync::atomic::{AtomicU32, Ordering};
    // One-way feedback from the touch task. Never block the LCD on I2C.
    static TOUCH_EVENTS: AtomicU32 = AtomicU32::new(0);
    static TOUCH_FAULT: AtomicU32 = AtomicU32::new(0);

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
            &config::DriverConfig::new().dma(Dma::Auto(4096)),
            &config::Config::new().baudrate(32.MHz().into()).data_mode(config::MODE_3),
        )?;
        let mut spi_buffer = [0u8; 2048];
        let bus = SpiInterface::new(spi, PinDriver::output(pins.gpio45)?, &mut spi_buffer);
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
        log::info!("LCD147 portrait {}x{} initialized", WIDTH, HEIGHT);
        let mut lit = bluetooth::stored_light();
        backlight.set_duty(light::duty(lit, backlight.get_max_duty()))?;

        let link = Arc::new(Mutex::new(Link::default()));
        let swiper = bluetooth::start(Arc::clone(&link))?;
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
        let mut cached_scene = None;
        let mut cache_valid = false;
        let mut sent = 0u64;
        let mut rows = 0u64;
        let mut render_ms = 0u64;
        let mut spi_ms = 0u64;
        let mut last_state = None;
        let mut seen=0;
        let mut feedback_until=0;
        let mut last_feedback=0;
        let mut last_frame = None;
        let mut last_map_id = None;
        let mut last_scroll_paint = 0;
        let mut frames = scene::Frames::default();
        loop {
            let now = bluetooth::millis();
            if now.saturating_sub(heartbeat_at) >= 5000 {
                let elapsed = now.saturating_sub(heartbeat_at);
                heartbeat_at=now;
                let internal=unsafe { sys::heap_caps_get_free_size(sys::MALLOC_CAP_INTERNAL | sys::MALLOC_CAP_8BIT) };
                let psram=unsafe { sys::heap_caps_get_free_size(sys::MALLOC_CAP_SPIRAM) };
                log::info!("LCD147 alive internal={} psram={} sent={} window_ms={} rows={} render_ms={} spi_ms={}",
                    internal,psram,sent,elapsed,rows,render_ms,spi_ms);
                sent=0; rows=0; render_ms=0; spi_ms=0;
            }
            let (mut state, reboot, map) = link.lock().unwrap().snapshot(now);
            if !matches!(state.view, View::Map | View::Bike) {
                state.travelled_dm = 0;
            }
            if reboot {
                unsafe { sys::esp_restart() };
            }
            if state.light != lit {
                lit = state.light;
                backlight.set_duty(light::duty(lit, backlight.get_max_duty()))?;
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
            // Long street/alert labels slide, so repaint on the scroll step while stopped or crawling,
            // where the map is static and dirty-row diffing sends only the text rows. When moving
            // faster the existing frame/GPS repaints already refresh the view (without re-sending
            // the whole map every 20 ms, which would flood the LCD SPI).
            let guiding = state.navigation.filter(|nav| nav.has(GUIDANCE));
            let scrolling = matches!(state.view, View::Map | View::Bike | View::Turn)
                && state.update == Update::Idle && state.passkey.is_none() && !state.lighting
                && guiding.is_some_and(|nav| nav.speed_tenths < 300);
            let scroll_due = scrolling && now.saturating_sub(last_scroll_paint) >= 20;
            if last_state.as_ref() != Some(&state) || last_frame != frame || last_map_id != map_id || feedback != last_feedback || scroll_due {
                last_feedback=feedback;
                last_scroll_paint=now;
                let native = matches!(state.view, View::Map | View::Bike | View::Turn)
                    && state.update == Update::Idle && state.passkey.is_none() && !state.lighting;
                let scene = native && frame.is_some_and(|index| {
                    let key = (state.vehicle, index);
                    if cached_scene == Some(key) { return true; }
                    cached_scene = frames.paint(state.vehicle,index,&mut canvas).then_some(key);
                    cached_scene.is_some()
                });
                if !scene { cached_scene = None; }
                if !native {
                    screen::paint(&mut canvas, state.clone(), scene, map.as_deref(), now);
                }
                portrait.compose(&canvas, &state, map.as_deref(), scene, now);
                portrait.touch_feedback(feedback);
                let can_cache = native && state.view != View::Bike;
                let dirty = if can_cache {
                    portrait::dirty_rows(&mut canvas.pixels, &portrait.pixels, cache_valid)
                } else {
                    Some((0, HEIGHT - 1))
                };
                cache_valid = can_cache;
                let rendered = bluetooth::millis();
                render_ms += rendered.saturating_sub(now);
                if let Some((first,last)) = dirty {
                    let start = first as usize * WIDTH as usize;
                    let end = (last as usize + 1) * WIDTH as usize;
                    display.set_pixels(0, first, WIDTH - 1, last, portrait.pixels[start..end].iter().copied())
                        .map_err(|err| anyhow!("LCD147 frame: {err:?}"))?;
                    spi_ms += bluetooth::millis().saturating_sub(rendered);
                    sent += 1;
                    rows += u64::from(last-first+1);
                }
                last_state = Some(state);
                last_frame = frame;
                last_map_id = map_id;
            }
            // Include drawing and transfer in the budget. Always yield to BLE.
            let spent = bluetooth::millis().saturating_sub(now);
            // A moving map already produces distinct frames. Keep idle polling
            // light and always yield after slow SPI transfers.
            let busy=last_state.as_ref().is_some_and(|s| matches!(s.view,View::Map|View::Bike)
                && !s.lighting && s.destination.is_none() && s.navigation.is_some());
            let budget=if busy {25u64}else{33u64};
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
            FreeRtos::delay_ms(20);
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
