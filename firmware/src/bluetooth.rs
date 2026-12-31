use crate::ota::Ota;
use esp32_nimble::{
    enums::{AuthReq, PowerLevel, PowerType, SecurityIOCap},
    uuid128, BLEDevice, NimbleProperties,
};
use esp_idf_svc::sys;
use std::ffi::CStr;
use std::sync::{
    atomic::{AtomicU16, Ordering},
    mpsc::{channel, Sender},
    Arc, Mutex,
};
use waydial_firmware::{
    custom::{CustomConfig, CLOCK_STYLE_COUNT, GAUGE_STYLE_COUNT, THEME_COUNT},
    faces::{button, Dial, Faces, GuideInfo, Message, Parts, Picture, Song, Weather, PICTURE_LIMIT},
    hlp, light,
    map::{Assembler, MapTexture},
    navigation::{Navigation, Receiver, DEMO, FEATURE_MAP, FEATURE_ROAD_SIGNS, FEATURE_ROUTE_SHAPE, FEATURE_SIGN_DETAIL},
    scene::{new_decoder, Vehicle},
    settings::{Settings, View},
    touch::{next_sleep_preset, DoubleTapWake, Swipe},
    screen::{DisplayState, Update},
};

// Raise this whenever a characteristic is added, removed or reordered, so bonded phones are told
// once to read the services again.
const GATT_REVISION: u8 = 4;

#[derive(Default)]
pub struct Link {
    peer: Option<u16>,
    connected_at: u64,
    nav_frames: u32,
    generation: u32,
    hud: Option<(Navigation, Arc<hlp::Waze>, u64)>,
    hud_frames: u32,
    view: View,
    vehicle: Vehicle,
    dial: Dial,
    /// Seconds on the rider's clock, and when the phone told them.
    clock: Option<(u32, u64)>,
    destination: Option<(Arc<(u8,Option<u8>,String)>,u64)>,
    guide: Option<(Arc<GuideInfo>, u64)>,
    weather: Option<(Arc<Weather>, u64)>,
    song: Option<(Arc<Song>, u64)>,
    picture: Option<Arc<Picture>>,
    incoming_picture: Parts,
    picked_at: Option<u64>,
    light: u8,
    /// When the brightness panel was last touched, while it is open.
    lit_at: Option<u64>,
    manual_light_until: u64,
    rain_lock: bool,
    auto_bright: bool,
    custom: CustomConfig,
    quick_at: Option<u64>,
    phone_battery: Option<u8>,
    phone: Option<Arc<(u8,String)>>,
    panel_until: u64,
    panel_page: u8,
    sd_action: u8,
    sd_ble_req: Option<(u8, String)>,
    sd_ready: bool,
    sd_faces_count: u16,
    sd_face_active: u16,
    sleeping: bool,
    auto_sleep_s: u16,
    last_activity_at: u64,
    wake_guard_until: u64,
    double_tap: DoubleTapWake,
    launcher_until:u64,
    preview_until:u64,
    touch_view: Option<View>,
    idle_touch: bool,
    demo_touch: bool,
    passkey: Option<u32>,
    navigation: Receiver,
    incoming_map: Assembler,
    /// The newest two patches: packets name the older one until the phone knows the newer arrived.
    maps: [Option<Arc<MapTexture>>; 2],
    ota: Ota,
    secured: bool,
    // If a previous Service Changed transaction timed out, retry the narrowly
    // scoped repair before NimBLE restores this same peer's subscriptions.
    repair_peer: Option<sys::ble_addr_t>,
}

/// What the Waze Mod channel hands to its own thread.
enum HudInput {
    /// Swiped on the screen and already shown; to be saved and told to Waze Mod.
    Swiped(View),
    /// Chosen in the WayDial app and already shown; to be saved.
    Vehicle(Vehicle),
    Dial(Dial),
    /// Brightness, already in use; to be saved.
    Light(u8),
    /// Phone-synced local clock seconds, saved occasionally so cold boots keep date/time.
    Clock(u32),
    /// Rain lock & auto day/night brightness flags, persisted to NVS.
    Prefs(bool, bool),
    /// Full custom HUD profile persisted to NVS off the NimBLE stack.
    Custom(CustomConfig, bool, bool),
    /// Real-ride 0-60 km/h personal best persisted to NVS.
    BestDrag(u16),
    /// Automatic idle sleep timeout in seconds (0 = disabled, 30, 60, 120), persisted to NVS.
    SleepTimeout(u16),
    /// Chunked MicroSD gallery reply (0x60 = JSON list, 0x61 = zlib RGB565 shot) over TAPS.
    SdReply { kind: u8, payload: Vec<u8> },
    /// Short MicroSD status notice (0x62, code, errno) over TAPS.
    SdNotice(u8, u8),
    /// A tap for WayDial to act on.
    Button(u8),
    MapReady(u32,u8,bool),
    Subscribed { generation: u32, peer: u16 },
    Chunk { generation: u32, serial: u32, peer: u16, at: u64, bytes: Vec<u8> },
}

/// Old enough to mislead.
const WEATHER_TTL: u64 = 3 * 3600 * 1000;
const PICTURE_MARK: [u8; 4] = *b"WDF1";
/// Start of the otherwise unused "ffat" partition: mark, length, then the packed picture.
const PICTURE_ROOM: usize = 0x20000;
const _: () = assert!(PICTURE_LIMIT + 8 <= PICTURE_ROOM);

fn picture_store() -> *const sys::esp_partition_t {
    unsafe {
        sys::esp_partition_find_first(
            sys::esp_partition_type_t_ESP_PARTITION_TYPE_DATA,
            sys::esp_partition_subtype_t_ESP_PARTITION_SUBTYPE_DATA_FAT,
            c"ffat".as_ptr(),
        )
    }
}

/// The mark goes in last, so a power cut leaves no half picture.
fn save_picture(packed: &[u8]) -> Result<(), sys::EspError> {
    let store = picture_store();
    if store.is_null() {
        return sys::esp!(sys::ESP_ERR_NOT_FOUND);
    }
    let mut head = [0u8; 8];
    head[..4].copy_from_slice(&PICTURE_MARK);
    head[4..].copy_from_slice(&(packed.len() as u32).to_le_bytes());
    unsafe {
        sys::esp!(sys::esp_partition_erase_range(store, 0, PICTURE_ROOM))?;
        sys::esp!(sys::esp_partition_write(store, 8, packed.as_ptr().cast(), packed.len()))?;
        sys::esp!(sys::esp_partition_write(store, 0, head.as_ptr().cast(), head.len()))
    }
}

fn saved_picture() -> Option<Picture> {
    let store = picture_store();
    if store.is_null() {
        return None;
    }
    let read = |at: usize, out: &mut [u8]| {
        sys::esp!(unsafe { sys::esp_partition_read(store, at, out.as_mut_ptr().cast(), out.len()) }).ok()
    };
    let mut head = [0u8; 8];
    read(0, &mut head)?;
    let size = u32::from_le_bytes(head[4..].try_into().unwrap()) as usize;
    if head[..4] != PICTURE_MARK || size > PICTURE_LIMIT {
        return None;
    }
    let mut packed = vec![0; size];
    read(8, &mut packed)?;
    Picture::decode(0, &packed, &mut new_decoder())
}

/// Zlib data from the phone.
enum Packed {
    Map(u32,u8, Vec<u8>),
    Picture(Vec<u8>),
}

