package dev.watdafawx.foxstweaks.client.wires;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.client.compat.IrisShadowPass;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.WireView;
import dev.watdafawx.foxstweaks.wires.WireWheel;
import dev.watdafawx.foxstweaks.wires.node.WireNodePlacement;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.util.FormattedCharSequence;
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
 *
 * <p>All of this runs in every frame, so it makes no objects and only looks at what can have changed: a link keeps its {@link Strand} with its curve and
 * its place on the graphics card until it is another one.
 */
public final class WireLines {
    private static final double LABELS = 20, RICH = 24;
    /**
     * From {@code MANY} on, what works steps back so that what does not is found, and only what is close gets the small things; never more than
     * {@code MOST_RICH} of them. {@code MOST} is not for speed, more of them can hardly be read.
     */
    private static final int MOST = 160, MANY = 40, MOST_RICH = 64, MOST_LABELS = 40, PAIRED = 128;
    private static final float QUIET = 0.16F, MASS = 0.35F, USUAL = 0.85F;
    /** In milliseconds: that long after the tool was put away the graphics card is cleared. */
    private static final long KEEP = 10_000;

    /** A line in the world. {@code to} is the block that receives. */
    private static final class Strand {
        final int from, to;
        final BlockPos target;
        final WireCurve curve;
        final WirePen.Link link;
        /** The air right in front of the side it leaves from, and of the one it arrives at. */
        final long start, end;
        WireView.Line line;
        Vec3 portal;
        Component destination;
        WireView.Point a, b;
        Strand outgoing, incoming;
        boolean split;
        boolean sends;
        Word caption;
        /** When it was made, by the clock of {@link Util#getMillis}. 0 for one that was there when the network was first shown. */
        long born;
        // This frame.
        boolean loud;
        float distance;

        Strand(WireView.Line line, BlockPos target, WireCurve curve) {
            this.line = line;
            this.target = target;
            this.curve = curve;
            from = line.from();
            to = line.to();
            link = new WirePen.Link(curve, line.kind(), WireChart.KIND[line.kind().ordinal()], line.id(), false);
            start = BlockPos.containing(curve.along(0)).asLong();
            end = BlockPos.containing(curve.along(curve.length())).asLong();
            set(line);
        }

        void set(WireView.Line line) {
            this.line = line;
            link.mood = mood(line);
            if (destination != null) {
                var text = WireLook.crossing(line, destination, sends);
                caption = new Word(text.getVisualOrderText(), Minecraft.getInstance().font.width(text), link.color & 0xFFFFFF);
            }
            link.train = 1 + line.tier().ordinal();

            // A soul wire has no level: what it sends is how many surges it works as.
            if (line.kind() == Kind.SOUL && line.doing().cargo().length() == 1)
                link.train = Math.max(1, line.doing().cargo().charAt(0) - '0');
            if (outgoing != null) {
                outgoing.set(line);
                incoming.set(line);
            }
        }
    }

    /** What makes a strand the same one as before. */
    private record Way(int wire, int from, int to, Kind kind, BlockPos a, Direction aFace, BlockPos b, Direction bFace) {
    }

    /** How far a line can be clicked from. */
    private static final double REACH = 16;

    private static WireView.Links links = WireView.Links.NONE;
    private static Map<Integer, WireView.Line> lines = new HashMap<>();
    /** Whether {@link #links} still has older statuses than {@link #lines}. */
    private static boolean behind;
    private static boolean shownBefore;
    private static @Nullable net.minecraft.resources.ResourceLocation shownIn;
    /** The link under the crosshair, or null. Looked for every frame. */
    private static @Nullable Strand aimed;
    private static Strand[] strands = {};
    private static Map<Way, Strand> ways = new HashMap<>();
    private static Map<Integer, List<Strand>> byWire = new HashMap<>();
    private static Map<BlockPos, WireView.Point> points = Map.of();
    private static final IntOpenHashSet senders = new IntOpenHashSet(), receivers = new IntOpenHashSet();
    /** Counted up with every other set of links. */
    private static int version;
    private static int drawn;
    /** For the check: what drawing cost so far on this side, and how often. */
    private static long nanos, times;

    // ---- kept from frame to frame

