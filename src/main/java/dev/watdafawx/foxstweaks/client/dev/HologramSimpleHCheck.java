package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.HologramAudioScreen;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.client.HologramEditorScale;
import dev.watdafawx.foxstweaks.client.HologramEditorPrefs;
import dev.watdafawx.foxstweaks.client.HologramGrab;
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
import net.minecraft.world.phys.BlockHitResult;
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
import java.util.Map;
import java.util.function.Function;

/**
 * Dev-only check of the batch-H simple-Creator features, through the real mouse and key path:
 * <ul>
 *   <li><b>Model height</b> typed up to 32 (clamped above it).</li>
 *   <li><b>Motion presets</b> (Coin, Float) replace the motion and keep the look FX, one undo step, and fan out to a
 *       second selected part.</li>
 *   <li><b>Mob animations on a group</b>: a group holding a mob shows its animation tiles.</li>
 *   <li><b>Revert to saved</b> in the {@code ···} menu, one undo step back.</li>
 *   <li><b>Timeline</b>: Home / End, {@code ,} / {@code .} key jumps, Shift+{@code .} 0.05 s steps, Ctrl+wheel zoom at
 *       the mouse, Shift+wheel and middle-drag pan, zoom out to the whole clip, End follows a zoomed view.</li>
 *   <li><b>Re-grab</b> a block part from a chest in the world (block, items, pose and effects kept), undo/redo, and
 *       <b>Clear data</b>.</li>
 * </ul>
 * Then text fit at GUI 2/3/4 on 1920x1080 and the server's spec after Done.
 *
 * <p>Run with {@code build.bat runHologramSimpleHCheck} on rig. Report:
 * {@code run-hologram-simple-h/foxstweaks-hologram-simple-h-check.txt}.
 */
public final class HologramSimpleHCheck {
    private static final Logger LOG = LogUtils.getLogger();
    private static final BlockPos CHEST_POS = new BlockPos(-3, -60, 1);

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
    private static float scratchScale;
    private static int undoDepth;
    private static float[] view;
    private static String clientSummary = "";
    private static HologramLayer before;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(HologramSimpleHCheck::onTick);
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

