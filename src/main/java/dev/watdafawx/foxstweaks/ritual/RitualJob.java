package dev.watdafawx.foxstweaks.ritual;

import java.util.ArrayList;
import java.util.BitSet;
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
import net.minecraft.world.item.Item;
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
    /** Which of the places were seen without our item. What lies there later is somebody else's. */
    final BitSet gone = new BitSet();
    /** Items the machine gets later. What is left at the end is handed back. */
    final List<ItemStack> held = new ArrayList<>();
    /** What the machine threw into the world. */
    final List<ItemStack> caught = new ArrayList<>();
    /** On the way back to the provider. Empty while the ritual runs. */
    final List<ItemStack> back = new ArrayList<>();
    /** Not saved: how often it was looked at, since how many looks it waits, and since how many its items are gone although nothing happens. */
    int looks, polls, lost;
    /** For machines that forget in a restart that they have begun: that it has. */
    boolean begun;
    /** Not saved: the machine made what was asked, which the finishing effect is for. */
    boolean made;
    /** Not saved: it was seen under way since the server started. */
    boolean resumed;
    /** Not saved: the machine as it was seen last, null after a restart and while its chunk is not loaded. */
    @Nullable BlockEntity seen;
    /** Its machine is no longer the one it began with, even if another stands there by now. */
    boolean broken;
    /** Not saved: its adapter threw an exception, and it is only about giving back the items now. */
    boolean failed;
    /** Not saved: looks since it last caught something. */
    int calm;
    /** Not saved: the middle of its pedestals, for the effects. */
    private @Nullable BlockPos centre;
    /** What it waits for, not saved: it is found out again. */
    @Nullable Component waiting;

    RitualJob(ServerLevel level, BlockPos pos, Direction provider, @Nullable ResourceLocation recipe, ItemStack wanted) {
        this.level = level;
        this.pos = pos.immutable();
        this.provider = provider;
        this.recipe = recipe;
        this.wanted = wanted;
    }

    /** Asked once, while the machine is there. */
    BlockPos centre() {
        var ritual = centre != null || broken || failed ? null : Rituals.of(machine());

        if (ritual != null)
            try {
                centre = ritual.centre(this).immutable();
            } catch (Exception | LinkageError e) {
                centre = pos;
            }

        return centre == null ? pos : centre;
    }

    @Nullable BlockEntity machine() {
        return level.getBlockEntity(pos);
    }

    /** Every tick: what is no longer ours. A pedestal that is empty now may have an item of a player on it at the next look. */
    void watch() {
        if (!level.isLoaded(pos)) {
            seen = null;
            return;
        }

        var machine = machine();
        broken |= machine == null || seen != null && seen != machine;
        seen = machine;
        var ritual = Rituals.of(machine);

        for (var i = 0; i < places.size(); i++) {
            var place = places.get(i);

            if (broken && place.pos().equals(pos))
                gone.set(i);
            else if (ritual != null && !gone.get(i) && level.isLoaded(place.pos()) && !ours(ritual, place))
                gone.set(i);
        }

        if (ritual != null && !broken)
            ritual.watch(this);
    }

    /** What we put there lies there, or what a craft leaves of it, as a bucket. */
    boolean ours(Ritual ritual, Ritual.Place place) {
        var there = ritual.get(level, place.pos(), place.slot());
        return there != null && !there.isEmpty() && (there.is(place.stack().getItem()) || there.is(place.stack().getCraftingRemainingItem().getItem()));
    }

    /** The place in the machine, or on a pedestal, belongs to this job until it is over. */
    boolean uses(BlockPos at) {
        return pos.equals(at) || places.stream().anyMatch(place -> place.pos().equals(at));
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
        return there == null || !there.is(wanted.getItem()) || ItemStack.matches(there, place.stack()) ? null : takeOut(ritual, place.pos(), place.slot());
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

    /** Minecraft refuses to save more than 99 in one stack, with an exception that takes the server down. */
    private static CompoundTag save(ItemStack stack, HolderLookup.Provider registries) {
        var much = stack.getCount() > Item.ABSOLUTE_MAX_STACK_SIZE;
        var tag = (CompoundTag) (much ? stack.copyWithCount(1) : stack).saveOptional(registries);

        if (much)
            tag.putInt("amount", stack.getCount());

        return tag;
    }

    private static ItemStack load(CompoundTag tag, HolderLookup.Provider registries) {
        var stack = ItemStack.parseOptional(registries, tag);
        return tag.contains("amount") ? stack.copyWithCount(tag.getInt("amount")) : stack;
    }

    private static ListTag save(List<ItemStack> stacks, HolderLookup.Provider registries) {
        var list = new ListTag();
        stacks.stream().filter(stack -> !stack.isEmpty()).forEach(stack -> list.add(save(stack, registries)));
        return list;
    }

    private static void load(ListTag from, List<ItemStack> into, HolderLookup.Provider registries) {
        for (var tag : from) {
            var stack = load((CompoundTag) tag, registries);

            if (!stack.isEmpty())
                into.add(stack);
        }
    }

    CompoundTag save(HolderLookup.Provider registries) {
        var tag = new CompoundTag();
        tag.putLong("pos", pos.asLong());
        tag.putByte("provider", (byte) provider.get3DDataValue());
        tag.put("wanted", save(wanted, registries));

        if (recipe != null)
            tag.putString("recipe", recipe.toString());

        var list = new ListTag();

        for (var i = 0; i < places.size(); i++) {
            var place = places.get(i);
            var at = new CompoundTag();
            at.putLong("pos", place.pos().asLong());
            at.putInt("slot", place.slot());
            at.put("stack", save(place.stack(), registries));
            at.putBoolean("gone", gone.get(i));
            list.add(at);
        }

        tag.putBoolean("begun", begun);
        tag.putBoolean("broken", broken);
        tag.put("places", list);
        tag.put("held", save(held, registries));
        tag.put("caught", save(caught, registries));
        tag.put("back", save(back, registries));
        return tag;
    }

    static RitualJob load(ServerLevel level, CompoundTag tag, HolderLookup.Provider registries) {
        var recipe = tag.contains("recipe") ? ResourceLocation.tryParse(tag.getString("recipe")) : null;
        var job = new RitualJob(level, BlockPos.of(tag.getLong("pos")), Direction.from3DDataValue(tag.getByte("provider")), recipe,
                load(tag.getCompound("wanted"), registries));

        job.begun = tag.getBoolean("begun");
        job.broken = tag.getBoolean("broken");

        for (var one : tag.getList("places", Tag.TAG_COMPOUND)) {
            var at = (CompoundTag) one;
            job.gone.set(job.places.size(), at.getBoolean("gone"));
            job.places.add(new Ritual.Place(BlockPos.of(at.getLong("pos")), at.getInt("slot"), load(at.getCompound("stack"), registries)));
        }

        load(tag.getList("held", Tag.TAG_COMPOUND), job.held, registries);
        load(tag.getList("caught", Tag.TAG_COMPOUND), job.caught, registries);
        load(tag.getList("back", Tag.TAG_COMPOUND), job.back, registries);
        return job;
    }
}