    private static final WirePen pen = new WirePen();
    private static long used;
    private static boolean kept;
    /** The strands within sight of a place, which is looked at anew after some steps. */
    private static Strand[] close = {};
    /** The middle and the size of each of them, four numbers in a row. */
    private static float[] around = {};
    private static int closeCount, closeVersion = -1;
    private static double closeX, closeY, closeZ;
    /** Those that are drawn: loud ones first, then by distance. The order as numbers, so that sorting makes no objects. */
    private static Strand[] shown = {};
    private static long[] order = {};
    private static final IntOpenHashSet focus = new IntOpenHashSet();
    private static final Long2IntOpenHashMap meet = new Long2IntOpenHashMap();
    private static final IntOpenHashSet chain = new IntOpenHashSet(), chainBoxes = new IntOpenHashSet();
    private static int chainVersion = -1, chainOf;
    private static final Matrix4f screen = new Matrix4f();

    /** What nodes do, with the place on the screen: drawn with the HUD, since shaders darken text in the world. */
    private static final Label[] labels = new Label[MOST_LABELS];
    private static int labelCount;

    private static final class Label {
        Word word;
        float x, y, size, alpha;

        /** Whether it would cover part of the other one. */
        boolean meets(Label other) {
            return Math.abs(x - other.x) < (word.width * size + other.word.width * other.size) / 2 + 6
                    && Math.abs(y - other.y) < (size + other.size) * 5.5F + 1;
        }
    }

    private record Word(FormattedCharSequence text, int width, int color) {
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
        var before = lines;
        var older = ways;
        shownBefore = here != null;
        shownIn = here;
        links = value;
        behind = false;
        version++;
        lines = new HashMap<>();
        value.lines().forEach(line -> lines.put(line.id(), line));
        points = new HashMap<>();
        senders.clear();
        receivers.clear();
        Map<Integer, List<WireView.Point>> boxes = new HashMap<>();

        for (var point : value.points()) {
            points.put(point.pos(), point);
            boxes.computeIfAbsent(point.box(), b -> new ArrayList<>()).add(point);
        }

        ways = new HashMap<>();
        byWire = new HashMap<>();
        var all = new ArrayList<Strand>();
        var lanes = new HashMap<BlockPos, Integer>();

        for (var line : value.lines()) {
            senders.add(line.from());
            receivers.add(line.to());
            var from = first(boxes.getOrDefault(line.from(), List.of()));
            var to = first(boxes.getOrDefault(line.to(), List.of()));

            var mine = new ArrayList<Strand>();
            crossings(mine, from, line, true, lanes);
            crossings(mine, to, line, false, lanes);
            if (!from.isEmpty() && !to.isEmpty()) {
                var reached = new HashSet<BlockPos>();

                for (var a : from) {
                    var b = nearest(a, to);
                    reached.add(b.pos());
                    connect(mine, a, b, line, older, lanes);
                }

                for (var b : to)
                    if (!reached.contains(b.pos()))
                        connect(mine, nearest(b, from), b, line, older, lanes);
            }

            if (mine.isEmpty())
                continue;

            // The age is that of the wire, not of a line that found another way.
            var known = before.containsKey(line.id());

            if (goesOn && !known)
                mine.forEach(s -> s.born = Util.getMillis());

            byWire.put(line.id(), mine);
            all.addAll(mine);
        }

        strands = all.toArray(Strand[]::new);
        // What is gone must not be kept by the lists of the last frame.
        Arrays.fill(close, null);
        Arrays.fill(shown, null);
        closeCount = 0;
        aimed = null;
    }

    static void receive(WireView.States value) {
        if (devOwn || !links.network().equals(java.util.Optional.of(value.network())))
            return;

        value.wires().forEach((id, now) -> {
            var line = lines.computeIfPresent(id, (i, l) -> l.with(now));

            if (line != null)
                byWire.getOrDefault(id, List.of()).forEach(s -> s.set(line));
        });
        behind = true;
    }

    private static void crossings(List<Strand> mine, List<WireView.Point> local, WireView.Line line, boolean sends, Map<BlockPos, Integer> lanes) {
        int count = 0;
        for (var id : links.away().getOrDefault(sends ? line.to() : line.from(), List.of()))
            for (var point : local) {
                if (++count > PAIRED)
                    return;

                mine.add(portal(point, line, sends, WireLook.dimension(id), lanes.merge(point.pos(), 1, Integer::sum) - 1));
            }
    }

    private static Strand portal(WireView.Point point, WireView.Line line, boolean sends, Component destination, int lane) {
        var normal = out(point.face());
        var start = anchor(point.pos(), point.face());
        double offset = (lane % 2 == 0 ? 1 : -1) * (0.58 + lane % 6 / 2 * 0.65);
        var end = start.add(normal.scale(normal.y == 0 ? 0.85 : 1.12))
                .add(normal.x == 0 ? offset : 0, normal.y == 0 ? 0.9 : 0, normal.x == 0 ? 0 : offset);
        var path = sends ? WireCurve.of(start, normal, end, Vec3.ZERO, 0.12)
                : WireCurve.of(end, Vec3.ZERO, start, normal, 0.12);
        var s = new Strand(line, point.pos(), path);
        s.portal = end;
        s.destination = destination;
        s.sends = sends;
        s.set(line);
        return s;
    }

