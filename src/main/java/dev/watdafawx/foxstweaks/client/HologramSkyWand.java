package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.FoxsTweaksItems;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramLens;
import dev.watdafawx.foxstweaks.hologram.HologramSkyMask;
import dev.watdafawx.foxstweaks.hologram.HologramSkybox;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.function.Consumer;

/** Temporarily routes wand clicks to the opening being edited. */
@EventBusSubscriber(modid = FoxsTweaks.MODID, value = Dist.CLIENT)
final class HologramSkyWand {
    private static final int SIZE = HologramSkyMask.SIZE;
    private static Edit edit;

    private static final class Edit {
        HologramSpec spec;
        HologramLayer layer;
        int index;
        boolean brush;
        ClientLevel level;
        Screen screen;
        Consumer<HologramLayer> apply;
        BlockHitResult first;
        Matrix4f inverse;
        BitSet mask;
        int lastX = -1, lastY;
        int lastAction;
    }

    static void begin(Screen screen, HologramSpec spec, int index, boolean brush, Consumer<HologramLayer> apply) {
        Minecraft mc = Minecraft.getInstance();
        if (!holdsWand(mc)) {
            tell("Hold the Hologram Wand in your main hand.");
            return;
        }
        HologramLayer layer = spec.layers().get(index);
        if (spec.attach() != null || spec.contraption() != null || spec.path() != null || spec.timeline() != null
                || !layer.effects().isEmpty() || !layer.groupId().isEmpty()
                || layer.spin() != 0 || layer.hover() != 0) {
            tell("Use world editing on a stationary, ungrouped Opening.");
            return;
        }
        Edit next = new Edit();
        next.spec = spec;
        next.layer = layer;
        next.index = index;
        next.brush = brush;
        next.level = mc.level;
        next.screen = screen;
        next.apply = apply;
        if (brush) {
            next.inverse = spec.rootMatrix().mul(HologramSpec.layerMatrix(layer)).invert();
            next.mask = HologramSkyMask.decode(layer.props().get(HologramSkyMask.KEY));
            if (next.mask == null)
                next.mask = new BitSet(SIZE * SIZE);
        }
        edit = next;
        HologramCamera.end();
        HologramClient.setPreviewAnchored(false);
        mc.setScreen(null);
        tell(brush ? "Hold left to paint, right to erase. Shift + left click applies the mask."
                : "Click the first corner on the wall or ceiling. Shift + left click cancels.");
    }

    @SubscribeEvent
    public static void interact(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        Edit current = edit;
        if (current == null || mc.screen != null || !holdsWand(mc))
            return;
        event.setCanceled(true);
        event.setSwingHand(false);
        if (event.isAttack() && (Screen.hasShiftDown() || mc.player.isShiftKeyDown())) {
            finish(current.brush ? masked(current) : null);
        } else if (current.brush && (event.isAttack() || event.isUseItem())) {
            brush(current, mc, event.isAttack() ? 1 : -1);
        } else if (event.isAttack() && mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            if (current.first == null) {
                current.first = hit;
                tell("Now click the opposite corner on the same surface.");
            } else {
                HologramLayer fitted = HologramSkybox.fitOpening(current.spec, current.layer, current.first, hit);
                if (fitted == null)
                    tell("Choose a second corner on the same plane, within the opening's size and offset limits.");
                else
                    finish(fitted);
            }
        }
    }

    @SubscribeEvent
    public static void blockAttack(PlayerInteractEvent.LeftClickBlock event) {
        if (edit != null && event.getLevel().isClientSide() && holdsWand(Minecraft.getInstance()))
            event.setCanceled(true);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Edit current = edit;
        if (current == null)
            return;
        if (mc.level != current.level || mc.player == null) {
            edit = null;
            return;
        }
        if (!holdsWand(mc) || mc.screen != null) {
            finish(null);
            return;
        }
        if (!current.brush)
            return;
        if (mc.options.keyAttack.isDown() && !mc.player.isShiftKeyDown())
            brush(current, mc, 1);
        else if (mc.options.keyUse.isDown())
            brush(current, mc, -1);
        else
            current.lastX = -1;
    }

    private static void brush(Edit current, Minecraft mc, int action) {
        Vec3 eye = mc.player.getEyePosition();
        Vec3 looking = mc.player.getLookAngle();
        Vector3f from = current.inverse.transformPosition(new Vector3f((float) eye.x, (float) eye.y, (float) eye.z));
        Vector3f direction = current.inverse.transformDirection(new Vector3f((float) looking.x, (float) looking.y, (float) looking.z));
        float t = -from.z / direction.z;
        float x = (from.x + direction.x * t) / HologramSkybox.WIDTH.read(current.layer.props()) + 0.5F;
        float y = 0.5F - (from.y + direction.y * t - 0.5F) / HologramSkybox.HEIGHT.read(current.layer.props());
        if (!Float.isFinite(t) || t <= 0 || t > 128 || x < 0 || x >= 1 || y < 0 || y >= 1) {
            current.lastX = -1;
            return;
        }
        int col = (int) (x * SIZE), row = (int) (y * SIZE);
        if (current.lastX == col && current.lastY == row && current.lastAction == action)
            return;
        if (current.lastX < 0 || current.lastAction != action) {
            current.lastX = col;
            current.lastY = row;
        }
        int steps = Math.max(1, Math.max(Math.abs(col - current.lastX), Math.abs(row - current.lastY)));
        for (int step = 0; step <= steps; step++) {
            int px = current.lastX + (col - current.lastX) * step / steps;
            int py = current.lastY + (row - current.lastY) * step / steps;
            for (int j = Math.max(0, py - 2); j <= Math.min(SIZE - 1, py + 2); j++)
                for (int i = Math.max(0, px - 2); i <= Math.min(SIZE - 1, px + 2); i++)
                    if ((i - px) * (i - px) + (j - py) * (j - py) <= 4)
                        current.mask.set(j * SIZE + i, action > 0);
        }
        current.lastX = col;
        current.lastY = row;
        current.lastAction = action;
        var layers = new ArrayList<>(current.spec.layers());
        layers.set(current.index, masked(current));
        HologramClient.setPreview(current.spec.withLayers(layers));
    }

    private static HologramLayer masked(Edit current) {
        var props = new HashMap<>(current.layer.props());
        props.put(HologramSkyMask.KEY, HologramSkyMask.encode(current.mask));
        return current.layer.withProps(props);
    }

    private static void finish(HologramLayer layer) {
        Edit current = edit;
        edit = null;
        HologramClient.setPreview(current.spec);
        if (layer != null)
            current.apply.accept(layer);
        Minecraft mc = Minecraft.getInstance();
        mc.options.keyAttack.setDown(false);
        mc.options.keyUse.setDown(false);
        mc.setScreen(current.screen);
    }

    private static boolean holdsWand(Minecraft mc) {
        return mc.player != null && mc.player.getMainHandItem().is(FoxsTweaksItems.HOLOGRAM_WAND.get());
    }

    private static void tell(String message) {
        var player = Minecraft.getInstance().player;
        if (player != null)
            player.displayClientMessage(Component.literal(message), true);
    }

    private HologramSkyWand() {
    }
}
