"""Draws the Bookshelf of the Raven's textures and writes its models and data files.

    uv run --with pillow python tools/raven-shelf/make_assets.py [preview.png]
"""
import json, math, random, sys
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[2] / "src/main/resources"
A = ROOT / "assets/foxstweaks"
D = ROOT / "data"
S = 32
EBONY = [(20, 16, 27), (28, 22, 37), (37, 29, 48), (48, 38, 62), (63, 51, 80)]
GOLD = [(96, 66, 24), (150, 108, 40), (205, 160, 70), (246, 216, 130)]


def put(im, x, y, c, a=255):
    if 0 <= x < im.width and 0 <= y < im.height:
        im.putpixel((x, y), (*c, a))


def planks(seed, horizontal=True, dark=0, boards=4):
    """Ebony boards: a lit top edge, a dark seam, long grain streaks."""
    r = random.Random(seed)
    im = Image.new("RGBA", (S, S))
    h = S // boards
    for b in range(boards):
        tone = r.choice([1, 1, 2]) - dark
        joint = r.randrange(6, 26)
        grain = [r.random() for _ in range(h)]
        for v in range(h):
            run = 0
            lvl = 0
            for u in range(S):
                if run <= 0:
                    run = r.randrange(3, 11)
                    lvl = (1 if r.random() < 0.3 else 0) - (1 if grain[v] < 0.3 else 0)
                run -= 1
                t = tone + lvl
                if v == 0:
                    t = tone + 1
                if v == h - 1 or u == joint:
                    t = 0
                c = EBONY[max(0, min(4, t))]
                x, y = (u, b * h + v) if horizontal else (b * h + v, u)
                put(im, x, y, c)
    return im


def framed(im, inset=2):
    """A raised dark rim with a gold inlay line and corner studs."""
    for i in range(S):
        for x, y, t in ((i, 0, 4), (0, i, 3), (i, S - 1, 0), (S - 1, i, 1)):
            put(im, x, y, EBONY[t])
        for x, y in ((i, 1), (1, i), (i, S - 2), (S - 2, i)):
            if 1 <= x < S - 1 and 1 <= y < S - 1:
                put(im, x, y, EBONY[2])
    a, b = inset + 1, S - inset - 2
    for i in range(a, b + 1):
        put(im, i, a, GOLD[1 if i % 5 else 2]); put(im, a, i, GOLD[1 if i % 7 else 2])
        put(im, i, b, GOLD[0]); put(im, b, i, GOLD[0])
        for x, y in ((i, a + 1), (a + 1, i)):
            if a < x < b and a < y < b:
                put(im, x, y, EBONY[0])
    for x in (a, b):
        for y in (a, b):
            put(im, x, y, GOLD[3])
    return im


def side():
    """The panel the wings and the tail lie on: dark boards in a gold-lined rim."""
    im = framed(planks(3, horizontal=False, dark=1))
    for i in range(5, S - 5):          # the deep corner under the rim
        for x, y in ((i, 4), (4, i)):
            put(im, x, y, (9, 7, 14))
    return im


PLUME = [(10, 8, 16), (24, 21, 38), (37, 33, 60), (56, 51, 92), (92, 86, 146), (146, 140, 206)]


def feather(im, x0, y0, deg, length, width, tone=0, sheen=None):
    """One feather over what is there: a bright leading edge, a body, a shaded trailing edge, a dark outline, a lit tip.
    deg turns from straight down towards +x."""
    dx, dy = math.sin(math.radians(deg)), math.cos(math.radians(deg))
    for y in range(im.height):
        for x in range(im.width):
            px, py = x + .5 - x0, y + .5 - y0
            t, s = px * dx + py * dy, px * dy - py * dx
            if t < 0 or t > length + .8:
                continue
            f = min(1, t / length)
            half = width * (1 if f < .72 else math.sqrt(max(0, 1 - ((f - .72) / .28) ** 2)))
            if abs(s) > half + .85:
                continue
            if abs(s) > half or t > length:
                put(im, x, y, PLUME[0])
                continue
            q = s / width
            v = 3 if q < -.3 else 2 if q < .45 else 1
            if f > .78 and q < .45:
                v += 1
            c = PLUME[max(1, min(5, v + tone))]
            if sheen and f > .35:
                k = .22 * min(1, (f - .35) * 3)
                c = tuple(int(c[i] * (1 - k) + sheen[i] * k) for i in range(3))
            put(im, x, y, c)


def under(im, dark=.42):
    """The same shape in shade: laid just behind a layer it reads as its thickness."""
    out = Image.new("RGBA", im.size)
    for x in range(im.width):
        for y in range(im.height):
            r, g, b, a = im.getpixel((x, y))
            if a:
                put(out, x, y, (int(r * dark), int(g * dark), int(b * dark)))
    return out


VIOLET, TEAL = (122, 66, 190), (44, 112, 150)


