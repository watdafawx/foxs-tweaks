package dev.watdafawx.foxstweaks.wires;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** What the window of a wire asks about the slots of its blocks, and the answer. Only the server can see them all. */
public final class SlotView {
    /** As many slots of a block as are shown; of a storage with more the first. */
    public static final int SHOWN = 256;

    /** @param node empty: one block of each sort in the box */
    public record Ask(UUID network, int wire, boolean source, Optional<UUID> node) implements CustomPacketPayload {
        public static final Type<Ask> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "wires_ask_slots"));
        public static final StreamCodec<io.netty.buffer.ByteBuf, Ask> CODEC = StreamCodec.composite(UUIDUtil.STREAM_CODEC, Ask::network, ByteBufCodecs.VAR_INT, Ask::wire,
                ByteBufCodecs.BOOL, Ask::source, ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC), Ask::node, Ask::new);

        @Override
        public Type<Ask> type() {
            return TYPE;
        }
    }

    /**
     * One slot.
     *
     * @param slot   see {@link SlotRules.Rule}, as {@code size} and {@code face}
     * @param sides  a bit for each side that shows it, by {@link Direction#get3DDataValue}
     * @param sure   those of them that surely do, and do not only look like it
     * @param usable false for a slot that nothing can be put into, or taken from
     */
    public record Tile(int slot, int size, Direction face, int sides, int sure, String role, boolean usable, ItemStack stack) {
        static final StreamCodec<RegistryFriendlyByteBuf, Tile> CODEC = StreamCodec.of((buf, t) -> {
            buf.writeVarInt(t.slot);
            buf.writeVarInt(t.size);
            buf.writeByte(t.face.get3DDataValue() | (t.usable ? 8 : 0));
            buf.writeByte(t.sides);
            buf.writeByte(t.sure);
            buf.writeUtf(t.role);
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, t.stack);
        }, buf -> {
            int slot = buf.readVarInt(), size = buf.readVarInt(), face = buf.readByte(), sides = buf.readByte(), sure = buf.readByte();
            return new Tile(slot, size, Direction.from3DDataValue(face & 7), sides, sure, buf.readUtf(), (face & 8) != 0, ItemStack.OPTIONAL_STREAM_CODEC.decode(buf));
        });

        /** A rule for it that lets everything through. */
        public SlotRules.Rule rule(Optional<UUID> node, String block) {
            return new SlotRules.Rule(node, slot, size, face, sure, block, role, true, false, List.of());
        }

        /** Called that, as the screen says it. What comes out of a machine is nothing to put into. */
        public Tile as(String called, boolean source) {
            return new Tile(slot, size, face, sides, sure, called, usable && (source || !called.equals("out")), stack);
        }

        public boolean shows(Direction side) {
            return (sides & 1 << side.get3DDataValue()) != 0;
        }
    }

    /**
     * One block.
     *
     * @param state why there are no slots to show
     * @param total how many it has, of which only the first {@link #SHOWN} are in here
     */
    public record Machine(UUID node, String block, State state, int total, List<Tile> tiles) {
        static final StreamCodec<RegistryFriendlyByteBuf, Machine> CODEC = StreamCodec.composite(UUIDUtil.STREAM_CODEC, Machine::node, ByteBufCodecs.STRING_UTF8, Machine::block,
                ByteBufCodecs.VAR_INT.map(i -> State.values()[Math.floorMod(i, State.values().length)], State::ordinal), Machine::state, ByteBufCodecs.VAR_INT, Machine::total,
                Tile.CODEC.apply(ByteBufCodecs.list()), Machine::tiles, Machine::new);
    }

    public enum State {
        OK, UNLOADED, NETWORK
    }

    /**
     * A rule whose slot is not there.
     *
     * @param rule its place in the list of that end, -1: a block for which none of the shared rules is
     */
    public record Broken(boolean source, int rule, UUID node) {
        static final StreamCodec<RegistryFriendlyByteBuf, Broken> CODEC = StreamCodec.composite(ByteBufCodecs.BOOL, Broken::source, ByteBufCodecs.VAR_INT, Broken::rule,
                UUIDUtil.STREAM_CODEC, Broken::node, Broken::new);
    }

    /** @param broken of both ends */
    public record Slots(Ask of, List<Machine> machines, List<Broken> broken) implements CustomPacketPayload {
        public static final Type<Slots> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "wires_slots"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Slots> CODEC = StreamCodec.composite(Ask.CODEC, Slots::of, Machine.CODEC.apply(ByteBufCodecs.list()), Slots::machines,
                Broken.CODEC.apply(ByteBufCodecs.list()), Slots::broken, Slots::new);

        @Override
        public Type<Slots> type() {
            return TYPE;
        }
    }

    /** Asks for the block's own screen, to choose a slot in it. Without a node one of the box that is loaded. */
    public record Pick(Ask of) implements CustomPacketPayload {
        public static final Type<Pick> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "wires_pick_slot"));
        public static final StreamCodec<io.netty.buffer.ByteBuf, Pick> CODEC = Ask.CODEC.map(Pick::new, Pick::of);

        @Override
        public Type<Pick> type() {
            return TYPE;
        }
    }

    /**
     * A slot of that screen.
     *
     * @param slot its number in the menu
     * @param tile which of the machine's slots it is, or why there is none
     * @param role what the screen says it is for, "" when it does not
     */
    public record Spot(int slot, int tile, String role) {
        /** Part of the block, but no side the wire can use shows it. */
        public static final int HIDDEN = -1;
        /** Not to be told for certain. */
        public static final int UNSURE = -2;
        static final StreamCodec<io.netty.buffer.ByteBuf, Spot> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Spot::slot, ByteBufCodecs.VAR_INT, Spot::tile, ByteBufCodecs.STRING_UTF8,
                Spot::role, Spot::new);
    }

    /** @param menu the screen's number, -1 when there is none */
    public record Picking(Ask of, int menu, List<Machine> machine, List<Spot> spots) implements CustomPacketPayload {
        public static final Type<Picking> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "wires_picking"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Picking> CODEC = StreamCodec.composite(Ask.CODEC, Picking::of, ByteBufCodecs.VAR_INT, Picking::menu,
                Machine.CODEC.apply(ByteBufCodecs.list()), Picking::machine, Spot.CODEC.apply(ByteBufCodecs.list()), Picking::spots, Picking::new);

        @Override
        public Type<Picking> type() {
            return TYPE;
        }
    }

    private SlotView() {
    }
}
