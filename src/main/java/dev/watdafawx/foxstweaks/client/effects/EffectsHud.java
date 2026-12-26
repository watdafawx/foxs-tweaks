package dev.watdafawx.foxstweaks.client.effects;

import static dev.watdafawx.foxstweaks.client.effects.EffectsDraw.RING;
import static dev.watdafawx.foxstweaks.client.effects.EffectsDraw.TILE;

import java.util.List;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.ClientConfig.EffectsHudSpot;
import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Entry;
import dev.watdafawx.foxstweaks.client.effects.EffectsDraw.Motion;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.util.Mth;

/**
 * The effects on the HUD: the ring, its pinned icons, the countdown cards. Everything is placed from the ring's square, which
 * stays put; the rest grows away from the nearest screen edges.
 */
public final class EffectsHud {
    public static final int CARD = 132, MARGIN = 4;
    private static final int CARDS = 4, PINS = 6, DOTS = 4, GUTTER = 8;
    /** The ring with everything that can hang under it. Only where that does not fit do the cards go above. */
    private static final int STACK = RING + 3 + CARDS * (TILE + 2) + 13;

    private static final Motion MOTION = new Motion();
    /** What the last frame covered, for the dev check. */
    public static Rect2i drawn;

    /** The square of the ring. */
    public record Spot(int x, int y, int size, float scale) {
    }

    private EffectsHud() {
    }

    static void render(GuiGraphics g, DeltaTracker delta) {
        var mc = Minecraft.getInstance();
        drawn = null;

        if (!EffectsClient.on() || mc.options.hideGui || mc.player == null || mc.getDebugOverlay().showDebugScreen()
                || mc.screen instanceof EffectsHudScreen || EffectsPanel.shown(mc.screen))
            return;

        drawn = draw(g, MOTION, spot(g.guiWidth(), g.guiHeight()), g.guiWidth(), g.guiHeight(), EffectsClient.kept(true),
                EffectsClient.countdowns(true), EffectsClient.dots(true));
    }

    // ---- where

    static float scale() {
        return ClientConfig.EFFECTS_HUD_SCALE.get() / 100F;
    }

    public static Spot spot(int width, int height) {
        float scale = scale();
        int size = Math.round(RING * scale);
        var hangs = ClientConfig.EFFECTS_HUD_SPOT.get();
        int x, y;

        if (hangs == EffectsHudSpot.AUTO) {
            x = autoX(width, size);
            y = MARGIN;
        }
        else {
            x = baseX(hangs, width, size) + ClientConfig.EFFECTS_HUD_X.get();
            y = baseY(hangs, height, size) + ClientConfig.EFFECTS_HUD_Y.get();
        }

        return new Spot(Mth.clamp(x, 0, Math.max(0, width - size)), Mth.clamp(y, 0, Math.max(0, height - size)), size, scale);
    }

    /** Top right, but left of a minimap that is there; top left when there is a minimap nobody can find. */
    private static int autoX(int width, int size) {
        var map = MinimapArea.find();

        if (!map.known())
            return MARGIN;

        var area = map.area();
        int corner = width - size - MARGIN, reach = Math.round(CARD * scale()) + MARGIN;

        if (area == null || area.getX() + area.getWidth() < width - reach || area.getY() > 110 * scale())
            return corner;

        int beside = area.getX() - size - MARGIN;
        return beside > width / 2 ? Math.min(corner, beside) : MARGIN;
    }

    static int baseX(EffectsHudSpot spot, int width, int size) {
        return (spot.ordinal() - 1) % 3 * (width - size) / 2;
    }

    static int baseY(EffectsHudSpot spot, int height, int size) {
        return (spot.ordinal() - 1) / 3 * (height - size) / 2;
    }

    /** Hangs the ring's corner from the nearest of the nine spots, so it stays there when the window or GUI scale changes. */
    static void hang(int x, int y, int width, int height) {
        int size = Math.round(RING * scale());
        x = Mth.clamp(x, 0, width - size);
        y = Mth.clamp(y, 0, height - size);
        EffectsHudSpot best = EffectsHudSpot.TOP_LEFT;
        long closest = Long.MAX_VALUE;

        for (EffectsHudSpot s : EffectsHudSpot.values()) {
            if (s == EffectsHudSpot.AUTO)
                continue;

            long dx = x - baseX(s, width, size), dy = y - baseY(s, height, size), d = dx * dx + dy * dy;

            if (d < closest) {
                closest = d;
                best = s;
            }
        }

        ClientConfig.EFFECTS_HUD_SPOT.set(best);
        ClientConfig.EFFECTS_HUD_X.set(x - baseX(best, width, size));
        ClientConfig.EFFECTS_HUD_Y.set(y - baseY(best, height, size));
    }

