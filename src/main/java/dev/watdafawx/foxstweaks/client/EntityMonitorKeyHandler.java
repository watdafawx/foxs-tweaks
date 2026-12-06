package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

/**
 * Ways into the Tick Monitor: {@link FoxsTweaksKeys#OPEN_ENTITY_MONITOR} and client commands
 * {@code /foxstweaks ticks} (and the backwards-compatible alias {@code /foxstweaks entities}), plus {@code clear}
 * subcommands to dismiss active highlights.
 */
@EventBusSubscriber(modid = FoxsTweaks.MODID, value = Dist.CLIENT)
public final class EntityMonitorKeyHandler {
    /** A command's screen opens a tick later: the chat screen closes itself right after the command runs. */
    private static int pendingTab = -2;

    private EntityMonitorKeyHandler() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();

        if (pendingTab != -2 && mc.screen == null) {
            int tab = pendingTab;
            pendingTab = -2;
            EntityMonitorScreen.open(null, tab);
        }

        // Dev runs only: a marker file in the game dir opens the screen (a headless-driven client cannot press the key).
        if (!net.neoforged.fml.loading.FMLEnvironment.production && mc.player != null && mc.screen == null && mc.player.tickCount % 20 == 0) {
            java.nio.file.Path marker = mc.gameDirectory.toPath().resolve("foxstweaks-open-entity-monitor");

            try {
                if (java.nio.file.Files.deleteIfExists(marker))
                    EntityMonitorScreen.open(null);
            } catch (java.io.IOException ignored) {
            }
        }

        while (FoxsTweaksKeys.OPEN_ENTITY_MONITOR.consumeClick()) {
            if (mc.player != null && mc.screen == null)
                EntityMonitorScreen.open(null);
        }
    }

    @SubscribeEvent
    public static void onRegisterClientCommands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal(FoxsTweaks.MODID)
                .then(Commands.literal("entities")
                        .executes(ctx -> {
                            pendingTab = EntityMonitorScreen.TAB_ENTITIES;
                            return 1;
                        })
                        .then(Commands.literal("clear").executes(ctx -> {
                            TickMonitorHighlight.clear();
                            return 1;
                        })))
                .then(Commands.literal("ticks")
                        .executes(ctx -> {
                            pendingTab = -1;
                            return 1;
                        })
                        .then(Commands.literal("clear").executes(ctx -> {
                            TickMonitorHighlight.clear();
                            return 1;
                        }))));
    }
}
