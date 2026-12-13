package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.objects.data.DhApiTerrainDataPoint;
import com.seibel.distanthorizons.core.dataObjects.render.columnViews.ColumnRenderView;
import com.seibel.distanthorizons.core.util.RenderDataPointReducingList;
import com.seibel.distanthorizons.core.util.RenderDataPointUtil;
import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.client.DhRefreshQueue;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Dev-only end-to-end check of {@link DhRefreshQueue} against a dedicated server without DH: the server changes
 * blocks on command, and the assertions read back what DH's database holds for that column.
 *
 * <p>The test floor is one block thick at an odd height under a roof, where DH's chunk hash (sampled blocks plus each column's top) does not see it,
 * so it also proves {@code DhUnchangedChunkMixin}. Run {@code build.bat runDhRefreshServer} (Dev must be op) and
 * {@code build.bat runDhRefreshCheck} with DH in {@code run-dh/mods}. Report: {@code run-dh/foxstweaks-dh-check.txt}.
 */
public final class DhRefreshCheck {
    private static final Logger LOG = LogUtils.getLogger();
    private static final int Y = -55;
    private static final int ROOF = -50;
    private static final long DEADLINE = System.nanoTime() + 300_000_000_000L;

    private record Step(int waitTicks, Runnable run) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static int failures;
    private static int tick;
    private static int nextAt;
    private static int index;
    private static int x;
    private static int z;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(DhRefreshCheck::onTick);

        // Joined, chunks loaded, DH level started.
        add(300, () -> {
            var player = Minecraft.getInstance().player;
            x = (player.chunkPosition().x + 2) * 16;
            z = player.chunkPosition().z * 16;
            command("gamemode spectator");
            command("forceload add " + x + " " + z);
            fill("air");
            layer(ROOF, "stone");
        });
        add(200, () -> check("DH has a column to compare with", column().length > 0, describe()));
        add(1, DhRefreshCheck::checkStreaks);

        add(1, () -> fill("gold_block"));
        add(200, () -> check("a placed floor reaches DH", hasGold(), describe()));
        add(1, () -> check("DH's unchanged check was overridden", DhRefreshQueue.forced > 0,
                "submitted " + DhRefreshQueue.submitted + ", forced " + DhRefreshQueue.forced));

        add(1, () -> fill("air"));
        add(200, () -> check("a removed floor leaves DH", !hasGold(), describe()));

