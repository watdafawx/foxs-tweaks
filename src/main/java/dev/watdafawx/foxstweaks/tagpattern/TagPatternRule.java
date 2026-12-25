package dev.watdafawx.foxstweaks.tagpattern;

import java.util.List;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * What turns an ordinary encoded pattern into a Tag Pattern: the example ingredient {@code item} stands for every item
 * of {@code tag}, {@code mode} says how each one's output is found, and {@code excluded} items are left out.
 */
public record TagPatternRule(String item, String tag, Mode mode, List<String> excluded) {
    public enum Mode { AUTO, RECIPE, AXE, NAME, SAME }

    private static final Codec<Mode> MODE = Codec.STRING.xmap(Mode::valueOf, Mode::name);

    public static final Codec<TagPatternRule> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("item").forGetter(TagPatternRule::item),
            Codec.STRING.fieldOf("tag").forGetter(TagPatternRule::tag),
            MODE.optionalFieldOf("mode", Mode.AUTO).forGetter(TagPatternRule::mode),
            Codec.STRING.listOf().optionalFieldOf("excluded", List.of()).forGetter(TagPatternRule::excluded)
    ).apply(i, TagPatternRule::new));

    public static final StreamCodec<ByteBuf, TagPatternRule> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, TagPatternRule::item,
            ByteBufCodecs.STRING_UTF8, TagPatternRule::tag,
            ByteBufCodecs.STRING_UTF8.map(Mode::valueOf, Mode::name), TagPatternRule::mode,
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), TagPatternRule::excluded,
            TagPatternRule::new);
}
