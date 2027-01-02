package dev.watdafawx.foxstweaks.wires.engine;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.SlotRules;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireFilter;
import dev.watdafawx.foxstweaks.wires.carry.Carrier;
import dev.watdafawx.foxstweaks.wires.carry.Store;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.BlockCapabilityCache;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * The chosen slots of one block, as if they were all it has. Each is looked up anew for every operation and left out when it is not the one
 * that was chosen any more. Only made for blocks with rules; the others are used as ever.
 */
final class SlotPick implements Store {
    private static final class Entry {
        final SlotRules.Rule rule;
        final Filter filter;
        /** Whether the block is the one it was chosen on. */
        boolean fits;
        int index = -1;
        IItemHandler handler;

        Entry(SlotRules.Rule rule) {
            this.rule = rule;
            filter = filter(rule);
        }
    }

    /** What counts for that block, for {@link Transit} to keep. */
    final List<SlotRules.Rule> rules;
    private final BlockPos pos;
    private final Optional<Direction> side;
    private final boolean source;
    private final List<Entry> entries = new ArrayList<>(), open = new ArrayList<>();
    private final Map<Direction, BlockCapabilityCache<IItemHandler, Direction>> views = new EnumMap<>(Direction.class);
    private ServerLevel level;
    private @Nullable BlockEntity entity;
    private Block block;
    /** Its slots were chosen on other blocks. */
    private boolean strange;
    /** What to tell the player: a rule that stopped. */
    @Nullable Component broken;

    SlotPick(NodeRef node, Optional<Direction> side, List<SlotRules.Rule> rules, boolean source) {
        this.pos = node.pos();
        this.side = side;
        this.source = source;
        this.rules = SlotRules.used(rules, node.id());
        this.rules.forEach(rule -> entries.add(new Entry(rule)));
    }

    static Filter filter(SlotRules.Rule rule) {
        return new Filter(Wire.create(0, 0, 1, Kind.ITEM).withFilter(WireFilter.of(rule.filter()), rule.deny()), Carrier.of(Kind.ITEM));
    }

    static String id(Block block) {
        return BuiltInRegistries.BLOCK.getKey(block).toString();
    }

    /**
     * Whether a rule is for a block of that sort. A shared one does not count in a mixed box for the blocks of another sort, one of a single
     * block always does: that block was replaced.
     */
    static boolean counts(SlotRules.Rule rule, String block) {
        return rule.node().isPresent() || rule.block().equals(block);
    }

    void open(ServerLevel world) {
        if (level != world) {
            level = world;
            views.clear();
        }

        var now = world.getBlockState(pos).getBlock();

        if (now != block) {
            block = now;
            var id = id(now);
            entries.forEach(e -> e.fits = e.rule.block().equals(id));
            strange = !entries.isEmpty() && entries.stream().noneMatch(e -> counts(e.rule, id));
        }

        open.clear();
        broken = strange ? missing(block, pos, null) : null;
        var be = entity = world.getBlockEntity(pos);

        for (var entry : entries) {
            entry.index = entry.fits ? BlockSlots.find(entry.rule, side, be, this::view, entry.index) : -1;

            if (entry.index >= 0) {
                entry.handler = view(side.orElse(entry.rule.face()));
                open.add(entry);
            } else if (broken == null && counts(entry.rule, id(block))) {
                broken = missing(block, pos, entry.rule);
            }
        }
    }

    /** "Furnace 12, 64, 3: #1 Fuel"; without a rule, that none was chosen for such a block. */
    static Component missing(Block block, BlockPos pos, SlotRules.@Nullable Rule rule) {
        var where = Component.empty().append(block.getName()).append(" " + pos.toShortString() + ": ");
        return where.append(rule == null ? Component.translatable("foxstweaks.wires.gui.slots.none_chosen") : Component.literal("#" + rule.slot() + " ")
                .append(rule.role().isEmpty() ? Component.empty() : Component.translatable("foxstweaks.wires.gui.slots.role." + rule.role())));
    }

