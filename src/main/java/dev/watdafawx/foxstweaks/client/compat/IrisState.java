package dev.watdafawx.foxstweaks.client.compat;

import net.irisshaders.iris.api.v0.IrisApi;
import net.neoforged.fml.ModList;

/** The only door from hologram rendering into Iris; every call is behind {@code isLoaded("iris")}. */
public final class IrisState {
    private static final boolean LOADED = ModList.get().isLoaded("iris");

    private IrisState() {
    }

    /** True while a shader pack is actually rendering the world. */
    public static boolean shadersActive() {
        if (!LOADED)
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
            return IrisApi.getInstance().isShaderPackInUse();
        }
    }
}
