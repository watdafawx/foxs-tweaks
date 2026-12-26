package dev.watdafawx.foxstweaks.client.effects;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.systems.RenderSystem;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Entry;
import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Look;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.neoforged.neoforge.client.extensions.common.IClientMobEffectExtensions;

/** The pieces the HUD and the inventory panel share: the ring, a card with its fuse, an icon tile. */
final class EffectsDraw {
    static final int TILE = 22, RING = 26;
    static final int BLACK = 0xFF0B0B11, WELL = 0xFF15161E, EDGE = 0xFF262833, TRACK = 0xFF30323E;
    static final int NAME = 0xFFE8EAF2, TIME = 0xFFCFD3E2, SOON = 0xFFFFB648, HARM = 0xFFFF6B62, HARM_EDGE = 0xFF7A2F2F, PIN = 0xFF7FD6E8;
    static final int HARM_NAME = 0xFFFFB3AD, SHADE = 0xC80B0B11;

    /** Seconds since the client started, for the moving parts; stands still with animations off. */
    static float time() {
        return animate() ? Util.getMillis() % 3_600_000L / 1000F : 0;
    }

    static boolean animate() {
        return ClientConfig.EFFECTS_ANIMATE.get();
    }

    private EffectsDraw() {
    }

    /** One effect's share of a ring, in fractions of a turn. */
    record Arc(Entry entry, float from, float to) {
    }

    /** Where things were last frame, so an effect glides from one place to the next instead of jumping. One per surface. */
    static final class Motion {
        private static final class Spot {
            float x, y;
            long frame;
        }

        private static final class Segment {
            Entry entry;
            float weight;
            boolean wanted;
        }

        private final Map<String, Spot> spots = new HashMap<>();
        private final java.util.TreeMap<Integer, Segment> segments = new java.util.TreeMap<>();
        private long last, frame;
        private float ease = 1;

        void begin() {
            long now = Util.getMillis();
            float dt = Mth.clamp((now - last) / 1000F, 0, 0.1F);
            boolean fresh = now - last > 500;
            last = now;
            frame++;
            ease = fresh || !animate() ? 1 : 1 - (float) Math.exp(-dt * 11);
            spots.values().removeIf(s -> s.frame < frame - 2);
        }

        /** The place to draw {@code key} at this frame; a new one slides in from {@code fromX}. */
        int[] glide(String key, int x, int y, int fromX) {
            Spot s = spots.get(key);

            if (s == null) {
                s = new Spot();
                s.x = ease == 1 ? x : fromX;
                s.y = y;
                spots.put(key, s);
            }

            s.x += (x - s.x) * ease;
            s.y += (y - s.y) * ease;

            if (Math.abs(x - s.x) + Math.abs(y - s.y) < 0.3F) {
                s.x = x;
                s.y = y;
            }

            s.frame = frame;
            return new int[] {Math.round(s.x), Math.round(s.y)};
        }

        /** Segments grow in and shrink out in place, so joining or leaving never makes the others jump. */
        List<Arc> arcs(List<Entry> kept) {
            segments.values().forEach(s -> s.wanted = false);

            for (Entry e : kept) {
                Segment s = segments.computeIfAbsent(e.order, k -> new Segment());
                s.entry = e;
                s.wanted = true;
            }

            for (Iterator<Segment> i = segments.values().iterator(); i.hasNext();) {
                Segment s = i.next();
                s.weight += ((s.wanted ? 1 : 0) - s.weight) * ease;

                if (!s.wanted && s.weight < 0.03F)
                    i.remove();
                else if (s.wanted && s.weight > 0.97F)
                    s.weight = 1;
            }

            float all = 0.0001F, from = 0;

            for (Segment s : segments.values())
                all += s.weight;

            List<Arc> out = new ArrayList<>();

            for (Segment s : segments.values()) {
                out.add(new Arc(s.entry, from / all, (from + s.weight) / all));
                from += s.weight;
            }

            return out;
        }

