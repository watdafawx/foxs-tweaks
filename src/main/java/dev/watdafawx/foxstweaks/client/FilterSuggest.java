package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import dev.watdafawx.foxstweaks.TextMatch;
import net.minecraft.core.registries.BuiltInRegistries;
import net.neoforged.fml.ModList;

/** What the line for a {@code #tag} or {@code @mod} can be completed to. */
final class FilterSuggest {
    /** {@code value} is what goes in the line, {@code name} the mod's own name or nothing. */
    record Entry(String value, String name) {
    }

    private FilterSuggest() {
    }

    /** Best first. {@code @} asks for mods only, {@code #} for tags only, neither for both. */
    static List<Entry> find(String line) {
        String typed = line.trim();
        char sigil = typed.isEmpty() ? 0 : typed.charAt(0);
        if (typed.isEmpty() || sigil == '*')
            return List.of();

        if (sigil == '#' || sigil == '@')
            typed = typed.substring(1);

        String[] words = TextMatch.words(typed);
        List<Entry> found = new ArrayList<>();

        if (sigil != '#') {
            BuiltInRegistries.ITEM.keySet().stream().map(id -> id.getNamespace()).distinct().forEach(mod -> {
                String name = ModList.get().getModContainerById(mod).map(c -> c.getModInfo().getDisplayName()).orElse("");
                if (TextMatch.matches(words, mod, name))
                    found.add(new Entry("@" + mod, name));
            });
        }

        if (sigil != '@') {
            BuiltInRegistries.ITEM.getTagNames().map(tag -> tag.location().toString()).forEach(tag -> {
                if (TextMatch.matches(words, tag))
                    found.add(new Entry("#" + tag, ""));
            });
        }

        // Mods before tags where both are as good, then the shortest: "c:ingots" before "c:ingots/iron".
        found.sort(Comparator.<Entry>comparingInt(e -> TextMatch.rank(words, e.value().substring(1)))
                .thenComparingInt(e -> e.value().charAt(0) == '@' ? 0 : 1).thenComparingInt(e -> e.value().length()).thenComparing(Entry::value));

        // Nothing left to complete.
        if (found.size() == 1 && found.getFirst().value().equals(line.trim()))
            return List.of();

        return found;
    }
}
