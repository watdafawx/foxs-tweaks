package dev.watdafawx.foxstweaks.client.infuser;

import dev.watdafawx.foxstweaks.infuser.InfuserApothNetwork;
import dev.watdafawx.foxstweaks.infuser.InfuserMenuAccess;
import dev.watdafawx.foxstweaks.infuser.InfuserScreenAccess;
import dev.watdafawx.foxstweaks.infuser.InfuserSyncState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * Client half of the Enchanting Infuser x Apothic Enchanting integration. Registered from {@code FoxsTweaks} only on a
 * client with both mods. Adds a mode button to the Infuser's screen; in infusion mode it hides the Infuser's list,
 * search box and buttons and shows {@link InfuserPanel} (three Raven-style sliders, a result preview and an Infuse
 * button) in their place. Nothing appears until the server sends a {@link InfuserApothNetwork.Sync}, so a server
 * without Fox's Tweaks (or with the integration off) leaves the Infuser exactly as it was - apart from the list refresh
 * on init, which fixes the Infuser's own empty-list-after-recipe-viewer bug on any server.
 */
public final class InfuserClient {
    /** Mode the screen was last built for; null = built without a sync. */
    @Nullable
    private static Boolean shownMode;
    private static int shownContainer = -1;
    @Nullable
    private static InfuserApothNetwork.Set pending;

    private InfuserClient() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(InfuserClient::onInit);
        NeoForge.EVENT_BUS.addListener(InfuserClient::onTick);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> InfuserSyncState.clear());
    }

    @Nullable
    static AbstractContainerScreen<?> infuserScreen(@Nullable Object screen) {
        if (screen instanceof InfuserScreenAccess && screen instanceof AbstractContainerScreen<?> acs && acs.getMenu() instanceof InfuserMenuAccess)
            return acs;

        return null;
    }

    private static void onInit(ScreenEvent.Init.Post event) {
        var screen = infuserScreen(event.getScreen());
        if (screen == null)
            return;

        ((InfuserScreenAccess) screen).foxstweaks$refreshList();
        int id = screen.getMenu().containerId;
        var sync = InfuserSyncState.get(id);
        shownContainer = id;
        shownMode = sync == null ? null : sync.infusion();
        if (sync == null)
            return;

        int x = screen.getGuiLeft();
        int y = screen.getGuiTop();
        boolean infusion = sync.infusion();
        // Left column, under the Infuser's own item slot and button: the column right of the list is its scroll bar,
        // and the list widget (which spans it) would take the click first.
        event.addListener(new IconButton(x + 6, y + 72, new ItemStack(infusion ? Items.ENCHANTED_BOOK : Items.AMETHYST_SHARD),
                Component.translatable(infusion ? "foxstweaks.infuser.mode.enchant" : "foxstweaks.infuser.mode.infuse"),
                Component.translatable(infusion ? "foxstweaks.infuser.mode.enchant.tip" : "foxstweaks.infuser.mode.infuse.tip"),
                b -> toggleMode(id)));
        if (!infusion)
            return;

        ((InfuserScreenAccess) screen).foxstweaks$hideEnchanting();
        var infuse = Button.builder(Component.translatable("foxstweaks.infuser.infuse"), b -> send(new InfuserApothNetwork.Infuse(id)))
                .bounds(x + 148, y + 64, 40, 18).build();
        var panel = new InfuserPanel(screen, x + 30, y + 18, infuse);
        event.addListener(panel);
        event.addListener(infuse);
        event.addListener(new IconButton(x + 6, y + 14, new ItemStack(Items.BOOKSHELF),
                Component.translatable("foxstweaks.infuser.auto"),
                Component.translatable("foxstweaks.infuser.auto.tip", fmt(sync.shelfEterna()), fmt(sync.shelfQuanta()), fmt(sync.shelfArcana())),
                b -> setStats(id, true, -1, -1, -1, true)));
    }

    private static void onTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        var screen = infuserScreen(mc.screen);
        if (screen == null) {
            flush();
            return;
        }

        int id = screen.getMenu().containerId;
        var sync = InfuserSyncState.get(id);
        if (sync != null && (shownContainer != id || shownMode == null || shownMode != sync.infusion()))
            screen.resize(mc, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
        flush();
    }

    private static void toggleMode(int id) {
        var sync = InfuserSyncState.get(id);
        if (sync != null)
            setStats(id, !sync.infusion(), sync.storedEterna(), sync.storedQuanta(), sync.storedArcana(), true);
    }

    /** Sets the mode/stats locally at once and queues the packet (sent at most once per tick, or now). */
    static void setStats(int id, boolean infusion, int e, int q, int a, boolean now) {
        InfuserSyncState.echo(id, infusion, e, q, a);
        pending = new InfuserApothNetwork.Set(id, infusion, e, q, a);
        if (now)
            flush();
    }

    static void flush() {
        var set = pending;
        pending = null;
        if (set != null)
            send(set);
    }

    static void send(CustomPacketPayload payload) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null && connection.hasChannel(payload.type()))
            PacketDistributor.sendToServer(payload);
    }

    static String fmt(float value) {
        return value == Math.floor(value) ? Integer.toString((int) value) : String.format("%.1f", value);
    }

    /** An 18x18 button showing an item, like the Infuser's own small buttons. */
    static final class IconButton extends Button {
        private final ItemStack icon;

        IconButton(int x, int y, ItemStack icon, Component name, Component tip, OnPress onPress) {
            super(x, y, 18, 18, name, onPress, DEFAULT_NARRATION);
            this.icon = icon;
            setTooltip(Tooltip.create(name.copy().append("\n").append(tip)));
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            super.renderWidget(graphics, mouseX, mouseY, partialTick);
            graphics.renderFakeItem(icon, getX() + 1, getY() + 1);
        }

        @Override
        public void renderString(GuiGraphics graphics, net.minecraft.client.gui.Font font, int color) {
            // Icon only; the name is in the tooltip.
        }
    }
}
