package dev.watdafawx.foxstweaks.client.infuser;

import java.lang.reflect.Method;

import dev.watdafawx.foxstweaks.client.compat.InfuserApothRecipes;
import dev.watdafawx.foxstweaks.infuser.InfuserApothNetwork;
import dev.watdafawx.foxstweaks.infuser.InfuserHooks;
import dev.watdafawx.foxstweaks.infuser.InfuserMenuAccess;
import dev.watdafawx.foxstweaks.infuser.InfuserScreenAccess;
import dev.watdafawx.foxstweaks.infuser.InfuserSyncState;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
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
 * client with both mods. Docks a collapsible Apothic Infusion side panel to the left edge of {@code InfuserScreen}
 * (leaving the Infuser's own list, search box, enchant button and Advanced repair button completely untouched). Nothing
 * appears until the server sends a {@link InfuserApothNetwork.Sync}, apart from the list refresh on init which fixes
 * the Infuser's own empty-list-after-recipe-viewer bug on any server.
 */
public final class InfuserClient {
    static final int TAB_W = 26;
    static final int TAB_H = 24;
    static final int TAB_OVERLAP = 2;
    static final int TAB_OFFSET_Y = 8;

    /** Whether the screen was last built with the side panel open; null = built without a sync. */
    @Nullable
    private static Boolean shownOpen;
    private static int shownContainer = -1;
    private static int trackedSlotContainer = -1;
    private static ItemStack trackedSlotStack = ItemStack.EMPTY;
    private static boolean drivingEnchantButton;
    @Nullable
    private static Method refreshMessageMethod;
    @Nullable
    private static InfuserApothNetwork.Set pending;

    private InfuserClient() {
    }

    public static void init() {
        InfuserHooks.clientBulkInfuse = id -> {
            if (!Screen.hasShiftDown())
                return false;
            send(new InfuserApothNetwork.Infuse(id, true));
            return true;
        };
        NeoForge.EVENT_BUS.addListener(InfuserClient::onInit);
        NeoForge.EVENT_BUS.addListener(InfuserClient::onTick);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            InfuserSyncState.clear();
            trackedSlotContainer = -1;
            trackedSlotStack = ItemStack.EMPTY;
        });
    }

    @Nullable
    static AbstractContainerScreen<?> infuserScreen(@Nullable Object screen) {
        if (screen instanceof InfuserScreenAccess && screen instanceof AbstractContainerScreen<?> acs && acs.getMenu() instanceof InfuserMenuAccess)
            return acs;

        return null;
    }

    /**
     * Bounding rectangle of our docked tab or open side panel on {@code screen}, for JEI/EMI exclusion areas. Null when
     * {@code screen} is not an Infuser screen or has no server sync.
     */
    @Nullable
    public static Rect2i extraArea(AbstractContainerScreen<?> screen) {
        if (infuserScreen(screen) == null)
            return null;

        var sync = InfuserSyncState.get(screen.getMenu().containerId);
        if (sync == null)
            return null;

        if (sync.infusion()) {
            int px = panelX(screen);
            int py = panelY(screen);
            return new Rect2i(px, py, InfuserPanel.PANEL_W, InfuserPanel.PANEL_H);
        }
        int tx = Math.max(0, screen.getGuiLeft() - TAB_W + TAB_OVERLAP);
        int ty = screen.getGuiTop() + TAB_OFFSET_Y;
        return new Rect2i(tx, ty, TAB_W, TAB_H);
    }

    private static int panelX(AbstractContainerScreen<?> screen) {
        return Math.max(2, screen.getGuiLeft() - InfuserPanel.PANEL_W - 2);
    }

    private static int panelY(AbstractContainerScreen<?> screen) {
        return screen.getGuiTop() + 4;
    }

    private static void onInit(ScreenEvent.Init.Post event) {
        var screen = infuserScreen(event.getScreen());
        if (screen == null)
            return;

        ((InfuserScreenAccess) screen).foxstweaks$refreshList();
        int id = screen.getMenu().containerId;
        var sync = InfuserSyncState.get(id);
        shownContainer = id;
        shownOpen = sync == null ? null : sync.infusion();
        if (sync == null)
            return;

        if (!sync.infusion()) {
            int tx = Math.max(0, screen.getGuiLeft() - TAB_W + TAB_OVERLAP);
            int ty = screen.getGuiTop() + TAB_OFFSET_Y;
            event.addListener(new TabButton(screen, tx, ty, b -> togglePanel(id)));
            return;
        }

        int px = panelX(screen);
        int py = panelY(screen);
        var close = Button.builder(Component.literal("\u00D7"), b -> togglePanel(id))
                .bounds(px + InfuserPanel.PANEL_W - 20, py + 4, 14, 14)
                .tooltip(Tooltip.create(Component.translatable("foxstweaks.infuser.panel.hide")))
                .build();
        final InfuserPanel[] panelRef = new InfuserPanel[1];
        var fit = Button.builder(Component.translatable("foxstweaks.infuser.fit"), b -> {
                    if (panelRef[0] != null)
                        panelRef[0].snapToRecipe();
                })
                .bounds(px + 7, py + 122, 52, 18)
                .build();
        var shelves = Button.builder(Component.translatable("foxstweaks.infuser.auto"), b -> setStats(id, true, -1, -1, -1, true))
                .bounds(px + 62, py + 122, 60, 18)
                .tooltip(Tooltip.create(Component.translatable("foxstweaks.infuser.auto.tip",
                        fmt(sync.shelfEterna()), fmt(sync.shelfQuanta()), fmt(sync.shelfArcana()))))
                .build();
        var infuse = Button.builder(Component.translatable("foxstweaks.infuser.infuse"),
                        b -> send(new InfuserApothNetwork.Infuse(id, Screen.hasShiftDown())))
                .bounds(px + 125, py + 122, 64, 18)
                .tooltip(Tooltip.create(Component.translatable("foxstweaks.infuser.infuse.tip")))
                .build();
        var panel = new InfuserPanel(screen, px, py, close, fit, shelves, infuse);
        panelRef[0] = panel;
        event.addListener(panel);
        event.addListener(close);
        event.addListener(fit);
        event.addListener(shelves);
        event.addListener(infuse);
        drivingEnchantButton = false;
        syncEnchantButton(Minecraft.getInstance(), screen, sync);
    }

    private static void onTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        var screen = infuserScreen(mc.screen);
        if (screen == null) {
            drivingEnchantButton = false;
            InfuserHooks.clientCanInfuse = false;
            flush();
            return;
        }

        int id = screen.getMenu().containerId;
        var sync = InfuserSyncState.get(id);
        // Smart auto-open: when the player puts a new infusable item into slot 0 while the panel is closed, open it.
        var slotItem = screen.getMenu().getSlot(0).getItem();
        if (trackedSlotContainer != id) {
            trackedSlotContainer = id;
            trackedSlotStack = slotItem.copy();
        } else if (!ItemStack.isSameItemSameComponents(trackedSlotStack, slotItem)) {
            trackedSlotStack = slotItem.copy();
            if (sync != null && !sync.infusion() && InfuserApothRecipes.hasAnyRecipe(mc.level, slotItem))
                setStats(id, true, sync.storedEterna(), sync.storedQuanta(), sync.storedArcana(), true);
        }

        if (sync != null && (shownContainer != id || shownOpen == null || shownOpen != sync.infusion()))
            screen.resize(mc, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
        if (sync != null)
            syncEnchantButton(mc, screen, sync);
        flush();
    }

    /**
     * When normal enchanting has no pending edits ({@code enchantingCost == 0}) and slot 0 matches an Apothic infusion
     * recipe, drives the Infuser's own green XP-orb Enchant button so clicking it runs the infusion directly.
     */
    private static void syncEnchantButton(Minecraft mc, AbstractContainerScreen<?> screen, InfuserApothNetwork.Sync sync) {
        AbstractWidget enchantBtn = null;
        for (var child : screen.children()) {
            if (child instanceof AbstractWidget w && w.getClass().getName().endsWith("InfuserEnchantButton")) {
                enchantBtn = w;
                break;
            }
        }
        if (enchantBtn == null)
            return;

        if (((InfuserMenuAccess) screen.getMenu()).foxstweaks$enchantingCost() != 0) {
            drivingEnchantButton = false;
            InfuserHooks.clientCanInfuse = false;
            return;
        }

        var input = screen.getMenu().getSlot(0).getItem();
        var preview = InfuserApothRecipes.preview(mc.level, input, sync.effectiveEterna(), sync.effectiveQuanta(), sync.effectiveArcana());
        if (preview.output().isEmpty()) {
            InfuserHooks.clientCanInfuse = false;
            if (drivingEnchantButton) {
                enchantBtn.active = false;
                setEnchantButtonMessage(enchantBtn, 0, false);
                enchantBtn.setTooltip(null);
                drivingEnchantButton = false;
            }
            return;
        }

        var player = mc.player;
        boolean creative = player != null && player.getAbilities().instabuild;
        int lapisCost = sync.lapisCost();
        Component costLine;
        boolean ok = false;
        if (!creative && player != null && player.experienceLevel < preview.level()) {
            costLine = Component.translatable("foxstweaks.infuser.needLevel", preview.level()).withStyle(ChatFormatting.RED);
        } else if (!creative && player != null && lapisCost > 0 && InfuserPanel.lapis(player) < lapisCost) {
            costLine = Component.translatable("foxstweaks.infuser.needLapis", lapisCost).withStyle(ChatFormatting.RED);
        } else {
            costLine = InfuserPanel.costComponent(preview.level(), lapisCost).withStyle(ChatFormatting.GREEN);
            ok = true;
        }
        enchantBtn.active = ok;
        InfuserHooks.clientCanInfuse = ok;
        setEnchantButtonMessage(enchantBtn, preview.level(), ok);
        enchantBtn.setTooltip(Tooltip.create(Component.translatable("foxstweaks.infuser.mode.infuse")
                .append(": ").append(preview.output().getHoverName())
                .append("\n").append(costLine)
                .append("\n").append(Component.translatable("foxstweaks.infuser.infuse.tip").withStyle(ChatFormatting.GRAY))));
        drivingEnchantButton = true;
    }

    private static void setEnchantButtonMessage(AbstractWidget button, int cost, boolean mayApply) {
        try {
            if (refreshMessageMethod == null)
                refreshMessageMethod = button.getClass().getMethod("refreshMessage", int.class, boolean.class);
            refreshMessageMethod.invoke(button, cost, mayApply);
        } catch (ReflectiveOperationException e) {
            button.setMessage(cost > 0 ? Component.literal(Integer.toString(cost)) : Component.empty());
        }
    }

    private static void togglePanel(int id) {
        var sync = InfuserSyncState.get(id);
        if (sync != null)
            setStats(id, !sync.infusion(), sync.storedEterna(), sync.storedQuanta(), sync.storedArcana(), true);
    }

    /** Sets the panel state/stats locally at once and queues the packet (sent at most once per tick, or now). */
    static void setStats(int id, boolean open, int e, int q, int a, boolean now) {
        InfuserSyncState.echo(id, open, e, q, a);
        pending = new InfuserApothNetwork.Set(id, open, e, q, a);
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

    /**
     * Docked left-edge tab (amethyst shard icon) when the Infusion side panel is collapsed. Styled with vanilla bevels
     * to merge cleanly into the left border of {@code InfuserScreen}.
     */
    static final class TabButton extends Button {
        private static final ItemStack ICON = new ItemStack(Items.AMETHYST_SHARD);
        private final AbstractContainerScreen<?> screen;

        TabButton(AbstractContainerScreen<?> screen, int x, int y, OnPress onPress) {
            super(x, y, TAB_W, TAB_H, Component.translatable("foxstweaks.infuser.mode.infuse"), onPress, DEFAULT_NARRATION);
            this.screen = screen;
            setTooltip(Tooltip.create(Component.translatable("foxstweaks.infuser.mode.infuse")
                    .append("\n")
                    .append(Component.translatable("foxstweaks.infuser.mode.infuse.tip"))));
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int x = getX();
            int y = getY();
            int w = getWidth();
            int h = getHeight();
            boolean hasRecipe = InfuserApothRecipes.hasAnyRecipe(Minecraft.getInstance().level, screen.getMenu().getSlot(0).getItem());

            // Outer black border on top, left, bottom (open on right where it docks into InfuserScreen)
            g.fill(x + 1, y, x + w - 1, y + 1, 0xFF000000);
            g.fill(x + 1, y + h - 1, x + w - 1, y + h, 0xFF000000);
            g.fill(x, y + 1, x + 1, y + h - 1, 0xFF000000);
            // Interior fill (slightly brighter on hover)
            int fill = isHoveredOrFocused() ? 0xFFD4D4D4 : 0xFFC6C6C6;
            g.fill(x + 1, y + 1, x + w, y + h - 1, fill);
            // Top & left highlight
            g.fill(x + 1, y + 1, x + w, y + 3, 0xFFFFFFFF);
            g.fill(x + 1, y + 1, x + 3, y + h - 2, 0xFFFFFFFF);
            // Bottom shadow
            g.fill(x + 2, y + h - 3, x + w, y + h - 1, 0xFF555555);
            // Subtle amethyst accent bar on left edge when the current item can be infused
            if (hasRecipe)
                g.fill(x + 2, y + 3, x + 4, y + h - 3, 0xFFB86BFF);

            g.renderFakeItem(ICON, x + 5, y + 4);
        }

        @Override
        public void renderString(GuiGraphics graphics, Font font, int color) {
            // Icon only; the name is in the tooltip.
        }
    }
}
