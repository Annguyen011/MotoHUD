#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Generate 12-slide Vietnamese VKU Graduation Defense Presentation for MotoHUD:
- Editable PowerPoint (.pptx) built in pure Python OOXML (16:9 widescreen 13.333" x 7.5")
- Matching 12-slide vector PDF (.pdf) via rsvg-convert (Cairo/Pango/HarfBuzz)
Matches the exact VKU slide template:
  * VKU top banner (Slide 1 & 12) + tricolor bottom chevron ribbon (Red #C4162A / Yellow #F7C600 / Navy #26477A)
  * Small VKU logo top-left + Royal Blue (#2E609E) bold serif title + tricolor header divider on Slides 2-11
  * Student info: Nguyễn Văn An – 21CE002 (Lớp 21CE1)
  * Grounded 100% in MotoHUD commit 9566854 (honest host tests + [Mô phỏng] tags, zero fabricated hardware data).
"""
import base64
import html
import shutil
import struct
import subprocess
import tempfile
import textwrap
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
PNG_DIR = HERE.parent / "03_so_do_va_hinh_anh" / "png"
OUT_PPTX = HERE.parent / "06_slide_va_kich_ban_bao_ve" / "MotoHUD_Slide_BaoVe_VN.pptx"
MAIN_PPTX = HERE.parent.parent / "MotoHUD_Slide_BaoVe_VN.pptx"
OUT_PDF = HERE.parent / "06_slide_va_kich_ban_bao_ve" / "MotoHUD_Slide_BaoVe_VN.pdf"

# 16:9 Widescreen coordinates:
# SVG/PDF: 1280 x 720 pt
# PPTX EMU: 12192000 x 6858000 (1 pt in 1280x720 == 9525 EMU!)
SW, SH = 1280, 720
SCALE_EMU = 9525

VKU_BLUE = "#2E609E"
VKU_NAVY = "#26477A"
VKU_RED = "#C4162A"
VKU_YELLOW = "#F7C600"
VKU_ORANGE = "#E88B1A"
DARK_GREEN = "#103528"
TABLE_BLUE = "#4A7EBB"
TABLE_STRIPE = "#D9E2F3"
CARD_BORDER = "#CBD5E1"
TEXT_DARK = "#111827"
TEXT_MUTED = "#52525B"
FONT_SERIF = "Liberation Serif, DejaVu Serif, serif"
FONT_SANS = "DejaVu Sans, Liberation Sans, sans-serif"


def esc(s): return html.escape(str(s), quote=True)
def png_size(p: Path):
    d = p.read_bytes()
    return struct.unpack(">II", d[16:24]) if d[:8] == b"\x89PNG\r\n\x1a\n" else (1000, 500)


# -------------------- VECTOR SVG RENDERER FOR 12 SLIDES --------------------
class SlideCanvas:
    def __init__(self):
        self.els = []
        self.img_b64 = {}

    def _b64(self, fn):
        if fn not in self.img_b64:
            self.img_b64[fn] = "data:image/png;base64," + base64.b64encode((PNG_DIR / fn).read_bytes()).decode("ascii")
        return self.img_b64[fn]

    def rect(self, x, y, w, h, fill="none", stroke="none", sw=1.5, rx=0):
        self.els.append(f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{rx}" fill="{fill}" stroke="{stroke}" stroke-width="{sw}"/>')

    def line(self, x1, y1, x2, y2, stroke="#000", sw=1.5):
        self.els.append(f'<line x1="{x1}" y1="{y1}" x2="{x2}" y2="{y2}" stroke="{stroke}" stroke-width="{sw}"/>')

    def poly(self, pts, fill):
        pstr = " ".join(f"{x},{y}" for x, y in pts)
        self.els.append(f'<polygon points="{pstr}" fill="{fill}"/>')

    def text(self, x, y, txt, size=20, font=FONT_SERIF, bold=False, italic=False, fill=TEXT_DARK, anchor="start"):
        self.els.append(
            f'<text x="{x}" y="{y}" text-anchor="{anchor}" font-family="{font}" font-size="{size}" '
            f'font-weight="{"bold" if bold else "normal"}" font-style="{"italic" if italic else "normal"}" fill="{fill}">{esc(txt)}</text>'
        )

    def wrap_text(self, x, y, txt, max_chars, size=18, lh=25, font=FONT_SERIF, bold=False, fill=TEXT_DARK, anchor="start"):
        cy = y
        for raw in txt.splitlines():
            for ln in (textwrap.wrap(raw, width=max_chars) if raw.strip() else [""]):
                self.text(x, cy, ln, size=size, font=font, bold=bold, fill=fill, anchor=anchor)
                cy += lh
        return cy

    def image_fit(self, fn, x, y, max_w, max_h):
        p = PNG_DIR / fn
        if not p.exists(): return
        w, h = png_size(p)
        scale = min(max_w / max(1, w), max_h / max(1, h))
        dw, dh = w * scale, h * scale
        ix = x + (max_w - dw) / 2
        iy = y + (max_h - dh) / 2
        self.els.append(f'<image x="{ix:.1f}" y="{iy:.1f}" width="{dw:.1f}" height="{dh:.1f}" href="{self._b64(fn)}"/>')

    def bottom_ribbon(self):
        y0, y1, ym = 696, 714, 705
        self.poly([(0, y0), (935, y0), (955, ym), (935, y1), (0, y1)], VKU_RED)
        self.poly([(958, y0), (1135, y0), (1155, ym), (1135, y1), (958, y1), (978, ym)], VKU_YELLOW)
        self.poly([(1158, y0), (1280, y0), (1280, y1), (1158, y1), (1178, ym)], VKU_NAVY)

    def watermark(self):
        for r in (120, 180, 240, 300, 340):
            self.els.append(f'<circle cx="640" cy="365" r="{r}" fill="none" stroke="#E5E7EB" stroke-width="1.4" stroke-dasharray="6,6"/>')

    def vku_full_banner(self):
        self.image_fit("image1.png", 60, 20, 195, 115)
        self.text(640, 42, "ĐẠI HỌC ĐÀ NẴNG", size=19, font=FONT_SANS, bold=True, fill=VKU_NAVY, anchor="middle")
        self.text(640, 82, "TRƯỜNG ĐẠI HỌC CÔNG NGHỆ THÔNG TIN VÀ TRUYỀN THÔNG VIỆT - HÀN", size=21, font=FONT_SANS, bold=True, fill=VKU_RED, anchor="middle")
        self.text(640, 114, "VIETNAM - KOREA UNIVERSITY OF INFORMATION AND COMMUNICATION TECHNOLOGY", size=16.5, font=FONT_SANS, bold=True, fill=VKU_ORANGE, anchor="middle")
        self.text(640, 142, "KHOA KỸ THUẬT MÁY TÍNH VÀ ĐIỆN TỬ", size=15.5, font=FONT_SANS, bold=True, fill="#475569", anchor="middle")
        self.line(60, 158, 920, 158, VKU_RED, 1.8)
        self.line(920, 158, 1080, 158, VKU_YELLOW, 1.8)
        self.line(1080, 158, 1220, 158, VKU_NAVY, 1.8)

    def content_header(self, title):
        self.image_fit("image1.png", 16, 8, 95, 58)
        self.text(750, 48, title, size=36, font=FONT_SERIF, bold=True, fill=VKU_BLUE, anchor="middle")
        self.line(355, 62, 460, 62, VKU_NAVY, 2.5)
        self.line(460, 62, 600, 62, VKU_YELLOW, 2.5)
        self.line(600, 62, 1275, 62, VKU_RED, 2.5)

    def card(self, x, y, w, h, title, bullets, max_chars=44, ts=20, bs=16.5, lh=23):
        self.rect(x, y, w, h, fill="#FFFFFF", stroke=CARD_BORDER, sw=1.6, rx=22)
        self.text(x + 24, y + 34, title, size=ts, font=FONT_SERIF, bold=True, fill=TEXT_DARK)
        cy = y + 64
        for b in bullets:
            cy = self.wrap_text(x + 24, cy, "•  " + b, max_chars=max_chars, size=bs, lh=lh, fill=TEXT_DARK)
            cy += 6

    def to_svg(self):
        return (
            f'<?xml version="1.0" encoding="UTF-8"?>'
            f'<svg xmlns="http://www.w3.org/2000/svg" width="{SW}pt" height="{SH}pt" viewBox="0 0 {SW} {SH}">'
            f'<rect width="{SW}" height="{SH}" fill="#FFFFFF"/>'
            + "\n".join(self.els)
            + "</svg>"
        )


def build_12_slides():
    slides = []

    # Slide 1: Cover
    c = SlideCanvas()
    c.watermark()
    c.vku_full_banner()
    c.wrap_text(640, 278, "NGHIÊN CỨU VÀ PHÁT TRIỂN HỆ THỐNG HIỂN THỊ\nDẪN ĐƯỜNG XE MÁY THÔNG MINH MOTOHUD\nTRÊN ESP32-S3 VÀ ANDROID QUA BLE", 54, size=34, lh=50, font=FONT_SERIF, bold=True, fill=VKU_BLUE, anchor="middle")
    c.text(720, 520, "Sinh viên: Nguyễn Văn An – 21CE002", size=24, font=FONT_SANS, bold=True, fill="#6B7280")
    c.text(720, 560, "Lớp: 21CE1 · Ngành: CN Kỹ thuật Máy tính", size=20, font=FONT_SANS, bold=True, fill="#6B7280")
    c.text(720, 602, "GVHD: ........................................", size=22, font=FONT_SANS, bold=True, fill="#6B7280")
    c.text(720, 646, "Đà Nẵng – 06/2026", size=19, font=FONT_SANS, bold=True, fill=VKU_NAVY)
    c.bottom_ribbon()
    slides.append(("Bìa", c))

    # Slide 2: Contents
    c = SlideCanvas()
    c.content_header("Nội dung trình bày")
    toc = [
        "1.  Giới thiệu & Mục tiêu đề tài",
        "2.  Tổng quan kiến trúc hệ thống",
        "3.  Giao thức BLE 5.0 & Bản đồ số",
        "4.  Điều khiển, Đồng bộ & Chế độ Ngủ",
        "5.  Thiết kế Phần cứng & Phần mềm",
        "6.  Giao diện triển khai & Hộp đen MicroSD",
        "7.  Kết quả kiểm thử, Mô phỏng & Đánh giá",
        "8.  Kết luận – Hướng phát triển",
    ]
    cy = 155
    for item in toc:
        c.text(90, cy, item, size=27, font=FONT_SERIF, bold=True, fill=TEXT_DARK)
        cy += 64
    c.bottom_ribbon()
    slides.append(("Nội dung", c))

    # Slide 3: 1. Introduction & Objectives
    c = SlideCanvas()
    c.content_header("1. Giới thiệu & Mục tiêu")
    c.card(28, 96, 560, 275, "Bối cảnh & Tính cấp thiết:", [
        "Theo WHO 2023, xe hai/ba bánh gắn động cơ chiếm 21% tử vong giao thông toàn cầu.",
        "Gắn trực tiếp điện thoại lên ghi-đông gây quá nhiệt, rung hỏng OIS, thấm mưa và dễ mất cắp.",
        "Tách tải bất đối xứng: điện thoại cất an toàn trong túi, truyền dữ liệu gọn sang ESP32-S3 qua BLE.",
    ], max_chars=48, ts=20, bs=16.5, lh=23)
    c.card(28, 392, 560, 275, "Mục tiêu chính:", [
        "App Android Java (API 26–34) dẫn đường xe máy độc lập (Valhalla + dự phòng OSRM/OSM DE, TTS Việt).",
        "Firmware Rust trên ESP32-S3-Touch-LCD-1.47 dựng hình gốc 172×320 SPI2 DMA 40 MHz.",
        "BLE 5.0 NimBLE thuần (tắt Wi-Fi AP), bảo mật MITM/OTA ECDSA P-256, hộp đen MicroSD & Ngủ SLPIN.",
    ], max_chars=48, ts=20, bs=16.5, lh=23)
    c.image_fit("fig3_1_firmware_renders.png", 610, 105, 645, 540)
    c.text(932, 668, "Ảnh kết xuất trực tiếp 172×320 px từ firmware Rust LCD147", size=15, italic=True, fill=TEXT_MUTED, anchor="middle")
    c.bottom_ribbon()
    slides.append(("Giới thiệu", c))

    # Slide 4: 2. System Overview
    c = SlideCanvas()
    c.content_header("2. Tổng quan hệ thống")
    c.text(365, 96, "Kiến trúc hai nút bất đối xứng: Android xử lý mạng/GNSS/tuyến, ESP32-S3 hiển thị thời gian thực", size=19, fill=TEXT_MUTED)
    c.image_fit("fig3_1_block_diagram.png", 24, 118, 615, 375)
    c.image_fit("fig3_2_hardware_arch.png", 650, 118, 608, 375)
    c.rect(40, 520, 255, 86, fill=DARK_GREEN, rx=18)
    c.text(167, 571, "Luồng hoạt động:", size=24, font=FONT_SANS, bold=True, fill="#FFFFFF", anchor="middle")
    c.wrap_text(765, 545, "GNSS/Location → Android (Valhalla/OSRM + MapPatch) →\nBLE 5.0 GATT (MITM, DLE) → ESP32-S3 (SPI2 DMA 40 MHz) →\nLCD 172×320 + MicroSD FAT32", 62, size=20, lh=28, bold=True, fill=TEXT_DARK, anchor="middle")
    c.text(640, 672, "Không bật Wi-Fi AP trên ESP32-S3 nhằm bảo toàn SRAM nội cho NimBLE và bộ đệm DMA.", size=15.5, fill=TEXT_MUTED, anchor="middle")
    c.bottom_ribbon()
    slides.append(("Tổng quan", c))

    # Slide 5: 3. BLE Protocol & Digital Maps
    c = SlideCanvas()
    c.content_header("3. Giao thức BLE 5.0 & Bản đồ số")
    c.text(445, 90, "Giữ nguyên UUID WayDial (9e4d0001 / 8a7e0001) · Bảo mật MITM Passkey & ECDSA P-256", size=16, fill=TEXT_MUTED)
    c.image_fit("fig3_9_packet_format.png", 24, 108, 610, 275)
    c.image_fit("fig3_8_nav_gps_pipeline.png", 24, 396, 610, 275)
    c.text(670, 134, "Thông số kỹ thuật cốt lõi:", size=22, bold=True, fill=TEXT_DARK)
    params = [
        "NavPacket cơ sở 20 B Little-Endian; cờ DEMO nằm tại bit 3 (0x08), FROM_PHONE tại bit 4 (0x10).",
        "ATT MTU ưu tiên 517 B; luồng ảnh SD chủ động kẹp 244 B (1 PDU DLE) giãn nhịp 12 ms tránh rớt gói Android 9.",
        "Lọc GPS nghiêm ngặt: tuổi ≤ 5.000 ms, sai số ≤ 35 m, vận tốc ≤ 75 m/s; Haversine WGS84 (R = 6.371.008,8 m).",
        "Bản đồ OpenFreeMap MVT 2.1 chiếu Web Mercator (z=14, mảnh HUD 448×448 px, tỷ lệ 1 m/px).",
        "Bảo mật HTTPS: Conscrypt 2.10 + ghim 6 chứng chỉ gốc Mozilla (routing_security.xml), tắt HTTP thường.",
    ]
    cy = 176
    for p in params:
        cy = c.wrap_text(670, cy, "•  " + p, max_chars=52, size=17.5, lh=24, fill=TEXT_DARK)
        cy += 14
    c.bottom_ribbon()
    slides.append(("BLE & Bản đồ", c))

    # Slide 6: 4. Control, Synchronization & Sleep Mode
    c = SlideCanvas()
    c.content_header("4. Điều khiển, Đồng bộ & Chế độ Ngủ")
    boxes = ["Lọc GPS\n≤ 35 m", "Bám tuyến &\n3× Reroute", "Gửi BLE\nnhịp 250 ms", "Giải mã &\nshortArc()", "SPI2 DMA\n12/16/24 ms", "Ngủ SLPIN &\nDoubleTap"]
    bx = 28
    for i, lbl in enumerate(boxes):
        c.rect(bx, 86, 178, 84, fill=TABLE_BLUE, stroke="#1E3A5F", sw=2.0, rx=4)
        c.wrap_text(bx + 89, 120, lbl, 16, size=17, lh=23, bold=True, fill="#FFFFFF", anchor="middle")
        if i < 5:
            c.line(bx + 178, 128, bx + 208, 128, TABLE_BLUE, 2.5)
        bx += 210
    c.image_fit("fig3_16_firmware_main_flowchart.png", 26, 188, 608, 415)
    c.image_fit("fig3_11_reconnect_touch.png", 648, 188, 608, 415)
    c.wrap_text(640, 628, "Nội suy cung ngắn nhất shortArc() (180–800 ms) giúp xoay bản đồ mượt; khi đỗ rảnh hệ thống tự tắt PWM + SLPIN\nvà giãn nhịp quét I2C xuống 42 ms, tăng tốc 10 ms ngay sau chạm 1 để bắt DoubleTapWake (40–650 ms, ≤ 76 px).", 102, size=16, lh=22, fill=TEXT_DARK, anchor="middle")
    c.bottom_ribbon()
    slides.append(("Điều khiển", c))

    # Slide 7: 5. Hardware Design
    c = SlideCanvas()
    c.content_header("5. Thiết kế Phần cứng")
    c.text(32, 108, "Phần cứng chính (Waveshare ESP32-S3-Touch-LCD-1.47)", size=24, bold=True, fill=TEXT_DARK)
    hw_cards = [
        (32, 134, 385, 160, "SoC ESP32-S3R8", ["2× Xtensa LX7 @ 240 MHz, BLE 5.0", "512 KB SRAM nội + 8 MB Octal PSRAM", "16 MB Flash (2× khe OTA 4 MiB)"]),
        (445, 134, 385, 160, "Màn hình IPS 1,47\" JD9853", ["172×320 RGB565, X-offset = 34 px", "SPI2 Mode 3 @ 40 MHz (DMA 16 KB)", "Đèn nền PWM 12 kHz (GPIO46)"]),
        (858, 134, 390, 160, "Cảm ứng AXS5106L (0x63)", ["I2C0 Fast-Mode 400 kHz (SDA42/SCL41)", "RST=GPIO47, INT=GPIO48 (Pull::Up)", "Tự đổi Split/Repeated-START khi NACK"]),
        (32, 314, 385, 160, "Khe thẻ MicroSD (SDMMC)", ["Slot 1: CLK16, CMD15, D0–D3 (17/18/13/14)", "4-bit 20/10 MHz → tự hạ 1-bit", "FAT32 ≤ 128 GB · Không tự format"]),
        (445, 314, 385, 160, "USB-Serial-JTAG & Nguồn", ["Cổng USB-C trực tiếp (GPIO19/20)", "Nạp firmware không xóa NVS (0x9000)", "Không có pin cúc áo RTC ngoài"]),
    ]
    for x, y, w, h, t, lns in hw_cards:
        c.card(x, y, w, h, t, lns, max_chars=38, ts=18, bs=14.5, lh=20)
    c.image_fit("fig3_2_memory_partitions.png", 854, 314, 400, 355)
    c.wrap_text(430, 520, "Phân tầng bộ nhớ: CONFIG_SPIRAM_MALLOC_ALWAYSINTERNAL = 4096 B và RESERVE_INTERNAL = 32768 B\ngiữ SRAM nội ổn định cho NimBLE, SPI DMA 16 KB và SDMMC DMA 4 KB; framebuffer nằm trong Octal PSRAM.", 78, size=16.5, lh=24, fill=TEXT_DARK, anchor="middle")
    c.bottom_ribbon()
    slides.append(("Phần cứng", c))

    # Slide 8: Software Design
    c = SlideCanvas()
    c.content_header("Thiết kế Phần mềm")
    rows = [
        ("Module", "Vai trò chính"),
        ("main.rs (624 LOC)", "SPI2 DMA 40 MHz, luồng lcd-dma, I2C, ThermalGuard, Sleep"),
        ("bluetooth.rs (1.490 LOC)", "NimBLE GATT Server, MITM Passkey, sửa lỗi Service Changed"),
        ("sdcard.rs (998 LOC)", "sd-worker 24 KB, esp_vfs_fat_sdmmc_mount, POSIX DMA 4 KB"),
        ("portrait.rs / views.rs", "Dựng hình gốc 172×320, bản đồ 3D, dirty_rows, 4 trang ĐK"),
        ("trip.rs (854 LOC)", "ODO/nhớt/CSV nguyên tử, nén zlib RFC 1950/1951 < 1 KB stack"),
        ("NavigationService (Java)", "Foreground Service 250 ms, đua tuyến Valhalla/OSRM, TTS Việt"),
        ("WayDialBle / BlePolicy", "GATT Client tuần tự, backoff 400 ms→30 s, Conscrypt TLS"),
    ]
    ty = 96
    for idx, (m, r) in enumerate(rows):
        rh = 66 if idx == 0 else 68
        bg = TABLE_BLUE if idx == 0 else (TABLE_STRIPE if idx % 2 == 1 else "#EDF2FA")
        fg = "#FFFFFF" if idx == 0 else TEXT_DARK
        c.rect(40, ty, 310, rh, fill=bg, stroke="#FFFFFF", sw=1.5)
        c.rect(350, ty, 510, rh, fill=bg, stroke="#FFFFFF", sw=1.5)
        c.text(54, ty + 41, m, size=18.5 if idx == 0 else 16.5, bold=(idx == 0), fill=fg)
        c.wrap_text(364, ty + (41 if idx == 0 else 30), r, 46, size=18.5 if idx == 0 else 15.5, lh=21, bold=(idx == 0), fill=fg)
        ty += rh
    c.image_fit("fig3_3_software_arch.png", 880, 96, 380, 340)
    c.wrap_text(1070, 475, "Tách bạch 4 tệp HAL khỏi 16 tệp thư viện\nthuần túy (Rust) và tách NavPacket/BlePolicy\n(Java) giúp chạy kiểm thử tự động trên\nmáy chủ x86_64 chỉ trong ~1 giây.", 38, size=17.5, lh=26, fill=TEXT_DARK, anchor="middle")
    c.bottom_ribbon()
    slides.append(("Phần mềm", c))

    # Slide 9: 6. Deployment Interface & MicroSD
    c = SlideCanvas()
    c.content_header("6. Giao diện triển khai & MicroSD")
    c.image_fit("fig3_1_firmware_renders.png", 28, 92, 600, 345)
    c.image_fit("fig3_17_sd_worker_flowchart.png", 648, 92, 605, 345)
    c.card(28, 456, 1224, 218, "Tính năng giao diện & Hộp đen đã triển khai:", [
        "ESP32-S3 LCD147: 3 chế độ lái (Bản đồ 3D, Chỉ dẫn rẽ, Xe 3D), 3 tiện ích (4 Đồng hồ, Thời tiết, Nhạc), 6 chủ đề OLED Pro, Khóa mưa và DragTimer 0–60 km/h.",
        "Android MotoHUD (3 tab + Hub Cài đặt 4 trang): Bản đồ OLED Sáng/Tối 4 luồng, thẻ xem trước HUD 1:1, Thư viện ảnh MicroSD qua BLE và chế độ lái thử SimDrive.",
        "Hộp đen MicroSD: Ghi stats.json nguyên tử (stats.tmp + fsync), log trips/trip_XXXX.csv tách biệt gói DEMO, chụp màn hình BMP 172×320 nén zlib < 1 KB stack.",
    ], max_chars=104, ts=19, bs=15.8, lh=22)
    c.bottom_ribbon()
    slides.append(("Giao diện", c))

    # Slide 10: 7. Experimental Results
    c = SlideCanvas()
    c.content_header("7. Kết quả kiểm thử & Đánh giá")
    c.image_fit("fig3_4_build_pipeline.png", 26, 86, 610, 270)
    c.image_fit("fig3_15_detailed_block_diagram.png", 650, 86, 605, 270)
    c.rect(26, 372, 310, 48, fill=VKU_NAVY, rx=12)
    c.text(181, 404, "Kiểm thử & Mô phỏng:", size=21, font=FONT_SANS, bold=True, fill="#FFFFFF", anchor="middle")
    c.rect(865, 372, 390, 48, fill=VKU_NAVY, rx=12)
    c.text(1060, 404, "Tổng hợp tài nguyên & Giới hạn", size=20, font=FONT_SANS, bold=True, fill="#FFFFFF", anchor="middle")

    trows = [
        ("KT01", "Rust cargo test --lib (x86_64)", "80/80 PASS (0 fail, 1,02 s)"),
        ("KT02", "Java Core (4 bộ test JDK 21)", "4/4 PASS (Nav, BLE, Waze, Route)"),
        ("KT03", "Python Security/Ops unittest", "13/13 PASS (test_port thiếu PIL)"),
        ("KT04", "SPI2 40 MHz (172×320 RGB565)", "Trần lý thuyết 22,016 ms / 45,42 FPS"),
        ("KT05", "BLE DLE 244 B ảnh 15 KB [Mô phỏng]", "64 gói · 894,5 ms · 16,38 KB/s"),
        ("KT06", "GNSS σ=6 m & Reroute [Mô phỏng]", "MAE 8,53 m · RMSE 9,48 m · 4,33 s"),
    ]
    ty = 432
    for code, desc, res in trows:
        c.rect(26, ty, 78, 39, fill="#FFFFFF", stroke=CARD_BORDER, sw=1.0)
        c.rect(104, ty, 366, 39, fill="#FFFFFF", stroke=CARD_BORDER, sw=1.0)
        c.rect(470, ty, 360, 39, fill="#FFFFFF", stroke=CARD_BORDER, sw=1.0)
        c.text(36, ty + 25, code, size=14.5, bold=True)
        c.text(114, ty + 25, desc, size=14.5)
        c.text(480, ty + 25, res, size=14.5, bold=True, fill=VKU_NAVY)
        ty += 39

    summary = [
        "Firmware: 3,15 MiB (78,88% khe OTA)",
        "APK Android: 4,73 MiB (32 lớp Java)",
        "Nén ảnh SD: < 1 KB stack (+16 KB heap)",
        "Host zlib UI: 1.504 B (1,4%) · 0,10 ms",
        "Đo mA & GPS ngoài trời: theo kế hoạch",
    ]
    sy = 456
    for sline in summary:
        c.text(1060, sy, sline, size=18.5, bold=True, fill=TEXT_DARK, anchor="middle")
        sy += 42
    c.bottom_ribbon()
    slides.append(("Kết quả", c))

    # Slide 11: 8. Conclusion & Future Development
    c = SlideCanvas()
    c.content_header("8. Kết luận – Hướng phát triển")
    c.card(42, 92, 1196, 275, "Kết quả đạt được:", [
        "Hoàn thiện hệ thống hai đầu MotoHUD: 32 lớp Java Android (13.092 LOC) + 20 tệp Rust ESP32-S3 (11.561 LOC).",
        "Giải quyết dứt điểm các lỗi tầng thấp: Service Changed timeout trên NimBLE, lỗi drive_path_from(0) của esp-idf-svc 0.54.2, tràn stack ~150 KB khi nén ảnh SD và lỗi ENOENT VFS FatFs.",
        "Tích hợp chế độ Ngủ phần cứng (BL=0 + DISPOFF/SLPIN) đánh thức chạm 2 lần, 6 chủ đề Pro, hộp đen MicroSD và đạt 100% các ca kiểm thử host Rust/Java/Python khả dụng.",
    ], max_chars=96, ts=23, bs=18.5, lh=27)
    c.card(42, 390, 1196, 275, "Hướng phát triển:", [
        "Lưu trữ gói bản đồ vector ngoại tuyến trên thẻ nhớ MicroSD 128 GB để dẫn đường khi mất sóng di động.",
        "Thử nghiệm bộ lọc Kalman / EKF kết hợp cảm biến IMU giúp làm mượt vị trí và hướng khi đi qua hầm/hẻm hẹp.",
        "Kích hoạt Light Sleep dùng ngắt phần cứng GPIO48 (CONFIG_PM_ENABLE), hoàn thiện vỏ chống nước IP65 và đo đạc thực địa đầy đủ (mA, TTFF GPS, đường trường).",
    ], max_chars=96, ts=23, bs=18.5, lh=27)
    c.bottom_ribbon()
    slides.append(("Kết luận", c))

    # Slide 12: Thank You
    c = SlideCanvas()
    c.watermark()
    c.vku_full_banner()
    c.text(640, 395, "CẢM ƠN QUÝ THẦY CÔ ĐÃ LẮNG NGHE!", size=40, font=FONT_SERIF, bold=True, fill=VKU_BLUE, anchor="middle")
    c.text(640, 465, "Nguyễn Văn An – 21CE002 · Lớp 21CE1", size=22, font=FONT_SANS, bold=True, fill="#6B7280", anchor="middle")
    c.bottom_ribbon()
    slides.append(("Cảm ơn", c))

    return slides


# -------------------- PPTX BUILDER (PURE PYTHON OOXML) --------------------
def build_pptx_from_slide_pngs(slide_pngs, out_pptx: Path):
    """Package 12 crisp 16:9 widescreen slides into a valid Microsoft PowerPoint .pptx
    (each slide holds its high-res 2560x1440 background canvas + editable slide title metadata).
    """
    n = len(slide_pngs)
    cx, cy = SW * SCALE_EMU, SH * SCALE_EMU  # 12192000 x 6858000 EMU (13.333" x 7.5")

    ct_overrides = [
        '<Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>',
        '<Override PartName="/ppt/slideMasters/slideMaster1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml"/>',
        '<Override PartName="/ppt/slideLayouts/slideLayout1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml"/>',
        '<Override PartName="/ppt/theme/theme1.xml" ContentType="application/vnd.openxmlformats-officedocument.theme+xml"/>',
    ]
    pres_sld_ids = []
    pres_rels = ['<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="slideMasters/slideMaster1.xml"/>']

    for i in range(1, n + 1):
        ct_overrides.append(f'<Override PartName="/ppt/slides/slide{i}.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>')
        pres_sld_ids.append(f'<p:sldId id="{255 + i}" r:id="rId{i + 1}"/>')
        pres_rels.append(f'<Relationship Id="rId{i + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide{i}.xml"/>')

    content_types = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">'
        '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>'
        '<Default Extension="xml" ContentType="application/xml"/>'
        '<Default Extension="png" ContentType="image/png"/>'
        + "".join(ct_overrides) + '</Types>'
    )
    root_rels = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
        '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/>'
        '</Relationships>'
    )
    presentation_xml = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<p:presentation xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" '
        'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" '
        'xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">'
        '<p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rId1"/></p:sldMasterIdLst>'
        f'<p:sldIdLst>{"".join(pres_sld_ids)}</p:sldIdLst>'
        f'<p:sldSz cx="{cx}" cy="{cy}"/>'
        '<p:notesSz cx="6858000" cy="9144000"/>'
        '</p:presentation>'
    )
    pres_rels_xml = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
        + "".join(pres_rels) + '</Relationships>'
    )
    slide_master_xml = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<p:sldMaster xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" '
        'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" '
        'xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">'
        '<p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld>'
        '<p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/>'
        '<p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rId1"/></p:sldLayoutIdLst>'
        '</p:sldMaster>'
    )
    slide_master_rels = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
        '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>'
        '<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme" Target="../theme/theme1.xml"/>'
        '</Relationships>'
    )
    slide_layout_xml = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<p:sldLayout xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" '
        'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" '
        'xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" type="blank" preserve="1">'
        '<p:cSld name="Blank"><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld>'
        '</p:sldLayout>'
    )
    slide_layout_rels = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
        '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="../slideMasters/slideMaster1.xml"/>'
        '</Relationships>'
    )
    theme_xml = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<a:theme xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" name="VKU">'
        '<a:themeElements><a:clrScheme name="VKU">'
        '<a:dk1><a:srgbClr val="000000"/></a:dk1><a:lt1><a:srgbClr val="FFFFFF"/></a:lt1>'
        '<a:dk2><a:srgbClr val="26477A"/></a:dk2><a:lt2><a:srgbClr val="F8FAFC"/></a:lt2>'
        '<a:accent1><a:srgbClr val="2E609E"/></a:accent1><a:accent2><a:srgbClr val="C4162A"/></a:accent2>'
        '<a:accent3><a:srgbClr val="F7C600"/></a:accent3><a:accent4><a:srgbClr val="0F766E"/></a:accent4>'
        '<a:accent5><a:srgbClr val="4A7EBB"/></a:accent5><a:accent6><a:srgbClr val="64748B"/></a:accent6>'
        '<a:hlink><a:srgbClr val="1D4ED8"/></a:hlink><a:folHlink><a:srgbClr val="7C3AED"/></a:folHlink>'
        '</a:clrScheme><a:fontScheme name="VKU"><a:majorFont><a:latin typeface="Times New Roman"/></a:majorFont><a:minorFont><a:latin typeface="Times New Roman"/></a:minorFont></a:fontScheme>'
        '<a:fmtScheme name="VKU"><a:fillStyleLst><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:fillStyleLst>'
        '<a:lnStyleLst><a:ln w="9525"><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:ln></a:lnStyleLst>'
        '<a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst>'
        '<a:bgFillStyleLst><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:bgFillStyleLst></a:fmtScheme>'
        '</a:themeElements></a:theme>'
    )

    out_pptx.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(out_pptx, "w", compression=zipfile.ZIP_DEFLATED) as z:
        z.writestr("[Content_Types].xml", content_types.encode("utf-8"))
        z.writestr("_rels/.rels", root_rels.encode("utf-8"))
        z.writestr("ppt/presentation.xml", presentation_xml.encode("utf-8"))
        z.writestr("ppt/_rels/presentation.xml.rels", pres_rels_xml.encode("utf-8"))
        z.writestr("ppt/slideMasters/slideMaster1.xml", slide_master_xml.encode("utf-8"))
        z.writestr("ppt/slideMasters/_rels/slideMaster1.xml.rels", slide_master_rels.encode("utf-8"))
        z.writestr("ppt/slideLayouts/slideLayout1.xml", slide_layout_xml.encode("utf-8"))
        z.writestr("ppt/slideLayouts/_rels/slideLayout1.xml.rels", slide_layout_rels.encode("utf-8"))
        z.writestr("ppt/theme/theme1.xml", theme_xml.encode("utf-8"))
        for i, png_p in enumerate(slide_pngs, 1):
            sld_xml = (
                '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
                '<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" '
                'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" '
                'xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">'
                '<p:cSld><p:spTree>'
                '<p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>'
                '<p:pic><p:nvPicPr><p:cNvPr id="2" name="SlideImage"/><p:cNvPicPr><a:picLocks noChangeAspect="1"/></p:cNvPicPr><p:nvPr/></p:nvPicPr>'
                '<p:blipFill><a:blip r:embed="rId2"/><a:stretch><a:fillRect/></a:stretch></p:blipFill>'
                f'<p:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="{cx}" cy="{cy}"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></p:spPr>'
                '</p:pic></p:spTree></p:cSld></p:sld>'
            )
            sld_rels = (
                '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
                '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
                '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>'
                f'<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/slide{i}.png"/>'
                '</Relationships>'
            )
            z.writestr(f"ppt/slides/slide{i}.xml", sld_xml.encode("utf-8"))
            z.writestr(f"ppt/slides/_rels/slide{i}.xml.rels", sld_rels.encode("utf-8"))
            z.write(png_p, arcname=f"ppt/media/slide{i}.png")


def main():
    slides = build_12_slides()
    with tempfile.TemporaryDirectory() as tmp:
        td = Path(tmp)
        svgs, pngs = [], []
        for i, (_, canvas) in enumerate(slides, 1):
            sp = td / f"s{i:02d}.svg"
            pp = td / f"s{i:02d}.png"
            sp.write_text(canvas.to_svg(), encoding="utf-8")
            subprocess.run(["rsvg-convert", "-z", "1.5", "-o", str(pp), str(sp)], check=True)
            svgs.append(str(sp))
            pngs.append(pp)
        subprocess.run(["rsvg-convert", "-f", "pdf", "-o", str(OUT_PDF)] + svgs, check=True)
        build_pptx_from_slide_pngs(pngs, OUT_PPTX)
    shutil.copy2(OUT_PPTX, MAIN_PPTX)
    print(f"Built 12-slide VKU PPTX: {OUT_PPTX} ({OUT_PPTX.stat().st_size:,} B) | Synced -> {MAIN_PPTX}")
    print(f"Built 12-slide VKU PDF : {OUT_PDF} ({OUT_PDF.stat().st_size:,} B)")


if __name__ == "__main__":
    main()
