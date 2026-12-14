package dev.watdafawx.foxstweaks.client.compat;

import dev.watdafawx.foxstweaks.mixin.JeiTypedStackCacheAccessor;
import it.unimi.dsi.fastutil.Hash;
import it.unimi.dsi.fastutil.objects.ObjectOpenCustomHashSet;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Memory JEI and its plugins hold for nothing. MineColonies copies every ingredient stack for every recipe, so a tag
 * such as planks exists thousands of times over; {@link #share} makes equal stacks one object. JEI's cache of built
 * stacks expires after a second, but Guava only evicts when the cache is next used, so after loading it keeps
 * hundreds of thousands of them until the player happens to scroll.
 *
 * <p>Client thread only.
 */
public final class JeiStackSharing {
    private static final ObjectOpenCustomHashSet<ItemStack> STACKS = new ObjectOpenCustomHashSet<>(new Hash.Strategy<>() {
        @Override
        public int hashCode(ItemStack stack) {
            return stack == null ? 0 : ItemStack.hashItemAndComponents(stack) * 31 + stack.getCount();
        }

        @Override
        public boolean equals(ItemStack a, ItemStack b) {
            return a == b || a != null && b != null && a.getCount() == b.getCount() && ItemStack.isSameItemSameComponents(a, b);
        }
    });
    /** ItemStack has no equals, so two lists match only when they hold the same shared stacks. */
    private static final Map<List<ItemStack>, List<ItemStack>> LISTS = new HashMap<>();
    private static int ticks;

    private JeiStackSharing() {
    }

    /** An unchangeable list of shared stacks. Only for stacks nothing will modify again. */
    public static List<ItemStack> share(List<ItemStack> stacks) {
        var shared = new ArrayList<ItemStack>(stacks.size());
        for (var stack : stacks)
            shared.add(STACKS.addOrGet(stack));

        return LISTS.computeIfAbsent(List.copyOf(shared), list -> list);
    }

    public static List<List<ItemStack>> shareAll(List<List<ItemStack>> lists) {
        var shared = new ArrayList<List<ItemStack>>(lists.size());
        for (var list : lists)
            shared.add(share(list));

        return Collections.unmodifiableList(shared);
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(JeiStackSharing::onTick);
    }

    private static void onTick(ClientTickEvent.Post event) {
        // JEI loads in one client task, so by the next tick the whole load has used the pools.
        if (!LISTS.isEmpty()) {
            LISTS.clear();
            STACKS.clear();
            STACKS.trim();
        }

        if (++ticks % 100 == 0 && dev.watdafawx.foxstweaks.Config.JEI_MEMORY_FIX.get())
            JeiTypedStackCacheAccessor.foxstweaks$cache().cleanUp();
    }
}
