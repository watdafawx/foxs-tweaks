"""Makes a GIF of the frames client/dev/WireWorldShot leaves, one per tick:

  uv run --with pillow python tools/wires/clip.py <folder with clip1-0000.png ...> clip1 out.gif [step]
"""
import sys
from pathlib import Path

from PIL import Image

folder, name, out = Path(sys.argv[1]), sys.argv[2], sys.argv[3]
step = int(sys.argv[4]) if len(sys.argv) > 4 else 2
files = sorted(folder.glob(f"{name}-*.png"))[::step]
if not files:
    sys.exit(f"no {name}-*.png in {folder}")
pictures = [Image.open(f).convert("RGB") for f in files]
# One palette for all, from a few of them side by side: a palette per frame flickers.
few = pictures[:: max(1, len(pictures) // 8)]
strip = Image.new("RGB", (few[0].width, few[0].height * len(few)))
for i, picture in enumerate(few):
    strip.paste(picture, (0, i * picture.height))
# By coverage, not by count: small bright lines would lose their colour to the grass.
palette = strip.quantize(255, method=Image.Quantize.MAXCOVERAGE)
frames = [p.quantize(palette=palette, dither=Image.Dither.NONE) for p in pictures]
frames[0].save(out, save_all=True, append_images=frames[1:], duration=50 * step, loop=0, optimize=False)
print(out, len(frames), "frames", Path(out).stat().st_size // 1024, "KB")
