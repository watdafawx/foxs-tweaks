package dev.watdafawx.foxstweaks.wires.engine;

import org.jetbrains.annotations.Nullable;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import dev.watdafawx.foxstweaks.wires.Kind;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.fluids.FluidStack;

/** How AE2 names what a kind of wire carries. Chemicals, Source and power need an addon each, whose classes are only named in {@link #of}. */
interface MeKeys {
    @Nullable AEKey key(Object what);

    /** The other way round, or null for a key of another kind. */
    @Nullable Object what(AEKey key);

    /** Null when ME storage cannot hold that kind here. */
    static @Nullable MeKeys of(Kind kind) {
        return switch (kind) {
            case ITEM -> new Items();
            case FLUID -> new Fluids();
            case ENERGY -> ModList.get().isLoaded("appflux") ? new MeFlux() : null;
            // A soul wire moves nothing: WireSouls takes its souls itself.
            case REDSTONE, SOUL -> null;
            case CHEMICAL -> ModList.get().isLoaded("appmek") ? new MeChemicals() : null;
            case SOURCE -> ModList.get().isLoaded("arseng") ? new MeSource() : null;
        };
    }

    final class Items implements MeKeys {
        @Override
        public AEKey key(Object what) {
            return AEItemKey.of((ItemStack) what);
        }

        @Override
        public Object what(AEKey key) {
            return key instanceof AEItemKey item ? item.toStack(1) : null;
        }
    }

    final class Fluids implements MeKeys {
        @Override
        public AEKey key(Object what) {
            return AEFluidKey.of((FluidStack) what);
        }

        @Override
        public Object what(AEKey key) {
            return key instanceof AEFluidKey fluid ? fluid.toStack(1) : null;
        }
    }
}
