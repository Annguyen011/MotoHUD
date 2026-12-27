//! The rider's choice of view, made by swiping on the screen or in Waze Mod, which shows it under Cài đặt Mod → Thiết bị and sends changes
//! back in one transaction: https://wazemod.io.vn/tai-lieu/esp32/cau-hinh-thiet-bi-dong
use crate::touch::Swipe;
use serde_json::{json, Value};

#[derive(Clone, Copy, Debug, Default, Eq, PartialEq)]
pub enum View {
    /// Full-screen map with speed and alerts.
    #[default]
    Map,
    /// Turn, speed and alerts only. Needs nothing but Waze Mod.
    Turn,
    /// The motorcycle scene below a small map.
    Bike,
    Clock,
    Weather,
    Music,
}

const VIEWS: [(View, &str, &str); 6] = [
    (View::Map, "map", "Bản đồ"),
    (View::Turn, "turn", "Chỉ đường"),
    (View::Bike, "bike", "Xe 3D"),
    (View::Clock, "clock", "Đồng hồ"),
    (View::Weather, "weather", "Thời tiết"),
    (View::Music, "music", "Nhạc"),
];

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum MenuItem {
    View(View),
    Doom,
    Brightness,
}

/// 2 x 4 smartwatch app grid aligned top-to-bottom with `portrait::axs_point` (`y` 239..0).
pub fn menu_item(x: i32, y: i32) -> Option<MenuItem> {
    if !(4..236).contains(&x) || !(0..240).contains(&y) || (116..124).contains(&x) {
        return None;
    }
    let row = 3 - (y / 60).min(3);
    let col = i32::from(x >= 120);
    match row * 2 + col {
        0 => Some(MenuItem::View(View::Map)),
        1 => Some(MenuItem::View(View::Turn)),
        2 => Some(MenuItem::View(View::Bike)),
        3 => Some(MenuItem::View(View::Clock)),
        4 => Some(MenuItem::View(View::Weather)),
        5 => Some(MenuItem::View(View::Music)),
        6 => Some(MenuItem::Doom),
        7 => Some(MenuItem::Brightness),
        _ => None,
    }
}

impl View {
    pub const COUNT: usize = VIEWS.len();

    // A 2 x 3 launcher within the AXS5106L logical square.
    pub fn launcher(x:i32,y:i32)->Option<Self>{
        if !(4..236).contains(&x) || !(4..236).contains(&y) || (116..124).contains(&x)
            || !(4..76).contains(&(y%80)){return None;}
        Self::from_wire((2*(y/80)+x/120) as u8)
    }

    pub fn from_wire(value: u8) -> Option<Self> {
        VIEWS.get(usize::from(value)).map(|v| v.0)
    }

    pub fn from_stored(value: u8) -> Self {
        Self::from_wire(value).unwrap_or_default()
    }

    // Use the selected dial while idle without changing the stored driving view.
    pub fn for_display(self, nav: Option<crate::navigation::Navigation>) -> Self {
        use crate::navigation::{GUIDANCE, DEMO, SPEED};
        if nav.is_some_and(|n| n.has(DEMO)) { return self.during_demo(); }
        let guiding = nav.is_some_and(|n| n.has(GUIDANCE) || !n.route.is_empty());
        if guiding && matches!(self,Self::Clock|Self::Weather|Self::Music) { return Self::Map; }
        // A parked GPS fix can fluctuate by a few km/h. Do not wake the driving UI.
        let active = guiding || nav.is_some_and(|n| n.has(SPEED) && n.speed_tenths >= 40);
        if !active && matches!(self, Self::Map | Self::Bike | Self::Turn) {
            Self::Clock
        } else { self }
    }

    pub fn during_demo(self) -> Self {
        match self { Self::Map | Self::Bike | Self::Turn => self, _ => Self::Map }
    }

    /// The next view when swiping left, the one before when swiping right, round and round.
    /// Up and down are for the brightness.
    pub fn visible_swipe(self,swipe:Swipe,idle:bool,demo:bool)->Self {
        let mut next=self.swiped(swipe);
        for _ in 0..Self::COUNT {
            if idle && matches!(next,Self::Clock|Self::Music|Self::Weather) {return next;}
            if demo && matches!(next,Self::Map|Self::Turn|Self::Bike) {return next;}
            if !idle && !demo && matches!(next,Self::Map|Self::Turn|Self::Bike) {return next;}
            next=next.swiped(swipe);
        }
        self
    }

    pub fn swiped(self, swipe: Swipe) -> Self {
        let step = match swipe {
            Swipe::Left => 1,
            Swipe::Right => VIEWS.len() - 1,
            Swipe::Up | Swipe::Down => 0,
        };
        VIEWS[(self as usize + step) % VIEWS.len()].0
    }

