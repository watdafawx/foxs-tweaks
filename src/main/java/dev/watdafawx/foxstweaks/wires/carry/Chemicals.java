package dev.watdafawx.foxstweaks.wires.carry;

import java.util.Optional;

import mekanism.api.Action;
import mekanism.api.MekanismAPI;
import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.IChemicalHandler;
import mekanism.common.capabilities.Capabilities;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.BlockCapability;

/** Mekanism. */
final class Chemicals implements Carrier {
    private record Tanks(IChemicalHandler handler) implements Store {
        @Override
        public int slots() {
            return handler.getChemicalTanks();
        }

        @Override
        public Object at(int slot) {
            var stack = handler.getChemicalInTank(slot);
            return stack.isEmpty() ? null : stack;
        }

        @Override
        public long amount(int slot) {
            return handler.getChemicalInTank(slot).getAmount();
        }

        @Override
        public int take(int slot, Object what, int amount, boolean simulate) {
            return (int) handler.extractChemical(((ChemicalStack) what).copyWithAmount(amount), Action.get(!simulate)).getAmount();
        }

        @Override
        public int put(Object what, int amount, boolean simulate) {
            return (int) (amount - handler.insertChemical(((ChemicalStack) what).copyWithAmount(amount), Action.get(!simulate)).getAmount());
        }
    }

    @Override
    public BlockCapability<?, Direction> capability() {
        return Capabilities.CHEMICAL.block();
    }

    @Override
    public Store store(Object handler) {
        return new Tanks((IChemicalHandler) handler);
    }

    @Override
    public Object type(Object what) {
        return ((ChemicalStack) what).getChemical();
    }

    @Override
    public Object of(Object type) {
        return new ChemicalStack((Chemical) type, 1);
    }

    @Override
    public Object copy(Object what) {
        return ((ChemicalStack) what).copyWithAmount(1);
    }

    @Override
    public boolean same(Object a, Object b) {
        return ChemicalStack.isSameChemical((ChemicalStack) a, (ChemicalStack) b);
    }

    @Override
    public Tag save(Object what, HolderLookup.Provider registries) {
        return ((ChemicalStack) what).save(registries);
    }

    @Override
    public Optional<?> load(Tag tag, HolderLookup.Provider registries) {
        return tag == null ? Optional.empty() : ChemicalStack.parse(registries, tag);
    }

    @Override
    public Registry<?> registry() {
        return MekanismAPI.CHEMICAL_REGISTRY;
    }

    @Override
    public Component name(Object type) {
        return ((Chemical) type).getTextComponent();
    }

    @Override
    public Object named(ItemStack stack) {
        var handler = stack.getCapability(Capabilities.CHEMICAL.item());

        for (var i = 0; handler != null && i < handler.getChemicalTanks(); i++)
            if (!handler.getChemicalInTank(i).isEmpty())
                return handler.getChemicalInTank(i).getChemical();

        return null;
    }
}
