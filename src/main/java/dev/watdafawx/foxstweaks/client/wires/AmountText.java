package dev.watdafawx.foxstweaks.client.wires;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.regex.Pattern;

import dev.watdafawx.foxstweaks.wires.WireAmounts;
import net.minecraft.client.gui.Font;

/** Amounts as players write them: 500, 12,800, 10k, 1.5M, 2G. */
final class AmountText {
    /** What {@link #parse} answers for anything that is no amount. */
    static final long NONE = -1;
    private static final String UNITS = "kmgt";
    private static final Pattern AMOUNT = Pattern.compile("(\\d{1,3}(?:,\\d{3})+|\\d+)?(\\.\\d+)?\\s*([kmgt])?");

    /** Nothing written is 0. More than {@link WireAmounts#MOST} and parts of a whole one are no amount either. */
    static long parse(String text) {
        var s = text.strip().toLowerCase(Locale.ROOT);

        if (s.isEmpty())
            return 0;

        var m = AMOUNT.matcher(s);

        if (!m.matches() || m.group(1) == null && m.group(2) == null)
            return NONE;

        String whole = m.group(1) == null ? "0" : m.group(1).replace(",", ""), part = m.group(2) == null ? "" : m.group(2);
        var n = new BigDecimal(whole + part).movePointRight(m.group(3) == null ? 0 : 3 * (UNITS.indexOf(m.group(3)) + 1));

        if (n.compareTo(BigDecimal.valueOf(WireAmounts.MOST)) > 0 || n.stripTrailingZeros().scale() > 0)
            return NONE;

        return n.longValueExact();
    }

    /** 12.8k for 12800, and all digits when that would take more than four of them or save no room. Never rounds. */
    static String brief(long n) {
        String digits = Long.toString(n), kept = digits.replaceAll("0+$", "");

        if (n < 1000 || kept.length() > 4 || digits.length() - kept.length() < 2)
            return digits;

        var unit = Math.min((digits.length() - 1) / 3, UNITS.length());
        return BigDecimal.valueOf(n).movePointLeft(3 * unit).stripTrailingZeros().toPlainString() + "kMGT".charAt(unit - 1);
    }

    static String full(long n) {
        return String.format(Locale.ROOT, "%,d", n);
    }

    /** All of a number when there is room for it, else as much as fits: "99,900", "2.099G", "137G". */
    static String fitting(Font font, long n, int room) {
        if (n < 10_000 || font.width(full(n)) <= room)
            return full(n);

        var thousands = (int) Math.log10(n) / 3;

        for (var digits = 3;; digits--) {
            var text = BigDecimal.valueOf(n).movePointLeft(3 * thousands).setScale(digits, RoundingMode.DOWN).stripTrailingZeros().toPlainString()
                    + "kMGT".charAt(thousands - 1);

            if (digits == 0 || font.width(text) <= room)
                return text;
        }
    }

    /** So many for one tick, in as many digits as say something: "2,000", "12.8", "0.013". */
    static String rate(Font font, double n, int room) {
        if (n >= 1_000_000)
            return fitting(font, (long) n, room);

        return n >= 100 || n == Math.rint(n) ? full(Math.round(n)) : new BigDecimal(n).round(new MathContext(n < 1 ? 2 : 3)).stripTrailingZeros().toPlainString();
    }

    private AmountText() {
    }
}
