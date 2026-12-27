package dev.watdafawx.foxstweaks.client.wires.node;

import dev.watdafawx.foxstweaks.wires.node.WireNodes;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Client-only registration for wire node entity rendering. */
public final class WireNodeClient {
    public static void init(IEventBus modBus) {
        modBus.addListener(WireNodeClient::registerRenderers);
    }

    private static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(WireNodes.WIRE_NODE_ENTITY.get(), WireNodeRenderer::new);
    }

    private WireNodeClient() {
    }
}
