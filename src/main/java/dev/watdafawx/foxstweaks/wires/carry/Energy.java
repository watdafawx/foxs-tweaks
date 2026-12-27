package dev.watdafawx.foxstweaks.wires.carry;

import dev.watdafawx.foxstweaks.wires.Kind;
import net.minecraft.core.Direction;
import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;

final class Energy extends Single {
    private record Battery(IEnergyStorage handler) implements Store {
        @Override
        public int slots() {
            return 1;
        }

        @Override
        public Object at(int slot) {
            return handler.canExtract() && handler.getEnergyStored() > 0 ? Kind.ENERGY : null;
        }

        @Override
        public long amount(int slot) {
            return handler.getEnergyStored();
        }

        @Override
        public int take(int slot, Object what, int amount, boolean simulate) {
            return handler.extractEnergy(amount, simulate);
        }

        @Override
        public int put(Object what, int amount, boolean simulate) {
            return handler.receiveEnergy(amount, simulate);
        }
    }

    Energy() {
        super(Kind.ENERGY);
    }

    @Override
    public BlockCapability<?, Direction> capability() {
        return Capabilities.EnergyStorage.BLOCK;
    }

    @Override
    public Store store(Object handler) {
        return new Battery((IEnergyStorage) handler);
    }
}
