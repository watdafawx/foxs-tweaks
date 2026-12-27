package dev.watdafawx.foxstweaks.wires.node;

import java.util.EnumMap;
import java.util.Map;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.wires.Tier;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Registration and lifecycle wiring for Wire Nodes and the Wire Tool. */
public final class WireNodes {
    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, FoxsTweaks.MODID);
    public static final DeferredRegister.Items ITEMS =
            DeferredRegister.createItems(FoxsTweaks.MODID);

    public static final DeferredHolder<EntityType<?>, EntityType<WireNodeEntity>> WIRE_NODE_ENTITY =
            ENTITIES.register("wire_node", () -> EntityType.Builder.<WireNodeEntity>of(WireNodeEntity::new, MobCategory.MISC)
                    .sized(0.05F, 0.05F)
                    .clientTrackingRange(4)
                    .updateInterval(20)
                    .fireImmune()
                    .noSummon()
                    .build("wire_node"));

    public static final DeferredItem<Item> WIRE_NODE_ITEM = ITEMS.register("wire_node",
            () -> new WireNodeItem(new Item.Properties()));

    public static final DeferredItem<Item> WIRE_TOOL_ITEM = ITEMS.register("wire_tool",
            () -> new WireToolItem(new Item.Properties().stacksTo(1)));

    /** The upgrade items by level. {@link Tier#of} finds them by id. */
    public static final Map<Tier, DeferredItem<Item>> UPGRADES = new EnumMap<>(Tier.class);

    static {
        for (var tier : Tier.UPGRADES)
            UPGRADES.put(tier, ITEMS.register("wire_upgrade_" + tier.lower(), () -> new WireUpgradeItem(tier, new Item.Properties())));
    }

    public static void init(IEventBus modBus) {
        ENTITIES.register(modBus);
        ITEMS.register(modBus);
        modBus.addListener(WireNodes::onCreativeTabs);
        NeoForge.EVENT_BUS.register(WireNodeEvents.class);

        if (FMLEnvironment.dist.isClient())
            dev.watdafawx.foxstweaks.client.wires.node.WireNodeClient.init(modBus);
    }

    private static void onCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(WIRE_TOOL_ITEM.get());
            event.accept(WIRE_NODE_ITEM.get());
            UPGRADES.values().forEach(item -> event.accept(item.get()));
        }
    }

    private WireNodes() {
    }
}
