package dev.watdafawx.foxstweaks.crafttime;

import java.util.List;
import java.util.Optional;

import appeng.api.stacks.AEKey;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * What the panel beside a crafting plan or a crafting CPU shows. Ticks are -1 where nothing is known yet.
 *
 * @param unknown how many of the lines have no time
 * @param lastAmount with {@code lastTicks}: the last finished job for this product
 */
public record Report(int menu, boolean plan, boolean suspended, long total, int unknown, long lastAmount, long lastTicks, List<Line> lines)
        implements CustomPacketPayload {
    public enum State {
        /** Only planned. */
        PLANNED,
        /** Machines have the ingredients. */
        WORKING,
        /** The same, but nothing came out for much longer than usual. */
        SLOW,
        /** Could start any moment. */
        QUEUED,
        /** Needs {@code why} first, which is being made. */
        AFTER,
        /** Needs {@code why}, which nobody is making. */
        MISSING,
        /** Every provider for it is busy. */
        BUSY,
        NO_PATTERN,
        NO_POWER,
        SUSPENDED;

        public boolean stuck() {
            return this == SLOW || this == MISSING || this == NO_PATTERN || this == NO_POWER;
        }

        static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC =
                StreamCodec.of((buf, state) -> buf.writeEnum(state), buf -> buf.readEnum(State.class));
    }

    /** One item of the job: how many are left, how long they take, what holds them up. {@code idle}: ticks since the last one came out. */
    public record Line(AEKey what, long left, long ticks, State state, Optional<AEKey> why, int busy, int providers, long idle) {
        static final StreamCodec<RegistryFriendlyByteBuf, Line> CODEC = StreamCodec.of((buf, line) -> {
            AEKey.writeKey(buf, line.what);
            buf.writeVarLong(line.left);
            buf.writeVarLong(line.ticks + 1);
            State.CODEC.encode(buf, line.state);
            AEKey.writeOptionalKey(buf, line.why.orElse(null));
            buf.writeVarInt(line.busy);
            buf.writeVarInt(line.providers);
            buf.writeVarLong(line.idle);
        }, buf -> new Line(AEKey.readKey(buf), buf.readVarLong(), buf.readVarLong() - 1, State.CODEC.decode(buf), Optional.ofNullable(AEKey.readOptionalKey(buf)),
                buf.readVarInt(), buf.readVarInt(), buf.readVarLong()));
    }

    public static final Type<Report> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "crafting_times"));
    public static final StreamCodec<RegistryFriendlyByteBuf, Report> CODEC = StreamCodec.of((buf, r) -> {
        buf.writeVarInt(r.menu);
        buf.writeBoolean(r.plan);
        buf.writeBoolean(r.suspended);
        buf.writeVarLong(r.total + 1);
        buf.writeVarInt(r.unknown);
        buf.writeVarLong(r.lastAmount);
        buf.writeVarLong(r.lastTicks);
        Line.CODEC.apply(ByteBufCodecs.list()).encode(buf, r.lines);
    }, buf -> new Report(buf.readVarInt(), buf.readBoolean(), buf.readBoolean(), buf.readVarLong() - 1, buf.readVarInt(), buf.readVarLong(), buf.readVarLong(),
            Line.CODEC.apply(ByteBufCodecs.list()).decode(buf)));

    @Override
    public Type<Report> type() {
        return TYPE;
    }

    /** All of it in one word: SUSPENDED, SLOW when something is stuck and nothing moves, else WORKING. */
    public State state() {
        if (suspended)
            return State.SUSPENDED;

        return lines.stream().anyMatch(l -> l.state().stuck()) && lines.stream().noneMatch(l -> l.state() == State.WORKING) ? State.SLOW : State.WORKING;
    }

    /** A pattern provider to outline. */
    public record Spot(ResourceLocation level, BlockPos pos, AEKey what, State state) {
        static final StreamCodec<RegistryFriendlyByteBuf, Spot> CODEC = StreamCodec.composite(ResourceLocation.STREAM_CODEC, Spot::level,
                BlockPos.STREAM_CODEC, Spot::pos, AEKey.STREAM_CODEC, Spot::what, State.CODEC, Spot::state, Spot::new);
    }

    /** All of them; an empty list ends it. {@code fresh}: the answer to a click, not a refresh. */
    public record Spots(boolean fresh, List<Spot> spots) implements CustomPacketPayload {
        public static final Type<Spots> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "crafting_spots"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Spots> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, Spots::fresh, Spot.CODEC.apply(ByteBufCodecs.list()), Spots::spots, Spots::new);

        @Override
        public Type<Spots> type() {
            return TYPE;
        }
    }

    /** A click in the panel. */
    public record Click(int menu, What what, Optional<AEKey> key) implements CustomPacketPayload {
        public enum What {
            /** Outline the providers for {@code key}. */
            SHOW,
            /** Outline those of everything that is being made now. */
            SHOW_WORKING,
            /** Outline those of everything that is held up. */
            SHOW_STUCK,
            /** Stop outlining. */
            HIDE,
            /** Forget what was learned about {@code key}. */
            FORGET
        }

        public static final Type<Click> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "crafting_times_click"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Click> CODEC = StreamCodec.of((buf, c) -> {
            buf.writeVarInt(c.menu);
            buf.writeEnum(c.what);
            AEKey.writeOptionalKey(buf, c.key.orElse(null));
        }, buf -> new Click(buf.readVarInt(), buf.readEnum(What.class), Optional.ofNullable(AEKey.readOptionalKey(buf))));

        @Override
        public Type<Click> type() {
            return TYPE;
        }
    }
}
