package dev.watdafawx.foxstweaks.mixin;

import net.minecraft.world.phys.shapes.DiscreteVoxelShape;
import net.minecraft.world.phys.shapes.SubShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(SubShape.class)
public interface SubShapeAccessor {
    @Accessor("parent")
    DiscreteVoxelShape foxstweaks$getParent();

    @Mutable
    @Accessor("parent")
    void foxstweaks$setParent(DiscreteVoxelShape parent);

    @Accessor("startX")
    int foxstweaks$getStartX();

    @Accessor("startY")
    int foxstweaks$getStartY();

    @Accessor("startZ")
    int foxstweaks$getStartZ();

    @Accessor("endX")
    int foxstweaks$getEndX();

    @Accessor("endY")
    int foxstweaks$getEndY();

    @Accessor("endZ")
    int foxstweaks$getEndZ();
}
