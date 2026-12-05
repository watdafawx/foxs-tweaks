package dev.watdafawx.foxstweaks.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector2d;
import org.joml.Vector4f;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 3D viewport transform gizmo for {@link HologramScreen}: Move (X/Y/Z arrows + center), Rotate
 * (X/Y/Z rings) and Scale (axis + center handles), projected from the last level render's view and
 * projection matrices.
 *
 * <p>Pure 2D overlay math over {@link HologramRenderer}'s captured camera matrices, so it works
 * cleanly with shaders and needs no extra world render pass.
 */
final class HologramGizmo {

    enum Mode {
        MOVE("Move"),
        ROTATE("Rotate"),
        SCALE("Scale"),
        OFF("Off");

        final String label;

        Mode(String label) {
            this.label = label;
        }
    }

    private record Segment(double x1, double y1, double x2, double y2, int axis) {
    }

    private static final int[] AXIS_COLORS = {
            0xFFFF5566, // X - red
            0xFF66E877, // Y - green
            0xFF5599FF  // Z - blue
    };
    private static final int HOT_COLOR = 0xFFFFEC9B;
    private static final String[] AXIS_LABELS = { "X", "Y", "Z" };

    /**
     * Where the handles must not be drawn or grabbed: under a panel, the bar, the dock or outside the part of the
     * screen the world shows through. The Creator supplies it; the full editor has none.
     */
    @FunctionalInterface
    interface Clip {
        boolean covers(double x, double y);
    }

    /** Dev checks only: ignore the clip, to prove the checks can fail without it. */
    static boolean devClipOff;

    @Nullable
    private Clip clip;
    private Mode mode = Mode.MOVE;
    private int dragAxisIndex = -1;
    private int hoverAxisIndex = -1;
    private final List<Segment> segments = new ArrayList<>();
    /** Screen boxes of the tip squares and their axis letters, last render; x, y, w, h each. */
    private final List<int[]> tipBoxes = new ArrayList<>();

    /**
     * True when the screen rectangle, grown by {@code pad}, touches any handle line, ring, tip or axis letter drawn
     * by the last render. The readout label uses it to find a spot that hides nothing you might want to grab.
     */
    boolean overlapsHandles(int x, int y, int w, int h, int pad) {
        double x0 = x - pad, y0 = y - pad, x1 = x + w + pad, y1 = y + h + pad;
        for (Segment s : this.segments)
            if (segmentHitsRect(s.x1, s.y1, s.x2, s.y2, x0, y0, x1, y1))
                return true;
        for (int[] b : this.tipBoxes)
            if (b[0] < x1 && b[0] + b[2] > x0 && b[1] < y1 && b[1] + b[3] > y0)
                return true;
        return false;
    }

    /** Screen bounds of everything the last render drew (x0, y0, x1, y1), or null when nothing was drawn. */
    @Nullable
    int[] handleBounds() {
        if (this.segments.isEmpty())
            return null;
        double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
        for (Segment s : this.segments) {
            x0 = Math.min(x0, Math.min(s.x1, s.x2));
            y0 = Math.min(y0, Math.min(s.y1, s.y2));
            x1 = Math.max(x1, Math.max(s.x1, s.x2));
            y1 = Math.max(y1, Math.max(s.y1, s.y2));
        }
        for (int[] b : this.tipBoxes) {
            x0 = Math.min(x0, b[0]);
            y0 = Math.min(y0, b[1]);
            x1 = Math.max(x1, b[0] + b[2]);
            y1 = Math.max(y1, b[1] + b[3]);
        }
        return new int[] { (int) Math.floor(x0), (int) Math.floor(y0), (int) Math.ceil(x1), (int) Math.ceil(y1) };
    }

