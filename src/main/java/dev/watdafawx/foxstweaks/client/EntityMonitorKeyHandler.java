package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

/** Ways into the Entity Monitor: {@link FoxsTweaksKeys#OPEN_ENTITY_MONITOR} and the client command {@code /foxstweaks entities}. */
@EventBusSubscriber(modid = FoxsTweaks.MODID, value = Dist.CLIENT)
public final class EntityMonitorKeyHandler {
    /** A command's screen opens a tick later: the chat screen closes itself right after the command runs. */
    private static boolean pending;

    private EntityMonitorKeyHandler() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();

        if (pending && mc.screen == null) {
            pending = false;
            EntityMonitorScreen.open(null);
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
                .then(Commands.literal("entities").executes(ctx -> {
                    pending = true;
                    return 1;
                })));
    }
}
