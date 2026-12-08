package dev.watdafawx.foxstweaks.hologram;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Skybox settings are ordinary layer props so they travel with holograms and their previews. */
public final class HologramSkybox {
    public static final int MAX_OPENING = 1024;
    public static final String PANORAMA = "skyasset", END_PANORAMA = "skyendasset";
    public static final List<String> PANORAMAS = List.of(PANORAMA, END_PANORAMA);

    public record Slider(String key, String label, float initial, float min, float max, float step, String tooltip) {
        public float read(Map<String, String> props) {
            try {
                float value = Float.parseFloat(props.getOrDefault(key, Float.toString(initial)));
                return Float.isFinite(value) ? Math.clamp(value, min, max) : initial;
            } catch (NumberFormatException e) {
                return initial;
            }
        }
    }

    public static final Slider WIDTH = new Slider("skywidth", "Width", 6, 0.5F, MAX_OPENING, 0.25F, "Opening width in blocks.");
    public static final Slider HEIGHT = new Slider("skyheight", "Height", 4, 0.5F, MAX_OPENING, 0.25F, "Opening height in blocks.");
    public static final Slider DIAMETER = new Slider("skywidth", "Diameter", 6, 0.5F, 32, 0.25F, "Dome diameter in blocks.");
    public static final Slider OPACITY = new Slider("skyopacity", "Opacity", 1, 0, 1, 0.05F, "How strongly the sky replaces the background.");
    public static final Slider FEATHER = new Slider("skyfeather", "Edge fade", 0.2F, 0, 1, 0.02F, "Softens the opening edge or the transition as you leave a dome.");
    public static final Slider CLOUDS = new Slider("skyclouds", "Edge clouds", 0.55F, 0, 1, 0.05F, "Cloud coverage around the edge.");
    public static final Slider DRIFT = new Slider("skydrift", "Cloud drift", 0.25F, 0, 2, 0.05F, "How fast the clouds drift.");
    public static final Slider YAW = new Slider("skyyaw", "Sky rotation", 0, 0, 360, 5, "Turns the panorama without rotating the opening.");
    public static final Slider TIME = new Slider("skytime", "Local time", 6000, 0, 23999, 100, "Frozen sky time in Minecraft ticks.");
    public static final Slider START = new Slider("skystart", "Start time", 6000, 0, 23999, 100, "Minecraft ticks. 6000 is noon, 12000 is sunset and 18000 is midnight.");
    public static final Slider END = new Slider("skyend", "End time", 18000, 0, 23999, 100, "Minecraft ticks. A lower end time wraps through midnight.");
    public static final Slider PERIOD = new Slider("skyperiod", "Loop seconds", 60, 1, 300, 1, "Time for a full there-and-back loop.");

    public static float radius(HologramLayer layer) {
        return "dome".equals(layer.id()) ? DIAMETER.read(layer.props()) * 0.5F
                : (float) Math.hypot(WIDTH.read(layer.props()), HEIGHT.read(layer.props())) * 0.5F;
    }

    public static HologramLayer fitOpening(HologramSpec spec, HologramLayer layer, BlockHitResult a, BlockHitResult b) {
        Direction face = a.getDirection();
        Vec3 normal = Vec3.atLowerCornerOf(face.getNormal());
        Vec3 first = Vec3.atCenterOf(a.getBlockPos());
        Vec3 rawSecond = Vec3.atCenterOf(b.getBlockPos());
        // Project corner 2 onto corner 1's plane so stepped arches, walls or side faces still fit cleanly.
        double alongNormal = rawSecond.subtract(first).dot(normal);
        Vec3 second = rawSecond.subtract(normal.scale(alongNormal));
        Vec3 delta = second.subtract(first);
        float yaw = switch (face) {
            case EAST -> 90;
            case WEST -> -90;
            case NORTH -> 180;
            default -> 0;
        };
        float pitch = face == Direction.UP ? -90 : face == Direction.DOWN ? 90 : 0;
        Matrix4f worldRotation = new Matrix4f().rotationYXZ((float) Math.toRadians(yaw), (float) Math.toRadians(pitch), 0);
        Vector3f span = new Matrix4f(worldRotation).invert().transformDirection(new Vector3f((float) delta.x, (float) delta.y, (float) delta.z));
        float width = (Math.abs(span.x) + 1) / (spec.scale() * layer.scale() * layer.stretchX());
        float height = (Math.abs(span.y) + 1) / (spec.scale() * layer.scale() * layer.stretchY());
        if (width > MAX_OPENING || height > MAX_OPENING || width < 0.5F || height < 0.5F)
            return null;
        Matrix4f parentInverse = spec.rootMatrix().invert();
        Matrix4f rotation = new Matrix4f(parentInverse).setTranslation(0, 0, 0).scale(spec.scale()).mul(worldRotation);
        double horizontal = Math.hypot(rotation.m20(), rotation.m22());
        float localPitch = (float) Math.toDegrees(Math.atan2(-rotation.m21(), horizontal));
        float localYaw = (float) Math.toDegrees(horizontal < 0.00001
                ? Math.atan2(-rotation.m02(), rotation.m00()) : Math.atan2(rotation.m20(), rotation.m22()));
        float localRoll = horizontal < 0.00001 ? 0 : (float) Math.toDegrees(Math.atan2(rotation.m01(), rotation.m11()));
        Vec3 midpoint = first.add(second).scale(0.5).add(normal.scale(0.54));
        Vector3f center = parentInverse.transformPosition(new Vector3f((float) midpoint.x, (float) midpoint.y, (float) midpoint.z));
        center.sub(rotation.transformDirection(new Vector3f(0, 0.5F * layer.scale() * layer.stretchY(), 0)));
        float limit = MAX_OPENING;
        if (Math.abs(center.x) > limit || Math.abs(center.y) > limit || Math.abs(center.z) > limit)
            return null;
        var props = new HashMap<>(layer.props());
        props.put(WIDTH.key(), Float.toString(width));
        props.put(HEIGHT.key(), Float.toString(height));
        props.put(HologramLens.SHAPE, "square");
        props.remove(HologramSkyMask.KEY);
        return layer.withRotation(localYaw, localPitch, localRoll).withOffset(center.x, center.y, center.z).withProps(props);
    }

