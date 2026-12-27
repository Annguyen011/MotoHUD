#!/usr/bin/env python3
"""Create WayDial's font.dat format with DejaVu Sans Bold, not Windows Arial."""
import argparse
from pathlib import Path
import struct
import math
from PIL import Image, ImageDraw, ImageFont

VI = "ÀÁẢÃẠĂẰẮẲẴẶÂẦẤẨẪẬÈÉẺẼẸÊỀẾỂỄỆÌÍỈĨỊÒÓỎÕỌÔỒỐỔỖỘƠỜỚỞỠỢÙÚỦŨỤƯỪỨỬỮỰỲÝỶỸỴĐ"
ALL = ''.join(map(chr, range(32, 127))) + VI + VI.lower() + "·…"
FACES = [(13, ALL), (17, ALL), (27, "0123456789-, km"), (42, "0123456789-, km"), (84, "0123456789-")]
def generate(font_path: str, output: Path):
    glyph_sets = [sorted(set(chars)) for _, chars in FACES]
    headers = bytearray([len(FACES)])
    tables = bytearray()
    pixels = bytearray()
    table_at = 1 + 8 * len(FACES)
    pixel_at = table_at + 12 * sum(map(len, glyph_sets))
    for (size, _), glyphs in zip(FACES, glyph_sets):
        font = ImageFont.truetype(font_path, size)
        asc, desc = font.getmetrics()
        shift = max(0, -min(font.getbbox(c, anchor="la")[1] for c in glyphs))
        headers.extend(struct.pack("<HBBI", len(glyphs), asc+desc+shift, 0, table_at+len(tables)))
        for c in glyphs:
            l,t,r,b = font.getbbox(c, anchor="la")
            w,h = max(0,r-l),max(0,b-t)
            mask = Image.new('L',(max(1,w),max(1,h)),0)
            if w and h:
                ImageDraw.Draw(mask).text((-l,-t),c,font=font,fill=255,anchor="la")
            advance = int(math.floor(font.getlength(c)+0.5))
            tables.extend(struct.pack("<HBBbBBBI",ord(c),w,h,l,t+shift,advance,0,pixel_at+len(pixels)))
            if w and h:
                pixels.extend(mask.tobytes())
    output.parent.mkdir(parents=True,exist_ok=True)
    output.write_bytes(headers+tables+pixels)
    print(f"Open font generated: {output} ({output.stat().st_size} bytes)")

if __name__=="__main__":
    p=argparse.ArgumentParser()
    p.add_argument("--font",required=True)
    p.add_argument("--out",type=Path,required=True)
    a=p.parse_args()
    generate(a.font,a.out)