    private static Strand distant(WireView.Point point, WireView.Point other, WireView.Line line, boolean sends, int lane) {
        return portal(point, line, sends, Component.literal(other.pos().toShortString()), lane);
    }

    /** The one from before if nothing about its way is new: in a big network each click changes one of a thousand. */
    private static void connect(List<Strand> mine, WireView.Point from, WireView.Point to, WireView.Line line, Map<Way, Strand> older,
            Map<BlockPos, Integer> lanes) {
        // No camera can see both. Never subdivide a curve across thousands of blocks.
        if (from.pos().distSqr(to.pos()) >= Mth.square(2 * WirePen.GONE)) {
            mine.add(distant(from, to, line, true, lanes.merge(from.pos(), 1, Integer::sum) - 1));
            mine.add(distant(to, from, line, false, lanes.merge(to.pos(), 1, Integer::sum) - 1));
            return;
        }

        var way = new Way(line.id(), line.from(), line.to(), line.kind(), from.pos(), from.face(), to.pos(), to.face());
        var strand = older.get(way);

        if (strand == null)
            strand = new Strand(line, to.pos(), curve(anchor(from.pos(), from.face()), out(from.face()), anchor(to.pos(), to.face()), out(to.face()), line.kind()));
        else
            strand.set(line);

        strand.a = from;
        strand.b = to;
        ways.put(way, strand);
        mine.add(strand);
    }

    /** There and back are two lines, and each kind goes a little further out. */
    private static WireCurve curve(Vec3 a, Vec3 fromOut, Vec3 b, Vec3 toOut, @Nullable Kind kind) {
        return WireCurve.of(a, fromOut, b, toOut, 0.14 + 0.13 * (kind == null ? 0 : kind.ordinal()));
    }

    private static List<WireView.Point> first(List<WireView.Point> all) {
        return all.subList(0, Math.min(PAIRED, all.size()));
    }

    private static WireView.Point nearest(WireView.Point to, List<WireView.Point> among) {
        var best = among.getFirst();

        for (var point : among)
            if (point.pos().distSqr(to.pos()) < best.pos().distSqr(to.pos()))
                best = point;

        return best;
    }

    static WireView.Links links() {
        if (behind) {
            links = new WireView.Links(links.network(), links.points(), links.lines().stream().map(l -> lines.get(l.id())).toList(), links.away());
            behind = false;
        }

        return links;
    }

    static @Nullable WireView.Line aimedLine() {
        return aimed == null ? null : aimed.line;
    }

    static @Nullable WireWheel.Target.Link aimed() {
        return aimed == null || links.network().isEmpty() ? null : new WireWheel.Target.Link(links.network().get(), aimed.line.id());
    }

