"""Generates the Minecraft-style pixel effects for hologram PIXEL layers.

Run from the repo root:  uv run --with pillow python tools/pixelfx-mc/gen.py
Writes <name>.png (sprite sheet) + <name>.json ({w, h, n, ms, cols}) into
src/main/resources/assets/foxstweaks/pixelfx/. Every effect is a pure function of the frame, and every particle's
position depends on (frame / n + phase) mod 1, so the last frame runs straight back into the first.
These sheets are our own work (not PixelFX); they ship under the mod's license.
"""
import json
import math
import os
import random

from PIL import Image

OUT = os.path.join("src", "main", "resources", "assets", "foxstweaks", "pixelfx")
TAU = math.pi * 2


def hexc(s):
    s = s.lstrip("#")
    return tuple(int(s[i:i + 2], 16) for i in (0, 2, 4))


class Frame:
    def __init__(self, w, h):
        self.w, self.h = w, h
        self.img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
        self.px = self.img.load()

    def put(self, x, y, col, a=1.0):
        x, y = int(round(x)), int(round(y))
        if 0 <= x < self.w and 0 <= y < self.h and a > 0.02:
            r, g, b = hexc(col) if isinstance(col, str) else col
            alpha = int(255 * max(0.0, min(1.0, a)))
            if alpha >= self.px[x, y][3]:
                self.px[x, y] = (r, g, b, alpha)

    def sprite(self, x, y, rows, palette, a=1.0):
        """rows: strings; each char maps through palette (space / '.' = empty)."""
        for j, row in enumerate(rows):
            for i, ch in enumerate(row):
                if ch in palette:
                    self.put(x + i, y + j, palette[ch], a)


def fade(t, fin=0.12, fout=0.2):
    if t < fin:
        return t / fin
    if t > 1 - fout:
        return (1 - t) / fout
    return 1.0


def lerp_col(a, b, t):
    a, b = hexc(a), hexc(b)
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


# ---------------------------------------------------------------- effects

def soul_fire(f, n, fr):
    w, h = fr.w, fr.h
    cx = (w - 1) / 2
    for x in range(w):
        d = abs(x - cx) / (w * 0.42)
        if d >= 1:
            continue
        base = (h - 8) * (1 - d * d)
        wob = 0.72 + 0.18 * math.sin(TAU * (f / n * 2 + x * 0.61)) + 0.1 * math.sin(TAU * (f / n * 3 + x * 1.37))
        top = base * wob
        for y in range(int(top) + 1):
            r = y / max(1.0, top)
            if d < 0.28 and r < 0.45:
                col = "#d8ffff"
            elif r < 0.55:
                col = lerp_col("#7ff6ff", "#2cc7d6", r / 0.55)
            else:
                col = lerp_col("#2cc7d6", "#0f6f7e", (r - 0.55) / 0.45)
            fr.put(x, h - 2 - y, col, 1.0 if r < 0.85 else 0.75)
    for x in range(2, w - 2):  # soul sand rim
        fr.put(x, h - 1, "#5a4232")
    rnd = random.Random(7)
    for i in range(5):
        p = rnd.random()
        t = (f / n + p) % 1
        x = cx + (rnd.random() - 0.5) * w * 0.6 + math.sin(TAU * (t * 2 + p)) * 1.5
        fr.put(x, h - 6 - t * (h - 6), "#a8fbff", fade(t))


GLYPHS = [
    ["X.X", ".X.", "X.X", ".X.", "X.X"], ["XXX", "X..", "XX.", "X..", "X.."], ["X..", "X.X", "XXX", "..X", "..X"],
    ["XXX", "..X", ".X.", "X..", "XXX"], [".X.", "X.X", "X.X", "XXX", "X.X"], ["X.X", "X.X", ".X.", ".X.", "X.X"],
    ["XX.", "X.X", "XX.", "X..", "X.."], ["..X", ".X.", "XXX", ".X.", "X.."],
]


