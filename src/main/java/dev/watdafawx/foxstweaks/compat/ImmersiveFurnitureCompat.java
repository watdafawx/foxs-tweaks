package dev.watdafawx.foxstweaks.compat;

import net.conczin.immersive_furniture.block.BaseFurnitureBlock;
import net.conczin.immersive_furniture.block.Blocks;
import net.conczin.immersive_furniture.block.FurnitureProxyBlock;
import net.conczin.immersive_furniture.block.entity.FurnitureBlockEntity;
import net.conczin.immersive_furniture.data.FurnitureData;
import net.conczin.immersive_furniture.data.FurnitureDataManager;
import net.conczin.immersive_furniture.item.FurnitureItem;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;

/**
 * Isolated optional integration for Immersive Furniture (common/server side).
 * Only load this class when {@code ModList.get().isLoaded("immersive_furniture")} is true.
 */
public final class ImmersiveFurnitureCompat {
    public record PlacedFurniture(BlockState state, CompoundTag beData, @Nullable String name) {
    }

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

    /** Human-readable furniture name (e.g. "lil' train [Red]") for Grab mode / labels, or null if not furniture. */
    @Nullable
    public static String displayName(Level level, BlockPos pos, BlockState state) {
        BlockPos base = resolveBasePos(level, pos, state);
        BlockState baseState = base.equals(pos) ? state : level.getBlockState(base);
        if (baseState.getBlock() instanceof BaseFurnitureBlock bfb) {
            FurnitureData data = bfb.getData(baseState, level, base);
            if (data != null && data.name != null && !data.name.isBlank())
                return data.name;
        }
        return null;
    }

    /**
     * Extracts an offhand {@link FurnitureItem}'s {@link FurnitureData} into an entity-backed furniture state + BE tag
     * so holding any custom Immersive Furniture item in offhand + RClicking with the Wand projects the exact piece.
     */
    @Nullable
    public static PlacedFurniture fromItem(ItemStack stack, Player player) {
        if (!(stack.getItem() instanceof FurnitureItem))
            return null;
        FurnitureData data = FurnitureItem.getData(stack);
        if (data == null)
            return null;
        BlockState state = Blocks.FURNITURE_ENTITY.defaultBlockState()
                .setValue(BaseFurnitureBlock.FACING, player.getDirection().getOpposite());
        CompoundTag beData = encodeFurnitureTag(data);
        String name = data.name != null && !data.name.isBlank() ? data.name : null;
        return new PlacedFurniture(state, beData, name);
    }

    /**
     * Builds a compact BE tag for a {@link FurnitureData}. Detailed furniture pieces (with baked textures or many
     * elements) easily exceed {@code Holograms.MAX_DATA_BYTES} (64 KB), which would make {@code HologramLayer} drop
     * the tag silently. Storing {@code FurnitureHash} (~40 bytes) lets Immersive Furniture resolve the full piece from
     * its own hash store/server sync while staying well under the cap.
     */
    public static CompoundTag encodeFurnitureTag(FurnitureData data) {
        CompoundTag beData = new CompoundTag();
        String hash = data.getHash();
        if (hash != null && !hash.isEmpty()) {
            try {
                FurnitureDataManager.saveHashData(data);
            } catch (Throwable ignored) {
            }
            beData.putString(FurnitureBlockEntity.FURNITURE_HASH, hash);
        }
        CompoundTag full = data.toTag();
        if (full.sizeInBytes() < 48 * 1024)
            beData.put(FurnitureBlockEntity.FURNITURE, full);
        return beData;
    }
}
