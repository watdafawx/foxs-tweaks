package dev.watdafawx.foxstweaks.client.kit;

import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;

import java.util.function.Supplier;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Compact 16x16 top-right theme toggle button (Auto / Light / Dark) using crisp 12x12 pixel-art icons
 * with light/dark icon rows selected automatically from the button's sampled surface luminance.
 */
public final class KitThemeToggle extends KitButton {
    public static final ResourceLocation THEME_ICONS = ResourceLocation.fromNamespaceAndPath(
            FoxsTweaks.MODID, "textures/gui/spawn_ward_theme_icons.png");

    public KitThemeToggle(Supplier<GuiKitTheme> themeSupplier, int x, int y, OnPress onPress) {
        this(themeSupplier, x, y, 16, 16, onPress);
    }

    public KitThemeToggle(Supplier<GuiKitTheme> themeSupplier, int x, int y, int w, int h, OnPress onPress) {
        super(themeSupplier, x, y, w, h, Component.translatable("screen.foxstweaks.spawn_ward.theme.narration"), false, onPress);
        updateTooltip();
    }

    public void updateTooltip() {
        GuiKitTheme theme = theme();
        String curKey = switch (theme.mode) {
            case AUTO -> theme.packIsDark
                    ? "screen.foxstweaks.spawn_ward.theme.auto_dark"
                    : "screen.foxstweaks.spawn_ward.theme.auto_light";
            case LIGHT -> "screen.foxstweaks.spawn_ward.theme.light";
            case DARK -> "screen.foxstweaks.spawn_ward.theme.dark";
        };
        String nextKey = switch (theme.nextMode()) {
            case AUTO -> "screen.foxstweaks.spawn_ward.theme.next_auto";
            case LIGHT -> "screen.foxstweaks.spawn_ward.theme.next_light";
            case DARK -> "screen.foxstweaks.spawn_ward.theme.next_dark";
        };
        setTooltip(Tooltip.create(Component.translatable(curKey).append("\n").append(Component.translatable(nextKey))));
    }

    @Override
    protected void renderLabel(GuiGraphics gg, int color, int yOff) {
        GuiKitTheme theme = theme();
        boolean hovered = this.active && this.isHovered();
        int bg = hovered ? theme.btnHoverBg : theme.btnBg;
        boolean lightBg = GuiKitTheme.relativeLuminance(bg) >= 0.25;
        int col = switch (theme.mode) {
            case AUTO -> 0;
            case LIGHT -> 1;
            case DARK -> 2;
        };
        int u = col * 12;
        int v = lightBg ? 12 : 0;
        int ix = getX() + (width - 12) / 2;
        int iy = getY() + (height - 12) / 2 + yOff;
        gg.blit(THEME_ICONS, ix, iy, u, v, 12, 12, 36, 24);
    }
}
