package dev.watdafawx.foxstweaks.hologram.model.jar;

import java.io.IOException;

/** Geometry for one custom model {@code loader}. Register implementations in {@link LoaderBakers}. */
public interface LoaderBaker {
    boolean handles(String loader);

    /** Adds the model's geometry: through {@link BakeContext#quad} or by baking child models. */
    void bake(ResolvedModel model, BakeContext context) throws IOException;
}
