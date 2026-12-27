package dev.watdafawx.foxstweaks.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocks;
import dev.watdafawx.foxstweaks.magnet.MagnetHeadBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Draws the turning magnet on top of the still foot, which is an ordinary block model. */
public class MagnetHeadRenderer<T extends MagnetHeadBlockEntity> implements BlockEntityRenderer<T> {
    private static ModelResourceLocation head(boolean lit) {
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID,
                "block/item_collector_head" + (lit ? "" : "_off")));
    }

    @Override
    public void render(T entity, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        BlockState state = entity.getBlockState();
        Minecraft mc = Minecraft.getInstance();
        var model = mc.getModelManager().getModel(head(state.getValue(BlockStateProperties.LIT)));

        pose.pushPose();
        pose.translate(0.5, 0.5, 0.5);
        pose.mulPose(entity.mount());
        pose.mulPose(Axis.YP.rotationDegrees(entity.lastYaw + (entity.yaw - entity.lastYaw) * partialTick));
        pose.translate(-0.5, -0.5, -0.5);
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), buffers.getBuffer(Sheets.cutoutBlockSheet()), state,
                model, 1, 1, 1, light, overlay, ModelData.EMPTY, null);
        pose.popPose();
    }

    @SuppressWarnings("removal")
    @EventBusSubscriber(modid = FoxsTweaks.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Setup {
        @SubscribeEvent
        public static void onRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerBlockEntityRenderer(MagnetBlocks.COLLECTOR.get(), context -> new MagnetHeadRenderer<>());
        }

        @SubscribeEvent
        public static void onModels(ModelEvent.RegisterAdditional event) {
            event.register(head(true));
            event.register(head(false));
        }
    }
}
