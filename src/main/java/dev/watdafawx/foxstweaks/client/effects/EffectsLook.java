package dev.watdafawx.foxstweaks.client.effects;

import static dev.watdafawx.foxstweaks.client.effects.EffectsDraw.TILE;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.ClientConfig.EffectsStyle;
import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Entry;
import dev.watdafawx.foxstweaks.client.effects.EffectsDraw.Motion;
import io.github.watdafawx.foxui.GuiKitTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.util.Mth;

/**
 * One way to draw the effects. The HUD and the panel each have their own, picked in {@link EffectsLookScreen}. A look decides
 * shapes only; which effect is what, where the HUD hangs and what a click does are the same in all of them.
 */
abstract class EffectsLook {
    private static final Map<EffectsStyle, EffectsLook> ALL = new EnumMap<>(EffectsStyle.class);

    static {
        ALL.put(EffectsStyle.MEDALLION, new LookMedallion());
        ALL.put(EffectsStyle.CARDS, new LookCards());
        ALL.put(EffectsStyle.BARS, new LookBars());
        ALL.put(EffectsStyle.SOFT, new LookSoft());
        ALL.put(EffectsStyle.VIALS, new LookVials());
        ALL.put(EffectsStyle.HONEYCOMB, new LookHoneycomb());
        ALL.put(EffectsStyle.FRAMES, new LookFrames());
        ALL.put(EffectsStyle.TEXT, new LookText());
    }

    static EffectsLook of(EffectsStyle style) {
        return ALL.get(style);
    }

    static EffectsLook hud() {
        return of(ClientConfig.EFFECTS_HUD_LOOK.get());
    }

    static EffectsLook panel() {
        return of(ClientConfig.EFFECTS_PANEL_LOOK.get());
    }

    // ---- HUD

    /** The side of the square the HUD is placed by. Everything else grows from its outer corner into the screen. */
    abstract int size();

    abstract void hud(Hud h);

    /** Room the full thing needs from the top of the square down; where that is missing it grows upwards. */
    int stack() {
        return size() + 12;
    }

    /** What a look draws with: offsets count from the screen edge the HUD hangs at, so a look need not know the side. */
    static final class Hud {
        final GuiGraphics g;
        final Motion motion;
        final int size;
        /** From the screen edge it hangs at to the opposite one. */
        final int room;
        final boolean right, up;
        final List<Entry> kept, timed, pins, dots;
        private final EffectsHud.Box box;

        Hud(GuiGraphics g, Motion motion, int size, int room, boolean right, boolean up, List<Entry> kept, List<Entry> timed, List<Entry> pins,
                List<Entry> dots, EffectsHud.Box box) {
            this.g = g;
            this.motion = motion;
            this.size = size;
            this.room = room;
            this.right = right;
            this.up = up;
            this.kept = kept;
            this.timed = timed;
            this.pins = pins;
            this.dots = dots;
            this.box = box;
        }

        int x(int in, int w) {
            return right ? size - in - w : in;
        }

        int y(int in, int h) {
            return up ? size - in - h : in;
        }

        /** Marks a place as covered and says where to draw it this frame: a thing slides in from outside and to a new place. */
        int[] put(String key, int x, int y, int w, int h) {
            box.add(x, y, w, h);
            return motion.glide(key, x, y, right ? x + 14 : x - 14);
        }

        void cover(int x, int y, int w, int h) {
            box.add(x, y, w, h);
        }

        /** The short one-offs, in a gap that is empty anyway. */
        void dots(int in, int top) {
            for (int i = 0; i < Math.min(4, dots.size()); i++) {
                int x = x(in, 5), y = top + i * 6;
                EffectsDraw.dot(g, motion, dots.get(i), x, y);
                box.add(x, y, 5, 5);
            }
        }

        void more(int count, int in, int down) {
            if (count <= 0)
                return;

            String s = "+" + count;
            int w = Minecraft.getInstance().font.width(s) + 7, x = x(in, w), y = y(down, 11);
            EffectsDraw.label(g, s, x, y, w, 11, EffectsDraw.TIME, EffectsDraw.SHADE);
            box.add(x, y, w, 11);
        }
    }

    interface Piece {
        void draw(Entry e, int x, int y);
    }

