package dev.watdafawx.foxstweaks.wires.node;


import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.WireNet;
import dev.watdafawx.foxstweaks.wires.WireStore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.capabilities.Capabilities;

/** Placement validation, capability checks and node lookup helpers. */
public final class WireNodePlacement {
    private static final ResourceLocation AE2_INTERFACE = ResourceLocation.fromNamespaceAndPath("ae2", "interface");
    private static final Direction[] SIDES = {
            null, Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST
    };

    public enum Result {
        OK,
        AIR,
        NO_CAPABILITY,
        ALREADY_EXISTS,
        LIMIT_REACHED,
        FAILED
    }

    public static boolean isAe2Interface(ResourceLocation blockId) {
        return AE2_INTERFACE.equals(blockId);
    }

    public static boolean hasCapability(ServerLevel level, BlockPos pos) {
        if (level.isEmptyBlock(pos))
            return false;

        var blockId = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());

        if (isAe2Interface(blockId))
            return true;

        for (var side : SIDES) {
            if (level.getCapability(Capabilities.ItemHandler.BLOCK, pos, side) != null)
                return true;

            if (level.getCapability(Capabilities.FluidHandler.BLOCK, pos, side) != null)
                return true;

            if (level.getCapability(Capabilities.EnergyStorage.BLOCK, pos, side) != null)
                return true;
        }

        return false;
    }

    @Nullable
    public static WireNodeEntity findAt(Level level, BlockPos pos) {
        for (var node : level.getEntitiesOfClass(WireNodeEntity.class, new AABB(pos).inflate(0.1))) {
            if (node.isAlive() && node.attachedPos().equals(pos))
                return node;
        }

        return null;
    }

    /**
     * Whether a player may put a node there: spawn protection, adventure mode and locked containers. Claims cancel the click itself,
     * see {@link WireNodeEvents}.
     */
    public static boolean mayUse(ServerLevel level, Player player, BlockPos pos, Direction face, ItemStack stack) {
        return level.mayInteract(player, pos) && player.mayUseItemAt(pos, face, stack)
                && (!(level.getBlockEntity(pos) instanceof BaseContainerBlockEntity container) || container.canOpen(player));
    }

    public static Result validate(ServerLevel level, BlockPos pos) {
        if (level.isEmptyBlock(pos))
            return Result.AIR;

        if (findAt(level, pos) != null)
            return Result.ALREADY_EXISTS;

        if (!hasCapability(level, pos))
            return Result.NO_CAPABILITY;

        return Result.OK;
    }

    /**
     * Validates and places a wire node on {@code pos}, recording its {@link NodeRef} in that network. Whether a player may use the
     * block is asked in {@link #mayUse}.
     * Returns {@link Result#OK} on success.
     */
    public static Result place(ServerLevel level, BlockPos pos, Direction face, WireNet net) {
        var check = validate(level, pos);

        if (check != Result.OK)
            return check;

        var entity = WireNodes.WIRE_NODE_ENTITY.get().create(level);

        if (entity == null)
            return Result.FAILED;

        entity.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        entity.setAttachedPos(pos);
        entity.setNetwork(net.id);
        entity.setFace(face);

        var blockId = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());
        var ref = new NodeRef(
                entity.getUUID(),
                level.dimension().location(),
                pos.immutable(),
                face,
                blockId,
                isAe2Interface(blockId));

        var store = WireStore.get(level.getServer());
        var graph = net.graph;

        if (!graph.addNode(ref))
            return Result.LIMIT_REACHED;

        if (!level.addFreshEntity(entity)) {
            graph.removeNode(ref.id());
            return Result.FAILED;
        }

        store.setDirty();
        return Result.OK;
    }

    private WireNodePlacement() {
    }
}
