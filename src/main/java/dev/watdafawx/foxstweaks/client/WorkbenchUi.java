package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.List;

import io.github.watdafawx.foxui.GuiKitTheme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * The drawing helpers the Data Workbench look is made of, shared by the Workbench, the Entity Monitor and the tag bus
 * editor so the three stay one design: coloured pill tags, "..." truncation and the title / "Label: value" / grey id
 * tooltip.
 */
public final class WorkbenchUi {
    /** Section titles. */
    public static final int TITLE = 0xFFD080;
    /** Secondary text. */
    public static final int MUTED = 0x9AA3B0;
    /** Raw ids. */
    public static final int ID = 0x6E7480;
    public static final int GOOD = 0xA0E0A0;
    public static final int ERROR = 0xFF8080;
    public static final int WARN = 0xFFC060;
    /** Panel and header row fills. */
    public static final int PANEL = 0x80000000, HEADER = 0x60303A4A, HOVER = 0x30FFFFFF, STRIPE = 0x14FFFFFF;

    /** The Data Workbench's default look has no text shadows, like the rest of the kit; the other screens that draw with this keep theirs. */
    static boolean flat;

    private WorkbenchUi() {
    }

    /**
     * Text of the workbench's own panes. Its colours are picked for the dark wells; on the light theme's wells each one is
     * darkened until it reads, and loses the shadow that would smear it.
     */
    public static int text(GuiGraphics g, Font font, String s, int x, int y, int color, boolean shadow) {
        return g.drawString(font, s, x, y, ink(color), shadow && !flat && !WorkbenchLook.light());
    }

    public static int text(GuiGraphics g, Font font, String s, int x, int y, int color) {
        return text(g, font, s, x, y, color, true);
    }

    public static int text(GuiGraphics g, Font font, Component s, int x, int y, int color, boolean shadow) {
        return g.drawString(font, s, x, y, ink(color), shadow && !flat && !WorkbenchLook.light());
    }

    public static int text(GuiGraphics g, Font font, Component s, int x, int y, int color) {
        return text(g, font, s, x, y, color, true);
    }

    public static int text(GuiGraphics g, Font font, FormattedCharSequence s, int x, int y, int color, boolean shadow) {
        return g.drawString(font, s, x, y, ink(color), shadow && !flat && !WorkbenchLook.light());
    }

    public static int text(GuiGraphics g, Font font, FormattedCharSequence s, int x, int y, int color) {
        return text(g, font, s, x, y, color, true);
    }

    /** {@code color} as it is drawn on the workbench. Measured against the panel, which is darker than the light wells. */
    public static int ink(int color) {
        return WorkbenchLook.light() ? GuiKitTheme.ensureContrast(0xFF000000 | color, WorkbenchLook.theme().panelBg, 4.6) : color;
    }

    /** A row, header or bar of a pane: the light theme shades where the dark one lightens. */
    public static void fill(GuiGraphics g, int x1, int y1, int x2, int y2, int color) {
        g.fill(x1, y1, x2, y2, WorkbenchLook.light() ? shade(color) : color);
    }

    private static int shade(int color) {
        int alpha = color >>> 24, r = color >> 16 & 0xFF, gr = color >> 8 & 0xFF, b = color & 0xFF;

        if ((color & 0xFFFFFF) == 0xFFFFFF)
            return alpha * 11 / 20 << 24;

        if (Math.max(r, Math.max(gr, b)) >= 0x60)
            return color;

        if (alpha < 0xFF)
            return alpha * 2 / 5 << 24 | color & 0xFFFFFF;

        return 0xFF000000 | 255 - r * 3 / 5 << 16 | 255 - gr * 3 / 5 << 8 | 255 - b * 3 / 5;
    }

    /** The colour of the status line: a save that went through but does nothing, or comes with a warning, is not green. */
    public static int statusColor(String status, boolean ok) {
        if (!ok)
            return panelError();

        return status.contains("Warning:") || status.contains("wins over it") ? panelWarn() : panelGood();
    }

