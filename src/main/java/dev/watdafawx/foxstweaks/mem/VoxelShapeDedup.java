package dev.watdafawx.foxstweaks.mem;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.mixin.ArrayVoxelShapeAccessor;
import dev.watdafawx.foxstweaks.mixin.BitSetDiscreteVoxelShapeAccessor;
import dev.watdafawx.foxstweaks.mixin.BlockStateCacheAccessor;
import dev.watdafawx.foxstweaks.mixin.SliceShapeAccessor;
import dev.watdafawx.foxstweaks.mixin.SubShapeAccessor;
import dev.watdafawx.foxstweaks.mixin.VoxelShapeAccessor;
import it.unimi.dsi.fastutil.doubles.DoubleList;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.phys.shapes.ArrayVoxelShape;
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import net.minecraft.world.phys.shapes.DiscreteVoxelShape;
import net.minecraft.world.phys.shapes.SliceShape;
import net.minecraft.world.phys.shapes.SubShape;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.BitSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Bootstrap flyweight deduplication for {@link VoxelShape} trees ({@link ArrayVoxelShape},
 * {@link SliceShape}, {@link SubShape}, {@link BitSetDiscreteVoxelShape}, {@link DoubleList})
 * and {@code BlockBehaviour.BlockStateBase.Cache} instances.
 *
 * <p>All interning maps are released when the initial TitleScreen opens (or when a dedicated
 * server finishes starting) so there is zero ongoing runtime overhead or map retention.
 */
public final class VoxelShapeDedup {
    private static final Logger LOGGER = LogUtils.getLogger();

    private static volatile boolean active = true;

    private static final Field CACHE_FIELD = findCacheField();

    private static volatile Pools pools = new Pools();

    private static final AtomicInteger dedupedCaches = new AtomicInteger();
    private static final AtomicInteger dedupedShapes = new AtomicInteger();
    private static final AtomicInteger dedupedCoords = new AtomicInteger();

    private static final class Pools {
        final ConcurrentHashMap<DoubleList, DoubleList> doubleLists = new ConcurrentHashMap<>(256);
        final ConcurrentHashMap<BitSetKey, BitSetDiscreteVoxelShape> bitSetShapes = new ConcurrentHashMap<>(512);
        final ConcurrentHashMap<SubShapeKey, SubShape> subShapes = new ConcurrentHashMap<>(512);
        final ConcurrentHashMap<ArrayShapeKey, ArrayVoxelShape> arrayShapes = new ConcurrentHashMap<>(1024);
        final ConcurrentHashMap<SliceShapeKey, SliceShape> sliceShapes = new ConcurrentHashMap<>(1024);
        final ConcurrentHashMap<ShapeArrayKey, VoxelShape[]> shapeArrays = new ConcurrentHashMap<>(512);
        final ConcurrentHashMap<Integer, boolean[]> faceSturdyArrays = new ConcurrentHashMap<>(64);
        final ConcurrentHashMap<CacheKey, Object> caches = new ConcurrentHashMap<>(2048);
    }

    private VoxelShapeDedup() {
    }

    public static boolean isActive() {
        return active && CACHE_FIELD != null && Config.enabledOrDefaultTrue(Config.VOXEL_SHAPE_DEDUP);
    }

    /** Releases all bootstrap interning pools so zero memory is retained after startup. */
    public static void releasePools() {
        if (!active)
            return;
        active = false;
        Pools p = pools;
        pools = null;
        if (p != null && (dedupedCaches.get() > 0 || dedupedShapes.get() > 0)) {
            LOGGER.info("[Fox's Tweaks] VoxelShape bootstrap dedup: {} caches, {} shapes, {} coord lists deduplicated (pools released)",
                    dedupedCaches.get(), dedupedShapes.get(), dedupedCoords.get());
        }
    }

    public static void dedupStateCache(BlockBehaviour.BlockStateBase state) {
        Pools p = pools;
        if (p == null || CACHE_FIELD == null)
            return;
        try {
            Object raw = CACHE_FIELD.get(state);
            if (raw == null)
                return;
            Object canonical = internCache(p, raw);
            if (canonical != raw) {
                CACHE_FIELD.set(state, canonical);
            }
        } catch (Throwable ignored) {
        }
    }

