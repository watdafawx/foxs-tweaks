package dev.watdafawx.foxstweaks.hologram;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

import dev.watdafawx.foxstweaks.hologram.HologramTextMarkup.Style;

/**
 * A text layer's text as the Creator's field shows it: the letters without their {@link HologramTextMarkup} tags, each with
 * its own style, and {@link #BREAK} for a new line. Typing in it keeps the styles of the letters around; {@link #raw()} writes
 * the tags back. Pure Java.
 */
public final class HologramTextEdit {
    /** One visible character per new line, since a one-line text field cannot hold a real one. */
    public static final char BREAK = '↵';

    private final StringBuilder text = new StringBuilder();
    private final List<Style> styles = new ArrayList<>();

    private HologramTextEdit() {
    }

    public static HologramTextEdit of(String raw) {
        var out = new HologramTextEdit();
        var parsed = HologramTextMarkup.parse(raw);

        for (int l = 0; l < parsed.lines.length; l++) {
            if (l > 0) {
                out.text.append(BREAK);
                // Like the letter before it, so a style over several lines stays one tag.
                out.styles.add(out.styles.isEmpty() ? HologramTextMarkup.PLAIN : out.styles.get(out.styles.size() - 1));
            }

            out.text.append(parsed.lines[l]);
            out.styles.addAll(List.of(parsed.styles[l]));
        }

        return out;
    }

    public String visible() {
        return text.toString();
    }

    public Style style(int at) {
        return at >= 0 && at < styles.size() ? styles.get(at) : HologramTextMarkup.PLAIN;
    }

    /** Makes the visible text {@code now}: what is new gets the style of the letter before it (at the start, of the first one). */
    public HologramTextEdit retype(String now) {
        int max = Math.min(text.length(), now.length()), head = 0, tail = 0;

        while (head < max && text.charAt(head) == now.charAt(head))
            head++;

        while (tail < max - head && text.charAt(text.length() - 1 - tail) == now.charAt(now.length() - 1 - tail))
            tail++;

        Style like = style(head > 0 ? head - 1 : 0);
        styles.subList(head, text.length() - tail).clear();

        for (int i = head; i < now.length() - tail; i++)
            styles.add(i, like);

        text.setLength(0);
        text.append(now);
        return this;
    }

    /** Restyles the letters {@code from..to}; all of them when that range is empty. */
    public HologramTextEdit restyle(int from, int to, UnaryOperator<Style> with) {
        if (from == to) {
            from = 0;
            to = styles.size();
        }

        for (int i = Math.max(0, from); i < Math.min(to, styles.size()); i++)
            styles.set(i, with.apply(styles.get(i)));

        return this;
    }

    public String raw() {
        var out = new StringBuilder();
        Style on = HologramTextMarkup.PLAIN;

        for (int i = 0; i < text.length(); i++) {
            on = change(out, on, styles.get(i));
            char c = text.charAt(i);

            if (c == BREAK)
                out.append("\\n");
            else
                out.append(c);
        }

        change(out, on, HologramTextMarkup.PLAIN);
        return out.toString();
    }

    private static Style change(StringBuilder out, Style from, Style to) {
        if (from.color() != to.color() && from.color() != -1)
            out.append("[/c]");

        if (from.edge() != to.edge() && from.edge() != -1)
            out.append("[/e]");

        for (int k = HologramTextMarkup.FX_NAMES.length - 1; k >= 0; k--)
            if ((from.fx() & ~to.fx() & 1 << k) != 0)
                out.append("[/").append(HologramTextMarkup.FX_NAMES[k]).append(']');

        for (int k = 0; k < HologramTextMarkup.FX_NAMES.length; k++)
            if ((to.fx() & ~from.fx() & 1 << k) != 0)
                out.append('[').append(HologramTextMarkup.FX_NAMES[k]).append(']');

        if (from.edge() != to.edge() && to.edge() != -1)
            out.append(String.format("[e=%06X]", to.edge()));

        if (from.color() != to.color() && to.color() != -1)
            out.append(String.format("[c=%06X]", to.color()));

        return to;
    }
}
