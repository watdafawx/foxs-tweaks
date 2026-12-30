"""Turns the item drawings in tools/wires/svg into the animated 32x32 item textures of Wires, and a preview of them:

  uv run --with pillow python tools/wires/icons.py [preview.png]

The drawings are flat polygons on a 32x32 grid, so they are drawn straight onto that grid (a pixel takes the colour at its centre): no
downscaling, no soft edges. The animation is read from the drawing: class "rN" lights a part up for half a turn, each with its own
delay; in the node, class "holo" bobs and "lit" glows.
"""
import re
import sys
import xml.etree.ElementTree as ET
from math import hypot
from pathlib import Path

from PIL import Image

HERE = Path(__file__).parent
OUT = HERE.parents[1] / "src/main/resources/assets/foxstweaks/textures/item"
NAMES = ["wire_tool", "wire_node"] + [f"wire_upgrade_{t}" for t in ("basic", "iron", "gold", "diamond", "netherite")]
FRAME_TICKS = 2


def inside(x, y, points):
    hit = False
    for (ax, ay), (bx, by) in zip(points, points[1:] + points[:1]):
        if (ay > y) != (by > y) and x < ax + (y - ay) / (by - ay) * (bx - ax):
            hit = not hit
    return hit


def distance(x, y, points):
    best = 99.0
    for (ax, ay), (bx, by) in zip(points, points[1:] + points[:1]):
        dx, dy = bx - ax, by - ay
        t = max(0.0, min(1.0, ((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy or 1)))
        best = min(best, hypot(x - ax - t * dx, y - ay - t * dy))
    return best


def rgb(colour):
    return tuple(bytes.fromhex(colour[1:]))


def paint(image, points, colour, alpha, stroke=None, width=0.0):
    for py in range(32):
        for px in range(32):
            x, y = px + 0.501, py + 0.502
            use = colour if inside(x, y, points) else None
            if stroke and distance(x, y, points) <= width / 2:
                use = stroke
            if use is None:
                continue
            old = image.getpixel((px, py))
            new = rgb(use)
            mix = alpha if old[3] else 1.0
            if old[3] == 0 and alpha < 0.5:
                continue
            image.putpixel((px, py), tuple(round(o + (n - o) * mix) for o, n in zip(old[:3], new)) + (255,))


def pulse(phase):
    """Up over the first quarter of a turn, down over the second, dark for the rest."""
    return phase * 4 if phase < 0.25 else max(0.0, 2 - phase * 4)


def frame(root, delays, turn, t):
    image = Image.new("RGBA", (32, 32))

    def walk(node, dx, dy, scale, alpha):
        classes = node.get("class", "").split()
        for name in classes:
            if name in delays:
                alpha *= pulse(((t + delays[name]) % turn) / turn)
        if "holo" in classes and 0.25 <= t / turn < 0.75:
            dy -= 1
        if "lit" in classes:
            alpha *= 1 - abs(2 * t / turn - 1)
        move = node.get("transform", "")
        if found := re.search(r"translate\(([-\d.]+)[ ,]+([-\d.]+)\)", move):
            dx, dy = dx + float(found[1]) * scale, dy + float(found[2]) * scale
        if found := re.search(r"scale\(([-\d.]+)\)", move):
            scale *= float(found[1])
        if node.tag.endswith("polygon") and alpha > 0.01:
            points = [(dx + float(x) * scale, dy + float(y) * scale) for x, y in (p.split(",") for p in node.get("points").split())]
            paint(image, points, node.get("fill"), alpha, node.get("stroke"), float(node.get("stroke-width", 0)) * scale)
        for child in node:
            walk(child, dx, dy, scale, alpha)

    walk(root, 0.0, 0.0, 1.0, 1.0)
    return image


def render(name):
    text = (HERE / "svg" / f"{name}.svg").read_text(encoding="utf-8")
    turn = float(re.search(r"animation:\s*[\w-]+\s+([\d.]+)s", text)[1])
    delays = {cls: float(seconds) for cls, seconds in re.findall(r"\.(r\d)\s*\{\s*animation-delay:\s*-([\d.]+)s", text)}
    count = round(turn * 20 / FRAME_TICKS)
    root = ET.fromstring(text)
    return [frame(root, delays, turn, i * turn / count) for i in range(count)]


def main():
    all_frames = {name: render(name) for name in NAMES}
    for name, frames in all_frames.items():
        strip = Image.new("RGBA", (32, 32 * len(frames)))
        for i, image in enumerate(frames):
            strip.paste(image, (0, 32 * i))
        strip.save(OUT / f"{name}.png")
        (OUT / f"{name}.png.mcmeta").write_text('{"animation": {"frametime": %d}}\n' % FRAME_TICKS, encoding="utf-8")

    if len(sys.argv) < 2:
        return

    # Three moments of each, large and at inventory size, on slot grey.
    sheet = Image.new("RGB", (len(NAMES) * 280 + 20, 3 * 280 + 80), "#8b8b8b")
    for column, frames in enumerate(all_frames.values()):
        for row in range(3):
            big = frames[row * len(frames) // 8].resize((256, 256), Image.NEAREST)
            sheet.paste(big, (20 + column * 280, 20 + row * 280), big)
        sheet.paste(frames[0], (20 + column * 280, 860), frames[0])
    sheet.save(sys.argv[1])


main()
