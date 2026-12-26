package dev.watdafawx.foxstweaks.client.effects;

import java.util.ArrayList;
import java.util.List;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.ClientConfig.EffectsHudSpot;
import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Entry;
import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Seen;
import dev.watdafawx.foxstweaks.client.effects.EffectsDraw.Motion;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitSlider;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;

/** Moves and resizes the effects HUD: drag it, scroll over it, or nudge it with the arrow keys. */
public class EffectsHudScreen extends Screen {
    private static final int W = 226, H = 76, SNAP = 6;

    private final Screen back;
    private final GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    private final Motion motion = new Motion();
    /** Stand-ins, so there is something to place when nothing is active. */
    private final EffectTracker sample = sample();
    public Rect2i covered = new Rect2i(0, 0, 0, 0);
    private boolean dragging;
    private double grabX, grabY;
    private int left, top, lineX = -1, lineY = -1;

    public EffectsHudScreen(Screen back) {
        super(Component.translatable("foxstweaks.effects.hud.title"));
        this.back = back;
    }

    private static EffectTracker sample() {
        var out = new EffectTracker();

        for (int tick = 0; tick < 3; tick++) {
            List<Seen> seen = new ArrayList<>();

            for (Holder<MobEffect> kept : List.of(MobEffects.NIGHT_VISION, MobEffects.REGENERATION, MobEffects.FIRE_RESISTANCE,
                    MobEffects.LUCK, MobEffects.DAMAGE_BOOST))
                seen.add(seen(new MobEffectInstance(kept, 400)));

            // Only one instance of the timed ones ever: they are not refreshed.
            if (tick == 0) {
                out.observe(List.of(seen(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 1800, 1))), false);
                out.get(BuiltId.of(MobEffects.MOVEMENT_SPEED)).left = 1240;
            }

            seen.add(new Seen(BuiltId.of(MobEffects.MOVEMENT_SPEED), out.get(BuiltId.of(MobEffects.MOVEMENT_SPEED)).token, 1240, 1, false));
            out.observe(seen, false);
        }

