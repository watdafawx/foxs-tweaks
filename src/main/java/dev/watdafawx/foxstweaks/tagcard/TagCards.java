package dev.watdafawx.foxstweaks.tagcard;

import java.util.Collection;

import appeng.api.config.FuzzyMode;
import appeng.api.stacks.AEKey;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.api.upgrades.Upgrades;
import appeng.core.definitions.AEItems;
import appeng.core.definitions.AEParts;
import appeng.core.localization.GuiText;
import appeng.menu.AEBaseMenu;
import appeng.menu.SlotSemantics;
import appeng.items.tools.powered.PortableCellItem;
import appeng.util.prioritylist.IPartitionList;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jetbrains.annotations.Nullable;

/**
 * The Tag Card: an AE2 upgrade card that makes a device filter by tag expression. Only loaded with AE2 installed; the
 * devices are reached by the {@code Ae2TagCard*} mixins, which all ask {@link #filter} for the card's matcher.
 */
public final class TagCards {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(FoxsTweaks.MODID);
    public static final DeferredItem<Item> TAG_CARD = ITEMS.register("tag_card", () -> new TagCardItem(new Item.Properties()));

    static volatile int tagGeneration;

    private TagCards() {
    }

    public static void init(IEventBus modBus) {
        ITEMS.register(modBus);
        modBus.addListener(TagCardNetwork::register);
        // Load complete, not common setup: AE2 has to have declared which of its things take which cards.
        modBus.addListener((FMLLoadCompleteEvent e) -> e.enqueueWork(TagCards::registerUpgrades));
        modBus.addListener((BuildCreativeModeTabContentsEvent e) -> {
            if (e.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES)
                e.accept(TAG_CARD.get());
        });
        NeoForge.EVENT_BUS.addListener((TagsUpdatedEvent e) -> tagGeneration++);

        if (FMLEnvironment.dist.isClient())
            dev.watdafawx.foxstweaks.client.tagbus.TagCardSlots.init();
    }

    private static void registerUpgrades() {
        Upgrades.add(TAG_CARD, AEParts.IMPORT_BUS, 1, GuiText.IOBuses.getTranslationKey());
        Upgrades.add(TAG_CARD, AEParts.EXPORT_BUS, 1, GuiText.IOBuses.getTranslationKey());
        Upgrades.add(TAG_CARD, AEParts.STORAGE_BUS, 1);

        // Every cell and view cell that takes an inverter card, addon cells included.
        Upgrades.getUpgradableItems().forEach((item, cards) -> {
            if (cards.contains(AEItems.INVERTER_CARD.asItem()) && item.asItem() != AEItems.MATTER_CANNON.asItem()) {
                // Grouped as AE2 groups its own cards, or the card's tooltip lists every cell size.
                var group = item.asItem() == AEItems.VIEW_CELL.asItem() ? null
                        : item.asItem() instanceof PortableCellItem ? GuiText.PortableCells.getTranslationKey()
                        : GuiText.StorageCells.getTranslationKey();
                Upgrades.add(TAG_CARD, item, 1, group);
            }
        });
    }

    /** The upgrade slot of an AE2 menu that holds a Tag Card, or null. */
    @Nullable
    public static Slot cardSlot(AbstractContainerMenu menu) {
        if (menu instanceof AEBaseMenu ae)
            for (var slot : ae.getSlots(SlotSemantics.UPGRADE))
                if (slot.getItem().is(TAG_CARD.get()))
                    return slot;

        return null;
    }

    /** The expressions of the card in these upgrade slots, or null without one (or with a blank one). */
    @Nullable
    public static TagCardFilter card(IUpgradeInventory upgrades) {
        for (ItemStack stack : upgrades)
            if (stack.is(TAG_CARD.get())) {
                var filter = stack.getOrDefault(FoxsTweaksComponents.TAG_CARD_FILTER, TagCardFilter.EMPTY);
                return filter.blank() ? null : filter;
            }

        return null;
    }

    /** The device's filter with its Tag Card applied, or null when there is no card to apply. */
    @Nullable
    public static IPartitionList filter(IUpgradeInventory upgrades, Collection<AEKey> slotKeys, @Nullable FuzzyMode fuzzy) {
        var card = card(upgrades);

        if (card == null)
            return null;

        var mode = fuzzy != null && upgrades.isInstalled(AEItems.FUZZY_CARD) ? fuzzy : null;
        return new TagPartitionList(slotKeys, mode, card);
    }
}
