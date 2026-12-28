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

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.client.compat.IrisShadowPass;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.WireView;
import dev.watdafawx.foxstweaks.wires.WireWheel;
import dev.watdafawx.foxstweaks.wires.node.WireNodePlacement;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * The links of the network in the world while the Wire Tool is in hand: curved lines from the clicked side of one block to that of the
 * other, in the colour of their kind, moving the way things go. Same stage and Iris shadow guard as {@link WireHighlight}. {@link WirePen}
 * draws them, in one of two styles; the player chooses that and the extras in the menu of the Wire Tool.
 *
 * <p>To stay readable: lines fade out with distance, at most {@link #MOST} are drawn, and as soon as a node is held or pointed at, its
 * links stand out and the others step back. Groups get one line per node, to the nearest one on the other side, not all pairs.
 */
public final class WireLines {
    private static final double LABELS = 20, RICH = 24;
    /** From {@code MANY} on, what works steps back so that what does not is found, and only what is close gets the small things. */
    private static final int MOST = 160, MANY = 40, MOST_LABELS = 40, PAIRED = 128;
    private static final float QUIET = 0.16F, MASS = 0.35F;

    /** A line in the world. {@code to} is the block that receives. */
    private record Strand(int wire, int from, int to, BlockPos target, WireCurve curve) {
    }

    /** How far a line can be clicked from. */
    private static final double REACH = 16;

    private static WireView.Links links = WireView.Links.NONE;
    private static Map<Integer, WireView.Line> lines = Map.of();
    /** When new links were made, by the clock of {@link Util#getMillis}. Those that were there when the network was first shown are not new. */
    private static final Map<Integer, Long> born = new HashMap<>();
    private static boolean shownBefore;
    private static @Nullable net.minecraft.resources.ResourceLocation shownIn;
    /** The link under the crosshair, or null. Looked for every frame. */
    private static @Nullable WireView.Line aimed;
    private static List<Strand> strands = List.of();
    private static Map<BlockPos, WireView.Point> points = Map.of();
    private static Set<Integer> senders = Set.of(), receivers = Set.of();
    private static int drawn;
    /** For the check: what drawing cost so far on this side, and how often. */
    private static long nanos, times;
    /** What nodes do, with the place on the screen: drawn with the HUD, since shaders darken text in the world. */
    private static List<Label> labels = List.of();

    private record Label(Component text, int width, int color, float x, float y, float size, float alpha) {
        /** Whether it would cover part of the other one. */
        boolean meets(Label other) {
            return Math.abs(x - other.x) < (width * size + other.width * other.size) / 2 + 6
                    && Math.abs(y - other.y) < (size + other.size) * 5.5F + 1;
        }
    }

    /** For pictures: shows these, whatever the server says from now on. */
    public static void devShow(WireView.Links value) {
        devOwn = false;
        receive(value);
        devOwn = true;
    }

    private static boolean devOwn;

    static void receive(WireView.Links value) {
        if (devOwn)
            return;

        var level = Minecraft.getInstance().level;
        var here = level == null ? null : level.dimension().location();
        // A first network comes with its first links.
        var goesOn = shownBefore && java.util.Objects.equals(shownIn, here) && (links.network().isEmpty() || links.network().equals(value.network()));
        born.keySet().removeIf(id -> value.lines().stream().noneMatch(l -> l.id() == id));

        for (var line : value.lines())
            if (goesOn && !lines.containsKey(line.id()))
                born.put(line.id(), Util.getMillis());

        shownBefore = here != null;
        shownIn = here;
        links = value;
        lines = new HashMap<>();
        value.lines().forEach(line -> lines.put(line.id(), line));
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

    static void receive(WireView.States value) {
        if (devOwn || !links.network().equals(java.util.Optional.of(value.network())))
            return;

        value.wires().forEach((id, now) -> lines.computeIfPresent(id, (i, line) -> line.with(now)));
        links = new WireView.Links(links.network(), links.points(), links.lines().stream().map(l -> lines.get(l.id())).toList());
    }

    private static Strand strand(WireView.Point from, WireView.Point to, WireView.Line line) {
        return new Strand(line.id(), line.from(), line.to(), to.pos(), curve(anchor(from.pos(), from.face()), out(from.face()), anchor(to.pos(), to.face()), out(to.face()), line.kind()));
    }

    /** There and back are two lines, and each kind goes a little further out. */
    private static WireCurve curve(Vec3 a, Vec3 fromOut, Vec3 b, Vec3 toOut, @Nullable Kind kind) {
        return WireCurve.of(a, fromOut, b, toOut, 0.14 + 0.13 * (kind == null ? 0 : kind.ordinal()));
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
        double close = 1, spotAt = 0;

        for (var s : strands) {
            var c = s.curve;

            if (c.box.distanceToSqr(eye) > REACH * REACH)
                continue;

            var length = c.length();
            var ends = Math.min(0.45, length * 0.3);
            var i = 0;

            for (var d = ends; d <= length - ends; d += 0.08) {
                while (i < c.at.length - 2 && c.at[i + 1] < d)
                    i++;

                var t = (d - c.at[i]) / Math.max(1e-6, c.at[i + 1] - c.at[i]);
                double x = Mth.lerp(t, c.x[i], c.x[i + 1]) - eye.x, y = Mth.lerp(t, c.y[i], c.y[i + 1]) - eye.y, z = Mth.lerp(t, c.z[i], c.z[i + 1]) - eye.z;
                var far = x * look.x + y * look.y + z * look.z;

                if (far < 0.3 || far > REACH)
                    continue;

                var beside = Math.sqrt(Math.max(0, x * x + y * y + z * z - far * far)) / (0.06 + far * 0.014);

                if (beside < close) {
                    close = beside;
                    best = s;
                    spotAt = d;
                }
            }
        }

        if (best == null)
            return null;

        var spot = best.curve.along(spotAt);
        var hit = mc.level.clip(new ClipContext(eye, spot, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));

        if (hit.getType() == HitResult.Type.BLOCK && hit.getLocation().distanceToSqr(spot) > 0.04)
            return null;

        return lines.get(best.wire);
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
        return strands.stream().filter(s -> s.wire == wire).findFirst().map(s -> s.curve.along(s.curve.length() / 2)).orElse(null);
    }

    public static @Nullable Integer devAimed() {
        return aimed == null ? null : aimed.id();
    }

    public static WireView.Links devLinks() {
        return links;
    }

    /** Milliseconds per frame this took on the processor since the last call. */
    public static double devCost() {
        var cost = times == 0 ? 0 : nanos / 1e6 / times;
        nanos = times = 0;
        return cost;
    }

    // ---- shape

    private static Vec3 anchor(BlockPos pos, Direction face) {
        return Vec3.atCenterOf(pos).add(Vec3.atLowerCornerOf(face.getNormal()).scale(0.52));
    }

    private static Vec3 out(Direction face) {
        return Vec3.atLowerCornerOf(face.getNormal());
    }

    // ---- drawing

    private static WirePen.Mood mood(WireView.Line line) {
        return switch (line.doing().status()) {
            case MOVING -> WirePen.Mood.MOVING;
            case CRAFTING, CPU_BUSY -> WirePen.Mood.CRAFTING;
            case FULL -> WirePen.Mood.FULL;
            case NO_PATTERN, MISSING, NO_CPU, CANCELLED -> WirePen.Mood.NO_CRAFT;
            case OFF, PAUSED, UNLOADED -> WirePen.Mood.OFF;
            case IDLE, NOTHING_TO_MOVE, STOCKED -> WirePen.Mood.WAITING;
        };
    }

    /** Everything that gets to that box and everything that comes from there, over as many links as it takes. */
    private static Set<Integer> chain(int box) {
        var found = new HashSet<Integer>();

        for (var down : new boolean[] { true, false }) {
            var reached = new HashSet<>(Set.of(box));

            for (var grown = true; grown;) {
                grown = false;

                for (var line : links.lines())
                    if (reached.contains(down ? line.from() : line.to())) {
                        found.add(line.id());
                        grown |= reached.add(down ? line.to() : line.from());
                    }
            }
        }

        return found;
    }

    /** One that is only planned. */
    private static WirePen.Link preview(Vec3 a, Vec3 fromOut, Vec3 b, Vec3 toOut, @Nullable Kind kind, float share) {
        return new WirePen.Link(curve(a, fromOut, b, toOut, kind), kind == null ? Kind.ITEM : kind, kind == null ? WireChart.PULL : WireChart.KIND[kind.ordinal()], WirePen.Mood.MOVING,
                0.95F, true, true, 1, null, false, 1000, 0, share);
    }

    static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || IrisShadowPass.active())
            return;

        var mc = Minecraft.getInstance();
        drawn = 0;
        labels = List.of();
        aimed = null;

        if (mc.level == null || mc.player == null || !WireView.holdsTool(mc.player))
            return;

        var began = System.nanoTime();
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

        var chain = ClientConfig.WIRE_LINE_CHAIN.get() && one == null && held == null && pull == null && !focus.isEmpty() ? chain(focus.iterator().next()) : null;

        // Their labels are part of the chain too.
        if (chain != null)
            chain.forEach(id -> focus.addAll(List.of(lines.get(id).from(), lines.get(id).to())));

        record Shown(Strand strand, boolean loud, double distance) {
        }

        var shown = strands.stream().filter(s -> event.getFrustum().isVisible(s.curve.box))
                .map(s -> new Shown(s, one != null ? s.wire == one.id() : chain != null ? chain.contains(s.wire) : focus.contains(s.from) || focus.contains(s.to), Math.sqrt(s.curve.box.distanceToSqr(eye)))).filter(s -> s.distance < WirePen.GONE)
                .sorted(Comparator.comparing((Shown s) -> !s.loud).thenComparingDouble(s -> s.distance)).limit(MOST).toList();
        drawn = shown.size();
        var previews = new ArrayList<WirePen.Link>();
        var marked = new ArrayList<BlockPos>();

        // Not over a link that is there: its own colour says what it carries.
        if (held != null && pull == null && hit != null && (boxAt(hit.getBlockPos()) != null || WireNodePlacement.suits(mc.level, hit.getBlockPos())) && !hit.getBlockPos().equals(held.pos()) && !linked(boxAt(held.pos()), boxAt(hit.getBlockPos()), held.sends())) {
            var there = points.get(hit.getBlockPos());
            var face = there == null ? hit.getDirection() : there.face();
            Vec3 a = anchor(held.pos(), held.face()), b = anchor(hit.getBlockPos(), face);
            previews.add(held.sends() ? preview(a, out(held.face()), b, out(face), WireHandClient.kind(), 1) : preview(b, out(face), a, out(held.face()), WireHandClient.kind(), 1));
        }

        if (pull != null) {
            var to = pull.target();
            // Loose, it hangs in front of the crosshair.
            var end = to == null ? pull.tip() : anchor(to.getBlockPos(), to.getDirection());
            var endOut = to == null ? Vec3.ZERO : out(to.getDirection());

            for (var spot : pull.from()) {
                var start = anchor(spot.pos(), spot.face());
                marked.add(spot.pos());
                previews.add(pull.flipped() ? preview(end, endOut, start, out(spot.face()), pull.carries(), share(pull.from().size())) : preview(start, out(spot.face()), end, endOut, pull.carries(), share(pull.from().size())));
            }

            if (to != null)
                marked.add(to.getBlockPos());
        }

        if (held != null)
            marked.add(held.pos());

        var time = Util.getMillis() / 1000.0;
        var pen = new WirePen(event.getPoseStack().last().pose(), camera, time);
        var glow = ClientConfig.WIRE_LINE_STYLE.get() == ClientConfig.WireLineStyle.GLOW;
        var many = shown.size() > MANY;
        var pulses = new HashMap<BlockPos, Pulse>();
        // Not those that stand back: they hardly shine.
        var meet = new HashMap<BlockPos, Integer>();

        for (var s : shown)
            if (focus.isEmpty() || s.loud) {
                for (var end : ends(s.strand.curve))
                    meet.merge(end, 1, Integer::sum);
            }


        // The loud ones last, on top.
        for (var i = shown.size() - 1; i >= 0; i--) {
            var s = shown.get(i);
            var line = lines.get(s.strand.wire);
            var link = link(line, s.strand.curve, s.loud, s.loud || !many && s.distance < RICH, focus.isEmpty() ? glow && many ? MASS : 0.85F : s.loud ? 1 : QUIET, glow,
                    share(ends(s.strand.curve).stream().mapToInt(end -> meet.getOrDefault(end, 1)).max().orElse(1)));

            if (glow)
                pen.glow(link);
            else
                pen.classic(link);

            if (ClientConfig.WIRE_LINE_PULSE.get() && link.mood() == WirePen.Mood.MOVING && s.distance < RICH)
                pulses.merge(s.strand.target, new Pulse(link.color(), pen.arrived(link, glow) * link.alpha()), (a, b) -> a.strength > b.strength ? a : b);
        }

        for (var preview : previews)
            if (glow)
                pen.glow(preview);
            else
                pen.classic(preview);

        pulses.forEach((pos, pulse) -> {
            if (pulse.strength > 0.01F)
                pen.pulse(shape(mc, pos), pulse.color, pulse.strength);
        });

        for (var pos : marked)
            pen.frame(shape(mc, pos), WireChart.PULL, 0.75F + 0.25F * Mth.sin((float) (time * 5)));

        pen.finish();
        labels = labels(mc, new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix()), camera, focus);
        nanos += System.nanoTime() - began;
        times++;
    }

    private record Pulse(int color, float strength) {
    }

    private static WirePen.Link link(WireView.Line line, WireCurve curve, boolean loud, boolean rich, float alpha, boolean glow, float share) {
        var mood = mood(line);

        // What needs the player stays in sight, whatever else they look at.
        if (glow && mood.stuck())
            alpha = Math.max(alpha, 0.7F);

        var made = born.get(line.id());
        var age = made == null || !ClientConfig.WIRE_LINE_SNAP.get() ? 1000 : (Util.getMillis() - made) / 1000.0;
        var cargo = rich && ClientConfig.WIRE_LINE_CARGO.get() ? WireCargo.of(line.kind(), line.doing().cargo()) : null;
        return new WirePen.Link(curve, line.kind(), WireChart.KIND[line.kind().ordinal()], mood, alpha, loud, rich, 1 + line.tier().ordinal(), cargo, ClientConfig.WIRE_LINE_MOTION.get(), age, line.id(), share);
    }

    /** The air right in front of the side it leaves from, and of the one it arrives at. */
    private static List<BlockPos> ends(WireCurve curve) {
        return List.of(BlockPos.containing(curve.along(0)), BlockPos.containing(curve.along(curve.length())));
    }

    /** How much of its light each of that many links gives that meet at one block. */
    private static float share(int links) {
        return (float) Math.max(0.15, Math.pow(links, -0.75));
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
            var label = new Label(text, mc.font.width(text), out && in ? 0xFFFFFF : out ? 0x8CFFA6 : 0x9FD8FF, (spot.x / spot.w + 1) / 2 * mc.getWindow().getGuiScaledWidth(),
                    (1 - spot.y / spot.w) / 2 * mc.getWindow().getGuiScaledHeight(), at.length() < 9 ? 1 : 0.67F, strength);

            // Text with less than that is drawn at full strength by the game.
            if (strength > 0.1F && all.stream().noneMatch(l -> l.meets(label)))
                all.add(label);
        }

        return all;
    }

    static void drawLabels(GuiGraphics g) {
        var font = Minecraft.getInstance().font;

        for (var label : labels) {
            var half = label.width / 2;
            var alpha = (int) (label.alpha * 255) << 24;
            g.pose().pushPose();
            g.pose().translate(label.x, label.y, 0);
            g.pose().scale(label.size, label.size, 1);
            g.fill(-half - 3, -6, half + 3, 6, (int) (label.alpha * 0xB0) << 24 | 0x10131C);
            g.drawString(font, label.text, -half, -4, alpha | label.color, false);
            g.pose().popPose();
        }
    }

    private WireLines() {
    }
}
