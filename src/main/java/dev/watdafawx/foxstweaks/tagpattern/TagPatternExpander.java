package dev.watdafawx.foxstweaks.tagpattern;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.pattern.AECraftingPattern;
import appeng.crafting.pattern.AEProcessingPattern;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.tagpattern.TagPatternRule.Mode;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

/**
 * Turns a Tag Pattern into the ordinary AE2 patterns it stands for. Providers read them as if each sat in its own slot
 * (see {@code mixin.TagPatternProviderMixin}), so planning, CPUs and terminals need to know nothing about tags.
 */
public final class TagPatternExpander {
    /** One item of the tag: what it makes, and the pattern for it ({@code ItemStack.EMPTY} when left out). */
    public record Entry(Item input, ItemStack output, ItemStack pattern, boolean excluded) {
    }

    /** {@code used} is how outputs were found (null when nothing explains the example), {@code misses} what makes nothing. */
    public record Result(List<Entry> entries, @Nullable Mode used, List<Item> misses) {
        public int unmatched() {
            return misses.size();
        }

        public int count() {
            return (int) entries.stream().filter(e -> !e.excluded()).count();
        }
    }

    private static final Result NOTHING = new Result(List.of(), null, List.of());
    private static final Map<Key, List<ItemStack>> CACHE = new ConcurrentHashMap<>();

    private record Key(AEItemKey pattern, int limit) {
    }

    private record Swapped(AEItemKey pattern, Item from, Item to) {
    }

    private static final Map<RecipeManager, Grids> GRIDS = new ConcurrentHashMap<>();

    /**
     * The crafting recipes by what they take. Asking the game what a grid makes reads every crafting recipe until one fits,
     * and most members of a big tag fit none: in a large pack that froze the editor. {@code always} holds those that do not
     * say what they take, {@code found} the answers so far (many tags share members), {@code source} what was read.
     */
    private record Grids(Collection<RecipeHolder<?>> source, Map<Item, List<RecipeHolder<CraftingRecipe>>> byItem,
            List<RecipeHolder<CraftingRecipe>> always, Map<Swapped, Optional<RecipeHolder<CraftingRecipe>>> found) {

        static Grids of(RecipeManager manager) {
            var byItem = new HashMap<Item, List<RecipeHolder<CraftingRecipe>>>();
            var always = new ArrayList<RecipeHolder<CraftingRecipe>>();

            for (var holder : manager.getAllRecipesFor(RecipeType.CRAFTING)) {
                var items = new HashSet<Item>();

                try {
                    if (!holder.value().isSpecial())
                        for (var ingredient : holder.value().getIngredients())
                            for (var stack : ingredient.getItems())
                                items.add(stack.getItem());
                } catch (RuntimeException e) {
                    items.clear();
                }

                if (items.isEmpty())
                    always.add(holder);
                else
                    items.forEach(item -> byItem.computeIfAbsent(item, i -> new ArrayList<>()).add(holder));
            }

            return new Grids(manager.getRecipes(), byItem, always, new ConcurrentHashMap<>());
        }

        /** What the grid makes, knowing {@code member} is in it. */
        @Nullable
        RecipeHolder<CraftingRecipe> find(Swapped key, CraftingInput input, Level level) {
            return found.computeIfAbsent(key, k -> Stream.concat(byItem.getOrDefault(k.to(), List.of()).stream(), always.stream())
                    .filter(holder -> holder.value().matches(input, level)).findFirst()).orElse(null);
        }
    }

    private static Grids grids(Level level) {
        var manager = level.getRecipeManager();
        var grids = GRIDS.get(manager);

        if (grids == null || grids.source() != manager.getRecipes())
            GRIDS.put(manager, grids = Grids.of(manager));

        return grids;
    }

    static {
        // Fires on world load, /reload and a client's sync: recipes and tags may both have changed.
        NeoForge.EVENT_BUS.addListener((TagsUpdatedEvent e) -> {
            CACHE.clear();
            GRIDS.clear();
        });
    }

    private TagPatternExpander() {
    }

    /** A provider's pattern slots with every Tag Pattern replaced by the patterns it stands for. */
    public static Iterator<ItemStack> expanding(Iterator<ItemStack> slots) {
        var server = ServerLifecycleHooks.getCurrentServer();

        if (server == null || !server.isSameThread())
            return slots;

        var stacks = new ArrayList<ItemStack>();

        while (slots.hasNext()) {
            var stack = slots.next();
            var rule = stack.get(FoxsTweaksComponents.TAG_PATTERN);
            var expanded = rule == null ? List.<ItemStack>of() : patterns(stack, rule, server.overworld());

            // A rule that yields nothing leaves the example pattern working.
            if (expanded.isEmpty())
                stacks.add(stack);
            else
                stacks.addAll(expanded);
        }

        return stacks.iterator();
    }

    public static List<ItemStack> patterns(ItemStack stack, TagPatternRule rule, Level level) {
        var key = new Key(AEItemKey.of(stack), ServerConfig.tagPatternMaxRecipes());
        var cached = CACHE.get(key);

        if (cached == null) {
            try {
                cached = expand(stack, rule, level).entries().stream().filter(e -> !e.excluded()).map(Entry::pattern).toList();
            } catch (RuntimeException e) {
                LogUtils.getLogger().error("Could not expand tag pattern {}", rule, e);
                cached = List.of();
            }

            CACHE.put(key, cached);
        }

        return cached;
    }

