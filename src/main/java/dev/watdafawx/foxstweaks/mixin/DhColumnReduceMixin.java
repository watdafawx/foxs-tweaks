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
 * Takes over DH's column reduction for any column with open sky under something: none of DH's steps may run there,
 * since its merge steps can join a roof and a floor as well as its later ones. Other columns stay with DH, and a
 * column DH still stretches across open sky is logged (see {@link DistantHorizonsColumns#checkReduced}).
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.util.RenderDataPointReducingList", remap = false)
public abstract class DhColumnReduceMixin {
    @Shadow
    private boolean dropModelSegments(int max) {
        throw new AssertionError();
    }

    @Inject(method = "reduce", require = 0, cancellable = true, at = @At("HEAD"))
    private void foxstweaks$keepSkyOpen(int max, CallbackInfo ci) {
        var list = (RenderDataPointReducingList) (Object) this;
        DistantHorizonsColumns.reached++;
        // A limit of one is DH's height map mode, where a solid column is the point.
        if (max < 2 || list.getSizeWithoutAir() <= max || !Config.DH_NO_STREAKS.get())
            return;

        DistantHorizonsColumns.snapshot(list);
        if (!DistantHorizonsColumns.hasOpenSky(list))
            return;

        dropModelSegments(max);
        DistantHorizonsColumns.reduce(list, max);
        DistantHorizonsColumns.applied++;
        DistantHorizonsColumns.checkReduced(list, max, "ours");
        ci.cancel();
    }

    @Inject(method = "reduce", require = 0, at = @At("RETURN"))
    private void foxstweaks$checkDh(int max, CallbackInfo ci) {
        if (max >= 2 && Config.DH_NO_STREAKS.get())
            DistantHorizonsColumns.checkReduced((RenderDataPointReducingList) (Object) this, max, "dh");
    }
}
