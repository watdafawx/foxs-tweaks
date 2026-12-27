package dev.watdafawx.foxstweaks.client.effects;

import java.util.List;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitToggleButton;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Settings of the effects display, behind the cog of its inventory panel and in the mod's config screen. */
public class EffectsScreen extends Screen {
    private static final int W = 210, H = 164;

    private final Screen back;
    private final GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    private int left, top;

    public EffectsScreen(Screen back) {
        super(Component.translatable("foxstweaks.effects.settings.title"));
        this.back = back;
    }

    static Component text(String key, Object... args) {
        return Component.translatable("foxstweaks.effects.settings." + key, args);
    }

    private <T extends AbstractWidget> void add(T widget, String key) {
        widget.setTooltip(Tooltip.create(text(key + ".tip")));
        addRenderableWidget(widget);
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        int x = left + 8, w = W - 16, half = (w - 4) / 2;

        add(new KitToggleButton(() -> theme, x, top + 24, w, 18, text("enabled"), () -> ClientConfig.EFFECTS_ENABLED.get(),
                b -> flip(ClientConfig.EFFECTS_ENABLED)), "enabled");
        add(new KitToggleButton(() -> theme, x, top + 44, w, 18, text("animate"), () -> ClientConfig.EFFECTS_ANIMATE.get(),
                b -> flip(ClientConfig.EFFECTS_ANIMATE)), "animate");
        add(new KitButton(() -> theme, x, top + 68, w, 18, text("looks"), b -> minecraft.setScreen(new EffectsLookScreen(this))), "looks");
        add(new KitButton(() -> theme, x, top + 90, half, 18, text("edithud"),
                b -> minecraft.setScreen(new EffectsHudScreen(this))), "edithud");
        add(new KitButton(() -> theme, x + half + 4, top + 90, half, 18, text("resetpanel"), b -> EffectsPanel.reset()), "resetpanel");

        forget(x, half, "unpin", ClientConfig.EFFECTS_PINNED);
        add(new KitButton(() -> theme, x + half + 4, top + 112, half, 18, text("filters"),
                b -> minecraft.setScreen(new EffectsFilterScreen(this))), "filters");

        addRenderableWidget(new KitButton(() -> theme, x, top + 138, w, 18, text("done"), b -> onClose()));
    }

    private void forget(int x, int w, String key, net.neoforged.neoforge.common.ModConfigSpec.ConfigValue<List<? extends String>> list) {
        var button = new KitButton(() -> theme, x, top + 112, w, 18, text(key, list.get().size()), b -> {
            list.set(List.of());
            ClientConfig.SPEC.save();
            rebuildWidgets();
        });
        button.active = !list.get().isEmpty();
        add(button, key);
    }

    private static void flip(net.neoforged.neoforge.common.ModConfigSpec.BooleanValue value) {
        value.set(!value.get());
        ClientConfig.SPEC.save();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        FoxKit.frost(g, partialTick);
        super.renderBackground(g, mouseX, mouseY, partialTick);
        theme.drawPanel(g, left, top, W, H);
        g.drawString(font, title, left + 10, top + 9, theme.text, false);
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
