package dev.watdafawx.foxstweaks.client.wires;

import java.util.Optional;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import dev.watdafawx.foxstweaks.wires.SlotRules.Rule;
import dev.watdafawx.foxstweaks.wires.SlotView;
import dev.watdafawx.foxstweaks.wires.SlotView.Spot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Choosing a slot in the block's own screen. The server has closed that screen again by the time it is seen here ({@code SlotProbe#pick}), so
 * nothing in it can do anything; here it also gets no click and no key, only the one that says which slot. Then, or with Escape, back to the
 * wire's window.
 */
public final class WirePick {
    /** How long to wait for the screen, in ticks. */
    private static final int PATIENCE = 100;
    private static final int GREEN = 0xFF5FB84F, VEIL = 0xB0101014;

    /** What to come back to. */
    private record Back(WiresScreen chart, int wire, int end, @Nullable UUID block, @Nullable Rule focus) {
    }

    private static @Nullable Back back;
    private static @Nullable AbstractContainerScreen<?> screen;
    private static SlotView.@Nullable Picking answer;
    private static int waited;

    static void init() {
        var bus = NeoForge.EVENT_BUS;
        bus.addListener(EventPriority.LOWEST, WirePick::opening);
        // Before every other mod, or its lists beside the screen would take the click.
        bus.addListener(EventPriority.HIGHEST, WirePick::pressed);
        bus.addListener(EventPriority.HIGHEST, (ScreenEvent.MouseButtonReleased.Pre event) -> stop(event));
        bus.addListener(EventPriority.HIGHEST, (ScreenEvent.MouseDragged.Pre event) -> stop(event));
        bus.addListener(EventPriority.HIGHEST, (ScreenEvent.MouseScrolled.Pre event) -> stop(event));
        bus.addListener(EventPriority.HIGHEST, (ScreenEvent.CharacterTyped.Pre event) -> stop(event));
        bus.addListener(EventPriority.HIGHEST, (ScreenEvent.KeyReleased.Pre event) -> stop(event));
        bus.addListener(EventPriority.HIGHEST, WirePick::key);
        // It would lie over the slots to choose from; what the slot is stands at the top.
        bus.addListener(EventPriority.HIGHEST, (RenderTooltipEvent.Pre event) -> {
            if (screen != null && here(Minecraft.getInstance().screen))
                event.setCanceled(true);
        });
        bus.addListener(EventPriority.LOWEST, WirePick::render);
        bus.addListener((ClientTickEvent.Post event) -> tick());
        bus.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> forget());
    }

    static boolean available() {
        var connection = Minecraft.getInstance().getConnection();
        return connection != null && connection.hasChannel(SlotView.Pick.TYPE);
    }

    static void start(WiresScreen chart, SlotView.Ask of, int end, @Nullable UUID block, @Nullable Rule focus) {
        if (!available() || back != null)
            return;

        back = new Back(chart, of.wire(), end, block, focus);
        waited = 0;
        PacketDistributor.sendToServer(new SlotView.Pick(of));
    }

    static void receive(SlotView.Picking picking) {
        if (back == null || picking.of().wire() != back.wire)
            return;

        // Refused: the chart says why.
        if (picking.menu() < 0) {
            forget();
            return;
        }

        answer = picking;
    }

    private static void forget() {
        back = null;
        screen = null;
        answer = null;
    }

    private static void tick() {
        if (back == null)
            return;

        // It never came, or something else closed it or took its place.
        if (screen == null ? ++waited > PATIENCE : Minecraft.getInstance().screen != screen)
            forget();
    }

    private static boolean here(Screen shown) {
        return screen != null && screen == shown;
    }

    private static void stop(ScreenEvent event) {
        if (here(event.getScreen()))
            ((ICancellableEvent) event).setCanceled(true);
    }

    private static void opening(ScreenEvent.Opening event) {
        if (back != null && screen == null && event.getNewScreen() instanceof AbstractContainerScreen<?> machine)
            screen = machine;
    }

    // ---- input

    private static @Nullable Slot slotAt(double mx, double my) {
        if (screen == null)
            return null;

        double x = mx - screen.getGuiLeft(), y = my - screen.getGuiTop();

        for (var slot : screen.getMenu().slots)
            if (slot.isActive() && x >= slot.x - 1 && x < slot.x + 17 && y >= slot.y - 1 && y < slot.y + 17)
                return slot;

        return null;
    }

    private static @Nullable Spot spot(@Nullable Slot slot) {
        if (slot == null || answer == null || screen == null || answer.menu() != screen.getMenu().containerId)
            return null;

        for (var spot : answer.spots())
            if (spot.slot() == slot.index)
                return spot;

        return null;
    }

    private static SlotView.@Nullable Tile tile(@Nullable Spot spot) {
        var tiles = answer == null || spot == null ? null : answer.machine().getFirst().tiles();
        return tiles == null || spot.tile() < 0 || spot.tile() >= tiles.size() ? null : named(tiles.get(spot.tile()), spot);
    }

    private static void pressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (!here(event.getScreen()))
            return;

        event.setCanceled(true);
        var spot = spot(slotAt(event.getMouseX(), event.getMouseY()));
        var tile = tile(spot);

        if (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT && tile != null && tile.usable())
            leave(tile.rule(Optional.empty(), answer.machine().getFirst().block()));
    }

    /** The screen may know better what a slot is for. */
    private static SlotView.Tile named(SlotView.Tile tile, Spot spot) {
        return tile.role().isEmpty() && !spot.role().isEmpty() ? tile.as(spot.role(), answer.of().source()) : tile;
    }

    private static void key(ScreenEvent.KeyPressed.Pre event) {
        if (!here(event.getScreen()))
            return;

        event.setCanceled(true);

        if (event.getKeyCode() == GLFW.GLFW_KEY_ESCAPE)
            leave(null);
    }

    /** Back to the wire, with that slot or as it was. */
    private static void leave(@Nullable Rule chosen) {
        var mc = Minecraft.getInstance();
        var to = back;
        var learned = answer;
        forget();

        if (learned != null)
            for (var spot : learned.spots())
                if (spot.tile() >= 0 && spot.tile() < learned.machine().getFirst().tiles().size())
                    WireSlotPanel.learn(learned.machine().getFirst().block(), learned.machine().getFirst().tiles().get(spot.tile()), spot.role());

        // The server has closed it long ago.
        mc.player.containerMenu = mc.player.inventoryMenu;
        mc.setScreen(to.chart);
        to.chart.returned(to.wire, to.end, to.block, chosen != null ? chosen : to.focus);
    }

    // ---- drawing

    private static void render(ScreenEvent.Render.Post event) {
        if (!here(event.getScreen()))
            return;

        var g = event.getGuiGraphics();
        var font = Minecraft.getInstance().font;
        int left = screen.getGuiLeft(), top = screen.getGuiTop();
        var over = slotAt(event.getMouseX(), event.getMouseY());
        g.pose().pushPose();
        // Over the items and their numbers, and over the tooltip of what lies in the slot.
        g.pose().translate(0, 0, 450);

        for (var slot : screen.getMenu().slots) {
            if (!slot.isActive())
                continue;

            int x = left + slot.x, y = top + slot.y;
            var tile = tile(spot(slot));

            if (tile == null || !tile.usable()) {
                g.fill(x, y, x + 16, y + 16, VEIL);
                continue;
            }

            g.fill(x, y, x + 16, y + 16, slot == over ? 0x905FB84F : 0x305FB84F);
            g.renderOutline(x - 1, y - 1, 18, 18, GREEN);
            g.renderOutline(x - 2, y - 2, 20, 20, slot == over ? 0xFFFFFFFF : 0x805FB84F);
        }

        var first = WireLook.text("slots.picking");
        var second = says(over);
        var w = Math.max(font.width(first), font.width(second)) + 16;
        var x = (screen.width - w) / 2;
        g.fill(x, 2, x + w, 29, 0xF0101014);
        g.renderOutline(x, 2, w, 27, GREEN);
        line(g, first, 6, 0xFFFFFFFF);
        line(g, second, 17, tile(spot(over)) instanceof SlotView.Tile tile && tile.usable() ? 0xFF8BE37A : 0xFFB8B8C0);
        g.pose().popPose();
    }

    private static void line(GuiGraphics g, Component text, int y, int color) {
        var font = Minecraft.getInstance().font;
        g.drawString(font, text, (screen.width - font.width(text)) / 2, y, color, false);
    }

    /** About the slot under the mouse. */
    private static Component says(@Nullable Slot slot) {
        if (answer == null)
            return WireLook.text("slots.state.looking");

        if (slot == null)
            return WireLook.text("slots.picking.hint");

        var spot = spot(slot);

        if (spot == null)
            return WireLook.text("slots.picking.yours");

        var tile = tile(spot);

        if (tile == null)
            return WireLook.text(spot.tile() == Spot.HIDDEN ? "slots.picking.hidden" : "slots.picking.unsure");

        return tile.usable() ? WireSlotPanel.about(tile, answer.machine().getFirst().block()) : WireLook.text("slots.output");
    }

    // ---- hooks for the checks

    public static @Nullable AbstractContainerScreen<?> devScreen() {
        return answer == null ? null : screen;
    }

    /** What a slot of the screen is taken for: a number of the block's slots, or why there is none. */
    public static @Nullable Integer devSpot(int slot) {
        var spot = spot(screen == null ? null : screen.getMenu().slots.get(slot));
        return spot == null ? null : spot.tile() >= 0 ? tile(spot).slot() : spot.tile();
    }

    private WirePick() {
    }
}
