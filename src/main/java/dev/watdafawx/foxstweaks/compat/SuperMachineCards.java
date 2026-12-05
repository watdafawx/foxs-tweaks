package dev.watdafawx.foxstweaks.compat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import appeng.api.upgrades.Upgrades;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.Config;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent;
import org.slf4j.Logger;

/**
 * ExtendedAE Plus' Super Crystal Assembler and Super Circuit Cutter only take AE2's Acceleration Card, while the
 * ExtendedAE machines they upgrade take every card other mods register for them (InsaneAE, AE2 Overclocked, ...).
 * At load complete this copies each card the ExtendedAE machine accepts, with the same max count, onto the super
 * machine, minus {@code superMachineCardsSkip} (cards the super machines' code never reads). Reads AE2's upgrade
 * registry, so no card list is hardcoded. Only reached when ExtendedAE Plus (and so ExtendedAE and AE2) is loaded.
 * InsaneAE's speed cards only do something there because of {@code mixin/InsaneAeTickBoostMixin}.
 */
public final class SuperMachineCards {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** ExtendedAE machine -> its ExtendedAE Plus super version. */
    private static final String[][] PAIRS = {
            {"extendedae:crystal_assembler", "extendedae_plus:crystal_assembler_plus"},
            {"extendedae:circuit_cutter", "extendedae_plus:circuit_cutter_plus"},
    };

    private SuperMachineCards() {
    }

    public static void init(IEventBus modBus) {
        // Load complete, on the main thread after every mod's handlers: cards registered in common setup (AE2
        // Overclocked, InsaneAE) are in the registry by then, and so is a pack script's StartupEvents.postInit.
        modBus.addListener((FMLLoadCompleteEvent event) -> event.enqueueWork(SuperMachineCards::copyAll));
    }

    private static void copyAll() {
        if (Config.SPEC.isLoaded() && !Config.SUPER_MACHINE_CARDS.get()) {
            return;
        }

        Set<String> skip = new HashSet<>(Config.SPEC.isLoaded()
                ? Config.SUPER_MACHINE_CARDS_SKIP.get()
                : Config.SUPER_MACHINE_CARDS_SKIP.getDefault());
        for (String[] pair : PAIRS) {
            Item source = item(pair[0]);
            Item target = item(pair[1]);
            if (source == Items.AIR || target == Items.AIR) {
                continue;
            }
            copy(source, target, skip, pair[1]);
        }
    }

    private static void copy(Item source, Item target, Set<String> skip, String targetId) {
        List<String> added = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        for (Item card : BuiltInRegistries.ITEM) {
            int max = Upgrades.getMaxInstallable(card, source);
            // Upgrades.add appends: adding a card the target already takes (AE2's Acceleration Card, or one a pack
            // script registered) would list the machine twice in the card's tooltip.
            if (max <= 0 || Upgrades.getMaxInstallable(card, target) > 0) {
                continue;
            }
            String id = BuiltInRegistries.ITEM.getKey(card).toString();
            if (skip.contains(id)) {
                skipped.add(id);
                continue;
            }
            Upgrades.add(card, target, max);
            added.add(id + " x" + max);
        }
        LOGGER.info("Super machine cards: {} now takes {}; skipped {}", targetId, added, skipped);
    }

    private static Item item(String id) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
    }
}