    /** Countdowns under each other; four, then "+N". Harmful ones lead the list, so those always fit. */
    static void rows(Hud h, int from, int width, int height, int gap, Piece piece) {
        int n = Math.min(4, h.timed.size());

        for (int i = 0; i < n; i++) {
            Entry e = h.timed.get(i);
            int[] p = h.put("row " + e.id, h.x(0, width), h.y(from + i * (height + gap), height), width, height);
            piece.draw(e, p[0], p[1]);
        }

        h.more(h.timed.size() - n, 0, from + n * (height + gap));
    }

    /** Pins and countdowns next to each other, each countdown with its time on its foot. {@code from} is the way past the head. */
    static void coins(Hud h, int from, int width, int height, int gap, Piece piece) {
        var font = Minecraft.getInstance().font;
        // A small window has no room for all of them; the countdowns matter more than the pins.
        int most = Math.max(1, (h.room - from - 16) / (width + gap)), timed = Math.min(Math.min(5, most), h.timed.size());
        int pins = Math.min(Math.min(4, most - timed), h.pins.size()), top = h.y(0, h.size);
        Entry named = null;
        int namedAt = 0;

        for (int i = 0; i < pins + timed; i++) {
            Entry e = i < pins ? h.pins.get(i) : h.timed.get(i - pins);
            int[] p = h.put("coin " + e.id, h.x(from + i * (width + gap), width), top, width, i < pins ? height : h.size);
            piece.draw(e, p[0], p[1]);

            if (i < pins)
                continue;

            if (!e.steady || e.infinite()) {
                String time = EffectsDraw.soon(e) ? String.valueOf(Mth.ceil(e.left / 20F)) : EffectsDraw.time(e.left);
                int w = font.width(time) + 3;
                EffectsDraw.label(h.g, time, p[0] + (width - w) / 2, p[1] + h.size - 9, w, 9, EffectsDraw.timeColour(e), EffectsDraw.SHADE);
            }

            // A picture alone does not tell a new effect; its name shows for a moment.
            if (e.shownFor < 70 && (named == null || e.shownFor < named.shownFor)) {
                named = e;
                namedAt = p[0] + width / 2;
            }
        }

        h.more(h.timed.size() - timed, from + (pins + timed) * (width + gap), 0);

        if (named != null) {
            String name = EffectsDraw.name(named).getString();
            int w = font.width(name) + 6, x = namedAt - w / 2, y = h.up ? -14 : h.size + 2;
            x = h.right ? Math.min(x, h.size - w) : Math.max(x, 0);
            EffectsDraw.label(h.g, name, x, y, w, 12, named.harmful ? EffectsDraw.HARM_NAME : EffectsDraw.NAME,
                    named.harmful ? 0xE62C1518 : EffectsDraw.SHADE);
            h.cover(x, y, w, 12);
        }
    }

    // ---- inventory panel

    void back(GuiGraphics g, GuiKitTheme theme, int x, int y, int w, int h) {
        theme.drawPanel(g, x, y, w, h);
    }

    /** Whether {@link #back} is dark whatever the theme, so the title has to be light. */
    boolean dark() {
        return false;
    }

    int rowHeight() {
        return TILE;
    }

    /** A 22 px square for one effect: every kept one, and in a narrow panel the countdowns too. */
    abstract void tile(GuiGraphics g, Entry e, int x, int y, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen);

    /** A countdown over the whole width of the panel. */
    abstract void row(GuiGraphics g, Entry e, int x, int y, int w, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen);

    /** Name over time, for rows with a picture of their own on the left. */
    static void twoLines(GuiGraphics g, Entry e, int x, int y, int w, int h, boolean lit, EffectRenderingInventoryScreen<?> screen) {
        g.fill(x, y, x + w, y + h, lit ? 0xFF2D3040 : 0xFF1B1C25);
        boolean timed = !e.steady || e.infinite();
        int text = x + 27, top = y + (h - (timed ? 19 : 9)) / 2;

        if (EffectsDraw.ownText(g, e, text, top, screen))
            return;

        var font = Minecraft.getInstance().font;
        g.drawString(font, EffectsDraw.cut(font, EffectsDraw.name(e).getString(), w - 30), text, top + 1,
                e.harmful ? EffectsDraw.HARM_NAME : EffectsDraw.NAME, false);

        if (timed)
            g.drawString(font, EffectsDraw.time(e.left), text, top + 11, e.harmful || EffectsDraw.soon(e) ? EffectsDraw.timeColour(e) : 0xFFA9ADBD, false);
    }
}
