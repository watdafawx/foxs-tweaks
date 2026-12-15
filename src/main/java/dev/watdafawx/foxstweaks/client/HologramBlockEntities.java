package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.HologramStates;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Block entities for block layers whose look comes from a {@link BlockEntityRenderer} or custom
 * {@code ModelData} (chests, signs, banners, AE2 drives, modded machines). Cached per
 * {@code hologramId#layerN} and ticked locally only while recently visible on screen.
 */
public final class HologramBlockEntities {
    private static final Map<String, Cached> CACHE = new HashMap<>();
    private static final Map<BlockEntity, Cached> BY_ENTITY = new IdentityHashMap<>();
    /** Monotonic render-frame counter bumped once per world hologram render pass. */
    private static long renderFrame;
    /** Number of world render frames a BE may go undrawn before its 20 Hz client ticker pauses. */
    private static final long VISIBLE_GRACE_FRAMES = 4L;

    private static final class Cached {
        @Nullable
        final BlockEntity entity;
        final BlockState state;
        final int dataHash;
        @Nullable
        CompoundTag lastTag;
        long lastVisibleFrame;
        boolean tickerResolved;
        @Nullable
        BlockEntityTicker<BlockEntity> ticker;

        Cached(@Nullable BlockEntity entity, BlockState state, int dataHash, @Nullable CompoundTag lastTag, long frame) {
            this.entity = entity;
            this.state = state;
            this.dataHash = dataHash;
            this.lastTag = lastTag;
            this.lastVisibleFrame = frame;
        }
    }

    /** Called once at the start of each world hologram render pass. */
    static void beginRenderFrame() {
        renderFrame++;
    }

    /** Marks a cached BE as actually rendered this frame so its client ticker keeps running. */
    static void markVisible(@Nullable BlockEntity entity) {
        if (entity == null)
            return;
        Cached c = BY_ENTITY.get(entity);
        if (c != null)
            c.lastVisibleFrame = renderFrame;
    }

    /** Convenience lookup for a hologram's first block layer (layer 0). */
    @Nullable
    public static BlockEntity get(HologramSpec spec) {
        HologramLayer first = spec.primaryLayer();
        if (first == null || first.kind() != HologramLayer.Kind.BLOCK)
            return null;
        BlockState state = HologramStates.resolve(first.id(), first.props());
        return getForLayer(spec.id(), 0, spec.pos(), state, first.data());
    }

    /** Block entity for a specific block layer, cached under {@code specId#layerIndex}. */
    @Nullable
    public static BlockEntity getForLayer(String specId, int layerIndex, BlockPos pos,
                                          @Nullable BlockState state, @Nullable CompoundTag data) {
        if (state == null || !(state.getBlock() instanceof EntityBlock))
            return null;
        return getOrCreate(specId + "#layer" + layerIndex, pos, state, data);
    }

    /** Block entity for one block inside a structure layer, cached under {@code specId#layerIndex#pPosIdx}. */
    @Nullable
    public static BlockEntity getForStructureBlock(String specId, int layerIndex, int posIdx, BlockPos pos,
                                                   @Nullable BlockState state, @Nullable CompoundTag data) {
        if (state == null || !(state.getBlock() instanceof EntityBlock))
            return null;
        return getOrCreate(specId + "#layer" + layerIndex + "#p" + posIdx, pos, state, data);
    }

    /** Fast lookup using a prebuilt cache key (e.g. from {@code HologramStructureMesh.BeSlot}). */
    @Nullable
    static BlockEntity getByKey(String key, BlockPos pos, @Nullable BlockState state, @Nullable CompoundTag data) {
        if (state == null || !(state.getBlock() instanceof EntityBlock))
            return null;
        return getOrCreate(key, pos, state, data);
    }

    @Nullable
    private static BlockEntity getOrCreate(String key, BlockPos pos, @Nullable BlockState state,
                                           @Nullable CompoundTag data) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || state == null || !(state.getBlock() instanceof EntityBlock entityBlock))
            return null;

        boolean emptyData = data == null || data.isEmpty();
        Cached cached = CACHE.get(key);
        if (cached != null && cached.state == state) {
            if (emptyData ? cached.dataHash == 0 : cached.lastTag == data)
                return cached.entity;
            int hash = emptyData ? 0 : data.hashCode();
            if (cached.dataHash == hash) {
                cached.lastTag = emptyData ? null : data;
                return cached.entity;
            }
        }

        int hash = emptyData ? 0 : data.hashCode();
        CompoundTag tagRef = emptyData ? null : data;
        BlockEntity created;
        try {
            created = entityBlock.newBlockEntity(pos, state);
        } catch (Throwable t) {
            putCache(key, new Cached(null, state, hash, tagRef, renderFrame));
            return null;
        }
        if (created == null) {
            putCache(key, new Cached(null, state, hash, tagRef, renderFrame));
            return null;
        }

        try {
            created.setLevel(mc.level);
            if (!emptyData) {
                CompoundTag copy = data.copy();
                CompoundTag update = copy.contains("_ft_update", net.minecraft.nbt.Tag.TAG_COMPOUND)
                        ? copy.getCompound("_ft_update").copy()
                        : null;
                copy.remove("_ft_update");
                if (!copy.isEmpty())
                    created.loadWithComponents(copy, mc.level.registryAccess());
                if (update != null && !update.isEmpty())
                    created.handleUpdateTag(update, mc.level.registryAccess());
            }
        } catch (Throwable t) {
            // A tag from a build that no longer fits its block; keep default instance if possible.
        }

        boolean hasRenderer = renderer(created) != null;
        boolean hasModelData = created.getModelData() != net.neoforged.neoforge.client.model.data.ModelData.EMPTY;
        if (!hasRenderer && !hasModelData) {
            putCache(key, new Cached(null, state, hash, tagRef, renderFrame));
            return null;
        }

        putCache(key, new Cached(created, state, hash, tagRef, renderFrame));
        return created;
    }

    private static void putCache(String key, Cached entry) {
        Cached prev = CACHE.put(key, entry);
        if (prev != null && prev.entity != null)
            BY_ENTITY.remove(prev.entity);
        if (entry.entity != null)
            BY_ENTITY.put(entry.entity, entry);
    }

    public static void tick(Minecraft mc) {
        if (CACHE.isEmpty() || mc.level == null)
            return;

        long cutoff = renderFrame - VISIBLE_GRACE_FRAMES;
        for (Cached entry : CACHE.values()) {
            BlockEntity entity = entry.entity;
            if (entity == null || entry.lastVisibleFrame < cutoff)
                continue;

            if (!entry.tickerResolved) {
                entry.tickerResolved = true;
                BlockState state = entity.getBlockState();
                if (state.getBlock() instanceof EntityBlock entityBlock) {
                    try {
                        @SuppressWarnings("unchecked")
                        BlockEntityTicker<BlockEntity> t = (BlockEntityTicker<BlockEntity>) entityBlock
                                .getTicker(mc.level, state, entity.getType());
                        entry.ticker = t;
                    } catch (Throwable ignored) {
                    }
                }
            }
            if (entry.ticker == null)
                continue;

            try {
                entry.ticker.tick(mc.level, entity.getBlockPos(), entity.getBlockState(), entity);
            } catch (Throwable ignored) {
            }
        }
    }

    @Nullable
    public static BlockEntityRenderer<?> renderer(BlockEntity entity) {
        BlockEntityRenderDispatcher dispatcher = Minecraft.getInstance().getBlockEntityRenderDispatcher();
        return dispatcher.getRenderer(entity);
    }

    public static void prune(Set<String> activeIds) {
        if (CACHE.isEmpty())
            return;
        CACHE.entrySet().removeIf(entry -> {
            String key = entry.getKey();
            int sep = key.indexOf("#layer");
            String ownerId = sep >= 0 ? key.substring(0, sep) : key;
            if (!activeIds.contains(ownerId)) {
                if (entry.getValue().entity != null)
                    BY_ENTITY.remove(entry.getValue().entity);
                return true;
            }
            return false;
        });
    }

    public static void clear() {
        CACHE.clear();
        BY_ENTITY.clear();
    }

    static void removeStructureLayer(String key) {
        String prefix = key + "#p";
        CACHE.entrySet().removeIf(entry -> {
            if (entry.getKey().startsWith(prefix)) {
                if (entry.getValue().entity != null)
                    BY_ENTITY.remove(entry.getValue().entity);
                return true;
            }
            return false;
        });
    }

    private HologramBlockEntities() {
    }
}
