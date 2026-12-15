package dev.watdafawx.foxstweaks.mem;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.client.gui.screens.TitleScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/**
 * Releases bootstrap-only memory interning pools once startup finishes (first {@link TitleScreen}
 * on clients, or {@link ServerStartedEvent} on dedicated servers).
 */
@EventBusSubscriber(modid = FoxsTweaks.MODID)
public final class MemoryBootstrapLifecycle {
    private MemoryBootstrapLifecycle() {
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        VoxelShapeDedup.releasePools();
    }

    @EventBusSubscriber(modid = FoxsTweaks.MODID, value = Dist.CLIENT)
    public static final class Client {
        private Client() {
        }

        @SubscribeEvent
        public static void onScreenInit(ScreenEvent.Init.Post event) {
            if (event.getScreen() instanceof TitleScreen) {
                VoxelShapeDedup.releasePools();
            }
        }
    }
}