    private static Object internCache(Pools p, Object cacheObj) {
        if (!(cacheObj instanceof BlockStateCacheAccessor acc))
            return cacheObj;

        VoxelShape collision = acc.foxstweaks$getCollisionShape();
        VoxelShape canonCollision = internVoxelShape(p, collision);
        if (canonCollision != collision) {
            acc.foxstweaks$setCollisionShape(canonCollision);
        }

        VoxelShape[] occ = acc.foxstweaks$getOcclusionShapes();
        VoxelShape[] canonOcc = internShapeArray(p, occ);
        if (canonOcc != occ) {
            acc.foxstweaks$setOcclusionShapes(canonOcc);
        }

        boolean[] sturdy = acc.foxstweaks$getFaceSturdy();
        boolean[] canonSturdy = internFaceSturdy(p, sturdy);
        if (canonSturdy != sturdy) {
            acc.foxstweaks$setFaceSturdy(canonSturdy);
        }

        CacheKey key = new CacheKey(
                acc.foxstweaks$isSolidRender(),
                acc.foxstweaks$propagatesSkylightDown(),
                acc.foxstweaks$getLightBlock(),
                acc.foxstweaks$isLargeCollisionShape(),
                acc.foxstweaks$isCollisionShapeFullBlock(),
                canonCollision,
                canonOcc,
                canonSturdy
        );
        Object existing = p.caches.putIfAbsent(key, cacheObj);
        if (existing != null) {
            dedupedCaches.incrementAndGet();
            return existing;
        }
        return cacheObj;
    }

    @Nullable
    public static VoxelShape internVoxelShape(@Nullable VoxelShape shape) {
        Pools p = pools;
        return (p == null || shape == null) ? shape : internVoxelShape(p, shape);
    }

    @Nullable
    private static VoxelShape internVoxelShape(Pools p, @Nullable VoxelShape shape) {
        if (shape == null)
            return null;

        if (shape instanceof ArrayVoxelShape arr) {
            ArrayVoxelShapeAccessor aAcc = (ArrayVoxelShapeAccessor) arr;
            VoxelShapeAccessor vAcc = (VoxelShapeAccessor) arr;

            DiscreteVoxelShape rawDisc = vAcc.foxstweaks$getShape();
            DiscreteVoxelShape canonDisc = internDiscrete(p, rawDisc);
            if (canonDisc != rawDisc) {
                vAcc.foxstweaks$setShape(canonDisc);
            }

            DoubleList xs = internDoubleList(p, aAcc.foxstweaks$getXs());
            DoubleList ys = internDoubleList(p, aAcc.foxstweaks$getYs());
            DoubleList zs = internDoubleList(p, aAcc.foxstweaks$getZs());
            if (xs != aAcc.foxstweaks$getXs()) aAcc.foxstweaks$setXs(xs);
            if (ys != aAcc.foxstweaks$getYs()) aAcc.foxstweaks$setYs(ys);
            if (zs != aAcc.foxstweaks$getZs()) aAcc.foxstweaks$setZs(zs);

            ArrayShapeKey key = new ArrayShapeKey(canonDisc, xs, ys, zs);
            ArrayVoxelShape existing = p.arrayShapes.putIfAbsent(key, arr);
            if (existing != null) {
                dedupedShapes.incrementAndGet();
                return existing;
            }
            return arr;
        }

        if (shape instanceof SliceShape slice) {
            SliceShapeAccessor sAcc = (SliceShapeAccessor) slice;
            VoxelShapeAccessor vAcc = (VoxelShapeAccessor) slice;

            VoxelShape rawDel = sAcc.foxstweaks$getDelegate();
            VoxelShape canonDel = internVoxelShape(p, rawDel);
            if (canonDel != rawDel) {
                sAcc.foxstweaks$setDelegate(canonDel);
            }

            DiscreteVoxelShape rawDisc = vAcc.foxstweaks$getShape();
            DiscreteVoxelShape canonDisc = internDiscrete(p, rawDisc);
            if (canonDisc != rawDisc) {
                vAcc.foxstweaks$setShape(canonDisc);
            }

            SliceShapeKey key = new SliceShapeKey(canonDel, sAcc.foxstweaks$getAxis(), canonDisc);
            SliceShape existing = p.sliceShapes.putIfAbsent(key, slice);
            if (existing != null) {
                dedupedShapes.incrementAndGet();
                return existing;
            }
            return slice;
        }

        // Other VoxelShape subclasses (e.g. CubeVoxelShape): still intern backing DiscreteVoxelShape if applicable.
        if (shape instanceof VoxelShapeAccessor vAcc) {
            DiscreteVoxelShape rawDisc = vAcc.foxstweaks$getShape();
            DiscreteVoxelShape canonDisc = internDiscrete(p, rawDisc);
            if (canonDisc != rawDisc) {
                vAcc.foxstweaks$setShape(canonDisc);
            }
        }
        return shape;
    }