/// Unpacks patches on their own thread, so neither the radio nor the picture waits for them.
fn start_unpacking(link: Arc<Mutex<Link>>, feedback:std::sync::mpsc::SyncSender<HudInput>) -> anyhow::Result<Sender<Packed>> {
    let (sender, patches) = channel::<Packed>();
    // Built here because the thread has a small stack.
    let mut decoder = new_decoder();
    std::thread::Builder::new()
        .name("map".into())
        .stack_size(8192)
        .spawn(move || {
            let mut pictures = 0;
            for packed in patches {
                let started = millis();
                let (epoch,id, bytes) = match packed {
                    Packed::Map(epoch,id, bytes) => (epoch,id, bytes),
                    Packed::Picture(bytes) => {
                        pictures += 1;
                        let picture = Picture::decode(pictures, &bytes, &mut decoder).map(Arc::new);
                        let usable = picture.is_some();
                        if usable {
                            link.lock().unwrap().picture = picture;
                        }
                        let saved = usable.then(|| save_picture(&bytes));
                        log::info!("Picture: {} bytes, usable {usable}, saved {saved:?}, {} ms", bytes.len(), millis() - started);
                        continue;
                    }
                };
                let texture = MapTexture::decode(id, &bytes, &mut decoder).map(Arc::new);
                log::info!(
                    "Map patch {id}: {} bytes, usable {}, {} ms",
                    bytes.len(),
                    texture.is_some(),
                    millis() - started
                );
                let usable=texture.is_some();
                let mut state=link.lock().unwrap();
                if state.generation!=epoch || state.peer.is_none(){continue;}
                if usable {
                    state.maps.swap(0, 1);
                    state.maps[0] = texture;
                }
                drop(state);
                let _=feedback.try_send(HudInput::MapReady(epoch,id,usable));
            }
        })?;
    Ok(sender)
}

impl Link {
    pub fn snapshot(&mut self, now: u64) -> (DisplayState, bool, Option<Arc<MapTexture>>) {
        let waydial = self.navigation.displayed(now);
        // A clearly marked, explicit simulation is isolated from real Waze data.
        let demo = waydial.is_some_and(|nav| nav.has(DEMO));
        let hud = self.hud.as_ref().filter(|(_, _, t)| !demo && now.saturating_sub(*t) < hlp::TTL);
        let navigation = match (waydial, hud) {
            (Some(own), Some((waze, _, _))) => Some(own.with_waze(*waze)),
            (own, waze) => waze.map(|(packet, _, _)| *packet).or(own),
        };
        let guide = self.guide.as_ref()
            .filter(|(g, at)| (!demo || g.source == 2) && hud.is_none() && now.saturating_sub(*at) < 15_000
                && navigation.is_some_and(|n| n.has(waydial_firmware::navigation::GUIDANCE)))
            .map(|(g, _)| Arc::clone(g));
        let pose = navigation.and_then(|nav| nav.pose);
        // Only what the view shows, so the others are not drawn again every second.
        let destination=self.destination.as_ref()
            .filter(|(_,at)| now.saturating_sub(*at)<12000 && !demo
                && !navigation.is_some_and(|n| n.has(waydial_firmware::navigation::GUIDANCE)))
            .map(|(p,_)|Arc::clone(p));
        let mut view = if destination.is_some(){View::Map}else{self.view.for_display(navigation)};
        let parked=destination.is_none() && View::Map.for_display(navigation)==View::Clock;
        if !parked || self.passkey.is_some() || self.ota.update()!=Update::Idle {
            self.launcher_until=0;self.preview_until=0;
            self.last_activity_at = now;
            if self.sleeping {
                self.sleeping = false;
                self.double_tap.reset();
                log::info!("ESP32 auto-woke for active ride/event");
            }
        } else if !self.sleeping
            && self.auto_sleep_s > 0
            && now >= self.panel_until
            && now >= self.launcher_until
            && now >= self.preview_until
            && !self.lighting(now)
            && now.saturating_sub(self.last_activity_at) >= u64::from(self.auto_sleep_s) * 1000
        {
            self.sleeping = true;
            self.double_tap.reset();
            log::info!("ESP32 auto-sleep after {}s idle", self.auto_sleep_s);
        }
        if now<self.preview_until {view=self.view;}
        // Touch task only needs the visible mode, never a second render snapshot.
        self.touch_view=destination.is_none().then_some(view);
        self.idle_touch=parked;
        self.demo_touch=demo;
        let song = self.song.as_ref().filter(|_| view == View::Music);
        let faces = Faces {
            phone_battery:self.phone_battery,
            launcher:(now<self.launcher_until).then_some(self.view),
            panel: now<self.panel_until && self.passkey.is_none() && self.ota.update()==Update::Idle,
            phone: if now<self.panel_until {self.phone.clone()} else {None},
            dial: self.dial,
            now: self.clock
                .map(|(seconds, at)| seconds.wrapping_add((now.saturating_sub(at) / 1000) as u32)),
            weather: self.weather.as_ref()
                .filter(|(_, at)| matches!(view, View::Clock | View::Weather) && now.saturating_sub(*at) < WEATHER_TTL)
                .map(|(weather, _)| Arc::clone(weather)),
            position: song.map_or(0, |(song, at)| {
                let since = if song.playing { now.saturating_sub(*at) / 1000 } else { 0 };
                song.position.saturating_add(since as u32).min(song.duration)
            }),
            song: song.map(|(song, _)| Arc::clone(song)),
            picture: self.picture.clone().filter(|_| view == View::Clock && self.dial == Dial::Photo),
        };
        let map = self
            .maps
            .iter()
            .flatten()
            .find(|map| match &destination {
                Some(pin)=>pin.1==Some(map.id()),
                None=>pose.is_some_and(|pose| pose.id == map.id()),
            });
        let effective_light = if self.auto_bright && !self.lighting(now) && now >= self.manual_light_until {
            let t = waydial_firmware::faces::Time::new(faces.now);
            if t.known {
                match t.hour {
                    6..=17 => light::LEVELS,
                    5 | 18..=19 => 3.min(light::LEVELS),
                    _ => 1,
                }
            } else {
                self.light
            }
        } else {
            self.light
        };
        (
            DisplayState {
                destination,
                connected: self.peer.is_some(),
                waydial: waydial.is_some(),
                navigation,
                own: waydial.filter(|own| hud.is_some() && !own.has(DEMO)),
                waze: hud.map(|(_, waze, _)| Arc::clone(waze)),
                guide,
                passkey: self.passkey,
                update: self.ota.update(),
                view,
                vehicle: self.vehicle,
                faces,
                picked: self.picked_at.is_some_and(|at| now.saturating_sub(at) < 1500),
                light: effective_light,
                lighting: self.lighting(now),
                rain_lock: self.rain_lock,
                auto_bright: self.auto_bright,
                panel_page: self.panel_page,
                sleeping: self.sleeping,
                auto_sleep_s: self.auto_sleep_s,
                sd: Default::default(),
                hw: Default::default(),
                custom: self.custom.clone(),
                drag: Default::default(),
                travelled_dm: if waydial.is_some() { self.navigation.travelled_dm(now) } else { 0 },
            },
            self.ota.reboot_due(now),
            map.cloned(),
        )
    }

    pub fn take_sd_action(&mut self) -> u8 {
        std::mem::replace(&mut self.sd_action, 0)
    }

    pub fn take_sd_ble_req(&mut self) -> Option<(u8, String)> {
        self.sd_ble_req.take()
    }

    pub fn sync_sd_faces(&mut self, sd_ready: bool, faces_count: u16, face_active: u16) {
        self.sd_ready = sd_ready;
        self.sd_faces_count = faces_count;
        self.sd_face_active = face_active;
    }

    fn lighting(&self, now: u64) -> bool {
        self.lit_at.is_some_and(|at| now.saturating_sub(at) < light::OPEN_MS)
    }

    fn show(&mut self, view: View) {
        self.view = view;
        self.picked_at = Some(millis());
    }
}

pub fn millis() -> u64 {
    // ESP-IDF returns elapsed microseconds from a monotonic timer.
    unsafe { sys::esp_timer_get_time() as u64 / 1000 }
}

