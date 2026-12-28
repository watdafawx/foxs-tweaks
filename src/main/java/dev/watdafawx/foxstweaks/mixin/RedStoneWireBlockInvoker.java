package dev.watdafawx.foxstweaks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RedStoneWireBlock;

/** How strong dust would be, for {@code WireSignals}. */
@Mixin(RedStoneWireBlock.class)
public interface RedStoneWireBlockInvoker {
    @Invoker("calculateTargetStrength")
    int foxstweaks$targetStrength(Level level, BlockPos pos);
}
