package dev.watdafawx.foxstweaks.spawnward;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * The Rain Shield: a block that stops rain and snow (and, if you choose, lightning) over a box you set in its screen
 * (see {@code docs/agents/rain-shield.md}). It shares the Spawn Ward's saved data, screen and payloads, and needs no other mod.
 *
 * <p>This is also where the shared plumbing is wired up: the payloads and the area outline serve the Spawn Ward as well, and
 * the Spawn Ward only exists with TorchMaster, so they cannot hang off {@link SpawnWard#init}.
 */
public final class RainShield {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(FoxsTweaks.MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(FoxsTweaks.MODID);

    public static final DeferredBlock<RainShieldBlock> BLOCK = BLOCKS.register("rain_shield", RainShieldBlock::new);
    public static final DeferredItem<Item> ITEM = ITEMS.register("rain_shield",
            () -> new BlockItem(BLOCK.get(), new Item.Properties()));

    private RainShield() {
    }

    public static void init(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        modBus.addListener(SpawnWardNetwork::register);
        modBus.addListener(RainShield::onCreativeTabs);
        NeoForge.EVENT_BUS.register(RainShieldSync.class);
        if (FMLEnvironment.dist.isClient()) {
            dev.watdafawx.foxstweaks.client.SpawnWardOutline.init(modBus);
            dev.watdafawx.foxstweaks.client.RainShieldClient.init();
        }
    }

    private static void onCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS)
            event.accept(ITEM.get());
    }
}
