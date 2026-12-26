//! Native 172x320 map dashboard; keep non-map upstream faces undistorted.
use crate::{
    map::MapTexture,
    navigation::{DEMO, GUIDANCE, SPEED, LIMIT, WARNING, Maneuver},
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
const MAP_TOP: usize = 68;
const MAP_END: usize = 260;
const CARD: Rgb565 = color(0x1126);
const CYAN: Rgb565 = color(0x36df);
const AMBER: Rgb565 = color(0xfda6);
const RED: Rgb565 = color(0xf9a6);
const BG: Rgb565 = color(0x0883);
const WHITE: Rgb565 = color(0xffff);
const MUTED: Rgb565 = color(0xa5f9);
const ACTIVE: Rgb565 = color(0x7f97);
pub struct Portrait { pub pixels: Vec<Rgb565> }
impl Default for Portrait {
    fn default() -> Self { Self { pixels: vec![BG; usize::from(WIDTH) * usize::from(HEIGHT)] } }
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
    pub fn compose(&mut self, logical:&Framebuffer, state:&DisplayState, map:Option<&MapTexture>, has_scene:bool){
        self.pixels.fill(BG);
        if matches!(state.view,View::Map|View::Bike) && state.update == Update::Idle && state.passkey.is_none() && !state.lighting {
            self.native_map(state, map, (state.view==View::Bike && has_scene).then_some(logical));
            return;
        }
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
        if state.update != Update::Idle || state.passkey.is_some() || state.lighting {
            self.label("MOTOHUD",28,&FONT_10X20,WHITE);
            self.label("LCD147",288,&FONT_8X13_BOLD,MUTED);
            return;
        }
        let nav=state.navigation.unwrap_or_default();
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

    fn native_map(&mut self, state:&DisplayState, map:Option<&MapTexture>, scene:Option<&Framebuffer>) {
        let nav=state.navigation.unwrap_or_default();
        let demo=nav.has(DEMO);
        let guided=nav.has(GUIDANCE);
        let matching=map.filter(|map| nav.pose.is_some_and(|pose| pose.id == map.id()));
        let width=WIDTH as usize;
        let map_end=if scene.is_some(){MAP_END-76}else{MAP_END};
        draw_portrait_map(&mut self.pixels[MAP_TOP*width..map_end*width],
            width,nav,f32::from(state.travelled_dm)/10.0,matching);
        if let Some(scene)=scene {
            // Sample the bottom of the raw 3D scene (where the vehicle is).
            // Preserve the source aspect ratio and use the existing LCD buffer.
            let n=SIZE as usize;
            for y in map_end..MAP_END {
                let sy=(n-1)*256-(MAP_END-1-y)*n*256/width;
                let y0=sy/256; let y1=(y0+1).min(n-1);
                for x in 0..width {
                    let sx=x*(n-1)*256/(width-1);
                    let x0=sx/256; let x1=(x0+1).min(n-1);
                    let a=blend(scene.pixels[y0*n+x1],scene.pixels[y0*n+x0],(sx%256) as u32);
                    let b=blend(scene.pixels[y1*n+x1],scene.pixels[y1*n+x0],(sx%256) as u32);
                    self.pixels[y*width+x]=blend(b,a,(sy%256) as u32);
                }
            }
        }

        // Top instruction panel: no duplicate small round-watch widgets.
        self.band(0, MAP_TOP, CARD);
        let status=if demo {"DEMO · KHÔNG GPS"} else if state.connected {"MOTOHUD · BLE"} else {"MOTOHUD · CHỜ KẾT NỐI"};
        self.centered(Face::Small,status,86,10,160,if demo {AMBER} else {ACTIVE});
        if guided && nav.maneuver != Maneuver::Arrived {
            self.turn_icon(nav.maneuver,28.0,39.0);
            let distance=if nav.meters>=1000 {format!("{:.1} km",nav.meters as f32/1000.0).replace(".",",")} else {format!("{} m",nav.meters)};
            self.centered(if text::width(Face::Large,&distance)>119 {Face::Medium}else{Face::Large},&distance,109,36,119,WHITE);
            let street=state.waze.as_deref().map(|w|w.next_street.as_str()).filter(|v|!v.is_empty());
            let turn=match nav.maneuver {
                Maneuver::Straight=>"Đi thẳng", Maneuver::Left=>"Rẽ trái", Maneuver::Right=>"Rẽ phải",
                Maneuver::Roundabout=>"Vòng xuyến", Maneuver::UTurnLeft|Maneuver::UTurnRight=>"Quay đầu",
                Maneuver::Arrived=>"Đến đích",
            };
            self.centered(Face::Small,street.unwrap_or(turn),86,59,160,CYAN);
        } else {
            self.centered(Face::Medium,if guided {"Đã đến nơi"} else if state.view==View::Bike {"Xe 3D"} else {"Bản đồ 3D"},86,34,160,WHITE);
            self.centered(Face::Small,if state.connected {"Theo vị trí điện thoại"} else {"Mở app MotoHUD"},86,57,160,MUTED);
        }

        // Clearly distinguish absent texture/pose from a genuine empty street.
        // Route-only demo remains visible but is not mislabeled as the real map.
        if matching.is_none() {
            let line=if !state.connected {"Kết nối HUD"} else if nav.pose.is_some() || !nav.route.is_empty() {"Đang chờ nền bản đồ"} else {"Chờ GPS / dữ liệu map"};
            if nav.pose.is_none() && nav.route.is_empty() {
                self.centered(Face::Small,"Bản đồ chưa có dữ liệu",86,((MAP_TOP+map_end)/2) as i32,160,MUTED);
            }
            self.band(map_end-20,map_end,CARD);
            self.centered(Face::Small,line,86,(map_end-10) as i32,160,MUTED);
        } else {
            self.band(map_end-16,map_end,CARD);
            let line=if demo {"Tuyến mô phỏng"} else if guided && nav.route.is_empty() {"OSM · Chưa có tuyến"} else {"OpenStreetMap"};
            self.centered(Face::Small,line,86,(map_end-8) as i32,160,MUTED);
        }

        self.band(MAP_END,HEIGHT as usize,CARD);
        let speed=views::speed_text(nav);
        let warning=views::portrait_warning(state,nav);
        self.centered(if speed.len()>2 {Face::Large}else{Face::Huge},&speed,48,279,88,if nav.has(WARNING){RED}else{WHITE});
        self.centered(Face::Small,"km/h",48,299,86,MUTED);
        if nav.has(LIMIT) && nav.speed_limit>0 {
            let mut panel=MapLayer{pixels:&mut self.pixels,width: WIDTH as i32};
            panel.disc((132.0,281.0),20.0,RED,1.0);
            panel.disc((132.0,281.0),16.0,WHITE,1.0);
            self.centered(if nav.speed_limit>99{Face::Small}else{Face::Medium},&nav.speed_limit.to_string(),132,281,33, color(0x0000));
        } else {
            self.centered(Face::Small,"GIỚI HẠN",132,277,70,MUTED);
            self.centered(Face::Medium,"--",132,296,70,WHITE);
        }
        if let Some(line)=warning {
            self.band(307,320,BG);
            self.centered(Face::Small,&line,86,313,160,AMBER);
        }
    }

    fn turn_icon(&mut self, turn:Maneuver,x:f32,y:f32) {
        let mut layer=MapLayer{pixels:&mut self.pixels,width:WIDTH as i32};
        let side=if turn.is_left(){-1.0}else{1.0};
        if turn==Maneuver::Straight {
            layer.capsule((x,y+13.0),(x,y-9.0),3.0,3.0,CYAN,1.0);
            layer.triangles(&[[(x,y-16.0),(x-9.0,y-4.0),(x+9.0,y-4.0)]],CYAN);
        } else if turn==Maneuver::Roundabout {
            layer.disc((x,y),13.0,CYAN,1.0);
            layer.disc((x,y),7.0,CARD,1.0);
            layer.triangles(&[[(x+17.0,y-2.0),(x+7.0,y-12.0),(x+4.0,y+1.0)]],CYAN);
        } else {
            let a=(x-side*8.0,y+13.0); let b=(a.0,y-7.0);
            let c=(x+side*8.0,y-7.0);
            layer.capsule(a,b,3.0,3.0,CYAN,1.0);
            layer.capsule(b,c,3.0,3.0,CYAN,1.0);
            if turn.is_uturn() {
                layer.capsule(c,(c.0,y+5.0),3.0,3.0,CYAN,1.0);
                layer.triangles(&[[(c.0,y+13.0),(c.0-8.0,y+2.0),(c.0+8.0,y+2.0)]],CYAN);
            } else {
                layer.triangles(&[[(x+side*16.0,y-7.0),(c.0-side*2.0,y-16.0),(c.0-side*2.0,y+2.0)]],CYAN);
            }
        }
    }
}
/// Parse the existing board's AXS5106L register 0x01 report. Coordinates
/// are normalized to the original 240 logical grid for its gesture engine.
pub fn axs_point(report:&[u8;14])->Option<(i32,i32)>{
    if report[1]&15==0 {return None}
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
        let mut out=Portrait::default();out.compose(&src,&DisplayState{view:View::Clock,..Default::default()},None,false);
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
            flags:GUIDANCE|SPEED|DEMO, speed_tenths:324, maneuver:Maneuver::Right, meters:90,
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

    #[test] fn portrait_map_and_bike_have_independent_viewports(){
        let (mut state,map)=demo_fixture();
        let mut src=Framebuffer::default();
        src.pixels.fill(Rgb565::RED);
        let mut out=Portrait::default();
        out.compose(&src,&state,Some(&map),false);
        assert_eq!(out.pixels.len(),172*320);
        // Real native map does not copy the sentinel square framebuffer.
        assert!(!out.pixels[MAP_TOP*172..(MAP_END-20)*172].contains(&Rgb565::RED));
        assert!(out.pixels[MAP_TOP*172..(MAP_END-20)*172].contains(&color(0x2e7f)));
        preview(&out,"lcd147-map");
        state.view=View::Bike;
        assert!(crate::scene::Frames::default().paint(state.vehicle,3,&mut src));
        out.compose(&src,&state,Some(&map),true);
        // The last scene scan line is copied without stretching either axis.
        assert_eq!(out.pixels[(MAP_END-1)*172],src.pixels[239*240]);
        preview(&out,"lcd147-bike");
    }

    #[test] fn absent_or_mismatched_map_never_fabricates_route(){
        let (mut state,map)=demo_fixture();
        let mut nav=state.navigation.unwrap();
        nav.route=Default::default();
        nav.pose=Some(crate::navigation::MapPose::new(9,(224.0,260.0),0.0));
        state.navigation=Some(nav);
        let mut out=Portrait::default();
        out.compose(&Framebuffer::default(),&state,Some(&map),false);
        assert!(!out.pixels[MAP_TOP*172..(MAP_END-20)*172].contains(&color(0x2e7f)));
        let mismatched=out.pixels.clone();
        out.compose(&Framebuffer::default(),&state,None,false);
        assert_eq!(out.pixels,mismatched);
        preview(&out,"lcd147-no-map");
    }

    #[test] fn raw_touch_bounds_and_orientation(){
        let mut r=[0u8;14];
        assert!(axs_point(&r).is_none());
        r[1]=1;r[3]=171;r[4]=1;r[5]=63;
        assert_eq!(axs_point(&r),Some((239,0)));
        r[3]=172;assert!(axs_point(&r).is_none());
        assert_eq!(touch_sample(23,45,false),[0,0x40,23,0,45]);
    }
}
