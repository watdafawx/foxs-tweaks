package dev.watdafawx.foxstweaks.wires.engine;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.SlotRules;
import dev.watdafawx.foxstweaks.wires.carry.Carrier;
import dev.watdafawx.foxstweaks.wires.carry.Store;
import dev.watdafawx.foxstweaks.wires.me.MeCraft;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.BlockCapabilityCache;

/** One node at the end of a wire, and what its block holds of the wire's kind. */
final class Endpoint {
    /** A whole storage network behind the node. */
    interface Network extends Store {
        Object grid();

        /** Looks up what the filter names, as {@link Store#at}. */
        void look(Filter filter, int now);

        /** How much of the plain item or fluid is in there right now, also when {@link #look} does not know it yet. */
        long stored(Object type);

        MeCraft craft(Object type, long amount);

        /** The job with that id, started before the last restart. */
        MeCraft resume(Object type, UUID job);
    }

    /** One side of the block. Its handler rarely changes, so the store around it is kept. */
    private static final class Side {
        final BlockCapabilityCache<?, Direction> cache;
        Object handler;
        Store store;

        Side(BlockCapabilityCache<?, Direction> cache) {
            this.cache = cache;
        }
    }

    /** Of one type: what was refused, and how much of it. */
    private record Refusal(Object what, int amount) {
    }

    final NodeRef node;
    final Kind kind;
    final Optional<Direction> side;
    private final ResourceKey<Level> dimension;
    private final Carrier carrier;
    private final List<Side> sides = new ArrayList<>();
    private final List<Store> stores = new ArrayList<>();
    /** By type, in this operation: a hundred full machines are not asked again for each stack. */
    private final Map<Object, Refusal> refusals = new IdentityHashMap<>();
    private ServerLevel level;
    @Nullable Network me;
    /** From below a furnace shows its result first, then the bucket and the fuel, which are to stay. */
    boolean furnace;

    /** Only some of its slots, see {@link SlotRules}. Null for nearly all. */
    final @Nullable SlotPick pick;

    Endpoint(NodeRef node, Kind kind, Optional<Direction> side) {
        this(node, kind, side, null);
    }

    Endpoint(NodeRef node, Kind kind, Optional<Direction> side, @Nullable SlotPick pick) {
        this.pick = pick;
        this.node = node;
        this.kind = kind;
        this.side = side;
        dimension = ResourceKey.create(Registries.DIMENSION, node.dimension());
        carrier = Carrier.of(kind);
    }

    /** Whether moving from one to the other would change nothing. */
    boolean sameStorage(Endpoint other) {
        return sameBlock(other) || me != null && other.me != null && me.grid() == other.me.grid();
    }

    boolean sameBlock(Endpoint other) {
        return node.pos().equals(other.node.pos()) && node.dimension().equals(other.node.dimension());
    }

    @Nullable ServerLevel level(MinecraftServer server) {
        return server.getLevel(dimension);
    }

    /** Looks at the block as it is now. False when it is not loaded. */
    boolean open(MinecraftServer server) {
        var world = level(server);
        stores.clear();

        // Clearing an empty one is not free.
        if (!refusals.isEmpty())
            refusals.clear();

        if (world == null || !world.hasChunkAt(node.pos()))
            return false;

        if (pick != null) {
            if (node.storageNetwork())
                pick.none(world);
            else
                pick.open(world);

            stores.add(pick);
            return true;
        }

        // Without an addon ME storage holds no power: the block is asked itself then.
        if (node.storageNetwork() && (kind != Kind.ENERGY || APPFLUX)) {
            me = AE2 ? MePort.open(world, node, kind, me) : null;

            if (me != null)
                stores.add(me);

            return true;
        }

        me = null;

        if (level != world) {
            level = world;
            sides.clear();

            for (var face : Direction.values())
                if (side.isEmpty() || side.get() == face)
                    sides.add(new Side(BlockCapabilityCache.create(carrier.capability(), world, node.pos(), face)));
        }

        var changed = false;

        for (var i = 0; i < sides.size(); i++) {
            var side = sides.get(i);
            var handler = side.cache.getCapability();

            if (handler != side.handler) {
                changed = true;
                side.handler = handler;
                side.store = handler == null ? null : carrier.store(handler);
            }

            if (handler != null && !seen(handler, i)) {
                side.store.begin();
                stores.add(side.store);
            }
        }

        // Another block entity has other handlers.
        if (changed)
            furnace = kind == Kind.ITEM && side.isEmpty() && world.getBlockEntity(node.pos()) instanceof AbstractFurnaceBlockEntity;

        return true;
    }

    /** Many blocks show the same handler on every side. */
    private boolean seen(Object handler, int before) {
        for (var i = 0; i < before; i++)
            if (handler.equals(sides.get(i).handler))
                return true;

        return false;
    }

    /** What the block shows, one after the other: sided views may all show the same slots, so only the first with something counts. */
    List<Store> stores() {
        return stores;
    }

    int put(Object what, int amount, boolean simulate) {
        var type = carrier.type(what);
        var refused = refusals.get(type);

        // More may still fit: a cauldron takes a bucket or nothing.
        if (refused != null && amount <= refused.amount && carrier.same(refused.what, what))
            return 0;

        for (var i = 0; i < stores.size(); i++) {
            var accepted = stores.get(i).put(what, amount, simulate);

            if (accepted > 0) {
                if (!simulate)
                    refusals.clear();

                return accepted;
            }
        }

        refusals.put(type, new Refusal(what, amount));
        return 0;
    }

    private static final boolean AE2 = ModList.get().isLoaded("ae2"), APPFLUX = ModList.get().isLoaded("appflux");
}