    private static boolean segmentHitsRect(double ax, double ay, double bx, double by,
                                           double x0, double y0, double x1, double y1) {
        // Lines are drawn 3 px thick; sample along the segment at 1 px, the same way drawLine walks it.
        int steps = (int) Math.min(600.0, Math.max(Math.abs(bx - ax), Math.abs(by - ay)));
        for (int i = 0; i <= steps; i++) {
            double t = steps == 0 ? 0.0 : (double) i / steps;
            double px = ax + (bx - ax) * t, py = ay + (by - ay) * t;
            if (px + 2 > x0 && px - 1 < x1 && py + 2 > y0 && py - 1 < y1)
                return true;
        }
        return false;
    }

    private double initialMouseX;
    private double initialMouseY;
    private double initialParam;
    private Vec3 dragOrigin = Vec3.ZERO;
    private Vec3 dragAxis = Vec3.ZERO;
    private Vec3 initialPlane = Vec3.ZERO;
    private double lastAngle;
    private double angleSum;

    private float startOffsetX, startOffsetY, startOffsetZ;
    private float startYaw, startPitch, startRoll;
    private float startScale;

    void setClip(@Nullable Clip clip) {
        this.clip = clip;
    }

    private boolean covered(double x, double y) {
        return !devClipOff && this.clip != null && this.clip.covers(x, y);
    }

    /** True when the pivot is on screen and no panel covers it, i.e. its handles can be seen and grabbed. */
    boolean pivotShown(Vec3 center, int screenW, int screenH) {
        Vector2d c = project(center, screenW, screenH);
        return c != null && c.x >= 0 && c.y >= 0 && c.x < screenW && c.y < screenH && !covered(c.x, c.y);
    }

    Mode mode() {
        return this.mode;
    }

    void setMode(Mode mode) {
        this.mode = mode;
        this.dragAxisIndex = -1;
        this.hoverAxisIndex = -1;
    }

    /** True when the mouse was over a handle the last time the handles were drawn (a click would grab it). */
    boolean hovering() {
        return this.hoverAxisIndex >= 0;
    }

    /** Forget the hover: the handles are not drawn (locked part, mode off), so nothing is grabbable. */
    void clearHover() {
        this.hoverAxisIndex = -1;
    }

    /** The pivot on screen, or null when it is behind the camera. */
    @Nullable
    int[] pivotScreen(Vec3 center, int screenW, int screenH) {
        Vector2d c = project(center, screenW, screenH);
        return c == null ? null : new int[] { (int) c.x, (int) c.y };
    }

    /** Unit direction of the view ray through a screen point (origin: {@link HologramRenderer#lastCamera()}). */
    static Vec3 pickDirection(double mouseX, double mouseY, int screenW, int screenH) {
        return ray(mouseX, mouseY, screenW, screenH);
    }

    // What the drag has done so far, for the number readout near the pivot.
    private float curOffsetX, curOffsetY, curOffsetZ;
    private double curAngle;
    private float curScale = 1.0F;

    /** One short line for the drag in progress: Move "+1.25, 0, -0.5" (blocks), Turn "15°", Size "x1.50"; null when idle. */
    @Nullable
    String readout() {
        if (this.dragAxisIndex < 0)
            return null;
        return switch (this.mode) {
            case MOVE -> signed(this.curOffsetX - this.startOffsetX) + ", " + signed(this.curOffsetY - this.startOffsetY)
                    + ", " + signed(this.curOffsetZ - this.startOffsetZ);
            case ROTATE -> angle(this.curAngle) + "°";
            case SCALE -> "×" + String.format(java.util.Locale.ROOT, "%.2f",
                    this.startScale > 1.0E-4F ? this.curScale / this.startScale : 1.0F);
            case OFF -> null;
        };
    }

    private static String signed(float v) {
        double r = Math.round(v * 100.0) / 100.0;
        if (r == 0.0)
            return "0";
        String t = String.format(java.util.Locale.ROOT, "%.2f", r);
        if (t.indexOf('.') >= 0)
            t = t.replaceAll("0+$", "").replaceAll("[.]$", "");
        return r > 0.0 ? "+" + t : t;
    }

    private static String angle(double v) {
        double r = Math.round(v * 10.0) / 10.0;
        if (r == Math.rint(r))
            return Long.toString((long) r);
        return String.format(java.util.Locale.ROOT, "%.1f", r);
    }