def enchant(f, n, fr):
    rnd = random.Random(11)
    cx, cy = fr.w / 2, fr.h * 0.62
    cols = ["#ffffff", "#e2d1ff", "#b48cff", "#8a5cff"]
    for i in range(9):
        p = i / 9 + rnd.random() * 0.05
        ang = i / 9 * TAU + rnd.random() * 0.4
        g = GLYPHS[rnd.randrange(len(GLYPHS))]
        col = cols[rnd.randrange(len(cols))]
        t = (f / n + p) % 1
        r = 14 * (1 - t) + 1
        x = cx + math.cos(ang) * r - 1
        y = cy - math.sin(ang) * r * 0.9 + t * 5 - 3
        fr.sprite(x, y, g, {"X": col}, fade(t, 0.15, 0.25))


def redstone(f, n, fr):
    rnd = random.Random(3)
    shades = ["#ff2a2a", "#d40000", "#9e0000", "#6e0000"]
    for i in range(13):
        p = rnd.random()
        x0 = 3 + rnd.random() * (fr.w - 6)
        col = shades[rnd.randrange(len(shades))]
        t = (f / n + p) % 1
        y = fr.h - 3 - t * fr.h * 0.6
        x = x0 + math.sin(TAU * (t + p)) * 1.2
        size = 2 if t < 0.55 else 1
        for dx in range(size):
            for dy in range(size):
                fr.put(x + dx, y + dy, col, fade(t, 0.1, 0.35))
    for x in range(2, fr.w - 2):  # dust line on the floor
        if (x * 7) % 5 != 0:
            fr.put(x, fr.h - 1, "#8b0000" if x % 3 else "#ff3030")


def ender(f, n, fr):
    rnd = random.Random(5)
    cx, cy = fr.w / 2, fr.h / 2
    cols = ["#e79cff", "#cc33ff", "#9a1fd6", "#6a0fa0", "#ffffff"]
    for i in range(18):
        p = rnd.random()
        a0 = rnd.random() * TAU
        col = cols[rnd.randrange(len(cols))]
        t = (f / n + p) % 1
        r = 14 * (1 - t)
        ang = a0 + t * TAU * 0.75
        x = cx + math.cos(ang) * r
        y = cy + math.sin(ang) * r * 0.85
        fr.put(x, y, col, fade(t, 0.15, 0.1))
        if t < 0.5:
            fr.put(x + 1, y, col, fade(t, 0.15, 0.1) * 0.7)
    pulse = 0.6 + 0.4 * math.sin(TAU * f / n)
    fr.sprite(cx - 2, cy - 2, [".X.", "XOX", ".X."], {"X": "#9a1fd6", "O": "#f2c6ff"}, pulse)


def bubbles(f, n, fr):
    rnd = random.Random(9)
    small = ["XX", "XO"]
    mid = [".XX.", "XO.X", "X..X", ".XX."]
    big = [".XXX.", "XO..X", "X...X", "X...X", ".XXX."]
    for i in range(8):
        p = rnd.random()
        x0 = 2 + rnd.random() * (fr.w - 8)
        spr = [small, mid, big][rnd.randrange(3)]
        t = (f / n + p) % 1
        y = fr.h - 4 - t * (fr.h - 4)
        x = x0 + math.sin(TAU * (t * 2 + p)) * 1.5
        if t > 0.92:
            for dx, dy in ((-1, -1), (2, -1), (-1, 2), (2, 2)):
                fr.put(x + dx, y + dy, "#e6f4ff", 0.8)
        else:
            fr.sprite(x, y, spr, {"X": "#a9d5ff", "O": "#ffffff"}, fade(t, 0.08, 0.05))


HEART = [".RR.RR.", "RWRRRRR", "RRRRRRR", ".RRRRR.", "..RRR..", "...R..."]


def hearts(f, n, fr):
    rnd = random.Random(2)
    for i in range(4):
        p = i / 4 + rnd.random() * 0.1
        x0 = 2 + rnd.random() * (fr.w - 10)
        t = (f / n + p) % 1
        y = fr.h - 7 - t * (fr.h - 8)
        x = x0 + math.sin(TAU * (t + p)) * 2
        fr.sprite(x, y, HEART, {"R": "#ff2020", "W": "#ffb4b4"}, fade(t, 0.12, 0.3))


ORB = [".DDD.", "DLLLD", "DLWLD", "DLLLD", ".DDD."]


