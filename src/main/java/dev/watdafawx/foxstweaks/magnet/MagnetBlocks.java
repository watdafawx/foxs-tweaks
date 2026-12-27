package dev.watdafawx.foxstweaks.magnet;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class MagnetBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(FoxsTweaks.MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(FoxsTweaks.MODID);

    public static final DeferredBlock<MagnetBlockerBlock> MAGNET_BLOCKER = BLOCKS.register("magnet_blocker", MagnetBlockerBlock::new);
    public static final DeferredItem<Item> MAGNET_BLOCKER_ITEM = ITEMS.register("magnet_blocker",
            () -> new HintItem(MAGNET_BLOCKER.get(), "foxstweaks.magnet_blocker.item"));

    public static final DeferredBlock<ItemCollectorBlock> ITEM_COLLECTOR = BLOCKS.register("item_collector", ItemCollectorBlock::new);
    public static final DeferredItem<Item> ITEM_COLLECTOR_ITEM = ITEMS.register("item_collector",
            () -> new HintItem(ITEM_COLLECTOR.get(), "foxstweaks.magnetar.item"));

    public static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, FoxsTweaks.MODID);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MagnetHeadBlockEntity>> HEAD =
            ENTITIES.register("magnet_blocker", () -> BlockEntityType.Builder
                    .of(MagnetHeadBlockEntity::new, MAGNET_BLOCKER.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ItemCollectorBlockEntity>> COLLECTOR =
            ENTITIES.register("item_collector", () -> BlockEntityType.Builder
                    .of(ItemCollectorBlockEntity::new, ITEM_COLLECTOR.get()).build(null));

    private MagnetBlocks() {
    }

    public static void init(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        ENTITIES.register(modBus);
        if (net.neoforged.fml.ModList.get().isLoaded("ae2"))
            modBus.addListener(CollectorAe2::capabilities);
        modBus.addListener((net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent event) ->
                event.registerBlockEntity(net.neoforged.neoforge.capabilities.Capabilities.FluidHandler.BLOCK, COLLECTOR.get(),
                        (be, side) -> be.xp().tank));
        modBus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS)
                event.accept(ITEM_COLLECTOR_ITEM.get());
        });
    }
}
