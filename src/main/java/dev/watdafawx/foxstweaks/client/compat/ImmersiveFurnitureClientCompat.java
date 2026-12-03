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
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;

/**
 * Isolated optional client-side renderer for Immersive Furniture blocks inside holograms.
 * Only load this class when {@code ModList.get().isLoaded("immersive_furniture")} is true.
 *
 * <p>Immersive Furniture's chunk model wrapper reads {@code mc.level.getBlockState(pos)} at the chunk position, which
 * is air for a hologram, and {@link FurnitureBlockEntityRenderer} skips the mesh once its hash is in
 * {@link DynamicAtlas#BAKED}. Rendering directly through {@link FurnitureModelBaker} + {@link DynamicAtlas#ENTITY}
 * into the hologram's {@link MultiBufferSource} makes all furniture types (regular, lit, entity/container, multi-block)
 * work in both single-block and structure holograms with full hologram effects (tint, glow, scanlines, etc.).
 */
public final class ImmersiveFurnitureClientCompat {
    private ImmersiveFurnitureClientCompat() {
    }

    public static boolean isFurniture(BlockState state) {
        return state.getBlock() instanceof BaseFurnitureBlock;
    }

    public static boolean render(BlockState state, @Nullable BlockEntity be, @Nullable CompoundTag dataTag,
                                 PoseStack pose, MultiBufferSource out, int light) {
        if (!(state.getBlock() instanceof BaseFurnitureBlock block))
            return false;

        Minecraft mc = Minecraft.getInstance();
        FurnitureData data = null;
        if (be instanceof FurnitureBlockEntity fbe)
            data = fbe.getData();
        if (data == null && mc.level != null)
            data = block.getData(state, mc.level, BlockPos.ZERO);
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

        String hash = data.getHash();
        DynamicAtlas atlas = DynamicAtlas.BAKED.knownFurniture.containsKey(hash)
                ? DynamicAtlas.BAKED
                : DynamicAtlas.ENTITY;
        CompositeBakedModel model;
        try {
            model = FurnitureModelBaker.getModel(data, hash, atlas, 0, active, false);
        } catch (RuntimeException ignored) {
            // Immersive Furniture's background baker shares a non-threadsafe RandomSource; retry next frame.
            pose.popPose();
            return true;
        }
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
