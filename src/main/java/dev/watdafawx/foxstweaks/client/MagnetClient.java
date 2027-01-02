package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.FoxsTweaksItems;
import dev.watdafawx.foxstweaks.client.compat.FtbSidebarHide;
import dev.watdafawx.foxstweaks.client.compat.MagnetTrashSlot;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocker;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocks;
import dev.watdafawx.foxstweaks.magnet.MagnetMenu;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import dev.watdafawx.foxstweaks.magnet.MagnetZones;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Client side of the item magnet: the hotkey, the server's answers, the "off" model and the zone outlines. */
@EventBusSubscriber(modid = FoxsTweaks.MODID, value = Dist.CLIENT)
public final class MagnetClient {
    private static List<MagnetZones.Zone> zones = List.of();
    static boolean showOutlines;
    /** Magnet blockers whose field stays drawn after their screen closes. */
    static final Map<GlobalPos, MagnetBlocker> pinned = new HashMap<>();

    private MagnetClient() {
    }

    /** For client/dev/MagnetCheck. */
    public static void devShowOutlines(boolean show) {
        showOutlines = show;
    }

    public static void devPin(MagnetBlocker blocker) {
        pinned.put(blocker.at(), blocker);
    }

    /** What the server says anew while the window is open; it opens by its menu. */
    public static void receive(MagnetNetwork.State state) {
        zones(state.zones());
        if (Minecraft.getInstance().screen instanceof MagnetScreen screen)
            screen.update(state);
    }

    static void zones(List<MagnetZones.Zone> known) {
        zones = known;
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
        pinned.clear();
        MagnetWindow.forget();
    }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();

        if (mc.level == null || event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS)
            return;

        // The area being set: in its screen, or by the two corners being marked.
        MagnetBlocker marking = MagnetBlockerPicker.preview();
        MagnetBlocker editing = marking != null ? marking
                : mc.screen instanceof MagnetarScreen screen ? screen.settings() : null;

        // The zones too, while their tab is open or one is being marked.
        MagnetZones.Zone marked = MagnetBlockerPicker.zonePreview();
        List<MagnetZones.Zone> outlined = new ArrayList<>(showOutlines || mc.screen instanceof MagnetScreen magnet && magnet.showsZones()
                ? zones : List.of());
        // The one being made, shaped, or pointed at in the menu gets faces too.
        MagnetZones.Zone picked = marked != null ? marked : ZoneAdjuster.zone() != null ? ZoneAdjuster.zone()
                : mc.screen instanceof MagnetScreen magnet ? magnet.picked() : null;
        if (picked != null && mc.level.dimension() == picked.dimension())
            outlined.add(picked);
        else
            picked = null;

        if (outlined.isEmpty() && pinned.isEmpty() && editing == null)
            return;

        Vec3 camera = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();

        pose.pushPose();
        pose.translate(-camera.x, -camera.y, -camera.z);

        List<MagnetBlocker> fields = new ArrayList<>(pinned.values());
        if (editing != null) {
            fields.removeIf(d -> d.at().equals(editing.at()));
            fields.add(editing);
        }
        fields.removeIf(d -> !shown(mc, d));

        // Faces first, then edges: the buffer source holds one of these two render types at a time.
        VertexConsumer faces = buffers.getBuffer(RenderType.debugQuads());
        for (MagnetBlocker d : fields)
            surface(d, (p, q, r, t) -> quad(pose, faces, d, p, q, r, t));
        if (picked != null) {
            // A little larger, so faces that touch the ground do not flicker.
            AABB box = ZoneAdjuster.box(picked).inflate(0.01);
            float green = picked.everyone() ? 0.65F : 0.9F, blue = picked.everyone() ? 0.3F : 1.0F, red = picked.everyone() ? 1.0F : 0.2F;
            for (Direction side : Direction.values())
                face(pose, faces, box, side, red, green, blue, ZoneAdjuster.zone() != null && side == ZoneAdjuster.side() ? 0.32F : 0.1F);
        }
        buffers.endBatch(RenderType.debugQuads());

        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        for (MagnetBlocker d : fields)
            wire(pose, lines, d);

