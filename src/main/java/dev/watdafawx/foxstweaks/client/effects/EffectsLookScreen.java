package dev.watdafawx.foxstweaks.client.effects;

import java.util.List;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.ClientConfig.EffectsStyle;
import dev.watdafawx.foxstweaks.client.effects.EffectsDraw.Motion;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;

/** Picks how the effects look, for the HUD and the inventory panel apart. A click counts at once; hovering only previews. */
public class EffectsLookScreen extends Screen {
    private static final int W = 312, H = 236, LIST = 94, ROW = 18;
    /** Which of the two was open last. */
    private static boolean panel;

    private final Screen back;
    private final GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    private final EffectsSample sample = new EffectsSample();
    private final Motion motion = new Motion();
    private int left, top;
    private EffectsLook last;
    /** Where the preview is, for the dev check. */
    public Rect2i stage = new Rect2i(0, 0, 0, 0);

    public EffectsLookScreen(Screen back) {
        super(Component.translatable("foxstweaks.effects.look.title"));
        this.back = back;
    }

    private static ModConfigSpec.EnumValue<EffectsStyle> chosen() {
        return panel ? ClientConfig.EFFECTS_PANEL_LOOK : ClientConfig.EFFECTS_HUD_LOOK;
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        int x = left + 8, w = W - 16;
        stage = new Rect2i(x + LIST + 6, top + 46, w - LIST - 6, EffectsStyle.values().length * ROW - 2);
        tab(x, "hud", false);
        tab(x + w / 2 + 2, "panel", true);

        for (EffectsStyle style : EffectsStyle.values()) {
            var button = new KitButton(() -> theme, x, top + 46 + style.ordinal() * ROW, LIST, ROW - 2, style.getTranslatedName(), b -> {
                chosen().set(style);
                ClientConfig.SPEC.save();
                rebuildWidgets();
            }).setSelected(chosen().get() == style);
            addRenderableWidget(button);
        }

        addRenderableWidget(new KitButton(() -> theme, x, top + H - 23, w, 16, Component.translatable("foxstweaks.effects.look.done"), b -> onClose()));
    }

    private void tab(int x, String key, boolean of) {
        var button = new KitButton(() -> theme, x, top + 23, (W - 20) / 2, 18, Component.translatable("foxstweaks.effects.look." + key), b -> {
            panel = of;
            rebuildWidgets();
        }).setSelected(panel == of);
        button.setTooltip(Tooltip.create(Component.translatable("foxstweaks.effects.look." + key + ".tip")));
        addRenderableWidget(button);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        FoxKit.frost(g, partialTick);
        super.renderBackground(g, mouseX, mouseY, partialTick);
        theme.drawPanel(g, left, top, W, H);
        g.drawString(font, title, left + 10, top + 9, theme.text, false);
        int x = stage.getX(), y = stage.getY(), w = stage.getWidth(), h = stage.getHeight();
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xFF0B0B11);

        // Something like a bright day, the hardest background for the HUD.
        g.fillGradient(x, y, x + w, y + h * 2 / 3, 0xFF6E9BD8, 0xFFB5D0EE);
        g.fillGradient(x, y + h * 2 / 3, x + w, y + h, 0xFF6FA548, 0xFF4C7A32);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        var style = chosen().get();

        for (EffectsStyle s : EffectsStyle.values())
            if (mouseX >= left + 8 && mouseX < left + 8 + LIST && mouseY >= top + 46 + s.ordinal() * ROW && mouseY < top + 44 + (s.ordinal() + 1) * ROW)
                style = s;

        var look = EffectsLook.of(style);

        // Both looks' pieces under the same names would fly across.
        if (look != last)
            motion.forget();

        last = look;
        // Written out below instead of a tooltip, which would lie over the preview.
        int line = top + 47 + EffectsStyle.values().length * ROW;

        for (var words : font.split(Component.translatable("foxstweaks.effects.look." + style.name().toLowerCase(java.util.Locale.ROOT) + ".tip"), W - 20)) {
            g.drawString(font, words, left + 10, line, theme.muted, false);
            line += 10;
        }

        int x = stage.getX(), y = stage.getY(), w = stage.getWidth(), h = stage.getHeight();
        g.enableScissor(x, y, x + w, y + h);

        if (panel)
            EffectsPanel.sample(g, theme, look, motion, x + w / 2, y + h / 2, 6, sample.kept(), sample.countdowns());
        else {
            g.pose().pushPose();
            g.pose().translate(x, y, 0);
            EffectsHud.draw(g, look, motion, new EffectsHud.Spot(w - look.size() - 6, 6, look.size(), 1), w, h, sample.kept(), sample.countdowns(), List.of());
            g.pose().popPose();
        }

        g.disableScissor();
    }

    @Override
    public void tick() {
        sample.tick();
    }

    @Override
    public void onClose() {
        minecraft.setScreen(back);
    }

    @Override
    public boolean isPauseScreen() {
        return back != null && back.isPauseScreen();
    }
}