    /** Primary text on the outer workbench panel (WCAG AA checked against both Light and Dark kit skins). */
    public static int panelText() {
        return WorkbenchLook.current() == WorkbenchLook.VANILLA ? WorkbenchLook.theme().text : 0xFFFFFFFF;
    }

    public static int panelMuted() {
        return WorkbenchLook.current() == WorkbenchLook.VANILLA ? WorkbenchLook.theme().muted : 0xFF9AA3B0;
    }

    public static int panelTitle() {
        return WorkbenchLook.current() == WorkbenchLook.VANILLA ? WorkbenchLook.theme().accentGold : 0xFFFFD080;
    }

    public static int panelGood() {
        return WorkbenchLook.current() == WorkbenchLook.VANILLA ? WorkbenchLook.theme().accentGreen : 0xFFA0E0A0;
    }

    public static int panelError() {
        return WorkbenchLook.current() == WorkbenchLook.VANILLA ? WorkbenchLook.theme().error : 0xFFFF8080;
    }

    public static int panelWarn() {
        return WorkbenchLook.current() == WorkbenchLook.VANILLA ? WorkbenchLook.theme().accentGold : 0xFFFFC060;
    }

    /** Cuts {@code s} to {@code w} pixels with "..." when it does not fit. */
    public static String fit(Font font, String s, int w) {
        return font.width(s) <= w ? s : font.plainSubstrByWidth(s, w - font.width("...")) + "...";
    }

    /** A small coloured backlit pill tag right-aligned at {@code right}; returns its left edge. */
    public static int tag(GuiGraphics g, Font font, String text, int right, int y, int color) {
        int w = font.width(text) + 6;
        int x = right - w;
        int r = (color >> 16) & 0xFF;
        int gr = (color >> 8) & 0xFF;
        int b = color & 0xFF;
        int bg = 0xFF000000 | ((r / 5) << 16) | ((gr / 5) << 8) | (b / 5);
        int border = 0xFF000000 | ((r / 2) << 16) | ((gr / 2) << 8) | (b / 2);
        int fg = GuiKitTheme.ensureContrast(0xFF000000 | (color & 0xFFFFFF), bg, 6.0);
        g.fill(x, y, x + w, y + 11, border);
        g.fill(x + 1, y + 1, x + w - 1, y + 10, bg);
        g.drawString(font, text, x + 3, y + 2, fg, false);
        return x;
    }

    /** Builds a tooltip: a title, "Label: value" lines, notes, and the raw id last in grey. */
    public static final class Tip {
        public final List<Component> lines = new ArrayList<>();

        public Tip title(String s, int color) {
            lines.add(Component.literal(s).withColor(color));
            return this;
        }

        public Tip field(String label, String value) {
            if (value != null && !value.isEmpty())
                lines.add(Component.literal(label + ": ").withColor(MUTED).append(Component.literal(value).withColor(0xFFFFFF)));
            return this;
        }

        public Tip note(String s, int color) {
            if (s != null && !s.isEmpty())
                lines.add(Component.literal(s).withColor(color));
            return this;
        }

        public Tip gap() {
            lines.add(Component.empty());
            return this;
        }

        public Tip id(String s) {
            lines.add(Component.literal(s).withColor(ID));
            return this;
        }

        public static Tip of(String plain) {
            Tip t = new Tip();

            for (String part : plain.split("\n"))
                t.note(part, 0xFFFFFF);

            return t;
        }
    }

    /** Draws a {@link Tip} wrapped to about a third of the screen (150-260 px), at most 40 lines. */
    public static void drawTip(GuiGraphics g, Font font, Tip tip, int screenWidth, int mouseX, int mouseY) {
        int w = Math.max(150, Math.min(260, screenWidth / 3));
        List<FormattedCharSequence> out = new ArrayList<>();

        for (Component c : tip.lines)
            if (c.getString().isEmpty())
                out.add(FormattedCharSequence.EMPTY);
            else
                out.addAll(font.split(c, w));

        if (out.size() > 40)
            out = new ArrayList<>(out.subList(0, 40));

        g.renderTooltip(font, out, mouseX, mouseY);
    }
}
