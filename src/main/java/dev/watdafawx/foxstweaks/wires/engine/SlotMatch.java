package dev.watdafawx.foxstweaks.wires.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.SlotView;
import dev.watdafawx.foxstweaks.wires.SlotView.Spot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.SlotItemHandler;
import net.neoforged.neoforge.items.wrapper.InvWrapper;
import net.neoforged.neoforge.items.wrapper.PlayerArmorInvWrapper;
import net.neoforged.neoforge.items.wrapper.PlayerInvWrapper;
import net.neoforged.neoforge.items.wrapper.PlayerMainInvWrapper;
import net.neoforged.neoforge.items.wrapper.PlayerOffhandInvWrapper;

/**
 * Which slot of a block's own screen is which slot of its sides. Only what is certain counts: both lead to the same place in the same
 * inventory, or, where a mod hides that, a mark put into the screen of a copy of the block comes out of the copy's side. The block itself is
 * only looked at.
 */
final class SlotMatch {
    private static final boolean MEKANISM = ModList.get().isLoaded("mekanism"), AE2 = ModList.get().isLoaded("ae2");

    /** Where a slot of the window is in what a side shows. */
    private record Side(IItemHandler handler, int index) {
    }

    private final ServerLevel level;
    private final BlockPos pos;
    private final BlockEntity be;
    private final Optional<Direction> side;
    private final List<SlotView.Tile> tiles;
    private final AbstractContainerMenu menu;
    private final ServerPlayer player;

    private SlotMatch(ServerLevel level, BlockPos pos, BlockEntity be, Optional<Direction> side, List<SlotView.Tile> tiles, AbstractContainerMenu menu, ServerPlayer player) {
        this.level = level;
        this.pos = pos;
        this.be = be;
        this.side = side;
        this.tiles = tiles;
        this.menu = menu;
        this.player = player;
    }

    /** Every slot of the screen that is not the player's own. */
    static List<Spot> spots(ServerLevel level, BlockPos pos, BlockEntity be, Optional<Direction> side, List<SlotView.Tile> tiles, AbstractContainerMenu menu, ServerPlayer player) {
        return new SlotMatch(level, pos, be, side, tiles, menu, player).spots();
    }

    private List<Spot> spots() {
        var sides = sides(be);
        List<Spot> spots = new ArrayList<>();
        var unsure = false;

        for (var i = 0; i < menu.slots.size(); i++) {
            var slot = menu.slots.get(i);

            if (players(slot))
                continue;

            var at = exact(slot, sides);
            unsure |= at == Spot.UNSURE;
            spots.add(new Spot(i, at, role(slot)));
        }

        return unsure ? marked(spots) : spots;
    }

    /** Of whoever has it open, also through the wrappers that some screens use for that. */
    static boolean players(Slot slot) {
        return slot.container instanceof Inventory || slot instanceof SlotItemHandler item && (item.getItemHandler() instanceof PlayerInvWrapper || item.getItemHandler() instanceof PlayerMainInvWrapper
                || item.getItemHandler() instanceof PlayerArmorInvWrapper || item.getItemHandler() instanceof PlayerOffhandInvWrapper
                || item.getItemHandler() instanceof InvWrapper box && box.getInv() instanceof Inventory);
    }

    private List<@Nullable Side> sides(BlockEntity of) {
        List<@Nullable Side> sides = new ArrayList<>();

        for (var tile : tiles) {
            var index = BlockSlots.find(tile.rule(Optional.empty(), ""), side, of, face -> view(of, face), -1);
            sides.add(index < 0 ? null : new Side(view(of, side.orElse(tile.face())), index));
        }

        return sides;
    }

    private @Nullable IItemHandler view(BlockEntity of, Direction face) {
        return level.getCapability(Capabilities.ItemHandler.BLOCK, pos, of.getBlockState(), of, face);
    }

    // ---- the same place

    private int exact(Slot slot, List<@Nullable Side> sides) {
        if (MEKANISM && MekanismSlots.is(be))
            return MekanismSlots.owns(slot) ? numbered(MekanismSlots.number(be, slot)) : Spot.UNSURE;

        if (be instanceof WorldlyContainer && slot.container == be && sides.stream().anyMatch(s -> s != null) && tiles.stream().allMatch(t -> t.size() == 0))
            return numbered(slot.getContainerSlot());

        var known = false;

        for (var i = 0; i < sides.size(); i++) {
            var to = sides.get(i);

            if (to == null)
                continue;

            if (slot instanceof SlotItemHandler item && item.getItemHandler() == to.handler) {
                known = true;

                if (item.getSlotIndex() == to.index)
                    return i;
            } else if (to.handler instanceof InvWrapper box && same(box.getInv(), slot.container)) {
                known = true;

                if (slot.getContainerSlot() == to.index)
                    return i;
            } else if (AE2 && Ae2Slots.of(slot) instanceof Ae2Slots.Place place && Ae2Slots.of(to.handler, to.index) instanceof Ae2Slots.Place there) {
                known = true;

                if (place.same(there))
                    return i;
            }
        }

        // Cards are never reached from a side.
        return known || role(slot).equals("upgrade") ? Spot.HIDDEN : Spot.UNSURE;
    }

    private int numbered(int number) {
        for (var i = 0; i < tiles.size(); i++)
            if (tiles.get(i).size() == 0 && tiles.get(i).slot() == number)
                return i;

        return Spot.HIDDEN;
    }

    /** A double chest is put together anew for everyone who asks, always the same way round. */
    private boolean same(Container a, Container b) {
        return a == b || a instanceof CompoundContainer one && b instanceof CompoundContainer two && be instanceof Container half && one.contains(half) && two.contains(half)
                && a.getContainerSize() == b.getContainerSize();
    }

    // ---- a copy of the block

    /** The unsure ones looked up in a marked copy. */
    private List<Spot> marked(List<Spot> spots) {
        var twin = SlotTwin.of(level, pos, be, player);
        var screen = twin == null ? null : twin.screen();

        if (screen == null || screen.slots.size() != menu.slots.size())
            return spots;

        return spots.stream().map(spot -> spot.tile() == Spot.UNSURE ? new Spot(spot.slot(), marked(twin, screen.slots.get(spot.slot()), menu.slots.get(spot.slot()), spot.slot()), spot.role()) : spot)
                .toList();
    }

    private int marked(SlotTwin twin, Slot slot, Slot real, int number) {
        if (slot.getClass() != real.getClass() || slot.x != real.x || slot.y != real.y || SlotTwin.number(slot.getItem()) != number)
            return Spot.UNSURE;

        for (var i = 0; i < tiles.size(); i++)
            if (tiles.get(i).size() > 0 && twin.at(side.orElse(tiles.get(i).face()), tiles.get(i).slot()) == number)
                return i;

        return Spot.HIDDEN;
    }

    // ---- what it is for

    /** As far as the screen says it. */
    private String role(Slot slot) {
        if (AE2 && Ae2Slots.role(menu, slot) instanceof String role && !role.isEmpty())
            return role;

        var name = slot.getClass().getSimpleName().toLowerCase(Locale.ROOT);
        return name.contains("fuel") ? "fuel" : name.contains("output") || name.contains("result") ? "out" : name.contains("input") ? "in" : name.contains("upgrade") || name.contains("augment")
                ? "upgrade" : "";
    }
}
