package dev.watdafawx.foxstweaks.client.wires;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import com.mojang.blaze3d.platform.GlStateManager.DestFactor;
import com.mojang.blaze3d.platform.GlStateManager.SourceFactor;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;

import dev.watdafawx.foxstweaks.client.compat.IrisShadowPass;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.WireView;
import dev.watdafawx.foxstweaks.wires.WireWheel;
import dev.watdafawx.foxstweaks.wires.node.WireNodePlacement;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FastColor;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * The links of the network in the world while the Wire Tool is in hand: curved lines from the clicked side of one block to that of the
 * other, in the colour of their kind, with dots that run the way things go. Same stage and Iris shadow guard as {@link WireHighlight}.
 *
 * <p>To stay readable: lines fade out with distance, at most {@link #MOST} are drawn, and as soon as a node is held or pointed at, its
 * links stand out and the others step back. Groups get one line per node, to the nearest one on the other side, not all pairs.
 */
public final class WireLines {
    private static final double FULL = 20, GONE = 56, LABELS = 20;
    private static final int MOST = 160, MOST_LABELS = 40, PAIRED = 128;
    private static final float QUIET = 0.16F, HIDDEN = 0.22F;
    /** Blocks per second, between two trains of dots, and between the dots of one. */
    private static final double SPEED = 1.5, GAP = 1.6, NEXT = 0.17;

    /** A line in the world, cut into straight pieces. {@code at}: how far along each point is; {@code train}: dots that run together. */
    private record Strand(int wire, int from, int to, Kind kind, boolean running, int train, Vec3[] points, double[] at, AABB box) {
        double length() {
            return at[at.length - 1];
        }

        Vec3 along(double distance) {
            var i = 1;

            while (i < at.length - 1 && at[i] < distance)
                i++;

            return points[i - 1].lerp(points[i], Mth.clamp((distance - at[i - 1]) / Math.max(1e-6, at[i] - at[i - 1]), 0, 1));
        }
    }

    /** How far a line can be clicked from. */
    private static final double REACH = 16;

    private static WireView.Links links = WireView.Links.NONE;
    /** The link under the crosshair, or null. Looked for every frame. */
    private static @Nullable WireView.Line aimed;
    private static List<Strand> strands = List.of();
    private static Map<BlockPos, WireView.Point> points = Map.of();
    private static Set<Integer> senders = Set.of(), receivers = Set.of();
    private static int drawn;
    /** What nodes do, with the place on the screen: drawn with the HUD, since shaders darken text in the world. */
    private static List<Label> labels = List.of();

    private record Label(Component text, int color, float x, float y, float size, float alpha) {
        /** Whether it would cover part of the other one. */
        boolean meets(Label other, Minecraft mc) {
            return Math.abs(x - other.x) < (mc.font.width(text) * size + mc.font.width(other.text) * other.size) / 2 + 6
                    && Math.abs(y - other.y) < (size + other.size) * 5.5F + 1;
        }
    }

    static void receive(WireView.Links value) {
        links = value;
        points = new HashMap<>();
        senders = new HashSet<>();
        receivers = new HashSet<>();
        Map<Integer, List<WireView.Point>> boxes = new HashMap<>();

        for (var point : value.points()) {
            points.put(point.pos(), point);
            boxes.computeIfAbsent(point.box(), b -> new ArrayList<>()).add(point);
        }

        var all = new ArrayList<Strand>();

        for (var line : value.lines()) {
            senders.add(line.from());
            receivers.add(line.to());
            var from = first(boxes.getOrDefault(line.from(), List.of()));
            var to = first(boxes.getOrDefault(line.to(), List.of()));

            if (from.isEmpty() || to.isEmpty())
                continue;

            var reached = new HashSet<BlockPos>();

            for (var a : from) {
                var b = nearest(a, to);
                reached.add(b.pos());
                all.add(strand(a, b, line));
            }

            for (var b : to)
                if (!reached.contains(b.pos())) {
                    var a = nearest(b, from);
                    all.add(strand(a, b, line));
                }
        }

        strands = all;
    }

    private static Strand strand(WireView.Point from, WireView.Point to, WireView.Line line) {
        return strand(anchor(from.pos(), from.face()), out(from.face()), anchor(to.pos(), to.face()), out(to.face()), line.kind(), line.running(), 1 + line.tier().ordinal(),
                line.id(), line.from(), line.to());
    }

    private static List<WireView.Point> first(List<WireView.Point> all) {
        return all.subList(0, Math.min(PAIRED, all.size()));
    }

    private static WireView.Point nearest(WireView.Point to, List<WireView.Point> among) {
        return among.stream().min(Comparator.comparingDouble(p -> p.pos().distSqr(to.pos()))).orElseThrow();
    }

    static WireView.Links links() {
        return links;
    }

    static @Nullable WireView.Line aimedLine() {
        return aimed;
    }

    static @Nullable WireWheel.Target.Link aimed() {
        return aimed == null || links.network().isEmpty() ? null : new WireWheel.Target.Link(links.network().get(), aimed.id());
    }

    /**
     * The link the crosshair is on. A little beside it counts too, more so far away. Not close to its ends: there the player means the
     * block. And not behind anything.
     */
    private static @Nullable WireView.Line find(Minecraft mc, Vec3 eye, Vec3 look) {
        Strand best = null;
        var close = 1.0;
        var spot = Vec3.ZERO;

        for (var s : strands) {
            if (s.box.distanceToSqr(eye) > REACH * REACH)
                continue;

            var length = s.length();
            var ends = Math.min(0.45, length * 0.3);

            for (var d = ends; d <= length - ends; d += 0.08) {
                var at = s.along(d);
                var far = at.subtract(eye).dot(look);

                if (far < 0.3 || far > REACH)
                    continue;

                var beside = at.distanceTo(eye.add(look.scale(far))) / (0.06 + far * 0.014);

                if (beside < close) {
                    close = beside;
                    best = s;
                    spot = at;
                }
            }
        }

        if (best == null)
            return null;

        var hit = mc.level.clip(new ClipContext(eye, spot, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));

        if (hit.getType() == HitResult.Type.BLOCK && hit.getLocation().distanceToSqr(spot) > 0.04)
            return null;

        var wire = best.wire;
        return links.lines().stream().filter(l -> l.id() == wire).findFirst().orElse(null);
    }

    /** The box of the node there, or null. */
    static @Nullable Integer boxAt(BlockPos pos) {
        var point = points.get(pos);
        return point == null ? null : point.box();
    }

    /** For the check: how many lines were drawn last. */
    public static int devDrawn() {
        return drawn;
    }

    /** The middle of a link, where the crosshair can point at it. Null when none is drawn. */
    public static @Nullable Vec3 devMiddle(int wire) {
        return strands.stream().filter(s -> s.wire == wire).findFirst().map(s -> s.along(s.length() / 2)).orElse(null);
    }

    public static @Nullable Integer devAimed() {
        return aimed == null ? null : aimed.id();
    }

    public static WireView.Links devLinks() {
        return links;
    }

    // ---- shape

    private static Vec3 anchor(BlockPos pos, Direction face) {
        return Vec3.atCenterOf(pos).add(Vec3.atLowerCornerOf(face.getNormal()).scale(0.52));
    }

    private static Vec3 out(Direction face) {
        return Vec3.atLowerCornerOf(face.getNormal());
    }

    /** One that is only planned. */
    private static Strand preview(Vec3 a, Vec3 fromOut, Vec3 b, Vec3 toOut, @Nullable Kind kind) {
        return strand(a, fromOut, b, toOut, kind, true, 1, 0, 0, 0);
    }

    /** @param fromOut the way it leaves its block, as {@code toOut} for the other end */
    private static Strand strand(Vec3 a, Vec3 fromOut, Vec3 b, Vec3 toOut, @Nullable Kind kind, boolean running, int train, int wire, int fromBox, int toBox) {
        var way = b.subtract(a);
        var length = way.length();
        var out = Mth.clamp(length * 0.3, 0.25, 1.6);
        // To the right of its own direction, so there and back are two lines; each kind a little further out.
        var side = way.cross(new Vec3(0, 1, 0));
        side = side.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : side.normalize();
        var shift = side.scale(0.14 + 0.13 * (kind == null ? 0 : kind.ordinal())).add(0, 0.15 + length * 0.05, 0);
        var c = a.add(fromOut.scale(out)).add(shift);
        var d = b.add(toOut.scale(out)).add(shift);
        var pieces = Mth.clamp((int) (length * 2.5), 10, 28);
        var line = new Vec3[pieces + 1];
        var at = new double[pieces + 1];
        var box = new AABB(a, b);

        for (var i = 0; i <= pieces; i++) {
            double t = i / (double) pieces, u = 1 - t;
            line[i] = a.scale(u * u * u).add(c.scale(3 * u * u * t)).add(d.scale(3 * u * t * t)).add(b.scale(t * t * t));
            at[i] = i == 0 ? 0 : at[i - 1] + line[i].distanceTo(line[i - 1]);
            box = box.minmax(new AABB(line[i], line[i]));
        }

        return new Strand(wire, fromBox, toBox, kind, running, train, line, at, box.inflate(0.3));
    }

    // ---- drawing

    static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || IrisShadowPass.active())
            return;

        var mc = Minecraft.getInstance();
        drawn = 0;
        labels = List.of();
        aimed = null;

        if (mc.level == null || mc.player == null || !WireView.holdsTool(mc.player))
            return;

        var camera = event.getCamera();
        var eye = camera.getPosition();
        var held = WireHandClient.held().filter(h -> h.dimension().equals(mc.level.dimension().location())).orElse(null);
        var hit = WireHandClient.aimed();
        var focus = new HashSet<Integer>();
        var pull = WirePull.going();

        // With Shift the crosshair goes past the lines, to a block they hang in front of.
        if (pull == null && mc.screen == null && !mc.player.isShiftKeyDown())
            aimed = find(mc, mc.player.getEyePosition(event.getPartialTick().getGameTimeDeltaPartialTick(false)), new Vec3(camera.getLookVector()));

        var one = aimed;

        if (held != null && boxAt(held.pos()) != null)
            focus.add(boxAt(held.pos()));

        if (one == null && hit != null && boxAt(hit.getBlockPos()) != null)
            focus.add(boxAt(hit.getBlockPos()));

        if (one != null)
            focus.addAll(List.of(one.from(), one.to()));

        if (pull != null)
            pull.from().stream().map(spot -> boxAt(spot.pos())).filter(java.util.Objects::nonNull).forEach(focus::add);

        record Shown(Strand strand, boolean loud, double distance) {
        }

        var shown = strands.stream().filter(s -> event.getFrustum().isVisible(s.box))
                .map(s -> new Shown(s, one != null ? s.wire == one.id() : focus.contains(s.from) || focus.contains(s.to), Math.sqrt(s.box.distanceToSqr(eye)))).filter(s -> s.distance < GONE)
                .sorted(Comparator.comparing((Shown s) -> !s.loud).thenComparingDouble(s -> s.distance)).limit(MOST).toList();
        drawn = shown.size();
        var previews = new ArrayList<Strand>();
        var marked = new ArrayList<BlockPos>();

        // Not over a link that is there: its own colour says what it carries.
        if (held != null && pull == null && hit != null && (boxAt(hit.getBlockPos()) != null || WireNodePlacement.suits(mc.level, hit.getBlockPos())) && !hit.getBlockPos().equals(held.pos()) && !linked(boxAt(held.pos()), boxAt(hit.getBlockPos()), held.sends())) {
            var there = points.get(hit.getBlockPos());
            var face = there == null ? hit.getDirection() : there.face();
            Vec3 a = anchor(held.pos(), held.face()), b = anchor(hit.getBlockPos(), face);
            previews.add(held.sends() ? preview(a, out(held.face()), b, out(face), WireHandClient.kind()) : preview(b, out(face), a, out(held.face()), WireHandClient.kind()));
        }

        if (pull != null) {
            var to = pull.target();
            // Loose, it hangs in front of the crosshair.
            var end = to == null ? pull.tip() : anchor(to.getBlockPos(), to.getDirection());
            var endOut = to == null ? Vec3.ZERO : out(to.getDirection());

            for (var spot : pull.from()) {
                var start = anchor(spot.pos(), spot.face());
                marked.add(spot.pos());
                previews.add(pull.flipped() ? preview(end, endOut, start, out(spot.face()), pull.carries()) : preview(start, out(spot.face()), end, endOut, pull.carries()));
            }

            if (to != null)
                marked.add(to.getBlockPos());
        }

        if (held != null)
            marked.add(held.pos());

        var pose = event.getPoseStack();
        var time = Util.getMillis() / 1000.0;
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(SourceFactor.SRC_ALPHA, DestFactor.ONE_MINUS_SRC_ALPHA, SourceFactor.ZERO, DestFactor.ONE);
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        // First what blocks hide, faintly, then what is in sight.
        for (var through : new boolean[] { true, false }) {
            if (through)
                RenderSystem.disableDepthTest();
            else
                RenderSystem.enableDepthTest();

            var pen = new Pen(Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR), pose.last().pose(), camera,
                    through ? HIDDEN : 1);

            // The loud ones last, on top.
            for (var i = shown.size() - 1; i >= 0; i--) {
                var s = shown.get(i);
                pen.strand(s.strand, WireChart.KIND[s.strand.kind.ordinal()], (focus.isEmpty() ? 0.85F : s.loud ? 1 : QUIET) * (s.strand.running ? 1 : 0.45F),
                        s.loud ? 1.4F : 1, true, time);
            }

            for (var preview : previews)
                pen.strand(preview, preview.kind == null ? WireChart.PULL : WireChart.KIND[preview.kind.ordinal()], 0.95F, 1.3F, false, time);

            for (var pos : marked)
                pen.frame(shape(mc, pos), WireChart.PULL, 0.75F + 0.25F * Mth.sin((float) (time * 5)));

            var mesh = pen.buffer.build();

            if (mesh != null)
                BufferUploader.drawWithShader(mesh);
        }

        RenderSystem.enableCull();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        RenderSystem.defaultBlendFunc();
        labels = labels(mc, new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix()), camera, focus);
    }

    private static boolean linked(@Nullable Integer held, @Nullable Integer other, boolean sends) {
        var kind = WireHandClient.kind();
        return held != null && other != null && links.lines().stream().anyMatch(l -> l.from() == (sends ? held : other) && l.to() == (sends ? other : held)
                && (kind == null || l.kind() == kind));
    }

    private static AABB shape(Minecraft mc, BlockPos pos) {
        var shape = mc.level.getBlockState(pos).getShape(mc.level, pos);
        return (shape.isEmpty() ? new AABB(pos) : shape.bounds().move(pos)).inflate(0.03);
    }

    /** What each node nearby does, by its links: out, in, or both. The nearest ones win where they would overlap. */
    private static List<Label> labels(Minecraft mc, Matrix4f view, Camera camera, Set<Integer> focus) {
        var eye = camera.getPosition();
        var near = points.values().stream().filter(p -> senders.contains(p.box()) || receivers.contains(p.box()))
                .filter(p -> Vec3.atCenterOf(p.pos()).distanceTo(eye) < LABELS)
                .sorted(Comparator.comparing((WireView.Point p) -> !focus.contains(p.box())).thenComparingDouble(p -> p.pos().distToCenterSqr(eye))).toList();
        var all = new ArrayList<Label>();

        for (var point : near) {
            if (all.size() == MOST_LABELS)
                break;

            var centre = Vec3.atCenterOf(point.pos());
            // Above the block; where the lines leave through the top, on the side that faces the player.
            var toEye = eye.subtract(centre).multiply(1, 0, 1).normalize();
            var at = (point.face() == Direction.UP ? centre.add(toEye.scale(0.72)) : centre.add(0, 0.78, 0)).subtract(eye);
            var spot = view.transform(new Vector4f((float) at.x, (float) at.y, (float) at.z, 1));

            if (spot.w <= 0.05F)
                continue;

            boolean out = senders.contains(point.box()), in = receivers.contains(point.box());
            var text = Component.translatable("foxstweaks.wires.hand.label." + (out && in ? "both" : out ? "out" : "in"));
            var strength = (float) Mth.clamp((LABELS - at.length()) / 6, 0, 1) * (focus.isEmpty() || focus.contains(point.box()) ? 1 : 0.5F);
            var label = new Label(text, out && in ? 0xFFFFFF : out ? 0x8CFFA6 : 0x9FD8FF, (spot.x / spot.w + 1) / 2 * mc.getWindow().getGuiScaledWidth(),
                    (1 - spot.y / spot.w) / 2 * mc.getWindow().getGuiScaledHeight(), at.length() < 9 ? 1 : 0.67F, strength);

            // Text with less than that is drawn at full strength by the game.
            if (strength > 0.1F && all.stream().noneMatch(l -> l.meets(label, mc)))
                all.add(label);
        }

        return all;
    }

    static void drawLabels(GuiGraphics g) {
        var font = Minecraft.getInstance().font;

        for (var label : labels) {
            var half = font.width(label.text) / 2;
            var alpha = (int) (label.alpha * 255) << 24;
            g.pose().pushPose();
            g.pose().translate(label.x, label.y, 0);
            g.pose().scale(label.size, label.size, 1);
            g.fill(-half - 3, -6, half + 3, 6, (int) (label.alpha * 0xB0) << 24 | 0x10131C);
            g.drawString(font, label.text, -half, -4, alpha | label.color, false);
            g.pose().popPose();
        }
    }

    /** Puts flat shapes that face the camera into one buffer. */
    private static final class Pen {
        final BufferBuilder buffer;
        private final Matrix4f pose;
        private final Vec3 eye;
        private final float strength;
        private final Vec3 up, left;

        Pen(BufferBuilder buffer, Matrix4f pose, Camera camera, float strength) {
            this.buffer = buffer;
            this.pose = pose;
            this.eye = camera.getPosition();
            this.strength = strength;
            this.up = new Vec3(camera.getUpVector());
            this.left = new Vec3(camera.getLeftVector());
        }

        private void vertex(Vec3 p, int color, float alpha) {
            buffer.addVertex(pose, (float) p.x, (float) p.y, (float) p.z)
                    .setColor(FastColor.ARGB32.color((int) (Mth.clamp(alpha * strength, 0, 1) * 255), color & 0xFFFFFF));
        }

        private static float fade(Vec3 p) {
            return (float) Mth.clamp((GONE - p.length()) / (GONE - FULL), 0, 1);
        }

        /** Half as wide as a line looks good there: not thinner than about a pixel far away. */
        private static double width(Vec3 p) {
            return 0.016 + p.length() * 0.0011;
        }

        private static Vec3 across(Vec3 a, Vec3 b) {
            var side = b.subtract(a).cross(a.add(b));
            return side.lengthSqr() < 1e-10 ? Vec3.ZERO : side.normalize();
        }

        private void piece(Vec3 a, Vec3 b, Vec3 sideA, Vec3 sideB, double widthA, double widthB, int color, float alphaA, float alphaB) {
            vertex(a.add(sideA.scale(widthA)), color, alphaA);
            vertex(a.subtract(sideA.scale(widthA)), color, alphaA);
            vertex(b.subtract(sideB.scale(widthB)), color, alphaB);
            vertex(b.add(sideB.scale(widthB)), color, alphaB);
        }

        void strand(Strand s, int color, float alpha, float thick, boolean fades, double time) {
            var n = s.points.length;
            var p = new Vec3[n];
            var side = new Vec3[n];

            for (var i = 0; i < n; i++)
                p[i] = s.points[i].subtract(eye);

            for (var i = 0; i < n; i++)
                side[i] = across(p[Math.max(0, i - 1)], p[Math.min(n - 1, i + 1)]);

            // A dark edge first: a bright line alone is lost before a bright sky.
            for (var edge : new boolean[] { true, false })
                for (var i = 1; i < n; i++) {
                    float a = alpha * (fades ? fade(p[i - 1]) : 1), b = alpha * (fades ? fade(p[i]) : 1);
                    double wa = width(p[i - 1]) * thick * (edge ? 2 : 1), wb = width(p[i]) * thick * (edge ? 2 : 1);
                    piece(p[i - 1], p[i], side[i - 1], side[i], wa, wb, edge ? 0x10131C : color, a * (edge ? 0.45F : 0.75F), b * (edge ? 0.45F : 0.75F));
                }

            var bright = FastColor.ARGB32.lerp(0.55F, color, 0xFFFFFFFF);
            var length = s.length();
            var count = Math.max(1, (int) Math.round(length / GAP));
            var gap = length / count;
            // Stopped links keep their dots, but they stand.
            var start = s.running ? time * SPEED % gap : gap / 2;

            for (var i = 0; i < count; i++) {
                var at = start + i * gap;
                var head = s.along(at).subtract(eye);
                var strong = alpha * (fades ? fade(head) : 1);
                var size = (0.05 + head.length() * 0.0022) * (0.75 + 0.25 * thick);
                var tail = Math.min(at, 0.55);

                // The tail points back, so the direction shows in a still picture too.
                for (var k = 0; k < 4; k++) {
                    Vec3 a = s.along(at - tail * (k + 1) / 4).subtract(eye), b = s.along(at - tail * k / 4).subtract(eye);
                    var turn = across(a, b);
                    piece(a, b, turn, turn, size * (3 - k) / 4, size * (4 - k) / 4, bright, strong * (3 - k) / 4, strong * (4 - k) / 4);
                }

                // One more dot for each level, smaller towards the end.
                for (var k = Math.min(s.train - 1, (int) (at / NEXT)); k >= 0; k--) {
                    var centre = k == 0 ? head : s.along(at - k * NEXT).subtract(eye);
                    disc(centre, size * (1 - 0.07 * k) * 1.35, 0x10131C, strong * 0.6F);
                    disc(centre, size * (1 - 0.07 * k), bright, strong);
                }
            }
        }

        private void disc(Vec3 centre, double size, int color, float alpha) {
            var rim = new Vec3[8];

            for (var i = 0; i < 8; i++)
                rim[i] = centre.add(left.scale(Math.cos(i * Math.PI / 4) * size)).add(up.scale(Math.sin(i * Math.PI / 4) * size));

            for (var i = 0; i < 6; i += 2)
                for (var corner : new int[] { 0, i + 1, i + 2, (i + 3) % 8 })
                    vertex(rim[corner], color, alpha);
        }

        /** The twelve edges of a box, thick enough to be seen beside a node's own frame, and its sides tinted. */
        void frame(AABB box, int color, float alpha) {
            var c = new Vec3[8];

            for (var i = 0; i < 8; i++)
                c[i] = new Vec3((i & 1) == 0 ? box.minX : box.maxX, (i & 2) == 0 ? box.minY : box.maxY, (i & 4) == 0 ? box.minZ : box.maxZ).subtract(eye);

            for (var side : new int[][] { { 0, 1, 3, 2 }, { 4, 5, 7, 6 }, { 0, 1, 5, 4 }, { 2, 3, 7, 6 }, { 0, 2, 6, 4 }, { 1, 3, 7, 5 } })
                for (var corner : side)
                    vertex(c[corner], color, alpha * 0.16F);

            for (var i = 0; i < 8; i++)
                for (var bit = 1; bit < 8; bit <<= 1)
                    if ((i & bit) == 0) {
                        var side = across(c[i], c[i | bit]);
                        piece(c[i], c[i | bit], side, side, width(c[i]) * 1.8, width(c[i | bit]) * 1.8, color, alpha, alpha);
                    }
        }
    }

    private WireLines() {
    }
}