def xp(f, n, fr):
    rnd = random.Random(4)
    for i in range(5):
        p = rnd.random()
        x = 3 + i * (fr.w - 8) / 4
        t = (f / n + p) % 1
        y = fr.h - 7 - abs(math.sin(TAU * t)) * 9 - rnd.random() * 6
        c = 0.5 + 0.5 * math.sin(TAU * (f / n + p))
        fr.sprite(x, y, ORB, {"D": "#3b7300", "L": lerp_col("#b8ff2a", "#f6ff6a", c), "W": "#ffffff"})


def sculk(f, n, fr):
    cx, cy = (fr.w - 1) / 2, (fr.h - 1) / 2
    for k in range(2):
        t = (f / n + k * 0.5) % 1
        r = 1.5 + t * 14
        for y in range(fr.h):
            for x in range(fr.w):
                d = math.hypot(x - cx, (y - cy) * 1.15)
                if abs(d - r) < 0.55:
                    fr.put(x, y, "#2af2e0" if (x + y) % 2 else "#0fb8b0", 1 - t)
    pulse = 0.55 + 0.45 * math.sin(TAU * f / n)
    fr.sprite(cx - 2.5, cy - 2.5, ["DCCCD", "CBGBC", "CGWGC", "CBGBC", "DCCCD"],
              {"D": "#0b3b44", "C": "#0f5560", "B": "#127a80", "G": lerp_col("#0f8f8a", "#3bfff0", pulse), "W": "#d8fffb"})


LEAF_A = ["GL", "LG"]
LEAF_B = ["GL.", "LGL"]


def leaves(f, n, fr):
    rnd = random.Random(6)
    greens = [("#3f7d1f", "#6fb53c"), ("#4e8f2a", "#8acb4a"), ("#2f6418", "#5aa032")]
    for i in range(11):
        p = rnd.random()
        x0 = rnd.random() * fr.w
        g, l = greens[rnd.randrange(len(greens))]
        spr = LEAF_A if rnd.random() < 0.5 else LEAF_B
        t = (f / n + p) % 1
        y = -2 + t * (fr.h + 2)
        x = x0 + math.sin(TAU * (t * 2 + p)) * 3
        fr.sprite(x, y, spr, {"G": g, "L": l}, fade(t, 0.1, 0.15))


def snow(f, n, fr):
    rnd = random.Random(8)
    for i in range(20):
        p = rnd.random()
        x0 = rnd.random() * fr.w
        big = rnd.random() < 0.3
        t = (f / n + p) % 1
        y = -2 + t * (fr.h + 2)
        x = x0 + math.sin(TAU * (t + p)) * 1.5
        a = fade(t, 0.08, 0.12)
        if big:
            fr.sprite(x - 1, y - 1, [".W.", "WSW", ".W."], {"W": "#dff1ff", "S": "#ffffff"}, a)
        else:
            fr.put(x, y, "#ffffff", a)


EFFECTS = [
    ("soul-fire", 24, 32, 16, 70, soul_fire),
    ("enchant", 32, 32, 24, 60, enchant),
    ("redstone", 24, 32, 20, 60, redstone),
    ("ender", 32, 32, 24, 60, ender),
    ("bubbles", 24, 32, 20, 70, bubbles),
    ("hearts", 32, 32, 24, 60, hearts),
    ("xp", 32, 32, 16, 70, xp),
    ("sculk", 32, 32, 20, 60, sculk),
    ("leaves", 32, 32, 24, 70, leaves),
    ("snow", 32, 32, 24, 70, snow),
]


def main():
    cols = 8
    for name, w, h, n, ms, fn in EFFECTS:
        rows = (n + cols - 1) // cols
        sheet = Image.new("RGBA", (w * cols, h * rows), (0, 0, 0, 0))
        for f in range(n):
            fr = Frame(w, h)
            fn(f, n, fr)
            sheet.paste(fr.img, (f % cols * w, f // cols * h))
        sheet.save(os.path.join(OUT, name + ".png"))
        with open(os.path.join(OUT, name + ".json"), "w", encoding="utf-8") as fh:
            json.dump({"w": w, "h": h, "n": n, "ms": ms, "cols": cols}, fh, separators=(",", ":"))
        print(name, sheet.size)


if __name__ == "__main__":
    main()
