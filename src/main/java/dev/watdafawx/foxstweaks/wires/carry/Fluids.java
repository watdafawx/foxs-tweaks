package dev.watdafawx.foxstweaks.wires.carry;

import java.util.Optional;

import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.FluidUtil;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;

final class Fluids implements Carrier {
    private record Tanks(IFluidHandler handler) implements Store {
        @Override
        public int slots() {
            return handler.getTanks();
        }

        @Override
        public Object at(int slot) {
            var stack = handler.getFluidInTank(slot);
            return stack.isEmpty() ? null : stack;
        }

        @Override
        public long amount(int slot) {
            return handler.getFluidInTank(slot).getAmount();
        }

        @Override
        public int take(int slot, Object what, int amount, boolean simulate) {
            return handler.drain(((FluidStack) what).copyWithAmount(amount), action(simulate)).getAmount();
        }

        @Override
        public int put(Object what, int amount, boolean simulate) {
            return handler.fill(((FluidStack) what).copyWithAmount(amount), action(simulate));
        }

        private static FluidAction action(boolean simulate) {
            return simulate ? FluidAction.SIMULATE : FluidAction.EXECUTE;
        }
    }

    @Override
    public BlockCapability<?, Direction> capability() {
        return Capabilities.FluidHandler.BLOCK;
    }

    @Override
    public Store store(Object handler) {
        return new Tanks((IFluidHandler) handler);
    }

    @Override
    public Object type(Object what) {
        return ((FluidStack) what).getFluid();
    }

    @Override
    public Object of(Object type) {
        return new FluidStack((Fluid) type, 1);
    }

    @Override
    public Object copy(Object what) {
        return ((FluidStack) what).copyWithAmount(1);
    }

    @Override
    public boolean same(Object a, Object b) {
        return FluidStack.isSameFluidSameComponents((FluidStack) a, (FluidStack) b);
    }

    @Override
    public Tag save(Object what, HolderLookup.Provider registries) {
        return ((FluidStack) what).save(registries);
    }

    @Override
    public Optional<?> load(Tag tag, HolderLookup.Provider registries) {
        return tag == null ? Optional.empty() : FluidStack.parse(registries, tag);
    }

    @Override
    public Registry<?> registry() {
        return BuiltInRegistries.FLUID;
    }

    @Override
    public Component name(Object type) {
        return ((Fluid) type).getFluidType().getDescription();
    }

    @Override
    public Object named(ItemStack stack) {
        return FluidUtil.getFluidContained(stack).filter(f -> !f.isEmpty()).map(FluidStack::getFluid).orElse(null);
    }
}