        // Control: without the refresh, DH does not learn of the change.
        add(1, () -> {
            Config.DH_AUTO_REFRESH.set(false);
            fill("gold_block");
        });
        add(200, () -> check("switched off, DH stays stale", !hasGold(), describe()));
        // The floor DH never heard of: the command finds it, with the automatic refresh still off.
        add(1, () -> command("foxstweaks dh refresh 4"));
        add(200, () -> check("the command refreshes a stale area", hasGold(), describe()));
        add(1, () -> {
            Config.DH_AUTO_REFRESH.set(true);
            fill("air");
        });
        add(40, () -> layer(ROOF, "air"));
        add(20, () -> command("forceload remove " + x + " " + z));
        add(20, DhRefreshCheck::finish);
    }

    /**
     * A column shaped like a floating island over grass, cut to DH's medium limit: no layer may cross the sky between
     * them. Run with the fix off too, so the column is known to make DH do it.
     */
    private static void checkStreaks() {
        Config.DH_NO_STREAKS.set(false);
        var before = reduced();
        Config.DH_NO_STREAKS.set(true);
        var after = reduced();
        check("DH alone fills the sky under this column", fillsSky(before), before.toString());
        check("the streak fix leaves it open", !fillsSky(after), after.toString());
    }

    /** Layers as {minY, maxY}, relative to the world floor. The third number marks a layer DH draws as a model. Taken from a real column that grew a pillar. */
    private static List<List<Integer>> reduced() {
        int[][] layers = {{0, 28, 0}, {31, 125, 0}, {125, 126, 1}, {126, 128, 1}, {128, 129, 1}, {129, 130, 1},
                {155, 193, 0}, {193, 194, 1}, {194, 195, 1}};
        var view = ColumnRenderView.getPooled();
        view.populate(new LongArrayList(new long[layers.length]), new LongArrayList(new long[layers.length]),
                layers.length, 0, 0, layers.length);
        for (int i = 0; i < layers.length; i++)
            view.set(i, RenderDataPointUtil.createDataPoint(255, 100, 100, 100, layers[i][1], layers[i][0], 15, 0,
                    layers[i][2] == 1 ? 2 : 1));

        var list = new RenderDataPointReducingList();
        list.populate(view, data -> RenderDataPointUtil.getBlockMaterialId(data) == 2);
        list.reduce(6);

        var out = new ArrayList<List<Integer>>();
        for (int i = list.getLowest(); i != RenderDataPointReducingList.NULL; i = list.getHigher(i))
            if (list.isIndexVisible(i))
                out.add(List.of(list.getMinY(i), list.getMaxY(i)));
        return out;
    }

    private static boolean fillsSky(List<List<Integer>> layers) {
        return layers.stream().anyMatch(layer -> layer.get(0) <= 142 && layer.get(1) > 142);
    }

    private static void fill(String block) {
        layer(Y, block);
    }

    private static void layer(int y, String block) {
        command("fill " + x + " " + y + " " + z + " " + (x + 15) + " " + y + " " + (z + 15) + " " + block);
    }

    private static void command(String command) {
        Minecraft.getInstance().player.connection.sendCommand(command);
    }

    private static DhApiTerrainDataPoint[] column() {
        var level = Minecraft.getInstance().level;
        for (var wrapper : DhApi.Delayed.worldProxy.getAllLoadedLevelWrappers()) {
            if (wrapper.getWrappedMcObject() != level)
                continue;

            var result = DhApi.Delayed.terrainRepo.getColumnDataAtBlockPos(wrapper, x + 8, z + 8,
                    DhApi.Delayed.terrainRepo.createSoftCache());
            if (result.success && result.payload != null)
                return result.payload;
        }
        return new DhApiTerrainDataPoint[0];
    }

    private static boolean hasGold() {
        for (var point : column())
            if (point.blockStateWrapper.getSerialString().contains("gold_block"))
                return true;
        return false;
    }

    private static String describe() {
        var out = new StringBuilder();
        for (var point : column())
            out.append(point.bottomYBlockPos).append("..").append(point.topYBlockPos).append(' ')
                    .append(point.blockStateWrapper.getSerialString()).append("; ");
        return out.toString();
    }

    private static void add(int waitTicks, Runnable run) {
        STEPS.add(new Step(waitTicks, run));
    }

    private static void check(String name, boolean ok, String detail) {
        if (!ok)
            failures++;
        REPORT.add((ok ? "PASS " : "FAIL ") + name + " - " + detail);
        LOG.info("DH check: {} {} - {}", ok ? "PASS" : "FAIL", name, detail);
    }

    private static void onTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (index >= STEPS.size())
            return;

        // A dropped connection or a join that never happens must end the run, not leave the client open.
        boolean gone = mc.player == null || mc.level == null;
        if (System.nanoTime() > DEADLINE || (gone && tick > 0)) {
            check("stayed connected to the server", false, gone ? "disconnected at step " + index : "time limit");
            finish();
            return;
        }
        if (gone)
            return;

        if (++tick < nextAt + STEPS.get(index).waitTicks())
            return;

        try {
            STEPS.get(index).run().run();
        } catch (Throwable t) {
            LOG.error("DH check step failed", t);
            check("step " + index, false, t.toString());
            finish();
            return;
        }
        nextAt = tick;
        index++;
    }

    private static void finish() {
        index = STEPS.size();
        REPORT.add(failures == 0 ? "ALL PASS" : failures + " FAILED");
        var mc = Minecraft.getInstance();
        try {
            Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-dh-check.txt"), REPORT);
        } catch (IOException e) {
            LOG.error("could not write report", e);
        }
        mc.stop();
    }
}