    /** The items of the pattern that may stand for a tag. */
    public static List<Item> variableInputs(IPatternDetails details) {
        var sparse = details instanceof AEProcessingPattern p ? p.getSparseInputs()
                : details instanceof AECraftingPattern c ? c.getSparseInputs() : List.<GenericStack>of();
        return sparse.stream().filter(s -> s != null && s.what() instanceof AEItemKey)
                .map(s -> ((AEItemKey) s.what()).getItem()).distinct().toList();
    }

    public static List<Item> members(ResourceLocation tag) {
        var found = BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, tag));
        return found.map(set -> set.stream().map(h -> h.value())
                .sorted(Comparator.comparing((Item i) -> BuiltInRegistries.ITEM.getKey(i))).toList()).orElse(List.of());
    }

    public static Result expand(ItemStack stack, TagPatternRule rule, Level level) {
        return expand(stack, rule, level, true);
    }

    /** As {@link #expand}, without encoding the patterns: all the editor needs. */
    public static Result preview(ItemStack stack, TagPatternRule rule, Level level) {
        return expand(stack, rule, level, false);
    }

    private static Result expand(ItemStack stack, TagPatternRule rule, Level level, boolean encode) {
        var details = PatternDetailsHelper.decodePattern(stack, level);
        var inId = ResourceLocation.tryParse(rule.item());
        var tag = ResourceLocation.tryParse(rule.tag());

        if (details == null || inId == null || tag == null)
            return NOTHING;

        var in = BuiltInRegistries.ITEM.get(inId);

        if (!variableInputs(details).contains(in))
            return NOTHING;

        var members = members(tag);

        if (details instanceof AECraftingPattern crafting)
            return crafting(crafting, AEItemKey.of(stack), rule, in, members, level, encode);

        if (details instanceof AEProcessingPattern processing)
            return processing(processing, rule, in, members, level, encode);

        return NOTHING;
    }

    private static Result processing(AEProcessingPattern pattern, TagPatternRule rule, Item in, List<Item> members, Level level,
            boolean encode) {
        var outputs = pattern.getSparseOutputs();
        var first = outputs.stream().filter(s -> s != null).findFirst().orElse(null);

        if (first == null)
            return NOTHING;

        // A fluid or other non-item result cannot vary: every input makes the same thing.
        var out = first.what() instanceof AEItemKey key ? key.getItem() : null;
        var found = out == null ? new TagPatternOutputs.Rule(Mode.SAME, item -> in)
                : TagPatternOutputs.of(rule.mode(), in, out, level);
        var entries = new ArrayList<Entry>();
        var misses = new ArrayList<Item>();
        int made = 0;

        for (var member : members) {
            var result = found.output().apply(member);

            if (result == null) {
                misses.add(member);
                continue;
            }

            var shown = out == null ? GenericStack.wrapInItemStack(first) : new ItemStack(result, (int) first.amount());

            if (rule.excluded().contains(BuiltInRegistries.ITEM.getKey(member).toString())) {
                entries.add(new Entry(member, shown, ItemStack.EMPTY, true));
                continue;
            }

            if (made >= ServerConfig.tagPatternMaxRecipes())
                break;

            var newIn = pattern.getSparseInputs().stream().map(s -> swap(s, in, member)).toList();
            var newOut = new ArrayList<>(outputs);

            if (out != null)
                newOut.set(outputs.indexOf(first), new GenericStack(AEItemKey.of(result), first.amount()));

            entries.add(new Entry(member, shown, encode ? PatternDetailsHelper.encodeProcessingPattern(newIn, newOut) : ItemStack.EMPTY,
                    false));
            made++;
        }

        return new Result(entries, found.mode(), misses);
    }

    /** A crafting grid needs no rule: the game's own crafting recipes say what each member makes there. */
    private static Result crafting(AECraftingPattern pattern, AEItemKey self, TagPatternRule rule, Item in, List<Item> members,
            Level level, boolean encode) {
        var grids = grids(level);
        var sparse = pattern.getSparseInputs();
        var entries = new ArrayList<Entry>();
        var misses = new ArrayList<Item>();
        int made = 0;

        for (var member : members) {
            var grid = new ItemStack[9];
            Arrays.fill(grid, ItemStack.EMPTY);

            for (int i = 0; i < Math.min(9, sparse.size()); i++)
                if (swap(sparse.get(i), in, member) instanceof GenericStack s && s.what() instanceof AEItemKey key)
                    grid[i] = key.toStack();

            var input = CraftingInput.of(3, 3, Arrays.asList(grid));
            var recipe = grids.find(new Swapped(self, in, member), input, level);
            var result = recipe == null ? ItemStack.EMPTY : recipe.value().assemble(input, level.registryAccess());

            if (result.isEmpty()) {
                misses.add(member);
                continue;
            }

            if (rule.excluded().contains(BuiltInRegistries.ITEM.getKey(member).toString())) {
                entries.add(new Entry(member, result, ItemStack.EMPTY, true));
                continue;
            }

            if (made >= ServerConfig.tagPatternMaxRecipes())
                break;

            entries.add(new Entry(member, result, encode ? PatternDetailsHelper.encodeCraftingPattern(recipe, grid, result,
                    pattern.canSubstitute(), pattern.canSubstituteFluids()) : ItemStack.EMPTY, false));
            made++;
        }

        return new Result(entries, Mode.RECIPE, misses);
    }

    @Nullable
    private static GenericStack swap(@Nullable GenericStack stack, Item from, Item to) {
        return stack != null && stack.what() instanceof AEItemKey key && key.getItem() == from
                ? new GenericStack(AEItemKey.of(to), stack.amount()) : stack;
    }
}
