package dev.watdafawx.foxstweaks.client.kit;

import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;

import java.util.function.Supplier;

import dev.watdafawx.foxstweaks.client.HologramEditorScale;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Compact 62x16 per-screen GUI scale button ({@code Scale: Game / Auto / Nx}), cycling through
 * {@code Game (0) -> Auto (-1) -> 1..max -> Game (0)} (reversed with Shift) and updating
 * {@link HologramEditorScale} immediately.
 */
public final class KitScaleButton extends KitButton {
    private static final int MAX_SCALE = 6;

    public KitScaleButton(Supplier<GuiKitTheme> themeSupplier, int x, int y) {
        this(themeSupplier, x, y, 62, 16);
    }

    public KitScaleButton(Supplier<GuiKitTheme> themeSupplier, int x, int y, int w, int h) {
        super(themeSupplier, x, y, w, h, scaleLabel(), false, KitScaleButton::cycle);
        setTooltip(Tooltip.create(Component.translatable("screen.foxstweaks.spawn_ward.scale.tip")));
    }

    private static void cycle(Button button) {
        int cur = KitPreferences.savedGuiScale();
        int max = Math.min(MAX_SCALE, HologramEditorScale.windowMax());
        int next;
        if (Screen.hasShiftDown()) {
            if (cur == 0)
                next = max;
            else if (cur == HologramEditorScale.AUTO)
                next = 0;
            else if (cur == 1)
                next = HologramEditorScale.AUTO;
            else
                next = cur - 1;
        } else {
            if (cur == 0)
                next = HologramEditorScale.AUTO;
            else if (cur == HologramEditorScale.AUTO)
                next = 1;
            else if (cur >= max)
                next = 0;
            else
                next = cur + 1;
        }
        KitPreferences.saveGuiScale(next);
        HologramEditorScale.apply();
        button.setMessage(scaleLabel());
    }

    public static Component scaleLabel() {
        int s = KitPreferences.savedGuiScale();
        if (s == HologramEditorScale.AUTO)
            return Component.translatable("screen.foxstweaks.spawn_ward.scale.auto", HologramEditorScale.spawnWardAuto());
        if (s == 0)
            return Component.translatable("screen.foxstweaks.spawn_ward.scale.game");
        return Component.translatable("screen.foxstweaks.spawn_ward.scale.fixed", s);
    }
}
