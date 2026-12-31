package dev.watdafawx.foxstweaks.dev.ritual;

import java.util.List;
import java.util.stream.Stream;

import dev.watdafawx.foxstweaks.ritual.Ritual;
import elucent.rootsclassic.registry.RootsRecipes;
import elucent.rootsclassic.registry.RootsRegistry;
import elucent.rootsclassic.ritual.RitualPillars;
import elucent.rootsclassic.util.InventoryUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import reliquary.block.tile.AlkahestryAltarBlockEntity;
import reliquary.init.ModItems;
import reliquary.reference.Config;
import reliquary.util.potions.PotionHelper;

/** Roots Classic and Reliquary. Each nested class only loads when its mod is there. */
public final class PotionRigs {
    private PotionRigs() {
    }

    public static final class Roots {
        private Roots() {
        }

        public static List<RitualRig> all() {
            return List.of(new RootsAltar(), new RootsMortar());
        }
    }

    private static final class RootsAltar extends RitualRig {
        private RootsAltar() {
            super("Roots Classic altar");
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos, "rootsclassic:altar");
            RitualPillars.getRitualPillars(2).forEach((at, block) -> put(level, pos.offset(at), block.defaultBlockState()));

            for (var at : List.of(pos.offset(2, 0, 1), pos.offset(-2, 0, 1), pos.offset(1, 0, 2), pos.offset(-1, 0, 2)))
                put(level, at, "rootsclassic:brazier");
        }

        @Override
        public Ritual.Place blocker(ServerLevel level, BlockPos pos) {
            return new Ritual.Place(pos.offset(-1, 0, 2), 0, new ItemStack(Items.DIRT));
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var recipe = first(level.getRecipeManager().getAllRecipesFor(RootsRecipes.RITUAL_RECIPE_TYPE.get()).stream().map(RecipeHolder::value),
                    one -> !one.getResultItem(level.registryAccess()).isEmpty() && one.getIncenses().size() > 1 && one.getIngredients().size() > 1
                            && exist(Stream.concat(one.getIngredients().stream(), one.getIncenses().stream())), name);
            return wanted(firsts(Stream.concat(recipe.getIncenses().stream(), recipe.getIngredients().stream())), recipe.getResultItem(level.registryAccess()));
        }

        @Override
        public BlockPos breaks(ServerLevel level, BlockPos pos) {
            return pos;
        }

        /** What was burnt last, which it never forgets. */
        @Override
        public String note() {
            return "incenses";
        }

        /** The incense burns as it begins. */
        @Override
        public int loses(Wanted wanted) {
            return 4;
        }

