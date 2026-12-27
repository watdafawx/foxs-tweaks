package dev.watdafawx.foxstweaks.wires.node;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.NodeRef;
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
 * Invisible, non-physical anchor entity pinned to a block that has an item, fluid or energy capability.
 * Its UUID is the {@link NodeRef#id()} in its owner's {@link dev.watdafawx.foxstweaks.wires.WireGraph}.
 */
public class WireNodeEntity extends Entity {
    private static final EntityDataAccessor<BlockPos> ATTACHED_POS =
            SynchedEntityData.defineId(WireNodeEntity.class, EntityDataSerializers.BLOCK_POS);
    private static final EntityDataAccessor<Optional<UUID>> OWNER_UUID =
            SynchedEntityData.defineId(WireNodeEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<Direction> FACE =
            SynchedEntityData.defineId(WireNodeEntity.class, EntityDataSerializers.DIRECTION);

    private boolean dropped;

    public WireNodeEntity(EntityType<? extends WireNodeEntity> type, Level level) {
        super(type, level);
        this.setNoGravity(true);
        this.noPhysics = true;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(ATTACHED_POS, BlockPos.ZERO);
        builder.define(OWNER_UUID, Optional.empty());
        builder.define(FACE, Direction.UP);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (tag.contains("AttachedPos"))
            setAttachedPos(BlockPos.of(tag.getLong("AttachedPos")));

        if (tag.hasUUID("Owner"))
            setOwnerUuid(tag.getUUID("Owner"));
        else
            setOwnerUuid(null);

        if (tag.contains("Face")) {
            var dir = Direction.byName(tag.getString("Face"));
            setFace(dir != null ? dir : Direction.UP);
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putLong("AttachedPos", attachedPos().asLong());
        var owner = ownerUuid();

        if (owner != null)
            tag.putUUID("Owner", owner);

        tag.putString("Face", face().getSerializedName());
    }

    public BlockPos attachedPos() {
        return this.entityData.get(ATTACHED_POS);
    }

    public void setAttachedPos(BlockPos pos) {
        this.entityData.set(ATTACHED_POS, pos.immutable());
    }

    @Nullable
    public UUID ownerUuid() {
        return this.entityData.get(OWNER_UUID).orElse(null);
    }

    public void setOwnerUuid(@Nullable UUID owner) {
        this.entityData.set(OWNER_UUID, Optional.ofNullable(owner));
    }

    public Direction face() {
        return this.entityData.get(FACE);
    }

    public void setFace(Direction face) {
        this.entityData.set(FACE, face);
    }

    public boolean canRemove(Player player) {
        var owner = ownerUuid();
        return owner == null || owner.equals(player.getUUID()) || player.hasPermissions(2);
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

        if (this.tickCount % 20 != 0)
            return;

        if (!serverLevel.isLoaded(attached))
            return;

        // Only a gone block: a machine may drop its storage for a while (an unformed multiblock) and keeps its node.
        if (serverLevel.isEmptyBlock(attached)) {
            removeAndDrop(null);
            return;
        }

        refreshBlockRef(serverLevel, attached);
    }

    /** Updates {@link NodeRef#block()} (and storageNetwork flag) if the attached block was swapped for another valid one. */
    private void refreshBlockRef(ServerLevel level, BlockPos pos) {
        var store = WireStore.get(level.getServer());
        var owner = ownerUuid();

        if (owner == null)
            owner = store.ownerOf(this.getUUID());

        if (owner == null)
            return;

        var graph = store.graph(owner);
        var ref = graph.nodes().get(this.getUUID());

        if (ref == null)
            return;

        ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());

        // Only for another block: on the same interface the switch in the chart is the player's.
        if (!blockId.equals(ref.block())) {
            graph.putNode(new NodeRef(ref.id(), ref.dimension(), ref.pos(), ref.face(), blockId, WireNodePlacement.isAe2Interface(blockId)));
            store.setDirty();
        }
    }

    /**
     * Removes this node from the world and its owner's graph, dropping or giving the node item once.
     *
     * @param receiver if non-null, tries to place the item into their inventory (skipped in creative);
     *                 if null, pops the item into the world at the attached block position.
     */
    public void removeAndDrop(@Nullable ServerPlayer receiver) {
        if (!dropped && this.level() instanceof ServerLevel serverLevel) {
            dropped = true;
            var drop = new ItemStack(WireNodes.WIRE_NODE_ITEM.get());

            if (receiver != null) {
                if (!receiver.hasInfiniteMaterials() && !receiver.getInventory().add(drop))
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
        var owner = ownerUuid();

        if (owner == null)
            owner = store.ownerOf(this.getUUID());

        if (owner == null)
            return;

        var graph = store.graph(owner);

        if (graph.nodes().containsKey(this.getUUID())) {
            graph.removeNode(this.getUUID());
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
