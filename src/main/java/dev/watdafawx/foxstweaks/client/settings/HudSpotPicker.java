package dev.watdafawx.foxstweaks.client.settings;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import dev.watdafawx.foxstweaks.ClientConfig.EffectsHudSpot;
import dev.watdafawx.foxstweaks.ClientConfig.MagnetHudSpot;
import dev.watdafawx.foxstweaks.client.MagnetHud;
import dev.watdafawx.foxstweaks.client.effects.EffectsHud;
import dev.watdafawx.foxstweaks.perf.PerfOverlayRenderer;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.layout.LayoutKit;
import io.github.watdafawx.foxui.layout.Node;
import io.github.watdafawx.foxui.layout.Size;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

/**
 * A small picture of the player's own screen with a square on every place a HUD part can hang from; a click picks one. The part is
 * drawn where it will really be, offsets and size included: the places come from the HUD code itself.
 */
final class HudSpotPicker extends Node {
    static final List<String> KEYS = List.of("magnetHudSpot", "effectsHudSpot", "perfOverlayPlacement");
    private static final int DOT = 5, REACH = 7;

    /** A rectangle in the GUI pixels of the game's own scale. */
    private record Area(int x, int y, int w, int h) {
        double midX() {
            return x + w / 2.0;
        }

        double midY() {
            return y + h / 2.0;
        }
    }

    private final Setting setting;
    private final SettingsSession session;
    private final Supplier<GuiKitTheme> theme;
    private final ItemStack icon;
    private final Consumer<Object> pick;
    private final boolean enabled;
    private final int wide, tall;
    private Object hot;

    HudSpotPicker(Setting setting, SettingsSession session, Supplier<GuiKitTheme> theme, ItemStack icon, int width, boolean enabled,
            Consumer<Object> pick) {
        super(Size.fixed(width), Size.fixed(height(width)));
        this.setting = setting;
        this.session = session;
        this.theme = theme;
        this.icon = icon;
        this.pick = pick;
        this.enabled = enabled;
        this.wide = width - 2;
        this.tall = height(width) - 2;
        onClick((x, y, button) -> {
            Object at = at(x, y);
            if (button != 0 || !enabled || at == null)
                return false;
            LayoutKit.click();
            pick.accept(at);
            return true;
        });
    }

    private static int height(int width) {
        var w = Minecraft.getInstance().getWindow();
        return Mth.clamp(Math.round((width - 2) * w.getHeight() / (float) Math.max(1, w.getWidth())), 40, 160) + 2;
    }

    /** The game's own GUI scale: this screen may have another one. */
    private static int scale() {
        var mc = Minecraft.getInstance();
        return Math.max(1, mc.getWindow().calculateScale(mc.options.guiScale().get(), mc.isEnforceUnicode()));
    }

    private static int screenW() {
        return Math.max(1, Minecraft.getInstance().getWindow().getWidth() / scale());
    }

    private static int screenH() {
        return Math.max(1, Minecraft.getInstance().getWindow().getHeight() / scale());
    }

    /** Where the part is when it hangs from {@code spot}, with or without the offsets chosen. */
    private Area area(Object spot, boolean moved) {
        int w = screenW(), h = screenH();

        return switch (spot) {
            case MagnetHudSpot s -> {
                int size = Math.round(MagnetHud.SIZE * MagnetHud.scale());
                yield keep(MagnetHud.baseX(s, w, size), MagnetHud.baseY(s, h, size), size, size, moved ? "magnetHud" : null, 0, w, h);
            }
            case EffectsHudSpot s when s == EffectsHudSpot.AUTO -> {
                int size = EffectsHud.size();
                yield new Area(w - size - EffectsHud.MARGIN, EffectsHud.MARGIN, size, size);
            }
            case EffectsHudSpot s -> {
                int size = EffectsHud.size();
                yield keep(EffectsHud.baseX(s, w, size), EffectsHud.baseY(s, h, size), size, size, moved ? "effectsHud" : null, 0, w, h);
            }
            default -> {
                String place = spot.toString();
                int own = (int) session.number(SettingsCatalogue.setting("perfOverlayGuiScale"));
                float by = own <= 0 ? 1 : Minecraft.getInstance().getWindow().calculateScale(own, Minecraft.getInstance().isEnforceUnicode())
                        / (float) scale();
                int vw = Math.round(w / by), vh = Math.round(h / by);
                int cw = Math.min(PerfOverlayRenderer.previewWidth(place), vw - 8), ch = PerfOverlayRenderer.previewHeight(place);
                boolean flank = place.equals("flank");
                // Beside the player list there are no offsets
                Area a = keep(PerfOverlayRenderer.anchorX(place, vw, cw),
                        flank ? 10 : PerfOverlayRenderer.anchorY(place, vh, ch, place.equals("bottomCenter") ? Math.round(56 / by) : 6),
                        cw, ch, moved && !flank ? "perfOverlayOffset" : null, 4, vw, vh);
                yield new Area(Math.round(a.x * by), Math.round(a.y * by), Math.round(a.w * by), Math.round(a.h * by));
            }
        };
    }

