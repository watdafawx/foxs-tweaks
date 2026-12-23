package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import java.util.List;

import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.attribute.AttributeDial;
import dev.watdafawx.foxstweaks.attribute.AttributeDialNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Client half of the attribute dial: the table the server last sent, the hotkey, and the button on the inventory screen.
 * The screen itself is {@link AttributeDialScreen}.
 */
@EventBusSubscriber(modid = FoxsTweaks.MODID, value = Dist.CLIENT)
public final class AttributeDialClient {
    private static volatile List<AttributeDial.Entry> entries = List.of();
    /** Bumped on every table from the server, so an open screen knows to rebuild its rows. */
    private static volatile int version;

    private AttributeDialClient() {
    }

    public static void receive(List<AttributeDial.Entry> table) {
        entries = List.copyOf(table);
        version++;
    }

    public static List<AttributeDial.Entry> entries() {
        return entries;
    }

    public static int version() {
        return version;
    }

    public static boolean available() {
        Minecraft mc = Minecraft.getInstance();
        return Config.ATTRIBUTE_DIAL.get() && mc.player != null && mc.getConnection() != null
                && mc.getConnection().hasChannel(AttributeDialNetwork.Open.TYPE);
    }

    public static void send(net.minecraft.network.protocol.common.custom.CustomPacketPayload payload) {
        if (available())
            PacketDistributor.sendToServer(payload);
    }

    public static void open(Screen parent) {
        if (available())
            Minecraft.getInstance().setScreen(new AttributeDialScreen(parent));
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();

        while (FoxsTweaksKeys.OPEN_ATTRIBUTE_DIAL.consumeClick()) {
            if (mc.screen == null)
                open(null);
        }
    }

    /** The same key with the inventory (or any container) open: the dial opens over it and closing returns to it. */
    @SubscribeEvent
    public static void onScreenKey(ScreenEvent.KeyPressed.Pre event) {
        Screen screen = event.getScreen();

        if (!(screen instanceof AbstractContainerScreen<?>) || screen.getFocused() instanceof EditBox)
            return;

        if (FoxsTweaksKeys.OPEN_ATTRIBUTE_DIAL.matches(event.getKeyCode(), event.getScanCode()) && available()) {
            open(screen);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onInventoryInit(ScreenEvent.Init.Post event) {
        if (event.getScreen() instanceof InventoryScreen inventory && Config.ATTRIBUTE_DIAL.get())
            event.addListener(new DialButton(inventory));
    }

    /**
     * Kit icon button (three sliders) in the inventory's top-right corner, above the crafting grid. It follows the inventory every
     * frame because Apothic Attributes' own panel shifts the whole inventory sideways when it opens.
     */
    public static final class DialButton extends io.github.watdafawx.foxui.KitIconButton {
        private static final int SIZE = 14;
        private final InventoryScreen inventory;

        public DialButton(InventoryScreen inventory) {
            super(FoxKit.PREFS::loadTheme, 0, 0, SIZE, io.github.watdafawx.foxui.KitSprites.Icon.SLIDERS,
                    Component.translatable("foxstweaks.dial.button"), b -> open(inventory));
            this.inventory = inventory;
            reposition();
        }

        private void reposition() {
            setX(inventory.getGuiLeft() + inventory.getXSize() - SIZE - 4);
            setY(inventory.getGuiTop() + 3);
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            reposition();
            super.renderWidget(g, mouseX, mouseY, partialTick);
        }
    }
}