    boolean isDragging() {
        return this.dragAxisIndex >= 0;
    }

    void cancelDrag() {
        this.dragAxisIndex = -1;
    }

    private double handleLength(float scale) {
        return this.mode == Mode.SCALE ? Math.max(0.75, 0.65 * scale) : Math.max(0.9, 0.75 * scale);
    }

    /**
     * Dev checks only: where a handle is on screen. Axis 0..2 at {@code v} = a fraction of the handle's length (Move,
     * Scale) or an angle in degrees round the ring (Rotate); axis 3 is the centre handle. Null when behind the camera.
     */
    @Nullable
    double[] devPoint(int axis, double v, Vec3 center, float scale, int screenW, int screenH) {
        double len = handleLength(scale);
        Vec3 p;
        if (axis >= 3)
            p = center;
        else if (this.mode == Mode.ROTATE) {
            double a = Math.toRadians(v);
            p = center.add(axisVec((axis + 1) % 3).scale(Math.cos(a) * len)).add(axisVec((axis + 2) % 3).scale(Math.sin(a) * len));
        } else
            p = center.add(axisVec(axis).scale(len * v));
        Vector2d s = project(p, screenW, screenH);
        return s == null ? null : new double[] { s.x, s.y };
    }

    private static Vec3 axisVec(int axis) {
        return switch (axis) {
            case 0 -> new Vec3(1.0, 0.0, 0.0);
            case 1 -> new Vec3(0.0, 1.0, 0.0);
            default -> new Vec3(0.0, 0.0, 1.0);
        };
    }

    @Nullable
    private static Vector2d project(Vec3 worldPos, int screenW, int screenH) {
        Vec3 rel = worldPos.subtract(HologramRenderer.lastCamera());
        Vector4f v = new Vector4f((float) rel.x, (float) rel.y, (float) rel.z, 1.0F);
        Matrix4f vp = new Matrix4f(HologramRenderer.lastProjection()).mul(HologramRenderer.lastView());
        vp.transform(v);
        if (v.w <= 0.001F)
            return null;
        double sx = (v.x / v.w * 0.5 + 0.5) * screenW;
        double sy = (0.5 - v.y / v.w * 0.5) * screenH;
        return new Vector2d(sx, sy);
    }

    private static Vec3 ray(double mouseX, double mouseY, int screenW, int screenH) {
        Matrix4f inv = new Matrix4f(HologramRenderer.lastProjection()).mul(HologramRenderer.lastView()).invert();
        float ndcX = (float) (2.0 * mouseX / Math.max(1, screenW) - 1.0);
        float ndcY = (float) (1.0 - 2.0 * mouseY / Math.max(1, screenH));
        Vector4f v = inv.transform(new Vector4f(ndcX, ndcY, 1.0F, 1.0F));
        return new Vec3(v.x / v.w, v.y / v.w, v.z / v.w).normalize();
    }

    @Nullable
    private static Vec3 intersectPlane(double mouseX, double mouseY, int screenW, int screenH,
                                       Vec3 planeOrigin, Vec3 planeNormal) {
        Vec3 cam = HologramRenderer.lastCamera();
        Vec3 dir = ray(mouseX, mouseY, screenW, screenH);
        double denom = dir.dot(planeNormal);
        if (Math.abs(denom) < 1.0E-5)
            return null;
        double t = planeOrigin.subtract(cam).dot(planeNormal) / denom;
        if (t <= 0.0)
            return null;
        return cam.add(dir.scale(t));
    }

    private double axisParameter(double mouseX, double mouseY, int screenW, int screenH) {
        Vec3 cam = HologramRenderer.lastCamera();
        Vec3 r = ray(mouseX, mouseY, screenW, screenH);
        Vec3 w0 = this.dragOrigin.subtract(cam);
        double a = this.dragAxis.dot(this.dragAxis);
        double b = this.dragAxis.dot(r);
        double c = r.dot(r);
        double d = this.dragAxis.dot(w0);
        double e = r.dot(w0);
        double denom = a * c - b * b;
        if (Math.abs(denom) < 1.0E-6)
            return 0.0;
        return (b * e - c * d) / denom;
    }

