package dev.watdafawx.foxstweaks.wires;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.ByIdMap;

/**
 * What the Wire Tool sends beyond the game's own clicks, and the round menu's contents. A pull is only known to the client, as the game
 * tells the server nothing about where a held button goes; {@link WireHand} asks about every block in it as if each were clicked.
 */
public final class WireWheel {
    /** Blocks in one pull. */
    public static final int MOST = 64;
    /** How far from a block within reach others of its sort may be and still be part of a pull. */
    public static final int GROUP_REACH = 16;
    private static final int TEXT = 256;

    public record Spot(BlockPos pos, Direction face) {
        static final StreamCodec<ByteBuf, Spot> CODEC = StreamCodec.composite(BlockPos.STREAM_CODEC, Spot::pos, Direction.STREAM_CODEC, Spot::face, Spot::new);
    }

    /** What the menu is about: a block, a wire, or the floor and the air, which stand for the network. */
    public sealed interface Target {
        record Block(Spot at) implements Target {
        }

        record Link(UUID network, int wire) implements Target {
        }

        record Floor() implements Target {
        }

        StreamCodec<ByteBuf, Target> CODEC = new StreamCodec<>() {
            @Override
            public Target decode(ByteBuf buffer) {
                return switch (buffer.readByte()) {
                    case 0 -> new Floor();
                    case 1 -> new Block(Spot.CODEC.decode(buffer));
                    case 2 -> new Link(UUIDUtil.STREAM_CODEC.decode(buffer), ByteBufCodecs.VAR_INT.decode(buffer));
                    default -> throw new DecoderException("unknown target");
                };
            }

            @Override
            public void encode(ByteBuf buffer, Target target) {
                switch (target) {
                    case Floor floor -> buffer.writeByte(0);
                    case Block block -> {
                        buffer.writeByte(1);
                        Spot.CODEC.encode(buffer, block.at);
                    }
                    case Link link -> {
                        buffer.writeByte(2);
                        UUIDUtil.STREAM_CODEC.encode(buffer, link.network);
                        ByteBufCodecs.VAR_INT.encode(buffer, link.wire);
                    }
                }
            }
        };
    }

    public enum Action {
        /** Show the menu. For a block and the floor the game's own click does that. */
        OPEN,
        /** From now on each clicked block feeds this one. */
        COLLECT,
        /** From now on this one feeds each clicked block. */
        SEND,
        /** text: an entry, which is put into the list or taken out of it; empty: everything passes again. */
        FILTER,
        /** text: a level, {@code BASIC} takes it off. */
        FASTER,
        /** text: a kind. */
        CARRIES,
        REMOVE,
        UNDO,
        /** text: the id of the network to work with. */
        NETWORK,
        CHART,
        /** Turns the link round. */
        REVERSE,
        /** Turns every link between the same two boxes round. */
        REVERSE_ALL
    }

    /** From the client: a pull. Every one of {@code from} feeds {@code to}, or gets from it when flipped. No kind: what both ends support. */
    public record Pull(List<Spot> from, Spot to, boolean flipped, Optional<Kind> kind) implements CustomPacketPayload {
        public static final Type<Pull> TYPE = named("wires_pull");
        public static final StreamCodec<ByteBuf, Pull> CODEC = StreamCodec.composite(Spot.CODEC.apply(ByteBufCodecs.list(MOST)), Pull::from, Spot.CODEC, Pull::to,
                ByteBufCodecs.BOOL, Pull::flipped, WireView.KIND, Pull::kind, Pull::new);

        @Override
        public Type<Pull> type() {
            return TYPE;
        }
    }

