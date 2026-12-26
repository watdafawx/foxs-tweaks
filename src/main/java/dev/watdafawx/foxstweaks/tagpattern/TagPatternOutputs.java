package dev.watdafawx.foxstweaks.tagpattern;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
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
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import org.jetbrains.annotations.Nullable;

/** Finds what each item of the tag turns into, going by what the example input turns into. */
public final class TagPatternOutputs {
    /** {@code mode} is the rule actually in use (never AUTO), or null when none explains the example. */
    public record Rule(@Nullable Mode mode, Function<Item, Item> output) {
    }

    private record Example(Item in, Item out) {
    }

    /**
     * Reading every recipe of a big pack takes long, and the editor asks once per tag of every ingredient: each example is
     * read once. Empty when no recipe makes the example.
     */
    private static final Map<Example, Optional<Function<Item, Item>>> RECIPES = new ConcurrentHashMap<>();

    static {
        // Fires on world load, /reload and a client's sync.
        NeoForge.EVENT_BUS.addListener((TagsUpdatedEvent e) -> RECIPES.clear());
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
                case RECIPE -> RECIPES.computeIfAbsent(new Example(in, out),
                        e -> Optional.ofNullable(recipes(in, out, level))).orElse(null);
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

        // What each item makes in recipes of those types, indexed once: asking them all again per item is too slow.
        var makes = new HashMap<Item, Set<Item>>();

        for (var holder : all) {
            var recipe = holder.value();
            var made = shapes.contains(shape(recipe)) ? result(recipe, level) : null;

            if (made == null)
                continue;

            try {
                for (var ingredient : recipe.getIngredients())
                    for (var stack : ingredient.getItems())
                        makes.computeIfAbsent(stack.getItem(), item -> new LinkedHashSet<>()).add(made);
            } catch (RuntimeException ignored) {
                // As in uses(): a recipe that cannot say what it takes is no use as a rule.
            }
        }

        var byName = names(in, out);

        return item -> {
            var results = makes.getOrDefault(item, Set.of());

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
