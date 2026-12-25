package dev.watdafawx.foxstweaks.tagpattern;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Function;

import dev.watdafawx.foxstweaks.tagpattern.TagPatternRule.Mode;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

/** Finds what each item of the tag turns into, going by what the example input turns into. */
public final class TagPatternOutputs {
    /** {@code mode} is the rule actually in use (never AUTO), or null when none explains the example. */
    public record Rule(@Nullable Mode mode, Function<Item, Item> output) {
    }

    private TagPatternOutputs() {
    }

    public static Rule of(Mode wanted, Item in, Item out, Level level) {
        if (wanted == Mode.SAME)
            return new Rule(Mode.SAME, item -> out);

        for (var mode : new Mode[] {Mode.RECIPE, Mode.AXE, Mode.NAME}) {
            if (wanted != Mode.AUTO && wanted != mode)
                continue;

            var found = switch (mode) {
                case RECIPE -> recipes(in, out, level);
                case AXE -> (Function<Item, Item>) TagPatternOutputs::stripped;
                default -> names(in, out);
            };

            // A rule counts only if it gets the example itself right.
            if (found != null && found.apply(in) == out)
                return new Rule(mode, found);
        }

        return new Rule(null, item -> null);
    }

    @Nullable
    private static Item stripped(Item item) {
        var block = Block.byItem(item);
        var state = AxeItem.getAxeStrippingState(block.defaultBlockState());
        return state == null || state.getBlock().asItem() == Items.AIR ? null : state.getBlock().asItem();
    }

    /** The recipe types that make the example, then whatever those types make from each other item. */
    @Nullable
    private static Function<Item, Item> recipes(Item in, Item out, Level level) {
        var all = level.getRecipeManager().getRecipes();
        var shapes = new LinkedHashSet<String>();

        for (var holder : all)
            if (result(holder.value(), level) == out && uses(holder.value(), in))
                shapes.add(shape(holder.value()));

        if (shapes.isEmpty())
            return null;

        var candidates = all.stream().map(h -> h.value()).filter(r -> shapes.contains(shape(r))).toList();
        var byName = names(in, out);

        return item -> {
            var results = new LinkedHashSet<Item>();

            for (var recipe : candidates)
                if (uses(recipe, item)) {
                    var made = result(recipe, level);

                    if (made != null)
                        results.add(made);
                }

            if (item == in && results.contains(out))
                return out;

            // Stonecutting and the like make several things from one item: the name says which one matches.
            var named = byName == null ? null : byName.apply(item);

            if (named != null && results.contains(named))
                return named;

            return results.size() == 1 ? results.iterator().next() : null;
        };
    }

    private static String shape(Recipe<?> recipe) {
        return BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType()) + "/" + recipe.getIngredients().size();
    }

    private static boolean uses(Recipe<?> recipe, Item item) {
        var stack = item.getDefaultInstance();

        try {
            for (var ingredient : recipe.getIngredients())
                if (ingredient.test(stack))
                    return true;
        } catch (RuntimeException ignored) {
            // Another mod's recipe that cannot say what it takes is no use as a rule.
        }

        return false;
    }

    @Nullable
    private static Item result(Recipe<?> recipe, Level level) {
        try {
            var stack = recipe.getResultItem(level.registryAccess());
            return stack.isEmpty() ? null : stack.getItem();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /**
     * The words the two ids share are the material; the rest is the pattern. {@code iron_ingot -> iron_plate} reads as
     * {@code X_ingot -> X_plate}, {@code oak_log -> stripped_oak_log} as {@code X -> stripped_X}.
     */
    @Nullable
    private static Function<Item, Item> names(Item in, Item out) {
        var a = BuiltInRegistries.ITEM.getKey(in).getPath().split("_");
        var outId = BuiltInRegistries.ITEM.getKey(out);
        var b = outId.getPath().split("_");
        int best = 0, atA = 0, atB = 0;

        for (int i = 0; i < a.length; i++)
            for (int j = 0; j < b.length; j++) {
                int n = 0;

                while (i + n < a.length && j + n < b.length && a[i + n].equals(b[j + n]))
                    n++;

                if (n > best) {
                    best = n;
                    atA = i;
                    atB = j;
                }
            }

        if (best == 0)
            return null;

        var head = Arrays.copyOfRange(a, 0, atA);
        var tail = Arrays.copyOfRange(a, atA + best, a.length);
        var newHead = Arrays.copyOfRange(b, 0, atB);
        var newTail = Arrays.copyOfRange(b, atB + best, b.length);

        return item -> {
            var id = BuiltInRegistries.ITEM.getKey(item);
            var words = id.getPath().split("_");
            int end = words.length - tail.length;

            if (end <= head.length || !Arrays.equals(words, 0, head.length, head, 0, head.length)
                    || !Arrays.equals(words, end, words.length, tail, 0, tail.length))
                return null;

            var built = new ArrayList<>(List.of(newHead));
            built.addAll(List.of(words).subList(head.length, end));
            built.addAll(List.of(newTail));
            var path = String.join("_", built);

            for (var namespace : new String[] {id.getNamespace(), outId.getNamespace()}) {
                var found = BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath(namespace, path));

                if (found.isPresent() && found.get() != item)
                    return found.get();
            }

            return null;
        };
    }
}
