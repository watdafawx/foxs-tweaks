package dev.watdafawx.foxstweaks.client.toolbox;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.toolbox.LargeToolboxBlock;
import dev.watdafawx.foxstweaks.toolbox.LargeToolboxBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Draws the Large Toolbox's lid and its two drawers, which move as the box is opened. The body is the block's ordinary
 * model. Same pivot points and amounts as Create's {@code ToolboxRenderer}, so it opens the way Create's toolbox does.
 */
public class LargeToolboxRenderer implements BlockEntityRenderer<LargeToolboxBlockEntity> {
    public static final ModelResourceLocation LID = standalone("block/large_toolbox_lid");
    public static final ModelResourceLocation DRAWER = standalone("block/large_toolbox_drawer");

    public LargeToolboxRenderer(BlockEntityRendererProvider.Context context) {
    }

    private static ModelResourceLocation standalone(String path) {
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, path));
    }

    @Override
    public void render(LargeToolboxBlockEntity box, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        BlockState state = box.getBlockState();
        if (!(state.getBlock() instanceof LargeToolboxBlock))
            return;
        Direction facing = state.getValue(HorizontalDirectionalBlock.FACING).getOpposite();
        float lid = box.lid(partialTick);
        float drawers = box.drawers(partialTick);

        var models = Minecraft.getInstance().getModelManager();
        VertexConsumer consumer = buffers.getBuffer(RenderType.cutoutMipped());

        pose.pushPose();
        center(pose, facing);
        pose.translate(0, 6 / 16f, 12 / 16f);
        pose.mulPose(Axis.XP.rotationDegrees(135 * lid));
        pose.translate(0, -6 / 16f, -12 / 16f);
        draw(pose, consumer, state, models.getModel(LID), light, overlay);
        pose.popPose();

        for (int offset = 0; offset <= 1; offset++) {
            pose.pushPose();
            center(pose, facing);
            pose.translate(0, offset / 8f, -drawers * .175f * (2 - offset));
            draw(pose, consumer, state, models.getModel(DRAWER), light, overlay);
            pose.popPose();
        }
    }

    /** Rotates about the block's centre, then returns to the block's corner, like Create's {@code center().rotateY().uncenter()}. */
    private static void center(PoseStack pose, Direction facing) {
        pose.translate(.5, .5, .5);
        pose.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()));
        pose.translate(-.5, -.5, -.5);
    }

    static void draw(PoseStack pose, VertexConsumer consumer, BlockState state, BakedModel model, int light, int overlay) {
        Minecraft.getInstance().getBlockRenderer().getModelRenderer()
                .renderModel(pose.last(), consumer, state, model, 1f, 1f, 1f, light, overlay);
    }

    @Override
    public int getViewDistance() {
        return 48;
    }
}