    /**
     * The link the crosshair is on. A little beside it counts too, more so far away. Not close to its ends: there the player means the
     * block. And not behind anything.
     */
    private static @Nullable Strand find(Minecraft mc, Vec3 eye, Vec3 look) {
        Strand best = null;
        double close = 1, spotAt = 0;

        for (var k = 0; k < closeCount; k++) {
            var s = WireLines.close[k];
            var c = s.curve;

            // The box has room for all that counts as beside the line.
            if (!crosses(c.box, eye, look))
                continue;

            var length = c.length();
            var ends = Math.min(0.45, length * 0.3);

            for (var i = 0; i < c.at.length - 1; i++) {
                double mx = (c.x[i] + c.x[i + 1]) / 2 - eye.x, my = (c.y[i] + c.y[i + 1]) / 2 - eye.y, mz = (c.z[i] + c.z[i + 1]) / 2 - eye.z;
                double along = mx * look.x + my * look.y + mz * look.z, room = (c.at[i + 1] - c.at[i]) / 2 + 0.29;

                if (along < -room || along > REACH + room || mx * mx + my * my + mz * mz - along * along > room * room)
                    continue;

                // The places along the line that are tried are the same wherever its pieces begin.
                for (var step = Math.max(0, (int) Math.ceil((c.at[i] - ends) / 0.08)); ends + step * 0.08 <= Math.min(c.at[i + 1], length - ends); step++) {
                    var d = ends + step * 0.08;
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
        }

        if (best == null)
            return null;

        var spot = best.curve.along(spotAt);
        var hit = mc.level.clip(new ClipContext(eye, spot, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        return hit.getType() == HitResult.Type.BLOCK && hit.getLocation().distanceToSqr(spot) > 0.04 ? null : best;
    }

    private static boolean crosses(AABB box, Vec3 eye, Vec3 look) {
        double from = 0, to = REACH;

        for (var axis = 0; axis < 3; axis++) {
            double at = axis == 0 ? eye.x : axis == 1 ? eye.y : eye.z, way = axis == 0 ? look.x : axis == 1 ? look.y : look.z;
            double low = axis == 0 ? box.minX : axis == 1 ? box.minY : box.minZ, high = axis == 0 ? box.maxX : axis == 1 ? box.maxY : box.maxZ;

            if (Math.abs(way) < 1e-9) {
                if (at < low || at > high)
                    return false;

                continue;
            }

            double a = (low - at) / way, b = (high - at) / way;
            from = Math.max(from, Math.min(a, b));
            to = Math.min(to, Math.max(a, b));
        }

        return from <= to;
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
        return Arrays.stream(strands).filter(s -> s.line.id() == wire).findFirst().map(s -> s.curve.along(s.curve.length() / 2)).orElse(null);
    }

    public static @Nullable Integer devAimed() {
        return aimed == null ? null : aimed.line.id();
    }

    public static WireView.Links devLinks() {
        return links();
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
            case FULL, SLOT_GONE -> WirePen.Mood.FULL;
            case NO_PATTERN, MISSING, NO_CPU, CANCELLED -> WirePen.Mood.NO_CRAFT;
            case OFF, PAUSED, UNLOADED -> WirePen.Mood.OFF;
            case IDLE, NOTHING_TO_MOVE, STOCKED -> WirePen.Mood.WAITING;
        };
    }

    /** Everything that gets to that box and everything that comes from there, over as many links as it takes. */
    private static void chain(int box) {
        if (chainVersion == version && chainOf == box)
            return;

        chainVersion = version;
        chainOf = box;
        chain.clear();
        chainBoxes.clear();
        // Each box with the links that go on from it, so that every link is met once.
        var on = new HashMap<Integer, List<WireView.Line>>();

        for (var down = 0; down < 2; down++) {
            on.clear();

            for (var line : links.lines())
                on.computeIfAbsent(down == 0 ? line.from() : line.to(), b -> new ArrayList<>()).add(line);

            var reached = new IntOpenHashSet();
            var next = new ArrayList<Integer>();
            reached.add(box);
            next.add(box);

            while (!next.isEmpty())
                for (var line : on.getOrDefault(next.removeLast(), List.of())) {
                    chain.add(line.id());
                    var other = down == 0 ? line.to() : line.from();

                    if (reached.add(other))
                        next.add(other);
                }

            if (reached.size() > 1)
                chainBoxes.addAll(reached);
        }
    }

    /** One that is only planned. */
    private static void preview(Vec3 a, Vec3 fromOut, Vec3 b, Vec3 toOut, @Nullable Kind kind, float share, boolean glow) {
        var link = new WirePen.Link(curve(a, fromOut, b, toOut, kind), kind == null ? Kind.ITEM : kind, kind == null ? WireChart.PULL : WireChart.KIND[kind.ordinal()], 0, true);
        link.mood = WirePen.Mood.MOVING;
        link.alpha = 0.95F;
        link.loud = link.rich = true;
        link.share = share;
        draw(link, glow);
    }

    private static void draw(WirePen.Link link, boolean glow) {
        if (glow)
            pen.glow(link);
        else
            pen.classic(link);
    }

    /** When wisps were last let out. */
    private static double wisped;

    /** The sculk souls that drift through the soul pipes of Industrial Foregoing Souls, along a soul wire: more the more surges it works as. */
    private static void wisps(ClientLevel level, WirePen.Link link, double passed) {
        var random = level.random;
        var length = link.curve.length();

        if (random.nextDouble() >= passed * link.train * Math.min(length, 8) * 0.3)
            return;

        var at = random.nextDouble() * length;
        var from = link.curve.along(at);
        var way = link.curve.along(Math.min(length, at + 0.2)).subtract(from).normalize().scale(1 / 12.0);
        level.addParticle(ParticleTypes.SCULK_SOUL, from.x, from.y, from.z, way.x, way.y, way.z);
    }

    static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || IrisShadowPass.active())
            return;

        var mc = Minecraft.getInstance();
        drawn = labelCount = 0;
        aimed = null;

        if (mc.level == null || mc.player == null || !WireView.holdsTool(mc.player)) {
            if (kept && Util.getMillis() - used > KEEP) {
                pen.free();
                kept = false;
            }

            return;
        }

        var began = System.nanoTime();
        used = Util.getMillis();
        kept = true;
        var camera = event.getCamera();
        var eye = camera.getPosition();
        var held = WireHandClient.held().orElse(null);
        var hit = WireHandClient.aimed();
        var pull = WirePull.going();
        focus.clear();
        close(eye);

        if (held != null && !held.dimension().equals(mc.level.dimension().location()))
            held = null;

        // With Shift the crosshair goes past the lines, to a block they hang in front of.
        if (pull == null && mc.screen == null && !mc.player.isShiftKeyDown())
            aimed = find(mc, mc.player.getEyePosition(event.getPartialTick().getGameTimeDeltaPartialTick(false)), new Vec3(camera.getLookVector()));

        var one = aimed;

        if (held != null)
            focus(held.pos());

        if (one == null && hit != null)
            focus(hit.getBlockPos());

        if (one != null) {
            focus.add(one.from);
            focus.add(one.to);
        }

        if (pull != null)
            for (var spot : pull.ends().many())
                focus(spot.pos());

        var chained = ClientConfig.WIRE_LINE_CHAIN.get() && one == null && held == null && pull == null && !focus.isEmpty();

        // Their labels are part of the chain too.
        if (chained) {
            chain(focus.iterator().nextInt());
            focus.addAll(chainBoxes);
        }

        choose(event, eye, one, chained);
        var time = Util.getMillis() / 1000.0;
        var passed = Math.clamp(time - wisped, 0, 0.1);
        wisped = time;
        var glow = ClientConfig.WIRE_LINE_STYLE.get() == ClientConfig.WireLineStyle.GLOW;
        var many = drawn > MANY;
        var usual = glow && many ? MASS : USUAL;
        boolean cargo = ClientConfig.WIRE_LINE_CARGO.get(), motion = ClientConfig.WIRE_LINE_MOTION.get(), snap = ClientConfig.WIRE_LINE_SNAP.get(), pulse = ClientConfig.WIRE_LINE_PULSE.get();
        boolean portals = false;
        for (int i = 0; !portals && i < drawn; i++)
            portals = shown[i].portal != null;
        pen.begin(event.getPoseStack().last().pose(), event.getProjectionMatrix(), camera, time, glow || portals, QUIET, usual);

        for (var i = 0; i < drawn; i++) {
            var s = shown[i];
            var link = s.link;
            link.glow = glow || s.portal != null;
            link.loud = s.loud;
            link.rich = i < MOST_RICH && (s.loud || !many && s.distance < RICH);
            link.alpha = focus.isEmpty() ? usual : s.loud ? 1 : QUIET;

            // What needs the player stays in sight, whatever else they look at.
            if (link.glow && link.mood.stuck())
                link.alpha = Math.max(link.alpha, WirePen.STUCK);

            link.motion = motion;
            link.age = s.born == 0 || !snap ? 1000 : (Util.getMillis() - s.born) / 1000.0;
            link.cargo = link.rich && cargo ? WireCargo.of(link.kind, s.line.doing().cargo()) : null;
            link.share = share(Math.max(1, Math.max(meet.get(s.start), meet.get(s.end))));

            if (link.kind == Kind.SOUL && link.rich && link.mood.live() && !mc.isPaused())
                wisps(mc.level, link, passed);
        }

        // Once more for those that were there when it got full.
        for (var tries = 0; tries < 3 && !ready(); tries++)
            continue;

        var pulses = pulse ? new HashMap<BlockPos, Pulse>() : null;

        // The loud ones last, on top.
        for (var i = drawn - 1; i >= 0; i--) {
            var s = shown[i];
            draw(s.link, s.link.glow);

            if (s.portal != null)
                pen.portal(s.link, s.sends);

            if (pulses != null && !s.sends && s.link.mood == WirePen.Mood.MOVING && s.distance < RICH)
                pulses.merge(s.target, new Pulse(s.link.color, pen.arrived(s.link, s.link.glow) * s.link.alpha), (a, b) -> a.strength > b.strength ? a : b);
        }

        var frames = 0.75F + 0.25F * Mth.sin((float) (time * 5));

        // Not over a link that is there: its own colour says what it carries.
        if (held != null && pull == null && hit != null && (boxAt(hit.getBlockPos()) != null || WireNodePlacement.suits(mc.level, hit.getBlockPos())) && !hit.getBlockPos().equals(held.pos()) && !linked(boxAt(held.pos()), boxAt(hit.getBlockPos()), held.sends())) {
            var there = points.get(hit.getBlockPos());
            var face = there == null ? hit.getDirection() : there.face();
            Vec3 a = anchor(held.pos(), held.face()), b = anchor(hit.getBlockPos(), face);

            if (held.sends())
                preview(a, out(held.face()), b, out(face), WireHandClient.kind(), 1, glow);
            else
                preview(b, out(face), a, out(held.face()), WireHandClient.kind(), 1, glow);
        }

        if (pull != null) {
            var ends = pull.ends();
            var to = ends.one();
            // Loose, it hangs in front of the crosshair.
            var end = to == null ? pull.tip() : anchor(to.pos(), to.face());
            var endOut = to == null ? Vec3.ZERO : out(to.face());

            for (var spot : ends.many()) {
                var start = anchor(spot.pos(), spot.face());

                if (ends.back())
                    preview(end, endOut, start, out(spot.face()), pull.carries(), share(ends.many().size()), glow);
                else
                    preview(start, out(spot.face()), end, endOut, pull.carries(), share(ends.many().size()), glow);
            }

            for (var spot : ends.many())
                pen.frame(shape(mc, spot.pos()), WireChart.PULL, frames);

            if (to != null)
                pen.frame(shape(mc, to.pos()), WireChart.PULL, frames);
        }

        if (pulses != null)
            pulses.forEach((pos, p) -> {
                if (p.strength > 0.01F)
                    pen.pulse(shape(mc, pos), p.color, p.strength);
            });

        if (held != null)
            pen.frame(shape(mc, held.pos()), WireChart.PULL, frames);

        pen.finish();
        labels(mc, screen.set(event.getProjectionMatrix()).mul(event.getModelViewMatrix()), camera);
        nanos += System.nanoTime() - began;
        times++;
    }

    private static void focus(BlockPos pos) {
        var point = points.get(pos);

        if (point != null)
            focus.add(point.box());
    }

    private static boolean ready() {
        for (var i = 0; i < drawn; i++)
            if (!pen.ready(shown[i].link))
                return false;

        return true;
    }

    private static long checkedChunks;

    /** Finds the strands that can be seen from about here. */
    private static void close(Vec3 eye) {
        var room = 2;

        var level = Minecraft.getInstance().level;
        long now = level.getGameTime();
        if (closeVersion == version && now - checkedChunks < 10 && Mth.square(eye.x - closeX) + Mth.square(eye.y - closeY) + Mth.square(eye.z - closeZ) < room * room)
            return;

        checkedChunks = now;
        closeVersion = version;
        closeX = eye.x;
        closeY = eye.y;
        closeZ = eye.z;

        if (close.length < strands.length * 2) {
            close = new Strand[strands.length * 2];
            shown = new Strand[strands.length * 2];
            order = new long[strands.length * 2];
            around = new float[strands.length * 8];
        }

        closeCount = 0;

        for (var s : strands) {
            if (s.curve.box.distanceToSqr(eye) >= Mth.square(WirePen.GONE + room))
                continue;

            if (s.a != null && !devOwn) {
                // Restore eight blocks inside the fade limit so walking along the boundary cannot flap.
                var reach = s.split ? WirePen.GONE - 8 : WirePen.GONE;
                s.split = !s.a.pos().closerToCenterThan(eye, reach) || !s.b.pos().closerToCenterThan(eye, reach)
                        || !level.hasChunkAt(s.a.pos()) || !level.hasChunkAt(s.b.pos());
                if (s.split) {
                    if (s.outgoing == null) {
                        s.outgoing = distant(s.a, s.b, s.line, true, 0);
                        s.incoming = distant(s.b, s.a, s.line, false, 0);
                    }
                    nearby(s.outgoing);
                    nearby(s.incoming);
                    continue;
                }
            }
            nearby(s);
        }
    }

    private static void nearby(Strand s) {
        var box = s.curve.box;
        around[closeCount * 4] = (float) (box.minX + box.maxX) / 2;
        around[closeCount * 4 + 1] = (float) (box.minY + box.maxY) / 2;
        around[closeCount * 4 + 2] = (float) (box.minZ + box.maxZ) / 2;
        around[closeCount * 4 + 3] = (float) Math.sqrt(Mth.square(box.getXsize()) + Mth.square(box.getYsize()) + Mth.square(box.getZsize())) / 2;
        close[closeCount++] = s;
    }

    /** Which ones are drawn, the most important first: {@link #shown}, {@link #drawn}. And how many of them {@link #meet} at a block. */
    private static void choose(RenderLevelStageEvent event, Vec3 eye, @Nullable Strand one, boolean chained) {
        var frustum = event.getFrustum();
        var found = 0;

        pen.look(event.getPoseStack().last().pose(), event.getProjectionMatrix(), eye);

        for (var i = 0; i < closeCount; i++) {
            // Most are beside the picture, and that is told from this alone.
            if (!pen.sees(around[i * 4], around[i * 4 + 1], around[i * 4 + 2], around[i * 4 + 3]))
                continue;

            var s = close[i];
            s.distance = (float) Math.sqrt(s.curve.box.distanceToSqr(eye));

            if (s.distance >= WirePen.GONE || !frustum.isVisible(s.curve.box))
                continue;

            s.loud = one != null ? s.line.id() == one.line.id() : chained ? chain.contains(s.line.id()) : !focus.isEmpty() && (focus.contains(s.from) || focus.contains(s.to));
            // Distances are never negative, so their bits are in order as well.
            order[found++] = (s.loud ? 0 : 1L << 62) | (long) Float.floatToRawIntBits(s.distance) << 24 | i;
        }

        Arrays.sort(order, 0, found);
        drawn = Math.min(found, MOST);
        meet.clear();

        for (var i = 0; i < drawn; i++) {
            var s = shown[i] = close[(int) (order[i] & 0xFFFFFF)];

            // Not those that stand back: they hardly shine.
            if (focus.isEmpty() || s.loud) {
                meet.addTo(s.start, 1);
                meet.addTo(s.end, 1);
            }
        }
    }

    private record Pulse(int color, float strength) {
    }

    /** By number: working it out takes longer than all the rest of a line. */
    private static final float[] SHARES = new float[14];

    static {
        for (var i = 1; i < SHARES.length; i++)
            SHARES[i] = (float) Math.max(0.15, Math.pow(i, -0.75));
    }

    /** How much of its light each of that many links gives that meet at one block. */
    private static float share(int links) {
        return SHARES[Math.min(links, SHARES.length - 1)];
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

    // ---- labels

    private static WireView.Point[] named = {};
    private static int namedCount, namedVersion = -1, namedFocus;
    private static double namedX, namedY, namedZ;
    private static final Vector4f spot = new Vector4f();
    private static final Word[] words = new Word[3];
    private static @Nullable net.minecraft.locale.Language language;

    /** The nodes nearby that have a label, in the order in which they get room for it: the ones looked at, then by distance. */
    private static void named(Vec3 eye) {
        var looked = focus.size();

        for (var it = focus.iterator(); it.hasNext();)
            looked += it.nextInt() * 0x9E3779B9;

        if (namedVersion == version && namedFocus == looked && Mth.square(eye.x - namedX) + Mth.square(eye.y - namedY) + Mth.square(eye.z - namedZ) < 0.25)
            return;

        namedVersion = version;
        namedFocus = looked;
        namedX = eye.x;
        namedY = eye.y;
        namedZ = eye.z;
        // Half a step more than they can be seen from: until the next time the player may come closer.
        named = points.values().stream().filter(p -> (senders.contains(p.box()) || receivers.contains(p.box())) && p.pos().distToCenterSqr(eye) < Mth.square(LABELS + 0.5))
                .sorted(java.util.Comparator.comparing((WireView.Point p) -> !focus.contains(p.box())).thenComparingDouble(p -> p.pos().distToCenterSqr(eye))).toArray(WireView.Point[]::new);
        namedCount = named.length;
    }

    private static Word word(Minecraft mc, int which) {
        if (language != net.minecraft.locale.Language.getInstance()) {
            language = net.minecraft.locale.Language.getInstance();

            for (var i = 0; i < 3; i++) {
                var text = Component.translatable("foxstweaks.wires.hand.label." + (i == 0 ? "both" : i == 1 ? "out" : "in"));
                words[i] = new Word(text.getVisualOrderText(), mc.font.width(text), i == 0 ? 0xFFFFFF : i == 1 ? 0x8CFFA6 : 0x9FD8FF);
            }
        }

        return words[which];
    }

    /** What each node nearby does, by its links: out, in, or both. The nearest ones win where they would overlap. */
    private static void labels(Minecraft mc, Matrix4f view, Camera camera) {
        var eye = camera.getPosition();
        named(eye);
        int width = mc.getWindow().getGuiScaledWidth(), height = mc.getWindow().getGuiScaledHeight();

        for (var i = 0; i < drawn && labelCount < MOST_LABELS; i++) {
            var s = shown[i];
            if (s.portal == null || s.distance >= LABELS)
                continue;

            var p = s.portal;
            view.transform(spot.set((float) (p.x - eye.x), (float) (p.y - eye.y), (float) (p.z - eye.z), 1));
            if (spot.w > 0.05F && Math.abs(spot.x) < spot.w && Math.abs(spot.y) < spot.w) {
                float lift = 9 + 0.13F * Math.abs(view.m11()) * height / spot.w;
                label(s.caption, width, height, s.distance, s.loud || focus.isEmpty(), lift);
            }
        }

        for (var i = 0; i < namedCount && labelCount < MOST_LABELS; i++) {
            var point = named[i];
            var pos = point.pos();
            double x = pos.getX() + 0.5 - eye.x, y = pos.getY() + 0.5 - eye.y, z = pos.getZ() + 0.5 - eye.z;

            // Above the block; where the lines leave through the top, on the side that faces the player.
            if (point.face() == Direction.UP) {
                var flat = Math.sqrt(x * x + z * z);

                if (flat > 1e-4) {
                    x -= x / flat * 0.72;
                    z -= z / flat * 0.72;
                }
            } else {
                y += 0.78;
            }

            view.transform(spot.set((float) x, (float) y, (float) z, 1));

            // Behind the camera or beside the screen.
            if (spot.w <= 0.05F || Math.abs(spot.x) > spot.w * 1.1F || Math.abs(spot.y) > spot.w * 1.1F)
                continue;

            boolean out = senders.contains(point.box()), in = receivers.contains(point.box());
            var far = Math.sqrt(x * x + y * y + z * z);

            label(word(mc, out && in ? 0 : out ? 1 : 2), width, height, far, focus.isEmpty() || focus.contains(point.box()), 0);
        }
    }

    private static void label(Word word, int width, int height, double far, boolean strong, float lift) {
        if (labels[labelCount] == null)
            labels[labelCount] = new Label();

        var label = labels[labelCount];
        label.word = word;
        label.x = (spot.x / spot.w + 1) / 2 * width;
        label.y = (1 - spot.y / spot.w) / 2 * height - lift;
        label.size = far < 9 ? 1 : 0.67F;
        label.alpha = (float) Mth.clamp((LABELS - far) / 6, 0, 1) * (strong ? 1 : 0.5F);
        // Text with less than that is drawn at full strength by the game.
        var fits = label.alpha > 0.1F;

        if (!fits)
            return;

        // Keep both ends readable when nearby captions meet. Node labels yield as before.
        if (lift > 0) {
            var half = (word.width / 2 + 3) * label.size;
            label.x = Mth.clamp(label.x, half, width - half);
            label.y = Math.max(7, label.y);
        }

        for (var row = 0; row < (lift > 0 ? 3 : 1) && label.y >= 6; row++, label.y -= 13) {
            int k = 0;
            while (k < labelCount && !labels[k].meets(label))
                k++;
            if (k == labelCount) {
                labelCount++;
                return;
            }
        }
    }

    /** All plates, then all words: in turns each would be a draw of its own. They never overlap. */
    static void drawLabels(GuiGraphics g) {
        if (labelCount == 0)
            return;

        var font = Minecraft.getInstance().font;
        g.flush();
        g.pose().pushPose();
        var pose = g.pose().last().pose();
        var plates = g.bufferSource().getBuffer(RenderType.gui());

        for (var i = 0; i < labelCount; i++) {
            var label = labels[i];
            float x = (label.word.width / 2 + 3) * label.size, y = 6 * label.size;
            var color = (int) (label.alpha * 0xB0) << 24 | 0x10131C;
            plates.addVertex(pose, label.x - x, label.y - y, 0).setColor(color);
            plates.addVertex(pose, label.x - x, label.y + y, 0).setColor(color);
            plates.addVertex(pose, label.x + x, label.y + y, 0).setColor(color);
            plates.addVertex(pose, label.x + x, label.y - y, 0).setColor(color);
        }

        screen.set(pose);

        for (var i = 0; i < labelCount; i++) {
            var label = labels[i];
            pose.set(screen).translate(label.x, label.y, 0).scale(label.size, label.size, 1);
            font.drawInBatch(label.word.text, -(label.word.width / 2), -4, (int) (label.alpha * 255) << 24 | label.word.color, false, pose, g.bufferSource(),
                    net.minecraft.client.gui.Font.DisplayMode.NORMAL, 0, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT);
        }

        g.pose().popPose();
        g.flush();
    }

    private WireLines() {
    }
}
