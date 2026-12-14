package dev.watdafawx.foxstweaks.hologram.model.jar;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import org.joml.Matrix4f;

import dev.watdafawx.foxstweaks.hologram.model.ModelData;

/**
 * Blocks, from {@code blockstates/*.json}. A {@code variants} file offers its keys; a {@code multipart} file has no
 * list of states (the properties live in code), so the states are pieced together from its conditions: a plain
 * default, everything connected, and each property changed on its own.
 */
public final class BlockImporter implements JarImporter {
    private static final int MAX_VARIANTS = 64;
    /** Values that make a good resting state, best first: closed, unpowered, bottom half, facing north. */
    private static final List<String> RESTING = List.of("false", "none", "bottom", "lower", "floor", "north", "y",
            "straight", "single", "0", "normal", "low", "side");

    @Override
    public String category() {
        return "Blocks";
    }

    @Override
    public List<Entry> list(AssetSource source) throws IOException {
        JarNames names = new JarNames(source);
        List<Entry> out = new ArrayList<>();
        for (String ns : source.namespaces()) {
            for (String path : source.list(ns, "blockstates/", ".json")) {
                AssetId id = new AssetId(ns, path.substring("blockstates/".length(), path.length() - ".json".length()));
                try {
                    JsonObject json = source.json(ns, path);
                    if (json == null)
                        continue;
                    out.add(new Entry(id.toString(), names.name(id, "block"), variants(json)));
                } catch (IOException | RuntimeException e) {
                    // A broken blockstate file is left out of the list rather than failing the whole jar.
                }
            }
        }
        out.sort(Comparator.comparing(Entry::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Entry::id));
        return out;
    }

    @Override
    public Result build(AssetSource source, Entry entry, String variant, int tint) throws IOException {
        AssetId id = AssetId.parse(entry.id());
        JsonObject json = source.json(id.namespace(), "blockstates/" + id.path() + ".json");
        if (json == null)
            throw new IOException("Missing blockstate " + id);
        BakeContext context = new BakeContext(source);
        context.tint(tint);
        if (json.has("variants") && json.get("variants").isJsonObject()) {
            JsonObject variants = json.getAsJsonObject("variants");
            String key = variant.isEmpty() || !variants.has(variant) ? restingKey(variants) : variant;
            if (key == null)
                throw new IOException(entry.name() + " has no variants");
            apply(context, variants.get(key), null);
            // A door or a tall plant is two blocks: draw the upper half above the lower one.
            String upper = key.contains("half=lower") ? key.replace("half=lower", "half=upper") : null;
            if (upper != null && variants.has(upper))
                apply(context, variants.get(upper), new Matrix4f().translation(0.0F, 1.0F, 0.0F));
        } else if (json.has("multipart") && json.get("multipart").isJsonArray()) {
            JsonArray parts = json.getAsJsonArray("multipart");
            Map<String, String> state = variant.isEmpty() ? restingState(properties(parts)) : parseState(variant);
            for (JsonElement e : parts) {
                if (!e.isJsonObject())
                    continue;
                JsonObject part = e.getAsJsonObject();
                if (part.has("when") && !test(part.getAsJsonObject("when"), state))
                    continue;
                if (part.has("apply"))
                    apply(context, part.get("apply"), null);
            }
        } else {
            throw new IOException(entry.name() + ": unknown blockstate format");
        }
        return finish(context, entry.name(), "");
    }

