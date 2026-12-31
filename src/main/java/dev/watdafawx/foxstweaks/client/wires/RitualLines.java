package dev.watdafawx.foxstweaks.client.wires;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.client.compat.IrisShadowPass;
import dev.watdafawx.foxstweaks.ritual.RitualShow;
import dev.watdafawx.foxstweaks.wires.Kind;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * A ritual our pattern provider support is running, shown with the wires' own pen: gold lines from the provider to the altar and each
 * pedestal, and those blocks blinking. When it is over the lines run back to the provider once. No Wire Tool needed.
 */
public final class RitualLines {
    /** In milliseconds: without word for that long it is gone; the way back lasts that long. */
    private static final long QUIET = 1_500, HOME = 1_200;
    private static final int GOLD = 0xFFFFCA45;
    /** How strong the lines are: a hint that the altar is ours at work, not a light show. */
    private static final float SOFT = 0.45F;

    private static final class Show {
        final long born = Util.getMillis();
        long heard = born;
        boolean done;
        RitualShow ritual;
        final List<WirePen.Link> links = new ArrayList<>();
    }

    private static final Map<BlockPos, Show> shows = new HashMap<>();
    private static WirePen pen;

    static {
        NeoForge.EVENT_BUS.addListener(RitualLines::render);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> shows.clear());
    }

    private RitualLines() {
    }

    public static void receive(RitualShow ritual) {
        var show = shows.get(ritual.machine());

        // Another one on the same machine starts anew.
        if (show == null || show.done && !ritual.done() || !show.ritual.places().equals(ritual.places()) && !ritual.done()) {
            show = new Show();
            shows.put(ritual.machine(), show);
            show.ritual = ritual;
            link(show, false);
        }

        show.heard = Util.getMillis();

        if (ritual.done() && !show.done) {
            show.done = true;
            link(show, true);
        }
    }

    /** Up out of the provider and down into each block; the other way round on the way home. */
    private static void link(Show show, boolean home) {
        show.links.clear();
        var from = top(show.ritual.provider());
        var up = new Vec3(0, 1, 0);

        for (var pos : show.ritual.places()) {
            var to = top(pos);

            if (to.distanceToSqr(from) < 0.3)
                continue;

            var curve = home ? WireCurve.of(to, up, from, up, 0) : WireCurve.of(from, up, to, up, 0);
            var link = new WirePen.Link(curve, Kind.ITEM, GOLD, pos.hashCode(), false);
            link.mood = WirePen.Mood.MOVING;
            show.links.add(link);
        }
    }

    private static Vec3 top(BlockPos pos) {
        var box = box(pos);
        return new Vec3((box.minX + box.maxX) / 2, box.maxY, (box.minZ + box.maxZ) / 2);
    }

    private static AABB box(BlockPos pos) {
        var level = Minecraft.getInstance().level;
        var shape = level.getBlockState(pos).getShape(level, pos);
        return shape.isEmpty() ? new AABB(pos) : shape.bounds().move(pos);
    }

    private static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || IrisShadowPass.active())
            return;

        var now = Util.getMillis();
        shows.values().removeIf(show -> now - show.heard > (show.done ? HOME : QUIET));
        var mc = Minecraft.getInstance();

        if (shows.isEmpty() || mc.level == null || !ClientConfig.RITUAL_EFFECTS.get()) {
            if (pen != null) {
                pen.free();
                pen = null;
            }

            return;
        }

        if (pen == null)
            pen = new WirePen();

        var time = now / 1000.0;
        pen.begin(event.getPoseStack().last().pose(), event.getProjectionMatrix(), event.getCamera(), time, true, 0.16F, SOFT);

        for (var show : shows.values())
            for (var link : show.links) {
                link.glow = link.motion = true;
                link.alpha = SOFT;
                link.age = (now - (show.done ? show.heard : show.born)) / 1000.0;
                pen.ready(link);
            }

        var blink = 0.3F + 0.2F * Mth.sin((float) (time * 3));

        for (var show : shows.values()) {
            show.links.forEach(pen::glow);
            var strength = show.done ? 0.5F * (1 - (now - show.heard) / (float) HOME) : blink;

            if (strength <= 0.01F)
                continue;

            // The outline alone: the wires' burst of light is too much on ten blocks at once.
            for (var pos : show.ritual.places())
                pen.frame(box(pos), GOLD, strength);

            pen.frame(box(show.ritual.provider()), GOLD, strength);
        }

        pen.finish();
    }
}
