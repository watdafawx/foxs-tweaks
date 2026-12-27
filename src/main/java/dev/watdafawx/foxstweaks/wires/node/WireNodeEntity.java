package dev.watdafawx.foxstweaks.wires.node;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.WireAccess;
import dev.watdafawx.foxstweaks.wires.me.MeLink;
import dev.watdafawx.foxstweaks.wires.WireStore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Invisible, non-physical anchor entity pinned to a block that holds something a wire can carry.
 * Its UUID is the {@link NodeRef#id()} in the graph of its {@link dev.watdafawx.foxstweaks.wires.WireNet}.
 */
public class WireNodeEntity extends Entity {
    private static final EntityDataAccessor<BlockPos> ATTACHED_POS =
            SynchedEntityData.defineId(WireNodeEntity.class, EntityDataSerializers.BLOCK_POS);
    private static final EntityDataAccessor<Optional<UUID>> NETWORK =
            SynchedEntityData.defineId(WireNodeEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<Direction> FACE =
            SynchedEntityData.defineId(WireNodeEntity.class, EntityDataSerializers.DIRECTION);
    private static final EntityDataAccessor<Boolean> FRAME_HIDDEN =
            SynchedEntityData.defineId(WireNodeEntity.class, EntityDataSerializers.BOOLEAN);

    private boolean dropped;
    /** Who takes it off and gets what was in it. */
    @Nullable
    private ServerPlayer receiver;

    public WireNodeEntity(EntityType<? extends WireNodeEntity> type, Level level) {
        super(type, level);
        this.setNoGravity(true);
        this.noPhysics = true;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(ATTACHED_POS, BlockPos.ZERO);
        builder.define(NETWORK, Optional.empty());
        builder.define(FACE, Direction.UP);
        builder.define(FRAME_HIDDEN, false);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.contains("AttachedPos"))
            setAttachedPos(BlockPos.of(tag.getLong("AttachedPos")));

        if (tag.hasUUID("Network"))
            setNetwork(tag.getUUID("Network"));

        if (tag.contains("Face")) {
            var dir = Direction.byName(tag.getString("Face"));
            setFace(dir != null ? dir : Direction.UP);
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putLong("AttachedPos", attachedPos().asLong());
        var network = network();

        if (network != null)
            tag.putUUID("Network", network);

        tag.putString("Face", face().getSerializedName());
    }

    public BlockPos attachedPos() {
        return this.entityData.get(ATTACHED_POS);
    }

    public void setAttachedPos(BlockPos pos) {
        this.entityData.set(ATTACHED_POS, pos.immutable());
    }

    /** The {@link dev.watdafawx.foxstweaks.wires.WireNet} it belongs to. */
    @Nullable
    public UUID network() {
        return this.entityData.get(NETWORK).orElse(null);
    }

    public void setNetwork(@Nullable UUID network) {
        this.entityData.set(NETWORK, Optional.ofNullable(network));
    }

    public Direction face() {
        return this.entityData.get(FACE);
    }

    public void setFace(Direction face) {
        this.entityData.set(FACE, face);
    }

    /** Its frame shows only while a wire item is held. A copy of {@link NodeRef#hidden}, for the clients. */
    public boolean frameHidden() {
        return this.entityData.get(FRAME_HIDDEN);
    }

    /** Whoever may edit the network may take its nodes off. */
    public boolean canEdit(ServerPlayer player) {
        var net = WireStore.get(player.server).net(network());
        return net == null || WireAccess.canEdit(net, player);
    }

    /** Clients only get the nodes their player may edit, so nobody can find out where the others are. */
    @Override
    public boolean broadcastToPlayer(ServerPlayer player) {
        return canEdit(player);
    }

    @Override
    public void tick() {
        if (this.level().isClientSide() || !(this.level() instanceof ServerLevel serverLevel))
            return;

        if (this.tickCount > 1 && this.tickCount % 5 != 0)
            return;

        var attached = attachedPos();
        var anchor = Vec3.atBottomCenterOf(attached);

        if (this.distanceToSqr(anchor) > 0.001)
            this.setPos(anchor);

        var ref = ref(serverLevel);

        if (ref != null && ref.hidden() != frameHidden())
            this.entityData.set(FRAME_HIDDEN, ref.hidden());

        if (this.tickCount % 20 != 0)
            return;

        if (!serverLevel.isLoaded(attached))
            return;

        // Only a gone block: a machine may drop its storage for a while (an unformed multiblock) and keeps its node.
        if (serverLevel.isEmptyBlock(attached)) {
            removeAndDrop(null);
            return;
        }

        var store = WireStore.get(serverLevel.getServer());
        var net = store.net(network());

        // The network was deleted while this chunk was not loaded.
        if (net == null) {
            if (store.complete())
                removeAndDrop(null);

            return;
        }

        refreshBlockRef(serverLevel, attached);
    }

    @Nullable
    private NodeRef ref(ServerLevel level) {
        var net = WireStore.get(level.getServer()).net(network());
        return net == null ? null : net.graph.nodes().get(this.getUUID());
    }

    /** Updates {@link NodeRef#block()} (and storageNetwork flag) if the attached block was swapped for another valid one. */
    private void refreshBlockRef(ServerLevel level, BlockPos pos) {
        var store = WireStore.get(level.getServer());
        var ref = ref(level);

        // Saved with its chunk, but the server stopped before its network was: back into it.
        if (ref == null) {
            var blockId = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());
            store.net(network()).graph.addNode(new NodeRef(this.getUUID(), level.dimension().location(), pos, face(), blockId, false));
            store.setDirty();
            return;
        }

        ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());

        // Only for another block: on the same interface the switch in the chart is the player's.
        if (!blockId.equals(ref.block())) {
            store.net(network()).graph
                    .putNode(new NodeRef(ref.id(), ref.dimension(), ref.pos(), ref.face(), blockId, WireNodePlacement.isAe2Interface(blockId), ref.hidden()));
            store.setDirty();
        }
    }

    /**
     * Removes this node from the world and its network, dropping or giving the node item once.
     *
     * @param receiver if non-null, tries to place the item into their inventory (skipped in creative);
     *                 if null, pops the item into the world at the attached block position.
     */
    public void removeAndDrop(@Nullable ServerPlayer receiver) {
        this.receiver = receiver;

        if (!dropped && this.level() instanceof ServerLevel serverLevel) {
            dropped = true;
            var drop = new ItemStack(WireNodes.WIRE_NODE_ITEM.get());

            if (receiver != null) {
                if (!receiver.hasInfiniteMaterials())
                    MeLink.store(receiver, drop);
                else
                    drop.setCount(0);

                if (!drop.isEmpty())
                    Block.popResource(serverLevel, attachedPos(), drop);
            } else {
                Block.popResource(serverLevel, attachedPos(), drop);
            }
        }

        this.discard();
    }

    @Override
    public void remove(RemovalReason reason) {
        if (!this.level().isClientSide() && this.level() instanceof ServerLevel serverLevel
                && (reason == RemovalReason.DISCARDED || reason == RemovalReason.KILLED)) {
            removeFromGraph(serverLevel);
        }

        super.remove(reason);
    }

    private void removeFromGraph(ServerLevel level) {
        var store = WireStore.get(level.getServer());
        var net = store.net(network());

        if (net != null && net.graph.nodes().containsKey(this.getUUID())) {
            net.graph.removeNode(this.getUUID());
            // The upgrades of the wires that ended here.
            net.graph.takeRefunds().stream().flatMap(u -> u.refund().stream()).forEach(refund -> {
                // Not Block.popResource: with the game rule doTileDrops off that would destroy them.
                if (receiver == null)
                    Containers.dropItemStack(level, getX(), getY() + 0.5, getZ(), refund);
                else
                    MeLink.give(receiver, refund);
            });
            store.setDirty();
        }
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distanceSq) {
        return distanceSq < 48.0 * 48.0;
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return new AABB(getX() - 0.5, getY(), getZ() - 0.5, getX() + 0.5, getY() + 1.0, getZ() + 0.5);
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public void push(double x, double y, double z) {
    }

    @Override
    public void push(Entity entity) {
    }

    @Override
    public boolean canBeCollidedWith() {
        return false;
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isAttackable() {
        return false;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        // Only /kill (generic kill) may destroy the entity through damage; explosions, arrows and fire cannot.
        if (source.is(DamageTypes.GENERIC_KILL)) {
            this.kill();
            return true;
        }

        return false;
    }

    /** Hides the anchor entity from minimap radars; our renderer still draws the block frame. */
    @Override
    public boolean isInvisible() {
        return true;
    }

    @Override
    public boolean teleportTo(ServerLevel level, double x, double y, double z, Set<RelativeMovement> relativeMovements,
            float yRot, float xRot) {
        return false;
    }

    @Override
    public void teleportTo(double x, double y, double z) {
    }

    @Nullable
    @Override
    public Entity changeDimension(DimensionTransition transition) {
        return null;
    }
}
