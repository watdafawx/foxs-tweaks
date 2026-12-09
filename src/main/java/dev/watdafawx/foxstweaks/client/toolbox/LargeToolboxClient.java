package dev.watdafawx.foxstweaks.client.toolbox;

import com.mojang.blaze3d.platform.InputConstants;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.client.FoxsTweaksKeys;
import dev.watdafawx.foxstweaks.toolbox.LargeToolbox;
import dev.watdafawx.foxstweaks.toolbox.LargeToolboxBlockEntity;
import dev.watdafawx.foxstweaks.toolbox.LargeToolboxHandler;
import dev.watdafawx.foxstweaks.toolbox.LargeToolboxLinks;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client side of the Large Toolbox: the screen, the hold-to-open equip wheel, and the hotbar markers.
 * Wired from {@link LargeToolbox#init}, so it only exists when the block does.
 */
public final class LargeToolboxClient {
    /** Opens the equip wheel for the nearest Large Toolbox; hold it, point at a compartment, let go. Unbound by default. */
    public static final KeyMapping WHEEL = new KeyMapping(
            "key." + FoxsTweaks.MODID + ".large_toolbox_wheel",
            InputConstants.Type.KEYSYM,
            InputConstants.UNKNOWN.getValue(),
            FoxsTweaksKeys.CATEGORY);

    private static final int MARKER_IN_RANGE = 0xFFE4B763;
    private static final int MARKER_OUT_OF_RANGE = 0xFF8B8B8B;

    private LargeToolboxClient() {
    }

    public static void init(IEventBus modBus) {
        modBus.addListener((RegisterMenuScreensEvent e) -> e.register(LargeToolbox.MENU.get(), LargeToolboxScreen::new));
        modBus.addListener((RegisterKeyMappingsEvent e) -> e.register(WHEEL));
        modBus.addListener((net.neoforged.neoforge.client.event.EntityRenderersEvent.RegisterRenderers e) ->
                e.registerBlockEntityRenderer(LargeToolbox.BLOCK_ENTITY.get(), LargeToolboxRenderer::new));
        modBus.addListener((net.neoforged.neoforge.client.event.ModelEvent.RegisterAdditional e) -> {
            for (var color : net.minecraft.world.item.DyeColor.values()) {
                e.register(LargeToolboxRenderer.lid(color));
                e.register(LargeToolboxRenderer.drawer(color));
            }
        });
        modBus.addListener((RegisterGuiLayersEvent e) -> e.registerAbove(VanillaGuiLayers.HOTBAR,
                ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "toolbox_links"), LargeToolboxClient::renderMarkers));
        NeoForge.EVENT_BUS.addListener(LargeToolboxClient::onClientTick);
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        while (WHEEL.consumeClick()) {
            LocalPlayer player = mc.player;
            if (player == null || mc.screen != null || player.isSpectator())
                continue;
            LargeToolboxBlockEntity box = nearest(player);
            if (box == null)
                player.displayClientMessage(Component.translatable("foxstweaks.toolbox.none_nearby"), true);
            else
                mc.setScreen(new LargeToolboxWheel(box));
        }
    }

    /** The closest Large Toolbox within reach, from the loaded chunks around the player. */
    static LargeToolboxBlockEntity nearest(LocalPlayer player) {
        var level = player.level();
        int reach = (int) Math.ceil(LargeToolboxHandler.RANGE);
        ChunkPos min = new ChunkPos((player.blockPosition().getX() - reach) >> 4, (player.blockPosition().getZ() - reach) >> 4);
        ChunkPos max = new ChunkPos((player.blockPosition().getX() + reach) >> 4, (player.blockPosition().getZ() + reach) >> 4);

        LargeToolboxBlockEntity best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int cx = min.x; cx <= max.x; cx++) {
            for (int cz = min.z; cz <= max.z; cz++) {
                if (!(level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false) instanceof LevelChunk chunk))
                    continue;
                for (var be : chunk.getBlockEntities().values()) {
                    if (!(be instanceof LargeToolboxBlockEntity box) || !LargeToolboxHandler.inRange(player, box.getBlockPos()))
                        continue;
                    double d = player.distanceToSqr(box.getBlockPos().getX() + 0.5, box.getBlockPos().getY(), box.getBlockPos().getZ() + 0.5);
                    if (d < bestDistance) {
                        bestDistance = d;
                        best = box;
                    }
                }
            }
        }
        return best;
    }

    /** A gold frame around each hotbar slot tied to a compartment, grey while its box is out of reach. */
    private static void renderMarkers(GuiGraphics g, net.minecraft.client.DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.options.hideGui || !player.hasData(LargeToolbox.LINKS))
            return;
        LargeToolboxLinks links = player.getData(LargeToolbox.LINKS);
        if (links.isEmpty())
            return;

        int left = g.guiWidth() / 2 - 90;
        int top = g.guiHeight() - 19;
        for (var link : links.links()) {
            boolean reachable = link.dimension().equals(player.level().dimension()) && LargeToolboxHandler.inRange(player, link.pos());
            g.renderOutline(left + link.hotbar() * 20 - 1, top - 1, 18, 18, reachable ? MARKER_IN_RANGE : MARKER_OUT_OF_RANGE);
        }
    }
}
