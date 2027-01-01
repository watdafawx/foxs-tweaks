package dev.watdafawx.foxstweaks.client;

import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/** A sidebar entry: a one-colour glyph and the page's name. The open one is marked. */
final class WorkbenchNavButton extends Button {
    /** Where the name starts, and the room kept after it. */
    static final int TEXT_X = 17, TEXT_END = 4;

    /** 9x9 masks by entry name, drawn in the text colour: item pictures made the column read as an inventory. */
    private static final Map<String, String[]> GLYPHS = Map.ofEntries(
            glyph("Search", "..###....", ".#...#...", "#.....#..", "#.....#..", "#.....#..", ".#...#...", "..####...", "......##.", ".......##"),
            glyph("Inspect", ".........", "..#####..", ".#.....#.", "#..###..#", "#.#.#.#.#", "#..###..#", ".#.....#.", "..#####..", "........."),
            glyph("Pot crop", ".##...##.", ".###.###.", "..##.##..", "....#....", "#########", ".#######.", "..#...#..", "..#...#..", "..#####.."),
            glyph("Recipes", "##.##.##.", "##.##.##.", ".........", "##.##.##.", "##.##.##.", ".........", "##.##.##.", "##.##.##.", "........."),
            glyph("Tags", "#####....", "#...##...", "#.#..##..", "#.....##.", "##.....##", ".##...##.", "..##.##..", "...###...", "....#...."),
            glyph("Loot", ".........", ".#######.", "#.......#", "#########", "#...#...#", "#..###..#", "#.......#", "#########", "........."),
            glyph("Trades", "......#..", "......##.", "########.", "......##.", "..#...#..", ".##......", ".########", ".##......", "..#......"),
            glyph("Market", "..#####..", ".#.....#.", "#..###..#", "#..#....#", "#..###..#", "#....#..#", "#..###..#", ".#.....#.", "..#####.."),
            glyph("Tooltips", "#########", "#.......#", "#.#####.#", "#.......#", "#.###...#", "#.......#", "####.####", "...###...", "....#...."),
            glyph("Missing", "..#####..", ".#.....#.", ".#....##.", ".....##..", "....##...", "....#....", ".........", "....#....", "........."),
            glyph("Broken", "....#....", "...#.#...", "...#.#...", "..#.#.#..", "..#.#.#..", ".#..#..#.", ".#.....#.", "#...#...#", "#########"));

    private final boolean selected;

    WorkbenchNavButton(int x, int y, int w, int h, String name, String tooltip, boolean selected, OnPress onPress) {
        super(x, y, w, h, Component.literal(name), onPress, DEFAULT_NARRATION);
        this.selected = selected;
        setTooltip(Tooltip.create(Component.literal(tooltip)));
    }

    private static Map.Entry<String, String[]> glyph(String name, String... rows) {
        return Map.entry(name, rows);
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        boolean hovered = isHoveredOrFocused();
        int color, mark;

        if (WorkbenchLook.current() == WorkbenchLook.VANILLA) {
            var t = WorkbenchLook.theme();
            boolean dark = t.dark;

            if (selected) {
                int accentRgb = t.accentBlue & 0xFFFFFF;
                int bg = (dark ? 0x26000000 : 0x20000000) | accentRgb;
                int border = (dark ? 0x48000000 : 0x44000000) | accentRgb;
                g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), bg);
                g.fill(getX() + 2, getY(), getX() + getWidth(), getY() + 1, border);
                g.fill(getX() + 2, getY() + getHeight() - 1, getX() + getWidth(), getY() + getHeight(), border);
                g.fill(getX() + getWidth() - 1, getY() + 1, getX() + getWidth(), getY() + getHeight() - 1, border);
                g.fill(getX(), getY(), getX() + 2, getY() + getHeight(), t.accentBlue);
                color = t.text;
                mark = t.accentBlue;
            }
            else if (hovered) {
                g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), dark ? 0x1AFFFFFF : 0x16000000);
                color = t.text;
                mark = t.text;
            }
            else {
                color = dark ? 0xFFD0D4DE : 0xFF343844;
                mark = t.muted;
            }
        }
        else {
            boolean lit = selected || hovered;
            color = mark = lit ? 0xFFFFFFFF : 0xFFC8C8C8;

            if (lit)
                WorkbenchLook.button(g, getX(), getY(), getWidth(), getHeight(), true, hovered, selected);
        }

        var font = Minecraft.getInstance().font;
        String[] rows = GLYPHS.get(getMessage().getString());

        if (rows != null) {
            int top = getY() + (getHeight() - 9) / 2;

            for (int r = 0; r < rows.length; r++)
                for (int c = 0; c < rows[r].length(); c++)
                    if (rows[r].charAt(c) == '#')
                        g.fill(getX() + 5 + c, top + r, getX() + 6 + c, top + r + 1, mark);
        }

        g.drawString(font, WorkbenchUi.fit(font, getMessage().getString(), getWidth() - TEXT_X - 2), getX() + TEXT_X,
                getY() + (getHeight() - 7) / 2, color, false);
    }
}
