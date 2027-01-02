package dev.watdafawx.foxstweaks.wires.engine;

import java.util.EnumMap;
import java.util.Map;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;

/**
 * A copy of a block that is in no world, with a mark of its own in every slot: where the same mark is seen, it is the same slot. For mods that
 * hide which slot of the block a side or the screen shows. Nothing is ever put into the block itself. Whatever goes wrong with the copy only
 * leaves things unknown.
 */
final class SlotTwin {
    static final int NONE = -1;
    /** For slots that are not in the screen. */
    private static final int BEHIND = 100_000;

    private final Map<Direction, int[]> marks = new EnumMap<>(Direction.class);
    /** The copy's screen, if it has one of its own. */
    private @Nullable AbstractContainerMenu screen;

    /** @param screenOf whoever looks: a screen has to be made for someone */
    static @Nullable SlotTwin of(ServerLevel level, BlockPos pos, BlockEntity be, @Nullable ServerPlayer screenOf) {
        try {
            var copy = be.getType().create(pos, be.getBlockState());

            if (copy == null)
                return null;

            copy.loadWithComponents(be.saveWithFullMetadata(level.registryAccess()), level.registryAccess());
            return new SlotTwin(level, pos, copy, screenOf);
        } catch (Exception | LinkageError e) {
            com.mojang.logging.LogUtils.getLogger().debug("No copy of {} to find its slots with", be, e);
            return null;
        }
    }

    private SlotTwin(ServerLevel level, BlockPos pos, BlockEntity copy, @Nullable ServerPlayer player) {
        if (player != null && copy instanceof MenuProvider provider)
            try {
                // With an inventory of its own, so that no mark can get to the player.
                screen = provider.createMenu(1, new Inventory(player), player);
            } catch (Exception | LinkageError e) {
                com.mojang.logging.LogUtils.getLogger().debug("No screen of a copy of {}", copy, e);
            }

        if (screen != null)
            for (var i = 0; i < screen.slots.size(); i++) {
                var slot = screen.slots.get(i);

                if (SlotMatch.players(slot))
                    continue;

                try {
                    slot.set(mark(i));
                } catch (RuntimeException e) {
                    // It may have got there even so, and is looked for below.
                }
            }

        Map<Direction, IItemHandler> views = new EnumMap<>(Direction.class);
        var behind = BEHIND;

        for (var face : Direction.values()) {
            var view = view(level, pos, copy, face);

            if (view == null)
                continue;

            views.put(face, view);

            if (view instanceof IItemHandlerModifiable open)
                for (var i = 0; i < view.getSlots(); i++)
                    if (number(view.getStackInSlot(i)) == NONE)
                        try {
                            open.setStackInSlot(i, mark(behind++));
                        } catch (RuntimeException e) {
                            // As above.
                        }
        }

        views.forEach((face, view) -> {
            var seen = new int[view.getSlots()];

            for (var i = 0; i < seen.length; i++)
                seen[i] = number(view.getStackInSlot(i));

            marks.put(face, seen);
        });
    }

    /** Some have to look at the block in the world to tell which side this is. They get to see it for that, never while the marks are put in. */
    private static @Nullable IItemHandler view(ServerLevel level, BlockPos pos, BlockEntity copy, Direction face) {
        try {
            return level.getCapability(Capabilities.ItemHandler.BLOCK, pos, copy.getBlockState(), copy, face);
        } catch (RuntimeException e) {
            copy.setLevel(level);

            try {
                return level.getCapability(Capabilities.ItemHandler.BLOCK, pos, copy.getBlockState(), copy, face);
            } finally {
                leave(copy);
            }
        }
    }

    private static void leave(BlockEntity copy) {
        try {
            copy.setLevel(null);
        } catch (RuntimeException e) {
            // Some look at the world they are given, but only once they have taken it.
        }

        if (copy.hasLevel())
            throw new IllegalStateException("The copy will not leave the world");
    }

    private static ItemStack mark(int number) {
        var mark = new ItemStack(Items.STICK);
        var tag = new CompoundTag();
        tag.putInt("foxstweaks_slot", number);
        mark.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return mark;
    }

    static int number(ItemStack stack) {
        var data = stack.is(Items.STICK) ? stack.get(DataComponents.CUSTOM_DATA) : null;
        return data != null && data.contains("foxstweaks_slot") ? data.copyTag().getInt("foxstweaks_slot") : NONE;
    }

    /** What is in a slot of a side: two with the same one are the same slot. */
    int at(Direction face, int index) {
        var seen = marks.get(face);
        return seen == null || index >= seen.length ? NONE : seen[index];
    }

    @Nullable AbstractContainerMenu screen() {
        return screen;
    }

    /** Whether two sides show the same slots, each at the same place: null when it cannot be told. */
    @Nullable Boolean same(Direction a, Direction b) {
        int[] one = marks.get(a), two = marks.get(b);

        if (one == null || two == null || one.length != two.length)
            return null;

        var sure = true;

        for (var i = 0; i < one.length; i++)
            if (one[i] != two[i])
                return false;
            else
                sure &= one[i] != NONE;

        return sure ? true : null;
    }
}