    pub fn label(self) -> &'static str {
        VIEWS[self as usize].2
    }

    fn id(self) -> &'static str {
        VIEWS[self as usize].1
    }
}

struct Draft {
    transaction: u64,
    view: Option<View>,
    error: Option<&'static str>,
}

pub struct Settings {
    pub view: View,
    revision: u32,
    draft: Option<Draft>,
    /// A repeated commit is confirmed again but not applied again.
    applied: Option<u64>,
}

impl Settings {
    pub fn new(view: View) -> Self {
        Self { view, revision: 1, draft: None, applied: None }
    }

    /// Takes a view chosen on the screen itself. A change under way in Waze Mod is then stale.
    pub fn choose(&mut self, view: View) {
        self.view = view;
        self.revision = self.revision.wrapping_add(1).max(1);
        self.draft = None;
        self.applied = None;
    }

    /// The lines that describe the settings, sent after every "hi" and after a swipe.
    pub fn schema(&self) -> [String; 3] {
        let revision = self.revision;
        let options: Vec<Value> = VIEWS
            .iter()
            .map(|(_, id, label)| json!({"value": id, "label": label}))
            .collect();
        [
            json!({"v": 1, "t": "cfg_begin", "rev": revision, "count": 1, "title": "MotoHUD"}),
            json!({"v": 1, "t": "cfg_item", "rev": revision, "id": "view", "kind": "selection",
                "label": "Giao diện", "value": self.view.id(), "options": options}),
            json!({"v": 1, "t": "cfg_end", "rev": revision}),
        ]
        .map(|line| line.to_string() + "\n")
    }

    /// Handles one cfg_ line and returns the answer to a commit. `save` must have stored the view
    /// when it returns true, because Waze Mod then tells the rider it is saved.
    pub fn handle(&mut self, v: &Value, save: impl FnOnce(View) -> bool) -> Option<String> {
        let transaction = v["tx"].as_u64()?;
        match v["t"].as_str()? {
            "cfg_set_begin" => {
                let error = if v["rev"] != self.revision {
                    Some("stale revision")
                } else if v["count"] != 1 {
                    Some("wrong count")
                } else {
                    None
                };
                self.applied = None;
                self.draft = Some(Draft { transaction, view: None, error });
                None
            }
            "cfg_set" => {
                let draft = self.draft.as_mut().filter(|d| d.transaction == transaction)?;
                let view = VIEWS.iter().find(|known| v["value"] == known.1).map(|known| known.0);
                if v["id"] != "view" || draft.view.is_some() {
                    draft.error = draft.error.or(Some("unknown or repeated field"));
                } else if view.is_none() {
                    draft.error = draft.error.or(Some("invalid value"));
                }
                draft.view = draft.view.or(view);
                None
            }
            "cfg_set_commit" if self.applied == Some(transaction) => Some(self.accepted(transaction)),
            "cfg_set_commit" => {
                let draft = self.draft.take().filter(|d| d.transaction == transaction);
                let error = match draft {
                    None => "no such transaction",
                    Some(Draft { error: Some(error), .. }) => error,
                    Some(Draft { view: None, .. }) => "missing value",
                    Some(Draft { view: Some(view), .. }) => {
                        if save(view) {
                            self.view = view;
                            self.revision = self.revision.wrapping_add(1).max(1);
                            self.applied = Some(transaction);
                            return Some(self.accepted(transaction));
                        }
                        "could not save"
                    }
                };
                let answer = json!({"v": 1, "t": "cfg_ack", "tx": transaction, "ok": false,
                    "field": "view", "error": error});
                Some(answer.to_string() + "\n")
            }
            _ => None,
        }
    }

