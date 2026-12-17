package dev.watdafawx.foxstweaks.spawnward;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * The Spawn Ward: one block that is a Mega Torch, a Dread Lamp or both, over a box you choose in its screen
 * (see {@code docs/agents/spawn-ward.md}).
 *
 * <p>Only registered when TorchMaster is installed ({@link FoxsTweaks}): the ward answers with TorchMaster's own species
 * lists. It imports no TorchMaster class, so that is a plain "is the mod there" gate.
 */
public final class SpawnWard {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(FoxsTweaks.MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(FoxsTweaks.MODID);

    public static final DeferredBlock<SpawnWardBlock> BLOCK = BLOCKS.register("spawn_ward", SpawnWardBlock::new);
    public static final DeferredItem<Item> ITEM = ITEMS.register("spawn_ward",
            () -> new BlockItem(BLOCK.get(), new Item.Properties()));

    private SpawnWard() {
    }

    public static void init(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        modBus.addListener(SpawnWardNetwork::register);
        modBus.addListener(SpawnWard::onCreativeTabs);
        SpawnWardEvents.init(NeoForge.EVENT_BUS);
        if (net.neoforged.fml.loading.FMLEnvironment.dist.isClient())
            dev.watdafawx.foxstweaks.client.SpawnWardOutline.init(modBus);
    }

    private static void onCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS)
            event.accept(ITEM.get());
    }
}
