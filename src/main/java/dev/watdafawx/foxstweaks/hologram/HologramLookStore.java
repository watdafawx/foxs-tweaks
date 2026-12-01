package dev.watdafawx.foxstweaks.hologram;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The text looks ("presets") as data, shared by client and server. A look is one small JSON file:
 * <pre>{"name": "sign", "sample": "CORNER SHOP", "props": {"font": "mc", "size": "0.5", ...}}</pre>
 * Three places feed the list, later ones adding to or replacing earlier ones:
 * <ol>
 *   <li>the mod's own {@code assets/foxstweaks/looks/*.json}, in the order of {@code _order.json} (the client reads
 *       them through the resource manager, so a resource pack can replace them; common code, i.e. a dedicated
 *       server, reads the same files from the mod jar's classpath);</li>
 *   <li>{@code config/foxstweaks/looks/*.json} on this machine;</li>
 *   <li>(client only) the looks in the server's own config folder, sent when the player joins.</li>
 * </ol>
 * The merged result is installed here and read through {@link HologramText}. A bad file is logged and skipped, never fatal.
 */
public final class HologramLookStore {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public enum Source { BUILT_IN, CONFIG, SERVER }

    /** One look. {@code sample} is empty when the file names none. */
    public record Look(String name, Map<String, String> props, String sample, Source source) {
    }

    /** Names are file names and command words: lower case, digits, {@code _} and {@code -}. */
    public static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,24}");
    public static final int MAX_SYNC_LOOKS = 64;
    public static final int MAX_SYNC_BYTES = 64 * 1024;

    public static final String CLASSPATH_DIR = "/assets/foxstweaks/looks/";

    private record Snapshot(List<Look> looks, Map<String, Look> byName) {
    }

    private static volatile Snapshot snapshot;

    private HologramLookStore() {
    }

    /** {@code config/foxstweaks/looks}. */
    public static Path folder() {
        return FMLPaths.CONFIGDIR.get().resolve("foxstweaks").resolve("looks");
    }

    // ------------------------------------------------------------------ the installed list

    public static List<Look> all() {
        return snapshot().looks;
    }

    public static List<String> names() {
        return snapshot().looks.stream().map(Look::name).toList();
    }

    /** The look called {@code name}, or null. */
    public static Look get(String name) {
        return name == null ? null : snapshot().byName.get(name.toLowerCase(Locale.ROOT));
    }

    private static Snapshot snapshot() {
        Snapshot s = snapshot;
        if (s == null) {
            synchronized (HologramLookStore.class) {
                s = snapshot;
                if (s == null) {
                    // Nobody installed a list yet (a dedicated server, or a client before its first reload): the
                    // mod's own looks from the jar, then this machine's config folder.
                    install(merge(readClasspath(), readFolder(folder(), Source.CONFIG), List.of()));
                    s = snapshot;
                }
            }
        }
        return s;
    }

    public static void install(List<Look> looks) {
        Map<String, Look> by = new LinkedHashMap<>();
        for (Look l : looks)
            by.put(l.name(), l);
        snapshot = new Snapshot(List.copyOf(by.values()), Map.copyOf(by));
    }

    /** Re-reads the jar and the config folder; what a dedicated server does on start. */
    public static void reloadLocal() {
        install(merge(readClasspath(), readFolder(folder(), Source.CONFIG), List.of()));
    }

    /**
     * Built-in looks first, then config looks (which replace a built-in of the same name, in its place), then server
     * looks (which only add names nobody has: a server must not change what a player's own looks mean).
     */
    public static List<Look> merge(List<Look> builtIn, List<Look> config, List<Look> server) {
        Map<String, Look> out = new LinkedHashMap<>();
        for (Look l : builtIn)
            out.put(l.name(), l);
        for (Look l : config)
            out.put(l.name(), l);
        for (Look l : server)
            out.putIfAbsent(l.name(), l);
        return new ArrayList<>(out.values());
    }

    // ------------------------------------------------------------------ reading

    /** The mod's own looks, from the jar. */
    public static List<Look> readClasspath() {
        List<Look> out = new ArrayList<>();
        List<String> order = new ArrayList<>();
        try (InputStream in = HologramLookStore.class.getResourceAsStream(CLASSPATH_DIR + "_order.json")) {
            if (in != null)
                order.addAll(parseOrder(readAll(in)));
        } catch (Exception e) {
            LOG.warn("[Fox's Tweaks] Cannot read the built-in look order", e);
        }
        for (String name : order) {
            try (InputStream in = HologramLookStore.class.getResourceAsStream(CLASSPATH_DIR + name + ".json")) {
                if (in == null) {
                    LOG.warn("[Fox's Tweaks] Look '{}' is listed in _order.json but has no file", name);
                    continue;
                }
                Look look = parse(name, readAll(in), Source.BUILT_IN);
                if (look != null)
                    out.add(look);
            } catch (Exception e) {
                LOG.warn("[Fox's Tweaks] Cannot read built-in look '{}'", name, e);
            }
        }
        return out;
    }

    /** Every {@code .json} in {@code dir} (sorted by name); a missing folder is an empty list. */
    public static List<Look> readFolder(Path dir, Source source) {
        List<Look> out = new ArrayList<>();
        if (!Files.isDirectory(dir))
            return out;
        try (Stream<Path> files = Files.list(dir)) {
            for (Path file : files.filter(f -> f.getFileName().toString().endsWith(".json")).sorted().toList()) {
                String fileName = file.getFileName().toString();
                try {
                    String stem = fileName.substring(0, fileName.length() - 5);
                    Look look = parse(stem, Files.readString(file, StandardCharsets.UTF_8), source);
                    if (look != null)
                        out.add(look);
                } catch (Exception e) {
                    LOG.warn("[Fox's Tweaks] Cannot read look file {}: {}", file, e.toString());
                }
            }
        } catch (IOException e) {
            LOG.warn("[Fox's Tweaks] Cannot list {}: {}", dir, e.toString());
        }
        return out;
    }

    public static List<String> parseOrder(String json) {
        List<String> out = new ArrayList<>();
        JsonObject root = GSON.fromJson(json, JsonObject.class);
        if (root != null && root.has("looks"))
            for (JsonElement e : root.getAsJsonArray("looks"))
                if (e.isJsonPrimitive())
                    out.add(e.getAsString());
        return out;
    }

    /**
     * One look from its JSON. {@code fallbackName} is the file name without {@code .json}, used when the file has no
     * {@code name}. Returns null (after a warning) when the name is unusable or there are no props at all; throws on
     * malformed JSON, which the callers log.
     */
    public static Look parse(String fallbackName, String json, Source source) {
        JsonObject root = GSON.fromJson(json, JsonObject.class);
        if (root == null)
            throw new IllegalArgumentException("empty file");
        String name = root.has("name") && root.get("name").isJsonPrimitive() ? root.get("name").getAsString() : fallbackName;
        name = name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
        if (!NAME.matcher(name).matches()) {
            LOG.warn("[Fox's Tweaks] Look name '{}' is not allowed (a-z, 0-9, _ and -, up to 24 characters); skipped", name);
            return null;
        }
        Map<String, String> props = new LinkedHashMap<>();
        if (root.has("props") && root.get("props").isJsonObject())
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("props").entrySet())
                if (e.getValue().isJsonPrimitive())
                    props.put(e.getKey(), e.getValue().getAsString());
        props.remove("pre"); // set by whoever applies the look
        props = HologramText.normalize(props);
        if (props.isEmpty()) {
            LOG.warn("[Fox's Tweaks] Look '{}' has no props; skipped", name);
            return null;
        }
        String sample = "";
        if (root.has("sample") && root.get("sample").isJsonPrimitive())
            sample = HologramText.cleanText(root.get("sample").getAsString());
        return new Look(name, java.util.Collections.unmodifiableMap(props), sample, source);
    }

    public static String toJson(Look look) {
        JsonObject root = new JsonObject();
        root.addProperty("name", look.name());
        if (!look.sample().isEmpty())
            root.addProperty("sample", look.sample());
        JsonObject props = new JsonObject();
        for (Map.Entry<String, String> e : look.props().entrySet())
            props.addProperty(e.getKey(), e.getValue());
        root.add("props", props);
        return GSON.toJson(root) + "\n";
    }

    private static String readAll(InputStream in) throws IOException {
        try (Reader r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[4096];
            int n;
            while ((n = r.read(buf)) > 0)
                sb.append(buf, 0, n);
            return sb.toString();
        }
    }

    // ------------------------------------------------------------------ writing

    /** A file-safe look name from free text: lower case, letters/digits/{@code -}, up to 24 characters; "look" when empty. */
    public static String safeName(String text) {
        StringBuilder sb = new StringBuilder();
        String s = text == null ? "" : text.toLowerCase(Locale.ROOT);
        for (int i = 0; i < s.length() && sb.length() < 20; i++) {
            char ch = s.charAt(i);
            if ((ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9'))
                sb.append(ch);
            else if ((ch == '-' || ch == '_' || ch == ' ') && !sb.isEmpty() && sb.charAt(sb.length() - 1) != '-')
                sb.append('-');
        }
        String out = sb.toString();
        while (out.endsWith("-"))
            out = out.substring(0, out.length() - 1);
        return out.isEmpty() ? "look" : out;
    }

    /** A name based on {@code wanted} that no installed look and no file in the config folder uses. */
    public static String freeName(String wanted) {
        String base = safeName(wanted);
        String name = base;
        for (int n = 2; get(name) != null || Files.exists(folder().resolve(name + ".json")); n++) {
            String suffix = "-" + n;
            name = base.substring(0, Math.min(base.length(), 24 - suffix.length())) + suffix;
        }
        return name;
    }

    /** Writes {@code look} to the config folder (creating it); returns the file. */
    public static Path save(Look look) throws IOException {
        Path dir = folder();
        Files.createDirectories(dir);
        Path file = dir.resolve(look.name() + ".json");
        Files.writeString(file, toJson(look), StandardCharsets.UTF_8);
        return file;
    }

    /**
     * The looks the server sends a joining player: its own config folder, capped at {@link #MAX_SYNC_LOOKS} looks and
     * {@link #MAX_SYNC_BYTES} of JSON. Read fresh from disk, so an edited file reaches the next player who joins.
     */
    public static List<Look> forSync() {
        List<Look> out = new ArrayList<>();
        int bytes = 0;
        for (Look l : readFolder(folder(), Source.CONFIG)) {
            int size = toJson(l).getBytes(StandardCharsets.UTF_8).length;
            if (out.size() >= MAX_SYNC_LOOKS || bytes + size > MAX_SYNC_BYTES) {
                LOG.warn("[Fox's Tweaks] Look sync is capped at {} looks / {} KB; '{}' and later are not sent", MAX_SYNC_LOOKS, MAX_SYNC_BYTES / 1024, l.name());
                break;
            }
            bytes += size;
            out.add(l);
        }
        return out;
    }
}
