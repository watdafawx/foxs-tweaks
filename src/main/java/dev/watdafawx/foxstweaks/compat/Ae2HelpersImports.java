package dev.watdafawx.foxstweaks.compat;

import java.lang.reflect.Field;
import java.util.Map;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IManagedGridNode;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.helpers.patternprovider.PatternProviderLogic;
import com.mojang.logging.LogUtils;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;

/** Adds to ae2helpers' "results still expected" list, which only its own mixin can reach: it lives on the provider logic. */
public final class Ae2HelpersImports {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static boolean broken;

    private Ae2HelpersImports() {
    }

    public static void expect(Object logic, IPatternDetails details, long crafts) {
        if (crafts <= 0 || broken || !ModList.get().isLoaded("ae2helpers")) {
            return;
        }

        try {
            Object upgrades = logic.getClass().getMethod("ae2helpers$getUpgradeInventory").invoke(logic);
            if (((IUpgradeInventory) upgrades).isEmpty()) {
                return;
            }

            @SuppressWarnings("unchecked")
            Map<AEKey, Long> expected = (Map<AEKey, Long>) field("ae2helpers$expectedResults").get(logic);
            for (GenericStack output : details.getOutputs()) {
                expected.merge(output.what(), Math.multiplyExact(output.amount(), crafts), Long::sum);
            }
            ((PatternProviderLogic) logic).saveChanges();
            ((IManagedGridNode) field("mainNode").get(logic))
                    .ifPresent((grid, node) -> grid.getTickManager().alertDevice(node));
        } catch (ReflectiveOperationException | ClassCastException e) {
            broken = true;
            LOGGER.warn("ae2helpers changed: InsaneAE bulk pushes will not be imported by its card", e);
        }
    }

    private static Field field(String name) throws NoSuchFieldException {
        Field field = PatternProviderLogic.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
