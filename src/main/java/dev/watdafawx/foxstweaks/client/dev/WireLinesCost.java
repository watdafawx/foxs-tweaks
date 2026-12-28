package dev.watdafawx.foxstweaks.client.dev;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL33C;

import dev.watdafawx.foxstweaks.client.compat.IrisShadowPass;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedFrame;
import jdk.jfr.consumer.RecordingFile;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Dev only, for {@link WireLinesShot}: what the lines cost per frame, on the processor, on the graphics card and in garbage. It measures from
 * outside, with the first and the last listener of the event they are drawn in, so any version of the renderer can be compared. The settings to
 * compare take turns in short pieces: whatever else the machine does then hits all of them alike, and the median leaves out its spikes.
 */
final class WireLinesCost {
    private static final com.sun.management.ThreadMXBean THREADS = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
    /** Results of the graphics card come some frames later. */
    private static final int LATE = 8;

    /** One number per frame. */
    private static final class Row {
        private long[] all = new long[1 << 12];
        private int n;

        void add(long value) {
            if (n == all.length)
                all = Arrays.copyOf(all, n * 2);

            all[n++] = value;
        }

        double at(double part) {
            var sorted = Arrays.copyOf(all, n);
            Arrays.sort(sorted);
            return n == 0 ? 0 : sorted[(int) Math.min(n - 1, n * part)];
        }

        double mean() {
            return Arrays.stream(all, 0, n).average().orElse(0);
        }
    }

    private static final class Case {
        final Row frame = new Row(), card = new Row(), lines = new Row(), linesCard = new Row(), hud = new Row(), garbage = new Row();
        long pauses;
    }

    private static final Map<String, Case> cases = new LinkedHashMap<>();
    private static @Nullable Case now;
    private static long last, began, hudBegan, lines, hud, bytes, bytesBegan, pausesBegan;
    private static final int[][] queries = new int[LATE][4];
    private static final Case[] asked = new Case[LATE];
    private static int turn;
    private static boolean installed, stage;

