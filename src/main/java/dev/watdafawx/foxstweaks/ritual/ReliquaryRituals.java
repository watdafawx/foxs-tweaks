package dev.watdafawx.foxstweaks.ritual;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import reliquary.block.tile.AlkahestryAltarBlockEntity;
import reliquary.block.tile.ApothecaryCauldronBlockEntity;
import reliquary.block.tile.ApothecaryMortarBlockEntity;
import reliquary.init.ModBlocks;
import reliquary.init.ModItems;
import reliquary.item.PotionEssenceItem;
import reliquary.reference.Config;
import reliquary.util.potions.PotionHelper;
import reliquary.util.potions.PotionIngredient;

/** Reliquary: the altar that makes glowstone out of redstone, and the mortar and the cauldron for its potions. */
final class ReliquaryRituals {
    private ReliquaryRituals() {
    }

    static void register(RegisterCapabilitiesEvent event) {
        Rituals.register(event, ModBlocks.ALKAHESTRY_ALTAR_TILE_TYPE.get(), new Altar());
        Rituals.register(event, ModBlocks.APOTHECARY_MORTAR_TILE_TYPE.get(), new Mortar());
        Rituals.register(event, ModBlocks.APOTHECARY_CAULDRON_TILE_TYPE.get(), new Cauldron());
    }

    /** Swallows redstone and puts a block of glowstone on itself after a day in the sun. */
    private static final class Altar implements Ritual {
        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            var altar = (AlkahestryAltarBlockEntity) level.getBlockEntity(pos);

            if (inputs.size() != 1 || !inputs.getFirst().is(Items.REDSTONE) || !Match.makes(new ItemStack(Items.GLOWSTONE), wanted))
                return Plan.no(NO_RECIPE);

            int cost = Config.COMMON.blocks.altar.redstoneCost.get();

            if (inputs.getFirst().getCount() != cost)
                return Plan.no(Ritual.text("exactly", cost, Items.REDSTONE.getDescription()));

            if (altar.isActive() || altar.getRedstoneCount() > 0 || !level.getBlockState(pos.above()).isAir())
                return Plan.no(OCCUPIED);

            return new Plan(List.of(), List.of(inputs.getFirst()), null, null);
        }

        @Override
        public @Nullable Component run(RitualJob job) {
            // Only once it can work: until then the redstone is still there to be handed back.
            if (!job.level.canSeeSky(job.pos.above()))
                return Ritual.text("sky");

            if (job.level.isNight())
                return Ritual.text("day");

            var altar = job.machine(AlkahestryAltarBlockEntity.class);

            for (var stack : job.held)
                for (; !stack.isEmpty(); stack.shrink(1))
                    altar.addRedstone(job.level, job.pos);

            job.held.clear();
            return null;
        }

