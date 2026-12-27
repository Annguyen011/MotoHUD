//! Lightweight 2.5D raycaster mini-game ("DOOM 3D") for the 172x320 LCD147 touchscreen.
//! 100% original MIT code, zero external WAD assets. Automatically yields to navigation/OTA.
use crate::screen::color;
use crate::text::{self, Face};
use embedded_graphics::pixelcolor::Rgb565;

const MAP_W: usize = 12;
const MAP_H: usize = 12;
// 0 = open, 1 = brick wall, 2 = tech wall, 3 = pillar
const MAP: [[u8; MAP_W]; MAP_H] = [
    [1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1],
    [1, 0, 0, 0, 0, 0, 2, 0, 0, 0, 0, 1],
    [1, 0, 3, 0, 0, 0, 2, 0, 0, 3, 0, 1],
    [1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1],
    [1, 0, 0, 2, 2, 0, 0, 0, 2, 0, 0, 1],
    [1, 0, 0, 2, 0, 0, 0, 0, 2, 0, 0, 1],
    [1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1],
    [1, 0, 3, 0, 0, 3, 0, 0, 0, 3, 0, 1],
    [1, 0, 0, 0, 0, 0, 0, 2, 2, 0, 0, 1],
    [1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 1],
    [1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1],
    [1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1],
];

