package dev.watdafawx.foxstweaks.toolbox;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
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

    public static final DeferredBlock<LargeToolboxBlock> BLOCK = BLOCKS.register("large_toolbox", () -> new LargeToolboxBlock(
            BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BROWN).strength(2.5F).sound(SoundType.WOOD).noOcclusion()));

    public static final DeferredItem<Item> ITEM = ITEMS.register("large_toolbox",
            () -> new BlockItem(BLOCK.get(), new Item.Properties().stacksTo(1)));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<LargeToolboxBlockEntity>> BLOCK_ENTITY = BLOCK_ENTITIES.register("large_toolbox",
            () -> BlockEntityType.Builder.of(LargeToolboxBlockEntity::new, BLOCK.get()).build(null));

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

    /** Hotbar slots tied to compartments; synced to the owner (and trackers), kept through death. */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<LargeToolboxLinks>> LINKS = ATTACHMENTS.register("toolbox_links",
            () -> AttachmentType.builder(() -> LargeToolboxLinks.EMPTY)
                    .serialize(LargeToolboxLinks.CODEC)
                    .sync(LargeToolboxLinks.STREAM_CODEC)
                    .copyOnDeath()
                    .build());

    private LargeToolbox() {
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
            event.accept(ITEM.get());
    }
}
