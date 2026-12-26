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


def bottom():
    """The underside: a raven's footprint in a gold ring."""
    im = framed(planks(8))
    for x in range(S):
        for y in range(S):
            if abs(math.hypot(x - 15.5, y - 15.5) - 10.6) < .55:
                put(im, x, y, GOLD[2] if (x + y) % 7 == 0 else GOLD[1])
    toes = ((-34, 8.6), (0, 9.4), (34, 8.6), (180, 6))
    for deg, ln in toes:
        for k in range(int(ln * 4)):
            t = k / 4
            x, y = 15.5 + math.sin(math.radians(deg)) * t, 17.5 - math.cos(math.radians(deg)) * t
            claw = t > ln - 2
            for ox in ((0,) if claw else (0, 1)):
                put(im, int(x + ox * .9), int(y), GOLD[3] if claw else PLUME[4] if ox == 0 else PLUME[2])
    return im


def top():
    im = framed(planks(5))
    c = 15.5
    for x in range(S):
        for y in range(S):
            r = math.hypot(x - c, y - c)
            if abs(r - 10.4) < .5:
                put(im, x, y, GOLD[2] if (x + y) % 6 == 0 else GOLD[1])
            elif abs(r - 8.0) < .5:
                put(im, x, y, GOLD[1])
            elif r < 2.3:
                put(im, x, y, (118, 62, 170) if r < 1.3 else GOLD[2])
            elif 2.3 < r < 6.4 and min(abs(x - 15.5), abs(y - 15.5), abs(abs(x - 15.5) - abs(y - 15.5))) < .6:
                put(im, x, y, GOLD[1])
    return im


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


def main():
    texs = {
        "block/raven_shelf_side.png": side(), "block/raven_shelf_top.png": top(), "block/raven_shelf_bottom.png": bottom(), "block/raven_shelf_frame.png": frame(),
        "block/raven_shelf_inner.png": planks(21, dark=1), "block/raven_shelf_metal.png": metal(),
        "block/raven_shelf_feathers.png": feather_plate(), "entity/raven_shelf.png": sheet(),
    }
    for name, layers in (("wing", wing()), ("tail", tail())):
        for i, im in enumerate(layers):
            texs[f"block/raven_shelf_{name}_{i}.png"] = im
            texs[f"block/raven_shelf_{name}_{i}_under.png"] = under(im)
    for k, v in texs.items():
        save(v, k)

    side_t, top_t, fr, inn, me, fe = "#side", "#top", "#frame", "#inner", "#metal", "#feathers"
    el = [
        box([0, 0, 0], [16, 1, 16], {"*": side_t, "north": fr, "up": inn, "down": "#bottom"}, ("down", "south", "east", "west")),
        box([0, 15, 0], [16, 16, 16], {"*": side_t, "north": fr, "up": top_t, "down": inn}, ("up", "south", "east", "west")),
    ]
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
        i = {"west": 0, "east": 0, "south": 2}[face]
        a[i] = b[i] = round(depth if face == "west" else 16 - depth, 3)
        e = box(a, b, tex, (face,), uv=[16, 0, 0, 16] if face == "east" else [0, 0, 16, 16], only=(face,))
        return e

    for face, name in (("west", "wing"), ("east", "wing"), ("south", "tail")):
        for i, depth in enumerate((.42, .20, -.04)):
            el += [layer(face, depth + .11, f"#{name}{i}u"), layer(face, depth, f"#{name}{i}")]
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
    b = "foxstweaks:block/raven_shelf_"
    js(A / "models/block/raven_bookshelf.json", {
        "parent": "minecraft:block/block", "render_type": "minecraft:cutout",
        "textures": {"particle": b + "side", "side": b + "side", "top": b + "top", "frame": b + "frame", "inner": b + "inner",
                     "metal": b + "metal", "feathers": b + "feathers", "eye": "minecraft:block/amethyst_block", "bottom": b + "bottom",
                     **{f"{n}{i}{u and 'u'}": f"{b}{n}_{i}{u}" for n in ("wing", "tail") for i in range(3) for u in ("", "_under")}},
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
        "create_enchantment_industry:infuser", "create_enchantment_industry:blaze_enchanter",
        "create_enchantment_industry:classic_blaze_enchanter")]})
    axe = D / "minecraft/tags/block/mineable/axe.json"
    t = json.loads(axe.read_text(encoding="utf-8"))
    if not any(v["id"] == "foxstweaks:raven_bookshelf" for v in t["values"]):
        t["values"].append({"id": "foxstweaks:raven_bookshelf", "required": False})
        js(axe, t)

    if len(sys.argv) > 1:
        out = Image.new("RGBA", (2390, 800), (90, 90, 96, 255))
        for k, name in enumerate(("wing", "tail")):
            flat = side()
            for i in range(3):
                t = texs[f"block/raven_shelf_{name}_{i}.png"]
                flat.alpha_composite(t)
            out.paste(flat.resize((768, 768), 0), (16 + 790 * k, 16))
        out.paste(texs["block/raven_shelf_bottom.png"].resize((768, 768), 0), (1596, 16))
        out.save(sys.argv[1])


main()