    private Area keep(int x, int y, int w, int h, String offsets, int margin, int screenW, int screenH) {
        if (offsets != null) {
            x += (int) session.number(SettingsCatalogue.setting(offsets + "X"));
            y += (int) session.number(SettingsCatalogue.setting(offsets + "Y"));
        }
        return new Area(Mth.clamp(x, margin, Math.max(margin, screenW - w - margin)), Mth.clamp(y, margin, Math.max(margin, screenH - h - margin)),
                w, h);
    }

    private int px(double x) {
        return x() + 1 + (int) Math.round(x * wide / screenW());
    }

    private int py(double y) {
        return y() + 1 + (int) Math.round(y * tall / screenH());
    }

    /** Dots are moved apart from the edge so all of each is seen. */
    private int dotX(Object spot) {
        return Mth.clamp(px(area(spot, false).midX()), x() + 6, x() + width() - 6);
    }

    private int dotY(Object spot) {
        return Mth.clamp(py(area(spot, false).midY()), y() + 6, y() + height() - 6);
    }

    private Object at(double mx, double my) {
        Object best = null;
        double closest = REACH * REACH;
        for (Object spot : setting.choices()) {
            if (spot == EffectsHudSpot.AUTO)
                continue;
            double dx = mx - dotX(spot), dy = my - dotY(spot), d = dx * dx + dy * dy;
            if (d <= closest) {
                closest = d;
                best = spot;
            }
        }
        return best;
    }

    @Override
    protected void draw(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        GuiKitTheme t = theme.get();
        int x0 = x() + 1, y0 = y() + 1, x1 = x0 + wide, y1 = y0 + tall;
        Object now = session.get(setting);
        Object at = enabled ? at(mouseX, mouseY) : null;

        if (at != hot) {
            hot = at;
            tooltip(at == null ? null : Component.literal(setting.show(at)));
        }

        g.fill(x(), y(), x() + width(), y() + height(), 0xFF000000 | t.edge & 0xFFFFFF);
        int ground = y0 + Math.round(tall * 0.56F);
        g.fillGradient(x0, y0, x1, ground, 0xFF5B8FD6, 0xFFA9CBEC);
        g.fill(x0, ground, x1, y1, 0xFF4E7D3C);
        g.fill(x0, ground, x1, ground + 1, 0xFF62974B);

        // The hotbar, to scale
        int w = screenW(), h = screenH();
        int bar0 = px(w / 2.0 - 91), bar1 = px(w / 2.0 + 91), barTop = py(h - 22);
        g.fill(bar0, barTop, bar1, y1, 0xC0101418);
        for (int i = 1; i < 9; i++) {
            int x = bar0 + (bar1 - bar0) * i / 9;
            g.fill(x, barTop + 1, x + 1, y1 - 1, 0x60FFFFFF);
        }

        for (Object spot : setting.choices()) {
            if (spot == EffectsHudSpot.AUTO)
                continue;
            int cx = dotX(spot), cy = dotY(spot), r = DOT / 2 + (spot.equals(at) ? 1 : 0);
            g.fill(cx - r - 1, cy - r - 1, cx + r + 2, cy + r + 2, spot.equals(at) ? 0xFF10141A : 0xFFFFFFFF);
            g.fill(cx - r, cy - r, cx + r + 1, cy + r + 1, spot.equals(at) ? 0xFFFFFFFF : 0xFF2C3440);
        }

        marker(g, t, area(now, true), x0, y0, x1, y1);

        if (!enabled)
            g.fill(x0, y0, x1, y1, 0x90000000 | t.rowBg & 0xFFFFFF);
    }

    private void marker(GuiGraphics g, GuiKitTheme t, Area a, int x0, int y0, int x1, int y1) {
        // To scale, but never too small to see
        int w = Math.max(11, px(a.x + a.w) - px(a.x)), h = Math.max(11, py(a.y + a.h) - py(a.y));
        int x = Mth.clamp((int) Math.round(px(a.midX()) - w / 2.0), x0, Math.max(x0, x1 - w));
        int y = Mth.clamp((int) Math.round(py(a.midY()) - h / 2.0), y0, Math.max(y0, y1 - h));

        g.pose().pushPose();
        g.pose().translate(0, 0, 20);
        g.fill(x, y, x + w, y + h, 0xE0181D26);
        g.renderOutline(x, y, w, h, t.accentGold);

        if (setting.key.startsWith("perf")) {
            // Two cards of text, or one
            int cards = w > 30 && a.w > 250 ? 2 : 1, each = (w - 4) / cards;
            for (int c = 0; c < cards; c++)
                for (int line = 0; line * 4 + 6 < h; line++)
                    g.fill(x + 3 + c * each, y + 3 + line * 4, x + 3 + c * each + (each - 4) * (line % 2 == 0 ? 3 : 4) / 4, y + 5 + line * 4,
                            c == 0 ? 0xFFF59E0B : 0xFF38BDF8);
        } else {
            float by = (Math.min(w, h) - 2) / 16F;
            g.pose().translate(x + (w - 16 * by) / 2, y + (h - 16 * by) / 2, 0);
            g.pose().scale(by, by, 0.2F);
            g.renderFakeItem(icon, 0, 0);
        }
        g.pose().popPose();
    }
}
