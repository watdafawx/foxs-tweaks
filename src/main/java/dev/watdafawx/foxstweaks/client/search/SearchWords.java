package dev.watdafawx.foxstweaks.client.search;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Supplier;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import org.jetbrains.annotations.Nullable;

/**
 * The names one of our own search boxes looks through. A box registered here is completed and corrected from that list
 * alone, never from {@link SearchVocab}: "sto" in a list of villager jobs must offer Stone Mason, not Stone. A list
 * without a match gets no suggestion. Render thread only.
 */
public final class SearchWords {
    /** How long a read list is kept while the player types: some hold every item in the game. */
    private static final long KEEP_MS = 1500;
    private static final int MAX_SEEN = 20_000;

    private static final Map<EditBox, SearchWords> BOXES = new WeakHashMap<>();
    /** Names of lists the server sends in pages, collected as they arrive; dropped with the connection. */
    private static final Map<String, Set<String>> SEEN = new HashMap<>();
    private static Object seenOn;

    private final Supplier<? extends Collection<String>> source;
    @Nullable
    private final String pagedKey;
    private List<String> names = List.of();
    private final Map<String, Integer> words = new HashMap<>();
    private long readAt;

    private SearchWords(Supplier<? extends Collection<String>> source, @Nullable String pagedKey) {
        this.source = source;
        this.pagedKey = pagedKey;
    }

    /** {@code source} gives every name the box can find, before its own filter. */
    public static <T extends EditBox> T of(T box, Supplier<? extends Collection<String>> source) {
        BOXES.put(box, new SearchWords(source, null));
        return box;
    }

    /**
     * For a list the server filters and sends in pages: {@code source} gives the rows here now, and the names of earlier
     * replies under {@code key} are remembered. What is typed is never swapped for a correction, since the server may
     * know a name we have not seen.
     */
    public static <T extends EditBox> T paged(T box, String key, Supplier<? extends Collection<String>> source) {
        BOXES.put(box, new SearchWords(source, key));
        return box;
    }

    @Nullable
    static SearchWords get(EditBox box) {
        return BOXES.get(box);
    }

    boolean complete() {
        return pagedKey == null;
    }

    private void read() {
        long now = System.currentTimeMillis();

        if (readAt != 0 && now - readAt < KEEP_MS && complete())
            return;

        readAt = now;
        Set<String> out = new LinkedHashSet<>();

        for (String raw : source.get()) {
            String name = raw == null ? null : ChatFormatting.stripFormatting(raw);

            if (name != null && !name.isBlank())
                out.add(name.toLowerCase(Locale.ROOT).trim());
        }

        if (!complete()) {
            Object connection = Minecraft.getInstance().getConnection();

            if (seenOn != connection) {
                SEEN.clear();
                seenOn = connection;
            }

            Set<String> seen = SEEN.computeIfAbsent(pagedKey, k -> new LinkedHashSet<>());

            if (seen.size() < MAX_SEEN)
                seen.addAll(out);

            out = seen;
        }

        names = new ArrayList<>(out);
        words.clear();

        for (String name : names)
            for (String word : name.split("[^\\p{L}\\p{N}]+"))
                if (word.length() >= 3)
                    words.merge(word, 1, Integer::sum);
    }

    /**
     * What to add after {@code typed}: the rest of the shortest name it starts, else the rest of the word it stops in,
     * in a name that holds the whole text. So taking the suggestion always leaves something in the list.
     */
    @Nullable
    String completion(String typed) {
        String text = typed.toLowerCase(Locale.ROOT);

        if (text.length() < 2 || text.endsWith(" "))
            return null;

        read();
        String whole = null;
        Map<String, Integer> rest = new HashMap<>();

        for (String name : names) {
            // An id is only finished word by word: "mine" should not become one mod's shortest id.
            if (name.startsWith(text) && name.length() > text.length() && name.indexOf(':') < 0
                    && (whole == null || name.length() < whole.length()))
                whole = name;

            for (int at = name.indexOf(text); at >= 0; at = name.indexOf(text, at + 1)) {
                if (at > 0 && Character.isLetterOrDigit(name.charAt(at - 1)))
                    continue;

                int from = at + text.length(), to = from;

                while (to < name.length() && Character.isLetterOrDigit(name.charAt(to)))
                    to++;

                if (to > from)
                    rest.merge(name.substring(from, to), 1, Integer::sum);
            }
        }

        if (whole != null)
            return whole.substring(text.length());

        String best = null;

        for (var e : rest.entrySet()) {
            int more = best == null ? 1 : e.getValue() - rest.get(best);

            // Ties go to the shorter word, then the alphabet, so the same text always gives the same answer.
            if (more > 0 || more == 0 && (e.getKey().length() < best.length()
                    || e.getKey().length() == best.length() && e.getKey().compareTo(best) < 0))
                best = e.getKey();
        }

        return best;
    }

    /** {@code typed} with each word no name holds swapped for the closest one in the list, or null when none is. */
    @Nullable
    String correction(String typed) {
        if (typed.length() < 4)
            return null;

        read();
        String[] tokens = typed.split(" ", -1);
        boolean changed = false;

        for (int i = 0; i < tokens.length; i++) {
            String word = tokens[i].toLowerCase(Locale.ROOT);

            if (word.length() < 4 || !word.chars().allMatch(Character::isLetter) || names.stream().anyMatch(n -> n.contains(word))
                    || !complete() && SearchVocab.knows(word))
                continue;

            String near = closest(word);

            if (near == null)
                continue;

            tokens[i] = Character.isUpperCase(tokens[i].charAt(0)) ? Character.toUpperCase(near.charAt(0)) + near.substring(1) : near;
            changed = true;
        }

        return changed ? String.join(" ", tokens) : null;
    }

    @Nullable
    private String closest(String word) {
        int max = word.length() >= 8 ? 2 : 1, bestDist = max + 1, bestCount = 0;
        String best = null;

        for (var e : words.entrySet()) {
            String candidate = e.getKey();

            if (candidate.charAt(0) != word.charAt(0) || Math.abs(candidate.length() - word.length()) > max)
                continue;

            int d = SearchVocab.distance(word, candidate, max);

            if (d > max || d > bestDist || d == bestDist && (e.getValue() < bestCount
                    || e.getValue() == bestCount && candidate.compareTo(best) > 0))
                continue;

            best = candidate;
            bestDist = d;
            bestCount = e.getValue();
        }

        return best;
    }
}
