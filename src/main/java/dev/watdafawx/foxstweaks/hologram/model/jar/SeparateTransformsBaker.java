package dev.watdafawx.foxstweaks.hologram.model.jar;

import java.io.IOException;

/** Export the geometry used outside the item display perspectives. */
public final class SeparateTransformsBaker implements LoaderBaker {
    public boolean handles(String loader) {
        return loader.equals("neoforge:separate_transforms") || loader.equals("forge:separate_transforms");
    }

    public void bake(ResolvedModel model, BakeContext context) throws IOException {
        if (!model.geometry().has("base"))
            throw new IOException("Separate transforms model requires base: " + model.name());
        context.bake(context.resolver().resolve(model.geometry().getAsJsonObject("base"), model));
    }
}