def wing():
    """A folded wing in three layers, front of the shelf to the left: flight feathers, coverts, the scaled shoulder."""
    far, mid, near = (Image.new("RGBA", (S, S)) for _ in range(3))
    for i in range(5):                 # flight feathers, the top one longest, reaching into the lower back corner
        feather(far, 6.5 + i * 2.5, 12 - i * .7, 19 + i * 5, 14.8 + i * 1.5, 1.75, 0, VIOLET if i % 2 else TEAL)
    for i in range(4):
        feather(mid, 6.8 + i * 3.1, 9.5 - i * .5, 16 + i * 9, 9.6 + i * 1.3, 1.8, 0, TEAL if i % 2 else VIOLET)
    for y, n, x, ln in ((7.5, 4, 6.6, 6), (4.6, 3, 7.4, 5.4)):
        for i in range(n):
            feather(near, x + i * 3.1, y + i * i * .28, 8 + i * 13, ln, 1.6, 1)
    return far, mid, near


def tail():
    """The spread tail for the back, hung from a clasp near the top."""
    far, mid, near = (Image.new("RGBA", (S, S)) for _ in range(3))
    for d in (-3, 3, -2, 2, -1, 1, 0):  # outermost first, so the middle feather lies on top
        feather(far, 16 + d * 1.5, 10, d * 12, 17.4 - abs(d) * 1.2, 2.0, 0, TEAL if d % 2 else VIOLET)
    for d in (-2, 2, -1, 1, 0):
        feather(mid, 16 + d * 1.6, 8.5, d * 20, 10 - abs(d) * .5, 1.9, 0, VIOLET if d % 2 else TEAL)
    for d in (-2, 2, -1, 1, 0):
        feather(near, 16 + d * 1.5, 7, d * 27, 6.2, 1.6, 1)
    for im in (far, mid, near):         # the light falls evenly on both halves
        half = im.crop((0, 0, 16, S)).transpose(Image.FLIP_LEFT_RIGHT)
        im.paste(half, (16, 0))
    return far, mid, near


# ---- lid and underside, at twice the resolution: the letters need it (pictures: front of the shelf at the top) ----

HD = 64
AMETHYST = [(52, 26, 84), (92, 50, 146), (138, 84, 206), (190, 140, 246), (236, 210, 255)]
# Letters of the enchanting table's alphabet.
SGA = {
    "a": "..##. .#..# .#... .#... .#... .#... ##...",
    "e": "#...# #.... #.... #.... #.... #.... #####",
    "f": "##### ..... #.#.#",
    "g": "..# ..# ..# ### ..# ..# ..#",
    "h": "##### ..... ##### ..#.. ..#.. ..#.. ..#..",
    "i": "# # # . # # #",
    "n": "#..# #..# ...# ..#. ..#. .#.. #...",
    "o": "#### ...# ...# ..#. ..#. .#.. #...",
    "r": "#..# .... .... .... .... .... #..#",
    "t": "##### ....# ....# ....# ....# ..... ....#",
    "v": "..#.. ..#.. ..#.. ..#.. ##### ..... #####",
    "y": "#.# #.# #.# #.# #.# #.# #.#",
}


def blank(n=HD):
    return Image.new("RGBA", (n, n))


def paint(im, f):
    """Colours every pixel by its place in block units (0..16)."""
    k = 16 / im.width
    for x in range(im.width):
        for y in range(im.height):
            c = f((x + .5) * k, (y + .5) * k)
            if c:
                put(im, x, y, c)


def stamp(im, glyph, cx, cy, turn, tones):
    """A letter around a centre, turned by quarter turns: lit from above, with a dark edge below."""
    g = SGA[glyph].split()
    for _ in range(turn):
        g = ["".join(row[x] for row in reversed(g)) for x in range(len(g[0]))]
    x0, y0 = round(cx - len(g[0]) / 2), round(cy - len(g) / 2)
    px = [(x0 + x, y0 + y) for y, row in enumerate(g) for x, c in enumerate(row) if c == "#"]
    for x, y in px:
        put(im, x + 1, y + 1, tones[0])
    for x, y in px:
        put(im, x, y, tones[2] if (x, y - 1) not in px else tones[1])


def band(r, r0, r1, a, tones=GOLD):
    """A gold ring: lit on one side, shaded on the other."""
    if not r0 <= r < r1:
        return None
    v = math.cos(a + 2.2) * .5 + .5 + (.25 if r - r0 < (r1 - r0) / 2 else -.15)
    return tones[max(0, min(3, int(v * 3.4)))]


def sole_bed():
    """The boards the circle is let into, stained by it."""
    im = planks(33, dark=1).resize((HD, HD), 0)

    def f(x, y):
        c, d = im.getpixel((int(x * 4), int(y * 4))), math.hypot(x - 8, y - 8)
        t = max(0, 1 - d / 7.2)
        if d < 6.85:
            t = .25 + .55 * t
            c = [v * .55 for v in c[:3]]
        return tuple(int(v + (g - v) * t * .8) for v, g in zip(c, (74, 34, 122)))
    paint(im, f)
    for sx in (0, 1):                               # a gold leaf in each corner
        for sy in (0, 1):
            for k in range(8):
                for m in range(8 - k):
                    if k == 0 or m == 0 or k + m == 7 or (k == m and k < 3):
                        x, y = 5 + k, 5 + m
                        put(im, 63 - x if sx else x, 63 - y if sy else y, GOLD[2 if k + m == 7 or k == 0 else 1])
    return im


