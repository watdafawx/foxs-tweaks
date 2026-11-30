package dev.watdafawx.foxstweaks.client.terraform;

import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.terraform.ExactBiomes;
import dev.watdafawx.foxstweaks.terraform.FlattenWandConfig;
import dev.watdafawx.foxstweaks.terraform.FlattenWandItem;
import dev.watdafawx.foxstweaks.terraform.TerraformNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Client entry point for the Biome Changer and Terrain Flattener tools. */
public final class TerraformClient {
    public static void init() {
        NeoForge.EVENT_BUS.addListener((RenderLevelStageEvent e) -> {
            if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
                // Iris/Sodium post this stage from inside the shadow-map pass too; a preview drawn there casts a shadow.
                if (dev.watdafawx.foxstweaks.client.compat.IrisShadowPass.active()) return;
                TerraformPreviewRenderer.render(e.getPoseStack(), e.getCamera());
            }
        });
        NeoForge.EVENT_BUS.addListener(TerraformClient::onMouseScroll);
        NeoForge.EVENT_BUS.addListener(TerraformClient::onRenderGui);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> {
            ExactBiomes.clearClient();
            TerraformPreviewRenderer.clearCache();
            MapPreviewBridge.clear();
        });
    }

    public static void openBiomeScreen(InteractionHand hand, ItemStack stack) {
        Minecraft.getInstance().setScreen(new BiomeWandScreen(hand, stack));
    }

    public static void openFlattenScreen(InteractionHand hand, ItemStack stack) {
        Minecraft.getInstance().setScreen(new FlattenWandScreen(hand, stack));
    }

    /**
     * Shift+Scroll resizes Terrain Flattener brush radius on the fly; Alt+Scroll nudges Custom Target Y.
     */
    private static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) return;

        boolean shift = Screen.hasShiftDown();
        boolean alt = Screen.hasAltDown();
        if (!shift && !alt) return;

        InteractionHand hand = null;
        ItemStack stack = mc.player.getMainHandItem();
        if (stack.getItem() instanceof FlattenWandItem) {
            hand = InteractionHand.MAIN_HAND;
        } else {
            stack = mc.player.getOffhandItem();
            if (stack.getItem() instanceof FlattenWandItem) {
                hand = InteractionHand.OFF_HAND;
            }
        }
        if (hand == null) return;

        int delta = event.getScrollDeltaY() > 0 ? 1 : (event.getScrollDeltaY() < 0 ? -1 : 0);
        if (delta == 0) return;

        FlattenWandConfig cfg = FlattenWandItem.getConfig(stack);
        FlattenWandConfig updated = null;
        if (shift && cfg.mode() == FlattenWandConfig.Mode.BRUSH) {
            int maxR = Math.max(8, ServerConfig.flattenWandMaxRadius());
            int step = Screen.hasControlDown() ? 4 : 1;
            int nextR = Mth.clamp(cfg.radius() + delta * step, 4, maxR);
            if (nextR != cfg.radius()) {
                updated = cfg.withRadius(nextR);
            }
        } else if (alt) {
            int baseY = cfg.targetYMode() == FlattenWandConfig.TargetYMode.CUSTOM
                    ? cfg.customY()
                    : currentAimY(mc, cfg);
            int nextY = Mth.clamp(baseY + delta, -60, 315);
            updated = cfg.withTargetYMode(FlattenWandConfig.TargetYMode.CUSTOM).withCustomY(nextY);
        }

        if (updated != null) {
            FlattenWandItem.setConfig(stack, updated);
            PacketDistributor.sendToServer(
                    new TerraformNetwork.UpdateFlattenWandPayload(hand == InteractionHand.MAIN_HAND, updated, false));
            event.setCanceled(true);
        } else if (shift && cfg.mode() == FlattenWandConfig.Mode.BRUSH) {
            event.setCanceled(true);
        }
    }

    private static int currentAimY(Minecraft mc, FlattenWandConfig cfg) {
        if (mc.hitResult instanceof BlockHitResult bhr && bhr.getType() == HitResult.Type.BLOCK) {
            return bhr.getBlockPos().getY();
        }
        if (cfg.pos1().isPresent()) {
            return cfg.pos1().get().getY();
        }
        return mc.player != null ? mc.player.blockPosition().getY() - 1 : 64;
    }

    /** Compact in-world HUD pill above the hotbar while holding the Terrain Flattener. */
    private static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || mc.options.hideGui) return;

        ItemStack stack = mc.player.getMainHandItem();
        if (!(stack.getItem() instanceof FlattenWandItem)) {
            stack = mc.player.getOffhandItem();
            if (!(stack.getItem() instanceof FlattenWandItem)) return;
        }

        FlattenWandConfig cfg = FlattenWandItem.getConfig(stack);
        GuiGraphics g = event.getGuiGraphics();
        Font font = mc.font;

        String modeText = cfg.mode() == FlattenWandConfig.Mode.BRUSH
                ? "Brush r=" + cfg.radius() + (cfg.instantStamp() ? " (Stamp)" : " (Preview)")
                : (cfg.hasSelection() ? "Box Ready" : (cfg.pos1().isPresent() ? "Box: Pick Pos 2" : "Box: Pick Pos 1"));

        String yText = switch (cfg.targetYMode()) {
            case CLICKED -> "Y: Aimed";
            case AVERAGE -> "Y: Avg";
            case CUSTOM -> "Y=" + cfg.customY();
        };

        String presetName = null;
        for (FlattenWandConfig.Preset p : FlattenWandConfig.Preset.values()) {
            if (p.matches(cfg)) {
                presetName = p.label;
                break;
            }
        }
        String shapeText = presetName != null
                ? presetName
                : (Math.round(cfg.flatness() * 100) + "% flat / " + Math.round(cfg.smoothness() * 100) + "% smooth");

        String line1 = modeText + "  ·  " + yText + "  ·  " + shapeText;
        String line2 = cfg.mode() == FlattenWandConfig.Mode.BRUSH
                ? (cfg.instantStamp()
                ? "RClick stamp  ·  Shift+Scroll radius  ·  Alt+Scroll Y  ·  Shift+RClick menu"
                : "RClick center  ·  RClick air apply  ·  Shift+Scroll radius  ·  Shift+RClick menu")
                : "RClick corners  ·  RClick air apply  ·  Alt+Scroll Y  ·  Shift+RClick menu";

        int w = Math.max(font.width(line1), font.width(line2)) + 16;
        int h = 24;
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        int x = (sw - w) / 2;
        int y = sh - 94;

        g.fill(x, y, x + w, y + h, 0xCC12161F);
        g.renderOutline(x, y, w, h, 0xFF3E4B63);
        g.drawCenteredString(font, line1, sw / 2, y + 3, 0xFFF3C669);
        g.drawCenteredString(font, line2, sw / 2, y + 13, 0xFF9AA8BC);
    }

    /**
     * Clears biome color caches and marks synced chunks + 1-chunk neighbor border dirty so grass,
     * foliage, water, and sky tint update immediately at 1x1x1 borders.
     */
    public static void onExactBiomesSynced(List<ExactBiomes.ChunkPacketData> updates) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || updates.isEmpty()) return;

        level.clearTintCaches();
        int minSec = level.getMinSection();
        int maxSec = level.getMaxSection();

        Set<Long> dirtyChunks = new HashSet<>(updates.size() * 4);
        for (ExactBiomes.ChunkPacketData u : updates) {
            ChunkPos cp = new ChunkPos(u.chunkPos());
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    dirtyChunks.add(ChunkPos.asLong(cp.x + dx, cp.z + dz));
                }
            }
        }
        for (long key : dirtyChunks) {
            ChunkPos cp = new ChunkPos(key);
            if (!level.hasChunk(cp.x, cp.z)) continue;
            for (int sy = minSec; sy < maxSec; sy++) {
                mc.levelRenderer.setSectionDirty(cp.x, sy, cp.z);
            }
        }
    }

    private TerraformClient() {
    }
}
