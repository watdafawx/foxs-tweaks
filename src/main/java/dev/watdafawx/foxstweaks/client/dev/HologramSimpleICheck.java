package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.client.HologramEditorPrefs;
import dev.watdafawx.foxstweaks.client.HologramRenderer;
import dev.watdafawx.foxstweaks.hologram.HologramEffect;
import dev.watdafawx.foxstweaks.hologram.HologramGroup;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.Holograms;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Dev-only check of the batch-I editor features, through the real mouse and key path:
 * <ul>
 *   <li><b>Outline</b> stays drawn every frame while the editor is open (it used to vanish).</li>
 *   <li><b>Hover</b> a part row or a group header: a gold box round just that part or group in the world.</li>
 *   <li><b>Repeat</b> on a part (copies, Forward, delay, Chain, undo, Remove copies) and on a group; the outline grows
 *       to cover the row of copies.</li>
 *   <li><b>Group stretch</b> typed on a group and <b>Bounds</b> (extra range) typed on the whole hologram.</li>
 *   <li><b>Pixel effects</b>: a Minecraft-style tile, FPS, Play once, Tint, Flip.</li>
 *   <li><b>Editor font</b>: Smooth / Unicode / Minecraft from the {@code ···} menu, text size, fits at GUI 2/3.</li>
 * </ul>
 * Then the server's spec after Done.
 *
 * <p>Run with {@code build.bat runHologramSimpleICheck} on rig. Report:
 * {@code run-hologram-simple-i/foxstweaks-hologram-simple-i-check.txt}.
 */
public final class HologramSimpleICheck {
    private static final Logger LOG = LogUtils.getLogger();

    private record Step(int waitTicks, Runnable run) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static int failures;
    private static int passes;
    private static boolean worldRequested;
    private static int tick;
    private static int nextAt;
    private static int index;
    private static String hologramId = "";
    private static String gid = "";
    private static int initialCount;
    private static int countBefore;
    private static String clientSummary = "";

    public static void install() {
        NeoForge.EVENT_BUS.addListener(HologramSimpleICheck::onTick);
        scenarios();
    }

    private static HologramCreatorScreen creator() {
        return Minecraft.getInstance().screen instanceof HologramCreatorScreen c ? c : null;
    }

    private static List<HologramLayer> layers() {
        var c = creator();
        return c == null ? List.of() : c.devLayers();
    }

    private static HologramLayer layer(int i) {
        return layers().get(i);
    }

    private static HologramGroup group(String id) {
        var c = creator();
        if (c != null)
            for (HologramGroup g : c.devGroups())
                if (g.id().equals(id))
                    return g;
        return null;
    }

    private static String types(List<HologramEffect> fx) {
        return fx.stream().map(e -> e.type().name()).toList().toString();
    }

    private static void click(String tooltip) {
        var c = creator();
        boolean ok = c != null && c.devClick(tooltip, 0);
        check("click " + tooltip, ok, c == null ? "screen=" + Minecraft.getInstance().screen : "controls=" + c.devTooltips());
    }

    private static void reveal(String tooltip) {
        add(2, () -> check("reveal " + tooltip, creator().devReveal(tooltip), "controls=" + creator().devTooltips()));
    }

    private static void key(int key, int mods) {
        creator().devKey(key, mods);
    }

    private static double now() {
        return creator().devTimelineTime();
    }

