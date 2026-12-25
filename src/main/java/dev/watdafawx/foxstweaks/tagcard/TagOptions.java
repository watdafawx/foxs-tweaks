package dev.watdafawx.foxstweaks.tagcard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;

/** What a key is matched against, and what scrolling on a filter slot offers for it. */
public final class TagOptions {
    private TagOptions() {
    }

    private static List<String> tags(AEKey key) {
        var out = new LinkedHashSet<String>();

        if (key instanceof AEItemKey item) {
            item.getItem().builtInRegistryHolder().tags().map(TagKey::location).forEach(t -> out.add(t.toString()));

            if (item.getItem() instanceof BlockItem block)
                block.getBlock().builtInRegistryHolder().tags().map(TagKey::location).forEach(t -> out.add(t.toString()));
        } else if (key instanceof AEFluidKey fluid)
            fluid.getFluid().builtInRegistryHolder().tags().map(TagKey::location).forEach(t -> out.add(t.toString()));

        return new ArrayList<>(out);
    }

    /** The same strings ExtendedAE's tag bus uses: every tag plus the id. Other kinds of key never match. */
    public static String[] inputs(AEKey key) {
        if (!(key instanceof AEItemKey || key instanceof AEFluidKey))
            return new String[0];

        var out = tags(key);
        out.add(key.getId().toString());
        return out.toArray(String[]::new);
    }

    /**
     * "" (the exact item), then its tags, common ({@code c:}) and specific first, then "every form of this material"
     * ({@code c:*}{@code /iron}) for a {@code c:ingots/iron}-like tag.
     */
    public static List<String> options(AEKey key) {
        var tags = tags(key);
        tags.sort(Comparator.<String, Boolean>comparing(t -> !t.startsWith("c:"))
                .thenComparing(t -> -t.chars().filter(c -> c == '/').count())
                .thenComparing(Comparator.naturalOrder()));

        var out = new ArrayList<String>();
        out.add("");
        out.addAll(tags);
        tags.stream().filter(t -> t.startsWith("c:") && t.indexOf('/') > 0)
                .map(t -> "c:*" + t.substring(t.lastIndexOf('/'))).distinct().forEach(out::add);
        return out;
    }
}