/// Runs `work` on this firmware's own NVS namespace.
fn with_storage<T>(work: impl FnOnce(sys::nvs_handle_t) -> Result<T, sys::EspError>) -> Result<T, sys::EspError> {
    let mut nvs = 0;
    unsafe {
        sys::esp!(sys::nvs_open(c"waydial".as_ptr(), sys::nvs_open_mode_t_NVS_READWRITE, &mut nvs))?;
        let result = work(nvs);
        sys::nvs_close(nvs);
        result
    }
}

fn stored(key: &CStr) -> Option<u8> {
    let mut value = 0;
    with_storage(|nvs| sys::esp!(unsafe { sys::nvs_get_u8(nvs, key.as_ptr(), &mut value) })).ok()?;
    Some(value)
}

fn store(key: &CStr, value: u8) -> Result<(), sys::EspError> {
    with_storage(|nvs| unsafe {
        sys::esp!(sys::nvs_set_u8(nvs, key.as_ptr(), value))?;
        sys::esp!(sys::nvs_commit(nvs))
    })
}

fn stored_u32(key: &CStr) -> Option<u32> {
    let mut value = 0u32;
    with_storage(|nvs| sys::esp!(unsafe { sys::nvs_get_u32(nvs, key.as_ptr(), &mut value) })).ok()?;
    Some(value)
}

fn store_u32(key: &CStr, value: u32) -> Result<(), sys::EspError> {
    with_storage(|nvs| unsafe {
        sys::esp!(sys::nvs_set_u32(nvs, key.as_ptr(), value))?;
        sys::esp!(sys::nvs_commit(nvs))
    })
}

fn stored_str(key: &CStr) -> Option<String> {
    with_storage(|nvs| unsafe {
        let mut len: usize = 0;
        sys::esp!(sys::nvs_get_str(nvs, key.as_ptr(), core::ptr::null_mut(), &mut len))?;
        if len == 0 || len > 64 {
            return Ok(String::new());
        }
        let mut buf = vec![0u8; len];
        sys::esp!(sys::nvs_get_str(nvs, key.as_ptr(), buf.as_mut_ptr().cast(), &mut len))?;
        if buf.last() == Some(&0) {
            buf.pop();
        }
        Ok(String::from_utf8_lossy(&buf).into_owned())
    })
    .ok()
}

fn store_str(key: &CStr, value: &str) -> Result<(), sys::EspError> {
    let clean = CustomConfig::sanitize_tag(value);
    let Ok(cstr) = std::ffi::CString::new(clean) else {
        return Ok(());
    };
    with_storage(|nvs| unsafe {
        sys::esp!(sys::nvs_set_str(nvs, key.as_ptr(), cstr.as_ptr()))?;
        sys::esp!(sys::nvs_commit(nvs))
    })
}

fn stored_custom() -> CustomConfig {
    let flags = stored(c"c_flg").unwrap_or(0b110); // overspeed_pulse=true, show_clock_hud=true
    let warn = stored(c"sp_wrn").unwrap_or(0);
    CustomConfig {
        theme: stored(c"theme").unwrap_or(0) % THEME_COUNT,
        clock_style: stored(c"clk_st").unwrap_or(0) % CLOCK_STYLE_COUNT,
        gauge_style: stored(c"gau_st").unwrap_or(0) % GAUGE_STYLE_COUNT,
        unit_mph: (flags & 1) != 0,
        overspeed_pulse: (flags & 2) != 0,
        show_clock_hud: (flags & 4) != 0,
        speed_warn_kmh: if warn == 0 { 0 } else { warn.clamp(30, 150) },
        rider_tag: stored_str(c"r_tag").map(|s| CustomConfig::sanitize_tag(&s)).unwrap_or_default(),
    }
}

fn store_custom(cfg: &CustomConfig, rain_lock: bool, auto_bright: bool) {
    let _ = store(c"theme", cfg.theme % THEME_COUNT);
    let _ = store(c"clk_st", cfg.clock_style % CLOCK_STYLE_COUNT);
    let _ = store(c"gau_st", cfg.gauge_style % GAUGE_STYLE_COUNT);
    let _ = store(c"c_flg", cfg.flags_byte(rain_lock, auto_bright));
    let _ = store(c"sp_wrn", cfg.speed_warn_kmh);
    let _ = store_str(c"r_tag", &cfg.rider_tag);
    let _ = store(c"rain", u8::from(rain_lock));
    let _ = store(c"abrt", u8::from(auto_bright));
}

pub fn stored_best_0_60() -> u16 {
    stored_u32(c"b060").unwrap_or(0).min(250) as u16
}

/// The brightness to start with, read before Bluetooth so the screen does not flash at night.
pub fn stored_light() -> u8 {
    // Leaves a failure to `start`, which must not go on without the stored bonds.
    let ready = unsafe { sys::nvs_flash_init() } == sys::ESP_OK;
    light::from_stored(if ready { stored(c"light") } else { None })
}

fn stored_view() -> View {
    stored(c"view").map_or(View::default(), View::from_stored)
}

fn store_view(view: View) -> bool {
    let saved = store(c"view", view as u8);
    log::info!("View {view:?} chosen, saved {saved:?}");
    saved.is_ok()
}

/// Tells bonded phones that the services changed, once per GATT revision.
pub fn announce_services() -> anyhow::Result<()> {
    let mut nvs = 0;
    unsafe {
        sys::esp!(sys::nvs_open(
            c"waydial".as_ptr(),
            sys::nvs_open_mode_t_NVS_READWRITE,
            &mut nvs
        ))?;
        let mut announced = 0;
        let read = sys::nvs_get_u8(nvs, c"gatt_rev".as_ptr(), &mut announced);
        let result = if read == sys::ESP_OK && announced == GATT_REVISION {
            Ok(())
        } else {
            log::info!("Announcing GATT revision {GATT_REVISION}");
            sys::ble_svc_gatt_changed(1, u16::MAX);
            sys::esp!(sys::nvs_set_u8(nvs, c"gatt_rev".as_ptr(), GATT_REVISION))
                .and_then(|()| sys::esp!(sys::nvs_commit(nvs)))
        };
        sys::nvs_close(nvs);
        Ok(result?)
    }
}

// ESP-IDF 5.5.3's NimBLE terminates the link when a GATT indication times out.
// Capture the actual Service Changed transaction before the disconnect callback;
// do not treat ordinary notifications or failed pairing as the same problem.
const NO_CONN: u16 = u16::MAX;
static SERVICE_CHANGE_TIMEOUT: AtomicU16 = AtomicU16::new(NO_CONN);
static SERVICE_CHANGE_HANDLE: AtomicU16 = AtomicU16::new(0);

fn find_service_change_handle() {
    // ble_svc_gatt_changed_handle() is feature-gated on GATT caching in IDF
    // 5.5.3. The public characteristic lookup works with either SDK config.
    let uuid16 = |value| sys::ble_uuid16_t {
        u: sys::ble_uuid_t { type_: sys::BLE_UUID_TYPE_16 as u8 },
        value,
    };
    let service = uuid16(0x1801);
    let characteristic = uuid16(0x2a05);
    let mut handle = 0u16;
    let rc = unsafe {
        sys::ble_gatts_find_chr(&service.u, &characteristic.u, std::ptr::null_mut(), &mut handle)
    };
    if rc == 0 {
        SERVICE_CHANGE_HANDLE.store(handle, Ordering::Relaxed);
    }
    log::info!("BLE Service Changed lookup: rc={rc} attribute={handle}");
}

unsafe extern "C" fn trace_gap_event(
    event: *mut sys::ble_gap_event,
    _arg: *mut std::ffi::c_void,
) -> i32 {
    if event.is_null() { return 0; }
    let event = unsafe { &*event };
    if event.type_ as u32 == sys::BLE_GAP_EVENT_NOTIFY_TX as u32 {
        let tx = unsafe { &event.__bindgen_anon_1.notify_tx };
        let service_changed = SERVICE_CHANGE_HANDLE.load(Ordering::Relaxed);
        if tx.indication() != 0 && service_changed != 0 && tx.attr_handle == service_changed {
            log::info!("BLE Service Changed handle={} status={}", tx.conn_handle, tx.status);
            if tx.status == sys::BLE_HS_ETIMEOUT as i32 {
                SERVICE_CHANGE_TIMEOUT.store(tx.conn_handle, Ordering::Relaxed);
                log::warn!("BLE Service Changed confirmation timeout");
            }
        }
    }
    0
}