        @Override
        public void more(RitualLane lane) {
            lane.begin(this);
            lane.at(40, () -> lane.breaks(lane.places().get(1)));
            lane.settled("a brazier broken after its incense has burnt", true, 0);

            lane.begin(this);
            lane.at(40, lane::removeProvider);
            lane.settled("without its provider", true, 0);
        }
    }

    private static final class RootsMortar extends RitualRig {
        private RootsMortar() {
            super("Roots Classic mortar");
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos, "rootsclassic:mortar");
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var recipe = first(level.getRecipeManager().getAllRecipesFor(RootsRecipes.COMPONENT_RECIPE_TYPE.get()).stream().map(RecipeHolder::value),
                    one -> !one.getResultItem().isEmpty() && one.getIngredients().size() > 1 && exist(one.getIngredients().stream()), name);
            var in = new java.util.ArrayList<>(firsts(recipe.getIngredients().stream()));

            // What makes a powder of it is not in the recipe.
            if (recipe.needsMixin())
                in.addFirst(new ItemStack(RootsRegistry.OLD_ROOT.get()));

            var laid = net.minecraft.core.NonNullList.withSize(in.size(), ItemStack.EMPTY);

            for (var i = 0; i < in.size(); i++)
                laid.set(i, in.get(i));

            return wanted(in, recipe.assemble(InventoryUtil.createWrappedInventory(new net.neoforged.neoforge.items.ItemStackHandler(laid)), level.registryAccess()));
        }

        @Override
        public int middle() {
            return 0;
        }
    }

    public static final class Reliquary {
        private Reliquary() {
        }

        public static List<RitualRig> all() {
            return List.of(new Altar(), new Mortar(), new Cauldron());
        }
    }

    private static final class Altar extends RitualRig {
        private Altar() {
            super("Reliquary alkahestry altar");
        }

        @Override
        public Direction side() {
            return Direction.UP;
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos, "reliquary:alkahestry_altar");
        }

        /** A whole day would be a long check: the rest of it goes by at once. */
        @Override
        public void feed(ServerLevel level, BlockPos pos) {
            if (level.getBlockEntity(pos) instanceof AlkahestryAltarBlockEntity altar && altar.isActive() && altar.getCycleTime() > 60) {
                var tag = altar.saveWithoutMetadata(level.registryAccess());
                tag.putShort("cycleTime", (short) 60);
                altar.loadWithComponents(tag, level.registryAccess());
            }
        }

        @Override
        public Ritual.Place blocker(ServerLevel level, BlockPos pos) {
            return new Ritual.Place(pos.above(), Ritual.BLOCK, new ItemStack(Items.DIRT));
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            return wanted(List.of(new ItemStack(Items.REDSTONE, Config.COMMON.blocks.altar.redstoneCost.get())), new ItemStack(Items.GLOWSTONE));
        }

        /** The altar swallows it. */
        @Override
        public int loses(Wanted wanted) {
            return wanted.in().getFirst().getCount();
        }
    }

    /** An essence of three ingredients, or two; the mod has no recipes for it, only what each ingredient does. */
    private static ItemStack essence(ItemStack... of) {
        var effects = PotionHelper.combineIngredients(Stream.of(of).map(stack -> PotionHelper.getIngredient(stack).orElseThrow()).toList());

        if (!effects.hasEffects())
            throw new IllegalStateException("no essence of " + List.of(of));

        var essence = new ItemStack(ModItems.POTION_ESSENCE.get());
        PotionHelper.addPotionContentsToStack(essence, effects);
        return essence;
    }

    private static final class Mortar extends RitualRig {
        private Mortar() {
            super("Reliquary apothecary mortar");
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos, "reliquary:apothecary_mortar");
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var in = List.of(new ItemStack(Items.SUGAR), new ItemStack(Items.GOLD_NUGGET));
            return wanted(in, essence(in.toArray(ItemStack[]::new)));
        }
    }

    private static final class Cauldron extends RitualRig {
        private Cauldron() {
            super("Reliquary apothecary cauldron");
        }

        @Override
        public void build(ServerLevel level, BlockPos pos) {
            put(level, pos.below(), "minecraft:campfire");
            put(level, pos, "reliquary:apothecary_cauldron");
        }

        @Override
        public Ritual.Place blocker(ServerLevel level, BlockPos pos) {
            return null;
        }

        @Override
        public Wanted wanted(ServerLevel level) {
            var essence = essence(new ItemStack(Items.SUGAR), new ItemStack(Items.GOLD_NUGGET));
            var potion = new ItemStack(ModItems.SPLASH_POTION.get(), LayeredCauldronBlock.MAX_FILL_LEVEL);
            potion.set(DataComponents.POTION_CONTENTS, PotionHelper.augmentPotionContents(essence.get(DataComponents.POTION_CONTENTS), 1, 0));
            return wanted(List.of(new ItemStack(ModItems.EMPTY_POTION_VIAL.get(), 3), new ItemStack(Items.GUNPOWDER), new ItemStack(Items.REDSTONE), new ItemStack(Items.NETHER_WART), new ItemStack(Items.WATER_BUCKET),
                    essence), potion, new ItemStack(Items.BUCKET));
        }

        /** Gone with the water; an emptied bucket and the vials come back. */
        @Override
        public int loses(Wanted wanted) {
            return 5;
        }
    }
}
