package dev.watdafawx.foxstweaks.compat;

import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramStates;
import net.conczin.immersive_furniture.block.BaseFurnitureBlock;
import net.conczin.immersive_furniture.block.Blocks;
import net.conczin.immersive_furniture.block.FurnitureProxyBlock;
import net.conczin.immersive_furniture.block.entity.FurnitureBlockEntity;
import net.conczin.immersive_furniture.data.FurnitureData;
import net.conczin.immersive_furniture.data.FurnitureDataManager;
import net.conczin.immersive_furniture.item.FurnitureItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Isolated optional integration for Immersive Furniture (common/server side).
 * Only load this class when {@code ModList.get().isLoaded("immersive_furniture")} is true.
 */
public final class ImmersiveFurnitureCompat {
    public record PlacedFurniture(BlockState state, CompoundTag beData, @Nullable String name) {
    }

    private ImmersiveFurnitureCompat() {
    }

    /**
     * Multi-block Immersive Furniture places invisible {@link FurnitureProxyBlock} cells around the real base block.
     * Clicking any proxy cell with the Hologram Wand resolves back to the base furniture block so the hologram
     * captures the actual piece instead of an empty proxy.
     */
    public static BlockPos resolveBasePos(Level level, BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof FurnitureProxyBlock proxy) {
            BlockPos base = proxy.getBasePos(state, pos);
            if (base != null && level.isLoaded(base))
                return base;
        }
        return pos;
    }

    /** Human-readable furniture name (e.g. "lil' train [Red]") for Grab mode / labels, or null if not furniture. */
    @Nullable
    public static String displayName(Level level, BlockPos pos, BlockState state) {
        BlockPos base = resolveBasePos(level, pos, state);
        BlockState baseState = base.equals(pos) ? state : level.getBlockState(base);
        if (baseState.getBlock() instanceof BaseFurnitureBlock bfb) {
            FurnitureData data = bfb.getData(baseState, level, base);
            if (data != null && data.name != null && !data.name.isBlank())
                return data.name;
        }
        return null;
    }

    /**
     * Extracts an offhand {@link FurnitureItem}'s {@link FurnitureData} into an entity-backed furniture state + BE tag
     * so holding any custom Immersive Furniture item in offhand + RClicking with the Wand projects the exact piece.
     */
    @Nullable
    public static PlacedFurniture fromItem(ItemStack stack, Player player) {
        if (!(stack.getItem() instanceof FurnitureItem))
            return null;
        FurnitureData data = FurnitureItem.getData(stack);
        if (data == null)
            return null;
        BlockState state = Blocks.FURNITURE_ENTITY.defaultBlockState()
                .setValue(BaseFurnitureBlock.FACING, player.getDirection().getOpposite());
        CompoundTag beData = encodeFurnitureTag(data);
        String name = data.name != null && !data.name.isBlank() ? data.name : null;
        return new PlacedFurniture(state, beData, name);
    }

    /**
     * Builds a compact BE tag for a {@link FurnitureData}. Detailed furniture pieces (with baked textures or many
     * elements) easily exceed {@code Holograms.MAX_DATA_BYTES} (64 KB), which would make {@code HologramLayer} drop
     * the tag silently. Storing {@code FurnitureHash} (~40 bytes) lets Immersive Furniture resolve the full piece from
     * its own hash store/server sync while staying well under the cap.
     */
    public static CompoundTag encodeFurnitureTag(FurnitureData data) {
        CompoundTag beData = new CompoundTag();
        String hash = data.getHash();
        if (hash != null && !hash.isEmpty()) {
            try {
                FurnitureDataManager.saveHashData(data);
            } catch (Throwable ignored) {
            }
            beData.putString(FurnitureBlockEntity.FURNITURE_HASH, hash);
        }
        CompoundTag full = data.toTag();
        if (full.sizeInBytes() < 48 * 1024)
            beData.put(FurnitureBlockEntity.FURNITURE, full);
        return beData;
    }

    private static final Map<Integer, FurnitureData> TAG_DATA_CACHE = new LinkedHashMap<>(32, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, FurnitureData> eldest) {
            return size() > 64;
        }
    };

    /** Resolves {@link FurnitureData} from a hologram layer's BE tag (common/server-safe). */
    @Nullable
    public static FurnitureData resolveData(@Nullable CompoundTag dataTag) {
        if (dataTag == null)
            return null;
        if (dataTag.contains(FurnitureBlockEntity.FURNITURE_HASH)) {
            String tagHash = dataTag.getString(FurnitureBlockEntity.FURNITURE_HASH);
            if (!tagHash.isEmpty()) {
                FurnitureData data = FurnitureDataManager.getCachedData(tagHash);
                if (data == null)
                    data = FurnitureDataManager.getData(tagHash);
                if (data != null)
                    return data;
            }
        }
        if (dataTag.contains(FurnitureBlockEntity.FURNITURE)) {
            int key = dataTag.hashCode();
            synchronized (TAG_DATA_CACHE) {
                FurnitureData cached = TAG_DATA_CACHE.get(key);
                if (cached != null)
                    return cached;
            }
            try {
                FurnitureData parsed = new FurnitureData(dataTag.getCompound(FurnitureBlockEntity.FURNITURE));
                synchronized (TAG_DATA_CACHE) {
                    TAG_DATA_CACHE.put(key, parsed);
                }
                return parsed;
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /**
     * Exact mesh bounds of {@code data} in block-corner space, applying {@code FACING} rotation and sub-block offset
     * {@code (ox, oy, oz)}. Common/server-safe so client rendering, Creator gizmos and server wand picking agree.
     */
    @Nullable
    public static float[] computeBlockBounds(BlockState state, @Nullable FurnitureData data,
                                             float ox, float oy, float oz) {
        if (data == null)
            return null;
        AABB mb = data.meshBoundingBox();
        if (mb == null)
            return null;
        float x0 = (float) (mb.minX / 16.0), y0 = (float) (mb.minY / 16.0), z0 = (float) (mb.minZ / 16.0);
        float x1 = (float) (mb.maxX / 16.0), y1 = (float) (mb.maxY / 16.0), z1 = (float) (mb.maxZ / 16.0);

        Matrix4f m = new Matrix4f();
        if (ox != 0.0F || oy != 0.0F || oz != 0.0F)
            m.translate(ox, oy, oz);
        if (state.hasProperty(BaseFurnitureBlock.FACING)) {
            Direction facing = state.getValue(BaseFurnitureBlock.FACING);
            float yRot = -facing.getOpposite().toYRot();
            m.translate(0.5F, 0.5F, 0.5F);
            m.rotateY(yRot * Mth.DEG_TO_RAD);
            m.translate(-0.5F, -0.5F, -0.5F);
        }

        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        Vector3f p = new Vector3f();
        for (int ix = 0; ix < 2; ix++) {
            float x = ix == 0 ? x0 : x1;
            for (int iy = 0; iy < 2; iy++) {
                float y = iy == 0 ? y0 : y1;
                for (int iz = 0; iz < 2; iz++) {
                    float z = iz == 0 ? z0 : z1;
                    m.transformPosition(p.set(x, y, z));
                    if (p.x < minX) minX = p.x;
                    if (p.y < minY) minY = p.y;
                    if (p.z < minZ) minZ = p.z;
                    if (p.x > maxX) maxX = p.x;
                    if (p.y > maxY) maxY = p.y;
                    if (p.z > maxZ) maxZ = p.z;
                }
            }
        }
        if (!Float.isFinite(minX + minY + minZ + maxX + maxY + maxZ))
            return null;
        if (maxX - minX < 1.0E-4F) maxX = minX + 0.01F;
        if (maxY - minY < 1.0E-4F) maxY = minY + 0.01F;
        if (maxZ - minZ < 1.0E-4F) maxZ = minZ + 0.01F;
        return new float[] { minX, minY, minZ, maxX, maxY, maxZ };
    }

    /** Layer-local bounds {@code [minX, minY, minZ, maxX, maxY, maxZ]} for a furniture BLOCK layer, or null. */
    @Nullable
    public static float[] layerLocalBounds(HologramLayer layer) {
        BlockState state = HologramStates.resolve(layer.id(), layer.props());
        if (state == null || !(state.getBlock() instanceof BaseFurnitureBlock))
            return null;
        CompoundTag dataTag = layer.data();
        FurnitureData data = resolveData(dataTag);
        if (data == null)
            return null;
        float ox = 0.0F, oy = 0.0F, oz = 0.0F;
        if (dataTag != null && dataTag.contains("SubOffsetX")) {
            ox = dataTag.getInt("SubOffsetX") / 16.0F - 0.5F;
            oy = dataTag.getInt("SubOffsetY") / 16.0F - 0.5F;
            oz = dataTag.getInt("SubOffsetZ") / 16.0F - 0.5F;
        }
        float[] fb = computeBlockBounds(state, data, ox, oy, oz);
        if (fb == null)
            return null;
        return new float[] { fb[0] - 0.5F, fb[1], fb[2] - 0.5F, fb[3] - 0.5F, fb[4], fb[5] - 0.5F };
    }
}
