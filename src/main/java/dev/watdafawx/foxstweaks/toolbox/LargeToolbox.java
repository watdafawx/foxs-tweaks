package dev.watdafawx.foxstweaks.toolbox;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import java.util.EnumMap;
import java.util.Map;

import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Registry and entry point of the Large Toolbox (see {@code docs/agents/large-toolbox.md}).
 *
 * <p>Only registered when Create is installed ({@link FoxsTweaks}): the block has no look without Create's toolbox
 * model and GUI textures. It imports no Create class, so this is a plain "is the mod there" gate, not a classloading one.
 */
public final class LargeToolbox {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(FoxsTweaks.MODID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(FoxsTweaks.MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, FoxsTweaks.MODID);
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, FoxsTweaks.MODID);
    public static final DeferredRegister<DataComponentType<?>> COMPONENTS = DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, FoxsTweaks.MODID);
    public static final DeferredRegister<net.minecraft.world.item.crafting.RecipeSerializer<?>> RECIPE_SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, FoxsTweaks.MODID);
    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, FoxsTweaks.MODID);

    /** The colour of the original {@code large_toolbox} id (1.114.0 worlds have it), which every other colour is named around. */
    public static final DyeColor DEFAULT_COLOR = DyeColor.BLACK;

    /** One block and item per Create toolbox colour. Black keeps the id {@code large_toolbox}; the rest are {@code large_<colour>_toolbox}. */
    private static final Map<DyeColor, DeferredBlock<LargeToolboxBlock>> BLOCKS_BY_COLOR = new EnumMap<>(DyeColor.class);
    private static final Map<DyeColor, DeferredItem<Item>> ITEMS_BY_COLOR = new EnumMap<>(DyeColor.class);

    static {
        for (DyeColor color : DyeColor.values()) {
            String id = idOf(color);
            var block = BLOCKS.register(id, () -> new LargeToolboxBlock(color,
                    BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BROWN).strength(2.5F).sound(SoundType.WOOD).noOcclusion()));
            BLOCKS_BY_COLOR.put(color, block);
            ITEMS_BY_COLOR.put(color, ITEMS.register(id, () -> new BlockItem(block.get(), new Item.Properties().stacksTo(1))));
        }
    }

    /** The {@link #DEFAULT_COLOR} block, for code that needs "a Large Toolbox" and does not care which. */
    public static final DeferredBlock<LargeToolboxBlock> BLOCK = BLOCKS_BY_COLOR.get(DEFAULT_COLOR);
    public static final DeferredItem<Item> ITEM = ITEMS_BY_COLOR.get(DEFAULT_COLOR);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<LargeToolboxBlockEntity>> BLOCK_ENTITY = BLOCK_ENTITIES.register("large_toolbox",
            () -> BlockEntityType.Builder.of(LargeToolboxBlockEntity::new,
                    BLOCKS_BY_COLOR.values().stream().map(DeferredBlock::get).toArray(Block[]::new)).build(null));

    public static final DeferredHolder<MenuType<?>, MenuType<LargeToolboxMenu>> MENU = MENUS.register("large_toolbox",
            () -> IMenuTypeExtension.create(LargeToolboxMenu::new));

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<LargeToolboxContents>> CONTENTS = COMPONENTS.register("toolbox_contents",
            () -> DataComponentType.<LargeToolboxContents>builder()
                    .persistent(LargeToolboxContents.CODEC)
                    .networkSynchronized(LargeToolboxContents.STREAM_CODEC)
                    .cacheEncoding()
                    .build());

    /** The shaped recipe that carries a Create toolbox's contents into the result. */
    public static final DeferredHolder<net.minecraft.world.item.crafting.RecipeSerializer<?>, net.minecraft.world.item.crafting.RecipeSerializer<LargeToolboxUpgradeRecipe>> UPGRADE_SERIALIZER =
            RECIPE_SERIALIZERS.register("large_toolbox_upgrade", () -> LargeToolboxUpgradeRecipe.SERIALIZER);

    /** A box plus a dye recolours it, keeping everything inside. */
    public static final DeferredHolder<net.minecraft.world.item.crafting.RecipeSerializer<?>, net.minecraft.world.item.crafting.RecipeSerializer<LargeToolboxDyeingRecipe>> DYEING_SERIALIZER =
            RECIPE_SERIALIZERS.register("large_toolbox_dyeing", () -> LargeToolboxDyeingRecipe.SERIALIZER);

    /** Hotbar slots tied to compartments; synced to the owner (and trackers), kept through death. */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<LargeToolboxLinks>> LINKS = ATTACHMENTS.register("toolbox_links",
            () -> AttachmentType.builder(() -> LargeToolboxLinks.EMPTY)
                    .serialize(LargeToolboxLinks.CODEC)
                    .sync(LargeToolboxLinks.STREAM_CODEC)
                    .copyOnDeath()
                    .build());

    private LargeToolbox() {
    }

    public static String idOf(DyeColor color) {
        return color == DEFAULT_COLOR ? "large_toolbox" : "large_" + color.getName() + "_toolbox";
    }

    public static LargeToolboxBlock block(DyeColor color) {
        return BLOCKS_BY_COLOR.get(color).get();
    }

    public static Item item(DyeColor color) {
        return ITEMS_BY_COLOR.get(color).get();
    }

    public static void init(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        MENUS.register(modBus);
        COMPONENTS.register(modBus);
        RECIPE_SERIALIZERS.register(modBus);
        ATTACHMENTS.register(modBus);

        modBus.addListener(LargeToolboxNetwork::register);
        modBus.addListener(LargeToolbox::onRegisterCapabilities);
        modBus.addListener(LargeToolbox::onCreativeTabs);
        LargeToolboxHandler.init(NeoForge.EVENT_BUS);

        if (FMLEnvironment.dist.isClient())
            dev.watdafawx.foxstweaks.client.toolbox.LargeToolboxClient.init(modBus);
    }

    private static void onRegisterCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, BLOCK_ENTITY.get(), (be, side) -> be.inventory());
    }

    private static void onCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS)
            for (DyeColor color : DyeColor.values())
                event.accept(item(color));
    }
}
