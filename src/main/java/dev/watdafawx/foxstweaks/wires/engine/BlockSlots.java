package dev.watdafawx.foxstweaks.wires.engine;

import java.util.List;
import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.SlotRules;
import net.minecraft.core.Direction;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.wrapper.InvWrapper;
import net.neoforged.neoforge.items.wrapper.SidedInvWrapper;

/**
 * Tells the slots of a block apart. What a side shows is only numbered from 0, and a furnace's top, side and bottom each start again: only
 * vanilla's sided containers and Mekanism can say which slot of the block that is. Everywhere else a slot is a side and a number on it.
 */
final class BlockSlots {
    private static final boolean MEKANISM = ModList.get().isLoaded("mekanism");

    /** The block's own number of a slot its side shows, or -1 when it cannot say. */
    static int number(@Nullable BlockEntity be, IItemHandler handler, Direction face, int index) {
        if (be instanceof WorldlyContainer box && handler instanceof SidedInvWrapper) {
            var shown = box.getSlotsForFace(face);
            return index < shown.length ? shown[index] : -1;
        }

        return MEKANISM && MekanismSlots.is(be) ? MekanismSlots.number(be, face, index) : -1;
    }

    /** What a slot is for, as far as that is known: "in", "fuel", "out", "power" and such. Empty: no idea. */
    static String role(@Nullable BlockEntity be, int number) {
        if (number < 0)
            return "";

        if (be instanceof AbstractFurnaceBlockEntity)
            return number == 0 ? "in" : number == 1 ? "fuel" : "out";

        if (be instanceof BrewingStandBlockEntity)
            return number < 3 ? "bottle" : number == 3 ? "in" : "fuel";

        return MEKANISM && MekanismSlots.is(be) ? MekanismSlots.role(be, number) : "";
    }

    /** Whether two sides surely show the same slots in the same order, also while they are empty. */
    static boolean same(IItemHandler a, IItemHandler b) {
        return a.equals(b) || a instanceof InvWrapper && b instanceof InvWrapper && a.getSlots() == b.getSlots();
    }

    /** The same for showing them: also when nothing tells them apart right now. */
    static boolean alike(IItemHandler a, IItemHandler b) {
        if (same(a, b))
            return true;

        if (a.getClass() != b.getClass() || a.getSlots() != b.getSlots())
            return false;

        for (var i = 0; i < a.getSlots(); i++) {
            var in = a.getStackInSlot(i);

            if (in != b.getStackInSlot(i) && !(in.isEmpty() && b.getStackInSlot(i).isEmpty()) || a.getSlotLimit(i) != b.getSlotLimit(i))
                return false;
        }

        return true;
    }

    /** What a side of the block shows now. */
    interface View {
        @Nullable IItemHandler at(Direction face);
    }

    /**
     * Where a rule's slot is in what the side it is used through shows, or -1 when it is not there any more. In doubt it is not: nothing may
     * get into another slot than the chosen one.
     *
     * @param side the wire's own side
     * @param last where it was the last time
     */
    static int find(SlotRules.Rule rule, Optional<Direction> side, @Nullable BlockEntity be, View view, int last) {
        var face = side.orElse(rule.face());
        var handler = view.at(face);

        if (handler == null)
            return -1;

        if (rule.size() == 0) {
            var slots = handler.getSlots();

            if (last >= 0 && last < slots && number(be, handler, face, last) == rule.slot())
                return last;

            return numbered(rule, be, handler, face);
        }

        if (handler.getSlots() != rule.size() || rule.slot() >= rule.size())
            return -1;

        if (face != rule.face() && !shows(rule, face) && (!(view.at(rule.face()) instanceof IItemHandler chosen) || !same(chosen, handler)))
            return -1;

        return rule.slot();
    }

    private static int numbered(SlotRules.Rule rule, @Nullable BlockEntity be, IItemHandler handler, Direction face) {
        for (var i = 0; i < handler.getSlots(); i++)
            if (number(be, handler, face, i) == rule.slot())
                return i;

        return -1;
    }

    private static boolean shows(SlotRules.Rule rule, Direction face) {
        return (rule.sides() & 1 << face.get3DDataValue()) != 0;
    }

    /** The same slot seen from another side, or -1. Only where that was sure when it was chosen. */
    static int beside(SlotRules.Rule rule, Direction face, @Nullable BlockEntity be, IItemHandler handler) {
        return !shows(rule, face) ? -1 : rule.size() == 0 ? numbered(rule, be, handler, face) : handler.getSlots() == rule.size() ? rule.slot() : -1;
    }

    /** The sides in the order they are tried for a slot that several show: a furnace gives its result and empty buckets below. */
    static List<Direction> order(boolean source) {
        return source ? List.of(Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.UP)
                : List.of(Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.DOWN);
    }

    private BlockSlots() {
    }
}
