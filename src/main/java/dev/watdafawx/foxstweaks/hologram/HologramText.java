package dev.watdafawx.foxstweaks.hologram;

import net.minecraft.util.Mth;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The shared (client and server) side of {@link HologramLayer.Kind#TEXT} layers: the caps every text layer is cut to,
 * the ready-made looks ("presets": wooden sign, neon sign, billboard, news ticker, LED board ...) and the rough size
 * the server uses for a text layer's reach box (it has no fonts). Everything about a text layer is a plain string prop
 * read with a default by {@code client/HologramTextRenderer}, so a bad value can never break a hologram; the layer's
 * {@code id} is the text itself ({@code \n} in it starts a new line).
 */
public final class HologramText {
    public static final int MAX_TEXT = 400;
    public static final int MAX_LINES = 8;
    public static final int MAX_KEY = 16;
    public static final int MAX_VALUE = 64;
    public static final int MAX_PROPS = 48;

    public static final String SAMPLE = "YOUR TEXT";

    private HologramText() {
    }

    /** Text with control characters removed (a real newline becomes the {@code \n} marker) and cut to {@link #MAX_TEXT}. */
    public static String cleanText(String text) {
        if (text == null)
            return SAMPLE;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length() && out.length() < MAX_TEXT; i++) {
            char ch = text.charAt(i);
            if (ch == '\n' || ch == '\r') {
                if (ch == '\n')
                    out.append("\\n");
            } else if (!Character.isISOControl(ch)) {
                out.append(ch);
            }
        }
        String s = out.toString();
        return s.isBlank() ? SAMPLE : s;
    }

    /** Props with every key and value cut to a sane length and at most {@link #MAX_PROPS} entries. */
    public static Map<String, String> normalize(Map<String, String> props) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : props.entrySet()) {
            if (out.size() >= MAX_PROPS)
                break;
            String k = e.getKey();
            String v = e.getValue();
            if (k == null || v == null || k.isEmpty() || k.length() > MAX_KEY)
                continue;
            StringBuilder clean = new StringBuilder();
            for (int i = 0; i < v.length() && clean.length() < MAX_VALUE; i++)
                if (!Character.isISOControl(v.charAt(i)))
                    clean.append(v.charAt(i));
            out.put(k, clean.toString());
        }
        return out;
    }

    // ------------------------------------------------------------------ presets

    /** Looks the Creator and the command offer, in cycling order. */
    public static final List<String> PRESETS = List.of("sign", "cafe", "diner", "cyberpunk", "cyberticker", "hacker", "neon", "billboard", "ticker",
            "led", "marquee", "retro", "hazard", "wooden", "hanging", "plain", "neontext", "cybertext", "shoptext", "gold", "frost",
            "inferno", "graffiti", "bubble", "horror", "outrun", "subtitle", "glitch", "hotel", "terminal", "synthwave", "chrome",
            "starry", "tubeneon", "circus", "poster", "club");

    /** The sample text each preset shows, so picking a look on a fresh layer reads well straight away. */
    public static String sampleFor(String preset) {
        return switch (preset) {
            case "sign" -> "CORNER SHOP";
            case "cafe" -> "Café Luna";
            case "diner" -> "Joe's Diner";
            case "cyberpunk" -> "NEON DISTRICT";
            case "cyberticker" -> "MEGACORP NEWS :: NEW CHROME IN STOCK   //   RIPPERDOC OPEN 24H   //   STAY SHARP, CHOOM   //";
            case "hacker" -> "SYSTEM ONLINE_";
            case "wooden" -> "WELCOME";
            case "hanging" -> "OPEN";
            case "neon" -> "OPEN 24/7";
            case "billboard" -> "VISIT US\\nTODAY";
            case "ticker" -> "Breaking: the hologram wand now writes scrolling news tickers   +++   Stay tuned   +++";
            case "led" -> "LED SCROLLER 123";
            case "marquee" -> "NOW SHOWING";
            case "retro" -> "PLAYER ONE";
            case "hazard" -> "DANGER";
            case "neontext" -> "OPEN 24/7";
            case "cybertext" -> "NEON DISTRICT";
            case "shoptext" -> "CORNER SHOP";
            case "gold" -> "GRAND OPENING";
            case "frost" -> "FROSTBITE";
            case "inferno" -> "INFERNO";
            case "graffiti" -> "Tag Team";
            case "bubble" -> "Bouncy!";
            case "horror" -> "BEHIND YOU";
            case "outrun" -> "OUTRUN 1986";
            case "subtitle" -> "Subtitles type out one letter at a time";
            case "glitch" -> "SIGNAL LOST";
            case "hotel" -> "HOTEL";
            case "terminal" -> "> LOGIN OK";
            case "synthwave" -> "NIGHT DRIVE";
            case "chrome" -> "PREMIUM";
            case "starry" -> "GOODNIGHT";
            case "tubeneon" -> "Live Music";
            case "circus" -> "PIZZA PALACE";
            case "poster" -> "GRAND OPENING\\nSaturday from 8 pm";
            case "club" -> "DANCE";
            default -> SAMPLE;
        };
    }

    /** True for the text a preset put there, which a new preset may replace; typed text is never overwritten. */
    public static boolean isSample(String text) {
        if (SAMPLE.equals(text) || "TEXT".equals(text))
            return true;
        for (String p : PRESETS)
            if (sampleFor(p).equals(text))
                return true;
        return false;
    }

    /** The props of a preset; unknown names give the plain look. */
    public static Map<String, String> preset(String name) {
        Map<String, String> m = new LinkedHashMap<>();
        switch (name == null ? "" : name.toLowerCase(Locale.ROOT)) {
            case "sign" -> { // a shop fascia
                kv(m, "font", "serif", "b", "1", "size", "0.5", "color", "F2D27A", "edge", "2A1A00", "edgew", "0.03",
                        "shadow", "1", "bg", "gradient", "bgc", "1F4A36", "bgc2", "0E2218", "frame", "bevel",
                        "framec", "C9A34A", "framew", "0.08", "pad", "0.28", "round", "0.02", "slab", "1", "sides", "1");
            }
            case "cafe" -> { // chalkboard
                kv(m, "font", "script", "b", "1", "size", "0.55", "color", "F4F1E8", "bg", "solid", "bgc", "26302B",
                        "frame", "bevel", "framec", "8A5A2B", "framew", "0.09", "pad", "0.3", "round", "0.03",
                        "slab", "1", "sides", "1");
            }
            case "diner" -> { // neon script in a bulb frame
                kv(m, "font", "script", "b", "1", "size", "0.65", "color", "FF4A4A", "neon", "1", "glow", "0.85",
                        "bg", "solid", "bgc", "10151C", "frame", "marquee", "framec", "FFF0C0", "framew", "0.12",
                        "pad", "0.35", "round", "0.05", "lit", "1", "sides", "1");
            }
            case "cyberpunk" -> { // pink to cyan neon over a dark grid
                kv(m, "font", "block", "b", "0", "size", "0.7", "color", "FF2AA0", "color2", "2AF0FF", "fill", "gradient",
                        "neon", "1", "glow", "1", "bg", "grid", "bgc", "07000F", "bgc2", "3A0A66", "frame", "tube",
                        "framec", "2AF0FF", "framew", "0.05", "pad", "0.3", "round", "0.04", "fx", "broken", "fxs", "1.2",
                        "lit", "1", "sides", "1");
            }
            case "cyberticker" -> { // scrolling neon ad board with a NET badge
                kv(m, "font", "mono", "b", "1", "size", "0.34", "color", "2AF0FF", "neon", "1", "glow", "0.8",
                        "bg", "solid", "bgc", "06000F", "frame", "tube", "framec", "FF2AA0", "framew", "0.04",
                        "pad", "0.1", "w", "7", "h", "0.45", "scroll", "left", "speed", "1.6", "gap", "2", "fade", "1",
                        "badge", "NET", "badgec", "FF2AA0", "badgetc", "000000", "lit", "1", "sides", "1");
            }
            case "hacker" -> { // green terminal, typing
                kv(m, "font", "mono", "b", "1", "size", "0.5", "color", "00FF66", "glow", "0.6", "bg", "grid",
                        "bgc", "001A0A", "bgc2", "00552A", "frame", "line", "framec", "00FF66", "framew", "0.03",
                        "pad", "0.25", "fx", "type", "fxs", "1", "lit", "1", "sides", "1");
            }
            case "wooden" -> {
                kv(m, "font", "serif", "b", "1", "size", "0.42", "color", "2B1A0C", "bg", "wood", "bgc", "9A6A38",
                        "frame", "bevel", "framec", "5A3A1A", "framew", "0.07", "pad", "0.2", "round", "0.03",
                        "mount", "post", "mh", "1.1", "mc", "5A3A1A", "slab", "1", "sides", "1");
            }
            case "hanging" -> {
                kv(m, "font", "script", "b", "1", "size", "0.5", "color", "FFF1D0", "edge", "3A2008", "edgew", "0.03",
                        "bg", "wood", "bgc", "7A4E26", "frame", "line", "framec", "3A2008", "framew", "0.05",
                        "pad", "0.22", "round", "0.05", "mount", "chains", "mh", "0.9", "mc", "55585E", "slab", "1",
                        "sides", "1");
            }
            case "neon" -> {
                kv(m, "font", "round", "b", "0", "size", "0.62", "color", "FF2AA0", "neon", "1", "glow", "0.9",
                        "bg", "solid", "bgc", "0A0A14", "bga", "0.88", "round", "0.1", "frame", "tube",
                        "framec", "2AF0FF", "framew", "0.05", "pad", "0.28", "fx", "broken", "fxs", "1", "lit", "1",
                        "sides", "1");
            }
            case "billboard" -> {
                kv(m, "font", "block", "b", "0", "size", "0.9", "color", "FFFFFF", "edge", "0A1230", "edgew", "0.03",
                        "bg", "gradient", "bgc", "2A4FA8", "bgc2", "0B1230", "frame", "bevel", "framec", "8A8F99",
                        "framew", "0.12", "pad", "0.35", "w", "6", "h", "2.6", "mount", "posts", "mh", "2.2",
                        "mc", "55585E", "slab", "1", "sides", "1");
            }
            case "ticker" -> {
                kv(m, "font", "sans", "b", "1", "size", "0.34", "color", "FFFFFF", "bg", "solid", "bgc", "0C1426",
                        "frame", "line", "framec", "D01818", "framew", "0.04", "pad", "0.1", "w", "7", "h", "0.42",
                        "scroll", "left", "speed", "1.4", "gap", "1.5", "fade", "1", "badge", "BREAKING",
                        "badgec", "D01818", "lit", "1", "sides", "1");
            }
            case "led" -> {
                kv(m, "matrix", "round", "rows", "9", "size", "0.7", "color", "FF8A00", "glow", "0.45", "bg", "solid",
                        "bgc", "070707", "frame", "bevel", "framec", "2A2A2A", "framew", "0.06", "pad", "0.1",
                        "w", "6", "scroll", "left", "speed", "2", "gap", "1", "off", "1", "lit", "1", "sides", "1");
            }
            case "marquee" -> {
                kv(m, "font", "block", "b", "0", "size", "0.7", "color", "FFD84A", "edge", "5A0A0A", "edgew", "0.03",
                        "bg", "gradient", "bgc", "B01818", "bgc2", "5A0808", "frame", "marquee", "framec", "FFD84A",
                        "framew", "0.13", "pad", "0.3", "fx", "pulse", "fxs", "1", "lit", "1", "sides", "1");
            }
            case "retro" -> {
                kv(m, "font", "block", "b", "0", "size", "0.7", "color", "00F0FF", "color2", "FF00C8",
                        "fill", "gradient", "edge", "1A0033", "edgew", "0.03", "glow", "0.55", "bg", "grid",
                        "bgc", "170033", "bgc2", "7A1FCC", "frame", "tube", "framec", "FF00C8", "framew", "0.04",
                        "pad", "0.3", "round", "0.06", "lit", "1", "sides", "1");
            }
            case "hazard" -> {
                kv(m, "font", "block", "b", "0", "size", "0.6", "color", "FFFFFF", "edge", "000000", "edgew", "0.09",
                        "bg", "stripes", "bgc", "D9A800", "bgc2", "1A1A1A", "frame", "line", "framec", "111111",
                        "framew", "0.06", "pad", "0.25", "fx", "pulse", "fxs", "1", "sides", "1");
            }
            // The three below are lettering only: no background, frame, slab or mount.
            case "neontext" -> {
                kv(m, "font", "round", "b", "0", "size", "0.62", "color", "FF2AA0", "neon", "1", "glow", "0.95",
                        "lit", "1", "sides", "1");
            }
            case "cybertext" -> {
                kv(m, "font", "block", "b", "0", "size", "0.7", "color", "FF2AA0", "color2", "2AF0FF", "fill", "gradient",
                        "neon", "1", "glow", "1", "fx", "broken", "fxs", "1.2", "lit", "1", "sides", "1");
            }
            case "shoptext" -> {
                kv(m, "font", "serif", "b", "1", "size", "0.5", "color", "F2D27A", "edge", "2A1A00", "edgew", "0.03",
                        "shadow", "1", "lit", "1", "sides", "1");
            }
            case "gold" -> { // luxury: gold gradient lettering on black, double frame
                kv(m, "font", "serif", "b", "1", "size", "0.55", "color", "F6D774", "color2", "B8862B", "fill", "gradient",
                        "edge", "3A2600", "edgew", "0.03", "shadow", "1", "bg", "solid", "bgc", "0B0B0B", "frame", "double",
                        "framec", "D4AF37", "framew", "0.06", "pad", "0.3", "round", "0.02", "slab", "1", "lit", "1", "sides", "1");
            }
            // Board-less, with a built-in letter effect (lfx) so the letters move on their own.
            case "frost" -> {
                kv(m, "font", "round", "b", "0", "size", "0.62", "color", "D8F6FF", "color2", "4FC3FF", "fill", "gradient",
                        "edge", "0B3A66", "edgew", "0.025", "neon", "1", "glow", "0.8", "lfx", "pulse", "lfxs", "0.6", "lfxa", "0.5",
                        "lit", "1", "sides", "1");
            }
            case "inferno" -> {
                kv(m, "font", "block", "b", "0", "size", "0.7", "color", "FFD23A", "edge", "2A0500", "edgew", "0.03",
                        "glow", "0.7", "lfx", "fire", "lfxs", "1.2", "lit", "1", "sides", "1");
            }
            case "graffiti" -> {
                kv(m, "font", "script", "b", "1", "size", "0.7", "fill", "rainbow", "edge", "000000", "edgew", "0.05",
                        "shadow", "1", "lit", "1", "sides", "1");
            }
            case "bubble" -> {
                kv(m, "font", "round", "b", "1", "size", "0.6", "color", "7CFFB0", "edge", "0B3D2A", "edgew", "0.04",
                        "shadow", "1", "lfx", "bounce", "lfxs", "0.8", "lit", "1", "sides", "1");
            }
            case "horror" -> {
                kv(m, "font", "serif", "b", "1", "size", "0.6", "color", "B3121A", "edge", "000000", "edgew", "0.04",
                        "glow", "0.5", "lfx", "flicker", "lfxs", "1.5", "lit", "1", "sides", "1");
            }
            case "outrun" -> {
                kv(m, "font", "block", "b", "0", "size", "0.7", "color", "00F0FF", "color2", "FF00C8", "fill", "gradient",
                        "edge", "1A0033", "edgew", "0.03", "neon", "1", "glow", "0.7", "lfx", "pulse", "lfxs", "0.7",
                        "lit", "1", "sides", "1");
            }
            case "subtitle" -> { // a dark caption bar, typed out in a loop
                kv(m, "font", "sans", "b", "1", "size", "0.35", "color", "FFFFFF", "shadow", "1", "bg", "solid",
                        "bgc", "000000", "bga", "0.6", "round", "0.08", "pad", "0.12", "lfx", "type", "lfxs", "1.5",
                        "lit", "1", "sides", "1");
            }
            case "glitch" -> {
                kv(m, "font", "mono", "b", "1", "size", "0.6", "color", "2AF0FF", "edge", "FF2AA0", "edgew", "0.02",
                        "glow", "0.6", "lfx", "glitch", "lfxs", "1.2", "lit", "1", "sides", "1");
            }
            // The looks below show off vertical text, the newer backgrounds and board animations.
            case "hotel" -> { // a vertical neon blade sign, comets running round its tube
                kv(m, "dir", "v", "font", "block", "b", "0", "size", "0.6", "color", "FF3A5A", "neon", "1", "glow", "0.9",
                        "bg", "solid", "bgc", "0A0710", "frame", "tube", "framec", "FFC24A", "framew", "0.05", "pad", "0.25",
                        "round", "0.08", "banim", "chase", "bas", "1", "lit", "1", "slab", "1", "sides", "1");
            }
            case "terminal" -> { // an old CRT: scanlines, a refresh bar rolling down, green type
                kv(m, "font", "mono", "b", "1", "size", "0.45", "color", "5BFF8F", "glow", "0.7", "bg", "crt",
                        "bgc", "031208", "bgc2", "0B3A1A", "frame", "bevel", "framec", "2A2E2A", "framew", "0.1",
                        "pad", "0.3", "round", "0.12", "fx", "type", "fxs", "1", "banim", "scan", "bas", "1", "lit", "1",
                        "slab", "1", "sides", "1");
            }
            case "synthwave" -> { // a sunset over a grid floor, chrome-gradient title
                kv(m, "font", "block", "b", "0", "size", "0.7", "color", "FFE36A", "color2", "FF3AB0", "fill", "gradient",
                        "edge", "1A0033", "edgew", "0.04", "glow", "0.5", "bg", "synth", "bgc", "1A0638", "bgc2", "FF3AB0",
                        "frame", "tube", "framec", "2AF0FF", "framew", "0.04", "pad", "0.4", "round", "0.04",
                        "banim", "breathe", "bas", "0.6", "lit", "1", "sides", "1");
            }
            case "chrome" -> { // brushed metal plate, a sheen sweeping across now and then
                kv(m, "font", "serif", "b", "1", "size", "0.55", "color", "1A1C20", "edge", "E8ECF0", "edgew", "0.015",
                        "bg", "metal", "bgc", "B8BEC6", "frame", "bevel", "framec", "6A7078", "framew", "0.07", "pad", "0.28",
                        "round", "0.03", "banim", "shimmer", "bas", "1", "slab", "1", "sides", "1");
            }
            case "starry" -> { // a night sky drifting behind soft white lettering
                kv(m, "font", "script", "b", "1", "size", "0.6", "color", "FFF6D8", "glow", "0.6", "bg", "stars",
                        "bgc", "070B24", "bgc2", "9FB8FF", "frame", "line", "framec", "3A4A8A", "framew", "0.03",
                        "pad", "0.35", "round", "0.1", "banim", "scroll", "bas", "0.5", "lit", "1", "sides", "1");
            }
            // The four below show bent-tube lettering, curved text, per-line styles and a board that follows music.
            case "tubeneon" -> { // bent glass tubes on their own, no board
                kv(m, "font", "tube", "size", "0.7", "color", "FF3A8A", "glow", "0.9", "lit", "1", "sides", "1");
            }
            case "circus" -> { // a round shop sign: the name arches over a bulb-framed board
                kv(m, "font", "block", "b", "0", "size", "0.6", "color", "FFD84A", "edge", "5A0A0A", "edgew", "0.03",
                        "arc", "110", "bg", "gradient", "bgc", "B01818", "bgc2", "5A0808", "frame", "marquee",
                        "framec", "FFD84A", "framew", "0.13", "pad", "0.3", "round", "0.3", "lit", "1", "sides", "1");
            }
            case "poster" -> { // a big title over a small subtitle, each line its own size and colour
                kv(m, "font", "serif", "b", "1", "size", "0.5", "color", "FFFFFF", "lsize", "1.4|0.6", "lcolor", "FFD84A|DDE6FF",
                        "shadow", "1", "bg", "gradient", "bgc", "1A2A5A", "bgc2", "0A1024", "frame", "double", "framec", "FFD84A",
                        "framew", "0.06", "pad", "0.3", "round", "0.04", "slab", "1", "lit", "1", "sides", "1");
            }
            case "club" -> { // tube letters on a black board that flashes and scans on the beat
                kv(m, "font", "tube", "size", "0.75", "color", "2AF0FF", "glow", "0.9", "bg", "solid", "bgc", "120820",
                        "frame", "tube", "framec", "FF2AA0", "framew", "0.05", "pad", "0.3", "round", "0.1", "banim", "scan",
                        "bas", "1.5", "bsync", "beat", "lit", "1", "sides", "1");
            }
            default -> {
                kv(m, "font", "sans", "b", "1", "size", "0.5", "color", "FFFFFF", "edge", "202020", "edgew", "0.015",
                        "shadow", "1", "lit", "1");
            }
        }
        return m;
    }

    private static void kv(Map<String, String> m, String... pairs) {
        for (int i = 0; i + 1 < pairs.length; i += 2)
            m.put(pairs[i], pairs[i + 1]);
    }

    // ------------------------------------------------------------------ size estimate

    static float num(Map<String, String> p, String key, float def, float min, float max) {
        String v = p.get(key);
        if (v == null)
            return def;
        try {
            float f = Float.parseFloat(v.trim());
            return Float.isFinite(f) ? Mth.clamp(f, min, max) : def;
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /**
     * A generous guess at {@code {width, height, lift}} of a text layer in blocks (lift = how far a post or posts raise
     * it). The real size depends on the font, which only the client has; this only has to cover the reach box.
     */
    public static float[] estimate(HologramLayer layer) {
        Map<String, String> p = layer.props();
        float size = num(p, "size", 0.5F, 0.1F, 4.0F);
        float pad = num(p, "pad", 0.15F, 0.0F, 1.0F);
        float ls = num(p, "ls", 1.0F, 0.8F, 2.0F);
        String[] lines = layer.id().split("\\\\n", -1);
        int longest = 1;
        for (String l : lines)
            longest = Math.max(longest, l.length());
        boolean matrix = !"".equals(p.getOrDefault("matrix", "")) && !"none".equals(p.get("matrix"));
        float textW = longest * size * (matrix ? 0.7F : 0.62F);
        float textH = Math.min(lines.length, MAX_LINES) * size * ls;
        String dir = p.getOrDefault("dir", "h");
        if (!matrix && (dir.equals("v") || dir.equals("vertical"))) { // stacked: each line is a column of letters
            textW = Math.min(lines.length, MAX_LINES) * size * 1.0F;
            textH = longest * size * ls;
        }
        String lsize = p.get("lsize");
        if (lsize != null && !lsize.isBlank()) { // per-line sizes: widest factor for width, the sum for height
            String[] f = lsize.split("\\|", -1);
            float most = 1.0F, sum = 0.0F;
            for (int i = 0; i < Math.min(lines.length, MAX_LINES); i++) {
                float m = i < f.length ? num(Map.of("v", f[i]), "v", 1.0F, 0.3F, 3.0F) : 1.0F;
                most = Math.max(most, m);
                sum += m;
            }
            textW *= most;
            textH = sum * size * ls;
        }
        float arc = Math.abs(num(p, "arc", 0.0F, -300.0F, 300.0F));
        if (arc > 0.0F) // a curve drops the ends by up to the text's width
            textH += textW * Math.min(1.0F, arc / 180.0F) * 0.7F + size;
        String scroll = p.getOrDefault("scroll", "none");
        float w = num(p, "w", 0.0F, 0.0F, 24.0F);
        float h = num(p, "h", 0.0F, 0.0F, 12.0F);
        if (w <= 0.0F)
            w = "none".equals(scroll) || "up".equals(scroll) || "down".equals(scroll) ? textW : 6.0F;
        if (h <= 0.0F)
            h = "up".equals(scroll) || "down".equals(scroll) ? Math.min(textH, size * 3.0F) : textH;
        String badge = p.getOrDefault("badge", "");
        float badgeW = badge.isEmpty() ? 0.0F : badge.length() * size * 0.7F + pad * 2.0F + 0.12F;
        float lift = switch (p.getOrDefault("mount", "none")) {
            case "post", "posts" -> num(p, "mh", 1.0F, 0.0F, 6.0F);
            default -> 0.0F;
        };
        return new float[] { Math.min(badgeW + w + pad * 2.0F + 0.3F, 40.0F), Math.min(h + pad * 2.0F + 0.3F, 20.0F), lift };
    }
}