    private void addSegment(Vec3 a, Vec3 b, int axis, int screenW, int screenH) {
        Vector2d pa = project(a, screenW, screenH);
        Vector2d pb = project(b, screenW, screenH);
        if (pa != null && pb != null)
            this.segments.add(new Segment(pa.x, pa.y, pb.x, pb.y, axis));
    }

    private void buildGeometry(Vec3 center, float scale, int screenW, int screenH) {
        this.segments.clear();
        if (this.mode == Mode.OFF)
            return;

        double len = handleLength(scale);
        if (this.mode == Mode.ROTATE) {
            int steps = 28;
            for (int axis = 0; axis < 3; axis++) {
                Vec3 u = axisVec((axis + 1) % 3);
                Vec3 v = axisVec((axis + 2) % 3);
                Vec3 prev = center.add(u.scale(len));
                for (int s = 1; s <= steps; s++) {
                    double a = (Math.PI * 2.0 * s) / steps;
                    Vec3 next = center.add(u.scale(Math.cos(a) * len)).add(v.scale(Math.sin(a) * len));
                    addSegment(prev, next, axis, screenW, screenH);
                    prev = next;
                }
            }
        } else {
            for (int axis = 0; axis < 3; axis++) {
                Vec3 tip = center.add(axisVec(axis).scale(len));
                addSegment(center, tip, axis, screenW, screenH);
            }
        }
    }

    private int hitTest(double mouseX, double mouseY, Vec3 center, int screenW, int screenH) {
        if (this.mode == Mode.OFF)
            return -1;
        // A click on a panel belongs to the panel, never to a handle that happens to run behind it.
        if (covered(mouseX, mouseY))
            return -1;

        if (this.mode != Mode.ROTATE) {
            Vector2d c = project(center, screenW, screenH);
            if (c != null && Math.hypot(mouseX - c.x, mouseY - c.y) <= 9.0)
                return 3;
        }

        int bestAxis = -1;
        double bestDist = 9.0;
        for (Segment seg : this.segments) {
            double d = distToSegment(mouseX, mouseY, seg.x1, seg.y1, seg.x2, seg.y2);
            if (d < bestDist) {
                bestDist = d;
                bestAxis = seg.axis;
            }
        }
        return bestAxis;
    }

