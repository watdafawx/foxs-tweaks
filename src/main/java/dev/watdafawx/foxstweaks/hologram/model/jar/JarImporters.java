package dev.watdafawx.foxstweaks.hologram.model.jar;

import java.util.List;

/** Every importer the jar browser offers, in the order shown. */
public final class JarImporters {
    public static final List<JarImporter> ALL = List.of(new BlockImporter(), new ItemImporter(), new GeckoImporter());

    private JarImporters() {
    }
}
