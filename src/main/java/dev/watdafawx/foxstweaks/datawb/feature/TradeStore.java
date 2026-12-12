package dev.watdafawx.foxstweaks.datawb.feature;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.neoforged.fml.loading.FMLPaths;

/**
 * {@code config/foxstweaks-trades.json}: what the player changed about villager and wandering trader trades. Only
 * differences are kept, so deleting an entry (or the file) gives the original back. Read fresh every time; a hand edit
 * takes effect on the next {@code /reload}.
 */
final class TradeStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** A change to a trade that exists without us, found again by its {@link TradeKeys key}. */
    static final class Change {
        String label = "";
        boolean removed;
        boolean off;
        /** The player's version, or null when the trade is only turned off or removed. */
        JsonObject trade;

        boolean isEmpty() {
            return !removed && !off && trade == null;
        }
    }

    static final class Added {
        boolean off;
        JsonObject trade;
    }

    static final class Pool {
        final Map<String, Change> changes = new LinkedHashMap<>();
        final Map<String, Added> added = new LinkedHashMap<>();

        boolean isEmpty() {
            return changes.isEmpty() && added.isEmpty();
        }
    }

    final Map<String, Pool> pools = new LinkedHashMap<>();
    /** Set when the file is there but cannot be read; it is then left alone (no changes apply, none are saved). */
    String error;

    static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("foxstweaks-trades.json");
    }

    Pool pool(String id) {
        return pools.computeIfAbsent(id, k -> new Pool());
    }

    static TradeStore load() {
        var store = new TradeStore();

        try {
            JsonObject root = JsonParser.parseString(Files.readString(file(), StandardCharsets.UTF_8)).getAsJsonObject();

            for (var p : object(root, "pools").entrySet()) {
                JsonObject in = p.getValue().getAsJsonObject();
                Pool pool = store.pool(p.getKey());

                for (var e : object(in, "changes").entrySet()) {
                    JsonObject o = e.getValue().getAsJsonObject();
                    var change = new Change();
                    change.label = o.has("label") ? o.get("label").getAsString() : "";
                    change.removed = flag(o, "removed");
                    change.off = flag(o, "off");
                    change.trade = o.has("trade") ? o.getAsJsonObject("trade") : null;
                    pool.changes.put(e.getKey(), change);
                }

                for (var e : object(in, "added").entrySet()) {
                    JsonObject o = e.getValue().getAsJsonObject();
                    var added = new Added();
                    added.off = flag(o, "off");
                    added.trade = o.getAsJsonObject("trade");

                    if (added.trade != null)
                        pool.added.put(e.getKey(), added);
                }
            }
        } catch (NoSuchFileException e) {
            // Nothing changed yet.
        } catch (IOException | RuntimeException e) {
            store.pools.clear();
            store.error = e.getMessage() == null ? e.toString() : e.getMessage();
        }

        return store;
    }

    private static JsonObject object(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null ? new JsonObject() : e.getAsJsonObject();
    }

    private static boolean flag(JsonObject o, String key) {
        return o.has(key) && o.get(key).getAsBoolean();
    }

    /** Writes the file, or deletes it when nothing is changed any more. */
    void save() throws IOException {
        JsonObject poolsOut = new JsonObject();

        pools.forEach((id, pool) -> {
            if (pool.isEmpty())
                return;

            JsonObject changes = new JsonObject();
            pool.changes.forEach((key, c) -> {
                JsonObject o = new JsonObject();
                o.addProperty("label", c.label);

                if (c.removed)
                    o.addProperty("removed", true);

                if (c.off)
                    o.addProperty("off", true);

                if (c.trade != null)
                    o.add("trade", c.trade);

                changes.add(key, o);
            });
            JsonObject added = new JsonObject();
            pool.added.forEach((key, a) -> {
                JsonObject o = new JsonObject();

                if (a.off)
                    o.addProperty("off", true);

                o.add("trade", a.trade);
                added.add(key, o);
            });
            JsonObject out = new JsonObject();
            out.add("changes", changes);
            out.add("added", added);
            poolsOut.add(id, out);
        });

        Path file = file();

        if (poolsOut.size() == 0) {
            Files.deleteIfExists(file);
            return;
        }

        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        root.add("pools", poolsOut);
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }
}
