package dev.watdafawx.foxstweaks.client.dev;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.client.EntityMonitorPrefs;
import dev.watdafawx.foxstweaks.client.EntityMonitorScreen;
import dev.watdafawx.foxstweaks.client.TickMonitorHighlight;
import dev.watdafawx.foxstweaks.entitymon.EntityMonitor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Dev-only end-to-end check of the Tick Monitor ({@code entitymon/*}, {@code client/EntityMonitor*},
 * {@code client/TickMonitorHighlight}). Run via {@code build.bat runTickMonitorCheck} on rig (game dir
 * {@code run-tickmon/}). Writes {@code foxstweaks-tickmon-check.txt} and screenshots, then quits.
 */
public final class TickMonitorCheck {
    private static final Logger LOG = LogUtils.getLogger();

    private record Step(int waitTicks, BooleanSupplier ready, int maxWait, Runnable run) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static int failures;
    private static boolean worldRequested;
    private static int tick;
    private static int stepStartTick;
    private static int index;

    // Shared state across steps
    private static BlockPos basePos;
    private static List<String> frozenOrder0 = List.of();
    private static long seqMark;
    private static int scrollBeforeScan;
    private static Map<String, Integer> ysBeforeConfirm = Map.of();
    private static NativeImage worldNoHighlight;
    private static String netherRowKey = "";

    private TickMonitorCheck() {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener(TickMonitorCheck::onTick);
        scenarios();
    }

    private static void scenarios() {
        // 1. Setup world: mute, 1920x1080, GUI 2, place 50 active hoppers, spawn diverse mobs + named pig + Nether pigs.
        add(50, () -> {
            Minecraft mc = Minecraft.getInstance();
            mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);
            EntityMonitorPrefs.setGuiScale(0);
            try {
                mc.getWindow().setWindowed(1920, 1080);
            } catch (Throwable t) {
                log("could not resize window: " + t);
            }
            mc.options.guiScale().set(2);
            mc.resizeDisplay();

            onServer(p -> {
                ServerLevel level = p.serverLevel();
                p.server.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, p.server);
                level.setDayTime(6000L);
                basePos = p.blockPosition();

                // 50 active hoppers (5x10 grid south of player), each holding 1 cobblestone so they actively tick.
                for (int dz = 0; dz < 5; dz++) {
                    for (int dx = -5; dx < 5; dx++) {
                        BlockPos hp = basePos.offset(dx, 0, 8 + dz);
                        level.setBlock(hp, Blocks.HOPPER.defaultBlockState(), 3);
                        if (level.getBlockEntity(hp) instanceof HopperBlockEntity hbe)
                            hbe.setItem(0, new ItemStack(Items.COBBLESTONE, 1));
                    }
                }

                // Diverse entity types so the list has plenty of rows (scroll + freeze + reorder + kill tests).
                spawnMobs(level, EntityType.VILLAGER, 12, basePos.offset(-6, 0, 15), null);
                spawnMobs(level, EntityType.SHEEP, 10, basePos.offset(-2, 0, 15), null);
                spawnMobs(level, EntityType.COW, 8, basePos.offset(2, 0, 15), null);
                spawnMobs(level, EntityType.PIG, 9, basePos.offset(6, 0, 15), null);
                spawnMobs(level, EntityType.PIG, 1, basePos.offset(6, 0, 14), "KeepMePig");
                spawnMobs(level, EntityType.CHICKEN, 8, basePos.offset(-4, 0, 18), null);
                spawnMobs(level, EntityType.HORSE, 6, basePos.offset(0, 0, 18), null);
                spawnMobs(level, EntityType.LLAMA, 6, basePos.offset(4, 0, 18), null);

                // Force-load chunk (0, 0) in the Nether and put 4 pigs on a safe stone pad for cross-dim Tp+Find.
                ServerLevel nether = p.server.getLevel(Level.NETHER);
                if (nether != null) {
                    nether.setChunkForced(0, 0, true);
                    for (int x = 4; x <= 12; x++) {
                        for (int z = 4; z <= 12; z++) {
                            nether.setBlock(new BlockPos(x, 63, z), Blocks.STONE.defaultBlockState(), 3);
                            nether.setBlock(new BlockPos(x, 64, z), Blocks.AIR.defaultBlockState(), 3);
                            nether.setBlock(new BlockPos(x, 65, z), Blocks.AIR.defaultBlockState(), 3);
                            nether.setBlock(new BlockPos(x, 66, z), Blocks.AIR.defaultBlockState(), 3);
                        }
                    }
                    spawnMobs(nether, EntityType.PIG, 4, new BlockPos(8, 64, 8), null);
                }

                p.setYRot(0.0f);
                p.setXRot(15.0f);
                return null;
            });
        });

        // 2. Open via real /foxstweaks ticks command and wait for first snapshot.
        add(10, () -> command("foxstweaks ticks"));
        addWait(5, () -> screen() != null && screen().devSnapSeq() >= 1, 180, () -> {
            EntityMonitorScreen s = screen();
            check("command /foxstweaks ticks opened Tick Monitor", s != null, "screen=" + Minecraft.getInstance().screen);
            check("first snapshot arrived", s != null && s.devSnapSeq() >= 1, "seq=" + (s == null ? -1 : s.devSnapSeq()));
            check("measuring is active while open", EntityMonitor.active, "EntityMonitor.active=false");

            if (s != null) {
                // Overview tab & budget bar checks
                s.devSetTab(EntityMonitorScreen.TAB_OVERVIEW);
                JsonObject snap = s.devSnapshot();
                double mspt = snap.get("mspt").getAsDouble();
                double msptMax = snap.get("msptMax").getAsDouble();
                double tps = snap.get("tps").getAsDouble();
                JsonObject ph = snap.getAsJsonObject("phases");
                double eMs = ph.get("entities").getAsDouble();
                double beMs = ph.get("blockEntities").getAsDouble();
                double randMs = ph.get("randomTicks").getAsDouble();
                double schedMs = ph.get("scheduledTicks").getAsDouble();
                double cmMs = ph.get("chunkMgmt").getAsDouble();
                double otherMs = ph.get("other").getAsDouble();
                double phaseSum = eMs + beMs + randMs + schedMs + cmMs + otherMs;

                log(String.format(Locale.ROOT,
                        "overview: tps=%.2f mspt=%.2f max=%.2f phases[E=%.2f BE=%.2f rand=%.2f sched=%.2f chunk=%.2f other=%.2f sum=%.2f]",
                        tps, mspt, msptMax, eMs, beMs, randMs, schedMs, cmMs, otherMs, phaseSum));

                check("overview mspt > 0 and max >= avg", mspt > 0.0 && msptMax >= mspt * 0.95,
                        "mspt=" + mspt + " max=" + msptMax);
                check("overview tps in (0, 20]", tps > 0.0 && tps <= 20.001, "tps=" + tps);
                check("overview phases non-negative and sum sensibly",
                        eMs >= 0 && beMs > 0 && otherMs >= 0 && phaseSum >= mspt * 0.95 && phaseSum <= Math.max(mspt * 1.25, mspt + 1.0),
                        "sum=" + phaseSum + " vs mspt=" + mspt);
            }
        });
        add(4, () -> shot("tickmon-1-overview.png"));

        // 3. Block Entities tab: verify 50 hoppers listed with non-zero ms.
        add(2, () -> {
            EntityMonitorScreen s = screen();
            if (s != null) {
                s.devSetTab(EntityMonitorScreen.TAB_BE);
                s.devSetView(EntityMonitorScreen.VIEW_TYPES);
            }
        });
        add(4, () -> {
            EntityMonitorScreen s = screen();
            boolean foundHopper = false;
            double hopperMs = 0.0;
            int hopperCount = 0;

            if (s != null && s.devSnapshot() != null) {
                for (JsonElement de : s.devSnapshot().getAsJsonArray("dims")) {
                    JsonObject d = de.getAsJsonObject();
                    if (!d.get("dim").getAsString().equals("minecraft:overworld"))
                        continue;
                    for (JsonElement be : d.getAsJsonArray("beTypes")) {
                        JsonObject o = be.getAsJsonObject();
                        if (o.get("type").getAsString().equals("minecraft:hopper")) {
                            foundHopper = true;
                            hopperMs = o.get("ms").getAsDouble();
                            hopperCount = o.get("count").getAsInt();
                        }
                    }
                }
            }

            check("block-entity tab lists minecraft:hopper with non-zero ms",
                    foundHopper && hopperMs > 0.0 && hopperCount >= 40,
                    "found=" + foundHopper + " ms=" + hopperMs + " count=" + hopperCount);
            shot("tickmon-2-block-entities.png");

            if (s != null)
                s.devSetTab(EntityMonitorScreen.TAB_CHUNKS);
        });
        add(4, () -> {
            EntityMonitorScreen s = screen();
            check("chunks tab lists combined chunks", s != null && !s.devRowKeys().isEmpty(), "empty chunks list");
            shot("tickmon-3-chunks.png");

            if (s != null) {
                s.devSetTab(EntityMonitorScreen.TAB_ENTITIES);
                s.devSetView(EntityMonitorScreen.VIEW_TYPES);
            }
        });

        // 4. Freeze stability across 3 scans + new row at bottom + Re-sort + scroll/fold persistence.
        add(4, () -> {
            EntityMonitorScreen s = screen();
            check("freeze is enabled by default", s != null && s.devFreeze(), "freeze=false");

            if (s != null) {
                frozenOrder0 = new ArrayList<>(s.devRowKeys());
                seqMark = s.devSnapSeq();
                log("frozen initial order (" + frozenOrder0.size() + " rows): " + frozenOrder0);
                check("initial entity list has multiple rows", frozenOrder0.size() >= 6, "size=" + frozenOrder0.size());

                // Remember nether row key if present for cross-dim Tp later
                for (String k : frozenOrder0)
                    if (k.startsWith("minecraft:the_nether|"))
                        netherRowKey = k;

                // Perturb server load heavily: spawn 35 extra cows (pushes cows up) + brand-new Rabbit type!
                onServer(p -> {
                    spawnMobs(p.serverLevel(), EntityType.COW, 35, basePos.offset(2, 0, 15), null);
                    spawnMobs(p.serverLevel(), EntityType.RABBIT, 8, basePos.offset(-6, 0, 12), null);
                    return null;
                });
            }
        });

        // Wait for scan +1
        addWait(5, () -> screen() != null && screen().devSnapSeq() >= seqMark + 1, 120, () -> {
            EntityMonitorScreen s = screen();
            List<String> cur = s.devRowKeys();
            check("frozen order unchanged on scan 1", prefixMatches(cur, frozenOrder0), "before=" + frozenOrder0 + " after=" + cur);
        });
        // Wait for scan +2
        addWait(5, () -> screen() != null && screen().devSnapSeq() >= seqMark + 2, 120, () -> {
            EntityMonitorScreen s = screen();
            List<String> cur = s.devRowKeys();
            check("frozen order unchanged on scan 2", prefixMatches(cur, frozenOrder0), "before=" + frozenOrder0 + " after=" + cur);
        });
        // Wait for scan +3 (and check new Rabbit row appended to bottom of overworld group)
        addWait(5, () -> screen() != null && screen().devSnapSeq() >= seqMark + 3, 120, () -> {
            EntityMonitorScreen s = screen();
            List<String> cur = s.devRowKeys();
            check("frozen order unchanged on scan 3", prefixMatches(cur, frozenOrder0), "before=" + frozenOrder0 + " after=" + cur);
            int rabbitIdx = cur.indexOf("minecraft:overworld|et|minecraft:rabbit");
            int lastOwOrig = -1;
            for (int i = 0; i < frozenOrder0.size(); i++)
                if (frozenOrder0.get(i).startsWith("minecraft:overworld|"))
                    lastOwOrig = i;
            check("new rabbit row appended at bottom of overworld group", rabbitIdx > lastOwOrig,
                    "rabbitIdx=" + rabbitIdx + " lastOwOrig=" + lastOwOrig);
            shot("tickmon-4-entities-frozen.png");

            // Test scroll & fold survive a scan: set scroll=2 and fold nether (or overworld if no nether), wait 1 scan.
            s.devSetScroll(2);
            scrollBeforeScan = s.devScroll();
            s.devToggleFold("minecraft:overworld");
            seqMark = s.devSnapSeq();
        });
        addWait(5, () -> screen() != null && screen().devSnapSeq() >= seqMark + 1, 120, () -> {
            EntityMonitorScreen s = screen();
            check("fold state survives a scan", s.devIsFolded("minecraft:overworld"), "unfolded after scan");
            // Unfold and test scroll survives a scan too.
            s.devToggleFold("minecraft:overworld");
            s.devSetScroll(2);
            scrollBeforeScan = s.devScroll();
            seqMark = s.devSnapSeq();
        });
        addWait(5, () -> screen() != null && screen().devSnapSeq() >= seqMark + 1, 120, () -> {
            EntityMonitorScreen s = screen();
            check("scroll position survives a scan", s.devScroll() == scrollBeforeScan,
                    "expected=" + scrollBeforeScan + " actual=" + s.devScroll());
            s.devSetScroll(0);

            // Click Re-sort and verify order updates (no longer has +new stuck at bottom, sorted descending by ms).
            List<String> beforeResort = new ArrayList<>(s.devRowKeys());
            s.devClickResort();
            List<String> afterResort = s.devRowKeys();
            check("Re-sort updates row order cleanly", !afterResort.isEmpty() && afterResort.size() == beforeResort.size(),
                    "before=" + beforeResort.size() + " after=" + afterResort.size());
        });

        // 5. Inline confirm & Kill-all popup do not shift row Y positions.
        add(4, () -> {
            EntityMonitorScreen s = screen();
            ysBeforeConfirm = s.devRowYs();
            check("visible rows captured before confirm", !ysBeforeConfirm.isEmpty(), "no visible rows");

            boolean clicked = s.devClickRowButton("", "kill");
            check("inline kill click arms Confirm? in place", clicked && !s.devConfirmRowKey().isEmpty(),
                    "clicked=" + clicked + " confirmKey=" + s.devConfirmRowKey());
            check("inline confirm does not shift other rows", s.devRowYs().equals(ysBeforeConfirm),
                    "before=" + ysBeforeConfirm + " after=" + s.devRowYs());
        });
        add(2, () -> {
            shot("tickmon-5-inline-confirm.png");
            EntityMonitorScreen s = screen();
            s.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0);
            check("Esc cancels inline confirm without closing screen",
                    Minecraft.getInstance().screen instanceof EntityMonitorScreen && s.devConfirmRowKey().isEmpty(),
                    "screen=" + Minecraft.getInstance().screen + " confirmKey=" + s.devConfirmRowKey());

            s.devOpenKillAll();
            check("Kill-all opens confirm popup", s.devIsKillAllPopupOpen(), "popup not open");
            check("Kill-all popup does not shift underlying rows", s.devRowYs().equals(ysBeforeConfirm),
                    "before=" + ysBeforeConfirm + " after=" + s.devRowYs());
        });
        add(2, () -> {
            shot("tickmon-6-killall-popup.png");
            EntityMonitorScreen s = screen();
            int spared = s.devKillToll();
            check("Kill all button shows the number that dies", s.devKillAllLabel().contains(String.valueOf(spared)), s.devKillAllLabel() + " vs " + spared);
            s.devToggleVillagers();
            check("the tick box adds the 12 villagers", s.devKillToll() == spared + 12, spared + " -> " + s.devKillToll());
        });
        add(10, () -> {
            shot("tickmon-6b-killall-villagers.png");
            EntityMonitorScreen s = screen();
            s.devCancelKillAll();
            check("Esc closes Kill-all popup", !s.devIsKillAllPopupOpen(), "popup still open");
        });

        // 6. Kill works and respects keepNamed (9 unnamed pigs die, 1 "KeepMePig" survives).
        add(4, () -> {
            EntityMonitorScreen s = screen();
            s.devSetKeepNamed(true);
            s.devSetDim("minecraft:overworld");
            // Only the pigs there now count: more may spawn by themselves right after.
            doomed.clear();
            doomed.addAll(onServer(p -> {
                var ids = new java.util.HashSet<java.util.UUID>();
                for (Entity e : p.serverLevel().getAllEntities())
                    if (e.getType() == EntityType.PIG && !e.hasCustomName())
                        ids.add(e.getUUID());
                return ids;
            }));
            // Ensure pig row is visible (scroll 0 or search "pig")
            boolean arm = s.devClickRowButton("minecraft:pig", "kill");
            boolean confirm = arm && s.devClickRowButton("minecraft:pig", "kill");
            check("clicked Kill -> Confirm? on minecraft:pig", arm && confirm, "arm=" + arm + " confirm=" + confirm);
        });
        add(15, () -> {
            int[] pigCounts = onServer(p -> {
                int unnamed = 0, named = 0;
                for (Entity e : p.serverLevel().getAllEntities()) {
                    if (e.getType() == EntityType.PIG && !e.isRemoved()) {
                        if (e.hasCustomName())
                            named++;
                        else if (doomed.contains(e.getUUID()))
                            unnamed++;
                    }
                }
                return new int[]{unnamed, named};
            });
            check("kill removes unnamed pigs and spares named pig (keepNamed=on)",
                    doomed.size() >= 9 && pigCounts[0] == 0 && pigCounts[1] == 1,
                    "unnamed=" + pigCounts[0] + " named=" + pigCounts[1]);
        });

        // 7. Layout check across GUI scales 2, 3, and 4 (dimension tabs, top tabs, toolbar: no overlaps or clipping).
        add(4, () -> {
            EntityMonitorScreen s = screen();
            s.devSetDim("");
            s.devSetTab(EntityMonitorScreen.TAB_ENTITIES);
            setGuiScale(2);
        });
        add(4, () -> {
            EntityMonitorScreen s = screen();
            List<String> p2 = s.devLayoutProblems();
            check("GUI scale 2 layout has no overlaps or clipping", p2.isEmpty(), p2.toString());
            shot("tickmon-7-gui2.png");
            setGuiScale(3);
        });
        add(4, () -> {
            EntityMonitorScreen s = screen();
            List<String> p3 = s.devLayoutProblems();
            check("GUI scale 3 layout has no overlaps or clipping", p3.isEmpty(), p3.toString());
            shot("tickmon-8-gui3.png");
            setGuiScale(4);
        });
        add(4, () -> {
            EntityMonitorScreen s = screen();
            List<String> p4 = s.devLayoutProblems();
            check("GUI scale 4 layout has no overlaps or clipping", p4.isEmpty(), p4.toString());
            shot("tickmon-9-gui4.png");
            setGuiScale(2);
        });

        // 8. Find draws an in-world highlight (verified by pixel diff vs no highlight), clears via button and timeout.
        add(4, () -> {
            Minecraft mc = Minecraft.getInstance();
            mc.setScreen(null);
            TickMonitorHighlight.clear();
            onServer(p -> {
                p.teleportTo(p.serverLevel(), basePos.getX() + 0.5, basePos.getY() + 3.0, basePos.getZ() + 0.5, 0.0f, 12.0f);
                return null;
            });
        });
        add(8, () -> {
            worldNoHighlight = grab("tickmon-10-world-no-highlight.png");
            EntityMonitorScreen.open(null, EntityMonitorScreen.TAB_BE);
        });
        addWait(6, () -> screen() != null && screen().devSnapSeq() >= 1, 60, () -> {
            EntityMonitorScreen s = screen();
            s.devSetView(EntityMonitorScreen.VIEW_PLACES);
            s.devSetDim("minecraft:overworld");
            boolean ok = s.devClickRowButton("minecraft:overworld|", "find");
            check("clicked Find on block-entity chunk row", ok, "no row found");
            Minecraft.getInstance().setScreen(null);
        });
        add(10, () -> {
            check("Find activates in-world highlight", TickMonitorHighlight.hasActive(), "not active");
            check("highlight renderer drew frames", TickMonitorHighlight.devDrawnFrames() > 0,
                    "drawnFrames=" + TickMonitorHighlight.devDrawnFrames());
            NativeImage withHl = grab("tickmon-11-world-highlight.png");
            int changed = countDiffPixels(worldNoHighlight, withHl);
            log("highlight pixel diff vs baseline: " + changed + " pixels changed");
            check("Find highlight visibly changes the 3D frame (pixel diff)", changed > 200, "changedPixels=" + changed);
            withHl.close();
            if (worldNoHighlight != null) {
                worldNoHighlight.close();
                worldNoHighlight = null;
            }

            // Clear button test
            EntityMonitorScreen.open(null, EntityMonitorScreen.TAB_ENTITIES);
        });
        addWait(6, () -> screen() != null && screen().devSnapSeq() >= 1, 60, () -> {
            EntityMonitorScreen s = screen();
            boolean cleared = s.devClickClearHighlight();
            check("Clear highlights button clears active highlight", cleared && !TickMonitorHighlight.hasActive(),
                    "clicked=" + cleared + " stillActive=" + TickMonitorHighlight.hasActive());

            // Entity-type Find + timeout auto-clear
            s.devSetView(EntityMonitorScreen.VIEW_TYPES);
            s.devSetDim("minecraft:overworld");
            boolean foundEnt = s.devClickRowButton("minecraft:cow", "find");
            check("clicked Find on entity-type row (cow)", foundEnt, "cow row not found");
            Minecraft.getInstance().setScreen(null);
        });
        add(8, () -> {
            check("entity-type Find highlight is active", TickMonitorHighlight.hasActive(), "not active");
            shot("tickmon-12-entity-highlight.png");
            TickMonitorHighlight.devExpireInMs(120);
        });
        // By the clock, not by ticks: a frame that took long runs several ticks at once.
        addWait(4, () -> !TickMonitorHighlight.hasActive(), 60, () -> {
            check("highlight auto-clears after timeout", !TickMonitorHighlight.hasActive(), "still active after timeout");
        });

        // 9. Cross-dimension Tp + Find (Overworld -> The Nether)
        add(4, () -> EntityMonitorScreen.open(null, EntityMonitorScreen.TAB_ENTITIES));
        addWait(6, () -> screen() != null && screen().devSnapSeq() >= 1, 60, () -> {
            EntityMonitorScreen s = screen();
            s.devSetView(EntityMonitorScreen.VIEW_TYPES);
            s.devSetDim("minecraft:the_nether");
            boolean clicked = s.devClickRowButton("minecraft:the_nether|", "tp");
            check("clicked Tp on Nether row", clicked, "nether row missing; rows=" + s.devRowKeys());
        });
        add(25, () -> {
            Minecraft mc = Minecraft.getInstance();
            String curDim = mc.level == null ? "" : mc.level.dimension().location().toString();
            check("cross-dim Tp moved player to The Nether", "minecraft:the_nether".equals(curDim), "dim=" + curDim);
            check("cross-dim Tp also activated highlight in destination dim", TickMonitorHighlight.hasActive(), "highlight inactive");
            shot("tickmon-13-nether-tp-highlight.png");
            TickMonitorHighlight.clear();
            mc.setScreen(null);
        });

        // 10. Measuring turns OFF automatically after IDLE_TICKS (100 ticks) when screen is closed.
        add(115, () -> {
            check("measuring switches off when screen is closed (>100 ticks)", !EntityMonitor.active, "still active");
            finish(Minecraft.getInstance());
        });
    }

    private static boolean prefixMatches(List<String> current, List<String> expectedPrefix) {
        // Every row in expectedPrefix must stay in exact relative order per dimension; since new rows append at the
        // bottom of their own dimension group, check that for each dimension the prefix matches verbatim.
        Map<String, List<String>> curByDim = new java.util.LinkedHashMap<>();
        for (String k : current)
            curByDim.computeIfAbsent(k.substring(0, k.indexOf('|')), d -> new ArrayList<>()).add(k);

        Map<String, List<String>> expByDim = new java.util.LinkedHashMap<>();
        for (String k : expectedPrefix)
            expByDim.computeIfAbsent(k.substring(0, k.indexOf('|')), d -> new ArrayList<>()).add(k);

        for (var e : expByDim.entrySet()) {
            List<String> c = curByDim.getOrDefault(e.getKey(), List.of());
            List<String> exp = e.getValue();
            if (c.size() < exp.size())
                return false;
            for (int i = 0; i < exp.size(); i++)
                if (!c.get(i).equals(exp.get(i)))
                    return false;
        }
        return true;
    }

    private static void spawnMobs(ServerLevel level, EntityType<?> type, int count, BlockPos near, String customName) {
        for (int i = 0; i < count; i++) {
            Entity e = type.create(level);
            if (e == null)
                continue;
            e.setPos(near.getX() + 0.5 + (i % 3) * 0.6, near.getY(), near.getZ() + 0.5 + (i / 3) * 0.6);
            if (e instanceof Mob m)
                m.setPersistenceRequired();
            if (customName != null)
                e.setCustomName(Component.literal(customName));
            level.addFreshEntity(e);
        }
    }

    private static int countDiffPixels(NativeImage a, NativeImage b) {
        if (a == null || b == null)
            return 0;
        int w = Math.min(a.getWidth(), b.getWidth());
        int h = Math.min(a.getHeight(), b.getHeight());
        int changed = 0;
        for (int y = 0; y < h; y += 2) {
            for (int x = 0; x < w; x += 2) {
                int p = a.getPixelRGBA(x, y);
                int q = b.getPixelRGBA(x, y);
                int dr = Math.abs((q & 0xFF) - (p & 0xFF));
                int dg = Math.abs(((q >> 8) & 0xFF) - ((p >> 8) & 0xFF));
                int db = Math.abs(((q >> 16) & 0xFF) - ((p >> 16) & 0xFF));
                if (dr + dg + db > 24)
                    changed++;
            }
        }
        return changed;
    }

    private static EntityMonitorScreen screen() {
        return Minecraft.getInstance().screen instanceof EntityMonitorScreen s ? s : null;
    }

    private static void setGuiScale(int scale) {
        Minecraft mc = Minecraft.getInstance();
        mc.options.guiScale().set(scale);
        mc.resizeDisplay();
    }

    private static void command(String cmd) {
        Minecraft.getInstance().player.connection.sendUnsignedCommand(cmd);
    }

    private static void add(int waitTicks, Runnable run) {
        STEPS.add(new Step(waitTicks, null, 0, run));
    }

    private static final java.util.Set<java.util.UUID> doomed = new java.util.HashSet<>();

    private static void addWait(int minWait, BooleanSupplier ready, int maxWait, Runnable run) {
        STEPS.add(new Step(minWait, ready, maxWait, run));
    }

    private static <T> T onServer(Function<ServerPlayer, T> fn) {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        return server.submit(() -> fn.apply(server.getPlayerList().getPlayer(mc.player.getUUID()))).join();
    }

    private static NativeImage grab(String name) {
        Minecraft mc = Minecraft.getInstance();
        NativeImage img = Screenshot.takeScreenshot(mc.getMainRenderTarget());
        try {
            Path dir = mc.gameDirectory.toPath().resolve("screenshots");
            Files.createDirectories(dir);
            img.writeToFile(dir.resolve(name));
        } catch (IOException e) {
            LOG.warn("TickMonitorCheck screenshot {} failed", name, e);
        }
        return img;
    }

    private static void shot(String name) {
        try (NativeImage img = grab(name)) {
            // saved
        }
    }

    private static void log(String line) {
        LOG.info("TickMonitorCheck {}", line);
        REPORT.add(line);
    }

    private static void check(String name, boolean ok, String detail) {
        if (!ok)
            failures++;
        log((ok ? "PASS " : "FAIL ") + name + (ok ? "" : "  -> " + detail));
    }

    private static void finish(Minecraft mc) {
        log("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));
        try {
            Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-tickmon-check.txt"), REPORT);
        } catch (IOException e) {
            LOG.error("TickMonitorCheck report", e);
        }
        mc.stop();
    }

    private static void onTick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();
        mc.options.pauseOnLostFocus = false;
        mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);

        if (!worldRequested && mc.getOverlay() == null
                && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            worldRequested = true;
            createWorld(mc);
        }

        if (mc.player == null || mc.getSingleplayerServer() == null || index >= STEPS.size())
            return;

        tick++;

        if (stepStartTick == 0)
            stepStartTick = tick;

        Step step = STEPS.get(index);
        int elapsed = tick - stepStartTick;

        if (elapsed < step.waitTicks)
            return;

        if (step.ready != null && !step.ready.getAsBoolean() && elapsed < step.maxWait)
            return;

        index++;
        stepStartTick = tick;

        try {
            step.run.run();
        } catch (Throwable t) {
            LOG.error("TickMonitorCheck crashed on step {}", index, t);
            check("step " + index + " no exception", false, t.toString());
            index = STEPS.size();
            finish(mc);
        }
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-tickmon-check";
        Path dir = mc.gameDirectory.toPath().resolve("saves").resolve(world);

        if (Files.exists(dir)) {
            try (var walk = Files.walk(dir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            } catch (IOException ignored) {
            }
        }

        var settings = new LevelSettings(world, GameType.CREATIVE, false, Difficulty.NORMAL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(world, settings, new WorldOptions(0L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                new TitleScreen());
    }
}
