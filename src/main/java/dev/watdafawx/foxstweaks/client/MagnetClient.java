package dev.watdafawx.foxstweaks.client;

import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.FoxsTweaksItems;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import dev.watdafawx.foxstweaks.magnet.MagnetZones;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Client side of the item magnet: the hotkey, the server's answers, the "off" model and the zone outlines. */
@EventBusSubscriber(modid = FoxsTweaks.MODID, value = Dist.CLIENT)
public final class MagnetClient {
    private static List<MagnetZones.Zone> zones = List.of();
    static boolean showOutlines;

    private MagnetClient() {
    }

    /** For client/dev/MagnetCheck. */
    public static void devShowOutlines(boolean show) {
        showOutlines = show;
    }

    public static void receive(MagnetNetwork.State state) {
        Minecraft mc = Minecraft.getInstance();
        zones = state.zones();

        if (state.open())
            mc.setScreen(new MagnetScreen(state));
        else if (mc.screen instanceof MagnetScreen screen)
            screen.update(state);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();

        while (FoxsTweaksKeys.MAGNET.consumeClick()) {
            if (mc.player != null && mc.getConnection() != null && mc.getConnection().hasChannel(MagnetNetwork.Key.TYPE))
                PacketDistributor.sendToServer(new MagnetNetwork.Key(Screen.hasShiftDown()));
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        zones = List.of();
        showOutlines = false;
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();

        if (!showOutlines || mc.level == null || event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS)
            return;

        Vec3 camera = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());

        pose.pushPose();
        pose.translate(-camera.x, -camera.y, -camera.z);

        for (MagnetZones.Zone zone : zones) {
            if (mc.level.dimension() != zone.dimension())
                continue;

            LevelRenderer.renderLineBox(pose, lines,
                    zone.min().getX(), zone.min().getY(), zone.min().getZ(),
                    zone.max().getX() + 1, zone.max().getY() + 1, zone.max().getZ() + 1,
                    1.0F, zone.everyone() ? 0.6F : 0.25F, 0.25F, 1.0F);
        }

        pose.popPose();
        buffers.endBatch(RenderType.lines());
    }

    @SuppressWarnings("removal")
    @EventBusSubscriber(modid = FoxsTweaks.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Setup {
        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> ItemProperties.register(FoxsTweaksItems.ITEM_MAGNET.get(),
                    ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "off"),
                    (stack, level, entity, seed) -> {
                        var settings = stack.get(FoxsTweaksComponents.MAGNET.get());
                        return settings != null && !settings.flags().enabled() ? 1.0F : 0.0F;
                    }));
        }
    }
}
