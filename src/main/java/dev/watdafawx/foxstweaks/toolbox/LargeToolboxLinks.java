package dev.watdafawx.foxstweaks.toolbox;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * A player's hotbar slots that are tied to Large Toolbox compartments. Lives in a synced player attachment (Create keeps
 * the same data in the player's persistent NBT and syncs it by hand).
 *
 * <p>A linked hotbar slot is topped up from its compartment and trimmed back into it, see {@link LargeToolboxHandler}.
 */
public record LargeToolboxLinks(List<Link> links) {
    public static final LargeToolboxLinks EMPTY = new LargeToolboxLinks(List.of());

    public record Link(int hotbar, ResourceKey<Level> dimension, BlockPos pos, int compartment) {
        public static final Codec<Link> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.fieldOf("hotbar").forGetter(Link::hotbar),
                Level.RESOURCE_KEY_CODEC.fieldOf("dimension").forGetter(Link::dimension),
                BlockPos.CODEC.fieldOf("pos").forGetter(Link::pos),
                Codec.INT.fieldOf("compartment").forGetter(Link::compartment)
        ).apply(i, Link::new));

        public static final StreamCodec<RegistryFriendlyByteBuf, Link> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Link::hotbar,
                ResourceKey.streamCodec(Registries.DIMENSION), Link::dimension,
                BlockPos.STREAM_CODEC, Link::pos,
                ByteBufCodecs.VAR_INT, Link::compartment,
                Link::new);
    }

    public static final Codec<LargeToolboxLinks> CODEC = Link.CODEC.listOf().xmap(LargeToolboxLinks::new, LargeToolboxLinks::links);
    public static final StreamCodec<RegistryFriendlyByteBuf, LargeToolboxLinks> STREAM_CODEC =
            Link.STREAM_CODEC.apply(ByteBufCodecs.list()).map(LargeToolboxLinks::new, LargeToolboxLinks::links);

    public Optional<Link> forHotbar(int hotbar) {
        for (Link link : links)
            if (link.hotbar() == hotbar)
                return Optional.of(link);
        return Optional.empty();
    }

    public LargeToolboxLinks without(int hotbar) {
        var list = new ArrayList<>(links);
        list.removeIf(l -> l.hotbar() == hotbar);
        return new LargeToolboxLinks(list);
    }

    public LargeToolboxLinks with(Link link) {
        var list = new ArrayList<>(links);
        list.removeIf(l -> l.hotbar() == link.hotbar());
        list.add(link);
        return new LargeToolboxLinks(list);
    }

    public boolean isEmpty() {
        return links.isEmpty();
    }
}
