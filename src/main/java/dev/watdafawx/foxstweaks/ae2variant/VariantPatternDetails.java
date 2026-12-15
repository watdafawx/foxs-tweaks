package dev.watdafawx.foxstweaks.ae2variant;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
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
        this.primaryInput = AEItemKey.of(conv.primaryInput());
        this.output = AEItemKey.of(conv.output());
        this.inputCount = conv.inputCount();
        this.outputCount = conv.outputCount();

        // Unique virtual definition key per output+input pair so AE2's pattern maps never collide.
        ItemStack defStack = new ItemStack(definitionIcon);
        String keyTag = conv.source().name() + ":"
                + BuiltInRegistries.ITEM.getKey(conv.primaryInput()) + "->"
                + BuiltInRegistries.ITEM.getKey(conv.output());
        defStack.set(DataComponents.CUSTOM_NAME, Component.literal(keyTag));
        this.definition = AEItemKey.of(defStack);

        Set<AEKey> validSet = new HashSet<>();
        validSet.add(this.primaryInput);
        for (Item sub : conv.substitutes()) {
            validSet.add(AEItemKey.of(sub));
        }

        // Base first (AE2 crafts only the first listed input); then stocked substitutes, which AE2 can
        // extract but never crafts, so there are no cyclic sub-crafts across the group. Sorted by id so the
        // list (and equals/hashCode) is stable between rebuilds.
        List<Item> stockedSubs = new ArrayList<>();
        for (Item sub : conv.substitutes()) {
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

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof VariantPatternDetails other)) return false;
        return inputCount == other.inputCount
                && outputCount == other.outputCount
                && Objects.equals(primaryInput, other.primaryInput)
                && Objects.equals(output, other.output)
                && Objects.equals(possibleKeys, other.possibleKeys);
    }

    @Override
    public int hashCode() {
        return Objects.hash(primaryInput, output, inputCount, outputCount, possibleKeys);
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