    /** One {@code model} entry of a blockstate (a weighted list takes its first choice). */
    private static void apply(BakeContext context, JsonElement spec, Matrix4f placement) {
        JsonElement at = spec;
        if (at.isJsonArray())
            at = at.getAsJsonArray().isEmpty() ? null : at.getAsJsonArray().get(0);
        if (at == null || !at.isJsonObject() || !at.getAsJsonObject().has("model"))
            return;
        JsonObject o = at.getAsJsonObject();
        try {
            ResolvedModel model = context.resolver().resolve(AssetId.parse(o.get("model").getAsString()));
            context.bakeVariant(model, o.has("x") ? o.get("x").getAsInt() : 0, o.has("y") ? o.get("y").getAsInt() : 0,
                    o.has("uvlock") && o.get("uvlock").getAsBoolean(), placement);
        } catch (IOException | RuntimeException e) {
            context.builder().warn(e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    /** Builds the model, turning "nothing was drawn" into a sentence a player can act on. */
    static Result finish(BakeContext context, String what, String animation) throws IOException {
        List<String> warnings = context.builder().warnings();
        ModelData model;
        try {
            model = context.builder().build();
        } catch (IOException e) {
            if (!"The model has no nodes".equals(e.getMessage()))
                throw e;
            model = null;
        }
        if (model == null || model.triangleCount() == 0) {
            String why = warnings.isEmpty() ? "its shape is drawn by code (a block entity renderer)" : warnings.get(0);
            throw new IOException("Nothing to draw for " + what + ": " + why);
        }
        return new Result(model, animation, List.copyOf(warnings));
    }

    // ---------------------------------------------------------------- variants

    static List<String> variants(JsonObject json) {
        if (json.has("variants") && json.get("variants").isJsonObject()) {
            JsonObject variants = json.getAsJsonObject("variants");
            if (variants.size() <= 1)
                return List.of();
            List<String> out = new ArrayList<>();
            String resting = restingKey(variants);
            out.add(resting);
            for (String key : variants.keySet())
                if (!key.equals(resting) && out.size() < 256)
                    out.add(key);
            return out;
        }
        if (json.has("multipart") && json.get("multipart").isJsonArray()) {
            Map<String, List<String>> properties = properties(json.getAsJsonArray("multipart"));
            if (properties.isEmpty())
                return List.of();
            Map<String, String> resting = restingState(properties);
            Set<String> out = new LinkedHashSet<>();
            out.add(stateString(resting));
            Map<String, String> all = new TreeMap<>(resting);
            for (var e : properties.entrySet())
                for (String value : e.getValue())
                    if (!value.equals(resting.get(e.getKey()))) {
                        all.put(e.getKey(), value);
                        break;
                    }
            out.add(stateString(all));
            for (var e : properties.entrySet())
                for (String value : e.getValue()) {
                    if (out.size() >= MAX_VARIANTS || value.equals(resting.get(e.getKey())))
                        continue;
                    Map<String, String> one = new TreeMap<>(resting);
                    one.put(e.getKey(), value);
                    out.add(stateString(one));
                }
            return out.size() <= 1 ? List.of() : List.copyOf(out);
        }
        return List.of();
    }

    /** The key that looks most like a block at rest; the first one on a tie. */
    static String restingKey(JsonObject variants) {
        String best = null;
        int bestScore = -1;
        for (String key : variants.keySet()) {
            int score = 0;
            for (var e : parseState(key).entrySet())
                if (RESTING.contains(e.getValue()))
                    score++;
            if (score > bestScore) {
                best = key;
                bestScore = score;
            }
        }
        return best;
    }

    private static Map<String, String> restingState(Map<String, List<String>> properties) {
        Map<String, String> out = new TreeMap<>();
        for (var e : properties.entrySet()) {
            String pick = e.getValue().get(0);
            int rank = Integer.MAX_VALUE;
            for (String value : e.getValue()) {
                int r = RESTING.indexOf(value);
                if (r >= 0 && r < rank) {
                    rank = r;
                    pick = value;
                }
            }
            out.put(e.getKey(), pick);
        }
        return out;
    }

    /**
     * Every property the conditions mention, with the values they name. A property only ever named with one
     * value gets "" too, which stands for "any other value".
     */
    private static Map<String, List<String>> properties(JsonArray parts) {
        Map<String, Set<String>> seen = new TreeMap<>();
        for (JsonElement e : parts)
            if (e.isJsonObject() && e.getAsJsonObject().has("when") && e.getAsJsonObject().get("when").isJsonObject())
                collect(e.getAsJsonObject().getAsJsonObject("when"), seen, 0);
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (var e : seen.entrySet()) {
            Set<String> values = new LinkedHashSet<>(e.getValue());
            if (values.contains("true") || values.contains("false")) {
                values.add("false");
                values.add("true");
            } else if (values.size() == 1) {
                values.add("");
            }
            out.put(e.getKey(), new ArrayList<>(values));
        }
        return out;
    }

    private static void collect(JsonObject when, Map<String, Set<String>> seen, int depth) {
        if (depth > 8)
            return;
        for (var e : when.entrySet()) {
            if ((e.getKey().equals("OR") || e.getKey().equals("AND")) && e.getValue().isJsonArray()) {
                for (JsonElement inner : e.getValue().getAsJsonArray())
                    if (inner.isJsonObject())
                        collect(inner.getAsJsonObject(), seen, depth + 1);
                continue;
            }
            String values = e.getValue().getAsString();
            if (values.startsWith("!"))
                values = values.substring(1);
            for (String value : values.split("\\|"))
                if (!value.isEmpty())
                    seen.computeIfAbsent(e.getKey(), k -> new LinkedHashSet<>()).add(value);
        }
    }

    /** Vanilla's multipart condition: {@code OR}, {@code AND}, or every key matching ({@code a|b}, {@code !a}). */
    static boolean test(JsonObject when, Map<String, String> state) {
        if (when.has("OR") && when.get("OR").isJsonArray()) {
            for (JsonElement e : when.getAsJsonArray("OR"))
                if (e.isJsonObject() && test(e.getAsJsonObject(), state))
                    return true;
            return false;
        }
        if (when.has("AND") && when.get("AND").isJsonArray()) {
            for (JsonElement e : when.getAsJsonArray("AND"))
                if (e.isJsonObject() && !test(e.getAsJsonObject(), state))
                    return false;
            return true;
        }
        for (var e : when.entrySet()) {
            String values = e.getValue().getAsString();
            boolean negate = values.startsWith("!");
            if (negate)
                values = values.substring(1);
            String have = state.getOrDefault(e.getKey(), "");
            boolean match = false;
            for (String value : values.split("\\|"))
                if (value.equals(have))
                    match = true;
            if (match == negate)
                return false;
        }
        return true;
    }

    static Map<String, String> parseState(String key) {
        Map<String, String> out = new TreeMap<>();
        for (String pair : key.split(",")) {
            int eq = pair.indexOf('=');
            if (eq > 0)
                out.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
        }
        return out;
    }

    private static String stateString(Map<String, String> state) {
        StringBuilder out = new StringBuilder();
        for (var e : state.entrySet()) {
            if (e.getValue().isEmpty())
                continue;
            if (!out.isEmpty())
                out.append(',');
            out.append(e.getKey()).append('=').append(e.getValue());
        }
        return out.toString();
    }
}
