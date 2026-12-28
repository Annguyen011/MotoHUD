#!/usr/bin/env python3
"""Generate 12 crisp vector SVG academic diagrams for MotoHUD and render PNG previews via rsvg-convert."""
import os
import subprocess
import html
from pathlib import Path

OUT_DIR = Path("_report/academic_review/diagrams")
OUT_DIR.mkdir(parents=True, exist_ok=True)

NAVY = "#0F2942"
BLUE = "#1D4ED8"
TEAL = "#0F766E"
EMERALD = "#059669"
AMBER = "#B45309"
RED = "#B91C1C"
SLATE = "#334155"
MUTED = "#64748B"
BORDER = "#94A3B8"
BG = "#FFFFFF"
CARD = "#F8FAFC"
LIGHT_BLUE = "#EFF6FF"
LIGHT_TEAL = "#F0FDFA"
LIGHT_AMBER = "#FFFBEB"
LIGHT_RED = "#FEF2F2"
LIGHT_GRAY = "#F1F5F9"
FONT = "DejaVu Sans, Liberation Sans, sans-serif"


def esc(s: str) -> str:
    return html.escape(s, quote=True)


def svg_header(w: int, h: int, title: str, subtitle: str = "") -> str:
    sub = f'<text x="{w/2}" y="52" text-anchor="middle" font-family="{FONT}" font-size="13" fill="{MUTED}">{esc(subtitle)}</text>' if subtitle else ""
    return f'''<?xml version="1.0" encoding="UTF-8"?>
<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}">
  <defs>
    <marker id="arr" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">
      <path d="M 0 1 L 10 5 L 0 9 z" fill="{SLATE}"/>
    </marker>
    <marker id="arrBlue" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">
      <path d="M 0 1 L 10 5 L 0 9 z" fill="{BLUE}"/>
    </marker>
    <marker id="arrTeal" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">
      <path d="M 0 1 L 10 5 L 0 9 z" fill="{TEAL}"/>
    </marker>
    <marker id="arrAmber" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">
      <path d="M 0 1 L 10 5 L 0 9 z" fill="{AMBER}"/>
    </marker>
    <marker id="arrRed" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">
      <path d="M 0 1 L 10 5 L 0 9 z" fill="{RED}"/>
    </marker>
  </defs>
  <rect width="{w}" height="{h}" fill="{BG}"/>
  <rect x="8" y="8" width="{w-16}" height="{h-16}" rx="8" fill="{BG}" stroke="#E2E8F0" stroke-width="1.5"/>
  <text x="{w/2}" y="32" text-anchor="middle" font-family="{FONT}" font-size="17" font-weight="bold" fill="{NAVY}">{esc(title)}</text>
  {sub}
'''


