package dev.watdafawx.foxstweaks.hologram.model.jar;

import java.util.List;

/** The custom model loaders that can be read from a jar. */
public final class LoaderBakers {
    private static final List<LoaderBaker> ALL = List.of(new CompositeBaker(), new ObjBaker(), new SeparateTransformsBaker());

    private LoaderBakers() {
    }

    public static LoaderBaker find(String loader) {
        for (LoaderBaker baker : ALL)
            if (baker.handles(loader))
                return baker;
        return null;
    }
}
