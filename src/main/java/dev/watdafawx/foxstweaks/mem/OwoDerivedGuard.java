package dev.watdafawx.foxstweaks.mem;

import dev.watdafawx.foxstweaks.Config;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ItemLike;

import javax.annotation.Nullable;

/**
 * Runtime guard for owo-lib's {@code DerivedComponentMap} injection on {@code ItemStack}.
 *
 * <p>Checks via a JVM-cached {@link ClassValue} whether the concrete {@link Item} subclass (or any
 * intermediate superclass below {@link Item}) actually overrides {@code deriveStackComponents}.
 * Items that do not override it skip allocating {@code DerivedComponentMap} + a duplicate
 * {@code PatchedDataComponentMap}, while any mod that overrides it retains full owo-lib behavior.
 */
public final class OwoDerivedGuard {
    private static final ClassValue<Boolean> OVERRIDES_DERIVE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            Class<?> c = type;
            while (c != null && c != Item.class && Item.class.isAssignableFrom(c)) {
                try {
                    c.getDeclaredMethod("deriveStackComponents",
                            DataComponentMap.class, DataComponentPatch.Builder.class);
                    return Boolean.TRUE;
                } catch (NoSuchMethodException ignored) {
                } catch (Throwable t) {
                    // Conservative fallback on reflection error: keep owo-lib behavior.
                    return Boolean.TRUE;
                }
                c = c.getSuperclass();
            }
            return Boolean.FALSE;
        }
    };

    private OwoDerivedGuard() {
    }

    /** Returns {@code true} when owo-lib's {@code DerivedComponentMap} wrapper can safely be skipped. */
    public static boolean shouldSkip(@Nullable ItemLike itemLike) {
        if (itemLike == null || !Config.enabledOrDefaultTrue(Config.OWO_DERIVED_COMPONENT_UNWRAP))
            return false;
        Item item = itemLike.asItem();
        if (item == null)
            return false;
        return !OVERRIDES_DERIVE.get(item.getClass());
    }
}
