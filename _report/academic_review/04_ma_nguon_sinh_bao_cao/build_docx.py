#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Build _report/academic_review/MotoHUD_BaoCao_HocThuat.docx using pure Python OOXML.
Produces valid WordprocessingML with:
- Editable Word OMML equations (<m:oMathPara><m:oMath>...</m:oMath></m:oMathPara>)
- Automatic TOC / LOF / LOT fields + updateFields=true
- Embedded high-DPI PNG diagrams & preserved VKU logo/firmware renders
- Standard Vietnamese graduation thesis A4 layout (Times New Roman / Liberation Serif)
"""
import html
import struct
import zipfile
from pathlib import Path
import sys

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

import report_data as rd
import ch1, ch2, ch3, ch4

DIAG_DIR = HERE.parent / "03_so_do_va_hinh_anh" / "png"
OUT_DOCX = HERE.parent / "01_bao_cao_chinh" / "MotoHUD_BaoCao_HocThuat.docx"

FONT_BODY = "Times New Roman"
FONT_MONO = "DejaVu Sans Mono"
# A4 portrait in twips (1 cm = 567 twips)
PAGE_W = 11906
PAGE_H = 16838
M_TOP = 1134      # 2.0 cm
M_BOTTOM = 1134   # 2.0 cm
M_LEFT = 1701     # 3.0 cm
M_RIGHT = 1134    # 2.0 cm
CONTENT_W_TWIPS = PAGE_W - M_LEFT - M_RIGHT  # 9071 twips (~16.0 cm)
CONTENT_W_EMU = int(CONTENT_W_TWIPS * 635)   # 1 twip = 635 EMU


def esc(s: str) -> str:
    return html.escape(str(s), quote=True)


def png_size(path: Path):
    data = path.read_bytes()
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        return (1000, 500)
    w, h = struct.unpack(">II", data[16:24])
    return (w, h)


def run_xml(text: str, size_hp=26, bold=False, italic=False, color="000000", font=FONT_BODY):
    rpr = [f'<w:rFonts w:ascii="{font}" w:hAnsi="{font}" w:cs="{font}"/>']
    if bold:
        rpr.append("<w:b/>")
    if italic:
        rpr.append("<w:i/>")
    if color:
        rpr.append(f'<w:color w:val="{color}"/>')
    rpr.append(f'<w:sz w:val="{size_hp}"/><w:szCs w:val="{size_hp}"/>')
    return f'<w:r><w:rPr>{"".join(rpr)}</w:rPr><w:t xml:space="preserve">{esc(text)}</w:t></w:r>'


def p_xml(content: str, style=None, align="both", space_before=0, space_after=100, line=288,
          indent_first=0, keep_next=False, page_break_before=False):
    ppr = []
    if style:
        ppr.append(f'<w:pStyle w:val="{style}"/>')
    if page_break_before:
        ppr.append("<w:pageBreakBefore/>")
    if keep_next:
        ppr.append("<w:keepNext/>")
    ppr.append(f'<w:spacing w:before="{space_before}" w:after="{space_after}" w:line="{line}" w:lineRule="auto"/>')
    if indent_first:
        ppr.append(f'<w:ind w:firstLine="{indent_first}"/>')
    if align:
        ppr.append(f'<w:jc w:val="{align}"/>')
    return f'<w:p><w:pPr>{"".join(ppr)}</w:pPr>{content}</w:p>'


def field_xml(instr: str, cached: str = "Nhấp chuột phải → Update Field để cập nhật số trang"):
    return (
        f'<w:r><w:fldChar w:fldCharType="begin"/></w:r>'
        f'<w:r><w:instrText xml:space="preserve"> {esc(instr)} </w:instrText></w:r>'
        f'<w:r><w:fldChar w:fldCharType="separate"/></w:r>'
        f'{run_xml(cached, size_hp=22, italic=True, color="475569")}'
        f'<w:r><w:fldChar w:fldCharType="end"/></w:r>'
    )


def omml_equation_xml(label: str, expr: str):
    """Build a borderless 2-column table with editable OMML <m:oMathPara> on left and (label) right."""
    math_run = (
        '<m:oMathPara><m:oMath>'
        f'<m:r><m:rPr><m:sty m:val="p"/></m:rPr><w:rPr><w:rFonts w:ascii="Cambria Math" w:hAnsi="Cambria Math"/><w:sz w:val="24"/></w:rPr><m:t xml:space="preserve">{esc(expr)}</m:t></m:r>'
        '</m:oMath></m:oMathPara>'
    )
    w_eq = CONTENT_W_TWIPS - 1200
    w_lbl = 1200
    return (
        '<w:tbl>'
        '<w:tblPr>'
        f'<w:tblW w:w="{CONTENT_W_TWIPS}" w:type="dxa"/>'
        '<w:tblBorders>'
        '<w:top w:val="none"/><w:left w:val="none"/><w:bottom w:val="none"/>'
        '<w:right w:val="none"/><w:insideH w:val="none"/><w:insideV w:val="none"/>'
        '</w:tblBorders>'
        '<w:tblCellMar><w:top w:w="60" w:type="dxa"/><w:bottom w:w="60" w:type="dxa"/>'
        '<w:left w:w="80" w:type="dxa"/><w:right w:w="80" w:type="dxa"/></w:tblCellMar>'
        '</w:tblPr>'
        f'<w:tblGrid><w:gridCol w:w="{w_eq}"/><w:gridCol w:w="{w_lbl}"/></w:tblGrid>'
        '<w:tr>'
        f'<w:tc><w:tcPr><w:tcW w:w="{w_eq}" w:type="dxa"/><w:shd w:val="clear" w:fill="F8FAFC"/><w:vAlign w:val="center"/></w:tcPr>'
        f'<w:p><w:pPr><w:jc w:val="center"/><w:spacing w:before="40" w:after="40"/></w:pPr>{math_run}</w:p></w:tc>'
        f'<w:tc><w:tcPr><w:tcW w:w="{w_lbl}" w:type="dxa"/><w:shd w:val="clear" w:fill="F8FAFC"/><w:vAlign w:val="center"/></w:tcPr>'
        f'<w:p><w:pPr><w:jc w:val="right"/><w:spacing w:before="40" w:after="40"/></w:pPr>{run_xml(label, size_hp=24, bold=True, color="0F2942")}</w:p></w:tc>'
        '</w:tr></w:tbl>'
    )


def table_xml(headers, rows):
    ncols = len(headers)
    col_w = CONTENT_W_TWIPS // ncols
    grid = "".join(f'<w:gridCol w:w="{col_w}"/>' for _ in range(ncols))
    def cell(text, fill=None, bold=False, color="000000", size_hp=20):
        shd = f'<w:shd w:val="clear" w:fill="{fill}"/>' if fill else ""
        return (
            f'<w:tc><w:tcPr><w:tcW w:w="{col_w}" w:type="dxa"/>{shd}<w:vAlign w:val="center"/></w:tcPr>'
            f'{p_xml(run_xml(text, size_hp=size_hp, bold=bold, color=color), align="left", space_before=30, space_after=30, line=240)}'
            '</w:tc>'
        )
    hdr_row = (
        '<w:tr><w:trPr><w:tblHeader/><w:cantSplit/></w:trPr>'
        + "".join(cell(h, fill="0F2942", bold=True, color="FFFFFF", size_hp=20) for h in headers)
        + '</w:tr>'
    )
    body_rows = []
    for idx, r in enumerate(rows):
        bg = "F8FAFC" if idx % 2 == 1 else "FFFFFF"
        body_rows.append('<w:tr><w:trPr><w:cantSplit/></w:trPr>' + "".join(cell(c, fill=bg, size_hp=19) for c in r) + '</w:tr>')
    return (
        '<w:tbl>'
        '<w:tblPr>'
        f'<w:tblW w:w="{CONTENT_W_TWIPS}" w:type="dxa"/>'
        '<w:tblBorders>'
        '<w:top w:val="single" w:sz="8" w:color="0F2942"/>'
        '<w:bottom w:val="single" w:sz="8" w:color="0F2942"/>'
        '<w:left w:val="single" w:sz="4" w:color="CBD5E1"/>'
        '<w:right w:val="single" w:sz="4" w:color="CBD5E1"/>'
        '<w:insideH w:val="single" w:sz="4" w:color="CBD5E1"/>'
        '<w:insideV w:val="single" w:sz="4" w:color="CBD5E1"/>'
        '</w:tblBorders>'
        '<w:tblCellMar><w:top w:w="60" w:type="dxa"/><w:bottom w:w="60" w:type="dxa"/>'
        '<w:left w:w="90" w:type="dxa"/><w:right w:w="90" w:type="dxa"/></w:tblCellMar>'
        '</w:tblPr>'
        f'<w:tblGrid>{grid}</w:tblGrid>'
        + hdr_row + "".join(body_rows) +
        '</w:tbl>'
    )


def drawing_xml(rid: str, doc_pr_id: int, name: str, cx: int, cy: int):
    return (
        '<w:r><w:drawing>'
        '<wp:inline distT="0" distB="0" distL="0" distR="0" '
        'xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing">'
        f'<wp:extent cx="{cx}" cy="{cy}"/>'
        f'<wp:docPr id="{doc_pr_id}" name="{esc(name)}"/>'
        '<a:graphic xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">'
        '<a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">'
        '<pic:pic xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture">'
        f'<pic:nvPicPr><pic:cNvPr id="{doc_pr_id}" name="{esc(name)}"/><pic:cNvPicPr/></pic:nvPicPr>'
        f'<pic:blipFill><a:blip r:embed="{rid}" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>'
        f'<pic:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="{cx}" cy="{cy}"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr>'
        '</pic:pic></a:graphicData></a:graphic>'
        '</wp:inline></w:drawing></w:r>'
    )


def main():
    media = {}  # filename -> rId
    rid_counter = 2  # rId1 = styles, rId2+ = media/headers/footers
    def add_media(filename: str):
        nonlocal rid_counter
        if filename in media:
            return media[filename]
        rid_counter += 1
        rid = f"rId{rid_counter}"
        media[filename] = rid
        return rid

    all_blocks = []
    for mod in (ch1, ch2, ch3, ch4):
        all_blocks.extend(mod.BLOCKS)

    # Collect headings, tables, figures for static fallback TOC/LOT/LOF
    toc_items = []
    lot_items = []
    lof_items = []
    for b in all_blocks:
        if b["type"] == "h1":
            toc_items.append((1, b["text"]))
        elif b["type"] == "h2":
            toc_items.append((2, b["text"]))
        elif b["type"] == "table":
            lot_items.append(b["caption"])
        elif b["type"] == "fig":
            lof_items.append(b["caption"])

    body = []
    doc_pr = 1

    # --- COVER PAGE ---
    body.append(p_xml(run_xml(rd.META["university"], size_hp=26, bold=True, color="0F2942"), align="center", space_before=200, space_after=60))
    body.append(p_xml(run_xml(rd.META["faculty"], size_hp=24, bold=True, color="0F2942"), align="center", space_before=0, space_after=360))
    logo_path = DIAG_DIR / "image1.png"
    if logo_path.exists():
        rid = add_media("image1.png")
        w, h = png_size(logo_path)
        cx = int(2.6 * 360000)  # 2.6 cm
        cy = int(cx * h / max(1, w))
        body.append(p_xml(drawing_xml(rid, doc_pr, "VKU Logo", cx, cy), align="center", space_before=120, space_after=360))
        doc_pr += 1
    body.append(p_xml(run_xml(rd.META["doc_type"], size_hp=34, bold=True, color="B91C1C"), align="center", space_before=200, space_after=240))
    body.append(p_xml(run_xml(rd.META["title"], size_hp=30, bold=True, color="0F2942"), align="center", space_before=100, space_after=520, line=360))
    info_lines = [
        ("Sinh viên thực hiện:", rd.META["student"]),
        ("Mã sinh viên:", rd.META["student_id"]),
        ("Lớp:", rd.META["class_name"]),
        ("Ngành:", rd.META["major"]),
        ("Chuyên ngành:", rd.META["specialty"]),
        ("Giảng viên hướng dẫn:", rd.META["advisor"]),
    ]
    for k, v in info_lines:
        body.append(p_xml(run_xml(f"{k:<26}", size_hp=24, bold=True) + run_xml(v, size_hp=24), align="left", indent_first=1600, space_after=80))
    body.append(p_xml(run_xml(f"Phiên bản học thuật rà soát theo mã nguồn commit {rd.META['commit']}", size_hp=20, italic=True, color="475569"), align="center", space_before=480, space_after=60))
    body.append(p_xml(run_xml(rd.META["location_date"], size_hp=24, bold=True, color="0F2942"), align="center", space_before=120, space_after=0))

    # --- LỜI CAM ĐOAN (verbatim) ---
    body.append(p_xml(run_xml("LỜI CAM ĐOAN", size_hp=30, bold=True, color="0F2942"), style="Heading1", align="center", page_break_before=True, space_after=200))
    for para in rd.DECLARATION_PARAS:
        body.append(p_xml(run_xml(para), indent_first=567, space_after=140))
    body.append(p_xml(run_xml("Đà Nẵng, ngày ...... tháng ...... năm 2026", size_hp=24, italic=True), align="right", space_before=360, space_after=80))
    body.append(p_xml(run_xml("Sinh viên cam đoan", size_hp=24, bold=True), align="right", space_after=600))
    body.append(p_xml(run_xml(rd.META["student"], size_hp=24, bold=True), align="right", space_after=0))

    # --- LỜI CẢM ƠN (verbatim) ---
    body.append(p_xml(run_xml("LỜI CẢM ƠN", size_hp=30, bold=True, color="0F2942"), style="Heading1", align="center", page_break_before=True, space_after=200))
    for para in rd.ACK_PARAS:
        body.append(p_xml(run_xml(para), indent_first=567, space_after=140))
    body.append(p_xml(run_xml("Sinh viên thực hiện", size_hp=24, bold=True), align="right", space_before=360, space_after=600))
    body.append(p_xml(run_xml(rd.META["student"], size_hp=24, bold=True), align="right", space_after=0))

    # --- NHẬN XÉT GVHD ---
    body.append(p_xml(run_xml("NHẬN XÉT CỦA GIẢNG VIÊN HƯỚNG DẪN", size_hp=30, bold=True, color="0F2942"), style="Heading1", align="center", page_break_before=True, space_after=200))
    for _ in range(12):
        body.append(p_xml(run_xml("." * 96, size_hp=22, color="94A3B8"), align="center", space_after=160))
    body.append(p_xml(run_xml("Đà Nẵng, ngày ...... tháng ...... năm 2026", size_hp=24, italic=True), align="right", space_before=280, space_after=80))
    body.append(p_xml(run_xml("Giảng viên hướng dẫn", size_hp=24, bold=True), align="right", space_after=0))

    # --- AUTOMATIC TOC ---
    body.append(p_xml(run_xml("MỤC LỤC", size_hp=30, bold=True, color="0F2942"), style="Heading1", align="center", page_break_before=True, space_after=140))
    body.append(p_xml(field_xml('TOC \\o "1-3" \\h \\z \\u', "Mục lục tự động (mở bằng Microsoft Word / LibreOffice và chọn Update Field để điền số trang chính xác)"), align="left", space_after=120))
    for lvl, txt in toc_items:
        ind = 0 if lvl == 1 else 360
        body.append(p_xml(run_xml(txt, size_hp=21 if lvl == 2 else 22, bold=(lvl == 1)), align="left", indent_first=ind, space_after=40, line=240))

    # --- ABBREVIATIONS ---
    body.append(p_xml(run_xml("DANH MỤC TỪ VIẾT TẮT", size_hp=30, bold=True, color="0F2942"), style="Heading1", align="center", page_break_before=True, space_after=160))
    body.append(table_xml(["Từ viết tắt", "Giải nghĩa đầy đủ"], [[k, v] for k, v in rd.ABBREVIATIONS]))

    # --- LOF & LOT ---
    body.append(p_xml(run_xml("DANH MỤC HÌNH ẢNH", size_hp=30, bold=True, color="0F2942"), style="Heading1", align="center", page_break_before=True, space_after=120))
    body.append(p_xml(field_xml('TOC \\h \\z \\c "Hình"', "Danh mục hình ảnh tự động (Update Field để cập nhật số trang)"), align="left", space_after=100))
    for c in lof_items:
        body.append(p_xml(run_xml(c, size_hp=21), align="left", space_after=45, line=240))

    body.append(p_xml(run_xml("DANH MỤC BẢNG BIỂU", size_hp=30, bold=True, color="0F2942"), style="Heading1", align="center", page_break_before=True, space_after=120))
    body.append(p_xml(field_xml('TOC \\h \\z \\c "Bảng"', "Danh mục bảng biểu tự động (Update Field để cập nhật số trang)"), align="left", space_after=100))
    for c in lot_items:
        body.append(p_xml(run_xml(c, size_hp=21), align="left", space_after=45, line=240))

    # --- MAIN CHAPTERS ---
    for b in all_blocks:
        t = b["type"]
        if t == "h1":
            body.append(p_xml(run_xml(b["text"], size_hp=30, bold=True, color="0F2942"), style="Heading1", align="left", page_break_before=True, space_before=80, space_after=180, keep_next=True))
        elif t == "h2":
            body.append(p_xml(run_xml(b["text"], size_hp=26, bold=True, color="0F2942"), style="Heading2", align="left", space_before=220, space_after=100, keep_next=True))
        elif t == "h3":
            body.append(p_xml(run_xml(b["text"], size_hp=24, bold=True, italic=True, color="1E3A5F"), style="Heading3", align="left", space_before=160, space_after=80, keep_next=True))
        elif t == "p":
            body.append(p_xml(run_xml(b["text"], size_hp=24), align="both", indent_first=567, space_after=100, line=290))
        elif t == "bullet":
            body.append(p_xml(run_xml("•  " + b["text"], size_hp=24), align="both", indent_first=280, space_after=65, line=280))
        elif t == "note":
            body.append(p_xml(run_xml("Lưu ý: ", size_hp=22, bold=True, color="92400E") + run_xml(b["text"], size_hp=22, italic=True, color="334155"), align="both", indent_first=280, space_before=60, space_after=120, line=260))
        elif t == "code":
            for ln in b["text"].splitlines():
                body.append(p_xml(run_xml(ln if ln else " ", size_hp=19, font=FONT_MONO, color="0F172A"), align="left", indent_first=280, space_before=0, space_after=20, line=220))
        elif t == "eq":
            body.append(omml_equation_xml(b["label"], b["text"]))
            body.append(p_xml(run_xml(b["desc"], size_hp=21, italic=True, color="334155"), align="both", indent_first=280, space_before=40, space_after=120, line=250))
        elif t == "table":
            body.append(p_xml(run_xml(b["caption"], size_hp=22, bold=True, color="0F2942"), style="Caption", align="center", space_before=140, space_after=60, keep_next=True))
            body.append(table_xml(b["headers"], b["rows"]))
            body.append(p_xml(run_xml(" "), space_before=0, space_after=80))
        elif t == "fig":
            img_path = DIAG_DIR / b["file"]
            if img_path.exists():
                rid = add_media(b["file"])
                w, h = png_size(img_path)
                max_cx = int(CONTENT_W_EMU * 0.96)
                max_cy = int(10.8 * 360000)  # max ~10.8 cm height so caption fits cleanly
                cx = max_cx
                cy = int(cx * h / max(1, w))
                if cy > max_cy:
                    cy = max_cy
                    cx = int(cy * w / max(1, h))
                body.append(p_xml(drawing_xml(rid, doc_pr, b["file"], cx, cy), align="center", space_before=140, space_after=60, keep_next=True))
                doc_pr += 1
            body.append(p_xml(run_xml(b["caption"], size_hp=21, italic=True, color="0F2942"), style="Caption", align="center", space_before=20, space_after=140))

    # --- REFERENCES ---
    body.append(p_xml(run_xml("TÀI LIỆU THAM KHẢO", size_hp=30, bold=True, color="0F2942"), style="Heading1", align="center", page_break_before=True, space_after=160))
    for ref in rd.REFERENCES:
        body.append(p_xml(run_xml(ref, size_hp=21), align="both", space_after=80, line=260))

    # --- APPENDICES ---
    body.append(p_xml(run_xml("PHỤ LỤC", size_hp=30, bold=True, color="0F2942"), style="Heading1", align="center", page_break_before=True, space_after=140))
    body.append(p_xml(run_xml("Phụ lục A: Cấu hình ESP-IDF (sdkconfig.defaults) và bảng phân vùng Flash 16 MB", size_hp=24, bold=True, color="0F2942"), style="Heading2", align="left", space_after=80))
    for rel in ("firmware/sdkconfig.defaults", "firmware/partitions.csv"):
        pth = Path(rel)
        if pth.exists():
            body.append(p_xml(run_xml(f"# --- {rel} ---", size_hp=20, bold=True, font=FONT_MONO, color="0F2942"), align="left", space_before=80, space_after=20))
            for ln in pth.read_text(encoding="utf-8", errors="replace").splitlines():
                body.append(p_xml(run_xml(ln if ln else " ", size_hp=18, font=FONT_MONO, color="0F172A"), align="left", space_after=10, line=210))
    body.append(p_xml(run_xml("Phụ lục B: Lệnh kiểm thử, biên dịch và nạp an toàn", size_hp=24, bold=True, color="0F2942"), style="Heading2", align="left", space_before=180, space_after=80))
    for ln in [
        "bash scripts/dev.sh host-tests       # Chay kiem thu Rust + Java + Python tren host",
        "bash scripts/dev.sh esp-build        # Bien dich firmware ESP32-S3 release (cache NVMe)",
        "bash scripts/dev.sh android-build    # Bien dich & kiem dinh APK Android (verify_apk.py)",
        "bash scripts/flash-menu.sh           # Menu nap USB an toan (khong xoa NVS, khong format SD)",
        "bash scripts/ble-trace.sh /dev/ttyACM0 120   # Doc log BLE 2 chieu, an thong tin nhay cam",
    ]:
        body.append(p_xml(run_xml(ln, size_hp=18, font=FONT_MONO, color="0F172A"), align="left", space_after=20, line=220))

    # --- SECTION PROPERTIES (header/footer + A4 margins) ---
    hdr_rid = "rIdHeader1"
    ftr_rid = "rIdFooter1"
    sect_pr = (
        '<w:sectPr>'
        f'<w:headerReference w:type="default" r:id="{hdr_rid}"/>'
        f'<w:footerReference w:type="default" r:id="{ftr_rid}"/>'
        f'<w:pgSz w:w="{PAGE_W}" w:h="{PAGE_H}"/>'
        f'<w:pgMar w:top="{M_TOP}" w:right="{M_RIGHT}" w:bottom="{M_BOTTOM}" w:left="{M_LEFT}" w:header="567" w:footer="567" w:gutter="0"/>'
        '</w:sectPr>'
    )

    document_xml = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<w:document '
        'xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" '
        'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" '
        'xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math">'
        f'<w:body>{"".join(body)}{sect_pr}</w:body></w:document>'
    )

    header_xml = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<w:hdr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">'
        + p_xml(run_xml("Đồ án tốt nghiệp MotoHUD – ESP32-S3 & Android qua BLE", size_hp=18, italic=True, color="64748B"), align="right", space_after=0, line=220)
        + '</w:hdr>'
    )
    footer_xml = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<w:ftr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">'
        '<w:p><w:pPr><w:jc w:val="center"/></w:pPr>'
        + run_xml("Trang ", size_hp=18, color="64748B")
        + '<w:r><w:fldSimple w:instr="PAGE"/></w:r>'
        + run_xml(" / ", size_hp=18, color="64748B")
        + '<w:r><w:fldSimple w:instr="NUMPAGES"/></w:r>'
        + '</w:p></w:ftr>'
    )

    styles_xml = '''<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:style w:type="paragraph" w:default="1" w:styleId="Normal">
    <w:name w:val="Normal"/>
    <w:rPr><w:rFonts w:ascii="Times New Roman" w:hAnsi="Times New Roman" w:cs="Times New Roman"/><w:sz w:val="24"/><w:szCs w:val="24"/></w:rPr>
  </w:style>
  <w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/><w:basedOn w:val="Normal"/><w:pPr><w:outlineLvl w:val="0"/><w:keepNext/></w:pPr><w:rPr><w:b/><w:sz w:val="30"/><w:color w:val="0F2942"/></w:rPr></w:style>
  <w:style w:type="paragraph" w:styleId="Heading2"><w:name w:val="heading 2"/><w:basedOn w:val="Normal"/><w:pPr><w:outlineLvl w:val="1"/><w:keepNext/></w:pPr><w:rPr><w:b/><w:sz w:val="26"/><w:color w:val="0F2942"/></w:rPr></w:style>
  <w:style w:type="paragraph" w:styleId="Heading3"><w:name w:val="heading 3"/><w:basedOn w:val="Normal"/><w:pPr><w:outlineLvl w:val="2"/><w:keepNext/></w:pPr><w:rPr><w:b/><w:i/><w:sz w:val="24"/><w:color w:val="1E3A5F"/></w:rPr></w:style>
  <w:style w:type="paragraph" w:styleId="Caption"><w:name w:val="caption"/><w:basedOn w:val="Normal"/><w:rPr><w:i/><w:sz w:val="21"/><w:color w:val="0F2942"/></w:rPr></w:style>
</w:styles>'''

    settings_xml = '''<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:settings xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:updateFields w:val="true"/>
</w:settings>'''

    rels = [
        '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>',
        '<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/settings" Target="settings.xml"/>',
        f'<Relationship Id="{hdr_rid}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/header" Target="header1.xml"/>',
        f'<Relationship Id="{ftr_rid}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer" Target="footer1.xml"/>',
    ]
    for fn, rid in media.items():
        rels.append(f'<Relationship Id="{rid}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/{fn}"/>')

    doc_rels_xml = (
        '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
        '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
        + "".join(rels) + '</Relationships>'
    )
    root_rels_xml = '''<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/>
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
  <Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/>
</Types>'''

    core_xml = f'''<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:dcterms="http://purl.org/dc/terms/" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
  <dc:title>{esc(rd.META["title"])}</dc:title>
  <dc:creator>{esc(rd.META["student"])}</dc:creator>
  <cp:keywords>MotoHUD, ESP32-S3, BLE, NimBLE, Rust, Android, HUD, MicroSD</cp:keywords>
</cp:coreProperties>'''

    with zipfile.ZipFile(OUT_DOCX, "w", compression=zipfile.ZIP_DEFLATED) as z:
        z.writestr("[Content_Types].xml", content_types.encode("utf-8"))
        z.writestr("_rels/.rels", root_rels_xml.encode("utf-8"))
        z.writestr("docProps/core.xml", core_xml.encode("utf-8"))
        z.writestr("word/document.xml", document_xml.encode("utf-8"))
        z.writestr("word/styles.xml", styles_xml.encode("utf-8"))
        z.writestr("word/settings.xml", settings_xml.encode("utf-8"))
        z.writestr("word/header1.xml", header_xml.encode("utf-8"))
        z.writestr("word/footer1.xml", footer_xml.encode("utf-8"))
        z.writestr("word/_rels/document.xml.rels", doc_rels_xml.encode("utf-8"))
        for fn in media:
            z.write(DIAG_DIR / fn, arcname=f"word/media/{fn}")

    print(f"Built {OUT_DOCX} ({OUT_DOCX.stat().st_size:,} bytes), embedded {len(media)} images, {len(toc_items)} headings, {len(lot_items)} tables, {len(lof_items)} figures.")
    main_docx = HERE.parent.parent / "Bao_cao_do_an_tot_nghiep_MotoHUD_VN.docx"
    import shutil
    shutil.copy2(OUT_DOCX, main_docx)
    print(f"Synced main report -> {main_docx}")


if __name__ == "__main__":
    main()
