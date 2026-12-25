package dev.watdafawx.foxstweaks.tagcard;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.watdafawx.foxstweaks.tag.TagExpression;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * What a Tag Card holds: the two expressions from the editor, and what was picked on filter slots. A pick is keyed by
 * the slot item's id, not the slot's number, so it survives slots moving and the card moving to another device.
 */
public record TagCardFilter(String include, String exclude, Map<String, Pick> picks, boolean matchAll) {
    /** @param term the tag or pattern the item stands for, "" for the exact item. */
    public record Pick(String term, boolean exclude) {
        static final Codec<Pick> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.STRING.optionalFieldOf("term", "").forGetter(Pick::term),
                Codec.BOOL.optionalFieldOf("exclude", false).forGetter(Pick::exclude))
                .apply(i, Pick::new));
        static final StreamCodec<RegistryFriendlyByteBuf, Pick> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(256), Pick::term, ByteBufCodecs.BOOL, Pick::exclude, Pick::new);
    }

    public static final int MAX_PICKS = 128;
    public static final TagCardFilter EMPTY = new TagCardFilter("", "");

    public static final Codec<TagCardFilter> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.optionalFieldOf("include", "").forGetter(TagCardFilter::include),
            Codec.STRING.optionalFieldOf("exclude", "").forGetter(TagCardFilter::exclude),
            Codec.unboundedMap(Codec.STRING, Pick.CODEC).optionalFieldOf("picks", Map.of()).forGetter(TagCardFilter::picks),
            Codec.BOOL.optionalFieldOf("match_all", false).forGetter(TagCardFilter::matchAll))
            .apply(i, TagCardFilter::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, TagCardFilter> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(TagExpression.MAX_LENGTH), TagCardFilter::include,
            ByteBufCodecs.stringUtf8(TagExpression.MAX_LENGTH), TagCardFilter::exclude,
            ByteBufCodecs.map(HashMap::new, ByteBufCodecs.stringUtf8(256), Pick.STREAM_CODEC, MAX_PICKS), TagCardFilter::picks,
            ByteBufCodecs.BOOL, TagCardFilter::matchAll,
            TagCardFilter::new);

    public TagCardFilter {
        picks = Map.copyOf(picks);
    }

    public TagCardFilter(String include, String exclude) {
        this(include, exclude, Map.of(), false);
    }

    public TagCardFilter withExpressions(String newInclude, String newExclude) {
        return new TagCardFilter(newInclude, newExclude, picks, matchAll);
    }

    public TagCardFilter withMatchAll(boolean all) {
        return new TagCardFilter(include, exclude, picks, all);
    }

    /** The exact item, not excluded, is what a slot does anyway, so that pick is forgotten. */
    public TagCardFilter withPick(String id, Pick pick) {
        var map = new LinkedHashMap<>(picks);

        if (pick.term().isEmpty() && !pick.exclude())
            map.remove(id);
        else if (map.containsKey(id) || map.size() < MAX_PICKS)
            map.put(id, pick);

        return new TagCardFilter(include, exclude, map, matchAll);
    }

    /** A blank card does nothing at all: the device behaves as if the slot were empty. */
    public boolean blank() {
        return include.isBlank() && exclude.isBlank() && picks.isEmpty() && !matchAll;
    }
}
