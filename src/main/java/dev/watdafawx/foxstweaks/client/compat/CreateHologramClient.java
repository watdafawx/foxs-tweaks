package dev.watdafawx.foxstweaks.client.compat;

import com.mojang.blaze3d.vertex.PoseStack;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * Client-only Create contraption transform helper. Isolated from {@code CreateHologramCompat} so
 * {@link PoseStack} is never loaded on a dedicated server.
 */
public final class CreateHologramClient {
    private CreateHologramClient() {
    }

    /**
     * Builds the exact world-space anchor matrix for {@code localPos + (0.5, 0, 0.5)} using Create's
     * own {@link AbstractContraptionEntity#applyLocalTransforms(PoseStack, float)}, matching
     * {@code ContraptionEntityRenderer} identically on bearings, pistons, gantries, minecarts, and trains.
     */
    public static Matrix4f anchorMatrix(AbstractContraptionEntity entity, BlockPos localPos, float partialTick) {
        PoseStack ps = new PoseStack();
        Vec3 entityPos = partialTick >= 1.0F ? entity.position() : entity.getPosition(partialTick);
        ps.translate(entityPos.x, entityPos.y, entityPos.z);
        entity.applyLocalTransforms(ps, partialTick);
        ps.translate(localPos.getX() + 0.5, localPos.getY(), localPos.getZ() + 0.5);
        return new Matrix4f(ps.last().pose());
    }
}
