package dev.watdafawx.foxstweaks.client.quantum;

import java.util.ArrayList;
import java.util.List;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AmountFormat;
import appeng.menu.AEBaseMenu;
import appeng.menu.SlotSemantics;
import appeng.menu.slot.AppEngSlot;
import com.mojang.datafixers.util.Either;
import dev.watdafawx.foxstweaks.quantum.CrafterStatus;
import dev.watdafawx.foxstweaks.quantum.CrafterStatus.State;
import dev.watdafawx.foxstweaks.quantum.QuantumCrafters;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.world.inventory.Slot;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ContainerScreenEvent;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

/**
 * What each pattern of a Quantum Crafter with a Crafting Card is doing: a coloured frame with a corner mark on its slot, and a tooltip in
 * place of the pattern's own, which Shift still shows. Layout and colours as approved (docs/agents/quantum-crafter.md).
 */
public final class QuantumCrafterClient {
    /** The frame and mark, then the tooltip's second line. */
    private record Look(int frame, String mark, int text) {
    }

    private static final Look GREEN = new Look(0xFF2F9E3F, ">", 0x7FE08A);
    private static final Look TEAL = new Look(0xFF1688A3, "~", 0x6FD8EE);
    private static final Look RED = new Look(0xFFC2371C, "!", 0xFF8A75);
    private static final Look AMBER = new Look(0xFFC98A12, "?", 0xFFCF5E);
    private static final Look GREY = new Look(0xFF6B6D78, "=", 0xB4B5C0);
    private static final int WHITE = 0xFFFFFFFF, MUTED = 0xB4B5C0, OFF = 0x998B8CA6;
    /** Above a slot's item and its count, below a dragged item and tooltips. */
    private static final int Z = 300;
    private static final int LINES = 5;

    private static QuantumCrafters.Statuses statuses = new QuantumCrafters.Statuses(-1, List.of());

    private QuantumCrafterClient() {
    }

    public static void install() {
        QuantumCrafters.client = payload -> statuses = payload;
        NeoForge.EVENT_BUS.addListener(QuantumCrafterClient::marks);
        // Last, so that nobody's lines are left under ours.
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, QuantumCrafterClient::tooltip);
    }

    private static List<Slot> patterns(AbstractContainerScreen<?> screen) {
        return screen.getMenu() instanceof AEBaseMenu menu && menu.containerId == statuses.containerId() && !statuses.slots().isEmpty()
                ? menu.getSlots(SlotSemantics.MACHINE_INPUT) : List.of();
    }

    private static CrafterStatus status(int slot) {
        return slot < statuses.slots().size() ? statuses.slots().get(slot) : CrafterStatus.NONE;
    }

    @Nullable
    private static Look look(State state) {
        return switch (state) {
            case NONE, OFF -> null;
            case CRAFTING -> GREEN;
            case WAITING -> TEAL;
            case NO_RECIPE, MISSING, LOOP, MINIMUM, LOCKED -> RED;
            case NO_CPU, STOPPED -> AMBER;
            case LIMIT, REDSTONE, FULL, OFFLINE -> GREY;
        };
    }

    private static void marks(ContainerScreenEvent.Render.Foreground event) {
        var slots = patterns(event.getContainerScreen());

        if (slots.isEmpty())
            return;

        var graphics = event.getGuiGraphics();
        var font = Minecraft.getInstance().font;
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, Z);

        for (var i = 0; i < slots.size(); i++) {
            var state = status(i).state();
            int x = slots.get(i).x, y = slots.get(i).y;

            if (!slots.get(i).hasItem())
                continue;
            if (state == State.OFF)
                graphics.fill(x, y, x + 16, y + 16, OFF);

            var look = look(state);

            if (look == null)
                continue;

            graphics.renderOutline(x - 1, y - 1, 18, 18, look.frame());
            graphics.fill(x + 9, y - 1, x + 17, y + 8, look.frame());
            graphics.drawString(font, look.mark(), x + 13 - (font.width(look.mark()) - 1) / 2, y, WHITE, false);
        }

        graphics.pose().popPose();
    }

    private static void tooltip(RenderTooltipEvent.GatherComponents event) {
        if (!(Minecraft.getInstance().screen instanceof AbstractContainerScreen<?> screen) || Screen.hasShiftDown())
            return;

        var hovered = screen.getSlotUnderMouse();
        var slot = hovered == null ? -1 : patterns(screen).indexOf(hovered);

        if (slot < 0 || status(slot).state() == State.NONE || event.getItemStack() != hovered.getItem())
            return;

        event.getTooltipElements().clear();
        // The slot shows the pattern's result, not the pattern.
        var shown = hovered instanceof AppEngSlot ae ? ae.getDisplayStack() : hovered.getItem();
        event.getTooltipElements().add(Either.<FormattedText, net.minecraft.world.inventory.tooltip.TooltipComponent>left(
                shown.getHoverName().copy().withColor(0xFFFFFF)));

        for (var line : lines(status(slot)))
            event.getTooltipElements().add(Either.left(line));
    }

    /** The tooltip below the name. */
    public static List<Component> lines(CrafterStatus status) {
        var look = look(status.state());
        var all = new ArrayList<Component>();
        var items = status.items();

        switch (status.state()) {
            case NONE -> {
            }
            case CRAFTING -> all.add(text("crafting"));
            case WAITING -> {
                all.add(text("waiting"));
                items.stream().limit(LINES).forEach(item -> all.add(amount(item.what(), item.a())));

                if (items.size() > LINES)
                    all.add(text("more", items.size() - LINES));

                all.add(text("carries_on"));
            }
            case NO_RECIPE -> items.stream().limit(LINES).forEach(item -> {
                all.add(text("no_recipe", item.what().getDisplayName()));
                all.add(item.a() <= 0 ? text("none") : text("some", number(item.what(), item.a()), number(item.what(), item.b())));
            });
            case MISSING -> {
                all.add(text("no_recipe", items.getFirst().what().getDisplayName()));
                all.add(text("needed_for", number(items.getLast().what(), items.getLast().a()), items.getLast().what().getDisplayName()));
            }
            case LOOP -> pair(all, "loop", "loop_own", items);
            case MINIMUM -> pair(all, "minimum", "minimum_kept", items);
            case NO_CPU, STOPPED -> {
                all.add(text(status.state() == State.NO_CPU ? "no_cpu" : "stopped"));
                all.add(text("again", status.a()));
            }
            case LIMIT -> {
                all.add(text("limit"));
                all.add(text("limit_of", status.a(), status.b()));
            }
            case OFF -> all.add(text("off"));
            case REDSTONE -> all.add(text("redstone"));
            case FULL -> all.add(text("full"));
            case LOCKED -> all.add(text("locked"));
            case OFFLINE -> all.add(text("offline"));
        }

        for (var i = 0; i < all.size(); i++)
            all.set(i, all.get(i).copy().withColor(i == 0 && look != null ? look.text() : MUTED));

        return all;
    }

    private static void pair(List<Component> all, String first, String second, List<CrafterStatus.Item> items) {
        all.add(text(first, items.getFirst().what().getDisplayName()));
        all.add(text(second, items.getLast().what().getDisplayName()));
    }

    private static Component amount(AEKey what, long amount) {
        return text("amount", number(what, amount), what.getDisplayName());
    }

    private static String number(AEKey what, long amount) {
        return what instanceof AEItemKey ? Long.toString(amount) : what.formatAmount(amount, AmountFormat.FULL);
    }

    private static Component text(String key, Object... with) {
        return Component.translatable("foxstweaks.quantum." + key, with);
    }
}