    /** From the client: something was chosen in the menu, or done to a line. */
    public record Act(Target target, Action action, String text) implements CustomPacketPayload {
        public static final Type<Act> TYPE = named("wires_act");
        public static final StreamCodec<ByteBuf, Act> CODEC = StreamCodec.composite(Target.CODEC, Act::target,
                ByteBufCodecs.idMapper(ByIdMap.continuous(Action::ordinal, Action.values(), ByIdMap.OutOfBoundsStrategy.ZERO), Action::ordinal), Act::action,
                ByteBufCodecs.stringUtf8(TEXT), Act::text, Act::new);

        @Override
        public Type<Act> type() {
            return TYPE;
        }
    }

    /** How many of a level's upgrades the player can use, inventory and ME storage together; -1: as many as they like. */
    public record Stock(int count, boolean craftable) {
        static final StreamCodec<ByteBuf, Stock> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Stock::count, ByteBufCodecs.BOOL, Stock::craftable, Stock::new);
    }

    /**
     * What the menu shows about a block or a link.
     *
     * @param node   whether there is a Wire Node; for a link always
     * @param links  how many wires it is about (for a link: all between its two boxes), and how many of them take a filter
     * @param kind   what those carry, for the filter's entries: of the first one that takes a filter
     * @param kinds  what a link could carry
     * @param filter the entries that are in every one of those wires
     * @param tier   the wire's own level
     * @param boost  a soul wire: as how many Soul Surges it works
     */
    public record About(Component title, Component detail, boolean node, int links, int filters, Optional<Kind> kind, List<Kind> kinds, List<String> filter, boolean deny,
            Tier tier, int boost) {
        static final StreamCodec<RegistryFriendlyByteBuf, About> CODEC = StreamCodec.ofMember(About::write, About::read);

        private void write(RegistryFriendlyByteBuf buffer) {
            ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buffer, title);
            ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buffer, detail);
            buffer.writeBoolean(node);
            buffer.writeVarInt(links);
            buffer.writeVarInt(filters);
            WireView.KIND.encode(buffer, kind);
            buffer.writeCollection(kinds, (b, k) -> b.writeEnum(k));
            buffer.writeCollection(filter, (b, f) -> b.writeUtf(f));
            buffer.writeBoolean(deny);
            buffer.writeEnum(tier);
            buffer.writeVarInt(boost);
        }

        private static About read(RegistryFriendlyByteBuf buffer) {
            return new About(ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buffer), ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buffer), buffer.readBoolean(),
                    buffer.readVarInt(), buffer.readVarInt(), WireView.KIND.decode(buffer), buffer.readList(b -> b.readEnum(Kind.class)),
                    buffer.readList(b -> b.readUtf()), buffer.readBoolean(), buffer.readEnum(Tier.class), buffer.readVarInt());
        }
    }

    /**
     * To the client: show this menu, or refresh the one that is open.
     *
     * @param stock   for a link, by {@link Tier#UPGRADES}
     * @param network the level of the whole network
     * @param undo    what Undo would take back
     * @param me      about the link to an ME network; empty without AE2
     */
    public record Menu(Target target, Optional<About> about, List<Stock> stock, Tier network, Optional<Component> undo, Optional<Component> me) implements CustomPacketPayload {
        public static final Type<Menu> TYPE = named("wires_menu");
        public static final StreamCodec<RegistryFriendlyByteBuf, Menu> CODEC = StreamCodec.composite(Target.CODEC, Menu::target, ByteBufCodecs.optional(About.CODEC), Menu::about,
                Stock.CODEC.apply(ByteBufCodecs.list()), Menu::stock, ByteBufCodecs.idMapper(i -> Tier.values()[Math.floorMod(i, Tier.values().length)], Tier::ordinal),
                Menu::network, ByteBufCodecs.optional(ComponentSerialization.TRUSTED_STREAM_CODEC), Menu::undo,
                ByteBufCodecs.optional(ComponentSerialization.TRUSTED_STREAM_CODEC), Menu::me, Menu::new);

        @Override
        public Type<Menu> type() {
            return TYPE;
        }
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> named(String path) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, path));
    }

    private WireWheel() {
    }
}