    private static void scenarios() {
        add(2, () -> {
            Minecraft mc = Minecraft.getInstance();
            try {
                mc.getWindow().setWindowed(1920, 1080);
            } catch (Throwable t) {
                LOG.warn("could not resize the window", t);
            }
            mc.resizeDisplay();
        });
        add(40, () -> onServer(player -> {
            var level = player.serverLevel();
            level.setDayTime(6000);
            level.setBlockAndUpdate(CHEST_POS, Blocks.CHEST.defaultBlockState());
            if (level.getBlockEntity(CHEST_POS) instanceof ChestBlockEntity chest) {
                chest.setItem(0, new ItemStack(Items.DIAMOND, 5));
                chest.setItem(4, new ItemStack(Items.GOLD_INGOT, 12));
            }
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
            initialCount = layers().size();
        });
        add(4, () -> click("Start: Sign"));
        add(4, () -> {
            creator().editor().devAddLayer(HologramLayer.Kind.BLOCK, "minecraft:gold_block");
            creator().editor().devAddLayer(HologramLayer.Kind.BLOCK, "minecraft:diamond_block");
            creator().editor().devAddLayer(HologramLayer.Kind.ENTITY, "minecraft:pig");
        });
        add(6, () -> check("four parts", layers().size() == 4, layers().toString()));

        // ================= 1. model height up to 32 =================
        add(2, () -> {
            countBefore = layers().size();
            creator().editor().devAddLayer(HologramLayer.Kind.MODEL, "0".repeat(64));
        });
        add(4, () -> {
            check("model part added", layers().size() == countBefore + 1, layers().toString());
            creator().devSelectLayer(countBefore);
            HologramCreatorScreen.devDrawer(true);
            creator().devCollapseAll(false);
        });
        add(4, () -> check("reveal Tall", creator().devRevealNumber("Tall", 0), "sliders=" + creator().devNumberSliders("Tall")));
        add(3, () -> check("Height: double-click opens the box", creator().devOpenNumber("Tall", 0, false) && creator().devNumberOpen(),
                "tooltips=" + creator().devTooltips()));
        add(2, () -> creator().devNumberType("30"));
        add(2, () -> creator().devNumberKey(GLFW.GLFW_KEY_ENTER));
        add(3, () -> check("model height typed to 30 (over the old 16 cap)", near(layer(countBefore).model().height(), 30),
                String.valueOf(layer(countBefore).model().height())));
        add(2, () -> check("Height: right-click opens the box", creator().devOpenNumber("Tall", 0, true), "no box"));
        add(2, () -> creator().devNumberType("50"));
        add(2, () -> creator().devNumberKey(GLFW.GLFW_KEY_ENTER));
        add(3, () -> {
            check("model height 50 clamps to 32", near(layer(countBefore).model().height(), 32), String.valueOf(layer(countBefore).model().height()));
            check("clamp toast", String.valueOf(creator().devToast()).contains("limited"), String.valueOf(creator().devToast()));
            shot("simple-h-model.png");
        });
        add(2, HologramSimpleHCheck::undo);
        add(3, () -> check("height: one undo back to 30", near(layer(countBefore).model().height(), 30), String.valueOf(layer(countBefore).model().height())));
        add(2, HologramSimpleHCheck::undo);
        add(2, HologramSimpleHCheck::undo);
        add(4, () -> check("model part gone after undoing its add", layers().size() == countBefore, layers().toString()));

        // ================= 2. motion presets =================
        add(2, () -> {
            creator().devSelectLayer(1);
            HologramCreatorScreen.devDrawer(true);
            creator().devCollapseAll(false);
        });
        add(4, () -> creator().devSetEffects(tintSpin()));
        add(4, () -> check("gold has TINT + SPIN", types(layer(1).effects()).equals("[TINT, SPIN]"), types(layer(1).effects())));
        reveal("Motion preset: Coin");
        add(3, () -> click("Motion preset: Coin"));
        add(3, () -> {
            check("Coin: motion replaced, TINT kept", types(layer(1).effects()).equals("[TINT, SPIN, BOB]"), types(layer(1).effects()));
            check("Coin: TINT colour kept", layer(1).effects().get(0).color() == 0xFF2040, Integer.toHexString(layer(1).effects().get(0).color()));
            check("Coin: motion equals the preset", layer(1).effects().subList(1, layer(1).effects().size()).equals(HologramEffect.preset("Coin")),
                    layer(1).effects().toString());
            check("Coin chip shown", creator().devHasTooltip("Motion preset: Coin"), "no chip");
            shot("simple-h-motion.png");
        });
        add(2, HologramSimpleHCheck::undo);
        add(3, () -> check("Coin: one undo", types(layer(1).effects()).equals("[TINT, SPIN]"), types(layer(1).effects())));
        add(2, HologramSimpleHCheck::redo);
        add(3, () -> check("Coin: redo", types(layer(1).effects()).equals("[TINT, SPIN, BOB]"), types(layer(1).effects())));
        // fan-out: gold (primary) + diamond selected, Float on both; diamond has no FX and gets only the motion
        add(2, () -> check("Shift-click the diamond part", creator().devClickPart(2, true), "no row"));
        add(4, () -> {
            HologramCreatorScreen.devDrawer(true);
            creator().devCollapseAll(false);
        });
        reveal("Motion preset: Float");
        add(3, () -> click("Motion preset: Float"));
        add(3, () -> {
            check("Float on the primary keeps its TINT", types(layer(1).effects()).equals("[TINT, BOB, SWAY]"), types(layer(1).effects()));
            check("Float fans out to the second part", types(layer(2).effects()).equals("[BOB, SWAY]"), types(layer(2).effects()));
        });
        add(2, HologramSimpleHCheck::undo);
        add(3, () -> check("Float: one undo restores both", types(layer(1).effects()).equals("[TINT, SPIN, BOB]") && layer(2).effects().isEmpty(),
                types(layer(1).effects()) + " / " + types(layer(2).effects())));
        add(2, () -> creator().devClickPart(1, false));

        // ================= 3. mob animations on a group =================
        add(4, () -> check("select the pig", creator().devClickPart(3, false), "no row"));
        add(4, () -> click("New group from part"));
        add(6, () -> {
            check("group made", creator().devGroups().size() == 1, creator().devGroups().toString());
            gid = creator().devGroups().isEmpty() ? "" : creator().devGroups().get(0).id();
            check("pig is in it", gid.equals(layer(3).groupId()), layer(3).groupId());
        });
        add(2, () -> check("select the group", creator().devClickGroup(gid, false), "no header"));
        add(4, () -> {
            HologramCreatorScreen.devDrawer(true);
            creator().devCollapseAll(false);
        });
        add(4, () -> check("group drawer offers motion presets", creator().devHasTooltip("Motion preset: Hop"), "controls=" + creator().devTooltips()));
        add(2, () -> check("group drawer offers the pig's Walk tile", creator().devClickTile(HologramEffect.Type.WALK), "controls=" + creator().devTooltips()));
        add(4, () -> {
            HologramGroup g = group(gid);
            check("Walk lands on the group", g != null && types(g.effects()).contains("WALK"), g == null ? "no group" : types(g.effects()));
            shot("simple-h-group.png");
        });
        add(2, HologramSimpleHCheck::undo);
        add(4, () -> check("Walk: one undo", group(gid) != null && !types(group(gid).effects()).contains("WALK"),
                group(gid) == null ? "no group" : types(group(gid).effects())));

        // ================= 4. revert to saved =================
        add(2, () -> {
            countBefore = layers().size();
            click("More:");
        });
        add(4, () -> {
            check("menu shows Revert to saved", creator().devHasTooltip("Revert to saved:"), "controls=" + creator().devTooltips());
            shot("simple-h-menu.png");
            click("Revert to saved");
        });
        add(4, () -> {
            check("revert: parts back to the saved count", layers().size() == initialCount, layers().size() + " vs " + initialCount);
            check("revert: groups gone", creator().devGroups().isEmpty(), creator().devGroups().toString());
            check("revert toast", String.valueOf(creator().devToast()).contains("Reverted"), String.valueOf(creator().devToast()));
        });
        add(2, HologramSimpleHCheck::undo);
        add(4, () -> {
            check("revert: one undo brings every edit back", layers().size() == countBefore && group(gid) != null,
                    layers().size() + " groups " + creator().devGroups());
            check("revert: the gold part kept its FX", types(layer(1).effects()).equals("[TINT, SPIN, BOB]"), types(layer(1).effects()));
        });

        // ================= 5. timeline jumps, zoom and pan =================
        add(2, () -> creator().devSelectLayer(1));
        add(3, () -> click("Timeline (off)"));
        add(4, () -> check("strip opens", creator().devTimelineOpen(), "closed"));
        add(2, () -> key(GLFW.GLFW_KEY_HOME, 0));
        add(2, () -> check("Home: playhead at 0", near(now(), 0), String.valueOf(now())));
        add(2, () -> key(GLFW.GLFW_KEY_K, 0));
        add(2, () -> {
            for (int i = 0; i < 20; i++)
                key(GLFW.GLFW_KEY_PERIOD, GLFW.GLFW_MOD_SHIFT);
        });
        add(2, () -> check("Shift+. x20: playhead at 1.0", near(now(), 1.0), String.valueOf(now())));
        add(2, () -> key(GLFW.GLFW_KEY_COMMA, GLFW.GLFW_MOD_SHIFT));
        add(2, () -> check("Shift+,: back 0.05", near(now(), 0.95), String.valueOf(now())));
        add(2, () -> key(GLFW.GLFW_KEY_PERIOD, GLFW.GLFW_MOD_SHIFT));
        add(2, () -> key(GLFW.GLFW_KEY_K, 0));
        add(3, () -> check("two key columns", creator().devTimeline() != null && creator().devTimeline().tracks().stream()
                .allMatch(t -> t.keys().size() == 2), String.valueOf(creator().devTimeline())));
        add(2, () -> key(GLFW.GLFW_KEY_END, 0));
        add(2, () -> {
            float len = creator().devTimeline().length();
            check("End: playhead at the clip end", near(now(), len), now() + " vs " + len);
        });
        add(2, () -> key(GLFW.GLFW_KEY_COMMA, 0));
        add(2, () -> check(", jumps back to the key at 1.0", near(now(), 1.0), String.valueOf(now())));
        add(2, () -> key(GLFW.GLFW_KEY_COMMA, 0));
        add(2, () -> check(", again jumps to the key at 0", near(now(), 0), String.valueOf(now())));
        add(2, () -> key(GLFW.GLFW_KEY_COMMA, 0));
        add(2, () -> check(", with no key before: toast, playhead stays", near(now(), 0)
                && String.valueOf(creator().devToast()).contains("No key before"), now() + " " + creator().devToast()));
        add(2, () -> key(GLFW.GLFW_KEY_PERIOD, 0));
        add(2, () -> check(". jumps to the key at 1.0", near(now(), 1.0), String.valueOf(now())));
        add(2, () -> key(GLFW.GLFW_KEY_PERIOD, 0));
        add(2, () -> check(". with no key after: toast, playhead stays", near(now(), 1.0)
                && String.valueOf(creator().devToast()).contains("No key after"), now() + " " + creator().devToast()));
        // Ctrl+wheel zooms at the mouse
        add(2, () -> {
            check("not zoomed at first", !creator().devZoomed(), java.util.Arrays.toString(creator().devView()));
            HologramCreatorScreen.devCtrl(true);
            check("Ctrl+wheel over the ruler", creator().devWheel("Scrub:", 1, 0.5), "no ruler");
            HologramCreatorScreen.devCtrl(false);
        });
        add(2, () -> {
            float len = creator().devTimeline().length();
            float[] v = creator().devView();
            check("Ctrl+wheel zooms in", creator().devZoomed() && near(v[1] - v[0], len * 0.8), java.util.Arrays.toString(v) + " len " + len);
            check("zoom keeps the time under the mouse", near((v[0] + v[1]) / 2.0, len / 2.0), java.util.Arrays.toString(v));
            check("zoom does not move the playhead", near(now(), 1.0), String.valueOf(now()));
            view = v;
            shot("simple-h-zoom.png");
        });
        add(2, () -> {
            HologramCreatorScreen.devShift(true);
            check("Shift+wheel over the ruler", creator().devWheel("Scrub:", -1, 0.5), "no ruler");
            HologramCreatorScreen.devShift(false);
        });
        add(2, () -> {
            float[] v = creator().devView();
            check("Shift+wheel pans later", v[0] > view[0] + 0.01 && near(v[1] - v[0], view[1] - view[0]), java.util.Arrays.toString(view) + " -> " + java.util.Arrays.toString(v));
            view = v;
        });
        add(2, () -> check("middle-drag on the ruler", creator().devMiddleDrag("Scrub:", 0.3, 0.6), "no pan started"));
        add(2, () -> {
            float[] v = creator().devView();
            check("middle-drag right pans earlier", v[0] < view[0] - 0.01 && near(v[1] - v[0], view[1] - view[0]),
                    java.util.Arrays.toString(view) + " -> " + java.util.Arrays.toString(v));
            check("pan does not move the playhead", near(now(), 1.0), String.valueOf(now()));
        });
        // zoom far in, End follows the view
        add(2, () -> {
            HologramCreatorScreen.devCtrl(true);
            for (int i = 0; i < 6; i++)
                creator().devWheel("Scrub:", 1, 0.1);
            HologramCreatorScreen.devCtrl(false);
        });
        add(2, () -> key(GLFW.GLFW_KEY_END, 0));
        add(2, () -> {
            float[] v = creator().devView();
            float len = creator().devTimeline().length();
            check("End scrolls a zoomed view to the playhead", creator().devZoomed() && v[1] >= len - 0.01 && now() >= v[0],
                    java.util.Arrays.toString(v) + " now " + now());
        });
        add(2, () -> {
            HologramCreatorScreen.devCtrl(true);
            for (int i = 0; i < 12; i++)
                creator().devWheel("Scrub:", -1, 0.5);
            HologramCreatorScreen.devCtrl(false);
        });
        add(2, () -> check("Ctrl+wheel out to the whole clip resets the zoom", !creator().devZoomed(), java.util.Arrays.toString(creator().devView())));
        add(2, () -> {
            check("plain wheel still scrubs", creator().devWheel("Scrub:", -1, 0.5), "no ruler");
        });
        add(2, () -> check("plain wheel moved the playhead by 0.1", Math.abs(now() - (creator().devTimeline().length() - 0.1)) < 0.011, String.valueOf(now())));
        add(2, () -> click("Timeline (on)"));
        add(4, () -> check("strip closes", !creator().devTimelineOpen(), "open"));

        // ================= 6. Re-grab and Clear data =================
        add(2, () -> {
            creator().devSelectLayer(1);
            HologramCreatorScreen.devDrawer(true);
            creator().devCollapseAll(false);
        });
        reveal("Re-grab");
        add(3, () -> {
            before = layer(1);
            check("gold part has no saved data", before.data().isEmpty(), before.data().toString());
            check("No data chip shown", creator().devHasTooltip("No data:"), "controls=" + creator().devTooltips());
            click("Re-grab");
        });
        add(3, () -> {
            check("Re-grab enters grab mode", HologramGrab.isActive(), "inactive");
            check("grab mode hides the editor", Minecraft.getInstance().screen == null, String.valueOf(Minecraft.getInstance().screen));
            moveAndAim(new Vec3(-2.5, -60.0, 4.5), Vec3.atCenterOf(CHEST_POS));
        });
        add(8, () -> {
            check("aiming at the chest", HologramGrab.currentHit() instanceof BlockHitResult b && b.getBlockPos().equals(CHEST_POS),
                    String.valueOf(HologramGrab.currentHit()));
            shot("simple-h-regrab-hud.png");
            check("grab dispatched", HologramGrab.triggerGrab(false), "not dispatched");
        });
        add(14, () -> {
            check("back in the Creator", creator() != null && !HologramGrab.isActive(), String.valueOf(Minecraft.getInstance().screen));
            if (creator() == null)
                return;
            HologramLayer now = layer(1);
            check("Re-grab: no new part", layers().size() == countBefore, layers().size() + " vs " + countBefore);
            check("Re-grab: part is now a chest", now.id().equals("minecraft:chest"), now.id());
            check("Re-grab: chest items copied", now.data().contains("Items"), now.data().toString());
            check("Re-grab: pose kept", near(now.offsetX(), before.offsetX()) && near(now.offsetY(), before.offsetY())
                    && near(now.offsetZ(), before.offsetZ()) && near(now.scale(), before.scale()) && near(now.yaw(), before.yaw()),
                    now + " vs " + before);
            check("Re-grab: effects kept", now.effects().equals(before.effects()), types(now.effects()));
            check("Re-grab: uid kept (timeline tracks stay)", now.uid().equals(before.uid()), now.uid() + " vs " + before.uid());
            HologramCreatorScreen.devDrawer(true);
            creator().devCollapseAll(false);
        });
        add(4, () -> {
            check("Clear data chip shows the size", creator().devHasTooltip("Clear data:"), "controls=" + creator().devTooltips());
            shot("simple-h-regrab.png");
        });
        add(2, HologramSimpleHCheck::undo);
        add(3, () -> check("Re-grab: one undo gives the gold block back", layer(1).id().equals("minecraft:gold_block") && layer(1).data().isEmpty(),
                layer(1).id() + " " + layer(1).data()));
        add(2, HologramSimpleHCheck::redo);
        add(3, () -> check("Re-grab: redo", layer(1).id().equals("minecraft:chest") && layer(1).data().contains("Items"), layer(1).id()));
        reveal("Clear data:");
        add(3, () -> click("Clear data:"));
        add(3, () -> {
            check("Clear data empties the saved contents", layer(1).data().isEmpty() && layer(1).id().equals("minecraft:chest"),
                    layer(1).id() + " " + layer(1).data());
            check("Clear data toast", String.valueOf(creator().devToast()).contains("Cleared"), String.valueOf(creator().devToast()));
        });
        add(2, HologramSimpleHCheck::undo);
        add(3, () -> check("Clear data: one undo", layer(1).data().contains("Items"), layer(1).data().toString()));
        add(2, () -> onServer(player -> {
            player.teleportTo(player.serverLevel(), 0.5, -60.0, 5.5, 180.0F, 0.0F);
            return null;
        }));

        // ================= 6b. batch 2: part names, SIZE & STRETCH, audio scroll, auto scale =================
        add(2, () -> {
            check("auto scale 1920x1080 = 2", HologramEditorScale.autoScale(1920, 1080) == 2, String.valueOf(HologramEditorScale.autoScale(1920, 1080)));
            check("auto scale 3840x2160 = 5", HologramEditorScale.autoScale(3840, 2160) == 5, String.valueOf(HologramEditorScale.autoScale(3840, 2160)));
            check("auto scale 1280x720 = 1", HologramEditorScale.autoScale(1280, 720) == 1, String.valueOf(HologramEditorScale.autoScale(1280, 720)));
            creator().devSelectLayer(1);
            creator().devRenamePart(1);
        });
        add(2, () -> {
            check("rename box opens on a part", creator().devRenaming(), "not renaming");
            creator().devTypeRename("Treasure");
        });
        add(3, () -> {
            check("part renamed", "Treasure".equals(layer(1).name()), String.valueOf(layer(1).name()));
            check("rename toast", String.valueOf(creator().devToast()).contains("Renamed"), String.valueOf(creator().devToast()));
            check("renamed part shows its name", "Treasure".equals(layer(1).shortName()), layer(1).shortName());
        });
        add(2, HologramSimpleHCheck::undo);
        add(3, () -> check("rename: one undo", layer(1).name().isEmpty(), layer(1).name()));
        add(2, HologramSimpleHCheck::redo);
        add(3, () -> {
            check("rename: redo", "Treasure".equals(layer(1).name()), layer(1).name());
            creator().devRenamePart(1);
        });
        add(2, () -> key(GLFW.GLFW_KEY_ESCAPE, 0));
        add(3, () -> {
            check("Esc cancels a rename", !creator().devRenaming() && "Treasure".equals(layer(1).name()), layer(1).name());
            creator().devSelectLayer(1);
        });
        add(2, () -> key(GLFW.GLFW_KEY_F2, 0));
        add(2, () -> {
            check("F2 renames the selected part", creator().devRenaming(), "not renaming");
            key(GLFW.GLFW_KEY_ESCAPE, 0);
        });
        add(3, () -> {
            countBefore = layers().size();
            creator().devSelectLayer(1);
            key(GLFW.GLFW_KEY_D, GLFW.GLFW_MOD_CONTROL);
        });
        add(3, () -> {
            check("duplicate adds a part", layers().size() == countBefore + 1, layers().size() + " vs " + countBefore);
            check("duplicate gets a numbered name", layers().stream().anyMatch(l -> "Treasure 2".equals(l.name())),
                    layers().stream().map(HologramLayer::name).toList().toString());
        });
        add(2, HologramSimpleHCheck::undo);
        add(3, () -> {
            check("duplicate: one undo", layers().size() == countBefore, String.valueOf(layers().size()));
            creator().devSelectLayer(1);
        });
        reveal("Part size");
        add(3, () -> {
            check("SIZE & STRETCH: width row", creator().devHasTooltip("Stretch W"), "controls=" + creator().devTooltips());
            check("SIZE & STRETCH: depth row on a block", creator().devHasTooltip("Stretch D"), "controls=" + creator().devTooltips());
            check("SIZE & STRETCH: Glow chip moved there", creator().devHasTooltip("Glow (on/off)"), "controls=" + creator().devTooltips());
        });
        add(2, () -> guiScale(4));
        reveal("Every value");
        add(3, () -> click("Every value"));
        add(6, () -> {
            var p = Minecraft.getInstance().screen instanceof HologramAudioScreen a ? a : null;
            check("audio panel opens at GUI 4", p != null, String.valueOf(Minecraft.getInstance().screen));
            if (p != null)
                check("audio preset Dance (fills the panel)", p.devClick("preset Dance"), "no control");
        });
        add(6, () -> {
            var p = Minecraft.getInstance().screen instanceof HologramAudioScreen a ? a : null;
            if (p != null) {
                check("audio body scrolls at GUI 4", p.devBodyMax() > 0, "bodyMax=" + p.devBodyMax() + " mods=" + p.devMods().size());
                check("audio body scroll moves", p.devScrollBody(40) > 0, "offset 0");
                shot("simple-h-audio-gui4.png");
                check("audio Back", p.devClick("back"), "no Back control");
            }
        });
        add(4, () -> {
            check("Back returns to the Creator", creator() != null, String.valueOf(Minecraft.getInstance().screen));
            guiScale(2);
        });

        // ================= 7. text fit at GUI 2/3/4 =================
        fitsAt(2);
        fitsAt(3);
        fitsAt(4);
        add(2, () -> guiScale(2));

        // ================= 7b. Delete inside the timeline never removes a part =================
        add(2, () -> click("Timeline (off)"));
        add(3, () -> {
            countBefore = layers().size();
            creator().devClearKeySelection();
            key(GLFW.GLFW_KEY_DELETE, 0);
        });
        add(3, () -> {
            check("Delete with the strip open and no key picked keeps every part", layers().size() == countBefore,
                    layers().size() + " vs " + countBefore);
            check("Delete with no key picked says why", String.valueOf(creator().devToast()).contains("No key selected"),
                    String.valueOf(creator().devToast()));
            click("Timeline (on)");
        });

        // ================= 7d. batch 3: safer keys, part menu, one undo per wheel burst, plain names =================
        add(2, () -> {
            HologramCreatorScreen.devDrawer(false);
            creator().devSelectLayer(0);
        });
        add(2, () -> {
            countBefore = layers().size();
            key(GLFW.GLFW_KEY_BACKSPACE, 0);
        });
        add(3, () -> {
            check("Backspace never removes a part", layers().size() == countBefore, layers().size() + " vs " + countBefore);
            key(GLFW.GLFW_KEY_1, 0);
        });
        add(2, () -> {
            check("key 1 picks Move", creator().devGizmoMode().equals("MOVE"), creator().devGizmoMode());
            key(GLFW.GLFW_KEY_1, 0);
        });
        add(2, () -> {
            check("key 1 again hides the handles", creator().devGizmoMode().equals("OFF"), creator().devGizmoMode());
            key(GLFW.GLFW_KEY_4, 0);
        });
        add(2, () -> {
            check("key 4 no longer switches the gizmo", creator().devGizmoMode().equals("OFF"), creator().devGizmoMode());
            key(GLFW.GLFW_KEY_2, 0);
        });
        add(2, () -> {
            check("key 2 picks Rotate", creator().devGizmoMode().equals("ROTATE"), creator().devGizmoMode());
            key(GLFW.GLFW_KEY_2, 0);
            check("part row right-click", creator().devPressPart(0, false, 1), "no part row");
        });
        add(3, () -> {
            check("right-click opens the part menu", creator().devCtxMenuOpen(), "closed");
            check("the menu has Remove", creator().devHasTooltip("Menu: Remove"), "controls=" + creator().devTooltips());
            check("and nothing was removed", layers().size() == countBefore, String.valueOf(layers().size()));
            shot("simple-h-part-menu.png");
            key(GLFW.GLFW_KEY_ESCAPE, 0);
        });
        add(3, () -> {
            check("Esc closes the part menu and stays in the editor", creator() != null && !creator().devCtxMenuOpen(),
                    String.valueOf(Minecraft.getInstance().screen));
            HologramCreatorScreen.devDrawer(true);
        });
        reveal("Part size");
        add(2, () -> {
            scratchScale = layer(0).scale();
            undoDepth = creator().devUndoDepth();
            for (int i = 0; i < 3; i++)
                creator().devWheel("Part size", 1, 0.5);
        });
        add(3, () -> {
            check("three wheel notches change the size", Math.abs(layer(0).scale() - scratchScale) > 1e-4, layer(0).scale() + " vs " + scratchScale);
            check("three quick wheel notches are one undo step", creator().devUndoDepth() == undoDepth + 1,
                    creator().devUndoDepth() + " vs " + undoDepth);
            undo();
        });
        add(3, () -> {
            check("one undo takes all three notches back", Math.abs(layer(0).scale() - scratchScale) < 1e-4, layer(0).scale() + " vs " + scratchScale);
            redo();
            HologramCreatorScreen.devDrawer(false);
            String n = HologramLayer.text("[c=FF3030]OPEN[/c]\\nlate", Map.of(), 0).shortName();
            check("text part names drop markup and line breaks", n.equals("OPEN late"), n);
        });

        // ================= 7c. Esc with changes asks first =================
        add(2, () -> HologramCreatorScreen.devDrawer(false)); // Esc closes an open drawer first
        add(3, () -> {
            check("editor counts as changed", creator().devDirty(), "clean");
            key(GLFW.GLFW_KEY_ESCAPE, 0);
        });
        add(3, () -> {
            check("Esc with changes opens the discard prompt", creator() != null && creator().devConfirmDiscard(),
                    String.valueOf(Minecraft.getInstance().screen));
            check("prompt shows Keep editing", creator().devHasTooltip("Keep editing"), "controls=" + creator().devTooltips());
            shot("simple-h-discard.png");
            creator().devClick("Timeline (off)", 0); // lands on the bar under the prompt
            check("other controls are dead under the prompt", !creator().devTimelineOpen() && creator().devConfirmDiscard(),
                    "timeline=" + creator().devTimelineOpen());
            key(GLFW.GLFW_KEY_ESCAPE, 0);
        });
        add(3, () -> {
            check("Esc in the prompt keeps editing", creator() != null && !creator().devConfirmDiscard(), String.valueOf(Minecraft.getInstance().screen));
            click("Cancel:");
        });
        add(3, () -> {
            check("Cancel with changes opens the prompt too", creator() != null && creator().devConfirmDiscard(), "no prompt");
            click("Keep editing");
        });
        add(3, () -> {
            check("Keep editing closes the prompt", creator() != null && !creator().devConfirmDiscard(), "still up");
            key(GLFW.GLFW_KEY_ESCAPE, 0);
        });

        // ================= 8. Enter in the prompt saves, then the server's spec =================
        add(6, () -> {
            clientSummary = summary(creator().editor().current());
            log("client spec:\n" + clientSummary);
            check("prompt up before Enter", creator().devConfirmDiscard(), "no prompt");
            key(GLFW.GLFW_KEY_ENTER, 0);
        });
        add(10, () -> {
            String server = onServer(player -> Holograms.list(player.serverLevel()).stream()
                    .filter(s -> s.id().equals(hologramId)).findFirst().map(HologramSimpleHCheck::summary).orElse("missing"));
            log("server spec:\n" + server);
            check("server spec equals the editor's", server.equals(clientSummary), "see the two specs above");
            check("server kept the chest's items", server.contains("minecraft:chest") && server.contains("items=true"), server);
        });
        add(30, () -> shot("simple-h-world.png"));
        add(2, HologramSimpleHCheck::finish);
    }

    private static void fitsAt(int scale) {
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
            check("text fits at GUI " + scale, bad.isEmpty(), bad.toString());
            check("no cut labels at GUI " + scale, fits.stream().noneMatch(f -> f.what().endsWith("(cut)")),
                    fits.stream().filter(f -> f.what().endsWith("(cut)")).toList().toString());
            check("motion presets drawn at GUI " + scale, creator().devHasTooltip("Motion preset: Float"), "controls=" + creator().devTooltips());
            check("Re-grab drawn at GUI " + scale, creator().devHasTooltip("Re-grab"), "controls=" + creator().devTooltips());
            int real = (int) Minecraft.getInstance().getWindow().getGuiScale();
            check("real GUI scale " + scale, real == scale, "scale=" + real);
            shot("simple-h-s" + scale + ".png");
        });
    }

    private static String summary(HologramSpec s) {
        StringBuilder b = new StringBuilder();
        b.append("groups ").append(HologramGroup.listToTag(s.groups())).append('\n');
        b.append("timeline ").append(s.timeline() == null ? "none" : s.timeline().toTag()).append('\n');
        for (HologramLayer l : s.layers()) {
            b.append(l.kind()).append(' ').append(l.id()).append(" g=").append(l.groupId()).append(" scale=").append(l.scale())
                    .append(" pos=").append(l.offsetX()).append(",").append(l.offsetY()).append(",").append(l.offsetZ())
                    .append(" name=").append(l.name()).append(" items=").append(l.data().contains("Items")).append(" fx=");
            for (HologramEffect e : l.effects())
                b.append(e.type()).append(':').append(e.strength()).append(':').append(Integer.toHexString(e.color())).append(';');
            b.append('\n');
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
            Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-simple-h-check.txt"), REPORT);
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
        LOG.info("HologramSimpleHCheck {}", line);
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
            LOG.error("HologramSimpleHCheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-simplehcheck";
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

    private HologramSimpleHCheck() {
    }
}
