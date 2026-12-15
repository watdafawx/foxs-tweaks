package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.perf.ClientPerfTracker;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.List;

/**
 * The "Move Performance Overlay" key: while the Tab performance cards are on screen it cycles their placement
 * preset on the spot, and anywhere else it opens {@link PerfOverlayScreen} for dragging.
 *
 * <p>Cycling covers "move it while I'm looking at it"; the screen covers placing it against a specific HUD
 * element, where a real cursor is needed (Minecraft hides the cursor while no screen is open, so dragging on
 * the HUD itself is not possible).
 */
@EventBusSubscriber(modid = FoxsTweaks.MODID, value = Dist.CLIENT)
public final class PerfOverlayMover {
    private static final List<String> PLACEMENTS = List.of(
            "bottomCenter", "flank", "topLeft", "topCenter", "topRight", "bottomLeft", "bottomRight");

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();

        while (FoxsTweaksKeys.MOVE_PERF_OVERLAY.consumeClick()) {
            if (mc.player == null)
                continue;

            if (ClientPerfTracker.isTabOverlayVisible() && mc.screen == null) {
                cyclePlacement();
            } else if (mc.screen == null) {
                mc.setScreen(new PerfOverlayScreen(null));
            }
        }
    }

    /**
     * On the spot: next preset, offsets cleared so the preset actually lands where it says. Public so the dev
     * check can drive exactly what the key does.
     */
    public static void cyclePlacement() {
        String current = Config.perfOverlayPlacement();
        int index = PLACEMENTS.indexOf(current);
        String next = PLACEMENTS.get((index + 1) % PLACEMENTS.size());
        Config.setPerfOverlayPosition(next, 0, 0);
        dev.watdafawx.foxstweaks.perf.PerfOverlayRenderer.notifyPlacementChanged(next);
    }

    /**
     * Steps the independent Tab overlay GUI scale up/down ({@code 1..4}). When currently linked to the
     * game ({@code 0}), starts from the game's active GUI scale so {@code -} shrinks and {@code +} grows.
     */
    public static void stepScale(int delta) {
        Minecraft mc = Minecraft.getInstance();
        int cur = Config.perfOverlayGuiScale();
        int base = cur > 0 ? cur : (int) Math.round(mc.getWindow().getGuiScale());
        int next = Math.max(1, Math.min(4, base + delta));
        Config.setPerfOverlayGuiScale(next);
        dev.watdafawx.foxstweaks.perf.PerfOverlayRenderer.notifyScaleChanged(next);
    }

    /** Resets the Tab overlay GUI scale back to {@code 0} (linked to the game's GUI scale). */
    public static void resetScale() {
        Config.setPerfOverlayGuiScale(0);
        dev.watdafawx.foxstweaks.perf.PerfOverlayRenderer.notifyScaleChanged(0);
    }

    private PerfOverlayMover() {
    }
}
