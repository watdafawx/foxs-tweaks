package dev.watdafawx.foxstweaks.hologram;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Attachment of a hologram to a moving Create contraption entity.
 *
 * <p>Pure vanilla/JOML data type (no Create imports) so {@link HologramSpec} loads safely when
 * Create is absent. The live transform lookup is installed by {@code CreateHologramCompat} only
 * when Create is present.
 *
 * <p>For normal contraptions (bearings, pistons, gantries, minecart contraptions), {@link #entityUuid}
 * identifies the live {@code AbstractContraptionEntity}. For trains, {@link #trainId} and
 * {@link #carriageIndex} identify the carriage so the hologram survives chunk reloads and portal
 * transitions where carriage entity UUIDs are recreated.
 */
public record HologramContraption(
        UUID entityUuid,
        @Nullable UUID trainId,
        int carriageIndex,
        BlockPos localPos
) {
    @FunctionalInterface
    public interface AnchorLookup {
        /**
         * Returns the world-space transform matrix for {@code localPos + (0.5, 0, 0.5)} in the
         * contraption's live frame, or {@code null} if the contraption is not currently loaded.
         */
        @Nullable
        Matrix4f lookup(Level level, HologramContraption ref, float partialTick);
    }

    /** Installed by {@code CreateHologramCompat} when Create is loaded. */
    @Nullable
    public static volatile AnchorLookup anchorLookup;

    /** Server-side manual attach/detach operations installed by {@code CreateHologramCompat}. */
    public interface ContraptionOps {
        @Nullable
        HologramSpec attachNearest(ServerLevel level, HologramSpec spec, Vec3 searchOrigin, double maxRadius);

        HologramSpec detach(ServerLevel level, HologramSpec spec);
    }

    /** Installed by {@code CreateHologramCompat} when Create is loaded. */
    @Nullable
    public static volatile ContraptionOps ops;

    public static boolean isCreateAvailable() {
        return anchorLookup != null;
    }

    public HologramContraption {
        if (localPos == null)
            localPos = BlockPos.ZERO;
        if (trainId == null)
            carriageIndex = -1;
    }

    public static HologramContraption ofEntity(UUID entityUuid, BlockPos localPos) {
        return new HologramContraption(entityUuid, null, -1, localPos);
    }

    public static HologramContraption ofTrain(UUID entityUuid, UUID trainId, int carriageIndex, BlockPos localPos) {
        return new HologramContraption(entityUuid, trainId, carriageIndex, localPos);
    }

    public boolean isTrain() {
        return this.trainId != null && this.carriageIndex >= 0;
    }

    public HologramContraption withEntityUuid(UUID newEntityUuid) {
        return new HologramContraption(newEntityUuid, this.trainId, this.carriageIndex, this.localPos);
    }

    public HologramContraption withTrain(UUID trainId, int carriageIndex) {
        return new HologramContraption(this.entityUuid, trainId, carriageIndex, this.localPos);
    }

    @Nullable
    public Matrix4f anchorMatrix(@Nullable Level level, float partialTick) {
        if (level == null)
            return null;
        AnchorLookup lookup = anchorLookup;
        if (lookup == null)
            return null;
        return lookup.lookup(level, this, partialTick);
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("entity", this.entityUuid);
        if (this.trainId != null && this.carriageIndex >= 0) {
            tag.putUUID("train", this.trainId);
            tag.putInt("carriage", this.carriageIndex);
        }
        tag.putLong("localPos", this.localPos.asLong());
        return tag;
    }

    @Nullable
    public static HologramContraption fromTag(CompoundTag tag) {
        if (!tag.hasUUID("entity"))
            return null;
        UUID entityUuid = tag.getUUID("entity");
        UUID trainId = tag.hasUUID("train") ? tag.getUUID("train") : null;
        int carriageIndex = trainId != null ? tag.getInt("carriage") : -1;
        BlockPos localPos = BlockPos.of(tag.getLong("localPos"));
        return new HologramContraption(entityUuid, trainId, carriageIndex, localPos);
    }
}
