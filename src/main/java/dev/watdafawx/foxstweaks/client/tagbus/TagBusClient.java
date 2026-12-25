package dev.watdafawx.foxstweaks.client.tagbus;

import dev.watdafawx.foxstweaks.Config;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Puts the "Editor" button on ExtendedAE's tag bus screens. Registered from {@code FoxsTweaks} only when ExtendedAE is
 * loaded; it never names an ExtendedAE class: a screen is a tag bus screen exactly when
 * {@code mixin/ExtendedAeTagBusScreenMixin} made it implement {@link TagBusScreenAccess}. Neither screen overrides
 * {@code init()}, so the button goes in on {@link ScreenEvent.Init.Post}, which also re-adds it after a resize.
 */
public final class TagBusClient {
    /** Where the button sits inside the 176-wide bus GUI: right of the title, left of AE2's priority tab (x 152). */
    static final int BUTTON_X = 108, BUTTON_Y = 3, BUTTON_W = 40, BUTTON_H = 12;

    private static AbstractContainerMenu watched;

    private TagBusClient() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(TagBusClient::onInit);
        TagBusSimple.init();
        watchTicks();
    }

    private static boolean watching;

    /** The Tag Card's screen buttons open the same editor over a container, with or without ExtendedAE. */
    static void watchTicks() {
        if (!watching) {
            watching = true;
            NeoForge.EVENT_BUS.addListener(TagBusClient::onTick);
        }
    }

    private static void onInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof TagBusScreenAccess bus) || !(event.getScreen() instanceof AbstractContainerScreen<?> screen))
            return;

        if (!Config.enabled(Config.TAG_BUS_EDITOR))
            return;

        watched = null;
        var button = new EditorButton(screen.getGuiLeft() + BUTTON_X, screen.getGuiTop() + BUTTON_Y,
                () -> Minecraft.getInstance().setScreen(new TagBusEditorScreen(screen, bus)));
        event.addListener(button);
    }

    /**
     * The editor replaces the bus screen without closing its container (that is what lets Done return to it). If the
     * editor is left some other way and nothing returns to the bus, close the container like the bus screen would.
     */
    static void watchMenu(AbstractContainerMenu menu) {
        watched = menu;
    }

    private static void onTick(ClientTickEvent.Post event) {
        if (watched == null)
            return;

        var mc = Minecraft.getInstance();

        if (mc.player == null || mc.player.containerMenu != watched) {
            watched = null;
            return;
        }

        if (mc.screen == null) {
            mc.player.closeContainer();
            watched = null;
        } else if (mc.screen instanceof AbstractContainerScreen<?> s && s.getMenu() != watched || mc.screen instanceof TagBusEditorScreen)
            watched = null;
    }

    /** A compact button in the bus screen's own dark look: AE2's vanilla-style buttons are too tall for the title row. */
    static final class EditorButton extends AbstractButton {
        private final Runnable onPress;

        EditorButton(int x, int y, Runnable onPress) {
            super(x, y, BUTTON_W, BUTTON_H, Component.translatable("foxstweaks.tagbus.button"));
            this.onPress = onPress;
            setTooltip(Tooltip.create(Component.translatable("foxstweaks.tagbus.button.tip")));
        }

        @Override
        public void onPress() {
            onPress.run();
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
            boolean hot = isHoveredOrFocused();
            g.fill(getX(), getY(), getX() + width, getY() + height, hot ? 0xF0303A4A : 0xE0181C24);
            g.renderOutline(getX(), getY(), width, height, hot ? 0xFFFFD080 : 0xFF7A8AA0);
            var font = Minecraft.getInstance().font;
            g.drawCenteredString(font, getMessage(), getX() + width / 2, getY() + (height - 8) / 2, hot ? 0xFFFFD080 : 0xFFE0E0E0);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput out) {
            defaultButtonNarrationText(out);
        }
    }
}
