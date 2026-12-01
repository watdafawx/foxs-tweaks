package dev.watdafawx.foxstweaks.hologram;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Inline tags in a text layer's text, so single letters or words can have their own look and motion:
 * {@code [c=FF0000]red[/c]}, {@code [e=000000]outlined[/e]}, {@code [wave]..[/wave]}, {@code [bounce]}, {@code [shake]},
 * {@code [rainbow]}, {@code [drop]} (letters fall in one after another), {@code [pulse]}, {@code [type]}, {@code [glitch]}, {@code [flip]}, {@code [fire]} and {@code [flicker]}. Tags nest and may overlap; an unclosed tag
 * lasts to the end. Anything that is not a known tag (a lone {@code [}, {@code [x]}, {@code [c=zz]}) stays literal text,
 * so existing texts are unchanged. Pure Java: the server never needs it, the renderer and the Creator do.
 */
public final class HologramTextMarkup {
    public static final int WAVE = 1, BOUNCE = 2, SHAKE = 4, RAINBOW = 8, DROP = 16, PULSE = 32, TYPE = 64, GLITCH = 128,
            FLIP = 256, FIRE = 512, FLICKER = 1024, JELLY = 2048, SWING = 4096, SWEEP = 8192, ZOOM = 16384;
    public static final String[] FX_NAMES = { "wave", "bounce", "shake", "rainbow", "drop", "pulse", "type", "glitch", "flip", "fire",
            "flicker", "jelly", "swing", "sweep", "zoom" };

    /** What one letter looks like: {@code color}/{@code edge} are RGB or -1 for the layer's own, {@code fx} a bit mask. */
    public record Style(int color, int edge, int fx) {
    }

    public static final Style PLAIN = new Style(-1, -1, 0);

    /** The text with tags removed, split into lines, and the style of every character. */
    public static final class Parsed {
        public final String[] lines;
        public final Style[][] styles;
        /** True when at least one tag was found. */
        public final boolean tagged;

        Parsed(String[] lines, Style[][] styles, boolean tagged) {
            this.lines = lines;
            this.styles = styles;
            this.tagged = tagged;
        }
    }

    private static final Pattern TAG = Pattern.compile(
            "\\[(/?)(c|e|wave|bounce|shake|rainbow|drop|pulse|type|glitch|flip|fire|flicker|jelly|swing|sweep|zoom)(?:=#?([0-9A-Fa-f]{6}|[0-9A-Fa-f]{3}))?]", Pattern.CASE_INSENSITIVE);

    private HologramTextMarkup() {
    }

    public static Parsed parse(String id) {
        if (id == null)
            id = "";
        List<StringBuilder> lines = new ArrayList<>();
        List<List<Style>> styles = new ArrayList<>();
        lines.add(new StringBuilder());
        styles.add(new ArrayList<>());
        Deque<Integer> colours = new ArrayDeque<>();
        Deque<Integer> edges = new ArrayDeque<>();
        int[] fx = new int[FX_NAMES.length];
        boolean tagged = false;
        Matcher m = TAG.matcher(id);
        int n = id.length();
        for (int i = 0; i < n; ) {
            char ch = id.charAt(i);
            if (ch == '\\' && i + 1 < n && id.charAt(i + 1) == 'n') {
                if (lines.size() >= HologramText.MAX_LINES)
                    break;
                lines.add(new StringBuilder());
                styles.add(new ArrayList<>());
                i += 2;
                continue;
            }
            if (ch == '[') {
                m.region(i, n);
                if (m.lookingAt()) {
                    boolean close = !m.group(1).isEmpty();
                    String name = m.group(2).toLowerCase(Locale.ROOT);
                    String val = m.group(3);
                    boolean colourTag = name.equals("c") || name.equals("e");
                    if (colourTag ? (close == (val != null)) : val != null) {
                        // wrong shape ([c] without a colour, [/c=..], [wave=..]): literal text
                    } else {
                        tagged = true;
                        switch (name) {
                            case "c" -> push(colours, close, val);
                            case "e" -> push(edges, close, val);
                            default -> {
                                for (int k = 0; k < FX_NAMES.length; k++) {
                                    if (FX_NAMES[k].equals(name))
                                        fx[k] = Math.max(0, fx[k] + (close ? -1 : 1));
                                }
                            }
                        }
                        i = m.end();
                        continue;
                    }
                }
            }
            int mask = 0;
            for (int k = 0; k < fx.length; k++)
                if (fx[k] > 0)
                    mask |= 1 << k;
            Style s = colours.isEmpty() && edges.isEmpty() && mask == 0
                    ? PLAIN
                    : new Style(colours.isEmpty() ? -1 : colours.peek(), edges.isEmpty() ? -1 : edges.peek(), mask);
            lines.get(lines.size() - 1).append(ch);
            styles.get(styles.size() - 1).add(s);
            i++;
        }
        String[] outLines = new String[lines.size()];
        Style[][] outStyles = new Style[lines.size()][];
        for (int i = 0; i < outLines.length; i++) {
            outLines[i] = lines.get(i).toString();
            outStyles[i] = styles.get(i).toArray(new Style[0]);
        }
        return new Parsed(outLines, outStyles, tagged);
    }

    private static void push(Deque<Integer> stack, boolean close, String hex) {
        if (close) {
            if (!stack.isEmpty())
                stack.pop();
            return;
        }
        String h = hex.length() == 3
                ? "" + hex.charAt(0) + hex.charAt(0) + hex.charAt(1) + hex.charAt(1) + hex.charAt(2) + hex.charAt(2)
                : hex;
        stack.push(Integer.parseInt(h, 16) & 0xFFFFFF);
    }

    /** Text with every tag removed, lines joined by the {@code \n} marker. */
    public static String strip(String id) {
        return String.join("\\n", parse(id).lines);
    }

    /** Bit mask for a layer-wide letter effect name ("wave" ...), 0 for none or unknown. */
    public static int fxMask(String name) {
        if (name == null)
            return 0;
        String n = name.trim().toLowerCase(Locale.ROOT);
        for (int k = 0; k < FX_NAMES.length; k++)
            if (FX_NAMES[k].equals(n))
                return 1 << k;
        return 0;
    }
}
