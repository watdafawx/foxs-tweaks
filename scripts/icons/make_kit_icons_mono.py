"""Supply AE2 states.png as an optional argument to regenerate the preview."""
import math
import sys
from pathlib import Path
from PIL import Image, ImageChops

HERE = Path(__file__).resolve().parent
GUI = HERE.parents[1] / "src/main/resources/assets/foxstweaks/textures/gui"

def shape(w, h, inside):
    """Rasterise a predicate sampled at pixel centres into the '#' / '.' rows the sheet code reads."""
    return "\n" + "\n".join("".join("#" if inside(x + 0.5, y + 0.5) else "." for x in range(w)) for y in range(h)) + "\n"

def shade(glyph):
    """Grey ('+') on the lowest pixel of every vertical run of two or more body pixels, a 1 px shade like AE2's glyphs. A lone ray stays white."""
    rows = [list(r) for r in glyph.split()]
    out = [r[:] for r in rows]
    for y, r in enumerate(rows):
        for x, c in enumerate(r):
            if c == "#":
                below = rows[y + 1][x] if y + 1 < len(rows) else "."
                above = rows[y - 1][x] if y > 0 else "."
                if below == "." and above == "#":
                    out[y][x] = "+"
    return "\n" + "\n".join("".join(r) for r in out) + "\n"

def erode(glyph):
    rows = glyph.split()
    h, w = len(rows), len(rows[0])
    def on(x, y):
        return 0 <= x < w and 0 <= y < h and rows[y][x] == "#"
    return shape(w, h, lambda fx, fy: on(int(fx), int(fy)) and all(on(int(fx) + dx, int(fy) + dy) for dx in (-1, 0, 1) for dy in (-1, 0, 1)))

def outline(glyph):
    inner = erode(glyph).split()
    rows = glyph.split()
    return "\n" + "\n".join("".join("#" if rows[y][x] == "#" and inner[y][x] != "#" else "." for x in range(len(rows[0]))) for y in range(len(rows))) + "\n"

C = 6.5  # centre of a 13 px glyph

def sun_in(x, y):
    dx, dy = x - C, y - C
    r = math.hypot(dx, dy)
    if r <= 3.3:
        return True
    a = math.atan2(dy, dx)
    # eight rays: cardinal ones long, diagonal ones short
    for k in range(8):
        da = abs((a - k * math.pi / 4 + math.pi) % (2 * math.pi) - math.pi)
        along = r * math.cos(da)
        across = r * math.sin(da)
        lo, hi = (4.7, 6.5) if k % 2 == 0 else (4.7, 5.9)
        if abs(across) <= 0.62 and lo <= along <= hi:
            return True
    return False

def moon_in(x, y):
    # a thick crescent: a disc with a second disc bitten out of its upper right
    return math.hypot(x - 6.2, y - 6.5) <= 6.0 and math.hypot(x - 9.4, y - 4.4) > 4.7

def gear_in(x, y):
    dx, dy = x - C, y - C
    r = math.hypot(dx, dy)
    if r < 2.0:
        return False
    a = math.atan2(dy, dx)
    tooth = math.cos(8 * a) > 0.15
    return r <= (6.5 if tooth else 4.9)

def star_poly(cx, cy, ro, ri):
    pts = []
    for i in range(10):
        ang = -math.pi / 2 + i * math.pi / 5
        rad = ro if i % 2 == 0 else ri
        pts.append((cx + rad * math.cos(ang), cy + rad * math.sin(ang)))
    return pts

def in_poly(x, y, pts):
    ok = False
    j = len(pts) - 1
    for i in range(len(pts)):
        xi, yi = pts[i]
        xj, yj = pts[j]
        if (yi > y) != (yj > y) and x < (xj - xi) * (y - yi) / (yj - yi) + xi:
            ok = not ok
        j = i
    return ok

STAR_PTS = star_poly(C, 7.0, 7.4, 3.5)

# Every glyph is 9 or 10 px in its 16 px cell: 3 to 4 px of clear padding all round, so an icon never crowds its button's edge.
SUN = """
....#....
.#.....#.
...###...
..#####..
#.#####.#
..#####..
...###...
.#.....#.
....#....
"""
SUN = shade(SUN)
MOON = """
...##....
.###.....
####.....
####.....
####.....
#####....
########.
.#######.
..#####..
"""
MOON = shade(MOON)
# AE2's settings gear: eight teeth, a ring, a 2x2 hole (10 px, so it centres exactly in the 16 px cell).
GEAR = """
....##....
.##.##.##.
.########.
..######..
####..####
####..####
..######..
.########.
.##.##.##.
....##....
"""
GEAR = shade(GEAR)
STAR_MAP = """
....#....
....#....
...###...
#########
.#######.
..#####..
..##.##..
.##...##.
.#.....#.
"""
STAR = shade(STAR_MAP)
HOLLOW = shade(outline(STAR_MAP))
# The Attribute Dial's inventory button: three sliders with a knob each (kit column 5; there is no tick column any more).
SLIDERS = """
......##..
##########
......##..
..##......
##########
..##......
....##....
##########
....##....
"""
SLIDERS = shade(SLIDERS)

sheet = Image.new("RGBA", (96, 16))
for i, glyph in enumerate((SUN, MOON, GEAR, STAR, HOLLOW, SLIDERS)):
    rows = glyph.split()
    width = len(rows[0])
    for y, row in enumerate(rows):
        assert len(row) == width
        for x, pixel in enumerate(row):
            if pixel != ".":
                value = {"#": 255, "+": 160}[pixel]
                sheet.putpixel((16*i + (16-width)//2 + x, (16-len(rows))//2 + y), (value,)*3 + (255,))
sheet.save(GUI / "kit_icons_mono.png")

if len(sys.argv) > 1:
    strip = Image.new("RGBA", (128, 16))
    strip.paste(sheet)
    states = Image.open(sys.argv[1]).convert("RGBA")
    for i, (x, y) in enumerate(((32, 64), (144, 0))):
        strip.paste(states.crop((x, y, x+16, y+16)), (96+16*i, 0))
    preview = Image.new("RGBA", (128, 32))
    for i, (fg, bg) in enumerate((("#26283A", "#A8ACC0"), ("#ECEFF6", "#1E2230"))):
        row = Image.new("RGBA", strip.size, bg)
        row.alpha_composite(ImageChops.multiply(strip, Image.new("RGBA", strip.size, fg)))
        preview.paste(row, (0, 16*i))
    preview.resize((1024, 256), Image.Resampling.NEAREST).save(HERE / "kit_icons_mono_preview.png")

