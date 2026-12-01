package dev.watdafawx.foxstweaks.compat;

import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import dev.watdafawx.foxstweaks.hologram.HologramContraption;
import dev.watdafawx.foxstweaks.hologram.HologramData;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.Holograms;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Optional Create integration for holograms on contraptions:
 * <ul>
 *   <li>Auto-captures world holograms sitting on or inside a contraption when it assembles.</li>
 *   <li>Tracks live {@link AbstractContraptionEntity} instances per level in O(1) maps (no entity scans per frame).</li>
 *   <li>Bakes position and rotation back into world space when the contraption disassembles.</li>
 *   <li>Supports trains via {@code (trainId, carriageIndex)} so holograms survive chunk reloads and portals.</li>
 * </ul>
 *
 * <p>Registered manually from {@code FoxsTweaks} only when Create is loaded; never annotate with
 * {@code @EventBusSubscriber}.
 */
public final class CreateHologramCompat {
    private record TrainCarriageKey(UUID trainId, int carriageIndex) {
    }

    private record PendingCapture(String hologramId, BlockPos localPos) {
    }

    private static final class ContraptionIndex {
        final Map<UUID, AbstractContraptionEntity> byUuid = new HashMap<>();
        final Map<TrainCarriageKey, CarriageContraptionEntity> byTrain = new HashMap<>();

        void add(AbstractContraptionEntity entity) {
            this.byUuid.put(entity.getUUID(), entity);
            if (entity instanceof CarriageContraptionEntity cce && cce.trainId != null && cce.carriageIndex >= 0) {
                this.byTrain.put(new TrainCarriageKey(cce.trainId, cce.carriageIndex), cce);
            }
        }

        void remove(AbstractContraptionEntity entity) {
            this.byUuid.remove(entity.getUUID(), entity);
            if (entity instanceof CarriageContraptionEntity cce && cce.trainId != null && cce.carriageIndex >= 0) {
                this.byTrain.remove(new TrainCarriageKey(cce.trainId, cce.carriageIndex), cce);
            }
        }

        @Nullable
        AbstractContraptionEntity find(HologramContraption ref) {
            if (ref.isTrain()) {
                TrainCarriageKey key = new TrainCarriageKey(ref.trainId(), ref.carriageIndex());
                CarriageContraptionEntity cached = this.byTrain.get(key);
                if (cached != null && !cached.isRemoved())
                    return cached;
                // Synced trainId can arrive after EntityJoinLevelEvent on the client; scan the small active map lazily.
                for (AbstractContraptionEntity e : this.byUuid.values()) {
                    if (e instanceof CarriageContraptionEntity cce && !cce.isRemoved()
                            && ref.trainId().equals(cce.trainId) && cce.carriageIndex == ref.carriageIndex()) {
                        this.byTrain.put(key, cce);
                        return cce;
                    }
                }
            }
            AbstractContraptionEntity entity = this.byUuid.get(ref.entityUuid());
            return (entity != null && !entity.isRemoved()) ? entity : null;
        }
    }

    private static final Map<Level, ContraptionIndex> INDEX = Collections.synchronizedMap(new WeakHashMap<>());
    /** Captures recorded in {@code removeBlocksFromWorld} waiting for {@code onEntityCreated}. */
    private static final Map<Contraption, List<PendingCapture>> PENDING = Collections.synchronizedMap(new WeakHashMap<>());

    private CreateHologramCompat() {
    }

    public static void init() {
        HologramContraption.anchorLookup = CreateHologramCompat::anchorMatrix;
        HologramContraption.ops = new HologramContraption.ContraptionOps() {
            @Override
            @Nullable
            public HologramSpec attachNearest(ServerLevel level, HologramSpec spec, Vec3 searchOrigin, double maxRadius) {
                return CreateHologramCompat.attachNearest(level, spec, searchOrigin, maxRadius);
            }

            @Override
            public HologramSpec detach(ServerLevel level, HologramSpec spec) {
                return CreateHologramCompat.detachLive(level, spec);
            }
        };
        NeoForge.EVENT_BUS.addListener(CreateHologramCompat::onEntityJoin);
        NeoForge.EVENT_BUS.addListener(CreateHologramCompat::onEntityLeave);
        NeoForge.EVENT_BUS.addListener(CreateHologramCompat::onLevelUnload);
    }

    private static ContraptionIndex indexFor(Level level) {
        synchronized (INDEX) {
            return INDEX.computeIfAbsent(level, k -> new ContraptionIndex());
        }
    }

