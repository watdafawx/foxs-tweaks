package dev.watdafawx.foxstweaks.wires.carry;

import com.hollingsworth.arsnouveau.api.source.ISourceCap;
import com.hollingsworth.arsnouveau.setup.registry.CapabilityRegistry;

import dev.watdafawx.foxstweaks.wires.Kind;
import net.minecraft.core.Direction;
import net.neoforged.neoforge.capabilities.BlockCapability;

/** Ars Nouveau. */
final class Source extends Single {
    private record Jar(ISourceCap handler) implements Store {
        @Override
        public int slots() {
            return 1;
        }

        @Override
        public Object at(int slot) {
            return handler.canExtract() && handler.getSource() > 0 ? Kind.SOURCE : null;
        }

        @Override
        public long amount(int slot) {
            return handler.getSource();
        }

        @Override
        public int take(int slot, Object what, int amount, boolean simulate) {
            return handler.extractSource(amount, simulate);
        }

        @Override
        public int put(Object what, int amount, boolean simulate) {
            return handler.receiveSource(amount, simulate);
        }
    }

    Source() {
        super(Kind.SOURCE);
    }

    @Override
    public BlockCapability<?, Direction> capability() {
        return CapabilityRegistry.SOURCE_CAPABILITY;
    }

    @Override
    public Store store(Object handler) {
        return new Jar((ISourceCap) handler);
    }
}
