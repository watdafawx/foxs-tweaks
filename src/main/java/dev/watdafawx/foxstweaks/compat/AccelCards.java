package dev.watdafawx.foxstweaks.compat;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import appeng.api.upgrades.Upgrades;
import appeng.core.definitions.AEItems;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.Config;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.transformer.meta.MixinMerged;

/**
 * Any machine that takes AE2's Acceleration Card also takes InsaneAE's acceleration cards (and, on blocks, AE2
 * Overclocked's capacity and super energy cards), whichever addon it comes from. InsaneAE's cards make it faster through
 * InsaneAE's extra-tick burst ({@code mixin/InsaneAeTickBoostMixin}), except where InsaneAE has its own hook on the
 * machine, which would otherwise be multiplied twice. Only reached when AE2 is loaded.
 */
public final class AccelCards {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final List<String> SPEED = List.of("insaneae:turbo_card", "insaneae:overclock_card",
            "insaneae:hypersonic_card", "insaneae:warp_card", "insaneae:insane_acceleration_card");
    private static final List<String> BLOCK_ONLY = List.of("ae2_overclocked:capacity_card",
            "ae2_overclocked:super_energy_card");
    private static final String ECO_STATION = "neoecoae:integrated_working_station";
    private static final String ECO_OVERCLOCK = "ae2_overclocked:overclock_card";

    private AccelCards() {
    }

    public static void init(IEventBus modBus) {
        // After every mod's common setup, so their own card registrations are already in AE2's registry.
        modBus.addListener((FMLLoadCompleteEvent event) -> event.enqueueWork(AccelCards::register));
    }

    public static boolean enabled() {
        return Config.SPEC.isLoaded() ? Config.UNIVERSAL_ACCEL_CARDS.get() : Config.UNIVERSAL_ACCEL_CARDS.getDefault();
    }

    private static void register() {
        if (!enabled()) {
            return;
        }

        Set<String> skip = new HashSet<>(Config.SPEC.isLoaded()
                ? Config.ACCEL_CARDS_SKIP.get()
                : Config.ACCEL_CARDS_SKIP.getDefault());
        Item speedCard = AEItems.SPEED_CARD.asItem();
        for (Item machine : BuiltInRegistries.ITEM) {
            String id = BuiltInRegistries.ITEM.getKey(machine).toString();
            if (skip.contains(id) || Upgrades.getMaxInstallable(speedCard, machine) <= 0) {
                continue;
            }

            int added = 0;
            for (String card : SPEED) {
                added += add(card, machine);
            }
            if (machine instanceof BlockItem) {
                for (String card : BLOCK_ONLY) {
                    added += add(card, machine);
                }
            }
            // Needs mixin/NeoEcoOverclockMixin: AE2 Overclocked only speeds machines it has its own code for.
            if (id.equals(ECO_STATION)) {
                added += add(ECO_OVERCLOCK, machine);
            }
            if (added > 0) {
                LOGGER.info("Acceleration cards: {} takes {} more", id, added);
            }
        }
    }

    private static int add(String cardId, Item machine) {
        Item card = BuiltInRegistries.ITEM.get(ResourceLocation.parse(cardId));
        if (card == Items.AIR || Upgrades.getMaxInstallable(card, machine) > 0) {
            return 0;
        }

        Upgrades.add(card, machine, 1);
        return 1;
    }

    /**
     * True when InsaneAE already speeds this machine class up itself. Mixin marks every method it merges, so this
     * follows InsaneAE's own hooks without a class list. Unreadable classes count as hooked: no boost is the safe answer.
     */
    public static boolean hasOwnSpeedHook(Class<?> type) {
        try {
            for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
                for (Method method : c.getDeclaredMethods()) {
                    MixinMerged merged = method.getAnnotation(MixinMerged.class);
                    if (merged != null && (merged.mixin().startsWith("jp.main.taikun.insaneae.mixin.upgrade.")
                            || merged.mixin().startsWith("jp.main.taikun.insaneae.mixin.compat."))) {
                        return true;
                    }
                }
            }
            return false;
        } catch (LinkageError | RuntimeException e) {
            LOGGER.warn("Acceleration cards: cannot inspect {}, not boosting it", type.getName(), e);
            return true;
        }
    }
}
