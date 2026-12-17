"""Supply AE2 states.png as an optional argument to regenerate the preview."""
import sys
from pathlib import Path
from PIL import Image, ImageChops

HERE = Path(__file__).resolve().parent
GUI = HERE.parents[1] / "src/main/resources/assets/foxstweaks/textures/gui"
SUN = """
.....##.....
.#...##...#.
..#......#..
....####....
...######...
##.######.##
##.#####+.##
...####++...
....++++....
..#......#..
.#...##...#.
.....##.....
"""
MOON = """
....###....
..####.....
.####......
.####......
####.......
#####......
#####......
.######..##
.#########+
..######++.
....++++...
"""
GEAR = """
.....##.....
.##..##..##.
.##########.
..########..
..##+..+##..
####....####
####....####
..+##..##+..
..########..
.##########.
.++..##..++.
.....++.....
"""
STAR = """
.....##.....
.....##.....
....####....
############
.##########.
..########..
...######...
..########..
..###++###..
..##....##..
..+......+..
"""
HOLLOW = """
.....##.....
.....##.....
....#..#....
#####..#####
.#........#.
..#......#..
...#....#...
..#..##..#..
..###..###..
..##....##..
..+......+..
"""
TICK = """
..........#.
.........###
........##+.
.......##+..
.#....##+...
###..##+....
.#####+.....
..###+......
...#+.......
"""

sheet = Image.new("RGBA", (96, 16))
for i, glyph in enumerate((SUN, MOON, GEAR, STAR, HOLLOW, TICK)):
    rows = glyph.split()
    width = len(rows[0])
    for y, row in enumerate(rows):
        assert len(row) == width
        for x, pixel in enumerate(row):
            if pixel != ".":
                value = {"#": 255, "+": 160}[pixel]
                sheet.putpixel((16*i + (16-width)//2 + x, 9-len(rows)//2 + y), (value,)*3 + (255,))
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

