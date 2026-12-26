package dev.watdafawx.foxstweaks.tagpattern;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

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

    /** {@code used} is how outputs were found (null when nothing explains the example). */
    public record Result(List<Entry> entries, @Nullable Mode used, int unmatched) {
        public int count() {
            return (int) entries.stream().filter(e -> !e.excluded()).count();
        }
    }

    private static final Result NOTHING = new Result(List.of(), null, 0);
    private static final Map<Key, List<ItemStack>> CACHE = new ConcurrentHashMap<>();

    private record Key(AEItemKey pattern, int limit) {
    }

    private record Swapped(AEItemKey pattern, Item from, Item to) {
    }

    /** The crafting recipe a grid makes with one item swapped in; many tags share members. */
    private static final Map<Swapped, Optional<RecipeHolder<CraftingRecipe>>> GRIDS = new ConcurrentHashMap<>();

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
            return crafting(crafting, AEItemKey.of(stack), rule, in, members, level);

        if (details instanceof AEProcessingPattern processing)
            return processing(processing, rule, in, members, level);

        return NOTHING;
    }

    private static Result processing(AEProcessingPattern pattern, TagPatternRule rule, Item in, List<Item> members, Level level) {
        var outputs = pattern.getSparseOutputs();
        var first = outputs.stream().filter(s -> s != null).findFirst().orElse(null);

        if (first == null)
            return NOTHING;

        // A fluid or other non-item result cannot vary: every input makes the same thing.
        var out = first.what() instanceof AEItemKey key ? key.getItem() : null;
        var found = out == null ? new TagPatternOutputs.Rule(Mode.SAME, item -> in)
                : TagPatternOutputs.of(rule.mode(), in, out, level);
        var entries = new ArrayList<Entry>();
        int unmatched = 0, made = 0;

        for (var member : members) {
            var result = found.output().apply(member);

            if (result == null) {
                unmatched++;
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

            entries.add(new Entry(member, shown, PatternDetailsHelper.encodeProcessingPattern(newIn, newOut), false));
            made++;
        }

        return new Result(entries, found.mode(), unmatched);
    }

    /** A crafting grid needs no rule: the game's own crafting recipes say what each member makes there. */
    private static Result crafting(AECraftingPattern pattern, AEItemKey self, TagPatternRule rule, Item in, List<Item> members,
            Level level) {
        var sparse = pattern.getSparseInputs();
        var entries = new ArrayList<Entry>();
        int unmatched = 0, made = 0;

        for (var member : members) {
            var grid = new ItemStack[9];
            Arrays.fill(grid, ItemStack.EMPTY);

            for (int i = 0; i < Math.min(9, sparse.size()); i++)
                if (swap(sparse.get(i), in, member) instanceof GenericStack s && s.what() instanceof AEItemKey key)
                    grid[i] = key.toStack();

            var input = CraftingInput.of(3, 3, Arrays.asList(grid));
            var recipe = GRIDS.computeIfAbsent(new Swapped(self, in, member),
                    k -> level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level)).orElse(null);
            var result = recipe == null ? ItemStack.EMPTY : recipe.value().assemble(input, level.registryAccess());

            if (result.isEmpty()) {
                unmatched++;
                continue;
            }

            if (rule.excluded().contains(BuiltInRegistries.ITEM.getKey(member).toString())) {
                entries.add(new Entry(member, result, ItemStack.EMPTY, true));
                continue;
            }

            if (made >= ServerConfig.tagPatternMaxRecipes())
                break;

            entries.add(new Entry(member, result, PatternDetailsHelper.encodeCraftingPattern(recipe, grid, result,
                    pattern.canSubstitute(), pattern.canSubstituteFluids()), false));
            made++;
        }

        return new Result(entries, Mode.RECIPE, unmatched);
    }

    @Nullable
    private static GenericStack swap(@Nullable GenericStack stack, Item from, Item to) {
        return stack != null && stack.what() instanceof AEItemKey key && key.getItem() == from
                ? new GenericStack(AEItemKey.of(to), stack.amount()) : stack;
    }
}
