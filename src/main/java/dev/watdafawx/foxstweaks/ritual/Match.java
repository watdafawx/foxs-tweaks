package dev.watdafawx.foxstweaks.ritual;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import net.minecraft.world.item.ItemStack;

/** Which item is which ingredient. */
final class Match {
    private Match() {
    }

    /** The stacks taken apart into single items. */
    static List<ItemStack> singles(List<ItemStack> stacks) {
        List<ItemStack> all = new ArrayList<>();

        for (var stack : stacks)
            for (var i = 0; i < stack.getCount(); i++)
                all.add(stack.copyWithCount(1));

        return all;
    }

    /**
     * One item for every ingredient, in the order of the ingredients, with none left over, or null. The order of the items does not matter,
     * nor that one of them would do for several ingredients.
     */
    static @Nullable List<ItemStack> assign(List<ItemStack> items, List<? extends Predicate<ItemStack>> wants) {
        if (items.size() != wants.size())
            return null;

        var itemOf = new int[wants.size()];
        Arrays.fill(itemOf, -1);

        for (var item = 0; item < items.size(); item++)
            if (!place(item, items, wants, itemOf, new boolean[wants.size()]))
                return null;

        return Arrays.stream(itemOf).mapToObj(items::get).toList();
    }

    /** Finds that item an ingredient, moving others to another one where that helps. */
    private static boolean place(int item, List<ItemStack> items, List<? extends Predicate<ItemStack>> wants, int[] itemOf, boolean[] seen) {
        for (var want = 0; want < wants.size(); want++) {
            if (seen[want] || !wants.get(want).test(items.get(item)))
                continue;

            seen[want] = true;

            if (itemOf[want] < 0 || place(itemOf[want], items, wants, itemOf, seen)) {
                itemOf[want] = item;
                return true;
            }
        }

        return false;
    }

    /** So many of one ingredient, which lie in one slot. */
    record Want(Predicate<ItemStack> item, int count) {
    }

    /** As {@link #assign}, with a stack for every ingredient: all of it one kind. */
    static @Nullable List<ItemStack> stacks(List<ItemStack> inputs, List<Want> wants) {
        List<Predicate<ItemStack>> each = new ArrayList<>();

        for (var want : wants)
            for (var i = 0; i < want.count(); i++)
                each.add(stack -> want.item().test(stack.copyWithCount(want.count())));

        var order = assign(singles(inputs), each);

        if (order == null)
            return null;

        List<ItemStack> stacks = new ArrayList<>();
        var next = 0;

        for (var want : wants) {
            var first = order.get(next);

            if (order.subList(next, next + want.count()).stream().anyMatch(stack -> !ItemStack.isSameItemSameComponents(stack, first)))
                return null;

            stacks.add(first.copyWithCount(want.count()));
            next += want.count();
        }

        return stacks;
    }

    /** The pattern gets what it promises: AE2 waits for exactly that item, name, enchantments and all. */
    static boolean makes(ItemStack made, ItemStack wanted) {
        return ItemStack.isSameItemSameComponents(made, wanted) && made.getCount() >= wanted.getCount();
    }
}
