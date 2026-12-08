package dev.watdafawx.foxstweaks.hologram;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * One decorative hologram: a world-anchored root containing {@link HologramGroup}s (for linked
 * transform, animation & FX) and first-class {@link HologramLayer}s (blocks, entities, particles),
 * with no collision, no light, no block entity and no chunk ticket of its own.
 */
public record HologramSpec(
        String id,
        BlockPos pos,
        float offsetX,
        float offsetY,
        float offsetZ,
        float yaw,
        float pitch,
        float roll,
        float scale,
        boolean enabled,
        int renderDistance,
        @Nullable UUID owner,
        String ownerName,
        float appearRadius,
        float appearSeconds,
        int appearStyle,
        List<HologramGroup> groups,
        List<HologramLayer> layers,
        @Nullable HologramTimeline timeline,
        @Nullable HologramAttach attach,
        @Nullable HologramPath path,
        @Nullable HologramContraption contraption,
        HologramBounds bounds
) {
    public static final int AXIS_Y = 0;
    public static final int AXIS_X = 1;
    public static final int AXIS_Z = 2;

    public static final int REVEAL_RISE = 0;
    public static final int REVEAL_POP = 1;
    public static final int REVEAL_UNFOLD = 2;
    public static final int REVEAL_SPIN = 3;
    public static final int REVEAL_DROP = 4;
    public static final int REVEAL_GLITCH = 5;
    public static final int REVEAL_COUNT = 6;
    public static final int MAX_EFFECTS = 12;

    /**
     * Largest size of anything that has one: the whole hologram, a group, a part and a timeline SCALE key. One
     * constant so the record constructors (every load, packet and save path goes through them), the editor's
     * sliders, typed values, wheel and gizmo all agree. Was 8 until 1.94; raising it changes no saved value.
     */
    public static final float MAX_SCALE = 32.0F;
    /** Smallest size of the whole hologram (a part goes down to 0.05, a group to 0.1). */
    public static final float MIN_ROOT_SCALE = 0.25F;
    public static final float MIN_GROUP_SCALE = 0.1F;
    public static final float MIN_LAYER_SCALE = 0.05F;
    /** Largest per-hologram range in blocks (was 512; ServerConfig repeats it as a literal). */
    public static final int MAX_RENDER_DISTANCE = 1024;

    /** Clamps live in the canonical constructor so a hand-written packet cannot produce garbage. */
    public HologramSpec {
        offsetX = Mth.clamp(offsetX, -16.0F, 16.0F);
        offsetY = Mth.clamp(offsetY, -16.0F, 16.0F);
        offsetZ = Mth.clamp(offsetZ, -16.0F, 16.0F);
        yaw = Mth.wrapDegrees(yaw);
        pitch = Mth.wrapDegrees(pitch);
        roll = Mth.wrapDegrees(roll);
        scale = Mth.clamp(scale, MIN_ROOT_SCALE, MAX_SCALE);
        renderDistance = Mth.clamp(renderDistance, 8, MAX_RENDER_DISTANCE);
        appearRadius = Mth.clamp(appearRadius, 0.0F, 64.0F);
        appearSeconds = Mth.clamp(appearSeconds, 0.0F, 10.0F);
        appearStyle = Mth.clamp(appearStyle, 0, REVEAL_COUNT - 1);
        groups = groups.size() > HologramGroup.MAX_GROUPS
                ? List.copyOf(groups.subList(0, HologramGroup.MAX_GROUPS))
                : List.copyOf(groups);
        layers = withUids(layers.size() > HologramLayer.MAX_LAYERS
                ? layers.subList(0, HologramLayer.MAX_LAYERS)
                : layers);
        if (timeline != null)
            timeline = timeline.boundTo(groups, layers);
        if (attach != null && contraption != null)
            contraption = null;
        if (bounds == null)
            bounds = HologramBounds.NONE;
    }

    /** The pre-bounds shape. */
    public HologramSpec(String id, BlockPos pos, float offsetX, float offsetY, float offsetZ, float yaw, float pitch,
                        float roll, float scale, boolean enabled, int renderDistance, @Nullable UUID owner,
                        String ownerName, float appearRadius, float appearSeconds, int appearStyle,
                        List<HologramGroup> groups, List<HologramLayer> layers, @Nullable HologramTimeline timeline,
                        @Nullable HologramAttach attach, @Nullable HologramPath path,
                        @Nullable HologramContraption contraption) {
        this(id, pos, offsetX, offsetY, offsetZ, yaw, pitch, roll, scale, enabled, renderDistance, owner, ownerName,
                appearRadius, appearSeconds, appearStyle, groups, layers, timeline, attach, path, contraption,
                HologramBounds.NONE);
    }

    /** The pre-contraption shape. */
    public HologramSpec(String id, BlockPos pos, float offsetX, float offsetY, float offsetZ, float yaw, float pitch,
                        float roll, float scale, boolean enabled, int renderDistance, @Nullable UUID owner,
                        String ownerName, float appearRadius, float appearSeconds, int appearStyle,
                        List<HologramGroup> groups, List<HologramLayer> layers, @Nullable HologramTimeline timeline,
                        @Nullable HologramAttach attach, @Nullable HologramPath path) {
        this(id, pos, offsetX, offsetY, offsetZ, yaw, pitch, roll, scale, enabled, renderDistance, owner, ownerName,
                appearRadius, appearSeconds, appearStyle, groups, layers, timeline, attach, path, null);
    }

    /** The pre-path shape. */
    public HologramSpec(String id, BlockPos pos, float offsetX, float offsetY, float offsetZ, float yaw, float pitch,
                        float roll, float scale, boolean enabled, int renderDistance, @Nullable UUID owner,
                        String ownerName, float appearRadius, float appearSeconds, int appearStyle,
                        List<HologramGroup> groups, List<HologramLayer> layers, @Nullable HologramTimeline timeline,
                        @Nullable HologramAttach attach) {
        this(id, pos, offsetX, offsetY, offsetZ, yaw, pitch, roll, scale, enabled, renderDistance, owner, ownerName,
                appearRadius, appearSeconds, appearStyle, groups, layers, timeline, attach, null, null);
    }

    /** The pre-attach shape. */
    public HologramSpec(String id, BlockPos pos, float offsetX, float offsetY, float offsetZ, float yaw, float pitch,
                        float roll, float scale, boolean enabled, int renderDistance, @Nullable UUID owner,
                        String ownerName, float appearRadius, float appearSeconds, int appearStyle,
                        List<HologramGroup> groups, List<HologramLayer> layers, @Nullable HologramTimeline timeline) {
        this(id, pos, offsetX, offsetY, offsetZ, yaw, pitch, roll, scale, enabled, renderDistance, owner, ownerName,
                appearRadius, appearSeconds, appearStyle, groups, layers, timeline, null, null, null);
    }

    /** The pre-timeline shape. */
    public HologramSpec(String id, BlockPos pos, float offsetX, float offsetY, float offsetZ, float yaw, float pitch,
                        float roll, float scale, boolean enabled, int renderDistance, @Nullable UUID owner,
                        String ownerName, float appearRadius, float appearSeconds, int appearStyle,
                        List<HologramGroup> groups, List<HologramLayer> layers) {
        this(id, pos, offsetX, offsetY, offsetZ, yaw, pitch, roll, scale, enabled, renderDistance, owner, ownerName,
                appearRadius, appearSeconds, appearStyle, groups, layers, null, null, null, null);
    }

    /**
     * Gives every layer a unique {@link HologramLayer#uid()}: missing ones (old saves, fresh layers) and the second
     * of two equal ones (a duplicated layer) get the smallest free {@code lN}. Deterministic, so the same list always
     * gets the same ids.
     */
    public static List<HologramLayer> withUids(List<HologramLayer> layers) {
        java.util.Set<String> used = new java.util.HashSet<>();
        boolean ok = true;
        for (HologramLayer l : layers) {
            if (l.uid().isEmpty() || !used.add(l.uid())) {
                ok = false;
                break;
            }
        }
        if (ok)
            return List.copyOf(layers);
        used.clear();
        for (HologramLayer l : layers)
            if (!l.uid().isEmpty())
                used.add(l.uid());
        java.util.Set<String> taken = new java.util.HashSet<>();
        List<HologramLayer> out = new ArrayList<>(layers.size());
        int next = 1;
        for (HologramLayer l : layers) {
            if (!l.uid().isEmpty() && taken.add(l.uid())) {
                out.add(l);
                continue;
            }
            while (used.contains("l" + next))
                next++;
            String uid = "l" + next;
            used.add(uid);
            taken.add(uid);
            out.add(l.withUid(uid));
        }
        return List.copyOf(out);
    }

    public HologramSpec withEnabled(boolean enabled) {
        return new HologramSpec(this.id, this.pos, this.offsetX, this.offsetY, this.offsetZ,
                this.yaw, this.pitch, this.roll, this.scale,
                enabled, this.renderDistance, this.owner, this.ownerName,
                this.appearRadius, this.appearSeconds, this.appearStyle, this.groups, this.layers,
                this.timeline, this.attach, this.path, this.contraption, this.bounds);
    }

    public HologramSpec withTimeline(@Nullable HologramTimeline timeline) {
        return new HologramSpec(this.id, this.pos, this.offsetX, this.offsetY, this.offsetZ,
                this.yaw, this.pitch, this.roll, this.scale,
                this.enabled, this.renderDistance, this.owner, this.ownerName,
                this.appearRadius, this.appearSeconds, this.appearStyle, this.groups, this.layers, timeline, this.attach, this.path, this.contraption, this.bounds);
    }

    public HologramSpec withAttach(@Nullable HologramAttach attach) {
        return new HologramSpec(this.id, this.pos, this.offsetX, this.offsetY, this.offsetZ,
                this.yaw, this.pitch, this.roll, this.scale,
                this.enabled, this.renderDistance, this.owner, this.ownerName,
                this.appearRadius, this.appearSeconds, this.appearStyle, this.groups, this.layers, this.timeline, attach, this.path,
                attach != null ? null : this.contraption, this.bounds);
    }

    public HologramSpec withContraption(@Nullable HologramContraption contraption) {
        return new HologramSpec(this.id, this.pos, this.offsetX, this.offsetY, this.offsetZ,
                this.yaw, this.pitch, this.roll, this.scale,
                this.enabled, this.renderDistance, this.owner, this.ownerName,
                this.appearRadius, this.appearSeconds, this.appearStyle, this.groups, this.layers, this.timeline,
                contraption != null ? null : this.attach, this.path, contraption, this.bounds);
    }

    /** The whole hologram's size, clamped to {@link #MIN_ROOT_SCALE}..{@link #MAX_SCALE} by the constructor. */
    public HologramSpec withScale(float newScale) {
        return new HologramSpec(this.id, this.pos, this.offsetX, this.offsetY, this.offsetZ,
                this.yaw, this.pitch, this.roll, newScale,
                this.enabled, this.renderDistance, this.owner, this.ownerName,
                this.appearRadius, this.appearSeconds, this.appearStyle, this.groups, this.layers, this.timeline,
                this.attach, this.path, this.contraption, this.bounds);
    }

    public HologramSpec withPose(BlockPos newPos, float newOffsetX, float newOffsetY, float newOffsetZ,
                                 float newYaw, float newPitch, float newRoll, @Nullable HologramContraption newContraption) {
        return new HologramSpec(this.id, newPos, newOffsetX, newOffsetY, newOffsetZ,
                newYaw, newPitch, newRoll, this.scale,
                this.enabled, this.renderDistance, this.owner, this.ownerName,
                this.appearRadius, this.appearSeconds, this.appearStyle, this.groups, this.layers, this.timeline,
                newContraption != null ? null : this.attach, this.path, newContraption, this.bounds);
    }

    public HologramSpec withPath(@Nullable HologramPath path) {
        HologramPath clean = (path != null && !path.points().isEmpty()) ? path : null;
        return new HologramSpec(this.id, this.pos, this.offsetX, this.offsetY, this.offsetZ,
                this.yaw, this.pitch, this.roll, this.scale,
                this.enabled, this.renderDistance, this.owner, this.ownerName,
                this.appearRadius, this.appearSeconds, this.appearStyle, this.groups, this.layers, this.timeline, this.attach, clean, this.contraption, this.bounds);
    }

    public HologramSpec withBounds(HologramBounds bounds) {
        return new HologramSpec(this.id, this.pos, this.offsetX, this.offsetY, this.offsetZ,
                this.yaw, this.pitch, this.roll, this.scale,
                this.enabled, this.renderDistance, this.owner, this.ownerName,
                this.appearRadius, this.appearSeconds, this.appearStyle, this.groups, this.layers, this.timeline,
                this.attach, this.path, this.contraption, bounds);
    }

    /**
     * The box the renderer culls against: {@link #box(net.minecraft.world.level.Level, float)} widened by
     * {@link #bounds()}. Picking and reach checks keep the plain box.
     */
    @Nullable
    public AABB cullBox(@Nullable net.minecraft.world.level.Level level, float partialTick) {
        AABB b = box(level, partialTick);
        if (b == null)
            return null;
        b = this.bounds.apply(b);
        // A fake light's glow lights surfaces around the part, so the hologram stays "on screen" while only the glow is.
        float glow = HologramLight.cullPad(this);
        return glow > 0.0F ? b.inflate(glow) : b;
    }

    public boolean isAttached() {
        return this.attach != null;
    }

    public boolean isContraptionAttached() {
        return this.contraption != null;
    }

    @Nullable
    public HologramLayer layerByUid(String uid) {
        for (HologramLayer l : this.layers)
            if (l.uid().equals(uid))
                return l;
        return null;
    }

    public static HologramSpec create(String id, BlockPos pos, String block, @Nullable UUID owner, String ownerName) {
        HologramLayer first = HologramLayer.block(block, Map.of(), new CompoundTag());
        return new HologramSpec(id, pos, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F,
                true, 48, owner, ownerName, 0.0F, 0.6F, REVEAL_RISE, List.of(), List.of(first));
    }

    /** Same hologram, re-identified and moved; every presentation field comes along. */
    public HologramSpec at(String newId, BlockPos newPos, @Nullable UUID newOwner, String newOwnerName) {
        return new HologramSpec(newId, newPos, this.offsetX, this.offsetY, this.offsetZ,
                this.yaw, this.pitch, this.roll, this.scale,
                this.enabled, this.renderDistance, newOwner, newOwnerName,
                this.appearRadius, this.appearSeconds, this.appearStyle, this.groups, this.layers, this.timeline, this.attach, this.path, this.contraption, this.bounds);
    }

    public HologramSpec withRenderDistance(int distance) {
        return new HologramSpec(this.id, this.pos, this.offsetX, this.offsetY, this.offsetZ,
                this.yaw, this.pitch, this.roll, this.scale,
                this.enabled, distance, this.owner, this.ownerName,
                this.appearRadius, this.appearSeconds, this.appearStyle, this.groups, this.layers, this.timeline, this.attach, this.path, this.contraption, this.bounds);
    }

    public HologramSpec withGroups(List<HologramGroup> groups) {
        return new HologramSpec(this.id, this.pos, this.offsetX, this.offsetY, this.offsetZ,
                this.yaw, this.pitch, this.roll, this.scale,
                this.enabled, this.renderDistance, this.owner, this.ownerName,
                this.appearRadius, this.appearSeconds, this.appearStyle, groups, this.layers, this.timeline, this.attach, this.path, this.contraption, this.bounds);
    }

    public HologramSpec withLayers(List<HologramLayer> layers) {
        return new HologramSpec(this.id, this.pos, this.offsetX, this.offsetY, this.offsetZ,
                this.yaw, this.pitch, this.roll, this.scale,
                this.enabled, this.renderDistance, this.owner, this.ownerName,
                this.appearRadius, this.appearSeconds, this.appearStyle, this.groups, layers, this.timeline, this.attach, this.path, this.contraption, this.bounds);
    }

    /** Replaces layer 0's props/data/effects helpers for single-layer call sites. */
    public HologramSpec withLayer(int index, HologramLayer layer) {
        if (index < 0 || index >= this.layers.size())
            return this;
        List<HologramLayer> next = new ArrayList<>(this.layers);
        next.set(index, layer);
        return withLayers(next);
    }

    @Nullable
    public HologramLayer primaryLayer() {
        return this.layers.isEmpty() ? null : this.layers.get(0);
    }

    /** Registry id of the first layer (used for command labels, clipboard, and id generation). */
    public String primaryId() {
        return this.layers.isEmpty() ? "hologram" : this.layers.get(0).id();
    }

    @Nullable
    public HologramGroup groupById(String groupId) {
        if (groupId == null || groupId.isEmpty())
            return null;
        for (HologramGroup g : this.groups) {
            if (g.id().equals(groupId))
                return g;
        }
        return null;
    }

    /** Builds the static world-space transform matrix for the root (anchor + root offset/rot/scale). */
    public Matrix4f rootMatrix() {
        return new Matrix4f()
                .translate(this.pos.getX() + this.offsetX + 0.5F,
                        this.pos.getY() + this.offsetY,
                        this.pos.getZ() + this.offsetZ + 0.5F)
                .rotateY((float) Math.toRadians(this.yaw))
                .rotateX((float) Math.toRadians(this.pitch))
                .rotateZ((float) Math.toRadians(this.roll))
                .scale(this.scale);
    }

    /**
     * World-space root matrix resolving player or contraption attachment against {@code level} when attached.
     * Returns {@code null} when attached to a player or contraption not currently present in {@code level}.
     */
    @Nullable
    public Matrix4f rootMatrix(@Nullable net.minecraft.world.level.Level level, float partialTick) {
        if (this.contraption != null) {
            Matrix4f anchor = this.contraption.anchorMatrix(level, partialTick);
            if (anchor == null)
                return null;
            return anchor
                    .translate(this.offsetX, this.offsetY, this.offsetZ)
                    .rotateY((float) Math.toRadians(this.yaw))
                    .rotateX((float) Math.toRadians(this.pitch))
                    .rotateZ((float) Math.toRadians(this.roll))
                    .scale(this.scale);
        }
        if (this.attach == null)
            return rootMatrix();
        if (level == null)
            return null;
        net.minecraft.world.entity.player.Player target = level.getPlayerByUUID(this.attach.playerUuid());
        if (target == null)
            return null;
        return this.attach.anchorMatrix(target, partialTick)
                .translate(this.offsetX, this.offsetY, this.offsetZ)
                .rotateY((float) Math.toRadians(this.yaw))
                .rotateX((float) Math.toRadians(this.pitch))
                .rotateZ((float) Math.toRadians(this.roll))
                .scale(this.scale);
    }

    /** Builds the static local matrix of a group inside the root frame. */
    public static Matrix4f groupMatrix(HologramGroup g) {
        return new Matrix4f()
                .translate(g.offsetX(), g.offsetY(), g.offsetZ())
                .rotateY((float) Math.toRadians(g.yaw()))
                .rotateX((float) Math.toRadians(g.pitch()))
                .rotateZ((float) Math.toRadians(g.roll()))
                .scale(g.scale() * g.stretchX(), g.scale() * g.stretchY(), g.scale() * g.stretchZ());
    }

    /** Builds the static local matrix of a layer inside its parent frame (group or root). */
    public static Matrix4f layerMatrix(HologramLayer l) {
        return new Matrix4f()
                .translate(l.offsetX(), l.offsetY(), l.offsetZ())
                .rotateY((float) Math.toRadians(l.yaw()))
                .rotateX((float) Math.toRadians(l.pitch()))
                .rotateZ((float) Math.toRadians(l.roll()))
                .scale(l.kind() == HologramLayer.Kind.PARTICLE ? 1.0F : l.scale() * l.stretchX(),
                        l.kind() == HologramLayer.Kind.PARTICLE ? 1.0F : l.scale() * l.stretchY(),
                        l.kind() == HologramLayer.Kind.PARTICLE ? 1.0F : l.scale() * l.stretchZ());
    }

    /** World-space bounding box covering all visible layers (respecting group & root transforms). */
    public AABB box() {
        return boxForRoot(rootMatrix());
    }

    /**
     * World-space bounding box resolved against {@code level} (following an attached player when present).
     * Returns {@code null} when attached to a player not currently in {@code level}.
     */
    @Nullable
    public AABB box(@Nullable net.minecraft.world.level.Level level, float partialTick) {
        Matrix4f root = rootMatrix(level, partialTick);
        return root == null ? null : boxForRoot(root);
    }

    /** A layer's numeric string prop, clamped the way its renderer clamps it. */
    private static float prop(HologramLayer layer, String key, float def, float min, float max) {
        String v = layer.props().get(key);
        if (v == null)
            return def;
        try {
            float f = Float.parseFloat(v.trim());
            return Float.isFinite(f) ? Mth.clamp(f, min, max) : def;
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /**
     * World box of just the parts {@code which} accepts (by layer index), or null when none is visible. The editor
     * outlines the part or group under the mouse with it.
     */
    @Nullable
    public AABB partBox(@Nullable net.minecraft.world.level.Level level, float partialTick, java.util.function.IntPredicate which) {
        Matrix4f root = rootMatrix(level, partialTick);
        return root == null ? null : boxForRoot(root, which);
    }

    /** O(1) bounding box for a single layer using a precomputed {@code root} matrix (avoids O(N^2) picking). */
    @Nullable
    public AABB layerBox(Matrix4f root, int layerIndex) {
        if (layerIndex < 0 || layerIndex >= this.layers.size())
            return null;
        return boxForRange(root, layerIndex, layerIndex + 1, null);
    }

    private AABB boxForRoot(Matrix4f root) {
        AABB box = boxForRoot(root, i -> true);
        if (box == null) {
            Vector3f origin = root.transformPosition(new Vector3f(0.0F, 0.5F, 0.0F));
            return new AABB(origin.x - 0.5, origin.y - 0.5, origin.z - 0.5,
                    origin.x + 0.5, origin.y + 0.5, origin.z + 0.5);
        }
        return box;
    }

    private static void applyGroupMatrix(Matrix4f m, HologramGroup g, float extraX, float extraY, float extraZ) {
        float tx = extraX + g.offsetX(), ty = extraY + g.offsetY(), tz = extraZ + g.offsetZ();
        if (tx != 0.0F || ty != 0.0F || tz != 0.0F)
            m.translate(tx, ty, tz);
        if (g.yaw() != 0.0F)
            m.rotateY(g.yaw() * Mth.DEG_TO_RAD);
        if (g.pitch() != 0.0F)
            m.rotateX(g.pitch() * Mth.DEG_TO_RAD);
        if (g.roll() != 0.0F)
            m.rotateZ(g.roll() * Mth.DEG_TO_RAD);
        float sx = g.scale() * g.stretchX(), sy = g.scale() * g.stretchY(), sz = g.scale() * g.stretchZ();
        if (sx != 1.0F || sy != 1.0F || sz != 1.0F)
            m.scale(sx, sy, sz);
    }

    private static void applyLayerMatrix(Matrix4f m, HologramLayer l, float extraX, float extraY, float extraZ) {
        float tx = extraX + l.offsetX(), ty = extraY + l.offsetY(), tz = extraZ + l.offsetZ();
        if (tx != 0.0F || ty != 0.0F || tz != 0.0F)
            m.translate(tx, ty, tz);
        if (l.yaw() != 0.0F)
            m.rotateY(l.yaw() * Mth.DEG_TO_RAD);
        if (l.pitch() != 0.0F)
            m.rotateX(l.pitch() * Mth.DEG_TO_RAD);
        if (l.roll() != 0.0F)
            m.rotateZ(l.roll() * Mth.DEG_TO_RAD);
        if (l.kind() != HologramLayer.Kind.PARTICLE) {
            float sx = l.scale() * l.stretchX(), sy = l.scale() * l.stretchY(), sz = l.scale() * l.stretchZ();
            if (sx != 1.0F || sy != 1.0F || sz != 1.0F)
                m.scale(sx, sy, sz);
        }
    }

    @Nullable
    private AABB boxForRoot(Matrix4f root, java.util.function.IntPredicate which) {
        return boxForRange(root, 0, this.layers.size(), which);
    }

    @Nullable
    private AABB boxForRange(Matrix4f root, int from, int to, @Nullable java.util.function.IntPredicate which) {
        double allMinX = Double.POSITIVE_INFINITY, allMinY = Double.POSITIVE_INFINITY, allMinZ = Double.POSITIVE_INFINITY;
        double allMaxX = Double.NEGATIVE_INFINITY, allMaxY = Double.NEGATIVE_INFINITY, allMaxZ = Double.NEGATIVE_INFINITY;
        boolean any = false;
        Vector3f tmp = new Vector3f();
        Matrix4f m = new Matrix4f();

        for (int li = from; li < to; li++) {
            HologramLayer layer = this.layers.get(li);
            if (!layer.visible() || (which != null && !which.test(li)))
                continue;
            HologramGroup grp = groupById(layer.groupId());
            if (grp != null && !grp.visible())
                continue;

            float minX, maxX, minY, maxY, minZ, maxZ;
            boolean canCropBox = false;
            if (layer.kind() == HologramLayer.Kind.STRUCTURE) {
                CompoundTag sd = layer.data();
                int sw = sd == null ? 1 : Math.max(1, sd.getInt("w"));
                int sh = sd == null ? 1 : Math.max(1, sd.getInt("h"));
                int sdz = sd == null ? 1 : Math.max(1, sd.getInt("d"));
                minX = -sw * 0.5F; maxX = sw * 0.5F;
                minY = 0.0F; maxY = sh;
                minZ = -sdz * 0.5F; maxZ = sdz * 0.5F;
                canCropBox = true;
            } else if (layer.kind() == HologramLayer.Kind.MODEL) {
                // The server never loads the model, so its reach box is a generous column of the drawn height.
                float h = layer.model().height() > 0.0F ? layer.model().height() : 1.0F;
                float half = h * 0.6F;
                minX = -half; maxX = half;
                minY = 0.0F; maxY = h * 1.1F;
                minZ = -half; maxZ = half;
                canCropBox = true;
            } else if (layer.kind() == HologramLayer.Kind.IMAGE) {
                // Bottom-centred quad. A billboard can face any way, so its box is the sphere around its centre.
                HologramImage img = layer.image();
                float w = img.width();
                float h = img.heightFor(layer.id());
                if (img.billboard() == HologramImage.Billboard.FIXED) {
                    minX = -w * 0.5F; maxX = w * 0.5F;
                    minY = 0.0F; maxY = h;
                    minZ = 0.0F; maxZ = 0.0F;
                    canCropBox = true;
                } else {
                    float r = (float) Math.sqrt(w * w + h * h) * 0.5F;
                    minX = -r; maxX = r;
                    minY = h * 0.5F - r; maxY = h * 0.5F + r;
                    minZ = -r; maxZ = r;
                }
            } else if (layer.kind() == HologramLayer.Kind.TEXT) {
                // The server has no fonts: a generous box from the text length and the size settings.
                float[] est = HologramText.estimate(layer);
                boolean billboard = !"fixed".equals(layer.props().getOrDefault("bb", "fixed"));
                float extra = layer.props().containsKey("mount") ? 0.6F : 0.0F;
                if (!billboard) {
                    float hx = est[0] * 0.5F + 0.05F + extra;
                    minX = -hx; maxX = hx;
                    minY = 0.0F; maxY = est[2] + est[1] + 0.05F + extra;
                    minZ = -0.07F; maxZ = 0.07F;
                    canCropBox = true;
                } else {
                    float r = (float) Math.sqrt(est[0] * est[0] + est[1] * est[1]) * 0.5F + 0.05F;
                    minX = -r; maxX = r;
                    minY = est[2] + est[1] * 0.5F - r; maxY = est[2] + est[1] * 0.5F + r;
                    minZ = -r; maxZ = r;
                }
            } else if (layer.kind() == HologramLayer.Kind.PARTICLE) {
                float half = Math.max(0.35F, layer.scale());
                minX = -half; maxX = half;
                minY = -half; maxY = half;
                minZ = -half; maxZ = half;
            } else if (layer.kind() == HologramLayer.Kind.PIXEL) {
                // Camera-facing sprite, height "size", centred at half height; sheets are at most twice as wide as
                // tall, so the sphere around the centre covers every view.
                float h = prop(layer, "size", 3.0F, 0.3F, 24.0F);
                float r = h * 1.12F;
                minX = -r; maxX = r;
                minY = h * 0.5F - r; maxY = h * 0.5F + r;
                minZ = -r; maxZ = r;
            } else if (layer.kind() == HologramLayer.Kind.FX) {
                // HologramProcedural#particle: a fountain spreads to 1.4 x radius, a burst or orb reaches a radius
                // around half height and a burst falls half a radius more.
                float radius = prop(layer, "radius", 1.0F, 0.1F, 8.0F);
                float height = prop(layer, "height", 2.0F, 0.1F, 12.0F);
                float size = prop(layer, "size", 0.17F, 0.01F, 1.0F);
                float hx = radius * 1.4F + size;
                minX = -hx; maxX = hx;
                minY = Math.min(0.0F, height * 0.5F - radius * 1.5F) - size;
                maxY = Math.max(height, height * 0.5F + radius) + size;
                minZ = -hx; maxZ = hx;
            } else if (layer.kind() == HologramLayer.Kind.CIRCLE) {
                // Flat square of side size / 0.94 (the texture's padding), three rings stacked just above the base.
                float half = prop(layer, "size", 5.0F, 0.5F, 32.0F) * 0.5F / 0.94F;
                minX = -half; maxX = half;
                minY = 0.0F; maxY = 0.10F;
                minZ = -half; maxZ = half;
            } else if (layer.kind() == HologramLayer.Kind.SKYBOX && "opening".equals(layer.id())) {
                float width = HologramSkybox.WIDTH.read(layer.props()) * 0.5F;
                float height = HologramSkybox.HEIGHT.read(layer.props()) * 0.5F;
                minX = -width; maxX = width;
                minY = 0.5F - height; maxY = 0.5F + height;
                minZ = -0.025F; maxZ = 0.025F;
            } else if (layer.kind().screenEffect()) {
                // Screen effects bend the picture inside a ball of the field radius around the layer's centre (y 0.5).
                float r = HologramLens.field(layer);
                minX = -r; maxX = r;
                minY = 0.5F - r; maxY = 0.5F + r;
                minZ = -r; maxZ = r;
            } else {
                float[] fb = (layer.kind() == HologramLayer.Kind.BLOCK
                        && net.neoforged.fml.ModList.get() != null
                        && net.neoforged.fml.ModList.get().isLoaded("immersive_furniture"))
                        ? dev.watdafawx.foxstweaks.compat.ImmersiveFurnitureCompat.layerLocalBounds(layer)
                        : null;
                if (fb != null) {
                    minX = fb[0]; minY = fb[1]; minZ = fb[2];
                    maxX = fb[3]; maxY = fb[4]; maxZ = fb[5];
                } else {
                    minX = -0.5F; maxX = 0.5F;
                    minY = 0.0F; maxY = 1.0F;
                    minZ = -0.5F; maxZ = 0.5F;
                }
                canCropBox = HologramCrop.supports(layer.kind());
            }

            HologramCrop crop = layer.crop();
            if (canCropBox && crop.isActiveFor(layer.kind())) {
                float cx0 = Mth.lerp(crop.minX(), minX, maxX);
                float cx1 = Mth.lerp(crop.maxX(), minX, maxX);
                float cy0 = Mth.lerp(crop.minY(), minY, maxY);
                float cy1 = Mth.lerp(crop.maxY(), minY, maxY);
                minX = cx0; maxX = cx1;
                minY = cy0; maxY = cy1;
                if (!HologramCrop.is2D(layer.kind())) {
                    float cz0 = Mth.lerp(crop.minZ(), minZ, maxZ);
                    float cz1 = Mth.lerp(crop.maxZ(), minZ, maxZ);
                    minZ = cz0; maxZ = cz1;
                }
            }

            minX -= 0.05F; maxX += 0.05F;
            minY -= 0.05F; maxY += 0.05F;
            minZ -= 0.05F; maxZ += 0.05F;

            any = true;
            // Repeats are straight rows, so the first and last copy (of the group and of the layer) bound every copy.
            HologramRepeat gRep = grp == null ? HologramRepeat.NONE : grp.repeat();
            HologramRepeat lRep = layer.kind() == HologramLayer.Kind.PARTICLE ? HologramRepeat.NONE : layer.repeat();
            for (int gi = 0; gi < 2; gi++) {
                int gk = gi == 0 ? 0 : gRep.count() - 1;
                if (gi == 1 && gk == 0)
                    break;
                for (int le = 0; le < 2; le++) {
                    int lk = le == 0 ? 0 : lRep.count() - 1;
                    if (le == 1 && lk == 0)
                        break;
                    m.set(root);
                    if (grp != null)
                        applyGroupMatrix(m, grp, gk * gRep.dx(), gk * gRep.dy(), gk * gRep.dz());
                    applyLayerMatrix(m, layer, lk * lRep.dx(), lk * lRep.dy(), lk * lRep.dz());
                    for (int cx = 0; cx < 2; cx++) {
                        float vx = cx == 0 ? minX : maxX;
                        for (int cy = 0; cy < 2; cy++) {
                            float vy = cy == 0 ? minY : maxY;
                            for (int cz = 0; cz < 2; cz++) {
                                tmp.set(vx, vy, cz == 0 ? minZ : maxZ);
                                m.transformPosition(tmp);
                                if (tmp.x < allMinX) allMinX = tmp.x;
                                if (tmp.y < allMinY) allMinY = tmp.y;
                                if (tmp.z < allMinZ) allMinZ = tmp.z;
                                if (tmp.x > allMaxX) allMaxX = tmp.x;
                                if (tmp.y > allMaxY) allMaxY = tmp.y;
                                if (tmp.z > allMaxZ) allMaxZ = tmp.z;
                            }
                        }
                    }
                }
            }
        }

        return any ? new AABB(allMinX, allMinY, allMinZ, allMaxX, allMaxY, allMaxZ) : null;
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.putByte("v", (byte) 2);
        tag.putString("id", this.id);
        tag.putLong("pos", this.pos.asLong());
        if (this.offsetX != 0.0F)
            tag.putFloat("offsetX", this.offsetX);
        if (this.offsetY != 0.0F)
            tag.putFloat("offsetY", this.offsetY);
        if (this.offsetZ != 0.0F)
            tag.putFloat("offsetZ", this.offsetZ);
        if (this.yaw != 0.0F)
            tag.putFloat("yaw", this.yaw);
        if (this.pitch != 0.0F)
            tag.putFloat("pitch", this.pitch);
        if (this.roll != 0.0F)
            tag.putFloat("roll", this.roll);
        if (this.scale != 1.0F)
            tag.putFloat("scale", this.scale);
        tag.putBoolean("enabled", this.enabled);
        tag.putInt("renderDistance", this.renderDistance);
        if (this.owner != null)
            tag.putUUID("owner", this.owner);
        tag.putString("ownerName", this.ownerName);
        tag.putFloat("appearRadius", this.appearRadius);
        tag.putFloat("appearSeconds", this.appearSeconds);
        if (this.appearStyle != REVEAL_RISE)
            tag.putByte("appearStyle", (byte) this.appearStyle);
        if (!this.groups.isEmpty())
            tag.put("groups", HologramGroup.listToTag(this.groups));
        tag.put("layers", HologramLayer.listToTag(this.layers));
        if (this.timeline != null)
            tag.put("timeline", this.timeline.toTag());
        if (this.attach != null)
            tag.put("attach", this.attach.toTag());
        if (this.path != null && !this.path.points().isEmpty())
            tag.put("path", this.path.toTag());
        if (this.contraption != null)
            tag.put("contraption", this.contraption.toTag());
        if (!this.bounds.isNone())
            tag.put("bounds", this.bounds.toTag());
        return tag;
    }

    @Nullable
    public static HologramSpec fromTag(CompoundTag tag) {
        String id = tag.getString("id");
        if (id.isEmpty())
            return null;

        UUID owner = tag.contains("owner") ? tag.getUUID("owner") : null;
        BlockPos pos = BlockPos.of(tag.getLong("pos"));
        float ox = tag.getFloat("offsetX");
        float oy = tag.getFloat("offsetY");
        float oz = tag.getFloat("offsetZ");
        boolean enabled = !tag.contains("enabled") || tag.getBoolean("enabled");
        int renderDist = tag.contains("renderDistance") ? tag.getInt("renderDistance") : 48;
        String ownerName = tag.getString("ownerName");
        float appearRadius = tag.getFloat("appearRadius");
        float appearSeconds = tag.contains("appearSeconds") ? tag.getFloat("appearSeconds") : 0.6F;
        int appearStyle = tag.getByte("appearStyle");

        // v2 unified format
        if (tag.contains("layers", Tag.TAG_LIST)) {
            List<HologramGroup> groups = tag.contains("groups", Tag.TAG_LIST)
                    ? HologramGroup.listFromTag(tag.getList("groups", Tag.TAG_COMPOUND))
                    : List.of();
            List<HologramLayer> layers = HologramLayer.listFromTag(tag.getList("layers", Tag.TAG_COMPOUND));
            if (layers.isEmpty())
                return null;
            float scale = tag.contains("scale") ? tag.getFloat("scale") : 1.0F;
            HologramTimeline timeline = tag.contains("timeline", Tag.TAG_COMPOUND)
                    ? HologramTimeline.fromTag(tag.getCompound("timeline"))
                    : null;
            HologramAttach attach = tag.contains("attach", Tag.TAG_COMPOUND)
                    ? HologramAttach.fromTag(tag.getCompound("attach"))
                    : null;
            HologramPath path = tag.contains("path", Tag.TAG_COMPOUND)
                    ? HologramPath.fromTag(tag.getCompound("path"))
                    : null;
            HologramContraption contraption = tag.contains("contraption", Tag.TAG_COMPOUND)
                    ? HologramContraption.fromTag(tag.getCompound("contraption"))
                    : null;
            HologramBounds bounds = tag.contains("bounds", Tag.TAG_COMPOUND)
                    ? HologramBounds.fromTag(tag.getCompound("bounds"))
                    : HologramBounds.NONE;
            return new HologramSpec(id, pos, ox, oy, oz,
                    tag.getFloat("yaw"), tag.getFloat("pitch"), tag.getFloat("roll"), scale,
                    enabled, renderDist, owner, ownerName, appearRadius, appearSeconds, appearStyle,
                    groups, layers, timeline, attach, path, contraption, bounds);
        }

        // Legacy v1 migration: base block + parts[] -> unified layers (+ group if multi-part)
        String block = tag.getString("block");
        ListTag legacyParts = tag.contains("parts", Tag.TAG_LIST) ? tag.getList("parts", Tag.TAG_COMPOUND) : new ListTag();
        if (block.isEmpty() && legacyParts.isEmpty())
            return null;

        Map<String, String> props = new LinkedHashMap<>();
        CompoundTag rawProps = tag.getCompound("props");
        for (String key : rawProps.getAllKeys())
            props.put(key, rawProps.getString(key));

        List<HologramEffect> effects = tag.contains("effects")
                ? HologramEffect.listFromTag(tag.getList("effects", Tag.TAG_COMPOUND))
                : List.of();
        CompoundTag beData = tag.contains("blockEntity") ? tag.getCompound("blockEntity") : new CompoundTag();

        float legacyScale = tag.contains("scale") ? tag.getFloat("scale") : 1.0F;
        float legacyYaw = tag.getFloat("yaw");
        float legacyPitch = tag.getFloat("pitch");
        float legacyRoll = tag.getFloat("roll");
        float legacySpin = tag.getFloat("spin");
        int legacySpinAxis = tag.getByte("spinAxis");
        float legacyHover = tag.getFloat("hover");
        float legacyHoverPeriod = tag.contains("hoverPeriod") ? tag.getFloat("hoverPeriod") : 4.0F;
        boolean legacyFullbright = tag.getBoolean("fullbright");

        List<HologramGroup> groups = new ArrayList<>();
        List<HologramLayer> layers = new ArrayList<>();
        boolean hasBase = !block.isEmpty() && !"minecraft:air".equals(block);

        if (legacyParts.isEmpty()) {
            // Simple single-block legacy hologram: migrate all transform/anim/FX cleanly onto Layer 0
            if (!hasBase)
                return null;
            layers.add(new HologramLayer(HologramLayer.Kind.BLOCK, block, props, beData, "", true,
                    0.0F, 0.0F, 0.0F, legacyYaw, legacyPitch, legacyRoll, legacyScale,
                    legacySpin, legacySpinAxis, legacyHover, legacyHoverPeriod, legacyFullbright,
                    effects, 10.0F, 0.01F));
            return new HologramSpec(id, pos, ox, oy, oz, 0.0F, 0.0F, 0.0F, 1.0F,
                    enabled, renderDist, owner, ownerName, appearRadius, appearSeconds, appearStyle,
                    groups, layers);
        }

        // Legacy multi-part: put linked anim/FX into Group 1 so everything keeps moving together
        String grpId = "";
        boolean needsGroup = legacySpin != 0.0F || legacyHover != 0.0F || legacyFullbright || !effects.isEmpty()
                || legacyYaw != 0.0F || legacyPitch != 0.0F || legacyRoll != 0.0F;
        if (needsGroup) {
            grpId = "g1";
            groups.add(new HologramGroup(grpId, "Group 1", true,
                    0.0F, 0.0F, 0.0F, legacyYaw, legacyPitch, legacyRoll, 1.0F,
                    legacySpin, legacySpinAxis, legacyHover, legacyHoverPeriod, legacyFullbright, effects));
        }

        if (hasBase) {
            layers.add(new HologramLayer(HologramLayer.Kind.BLOCK, block, props, beData, grpId, true,
                    0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, legacyScale,
                    0.0F, AXIS_Y, 0.0F, 4.0F, false, List.of(), 10.0F, 0.01F));
        }

        float partScaleMult = hasBase ? 1.0F : legacyScale;
        for (int i = 0; i < legacyParts.size() && layers.size() < HologramLayer.MAX_LAYERS; i++) {
            CompoundTag pt = legacyParts.getCompound(i);
            HologramLayer.Kind kind;
            try {
                kind = HologramLayer.Kind.valueOf(pt.getString("kind"));
            } catch (IllegalArgumentException e) {
                continue;
            }
            String pid = pt.getString("id");
            if (pid.isEmpty())
                continue;
            Map<String, String> pProps = new LinkedHashMap<>();
            CompoundTag rawP = pt.getCompound("props");
            for (String k : rawP.getAllKeys())
                pProps.put(k, rawP.getString(k));
            float pScale = (pt.contains("scale") ? pt.getFloat("scale") : 1.0F) * partScaleMult;
            layers.add(new HologramLayer(kind, pid, pProps, new CompoundTag(), grpId, true,
                    pt.getFloat("dx"), pt.getFloat("dy"), pt.getFloat("dz"),
                    pt.getFloat("yaw"), 0.0F, 0.0F, pScale,
                    0.0F, AXIS_Y, 0.0F, 4.0F, false, List.of(), 10.0F, 0.01F));
        }

        if (layers.isEmpty())
            return null;

        return new HologramSpec(id, pos, ox, oy, oz, 0.0F, 0.0F, 0.0F, 1.0F,
                enabled, renderDist, owner, ownerName, appearRadius, appearSeconds, appearStyle,
                groups, layers);
    }

    public static boolean looksValid(Tag tag) {
        return tag instanceof CompoundTag compound && !compound.getString("id").isEmpty()
                && (!compound.getList("layers", Tag.TAG_COMPOUND).isEmpty()
                || !compound.getString("block").isEmpty()
                || !compound.getList("parts", Tag.TAG_COMPOUND).isEmpty());
    }
}