    fn accepted(&self, transaction: u64) -> String {
        json!({"v": 1, "t": "cfg_ack", "tx": transaction, "ok": true, "rev": self.revision})
            .to_string()
            + "\n"
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn idle_clock_is_transient() {
        use crate::navigation::{Navigation, GUIDANCE};
        let empty=Navigation::default();
        let guidance=Navigation{flags:GUIDANCE,..empty};
        for v in [View::Map,View::Bike,View::Turn] {
            assert_eq!(v.for_display(None),View::Clock);
            assert_eq!(v.for_display(Some(empty)),View::Clock);
            assert_eq!(v.for_display(Some(guidance)),v);
        }
        for view in [View::Clock,View::Weather,View::Music] {
            assert_eq!(view.for_display(Some(guidance)),View::Map);
        }
        let jitter=Navigation{flags:crate::navigation::SPEED,speed_tenths:18,..empty};
        assert_eq!(View::Map.for_display(Some(jitter)),View::Clock);
        assert_eq!(View::Weather.for_display(None),View::Weather);
    }

    fn change(settings: &mut Settings, tx: u64, rev: u64, value: Value, saved: bool) -> Value {
        for line in [
            json!({"t": "cfg_set_begin", "tx": tx, "rev": rev, "count": 1}),
            json!({"t": "cfg_set", "tx": tx, "id": "view", "value": value}),
        ] {
            assert!(settings.handle(&line, |_| panic!()).is_none());
        }
        let commit = json!({"t": "cfg_set_commit", "tx": tx});
        serde_json::from_str(&settings.handle(&commit, |_| saved).unwrap()).unwrap()
    }

    #[test]
    fn describes_itself_within_the_line_limit() {
        for (index, (view, id, _)) in VIEWS.into_iter().enumerate() {
            assert_eq!((view as usize, View::from_stored(index as u8)), (index, view));
            let lines = Settings::new(view).schema();
            assert!(lines.iter().all(|line| line.len() <= 512 && line.ends_with('\n')));
            let item: Value = serde_json::from_str(&lines[1]).unwrap();
            assert_eq!((&item["value"], item["options"].as_array().unwrap().len()), (&json!(id), 6));
        }
        assert_eq!(View::from_stored(200), View::Map);
    }

    #[test]
    fn demo_keeps_driving_view_and_excludes_clock_music_weather() {
        for view in [View::Map, View::Bike, View::Turn] { assert_eq!(view.during_demo(),view); }
        for view in [View::Clock,View::Music,View::Weather] {assert_eq!(view.during_demo(),View::Map);}
        assert_eq!(View::from_wire(255),None);
    }

    #[test]
    fn skips_hidden_views() {
        for i in 0..6 {
            assert_eq!(View::launcher(60+(i%2)*120,40+(i/2)*80),View::from_wire(i as u8));
        }
        assert_eq!(View::launcher(120,0),None);
        assert_eq!(View::Bike.visible_swipe(Swipe::Left,false,false),View::Map);
        assert_eq!(View::Clock.visible_swipe(Swipe::Right,true,false),View::Music);
        assert_eq!(View::Music.visible_swipe(Swipe::Left,true,false),View::Clock);
        assert_eq!(View::Bike.visible_swipe(Swipe::Left,false,true),View::Map);
        assert_eq!(View::Map.visible_swipe(Swipe::Right,false,true),View::Bike);
    }

    #[test]
    fn swipes_through_every_view() {
        let left = |view: View| view.swiped(Swipe::Left);
        assert_eq!([left(View::Map), left(View::Turn), left(View::Music)], [View::Turn, View::Bike, View::Map]);
        for (view, ..) in VIEWS {
            assert_eq!(left(view).swiped(Swipe::Right), view);
        }
        let mut settings = Settings::new(View::Map);
        settings.choose(View::Bike);
        assert!(settings.schema()[1].contains("\"rev\":2"));
        assert_eq!(change(&mut settings, 1, 1, json!("map"), true)["error"], "stale revision");
        assert_eq!(settings.view, View::Bike);
    }

    #[test]
    fn applies_a_saved_choice_once() {
        let mut settings = Settings::new(View::Map);
        let answer = change(&mut settings, 12, 1, json!("turn"), true);
        assert_eq!(answer, json!({"v": 1, "t": "cfg_ack", "tx": 12, "ok": true, "rev": 2}));
        assert_eq!(settings.view, View::Turn);
        let again = settings.handle(&json!({"t": "cfg_set_commit", "tx": 12}), |_| panic!());
        assert!(again.unwrap().contains("\"rev\":2"));
        // Waze Mod counts from the start again after a reconnect.
        assert_eq!(change(&mut settings, 12, 2, json!("bike"), true)["rev"], 3);
        assert_eq!(settings.view, View::Bike);
    }

    #[test]
    fn keeps_the_old_view_when_a_change_is_wrong() {
        let mut settings = Settings::new(View::Turn);
        for (rev, value, saved, error) in [
            (7, json!("map"), true, "stale revision"),
            (1, json!("radar"), true, "invalid value"),
            (1, json!(3), true, "invalid value"),
            (1, json!("map"), false, "could not save"),
        ] {
            let answer = change(&mut settings, 1, rev, value, saved);
            assert_eq!((&answer["ok"], &answer["error"]), (&json!(false), &json!(error)));
        }
        let lone = settings.handle(&json!({"t": "cfg_set_commit", "tx": 9}), |_| panic!());
        assert!(lone.unwrap().contains("no such transaction"));
        assert_eq!(settings.view, View::Turn);
    }
}
