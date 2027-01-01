package dev.watdafawx.foxstweaks;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * The one rule for our own search boxes, client and server: every typed word, in any order, capitals aside and an
 * underscore the same as a space; the closest names first.
 */
public final class TextMatch {
    private static final String[] NONE = new String[0];

    private TextMatch() {
    }

    public static String fold(String s) {
        return s.toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    /** Split before folding, so {@code @ars_nouveau} stays one word. */
    public static String[] words(String typed) {
        if (typed == null || typed.isBlank())
            return NONE;

        String[] words = typed.trim().split("\\s+");

        for (int i = 0; i < words.length; i++)
            words[i] = fold(words[i]);

        return words;
    }

    public static boolean matches(String[] words, String... fields) {
        if (words.length == 0)
            return true;

        String hay = " " + fold(String.join(" ", fields));

        for (String word : words)
            if (!holds(hay, word))
                return false;

        return true;
    }

    private static boolean holds(String hay, String word) {
        if (hay.contains(word))
            return true;

        // "c:iron" finds c:ingots/iron.
        int colon = word.indexOf(':');
        return colon > 0 && hay.contains(" " + word.substring(0, colon + 1)) && hay.contains(word.substring(colon + 1));
    }

    /** Lower is better: the whole name, its start, whole words inside it, anywhere in it, matched elsewhere only. */
    public static int rank(String[] words, String name) {
        String text = fold(name), typed = String.join(" ", words);

        if (text.equals(typed))
            return 0;

        if (text.startsWith(typed))
            return 1;

        if ((" " + text + " ").contains(" " + typed + " "))
            return 2;

        for (String word : words)
            if (!text.contains(word))
                return 4;

        return 3;
    }

    /** Best names first; the order the list already has breaks ties, and an empty search leaves it alone. */
    public static <T> void sort(List<T> list, String[] words, Function<? super T, String> name) {
        if (words.length > 0)
            list.sort(Comparator.comparingInt(t -> rank(words, name.apply(t))));
    }
}
