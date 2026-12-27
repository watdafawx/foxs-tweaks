"""Writes textures/gui/filter_icons.png, the 12x12 pictures on the magnet's and Magnetar's buttons (client/ItemButton).

uv run --with pillow python tools/filter-icons/make.py
"""
from pathlib import Path
from PIL import Image

COLORS = {"K": "#1e1e28", "W": "#f4f4f8", "L": "#b4b9c8", "G": "#35b545", "R": "#e23c3c", "D": "#3c3d4a", "M": "#7d8296",
          "B": "#4aa3e8", "C": "#a5723c", "c": "#6e4a24", "Y": "#f2c744"}

# In the order of ItemButton.Icon.
ICONS = [
    # WHITELIST: a white sheet with a tick
    """
KKKKKKKKKK..
KWWWWWWWWK..
KWLLLLLLWK..
KWWWWWWWWK..
KWLLLLLWWK..
KWWWWWWWWKKK
KWLLLWWWKKGK
KWWWWWWKKGGK
KWLLKKKKGGK.
KWWWKGGGGK..
KKKKKKGGK...
......KK....""",
    # BLACKLIST: a black sheet with a cross
    """
LLLLLLLLLL..
LKKKKKKKKL..
LKMMMMMMKL..
LKKKKKKKKL..
LKMMMMMKKL..
LKKKKKKLLLLL
LKMMMKLRRLRR
LKKKKKLRRRRR
LKMMMKLLRRRL
LKKKKKLRRRRR
LLLLLLLRRLRR
.......LLLLL""",
    # HUD: a screen with a mark in its corner
    """
KKKKKKKKKKKK
KBBBBBBBBBBK
KBBBBBBBBBBK
KBBBBBBBBBBK
KBBBBBBBBBBK
KBBBBBBWWWBK
KBBBBBBWRWBK
KBBBBBBWWWBK
KKKKKKKKKKKK
....KLLK....
..KKKLLKKK..
..KKKKKKKK..""",
    # OVERFLOW: a full chest, the rest goes up and out
    """
.....KK.....
....KGGK....
...KGGGGK...
..KKKGGKKK..
....KGGK....
KKKKKGGKKKKK
KCCCKGGKCCCK
KCCCKKKKCCCK
KKKKKYYKKKKK
KCCCCYYCCCCK
KcccccccccCK
KKKKKKKKKKKK""",
    # AROUND: a box around where you stand
    """
KKKK....KKKK
KGGK....KGGK
KGKK....KKGK
KKK.KKKK.KKK
...KWWWWK...
...KWLLWK...
...KWLLWK...
...KWWWWK...
KKK.KKKK.KKK
KGKK....KKGK
KGGK....KGGK
KKKK....KKKK""",
    # OUTLINES: the edges of a box
    """
...KKKKKKKKK
..KYYYYYYYYK
.KYKKKKKKYYK
KYYYYYYYYKYK
KYKKKKKYYKYK
KYK...KYKKYK
KYK...KYKKYK
KYK...KYKKYK
KYKKKKKYKYYK
KYYYYYYYYYK.
KYYYYYYYYK..
KKKKKKKKK...""",
    # TRASH
    """
....KKKK....
.KKKKLLKKKK.
KLLLLLLLLLLK
KKKKKKKKKKKK
.KMMMMMMMMK.
.KMKMKKMKMK.
.KMKMKKMKMK.
.KMKMKKMKMK.
.KMKMKKMKMK.
.KMKMKKMKMK.
.KMMMMMMMMK.
.KKKKKKKKKK.""",
    # SHAPE: one side of a box pulled outwards
    """
KKKKKKK.....
KBBBBBK.....
KBKKKBK.....
KBK.KBK.KK..
KBK.KBKKKGK.
KBK.KBKGGGGK
KBK.KBKGGGGK
KBK.KBKKKGK.
KBK.KBK.KK..
KBKKKBK.....
KBBBBBK.....
KKKKKKK.....""",
    # OUT: laid over the block that items go to
    """
............
............
............
............
............
............
......K.....
......KK....
...KKKKGK...
...KGGGGGK..
...KKKKGK...
......KK....""",
    # OUT_BROKEN: the same while it cannot be reached
    """
............
............
............
............
............
............
......K.....
......KK....
...KKKKRK...
...KRRRRRK..
...KKKKRK...
......KK....""",
    # OFF: laid over a picture whose switch is off
    """
KK..........
KRK.........
KRRK........
.KRRK.......
..KRRK......
...KRRK.....
....KRRK....
.....KRRK...
......KRRK..
.......KRRK.
........KRRK
.........KKK""",
    # GROUND: dropped onto the ground
    """
....KKKK....
....KBBK....
....KBBK....
....KBBK....
.KKKKBBKKKK.
.KBBBBBBBBK.
..KBBBBBBK..
...KBBBBK...
....KBBK....
.....KK.....
CCCCCCCCCCCC
cccccccccccc""",
]

sheet = Image.new("RGBA", (12 * len(ICONS), 12))
for i, art in enumerate(ICONS):
    rows = art.strip("\n").split("\n")
    assert len(rows) == 12 and all(len(r) == 12 for r in rows), (i, [len(r) for r in rows])
    for y, row in enumerate(rows):
        for x, c in enumerate(row):
            if c != ".":
                sheet.putpixel((i * 12 + x, y), tuple(bytes.fromhex(COLORS[c][1:])) + (255,))
sheet.save(Path(__file__).parents[2] / "src/main/resources/assets/foxstweaks/textures/gui/filter_icons.png")
