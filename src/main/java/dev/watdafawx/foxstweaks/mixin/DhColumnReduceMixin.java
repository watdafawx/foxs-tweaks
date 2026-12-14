package dev.watdafawx.foxstweaks.mixin;

import com.seibel.distanthorizons.core.util.RenderDataPointReducingList;
import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.client.compat.DistantHorizonsColumns;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces the last three steps of DH's column reduction, the ones that can stretch a layer across open sky. The two
 * before them only join layers that touch. See {@link DistantHorizonsColumns}.
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.util.RenderDataPointReducingList", remap = false)
public abstract class DhColumnReduceMixin {
    @Shadow
    private boolean dropModelSegments(int max) {
        throw new AssertionError();
    }

    @Inject(method = "reduce", require = 0, cancellable = true,
            at = @At(value = "INVOKE",
                    target = "Lcom/seibel/distanthorizons/core/util/RenderDataPointReducingList;removeLeastImportantSegments(I)Z"))
    private void foxstweaks$keepSkyOpen(int max, CallbackInfo ci) {
        // A limit of one is DH's height map mode, where a solid column is the point.
        if (max < 2 || !Config.DH_NO_STREAKS.get())
            return;

        // Everything else is left to DH: its own steps draw ordinary terrain well, and these did not.
        var list = (RenderDataPointReducingList) (Object) this;
        if (!DistantHorizonsColumns.hasOpenSky(list))
            return;

        dropModelSegments(max);
        DistantHorizonsColumns.reduce(list, max);
        ci.cancel();
    }
}