        void forget() {
            spots.clear();
            segments.clear();
        }
    }

    // ---- pieces

    static void tile(GuiGraphics g, int x, int y, int w, int h, int edge) {
        g.fill(x, y, x + w, y + h, BLACK);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, edge);
        g.fill(x + 2, y + 2, x + w - 2, y + h - 2, WELL);
    }

    /** Pixel {@code i} of a square's rim, clockwise from the middle of the top. */
    private static int[] rim(int size, int i) {
        int n = size - 1;
        i = Math.floorMod(i + n / 2, 4 * n);
        return i < n ? new int[] {i, 0} : i < 2 * n ? new int[] {n, i - n} : i < 3 * n ? new int[] {3 * n - i, n} : new int[] {0, 4 * n - i};
    }

    static void ring(GuiGraphics g, Motion motion, List<Entry> kept, int x, int y) {
        tile(g, x, y, RING, RING, EDGE);
        int side = RING - 2, n = 4 * (side - 1);
        var arcs = motion.arcs(kept);
        int count = arcs.size();

        if (count > 0) {
            // With this many the gaps would eat the segments.
            boolean gaps = count > 1 && count <= 24;
            float t = time();
            g.drawManaged(() -> {
                for (int k = 0; k < count; k++) {
                    var arc = arcs.get(k);
                    int a = Math.round(arc.from() * n), b = Math.round(arc.to() * n) - (gaps ? 1 : 0);
                    float glow = animate() ? 0.86F + 0.14F * Mth.sin(t * 1.6F - k * Mth.TWO_PI / count) : 1;
                    int colour = dim(colour(arc.entry()), glow);

                    for (int i = a; i < b; i++) {
                        int[] p = rim(side, i);
                        int px = x + 1 + p[0], py = y + 1 + p[1];
                        g.fill(px, py, px + 1, py + 1, colour);
                        // The second, inner pixel of the band.
                        int ix = p[0] == 0 ? 1 : p[0] == side - 1 ? -1 : 0, iy = p[1] == 0 ? 1 : p[1] == side - 1 ? -1 : 0;
                        g.fill(px + ix, py + iy, px + ix + 1, py + iy + 1, colour);
                    }
                }
            });
        }

        Font font = Minecraft.getInstance().font;
        String amount = String.valueOf(kept.size());
        g.drawString(font, amount, x + (RING - font.width(amount) + 1) / 2, y + 9, 0xFFFFFFFF, false);
    }

    static void icon(GuiGraphics g, Entry e, int x, int y, float alpha, EffectRenderingInventoryScreen<?> screen) {
        if (!(e.token instanceof MobEffectInstance effect))
            return;

        var mc = Minecraft.getInstance();
        var own = IClientMobEffectExtensions.of(effect);
        RenderSystem.enableBlend();

        // Both hooks expect vanilla's own frame around the icon, which starts 3 px (HUD) or 7 px (inventory) above it.
        if (screen != null ? own.renderInventoryIcon(effect, screen, g, x, y - 7, 0) : own.renderGuiIcon(effect, mc.gui, g, x - 3, y - 3, 0, alpha))
            return;

        g.setColor(1, 1, 1, alpha);
        g.blit(x, y, 0, 18, 18, mc.getMobEffectTextures().get(effect.getEffect()));
        g.setColor(1, 1, 1, 1);
    }

    /** The icon at half size. */
    static void small(GuiGraphics g, Entry e, int x, int y, float alpha) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(0.5F, 0.5F, 1);
        icon(g, e, 0, 0, alpha, null);
        g.pose().popPose();
    }

    /** The effect's level from II on, ending at {@code right}. */
    static void levelAt(GuiGraphics g, Entry e, int right, int y) {
        if (e.amplifier >= 1)
            over(g, String.valueOf(e.amplifier + 1), right, y);
    }

    private static void over(GuiGraphics g, String s, int right, int y) {
        Font font = Minecraft.getInstance().font;
        g.pose().pushPose();
        g.pose().translate(0, 0, 1);
        g.drawString(font, s, right - font.width(s), y, 0xFFFFFFFF, true);
        g.pose().popPose();
    }

    /** Words straight on the game, which need their shadow. */
    static void worldText(GuiGraphics g, String s, int x, int y, int colour) {
        g.drawString(Minecraft.getInstance().font, s, x, y, colour, true);
    }

    /** A few words on a patch of their own. */
    static void label(GuiGraphics g, String s, int x, int y, int w, int h, int colour, int background) {
        Font font = Minecraft.getInstance().font;
        g.pose().pushPose();
        g.pose().translate(0, 0, 1);
        g.fill(x, y, x + w, y + h, background);
        g.drawString(font, s, x + (w - font.width(s) + 1) / 2, y + (h - 7) / 2, colour, false);
        g.pose().popPose();
    }

    /** Lets the effect's mod write its own text, its first line at {@code top}; false if it leaves that to us. */
    static boolean ownText(GuiGraphics g, Entry e, int x, int top, EffectRenderingInventoryScreen<?> screen) {
        return screen != null && e.token instanceof MobEffectInstance effect
                && IClientMobEffectExtensions.of(effect).renderInventoryText(effect, screen, g, x - 28, top - 6, 0);
    }

    /** A square for one effect: its colour round it when kept, a rim that runs down when it is ending. */
    static void iconTile(GuiGraphics g, Entry e, int x, int y, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen) {
        if (e.look != Look.COUNTDOWN) {
            tile(g, x, y, TILE, TILE, lit ? 0xFFFFFFFF : colour(e));
            icon(g, e, x + 2, y + 2, alpha, screen);
            levelAt(g, e, x + TILE - 1, y + 13);
            return;
        }

        tile(g, x, y, TILE, TILE, TRACK);
        icon(g, e, x + 2, y + 2, alpha, screen);
        int n = 4 * (TILE - 3), left = Math.round(n * left(e));
        int colour = lit ? 0xFFFFFFFF : timeColour(e);

        if (!flash(e))
            g.drawManaged(() -> {
                for (int i = n - left; i < n; i++) {
                    int[] p = rim(TILE - 2, i);
                    g.fill(x + 1 + p[0], y + 1 + p[1], x + 2 + p[0], y + 2 + p[1], colour);
                }
            });

        if (soon(e))
            over(g, String.valueOf(Mth.ceil(e.left / 20F)), x + TILE - 1, y + 13);
        else
            levelAt(g, e, x + TILE - 1, y + 13);
    }

    /** Icon, name, time, and a fuse burning down towards the left. */
    static void card(GuiGraphics g, Entry e, int x, int y, int w, boolean lit, float alpha, EffectRenderingInventoryScreen<?> screen) {
        int colour = timeColour(e);
        tile(g, x, y, w, TILE, lit ? 0xFFFFFFFF : soon(e) && !flash(e) ? colour : e.harmful ? HARM_EDGE : EDGE);
        icon(g, e, x + 3, y + 1, alpha, screen);
        Font font = Minecraft.getInstance().font;

        if (!ownText(g, e, x + 24, y + 5, screen)) {
            String time = e.steady && !e.infinite() ? "" : time(e.left);
            int timeWidth = font.width(time);
            g.drawString(font, time, x + w - 4 - timeWidth, y + 6, colour, false);
            g.drawString(font, cut(font, name(e).getString(), w - 28 - (timeWidth == 0 ? 0 : timeWidth + 4)), x + 24, y + 6,
                    e.harmful ? HARM_NAME : NAME, false);
        }

        int length = Math.max(0, Math.round((w - 4) * left(e)));
        g.fill(x + 2, y + 19, x + w - 2, y + 20, TRACK);
        g.fill(x + 2, y + 19, x + 2 + length, y + 20, colour);

        if (animate() && !e.steady && length > 1 && length < w - 5) {
            int tip = x + 1 + length;
            g.fill(tip, y + 18, tip + 1, y + 21, 0xFFFFF3C4);

            if (Mth.sin(time() * 23 + e.order) > 0)
                g.fill(tip + 1, y + 17, tip + 2, y + 18, SOON);
        }
    }

    static void dot(GuiGraphics g, Motion motion, Entry e, int x, int y) {
        // Fades in; the way out is the last ticks of the dot's own time, see EffectsClient#fading.
        float alpha = EffectsClient.dotAlpha(e);
        int colour = e.harmful ? HARM : colour(e);
        RenderSystem.enableBlend();
        g.fill(x, y, x + 5, y + 5, fade(BLACK, alpha));
        g.fill(x + 1, y + 1, x + 4, y + 4, fade(colour, alpha));
    }

    // ---- words and colours

    static Component name(Entry e) {
        if (!(e.token instanceof MobEffectInstance effect))
            return Component.literal(e.id);

        var name = effect.getEffect().value().getDisplayName().copy();
        int amplifier = effect.getAmplifier();

        if (amplifier >= 1 && amplifier <= 9)
            name.append(CommonComponents.SPACE).append(Component.translatable("enchantment.level." + (amplifier + 1)));
        else if (amplifier > 9)
            name.append(CommonComponents.SPACE).append(String.valueOf(amplifier + 1));

        return name;
    }

    static String cut(Font font, String s, int width) {
        return font.width(s) <= width ? s : font.plainSubstrByWidth(s, Math.max(0, width - font.width(".."))).stripTrailing() + "..";
    }

    static String time(int ticks) {
        if (ticks < 0)
            return "\u221E";

        int s = ticks / 20;
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format("%d:%02d", s / 60, s % 60);
    }

    static float left(Entry e) {
        return e.steady || e.full <= 0 ? 1 : Mth.clamp(e.left / (float) e.full, 0, 1);
    }

    /** The last ten seconds. */
    static boolean soon(Entry e) {
        return e.look == Look.COUNTDOWN && !e.steady && e.left < 200;
    }

    /** The off beat of the last ten seconds' blinking. */
    static boolean flash(Entry e) {
        return soon(e) && animate() && Mth.sin(time() * 9) <= -0.2F;
    }

    static int timeColour(Entry e) {
        return e.harmful ? HARM : soon(e) ? SOON : TIME;
    }

    static int fade(int argb, float alpha) {
        return (int) (Mth.clamp(alpha, 0, 1) * (argb >>> 24)) << 24 | argb & 0xFFFFFF;
    }

    /** Darker below 1, brighter above. */
    static int dim(int argb, float by) {
        int r = Math.min(255, Math.round((argb >> 16 & 255) * by)), green = Math.min(255, Math.round((argb >> 8 & 255) * by));
        return argb & 0xFF000000 | r << 16 | green << 8 | Math.min(255, Math.round((argb & 255) * by));
    }

    /** The effect's own colour, lifted until it stands out on the dark tile: many are close to black. */
    static int colour(Entry e) {
        int rgb = e.token instanceof MobEffectInstance effect ? effect.getEffect().value().getColor() : 0x9FB0C8;
        int r = rgb >> 16 & 255, green = rgb >> 8 & 255, b = rgb & 255, top = Math.max(r, Math.max(green, b));

        if (top == 0)
            return 0xFF9FB0C8;

        float up = Math.max(1, 215F / top);
        r = Math.min(255, Math.round(r * up));
        green = Math.min(255, Math.round(green * up));
        b = Math.min(255, Math.round(b * up));
        // Pure blue and the like stay dark even at full strength.
        float luma = 0.3F * r + 0.59F * green + 0.11F * b;

        if (luma < 95) {
            float white = (95 - luma) / (255 - luma);
            r += Math.round((255 - r) * white);
            green += Math.round((255 - green) * white);
            b += Math.round((255 - b) * white);
        }

        return 0xFF000000 | r << 16 | green << 8 | b;
    }
}
