package dev.watdafawx.foxstweaks.client.wires;

import dev.watdafawx.foxstweaks.wires.WireNetwork;
import dev.watdafawx.foxstweaks.wires.WireSnapshot;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.IEventBus;

/** The chart's client half: a snapshot opens the screen or refreshes the one that is open. */
public final class WiresClient {
    public static void init(IEventBus modBus) {
        WireNetwork.onSnapshot = WiresClient::receive;
    }

    private static void receive(WireSnapshot snapshot) {
        var mc = Minecraft.getInstance();

        if (mc.screen instanceof WiresScreen screen)
            screen.update(snapshot);
        else if (snapshot.open())
            mc.setScreen(new WiresScreen(snapshot));
    }

    private WiresClient() {
    }
}
