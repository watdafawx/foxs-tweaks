package dev.watdafawx.foxstweaks.wires;

import java.util.UUID;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.ResourceLocation;

/**
 * One node stuck on a block, as the graph knows it (so an unloaded node can still be drawn). The id is the node
 * entity's UUID.
 *
 * @param face           the block face the player clicked when placing it
 * @param block          registry id of the block, for the icon and name
 * @param storageNetwork on an AE2 interface: move to and from the whole storage network, not the interface's slots
 * @param hidden         its frame shows only while a wire item is held, whatever the player's own setting says
 */
public record NodeRef(UUID id, ResourceLocation dimension, BlockPos pos, Direction face, ResourceLocation block,
        boolean storageNetwork, boolean hidden) {
    public static final Codec<NodeRef> CODEC = RecordCodecBuilder.create(i -> i.group(
            UUIDUtil.STRING_CODEC.fieldOf("id").forGetter(NodeRef::id),
            ResourceLocation.CODEC.fieldOf("dimension").forGetter(NodeRef::dimension),
            BlockPos.CODEC.fieldOf("pos").forGetter(NodeRef::pos),
            Direction.CODEC.fieldOf("face").forGetter(NodeRef::face),
            ResourceLocation.CODEC.fieldOf("block").forGetter(NodeRef::block),
            Codec.BOOL.optionalFieldOf("storageNetwork", false).forGetter(NodeRef::storageNetwork),
            Codec.BOOL.optionalFieldOf("hidden", false).forGetter(NodeRef::hidden))
            .apply(i, NodeRef::new));

    public NodeRef(UUID id, ResourceLocation dimension, BlockPos pos, Direction face, ResourceLocation block, boolean storageNetwork) {
        this(id, dimension, pos, face, block, storageNetwork, false);
    }

    public NodeRef withStorageNetwork(boolean on) {
        return new NodeRef(id, dimension, pos, face, block, on, hidden);
    }

    public NodeRef withHidden(boolean on) {
        return new NodeRef(id, dimension, pos, face, block, storageNetwork, on);
    }
}
