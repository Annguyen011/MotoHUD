#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Exact 1:1 VKU Graduation Thesis form builder (DOCX) matching the reference PDF template:
- Margins: Left 3.5 cm, Right 2.0 cm, Top 2.5 cm, Bottom 2.5 cm (A4)
- Typography: Times New Roman 13 pt, 1.5 line spacing, 1.27 cm first-line indent, justified
- Page 1: Outer cover with steel-blue border (#2B6CA3), faculty name with underlined 2nd line, VKU logo, bold labels / italic values
- Page 2: Inner cover (identical, no border)
- Section 3 (Front Matter, Roman i, ii, ...): header w/ bottom rule, footer w/ top rule + left italic 'Nguyễn Văn An - 21CE1' + right italic Roman page number
  * LỜI CAM ĐOAN, LỜI CẢM ƠN, NHẬN XÉT GVHD, MỤC LỤC (includes front matter + H1 + H2 + H3 + Refs/App!), DANH MỤC TỪ VIẾT TẮT (clean borderless 2-col!), DANH MỤC BẢNG BIỂU, DANH MỤC HÌNH ẢNH
- Section 4 (Main Body, Arabic 1, 2, ...): LỜI MỞ ĐẦU → CHƯƠNG 1..4 → KẾT LUẬN VÀ HƯỚNG PHÁT TRIỂN
- Section 5 (Back Matter, continuing Roman numerals, bottom-right upright, no footer rule/name — exact match to reference PDF p.64-67):
  * TÀI LIỆU THAM KHẢO, PHỤ LỤC (incl. grouped System Specifications Table matching p.67!)
"""
import html
import json
import re
import shutil
import struct
import zipfile
from pathlib import Path
import sys

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

import report_data as rd
import ch1, ch2, ch3, ch4
import humanize as hz

DIAG_DIR = HERE.parent / "03_so_do_va_hinh_anh" / "png"
OUT_DOCX = HERE.parent / "01_bao_cao_chinh" / "MotoHUD_BaoCao_HocThuat.docx"
MAIN_DOCX = HERE.parent.parent / "Bao_cao_do_an_tot_nghiep_MotoHUD_VN.docx"

FONT_BODY = "Times New Roman"
FONT_MONO = "DejaVu Sans Mono"
PAGE_W = 11906  # A4 21.0 cm
PAGE_H = 16838  # A4 29.7 cm
M_TOP = 1417    # 2.5 cm
M_BOTTOM = 1417 # 2.5 cm
M_LEFT = 1984   # 3.5 cm (VKU binding margin)
M_RIGHT = 1134  # 2.0 cm
CONTENT_W = PAGE_W - M_LEFT - M_RIGHT  # 8788 twips (~15.5 cm)
CONTENT_W_EMU = CONTENT_W * 635
SHORT_TITLE = "Nghiên cứu và phát triển hệ thống hiển thị dẫn đường xe máy thông minh MotoHUD trên nền tảng ESP32-S3 và Android qua Bluetooth Low Energy"
FOOTER_LEFT = f"{rd.META['student']} - {rd.META['class_name']}"


def esc(s: str) -> str:
    return html.escape(str(s), quote=True)


def png_size(path: Path):
    data = path.read_bytes()
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        return (1000, 500)
    return struct.unpack(">II", data[16:24])


def renumber_block(b, old_ch, new_ch):
    nb = dict(b)
    if old_ch == new_ch:
        return nb
    def swap(txt):
        txt = re.sub(rf"\b(Bảng|Hình)\s+{old_ch}\.", rf"\1 {new_ch}.", txt)
        txt = re.sub(rf"^({old_ch})\.(\d)", rf"{new_ch}.\2", txt)
        txt = re.sub(rf"\(({old_ch})\.(\d+)\)", rf"({new_ch}.\2)", txt)
        txt = txt.replace(f"Chương {old_ch}", f"Chương {new_ch}")
        txt = txt.replace(f"CHƯƠNG {old_ch}", f"CHƯƠNG {new_ch}")
        return txt
    for k in ("text", "caption", "label", "desc"):
        if k in nb and isinstance(nb[k], str):
            nb[k] = swap(nb[k])
    return nb


def assemble_sections():
    intro = []
    for b in ch1.BLOCKS:
        if b["type"] == "h1":
            continue
        nb = dict(b)
        if nb["type"] == "h2":
            for i in range(1, 9):
                nb["text"] = nb["text"].replace(f"1.{i}.", f"{i}.")
        if isinstance(nb.get("caption"), str):
            nb["caption"] = nb["caption"].replace("Bảng 1.", "Bảng MĐ.")
        intro.append(nb)

    c1 = [{"type": "h1", "text": "CHƯƠNG 1: CƠ SỞ LÝ THUYẾT"}]
    for b in ch2.BLOCKS[1:]:
        c1.append(renumber_block(b, 2, 1))

    c2 = [{"type": "h1", "text": "CHƯƠNG 2: PHÂN TÍCH VÀ THIẾT KẾ HỆ THỐNG"}]
    for b in ch3.BLOCKS[1:]:
        c2.append(renumber_block(b, 3, 2))

    c3 = [
        {"type": "h1", "text": "CHƯƠNG 3: TRIỂN KHAI HỆ THỐNG VÀ THỰC NGHIỆM"},
        {"type": "p", "text": "Chương này trình bày cấu trúc mã nguồn thực tế (commit 9566854), danh mục phần cứng và công cụ phát triển, cách triển khai firmware Rust trên ESP-IDF v5.5.3 và ứng dụng Android Java SDK (API 26–34), cùng quy trình kiểm thử và nạp USB an toàn."},
        {"type": "h2", "text": "3.1. Chuẩn bị phần cứng và môi trường phát triển"},
        {"type": "table", "caption": "Bảng 3.1: Danh sách thiết bị phần cứng và công cụ phát triển",
         "headers": ["Hạng mục", "Thiết bị / Công cụ", "Thông số / Phiên bản", "Vai trò"],
         "rows": [
             ["Phần cứng nhúng", "Waveshare ESP32-S3-Touch-LCD-1.47", "ESP32-S3R8 240 MHz, 16 MB Flash, 8 MB PSRAM, IPS 172×320, AXS5106L", "Thiết bị HUD gắn ghi-đông xe máy"],
             ["Lưu trữ ngoài", "Thẻ nhớ MicroSD", "FAT32 ≤ 128 GB (không tự format)", "Hộp đen ODO, CSV, ảnh BMP & ảnh nền"],
             ["Thiết bị di động", "Smartphone Android", "Android 8.0–15 (minSdk 26, targetSdk 34)", "GPS, định tuyến, bản đồ & BLE Central"],
             ["Toolchain ESP", "Rust (esp) + ESP-IDF v5.5.3", "esp-idf-svc 0.54.2, esp32-nimble 0.14.0, mipidsi 0.10", "Biên dịch firmware release & host tests"],
             ["Toolchain Android", "OpenJDK 21 + Android SDK 34", "Build-Tools 34, R8 8.10.24, Conscrypt 2.10.0 AAR", "Đóng gói APK ký số & Java host tests"],
             ["Tự động hóa", "dev.sh, flash-menu.sh, verify_apk.py", "Bash + Python 3.14 + espflash + adb", "Kiểm thử, build NVMe & nạp không xóa NVS"],
         ]},
        {"type": "h2", "text": "3.2. Triển khai firmware nhúng Rust (firmware/src/)"},
        {"type": "bullet", "text": "Quy mô: 20 tệp Rust (11.561 LOC), gồm 4 tệp HAL ESP-IDF (main.rs, bluetooth.rs, sdcard.rs, ota.rs) và 16 tệp thư viện thuần túy chạy trực tiếp kiểm thử trên máy chủ x86_64."},
        {"type": "bullet", "text": "Ống dẫn đồ họa: SPI2 Mode 3 @ 40 MHz, bộ đệm DMA tĩnh 16 KB, X-offset = 34 pixel, luồng lcd-dma tách riêng dùng sync_channel(1) và điều nhịp khung 12/16/24 ms."},
        {"type": "bullet", "text": "Thẻ nhớ MicroSD: gọi trực tiếp sys::esp_vfs_fat_sdmmc_mount() (vượt lỗi drive_path_from(0) của esp-idf-svc 0.54.2), hạ cấp 4-bit 20/10 MHz → 1-bit 20/10 MHz, POSIX VFS + DMA nội 4 KB và ghi nguyên tử stats.tmp → fsync → stats.json."},
        {"type": "bullet", "text": "Nén ảnh stack thấp và ngủ sâu: bộ nén Fixed-Huffman LZ77 RFC 1950/1951 (< 1 KB stack, 16 KB heap) tránh tràn ~150 KB của miniz_oxide::deflate; chế độ Ngủ tắt đèn nền PWM + DISPOFF/SLPIN kèm đánh thức DoubleTapWake (40–650 ms, ≤ 76 px)."},
        {"type": "h2", "text": "3.3. Triển khai ứng dụng Android MotoHUD (vn.waydial.app)"},
        {"type": "bullet", "text": "Quy mô: 32 lớp Java 8 thuần Android SDK (13.092 LOC), không phụ thuộc Google Play Services, tương thích từ Android 8.0 đến Android 15."},
        {"type": "bullet", "text": "Dẫn đường nền: NavigationService (Foreground Service, PARTIAL_WAKE_LOCK), nhịp đồng bộ 250 ms, lọc GPS ≤ 35 m và tuổi ≤ 5 s, đua tuyến Valhalla/OSRM/OSM DE và đọc TTS tiếng Việt."},
        {"type": "bullet", "text": "Bản đồ và giao diện: 3 tab chính, Hub Cài đặt 4 trang con, bản đồ OLED 4 luồng (đệm đĩa 256 tile), mảnh MapPatch 448×448 z=14 nén zlib, Thư viện ảnh SD qua BLE và Phòng Demo/SimDrive gắn cờ DEMO (bit 3 = 0x08)."},
        {"type": "bullet", "text": "Bảo mật: usesCleartextTraffic=\"false\", ghim 6 chứng chỉ gốc Mozilla (routing_roots.pem) trong routing_security.xml, Google Conscrypt 2.10.0, không xin quyền QUERY_ALL_PACKAGES."},
        {"type": "h2", "text": "3.4. Quy trình kiểm thử, biên dịch và nạp an toàn"},
        {"type": "fig", "caption": "Hình 3.1: Quy trình biên dịch, kiểm thử tự động và nạp USB an toàn (Build, Verify & Flash Pipeline)", "file": "fig3_4_build_pipeline.png"},
        {"type": "p", "text": "Các lệnh nạp USB (scripts/dev.sh esp-upload và flash-menu.sh) đều giữ nguyên phân vùng NVS (0x9000), không định dạng thẻ nhớ MicroSD và kiểm tra cổng /dev/ttyACM* trước khi ghi."},
    ]

    c4 = [{"type": "h1", "text": "CHƯƠNG 4: KẾT QUẢ VÀ THẢO LUẬN"}]
    conclusion = []
    in_concl = False
    for b in ch4.BLOCKS[1:]:
        if b["type"] == "h1" and "KẾT LUẬN" in b["text"]:
            in_concl = True
        if in_concl:
            conclusion.append(b)
        else:
            c4.append(b)

    return intro, c1, c2, c3, c4, conclusion


SPEC_TABLE_ROWS = [
    ("__GROUP__", "Phần cứng bo mạch ESP32-S3-Touch-LCD-1.47", ""),
    ("Vi điều khiển", "ESP32-S3R8 (2× Xtensa LX7 @ 240 MHz)", "512 KB SRAM nội, 8 MB Octal PSRAM (80 MHz), 16 MB Flash"),
    ("Màn hình hiển thị", "IPS 1,47\" JD9853 (172×320, RGB565)", "SPI2 Mode 3 @ 40 MHz, X-offset = 34, DMA tĩnh 16 KB"),
    ("Đèn nền & cảm ứng", "PWM 12 kHz (GPIO46) / AXS5106L (0x63)", "I2C0 400 kHz (SDA42/SCL41), RST47, INT48 Pull::Up"),
    ("Lưu trữ thẻ nhớ", "MicroSD SDMMC Slot 1 (4-bit → 1-bit)", "FAT32 ≤ 128 GB, POSIX VFS + DMA nội 4 KB, không format"),
    ("__GROUP__", "Truyền thông BLE 5.0 & Bảo mật", ""),
    ("Ngăn xếp vô tuyến", "Apache NimBLE 5.0 thuần (tắt Wi-Fi AP)", "Preferred MTU 517 B, SD chunk kẹp 244 B (1 PDU DLE)"),
    ("Bảo mật ghép đôi", "MITM + Passkey 6 số + Bonding NVS", "Lưu tối đa 8 thiết bị; các kênh ghi yêu cầu WRITE_ENC|AUTHEN"),
    ("Cập nhật OTA", "ECDSA P-256 + SHA-256 (header 104 B)", "2 khe app0/app1 4 MiB, tự rollback nếu lỗi khởi động"),
    ("__GROUP__", "Ứng dụng Android & Dịch vụ mở", ""),
    ("Nền tảng Android", "Java 8, minSdk 26, targetSdk 34", "32 lớp (13.092 LOC), Foreground Service 250 ms, TTS Việt"),
    ("Định tuyến & Bản đồ", "Valhalla / OSRM / OSM DE / OpenFreeMap", "HTTPS/TLS (Conscrypt 2.10 + 6 CA Mozilla ghim tên miền)"),
]


def r_xml(text, size_hp=26, bold=False, italic=False, color="000000", font=FONT_BODY, underline=False):
    rpr = [f'<w:rFonts w:ascii="{font}" w:hAnsi="{font}" w:cs="{font}"/>']
    if bold: rpr.append("<w:b/>")
    if italic: rpr.append("<w:i/>")
    if underline: rpr.append('<w:u w:val="single"/>')
    if color: rpr.append(f'<w:color w:val="{color}"/>')
    rpr.append(f'<w:sz w:val="{size_hp}"/><w:szCs w:val="{size_hp}"/>')
    return f'<w:r><w:rPr>{"".join(rpr)}</w:rPr><w:t xml:space="preserve">{esc(text)}</w:t></w:r>'


def p_xml(content, style=None, align="both", sb=0, sa=120, line=360, first=0, keep_next=False, pb=False):
    ppr = []
    if style: ppr.append(f'<w:pStyle w:val="{style}"/>')
    if pb: ppr.append("<w:pageBreakBefore/>")
    if keep_next: ppr.append("<w:keepNext/>")
    ppr.append(f'<w:spacing w:before="{sb}" w:after="{sa}" w:line="{line}" w:lineRule="auto"/>')
    if first: ppr.append(f'<w:ind w:firstLine="{first}"/>')
    if align: ppr.append(f'<w:jc w:val="{align}"/>')
    return f'<w:p><w:pPr>{"".join(ppr)}</w:pPr>{content}</w:p>'


def omml_xml(label, expr):
    math_run = (
        '<m:oMathPara><m:oMath>'
        f'<m:r><m:rPr><m:sty m:val="i"/></m:rPr><w:rPr><w:rFonts w:ascii="Cambria Math" w:hAnsi="Cambria Math"/><w:sz w:val="26"/></w:rPr><m:t xml:space="preserve">{esc(expr)}</m:t></m:r>'
        '</m:oMath></m:oMathPara>'
    )
    w_eq = CONTENT_W - 1050
    w_lbl = 1050
    return (
        '<w:tbl><w:tblPr>'
        f'<w:tblW w:w="{CONTENT_W}" w:type="dxa"/>'
        '<w:tblBorders><w:top w:val="none"/><w:left w:val="none"/><w:bottom w:val="none"/><w:right w:val="none"/><w:insideH w:val="none"/><w:insideV w:val="none"/></w:tblBorders>'
        '</w:tblPr>'
        f'<w:tblGrid><w:gridCol w:w="{w_eq}"/><w:gridCol w:w="{w_lbl}"/></w:tblGrid>'
        '<w:tr>'
        f'<w:tc><w:tcPr><w:tcW w:w="{w_eq}" w:type="dxa"/><w:vAlign w:val="center"/></w:tcPr><w:p><w:pPr><w:jc w:val="center"/><w:spacing w:before="60" w:after="60"/></w:pPr>{math_run}</w:p></w:tc>'
        f'<w:tc><w:tcPr><w:tcW w:w="{w_lbl}" w:type="dxa"/><w:vAlign w:val="center"/></w:tcPr><w:p><w:pPr><w:jc w:val="right"/><w:spacing w:before="60" w:after="60"/></w:pPr>{r_xml(label, size_hp=24)}</w:p></w:tc>'
        '</w:tr></w:tbl>'
    )


def classic_table_xml(headers, rows, grouped=False):
    ncols = len(headers)
    cw = CONTENT_W // ncols
    grid = "".join(f'<w:gridCol w:w="{cw}"/>' for _ in range(ncols))
    def cell(txt, bold=False, align="left", sz=22):
        return (
            f'<w:tc><w:tcPr><w:tcW w:w="{cw}" w:type="dxa"/><w:vAlign w:val="center"/></w:tcPr>'
            + p_xml(r_xml(txt, size_hp=sz, bold=bold), align=align, sb=45, sa=45, line=276)
            + '</w:tc>'
        )
    hdr = '<w:tr><w:trPr><w:tblHeader/><w:cantSplit/></w:trPr>' + "".join(cell(h, bold=True, align="center", sz=24) for h in headers) + '</w:tr>'
    body_parts = []
    for r in rows:
        if grouped and r[0] == "__GROUP__":
            body_parts.append(
                '<w:tr><w:trPr><w:cantSplit/></w:trPr>'
                + cell(r[1], bold=True, align="left", sz=23)
                + "".join(cell("", sz=22) for _ in range(ncols - 1))
                + '</w:tr>'
            )
        else:
            body_parts.append('<w:tr><w:trPr><w:cantSplit/></w:trPr>' + "".join(cell(c, sz=22) for c in r) + '</w:tr>')
    return (
        '<w:tbl><w:tblPr>'
        f'<w:tblW w:w="{CONTENT_W}" w:type="dxa"/>'
        '<w:tblBorders>'
        '<w:top w:val="single" w:sz="6" w:color="000000"/><w:bottom w:val="single" w:sz="6" w:color="000000"/>'
        '<w:left w:val="single" w:sz="6" w:color="000000"/><w:right w:val="single" w:sz="6" w:color="000000"/>'
        '<w:insideH w:val="single" w:sz="4" w:color="000000"/><w:insideV w:val="single" w:sz="4" w:color="000000"/>'
        '</w:tblBorders>'
        '<w:tblCellMar><w:top w:w="80" w:type="dxa"/><w:bottom w:w="80" w:type="dxa"/><w:left w:w="110" w:type="dxa"/><w:right w:w="110" w:type="dxa"/></w:tblCellMar>'
        '</w:tblPr>'
        f'<w:tblGrid>{grid}</w:tblGrid>{hdr}{"".join(body_parts)}</w:tbl>'
    )


def borderless_abbr_table(items):
    """Exact match to Page 7 of reference VKU PDF: clean 2-column borderless list."""
    w1, w2 = 2200, CONTENT_W - 2200
    rows = "".join(
        '<w:tr><w:trPr><w:cantSplit/></w:trPr>'
        f'<w:tc><w:tcPr><w:tcW w:w="{w1}" w:type="dxa"/></w:tcPr>{p_xml(r_xml(k, size_hp=24), align="left", sb=30, sa=30, line=276)}</w:tc>'
        f'<w:tc><w:tcPr><w:tcW w:w="{w2}" w:type="dxa"/></w:tcPr>{p_xml(r_xml(v, size_hp=24), align="left", sb=30, sa=30, line=276)}</w:tc>'
        '</w:tr>'
        for k, v in items
    )
    return (
        f'<w:tbl><w:tblPr><w:tblW w:w="{CONTENT_W}" w:type="dxa"/>'
        '<w:tblBorders><w:top w:val="none"/><w:left w:val="none"/><w:bottom w:val="none"/><w:right w:val="none"/><w:insideH w:val="none"/><w:insideV w:val="none"/></w:tblBorders>'
        f'</w:tblPr><w:tblGrid><w:gridCol w:w="{w1}"/><w:gridCol w:w="{w2}"/></w:tblGrid>{rows}</w:tbl>'
    )


def drawing_xml(rid, dpid, name, cx, cy):
    return (
        '<w:r><w:drawing><wp:inline distT="0" distB="0" distL="0" distR="0" xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing">'
        f'<wp:extent cx="{cx}" cy="{cy}"/><wp:docPr id="{dpid}" name="{esc(name)}"/>'
        '<a:graphic xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">'
        '<pic:pic xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture">'
        f'<pic:nvPicPr><pic:cNvPr id="{dpid}" name="{esc(name)}"/><pic:cNvPicPr/></pic:nvPicPr>'
        f'<pic:blipFill><a:blip r:embed="{rid}" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>'
        f'<pic:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="{cx}" cy="{cy}"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr>'
        '</pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r>'
    )


def cover_page_xml(add_media, doc_pr_box):
    """Exact Page 1 / Page 2 layout from reference VKU PDF."""
    out = []
    out.append(p_xml(r_xml("TRƯỜNG ĐẠI HỌC CÔNG NGHỆ THÔNG TIN VÀ", size_hp=26), align="center", sb=200, sa=20, line=280))
    out.append(p_xml(r_xml("TRUYỀN THÔNG VIỆT - HÀN", size_hp=26), align="center", sb=0, sa=60, line=280))
    out.append(p_xml(r_xml("KHOA KỸ THUẬT MÁY TÍNH VÀ", size_hp=26, bold=True), align="center", sb=40, sa=40, line=280))
    out.append(p_xml(r_xml("ĐIỆN TỬ", size_hp=26, bold=True, underline=True), align="center", sb=0, sa=360, line=280))
    logo = DIAG_DIR / "image1.png"
    if logo.exists():
        rid = add_media("image1.png")
        w, h = png_size(logo)
        cx = int(3.0 * 360000)
        cy = int(cx * h / max(1, w))
        out.append(p_xml(drawing_xml(rid, doc_pr_box[0], "VKU Logo", cx, cy), align="center", sb=120, sa=380))
        doc_pr_box[0] += 1
    out.append(p_xml(r_xml(rd.META["doc_type"], size_hp=44, bold=True), align="center", sb=200, sa=240, line=320))
    out.append(p_xml(r_xml(rd.META["title"], size_hp=30, bold=True), align="center", sb=60, sa=680, line=360))
    # Info block offset slightly right matching Page 1 & 2
    w_pad, w_k, w_v = 1500, 2900, 4400
    rows = [
        ("Sinh viên thực hiện:", rd.META["student"]),
        ("Mã sinh viên:", rd.META["student_id"]),
        ("Lớp:", rd.META["class_name"]),
        ("Ngành:", rd.META["major"]),
        ("Chuyên ngành:", rd.META["specialty"]),
        ("Giảng viên hướng dẫn:", rd.META["advisor"]),
    ]
    trs = "".join(
        '<w:tr>'
        f'<w:tc><w:tcPr><w:tcW w:w="{w_pad}" w:type="dxa"/></w:tcPr><w:p/></w:tc>'
        f'<w:tc><w:tcPr><w:tcW w:w="{w_k}" w:type="dxa"/></w:tcPr>{p_xml(r_xml(k, size_hp=24, bold=True), align="left", sb=65, sa=65, line=260)}</w:tc>'
        f'<w:tc><w:tcPr><w:tcW w:w="{w_v}" w:type="dxa"/></w:tcPr>{p_xml(r_xml(v, size_hp=24, italic=True), align="left", sb=65, sa=65, line=260)}</w:tc>'
        '</w:tr>'
        for k, v in rows
    )
    out.append(
        '<w:tbl><w:tblPr><w:tblW w:w="8800" w:type="dxa"/><w:jc w:val="center"/>'
        '<w:tblBorders><w:top w:val="none"/><w:left w:val="none"/><w:bottom w:val="none"/><w:right w:val="none"/><w:insideH w:val="none"/><w:insideV w:val="none"/></w:tblBorders>'
        f'</w:tblPr><w:tblGrid><w:gridCol w:w="{w_pad}"/><w:gridCol w:w="{w_k}"/><w:gridCol w:w="{w_v}"/></w:tblGrid>{trs}</w:tbl>'
    )
    out.append(p_xml(r_xml(rd.META["location_date"], size_hp=26, bold=True), align="center", sb=1500, sa=0))
    return out


def main():
    media = {}
    rid_counter = 20
    def add_media(fn):
        nonlocal rid_counter
        if fn in media: return media[fn]
        rid_counter += 1
        rid = f"rId{rid_counter}"
        media[fn] = rid
        return rid

    intro, c1, c2, c3, c4, conclusion = assemble_sections()
    doc_pr = [1]

    toc_map = {"front": {}, "h1": {}, "h2": {}, "h3": {}, "table": {}, "fig": {}, "back": {}, "roman_back_start": 10}
    tj = HERE / "toc_pages.json"
    if tj.exists():
        toc_map = json.loads(tj.read_text(encoding="utf-8"))

    def render_blocks(blocks, first_no_break=False):
        out = []
        for idx, b in enumerate(blocks):
            t = b["type"]
            if t == "h1":
                out.append(p_xml(r_xml(b["text"], size_hp=30, bold=True), style="Heading1", align="center", pb=(idx > 0 or not first_no_break), sb=80, sa=180, keep_next=True))
            elif t == "h2":
                out.append(p_xml(r_xml(b["text"], size_hp=26, bold=True), style="Heading2", align="left", sb=200, sa=100, keep_next=True))
            elif t == "h3":
                # Upright bold 13pt matching reference PDF 1.2.1 / 1.3.1
                out.append(p_xml(r_xml(b["text"], size_hp=26, bold=True), style="Heading3", align="left", sb=150, sa=80, keep_next=True))
            elif t == "p":
                out.append(p_xml(r_xml(hz.naturalize(b["text"]), size_hp=26), align="both", first=720, sa=120, line=360))
            elif t == "bullet":
                out.append(p_xml(r_xml("•  " + hz.naturalize(b["text"]), size_hp=26), align="both", first=420, sa=80, line=340))
            elif t == "note":
                out.append(p_xml(r_xml("Ghi chú: ", size_hp=24, bold=True, italic=True) + r_xml(hz.naturalize(b["text"]), size_hp=24, italic=True), align="both", first=420, sb=60, sa=110, line=312))
            elif t == "code":
                for ln in b["text"].splitlines():
                    out.append(p_xml(r_xml(ln if ln else " ", size_hp=20, font=FONT_MONO), align="left", first=360, sa=20, line=240))
            elif t == "eq":
                out.append(omml_xml(b["label"], b["text"]))
                out.append(p_xml(r_xml(hz.naturalize(b["desc"]), size_hp=24, italic=True), align="both", first=360, sb=40, sa=120, line=300))
            elif t == "table":
                out.append(p_xml(r_xml(b["caption"], size_hp=24, italic=True), style="Caption", align="center", sb=160, sa=70, keep_next=True))
                out.append(classic_table_xml(b["headers"], [[hz.naturalize(c) for c in r] for r in b["rows"]]))
                out.append(p_xml(r_xml(" "), sa=80))
            elif t == "fig":
                ip = DIAG_DIR / b["file"]
                if ip.exists():
                    rid = add_media(b["file"])
                    w, h = png_size(ip)
                    max_cx = int(CONTENT_W_EMU * 0.96)
                    max_cy = int(10.5 * 360000)
                    cx = max_cx; cy = int(cx * h / max(1, w))
                    if cy > max_cy: cy = max_cy; cx = int(cy * w / max(1, h))
                    out.append(p_xml(drawing_xml(rid, doc_pr[0], b["file"], cx, cy), align="center", sb=140, sa=60, keep_next=True))
                    doc_pr[0] += 1
                out.append(p_xml(r_xml(b["caption"], size_hp=24, italic=True), style="Caption", align="center", sb=20, sa=140))
        return out

    def dot_row_xml(label, pg, bold=False, italic=False, indent=0, sz=24, prefix_bold_italic=False):
        tab_pr = f'<w:tabs><w:tab w:val="right" w:leader="dot" w:pos="{CONTENT_W}"/></w:tabs>'
        ind_pr = f'<w:ind w:left="{indent}"/>' if indent else ""
        if prefix_bold_italic and ":" in label:
            pre, rest = label.split(":", 1)
            runs = r_xml(pre + ":", size_hp=sz, bold=True, italic=True) + r_xml(rest, size_hp=sz, bold=True)
        else:
            runs = r_xml(label, size_hp=sz, bold=bold, italic=italic)
        return (
            f'<w:p><w:pPr>{tab_pr}{ind_pr}<w:spacing w:before="0" w:after="55" w:line="276" w:lineRule="auto"/></w:pPr>'
            + runs + '<w:r><w:tab/></w:r>' + r_xml(str(pg), size_hp=sz, bold=bold or prefix_bold_italic, italic=italic) + '</w:p>'
        )

    body_all = [{"type": "h1", "text": "LỜI MỞ ĐẦU"}] + intro + c1 + c2 + c3 + c4 + conclusion
    lot_items = [b["caption"] for b in body_all if b["type"] == "table"]
    lof_items = [b["caption"] for b in body_all if b["type"] == "fig"]

    # Section 1: Cover 1 (steel-blue border)
    sec1_body = cover_page_xml(add_media, doc_pr)
    sec1_pr = (
        '<w:sectPr><w:pgSz w:w="11906" w:h="16838"/>'
        '<w:pgMar w:top="900" w:right="900" w:bottom="900" w:left="900" w:header="450" w:footer="450" w:gutter="0"/>'
        '<w:pgBorders w:offsetFrom="page">'
        '<w:top w:val="single" w:sz="24" w:space="24" w:color="2B6CA3"/>'
        '<w:left w:val="single" w:sz="24" w:space="24" w:color="2B6CA3"/>'
        '<w:bottom w:val="single" w:sz="24" w:space="24" w:color="2B6CA3"/>'
        '<w:right w:val="single" w:sz="24" w:space="24" w:color="2B6CA3"/>'
        '</w:pgBorders></w:sectPr>'
    )
    # Section 2: Cover 2 (no border)
    sec2_body = cover_page_xml(add_media, doc_pr)
    sec2_pr = (
        '<w:sectPr><w:type w:val="nextPage"/><w:pgSz w:w="11906" w:h="16838"/>'
        '<w:pgMar w:top="900" w:right="900" w:bottom="900" w:left="900" w:header="450" w:footer="450" w:gutter="0"/></w:sectPr>'
    )

    # Section 3: Front matter (Roman i, ii, ...)
    sec3_body = []
    sec3_body.append(p_xml(r_xml("LỜI CAM ĐOAN", size_hp=28, bold=True), style="Heading1", align="center", sb=40, sa=180))
    for ptxt in rd.DECLARATION_PARAS:
        sec3_body.append(p_xml(r_xml(ptxt, size_hp=26), first=720, sa=120, line=360))
    sec3_body.append(p_xml(r_xml("Đà Nẵng, ngày ...... tháng ...... năm 2026", size_hp=26, italic=True), align="right", sb=360, sa=70))
    sec3_body.append(p_xml(r_xml("Sinh viên cam đoan", size_hp=26, bold=True), align="right", sa=560))
    sec3_body.append(p_xml(r_xml(rd.META["student"], size_hp=26), align="right"))

    sec3_body.append(p_xml(r_xml("LỜI CẢM ƠN", size_hp=28, bold=True), style="Heading1", align="center", pb=True, sb=40, sa=180))
    for ptxt in rd.ACK_PARAS:
        sec3_body.append(p_xml(r_xml(ptxt, size_hp=26), first=720, sa=120, line=360))
    sec3_body.append(p_xml(r_xml("Sinh viên thực hiện,", size_hp=26, bold=True), align="right", sb=360, sa=560))
    sec3_body.append(p_xml(r_xml(rd.META["student"], size_hp=26), align="right"))

    sec3_body.append(p_xml(r_xml("NHẬN XÉT CỦA GIẢNG VIÊN HƯỚNG DẪN", size_hp=28, bold=True), style="Heading1", align="center", pb=True, sb=40, sa=200))
    for _ in range(13):
        sec3_body.append(p_xml(r_xml("." * 96, size_hp=24), align="center", sa=170))
    sec3_body.append(p_xml(r_xml("Đà Nẵng, ngày ...... tháng ...... năm 2026", size_hp=26), align="right", sb=260, sa=70))
    sec3_body.append(p_xml(r_xml("Giảng viên hướng dẫn", size_hp=26, bold=True), align="right", sa=420))

    # MỤC LỤC (exact match to Pages 5–6 of reference PDF: front matter + H1 + H2 + H3 + Refs/App!)
    sec3_body.append(p_xml(r_xml("MỤC LỤC", size_hp=28, bold=True), style="Heading1", align="center", pb=True, sb=40, sa=160))
    for fm in ("LỜI CAM ĐOAN", "LỜI CẢM ƠN", "NHẬN XÉT CỦA GIẢNG VIÊN HƯỚNG DẪN", "MỤC LỤC", "DANH MỤC TỪ VIẾT TẮT", "DANH MỤC BẢNG BIỂU", "DANH MỤC HÌNH ẢNH"):
        sec3_body.append(dot_row_xml(fm, toc_map["front"].get(fm, ""), bold=True, sz=24))
    for b in body_all:
        if b["type"] == "h1":
            sec3_body.append(dot_row_xml(b["text"], toc_map["h1"].get(b["text"], ""), bold=True, sz=24))
        elif b["type"] == "h2":
            sec3_body.append(dot_row_xml(b["text"], toc_map["h2"].get(b["text"], ""), bold=False, indent=360, sz=23))
        elif b["type"] == "h3":
            sec3_body.append(dot_row_xml(b["text"], toc_map["h3"].get(b["text"], ""), bold=False, indent=720, sz=22))
    for bm in ("TÀI LIỆU THAM KHẢO", "PHỤ LỤC"):
        sec3_body.append(dot_row_xml(bm, toc_map["back"].get(bm, ""), bold=True, sz=24))

    # DANH MỤC TỪ VIẾT TẮT (borderless 2-column list matching Page 7!)
    sec3_body.append(p_xml(r_xml("DANH MỤC TỪ VIẾT TẮT", size_hp=28, bold=True), style="Heading1", align="center", pb=True, sb=40, sa=160))
    sec3_body.append(borderless_abbr_table(rd.ABBREVIATIONS))

    # DANH MỤC BẢNG BIỂU (matching Page 8)
    sec3_body.append(p_xml(r_xml("DANH MỤC BẢNG BIỂU", size_hp=28, bold=True), style="Heading1", align="center", pb=True, sb=40, sa=140))
    for c in lot_items:
        sec3_body.append(dot_row_xml(c, toc_map["table"].get(c, ""), sz=23))

    # DANH MỤC HÌNH ẢNH (matching Page 9: bold-italic 'Hình X.Y:' + bold title + bold page)
    sec3_body.append(p_xml(r_xml("DANH MỤC HÌNH ẢNH", size_hp=28, bold=True), style="Heading1", align="center", pb=True, sb=40, sa=140))
    for c in lof_items:
        sec3_body.append(dot_row_xml(c, toc_map["fig"].get(c, ""), prefix_bold_italic=True, sz=23))

    sec3_pr = (
        '<w:sectPr><w:type w:val="nextPage"/>'
        '<w:headerReference w:type="default" r:id="rIdHdrMain"/>'
        '<w:footerReference w:type="default" r:id="rIdFtrMain"/>'
        '<w:pgNumType w:fmt="lowerRoman" w:start="1"/>'
        f'<w:pgSz w:w="{PAGE_W}" w:h="{PAGE_H}"/>'
        f'<w:pgMar w:top="{M_TOP}" w:right="{M_RIGHT}" w:bottom="{M_BOTTOM}" w:left="{M_LEFT}" w:header="567" w:footer="567" w:gutter="0"/>'
        '</w:sectPr>'
    )

    # Section 4: Main Body (Arabic 1, 2, ...)
    sec4_body = [p_xml(r_xml("LỜI MỞ ĐẦU", size_hp=30, bold=True), style="Heading1", align="center", sb=60, sa=180)]
    sec4_body.extend(render_blocks(intro, first_no_break=True))
    sec4_body.extend(render_blocks(c1))
    sec4_body.extend(render_blocks(c2))
    sec4_body.extend(render_blocks(c3))
    sec4_body.extend(render_blocks(c4))
    sec4_body.extend(render_blocks(conclusion))

    sec4_pr = (
        '<w:sectPr><w:type w:val="nextPage"/>'
        '<w:headerReference w:type="default" r:id="rIdHdrMain"/>'
        '<w:footerReference w:type="default" r:id="rIdFtrMain"/>'
        '<w:pgNumType w:fmt="decimal" w:start="1"/>'
        f'<w:pgSz w:w="{PAGE_W}" w:h="{PAGE_H}"/>'
        f'<w:pgMar w:top="{M_TOP}" w:right="{M_RIGHT}" w:bottom="{M_BOTTOM}" w:left="{M_LEFT}" w:header="567" w:footer="567" w:gutter="0"/>'
        '</w:sectPr>'
    )

    # Section 5: Back matter (TÀI LIỆU THAM KHẢO & PHỤ LỤC — continuing Roman numerals, bottom-right upright, no footer rule/name, exact match to p.64-67!)
    sec5_body = [p_xml(r_xml("TÀI LIỆU THAM KHẢO", size_hp=30, bold=True), style="Heading1", align="center", sb=60, sa=180)]
    for ref in rd.REFERENCES:
        sec5_body.append(p_xml(r_xml(ref, size_hp=24), align="both", sa=100, line=312))

    sec5_body.append(p_xml(r_xml("PHỤ LỤC", size_hp=30, bold=True), style="Heading1", align="center", pb=True, sb=60, sa=160))
    sec5_body.append(p_xml(r_xml("1. Bảng thông số kỹ thuật tổng hợp hệ thống MotoHUD", size_hp=26, bold=True), style="Heading2", align="left", sa=100))
    sec5_body.append(classic_table_xml(["Thông số", "Giá trị", "Ghi chú"], SPEC_TABLE_ROWS, grouped=True))
    sec5_body.append(p_xml(r_xml("2. Cấu hình ESP-IDF (sdkconfig.defaults) và bảng phân vùng Flash 16 MB", size_hp=26, bold=True), style="Heading2", align="left", sb=200, sa=80))
    for rel in ("firmware/sdkconfig.defaults", "firmware/partitions.csv"):
        pth = Path(rel)
        if pth.exists():
            sec5_body.append(p_xml(r_xml(f"# --- {rel} ---", size_hp=21, bold=True, font=FONT_MONO), align="left", sb=80, sa=20))
            for ln in pth.read_text(encoding="utf-8", errors="replace").splitlines():
                sec5_body.append(p_xml(r_xml(ln if ln else " ", size_hp=19, font=FONT_MONO), align="left", sa=12, line=220))
    sec5_body.append(p_xml(r_xml("3. Hướng dẫn kiểm thử, biên dịch và nạp phần mềm an toàn", size_hp=26, bold=True), style="Heading2", align="left", sb=180, sa=80))
    for ln in [
        "bash scripts/dev.sh host-tests       # Chay kiem thu Rust + Java + Python tren host",
        "bash scripts/dev.sh esp-build        # Bien dich firmware ESP32-S3 release (cache NVMe)",
        "bash scripts/dev.sh android-build    # Bien dich & kiem dinh APK Android (verify_apk.py)",
        "bash scripts/flash-menu.sh           # Menu nap USB an toan (khong xoa NVS, khong format SD)",
        "bash scripts/ble-trace.sh /dev/ttyACM0 120   # Doc log BLE 2 chieu, an thong tin nhay cam",
    ]:
        sec5_body.append(p_xml(r_xml(ln, size_hp=19, font=FONT_MONO), align="left", sa=20, line=230))

    roman_back_start = int(toc_map.get("roman_back_start", 10))
    sec5_pr = (
        '<w:sectPr><w:type w:val="nextPage"/>'
        '<w:headerReference w:type="default" r:id="rIdHdrMain"/>'
        '<w:footerReference w:type="default" r:id="rIdFtrBack"/>'
        f'<w:pgNumType w:fmt="lowerRoman" w:start="{roman_back_start}"/>'
        f'<w:pgSz w:w="{PAGE_W}" w:h="{PAGE_H}"/>'
        f'<w:pgMar w:top="{M_TOP}" w:right="{M_RIGHT}" w:bottom="{M_BOTTOM}" w:left="{M_LEFT}" w:header="567" w:footer="567" w:gutter="0"/>'
        '</w:sectPr>'
    )

    full_body = (
        "".join(sec1_body) + f"<w:p><w:pPr>{sec1_pr}</w:pPr></w:p>"
        + "".join(sec2_body) + f"<w:p><w:pPr>{sec2_pr}</w:pPr></w:p>"
        + "".join(sec3_body) + f"<w:p><w:pPr>{sec3_pr}</w:pPr></w:p>"
        + "".join(sec4_body) + f"<w:p><w:pPr>{sec4_pr}</w:pPr></w:p>"
        + "".join(sec5_body) + sec5_pr
    )

    document_xml = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" '
        'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" '
        'xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math">'
        f'<w:body>{full_body}</w:body></w:document>'
    )

    header_xml = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<w:hdr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">'
        '<w:p><w:pPr><w:pBdr><w:bottom w:val="single" w:sz="6" w:space="4" w:color="000000"/></w:pBdr>'
        '<w:spacing w:after="0" w:line="240" w:lineRule="auto"/><w:jc w:val="left"/></w:pPr>'
        + r_xml(SHORT_TITLE, size_hp=20, italic=True) + '</w:p></w:hdr>'
    )
    footer_main_xml = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<w:ftr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">'
        '<w:p><w:pPr><w:pBdr><w:top w:val="single" w:sz="6" w:space="4" w:color="000000"/></w:pBdr>'
        f'<w:tabs><w:tab w:val="right" w:pos="{CONTENT_W}"/></w:tabs><w:spacing w:before="0" w:after="0"/></w:pPr>'
        + r_xml(FOOTER_LEFT, size_hp=22, italic=True)
        + '<w:r><w:tab/></w:r>'
        + '<w:r><w:rPr><w:rFonts w:ascii="Times New Roman" w:hAnsi="Times New Roman"/><w:i/><w:sz w:val="22"/></w:rPr><w:fldSimple w:instr="PAGE"/></w:r>'
        + '</w:p></w:ftr>'
    )
    footer_back_xml = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<w:ftr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">'
        '<w:p><w:pPr><w:jc w:val="right"/><w:spacing w:before="0" w:after="0"/></w:pPr>'
        + '<w:r><w:rPr><w:rFonts w:ascii="Times New Roman" w:hAnsi="Times New Roman"/><w:sz w:val="22"/></w:rPr><w:fldSimple w:instr="PAGE"/></w:r>'
        + '</w:p></w:ftr>'
    )

    styles_xml = '''<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:style w:type="paragraph" w:default="1" w:styleId="Normal">
    <w:name w:val="Normal"/><w:rPr><w:rFonts w:ascii="Times New Roman" w:hAnsi="Times New Roman" w:cs="Times New Roman"/><w:sz w:val="26"/><w:szCs w:val="26"/></w:rPr>
  </w:style>
  <w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/><w:basedOn w:val="Normal"/><w:pPr><w:outlineLvl w:val="0"/><w:keepNext/></w:pPr><w:rPr><w:b/><w:sz w:val="30"/></w:rPr></w:style>
  <w:style w:type="paragraph" w:styleId="Heading2"><w:name w:val="heading 2"/><w:basedOn w:val="Normal"/><w:pPr><w:outlineLvl w:val="1"/><w:keepNext/></w:pPr><w:rPr><w:b/><w:sz w:val="26"/></w:rPr></w:style>
  <w:style w:type="paragraph" w:styleId="Heading3"><w:name w:val="heading 3"/><w:basedOn w:val="Normal"/><w:pPr><w:outlineLvl w:val="2"/><w:keepNext/></w:pPr><w:rPr><w:b/><w:sz w:val="26"/></w:rPr></w:style>
  <w:style w:type="paragraph" w:styleId="Caption"><w:name w:val="caption"/><w:basedOn w:val="Normal"/><w:rPr><w:i/><w:sz w:val="24"/></w:rPr></w:style>
</w:styles>'''
    settings_xml = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:settings xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:updateFields w:val="true"/></w:settings>'
    rels = [
        '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>',
        '<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/settings" Target="settings.xml"/>',
        '<Relationship Id="rIdHdrMain" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/header" Target="header1.xml"/>',
        '<Relationship Id="rIdFtrMain" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer" Target="footer1.xml"/>',
        '<Relationship Id="rIdFtrBack" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer" Target="footer2.xml"/>',
    ]
    for fn, rid in media.items():
        rels.append(f'<Relationship Id="{rid}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/{fn}"/>')
    doc_rels_xml = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">' + "".join(rels) + '</Relationships>'
    root_rels_xml = '''<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/>
</Relationships>'''
    content_types = '''<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Default Extension="png" ContentType="image/png"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
  <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
  <Override PartName="/word/settings.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.settings+xml"/>
  <Override PartName="/word/header1.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.header+xml"/>
  <Override PartName="/word/footer1.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml"/>
  <Override PartName="/word/footer2.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml"/>
  <Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/>
</Types>'''
    core_xml = f'<?xml version="1.0" encoding="UTF-8" standalone="yes"?><cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>{esc(rd.META["title"])}</dc:title><dc:creator>{esc(rd.META["student"])}</dc:creator></cp:coreProperties>'

    OUT_DOCX.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(OUT_DOCX, "w", compression=zipfile.ZIP_DEFLATED) as z:
        z.writestr("[Content_Types].xml", content_types.encode("utf-8"))
        z.writestr("_rels/.rels", root_rels_xml.encode("utf-8"))
        z.writestr("docProps/core.xml", core_xml.encode("utf-8"))
        z.writestr("word/document.xml", document_xml.encode("utf-8"))
        z.writestr("word/styles.xml", styles_xml.encode("utf-8"))
        z.writestr("word/settings.xml", settings_xml.encode("utf-8"))
        z.writestr("word/header1.xml", header_xml.encode("utf-8"))
        z.writestr("word/footer1.xml", footer_main_xml.encode("utf-8"))
        z.writestr("word/footer2.xml", footer_back_xml.encode("utf-8"))
        z.writestr("word/_rels/document.xml.rels", doc_rels_xml.encode("utf-8"))
        for fn in media:
            z.write(DIAG_DIR / fn, arcname=f"word/media/{fn}")

    shutil.copy2(OUT_DOCX, MAIN_DOCX)
    print(f"Built 1:1 VKU DOCX: {OUT_DOCX} ({OUT_DOCX.stat().st_size:,} B) | Synced -> {MAIN_DOCX}")


if __name__ == "__main__":
    main()
