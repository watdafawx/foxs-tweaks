package dev.watdafawx.foxstweaks.magnet;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class MagnetBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(FoxsTweaks.MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(FoxsTweaks.MODID);

    public static final DeferredBlock<DegausserBlock> DEGAUSSER = BLOCKS.register("degausser", DegausserBlock::new);
    public static final DeferredItem<Item> DEGAUSSER_ITEM = ITEMS.register("degausser",
            () -> new BlockItem(DEGAUSSER.get(), new Item.Properties()));

    private MagnetBlocks() {
    }

    public static void init(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        modBus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS)
                event.accept(DEGAUSSER_ITEM.get());
        });
    }
}