    private static void shot(String name) {
        Minecraft mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), message -> {
        });
    }

    private static void guiScale(int scale) {
        Minecraft mc = Minecraft.getInstance();
        mc.options.guiScale().set(scale);
        mc.resizeDisplay();
    }

    private static boolean near(double a, double b) {
        return Math.abs(a - b) < 0.011;
    }

    private static void undo() {
        creator().editor().undo();
    }

    private static void redo() {
        creator().editor().redo();
    }

    private static List<HologramEffect> tintSpin() {
        return List.of(HologramEffect.of(HologramEffect.Type.TINT).withColor(0xFF2040).withStrength(0.7F),
                HologramEffect.of(HologramEffect.Type.SPIN));
    }

    private static long frameMark;
    private static AABB boxBefore;
    private static int pixelIndex;

    private static void typeNum(String label, int nth, String text) {
        add(2, () -> creator().devRevealNumber(label, nth));
        add(3, () -> check(label + ": box opens", creator().devOpenNumber(label, nth, true) && creator().devNumberOpen(),
                "sliders=" + creator().devNumberSliders(label)));
        add(2, () -> creator().devNumberType(text));
        add(2, () -> creator().devNumberKey(GLFW.GLFW_KEY_ENTER));
    }

    private static void scenarios() {
        add(2, () -> {
            Minecraft mc = Minecraft.getInstance();
            try {
                mc.getWindow().setWindowed(1920, 1080);
            } catch (Throwable t) {
                LOG.warn("could not resize the window", t);
            }
            mc.resizeDisplay();
            HologramEditorPrefs.setUiFont(0, 1);
        });
        add(40, () -> onServer(player -> {
            var level = player.serverLevel();
            level.setDayTime(6000);
            player.teleportTo(level, 0.5, -60.0, 5.5, 180.0F, 0.0F);
            return null;
        }));
        add(20, () -> {
            onServer(player -> {
                player.server.getCommands().performPrefixedCommand(
                        player.createCommandSourceStack().withPermission(4), "foxstweaks hologram add minecraft:amethyst_block");
                return null;
            });
            hologramId = onServer(player -> {
                List<HologramSpec> all = Holograms.list(player.serverLevel());
                return all.isEmpty() ? "" : all.get(0).id();
            });
            check("hologram created", !hologramId.isEmpty(), "none");
        });
        add(10, () -> {
            HologramCreatorScreen.devDrawer(false);
            guiScale(2);
            edit();
        });
        add(10, () -> {
            check("simple editor open", creator() != null, String.valueOf(Minecraft.getInstance().screen));
            if (creator() != null)
                creator().devCloseStart(); // fresh block opens on the start cards; keep the block
            initialCount = layers().size();
        });
        add(4, () -> {
            creator().editor().devAddLayer(HologramLayer.Kind.BLOCK, "minecraft:gold_block");
            creator().editor().devAddLayer(HologramLayer.Kind.BLOCK, "minecraft:diamond_block");
        });
        add(6, () -> check("three parts", layers().size() == initialCount + 2, layers().toString()));

        // ================= 1. outline drawn every frame =================
        add(2, () -> frameMark = HologramRenderer.devOutlineFrame);
        for (int i = 0; i < 6; i++) {
            final int n = i;
            add(5, () -> {
                long f = HologramRenderer.devOutlineFrame;
                check("outline drawn (sample " + n + ")", f > frameMark && HologramRenderer.devOutlineBox != null, "frame " + f + " vs " + frameMark);
                frameMark = f;
            });
        }

        // ================= 2. hover outlines one part / one group =================
        add(2, () -> check("hover the gold row", creator().devHoverPart(1), "no row"));
        add(3, () -> {
            check("hover sets the part", HologramRenderer.hoverLayer == 1, "hoverLayer=" + HologramRenderer.hoverLayer);
            AABB h = HologramRenderer.devHoverBox, all = HologramRenderer.devOutlineBox;
            check("gold box drawn round the part", h != null && all != null && h.getSize() < all.getSize() + 1e-6,
                    h + " vs " + all);
            shot("simple-i-hover.png");
        });
        // Park the virtual mouse on the top bar: with the real cursor (rig: over the world) the world hover of 1.85.0
        // would outline the part under it, which is not what this step is about.
        add(2, () -> HologramCreatorScreen.devMouseAt(1, 1));
        add(3, () -> check("hover cleared off the row", HologramRenderer.hoverLayer == -1 && HologramRenderer.hoverGroup == null,
                HologramRenderer.hoverLayer + " " + HologramRenderer.hoverGroup));
        add(2, () -> {
            HologramCreatorScreen.devHoverOff();
            check("select the diamond", creator().devClickPart(2, false), "no row");
        });
        add(4, () -> click("New group from part"));
        add(6, () -> {
            check("group made", creator().devGroups().size() == 1, creator().devGroups().toString());
            gid = creator().devGroups().isEmpty() ? "" : creator().devGroups().get(0).id();
        });
        add(2, () -> check("hover the group header", creator().devHoverGroup(gid), "no header"));
        add(3, () -> {
            check("hover sets the group", gid.equals(HologramRenderer.hoverGroup), String.valueOf(HologramRenderer.hoverGroup));
            check("gold box round the group", HologramRenderer.devHoverBox != null, "none");
        });
        add(2, HologramCreatorScreen::devHoverOff);

        // ================= 3. repeat on a part =================
        add(2, () -> {
            creator().devSelectLayer(1);
            HologramCreatorScreen.devDrawer(true);
            creator().devCollapseAll(false);
        });
        add(4, () -> boxBefore = HologramRenderer.devOutlineBox);
        typeNum("Copies", 0, "4");
        add(3, () -> check("4 copies", layer(1).repeat().count() == 4, layer(1).repeat().toString()));
        reveal("Repeat forward");
        add(3, () -> click("Repeat forward"));
        add(4, () -> {
            var r = layer(1).repeat();
            check("Forward: one block along Z", r.dx() == 0.0F && r.dy() == 0.0F && r.dz() == 1.0F, r.toString());
            AABB a = boxBefore, b = HologramRenderer.devOutlineBox;
            check("outline covers the row of copies", a != null && b != null && b.getZsize() >= a.getZsize() + 2.5,
                    a + " -> " + b);
            shot("simple-i-repeat.png");
        });
        typeNum("Delay", 0, "0.5");
        add(3, () -> check("delay 0.5 s", near(layer(1).repeat().delay(), 0.5), layer(1).repeat().toString()));
        reveal("Repeat mode Chain");
        add(3, () -> click("Repeat mode Chain"));
        add(3, () -> {
            var r = layer(1).repeat();
            check("Chain on", r.chain(), r.toString());
            check("chain: copy 0 shows at 0.2 s, copy 1 hidden", !Double.isNaN(r.time(0, 0.2)) && Double.isNaN(r.time(1, 0.2)),
                    r.time(0, 0.2) + " / " + r.time(1, 0.2));
            check("chain: copy 1 shows at 0.7 s", !Double.isNaN(r.time(1, 0.7)) && Double.isNaN(r.time(0, 0.7)),
                    r.time(0, 0.7) + " / " + r.time(1, 0.7));
            check("chain loops after 2 s", !Double.isNaN(r.time(0, 2.1)), String.valueOf(r.time(0, 2.1)));
        });
        add(2, HologramSimpleICheck::undo);
        add(3, () -> check("Chain: one undo", !layer(1).repeat().chain() && layer(1).repeat().count() == 4, layer(1).repeat().toString()));
        add(2, HologramSimpleICheck::redo);
        add(3, () -> check("Chain: redo", layer(1).repeat().chain(), layer(1).repeat().toString()));

        // ================= 4. group: repeat + stretch =================
        add(2, () -> check("select the group", creator().devClickGroup(gid, false), "no header"));
        add(4, () -> {
            HologramCreatorScreen.devDrawer(true);
            creator().devCollapseAll(false);
        });
        typeNum("Copies", 0, "3");
        add(3, () -> check("group 3 copies", group(gid) != null && group(gid).repeat().count() == 3,
                group(gid) == null ? "no group" : group(gid).repeat().toString()));
        typeNum("Stretch W", 0, "2");
        add(3, () -> check("group width 2", group(gid) != null && near(group(gid).stretchX(), 2.0),
                group(gid) == null ? "no group" : String.valueOf(group(gid).stretchX())));
        add(2, () -> shot("simple-i-group.png"));

        // ================= 5. bounds on the whole hologram =================
        add(2, () -> {
            creator().devSelectRoot();
            HologramCreatorScreen.devDrawer(true);
            creator().devCollapseAll(false);
        });
        add(4, () -> {
        });
        typeNum("Extra X", 0, "4");
        add(3, () -> check("extra range X 4", near(creator().editor().current().bounds().x(), 4.0), creator().editor().current().bounds().toString()));

        // ================= 6. pixel effects =================
        add(2, () -> {
            pixelIndex = layers().size();
            creator().editor().devAddLayer(HologramLayer.Kind.PIXEL, "campfire");
        });
        add(4, () -> {
            creator().devSelectLayer(pixelIndex);
            HologramCreatorScreen.devDrawer(true);
            creator().devCollapseAll(false);
        });
        reveal("Pixel effect: Soul fire");
        add(3, () -> click("Pixel effect: Soul fire"));
        add(3, () -> check("Soul fire picked", layer(pixelIndex).id().equals("soul-fire"), layer(pixelIndex).id()));
        typeNum("FPS", 0, "8");
        add(3, () -> check("FPS 8", "8".equals(layer(pixelIndex).props().get("fps")) || "8.0".equals(layer(pixelIndex).props().get("fps")),
                layer(pixelIndex).props().toString()));
        reveal("Play: once");
        add(3, () -> click("Play: once"));
        add(3, () -> check("play once", "once".equals(layer(pixelIndex).props().get("play")), layer(pixelIndex).props().toString()));
        reveal("Flip (on/off)");
        add(3, () -> click("Flip (on/off)"));
        add(3, () -> {
            check("flip on", "1".equals(layer(pixelIndex).props().get("flip")), layer(pixelIndex).props().toString());
            shot("simple-i-pixel.png");
        });
        for (String name : HologramLayer.PIXEL_EFFECTS)
            add(1, () -> creator().devSetLayerId(pixelIndex, name));
        add(4, () -> check("every pixel effect draws without an error", creator() != null, "screen gone"));

        // ================= 7. editor font =================
        add(2, () -> click("More:"));
        add(3, () -> {
            check("menu offers the font", creator().devHasTooltip("Editor font:"), "controls=" + creator().devTooltips());
            frameMark = creator().devFontWidth("Hologram editor");
            click("Editor font:");
        });
        add(3, () -> {
            check("font is Smooth", HologramEditorPrefs.uiFont() == 1, String.valueOf(HologramEditorPrefs.uiFont()));
            check("screen draws with the smooth font", creator().devSmoothFont(), "still the game font");
            check("smooth width differs from Minecraft's", creator().devFontWidth("Hologram editor") != frameMark,
                    creator().devFontWidth("Hologram editor") + " vs " + frameMark);
        });
        fontFits(2, "smooth");
        fontFits(3, "smooth");
        add(2, () -> guiScale(2));
        add(3, () -> click("More:"));
        add(3, () -> click("Smooth font size:"));
        add(3, () -> check("text size Large", HologramEditorPrefs.uiFontSize() == 2, String.valueOf(HologramEditorPrefs.uiFontSize())));
        add(3, () -> shot("simple-i-font-large.png"));
        add(2, () -> HologramEditorPrefs.setUiFont(1, 1));
        add(2, () -> click("More:"));
        add(3, () -> click("Editor font:"));
        add(3, () -> {
            check("font is Unicode", HologramEditorPrefs.uiFont() == 2 && creator().devSmoothFont(), String.valueOf(HologramEditorPrefs.uiFont()));
            shot("simple-i-font-unicode.png");
        });
        add(2, () -> click("More:"));
        add(3, () -> click("Editor font:"));
        add(3, () -> check("back to the Minecraft font", HologramEditorPrefs.uiFont() == 0 && !creator().devSmoothFont(),
                String.valueOf(HologramEditorPrefs.uiFont())));

        // ================= 8. Done, then the server's spec =================
        add(6, () -> {
            clientSummary = summary(creator().editor().current());
            log("client spec:\n" + clientSummary);
            click("Save and close");
        });
        add(10, () -> {
            String server = onServer(player -> Holograms.list(player.serverLevel()).stream()
                    .filter(s -> s.id().equals(hologramId)).findFirst().map(HologramSimpleICheck::summary).orElse("missing"));
            log("server spec:\n" + server);
            check("server spec equals the editor's", server.equals(clientSummary), "see the two specs above");
            check("server kept the part repeat", server.contains("rep=4/"), server);
            check("server kept the bounds", server.contains("bounds 4.0"), server);
        });
        add(30, () -> shot("simple-i-world.png"));
        add(2, HologramSimpleICheck::finish);
    }

    private static void fontFits(int scale, String name) {
        add(2, () -> guiScale(scale));
        add(3, () -> {
            creator().devSelectLayer(1);
            creator().devRecordChipFits();
            HologramCreatorScreen.devDrawer(true);
            creator().devCollapseAll(false);
        });
        add(6, () -> {
            var fits = creator().devFits();
            var bad = fits.stream().filter(f -> !f.fits()).toList();
            check("text fits at GUI " + scale + " (" + name + ")", bad.isEmpty(), bad.toString());
            check("no cut labels at GUI " + scale + " (" + name + ")", fits.stream().noneMatch(f -> f.what().endsWith("(cut)")),
                    fits.stream().filter(f -> f.what().endsWith("(cut)")).toList().toString());
            shot("simple-i-" + name + "-s" + scale + ".png");
        });
    }

    private static String summary(HologramSpec s) {
        StringBuilder b = new StringBuilder();
        b.append("bounds ").append(s.bounds().x()).append(',').append(s.bounds().y()).append(',').append(s.bounds().z()).append('\n');
        for (HologramGroup g : s.groups())
            b.append("group ").append(g.id()).append(" sx=").append(g.stretchX()).append(" rep=").append(g.repeat().count()).append('\n');
        for (HologramLayer l : s.layers()) {
            var r = l.repeat();
            b.append(l.kind()).append(' ').append(l.id()).append(" g=").append(l.groupId()).append(" rep=").append(r.count()).append('/')
                    .append(r.dx()).append(',').append(r.dy()).append(',').append(r.dz()).append('/').append(r.delay()).append('/')
                    .append(r.chain()).append(" props=").append(new java.util.TreeMap<>(l.props())).append('\n');
        }
        return b.toString();
    }

    private static void moveAndAim(Vec3 standPos, Vec3 lookTarget) {
        Vec3 eye = standPos.add(0.0, 1.62, 0.0);
        Vec3 d = lookTarget.subtract(eye);
        double horiz = Math.sqrt(d.x * d.x + d.z * d.z);
        float yaw = Mth.wrapDegrees((float) (Math.toDegrees(Math.atan2(d.z, d.x)) - 90.0));
        float pitch = Mth.clamp((float) (-Math.toDegrees(Math.atan2(d.y, horiz))), -89.0F, 89.0F);
        onServer(player -> {
            player.teleportTo(player.serverLevel(), standPos.x, standPos.y, standPos.z, yaw, pitch);
            return null;
        });
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.setPos(standPos.x, standPos.y, standPos.z);
            mc.player.setYRot(yaw);
            mc.player.yRotO = yaw;
            mc.player.setXRot(pitch);
            mc.player.xRotO = pitch;
        }
    }

    private static void edit() {
        onServer(player -> {
            player.server.getCommands().performPrefixedCommand(
                    player.createCommandSourceStack().withPermission(4), "foxstweaks hologram edit " + hologramId);
            return null;
        });
    }

    private static void finish() {
        log("passes " + passes + ", failures " + failures);
        log("RESULT " + (failures == 0 ? "PASS" : "FAIL (" + failures + ")"));
        try {
            Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-simple-i-check.txt"), REPORT);
        } catch (IOException e) {
            LOG.error("could not write the report", e);
        }
        Minecraft.getInstance().stop();
    }

    private static void add(int waitTicks, Runnable run) {
        STEPS.add(new Step(waitTicks, run));
    }

    private static <T> T onServer(Function<ServerPlayer, T> fn) {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        return server.submit(() -> fn.apply(server.getPlayerList().getPlayer(mc.player.getUUID()))).join();
    }

    private static void log(String line) {
        LOG.info("HologramSimpleICheck {}", line);
        REPORT.add(line);
    }

    private static void check(String name, boolean ok, String detail) {
        if (ok)
            passes++;
        else
            failures++;
        log((ok ? "PASS " : "FAIL ") + name + (ok ? "" : "  -> " + detail));
    }

    private static void onTick(ClientTickEvent.Post event) {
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
        if (nextAt == 0)
            nextAt = tick + STEPS.get(0).waitTicks;
        if (tick < nextAt)
            return;

        var step = STEPS.get(index++);
        try {
            step.run.run();
        } catch (Throwable t) {
            LOG.error("HologramSimpleICheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-simpleicheck";
        Path dir = mc.gameDirectory.toPath().resolve("saves").resolve(world);
        if (Files.exists(dir)) {
            try (var walk = Files.walk(dir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
            } catch (IOException ignored) {
            }
        }
        var settings = new LevelSettings(world, GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(world, settings, new WorldOptions(0L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                        .value().createWorldDimensions(),
                new TitleScreen());
    }

    private HologramSimpleICheck() {
    }
}