    private static DiscreteVoxelShape internDiscrete(Pools p, DiscreteVoxelShape disc) {
        if (disc instanceof BitSetDiscreteVoxelShape bs) {
            BitSetDiscreteVoxelShapeAccessor acc = (BitSetDiscreteVoxelShapeAccessor) (Object) bs;
            BitSetKey key = new BitSetKey(
                    bs.getXSize(), bs.getYSize(), bs.getZSize(),
                    acc.foxstweaks$getXMin(), acc.foxstweaks$getYMin(), acc.foxstweaks$getZMin(),
                    acc.foxstweaks$getXMax(), acc.foxstweaks$getYMax(), acc.foxstweaks$getZMax(),
                    acc.foxstweaks$getStorage()
            );
            BitSetDiscreteVoxelShape existing = p.bitSetShapes.putIfAbsent(key, bs);
            if (existing != null) {
                dedupedShapes.incrementAndGet();
                return existing;
            }
            return bs;
        }

        if (disc instanceof SubShape sub) {
            SubShapeAccessor acc = (SubShapeAccessor) (Object) sub;
            DiscreteVoxelShape rawParent = acc.foxstweaks$getParent();
            DiscreteVoxelShape canonParent = internDiscrete(p, rawParent);
            if (canonParent != rawParent) {
                acc.foxstweaks$setParent(canonParent);
            }
            SubShapeKey key = new SubShapeKey(
                    canonParent,
                    acc.foxstweaks$getStartX(), acc.foxstweaks$getStartY(), acc.foxstweaks$getStartZ(),
                    acc.foxstweaks$getEndX(), acc.foxstweaks$getEndY(), acc.foxstweaks$getEndZ()
            );
            SubShape existing = p.subShapes.putIfAbsent(key, sub);
            if (existing != null) {
                dedupedShapes.incrementAndGet();
                return existing;
            }
            return sub;
        }

        return disc;
    }

    private static DoubleList internDoubleList(Pools p, DoubleList list) {
        DoubleList existing = p.doubleLists.putIfAbsent(list, list);
        if (existing != null) {
            dedupedCoords.incrementAndGet();
            return existing;
        }
        return list;
    }

    @Nullable
    private static VoxelShape[] internShapeArray(Pools p, @Nullable VoxelShape[] arr) {
        if (arr == null)
            return null;
        for (int i = 0; i < arr.length; i++) {
            arr[i] = internVoxelShape(p, arr[i]);
        }
        ShapeArrayKey key = new ShapeArrayKey(arr);
        VoxelShape[] existing = p.shapeArrays.putIfAbsent(key, arr);
        return existing != null ? existing : arr;
    }

    @Nullable
    private static boolean[] internFaceSturdy(Pools p, @Nullable boolean[] arr) {
        if (arr == null || arr.length > 30)
            return arr;
        int mask = (arr.length << 24);
        for (int i = 0; i < arr.length; i++) {
            if (arr[i]) mask |= (1 << i);
        }
        boolean[] existing = p.faceSturdyArrays.putIfAbsent(mask, arr);
        return existing != null ? existing : arr;
    }

    @Nullable
    private static Field findCacheField() {
        try {
            Field f = BlockBehaviour.BlockStateBase.class.getDeclaredField("cache");
            f.setAccessible(true);
            return f;
        } catch (Throwable t) {
            LOGGER.warn("[Fox's Tweaks] Could not locate BlockStateBase.cache for VoxelShape dedup", t);
            return null;
        }
    }

    private record BitSetKey(int xSize, int ySize, int zSize,
                             int xMin, int yMin, int zMin,
                             int xMax, int yMax, int zMax,
                             BitSet storage) {
    }

    private static final class SubShapeKey {
        final DiscreteVoxelShape parent;
        final int sx, sy, sz, ex, ey, ez;
        final int hash;

