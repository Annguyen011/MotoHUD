//! LCD147 adapter. Keep the upstream 240x240 face geometry undistorted and
//! provide physically larger, glanceable navigation/status strips.
use crate::{navigation::{DEMO, GUIDANCE, SPEED, LIMIT}, screen::{blend, color, DisplayState, Framebuffer, Update, SIZE}};
use embedded_graphics::{
    geometry::{OriginDimensions, Point, Size}, mono_font::{ascii::{FONT_10X20, FONT_6X10, FONT_8X13_BOLD}, MonoTextStyle},
    pixelcolor::Rgb565, prelude::*, text::{Alignment, Baseline, Text, TextStyleBuilder},
};
use std::convert::Infallible;

pub const WIDTH: u16 = 172;
pub const HEIGHT: u16 = 320;
pub const TOP: u16 = 74;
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
    pub fn compose(&mut self, logical:&Framebuffer, state:&DisplayState){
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
            let dist=if nav.meters>=1000 { format!("{:.1} km",nav.meters as f32/1000.0) } else { format!("{} m",nav.meters) };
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
        let mut out=Portrait::default();out.compose(&src,&DisplayState::default());
        assert_eq!(out.pixels.len(),172*320);
        assert_eq!(out.pixels[74*172],Rgb565::RED);
        assert_eq!(out.pixels[(74+171)*172+171],Rgb565::BLUE);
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
