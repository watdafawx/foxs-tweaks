package dev.watdafawx.foxstweaks.compat;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import appeng.api.networking.ticking.IGridTickable;
import appeng.api.upgrades.IUpgradeableObject;
import appeng.api.upgrades.Upgrades;
import appeng.block.AEBaseEntityBlock;
import appeng.core.definitions.AEItems;
import appeng.items.parts.PartItem;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.Config;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.EntityBlock;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.transformer.meta.MixinMerged;

/**
 * A machine that takes AE2's Acceleration Card and runs on the AE network tick also takes InsaneAE's acceleration cards (and, on blocks, AE2
 * Overclocked's capacity and super energy cards), whichever addon it comes from. InsaneAE's cards make it faster through
 * InsaneAE's extra-tick burst ({@code mixin/InsaneAeTickBoostMixin}), except where InsaneAE has its own hook on the
 * machine, which would otherwise be multiplied twice. Machines the extra ticks would not speed up get no cards, so a
 * card that fits always does something. Only reached when AE2 is loaded.
 */
public final class AccelCards {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final List<String> SPEED = List.of("insaneae:turbo_card", "insaneae:overclock_card",
            "insaneae:hypersonic_card", "insaneae:warp_card", "insaneae:insane_acceleration_card");
    private static final List<String> BLOCK_ONLY = List.of("ae2_overclocked:capacity_card",
            "ae2_overclocked:super_energy_card");
    private static final String ECO_STATION = "neoecoae:integrated_working_station";
    private static final String ECO_OVERCLOCK = "ae2_overclocked:overclock_card";
    /**
     * Ticking machines that extra ticks do not help, found by running a job through each
     * ({@code dev/AccelAllCheck}). Generators (by name) are left alone too: burning fuel faster is not a speed-up.
     */
    private static final Set<String> NO_GAIN = Set.of(
            "appeng.blockentity.misc.VibrationChamberBlockEntity",
            // Both answer IDLE while working, which ends InsaneAE's burst at once.
            "com.example.mespawner.blockentity.MESpawnerBlockEntity",
            "com.example.mespawner.blockentity.ExperienceLiquefierBlockEntity",
            // Same throughput with any card.
            "io.github.lounode.ae2pattern.common.block.entity.BatchAssemblerBlockEntity",
            // Not testable, and its extra ticks would also draw vis from the aura that much faster.
            "com.traverse.appliedthaumaturge.assembler.ArcaneAssemblerBlockEntity");
    /** InsaneAE speeds this one up through its crafting threads, so there is no method on the machine to find. */
    private static final String EX_ASSEMBLER =
            "com.glodblock.github.extendedae.common.tileentities.TileExMolecularAssembler";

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
            if (skip.contains(id) || Upgrades.getMaxInstallable(speedCard, machine) <= 0 || !speedsUp(machine)) {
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

    /**
     * True when the machine behind this item is ticked by the AE network and reads its own card slots, which is what
     * InsaneAE's extra ticks need. Storage cells, block-ticked machines and the like are not.
     */
    public static boolean speedsUp(Item machine) {
        Class<?> type = machineClass(machine);
        if (type == null || !IGridTickable.class.isAssignableFrom(type)
                || !IUpgradeableObject.class.isAssignableFrom(type)) {
            return false;
        }

        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            if (NO_GAIN.contains(c.getName()) || c.getSimpleName().contains("Generator")) {
                return false;
            }
        }
        return true;
    }

    /** The part or block entity class of a machine item, or null when it has none. */
    private static Class<?> machineClass(Item machine) {
        if (machine instanceof PartItem<?> part) {
            return part.getPartClass();
        }
        if (!(machine instanceof BlockItem item) || !(item.getBlock() instanceof EntityBlock block)) {
            return null;
        }

        try {
            // AE2 blocks know their class; building one this early would run its constructor before configs load.
            if (block instanceof AEBaseEntityBlock<?>) {
                Field field = AEBaseEntityBlock.class.getDeclaredField("blockEntityClass");
                field.setAccessible(true);
                return (Class<?>) field.get(block);
            }
            var made = block.newBlockEntity(BlockPos.ZERO, item.getBlock().defaultBlockState());
            return made == null ? null : made.getClass();
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            LOGGER.warn("Acceleration cards: cannot tell what {} is, leaving it alone", machine, e);
            return null;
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
                if (c.getName().equals(EX_ASSEMBLER)) {
                    return true;
                }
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
