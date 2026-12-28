package dev.watdafawx.foxstweaks.client.quantum;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

import appeng.menu.AEBaseMenu;
import appeng.menu.SlotSemantics;
import appeng.menu.slot.AppEngSlot;
import com.mojang.datafixers.util.Either;
import dev.watdafawx.foxstweaks.quantum.CrafterStatus;
import dev.watdafawx.foxstweaks.quantum.QuantumCrafters;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.inventory.Slot;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ContainerScreenEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterClientTooltipComponentFactoriesEvent;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * What each pattern of a Quantum Crafter with a Crafting Card is doing: its slot in the {@link QuantumRack}, and a {@link QuantumTooltip} in
 * place of the pattern's own, which Shift still shows.
 */
public final class QuantumCrafterClient {
    /** Above a slot's item and its count, below a dragged item and tooltips. */
    private static final int Z = 300;
    /** How far below its slot AdvancedAE has a pattern's switch, and how much lower it goes under the rail. */
    private static final int SWITCH = 18, LOWER = 2;

    /** Ticks, for everything that moves; by the wall clock, so that it runs on in a paused game. A check sets both. */
    public static LongSupplier clock = () -> Util.getMillis() / 50;
    public static BooleanSupplier shift = Screen::hasShiftDown;

    private static QuantumCrafters.Statuses statuses = new QuantumCrafters.Statuses(-1, List.of());

    private QuantumCrafterClient() {
    }

    public static void install(IEventBus modBus) {
        QuantumCrafters.client = payload -> statuses = payload;
        modBus.addListener((RegisterClientTooltipComponentFactoriesEvent event) -> event.register(QuantumTooltip.Content.class, QuantumTooltip::new));
        modBus.addListener((RegisterClientReloadListenersEvent event) -> event.registerReloadListener((ResourceManagerReloadListener) manager -> RackTextures.reload()));
        // With the background, so that AE2's buttons plug into the rail and the items lie on it.
        NeoForge.EVENT_BUS.addListener((ContainerScreenEvent.Render.Background event) -> {
            var bays = bays(event.getContainerScreen());
            switches(event.getContainerScreen(), !bays.isEmpty());

            if (!bays.isEmpty())
                QuantumRack.below(event.getGuiGraphics(), bays, clock.getAsLong());
        });
        NeoForge.EVENT_BUS.addListener((ContainerScreenEvent.Render.Foreground event) -> {
            var pose = event.getGuiGraphics().pose();
            pose.pushPose();
            pose.translate(0, 0, Z);
            QuantumRack.above(event.getGuiGraphics(), bays(event.getContainerScreen()));
            pose.popPose();
        });
        // Last, so that nobody's lines are left under ours.
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, QuantumCrafterClient::tooltip);
        NeoForge.EVENT_BUS.addListener(QuantumCrafterClient::border);
    }

    private static List<Slot> patterns(AbstractContainerScreen<?> screen) {
        return screen.getMenu() instanceof AEBaseMenu menu && menu.containerId == statuses.containerId() && !statuses.slots().isEmpty()
                ? menu.getSlots(SlotSemantics.MACHINE_INPUT) : List.of();
    }

    private static CrafterStatus status(int slot) {
        return slot < statuses.slots().size() ? statuses.slots().get(slot) : CrafterStatus.NONE;
    }

    private static List<QuantumRack.Bay> bays(AbstractContainerScreen<?> screen) {
        var slots = patterns(screen);
        var all = new ArrayList<QuantumRack.Bay>();

        for (var i = 0; i < slots.size(); i++) {
            // A pattern just taken out: the server says so a moment later.
            var status = slots.get(i).hasItem() ? status(i) : CrafterStatus.NONE;
            all.add(new QuantumRack.Bay(slots.get(i), screen.getGuiLeft() + slots.get(i).x, screen.getGuiTop() + slots.get(i).y, status, RackLook.of(status.state())));
        }

        return all;
    }

    /**
     * AdvancedAE's switch of each pattern sits right under its slot, where the rail and its lamps are: it moves below them, and back when the
     * card is taken out. Before the buttons are drawn, every frame, as AE2 puts them back whenever the window changes.
     */
    private static void switches(AbstractContainerScreen<?> screen, boolean lower) {
        if (!screen.getClass().getSimpleName().equals("QuantumCrafterScreen") || !(screen.getMenu() instanceof AEBaseMenu menu))
            return;

        for (var slot : menu.getSlots(SlotSemantics.MACHINE_INPUT)) {
            int x = screen.getGuiLeft() + slot.x + 1, y = screen.getGuiTop() + slot.y + SWITCH;

            for (var child : screen.children())
                if (child instanceof AbstractWidget widget && widget.getX() == x && (widget.getY() == y || widget.getY() == y + LOWER))
                    widget.setY(lower ? y + LOWER : y);
        }
    }

    private static void tooltip(RenderTooltipEvent.GatherComponents event) {
        if (!(Minecraft.getInstance().screen instanceof AbstractContainerScreen<?> screen) || shift.getAsBoolean())
            return;

        var hovered = screen.getSlotUnderMouse();
        var slot = hovered == null ? -1 : patterns(screen).indexOf(hovered);

        if (slot < 0 || RackLook.of(status(slot).state()) == RackLook.EMPTY || event.getItemStack() != hovered.getItem())
            return;

        // The slot shows the pattern's result, not the pattern.
        var shown = hovered instanceof AppEngSlot ae ? ae.getDisplayStack() : hovered.getItem();
        var name = shown.getHoverName().copy().withColor(0xFFFFFF);
        event.getTooltipElements().clear();
        event.getTooltipElements().add(Either.left(name));
        event.getTooltipElements().add(Either.right(new QuantumTooltip.Content(name, status(slot))));
    }

    private static void border(RenderTooltipEvent.Color event) {
        for (var component : event.getComponents())
            if (component instanceof QuantumTooltip tooltip) {
                event.setBackground(QuantumTooltip.BACKGROUND);
                event.setBorderStart(tooltip.look.mid);
                event.setBorderEnd(tooltip.look.lo);
            }
    }
}
