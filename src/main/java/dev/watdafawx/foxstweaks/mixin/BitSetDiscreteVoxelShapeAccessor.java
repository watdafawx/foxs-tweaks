package dev.watdafawx.foxstweaks.mixin;

import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.BitSet;

@Mixin(BitSetDiscreteVoxelShape.class)
public interface BitSetDiscreteVoxelShapeAccessor {
    @Accessor("storage")
    BitSet foxstweaks$getStorage();

    @Accessor("xMin")
    int foxstweaks$getXMin();

    @Accessor("yMin")
    int foxstweaks$getYMin();

    @Accessor("zMin")
    int foxstweaks$getZMin();

    @Accessor("xMax")
    int foxstweaks$getXMax();

    @Accessor("yMax")
    int foxstweaks$getYMax();

    @Accessor("zMax")
    int foxstweaks$getZMax();
}
