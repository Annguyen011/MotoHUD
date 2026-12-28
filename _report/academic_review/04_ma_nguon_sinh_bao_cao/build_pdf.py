#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Build _report/academic_review/MotoHUD_BaoCao_HocThuat.pdf using SVG pagination + rsvg-convert -f pdf
and a compact pure-Python PDF page combiner. Works cleanly with full Vietnamese Unicode shaping (Pango/HarfBuzz)
even in environments without LibreOffice or LaTeX.
"""
import base64
import html
import re
import struct
import subprocess
import tempfile
import textwrap
from pathlib import Path
import sys

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

import report_data as rd
import ch1, ch2, ch3, ch4

DIAG_DIR = HERE.parent / "03_so_do_va_hinh_anh" / "png"
OUT_PDF = HERE.parent / "01_bao_cao_chinh" / "MotoHUD_BaoCao_HocThuat.pdf"

# A4 in pt (1 pt = 1/72 in): 595.28 x 841.89
PW = 595
PH = 842
ML = 78    # ~2.75 cm
MR = 56    # ~2.0 cm
MT = 60
MB = 56
CW = PW - ML - MR  # 461 pt
FONT_SERIF = "Liberation Serif, DejaVu Serif, serif"
FONT_SANS = "DejaVu Sans, Liberation Sans, sans-serif"
FONT_MONO = "DejaVu Sans Mono, monospace"


def esc(s: str) -> str:
    return html.escape(str(s), quote=True)


def png_size(path: Path):
    data = path.read_bytes()
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        return (1000, 500)
    return struct.unpack(">II", data[16:24])


def wrap_lines(text: str, width_chars: int):
    out = []
    for raw in text.splitlines():
        if not raw.strip():
            out.append("")
            continue
        out.extend(textwrap.wrap(raw, width=width_chars, break_long_words=True, break_on_hyphens=False))
    return out


class PdfBuilder:
    def __init__(self):
        self.pages = []  # list of SVG body strings
        self.cur = []
        self.y = MT
        self.img_cache = {}

    def new_page(self):
        if self.cur:
            self.pages.append("\n".join(self.cur))
            self.cur = []
        self.y = MT

    def ensure(self, h: float):
        if self.y + h > PH - MB:
            self.new_page()

    def text_line(self, x, y, txt, size=10.5, font=FONT_SERIF, fill="#000000", bold=False, italic=False, anchor="start"):
        fw = "bold" if bold else "normal"
        fs = "italic" if italic else "normal"
        self.cur.append(
            f'<text x="{x:.1f}" y="{y:.1f}" text-anchor="{anchor}" font-family="{font}" '
            f'font-size="{size}" font-weight="{fw}" font-style="{fs}" fill="{fill}">{esc(txt)}</text>'
        )

    def para(self, txt, size=10.5, lh=15.0, indent=18, bold=False, italic=False, fill="#111827", align="start", after=6, font=FONT_SERIF, width_chars=82):
        lines = wrap_lines(txt, width_chars)
        for i, ln in enumerate(lines):
            self.ensure(lh)
            self.y += lh
            tx = ML + (indent if (i == 0 and align == "start") else 0)
            if align == "middle":
                tx = PW / 2
            elif align == "end":
                tx = PW - MR
            self.text_line(tx, self.y, ln, size=size, font=font, fill=fill, bold=bold, italic=italic, anchor=align)
        self.y += after

    def heading(self, txt, level=1):
        if level == 1:
            self.new_page()
            self.y += 10
            self.para(txt, size=14.5, lh=19, indent=0, bold=True, fill="#0F2942", font=FONT_SANS, after=10, width_chars=56)
            self.cur.append(f'<line x1="{ML}" y1="{self.y - 4:.1f}" x2="{PW - MR}" y2="{self.y - 4:.1f}" stroke="#0F2942" stroke-width="1.2"/>')
            self.y += 6
        elif level == 2:
            self.ensure(34)
            self.y += 8
            self.para(txt, size=12.0, lh=16, indent=0, bold=True, fill="#0F2942", font=FONT_SANS, after=5, width_chars=66)
        else:
            self.ensure(26)
            self.y += 5
            self.para(txt, size=10.8, lh=15, indent=0, bold=True, italic=True, fill="#1E3A5F", font=FONT_SANS, after=4, width_chars=74)

    def eq_box(self, label, expr, desc):
        self.ensure(52)
        self.y += 4
        self.cur.append(f'<rect x="{ML}" y="{self.y:.1f}" width="{CW}" height="28" rx="3" fill="#F8FAFC" stroke="#CBD5E1" stroke-width="0.7"/>')
        self.text_line(ML + CW / 2 - 18, self.y + 18, expr, size=10.5, font=FONT_SERIF, fill="#0F2942", italic=True, anchor="middle")
        self.text_line(PW - MR - 8, self.y + 18, label, size=10.0, font=FONT_SANS, fill="#0F2942", bold=True, anchor="end")
        self.y += 32
        self.para(desc, size=9.0, lh=12.5, indent=0, italic=True, fill="#334155", after=6, width_chars=96)

    def table_block(self, caption, headers, rows):
        ncols = len(headers)
        col_w = CW / ncols
        # Estimate char wrap per col
        cw_chars = max(12, int(col_w / 4.4))
        self.ensure(46)
        self.y += 6
        self.para(caption, size=9.4, lh=12.5, indent=0, bold=True, fill="#0F2942", align="middle", after=4, font=FONT_SANS, width_chars=82)

        def draw_row(cells, bg, fg, bold=False, fsize=7.6, lht=10.0):
            wrapped = [wrap_lines(c, cw_chars) for c in cells]
            max_ln = max(1, max(len(w) for w in wrapped))
            rh = max_ln * lht + 7
            self.ensure(rh + 2)
            self.cur.append(f'<rect x="{ML}" y="{self.y:.1f}" width="{CW}" height="{rh:.1f}" fill="{bg}" stroke="#CBD5E1" stroke-width="0.5"/>')
            for ci, lines in enumerate(wrapped):
                cx = ML + ci * col_w
                if ci > 0:
                    self.cur.append(f'<line x1="{cx:.1f}" y1="{self.y:.1f}" x2="{cx:.1f}" y2="{self.y + rh:.1f}" stroke="#CBD5E1" stroke-width="0.4"/>')
                for li, ln in enumerate(lines):
                    self.text_line(cx + 3.5, self.y + 9.5 + li * lht, ln, size=fsize, font=FONT_SANS, fill=fg, bold=bold)
            self.y += rh

        draw_row(headers, "#0F2942", "#FFFFFF", bold=True, fsize=7.8, lht=10.2)
        for idx, r in enumerate(rows):
            draw_row(r, "#F8FAFC" if idx % 2 == 1 else "#FFFFFF", "#111827", bold=False, fsize=7.5, lht=9.8)
        self.y += 7

    def fig_block(self, caption, filename):
        pth = DIAG_DIR / filename
        if not pth.exists():
            return
        w, h = png_size(pth)
        max_w = CW * 0.96
        max_h = 255
        dw = max_w
        dh = dw * h / max(1, w)
        if dh > max_h:
            dh = max_h
            dw = dh * w / max(1, h)
        self.ensure(dh + 30)
        self.y += 6
        if filename not in self.img_cache:
            b64 = base64.b64encode(pth.read_bytes()).decode("ascii")
            self.img_cache[filename] = f"data:image/png;base64,{b64}"
        ix = ML + (CW - dw) / 2
        self.cur.append(f'<image x="{ix:.1f}" y="{self.y:.1f}" width="{dw:.1f}" height="{dh:.1f}" href="{self.img_cache[filename]}"/>')
        self.y += dh + 4
        self.para(caption, size=8.8, lh=12, indent=0, italic=True, fill="#0F2942", align="middle", after=7, font=FONT_SANS, width_chars=90)

    def build_pages(self):
        # Cover page
        self.y = 95
        self.para(rd.META["university"], size=12, lh=16, indent=0, bold=True, fill="#0F2942", align="middle", after=4, font=FONT_SANS, width_chars=65)
        self.para(rd.META["faculty"], size=11, lh=15, indent=0, bold=True, fill="#0F2942", align="middle", after=26, font=FONT_SANS, width_chars=65)
        logo = DIAG_DIR / "image1.png"
        if logo.exists():
            w, h = png_size(logo)
            lw = 82
            lh = lw * h / max(1, w)
            b64 = base64.b64encode(logo.read_bytes()).decode("ascii")
            self.cur.append(f'<image x="{(PW - lw)/2:.1f}" y="{self.y:.1f}" width="{lw:.1f}" height="{lh:.1f}" href="data:image/png;base64,{b64}"/>')
            self.y += lh + 32
        self.para(rd.META["doc_type"], size=18, lh=24, indent=0, bold=True, fill="#B91C1C", align="middle", after=18, font=FONT_SANS, width_chars=40)
        self.para(rd.META["title"], size=15, lh=22, indent=0, bold=True, fill="#0F2942", align="middle", after=44, font=FONT_SANS, width_chars=44)
        for k, v in [
            ("Sinh viên thực hiện:", rd.META["student"]),
            ("Mã sinh viên:", rd.META["student_id"]),
            ("Lớp:", rd.META["class_name"]),
            ("Ngành:", rd.META["major"]),
            ("Chuyên ngành:", rd.META["specialty"]),
            ("Giảng viên hướng dẫn:", rd.META["advisor"]),
        ]:
            self.y += 18
            self.text_line(ML + 70, self.y, k, size=11.0, font=FONT_SERIF, bold=True)
            self.text_line(ML + 205, self.y, v, size=11.0, font=FONT_SERIF)
        self.y = PH - 115
        self.para(f"Phiên bản học thuật rà soát theo commit {rd.META['commit']}", size=9.2, lh=13, indent=0, italic=True, fill="#475569", align="middle", after=6, font=FONT_SANS)
        self.para(rd.META["location_date"], size=11.5, lh=15, indent=0, bold=True, fill="#0F2942", align="middle", after=0, font=FONT_SANS)

        # Front matter
        self.heading("LỜI CAM ĐOAN", 1)
        for ptxt in rd.DECLARATION_PARAS:
            self.para(ptxt)
        self.y += 28
        self.para("Đà Nẵng, ngày ...... tháng ...... năm 2026", italic=True, align="end", indent=0, after=6)
        self.para("Sinh viên cam đoan", bold=True, align="end", indent=0, after=42)
        self.para(rd.META["student"], bold=True, align="end", indent=0, after=0)

        self.heading("LỜI CẢM ƠN", 1)
        for ptxt in rd.ACK_PARAS:
            self.para(ptxt)
        self.y += 28
        self.para("Sinh viên thực hiện", bold=True, align="end", indent=0, after=42)
        self.para(rd.META["student"], bold=True, align="end", indent=0, after=0)

        self.heading("NHẬN XÉT CỦA GIẢNG VIÊN HƯỚNG DẪN", 1)
        for _ in range(12):
            self.para("." * 88, size=10, fill="#94A3B8", align="middle", indent=0, after=12, width_chars=96)
        self.y += 20
        self.para("Đà Nẵng, ngày ...... tháng ...... năm 2026", italic=True, align="end", indent=0, after=6)
        self.para("Giảng viên hướng dẫn", bold=True, align="end", indent=0, after=0)

        self.heading("DANH MỤC TỪ VIẾT TẮT", 1)
        self.table_block("Bảng viết tắt các thuật ngữ sử dụng trong đồ án", ["Từ viết tắt", "Giải nghĩa đầy đủ"], [[k, v] for k, v in rd.ABBREVIATIONS])

        # Chapters
        for mod in (ch1, ch2, ch3, ch4):
            for b in mod.BLOCKS:
                t = b["type"]
                if t == "h1":
                    self.heading(b["text"], 1)
                elif t == "h2":
                    self.heading(b["text"], 2)
                elif t == "h3":
                    self.heading(b["text"], 3)
                elif t == "p":
                    self.para(b["text"])
                elif t == "bullet":
                    self.para("•  " + b["text"], indent=10, after=4, width_chars=80)
                elif t == "note":
                    self.para("Lưu ý: " + b["text"], size=9.2, lh=12.8, indent=8, italic=True, fill="#334155", after=6, width_chars=92)
                elif t == "code":
                    for ln in b["text"].splitlines():
                        self.ensure(11)
                        self.y += 10.5
                        self.text_line(ML + 8, self.y, ln, size=7.6, font=FONT_MONO, fill="#0F172A")
                    self.y += 5
                elif t == "eq":
                    self.eq_box(b["label"], b["text"], b["desc"])
                elif t == "table":
                    self.table_block(b["caption"], b["headers"], b["rows"])
                elif t == "fig":
                    self.fig_block(b["caption"], b["file"])

        # References
        self.heading("TÀI LIỆU THAM KHẢO", 1)
        for ref in rd.REFERENCES:
            self.para(ref, size=9.0, lh=12.6, indent=0, after=5, width_chars=94)

        # Appendices
        self.heading("PHỤ LỤC", 1)
        self.heading("Phụ lục A: Cấu hình ESP-IDF (sdkconfig.defaults) & bảng phân vùng Flash", 2)
        for rel in ("firmware/sdkconfig.defaults", "firmware/partitions.csv"):
            pth = Path(rel)
            if pth.exists():
                self.para(f"# --- {rel} ---", size=8.5, lh=11.5, indent=0, bold=True, font=FONT_MONO, fill="#0F2942", after=2)
                for ln in pth.read_text(encoding="utf-8", errors="replace").splitlines():
                    self.ensure(10)
                    self.y += 9.5
                    self.text_line(ML + 4, self.y, ln, size=7.3, font=FONT_MONO, fill="#0F172A")
                self.y += 6

        self.heading("Phụ lục B: Lệnh kiểm thử, biên dịch và nạp an toàn", 2)
        for ln in [
            "bash scripts/dev.sh host-tests       # Kiem thu Rust + Java + Python tren host",
            "bash scripts/dev.sh esp-build        # Bien dich firmware ESP32-S3 release",
            "bash scripts/dev.sh android-build    # Bien dich & kiem dinh APK Android",
            "bash scripts/flash-menu.sh           # Menu nap USB an toan (khong xoa NVS)",
            "bash scripts/ble-trace.sh /dev/ttyACM0 120   # Doc log BLE 2 chieu",
        ]:
            self.ensure(11)
            self.y += 10.5
            self.text_line(ML + 4, self.y, ln, size=7.3, font=FONT_MONO, fill="#0F172A")

        self.new_page()


def merge_pdfs_pure_python(pdf_paths, out_path: Path):
    """Minimal pure-Python PDF merger for single-page PDFs produced by rsvg-convert (Cairo)."""
    # Extract object bodies from each single-page PDF and renumber cleanly.
    all_objs = []  # list of bytes (body after "N 0 obj\n" and before "\nendobj")
    page_obj_nums = []
    # Reserve obj 1 = Catalog, obj 2 = Pages
    all_objs.append(b"")  # placeholder 1
    all_objs.append(b"")  # placeholder 2

    obj_re = re.compile(rb"(\d+)\s+0\s+obj\b(.*?)endobj", re.S)
    ref_re = re.compile(rb"(\d+)\s+0\s+R\b")

    for p in pdf_paths:
        raw = Path(p).read_bytes()
        parsed = {}
        for m in obj_re.finditer(raw):
            parsed[int(m.group(1))] = m.group(2).strip()
        if not parsed:
            raise RuntimeError(f"No PDF objects found in {p}")
        id_map = {}
        for old_id in sorted(parsed):
            # Skip old Catalog and old Pages tree; we rebuild them
            body = parsed[old_id]
            if re.search(rb"/Type\s*/Catalog\b", body) or re.search(rb"/Type\s*/Pages\b", body):
                continue
            new_id = len(all_objs) + 1
            id_map[old_id] = new_id
            all_objs.append(b"")
        for old_id, new_id in id_map.items():
            body = parsed[old_id]
            def repl(m):
                oid = int(m.group(1))
                if oid in id_map:
                    return f"{id_map[oid]} 0 R".encode("ascii")
                return b"0 0 R"
            # Do NOT rewrite binary streams! Only rewrite dictionary part outside stream..endstream
            s_idx = body.find(b"stream")
            if s_idx != -1:
                head = ref_re.sub(repl, body[:s_idx])
                body = head + body[s_idx:]
            else:
                body = ref_re.sub(repl, body)
            if re.search(rb"/Type\s*/Page\b", body) and not re.search(rb"/Type\s*/Pages\b", body):
                body = re.sub(rb"/Parent\s+\d+\s+0\s+R", b"/Parent 2 0 R", body)
                page_obj_nums.append(new_id)
            all_objs[new_id - 1] = body

    kids = " ".join(f"{n} 0 R" for n in page_obj_nums)
    all_objs[0] = b"<< /Type /Catalog /Pages 2 0 R >>"
    all_objs[1] = f"<< /Type /Pages /Kids [ {kids} ] /Count {len(page_obj_nums)} >>".encode("ascii")

    out = bytearray(b"%PDF-1.4\n%\xe2\xe3\xcf\xd3\n")
    offsets = [0]
    for i, body in enumerate(all_objs, 1):
        offsets.append(len(out))
        out.extend(f"{i} 0 obj\n".encode("ascii"))
        out.extend(body)
        out.extend(b"\nendobj\n")
    xref_off = len(out)
    out.extend(f"xref\n0 {len(all_objs) + 1}\n0000000000 65535 f \n".encode("ascii"))
    for off in offsets[1:]:
        out.extend(f"{off:010d} 00000 n \n".encode("ascii"))
    out.extend(
        f"trailer\n<< /Size {len(all_objs) + 1} /Root 1 0 R >>\nstartxref\n{xref_off}\n%%EOF\n".encode("ascii")
    )
    out_path.write_bytes(out)
    return len(page_obj_nums)


def main():
    b = PdfBuilder()
    b.build_pages()
    total = len(b.pages)
    with tempfile.TemporaryDirectory() as tmp:
        tmp_dir = Path(tmp)
        svg_paths = []
        for idx, body in enumerate(b.pages, 1):
            hdr = ""
            ftr = ""
            if idx > 1:
                hdr = f'<text x="{PW - MR}" y="34" text-anchor="end" font-family="{FONT_SANS}" font-size="8" font-style="italic" fill="#64748B">Đồ án tốt nghiệp MotoHUD – ESP32-S3 &amp; Android qua BLE</text>'
                ftr = f'<text x="{PW / 2}" y="{PH - 28}" text-anchor="middle" font-family="{FONT_SANS}" font-size="8.5" fill="#64748B">Trang {idx} / {total}</text>'
            svg = (
                f'<?xml version="1.0" encoding="UTF-8"?>'
                f'<svg xmlns="http://www.w3.org/2000/svg" width="{PW}pt" height="{PH}pt" viewBox="0 0 {PW} {PH}">'
                f'<rect width="{PW}" height="{PH}" fill="#FFFFFF"/>{hdr}{body}{ftr}</svg>'
            )
            sp = tmp_dir / f"p{idx:03d}.svg"
            sp.write_text(svg, encoding="utf-8")
            svg_paths.append(str(sp))
        subprocess.run(["rsvg-convert", "-f", "pdf", "-o", str(OUT_PDF)] + svg_paths, check=True)
    print(f"Built {OUT_PDF} ({OUT_PDF.stat().st_size:,} bytes), {total} pages.")


if __name__ == "__main__":
    main()