        SubShapeKey(DiscreteVoxelShape parent, int sx, int sy, int sz, int ex, int ey, int ez) {
            this.parent = parent;
            this.sx = sx; this.sy = sy; this.sz = sz;
            this.ex = ex; this.ey = ey; this.ez = ez;
            int h = System.identityHashCode(parent);
            h = 31 * h + sx; h = 31 * h + sy; h = 31 * h + sz;
            h = 31 * h + ex; h = 31 * h + ey; h = 31 * h + ez;
            this.hash = h;
        }

        @Override
        public int hashCode() { return hash; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof SubShapeKey k)) return false;
            return parent == k.parent && sx == k.sx && sy == k.sy && sz == k.sz
                    && ex == k.ex && ey == k.ey && ez == k.ez;
        }
    }

    private static final class ArrayShapeKey {
        final DiscreteVoxelShape shape;
        final DoubleList xs, ys, zs;
        final int hash;

        ArrayShapeKey(DiscreteVoxelShape shape, DoubleList xs, DoubleList ys, DoubleList zs) {
            this.shape = shape;
            this.xs = xs; this.ys = ys; this.zs = zs;
            int h = System.identityHashCode(shape);
            h = 31 * h + System.identityHashCode(xs);
            h = 31 * h + System.identityHashCode(ys);
            h = 31 * h + System.identityHashCode(zs);
            this.hash = h;
        }

        @Override
        public int hashCode() { return hash; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ArrayShapeKey k)) return false;
            return shape == k.shape && xs == k.xs && ys == k.ys && zs == k.zs;
        }
    }

    private static final class SliceShapeKey {
        final VoxelShape delegate;
        final Direction.Axis axis;
        final DiscreteVoxelShape shape;
        final int hash;

        SliceShapeKey(VoxelShape delegate, Direction.Axis axis, DiscreteVoxelShape shape) {
            this.delegate = delegate;
            this.axis = axis;
            this.shape = shape;
            int h = System.identityHashCode(delegate);
            h = 31 * h + axis.ordinal();
            h = 31 * h + System.identityHashCode(shape);
            this.hash = h;
        }

        @Override
        public int hashCode() { return hash; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof SliceShapeKey k)) return false;
            return delegate == k.delegate && axis == k.axis && shape == k.shape;
        }
    }

    private static final class ShapeArrayKey {
        final VoxelShape[] shapes;
        final int hash;

        ShapeArrayKey(VoxelShape[] shapes) {
            this.shapes = shapes;
            int h = shapes.length;
            for (VoxelShape s : shapes) {
                h = 31 * h + System.identityHashCode(s);
            }
            this.hash = h;
        }

        @Override
        public int hashCode() { return hash; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ShapeArrayKey k) || shapes.length != k.shapes.length) return false;
            for (int i = 0; i < shapes.length; i++) {
                if (shapes[i] != k.shapes[i]) return false;
            }
            return true;
        }
    }

    private static final class CacheKey {
        final boolean solidRender, propagatesSkylightDown, largeCollision, fullCollision;
        final int lightBlock;
        @Nullable final VoxelShape collision;
        @Nullable final VoxelShape[] occlusion;
        @Nullable final boolean[] sturdy;
        final int hash;

        CacheKey(boolean solidRender, boolean propagatesSkylightDown, int lightBlock,
                 boolean largeCollision, boolean fullCollision,
                 @Nullable VoxelShape collision, @Nullable VoxelShape[] occlusion, @Nullable boolean[] sturdy) {
            this.solidRender = solidRender;
            this.propagatesSkylightDown = propagatesSkylightDown;
            this.lightBlock = lightBlock;
            this.largeCollision = largeCollision;
            this.fullCollision = fullCollision;
            this.collision = collision;
            this.occlusion = occlusion;
            this.sturdy = sturdy;
            int h = (solidRender ? 1 : 0) | (propagatesSkylightDown ? 2 : 0)
                    | (largeCollision ? 4 : 0) | (fullCollision ? 8 : 0) | (lightBlock << 4);
            h = 31 * h + System.identityHashCode(collision);
            h = 31 * h + System.identityHashCode(occlusion);
            h = 31 * h + System.identityHashCode(sturdy);
            this.hash = h;
        }

        @Override
        public int hashCode() { return hash; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof CacheKey k)) return false;
            return solidRender == k.solidRender
                    && propagatesSkylightDown == k.propagatesSkylightDown
                    && lightBlock == k.lightBlock
                    && largeCollision == k.largeCollision
                    && fullCollision == k.fullCollision
                    && collision == k.collision
                    && occlusion == k.occlusion
                    && sturdy == k.sturdy;
        }
    }
}
