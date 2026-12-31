package dev.watdafawx.foxstweaks.ritual;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** One pattern on one machine, from the push until everything is back in the provider. */
final class RitualJob {
    final ServerLevel level;
    final BlockPos pos;
    /** Where the provider is, seen from the machine. */
    final Direction provider;
    final @Nullable ResourceLocation recipe;
    /** The pattern's first output. */
    final ItemStack wanted;
    /** The slots that were filled and with what; what lies there at the end is handed back. */
    final List<Ritual.Place> places = new ArrayList<>();
    /** Items the machine gets later. What is left at the end is handed back. */
    final List<ItemStack> held = new ArrayList<>();
    /** What the machine threw into the world. */
    final List<ItemStack> caught = new ArrayList<>();
    /** On the way back to the provider. Empty while the ritual runs. */
    final List<ItemStack> back = new ArrayList<>();
    /** Not saved: how often it was looked at, since how many looks it waits, and since how many its items are gone although nothing happens. */
    int looks, polls, lost;
    /** For machines that forget in a restart that they have begun: that it has, and, not saved, the machine that was seen doing it. */
    boolean begun;
    @Nullable BlockEntity seen;
    /** Not saved: looks since it last caught something. */
    int calm;
    /** What it waits for, not saved: it is found out again. */
    @Nullable Component waiting;

    RitualJob(ServerLevel level, BlockPos pos, Direction provider, @Nullable ResourceLocation recipe, ItemStack wanted) {
        this.level = level;
        this.pos = pos.immutable();
        this.provider = provider;
        this.recipe = recipe;
        this.wanted = wanted;
    }

    @Nullable BlockEntity machine() {
        return level.getBlockEntity(pos);
    }

    /** The machine as what it should be. Only asked for while it is there. */
    <T> T machine(Class<T> type) {
        return type.cast(machine());
    }

    /** True once it has run for so many ticks: a machine that does not say what it lacks should have been done by then. */
    boolean olderThan(int ticks) {
        return looks * RitualJobs.EVERY > ticks;
    }

    /**
     * For machines that take what lies on them: it lies there only while the machine is asked, once more than usual. False when it did not take
     * the item; then it is as if nothing had happened, or {@code stack} is what is left of it.
     */
    boolean throwIn(ItemStack stack, Vec3 at) {
        var item = new ItemEntity(level, at.x, at.y, at.z, stack.copy(), 0, 0, 0);
        item.setNoPickUpDelay();
        // An item with an entity of its own would be swapped for that a tick later: gone when it is looked at here, and lying there after all.
        var own = stack.getItem().hasCustomEntity(stack) ? stack.getItem().createEntity(level, item, stack) : null;
        var thrown = own == null ? item : own;

        if (!level.addFreshEntity(thrown))
            return false;

        tick(level.getBlockState(pos), machine());
        var taken = !thrown.isAlive();

        if (!taken && thrown instanceof ItemEntity left)
            stack.setCount(left.getItem().getCount());

        thrown.discard();
        return taken;
    }

    @SuppressWarnings("unchecked")
    private <T extends BlockEntity> void tick(BlockState state, T machine) {
        var ticker = state.getTicker(level, (BlockEntityType<T>) machine.getType());

        if (ticker != null)
            ticker.tick(level, pos, state, machine);
    }

    /** For machines that throw out what they make: all of it was caught, and nothing more came for a while. */
    @Nullable List<ItemStack> madeIfCaught() {
        var made = caught.stream().filter(stack -> stack.is(wanted.getItem())).mapToInt(ItemStack::getCount).sum();
        return made >= wanted.getCount() && calm > 1 ? List.of() : null;
    }

    /** For machines that turn the item in the first place into the result. */
    @Nullable List<ItemStack> madeIfReplaced(Ritual ritual) {
        var place = places.getFirst();
        var there = ritual.get(level, place.pos(), place.slot());
        return there == null || there.isEmpty() || ItemStack.matches(there, place.stack()) ? null : takeOut(ritual, place.pos(), place.slot());
    }

    /** For machines with a slot for the result. */
    @Nullable List<ItemStack> takeOut(Ritual ritual, BlockPos from, int slot) {
        var there = ritual.get(level, from, slot);

        if (there == null || there.isEmpty())
            return null;

        var made = there.copy();
        ritual.set(level, from, slot, ItemStack.EMPTY);
        return List.of(made);
    }

    private static ListTag save(List<ItemStack> stacks, HolderLookup.Provider registries) {
        var list = new ListTag();
        stacks.stream().filter(stack -> !stack.isEmpty()).forEach(stack -> list.add(stack.save(registries)));
        return list;
    }

    private static void load(ListTag from, List<ItemStack> into, HolderLookup.Provider registries) {
        for (var tag : from)
            ItemStack.parse(registries, tag).ifPresent(into::add);
    }

    CompoundTag save(HolderLookup.Provider registries) {
        var tag = new CompoundTag();
        tag.putLong("pos", pos.asLong());
        tag.putByte("provider", (byte) provider.get3DDataValue());
        tag.put("wanted", wanted.saveOptional(registries));

        if (recipe != null)
            tag.putString("recipe", recipe.toString());

        var list = new ListTag();

        for (var place : places) {
            var at = new CompoundTag();
            at.putLong("pos", place.pos().asLong());
            at.putInt("slot", place.slot());
            at.put("stack", place.stack().saveOptional(registries));
            list.add(at);
        }

        tag.putBoolean("begun", begun);
        tag.put("places", list);
        tag.put("held", save(held, registries));
        tag.put("caught", save(caught, registries));
        tag.put("back", save(back, registries));
        return tag;
    }

    static RitualJob load(ServerLevel level, CompoundTag tag, HolderLookup.Provider registries) {
        var recipe = tag.contains("recipe") ? ResourceLocation.tryParse(tag.getString("recipe")) : null;
        var job = new RitualJob(level, BlockPos.of(tag.getLong("pos")), Direction.from3DDataValue(tag.getByte("provider")), recipe,
                ItemStack.parseOptional(registries, tag.getCompound("wanted")));

        job.begun = tag.getBoolean("begun");

        for (var one : tag.getList("places", Tag.TAG_COMPOUND)) {
            var at = (CompoundTag) one;
            job.places.add(new Ritual.Place(BlockPos.of(at.getLong("pos")), at.getInt("slot"), ItemStack.parseOptional(registries, at.getCompound("stack"))));
        }

        load(tag.getList("held", Tag.TAG_COMPOUND), job.held, registries);
        load(tag.getList("caught", Tag.TAG_COMPOUND), job.caught, registries);
        load(tag.getList("back", Tag.TAG_COMPOUND), job.back, registries);
        return job;
    }
}
