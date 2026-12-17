package dev.watdafawx.foxstweaks.client;

import com.mojang.blaze3d.platform.Window;
import dev.watdafawx.foxstweaks.client.tagbus.TagBusEditorPrefs;
import dev.watdafawx.foxstweaks.client.tagbus.TagBusEditorScreen;
import dev.watdafawx.foxstweaks.client.datawb.WorkbenchSubScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * A GUI scale for the hologram editor that is separate from the game's. Someone who likes scale 3 for vanilla menus can
 * still edit at 2, where the three panels have room. The preference is {@link HologramEditorPrefs#guiScale()}:
 * {@link #AUTO} (the default) picks the largest scale that leaves the editor at least {@link #FIT_W} x {@link #FIT_H}
 * GUI pixels, 0 follows the game, 1-4 is a fixed scale (the window still caps it to what fits, like the vanilla option).
 *
 * <p>Minecraft keeps one scale on the window, so this swaps it while an editor screen is open: the opening event runs
 * before the new screen lays itself out (so it starts at the right size) and puts the vanilla scale back on the way
 * out. A tick check covers a window resize or an options change, which reset the scale underneath the editor.
 *
 * <p>The Data Workbench uses the same mechanism with its own preference ({@link DataWorkbenchPrefs#guiScale()}) and its
 * own Auto size ({@link #WB_FIT_W} x {@link #WB_FIT_H}).
 */
public final class HologramEditorScale {
    public static final int MAX = 4;
    public static final int AUTO = -1;
    /** The smallest editor, in GUI pixels, that Auto keeps: parts list, drawer and dock with the hologram between. */
    static final int FIT_W = 640, FIT_H = 400;
    /** Auto for the Data Workbench: its panel is at most 500 wide, plus margins. */
    static final int WB_FIT_W = 720, WB_FIT_H = 420;
    /** Auto for the tag bus editor: editor + chips on the left, preview and suggestions on the right. */
    static final int TAG_FIT_W = 520, TAG_FIT_H = 330;
    /** Auto for the Spawn Ward screen: 344x238 panel plus comfortable margins. */
    static final int WARD_FIT_W = 400, WARD_FIT_H = 270;

    private HologramEditorScale() {
    }

    public static void init() {
        dev.watdafawx.foxstweaks.client.kit.KitPopovers.init();
        NeoForge.EVENT_BUS.addListener(HologramEditorScale::onScreenOpening);
        NeoForge.EVENT_BUS.addListener(HologramEditorScale::onClientTick);
    }

    public static boolean isEditor(Screen s) {
        return s instanceof HologramChatScreen || s instanceof HologramPickerScreen
                || s instanceof HologramAssetScreen || s instanceof HologramTrimScreen
                || s instanceof HologramCreatorScreen || s instanceof HologramNearbyScreen
                || s instanceof HologramAudioScreen || s instanceof HologramAudioSettingsScreen;
    }

    /** Screens whose scale this class manages (hologram editors, Data Workbench, Tick Monitor, Tag Bus, Spawn Ward). */
    private static boolean ownScale(Screen s) {
        return isEditor(s) || s instanceof DataWorkbenchScreen || s instanceof WorkbenchSubScreen
                || s instanceof EntityMonitorScreen || s instanceof TagBusEditorScreen
                || s instanceof SpawnWardScreen || s instanceof dev.watdafawx.foxstweaks.client.kit.KitScaled;
    }

    /** What the window's scale should be for the given screen. */
    private static double target(Minecraft mc, Screen s) {
        Window w = mc.getWindow();
        if (s instanceof dev.watdafawx.foxstweaks.client.kit.KitScaled ks) {
            var binding = ks.scaleBinding();
            int pref = binding.get();
            if (pref == AUTO)
                return binding.autoScale(w.getWidth(), w.getHeight());
            return w.calculateScale(pref > 0 ? pref : mc.options.guiScale().get(), mc.isEnforceUnicode());
        }
        if (s instanceof SpawnWardScreen) {
            int wp = SpawnWardScreen.savedGuiScale();
            if (wp == AUTO)
                return autoScale(w.getWidth(), w.getHeight(), WARD_FIT_W, WARD_FIT_H);
            return w.calculateScale(wp > 0 ? wp : mc.options.guiScale().get(), mc.isEnforceUnicode());
        }
        if (s instanceof TagBusEditorScreen) {
            int tp = TagBusEditorPrefs.guiScale();
            if (tp == AUTO)
                return autoScale(w.getWidth(), w.getHeight(), TAG_FIT_W, TAG_FIT_H);
            return w.calculateScale(tp > 0 ? tp : mc.options.guiScale().get(), mc.isEnforceUnicode());
        }
        // The recipe studio's screens open from the workbench and keep its scale, so switching does not jump.
        boolean wb = s instanceof DataWorkbenchScreen || s instanceof WorkbenchSubScreen || s instanceof EntityMonitorScreen;
        int pref = s instanceof EntityMonitorScreen ? EntityMonitorPrefs.guiScale() : wb ? DataWorkbenchPrefs.guiScale() : isEditor(s) ? HologramEditorPrefs.guiScale() : 0;
        if (pref == AUTO)
            return wb ? autoScale(w.getWidth(), w.getHeight(), WB_FIT_W, WB_FIT_H) : autoScale(w.getWidth(), w.getHeight());
        int option = pref > 0 ? pref : mc.options.guiScale().get();
        return w.calculateScale(option, mc.isEnforceUnicode());
    }

    private static void onScreenOpening(ScreenEvent.Opening event) {
        Minecraft mc = Minecraft.getInstance();
        Window w = mc.getWindow();
        double want = target(mc, event.getNewScreen());
        if (w.getGuiScale() != want)
            w.setGuiScale(want);
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        Screen s = mc.screen;
        Window w = mc.getWindow();
        if (s == null || !ownScale(s)) {
            // Closing to the world fires no Opening event, so the HUD would keep the editor's scale until a resize.
            if (s == null && w.getGuiScale() != target(mc, null))
                mc.resizeDisplay();
            return;
        }
        double want = target(mc, s);
        if (w.getGuiScale() != want) {
            w.setGuiScale(want);
            s.resize(mc, w.getGuiScaledWidth(), w.getGuiScaledHeight());
        }
    }

    /** Largest whole scale with at least {@link #FIT_W} x {@link #FIT_H} GUI pixels; never below 1. */
    public static int autoScale(int framebufferW, int framebufferH) {
        return autoScale(framebufferW, framebufferH, FIT_W, FIT_H);
    }

    /** Largest whole scale with at least {@code fitW} x {@code fitH} GUI pixels; never below 1. */
    public static int autoScale(int framebufferW, int framebufferH, int fitW, int fitH) {
        int s = 1;
        while (s < 8 && framebufferW / (s + 1) >= fitW && framebufferH / (s + 1) >= fitH)
            s++;
        return s;
    }

    /** The scale the Data Workbench's Auto would pick for this window. */
    public static int workbenchAuto() {
        Window w = Minecraft.getInstance().getWindow();
        return autoScale(w.getWidth(), w.getHeight(), WB_FIT_W, WB_FIT_H);
    }

    /** The scale the tag bus editor's Auto would pick for this window. */
    public static int tagBusAuto() {
        Window w = Minecraft.getInstance().getWindow();
        return autoScale(w.getWidth(), w.getHeight(), TAG_FIT_W, TAG_FIT_H);
    }

    /** The scale the Spawn Ward screen's Auto would pick for this window. */
    public static int spawnWardAuto() {
        Window w = Minecraft.getInstance().getWindow();
        return autoScale(w.getWidth(), w.getHeight(), WARD_FIT_W, WARD_FIT_H);
    }

    /** The largest scale the window allows (what the vanilla option calls Auto). */
    public static int windowMax() {
        Minecraft mc = Minecraft.getInstance();
        return mc.getWindow().calculateScale(0, mc.isEnforceUnicode());
    }

    /** Cycles Auto, Game, 1, 2, 3, 4 and applies it to the open editor at once. */
    public static void cycle() {
        int next = HologramEditorPrefs.guiScale() + 1;
        HologramEditorPrefs.setGuiScale(next > MAX ? AUTO : next);
        apply();
    }

    public static void apply() {
        Minecraft mc = Minecraft.getInstance();
        Screen s = mc.screen;
        if (s == null)
            return;
        Window w = mc.getWindow();
        double want = target(mc, s);
        if (w.getGuiScale() != want) {
            w.setGuiScale(want);
            s.resize(mc, w.getGuiScaledWidth(), w.getGuiScaledHeight());
        }
    }

    // ---- bindings for the display menu on screens that already own a scale preference ----

    public static dev.watdafawx.foxstweaks.client.kit.KitScaleBinding spawnWardBinding() {
        return dev.watdafawx.foxstweaks.client.kit.KitScaleBinding.of(dev.watdafawx.foxstweaks.client.kit.KitPreferences::savedGuiScale,
                dev.watdafawx.foxstweaks.client.kit.KitPreferences::saveGuiScale, (w, h) -> autoScale(w, h, WARD_FIT_W, WARD_FIT_H), 6);
    }

    public static dev.watdafawx.foxstweaks.client.kit.KitScaleBinding tagBusBinding() {
        return dev.watdafawx.foxstweaks.client.kit.KitScaleBinding.of(TagBusEditorPrefs::guiScale, TagBusEditorPrefs::setGuiScale,
                (w, h) -> autoScale(w, h, TAG_FIT_W, TAG_FIT_H), TagBusEditorPrefs.MAX_SCALE);
    }

    public static dev.watdafawx.foxstweaks.client.kit.KitScaleBinding workbenchBinding() {
        return dev.watdafawx.foxstweaks.client.kit.KitScaleBinding.of(DataWorkbenchPrefs::guiScale, DataWorkbenchPrefs::setGuiScale,
                (w, h) -> autoScale(w, h, WB_FIT_W, WB_FIT_H), DataWorkbenchPrefs.MAX_SCALE);
    }

    public static dev.watdafawx.foxstweaks.client.kit.KitScaleBinding monitorBinding() {
        return dev.watdafawx.foxstweaks.client.kit.KitScaleBinding.of(EntityMonitorPrefs::guiScale, EntityMonitorPrefs::setGuiScale,
                (w, h) -> autoScale(w, h, WB_FIT_W, WB_FIT_H), EntityMonitorPrefs.MAX_SCALE);
    }

    public static dev.watdafawx.foxstweaks.client.kit.KitScaleBinding editorBinding() {
        return dev.watdafawx.foxstweaks.client.kit.KitScaleBinding.of(HologramEditorPrefs::guiScale, HologramEditorPrefs::setGuiScale,
                (w, h) -> autoScale(w, h, FIT_W, FIT_H), MAX);
    }

    public static String label() {
        int p = HologramEditorPrefs.guiScale();
        if (p == AUTO)
            return "Scale: Auto (" + autoScale(Minecraft.getInstance().getWindow().getWidth(),
                    Minecraft.getInstance().getWindow().getHeight()) + ")";
        return p == 0 ? "Scale: Game" : "Scale: " + p;
    }
}