fn install_gap_trace() {
    // NimBLE retains this listener for the lifetime of the host (one init per boot).
    let listener = Box::leak(Box::new(
        std::mem::MaybeUninit::<sys::ble_gap_event_listener>::zeroed()
    ));
    let rc = unsafe {
        sys::ble_gap_event_listener_register(
            listener.as_mut_ptr(), Some(trace_gap_event), std::ptr::null_mut()
        )
    };
    if rc != 0 { log::warn!("BLE GAP trace registration failed: {rc}"); }
}

/// Clear only the pending Service Changed indication for this authenticated peer.
/// Other CCCD entries, subscription flags, bond keys and revision remain intact.
/// An unconfirmed notification should not be retried forever after a usable
/// navigation session, or after NimBLE explicitly timed out that indication.
fn same_identity(a: &sys::ble_addr_t, b: &sys::ble_addr_t) -> bool {
    (a.type_ & 1) == (b.type_ & 1) && a.val == b.val
}

fn clear_pending_service_change(peer: sys::ble_addr_t) {
    let handle = SERVICE_CHANGE_HANDLE.load(Ordering::Relaxed);
    if handle == 0 { return; }
    let mut key = sys::ble_store_key_cccd {
        peer_addr: peer,
        chr_val_handle: handle,
        ..Default::default()
    };
    // The store uses public/random identity address types (without resolved bit).
    key.peer_addr.type_ &= 1;
    let mut value = sys::ble_store_value_cccd::default();
    let rc = unsafe { sys::ble_store_read_cccd(&key, &mut value) };
    if rc == 0 && value.chr_val_handle == handle && value.value_changed() != 0 {
        value.set_value_changed(0);
        let result = unsafe { sys::ble_store_write_cccd(&value) };
        log::info!("BLE Service Changed pending cleared: rc={result}");
    } else {
        log::info!("BLE Service Changed pending check: rc={rc}");
    }
}

/// Changes the view or the brightness when the rider swipes and taps.
#[derive(Clone)]
pub struct Swiper {
    link: Arc<Mutex<Link>>,
    queue: std::sync::mpsc::SyncSender<HudInput>,
}

impl Swiper {
    pub fn record_best_drag(&self, best_ds: u16) {
        let _ = self.queue.try_send(HudInput::BestDrag(best_ds));
    }

    pub fn send_sd_reply(&self, kind: u8, payload: Vec<u8>) {
        let _ = self.queue.send(HudInput::SdReply { kind, payload });
    }

    pub fn send_sd_notice_err(&self, code: u8, errno: u8) {
        let _ = self.queue.try_send(HudInput::SdNotice(code, errno));
    }

    pub fn wake_pending(&self, now: u64) -> bool {
        self.link.lock().unwrap().double_tap.waiting_second(now)
    }

    pub fn swipe(&self, swipe: Swipe) {
        let mut state = self.link.lock().unwrap();
        let now = millis();
        if state.sleeping || now < state.wake_guard_until {
            return;
        }
        state.last_activity_at = now;
        if state.rain_lock || state.passkey.is_some() || state.ota.update() != Update::Idle {
            return;
        }
        if now<state.launcher_until {state.launcher_until=0;return;}
        if now<state.panel_until {
            if swipe == Swipe::Left {
                state.panel_page = (state.panel_page + 1) % 4;
                state.panel_until = now + 12000;
            } else if swipe == Swipe::Right {
                state.panel_page = (state.panel_page + 3) % 4;
                state.panel_until = now + 12000;
            } else {
                state.panel_until = 0;
            }
            return;
        }
        if swipe==Swipe::Down && !state.lighting(now) {
            state.panel_page = 0;
            state.panel_until = now + 12000;
            return;
        }
        if swipe == Swipe::Up {
            state.lit_at = Some(now);
            return;
        }
        // Any other swipe only puts the open panel away.
        if state.lighting(now) || swipe == Swipe::Down {
            state.lit_at = None;
            return;
        }
        let Some(visible)=state.touch_view else {return;};
        let view = if state.idle_touch && !state.demo_touch {
            visible.swiped(swipe)
        } else {
            visible.visible_swipe(swipe,state.idle_touch,state.demo_touch)
        };
        log::info!("AXS5106L {swipe:?} -> {view:?}");
        state.show(view);
        if state.idle_touch && matches!(view, View::Map | View::Turn | View::Bike) {
            state.preview_until = now + 15000;
        } else {
            state.preview_until = 0;
        }
        drop(state);
        // The radio never waits for this thread, so waiting for room is harmless.
        let _ = self.queue.send(HudInput::Swiped(view));
    }

