package dev.watdafawx.foxstweaks.ae2variant;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.IPatternDetailsDecoder;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Dynamic AE2 {@link IPatternDetails} representing one block-variant conversion.
 *
 * <p>Primary input is always the group's canonical base block, listed first, and it is the only item AE2
 * ever tries to craft for this input (nothing outputs it, so AE2 never recurses into other variants).
 * Other group members that are <em>currently in ME storage</em> are listed after it, because AE2 only
 * extracts items named in {@link IInput#getPossibleInputs()}. The crafter rebuilds its patterns when
 * that stocked set changes.
 */
public final class VariantPatternDetails implements IPatternDetails {
    private static final int MAX_LISTED_SUBS = 48;
    private static final String DEFINITION_KEY = "foxstweaks_variant_pattern";

    private final AEItemKey definition;
    private final AEItemKey primaryInput;
    private final AEItemKey output;
    private final int inputCount;
    private final int outputCount;
    private final IInput[] inputs;
    private final List<GenericStack> outputs;
    private final List<GenericStack> possibleKeys;

    public VariantPatternDetails(
            Item definitionIcon, VariantRegistry.VariantConversion conv, Set<Item> stocked) {
        this(definitionIcon, conv.source().name(), conv.primaryInput(), conv.output(),
                conv.inputCount(), conv.outputCount(), conv.substitutes(), stocked);
    }

    private VariantPatternDetails(Item definitionIcon, String source, Item input, Item result,
            int inputCount, int outputCount, List<Item> substitutes, Set<Item> stocked) {
        this.primaryInput = AEItemKey.of(input);
        this.output = AEItemKey.of(result);
        this.inputCount = inputCount;
        this.outputCount = outputCount;

        Set<AEKey> validSet = new HashSet<>();
        validSet.add(this.primaryInput);
        for (Item sub : substitutes) {
            validSet.add(AEItemKey.of(sub));
        }

        // Base first (AE2 crafts only the first listed input); then stocked substitutes, which AE2 can
        // extract but never crafts, so there are no cyclic sub-crafts across the group. Sorted by id so the
        // list is stable between rebuilds.
        List<Item> stockedSubs = new ArrayList<>();
        for (Item sub : substitutes) {
            if (stocked.contains(sub)) stockedSubs.add(sub);
        }
        stockedSubs.sort(Comparator.comparing(i -> BuiltInRegistries.ITEM.getKey(i).toString()));
        if (stockedSubs.size() > MAX_LISTED_SUBS) {
            stockedSubs = stockedSubs.subList(0, MAX_LISTED_SUBS);
        }
        GenericStack[] possible = new GenericStack[1 + stockedSubs.size()];
        possible[0] = new GenericStack(this.primaryInput, this.inputCount);
        for (int i = 0; i < stockedSubs.size(); i++) {
            possible[i + 1] = new GenericStack(AEItemKey.of(stockedSubs.get(i)), this.inputCount);
        }
        this.possibleKeys = List.of(possible);

        this.definition = encode(definitionIcon, source, stockedSubs);
        this.inputs = new IInput[]{new VariantInput(possible, this.inputCount, validSet)};
        this.outputs = Collections.singletonList(new GenericStack(this.output, this.outputCount));
    }

    @Override
    public AEItemKey getDefinition() {
        return definition;
    }

    @Override
    public IInput[] getInputs() {
        return inputs;
    }

    @Override
    public List<GenericStack> getOutputs() {
        return outputs;
    }

    /**
     * Base, output and counts only. A running job looks its provider up by the pattern it started with, so the
     * stocked substitutes (which change whenever storage does) must not be part of the identity, or the job
     * waits forever after the next rebuild.
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof VariantPatternDetails other)) return false;
        return inputCount == other.inputCount
                && outputCount == other.outputCount
                && Objects.equals(primaryInput, other.primaryInput)
                && Objects.equals(output, other.output);
    }

    @Override
    public int hashCode() {
        return Objects.hash(primaryInput, output, inputCount, outputCount);
    }

    /**
     * AE2 saves a crafting job as its patterns' definition keys and drops any it cannot decode, so the
     * definition carries everything needed to rebuild this pattern.
     */
    private AEItemKey encode(Item icon, String source, List<Item> stockedSubs) {
        var tag = new CompoundTag();
        tag.putString("Source", source);
        tag.putString("In", id(primaryInput.getItem()));
        tag.putString("Out", id(output.getItem()));
        tag.putInt("InCount", inputCount);
        tag.putInt("OutCount", outputCount);
        var subs = new ListTag();
        for (Item sub : stockedSubs) subs.add(StringTag.valueOf(id(sub)));
        tag.put("Subs", subs);
        var root = new CompoundTag();
        root.put(DEFINITION_KEY, tag);

        var stack = new ItemStack(icon);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(source + ":" + tag.getString("In") + "->" + tag.getString("Out")));
        return AEItemKey.of(stack);
    }

    private static String id(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    private static Item item(String id) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
    }

    /** Rebuilds patterns from saved crafting jobs. */
    public static final class Decoder implements IPatternDetailsDecoder {
        @Override
        public boolean isEncodedPattern(ItemStack stack) {
            var data = stack.get(DataComponents.CUSTOM_DATA);
            return data != null && data.contains(DEFINITION_KEY);
        }

        @Override
        public IPatternDetails decodePattern(AEItemKey what, Level level) {
            if (what == null) return null;
            var data = what.toStack().get(DataComponents.CUSTOM_DATA);
            if (data == null || !data.contains(DEFINITION_KEY)) return null;

            var tag = data.copyTag().getCompound(DEFINITION_KEY);
            Item input = item(tag.getString("In"));
            Item result = item(tag.getString("Out"));
            if (input == Items.AIR || result == Items.AIR) return null;

            var subs = new ArrayList<Item>();
            for (var entry : tag.getList("Subs", Tag.TAG_STRING)) {
                Item sub = item(entry.getAsString());
                if (sub != Items.AIR) subs.add(sub);
            }
            return new VariantPatternDetails(what.getItem(), tag.getString("Source"), input, result,
                    tag.getInt("InCount"), tag.getInt("OutCount"), subs, new HashSet<>(subs));
        }
    }

    private record VariantInput(
            GenericStack[] possibleInputs,
            long multiplier,
            Set<AEKey> validKeys) implements IInput {

        @Override
        public GenericStack[] getPossibleInputs() {
            return possibleInputs;
        }

        @Override
        public long getMultiplier() {
            return multiplier;
        }

        @Override
        public boolean isValid(AEKey input, Level level) {
            return validKeys.contains(input);
        }

        @Override
        public AEKey getRemainingKey(AEKey template) {
            return null;
        }
    }
}
