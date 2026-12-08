package dev.watdafawx.foxstweaks.hologram;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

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
        Vec3 second = Vec3.atCenterOf(b.getBlockPos());
        Vec3 delta = second.subtract(first);
        if (face != b.getDirection() || delta.dot(normal) != 0)
            return null;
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
        return layer.withRotation(localYaw, localPitch, localRoll).withOffset(center.x, center.y, center.z).withProps(props);
    }

    private HologramSkybox() {
    }
}
