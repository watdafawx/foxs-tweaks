package dev.watdafawx.foxstweaks.client;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/**
 * Detached client-side studio camera active while {@link HologramCreatorScreen} is open.
 *
 * <p>Lets the player fly freely around the hologram (WASD + Space/E up, Shift/Q down, scroll to dolly,
 * right-drag to look, middle-drag to pan) without moving their actual body or breaking server
 * reach/survival limits.
 */
public final class HologramCamera {
    private static final double MAX_RADIUS = 32.0;
    private static final double FLY_SPEED = 7.0; // blocks per second

    private static boolean active;
    private static Vec3 anchor = Vec3.ZERO;
    private static Vec3 pos = Vec3.ZERO;
    private static float yaw;
    private static float pitch;
    private static long lastFrameNanos;
    private static boolean movementBlocked;
    private static boolean gizmoHover;
    /** Shift went down while a drag, panel or handle owned it: it stays theirs until released. */
    private static boolean shiftClaimed;
    /** Space plays/pauses the timeline while its strip is open, so it does not also lift the camera. */
    private static boolean spaceIsShortcut;

    public static void setSpaceIsShortcut(boolean shortcut) {
        spaceIsShortcut = shortcut;
    }

    private HologramCamera() {
    }

    public static void begin(Vec3 hologramCenter, float size) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null)
            return;
        lastFrameNanos = System.nanoTime();
        active = true;
        movementBlocked = false;
        gizmoHover = false;
        shiftClaimed = false;
        frame(hologramCenter, size);
    }

    /**
     * Puts the camera a comfortable distance from the hologram, on the player's side of it, a little above and
     * looking at it. Starting inside the player's head means the first thing every edit session needs is a
     * walk backwards.
     */
    public static void frame(Vec3 center, float size) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null)
            return;
        anchor = center;

        double dist = Mth.clamp(2.6 + 2.0 * Math.max(1.0F, size), 3.5, 14.0);
        Vec3 away = mc.player.getEyePosition().subtract(center);
        away = new Vec3(away.x, 0.0, away.z);
        if (away.lengthSqr() < 0.25) {
            Vec3 look = mc.player.getViewVector(1.0F);
            away = new Vec3(-look.x, 0.0, -look.z);
        }
        if (away.lengthSqr() < 1.0E-4)
            away = new Vec3(0.0, 0.0, 1.0);
        away = away.normalize();

        pos = clearSpot(mc, center, away, dist);
        Vec3 d = center.subtract(pos);
        if (d.lengthSqr() < 1.0E-6)
            d = mc.player.getViewVector(1.0F);
        d = d.normalize();
        pitch = (float) Math.toDegrees(-Math.asin(d.y));
        yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
    }

    /** Closest the camera may be pulled in toward the hologram before a direction counts as blocked. */
    private static final double MIN_DIST = 1.5;
    /** Kept between the camera and a wall it was pulled in front of. */
    private static final double WALL_GAP = 0.3;
    /** Half size of the box that must be free of collision around the camera. */
    private static final double CLEAR = 0.2;

    /**
     * Where to start the camera: the preferred spot when it is open air with a clear line to the hologram,
     * else the best of a fan of other directions and heights (pulled in in front of whatever blocks the line),
     * else the player's own eye. Without this a sign on a wall or under a roof put the camera inside blocks.
     */
    static Vec3 clearSpot(Minecraft mc, Vec3 center, Vec3 away, double dist) {
        var level = mc.level;
        if (level == null)
            return center.add(away.scale(dist)).add(0.0, dist * 0.28, 0.0);

        Vec3 origin = clearOrigin(level, center, mc.player.getEyePosition());
        AABB playerBox = mc.player.getBoundingBox().inflate(CLEAR);

        Vec3 best = null;
        double bestReach = MIN_DIST;
        int[] angles = {0, 45, -45, 90, -90, 135, -135, 180};
        double[] lifts = {0.28, 0.0, 0.6};
        for (double lift : lifts) {
            for (int angle : angles) {
                double r = Math.toRadians(angle);
                Vec3 dir = new Vec3(away.x * Math.cos(r) - away.z * Math.sin(r), 0.0,
                        away.x * Math.sin(r) + away.z * Math.cos(r)).add(0.0, lift, 0.0).normalize();
                double full = dist * Math.sqrt(1.0 + lift * lift);
                Vec3 target = origin.add(dir.scale(full));
                var hit = level.clip(new ClipContext(origin, target, ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE, mc.player));
                double reach = hit.getType() == HitResult.Type.MISS ? full
                        : hit.getLocation().distanceTo(origin) - WALL_GAP;
                if (reach < MIN_DIST)
                    continue;
                Vec3 spot = origin.add(dir.scale(reach));
                if (playerBox.contains(spot)) {
                    double pulled = reach - 0.9;
                    if (pulled < MIN_DIST)
                        continue;
                    Vec3 alt = origin.add(dir.scale(pulled));
                    if (playerBox.contains(alt) || !level.noCollision(new AABB(alt, alt).inflate(CLEAR)))
                        continue;
                    spot = alt;
                    reach = pulled;
                } else if (!level.noCollision(new AABB(spot, spot).inflate(CLEAR))) {
                    continue;
                }
                if (reach >= full - 1.0E-3)
                    return spot;
                if (reach > bestReach + 0.5) {
                    best = spot;
                    bestReach = reach;
                }
            }
        }
        return best != null ? best : mc.player.getEyePosition();
    }

    /**
     * If the hologram's center sits inside a solid block (e.g. a large scaled effect lowered into a floor or wall),
     * step out toward the player's eye until open air so the fan of sightlines does not clip at distance zero.
     */
    private static Vec3 clearOrigin(net.minecraft.world.level.Level level, Vec3 center, Vec3 eye) {
        if (level.noCollision(new AABB(center, center).inflate(0.05)))
            return center;
        Vec3 toEye = eye.subtract(center);
        double len = toEye.length();
        if (len > 1.0E-3) {
            Vec3 stepDir = toEye.scale(1.0 / len);
            double max = Math.min(len, 4.0);
            for (double d = 0.25; d <= max; d += 0.25) {
                Vec3 p = center.add(stepDir.scale(d));
                if (level.noCollision(new AABB(p, p).inflate(0.05)))
                    return p;
            }
        }
        for (double dy = 0.25; dy <= 3.0; dy += 0.25) {
            Vec3 p = center.add(0.0, dy, 0.0);
            if (level.noCollision(new AABB(p, p).inflate(0.05)))
                return p;
        }
        return center;
    }

    public static void resetToPlayer() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null)
            return;
        pos = mc.player.getEyePosition();
        yaw = mc.player.getYRot();
        pitch = mc.player.getXRot();
    }

    public static void end() {
        active = false;
        lastFrameNanos = 0L;
    }

    public static void setAnchor(Vec3 hologramCenter) {
        anchor = hologramCenter;
    }

    public static void setMovementBlocked(boolean blocked) {
        movementBlocked = blocked;
    }

    /** True while the cursor is over a gizmo handle: Shift then means fine step, not camera down. */
    public static void setGizmoHover(boolean hover) {
        gizmoHover = hover;
    }

    public static boolean isActive() {
        if (!active)
            return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !HologramEditorScale.isEditor(mc.screen)) {
            active = false;
            return false;
        }
        return !HologramClient.previewAnchored();
    }

    public static Vec3 pos() {
        return pos;
    }

    public static float yaw() {
        return yaw;
    }

    public static float pitch() {
        return pitch;
    }

    public static Vec3 forward() {
        float yawRad = (float) Math.toRadians(yaw);
        float pitchRad = (float) Math.toRadians(pitch);
        double cosPitch = Math.cos(pitchRad);
        return new Vec3(
                -Math.sin(yawRad) * cosPitch,
                -Math.sin(pitchRad),
                Math.cos(yawRad) * cosPitch).normalize();
    }

    public static Vec3 right() {
        float yawRad = (float) Math.toRadians(yaw);
        return new Vec3(-Math.cos(yawRad), 0.0, -Math.sin(yawRad)).normalize();
    }

    public static Vec3 up() {
        return right().cross(forward()).normalize();
    }

    public static void turn(double deltaX, double deltaY) {
        yaw = Mth.wrapDegrees(yaw + (float) (deltaX * 0.45));
        pitch = Mth.clamp(pitch + (float) (deltaY * 0.45), -89.0F, 89.0F);
    }

    public static void dolly(double amount) {
        moveBy(forward().scale(amount));
    }

    public static void pan(double deltaX, double deltaY) {
        double scale = 0.02;
        Vec3 delta = right().scale(-deltaX * scale).add(up().scale(deltaY * scale));
        moveBy(delta);
    }

    /** Called every frame from {@code Camera#setup} to integrate held WASD / Space / Shift smoothly. */
    public static void tickFrame() {
        long now = System.nanoTime();
        double dt = lastFrameNanos == 0L ? 0.0 : Math.min(0.1, (now - lastFrameNanos) * 1.0E-9);
        lastFrameNanos = now;
        Minecraft mc = Minecraft.getInstance();
        Window window = mc.getWindow();
        // Shift is both "camera down" and the fine-step key for gizmo drags, sliders and numbers. Whoever sees
        // it first keeps it until it is released: down over a handle, a panel or during a drag = fine step, so
        // letting go of the gizmo with Shift still held (or moving off a panel) never sinks the camera.
        if (window != null) {
            long h = window.getWindow();
            boolean shiftDown = GLFW.glfwGetKey(h, GLFW.GLFW_KEY_LEFT_SHIFT) == GLFW.GLFW_PRESS
                    || GLFW.glfwGetKey(h, GLFW.GLFW_KEY_RIGHT_SHIFT) == GLFW.GLFW_PRESS;
            if (!shiftDown)
                shiftClaimed = false;
            else if (movementBlocked || gizmoHover)
                shiftClaimed = true;
        }
        if (dt <= 0.0 || movementBlocked)
            return;

        // Only the two editors fly the camera: typing in the chat that opens over them must not, nor the picker
        // or audio screens. The Creator is the default editor, so leaving it out took WASD away from most users.
        if (window == null || !(mc.screen instanceof HologramCreatorScreen))
            return;
        long handle = window.getWindow();
        // Ctrl+S / Ctrl+D / Ctrl+Z are editor shortcuts: holding Ctrl must not fly the camera at the same time.
        if (GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_LEFT_CONTROL) == GLFW.GLFW_PRESS
                || GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_RIGHT_CONTROL) == GLFW.GLFW_PRESS)
            return;

        double fwd = 0.0;
        double strafe = 0.0;
        double vert = 0.0;
        if (GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_W) == GLFW.GLFW_PRESS)
            fwd += 1.0;
        if (GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_S) == GLFW.GLFW_PRESS)
            fwd -= 1.0;
        if (GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_D) == GLFW.GLFW_PRESS)
            strafe += 1.0;
        if (GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_A) == GLFW.GLFW_PRESS)
            strafe -= 1.0;
        if ((!spaceIsShortcut && GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_SPACE) == GLFW.GLFW_PRESS)
                || GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_E) == GLFW.GLFW_PRESS)
            vert += 1.0;
        // Shift = down, unless a drag, panel or gizmo handle claimed it (see above). Ctrl is out (editor shortcuts).
        if ((!shiftClaimed && !gizmoHover && GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_LEFT_SHIFT) == GLFW.GLFW_PRESS)
                || GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_Q) == GLFW.GLFW_PRESS)
            vert -= 1.0;

        if (fwd == 0.0 && strafe == 0.0 && vert == 0.0)
            return;

        Vec3 dir = forward().scale(fwd).add(right().scale(strafe)).add(0.0, vert, 0.0);
        if (dir.lengthSqr() > 1.0E-6) {
            double speed = GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_LEFT_ALT) == GLFW.GLFW_PRESS
                    ? FLY_SPEED * 2.0 : FLY_SPEED; // Alt = fast (Ctrl belongs to the shortcuts)
            moveBy(dir.normalize().scale(speed * dt));
        }
    }

    private static void moveBy(Vec3 delta) {
        Vec3 next = pos.add(delta);
        Vec3 offset = next.subtract(anchor);
        if (offset.lengthSqr() > MAX_RADIUS * MAX_RADIUS)
            next = anchor.add(offset.normalize().scale(MAX_RADIUS));
        pos = next;
    }
}