const MAX_ENEMIES: usize = 5;

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Enemy {
    pub x: f32,
    pub y: f32,
    pub hp: i16,
    pub hurt_until: u64,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct EnemySnap {
    pub x_q: i16,
    pub y_q: i16,
    pub hp: i16,
    pub hurt: bool,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct Snapshot {
    pub px_q: i16,
    pub py_q: i16,
    pub angle_q: i16,
    pub hp: i16,
    pub score: u32,
    pub wave: u16,
    pub fire_flash: bool,
    pub hurt_flash: bool,
    pub enemies: [EnemySnap; MAX_ENEMIES],
    pub anim: u8,
}

#[derive(Clone, Debug)]
pub struct Game {
    px: f32,
    py: f32,
    angle: f32,
    hp: i16,
    score: u32,
    wave: u16,
    fire_until: u64,
    hurt_until: u64,
    last_tick: u64,
    enemies: [Enemy; MAX_ENEMIES],
}

impl Default for Game {
    fn default() -> Self {
        Self::new(0)
    }
}

impl Game {
    pub fn new(now: u64) -> Self {
        let mut g = Self {
            px: 1.5,
            py: 1.5,
            angle: 0.15,
            hp: 100,
            score: 0,
            wave: 1,
            fire_until: 0,
            hurt_until: 0,
            last_tick: now,
            enemies: [Enemy { x: 0.0, y: 0.0, hp: 0, hurt_until: 0 }; MAX_ENEMIES],
        };
        g.spawn_wave();
        g
    }

    fn spawn_wave(&mut self) {
        let spots = [(5.5, 2.5), (9.5, 3.5), (6.5, 6.5), (9.5, 9.5), (2.5, 9.5)];
        let count = (2 + usize::from(self.wave)).min(MAX_ENEMIES);
        let hp = 20 + (self.wave as i16 - 1) * 10;
        for (i, slot) in self.enemies.iter_mut().enumerate() {
            if i < count {
                let (x, y) = spots[i];
                *slot = Enemy { x, y, hp, hurt_until: 0 };
            } else {
                slot.hp = 0;
            }
        }
    }

    fn blocked(x: f32, y: f32) -> bool {
        let r = 0.22;
        for (ox, oy) in [(-r, -r), (r, -r), (-r, r), (r, r)] {
            let mx = (x + ox) as isize;
            let my = (y + oy) as isize;
            if mx < 0 || my < 0 || mx >= MAP_W as isize || my >= MAP_H as isize {
                return true;
            }
            if MAP[my as usize][mx as usize] != 0 {
                return true;
            }
        }
        false
    }

    pub fn step(&mut self, forward: f32) {
        if self.hp <= 0 { return; }
        let nx = self.px + self.angle.cos() * forward;
        let ny = self.py + self.angle.sin() * forward;
        if !Self::blocked(nx, self.py) { self.px = nx; }
        if !Self::blocked(self.px, ny) { self.py = ny; }
    }

    pub fn turn(&mut self, delta: f32) {
        if self.hp <= 0 { return; }
        self.angle = (self.angle + delta).rem_euclid(std::f32::consts::TAU);
    }

    pub fn fire(&mut self, now: u64) {
        if self.hp <= 0 {
            *self = Self::new(now);
            return;
        }
        self.fire_until = now + 160;
        let (dx, dy) = (self.angle.cos(), self.angle.sin());
        let mut best: Option<(usize, f32)> = None;
        for (i, e) in self.enemies.iter().enumerate() {
            if e.hp <= 0 { continue; }
            let vx = e.x - self.px;
            let vy = e.y - self.py;
            let dist = (vx * vx + vy * vy).sqrt();
            if dist < 0.2 || dist > 9.5 { continue; }
            let dot = (vx * dx + vy * dy) / dist;
            if dot > 0.94 && !Self::wall_between(self.px, self.py, e.x, e.y) {
                if best.is_none_or(|(_, d)| dist < d) {
                    best = Some((i, dist));
                }
            }
        }
        if let Some((idx, _)) = best {
            let e = &mut self.enemies[idx];
            e.hp -= 15;
            e.hurt_until = now + 180;
            if e.hp <= 0 {
                self.score += 100 * u32::from(self.wave);
            }
        }
        if self.enemies.iter().all(|e| e.hp <= 0) {
            self.wave = self.wave.saturating_add(1);
            self.hp = (self.hp + 25).min(100);
            self.spawn_wave();
        }
    }

    fn wall_between(x0: f32, y0: f32, x1: f32, y1: f32) -> bool {
        let steps = 20;
        for s in 1..steps {
            let t = s as f32 / steps as f32;
            let x = x0 + (x1 - x0) * t;
            let y = y0 + (y1 - y0) * t;
            let (mx, my) = (x as usize, y as usize);
            if mx < MAP_W && my < MAP_H && MAP[my][mx] != 0 {
                return true;
            }
        }
        false
    }

    pub fn tap(&mut self, x: i32, y: i32, now: u64) {
        if self.hp <= 0 {
            *self = Self::new(now);
            return;
        }
        // Logical AXS5106L coords: x in 0..240 (left->right), y in 0..240 (bottom->top).
        if x < 72 {
            self.turn(-0.42);
        } else if x > 168 {
            self.turn(0.42);
        } else if y > 175 {
            self.step(0.55);
        } else if y < 65 {
            self.step(-0.45);
        } else {
            self.fire(now);
        }
    }

    pub fn tick(&mut self, now: u64) {
        let dt_ms = now.saturating_sub(self.last_tick).min(120);
        if dt_ms < 20 { return; }
        self.last_tick = now;
        if self.hp <= 0 { return; }
        let dt = dt_ms as f32 / 1000.0;
        let speed = 0.55 + (self.wave.min(5) as f32) * 0.08;
        for e in &mut self.enemies {
            if e.hp <= 0 { continue; }
            let vx = self.px - e.x;
            let vy = self.py - e.y;
            let dist = (vx * vx + vy * vy).sqrt();
            if dist > 0.85 && dist < 8.5 {
                let nx = e.x + (vx / dist) * speed * dt;
                let ny = e.y + (vy / dist) * speed * dt;
                if !Self::blocked(nx, e.y) { e.x = nx; }
                if !Self::blocked(e.x, ny) { e.y = ny; }
            } else if dist <= 0.95 && now > self.hurt_until + 650 {
                self.hp = (self.hp - 8).max(0);
                self.hurt_until = now + 220;
            }
        }
    }

    pub fn snapshot(&self, now: u64) -> Snapshot {
        let mut enemies = [EnemySnap { x_q: 0, y_q: 0, hp: 0, hurt: false }; MAX_ENEMIES];
        for (dst, src) in enemies.iter_mut().zip(self.enemies.iter()) {
            *dst = EnemySnap {
                x_q: (src.x * 256.0) as i16,
                y_q: (src.y * 256.0) as i16,
                hp: src.hp,
                hurt: now < src.hurt_until,
            };
        }
        Snapshot {
            px_q: (self.px * 256.0) as i16,
            py_q: (self.py * 256.0) as i16,
            angle_q: (self.angle * 1024.0) as i16,
            hp: self.hp,
            score: self.score,
            wave: self.wave,
            fire_flash: now < self.fire_until,
            hurt_flash: now < self.hurt_until,
            enemies,
            anim: ((now / 180) & 3) as u8,
        }
    }
}

fn shade(r: u8, g: u8, b: u8, dist: f32, side: bool) -> Rgb565 {
    let mut k = (1.0 - dist / 10.5).clamp(0.18, 1.0);
    if side { k *= 0.72; }
    let r = ((r as f32) * k) as u16;
    let g = ((g as f32) * k) as u16;
    let b = ((b as f32) * k) as u16;
    color(((r >> 3) << 11) | ((g >> 2) << 5) | (b >> 3))
}

/// Renders the 3D DOOM viewport + HUD + touch guide natively into the 172x320 framebuffer.
pub fn render(pixels: &mut [Rgb565], width: usize, height: usize, s: &Snapshot) {
    let black = color(0x0000);
    let white = color(0xffff);
    let red = color(0xf986);
    let green = color(0x370c);
    let amber = color(0xfdc6);
    let muted = color(0xa5f9);
    let panel = color(0x18e5);

    pixels.fill(black);
    let top_hud = 22usize;
    let view_h = 220usize.min(height.saturating_sub(top_hud + 60));
    let view_end = top_hud + view_h;
    let half_h = view_h / 2;

    // Ceiling & floor gradients
    for y in 0..view_h {
        let ink = if y < half_h {
            let t = 1.0 - (y as f32 / half_h as f32);
            shade(36, 42, 58, (1.0 - t) * 7.0, false)
        } else {
            let t = (y - half_h) as f32 / half_h as f32;
            shade(76, 54, 42, (1.0 - t) * 7.5, false)
        };
        let row = (top_hud + y) * width;
        pixels[row..row + width].fill(ink);
    }

    let px = f32::from(s.px_q) / 256.0;
    let py = f32::from(s.py_q) / 256.0;
    let angle = f32::from(s.angle_q) / 1024.0;
    let fov = 1.05f32;
    let mut zbuf = [20.0f32; 172];
    let cols = width.min(172);

    // Column raycasting (DDA)
    for col in 0..cols {
        let ray_angle = angle - fov * 0.5 + fov * (col as f32 / cols as f32);
        let dir_x = ray_angle.cos();
        let dir_y = ray_angle.sin();
        let mut map_x = px as isize;
        let mut map_y = py as isize;
        let delta_x = if dir_x.abs() < 1e-5 { 1e5 } else { (1.0 / dir_x).abs() };
        let delta_y = if dir_y.abs() < 1e-5 { 1e5 } else { (1.0 / dir_y).abs() };
        let (step_x, mut side_x) = if dir_x < 0.0 {
            (-1isize, (px - map_x as f32) * delta_x)
        } else {
            (1isize, (map_x as f32 + 1.0 - px) * delta_x)
        };
        let (step_y, mut side_y) = if dir_y < 0.0 {
            (-1isize, (py - map_y as f32) * delta_y)
        } else {
            (1isize, (map_y as f32 + 1.0 - py) * delta_y)
        };
        let mut hit = 0u8;
        let mut side = false;
        for _ in 0..24 {
            if side_x < side_y {
                side_x += delta_x;
                map_x += step_x;
                side = false;
            } else {
                side_y += delta_y;
                map_y += step_y;
                side = true;
            }
            if map_x < 0 || map_y < 0 || map_x >= MAP_W as isize || map_y >= MAP_H as isize {
                hit = 1;
                break;
            }
            hit = MAP[map_y as usize][map_x as usize];
            if hit != 0 { break; }
        }
        let raw_dist = if side { side_y - delta_y } else { side_x - delta_x }.max(0.12);
        let perp = (raw_dist * (ray_angle - angle).cos()).max(0.12);
        zbuf[col] = perp;
        let line_h = ((view_h as f32) / perp) as i32;
        let y0 = (half_h as i32 - line_h / 2).max(0) as usize;
        let y1 = (half_h as i32 + line_h / 2).min(view_h as i32 - 1) as usize;
        let wall_x = if side { px + raw_dist * dir_x } else { py + raw_dist * dir_y }.fract();
        let stripe = ((wall_x * 8.0) as u8 & 1) == 0;
        let (r, g, b) = match hit {
            2 => if stripe { (70, 130, 165) } else { (56, 108, 140) },
            3 => if stripe { (185, 135, 65) } else { (150, 105, 50) },
            _ => if stripe { (165, 66, 54) } else { (138, 52, 44) },
        };
        let ink = shade(r, g, b, perp, side);
        let trim = shade(r / 2, g / 2, b / 2, perp, side);
        for y in y0..=y1 {
            let seam = y == y0 || y == y1;
            pixels[(top_hud + y) * width + col] = if seam { trim } else { ink };
        }
    }

    // Z-buffered enemies (sorted far-to-near)
    let mut order: [(usize, f32); MAX_ENEMIES] = [(0, -1.0); MAX_ENEMIES];
    let mut alive = 0usize;
    for (i, e) in s.enemies.iter().enumerate() {
        if e.hp <= 0 { continue; }
        let dx = f32::from(e.x_q) / 256.0 - px;
        let dy = f32::from(e.y_q) / 256.0 - py;
        order[alive] = (i, dx * dx + dy * dy);
        alive += 1;
    }
    order[..alive].sort_by(|a, b| b.1.total_cmp(&a.1));
    let bob = if s.anim & 1 == 0 { 0i32 } else { 2 };
    for &(idx, dist_sq) in &order[..alive] {
        let e = s.enemies[idx];
        let ex = f32::from(e.x_q) / 256.0;
        let ey = f32::from(e.y_q) / 256.0;
        let dist = dist_sq.sqrt().max(0.25);
        let mut rel = (ey - py).atan2(ex - px) - angle;
        while rel > std::f32::consts::PI { rel -= std::f32::consts::TAU; }
        while rel < -std::f32::consts::PI { rel += std::f32::consts::TAU; }
        if rel.abs() > fov * 0.65 { continue; }
        let sx = ((0.5 + rel / fov) * cols as f32) as i32;
        let sh = ((view_h as f32 * 0.72) / dist).clamp(10.0, view_h as f32) as i32;
        let sw = (sh * 2 / 3).max(8);
        let x0 = (sx - sw / 2).max(0) as usize;
        let x1 = (sx + sw / 2).min(cols as i32 - 1) as usize;
        let y0 = (half_h as i32 - sh / 3 + bob).max(0) as usize;
        let y1 = (half_h as i32 + sh * 2 / 3 + bob).min(view_h as i32 - 1) as usize;
        let body = if e.hurt { white } else { shade(220, 56, 48, dist, false) };
        let eye = color(0xffe0);
        for x in x0..=x1 {
            if dist >= zbuf[x] { continue; }
            let u = (x as i32 - (sx - sw / 2)) * 8 / sw.max(1);
            for y in y0..=y1 {
                let v = (y as i32 - y0 as i32) * 8 / (y1 - y0).max(1) as i32;
                let is_eye = v == 2 && (u == 2 || u == 5);
                let is_gap = (v == 0 && (u == 0 || u == 7)) || (v == 7 && (u == 3 || u == 4));
                if !is_gap {
                    pixels[(top_hud + y) * width + x] = if is_eye { eye } else { body };
                }
            }
        }
    }

    // Crosshair
    let cx = cols / 2;
    let cy = top_hud + half_h;
    for d in -5isize..=5 {
        if d.abs() >= 2 {
            pixels[cy * width + (cx as isize + d) as usize] = green;
            pixels[(cy as isize + d) as usize * width + cx] = green;
        }
    }

    // First-person blaster + muzzle flash
    let recoil = if s.fire_flash { 7 } else { 0 };
    if s.fire_flash {
        for dy in 0..18usize {
            let span = (18 - dy) / 2;
            let row = (view_end - 44 + dy) * width;
            for x in cx.saturating_sub(span)..=(cx + span).min(cols - 1) {
                pixels[row + x] = if dy < 8 { white } else { amber };
            }
        }
    }
    let gun_top = (view_end - 32 + recoil).min(view_end - 4);
    for y in gun_top..view_end {
        let hw = 8 + (y - gun_top) / 3;
        let row = y * width;
        for x in cx.saturating_sub(hw)..=(cx + hw).min(cols - 1) {
            let rim = x == cx.saturating_sub(hw) || x == cx + hw;
            pixels[row + x] = if rim { muted } else { color(0x4228) };
        }
    }

    // Red hurt border flash
    if s.hurt_flash {
        for x in 0..cols {
            pixels[top_hud * width + x] = red;
            pixels[(view_end - 1) * width + x] = red;
        }
    }

    // Top HUD bar
    let hp_ink = if s.hp <= 30 { red } else { green };
    let status = format!("HP {} · {} · W{}", s.hp, s.score, s.wave);
    let left = (width as i32 - text::width(Face::Small, &status)) / 2;
    text::draw_into(pixels, width, Face::Small, &status, left.max(2), 11, hp_ink);

    // Bottom touch controls bar (y = view_end..height)
    for y in (view_end + 4)..height.saturating_sub(4) {
        let row = y * width;
        pixels[row + 4..row + cols - 4].fill(panel);
    }
    if s.hp <= 0 {
        let over = "GAME OVER";
        let l1 = (width as i32 - text::width(Face::Medium, over)) / 2;
        text::draw_into(pixels, width, Face::Medium, over, l1.max(2), view_end as i32 + 24, red);
        let retry = "Chạm để chơi lại";
        let l2 = (width as i32 - text::width(Face::Small, retry)) / 2;
        text::draw_into(pixels, width, Face::Small, retry, l2.max(2), view_end as i32 + 52, amber);
    } else {
        let row1 = "◀ Xoay · BẮN · Xoay ▶";
        let l1 = (width as i32 - text::width(Face::Small, row1)) / 2;
        text::draw_into(pixels, width, Face::Small, row1, l1.max(2), view_end as i32 + 22, white);
        let row2 = "Trên: Tiến · Vuốt xuống: Thoát";
        let l2 = (width as i32 - text::width(Face::Small, row2)) / 2;
        text::draw_into(pixels, width, Face::Small, row2, l2.max(2), view_end as i32 + 48, muted);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn doom_renders_moves_and_shoots() {
        let mut g = Game::new(0);
        let start = (g.px, g.py);
        g.step(0.4);
        assert_ne!((g.px, g.py), start);
        g.turn(0.5);
        g.fire(100);
        let snap = g.snapshot(120);
        assert!(snap.fire_flash);
        let mut pixels = vec![color(0); 172 * 320];
        render(&mut pixels, 172, 320, &snap);
        assert!(pixels.iter().any(|&p| p != color(0)));
    }
}