def box(x, y, w, h, title, lines=(), fill=CARD, stroke=NAVY, title_color=NAVY, rx=6, sw=1.5, title_size=12.5, line_size=10.5, header_h=0):
    out = [f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{rx}" fill="{fill}" stroke="{stroke}" stroke-width="{sw}"/>']
    if header_h > 0:
        out.append(f'<rect x="{x}" y="{y}" width="{w}" height="{header_h}" rx="{rx}" fill="{stroke}" stroke="{stroke}" stroke-width="0.5"/>')
        out.append(f'<rect x="{x}" y="{y+header_h-6}" width="{w}" height="6" fill="{stroke}"/>')
        out.append(f'<text x="{x+w/2}" y="{y+header_h/2+4.5}" text-anchor="middle" font-family="{FONT}" font-size="{title_size}" font-weight="bold" fill="#FFFFFF">{esc(title)}</text>')
        cy = y + header_h + 18
    else:
        if lines:
            out.append(f'<text x="{x+w/2}" y="{y+19}" text-anchor="middle" font-family="{FONT}" font-size="{title_size}" font-weight="bold" fill="{title_color}">{esc(title)}</text>')
            cy = y + 36
        else:
            out.append(f'<text x="{x+w/2}" y="{y+h/2+4.5}" text-anchor="middle" font-family="{FONT}" font-size="{title_size}" font-weight="bold" fill="{title_color}">{esc(title)}</text>')
            cy = y + h
    for line in lines:
        out.append(f'<text x="{x+w/2}" y="{cy}" text-anchor="middle" font-family="{FONT}" font-size="{line_size}" fill="{SLATE}">{esc(line)}</text>')
        cy += line_size + 5
    return "\n  ".join(out)


def arrow(x1, y1, x2, y2, label="", color=SLATE, marker="arr", lx=None, ly=None, dashed=False, sw=1.6, font_size=10):
    dash = ' stroke-dasharray="5,4"' if dashed else ""
    parts = [f'<line x1="{x1}" y1="{y1}" x2="{x2}" y2="{y2}" stroke="{color}" stroke-width="{sw}"{dash} marker-end="url(#{marker})"/>']
    if label:
        tx = (x1 + x2) / 2 if lx is None else lx
        ty = (y1 + y2) / 2 - 6 if ly is None else ly
        parts.append(f'<text x="{tx}" y="{ty}" text-anchor="middle" font-family="{FONT}" font-size="{font_size}" fill="{color}" font-weight="bold">{esc(label)}</text>')
    return "\n  ".join(parts)


def diamond(cx, cy, rw, rh, lines, fill=LIGHT_AMBER, stroke=AMBER):
    pts = f"{cx},{cy-rh} {cx+rw},{cy} {cx},{cy+rh} {cx-rw},{cy}"
    out = [f'<polygon points="{pts}" fill="{fill}" stroke="{stroke}" stroke-width="1.6"/>']
    sy = cy - (len(lines) - 1) * 7 + 4
    for i, ln in enumerate(lines):
        out.append(f'<text x="{cx}" y="{sy + i*14}" text-anchor="middle" font-family="{FONT}" font-size="10.2" font-weight="bold" fill="{NAVY}">{esc(ln)}</text>')
    return "\n  ".join(out)


def save_svg(name: str, content: str):
    svg_path = OUT_DIR / f"{name}.svg"
    png_path = OUT_DIR / f"{name}.png"
    svg_path.write_text(content + "\n</svg>\n", encoding="utf-8")
    subprocess.run(
        ["rsvg-convert", "-z", "2.0", "-o", str(png_path), str(svg_path)],
        check=True,
    )
    print(f"Generated {svg_path.name} ({svg_path.stat().st_size} B) -> {png_path.name} ({png_path.stat().st_size} B)")


def make_all():
    # 1. Tech stack
    s = svg_header(1000, 520, "KIẾN TRÚC NGĂN XẾP CÔNG NGHỆ (TECHNOLOGY STACK) MOTOHUD", "Bốn tầng tích hợp từ dịch vụ bản đồ mở đến phần cứng ESP32-S3-Touch-LCD-1.47")
    layers = [
        (60, 82, 880, 82, "TẦNG 1: DỊCH VỤ BẢN ĐỒ, ĐỊNH TUYẾN & BẢO MẬT MẠNG (HTTPS/TLS 1.3)", BLUE, LIGHT_BLUE, [
            ("Valhalla (motorcycle)", "Định tuyến xe máy, tránh cao tốc/thu phí"),
            ("OSRM / OSM DE", "Đua tuyến dự phòng tự động"),
            ("OpenFreeMap (MVT 2.1)", "Mảnh bản đồ vector Protobuf"),
            ("Photon / Nominatim / Open-Meteo", "Tìm kiếm tiếng Việt & thời tiết"),
        ]),
        (60, 184, 880, 82, "TẦNG 2: ỨNG DỤNG ANDROID MOTOHUD (Java 8 · API 26–34 · 32 lớp · 13.092 LOC)", TEAL, LIGHT_TEAL, [
            ("Giao diện 3 tab + SimDrive", "MainActivity, PhoneMap OLED, HudPreviewCard"),
            ("NavigationService (FGS)", "GPS ≤35 m, ≤5 s · TTS Việt · WakeLock"),
            ("DriveRoute & MapPatch", "Bám tuyến theo hướng · Patch 448×448"),
            ("RouteTls + Conscrypt 2.10", "6 CA Mozilla ghim miền · Không HTTP thường"),
        ]),
        (60, 286, 880, 82, "TẦNG 3: TRUYỀN THÔNG BLUETOOTH LOW ENERGY 5.0 (Apache NimBLE · MITM Passkey)", AMBER, LIGHT_AMBER, [
            ("WayDial Service 9e4d0001", "PACKET, MAP, OTA, EXTRAS (1..13), TAPS"),
            ("HLP Service 8a7e0001", "Kênh liên kết HUD độc lập OTA"),
            ("ATT MTU 517 / DLE 244 B", "Truyền bản đồ & ảnh SD nén zlib"),
            ("Bảo mật WRITE_ENC|AUTHEN", "Bonding NVS tối đa 8 thiết bị"),
        ]),
        (60, 388, 880, 96, "TẦNG 4: FIRMWARE RUST & PHẦN CỨNG ESP32-S3-TOUCH-LCD-1.47 (20 tệp · 11.561 LOC)", NAVY, LIGHT_GRAY, [
            ("ESP-IDF v5.5.3 + FreeRTOS", "2× Xtensa LX7 240 MHz · 512 KB SRAM"),
            ("mipidsi + SPI2 DMA 40 MHz", "JD9853 172×320 RGB565 · PWM 12 kHz"),
            ("I2C0 400 kHz + Touch", "AXS5106L (0x63) · Rain Lock · DoubleTap"),
            ("SDMMC 4-bit + POSIX VFS", "FAT32 ≤128 GB · DMA 4 KB · ECDSA P-256"),
        ]),
    ]
    for x, y, w, h, title, color, bg, items in layers:
        s += box(x, y, w, h, title, (), fill=bg, stroke=color, header_h=24, title_size=11.5)
        bw = (w - 50) / len(items)
        for i, (t, sub) in enumerate(items):
            s += "\n  " + box(x + 10 + i * (bw + 10), y + 32, bw, h - 40, t, [sub], fill=BG, stroke=color, sw=1.0, title_size=10.5, line_size=9.2)
    s += arrow(500, 164, 500, 184, color=BLUE, marker="arrBlue")
    s += arrow(500, 266, 500, 286, color=TEAL, marker="arrTeal")
    s += arrow(500, 368, 500, 388, color=AMBER, marker="arrAmber")
    save_svg("fig1_1_tech_stack", s)

    # 2. Overall Block Diagram
    s = svg_header(1000, 440, "SƠ ĐỒ KHỐI TỔNG THỂ HỆ THỐNG MOTOHUD", "Kiến trúc hai nút bất đối xứng giữa Smartphone Android và ESP32-S3 LCD147")
    s += box(40, 88, 220, 150, "DỊCH VỤ ĐÁM MÂY (MỞ)", ["• Valhalla (motorcycle)", "• OSRM / OSM DE (dự phòng)", "• OpenFreeMap (MVT 2.1)", "• Photon / Nominatim", "• Open-Meteo (CC BY 4.0)"], fill=LIGHT_BLUE, stroke=BLUE, header_h=28, line_size=10.5)
    s += box(40, 262, 220, 118, "NGUỒN DỮ LIỆU ĐT", ["• GPS/GNSS + Network", "• Cảm biến hướng/tốc độ", "• MediaSession (Nhạc)", "• Text-To-Speech (Việt)"], fill=LIGHT_GRAY, stroke=SLATE, header_h=26, line_size=10.5)
    s += box(315, 88, 235, 292, "ANDROID MOTOHUD", ["(vn.waydial.app · API 26–34)", "", "• NavigationService (250 ms)", "• DriveRoute (snapping)", "• PlaceSearch (LRU 64)", "• MapPatch (448×448 zlib)", "• PhoneMap OLED (4 luồng)", "• WayDialBle (GATT Client)", "• SimDrive / Demo (cờ DEMO)", "• SD Gallery & OTA Client"], fill=LIGHT_TEAL, stroke=TEAL, header_h=28, line_size=10.5)
    s += box(620, 88, 340, 200, "ESP32-S3-TOUCH-LCD-1.47", ["ESP32-S3R8 · 240 MHz · 8 MB PSRAM", "16 MB Flash · NimBLE 5.0 thuần", "", "• Core 0/1: BLE, Touch, Display, DMA", "• Render gốc 172×320 RGB565", "• Bộ nén zlib < 1 KB stack", "• Sleep (DISPOFF/SLPIN) + DoubleTap", "• OTA ECDSA P-256 + SHA-256"], fill=LIGHT_AMBER, stroke=NAVY, header_h=28, line_size=10.5)
    s += box(620, 310, 162, 82, "MÀN HÌNH & CẢM ỨNG", ["JD9853 172×320 (SPI 40M)", "PWM BL 12 kHz (GPIO46)", "AXS5106L (I2C 400 kHz)"], fill=BG, stroke=NAVY, sw=1.3, title_size=10.5, line_size=9.5)
    s += box(798, 310, 162, 82, "THẺ NHỚ MicroSD", ["SDMMC 4-bit (Slot 1)", "FAT32 ≤128 GB (POSIX)", "ODO · CSV · BMP · Faces"], fill=BG, stroke=NAVY, sw=1.3, title_size=10.5, line_size=9.5)
    s += arrow(260, 162, 315, 162, "HTTPS", BLUE, "arrBlue")
    s += arrow(260, 320, 315, 320, "Location", SLATE, "arr")
    s += arrow(550, 170, 620, 170, "BLE 5.0", AMBER, "arrAmber", ly=162)
    s += arrow(620, 208, 550, 208, "TAPS/Notify", AMBER, "arrAmber", ly=224)
    s += arrow(701, 288, 701, 310, "SPI2/I2C0", NAVY, "arr", lx=660, ly=303, font_size=9)
    s += arrow(879, 288, 879, 310, "SDMMC", NAVY, "arr", lx=915, ly=303, font_size=9)
    s += f'<text x="500" y="420" text-anchor="middle" font-family="{FONT}" font-size="11" fill="{MUTED}">Không bật Wi-Fi AP trên ESP32-S3 nhằm bảo toàn SRAM nội cho ngăn xếp NimBLE và bộ đệm DMA</text>'
    save_svg("fig3_1_block_diagram", s)

    # 3. Hardware Pinout Architecture
    s = svg_header(1000, 460, "KIẾN TRÚC PHẦN CỨNG & ÁNH XẠ GPIO (ESP32-S3-TOUCH-LCD-1.47)", "Đã đối chiếu trực tiếp với firmware/src/main.rs và firmware/src/sdcard.rs")
    s += box(350, 95, 300, 280, "ESP32-S3R8 (SoC)", ["2× Xtensa LX7 @ 240 MHz", "512 KB SRAM nội (DMA)", "8 MB Octal PSRAM (80 MHz)", "16 MB QIO Flash (2× OTA 4 MiB)", "Bluetooth 5.0 LE (NimBLE)", "Cảm biến nhiệt độ nội chip", "USB-Serial-JTAG (D- 19, D+ 20)", "", "Ngưỡng cấp phát SRAM nội:", "ALWAYSINTERNAL = 4096 B", "RESERVE_INTERNAL = 32768 B"], fill=LIGHT_BLUE, stroke=NAVY, header_h=30, line_size=10.5)
    s += box(40, 88, 250, 145, "MÀN HÌNH IPS 1.47\" JD9853", ["SPI2 Mode 3 · 40 MHz · DMA 16 KB", "SCLK → GPIO38   MOSI → GPIO39", "CS   → GPIO21   DC   → GPIO45", "RST  → GPIO40   BL   → GPIO46", "GRAM 240×320 · Cửa sổ 172×320", "X-offset = 34 · RGB565 · 12 kHz PWM"], fill=LIGHT_TEAL, stroke=TEAL, header_h=26, line_size=10)
    s += box(40, 258, 250, 125, "CẢM ỨNG AXS5106L (0x63)", ["I2C0 Fast-Mode · 400 kHz", "SDA → GPIO42   SCL → GPIO41", "RST → GPIO47 (Low 200 ms)", "INT → GPIO48 (Pull::Up)", "Thanh ghi 0x01 (14 byte report)"], fill=LIGHT_AMBER, stroke=AMBER, header_h=26, line_size=10)
    s += box(710, 88, 250, 155, "KHE THẺ MicroSD (SDMMC)", ["Slot 1 · 4-bit (tự hạ 1-bit)", "CLK → GPIO16   CMD → GPIO15", "D0  → GPIO17   D1  → GPIO18", "D2  → GPIO13   D3  → GPIO14", "10/20 MHz · INTERNAL_PULLUP", "FAT32 ≤128 GB · Không format"], fill=LIGHT_GRAY, stroke=SLATE, header_h=26, line_size=10)
    s += box(710, 268, 250, 115, "CỔNG USB-C & NGUỒN", ["USB Serial/JTAG (/dev/ttyACM0)", "GPIO19 (D-) / GPIO20 (D+)", "Nguồn 5V USB → LDO 3.3V", "Không có pin cúc áo RTC rời"], fill=CARD, stroke=BORDER, header_h=26, line_size=10)
    s += arrow(350, 160, 290, 160, "SPI2+PWM", TEAL, "arrTeal", ly=150)
    s += arrow(350, 320, 290, 320, "I2C0", AMBER, "arrAmber", ly=310)
    s += arrow(650, 165, 710, 165, "SDMMC", SLATE, "arr", ly=155)
    s += arrow(650, 325, 710, 325, "USB", MUTED, "arr", ly=315)
    s += f'<text x="500" y="418" text-anchor="middle" font-family="{FONT}" font-size="10.5" fill="{RED}">Lưu ý: docs/BOARD_LCD147.md ghi 32 MHz khởi tạo cũ; mã nguồn thực tế main.rs:116 cấu hình SPI2 40 MHz.</text>'
    save_svg("fig3_2_hardware_arch", s)

    # 4. Software Architecture
    s = svg_header(1000, 480, "KIẾN TRÚC PHẦN MỀM PHÂN TẦNG (COMPONENT ARCHITECTURE)", "Tách lớp phần cứng (HAL) khỏi logic thuần túy để kiểm thử tự động trên x86_64")
    s += box(40, 82, 430, 355, "ANDROID APP (vn.waydial.app · 32 lớp · 13.092 LOC)", (), fill=LIGHT_TEAL, stroke=TEAL, header_h=28)
    s += box(58, 122, 394, 62, "Tầng Giao diện (UI & Preview)", ["MainActivity · MapPreview · PhoneMap · HudPreviewCard"], fill=BG, stroke=TEAL, sw=1.1, title_size=11, line_size=9.8)
    s += box(58, 198, 394, 62, "Tầng Điều hướng, Tìm kiếm & Bản đồ", ["NavigationService · DriveApi · DriveRoute · NavEngine · PlaceSearch · MapTile"], fill=BG, stroke=TEAL, sw=1.1, title_size=11, line_size=9.3)
    s += box(58, 274, 394, 62, "Tầng Truyền thông BLE & Bảo mật TLS", ["WayDialBle · NavPacket · BlePolicy · Extras · RouteTls · MapPatch"], fill=BG, stroke=TEAL, sw=1.1, title_size=11, line_size=9.6)
    s += box(58, 350, 394, 62, "Tầng Mô phỏng, Âm thanh & Tiện ích", ["SimDrive · DemoRide · VoiceCoach · Music · WatchPicture · WazeLink"], fill=BG, stroke=TEAL, sw=1.1, title_size=11, line_size=9.6)

    s += box(530, 82, 430, 355, "FIRMWARE RUST ESP32-S3 (20 tệp · 11.561 LOC)", (), fill=LIGHT_BLUE, stroke=NAVY, header_h=28)
    s += box(548, 122, 394, 72, "Tầng ESP-IDF HAL (Chỉ biên dịch trên Xtensa)", ["main.rs (SPI/I2C/PWM) · bluetooth.rs (NimBLE)", "sdcard.rs (SDMMC POSIX) · ota.rs (Flash ota_0/1)"], fill=LIGHT_AMBER, stroke=AMBER, sw=1.2, title_size=11, line_size=9.7)
    s += box(548, 210, 394, 68, "Tầng Đồ họa 172×320 (Host-testable)", ["portrait.rs · screen.rs · views.rs · faces.rs · scene.rs · text.rs"], fill=BG, stroke=NAVY, sw=1.1, title_size=11, line_size=9.8)
    s += box(548, 294, 394, 62, "Tầng Giao thức, Bản đồ & Mật mã (Host-testable)", ["navigation.rs · hlp.rs · map.rs · package.rs (ECDSA) · settings.rs"], fill=BG, stroke=NAVY, sw=1.1, title_size=11, line_size=9.5)
    s += box(548, 372, 394, 50, "Tầng Hộp đen, Tùy biến & Nguồn (Host-testable)", ["trip.rs (zlib/CSV/ODO) · custom.rs · touch.rs · light.rs"], fill=BG, stroke=NAVY, sw=1.1, title_size=11, line_size=9.8)
    s += arrow(452, 305, 548, 158, "BLE GATT", RED, "arrRed", lx=500, ly=215, font_size=9.5)
    s += arrow(548, 175, 452, 320, "TAPS", RED, "arrRed", lx=500, ly=265, font_size=9.5)
    save_svg("fig3_3_software_arch", s)

    # 5. Use Case Diagram
    s = svg_header(1000, 480, "BIỂU ĐỒ USE-CASE TỔNG THỂ HỆ THỐNG MOTOHUD (UML)", "Phạm vi tác nhân: Người lái xe, Dịch vụ bản đồ mở, Hệ thống GPS/GNSS và Thẻ nhớ MicroSD")
    # System boundary
    s += f'<rect x="210" y="76" width="580" height="378" rx="10" fill="{CARD}" stroke="{NAVY}" stroke-width="1.8" stroke-dasharray="7,4"/>'
    s += f'<text x="500" y="96" text-anchor="middle" font-family="{FONT}" font-size="12" font-weight="bold" fill="{NAVY}">Hệ thống MotoHUD (Android + ESP32-S3 LCD147)</text>'
    def actor(cx, cy, label):
        return (
            f'<circle cx="{cx}" cy="{cy-20}" r="11" fill="{BG}" stroke="{NAVY}" stroke-width="1.8"/>'
            f'<line x1="{cx}" y1="{cy-9}" x2="{cx}" y2="{cy+16}" stroke="{NAVY}" stroke-width="1.8"/>'
            f'<line x1="{cx-16}" y1="{cy}" x2="{cx+16}" y2="{cy}" stroke="{NAVY}" stroke-width="1.8"/>'
            f'<line x1="{cx}" y1="{cy+16}" x2="{cx-14}" y2="{cy+36}" stroke="{NAVY}" stroke-width="1.8"/>'
            f'<line x1="{cx}" y1="{cy+16}" x2="{cx+14}" y2="{cy+36}" stroke="{NAVY}" stroke-width="1.8"/>'
            f'<text x="{cx}" y="{cy+54}" text-anchor="middle" font-family="{FONT}" font-size="11" font-weight="bold" fill="{NAVY}">{esc(label)}</text>'
        )
    s += actor(95, 250, "Người lái xe")
    s += actor(900, 155, "API Bản đồ")
    s += actor(900, 275, "Cảm biến GPS")
    s += actor(900, 390, "Thẻ MicroSD")
    ucs = [
        (360, 130, 130, 22, "UC1: Tìm kiếm địa điểm", LIGHT_TEAL, TEAL),
        (630, 130, 135, 22, "UC2: Định tuyến xe máy", LIGHT_TEAL, TEAL),
        (630, 190, 135, 22, "UC3: Tự tái định tuyến", LIGHT_AMBER, AMBER),
        (360, 190, 130, 22, "UC4: Ghép đôi BLE MITM", LIGHT_BLUE, BLUE),
        (360, 250, 130, 22, "UC5: Dẫn đường & TTS", LIGHT_TEAL, TEAL),
        (630, 250, 135, 22, "UC6: Hiển thị HUD 172×320", LIGHT_BLUE, BLUE),
        (360, 310, 130, 22, "UC7: Tùy biến Pro & Demo", LIGHT_GRAY, SLATE),
        (630, 310, 135, 22, "UC8: Cảm ứng & Khóa mưa", LIGHT_BLUE, BLUE),
        (360, 370, 130, 22, "UC9: Chụp/tải ảnh SD", LIGHT_AMBER, AMBER),
        (630, 370, 135, 22, "UC10: Ghi ODO & CSV", LIGHT_AMBER, AMBER),
        (495, 422, 165, 22, "UC11: Ngủ/Đánh thức & OTA ký số", LIGHT_RED, RED),
    ]
    for cx, cy, rx, ry, txt, fl, st in ucs:
        s += f'\n  <ellipse cx="{cx}" cy="{cy}" rx="{rx}" ry="{ry}" fill="{fl}" stroke="{st}" stroke-width="1.4"/>'
        s += f'\n  <text x="{cx}" y="{cy+4}" text-anchor="middle" font-family="{FONT}" font-size="10.2" font-weight="bold" fill="{NAVY}">{esc(txt)}</text>'
    for cy in [130, 190, 250, 310, 370]:
        s += f'\n  <line x1="115" y1="245" x2="230" y2="{cy}" stroke="{SLATE}" stroke-width="1.1"/>'
    s += f'\n  <line x1="115" y1="265" x2="330" y2="422" stroke="{SLATE}" stroke-width="1.1"/>'
    s += f'\n  <line x1="765" y1="130" x2="880" y2="145" stroke="{BLUE}" stroke-width="1.1"/>'
    s += f'\n  <line x1="765" y1="190" x2="880" y2="155" stroke="{BLUE}" stroke-width="1.1"/>'
    s += f'\n  <line x1="765" y1="250" x2="880" y2="270" stroke="{TEAL}" stroke-width="1.1"/>'
    s += f'\n  <line x1="765" y1="370" x2="880" y2="385" stroke="{AMBER}" stroke-width="1.1"/>'
    s += f'\n  <line x1="490" y1="370" x2="495" y2="370" stroke="{AMBER}" stroke-width="1.0"/>'
    s += arrow(630, 152, 630, 168, "<<extend>>", AMBER, "arrAmber", lx=672, ly=163, dashed=True, sw=1.1, font_size=9)
    save_svg("fig3_4_use_case", s)

    # 6. Activity Diagram (Routing & Rerouting)
    s = svg_header(1000, 440, "ACTIVITY DIAGRAM: ĐỊNH TUYẾN, BÁM TUYẾN & TÁI ĐỊNH TUYẾN (ANDROID)", "Dựa trên PlaceSearch.java, DriveApi.java, DriveRoute.java và NavigationService.java")
    s += f'<circle cx="95" cy="145" r="11" fill="{NAVY}"/>'
    s += box(135, 118, 150, 54, "Tìm địa điểm", ["LRU 64 · Photon", "Dự phòng Nominatim"], fill=LIGHT_BLUE, stroke=BLUE, title_size=11, line_size=9.5)
    s += box(325, 118, 160, 54, "Đua tuyến mở", ["Valhalla Moto (700 ms)", "→ OSRM / OSM DE"], fill=LIGHT_TEAL, stroke=TEAL, title_size=11, line_size=9.5)
    s += box(525, 118, 165, 54, "Thu mẫu GPS mới", ["Kiểm tra tươi ≤ 5 s", "Sai số ≤ 35 m"], fill=LIGHT_GRAY, stroke=SLATE, title_size=11, line_size=9.5)
    s += diamond(795, 145, 72, 42, ["GPS hợp lệ", "≤ 35 m?"])
    s += box(705, 232, 180, 56, "Bỏ qua speed/map", ["Không bịa tốc độ", "hoặc vị trí giả"], fill=LIGHT_RED, stroke=RED, title_size=11, line_size=9.5)
    s += box(495, 232, 175, 56, "Bám tuyến (Snapping)", ["Chiếu đoạn phía trước", "Xét lệch góc heading"], fill=LIGHT_TEAL, stroke=TEAL, title_size=11, line_size=9.5)
    s += diamond(345, 260, 78, 44, ["Lệch tuyến", "3 mẫu liên tiếp?"])
    s += box(105, 232, 130, 56, "Tái định tuyến", ["Giữ mờ tuyến cũ", "Gọi lại API"], fill=LIGHT_AMBER, stroke=AMBER, title_size=11, line_size=9.5)
    s += box(305, 345, 300, 56, "Đóng gói & Đồng bộ BLE (250 ms)", ["NavPacket (20B+Route+Pose) + MapPatch 448×448", "Phát TTS tiếng Việt qua AudioManager"], fill=LIGHT_BLUE, stroke=NAVY, title_size=11, line_size=9.5)
    s += arrow(106, 145, 135, 145, color=NAVY)
    s += arrow(285, 145, 325, 145, color=BLUE, marker="arrBlue")
    s += arrow(485, 145, 525, 145, color=TEAL, marker="arrTeal")
    s += arrow(690, 145, 723, 145, color=SLATE)
    s += arrow(795, 187, 795, 232, "Không", RED, "arrRed", lx=823, ly=213)
    s += arrow(723, 155, 670, 232, "Có", EMERALD, "arrTeal", lx=675, ly=198)
    s += arrow(495, 260, 423, 260, color=TEAL, marker="arrTeal")
    s += arrow(267, 260, 235, 260, "Có", AMBER, "arrAmber", lx=252, ly=250)
    s += arrow(170, 232, 405, 172, "Tuyến mới", AMBER, "arrAmber", lx=255, ly=192, dashed=True)
    s += arrow(345, 304, 345, 345, "Không (Đúng tuyến)", EMERALD, "arrTeal", lx=410, ly=328)
    s += arrow(605, 373, 645, 172, "Chu kỳ kế", SLATE, "arr", lx=638, ly=348, dashed=True)
    save_svg("fig3_5_activity_nav", s)

    # 7. Sequence Diagram BLE
    s = svg_header(1000, 480, "SEQUENCE DIAGRAM: GHÉP ĐÔI BLE, DẪN ĐƯỜNG, ẢNH MICROSD & OTA", "Tương tác thời gian giữa Ứng dụng Android, Ngăn xếp NimBLE ESP32-S3 và Phần cứng")
    cols = [(140, "Android MotoHUD"), (400, "NimBLE GATT"), (650, "LCD / Display"), (865, "SDMMC / OTA")]
    for cx, name in cols:
        s += box(cx - 82, 76, 164, 34, name, (), fill=LIGHT_BLUE, stroke=NAVY, title_size=11)
        s += f'\n  <line x1="{cx}" y1="110" x2="{cx}" y2="448" stroke="{BORDER}" stroke-width="1.3" stroke-dasharray="5,4"/>'
    # Phase bands
    phases = [(122, 72, "1. Ghép đôi MITM & MTU/DLE", LIGHT_BLUE), (202, 82, "2. Dẫn đường & Bản đồ 448×448", LIGHT_TEAL), (292, 78, "3. Chụp & truyền ảnh MicroSD", LIGHT_AMBER), (378, 66, "4. Cập nhật OTA ký số ECDSA", LIGHT_RED)]
    for y, h, lbl, bg in phases:
        s += f'\n  <rect x="28" y="{y}" width="944" height="{h}" rx="4" fill="{bg}" opacity="0.45" stroke="#CBD5E1" stroke-width="0.9"/>'
        s += f'\n  <text x="38" y="{y+15}" font-family="{FONT}" font-size="9.8" font-weight="bold" fill="{NAVY}">{esc(lbl)}</text>'
    s += arrow(140, 150, 400, 150, "Connect + MTU 517 + Pair Request", BLUE, "arrBlue", ly=145, font_size=9.5)
    s += arrow(400, 174, 650, 174, "Hiển thị Passkey 6 số", NAVY, "arr", ly=169, font_size=9.5)
    s += arrow(400, 188, 140, 188, "Bond OK (NVS) · GATT Rev 4", EMERALD, "arrTeal", ly=184, font_size=9.5)
    s += arrow(140, 232, 400, 232, "PACKET (9e4d0002) · 20B+Route+Pose", TEAL, "arrTeal", ly=227, font_size=9.5)
    s += arrow(140, 254, 400, 254, "MAP (9e4d0007) · zlib 448×448", TEAL, "arrTeal", ly=249, font_size=9.5)
    s += arrow(400, 266, 650, 266, "Render 172×320 + DMA 40MHz", NAVY, "arr", ly=261, font_size=9.5)
    s += arrow(400, 276, 140, 276, "TAPS Notify 0x51 [mapId, ok]", AMBER, "arrAmber", ly=272, font_size=9.2)
    s += arrow(140, 320, 400, 320, "EXTRAS 13 [sub=2/3] Chụp/Tải", AMBER, "arrAmber", ly=315, font_size=9.5)
    s += arrow(400, 338, 865, 338, "POSIX VFS DMA 4KB · zlib <1KB stack", SLATE, "arr", ly=333, font_size=9.5)
    s += arrow(865, 358, 140, 358, "TAPS 0x61 (chunks ≤244B DLE, 12ms)", AMBER, "arrAmber", ly=354, font_size=9.3)
    s += arrow(140, 406, 400, 406, "OTA_CTRL/DATA (.mnav = 104B sig + bin)", RED, "arrRed", ly=401, font_size=9.5)
    s += arrow(400, 428, 865, 428, "SHA-256 + ECDSA P-256 → ghi ota_1 → reboot", RED, "arrRed", ly=423, font_size=9.5)
    save_svg("fig3_6_sequence_ble", s)

    # 8. BLE State Machine
    s = svg_header(1000, 420, "STATE MACHINE DIAGRAM: VÒNG ĐỜI KẾT NỐI BLE & PHỤC HỒI LỖI", "Mô hình trạng thái trên Android (BlePolicy.java) và ESP32-S3 (bluetooth.rs)")
    s += box(55, 118, 155, 58, "DISCONNECTED", ["Adv: 20–40 ms", "Chờ ghép nối"], fill=LIGHT_GRAY, stroke=SLATE, title_size=11, line_size=9.5)
    s += box(265, 118, 160, 58, "CONNECTING", ["GATT connectGatt()", "Timeout 10 s"], fill=LIGHT_BLUE, stroke=BLUE, title_size=11, line_size=9.5)
    s += box(485, 118, 180, 58, "AUTHENTICATING", ["MITM + Passkey 6 số", "MTU 517 + DLE"], fill=LIGHT_AMBER, stroke=AMBER, title_size=11, line_size=9.5)
    s += box(725, 118, 210, 58, "READY / STREAMING", ["NAV 250ms · MAP · SD", "Bonding NVS (≤8 máy)"], fill=LIGHT_TEAL, stroke=TEAL, title_size=11, line_size=9.5)
    s += box(240, 278, 230, 68, "BACKOFF RETRY", ["Đợi: 400ms → 1s → 2s →", "4s → 8s → 30s (BlePolicy)"], fill=LIGHT_RED, stroke=RED, title_size=11, line_size=9.5)
    s += box(570, 278, 250, 68, "SERVICE CHANGED GUARD", ["Theo dõi BLE_HS_ETIMEOUT", "Xóa đúng bit CCCD peer cũ"], fill=LIGHT_AMBER, stroke=AMBER, title_size=11, line_size=9.5)
    s += arrow(210, 147, 265, 147, "Scan/Tap", BLUE, "arrBlue")
    s += arrow(425, 147, 485, 147, "Connected", AMBER, "arrAmber")
    s += arrow(665, 147, 725, 147, "Enc+Auth", TEAL, "arrTeal")
    s += arrow(830, 176, 720, 278, "GATT timeout", AMBER, "arrAmber", lx=825, ly=232)
    s += arrow(570, 312, 470, 312, "Reset CCCD", RED, "arrRed", ly=303)
    s += arrow(345, 176, 345, 278, "Fail / Drop", RED, "arrRed", lx=302, ly=232)
    s += arrow(240, 312, 132, 176, "Hết trễ → Thử lại", SLATE, "arr", lx=150, ly=260)
    s += f'<text x="500" y="388" text-anchor="middle" font-family="{FONT}" font-size="10.5" fill="{MUTED}">Sau 60 s ổn định (STABLE_MS = 60.000 ms), bộ đếm cấp backoff được đặt lại về mức 0.</text>'
    save_svg("fig3_7_ble_state_machine", s)

    # 9. GPS & Nav Data Pipeline
    s = svg_header(1000, 360, "SƠ ĐỒ LUỒNG DỮ LIỆU ĐỊNH VỊ GPS & DẪN ĐƯỜNG ĐẦU CUỐI", "Từ bộ thu GNSS/Android Location đến bộ nội suy chuyển động mượt trên ESP32-S3")
    steps = [
        (36, 128, 138, 92, "1. Android Fix", ["GNSS / Fused", "lat, lon, acc", "speed, bearing"], LIGHT_GRAY, SLATE),
        (204, 128, 138, 92, "2. Bộ lọc chất lượng", ["Tuổi ≤ 5.000 ms", "Sai số ≤ 35 m", "v ≤ 75 m/s"], LIGHT_BLUE, BLUE),
        (372, 128, 138, 92, "3. Chiếu tuyến", ["Haversine WGS84", "Snapping + góc", "Lệch 3 mẫu → reroute"], LIGHT_TEAL, TEAL),
        (540, 128, 138, 92, "4. Đóng gói BLE", ["NavPacket 20 B", "RouteShape ≤16 pt", "MapPose + Sign"], LIGHT_AMBER, AMBER),
        (708, 128, 138, 92, "5. Giải mã Rust", ["Kiểm biên an toàn", "Cô lập cờ DEMO", "Expiry 3.500 ms"], LIGHT_BLUE, NAVY),
        (876, 128, 92, 92, "6. Nội suy", ["shortArc()", "ease 180–", "800 ms"], LIGHT_TEAL, EMERALD),
    ]
    for x, y, w, h, t, lines, fl, st in steps:
        s += "\n  " + box(x, y, w, h, t, lines, fill=fl, stroke=st, header_h=24, title_size=10, line_size=9.2)
    for i in range(5):
        x1 = steps[i][0] + steps[i][2]
        x2 = steps[i+1][0]
        s += arrow(x1, 174, x2, 174, color=NAVY)
    s += box(204, 256, 560, 56, "Quy tắc an toàn & chống bịa dữ liệu (Zero-Fabrication Guard)", ["Khi GPS mất tín hiệu hoặc sai số > 35 m: KHÔNG gửi tốc độ giả, KHÔNG tự tính ODO, KHÔNG bịa chỉ dẫn rẽ."], fill=LIGHT_RED, stroke=RED, title_size=10.5, line_size=9.6)
    s += arrow(273, 220, 273, 256, "Fail", RED, "arrRed", lx=295, ly=241, font_size=9)
    save_svg("fig3_8_nav_gps_pipeline", s)

    # 10. BLE Packet Format
    s = svg_header(1000, 420, "CẤU TRÚC GÓI TIN DẪN ĐƯỜNG BLE (NAVPACKET) THEO TỪNG BYTE", "Khớp tuyệt đối firmware/src/navigation.rs (Little-Endian, tổng cơ sở 20 byte + phần mở rộng)")
    fields = [
        (0, 1, "ver=1", "B0", BLUE, LIGHT_BLUE),
        (1, 1, "flags", "B1", AMBER, LIGHT_AMBER),
        (2, 1, "maneuver", "B2", TEAL, LIGHT_TEAL),
        (3, 1, "limit", "B3", TEAL, LIGHT_TEAL),
        (4, 4, "session (u32 LE)", "B4..7", NAVY, LIGHT_GRAY),
        (8, 4, "sequence (u32 LE)", "B8..11", NAVY, LIGHT_GRAY),
        (12, 4, "meters (u32 LE)", "B12..15", EMERALD, LIGHT_TEAL),
        (16, 2, "speed×10", "B16..17", BLUE, LIGHT_BLUE),
        (18, 2, "excess", "B18..19", RED, LIGHT_RED),
    ]
    x0, total_w = 40, 920
    unit = total_w / 20.0
    for off, size, name, rng, col, bg in fields:
        fx = x0 + off * unit
        fw = size * unit - 2
        s += "\n  " + box(fx, 92, fw, 64, rng, [name], fill=bg, stroke=col, header_h=22, title_size=9.5, line_size=9.0)
    # Bit flags row
    s += f'\n  <text x="500" y="182" text-anchor="middle" font-family="{FONT}" font-size="11" font-weight="bold" fill="{NAVY}">Chi tiết byte B1 (flags) — Đã hiệu chỉnh đúng theo navigation.rs:1–8</text>'
    bits = [
        ("bit 7", "LIMIT", "0x80"), ("bit 6", "HAZARD", "0x40"), ("bit 5", "CAMERA", "0x20"), ("bit 4", "FROM_PHONE", "0x10"),
        ("bit 3", "DEMO", "0x08"), ("bit 2", "WARNING", "0x04"), ("bit 1", "SPEED", "0x02"), ("bit 0", "GUIDANCE", "0x01"),
    ]
    bw = total_w / 8.0
    for i, (b, nm, hx) in enumerate(bits):
        fl = LIGHT_RED if nm == "DEMO" else (LIGHT_AMBER if nm in ("CAMERA", "HAZARD") else CARD)
        st = RED if nm == "DEMO" else SLATE
        s += "\n  " + box(x0 + i * bw, 194, bw - 4, 52, f"{b} ({hx})", [nm], fill=fl, stroke=st, sw=1.2, title_size=9.5, line_size=9.5)
    # Extensions
    s += f'\n  <text x="500" y="278" text-anchor="middle" font-family="{FONT}" font-size="11" font-weight="bold" fill="{NAVY}">Các phần mở rộng nối tiếp sau 20 byte cơ sở (khi ATT MTU cho phép)</text>'
    exts = [
        (40, 300, 82, "RouteShape (1 + 4N byte)", ["N ≤ 16 điểm (right, forward)", "Đơn vị: 0,5 m (half-meter)"], TEAL, LIGHT_TEAL),
        (360, 290, 82, "MapPose (7 byte)", ["patch_id (1B) · x, y (1/64 px, u16 LE)", "heading (1/65536 vòng, u16 LE)"], BLUE, LIGHT_BLUE),
        (670, 290, 82, "SignDetail Trailer (5 byte)", ["[0x57, 0x53, kind≤22, dist_u16 LE]", "Chỉ nhận khi CAMERA|HAZARD bật"], AMBER, LIGHT_AMBER),
    ]
    for x, w, h, t, lns, col, bg in exts:
        s += "\n  " + box(x, 294, w, h, t, lns, fill=bg, stroke=col, header_h=24, title_size=10.5, line_size=9.5)
    s += arrow(340, 335, 360, 335, color=SLATE)
    s += arrow(650, 335, 670, 335, color=SLATE)
    s += f'\n  <text x="500" y="401" text-anchor="middle" font-family="{FONT}" font-size="10" fill="{RED}">Ghi chú đính chính: Báo cáo gốc nhầm DEMO là bit 4; mã nguồn thực tế xác nhận DEMO = bit 3 (0x08), FROM_PHONE = bit 4 (0x10).</text>'
    save_svg("fig3_9_packet_format", s)

    # 11. ESP32 Map & Graphics Pipeline
    s = svg_header(1000, 380, "SƠ ĐỒ XỬ LÝ BẢN ĐỒ & ỐNG DẪN ĐỒ HỌA PING-PONG DMA (ESP32-S3)", "Tận dụng 2 nhân Xtensa LX7 và 8 MB Octal PSRAM để chồng lấp thời gian dựng hình và truyền SPI")
    s += box(36, 98, 175, 110, "BLE MAP (9e4d0007)", ["Mảnh 448×448 nén zlib", "Cấp phát bộ đệm", "trong Octal PSRAM"], fill=LIGHT_AMBER, stroke=AMBER, header_h=25, line_size=9.6)
    s += box(246, 98, 175, 110, "Giải nén (map.rs)", ["miniz_oxide inflate", "Kiểm tra CRC / id", "Báo TAPS 0x51"], fill=LIGHT_BLUE, stroke=BLUE, header_h=25, line_size=9.6)
    s += box(456, 98, 210, 110, "Dựng hình (portrait.rs)", ["Chiếu phối cảnh 3D", "Biến đổi quay/tịnh tiến", "dirty_rows (RGB565)"], fill=LIGHT_TEAL, stroke=TEAL, header_h=25, line_size=9.6)
    s += box(702, 98, 260, 110, "Luồng lcd-dma (Core riêng)", ["SPI2 40 MHz · Mode 3", "Buffer DMA tĩnh 16 KB (SRAM)", "Đẩy dải dòng [first..last]"], fill=LIGHT_GRAY, stroke=NAVY, header_h=25, line_size=9.6)
    s += arrow(211, 153, 246, 153, color=AMBER, marker="arrAmber")
    s += arrow(421, 153, 456, 153, color=BLUE, marker="arrBlue")
    s += arrow(666, 153, 702, 153, "Frame N", TEAL, "arrTeal", ly=145, font_size=9.5)
    s += arrow(832, 208, 560, 208, "recycle_tx (hoàn trả buffer)", NAVY, "arr", lx=696, ly=230, dashed=True, font_size=9.5)
    # Timeline bar
    s += f'\n  <text x="500" y="274" text-anchor="middle" font-family="{FONT}" font-size="11.5" font-weight="bold" fill="{NAVY}">Chồng lấp thời gian (Pipelining) giữa CPU dựng hình và bộ điều khiển SPI DMA</text>'
    s += box(110, 290, 240, 28, "CPU: Render Khung N", (), fill=LIGHT_TEAL, stroke=TEAL, title_size=10)
    s += box(350, 290, 240, 28, "CPU: Render Khung N+1", (), fill=LIGHT_TEAL, stroke=TEAL, title_size=10)
    s += box(590, 290, 240, 28, "CPU: Render Khung N+2", (), fill=LIGHT_TEAL, stroke=TEAL, title_size=10)
    s += box(350, 326, 240, 28, "SPI DMA: Truyền Khung N", (), fill=LIGHT_AMBER, stroke=AMBER, title_size=10)
    s += box(590, 326, 240, 28, "SPI DMA: Truyền Khung N+1", (), fill=LIGHT_AMBER, stroke=AMBER, title_size=10)
    save_svg("fig3_10_esp32_map_render", s)

    # 12. Touch, Rain Lock & DoubleTapWake
    s = svg_header(1000, 420, "SƠ ĐỒ XỬ LÝ CẢM ỨNG AXS5106L, KHÓA MƯA & DOUBLE-TAP WAKE", "Dựa trên firmware/src/main.rs (touch-lcd147) và firmware/src/touch.rs")
    s += box(40, 120, 160, 68, "Đọc I2C0 (0x63)", ["Thanh ghi 0x01 (14 B)", "Tự đổi Split/Repeated", "khi lỗi NACK"], fill=LIGHT_BLUE, stroke=BLUE, title_size=10.5, line_size=9.2)
    s += diamond(295, 154, 65, 42, ["Đang ngủ", "IS_SLEEPING?"])
    s += box(415, 92, 225, 68, "Chế độ Ngủ (42 ms / 10 ms)", ["Bỏ qua vuốt · Tăng tốc 10 ms", "sau chạm 1 để bắt chạm 2"], fill=LIGHT_GRAY, stroke=SLATE, title_size=10.5, line_size=9.2)
    s += diamond(735, 126, 78, 44, ["40–650 ms &", "d ≤ 76 px?"])
    s += box(855, 96, 110, 60, "LcdJob::Wake", ["SLPOUT+DISPON", "Fade BL mượt"], fill=LIGHT_TEAL, stroke=EMERALD, title_size=10, line_size=9.0)
    s += diamond(460, 266, 68, 42, ["Rain Lock", "hoặc Passkey?"])
    s += box(40, 240, 225, 62, "Khóa cảm ứng mưa", ["Chặn mọi chạm/vuốt giả", "Chỉ giữ nút mở khóa"], fill=LIGHT_AMBER, stroke=AMBER, title_size=10.5, line_size=9.4)
    s += box(620, 236, 335, 108, "Nhận diện cử chỉ (Swipes, không gian 240×240)", ["• Vuốt trái/phải (≥ 45 px): Chuyển 3 lái / 3 tiện ích", "• Vuốt lên/xuống: Mở/đóng Bảng ĐK 4 trang", "• Chạm nhanh (≤ 14 px): Đổi mặt đồng hồ / thời tiết", "• Phản hồi TAPS 0x40..0x44 về Android"], fill=LIGHT_BLUE, stroke=NAVY, header_h=24, title_size=10.2, line_size=9.5)
    s += arrow(200, 154, 230, 154, color=BLUE, marker="arrBlue")
    s += arrow(360, 134, 415, 126, "Có", SLATE, "arr", lx=386, ly=118)
    s += arrow(640, 126, 657, 126, color=SLATE)
    s += arrow(813, 126, 855, 126, "Có", EMERALD, "arrTeal", lx=833, ly=118)
    s += arrow(295, 196, 392, 266, "Không", TEAL, "arrTeal", lx=326, ly=245)
    s += arrow(392, 266, 265, 266, "Có", AMBER, "arrAmber", lx=328, ly=258)
    s += arrow(528, 266, 620, 266, "Không", NAVY, "arr", lx=574, ly=258)
    s += f'<text x="500" y="388" text-anchor="middle" font-family="{FONT}" font-size="10.5" fill="{MUTED}">Sau khi tỉnh dậy từ SLPIN, hệ thống kích hoạt khóa chống chạm nhầm 450 ms trước khi nhận cử chỉ thường.</text>'
    save_svg("fig3_11_reconnect_touch", s)


if __name__ == "__main__":
    make_all()