        return out;
    }

    private static Seen seen(MobEffectInstance effect) {
        return new Seen(BuiltId.of(effect.getEffect()), effect, effect.getDuration(), effect.getAmplifier(), false);
    }

    private static final class BuiltId {
        static String of(Holder<MobEffect> effect) {
            return effect.unwrapKey().orElseThrow().location().toString();
        }
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("foxstweaks.effects.hud." + key, args);
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = height - H - 52;

        var size = new KitSlider(() -> theme, left + 8, top + 32, W - 16, 16, text("size").getString(), 50, 300,
                ClientConfig.EFFECTS_HUD_SCALE.get(), "%", 0xFF56B4E9, this::resize);
        size.setTooltip(Tooltip.create(text("size.tip")));
        addRenderableWidget(size);
        var reset = new KitButton(() -> theme, left + 8, top + 52, 103, 16, text("reset"), b -> {
            ClientConfig.EFFECTS_HUD_SPOT.set(EffectsHudSpot.AUTO);
            ClientConfig.EFFECTS_HUD_X.set(0);
            ClientConfig.EFFECTS_HUD_Y.set(0);
            ClientConfig.EFFECTS_HUD_SCALE.set(100);
            rebuildWidgets();
        });
        reset.setTooltip(Tooltip.create(text("reset.tip")));
        addRenderableWidget(reset);
        addRenderableWidget(new KitButton(() -> theme, left + 115, top + 52, 103, 16, text("done"), b -> onClose()).setPrimary(true));
    }

    /** Keeps the ring's middle where it is, unless the place is still automatic. */
    private void resize(int percent) {
        var was = EffectsHud.spot(width, height);
        boolean auto = ClientConfig.EFFECTS_HUD_SPOT.get() == EffectsHudSpot.AUTO;
        ClientConfig.EFFECTS_HUD_SCALE.set(percent);

        if (!auto) {
            int size = Math.round(EffectsDraw.RING * EffectsHud.scale());
            // One already against an edge stays against it.
            int x = was.x() <= EffectsHud.MARGIN ? was.x() : was.x() + was.size() >= width - EffectsHud.MARGIN
                    ? was.x() + was.size() - size : was.x() + (was.size() - size) / 2;
            int y = was.y() <= EffectsHud.MARGIN ? was.y() : was.y() + was.size() >= height - EffectsHud.MARGIN
                    ? was.y() + was.size() - size : was.y() + (was.size() - size) / 2;
            EffectsHud.hang(x, y, width, height);
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // No dimming or blur: the place has to be judged against the game.
        theme.drawPanel(g, left, top, W, H);
        g.drawString(font, title, left + 9, top + 8, theme.text, false);
        g.drawString(font, text("help"), left + 9, top + 19, theme.muted, false);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        List<Entry> kept = EffectsClient.kept(true), timed = EffectsClient.countdowns(true);

        if (kept.isEmpty() && timed.isEmpty()) {
            kept = sample.kept();
            timed = sample.countdowns();
        }

        g.pose().pushPose();
        g.pose().translate(0, 0, 200);

        if (dragging)
            guides(g);

        var at = EffectsHud.spot(width, height);
        var box = EffectsHud.draw(g, motion, at, width, height, kept, timed, List.of());

        if (box != null) {
            covered = box;
            g.renderOutline(box.getX() - 2, box.getY() - 2, box.getWidth() + 4, box.getHeight() + 4,
                    dragging || over(mouseX, mouseY) ? EffectsDraw.PIN : 0x90FFFFFF);
        }

        g.pose().popPose();
    }

    private void guides(GuiGraphics g) {
        for (int i = 0; lineX >= 0 && i < height; i += 6)
            g.fill(lineX, i, lineX + 1, i + 3, EffectsDraw.PIN);

        for (int i = 0; lineY >= 0 && i < width; i += 6)
            g.fill(i, lineY, i + 3, lineY + 1, EffectsDraw.PIN);
    }

    private boolean over(double x, double y) {
        return x >= covered.getX() - 2 && y >= covered.getY() - 2 && x < covered.getX() + covered.getWidth() + 2
                && y < covered.getY() + covered.getHeight() + 2;
    }

    private void moveTo(int x, int y, boolean snap) {
        int size = Math.round(EffectsDraw.RING * EffectsHud.scale()), m = EffectsHud.MARGIN;
        lineX = lineY = -1;

        if (snap) {
            int sx = snap(x, m, (width - size) / 2, width - size - m), sy = snap(y, m, (height - size) / 2, height - size - m);

            if (sx != x || sx == m || sx == width - size - m)
                lineX = sx <= m ? m - 1 : sx >= width - size - m ? width - m : sx == (width - size) / 2 ? width / 2 : -1;

            if (sy != y || sy == m || sy == height - size - m)
                lineY = sy <= m ? m - 1 : sy >= height - size - m ? height - m : sy == (height - size) / 2 ? height / 2 : -1;

            x = sx;
            y = sy;
        }

        EffectsHud.hang(x, y, width, height);
    }

    private static int snap(int at, int... edges) {
        for (int edge : edges)
            if (Math.abs(at - edge) < SNAP)
                return edge;

        return at;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // The HUD first: it may lie over the panel.
        if (button == 0 && over(mouseX, mouseY)) {
            var at = EffectsHud.spot(width, height);
            dragging = true;
            grabX = mouseX - at.x();
            grabY = mouseY - at.y();
            return true;
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (!dragging)
            return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);

        moveTo((int) Math.round(mouseX - grabX), (int) Math.round(mouseY - grabY), !hasShiftDown());
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        dragging = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (super.mouseScrolled(mouseX, mouseY, scrollX, scrollY))
            return true;

        resize(Mth.clamp(ClientConfig.EFFECTS_HUD_SCALE.get() + (int) Math.signum(scrollY) * 5, 50, 300));
        rebuildWidgets();
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // GLFW right, left, down, up.
        if (keyCode >= 262 && keyCode <= 265) {
            int step = hasShiftDown() ? 10 : 1;
            var at = EffectsHud.spot(width, height);
            moveTo(at.x() + (keyCode == 262 ? step : keyCode == 263 ? -step : 0), at.y() + (keyCode == 264 ? step : keyCode == 265 ? -step : 0), false);
            return true;
        }

        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void removed() {
        ClientConfig.SPEC.save();
    }

    @Override
    public void onClose() {
        minecraft.setScreen(back);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
