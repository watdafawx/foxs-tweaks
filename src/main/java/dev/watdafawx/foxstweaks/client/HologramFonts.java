package dev.watdafawx.foxstweaks.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fonts for text holograms beyond the built-in ones. A text layer's {@code font} prop names one of:
 * <ul>
 * <li>{@code sys:<Family>} - a font installed on this computer. Players without it see the fallback.</li>
 * <li>{@code g:<Family>} - a Google Fonts family. Every client downloads it on first use (from
 * fonts.googleapis.com / fonts.gstatic.com) into {@code foxstweaks/fonts/google/}, so all players see the same letters.</li>
 * <li>{@code file:<name>} - a {@code .ttf}/{@code .otf} the player dropped into {@code config/foxstweaks/fonts/}.</li>
 * </ul>
 * Lookups never block: {@link #get} answers null while a download runs and bumps {@link #generation()} when it lands, so
 * the text renderer re-bakes the layers that drew with the fallback. Everything here is client-only.
 */
public final class HologramFonts {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Pattern FAMILY = Pattern.compile("[A-Za-z0-9 ]{1,60}");
    private static final Pattern FILE_NAME = Pattern.compile("[A-Za-z0-9 _.()-]{1,60}");
    private static final Pattern FACE = Pattern.compile("font-weight:\\s*(\\d+);\\s*src:\\s*url\\((https://fonts\\.gstatic\\.com/[^)\\s]+)\\)\\s*format\\('truetype'\\)");
    private static final long MAX_FONT_BYTES = 8L << 20;
    private static final long CATALOG_MAX_AGE_MS = 7L * 24 * 3600 * 1000;

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "foxstweaks-fonts");
        t.setDaemon(true);
        return t;
    });
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL).build();

    /** A loaded family: the regular face, and the bold one when the family has it (else null: synthetic bold). */
    private record Faces(Font regular, Font bold) {
    }

    private static final Map<String, Faces> LOADED = new ConcurrentHashMap<>();
    /** Keys that are loading ("") or failed (the reason). */
    private static final Map<String, String> STATE = new ConcurrentHashMap<>();
    private static final AtomicInteger GENERATION = new AtomicInteger();

    private static volatile List<String> systemFamilies;
    private static volatile List<Catalog> catalog;
    private static volatile boolean catalogLoading;
    private static volatile String catalogError = "";

    /** One Google Fonts family as the browser lists it. */
    public record Catalog(String family, String category, int popularity) {
    }

    private HologramFonts() {
    }

    /** True for a font key this class resolves (a prefix with a colon); the plain keys are the built-in fonts. */
    public static boolean isCustom(String key) {
        return key != null && (key.startsWith("sys:") || key.startsWith("g:") || key.startsWith("file:"));
    }

    /** Bumped whenever a font finishes loading (or fails), so baked text drawn with a fallback knows to re-bake. */
    public static int generation() {
        return GENERATION.get();
    }

    /** The family name shown in the editor ("Oswald" for {@code g:Oswald}). */
    public static String displayName(String key) {
        int i = key.indexOf(':');
        return i < 0 ? key : key.substring(i + 1);
    }

    /** "loading", "failed: why", "ok" or "" (never asked for). */
    public static String status(String key) {
        if (LOADED.containsKey(key))
            return "ok";
        String s = STATE.get(key);
        return s == null ? "" : s.isEmpty() ? "loading" : "failed: " + s;
    }

    /**
     * The face for {@code key} at size 1 (derive the real size), bold when asked and the family has a bold face, or
     * null while it is loading or when it cannot be had; then the caller draws with its fallback.
     */
    public static Font get(String key, boolean bold) {
        Faces f = LOADED.get(key);
        if (f == null) {
            request(key);
            f = LOADED.get(key);
            if (f == null)
                return null;
        }
        return bold && f.bold != null ? f.bold : f.regular;
    }

    /** True when {@link #get} gave (or would give) a real bold face, so the renderer must not add a synthetic one. */
    public static boolean hasBold(String key) {
        Faces f = LOADED.get(key);
        return f != null && f.bold != null;
    }

    /** True while {@code key} may still arrive (a download or file read is running). */
    public static boolean pending(String key) {
        return "".equals(STATE.get(key));
    }

    private static void request(String key) {
        if (STATE.containsKey(key))
            return;
        if (key.startsWith("sys:")) { // installed fonts are there or not: answer at once
            String family = key.substring(4);
            String real = systemFamily(family);
            if (real == null) {
                STATE.put(key, "not installed on this computer");
                return;
            }
            Font regular = new Font(real, Font.PLAIN, 1);
            LOADED.put(key, new Faces(regular, null));
            return;
        }
        STATE.put(key, "");
        WORKER.execute(() -> {
            try {
                Faces faces = key.startsWith("g:") ? loadGoogle(key.substring(2)) : loadFile(key.substring(5));
                LOADED.put(key, faces);
                STATE.remove(key);
            } catch (Exception | LinkageError e) {
                STATE.put(key, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                LOG.warn("Hologram font {} could not be loaded: {}", key, e.toString());
            }
            GENERATION.incrementAndGet();
        });
    }

    // ---------------------------------------------------------------- this computer

    /** Every font family installed on this computer, sorted, without the logical ones (cached). */
    public static List<String> systemFamilies() {
        List<String> s = systemFamilies;
        if (s == null) {
            List<String> out = new ArrayList<>();
            try {
                out.addAll(Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames(Locale.ROOT)));
            } catch (Throwable ignored) {
                // headless or no fonts: the list stays empty
            }
            out.removeIf(n -> n.equals("Dialog") || n.equals("DialogInput") || n.equals("Serif") || n.equals("SansSerif")
                    || n.equals("Monospaced") || n.length() > 60 || n.startsWith("."));
            out.sort(String.CASE_INSENSITIVE_ORDER);
            systemFamilies = s = Collections.unmodifiableList(out);
        }
        return s;
    }

    private static String systemFamily(String family) {
        for (String n : systemFamilies())
            if (n.equalsIgnoreCase(family))
                return n;
        return null;
    }

    // ---------------------------------------------------------------- dropped files

    /** {@code config/foxstweaks/fonts}: .ttf / .otf files here appear as "file:" fonts. */
    public static Path fileDir() {
        return FMLPaths.CONFIGDIR.get().resolve("foxstweaks").resolve("fonts");
    }

    /** Names (without extension) of the font files in {@link #fileDir()}, sorted. */
    public static List<String> fileFonts() {
        List<String> out = new ArrayList<>();
        try (var s = Files.list(fileDir())) {
            s.forEach(p -> {
                String n = p.getFileName().toString();
                String lower = n.toLowerCase(Locale.ROOT);
                if ((lower.endsWith(".ttf") || lower.endsWith(".otf")) && Files.isRegularFile(p)) {
                    String base = n.substring(0, n.length() - 4);
                    if (FILE_NAME.matcher(base).matches())
                        out.add(base);
                }
            });
        } catch (IOException ignored) {
            // no folder yet
        }
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    /** Creates the fonts folder (so "Open folder" has something to open) and returns it. */
    public static Path ensureFileDir() {
        try {
            Files.createDirectories(fileDir());
        } catch (IOException ignored) {
            // opening it will say so
        }
        return fileDir();
    }

    /** Forgets the file fonts and the installed list, so new files show and changed ones load again. */
    public static void rescan() {
        systemFamilies = null;
        LOADED.keySet().removeIf(k -> k.startsWith("file:") || k.startsWith("sys:"));
        STATE.keySet().removeIf(k -> k.startsWith("file:") || k.startsWith("sys:"));
        GENERATION.incrementAndGet();
    }

    private static Faces loadFile(String name) throws IOException, java.awt.FontFormatException {
        if (!FILE_NAME.matcher(name).matches())
            throw new IOException("bad file name");
        for (String ext : new String[] { ".ttf", ".otf", ".TTF", ".OTF" }) {
            Path p = fileDir().resolve(name + ext);
            if (Files.isRegularFile(p)) {
                if (Files.size(p) > MAX_FONT_BYTES)
                    throw new IOException("file over 8 MB");
                Font regular = read(p);
                // "Name-Bold.ttf" next to "Name.ttf" is its bold face
                Font bold = null;
                for (String bn : new String[] { name + "-Bold", name + " Bold", name + "Bold" }) {
                    Path bp = fileDir().resolve(bn + ext);
                    if (Files.isRegularFile(bp) && Files.size(bp) <= MAX_FONT_BYTES) {
                        bold = read(bp);
                        break;
                    }
                }
                return new Faces(regular, bold);
            }
        }
        throw new IOException("no such file in config/foxstweaks/fonts");
    }

    private static Font read(Path p) throws IOException, java.awt.FontFormatException {
        try (InputStream in = Files.newInputStream(p)) {
            return Font.createFont(Font.TRUETYPE_FONT, in).deriveFont(1.0F);
        }
    }

    // ---------------------------------------------------------------- Google Fonts

    private static Path googleDir() {
        return FMLPaths.GAMEDIR.get().resolve("foxstweaks").resolve("fonts").resolve("google");
    }

    /** True when {@code family} is a name Google Fonts could have (letters, digits, spaces). */
    public static boolean validFamily(String family) {
        return family != null && FAMILY.matcher(family).matches() && !family.isBlank();
    }

    private static String fileBase(String family) {
        return family.trim().replace(' ', '_');
    }

    private static Faces loadGoogle(String family) throws IOException, InterruptedException, java.awt.FontFormatException {
        if (!validFamily(family))
            throw new IOException("bad family name");
        Path dir = googleDir();
        Files.createDirectories(dir);
        Path reg = dir.resolve(fileBase(family) + "-400.ttf");
        Path bold = dir.resolve(fileBase(family) + "-700.ttf");
        Path none = dir.resolve(fileBase(family) + "-700.none"); // the family has no bold face: do not ask again
        if (!Files.isRegularFile(reg)) {
            String css = css(family, true);
            if (css == null)
                css = css(family, false);
            if (css == null)
                throw new IOException("not a Google Fonts family (check the spelling and capitals)");
            String u400 = null, u700 = null, any = null;
            Matcher m = FACE.matcher(css);
            while (m.find()) {
                String w = m.group(1), url = m.group(2);
                if (any == null)
                    any = url;
                if (w.equals("400"))
                    u400 = url;
                else if (w.equals("700"))
                    u700 = url;
            }
            String main = u400 != null ? u400 : any;
            if (main == null)
                throw new IOException("Google Fonts sent no font file");
            download(main, reg);
            if (u700 != null && !u700.equals(main))
                download(u700, bold);
            else
                Files.writeString(none, "");
        }
        Font r = read(reg);
        Font b = Files.isRegularFile(bold) ? read(bold) : null;
        return new Faces(r, b);
    }

    /** The css2 stylesheet for the family (TrueType urls, since the client is not a browser), or null on a 400 answer. */
    private static String css(String family, boolean weights) throws IOException, InterruptedException {
        String q = URLEncoder.encode(family.trim(), StandardCharsets.UTF_8).replace("%20", "+");
        String url = "https://fonts.googleapis.com/css2?family=" + q + (weights ? ":wght@400;700" : "");
        HttpResponse<String> r = HTTP.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() == 400 || r.statusCode() == 404)
            return null;
        if (r.statusCode() != 200)
            throw new IOException("Google Fonts answered " + r.statusCode());
        return r.body();
    }

    private static void download(String url, Path to) throws IOException, InterruptedException {
        URI uri = URI.create(url);
        if (!"https".equals(uri.getScheme()) || !"fonts.gstatic.com".equals(uri.getHost()))
            throw new IOException("unexpected font host");
        Path tmp = to.resolveSibling(to.getFileName() + ".part");
        HttpResponse<InputStream> r = HTTP.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30)).GET().build(),
                HttpResponse.BodyHandlers.ofInputStream());
        if (r.statusCode() != 200)
            throw new IOException("font download answered " + r.statusCode());
        try (InputStream in = r.body(); var out = Files.newOutputStream(tmp)) {
            byte[] buf = new byte[16384];
            long total = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_FONT_BYTES)
                    throw new IOException("font file over 8 MB");
                out.write(buf, 0, n);
            }
        }
        Files.move(tmp, to, StandardCopyOption.REPLACE_EXISTING);
    }

    // ---------------------------------------------------------------- favourites and recently used

    private static final int MAX_RECENT = 8;
    private static List<String> favs;
    private static List<String> recent;

    private static Path minePath() {
        return FMLPaths.GAMEDIR.get().resolve("foxstweaks").resolve("fonts").resolve("mine.json");
    }

    private static void loadMine() {
        if (favs != null)
            return;
        favs = new ArrayList<>();
        recent = new ArrayList<>();
        Path p = minePath();
        if (!Files.isRegularFile(p))
            return;
        try {
            JsonObject o = JsonParser.parseString(Files.readString(p)).getAsJsonObject();
            readKeys(o.getAsJsonArray("favourites"), favs, 200);
            readKeys(o.getAsJsonArray("recent"), recent, MAX_RECENT);
        } catch (Exception e) {
            LOG.warn("Could not read {}: {}", p, e.toString());
        }
    }

    private static void readKeys(JsonArray arr, List<String> into, int max) {
        if (arr == null)
            return;
        for (JsonElement e : arr) {
            String k = e.isJsonPrimitive() ? e.getAsString() : "";
            if (isCustom(k) && k.length() <= 80 && !into.contains(k) && into.size() < max)
                into.add(k);
        }
    }

    private static void saveMine() {
        JsonObject o = new JsonObject();
        JsonArray f = new JsonArray(), r = new JsonArray();
        favs.forEach(f::add);
        recent.forEach(r::add);
        o.add("favourites", f);
        o.add("recent", r);
        Path p = minePath();
        try {
            Files.createDirectories(p.getParent());
            Files.writeString(p, o.toString());
        } catch (IOException e) {
            LOG.warn("Could not save {}: {}", p, e.toString());
        }
    }

    /** Fonts starred in the fonts panel (font keys such as {@code g:Oswald}), oldest first. */
    public static synchronized List<String> favourites() {
        loadMine();
        return List.copyOf(favs);
    }

    /** The last fonts picked from the fonts panel, newest first. */
    public static synchronized List<String> recent() {
        loadMine();
        return List.copyOf(recent);
    }

    public static synchronized boolean isFavourite(String key) {
        loadMine();
        return favs.contains(key);
    }

    public static synchronized void toggleFavourite(String key) {
        if (!isCustom(key))
            return;
        loadMine();
        if (!favs.remove(key))
            favs.add(key);
        saveMine();
    }

    /** Remembers {@code key} as the most recently picked font. */
    public static synchronized void noteUsed(String key) {
        if (!isCustom(key))
            return;
        loadMine();
        recent.remove(key);
        recent.add(0, key);
        while (recent.size() > MAX_RECENT)
            recent.remove(recent.size() - 1);
        saveMine();
    }

    // ---------------------------------------------------------------- font names written in their own font

    /** A baked picture of a font's name in that font: white on clear, {@code w} x {@code h} pixels. */
    public record NameTex(net.minecraft.resources.ResourceLocation id, int w, int h) {
    }

    private static final Map<String, NameTex> NAME_TEX = new java.util.LinkedHashMap<>(64, 0.75F, true);
    private static final java.util.Set<String> NAME_FAILED = ConcurrentHashMap.newKeySet();
    private static int nameSerial;

    /**
     * The font's name drawn in the font itself, for the fonts panel; null while the face is not here (a Google font
     * that was never downloaded is not fetched just for a preview) or when it cannot draw its own name (symbol fonts).
     * Render thread only.
     */
    public static NameTex nameTexture(String key) {
        NameTex t = NAME_TEX.get(key);
        if (t != null)
            return t;
        if (NAME_FAILED.contains(key))
            return null;
        if (key.startsWith("g:") && !LOADED.containsKey(key) && !googleCached(displayName(key)))
            return null;
        Font face = get(key, false);
        if (face == null)
            return null;
        String name = displayName(key);
        try {
            if (face.canDisplayUpTo(name) != -1) {
                NAME_FAILED.add(key);
                return null;
            }
            t = bakeName(face, name);
        } catch (Exception | LinkageError e) {
            NAME_FAILED.add(key);
            return null;
        }
        NAME_TEX.put(key, t);
        if (NAME_TEX.size() > 64) {
            var it = NAME_TEX.entrySet().iterator();
            Minecraft.getInstance().getTextureManager().release(it.next().getValue().id());
            it.remove();
        }
        return t;
    }

    private static NameTex bakeName(Font face, String name) {
        int h = 28;
        var probe = new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB).createGraphics();
        Font f = face.deriveFont(Font.PLAIN, 22.0F);
        var fm = probe.getFontMetrics(f);
        float fit = (h - 2) / (float) Math.max(1, fm.getAscent() + fm.getDescent());
        f = face.deriveFont(Font.PLAIN, 22.0F * Math.min(1.4F, fit));
        fm = probe.getFontMetrics(f);
        probe.dispose();
        int w = Math.max(4, Math.min(640, fm.stringWidth(name) + 4));
        var img = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        var g = img.createGraphics();
        g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(java.awt.RenderingHints.KEY_FRACTIONALMETRICS, java.awt.RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setFont(f);
        g.setColor(java.awt.Color.WHITE);
        int base = (h - fm.getAscent() - fm.getDescent()) / 2 + fm.getAscent();
        g.drawString(name, 2, base);
        g.dispose();
        var ni = new com.mojang.blaze3d.platform.NativeImage(com.mojang.blaze3d.platform.NativeImage.Format.RGBA, w, h, false);
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                int a = img.getRGB(x, y) >>> 24;
                ni.setPixelRGBA(x, y, a << 24 | 0xFFFFFF);
            }
        var tex = new net.minecraft.client.renderer.texture.DynamicTexture(ni);
        tex.setFilter(true, false);
        var id = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("foxstweaks", "fontname/" + (nameSerial++));
        Minecraft.getInstance().getTextureManager().register(id, tex);
        return new NameTex(id, w, h);
    }

    /** True when a Google family is already on disk (so picking it shows at once). */
    public static boolean googleCached(String family) {
        return validFamily(family) && Files.isRegularFile(googleDir().resolve(fileBase(family) + "-400.ttf"));
    }

    /**
     * The Google Fonts catalogue (about 2000 families, most popular first), from a day-old copy on disk or downloaded
     * once from fonts.google.com. Null until loaded; the first call starts the load.
     */
    public static List<Catalog> catalog() {
        List<Catalog> c = catalog;
        if (c == null && !catalogLoading) {
            catalogLoading = true;
            catalogError = "";
            WORKER.execute(() -> {
                try {
                    catalog = loadCatalog();
                } catch (Exception e) {
                    catalogError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                    LOG.warn("Google Fonts list could not be loaded: {}", e.toString());
                } finally {
                    catalogLoading = false;
                    GENERATION.incrementAndGet();
                }
            });
        }
        return c;
    }

    public static String catalogError() {
        return catalogError;
    }

    /** Clears a failed catalogue load so the next {@link #catalog()} tries again. */
    public static void retryCatalog() {
        if (catalog == null && !catalogLoading)
            catalogError = "";
    }

    private static List<Catalog> loadCatalog() throws IOException, InterruptedException {
        Path cache = googleDir().resolve("catalog.json");
        String json = null;
        if (Files.isRegularFile(cache) && System.currentTimeMillis() - Files.getLastModifiedTime(cache).toMillis() < CATALOG_MAX_AGE_MS)
            json = Files.readString(cache);
        List<Catalog> out = json == null ? null : parseSmall(json);
        if (out != null)
            return out;
        HttpResponse<String> r = HTTP.send(HttpRequest.newBuilder(URI.create("https://fonts.google.com/metadata/fonts"))
                .timeout(Duration.ofSeconds(30)).GET().build(), HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() != 200)
            throw new IOException("fonts.google.com answered " + r.statusCode());
        String body = r.body();
        int start = body.indexOf('{'); // the endpoint may lead with an anti-JSON-hijacking prefix
        JsonObject root = JsonParser.parseString(start > 0 ? body.substring(start) : body).getAsJsonObject();
        out = new ArrayList<>();
        JsonArray small = new JsonArray();
        for (JsonElement e : root.getAsJsonArray("familyMetadataList")) {
            JsonObject o = e.getAsJsonObject();
            String family = o.get("family").getAsString();
            if (!validFamily(family))
                continue;
            JsonArray subsets = o.has("subsets") ? o.getAsJsonArray("subsets") : new JsonArray();
            boolean latin = false;
            for (JsonElement s : subsets)
                latin |= s.getAsString().equals("latin");
            if (!latin)
                continue;
            String cat = o.has("category") && !o.get("category").isJsonNull() ? o.get("category").getAsString() : "";
            int pop = o.has("popularity") ? o.get("popularity").getAsInt() : 9999;
            out.add(new Catalog(family, cat, pop));
            JsonObject so = new JsonObject();
            so.addProperty("f", family);
            so.addProperty("c", cat);
            so.addProperty("p", pop);
            small.add(so);
        }
        out.sort((a, b) -> Integer.compare(a.popularity, b.popularity));
        Files.createDirectories(cache.getParent());
        Files.writeString(cache, small.toString());
        return Collections.unmodifiableList(out);
    }

    private static List<Catalog> parseSmall(String json) {
        try {
            List<Catalog> out = new ArrayList<>();
            for (JsonElement e : JsonParser.parseString(json).getAsJsonArray()) {
                JsonObject o = e.getAsJsonObject();
                out.add(new Catalog(o.get("f").getAsString(), o.get("c").getAsString(), o.get("p").getAsInt()));
            }
            out.sort((a, b) -> Integer.compare(a.popularity, b.popularity));
            return out.isEmpty() ? null : Collections.unmodifiableList(out);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Runs {@code action} on the client thread once {@code key} has loaded or failed (at once when settled). */
    public static void whenSettled(String key, Consumer<Boolean> action) {
        get(key, false);
        if (!pending(key)) {
            action.accept(LOADED.containsKey(key));
            return;
        }
        WORKER.execute(() -> Minecraft.getInstance().execute(() -> action.accept(LOADED.containsKey(key))));
    }
}
