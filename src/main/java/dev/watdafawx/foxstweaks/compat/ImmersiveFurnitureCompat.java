package dev.watdafawx.foxstweaks.compat;

import net.conczin.immersive_furniture.block.FurnitureProxyBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Isolated optional integration for Immersive Furniture (common/server side).
 * Only load this class when {@code ModList.get().isLoaded("immersive_furniture")} is true.
 */
public final class ImmersiveFurnitureCompat {
    private ImmersiveFurnitureCompat() {
    }

    /**
     * Multi-block Immersive Furniture places invisible {@link FurnitureProxyBlock} cells around the real base block.
     * Clicking any proxy cell with the Hologram Wand resolves back to the base furniture block so the hologram
     * captures the actual piece instead of an empty proxy.
     */
    public static BlockPos resolveBasePos(Level level, BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof FurnitureProxyBlock proxy) {
            BlockPos base = proxy.getBasePos(state, pos);
            if (base != null && level.isLoaded(base))
                return base;
        }
        return pos;
    }
}