    pub fn tap(&self, x: i32, y: i32) {
        let mut state = self.link.lock().unwrap();
        let now = millis();
        if state.sleeping {
            // Double-tap anywhere on the sleeping screen wakes the ESP32 cleanly.
            if state.double_tap.register_tap(now, x, y) {
                state.sleeping = false;
                state.last_activity_at = now;
                state.wake_guard_until = now + 450;
                state.panel_until = 0;
                state.launcher_until = 0;
                log::info!("ESP32 woke from sleep via double-tap ({x}, {y})");
            }
            return;
        }
        if now < state.wake_guard_until {
            return;
        }
        state.last_activity_at = now;
        if state.rain_lock { return; }
        let free = state.passkey.is_none() && state.ota.update() == Update::Idle;
        if free && now < state.panel_until {
            // Interactive 4-page Control Center: 0 = Trạng thái, 1 = Hành trình/SD, 2 = Tùy biến PRO, 3 = Hệ thống PRO
            if state.panel_page == 2 {
                if y >= 215 {
                    state.panel_page = if x < 120 { 1 } else { 3 };
                    state.panel_until = now + 12000;
                    return;
                }
                if y < 52 {
                    state.custom.theme = (state.custom.theme + 1) % THEME_COUNT;
                } else if y < 146 {
                    if x < 120 {
                        state.custom.clock_style = (state.custom.clock_style + 1) % CLOCK_STYLE_COUNT;
                    } else {
                        state.custom.gauge_style = (state.custom.gauge_style + 1) % GAUGE_STYLE_COUNT;
                    }
                } else if x < 120 {
                    state.custom.unit_mph = !state.custom.unit_mph;
                } else {
                    state.custom.speed_warn_kmh = match state.custom.speed_warn_kmh {
                        0 => 50,
                        50 => 60,
                        60 => 70,
                        70 => 80,
                        80 => 100,
                        _ => 0,
                    };
                }
                state.panel_until = now + 12000;
                let cfg = state.custom.clone();
                let (rain, abrt) = (state.rain_lock, state.auto_bright);
                drop(state);
                let _ = self.queue.try_send(HudInput::Custom(cfg, rain, abrt));
                return;
            }
            if y >= 175 {
                if state.panel_page == 0 {
                    if x < 120 {
                        state.panel_page = 1;
                        state.panel_until = now + 12000;
                    } else if state.sd_ready {
                        state.panel_until = 0;
                        state.sd_action = 1;
                    } else {
                        state.panel_page = 2;
                        state.panel_until = now + 12000;
                    }
                } else if state.panel_page == 1 {
                    if x < 120 {
                        state.panel_page = 2;
                        state.panel_until = now + 12000;
                    } else {
                        state.sd_action = 2;
                        state.panel_until = now + 12000;
                    }
                } else if x < 120 {
                    state.panel_page = 0;
                    state.panel_until = now + 12000;
                } else {
                    // Page 3 bottom-right button: cycle auto-sleep timeout (60s -> 2p -> Tắt -> 30s).
                    let next = next_sleep_preset(state.auto_sleep_s);
                    state.auto_sleep_s = next;
                    state.panel_until = now + 12000;
                    drop(state);
                    let _ = self.queue.try_send(HudInput::SleepTimeout(next));
                    return;
                }
            } else if state.panel_page == 0 && x >= 120 && (50..=155).contains(&y) {
                // Page 0 middle-right card: enter battery-saving sleep mode immediately.
                state.sleeping = true;
                state.panel_until = 0;
                state.launcher_until = 0;
                state.lit_at = None;
                state.double_tap.reset();
                log::info!("ESP32 manual sleep requested from Control Center");
                return;
            } else if state.panel_page == 1 && (70..=125).contains(&y) {
                state.sd_action = 3;
                state.panel_until = now + 12000;
            } else {
                state.panel_until = 0;
            }
            return;
        }
        if free && state.lighting(now) {
            state.lit_at = Some(now);
            state.manual_light_until = now + 1_800_000;
            let level = light::tapped(state.light, y);
            let changed = std::mem::replace(&mut state.light, level) != level;
            drop(state);
            if changed {
                let _ = self.queue.send(HudInput::Light(level));
            }
            return;
        }
        if free && now<state.launcher_until {
            if let Some(view)=View::launcher(x,y){
                if self.queue.try_send(HudInput::Swiped(view)).is_ok(){
                    state.launcher_until=0;
                    state.show(view);
                    state.preview_until=now+10000;
                    if view==View::Weather && state.peer.is_some(){
                        let _=self.queue.try_send(HudInput::Button(0x44));
                    }
                }
            }
            return;
        }
        if free && state.idle_touch && state.touch_view.is_some() && y>=227 {
            state.launcher_until=now+12000;
            return;
        }
        if free && waydial_firmware::touch::center_tap(x,y,state.quick_at,now) {
            let Some(visible)=state.touch_view else {return;};
            match visible {
                View::Weather => {
                    if state.peer.is_some() && self.queue.try_send(HudInput::Button(0x44)).is_ok(){
                        state.quick_at=Some(now);
                    }
                    return;
                }
                View::Clock => {
                    // If SD wallpapers exist, cycle through them after the built-in dials.
                    let at_last_builtin = matches!(state.dial, Dial::Photo)
                        || (matches!(state.dial, Dial::Rings) && state.picture.is_none());
                    if state.sd_faces_count > 0 && (state.sd_face_active > 0 || at_last_builtin) {
                        state.quick_at = Some(now);
                        state.sd_action = 4; // cycle SD wallpaper (wraps back to 0 -> Digital)
                        if state.sd_face_active >= state.sd_faces_count {
                            state.dial = Dial::Digital;
                        }
                        return;
                    }
                    let dial=match state.dial {
                        Dial::Digital=>Dial::Analog,
                        Dial::Analog=>Dial::Rings,
                        Dial::Rings if state.picture.is_some()=>Dial::Photo,
                        _=>Dial::Digital,
                    };
                    if self.queue.try_send(HudInput::Dial(dial)).is_ok(){
                        state.quick_at=Some(now);
                        state.dial=dial;
                        // LCD147 extension on the existing authenticated tap channel.
                        let _=self.queue.try_send(HudInput::Button(0x40 + dial as u8));
                    }
                    return;
                }
                View::Map | View::Bike | View::Turn => {
                    let next = match visible {
                        View::Map => View::Bike,
                        View::Bike => View::Turn,
                        _ => View::Map,
                    };
                    if self.queue.try_send(HudInput::Swiped(next)).is_ok(){
                        state.quick_at=Some(now);
                        state.show(next);
                    }
                    return;
                }
                _=>{}
            }
        }
        let shown = free && state.touch_view==Some(View::Music) && state.song.is_some();
        drop(state);
        if let Some(code) = button(x, y).filter(|_| shown) {
            let _ = self.queue.send(HudInput::Button(code));
        }
    }
}

