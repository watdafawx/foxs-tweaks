package dev.watdafawx.foxstweaks.crafttime;

import java.util.List;

import appeng.api.stacks.AEKey;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.crafttime.Report.State;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** The times outside the job on the screen: of every CPU in the list, and of single items in a terminal or in ME Requester's screens. */
public final class Hints {
    /** The most items one question may have. ME Requester shows as many rows as the screen is high. */
    public static final int MOST = 64;

    private Hints() {
    }

    /** A job in one word: SUSPENDED, SLOW when it is stuck, or WORKING. {@code total} is -1 while no time is known. */
    public record Sum(long total, int unknown, State state) {
        static final StreamCodec<RegistryFriendlyByteBuf, Sum> CODEC = StreamCodec.of((buf, s) -> {
            buf.writeVarLong(s.total + 1);
            buf.writeVarInt(s.unknown);
            State.CODEC.encode(buf, s.state);
        }, buf -> new Sum(buf.readVarLong() - 1, buf.readVarInt(), State.CODEC.decode(buf)));
    }

    /** A busy CPU, by the number the list has for it. */
    public record Cpu(int serial, Sum sum) {
        static final StreamCodec<RegistryFriendlyByteBuf, Cpu> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Cpu::serial, Sum.CODEC, Cpu::sum, Cpu::new);
    }

    public record Cpus(int menu, List<Cpu> cpus) implements CustomPacketPayload {
        public static final Type<Cpus> TYPE = Hints.type("crafting_cpus");
        public static final StreamCodec<RegistryFriendlyByteBuf, Cpus> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_INT, Cpus::menu, Cpu.CODEC.apply(ByteBufCodecs.list()), Cpus::cpus, Cpus::new);

        @Override
        public Type<Cpus> type() {
            return TYPE;
        }
    }

    /** What the client wants to know about: the item under the mouse, or those in the rows of ME Requester. */
    public record Ask(int menu, List<AEKey> keys) implements CustomPacketPayload {
        public static final Type<Ask> TYPE = Hints.type("crafting_times_ask");
        public static final StreamCodec<RegistryFriendlyByteBuf, Ask> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_INT, Ask::menu, AEKey.STREAM_CODEC.apply(ByteBufCodecs.list(MOST)), Ask::keys, Ask::new);

        @Override
        public Type<Ask> type() {
            return TYPE;
        }
    }

    /** A job under way that makes the item. */
    public record Making(long amount, Sum sum) {
        static final StreamCodec<RegistryFriendlyByteBuf, Making> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_LONG, Making::amount, Sum.CODEC, Making::sum, Making::new);
    }

    /** What is known of one item. {@code each} is below 0 when nothing is; {@code first} is how long the first one takes. */
    public record Item(AEKey what, double first, double each, long lastAmount, long lastTicks, List<Making> making) {
        static final StreamCodec<RegistryFriendlyByteBuf, Item> CODEC = StreamCodec.composite(AEKey.STREAM_CODEC, Item::what, ByteBufCodecs.DOUBLE, Item::first,
                ByteBufCodecs.DOUBLE, Item::each, ByteBufCodecs.VAR_LONG, Item::lastAmount, ByteBufCodecs.VAR_LONG, Item::lastTicks,
                Making.CODEC.apply(ByteBufCodecs.list()), Item::making, Item::new);

        /** Its own work, without that for its ingredients. -1 if not known. */
        public long ticks(long amount) {
            return each < 0 ? -1 : Math.max(1, Math.round(Math.max(first, amount * each)));
        }
    }

    public record Known(int menu, List<Item> items) implements CustomPacketPayload {
        public static final Type<Known> TYPE = Hints.type("crafting_times_known");
        public static final StreamCodec<RegistryFriendlyByteBuf, Known> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_INT, Known::menu, Item.CODEC.apply(ByteBufCodecs.list()), Known::items, Known::new);

        @Override
        public Type<Known> type() {
            return TYPE;
        }
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String name) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, name));
    }
}