    static void install() {
        if (installed)
            return;

        installed = true;

        for (var four : queries)
            GL33C.glGenQueries(four);

        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, (RenderFrameEvent.Pre event) -> frame());
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, (RenderFrameEvent.Post event) -> {
            if (now != null && asked[turn] == now)
                GL33C.glQueryCounter(queries[turn][3], GL33C.GL_TIMESTAMP);
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, (RenderLevelStageEvent event) -> {
            if (now == null || event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || IrisShadowPass.active())
                return;

            GL33C.glQueryCounter(queries[turn][1], GL33C.GL_TIMESTAMP);
            stage = true;
            bytesBegan = THREADS.getCurrentThreadAllocatedBytes();
            began = System.nanoTime();
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, (RenderLevelStageEvent event) -> {
            if (!stage || event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || IrisShadowPass.active())
                return;

            lines += System.nanoTime() - began;
            bytes += THREADS.getCurrentThreadAllocatedBytes() - bytesBegan;
            stage = false;
            GL33C.glQueryCounter(queries[turn][2], GL33C.GL_TIMESTAMP);
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, (RenderGuiLayerEvent.Pre event) -> {
            if (now == null || !event.getName().getPath().equals("wire_tool"))
                return;

            bytesBegan = THREADS.getCurrentThreadAllocatedBytes();
            hudBegan = System.nanoTime();
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, (RenderGuiLayerEvent.Post event) -> {
            if (now == null || !event.getName().getPath().equals("wire_tool"))
                return;

            hud += System.nanoTime() - hudBegan;
            bytes += THREADS.getCurrentThreadAllocatedBytes() - bytesBegan;
        });
    }

    private static void frame() {
        var time = System.nanoTime();

        if (now != null && asked[turn] == now) {
            now.frame.add(time - last);
            now.lines.add(lines);
            now.hud.add(hud);
            now.garbage.add(bytes);
        }

        last = time;
        lines = hud = bytes = 0;
        turn = (turn + 1) % LATE;

        // What was asked that many frames ago is there by now.
        if (asked[turn] != null) {
            var four = queries[turn];
            asked[turn].card.add(GL33C.glGetQueryObjecti64(four[3], GL33C.GL_QUERY_RESULT) - GL33C.glGetQueryObjecti64(four[0], GL33C.GL_QUERY_RESULT));
            asked[turn].linesCard.add(GL33C.glGetQueryObjecti64(four[2], GL33C.GL_QUERY_RESULT) - GL33C.glGetQueryObjecti64(four[1], GL33C.GL_QUERY_RESULT));
        }

        asked[turn] = now;

        if (now != null)
            GL33C.glQueryCounter(queries[turn][0], GL33C.GL_TIMESTAMP);
    }

    private static long pauses() {
        return ManagementFactory.getGarbageCollectorMXBeans().stream().mapToLong(b -> Math.max(0, b.getCollectionCount())).sum();
    }

    /** From here on the frames count for that one, until {@link #stop}. */
    static void start(String name) {
        now = cases.computeIfAbsent(name, n -> new Case());
        pausesBegan = pauses();
    }

    static void stop() {
        if (now != null)
            now.pauses += pauses() - pausesBegan;

        now = null;
    }

    /** One line for each, the first one is what the others are compared with. */
    static List<String> report(String title) {
        var lines = new ArrayList<String>();
        Case first = null;

        for (var one : cases.entrySet()) {
            var c = one.getValue();
            first = first == null ? c : first;
            lines.add(("INFO %s, %-22s frame %5.2f ms (%+5.2f), p95 %5.2f, p99 %5.2f | card %5.2f (%+5.2f) | lines: processor %6.3f, p95 %6.3f, p99 %6.3f; card %6.3f; HUD %6.3f | garbage %6.1f KB a frame, %d collections, %d frames")
                    .formatted(title, one.getKey(), c.frame.at(0.5) / 1e6, (c.frame.at(0.5) - first.frame.at(0.5)) / 1e6, c.frame.at(0.95) / 1e6, c.frame.at(0.99) / 1e6, c.card.at(0.5) / 1e6,
                            (c.card.at(0.5) - first.card.at(0.5)) / 1e6, c.lines.at(0.5) / 1e6, c.lines.at(0.95) / 1e6, c.lines.at(0.99) / 1e6, c.linesCard.at(0.5) / 1e6, c.hud.at(0.5) / 1e6,
                            c.garbage.mean() / 1024, c.pauses, c.frame.n));
        }

        cases.clear();
        return lines;
    }

    // ---- where the time goes

    private static @Nullable Recording recording;

    static void record() {
        recording = new Recording();
        recording.enable("jdk.ExecutionSample").withPeriod(Duration.ofMillis(1));
        recording.enable("jdk.ObjectAllocationSample").with("throttle", "2000/s");
        recording.start();
    }

    /** The methods the render thread was in below our listener, by how often: the innermost of ours, and the innermost of all. */
    static List<String> recorded(String title) throws Exception {
        recording.stop();
        var file = Files.createTempFile("wires", ".jfr");
        recording.dump(file);
        recording.close();
        var ours = new HashMap<String, Integer>();
        var inner = new HashMap<String, Integer>();
        var garbage = new HashMap<String, Integer>();
        int all = 0, found = 0, made = 0;

        for (var event : RecordingFile.readAllEvents(file)) {
            if (event.getEventType().getName().equals("jdk.ObjectAllocationSample") && event.getThread() != null && "Render thread".equals(event.getThread().getJavaName()) && event.getStackTrace() != null) {
                var frames = event.getStackTrace().getFrames();
                var own = frames.stream().filter(f -> f.getMethod().getType().getName().contains(".client.wires.Wire")).findFirst();

                if (own.isPresent()) {
                    var size = (int) (event.getLong("weight") / 64);
                    made += size;
                    garbage.merge(name(own.get()) + ">" + name(frames.getFirst()), size, Integer::sum);
                }
            }

            if (!event.getEventType().getName().equals("jdk.ExecutionSample") || !rendering(event) || event.getStackTrace() == null)
                continue;

            all++;
            var frames = event.getStackTrace().getFrames();
            var own = frames.stream().filter(f -> f.getMethod().getType().getName().contains(".client.wires.Wire")).findFirst();

            if (own.isEmpty())
                continue;

            found++;
            ours.merge(name(own.get()), 1, Integer::sum);
            inner.merge(name(frames.getFirst()), 1, Integer::sum);
        }

        Files.delete(file);
        var lines = new ArrayList<String>();
        lines.add("INFO profile of %s: %d of %d samples of the render thread are in the lines".formatted(title, found, all));
        lines.add("INFO   ours:  " + top(ours, found));
        lines.add("INFO   inner: " + top(inner, found));
        lines.add("INFO   garbage: " + top(garbage, made));
        return lines;
    }

    private static boolean rendering(RecordedEvent event) {
        var thread = event.getThread("sampledThread");
        return thread != null && "Render thread".equals(thread.getJavaName());
    }

    private static String name(RecordedFrame frame) {
        var type = frame.getMethod().getType().getName();
        return type.substring(type.lastIndexOf('.') + 1) + "." + frame.getMethod().getName();
    }

    private static String top(Map<String, Integer> counts, int all) {
        return String.join(", ", counts.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(16)
                .map(e -> "%s %.0f%%".formatted(e.getKey(), 100.0 * e.getValue() / Math.max(1, all))).toList());
    }

    private WireLinesCost() {
    }
}
