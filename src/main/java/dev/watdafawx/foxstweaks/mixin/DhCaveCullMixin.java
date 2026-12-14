package dev.watdafawx.foxstweaks.mixin;

import com.seibel.distanthorizons.core.dataObjects.fullData.sources.FullDataSourceV2;
import com.seibel.distanthorizons.core.dataObjects.render.columnViews.ColumnRenderView;
import com.seibel.distanthorizons.core.util.FullDataPointUtil;
import com.seibel.distanthorizons.core.wrapperInterfaces.world.IClientLevelWrapper;
import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.client.compat.DistantHorizonsCaves;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * DH culls a block as cave when its sky light is 0, so reporting 1 for a tall unlit space keeps it open. Only the
 * first read is changed; 1 in 15 is not visible in the lighting. See {@link DistantHorizonsCaves}.
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.dataObjects.transformers.FullDataToRenderDataTransformer", remap = false)
public abstract class DhCaveCullMixin {
    @Redirect(method = "setRenderColumnView", require = 0,
            at = @At(value = "INVOKE", ordinal = 0,
                    target = "Lcom/seibel/distanthorizons/core/util/FullDataPointUtil;getSkyLight(J)I"))
    private static int foxstweaks$keepCavernsOpen(long point, IClientLevelWrapper level, boolean ignoreNonColliding,
            FullDataSourceV2 source, int x, int z, ColumnRenderView view, LongArrayList column) {
        int light = FullDataPointUtil.getSkyLight(point);
        if (light != 0 || !Config.DH_NO_STREAKS.get()
                || !DistantHorizonsCaves.isTallSpace(source, column, point))
            return light;

        return 1;
    }
}
