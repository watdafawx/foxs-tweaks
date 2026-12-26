package dev.watdafawx.foxstweaks.client.effects;

import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Entry;
import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Look;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.resources.ResourceLocation;

/** The game's own frames, and so a resource pack's; what is kept shrinks to half size. */
final class LookFrames extends EffectsLook {
    private static final ResourceLocation FRAME = ResourceLocation.withDefaultNamespace("hud/effect_background");
    private static final ResourceLocation KEPT = ResourceLocation.withDefaultNamespace("hud/effect_background_ambient");
    private static final int SIZE = 32, BIG = 24, CELL = 13;

    @Override
    int size() {
        return SIZE;
    }

    @Override
    void hud(Hud h) {
        int n = h.kept.size();

        for (int i = 0; i < n; i++) {
            Entry e = h.kept.get(i);
            int[] p = h.put("cell " + e.id, h.x(i / 2 * CELL, 12), i % 2 * CELL, 12, 12);
            var pose = h.g.pose();
            pose.pushPose();
            pose.translate(p[0], p[1], 0);
            pose.scale(0.5F, 0.5F, 1);
            h.g.blitSprite(KEPT, 0, 0, 24, 24);
            EffectsDraw.icon(h.g, e, 3, 3, 1, null);
            pose.popPose();
        }

        int from = n == 0 ? 0 : (n + 1) / 2 * CELL + 7;
        coins(h, from, BIG, BIG, 4, (e, x, y) -> frame(h.g, e, x, y, false, 1, null, true));
        h.dots(from == 0 ? h.timed.isEmpty() ? 0 : h.timed.size() * (BIG + 4) : from - 7, 1);
    }

    private static void frame(GuiGraphics g, Entry e, int x, int y, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen,
            boolean level) {
        g.blitSprite(e.look == Look.COUNTDOWN ? FRAME : KEPT, x, y, 24, 24);

        if (lit)
            g.fill(x + 2, y + 2, x + 22, y + 22, 0x40FFFFFF);

        EffectsDraw.icon(g, e, x + 3, y + 3, EffectsDraw.flash(e) ? alpha * 0.35F : alpha, screen);

        if (e.look == Look.COUNTDOWN) {
            int c = e.harmful ? EffectsDraw.HARM : EffectsDraw.soon(e) ? EffectsDraw.SOON : 0xFFFFFFFF;
            g.fill(x + 3, y + 21, x + 21, y + 22, EffectsDraw.BLACK);
            g.fill(x + 3, y + 21, x + 3 + Math.round(18 * EffectsDraw.left(e)), y + 22, c);
        }

        if (level)
            EffectsDraw.levelAt(g, e, x + 22, screen == null && e.look == Look.COUNTDOWN ? y + 2 : y + 13);
    }

    @Override
    void tile(GuiGraphics g, Entry e, int x, int y, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen) {
        var pose = g.pose();
        pose.pushPose();
        // The 24 px frame into the 22 px grid.
        pose.translate(x - 1, y - 1, 0);
        frame(g, e, 0, 0, lit, alpha, screen, true);
        pose.popPose();
    }

    @Override
    int rowHeight() {
        return 24;
    }

    @Override
    void row(GuiGraphics g, Entry e, int x, int y, int w, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen) {
        twoLines(g, e, x, y, w, 24, lit, screen);
        frame(g, e, x, y, false, alpha, screen, false);
    }
}
