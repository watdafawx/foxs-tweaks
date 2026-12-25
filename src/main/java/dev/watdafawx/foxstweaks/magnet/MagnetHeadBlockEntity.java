package dev.watdafawx.foxstweaks.magnet;

import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

/**
 * A block with a magnet on top that turns to watch something, drawn by the client's renderer. The turning is a servo:
 * it speeds up, slows down and overshoots a touch. Only the client keeps these angles.
 */
public class MagnetHeadBlockEntity extends BlockEntity {
    private static final double WATCH = 16;

    public float yaw, lastYaw;
    private float speed;

    public MagnetHeadBlockEntity(BlockPos pos, BlockState state) {
        this(MagnetBlocks.HEAD.get(), pos, state);
    }

    protected MagnetHeadBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    /** Which way the magnet's own "up" points. */
    public Direction up() {
        return Direction.UP;
    }

    /** The turn that stands the model on this block's mounting. */
    public Quaternionf mount() {
        Vector3f up = up().step();
        return new Quaternionf().rotationTo(new Vector3f(0, 1, 0), up);
    }

    /** What to face, or null to hold still. */
    protected @Nullable Vec3 watched(Level level) {
        Vec3 centre = worldPosition.getCenter();
        Player player = level.getNearestPlayer(centre.x, centre.y, centre.z, WATCH, false);

        return player == null ? null : player.getEyePosition();
    }

    /** The yaw, in the magnet's own frame, that turns its front (north) towards a point in the world. */
    public float yawTowards(Vec3 point) {
        Vector3f to = point.subtract(worldPosition.getCenter()).toVector3f();
        mount().conjugate().transform(to);

        return (float) Math.toDegrees(Math.atan2(-to.x, -to.z));
    }

    public static void clientTick(Level level, BlockPos pos, BlockState state, MagnetHeadBlockEntity head) {
        head.lastYaw = head.yaw;
        float wanted = head.yaw;

        if (state.getValue(BlockStateProperties.LIT)) {
            Vec3 point = head.watched(level);
            if (point != null)
                wanted = head.yawTowards(point);
        }

        float off = Mth.wrapDegrees(wanted - head.yaw);
        head.speed = Mth.clamp((head.speed + off * 0.09F) * 0.72F, -14, 14);

        if (Math.abs(off) < 0.3F && Math.abs(head.speed) < 0.3F)
            head.speed = 0;

        head.yaw += head.speed;
    }
}
