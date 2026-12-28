"""Makes a GIF with captions and a mouse out of the pictures of `build.bat runMagnetFilterShow` (client/dev/MagnetShow).

    uv run --with pillow tools/magnet-gif.py <folder with the pictures and foxstweaks-magnet-show-report.txt> <out.gif>

A line of the text file: picture | ms | mouse x | mouse y | pressed (1 left, 2 right, 3 held) | caption.
"""
import sys
from collections import Counter
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFont

BAR = 84
FONT = "C:/Windows/Fonts/seguisb.ttf"
ARROW = [(0, 0), (0, 21), (5, 16), (9, 25), (13, 23), (9, 15), (16, 15)]
MOVE_MS, MOVE_STEPS = 280, 4
# Shaders make grass and sky flicker: a pixel stays as it was unless it changes by more than this.
CALM = 20


def caption(width, words):
    bar = Image.new("RGB", (width, BAR), (24, 26, 32))
    draw = ImageDraw.Draw(bar)
    font = ImageFont.truetype(FONT, 27)
    all = words.split()
    lines = [words]
    if draw.textlength(words, font) > width - 28:
        # Two lines of about the same length.
        splits = [(" ".join(all[:i]), " ".join(all[i:])) for i in range(1, len(all))]
        lines = min(splits, key=lambda s: max(draw.textlength(part, font) for part in s))
        if max(draw.textlength(part, font) for part in lines) > width - 28:
            sys.exit(f"caption too long: {words}")

    y = (BAR - 34 * len(lines)) // 2 - 3
    for line in lines:
        draw.text(((width - draw.textlength(line, font)) / 2, y), line, (255, 255, 255), font)
        y += 34
    return bar


def mouse(picture, x, y, press):
    draw = ImageDraw.Draw(picture)
    if press:
        colour = (255, 150, 40) if press == 2 else (255, 221, 64)
        draw.ellipse((x - 15, y - 15, x + 15, y + 15), outline=(20, 20, 20), width=6)
        draw.ellipse((x - 14, y - 14, x + 14, y + 14), outline=colour, width=4)
    draw.polygon([(x + dx, y + dy) for dx, dy in ARROW], fill=(255, 255, 255), outline=(0, 0, 0), width=2)


def calm(before, now):
    parts = ImageChops.difference(before, now).split()
    most = ImageChops.lighter(ImageChops.lighter(parts[0], parts[1]), parts[2])
    changed = most.point(lambda v: 255 if v > CALM else 0)
    # Another scene: nothing of the one before may shine through.
    if changed.histogram()[255] > now.width * now.height * 0.2:
        return now
    return Image.composite(now, before, changed)


def palette(frames):
    """By how often a colour is there, but not in proportion: else grass takes nearly all of it and a diamond turns green."""
    count = Counter()
    for frame in frames:
        for n, (r, g, b) in frame.resize((frame.width // 2, frame.height // 2), Image.NEAREST).getcolors(1 << 24):
            count[r >> 2, g >> 2, b >> 2] += n
    data = bytearray()
    for (r, g, b), n in count.items():
        data += bytes((r << 2 | 2, g << 2 | 2, b << 2 | 2)) * max(1, round(n ** 0.4))
    data += bytes((255, 255, 255)) * 50
    side = len(data) // 3
    return Image.frombytes("RGB", (side // 64, 64), bytes(data[:side // 64 * 64 * 3])).quantize(255, method=Image.MEDIANCUT, kmeans=2)


def main():
    folder, out = Path(sys.argv[1]), Path(sys.argv[2])
    frames, last, bars = [], None, {}

    for line in (folder / "foxstweaks-magnet-show-report.txt").read_text(encoding="utf-8").splitlines():
        name, ms, x, y, press, words = line.split("|", 5)
        ms, x, y, press = int(ms), int(x), int(y), int(press)
        shot = Image.open(folder / (name + ".png")).convert("RGB")
        if words not in bars:
            bars[words] = caption(shot.width, words)
        base = Image.new("RGB", (shot.width, shot.height + BAR))
        base.paste(shot, (0, 0))
        base.paste(bars[words], (0, shot.height))

        stops = [(ms, x, y)]
        if x >= 0 and last and press != 3 and last != (x, y):
            # Slows down towards the end, as a hand does.
            part = [1 - (1 - i / MOVE_STEPS) ** 2 for i in range(1, MOVE_STEPS + 1)]
            stops = [(MOVE_MS // MOVE_STEPS, round(last[0] + (x - last[0]) * p), round(last[1] + (y - last[1]) * p)) for p in part]
            stops[-1] = (max(ms - MOVE_MS, 80), x, y)

        for time, px, py in stops:
            frame = base.copy()
            if x >= 0:
                mouse(frame, px, py, press)
            frames.append((frame, time))
        last = (x, y) if x >= 0 else None

    for i in range(1, len(frames)):
        frames[i] = (calm(frames[i - 1][0], frames[i][0]), frames[i][1])

    # One palette for all: another one per picture makes still areas flicker and the file far bigger.
    colours = palette([frame for frame, _ in frames[:: max(1, len(frames) // 40)]])
    small = [frame.quantize(palette=colours, dither=Image.Dither.NONE) for frame, _ in frames]

    out.parent.mkdir(parents=True, exist_ok=True)
    small[0].save(out, save_all=True, append_images=small[1:], duration=[t // 10 * 10 for _, t in frames], loop=0, optimize=False, disposal=1)
    print(f"{out}: {len(frames)} frames, {sum(t for _, t in frames) / 1000:.0f} s, {out.stat().st_size / 1e6:.1f} MB, {small[0].size}")


main()
