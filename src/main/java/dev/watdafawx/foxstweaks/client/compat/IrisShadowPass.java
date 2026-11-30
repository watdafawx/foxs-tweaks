package dev.watdafawx.foxstweaks.client.compat;

import net.irisshaders.iris.api.v0.IrisApi;
import net.neoforged.fml.ModList;

/**
 * True while Iris draws its shadow map. Iris posts {@code RenderLevelStageEvent} from inside that pass, so any
 * overlay (wireframes, previews) drawn from a level stage event must skip it or it casts a shadow. The only class
 * that asks Iris about the shadow pass; reached only behind the {@code ModList} check.
 */
public final class IrisShadowPass {
    private static final boolean IRIS = ModList.get().isLoaded("iris");

    private IrisShadowPass() {
    }

    public static boolean active() {
        if (!IRIS)
            return false;
        try {
            return Impl.active();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Nested so IrisApi is only resolved when Iris is present. */
    private static final class Impl {
        static boolean active() {
            return IrisApi.getInstance().isRenderingShadowPass();
        }
    }
}