    // ---- what

    static Rect2i draw(GuiGraphics g, Motion motion, Spot at, int width, int height, List<Entry> kept, List<Entry> timed, List<Entry> dots) {
        if (kept.isEmpty() && timed.isEmpty() && dots.isEmpty()) {
            motion.forget();
            return null;
        }

        boolean right = at.x + at.size / 2 > width / 2, up = at.y + at.size / 2 > height / 2 && at.y + STACK * at.scale > height;
        boolean ring = !kept.isEmpty();
        var box = new Box(at);
        motion.begin();

        g.pose().pushPose();
        g.pose().translate(at.x, at.y, 0);
        g.pose().scale(at.scale, at.scale, 1);

        if (ring) {
            EffectsDraw.ring(g, motion, kept, 0, 0);
            box.add(0, 0, RING, RING);
            int i = 0;

            for (Entry e : kept) {
                if (!EffectsClient.pinned(e) || i >= PINS)
                    continue;

                int x = right ? -GUTTER - TILE - i * (TILE + 2) : RING + GUTTER + i * (TILE + 2);
                int[] p = motion.glide("pin " + e.id, x, 2, 2);
                EffectsDraw.iconTile(g, e, p[0], p[1], false, 1, null);
                box.add(x, 2, TILE, TILE);
                i++;
            }
        }

        // Pinned countdowns come right after the harmful ones, so a pin is never the one that does not fit.
        var cards = timed.stream().sorted(java.util.Comparator.comparingInt(e -> e.harmful ? 0 : EffectsClient.pinned(e) ? 1 : 2)).toList();
        int shown = Math.min(cards.size(), CARDS);
        int cardX = right ? RING - CARD : 0;

        for (int i = 0; i < shown; i++) {
            Entry e = cards.get(i);
            int y = cardY(i, ring, up);
            int[] p = motion.glide("card " + e.id, cardX, y, cardX + (right ? 14 : -14));
            EffectsDraw.card(g, e, p[0], p[1], CARD, false, 1, null);
            box.add(cardX, y, CARD, TILE);
        }

        if (cards.size() > shown) {
            var font = Minecraft.getInstance().font;
            String more = "+" + (cards.size() - shown);
            int w = font.width(more) + 8, y = cardY(shown, ring, up) + (up ? TILE - 13 : 0), x = right ? RING - w : 0;
            EffectsDraw.tile(g, x, y, w, 13, EffectsDraw.EDGE);
            g.drawString(font, more, x + 4, y + 3, EffectsDraw.TIME, false);
            box.add(x, y, w, 13);
        }

        // In the gutter between the ring and its pins, which is empty anyway: a dot never moves anything.
        int dotX = ring || shown == 0 ? right ? -GUTTER + 1 : RING + 2 : right ? cardX - 7 : CARD + 2;

        for (int i = 0; i < Math.min(DOTS, dots.size()); i++) {
            int y = 1 + i * 6;
            EffectsDraw.dot(g, motion, dots.get(i), dotX, y);
            box.add(dotX, y, 5, 5);
        }

        g.pose().popPose();
        return box.rect();
    }

    private static int cardY(int i, boolean ring, boolean up) {
        int step = TILE + 2;
        return up ? (ring ? -3 : RING) - TILE - i * step : (ring ? RING + 3 : 0) + i * step;
    }

    /** Sums up what was drawn, in screen GUI pixels. */
    private static final class Box {
        private final Spot at;
        private int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE;

        private Box(Spot at) {
            this.at = at;
        }

        private void add(int x, int y, int w, int h) {
            x0 = Math.min(x0, x);
            y0 = Math.min(y0, y);
            x1 = Math.max(x1, x + w);
            y1 = Math.max(y1, y + h);
        }

        private Rect2i rect() {
            int x = at.x + Mth.floor(x0 * at.scale), y = at.y + Mth.floor(y0 * at.scale);
            return new Rect2i(x, y, at.x + Mth.ceil(x1 * at.scale) - x, at.y + Mth.ceil(y1 * at.scale) - y);
        }
    }
}