    private @Nullable IItemHandler view(Direction face) {
        return views.computeIfAbsent(face, f -> BlockCapabilityCache.create(Capabilities.ItemHandler.BLOCK, level, pos, f)).getCapability();
    }

    /** For a node that stands for a whole storage network: there are no slots. */
    void none(ServerLevel world) {
        open.clear();
        block = null;
        broken = entries.isEmpty() ? null : missing(world.getBlockState(pos).getBlock(), pos, entries.getFirst().rule);
    }

    /** All that its slots let in by name, or null when one takes whatever comes. */
    @Nullable Set<Object> named() {
        var all = new LinkedHashSet<>();

        for (var entry : entries) {
            var named = entry.filter.named();

            if (named == null)
                return null;

            all.addAll(named);
        }

        return all;
    }

    // ---- as a store

    @Override
    public int slots() {
        return open.size();
    }

    /** What may not be taken is not there. In a target everything counts, for "Stock in target". */
    @Override
    public @Nullable Object at(int slot) {
        var entry = open.get(slot);
        var stack = entry.handler.getStackInSlot(entry.index);
        return stack.isEmpty() || source && !entry.filter.allows(stack.getItem()) ? null : stack;
    }

    @Override
    public long amount(int slot) {
        var entry = open.get(slot);
        return entry.handler.getStackInSlot(entry.index).getCount();
    }

    @Override
    public int take(int slot, Object what, int amount, boolean simulate) {
        var entry = open.get(slot);

        if (entry.index >= entry.handler.getSlots() || !ItemStack.isSameItemSameComponents(entry.handler.getStackInSlot(entry.index), (ItemStack) what))
            return 0;

        var got = entry.handler.extractItem(entry.index, amount, simulate).getCount();

        for (var face : others(entry, got > 0)) {
            var handler = view(face);
            var index = handler == null ? -1 : BlockSlots.beside(entry.rule, face, entity, handler);

            if (index >= 0 && ItemStack.isSameItemSameComponents(handler.getStackInSlot(index), (ItemStack) what))
                got = handler.extractItem(index, amount, simulate).getCount();

            if (got > 0)
                break;
        }

        return got;
    }

    /** The sides to try when the chosen one refuses: some take fuel only from the side and ore only from above, and show both everywhere. */
    private List<Direction> others(Entry entry, boolean done) {
        return done || side.isPresent() || Integer.bitCount(entry.rule.sides()) < 2 ? List.of() : BlockSlots.order(source).stream().filter(f -> f != entry.rule.face()).toList();
    }

    private ItemStack insert(Entry entry, ItemStack stack, boolean simulate) {
        var rest = entry.handler.insertItem(entry.index, stack, simulate);

        for (var face : others(entry, rest.getCount() < stack.getCount())) {
            var handler = view(face);
            var index = handler == null ? -1 : BlockSlots.beside(entry.rule, face, entity, handler);

            if (index >= 0)
                rest = handler.insertItem(index, stack, simulate);

            if (rest.getCount() < stack.getCount())
                break;
        }

        return rest;
    }

    /** On top of the same first, then into empty ones, as everywhere. */
    @Override
    public int put(Object what, int amount, boolean simulate) {
        var rest = ((ItemStack) what).copyWithCount(amount);

        for (var empty = false;; empty = true) {
            for (var entry : open) {
                if (rest.isEmpty())
                    return amount;

                if (!entry.filter.allows(rest.getItem()) || entry.index >= entry.handler.getSlots())
                    continue;

                var in = entry.handler.getStackInSlot(entry.index);

                if (empty ? in.isEmpty() : !in.isEmpty() && ItemStack.isSameItemSameComponents(in, rest))
                    rest = insert(entry, rest, simulate);
            }

            if (empty)
                return amount - rest.getCount();
        }
    }
}