def sigil():
    """A summoning circle: the moon in the middle, a raven across it, and its name in the enchanting alphabet around."""
    gold, bird, glow = blank(), blank(), blank()
    q = random.Random(9)
    pits = [(6.9, 6.5, .75), (9.4, 9.6, .55), (9.7, 6.4, .4), (6.6, 9.6, .5), (8.2, 10.6, .4)]

    def moon(x, y):
        d = math.hypot(x - 8, y - 8)
        if d < 3.75:
            t = max(0, min(1, (math.hypot(x - 7, y - 6.6)) / 5))
            c = [a + (b - a) * t for a, b in zip((244, 232, 255), (150, 98, 222))]
            for px, py, pr in pits:
                e = math.hypot(x - px, y - py) / pr
                if e < 1:
                    c = [v * (.80 if e < .75 else .9) for v in c]
            return tuple(int(v) // 8 * 8 for v in c)
        if d < 4.15:
            return AMETHYST[1]
        return None
    paint(glow, moon)

    def rings(x, y):
        d, a = math.hypot(x - 8, y - 8), math.atan2(y - 8, x - 8)
        for r0, r1 in ((6.62, 6.92), (4.62, 4.88)):
            c = band(d, r0, r1, a)
            if c:
                return c
        return None
    paint(gold, rings)
    for i in range(48):                             # tick marks on the outer ring's inside
        a = i * math.tau / 48
        put(gold, int(32 + math.cos(a) * 25.6), int(32 + math.sin(a) * 25.6), GOLD[1])
    word = "ravenofnight"                           # three letters between each two moons
    for i, ch in enumerate(word):
        a = math.radians(-90 + (i // 3) * 90 + (i % 3 + 1) * 22.5)
        turn = round((math.degrees(a) + 90) / 90 + (.01 if i % 3 != 1 else -.01)) % 4
        stamp(glow, ch, 32 + math.cos(a) * 22.9, 32 + math.sin(a) * 22.9, turn, (AMETHYST[0], AMETHYST[2], AMETHYST[3]))
    for i in range(4):                              # new, waxing, full, waning
        a = math.radians(-90 + 90 * i)
        mx, my = 8 + math.cos(a) * 5.75, 8 + math.sin(a) * 5.75

        def phase(x, y):
            d = math.hypot(x - mx, y - my)
            if d >= 1.3:
                return None
            if d >= .95:
                return band(d, .95, 1.3, math.atan2(y - my, x - mx))
            lit = (True, math.hypot(x - mx - .55, y - my) > .85, False, math.hypot(x - mx + .55, y - my) > .85)[i]
            return ((232, 222, 246) if d < .7 else (190, 170, 220)) if lit else (30, 20, 46)
        paint(gold, phase)
    # The raven, wings raised, black against the moon.
    for d in (-3, 3, -2, 2, -1, 1, 0):
        feather(bird, 32 + d * .7, 37, d * 10, 10.4 - abs(d) * .9, 1.4, 0 if d % 2 else 1)
    for sx in (-1, 1):
        for k in range(9):                          # primaries, the top one longest
            feather(bird, 32 + sx * (5.6 + k * .1), 26.5 + k * .75, sx * (140 - k * 13.5), 12.9 - k * .75, 1.7, -1)
        for k in range(6):
            feather(bird, 32 + sx * (2.8 + k * .2), 27 + k * 1.1, sx * (128 - k * 19), 7.6 - k * .5, 1.5, 0)

    def body(x, y):
        x, y = x * 4, y * 4
        w = 3.7 if y > 27 else 2.5                   # breast, then a neck
        parts = (math.hypot((x - 32) / 3.7, (y - 32.5) / 7), math.hypot((x - 32) / 2.6, (y - 25.5) / 4), math.hypot((x - 32.4) / 3.1, (y - 20.8) / 2.9))
        e = min(parts)
        if e >= 1:
            return PLUME[0] if e < 1.3 else None
        if parts[2] < 1:
            return PLUME[3 if y < 20 else 2]
        return PLUME[4 if (int(y) * 2 + abs(int(x) - 32)) % 6 == 0 else 3 if (int(y) * 2 + abs(int(x) - 32)) % 6 == 1 and abs(x - 32) < w - 1 else 2]
    paint(bird, body)
    for k, (a, b) in enumerate(((20, 22), (20, 22), (20, 21), (21, 22), (22, 22))):      # beak, hooked
        for y in range(a, b + 1):
            put(bird, 35 + k, y, GOLD[3 if y == a else 2 if y < b else 1])
    put(bird, 33, 20, AMETHYST[4]); put(bird, 34, 20, AMETHYST[3]); put(bird, 33, 19, PLUME[0]); put(bird, 34, 19, PLUME[0])
    for sx in (-1, 1):                              # feet, holding the lower ring's edge
        for k in (-1, 0, 1):
            put(bird, int(32 + sx * 3 + k - (sx < 0)), 41, GOLD[2]); put(bird, int(32 + sx * 3 + k * 1.6 - (sx < 0)), 42, GOLD[1])
    # Moonlight along the wings' upper edge.
    shape = bird.copy()
    for x in range(HD):
        for y in range(1, 34):
            if shape.getpixel((x, y))[3] and not shape.getpixel((x, y - 1))[3] and abs(x - 32) > 5:
                put(bird, x, y, AMETHYST[3 if (x + y) % 3 else 2])
                if shape.getpixel((x, y + 1))[3]:
                    put(bird, x, y + 1, AMETHYST[1])
    return gold, bird, glow


def lid_bed():
    """Feathers the book lies on: a wing spread out to each side of it."""
    far, near = blank(), blank()
    for i in range(26):
        a = i * math.tau / 26
        feather(far, 32 + math.cos(a) * 17, 33 + math.sin(a) * 17, math.degrees(math.atan2(math.cos(a), math.sin(a))), 9.5 + 4 * abs(math.sin(2 * a)), 3.0, 0, VIOLET if i % 2 else TEAL)
    for sx in (-1, 1):
        for k in range(8):
            feather(near, 32 + sx * 15, 18 + k * 4.1, sx * (112 - k * 7), 11.5 - abs(k - 3) * .5, 2.7, 1 if k % 2 else 0, VIOLET if k % 2 else None)
    return far, near


PAPER = {"parchment": dict(page=[(112, 92, 70), (160, 138, 104), (186, 164, 126), (204, 184, 146)], ink=(70, 46, 84), edge=[(140, 118, 86), (190, 168, 128)]),
         "midnight": dict(page=[(16, 12, 26), (30, 23, 47), (40, 31, 62), (50, 40, 78)], ink=(202, 158, 76), edge=[(120, 84, 34), (208, 160, 72)])}
BOOK = (2.7, 13.3, 3.9, 12.9)                       # x0, x1, z0, z1 of the page block


def tome(kind):
    """The open pages seen from above, and what glows on them. Drawn as the reader in front of the shelf sees it."""
    p, pages, glow = PAPER[kind], blank(), blank()
    x0, x1, z0, z1 = BOOK
    # reader's frame: the page block turned half round
    rx0, rx1, ry0, ry1 = 64 - int(x1 * 4), 64 - int(x0 * 4), 64 - int(z1 * 4), 64 - int(z0 * 4)
    q = random.Random(6)
    for x in range(rx0 - 1, rx1 + 1):
        for y in range(ry0 - 1, ry1 + 1):
            g, e = abs(x + .5 - 32), min(x - rx0, rx1 - 1 - x, y - ry0, ry1 - 1 - y)
            t = 0 if g < 1 else 1 if g < 3 or e < 1 else 2 if g < 6 or e < 2 or q.random() < .10 else 3
            put(pages, x, y, p["page"][t])
    ink = p["ink"]

    def line(x, y, end):
        while x < end:
            n = min(q.choice((2, 3, 3, 4, 5)), end - x)
            for k in range(n):
                put(pages, x + k, y, ink)
                if q.random() < .28:
                    put(pages, x + k, y + (1 if q.random() < .5 else -1), ink)
            x += n + 1
    # left page: an illuminated letter and a text
    lx, ly = rx0 + 3, ry0 + 4
    for x in range(9):
        for y in range(10):
            rim = x in (0, 8) or y in (0, 9)
            put(pages, lx + x, ly + y, GOLD[2 if x == 0 or y == 0 else 1] if rim else AMETHYST[0])
    stamp(glow, "a", lx + 4.5, ly + 5, 0, (AMETHYST[0], AMETHYST[3], AMETHYST[4]))
    for y in range(ly + 1, ly + 10, 4):
        line(lx + 11, y, 30)
    for y in range(ly + 13, ry1 - 4, 4):
        line(lx, y, 30 if y < ry1 - 7 else 25)
    # right page: the eye under a crescent, and a line of runes
    cx, cy = (34 + rx1 - 2) / 2, ry0 + 15

    def eye(x, y):
        dx, dy = x * 4 - cx, y * 4 - cy
        lidy = 5.4 * (1 - (dx / 8.6) ** 2)
        if abs(dx) < 8.6 and abs(dy) < lidy:
            d = math.hypot(dx, dy)
            return "rim" if abs(dy) > lidy - 1.3 or abs(dx) > 7.2 else "pupil" if abs(dx) < 1.1 and d < 3.6 else "iris" if d < 4.2 else "white"
        return None
    for x in range(HD):
        for y in range(HD):
            v = eye((x + .5) / 4, (y + .5) / 4)
            if v == "rim":
                put(pages, x, y, GOLD[2])
            elif v == "white":
                put(pages, x, y, AMETHYST[0])
            elif v == "pupil":
                put(pages, x, y, (14, 8, 22))
            elif v == "iris":
                put(glow, x, y, AMETHYST[4 if y < cy - 2 else 3 if y < cy + 1 else 2])
    for k in range(-3, 4):                          # lashes of light above, tears of ink below
        a = math.radians(-90 + k * 21)
        for m in range(2 if k % 2 else 3):
            put(pages, int(cx + math.cos(a) * (9 + m) * (1 if k else .9)), int(cy + 1 + math.sin(a) * (8 + m)), GOLD[2] if kind == "midnight" else ink)
    x = 35
    for ch in "van":
        w = SGA[ch].index(" ")
        stamp(glow, ch, x + w / 2, ry1 - 9, 0, (p["page"][1], AMETHYST[2], AMETHYST[3]))
        x += w + 1
    line(36, ry1 - 3, rx1 - 4)
    return pages.rotate(180), glow.rotate(180)


def pages_edge(kind):
    """The cut edge of the page block, leaf by leaf."""
    a, b = PAPER[kind]["edge"]
    im = Image.new("RGBA", (16, 16))
    q = random.Random(2)
    for y in range(16):
        for x in range(16):
            put(im, x, y, a if y % 2 or q.random() < .08 else b)
    return im


def cover():
    im = Image.new("RGBA", (16, 16))
    q = random.Random(8)
    for x in range(16):
        for y in range(16):
            put(im, x, y, (88, 40, 132) if q.random() < .6 else (74, 32, 114) if q.random() < .7 else (106, 54, 154))
    return im


LAYERS = (("wing", 3), ("tail", 3), ("lid", 2), ("sole", 2))
LIT = {"neoforge_data": {"block_light": 15, "sky_light": 15, "ambient_occlusion": False}}


def book_boxes(me):
    """The tome itself: boards, a page block that arches up from the gutter, gold corners, a ribbon."""
    x0, x1, z0, z1 = BOOK
    out = [box([x0 - .45, 15.62, z0 - .45], [x1 + .45, 15.95, z1 + .45], "#cover", uv=[0, 0, 12, 10]),
           box([7.3, 15.62, z0 - .6], [8.7, 15.9, z1 + .6], "#cover", uv=[2, 0, 4, 10])]
    for a in (x0 - .6, x1 - .85):
        for c in (z0 - .6, z1 - .85):
            out.append(box([a, 15.6, c], [a + 1.45, 16.02, c + 1.45], me, uv=[0, 0, 4, 4]))
    half = 8 - x0
    for d0, d1, top in ((0, .5, 16.12), (.5, 1.0, 16.4), (1.0, half - .75, 16.58), (half - .75, half - .25, 16.42), (half - .25, half, 16.22)):
        for a, b in ((8 - d1, 8 - d0), (8 + d0, 8 + d1)):
            e = box([a, 15.95, z0], [b, top, z1], {"*": "#edge", "up": "#tome"}, only=("up", "north", "south", "west", "east"))
            for f in ("north", "south"):
                e["faces"][f]["uv"] = [a, 0, b, (top - 15.95) * 8]
            for f in ("west", "east"):
                e["faces"][f]["uv"] = [0, 0, 9, (top - 15.95) * 8]
            out.append(e)
    out.append({**box([x0, 16.6, z0], [x1, 16.6, z1], "#tomeglow", only=("up",)), **LIT})
    out += [box([7.75, 16.1, z0 - .1], [8.25, 16.16, z1 - 2], "#ribbon", uv=[0, 0, 2, 12]), box([7.75, 15.7, z0 - 1.5], [8.25, 15.98, z0 - .1], "#ribbon", uv=[0, 0, 2, 4])]
    return out


def frame():
    im = planks(9)
    for i in range(S):
        put(im, i, 0, EBONY[4]); put(im, 0, i, EBONY[4]); put(im, S - 1, i, EBONY[1]); put(im, i, S - 1, EBONY[1])
    for i in range(3, S - 3, 4):       # small inlaid diamonds along the rim
        for x, y in ((i, 0), (i, S - 1), (0, i), (S - 1, i)):
            put(im, x, y, GOLD[2])
    return im


def metal():
    im = Image.new("RGBA", (16, 16))
    r = random.Random(2)
    for x in range(16):
        for y in range(16):
            t = 2 if r.random() < .6 else 1
            if x % 4 == 0 or y % 4 == 0:
                t = 3
            if x % 4 == 3 or y % 4 == 3:
                t = 0 if r.random() < .5 else 1
            put(im, x, y, GOLD[t])
    return im


def feather_plate():
    im = Image.new("RGBA", (16, 16))
    r = random.Random(4)
    for x in range(16):
        for y in range(16):
            v = (x + (y // 3) * 2) % 4
            put(im, x, y, [(24, 22, 34), (34, 32, 48), (47, 46, 70), (18, 16, 26)][v] if r.random() > .06 else (70, 74, 112))
    return im


def sheet():
    im = Image.new("RGBA", (128, 128))
    r = random.Random(11)
    for x in range(8):
        for y in range(8):
            put(im, x, y, (255, 255, 255))
            put(im, 8 + x, y, [(236, 224, 192), (214, 198, 160), (246, 238, 212), (198, 180, 142)][(x + (r.random() < .12)) % 4])
    # a written page, 8x12 at (16,0)
    for x in range(8):
        for y in range(12):
            c = (244, 234, 206) if (x, y) not in ((0, 0), (7, 11)) else (222, 206, 170)
            if 1 <= x <= 6 and y % 2 == 1 and 0 < y < 11 and r.random() < .74:
                c = (112, 88, 120)
            put(im, 16 + x, y, c)
    # cover, 10x14 at (24,0), grey leather; its gold work at (36,0)
    for x in range(10):
        for y in range(14):
            g = 178 + r.randrange(-14, 14)
            if x in (0, 9) or y in (0, 13):
                g = 118
            elif x == 1 or y == 1:
                g = 226
            put(im, 24 + x, y, (g, g, g))
            d = abs(x - 4.5) + abs(y - 6.5) * .8
            if (x in (0, 9) and y in (0, 1, 12, 13)) or (y in (0, 13) and x in (0, 1, 8, 9)):
                put(im, 36 + x, y, GOLD[2])
            elif 2.6 < d < 3.7:
                put(im, 36 + x, y, GOLD[3] if x < 5 else GOLD[1])
            elif d < 1.2:
                put(im, 36 + x, y, GOLD[3])
    # spines: eight bindings, 3 and 4 texels wide; leather y=16, gold y=30, rune light y=44
    for w, ox, step in ((3, 0, 4), (4, 40, 5)):
        for i in range(8):
            x0 = ox + i * step
            bands = [[1, 10], [2, 3, 9], [0, 11], [1, 4, 7, 10], [3, 8], [0, 1, 10, 11], [5, 6], [2, 9]][i]
            for x in range(w):
                for y in range(12):
                    g = [196, 238, 150, 120][x] if w == 4 else [190, 232, 128][x]
                    if y in (0, 11):
                        g = int(g * .72)
                    if y - 1 in bands:
                        g = int(g * .66)
                    g += r.randrange(-8, 9)
                    put(im, x0 + x, 16 + y, (g, g, g))
                    if y in bands:
                        put(im, x0 + x, 30 + y, GOLD[[2, 3, 1, 0][x]])
            free = [y for y in range(2, 10) if y not in bands]
            mid = free[len(free) // 2]
            for x, y in [(1, mid)] + ([(1, mid - 1), (1, mid + 1)] if i % 2 else [(1, mid - 1)]) + ([(2, mid), (2, mid + 1)] if w == 4 else [(2, mid)]):
                if y in free:
                    put(im, x0 + x, 44 + y, (255, 255, 255))
    # soft round light 32x32 at (0,64), soft streak 8x32 at (32,64), star 16x16 at (64,64)
    for x in range(32):
        for y in range(32):
            v = max(0, 1 - math.hypot(x - 15.5, y - 15.5) / 15.5) ** 2.2
            put(im, x, 64 + y, (255, 255, 255), int(255 * v))
    for x in range(8):
        for y in range(32):
            v = max(0, 1 - abs(x - 3.5) / 4) ** 1.4
            put(im, 32 + x, 64 + y, (255, 255, 255), int(255 * v))
    for x in range(16):
        for y in range(16):
            dx, dy = abs(x - 7.5), abs(y - 7.5)
            v = max(0, 1 - (dx * 3 + dy) / 8.5) + max(0, 1 - (dy * 3 + dx) / 8.5) + max(0, 1 - math.hypot(dx, dy) / 3.2)
            put(im, 64 + x, 64 + y, (255, 255, 255), int(255 * min(1, v)))
    # black feather 6x16 at (48,64)
    for y in range(16):
        half = [0, 1, 1, 2, 2, 2, 2, 2, 2, 2, 2, 1, 1, 1, 0, 0][y]
        for x in range(-half, half + 1):
            c = (120, 116, 156) if x == 0 else (30, 28, 44) if (x + y) % 3 else (58, 54, 88)
            put(im, 51 + x, 64 + y, c)
    # feather texture for wings, 16x16 at (84,64): barbs running to the trailing edge
    for x in range(16):
        for y in range(16):
            v = (x + y // 4) % 4
            c = [(26, 24, 38), (40, 37, 58), (60, 56, 92), (20, 18, 30)][v]
            edge = 15 - (x % 4 == 3) * 2 - (x % 4 == 0)
            if y <= edge:
                put(im, 84 + x, 64 + y, c if r.random() > .08 else (92, 88, 142))
    return im


def save(im, rel):
    p = A / "textures" / rel
    p.parent.mkdir(parents=True, exist_ok=True)
    im.save(p)
    return im


def js(path, obj):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(obj, indent=2) + "\n", encoding="utf-8", newline="\n")


def box(a, b, tex, cull=(), uv=None, only=None):
    faces = {}
    for f in ("down", "up", "north", "south", "west", "east"):
        if only and f not in only:
            continue
        t = tex[f] if isinstance(tex, dict) and f in tex else tex["*"] if isinstance(tex, dict) else tex
        faces[f] = {"texture": t}
        if uv:
            faces[f]["uv"] = uv
        if f in cull:
            faces[f]["cullface"] = f
    return {"from": a, "to": b, "faces": faces}


def design(paper="midnight"):
    """Every texture, and the block model's elements."""
    texs = {
        "block/raven_shelf_side.png": side(), "block/raven_shelf_frame.png": frame(),
        "block/raven_shelf_inner.png": planks(21, dark=1), "block/raven_shelf_metal.png": metal(),
        "block/raven_shelf_feathers.png": feather_plate(), "entity/raven_shelf.png": sheet(),
    }
    texs["block/raven_shelf_tome.png"], texs["block/raven_shelf_tome_glow.png"] = tome(paper)
    texs["block/raven_shelf_edge.png"], texs["block/raven_shelf_cover.png"], texs["block/raven_shelf_sole.png"] = pages_edge(paper), cover(), sole_bed()
    gold, bird, texs["block/raven_shelf_sole_glow.png"] = sigil()
    for name, layers in (("wing", wing()), ("tail", tail()), ("lid", lid_bed()), ("sole", (gold, bird))):
        for i, im in enumerate(layers):
            texs[f"block/raven_shelf_{name}_{i}.png"] = im
            texs[f"block/raven_shelf_{name}_{i}_under.png"] = under(im)

    side_t, fr, inn, me, fe = "#side", "#frame", "#inner", "#metal", "#feathers"
    el = []
    # Lid and floor: a rim of four bars around a panel that lies deeper.
    for y0, y1, out, inside in ((0, 1, "down", "up"), (15, 16, "up", "down")):
        for a, b, cull in (([0, y0, 0], [16, y1, 1], ()), ([0, y0, 15], [16, y1, 16], ("south",)), ([0, y0, 1], [1, y1, 15], ("west",)), ([15, y0, 1], [16, y1, 15], ("east",))):
            el.append(box(a, b, {"*": side_t, "north": fr, inside: inn}, (out,) + cull))
        d0, d1 = (.6, 1) if y0 == 0 else (15, 15.4)
        el.append(box([1, d0, 1], [15, d1, 15], {"*": side_t, "down": "#sole", inside: inn}, (out,), only=("up", "down")))
    # The walls sit back behind a rim, and the wings and the tail lie in that recess.
    deep = .6
    for x0, x1, out, inside in ((0, 1, "west", "east"), (15, 16, "east", "west")):
        el += [box([x0, 1, 0], [x1, 15, 1], {"*": side_t, "north": fr, inside: inn}, (out,), only=("north", "south", "west", "east")),
               box([x0, 1, 15], [x1, 15, 16], {"*": side_t, inside: inn}, (out, "south"), only=("north", "south", "west", "east"))]
        w0, w1 = (deep, 1) if x0 == 0 else (15, 16 - deep)
        el.append(box([w0, 1, 1], [w1, 15, 15], {"*": side_t, inside: inn}, (out,), only=("west", "east")))
    el += [box([1, 1, 15], [15, 15, 16 - deep], {"*": side_t, "north": inn}, ("south",), only=("north", "south"))]

    def layer(face, depth, tex):
        """A whole-face picture at a depth in from that face; the front of the shelf is always at the picture's left."""
        a, b = [0, 0, 0], [16, 16, 16]
        i = {"west": 0, "east": 0, "south": 2, "up": 1, "down": 1}[face]
        a[i] = b[i] = round(depth if face in ("west", "down") else 16 - depth, 3)
        e = box(a, b, tex, (face,), uv={"east": [16, 0, 0, 16], "down": [16, 16, 0, 0]}.get(face, [0, 0, 16, 16]), only=(face,))
        return e

    for face, name, depths in (("west", "wing", (.42, .20, -.04)), ("east", "wing", (.42, .20, -.04)), ("south", "tail", (.42, .20, -.04)),
                               ("up", "lid", (.44, .22)), ("down", "sole", (.30, -.04))):
        for i, depth in enumerate(depths):
            el += [layer(face, depth + .11, f"#{name}{i}u"), layer(face, depth, f"#{name}{i}")]
    el.append({**layer("down", .46, "#soleglow"), **LIT})
    el += book_boxes(me)
    # clasps that hold them: a gold setting with an amethyst
    el += [
        box([-.35, 11.6, 2.6], [.5, 13.6, 4.6], me, uv=[0, 0, 4, 4]), box([-.6, 12.1, 3.1], [.3, 13.1, 4.1], "#eye", uv=[2, 2, 5, 5]),
        box([15.5, 11.6, 2.6], [16.35, 13.6, 4.6], me, uv=[0, 0, 4, 4]), box([15.7, 12.1, 3.1], [16.6, 13.1, 4.1], "#eye", uv=[2, 2, 5, 5]),
        box([6.7, 11.2, 15.5], [9.3, 13.8, 16.4], me, uv=[0, 0, 5, 5]), box([7.3, 11.8, 15.7], [8.7, 13.2, 16.7], "#eye", uv=[2, 2, 6, 6]),
    ]
    q = .3
    for x in (0, 1):
        for y in (0, 1):
            for z in (0, 1):
                a = [-q if not v else 14.3 for v in (x, y, z)]
                b = [1.7 if not v else 16 + q for v in (x, y, z)]
                el.append(box(a, b, me, uv=[0, 0, 4, 4]))
    # the raven's head on the crest, beak down over the books
    el += [
        box([6.6, 14.1, -1.5], [9.4, 16.7, .6], fe, uv=[0, 0, 6, 6]),
        box([7.0, 13.6, -.9], [9.0, 14.2, .2], fe, uv=[0, 0, 4, 2]),
        {**box([7.35, 14.2, -3.6], [8.65, 15.3, -1.4], me, uv=[1, 1, 3, 3]),
         "rotation": {"origin": [8, 15, -1.5], "axis": "x", "angle": -22.5}},
        box([6.35, 15.1, -1.1], [6.65, 15.8, -.4], "#eye", uv=[0, 0, 1, 1]),
        box([9.35, 15.1, -1.1], [9.65, 15.8, -.4], "#eye", uv=[0, 0, 1, 1]),
        # swept feathers behind it along the rim
        box([3.2, 15.3, -.5], [6.6, 16.45, .4], fe, uv=[0, 0, 7, 2]),
        box([9.4, 15.3, -.5], [12.8, 16.45, .4], fe, uv=[0, 0, 7, 2]),
        box([4.4, 14.6, -.35], [6.6, 15.3, .3], fe, uv=[0, 0, 5, 2]),
        box([9.4, 14.6, -.35], [11.6, 15.3, .3], fe, uv=[0, 0, 5, 2]),
    ]
    return texs, el


def main():
    texs, el = design()
    for k, v in texs.items():
        save(v, k)
    b = "foxstweaks:block/raven_shelf_"
    js(A / "models/block/raven_bookshelf.json", {
        "parent": "minecraft:block/block", "render_type": "minecraft:cutout",
        "textures": {"particle": b + "side", "side": b + "side", "cover": b + "cover", "edge": b + "edge", "tome": b + "tome", "tomeglow": b + "tome_glow",
                     "sole": b + "sole", "soleglow": b + "sole_glow", "ribbon": "minecraft:block/purple_wool", "frame": b + "frame", "inner": b + "inner",
                     "metal": b + "metal", "feathers": b + "feathers", "eye": "minecraft:block/amethyst_block", 
                     **{f"{n}{i}{u and 'u'}": f"{b}{n}_{i}{u}" for n, c in LAYERS for i in range(c) for u in ("", "_under")}},
        "elements": el})
    # In a GUI the block entity is not drawn, so the item gets still books of its own.
    r = random.Random(5)
    books = []
    for y0 in (1, 8.5):
        x = 1.0
        for w in r.sample([1.5] * 4 + [2.0] * 4, 8):
            h = r.choice([5, 5.5, 6])
            books.append(box([x + .03, y0, 1.4], [x + w - .03, y0 + h, 6.4], r.choice(["#g", "#r", "#p", "#p", "#k"]), uv=[0, 0, w * 2, h * 2],
                             only=("north", "up", "east", "west")))
            x += w
    books.append(box([1, 7.5, .8], [15, 8.5, 15], "#frame", only=("north", "up", "down")))
    js(A / "models/item/raven_bookshelf.json", {
        "parent": "foxstweaks:block/raven_bookshelf",
        "textures": {"g": "minecraft:block/green_concrete", "r": "minecraft:block/red_nether_bricks", "p": "minecraft:block/purple_wool", "k": "minecraft:block/black_wool"},
        "elements": el + books})
    js(A / "blockstates/raven_bookshelf.json", {"variants": {
        f"facing={f}": {"model": "foxstweaks:block/raven_bookshelf", **({"y": y} if y else {})}
        for f, y in (("north", 0), ("east", 90), ("south", 180), ("west", 270))}})

    cond = [{"type": "neoforge:mod_loaded", "modid": "apothic_enchanting"}]
    js(D / "foxstweaks/loot_table/blocks/raven_bookshelf.json", {
        "neoforge:conditions": cond, "type": "minecraft:block",
        "pools": [{"rolls": 1, "entries": [{"type": "minecraft:item", "name": "foxstweaks:raven_bookshelf", "functions": [
            {"function": "minecraft:copy_components", "source": "block_entity", "include": ["foxstweaks:raven_shelf"]}]}],
            "conditions": [{"condition": "minecraft:survives_explosion"}]}]})
    js(D / "foxstweaks/recipe/raven_bookshelf.json", {
        "neoforge:conditions": cond, "type": "minecraft:crafting_shaped", "category": "building",
        "pattern": ["SNS", "BRB", "OBO"],
        "key": {"S": {"item": "minecraft:echo_shard"}, "N": {"item": "minecraft:nether_star"}, "B": {"tag": "c:bookshelves"},
                "R": {"item": "apothic_enchanting:raven_enchanting_table"}, "O": {"item": "minecraft:crying_obsidian"}},
        "result": {"id": "foxstweaks:raven_bookshelf", "count": 1}})
    js(D / "foxstweaks/tags/block/raven_shelf_readers.json", {"values": [{"id": i, "required": False} for i in (
        "enchantinginfuser:enchanting_infuser", "enchantinginfuser:advanced_enchanting_infuser",
        "create_enchantment_industry:infuser")]})
    axe = D / "minecraft/tags/block/mineable/axe.json"
    t = json.loads(axe.read_text(encoding="utf-8"))
    if not any(v["id"] == "foxstweaks:raven_bookshelf" for v in t["values"]):
        t["values"].append({"id": "foxstweaks:raven_bookshelf", "required": False})
        js(axe, t)

    if len(sys.argv) > 1:
        out = Image.new("RGBA", (3180, 800), (90, 90, 96, 255))
        for k, (name, count) in enumerate(LAYERS):
            flat = texs["block/raven_shelf_sole.png"].copy() if name == "sole" else side()
            if name == "sole":
                flat.alpha_composite(texs["block/raven_shelf_sole_glow.png"])
            for i in range(count):
                t = texs[f"block/raven_shelf_{name}_{i}.png"]
                flat = flat.resize(t.size, 0)
                flat.alpha_composite(t)
            out.paste(flat.resize((768, 768), 0), (16 + 790 * k, 16))
        out.save(sys.argv[1])


if __name__ == "__main__":
    main()