        @Override
        public @Nullable List<ItemStack> result(RitualJob job) {
            if (!job.held.isEmpty() || job.machine(AlkahestryAltarBlockEntity.class).isActive())
                return null;

            // Someone may have been quicker.
            return job.level.getBlockState(job.pos.above()).is(Blocks.GLOWSTONE) ? job.takeOut(this, job.pos.above(), BLOCK) : List.of();
        }
    }

    /** Two or three ingredients, ground by hand into an essence; here the provider does the grinding. */
    private static final class Mortar implements Ritual {
        @Override
        public @Nullable IItemHandlerModifiable inventory(BlockEntity block) {
            return block instanceof ApothecaryMortarBlockEntity mortar ? (IItemHandlerModifiable) mortar.getItems() : null;
        }

        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            var singles = Match.singles(inputs);
            List<PotionIngredient> ingredients = new ArrayList<>();
            List<Place> places = new ArrayList<>();

            for (var stack : singles) {
                PotionHelper.getIngredient(stack).ifPresent(ingredients::add);
                // Twice the same is refused by the mortar, except essences.
                if (!PotionHelper.isItemEssence(stack) && places.stream().anyMatch(place -> place.stack().is(stack.getItem())))
                    return Plan.no(NO_RECIPE);

                places.add(new Place(pos, places.size(), stack));
            }

            if (singles.size() < 2 || singles.size() > 3 || ingredients.size() != singles.size())
                return Plan.no(NO_RECIPE);

            var effects = PotionHelper.combineIngredients(ingredients);

            if (!effects.hasEffects())
                return Plan.no(NO_RECIPE);

            var made = new ItemStack(ModItems.POTION_ESSENCE.get());
            PotionHelper.addPotionContentsToStack(made, effects);

            if (!Match.makes(made, wanted))
                return Plan.no(OTHER_RESULT);

            return Ritual.free(inventory(level.getBlockEntity(pos))) ? Plan.of(null, places) : Plan.no(OCCUPIED);
        }

        @Override
        public @Nullable Component run(RitualJob job) {
            job.machine(ApothecaryMortarBlockEntity.class).usePestle(job.level);
            return null;
        }

        @Override
        public boolean catches(RitualJob job, ItemEntity item) {
            return item.position().distanceToSqr(job.pos.getCenter()) < 0.1 && ItemStack.isSameItemSameComponents(item.getItem(), job.wanted);
        }

        @Override
        public @Nullable List<ItemStack> result(RitualJob job) {
            return job.madeIfCaught();
        }
    }

    /**
     * Water, an essence, nether wart and what else, cooked over a fire and drawn off in three vials. The job holds everything and does what a
     * player would with it. A bucket of water in the pattern fills it, and comes back empty.
     */
    private static final class Cauldron implements Ritual {
        private static final int FULL = 3;

        private static CompoundTag saved(ServerLevel level, BlockPos pos) {
            return level.getBlockEntity(pos).saveWithoutMetadata(level.registryAccess());
        }

        private static boolean untouched(CompoundTag tag) {
            return !tag.getBoolean("hasNetherwart") && !tag.getBoolean("hasGunpowder") && !tag.getBoolean("hasDragonBreath") && tag.getInt("redstoneCount") == 0
                    && tag.getInt("glowstoneCount") == 0 && !PotionHelper.getPotionContentsFromCompoundTag(tag).hasEffects();
        }

        private static int count(List<ItemStack> inputs, net.minecraft.world.item.Item item) {
            return inputs.stream().filter(stack -> stack.is(item)).mapToInt(ItemStack::getCount).sum();
        }

        private static boolean vial(ItemStack stack) {
            return stack.is(ModItems.EMPTY_POTION_VIAL.get());
        }

        @Override
        public Plan plan(ServerLevel level, BlockPos pos, List<ItemStack> inputs, ItemStack wanted) {
            var limits = Config.COMMON.blocks.apothecaryCauldron;
            var essences = inputs.stream().filter(stack -> stack.getItem() instanceof PotionEssenceItem).toList();
            int redstone = count(inputs, Items.REDSTONE), glowstone = count(inputs, Items.GLOWSTONE_DUST), powder = count(inputs, Items.GUNPOWDER), breath = count(inputs, Items.DRAGON_BREATH);
            int water = count(inputs, Items.WATER_BUCKET), wart = count(inputs, Items.NETHER_WART), vials = count(inputs, ModItems.EMPTY_POTION_VIAL.get());
            var all = inputs.stream().mapToInt(ItemStack::getCount).sum();

            if (essences.size() != 1 || essences.getFirst().getCount() != 1 || wart != 1 || vials != FULL || powder > 1 || breath > powder || water > 1 || redstone > limits.redstoneLimit.get()
                    || glowstone > limits.glowstoneLimit.get() || all != 1 + redstone + glowstone + powder + breath + water + wart + vials)
                return Plan.no(NO_RECIPE);

            var made = new ItemStack(breath > 0 ? ModItems.LINGERING_POTION.get() : powder > 0 ? ModItems.SPLASH_POTION.get() : ModItems.POTION.get(), FULL);
            made.set(DataComponents.POTION_CONTENTS, PotionHelper.augmentPotionContents(essences.getFirst().get(DataComponents.POTION_CONTENTS), redstone, glowstone));

            if (!Match.makes(made, wanted))
                return Plan.no(OTHER_RESULT);

            var tag = saved(level, pos);

            if (!untouched(tag))
                return Plan.no(OCCUPIED);

            if (tag.getShort("liquidLevel") < FULL && water == 0)
                return Plan.no(Ritual.text("water"));

            // The essence first: nothing else goes in before it. The vials last, they are for what comes out.
            List<ItemStack> order = new ArrayList<>(inputs);
            order.sort(java.util.Comparator.comparingInt(stack -> stack.is(Items.WATER_BUCKET) ? 0 : stack.getItem() instanceof PotionEssenceItem ? 1 : vial(stack) ? 3 : 2));
            return new Plan(List.of(), order, null, null).gives(List.of(water > 0 && tag.getShort("liquidLevel") < FULL ? new ItemStack(Items.BUCKET) : ItemStack.EMPTY));
        }

        /** As if someone used that one item on it: what they have in hand and pockets afterwards. */
        private static List<ItemStack> use(RitualJob job, ItemStack one) {
            var hand = FakePlayerFactory.getMinecraft(job.level);
            hand.getInventory().clearContent();
            hand.setItemInHand(InteractionHand.MAIN_HAND, one);
            job.machine(ApothecaryCauldronBlockEntity.class).handleBlockActivation(job.level, hand, InteractionHand.MAIN_HAND, job.pos);
            List<ItemStack> has = new ArrayList<>();

            for (var i = 0; i < hand.getInventory().getContainerSize(); i++)
                if (!hand.getInventory().getItem(i).isEmpty())
                    has.add(hand.getInventory().getItem(i).copy());

            hand.getInventory().clearContent();
            return has;
        }

        @Override
        public @Nullable Component run(RitualJob job) {
            List<ItemStack> keeps = new ArrayList<>();

            for (var stack : job.held) {
                // With water in it the bucket stays full, and is handed back that way.
                if (stack.is(Items.BUCKET) || stack.is(Items.GLASS_BOTTLE) || stack.is(Items.WATER_BUCKET) && saved(job.level, job.pos).getShort("liquidLevel") >= FULL) {
                    keeps.add(stack);
                    continue;
                }

                for (; !stack.isEmpty(); stack.shrink(1)) {
                    var got = use(job, stack.copyWithCount(1));
                    var taken = got.stream().noneMatch(back -> ItemStack.isSameItemSameComponents(back, stack));

                    if (!taken) {
                        keeps.add(stack);
                        break;
                    }

                    for (var back : got)
                        (back.is(job.wanted.getItem()) ? job.caught : keeps).add(back);
                }
            }

            job.held.clear();
            job.held.addAll(keeps);
            return job.olderThan(100) && saved(job.level, job.pos).getInt("cookTime") == 0 && job.caught.isEmpty() ? Ritual.text("fire") : null;
        }

        @Override
        public @Nullable List<ItemStack> result(RitualJob job) {
            // Emptied by someone else, the vials would wait for ever.
            return job.looks > 1 && job.held.stream().anyMatch(Cauldron::vial) && untouched(saved(job.level, job.pos)) ? List.of() : job.madeIfCaught();
        }
    }
}
