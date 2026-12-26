package dev.watdafawx.foxstweaks.lnet;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;

/**
 * One Logistics Networks network as Fox's screens see it. Plain data: nothing here names a class of that mod, so the
 * client draws it without touching the mod and the codec loads whether or not it is installed.
 */
public record LnetView(UUID network, String name, List<String> channelNames, List<Node> nodes, int unloaded, List<Net> networks) {
    public static final int CHANNELS = 9;

    public record Net(UUID id, String name) {
    }

    /**
     * {@code send}: takes from the block into the network. {@code types} is the mod's resource bit mask.
     * {@code items} is what the channel moves: its filters, else what a sender has to give.
     */
    public record Chan(boolean enabled, boolean send, int types, List<ItemStack> items) {
    }

    /** {@code nick} is our name for a node, {@code label} the mod's; either may be empty. */
    public record Node(UUID id, String nick, String label, String block, BlockPos pos, String dimension, boolean highlighted,
            List<Chan> channels) {
        /**
         * Whether what one of the two sends on this channel reaches the other. The mod's channel numbers are shared by
         * the whole network, so a sender on channel 3 feeds the receivers on channel 3 that take the same resource.
         */
        public boolean linked(Node other, int channel) {
            Chan mine = channels.get(channel), theirs = other.channels.get(channel);
            return !id.equals(other.id) && mine.enabled() && theirs.enabled() && mine.send() != theirs.send()
                    && (mine.types() & theirs.types()) != 0;
        }
    }

    /** The nodes at the other end of one node's channel. */
    public List<Node> counterparts(Node node, int channel) {
        return nodes.stream().filter(o -> node.linked(o, channel)).toList();
    }

    public Node node(UUID id) {
        return nodes.stream().filter(n -> n.id().equals(id)).findFirst().orElse(null);
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, LnetView> CODEC = StreamCodec.of(LnetView::write, LnetView::read);

    private static void write(RegistryFriendlyByteBuf buf, LnetView view) {
        buf.writeUUID(view.network);
        buf.writeUtf(view.name);
        view.channelNames.forEach(buf::writeUtf);
        buf.writeVarInt(view.nodes.size());

        for (Node node : view.nodes) {
            buf.writeUUID(node.id);
            buf.writeUtf(node.nick);
            buf.writeUtf(node.label);
            buf.writeUtf(node.block);
            buf.writeBlockPos(node.pos);
            buf.writeUtf(node.dimension);
            buf.writeBoolean(node.highlighted);

            for (Chan chan : node.channels) {
                buf.writeBoolean(chan.enabled);
                buf.writeBoolean(chan.send);
                buf.writeVarInt(chan.types);
                ItemStack.OPTIONAL_LIST_STREAM_CODEC.encode(buf, chan.items);
            }
        }

        buf.writeVarInt(view.unloaded);
        buf.writeVarInt(view.networks.size());

        for (Net net : view.networks) {
            buf.writeUUID(net.id);
            buf.writeUtf(net.name);
        }
    }

    private static LnetView read(RegistryFriendlyByteBuf buf) {
        UUID network = buf.readUUID();
        String name = buf.readUtf();
        List<String> channelNames = new ArrayList<>();

        for (int i = 0; i < CHANNELS; i++)
            channelNames.add(buf.readUtf());

        List<Node> nodes = new ArrayList<>();

        for (int i = buf.readVarInt(); i > 0; i--) {
            UUID id = buf.readUUID();
            String nick = buf.readUtf(), label = buf.readUtf(), block = buf.readUtf();
            BlockPos pos = buf.readBlockPos();
            String dimension = buf.readUtf();
            boolean highlighted = buf.readBoolean();
            List<Chan> channels = new ArrayList<>();

            for (int c = 0; c < CHANNELS; c++)
                channels.add(new Chan(buf.readBoolean(), buf.readBoolean(), buf.readVarInt(),
                        ItemStack.OPTIONAL_LIST_STREAM_CODEC.decode(buf)));

            nodes.add(new Node(id, nick, label, block, pos, dimension, highlighted, channels));
        }

        int unloaded = buf.readVarInt();
        List<Net> networks = new ArrayList<>();

        for (int i = buf.readVarInt(); i > 0; i--)
            networks.add(new Net(buf.readUUID(), buf.readUtf()));

        return new LnetView(network, name, channelNames, nodes, unloaded, networks);
    }
}
