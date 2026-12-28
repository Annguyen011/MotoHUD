#!/usr/bin/env python3
"""Generate 3 new ultra-detailed vector SVG diagrams (block diagram + 2 flowcharts)
grounded directly in firmware/src/main.rs, bluetooth.rs, sdcard.rs, and NavigationService.java.
"""
import html
import subprocess
from pathlib import Path

HERE = Path(__file__).resolve().parent
SVG_DIR = HERE.parent / "03_so_do_va_hinh_anh" / "svg"
PNG_DIR = HERE.parent / "03_so_do_va_hinh_anh" / "png"
SVG_DIR.mkdir(parents=True, exist_ok=True)
PNG_DIR.mkdir(parents=True, exist_ok=True)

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


def header(w, h, title, subtitle):
    return f'''<?xml version="1.0" encoding="UTF-8"?>
<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}">
  <defs>
    <marker id="arr" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" fill="{SLATE}"/></marker>
    <marker id="arrBlue" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" fill="{BLUE}"/></marker>
    <marker id="arrTeal" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" fill="{TEAL}"/></marker>
    <marker id="arrAmber" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" fill="{AMBER}"/></marker>
    <marker id="arrRed" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" fill="{RED}"/></marker>
    <marker id="arrGreen" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse"><path d="M 0 1 L 10 5 L 0 9 z" fill="{EMERALD}"/></marker>
  </defs>
  <rect width="{w}" height="{h}" fill="{BG}"/>
  <rect x="8" y="8" width="{w-16}" height="{h-16}" rx="8" fill="{BG}" stroke="#E2E8F0" stroke-width="1.5"/>
  <text x="{w/2}" y="30" text-anchor="middle" font-family="{FONT}" font-size="16.5" font-weight="bold" fill="{NAVY}">{esc(title)}</text>
  <text x="{w/2}" y="49" text-anchor="middle" font-family="{FONT}" font-size="11.5" fill="{MUTED}">{esc(subtitle)}</text>
'''


