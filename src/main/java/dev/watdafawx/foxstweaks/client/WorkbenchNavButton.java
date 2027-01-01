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
    static final int TEXT_X = 16, TEXT_END = 3;

    /** 9x9 masks by entry name, drawn in the text colour: item pictures made the column read as an inventory. */
    private static final Map<String, String[]> GLYPHS = Map.ofEntries(
            glyph("Search", "..###....", ".#...#...", "#.....#..", "#.....#..", "#.....#..", ".#...#...", "..####...", "......##.", ".......##"),
            glyph("Inspect", ".........", "..#####..", ".#.....#.", "#..###..#", "#..###..#", "#..###..#", ".#.....#.", "..#####..", "........."),
            glyph("Pot crop", ".##...##.", ".###.###.", "..##.##..", "....#....", "#########", ".#######.", "..#...#..", "..#...#..", "..#####.."),
            glyph("Recipes", "##.##.##.", "##.##.##.", ".........", "##.##.##.", "##.##.##.", ".........", "##.##.##.", "##.##.##.", "........."),
            glyph("Tags", "#####....", "#...##...", "#.#..##..", "#.....##.", "##.....##", ".##...##.", "..##.##..", "...###...", "....#...."),
            glyph("Loot", ".........", ".#######.", "#.......#", "#########", "#...#...#", "#..###..#", "#.......#", "#########", "........."),
            glyph("Trades", "......#..", "......##.", "########.", "......##.", "..#...#..", ".##......", ".########", ".##......", "..#......"),
            glyph("Market", "..#####..", ".#.....#.", "#..###..#", "#..#....#", "#..###..#", "#....#..#", "#..###..#", ".#.....#.", "..#####.."),
            glyph("Tooltips", "#########", "#.......#", "#.#####.#", "#.......#", "#.###...#", "#.......#", "####.####", "...###...", "....#...."),
            glyph("Missing", "..#####..", ".##...##.", ".......#.", "......##.", "....###..", "....#....", ".........", "....#....", "........."),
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
        boolean lit = selected || isHoveredOrFocused();
        int color, mark;

        if (WorkbenchLook.current() == WorkbenchLook.VANILLA) {
            var t = WorkbenchLook.theme();
            color = t.text;
            mark = lit ? t.accentBlue : t.muted;

            if (lit)
                g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), selected ? 0x33000000 | (t.accentBlue & 0xFFFFFF) : t.rowFill);

            if (selected)
                g.fill(getX(), getY(), getX() + 2, getY() + getHeight(), t.accentBlue);
        }
        else {
            color = mark = lit ? 0xFFFFFFFF : 0xFFC8C8C8;

            if (lit)
                WorkbenchLook.button(g, getX(), getY(), getWidth(), getHeight(), true, isHoveredOrFocused(), selected);
        }

        var font = Minecraft.getInstance().font;
        String[] rows = GLYPHS.get(getMessage().getString());

        if (rows != null) {
            int top = getY() + (getHeight() - 9) / 2;

            for (int r = 0; r < rows.length; r++)
                for (int c = 0; c < rows[r].length(); c++)
                    if (rows[r].charAt(c) == '#')
                        g.fill(getX() + 4 + c, top + r, getX() + 5 + c, top + r + 1, mark);
        }

        g.drawString(font, WorkbenchUi.fit(font, getMessage().getString(), getWidth() - TEXT_X - 2), getX() + TEXT_X,
                getY() + (getHeight() - 7) / 2, color, false);
    }
}