    private static double distToSegment(double px, double py, double x1, double y1, double x2, double y2) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        double lenSq = dx * dx + dy * dy;
        if (lenSq < 1.0E-4)
            return Math.hypot(px - x1, py - y1);
        double t = Mth.clamp(((px - x1) * dx + (py - y1) * dy) / lenSq, 0.0, 1.0);
        return Math.hypot(px - (x1 + t * dx), py - (y1 + t * dy));
    }

    void render(GuiGraphics graphics, Font font, int mouseX, int mouseY, int screenW, int screenH,
                Vec3 center, float scale) {
        if (this.mode == Mode.OFF) {
            this.hoverAxisIndex = -1;
            return;
        }

        buildGeometry(center, scale, screenW, screenH);
        this.tipBoxes.clear();
        this.hoverAxisIndex = hitTest(mouseX, mouseY, center, screenW, screenH);
        int active = this.dragAxisIndex >= 0 ? this.dragAxisIndex : this.hoverAxisIndex;

        for (Segment seg : this.segments) {
            int color = seg.axis == active ? HOT_COLOR : AXIS_COLORS[seg.axis];
            drawLine(graphics, seg.x1, seg.y1, seg.x2, seg.y2, color);
        }

        double len = handleLength(scale);
        if (this.mode != Mode.ROTATE) {
            for (int axis = 0; axis < 3; axis++) {
                Vector2d tip = project(center.add(axisVec(axis).scale(len)), screenW, screenH);
                if (tip == null)
                    continue;
                int tx = (int) tip.x;
                int ty = (int) tip.y;
                if (covered(tx, ty))
                    continue;
                int color = axis == active ? HOT_COLOR : AXIS_COLORS[axis];
                this.tipBoxes.add(new int[] { tx - 3, ty - 4, 8 + font.width(AXIS_LABELS[axis]) + 1, 10 });
                graphics.fill(tx - 3, ty - 3, tx + 4, ty + 4, color);
                // The label pokes out past the tip: skip it when its far end is under a panel or popover too.
                if (!covered(tx + 5 + font.width(AXIS_LABELS[axis]), ty))
                    graphics.drawString(font, AXIS_LABELS[axis], tx + 5, ty - 4, color, true);
            }

            Vector2d c = project(center, screenW, screenH);
            if (c != null) {
                int cx = (int) c.x;
                int cy = (int) c.y;
                if (covered(cx, cy))
                    return;
                this.tipBoxes.add(new int[] { cx - 5, cy - 5, 11, 11 });
                int color = active == 3 ? HOT_COLOR : 0xFFE8EDF5;
                graphics.fill(cx - 4, cy - 4, cx + 5, cy + 5, color);
                graphics.renderOutline(cx - 5, cy - 5, 11, 11, 0xCC0B0D12);
            }
        }
    }

    private void drawLine(GuiGraphics graphics, double x1, double y1, double x2, double y2, int color) {
        double dx = x2 - x1;
        double dy = y2 - y1;
        int steps = (int) Math.min(600.0, Math.max(Math.abs(dx), Math.abs(dy)));
        for (int i = 0; i <= steps; i++) {
            double t = steps == 0 ? 0.0 : (double) i / steps;
            int x = (int) (x1 + dx * t);
            int y = (int) (y1 + dy * t);
            if (covered(x, y))
                continue;
            graphics.fill(x - 1, y - 1, x + 2, y + 2, color);
        }
    }

    boolean beginDrag(double mouseX, double mouseY, int screenW, int screenH, Vec3 center,
                      float offsetX, float offsetY, float offsetZ,
                      float yaw, float pitch, float roll, float scale) {
        if (this.mode == Mode.OFF)
            return false;

        buildGeometry(center, scale, screenW, screenH);
        int hit = hitTest(mouseX, mouseY, center, screenW, screenH);
        if (hit < 0)
            return false;

        this.dragAxisIndex = hit;
        this.initialMouseX = mouseX;
        this.initialMouseY = mouseY;
        this.dragOrigin = center;
        this.dragAxis = hit == 3 ? ray(screenW * 0.5, screenH * 0.5, screenW, screenH) : axisVec(hit);
        this.initialParam = axisParameter(mouseX, mouseY, screenW, screenH);
        Vec3 planeHit = intersectPlane(mouseX, mouseY, screenW, screenH, this.dragOrigin, this.dragAxis);
        this.initialPlane = planeHit != null ? planeHit : this.dragOrigin;
        this.lastAngle = 0.0;
        this.angleSum = 0.0;

        this.startOffsetX = offsetX;
        this.startOffsetY = offsetY;
        this.startOffsetZ = offsetZ;
        this.startYaw = yaw;
        this.startPitch = pitch;
        this.startRoll = roll;
        this.startScale = scale;
        this.curOffsetX = offsetX;
        this.curOffsetY = offsetY;
        this.curOffsetZ = offsetZ;
        this.curAngle = 0.0;
        this.curScale = scale;
        return true;
    }

    interface Target {
        void setOffset(float x, float y, float z);
        void setRotation(float yaw, float pitch, float roll);
        void setScale(float scale);
    }

    void updateDrag(double mouseX, double mouseY, int screenW, int screenH, float stepMult, boolean free,
                    Target target) {
        if (this.dragAxisIndex < 0)
            return;

        if (this.mode == Mode.MOVE) {
            double snap = free ? 0.0 : 0.25 * stepMult;
            Vec3 delta;
            if (this.dragAxisIndex == 3) {
                Vec3 hit = intersectPlane(mouseX, mouseY, screenW, screenH, this.dragOrigin, this.dragAxis);
                if (hit == null)
                    return;
                delta = hit.subtract(this.initialPlane);
                if (snap > 0.0) {
                    delta = new Vec3(
                            Math.rint(delta.x / snap) * snap,
                            Math.rint(delta.y / snap) * snap,
                            Math.rint(delta.z / snap) * snap);
                }
            } else {
                double dist = axisParameter(mouseX, mouseY, screenW, screenH) - this.initialParam;
                if (snap > 0.0)
                    dist = Math.rint(dist / snap) * snap;
                delta = this.dragAxis.scale(dist);
            }
            this.curOffsetX = Mth.clamp((float) (this.startOffsetX + delta.x), -16.0F, 16.0F);
            this.curOffsetY = Mth.clamp((float) (this.startOffsetY + delta.y), -16.0F, 16.0F);
            this.curOffsetZ = Mth.clamp((float) (this.startOffsetZ + delta.z), -16.0F, 16.0F);
            target.setOffset(this.curOffsetX, this.curOffsetY, this.curOffsetZ);
        } else if (this.mode == Mode.ROTATE) {
            Vec3 hit = intersectPlane(mouseX, mouseY, screenW, screenH, this.dragOrigin, this.dragAxis);
            if (hit == null)
                return;
            Vec3 v0 = this.initialPlane.subtract(this.dragOrigin);
            Vec3 v1 = hit.subtract(this.dragOrigin);
            if (v0.lengthSqr() < 1.0E-5 || v1.lengthSqr() < 1.0E-5)
                return;
            v0 = v0.normalize();
            v1 = v1.normalize();
            double angle = Math.toDegrees(Math.atan2(v0.cross(v1).dot(this.dragAxis), v0.dot(v1)));
            double diff = angle - this.lastAngle;
            if (diff > 180.0)
                diff -= 360.0;
            else if (diff < -180.0)
                diff += 360.0;
            this.lastAngle = angle;
            this.angleSum += diff;

            double applied = this.angleSum;
            double snap = free ? 0.0 : 15.0 * stepMult;
            if (snap > 0.0)
                applied = Math.rint(applied / snap) * snap;

            this.curAngle = applied;
            float yaw = this.startYaw;
            float pitch = this.startPitch;
            float roll = this.startRoll;
            if (this.dragAxisIndex == 0)
                pitch = Mth.wrapDegrees((float) (this.startPitch + applied));
            else if (this.dragAxisIndex == 1)
                yaw = Mth.wrapDegrees((float) (this.startYaw + applied));
            else if (this.dragAxisIndex == 2)
                roll = Mth.wrapDegrees((float) (this.startRoll + applied));
            target.setRotation(yaw, pitch, roll);
        } else if (this.mode == Mode.SCALE) {
            double factor;
            if (this.dragAxisIndex == 3) {
                factor = Math.exp(((mouseX - this.initialMouseX) + (this.initialMouseY - mouseY)) / 100.0);
            } else {
                double delta = axisParameter(mouseX, mouseY, screenW, screenH) - this.initialParam;
                factor = Math.max(0.05, 1.0 + delta / Math.max(0.5, handleLength(this.startScale)));
            }
            double next = this.startScale * factor;
            double snap = free ? 0.0 : 0.25 * stepMult;
            if (snap > 0.0 && next >= snap * 0.5)
                next = Math.max(snap, Math.rint(next / snap) * snap); // below one step, small parts scale freely
            // The target clamps to its own range (part 0.05, group 0.1, whole hologram 0.25); 0.25 here snapped a
            // 0.1x part up the moment it was touched.
            this.curScale = Mth.clamp((float) next, dev.watdafawx.foxstweaks.hologram.HologramSpec.MIN_LAYER_SCALE,
                    dev.watdafawx.foxstweaks.hologram.HologramSpec.MAX_SCALE);
            target.setScale(this.curScale);
        }
    }
}
