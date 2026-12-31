package dev.watdafawx.foxstweaks.dev.ritual;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;

import org.jetbrains.annotations.Nullable;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;

import dev.watdafawx.foxstweaks.ritual.Ritual;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** For {@code dev/RitualCheck}: one ritual machine, built and fed as a player would have it, and a recipe for it. */
public abstract class RitualRig {
    /**
     * A recipe as a player encodes it.
     *
     * @param in the ingredients as merged stacks, the centre item last, so that the order cannot be what makes it work
     * @param back what the ritual does not use up
     */
    public record Wanted(List<ItemStack> in, ItemStack out, List<ItemStack> back) {
    }

    public final String name;

    protected RitualRig(String name) {
        this.name = name;
    }

    /** Where the machine is, seen from the provider. */
    public Direction side() {
        return Direction.DOWN;
    }

    /** {@code pos} is the block the provider touches. The space around is empty. */
    public abstract void build(ServerLevel level, BlockPos pos);

    public abstract Wanted wanted(ServerLevel level);

    /** Every tick: power, blood, weather and what else no pattern can bring. */
    public void feed(ServerLevel level, BlockPos pos) {
    }

    /** Whether it can be left without that. */
    public boolean starves() {
        return false;
    }

    /** Every tick instead of feeding it, to see that it waits. */
    public void starve(ServerLevel level, BlockPos pos) {
    }

    /** A slot where a player's item keeps the ritual from starting. Null when there is none. */
    public Ritual.@Nullable Place blocker(ServerLevel level, BlockPos pos) {
        return new Ritual.Place(pos, 0, new ItemStack(Items.DIRT));
    }

    /** What is broken in the middle of it. */
    public BlockPos breaks(ServerLevel level, BlockPos pos) {
        return pos;
    }

    /** An item that lies in the machine for good. */
    public ItemStack stays(ServerLevel level) {
        return ItemStack.EMPTY;
    }

    /** What it saves under that name looks like items and is none. */
    public String note() {
        return "";
    }

    /** How many items the mod itself destroys when it is interrupted, whoever put them there. */
    public int loses(Wanted wanted) {
        return 0;
    }

    /** How long after the push it is reloaded or broken. */
    public int middle() {
        return 12;
    }

    /** The longest it may take. */
    public int ticks() {
        return 1500;
    }

    /** What the pattern promises besides the result. */
    public List<ItemStack> also() {
        return List.of();
    }

    /** What can only go wrong with this one. */
    public void more(RitualLane lane) {
    }

    /** The same machine with a pattern of several crafts. */
    static final class Batch extends RitualRig {
        private final RitualRig one;
        private final int times;

        Batch(RitualRig one, int times) {
            super(one.name + ", " + times + " at once");
            this.one = one;
            this.times = times;
        }

        @Override
        public Direction side() {
            return one.side();
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            one.build(level, pos);
        }

        @Override
        public void feed(ServerLevel level, BlockPos pos) {
            one.feed(level, pos);
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var single = one.wanted(level);
            return new Wanted(single.in().stream().map(stack -> stack.copyWithCount(stack.getCount() * times)).toList(), single.out().copyWithCount(single.out().getCount() * times), List.of());
        }
    }

    // ---- for the rigs

    protected static Block block(String id) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id)).orElseThrow(() -> new IllegalStateException("no block " + id));
    }

    protected static void put(ServerLevel level, BlockPos pos, String id) {
        put(level, pos, block(id).defaultBlockState());
    }

    protected static void put(ServerLevel level, BlockPos pos, BlockState state) {
        level.setBlockAndUpdate(pos, state);
    }

    /** Eight places around it, that far away. */
    protected static List<BlockPos> ring(BlockPos pos, int far) {
        return Stream.of(new int[] { 1, 0 }, new int[] { 1, 1 }, new int[] { 0, 1 }, new int[] { -1, 1 }, new int[] { -1, 0 }, new int[] { -1, -1 }, new int[] { 0, -1 }, new int[] { 1, -1 })
                .map(at -> pos.offset(at[0] * far, 0, at[1] * far)).toList();
    }

    /** False for a tag that is empty with these mods: those show a barrier. */
    protected static boolean exists(Ingredient ingredient) {
        return ingredient.getItems().length > 0 && !ingredient.getItems()[0].is(Items.BARRIER) && !ingredient.getItems()[0].isEmpty();
    }

    protected static boolean exist(Stream<Ingredient> ingredients) {
        return ingredients.allMatch(RitualRig::exists);
    }

    protected static List<ItemStack> firsts(Stream<Ingredient> ingredients) {
        return ingredients.map(ingredient -> ingredient.getItems()[0]).toList();
    }

    protected static Wanted wanted(List<ItemStack> in, ItemStack out, ItemStack... back) {
        List<ItemStack> merged = new ArrayList<>();

        for (var stack : in) {
            var there = merged.stream().filter(other -> ItemStack.isSameItemSameComponents(other, stack)).findFirst();
            there.ifPresentOrElse(other -> other.grow(stack.getCount()), () -> merged.add(stack.copy()));
        }

        return new Wanted(merged, out.copy(), List.of(back));
    }

    /** A recipe of our own, for what no mod in the check has a recipe for. */
    protected static Recipe<?> recipe(ServerLevel level, String name, String json) {
        var id = ResourceLocation.fromNamespaceAndPath("foxstweaks", "check_" + name);

        if (level.getRecipeManager().byKey(id).isEmpty()) {
            var ops = level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
            var all = new ArrayList<RecipeHolder<?>>(level.getRecipeManager().getRecipes());
            all.add(new RecipeHolder<>(id, Recipe.CODEC.parse(ops, JsonParser.parseString(json.replace('\'', '"'))).getOrThrow()));
            level.getRecipeManager().replaceRecipes(all);
        }

        return level.getRecipeManager().byKey(id).orElseThrow().value();
    }

    protected static <T> T first(Stream<T> all, Predicate<T> fits, String what) {
        return all.filter(fits).findFirst().orElseThrow(() -> new IllegalStateException("no recipe: " + what));
    }
}
