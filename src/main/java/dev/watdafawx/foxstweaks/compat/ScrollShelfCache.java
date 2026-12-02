package dev.watdafawx.foxstweaks.compat;

import dev.watdafawx.foxstweaks.Config;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Field;
import java.util.List;
import java.util.WeakHashMap;

/**
 * Caches {@code ScrollShelfBlockEntity$1#getAvailableScrolls()} per block entity until the shelf
 * mutates. Without this, {@code ItemHandlerHelper.insertItemStacked} (used by Logistics Networks,
 * pipes, etc.) calls {@code getStackInSlot(i)} for every slot and rebuilds the entire scroll list
 * each time — O(N^2), causing 300ms-5s server stalls. It also keeps the stack built for each slot,
 * because {@code getStackInSlot} otherwise rebuilds a scroll (spell lookup + container) on every call.
 */
public final class ScrollShelfCache {
    private static final WeakHashMap<Object, List<?>> CACHE = new WeakHashMap<>();
    /** Per shelf: the item stack {@code getStackInSlot} built for each slot of the list in {@link #CACHE}. */
    private static final WeakHashMap<Object, ItemStack[]> STACKS = new WeakHashMap<>();
    private static volatile Field ownerField;
    private static volatile boolean ownerLookupFailed;

    private ScrollShelfCache() {
    }

    public static boolean enabled() {
        return Config.enabled(Config.SCROLL_SHELF_CACHE);
    }

    /** Resolves the enclosing {@code ScrollShelfBlockEntity} from its anonymous {@code IItemHandler}. */
    public static Object resolveOwner(Object handler) {
        if (handler == null || ownerLookupFailed)
            return null;
        Field f = ownerField;
        if (f == null) {
            try {
                f = handler.getClass().getDeclaredField("this$0");
                f.setAccessible(true);
                ownerField = f;
            } catch (Throwable t) {
                ownerLookupFailed = true;
                return null;
            }
        }
        try {
            return f.get(handler);
        } catch (Throwable t) {
            return null;
        }
    }

    public static synchronized List<?> get(Object shelf) {
        return shelf == null ? null : CACHE.get(shelf);
    }

    public static synchronized void put(Object shelf, List<?> scrolls) {
        if (shelf != null && scrolls != null) {
            // A hit on the same list must not wipe the stacks built from it.
            if (CACHE.get(shelf) == scrolls) {
                return;
            }
            CACHE.put(shelf, scrolls);
            STACKS.put(shelf, new ItemStack[scrolls.size()]);
        }
    }

    public static synchronized void invalidate(Object shelf) {
        if (shelf != null) {
            CACHE.remove(shelf);
            STACKS.remove(shelf);
        }
    }

    /** A copy of the stack last built for {@code slot} of the cached list, or null. Callers own the copy. */
    public static synchronized ItemStack stackCopy(Object shelf, int slot) {
        ItemStack[] stacks = shelf == null ? null : STACKS.get(shelf);
        if (stacks == null || slot < 0 || slot >= stacks.length) {
            return null;
        }
        ItemStack cached = stacks[slot];
        return cached == null ? null : cached.copy();
    }

    /** Remembers a stack built for {@code slot}; only kept while the list it was built from is still cached. */
    public static synchronized void putStack(Object shelf, int slot, ItemStack stack) {
        ItemStack[] stacks = shelf == null ? null : STACKS.get(shelf);
        if (stacks != null && slot >= 0 && slot < stacks.length && stack != null && !stack.isEmpty()) {
            stacks[slot] = stack.copy();
        }
    }
}