        for (MagnetZones.Zone zone : outlined) {
            if (mc.level.dimension() != zone.dimension())
                continue;

            LevelRenderer.renderLineBox(pose, lines,
                    zone.min().getX(), zone.min().getY(), zone.min().getZ(),
                    zone.max().getX() + 1, zone.max().getY() + 1, zone.max().getZ() + 1,
                    zone.everyone() ? 1.0F : 0.2F, zone.everyone() ? 0.65F : 0.9F, zone.everyone() ? 0.3F : 1.0F, 1.0F);
        }

        pose.popPose();
        buffers.endBatch(RenderType.lines());
    }

    /** Whether a blocker's field is drawn here; a pin whose block is gone is dropped. */
    private static boolean shown(Minecraft mc, MagnetBlocker d) {
        if (mc.level.dimension() != d.at().dimension())
            return false;

        var block = mc.level.getBlockState(d.at().pos());
        if (block.is(MagnetBlocks.ITEM_COLLECTOR.get()))
            return true;

        if (mc.level.isLoaded(d.at().pos()))
            pinned.remove(d.at());
        return false;
    }

    private interface Quad {
        void add(Vec3 a, Vec3 b, Vec3 c, Vec3 d);
    }

    /** The faces of a field: the box, or the elliptic cylinder or ellipsoid that fills it. */
    private static void surface(MagnetBlocker d, Quad quad) {
        AABB box = d.bounds();

        if (d.shape() == MagnetBlocker.Shape.BOX) {
            Vec3[] v = new Vec3[8];
            for (int i = 0; i < 8; i++)
                v[i] = new Vec3((i & 1) == 0 ? box.minX : box.maxX, (i & 2) == 0 ? box.minY : box.maxY, (i & 4) == 0 ? box.minZ : box.maxZ);

            quad.add(v[0], v[1], v[3], v[2]);
            quad.add(v[4], v[5], v[7], v[6]);
            quad.add(v[0], v[1], v[5], v[4]);
            quad.add(v[2], v[3], v[7], v[6]);
            quad.add(v[0], v[2], v[6], v[4]);
            quad.add(v[1], v[3], v[7], v[5]);
            return;
        }

        boolean sphere = d.shape() == MagnetBlocker.Shape.SPHERE;
        int rows = sphere ? 16 : 1;

        for (int row = 0; row < rows; row++) {
            for (int i = 0; i < 32; i++)
                quad.add(point(box, sphere, rows, row, i), point(box, sphere, rows, row, i + 1),
                        point(box, sphere, rows, row + 1, i + 1), point(box, sphere, rows, row + 1, i));
        }

        if (sphere)
            return;

        for (int row = 0; row <= 1; row++) {
            Vec3 mid = new Vec3(box.getCenter().x, row == 0 ? box.minY : box.maxY, box.getCenter().z);
            for (int i = 0; i < 32; i++)
                quad.add(mid, mid, point(box, false, 1, row, i), point(box, false, 1, row, i + 1));
        }
    }

    /** A point of a round field: {@code row} of {@code rows} from the bottom, {@code step} of 32 around. */
    private static Vec3 point(AABB box, boolean sphere, int rows, int row, int step) {
        Vec3 mid = box.getCenter();
        double up = (double) row / rows;
        double latitude = (up - 0.5) * Math.PI;
        double width = sphere ? Math.cos(latitude) : 1;
        double y = sphere ? mid.y + Math.sin(latitude) * box.getYsize() / 2 : box.minY + up * box.getYsize();
        double angle = step * Math.PI / 16;

        return new Vec3(mid.x + Math.cos(angle) * width * box.getXsize() / 2, y, mid.z + Math.sin(angle) * width * box.getZsize() / 2);
    }

    private static float[] colour(MagnetBlocker d) {
        return d.active() ? new float[] {0.2F, 0.9F, 1.0F} : new float[] {0.6F, 0.6F, 0.6F};
    }

    private static void face(PoseStack pose, VertexConsumer faces, AABB b, Direction side, float red, float green, float blue, float alpha) {
        double at = switch (side) {
            case DOWN -> b.minY;
            case UP -> b.maxY;
            case NORTH -> b.minZ;
            case SOUTH -> b.maxZ;
            case WEST -> b.minX;
            case EAST -> b.maxX;
        };
        Vec3[] corners = switch (side.getAxis()) {
            case X -> new Vec3[] {new Vec3(at, b.minY, b.minZ), new Vec3(at, b.maxY, b.minZ), new Vec3(at, b.maxY, b.maxZ), new Vec3(at, b.minY, b.maxZ)};
            case Y -> new Vec3[] {new Vec3(b.minX, at, b.minZ), new Vec3(b.maxX, at, b.minZ), new Vec3(b.maxX, at, b.maxZ), new Vec3(b.minX, at, b.maxZ)};
            case Z -> new Vec3[] {new Vec3(b.minX, b.minY, at), new Vec3(b.maxX, b.minY, at), new Vec3(b.maxX, b.maxY, at), new Vec3(b.minX, b.maxY, at)};
        };
        for (Vec3 v : corners)
            faces.addVertex(pose.last(), (float) v.x, (float) v.y, (float) v.z).setColor(red, green, blue, alpha);
    }

    private static void quad(PoseStack pose, VertexConsumer faces, MagnetBlocker d, Vec3... corners) {
        float[] c = colour(d);
        for (Vec3 v : corners)
            faces.addVertex(pose.last(), (float) v.x, (float) v.y, (float) v.z).setColor(c[0], c[1], c[2], 0.1F);
    }

    /** The field's edges, the block picked out, and a line to the field's middle when it has been moved. */
    private static void wire(PoseStack pose, VertexConsumer lines, MagnetBlocker d) {
        float[] c = colour(d);
        AABB box = d.bounds();
        boolean sphere = d.shape() == MagnetBlocker.Shape.SPHERE;

        if (d.shape() == MagnetBlocker.Shape.BOX) {
            LevelRenderer.renderLineBox(pose, lines, box, c[0], c[1], c[2], 1.0F);
        } else {
            int rows = sphere ? 8 : 2;

            for (int row = 0; row <= rows; row++)
                for (int i = 0; i < 32; i++)
                    line(pose, lines, point(box, sphere, rows, row, i), point(box, sphere, rows, row, i + 1), c);

            for (int row = 0; row < (sphere ? 16 : 1); row++)
                for (int i = 0; i < 32; i += 4)
                    line(pose, lines, point(box, sphere, sphere ? 16 : 1, row, i), point(box, sphere, sphere ? 16 : 1, row + 1, i), c);
        }

        float[] copper = {1.0F, 0.6F, 0.3F};
        LevelRenderer.renderLineBox(pose, lines, new AABB(d.at().pos()).inflate(0.01), copper[0], copper[1], copper[2], 1.0F);

        if (!d.offset().equals(Vec3i.ZERO))
            line(pose, lines, d.at().pos().getCenter(), box.getCenter(), copper);
    }

    private static void line(PoseStack pose, VertexConsumer lines, Vec3 from, Vec3 to, float[] c) {
        if (from.distanceToSqr(to) < 1.0E-6)
            return;

        var normal = to.subtract(from).normalize().toVector3f();
        var last = pose.last();
        for (Vec3 v : new Vec3[] {from, to})
            lines.addVertex(last, (float) v.x, (float) v.y, (float) v.z).setColor(c[0], c[1], c[2], 1.0F)
                    .setNormal(last, normal.x, normal.y, normal.z);
    }

    @SuppressWarnings("removal")
    @EventBusSubscriber(modid = FoxsTweaks.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Setup {
        @SubscribeEvent
        public static void onScreens(RegisterMenuScreensEvent event) {
            event.register(MagnetMenu.MAGNET.get(), MagnetScreen::new);
            event.register(MagnetMenu.MAGNETAR.get(), MagnetarScreen::new);
        }

        @SubscribeEvent
        public static void onClientSetup(FMLClientSetupEvent event) {
            if (ModList.get().isLoaded("trashslot"))
                event.enqueueWork(MagnetTrashSlot::register);
            if (ModList.get().isLoaded("ftblibrary"))
                event.enqueueWork(FtbSidebarHide::magnetWindows);
            event.enqueueWork(() -> ItemProperties.register(FoxsTweaksItems.ITEM_MAGNET.get(),
                    ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "off"),
                    (stack, level, entity, seed) -> {
                        var settings = stack.get(FoxsTweaksComponents.MAGNET.get());
                        return settings != null && !settings.flags().enabled() ? 1.0F : 0.0F;
                    }));
        }
    }
}
