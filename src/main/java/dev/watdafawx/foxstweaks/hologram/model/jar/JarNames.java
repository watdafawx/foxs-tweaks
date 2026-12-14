package dev.watdafawx.foxstweaks.hologram.model.jar;

import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Display names from a jar's own {@code lang/en_us.json}, falling back to the id made readable. */
final class JarNames {
    private final AssetSource source;
    private final Map<String, Map<String, String>> byNamespace = new HashMap<>();

    JarNames(AssetSource source) {
        this.source = source;
    }

    /** The first of {@code kinds} ("block", "item") the lang file names, e.g. {@code block.create.andesite_casing}. */
    String name(AssetId id, String... kinds) {
        Map<String, String> lang = lang(id.namespace());
        String key = id.path().replace('/', '.');
        for (String kind : kinds) {
            String name = lang.get(kind + "." + id.namespace() + "." + key);
            if (name != null && !name.isBlank())
                return strip(name);
        }
        return pretty(id.path());
    }

    private Map<String, String> lang(String namespace) {
        return this.byNamespace.computeIfAbsent(namespace, ns -> {
            Map<String, String> out = new HashMap<>();
            try {
                // Only the jar's own file: the fallback (vanilla) has nothing for a mod's namespace anyway.
                if (!this.source.list(ns, "lang/en_us.json", ".json").isEmpty()) {
                    JsonObject json = this.source.json(ns, "lang/en_us.json");
                    if (json != null)
                        for (Map.Entry<String, JsonElement> e : json.entrySet())
                            if (e.getValue().isJsonPrimitive())
                                out.put(e.getKey(), e.getValue().getAsString());
                }
            } catch (IOException | RuntimeException e) {
                // A broken lang file only costs the nice names.
            }
            return out;
        });
    }

    /** Drops {@code §} formatting codes, which would show as junk outside the game's text renderer. */
    private static String strip(String text) {
        return text.replaceAll("§.", "").trim();
    }

    /** {@code block/oak_log_top} -> "Oak Log Top". */
    static String pretty(String path) {
        String base = path.substring(path.lastIndexOf('/') + 1);
        StringBuilder out = new StringBuilder();
        for (String word : base.split("[_\\-.]+")) {
            if (word.isEmpty())
                continue;
            if (!out.isEmpty())
                out.append(' ');
            out.append(word.substring(0, 1).toUpperCase(Locale.ROOT)).append(word.substring(1));
        }
        return out.isEmpty() ? base : out.toString();
    }
}