    /** World-space plane and half-extents of an Opening layer. */
    public record Plane(Vector3f center, Vector3f normal, Vector3f right, Vector3f up,
                        float halfW, float halfH, float scaleX, float scaleY) {
        public static Plane of(HologramSpec spec, HologramLayer layer) {
            Matrix4f m = spec.rootMatrix().mul(HologramSpec.layerMatrix(layer));
            Vector3f center = m.transformPosition(new Vector3f(0, 0.5F, 0));
            Vector3f normal = m.transformDirection(new Vector3f(0, 0, 1)).normalize();
            Vector3f right = m.transformDirection(new Vector3f(1, 0, 0)).normalize();
            right.fma(-normal.dot(right), normal).normalize();
            Vector3f up = normal.cross(right, new Vector3f()).normalize();
            float sx = spec.scale() * layer.scale() * layer.stretchX();
            float sy = spec.scale() * layer.scale() * layer.stretchY();
            float halfW = WIDTH.read(layer.props()) * sx * 0.5F;
            float halfH = HEIGHT.read(layer.props()) * sy * 0.5F;
            return new Plane(center, normal, right, up, halfW, halfH, sx, sy);
        }
    }

    public record Expanded(HologramLayer layer, BitSet mask) {
    }

    /**
     * Expands an Opening's plane so a world-brush stroke at {@code (wx, wy)} with radius {@code brushR} fits inside it,
     * remapping the existing 64x64 mask so already-painted regions stay in the same world position.
     * Returns {@code null} if no expansion is needed or if expansion would exceed opening limits.
     */
    public static Expanded expandOpening(HologramSpec spec, HologramLayer layer, BitSet oldMask,
                                         float wx, float wy, float brushR) {
        Plane p = Plane.of(spec, layer);
        if (wx - brushR >= -p.halfW && wx + brushR <= p.halfW
                && wy - brushR >= -p.halfH && wy + brushR <= p.halfH)
            return null;
        float pad = Math.max(4.0F, brushR * 2.0F);
        float minX = wx - brushR < -p.halfW ? Math.min(-p.halfW, wx - brushR - pad) : -p.halfW;
        float maxX = wx + brushR > p.halfW ? Math.max(p.halfW, wx + brushR + pad) : p.halfW;
        float minY = wy - brushR < -p.halfH ? Math.min(-p.halfH, wy - brushR - pad) : -p.halfH;
        float maxY = wy + brushR > p.halfH ? Math.max(p.halfH, wy + brushR + pad) : p.halfH;
        float maxSpanX = MAX_OPENING * p.scaleX;
        float maxSpanY = MAX_OPENING * p.scaleY;
        if (maxX - minX > maxSpanX) {
            if (wx < 0) minX = maxX - maxSpanX;
            else maxX = minX + maxSpanX;
        }
        if (maxY - minY > maxSpanY) {
            if (wy < 0) minY = maxY - maxSpanY;
            else maxY = minY + maxSpanY;
        }
        float newPropW = Math.clamp((maxX - minX) / p.scaleX, WIDTH.min(), WIDTH.max());
        float newPropH = Math.clamp((maxY - minY) / p.scaleY, HEIGHT.min(), HEIGHT.max());
        float shiftX = (minX + maxX) * 0.5F;
        float shiftY = (minY + maxY) * 0.5F;
        Vector3f deltaW = new Vector3f(p.right).mul(shiftX).fma(shiftY, p.up);
        Vector3f dLocal = spec.rootMatrix().invert().transformDirection(deltaW);
        float nx = layer.offsetX() + dLocal.x;
        float ny = layer.offsetY() + dLocal.y;
        float nz = layer.offsetZ() + dLocal.z;
        if (Math.abs(nx) > MAX_OPENING || Math.abs(ny) > MAX_OPENING || Math.abs(nz) > MAX_OPENING)
            return null;
        int size = HologramSkyMask.SIZE;
        BitSet nextMask = new BitSet(size * size);
        for (int row = 0; row < size; row++) {
            float cellWy = maxY - ((row + 0.5F) / size) * (maxY - minY);
            float oldV = 0.5F - cellWy / (2.0F * p.halfH);
            if (oldV < 0.0F || oldV >= 1.0F)
                continue;
            int oldRow = (int) (oldV * size);
            for (int col = 0; col < size; col++) {
                float cellWx = minX + ((col + 0.5F) / size) * (maxX - minX);
                float oldU = cellWx / (2.0F * p.halfW) + 0.5F;
                if (oldU < 0.0F || oldU >= 1.0F)
                    continue;
                int oldCol = (int) (oldU * size);
                if (oldMask.get(oldRow * size + oldCol))
                    nextMask.set(row * size + col);
            }
        }
        var props = new HashMap<>(layer.props());
        props.put(WIDTH.key(), Float.toString(newPropW));
        props.put(HEIGHT.key(), Float.toString(newPropH));
        props.put(HologramSkyMask.KEY, HologramSkyMask.encode(nextMask));
        return new Expanded(layer.withOffset(nx, ny, nz).withProps(props), nextMask);
    }

    private HologramSkybox() {
    }
}
