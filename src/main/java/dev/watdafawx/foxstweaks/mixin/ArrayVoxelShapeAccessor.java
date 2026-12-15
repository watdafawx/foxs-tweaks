package dev.watdafawx.foxstweaks.mixin;

import it.unimi.dsi.fastutil.doubles.DoubleList;
import net.minecraft.world.phys.shapes.ArrayVoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ArrayVoxelShape.class)
public interface ArrayVoxelShapeAccessor {
    @Accessor("xs")
    DoubleList foxstweaks$getXs();

    @Mutable
    @Accessor("xs")
    void foxstweaks$setXs(DoubleList xs);

    @Accessor("ys")
    DoubleList foxstweaks$getYs();

    @Mutable
    @Accessor("ys")
    void foxstweaks$setYs(DoubleList ys);

    @Accessor("zs")
    DoubleList foxstweaks$getZs();

    @Mutable
    @Accessor("zs")
    void foxstweaks$setZs(DoubleList zs);
}
