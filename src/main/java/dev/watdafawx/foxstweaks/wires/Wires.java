package dev.watdafawx.foxstweaks.wires;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;

/** Fox's wiring: nodes on blocks, joined by wires drawn on a chart. See docs/agents/wires.md. */
public final class Wires {
    public static void init(IEventBus modBus) {
        modBus.addListener(WireNetwork::register);
        WireHub.init();
        WireHand.init();
        WireUndo.init();
        WireView.init();
        modBus.addListener((net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent event) -> event.enqueueWork(dev.watdafawx.foxstweaks.wires.me.MeLink::register));
        dev.watdafawx.foxstweaks.wires.me.WireOrders.init();
        dev.watdafawx.foxstweaks.wires.node.WireNodes.init(modBus);
        var bench = !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.wireBench");

        if (bench)
            dev.watdafawx.foxstweaks.dev.WireBench.before(modBus);

        dev.watdafawx.foxstweaks.wires.engine.WireEngine.init();

        if (bench)
            dev.watdafawx.foxstweaks.dev.WireBench.after();

        // After it: it forgets the statuses when a graph changes.
        dev.watdafawx.foxstweaks.wires.engine.WireSignals.init();

        // Its classes name those of Industrial Foregoing Souls.
        if (Kind.SOUL.available())
            dev.watdafawx.foxstweaks.wires.engine.WireSouls.init();

        if (FMLEnvironment.dist.isClient())
            dev.watdafawx.foxstweaks.client.wires.WiresClient.init(modBus);

        if (!FMLEnvironment.production && Boolean.getBoolean("foxstweaks.wiresCheck"))
            dev.watdafawx.foxstweaks.dev.WiresCheck.install();

        if (!FMLEnvironment.production && Boolean.getBoolean("foxstweaks.wireSlotsCheck"))
            dev.watdafawx.foxstweaks.dev.WireSlotsCheck.install();

        if (!FMLEnvironment.production && Boolean.getBoolean("foxstweaks.wireMachinesCheck"))
            dev.watdafawx.foxstweaks.dev.WireMachinesCheck.install();

        if (!FMLEnvironment.production && Boolean.getBoolean("foxstweaks.wireSoulsCheck"))
            dev.watdafawx.foxstweaks.dev.WireSoulsCheck.install();

        if (!FMLEnvironment.production && Boolean.getBoolean("foxstweaks.wiresMeCheck"))
            dev.watdafawx.foxstweaks.dev.WireMeCheck.install();

        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.wiresShot"))
            dev.watdafawx.foxstweaks.client.dev.WiresShot.install();

        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.wireSlotsShot"))
            dev.watdafawx.foxstweaks.client.dev.WireSlotsShot.install();

        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.wireWorldShot"))
            dev.watdafawx.foxstweaks.client.dev.WireWorldShot.install();

        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.wireLinesShot"))
            dev.watdafawx.foxstweaks.client.dev.WireLinesShot.install();

        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.wireSoulsShot"))
            dev.watdafawx.foxstweaks.client.dev.WireSoulsShot.install();

        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.wiresMeShot"))
            dev.watdafawx.foxstweaks.client.dev.WiresMeShot.install();

        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.wiresGuest"))
            dev.watdafawx.foxstweaks.client.dev.WiresGuest.install();
    }

    private Wires() {
    }
}
