package dev.watdafawx.foxstweaks.mixin;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.shapes.SliceShape;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(SliceShape.class)
public interface SliceShapeAccessor {
    @Accessor("delegate")
    VoxelShape foxstweaks$getDelegate();

    @Mutable
    @Accessor("delegate")
    void foxstweaks$setDelegate(VoxelShape delegate);

    @Accessor("axis")
    Direction.Axis foxstweaks$getAxis();
}
