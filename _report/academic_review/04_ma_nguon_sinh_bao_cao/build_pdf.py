#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Exact 1:1 VKU Graduation Thesis form builder (PDF) via rsvg-convert (Cairo/Pango/HarfBuzz)
+ computes exact Roman & Arabic page numbers for front matter, H1, H2, H3, tables, figures, and back matter
into toc_pages.json so build_docx.py matches page-for-page!
"""
import base64
import html
import json
import struct
import subprocess
import tempfile
import textwrap
from pathlib import Path
import sys

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

import report_data as rd
import build_docx as bd
import humanize as hz

DIAG_DIR = HERE.parent / "03_so_do_va_hinh_anh" / "png"
OUT_PDF = HERE.parent / "01_bao_cao_chinh" / "MotoHUD_BaoCao_HocThuat.pdf"

PW, PH = 595, 842
ML, MR, MT, MB = 99, 57, 71, 71  # 3.5cm left, 2.0cm right, 2.5cm top/bottom!
CW = PW - ML - MR  # 439 pt
FONT_SERIF = "Liberation Serif, DejaVu Serif, serif"
FONT_MONO = "DejaVu Sans Mono, monospace"
SHORT_TITLE = bd.SHORT_TITLE
FOOTER_LEFT = bd.FOOTER_LEFT


def esc(s): return html.escape(str(s), quote=True)
def png_size(p):
    d = p.read_bytes()
    return struct.unpack(">II", d[16:24]) if d[:8] == b"\x89PNG\r\n\x1a\n" else (1000, 500)
def to_roman(n):
    vals = [(1000,"m"),(900,"cm"),(500,"d"),(400,"cd"),(100,"c"),(90,"xc"),(50,"l"),(40,"xl"),(10,"x"),(9,"ix"),(5,"v"),(4,"iv"),(1,"i")]
    r = ""
    for v, s in vals:
        while n >= v: r += s; n -= v
    return r
def wrap(txt, width):
    out = []
    for raw in txt.splitlines():
        out.extend(textwrap.wrap(raw, width=width, break_long_words=True, break_on_hyphens=False) if raw.strip() else [""])
    return out


class VkuPdf:
    def __init__(self):
        self.pages = []  # (mode, svg_body): mode in ('cover','roman','arabic','back_roman')
        self.cur = []
        self.mode = "cover"
        self.y = MT
        self.cache = {}

    def flush(self):
        if self.cur:
            self.pages.append((self.mode, "\n".join(self.cur)))
            self.cur = []
        self.y = MT

    def set_mode(self, mode):
        self.flush()
        self.mode = mode

    def ensure(self, h):
        if self.y + h > PH - MB:
            self.flush()

    def cur_mode_page(self, mode):
        return sum(1 for m, _ in self.pages if m == mode) + 1

    def text(self, x, y, txt, size=11.5, font=FONT_SERIF, bold=False, italic=False, anchor="start", fill="#000000"):
        self.cur.append(
            f'<text x="{x:.1f}" y="{y:.1f}" text-anchor="{anchor}" font-family="{font}" font-size="{size}" '
            f'font-weight="{"bold" if bold else "normal"}" font-style="{"italic" if italic else "normal"}" fill="{fill}">{esc(txt)}</text>'
        )

    def para(self, txt, size=11.5, lh=17.0, indent=28, bold=False, italic=False, align="start", after=6, width=70, font=FONT_SERIF):
        for i, ln in enumerate(wrap(txt, width)):
            self.ensure(lh)
            self.y += lh
            tx = PW / 2 if align == "middle" else (PW - MR if align == "end" else ML + (indent if i == 0 else 0))
            self.text(tx, self.y, ln, size=size, font=font, bold=bold, italic=italic, anchor=align)
        self.y += after

    def cover(self, bordered=True):
        self.set_mode("cover")
        if bordered:
            self.cur.append(f'<rect x="44" y="42" width="{PW-88}" height="{PH-84}" fill="none" stroke="#2B6CA3" stroke-width="3.2"/>')
        self.y = 86
        self.para("TRƯỜNG ĐẠI HỌC CÔNG NGHỆ THÔNG TIN VÀ", size=12.0, lh=16, indent=0, align="middle", after=0, width=60)
        self.para("TRUYỀN THÔNG VIỆT - HÀN", size=12.0, lh=16, indent=0, align="middle", after=6, width=60)
        self.para("KHOA KỸ THUẬT MÁY TÍNH VÀ", size=12.0, lh=16, indent=0, bold=True, align="middle", after=2, width=60)
        self.y += 15
        self.cur.append(f'<text x="{PW/2:.1f}" y="{self.y:.1f}" text-anchor="middle" font-family="{FONT_SERIF}" font-size="12.0" font-weight="bold" text-decoration="underline" fill="#000000">ĐIỆN TỬ</text>')
        self.y += 28
        lp = DIAG_DIR / "image1.png"
        if lp.exists():
            w, h = png_size(lp)
            lw = 88; lh = lw * h / max(1, w)
            b64 = base64.b64encode(lp.read_bytes()).decode("ascii")
            self.cur.append(f'<image x="{(PW-lw)/2:.1f}" y="{self.y:.1f}" width="{lw:.1f}" height="{lh:.1f}" href="data:image/png;base64,{b64}"/>')
            self.y += lh + 34
        self.para(rd.META["doc_type"], size=21, lh=26, indent=0, bold=True, align="middle", after=18, width=36)
        self.para(rd.META["title"], size=14.0, lh=21, indent=0, bold=True, align="middle", after=46, width=44)
        for k, v in [
            ("Sinh viên thực hiện:", rd.META["student"]),
            ("Mã sinh viên:", rd.META["student_id"]),
            ("Lớp:", rd.META["class_name"]),
            ("Ngành:", rd.META["major"]),
            ("Chuyên ngành:", rd.META["specialty"]),
            ("Giảng viên hướng dẫn:", rd.META["advisor"]),
        ]:
            self.y += 20
            self.text(170, self.y, k, size=11.5, bold=True)
            self.text(312, self.y, v, size=11.5, italic=True)
        self.y = PH - 96
        self.para(rd.META["location_date"], size=12.0, lh=16, indent=0, bold=True, align="middle", after=0)
        self.flush()

    def h1(self, txt, new_page=True):
        if new_page and self.cur:
            self.flush()
        self.y += 4
        self.para(txt, size=14.0, lh=19, indent=0, bold=True, align="middle", after=10, width=50)

    def eq(self, label, expr, desc):
        self.ensure(48)
        self.y += 15
        self.text(ML + CW / 2 - 14, self.y, expr, size=11.0, italic=True, anchor="middle")
        self.text(PW - MR, self.y, label, size=10.5, anchor="end")
        self.y += 6
        self.para(desc, size=9.6, lh=13.5, indent=0, italic=True, after=6, width=82)

    def borderless_abbr(self, items):
        for k, v in items:
            lns = wrap(v, 52)
            h = max(1, len(lns)) * 14.0 + 4
            self.ensure(h)
            for li, ln in enumerate(lns):
                self.y += 14.0
                if li == 0:
                    self.text(ML, self.y, k, size=10.5)
                self.text(ML + 108, self.y, ln, size=10.5)
            self.y += 3

    def table(self, caption, headers, rows, grouped=False):
        ncols = len(headers)
        cw = CW / ncols
        cc = max(11, int(cw / 4.7))
        self.ensure(44)
        self.y += 6
        if caption:
            self.para(caption, size=10.0, lh=13.5, indent=0, italic=True, align="middle", after=5, width=76)
        def row(cells, bold=False, fs=8.0, lht=10.8, align="start"):
            wcells = [wrap(c, cc) for c in cells]
            rh = max(1, max(len(w) for w in wcells)) * lht + 8
            self.ensure(rh + 2)
            self.cur.append(f'<rect x="{ML}" y="{self.y:.1f}" width="{CW}" height="{rh:.1f}" fill="#FFFFFF" stroke="#000000" stroke-width="0.6"/>')
            for ci, lns in enumerate(wcells):
                cx = ML + ci * cw
                if ci > 0:
                    self.cur.append(f'<line x1="{cx:.1f}" y1="{self.y:.1f}" x2="{cx:.1f}" y2="{self.y+rh:.1f}" stroke="#000000" stroke-width="0.45"/>')
                for li, ln in enumerate(lns):
                    tx = cx + cw / 2 if align == "middle" else cx + 4.0
                    self.text(tx, self.y + 10.0 + li * lht, ln, size=fs, bold=bold, anchor=align)
            self.y += rh
        row(headers, bold=True, fs=8.3, lht=11.0, align="middle")
        for r in rows:
            if grouped and r[0] == "__GROUP__":
                row([r[1]] + [""] * (ncols - 1), bold=True, fs=8.2, lht=10.8)
            else:
                row(r, bold=False, fs=7.8, lht=10.4)
        self.y += 8

    def fig(self, caption, fn):
        p = DIAG_DIR / fn
        if not p.exists(): return
        w, h = png_size(p)
        dw = CW * 0.96; dh = dw * h / max(1, w)
        if dh > 240: dh = 240; dw = dh * w / max(1, h)
        self.ensure(dh + 30)
        self.y += 6
        if fn not in self.cache:
            self.cache[fn] = "data:image/png;base64," + base64.b64encode(p.read_bytes()).decode("ascii")
        self.cur.append(f'<image x="{ML+(CW-dw)/2:.1f}" y="{self.y:.1f}" width="{dw:.1f}" height="{dh:.1f}" href="{self.cache[fn]}"/>')
        self.y += dh + 5
        self.para(caption, size=9.8, lh=13.5, indent=0, italic=True, align="middle", after=8, width=78)

    def dot_row(self, label, pg, bold=False, indent=0, prefix_bi=False):
        self.ensure(15.0)
        self.y += 14.2
        max_c = max(38, 66 - int(indent / 7))
        clean = label if len(label) <= max_c else label[:max_c - 3] + "..."
        dots = "." * max(3, max_c + 5 - len(clean) - len(str(pg)))
        if prefix_bi and ":" in clean:
            pre, rest = clean.split(":", 1)
            self.cur.append(
                f'<text x="{ML+indent:.1f}" y="{self.y:.1f}" font-family="{FONT_SERIF}" font-size="9.5" fill="#000000">'
                f'<tspan font-weight="bold" font-style="italic">{esc(pre)}:</tspan>'
                f'<tspan font-weight="bold">{esc(rest)} {dots} {esc(str(pg))}</tspan></text>'
            )
        else:
            self.text(ML + indent, self.y, f"{clean} {dots} {pg}", size=9.5, bold=bold)

    def render_blocks(self, blocks, first_no_break=False, tracker=None):
        def mark(kind, key):
            if tracker is not None:
                tracker[kind][key] = str(self.cur_mode_page("arabic"))
        for i, b in enumerate(blocks):
            t = b["type"]
            if t == "h1":
                self.h1(b["text"], new_page=(i > 0 or not first_no_break))
                mark("h1", b["text"])
            elif t == "h2":
                self.ensure(34); self.y += 8
                self.para(b["text"], size=11.8, lh=16.5, indent=0, bold=True, after=4, width=64)
                mark("h2", b["text"])
            elif t == "h3":
                self.ensure(28); self.y += 6
                self.para(b["text"], size=11.5, lh=16.0, indent=0, bold=True, after=4, width=66)
                mark("h3", b["text"])
            elif t == "p": self.para(hz.naturalize(b["text"]))
            elif t == "bullet": self.para("•  " + hz.naturalize(b["text"]), indent=16, after=5, width=68)
            elif t == "note": self.para("Ghi chú: " + hz.naturalize(b["text"]), size=10.0, lh=14.0, indent=16, italic=True, after=6, width=76)
            elif t == "code":
                for ln in b["text"].splitlines():
                    self.ensure(11); self.y += 10.5
                    self.text(ML + 8, self.y, ln, size=7.4, font=FONT_MONO)
                self.y += 5
            elif t == "eq": self.eq(b["label"], b["text"], hz.naturalize(b["desc"]))
            elif t == "table":
                self.table(b["caption"], b["headers"], [[hz.naturalize(c) for c in r] for r in b["rows"]])
                mark("table", b["caption"])
            elif t == "fig":
                self.fig(b["caption"], b["file"])
                mark("fig", b["caption"])


def build_once(toc_map=None):
    intro, c1, c2, c3, c4, conclusion = bd.assemble_sections()
    body_all = [{"type": "h1", "text": "LỜI MỞ ĐẦU"}] + intro + c1 + c2 + c3 + c4 + conclusion
    lot_items = [b["caption"] for b in body_all if b["type"] == "table"]
    lof_items = [b["caption"] for b in body_all if b["type"] == "fig"]
    if toc_map is None:
        toc_map = {"front": {}, "h1": {}, "h2": {}, "h3": {}, "table": {}, "fig": {}, "back": {}, "roman_back_start": 10}
    tracker = {"front": {}, "h1": {}, "h2": {}, "h3": {}, "table": {}, "fig": {}, "back": {}, "roman_back_start": 10}

    doc = VkuPdf()
    doc.cover(bordered=True)
    doc.cover(bordered=False)

    # Front matter (Roman i, ii, ...)
    doc.set_mode("roman")
    doc.h1("LỜI CAM ĐOAN", new_page=False)
    tracker["front"]["LỜI CAM ĐOAN"] = to_roman(doc.cur_mode_page("roman"))
    for ptxt in rd.DECLARATION_PARAS: doc.para(ptxt)
    doc.y += 28
    doc.para("Đà Nẵng, ngày ...... tháng ...... năm 2026", italic=True, align="end", indent=0, after=6)
    doc.para("Sinh viên cam đoan", bold=True, align="end", indent=0, after=42)
    doc.para(rd.META["student"], align="end", indent=0)

    doc.h1("LỜI CẢM ƠN")
    tracker["front"]["LỜI CẢM ƠN"] = to_roman(doc.cur_mode_page("roman"))
    for ptxt in rd.ACK_PARAS: doc.para(ptxt)
    doc.y += 28
    doc.para("Sinh viên thực hiện,", bold=True, align="end", indent=0, after=42)
    doc.para(rd.META["student"], align="end", indent=0)

    doc.h1("NHẬN XÉT CỦA GIẢNG VIÊN HƯỚNG DẪN")
    tracker["front"]["NHẬN XÉT CỦA GIẢNG VIÊN HƯỚNG DẪN"] = to_roman(doc.cur_mode_page("roman"))
    for _ in range(13): doc.para("." * 86, size=10.5, align="middle", indent=0, after=12, width=90)
    doc.y += 20
    doc.para("Đà Nẵng, ngày ...... tháng ...... năm 2026", align="end", indent=0, after=6)
    doc.para("Giảng viên hướng dẫn", bold=True, align="end", indent=0)

    doc.h1("MỤC LỤC")
    tracker["front"]["MỤC LỤC"] = to_roman(doc.cur_mode_page("roman"))
    for fm in ("LỜI CAM ĐOAN", "LỜI CẢM ƠN", "NHẬN XÉT CỦA GIẢNG VIÊN HƯỚNG DẪN", "MỤC LỤC", "DANH MỤC TỪ VIẾT TẮT", "DANH MỤC BẢNG BIỂU", "DANH MỤC HÌNH ẢNH"):
        doc.dot_row(fm, toc_map["front"].get(fm, "i"), bold=True)
    for b in body_all:
        if b["type"] == "h1": doc.dot_row(b["text"], toc_map["h1"].get(b["text"], "1"), bold=True)
        elif b["type"] == "h2": doc.dot_row(b["text"], toc_map["h2"].get(b["text"], "1"), indent=18)
        elif b["type"] == "h3": doc.dot_row(b["text"], toc_map["h3"].get(b["text"], "1"), indent=36)
    for bm in ("TÀI LIỆU THAM KHẢO", "PHỤ LỤC"):
        doc.dot_row(bm, toc_map["back"].get(bm, "x"), bold=True)

    doc.h1("DANH MỤC TỪ VIẾT TẮT")
    tracker["front"]["DANH MỤC TỪ VIẾT TẮT"] = to_roman(doc.cur_mode_page("roman"))
    doc.borderless_abbr(rd.ABBREVIATIONS)

    doc.h1("DANH MỤC BẢNG BIỂU")
    tracker["front"]["DANH MỤC BẢNG BIỂU"] = to_roman(doc.cur_mode_page("roman"))
    for c in lot_items: doc.dot_row(c, toc_map["table"].get(c, "1"))

    doc.h1("DANH MỤC HÌNH ẢNH")
    tracker["front"]["DANH MỤC HÌNH ẢNH"] = to_roman(doc.cur_mode_page("roman"))
    for c in lof_items: doc.dot_row(c, toc_map["fig"].get(c, "1"), prefix_bi=True)

    doc.flush()
    front_roman_total = sum(1 for m, _ in doc.pages if m == "roman")
    tracker["roman_back_start"] = front_roman_total + 1

    # Main Body (Arabic 1, 2, ...)
    doc.set_mode("arabic")
    doc.h1("LỜI MỞ ĐẦU", new_page=False)
    tracker["h1"]["LỜI MỞ ĐẦU"] = "1"
    doc.render_blocks(intro, first_no_break=True, tracker=tracker)
    doc.render_blocks(c1, tracker=tracker)
    doc.render_blocks(c2, tracker=tracker)
    doc.render_blocks(c3, tracker=tracker)
    doc.render_blocks(c4, tracker=tracker)
    doc.render_blocks(conclusion, tracker=tracker)

    # Back matter (continuing Roman numerals, exact match to reference PDF p.64-67)
    doc.set_mode("back_roman")
    doc.h1("TÀI LIỆU THAM KHẢO", new_page=False)
    tracker["back"]["TÀI LIỆU THAM KHẢO"] = to_roman(front_roman_total + doc.cur_mode_page("back_roman"))
    for ref in rd.REFERENCES:
        doc.para(ref, size=10.2, lh=14.5, indent=0, after=6, width=78)

    doc.h1("PHỤ LỤC")
    tracker["back"]["PHỤ LỤC"] = to_roman(front_roman_total + doc.cur_mode_page("back_roman"))
    doc.para("1. Bảng thông số kỹ thuật tổng hợp hệ thống MotoHUD", size=11.5, lh=16, indent=0, bold=True, after=4)
    doc.table("", ["Thông số", "Giá trị", "Ghi chú"], bd.SPEC_TABLE_ROWS, grouped=True)
    doc.para("2. Cấu hình ESP-IDF (sdkconfig.defaults) & bảng phân vùng Flash 16 MB", size=11.5, lh=16, indent=0, bold=True, after=4)
    for rel in ("firmware/sdkconfig.defaults", "firmware/partitions.csv"):
        p = Path(rel)
        if p.exists():
            doc.para(f"# --- {rel} ---", size=8.4, lh=11.5, indent=0, bold=True, font=FONT_MONO, after=2)
            for ln in p.read_text(encoding="utf-8", errors="replace").splitlines():
                doc.ensure(10.5); doc.y += 10
                doc.text(ML + 4, doc.y, ln, size=7.3, font=FONT_MONO)
            doc.y += 6
    doc.para("3. Hướng dẫn kiểm thử, biên dịch và nạp phần mềm an toàn", size=11.5, lh=16, indent=0, bold=True, after=4)
    for ln in [
        "bash scripts/dev.sh host-tests       # Kiem thu Rust + Java + Python tren host",
        "bash scripts/dev.sh esp-build        # Bien dich firmware ESP32-S3 release",
        "bash scripts/dev.sh android-build    # Bien dich & kiem dinh APK Android",
        "bash scripts/flash-menu.sh           # Menu nap USB an toan (khong xoa NVS)",
        "bash scripts/ble-trace.sh /dev/ttyACM0 120   # Doc log BLE 2 chieu",
    ]:
        doc.ensure(10.5); doc.y += 10
        doc.text(ML + 4, doc.y, ln, size=7.3, font=FONT_MONO)
    doc.flush()
    return doc, tracker


def main():
    # Two-pass convergence so TOC page numbers are 100% self-consistent
    _, t1 = build_once(None)
    doc, t2 = build_once(t1)
    (HERE / "toc_pages.json").write_text(json.dumps(t2, ensure_ascii=False, indent=2), encoding="utf-8")

    roman_i, arabic_i = 0, 0
    with tempfile.TemporaryDirectory() as tmp:
        td = Path(tmp)
        svgs = []
        hdr_lines = wrap(SHORT_TITLE, 76)[:2]
        for idx, (mode, body) in enumerate(doc.pages, 1):
            hf = ""
            if mode in ("roman", "arabic", "back_roman"):
                hy = 30
                h_txt = ""
                for ln in hdr_lines:
                    h_txt += f'<text x="{ML}" y="{hy}" font-family="{FONT_SERIF}" font-size="8.6" font-style="italic" fill="#000000">{esc(ln)}</text>'
                    hy += 10.5
                h_rule = f'<line x1="{ML}" y1="{hy - 4:.1f}" x2="{PW-MR}" y2="{hy - 4:.1f}" stroke="#000000" stroke-width="0.7"/>'
                if mode in ("roman", "arabic"):
                    if mode == "roman":
                        roman_i += 1
                        pnum = to_roman(roman_i)
                    else:
                        arabic_i += 1
                        pnum = str(arabic_i)
                    ftr = (
                        f'<line x1="{ML}" y1="{PH-46}" x2="{PW-MR}" y2="{PH-46}" stroke="#000000" stroke-width="0.7"/>'
                        f'<text x="{ML}" y="{PH-32}" font-family="{FONT_SERIF}" font-size="9.5" font-style="italic" fill="#000000">{esc(FOOTER_LEFT)}</text>'
                        f'<text x="{PW-MR}" y="{PH-32}" text-anchor="end" font-family="{FONT_SERIF}" font-size="9.5" font-style="italic" fill="#000000">{pnum}</text>'
                    )
                else:
                    roman_i += 1
                    pnum = to_roman(roman_i)
                    ftr = f'<text x="{PW-MR}" y="{PH-32}" text-anchor="end" font-family="{FONT_SERIF}" font-size="9.5" fill="#000000">{pnum}</text>'
                hf = h_txt + h_rule + ftr
            svg = f'<?xml version="1.0" encoding="UTF-8"?><svg xmlns="http://www.w3.org/2000/svg" width="{PW}pt" height="{PH}pt" viewBox="0 0 {PW} {PH}"><rect width="{PW}" height="{PH}" fill="#FFFFFF"/>{hf}{body}</svg>'
            sp = td / f"p{idx:03d}.svg"
            sp.write_text(svg, encoding="utf-8")
            svgs.append(str(sp))
        subprocess.run(["rsvg-convert", "-f", "pdf", "-o", str(OUT_PDF)] + svgs, check=True)
    print(f"Built 1:1 VKU PDF: {OUT_PDF} ({OUT_PDF.stat().st_size:,} B), {len(doc.pages)} total pages (2 covers + {t2['roman_back_start']-1} front Roman + {arabic_i} Arabic + {roman_i-(t2['roman_back_start']-1)} back Roman).")


if __name__ == "__main__":
    main()
