package dev.watdafawx.foxstweaks.mixin;

import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

import javax.annotation.Nullable;

@Mixin(targets = "net.minecraft.world.level.block.state.BlockBehaviour$BlockStateBase$Cache")
public interface BlockStateCacheAccessor {
    @Accessor("solidRender")
    boolean foxstweaks$isSolidRender();

    @Accessor("propagatesSkylightDown")
    boolean foxstweaks$propagatesSkylightDown();

    @Accessor("lightBlock")
    int foxstweaks$getLightBlock();

    @Nullable
    @Accessor("occlusionShapes")
    VoxelShape[] foxstweaks$getOcclusionShapes();

    @Mutable
    @Accessor("occlusionShapes")
    void foxstweaks$setOcclusionShapes(@Nullable VoxelShape[] occlusionShapes);

    @Accessor("collisionShape")
    VoxelShape foxstweaks$getCollisionShape();

    @Mutable
    @Accessor("collisionShape")
    void foxstweaks$setCollisionShape(VoxelShape collisionShape);

    @Accessor("largeCollisionShape")
    boolean foxstweaks$isLargeCollisionShape();

    @Accessor("faceSturdy")
    boolean[] foxstweaks$getFaceSturdy();

    @Mutable
    @Accessor("faceSturdy")
    void foxstweaks$setFaceSturdy(boolean[] faceSturdy);

    @Accessor("isCollisionShapeFullBlock")
    boolean foxstweaks$isCollisionShapeFullBlock();
}
