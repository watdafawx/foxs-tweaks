"""Draws the item icons of Wires and one enlarged preview of all of them:

  uv run --with pillow python tools/wires/icons.py [preview.png]

Every icon is drawn here, pixel by pixel: one letter is one colour of PALETTE, a dot is nothing. Light comes from the top left, outlines
are dark blue, and cyan is what the current runs through.
"""
import sys
from pathlib import Path

from PIL import Image, ImageDraw

OUT = Path(__file__).parents[2] / "src/main/resources/assets/foxstweaks/textures/item"

PALETTE = {
    "k": "151b2b",  # outline
    "d": "39445c", "s": "5f6f8c", "m": "8fa1bd", "l": "c3d1e4", "w": "f3f8ff",  # steel
    "n": "0d5a72", "c": "17a8c9", "C": "4fe3f7", "W": "d3fcff",  # cyan
    "r": "2c3247", "R": "434c68",  # the grip
}

# An open-ended wrench: jaw at the top right, a grip with a cyan inlay at the bottom left.
TOOL = """
.........kkk....
........kwlk....
.......kwlk.....
.......klmk...kk
.......klmmk.kwk
.......kmlmmkllk
.......kClmmmmsk
......kCWCmmmsk.
.....kRkCcsssk..
....kRrkkckkk...
...kRckRkk......
..kRckrk........
.kRckrk.........
kRRkrk..........
krrrk...........
.kkk............
"""

# A socket on a small plate, with two wire stubs.
NODE = """
................
.....kkkkkk.....
...kkwlllmmkk...
..kwllmmmmmssk..
..klmkkkkkksdk..
.kwlkncccccnksk.
.klmknCCCCcnksk.
.klmkcCWWCcnksk.
.klmkcCWWCcnkdk.
.klmkcCCCCcnkdk.
.kmmkncccnnnkdk.
..kmskkkkkkddk..
..kmsssssddddk..
...kkssddddkk...
.....kkkkkk.....
................
"""

# A plug-in module: a frame in the metal of its level, a ramp for the speed, contacts below.
UPGRADE = """
................
...kkkkkkkkkk...
..k5444444443k..
..k4333333332k..
..k43kkkkkk32k..
..k43k....k32k..
..k43k....k32k..
..k43k....k32k..
..k43k....k32k..
..k43k....k32k..
..k43kkkkkk32k..
..k3222222221k..
..k2111111111k..
...kkCkCCkCkk...
....kckcckck....
.....k.kk.k.....
"""

# Dark to light.
METALS = {
    "iron": ("6c717c", "949aa6", "bcc2cc", "dfe3ea", "ffffff"),
    "gold": ("96591a", "c98a20", "efba35", "ffdc63", "fff6bd"),
    "diamond": ("117a7c", "21a9a6", "43d6cd", "8bf3e8", "e2fffb"),
    "netherite": ("2b2529", "433a40", "5e5158", "85747d", "b39da8"),
}

# What the window of a module shows: a ramp of four steps, one more of them lit for every level.
RAMP = ("...3", "..23", ".123", "0123", "0123")


def draw(rows, palette):
    icon = Image.new("RGBA", (16, 16))
    lines = rows.strip("\n").split("\n")
    assert len(lines) == 16 and all(len(line) == 16 for line in lines), [len(line) for line in lines]
    for y, line in enumerate(lines):
        for x, letter in enumerate(line):
            if letter != ".":
                icon.putpixel((x, y), tuple(bytes.fromhex(palette[letter])) + (255,))
    return icon


def upgrade(level):
    lines = UPGRADE.strip("\n").split("\n")
    lit = list(METALS).index(level)
    for y, row in enumerate(RAMP):
        window = ""
        for step in row:
            top = step != "." and (y == 0 or step not in RAMP[y - 1])
            window += "k" if step == "." else "n" if int(step) > lit else "W" if top else "C"
        lines[5 + y] = lines[5 + y].replace("....", window)
    return draw("\n".join(lines), PALETTE | {str(i + 1): c for i, c in enumerate(METALS[level])})


def main():
    icons = {"wire_tool": draw(TOOL, PALETTE), "wire_node": draw(NODE, PALETTE)}
    icons |= {f"wire_upgrade_{level}": upgrade(level) for level in METALS}
    for name, icon in icons.items():
        icon.save(OUT / f"{name}.png")

    if len(sys.argv) < 2:
        return

    # Large, and at the sizes an inventory shows them in.
    size, gap = 16 * 12, 24
    sheet = Image.new("RGB", (len(icons) * (size + gap) + gap, size + gap * 3 + 48), "#8b8b8b")
    pen = ImageDraw.Draw(sheet)
    for i, icon in enumerate(icons.values()):
        x = gap + i * (size + gap)
        pen.rectangle((x - 6, gap - 6, x + size + 5, gap + size + 5), fill="#6f6f6f" if i % 2 else "#373a45")
        big = icon.resize((size, size), Image.NEAREST)
        sheet.paste(big, (x, gap), big)
        for at, scale in ((x, 3), (x + 64, 2), (x + 112, 1)):
            small = icon.resize((16 * scale, 16 * scale), Image.NEAREST)
            sheet.paste(small, (at, gap * 2 + size), small)
    sheet.save(sys.argv[1])


main()
