package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.client.tagbus.TagBusEditorPrefs;
import io.github.watdafawx.foxui.KitScale;
import io.github.watdafawx.foxui.KitScaleBinding;
import net.minecraft.client.gui.screens.Screen;

/**
 * Where the screens with a scale preference of their own keep it, and the size Auto leaves them. Someone who likes scale 3 for
 * vanilla menus can still edit holograms at 2, where the three panels have room. Each screen hands its binding to Fox UI by
 * implementing {@code KitScaled}; {@link KitScale} swaps the window's scale while it is open.
 *
 * <p>The hologram editor's preference is {@link HologramEditorPrefs#guiScale()}: {@link #AUTO} (the default) picks the largest
 * scale that leaves the editor at least {@link #FIT_W} x {@link #FIT_H} GUI pixels, 0 follows the game, 1-4 is a fixed scale.
 */
public final class HologramEditorScale {
    public static final int MAX = 4;
    public static final int AUTO = KitScale.AUTO;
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

    public static boolean isEditor(Screen s) {
        return s instanceof HologramChatScreen || s instanceof HologramPickerScreen
                || s instanceof HologramAssetScreen || s instanceof HologramTrimScreen
                || s instanceof HologramCreatorScreen || s instanceof HologramNearbyScreen
                || s instanceof HologramAudioScreen || s instanceof HologramAudioSettingsScreen;
    }

    /** Largest whole scale with at least {@link #FIT_W} x {@link #FIT_H} GUI pixels; never below 1. */
    public static int autoScale(int framebufferW, int framebufferH) {
        return KitScale.autoScale(framebufferW, framebufferH, FIT_W, FIT_H);
    }

    /** The scale the Data Workbench's Auto would pick for this window. */
    public static int workbenchAuto() {
        return KitScale.autoFor(WB_FIT_W, WB_FIT_H);
    }

    /** Cycles Auto, Game, 1, 2, 3, 4 and applies it to the open editor at once. */
    public static void cycle() {
        int next = HologramEditorPrefs.guiScale() + 1;
        HologramEditorPrefs.setGuiScale(next > MAX ? AUTO : next);
        KitScale.apply();
    }

    // ---- bindings ----

    public static KitScaleBinding spawnWardBinding() {
        return FoxKit.spawnWardScale(WARD_FIT_W, WARD_FIT_H);
    }

    public static KitScaleBinding tagBusBinding() {
        return KitScaleBinding.of(TagBusEditorPrefs::guiScale, TagBusEditorPrefs::setGuiScale,
                (w, h) -> KitScale.autoScale(w, h, TAG_FIT_W, TAG_FIT_H), TagBusEditorPrefs.MAX_SCALE);
    }

    /** Also for the recipe studio's screens: they open from the workbench and keep its scale, so switching does not jump. */
    public static KitScaleBinding workbenchBinding() {
        return KitScaleBinding.of(DataWorkbenchPrefs::guiScale, DataWorkbenchPrefs::setGuiScale,
                (w, h) -> KitScale.autoScale(w, h, WB_FIT_W, WB_FIT_H), DataWorkbenchPrefs.MAX_SCALE);
    }

    public static KitScaleBinding monitorBinding() {
        return KitScaleBinding.of(EntityMonitorPrefs::guiScale, EntityMonitorPrefs::setGuiScale,
                (w, h) -> KitScale.autoScale(w, h, WB_FIT_W, WB_FIT_H), EntityMonitorPrefs.MAX_SCALE);
    }

    public static KitScaleBinding editorBinding() {
        return KitScaleBinding.of(HologramEditorPrefs::guiScale, HologramEditorPrefs::setGuiScale, HologramEditorScale::autoScale, MAX);
    }

    public static String label() {
        int p = HologramEditorPrefs.guiScale();
        if (p == AUTO)
            return "Scale: Auto (" + KitScale.autoFor(FIT_W, FIT_H) + ")";
        return p == 0 ? "Scale: Game" : "Scale: " + p;
    }
}