    private static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof AbstractContraptionEntity ace) {
            indexFor(event.getLevel()).add(ace);
        }
    }

    private static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (!(event.getEntity() instanceof AbstractContraptionEntity ace))
            return;

        Level level = event.getLevel();
        ContraptionIndex idx;
        synchronized (INDEX) {
            idx = INDEX.get(level);
        }
        if (idx != null)
            idx.remove(ace);

        // If a non-train contraption is destroyed without disassembling (e.g. /kill or wrenched minecart),
        // detach its holograms at their last world position so they are not permanently orphaned.
        if (level instanceof ServerLevel serverLevel && !(ace instanceof CarriageContraptionEntity)) {
            Entity.RemovalReason reason = ace.getRemovalReason();
            boolean destroyed = reason == Entity.RemovalReason.KILLED || reason == Entity.RemovalReason.DISCARDED;
            boolean alreadyDisassembled = ace.getContraption() != null && ace.getContraption().disassembled;
            if (destroyed && !alreadyDisassembled) {
                detachOnDestroy(serverLevel, ace);
            }
        }
    }

    private static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof Level level) {
            synchronized (INDEX) {
                INDEX.remove(level);
            }
        }
    }

    /**
     * Resolves the world-space anchor matrix for {@code ref.localPos() + (0.5, 0, 0.5)} in the
     * contraption's live frame, or {@code null} if the contraption is not currently loaded.
     */
    @Nullable
    public static Matrix4f anchorMatrix(Level level, HologramContraption ref, float partialTick) {
        ContraptionIndex idx;
        synchronized (INDEX) {
            idx = INDEX.get(level);
        }
        AbstractContraptionEntity entity = idx != null ? idx.find(ref) : null;
        if (entity == null && level instanceof ServerLevel sl) {
            Entity fallback = sl.getEntity(ref.entityUuid());
            if (fallback instanceof AbstractContraptionEntity ace && !ace.isRemoved()) {
                entity = ace;
                indexFor(level).add(ace);
            }
        }
        if (entity == null || entity.getContraption() == null)
            return null;

        if (level.isClientSide() && FMLEnvironment.dist.isClient()) {
            return dev.watdafawx.foxstweaks.client.compat.CreateHologramClient.anchorMatrix(entity, ref.localPos(), partialTick);
        }

        // Server-side fallback (no PoseStack): exact world position + contraption rotation state.
        BlockPos lp = ref.localPos();
        Vec3 worldOrigin = entity.toGlobalVector(new Vec3(lp.getX() + 0.5, lp.getY(), lp.getZ() + 0.5), 1.0F);
        Matrix4f m = new Matrix4f().translate((float) worldOrigin.x, (float) worldOrigin.y, (float) worldOrigin.z);
        AbstractContraptionEntity.ContraptionRotationState rot = entity.getRotationState();
        if (rot.yRotation != 0.0F)
            m.rotateY((float) Math.toRadians(rot.yRotation));
        if (rot.xRotation != 0.0F)
            m.rotateX((float) Math.toRadians(rot.xRotation));
        if (rot.zRotation != 0.0F)
            m.rotateZ((float) Math.toRadians(rot.zRotation));
        if (rot.secondYRotation != 0.0F)
            m.rotateY((float) Math.toRadians(rot.secondYRotation));
        return m;
    }

    /**
     * Called from {@code CreateContraptionMixin} at the head of {@code Contraption#removeBlocksFromWorld}
     * before blocks are removed from the world. Finds unattached world holograms that belong to this
     * contraption and stages them for {@link #onEntityCreated}.
     */
    public static void onAssemble(ServerLevel level, Contraption contraption, BlockPos offset) {
        Map<BlockPos, StructureBlockInfo> blocks = contraption.getBlocks();
        if (blocks == null || blocks.isEmpty() || contraption.anchor == null)
            return;

        HologramData data = HologramData.get(level);
        if (data.isEmpty())
            return;

        BlockPos origin = contraption.anchor.offset(offset);
        List<PendingCapture> captured = null;
        ContraptionHomes homes = ContraptionHomes.get(level);

        for (HologramSpec spec : data.all()) {
            if (spec.isAttached() || spec.isContraptionAttached())
                continue;

            // Effective world block the hologram sits in (respecting root offset).
            BlockPos effWorld = BlockPos.containing(
                    spec.pos().getX() + 0.5 + spec.offsetX(),
                    spec.pos().getY() + 0.5 + spec.offsetY(),
                    spec.pos().getZ() + 0.5 + spec.offsetZ());

            // A hologram that came off a contraption goes back on when the block it rode on is in this one and
            // nobody moved it since, however far it floats from the blocks (a sign high over a train roof).
            ContraptionHomes.Home home = homes.isEmpty() ? null : homes.get(spec.id());
            boolean returning = home != null && home.placedAt().equals(spec.pos())
                    && blocks.containsKey(home.block().subtract(origin));
            if (!returning && !belongsToContraption(level, blocks, origin, effWorld, spec.pos()))
                continue;

            BlockPos localPos = spec.pos().subtract(origin);
            if (captured == null)
                captured = new ArrayList<>();
            captured.add(new PendingCapture(spec.id(), localPos));
        }

        if (captured != null && !captured.isEmpty()) {
            PENDING.put(contraption, captured);
        }
    }

    /**
     * Safe capture rule:
     * <ul>
     *   <li>Inside: hologram's block (or effective offset block) is in {@code blocks} -> capture.</li>
     *   <li>On top: hologram sits in air directly above a contraption block -> capture.</li>
     *   <li>On side/underside: hologram sits in air adjacent to a contraption block AND is NOT resting
     *       on a stationary solid block below -> capture (so floor-standing holograms next to a
     *       contraption are never stolen).</li>
     * </ul>
     */
    private static boolean belongsToContraption(ServerLevel level, Map<BlockPos, StructureBlockInfo> blocks,
                                                BlockPos origin, BlockPos effWorld, BlockPos anchorWorld) {
        if (blocks.containsKey(effWorld.subtract(origin)) || blocks.containsKey(anchorWorld.subtract(origin)))
            return true;

        // Check effWorld (same as anchorWorld when offset is zero).
        BlockPos local = effWorld.subtract(origin);
        if (blocks.containsKey(local.below()))
            return true;

        // Adjacent to any other face, only if not supported by a stationary solid block underneath.
        boolean adjacent = false;
        for (Direction dir : Direction.values()) {
            if (dir == Direction.DOWN)
                continue;
            if (blocks.containsKey(local.relative(dir))) {
                adjacent = true;
                break;
            }
        }
        if (!adjacent)
            return false;

        BlockPos belowWorld = effWorld.below();
        BlockState belowState = level.getBlockState(belowWorld);
        // If standing on a stationary solid block not part of this contraption, leave it in the world.
        return !belowState.isSolidRender(level, belowWorld);
    }

    /**
     * Called from {@code CreateContraptionMixin} at the tail of {@code Contraption#onEntityCreated}.
     * Binds any staged holograms to the newly created contraption entity.
     */
    public static void onEntityCreated(Contraption contraption, AbstractContraptionEntity entity) {
        List<PendingCapture> captured = PENDING.remove(contraption);
        if (captured == null || captured.isEmpty())
            return;
        if (!(entity.level() instanceof ServerLevel serverLevel))
            return;

        HologramData data = HologramData.get(serverLevel);
        UUID entityUuid = entity.getUUID();
        UUID trainId = null;
        int carriageIndex = -1;
        if (entity instanceof CarriageContraptionEntity cce && cce.trainId != null && cce.carriageIndex >= 0) {
            trainId = cce.trainId;
            carriageIndex = cce.carriageIndex;
        }

        boolean changed = false;
        for (PendingCapture cap : captured) {
            HologramSpec spec = data.get(cap.hologramId());
            if (spec == null || spec.isAttached() || spec.isContraptionAttached())
                continue;
            HologramContraption ref = trainId != null
                    ? HologramContraption.ofTrain(entityUuid, trainId, carriageIndex, cap.localPos())
                    : HologramContraption.ofEntity(entityUuid, cap.localPos());
            data.put(spec.withContraption(ref));
            ContraptionHomes.get(serverLevel).remove(spec.id());
            changed = true;
        }

        if (changed) {
            indexFor(serverLevel).add(entity);
            Holograms.sync(serverLevel);
        }
    }

    /**
     * Called from {@code CreateCarriageContraptionEntityMixin} at the tail of {@code setCarriage}.
     * Upgrades newly-assembled train holograms with {@code (trainId, carriageIndex)} once the carriage
     * is bound, and refreshes {@code entityUuid} when a carriage respawns.
     */
    public static void onSetCarriage(CarriageContraptionEntity entity) {
        if (!(entity.level() instanceof ServerLevel serverLevel))
            return;
        if (entity.trainId == null || entity.carriageIndex < 0)
            return;

        indexFor(serverLevel).add(entity);

        HologramData data = HologramData.get(serverLevel);
        if (data.isEmpty())
            return;

        UUID entityUuid = entity.getUUID();
        UUID trainId = entity.trainId;
        int carriageIndex = entity.carriageIndex;
        List<HologramSpec> updates = null;

        for (HologramSpec spec : data.all()) {
            HologramContraption ref = spec.contraption();
            if (ref == null)
                continue;
            if (!ref.isTrain() && ref.entityUuid().equals(entityUuid)) {
                if (updates == null)
                    updates = new ArrayList<>();
                updates.add(spec.withContraption(ref.withTrain(trainId, carriageIndex)));
            } else if (ref.isTrain() && trainId.equals(ref.trainId()) && ref.carriageIndex() == carriageIndex
                    && !entityUuid.equals(ref.entityUuid())) {
                if (updates == null)
                    updates = new ArrayList<>();
                updates.add(spec.withContraption(ref.withEntityUuid(entityUuid)));
            }
        }

        if (updates != null) {
            for (HologramSpec u : updates)
                data.put(u);
            Holograms.sync(serverLevel);
        }
    }

    /**
     * Called from {@code CreateContraptionMixin} at the head of {@code Contraption#addBlocksToWorld}.
     * Transforms every hologram attached to this contraption back into world coordinates and detaches it.
     */
    public static void onDisassemble(ServerLevel level, Contraption contraption, StructureTransform transform) {
        AbstractContraptionEntity entity = contraption.entity;
        if (entity == null)
            return;

        HologramData data = HologramData.get(level);
        if (data.isEmpty())
            return;

        UUID entityUuid = entity.getUUID();
        UUID trainId = (entity instanceof CarriageContraptionEntity cce) ? cce.trainId : null;
        int carriageIndex = (entity instanceof CarriageContraptionEntity cce) ? cce.carriageIndex : -1;

        List<HologramSpec> updates = null;
        for (HologramSpec spec : data.all()) {
            HologramContraption ref = spec.contraption();
            if (ref == null)
                continue;
            boolean matches = ref.entityUuid().equals(entityUuid)
                    || (trainId != null && ref.isTrain() && trainId.equals(ref.trainId()) && ref.carriageIndex() == carriageIndex);
            if (!matches)
                continue;

            HologramSpec placed = bakeTransform(spec, ref.localPos(), transform);
            if (updates == null)
                updates = new ArrayList<>();
            updates.add(placed);
            BlockPos rode = nearestBlock(contraption.getBlocks(), ref.localPos());
            if (rode != null)
                ContraptionHomes.get(level).put(spec.id(), new ContraptionHomes.Home(transform.apply(rode), placed.pos()));
        }

        if (updates != null) {
            for (HologramSpec u : updates)
                data.put(u);
            Holograms.sync(level);
        }
    }

    /** The contraption block closest to {@code local} (the hologram may float in air, away from every block). */
    @Nullable
    private static BlockPos nearestBlock(@Nullable Map<BlockPos, StructureBlockInfo> blocks, BlockPos local) {
        if (blocks == null || blocks.isEmpty())
            return null;
        if (blocks.containsKey(local))
            return local;
        BlockPos best = null;
        long bestD = Long.MAX_VALUE;
        for (BlockPos p : blocks.keySet()) {
            long d = (long) p.distManhattan(local);
            if (d < bestD) {
                bestD = d;
                best = p;
            }
        }
        return best;
    }

    /**
     * Applies Create's {@link StructureTransform} to a contraption-local hologram so its world-space
     * position and orientation after disassembly match its live contraption pose identically.
     */
    static HologramSpec bakeTransform(HologramSpec spec, BlockPos localPos, StructureTransform transform) {
        Vec3 localRoot = new Vec3(
                localPos.getX() + 0.5 + spec.offsetX(),
                localPos.getY() + spec.offsetY(),
                localPos.getZ() + 0.5 + spec.offsetZ());
        Vec3 worldRoot = transform.apply(localRoot);
        BlockPos newPos = transform.apply(localPos);

        float newOx = (float) (worldRoot.x - newPos.getX() - 0.5);
        float newOy = (float) (worldRoot.y - newPos.getY());
        float newOz = (float) (worldRoot.z - newPos.getZ() - 0.5);

        // Compose contraption's discrete rotation with the hologram's own YXZ Euler rotation.
        Matrix4f rot = new Matrix4f();
        if (transform.rotationAxis != null && transform.angle != 0) {
            float rad = (float) Math.toRadians(transform.angle);
            switch (transform.rotationAxis) {
                case X -> rot.rotateX(rad);
                case Y -> rot.rotateY(rad);
                case Z -> rot.rotateZ(rad);
            }
        }
        rot.rotateY((float) Math.toRadians(spec.yaw()))
                .rotateX((float) Math.toRadians(spec.pitch()))
                .rotateZ((float) Math.toRadians(spec.roll()));

        // Extract YXZ Euler angles matching HologramSpec.rootMatrix (Ry(yaw) * Rx(pitch) * Rz(roll)).
        Vector3f deg = extractEulerYXZDeg(rot);
        return spec.withPose(newPos, newOx, newOy, newOz,
                snapQuarter(deg.y), snapQuarter(deg.x), snapQuarter(deg.z), null);
    }

    /** Extracts (pitch, yaw, roll) in degrees from a rotation matrix in YXZ order. */
    private static Vector3f extractEulerYXZDeg(Matrix4f rot) {
        // JOML m<col><row>: col 2 is (sinY*cosX, -sinX, cosY*cosX), row 1 is (cosX*sinZ, cosX*cosZ, -sinX).
        float sinX = Mth.clamp(-rot.m21(), -1.0F, 1.0F);
        float rx = (float) Math.asin(sinX);
        float ry;
        float rz;
        if (Math.cos(rx) > 1.0E-5) {
            ry = (float) Math.atan2(rot.m20(), rot.m22());
            rz = (float) Math.atan2(rot.m01(), rot.m11());
        } else {
            ry = (float) Math.atan2(-rot.m02(), rot.m00());
            rz = 0.0F;
        }
        return new Vector3f((float) Math.toDegrees(rx), (float) Math.toDegrees(ry), (float) Math.toDegrees(rz));
    }

    /** Manually attaches a hologram to the nearest live Create contraption within {@code maxRadius}. */
    @Nullable
    static HologramSpec attachNearest(ServerLevel level, HologramSpec spec, Vec3 searchOrigin, double maxRadius) {
        net.minecraft.world.phys.AABB searchBox = net.minecraft.world.phys.AABB.ofSize(
                searchOrigin, maxRadius * 2.0, maxRadius * 2.0, maxRadius * 2.0);
        List<AbstractContraptionEntity> nearby = level.getEntitiesOfClass(
                AbstractContraptionEntity.class, searchBox, e -> e.isAlive() && e.getContraption() != null);
        if (nearby.isEmpty())
            return null;

        AbstractContraptionEntity best = null;
        double bestDistSq = maxRadius * maxRadius;
        for (AbstractContraptionEntity ace : nearby) {
            double dSq = ace.getBoundingBox().distanceToSqr(searchOrigin);
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                best = ace;
            }
        }
        if (best == null)
            return null;

        // Current world root of the hologram (resolving existing attachment if any).
        Matrix4f currentRoot = spec.rootMatrix(level, 1.0F);
        if (currentRoot == null)
            currentRoot = spec.rootMatrix();
        Vector3f worldOrigin = currentRoot.transformPosition(new Vector3f(0.0F, 0.0F, 0.0F));
        Vec3 localRoot = best.toLocalVector(new Vec3(worldOrigin.x, worldOrigin.y, worldOrigin.z), 1.0F);
        BlockPos localPos = BlockPos.containing(localRoot.x, localRoot.y, localRoot.z);
        float newOx = (float) (localRoot.x - localPos.getX() - 0.5);
        float newOy = (float) (localRoot.y - localPos.getY());
        float newOz = (float) (localRoot.z - localPos.getZ() - 0.5);

        // Preserve current world orientation in the contraption's local frame: R_local = R_contraption^-1 * R_world.
        Matrix4f cRot = contraptionRotationMatrix(best);
        Matrix4f worldRot = new Matrix4f()
                .rotateY((float) Math.toRadians(spec.yaw()))
                .rotateX((float) Math.toRadians(spec.pitch()))
                .rotateZ((float) Math.toRadians(spec.roll()));
        Matrix4f localRot = cRot.invert().mul(worldRot);
        Vector3f deg = extractEulerYXZDeg(localRot);

        HologramContraption ref;
        if (best instanceof CarriageContraptionEntity cce && cce.trainId != null && cce.carriageIndex >= 0) {
            ref = HologramContraption.ofTrain(best.getUUID(), cce.trainId, cce.carriageIndex, localPos);
        } else {
            ref = HologramContraption.ofEntity(best.getUUID(), localPos);
        }
        indexFor(level).add(best);
        return spec.withPose(spec.pos(), newOx, newOy, newOz,
                snapQuarter(deg.y), snapQuarter(deg.x), snapQuarter(deg.z), ref);
    }

    /** Manually detaches a contraption-attached hologram at its live world pose. */
    static HologramSpec detachLive(ServerLevel level, HologramSpec spec) {
        HologramContraption ref = spec.contraption();
        if (ref == null)
            return spec;

        Matrix4f anchor = anchorMatrix(level, ref, 1.0F);
        if (anchor == null)
            return spec.withContraption(null);

        Vector3f worldRoot = anchor.transformPosition(new Vector3f(spec.offsetX(), spec.offsetY(), spec.offsetZ()));
        BlockPos newPos = BlockPos.containing(worldRoot.x, worldRoot.y, worldRoot.z);
        float newOx = worldRoot.x - newPos.getX() - 0.5F;
        float newOy = worldRoot.y - newPos.getY();
        float newOz = worldRoot.z - newPos.getZ() - 0.5F;

        Matrix4f rot = new Matrix4f(anchor).setTranslation(0.0F, 0.0F, 0.0F)
                .rotateY((float) Math.toRadians(spec.yaw()))
                .rotateX((float) Math.toRadians(spec.pitch()))
                .rotateZ((float) Math.toRadians(spec.roll()));
        Vector3f deg = extractEulerYXZDeg(rot);

        return spec.withPose(newPos, newOx, newOy, newOz,
                snapQuarter(deg.y), snapQuarter(deg.x), snapQuarter(deg.z), null);
    }

    private static Matrix4f contraptionRotationMatrix(AbstractContraptionEntity entity) {
        Matrix4f m = new Matrix4f();
        AbstractContraptionEntity.ContraptionRotationState rot = entity.getRotationState();
        if (rot.yRotation != 0.0F)
            m.rotateY((float) Math.toRadians(rot.yRotation));
        if (rot.xRotation != 0.0F)
            m.rotateX((float) Math.toRadians(rot.xRotation));
        if (rot.zRotation != 0.0F)
            m.rotateZ((float) Math.toRadians(rot.zRotation));
        if (rot.secondYRotation != 0.0F)
            m.rotateY((float) Math.toRadians(rot.secondYRotation));
        return m;
    }

    private static float snapQuarter(float deg) {
        float wrapped = Mth.wrapDegrees(deg);
        float nearest = Math.round(wrapped / 90.0F) * 90.0F;
        return Math.abs(wrapped - nearest) < 0.01F ? Mth.wrapDegrees(nearest) : wrapped;
    }

    private static void detachOnDestroy(ServerLevel level, AbstractContraptionEntity entity) {
        HologramData data = HologramData.get(level);
        if (data.isEmpty())
            return;

        UUID entityUuid = entity.getUUID();
        List<HologramSpec> updates = null;
        for (HologramSpec spec : data.all()) {
            HologramContraption ref = spec.contraption();
            if (ref == null || !ref.entityUuid().equals(entityUuid))
                continue;
            BlockPos lp = ref.localPos();
            Vec3 worldRoot = entity.toGlobalVector(
                    new Vec3(lp.getX() + 0.5 + spec.offsetX(), lp.getY() + spec.offsetY(), lp.getZ() + 0.5 + spec.offsetZ()),
                    1.0F);
            BlockPos newPos = BlockPos.containing(worldRoot.x, worldRoot.y, worldRoot.z);
            float newOx = (float) (worldRoot.x - newPos.getX() - 0.5);
            float newOy = (float) (worldRoot.y - newPos.getY());
            float newOz = (float) (worldRoot.z - newPos.getZ() - 0.5);
            if (updates == null)
                updates = new ArrayList<>();
            updates.add(spec.withPose(newPos, newOx, newOy, newOz, spec.yaw(), spec.pitch(), spec.roll(), null));
        }

        if (updates != null) {
            for (HologramSpec u : updates)
                data.put(u);
            Holograms.sync(level);
        }
    }
}