pub fn start(link: Arc<Mutex<Link>>) -> anyhow::Result<Swiper> {
    // Guard the stored bonds before the BLE library's NVS initialization fallback.
    let nvs = unsafe { sys::nvs_flash_init() };
    anyhow::ensure!(
        nvs == sys::ESP_OK,
        "Could not open the existing BLE bond store: {nvs}"
    );
    let mut settings = Settings::new(stored_view());
    let mut saved_vehicle = stored(c"vehicle").and_then(Vehicle::from_wire).unwrap_or_default();
    let mut saved_dial = stored(c"dial").and_then(Dial::from_wire).unwrap_or_default();
    let build_clock: u32 = option_env!("WAYDIAL_BUILD_LOCAL_EPOCH")
        .and_then(|s| s.parse().ok())
        .unwrap_or(0);
    let mut saved_clock = stored_u32(c"clock_s").unwrap_or(0);
    let initial_clock = saved_clock.max(build_clock);
    let saved_rain = stored(c"rain").is_some_and(|v| v != 0);
    let saved_abrt = stored(c"abrt").map_or(true, |v| v != 0);
    let saved_sleep_s = stored_u32(c"sleep_s").map_or(60u16, |v| (v as u16).min(300));
    let saved_custom = stored_custom();
    let picture = saved_picture().map(Arc::new);
    log::info!("Watch face {saved_dial:?}, own picture {}, initial clock {initial_clock}, theme={}, clock_style={}, gauge={}, sleep={}s",
        picture.is_some(), saved_custom.theme, saved_custom.clock_style, saved_custom.gauge_style, saved_sleep_s);
    {
        let mut state = link.lock().unwrap();
        state.view = settings.view;
        state.vehicle = saved_vehicle;
        state.dial = saved_dial;
        state.light = stored_light();
        state.rain_lock = saved_rain;
        state.auto_bright = saved_abrt;
        state.auto_sleep_s = saved_sleep_s;
        state.last_activity_at = millis();
        state.custom = saved_custom;
        state.picture = picture;
        if initial_clock > 0 {
            state.clock = Some((initial_clock, millis()));
        }
    }
    // Keep parsing, allocation, flash writes and longer replies off the NimBLE host stack. Detect a
    // dropped chunk even if the bounded queue was full when it arrived.
    let (queue, inputs) = std::sync::mpsc::sync_channel::<HudInput>(24);
    let device = BLEDevice::take();
    let _ = device.set_power(PowerType::Default, PowerLevel::P9);
    let _ = device.set_power(PowerType::Advertising, PowerLevel::P9);
    let _ = device.set_power(PowerType::ConnHdl0, PowerLevel::P9);
    device.set_preferred_mtu(517)?;
    device
        .security()
        .set_auth(AuthReq::all())
        .set_io_cap(SecurityIOCap::DisplayOnly)
        .resolve_rpa();
    let server = device.get_server();
    server.advertise_on_disconnect(true);
    let data = Arc::clone(&link);
    server.on_connect(move |server, peer| {
        let mut state = data.lock().unwrap();
        if state.peer == Some(peer.conn_handle()) {
            log::warn!("BLE duplicate connect event ignored: handle={}", peer.conn_handle());
            return;
        }
        if state.peer.is_some() {
            drop(state);
            let _ = server.disconnect(peer.conn_handle());
            return;
        }
        SERVICE_CHANGE_TIMEOUT.store(NO_CONN, Ordering::Relaxed);
        state.peer = Some(peer.conn_handle());
        state.connected_at = millis();
        state.nav_frames = 0;
        let _ = server.update_conn_params(peer.conn_handle(), 12, 24, 0, 500);
        state.generation = state.generation.wrapping_add(1);
        state.hud = None;
        state.secured = false;
        state.incoming_map = Assembler::default();
        state.maps = Default::default();
        state.navigation = Receiver::default();
        state.passkey = None;
        drop(state);
        log::info!("BLE peer connected handle={} interval={:.2}ms latency={} supervision={}ms bonded={}",
            peer.conn_handle(), f32::from(peer.interval()) * 1.25, peer.latency(),
            u32::from(peer.timeout()) * 10, peer.bonded());
    });
    let data = Arc::clone(&link);
    server.on_disconnect(move |peer, reason| {
        let mut state = data.lock().unwrap();
        let status = reason.as_ref().err().map_or(0, |error| error.code());
        if state.peer != Some(peer.conn_handle()) {
            log::warn!("BLE disconnect for inactive handle={} reason=0x{status:x}", peer.conn_handle());
            return;
        }
        let elapsed = millis().saturating_sub(state.connected_at);
        let nav_frames = state.nav_frames;
        let timed_out = SERVICE_CHANGE_TIMEOUT.swap(NO_CONN, Ordering::Relaxed) == peer.conn_handle();
        // Navigation writes have WRITE_ENC | WRITE_AUTHEN; a decoded packet proves
        // that this application could use the secured characteristics.
        let usable = nav_frames > 0 && (state.secured || peer.bonded());
        state.peer = None;
        state.destination = None;
        state.guide = None;
        state.hud = None;
        state.song = None;
        state.phone_battery=None;state.phone=None;state.panel_until=0;state.launcher_until=0;state.preview_until=0;
        state.weather=None;
        state.incoming_picture = Parts::default();
        state.incoming_map = Assembler::default();
        state.passkey = None;
        state.navigation = Receiver::default();
        state.ota.disconnect();
        state.secured = false;
        let peer_id: sys::ble_addr_t = peer.id_address().into();
        if timed_out {
            state.repair_peer = Some(peer_id);
        }
        drop(state);
        log::info!("BLE peer disconnected reason=0x{status:x} {reason:?} duration={}ms nav={} service_timeout={} bonded={} encrypted={}",
            elapsed, nav_frames, timed_out, peer.bonded(), peer.encrypted());
        if timed_out || usable {
            clear_pending_service_change(peer_id);
        }
    });
    let data = Arc::clone(&link);
    server.on_passkey_request(move || {
        // The Bluetooth controller is running when the ESP32 RNG is sampled.
        let mut value = unsafe { sys::esp_random() };
        while value >= 4_294_000_000 {
            value = unsafe { sys::esp_random() };
        }
        let code = value % 1_000_000;
        data.lock().unwrap().passkey = Some(code);
        code
    });
    let data = Arc::clone(&link);
    server.on_authentication_complete(move |_, peer, result| {
        let mut state = data.lock().unwrap();
        if state.peer == Some(peer.conn_handle()) {
            state.passkey = None;
            state.secured = result.is_ok() && peer.encrypted() && peer.authenticated();
        }
        let peer_id: sys::ble_addr_t = peer.id_address().into();
        let repair = state.peer == Some(peer.conn_handle()) && state.secured
            && state.repair_peer.as_ref().is_some_and(|previous| same_identity(previous, &peer_id));
        drop(state);
        // In this pinned NimBLE version ENC_CHANGE is delivered before
        // ble_gatts_bonding_restored(). A failed pending CCCD write from the
        // disconnect can be retried now, before the same indication is sent.
        if repair { clear_pending_service_change(peer_id); }
        log::info!("BLE authentication {result:?} bonded={} encrypted={} authenticated={}",
            peer.bonded(), peer.encrypted(), peer.authenticated());
    });

    let service_id = uuid128!("9e4d0001-4c6b-4f74-901a-e9bb870d2fc2");
    let write =
        NimbleProperties::WRITE | NimbleProperties::WRITE_ENC | NimbleProperties::WRITE_AUTHEN;
    let service = server.create_service(service_id);
    let mut service = service.lock();
    let nav =
        service.create_characteristic(uuid128!("9e4d0002-4c6b-4f74-901a-e9bb870d2fc2"), write);
    let data = Arc::clone(&link);
    nav.lock().on_write(move |args| {
        let mut state = data.lock().unwrap();
        if state.peer == Some(args.desc().conn_handle()) && state.ota.update() == Update::Idle {
            if let Some(packet) = Navigation::decode(args.recv_data()) {
                if state.navigation.session() != Some(packet.session) {
                    log::info!("WayDial session started");
                }
                if state.navigation.accept(packet, millis()) {
                    state.nav_frames = state.nav_frames.saturating_add(1);
                }
            }
        }
    });
    let control = service.create_characteristic(
        uuid128!("9e4d0003-4c6b-4f74-901a-e9bb870d2fc2"),
        write | NimbleProperties::READ | NimbleProperties::READ_ENC | NimbleProperties::READ_AUTHEN,
    );
    let data = Arc::clone(&link);
    control.lock().on_read(move |attribute, peer| {
        let state = data.lock().unwrap();
        if state.peer == Some(peer.conn_handle()) {
            attribute.set_value(&state.ota.status());
        } else {
            attribute.set_value(&[0; 12]);
        }
    });
    let data = Arc::clone(&link);
    control.lock().on_write(move |args| {
        let mut state = data.lock().unwrap();
        if state.peer == Some(args.desc().conn_handle()) {
            if let [operation] = args.recv_data() {
                if *operation == 1 && state.ota.update() != Update::Restarting {
                    state.navigation = Receiver::default();
                    state.hud = None;
                }
                state.ota.control(*operation, millis());
            }
        }
    });
    let upload =
        service.create_characteristic(uuid128!("9e4d0004-4c6b-4f74-901a-e9bb870d2fc2"), write);
    let data = Arc::clone(&link);
    upload.lock().on_write(move |args| {
        let mut state = data.lock().unwrap();
        if state.peer == Some(args.desc().conn_handle()) {
            state.ota.append(args.recv_data());
        }
    });
    service
        .create_characteristic(
            uuid128!("9e4d0005-4c6b-4f74-901a-e9bb870d2fc2"),
            NimbleProperties::READ,
        )
        .lock()
        .set_value(&[FEATURE_ROAD_SIGNS | FEATURE_ROUTE_SHAPE | FEATURE_MAP | FEATURE_SIGN_DETAIL]);
    // Present only so the app can find route-shape support without a GATT read.
    service
        .create_characteristic(
            uuid128!("9e4d0006-4c6b-4f74-901a-e9bb870d2fc2"),
            NimbleProperties::READ,
        )
        .lock()
        .set_value(&[FEATURE_ROUTE_SHAPE]);
    let map =
        service.create_characteristic(uuid128!("9e4d0007-4c6b-4f74-901a-e9bb870d2fc2"), write);
    service
        .create_characteristic(
            uuid128!("9e4d0008-4c6b-4f74-901a-e9bb870d2fc2"),
            NimbleProperties::READ,
        )
        .lock()
        .set_value(&[FEATURE_SIGN_DETAIL]);
    let unpacker = start_unpacking(Arc::clone(&link),queue.clone())?;
    let map_unpacker = unpacker.clone();
    let map_link = Arc::clone(&link);
    map.lock().on_write(move |args| {
        let mut state = map_link.lock().unwrap();
        if state.peer != Some(args.desc().conn_handle()) || state.ota.update() != Update::Idle {
            return;
        }
        if let Some(patch) = state.incoming_map.push(args.recv_data()) {
            let _ = map_unpacker.send(Packed::Map(state.generation,patch.0, patch.1));
        }
    });
    // Authenticated, read-only diagnostics. Report only fresh HLP data, no position.
    let stats = service.create_characteristic(
        uuid128!("9e4d0009-4c6b-4f74-901a-e9bb870d2fc2"),
        NimbleProperties::READ | NimbleProperties::READ_ENC | NimbleProperties::READ_AUTHEN,
    );
    let data = Arc::clone(&link);
    stats.lock().on_read(move |attr, peer| {
        let state = data.lock().unwrap();
        let mut out = [0u8; 16];
        if state.peer == Some(peer.conn_handle()) {
            out[..4].copy_from_slice(b"HLP1");
            out[4..8].copy_from_slice(&state.hud_frames.to_le_bytes());
            if let Some((nav, _, at)) = &state.hud {
                let age = millis().saturating_sub(*at);
                if age < hlp::TTL {
                    out[8] = nav.speed_limit;
                    out[9] = nav.sign_type;
                    out[10..12].copy_from_slice(&nav.sign_meters.to_le_bytes());
                    out[12..14].copy_from_slice(&(age as u16).to_le_bytes());
                    out[14] = nav.flags;
                    out[15] = 1;
                }
            }
        }
        attr.set_value(&out);
    });
    let vehicle =
        service.create_characteristic(uuid128!("9e4d000a-4c6b-4f74-901a-e9bb870d2fc2"), write);
    let data = Arc::clone(&link);
    let chosen = queue.clone();
    vehicle.lock().on_write(move |args| {
        let mut state = data.lock().unwrap();
        if state.peer != Some(args.desc().conn_handle()) {
            return;
        }
        if let Some(vehicle) = args.recv_data().first().copied().and_then(Vehicle::from_wire) {
            state.vehicle = vehicle;
            let _ = chosen.try_send(HudInput::Vehicle(vehicle));
        }
    });
    // Time, weather, music and watch faces from WayDial.
    let extras =
        service.create_characteristic(uuid128!("9e4d000b-4c6b-4f74-901a-e9bb870d2fc2"), write);
    let data = Arc::clone(&link);
    let chosen = queue.clone();
    extras.lock().on_write(move |args| {
        let now = millis();
        let mut state = data.lock().unwrap();
        if state.peer != Some(args.desc().conn_handle()) || state.ota.update() != Update::Idle {
            return;
        }
        match Message::decode(args.recv_data()) {
            Some(Message::Time(seconds)) => {
                state.clock = Some((seconds, now));
                let _ = chosen.try_send(HudInput::Clock(seconds));
            }
            Some(Message::Destination(pin)) => state.destination=pin.map(|p|(Arc::new(p),now)),
            Some(Message::Guide(info)) => state.guide=info.map(|g|(Arc::new(g),now)),
            Some(Message::Prefs { rain_lock, auto_bright }) => {
                state.rain_lock = rain_lock;
                state.auto_bright = auto_bright;
                state.sleeping = false;
                state.last_activity_at = now;
                state.double_tap.reset();
                if state.idle_touch { state.preview_until = now + 20_000; }
                if auto_bright { state.manual_light_until = 0; }
                let _ = chosen.try_send(HudInput::Prefs(rain_lock, auto_bright));
            }
            Some(Message::Custom { config, rain_lock, auto_bright }) => {
                state.custom = config.clone();
                state.rain_lock = rain_lock;
                state.auto_bright = auto_bright;
                state.sleeping = false;
                state.last_activity_at = now;
                state.double_tap.reset();
                if state.idle_touch { state.preview_until = now + 20_000; }
                if auto_bright { state.manual_light_until = 0; }
                let _ = chosen.try_send(HudInput::Custom(config, rain_lock, auto_bright));
            }
            Some(Message::SdRequest { sub, name }) => {
                if sub == 2 {
                    state.sleeping = false;
                    state.last_activity_at = now;
                    state.double_tap.reset();
                }
                state.sd_ble_req = Some((sub, name));
            }
            Some(Message::Phone(net,name)) => state.phone=Some(Arc::new((net,name))),
            Some(Message::Battery(level)) => state.phone_battery=Some(level),
            Some(Message::ClearWeather) => state.weather=None,
            Some(Message::Weather(weather)) => state.weather = Some((Arc::new(weather), now)),
            Some(Message::Song(song)) => state.song = song.map(|song| (Arc::new(song), now)),
            Some(Message::Dial(dial)) => {
                state.dial = dial;
                state.sleeping = false;
                state.last_activity_at = now;
                state.double_tap.reset();
                if state.idle_touch { state.preview_until = now + 20_000; }
                let _ = chosen.try_send(HudInput::Dial(dial));
            }
            Some(Message::View(view)) => {
                state.launcher_until=0;
                state.sleeping = false;
                state.last_activity_at = now;
                state.double_tap.reset();
                if state.idle_touch {state.preview_until=now+20_000;}
                // Same save/schema path as a swipe, no new GATT characteristic.
                if state.view != view && chosen.try_send(HudInput::Swiped(view)).is_ok() {
                    state.show(view);
                }
            }
            Some(Message::Picture { index, count, data }) => {
                if let Some(packed) = state.incoming_picture.push(index, count, data) {
                    let _ = unpacker.send(Packed::Picture(packed));
                }
            }
            None => log::warn!("Unreadable extra of {} bytes", args.recv_data().len()),
        }
    });
    // Taps on the music view, for WayDial to act on.
    let taps = service.create_characteristic(
        uuid128!("9e4d000c-4c6b-4f74-901a-e9bb870d2fc2"),
        NimbleProperties::NOTIFY,
    );
    drop(service);

    // Separate, authenticated service. HUD writes cannot reach the OTA decoder.
    let hud = server.create_service(uuid128!("8a7e0001-4d6e-4c48-9a9d-484c504c0001"));
    let mut hud = hud.lock();
    let tx = hud.create_characteristic(
        uuid128!("8a7e0002-4d6e-4c48-9a9d-484c504c0001"),
        write | NimbleProperties::WRITE_NO_RSP,
    );
    let rx = hud.create_characteristic(
        uuid128!("8a7e0003-4d6e-4c48-9a9d-484c504c0001"),
        NimbleProperties::NOTIFY,
    );
    let swiper = Swiper { link: Arc::clone(&link), queue: queue.clone() };
    let data = Arc::clone(&link);
    let subscribed = queue.clone();
    rx.lock().on_subscribe(move |_, peer, flags| {
        if !flags.is_empty() {
            let generation = data.lock().unwrap().generation;
            let _ = subscribed.try_send(HudInput::Subscribed { generation, peer: peer.conn_handle() });
        }
    });
    let data = Arc::clone(&link);
    let mut serial = 0u32;
    tx.lock().on_write(move |args| {
        let peer = args.desc().conn_handle();
        let state = data.lock().unwrap();
        if state.peer == Some(peer) && state.ota.update() == Update::Idle {
            serial = serial.wrapping_add(1);
            let _ = queue.try_send(HudInput::Chunk {
                generation: state.generation,
                serial,
                peer,
                at: millis(),
                bytes: args.recv_data().to_vec(),
            });
        }
    });
    let notify = Arc::clone(&rx);
    std::thread::Builder::new().name("waze-hlp".into()).stack_size(16384).spawn(move || {
        // One line, in pieces that fit the connection. NimBLE refuses a piece while its buffers
        // are full, and a line cut short would spoil the next one, so wait for room.
        let send = |line: &[u8], peer: u16| {
            let size = usize::from(unsafe { sys::ble_att_mtu(peer) }.saturating_sub(3)).max(20);
            line.chunks(size).all(|part| {
                (0..50).any(|attempt| {
                    if attempt > 0 {
                        std::thread::sleep(std::time::Duration::from_millis(10));
                    }
                    notify.lock().notify_with(part, peer).is_ok()
                })
            })
        };
        let mut decoder = hlp::Decoder::default();
        let (mut epoch, mut expected) = (0, 0);
        let mut sd_xfer_id: u8 = 0;
        // The phone that has said hello on this connection.
        let mut greeted = None;
        for input in inputs {
            let (generation, serial, peer, at, bytes) = match input {
                HudInput::Swiped(view) => {
                    settings.choose(view);
                    store_view(view);
                    let conn = link.lock().unwrap().peer;
                    if let Some(conn) = conn {
                        let _ = taps.lock().notify_with(&[0x52, view as u8], conn);
                    }
                    let current = link.lock().unwrap().generation == epoch;
                    if let Some(peer) = greeted.filter(|_| current) {
                        let told = settings.schema().iter().all(|line| send(line.as_bytes(), peer));
                        log::info!("New view told to Waze Mod: {told}");
                    }
                    continue;
                }
                HudInput::Vehicle(vehicle) => {
                    if vehicle != saved_vehicle {
                        let saved = store(c"vehicle", vehicle as u8);
                        log::info!("Vehicle {vehicle:?} chosen, saved {saved:?}");
                        if saved.is_ok() {
                            saved_vehicle = vehicle;
                        }
                    }
                    continue;
                }
                HudInput::Dial(dial) => {
                    if dial != saved_dial {
                        let saved = store(c"dial", dial as u8);
                        log::info!("Watch face {dial:?} chosen, saved {saved:?}");
                        if saved.is_ok() {
                            saved_dial = dial;
                        }
                    }
                    continue;
                }
                HudInput::Light(level) => {
                    let saved = store(c"light", level);
                    log::info!("Brightness {level} chosen, saved {saved:?}");
                    continue;
                }
                HudInput::Clock(seconds) => {
                    if seconds > 0 && seconds.abs_diff(saved_clock) >= 60 {
                        if store_u32(c"clock_s", seconds).is_ok() {
                            saved_clock = seconds;
                        }
                    }
                    continue;
                }
                HudInput::Prefs(rain_lock, auto_bright) => {
                    let _ = store(c"rain", u8::from(rain_lock));
                    let _ = store(c"abrt", u8::from(auto_bright));
                    log::info!("HUD prefs saved rain_lock={rain_lock} auto_bright={auto_bright}");
                    continue;
                }
                HudInput::Custom(cfg, rain_lock, auto_bright) => {
                    store_custom(&cfg, rain_lock, auto_bright);
                    log::info!("HUD custom saved theme={} clock={} gauge={} mph={} warn={}",
                        cfg.theme, cfg.clock_style, cfg.gauge_style, cfg.unit_mph, cfg.speed_warn_kmh);
                    continue;
                }
                HudInput::BestDrag(best_ds) => {
                    let _ = store_u32(c"b060", u32::from(best_ds));
                    log::info!("New real 0-60 km/h record saved: {}.{}s", best_ds / 10, best_ds % 10);
                    continue;
                }
                HudInput::SleepTimeout(secs) => {
                    let _ = store_u32(c"sleep_s", u32::from(secs));
                    log::info!("Auto-sleep timeout saved: {}s", secs);
                    continue;
                }
                HudInput::SdNotice(code, errno) => {
                    let peer = link.lock().unwrap().peer;
                    if let Some(conn) = peer {
                        let res = taps.lock().notify_with(&[0x62, code, errno], conn);
                        log::info!("SD BLE notice code={code} errno={errno} sent={}", res.is_ok());
                    }
                    continue;
                }
                HudInput::SdReply { kind, payload } => {
                    let (peer, gen_start) = {
                        let s = link.lock().unwrap();
                        (s.peer, s.generation)
                    };
                    if let Some(conn) = peer {
                        sd_xfer_id = sd_xfer_id.wrapping_add(1).max(1);
                        // Cap at 244 B (1 single BLE 4.2 DLE PDU) to prevent L2CAP fragmentation drops on Android 9.
                        let mtu = usize::from(unsafe { sys::ble_att_mtu(conn) }.saturating_sub(3)).clamp(20, 244);
                        let chunks = waydial_firmware::trip::encode_ble_chunks(kind, sd_xfer_id, &payload, mtu);
                        let total = chunks.len();
                        let mut sent_ok = 0usize;
                        for pkt in &chunks {
                            let still_alive = {
                                let s = link.lock().unwrap();
                                s.peer == Some(conn) && s.generation == gen_start
                            };
                            if !still_alive { break; }
                            let ok = (0..40).any(|attempt| {
                                if attempt > 0 {
                                    std::thread::sleep(std::time::Duration::from_millis(15));
                                }
                                taps.lock().notify_with(pkt, conn).is_ok()
                            });
                            if !ok { break; }
                            sent_ok += 1;
                            if total > 2 {
                                std::thread::sleep(std::time::Duration::from_millis(12));
                            }
                        }
                        log::info!("SD BLE stream kind=0x{kind:02x} bytes={} chunks={sent_ok}/{total} mtu={mtu}", payload.len());
                    }
                    continue;
                }
                HudInput::MapReady(epoch,id,ok) => {
                    let peer={
                        let s=link.lock().unwrap();
                        s.peer.filter(|_|s.generation==epoch)
                    };
                    if let Some(conn)=peer{
                        let _=taps.lock().notify_with(&[0x51,id,u8::from(ok)],conn);
                    }
                    continue;
                }
                HudInput::Button(code) => {
                    let peer = link.lock().unwrap().peer;
                    let told = peer.map(|peer| taps.lock().notify_with(&[code], peer));
                    log::info!("HUD touch {code} told: {told:?}");
                    continue;
                }
                HudInput::Subscribed { generation, peer } => {
                    if link.lock().unwrap().generation == generation {
                        log::info!("Waze Mod subscribed, declaration sent: {}", send(hlp::DEV, peer));
                    }
                    continue;
                }
                HudInput::Chunk { generation, serial, peer, at, bytes } => (generation, serial, peer, at, bytes),
            };
            if epoch != generation {
                decoder = hlp::Decoder::default();
                epoch = generation;
                greeted = None;
            } else if serial != expected {
                decoder.lost_chunk();
            }
            expected = serial.wrapping_add(1);
            decoder.push(&bytes, |event| {
                let mut state = link.lock().unwrap();
                if state.generation != generation || state.peer != Some(peer)
                    || state.ota.update() != Update::Idle { return; }
                match event {
                    hlp::Event::Ping => {
                        drop(state);
                        send(hlp::PONG, peer);
                    }
                    hlp::Event::Clear => state.hud = None,
                    hlp::Event::Hello { new_session, ask } => {
                        if new_session {
                            state.hud = None;
                        }
                        drop(state);
                        log::info!("Waze Mod said hello, new session {new_session}, declare again {ask}");
                        if ask {
                            send(hlp::DEV, peer);
                        }
                        greeted = Some(peer);
                        let described = settings.schema().iter().all(|line| send(line.as_bytes(), peer));
                        log::info!("Settings offered to Waze Mod: {described}");
                    }
                    hlp::Event::Config(line) => {
                        drop(state);
                        let before = settings.view;
                        if let Some(answer) = settings.handle(&line, store_view) {
                            if settings.view != before {
                                link.lock().unwrap().show(settings.view);
                            }
                            send(answer.as_bytes(), peer);
                        }
                    }
                    hlp::Event::State(nav, waze) => {
                        // Which kinds of data arrive, never their content: no streets, no places.
                        if state.hud.is_none() {
                            log::info!(
                                "Waze Mod data: flags {:#04x}, turn {}, street {}, lanes {}, arrival {}, alerts {}",
                                nav.flags, waze.turn != 0, !waze.street.is_empty(), waze.lanes.len(),
                                !waze.arrival.is_empty(), waze.alerts.len()
                            );
                        }
                        state.hud = Some((nav, Arc::new(waze), at));
                        state.hud_frames = state.hud_frames.wrapping_add(1);
                    }
                }
            });
        }
    })?;
    drop(hud);
    server.start()?;
    find_service_change_handle();
    install_gap_trace();
    // Record a genuine GATT revision change before accepting any connection.
    // Do not inject Service Changed into the phone's active navigation writes
    // after its first authentication. New phones discover the current layout.
    if let Err(err) = announce_services() {
        log::warn!("Could not record the GATT revision: {err}");
    }
    log::info!("MotoHUD BLE stability 0.8.2");
    let mut advertising = device.get_advertising().lock();
    advertising
        .min_interval(32)
        .max_interval(64)
        .scan_response(true)
        .set_raw_data(hlp::ADV)?;
    advertising.set_raw_scan_response_data(hlp::SCAN)?;
    advertising.start()?;
    log::info!("BLE advertising");
    Ok(swiper)
}
