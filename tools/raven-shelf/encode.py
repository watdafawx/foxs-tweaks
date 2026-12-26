"""Turns the .mjpeg clips of client/dev/RavenShelfCheck into MP4s, with the captions it logged.

    uv run --with imageio-ffmpeg --with pillow python tools/raven-shelf/encode.py <pulled folder> <out folder> [clip prefix ...]
    uv run --with pillow python tools/raven-shelf/encode.py --sheet <pulled folder> <out folder> [clip prefix ...]
"""
import io
import subprocess
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

FPS = 30


def frames(path):
    """Whole JPEGs of a concatenated file. FF D9 cannot occur inside scan data, and these have no thumbnails."""
    data, at = path.read_bytes(), 0
    while True:
        start = data.find(b'\xff\xd8', at)
        end = data.find(b'\xff\xd9', start)
        if start < 0 or end < 0:
            return
        yield data[start:end + 2]
        at = end + 2


def captions(folder):
    out = {}
    f = folder / 'captions.txt'
    for line in f.read_text(encoding='utf-8').splitlines() if f.exists() else ():
        name, frame, text = line.split('|', 2)
        out.setdefault(name, []).append((int(frame), text))
    return out


def label(image, text, alpha):
    font = ImageFont.truetype('C:/Windows/Fonts/georgia.ttf', image.height // 27)
    layer = Image.new('RGBA', image.size)
    d = ImageDraw.Draw(layer)
    box = d.textbbox((0, 0), text, font=font)
    x, y = (image.width - box[2]) // 2, int(image.height * 0.9)
    d.text((x, y), text, font=font, fill=(240, 232, 255, int(255 * alpha)), stroke_width=3, stroke_fill=(12, 6, 22, int(220 * alpha)))
    return Image.alpha_composite(image.convert('RGBA'), layer).convert('RGB')


def encode(path, out, notes):
    import imageio_ffmpeg
    target = out / ('raven-shelf-' + path.stem + '.mp4')
    p = None
    for i, jpg in enumerate(frames(path)):
        image = Image.open(io.BytesIO(jpg)).convert('RGB')
        now = [n for n in notes if n[0] <= i]
        if now:
            start = now[-1][0]
            nxt = min([n[0] for n in notes if n[0] > i] + [start + 105])
            a = min(1, (i - start + 1) / 8, (nxt - i) / 8)
            if a > 0:
                image = label(image, now[-1][1], a)
        if p is None:
            p = subprocess.Popen([imageio_ffmpeg.get_ffmpeg_exe(), '-y', '-loglevel', 'error', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-s', f'{image.width}x{image.height}',
                                  '-r', str(FPS), '-i', '-', '-c:v', 'libx264', '-preset', 'medium', '-crf', '18', '-pix_fmt', 'yuv420p', '-threads', '6',
                                  '-movflags', '+faststart', str(target)], stdin=subprocess.PIPE)
        p.stdin.write(image.tobytes())
    p.stdin.close()
    return f'{target} {i + 1} frames exit {p.wait()}'


def sheet(path, out, count=12, cols=3):
    all_frames = list(frames(path))
    picks = [all_frames[int(k * (len(all_frames) - 1) / (count - 1))] for k in range(count)]
    w, h = 640, 360
    board = Image.new('RGB', (cols * w, (count + cols - 1) // cols * h))
    for k, jpg in enumerate(picks):
        board.paste(Image.open(io.BytesIO(jpg)).convert('RGB').resize((w, h)), (k % cols * w, k // cols * h))
    board.save(out / ('sheet-' + path.stem + '.jpg'), quality=88)
    return f'{path.stem}: {len(all_frames)} frames'


if __name__ == '__main__':
    args = [a for a in sys.argv[1:] if a != '--sheet']
    folder, out = Path(args[0]), Path(args[1])
    out.mkdir(parents=True, exist_ok=True)
    notes = captions(folder)
    clips = [p for p in sorted(folder.glob('*.mjpeg')) if not args[2:] or any(p.stem.startswith(a + '-') for a in args[2:])]
    with ThreadPoolExecutor(3) as pool:
        for r in pool.map(lambda p: sheet(p, out) if '--sheet' in sys.argv else encode(p, out, notes.get(p.stem, [])), clips):
            print(r)
