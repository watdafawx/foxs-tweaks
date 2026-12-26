package dev.watdafawx.foxstweaks.raven;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.ServerConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Registry and entry point of the Bookshelf of the Raven (see {@code docs/agents/raven-shelf.md}).
 *
 * <p><b>Only touch this class behind {@code ModList.isLoaded("apothic_enchanting")}</b> ({@link FoxsTweaks}):
 * {@link RavenShelfBlock} implements an Apothic Enchanting interface and cannot be loaded without it.
 */
public final class RavenShelf {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(FoxsTweaks.MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(FoxsTweaks.MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, FoxsTweaks.MODID);
    public static final DeferredRegister<DataComponentType<?>> COMPONENTS = DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, FoxsTweaks.MODID);

    /** Machines besides enchanting tables that read the shelves around them; the familiar flies to these. */
    public static final TagKey<Block> READERS = BlockTags.create(id("raven_shelf_readers"));

    public static final DeferredBlock<RavenShelfBlock> BLOCK = BLOCKS.register("raven_bookshelf",
            () -> new RavenShelfBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_PURPLE).strength(3.0F, 1200F)
                    .sound(SoundType.CHISELED_BOOKSHELF).lightLevel(s -> 6).noOcclusion()));

    public static final DeferredItem<Item> ITEM = ITEMS.register("raven_bookshelf",
            () -> new RavenShelfItem(BLOCK.get(), new Item.Properties().rarity(Rarity.EPIC).fireResistant()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RavenShelfBlockEntity>> BLOCK_ENTITY = BLOCK_ENTITIES.register("raven_bookshelf",
            () -> BlockEntityType.Builder.of(RavenShelfBlockEntity::new, BLOCK.get()).build(null));

    /** The settings carried by a picked-up shelf. */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<RavenShelfSettings>> SETTINGS = COMPONENTS.register("raven_shelf",
            () -> DataComponentType.<RavenShelfSettings>builder()
                    .persistent(RavenShelfSettings.CODEC)
                    .networkSynchronized(RavenShelfSettings.STREAM_CODEC)
                    .build());

    /** The client half, set by {@code client.raven.RavenShelfClient}; null on a dedicated server. */
    public interface ClientHooks {
        void openScreen(BlockPos pos);

        void tick(RavenShelfBlockEntity shelf);

        void tableParticle(Level level, RandomSource random, BlockPos table, BlockPos offset);
    }

    public static ClientHooks client;

    private RavenShelf() {
    }

    static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, path);
    }

    public static void init(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        COMPONENTS.register(modBus);
        modBus.addListener(RavenShelfNetwork::register);
        modBus.addListener(RavenShelf::onCreativeTabs);

        if (FMLEnvironment.dist.isClient())
            dev.watdafawx.foxstweaks.client.raven.RavenShelfClient.init(modBus);
    }

    private static void onCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS)
            event.accept(ITEM.get());
    }

    /** Server cap of a slider: 0 Eterna, 1 Quanta, 2 Arcana. */
    public static int cap(int row) {
        if (!ServerConfig.loaded())
            return 100;

        return (row == 0 ? ServerConfig.RAVEN_SHELF_MAX_ETERNA : row == 1 ? ServerConfig.RAVEN_SHELF_MAX_QUANTA : ServerConfig.RAVEN_SHELF_MAX_ARCANA).get();
    }

    /** Whether the server lets the shelf give 0 treasure, 1 stability, 2 every clue. */
    public static boolean allowed(int flag) {
        if (!ServerConfig.loaded())
            return true;

        return (flag == 0 ? ServerConfig.RAVEN_SHELF_TREASURE : flag == 1 ? ServerConfig.RAVEN_SHELF_STABILITY : ServerConfig.RAVEN_SHELF_CLUES).get();
    }

    /** A block the shelf can serve: any enchanting table, or a machine in {@link #READERS}. */
    public static boolean isReader(BlockState state) {
        return state.getBlock() instanceof EnchantingTableBlock || state.is(READERS);
    }
}
