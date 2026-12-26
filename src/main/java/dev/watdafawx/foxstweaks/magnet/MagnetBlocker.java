package dev.watdafawx.foxstweaks.magnet;

import java.util.UUID;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.Vec3i;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * One placed MagnetBlocker: where it is and the field it was set to. The field's {@code size} is in blocks on each axis and
 * {@code offset} moves it away from the block, so any block-aligned area can be covered; the round shapes fill that box.
 */
public record MagnetBlocker(GlobalPos at, UUID owner, String ownerName, Vec3i size, Vec3i offset, Shape shape, boolean enabled,
        Redstone redstone, boolean ownerPasses, boolean powered, boolean magnets, boolean collects) {
    public static final UUID NOBODY = new UUID(0, 0);
    public static final Vec3i DEFAULT_SIZE = new Vec3i(17, 9, 17);

    public enum Shape {
        BOX, CYLINDER, SPHERE
    }

    /** The usual mod redstone modes: take no notice, work only without (LOW) or with (HIGH) a signal, or act once per pulse. */
    public enum Redstone {
        IGNORED, LOW, HIGH, PULSE
    }

    public static final Codec<MagnetBlocker> CODEC = RecordCodecBuilder.create(i -> i.group(
            GlobalPos.CODEC.fieldOf("at").forGetter(MagnetBlocker::at),
            UUIDUtil.CODEC.fieldOf("owner").forGetter(MagnetBlocker::owner),
            Codec.STRING.fieldOf("ownerName").forGetter(MagnetBlocker::ownerName),
            Vec3i.CODEC.fieldOf("size").forGetter(MagnetBlocker::size),
            Vec3i.CODEC.fieldOf("offset").forGetter(MagnetBlocker::offset),
            Codec.intRange(0, 2).xmap(n -> Shape.values()[n], Shape::ordinal).fieldOf("shape").forGetter(MagnetBlocker::shape),
            Codec.BOOL.fieldOf("enabled").forGetter(MagnetBlocker::enabled),
            Codec.intRange(0, 3).xmap(n -> Redstone.values()[n], Redstone::ordinal).fieldOf("redstone").forGetter(MagnetBlocker::redstone),
            Codec.BOOL.fieldOf("ownerPasses").forGetter(MagnetBlocker::ownerPasses),
            Codec.BOOL.fieldOf("powered").forGetter(MagnetBlocker::powered),
            Codec.BOOL.optionalFieldOf("magnets", true).forGetter(MagnetBlocker::magnets),
            Codec.BOOL.optionalFieldOf("collects", false).forGetter(MagnetBlocker::collects)
    ).apply(i, MagnetBlocker::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, MagnetBlocker> STREAM_CODEC = ByteBufCodecs.fromCodecWithRegistries(CODEC);

    public static MagnetBlocker placed(GlobalPos at, boolean powered) {
        return new MagnetBlocker(at, NOBODY, "", DEFAULT_SIZE, Vec3i.ZERO, Shape.BOX, true, Redstone.IGNORED, false, powered, true, false);
    }

    public MagnetBlocker owned(UUID id, String name) {
        return new MagnetBlocker(at, id, name, size, offset, shape, enabled, redstone, ownerPasses, powered, magnets, collects);
    }

    public MagnetBlocker powered(boolean now) {
        return new MagnetBlocker(at, owner, ownerName, size, offset, shape, enabled, redstone, ownerPasses, now, magnets, collects);
    }

    public MagnetBlocker area(Vec3i newSize, Vec3i newOffset) {
        return new MagnetBlocker(at, owner, ownerName, newSize, newOffset, shape, enabled, redstone, ownerPasses, powered, magnets,
                collects);
    }

    public MagnetBlocker shaped(Shape next) {
        return new MagnetBlocker(at, owner, ownerName, size, offset, next, enabled, redstone, ownerPasses, powered, magnets, collects);
    }

    public MagnetBlocker switches(boolean on, Redstone byRedstone, boolean ownerFree) {
        return new MagnetBlocker(at, owner, ownerName, size, offset, shape, on, byRedstone, ownerFree, powered, magnets, collects);
    }

    /** What the block does with its area: keeps magnets out of it, collects what drops in it (Magnetar only), or both. */
    public MagnetBlocker modes(boolean blocking, boolean collecting) {
        return new MagnetBlocker(at, owner, ownerName, size, offset, shape, enabled, redstone, ownerPasses, powered, blocking,
                collecting);
    }

    /** A player's edit: only the field settings are taken from {@code edit}, never position or owner. */
    public MagnetBlocker edited(MagnetBlocker edit, int maxRange) {
        int widest = maxRange * 2 + 1;
        Vec3i s = edit.size, o = edit.offset;

        return new MagnetBlocker(at, owner, ownerName,
                new Vec3i(Math.clamp(s.getX(), 1, widest), Math.clamp(s.getY(), 1, widest), Math.clamp(s.getZ(), 1, widest)),
                new Vec3i(Math.clamp(o.getX(), -maxRange, maxRange), Math.clamp(o.getY(), -maxRange, maxRange),
                        Math.clamp(o.getZ(), -maxRange, maxRange)),
                edit.shape, edit.enabled, edit.redstone, edit.ownerPasses, powered, edit.magnets, edit.collects);
    }

    /** Switched on, and the redstone mode is satisfied. */
    public boolean active() {
        return enabled && (redstone == Redstone.IGNORED || redstone == Redstone.PULSE || powered == (redstone == Redstone.HIGH));
    }

    /** The first block of the field on one axis, counted from the blocker. An even size reaches one further up. */
    public static int low(int size, int offset) {
        return offset - (size - 1) / 2;
    }

    /** The box the field fills, in world coordinates. */
    public AABB bounds() {
        BlockPos pos = at.pos();
        int x = pos.getX() + low(size.getX(), offset.getX()), y = pos.getY() + low(size.getY(), offset.getY()),
                z = pos.getZ() + low(size.getZ(), offset.getZ());

        return new AABB(x, y, z, x + size.getX(), y + size.getY(), z + size.getZ());
    }

    /** Whether a point in the world lies in the field. */
    public boolean inside(Vec3 point) {
        AABB box = bounds();

        if (point.x < box.minX || point.x > box.maxX || point.y < box.minY || point.y > box.maxY || point.z < box.minZ || point.z > box.maxZ)
            return false;

        Vec3 mid = box.getCenter();
        double x = (point.x - mid.x) * 2 / size.getX(), y = (point.y - mid.y) * 2 / size.getY(), z = (point.z - mid.z) * 2 / size.getZ();

        return switch (shape) {
            case BOX -> true;
            case CYLINDER -> x * x + z * z <= 1;
            case SPHERE -> x * x + y * y + z * z <= 1;
        };
    }

    boolean covers(Level level, Vec3 pos, UUID player) {
        return active() && level.dimension() == at.dimension() && !(ownerPasses && owner.equals(player)) && inside(pos);
    }
}
