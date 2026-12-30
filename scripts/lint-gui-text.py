"""Flags GUI text drawn WITH a drop shadow in screens that follow the kit theme.

A shadow behind dark text on a light panel is a smear, and the kit's light theme has dark text. Vanilla's drawString(font, text,
x, y, color) and drawCenteredString always shadow; pass `false` explicitly (or use HologramUi.drawCentered / PlainEditBox).

Run: uv run python scripts/lint-gui-text.py       (exit 1 when something is flagged)

ALLOW lists files where shadow is intended: light text on a fixed dark surface (Data Workbench wells, world HUD overlays, other
mods' screens). Add a file only with a reason.
"""
import os
import re
import sys

ROOT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "java", "dev", "watdafawx", "foxstweaks")
ALLOW = {
    # light text on the Workbench's fixed dark ME-monitor wells
    "client/DataWorkbenchScreen.java", "client/datawb/LootPanel.java", "client/datawb/TradesPanel.java",
    "client/datawb/TooltipPanel.java", "client/datawb/RecipeStudioScreen.java",
    # world overlays and labels over the game view
    "client/SpawnWardOutline.java", "client/HologramGizmo.java", "client/HologramSkyWand.java",
    "client/terraform/TerraformClient.java", "client/compat/FtbChunksPreview.java",
    # white level numerals over effect icons, on fixed dark tiles
    "client/effects/EffectsDraw.java",
    # drawn on slots / item icons / other mods' screens
    "client/ToggleScreen.java", "client/HologramPickerScreen.java", "ae2variant/client/VariantCrafterScreen.java",
    "client/compat/IrisSettingsSearch.java", "client/tagbus/TagBusClient.java", "client/toolbox/ToolboxGui.java",
    "client/search/SearchAssist.java",
    # counts and marks on item icons, as vanilla draws a stack's count
    "client/FilterPanel.java", "client/ItemButton.java", "client/tagbus/TagBusSimple.java", "client/tagbus/TagCardSlots.java",
    "client/tagpattern/TagPatternClient.java", "client/wires/WireSlots.java", "client/wires/WireSettingsScreen.java", "client/wires/WireUpgradeMenu.java",
    # own dark buttons beside another mod's screen; channel names in their line's bright colour
    "client/lnet/LnetClient.java", "client/lnet/LnetMapScreen.java",
}


def split_args(s, i):
    depth, args, cur, j, instr, q = 0, [], [], i, False, ""
    while j < len(s):
        c = s[j]
        if instr:
            cur.append(c)
            if c == "\\":
                cur.append(s[j + 1])
                j += 1
            elif c == q:
                instr = False
        elif c in "\"'":
            instr, q = True, c
            cur.append(c)
        elif c in "([{":
            depth += 1
            cur.append(c)
        elif c in ")]}":
            if depth == 0:
                args.append("".join(cur).strip())
                return args
            depth -= 1
            cur.append(c)
        elif c == "," and depth == 0:
            args.append("".join(cur).strip())
            cur = []
        else:
            cur.append(c)
        j += 1
    return args


bad = []
for root, _, files in os.walk(ROOT):
    for f in files:
        if not f.endswith(".java"):
            continue
        path = os.path.join(root, f)
        rel = os.path.relpath(path, ROOT).replace("\\", "/")
        if rel in ALLOW or rel.startswith("client/dev/"):
            continue
        text = open(path, encoding="utf-8", errors="replace").read()
        for m in re.finditer(r"\.(drawString|drawCenteredString)\(", text):
            args = split_args(text, m.end())
            shadow = m.group(1) == "drawCenteredString" or len(args) == 5 or (len(args) == 6 and args[5] == "true")
            if shadow:
                bad.append(f"{rel}:{text.count(chr(10), 0, m.start()) + 1}  {m.group(1)}({', '.join(args)[:70]}...)")

for line in bad:
    print(line)
print(f"{len(bad)} shadowed text call(s) outside the allow list")
sys.exit(1 if bad else 0)
