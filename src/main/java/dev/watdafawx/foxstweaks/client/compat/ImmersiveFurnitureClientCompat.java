package dev.watdafawx.foxstweaks.client.compat;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.conczin.immersive_furniture.block.BaseFurnitureBlock;
import net.conczin.immersive_furniture.block.entity.FurnitureBlockEntity;
import net.conczin.immersive_furniture.block.entity.FurnitureOffsetHolder;
import net.conczin.immersive_furniture.client.model.CompositeBakedModel;
import net.conczin.immersive_furniture.client.model.DynamicAtlas;
import net.conczin.immersive_furniture.client.model.FurnitureModelBaker;
import net.conczin.immersive_furniture.client.renderer.FurnitureBlockEntityRenderer;
import net.conczin.immersive_furniture.data.FurnitureData;
import net.conczin.immersive_furniture.data.FurnitureDataManager;
import net.conczin.immersive_furniture.data.FurnitureRegistry;
import net.conczin.immersive_furniture.item.FurnitureItem;
import net.conczin.immersive_furniture.item.Items;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Isolated optional client-side renderer and picker catalog for Immersive Furniture blocks inside holograms.
 * Only load this class when {@code ModList.get().isLoaded("immersive_furniture")} is true.
 *
 * <p>Immersive Furniture's chunk model wrapper reads {@code mc.level.getBlockState(pos)} at the chunk position, which
 * is air for a hologram, and {@link FurnitureBlockEntityRenderer} skips the mesh once its hash is in
 * {@link DynamicAtlas#BAKED}. Rendering directly through {@link FurnitureModelBaker} + {@link DynamicAtlas#ENTITY}
 * into the hologram's {@link MultiBufferSource} makes all furniture types (regular, lit, entity/container, multi-block)
 * work in both single-block and structure holograms with full hologram effects (tint, glow, scanlines, etc.).
 */
public final class ImmersiveFurnitureClientCompat {
    public record FurnitureEntry(String hash, String name, String source, ItemStack icon, CompoundTag beData) {
    }

    private ImmersiveFurnitureClientCompat() {
    }

    /**
     * Collects all known Immersive Furniture pieces from the player's inventory, server registry, in-memory cache,
     * and local saved furniture files, deduplicated by content hash and sorted by display name.
     */
    public static List<FurnitureEntry> listFurniture() {
        Map<String, FurnitureEntry> byHash = new LinkedHashMap<>();
        Minecraft mc = Minecraft.getInstance();

        // 1. Player inventory (main + offhand)
        if (mc.player != null) {
            for (ItemStack st : mc.player.getInventory().items)
                addFromStack(byHash, st);
            for (ItemStack st : mc.player.getInventory().offhand)
                addFromStack(byHash, st);
        }

        // 2. Server-registered furniture (every piece placed/known on this world/server)
        try {
            if (FurnitureRegistry.INSTANCE != null && FurnitureRegistry.INSTANCE.identifierToHash != null) {
                for (String hash : FurnitureRegistry.INSTANCE.identifierToHash.values()) {
                    if (hash != null && !byHash.containsKey(hash))
                        addData(byHash, FurnitureDataManager.getData(hash), "World");
                }
            }
        } catch (Throwable ignored) {
        }

        // 3. Already-loaded cache
        try {
            for (FurnitureData data : new ArrayList<>(FurnitureDataManager.DATA.values()))
                addData(byHash, data, "Loaded");
        } catch (Throwable ignored) {
        }

        // 4. Local saved furniture files on this machine
        try {
            for (ResourceLocation rl : FurnitureDataManager.getLocalFiles())
                addData(byHash, FurnitureDataManager.getData(rl), "Local");
        } catch (Throwable ignored) {
        }

        List<FurnitureEntry> out = new ArrayList<>(byHash.values());
        out.sort(Comparator.comparing(e -> e.name().toLowerCase(java.util.Locale.ROOT)));
        return out;
    }

    private static void addFromStack(Map<String, FurnitureEntry> byHash, ItemStack stack) {
        if (!stack.isEmpty() && stack.getItem() instanceof FurnitureItem)
            addData(byHash, FurnitureItem.getData(stack), "Inventory");
    }

    private static void addData(Map<String, FurnitureEntry> byHash, @Nullable FurnitureData data, String source) {
        if (data == null || data.elements == null || data.elements.isEmpty())
            return;
        String hash = data.getHash();
        if (hash == null || hash.isEmpty() || byHash.containsKey(hash))
            return;
        String name = (data.name != null && !data.name.isBlank()) ? data.name : "Furniture";
        ItemStack icon = new ItemStack(Items.FURNITURE);
        FurnitureItem.setData(icon, data);
        CompoundTag beData = dev.watdafawx.foxstweaks.compat.ImmersiveFurnitureCompat.encodeFurnitureTag(data);
        byHash.put(hash, new FurnitureEntry(hash, name, source, icon, beData));
    }

    public static boolean isFurniture(BlockState state) {
        return state.getBlock() instanceof BaseFurnitureBlock;
    }

    private static final Map<Integer, FurnitureData> TAG_DATA_CACHE = new LinkedHashMap<>(32, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, FurnitureData> eldest) {
            return size() > 64;
        }
    };

    @Nullable
    private static FurnitureData resolveData(BlockState state, @Nullable BlockEntity be, @Nullable CompoundTag dataTag) {
        if (!(state.getBlock() instanceof BaseFurnitureBlock block))
            return null;
        Minecraft mc = Minecraft.getInstance();
        FurnitureData data = null;
        if (be instanceof FurnitureBlockEntity fbe)
            data = fbe.getData();
        if (data == null && dataTag != null && dataTag.contains(FurnitureBlockEntity.FURNITURE_HASH)) {
            String tagHash = dataTag.getString(FurnitureBlockEntity.FURNITURE_HASH);
            if (!tagHash.isEmpty()) {
                data = FurnitureDataManager.getCachedData(tagHash);
                if (data == null)
                    data = FurnitureDataManager.getData(tagHash);
            }
        }
        if (data == null && dataTag != null && dataTag.contains(FurnitureBlockEntity.FURNITURE)) {
            int key = dataTag.hashCode();
            data = TAG_DATA_CACHE.get(key);
            if (data == null) {
                try {
                    data = new FurnitureData(dataTag.getCompound(FurnitureBlockEntity.FURNITURE));
                    TAG_DATA_CACHE.put(key, data);
                } catch (Throwable ignored) {
                }
            }
        }
        if (data == null && mc.level != null)
            data = block.getData(state, mc.level, BlockPos.ZERO);
        return data;
    }

    /**
     * Exact mesh bounds of an Immersive Furniture piece in block-corner space (matching the pose passed to
     * {@link #render}), including its {@code FACING} rotation and sub-block offset. Returns {@code null} when
     * the furniture data is not loaded yet.
     */
    @Nullable
    public static float[] blockBounds(BlockState state, @Nullable BlockEntity be, @Nullable CompoundTag dataTag) {
        FurnitureData data = resolveData(state, be, dataTag);
        if (data == null)
            return null;
        AABB mb = data.meshBoundingBox();
        if (mb == null)
            return null;
        float x0 = (float) (mb.minX / 16.0), y0 = (float) (mb.minY / 16.0), z0 = (float) (mb.minZ / 16.0);
        float x1 = (float) (mb.maxX / 16.0), y1 = (float) (mb.maxY / 16.0), z1 = (float) (mb.maxZ / 16.0);

        float ox = 0.0F, oy = 0.0F, oz = 0.0F;
        if (be instanceof FurnitureOffsetHolder h) {
            ox = h.getSubOffsetX() / 16.0F - 0.5F;
            oy = h.getSubOffsetY() / 16.0F - 0.5F;
            oz = h.getSubOffsetZ() / 16.0F - 0.5F;
        } else if (dataTag != null && dataTag.contains("SubOffsetX")) {
            ox = dataTag.getInt("SubOffsetX") / 16.0F - 0.5F;
            oy = dataTag.getInt("SubOffsetY") / 16.0F - 0.5F;
            oz = dataTag.getInt("SubOffsetZ") / 16.0F - 0.5F;
        }

        Matrix4f m = new Matrix4f();
        if (ox != 0.0F || oy != 0.0F || oz != 0.0F)
            m.translate(ox, oy, oz);
        if (state.hasProperty(BaseFurnitureBlock.FACING)) {
            Direction facing = state.getValue(BaseFurnitureBlock.FACING);
            float yRot = -facing.getOpposite().toYRot();
            m.translate(0.5F, 0.5F, 0.5F);
            m.rotate(Axis.YP.rotationDegrees(yRot));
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

    public static boolean render(BlockState state, @Nullable BlockEntity be, @Nullable CompoundTag dataTag,
                                 PoseStack pose, MultiBufferSource out, int light) {
        if (!(state.getBlock() instanceof BaseFurnitureBlock))
            return false;

        Minecraft mc = Minecraft.getInstance();
        FurnitureData data = resolveData(state, be, dataTag);
        if (data == null)
            return true; // Still fetching from server; suppress blank fallback model.

        int active = state.hasProperty(BaseFurnitureBlock.ACTIVE) && state.getValue(BaseFurnitureBlock.ACTIVE) ? 1 : 0;

        float ox = 0.0F, oy = 0.0F, oz = 0.0F;
        if (be instanceof FurnitureOffsetHolder h) {
            ox = h.getSubOffsetX() / 16.0F - 0.5F;
            oy = h.getSubOffsetY() / 16.0F - 0.5F;
            oz = h.getSubOffsetZ() / 16.0F - 0.5F;
        } else if (dataTag != null && dataTag.contains("SubOffsetX")) {
            ox = dataTag.getInt("SubOffsetX") / 16.0F - 0.5F;
            oy = dataTag.getInt("SubOffsetY") / 16.0F - 0.5F;
            oz = dataTag.getInt("SubOffsetZ") / 16.0F - 0.5F;
        }

        pose.pushPose();
        if (ox != 0.0F || oy != 0.0F || oz != 0.0F)
            pose.translate(ox, oy, oz);

        if (state.hasProperty(BaseFurnitureBlock.FACING)) {
            Direction facing = state.getValue(BaseFurnitureBlock.FACING);
            float yRot = -facing.getOpposite().toYRot();
            pose.translate(0.5F, 0.5F, 0.5F);
            pose.mulPose(Axis.YP.rotationDegrees(yRot));
            pose.translate(-0.5F, -0.5F, -0.5F);
        }

        // Always use DynamicAtlas.ENTITY (DynamicAtlas.BAKED is blitted into the block atlas and never uploaded
        // as a standalone entityCutout texture, so binding BAKED renders completely invisible).
        String hash = data.getHash();
        DynamicAtlas atlas = DynamicAtlas.ENTITY;
        CompositeBakedModel model;
        try {
            model = FurnitureModelBaker.getModel(data, hash, atlas, 0, active, false);
        } catch (RuntimeException ignored) {
            // Immersive Furniture's background baker shares a non-threadsafe RandomSource; retry next frame.
            pose.popPose();
            return true;
        }
        atlas.uploadIfDirty();
        if (model != null) {
            FurnitureBlockEntityRenderer.renderFurniture(
                    state, pose, out, light, OverlayTexture.NO_OVERLAY, model, atlas);
        }

        if (be instanceof FurnitureBlockEntity fbe && mc.level != null
                && FurnitureBlockEntityRenderer.hasItems(fbe, data, active)) {
            FurnitureBlockEntityRenderer.drawItems(
                    mc.getItemRenderer(), mc.level, fbe, active, pose, out, light, OverlayTexture.NO_OVERLAY, data);
        }
        pose.popPose();
        return true;
    }
}
