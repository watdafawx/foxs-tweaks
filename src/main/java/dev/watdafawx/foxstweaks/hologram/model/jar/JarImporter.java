package dev.watdafawx.foxstweaks.hologram.model.jar;

import java.io.IOException;
import java.util.List;

import dev.watdafawx.foxstweaks.hologram.model.ModelData;

/** One kind of thing that can be taken out of a jar (blocks, items, GeckoLib models). See {@link JarImporters}. */
public interface JarImporter {
    /** Shown as the list's filter label, e.g. "Blocks". */
    String category();

    /** What this importer can offer from the source, sorted by name. Cheap: no models are built. */
    List<Entry> list(AssetSource source) throws IOException;

    /**
     * Builds one entry. {@code variant} is one of {@link Entry#variants()} or "" for the default; {@code tint} is the
     * RGB for tinted faces.
     */
    Result build(AssetSource source, Entry entry, String variant, int tint) throws IOException;

    record Entry(String id, String name, List<String> variants) {
    }

    /**
     * @param animation the model animation a new layer should start on, "" for none
     * @param warnings  what was left out, in words a player can read
     */
    record Result(ModelData model, String animation, List<String> warnings) {
    }
}