def box(x, y, w, h, title, lines=(), fill=CARD, stroke=NAVY, rx=6, sw=1.4, ts=11.0, ls=9.3, hh=0):
    out = [f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{rx}" fill="{fill}" stroke="{stroke}" stroke-width="{sw}"/>']
    if hh > 0:
        out.append(f'<rect x="{x}" y="{y}" width="{w}" height="{hh}" rx="{rx}" fill="{stroke}"/>')
        out.append(f'<rect x="{x}" y="{y+hh-5}" width="{w}" height="5" fill="{stroke}"/>')
        out.append(f'<text x="{x+w/2}" y="{y+hh/2+4}" text-anchor="middle" font-family="{FONT}" font-size="{ts}" font-weight="bold" fill="#FFFFFF">{esc(title)}</text>')
        cy = y + hh + 15
    elif lines:
        out.append(f'<text x="{x+w/2}" y="{y+16}" text-anchor="middle" font-family="{FONT}" font-size="{ts}" font-weight="bold" fill="{NAVY}">{esc(title)}</text>')
        cy = y + 31
    else:
        out.append(f'<text x="{x+w/2}" y="{y+h/2+4}" text-anchor="middle" font-family="{FONT}" font-size="{ts}" font-weight="bold" fill="{NAVY}">{esc(title)}</text>')
        cy = y + h
    for ln in lines:
        out.append(f'<text x="{x+w/2}" y="{cy}" text-anchor="middle" font-family="{FONT}" font-size="{ls}" fill="{SLATE}">{esc(ln)}</text>')
        cy += ls + 4.2
    return "\n  ".join(out)


def diamond(cx, cy, rw, rh, lines, fill=LIGHT_AMBER, stroke=AMBER):
    pts = f"{cx},{cy-rh} {cx+rw},{cy} {cx},{cy+rh} {cx-rw},{cy}"
    out = [f'<polygon points="{pts}" fill="{fill}" stroke="{stroke}" stroke-width="1.5"/>']
    sy = cy - (len(lines) - 1) * 6.5 + 3.5
    for i, ln in enumerate(lines):
        out.append(f'<text x="{cx}" y="{sy + i*13}" text-anchor="middle" font-family="{FONT}" font-size="9.6" font-weight="bold" fill="{NAVY}">{esc(ln)}</text>')
    return "\n  ".join(out)


def oval(cx, cy, rx, ry, txt, fill=NAVY, fg="#FFFFFF", stroke=None):
    st = f' stroke="{stroke}" stroke-width="1.6"' if stroke else ""
    return (
        f'<ellipse cx="{cx}" cy="{cy}" rx="{rx}" ry="{ry}" fill="{fill}"{st}/>'
        f'<text x="{cx}" y="{cy+4}" text-anchor="middle" font-family="{FONT}" font-size="10.5" font-weight="bold" fill="{fg}">{esc(txt)}</text>'
    )


def line_arr(pts, color=SLATE, mk="arr", dashed=False, sw=1.5, label="", lx=0, ly=0, lcolor=None, fs=9.0):
    d = "M " + " L ".join(f"{x},{y}" for x, y in pts)
    dash = ' stroke-dasharray="5,3"' if dashed else ""
    out = [f'<path d="{d}" fill="none" stroke="{color}" stroke-width="{sw}"{dash} marker-end="url(#{mk})"/>']
    if label:
        out.append(f'<text x="{lx}" y="{ly}" text-anchor="middle" font-family="{FONT}" font-size="{fs}" font-weight="bold" fill="{lcolor or color}">{esc(label)}</text>')
    return "\n  ".join(out)


def save(name, svg_body):
    sp = SVG_DIR / f"{name}.svg"
    pp = PNG_DIR / f"{name}.png"
    sp.write_text(svg_body + "\n</svg>\n", encoding="utf-8")
    subprocess.run(["rsvg-convert", "-z", "2.0", "-o", str(pp), str(sp)], check=True)
    print(f"Generated {sp.name} ({sp.stat().st_size:,} B) -> {pp.name} ({pp.stat().st_size:,} B)")


def make_detailed_block_diagram():
    s = header(
        1060, 560,
        "SƠ ĐỒ KHỐI CHI TIẾT CÁC PHÂN HỆ & KÊNH IPC HỆ THỐNG MOTOHUD",
        "Đối chiếu trực tiếp Android (NavigationService, WayDialBle) và ESP32-S3 (main.rs, bluetooth.rs, sdcard.rs, ota.rs)"
    )
    # Cloud / External Inputs
    s += box(28, 74, 185, 195, "DỊCH VỤ MỞ (HTTPS/TLS)", [
        "• Valhalla (motorcycle)",
        "• OSRM / OSM DE (dự phòng)",
        "• OpenFreeMap (MVT 2.1)",
        "• Photon (tìm kiếm 150ms)",
        "• Nominatim (fallback)",
        "• Open-Meteo (thời tiết)",
        "",
        "Ghim 6 CA Mozilla",
        "Conscrypt 2.10.0",
    ], fill=LIGHT_BLUE, stroke=BLUE, hh=25, ts=9.8, ls=8.9)
    s += box(28, 290, 185, 145, "NGUỒN CẢM BIẾN ĐT", [
        "• GNSS / Fused Location",
        "  (lọc ≤ 35 m, ≤ 5.000 ms)",
        "• Speed / Bearing",
        "• MediaSession (nhạc)",
        "• Android TTS (Việt)",
        "• Trạng thái Pin ĐT",
    ], fill=LIGHT_GRAY, stroke=SLATE, hh=25, ts=9.8, ls=8.9)
    s += box(28, 456, 185, 76, "NGƯỜI LÁI XE (HMI)", [
        "Thao tác App / Chạm HUD",
        "Nghe chỉ dẫn giọng nói",
    ], fill=CARD, stroke=NAVY, hh=24, ts=9.8, ls=8.9)

    # Android Container
    s += f'<rect x="242" y="74" width="232" height="458" rx="8" fill="{LIGHT_TEAL}" stroke="{TEAL}" stroke-width="1.6"/>'
    s += f'<rect x="242" y="74" width="232" height="26" rx="8" fill="{TEAL}"/><rect x="242" y="94" width="232" height="6" fill="{TEAL}"/>'
    s += f'<text x="358" y="91" text-anchor="middle" font-family="{FONT}" font-size="10.4" font-weight="bold" fill="#FFFFFF">ANDROID APP (vn.waydial.app)</text>'
    s += box(256, 112, 204, 62, "MainActivity (UI 3 tab)", ["MapPreview · PhoneMap OLED", "HudPreviewCard · SD Gallery"], fill=BG, stroke=TEAL, sw=1.1, ts=10, ls=8.7)
    s += box(256, 186, 204, 72, "NavigationService (FGS)", ["PARTIAL_WAKE_LOCK · 250 ms", "PlaceSearch (LRU 64) · DriveApi", "DriveRoute (snapping + 3× reroute)"], fill=BG, stroke=TEAL, sw=1.1, ts=10, ls=8.6)
    s += box(256, 270, 204, 62, "MapPatch &amp; Demo/SimDrive", ["Mảnh 448×448 z=14 (1 m/px)", "Cờ DEMO = bit 3 (0x08)"], fill=BG, stroke=TEAL, sw=1.1, ts=10, ls=8.7)
    s += box(256, 344, 204, 76, "WayDialBle (GATT Client)", ["Serialized ATT Writer (10 s)", "NavPacket · Extras 1..13", "BlePolicy backoff 400ms→30s"], fill=BG, stroke=BLUE, sw=1.2, ts=10, ls=8.6)
    s += box(256, 434, 204, 80, "Bộ đệm &amp; Bảo mật", ["Disk cache 256 tile MVT", "OTA Client (.mnav ký số)", "Pictures/MotoHUD (MediaStore)"], fill=BG, stroke=SLATE, sw=1.1, ts=10, ls=8.6)

    # ESP32-S3 Container
    s += f'<rect x="536" y="74" width="322" height="458" rx="8" fill="{LIGHT_AMBER}" stroke="{NAVY}" stroke-width="1.6"/>'
    s += f'<rect x="536" y="74" width="322" height="26" rx="8" fill="{NAVY}"/><rect x="536" y="94" width="322" height="6" fill="{NAVY}"/>'
    s += f'<text x="697" y="91" text-anchor="middle" font-family="{FONT}" font-size="10.4" font-weight="bold" fill="#FFFFFF">ESP32-S3R8 (Rust · ESP-IDF v5.5.3 · FreeRTOS)</text>'

    s += box(552, 112, 290, 68, "bluetooth.rs (NimBLE 5.0 GATT Server)", ["WayDial 9e4d0001 · HLP 8a7e0001 · MITM Passkey", "MTU 517 · SD chunk ≤ 244 B (DLE) · Service Changed Guard"], fill=BG, stroke=AMBER, sw=1.2, ts=9.8, ls=8.4)
    s += box(552, 194, 140, 64, "Arc&lt;Mutex&lt;Link&gt;&gt;", ["Khóa &lt; 0,1 ms", "Trạng thái HUD,", "Nav, Custom, Sleep"], fill=LIGHT_BLUE, stroke=BLUE, sw=1.2, ts=9.5, ls=8.4)
    s += box(702, 194, 140, 64, "ota.rs + package.rs", ["SHA-256 + ECDSA P-256", "Ghi app1 (ota_1)", "Auto rollback"], fill=LIGHT_RED, stroke=RED, sw=1.2, ts=9.5, ls=8.4)

    s += box(552, 274, 140, 82, "Luồng main (render)", ["portrait.rs · screen.rs", "Nội suy shortArc()", "ThermalGuard + PWM", "Budget 12/16/24 ms"], fill=LIGHT_TEAL, stroke=TEAL, sw=1.2, ts=9.5, ls=8.4)
    s += box(702, 274, 140, 82, "Luồng lcd-dma", ["sync_channel(1)", "Frame N / recycle_tx", "LcdJob::Sleep / Wake", "DMA tĩnh 16 KB (SRAM)"], fill=LIGHT_TEAL, stroke=TEAL, sw=1.2, ts=9.5, ls=8.4)

    s += box(552, 372, 140, 74, "touch-lcd147", ["AXS5106L (0x63)", "Sleep: 42ms / 10ms", "DoubleTapWake", "Rain Lock · Swipes"], fill=BG, stroke=SLATE, sw=1.2, ts=9.5, ls=8.4)
    s += box(702, 372, 140, 74, "sd-worker (24 KB)", ["POSIX VFS + DMA 4 KB", "stats.tmp → fsync", "zlib &lt; 1 KB stack", "ODO · CSV · BMP"], fill=BG, stroke=AMBER, sw=1.2, ts=9.5, ls=8.4)

    s += box(552, 460, 290, 56, "Phân tầng Bộ nhớ Nội / Ngoài", ["SRAM 512 KB: NimBLE, stack, DMA 16 KB + 4 KB (ALWAYSINTERNAL=4KB)", "PSRAM 8 MB: 2× FB 110 KB, 2× Map 200 KB · Flash 16 MB: NVS, 2× OTA, ffat"], fill=LIGHT_GRAY, stroke=NAVY, sw=1.1, ts=9.5, ls=8.2)

    # Hardware Peripherals on Right
    s += box(888, 112, 146, 84, "FLASH 16 MB", ["nvs (0x9000, 24KB)", "app0/app1 (4 MiB)", "ffat (7,80 MiB)", "Bonding · Pro · RTC"], fill=CARD, stroke=NAVY, hh=24, ts=9.6, ls=8.3)
    s += box(888, 224, 146, 86, "LCD JD9853", ["IPS 172×320 RGB565", "SPI2 40 MHz Mode 3", "X-off 34 · GPIO38/39", "PWM 12 kHz (GPIO46)"], fill=LIGHT_TEAL, stroke=TEAL, hh=24, ts=9.6, ls=8.3)
    s += box(888, 336, 146, 78, "CẢM ỨNG", ["AXS5106L (0x63)", "I2C0 400 kHz", "SDA42 / SCL41", "RST47 / INT48"], fill=LIGHT_BLUE, stroke=BLUE, hh=24, ts=9.6, ls=8.3)
    s += box(888, 438, 146, 78, "THẺ MicroSD", ["SDMMC Slot 1 (4-bit)", "FAT32 ≤ 128 GB", "CLK16 CMD15 D0–D3", "Không tự format"], fill=LIGHT_AMBER, stroke=AMBER, hh=24, ts=9.6, ls=8.3)

    # Arrows
    s += line_arr([(213, 195), (256, 210)], BLUE, "arrBlue", label="HTTPS", lx=230, ly=188, fs=8.3)
    s += line_arr([(213, 335), (256, 232)], SLATE, "arr", label="Loc", lx=228, ly=290, fs=8.3)
    s += line_arr([(213, 494), (256, 165)], SLATE, "arr", dashed=True)
    # BLE link
    s += line_arr([(460, 365), (552, 142)], AMBER, "arrAmber", sw=2.0, label="BLE Write", lx=505, ly=235, fs=8.5)
    s += line_arr([(552, 160), (460, 392)], RED, "arrRed", sw=1.8, label="TAPS Notify", lx=506, ly=300, fs=8.2)
    # Internal ESP32 links
    s += line_arr([(622, 180), (622, 194)], BLUE, "arrBlue")
    s += line_arr([(772, 180), (772, 194)], RED, "arrRed")
    s += line_arr([(622, 258), (622, 274)], TEAL, "arrTeal")
    s += line_arr([(692, 305), (702, 305)], TEAL, "arrTeal", label="Frame", lx=697, ly=297, fs=7.5)
    s += line_arr([(702, 326), (692, 326)], NAVY, "arr", dashed=True)
    s += line_arr([(622, 372), (622, 356)], SLATE, "arr")
    s += line_arr([(842, 265), (888, 265)], TEAL, "arrTeal", label="SPI2", lx=865, ly=258, fs=8.3)
    s += line_arr([(842, 395), (888, 375)], BLUE, "arrBlue", label="I2C0", lx=865, ly=372, fs=8.3)
    s += line_arr([(842, 420), (888, 468)], AMBER, "arrAmber", label="SDMMC", lx=867, ly=456, fs=8.0)
    s += line_arr([(842, 220), (888, 155)], NAVY, "arr", label="QIO", lx=866, ly=176, fs=8.2)
    save("fig3_15_detailed_block_diagram", s)


def make_main_loop_flowchart():
    s = header(
        1020, 620,
        "LƯU ĐỒ CHI TIẾT VÒNG LẶP CHÍNH FIRMWARE ESP32-S3 (main.rs)",
        "Khởi tạo ngoại vi, chế độ Ngủ (SLPIN), đánh thức chạm 2 lần, điều chỉnh PWM nhiệt và lập lịch 12/16/24 ms"
    )
    # Row 1: Start & Init
    s += oval(510, 82, 72, 18, "BẮT ĐẦU", NAVY)
    s += box(330, 118, 360, 58, "Khởi tạo Phần cứng &amp; Tác vụ Song song", [
        "SPI2 40 MHz + DMA 16 KB · JD9853 (X-off=34) · PWM 12 kHz",
        "I2C0 400 kHz (AXS5106L) · Sinh luồng lcd-dma, touch-lcd147, sd-worker",
    ], fill=LIGHT_BLUE, stroke=BLUE, ts=10.2, ls=8.8)
    s += line_arr([(510, 100), (510, 118)], NAVY, "arr")

    # Row 2: Telemetry + Snapshot
    s += box(330, 196, 360, 48, "Đọc trạng thái dùng chung &amp; Telemetry", [
        "Lấy bản sao snapshot từ Arc&lt;Mutex&lt;Link&gt;&gt; (giữ khóa &lt; 0,1 ms)",
        "Mỗi 1 s: ghi log LCD147 alive (internal, psram, temp, fps, sd, odo)",
    ], fill=LIGHT_GRAY, stroke=SLATE, ts=10.0, ls=8.7)
    s += line_arr([(510, 176), (510, 196)], BLUE, "arrBlue")

    # Row 3: Decision sleeping?
    s += diamond(510, 290, 96, 34, ["state.sleeping", "== true ?"])
    s += line_arr([(510, 244), (510, 256)], SLATE, "arr")

    # Left branch: SLEEP
    s += box(62, 260, 265, 62, "Vào chế độ Ngủ (nếu !panel_asleep)", [
        "backlight.set_duty(0) → chờ DMA rảnh",
        "Gửi LcdJob::Sleep (DISPOFF + SLPIN)",
        "Đặt IS_SLEEPING = true, panel_asleep = true",
    ], fill=LIGHT_AMBER, stroke=AMBER, ts=9.8, ls=8.6)
    s += box(100, 346, 190, 44, "Nghỉ tiết kiệm pin", ["FreeRtos::delay_ms(80)"], fill=CARD, stroke=SLATE, ts=9.8, ls=8.8)
    s += line_arr([(414, 290), (327, 290)], AMBER, "arrAmber", label="Có", lx=370, ly=283)
    s += line_arr([(195, 322), (195, 346)], AMBER, "arrAmber")
    s += line_arr([(100, 368), (40, 368), (40, 220), (330, 220)], SLATE, "arr", dashed=True, label="Lặp", lx=52, ly=292)

    # Right branch: WAKE check
    s += diamond(765, 290, 94, 34, ["panel_asleep", "== true ?"])
    s += line_arr([(606, 290), (671, 290)], EMERALD, "arrGreen", label="Không", lx=638, ly=283)
    s += box(665, 352, 280, 52, "Đánh thức màn hình", [
        "Gửi LcdJob::Wake (SLPOUT + DISPON)",
        "Đặt panel_asleep = false, IS_SLEEPING = false",
    ], fill=LIGHT_TEAL, stroke=EMERALD, ts=9.8, ls=8.6)
    s += line_arr([(765, 324), (765, 352)], EMERALD, "arrGreen", label="Có", lx=782, ly=340)

    # Center: ThermalGuard + PWM + Render
    s += box(335, 362, 285, 52, "Cập nhật ThermalGuard &amp; PWM Fade", [
        "Giới hạn mức sáng theo nhiệt độ nội chip",
        "Tăng/giảm mượt duty LEDC (fade ~200 ms)",
    ], fill=LIGHT_BLUE, stroke=BLUE, ts=9.8, ls=8.6)
    s += line_arr([(671, 305), (478, 362)], TEAL, "arrTeal", label="Không", lx=595, ly=335)
    s += line_arr([(665, 382), (620, 382)], EMERALD, "arrGreen")

    # Render Frame
    s += box(335, 434, 285, 54, "Dựng hình 172×320 &amp; Chờ recycle_rx", [
        "portrait.rs / views.rs vẽ RGB565 vào framebuffer",
        "Tính vùng dòng thay đổi dirty_rows [first..last]",
    ], fill=LIGHT_TEAL, stroke=TEAL, ts=9.8, ls=8.6)
    s += line_arr([(478, 414), (478, 434)], BLUE, "arrBlue")

    # Send DMA
    s += box(675, 434, 270, 54, "Gửi khung sang luồng lcd-dma", [
        "frame_tx.send(LcdJob::Frame { first, last, px })",
        "Luồng DMA đẩy SPI2 40 MHz song song",
    ], fill=LIGHT_AMBER, stroke=NAVY, ts=9.8, ls=8.6)
    s += line_arr([(620, 461), (675, 461)], TEAL, "arrTeal", label="Handoff", lx=648, ly=454, fs=8.0)

    # Frame Pacing Budget
    s += box(335, 514, 610, 54, "Điều nhịp khung hình (Frame Pacing Budget)", [
        "budget = 12 ms (busy / chuyển cảnh)  |  16 ms (fading PWM)  |  24 ms (bình thường)",
        "FreeRtos::delay_ms(max(1, budget − spent))",
    ], fill=LIGHT_GRAY, stroke=NAVY, ts=10.0, ls=8.9)
    s += line_arr([(810, 488), (810, 514)], NAVY, "arr")
    s += line_arr([(335, 541), (40, 541), (40, 220)], NAVY, "arr", dashed=True, label="Chu kỳ tiếp theo", lx=165, ly=556)

    s += f'<text x="510" y="596" text-anchor="middle" font-family="{FONT}" font-size="9.6" fill="{MUTED}">Lưu ý: Tất cả thao tác I/O chặn (SPI, I2C, SDMMC, NVS) đều nằm ngoài Mutex&lt;Link&gt; để đảm bảo BLE không bao giờ bị nghẽn.</text>'
    save("fig3_16_firmware_main_flowchart", s)


def make_sd_worker_flowchart():
    s = header(
        1020, 560,
        "LƯU ĐỒ CHI TIẾT LUỒNG SD-WORKER &amp; TRUYỀN ẢNH QUA BLE (sdcard.rs)",
        "Mount 4 cấu hình SDMMC không format, POSIX VFS + DMA nội 4 KB, ghi stats.json nguyên tử và nén zlib &lt; 1 KB stack"
    )
    s += oval(155, 84, 68, 17, "sd-worker", NAVY)
    s += box(40, 118, 230, 56, "Cấp phát bộ đệm DMA nội", [
        "MALLOC_CAP_DMA | INTERNAL",
        "Kích thước 4 KB · Stack luồng 24 KB",
    ], fill=LIGHT_BLUE, stroke=BLUE, ts=9.8, ls=8.6)
    s += line_arr([(155, 101), (155, 118)], NAVY, "arr")

    s += box(40, 198, 230, 72, "Thử mount SDMMC (không format)", [
        "format_if_mount_failed = false",
        "1) 4-bit 20 MHz → 2) 4-bit 10 MHz",
        "3) 1-bit 20 MHz → 4) 1-bit 10 MHz",
    ], fill=LIGHT_AMBER, stroke=AMBER, ts=9.6, ls=8.5)
    s += line_arr([(155, 174), (155, 198)], BLUE, "arrBlue")

    s += diamond(155, 316, 86, 32, ["Mount thành", "công ?"])
    s += line_arr([(155, 270), (155, 284)], AMBER, "arrAmber")

    s += box(40, 388, 230, 54, "Ghi lỗi &amp; giãn cách thử lại", [
        "Gửi TAPS 0x62 + errno về ĐT",
        "Chờ 3 s trước khi thử mount lại",
    ], fill=LIGHT_RED, stroke=RED, ts=9.6, ls=8.5)
    s += line_arr([(155, 348), (155, 388)], RED, "arrRed", label="Không", lx=180, ly=370)
    s += line_arr([(40, 415), (22, 415), (22, 234), (40, 234)], RED, "arrRed", dashed=True)

    # Probe write
    s += box(320, 286, 230, 62, "Kiểm chứng ghi (Write Probe)", [
        "Tạo thư mục /sdcard/motohud/*",
        "Ghi probe.tmp (8.3) qua DMA 4 KB",
        "Dự phòng gốc /sdcard/probe.tmp",
    ], fill=LIGHT_TEAL, stroke=TEAL, ts=9.6, ls=8.5)
    s += line_arr([(241, 316), (320, 316)], EMERALD, "arrGreen", label="Có", lx=280, ly=308)

    # Event loop dispatch
    s += box(320, 128, 230, 108, "Vòng lặp nhận lệnh sd-worker", [
        "• Ghi stats.json (ODO / nhớt / drag)",
        "• Ghi dòng trips/trip_XXXX.csv",
        "• Extras 13 sub=1: Liệt kê ảnh",
        "• Extras 13 sub=2: Chụp màn BMP",
        "• Extras 13 sub=3: Tải ảnh qua BLE",
        "• Extras 13 sub=4: Xóa ảnh an toàn",
    ], fill=LIGHT_BLUE, stroke=NAVY, hh=24, ts=9.5, ls=8.4)
    s += line_arr([(435, 286), (435, 236)], TEAL, "arrTeal", label="Sẵn sàng", lx=468, ly=265)

    # Three right handlers
    s += box(615, 86, 360, 88, "A. Ghi nguyên tử stats.json (ODO thật)", [
        "1. Bỏ qua nếu gói tin có cờ DEMO (bit 3 = 0x08)",
        "2. Ghi JSON vào /sdcard/motohud/stats.tmp (DMA 4 KB)",
        "3. Gọi POSIX sys::fsync(fd) đảm bảo ghi xuống NAND",
        "4. Đổi tên nguyên tử stats.tmp → stats.json",
    ], fill=LIGHT_TEAL, stroke=EMERALD, hh=24, ts=9.6, ls=8.4)

    s += box(615, 198, 360, 96, "B. Chụp màn hình BMP 172×320 (~165 KB)", [
        "1. Nhận khung RGB565 hiện tại từ main.rs",
        "2. Chuyển đổi sang định dạng BMP 172×320",
        "3. Ghi POSIX VFS shots/shotXXXX.bmp (hoặc /sdcard/)",
        "4. Kiểm tra danh sách trắng is_safe_shot_name()",
    ], fill=LIGHT_AMBER, stroke=AMBER, hh=24, ts=9.6, ls=8.4)

    s += box(615, 318, 360, 128, "C. Nén zlib stack thấp &amp; gửi BLE (TAPS 0x61)", [
        "1. Đọc BMP qua POSIX DMA 4 KB (tối đa 4 MB)",
        "2. Gọi compress_zlib_low_stack() — RFC 1950/1951",
        "   • Bảng băm 4.096 mục trên HEAP (16 KB)",
        "   • Dùng &lt; 1 KB stack (tránh tràn ~150 KB cũ)",
        "3. Chia gói ≤ 244 B (1 PDU DLE, tải ảnh ≤ 238 B)",
        "4. Đẩy Notify giãn nhịp 12 ms/gói → Android giải nén",
    ], fill=LIGHT_BLUE, stroke=BLUE, hh=24, ts=9.6, ls=8.3)

    s += line_arr([(550, 148), (615, 130)], EMERALD, "arrGreen")
    s += line_arr([(550, 185), (615, 240)], AMBER, "arrAmber")
    s += line_arr([(550, 215), (615, 378)], BLUE, "arrBlue")

    s += box(320, 470, 655, 48, "Đảm bảo an toàn dữ liệu &amp; phản hồi lỗi trung thực", [
        "Mọi lỗi mở/ghi/đọc trả trực tiếp errno thực tế (TAPS 0x62) về Android để hiển thị, tuyệt đối không nuốt lỗi hay tự xóa thẻ.",
    ], fill=LIGHT_GRAY, stroke=NAVY, ts=9.6, ls=8.5)
    save("fig3_17_sd_worker_flowchart", s)


if __name__ == "__main__":
    make_detailed_block_diagram()
    make_main_loop_flowchart()
    make_sd_worker_flowchart()
