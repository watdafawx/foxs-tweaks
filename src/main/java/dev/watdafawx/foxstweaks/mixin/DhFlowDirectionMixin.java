package dev.watdafawx.foxstweaks.mixin;

import com.seibel.distanthorizons.core.dataObjects.render.bufferBuilding.FluidSurfaceUtil;
import com.seibel.distanthorizons.core.enums.EDhDirection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * DH 3.4.1 reads the flowing-water texture for a direction from an array that may only hold two of them, and the
 * exception loses the whole section. Those directions draw as still water instead.
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.dataObjects.render.bufferBuilding.ColumnRenderBufferBuilder", remap = false)
public abstract class DhFlowDirectionMixin {
    @Redirect(method = "makeLodRenderData", require = 0, at = @At(value = "INVOKE",
            target = "Lcom/seibel/distanthorizons/core/dataObjects/render/bufferBuilding/FluidSurfaceUtil;getFlowDirection(S)Lcom/seibel/distanthorizons/core/enums/EDhDirection;"))
    private static EDhDirection foxstweaks$onlyDrawableFlows(short cornerDrop) {
        var direction = FluidSurfaceUtil.getFlowDirection(cornerDrop);
        return direction != null && direction.compassIndex > 1 ? null : direction;
    }
}
