package dev.watdafawx.foxstweaks.client;

import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.client.search.SearchWords;
import dev.watdafawx.foxstweaks.hologram.HologramSkybox;
import dev.watdafawx.foxstweaks.hologram.HologramSkyMask;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.watdafawx.foxstweaks.hologram.HologramAudioMod;
import dev.watdafawx.foxstweaks.hologram.HologramCrop;
import dev.watdafawx.foxstweaks.hologram.HologramEffect;
import dev.watdafawx.foxstweaks.hologram.HologramGroup;
import dev.watdafawx.foxstweaks.hologram.HologramImage;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramLens;
import dev.watdafawx.foxstweaks.hologram.HologramLookStore;
import dev.watdafawx.foxstweaks.hologram.HologramModelSettings;
import dev.watdafawx.foxstweaks.hologram.HologramRepeat;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.HologramStructure;
import dev.watdafawx.foxstweaks.hologram.HologramText;
import dev.watdafawx.foxstweaks.hologram.HologramTextEdit;
import dev.watdafawx.foxstweaks.hologram.HologramTextMarkup;
import dev.watdafawx.foxstweaks.hologram.HologramTimeline;
import dev.watdafawx.foxstweaks.hologram.HologramTimelineEval;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import io.github.watdafawx.foxui.PlainEditBox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.DoubleConsumer;

/**
 * The hologram editor ("Creator"): a parts list, a dock and a settings drawer over the live hologram.
 *
 * <p>It holds no hologram state. Every change goes through the package-private bridge on {@link HologramScreen},
 * which is no longer shown itself: it keeps layers, undo history, live preview and the studio camera, so picker,
 * grab, chat and asset screens can leave and come back to the same edit.
 *
 * <p>The UI is immediate mode: {@link #render} lays out and draws every control and records a hit box for it,
 * and the mouse handlers walk those boxes. Layout therefore cannot drift from what is on screen, which mattered
 * because the right panel scrolls and its sections collapse.
 */
public final class HologramCreatorScreen extends Screen implements KitScaled {
    @Override
    public KitScaleBinding scaleBinding() {
        return HologramEditorScale.editorBinding();
    }

    // ---- Palette ----
    private static final int DIM = 0x1A000000;
    private static int PANEL_BG = 0xEA0D1117;
    private static int PANEL_BORDER = 0x40FFFFFF;
    private static int SURFACE = 0xFF161C24;
    private static int SURFACE_HOT = 0xFF212B38;
    private static int ACCENT = 0xFF4CC9F0;
    private static int ACCENT_BG = 0x404CC9F0;
    private static final int VIOLET = 0xFF8B5CFF;
    private static int TEXT = 0xFFE8EDF5;
    private static int MUTED = 0xFF8B97A8;
    private static int FAINT = 0xFF5A6575;
    private static int DANGER = 0xFFFF7A85;
    private static int GOLD = 0xFFFFC44D;
    private static final int[] AXIS_COLORS = { 0xFFFF5E6C, 0xFF5EE877, 0xFF5CA0FF };
    private static final int[] SWATCHES = {
            0x66E0FF, 0x4D88FF, 0x8B5CFF, 0xFF6EC7, 0xFF4D5A, 0xFF8C3B, 0xFFD24D, 0x5CE67A, 0xFFFFFF
    };

    private static final int ROW = 14;
    private static final int WHEEL = 64;
    private static final ResourceLocation WHEEL_TEX = ResourceLocation.fromNamespaceAndPath("foxstweaks", "creator_wheel");
    private static boolean wheelReady;

    private static final HologramEffect.Type[] FX_TILES = {
            HologramEffect.Type.SCANLINE, HologramEffect.Type.GLITCH, HologramEffect.Type.PULSE,
            HologramEffect.Type.RAINBOW, HologramEffect.Type.FLICKER, HologramEffect.Type.TREMOR,
            HologramEffect.Type.WOBBLE, HologramEffect.Type.JUMP
    };
    private static final HologramEffect.Type[] MOTION_TILES = {
            HologramEffect.Type.SPIN, HologramEffect.Type.BOB, HologramEffect.Type.SWAY,
            HologramEffect.Type.ORBIT, HologramEffect.Type.SLIDE, HologramEffect.Type.BREATHE,
            HologramEffect.Type.HEARTBEAT, HologramEffect.Type.FLIP, HologramEffect.Type.BOUNCE
    };
    private static final String[] REVEALS = { "Rise", "Pop", "Unfold", "Spin", "Drop", "Glitch" };

    private enum Section { SHAPE, SIZE, CROP, PLACE, LOOKS, COLOUR, FX, MOTION, STACK, MUSIC, REVEAL, BOUNDS, REPEAT, ATTACH, PATH, LIGHT }

    /** Collapsed sections survive closing the editor, like a designer's panel layout would. */
    private static final Set<Section> collapsed = EnumSet.of(Section.LOOKS, Section.CROP, Section.REPEAT, Section.LIGHT);

    /** The tabs of All settings. A part or group has PART..MOVE; the whole hologram has one page, WHOLE. */
    private enum Tab {
        PART("Part", "what it is",
                "#########,#...#...#,#...#...#,#...#...#,#########,#...#...#,#...#...#,#...#...#,#########"),
        POSE("Pose", "size, stretch, place",
                "....#....,...###...,....#....,.#..#..#.,#########,.#..#..#.,....#....,...###...,....#...."),
        LOOK("Look", "colour, effects, light",
                "..#####..,.####..#.,#####...#,#####...#,#####...#,#####...#,#####...#,.####..#.,..#####.."),
        MOVE("Motion", "motion, music",
                "..####...,.#....#.#,#......##,#.....###,#........,#.......#,#.......#,.#.....#.,..#####.."),
        WHOLE("Whole", "size, range, placement, attach, path, music, reveal, bounds",
                "..#####..,.#.....#.,#..###..#,#.#####.#,#.#####.#,#.#####.#,#..###..#,.#.....#.,..#####..");

        final String label, holds;
        /** A 9 × 9 pixel icon, rows split by commas. Font symbols for these come out tiny and uneven. */
        final String[] icon;

        Tab(String label, String holds, String icon) {
            this.label = label;
            this.holds = holds;
            this.icon = icon.split(",");
        }
    }

    /**
     * Width of the tab rail. It stays on the right edge of the screen: folded it is only the rail, open the drawer
     * slides out to its left (clicking a tab opens, the open tab folds), so a tab is always in the same place.
     */
    private static final int RAIL_W = 38, RAIL_H = 28;
    /** The open tab, kept across selections and editor sessions. */
    private static Tab partTab = Tab.PART;
    /** Dev checks only: no rail, every tab's rows in one column, so a check reaches any control by scrolling. */
    private static boolean flatDrawer = Boolean.getBoolean("foxstweaks.flatDrawer");

    public static void devFlatDrawer(boolean flat) {
        flatDrawer = flat;
    }

    private boolean railFits = true;

    /** Dev checks: did the last frame's tab rail stay inside the drawer? */
    public boolean devRailFits() {
        return this.railFits;
    }

    /** Dev checks: the open tab of the selection's kind, "PART", "POSE" ... */
    public String devTab() {
        return partTab.name();
    }

    /** One built-in look: an FX stack that replaces the layer's FX and keeps its motion. */
    private record BuiltinLook(String name, int c1, int c2, boolean stripes, List<HologramEffect> fx) {
    }

    private static final List<BuiltinLook> BUILTIN_LOOKS = List.of(
            new BuiltinLook("Holo", 0xFF0E3B4A, 0xFF3EE6FF, false, List.of(
                    HologramEffect.of(HologramEffect.Type.TINT),
                    HologramEffect.of(HologramEffect.Type.SCANLINE))),
            new BuiltinLook("Ghost", 0xFF2A1450, 0xFFB86BFF, false, List.of(
                    HologramEffect.of(HologramEffect.Type.TINT).withColor(0xB86BFF).withStrength(0.6F),
                    HologramEffect.of(HologramEffect.Type.FLICKER).withStrength(0.2F).withSpeed(3.0F),
                    HologramEffect.of(HologramEffect.Type.WOBBLE).withStrength(0.3F))),
            new BuiltinLook("Glitch", 0xFFFF5C8A, 0xFF14161C, true, List.of(
                    HologramEffect.of(HologramEffect.Type.TINT).withColor(0xFF6EC7).withStrength(0.4F),
                    HologramEffect.of(HologramEffect.Type.GLITCH).withStrength(0.8F),
                    HologramEffect.of(HologramEffect.Type.TREMOR).withStrength(0.4F))),
            new BuiltinLook("Shrine", 0xFF4A3200, 0xFFFFC44D, false, List.of(
                    HologramEffect.of(HologramEffect.Type.GRADIENT).withColor(0xFFB000).withColor2(0xFFF3C4)
                            .withStrength(0.7F),
                    HologramEffect.of(HologramEffect.Type.PULSE).withStrength(0.4F).withSpeed(0.6F))),
            new BuiltinLook("Neon", 0xFF00331A, 0xFF5BE38A, false, List.of(
                    HologramEffect.of(HologramEffect.Type.TINT).withColor(0x5CE67A).withStrength(0.7F),
                    HologramEffect.of(HologramEffect.Type.PULSE).withStrength(0.6F),
                    HologramEffect.of(HologramEffect.Type.SCANLINE).withStrength(0.3F))),
            new BuiltinLook("Prism", 0xFFFF4D5A, 0xFF4D88FF, false, List.of(
                    HologramEffect.of(HologramEffect.Type.RAINBOW))),
            new BuiltinLook("Plain", 0xFF2A2F38, 0xFF6B7383, false, List.of())
    );

    /** A clickable region recorded while drawing. */
    private static final class Hit {
        final int x, y, w, h;
        @Nullable Runnable click;
        @Nullable Runnable rightClick;
        @Nullable DoubleConsumer wheel;
        /** Receives (mouseX, mouseY) on press and while dragging. */
        @Nullable DragFn drag;
        @Nullable String tooltip;
        /** Pressing it is not an edit: no undo step (scrubbing, selecting). */
        boolean noUndo;
        /** Part of the discard prompt: the only hits that answer while it is up. */
        boolean modal;
        /** Steps through values: a right click goes the other way ({@link #backward}). Not read from the tooltip text. */
        boolean cycles;
        /** The bar's "···" button: a click on it while its popover is open must not count as "outside". */
        boolean menuToggle;

        Hit cyc() {
            this.cycles = true;
            return this;
        }

        /** Set on a slider's value text: the slider's label, so a dev check can find the number box's trigger. */
        @Nullable String numLabel;
        /** Vertical clip the hit was drawn under: a row half scrolled out must not steal clicks below it. */
        int clipTop = Integer.MIN_VALUE, clipBottom = Integer.MAX_VALUE;

        Hit(int x, int y, int w, int h) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }

        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h && my >= clipTop && my < clipBottom;
        }
    }

    @FunctionalInterface
    private interface DragFn {
        void at(double mx, double my);
    }

    /**
     * What typing a number into a slider needs: the range a typed value is clamped to (display units, the widest the
     * slider itself accepts), the value now, and how to apply a value. {@code apply} must not push undo. A {@code noUndo}
     * Num changes nothing the undo stack holds (BPM, the playhead), so committing it pushes no step.
     */
    private record Num(double min, double max, double cur, DoubleConsumer apply, boolean noUndo) {
        Num(double min, double max, double cur, DoubleConsumer apply) {
            this(min, max, cur, apply, false);
        }
    }

    // ---- typed numbers: one box shared by every slider ----
    private static int WELL = 0xFF0A0D12;
    private static int ACCENT_FILL = 0xC02A7FA0;
    private static int ACCENT_HOT = 0xFF7FDBF5;
    private static int ON_ACCENT = 0xFF04151A;
    private static int ACTIVE_TEXT = 0xFFFFFFFF;
    private static int DANGER_SOFT = 0xFFFF8A8A;
    private static int AMBER_A = 0xFFE8D7A0;
    private static int AMBER_B = 0xFFFFE9A8;
    private static int AMBER_C = 0xFFE5A04D;
    private static int AMBER_D = 0xFFE0B860;
    private static int PANEL_RGB = 0x0D1117;
    private static int WELL_RGB = 0x0A0D12;
    private static int TEXT_RGB = 0xFFFFFF;
    private static int ACCENT_RGB = 0x4CC9F0;

    /** A panel-coloured fill with the given alpha (the old near-black 0D1117 overlays, now following the theme). */
    private static int panelA(int a) {
        return (a << 24) | PANEL_RGB;
    }

    private static int wellA(int a) {
        return (a << 24) | WELL_RGB;
    }

    /** A hairline or soft highlight: the theme's text colour at this alpha (was always white). */
    private static int hair(int a) {
        return (a << 24) | TEXT_RGB;
    }

    private static int accentA(int a) {
        return (a << 24) | ACCENT_RGB;
    }

    private static int NUM_BAD = 0xFFE5484D;
    private static final java.util.regex.Pattern NUM_TEXT = java.util.regex.Pattern.compile(
            "^\\s*([+-]?(?:\\d+\\.?\\d*|\\.\\d+))\\s*(?:°|deg|x|×|m|s|hz|%|/s|b/s|blocks?)?\\s*$",
            java.util.regex.Pattern.CASE_INSENSITIVE);
    private EditBox numberBox;
    /** Which slider the box is open on (label, x, y of the row) or null; the slider drawing that row owns the box. */
    @Nullable
    private String numKey;
    /** The open slider's Num, refreshed every frame it is drawn so its setter is never older than the frame. */
    @Nullable
    private Num numActive;
    private String numLabel = "";
    private boolean numShown;
    private String lastNumClick = "";
    private long lastNumClickMs;

    /** "1.5", "-3", "45°", "2x", "1,5" -> the number; null for anything else. */
    @Nullable
    static Double parseNumber(@Nullable String text) {
        if (text == null)
            return null;
        var m = NUM_TEXT.matcher(text.replace(',', '.'));
        if (!m.matches())
            return null;
        try {
            double v = Double.parseDouble(m.group(1));
            return Double.isFinite(v) ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String trimNumber(double v) {
        String s = String.format(Locale.ROOT, "%.3f", v);
        if (s.indexOf('.') >= 0) {
            s = s.replaceAll("0+$", "");
            if (s.endsWith("."))
                s = s.substring(0, s.length() - 1);
        }
        return s.equals("-0") ? "0" : s;
    }

    private void openNumber(String key, String label, Num num) {
        if (renaming())
            commitRename();
        this.hexBox.setFocused(false);
        this.textBox.setFocused(false);
        this.numKey = key;
        this.numLabel = label;
        this.numActive = num;
        this.numberBox.setValue(trimNumber(num.cur()));
        this.numberBox.moveCursorToEnd(false);
        this.numberBox.setHighlightPos(0);
        setFocused(this.numberBox);
        this.numberBox.setFocused(true);
    }

    private void closeNumber() {
        this.numKey = null;
        this.numActive = null;
        this.numberBox.setFocused(false);
        if (getFocused() == this.numberBox)
            setFocused(null);
    }

    /** Applies what was typed (clamped, one undo step) and closes the box; bad text just closes it. */
    private void commitNumber() {
        Num n = this.numActive;
        String text = this.numberBox.getValue();
        String label = this.numLabel;
        closeNumber();
        Double v = parseNumber(text);
        if (n == null || v == null)
            return;
        double c = Mth.clamp(v, n.min(), n.max());
        if (Math.abs(c - n.cur()) < 1.0E-6)
            return;
        if (!n.noUndo())
            this.editor.creatorPushUndo();
        this.hsvTyped = false;
        n.apply().accept(c);
        // A typed hue/saturation/brightness keeps the HSV the wheel shows: rebuilding it from the RGB loses the hue
        // at brightness 0 and the hue at saturation 0 (grey has none).
        if (this.hsvTyped)
            this.hsvTyped = false;
        else
            this.hsvSource = -1;
        if (Math.abs(c - v) > 1.0E-9)
            toast(label + " limited to " + trimNumber(c));
    }

    private void syncNumberBox() {
        this.numberBox.visible = this.numShown;
        if (!this.numShown && this.numKey != null)
            closeNumber(); // the slider scrolled away or its row changed under the box
        this.numShown = false;
    }

    private final HologramScreen editor;
    private final List<Hit> hits = new ArrayList<>();
    private int hitClipTop = Integer.MIN_VALUE, hitClipBottom = Integer.MAX_VALUE;

    // layout
    private int leftX, leftW, rightX, rightW, panelTop, panelBottom;
    private int rightScroll, rightContentH, leftScroll, leftContentH;

    // interaction state
    @Nullable
    private DragFn activeDrag;
    private boolean orbiting, panning;
    /** A left press landed on the world (not a handle, not a panel): released without moving, it picks the part under it. */
    private boolean worldPressing;
    private double worldPressX, worldPressY;
    /** The part the world hover outlines this frame (-1 = none), and the readout text drawn this frame (null = none). */
    private int worldHoverPart = -1;
    @Nullable
    private String readoutShown;
    private final int[] readoutRect = new int[4];
    /** Width reserved at the right of a part row for its icons (lock, solo), so the name is cut before them. */
    private int rowReserve;
    /** Index into the full effect list of the stack row being dragged, or -1. */
    private int reorderFrom = -1;
    private int reorderTo = -1;
    /** Full-list index of the expanded stack row, or -1. */
    private int expanded = -1;
    /** Last layer row clicked (for double-click -> open picker). */
    private int lastRowClickIdx = -1;
    private long lastRowClickMs;
    /** Which gradient stop the wheel edits: 0 bottom, 1 top. */
    private int gradStop;
    private float hue, sat = 1.0F, val = 1.0F;
    /** The colour the HSV fields were last synced from, so an outside change (undo, look) re-syncs them. */
    private int hsvSource = -1;
    /** Set by a typed hue/saturation/brightness so {@link #commitNumber} leaves the wheel's HSV alone. */
    private boolean hsvTyped;
    private EditBox hexBox;
    private static final long DELETE_ARM_MS = 3000L;
    private long deleteArmedUntil;
    /** The part and the effect stack last copied here; kept across screens so a copy can go to another hologram. */
    @Nullable
    private static HologramLayer layerClip;
    @Nullable
    private static List<HologramEffect> stackClip;
    /** The top bar's "more" popover: open, and where its box sits (hits behind it must not fire). */
    private boolean barMenu;
    /** A right-click menu (part rows): its entries, title and where it was opened. Null = closed. */
    @Nullable
    private List<MenuItem> ctxMenu;
    private String ctxTitle = "";
    /** Wheel undo coalescing: the control, time and undo step of the last notch. */
    @Nullable
    private String wheelUndoKey;
    private long wheelUndoMs;
    @Nullable
    private Object wheelUndoTop;
    /** Where the last press happened; the right-click menu opens there. */
    private double lastMouseX, lastMouseY;
    private int ctxAnchorX, ctxAnchorY, ctxX, ctxY, ctxW, ctxH;
    private int barMenuX, barMenuY, barMenuW, barMenuH;
    private boolean hexVisible;
    /** The colour popover (wheel, hex, mix, HSV) beside the drawer; open until ×, Esc, its button again, or its control goes. */
    private boolean colourPop;
    /** What the popover edits, re-recorded every frame by the colour control that is drawn; null = none is. */
    @Nullable private ColourTarget colourTarget;
    private int colourPopX, colourPopY, colourPopW, colourPopH;
    private static final int COLOUR_POP_W = 178;

    /** @param effIdx the TINT/GRADIENT effect whose Mix the popover also edits, or -1 for a plain colour setting */
    private record ColourTarget(int rgb, java.util.function.IntConsumer write, int effIdx, int anchorY) {
    }
    /** The text layer's own text field, shown only while a text layer's shape section is on screen. */
    private EditBox textBox;
    private boolean textVisible;
    private long textUndoMs;
    @Nullable
    private String toast;
    private long toastUntil;

    public HologramCreatorScreen(HologramScreen editor) {
        super(Component.literal("Hologram Creator"));
        this.editor = editor;
        this.startOpen = editor.creatorFresh && !editor.creatorStartSeen && looksFresh(editor.creatorLayers());
    }

    // ---------------------------------------------------------------- lifecycle

    /** Palette from the shared GUI kit theme (light or dark): see {@link HologramSimpleTheme#refresh()}. */
    static void refreshPalette() {
        HologramSimpleTheme.refresh();
        PANEL_BG = HologramSimpleTheme.PANEL_BG;
        PANEL_BORDER = HologramSimpleTheme.PANEL_BORDER;
        SURFACE = HologramSimpleTheme.SURFACE;
        SURFACE_HOT = HologramSimpleTheme.SURFACE_HOT;
        ACCENT = HologramSimpleTheme.ACCENT;
        ACCENT_BG = HologramSimpleTheme.ACCENT_BG;
        TEXT = HologramSimpleTheme.TEXT;
        MUTED = HologramSimpleTheme.MUTED;
        FAINT = HologramSimpleTheme.FAINT;
        DANGER = HologramSimpleTheme.DANGER;
        GOLD = HologramSimpleTheme.GOLD;
        NUM_BAD = HologramSimpleTheme.DANGER;
        WELL = HologramSimpleTheme.WELL;
        ACCENT_FILL = HologramSimpleTheme.ACCENT_FILL;
        ACCENT_HOT = HologramSimpleTheme.ACCENT_HOT;
        ON_ACCENT = HologramSimpleTheme.ON_ACCENT;
        ACTIVE_TEXT = HologramSimpleTheme.ACTIVE_TEXT;
        DANGER_SOFT = HologramSimpleTheme.DANGER_SOFT;
        AMBER_A = HologramSimpleTheme.AMBER_A;
        AMBER_B = HologramSimpleTheme.AMBER_B;
        AMBER_C = HologramSimpleTheme.AMBER_C;
        AMBER_D = HologramSimpleTheme.AMBER_D;
        PANEL_RGB = HologramSimpleTheme.PANEL_RGB;
        WELL_RGB = HologramSimpleTheme.WELL_RGB;
        TEXT_RGB = HologramSimpleTheme.TEXT_RGB;
        ACCENT_RGB = HologramSimpleTheme.ACCENT_RGB;
    }

    @Override
    protected void init() {
        refreshPalette();
        this.font = HologramUiFont.font(this.minecraft.font);
        // The editor state owns the camera, preview and network; it needs its own init to have a font and minecraft.
        this.editor.init(this.minecraft, this.width, this.height);
        // The display cog (theme + this editor's own GUI scale) sits in the top bar; the bar draws it, so it is not a child widget.
        this.display = new io.github.watdafawx.foxui.KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, HologramUi::theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode);
            HologramUi.refreshTheme();
            refreshPalette();
        }, HologramEditorScale.editorBinding());
        this.displayCog = this.display.trigger(0, 0, 15);
        // picture/model part rows show the library file name, which only a listing carries
        if (this.editor.current().layers().stream().anyMatch(
                l -> l.kind() == HologramLayer.Kind.IMAGE || l.kind() == HologramLayer.Kind.MODEL))
            dev.watdafawx.foxstweaks.client.asset.HologramAssets.learnNames();

        // The parts list is small and the settings live in the bar at the bottom (the drawer opens on the right).
        this.leftX = 6;
        this.leftW = Mth.clamp(this.width * 18 / 100, 110, 170);
        this.rightW = 0;
        this.rightX = this.width;
        this.panelBottom = this.height - 8;
        this.panelTop = 26;

        this.hexBox = new PlainEditBox(this.font, 0, 0, 50, 10, Component.literal("hex")).setShadowless(true);
        this.hexBox.setBordered(false);
        this.hexBox.setMaxLength(7);
        this.hexBox.setTextColor(TEXT);
        this.hexBox.visible = false;
        addRenderableWidget(this.hexBox);
        this.textBox = new PlainEditBox(this.font, 0, 0, 50, 10, Component.literal("text")).setShadowless(true);
        this.textBox.setBordered(false);
        this.textBox.setMaxLength(HologramText.MAX_TEXT);
        this.textBox.setTextColor(TEXT);
        this.textBox.setFormatter(this::textLetters);
        this.textBox.visible = false;
        addRenderableWidget(this.textBox);
        this.groupBox = new PlainEditBox(this.font, 0, 0, 50, 10, Component.literal("group name")).setShadowless(true);
        this.groupBox.setBordered(false);
        this.groupBox.setMaxLength(32);
        this.groupBox.setTextColor(TEXT);
        this.groupBox.visible = false;
        addRenderableWidget(this.groupBox);
        this.fontSearch = new PlainEditBox(this.font, 0, 0, 50, 10, Component.literal("font search")).setShadowless(true);
        this.fontSearch.setBordered(false);
        this.fontSearch.setMaxLength(40);
        this.fontSearch.setTextColor(TEXT);
        this.fontSearch.setHint(Component.literal("Search fonts").withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
        this.fontSearch.visible = false;
        this.fontSearch.setResponder(q -> this.sideScroll = 0);
        SearchWords.of(this.fontSearch, HologramCreatorScreen::fontNames);
        addRenderableWidget(this.fontSearch);
        this.lookSearch = new PlainEditBox(this.font, 0, 0, 50, 10, Component.literal("style search")).setShadowless(true);
        this.lookSearch.setBordered(false);
        this.lookSearch.setMaxLength(40);
        this.lookSearch.setTextColor(TEXT);
        this.lookSearch.setHint(Component.literal("Search styles").withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
        this.lookSearch.visible = false;
        this.lookSearch.setResponder(q -> this.sideScroll = 0);
        SearchWords.of(this.lookSearch, HologramText::presets);
        addRenderableWidget(this.lookSearch);
        this.fxSearch = new PlainEditBox(this.font, 0, 0, 50, 10, Component.literal("screen effect search")).setShadowless(true);
        this.fxSearch.setBordered(false);
        this.fxSearch.setMaxLength(40);
        this.fxSearch.setTextColor(TEXT);
        this.fxSearch.setHint(Component.literal("Search screen effects").withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
        this.fxSearch.visible = false;
        this.fxSearch.setResponder(q -> this.fxScroll = 0);
        SearchWords.of(this.fxSearch, () -> java.util.Arrays.stream(FX_ENTRIES).map(FxEntry::title).toList());
        addRenderableWidget(this.fxSearch);
        this.fxPickerOpen = false;
        this.numberBox = new PlainEditBox(this.font, 0, 0, 50, 10, Component.literal("number")).setShadowless(true);
        this.numberBox.setBordered(false);
        this.numberBox.setMaxLength(14);
        this.numberBox.setTextColor(TEXT);
        this.numberBox.visible = false;
        this.numKey = null;
        this.numActive = null;
        addRenderableWidget(this.numberBox);
        // A resize rebuilds the widgets: the strip's exact-entry box is recreated, closed.
        this.tlBox = null;
        this.tlBoxField = -1;
        tlEnsureBox();
        ensureWheelTexture();
    }

    /** "Discard your changes?" is up; it is modal. */
    private boolean confirmDiscard;
    /** The editor holds something other than what was opened; refreshed per tick (building the spec is not free). */
    private boolean dirty;

    @Override
    public void tick() {
        super.tick();
        this.editor.creatorTick();
        this.dirty = this.editor.creatorChangedSinceOpen();
    }

    @Override
    public void onClose() {
        // Programmatic close = Cancel: drops local edits and ends the camera. Esc and the Cancel button ask first
        // (requestCancel) when there is something to lose.
        this.editor.cancelAndClose();
    }

    /** Cancel / Esc: closes straight away when nothing changed, else asks whether to throw the changes away. */
    private void requestCancel() {
        if (this.editor.creatorChangedSinceOpen()) {
            this.barMenu = false;
            this.confirmDiscard = true;
        } else {
            this.editor.cancelAndClose();
        }
    }

    public boolean devConfirmDiscard() {
        return this.confirmDiscard;
    }

    public boolean devDirty() {
        return this.dirty;
    }

    public void devClearKeySelection() {
        tlClearSelection();
    }

    /** The discard prompt, drawn over everything with its own hits marked modal. */
    private void renderConfirmDiscard(GuiGraphics g, int mx, int my) {
        if (!this.confirmDiscard)
            return;
        g.fill(0, 0, this.width, this.height, 0x90000000);
        String title = "Discard your changes?";
        String sub = "Closing without saving throws away what you changed since you opened the editor.";
        String[] labels = { "Keep editing", "Discard", "✔ Save" };
        int bw = 0;
        for (String l : labels)
            bw = Math.max(bw, this.font.width(l) + 16);
        int rowW = bw * 3 + 12;
        int w = Math.min(this.width - 24, Math.max(rowW + 20, Math.min(300, this.font.width(sub) + 20)));
        List<net.minecraft.util.FormattedCharSequence> lines = this.font.split(Component.literal(sub), w - 20);
        int h = 14 + 12 + lines.size() * 10 + 10 + 15 + 10;
        int x = (this.width - w) / 2, y = (this.height - h) / 2;
        panel(g, x, y, w, h);
        g.drawString(this.font, title, x + 10, y + 10, TEXT, false);
        int ty = y + 26;
        for (var line : lines) {
            g.drawString(this.font, line, x + 10, ty, MUTED, false);
            ty += 10;
        }
        int by = ty + 8;
        int bx = x + (w - rowW) / 2;
        Hit keep = button(g, mx, my, bx, by, bw, 15, labels[0], false, true, () -> this.confirmDiscard = false);
        keep.tooltip = "Keep editing (Esc)";
        keep.modal = true;
        Hit discard = button(g, mx, my, bx + bw + 6, by, bw, 15, labels[1], false, true, () -> {
            this.confirmDiscard = false;
            this.editor.cancelAndClose();
        });
        discard.tooltip = "Discard: close and throw the changes away";
        discard.modal = true;
        Hit save = primaryButton(g, mx, my, bx + (bw + 6) * 2, by, bw, 15, labels[2], () -> {
            this.confirmDiscard = false;
            this.editor.saveAndClose();
        });
        save.tooltip = "Save and close (Enter)";
        save.modal = true;
    }

    // ---------------------------------------------------------------- shortcut sheet

    /** One line of the shortcut sheet: the keys (or mouse action) and what they do. */
    private record Shortcut(String keys, String what) {
    }

    private record ShortcutGroup(String title, List<Shortcut> rows) {
    }

    /**
     * Every key and mouse action the editor really answers, grouped. Written from {@code keyPressed}, {@code tlKeyPressed},
     * the camera and the mouse paths: when a key is added or moved there, change this list too (the K check asserts
     * that the sheet lists the keys it can press).
     */
    private static final List<ShortcutGroup> SHORTCUTS = List.of(
            new ShortcutGroup("Parts", List.of(
                    new Shortcut("↑ / ↓", "Select the previous / next part"),
                    new Shortcut("Alt+↑ / Alt+↓", "Move the selected part up / down the list"),
                    new Shortcut("Shift or Ctrl+click", "Add or remove parts in the selection"),
                    new Shortcut("F2 / double-click", "Rename the selected part or group"),
                    new Shortcut("Click a part in the world", "Select it (Shift or Ctrl: add or remove)"),
                    new Shortcut("Right-click a part", "Part menu: rename, duplicate, lock, group, arrange, remove"),
                    new Shortcut("Ctrl+D", "Duplicate the selected parts"),
                    new Shortcut("Ctrl+Shift+C / V", "Copy and paste part state (size, stretch, rotation, glow, effects)"),
                    new Shortcut("Del", "Remove the selected parts"),
                    new Shortcut("H", "Show or hide the part or group (keys it while the timeline is open)"),
                    new Shortcut("G", "Glow on or off"),
                    new Shortcut("B", "Browse blocks, mobs, particles or items for the part"))),
            new ShortcutGroup("Gizmo", List.of(
                    new Shortcut("1 / 2 / 3", "Move / Turn / Size handles; the lit one again hides them"),
                    new Shortcut("Drag a handle", "Change that value in the world"),
                    new Shortcut("Alt+drag a handle", "Move that axis crop plane (- handle or Alt+Shift: min side)"),
                    new Shortcut("Ctrl+drag a handle", "Stretch that local axis (Ctrl+Shift: unsnapped)"),
                    new Shortcut("Esc while dragging", "Cancel the drag"))),
            new ShortcutGroup("Camera", List.of(
                    new Shortcut("W A S D", "Fly the editor camera"),
                    new Shortcut("Space or E / Shift or Q", "Up / down (Space is play/pause while the timeline is open)"),
                    new Shortcut("Alt", "Fly faster"),
                    new Shortcut("Ctrl", "Holding Ctrl stops flying, so Ctrl shortcuts do not move you"),
                    new Shortcut("Drag in the world", "Look around"),
                    new Shortcut("Scroll in the world", "Move closer / away (Shift: slower)"),
                    new Shortcut("F", "Frame the hologram"))),
            new ShortcutGroup("Timeline", List.of(
                    new Shortcut("Space", "Play / pause the timeline"),
                    new Shortcut("K", "Key the selected part at the playhead"),
                    new Shortcut(", / .", "Jump to the previous / next key (Shift: one tick, 0.05 s)"),
                    new Shortcut("Home / End", "Jump to the start / end of the clip"),
                    new Shortcut("← / →", "Nudge the picked keys (Shift: 0.01 s)"),
                    new Shortcut("Del / Backspace", "Delete the picked keys (parts stay)"),
                    new Shortcut("Ctrl+C / Ctrl+V", "Copy / paste keys at the playhead"),
                    new Shortcut("Scroll on the strip", "Scrub; Ctrl zooms, Shift pans"),
                    new Shortcut("Drag the strip's top edge", "Make the timeline taller or shorter"),
                    new Shortcut("Esc", "Close the popup, then Curves, then the timeline"))),
            new ShortcutGroup("Editing", List.of(
                    new Shortcut("Ctrl+Z", "Undo"),
                    new Shortcut("Ctrl+Shift+Z / Ctrl+Y", "Redo"),
                    new Shortcut("Ctrl+S", "Save and close"),
                    new Shortcut("Esc", "Close the open panel, then cancel (asks first when you changed something)"),
                    new Shortcut("P", "Pause / play every animation in the editor"),
                    new Shortcut("K", "Drop a path waypoint (with the whole hologram selected)"),
                    new Shortcut("Scroll on a slider", "Change it (Shift: fine, Ctrl: coarse)"),
                    new Shortcut("Double-click a value", "Type the number"),
                    new Shortcut("Chat key", "Open chat over the editor"),
                    new Shortcut("?", "This sheet"))));

    /** The shortcut sheet is up; modal like the discard prompt. */
    private boolean shortcuts;
    private int shortcutsScroll;
    private int scX, scY, scW, scH;

    private void openShortcuts() {
        this.barMenu = false;
        this.ctxMenu = null;
        this.shortcuts = true;
        this.shortcutsScroll = 0;
    }

    /** A modal overlay (discard prompt or shortcut sheet) is up: only its own hits answer. */
    private boolean modalUp() {
        return this.confirmDiscard || this.shortcuts;
    }

    public boolean devShortcutsOpen() {
        return this.shortcuts;
    }

    /** Dev checks: every row of the sheet as "keys | what", for asserting it lists the keys the editor answers. */
    public static List<String> devShortcutRows() {
        List<String> out = new ArrayList<>();
        for (ShortcutGroup g : SHORTCUTS)
            for (Shortcut s : g.rows())
                out.add(g.title() + ": " + s.keys() + " | " + s.what());
        return out;
    }

    /** Dev checks: the sheet's rectangle (x, y, w, h), or null while it is closed. */
    public int[] devShortcutsRect() {
        return this.shortcuts ? new int[] { this.scX, this.scY, this.scW, this.scH } : null;
    }

    public void devShortcutsScroll(int delta) {
        this.shortcutsScroll += delta;
    }

    private void renderShortcuts(GuiGraphics g, int mx, int my) {
        if (!this.shortcuts)
            return;
        g.fill(0, 0, this.width, this.height, 0x90000000);
        int w = Math.min(this.width - 16, 500);
        int cols = w >= 360 ? 2 : 1;
        int pad = 10, gap = 14;
        int colW = (w - pad * 2 - gap * (cols - 1)) / cols;
        int widest = 0;
        for (ShortcutGroup grp : SHORTCUTS)
            for (Shortcut s : grp.rows())
                widest = Math.max(widest, this.font.width(s.keys()));
        int keyW = Math.min(colW * 45 / 100, widest + 4);
        int whatW = colW - keyW - 6;

        // Greedy column fill: each group goes under the shorter column; groups are never split.
        int[] colH = new int[cols];
        int[] colOf = new int[SHORTCUTS.size()];
        int[] groupY = new int[SHORTCUTS.size()];
        for (int i = 0; i < SHORTCUTS.size(); i++) {
            int c = 0;
            for (int k = 1; k < cols; k++)
                if (colH[k] < colH[c])
                    c = k;
            int gh = 13;
            for (Shortcut s : SHORTCUTS.get(i).rows())
                gh += shortcutRowH(s, keyW, whatW);
            colOf[i] = c;
            groupY[i] = colH[c];
            colH[c] += gh + 6;
        }
        int contentH = 0;
        for (int c : colH)
            contentH = Math.max(contentH, c);
        int headH = 24;
        int h = Math.min(this.height - 16, headH + contentH + pad);
        int x = (this.width - w) / 2, y = (this.height - h) / 2;
        this.scX = x;
        this.scY = y;
        this.scW = w;
        this.scH = h;
        panel(g, x, y, w, h);
        g.drawString(this.font, "Shortcuts", x + pad, y + 8, TEXT, false);
        int closeW = this.font.width("Close (Esc)") + 14;
        Hit close = button(g, mx, my, x + w - pad - closeW, y + 4, closeW, 15, "Close (Esc)", false, true,
                () -> this.shortcuts = false);
        close.tooltip = "Close the shortcut sheet";
        close.modal = true;
        g.fill(x + 1, y + headH - 2, x + w - 1, y + headH - 1, PANEL_BORDER);

        int viewTop = y + headH, viewBottom = y + h - 4;
        int viewH = viewBottom - viewTop;
        int maxScroll = Math.max(0, contentH + 4 - viewH);
        this.shortcutsScroll = Mth.clamp(this.shortcutsScroll, 0, maxScroll);
        Hit area = hit(x, viewTop, w, viewH);
        area.modal = true;
        area.wheel = d -> this.shortcutsScroll = Mth.clamp(this.shortcutsScroll - (int) (d * 20), 0, maxScroll);
        g.enableScissor(x + 1, viewTop, x + w - 1, viewBottom);
        for (int i = 0; i < SHORTCUTS.size(); i++) {
            ShortcutGroup grp = SHORTCUTS.get(i);
            int gx = x + pad + colOf[i] * (colW + gap);
            int gy = viewTop + 3 + groupY[i] - this.shortcutsScroll;
            g.drawString(this.font, grp.title().toUpperCase(Locale.ROOT), gx, gy, ACCENT, false);
            gy += 13;
            for (Shortcut s : grp.rows()) {
                var keyLines = this.font.split(Component.literal(s.keys()), keyW);
                var whatLines = this.font.split(Component.literal(s.what()), whatW);
                for (int k = 0; k < keyLines.size(); k++)
                    g.drawString(this.font, keyLines.get(k), gx, gy + k * 10, AMBER_B, false);
                for (int k = 0; k < whatLines.size(); k++)
                    g.drawString(this.font, whatLines.get(k), gx + keyW + 6, gy + k * 10, TEXT, false);
                gy += shortcutRowH(s, keyW, whatW);
            }
        }
        g.disableScissor();
        if (maxScroll > 0)
            scrollbar(g, x + w - 5, viewTop, viewH, this.shortcutsScroll, maxScroll);
    }

    private int shortcutRowH(Shortcut s, int keyW, int whatW) {
        int lines = Math.max(this.font.split(Component.literal(s.keys()), keyW).size(),
                this.font.split(Component.literal(s.what()), whatW).size());
        return lines * 10 + 2;
    }

    @Override
    public boolean charTyped(char c, int mods) {
        if (this.shortcuts)
            return true;
        // "?" opens the sheet from any layout (the key code differs between layouts, the character does not), unless
        // a text box wants the character.
        if (c == '?' && !textFocused()) {
            openShortcuts();
            return true;
        }
        return super.charTyped(c, mods);
    }

    private boolean textFocused() {
        return this.hexBox.isFocused() || this.textBox.isFocused() || this.groupBox.isFocused() || this.fontSearch.isFocused()
                || this.lookSearch.isFocused() || this.fxSearch.isFocused() || this.numberBox.isFocused() || (this.tlBox != null && this.tlBox.isFocused());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** The hologram behind the panels is the thing being edited. */
    @Override
    public boolean blursWorld() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Never vanilla's blur: the hologram behind the panels is the thing being edited.
        g.fill(0, 0, this.width, this.height, DIM);
    }

    // ---------------------------------------------------------------- render

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        this.font = HologramUiFont.font(this.minecraft.font);
        if (devMouseX >= 0) { // dev checks: a real cursor cannot be moved on an unfocused window
            mx = devMouseX;
            my = devMouseY;
        }
        // the part/group row under the mouse is outlined in the world; rows set it again while drawn this frame
        HologramRenderer.hoverLayer = -1;
        HologramRenderer.hoverGroup = null;
        this.worldHoverPart = -1;
        this.readoutShown = null;
        this.hits.clear();
        this.fits.clear();
        this.drawnBanners.clear();
        this.drawnApplies = null;
        this.tlBoxShown = false;
        this.editor.creatorGizmoClip(this::gizmoCovered);
        this.panelTop = 26;
        HologramCamera.setAnchor(this.editor.creatorTargetCenter());
        HologramCamera.setMovementBlocked(this.hexBox.isFocused() || this.textBox.isFocused() || this.groupBox.isFocused()
                || this.numberBox.isFocused() || (this.tlBox != null && this.tlBox.isFocused()) || this.activeDrag != null
                || this.editor.creatorGizmoDragging() || insidePanels(mx, my) || modalUp() || this.lookSearch.isFocused()
                || this.fontSearch.isFocused() || this.fxSearch.isFocused());
        HologramCamera.setSpaceIsShortcut(this.tlOpen);
        HologramCamera.setGizmoHover(this.editor.creatorGizmoHovering());
        renderBackground(g, mx, my, pt);
        renderSimple(g, mx, my, pt);
    }




    // ---------------------------------------------------------------- simple editor
    //
    // The default for new players: a start card ("What do you want to make?"), a small parts list and one bar at the
    // bottom with at most four settings for the selected part. Advanced (the panels above) is the same screen with
    // the same editor instance, so switching keeps everything.

    /** The start cards replace the first part; open on a fresh hologram until one is picked. */
    private boolean startOpen;
    /** The same cards from "+ Add", which add a part instead. */
    private boolean addOpen;
    /** The "All looks" grid, in the side slot on the right (where the drawer goes), never over the sign. */
    private boolean simpleLooks;
    /** The fonts panel (Google Fonts, this PC, font files); same side slot as the looks, one at a time. */
    private boolean simpleFonts;
    /** The side panel was opened from the All settings drawer: closing it reopens the drawer. */
    private boolean sideFromDrawer;
    /** Fonts panel tab: 0 Google, 1 this PC, 2 font files. Static so it stays where it was left. */
    private static int fontTab;
    private int sideScroll;
    private EditBox fontSearch;
    private boolean fontSearchShown;
    /** Search box at the top of the styles (looks) panel; filters the tiles by name. */
    private EditBox lookSearch;
    private boolean lookSearchShown;
    /** Filtered font list for the current tab and query, rebuilt only when either (or the source size) changes. */
    private List<String[]> fontRowsCache = List.of();
    private String fontRowsKey = "";
    /** A picture was asked for from the start card: the placeholder block goes once the picture arrives. */
    private boolean replaceFirstOnAdd;
    private int dockX, dockY, dockW, dockH, partsH;
    /**
     * "All settings": the advanced inspector (fonts, motion, letters, board, effects, place, music, reveal) as a drawer
     * on the right. Static so it stays open across editor sessions, like the advanced panels did.
     */
    private static boolean simpleDrawer;
    /** The drawer sits beside the bottom bar; false = it ends above the bar because the screen is too narrow. */
    private boolean drawerSide;
    private int partsScroll;

    public static void devDrawer(boolean open) {
        simpleDrawer = open;
    }

    public static boolean devDrawerOpen() {
        return simpleDrawer;
    }

    /** Dev check: open or close the "What do you want to add?" cards. */
    public void devOpenAdd(boolean open) {
        this.addOpen = open;
    }

    /** Dev check: the kinds the picker lists, in order, and the group count. */
    public static List<HologramLayer.Kind> devFxKinds() {
        List<HologramLayer.Kind> out = new ArrayList<>();
        for (FxEntry e : FX_ENTRIES)
            out.add(e.kind());
        return out;
    }

    public static int devFxGroups() {
        return FX_GROUPS.length;
    }

    /** Dev check: opens or closes the grouped screen-effect picker (needs the start cards or + Add open). */
    public void devOpenFxPicker(boolean open) {
        if (open)
            openFxPicker();
        else
            closeFxPicker();
    }

    public boolean devFxPickerOpen() {
        return this.fxPickerOpen;
    }

    public void devFxSearch(String text) {
        this.fxSearch.setValue(text);
    }

    /** Dev check: the kinds the picker drew last frame, in order (only the ones that match the search). */
    public List<HologramLayer.Kind> devFxDrawn() {
        return new ArrayList<>(this.drawnFx);
    }

    /** Dev check: {content height, viewport height} of the picker's list last frame. */
    public int[] devFxScroll() {
        return new int[] { this.fxContentH, this.fxViewH };
    }

    public void devFxScrollTo(int px) {
        this.fxScroll = px;
    }

    /** Dev check: picks this screen effect in the picker, as a click on it would. */
    public void devPickFx(HologramLayer.Kind kind) {
        for (int i = 0; i < FX_ENTRIES.length; i++)
            if (FX_ENTRIES[i].kind() == kind)
                pickCard(SCREEN_CARD + i);
    }

    /** Dev check: {tooltip, x, y, w, h} of every control drawn last frame whose tooltip starts with one of {@code prefixes}. */
    public List<Object[]> devHitRects(String... prefixes) {
        List<Object[]> out = new ArrayList<>();
        for (Hit h : this.hits) {
            if (h.tooltip == null)
                continue;
            for (String p : prefixes) {
                if (h.tooltip.startsWith(p)) {
                    out.add(new Object[] { h.tooltip, h.x, h.y, h.w, h.h });
                    break;
                }
            }
        }
        return out;
    }

    /** Dev checks: "looks", "fonts" or "" for the side panel that is open. */
    public String devSide() {
        return this.simpleLooks ? "looks" : this.simpleFonts ? "fonts" : "";
    }

    /** Dev checks: left edge of the side panel (it must leave the middle of the screen free). */
    public int devSideX() {
        return this.rightX;
    }

    /** Dev checks: types {@code text} into the font search box. */
    public void devFontSearch(String text) {
        this.fontSearch.setValue(text);
    }

    /** Looks shown straight in the bottom bar; "All" opens the rest. */
    private static final String[] QUICK_LOOKS = { "sign", "neon", "wooden", "led", "cafe", "cyberpunk", "circus",
            "ticker", "station", "gold", "plain" };

    public boolean devStartOpen() {
        return this.startOpen;
    }

    /** Closes the start cards of a fresh hologram as if the player skipped them; keeps its block. */
    public void devCloseStart() {
        this.startOpen = false;
        this.editor.creatorStartSeen = true;
    }

    /** A brand-new hologram: one plain block, no effects (what the wand makes from the clicked block). */
    private static boolean looksFresh(List<HologramLayer> layers) {
        return layers.size() == 1 && layers.get(0).kind() == HologramLayer.Kind.BLOCK && layers.get(0).effects().isEmpty();
    }

    private void renderSimple(GuiGraphics g, int mx, int my, float pt) {
        this.groupBoxShown = false;
        this.hexVisible = false;
        this.colourTarget = null;
        this.textVisible = false;
        this.panelTop = 26;
        List<HologramLayer> layers = this.editor.creatorLayers();
        if (this.replaceFirstOnAdd) {
            this.replaceFirstOnAdd = false;
            if (layers.size() >= 2 && layers.get(0).kind() == HologramLayer.Kind.BLOCK && layers.get(0).effects().isEmpty()) {
                boolean hadGroup = this.editor.creatorSelectedGroup() != null;
                this.editor.creatorRemoveLayer(0);
                if (!hadGroup)
                    this.editor.creatorSelectLayer(this.editor.creatorLayers().size() - 1);
            }
        }

        this.fontSearchShown = false;
        this.lookSearchShown = false;
        this.fxSearchShown = false;
        boolean cards =this.startOpen || this.addOpen;
        boolean side = (this.simpleLooks || this.simpleFonts) && !cards && textSelected();
        if (!side && (this.simpleLooks || this.simpleFonts) && !cards)
            closeSide(); // the text part went away (deleted, another part picked)
        boolean hasTarget = this.editor.creatorRootSelected() || selectedLayer() != null || this.editor.creatorSelectedGroup() != null;
        boolean drawer = !side && simpleDrawer && !cards && hasTarget;
        // Folded, the drawer is still its tab rail on the right edge: a click on a tab opens it. Checks run the flat drawer.
        boolean railOnly = !drawer && !side && !cards && !flatDrawer && hasTarget;
        this.railOnly = railOnly;
        if (drawer || side) {
            this.rightW = Mth.clamp(this.width * 34 / 100, 224, 260) + (drawer && !flatDrawer ? RAIL_W : 0);
            this.rightX = this.width - this.rightW - 6;
            this.drawerSide = this.rightX - (this.leftX + this.leftW) - 16 >= 240;
        } else if (railOnly) {
            this.rightW = RAIL_W;
            this.rightX = this.width - this.rightW - 6;
            this.drawerSide = false;
        } else {
            this.rightW = 0;
            this.rightX = this.width;
            this.drawerSide = false;
        }
        // All settings holds everything the bottom bar does, so the bar goes while it is open. The timeline strip stays.
        boolean noDock = drawer && !this.tlOpen;
        if (!cards) {
            if (this.tlOpen) {
                layoutStrip();
            } else if (noDock) {
                this.dockX = this.dockW = this.dockH = 0;
                this.dockY = this.height - 8;
            } else {
                layoutDock();
            }
            this.panelBottom = this.drawerSide || noDock ? this.height - 8 : this.dockY - 4;
            g.enableScissor(this.leftX + this.leftW, this.panelTop, this.rightW > 0 ? this.rightX : this.width, this.dockY);
            this.editor.creatorGizmoRender(g, this.font, mx, my, this.width, this.height,
                    altHeld(), devShift || hasShiftDown(), hasControlDown());
            g.flush();
            g.disableScissor();
        }
        this.wholeBarShown = false;
        simpleBar(g, mx, my, cards);
        if (cards) {
            startCards(g, mx, my);
        } else {
            simpleParts(g, mx, my);
            if (this.tlOpen)
                timelineStrip(g, mx, my);
            else if (!noDock)
                simpleDock(g, mx, my);
            if (side)
                sidePanel(g, mx, my);
            if (drawer) {
                renderRight(g, mx, my);
                if (noDock && !flatDrawer && !this.editor.creatorRootSelected())
                    renderWholeBar(g, mx, my);
            } else if (railOnly) {
                renderRailOnly(g, mx, my);
            }
            int midL = this.leftX + this.leftW + 6;
            int midR = (this.rightW > 0 ? this.rightX : this.width) - 6;
            // Say what the handles do right now; with them off there are no arrows to drag.
            HologramGizmo.Mode gm = this.editor.creatorGizmoMode();
            String lead = gm == HologramGizmo.Mode.OFF ? "1-3: handles" : "Drag handles: " + gm.label.toLowerCase(Locale.ROOT);
            boolean canCrop = gm != HologramGizmo.Mode.OFF && this.editor.creatorTargetSupportsCrop();
            boolean canStretch = gm != HologramGizmo.Mode.OFF && this.editor.creatorTargetSupportsStretch();
            String modHint = (canCrop ? " · Alt+drag: crop" : "") + (canStretch ? " · Ctrl+drag: stretch" : "");
            String hint = lead + modHint + " · drag world: look · WASD: fly · scroll: zoom · F: frame";
            if (this.font.width(hint) > midR - midL)
                hint = lead + modHint + " · drag: look · WASD · F: frame";
            if (this.font.width(hint) > midR - midL)
                hint = lead + modHint;
            if (this.font.width(hint) > midR - midL)
                hint = lead;
            int hw = this.font.width(hint);
            if (hw <= midR - midL) {
                int hx = midL + (midR - midL - hw) / 2;
                // Nearly solid, in the panels' own text colour: it lies over the open world in both themes.
                g.fill(hx - 5, this.panelTop + 2, hx + hw + 5, this.panelTop + 14, panelA(0xF0));
                g.drawString(this.font, hint, hx, this.panelTop + 4, TEXT, false);
            }
            gizmoHiddenChip(g, mx, my, midL, midR, this.panelTop + 18);
            worldHover(mx, my);
            drawGizmoReadout(g);
        }

        renderColourPopover(g, mx, my);
        renderBarMenu(g, mx, my);
        renderCtxMenu(g, mx, my);
        this.hexBox.visible = this.hexVisible;
        this.textBox.visible = this.textVisible;
        this.groupBox.visible = this.groupBoxShown;
        this.fontSearch.visible = this.fontSearchShown;
        if (!this.fontSearchShown && this.fontSearch.isFocused()) {
            this.fontSearch.setFocused(false);
            setFocused(null);
        }
        this.fxSearch.visible = this.fxSearchShown;
        if (!this.fxSearchShown && this.fxSearch.isFocused()) {
            this.fxSearch.setFocused(false);
            setFocused(null);
        }
        this.lookSearch.visible = this.lookSearchShown;
        if (!this.lookSearchShown && this.lookSearch.isFocused()) {
            this.lookSearch.setFocused(false);
            setFocused(null);
        }
        if (this.tlBox != null) {
            this.tlBox.visible = this.tlBoxShown && this.tlBoxField >= 0;
            if (!this.tlBox.visible && this.tlBoxField >= 0)
                tlCloseBox(); // its chip is gone (selection changed, strip closed)
        }
        if (!this.groupBoxShown && renaming())
            commitRename(); // scrolled away or the list changed under it
        syncNumberBox();
        super.render(g, mx, my, pt);

        if (this.toast != null && System.currentTimeMillis() < this.toastUntil) {
            int tw = this.font.width(this.toast);
            int tx = (this.width - tw) / 2;
            int ty = (cards ? this.height - 20 : this.dockY - 16);
            g.fill(tx - 6, ty - 3, tx + tw + 6, ty + 11, panelA(0xE0));
            g.drawString(this.font, this.toast, tx, ty, GOLD, false);
        }
        if (this.confirmDiscard) {
            g.pose().pushPose();
            g.pose().translate(0.0F, 0.0F, 300.0F); // over the text boxes super.render just drew
            renderConfirmDiscard(g, mx, my);
            g.pose().popPose();
        }
        if (this.shortcuts) {
            g.pose().pushPose();
            g.pose().translate(0.0F, 0.0F, 300.0F);
            renderShortcuts(g, mx, my);
            g.pose().popPose();
        }
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            Hit h = this.hits.get(i);
            if (modalUp() && !h.modal)
                continue;
            if (h.tooltip != null && h.contains(mx, my) && this.activeDrag == null) {
                // Wrapped: one long line ran off both edges of the screen at GUI scale 3-4.
                g.renderTooltip(this.font, this.font.split(Component.literal(h.tooltip), Math.max(120, Math.min(240, this.width - 24))), mx, my);
                break;
            }
        }
    }

    /**
     * Where the handles are neither drawn nor grabbable: everything the render scissor cuts off, plus every panel. One
     * predicate for both, so a handle that is not visible can never take a click meant for (or behind) a panel.
     */
    private boolean gizmoCovered(double x, double y) {
        if (this.startOpen || this.addOpen)
            return true;
        if (x < this.leftX + this.leftW || y < this.panelTop || y >= this.dockY)
            return true;
        if (this.rightW > 0 && x >= this.rightX && (!this.railOnly || y < this.railBottom))
            return true;
        // Popovers drawn over the world: the handles' axis labels were drawn on top of the "···" menu.
        if (modalUp())
            return true;
        if (this.barMenu && inRect(x, y, this.barMenuX - 1, this.barMenuY - 1, this.barMenuW + 3, this.barMenuH + 2))
            return true;
        if (this.ctxMenu != null && inRect(x, y, this.ctxX - 1, this.ctxY - 1, this.ctxW + 2, this.ctxH + 2))
            return true;
        if (this.tlOpen && this.tlMenu != null && inRect(x, y, this.tlMenuX, this.tlMenuY, this.tlMenuW, this.tlMenuH))
            return true;
        if (this.tlOpen && this.tlCurveOpen && inRect(x, y, this.tlCurvePX, this.tlCurvePY, this.tlCurvePW, this.tlCurvePH))
            return true;
        return insideSimple(x, y);
    }

    /** True when a click here lands on the world: not on a panel, the bar or the dock, and no control under it. */
    private boolean overWorld(double x, double y) {
        if (insidePanels(x, y))
            return false;
        for (Hit h : this.hits)
            if (h.contains(x, y) && (h.click != null || h.drag != null || h.rightClick != null))
                return false;
        return x >= 0 && y >= 0 && x < this.width && y < this.height;
    }

    /** The part a click at (x, y) would pick in the world, or -1 (hidden and locked parts never count). */
    private int pickAt(double x, double y) {
        return this.editor.creatorPickPart(x, y, this.width, this.height);
    }

    /**
     * Outlines the part under the mouse in the world with the same gold box as hovering its row, so the click that
     * would pick it is visible first. Not while anything else owns the mouse (a drag, a handle, a panel).
     */
    private void worldHover(int mx, int my) {
        if (HologramRenderer.hoverLayer >= 0 || HologramRenderer.hoverGroup != null)
            return; // a row is hovered already
        if (this.activeDrag != null || this.orbiting || this.panning || this.confirmDiscard
                || this.editor.creatorGizmoDragging() || this.editor.creatorGizmoHovering())
            return;
        if (gizmoCovered(mx, my) || !overWorld(mx, my))
            return;
        int i = pickAt(mx, my);
        if (i >= 0) {
            HologramRenderer.hoverLayer = i;
            this.worldHoverPart = i;
        }
    }

    /** A click on the world released where it was pressed: selects the part under it (Shift/Ctrl adds or takes it out). */
    private boolean worldPick(double mx, double my) {
        int i = pickAt(mx, my);
        if (i < 0)
            return false;
        if (devMultiKey || hasShiftDown() || hasControlDown())
            this.editor.creatorToggleLayerSelection(i);
        else
            this.editor.creatorSelectLayer(i);
        this.hsvSource = -1;
        return true;
    }

    /** The number readout of a handle drag, in a small label near the pivot; never over a panel or popover. */
    private void drawGizmoReadout(GuiGraphics g) {
        String text = this.editor.creatorGizmoReadout();
        if (text == null)
            return;
        int[] p = this.editor.creatorGizmoPivotScreen(this.width, this.height);
        if (p == null)
            return;
        int tw = this.font.width(text), bw = tw + 8, bh = 12;
        int minX = this.leftX + this.leftW + 2, maxX = (this.rightW > 0 ? this.rightX : this.width) - 2 - bw;
        int minY = this.panelTop + 16, maxY = this.dockY - 2 - bh;
        if (maxX < minX || maxY < minY)
            return;
        // Spots to try, best first: the four corners next to the pivot (Move/Size handles leave at least one free),
        // then just outside the handles' bounds (Turn rings fill the whole area around the pivot). The first spot that
        // is on screen, under no panel and touches no handle wins; when none does, the old down-right spot (clamped).
        int gap = 14;
        java.util.List<int[]> spots = new java.util.ArrayList<>();
        spots.add(new int[] { p[0] + gap, p[1] + gap });
        spots.add(new int[] { p[0] - gap - bw, p[1] + gap });
        spots.add(new int[] { p[0] - gap - bw, p[1] - gap - bh });
        spots.add(new int[] { p[0] + gap, p[1] - gap - bh });
        int[] hb = this.editor.creatorGizmoBounds();
        if (hb != null) {
            int cx = (hb[0] + hb[2]) / 2 - bw / 2, cy = (hb[1] + hb[3]) / 2 - bh / 2;
            spots.add(new int[] { hb[2] + 6, hb[3] - bh });
            spots.add(new int[] { hb[0] - 6 - bw, hb[3] - bh });
            spots.add(new int[] { cx, hb[3] + 6 });
            spots.add(new int[] { cx, hb[1] - 6 - bh });
            spots.add(new int[] { hb[2] + 6, cy });
            spots.add(new int[] { hb[0] - 6 - bw, cy });
        }
        int x = Integer.MIN_VALUE, y = 0;
        for (int[] s : spots) {
            if (s[0] < minX || s[0] > maxX || s[1] < minY || s[1] > maxY)
                continue;
            if (readoutCovered(s[0], s[1], bw, bh) || this.editor.creatorGizmoOverlaps(s[0], s[1], bw, bh, 2))
                continue;
            x = s[0];
            y = s[1];
            break;
        }
        if (x == Integer.MIN_VALUE) {
            x = Mth.clamp(p[0] + gap, minX, maxX);
            y = Mth.clamp(p[1] + gap, minY, maxY);
            if (readoutCovered(x, y, bw, bh))
                return;
        }
        g.fill(x, y, x + bw, y + bh, panelA(0xE0));
        outline(g, x, y, bw, bh, GOLD);
        g.drawString(this.font, text, x + 4, y + 2, GOLD, false);
        noteFit("readout", x + 4, x + 4 + tw, x, x + bw);
        this.readoutShown = text;
        this.readoutRect[0] = x;
        this.readoutRect[1] = y;
        this.readoutRect[2] = bw;
        this.readoutRect[3] = bh;
    }

    private boolean readoutCovered(int x, int y, int bw, int bh) {
        return gizmoCovered(x, y) || gizmoCovered(x + bw - 1, y) || gizmoCovered(x, y + bh - 1) || gizmoCovered(x + bw - 1, y + bh - 1);
    }

    /** Dev checks: does the readout drawn last frame touch a handle (2 px slack)? */
    public boolean devReadoutOverHandles() {
        return this.readoutShown != null && this.editor.creatorGizmoOverlaps(this.readoutRect[0], this.readoutRect[1],
                this.readoutRect[2], this.readoutRect[3], 0);
    }

    private static boolean inRect(double x, double y, int rx, int ry, int rw, int rh) {
        return x >= rx && x < rx + rw && y >= ry && y < ry + rh;
    }

    private boolean gizmoChipShown;
    private int gizmoChipX, gizmoChipY, gizmoChipW;

    /** "Gizmo hidden - F to frame": shown while the handles' pivot is off screen or under a panel; a click re-frames. */
    private void gizmoHiddenChip(GuiGraphics g, int mx, int my, int midL, int midR, int y) {
        this.gizmoChipShown = false;
        if (!this.editor.creatorGizmoHidden(this.width, this.height))
            return;
        String label = "Gizmo hidden · F to frame";
        if (this.font.width(label) + 14 > midR - midL)
            label = "Gizmo hidden · F";
        int w = Math.min(midR - midL, this.font.width(label) + 14);
        if (w < 40)
            return;
        int x = midL + (midR - midL - w) / 2;
        this.gizmoChipShown = true;
        this.gizmoChipX = x;
        this.gizmoChipY = y;
        this.gizmoChipW = w;
        button(g, mx, my, x, y, w, 15, label, true, true, this.editor::creatorFrameCamera).tooltip =
                "The handles' pivot is off screen or behind a panel. Click (or press F) to frame the hologram";
    }

    private boolean insideSimple(double mx, double my) {
        if (this.colourPop && inRect(mx, my, this.colourPopX, this.colourPopY, this.colourPopW, this.colourPopH))
            return true;
        if (my < this.panelTop)
            return true;
        if (this.startOpen || this.addOpen)
            return true;
        if (mx >= this.leftX && mx < this.leftX + this.leftW && my >= this.panelTop && my < this.panelTop + this.partsH)
            return true;
        if (this.rightW > 0 && mx >= this.rightX && mx < this.rightX + this.rightW && my < (this.railOnly ? this.railBottom : this.panelBottom))
            return true;
        return mx >= this.dockX && mx < this.dockX + this.dockW && my >= this.dockY && my < this.dockY + this.dockH;
    }

    /** Padding added to a top bar label for the button's own width. */
    private int barW(String label, boolean compact) {
        return this.font.width(label) + (compact ? 10 : 14);
    }

    /** Width the non-card top bar needs with full or compact labels (left group + gap + right group). */
    private int barNeed(boolean compact) {
        String[] names = compact ? new String[] { "Move", "Turn", "Size" } : new String[] { "✥ Move", "⟳ Turn", "⤢ Size" };
        int left = 6 + barW(barLabel("Undo", compact), compact) + 2 + barW(barLabel("Redo", compact), compact)
                + (compact ? 6 : 8);
        for (String n : names)
            left += barW(n, compact) + 2;
        int right = barW("✔ Done", compact) + 4 + barW(barLabel("Cancel", compact), compact) + 4
                + Math.max(barW(barLabel("Pause", compact), compact), barW(barLabel("Play", compact), compact)) + 4
                + barW("···", compact) + 4 + barW("Sure?", compact) + 6 + 19;
        return left + 10 + right;
    }

    /**
     * Top bar: undo/redo, the three handle modes, Play/Pause, a "more" popover and Done.
     * Labels shorten (and the glyphs go) when the full ones would not fit, e.g. at GUI scale 4 on a 1080p window.
     */
    /** Top-bar label with its icon; the compact bar drops the icons to save room. */
    private static String barLabel(String word, boolean compact) {
        if (compact)
            return word;
        return switch (word) {
            case "Undo" -> "↶ Undo";
            case "Redo" -> "↷ Redo";
            case "Cancel" -> "✕ Cancel";
            case "Pause" -> "❚❚ Pause";
            case "Play" -> "▶ Play";
            default -> word;
        };
    }

    private void simpleBar(GuiGraphics g, int mx, int my, boolean cards) {
        g.fill(0, 0, this.width, 22, panelA(0xC0));
        int x = 6, y = 4;
        boolean compact = !cards && barNeed(false) > this.width;
        if (cards) {
            this.barMenu = false;
            g.drawString(this.font, this.startOpen ? "New hologram" : "Add a part", x + 2, y + 4, TEXT, false);
        } else {
            x += button(g, mx, my, x, y, barW(barLabel("Undo", compact), compact), 15, barLabel("Undo", compact), false, this.editor.creatorCanUndo(), () -> {
                this.editor.undo();
                this.hsvSource = -1;
            }).w + 2;
            hits.get(hits.size() - 1).tooltip = "Undo (Ctrl+Z)";
            x += button(g, mx, my, x, y, barW(barLabel("Redo", compact), compact), 15, barLabel("Redo", compact), false, this.editor.creatorCanRedo(), () -> {
                this.editor.redo();
                this.hsvSource = -1;
            }).w + (compact ? 6 : 8);
            hits.get(hits.size() - 1).tooltip = "Redo (Ctrl+Y)";
            HologramGizmo.Mode[] modes = { HologramGizmo.Mode.MOVE, HologramGizmo.Mode.ROTATE, HologramGizmo.Mode.SCALE };
            String[] names = compact ? new String[] { "Move", "Turn", "Size" } : new String[] { "✥ Move", "⟳ Turn", "⤢ Size" };
            for (int i = 0; i < modes.length; i++) {
                HologramGizmo.Mode m = modes[i];
                boolean on = this.editor.creatorGizmoMode() == m;
                int bw = barW(names[i], compact);
                button(g, mx, my, x, y, bw, 15, names[i], on, true,
                        () -> this.editor.creatorSetGizmoMode(on ? HologramGizmo.Mode.OFF : m))
                        .tooltip = "Handle: " + m.label + " (" + (i + 1) + "). Drag the arrows in the world; click again to hide them.";
                x += bw + 2;
            }
        }
        int leftEnd = x;
        int rx = this.width - 6;
        int doneW = barW("✔ Done", compact);
        rx -= doneW;
        primaryButton(g, mx, my, rx, y, doneW, 15, "✔ Done", this.editor::saveAndClose).tooltip = this.dirty
                ? "Save and close (Ctrl+S). You have unsaved changes." : "Save and close (Ctrl+S). Nothing changed yet.";
        if (this.dirty) {
            // unsaved marker: a small gold dot in the button's corner
            g.fill(rx + doneW - 5, y + 2, rx + doneW - 2, y + 5, GOLD);
        }
        rx -= 19;
        displayCog(g, mx, my, rx, y);
        if (cards) {
            int cw = this.font.width(this.addOpen || this.fxPickerOpen ? "Back" : "Cancel") + 14;
            rx -= cw + 4;
            button(g, mx, my, rx, y, cw, 15, this.addOpen || this.fxPickerOpen ? "Back" : "Cancel", false, true, () -> {
                if (this.fxPickerOpen)
                    closeFxPicker();
                else if (this.addOpen)
                    this.addOpen = false;
                else
                    requestCancel();
            }).tooltip = this.fxPickerOpen ? "Back to the start cards (Esc)" : this.addOpen ? "Back to the editor (Esc)" : "Close without saving (Esc)";
            return;
        }
        int aw = barW(barLabel("Cancel", compact), compact);
        rx -= aw + 4;
        button(g, mx, my, rx, y, aw, 15, barLabel("Cancel", compact), false, true, this::requestCancel)
                .tooltip = "Cancel: close without saving (Esc). Asks first when something changed.";
        // Play/Pause stays on the bar: the animation of the thing being edited is the first thing anyone wants to stop.
        boolean paused = HologramRenderer.isPaused();
        int pw = Math.max(barW(barLabel("Pause", compact), compact), barW(barLabel("Play", compact), compact));
        rx -= pw + 4;
        button(g, mx, my, rx, y, pw, 15, barLabel(paused ? "Play" : "Pause", compact), paused, true,
                () -> HologramRenderer.setPaused(!HologramRenderer.isPaused()))
                .tooltip = "Play or pause every animation in the editor (P). Pause to inspect one pose.";
        int mw = barW("···", compact);
        rx -= mw + 4;
        int moreX = rx;
        button(g, mx, my, rx, y, mw, 15, "···", this.barMenu, true, () -> this.barMenu = !this.barMenu)
                .tooltip = "More: frame camera, restart clock, editor font and size, copy and paste";
        this.hits.get(this.hits.size() - 1).menuToggle = true;
        // Whole-hologram delete, as the Advanced footer has it; two clicks, so it is safe next to the other buttons.
        int dw = barW("Sure?", compact);
        rx -= dw + (compact ? 6 : 10);
        deleteButton(g, mx, my, rx, y, dw, 15);
        noteFit("top bar groups", leftEnd, rx, leftEnd, rx);
        this.barMenuAnchor = moreX + mw;
    }

    private int barMenuAnchor;

    /** The display cog in the top bar: opens the popover; Ctrl flips light/dark, Shift steps the GUI scale. */
    private void displayCog(GuiGraphics g, int mx, int my, int x, int y) {
        // An open popover follows the cog, so one reopened by a rebuild moves here from the corner.
        this.displayCog.setPosition(x, y);
        this.displayCog.setSize(15, 15);
        Hit h = button(g, mx, my, x, y, 15, 15, "", false, true,
                () -> this.display.press(hasControlDown(), hasShiftDown()));
        if (!this.display.popover.isOpen())
            h.tooltip = "Display: theme and this editor's GUI scale. Ctrl+click flips light/dark, Shift+click steps the scale.";
        io.github.watdafawx.foxui.KitSprites.drawIcon(g, HologramUi.theme(),
                io.github.watdafawx.foxui.KitSprites.Icon.SETTINGS, x, y, TEXT);
    }
    private io.github.watdafawx.foxui.KitDisplayMenu display;
    private io.github.watdafawx.foxui.KitIconButton displayCog;

    /** Dev hook: the display menu. */
    public io.github.watdafawx.foxui.KitDisplayMenu devDisplay() {
        return this.display;
    }

    /** One entry of the "more" popover. */
    private record MenuItem(String label, boolean lit, boolean enabled, String tip, Runnable run) {
        /** A section caption between groups of entries: no action, not a control. */
        static MenuItem caption(String text) {
            return new MenuItem(text, false, false, null, null);
        }

        boolean isCaption() {
            return this.run == null;
        }
    }

    /** The "···" popover, grouped: Edit, Copy and paste, View, Editor. Entries keep their tooltips (checks find them there). */
    private List<MenuItem> barMenuItems() {
        List<MenuItem> out = new ArrayList<>();
        out.add(MenuItem.caption("Edit"));
        out.add(new MenuItem("Revert to saved", false, this.editor.creatorChangedSinceOpen(),
                "Revert to saved: go back to how the hologram was when you opened the editor (undo brings your changes back)", () -> {
            this.editor.creatorRevertToSaved();
            this.expanded = -1;
            toast("Reverted to saved");
        }));
        out.add(MenuItem.caption("Copy & paste"));
        boolean root = this.editor.creatorRootSelected();
        HologramLayer sel = selectedLayer();
        out.add(new MenuItem("Copy part", false, !root && sel != null, "Copy part: remember the selected part (not its group)", () -> {
            HologramLayer l = selectedLayer();
            if (l != null) {
                layerClip = l;
                toast("Copied part: " + l.shortName());
            }
        }));
        out.add(new MenuItem("Paste part", false, layerClip != null && this.editor.creatorLayers().size() < HologramLayer.MAX_LAYERS,
                "Paste part: add the copied part as a new part on top (works between holograms)", () -> {
            if (layerClip != null) {
                this.editor.creatorAddLayer(layerClip.withUid("").withGroupId(""));
                toast("Pasted part");
            }
        }));
        out.add(new MenuItem("Copy part state", false, !root && sel != null,
                "Copy part state: remember size, stretch, rotation, glow, motion and effects (Ctrl+Shift+C)", () -> {
            HologramLayer l = selectedLayer();
            if (l != null)
                copyPartState(l);
        }));
        out.add(new MenuItem("Paste part state", false, !root && sel != null && HologramClipboard.hasLayerState(),
                "Paste part state: apply copied size, stretch, rotation, glow, motion and effects to the selected part(s) (Ctrl+Shift+V)", () -> {
            pastePartState(this.editor.creatorSelectedLayer());
        }));
        out.add(new MenuItem("Copy hologram", false, true, "Copy hologram: every part, motion and setting (Shift+RClick with the Wand pastes it)", () -> {
            this.editor.creatorCopyHologram();
            toast("Copied hologram");
        }));
        out.add(new MenuItem("Paste hologram", false, this.editor.creatorCanPasteHologram(),
                "Paste hologram: replace what is open with the copied hologram (undo brings it back)", () -> {
            this.editor.creatorPasteHologram();
            toast("Pasted hologram");
        }));
        int rep = HologramClipboard.repeat();
        out.add(new MenuItem("Wand paste ×" + rep, rep > 1, true,
                "Wand paste count: how many copies Shift+RClick with the Wand drops in a row. Click for 1, 2, 3 ... 32.", () -> {
            HologramClipboard.cycleRepeat();
            toast("Wand paste: " + HologramClipboard.repeat() + (HologramClipboard.repeat() == 1 ? " copy" : " copies in a row"));
        }));
        out.add(new MenuItem("Place copy beside me", false, this.editor.creatorCanPasteHologram(),
                "Place copy beside me: put the copied hologram into the world a few blocks in front of you",
                this.editor::creatorPlaceCopyBesideMe));
        out.add(new MenuItem("Save as blueprint", false, true,
                "Save as blueprint: keep this whole hologram in your editor settings. It shows as a card when you start a new hologram, "
                        + "in every world. Up to " + HologramEditorPrefs.MAX_BLUEPRINTS + "; the oldest goes first.", () -> {
            String name = HologramEditorPrefs.addBlueprint(this.editor.creatorBlueprintName(), this.editor.creatorBlueprintTag());
            toast("Saved blueprint: " + name);
        }));
        out.add(MenuItem.caption("View"));
        out.add(new MenuItem("Frame camera", false, true, "Frame: put the editor camera in front of the hologram (F)",
                this.editor::creatorFrameCamera));
        out.add(new MenuItem("Restart clock (T=0)", false, true, "Restart clock: every animation starts again from zero",
                HologramRenderer::restartClock));
        out.add(MenuItem.caption("Editor"));
        int uf = HologramEditorPrefs.uiFont(), us = HologramEditorPrefs.uiFontSize();
        out.add(new MenuItem("Font: " + HologramUiFont.NAMES[uf], uf != 0, true,
                "Editor font: Minecraft, Smooth (your system's sans font, sharp at any scale) or Unicode (thin pixels). Click to cycle.",
                () -> {
                    HologramEditorPrefs.setUiFont((HologramEditorPrefs.uiFont() + 1) % HologramUiFont.NAMES.length,
                            HologramEditorPrefs.uiFontSize());
                    this.font = HologramUiFont.font(this.minecraft.font);
                    toast("Editor font: " + HologramUiFont.NAMES[HologramEditorPrefs.uiFont()]);
                }));
        out.add(new MenuItem("Text size: " + HologramUiFont.SIZES[us], us != 1, uf == 1,
                "Smooth font size: Small, Normal, Large. For a bigger editor overall use the GUI scale above.",
                () -> {
                    HologramEditorPrefs.setUiFont(HologramEditorPrefs.uiFont(), (HologramEditorPrefs.uiFontSize() + 1) % HologramUiFont.SIZES.length);
                    this.font = HologramUiFont.font(this.minecraft.font);
                    toast("Text size: " + HologramUiFont.SIZES[HologramEditorPrefs.uiFontSize()]);
                }));
        out.add(new MenuItem("Shortcuts", false, true, "Shortcuts: every key and mouse action of the editor (?)",
                this::openShortcuts));
        return out;
    }

    /** The popover itself; drawn last so its controls win clicks over everything behind. */
    private void renderBarMenu(GuiGraphics g, int mx, int my) {
        if (!this.barMenu) {
            this.barMenuScroll = 0;
            return;
        }
        List<MenuItem> items = barMenuItems();
        int w = 0;
        int content = 0;
        for (MenuItem it : items) {
            w = Math.max(w, this.font.width(it.label()));
            content += it.isCaption() ? CAPTION_H : 17;
        }
        w += 14;
        // The grouped menu is taller than a small window at a big GUI scale: it scrolls instead of running off the screen.
        int avail = Math.max(60, this.height - 23 - 6);
        int h = Math.min(content + 4, avail);
        int maxScroll = Math.max(0, content + 4 - h);
        this.barMenuScroll = Mth.clamp(this.barMenuScroll, 0, maxScroll);
        int x = Mth.clamp(this.barMenuAnchor - w - 2 - (maxScroll > 0 ? 4 : 0), 4, Math.max(4, this.width - w - 4));
        int y = 23;
        this.barMenuX = x;
        this.barMenuY = y;
        this.barMenuW = w + 4 + (maxScroll > 0 ? 4 : 0);
        this.barMenuH = h;
        int bw = w + 6 + (maxScroll > 0 ? 4 : 0);
        g.fill(x - 1, y - 1, x + bw - 1, y + h + 1, panelA(0xF0));
        outline(g, x - 1, y - 1, bw, h + 2, PANEL_BORDER);
        // A hit under the whole box, so a click between two entries is swallowed instead of reaching the editor.
        Hit box = hit(x - 1, y - 1, bw, h + 2);
        box.click = () -> {
        };
        box.wheel = d -> this.barMenuScroll = Mth.clamp(this.barMenuScroll - (int) (d * 17), 0, maxScroll);
        int clipTop = y, clipBottom = y + h;
        int outerTop = this.hitClipTop, outerBottom = this.hitClipBottom;
        g.enableScissor(x, clipTop, x + bw - 2, clipBottom);
        this.hitClipTop = clipTop;
        this.hitClipBottom = clipBottom;
        int iy = y + 2 - this.barMenuScroll;
        for (MenuItem it : items) {
            if (it.isCaption()) {
                g.drawString(this.font, it.label().toUpperCase(Locale.ROOT), x + 4, iy + 2, FAINT, false);
                noteFit("menu caption " + it.label(), x + 4, x + 4 + this.font.width(it.label().toUpperCase(Locale.ROOT)),
                        x, x + w + 4);
                iy += CAPTION_H;
                continue;
            }
            MenuItem item = it;
            button(g, mx, my, x + 2, iy, w, 15, it.label(), it.lit(), it.enabled(), () -> {
                this.barMenu = false;
                item.run().run();
            }).tooltip = it.tip();
            iy += 17;
        }
        g.disableScissor();
        this.hitClipTop = outerTop;
        this.hitClipBottom = outerBottom;
        if (maxScroll > 0)
            scrollbar(g, x + bw - 5, clipTop, h, this.barMenuScroll, maxScroll);
    }

    private static final int CAPTION_H = 11;
    private int barMenuScroll;

    /**
     * Right-click on a part row: a small menu instead of removing the part at once. A row outside the selection becomes
     * the selection first, so every entry acts on what is highlighted (the same bulk paths as the buttons and keys).
     */
    private void copyPartState(HologramLayer layer) {
        HologramClipboard.copyLayerState(layer);
        toast("Copied state from " + layer.shortName());
    }

    private void pastePartState(int sel) {
        HologramLayer src = HologramClipboard.layerState();
        if (src == null || sel < 0 || sel >= this.editor.creatorLayers().size())
            return;
        this.editor.creatorPushUndo();
        this.editor.creatorUpdateLayer(sel, l -> l.withStyleFrom(src));
        int count = Math.max(1, this.editor.creatorSelectionCount());
        toast("Pasted state onto " + (count > 1 ? count + " parts" : this.editor.creatorLayers().get(sel).shortName()));
    }

    private void openPartMenu(int li) {
        List<HologramLayer> layers = this.editor.creatorLayers();
        if (li < 0 || li >= layers.size())
            return;
        if (!this.editor.creatorSelectionHas(li))
            this.editor.creatorSelectLayer(li);
        HologramLayer layer = layers.get(li);
        int count = Math.max(1, this.editor.creatorSelectionCount());
        boolean many = count > 1;
        String what = many ? count + " parts" : layer.shortName();
        List<HologramGroup> groups = this.editor.creatorGroups();
        String own = groupOf(layer, groups);
        List<MenuItem> items = new ArrayList<>();
        items.add(new MenuItem("Rename (F2)", false, !many, "Rename: give this part its own name", () -> startRenamePart(li)));
        boolean can = layers.size() < HologramLayer.MAX_LAYERS;
        items.add(new MenuItem("Duplicate (Ctrl+D)", false, can, "Duplicate: copy " + what, () -> {
            this.editor.creatorDuplicateSelection(li);
            toast("Copied " + what);
        }));
        items.add(new MenuItem("Copy state", false, true,
                "Copy state: copy size, stretch, rotation, glow, motion and effects from " + layer.shortName(),
                () -> copyPartState(layer)));
        items.add(new MenuItem("Paste state", false, HologramClipboard.hasLayerState(),
                "Paste state: apply copied size, stretch, rotation, glow, motion and effects onto " + what,
                () -> pastePartState(li)));
        boolean visible = layer.visible();
        items.add(new MenuItem(visible ? "Hide" : "Show", false, true, (visible ? "Hide " : "Show ") + what, () -> {
            if (this.tlOpen) {
                tlKeyVisible(li);
                return;
            }
            this.editor.creatorToggleLayerEye(li);
            toast((visible ? "Hidden " : "Visible ") + what);
        }));
        boolean solo = this.editor.creatorSoloed(li);
        items.add(new MenuItem(solo ? "Solo off" : "Solo", solo, true,
                solo ? "Solo off: show every part again" : "Solo: show only this part while editing",
                () -> this.editor.creatorToggleSolo(li)));
        boolean locked = layer.locked();
        items.add(new MenuItem(locked ? "Unlock" : "Lock", locked, true,
                (locked ? "Unlock: let the handles and world clicks reach " : "Lock: keep the handles and world clicks off ") + what,
                () -> {
                    this.editor.creatorToggleLocked(li);
                    toast((locked ? "Unlocked " : "Locked ") + what);
                }));
        if (many) {
            int movable = this.editor.creatorArrangeCount();
            items.add(new MenuItem("Arrange ▸", false, movable >= 2,
                    movable >= 2 ? "Arrange: line up or space out " + movable + " of the " + what
                            : "Arrange: needs two parts that are not locked or inside a selected group",
                    () -> openArrangeMenu(li)));
        }
        int shown = 0;
        for (HologramGroup gr : groups) {
            if (gr.id().equals(own) || shown >= 6)
                continue;
            shown++;
            String gid = gr.id(), gname = gr.name();
            items.add(new MenuItem("Into " + gname, false, true, "Move " + what + " into " + gname, () -> {
                this.editor.creatorSetSelectionGroup(li, gid);
                toast("Moved " + what + " into " + gname);
            }));
        }
        if (!own.isEmpty())
            items.add(new MenuItem("Ungroup", false, true, "Ungroup: take " + what + " out of its group", () -> {
                this.editor.creatorSetSelectionGroup(li, "");
                toast("Ungrouped " + what);
            }));
        else {
            boolean room = groups.size() < HologramGroup.MAX_GROUPS;
            items.add(new MenuItem("New group", false, room, "New group from " + what, () -> {
                String gid = this.editor.creatorAddGroupFromSelection(li);
                HologramGroup made = groupById(this.editor.creatorGroups(), gid);
                if (made != null)
                    toast("New group " + made.name());
            }));
        }
        List<String> blocks = new ArrayList<>();
        for (int i = 0; i < layers.size(); i++)
            if (layers.get(i).kind() == HologramLayer.Kind.BLOCK && this.editor.creatorSelectionHas(i))
                blocks.add(layers.get(i).uid());
        if (!blocks.isEmpty())
            items.add(new MenuItem("Freeze to model", false, !HologramFreeze.running(this.editor),
                    "Freeze to model: keep " + what + " looking the same if the block's mod is removed (Ctrl+Z undoes)",
                    () -> HologramFreeze.start(this.editor, blocks, this::toast)));
        boolean removable = layers.size() > count;
        items.add(new MenuItem("Remove (Del)", false, removable,
                removable ? "Remove " + what + " (Ctrl+Z brings it back)" : "Remove: a hologram needs at least one part", () -> {
                    this.editor.creatorRemoveSelection(li);
                    this.expanded = -1;
                    this.hsvSource = -1;
                    toast("Removed " + what + " (Ctrl+Z to undo)");
                }));
        this.ctxMenu = items;
        this.ctxTitle = what;
        this.ctxAnchorX = (int) this.lastMouseX;
        this.ctxAnchorY = (int) this.lastMouseY;
        this.barMenu = false;
    }

    private static final String[] AXES = { "X", "Y", "Z" };

    /** Keeps the menu where it is while its entries are swapped for another level (Arrange, Align, back). */
    private void swapCtxMenu(List<MenuItem> items, String title) {
        this.ctxMenu = items;
        this.ctxTitle = title;
    }

    /** Second level of the part menu: Align (per axis) and Distribute (per axis, three or more parts). */
    private void openArrangeMenu(int li) {
        int n = this.editor.creatorArrangeCount();
        List<MenuItem> items = new ArrayList<>();
        for (int a = 0; a < 3; a++) {
            int axis = a;
            String ax = AXES[a];
            items.add(new MenuItem("Align " + ax + " ▸", false, n >= 2, "Align " + ax + ": choose min, centre or max of " + n + " parts",
                    () -> openAlignMenu(li, axis)));
        }
        for (int a = 0; a < 3; a++) {
            int axis = a;
            String ax = AXES[a];
            items.add(new MenuItem("Distribute " + ax, false, n >= 3,
                    n >= 3 ? "Distribute " + ax + ": space " + n + " parts evenly between the outer two on " + ax
                            : "Distribute " + ax + ": needs three parts",
                    () -> {
                        toast(this.editor.creatorDistribute(axis) ? "Spaced " + n + " parts evenly on " + ax : "Already evenly spaced");
                    }));
        }
        items.add(new MenuItem("◂ Back", false, true, "Back to the part menu", () -> backToPartMenu(li)));
        swapCtxMenu(items, "Arrange " + n + " parts");
    }

    private void openAlignMenu(int li, int axis) {
        int n = this.editor.creatorArrangeCount();
        String ax = AXES[axis];
        String[] how = { "min", "centre", "max" };
        List<MenuItem> items = new ArrayList<>();
        for (int m = 0; m < 3; m++) {
            int mode = m;
            items.add(new MenuItem(Character.toUpperCase(how[m].charAt(0)) + how[m].substring(1), false, true,
                    "Align " + ax + " to " + how[m] + ": put " + n + " parts at the " + (m == 0 ? "lowest" : m == 1 ? "middle" : "highest")
                            + " " + ax,
                    () -> toast(this.editor.creatorAlign(axis, mode) ? "Aligned " + n + " parts on " + ax : "Already aligned")));
        }
        items.add(new MenuItem("◂ Back", false, true, "Back to Arrange", () -> openArrangeMenu(li)));
        swapCtxMenu(items, "Align " + ax);
    }

    private void backToPartMenu(int li) {
        int ax = this.ctxAnchorX, ay = this.ctxAnchorY;
        openPartMenu(li);
        this.ctxAnchorX = ax;
        this.ctxAnchorY = ay;
    }

    /** The right-click menu; drawn after everything else so its entries win clicks. */
    private void renderCtxMenu(GuiGraphics g, int mx, int my) {
        List<MenuItem> items = this.ctxMenu;
        if (items == null)
            return;
        int w = this.font.width(this.ctxTitle);
        for (MenuItem it : items)
            w = Math.max(w, this.font.width(it.label()));
        w = Math.min(w + 14, Math.max(60, this.width - 12));
        int h = items.size() * 15 + 16;
        int x = Mth.clamp(this.ctxAnchorX + 2, 4, Math.max(4, this.width - w - 6));
        int y = Mth.clamp(this.ctxAnchorY + 2, 24, Math.max(24, this.height - h - 4));
        this.ctxX = x;
        this.ctxY = y;
        this.ctxW = w + 4;
        this.ctxH = h;
        g.fill(x - 1, y - 1, x + w + 5, y + h + 1, panelA(0xF0));
        outline(g, x - 1, y - 1, w + 6, h + 2, PANEL_BORDER);
        hit(x - 1, y - 1, w + 6, h + 2).click = () -> {
        };
        g.drawString(this.font, ellipsize(this.ctxTitle, w), x + 3, y + 3, MUTED, false);
        int iy = y + 14;
        for (MenuItem it : items) {
            MenuItem item = it;
            button(g, mx, my, x + 2, iy, w, 13, it.label(), it.lit(), it.enabled(), () -> {
                this.ctxMenu = null;
                item.run().run();
            }).tooltip = "Menu: " + it.tip();
            iy += 15;
        }
    }

    private record Card(String title, String sub, String icon, int bg, int fg) {
    }

    private static final Card[] CARDS = {
            new Card("Sign", "Shop, neon, ticker", "Aa", 0xFF2A0A33, 0xFFFF6AD0),
            new Card("Block display", "Any block, floating", "▣", 0xFF3A2A1A, 0xFFE8C890),
            new Card("Mob statue", "Posed, animated", "☺", 0xFF1A2A1A, 0xFF8BE88B),
            new Card("Picture or 3D", "Image, GIF, model", "▤", 0xFF1A2433, 0xFF8BC4FF),
            new Card("Magic circle", "Spinning runes", "◎", 0xFF2A1A33, 0xFFC9A0FF),
            new Card("Particle swirl", "Vortex, fountain", "✦", 0xFF1A2A33, 0xFF8BE8E8),
            new Card("Sprite effect", "Fire, portal, zaps", "✧", 0xFF33201A, 0xFFFFA060),
            new Card("Game particle", "Smoke, flames", "≈", 0xFF262626, 0xFFD0D0D0),
            new Card("Copy from world", "Blocks or a build", "⌖", 0xFF33281A, 0xFFFFC44D) };
    private static final int CARD_GRAB = 8;
    /**
     * Screen effects: one grouped picker ("SCREEN EFFECTS" tile on the start panel opens it); picked as card
     * {@code SCREEN_CARD + i}, i = index into {@link #FX_ENTRIES}. Entries are listed group by group, in this order.
     */
    private record FxEntry(HologramLayer.Kind kind, int group, String blurb, int bg, int fg) {
        String title() {
            return HologramLens.title(this.kind);
        }
    }

    private static final String[] FX_GROUPS = { "Lens & distortion", "Colour & glass", "Glitch & retro", "Impact & energy" };
    private static final FxEntry[] FX_ENTRIES = {
            new FxEntry(HologramLayer.Kind.LENS, 0, "Bends what is behind it", 0xFF1A1026, 0xFFFFA050),
            new FxEntry(HologramLayer.Kind.RIPPLE, 0, "Expanding shockwave ripple", 0xFF10202A, 0xFF8FD8FF),
            new FxEntry(HologramLayer.Kind.HAZE, 0, "Shimmering hot air", 0xFF2A1A10, 0xFFFFB070),
            new FxEntry(HologramLayer.Kind.SHIMMER, 0, "Rising heat waves for lava and forges", 0xFF2A1810, 0xFFFF9A50),
            new FxEntry(HologramLayer.Kind.VORTEX, 0, "Whirlpool and timewarp swirl", 0xFF1A1430, 0xFF9A7CFF),
            new FxEntry(HologramLayer.Kind.KALEIDO, 0, "Turning tunnel, mirrored wedges", 0xFF201030, 0xFFC070FF),
            new FxEntry(HologramLayer.Kind.STARFIELD, 0, "Parallax starfield and nebula window", 0xFF141028, 0xFF9A70FF),
            new FxEntry(HologramLayer.Kind.SKYBOX, 0, "Sky opening or walk-in dome", 0xFF14263F, 0xFF8ACFFF),
            new FxEntry(HologramLayer.Kind.RIFT, 0, "Jagged tear in space-time", 0xFF241030, 0xFFD050FF),
            new FxEntry(HologramLayer.Kind.CHROMA, 1, "Colour burst or torn bands", 0xFF2A1020, 0xFFFF6090),
            new FxEntry(HologramLayer.Kind.TINT, 1, "Mono, invert, thermal, sepia", 0xFF202020, 0xFF7AD7FF),
            new FxEntry(HologramLayer.Kind.FROST, 1, "Frosted glass, depth blur", 0xFF102030, 0xFFCFEFFF),
            new FxEntry(HologramLayer.Kind.CAUSTICS, 1, "Blue-green water with light bands", 0xFF102A2E, 0xFF7FE0FF),
            new FxEntry(HologramLayer.Kind.SCANNER, 1, "Night vision or thermal scanner", 0xFF10240F, 0xFF6DFF7A),
            new FxEntry(HologramLayer.Kind.RAIN, 1, "Raindrops running down glass", 0xFF14202E, 0xFFCFE8FF),
            new FxEntry(HologramLayer.Kind.MIST, 1, "Depth-softened fog or smoky embers", 0xFF18222C, 0xFFB8D8FF),
            new FxEntry(HologramLayer.Kind.AURORA, 1, "Northern lights or plasma ribbons", 0xFF102824, 0xFF4AFFC8),
            new FxEntry(HologramLayer.Kind.GLITCH, 2, "Shifted slices, corrupt blocks", 0xFF102A1A, 0xFF60FF9A),
            new FxEntry(HologramLayer.Kind.PIXELATE, 2, "Big pixels, CRT screen", 0xFF14201A, 0xFF9AE0B0),
            new FxEntry(HologramLayer.Kind.VHS, 2, "VHS tape or red-cyan 3D", 0xFF241A2E, 0xFFE0A8FF),
            new FxEntry(HologramLayer.Kind.ZOOM, 3, "Rush toward the middle, impact", 0xFF2A2410, 0xFFFFE080),
            new FxEntry(HologramLayer.Kind.LIGHTNING, 3, "Whiteout flash that comes back", 0xFF22223A, 0xFFDFE8FF),
            new FxEntry(HologramLayer.Kind.SHIELD, 3, "Hex force-field dome", 0xFF0F2433, 0xFF5AD2FF),
            new FxEntry(HologramLayer.Kind.GODRAYS, 3, "Depth-occluded volumetric light shafts", 0xFF2B2210, 0xFFFFD88A),
            new FxEntry(HologramLayer.Kind.SONAR, 3, "3D depth-hugging radar pulse", 0xFF0E242E, 0xFF40F0FF),
            new FxEntry(HologramLayer.Kind.FLARE, 3, "Anamorphic cinema flare or starburst", 0xFF2A2212, 0xFFFFDFA0),
            new FxEntry(HologramLayer.Kind.BUBBLE, 3, "Iridescent soap bubble or aura dome", 0xFF162430, 0xFFA8F0FF),
            new FxEntry(HologramLayer.Kind.AETHER, 3, "Orbiting wisps or fairy fireflies", 0xFF0E2622, 0xFF78FFE0),
            new FxEntry(HologramLayer.Kind.ARC, 3, "Crackling Tesla lightning arcs", 0xFF102032, 0xFF70C8FF),
            new FxEntry(HologramLayer.Kind.ENCHANT, 3, "Spiralling mana or lotus bloom", 0xFF221232, 0xFFB870FF),
            new FxEntry(HologramLayer.Kind.ORRERY, 3, "3D tilted rotating arcane gyros", 0xFF282010, 0xFFF5C864),
            new FxEntry(HologramLayer.Kind.ORB, 3, "3D volumetric plasma or crystal orb", 0xFF102430, 0xFF50D8FF),
            new FxEntry(HologramLayer.Kind.HELIX, 3, "3D spiraling helix or mana tornado", 0xFF0E281E, 0xFF48FFAA),
            new FxEntry(HologramLayer.Kind.HYPERCUBE, 3, "3D/4D rotating tesseract or prism", 0xFF2A1228, 0xFFFF70E8),
            new FxEntry(HologramLayer.Kind.SLINGRING, 3, "Fiery Eldritch spark portal or shield", 0xFF2C1808, 0xFFFF9A2E),
            new FxEntry(HologramLayer.Kind.SPARKS, 3, "Flying ballistic sparks with gravity", 0xFF2E1E08, 0xFFFFB448) };
    private static final int SCREEN_CARD = 100;
    private static final int LIGHT_CARD = 99;
    /** The one tile on the start panel that opens the picker. */
    private static final int SCREEN_TILE_H = 26;

    /** "What do you want to make?": six big cards. From the start they replace the placeholder; from + Add they add. */
    private void startCards(GuiGraphics g, int mx, int my) {
        if (this.fxPickerOpen) {
            fxPicker(g, mx, my);
            return;
        }
        int w = Math.min(this.width - 24, 520);
        int cols = w >= 300 ? 3 : 2;
        int rows = (CARDS.length + cols - 1) / cols;
        int cardH = 36, gap = 6;
        int screenTop = 38 + rows * (cardH + gap) + 2;
        int baseH = screenTop + 14 + SCREEN_TILE_H + 6;
        // Blueprints (saved holograms) only on the very first screen of a new hologram, newest first.
        List<HologramEditorPrefs.Blueprint> bps = this.startOpen ? HologramEditorPrefs.blueprints() : List.of();
        int bpTileH = 17, bpRowsShown = 0, bpRowsTotal = 0;
        if (!bps.isEmpty()) {
            bpRowsTotal = (bps.size() + cols - 1) / cols;
            int spare = this.height - 36 - baseH - 14;
            bpRowsShown = Mth.clamp(spare / (bpTileH + 2), 1, Math.min(2, bpRowsTotal));
        }
        int h = baseH + (bpRowsShown > 0 ? 14 + bpRowsShown * (bpTileH + 2) + 2 : 0);
        int x = (this.width - w) / 2;
        int y = Math.max(28, (this.height - h) / 2);
        if (y + h > this.height - 2)
            y = Math.max(22, this.height - h - 2);
        panel(g, x, y, w, h);
        if (bpRowsShown > 0)
            blueprintRow(g, mx, my, bps, x + 10, y + baseH - 2, w - 20, cols, bpRowsShown, bpRowsTotal, bpTileH);
        g.drawString(this.font, this.startOpen ? "What do you want to make?" : "What do you want to add?", x + 10, y + 9, TEXT, false);
        g.drawString(this.font, "Pick one. You can change everything after.", x + 10, y + 22, MUTED, false);
        int cw = (w - 20 - gap * (cols - 1)) / cols;
        for (int i = 0; i < CARDS.length; i++) {
            Card c = CARDS[i];
            int cx = x + 10 + (i % cols) * (cw + gap);
            int cy = y + 38 + (i / cols) * (cardH + gap);
            boolean hover = mx >= cx && mx < cx + cw && my >= cy && my < cy + cardH;
            boolean full = this.addOpen && this.editor.creatorLayers().size() >= HologramLayer.MAX_LAYERS && i != CARD_GRAB;
            g.fill(cx, cy, cx + cw, cy + cardH, hover ? SURFACE_HOT : SURFACE);
            outline(g, cx, cy, cw, cardH, hover ? c.fg : hair(0x30));
            g.fill(cx + 5, cy + 5, cx + 31, cy + 31, c.bg);
            g.drawString(this.font, c.icon, cx + 18 - this.font.width(c.icon) / 2, cy + 14, c.fg, false);
            g.drawString(this.font, this.font.plainSubstrByWidth(c.title, cw - 40), cx + 37, cy + 8, full ? FAINT : TEXT, false);
            g.drawString(this.font, this.font.plainSubstrByWidth(c.sub, cw - 40), cx + 37, cy + 20, FAINT, false);
            Hit hit = hit(cx, cy, cw, cardH);
            hit.tooltip = "Start: " + c.title + " - " + c.sub;
            int idx = i;
            if (!full)
                hit.click = () -> pickCard(idx);
        }
        // Screen effects bend the picture instead of drawing something, so they get their own captioned row: one tile
        // that opens the grouped picker.
        int sy = y + screenTop;
        g.drawString(this.font, "SCREEN EFFECTS & LIGHT", x + 10, sy + 2, MUTED, false);
        String note = HologramScreenFx.disabledReason();
        int capW = this.font.width("SCREEN EFFECTS & LIGHT") + 10;
        if (note != null)
            g.drawString(this.font, this.font.plainSubstrByWidth(note, w - 20 - capW), x + 10 + capW, sy + 2, AMBER_C, false);
        {
            int lightW = 78;
            int tx = x + 10, tw = w - 20 - lightW - 4, ty = sy + 14;
            boolean hover = mx >= tx && mx < tx + tw && my >= ty && my < ty + SCREEN_TILE_H;
            boolean full = this.addOpen && this.editor.creatorLayers().size() >= HologramLayer.MAX_LAYERS;
            g.fill(tx, ty, tx + tw, ty + SCREEN_TILE_H, hover ? SURFACE_HOT : SURFACE);
            outline(g, tx, ty, tw, SCREEN_TILE_H, hover ? 0xFFFFA050 : hair(0x30));
            // a strip of the effects' own icons stands for the list behind the tile
            int strip = tw >= 260 ? 6 : 3;
            int ix = tx + 5;
            for (int i = 0; i < FX_ENTRIES.length && ix + 14 <= tx + 5 + 18 * strip; i += 3) {
                FxEntry e = FX_ENTRIES[i];
                g.fill(ix, ty + 5, ix + 16, ty + 21, e.bg);
                String gl = HologramLens.glyph(e.kind);
                g.drawString(this.font, gl, ix + 8 - this.font.width(gl) / 2, ty + 9, e.fg, false);
                ix += 18;
            }
            String title = "Screen effects ▸";
            String sub = FX_ENTRIES.length + " effects in " + FX_GROUPS.length + " groups";
            int textX = tx + 5 + 18 * strip + 6;
            String shown = this.font.plainSubstrByWidth(title, tw - (textX - tx) - 8);
            g.drawString(this.font, shown, textX, ty + 5, full ? FAINT : TEXT, false);
            noteFit("screen effect card", textX, textX + this.font.width(shown), tx, tx + tw);
            if (!shown.equals(title))
                noteFit("screen effect card title cut: " + title, 0, 1, 0, 0);
            g.drawString(this.font, this.font.plainSubstrByWidth(sub, tw - (textX - tx) - 8), textX, ty + 15, FAINT, false);
            Hit hit = hit(tx, ty, tw, SCREEN_TILE_H);
            hit.tooltip = "Screen effects: pick one of " + FX_ENTRIES.length + " effects that change the picture behind them"
                    + (note != null ? ". " + note : "");
            if (!full)
                hit.click = this::openFxPicker;
            // Light: the invisible light part (from main), next to the picker tile.
            int lx = tx + tw + 4;
            boolean lh = mx >= lx && mx < lx + lightW && my >= ty && my < ty + SCREEN_TILE_H;
            g.fill(lx, ty, lx + lightW, ty + SCREEN_TILE_H, lh ? SURFACE_HOT : SURFACE);
            outline(g, lx, ty, lightW, SCREEN_TILE_H, lh ? 0xFFFFE680 : hair(0x30));
            g.fill(lx + 5, ty + 5, lx + 21, ty + 21, 0xFF33301A);
            g.drawString(this.font, "☀", lx + 13 - this.font.width("☀") / 2, ty + 9, 0xFFFFE680, false);
            String lt = this.font.plainSubstrByWidth("Light", lightW - 32);
            g.drawString(this.font, lt, lx + 26, ty + 5, full ? FAINT : TEXT, false);
            noteFit("screen effect card", lx + 26, lx + 26 + this.font.width(lt), lx, lx + lightW);
            g.drawString(this.font, this.font.plainSubstrByWidth("Fake or real", lightW - 32), lx + 26, ty + 15, FAINT, false);
            Hit lhit = hit(lx, ty, lightW, SCREEN_TILE_H);
            lhit.tooltip = "Add: Light - Invisible. Lights its surroundings: Fake is a glow on screens (mobs still spawn), Normal is real light (stops mobs spawning)";
            if (!full)
                lhit.click = () -> pickCard(LIGHT_CARD);
        }
    }

    private EditBox fxSearch;
    private boolean fxSearchShown;
    private boolean fxPickerOpen;
    private int fxScroll;
    /** Active group tab in the screen-effect picker (-1 = All, 0..3 = group index). */
    private int fxGroupFilter = -1;
    /** Currently live-previewed screen effect while hovering in the picker (null = real hologram). */
    @Nullable
    private HologramLayer.Kind fxHoverKind;
    private int fxHoverStyleIdx;
    /** Dev checks: the kinds the picker drew last frame, in order. */
    private final List<HologramLayer.Kind> drawnFx = new ArrayList<>();
    /** Dev checks: the picker's content height and viewport height from the last frame. */
    private int fxContentH, fxViewH;

    private void openFxPicker() {
        this.fxPickerOpen = true;
        this.fxScroll = 0;
        this.fxGroupFilter = -1;
        this.fxHoverKind = null;
        this.fxHoverStyleIdx = 0;
        this.fxSearch.setValue("");
        setFocused(this.fxSearch);
        this.fxSearch.setFocused(true);
    }

    private void closeFxPicker() {
        this.fxPickerOpen = false;
        updateFxHoverPreview(null, 0);
        this.fxSearch.setFocused(false);
        if (getFocused() == this.fxSearch)
            setFocused(null);
    }

    /** Dev checks: force a live hover preview in the picker (null clears). */
    @Nullable
    private HologramLayer.Kind devForcedFxHover;
    private int devForcedFxStyle;

    public void devFxHover(@Nullable HologramLayer.Kind kind, int styleIdx) {
        this.devForcedFxHover = kind;
        this.devForcedFxStyle = styleIdx;
        updateFxHoverPreview(kind, styleIdx);
    }

    /** Temporarily previews a hovered screen effect in the live 3D world without mutating the editor or undo stack. */
    private void updateFxHoverPreview(@Nullable HologramLayer.Kind kind, int styleIdx) {
        if (kind == this.fxHoverKind && styleIdx == this.fxHoverStyleIdx)
            return;
        this.fxHoverKind = kind;
        this.fxHoverStyleIdx = styleIdx;
        HologramSpec base = this.editor.current();
        if (kind == null) {
            HologramClient.setPreview(base);
            return;
        }
        List<String> styles = HologramLens.styles(kind);
        String style = styles.get(Math.floorMod(styleIdx, styles.size()));
        HologramLayer previewLayer = HologramLayer.screenFx(kind, style, Map.of(), 0.5F);
        List<HologramLayer> layers = new ArrayList<>();
        if (this.addOpen)
            layers.addAll(base.layers());
        layers.add(previewLayer);
        HologramClient.setPreview(base.withLayers(layers));
    }

    /** The entries that match the search text and active group tab, group by group. */
    private List<FxEntry> fxMatches() {
        String q = this.fxSearch == null ? "" : this.fxSearch.getValue().trim().toLowerCase(Locale.ROOT);
        List<FxEntry> out = new ArrayList<>();
        for (FxEntry e : FX_ENTRIES) {
            if (this.fxGroupFilter >= 0 && q.isEmpty() && e.group() != this.fxGroupFilter)
                continue;
            if (q.isEmpty() || (e.title() + " " + e.blurb() + " " + FX_GROUPS[e.group()] + " " + String.join(" ",
                    HologramLens.styles(e.kind()))).toLowerCase(Locale.ROOT).contains(q))
                out.add(e);
        }
        return out;
    }

    private static final String[] FX_GROUP_SHORT = { "Lens", "Colour", "Glitch", "Energy" };

    /**
     * The grouped screen-effect picker: docked to the left so the hologram stays visible in the 3D world, with
     * search, group filter tabs, and live in-world preview on hover (right-click cycles styles).
     */
    private void fxPicker(GuiGraphics g, int mx, int my) {
        int w = this.width >= 440 ? Math.min(Math.max(210, this.width / 2 - 18), 420) : Math.min(this.width - 16, 420);
        int cols = w >= 350 ? 2 : 1;
        int rowH = 24, gap = 3, headH = 14;
        List<FxEntry> match = fxMatches();
        int content = 0;
        for (int gi = 0; gi < FX_GROUPS.length; gi++) {
            int n = 0;
            for (FxEntry e : match)
                n += e.group() == gi ? 1 : 0;
            if (n > 0)
                content += headH + ((n + cols - 1) / cols) * (rowH + gap) + 2;
        }
        if (match.isEmpty())
            content = 20;
        int top = 72; // title, hint, search box, group filter tabs
        int foot = 18; // live preview footer
        int h = Math.min(top + content + foot + 6, Math.max(140, this.height - 36));
        int x = this.width >= 440 ? 10 : (this.width - w) / 2;
        int y = Math.max(26, (this.height - h) / 2);
        if (y + h > this.height - 2)
            y = Math.max(22, this.height - h - 2);
        panel(g, x, y, w, h);
        g.drawString(this.font, "Screen effects", x + 10, y + 9, TEXT, false);
        String note = HologramScreenFx.disabledReason();
        String hint = note != null ? note : "Hover to preview live in the world · Click to add";
        g.drawString(this.font, this.font.plainSubstrByWidth(hint, w - 20), x + 10, y + 22, note != null ? AMBER_C : MUTED, false);
        int sx = x + 10, sw = w - 20, sy = y + 34;
        g.fill(sx, sy, sx + sw, sy + 15, WELL);
        outline(g, sx, sy, sw, 15, this.fxSearch.isFocused() ? ACCENT : hair(0x50));
        this.fxSearch.setX(sx + 4);
        this.fxSearch.setY(sy + 4);
        this.fxSearch.setWidth(sw - 8);
        this.fxSearchShown = true;
        hit(sx, sy, sw, 15).tooltip = "Search screen effects: part of a name, group or style";
        // Group filter tabs: All + 4 groups.
        int ty = y + 53;
        int tabCount = FX_GROUP_SHORT.length + 1;
        for (int ti = 0; ti < tabCount; ti++) {
            int tx0 = sx + ti * sw / tabCount;
            int tx1 = sx + (ti + 1) * sw / tabCount - (ti == tabCount - 1 ? 0 : 2);
            int gIdx = ti - 1;
            String label = ti == 0 ? "All" : FX_GROUP_SHORT[gIdx];
            boolean on = this.fxGroupFilter == gIdx && this.fxSearch.getValue().isBlank();
            Hit th = chip(g, mx, my, tx0, ty, tx1 - tx0, label, on, () -> {
                this.fxGroupFilter = gIdx;
                this.fxScroll = 0;
                if (!this.fxSearch.getValue().isEmpty())
                    this.fxSearch.setValue("");
            });
            th.noUndo = true;
            th.tooltip = ti == 0 ? "Show all " + FX_ENTRIES.length + " screen effects" : "Filter: " + FX_GROUPS[gIdx];
        }
        int vt = y + top, vb = y + h - foot - 4, vh = Math.max(20, vb - vt);
        this.fxContentH = content;
        this.fxViewH = vh;
        int maxScroll = Math.max(0, content - vh);
        this.fxScroll = Mth.clamp(this.fxScroll, 0, maxScroll);
        Hit area = hit(x + 4, vt, w - 8, vh);
        area.noUndo = true;
        area.wheel = d -> this.fxScroll = Mth.clamp(this.fxScroll - (int) Math.signum(d) * 24, 0, maxScroll);
        this.drawnFx.clear();
        boolean full = this.addOpen && this.editor.creatorLayers().size() >= HologramLayer.MAX_LAYERS;
        FxEntry hoveredEntry = null;
        g.enableScissor(x + 4, vt, x + w - 4, vb);
        this.hitClipTop = vt;
        this.hitClipBottom = vb;
        int cy = vt - this.fxScroll;
        int tw = (w - 20 - gap * (cols - 1)) / cols;
        for (int gi = 0; gi < FX_GROUPS.length; gi++) {
            List<FxEntry> in = new ArrayList<>();
            for (FxEntry e : match)
                if (e.group() == gi)
                    in.add(e);
            if (in.isEmpty())
                continue;
            g.drawString(this.font, FX_GROUPS[gi].toUpperCase(Locale.ROOT) + "  " + in.size(), x + 10, cy + 3, MUTED, false);
            cy += headH;
            for (int i = 0; i < in.size(); i++) {
                FxEntry e = in.get(i);
                int ex = x + 10 + (i % cols) * (tw + gap);
                int ey = cy + (i / cols) * (rowH + gap);
                this.drawnFx.add(e.kind());
                boolean hover = mx >= ex && mx < ex + tw && my >= ey && my < ey + rowH && my >= vt && my < vb;
                if (hover)
                    hoveredEntry = e;
                g.fill(ex, ey, ex + tw, ey + rowH, hover ? SURFACE_HOT : SURFACE);
                outline(g, ex, ey, tw, rowH, hover ? e.fg : hair(0x30));
                g.fill(ex + 3, ey + 3, ex + 21, ey + rowH - 3, e.bg);
                String gl = HologramLens.glyph(e.kind());
                g.drawString(this.font, gl, ex + 12 - this.font.width(gl) / 2, ey + (rowH - 8) / 2, e.fg, false);
                String name = this.font.plainSubstrByWidth(e.title(), tw - 30);
                g.drawString(this.font, name, ex + 26, ey + 4, full ? FAINT : TEXT, false);
                if (ey >= vt - rowH && ey < vb) {
                    noteFit("screen effect card", ex + 26, ex + 26 + this.font.width(name), ex, ex + tw);
                    if (!name.equals(e.title()))
                        noteFit("screen effect card title cut: " + e.title(), 0, 1, 0, 0);
                }
                String blurb = e.blurb();
                if (this.font.width(blurb) > tw - 30)
                    blurb = this.font.plainSubstrByWidth(blurb, tw - 30 - this.font.width("…")) + "…";
                g.drawString(this.font, blurb, ex + 26, ey + 14, FAINT, false);
                Hit hit = hit(ex, ey, tw, rowH);
                hit.tooltip = "Add: " + e.title() + " - " + e.blurb() + ". Styles: " + String.join(", ", HologramLens.styles(e.kind()))
                        + " (right-click to preview next style)" + (note != null ? ". " + note : "");
                int idx = SCREEN_CARD + java.util.Arrays.asList(FX_ENTRIES).indexOf(e);
                if (!full) {
                    hit.click = () -> {
                        if (this.backward) {
                            int nextSt = this.fxHoverKind == e.kind() ? this.fxHoverStyleIdx + 1 : 1;
                            updateFxHoverPreview(e.kind(), nextSt);
                            return;
                        }
                        pickCard(idx);
                    };
                    hit.cyc();
                }
            }
            cy += ((in.size() + cols - 1) / cols) * (rowH + gap) + 2;
        }
        if (match.isEmpty())
            g.drawString(this.font, "No screen effect matches \"" + this.fxSearch.getValue().trim() + "\"", x + 10, vt + 4, FAINT, false);
        g.flush();
        g.disableScissor();
        this.hitClipTop = Integer.MIN_VALUE;
        this.hitClipBottom = Integer.MAX_VALUE;
        if (maxScroll > 0) {
            // scroll bar
            int barH = Math.max(12, vh * vh / Math.max(1, content));
            int barY = vt + (vh - barH) * this.fxScroll / maxScroll;
            g.fill(x + w - 7, vt, x + w - 5, vb, hair(0x30));
            g.fill(x + w - 7, barY, x + w - 5, barY + barH, hair(0xA0));
        }
        // Live preview sync + footer bar.
        if (hoveredEntry == null && this.devForcedFxHover != null) {
            for (FxEntry e : FX_ENTRIES)
                if (e.kind() == this.devForcedFxHover) {
                    hoveredEntry = e;
                    break;
                }
        }
        if (hoveredEntry != null) {
            int stIdx = this.devForcedFxHover == hoveredEntry.kind() ? this.devForcedFxStyle
                    : (hoveredEntry.kind() == this.fxHoverKind ? this.fxHoverStyleIdx : 0);
            updateFxHoverPreview(hoveredEntry.kind(), stIdx);
            List<String> styles = HologramLens.styles(hoveredEntry.kind());
            String stName = styles.get(Math.floorMod(stIdx, styles.size()));
            String footText = "Preview: " + hoveredEntry.title() + " (" + stName + ") · Right-click for styles";
            g.fill(x + 6, vb + 2, x + w - 6, y + h - 4, WELL);
            g.drawString(this.font, this.font.plainSubstrByWidth(footText, w - 20), x + 10, vb + 6, hoveredEntry.fg, false);
        } else {
            updateFxHoverPreview(null, 0);
            g.drawString(this.font, this.font.plainSubstrByWidth("Hover an effect to preview it live in the world", w - 20),
                    x + 10, vb + 6, FAINT, false);
        }
    }


    /** Row of the blueprint being asked "really delete?" (right-click twice), or -1; the ask times out. */
    private int bpArmed = -1;
    private long bpArmedUntil;
    private int bpScroll;
    /** Dev checks: what the last frame drew as blueprint tiles (storage index -> label). */
    private final Map<Integer, String> drawnBlueprints = new java.util.TreeMap<>();

    public Map<Integer, String> devBlueprints() {
        return this.drawnBlueprints;
    }

    /** Newest first; a tile is the blueprint's name. Click applies it, right-click twice deletes it. */
    private void blueprintRow(GuiGraphics g, int mx, int my, List<HologramEditorPrefs.Blueprint> bps, int x, int y, int w,
            int cols, int rowsShown, int rowsTotal, int tileH) {
        this.drawnBlueprints.clear();
        g.drawString(this.font, "BLUEPRINTS", x, y + 2, MUTED, false);
        String hint = rowsTotal > rowsShown ? "scroll for more · right-click twice deletes" : "right-click twice deletes";
        if (this.font.width("BLUEPRINTS") + this.font.width(hint) + 20 < w)
            g.drawString(this.font, hint, x + w - this.font.width(hint), y + 2, FAINT, false);
        int maxScroll = Math.max(0, rowsTotal - rowsShown);
        this.bpScroll = Mth.clamp(this.bpScroll, 0, maxScroll);
        int gap = 6;
        int tw = (w - gap * (cols - 1)) / cols;
        int top = y + 14;
        if (maxScroll > 0) {
            Hit scroller = hit(x, top, w, rowsShown * (tileH + 2));
            scroller.noUndo = true;
            scroller.wheel = d -> this.bpScroll = Mth.clamp(this.bpScroll - (int) Math.signum(d), 0, maxScroll);
        }
        if (this.bpArmed >= 0 && System.currentTimeMillis() > this.bpArmedUntil)
            this.bpArmed = -1;
        int count = bps.size();
        for (int r = 0; r < rowsShown; r++) {
            for (int c = 0; c < cols; c++) {
                int k = (r + this.bpScroll) * cols + c; // position in the newest-first order
                if (k >= count)
                    break;
                int store = count - 1 - k; // index in HologramEditorPrefs
                HologramEditorPrefs.Blueprint bp = bps.get(store);
                int tx = x + c * (tw + gap), ty = top + r * (tileH + 2);
                boolean hover = mx >= tx && mx < tx + tw && my >= ty && my < ty + tileH;
                boolean armed = this.bpArmed == store;
                g.fill(tx, ty, tx + tw, ty + tileH, armed ? 0xFF4A1A1A : hover ? SURFACE_HOT : SURFACE);
                outline(g, tx, ty, tw, tileH, armed ? DANGER : hover ? 0xFF7CFFB0 : hair(0x30));
                String label = armed ? "Delete? right-click again" : bp.name();
                String shown = this.font.plainSubstrByWidth(label, tw - 10);
                g.drawString(this.font, shown, tx + (tw - this.font.width(shown)) / 2, ty + (tileH - 8) / 2 + 1,
                        armed ? DANGER_SOFT : TEXT, false);
                noteFit("blueprint tile", tx + (tw - this.font.width(shown)) / 2,
                        tx + (tw + this.font.width(shown)) / 2, tx, tx + tw);
                this.drawnBlueprints.put(store, shown);
                Hit h = hit(tx, ty, tw, tileH);
                h.tooltip = "Blueprint: " + bp.name() + ". Click to start from it; right-click twice to delete it";
                h.click = () -> applyBlueprint(store);
                h.rightClick = () -> {
                    if (this.bpArmed == store && System.currentTimeMillis() <= this.bpArmedUntil) {
                        HologramEditorPrefs.removeBlueprint(store);
                        this.bpArmed = -1;
                        toast("Deleted blueprint: " + bp.name());
                    } else {
                        this.bpArmed = store;
                        this.bpArmedUntil = System.currentTimeMillis() + DELETE_ARM_MS;
                    }
                };
            }
        }
    }

    /** Replaces the new hologram's content with a saved blueprint (one undo step); never throws on a bad one. */
    private void applyBlueprint(int store) {
        List<HologramEditorPrefs.Blueprint> bps = HologramEditorPrefs.blueprints();
        if (store < 0 || store >= bps.size())
            return;
        int unknown;
        try {
            unknown = this.editor.creatorApplyBlueprint(bps.get(store).tag());
        } catch (RuntimeException e) {
            toast("Could not open that blueprint");
            return;
        }
        if (unknown < 0) {
            toast("Could not open that blueprint");
            return;
        }
        this.startOpen = false;
        this.addOpen = false;
        this.editor.creatorStartSeen = true;
        this.bpArmed = -1;
        toast(unknown > 0
                ? "Blueprint loaded; " + unknown + " picture or model may be missing here and block saving"
                : "Blueprint loaded: " + bps.get(store).name());
    }

    private void pickCard(int card) {
        boolean replace = this.startOpen;
        this.startOpen = false;
        this.addOpen = false;
        this.editor.creatorStartSeen = true;
        switch (card) {
            case 0 -> {
                Map<String, String> m = new LinkedHashMap<>(HologramText.preset("sign"));
                m.put("pre", "sign");
                putPart(HologramLayer.text(HologramText.sampleFor("sign"), m, 0.0F), replace);
                this.editor.creatorSetGizmoMode(HologramGizmo.Mode.OFF);
            }
            case 1 -> {
                if (!replace)
                    putPart(HologramLayer.block("minecraft:amethyst_block", Map.of(), 0.0F), false);
                this.editor.creatorOpenPicker(this, HologramScreen.PICK_BLOCKS);
            }
            case 2 -> {
                putPart(HologramLayer.entity("minecraft:pig", 0.0F), replace);
                this.editor.creatorOpenPicker(this, HologramScreen.PICK_ENTITIES);
            }
            case 3 -> {
                this.replaceFirstOnAdd = replace;
                openPictures();
            }
            case 4 -> putPart(HologramLayer.circle("arcane", Map.of(), 0.0F), replace);
            case 5 -> putPart(HologramLayer.fx("vortex", Map.of(), 0.0F), replace);
            case 6 -> putPart(HologramLayer.pixel("campfire", Map.of(), 0.0F), replace);
            case 7 -> {
                putPart(HologramLayer.particle("minecraft:campfire_cosy_smoke", 0.0F), replace);
                this.editor.creatorOpenPicker(this, HologramScreen.PICK_PARTICLES);
            }
            default -> {
                if (card == LIGHT_CARD) {
                    putPart(HologramLayer.light(Map.of(), 0.5F), replace);
                } else if (card >= SCREEN_CARD && card < SCREEN_CARD + FX_ENTRIES.length) {
                    HologramLayer.Kind k = FX_ENTRIES[card - SCREEN_CARD].kind();
                    closeFxPicker();
                    putPart(HologramLayer.screenFx(k, HologramLens.styles(k).getFirst(), Map.of(), 0.5F), replace);
                } else {
                    this.replaceFirstOnAdd = replace;
                    this.editor.creatorGrab(this);
                }
            }
        }
    }

    /** Swaps the placeholder for {@code layer} (keeping where it sits), or adds it on top. */
    private void putPart(HologramLayer layer, boolean replace) {
        if (!replace) {
            this.editor.creatorAddLayer(layer);
            return;
        }
        this.editor.creatorPushUndo();
        this.editor.creatorUpdateLayerOnly(0, l -> layer.withOffset(l.offsetX(), l.offsetY(), l.offsetZ()));
        this.editor.creatorSelectLayer(0);
    }

    // ---- parts list with groups ----
    //
    // Groups show as collapsible headers with their parts indented under them; ungrouped parts follow. A part joins a
    // group from its tools (+ Group, Into ▸) or by dragging it onto the group's header; dragging it onto a part of its
    // own group reorders. Every change goes through HologramScreen's creator* group bridge, so undo covers it.

    /** One row of the parts list: a group header ({@code layer} -1) or a part, with the group it sits in ("" = none). */
    private record PartRow(String group, int layer) {
    }

    /** Where a dragged part can land, recorded per frame. */
    private record DropRow(int x, int y, int w, int h, String group, int layer) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    /** Collapsed group ids; static like the drawer, so a long list stays folded across editor sessions. */
    private static final Set<String> groupsCollapsed = new HashSet<>();
    private final List<DropRow> dropRows = new ArrayList<>();
    private EditBox groupBox;
    @Nullable
    private String renamingGroup;
    /** The part whose name the shared {@link #groupBox} is editing, or -1. */
    private int renamingLayer = -1;
    private boolean groupBoxShown;
    /** The part being dragged in the list, or -1; it only becomes a move once the mouse travelled a few pixels. */
    private int partDragFrom = -1;
    private double partDragY0;
    private boolean partDragMoved;
    /** The press that started {@link #partDragFrom} toggled the part in the multi-selection: no move on release. */
    private boolean partDragMulti;
    /** The press was on a row of a several-item selection and left it as it was (see the row's drag). */
    private boolean partDragKeep;
    /** Dev checks: treat every part-row press as Shift/Ctrl held (a real key cannot be held on an unfocused window). */
    private static boolean devMultiKey;
    /** The group header being dragged in the list, or null; like a part drag it needs a few pixels of travel first. */
    @Nullable
    private String groupDragFrom;
    private boolean groupDragMoved;
    /** The header press was a Shift/Ctrl pick: it toggles the group in the selection and never starts a reorder. */
    private boolean groupDragMulti;
    /** What the last frame drew as the "Editing N parts" banner ("dock banner" / "drawer banner" -> text). Dev checks read it. */
    private final java.util.Map<String, String> drawnBanners = new java.util.HashMap<>();
    @Nullable
    private String drawnApplies;
    private String lastHeaderClick = "";
    private long lastHeaderClickMs;

    /** The layer's group if that group exists, else "" (a stale id draws as ungrouped, as the renderer treats it). */
    private static String groupOf(HologramLayer layer, List<HologramGroup> groups) {
        String gid = layer.groupId();
        if (gid.isEmpty())
            return "";
        for (HologramGroup g : groups)
            if (g.id().equals(gid))
                return gid;
        return "";
    }

    @Nullable
    private static HologramGroup groupById(List<HologramGroup> groups, @Nullable String id) {
        if (id == null)
            return null;
        for (HologramGroup g : groups)
            if (g.id().equals(id))
                return g;
        return null;
    }

    @Nullable
    private HologramGroup selectedGroup() {
        return groupById(this.editor.creatorGroups(), this.editor.creatorSelectedGroup());
    }

    private List<PartRow> partRows(List<HologramLayer> layers, List<HologramGroup> groups) {
        List<PartRow> rows = new ArrayList<>();
        for (HologramGroup g : groups) {
            rows.add(new PartRow(g.id(), -1));
            if (groupsCollapsed.contains(g.id()))
                continue;
            for (int i = 0; i < layers.size(); i++)
                if (groupOf(layers.get(i), groups).equals(g.id()))
                    rows.add(new PartRow(g.id(), i));
        }
        for (int i = 0; i < layers.size(); i++)
            if (groupOf(layers.get(i), groups).isEmpty())
                rows.add(new PartRow("", i));
        return rows;
    }

    /** The parts list: groups with their parts, ungrouped parts, "Whole hologram" to move all at once, "+ Add" for the cards. */
    private void simpleParts(GuiGraphics g, int mx, int my) {
        List<HologramLayer> layers = this.editor.creatorLayers();
        List<HologramGroup> groups = this.editor.creatorGroups();
        int sel = this.editor.creatorSelectedLayer();
        String gsel = this.editor.creatorSelectedGroup();
        boolean root = this.editor.creatorRootSelected();
        this.groupBoxShown = false;
        this.dropRows.clear();
        int x = this.leftX, w = this.leftW, top = this.panelTop;
        boolean layerTools = !root && gsel == null && sel >= 0 && sel < layers.size();
        int toolRows = gsel != null ? 1 : layerTools ? 2 : 0;
        List<PartRow> rows = partRows(layers, groups);
        boolean everything = layers.size() > 1 || !groups.isEmpty();
        int fit = Math.max(1, (this.dockY - top - 78 - toolRows * 18) / 16);
        int shown = Math.min(rows.size(), fit);
        int maxScroll = Math.max(0, rows.size() - shown);
        this.partsScroll = Mth.clamp(this.partsScroll, 0, maxScroll);
        this.partsH = 18 + 6 + 16 * (everything ? 1 : 0) + shown * 16 + 20 + 18 + toolRows * 18;
        panel(g, x, top, w, this.partsH);
        int y = top + 5;
        g.drawString(this.font, "PARTS", x + 7, y, MUTED, false);
        int picked = this.editor.creatorSelectionCount();
        if (picked > 1) {
            int from = x + 7 + this.font.width("PARTS") + 5;
            int limit = maxScroll > 0
                    ? x + w - 7 - this.font.width((this.partsScroll + 1) + "-" + (this.partsScroll + shown) + "/" + rows.size()) - 6
                    : x + w - 7;
            int sp = this.editor.creatorSelectedParts(), sg = this.editor.creatorSelectedGroups();
            String full = sg == 0 ? "· " + picked + " selected"
                    : "· " + sp + (sp == 1 ? " part, " : " parts, ") + sg + (sg == 1 ? " group" : " groups");
            String mid = sg == 0 ? "· " + picked : "· " + sp + "p " + sg + "g";
            String sc = from + this.font.width(full) <= limit ? full
                    : from + this.font.width(mid) <= limit ? mid
                    : from + this.font.width("· " + picked) <= limit ? "· " + picked : String.valueOf(picked);
            g.drawString(this.font, sc, from, y, GOLD, false);
            noteFit("selection count", from, from + this.font.width(sc), x, limit);
        }
        if (maxScroll > 0) {
            String more = (this.partsScroll + 1) + "-" + (this.partsScroll + shown) + "/" + rows.size();
            g.drawString(this.font, more, x + w - 7 - this.font.width(more), y, FAINT, false);
            noteFit("parts counter", x + w - 7 - this.font.width(more), x + w - 7, x + 40, x + w);
        }
        y += 13;
        if (everything) {
            partRow(g, mx, my, x, y, w, 0, root, "◈", "Whole hologram", () -> this.editor.creatorSelectRoot())
                    .tooltip = "Part: Whole hologram. Move, turn and resize all parts together";
            y += 16;
        }
        int listTop = y;
        for (int r = 0; r < shown; r++) {
            PartRow row = rows.get(r + this.partsScroll);
            if (row.layer < 0)
                groupHeader(g, mx, my, x, y, w, groupById(groups, row.group), layers, groups, this.editor.creatorGroupSelected(row.group));
            else
                layerRow(g, mx, my, x, y, w, layers, groups, row,
                        !root && ((gsel == null && row.layer == sel) || this.editor.creatorSelectionHas(row.layer)));
            y += 16;
        }
        if (maxScroll > 0) {
            Hit scroller = hit(x, listTop, w, shown * 16);
            scroller.wheel = d -> this.partsScroll = Mth.clamp(this.partsScroll - (int) Math.signum(d), 0, maxScroll);
            scroller.noUndo = true;
            scrollbar(g, x + w - 4, listTop, shown * 16, this.partsScroll * 16, maxScroll * 16);
        }
        // Where a dragged part would land.
        if (this.partDragFrom >= 0 && this.partDragMoved) {
            for (DropRow d : this.dropRows)
                if (d.contains(mx, my))
                    outline(g, d.x, d.y, d.w, d.h, d.layer < 0 ? GOLD : ACCENT);
            if (this.partDragFrom < layers.size()) {
                String name = layers.get(this.partDragFrom).shortName();
                g.fill(mx + 6, my - 4, mx + 10 + this.font.width(name), my + 8, panelA(0xE0));
                g.drawString(this.font, name, mx + 8, my - 2, TEXT, false);
            }
        }
        if (this.groupDragFrom != null && this.groupDragMoved) {
            GroupDrop drop = groupDropAt(mx, my, groups);
            if (drop != null) {
                DropRow d = drop.row;
                if (d.layer < 0)
                    g.fill(d.x, drop.before ? d.y - 1 : d.y + d.h - 1, d.x + d.w, drop.before ? d.y + 1 : d.y + d.h + 1, GOLD);
                else
                    outline(g, d.x, d.y, d.w, d.h, GOLD);
            }
            HologramGroup moving = groupById(groups, this.groupDragFrom);
            if (moving != null) {
                g.fill(mx + 6, my - 4, mx + 10 + this.font.width(moving.name()), my + 8, panelA(0xE0));
                g.drawString(this.font, moving.name(), mx + 8, my - 2, AMBER_A, false);
            }
        }
        if (gsel != null && groupById(groups, gsel) != null)
            y = groupTools(g, mx, my, x, y + 2, w, groupById(groups, gsel), layers);
        else if (layerTools)
            y = partTools(g, mx, my, x, y + 2, w, layers, groups, sel);
        y += 3;
        boolean can = layers.size() < HologramLayer.MAX_LAYERS;
        boolean hover = can && mx >= x + 5 && mx < x + w - 5 && my >= y && my < y + 15;
        g.fill(x + 5, y, x + w - 5, y + 15, hover ? SURFACE_HOT : 0);
        outline(g, x + 5, y, w - 10, 15, hover ? ACCENT : hair(0x50));
        String add = "+ Add";
        g.drawString(this.font, add, x + (w - this.font.width(add)) / 2, y + 4, can ? TEXT : FAINT, false);
        Hit h = hit(x + 5, y, w - 10, 15);
        h.tooltip = can ? "Add a part: text, block, mob, picture, effect" : "This hologram is full";
        if (can)
            h.click = () -> this.addOpen = true;
        y += 18;
        String tlLabel = this.tlOpen ? "◆ Timeline ▾" : "◆ Timeline";
        button(g, mx, my, x + 5, y, w - 10, 15, ellipsize(tlLabel, w - 14), this.tlOpen, true, () -> tlSetOpen(!this.tlOpen))
                .tooltip = "Timeline (" + (this.tlOpen ? "on" : "off") + "): keyframes. Pose a part, press Key, move the playhead, pose again";
    }

    /** A group's header: fold arrow, name (or the rename box), part count, hide and solo. */
    private void groupHeader(GuiGraphics g, int mx, int my, int x, int y, int w, @Nullable HologramGroup group,
                             List<HologramLayer> layers, List<HologramGroup> groups, boolean on) {
        if (group == null)
            return;
        String gid = group.id();
        int count = 0;
        for (HologramLayer l : layers)
            if (groupOf(l, groups).equals(gid))
                count++;
        boolean folded = groupsCollapsed.contains(gid);
        boolean hover = mx >= x + 2 && mx < x + w - 2 && my >= y && my < y + 15;
        g.fill(x + 2, y, x + w - 2, y + 15, on ? ACCENT_BG : hover ? hair(0x22) : hair(0x12));
        if (on)
            g.fill(x + 2, y, x + 4, y + 15, GOLD);
        // The row itself selects (double-click renames); the small controls on it are drawn after so they win the click.
        Hit row = hit(x + 2, y, w - 4, 15);
        row.tooltip = "Group: " + group.name() + " (" + count + (count == 1 ? " part" : " parts") + "). Double-click renames · drag onto another group to reorder · Shift-click picks several";
        // Press selects (and a second press renames); moving the mouse turns it into a drag that reorders the groups.
        Runnable select = () -> {
            // Shift or Ctrl adds the group to the selection (or takes it out); the handles and edits then reach all of it.
            if (this.groupDragMulti) {
                this.editor.creatorToggleGroupSelection(gid);
                this.hsvSource = -1;
                return;
            }
            long now = System.currentTimeMillis();
            if (gid.equals(this.lastHeaderClick) && now - this.lastHeaderClickMs < 350L)
                startRename(gid, group.name());
            this.lastHeaderClick = gid;
            this.lastHeaderClickMs = now;
            // Selecting a group opens the drawer on it: a group's settings (place, effects) all live there.
            if (!gid.equals(this.editor.creatorSelectedGroup()))
                simpleDrawer = true;
            this.editor.creatorSelectGroup(gid);
            this.hsvSource = -1;
        };
        row.noUndo = true;
        row.drag = (ax, ay) -> {
            if (this.groupDragFrom == null) {
                this.groupDragFrom = gid;
                this.partDragY0 = ay;
                this.groupDragMoved = false;
                this.groupDragMulti = devMultiKey || hasShiftDown() || hasControlDown();
                select.run();
                return;
            }
            if (!this.groupDragMulti && Math.abs(ay - this.partDragY0) > 3.0)
                this.groupDragMoved = true;
        };
        this.dropRows.add(new DropRow(x + 2, y, w - 4, 15, gid, -1));
        if (mx >= x + 2 && mx < x + w - 2 && my >= y && my < y + 15) {
            HologramRenderer.hoverGroup = gid;
            g.fill(x + 2, y, x + 3, y + 15, GOLD);
        }
        String arrow = folded ? "▸" : "▾";
        g.drawString(this.font, arrow, x + 6, y + 4, GOLD, false);
        Hit fold = hit(x + 3, y, 12, 15);
        fold.tooltip = (folded ? "Expand group: " : "Collapse group: ") + group.name();
        fold.noUndo = true;
        fold.click = () -> {
            if (!groupsCollapsed.remove(gid))
                groupsCollapsed.add(gid);
        };
        int iconsW = 22;
        int nameX = x + 16, nameR = x + w - 4 - iconsW;
        if (gid.equals(this.renamingGroup)) {
            this.groupBoxShown = true;
            this.groupBox.setX(nameX);
            this.groupBox.setY(y + 4);
            this.groupBox.setWidth(Math.max(20, nameR - nameX));
            g.fill(nameX - 2, y + 2, nameR, y + 13, WELL);
            outline(g, nameX - 2, y + 2, nameR - nameX + 2, 11, ACCENT);
        } else {
            String label = group.name() + " (" + count + ")";
            String shownLabel = ellipsize(label, nameR - nameX);
            int col = !group.visible() ? FAINT : on ? TEXT : AMBER_A;
            g.drawString(this.font, shownLabel, nameX, y + 4, col, false);
            noteFit("group " + group.name(), nameX, nameX + this.font.width(shownLabel), x, nameR);
            if (!group.visible())
                g.fill(nameX, y + 7, nameX + Math.min(this.font.width(shownLabel), nameR - nameX), y + 8, FAINT);
        }
        boolean keyedHidden = this.tlOpen && group.visible()
                && !tlVisibleAt(tlBase(), HologramTimeline.TargetKind.GROUP, gid, tlNow());
        if (keyedHidden)
            g.fill(x + 3, y, x + w - 3, y + 15, wellA(0x80));
        int ex = x + w - 4 - iconsW;
        boolean vis = group.visible();
        String eyeTip = this.tlOpen ? "Hide/show group from the playhead on (keys visibility): " + group.name()
                : (vis ? "Hide group: " : "Show group: ") + group.name();
        miniIcon(g, mx, my, ex, y, vis ? "●" : "○", vis ? MUTED : FAINT, eyeTip, () -> {
            if (this.tlOpen) {
                tlKeyVisibleGroup(gid);
                return;
            }
            this.editor.creatorToggleGroupEye(gid);
            toast((vis ? "Hidden " : "Visible ") + group.name());
        });
        boolean solo = this.editor.creatorGroupSoloed(gid);
        miniIcon(g, mx, my, ex + 11, y, "◎", solo ? ACCENT : MUTED,
                (solo ? "Solo group off: " : "Solo group: ") + group.name(), () -> this.editor.creatorToggleSoloGroup(gid));
    }

    /**
     * The lock on a part row: gold and closed while locked, a faint open one otherwise (so it is always there to click).
     * Drawn from rectangles: the game font has no padlock. A locked part cannot be picked in the world or dragged by the
     * handles; the toggle is one undo step (and acts on the whole selection when this row is one of several).
     */
    private void lockIcon(GuiGraphics g, int mx, int my, int x, int y, HologramLayer layer, int li) {
        boolean locked = layer.locked();
        boolean hover = mx >= x && mx < x + 11 && my >= y && my < y + 15;
        if (hover)
            g.fill(x, y + 1, x + 11, y + 14, hair(0x30));
        int c = locked ? GOLD : hover ? ACCENT : FAINT;
        int ix = x + 2;
        g.fill(ix + 1, y + 3, ix + 5, y + 4, c); // shackle top
        g.fill(ix + 1, y + 4, ix + 2, y + (locked ? 7 : 6), c); // shackle left
        if (locked)
            g.fill(ix + 4, y + 4, ix + 5, y + 7, c); // shackle right: closed
        g.fill(ix, y + 7, ix + 6, y + 12, c); // body
        g.fill(ix + 2, y + 8, ix + 4, y + 10, WELL); // keyhole
        Hit h = hit(x, y, 11, 15);
        h.tooltip = (locked ? "Unlock part: " : "Lock part: ") + layer.shortName() + (locked
                ? " (handles and world clicks can reach it again)" : " (no handles, no world click picks it)");
        h.click = () -> {
            this.editor.creatorToggleLocked(li);
            toast((locked ? "Unlocked " : "Locked ") + layer.shortName());
        };
        h.noUndo = true;
    }

    /** An 11px glyph button inside a list row. */
    private void miniIcon(GuiGraphics g, int mx, int my, int x, int y, String glyph, int color, String tooltip, Runnable run) {
        boolean hover = mx >= x && mx < x + 11 && my >= y && my < y + 15;
        if (hover)
            g.fill(x, y + 1, x + 11, y + 14, hair(0x30));
        g.drawString(this.font, glyph, x + (11 - this.font.width(glyph)) / 2 + 1, y + 4, hover ? ACCENT : color, false);
        Hit h = hit(x, y, 11, 15);
        h.tooltip = tooltip;
        h.click = run;
        h.noUndo = true;
    }

    private void layerRow(GuiGraphics g, int mx, int my, int x, int y, int w, List<HologramLayer> layers,
                          List<HologramGroup> groups, PartRow row, boolean on) {
        int li = row.layer;
        HologramLayer layer = layers.get(li);
        int indent = row.group.isEmpty() ? 0 : 9;
        if (indent > 0)
            g.fill(x + 6, y, x + 7, y + 16, hair(0x40));
        this.rowReserve = 24;
        Hit h = partRow(g, mx, my, x, y, w, indent, on, null, layer.shortName(), null);
        this.rowReserve = 0;
        if (mx >= x + 2 && mx < x + w - 2 && my >= y && my < y + 15)
            HologramRenderer.hoverLayer = li;
        drawLayerIcon(g, layer, x + 4 + indent, y);
        // With the timeline open a part hidden by its visibility keys at the playhead dims too.
        boolean keyedHidden = this.tlOpen && layer.visible()
                && !tlVisibleAt(tlBase(), HologramTimeline.TargetKind.LAYER, this.editor.creatorLayerUid(li), tlNow());
        if (keyedHidden)
            g.fill(x + 3, y, x + w - 3, y + 15, wellA(0x80));
        if (!layer.visible()) {
            // Hidden parts stay in the list, dimmed and struck through, so they can be shown again.
            g.fill(x + 3, y, x + w - 3, y + 15, wellA(0x80));
            g.fill(x + 23 + indent, y + 7, x + 23 + indent + Math.min(this.font.width(layer.shortName()), w - 28 - indent), y + 8, FAINT);
        }
        if (this.editor.creatorSoloed(li))
            g.drawString(this.font, "◎", x + w - 12, y + 4, ACCENT, false);
        lockIcon(g, mx, my, x + w - 25, y, layer, li);
        if (li == this.renamingLayer) {
            int nameX = x + 23 + indent, nameR = x + w - 4;
            this.groupBoxShown = true;
            this.groupBox.setX(nameX);
            this.groupBox.setY(y + 4);
            this.groupBox.setWidth(Math.max(20, nameR - nameX));
            g.fill(nameX - 2, y + 2, nameR, y + 13, WELL);
            outline(g, nameX - 2, y + 2, nameR - nameX + 2, 11, ACCENT);
        }
        h.tooltip = "Part: " + layer.shortName() + (layer.visible() ? "" : " (hidden)") + " · double-click renames"
                + (layers.size() > 1 ? " · right-click removes · Shift-click picks several" : "") + " · drag onto a group to move it there";
        // Press selects (as a click did); moving the mouse turns it into a drag onto a group header or another part.
        h.noUndo = true;
        h.drag = (ax, ay) -> {
            if (this.partDragFrom < 0) {
                this.partDragFrom = li;
                this.partDragY0 = ay;
                this.partDragMoved = false;
                // Shift or Ctrl adds the part to the selection (or takes it out); the handles then act on all of them.
                this.partDragMulti = devMultiKey || hasShiftDown() || hasControlDown();
                // A press on a row of a several-item selection keeps the selection, so the whole thing can be dragged onto
                // a group; releasing without moving narrows it to that row (what a plain click always did).
                this.partDragKeep = !this.partDragMulti && this.editor.creatorSelectionHas(li)
                        && this.editor.creatorSelectionCount() > 1 && !HologramScreen.PRIMARY_ONLY;
                if (this.partDragMulti)
                    this.editor.creatorToggleLayerSelection(li);
                else if (!this.partDragKeep)
                    this.editor.creatorSelectLayer(li);
                this.hsvSource = -1;
                return;
            }
            if (!this.partDragMulti && Math.abs(ay - this.partDragY0) > 3.0)
                this.partDragMoved = true;
        };
        h.rightClick = () -> openPartMenu(li);
        this.dropRows.add(new DropRow(x + 2, y, w - 4, 15, row.group, li));
    }

    /** Where a dragged group header would land: the row under the mouse, and the insertion slot (index in the list now). */
    private record GroupDrop(DropRow row, int slot, boolean before) {
    }

    @Nullable
    private GroupDrop groupDropAt(double mx, double my, List<HologramGroup> groups) {
        DropRow target = null;
        for (DropRow d : this.dropRows)
            if (d.contains(mx, my))
                target = d;
        if (target == null)
            return null;
        if (target.layer < 0) {
            int at = indexOfGroupId(groups, target.group);
            boolean before = my < target.y + target.h / 2.0;
            return at < 0 ? null : new GroupDrop(target, before ? at : at + 1, before);
        }
        // A part of a group counts as the group itself, below it; an ungrouped part means "after every group".
        if (target.group.isEmpty())
            return new GroupDrop(target, groups.size(), false);
        int at = indexOfGroupId(groups, target.group);
        return at < 0 ? null : new GroupDrop(target, at + 1, false);
    }

    private static int indexOfGroupId(List<HologramGroup> groups, String id) {
        for (int i = 0; i < groups.size(); i++)
            if (groups.get(i).id().equals(id))
                return i;
        return -1;
    }

    /** Mouse released after a group header drag: move the group to the slot under the mouse (one undo step). */
    private void finishGroupDrag(double mx, double my) {
        String gid = this.groupDragFrom;
        boolean moved = this.groupDragMoved && !this.groupDragMulti;
        this.groupDragFrom = null;
        this.groupDragMoved = false;
        this.groupDragMulti = false;
        if (!moved || gid == null)
            return;
        List<HologramGroup> groups = this.editor.creatorGroups();
        int from = indexOfGroupId(groups, gid);
        GroupDrop drop = groupDropAt(mx, my, groups);
        if (from < 0 || drop == null)
            return;
        int to = drop.slot > from ? drop.slot - 1 : drop.slot;
        if (to == from)
            return;
        this.editor.creatorMoveGroup(gid, to);
        toast("Moved group " + groups.get(from).name() + (to == 0 ? " to the top" : to == groups.size() - 1 ? " to the bottom" : ""));
    }

    /** Mouse released after a part drag: join the group under the mouse, or reorder inside the same group. */
    private void finishPartDrag(double mx, double my) {
        int from = this.partDragFrom;
        boolean moved = this.partDragMoved && !this.partDragMulti;
        boolean plainClick = !this.partDragMoved && !this.partDragMulti && from >= 0;
        boolean keep = this.partDragKeep;
        this.partDragFrom = -1;
        this.partDragMoved = false;
        this.partDragMulti = false;
        this.partDragKeep = false;
        if (!moved) {
            if (keep && from >= 0)
                this.editor.creatorSelectLayer(from);
            // A double click renames; counted on release so a drag (or a press that turns into one) never does.
            if (plainClick) {
                long now = System.currentTimeMillis();
                String key = "part:" + from;
                if (key.equals(this.lastHeaderClick) && now - this.lastHeaderClickMs < 350L) {
                    this.lastHeaderClick = "";
                    startRenamePart(from);
                } else {
                    this.lastHeaderClick = key;
                    this.lastHeaderClickMs = now;
                }
            } else {
                this.lastHeaderClick = "";
            }
            return;
        }
        this.lastHeaderClick = "";
        List<HologramLayer> layers = this.editor.creatorLayers();
        List<HologramGroup> groups = this.editor.creatorGroups();
        if (from < 0 || from >= layers.size())
            return;
        DropRow target = null;
        for (DropRow d : this.dropRows)
            if (d.contains(mx, my))
                target = d;
        if (target == null)
            return;
        HologramLayer layer = layers.get(from);
        String own = groupOf(layer, groups);
        boolean several = keep && this.editor.creatorSelectionCount() > 1;
        if (target.layer >= 0 && target.group.equals(own)) {
            if (target.layer != from && !several)
                this.editor.creatorMoveLayer(from, target.layer - from);
            return;
        }
        if (target.group.equals(own) && !several)
            return;
        this.editor.creatorSetSelectionGroup(from, target.group);
        HologramGroup to = groupById(groups, target.group);
        toast(to == null ? "Ungrouped " + layer.shortName() : "Moved " + layer.shortName() + " into " + to.name());
    }

    /** Index of the previous ({@code dir} -1) or next part in the same group as {@code sel} (or the ungrouped ones), else -1. */
    private static int neighbourInGroup(List<HologramLayer> layers, List<HologramGroup> groups, int sel, int dir) {
        String own = groupOf(layers.get(sel), groups);
        for (int j = sel + dir; j >= 0 && j < layers.size(); j += dir)
            if (groupOf(layers.get(j), groups).equals(own))
                return j;
        return -1;
    }

    /** Two strips of actions for the selected part: order, copy, hide, solo, remove; then its group. Returns the y below. */
    private int partTools(GuiGraphics g, int mx, int my, int x, int y, int w, List<HologramLayer> layers,
                          List<HologramGroup> groups, int sel) {
        HologramLayer layer = layers.get(sel);
        boolean visible = layer.visible();
        boolean solo = this.editor.creatorSoloed(sel);
        boolean can = layers.size() < HologramLayer.MAX_LAYERS;
        int up = neighbourInGroup(layers, groups, sel, -1);
        int down = neighbourInGroup(layers, groups, sel, 1);
        int n = 6, gap = 2;
        int bw = (w - 10 - gap * (n - 1)) / n;
        int bx = x + 5;
        iconButton(g, mx, my, bx, y, bw, 14, "▲", up >= 0, "Part up: draw earlier in the list",
                () -> this.editor.creatorMoveLayer(sel, up - sel));
        bx += bw + gap;
        iconButton(g, mx, my, bx, y, bw, 14, "▼", down >= 0, "Part down: draw later in the list",
                () -> this.editor.creatorMoveLayer(sel, down - sel));
        bx += bw + gap;
        iconButton(g, mx, my, bx, y, bw, 14, "⧉", can, can ? "Duplicate part (Ctrl+D)" : "Duplicate part: this hologram is full",
                () -> {
                    this.editor.creatorDuplicateSelection(sel);
                    toast("Copied " + layer.shortName());
                });
        bx += bw + gap;
        iconButton(g, mx, my, bx, y, bw, 14, visible ? "●" : "○", true,
                this.tlOpen ? "Hide/show part from the playhead on (keys visibility)"
                        : visible ? "Hide part (it stays in the list)" : "Show part again", () -> {
                    if (this.tlOpen) {
                        tlKeyVisible(sel);
                        return;
                    }
                    this.editor.creatorToggleLayerEye(sel);
                    toast((visible ? "Hidden " : "Visible ") + layer.shortName());
                });
        bx += bw + gap;
        iconButton(g, mx, my, bx, y, bw, 14, "◎", true,
                solo ? "Solo off: show every part again" : "Solo: show only this part while editing",
                () -> this.editor.creatorToggleSolo(sel));
        if (solo)
            outline(g, bx, y, bw, 14, ACCENT);
        bx += bw + gap;
        iconButton(g, mx, my, bx, y, bw, 14, "✕", layers.size() > 1,
                layers.size() > 1 ? "Remove part" : "Remove part: a hologram needs at least one part", () -> {
                    this.editor.creatorRemoveSelection(sel);
                    toast("Removed " + layer.shortName());
                });
        y += 16;

        // Second strip: the part's group.
        String own = groupOf(layer, groups);
        HologramGroup ownGroup = groupById(groups, own);
        // Not an even split: "Ungroup" / "+ Group" take what their text needs (the list is only 96 px wide at GUI 3 and 4),
        // "Into ▸" gets the rest, and both labels are measured so neither is cut.
        int intoNeed = this.font.width("Into ▸") + 6;
        int half = Mth.clamp(this.font.width(ownGroup == null ? "+ Group" : "Ungroup") + 6, (w - 10 - gap) / 2,
                Math.max((w - 10 - gap) / 2, w - 10 - gap - intoNeed));
        if (ownGroup == null) {
            boolean room = groups.size() < HologramGroup.MAX_GROUPS;
            button(g, mx, my, x + 5, y, half, 14, "+ Group", false, true, () -> {
                if (!room) {
                    toast("Groups full: " + HologramGroup.MAX_GROUPS + " per hologram");
                    return;
                }
                String gid = this.editor.creatorAddGroupFromSelection(sel);
                HologramGroup made = groupById(this.editor.creatorGroups(), gid);
                if (made != null)
                    toast("New group " + made.name() + " with " + layer.shortName());
            }).tooltip = room ? "New group from part: " + layer.shortName() + " goes into a new group"
                    : "New group: this hologram has " + HologramGroup.MAX_GROUPS + " groups, the most it can hold";
        } else {
            button(g, mx, my, x + 5, y, half, 14, "Ungroup", false, true, () -> {
                this.editor.creatorSetSelectionGroup(sel, "");
                toast("Ungrouped " + layer.shortName());
            }).tooltip = "Ungroup part: take " + layer.shortName() + " out of " + ownGroup.name();
        }
        boolean any = !groups.isEmpty();
        button(g, mx, my, x + 5 + half + gap, y, w - 10 - half - gap, 14, "Into ▸", false, any, () -> {
            // Cycle: ungrouped -> first group -> ... -> last group -> ungrouped (right-click goes back).
            List<String> order = new ArrayList<>();
            order.add("");
            for (HologramGroup gr : groups)
                order.add(gr.id());
            int at = Math.max(0, order.indexOf(own));
            String next = order.get(Math.floorMod(at + dir(), order.size()));
            this.editor.creatorSetSelectionGroup(sel, next);
            HologramGroup to = groupById(groups, next);
            toast(to == null ? "Ungrouped " + layer.shortName() : "Moved " + layer.shortName() + " into " + to.name());
        }).cyc().tooltip = any ? "Move into group: cycle " + layer.shortName() + " through the groups. Right-click goes back"
                : "Move into group: make a group first (+ Group)";
        return y + 16;
    }

    /** Actions for the selected group: rename, add a group, delete (its parts stay). Returns the y below. */
    private int groupTools(GuiGraphics g, int mx, int my, int x, int y, int w, HologramGroup group, List<HologramLayer> layers) {
        String gid = group.id();
        int n = 3, gap = 2;
        int bw = (w - 10 - gap * (n - 1)) / n;
        int bx = x + 5;
        iconButton(g, mx, my, bx, y, bw, 14, "✎", true, "Rename group: " + group.name(), () -> startRename(gid, group.name()));
        bx += bw + gap;
        boolean room = this.editor.creatorGroups().size() < HologramGroup.MAX_GROUPS;
        iconButton(g, mx, my, bx, y, bw, 14, "+", true,
                room ? "New empty group" : "New empty group: this hologram has " + HologramGroup.MAX_GROUPS + " groups", () -> {
                    if (this.editor.creatorAddGroup(-1) == null)
                        toast("Groups full: " + HologramGroup.MAX_GROUPS + " per hologram");
                });
        bx += bw + gap;
        iconButton(g, mx, my, bx, y, w - 10 - (bx - x - 5), 14, "✕", true,
                "Delete group: " + group.name() + " (its parts stay, ungrouped)", () -> {
                    this.editor.creatorRemoveGroup(gid);
                    groupsCollapsed.remove(gid);
                    toast("Deleted group " + group.name() + ", parts kept");
                });
        return y + 16;
    }

    private boolean renaming() {
        return this.renamingGroup != null || this.renamingLayer >= 0;
    }

    /** Double-click on a part row or F2: name the part in place (the same box as a group's rename). */
    private void startRenamePart(int li) {
        List<HologramLayer> layers = this.editor.creatorLayers();
        if (li < 0 || li >= layers.size())
            return;
        startRename(null, layers.get(li).shortName());
        this.renamingLayer = li;
    }

    private void startRename(@Nullable String gid, String name) {
        this.renamingGroup = gid;
        this.renamingLayer = -1;
        this.groupBox.setValue(name);
        this.groupBox.moveCursorToEnd(false);
        this.groupBox.setHighlightPos(0);
        this.hexBox.setFocused(false);
        this.textBox.setFocused(false);
        setFocused(this.groupBox);
        this.groupBox.setFocused(true);
    }

    private void commitRename() {
        String gid = this.renamingGroup;
        int li = this.renamingLayer;
        this.renamingGroup = null;
        this.renamingLayer = -1;
        this.groupBox.setFocused(false);
        if (getFocused() == this.groupBox)
            setFocused(null);
        if (gid != null) {
            String before = groupById(this.editor.creatorGroups(), gid) == null ? "" : groupById(this.editor.creatorGroups(), gid).name();
            this.editor.creatorRenameGroup(gid, this.groupBox.getValue());
            HologramGroup after = groupById(this.editor.creatorGroups(), gid);
            if (after != null && !after.name().equals(before))
                toast("Renamed to " + after.name());
        } else if (li >= 0 && li < this.editor.creatorLayers().size()) {
            String before = this.editor.creatorLayers().get(li).shortName();
            this.editor.creatorRenameLayer(li, this.groupBox.getValue());
            String after = this.editor.creatorLayers().get(li).shortName();
            if (!after.equals(before))
                toast("Renamed to " + after);
        }
    }

    private void cancelRename() {
        this.renamingGroup = null;
        this.renamingLayer = -1;
        this.groupBox.setFocused(false);
        if (getFocused() == this.groupBox)
            setFocused(null);
    }

    private Hit partRow(GuiGraphics g, int mx, int my, int x, int y, int w, boolean on, @Nullable String glyph, String name,
                        Runnable click) {
        return partRow(g, mx, my, x, y, w, 0, on, glyph, name, click);
    }

    private Hit partRow(GuiGraphics g, int mx, int my, int x, int y, int w, int indent, boolean on, @Nullable String glyph,
                        String name, @Nullable Runnable click) {
        boolean hover = mx >= x + 2 && mx < x + w - 2 && my >= y && my < y + 15;
        if (on) {
            g.fill(x + 2 + indent, y, x + w - 2, y + 15, ACCENT_BG);
            g.fill(x + 2 + indent, y, x + 4 + indent, y + 15, ACCENT);
        } else if (hover) {
            // a clear hover: brighter row plus a gold edge, matching the gold box drawn round that part in the world
            g.fill(x + 2 + indent, y, x + w - 2, y + 15, hair(0x2C));
            g.fill(x + 2 + indent, y, x + 3 + indent, y + 15, GOLD);
        }
        if (glyph != null)
            g.drawString(this.font, glyph, x + 8 + indent, y + 4, on ? ACCENT : MUTED, false);
        String shownName = ellipsize(name, w - 28 - indent - this.rowReserve);
        g.drawString(this.font, shownName, x + 23 + indent, y + 4, on ? TEXT : MUTED, false);
        noteFit("part " + name, x + 23 + indent, x + 23 + indent + this.font.width(shownName), x, x + w - 5 - this.rowReserve);
        Hit h = hit(x + 2, y, w - 4, 15);
        h.click = click;
        return h;
    }

    /**
     * A side panel (styles, fonts) is open but too wide to sit beside the bottom bar, so it ends above it: the bar
     * keeps only its first row (what is selected, More, the text box), which gives the panel the height back.
     */
    private boolean dockCompact() {
        return this.rightW > 0 && !this.drawerSide && !this.railOnly;
    }

    private void layoutDock() {
        int areaL = this.leftX + this.leftW + 8;
        int areaR = this.drawerSide || this.railOnly ? this.rightX - 8 : this.width - 8;
        this.dockW = Math.min(areaR - areaL, 430);
        this.dockX = areaL + (areaR - areaL - this.dockW) / 2;
        HologramLayer layer = selectedLayer();
        boolean text = !this.editor.creatorRootSelected() && this.editor.creatorSelectedGroup() == null
                && layer != null && layer.kind() == HologramLayer.Kind.TEXT;
        if (dockCompact())
            this.dockH = text ? 8 + 15 + 6 : 8 + ROW + 6;
        else
            this.dockH = text ? 8 + 15 + 4 + 32 + 4 + (ROW + 1) + 1 + ROW + 2 + ROW + 6 + (motionOwnRow(this.dockW - 16) ? ROW + 2 : 0)
                    : this.editor.creatorRootSelected() ? 8 + ROW + 4 + ROW + 4 + ROW + 4 : 8 + ROW + 4 + ROW + 4 + ROW + 6;
        this.dockH += multiBannerHeight();
        this.dockY = this.height - 8 - this.dockH;
    }

    // ---- several selected items (Simple-mode F) ----

    /** Height of the "Editing N parts" line over the bottom bar; 0 with a single selection. */
    private int multiBannerHeight() {
        return !this.editor.creatorRootSelected() && this.editor.creatorSelectionCount() > 1 ? 12 + kindRowHeight(this.dockW - 16) : 0;
    }

    private static final int KIND_GAP = 3;

    private String kindChipText(String label, int w) {
        return ellipsize(label, Math.max(10, w - 10));
    }

    /** Height of the kind chip row under the banner for a row {@code w} wide (chips wrap); 0 when it is not shown. */
    private int kindRowHeight(int w) {
        List<HologramScreen.KindChip> chips = this.editor.creatorKindChips();
        if (chips.size() < 2)
            return 0;
        int lines = 1, x = 0;
        for (HologramScreen.KindChip c : chips) {
            int cw = Math.min(w, this.font.width(kindChipText(c.label(), w)) + 10);
            if (x > 0 && x + cw > w) {
                lines++;
                x = 0;
            }
            x += cw + KIND_GAP;
        }
        return lines * ROW + 1;
    }

    /**
     * One chip per kind in the selection ("Text (1)", "Block (2)", "Group (1)"): a click makes the first part of that
     * kind the main item, so its own controls show, while the selection stays whole. Returns the height used.
     */
    private int drawKindRow(GuiGraphics g, int mx, int my, int x, int y, int w) {
        List<HologramScreen.KindChip> chips = this.editor.creatorKindChips();
        if (chips.size() < 2)
            return 0;
        int cx = x, cy = y;
        for (HologramScreen.KindChip c : chips) {
            String label = kindChipText(c.label(), w);
            int cw = Math.min(w, this.font.width(label) + 10);
            if (cx > x && cx + cw > x + w) {
                cx = x;
                cy += ROW;
            }
            String uid = c.uid(), gid = c.groupId();
            Hit h = chip(g, mx, my, cx, cy, cw, label, c.current(), () -> {
                if (uid != null)
                    this.editor.creatorMakePrimaryPart(uid);
                else if (gid != null)
                    this.editor.creatorMakePrimaryGroup(gid);
            });
            h.noUndo = true;
            h.tooltip = "Kind: " + c.label() + (c.current() ? " (shown)" : "")
                    + ". Click to show this kind's own controls. The selection stays, and edits reach the parts of this kind too.";
            cx += cw + KIND_GAP;
        }
        return cy + ROW + 1 - y;
    }

    /** "Editing 3 parts" / "Editing 2 parts, 1 group", shortened until it fits {@code max} pixels. */
    private String multiBannerText(int max, boolean withApplies) {
        int sp = this.editor.creatorSelectedParts(), sg = this.editor.creatorSelectedGroups();
        String full = "Editing " + (sg == 0 ? sp + (sp == 1 ? " part" : " parts")
                : sp == 0 ? sg + (sg == 1 ? " group" : " groups")
                : sp + (sp == 1 ? " part, " : " parts, ") + sg + (sg == 1 ? " group" : " groups"));
        String mid = "Editing " + (sg == 0 ? String.valueOf(sp) : sp == 0 ? sg + "g" : sp + "p " + sg + "g");
        String tiny = "×" + (sp + sg);
        if (withApplies) {
            String ap = appliesLine(max - this.font.width(full) - 14);
            if (ap != null && this.font.width(full + " · " + ap) <= max)
                return full + " · " + ap;
        }
        return this.font.width(full) <= max ? full : this.font.width(mid) <= max ? mid : tiny;
    }

    /**
     * Which of the selected parts a part-only setting (text, picture, mob, effect style ...) reaches, or null when
     * every selected part takes it: "Applies to 2 of 3 parts (text)".
     */
    @Nullable
    private String appliesLine(int max) {
        int parts = this.editor.creatorSelectedParts();
        HologramLayer l = selectedLayer();
        if (l == null || this.editor.creatorPrimaryIsGroup() || parts < 2)
            return null;
        int same = this.editor.creatorSameKindParts();
        if (same >= parts)
            return null;
        String kind = l.kind() == HologramLayer.Kind.BLOCK ? "this block" : l.kind().name().toLowerCase(Locale.ROOT);
        for (String v : new String[] { "Applies to " + same + " of " + parts + " parts (" + kind + ")",
                same + " of " + parts + " parts (" + kind + ")", same + " of " + parts + " (" + kind + ")", same + "/" + parts })
            if (this.font.width(v) <= max)
                return v;
        return null;
    }

    private void drawMultiBanner(GuiGraphics g, int mx, int my, int x, int y, int w, String what, boolean withApplies) {
        String t = multiBannerText(w, withApplies);
        this.drawnBanners.put(what, t);
        g.drawString(this.font, t, x, y + 1, GOLD, false);
        noteFit(what, x, x + this.font.width(t), x, x + w);
        drawKindRow(g, mx, my, x, y + 12, w);
        Hit h = hit(x, y, w, 11);
        h.tooltip = "Several items are selected: pose, colour, glow, looks and effects change all of them. "
                + "Text, picture, mob and style settings reach only parts of the same kind. Shift/Ctrl-click a row to add or remove one.";
        h.noUndo = true;
    }

    /** " ~" after a value when the other selected items hold a different one (the shown value is the primary's). */
    private String mix(HologramScreen.Mixed what) {
        return this.editor.creatorMixed(what) ? " ~" : "";
    }

    private String mixTip(HologramScreen.Mixed what) {
        return this.editor.creatorMixed(what) ? " ~ = the selected items differ; shows the main one's value, a change moves them all." : "";
    }

    @Nullable
    private HologramLayer selectedLayer() {
        List<HologramLayer> layers = this.editor.creatorLayers();
        int sel = this.editor.creatorSelectedLayer();
        return sel >= 0 && sel < layers.size() ? layers.get(sel) : null;
    }

    /** The one bar at the bottom: at most four settings for the selected part. */
    private void simpleDock(GuiGraphics g, int mx, int my) {
        int x = this.dockX + 8, w = this.dockW - 16, y = this.dockY + 8;
        panel(g, this.dockX, this.dockY, this.dockW, this.dockH);
        if (multiBannerHeight() > 0) {
            drawMultiBanner(g, mx, my, x, y - 2, w, "dock banner", true);
            y += multiBannerHeight();
        }
        if (this.editor.creatorRootSelected()) {
            g.drawString(this.font, "Whole hologram", x, y + 3, TEXT, false);
            if (dockCompact())
                return;
            String rootHint = ellipsize("Drag the arrows to move all parts", w - this.font.width("Whole hologram") - 12);
            g.drawString(this.font, rootHint, x + this.font.width("Whole hologram") + 10, y + 3, FAINT, false);
            y += ROW + 4;
            float s = this.editor.creatorTargetScale();
            // The whole hologram's scale is 0.25..MAX_SCALE (HologramSpec); the bar used to start at 0.1 and snap back.
            y = slider(g, mx, my, x, y, w, "Size", String.format(Locale.ROOT, "%.2f×", s), sizeToT(s, HologramSpec.MIN_ROOT_SCALE), ACCENT, false,
                    v -> this.editor.creatorSetTargetScale(sizeFromT(v, HologramSpec.MIN_ROOT_SCALE)),
                    d -> this.editor.creatorSetTargetScale(sizeWheel(this.editor.creatorTargetScale(), d, HologramSpec.MIN_ROOT_SCALE)),
                    "Size: the whole hologram. Drag or scroll.", targetScaleNum(HologramSpec.MIN_ROOT_SCALE));
            // Attach to the player lives here too: the drawer has the presets, scale and first-person options.
            var attach = this.editor.creatorAttach();
            int gap = 4;
            int moreW = this.font.width("More ▸") + 14;
            int boneW = attach == null ? 0 : (w - moreW - gap * 2) * 2 / 5;
            int attachW = w - moreW - gap - (attach == null ? 0 : boneW + gap);
            String attachLabel = attach == null ? "Attach to me" : "Attached: " + (attach.playerName().isEmpty() ? "Player" : attach.playerName());
            chip(g, mx, my, x, y, attachW, ellipsize(attachLabel, attachW - 10), attach != null, this.editor::creatorToggleAttachSelf)
                    .tooltip = attach == null
                    ? "Attach to me: the hologram follows you across dimensions and relogs (hides when offline)."
                    : "Click to detach back into the world at your position.";
            int cx2 = x + attachW + gap;
            if (attach != null) {
                chip(g, mx, my, cx2, y, boneW, ellipsize("Bone: " + attach.follow().label, boneW - 10), true,
                        this.editor::creatorCycleAttachFollow)
                        .tooltip = "Follow Position, Body, Head, R-Hand, L-Hand, R-Leg, or L-Leg. More attach options (1st person, scale, presets) in More.";
                cx2 += boneW + gap;
            }
            chip(g, mx, my, cx2, y, x + w - cx2, "More ▸", simpleDrawer, () -> {
                simpleDrawer = !simpleDrawer;
                this.simpleLooks = this.simpleFonts = false;
            }).tooltip = "Range, attach presets, music, reveal for the whole hologram";
            return;
        }
        HologramGroup group = selectedGroup();
        if (group != null) {
            groupDock(g, mx, my, group, x, y, w);
            return;
        }
        HologramLayer layer = selectedLayer();
        int sel = this.editor.creatorSelectedLayer();
        if (layer == null)
            return;
        if (layer.kind() == HologramLayer.Kind.TEXT) {
            textDock(g, mx, my, layer, sel, x, y, w);
            return;
        }

        // Row 1: what it is and how to change it
        g.drawString(this.font, ellipsize(layer.shortName(), w - 110), x, y + 3, TEXT, false);
        String change = changeLabel(layer.kind());
        int cx = x + w;
        if (change != null) {
            int cw = this.font.width(change) + 14;
            cx -= cw;
            changeChip(g, mx, my, layer, sel, cx, y, cw, change);
            cx -= 4;
        }
        int mw = this.font.width("More ▸") + 14;
        chip(g, mx, my, cx - mw, y, mw, "More ▸", simpleDrawer, () -> {
            simpleDrawer = !simpleDrawer;
            this.simpleLooks = this.simpleFonts = false;
        }).tooltip = "More settings for this part: every option, effects, place, music";
        if (dockCompact())
            return;
        y += ROW + 4;
        // Row 2: size, plus height alone (a smoke column, a tall banner)
        float scale = this.editor.creatorScale();
        boolean particle = layer.kind() == HologramLayer.Kind.PARTICLE;
        int sw = (w - 8) / 2;
        slider(g, mx, my, x, y, sw, "Size", String.format(Locale.ROOT, "%.2f×", scale) + mix(HologramScreen.Mixed.SCALE), sizeToT(scale, HologramSpec.MIN_LAYER_SCALE), ACCENT, false,
                v -> this.editor.creatorSetScale(sizeFromT(v, HologramSpec.MIN_LAYER_SCALE)),
                d -> this.editor.creatorSetScale(sizeWheel(this.editor.creatorScale(), d, HologramSpec.MIN_LAYER_SCALE)),
                "Size: this part. Drag or scroll." + mixTip(HologramScreen.Mixed.SCALE), new Num(HologramSpec.MIN_LAYER_SCALE, HologramSpec.MAX_SCALE, scale, v -> this.editor.creatorSetScale((float) v)));
        stretchSlider(g, mx, my, layer, sel, x + sw + 8, y, w - sw - 8, "Height", 1, particle
                ? "Height: emit over a taller area only, e.g. a smoke column (Width and Depth are in More)."
                : "Height: stretch up and down only (Width and Depth are in More).");
        y += ROW + 4;
        if (particle) {
            particleSliders(g, mx, my, layer, sel, x, y, w, (w - 8) / 2);
            return;
        }
        // Row 3: glow (where it does anything), spin, bob
        List<HologramEffect> effects = this.editor.creatorEffects();
        boolean glows = hasGlow(layer.kind()) || this.editor.creatorSelectionCount() > 1;
        int cw = glows ? (w - 8) / 3 : (w - 4) / 2;
        if (glows) {
            chip(g, mx, my, x, y, cw, "Glow" + mix(HologramScreen.Mixed.GLOW), layer.fullbright(), () -> {
                this.editor.creatorPushUndo();
                this.editor.creatorUpdateLayer(sel, l -> l.withFullbright(!l.fullbright()));
            }).tooltip = "Glow (on/off). Full brightness, ignores world light" + mixTip(HologramScreen.Mixed.GLOW);
        }
        int spinX = glows ? x + cw + 4 : x;
        motionChip(g, mx, my, spinX, y, cw, effects, HologramEffect.Type.SPIN, "Spin");
        motionChip(g, mx, my, spinX + cw + 4, y, x + w - (spinX + cw + 4), effects, HologramEffect.Type.BOB, "Float");
    }

    /** The bottom bar for a selected group: its name, size, and glow/spin/float, which all its parts share. */
    private void groupDock(GuiGraphics g, int mx, int my, HologramGroup group, int x, int y, int w) {
        String gid = group.id();
        int mw = this.font.width("More ▸") + 14;
        String title = "Group: " + group.name();
        String shownTitle = ellipsize(title, w - mw - 8);
        g.drawString(this.font, shownTitle, x, y + 3, AMBER_A, false);
        noteFit("group dock title", x, x + this.font.width(shownTitle), x, x + w - mw - 4);
        chip(g, mx, my, x + w - mw, y, mw, "More ▸", simpleDrawer, () -> {
            simpleDrawer = !simpleDrawer;
            this.simpleLooks = this.simpleFonts = false;
        }).tooltip = "More settings for this group: place, effects, motion, music";
        if (dockCompact())
            return;
        y += ROW + 4;
        float s = this.editor.creatorTargetScale();
        y = slider(g, mx, my, x, y, w, "Size", String.format(Locale.ROOT, "%.2f×", s) + mix(HologramScreen.Mixed.SCALE), sizeToT(s, HologramSpec.MIN_GROUP_SCALE), ACCENT, false,
                v -> this.editor.creatorSetTargetScale(sizeFromT(v, HologramSpec.MIN_GROUP_SCALE)),
                d -> this.editor.creatorSetTargetScale(sizeWheel(this.editor.creatorTargetScale(), d, HologramSpec.MIN_GROUP_SCALE)),
                "Size: the whole group. Drag or scroll." + mixTip(HologramScreen.Mixed.SCALE), targetScaleNum(HologramSpec.MIN_GROUP_SCALE));
        y += 4;
        List<HologramEffect> effects = this.editor.creatorEffects();
        int cw = (w - 8) / 3;
        chip(g, mx, my, x, y, cw, "Glow" + mix(HologramScreen.Mixed.GLOW), group.fullbright(), () -> {
            this.editor.creatorPushUndo();
            this.editor.creatorUpdateGroup(gid, gr -> gr.withFullbright(!gr.fullbright()));
        }).tooltip = "Group glow (on/off). Every part in the group ignores world light" + mixTip(HologramScreen.Mixed.GLOW);
        motionChip(g, mx, my, x + cw + 4, y, cw, effects, HologramEffect.Type.SPIN, "Spin");
        motionChip(g, mx, my, x + (cw + 4) * 2, y, w - (cw + 4) * 2, effects, HologramEffect.Type.BOB, "Float");
    }

    /** Whether the part's glow (full brightness) does anything: screen effects are shaders, particles are the game's. */
    private static boolean hasGlow(HologramLayer.Kind kind) {
        return kind != HologramLayer.Kind.PARTICLE && !kind.screenEffect();
    }

    private void motionChip(GuiGraphics g, int mx, int my, int x, int y, int w, List<HologramEffect> effects,
                            HologramEffect.Type type, String label) {
        boolean on = effects.stream().anyMatch(e -> e.type() == type);
        chip(g, mx, my, x, y, w, label, on, () -> {
            List<HologramEffect> cur = new ArrayList<>(this.editor.creatorEffects());
            this.editor.creatorPushUndo();
            if (!cur.removeIf(e -> e.type() == type))
                cur.add(HologramEffect.of(type));
            this.editor.creatorSetEffects(cur);
        }).tooltip = label + " (on/off)";
    }

    /** What the "change this part" button says, or null for a kind with nothing to pick. */
    @Nullable
    private static String changeLabel(HologramLayer.Kind kind) {
        return switch (kind) {
            case BLOCK -> "Change block…";
            case ITEM -> "Change item…";
            case ENTITY -> "Change mob…";
            case IMAGE -> "Change picture…";
            case MODEL -> "Change model…";
            case PARTICLE -> "Change particle…";
            case CIRCLE, FX, PIXEL, LENS, RIPPLE, HAZE, VORTEX, CHROMA, GLITCH, ZOOM, FROST, TINT, KALEIDO, PIXELATE, SHIMMER, CAUSTICS, SCANNER, RAIN, SHIELD, LIGHTNING, VHS, GODRAYS, SONAR, FLARE, MIST, AURORA, STARFIELD, BUBBLE, RIFT, AETHER, ARC, ENCHANT, ORRERY, ORB, HELIX, HYPERCUBE, SLINGRING, SPARKS, SKYBOX -> "Style ▸";
            default -> null;
        };
    }

    private void changeChip(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w, String change) {
        chip(g, mx, my, x, y, w, change, false, () -> changePart(layer, sel)).cyc().tooltip =
                "Change: " + change.replace("…", "").replace(" ▸", "") + (change.endsWith("▸") ? ". Click to cycle" : "");
    }

    private void changePart(HologramLayer layer, int sel) {
        switch (layer.kind()) {
            case BLOCK, ITEM -> this.editor.creatorOpenPicker(this, HologramScreen.PICK_BLOCKS);
            case ENTITY -> this.editor.creatorOpenPicker(this, HologramScreen.PICK_ENTITIES);
            case PARTICLE -> this.editor.creatorOpenPicker(this, HologramScreen.PICK_PARTICLES);
            case IMAGE, MODEL -> openReplacePictures(sel);
            case CIRCLE, FX, PIXEL, LENS, RIPPLE, HAZE, VORTEX, CHROMA, GLITCH, ZOOM, FROST, TINT, KALEIDO, PIXELATE, SHIMMER, CAUSTICS, SCANNER, RAIN, SHIELD, LIGHTNING, VHS, GODRAYS, SONAR, FLARE, MIST, AURORA, STARFIELD, BUBBLE, RIFT, AETHER, ARC, ENCHANT, ORRERY, ORB, HELIX, HYPERCUBE, SLINGRING, SPARKS, SKYBOX -> {
                List<String> styles = layer.kind() == HologramLayer.Kind.CIRCLE ? CIRCLE_STYLES
                        : layer.kind() == HologramLayer.Kind.FX ? FX_STYLES
                        : layer.kind().screenEffect() ? HologramLens.styles(layer.kind()) : HologramPixel.NAMES;
                String next = styles.get(Math.floorMod(styles.indexOf(layer.id()) + dir(), styles.size()));
                this.editor.creatorPushUndo();
                this.editor.creatorUpdateLayer(sel, l -> l.withContent(l.kind(), next, l.props(), l.data()));
                toast(next);
            }
            default -> {
            }
        }
    }

    // ---- per-axis stretch and game particles (shared by the simple bar and the settings panel) ----

    private static final double STRETCH_LO = Math.log(0.1), STRETCH_HI = Math.log(8.0);

    /** One stretch axis on a log scale, so 1 sits near the middle and 0.5x / 2x are equally far from it. */
    private int stretchSlider(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w,
                              String label, int axis, String tip) {
        float v = axis == 0 ? layer.stretchX() : axis == 1 ? layer.stretchY() : layer.stretchZ();
        float t = (float) ((Math.log(v) - STRETCH_LO) / (STRETCH_HI - STRETCH_LO));
        HologramScreen.Mixed mixed = axis == 0 ? HologramScreen.Mixed.STRETCH_X : axis == 1 ? HologramScreen.Mixed.STRETCH_Y : HologramScreen.Mixed.STRETCH_Z;
        return slider(g, mx, my, x, y, w, label, String.format(Locale.ROOT, "%.2f×", v) + mix(mixed), t, ACCENT, false,
                d -> setStretch(sel, axis, round((float) Math.exp(STRETCH_LO + d * (STRETCH_HI - STRETCH_LO)), 0.05F)),
                d -> setStretch(sel, axis, Mth.clamp(v + (float) d * wheelStep(0.05F), 0.1F, 8.0F)),
                tip + " Drag or scroll." + mixTip(mixed), new Num(0.1, 8.0, v, nv -> setStretch(sel, axis, (float) nv)));
    }

    /**
     * One group stretch axis, same log scale as a part's. Group-only on purpose: a part's own stretch multiplies with
     * it, so handing the value to selected parts as well would stretch them twice.
     */
    private int groupStretchSlider(GuiGraphics g, int mx, int my, HologramGroup group, int x, int y, int w,
                                   String label, int axis, String tip) {
        String gid = group.id();
        float v = axis == 0 ? group.stretchX() : axis == 1 ? group.stretchY() : group.stretchZ();
        float t = (float) ((Math.log(v) - STRETCH_LO) / (STRETCH_HI - STRETCH_LO));
        return slider(g, mx, my, x, y, w, label, String.format(Locale.ROOT, "%.2f×", v), t, ACCENT, false,
                d -> setGroupStretch(gid, axis, round((float) Math.exp(STRETCH_LO + d * (STRETCH_HI - STRETCH_LO)), 0.05F)),
                d -> setGroupStretch(gid, axis, Mth.clamp(v + (float) d * wheelStep(0.05F), 0.1F, 8.0F)),
                tip + " Drag or scroll.", new Num(0.1, 8.0, v, nv -> setGroupStretch(gid, axis, (float) nv)));
    }

    private void setGroupStretch(String gid, int axis, float v) {
        this.editor.creatorUpdateGroupOnly(gid, gr -> gr.withStretch(axis == 0 ? v : gr.stretchX(),
                axis == 1 ? v : gr.stretchY(), axis == 2 ? v : gr.stretchZ()));
    }

    /** Typed size of the current target (root, group or layer): {@code min}..{@link HologramSpec#MAX_SCALE}. */
    private Num targetScaleNum(double min) {
        return new Num(min, HologramSpec.MAX_SCALE, this.editor.creatorTargetScale(), v -> this.editor.creatorSetTargetScale((float) v));
    }

    // Size bar: three pieces so 0.05..32 stays usable. min..1 takes the first 35 % (fine), 1..8 the next 35 %,
    // 8..32 the last 30 % on a log scale (coarse). A plain linear 0..32 bar would squeeze everything below 2x into
    // a few pixels, and plain log would make 1x..2x as wide as 16x..32x.
    public static final float SIZE_T1 = 0.35F, SIZE_T8 = 0.70F;

    public static float sizeToT(float s, float min) {
        float max = HologramSpec.MAX_SCALE;
        if (s <= 1.0F)
            return SIZE_T1 * Mth.clamp((s - min) / (1.0F - min), 0.0F, 1.0F);
        if (s <= 8.0F)
            return SIZE_T1 + (SIZE_T8 - SIZE_T1) * (s - 1.0F) / 7.0F;
        return SIZE_T8 + (1.0F - SIZE_T8) * (float) (Math.log(Math.min(s, max) / 8.0) / Math.log(max / 8.0));
    }

    public static float sizeFromT(double t, float min) {
        float max = HologramSpec.MAX_SCALE;
        t = Mth.clamp(t, 0.0, 1.0);
        float s;
        if (t <= SIZE_T1)
            s = round(min + (float) (t / SIZE_T1) * (1.0F - min), 0.05F);
        else if (t <= SIZE_T8)
            s = round(1.0F + (float) ((t - SIZE_T1) / (SIZE_T8 - SIZE_T1)) * 7.0F, 0.05F);
        else
            s = round((float) (8.0 * Math.pow(max / 8.0, (t - SIZE_T8) / (1.0 - SIZE_T8))), 0.5F);
        return Mth.clamp(s, min, max);
    }

    /** One wheel notch on a size bar: 0.05 below 1x, 0.25 up to 8x, 1 above (times Ctrl/Shift). */
    public static float sizeWheel(float cur, double d, float min) {
        float base = cur < 1.0F || (cur == 1.0F && d < 0) ? 0.05F : cur < 8.0F || (cur == 8.0F && d < 0) ? 0.25F : 1.0F;
        return Mth.clamp(cur + (float) d * wheelStep(base), min, HologramSpec.MAX_SCALE);
    }

    private void setStretch(int sel, int axis, float v) {
        this.editor.creatorUpdateLayer(sel, l -> l.withStretch(axis == 0 ? v : l.stretchX(), axis == 1 ? v : l.stretchY(),
                axis == 2 ? v : l.stretchZ()));
    }

    /** A game particle's emit rate and drift; side by side when {@code half} is less than the width. */
    private int particleSliders(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w, int half) {
        float rate = layer.particleRate(), speed = layer.particleSpeed();
        int w1 = half < w ? half : w;
        int y1 = slider(g, mx, my, x, y, w1, "Rate", String.format(Locale.ROOT, "%.0f/s", rate), (rate - 1.0F) / 39.0F, ACCENT, false,
                d -> this.editor.creatorUpdateLayer(sel, l -> l.withParticle(Math.round(1.0F + (float) d * 39.0F), l.particleSpeed())),
                d -> this.editor.creatorUpdateLayer(sel, l -> l.withParticle(Mth.clamp(l.particleRate() + (float) d * wheelStep(1.0F), 1.0F, 40.0F), l.particleSpeed())),
                "Particles per second. Drag or scroll.",
                new Num(1, 40, rate, v -> this.editor.creatorUpdateLayer(sel, l -> l.withParticle(Math.round((float) v), l.particleSpeed()))));
        int x2 = half < w ? x + half + 8 : x, y2 = half < w ? y : y1;
        int y3 = slider(g, mx, my, x2, y2, half < w ? w - half - 8 : w, "Speed", String.format(Locale.ROOT, "%.2f", speed),
                (speed + 0.5F), ACCENT, false,
                d -> this.editor.creatorUpdateLayer(sel, l -> l.withParticle(l.particleRate(), round(-0.5F + (float) d, 0.01F))),
                d -> this.editor.creatorUpdateLayer(sel, l -> l.withParticle(l.particleRate(), Mth.clamp(l.particleSpeed() + (float) d * wheelStep(0.01F), -0.5F, 0.5F))),
                "How fast each particle flies off (smoke rises faster). Drag or scroll.",
                new Num(-0.5, 0.5, speed, v -> this.editor.creatorUpdateLayer(sel, l -> l.withParticle(l.particleRate(), (float) v))));
        return Math.max(y1, y3);
    }

    private static final String[] MOTION_NAMES = { "Still", "Scroll", "Pulse", "Wave", "Bounce" };
    private static final String FONT_VALUES = "mc|sans|block|serif|mono|script|round|tube";
    private static final String FONT_NAMES = "Minecraft|Sans|Block|Serif|Mono|Script|Round|Tube";

    /** Motion chips go on their own full-width row when five of them beside the size slider would cut their names. */
    private boolean motionOwnRow(int w) {
        int mw = w - (w - 8) * 45 / 100 - 8;
        int widest = 0;
        for (String name : MOTION_NAMES)
            widest = Math.max(widest, this.font.width(name));
        return mw / MOTION_NAMES.length - 5 < widest;
    }

    /** Width of the "More fonts" chip at the end of the first font row. */
    private static final int MORE_FONTS_W = 50;

    /** Font chips per row: 8, 4 or 2, the most that still leaves "Minecraft" its whole chip (beside "More"). */
    private int fontCols(int w) {
        int need = this.font.width("Minecraft") + 10;
        int all = w - LABEL_W - MORE_FONTS_W - 2;
        for (int cols : new int[] { 8, 4, 2 })
            if (all / cols - 2 >= need)
                return cols;
        return 2;
    }

    private int fontRows(int w) {
        return (8 + fontCols(w) - 1) / fontCols(w);
    }

    /** The text field shows the stored text with its codes. Kept for the session: whoever writes codes wants them on. */
    private static boolean textCodes;
    /** The part the text field edits, its stored text, and that text as letters. */
    private int textSel;
    private String textRaw = "";
    private HologramTextEdit textShown = HologramTextEdit.of("");

    /** The words of a text part: the one EditBox, drawn by the bottom bar or pinned atop All settings. */
    private void textField(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        g.fill(x, y, x + w, y + 15, WELL);
        outline(g, x, y, w, 15, this.textBox.isFocused() ? ACCENT : hair(0x50));
        this.textVisible = true;
        int codesW = this.font.width("Codes") + 8;
        String tip = w < 260 ? "" : textCodes ? "\\n = new line" : "Enter = new line";
        this.textBox.setX(x + 4);
        this.textBox.setY(y + 4);
        this.textBox.setWidth(w - 14 - codesW - this.font.width(tip));
        this.textSel = sel;
        this.textRaw = layer.id();
        this.textShown = HologramTextEdit.of(this.textRaw);
        String now = textCodes ? this.textRaw : this.textShown.visible();
        this.textBox.setResponder(null);
        if (!this.textBox.isFocused() && !now.equals(this.textBox.getValue()))
            this.textBox.setValue(now);
        this.textBox.setResponder(this::textTyped);
        g.drawString(this.font, tip, x + w - codesW - 6 - this.font.width(tip), y + 4, FAINT, false);
        hit(x, y, w, 15).tooltip = textCodes
                ? "Text codes: \\n is a new line. Tags style single letters: "
                        + "[c=FF0000]red[/c] [e=000000]outline[/e] [wave] [bounce] [shake] [rainbow] [drop] [pulse] [type] [glitch] "
                        + "[flip] [fire] [flicker] [jelly] [swing] [sweep] [zoom] (close with [/wave] ...)."
                : "Text: type your words, Enter starts a new line (" + HologramTextEdit.BREAK + "), Esc is done. Select letters to colour or animate "
                        + "just those: coloured letters show their colour, animated ones are underlined";
        chip(g, mx, my, x + w - codesW - 1, y + 1, codesW, "Codes", textCodes, () -> {
            textCodes = !textCodes;
            this.textBox.setFocused(false);
            setFocused(null);
        }).tooltip = "Codes: show the text with its style codes, to write or copy them by hand";
    }

    /** The text box changed. Without codes only the letters did: their styles are carried over. */
    private void textTyped(String text) {
        String raw = textCodes ? text : HologramTextEdit.of(this.textRaw).retype(text).raw();
        if (raw.length() > HologramText.MAX_TEXT)
            raw = this.textRaw; // the codes count too: no room for this one
        if (!raw.equals(this.textRaw)) {
            long now = System.currentTimeMillis();
            if (now - this.textUndoMs > 800L)
                this.editor.creatorPushUndo();
            this.textUndoMs = now;
            setTextRaw(raw);
        }
        if (textCodes)
            return;
        // A code typed out by hand (a \\n, a tag) has just turned into what it stands for.
        String shown = this.textShown.visible();
        if (!shown.equals(text)) {
            int cursor = Mth.clamp(this.textBox.getCursorPosition() - (text.length() - shown.length()), 0, shown.length());
            this.textBox.setResponder(null);
            this.textBox.setValue(shown);
            this.textBox.moveCursorTo(cursor, false);
            this.textBox.setResponder(this::textTyped);
        }
    }

    private void setTextRaw(String raw) {
        this.textRaw = raw;
        this.textShown = HologramTextEdit.of(raw);
        this.editor.creatorUpdateLayer(this.textSel, l -> l.withContent(l.kind(), raw.isEmpty() ? " " : raw, l.props(), l.data()));
    }

    /** The letters {@code s} of the field from {@code start} on, each as it is styled. */
    private FormattedCharSequence textLetters(String s, int start) {
        if (textCodes)
            return FormattedCharSequence.forward(s, net.minecraft.network.chat.Style.EMPTY);
        List<FormattedCharSequence> out = new ArrayList<>();
        for (int i = 0; i < s.length(); i++) {
            HologramTextMarkup.Style st = this.textShown.style(start + i);
            var look = net.minecraft.network.chat.Style.EMPTY;
            if (s.charAt(i) == HologramTextEdit.BREAK)
                look = look.withColor(ACCENT & 0xFFFFFF);
            else {
                if (st.color() != -1)
                    look = look.withColor(io.github.watdafawx.foxui.GuiKitTheme.ensureContrast(0xFF000000 | st.color(), 0xFF000000 | WELL_RGB, 2.5) & 0xFFFFFF);
                look = look.withUnderlined(st.fx() != 0 || st.edge() != -1);
            }
            out.add(FormattedCharSequence.forward(s.substring(i, i + 1), look));
        }
        return FormattedCharSequence.composite(out);
    }

    /** Text: the words, a strip of looks, colour, then size and motion. */
    private void textDock(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        textField(g, mx, my, layer, sel, x, y, w);
        if (dockCompact())
            return;
        y += 15 + 4;

        // looks strip
        String pre = layer.props().getOrDefault("pre", "");
        int allW = 34, th = 32, gap = 3;
        int fit = Math.max(1, (w - allW - gap) / (56 + gap));
        int tw = (w - allW - gap - gap * (fit - 1)) / Math.min(fit, QUICK_LOOKS.length);
        int n = Math.min(fit, QUICK_LOOKS.length);
        for (int i = 0; i < n; i++) {
            String name = QUICK_LOOKS[i];
            int px = x + i * (tw + gap);
            boolean on = name.equals(pre);
            boolean hover = mx >= px && mx < px + tw && my >= y && my < y + th;
            g.fill(px, y, px + tw, y + th, hover ? SURFACE_HOT : WELL);
            HologramTextRenderer.drawPreview(g, name, pictureProps(layer), px + 2, y + 2, tw - 4, th - 12);
            String label = this.font.plainSubstrByWidth(name, tw - 4);
            g.drawString(this.font, label, px + (tw - this.font.width(label)) / 2, y + th - 9, on ? ACCENT : MUTED, false);
            outline(g, px, y, tw, th, on ? ACCENT : hover ? hair(0x60) : hair(0x20));
            Hit h = hit(px, y, tw, th);
            h.click = () -> applyLook(sel, name);
            h.tooltip = "Style: " + name;
        }
        int ax = x + w - allW;
        boolean ah = mx >= ax && mx < ax + allW && my >= y && my < y + th;
        g.fill(ax, y, ax + allW, y + th, this.simpleLooks ? ACCENT_BG : ah ? SURFACE_HOT : SURFACE);
        outline(g, ax, y, allW, th, this.simpleLooks ? ACCENT : hair(0x40));
        g.drawString(this.font, "All", ax + (allW - this.font.width("All")) / 2, y + 8, TEXT, false);
        g.drawString(this.font, HologramText.presets().size() + "", ax + (allW - this.font.width(HologramText.presets().size() + "")) / 2,
                y + 19, FAINT, false);
        Hit all = hit(ax, y, allW, th);
        all.click = () -> toggleSide(true);
        all.tooltip = "All styles (on/off): every text style as a picture, in a panel on the right";
        y += th + 4;

        // font: the one thing people ask for first, so it is here and not only in All settings
        y = fontRow(g, mx, my, layer, sel, x, y, w);

        // colour
        y = swatches(g, mx, my, layer, sel, x, y, w, "Colour", "color", "FFFFFF", false, null) + 2;

        // size + motion
        boolean ownRow = motionOwnRow(w);
        int half = ownRow ? w : (w - 8) * 45 / 100;
        propSlider(g, mx, my, layer, sel, x, y, half, "Size", "size", 0.5F, 0.1F, 4.0F, 0.05F, "Size: letter height in blocks.");
        int mxs = ownRow ? x : x + half + 8, mw = ownRow ? w : w - half - 8;
        if (ownRow)
            y += ROW + 2;
        int cur = motionOf(layer);
        int segW = mw / MOTION_NAMES.length;
        for (int i = 0; i < MOTION_NAMES.length; i++) {
            int mi = i;
            int px = mxs + i * segW, pw = (i == MOTION_NAMES.length - 1 ? mxs + mw : mxs + (i + 1) * segW) - px - 1;
            chip(g, mx, my, px, y, pw, MOTION_NAMES[i], cur == i, () -> setMotion(sel, mi)).tooltip =
                    "Motion: " + MOTION_NAMES[i];
        }
    }

    /** 0 still, 1 scroll, 2 pulse, 3 wave, 4 bounce, -1 something set in Advanced. */
    private static int motionOf(HologramLayer layer) {
        String scroll = layer.props().getOrDefault("scroll", "none");
        String fx = layer.props().getOrDefault("fx", "none");
        String lfx = layer.props().getOrDefault("lfx", "none");
        if (!scroll.equals("none"))
            return scroll.equals("left") && fx.equals("none") && lfx.equals("none") ? 1 : -1;
        if (!fx.equals("none"))
            return fx.equals("pulse") && lfx.equals("none") ? 2 : -1;
        if (lfx.equals("wave"))
            return 3;
        if (lfx.equals("bounce"))
            return 4;
        return lfx.equals("none") ? 0 : -1;
    }

    private void setMotion(int sel, int motion) {
        this.editor.creatorPushUndo();
        this.editor.creatorUpdateLayer(sel, l -> {
            Map<String, String> m = new java.util.HashMap<>(l.props());
            m.put("scroll", motion == 1 ? "left" : "none");
            m.put("fx", motion == 2 ? "pulse" : "none");
            m.put("lfx", motion == 3 ? "wave" : motion == 4 ? "bounce" : "none");
            return l.withProps(m);
        });
    }

    private boolean textSelected() {
        HologramLayer layer = selectedLayer();
        return !this.editor.creatorRootSelected() && this.editor.creatorSelectedGroup() == null
                && layer != null && layer.kind() == HologramLayer.Kind.TEXT;
    }

    /** Opens the looks ({@code looks}) or fonts panel in the drawer's slot; the drawer comes back when it closes. */
    private void openSide(boolean looks) {
        if (!this.simpleLooks && !this.simpleFonts) {
            this.sideFromDrawer = simpleDrawer;
            this.sideScroll = 0;
        } else if (looks != this.simpleLooks) {
            this.sideScroll = 0;
        }
        simpleDrawer = false;
        this.simpleLooks = looks;
        this.simpleFonts = !looks;
    }

    private void toggleSide(boolean looks) {
        if (looks ? this.simpleLooks : this.simpleFonts)
            closeSide();
        else
            openSide(looks);
    }

    private void closeSide() {
        this.simpleLooks = this.simpleFonts = false;
        this.lookSearch.setValue("");
        if (this.sideFromDrawer)
            simpleDrawer = true;
        this.sideFromDrawer = false;
    }

    /** "More" at the end of the dock's first font row: the custom font's name when one is set. */
    /** Font ◂ name ▸ plus "All fonts…": one row, the built-ins cycle in place and the panel has everything else. */
    private int fontRow(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        String fk = layer.props().getOrDefault("font", "sans");
        String[] values = FONT_VALUES.split("\\|"), names = FONT_NAMES.split("\\|");
        int at = java.util.Arrays.asList(values).indexOf(fk);
        String shown = at >= 0 ? names[at] : HologramFonts.isCustom(fk) ? HologramFonts.displayName(fk) : fk;
        g.drawString(this.font, "Font", x, y + 3, MUTED, false);
        int allW = Math.min(this.font.width("All fonts…") + 14, Math.max(40, w / 3));
        int bx = x + LABEL_W, arrow = 14, nameW = Math.max(20, w - LABEL_W - allW - 4 - 2 * (arrow + 2));
        java.util.function.IntConsumer step = d -> {
            int i = at < 0 ? (d > 0 ? 0 : values.length - 1) : Math.floorMod(at + d, values.length);
            this.editor.creatorPushUndo();
            String v = values[i];
            this.editor.creatorUpdateLayer(sel, l -> {
                Map<String, String> m = new java.util.HashMap<>(l.props());
                m.put("font", v);
                return l.withProps(m);
            });
        };
        chip(g, mx, my, bx, y, arrow, "◂", false, () -> step.accept(-1)).tooltip = "Font: previous built-in font";
        Hit name = chip(g, mx, my, bx + arrow + 2, y, nameW, ellipsize(shown, nameW - 8), at < 0 && HologramFonts.isCustom(fk),
                () -> step.accept(1));
        name.tooltip = "Font now: " + shown + ". Click or scroll for the next built-in font; All fonts has Google and PC fonts";
        name.wheel = d -> step.accept(d > 0 ? -1 : 1);
        noteFit("dock font name", bx + arrow + 2 + (nameW - this.font.width(ellipsize(shown, nameW - 8))) / 2,
                bx + arrow + 2 + (nameW + this.font.width(ellipsize(shown, nameW - 8))) / 2, bx + arrow + 2, bx + arrow + 2 + nameW);
        chip(g, mx, my, bx + arrow + 2 + nameW + 2, y, arrow, "▸", false, () -> step.accept(1)).tooltip = "Font: next built-in font";
        chip(g, mx, my, x + w - allW, y, allW, ellipsize("All fonts…", allW - 8), this.simpleFonts, () -> toggleSide(false)).tooltip =
                "More fonts (on/off): Google Fonts, fonts on this PC, font files";
        return y + ROW + 1;
    }

    private void moreFontsChip(GuiGraphics g, int mx, int my, HologramLayer layer, int x, int y, int w) {
        String fk = layer.props().getOrDefault("font", "sans");
        boolean custom = HologramFonts.isCustom(fk);
        String label = custom ? ellipsize(HologramFonts.displayName(fk), w - 8) : "More…";
        chip(g, mx, my, x, y, w, label, custom || this.simpleFonts, () -> toggleSide(false)).tooltip =
                "More fonts (on/off): Google Fonts, fonts on this PC, font files" + (custom ? ". Now: " + HologramFonts.displayName(fk) : "");
    }

    /** The looks or fonts panel, in the slot the All settings drawer uses (right side), so the sign stays in view. */
    private void sidePanel(GuiGraphics g, int mx, int my) {
        HologramLayer layer = selectedLayer();
        int sel = this.editor.creatorSelectedLayer();
        int x = this.rightX, w = this.rightW, top = this.panelTop, h = this.panelBottom - this.panelTop;
        panel(g, x, top, w, h);
        String title = this.simpleLooks ? "STYLES" : "FONTS";
        g.drawString(this.font, title, x + 8, top + 6, MUTED, false);
        String hint = "Esc closes";
        if (this.font.width(title) + this.font.width(hint) + 40 < w)
            g.drawString(this.font, hint, x + w - 26 - this.font.width(hint), top + 6, FAINT, false);
        iconButton(g, mx, my, x + w - 20, top + 3, 14, 13, "✕", true, "Close (Esc)", this::closeSide);
        if (this.simpleLooks)
            sideLooks(g, mx, my, layer, sel, x, top + 20, w, top + h - 4);
        else
            sideFonts(g, mx, my, layer, sel, x, top + 20, w, top + h - 4);
    }

    /** The font names in the open tab, for the search box's suggestions. */
    private static List<String> fontNames() {
        if (fontTab == 0) {
            List<HologramFonts.Catalog> cat = HologramFonts.catalog();
            return cat == null ? List.of() : cat.stream().map(HologramFonts.Catalog::family).toList();
        }
        if (fontTab == 1)
            return HologramFonts.systemFamilies();
        return java.util.stream.Stream.concat(HologramFonts.favourites().stream(), HologramFonts.recent().stream())
                .map(HologramFonts::displayName).toList();
    }

    /** The styles whose name contains the search text (case-insensitive); all of them while it is blank. */
    private List<String> filteredLooks() {
        List<String> all = HologramText.presets();
        String q = this.lookSearch.getValue().trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty())
            return all;
        List<String> out = new ArrayList<>();
        for (String name : all)
            if (name.toLowerCase(Locale.ROOT).contains(q))
                out.add(name);
        return out;
    }

    /** Dev checks: types into the styles search box. */
    public void devLookSearch(String text) {
        this.lookSearch.setValue(text);
    }

    /** Dev checks: the style names the panel shows right now (search applied). */
    public List<String> devLookNames() {
        return filteredLooks();
    }

    private void sideLooks(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w, int bottom) {
        int ix = x + 7, iw = w - 14;
        g.fill(ix, y, ix + iw, y + 15, WELL);
        outline(g, ix, y, iw, 15, this.lookSearch.isFocused() ? ACCENT : hair(0x50));
        this.lookSearch.setX(ix + 4);
        this.lookSearch.setY(y + 4);
        this.lookSearch.setWidth(iw - 8);
        this.lookSearchShown = true;
        hit(ix, y, iw, 15).tooltip = "Search styles: type part of a name";
        y += 19;
        int n = filteredLooks().size();
        int cols = Math.max(2, (w - 14) / 66);
        int total = ((n + cols - 1) / cols) * 32 + 3;
        int max = Math.max(0, total - (bottom - y));
        this.sideScroll = Mth.clamp(this.sideScroll, 0, max);
        if (max > 0) {
            Hit scroller = hit(x, y, w, bottom - y);
            scroller.noUndo = true;
            scroller.wheel = d -> this.sideScroll = Mth.clamp(this.sideScroll - (int) (d * 32), 0, max);
        }
        g.enableScissor(x + 1, y, x + w - 1, bottom);
        this.hitClipTop = y;
        this.hitClipBottom = bottom;
        lookTiles(g, mx, my, layer, sel, x + 7, y - this.sideScroll, w - 12, layer.props().getOrDefault("pre", ""), cols);
        g.disableScissor();
        this.hitClipTop = Integer.MIN_VALUE;
        this.hitClipBottom = Integer.MAX_VALUE;
        scrollBar(g, x + w - 4, y, bottom - y, this.sideScroll, max, total);
    }

    private void scrollBar(GuiGraphics g, int x, int y, int h, int scroll, int max, int total) {
        if (max <= 0)
            return;
        int bh = Math.max(12, h * h / Math.max(1, total));
        int by = y + (int) ((long) (h - bh) * scroll / max);
        g.fill(x, by, x + 2, by + bh, hair(0x60));
    }

    private static final String[] FONT_TABS = { "Google", "This PC", "Files", "★ Mine" };

    private void sideFonts(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w, int bottom) {
        int ix = x + 7, iw = w - 14;
        for (int i = 0; i < FONT_TABS.length; i++) {
            int t = i;
            int px = ix + i * iw / FONT_TABS.length, pw = ix + (i + 1) * iw / FONT_TABS.length - px - 2;
            chip(g, mx, my, px, y, pw, FONT_TABS[i], fontTab == i, () -> {
                fontTab = t;
                this.sideScroll = 0;
            }).tooltip = "Font source: " + (i == 3 ? "Mine (favourites and recent)" : FONT_TABS[i]);
        }
        y += ROW + 3;
        // search
        g.fill(ix, y, ix + iw, y + 15, WELL);
        outline(g, ix, y, iw, 15, this.fontSearch.isFocused() ? ACCENT : hair(0x50));
        this.fontSearch.setX(ix + 4);
        this.fontSearch.setY(y + 4);
        this.fontSearch.setWidth(iw - 8);
        this.fontSearchShown = true;
        hit(ix, y, iw, 15).tooltip = "Search fonts: type part of a name";
        y += 19;

        String q = this.fontSearch.getValue().trim();
        String cur = layer.props().getOrDefault("font", "sans");
        List<String[]> rows; // {key, shown name, fallback built-in font, tooltip}
        String note = null;
        if (fontTab == 0) {
            List<HologramFonts.Catalog> cat = HologramFonts.catalog();
            if (cat == null) {
                String err = HologramFonts.catalogError();
                note = err.isEmpty() ? "Loading the Google Fonts list…" : "No list: " + err;
                if (!err.isEmpty()) {
                    button(g, mx, my, ix, y + 11, 60, 15, "Retry", false, true, HologramFonts::retryCatalog).tooltip =
                            "Try loading the Google Fonts list again";
                }
            }
            rows = fontRows(0, q, cat == null ? 0 : cat.size(), () -> {
                List<String[]> out = new ArrayList<>();
                String lq = q.toLowerCase(Locale.ROOT);
                boolean exact = false;
                if (cat != null)
                    for (HologramFonts.Catalog c : cat) {
                        if (!lq.isEmpty() && !c.family().toLowerCase(Locale.ROOT).contains(lq))
                            continue;
                        exact |= c.family().equalsIgnoreCase(q);
                        out.add(new String[] { "g:" + c.family(), c.family(), fallbackFor(c.category()),
                                c.family() + " (" + c.category().toLowerCase(Locale.ROOT) + ", Google Fonts)" });
                    }
                if (!q.isEmpty() && !exact && HologramFonts.validFamily(q))
                    out.add(0, new String[] { "g:" + q, "Use \"" + q + "\"", null,
                            "Use the Google font named exactly \"" + q + "\" (capitals matter)" });
                return out;
            });
        } else if (fontTab == 1) {
            note = "Others see a stand-in unless they have it too";
            List<String> fams = HologramFonts.systemFamilies();
            rows = fontRows(1, q, fams.size(), () -> filtered(fams, q, "sys:", "installed on this PC"));
        } else if (fontTab == 3) {
            List<String> favs = HologramFonts.favourites(), rec = HologramFonts.recent();
            rows = fontRows(3, q, favs.hashCode() * 31 + rec.hashCode(), () -> {
                List<String[]> out = new ArrayList<>();
                String lq = q.toLowerCase(Locale.ROOT);
                List<String> keys = new ArrayList<>(favs);
                for (String k : rec)
                    if (!keys.contains(k))
                        keys.add(k);
                for (String k : keys) {
                    String name = HologramFonts.displayName(k);
                    if (!lq.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(lq))
                        continue;
                    String where = k.startsWith("g:") ? "Google Fonts" : k.startsWith("sys:") ? "this PC" : "font file";
                    out.add(new String[] { k, name, mineFallback(k),
                            name + " (" + (favs.contains(k) ? "favourite" : "recent") + ", " + where + ")" });
                }
                return out;
            });
            if (rows.isEmpty())
                note = q.isEmpty() ? "Right-click a font to star it" : "No match";
        } else {
            List<String> files = HologramFonts.fileFonts();
            int bw = (iw - 4) / 2;
            button(g, mx, my, ix, y, bw, 15, "Open folder", false, true, () -> {
                java.nio.file.Path dir = HologramFonts.ensureFileDir();
                net.minecraft.Util.getPlatform().openFile(dir.toFile());
            }).tooltip = "Open config/foxstweaks/fonts: drop .ttf or .otf files there (Name-Bold.ttf = its bold)";
            button(g, mx, my, ix + bw + 4, y, iw - bw - 4, 15, "Rescan", false, true, () -> {
                HologramFonts.rescan();
                this.fontRowsKey = "";
            }).tooltip = "Look for new font files";
            y += 19;
            note = files.isEmpty() ? "No font files yet" : "Others see a stand-in unless they have the file";
            rows = fontRows(2, q, files.size(), () -> filtered(files, q, "file:", "font file in config/foxstweaks/fonts"));
        }
        if (note != null) {
            g.drawString(this.font, ellipsize(note, iw), ix, y, FAINT, false);
            y += note.startsWith("No list") ? 30 : 11;
        }

        int rh = 13;
        int total = rows.size() * rh;
        int max = Math.max(0, total - (bottom - y));
        this.sideScroll = Mth.clamp(this.sideScroll, 0, max);
        if (max > 0) {
            Hit scroller = hit(x, y, w, bottom - y);
            scroller.noUndo = true;
            scroller.wheel = d -> this.sideScroll = Mth.clamp(this.sideScroll - (int) (d * rh * 3), 0, max);
        }
        g.enableScissor(x + 1, y, x + w - 1, bottom);
        this.hitClipTop = y;
        this.hitClipBottom = bottom;
        int first = Math.max(0, this.sideScroll / rh), last = Math.min(rows.size(), (this.sideScroll + bottom - y) / rh + 1);
        for (int i = first; i < last; i++) {
            String[] r = rows.get(i);
            int ry = y + i * rh - this.sideScroll;
            boolean on = r[0].equals(cur);
            boolean hover = mx >= ix && mx < ix + iw && my >= ry && my < ry + rh && my >= y && my < bottom;
            if (on)
                g.fill(ix, ry, ix + iw, ry + rh - 1, ACCENT_BG);
            else if (hover)
                g.fill(ix, ry, ix + iw, ry + rh - 1, hair(0x18));
            String mark = "";
            int markCol = FAINT;
            if (r[0].startsWith("g:")) {
                String st = HologramFonts.status(r[0]);
                if (st.equals("loading")) {
                    mark = "…";
                    markCol = GOLD;
                } else if (st.startsWith("failed")) {
                    mark = "!";
                    markCol = DANGER_SOFT;
                } else if (!st.equals("ok") && !HologramFonts.googleCached(HologramFonts.displayName(r[0]))) {
                    mark = "↓";
                }
            }
            boolean fav = HologramFonts.isFavourite(r[0]);
            int mw = mark.isEmpty() ? 0 : this.font.width(mark) + 4;
            int sw = fav ? this.font.width("★") + 4 : 0;
            int nameW = iw - 6 - mw - sw;
            int col = on || hover ? TEXT : MUTED;
            HologramFonts.NameTex pic = r[2] == null && r[1].startsWith("Use \"") ? null : HologramFonts.nameTexture(r[0]);
            if (pic != null) {
                // the name written in its own font, 11 GUI px tall, cut at the row's end
                int dh = 11, dw = Math.min(nameW, pic.w() * dh / pic.h());
                int uw = dw * pic.h() / dh;
                RenderSystem.enableBlend();
                g.setColor((col >> 16 & 255) / 255.0F, (col >> 8 & 255) / 255.0F, (col & 255) / 255.0F, 1.0F);
                g.blit(pic.id(), ix + 2, ry + 1, dw, dh, 0.0F, 0.0F, uw, pic.h(), pic.w(), pic.h());
                g.setColor(1.0F, 1.0F, 1.0F, 1.0F);
                RenderSystem.disableBlend();
            } else {
                g.drawString(this.font, ellipsize(r[1], nameW), ix + 3, ry + 2, col, false);
            }
            if (!mark.isEmpty())
                g.drawString(this.font, mark, ix + iw - 3 - sw - this.font.width(mark), ry + 2, markCol, false);
            if (fav)
                g.drawString(this.font, "★", ix + iw - 3 - this.font.width("★"), ry + 2, GOLD, false);
            Hit hh = hit(ix, ry, iw, rh);
            String st = r[0].startsWith("g:") ? HologramFonts.status(r[0]) : "";
            hh.tooltip = "Font: " + r[3] + (st.startsWith("failed") ? ". " + st : mark.equals("↓") ? ". Downloads once, then works offline" : "")
                    + (fav ? ". Right-click: unstar" : ". Right-click: star");
            String key = r[0], fb = r[2];
            hh.click = () -> pickFont(sel, key, fb);
            hh.rightClick = () -> {
                HologramFonts.toggleFavourite(key);
                if (fontTab == 3)
                    this.fontRowsKey = "";
            };
        }
        g.disableScissor();
        this.hitClipTop = Integer.MIN_VALUE;
        this.hitClipBottom = Integer.MAX_VALUE;
        scrollBar(g, x + w - 4, y, bottom - y, this.sideScroll, max, total);
        if (rows.isEmpty() && note == null)
            g.drawString(this.font, "Nothing matches", ix, y + 2, FAINT, false);
    }

    private List<String[]> fontRows(int tab, String q, int size, java.util.function.Supplier<List<String[]>> build) {
        String key = tab + "\u0001" + q + "\u0001" + size;
        if (!key.equals(this.fontRowsKey)) {
            this.fontRowsCache = build.get();
            this.fontRowsKey = key;
        }
        return this.fontRowsCache;
    }

    private static List<String[]> filtered(List<String> names, String q, String prefix, String where) {
        List<String[]> out = new ArrayList<>();
        String lq = q.toLowerCase(Locale.ROOT);
        for (String n : names)
            if (lq.isEmpty() || n.toLowerCase(Locale.ROOT).contains(lq))
                out.add(new String[] { prefix + n, n, null, n + " (" + where + ")" });
        return out;
    }

    /** The built-in font drawn while a Google font downloads (or if it never arrives), by Google's category. */
    private static String fallbackFor(String category) {
        String c = category.toLowerCase(Locale.ROOT);
        if (c.contains("sans"))
            return "sans";
        if (c.contains("serif"))
            return "serif";
        if (c.contains("mono"))
            return "mono";
        if (c.contains("hand"))
            return "script";
        return "block"; // display
    }

    private void pickFont(int sel, String key, @Nullable String fallback) {
        HologramLayer layer = selectedLayer();
        if (layer == null || key.equals(layer.props().get("font")))
            return;
        String old = layer.props().getOrDefault("font", "sans");
        String fb = fallback != null ? fallback : HologramFonts.isCustom(old) ? layer.props().getOrDefault("fontf", "sans") : old;
        this.editor.creatorPushUndo();
        this.editor.creatorUpdateLayer(sel, l -> {
            Map<String, String> m = new java.util.HashMap<>(l.props());
            m.put("font", key);
            m.put("fontf", fb.equals("mc") ? "sans" : fb);
            return l.withProps(m);
        });
        HologramFonts.noteUsed(key);
    }

    /** Fallback built-in for a favourite/recent Google font, from the catalogue when it is loaded. */
    @Nullable
    private static String mineFallback(String key) {
        if (!key.startsWith("g:"))
            return null;
        List<HologramFonts.Catalog> cat = HologramFonts.catalog();
        if (cat != null)
            for (HologramFonts.Catalog c : cat)
                if (("g:" + c.family()).equals(key))
                    return fallbackFor(c.category());
        return null;
    }

    private static final String[] PICTURE_FITS = { "cover", "contain", "stretch", "tile" };

    /** Board tab: a picture from this world's library behind the text (the board colour still shows round it). */
    private int pictureRows(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        textHeading(g, "PICTURE", x, y);
        y += 11;
        String img = layer.props().getOrDefault("bgimg", "");
        boolean has = !img.isEmpty();
        int bw = has ? (w - 4) * 2 / 3 : w;
        button(g, mx, my, x, y, bw, 15, has ? "Change picture…" : "Choose picture…", false, true, () -> {
            HologramAssetScreen pick = new HologramAssetScreen(this.editor, this, null).chooser(hash -> {
                this.editor.creatorPushUndo();
                this.editor.creatorUpdateLayer(sel, l -> {
                    Map<String, String> m = new java.util.HashMap<>(l.props());
                    m.put("bgimg", hash);
                    return l.withProps(m);
                });
            });
            this.minecraft.setScreen(pick);
        }).tooltip = "Background picture: pick one from this world's library or upload a PNG, JPEG or GIF (first frame)";
        if (has) {
            button(g, mx, my, x + bw + 4, y, w - bw - 4, 15, "Remove", false, true, () -> {
                this.editor.creatorPushUndo();
                this.editor.creatorUpdateLayer(sel, l -> {
                    Map<String, String> m = new java.util.HashMap<>(l.props());
                    m.remove("bgimg");
                    return l.withProps(m);
                });
            }).tooltip = "Remove the background picture";
        }
        y += 18;
        if (has) {
            y = seg(g, mx, my, layer, sel, x, y, w, "Fit", "bgfit", "cover", PICTURE_FITS,
                    new String[] { "Cover", "Contain", "Stretch", "Tile" }, 4, "How the picture fills the board");
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Opacity", "bgia", 1.0F, 0.0F, 1.0F, 0.05F, "Picture opacity.");
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Darken", "bgdim", 0.0F, 0.0F, 0.9F, 0.05F,
                    "Darkens the picture so the text reads on top of it.");
        }
        return y;
    }

    // ---------------------------------------------------------------- left: layers + looks


    // ---------------------------------------------------------------- right: inspector

    private void renderRight(GuiGraphics g, int mx, int my) {
        int x = this.rightX;
        int w = this.rightW;
        int top = this.panelTop;
        int bottom = this.panelBottom;
        panel(g, x, top, w, bottom - top);

        // header
        List<HologramLayer> layers = this.editor.creatorLayers();
        int sel = this.editor.creatorSelectedLayer();
        HologramLayer layer = sel >= 0 && sel < layers.size() ? layers.get(sel) : null;
        boolean root = this.editor.creatorRootSelected();
        HologramGroup group = root ? null : selectedGroup();
        String title = root ? "Whole hologram" : group != null ? "Group: " + group.name() : layer == null ? "No part" : layer.shortName();
        // This panel is the "All settings" drawer: Done/Cancel live in the top bar.
        g.drawString(this.font, this.font.plainSubstrByWidth(title, w - 30), x + 8, top + 6, TEXT, false);
        chip(g, mx, my, x + w - 20, top + 3, 14, "✕", false, () -> simpleDrawer = false).tooltip = "Close all settings";
        int footY = bottom - 2;
        int clipTop = top + 18;
        g.fill(x + 1, clipTop - 2, x + w - 1, clipTop - 1, PANEL_BORDER);
        int clipBottom = footY - 4;
        String timeline = this.editor.creatorTimelineSummary();
        if (timeline != null) {
            clipBottom -= 11;
            {
                // The simple editor has its own timeline strip: the note opens it.
                // Whole wordings only: the hint goes first, then the summary, so nothing ends mid-word.
                // While the strip is open the note closes it (it used to keep saying "open" and do nothing new).
                String act = this.tlOpen ? " · close ▾" : " · open ▸";
                String label = "◆ Timeline " + (this.tlOpen ? "▾" : "▸");
                for (String variant : new String[] { "◆ Timeline " + timeline + act, "◆ Timeline " + timeline,
                        label }) {
                    if (this.font.width(variant) <= w - 16) {
                        label = variant;
                        break;
                    }
                }
                g.drawString(this.font, label, x + 8, footY - 12, AMBER_D, false);
                Hit open = hit(x + 8, footY - 13, w - 16, 10);
                open.tooltip = "Timeline: keyframes are edited in the Timeline strip (◆ Timeline under the parts list). Click to "
                        + (this.tlOpen ? "close" : "open") + " it.";
                open.click = () -> tlSetOpen(!this.tlOpen);
            }
        }
        this.hexVisible = false;
        if (layer == null && !root && group == null) {
            this.rightContentH = 0;
            return;
        }
        // The root has no FX of its own; reading creatorEffects for it would also switch the target to a layer.
        List<HologramEffect> effects = root ? List.of() : this.editor.creatorEffects();
        // A screen effect only takes its own settings (in PART), so it has nothing to put under LOOK.
        List<Tab> tabs = tabsFor(root, group, layer);
        Tab tab = tabs.contains(partTab) ? partTab : tabs.getFirst();
        boolean flat = flatDrawer;
        if (flat)
            this.railFits = true;
        int bodyX = x, bodyW = w;
        if (!flat) {
            // The rail is the drawer's right-hand column, flush with the screen edge, where the folded rail stands too.
            bodyW = w - RAIL_W;
            drawRail(g, mx, my, x + bodyW - 1, clipTop, clipBottom, tabs, tab, true, group, layer, effects);
            g.fill(x + bodyW - 1, clipTop - 1, x + bodyW, clipBottom, PANEL_BORDER);
        }
        // Pinned over the scrolling rows: an EditBox is a widget, which the scissor below would not clip.
        if ((flat || tab == Tab.PART) && !root && group == null && layer.kind() == HologramLayer.Kind.TEXT) {
            textField(g, mx, my, layer, sel, bodyX + 8, clipTop + 1, bodyW - 16);
            clipTop += 20;
        }
        int viewH = clipBottom - clipTop;
        int maxScroll = Math.max(0, this.rightContentH - viewH);
        this.rightScroll = Mth.clamp(this.rightScroll, 0, maxScroll);
        Hit scroller = hit(x, clipTop, bodyW, viewH);
        scroller.wheel = d -> this.rightScroll = Mth.clamp(this.rightScroll - (int) (d * 20), 0,
                Math.max(0, this.rightContentH - viewH));

        g.enableScissor(bodyX + 1, clipTop, x + bodyW - (flat ? 1 : 2), clipBottom);
        this.hitClipTop = clipTop;
        this.hitClipBottom = clipBottom;
        int startY = clipTop + 2 - this.rightScroll;
        int y = startY;
        int cx = bodyX + 8;
        int cw = bodyW - 16 - (maxScroll > 0 ? 4 : 0);

        // Which items are being edited matters on every tab. (A group draws its banner here too.)
        if (!root && this.editor.creatorSelectionCount() > 1) {
            drawMultiBanner(g, mx, my, cx, y + (group != null ? 1 : 0), cw, "drawer banner", false);
            y += 13 + kindRowHeight(cw);
        }
        if (root)
            y = renderRootPage(g, mx, my, cx, y, cw);
        for (Tab t : tabs) {
            if (!flat && t != tab)
                continue;
            if (group != null)
                y = renderGroupTab(g, mx, my, t, group, effects, cx, y, cw, clipTop, clipBottom);
            else
                y = renderPartTab(g, mx, my, t, layer, sel, effects, cx, y, cw, clipTop, clipBottom);
        }
        g.disableScissor();
        this.hitClipTop = Integer.MIN_VALUE;
        this.hitClipBottom = Integer.MAX_VALUE;

        this.rightContentH = y - startY + 4;
        if (maxScroll > 0)
            scrollbar(g, x + bodyW - 5, clipTop, viewH, this.rightScroll, maxScroll);
    }

    private static List<Tab> tabsFor(boolean root, @Nullable HologramGroup group, @Nullable HologramLayer layer) {
        return root ? List.of(Tab.WHOLE)
                : group == null && layer != null && layer.kind().screenEffect() ? List.of(Tab.PART, Tab.POSE, Tab.MOVE)
                : List.of(Tab.PART, Tab.POSE, Tab.LOOK, Tab.MOVE);
    }

    /** The drawer folded away: just its tab rail on the right edge, dots included. A click opens that tab. */
    private void renderRailOnly(GuiGraphics g, int mx, int my) {
        boolean root = this.editor.creatorRootSelected();
        HologramGroup group = root ? null : selectedGroup();
        HologramLayer layer = selectedLayer();
        List<Tab> tabs = tabsFor(root, group, layer);
        List<HologramEffect> effects = root ? List.of() : this.editor.creatorEffects();
        int h = tabs.size() * RAIL_H + 2;
        this.railBottom = this.panelTop + h;
        panel(g, this.rightX, this.panelTop, RAIL_W, h);
        drawRail(g, mx, my, this.rightX, this.panelTop + 1, this.panelTop + h - 1, tabs, null, false, group, layer, effects);
    }

    /** Icon-over-label buttons down the drawer's right edge; a dot marks a tab with something switched on. */
    private void drawRail(GuiGraphics g, int mx, int my, int x, int y, int bottom, List<Tab> tabs, @Nullable Tab current, boolean open,
                          @Nullable HologramGroup group, @Nullable HologramLayer layer, List<HologramEffect> effects) {
        // The timeline strip on a small window leaves little height: the buttons close up, then drop their labels.
        int h = Math.min(RAIL_H, (bottom - y) / tabs.size());
        boolean labels = h >= 19;
        int iconY = h >= RAIL_H ? 4 : labels ? 1 : Math.max(0, (h - 9) / 2);
        this.railFits = y + h * tabs.size() <= bottom && h >= 9;
        for (Tab t : tabs) {
            boolean on = t == current;
            boolean hover = mx >= x + 1 && mx < x + RAIL_W && my >= y && my < y + h;
            String label = t == Tab.PART && group != null ? "Group" : t.label;
            if (on || hover)
                g.fill(x + 1, y, x + RAIL_W, y + h, on ? ACCENT_BG : SURFACE_HOT);
            if (on)
                g.fill(x + 1, y, x + 3, y + h, ACCENT);
            int ix = x + (RAIL_W - 9) / 2 + 1;
            for (int row = 0; row < t.icon.length; row++)
                for (int col = 0; col < t.icon[row].length(); col++)
                    if (t.icon[row].charAt(col) == '#')
                        g.fill(ix + col, y + iconY + row, ix + col + 1, y + iconY + row + 1, on ? ACCENT : TEXT);
            if (labels)
                g.drawString(this.font, label, x + (RAIL_W - this.font.width(label)) / 2 + 1, y + (h >= RAIL_H ? 16 : 11), on ? TEXT : MUTED, false);
            boolean busy = tabBusy(t, group, layer, effects);
            if (busy)
                g.fill(x + RAIL_W - 7, y + iconY, x + RAIL_W - 4, y + iconY + 3, ACCENT);
            Hit button = hit(x + 1, y, RAIL_W - 1, h);
            button.click = () -> {
                if (open && t == current) {
                    simpleDrawer = false; // the open tab folds the drawer back to this rail
                    return;
                }
                if (t != Tab.WHOLE)
                    partTab = t;
                simpleDrawer = true;
                this.rightScroll = 0;
            };
            button.noUndo = true;
            button.tooltip = "Settings tab: " + label + " (" + t.holds + ")" + (busy ? ". Something here is on" : "")
                    + (!open ? ". Click to open all settings" : t == current ? ". Click again to fold them" : "");
            y += h;
        }
    }

    private boolean tabBusy(Tab t, @Nullable HologramGroup group, @Nullable HologramLayer layer,
                            List<HologramEffect> effects) {
        if (t == Tab.WHOLE) {
            var path = this.editor.creatorPath();
            return this.editor.creatorAttach() != null || path != null && !path.points().isEmpty()
                    || !this.editor.audioTargetMods().isEmpty();
        }
        return switch (t) {
            case POSE -> group != null
                    ? !group.repeat().isNone() || group.stretchX() != 1.0F || group.stretchY() != 1.0F || group.stretchZ() != 1.0F
                    : !layer.repeat().isNone() || layer.crop().isActiveFor(layer.kind())
                            || layer.stretchX() != 1.0F || layer.stretchY() != 1.0F || layer.stretchZ() != 1.0F;
            case LOOK -> effects.stream().anyMatch(e -> e.type().isFx()) || group == null
                    && dev.watdafawx.foxstweaks.hologram.HologramLight.mode(layer) != dev.watdafawx.foxstweaks.hologram.HologramLight.Mode.OFF
                    && layer.kind() != HologramLayer.Kind.LIGHT;
            case MOVE -> effects.stream().anyMatch(e -> e.type().isMotion() || e.type().isEntityAnim())
                    || !this.editor.audioTargetMods().isEmpty() || HologramAudioMod.count(effects) > 0;
            default -> false;
        };
    }

    private int renderStackSection(GuiGraphics g, int mx, int my, List<HologramEffect> effects, int x, int y, int w,
                                   int clipTop, int clipBottom) {
        y = section(g, mx, my, Section.STACK, "STACK  " + stackCount(effects) + "/" + HologramSpec.MAX_EFFECTS, x, y, w);
        return collapsed.contains(Section.STACK) ? y : renderStack(g, mx, my, effects, x, y, w, clipTop, clipBottom);
    }

    /** The whole hologram on one page: placement, attach, path, music, reveal and bounds. It is short, so it has no tabs. */
    private int renderRootPage(GuiGraphics g, int mx, int my, int x, int y, int w) {
        y = renderRoot(g, mx, my, x, y, w);
        var attach = this.editor.creatorAttach();
        y = section(g, mx, my, Section.ATTACH, attach == null ? "ATTACH" : "ATTACH  \u25cf on", x, y, w);
        if (!collapsed.contains(Section.ATTACH))
            y = renderAttach(g, mx, my, x, y, w);
        var path = this.editor.creatorPath();
        int points = path == null ? 0 : path.points().size();
        y = section(g, mx, my, Section.PATH, points == 0 ? "PATH" : "PATH  " + points + " pts", x, y, w);
        if (!collapsed.contains(Section.PATH))
            y = renderPath(g, mx, my, x, y, w);
        y = section(g, mx, my, Section.MUSIC, musicTitle(), x, y, w);
        if (!collapsed.contains(Section.MUSIC))
            y = renderMusic(g, mx, my, x, y, w);
        y = section(g, mx, my, Section.REVEAL, "REVEAL", x, y, w);
        if (!collapsed.contains(Section.REVEAL))
            y = renderReveal(g, mx, my, x, y, w);
        y = section(g, mx, my, Section.BOUNDS, "BOUNDS", x, y, w);
        if (!collapsed.contains(Section.BOUNDS))
            y = renderBounds(g, mx, my, x, y, w);
        return y;
    }

    private int renderPartTab(GuiGraphics g, int mx, int my, Tab tab, HologramLayer layer, int sel, List<HologramEffect> effects,
                              int x, int y, int w, int clipTop, int clipBottom) {
        switch (tab) {
            case PART -> {
                y = section(g, mx, my, Section.SHAPE, shapeTitle(layer), x, y, w);
                if (!collapsed.contains(Section.SHAPE))
                    y = renderShape(g, mx, my, layer, sel, x, y, w, clipTop, clipBottom);
                y = renderPartToggles(g, mx, my, layer, sel, x, y + 4, w);
            }
            case POSE -> {
                y = section(g, mx, my, Section.SIZE, "SIZE & STRETCH", x, y, w);
                if (!collapsed.contains(Section.SIZE))
                    y = renderPartSize(g, mx, my, layer, sel, x, y, w);
                y = section(g, mx, my, Section.PLACE, "PLACE", x, y, w);
                if (!collapsed.contains(Section.PLACE))
                    y = renderPlace(g, mx, my, x, y, w);
                if (HologramCrop.supports(layer.kind())) {
                    y = section(g, mx, my, Section.CROP, "CROP" + (layer.crop().isActiveFor(layer.kind()) ? "  ● on" : ""), x, y, w);
                    if (!collapsed.contains(Section.CROP))
                        y = renderCrop(g, mx, my, layer, sel, x, y, w);
                }
                y = section(g, mx, my, Section.REPEAT, "REPEAT" + (layer.repeat().isNone() ? "" : "  ×" + layer.repeat().count()), x, y, w);
                if (!collapsed.contains(Section.REPEAT))
                    y = renderRepeat(g, mx, my, x, y, w, layer.repeat(), "part", r -> this.editor.creatorUpdateLayerOnly(sel, l -> l.withRepeat(r)));
            }
            case LOOK -> {
                // A game particle is drawn by the game's own particle engine, and a screen effect is a shader over the
                // frame that only takes its own settings: tints, looks and look effects never reach either.
                if (layer.kind() != HologramLayer.Kind.PARTICLE && !layer.kind().screenEffect()) {
                    y = section(g, mx, my, Section.LOOKS, "LOOKS", x, y, w);
                    if (!collapsed.contains(Section.LOOKS))
                        y = renderLooks(g, mx, my, x, y, w);
                    y = section(g, mx, my, Section.COLOUR, "COLOUR", x, y, w);
                    if (!collapsed.contains(Section.COLOUR))
                        y = renderColour(g, mx, my, effects, x, y, w);
                    y = section(g, mx, my, Section.FX, "EFFECTS", x, y, w);
                    if (!collapsed.contains(Section.FX))
                        y = renderTiles(g, mx, my, effects, FX_TILES, x, y, w, 4, true);
                    // The tiles' settings live in the stack. The flat column has it once, further down.
                    if (!flatDrawer)
                        y = renderStackSection(g, mx, my, effects, x, y, w, clipTop, clipBottom);
                }
                if (layer.kind() != HologramLayer.Kind.LIGHT && !layer.kind().screenEffect()) {
                    y = section(g, mx, my, Section.LIGHT, lightTitle(layer), x, y, w);
                    if (!collapsed.contains(Section.LIGHT))
                        y = renderLightRows(g, mx, my, layer, sel, x, y, w);
                }
            }
            case MOVE -> {
                y = section(g, mx, my, Section.MOTION, motionTitle(effects), x, y, w);
                if (!collapsed.contains(Section.MOTION)) {
                    y = renderMotionPresets(g, mx, my, effects, x, y, w);
                    y = renderTiles(g, mx, my, effects, MOTION_TILES, x, y, w, 5, false);
                    if (layer.kind() == HologramLayer.Kind.ENTITY)
                        y = renderTiles(g, mx, my, effects, HologramEntityLife.offered(layer.id()).toArray(HologramEffect.Type[]::new), x, y, w, 5, false);
                    if (this.editor.creatorHasLegacyMotion()) {
                        chip(g, mx, my, x, y, w, "Convert old spin/hover", false, () -> {
                            if (this.editor.creatorConvertLegacyMotion())
                                toast("Spin and hover are effects now");
                            else
                                toast("Stack is full (" + HologramSpec.MAX_EFFECTS + ")");
                        }).tooltip = "Convert old spin/hover: this part still has the old single Spin or Hover; turn it into Spin/Bob effects "
                                + "in the stack so they can be timed, triggered and made to follow music.";
                        y += ROW + 2;
                    }
                }
                y = renderStackSection(g, mx, my, effects, x, y, w, clipTop, clipBottom);
                y = section(g, mx, my, Section.MUSIC, musicTitle(), x, y, w);
                if (!collapsed.contains(Section.MUSIC))
                    y = renderMusic(g, mx, my, x, y, w);
            }
            default -> {
            }
        }
        return y;
    }

    /**
     * A selected group's tabs: glow and visibility; PLACE, size, stretch and repeat; then the same colour, effect,
     * motion, stack and music sections a part has. Effects go through creatorEffects, which keeps a group target.
     */
    private int renderGroupTab(GuiGraphics g, int mx, int my, Tab tab, HologramGroup group, List<HologramEffect> effects,
                               int x, int y, int w, int clipTop, int clipBottom) {
        String gid = group.id();
        switch (tab) {
            case PART -> {
                int count = 0;
                for (HologramLayer l : this.editor.creatorLayers())
                    if (gid.equals(l.groupId()))
                        count++;
                String cap = count == 1 ? "1 part: moves, turns and glows with the group"
                        : count + " parts move, turn and glow together";
                if (this.editor.creatorSelectionCount() <= 1) {
                    g.drawString(this.font, ellipsize(cap, w), x, y + 2, FAINT, false);
                    y += 13;
                }
                int hw = (w - 4) / 2;
                chip(g, mx, my, x, y, hw, "Glow" + mix(HologramScreen.Mixed.GLOW), group.fullbright(), () -> {
                    this.editor.creatorPushUndo();
                    this.editor.creatorUpdateGroup(gid, gr -> gr.withFullbright(!gr.fullbright()));
                }).tooltip = "Group glow (on/off): full brightness for every part in it" + mixTip(HologramScreen.Mixed.GLOW);
                chip(g, mx, my, x + hw + 4, y, w - hw - 4, (group.visible() ? "Visible" : "Hidden") + mix(HologramScreen.Mixed.VISIBLE), group.visible(), () -> {
                    if (this.tlOpen) {
                        tlKeyVisibleGroup(gid);
                        return;
                    }
                    this.editor.creatorToggleGroupVisibleAll(gid);
                }).tooltip = "Group visible (" + (group.visible() ? "on" : "off") + "): hide or show every part in it" + mixTip(HologramScreen.Mixed.VISIBLE);
                y += ROW + 4;
            }
            case POSE -> {
                g.fill(x, y + 1, x + w, y + 2, hair(0x14));
                g.drawString(this.font, "PLACE", x, y + 5, MUTED, false);
                y += 16;
                y = renderPlace(g, mx, my, x, y, w);
                float s = this.editor.creatorTargetScale();
                y = slider(g, mx, my, x, y, w, "Size", String.format(Locale.ROOT, "%.2f×", s) + mix(HologramScreen.Mixed.SCALE), sizeToT(s, HologramSpec.MIN_GROUP_SCALE), ACCENT, false,
                        v -> this.editor.creatorSetTargetScale(sizeFromT(v, HologramSpec.MIN_GROUP_SCALE)),
                        d -> this.editor.creatorSetTargetScale(sizeWheel(this.editor.creatorTargetScale(), d, HologramSpec.MIN_GROUP_SCALE)),
                        "Group size: scales every part around the group's centre. Drag or scroll." + mixTip(HologramScreen.Mixed.SCALE), targetScaleNum(HologramSpec.MIN_GROUP_SCALE));
                y = stretchFold(g, mx, my, x, y, w, group.stretchX(), group.stretchY(), group.stretchZ());
                if (stretchOpen) {
                    y = groupStretchSlider(g, mx, my, group, x, y, w, "Stretch W", 0, "Group width: stretch every part sideways only. 1 = no stretch.");
                    y = groupStretchSlider(g, mx, my, group, x, y, w, "Stretch H", 1, "Group height: stretch every part up and down only. 1 = no stretch.");
                    y = groupStretchSlider(g, mx, my, group, x, y, w, "Stretch D", 2, "Group depth: stretch every part front to back only. 1 = no stretch.");
                }
                y = section(g, mx, my, Section.REPEAT, "REPEAT" + (group.repeat().isNone() ? "" : "  ×" + group.repeat().count()), x, y, w);
                if (!collapsed.contains(Section.REPEAT))
                    y = renderRepeat(g, mx, my, x, y, w, group.repeat(), "group",
                            r -> this.editor.creatorUpdateGroupOnly(gid, gr -> gr.withRepeat(r)));
            }
            case LOOK -> {
                y = section(g, mx, my, Section.LOOKS, "LOOKS", x, y, w);
                if (!collapsed.contains(Section.LOOKS))
                    y = renderLooks(g, mx, my, x, y, w);
                y = section(g, mx, my, Section.COLOUR, "COLOUR", x, y, w);
                if (!collapsed.contains(Section.COLOUR))
                    y = renderColour(g, mx, my, effects, x, y, w);
                y = section(g, mx, my, Section.FX, "EFFECTS", x, y, w);
                if (!collapsed.contains(Section.FX))
                    y = renderTiles(g, mx, my, effects, FX_TILES, x, y, w, 4, true);
                if (!flatDrawer)
                    y = renderStackSection(g, mx, my, effects, x, y, w, clipTop, clipBottom);
            }
            case MOVE -> {
                y = section(g, mx, my, Section.MOTION, motionTitle(effects), x, y, w);
                if (!collapsed.contains(Section.MOTION)) {
                    y = renderMotionPresets(g, mx, my, effects, x, y, w);
                    y = renderTiles(g, mx, my, effects, MOTION_TILES, x, y, w, 5, false);
                    // mob animations of the mobs in this group (the renderer passes a group's entity animations down to them)
                    HologramEffect.Type[] mobAnims = this.editor.creatorLayers().stream()
                            .filter(l -> l.kind() == HologramLayer.Kind.ENTITY && gid.equals(l.groupId()))
                            .flatMap(l -> HologramEntityLife.offered(l.id()).stream()).distinct().toArray(HologramEffect.Type[]::new);
                    if (mobAnims.length > 0)
                        y = renderTiles(g, mx, my, effects, mobAnims, x, y, w, 5, false);
                }
                y = renderStackSection(g, mx, my, effects, x, y, w, clipTop, clipBottom);
                y = section(g, mx, my, Section.MUSIC, musicTitle(), x, y, w);
                if (!collapsed.contains(Section.MUSIC))
                    y = renderMusic(g, mx, my, x, y, w);
            }
            default -> {
            }
        }
        return y;
    }

    // ---- music ----

    /**
     * One-click music looks for the selected layer, plus the full ♪ panel. Presets only touch the values they
     * use, so "Dance" and "Glow" combine; a lit chip means the layer already has that preset's first value.
     */
    private int renderMusic(GuiGraphics g, int mx, int my, int x, int y, int w) {
        List<HologramAudioMod> mods = this.editor.audioTargetMods();
        HologramAudioMod.Preset[] presets = HologramAudioMod.Preset.values();
        int cw = (w - 4) / 2;
        // Two columns only when every label fits one; a narrow panel gets one column rather than cut-off words.
        int widest = 0;
        for (HologramAudioMod.Preset p : presets)
            widest = Math.max(widest, this.font.width(p.label()));
        int cols = widest + 8 <= cw ? 2 : 1;
        for (int i = 0; i < presets.length; i++) {
            HologramAudioMod.Preset p = presets[i];
            HologramAudioMod first = p.mods().get(0);
            boolean on = mods.stream().anyMatch(m -> m.param() == first.param() && m.signal() == first.signal());
            int px = cols == 2 ? x + (i % 2) * (cw + 4) : x;
            int py = y + (cols == 2 ? i / 2 : i) * (ROW + 2);
            chip(g, mx, my, px, py, cols == 1 ? w : i % 2 == 0 ? cw : w - cw - 4, p.label(), on, () -> {
                this.editor.creatorPushUndo();
                this.editor.audioApplyPreset(p);
            }).tooltip = p.hint();
        }
        y += (cols == 2 ? 2 : presets.length) * (ROW + 2);
        // The whole hologram has no effect stack, and reading it would switch the target to a layer.
        int n = mods.size() + (this.editor.creatorRootSelected() ? 0 : HologramAudioMod.count(this.editor.creatorEffects()));
        chip(g, mx, my, x, y, w, n == 0 ? "♪ More..." : "♪ " + n + " reacting · edit", n > 0,
                () -> this.editor.openTargetAudio(this, HologramAudioMod.Param.SCALE))
                .tooltip = "Every value, sensitivity, smoothing and a live meter. Levels are computed on this PC; "
                + "nothing is recorded or sent.";
        return y + ROW + 2;
    }

    private int section(GuiGraphics g, int mx, int my, Section s, String title, int x, int y, int w) {
        y += 4;
        boolean open = !collapsed.contains(s);
        boolean hover = mx >= x && mx < x + w && my >= y - 2 && my < y + 10;
        g.fill(x, y - 3, x + w, y - 2, hair(0x14));
        g.drawString(this.font, (open ? "▾ " : "▸ ") + title, x, y + 1, hover ? TEXT : MUTED, false);
        Hit h = hit(x, y - 2, w, 12);
        h.click = () -> {
            if (!collapsed.remove(s))
                collapsed.add(s);
        };
        return y + 13;
    }

    private int renderShape(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w,
                            int clipTop, int clipBottom) {
        String applies = appliesLine(w);
        if (applies != null) {
            this.drawnApplies = applies;
            g.drawString(this.font, applies, x, y + 1, GOLD, false);
            noteFit("applies-to line", x, x + this.font.width(applies), x, x + w);
            y += 12;
        }
        String change = changeLabel(layer.kind());
        // Generated and screen effects have their own style rows below.
        if (change != null && change.endsWith("…")) {
            changeChip(g, mx, my, layer, sel, x, y, w, change);
            y += ROW + 2;
        }
        if (layer.kind() == HologramLayer.Kind.STRUCTURE) {
            int[] d = HologramStructure.dimensions(layer.data());
            int count = HologramStructure.blockCount(layer.data());
            g.drawString(this.font, d[0] + "x" + d[1] + "x" + d[2] + " \u00B7 " + count + " blocks", x, y + 1, ACCENT, false);
            y += 12;
        }
        if (layer.kind() == HologramLayer.Kind.IMAGE) {
            var image = layer.image();
            g.drawString(this.font, String.format(Locale.ROOT, "Image %.2f x %.2f", image.width(), image.heightFor(layer.id())),
                    x, y + 1, ACCENT, false);
            y += 12;
            g.drawString(this.font, this.font.plainSubstrByWidth("New pictures: Add ▸ Picture or 3D", w), x, y + 1, FAINT, false);
            y += 12;
        }
        if (layer.kind() == HologramLayer.Kind.MODEL)
            y = renderModelShape(g, mx, my, layer, sel, x, y, w);
        if (layer.kind() == HologramLayer.Kind.FX || layer.kind() == HologramLayer.Kind.CIRCLE
                || layer.kind() == HologramLayer.Kind.PIXEL)
            y = renderGeneratedShape(g, mx, my, layer, sel, x, y, w);
        if (layer.kind() == HologramLayer.Kind.TEXT)
            y = renderTextShape(g, mx, my, layer, sel, x, y, w);
        if (layer.kind() == HologramLayer.Kind.LIGHT)
            y = renderLightRows(g, mx, my, layer, sel, x, y, w);
        if (layer.kind().screenEffect())
            y = renderScreenFxShape(g, mx, my, layer, sel, x, y, w);
        if (layer.kind() == HologramLayer.Kind.ENTITY)
            y = renderEntityShape(g, mx, my, layer, sel, x, y, w);
        if (layer.kind() == HologramLayer.Kind.BLOCK)
            y = renderBlockShape(g, mx, my, layer, sel, x, y, w);
        if (layer.kind() == HologramLayer.Kind.PARTICLE)
            y = particleSliders(g, mx, my, layer, sel, x, y, w, w);
        if (layer.kind() == HologramLayer.Kind.IMAGE) {
            var mode = layer.image().billboard();
            String label = switch (mode) {
                case FIXED -> "Faces: as placed";
                case FACE -> "Faces: you (always)";
                case FACE_Y -> "Faces: you (upright)";
            };
            chip(g, mx, my, x, y, w, label, mode != HologramImage.Billboard.FIXED, () -> {
                this.editor.creatorPushUndo();
                this.editor.creatorUpdateLayer(sel, l -> {
                    var bbs = HologramImage.Billboard.values();
                    var next = bbs[Math.floorMod(java.util.Arrays.asList(bbs).indexOf(l.image().billboard()) + dir(), bbs.length)];
                    return l.withImage(l.image().withBillboard(next));
                });
            }).cyc().tooltip = "Click to cycle: as placed, always faces you upright, always faces you fully";
            y += ROW + 2;
            y = renderImageShape(g, mx, my, layer, sel, x, y, w);
        }
        return y;
    }

    /** Heading of the "emits light" section; shows the mode when the part lights. */
    private static String lightTitle(HologramLayer layer) {
        return switch (dev.watdafawx.foxstweaks.hologram.HologramLight.mode(layer)) {
            case NORMAL -> "EMITS LIGHT  ● normal";
            case FAKE -> "EMITS LIGHT  ● fake";
            default -> "EMITS LIGHT";
        };
    }

    /**
     * The light settings of a part: mode (Off / Normal / Fake; an invisible Light part has no Off), brightness, and for
     * Fake the colour and reach. Shared by the Light part's own panel and the "Emits light" section of every other part.
     */
    private int renderLightRows(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        var mode = dev.watdafawx.foxstweaks.hologram.HologramLight.mode(layer);
        boolean lightPart = layer.kind() == HologramLayer.Kind.LIGHT;
        String label = switch (mode) {
            case NORMAL -> "Light: normal (real)";
            case FAKE -> "Light: fake (glow)";
            default -> "Light: off";
        };
        chip(g, mx, my, x, y, w, label, mode != dev.watdafawx.foxstweaks.hologram.HologramLight.Mode.OFF, () -> {
            this.editor.creatorPushUndo();
            var cur = dev.watdafawx.foxstweaks.hologram.HologramLight.mode(layer);
            String next = switch (cur) {
                case OFF -> "n";
                case NORMAL -> "f";
                case FAKE -> lightPart ? "n" : "";
            };
            setProp(sel, dev.watdafawx.foxstweaks.hologram.HologramLight.MODE, next);
        }).cyc().tooltip = "Click to cycle. Normal: real light blocks - lights the area and stops mobs spawning nearby; "
                + "applied when you press Done, and it stays where the part is saved (it does not follow animation). "
                + "Fake: a coloured glow on nearby surfaces, only on screens - mobs still spawn and the game's light level does not change."
                + (lightPart ? "" : " Off: this part gives no light.");
        y += ROW + 2;
        if (mode == dev.watdafawx.foxstweaks.hologram.HologramLight.Mode.OFF)
            return y;
        y = propSlider(g, mx, my, layer, sel, x, y, w, "Brightness", dev.watdafawx.foxstweaks.hologram.HologramLight.LEVEL,
                dev.watdafawx.foxstweaks.hologram.HologramLight.DEFAULT_LEVEL, 0.0F, 15.0F, 1.0F,
                "0-15: the light level of the block (Normal) or how strong the glow is (Fake)");
        if (mode == dev.watdafawx.foxstweaks.hologram.HologramLight.Mode.FAKE) {
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Reach", dev.watdafawx.foxstweaks.hologram.HologramLight.RADIUS,
                    dev.watdafawx.foxstweaks.hologram.HologramLight.radius(layer),
                    dev.watdafawx.foxstweaks.hologram.HologramLight.MIN_RADIUS, dev.watdafawx.foxstweaks.hologram.HologramLight.MAX_RADIUS,
                    0.5F, "How far the glow reaches, in blocks (scales with the part's size)");
            var anim = dev.watdafawx.foxstweaks.hologram.HologramLight.anim(layer);
            chip(g, mx, my, x, y, w, "Animation: " + anim.label, anim != dev.watdafawx.foxstweaks.hologram.HologramLight.Anim.NONE, () -> {
                this.editor.creatorPushUndo();
                var next = dev.watdafawx.foxstweaks.hologram.HologramLight.anim(layer).next();
                setProp(sel, dev.watdafawx.foxstweaks.hologram.HologramLight.ANIM, next.key);
            }).cyc().tooltip = "Click to cycle. Steady: constant glow. Rotate: twin sweeping beams in the chosen colour. "
                    + "Prism: rotating rainbow spectral bands across walls and floor. Disco: rotating multi-colour crystal spots. "
                    + "Cycle: smooth full-room rainbow hue cycle. All work under Iris shader packs.";
            y += ROW + 2;
            if (anim != dev.watdafawx.foxstweaks.hologram.HologramLight.Anim.NONE) {
                y = propSlider(g, mx, my, layer, sel, x, y, w, "Speed", dev.watdafawx.foxstweaks.hologram.HologramLight.SPEED,
                        dev.watdafawx.foxstweaks.hologram.HologramLight.DEFAULT_SPEED,
                        dev.watdafawx.foxstweaks.hologram.HologramLight.MIN_SPEED, dev.watdafawx.foxstweaks.hologram.HologramLight.MAX_SPEED,
                        0.1F, "Rotation / animation speed (negative reverses direction)");
            }
            y = swatches(g, mx, my, layer, sel, x, y, w, "Glow colour", dev.watdafawx.foxstweaks.hologram.HologramLight.COLOR,
                    dev.watdafawx.foxstweaks.hologram.HologramLight.DEFAULT_COLOR, false, "Colour of the glow (real light blocks are always white)");
        }
        String note = mode == dev.watdafawx.foxstweaks.hologram.HologramLight.Mode.FAKE
                ? HologramLightFx.disabledReason()
                : (dev.watdafawx.foxstweaks.ServerConfig.hologramLightsEnabled() ? null
                : "Normal lights are off on this server (setting: Hologram Normal Lights).");
        if (note != null) {
            for (var line : this.font.split(net.minecraft.network.chat.Component.literal(note), Math.max(40, w))) {
                StringBuilder sb = new StringBuilder();
                line.accept((idx, style, cp) -> {
                    sb.appendCodePoint(cp);
                    return true;
                });
                g.drawString(this.font, sb.toString(), x, y + 1, AMBER_C, false);
                y += 11;
            }
            y += 1;
        }
        return y;
    }

    /** The SHAPE heading names what the section holds for this kind of part. */
    private static String shapeTitle(HologramLayer layer) {
        return switch (layer.kind()) {
            case TEXT -> "TEXT";
            case IMAGE -> "PICTURE";
            case MODEL -> "3D MODEL";
            case ENTITY -> "MOB";
            case PARTICLE -> "PARTICLE";
            case CIRCLE -> "MAGIC CIRCLE";
            case FX, PIXEL -> "EFFECT";
            case LIGHT -> "LIGHT";
            case LENS, RIPPLE, HAZE, VORTEX, CHROMA, GLITCH, ZOOM, FROST, TINT, KALEIDO, PIXELATE, SHIMMER, CAUSTICS, SCANNER, RAIN, SHIELD, LIGHTNING, VHS, GODRAYS, SONAR, FLARE, MIST, AURORA, STARFIELD, BUBBLE, RIFT, AETHER, ARC, ENCHANT, ORRERY, ORB, HELIX, HYPERCUBE, SLINGRING, SPARKS, SKYBOX -> "SCREEN EFFECT";
            case STRUCTURE -> "STRUCTURE";
            default -> "BLOCK";
        };
    }

    /** Whether the part is flat in depth (a picture, a pixel effect, text without a slab): stretching it in Z does nothing. */
    private static boolean flatInDepth(HologramLayer layer) {
        return switch (layer.kind()) {
            case IMAGE, PIXEL -> true;
            case TEXT -> "0".equals(layer.props().getOrDefault("slab", "0"));
            default -> false;
        };
    }

    /** Whether the three stretch rows under the size slider are showing. Static, like the folded sections. */
    private static boolean stretchOpen = true;

    /** The "Stretch" sub-heading; folded, it still says the values of a stretched part. */
    private int stretchFold(GuiGraphics g, int mx, int my, int x, int y, int w, float sx, float sy, float sz) {
        boolean hover = mx >= x && mx < x + w && my >= y && my < y + 11;
        String title = (stretchOpen ? "▾ " : "▸ ") + "Stretch";
        if (!stretchOpen && (sx != 1.0F || sy != 1.0F || sz != 1.0F))
            title += String.format(Locale.ROOT, "  %.2f · %.2f · %.2f", sx, sy, sz);
        g.drawString(this.font, ellipsize(title, w), x, y + 2, hover ? TEXT : MUTED, false);
        Hit h = hit(x, y, w, 11);
        h.click = () -> stretchOpen = !stretchOpen;
        h.noUndo = true;
        h.tooltip = "Fold or unfold: width, height and depth stretch";
        return y + 13;
    }

    /**
     * What every kind of part shares: its overall size and the per-axis stretch. Kept apart from SHAPE,
     * whose rows mean something different per kind (letter size, picture width, circle diameter).
     */
    private int renderPartSize(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        float scale = this.editor.creatorScale();
        y = slider(g, mx, my, x, y, w, "Part size", String.format(Locale.ROOT, "%.2f×", scale) + mix(HologramScreen.Mixed.SCALE),
                sizeToT(scale, HologramSpec.MIN_LAYER_SCALE), ACCENT, false, v -> this.editor.creatorSetScale(sizeFromT(v, HologramSpec.MIN_LAYER_SCALE)),
                d -> this.editor.creatorSetScale(sizeWheel(this.editor.creatorScale(), d, HologramSpec.MIN_LAYER_SCALE)),
                "Part size: the whole part, on top of its own size settings. Drag or scroll. Shift = fine, Ctrl = coarse."
                        + mixTip(HologramScreen.Mixed.SCALE), new Num(HologramSpec.MIN_LAYER_SCALE, HologramSpec.MAX_SCALE, scale, v -> this.editor.creatorSetScale((float) v)));
        y = stretchFold(g, mx, my, x, y, w, layer.stretchX(), layer.stretchY(), layer.stretchZ());
        if (stretchOpen) {
            y = stretchSlider(g, mx, my, layer, sel, x, y, w, "Stretch W", 0, "Stretch sideways only. 1 = no stretch.");
            if (layer.kind() != HologramLayer.Kind.CIRCLE)
                y = stretchSlider(g, mx, my, layer, sel, x, y, w, "Stretch H", 1, "Stretch up and down only: a tall smoke column, a long banner. 1 = no stretch.");
            if (layer.kind() == HologramLayer.Kind.CIRCLE || !flatInDepth(layer))
                y = stretchSlider(g, mx, my, layer, sel, x, y, w, "Stretch D", 2, layer.kind() == HologramLayer.Kind.CIRCLE
                        ? "Stretch the circle front to back only (it lies flat). 1 = no stretch." : "Stretch front to back only. 1 = no stretch.");
        }
        if (layer.kind() == HologramLayer.Kind.BLOCK) {
            y = seg(g, mx, my, layer, sel, x, y, w, "Edges", HologramBlockStretch.PROP, "",
                    "|slice|tile", "Stretch|Frame|Tile", 3,
                    "Stretch = scale texture with the block · Frame = keep 1px borders sharp (9-slice, best for glass & panels) · Tile = repeat texture per block");
        }
        return y;
    }

    /** Glow (where it does anything) and visibility, at the foot of the PART tab. */
    private int renderPartToggles(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        boolean glows = hasGlow(layer.kind()) || this.editor.creatorSelectionCount() > 1;
        int cw = glows ? (w - 4) / 2 : 0;
        if (glows) {
            boolean glow = layer.fullbright();
            chip(g, mx, my, x, y, cw, "Glow: " + (glow ? "On" : "Off") + mix(HologramScreen.Mixed.GLOW), glow, () -> {
                this.editor.creatorPushUndo();
                this.editor.creatorUpdateLayer(sel, l -> l.withFullbright(!l.fullbright()));
            }).tooltip = "Glow (on/off). Full brightness, ignores world light" + mixTip(HologramScreen.Mixed.GLOW);
        }
        int vx = glows ? x + cw + 4 : x;
        chip(g, mx, my, vx, y, x + w - vx, (layer.visible() ? "Visible" : "Hidden") + mix(HologramScreen.Mixed.VISIBLE), layer.visible(), () -> {
            this.editor.creatorPushUndo();
            this.editor.creatorUpdateLayer(sel, l -> l.withVisible(!l.visible()));
        }).tooltip = "Show or hide" + mixTip(HologramScreen.Mixed.VISIBLE);
        return y + ROW + 2;
    }

    /** Optional local-space crop box: toggle, reset, optional cut-face cap (blocks) and per-axis min/max sliders. */
    private int renderCrop(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        HologramCrop crop = layer.crop();
        boolean flat = HologramCrop.is2D(layer.kind());
        java.util.function.Supplier<HologramCrop> live = () -> {
            List<HologramLayer> ls = this.editor.creatorLayers();
            return sel >= 0 && sel < ls.size() ? ls.get(sel).crop() : crop;
        };
        int hw = (w - 4) / 2;
        chip(g, mx, my, x, y, hw, "Crop: " + (crop.enabled() ? "On" : "Off"), crop.enabled(), () -> {
            this.editor.creatorPushUndo();
            this.editor.creatorUpdateLayer(sel, l -> l.withCrop(l.crop().withEnabled(!l.crop().enabled())));
        }).tooltip = "Crop (on/off): clip away part of this layer in its local space. Hold Alt + drag handles in the world to crop visually.";
        chip(g, mx, my, x + hw + 4, y, w - hw - 4, "Reset", false, () -> {
            this.editor.creatorPushUndo();
            this.editor.creatorUpdateLayer(sel, l -> l.withCrop(HologramCrop.NONE));
        }).tooltip = "Reset crop: restore the full uncropped part (0% to 100%).";
        y += ROW + 2;

        if (HologramCrop.supportsCap(layer.kind())) {
            chip(g, mx, my, x, y, w, "Cap cut: " + (crop.cap() ? "On" : "Off"), crop.cap(), () -> {
                this.editor.creatorPushUndo();
                this.editor.creatorUpdateLayer(sel, l -> l.withCrop(l.crop().withCap(!l.crop().cap())));
            }).tooltip = "Cap cut: fill the sliced block face with its clipped texture instead of leaving a hollow cut.";
            y += ROW + 2;
        }

        int[] colors = { 0xFFFF5566, 0xFF66E877, 0xFF5599FF };
        String[] axisNames = { "X", "Y", "Z" };
        int axes = flat ? 2 : 3;
        for (int a = 0; a < axes; a++) {
            final int axis = a;
            for (int s = 0; s < 2; s++) {
                final boolean maxSide = s == 1;
                float val = maxSide ? crop.max(axis) : crop.min(axis);
                String label = axisNames[axis] + (maxSide ? " max" : " min");
                String tip = "Crop " + label + ": " + (maxSide ? "upper" : "lower") + " cut plane along local "
                        + axisNames[axis] + " (0% to 100%). Drag, scroll, or double-click to type.";
                y = slider(g, mx, my, x, y, w, label, cropPct(val), val, colors[axis], false,
                        f -> this.editor.creatorUpdateLayer(sel, l -> l.withCrop(live.get().withPlane(axis, maxSide, roundCrop((float) f)))),
                        d -> {
                            float step = wheelStep(1.0F / 16.0F);
                            float cur = maxSide ? live.get().max(axis) : live.get().min(axis);
                            this.editor.creatorUpdateLayer(sel, l -> l.withCrop(live.get().withPlane(axis, maxSide, cur + (float) d * step)));
                        },
                        tip,
                        new Num(0, 100, val * 100.0F, nv -> this.editor.creatorUpdateLayer(sel,
                                l -> l.withCrop(live.get().withPlane(axis, maxSide, (float) (nv / 100.0))))));
            }
        }
        return y;
    }

    private static float roundCrop(float v) {
        return Math.round(Mth.clamp(v, 0.0F, 1.0F) * 16.0F) / 16.0F;
    }

    private static String cropPct(float v) {
        double p = Math.round(v * 1000.0) / 10.0;
        if (p == Math.rint(p))
            return Long.toString((long) p) + "%";
        return String.format(Locale.ROOT, "%.1f%%", p);
    }

    /** Size, sides and playback of a picture layer: the web editor's image inspector, in the drawer. */
    private int renderImageShape(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        HologramImage im = layer.image();
        float span = HologramImage.MAX_SIZE - HologramImage.MIN_SIZE;
        y = slider(g, mx, my, x, y, w, "Image width", String.format(Locale.ROOT, "%.2f", im.width()),
                (im.width() - HologramImage.MIN_SIZE) / span, ACCENT, false,
                v -> setImage(sel, i -> i.withSize(round(HologramImage.MIN_SIZE + (float) v * span, 0.05F), i.height())),
                d -> setImage(sel, i -> i.withSize(i.width() + (float) d * wheelStep(0.05F), i.height())),
                "Picture width in blocks (before Size)",
                new Num(HologramImage.MIN_SIZE, HologramImage.MAX_SIZE, im.width(), nv -> setImage(sel, i -> i.withSize((float) nv, i.height()))));
        y = slider(g, mx, my, x, y, w, "Image height", im.keepAspect() ? "auto" : String.format(Locale.ROOT, "%.2f", im.height()),
                im.keepAspect() ? 0.0F : im.height() / HologramImage.MAX_SIZE, ACCENT, false,
                v -> setImage(sel, i -> i.withSize(i.width(), (float) v < 0.01 ? 0.0F : round((float) v * HologramImage.MAX_SIZE, 0.05F))),
                d -> setImage(sel, i -> i.withSize(i.width(), Math.max(0.0F, i.height() + (float) d * wheelStep(0.05F)))),
                "Picture height in blocks. Drag all the way left (0) to keep the picture's own proportions",
                new Num(0, HologramImage.MAX_SIZE, im.height(), nv -> setImage(sel, i -> i.withSize(i.width(), (float) nv))));
        int half = (w - 4) / 2;
        chip(g, mx, my, x, y, half, im.doubleSided() ? "Sides: both" : "Sides: front", !im.doubleSided(), () -> {
            this.editor.creatorPushUndo();
            setImage(sel, i -> i.withDoubleSided(!i.doubleSided()));
        }).tooltip = "Sides: show the picture from behind too, or only from the front (as placed)";
        chip(g, mx, my, x + half + 4, y, w - half - 4, "Play: " + im.playback().name().toLowerCase(Locale.ROOT).replace("pingpong", "ping-pong"),
                im.playback() != HologramImage.Playback.LOOP, () -> {
            var all = HologramImage.Playback.values();
            var next = all[Math.floorMod(im.playback().ordinal() + dir(), all.length)];
            this.editor.creatorPushUndo();
            setImage(sel, i -> i.withPlayback(next, i.speed(), i.start()));
        }).cyc().tooltip = "Click to cycle what an animated picture does at its end: loop, once, ping-pong";
        y += ROW + 2;
        y = slider(g, mx, my, x, y, w, "Speed", String.format(Locale.ROOT, "%.1f\u00D7", im.speed()),
                (im.speed() + 8.0F) / 16.0F, ACCENT, false,
                v -> setImage(sel, i -> i.withPlayback(i.playback(), round((float) v * 16.0F - 8.0F, 0.1F), i.start())),
                d -> setImage(sel, i -> i.withPlayback(i.playback(), i.speed() + (float) d * wheelStep(0.1F), i.start())),
                "Playback speed of an animated picture. Negative runs backwards",
                new Num(-8, 8, im.speed(), nv -> setImage(sel, i -> i.withPlayback(i.playback(), (float) nv, i.start()))));
        y = slider(g, mx, my, x, y, w, "Start", String.format(Locale.ROOT, "%.1f s", im.start()),
                Math.min(1.0F, im.start() / 60.0F), ACCENT, false,
                v -> setImage(sel, i -> i.withPlayback(i.playback(), i.speed(), round((float) v * 60.0F, 0.1F))),
                d -> setImage(sel, i -> i.withPlayback(i.playback(), i.speed(), i.start() + (float) d * wheelStep(0.1F))),
                "Start offset: how many seconds into the animation it begins (drag covers 0-60 s, scroll up to 600 s)",
                new Num(0, 600, im.start(), nv -> setImage(sel, i -> i.withPlayback(i.playback(), i.speed(), (float) nv))));
        return y;
    }

    /** Animation, playback and height of a 3D model layer. */
    private int renderModelShape(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        var m = layer.model();
        java.util.List<String> names = HologramModels.animations(layer.id());
        g.drawString(this.font, this.font.plainSubstrByWidth(
                names.isEmpty() ? "3D model (loading or no animations)" : "3D model \u00B7 " + names.size() + (names.size() == 1 ? " animation" : " animations"), w),
                x, y + 1, ACCENT, false);
        y += 12;
        if (!names.isEmpty()) {
            String cur = m.animation().isEmpty() ? "none (still)" : m.animation();
            chip(g, mx, my, x, y, w, this.font.plainSubstrByWidth("Animation: " + cur, w - 8), !m.animation().isEmpty(), () -> {
                java.util.List<String> cycle = new java.util.ArrayList<>();
                cycle.add("");
                cycle.addAll(names);
                int i = cycle.indexOf(m.animation());
                String next = cycle.get(Math.floorMod(i + dir(), cycle.size()));
                this.editor.creatorPushUndo();
                this.editor.creatorUpdateLayer(sel, l -> l.withModel(l.model().withAnimation(next)));
            }).cyc().tooltip = "Click to cycle the model's animations";
            y += ROW + 2;
            int cw = (w - 4) / 2;
            chip(g, mx, my, x, y, cw, "Play: " + m.playback().name().toLowerCase(Locale.ROOT).replace("pingpong", "ping-pong"),
                    m.playback() != HologramImage.Playback.LOOP, () -> {
                var all = HologramImage.Playback.values();
                var next = all[Math.floorMod(m.playback().ordinal() + dir(), all.length)];
                this.editor.creatorPushUndo();
                this.editor.creatorUpdateLayer(sel, l -> l.withModel(l.model().withPlayback(next, l.model().speed(), l.model().start())));
            }).cyc().tooltip = "Click to cycle: loop, once, ping-pong";
            y = slider(g, mx, my, x + cw + 4, y, w - cw - 4, "Speed", String.format(Locale.ROOT, "%.1f\u00D7", m.speed()),
                    Mth.clamp((m.speed() + 4.0F) / 8.0F, 0.0F, 1.0F), ACCENT, false,
                    v -> setModelSpeed(sel, round((float) v * 8.0F - 4.0F, 0.1F)),
                    d -> setModelSpeed(sel, Mth.clamp(layer.model().speed() + (float) d * wheelStep(0.1F), -8.0F, 8.0F)),
                    "Playback speed. Negative runs backwards (drag covers -4 to 4, scroll or type up to 8).",
                    new Num(-8, 8, m.speed(), nv -> setModelSpeed(sel, (float) nv)));
        }
        if (!names.isEmpty()) {
            y = slider(g, mx, my, x, y, w, "Start", String.format(Locale.ROOT, "%.1f s", m.start()),
                    Math.min(1.0F, m.start() / 60.0F), ACCENT, false,
                    v -> setModelStart(sel, round((float) v * 60.0F, 0.1F)),
                    d -> setModelStart(sel, Mth.clamp(layer.model().start() + (float) d * wheelStep(0.1F), 0.0F, 600.0F)),
                    "Start offset: how many seconds into the animation it begins (drag covers 0-60 s, scroll up to 600 s)",
                    new Num(0, 600, m.start(), nv -> setModelStart(sel, (float) nv)));
        }
        y = slider(g, mx, my, x, y, w, "Tall", m.height() <= 0.0F ? "native" : String.format(Locale.ROOT, "%.2f", m.height()),
                Math.min(1.0F, m.height() / 16.0F), ACCENT, false,
                v -> setModelHeight(sel, round((float) v * 16.0F, 0.25F)),
                d -> setModelHeight(sel, Mth.clamp(layer.model().height() + (float) d * wheelStep(0.25F), 0.0F, HologramModelSettings.MAX_HEIGHT)),
                "Tall: height in blocks. 0 keeps the model's own size (drag covers 0-16, scroll or type up to 32).",
                new Num(0, HologramModelSettings.MAX_HEIGHT, m.height(), nv -> setModelHeight(sel, (float) nv)));
        return y;
    }

    private static final java.util.List<String> FX_STYLES =
            java.util.List.of("vortex", "fountain", "helix", "galaxy", "burst", "rain", "orb");
    private static final java.util.List<String> CIRCLE_STYLES = java.util.List.of("seal", "arcane", "sun", "clock");
    private static final String[] PALETTE_NAMES = { "Ice", "Ember", "Forest", "Void", "Gold", "Rose", "Storm" };
    private static final String[][] PALETTES = {
            { "7FD6FF", "C48CFF" }, { "FF9A3C", "FF3C3C" }, { "7FFFA0", "3CC8FF" }, { "C48CFF", "FF3CF0" },
            { "FFD27F", "FFF5C8" }, { "FF8CC8", "FFD0E8" }, { "9CB4FF", "FFFFFF" } };

    private void setProp(int sel, String key, String value) {
        this.editor.creatorUpdateLayer(sel, l -> {
            java.util.Map<String, String> m = new java.util.HashMap<>(l.props());
            m.put(key, value);
            return l.withProps(m);
        });
    }

    private int propSlider(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w,
                           String label, String key, float def, float min, float max, float step, String tip) {
        float v = HologramProcedural.num(layer, key, def, min, max);
        return slider(g, mx, my, x, y, w, label, v == 0.0F && (key.equals("w") || key.equals("h")) ? "auto"
                        : String.format(Locale.ROOT, step >= 1.0F ? "%.0f" : "%.2f", v),
                (v - min) / (max - min), ACCENT, false,
                d -> setProp(sel, key, Float.toString(Mth.clamp(round(min + (float) d * (max - min), step), min, max))),
                d -> setProp(sel, key, Float.toString(Mth.clamp(HologramProcedural.num(layer, key, def, min, max)
                        + (float) d * wheelStep(step), min, max))),
                tip, new Num(min, max, v, nv -> setProp(sel, key, Float.toString(
                        step >= 1.0F ? Math.round((float) nv) : (float) nv))));
    }

    private static String pixelLabel(String name) {
        return switch (name) {
            case "fire-ring" -> "Fire ring";
            case "rune-circle" -> "Runes";
            case "spell-charge" -> "Charge";
            case "lightning-strike" -> "Lightning";
            case "frost-nova" -> "Frost";
            case "soul-fire" -> "Soul fire";
            case "xp" -> "XP";
            default -> Character.toUpperCase(name.charAt(0)) + name.substring(1);
        };
    }

    private int renderGeneratedShape(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        boolean circle = layer.kind() == HologramLayer.Kind.CIRCLE;
        if (layer.kind() == HologramLayer.Kind.PIXEL) {
            // Every effect as a tile: 17 names are too many to cycle through one chip.
            java.util.List<String> names = HologramPixel.NAMES;
            int cols = 3, gap = 2;
            int tw = (w - gap * (cols - 1)) / cols;
            for (int i = 0; i < names.size(); i++) {
                String name = names.get(i);
                int px = x + i % cols * (tw + gap), py = y + i / cols * (ROW + 2);
                chip(g, mx, my, px, py, i % cols == cols - 1 ? w - (cols - 1) * (tw + gap) : tw, pixelLabel(name),
                        name.equals(layer.id()), () -> {
                            this.editor.creatorPushUndo();
                            this.editor.creatorUpdateLayer(sel, l -> l.withContent(l.kind(), name, l.props(), l.data()));
                        }).tooltip = "Pixel effect: " + pixelLabel(name) + (i >= 7 ? " (Minecraft style)" : "");
            }
            y += (names.size() + cols - 1) / cols * (ROW + 2) + 2;
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Effect size", "size", 3.0F, 0.5F, 12.0F, 0.1F, "Effect height in blocks.");
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Speed", "speed", 1.0F, 0.2F, 3.0F, 0.1F, "Playback speed (x).");
            y = propSlider(g, mx, my, layer, sel, x, y, w, "FPS", "fps", 0.0F, 0.0F, 30.0F, 1.0F,
                    "Frames per second. 0 = the effect's own rate; low values give a choppy retro look.");
            y = seg(g, mx, my, layer, sel, x, y, w, "Play", "play", "loop", new String[] { "loop", "bounce", "once" },
                    new String[] { "Loop", "Bounce", "Once" }, 3,
                    "Loop repeats, Bounce plays forwards then backwards, Once plays one time (restarts with a repeat chain or a timeline start trigger)");
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Start", "start", 0.0F, 0.0F, 1.0F, 0.05F,
                    "Frame offset (0..1 of the clip): puts copies of one effect out of step.");
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Hue", "hue", 0.0F, 0.0F, 345.0F, 15.0F, "Recolour: rotates every colour (degrees).");
            y = swatches(g, mx, my, layer, sel, x, y, w, "Tint", "tint", "", true, "Multiplies the effect's colours");
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Opacity", "glow", 1.0F, 0.05F, 1.0F, 0.05F, "How see-through the effect is.");
            y = toggles(g, mx, my, layer, sel, x, y, w, new String[] { "Flip", "flip", "0", "Mirror the effect left to right" });
            return y;
        }
        java.util.List<String> styles = circle ? CIRCLE_STYLES : FX_STYLES;
        chip(g, mx, my, x, y, w, "Style: " + layer.id(), false, () -> {
            int i = styles.indexOf(layer.id());
            String next = styles.get(Math.floorMod(i + dir(), styles.size()));
            this.editor.creatorPushUndo();
            this.editor.creatorUpdateLayer(sel, l -> l.withContent(l.kind(), next, l.props(), l.data()));
        }).cyc().tooltip = "Click to cycle the style";
        y += ROW + 2;
        if (circle) {
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Diameter", "size", 5.0F, 1.0F, 16.0F, 0.5F, "Diameter in blocks.");
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Spin", "spin", 1.0F, 0.0F, 4.0F, 0.1F, "Rotation speed. 0 holds still.");
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Brightness", "glow", 1.0F, 0.3F, 1.0F, 0.05F, "How bright the circle's lines are.");
        } else {
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Count", "count", 260.0F, 20.0F, 800.0F, 10.0F, "Number of particles.");
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Radius", "radius", 1.0F, 0.2F, 6.0F, 0.1F, "Width of the effect in blocks.");
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Height", "height", 2.0F, 0.5F, 8.0F, 0.1F, "Height in blocks.");
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Particle", "size", 0.17F, 0.04F, 0.6F, 0.01F, "Size of each particle.");
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Speed", "speed", 1.0F, 0.2F, 4.0F, 0.1F, "Animation speed.");
        }
        int seed = (int) HologramProcedural.num(layer, "seed", 1, 0, 9999);
        chip(g, mx, my, x, y, w, "Reroll pattern (seed " + seed + ")", false, () -> {
            this.editor.creatorPushUndo();
            setProp(sel, "seed", Integer.toString((seed * 7 + 13) % 10000));
        }).tooltip = "Same style, different random layout";
        y += ROW + 2;
        return y;
    }

    /** Inspector of a screen effect (gravity lens, shockwave, heat haze): style, radii, strength, glow, colour, motion. */
    private int renderScreenFxShape(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        HologramLayer.Kind kind = layer.kind();
        String note = HologramScreenFx.disabledReason();
        if (note != null) {
            // Wrapped, not cut: at GUI 4 the inspector is narrower than the sentence (seen under BSL on rig).
            StringBuilder all = new StringBuilder();
            for (var line : this.font.split(net.minecraft.network.chat.Component.literal(note), Math.max(40, w))) {
                StringBuilder sb = new StringBuilder();
                line.accept((idx, style, cp) -> {
                    sb.appendCodePoint(cp);
                    return true;
                });
                String shown = sb.toString();
                g.drawString(this.font, shown, x, y + 1, AMBER_C, false);
                noteFit("screen effect notice", x, x + this.font.width(shown), x, x + w);
                all.append(all.isEmpty() ? "" : " ").append(shown.strip());
                y += 11;
            }
            this.drawnScreenFxNote = all.toString();
            y += 1;
        } else {
            this.drawnScreenFxNote = null;
        }
        java.util.List<String> styles = HologramLens.styles(kind);
        String[] names = switch (kind) {
            case RIPPLE -> new String[] { "One ring", "Pulses" };
            case HAZE -> new String[] { "Heat", "Mirage" };
            case VORTEX -> new String[] { "Whirlpool", "Timewarp" };
            case CHROMA -> new String[] { "Burst", "Tear" };
            case GLITCH -> new String[] { "Slices", "Blocks" };
            case ZOOM -> new String[] { "Warp", "Impact" };
            case FROST -> new String[] { "Frost", "Depth blur" };
            case TINT -> new String[] { "Mono", "Invert", "Thermal", "Sepia" };
            case KALEIDO -> new String[] { "Portal", "Kaleido" };
            case PIXELATE -> new String[] { "Pixels", "CRT" };
            case SHIMMER -> new String[] { "Waves", "Forge" };
            case CAUSTICS -> new String[] { "Pool", "Deep" };
            case SCANNER -> new String[] { "Night vision", "Thermal" };
            case RAIN -> new String[] { "Drizzle", "Downpour" };
            case SHIELD -> new String[] { "Hex", "Energy" };
            case LIGHTNING -> new String[] { "Flash", "Storm" };
            case VHS -> new String[] { "VHS", "Anaglyph" };
            case GODRAYS -> new String[] { "Rays", "Beam", "Holy", "Volumetric", "Volume cone" };
            case SONAR -> new String[] { "Radar", "Scan" };
            case FLARE -> new String[] { "Cinema", "Starburst" };
            case MIST -> new String[] { "Fog", "Embers" };
            case AURORA -> new String[] { "Curtain", "Plasma" };
            case STARFIELD -> new String[] { "Nebula", "Void" };
            case SKYBOX -> new String[] { "Opening", "Dome" };
            case BUBBLE -> new String[] { "Soap", "Aura" };
            case RIFT -> new String[] { "Tear", "Void" };
            case AETHER -> new String[] { "Wisps", "Fireflies" };
            case ARC -> new String[] { "Tesla", "Tether" };
            case ENCHANT -> new String[] { "Vortex", "Bloom" };
            case ORRERY -> new String[] { "Rings", "Armillary" };
            case ORB -> new String[] { "Plasma", "Crystal" };
            case HELIX -> new String[] { "DNA", "Tornado" };
            case HYPERCUBE -> new String[] { "Tesseract", "Prism" };
            case SLINGRING -> new String[] { "Portal", "Mandala" };
            case SPARKS -> new String[] { "Fountain", "Shower", "Swirl" };
            default -> new String[] { "Black hole", "White hole", "Glass" };
        };
        String styleTip = switch (kind) {
            case RIPPLE -> "One ring runs out and fades, or three rings follow each other";
            case HAZE -> "Heat rises and wobbles both ways; Mirage shimmers mostly up and down";
            case VORTEX -> "Whirlpool: a steady swirl with glowing arms; Timewarp: twists back and forth and breathes";
            case CHROMA -> "Burst: colours split outward from the middle; Tear: torn bands jump sideways";
            case GLITCH -> "Slices: strips jump sideways; Blocks: squares jump and lose colours";
            case ZOOM -> "Warp: a steady rush toward the middle; Impact: punches in and settles";
            case FROST -> "Frost: grainy frosted glass; Depth blur: blurs what lies behind the effect more the farther it is";
            case TINT -> "Mono: grey (tinted by Colour mix); Invert: negative; Thermal: heat camera; Sepia: old photo";
            case KALEIDO -> "Portal: a turning tunnel with a glowing rim; Kaleido: mirrored wedges";
            case PIXELATE -> "Pixels: big square pixels; CRT: pixels with scanlines and a curved screen";
            case SHIMMER -> "Waves: ripples rise through the field; Forge: stronger and hotter toward the bottom, with a warm glow";
            case CAUSTICS -> "Pool: blue-green tint with bright moving light bands; Deep: darker, fogs what lies far behind";
            case SCANNER -> "Night vision: green, brightened, with grain and bloom; Thermal: heat palette scanner";
            case RAIN -> "Drizzle: many small drops; Downpour: big fast drops with more blur";
            case SHIELD -> "Hex: a hexagon force field; Energy: flowing energy bands. Both glow at the rim and where walls touch the dome";
            case LIGHTNING -> "Flash: a whiteout that fades and comes back; Storm: also darkens between flashes and draws a bolt";
            case VHS -> "VHS: shaking tape, colour smear and a jitter line; Anaglyph: red-cyan 3D split by depth";
            case GODRAYS -> "Volumetric and Volume cone follow the part's rotation. Place the emitter on the light side of a window or canopy.";
            case SONAR -> "Radar: glowing 3D rings sweeping across world blocks; Scan: adds a surface grid inside the wake";
            case FLARE -> "Cinema: wide anamorphic streak and ghosts; Starburst: multi-point spikes. Fades when the centre is blocked";
            case MIST -> "Fog: depth-softened swirling mist; Embers: smoky haze with rising glowing sparks";
            case AURORA -> "Curtain: northern-lights vertical curtains; Plasma: swirling electric energy ribbons";
            case STARFIELD -> "Nebula: parallax stars and glowing nebula clouds; Void: deep dark End-portal starfield";
            case SKYBOX -> "Opening sits on a wall or ceiling. Dome surrounds you while you are inside it.";
            case BUBBLE -> "Soap: thin-film rainbow soap bubble; Aura: brighter energy shell. Both glow where walls touch the sphere";
            case RIFT -> "Tear: glowing spatial crack that pulls the view; Void: dark eldritch slit with violet energy";
            case AETHER -> "Wisps: orbiting spirit orbs with luminous trails; Fireflies: gentle wandering twinkling motes";
            case ARC -> "Tesla: crackling radial lightning bolts from a core; Tether: braided plasma streams across the field";
            case ENCHANT -> "Vortex: inward-spiralling mana streams; Bloom: breathing arcane lotus mandala";
            case ORRERY -> "Rings: tilted 3D rotating gyroscope rings; Armillary: full celestial sphere with ticked bands. Clipped in 3D by blocks";
            case ORB -> "Plasma: 3D volumetric swirling plasma orb; Crystal: rotating 3D crystal inside a refracting sphere with ground contact";
            case HELIX -> "DNA: 3D double/multi helix with energy rungs; Tornado: swirling 3D arcane funnel. Clipped in 3D by blocks";
            case HYPERCUBE -> "Tesseract: 4D hypercube rotating through 3D space; Prism: nested counter-rotating 3D sacred octahedrons";
            case SLINGRING -> "Portal: fiery Doctor Strange sling-ring with tangential spark spray; Mandala: layered Eldritch shield with rune rings and satellite discs";
            case SPARKS -> "Fountain: sparks erupt upward and arc under gravity; Shower: cascading sparks; Swirl: spinning pinwheel flinging tangential sparks";
            default -> "Black hole: dark core and a bright ring; White hole: glowing core that pushes outward; Glass: bending only";
        };
        {
            // One row of chips; when a name would be cut (four styles at GUI 4) they wrap into two columns.
            int cols = styles.size();
            int widest = 0;
            for (String n : names)
                widest = Math.max(widest, this.font.width(n));
            if (cols > 2 && widest + 8 > w / cols - 2)
                cols = 2;
            for (int i = 0; i < styles.size(); i++) {
                String st = styles.get(i);
                int c = i % cols, row = i / cols;
                int px = x + c * w / cols, pw = x + (c + 1) * w / cols - px - 2;
                chip(g, mx, my, px, y + row * (ROW + 2), pw, names[i], st.equals(layer.id()), () -> {
                    if (st.equals(layer.id()))
                        return;
                    this.editor.creatorPushUndo();
                    this.editor.creatorUpdateLayer(sel, l -> l.withContent(l.kind(), st, l.props(), l.data()));
                }).tooltip = "Style: " + names[i] + ". " + styleTip;
            }
            y += ((styles.size() + cols - 1) / cols) * (ROW + 2);
        }
        if (kind == HologramLayer.Kind.SKYBOX)
            return skyboxRows(g, mx, my, layer, sel, x, y, w);
        if (HologramLens.volumetric(layer)) {
            y = volumetricSlider(g, mx, my, layer, sel, x, y, w, "Reach", HologramLens.FIELD, "Distance the light travels along the part's local downward axis.");
            y = volumetricSlider(g, mx, my, layer, sel, x, y, w, "Half-width", HologramLens.CORE, "Radius of the beam in blocks before scaling. On a cone this is the radius at full reach.");
            y = volumetricSlider(g, mx, my, layer, sel, x, y, w, "Haze density", HologramLens.STRENGTH, "How strongly the air scatters the light.");
            y = volumetricSlider(g, mx, my, layer, sel, x, y, w, "Edge softness", HologramLens.HALO, "How gradually light fades at the outside edge of the beam.");
            return swatches(g, mx, my, layer, sel, x, y, w, "Colour", HologramLens.COLOR, HologramLens.defaultColor(kind), false, "Colour of the light in the air.");
        }
        {
            // Global boundary shape: Circle, Square, Diamond, Hexagon, Star, Arch.
            String curShape = HologramLens.shape(layer);
            String shapeName = switch (curShape) {
                case "square" -> "Square";
                case "diamond" -> "Diamond";
                case "hex" -> "Hexagon";
                case "star" -> "Star";
                case "arch" -> "Arch";
                default -> "Circle";
            };
            chip(g, mx, my, x, y, w - 2, "Shape: " + shapeName + " ▸", !"circle".equals(curShape), () -> {
                int i = HologramLens.SHAPES.indexOf(curShape);
                String next = HologramLens.SHAPES.get(Math.floorMod(i + dir(), HologramLens.SHAPES.size()));
                this.editor.creatorPushUndo();
                this.editor.creatorUpdateLayer(sel, l -> {
                    java.util.Map<String, String> m = new java.util.LinkedHashMap<>(l.props());
                    if ("circle".equals(next))
                        m.remove(HologramLens.SHAPE);
                    else
                        m.put(HologramLens.SHAPE, next);
                    return l.withContent(l.kind(), l.id(), m, l.data());
                });
            }).cyc().tooltip = "Shape: Circle, Square, Diamond, Hexagon, Star or Arch. Reshapes the effect's boundary (right-click steps back).";
            y += ROW + 2;
        }
        if (kind.ordinal() >= HologramLayer.Kind.VORTEX.ordinal())
            return newScreenFxSliders(g, mx, my, layer, sel, x, y, w);
        float[] r;
        if (kind == HologramLayer.Kind.LENS && !"glass".equals(layer.id())) {
            r = HologramLens.range(HologramLens.CORE);
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Core", HologramLens.CORE, HologramLens.def(kind, HologramLens.CORE),
                    r[0], r[1], 0.05F, "Core radius in blocks (times the size): the dark or glowing middle.");
        }
        r = HologramLens.range(HologramLens.FIELD);
        y = propSlider(g, mx, my, layer, sel, x, y, w, kind == HologramLayer.Kind.RIPPLE ? "Reach" : "Field",
                HologramLens.FIELD, HologramLens.def(kind, HologramLens.FIELD), r[0], r[1], 0.1F,
                kind == HologramLayer.Kind.RIPPLE ? "How far the ring travels, in blocks (times the size)."
                        : "Radius of the bending, in blocks (times the size). Nothing outside it changes.");
        r = HologramLens.range(HologramLens.STRENGTH);
        y = propSlider(g, mx, my, layer, sel, x, y, w, "Strength", HologramLens.STRENGTH, HologramLens.def(kind, HologramLens.STRENGTH),
                r[0], r[1], 0.05F, "How hard the picture bends. 0 = not at all.");
        r = HologramLens.range(HologramLens.HALO);
        y = propSlider(g, mx, my, layer, sel, x, y, w, kind == HologramLayer.Kind.LENS ? "Ring glow" : "Glow", HologramLens.HALO,
                HologramLens.def(kind, HologramLens.HALO), r[0], r[1], 0.05F,
                kind == HologramLayer.Kind.LENS ? "Brightness of the bright ring around the core." : "How much the effect lights up. 0 = clear.");
        y = swatches(g, mx, my, layer, sel, x, y, w, "Colour", HologramLens.COLOR, HologramLens.defaultColor(kind), false,
                "Colour of the ring and glow");
        if (kind == HologramLayer.Kind.LENS) {
            r = HologramLens.range(HologramLens.ROT);
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Swirl", HologramLens.ROT, HologramLens.def(kind, HologramLens.ROT),
                    r[0], r[1], 0.05F, "Twists the bent picture and turns the ring (negative = the other way). Spin adds to it.");
        }
        r = HologramLens.range(HologramLens.SPEED);
        y = propSlider(g, mx, my, layer, sel, x, y, w, "Speed", HologramLens.SPEED, HologramLens.def(kind, HologramLens.SPEED),
                r[0], r[1], 0.05F, "Animation speed (x).");
        if (kind != HologramLayer.Kind.HAZE) {
            r = HologramLens.range(HologramLens.PULSE);
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Pulse", HologramLens.PULSE, HologramLens.def(kind, HologramLens.PULSE),
                    r[0], r[1], 0.05F, "Throbs the strength in and out. 0 = steady.");
        }
        return y;
    }

    /**
     * Sliders of the screen effects added in 1.99 (vortex .. pixelate): field, strength, the kind's own option
     * ({@link HologramLens#COUNT}), glow + colour where the kind lights up, turn where it rotates, speed, pulse.
     */
    private int skyboxRows(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        boolean dome = "dome".equals(layer.id());
        boolean hasPanorama = HologramSkybox.PANORAMAS.stream().anyMatch(layer.props()::containsKey);
        boolean panorama = !"generated".equals(layer.props().get("skysource"));
        chip(g, mx, my, x, y, w - 2, panorama ? "Sky · Panoramas ▸" : "Sky · Generated ▸", false,
                () -> skyboxProp(sel, "skysource", panorama ? "generated" : "panoramas"))
                .tooltip = "Use captured panoramas or our live atmosphere. Empty panorama slots fall back to the live atmosphere.";
        y += ROW + 2;
        String clock = layer.props().getOrDefault("skyclock", "world");
        String clockName = switch (clock) {
            case "fixed" -> "Fixed time";
            case "loop" -> "Loop";
            default -> "Follow world";
        };
        chip(g, mx, my, x, y, w - 2, "Clock · " + clockName + " ▸", false, () -> {
            List<String> modes = List.of("world", "fixed", "loop");
            String next = modes.get(Math.floorMod(Math.max(0, modes.indexOf(clock)) + dir(), modes.size()));
            skyboxProp(sel, "skyclock", next);
        }).cyc().tooltip = "Choose a local sky clock. Right-click steps back.";
        y += ROW + 2;
        y = renderRange(g, mx, my, x, y, w);
        if (!dome) {
            int half = (w - 4) / 2;
            button(g, mx, my, x, y, half, ROW, "Pick corners", false, true, () -> skyboxWand(sel, false))
                    .tooltip = "Pick two corners in the world (up to 128 blocks) to cover a ceiling or wall.";
            button(g, mx, my, x + half + 4, y, w - half - 4, ROW, "World brush", false, true, () -> skyboxWand(sel, true))
                    .tooltip = "Paint or erase the skybox in the world. Painting outside the border auto-expands the opening.";
            y += ROW + 2;
            String mask = layer.props().get(HologramSkyMask.KEY);
            String shape = HologramLens.shape(layer);
            if (mask == null) {
                chip(g, mx, my, x, y, w - 2, "Shape · " + shape + " ▸", false, () -> {
                    var shapes = HologramLens.SHAPES;
                    skyboxProp(sel, HologramLens.SHAPE, shapes.get(Math.floorMod(shapes.indexOf(shape) + dir(), shapes.size())));
                }).cyc().tooltip = "Shape of the opening. Right-click steps back.";
                y += ROW + 2;
            }
            int maskWidth = mask == null ? w - 2 : (w - 4) * 2 / 3;
            float aspect = HologramSkybox.WIDTH.read(layer.props()) / HologramSkybox.HEIGHT.read(layer.props());
            button(g, mx, my, x, y, maskWidth, ROW, mask == null ? "Draw mask…" : "Edit mask…", mask != null, true,
                    () -> this.minecraft.setScreen(new HologramSkyMaskScreen(this, mask, aspect,
                            value -> skyboxProp(sel, HologramSkyMask.KEY, value))));
            if (mask != null)
                button(g, mx, my, x + maskWidth + 4, y, w - maskWidth - 4, ROW, "Remove", false, true,
                        () -> skyboxProp(sel, HologramSkyMask.KEY, null));
            y += ROW + 2;
        }
        for (String key : HologramSkybox.PANORAMAS) {
            boolean has = layer.props().containsKey(key);
            int buttonWidth = has ? (w - 4) * 2 / 3 : w;
            String label = key.equals(HologramSkybox.PANORAMA) ? "Start panorama" : "End panorama";
            button(g, mx, my, x, y, buttonWidth, 15, label + "…", has, true,
                    () -> this.minecraft.setScreen(new HologramAssetScreen(this.editor, this, null)
                            .chooser(hash -> skyboxProp(sel, key, hash))))
                    .tooltip = "Choose a 2:1 equirectangular image from the world's library.";
            if (has)
                button(g, mx, my, x + buttonWidth + 4, y, w - buttonWidth - 4, 15, "Remove", false, true,
                        () -> skyboxProp(sel, key, null));
            y += 18;
        }
        for (HologramSkybox.Slider setting : List.of(HologramSkybox.WIDTH, HologramSkybox.HEIGHT, HologramSkybox.OPACITY,
                HologramSkybox.FEATHER, HologramSkybox.CLOUDS, HologramSkybox.DRIFT, HologramSkybox.YAW,
                HologramSkybox.TIME, HologramSkybox.START, HologramSkybox.END, HologramSkybox.PERIOD)) {
            if (dome && setting == HologramSkybox.HEIGHT || !"loop".equals(clock) && setting == HologramSkybox.PERIOD
                    || !"fixed".equals(clock) && setting == HologramSkybox.TIME
                    || !"loop".equals(clock) && !(panorama && hasPanorama)
                    && (setting == HologramSkybox.START || setting == HologramSkybox.END))
                continue;
            HologramSkybox.Slider control = dome && setting == HologramSkybox.WIDTH ? HologramSkybox.DIAMETER : setting;
            y = propSlider(g, mx, my, layer, sel, x, y, w, control.label(), control.key(), control.initial(),
                    control.min(), control.max(), control.step(), control.tooltip());
        }
        return swatches(g, mx, my, layer, sel, x, y, w, "Sky tint", HologramLens.COLOR, HologramLens.defaultColor(layer.kind()),
                false, "Tint applied to both generated and captured skies.");
    }

    private void skyboxWand(int sel, boolean brush) {
        HologramSkyWand.begin(this, this.editor.current(), sel, brush, layer -> {
            this.editor.creatorPushUndo();
            this.editor.creatorUpdateLayerOnly(sel, previous -> layer);
        });
    }

    private void skyboxProp(int sel, String key, @Nullable String value) {
        this.editor.creatorPushUndo();
        this.editor.creatorUpdateLayer(sel, layer -> {
            Map<String, String> props = new java.util.HashMap<>(layer.props());
            if (value == null)
                props.remove(key);
            else
                props.put(key, value);
            return layer.withProps(props);
        });
    }

    private int volumetricSlider(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w,
                                 String label, String key, String tooltip) {
        float[] range = HologramLens.range(key);
        return propSlider(g, mx, my, layer, sel, x, y, w, label, key, HologramLens.def(layer, key),
                range[0], range[1], 0.05F, tooltip);
    }

    private int newScreenFxSliders(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        HologramLayer.Kind kind = layer.kind();
        float[] r = HologramLens.range(HologramLens.FIELD);
        y = propSlider(g, mx, my, layer, sel, x, y, w, "Field", HologramLens.FIELD, HologramLens.def(kind, HologramLens.FIELD),
                r[0], r[1], 0.1F, "Radius of the effect, in blocks (times the size). Nothing outside it changes.");
        String strengthTip = switch (kind) {
            case VORTEX -> "How far the middle is twisted. 0 = not at all.";
            case CHROMA -> "How far the colours split. 0 = not at all.";
            case GLITCH -> "How far strips and blocks jump, and how often. 0 = calm.";
            case ZOOM -> "Length of the streaks. 0 = none.";
            case FROST -> "How blurry and grainy. 0 = clear glass.";
            case TINT -> "How much of the colour change shows (1 = all of it).";
            case KALEIDO -> "How much of the mirrored picture shows (1 = all of it).";
            case SHIMMER -> "How hard the air shakes. 0 = still.";
            case CAUSTICS -> "Strength of the water tint and wobble. 0 = clear.";
            case SCANNER -> "How much of the scanner look shows (1 = all of it). Night vision also brightens dark scenes.";
            case RAIN -> "How far the drops bend the picture and how blurry the glass is. 0 = clear.";
            case SHIELD -> "Brightness of the shell and how much the rim bends the picture.";
            case LIGHTNING -> "How bright the flash is. 0 = no flash.";
            case VHS -> "VHS: how far the tape shakes and smears; Anaglyph: how far red and cyan split.";
            case GODRAYS -> "Brightness of the light shafts. 0 = off.";
            case SONAR -> "Brightness of the 3D sonar pulse. 0 = off.";
            case FLARE -> "Brightness of the lens flare and streaks. 0 = off.";
            case MIST -> "Thickness of the volumetric mist. 0 = clear.";
            case AURORA -> "Brightness of the aurora ribbons. 0 = off.";
            case STARFIELD -> "How deeply the cosmic window replaces the background.";
            case BUBBLE -> "Brightness of the iridescent shell and rim bend.";
            case RIFT -> "Brightness and pull strength of the dimensional rift.";
            case AETHER -> "Brightness of the wisps and their trails.";
            case ARC -> "Brightness of the crackling lightning arcs.";
            case ENCHANT -> "Brightness of the mana streams or mandala bloom.";
            case ORRERY -> "Brightness of the 3D rotating rings and core.";
            case ORB -> "Brightness of the 3D volumetric orb and contact seam.";
            case HELIX -> "Brightness of the 3D spiraling strands or funnel.";
            case HYPERCUBE -> "Brightness of the 3D/4D edges and vertex nodes.";
            case SLINGRING -> "Brightness of the fiery sling ring or Eldritch shield.";
            case SPARKS -> "Brightness of the flying sparks and trails.";
            default -> "Pixel size (x): 1 = as many as Cells says, 2 = twice as big.";
        };
        r = HologramLens.range(HologramLens.STRENGTH);
        y = propSlider(g, mx, my, layer, sel, x, y, w, "Strength", HologramLens.STRENGTH, HologramLens.def(kind, HologramLens.STRENGTH),
                r[0], r[1], 0.05F, strengthTip);
        String countTip = switch (kind) {
            case VORTEX -> "Number of glowing spiral arms (needs some Glow).";
            case CHROMA -> "Burst: number of rays the split follows. Tear: number of bands.";
            case GLITCH -> "Number of strips (Slices) or squares across (Blocks).";
            case ZOOM -> "Samples along each streak: more is smoother, a little slower.";
            case FROST -> "Size of the frost grain, in pixels.";
            case TINT -> "Colour steps: low = poster look, 32 = smooth.";
            case KALEIDO -> "Number of mirrored wedges.";
            case SHIMMER -> "Wavelengths across the field: more = tighter ripples.";
            case CAUSTICS -> "Caustic cells across the field: more = a finer web of light.";
            case SCANNER -> "Film grain amount.";
            case RAIN -> "Drops across the field: more = smaller drops.";
            case SHIELD -> "Hexagons around the dome (Hex) or energy bands (Energy).";
            case LIGHTNING -> "Seconds between strikes (at Speed 1); the moment of each strike varies.";
            case VHS -> "VHS: number of tracking bands that jump sideways. Anaglyph: 3D depth (8 = normal).";
            case GODRAYS -> "Number of light shafts radiating from the centre.";
            case SONAR -> "Number of 3D rings travelling outward at once.";
            case FLARE -> "Number of bokeh ghost rings along the flare axis.";
            case MIST -> "Swirl detail of the mist clouds.";
            case AURORA -> "Number of overlapping aurora or plasma ribbons.";
            case STARFIELD -> "Star density across the parallax layers.";
            case BUBBLE -> "Swirl scale of the rainbow thin-film sheen.";
            case RIFT -> "Number of jagged bends along the spatial tear.";
            case AETHER -> "Number of orbiting wisps or fireflies.";
            case ARC -> "Number of crackling lightning bolts.";
            case ENCHANT -> "Number of mana streams or lotus petals.";
            case ORRERY -> "Number of nested 3D rotating rings.";
            case ORB -> "Volumetric plasma swirl detail.";
            case HELIX -> "Number of 3D spiraling strands.";
            case HYPERCUBE -> "4D perspective depth of the hypercube.";
            case SLINGRING -> "Portal: spark spray density. Mandala: number of orbiting satellite discs.";
            case SPARKS -> "Number of discrete flying sparks.";
            default -> "Pixels across the effect: fewer = bigger blocks.";
        };
        r = HologramLens.range(kind, HologramLens.COUNT);
        y = propSlider(g, mx, my, layer, sel, x, y, w, HologramLens.countLabel(kind), HologramLens.COUNT,
                HologramLens.def(kind, HologramLens.COUNT), r[0], r[1], 1.0F, countTip);
        String glowLabel = switch (kind) {
            case VORTEX -> "Arm glow";
            case ZOOM -> "Flash";
            case FROST -> "Frost white";
            case TINT -> "Colour mix";
            case KALEIDO -> "Rim glow";
            case SHIMMER -> "Warm glow";
            case CAUSTICS -> "Light bands";
            case SCANNER -> "Bloom";
            case RAIN -> "Shine";
            case SHIELD -> "Glow";
            case LIGHTNING -> "Bolts";
            case VHS -> "Jitter line";
            case GODRAYS -> "Glow";
            case SONAR -> "Glow";
            case FLARE -> "Glow";
            case MIST -> "Glow";
            case AURORA -> "Glow";
            case STARFIELD -> "Rim glow";
            case BUBBLE -> "Rim glow";
            case RIFT -> "Rim glow";
            case AETHER -> "Glow";
            case ARC -> "Glow";
            case ENCHANT -> "Glow";
            case ORRERY -> "Glow";
            case ORB -> "Rim glow";
            case HELIX -> "Glow";
            case HYPERCUBE -> "Glow";
            case SLINGRING -> "Glow";
            case SPARKS -> "Glow";
            default -> null;
        };
        if (glowLabel != null) {
            r = HologramLens.range(HologramLens.HALO);
            y = propSlider(g, mx, my, layer, sel, x, y, w, glowLabel, HologramLens.HALO, HologramLens.def(kind, HologramLens.HALO),
                    r[0], r[1], 0.05F, glowTip(kind));
            if (kind != HologramLayer.Kind.VHS)
                y = swatches(g, mx, my, layer, sel, x, y, w, "Colour", HologramLens.COLOR, HologramLens.defaultColor(kind), false,
                        kind == HologramLayer.Kind.TINT ? "Tint of the Mono style"
                                : kind == HologramLayer.Kind.SCANNER ? "Tint of the night-vision picture"
                                : kind == HologramLayer.Kind.CAUSTICS ? "Colour of the water"
                                : kind == HologramLayer.Kind.LIGHTNING ? "Colour of the flash"
                                : "Colour of the glow");
        }
        if (kind == HologramLayer.Kind.VORTEX || kind == HologramLayer.Kind.KALEIDO
                || kind == HologramLayer.Kind.GODRAYS || kind == HologramLayer.Kind.FLARE
                || kind == HologramLayer.Kind.STARFIELD
                || kind == HologramLayer.Kind.RIFT || kind == HologramLayer.Kind.AETHER
                || kind == HologramLayer.Kind.ARC || kind == HologramLayer.Kind.ENCHANT
                || kind == HologramLayer.Kind.ORRERY || kind == HologramLayer.Kind.ORB
                || kind == HologramLayer.Kind.HELIX || kind == HologramLayer.Kind.HYPERCUBE
                || kind == HologramLayer.Kind.SLINGRING || kind == HologramLayer.Kind.SPARKS) {
            r = HologramLens.range(HologramLens.ROT);
            String turnTip = switch (kind) {
                case VORTEX -> "Turns the swirl and its arms (negative = the other way). Spin adds to it.";
                case GODRAYS -> "Turns the light shafts or spotlight beam (negative = the other way). Spin adds to it.";
                case FLARE -> "Turns the anamorphic streak or starburst (negative = the other way). Spin adds to it.";
                case STARFIELD -> "Turns the starfield slowly (negative = the other way). Spin adds to it.";
                case RIFT -> "Tilts the dimensional rift angle (negative = the other way). Spin adds to it.";
                case AETHER -> "Rotates the wisp orbits (negative = the other way). Spin adds to it.";
                case ARC -> "Rotates the lightning arcs or tethers (negative = the other way). Spin adds to it.";
                case ENCHANT -> "Turns the mana vortex or lotus (negative = the other way). Spin adds to it.";
                case ORRERY -> "Rotates the 3D gyroscope frame (negative = the other way). Spin adds to it.";
                case ORB -> "Rotates the 3D plasma or crystal core (negative = the other way). Spin adds to it.";
                case HELIX -> "Tilts the 3D helix axis (negative = the other way). Spin adds to it.";
                case HYPERCUBE -> "Rotates the 4D hypercube or prism (negative = the other way). Spin adds to it.";
                case SLINGRING -> "Turns the sling ring or mandala (negative = the other way). Spin adds to it.";
                case SPARKS -> "Tilts the spark fountain, shower or swirl (negative = the other way). Spin adds to it.";
                default -> "Turns the wedges (negative = the other way). Spin adds to it.";
            };
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Turn", HologramLens.ROT, HologramLens.def(kind, HologramLens.ROT),
                    r[0], r[1], 0.05F, turnTip);
        }
        r = HologramLens.range(HologramLens.SPEED);
        y = propSlider(g, mx, my, layer, sel, x, y, w, "Speed", HologramLens.SPEED, HologramLens.def(kind, HologramLens.SPEED),
                r[0], r[1], 0.05F, "Animation speed (x).");
        r = HologramLens.range(HologramLens.PULSE);
        y = propSlider(g, mx, my, layer, sel, x, y, w, "Pulse", HologramLens.PULSE, HologramLens.def(kind, HologramLens.PULSE),
                r[0], r[1], 0.05F, "Throbs the strength in and out. 0 = steady.");
        return y;
    }

    private static String glowTip(HologramLayer.Kind kind) {
        return switch (kind) {
            case TINT -> "Mono only: how much Colour tints the grey. 0 = plain grey.";
            case SHIMMER -> "Forge only: warm glow at the bottom of the field. 0 = none.";
            case CAUSTICS -> "Brightness of the moving light bands. 0 = tint only.";
            case SCANNER -> "How much bright spots glow (bloom). 0 = none.";
            case RAIN -> "Highlights on the drops and a faint mist. 0 = none.";
            case SHIELD -> "Brightness of the hexagons or bands, the rim and the line where walls touch the dome.";
            case LIGHTNING -> "Storm only: brightness of the bolt. 0 = no bolt.";
            case VHS -> "VHS only: the bright noisy line that creeps up the picture. 0 = none.";
            default -> "How much the effect lights up in its Colour. 0 = none.";
        };
    }

    /** Dev checks: the notice line the screen-effect inspector drew last frame (null when none). */
    private String drawnScreenFxNote;

    public String devScreenFxNote() {
        return this.drawnScreenFxNote;
    }

    // ------------------------------------------------------------------ text layers

    private static final String[] TEXT_COLOURS = { "FFFFFF", "FFD84A", "FF8A00", "FF3030", "FF2AA0", "B050FF", "4A7BFF",
            "2AF0FF", "30FF70", "9A6A38", "2B1A0C", "0A0A14" };

    private int tagColour;
    private boolean backward;

    /** Which way a cycling control steps: back on Shift or a right click. */
    private int dir() {
        return this.backward || hasShiftDown() ? -1 : 1;
    }

    /** Wraps the text box's selection (or all of the text when nothing is selected) in a tag pair. */
    /** Wraps the selected words in a colour tag; the text box's responder turns that into one undo step. */
    private void colourSelection(String hex) {
        String selected = this.textBox.getHighlighted();
        if (selected.isEmpty())
            return;
        if (!textCodes) {
            int rgb = Integer.parseInt(hex, 16);
            styleLetters(s -> new HologramTextMarkup.Style(rgb, s.edge(), s.fx()));
            return;
        }
        this.editor.creatorPushUndo();
        this.textUndoMs = System.currentTimeMillis();
        this.textBox.insertText("[c=" + hex + "]" + selected + "[/c]");
    }

    /** Restyles the selected letters, or all of them, as one undo step. The selection stays, for the next style. */
    private void styleLetters(java.util.function.UnaryOperator<HologramTextMarkup.Style> with) {
        int cursor = this.textBox.getCursorPosition();
        int other = ((dev.watdafawx.foxstweaks.mixin.EditBoxSelectionAccessor) this.textBox).foxstweaks$highlightPos();
        String raw = HologramTextEdit.of(this.textRaw).restyle(Math.min(cursor, other), Math.max(cursor, other), with).raw();
        if (raw.length() > HologramText.MAX_TEXT || raw.equals(this.textRaw))
            return;
        this.editor.creatorPushUndo();
        this.textUndoMs = System.currentTimeMillis();
        setTextRaw(raw);
    }

    private void wrapText(String open, String close) {
        String selected = this.textBox.getHighlighted();
        if (selected.isEmpty())
            this.textBox.setValue(open + this.textBox.getValue() + close);
        else
            this.textBox.insertText(open + selected + close);
    }

    private void textHeading(GuiGraphics g, String title, int x, int y) {
        g.drawString(this.font, title, x, y + 1, MUTED, false);
    }

    /** Width of the label column in front of a row of segments or swatches. */
    private static final int LABEL_W = 40;
    private static final String[] TEXT_TABS = { "Text", "Motion", "Letters", "Board", "Extras" };
    /** The open text tab; static so it survives reopening the Creator and switching layers. */
    private static int textTab;

    public void devTextTab(int tab) {
        textTab = Mth.clamp(tab, 0, TEXT_TABS.length - 1);
    }

    private static boolean flagOn(HologramLayer layer, String key, String def) {
        String v = layer.props().getOrDefault(key, def);
        return "1".equals(v) || "true".equalsIgnoreCase(v);
    }

    private static boolean isSet(HologramLayer layer, String key, String none) {
        String v = layer.props().getOrDefault(key, none);
        return !v.isEmpty() && !v.equalsIgnoreCase(none);
    }

    /**
     * One choice of several shown at once (a segmented control): the current one lit, a click picks another. Laid out
     * {@code cols} to a row after an optional label. Tooltips read "{@code Label: value}" so a dev check can press them.
     */
    private int seg(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w, String label,
                    String key, String def, String[] values, String[] names, int cols, String tip) {
        String cur = layer.props().getOrDefault(key, def);
        int lw = label == null ? 0 : LABEL_W;
        if (label != null)
            g.drawString(this.font, this.font.plainSubstrByWidth(label, LABEL_W - 2), x, y + 3, MUTED, false);
        int cx = x + lw, all = w - lw;
        int rows = (values.length + cols - 1) / cols;
        for (int i = 0; i < values.length; i++) {
            int r = i / cols, k = i % cols;
            int px = cx + k * all / cols, pw = cx + (k + 1) * all / cols - px - 2;
            String v = values[i];
            boolean on = v.equalsIgnoreCase(cur);
            Hit h = chip(g, mx, my, px, y + r * (ROW + 1), pw, names == null ? v : names[i], on, () -> {
                if (v.equalsIgnoreCase(layer.props().getOrDefault(key, def)))
                    return;
                this.editor.creatorPushUndo();
                setProp(sel, key, v);
            });
            h.tooltip = (label == null ? key : label) + ": " + (v.isEmpty() ? "none" : v) + (tip == null ? "" : ". " + tip);
        }
        return y + rows * (ROW + 1) + 1;
    }

    private int seg(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w, String label,
                    String key, String def, String values, String names, int cols, String tip) {
        return seg(g, mx, my, layer, sel, x, y, w, label, key, def, values.split("\\|", -1),
                names == null ? null : names.split("\\|", -1), cols, tip);
    }

    /** A row of on/off chips: {label, key, default, tooltip} each. */
    private int toggles(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w, String[]... flags) {
        for (int i = 0; i < flags.length; i++) {
            String[] f = flags[i];
            int px = x + i * w / flags.length, pw = x + (i + 1) * w / flags.length - px - 2;
            boolean on = flagOn(layer, f[1], f[2]);
            chip(g, mx, my, px, y, pw, f[0], on, () -> {
                this.editor.creatorPushUndo();
                setProp(sel, f[1], flagOn(layer, f[1], f[2]) ? "0" : "1");
            }).tooltip = f[0] + " (on/off). " + f[3];
        }
        return y + ROW + 2;
    }

    /** A row of colour swatches; {@code none} adds a first "no colour" swatch that clears the prop. */
    private int swatches(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w, String label,
                         String key, String def, boolean none, String tip) {
        String cur = layer.props().getOrDefault(key, def);
        // With words selected in the text box the main colour row colours just those words ([c=..] tag).
        boolean word = key.equals("color") && !none && this.textVisible && !this.textBox.getHighlighted().isEmpty();
        if (word) {
            label = "Word";
            cur = "";
        }
        g.drawString(this.font, this.font.plainSubstrByWidth(label, LABEL_W - 2), x, y + 3, word ? GOLD : MUTED, false);
        int n = TEXT_COLOURS.length + (none ? 1 : 0);
        // A screen effect has no COLOUR section, so its colour row ends in the popover button for any other colour.
        boolean custom = layer.kind().screenEffect() && key.equals(HologramLens.COLOR);
        int cx = x + LABEL_W, all = w - LABEL_W;
        if (custom) {
            all -= 18;
            int rgb = parseHex(cur, parseHex(def, 0xFFFFFF));
            this.colourTarget = new ColourTarget(rgb, c -> setProp(sel, key, String.format(Locale.ROOT, "%06X", c)), -1, y);
            colourButton(g, mx, my, cx + all + 2, y + 1, 16, ROW - 3, rgb, "…");
        }
        for (int i = 0; i < n; i++) {
            String v = none ? (i == 0 ? "" : TEXT_COLOURS[i - 1]) : TEXT_COLOURS[i];
            int px = cx + i * all / n, pw = cx + (i + 1) * all / n - px - 1;
            boolean on = v.equalsIgnoreCase(cur);
            boolean hover = mx >= px && mx < px + pw && my >= y && my < y + ROW - 1;
            if (v.isEmpty()) {
                g.fill(px, y + 1, px + pw, y + ROW - 2, SURFACE);
                g.drawString(this.font, "×", px + (pw - this.font.width("×")) / 2, y + 3, on ? ACCENT : MUTED, false);
            } else {
                g.fill(px, y + 1, px + pw, y + ROW - 2, 0xFF000000 | Integer.parseInt(v, 16));
            }
            if (on)
                outline(g, px - 1, y, pw + 2, ROW - 1, 0xFFFFFFFF);
            else if (hover)
                outline(g, px, y + 1, pw, ROW - 3, hair(0x90));
            Hit h = hit(px, y, pw, ROW - 1);
            if (word) {
                h.click = () -> colourSelection(v);
                h.tooltip = "Word: #" + v + ". Colours the selected words only";
                continue;
            }
            h.click = () -> {
                this.editor.creatorPushUndo();
                setProp(sel, key, v);
            };
            h.tooltip = label + ": " + (v.isEmpty() ? "none" : "#" + v) + (tip == null ? "" : ". " + tip);
        }
        return y + ROW + 1;
    }

    /** Text field, look presets and every setting of a TEXT layer, split over tabs so only what matters shows. */
    private int renderTextShape(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        {
            chip(g, mx, my, x, y, w, "All styles (" + HologramText.presets().size() + ") ▸", this.simpleLooks, () -> toggleSide(true))
                    .tooltip = "All styles (on/off): every text style as a picture, in a panel on the right";
            y += ROW + 2;
            int hw = (w - 2) / 2;
            chip(g, mx, my, x, y, hw, "+ Save style", false, () -> saveLook(layer, sel)).tooltip = "Save style: keep this text style for any sign";
            chip(g, mx, my, x + hw + 2, y, w - hw - 2, "↻ Reload styles", false, () -> {
                HologramLooks.reload();
                lookNotice("Reloaded " + HologramText.presets().size() + " styles");
            }).tooltip = "Reload styles from the styles folders";
            y += ROW + 3;
            if (System.currentTimeMillis() < lookNoticeUntil) {
                g.drawString(this.font, this.font.plainSubstrByWidth(lookNotice, w), x, y, ACCENT, false);
                y += 10;
            }
        }

        y = slotCards(g, mx, my, layer, sel, x, y, w);

        // tabs; a dot marks a tab that has something switched on
        boolean[] busy = {
                false,
                isSet(layer, "scroll", "none") || isSet(layer, "fx", "none") || isSet(layer, "bsync", "none"),
                isSet(layer, "lfx", "none") || HologramTextMarkup.parse(layer.id()).tagged,
                isSet(layer, "bg", "none") || isSet(layer, "frame", "none"),
                isSet(layer, "badge", "") || isSet(layer, "matrix", "none") || isSet(layer, "mount", "none") };
        // Widths follow the labels (a "•" marker made "Letters" wider than an equal share at narrow dock widths).
        int[] tabW = new int[TEXT_TABS.length];
        int tabSum = 0;
        for (int i = 0; i < TEXT_TABS.length; i++)
            tabSum += tabW[i] = this.font.width(TEXT_TABS[i] + "•") + 8;
        int tabX = 0;
        for (int i = 0; i < TEXT_TABS.length; i++) {
            int tab = i;
            int px = x + tabX * w / tabSum;
            tabX += tabW[i];
            int pw = x + tabX * w / tabSum - px - 1;
            chip(g, mx, my, px, y, pw, TEXT_TABS[i] + (busy[i] && textTab != i ? "•" : ""), textTab == i,
                    () -> textTab = tab).tooltip = "Tab: " + TEXT_TABS[i];
        }
        y += ROW + 4;

        switch (textTab) {
            case 0 -> y = textPage(g, mx, my, layer, sel, x, y, w);
            case 1 -> y = motionTab(g, mx, my, layer, sel, x, y, w);
            case 2 -> y = lettersTab(g, mx, my, layer, sel, x, y, w);
            case 3 -> y = boardTab(g, mx, my, layer, sel, x, y, w);
            default -> y = moreTab(g, mx, my, layer, sel, x, y, w);
        }
        return y;
    }


    private int textPage(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        y = seg(g, mx, my, layer, sel, x, y, w, "Font", "font", "sans", "mc|sans|block|serif|mono|script|round|tube",
                "Minecraft|Sans|Block|Serif|Mono|Script|Round|Tube", Math.min(4, fontCols(w)), "Minecraft is the game's own font, the same on every computer. Tube draws every letter as one bent glass neon tube");
        {
            String fk = layer.props().getOrDefault("font", "sans");
            boolean custom = HologramFonts.isCustom(fk);
            String lbl = custom ? ellipsize(HologramFonts.displayName(fk), w - LABEL_W - 60) : "More fonts…";
            g.drawString(this.font, "More", x, y + 3, MUTED, false);
            chip(g, mx, my, x + LABEL_W, y, w - LABEL_W, lbl, custom, () -> openSide(false)).tooltip =
                    "More fonts: Google Fonts, fonts installed on this PC, or font files in config/foxstweaks/fonts";
            y += ROW + 1;
        }
        y = propSlider(g, mx, my, layer, sel, x, y, w, "Width", "fsx", 1.0F, 0.5F, 2.0F, 0.02F,
                "Letter width: below 1 squeezes the letters (tall station lettering), above 1 widens them.");
        y = propSlider(g, mx, my, layer, sel, x, y, w, "Worn", "worn", 0.0F, 0.0F, 1.0F, 0.05F,
                "Chips and scuffs in the letters, like old paint.");
        y = seg(g, mx, my, layer, sel, x, y, w, "Relief", "rel", "none", "none|emboss|engrave", "Flat|Raised|Carved", 3,
                "Raised letters catch the light on top and shade underneath, like embossed metal; carved ones the other way round");
        if (isSet(layer, "rel", "none"))
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Depth", "rlf", 0.6F, 0.0F, 1.0F, 0.05F,
                    "How strong the light and shade on the letter edges are.");
        boolean stacked = layer.props().getOrDefault("dir", "h").startsWith("v");
        y = seg(g, mx, my, layer, sel, x, y, w, "Flow", "dir", "h", "h|v", "→ Across|↓ Down", 2,
                "Down stacks the letters top to bottom; each line becomes a column");
        y = seg(g, mx, my, layer, sel, x, y, w, stacked ? "Column" : "Align", "align", "center", "left|center|right",
                stacked ? "Top|Middle|Bottom" : "Left|Centre|Right", 3, stacked ? "Where a short column sits" : null);
        if (HologramProcedural.num(layer, "h", 0.0F, 0.0F, 12.0F) > 0.0F)
            y = seg(g, mx, my, layer, sel, x, y, w, "V-align", "valign", "middle", "top|middle|bottom", "Top|Middle|Bottom", 3,
                    "Where the text sits in a board taller than it");
        y = toggles(g, mx, my, layer, sel, x, y, w,
                new String[] { "Bold", "b", "1", "Heavier letters" }, new String[] { "Italic", "i", "0", "Slanted letters" },
                new String[] { "Shadow", "shadow", "0", "A drop shadow" }, new String[] { "Neon", "neon", "0", "A bright core in each stroke" });
        y = seg(g, mx, my, layer, sel, x, y, w, "Fill", "fill", "solid", "solid|gradient|rainbow", "Solid|Gradient|Rainbow", 3, null);
        String fill = layer.props().getOrDefault("fill", "solid");
        if (!fill.equals("rainbow"))
            y = swatches(g, mx, my, layer, sel, x, y, w, fill.equals("gradient") ? "Top" : "Colour", "color", "FFFFFF", false, null);
        if (fill.equals("gradient"))
            y = swatches(g, mx, my, layer, sel, x, y, w, "Bottom", "color2", "FF2AA0", false, null);
        y = swatches(g, mx, my, layer, sel, x, y, w, "Outline", "edge", "", true, "An outline round every letter");
        if (isSet(layer, "edge", ""))
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Outline", "edgew", 0.03F, 0.005F, 0.15F, 0.005F, "Outline thickness in blocks.");
        y = propSlider(g, mx, my, layer, sel, x, y, w, "Letter size", "size", 0.5F, 0.1F, 4.0F, 0.05F, "Letter height in blocks.");
        y = propSlider(g, mx, my, layer, sel, x, y, w, "Halo", "glow", 0.0F, 0.0F, 1.0F, 0.05F, "Halo: soft glow around the letters.");
        if (!stacked && !isSet(layer, "matrix", "none"))
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Curve", "arc", 0.0F, -300.0F, 300.0F, 10.0F,
                    "Bends the text along an arc, in degrees: positive arches it like a round shop sign, negative bends it down. Still text only (no scroll or typing).");
        y = shapeBlock(g, mx, my, layer, sel, x, y, w);
        if (stacked || layer.id().contains("\\n"))
            y = propSlider(g, mx, my, layer, sel, x, y, w, stacked ? "Spacing" : "Gap", "ls", 1.0F, 0.8F, 2.0F, 0.05F,
                    stacked ? "Space between letters down a column." : "Space between lines.");
        if (!stacked && !isSet(layer, "matrix", "none") && layer.id().contains("\\n"))
            y = lineRows(g, mx, my, layer, sel, x, y, w);
        return y;
    }

    /** A sign's parts: label, the props each one owns, and the Text tab that edits it (see {@link #slotCards}). */
    private static final String[][] SLOTS = {
            { "Font", "font,b,i,fsx,worn,rel,rlf,shadow", "0" },
            { "Ink", "fill,color,color2,edge,edgew,neon,glow", "0" },
            { "Board", "bg,bgc,bgc2,bga,round,pad", "3" },
            { "Frame", "frame,framec,framew", "3" },
            { "Shape", "wrap,facets,taper,bevel,hback,arc,holo,hlines,hspeed,hglitch", "0" },
            { "Mount", "mount,mh,mc,slab", "4" },
            { "Motion", "scroll,speed,gap,fade,fx,fxs,lfx,lfxs,lfxa,banim,bas,bsync", "1" } };
    /** One copied part per slot, kept for the session so it can be pasted onto another sign (or another hologram). A null value = "not set". */
    private static final Map<String, Map<String, String>> SLOT_CLIP = new LinkedHashMap<>();
    /** Closed by default: seven rows would push the tab strip off the screen. */
    private static boolean partsOpen;

    private static String slotSummary(HologramLayer layer, int slot) {
        Map<String, String> p = layer.props();
        return switch (SLOTS[slot][0]) {
            case "Font" -> p.getOrDefault("font", "sans") + ("1".equals(p.get("b")) ? " bold" : "") + ("1".equals(p.get("i")) ? " italic" : "");
            case "Ink" -> (flagOn(layer, "neon", "0") ? "neon " : "") + p.getOrDefault("fill", "solid") + " #" + p.getOrDefault("color", "FFFFFF");
            case "Board" -> p.getOrDefault("bg", "none");
            case "Frame" -> p.getOrDefault("frame", "none");
            case "Shape" -> shapeMode(layer) + (HologramProcedural.num(layer, "holo", 0.0F, 0.0F, 1.0F) > 0.0F ? " + holo" : "");
            case "Mount" -> p.getOrDefault("mount", "none") + (flagOn(layer, "slab", "0") ? " slab" : "");
            default -> {
                String m = isSet(layer, "scroll", "none") ? "scroll " + p.get("scroll") : "";
                if (isSet(layer, "fx", "none"))
                    m += (m.isEmpty() ? "" : " ") + p.get("fx");
                if (isSet(layer, "lfx", "none"))
                    m += (m.isEmpty() ? "" : " ") + p.get("lfx");
                yield m.isEmpty() ? "still" : m;
            }
        };
    }

    /**
     * PARTS: one row per part of the sign (font, ink, board, frame, shape, mount, motion) with its current value and Copy /
     * Paste / Reset. Copy keeps that part's props for the session; Paste writes them onto this sign (props the source did not
     * set are cleared, so the part really matches), in one undo step. A part moves between signs without touching the text or
     * anything else. Clicking the label opens the tab that edits it.
     */
    private int slotCards(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        chip(g, mx, my, x, y, w, "Parts " + (partsOpen ? "▾" : "▸") + (SLOT_CLIP.isEmpty() ? "" : "  (" + SLOT_CLIP.size() + " copied)"), partsOpen,
                () -> partsOpen = !partsOpen).tooltip = "Parts: font, ink, board, frame, shape, mount and motion. Copy one from this sign and paste it on another";
        y += ROW + 2;
        if (!partsOpen)
            return y;
        int copyW = this.font.width("Copy") + 8, pasteW = this.font.width("Paste") + 8, xW = 14;
        for (int i = 0; i < SLOTS.length; i++) {
            String name = SLOTS[i][0];
            String[] keys = SLOTS[i][1].split(",");
            int tab = Integer.parseInt(SLOTS[i][2]);
            int bx = x + w - xW;
            int px = bx - 2 - pasteW, cx = px - 2 - copyW;
            Hit lh = hit(x, y, cx - 2 - x, ROW - 1);
            lh.click = () -> textTab = tab;
            lh.tooltip = "Part " + name + ": opens its settings";
            g.drawString(this.font, name, x + 1, y + 3, MUTED, false);
            String sum = this.font.plainSubstrByWidth(slotSummary(layer, i), cx - 4 - (x + LABEL_W));
            g.drawString(this.font, sum, x + LABEL_W, y + 3, TEXT, false);
            chip(g, mx, my, cx, y, copyW, "Copy", false, () -> {
                Map<String, String> m = new LinkedHashMap<>();
                for (String k : keys)
                    m.put(k, layer.props().get(k)); // null when unset
                SLOT_CLIP.put(name, m);
            }).tooltip = "Copy " + name + ": keep this sign's " + name.toLowerCase(Locale.ROOT) + " to paste on another";
            Map<String, String> clip = SLOT_CLIP.get(name);
            chip(g, mx, my, px, y, pasteW, "Paste", clip != null, () -> {
                if (clip != null)
                    setProps(sel, clip);
            }).tooltip = "Paste " + name + (clip == null ? ": nothing copied yet" : ": " + clipSummary(clip));
            chip(g, mx, my, bx, y, xW, "×", false, () -> {
                Map<String, String> m = new LinkedHashMap<>();
                for (String k : keys)
                    m.put(k, null);
                setProps(sel, m);
            }).tooltip = "Reset " + name + ": back to the defaults";
            y += ROW + 1;
        }
        return y + 3;
    }

    private static String clipSummary(Map<String, String> clip) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : clip.entrySet())
            if (e.getValue() != null) {
                if (sb.length() > 0)
                    sb.append(", ");
                sb.append(e.getKey()).append(' ').append(e.getValue());
                if (sb.length() > 60)
                    return sb + "...";
            }
        return sb.length() == 0 ? "the defaults" : sb.toString();
    }

    private static final String[] SHAPE_MODES = { "flat", "ring", "tower" };

    /** The shape the wrap props describe: flat, a ring round the spot, or a faceted tower. */
    private static String shapeMode(HologramLayer layer) {
        if (HologramProcedural.num(layer, "wrap", 0.0F, 0.0F, 360.0F) <= 0.0F)
            return "flat";
        return HologramProcedural.num(layer, "facets", 0.0F, 0.0F, 16.0F) >= 3.0F ? "tower" : "ring";
    }

    /** Sets several props in one undo step; a null value removes the key (so a default does not eat the prop budget). */
    private void setProps(int sel, Map<String, String> changes) {
        this.editor.creatorPushUndo();
        this.editor.creatorUpdateLayer(sel, l -> {
            Map<String, String> m = new LinkedHashMap<>(l.props());
            for (Map.Entry<String, String> e : changes.entrySet()) {
                if (e.getValue() == null)
                    m.remove(e.getKey());
                else
                    m.put(e.getKey(), e.getValue());
            }
            m.remove("pre"); // no longer exactly that style
            return l.withProps(m);
        });
    }

    /** Applies a shape: one choice that sets every wrap prop it needs, instead of five sliders to line up by hand. */
    private void applyShape(int sel, String mode) {
        Map<String, String> m = new LinkedHashMap<>();
        switch (mode) {
            case "ring" -> {
                m.put("wrap", "360");
                m.put("facets", null);
                m.put("taper", null);
                m.put("bevel", null);
            }
            case "tower" -> {
                m.put("wrap", "360");
                m.put("facets", "4");
                m.put("bevel", "0.25");
                m.put("taper", "0.2");
            }
            default -> {
                m.put("wrap", null);
                m.put("facets", null);
                m.put("taper", null);
                m.put("bevel", null);
                m.put("hback", null);
            }
        }
        setProps(sel, m);
    }

    /** SHAPE: one mode chip row, then only the sliders that mode uses; HOLOGRAM: the see-through finish. */
    private int shapeBlock(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        y += 3;
        textHeading(g, "SHAPE", x, y);
        y += 11;
        String mode = shapeMode(layer);
        String[] names = { "Flat", "Ring", "Tower" };
        String[] tips = { "Flat: an ordinary sign", "Ring: wraps round whatever stands at this spot (360 degrees)",
                "Tower: flat glass panels round the spot (a square tower by default), with bevelled corners and a flare" };
        for (int i = 0; i < SHAPE_MODES.length; i++) {
            String v = SHAPE_MODES[i];
            int px = x + i * w / SHAPE_MODES.length, pw = x + (i + 1) * w / SHAPE_MODES.length - px - 2;
            chip(g, mx, my, px, y, pw, names[i], mode.equals(v), () -> {
                if (!mode.equals(v))
                    applyShape(sel, v);
            }).tooltip = "Shape: " + tips[i];
        }
        y += ROW + 2;
        if (!mode.equals("flat")) {
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Wrap", "wrap", 0.0F, 0.0F, 360.0F, 15.0F,
                    "Bends the whole text round a vertical axis at this layer's position, in degrees: 360 is a ring round whatever stands there, "
                            + "its radius set by the text's width (Scroll left + a wider Width makes it circle). From inside it reads mirrored.");
            if (mode.equals("tower"))
                y = propSlider(g, mx, my, layer, sel, x, y, w, "Facets", "facets", 0.0F, 0.0F, 12.0F, 1.0F,
                        "0 = a smooth curve. 3 or more = that many flat glass panels (4 = a square tower, 6 = a hexagon), the blocky look.");
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Taper", "taper", 0.0F, -0.8F, 0.8F, 0.05F,
                    "Makes the shape wider at the top (positive) or at the bottom (negative), like a flared tower. 0 = straight.");
            if (HologramProcedural.num(layer, "facets", 0.0F, 0.0F, 16.0F) >= 3.0F && HologramProcedural.num(layer, "wrap", 0.0F, 0.0F, 360.0F) >= 355.0F)
                y = propSlider(g, mx, my, layer, sel, x, y, w, "Bevel", "bevel", 0.0F, 0.0F, 0.45F, 0.05F,
                        "Cuts every corner with a narrow angled panel instead of a sharp edge (full ring only). 0 = sharp.");
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Back side", "hback", 0.35F, 0.0F, 1.0F, 0.05F,
                    "How bright the panels on the far side are, seen through the front (their text reads mirrored). 1 = as bright as the front, 0 = hidden.");
        }
        y = propSlider(g, mx, my, layer, sel, x, y, w, "Hologram", "holo", 0.0F, 0.0F, 1.0F, 0.1F,
                "Hologram finish: scanlines crawling up the text, a little see-through, flicker and rare sideways glitches.");
        if (HologramProcedural.num(layer, "holo", 0.0F, 0.0F, 1.0F) > 0.0F) {
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Line size", "hlines", 1.0F, 0.4F, 6.0F, 0.1F, "Scanline thickness (1 = fine).");
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Line speed", "hspeed", 1.0F, 0.0F, 4.0F, 0.1F, "How fast the scanlines crawl up (0 = still).");
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Glitch", "hglitch", 1.0F, 0.0F, 1.0F, 0.1F, "How strong the sideways glitch bursts are (0 = none).");
        }
        return y;
    }

    private static String lookNotice = "";
    private static long lookNoticeUntil;

    private static void lookNotice(String text) {
        lookNotice = text;
        lookNoticeUntil = System.currentTimeMillis() + 4000L;
    }

    /** Writes the layer's style (no text) to config/foxstweaks/looks as a new look and selects it. */
    private void saveLook(HologramLayer layer, int sel) {
        try {
            String name = HologramLooks.save(layer.id(), layer.props());
            this.editor.creatorPushUndo();
            this.editor.creatorUpdateLayer(sel, l -> {
                Map<String, String> m = new LinkedHashMap<>(l.props());
                m.put("pre", name);
                return l.withContent(l.kind(), l.id(), m, l.data());
            });
            lookNotice("Saved style '" + name + "' to config/foxstweaks/looks");
        } catch (java.io.IOException | RuntimeException e) {
            lookNotice("Could not save the style: " + e.getMessage());
        }
    }

    /** Dev check: the same as the + button, on the first layer. */
    public String devSaveLook() {
        var layer = this.editor.current().layers().get(0);
        saveLook(layer, 0);
        return lookNotice;
    }

    /** Opens or closes the "All looks" side panel, as its toggle does. */
    public void devLookGrid(boolean on) {
        if (on)
            openSide(true);
        else if (this.simpleLooks)
            closeSide();
    }

    private void applyLook(int sel, String name) {
        this.editor.creatorPushUndo();
        this.editor.creatorUpdateLayer(sel, l -> {
            Map<String, String> m = new LinkedHashMap<>(HologramText.preset(name));
            m.putAll(pictureProps(l)); // the board picture is the user's own, not part of the look
            m.put("pre", name);
            String text = HologramText.isSample(l.id()) ? HologramText.sampleFor(name) : l.id();
            return l.withContent(l.kind(), text, m, l.data());
        });
    }

    private static final String[] PICTURE_KEYS = { "bgimg", "bgfit", "bgia", "bgdim" };

    /** The layer's background picture settings (empty without a picture): kept when a look is applied. */
    private static Map<String, String> pictureProps(HologramLayer layer) {
        if (layer.props().getOrDefault("bgimg", "").isEmpty())
            return Map.of();
        Map<String, String> m = new LinkedHashMap<>();
        for (String k : PICTURE_KEYS) {
            String v = layer.props().get(k);
            if (v != null)
                m.put(k, v);
        }
        return m;
    }

    /** Every look as a small still picture of itself; a click applies it like the Look chip does. */
    private int lookTiles(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w, String pre) {
        return lookTiles(g, mx, my, layer, sel, x, y, w, pre, 3);
    }

    private int lookTiles(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w, String pre, int cols) {
        List<String> all = this.lookSearchShown ? filteredLooks() : HologramText.presets();
        int th = 30;
        if (all.isEmpty() && this.lookSearchShown)
            g.drawString(this.font, "No style matches \"" + this.lookSearch.getValue().trim() + "\"", x + 2, y + 4, MUTED, false);
        for (int i = 0; i < all.size(); i++) {
            String name = all.get(i);
            int px = x + (i % cols) * w / cols, pw = x + (i % cols + 1) * w / cols - px - 2;
            int py = y + (i / cols) * (th + 2);
            boolean on = name.equals(pre);
            boolean hover = mx >= px && mx < px + pw && my >= py && my < py + th;
            g.fill(px, py, px + pw, py + th, hover ? SURFACE_HOT : WELL);
            if (py + th > this.hitClipTop && py < this.hitClipBottom)
                HologramTextRenderer.drawPreview(g, name, pictureProps(layer), px + 2, py + 2, pw - 4, th - 12);
            String label = this.font.plainSubstrByWidth(name, pw - 4);
            g.drawString(this.font, label, px + (pw - this.font.width(label)) / 2, py + th - 9, on ? ACCENT : MUTED, false);
            if (on)
                outline(g, px, py, pw, th, ACCENT);
            else if (hover)
                outline(g, px, py, pw, th, hair(0x60));
            var src = HologramLookStore.get(name);
            if (src != null && src.source() != HologramLookStore.Source.BUILT_IN)
                g.drawString(this.font, src.source() == HologramLookStore.Source.SERVER ? "S" : "C", px + pw - 7, py + 2,
                        src.source() == HologramLookStore.Source.SERVER ? 0xFFFFC24A : 0xFF7CFFB0, false);
            Hit h = hit(px, py, pw, th);
            h.click = () -> applyLook(sel, name);
            h.tooltip = "Style tile: " + name + (src == null || src.source() == HologramLookStore.Source.BUILT_IN ? ""
                    : src.source() == HologramLookStore.Source.SERVER ? " (server look)" : " (your look, config/foxstweaks/looks)");
        }
        return y + ((all.size() + cols - 1) / cols) * (th + 2) + 3;
    }

    private static final String[] LINE_SIZES = { "0.6", "1", "1.4", "1.8" };

    /** One row per text line (up to four): its size and colour, stored as "|"-lists in lsize / lcolor. */
    private int lineRows(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        textHeading(g, "LINES", x, y);
        y += 11;
        int n = Math.min(4, layer.id().split("\\\\n", -1).length);
        String[] sizes = layer.props().getOrDefault("lsize", "").split("\\|", -1);
        String[] colours = layer.props().getOrDefault("lcolor", "").split("\\|", -1);
        String[] names = { "S", "M", "L", "XL" };
        for (int i = 0; i < n; i++) {
            int line = i;
            g.drawString(this.font, "Line " + (i + 1), x, y + 3, MUTED, false);
            String cur = i < sizes.length && !sizes[i].isBlank() ? sizes[i] : "1";
            float curF;
            try {
                curF = Float.parseFloat(cur);
            } catch (NumberFormatException e) {
                curF = 1.0F;
            }
            int cx = x + LABEL_W, all = w - LABEL_W - 24;
            for (int k = 0; k < LINE_SIZES.length; k++) {
                String v = LINE_SIZES[k];
                int px = cx + k * all / LINE_SIZES.length, pw = cx + (k + 1) * all / LINE_SIZES.length - px - 2;
                chip(g, mx, my, px, y, pw, names[k], Math.abs(curF - Float.parseFloat(v)) < 0.05F, () -> {
                    this.editor.creatorPushUndo();
                    setListProp(layer, sel, "lsize", line, v, n, "1");
                }).tooltip = "Line " + (i + 1) + " size: " + names[k];
            }
            String col = i < colours.length && !colours[i].isBlank() ? colours[i] : layer.props().getOrDefault("color", "FFFFFF");
            int rgb;
            try {
                rgb = Integer.parseInt(col.startsWith("#") ? col.substring(1) : col, 16) & 0xFFFFFF;
            } catch (NumberFormatException e) {
                rgb = 0xFFFFFF;
            }
            int sx = x + w - 22;
            g.fill(sx, y + 1, sx + 22, y + ROW - 2, 0xFF000000 | rgb);
            outline(g, sx, y, 22, ROW - 1, hair(0x60));
            int at = -1;
            for (int k = 0; k < TEXT_COLOURS.length; k++)
                if (TEXT_COLOURS[k].equalsIgnoreCase(col))
                    at = k;
            String next = TEXT_COLOURS[(at + 1) % TEXT_COLOURS.length];
            Hit h = hit(sx, y, 22, ROW - 1);
            h.click = () -> {
                this.editor.creatorPushUndo();
                setListProp(layer, sel, "lcolor", line, next, n, "");
            };
            h.tooltip = String.format(Locale.ROOT, "Line %d colour: #%06X. Click for the next colour.", i + 1, rgb);
            y += ROW + 1;
        }
        return y + 1;
    }

    private void setListProp(HologramLayer layer, int sel, String key, int index, String value, int n, String def) {
        String[] old = layer.props().getOrDefault(key, "").split("\\|", -1);
        String[] out = new String[Math.max(n, index + 1)];
        for (int i = 0; i < out.length; i++)
            out[i] = i < old.length && !old[i].isBlank() ? old[i] : def;
        out[index] = value;
        setProp(sel, key, String.join("|", out));
    }

    private int motionTab(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        textHeading(g, "WHOLE TEXT", x, y);
        y += 11;
        y = seg(g, mx, my, layer, sel, x, y, w, "Scroll", "scroll", "none", "none|left|right|up|down|bounce", "Off|←|→|↑|↓|↔", 6,
                "Slides the text through the board, like a ticker");
        String scroll = layer.props().getOrDefault("scroll", "none");
        if (!scroll.equals("none")) {
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Speed", "speed", 1.0F, 0.1F, 8.0F, 0.1F, "Blocks per second.");
            if (!scroll.equals("bounce"))
                y = propSlider(g, mx, my, layer, sel, x, y, w, "Loop", "gap", 1.0F, 0.0F, 6.0F, 0.1F, "Empty space before a ticker repeats.");
            y = toggles(g, mx, my, layer, sel, x, y, w, new String[] { "Edge fade", "fade", "1", "Text fades in and out at the board's edges" });
        }
        y = seg(g, mx, my, layer, sel, x, y, w, "Effect", "fx", "none", "none|blink|pulse|flicker|broken|type",
                "Off|Blink|Pulse|Flicker|Broken|Type", 3, "Blink, pulse and flicker fade the whole text; broken = dead neon tubes; type = typed out");
        if (isSet(layer, "fx", "none"))
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Rate", "fxs", 1.0F, 0.1F, 6.0F, 0.1F, "How fast the effect runs.");
        textHeading(g, "BOARD", x, y);
        y += 11;
        boolean tile = HologramTextRenderer.tileable(layer.props().getOrDefault("bg", "none"));
        String values = tile ? "none|shimmer|scan|breathe|chase|scroll|rise" : "none|shimmer|scan|breathe|chase";
        String names = tile ? "Off|Shine|Scan|Glow|Chase|Slide|Rise" : "Off|Shine|Scan|Glow|Chase";
        y = seg(g, mx, my, layer, sel, x, y, w, "Anim", "banim", "none", values, names, 4,
                "Shine = a sheen sweeps across; scan = a CRT refresh bar; glow = the board glows up and down; chase = lights run round the edge"
                        + (tile ? "; slide / rise move the pattern" : ""));
        if (isSet(layer, "banim", "none"))
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Speed", "bas", 1.0F, 0.1F, 6.0F, 0.1F, "Board animation speed.");
        y = seg(g, mx, my, layer, sel, x, y, w, "Music", "bsync", "none", "none|beat|bass|level", "Off|Beat|Bass|Level", 4,
                "The board flashes with music playing nearby (jukebox, music, or system audio when it is on in the audio settings); shine, scan and chase grow with it");
        return y;
    }

    private static final String[] LETTER_FX = { "Wave", "Bounce", "Shake", "Rainbow", "Drop in", "Pulse", "Typewriter", "Glitch",
            "Flip", "Fire", "Flicker", "Jelly", "Swing", "Sweep", "Zoom" };

    private int lettersTab(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        textHeading(g, "ALL LETTERS", x, y);
        y += 11;
        String[] values = new String[HologramTextMarkup.FX_NAMES.length + 1];
        String[] names = new String[values.length];
        values[0] = "none";
        names[0] = "Off";
        for (int i = 0; i < HologramTextMarkup.FX_NAMES.length; i++) {
            values[i + 1] = HologramTextMarkup.FX_NAMES[i];
            names[i + 1] = i < LETTER_FX.length ? LETTER_FX[i].replace("Typewriter", "Type").replace("Drop in", "Drop") : values[i + 1];
        }
        y = seg(g, mx, my, layer, sel, x, y, w, null, "lfx", "none", values, names, 4,
                "Moves every letter (still text only: no scroll, LED or typing)");
        if (isSet(layer, "lfx", "none") || HologramTextMarkup.parse(layer.id()).tagged) {
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Speed", "lfxs", 1.0F, 0.1F, 6.0F, 0.1F, "Speed of the letter effects.");
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Amount", "lfxa", 1.0F, 0.2F, 3.0F, 0.1F, "How far the letters move.");
        }
        textHeading(g, "SELECTED LETTERS", x, y);
        y += 11;
        String[][] tags = new String[LETTER_FX.length + 3][];
        for (int i = 0; i < LETTER_FX.length; i++)
            tags[i] = new String[] { LETTER_FX[i].replace("Typewriter", "Type").replace("Drop in", "Drop"),
                    "[" + HologramTextMarkup.FX_NAMES[i] + "]", "[/" + HologramTextMarkup.FX_NAMES[i] + "]" };
        tags[LETTER_FX.length] = new String[] { "Colour", null, "[/c]" };
        tags[LETTER_FX.length + 1] = new String[] { "Outline", null, "[/e]" };
        tags[LETTER_FX.length + 2] = new String[] { "Clear", "", "" };
        int cols = 4;
        for (int i = 0; i < tags.length; i++) {
            String[] tg = tags[i];
            int px = x + (i % cols) * w / cols, pw = x + (i % cols + 1) * w / cols - px - 2;
            int py = y + (i / cols) * (ROW + 1);
            chip(g, mx, my, px, py, pw, tg[0], false, () -> {
                if (!textCodes) {
                    int fx = tg[1] == null ? 0 : HologramTextMarkup.fxMask(tg[1].replaceAll("[\\[\\]]", ""));
                    int rgb = tg[1] == null ? Integer.parseInt(TEXT_COLOURS[this.tagColour++ % TEXT_COLOURS.length], 16) : -1;
                    styleLetters(s -> tg[2].isEmpty() ? HologramTextMarkup.PLAIN
                            : new HologramTextMarkup.Style(tg[2].equals("[/c]") ? rgb : s.color(), tg[2].equals("[/e]") ? rgb : s.edge(), s.fx() | fx));
                    return;
                }
                this.editor.creatorPushUndo();
                if (tg[1] != null && tg[1].isEmpty()) {
                    this.textBox.setValue(HologramTextMarkup.strip(this.textBox.getValue()));
                    return;
                }
                String open = tg[1];
                if (open == null) {
                    String hex = TEXT_COLOURS[this.tagColour++ % TEXT_COLOURS.length];
                    open = tg[2].equals("[/c]") ? "[c=" + hex + "]" : "[e=" + hex + "]";
                }
                wrapText(open, tg[2]);
            }).tooltip = tg[1] != null && tg[1].isEmpty()
                    ? "Clear the styles of the selected letters; of all of them with nothing selected"
                    : "Select letters in the text box, then click: wraps them in " + (tg[1] == null ? (tg[2].equals("[/c]") ? "a colour tag" : "an outline tag") + " (each click picks the next colour)" : tg[1])
                            + ". With nothing selected it wraps the whole text.";
        }
        y += ((tags.length + cols - 1) / cols) * (ROW + 1) + 2;
        return y;
    }

    private int boardTab(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        y = partGallery(g, mx, my, layer, sel, x, y, w, "bg", "none",
                "none|solid|gradient|glass|wood|metal|marble|paper|grid|stripes|checker|hex|carbon|halftone|circuit|stars|crt|brick|rays|synth|grunge".split("\\|"),
                "No board|Solid|Gradient|Glass|Wood|Metal|Marble|Paper|Grid|Stripes|Checker|Hex|Carbon|Halftone|Circuit|Stars|CRT|Brick|Rays|Synth|Grunge".split("\\|"),
                4, "Background");
        String bg = layer.props().getOrDefault("bg", "none");
        if (!bg.equals("none")) {
            y = swatches(g, mx, my, layer, sel, x, y, w, "Colour", "bgc", "202020", false, "Background colour");
            if (!bg.equals("solid"))
                y = swatches(g, mx, my, layer, sel, x, y, w, "Accent", "bgc2", "000000", false, "Pattern / second colour");
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Opacity", "bga", 1.0F, 0.0F, 1.0F, 0.05F, "Background opacity.");
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Round", "round", 0.0F, 0.0F, 0.6F, 0.02F, "Corner radius.");
        }
        y = pictureRows(g, mx, my, layer, sel, x, y, w);
        textHeading(g, "FRAME", x, y);
        y += 11;
        y = partGallery(g, mx, my, layer, sel, x, y, w, "frame", "none", "none|line|double|bevel|tube|marquee|inset".split("\\|"),
                "None|Line|Double|Bevel|Tube|Bulbs|Inset".split("\\|"), 4, "Frame");
        if (isSet(layer, "frame", "none")) {
            y = swatches(g, mx, my, layer, sel, x, y, w, "Colour", "framec", "C8C8C8", false, "Frame colour");
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Border", "framew", 0.06F, 0.01F, 0.4F, 0.01F, "Frame thickness.");
        }
        textHeading(g, "SIZE", x, y);
        y += 11;
        y = propSlider(g, mx, my, layer, sel, x, y, w, "Board width", "w", 0.0F, 0.0F, 24.0F, 0.25F, "Board width in blocks. 0 fits the text (a scrolling board uses 6).");
        y = propSlider(g, mx, my, layer, sel, x, y, w, "Board height", "h", 0.0F, 0.0F, 12.0F, 0.1F, "Board height in blocks. 0 fits the text.");
        y = propSlider(g, mx, my, layer, sel, x, y, w, "Pad", "pad", 0.15F, 0.0F, 1.0F, 0.05F, "Space around the text.");
        return y;
    }

    /** The props a part-gallery tile needs: the layer's own letters, colours, board and frame, and nothing that moves or resizes. */
    private static final String[] GALLERY_KEEP = { "font", "b", "i", "fsx", "color", "color2", "fill", "edge", "edgew", "neon", "glow",
            "shadow", "bg", "bgc", "bgc2", "bga", "round", "pad", "frame", "framec", "framew" };

    /**
     * A part picked from pictures: one tile per value of {@code key}, each a small render of THIS sign with that value, so a
     * board or frame is chosen by how it looks on the user's own text. Replaces a row of words. Tiles bake a few per tick
     * (see {@code HologramTextRenderer#drawPropsPreview}) and only for what is on screen.
     */
    private int partGallery(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w, String key, String def,
                            String[] values, String[] names, int cols, String tip) {
        String cur = layer.props().getOrDefault(key, def);
        Map<String, String> base = new LinkedHashMap<>();
        for (String k : GALLERY_KEEP) {
            String v = layer.props().get(k);
            if (v != null)
                base.put(k, v);
        }
        String text = HologramTextMarkup.strip(layer.id());
        int th = 34;
        for (int i = 0; i < values.length; i++) {
            String v = values[i];
            int px = x + (i % cols) * w / cols, pw = x + (i % cols + 1) * w / cols - px - 2;
            int py = y + (i / cols) * (th + 2);
            boolean on = v.equalsIgnoreCase(cur);
            boolean hover = mx >= px && mx < px + pw && my >= py && my < py + th;
            g.fill(px, py, px + pw, py + th, hover ? SURFACE_HOT : WELL);
            if (py + th > this.hitClipTop && py < this.hitClipBottom) {
                Map<String, String> p = new LinkedHashMap<>(base);
                p.put(key, v);
                HologramTextRenderer.drawPropsPreview(g, p, text, px + 2, py + 2, pw - 4, th - 12);
            }
            String label = this.font.plainSubstrByWidth(names[i], pw - 2);
            g.drawString(this.font, label, px + (pw - this.font.width(label)) / 2, py + th - 9, on ? ACCENT : MUTED, false);
            if (on)
                outline(g, px, py, pw, th, ACCENT);
            else if (hover)
                outline(g, px, py, pw, th, hair(0x60));
            Hit h = hit(px, py, pw, th);
            h.click = () -> {
                if (v.equalsIgnoreCase(layer.props().getOrDefault(key, def)))
                    return;
                this.editor.creatorPushUndo();
                setProp(sel, key, v);
            };
            h.tooltip = key + ": " + (v.isEmpty() ? "none" : v) + (tip == null ? "" : ". " + tip);
        }
        return y + ((values.length + cols - 1) / cols) * (th + 2) + 3;
    }

    private int moreTab(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        y = seg(g, mx, my, layer, sel, x, y, w, "Badge", "badge", "", "|BREAKING|LIVE|NEWS|SALE|OPEN|ALERT",
                "None|Breaking|Live|News|Sale|Open|Alert", 3, "A label box at the left end");
        if (isSet(layer, "badge", ""))
            y = swatches(g, mx, my, layer, sel, x, y, w, "Badge", "badgec", "D01818", false, "Badge colour");
        y = seg(g, mx, my, layer, sel, x, y, w, "LEDs", "matrix", "none", "none|round|square", "Off|Round|Square", 3,
                "Draws the text as a dot-matrix LED board");
        if (isSet(layer, "matrix", "none"))
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Rows", "rows", 9.0F, 5.0F, 24.0F, 1.0F, "Dot rows. More rows = finer letters.");
        y = seg(g, mx, my, layer, sel, x, y, w, "Mount", "mount", "none", "none|post|posts|chains", "None|Post|Posts|Chains", 4,
                "What holds the sign up");
        if (isSet(layer, "mount", "none")) {
            y = propSlider(g, mx, my, layer, sel, x, y, w, "Length", "mh", 1.0F, 0.0F, 6.0F, 0.1F, "Post height or chain length in blocks.");
            y = swatches(g, mx, my, layer, sel, x, y, w, "Mount", "mc", "55585E", false, "Post / chain colour");
        }
        y = toggles(g, mx, my, layer, sel, x, y, w,
                new String[] { "Slab", "slab", "0", "A solid board with depth" },
                new String[] { "Both sides", "sides", "0", "Readable from behind too" },
                new String[] { "Lit", "lit", "0", "Ignores darkness: always full bright" });
        y = seg(g, mx, my, layer, sel, x, y, w, "Facing", "bb", "fixed", "fixed|face|facey", "Fixed|Camera|Turn", 3,
                "Fixed, always faces the camera, or only turns round the vertical axis");
        y = seg(g, mx, my, layer, sel, x, y, w, "Quality", "q", "3", "1|2|3|4", "Low|Mid|High|Max", 4,
                "Texture detail. Lower saves memory on big boards");
        return y;
    }

    private void setModelSpeed(int sel, float speed) {
        this.editor.creatorUpdateLayer(sel, l -> l.withModel(l.model().withPlayback(l.model().playback(), speed, l.model().start())));
    }

    private void setModelStart(int sel, float start) {
        this.editor.creatorUpdateLayer(sel, l -> l.withModel(l.model().withPlayback(l.model().playback(), l.model().speed(), start)));
    }

    private void setImage(int sel, java.util.function.UnaryOperator<HologramImage> change) {
        this.editor.creatorUpdateLayer(sel, l -> l.withImage(change.apply(l.image())));
    }

    private void setModelHeight(int sel, float height) {
        this.editor.creatorUpdateLayer(sel, l -> l.withModel(l.model().withHeight(height)));
    }

    /** Animation clip and editable mob state properties of an ENTITY layer. */
    private int renderEntityShape(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        List<String> clips = HologramEntityStates.animations(layer.id());
        if (!clips.isEmpty()) {
            String curAnim = layer.props().getOrDefault(HologramEntityStates.ANIM_KEY, "");
            String label = curAnim.isEmpty() ? "idle" : curAnim.replace('_', ' ');
            chip(g, mx, my, x, y, w, this.font.plainSubstrByWidth("Anim: " + label, w - 8), !curAnim.isEmpty(), () -> {
                List<String> cycle = new ArrayList<>();
                cycle.add("");
                cycle.addAll(clips);
                int idx = cycle.indexOf(curAnim);
                int dir = dir();
                String next = cycle.get(Math.floorMod(idx + dir, cycle.size()));
                this.editor.creatorPushUndo();
                this.editor.creatorUpdateLayer(sel, l -> {
                    Map<String, String> p = new LinkedHashMap<>(l.props());
                    if (next.isEmpty())
                        p.remove(HologramEntityStates.ANIM_KEY);
                    else
                        p.put(HologramEntityStates.ANIM_KEY, next);
                    return l.withProps(p);
                });
            }).cyc().tooltip = "Click to cycle mob animation (" + clips.size() + " available). Right-click or Shift+click goes back.";
            y += ROW + 2;
            if (!curAnim.isEmpty()) {
                float spd = HologramEntityStates.animSpeed(layer.props());
                y = slider(g, mx, my, x, y, w, "Speed", String.format(Locale.ROOT, "%.1f\u00D7", spd),
                        (spd - 0.1F) / 3.9F, ACCENT, false,
                        v -> setEntityAnimSpeed(sel, round(0.1F + (float) v * 3.9F, 0.1F)),
                        d -> setEntityAnimSpeed(sel, Mth.clamp(HologramEntityStates.animSpeed(layer.props()) + (float) d * wheelStep(0.1F), 0.1F, 4.0F)),
                        "Mob animation playback speed.", new Num(0.1, 4.0, spd, nv -> setEntityAnimSpeed(sel, (float) nv)));
            }
        }
        List<HologramEntityStates.Prop> props = HologramEntityStates.properties(layer.id());
        if (!props.isEmpty()) {
            int cw = (w - 4) / 2;
            for (int i = 0; i < props.size(); i++) {
                HologramEntityStates.Prop prop = props.get(i);
                String val = HologramEntityStates.valueOf(layer.props(), prop);
                boolean modified = !val.equals(prop.defaultValue());
                String displayVal = val.replace('_', ' ');
                String text = this.font.plainSubstrByWidth(prop.label() + ": " + displayVal, cw - 6);
                int px = x + (i % 2) * (cw + 4);
                int py = y + (i / 2) * (ROW + 2);
                int pw = i % 2 == 0 ? cw : w - cw - 4;
                chip(g, mx, my, px, py, pw, text, modified, () -> {
                    int dir = dir();
                    String next = HologramEntityStates.cycle(prop, val, dir);
                    this.editor.creatorPushUndo();
                    this.editor.creatorUpdateLayer(sel, l -> {
                        Map<String, String> nextProps = new LinkedHashMap<>(l.props());
                        if (next.equals(prop.defaultValue()))
                            nextProps.remove(prop.key());
                        else
                            nextProps.put(prop.key(), next);
                        return l.withProps(nextProps);
                    });
                }).cyc().tooltip = prop.label() + ": " + displayVal + " (click to cycle, right-click or Shift+click goes back)";
            }
            y += ((props.size() + 1) / 2) * (ROW + 2);
        }
        return y;
    }

    private void setEntityAnimSpeed(int sel, float speed) {
        float clamped = Mth.clamp(speed, 0.1F, 4.0F);
        this.editor.creatorUpdateLayer(sel, l -> {
            Map<String, String> p = new LinkedHashMap<>(l.props());
            if (Math.abs(clamped - 1.0F) < 0.01F)
                p.remove(HologramEntityStates.ANIM_SPEED_KEY);
            else
                p.put(HologramEntityStates.ANIM_SPEED_KEY, String.format(Locale.ROOT, "%.2f", clamped));
            return l.withProps(p);
        });
    }

    /** Editable blockstate properties of a BLOCK layer right inside Creator SHAPE. */
    /** The part panel's button: the clicked part, or every selected block when it is one of a selection. */
    private void freeze(String uid) {
        List<HologramLayer> layers = this.editor.creatorLayers();
        List<String> uids = new ArrayList<>();
        uids.add(uid);
        if (this.editor.creatorSelectionCount() > 1)
            for (int i = 0; i < layers.size(); i++)
                if (this.editor.creatorSelectionHas(i))
                    uids.add(layers.get(i).uid());
        HologramFreeze.start(this.editor, uids, this::toast);
    }

    private int renderBlockShape(GuiGraphics g,int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        // Re-grab: copy a block (and what it holds: chest items, sign text) from the world into this part, pose kept.
        int hw = (w - 4) / 2;
        boolean hasData = !layer.data().isEmpty();
        chip(g, mx, my, x, y, hw, "Re-grab", false, () -> this.editor.creatorRecapture(this)).tooltip =
                "Re-grab: click a block in the world to copy it and its contents (chest items, sign text) into this part. "
                        + "Place, size and effects stay.";
        chip(g, mx, my, x + hw + 4, y, w - hw - 4, hasData ? "Clear data (" + layer.data().sizeInBytes() + " B)" : "No data", false, () -> {
            if (layer.data().isEmpty())
                return;
            this.editor.creatorPushUndo();
            this.editor.creatorUpdateLayer(sel, l -> l.withData(new net.minecraft.nbt.CompoundTag()));
            toast("Cleared saved contents");
        }).tooltip = hasData ? "Clear data: forget the saved contents (chest items, sign text); the block stays. Saved: "
                + (layer.data().toString().length() > 400 ? layer.data().toString().substring(0, 400) + "…" : layer.data().toString()) : "No data: this part has no saved contents";
        y += ROW + 2;
        boolean freezing = HologramFreeze.running(this.editor);
        chip(g, mx, my, x, y, w, freezing ? "Freezing…" : "Freeze to model", freezing, () -> freeze(layer.uid())).tooltip =
                "Freeze to model: store this block on the server as a 3D model and show that instead, so the hologram keeps "
                        + "its look if the block's mod is removed. Undo brings the block back. Takes one of the "
                        + dev.watdafawx.foxstweaks.hologram.HologramNetwork.MAX_MODEL_LAYERS + " model parts a hologram can hold.";
        y += ROW + 2;
        var state = dev.watdafawx.foxstweaks.hologram.HologramStates.resolve(layer.id(), layer.props());
        if (state == null)
            return y;
        var props = dev.watdafawx.foxstweaks.hologram.HologramStates.properties(state);
        if (props.isEmpty())
            return y;
        var defState = state.getBlock().defaultBlockState();
        int cw = (w - 4) / 2;
        for (int i = 0; i < props.size(); i++) {
            var prop = props.get(i);
            String val = dev.watdafawx.foxstweaks.hologram.HologramStates.valueOf(state, prop);
            String defVal = dev.watdafawx.foxstweaks.hologram.HologramStates.valueOf(defState, prop);
            boolean modified = !val.equals(defVal);
            String text = this.font.plainSubstrByWidth(prop.getName() + ": " + val, cw - 6);
            int px = x + (i % 2) * (cw + 4);
            int py = y + (i / 2) * (ROW + 2);
            int pw = i % 2 == 0 ? cw : w - cw - 4;
            chip(g, mx, my, px, py, pw, text, modified, () -> {
                int dir = dir();
                String next = dev.watdafawx.foxstweaks.hologram.HologramStates.cycle(prop, val, dir);
                this.editor.creatorPushUndo();
                this.editor.creatorUpdateLayer(sel, l -> {
                    Map<String, String> nextProps = new LinkedHashMap<>(l.props());
                    if (next.equals(defVal))
                        nextProps.remove(prop.getName());
                    else
                        nextProps.put(prop.getName(), next);
                    return l.withProps(nextProps);
                });
            }).cyc().tooltip = prop.getName() + ": " + val + " (click to cycle, right-click or Shift+click goes back)";
        }
        return y + ((props.size() + 1) / 2) * (ROW + 2);
    }

    // ---- place: position and rotation as numbers (the same values the gizmo drags) ----

    private static final int[] PLACE_COLOURS = { 0xFFFF5566, 0xFF66E877, 0xFF5599FF, ACCENT, ACCENT, ACCENT };
    private static final String[] PLACE_LABELS = { "X", "Y", "Z", "Yaw", "Pitch", "Roll" };

    /** Offset X/Y/Z and yaw/pitch/roll of the current target, plus a Zero chip. Drag, or scroll (Shift fine, Ctrl coarse). */
    private int renderPlace(GuiGraphics g, int mx, int my, int x, int y, int w) {
        for (int i = 0; i < 6; i++) {
            final int idx = i;
            boolean angle = i >= 3;
            float min = angle ? -180.0F : -16.0F;
            float max = angle ? 180.0F : 16.0F;
            float step = angle ? 5.0F : 0.25F;
            float v = this.editor.creatorPlace(i);
            HologramScreen.Mixed mixed = HologramScreen.Mixed.values()[i];
            String text = (angle ? String.format(Locale.ROOT, "%.0f°", v) : String.format(Locale.ROOT, "%.2f", v)) + mix(mixed);
            y = slider(g, mx, my, x, y, w, PLACE_LABELS[i], text, (v - min) / (max - min), PLACE_COLOURS[i], true,
                    d -> this.editor.creatorSetPlace(idx, Mth.clamp(round(min + (float) d * (max - min), step), min, max)),
                    d -> this.editor.creatorSetPlace(idx,
                            Mth.clamp(this.editor.creatorPlace(idx) + (float) d * wheelStep(step), min, max)),
                    (angle ? "Degrees" : "Blocks") + ". Drag or scroll. Shift = fine, Ctrl = coarse. "
                            + "The 3D handles move the same values." + mixTip(mixed),
                    new Num(min, max, v, nv -> this.editor.creatorSetPlace(idx, (float) nv)));
        }
        boolean can = this.editor.creatorCanZero();
        // Greyed out when already at 0, 0, 0: an active-looking chip that did nothing read as broken.
        button(g, mx, my, x, y, w, ROW - 1, "Zero position", false, can, () -> {
            if (can)
                this.editor.creatorZeroPlace();
        }).tooltip = can ? "Put the offset back at 0, 0, 0" : "Zero position: already at 0, 0, 0";
        return y + ROW + 2;
    }

    /**
     * The Range tooltip with what actually applies on this client: the client cap and the size growth
     * ({@link dev.watdafawx.foxstweaks.hologram.HologramRange}), measured from the edge of the size-grown box.
     */
    public String rangeTooltip(int maxRange) {
        HologramSpec spec = this.editor.current();
        int cap = dev.watdafawx.foxstweaks.Config.hologramRenderCap();
        float growth = dev.watdafawx.foxstweaks.Config.hologramsRenderDistanceScale();
        float size = dev.watdafawx.foxstweaks.hologram.HologramRange.sizeFactor(spec);
        long eff = Math.round(dev.watdafawx.foxstweaks.hologram.HologramRange.allowed(spec.renderDistance(), size, cap, growth));
        return "How far away the hologram is still drawn (server cap " + maxRange + " m). Effective here: " + eff + " m"
                + String.format(Locale.ROOT, " (size %.2f×, growth %.2f, your cap %d m)", size, growth, cap)
                + (size > 1.0F ? ", measured from the edge of the hologram, not its centre." : ".");
    }

    /** The root: every layer at once. Position, turn, size, how far away it shows. */
    private int renderRoot(GuiGraphics g, int mx, int my, int x, int y, int w) {
        g.drawString(this.font, this.font.plainSubstrByWidth("Moves every part together.", w), x, y + 1, FAINT, false);
        y += 13;
        y = renderPlace(g, mx, my, x, y, w);
        float scale = this.editor.creatorTargetScale();
        y = slider(g, mx, my, x, y, w, "Size", String.format(Locale.ROOT, "%.2f×", scale),
                sizeToT(scale, HologramSpec.MIN_ROOT_SCALE), ACCENT, true,
                v -> this.editor.creatorSetTargetScale(sizeFromT(v, HologramSpec.MIN_ROOT_SCALE)),
                d -> this.editor.creatorSetTargetScale(sizeWheel(this.editor.creatorTargetScale(), d, HologramSpec.MIN_ROOT_SCALE)),
                "Drag or scroll. Shift = fine, Ctrl = coarse.", targetScaleNum(HologramSpec.MIN_ROOT_SCALE));
        y = renderRange(g, mx, my, x, y, w);
        boolean front = HologramClient.previewAnchored();
        chip(g, mx, my, x, y, w, "In-front preview: " + (front ? "On" : "Off"), front,
                () -> HologramClient.setPreviewAnchored(!HologramClient.previewAnchored()))
                .tooltip = "Draw the edited hologram a few blocks in front of you, for when the real one is out of view.";
        return y + ROW + 4;
    }

    private int renderRange(GuiGraphics g, int mx, int my, int x, int y, int w) {
        return renderRange(g, mx, my, x, y, w, "");
    }

    private int renderRange(GuiGraphics g, int mx, int my, int x, int y, int w, String tipLead) {
        int range = this.editor.creatorRange();
        int maxRange = this.editor.creatorMaxRange();
        return slider(g, mx, my, x, y, w, "Range", range + " m", (range - 8.0F) / Math.max(1.0F, maxRange - 8.0F),
                ACCENT, true, v -> this.editor.creatorSetRange(Math.round((8.0F + (float) v * (maxRange - 8)) / 8.0F) * 8),
                d -> this.editor.creatorSetRange(range + (int) Math.signum(d) * 8), tipLead + rangeTooltip(maxRange),
                new Num(8, Math.max(8, maxRange), range, v -> this.editor.creatorSetRange((int) Math.round(v))));
    }

    private boolean wholeBarShown;
    /** The drawer is folded to its tab rail this frame. */
    private boolean railOnly;
    private int railBottom;

    /** Dev checks: was the Whole hologram bar drawn last frame? */
    public boolean devWholeBar() {
        return this.wholeBarShown;
    }

    /** Dev checks: the whole hologram's size. */
    public float devRootScale() {
        return this.editor.creatorRootScale();
    }

    /**
     * Size and Range of the whole hologram, in the room the bottom bar leaves while All settings is open, so they are
     * one drag away from any part. Gone when that room is too narrow (big GUI scales), with the timeline strip open
     * (it owns the bottom), and on the whole hologram itself (its page has them).
     */
    private void renderWholeBar(GuiGraphics g, int mx, int my) {
        int areaL = this.leftX + this.leftW + 8;
        int areaR = this.rightX - 8;
        int w = Math.min(areaR - areaL, 480);
        if (w < 400)
            return;
        this.wholeBarShown = true;
        int h = ROW + 8;
        int x = areaL + (areaR - areaL - w) / 2;
        int y = this.height - 26 - h; // the vanilla hotbar sits in the last 22 pixels
        panel(g, x, y, w, h);
        String cap = "Whole";
        int capW = this.font.width(cap) + 6;
        g.drawString(this.font, cap, x + 8, y + 7, TEXT, false);
        Hit caption = hit(x + 4, y + 4, capW + 4, ROW);
        caption.noUndo = true;
        caption.tooltip = "Whole hologram: its size and range, from any part. Click to open all of its settings.";
        caption.click = this.editor::creatorSelectRoot;
        int inner = w - 16 - capW - 12;
        int half = inner / 2;
        int sx = x + 8 + capW;
        float s = this.editor.creatorRootScale();
        slider(g, mx, my, sx, y + 4, half, "Size", String.format(Locale.ROOT, "%.2f\u00d7", s),
                sizeToT(s, HologramSpec.MIN_ROOT_SCALE), ACCENT, true,
                v -> this.editor.creatorSetRootScale(sizeFromT(v, HologramSpec.MIN_ROOT_SCALE)),
                d -> this.editor.creatorSetRootScale(sizeWheel(this.editor.creatorRootScale(), d, HologramSpec.MIN_ROOT_SCALE)),
                "Whole hologram size: every part together. Drag or scroll. Shift = fine, Ctrl = coarse.",
                new Num(HologramSpec.MIN_ROOT_SCALE, HologramSpec.MAX_SCALE, s, v -> this.editor.creatorSetRootScale((float) v)));
        renderRange(g, mx, my, sx + half + 12, y + 4, inner - half - 12, "Whole hologram range. ");
    }

    /** ATTACH section of the whole hologram: follow a player, bone, first-person hiding, quick presets. */
    private int renderAttach(GuiGraphics g, int mx, int my, int x, int y, int w) {
        var attach = this.editor.creatorAttach();
        String attachLabel = attach == null
                ? "Attach to me: Off"
                : "Attached: " + (attach.playerName().isEmpty() ? "Player" : attach.playerName());
        chip(g, mx, my, x, y, w, attachLabel, attach != null, this.editor::creatorToggleAttachSelf)
                .tooltip = attach == null
                ? "Follow you across dimensions and relogs (hides when offline)."
                : "Click to detach back into the world at your position.";
        if (attach != null) {
            y += ROW + 2;
            int half = (w - 2) / 2;
            chip(g, mx, my, x, y, half, "Bone: " + attach.follow().label, true,
                    this.editor::creatorCycleAttachFollow)
                    .tooltip = "Follow Position, Body, Head, R-Hand, L-Hand, R-Leg, or L-Leg (tracks Emotecraft / playerAnimator).";
            chip(g, mx, my, x + half + 2, y, w - half - 2,
                    "1st person: " + (attach.hideFirstPerson() ? "Hide" : "Show"),
                    attach.hideFirstPerson(), this.editor::creatorToggleAttachHideFirstPerson)
                    .tooltip = "Hide from your own first-person view so it does not block your screen.";
            y += ROW + 2;
            chip(g, mx, my, x, y, w,
                    "Scale with me: " + (attach.scaleWithPlayer() ? "On" : "Off"),
                    attach.scaleWithPlayer(), this.editor::creatorToggleAttachScaleWithPlayer)
                    .tooltip = "Scale the hologram and its offset with player scale (Shrink, Pehkui, Scale attribute).";
            y += ROW + 2;
            String[] pNames = { "Halo", "Back", "R-Hand", "L-Hand", "Pet" };
            var pFollows = new dev.watdafawx.foxstweaks.hologram.HologramAttach.Follow[] {
                    dev.watdafawx.foxstweaks.hologram.HologramAttach.Follow.HEAD_LOOK,
                    dev.watdafawx.foxstweaks.hologram.HologramAttach.Follow.BODY_YAW,
                    dev.watdafawx.foxstweaks.hologram.HologramAttach.Follow.RIGHT_HAND,
                    dev.watdafawx.foxstweaks.hologram.HologramAttach.Follow.LEFT_HAND,
                    dev.watdafawx.foxstweaks.hologram.HologramAttach.Follow.POSITION
            };
            float[][] pPos = {
                    { 0.0F, 2.05F, 0.0F, 0.60F },
                    { 0.0F, 1.10F, -0.35F, 0.85F },
                    { -0.35F, 0.85F, 0.0F, 0.45F },
                    { 0.35F, 0.85F, 0.0F, 0.45F },
                    { 0.85F, 1.45F, -0.45F, 0.55F }
            };
            int pw = (w - (pNames.length - 1) * 2) / pNames.length;
            for (int i = 0; i < pNames.length; i++) {
                final int pi = i;
                int px = x + i * (pw + 2);
                int bw = i == pNames.length - 1 ? w - i * (pw + 2) : pw;
                chip(g, mx, my, px, y, bw, pNames[i], attach.follow() == pFollows[i], () -> {
                    this.editor.creatorApplyAttachPreset(pFollows[pi], pPos[pi][0], pPos[pi][1], pPos[pi][2], pPos[pi][3]);
                    toast("Preset: " + pNames[pi]);
                }).tooltip = "Snap bone, offset, and size for " + pNames[i];
            }
        }
        return y + ROW + 4;
    }

    /** PATH section of the whole hologram: waypoints, ready-made shapes, speed and mode. */
    private int renderPath(GuiGraphics g, int mx, int my, int x, int y, int w) {
        var path = this.editor.creatorPath();
        int pts = path == null ? 0 : path.points().size();
        String pathTitle;
        if (pts == 0) {
            pathTitle = "Path: None (K = drop point)";
        } else if (pts == 1) {
            pathTitle = "Path: 1 pt (need 2+)";
        } else {
            float len = path.totalLength();
            float dur = len / Math.max(0.1F, path.speed());
            pathTitle = String.format(Locale.ROOT, "Path: %d pts · %.1fm · %.1fs", pts, len, dur);
        }
        g.drawString(this.font, this.font.plainSubstrByWidth(pathTitle, w), x, y + 1, pts >= 2 ? ACCENT : FAINT, false);
        y += 12;

        // Primary actions: drop point at camera (K), add anchor origin (0,0,0), undo, clear
        int halfP = (w - 2) / 2;
        chip(g, mx, my, x, y, halfP, "+ Point (K)", true, () -> {
            this.editor.creatorAddPathPoint();
            var next = this.editor.creatorPath();
            toast("Added waypoint #" + (next == null ? 1 : next.points().size()));
        }).tooltip = "Drop a waypoint at your camera/player position (shortcut: K while flying).";
        chip(g, mx, my, x + halfP + 2, y, w - halfP - 2, "+ Origin", false, () -> {
            this.editor.creatorAddPathOrigin();
            toast("Added origin waypoint (0, 0, 0)");
        }).tooltip = "Add a waypoint at the hologram's anchor (0, 0, 0) so the path starts right here.";
        y += ROW + 2;

        // 1-click path shape presets
        String[] sNames = { "Circle", "Patrol", "Fig-8", "Square" };
        int sw = (w - (sNames.length - 1) * 2) / sNames.length;
        for (int i = 0; i < sNames.length; i++) {
            final int si = i;
            int sx = x + i * (sw + 2);
            int bw = i == sNames.length - 1 ? w - i * (sw + 2) : sw;
            chip(g, mx, my, sx, y, bw, sNames[i], false, () -> {
                var preset = switch (si) {
                    case 0 -> dev.watdafawx.foxstweaks.hologram.HologramPath.circle(3.0F, 8);
                    case 1 -> dev.watdafawx.foxstweaks.hologram.HologramPath.patrol(3.0F);
                    case 2 -> dev.watdafawx.foxstweaks.hologram.HologramPath.figure8(3.5F);
                    default -> dev.watdafawx.foxstweaks.hologram.HologramPath.square(2.5F);
                };
                this.editor.creatorSetPathPreset(preset);
                toast("Path preset: " + sNames[si]);
            }).tooltip = "Apply a ready-made " + sNames[i] + " path around this hologram.";
        }

        if (path != null && pts > 0) {
            y += ROW + 2;
            float spd = path.speed();
            y = slider(g, mx, my, x, y, w, "Speed", String.format(Locale.ROOT, "%.1f b/s", spd),
                    (spd - 0.1F) / 19.9F, ACCENT, true,
                    v -> this.editor.creatorSetPathSpeed(round(0.1F + (float) v * 19.9F, 0.1F)),
                    d -> this.editor.creatorSetPathSpeed(Mth.clamp(spd + (float) d * wheelStep(0.2F), 0.1F, 20.0F)),
                    "Movement speed in blocks per second.", new Num(0.1, 20.0, spd, nv -> this.editor.creatorSetPathSpeed((float) nv)));
            int tw = (w - 4) / 3;
            chip(g, mx, my, x, y, tw, path.mode().label, true, this.editor::creatorCyclePathMode)
                    .tooltip = "Loop back to start, or Ping-Pong back and forth.";
            chip(g, mx, my, x + tw + 2, y, tw, path.smooth() ? "Smooth" : "Straight", path.smooth(),
                    this.editor::creatorTogglePathSmooth)
                    .tooltip = "Smooth Catmull-Rom curve vs straight lines between waypoints.";
            chip(g, mx, my, x + tw * 2 + 4, y, w - (tw * 2 + 4), "Face: " + (path.faceMovement() ? "On" : "Off"),
                    path.faceMovement(), this.editor::creatorTogglePathFace)
                    .tooltip = "Turn the hologram to face its movement direction.";
            y += ROW + 2;
            int qw = (w - 6) / 4;
            chip(g, mx, my, x, y, qw, "Flat Y", false, () -> {
                this.editor.creatorFlattenPathY();
                toast("Flattened waypoints to Y=0");
            }).tooltip = "Snap every waypoint's height to Y=0 (ground level).";
            chip(g, mx, my, x + qw + 2, y, qw, "Reverse", false, () -> {
                this.editor.creatorReversePath();
                toast("Reversed path");
            }).tooltip = "Reverse the direction of the path.";
            chip(g, mx, my, x + (qw + 2) * 2, y, qw, "Undo", false, this.editor::creatorUndoPathPoint)
                    .tooltip = "Remove the last waypoint.";
            chip(g, mx, my, x + (qw + 2) * 3, y, w - (qw + 2) * 3, "Clear", false, this.editor::creatorClearPath)
                    .tooltip = "Remove all path waypoints.";
            y += ROW + 3;

            // Compact waypoint list with per-point delete
            var list = path.points();
            int shown = Math.min(list.size(), 8);
            for (int i = 0; i < shown; i++) {
                final int idx = i;
                var pt = list.get(i);
                String rowTxt = String.format(Locale.ROOT, "#%d  %.1f, %.1f, %.1f", i + 1, pt.x(), pt.y(), pt.z());
                g.fill(x, y, x + w - 16, y + 12, SURFACE);
                g.drawString(this.font, this.font.plainSubstrByWidth(rowTxt, w - 22), x + 4, y + 2, MUTED, false);
                iconButton(g, mx, my, x + w - 14, y, 14, 12, "✕", true, "Remove waypoint #" + (i + 1),
                        () -> this.editor.creatorRemovePathPoint(idx));
                y += 13;
            }
            if (list.size() > shown) {
                g.drawString(this.font, "… +" + (list.size() - shown) + " more waypoints", x + 4, y + 1, FAINT, false);
                y += 11;
            }
        }
        return y + ROW + 2;
    }

    // ---- colour ----

    /** The magic circle's or effect's own colour pair (Ice, Ember ...), first thing in COLOUR; a tint goes on top. */
    private int paletteRow(GuiGraphics g, int mx, int my, HologramLayer layer, int sel, int x, int y, int w) {
        String c1 = layer.props().getOrDefault("color", "");
        int pi = -1;
        for (int i = 0; i < PALETTES.length; i++)
            if (PALETTES[i][0].equalsIgnoreCase(c1))
                pi = i;
        int cur = pi;
        chip(g, mx, my, x, y, w, "Palette: " + (pi < 0 ? "default" : PALETTE_NAMES[pi]), pi >= 0, () -> {
            int n = Math.floorMod(cur + dir(), PALETTES.length);
            this.editor.creatorPushUndo();
            this.editor.creatorUpdateLayer(sel, l -> {
                java.util.Map<String, String> m = new java.util.HashMap<>(l.props());
                m.put("color", PALETTES[n][0]);
                m.put("color2", PALETTES[n][1]);
                return l.withProps(m);
            });
        }).cyc().tooltip = "Palette: the effect's own colour pair. Click to cycle";
        return y + ROW + 4;
    }

    /** What "None" means in COLOUR for this kind of part. */
    private static String ownColoursLine(@Nullable HologramLayer layer) {
        if (layer == null)
            return "Keeps its own colours.";
        return switch (layer.kind()) {
            case BLOCK, STRUCTURE -> "The block keeps its own colours.";
            case TEXT -> "The text keeps its own colours (Text ▸ Colour).";
            case IMAGE -> "The picture keeps its own colours.";
            case MODEL -> "The model keeps its own colours.";
            case ENTITY -> "The mob keeps its own colours.";
            case CIRCLE, FX -> "Uses its palette (above).";
            case PIXEL -> "The effect keeps its own colours (Tint in its settings).";
            case LIGHT -> "Invisible: it only lights its surroundings (colour is in its settings).";
            default -> "Keeps its own colours.";
        };
    }

    private int renderColour(GuiGraphics g, int mx, int my, List<HologramEffect> effects, int x, int y, int w) {
        HologramLayer own = this.editor.creatorSelectedGroup() == null ? selectedLayer() : null;
        if (own != null && (own.kind() == HologramLayer.Kind.CIRCLE || own.kind() == HologramLayer.Kind.FX))
            y = paletteRow(g, mx, my, own, this.editor.creatorSelectedLayer(), x, y, w);
        int tintIdx = indexOf(effects, HologramEffect.Type.TINT);
        int gradIdx = indexOf(effects, HologramEffect.Type.GRADIENT);
        int mode = gradIdx >= 0 ? 2 : (tintIdx >= 0 ? 1 : 0);
        String[] modes = { "None", "Solid", "Gradient" };
        int mw = (w - 4) / 3;
        for (int i = 0; i < 3; i++) {
            final int m = i;
            chip(g, mx, my, x + i * (mw + 2), y, i == 2 ? w - (mw + 2) * 2 : mw, modes[i], mode == i, () -> setColourMode(m))
                    .tooltip = "Colour: " + modes[i];
        }
        y += ROW + 4;
        if (mode == 0) {
            String none = this.editor.creatorSelectedGroup() != null ? "Each part keeps its own colours." : ownColoursLine(own);
            g.drawString(this.font, this.font.plainSubstrByWidth(none, w), x, y, FAINT, false);
            return y + 12;
        }

        int effIdx = mode == 2 ? gradIdx : tintIdx;
        HologramEffect eff = effects.get(effIdx);
        int stop = mode == 2 ? this.gradStop : 0;
        int current = stop == 1 ? eff.color2() : eff.color();
        final int fEffIdx = effIdx;

        if (mode == 2) {
            int c1 = eff.color() | 0xFF000000;
            int c2 = eff.color2() | 0xFF000000;
            for (int i = 0; i < w; i++) {
                float t = i / (float) Math.max(1, w - 1);
                g.fill(x + i, y, x + i + 1, y + 8, lerpColour(c1, c2, t));
            }
            outline(g, x - 1, y - 1, w + 2, 10, hair(0x40));
            for (int s = 0; s < 2; s++) {
                int sx = s == 0 ? x + 3 : x + w - 4;
                boolean on = this.gradStop == s;
                g.fill(sx - 3, y + 11, sx + 4, y + 18, (s == 0 ? c1 : c2));
                outline(g, sx - 4, y + 10, 9, 9, on ? 0xFFFFFFFF : 0x80000000);
                final int fs = s;
                Hit sh = hit(s == 0 ? x : x + w - 44, y + 9, 44, 11);
                sh.click = () -> {
                    this.gradStop = fs;
                    this.hsvSource = -1;
                };
                sh.tooltip = s == 0 ? "Bottom colour" : "Top colour";
            }
            g.drawString(this.font, "bottom", x + 11, y + 11, this.gradStop == 0 ? TEXT : FAINT, false);
            String topL = "top";
            g.drawString(this.font, topL, x + w - 11 - this.font.width(topL), y + 11, this.gradStop == 1 ? TEXT : FAINT, false);
            Hit swap = hit(x + w / 2 - 8, y + 9, 16, 11);
            g.drawString(this.font, "⇄", x + w / 2 - 3, y + 11, MUTED, false);
            swap.click = () -> {
                this.editor.creatorPushUndo();
                updateEffect(fEffIdx, e -> e.withColor(e.color2()).withColor2(e.color()));
                this.hsvSource = -1;
            };
            swap.tooltip = "Swap top and bottom";
            y += 23;
        }

        this.colourTarget = new ColourTarget(current,
                c -> updateEffect(fEffIdx, e -> stop == 1 ? e.withColor2(c) : e.withColor(c)), fEffIdx, y);
        colourButton(g, mx, my, x, y, w, ROW, current,
                String.format(Locale.ROOT, "#%06X · %d%%  More ▸", current & 0xFFFFFF, Math.round(eff.strength() * 100)));
        y += ROW + 4;
        // presets
        int sw = Math.min(14, (w - (SWATCHES.length - 1) * 2) / SWATCHES.length);
        for (int i = 0; i < SWATCHES.length; i++) {
            int sx = x + i * (sw + 2);
            int c = SWATCHES[i];
            boolean on = c == current;
            g.fill(sx, y, sx + sw, y + sw, c | 0xFF000000);
            outline(g, sx - 1, y - 1, sw + 2, sw + 2, on ? 0xFFFFFFFF : hair(0x30));
            Hit h = hit(sx, y, sw, sw);
            h.click = () -> {
                this.editor.creatorPushUndo();
                updateEffect(fEffIdx, e -> stop == 1 ? e.withColor2(c) : e.withColor(c));
                this.hsvSource = -1;
            };
        }
        return y + sw + 4;
    }

    private static int parseHex(String text, int fallback) {
        try {
            return Integer.parseInt(text, 16) & 0xFFFFFF;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** A button filled with {@code rgb} that opens and closes the colour popover. */
    private void colourButton(GuiGraphics g, int mx, int my, int x, int y, int w, int h, int rgb, String label) {
        g.fill(x, y, x + w, y + h, 0xFF000000 | rgb);
        boolean hover = mx >= x && mx < x + w && my >= y && my < y + h;
        outline(g, x - 1, y - 1, w + 2, h + 2, this.colourPop ? ACCENT : hover ? hair(0x90) : hair(0x40));
        // black or white text, whichever reads on this colour
        int lum = (rgb >> 16 & 0xFF) * 3 + (rgb >> 8 & 0xFF) * 6 + (rgb & 0xFF);
        String text = ellipsize(label, w - 4);
        g.drawString(this.font, text, x + (w - this.font.width(text)) / 2, y + (h - 8) / 2, lum > 1300 ? 0xFF000000 : 0xFFFFFFFF, false);
        Hit hit = hit(x, y, w, h);
        hit.click = () -> {
            this.colourPop = !this.colourPop;
            this.hsvSource = -1;
        };
        hit.noUndo = true;
        hit.tooltip = "More colour: wheel, hex, hue, saturation and brightness";
    }

    /** Beside the drawer, over the world: the exact controls the COLOUR section no longer shows inline. */
    private void renderColourPopover(GuiGraphics g, int mx, int my) {
        ColourTarget target = this.colourTarget;
        if (!this.colourPop || target == null) {
            this.colourPop = false;
            return;
        }
        List<HologramEffect> effects = target.effIdx() < 0 ? List.of() : this.editor.creatorEffects();
        HologramEffect eff = target.effIdx() >= 0 && target.effIdx() < effects.size() ? effects.get(target.effIdx()) : null;
        int current = target.rgb();
        java.util.function.IntConsumer write = target.write();
        syncHsv(current);

        int pw = COLOUR_POP_W;
        int ph = 18 + WHEEL + 6 + ROW * (eff == null ? 3 : 4) + 8;
        int px = Math.max(2, this.rightX - pw - 4);
        int py = Mth.clamp(target.anchorY() - 4, this.panelTop, Math.max(this.panelTop, this.height - ph - 4));
        this.colourPopX = px;
        this.colourPopY = py;
        this.colourPopW = pw;
        this.colourPopH = ph;
        // what is under the popover can't be seen, so it must not take clicks, wheel or tooltips either
        this.hits.removeIf(h -> h.x < px + pw && h.x + h.w > px && h.y < py + ph && h.y + h.h > py);
        g.flush();
        g.fill(px, py, px + pw, py + ph, WELL);
        outline(g, px, py, pw, ph, PANEL_BORDER);
        noteFit("colour popover", px, px + pw, 0, this.width);

        int x = px + 6;
        int w = pw - 12;
        g.drawString(this.font, "Colour", x, py + 5, TEXT, false);
        g.drawString(this.font, "×", px + pw - 11, py + 5, MUTED, false);
        Hit close = hit(px + pw - 15, py + 2, 13, 13);
        close.click = () -> this.colourPop = false;
        close.noUndo = true;
        close.tooltip = "Close colour (Esc)";
        int y = py + 18;

        // wheel
        int wx = x;
        int wy = y;
        RenderSystem.enableBlend();
        RenderSystem.setShaderColor(Math.max(this.val, 0.04F), Math.max(this.val, 0.04F), Math.max(this.val, 0.04F), 1.0F);
        g.blit(WHEEL_TEX, wx, wy, WHEEL, WHEEL, 0, 0, 128, 128, 128, 128);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        float ang = this.hue * Mth.TWO_PI;
        int kx = wx + WHEEL / 2 + Math.round(Mth.cos(ang) * this.sat * (WHEEL / 2 - 1));
        int ky = wy + WHEEL / 2 - Math.round(Mth.sin(ang) * this.sat * (WHEEL / 2 - 1));
        outline(g, kx - 3, ky - 3, 7, 7, 0xFF000000);
        outline(g, kx - 2, ky - 2, 5, 5, 0xFFFFFFFF);
        Hit wheelHit = hit(wx, wy, WHEEL, WHEEL);
        wheelHit.drag = (ax, ay) -> {
            double dx = ax - (wx + WHEEL / 2.0);
            double dy = (wy + WHEEL / 2.0) - ay;
            double r = Math.min(1.0, Math.sqrt(dx * dx + dy * dy) / (WHEEL / 2.0));
            double a = Math.atan2(dy, dx);
            setHsv(write, (float) ((a / (Math.PI * 2) + 1.0) % 1.0), (float) r, this.val);
            this.hsvTyped = false;
        };
        wheelHit.tooltip = "Hue and saturation";

        // value bar (vertical)
        int vx = wx + WHEEL + 5;
        int top = Mth.hsvToRgb(this.hue, this.sat, 1.0F) | 0xFF000000;
        g.fillGradient(vx, wy, vx + 7, wy + WHEEL, top, 0xFF000000);
        outline(g, vx - 1, wy - 1, 9, WHEEL + 2, hair(0x40));
        int vk = wy + Math.round((1.0F - this.val) * (WHEEL - 1));
        g.fill(vx - 2, vk - 1, vx + 9, vk + 1, 0xFFFFFFFF);
        Hit valHit = hit(vx - 2, wy, 11, WHEEL);
        valHit.drag = (ax, ay) -> {
            setHsv(write, this.hue, this.sat, Mth.clamp((float) (1.0 - (ay - wy) / (WHEEL - 1)), 0.0F, 1.0F));
            this.hsvTyped = false;
        };
        valHit.tooltip = "Brightness";

        // right of the wheel: swatch and hex field
        int rx = vx + 14;
        int rw = x + w - rx;
        g.fill(rx, wy, rx + rw, wy + 40, current | 0xFF000000);
        outline(g, rx - 1, wy - 1, rw + 2, 42, hair(0x40));
        int ry = wy + 50;
        g.drawString(this.font, "#", rx, ry + 1, MUTED, false);
        g.fill(rx + 7, ry - 1, rx + rw, ry + 10, SURFACE);
        this.hexVisible = true;
        this.hexBox.setX(rx + 9);
        this.hexBox.setY(ry + 1);
        this.hexBox.setWidth(rw - 10);
        // silence the last frame's responder first: setValue would call it with this frame's colour
        this.hexBox.setResponder(text -> {
        });
        if (!this.hexBox.isFocused())
            this.hexBox.setValue(String.format(Locale.ROOT, "%06X", current & 0xFFFFFF));
        this.hexBox.setResponder(text -> {
            if (text.length() == 6) {
                try {
                    int c = Integer.parseInt(text, 16);
                    if (c != (current & 0xFFFFFF)) {
                        this.editor.creatorPushUndo();
                        write.accept(c);
                        this.hsvSource = -1;
                    }
                } catch (NumberFormatException ignored) {
                    // not hex yet: keep typing
                }
            }
        });
        y = wy + WHEEL + 6;

        if (eff != null) {
            int idx = target.effIdx();
            y = slider(g, mx, my, x, y, w, "Mix", Math.round(eff.strength() * 100) + "%", eff.strength(), ACCENT, false,
                    v -> updateEffect(idx, e -> e.withStrength((float) v)),
                    d -> updateEffect(idx, e -> e.withStrength(Mth.clamp(e.strength() + (float) d * wheelStep(0.05F), 0.0F, 1.0F))),
                    "How strongly the colour replaces the block's own",
                    new Num(0, 100, Math.round(eff.strength() * 100), nv -> updateEffect(idx, e -> e.withStrength((float) nv / 100.0F))));
        }
        // Exact hue / saturation / brightness: the wheel is a drag, these three can also be typed (double-click or
        // right-click the value). They edit the same HSV the wheel does.
        int hDeg = Math.round(this.hue * 360.0F) % 360;
        noteSliderFit("Hue", hDeg + "°", x, w);
        noteSliderFit("Sat", Math.round(this.sat * 100.0F) + "%", x, w);
        noteSliderFit("Bright", Math.round(this.val * 100.0F) + "%", x, w);
        y = slider(g, mx, my, x, y, w, "Hue", hDeg + "°", this.hue, ACCENT, false,
                v -> setHsv(write, (float) v, this.sat, this.val),
                d -> setHsv(write, (this.hue + (float) d * wheelStep(0.02F) + 1.0F) % 1.0F, this.sat, this.val),
                "Hue: the colour's place on the wheel. Drag or scroll.",
                new Num(0, 360, hDeg, nv -> setHsv(write, (float) (nv / 360.0) % 1.0F, this.sat, this.val)));
        int sPct = Math.round(this.sat * 100.0F);
        y = slider(g, mx, my, x, y, w, "Sat", sPct + "%", this.sat, ACCENT, false,
                v -> setHsv(write, this.hue, (float) v, this.val),
                d -> setHsv(write, this.hue, Mth.clamp(this.sat + (float) d * wheelStep(0.02F), 0.0F, 1.0F), this.val),
                "Saturation: 0 is grey, 100 is the purest colour. Drag or scroll.",
                new Num(0, 100, sPct, nv -> setHsv(write, this.hue, (float) nv / 100.0F, this.val)));
        int bPct = Math.round(this.val * 100.0F);
        slider(g, mx, my, x, y, w, "Bright", bPct + "%", this.val, ACCENT, false,
                v -> setHsv(write, this.hue, this.sat, (float) v),
                d -> setHsv(write, this.hue, this.sat, Mth.clamp(this.val + (float) d * wheelStep(0.02F), 0.0F, 1.0F)),
                "Brightness: 0 is black, 100 is full. Drag or scroll.",
                new Num(0, 100, bPct, nv -> setHsv(write, this.hue, this.sat, (float) nv / 100.0F)));
    }

    /** The slider row keeps room for its bar (label + value + 9 px); recorded for the dev check only. */
    private void noteSliderFit(String label, String value, int x, int w) {
        int labelW = Math.max(34, this.font.width(label) + 6);
        noteFit("slider " + label, x, x + labelW + this.font.width(value) + 6 + 9, x, x + w);
    }

    private void setHsv(java.util.function.IntConsumer write, float h, float s, float v) {
        this.hue = h;
        this.sat = s;
        this.val = v;
        this.hsvTyped = true;
        int rgb = Mth.hsvToRgb(h, s, v) & 0xFFFFFF;
        this.hsvSource = rgb;
        write.accept(rgb);
    }

    private void syncHsv(int rgb) {
        if (rgb == this.hsvSource)
            return;
        this.hsvSource = rgb;
        float r = (rgb >> 16 & 0xFF) / 255.0F;
        float gg = (rgb >> 8 & 0xFF) / 255.0F;
        float b = (rgb & 0xFF) / 255.0F;
        float max = Math.max(r, Math.max(gg, b));
        float min = Math.min(r, Math.min(gg, b));
        float d = max - min;
        this.val = max;
        this.sat = max <= 0.0F ? 0.0F : d / max;
        if (d <= 0.0F) {
            return; // grey: keep the hue the user last had, so dragging saturation back up stays on it
        }
        float h;
        if (max == r)
            h = ((gg - b) / d) % 6.0F;
        else if (max == gg)
            h = (b - r) / d + 2.0F;
        else
            h = (r - gg) / d + 4.0F;
        this.hue = ((h / 6.0F) + 1.0F) % 1.0F;
    }

    private void setColourMode(int mode) {
        List<HologramEffect> effects = new ArrayList<>(this.editor.creatorEffects());
        int tintIdx = indexOf(effects, HologramEffect.Type.TINT);
        int gradIdx = indexOf(effects, HologramEffect.Type.GRADIENT);
        int seed = tintIdx >= 0 ? effects.get(tintIdx).color()
                : gradIdx >= 0 ? effects.get(gradIdx).color() : HologramEffect.DEFAULT_COLOR;
        float strength = tintIdx >= 0 ? effects.get(tintIdx).strength()
                : gradIdx >= 0 ? effects.get(gradIdx).strength() : 0.7F;
        effects.removeIf(e -> e.type() == HologramEffect.Type.TINT || e.type() == HologramEffect.Type.GRADIENT);
        // Colour sits first in the stack so the list reads colour -> FX -> motion, like the panel does.
        if (mode == 1)
            effects.add(0, HologramEffect.of(HologramEffect.Type.TINT).withColor(seed).withStrength(strength));
        else if (mode == 2)
            effects.add(0, HologramEffect.of(HologramEffect.Type.GRADIENT).withColor(seed).withStrength(strength));
        if (effects.size() > HologramSpec.MAX_EFFECTS) {
            toast("Stack is full (" + HologramSpec.MAX_EFFECTS + ")");
            return;
        }
        this.editor.creatorPushUndo();
        this.editor.creatorSetEffects(effects);
        this.gradStop = 0;
        this.hsvSource = -1;
    }

    // ---- FX / motion tiles ----

    /**
     * One-click motion combos (Float, Coin, ...): the preset's motion replaces the target's motion; look FX, colour and
     * mob animations stay. A lit chip means the stack's motion is exactly that preset.
     */
    private int renderMotionPresets(GuiGraphics g, int mx, int my, List<HologramEffect> effects, int x, int y, int w) {
        String[] names = HologramEffect.PRESETS;
        int cols = 3;
        int cw = (w - 4 * (cols - 1)) / cols;
        List<HologramEffect> motion = effects.stream().filter(e -> e.type().isMotion()).toList();
        // a caption instead of a "~" prefix on every chip: "~" already means "the selected parts differ"
        g.drawString(this.font, "Presets", x, y + 1, MUTED, false);
        y += 11;
        for (int i = 0; i < names.length; i++) {
            String name = names[i];
            int cx = x + (i % cols) * (cw + 4);
            int cy = y + (i / cols) * (ROW + 2);
            boolean on = !motion.isEmpty() && motion.equals(HologramEffect.preset(name));
            chip(g, mx, my, cx, cy, cw, name, on, () -> applyMotionPreset(name)).tooltip =
                    "Motion preset: " + name + " - replaces the motion, keeps the look and colour";
        }
        return y + ((names.length + cols - 1) / cols) * (ROW + 2) + 2;
    }

    private void applyMotionPreset(String name) {
        List<HologramEffect> next = new ArrayList<>();
        for (HologramEffect e : this.editor.creatorEffects())
            if (!e.type().isMotion())
                next.add(e);
        for (HologramEffect e : HologramEffect.preset(name))
            if (next.size() < HologramSpec.MAX_EFFECTS)
                next.add(e);
        this.editor.creatorPushUndo();
        this.editor.creatorSetEffects(next, HologramMultiEdit.Effects.MOTION);
        this.expanded = -1;
        toast("Motion: " + name);
    }

    private int renderTiles(GuiGraphics g, int mx, int my, List<HologramEffect> effects, HologramEffect.Type[] types,
                            int x, int y, int w, int cols, boolean single) {
        int gap = 3;
        int tw = (w - gap * (cols - 1)) / cols;
        int th = 22;
        for (int i = 0; i < types.length; i++) {
            HologramEffect.Type type = types[i];
            int tx = x + (i % cols) * (tw + gap);
            int ty = y + (i / cols) * (th + gap);
            int n = 0;
            for (HologramEffect e : effects)
                if (e.type() == type)
                    n++;
            boolean on = n > 0;
            boolean hover = mx >= tx && mx < tx + tw && my >= ty && my < ty + th;
            g.fill(tx, ty, tx + tw, ty + th, on ? ACCENT_BG : (hover ? SURFACE_HOT : SURFACE));
            outline(g, tx, ty, tw, th, on ? ACCENT : (hover ? hair(0x60) : hair(0x20)));
            String glyph = glyph(type);
            g.drawString(this.font, glyph, tx + (tw - this.font.width(glyph)) / 2, ty + 3, on ? ACCENT : TEXT, false);
            small(g, type.shortName(), tx + tw / 2, ty + 13, on ? ACCENT : MUTED);
            if (n > 1)
                small(g, "×" + n, tx + tw - 5, ty + 2, GOLD);
            Hit h = hit(tx, ty, tw, th);
            h.click = () -> {
                List<HologramEffect> cur = new ArrayList<>(this.editor.creatorEffects());
                if (single && indexOf(cur, type) >= 0) {
                    this.editor.creatorPushUndo();
                    cur.removeIf(e -> e.type() == type);
                    this.editor.creatorSetEffects(cur);
                    return;
                }
                if (cur.size() >= HologramSpec.MAX_EFFECTS) {
                    toast("Stack is full (" + HologramSpec.MAX_EFFECTS + ")");
                    return;
                }
                this.editor.creatorPushUndo();
                cur.add(single ? HologramEffect.of(type) : HologramEffect.addable(type, cur));
                this.editor.creatorSetEffects(cur);
                this.expanded = -1;
            };
            h.rightClick = () -> {
                List<HologramEffect> cur = new ArrayList<>(this.editor.creatorEffects());
                if (indexOf(cur, type) < 0)
                    return;
                this.editor.creatorPushUndo();
                cur.removeIf(e -> e.type() == type);
                this.editor.creatorSetEffects(cur);
                this.expanded = -1;
            };
            h.tooltip = single ? describe(type) + "  ·  click toggles"
                    : describe(type) + "  ·  click adds (again = next axis), right-click removes all";
        }
        int rows = (types.length + cols - 1) / cols;
        return y + rows * (th + gap) + 2;
    }

    // ---- stack ----

    private int stackCount(List<HologramEffect> effects) {
        return effects.size();
    }

    /** "MOTION" plus how many motions and mob animations are on, so a folded section still says it is in use. */
    private static String motionTitle(List<HologramEffect> effects) {
        long n = effects.stream().filter(e -> e.type().isMotion() || e.type().isEntityAnim()).count();
        return n == 0 ? "MOTION" : "MOTION  ● " + n;
    }

    /** "MUSIC ♪" plus how many values react, as the "♪ N reacting" button inside counts them. */
    private String musicTitle() {
        // The whole hologram has no effect stack, and reading it would switch the target to a layer.
        int n = this.editor.audioTargetMods().size()
                + (this.editor.creatorRootSelected() ? 0 : HologramAudioMod.count(this.editor.creatorEffects()));
        return n == 0 ? "MUSIC  ♪" : "MUSIC  ♪ " + n;
    }

    private int renderStack(GuiGraphics g, int mx, int my, List<HologramEffect> effects, int x, int y, int w,
                            int clipTop, int clipBottom) {
        // Copy / paste the whole stack (look, FX, motion and colour) to another part, group or hologram.
        int half = (w - 4) / 2;
        chip(g, mx, my, x, y, half, "Copy stack", false, () -> {
            stackClip = List.copyOf(this.editor.creatorEffects());
            toast("Copied " + stackClip.size() + (stackClip.size() == 1 ? " effect" : " effects"));
        }).tooltip = "Copy stack: remember this part's effects (look, FX, motion, colour)";
        List<HologramEffect> clip = stackClip;
        chip(g, mx, my, x + half + 4, y, w - half - 4, clip == null ? "Paste stack" : "Paste stack (" + clip.size() + ")",
                clip != null, () -> {
            if (stackClip == null) {
                toast("Nothing copied yet");
                return;
            }
            this.editor.creatorPushUndo();
            this.editor.creatorSetEffects(new ArrayList<>(stackClip.subList(0, Math.min(stackClip.size(), HologramSpec.MAX_EFFECTS))),
                    HologramMultiEdit.Effects.ALL);
            this.expanded = -1;
            this.hsvSource = -1;
            toast("Pasted stack");
        }).tooltip = "Paste stack: replace this part's effects with the copied ones (undo brings them back)";
        y += ROW + 3;
        // The colour section edits one colour effect (the gradient, else the tint). A tint that sits next to a
        // gradient (old saves, pasted stacks) would be out of reach, so it gets a row of its own here.
        int ownedColour = indexOf(effects, HologramEffect.Type.GRADIENT) >= 0
                ? indexOf(effects, HologramEffect.Type.GRADIENT) : indexOf(effects, HologramEffect.Type.TINT);
        List<Integer> rows = new ArrayList<>();
        for (int i = 0; i < effects.size(); i++) {
            HologramEffect.Type t = effects.get(i).type();
            boolean colourFx = t == HologramEffect.Type.TINT || t == HologramEffect.Type.GRADIENT;
            if (!colourFx || i != ownedColour)
                rows.add(i);
        }
        if (rows.isEmpty()) {
            for (FormattedCharSequence line : this.font.split(Component.literal("Nothing yet: pick a look, FX or motion."), w)) {
                g.drawString(this.font, line, x, y, FAINT, false);
                noteFit("empty stack hint", x, x + this.font.width(line), x, x + w);
                y += 10;
            }
            return y + 2;
        }
        int rowH = 16;
        int listTop = y;
        for (int r = 0; r < rows.size(); r++) {
            int idx = rows.get(r);
            HologramEffect e = effects.get(idx);
            int ry = y;
            boolean dragging = this.reorderFrom == idx;
            if (this.reorderFrom >= 0 && this.reorderTo == idx && !dragging)
                g.fill(x, ry - 1, x + w, ry, ACCENT);
            g.fill(x, ry, x + w, ry + rowH - 1, dragging ? hair(0x30) : SURFACE);

            // handle
            g.drawString(this.font, "⋮", x + 3, ry + 4, FAINT, false);
            g.drawString(this.font, "⋮", x + 6, ry + 4, FAINT, false);
            final int fIdx = idx;
            final List<Integer> fRows = rows;
            final int fListTop = listTop;
            Hit handle = hit(x, ry, 11, rowH - 1);
            handle.drag = (ax, ay) -> {
                if (this.reorderFrom < 0)
                    this.reorderFrom = fIdx;
                int slot = Mth.clamp((int) ((ay - fListTop) / rowH), 0, fRows.size() - 1);
                this.reorderTo = fRows.get(slot);
            };
            handle.tooltip = "Drag to reorder";

            // name (click = expand)
            String name = glyph(e.type()) + " " + e.type().shortName();
            g.drawString(this.font, name, x + 13, ry + 4, this.expanded == idx ? ACCENT : TEXT, false);
            Hit nameHit = hit(x + 12, ry, 46, rowH - 1);
            nameHit.click = () -> this.expanded = this.expanded == fIdx ? -1 : fIdx;
            nameHit.tooltip = "Click for speed and timing";

            int px = x + 58;
            // axis chip
            if (e.type().usesAxis()) {
                int ac = switch (e.axisLabel()) {
                    case "X" -> AXIS_COLORS[0];
                    case "Y" -> AXIS_COLORS[1];
                    default -> AXIS_COLORS[2];
                };
                g.fill(px, ry + 3, px + 10, ry + 12, (ac & 0x00FFFFFF) | 0x50000000);
                g.drawString(this.font, e.axisLabel(), px + 2, ry + 4, ac, false);
                Hit ah = hit(px, ry, 10, rowH - 1);
                ah.click = () -> {
                    this.editor.creatorPushUndo();
                    updateEffect(fIdx, ef -> ef.withAxis((ef.axis() + 1) % 3));
                };
                ah.cyc().tooltip = "Axis (click cycles X/Y/Z)";
            }
            px += 13;

            // when chip + remove at the right
            String when = e.trigger().shortLabel();
            int ww = this.font.width(when) + 6;
            int rx = x + w - 11;
            int wx = rx - 2 - ww;
            boolean always = e.trigger() == HologramEffect.Trigger.ALWAYS;
            // ♪: this effect's music modulations (strength, speed, offset, hue)
            int nx = wx - 13;
            boolean audio = e.hasAudio();
            g.fill(nx, ry + 3, nx + 11, ry + 12, audio ? 0x40F5C062 : SURFACE_HOT);
            g.drawString(this.font, "♪", nx + 2, ry + 4, audio ? 0xFFF5C062 : MUTED, false);
            Hit nh = hit(nx, ry, 11, rowH - 1);
            nh.click = () -> this.editor.openEffectAudio(this, fIdx, HologramAudioMod.Param.STRENGTH);
            nh.tooltip = audio ? "Reacts to music (" + e.audio().size() + ") · click to edit"
                    : "Make it react to music";
            g.fill(wx, ry + 3, wx + ww, ry + 12, always ? SURFACE_HOT : accentA(0x40));
            g.drawString(this.font, when, wx + 3, ry + 4, always ? MUTED : ACCENT, false);
            Hit wh = hit(wx, ry, ww, rowH - 1);
            wh.click = () -> {
                this.editor.creatorPushUndo();
                updateEffect(fIdx, ef -> ef.withTrigger(ef.trigger().next()));
            };
            wh.rightClick = () -> {
                this.editor.creatorPushUndo();
                updateEffect(fIdx, ef -> ef.withTrigger(HologramEffect.Trigger.ALWAYS));
            };
            wh.cyc().tooltip = "When it plays: " + e.trigger().label() + "  ·  click cycles, right-click = always";

            g.drawString(this.font, "✕", rx + 2, ry + 4, mx >= rx && mx < rx + 10 && my >= ry && my < ry + rowH ? DANGER : FAINT, false);
            Hit xh = hit(rx, ry, 11, rowH - 1);
            xh.click = () -> {
                List<HologramEffect> cur = new ArrayList<>(this.editor.creatorEffects());
                if (fIdx < cur.size()) {
                    this.editor.creatorPushUndo();
                    cur.remove(fIdx);
                    this.editor.creatorSetEffects(cur);
                    this.expanded = -1;
                }
            };
            xh.tooltip = "Remove";

            // strength bar
            int bx = px;
            int bw = nx - 4 - bx;
            if (bw > 12 && e.type().usesAmount()) {
                float min = e.type().isFx() ? 0.0F : e.type().minAmount();
                float max = e.type().isFx() ? 2.0F : e.type().maxAmount();
                float t = (e.strength() - min) / (max - min);
                bar(g, bx, ry + 6, bw, t, min < 0 ? (-min) / (max - min) : 0.0F, VIOLET);
                Hit bh = hit(bx, ry, bw, rowH - 1);
                bh.drag = (ax, ay) -> {
                    float v = min + (float) Mth.clamp((ax - bx) / bw, 0.0, 1.0) * (max - min);
                    updateEffect(fIdx, ef -> ef.withStrength(snap(ef.type(), v)));
                };
                bh.wheel = d -> updateEffect(fIdx, ef -> ef.withStrength(
                        Mth.clamp(ef.strength() + (float) d * wheelStep(ef.type().amountStep()), min, max)));
                bh.tooltip = amountText(e);
            }
            y += rowH;

            if (this.expanded == idx) {
                boolean colourFx = e.type() == HologramEffect.Type.TINT || e.type() == HologramEffect.Type.GRADIENT;
                g.fill(x, y - 1, x + w, y + (e.type().usesSpeed() ? 30 : 16) + (colourFx ? 16 : 0), WELL);
                if (e.type().usesSpeed()) {
                    float sp = e.speed();
                    y = slider(g, mx, my, x + 4, y + 1, w - 8, "Speed", String.format(Locale.ROOT, "%.2f Hz", sp),
                            (float) (Math.log(sp / 0.05) / Math.log(20.0 / 0.05)), VIOLET, true,
                            v -> updateEffect(fIdx, ef -> ef.withSpeed((float) (0.05 * Math.pow(20.0 / 0.05, v)))),
                            d -> updateEffect(fIdx, ef -> ef.withSpeed(Mth.clamp(ef.speed() * (float) Math.pow(1.1, d), 0.05F, 20.0F))),
                            "Cycles per second (log scale)", new Num(0.05, 20.0, sp, nv -> updateEffect(fIdx, ef -> ef.withSpeed((float) nv))));
                }
                if (e.type().usesPhase()) {
                    y = slider(g, mx, my, x + 4, y + 1, w - 8, "Offset", Math.round(e.phase() * 100) + "%", e.phase(),
                            VIOLET, true, v -> updateEffect(fIdx, ef -> ef.withPhase((float) Math.min(v, 0.999))),
                            d -> updateEffect(fIdx, ef -> ef.withPhase(ef.phase() + (float) d * 0.05F)),
                            "Where in its cycle it starts, so copies run out of step",
                            new Num(0, 99, Math.round(e.phase() * 100), nv -> updateEffect(fIdx, ef -> ef.withPhase((float) nv / 100.0F))));
                } else {
                    y += 2;
                }
                if (colourFx) {
                    // From (and To, for a gradient): one swatch row each, the same colours as the COLOUR section.
                    y = swatchRow(g, x + 4, y, w - 8, fIdx, e.type() == HologramEffect.Type.GRADIENT ? "From" : "Tint", false, e.color());
                    if (e.type() == HologramEffect.Type.GRADIENT)
                        y = swatchRow(g, x + 4, y, w - 8, fIdx, "To", true, e.color2());
                }
            }
        }
        return y + 4;
    }

    /** One labelled row of colour swatches that sets an effect's first or second colour. */
    private int swatchRow(GuiGraphics g, int x, int y, int w, int effIdx, String label, boolean second, int current) {
        g.drawString(this.font, label, x, y + 3, MUTED, false);
        int lx = x + Math.max(26, this.font.width(label) + 4);
        int sw = Math.min(10, (x + w - lx - (SWATCHES.length - 1) * 2) / SWATCHES.length);
        for (int i = 0; i < SWATCHES.length; i++) {
            int sx = lx + i * (sw + 2);
            int c = SWATCHES[i];
            g.fill(sx, y + 1, sx + sw, y + 1 + sw, c | 0xFF000000);
            outline(g, sx - 1, y, sw + 2, sw + 2, c == current ? 0xFFFFFFFF : hair(0x30));
            Hit h = hit(sx, y + 1, sw, sw);
            h.click = () -> {
                this.editor.creatorPushUndo();
                updateEffect(effIdx, e -> second ? e.withColor2(c) : e.withColor(c));
            };
            h.tooltip = (second ? "To colour " : "From colour ") + String.format(Locale.ROOT, "#%06X", c);
        }
        return y + 14;
    }

    // ---- reveal ----

    private int renderReveal(GuiGraphics g, int mx, int my, int x, int y, int w) {
        float radius = this.editor.creatorAppearRadius();
        int style = this.editor.creatorAppearStyle();
        boolean off = radius <= 0.0F;
        int cols = 4;
        int cw = (w - (cols - 1) * 2) / cols;
        for (int i = 0; i <= REVEALS.length; i++) {
            int cx = x + (i % cols) * (cw + 2);
            int cy = y + (i / cols) * (ROW + 2);
            boolean on = i == 0 ? off : (!off && style == i - 1);
            final int fi = i;
            chip(g, mx, my, cx, cy, cw, i == 0 ? "Always" : REVEALS[i - 1], on, () -> {
                this.editor.creatorPushUndo();
                if (fi == 0)
                    this.editor.creatorSetAppear(0.0F, this.editor.creatorAppearStyle());
                else
                    this.editor.creatorSetAppear(this.editor.creatorAppearRadius() <= 0.0F ? 8.0F
                            : this.editor.creatorAppearRadius(), fi - 1);
            }).tooltip = i == 0 ? "Always visible" : "Appears with a " + REVEALS[i - 1].toLowerCase(Locale.ROOT)
                    + " when a player walks within the radius";
        }
        y += ((REVEALS.length + cols) / cols) * (ROW + 2) + 2;
        if (!off) {
            y = slider(g, mx, my, x, y, w, "Radius", Math.round(radius) + " blocks", radius / 64.0F, ACCENT, false,
                    v -> this.editor.creatorSetAppear(Math.max(1.0F, Math.round((float) v * 64.0F)), this.editor.creatorAppearStyle()),
                    d -> this.editor.creatorSetAppear(Mth.clamp(this.editor.creatorAppearRadius() + (float) d, 1.0F, 64.0F),
                            this.editor.creatorAppearStyle()), "How close a player must be",
                    new Num(1, 64, radius, nv -> this.editor.creatorSetAppear((float) Math.round(nv), this.editor.creatorAppearStyle())));
            float ease = this.editor.creatorAppearSeconds();
            y = slider(g, mx, my, x, y, w, "Ease", String.format(Locale.ROOT, "%.1f s", ease), ease / 5.0F, ACCENT, false,
                    v -> this.editor.creatorSetAppearSeconds(round((float) v * 5.0F, 0.1F)),
                    d -> this.editor.creatorSetAppearSeconds(Mth.clamp(this.editor.creatorAppearSeconds() + (float) d * wheelStep(0.1F), 0.0F, 10.0F)),
                    "Ease: how many seconds the reveal takes to play when a player walks into the radius (0 = instant)",
                    new Num(0, 10, ease, nv -> this.editor.creatorSetAppearSeconds((float) nv)));
        }
        return y + 2;
    }

    // ---- repeat ----

    /**
     * Copies of the selected part or group in a row: how many, how far apart (per axis, in the parent's frame) and how
     * much later each copy starts. "Chain" shows one copy at a time, so an effect seems to run along the row and loop.
     * Only the selected item changes (no fan-out): a row of copies is a layout choice, not a shared setting.
     */
    private int renderRepeat(GuiGraphics g, int mx, int my, int x, int y, int w, HologramRepeat r, String what,
                             java.util.function.Consumer<HologramRepeat> set) {
        // Re-read the live value inside every callback: a drag calls them many times before this frame's r is stale.
        java.util.function.Supplier<HologramRepeat> cur = () -> currentRepeat(what, r);
        int n = r.count();
        y = slider(g, mx, my, x, y, w, "Copies", n <= 1 ? "off" : "×" + n, (n - 1) / (float) (HologramRepeat.MAX_COUNT - 1), ACCENT, false,
                f -> set.accept(cur.get().withCount(1 + Math.round((float) f * (HologramRepeat.MAX_COUNT - 1)))),
                d -> set.accept(cur.get().withCount(cur.get().count() + (d > 0 ? 1 : -1))),
                "Copies: how many times this " + what + " is drawn in a row (1 = just once). Drag or scroll.",
                new Num(1, HologramRepeat.MAX_COUNT, n, nv -> set.accept(cur.get().withCount((int) Math.round(nv)))));
        if (n <= 1) {
            g.drawString(this.font, this.font.plainSubstrByWidth("Add copies to chain this " + what + " along a row.", w), x, y + 2, MUTED, false);
            return y + 14;
        }
        String[] axes = { "Step X", "Step Y", "Step Z" };
        float[] vals = { r.dx(), r.dy(), r.dz() };
        for (int i = 0; i < 3; i++) {
            final int axis = i;
            float v = vals[i];
            y = slider(g, mx, my, x, y, w, axes[i], String.format(Locale.ROOT, "%+.2f", v), (v + 8.0F) / 16.0F, ACCENT, false,
                    f -> set.accept(stepAxis(cur.get(), axis, round(-8.0F + (float) f * 16.0F, 0.25F))),
                    d -> set.accept(stepAxis(cur.get(), axis, Mth.clamp(stepOf(cur.get(), axis) + (float) d * wheelStep(0.25F),
                            -HologramRepeat.MAX_STEP, HologramRepeat.MAX_STEP))),
                    axes[i] + ": blocks between one copy and the next along " + "XYZ".charAt(i) + ". Drag or scroll.",
                    new Num(-HologramRepeat.MAX_STEP, HologramRepeat.MAX_STEP, v, nv -> set.accept(stepAxis(cur.get(), axis, (float) nv))));
        }
        // quick directions: one block per copy
        String[][] dirs = { { "Forward", "0", "0", "1" }, { "Back", "0", "0", "-1" }, { "Side", "1", "0", "0" }, { "Up", "0", "1", "0" } };
        int cw = (w - 3 * 3) / 4;
        for (int i = 0; i < dirs.length; i++) {
            String[] d = dirs[i];
            float dx = Float.parseFloat(d[1]), dy = Float.parseFloat(d[2]), dz = Float.parseFloat(d[3]);
            boolean on = r.dx() == dx && r.dy() == dy && r.dz() == dz;
            chip(g, mx, my, x + i * (cw + 3), y, i == 3 ? w - 3 * (cw + 3) : cw, d[0], on, () -> {
                this.editor.creatorPushUndo();
                set.accept(cur.get().withStep(dx, dy, dz));
            }).tooltip = "Repeat " + d[0].toLowerCase(Locale.ROOT) + ": one block between copies";
        }
        y += ROW + 2;
        float delay = r.delay();
        y = slider(g, mx, my, x, y, w, "Delay", delay <= 0.0F ? "none" : String.format(Locale.ROOT, "%.2fs", delay), delay / 10.0F, ACCENT, false,
                f -> set.accept(cur.get().withDelay(round((float) f * 10.0F, 0.05F))),
                d -> set.accept(cur.get().withDelay(Mth.clamp(cur.get().delay() + (float) d * wheelStep(0.05F), 0.0F, HologramRepeat.MAX_DELAY))),
                "Delay: each copy starts its animation this many seconds after the one before. Drag or scroll.",
                new Num(0, HologramRepeat.MAX_DELAY, delay, nv -> set.accept(cur.get().withDelay((float) nv))));
        int hw = (w - 3) / 2;
        chip(g, mx, my, x, y, hw, "Together", !r.chain(), () -> {
            this.editor.creatorPushUndo();
            set.accept(cur.get().withChain(false));
        }).tooltip = "Repeat mode Together: every copy shows at once, each one delay later";
        chip(g, mx, my, x + hw + 3, y, w - hw - 3, "Chain", r.chain(), () -> {
            this.editor.creatorPushUndo();
            HologramRepeat c = cur.get();
            set.accept(c.withChain(true).withDelay(c.delay() > 0.0F ? c.delay() : 1.0F));
        }).tooltip = "Repeat mode Chain: one copy at a time; when one ends the next starts, then it loops";
        y += ROW + 2;
        chip(g, mx, my, x, y, w, "Remove copies", false, () -> {
            this.editor.creatorPushUndo();
            set.accept(HologramRepeat.NONE);
        }).tooltip = "Remove copies: draw this " + what + " once again";
        return y + ROW + 4;
    }

    private HologramRepeat currentRepeat(String what, HologramRepeat fallback) {
        if ("group".equals(what)) {
            HologramGroup gr = selectedGroup();
            return gr == null ? fallback : gr.repeat();
        }
        List<HologramLayer> layers = this.editor.creatorLayers();
        int sel = this.editor.creatorSelectedLayer();
        return sel >= 0 && sel < layers.size() ? layers.get(sel).repeat() : fallback;
    }

    private static float stepOf(HologramRepeat r, int axis) {
        return axis == 0 ? r.dx() : axis == 1 ? r.dy() : r.dz();
    }

    private static HologramRepeat stepAxis(HologramRepeat r, int axis, float v) {
        return r.withStep(axis == 0 ? v : r.dx(), axis == 1 ? v : r.dy(), axis == 2 ? v : r.dz());
    }

    // ---- bounds ----

    /**
     * Extra range per world axis around the hologram's box. The hologram is drawn while any part of the widened box
     * is on screen, so big particles, long signs or keyed moves no longer vanish when their centre leaves the view.
     * The editor outlines the widened box in yellow.
     */
    private int renderBounds(GuiGraphics g, int mx, int my, int x, int y, int w) {
        dev.watdafawx.foxstweaks.hologram.HologramBounds b = this.editor.creatorBounds();
        float max = dev.watdafawx.foxstweaks.hologram.HologramBounds.MAX;
        String[] names = { "Extra X", "Extra Y", "Extra Z" };
        float[] vals = { b.x(), b.y(), b.z() };
        for (int i = 0; i < 3; i++) {
            final int axis = i;
            float v = vals[i];
            y = slider(g, mx, my, x, y, w, names[i], v <= 0.0F ? "off" : String.format(Locale.ROOT, "+%.1f", v), v / max, ACCENT, false,
                    f -> setBound(axis, round((float) f * max, 0.5F)),
                    d -> setBound(axis, Mth.clamp(boundOf(axis) + (float) d * wheelStep(0.5F), 0.0F, max)),
                    names[i] + ": blocks added on each side along " + "XYZ".charAt(i)
                            + " so the hologram keeps drawing when its middle is out of view",
                    new Num(0, max, v, nv -> setBound(axis, (float) nv)));
        }
        if (!b.isNone()) {
            chip(g, mx, my, x, y, w, "Reset range", false, () -> {
                this.editor.creatorPushUndo();
                this.editor.creatorSetBounds(dev.watdafawx.foxstweaks.hologram.HologramBounds.NONE);
            }).tooltip = "Reset range: back to the hologram's own box";
            y += ROW + 2;
        }
        return y + 2;
    }

    private float boundOf(int axis) {
        var b = this.editor.creatorBounds();
        return axis == 0 ? b.x() : axis == 1 ? b.y() : b.z();
    }

    private void setBound(int axis, float v) {
        var b = this.editor.creatorBounds();
        this.editor.creatorSetBounds(new dev.watdafawx.foxstweaks.hologram.HologramBounds(
                axis == 0 ? v : b.x(), axis == 1 ? v : b.y(), axis == 2 ? v : b.z()));
    }

    // ---------------------------------------------------------------- effect helpers

    private void updateEffect(int index, java.util.function.UnaryOperator<HologramEffect> fn) {
        List<HologramEffect> cur = new ArrayList<>(this.editor.creatorEffects());
        if (index < 0 || index >= cur.size())
            return;
        cur.set(index, fn.apply(cur.get(index)));
        this.editor.creatorSetEffects(cur);
    }

    private void applyBuiltin(BuiltinLook look) {
        List<HologramEffect> cur = new ArrayList<>(this.editor.creatorEffects());
        cur.removeIf(e -> e.type().isFx());
        List<HologramEffect> next = new ArrayList<>(look.fx);
        next.addAll(cur);
        if (next.size() > HologramSpec.MAX_EFFECTS)
            next = next.subList(0, HologramSpec.MAX_EFFECTS);
        this.editor.creatorPushUndo();
        this.editor.creatorSetEffects(next, HologramMultiEdit.Effects.FX);
        this.hsvSource = -1;
        this.gradStop = 0;
        toast(look.fx.isEmpty() ? "Look cleared" : "Applied " + look.name);
    }

    /** A saved look replaces the whole stack (colour, FX and motion), as it does in the full panel. */
    private void applySaved(HologramEditorPrefs.Look look) {
        this.editor.creatorPushUndo();
        this.editor.creatorSetEffects(look.effects(), HologramMultiEdit.Effects.ALL);
        this.hsvSource = -1;
        this.gradStop = 0;
        toast("Applied " + look.name());
    }

    private void saveLook() {
        HologramEditorPrefs.addLook(this.editor.creatorEffects());
        toast("Saved as a look");
    }

    /**
     * LOOKS in the simple drawer: the same tiles as the full panel's left side (built-in looks, your saved looks, a
     * save tile) for the selected part or group. A built-in look replaces the FX and keeps the motion; one undo step.
     */
    private int renderLooks(GuiGraphics g, int mx, int my, int x, int y, int w) {
        int gap = 4;
        int cols = w >= 190 ? 4 : 3;
        int tile = (w - gap * (cols - 1)) / cols;
        int tileH = Math.max(16, tile * 2 / 3);
        List<HologramEditorPrefs.Look> saved = HologramEditorPrefs.looks();
        int nb = BUILTIN_LOOKS.size();
        int count = nb + saved.size() + 1;
        for (int i = 0; i < count; i++) {
            int tx = x + (i % cols) * (tile + gap);
            int ty = y + (i / cols) * (tileH + 13);
            boolean hover = mx >= tx && mx < tx + tile && my >= ty && my < ty + tileH
                    && my >= this.hitClipTop && my < this.hitClipBottom;
            if (i < nb) {
                BuiltinLook look = BUILTIN_LOOKS.get(i);
                drawLookTile(g, tx, ty, tile, tileH, look.c1, look.c2, look.stripes, look.name.equals("Prism"), hover);
                lookLabel(g, look.name, tx, ty + tileH + 2, tile, hover ? ACCENT : MUTED, "look " + look.name);
                Hit h = hit(tx, ty, tile, tileH + 11);
                h.click = () -> applyBuiltin(look);
                h.tooltip = look.fx.isEmpty() ? "Remove every look effect (keeps motion)" : "Apply " + look.name + " (keeps motion)";
            } else if (i < nb + saved.size()) {
                int si = i - nb;
                HologramEditorPrefs.Look look = saved.get(si);
                int[] c = lookColours(look.effects());
                drawLookTile(g, tx, ty, tile, tileH, c[0], c[1], false, false, hover);
                g.drawString(this.font, "★", tx + tile - 8, ty + 1, GOLD, false);
                lookLabel(g, look.name(), tx, ty + tileH + 2, tile, hover ? ACCENT : MUTED, "saved look " + look.name());
                Hit h = hit(tx, ty, tile, tileH + 11);
                h.click = () -> applySaved(look);
                h.rightClick = () -> {
                    HologramEditorPrefs.removeLook(si);
                    toast("Deleted " + look.name());
                };
                h.tooltip = "Apply your look " + look.name() + " (colour, FX and motion)  ·  right-click deletes";
            } else {
                g.fill(tx, ty, tx + tile, ty + tileH, hover ? SURFACE_HOT : SURFACE);
                outline(g, tx, ty, tile, tileH, hover ? ACCENT : hair(0x30));
                String plus = this.font.width("+ Save") <= tile - 8 ? "+ Save" : "+";
                int plusX = tx + (tile - this.font.width(plus)) / 2;
                g.drawString(this.font, plus, plusX, ty + (tileH - 8) / 2, hover ? ACCENT : MUTED, false);
                noteFit("save look tile", plusX, plusX + this.font.width(plus), tx + 3, tx + tile - 3);
                lookLabel(g, "yours", tx, ty + tileH + 2, tile, FAINT, "yours label");
                Hit h = hit(tx, ty, tile, tileH + 11);
                h.click = this::saveLook;
                h.tooltip = "Save look: keep this colour, FX and motion as one of your looks";
            }
        }
        int rows = (count + cols - 1) / cols;
        return y + rows * (tileH + 13) + 2;
    }

    /** A tile caption, centred; the fit check sees the whole name, so a caption cut by a narrow tile fails it. */
    private void lookLabel(GuiGraphics g, String text, int x, int y, int w, int color, String what) {
        int tw = this.font.width(text);
        noteFit(what, x + (w - tw) / 2, x + (w - tw) / 2 + tw, x, x + w);
        label(g, text, x, y, w, color);
    }

    private static int indexOf(List<HologramEffect> effects, HologramEffect.Type type) {
        for (int i = 0; i < effects.size(); i++)
            if (effects.get(i).type() == type)
                return i;
        return -1;
    }

    private static int[] lookColours(List<HologramEffect> effects) {
        int grad = indexOf(effects, HologramEffect.Type.GRADIENT);
        if (grad >= 0)
            return new int[] { effects.get(grad).color() | 0xFF000000, effects.get(grad).color2() | 0xFF000000 };
        int tint = indexOf(effects, HologramEffect.Type.TINT);
        if (tint >= 0) {
            int c = effects.get(tint).color() | 0xFF000000;
            return new int[] { lerpColour(0xFF000000, c, 0.35F), c };
        }
        return new int[] { 0xFF2A2F38, 0xFF6B7383 };
    }

    private static float snap(HologramEffect.Type type, float v) {
        float step = type.amountStep() / 2.0F;
        return step > 0 ? Math.round(v / step) * step : v;
    }

    private static String amountText(HologramEffect e) {
        return switch (e.type()) {
            case SPIN -> Math.round(e.strength()) + "°/s";
            case SWAY, FLIP -> Math.round(e.strength()) + "°";
            case BOB, ORBIT, SLIDE, BOUNCE -> String.format(Locale.ROOT, "%.2f blocks", e.strength());
            default -> Math.round(e.strength() * 100) + "%";
        };
    }

    private static String glyph(HologramEffect.Type type) {
        return switch (type) {
            case TINT -> "■";
            case GRADIENT -> "▤";
            case SCANLINE -> "≡";
            case GLITCH -> "⚡";
            case PULSE -> "☀";
            case RAINBOW -> "❂";
            case FLICKER -> "░";
            case TREMOR -> "≈";
            case WOBBLE -> "∿";
            case JUMP -> "⤒";
            case SPIN -> "↻";
            case SWAY -> "↔";
            case BOB -> "↕";
            case ORBIT -> "◌";
            case SLIDE -> "⇄";
            case BREATHE -> "◎";
            case HEARTBEAT -> "♥";
            case FLIP -> "↺";
            case BOUNCE -> "⤴";
            case WALK -> "→";
            case ATTACK -> "⚔";
            case HURT -> "✖";
            case DEATH -> "☠";
            case SNEAK -> "↘";
            case RUN, FLY, SWIM, REST, ROAR, SNIFF, CROAK, ROLL -> type.shortName();
        };
    }

    private static String describe(HologramEffect.Type type) {
        return switch (type) {
            case SCANLINE -> "Sweeping sci-fi scan bands";
            case GLITCH -> "Glitch bursts with a colour flash";
            case PULSE -> "Brightness pulse";
            case RAINBOW -> "Cycles through every colour";
            case FLICKER -> "Blinks out for a frame now and then";
            case TREMOR -> "Small fast shake";
            case WOBBLE -> "Squash and stretch";
            case JUMP -> "Mistimed vertical snap";
            case SPIN -> "Turns forever";
            case BOB -> "Floats up and down";
            case SWAY -> "Rocks back and forth";
            case ORBIT -> "Circles around";
            case SLIDE -> "Glides side to side";
            case BREATHE -> "Grows and shrinks";
            case HEARTBEAT -> "Double thump";
            case FLIP -> "Coin flip, then rests";
            case BOUNCE -> "Hops";
            case WALK -> "Walk cycle";
            case ATTACK -> "Swings its arms";
            case HURT -> "Red hurt flash";
            case DEATH -> "Falls over and gets up";
            case SNEAK -> "Crouches";
            default -> type.shortName();
        };
    }

    // ---------------------------------------------------------------- input

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        this.lastMouseX = mx;
        this.lastMouseY = my;
        if (this.shortcuts) {
            // Modal: the sheet's own controls answer, a click outside it closes it, a click inside is swallowed.
            if (!inRect(mx, my, this.scX, this.scY, this.scW, this.scH)) {
                this.shortcuts = false;
                return true;
            }
            for (int i = this.hits.size() - 1; i >= 0; i--) {
                Hit h = this.hits.get(i);
                if (h.modal && h.click != null && h.contains(mx, my) && button == 0) {
                    h.click.run();
                    break;
                }
            }
            return true;
        }
        if (this.confirmDiscard) {
            // Modal: only the prompt's own buttons answer; a click anywhere else is swallowed.
            for (int i = this.hits.size() - 1; i >= 0; i--) {
                Hit h = this.hits.get(i);
                if (h.modal && h.click != null && h.contains(mx, my) && button == 0) {
                    h.click.run();
                    break;
                }
            }
            return true;
        }
        if (this.numberBox.visible && this.numberBox.isMouseOver(mx, my)) {
            setFocused(this.numberBox);
            this.numberBox.setFocused(true);
            return super.mouseClicked(mx, my, button);
        }
        if (this.numKey != null)
            commitNumber(); // a click anywhere else applies what was typed, then does its own job
        if (this.tlBox != null && this.tlBox.isFocused()) {
            if (this.tlBox.visible && this.tlBox.isMouseOver(mx, my))
                return super.mouseClicked(mx, my, button);
            tlCommitBox(); // a click elsewhere applies what was typed
        }
        if (this.tlOpen && tlMenuClickOutside(mx, my))
            return true;
        if (this.tlOpen && button == 2 && mx >= this.tlLaneX && mx < this.tlLaneX + this.tlLaneW
                && my >= this.tlRulerY && my < this.dockY + this.dockH) {
            this.tlPanning = true;
            return true;
        }
        if (this.groupBox.visible && this.groupBox.isMouseOver(mx, my)) {
            setFocused(this.groupBox);
            this.groupBox.setFocused(true);
            return super.mouseClicked(mx, my, button);
        }
        if (renaming())
            commitRename();
        if (this.fxSearch.visible && this.fxSearch.isMouseOver(mx, my)) {
            setFocused(this.fxSearch);
            this.fxSearch.setFocused(true);
            return super.mouseClicked(mx, my, button);
        }
        if (this.fontSearch.visible && this.fontSearch.isMouseOver(mx, my)) {
            this.textBox.setFocused(false);
            this.hexBox.setFocused(false);
            setFocused(this.fontSearch);
            this.fontSearch.setFocused(true);
            return super.mouseClicked(mx, my, button);
        }
        if (this.fontSearch.isFocused()) {
            this.fontSearch.setFocused(false);
            setFocused(null);
        }
        if (this.lookSearch.visible && this.lookSearch.isMouseOver(mx, my)) {
            this.textBox.setFocused(false);
            this.hexBox.setFocused(false);
            setFocused(this.lookSearch);
            this.lookSearch.setFocused(true);
            return super.mouseClicked(mx, my, button);
        }
        if (this.lookSearch.isFocused()) {
            this.lookSearch.setFocused(false);
            setFocused(null);
        }
        if (this.hexBox.visible && this.hexBox.isMouseOver(mx, my)) {
            this.textBox.setFocused(false);
            setFocused(this.hexBox);
            this.hexBox.setFocused(true);
            return super.mouseClicked(mx, my, button);
        }
        if (this.textBox.visible && this.textBox.isMouseOver(mx, my)) {
            this.hexBox.setFocused(false);
            setFocused(this.textBox);
            this.textBox.setFocused(true);
            return super.mouseClicked(mx, my, button);
        }
        if (this.hexBox.isFocused() || this.textBox.isFocused()) {
            this.hexBox.setFocused(false);
            this.textBox.setFocused(false);
            setFocused(null);
        }
        if (this.ctxMenu != null && !inRect(mx, my, this.ctxX - 1, this.ctxY - 1, this.ctxW + 2, this.ctxH + 2)) {
            // Outside the right-click menu: close it and swallow the click, like the "···" popover.
            this.ctxMenu = null;
            return true;
        }
        if (this.barMenu && !(mx >= this.barMenuX - 1 && mx < this.barMenuX + this.barMenuW + 2
                && my >= this.barMenuY - 1 && my < this.barMenuY + this.barMenuH + 1)) {
            // Outside the popover: close it. A click on its own button falls through and toggles it back shut.
            boolean onToggle = false;
            for (Hit h : this.hits)
                if (h.menuToggle && h.contains(mx, my))
                    onToggle = true;
            if (!onToggle) {
                this.barMenu = false;
                return true;
            }
        }
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            Hit h = this.hits.get(i);
            if (!h.contains(mx, my))
                continue;
            if (button == 1 && h.rightClick != null) {
                h.rightClick.run();
                return true;
            }
            // A control that cycles through values goes the other way on a right click.
            if (button == 1 && h.click != null && h.cycles) {
                this.backward = true;
                try {
                    h.click.run();
                } finally {
                    this.backward = false;
                }
                return true;
            }
            if (button == 0 && h.drag != null) {
                if (!h.noUndo)
                    this.editor.creatorPushUndo();
                this.activeDrag = h.drag;
                this.tlDragPress = true;
                try {
                    h.drag.at(mx, my);
                } finally {
                    this.tlDragPress = false;
                }
                return true;
            }
            if (button == 0 && h.click != null) {
                h.click.run();
                return true;
            }
            if (h.click != null || h.drag != null || h.rightClick != null)
                return true;
        }
        if (insidePanels(mx, my))
            return true;
        if (button == 0 && this.editor.creatorGizmoBegin(mx, my, this.width, this.height,
                altHeld(), devShift || hasShiftDown(), hasControlDown()))
            return true;
        if (button == 0 && !gizmoCovered(mx, my)) {
            // Released without moving, this picks the part under the mouse; moved, it is the camera look it always was.
            this.worldPressing = true;
            this.worldPressX = mx;
            this.worldPressY = my;
        }
        if (button == 0 || button == 1) {
            this.orbiting = true;
            return true;
        }
        if (button == 2) {
            this.panning = true;
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (this.tlPanning) {
            tlPan(-dx / Math.max(1, this.tlLaneW) * (tlV1() - tlV0()));
            return true;
        }
        if (this.activeDrag != null) {
            this.activeDrag.at(mx, my);
            return true;
        }
        if (this.editor.creatorGizmoDragging()) {
            this.editor.creatorGizmoDrag(mx, my);
            return true;
        }
        if (this.orbiting && HologramCamera.isActive()) {
            HologramCamera.turn(dx, dy);
            return true;
        }
        if (this.panning && HologramCamera.isActive()) {
            HologramCamera.pan(dx, dy);
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        this.tlPanning = false;
        if (this.tlResizing) {
            this.tlResizing = false;
            HologramEditorPrefs.setTlHeight(tlHeightPx);
        }
        // A curve dot's value range is frozen while it is dragged; let the graph re-fit now.
        this.tlDotDragging = false;
        this.tlFrozen.clear();
        if (button == 0 && this.worldPressing) {
            this.worldPressing = false;
            if (Math.hypot(mx - this.worldPressX, my - this.worldPressY) <= 3.0 && !this.editor.creatorGizmoDragging())
                worldPick(mx, my);
        }
        if (this.tlNarrowOnRelease != null) {
            Runnable narrow = this.tlNarrowOnRelease;
            this.tlNarrowOnRelease = null;
            narrow.run();
        }
        if (this.partDragFrom >= 0)
            finishPartDrag(mx, my);
        if (this.groupDragFrom != null)
            finishGroupDrag(mx, my);
        if (this.reorderFrom >= 0) {
            int from = this.reorderFrom;
            int to = this.reorderTo;
            this.reorderFrom = -1;
            this.reorderTo = -1;
            if (to >= 0 && to != from) {
                List<HologramEffect> cur = new ArrayList<>(this.editor.creatorEffects());
                if (from < cur.size() && to < cur.size()) {
                    HologramEffect moved = cur.remove(from);
                    cur.add(to, moved);
                    this.editor.creatorSetEffects(cur);
                    this.expanded = -1;
                }
            }
        }
        this.activeDrag = null;
        this.orbiting = false;
        this.panning = false;
        if (this.editor.creatorGizmoDragging()) {
            this.editor.creatorGizmoEnd();
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (sy == 0)
            return false;
        this.tlWheelX = mx;
        // Most specific first: a slider under the mouse beats the panel scroll that contains it.
        Hit best = null;
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            Hit h = this.hits.get(i);
            if (h.wheel != null && h.contains(mx, my)) {
                if (best == null || h.w * h.h < best.w * best.h)
                    best = h;
            }
        }
        if (best != null) {
            // A slider's value text is noUndo for its click (that only opens the typed box), but its wheel edits the value.
            boolean adjusts = (!best.noUndo || best.numLabel != null) && best.w * best.h < 4000;
            if (adjusts) {
                // One undo step per wheel gesture, not per notch: 30 notches on a slider used to take half the 64-step
                // history. Same control, same target, nothing else pushed since, and the last notch under 0.7 s ago.
                String key = best.tooltip + "@" + best.x + "," + best.y + "#" + this.editor.creatorSelectedLayer() + "/"
                        + this.editor.creatorSelectedGroup() + "/" + this.editor.creatorRootSelected();
                long now = System.currentTimeMillis();
                boolean same = key.equals(this.wheelUndoKey) && now - this.wheelUndoMs < 700L
                        && this.editor.creatorUndoTop() != null && this.editor.creatorUndoTop() == this.wheelUndoTop;
                if (!same) {
                    this.editor.creatorPushUndo();
                    this.wheelUndoTop = this.editor.creatorUndoTop();
                }
                this.wheelUndoKey = key;
                this.wheelUndoMs = now;
            }
            best.wheel.accept(Math.signum(sy));
            return true;
        }
        if (!insidePanels(mx, my) && HologramCamera.isActive()) {
            HologramCamera.dolly(Math.signum(sy) * (hasShiftDown() ? 0.35 : 1.0));
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (this.shortcuts) {
            // Modal: Esc closes the sheet, the arrows scroll it, everything else is swallowed.
            if (key == GLFW.GLFW_KEY_ESCAPE)
                this.shortcuts = false;
            else if (key == GLFW.GLFW_KEY_DOWN)
                this.shortcutsScroll += 20;
            else if (key == GLFW.GLFW_KEY_UP)
                this.shortcutsScroll -= 20;
            return true;
        }
        if (this.numKey != null && this.numberBox.isFocused()) {
            // First of all: Esc closes the number box before it closes the drawer, the menu or the editor.
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                closeNumber();
                return true;
            }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                if (parseNumber(this.numberBox.getValue()) != null)
                    commitNumber();
                return true; // bad text stays open with its red border
            }
            return super.keyPressed(key, scan, mods);
        }
        if (this.tlBox != null && this.tlBox.isFocused()) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                if (tlBoxValue(this.tlBox.getValue()) != null)
                    tlCommitBox(); // bad text stays open with its red border
                return true;
            }
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                tlCloseBox();
                return true;
            }
            return super.keyPressed(key, scan, mods);
        }
        if (this.groupBox.isFocused()) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                commitRename();
                return true;
            }
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                cancelRename();
                return true;
            }
            return super.keyPressed(key, scan, mods);
        }
        if (key == GLFW.GLFW_KEY_SLASH && (mods & GLFW.GLFW_MOD_SHIFT) != 0 && !this.confirmDiscard && !textFocused()) {
            openShortcuts(); // "?" on layouts where it is Shift + the slash key; charTyped covers the others
            return true;
        }
        if (key == GLFW.GLFW_KEY_F2 && !this.confirmDiscard && !this.textBox.isFocused() && !this.hexBox.isFocused()
                && !this.fontSearch.isFocused() && !this.lookSearch.isFocused()) {
            // F2 names the selected group or part in place, like a file manager.
            String gid = this.editor.creatorSelectedGroup();
            if (gid != null) {
                for (HologramGroup gr : this.editor.creatorGroups())
                    if (gr.id().equals(gid))
                        startRename(gid, gr.name());
            } else if (this.editor.creatorSelectedLayer() >= 0)
                startRenamePart(this.editor.creatorSelectedLayer());
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE && this.ctxMenu != null) {
            this.ctxMenu = null;
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE && this.barMenu) {
            this.barMenu = false;
            return true;
        }
        if (this.fxPickerOpen) {
            // The screen-effect picker: Esc clears the search first, then goes back to the start cards; Enter picks the first match.
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                if (!this.fxSearch.getValue().isEmpty())
                    this.fxSearch.setValue("");
                else
                    closeFxPicker();
                return true;
            }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                List<FxEntry> m = fxMatches();
                if (!m.isEmpty() && !(this.addOpen && this.editor.creatorLayers().size() >= HologramLayer.MAX_LAYERS))
                    pickCard(SCREEN_CARD + java.util.Arrays.asList(FX_ENTRIES).indexOf(m.get(0)));
                return true;
            }
            if (this.fxSearch.isFocused())
                return super.keyPressed(key, scan, mods);
        }
        if (this.fontSearch.isFocused()) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_ESCAPE) {
                this.fontSearch.setFocused(false);
                setFocused(null);
                return true;
            }
            return super.keyPressed(key, scan, mods);
        }
        if (this.lookSearch.isFocused()) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                // Esc clears the query first; with nothing typed it closes the panel as it always did.
                if (!this.lookSearch.getValue().isEmpty()) {
                    this.lookSearch.setValue("");
                    this.lookSearch.setFocused(false);
                    setFocused(null);
                } else {
                    this.lookSearch.setFocused(false);
                    setFocused(null);
                    closeSide();
                }
                return true;
            }
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                this.lookSearch.setFocused(false);
                setFocused(null);
                return true;
            }
            return super.keyPressed(key, scan, mods);
        }
        if (this.confirmDiscard) {
            // The discard prompt is modal: Esc keeps editing, Enter saves, everything else is swallowed.
            if (key == GLFW.GLFW_KEY_ESCAPE)
                this.confirmDiscard = false;
            else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)
                this.editor.saveAndClose();
            return true;
        }
        // Esc undoes the most transient thing first: a drag in progress, then a timeline popover, then panels.
        if (key == GLFW.GLFW_KEY_ESCAPE && !this.textBox.isFocused()) {
            if (this.editor.creatorGizmoDragging()) {
                this.editor.creatorGizmoCancel();
                return true;
            }
            if (this.tlOpen && this.tlMenu != null) {
                this.tlMenu = null;
                return true;
            }
            if (this.tlOpen && this.tlCurveOpen) {
                this.tlCurveOpen = false;
                return true;
            }
            if (this.tlOpen && this.tlCurves) {
                this.tlCurves = false;
                return true;
            }
        }
        if (key == GLFW.GLFW_KEY_ESCAPE && this.colourPop) {
            if (this.hexBox.isFocused()) {
                this.hexBox.setFocused(false);
                setFocused(null);
                this.hsvSource = -1;
            } else
                this.colourPop = false;
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE && !this.textBox.isFocused() && (this.simpleLooks || this.simpleFonts)) {
            if (this.simpleLooks && !this.lookSearch.getValue().isEmpty()) {
                this.lookSearch.setValue(""); // clears the query before the panel goes
                return true;
            }
            closeSide();
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE && !this.textBox.isFocused() && (this.addOpen || simpleDrawer)) {
            if (!this.addOpen)
                simpleDrawer = false;
            this.addOpen = false;
            return true;
        }
        if (this.textBox.isFocused()) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                this.textBox.insertText(textCodes ? "\\n" : String.valueOf(HologramTextEdit.BREAK));
                return true;
            }
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                this.textBox.setFocused(false);
                setFocused(null);
                return true;
            }
            return super.keyPressed(key, scan, mods);
        }
        if (this.hexBox.isFocused()) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_ESCAPE) {
                this.hexBox.setFocused(false);
                setFocused(null);
                this.hsvSource = -1;
                return true;
            }
            return super.keyPressed(key, scan, mods);
        }
        if (key == GLFW.GLFW_KEY_ESCAPE && this.editor.creatorGizmoDragging()) {
            this.editor.creatorGizmoCancel();
            return true;
        }
        if (this.tlOpen && tlKeyPressed(key, mods))
            return true;
        if (key >= GLFW.GLFW_KEY_1 && key <= GLFW.GLFW_KEY_3) {
            // Same as the bar's Move/Turn/Size buttons: pressing the lit one again hides the handles. There is no "4 = off"
            // key any more: it hid the handles with nothing on the bar to say so.
            HologramGizmo.Mode m = HologramGizmo.Mode.values()[key - GLFW.GLFW_KEY_1];
            this.editor.creatorSetGizmoMode(this.editor.creatorGizmoMode() == m ? HologramGizmo.Mode.OFF : m);
            return true;
        }
        if (key == GLFW.GLFW_KEY_Z && hasControlDown()) {
            if (hasShiftDown())
                this.editor.redo();
            else
                this.editor.undo();
            this.hsvSource = -1;
            return true;
        }
        if (key == GLFW.GLFW_KEY_Y && hasControlDown()) {
            this.editor.redo();
            this.hsvSource = -1;
            return true;
        }
        if (key == GLFW.GLFW_KEY_F) {
            this.editor.creatorFrameCamera();
            return true;
        }
        // Delete only: Enter leaves the text box, so "type, Enter, Backspace to fix a typo" used to remove the part.
        if (key == GLFW.GLFW_KEY_DELETE) {
            int sel = this.editor.creatorSelectedLayer();
            List<HologramLayer> layers = this.editor.creatorLayers();
            if (!this.editor.creatorRootSelected() && this.editor.creatorSelectedGroup() == null && sel >= 0 && sel < layers.size()) {
                if (layers.size() > 1) {
                    String removed = layers.get(sel).shortName();
                    this.editor.creatorRemoveSelection(sel);
                    this.expanded = -1;
                    this.hsvSource = -1;
                    toast("Removed " + removed);
                } else {
                    toast("Can't remove the last part");
                }
                return true;
            }
        }
        if (key == GLFW.GLFW_KEY_C && hasControlDown() && hasShiftDown()) {
            HologramLayer l = this.editor.creatorRootSelected() ? null : selectedLayer();
            if (l != null) {
                copyPartState(l);
                return true;
            }
        }
        if (key == GLFW.GLFW_KEY_V && hasControlDown() && hasShiftDown()) {
            int sel = this.editor.creatorSelectedLayer();
            if (!this.editor.creatorRootSelected() && sel >= 0 && HologramClipboard.hasLayerState()) {
                pastePartState(sel);
                return true;
            }
        }
        if (key == GLFW.GLFW_KEY_D && (hasControlDown() || (mods & GLFW.GLFW_MOD_CONTROL) != 0)) {
            int sel = this.editor.creatorSelectedLayer();
            List<HologramLayer> layers = this.editor.creatorLayers();
            if (!this.editor.creatorRootSelected() && sel >= 0 && layers.size() < HologramLayer.MAX_LAYERS) {
                this.editor.creatorDuplicateSelection(sel);
                toast("Duplicated part");
                return true;
            }
        }
        if (key == GLFW.GLFW_KEY_S && hasControlDown()) {
            this.editor.saveAndClose();
            return true;
        }
        if (key == GLFW.GLFW_KEY_B && !hasControlDown()) {
            // B browses for what the selected part is: blocks for a block, mobs for a mob, and so on.
            HologramLayer l = this.editor.creatorRootSelected() || this.editor.creatorSelectedGroup() != null ? null : selectedLayer();
            int mode = l == null ? -1 : switch (l.kind()) {
                case BLOCK -> HologramScreen.PICK_BLOCKS;
                case ENTITY -> HologramScreen.PICK_ENTITIES;
                case PARTICLE -> HologramScreen.PICK_PARTICLES;
                case ITEM -> HologramScreen.PICK_ITEMS;
                default -> -1;
            };
            // Anything else (text, picture, the whole hologram, a group) browses blocks, as B always did.
            this.editor.creatorOpenPicker(this, mode >= 0 ? mode : HologramScreen.PICK_BLOCKS);
            return true;
        }
        if (key == GLFW.GLFW_KEY_H && !hasControlDown()) {
            String gid = this.editor.creatorSelectedGroup();
            if (gid != null) {
                // Same as the group's eye: keys visibility while the timeline is open.
                if (this.tlOpen) {
                    tlKeyVisibleGroup(gid);
                } else {
                    this.editor.creatorToggleGroupEye(gid);
                    toast("Toggled group visibility");
                }
                return true;
            }
            int sel = this.editor.creatorSelectedLayer();
            List<HologramLayer> layers = this.editor.creatorLayers();
            if (!this.editor.creatorRootSelected() && sel >= 0 && sel < layers.size()) {
                // Same as the part's eye button: keys visibility while the timeline is open, else the whole selection.
                if (this.tlOpen) {
                    tlKeyVisible(sel);
                } else {
                    boolean wasVis = layers.get(sel).visible();
                    this.editor.creatorToggleLayerEye(sel);
                    toast(wasVis ? "Hidden" : "Visible");
                }
                return true;
            }
        }
        if (key == GLFW.GLFW_KEY_G && !hasControlDown()) {
            String gid = this.editor.creatorSelectedGroup();
            HologramGroup group = gid == null ? null : groupById(this.editor.creatorGroups(), gid);
            if (group != null) {
                boolean wasGlow = group.fullbright();
                this.editor.creatorPushUndo();
                this.editor.creatorUpdateGroup(gid, gr -> gr.withFullbright(!gr.fullbright()));
                toast(wasGlow ? "Glow off" : "Glow on");
                return true;
            }
            int sel = this.editor.creatorSelectedLayer();
            List<HologramLayer> layers = this.editor.creatorLayers();
            if (!this.editor.creatorRootSelected() && sel >= 0 && sel < layers.size()) {
                if (!hasGlow(layers.get(sel).kind()) && this.editor.creatorSelectionCount() <= 1) {
                    toast("This part has no glow setting");
                    return true;
                }
                boolean wasGlow = layers.get(sel).fullbright();
                this.editor.creatorPushUndo();
                this.editor.creatorUpdateLayer(sel, l -> l.withFullbright(!l.fullbright()));
                toast(wasGlow ? "Glow off" : "Glow on");
                return true;
            }
        }
        if (key == GLFW.GLFW_KEY_P && !hasControlDown()) {
            HologramRenderer.setPaused(!HologramRenderer.isPaused());
            toast(HologramRenderer.isPaused() ? "Paused" : "Playing");
            return true;
        }
        // K adds a path waypoint only while the whole hologram (whose PATH it is) is selected; on a part it did nothing
        // visible there and quietly turned a still hologram into a moving one.
        if (key == GLFW.GLFW_KEY_K && !hasControlDown() && this.editor.creatorRootSelected()) {
            this.editor.creatorAddPathPoint();
            var next = this.editor.creatorPath();
            toast("Added waypoint #" + (next == null ? 1 : next.points().size()));
            return true;
        }
        if (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN) {
            int dir = key == GLFW.GLFW_KEY_UP ? -1 : 1;
            int sel = this.editor.creatorSelectedLayer();
            List<HologramLayer> layers = this.editor.creatorLayers();
            if (!layers.isEmpty()) {
                if (hasAltDown() && !this.editor.creatorRootSelected() && sel >= 0 && layers.size() > 1) {
                    int target = sel + dir;
                    if (target >= 0 && target < layers.size())
                        this.editor.creatorMoveLayer(sel, dir);
                } else {
                    int next = this.editor.creatorRootSelected()
                            ? (dir > 0 ? 0 : layers.size() - 1)
                            : Mth.clamp(sel + dir, 0, layers.size() - 1);
                    this.editor.creatorSelectLayer(next);
                    this.expanded = -1;
                    this.hsvSource = -1;
                }
                return true;
            }
        }
        if (this.minecraft != null && this.minecraft.player != null) {
            if (this.minecraft.options.keyChat.matches(key, scan)) {
                this.minecraft.tell(() -> this.minecraft.setScreen(new HologramChatScreen("", this)));
                return true;
            }
            if (this.minecraft.options.keyCommand.matches(key, scan)) {
                this.minecraft.tell(() -> this.minecraft.setScreen(new HologramChatScreen("/", this)));
                return true;
            }
        }
        if (key == GLFW.GLFW_KEY_ESCAPE && !this.startOpen && !this.addOpen) {
            requestCancel();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    private boolean insidePanels(double mx, double my) {
        return insideSimple(mx, my);
    }

    private static float wheelStep(float base) {
        if (hasControlDown())
            return base * 5.0F;
        if (hasShiftDown())
            return base * 0.2F;
        return base;
    }

    private static float round(float v, float step) {
        return Math.round(v / step) * step;
    }

    /** {@code text} cut to {@code maxW} pixels, ending in an ellipsis when something was left off. */
    private String ellipsize(String text, int maxW) {
        if (this.font.width(text) <= maxW)
            return text;

        int dots = this.font.width("…");
        return this.font.plainSubstrByWidth(text, Math.max(0, maxW - dots)) + "…";
    }

    /** One drawn run of text and the box it has to stay inside; only collected for the dev check. */
    public record TextFit(String what, int left, int right, int boundLeft, int boundRight) {
        public boolean fits() {
            return this.left >= this.boundLeft && this.right <= this.boundRight;
        }
    }

    private final List<TextFit> fits = new ArrayList<>();
    private boolean recordFits;

    private void noteFit(String what, int left, int right, int boundLeft, int boundRight) {
        if (this.recordFits)
            this.fits.add(new TextFit(what, left, right, boundLeft, boundRight));
    }

    private boolean recordChips;

    /** Chips and buttons whose label is wider than the control (and was cut) while a hit is visible on screen. */
    private void noteChip(String what, String label, int x, int w, int y) {
        if (!this.recordChips || y < 0 || y > this.height)
            return;
        int lw = this.font.width(label);
        int left = x + (w - lw) / 2;
        this.fits.add(new TextFit(what, Math.min(left, x + 2), Math.max(left + lw, x + w - 2), x, x + w));
        if (lw > w - 4)
            this.fits.add(new TextFit(what + " (cut)", x, x + lw + 4, x, x + w));
    }

    /** Dev check: also record every chip/button label (a label wider than its control is a cut label). */
    public void devRecordChipFits() {
        this.recordChips = true;
        devRecordFits();
    }

    /** Dev check: start collecting {@link TextFit}s; they cover the frames drawn since the last call. */
    public void devRecordFits() {
        this.recordFits = true;
        this.fits.clear();
    }

    /** Dev check: what the text layer's field shows. */
    public String devFieldText() {
        return this.textBox.getValue();
    }

    /** Dev check: focuses the text layer's field with the cursor at {@code at} and types {@code text} (a line feed is Enter). */
    public void devTypeText(int at, String text) {
        setFocused(this.textBox);
        this.textBox.setFocused(true);
        this.textBox.moveCursorTo(at, false);
        for (char c : text.toCharArray())
            if (c == '\n')
                keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0);
            else
                charTyped(c, 0);
    }

    /** Dev check: the theme picked in the cog menu. */
    public void devTheme(io.github.watdafawx.foxui.GuiKitTheme.Mode mode) {
        FoxKit.PREFS.saveThemeMode(mode);
        HologramUi.refreshTheme();
        init(this.minecraft, this.width, this.height);
    }

    /** Dev check: select characters {@code from..to} in the text layer's text box, as a drag would. */
    public void devSelectText(int from, int to) {
        this.textBox.setCursorPosition(to);
        this.textBox.setHighlightPos(from);
    }

    public List<TextFit> devFits() {
        return List.copyOf(this.fits);
    }

    private void toast(String text) {
        this.toast = text;
        this.toastUntil = System.currentTimeMillis() + 1800L;
    }


    // ---------------------------------------------------------------- simple mode: timeline strip
    //
    // Keyframes without the web editor. The strip replaces the bottom bar while open. One row for the whole hologram,
    // one per group and one per part; a diamond on a row is a key column, i.e. every pose and visibility key of that
    // target at that time. A row folds open into one sub-lane per track (pose props one by one, tint, effect strength),
    // where single keys are picked, typed in and given a colour. Editing goes through HologramScreen's creatorTimeline*
    // bridge, which also mirrors the keyed values at the playhead into the static values the handles and effect sliders
    // read, and keys edits of a tracked value made on a paused playhead.

    private boolean tlOpen;
    /** True while a drag hit receives its press (as opposed to a later mouse move). */
    private boolean tlDragPress;
    /** The key the curve popover was opened from (its "primary" key), or null for the first selected one. */
    @Nullable
    private TlRef tlCurvePrimary;
    /** Set by a press on a key of a larger selection; run on release when the press did not move anything. */
    private Runnable tlNarrowOnRelease;
    private boolean tlPlaying;
    /** The world's own clock drives the preview (the hologram as players see it); nothing can be keyed. */
    private boolean tlGameClock;
    private int tlScroll;
    /** The selected key column: target and time; NaN time = none. */
    @Nullable
    private HologramTimeline.TargetKind tlSelKind;
    private String tlSelId = "";
    private float tlSelTime = Float.NaN;
    /** Keys picked one by one (sub-lanes, Shift-click, a drag box); when not empty it is the selection. */
    private final List<TlRef> tlPicked = new ArrayList<>();
    private int tlLaneX, tlLaneW;
    /** Zoomed view of the clip ("Fit"); NaN = the whole clip. */
    private float tlView0 = Float.NaN, tlView1 = Float.NaN;
    /** Mouse x of the last wheel event (zoom anchors there), the ruler's top, and a middle-drag pan in progress. */
    private double tlWheelX;
    private int tlRulerY;
    private boolean tlPanning;
    /** Drag box over the lanes, in screen pixels; null when not boxing. */
    @Nullable
    private int[] tlBoxRect;
    @Nullable
    private DragFn tlBoxFn;
    /** Where each key diamond was drawn last frame, for the drag box. */
    private final List<TlKeyPos> tlKeyPos = new ArrayList<>();
    /** "+ Track" popover for this row target, or null. */
    @Nullable
    private TlRow tlMenu;
    private int tlMenuX, tlMenuY, tlMenuW, tlMenuH;
    private boolean tlCurveOpen;
    /** Inline exact entry: 0 time, 1 value; -1 when closed. */
    private int tlBoxField = -1;
    private boolean tlBoxShown;
    @Nullable
    private EditBox tlBox;

    // Value curves view and resizable strip (see tlCurvesView, layoutStrip).

    /** The lanes area shows a value graph of the selected target's numeric tracks instead of diamonds. */
    private boolean tlCurves;
    /** Curves view: the one track shown on its own (a sub-lane label or a legend click); time is unused. */
    @Nullable
    private TlRef tlSolo;
    /** What the curves view drew last frame: one entry per plotted track, and one per key dot. */
    private final List<DevPlot> tlPlots = new ArrayList<>();
    private final List<DevDot> tlDots = new ArrayList<>();
    private int tlGraphX, tlGraphY, tlGraphW, tlGraphH;
    /** Per-track value range held while a dot is dragged, so the scale does not move under the mouse. */
    private final java.util.Map<String, float[]> tlFrozen = new java.util.HashMap<>();
    private boolean tlDotDragging;
    /** Strip height in GUI px chosen by dragging its top edge; 0 = the default. Kept for the session and in the prefs. */
    private static int tlHeightPx = -1;
    private int tlMinH, tlMaxH;
    private boolean tlResizing;
    private int tlGripX0, tlGripW;
    /** Rows of key-dot room the graph needs before it is usable. */
    private static final int TL_GRAPH_MIN = 72;

    /** One curve of the curves view as drawn: its samples (time, value, pixel row) and the range it was scaled to. */
    public record DevPlot(HologramTimeline.Prop prop, int effect, String label, int colour, float lo, float hi,
                          float[] ts, float[] vals, int[] ys) {
    }

    /** One key dot of the curves view as drawn. */
    public record DevDot(int x, int y, HologramTimeline.Prop prop, int effect, float time, float value) {
    }

    private static final float[] TL_LENGTHS = { 1, 2, 3, 4, 5, 6, 8, 10, 12, 15, 20, 30, 45, 60, 90, 120 };
    private static final float[] TL_SNAPS = { 0.0F, 0.05F, 0.1F, 0.25F, -1.0F };
    private static final int[] TL_BPMS = { 60, 90, 100, 110, 120, 128, 140, 174 };
    private static final int[] TL_SWATCHES = { 0xFFFFFF, 0xFF4D5A, 0xFFC44D, 0x4DFF88, 0x4CC9F0, 0x8B5CFF, 0xFF7AD9, 0x202020 };
    /** Snap mode index into {@link #TL_SNAPS} (-1 there = beat), shared by every Creator. */
    private static int tlSnapMode = 1;
    private static int tlBpm = 120;
    /** Folded-open rows, "KIND:id". */
    private static final java.util.Set<String> tlExpanded = new java.util.HashSet<>();
    /** Copied keys, times relative to the earliest. */
    private static final List<TlClip> tlClipboard = new ArrayList<>();
    /** Dev checks hold Shift without a keyboard. */
    private static boolean devShift;

    /** One key: its track (target, prop, effect index) and time. */
    private record TlRef(HologramTimeline.TargetKind kind, String id, HologramTimeline.Prop prop, int effect, float time) {
        boolean sameTrack(HologramTimeline.Track t) {
            return t.target() == this.kind && t.id().equals(this.id) && t.prop() == this.prop && t.effect() == this.effect;
        }

        boolean at(float t) {
            return Math.abs(this.time - t) < 5.0E-4F;
        }

        TlRef moved(float dt) {
            return new TlRef(this.kind, this.id, this.prop, this.effect, Math.round((this.time + dt) * 1000.0F) / 1000.0F);
        }
    }

    private record TlKeyPos(int x, int y, List<TlRef> refs) {
    }

    private record TlClip(HologramTimeline.TargetKind kind, String id, HologramTimeline.Prop prop, int effect, float dt,
                          HologramTimeline.Key key) {
    }

    private HologramTimeline tlBase() {
        HologramTimeline tl = this.editor.creatorTimeline();
        return tl == null ? HologramTimeline.empty(4.0F) : tl;
    }

    private float tlLength() {
        return tlBase().length();
    }

    private boolean tlShift() {
        return devShift || hasShiftDown();
    }

    /** Where the playhead is: the paused time, or the time the renderer last drew while playing or on the game clock. */
    private double tlNow() {
        double t = this.tlPlaying || this.tlGameClock ? HologramTimelinePlayer.lastTime(this.editor.creatorId())
                : this.editor.creatorTimelineTime();
        return Double.isNaN(t) ? 0.0 : Mth.clamp(t, 0.0, tlLength());
    }

    private void tlSetOpen(boolean open) {
        if (open == this.tlOpen)
            return;
        this.tlOpen = open;
        this.tlPlaying = false;
        this.tlGameClock = false;
        this.tlMenu = null;
        this.tlCurveOpen = false;
        this.tlCurves = false;
        this.tlSolo = null;
        tlCloseBox();
        String id = this.editor.creatorId();
        if (open) {
            simpleDrawer = false;
            this.simpleLooks = this.simpleFonts = false;
            tlSeek(0.0);
            return;
        }
        this.editor.creatorTimelineSetTime(Double.NaN);
        HologramTimelinePlayer.setPlayhead(id, HologramTimelinePlayer.PlayheadMode.LIVE, 0.0);
        HologramTimeline tl = this.editor.creatorTimeline();
        // A timeline nobody keyed is not worth saving.
        if (tl != null && tl.tracks().isEmpty() && tl.audio().isEmpty())
            this.editor.creatorTimelineApply(null);
    }

    /**
     * Makes strip control {@code h} typeable through the shared number box: right-click opens it (a chip's left click
     * keeps cycling), and with {@code doubleClick} a double click does too (plain readouts with no click of their own).
     * While open the box is drawn over the control.
     */
    private void tlTyped(GuiGraphics g, Hit h, String label, Num num, boolean doubleClick) {
        String key = "tl|" + label;
        Runnable open = () -> openNumber(key, label, num);
        h.numLabel = label;
        h.rightClick = open;
        if (doubleClick) {
            h.noUndo = true;
            h.click = () -> {
                long t = System.currentTimeMillis();
                if (key.equals(this.lastNumClick) && t - this.lastNumClickMs < 400L) {
                    this.lastNumClick = "";
                    open.run();
                } else {
                    this.lastNumClick = key;
                    this.lastNumClickMs = t;
                }
            };
        }
        if (!key.equals(this.numKey))
            return;
        this.numShown = true;
        this.numActive = num;
        int bw = Math.max(h.w, 50);
        int bx = Mth.clamp(h.x, 2, this.width - bw - 2);
        boolean bad = parseNumber(this.numberBox.getValue()) == null;
        g.fill(bx, h.y, bx + bw, h.y + ROW - 1, WELL);
        outline(g, bx, h.y, bw, ROW - 1, bad ? NUM_BAD : ACCENT);
        this.numberBox.setX(bx + 3);
        this.numberBox.setY(h.y + 3);
        this.numberBox.setWidth(bw - 6);
        this.numberBox.setTextColor(bad ? NUM_BAD : TEXT);
    }

    /** The chip's value before the first click of a possible double click (the first click already cycled it). */
    private double tlDblBefore;

    /**
     * A double click on a chip whose single click cycles (Length, BPM) opens the typed box too. The first click cycles as
     * ever; the second, within 400 ms, puts the value back to what it was before the first click and opens the box on
     * that, so Esc leaves the chip exactly as it was and Enter sets what was typed.
     */
    private void tlDoubleClickChip(Hit h, String label, Num num) {
        String key = "tl|" + label;
        Runnable single = h.click;
        h.click = () -> {
            long t = System.currentTimeMillis();
            if (key.equals(this.lastNumClick) && t - this.lastNumClickMs < 400L) {
                this.lastNumClick = "";
                num.apply().accept(this.tlDblBefore);
                openNumber(key, label, new Num(num.min(), num.max(), this.tlDblBefore, num.apply(), num.noUndo()));
            } else {
                this.lastNumClick = key;
                this.lastNumClickMs = t;
                this.tlDblBefore = num.cur();
                if (single != null)
                    single.run();
            }
        };
    }

    /** Moves the paused playhead; the preview and the handles follow. */
    private void tlSeek(double t) {
        t = Mth.clamp(Math.round(t * 1000.0) / 1000.0, 0.0, tlLength());
        this.tlPlaying = false;
        this.tlGameClock = false;
        this.editor.creatorTimelineSetTime(t);
        HologramTimelinePlayer.setPlayhead(this.editor.creatorId(), HologramTimelinePlayer.PlayheadMode.PAUSE, t);
    }

    private void tlTogglePlay() {
        String id = this.editor.creatorId();
        if (this.tlPlaying) {
            tlSeek(tlNow());
            return;
        }
        double from = this.tlGameClock ? tlNow() : this.editor.creatorTimelineTime();
        if (Double.isNaN(from) || (tlBase().mode() == HologramTimeline.Mode.ONCE && from >= tlLength() - 1.0E-3))
            from = 0.0;
        this.tlGameClock = false;
        // Keying is off while playing: the playhead does not stand still, so there is no "on a key".
        this.editor.creatorTimelineSetTime(Double.NaN);
        HologramTimelinePlayer.setPlayhead(id, HologramTimelinePlayer.PlayheadMode.PLAY, from);
        this.tlPlaying = true;
    }

    /** Game clock: the preview runs as in the world (start trigger, loop), the editor's playhead lets go. */
    private void tlToggleClock() {
        if (this.tlGameClock) {
            tlSeek(tlNow());
            return;
        }
        this.tlPlaying = false;
        this.editor.creatorTimelineSetTime(Double.NaN);
        HologramTimelinePlayer.setPlayhead(this.editor.creatorId(), HologramTimelinePlayer.PlayheadMode.LIVE, 0.0);
        this.tlGameClock = true;
    }

    /** Applies a timeline change with one undo step; false (and a toast) when the caps refuse it. */
    private boolean tlApply(HologramTimeline next, boolean undo) {
        if (undo)
            this.editor.creatorPushUndo();
        String problem = this.editor.creatorTimelineApply(next);
        if (problem != null) {
            toast("Timeline full: " + problem);
            return false;
        }
        return true;
    }

    private void tlSetLength(float len) {
        HologramTimeline b = tlBase();
        float l = Mth.clamp(Math.round(len * 10.0F) / 10.0F, HologramTimeline.MIN_LENGTH, HologramTimeline.MAX_LENGTH);
        if (l == b.length())
            return;
        tlApply(new HologramTimeline(l, b.mode(), b.start(), b.tracks(), b.audio()), false);
        if (!this.tlPlaying && !this.tlGameClock && this.editor.creatorTimelineTime() > l)
            tlSeek(l);
        this.tlView0 = this.tlView1 = Float.NaN;
    }

    private static String tlModeName(HologramTimeline.Mode m) {
        return switch (m) {
            case LOOP -> "Loop";
            case PINGPONG -> "Ping-pong";
            case ONCE -> "Once";
        };
    }

    private static String tlEaseName(HologramTimeline.Ease e) {
        return switch (e) {
            case LINEAR -> "Linear";
            case HOLD -> "Hold";
            case EASE_IN -> "Ease in";
            case EASE_OUT -> "Ease out";
            case EASE_IN_OUT -> "Smooth";
            case CUBIC -> "Custom"; // was "Curve", which read "Curve: Curve" in the popover title
            case BOUNCE -> "Bounce";
            case ELASTIC -> "Elastic";
        };
    }

    /** Short name of a track's property for sub-lanes and menus. */
    private String tlPropName(HologramTimeline.TargetKind kind, String id, HologramTimeline.Prop prop, int effect) {
        return switch (prop) {
            case OFFSET_X -> "Move X";
            case OFFSET_Y -> "Move Y";
            case OFFSET_Z -> "Move Z";
            case ROT_X -> "Turn X";
            case ROT_Y -> "Turn Y";
            case ROT_Z -> "Turn Z";
            case SCALE -> "Size";
            case VISIBLE -> "Visible";
            case TINT -> "Tint";
            case EFFECT -> {
                List<HologramEffect> fx = this.editor.creatorTargetEffects(kind, id);
                yield "FX" + (effect + 1) + " " + (effect < fx.size() ? fx.get(effect).type().shortName() : "?");
            }
            case EFFECT_SPEED -> "FX" + (effect + 1) + " speed";
        };
    }

    private static boolean tlColumnTrack(HologramTimeline.Track t, HologramTimeline.TargetKind kind, String id) {
        return t.target() == kind && t.id().equals(id) && t.prop().ordinal() <= HologramTimeline.Prop.VISIBLE.ordinal();
    }

    /** Distinct key times of one target's pose and visibility tracks, sorted. */
    private static List<Float> tlColumns(HologramTimeline tl, HologramTimeline.TargetKind kind, String id) {
        List<Float> out = new ArrayList<>();
        for (HologramTimeline.Track t : tl.tracks()) {
            if (!tlColumnTrack(t, kind, id))
                continue;
            for (HologramTimeline.Key k : t.keys()) {
                boolean dup = false;
                for (float f : out)
                    dup |= Math.abs(f - k.time()) < 5.0E-4F;
                if (!dup)
                    out.add(k.time());
            }
        }
        out.sort(Float::compare);
        return out;
    }

    /** Every key of one target's column at {@code time}. */
    private static List<TlRef> tlColumnRefs(HologramTimeline tl, HologramTimeline.TargetKind kind, String id, float time) {
        List<TlRef> out = new ArrayList<>();
        for (HologramTimeline.Track t : tl.tracks())
            if (tlColumnTrack(t, kind, id))
                for (HologramTimeline.Key k : t.keys())
                    if (Math.abs(k.time() - time) < 5.0E-4F)
                        out.add(new TlRef(kind, id, t.prop(), t.effect(), k.time()));
        return out;
    }

    /** The selection as single keys: the picked keys, else the selected column; only keys that still exist. */
    private List<TlRef> tlSelection(HologramTimeline tl) {
        if (!this.tlPicked.isEmpty()) {
            List<TlRef> out = new ArrayList<>();
            for (TlRef r : this.tlPicked)
                if (tlFind(tl, r) != null)
                    out.add(r);
            return out;
        }
        if (this.tlSelKind == null || Float.isNaN(this.tlSelTime))
            return List.of();
        return tlColumnRefs(tl, this.tlSelKind, this.tlSelId, this.tlSelTime);
    }

    @Nullable
    private static HologramTimeline.Key tlFind(HologramTimeline tl, TlRef r) {
        for (HologramTimeline.Track t : tl.tracks())
            if (r.sameTrack(t))
                for (HologramTimeline.Key k : t.keys())
                    if (r.at(k.time()))
                        return k;
        return null;
    }

    @Nullable
    private static HologramTimeline.Track tlTrack(HologramTimeline tl, HologramTimeline.TargetKind kind, String id,
                                                  HologramTimeline.Prop prop, int effect) {
        for (HologramTimeline.Track t : tl.tracks())
            if (t.target() == kind && t.id().equals(id) && t.prop() == prop && t.effect() == effect)
                return t;
        return null;
    }

    private void tlSelectColumn(HologramTimeline.TargetKind kind, String id, float time) {
        this.tlPicked.clear();
        this.tlSelKind = kind;
        this.tlSelId = id;
        this.tlSelTime = time;
    }

    private void tlSelectRefs(List<TlRef> refs) {
        this.tlSelTime = Float.NaN;
        this.tlPicked.clear();
        this.tlPicked.addAll(refs);
    }

    private void tlClearSelection() {
        this.tlSelTime = Float.NaN;
        this.tlPicked.clear();
        tlCloseBox();
    }

    /** Shift-click: adds the keys to the selection, or takes them out when all of them were in it already. */
    private void tlToggleRefs(HologramTimeline tl, List<TlRef> refs) {
        List<TlRef> cur = new ArrayList<>(tlSelection(tl));
        boolean all = !refs.isEmpty();
        for (TlRef r : refs)
            all &= tlContains(cur, r);
        if (all)
            cur.removeIf(c -> tlContains(refs, c));
        else
            for (TlRef r : refs)
                if (!tlContains(cur, r))
                    cur.add(r);
        tlSelectRefs(cur);
    }

    private static boolean tlContains(List<TlRef> list, TlRef r) {
        for (TlRef c : list)
            if (c.kind() == r.kind() && c.id().equals(r.id()) && c.prop() == r.prop() && c.effect() == r.effect() && c.at(r.time()))
                return true;
        return false;
    }

    /** {@code tl} with every key in {@code refs} rewritten by {@code fn} (null drops it); other keys stay. */
    private static HologramTimeline tlEdit(HologramTimeline tl, List<TlRef> refs,
                                           java.util.function.UnaryOperator<HologramTimeline.Key> fn) {
        List<HologramTimeline.Track> tracks = new ArrayList<>();
        for (HologramTimeline.Track t : tl.tracks()) {
            List<HologramTimeline.Key> keys = new ArrayList<>();
            boolean touched = false;
            for (HologramTimeline.Key k : t.keys()) {
                boolean sel = false;
                for (TlRef r : refs)
                    sel |= r.sameTrack(t) && r.at(k.time());
                if (!sel) {
                    keys.add(k);
                    continue;
                }
                touched = true;
                HologramTimeline.Key n = fn.apply(k);
                if (n != null)
                    keys.add(n);
            }
            if (!touched)
                tracks.add(t);
            else if (!keys.isEmpty())
                tracks.add(t.withKeys(keys));
        }
        return tl.withTracks(tracks);
    }

    /**
     * The selected keys moved by {@code dt} as one block (clamped so none leaves the clip). A moved key replaces an
     * unselected one it lands on. Returns the moved refs, or null when nothing moved.
     */
    @Nullable
    private List<TlRef> tlMoveRefs(List<TlRef> refs, float dt, boolean undo) {
        if (refs.isEmpty())
            return null;
        HologramTimeline tl = tlBase();
        float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
        for (TlRef r : refs) {
            lo = Math.min(lo, r.time());
            hi = Math.max(hi, r.time());
        }
        dt = Mth.clamp(dt, -lo, tl.length() - hi);
        if (Math.abs(dt) < 5.0E-4F)
            return null;
        List<TlRef> moved = new ArrayList<>();
        for (TlRef r : refs)
            moved.add(r.moved(dt));
        List<HologramTimeline.Track> tracks = new ArrayList<>();
        for (HologramTimeline.Track t : tl.tracks()) {
            List<HologramTimeline.Key> stay = new ArrayList<>(), go = new ArrayList<>();
            for (HologramTimeline.Key k : t.keys()) {
                boolean sel = false;
                for (TlRef r : refs)
                    sel |= r.sameTrack(t) && r.at(k.time());
                if (!sel) {
                    stay.add(k);
                    continue;
                }
                float nt = Math.round((k.time() + dt) * 1000.0F) / 1000.0F;
                go.add(new HologramTimeline.Key(nt, k.value(), k.ease(), k.x1(), k.y1(), k.x2(), k.y2()));
            }
            if (go.isEmpty()) {
                tracks.add(t);
                continue;
            }
            stay.removeIf(k -> go.stream().anyMatch(m -> Math.abs(m.time() - k.time()) < 5.0E-4F));
            stay.addAll(go);
            stay.sort(Comparator.comparingDouble(HologramTimeline.Key::time));
            tracks.add(t.withKeys(stay));
        }
        if (!tlApply(tl.withTracks(tracks), undo))
            return null;
        return moved;
    }

    /** Moves the selection by {@code dt} and keeps it selected (column or picked keys). */
    private boolean tlNudge(float dt, boolean undo) {
        HologramTimeline tl = tlBase();
        List<TlRef> sel = tlSelection(tl);
        List<TlRef> moved = tlMoveRefs(sel, dt, undo);
        if (moved == null)
            return false;
        if (this.tlPicked.isEmpty() && this.tlSelKind != null && !Float.isNaN(this.tlSelTime))
            this.tlSelTime = moved.get(0).time();
        else
            tlSelectRefs(moved);
        float first = Float.MAX_VALUE;
        for (TlRef r : moved)
            first = Math.min(first, r.time());
        tlSeek(first);
        return true;
    }

    /** The column's keys moved to {@code to} (null = deleted), replacing whatever sat at {@code to}. */
    private static HologramTimeline tlMoveColumn(HologramTimeline tl, HologramTimeline.TargetKind kind, String id, float from,
                                                 @Nullable Float to) {
        List<HologramTimeline.Track> tracks = new ArrayList<>();
        for (HologramTimeline.Track t : tl.tracks()) {
            if (!tlColumnTrack(t, kind, id)) {
                tracks.add(t);
                continue;
            }
            List<HologramTimeline.Key> keys = new ArrayList<>();
            HologramTimeline.Key moved = null;
            for (HologramTimeline.Key k : t.keys()) {
                if (Math.abs(k.time() - from) < 5.0E-4F)
                    moved = k;
                else if (to == null || Math.abs(k.time() - to) >= 5.0E-4F)
                    keys.add(k);
            }
            if (moved == null) {
                tracks.add(t);
                continue;
            }
            if (to != null)
                keys.add(new HologramTimeline.Key(to, moved.value(), moved.ease(), moved.x1(), moved.y1(), moved.x2(), moved.y2()));
            keys.sort((a, b) -> Float.compare(a.time(), b.time()));
            if (!keys.isEmpty())
                tracks.add(t.withKeys(keys));
        }
        return tl.withTracks(tracks);
    }

    /** First selected key whose easing means something (visibility always steps). */
    @Nullable
    private HologramTimeline.Key tlSelKey(HologramTimeline tl) {
        TlRef r = tlSelRef(tl);
        return r == null ? null : tlFind(tl, r);
    }

    @Nullable
    private TlRef tlSelRef(HologramTimeline tl) {
        TlRef any = null;
        for (TlRef r : tlSelection(tl)) {
            if (tlFind(tl, r) == null)
                continue;
            if (r.prop() != HologramTimeline.Prop.VISIBLE)
                return r;
            if (any == null)
                any = r;
        }
        return any;
    }

    /**
     * The key the curve popover edits: the one it was opened from while that is still selected, else the first selected
     * key. With mixed curves a handle drag only reshapes this one.
     */
    @Nullable
    private TlRef tlCurveRef(HologramTimeline tl) {
        TlRef p = this.tlCurvePrimary;
        if (p != null && tlFind(tl, p) != null)
            for (TlRef r : tlSelection(tl))
                if (r.equals(p))
                    return p;
        return tlSelRef(tl);
    }

    /** True when the selected keys (visibility aside) do not all share one easing and, for curves, the same handles. */
    private boolean tlCurveMixed(HologramTimeline tl) {
        HologramTimeline.Key first = null;
        for (TlRef r : tlSelection(tl)) {
            if (r.prop() == HologramTimeline.Prop.VISIBLE)
                continue;
            HologramTimeline.Key k = tlFind(tl, r);
            if (k == null)
                continue;
            if (first == null) {
                first = k;
                continue;
            }
            if (k.ease() != first.ease())
                return true;
            if (k.ease() == HologramTimeline.Ease.CUBIC && (Math.abs(k.x1() - first.x1()) > 1.0E-4F
                    || Math.abs(k.y1() - first.y1()) > 1.0E-4F || Math.abs(k.x2() - first.x2()) > 1.0E-4F
                    || Math.abs(k.y2() - first.y2()) > 1.0E-4F))
                return true;
        }
        return false;
    }


    /** Sets easing (and handles, for a curve) on every selected key. */
    private void tlSetEase(HologramTimeline.Ease ease, float x1, float y1, float x2, float y2, boolean undo) {
        HologramTimeline tl = tlBase();
        List<TlRef> sel = tlSelection(tl);
        if (sel.isEmpty())
            return;
        tlApply(tlEdit(tl, sel, k -> new HologramTimeline.Key(k.time(), k.value(), ease, x1, y1, x2, y2)), undo);
    }

    private static final HologramTimeline.Ease[] TL_EASE_ORDER = { HologramTimeline.Ease.LINEAR, HologramTimeline.Ease.EASE_IN,
            HologramTimeline.Ease.EASE_OUT, HologramTimeline.Ease.EASE_IN_OUT, HologramTimeline.Ease.HOLD,
            HologramTimeline.Ease.BOUNCE, HologramTimeline.Ease.ELASTIC, HologramTimeline.Ease.CUBIC };

    /** Cycles the easing; a key's curve handles ride along, so cycling back to Curve finds them again. */
    private void tlCycleEase() {
        HologramTimeline tl = tlBase();
        HologramTimeline.Key cur = tlSelKey(tl);
        if (cur == null)
            return;
        int i = 0;
        for (int k = 0; k < TL_EASE_ORDER.length; k++)
            if (TL_EASE_ORDER[k] == cur.ease())
                i = k;
        HologramTimeline.Ease next = TL_EASE_ORDER[Math.floorMod(i + dir(), TL_EASE_ORDER.length)];
        tlApply(tlEdit(tl, tlSelection(tl), k -> new HologramTimeline.Key(k.time(), k.value(), next, k.x1(), k.y1(), k.x2(), k.y2())), true);
    }

    /** Handles a preset easing draws as (CSS cubic-bezier), so dragging one starts from the shape on screen. */
    private static float[] tlHandles(HologramTimeline.Key k) {
        return switch (k.ease()) {
            case LINEAR -> new float[] { 0.33F, 0.33F, 0.67F, 0.67F };
            case HOLD -> new float[] { 0.33F, 0.0F, 0.67F, 0.0F };
            case EASE_IN -> new float[] { 0.42F, 0.0F, 1.0F, 1.0F };
            case EASE_OUT -> new float[] { 0.0F, 0.0F, 0.58F, 1.0F };
            case EASE_IN_OUT -> new float[] { 0.42F, 0.0F, 0.58F, 1.0F };
            case CUBIC -> new float[] { k.x1(), k.y1(), k.x2(), k.y2() };
            // Not a bezier: a handle drag starts from a straight line (and turns the key into a curve).
            case BOUNCE, ELASTIC -> new float[] { 0.33F, 0.33F, 0.67F, 0.67F };
        };
    }

    private void tlDeleteColumn(HologramTimeline.TargetKind kind, String id, float time) {
        tlApply(tlMoveColumn(tlBase(), kind, id, time, null), true);
        if (kind == this.tlSelKind && id.equals(this.tlSelId) && Math.abs(time - this.tlSelTime) < 5.0E-4F)
            this.tlSelTime = Float.NaN;
        toast(String.format(Locale.ROOT, "Deleted key at %.2f s", time));
    }

    private void tlDeleteSelection() {
        HologramTimeline tl = tlBase();
        List<TlRef> sel = tlSelection(tl);
        if (sel.isEmpty())
            return;
        if (tlApply(tlEdit(tl, sel, k -> null), true)) {
            toast(sel.size() == 1 ? String.format(Locale.ROOT, "Deleted key at %.2f s", sel.get(0).time())
                    : "Deleted " + sel.size() + " keys");
            tlClearSelection();
        }
    }

    private void tlRemoveTrack(HologramTimeline.TargetKind kind, String id, HologramTimeline.Prop prop, int effect) {
        HologramTimeline tl = tlBase();
        List<HologramTimeline.Track> tracks = new ArrayList<>(tl.tracks());
        tracks.removeIf(t -> t.target() == kind && t.id().equals(id) && t.prop() == prop && t.effect() == effect);
        if (tracks.size() == tl.tracks().size())
            return;
        if (tlApply(tl.withTracks(tracks), true)) {
            this.tlPicked.removeIf(r -> r.kind() == kind && r.id().equals(id) && r.prop() == prop && r.effect() == effect);
            toast("Removed track " + tlPropName(kind, id, prop, effect));
        }
    }

    /** Properties of a target that have no track yet, as (prop, effect) pairs. */
    private List<int[]> tlUntracked(HologramTimeline.TargetKind kind, String id) {
        HologramTimeline tl = tlBase();
        List<int[]> out = new ArrayList<>();
        for (HologramTimeline.Prop p : HologramTimeline.Prop.values()) {
            if (p.isEffect() || (p == HologramTimeline.Prop.VISIBLE && kind == HologramTimeline.TargetKind.ROOT))
                continue;
            if (tlTrack(tl, kind, id, p, 0) == null)
                out.add(new int[] { p.ordinal(), 0 });
        }
        List<HologramEffect> fx = this.editor.creatorTargetEffects(kind, id);
        for (int i = 0; i < fx.size(); i++) {
            if (tlTrack(tl, kind, id, HologramTimeline.Prop.EFFECT, i) == null)
                out.add(new int[] { HologramTimeline.Prop.EFFECT.ordinal(), i });
            if (tlTrack(tl, kind, id, HologramTimeline.Prop.EFFECT_SPEED, i) == null)
                out.add(new int[] { HologramTimeline.Prop.EFFECT_SPEED.ordinal(), i });
        }
        return out;
    }

    /** "+ Track": a new track with one key at the playhead holding the current value; the row folds open on it. */
    private void tlAddTrack(HologramTimeline.TargetKind kind, String id, HologramTimeline.Prop prop, int effect) {
        if (this.tlPlaying || this.tlGameClock)
            tlSeek(tlNow());
        float t = (float) this.editor.creatorTimelineTime();
        float v = this.editor.creatorTimelineBase(kind, id, prop, effect);
        if (Float.isNaN(v) || Float.isNaN(t)) {
            toast("Nothing to key");
            return;
        }
        HologramTimeline tl = tlBase();
        if (tlTrack(tl, kind, id, prop, effect) != null)
            return;
        List<HologramTimeline.Track> tracks = new ArrayList<>(tl.tracks());
        tracks.add(new HologramTimeline.Track(kind, id, prop, effect, List.of(HologramTimeline.Key.linear(t, v))));
        if (!tlApply(tl.withTracks(tracks), true))
            return;
        tlExpanded.add(kind.name() + ":" + id);
        tlSelectRefs(List.of(new TlRef(kind, id, prop, effect, t)));
        toast(String.format(Locale.ROOT, "Added track %s at %.2f s", tlPropName(kind, id, prop, effect), t));
    }

    /** Keys a single track at the playhead with its current value (the sub-lane's ◆). */
    private void tlKeyTrack(HologramTimeline.TargetKind kind, String id, HologramTimeline.Prop prop, int effect) {
        if (this.tlPlaying || this.tlGameClock)
            tlSeek(tlNow());
        float t = (float) this.editor.creatorTimelineTime();
        HologramTimeline tl = tlBase();
        List<HologramTimeline.Track> tracks = new ArrayList<>(tl.tracks());
        int at = -1;
        for (int i = 0; i < tracks.size(); i++) {
            HologramTimeline.Track tr = tracks.get(i);
            if (tr.target() == kind && tr.id().equals(id) && tr.prop() == prop && tr.effect() == effect)
                at = i;
        }
        if (at < 0)
            return;
        HologramTimeline.Track tr = tracks.get(at);
        // Tint and visibility have no static value to read back: key what the track shows here.
        float v = prop == HologramTimeline.Prop.TINT || prop == HologramTimeline.Prop.VISIBLE
                ? HologramTimelineEval.sample(tr, t) : this.editor.creatorTimelineBase(kind, id, prop, effect);
        if (Float.isNaN(v))
            return;
        tracks.set(at, tr.withKeys(HologramScreen.tlUpsert(tr.keys(), t, v)));
        if (tlApply(tl.withTracks(tracks), true))
            tlSelectRefs(List.of(new TlRef(kind, id, prop, effect, t)));
    }

    /** Sets the value of every selected key (one property). */
    private void tlSetValue(float v) {
        HologramTimeline tl = tlBase();
        List<TlRef> sel = tlSelection(tl);
        if (sel.isEmpty())
            return;
        tlApply(tlEdit(tl, sel, k -> new HologramTimeline.Key(k.time(), v, k.ease(), k.x1(), k.y1(), k.x2(), k.y2())), true);
    }

    /** The one property every selected key shares, or null (a column, or a mixed box). */
    @Nullable
    private HologramTimeline.Prop tlSelProp(List<TlRef> sel) {
        if (sel.isEmpty())
            return null;
        HologramTimeline.Prop p = sel.get(0).prop();
        for (TlRef r : sel)
            if (r.prop() != p)
                return null;
        return p;
    }

    private static String tlValueText(HologramTimeline.Prop prop, float v) {
        if (prop == HologramTimeline.Prop.TINT)
            return String.format(Locale.ROOT, "#%06X", ((int) v) & 0xFFFFFF);
        if (prop == HologramTimeline.Prop.VISIBLE)
            return v >= 0.5F ? "on" : "off";
        return String.format(Locale.ROOT, "%.2f", v);
    }

    // ---- copy / paste

    private void tlCopy() {
        HologramTimeline tl = tlBase();
        List<TlRef> sel = tlSelection(tl);
        if (sel.isEmpty())
            return;
        float lo = Float.MAX_VALUE;
        for (TlRef r : sel)
            lo = Math.min(lo, r.time());
        tlClipboard.clear();
        for (TlRef r : sel) {
            HologramTimeline.Key k = tlFind(tl, r);
            if (k != null)
                tlClipboard.add(new TlClip(r.kind(), r.id(), r.prop(), r.effect(), r.time() - lo, k));
        }
        toast("Copied " + tlClipboard.size() + (tlClipboard.size() == 1 ? " key" : " keys"));
    }

    /**
     * Pastes at the playhead. Keys copied from one target land on the selected part when that is another one (so a
     * bounce made on one part can be pasted onto the next); effect keys only where that effect index exists.
     */
    private void tlPaste() {
        if (tlClipboard.isEmpty())
            return;
        if (this.tlPlaying || this.tlGameClock)
            tlSeek(tlNow());
        float at = (float) this.editor.creatorTimelineTime();
        boolean one = true;
        for (TlClip c : tlClipboard)
            one &= c.kind() == tlClipboard.get(0).kind() && c.id().equals(tlClipboard.get(0).id());
        HologramTimeline.TargetKind toKind = one ? tlTargetKind() : null;
        String toId = one ? tlTargetId() : null;
        HologramTimeline tl = tlBase();
        List<HologramTimeline.Track> tracks = new ArrayList<>(tl.tracks());
        List<TlRef> pasted = new ArrayList<>();
        int skipped = 0;
        for (TlClip c : tlClipboard) {
            HologramTimeline.TargetKind kind = toKind == null ? c.kind() : toKind;
            String id = toId == null ? c.id() : toId;
            if ((kind == HologramTimeline.TargetKind.ROOT && (c.prop() == HologramTimeline.Prop.VISIBLE || c.prop().isEffect()))
                    || (c.prop().isEffect() && c.effect() >= this.editor.creatorTargetEffects(kind, id).size())
                    || Float.isNaN(this.editor.creatorTimelineBase(kind, id, c.prop(), c.effect()))) {
                skipped++;
                continue;
            }
            float t = Math.round(Math.min(at + c.dt(), tl.length()) * 1000.0F) / 1000.0F;
            HologramTimeline.Key k = c.key();
            HologramTimeline.Key nk = new HologramTimeline.Key(t, k.value(), k.ease(), k.x1(), k.y1(), k.x2(), k.y2());
            int ti = -1;
            for (int i = 0; i < tracks.size(); i++) {
                HologramTimeline.Track tr = tracks.get(i);
                if (tr.target() == kind && tr.id().equals(id) && tr.prop() == c.prop() && tr.effect() == c.effect())
                    ti = i;
            }
            if (ti < 0) {
                tracks.add(new HologramTimeline.Track(kind, id, c.prop(), c.effect(), List.of(nk)));
            } else {
                List<HologramTimeline.Key> keys = new ArrayList<>(tracks.get(ti).keys());
                keys.removeIf(o -> Math.abs(o.time() - t) < 5.0E-4F);
                keys.add(nk);
                keys.sort(Comparator.comparingDouble(HologramTimeline.Key::time));
                tracks.set(ti, tracks.get(ti).withKeys(keys));
            }
            pasted.add(new TlRef(kind, id, c.prop(), c.effect(), t));
            if (c.prop().ordinal() > HologramTimeline.Prop.VISIBLE.ordinal())
                tlExpanded.add(kind.name() + ":" + id);
        }
        if (pasted.isEmpty()) {
            toast("Nothing to paste here");
            return;
        }
        if (!tlApply(tl.withTracks(tracks), true))
            return;
        tlSelectRefs(pasted);
        toast(String.format(Locale.ROOT, "Pasted %d %s at %.2f s%s", pasted.size(), pasted.size() == 1 ? "key" : "keys", at,
                skipped > 0 ? " (" + skipped + " skipped)" : ""));
    }

    // ---- snap and view

    /** Snap step in seconds, 0 when off. */
    private static float tlSnapStep() {
        float s = TL_SNAPS[tlSnapMode];
        return s < 0.0F ? 60.0F / tlBpm : s;
    }

    private static String tlSnapName() {
        float s = TL_SNAPS[tlSnapMode];
        if (s == 0.0F)
            return "Snap off";
        if (s < 0.0F)
            return "Snap beat";
        return String.format(Locale.ROOT, "Snap %s s", s == 0.05F ? "0.05" : s == 0.1F ? "0.1" : "0.25");
    }

    private float tlV0() {
        return Float.isNaN(this.tlView0) ? 0.0F : Math.max(0.0F, this.tlView0);
    }

    private float tlV1() {
        return Float.isNaN(this.tlView1) ? tlLength() : Math.min(tlLength(), this.tlView1);
    }

    private boolean tlZoomed() {
        return !Float.isNaN(this.tlView0);
    }

    /** Fit: zoom the ruler to the span of every key (with a margin); again to show the whole clip. */
    private void tlFit() {
        if (tlZoomed()) {
            this.tlView0 = this.tlView1 = Float.NaN;
            return;
        }
        float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
        for (HologramTimeline.Track t : tlBase().tracks())
            for (HologramTimeline.Key k : t.keys()) {
                lo = Math.min(lo, k.time());
                hi = Math.max(hi, k.time());
            }
        if (lo > hi) {
            toast("No keys to fit");
            return;
        }
        float span = Math.max(0.5F, hi - lo);
        float pad = span * 0.08F;
        this.tlView0 = Math.max(0.0F, lo - pad);
        this.tlView1 = Math.min(tlLength(), hi + pad);
        if (this.tlView1 - this.tlView0 < 0.5F)
            this.tlView1 = Math.min(tlLength(), this.tlView0 + 0.5F);
    }

    /** Wheel over the ruler or a lane: scrub the playhead; Ctrl zooms around the mouse, Shift pans. */
    private void tlWheel(double d) {
        if (devCtrl || hasControlDown()) {
            double t = tlTimeAtRaw(this.tlWheelX);
            tlZoom(t, d > 0 ? 0.8F : 1.25F);
        } else if (tlShift()) {
            tlPan(-d * (tlV1() - tlV0()) * 0.1);
        } else {
            tlSeek(tlNow() + d * 0.1);
        }
    }

    /** Clip time under screen x, without snapping. */
    private double tlTimeAtRaw(double ax) {
        float v0 = tlV0(), v1 = tlV1();
        return Mth.clamp(v0 + (ax - this.tlLaneX) / Math.max(1, this.tlLaneW) * (v1 - v0), 0.0, tlLength());
    }

    /** Zoom the ruler by {@code factor} (below 1 = in) keeping time {@code t} where it is; out to the whole clip resets. */
    private void tlZoom(double t, float factor) {
        float len = tlLength();
        float v0 = tlV0(), v1 = tlV1();
        float span = Mth.clamp((v1 - v0) * factor, 0.25F, len);
        if (span >= len - 1.0E-3F) {
            this.tlView0 = this.tlView1 = Float.NaN;
            return;
        }
        double rel = (t - v0) / Math.max(1.0E-3F, v1 - v0);
        float nv0 = (float) (t - rel * span);
        nv0 = Mth.clamp(nv0, 0.0F, len - span);
        this.tlView0 = nv0;
        this.tlView1 = nv0 + span;
    }

    /** Slide a zoomed ruler by {@code dt} seconds (no effect on the whole-clip view). */
    private void tlPan(double dt) {
        if (!tlZoomed())
            return;
        float len = tlLength();
        float span = tlV1() - tlV0();
        float nv0 = Mth.clamp((float) (tlV0() + dt), 0.0F, Math.max(0.0F, len - span));
        this.tlView0 = nv0;
        this.tlView1 = nv0 + span;
    }

    /** Keep a zoomed ruler showing the playhead after a jump. */
    private void tlFollow(double t) {
        if (!tlZoomed() || (t >= tlV0() && t <= tlV1()))
            return;
        float span = tlV1() - tlV0();
        tlPan(t - span / 2.0 - tlV0());
    }

    /** Playhead to the previous/next key time (of the selected target's lanes when it has keys, else of any). */
    private void tlJumpKey(int dir) {
        HologramTimeline tl = tlBase();
        double now = tlNow();
        double best = Double.NaN;
        for (HologramTimeline.Track t : tl.tracks())
            for (HologramTimeline.Key k : t.keys()) {
                double kt = k.time();
                if (dir > 0 ? kt > now + 1.0E-4 && (Double.isNaN(best) || kt < best)
                        : kt < now - 1.0E-4 && (Double.isNaN(best) || kt > best))
                    best = kt;
            }
        if (Double.isNaN(best)) {
            toast(dir > 0 ? "No key after the playhead" : "No key before the playhead");
            return;
        }
        tlJump(best);
    }

    private void tlJump(double t) {
        tlSeek(t);
        tlFollow(t);
    }

    /** Screen x of clip time {@code t} on the lanes. */
    private int tlX(double t) {
        float v0 = tlV0(), v1 = tlV1();
        return this.tlLaneX + (int) Math.round((t - v0) / Math.max(1.0E-3F, v1 - v0) * this.tlLaneW);
    }

    private boolean tlInView(double t) {
        return t >= tlV0() - 1.0E-4 && t <= tlV1() + 1.0E-4;
    }

    /** Clip time under screen x on the lanes, snapped (Shift: free). */
    private double tlTimeAt(double ax) {
        float v0 = tlV0(), v1 = tlV1();
        double t = v0 + (ax - this.tlLaneX) / Math.max(1, this.tlLaneW) * (v1 - v0);
        float step = tlSnapStep();
        if (step > 0.0F && !tlShift())
            t = Math.round(t / step) * step;
        return Mth.clamp(t, 0.0, tlLength());
    }

    // ---- target

    /** Selected part as a timeline target. */
    private HologramTimeline.TargetKind tlTargetKind() {
        if (this.editor.creatorRootSelected())
            return HologramTimeline.TargetKind.ROOT;
        return this.editor.creatorSelectedGroup() != null ? HologramTimeline.TargetKind.GROUP : HologramTimeline.TargetKind.LAYER;
    }

    private String tlTargetId() {
        if (this.editor.creatorRootSelected())
            return "";
        String gid = this.editor.creatorSelectedGroup();
        return gid != null ? gid : this.editor.creatorLayerUid(this.editor.creatorSelectedLayer());
    }

    private String tlTargetName() {
        if (this.editor.creatorRootSelected())
            return "Whole hologram";
        HologramGroup group = selectedGroup();
        if (group != null)
            return group.name();
        HologramLayer l = selectedLayer();
        return l == null ? "part" : l.shortName();
    }

    private void tlKey() {
        if (this.tlPlaying || this.tlGameClock)
            tlSeek(tlNow());
        this.editor.creatorPushUndo();
        String problem = this.editor.creatorTimelineKeyPose(tlTargetKind(), tlTargetId());
        if (problem != null) {
            toast("Timeline full: " + problem);
            return;
        }
        tlSelectColumn(tlTargetKind(), tlTargetId(), (float) this.editor.creatorTimelineTime());
        toast(String.format(Locale.ROOT, "Keyed %s at %.2f s", tlTargetName(), this.tlSelTime));
    }

    /** Whether layer or group {@code id} is shown at {@code t} by its visibility track (true without one). */
    private static boolean tlVisibleAt(HologramTimeline tl, HologramTimeline.TargetKind kind, String id, double t) {
        for (HologramTimeline.Track tr : tl.tracks())
            if (tr.target() == kind && tr.id().equals(id) && tr.prop() == HologramTimeline.Prop.VISIBLE)
                return HologramTimelineEval.sample(tr, t) >= 0.5F;
        return true;
    }

    /** The eye button while the strip is open: hide or show the part from the playhead on, as a key. */
    private void tlKeyVisible(int sel) {
        HologramLayer layer = this.editor.creatorLayers().get(sel);
        if (this.tlPlaying || this.tlGameClock)
            tlSeek(tlNow());
        String uid = this.editor.creatorLayerUid(sel);
        float t = (float) this.editor.creatorTimelineTime();
        HologramTimeline tl = tlBase();
        boolean shown = layer.visible() && tlVisibleAt(tl, HologramTimeline.TargetKind.LAYER, uid, t);
        List<HologramTimeline.Track> tracks = new ArrayList<>(tl.tracks());
        int at = HologramScreen.tlTrackIndex(tracks, HologramTimeline.TargetKind.LAYER, uid, HologramTimeline.Prop.VISIBLE);
        List<HologramTimeline.Key> keys = at < 0 ? new ArrayList<>() : new ArrayList<>(tracks.get(at).keys());
        // Before the first key the track holds that key's value, so a first key later than 0 needs one at 0 that
        // keeps what was there; otherwise "hide from 2 s" would hide the part from the start.
        if (at < 0 && t > 5.0E-4F)
            keys.add(HologramTimeline.Key.linear(0.0F, shown ? 1.0F : 0.0F));
        keys = HologramScreen.tlUpsert(keys, t, shown ? 0.0F : 1.0F);
        HologramTimeline.Track track = new HologramTimeline.Track(HologramTimeline.TargetKind.LAYER, uid, HologramTimeline.Prop.VISIBLE, 0, keys);
        if (at < 0)
            tracks.add(track);
        else
            tracks.set(at, track);
        if (!tlApply(tl.withTracks(tracks), true))
            return;
        // Visibility is now the track's; a statically hidden part would never draw at all.
        if (!layer.visible())
            this.editor.creatorUpdateLayerOnly(sel, l -> l.withVisible(true));
        tlSelectColumn(HologramTimeline.TargetKind.LAYER, uid, t);
        toast(String.format(Locale.ROOT, "%s %s from %.2f s", shown ? "Hidden" : "Shown", layer.shortName(), t));
    }

    /** The group eye while the strip is open: hide or show the whole group from the playhead on, as a key. */
    private void tlKeyVisibleGroup(String gid) {
        HologramGroup group = groupById(this.editor.creatorGroups(), gid);
        if (group == null)
            return;
        if (this.tlPlaying || this.tlGameClock)
            tlSeek(tlNow());
        float t = (float) this.editor.creatorTimelineTime();
        HologramTimeline tl = tlBase();
        HologramTimeline.TargetKind kind = HologramTimeline.TargetKind.GROUP;
        boolean shown = group.visible() && tlVisibleAt(tl, kind, gid, t);
        List<HologramTimeline.Track> tracks = new ArrayList<>(tl.tracks());
        int at = HologramScreen.tlTrackIndex(tracks, kind, gid, HologramTimeline.Prop.VISIBLE);
        List<HologramTimeline.Key> keys = at < 0 ? new ArrayList<>() : new ArrayList<>(tracks.get(at).keys());
        if (at < 0 && t > 5.0E-4F)
            keys.add(HologramTimeline.Key.linear(0.0F, shown ? 1.0F : 0.0F));
        keys = HologramScreen.tlUpsert(keys, t, shown ? 0.0F : 1.0F);
        HologramTimeline.Track track = new HologramTimeline.Track(kind, gid, HologramTimeline.Prop.VISIBLE, 0, keys);
        if (at < 0)
            tracks.add(track);
        else
            tracks.set(at, track);
        if (!tlApply(tl.withTracks(tracks), true))
            return;
        if (!group.visible())
            this.editor.creatorUpdateGroupOnly(gid, gr -> gr.withVisible(true));
        tlSelectColumn(kind, gid, t);
        toast(String.format(Locale.ROOT, "%s %s from %.2f s", shown ? "Hidden" : "Shown", group.name(), t));
    }

    /**
     * One row of the timeline strip: the whole hologram, a group, or a part (indented under its group); with a
     * {@code prop} it is a sub-lane of that target showing one track.
     */
    private record TlRow(HologramTimeline.TargetKind kind, String id, String name, int layer, boolean indent,
                         @Nullable HologramTimeline.Prop prop, int effect) {
        TlRow(HologramTimeline.TargetKind kind, String id, String name, int layer, boolean indent) {
            this(kind, id, name, layer, indent, null, 0);
        }

        String fold() {
            return this.kind.name() + ":" + this.id;
        }
    }

    private List<TlRow> tlRows() {
        List<HologramLayer> layers = this.editor.creatorLayers();
        List<HologramGroup> groups = this.editor.creatorGroups();
        List<TlRow> main = new ArrayList<>();
        main.add(new TlRow(HologramTimeline.TargetKind.ROOT, "", "Whole hologram", -1, false));
        for (HologramGroup gr : groups) {
            main.add(new TlRow(HologramTimeline.TargetKind.GROUP, gr.id(), gr.name(), -1, false));
            for (int i = 0; i < layers.size(); i++)
                if (groupOf(layers.get(i), groups).equals(gr.id()))
                    main.add(new TlRow(HologramTimeline.TargetKind.LAYER, this.editor.creatorLayerUid(i), layers.get(i).shortName(), i, true));
        }
        for (int i = 0; i < layers.size(); i++)
            if (groupOf(layers.get(i), groups).isEmpty())
                main.add(new TlRow(HologramTimeline.TargetKind.LAYER, this.editor.creatorLayerUid(i), layers.get(i).shortName(), i, false));
        HologramTimeline tl = tlBase();
        List<TlRow> rows = new ArrayList<>();
        for (TlRow r : main) {
            rows.add(r);
            if (!tlExpanded.contains(r.fold()))
                continue;
            for (HologramTimeline.Track t : tl.tracks())
                if (t.target() == r.kind() && t.id().equals(r.id()))
                    rows.add(new TlRow(r.kind(), r.id(), tlPropName(r.kind(), r.id(), t.prop(), t.effect()), r.layer(), true,
                            t.prop(), t.effect()));
        }
        return rows;
    }

    /** Tool chips under the top row: labels at their widest, so the strip keeps its height while the selection changes. */
    private static final String[] TL_WORST_TOOLS = { "◆ Key", "+ Track", "Ease: Ease out", "Curve…", "t 120.00 s",
            "v -3600.00", "Delete key", "Copy", "Paste", "SWATCHES", "Snap 0.25 s", "BPM 174", "Fit", "Curves", "Clock: Editor" };

    private int tlToolWidth(String label) {
        return label.equals("SWATCHES") ? TL_SWATCHES.length * 11 + 2 : this.font.width(label) + 10;
    }

    private int tlToolRows(int w) {
        int rows = 1, x = 0;
        for (String s : TL_WORST_TOOLS) {
            int iw = tlToolWidth(s);
            if (x > 0 && x + iw > w) {
                rows++;
                x = 0;
            }
            x += iw + 4;
        }
        return rows;
    }

    private void layoutStrip() {
        int areaL = this.leftX + this.leftW + 8;
        int areaR = this.drawerSide || this.railOnly ? this.rightX - 8 : this.width - 8;
        this.dockW = Math.min(areaR - areaL, 640);
        this.dockX = areaL + (areaR - areaL - this.dockW) / 2;
        int rows = tlRows().size();
        int fit = Math.max(2, (this.height * 2 / 5 - 54) / 12);
        int chrome = 5 + ROW + 2 + tlToolRows(this.dockW - 12) * ROW + 4 + 11;
        // The smallest height is the old fixed one; the top edge can be dragged taller, up to 60% of the screen.
        int minH = chrome + Math.min(rows, fit) * 12 + 5;
        int maxH = Math.max(minH, this.height * 6 / 10 - this.panelTop);
        if (this.tlCurves) {
            // A graph needs room: raise the floor (past the 60% cap when the screen is small, up to 75%).
            int curvesMin = chrome + TL_GRAPH_MIN + 5;
            minH = Math.max(minH, Math.min(curvesMin, Math.max(maxH, this.height * 3 / 4 - this.panelTop)));
            maxH = Math.max(maxH, minH);
        }
        if (tlHeightPx < 0)
            tlHeightPx = HologramEditorPrefs.tlHeight();
        this.tlMinH = minH;
        this.tlMaxH = maxH;
        this.dockH = Mth.clamp(tlHeightPx > 0 ? tlHeightPx : minH, minH, maxH);
        this.dockY = this.height - 8 - this.dockH;
    }

    /** The strip's top-edge grip: a thin hit over the border; a drag changes the height (clamped), release stores it. */
    private void tlGrip(GuiGraphics g, int mx, int my) {
        Hit grip = hit(this.dockX, this.dockY - 2, this.dockW, 5);
        grip.noUndo = true;
        grip.tooltip = "Resize: drag the top edge of the timeline taller or shorter";
        int[] grab = { 0 };
        grip.drag = (ax, ay) -> {
            if (this.tlDragPress) {
                grab[0] = (int) Math.round(ay) - this.dockY;
                this.tlResizing = true;
                return;
            }
            int top = (int) Math.round(ay) - grab[0];
            tlHeightPx = Mth.clamp(this.height - 8 - top, this.tlMinH, this.tlMaxH);
        };
        boolean hover = grip.contains(mx, my) || this.tlResizing;
        if (hover) {
            int gw = Math.min(this.dockW - 8, 48);
            int gx = this.dockX + (this.dockW - gw) / 2;
            this.tlGripX0 = gx;
            this.tlGripW = gw;
            g.fill(gx, this.dockY - 1, gx + gw, this.dockY + 1, this.tlResizing ? GOLD : ACCENT);
        }
    }

    /** Flow cursor for the tool chips. */
    private int tlFlowX, tlFlowY, tlFlowL, tlFlowR;

    private int tlFlow(int w) {
        if (this.tlFlowX > this.tlFlowL && this.tlFlowX + w > this.tlFlowR) {
            this.tlFlowX = this.tlFlowL;
            this.tlFlowY += ROW;
        }
        int x = this.tlFlowX;
        this.tlFlowX += w + 4;
        return x;
    }

    private Hit tlTool(GuiGraphics g, int mx, int my, String label, boolean on, Runnable click) {
        int w = this.font.width(label) + 10;
        int x = tlFlow(w);
        return chip(g, mx, my, x, this.tlFlowY, w, label, on, click);
    }

    private void timelineStrip(GuiGraphics g, int mx, int my) {
        if (!this.tlPlaying && !this.tlGameClock)
            this.editor.creatorTimelineSync();
        String refused = this.editor.creatorTimelineRefused();
        if (refused != null)
            toast("Not keyed, timeline full: " + refused);
        if (this.tlBoxRect != null && (this.activeDrag == null || this.activeDrag != this.tlBoxFn)) {
            this.tlBoxRect = null; // the box ended with the mouse release
            this.tlBoxFn = null;
        }
        HologramTimeline tl = tlBase();
        float len = tl.length();
        if (tlZoomed() && (this.tlView0 >= len || this.tlView1 <= this.tlView0))
            this.tlView0 = this.tlView1 = Float.NaN;
        double now = tlNow();
        int x = this.dockX + 6, w = this.dockW - 12, y = this.dockY + 5;
        panel(g, this.dockX, this.dockY, this.dockW, this.dockH);
        tlGrip(g, mx, my);

        // Row 1: play, time, length, mode, start, close
        int bx = x;
        iconButton(g, mx, my, bx, y, 16, ROW - 1, this.tlPlaying ? "❚❚" : "▶", true,
                this.tlPlaying ? "Pause timeline (Space)" : "Play timeline (Space)", this::tlTogglePlay);
        bx += 20;
        String time = String.format(Locale.ROOT, "%.2f s", now);
        g.drawString(this.font, time, bx, y + 3, this.tlGameClock ? GOLD : ACCENT, false);
        Hit th = hit(bx - 1, y, this.font.width("000.00 s") + 2, ROW - 1);
        th.tooltip = "Playhead: " + time + ". Double-click or right-click to type a time";
        tlTyped(g, th, "Playhead", new Num(0.0, tlLength(), Math.round(now * 1000.0) / 1000.0, this::tlSeek, true), true);
        bx += this.font.width("000.00 s") + 4;
        int closeW = 16;
        int right = x + w - closeW - 4;
        String lenLabel = String.format(Locale.ROOT, "Length %.1f s", len);
        String modeLabel = tlModeName(tl.mode());
        String startLabel = "Start: " + tl.start().label();
        int lw = this.font.width(lenLabel) + 10, mw = this.font.width(modeLabel) + 10, sw = this.font.width(startLabel) + 10;
        int avail = right - bx;
        if (lw + mw + sw + 8 > avail) {
            // Narrow: short labels, then share what is left.
            lenLabel = String.format(Locale.ROOT, "%.1f s", len);
            startLabel = tl.start() == HologramEffect.Trigger.ALWAYS ? "Always" : tl.start().label();
            lw = this.font.width(lenLabel) + 10;
            mw = this.font.width(modeLabel) + 10;
            sw = Math.max(20, Math.min(this.font.width(startLabel) + 10, avail - lw - mw - 8));
        }
        Hit lh = chip(g, mx, my, bx, y, lw, lenLabel, false, () -> {
            float cur = tlLength();
            int i = 0;
            while (i < TL_LENGTHS.length && TL_LENGTHS[i] <= cur + 1.0E-3F)
                i++;
            if (dir() < 0) {
                i = TL_LENGTHS.length - 1;
                while (i > 0 && TL_LENGTHS[i] >= cur - 1.0E-3F)
                    i--;
            }
            this.editor.creatorPushUndo();
            tlSetLength(TL_LENGTHS[Mth.clamp(i, 0, TL_LENGTHS.length - 1)]);
        });
        lh.cyc().tooltip = String.format(Locale.ROOT, "Length: %.1f s. Click to cycle, scroll to change, right-click to type (0.5 to 120 s)", len);
        lh.wheel = d -> tlSetLength(tlLength() + (float) d * wheelStep(0.5F));
        Num lenNum = new Num(0.5, 120.0, len, v -> tlSetLength((float) v));
        tlTyped(g, lh, "Length", lenNum, false);
        tlDoubleClickChip(lh, "Length", lenNum);
        noteFit("timeline length", bx + (lw - this.font.width(lenLabel)) / 2, bx + (lw + this.font.width(lenLabel)) / 2, bx, bx + lw);
        bx += lw + 4;
        chip(g, mx, my, bx, y, mw, modeLabel, false, () -> {
            HologramTimeline b = tlBase();
            HologramTimeline.Mode[] modes = HologramTimeline.Mode.values();
            HologramTimeline.Mode m = modes[Math.floorMod(b.mode().ordinal() + dir(), modes.length)];
            tlApply(new HologramTimeline(b.length(), m, b.start(), b.tracks(), b.audio()), true);
        }).cyc().tooltip = "Play mode: " + modeLabel + ". Click to cycle (loop, ping-pong, once)";
        noteFit("timeline mode", bx + (mw - this.font.width(modeLabel)) / 2, bx + (mw + this.font.width(modeLabel)) / 2, bx, bx + mw);
        bx += mw + 4;
        chip(g, mx, my, bx, y, sw, startLabel, tl.start() != HologramEffect.Trigger.ALWAYS, () -> {
            HologramTimeline b = tlBase();
            HologramEffect.Trigger[] ts = HologramEffect.Trigger.values();
            HologramEffect.Trigger s = ts[Math.floorMod(b.start().ordinal() + dir(), ts.length)];
            tlApply(new HologramTimeline(b.length(), b.mode(), s, b.tracks(), b.audio()), true);
        }).cyc().tooltip = "Start: " + tl.start().label() + ". Click to cycle: when the clip starts playing in the world";
        noteFit("timeline start", bx + (sw - this.font.width(startLabel)) / 2, bx + (sw + this.font.width(startLabel)) / 2, bx, bx + sw);
        iconButton(g, mx, my, x + w - closeW, y, closeW, ROW - 1, "✕", true, "Close timeline (keys stay)",
                () -> tlSetOpen(false));
        y += ROW + 2;

        // Tool rows: key, add track, the selection's easing/time/value/delete/copy, paste, snap, fit, clock, a hint
        this.tlFlowL = x;
        this.tlFlowR = x + w;
        this.tlFlowX = x;
        this.tlFlowY = y;
        String keyLabel = "◆ Key";
        int kw = this.font.width(keyLabel) + 10;
        primaryButton(g, mx, my, tlFlow(kw), y, kw, ROW - 1, keyLabel, this::tlKey).tooltip =
                "Key: record " + tlTargetName() + "'s move, turn and size at the playhead (K)";
        HologramTimeline.TargetKind selKind = tlTargetKind();
        String selId = tlTargetId();
        TlRow selRow = new TlRow(selKind, selId, tlTargetName(), -1, false);
        tlTool(g, mx, my, "+ Track", this.tlMenu != null && this.tlMenu.equals(selRow), () -> tlOpenMenu(selRow))
                .tooltip = "+ Track: add a tint, effect or single-value track to " + tlTargetName();
        List<TlRef> sel = tlSelection(tl);
        HologramTimeline.Key selKey = tlSelKey(tl);
        if (selKey != null) {
            String en = tlCurveMixed(tl) ? "Mixed" : tlEaseName(selKey.ease());
            String el = "Ease: " + en;
            tlTool(g, mx, my, el, false, this::tlCycleEase).cyc().tooltip =
                    "Ease: " + en + ". How the move out of the selected key runs. Click to cycle";
            tlTool(g, mx, my, "Curve…", this.tlCurveOpen, () -> {
                this.tlCurveOpen = !this.tlCurveOpen;
                this.tlCurvePrimary = this.tlCurveOpen ? tlSelRef(tlBase()) : null;
            }).tooltip =
                    "Curve: presets and two handles for the selected keys' easing";
            float first = Float.MAX_VALUE;
            for (TlRef r : sel)
                first = Math.min(first, r.time());
            String tLabel = String.format(Locale.ROOT, "t %.2f s", first);
            tlTool(g, mx, my, tLabel, this.tlBoxField == 0, () -> tlOpenBox(0)).tooltip =
                    String.format(Locale.ROOT, "Key time: %.2f s. Click to type a time (Enter applies, Esc cancels)", first);
            HologramTimeline.Prop sp = tlSelProp(sel);
            if (sp != null) {
                String vLabel = "v " + tlValueText(sp, selKey.value());
                tlTool(g, mx, my, vLabel, this.tlBoxField == 1, () -> tlOpenBox(1)).tooltip =
                        "Key value: " + tlValueText(sp, selKey.value()) + ". Click to type a value (Enter applies, Esc cancels)";
            }
            tlTool(g, mx, my, "Delete key", false, this::tlDeleteSelection).tooltip =
                    "Delete key: the selected key" + (sel.size() > 1 ? "s" : "") + " (Del). Right-click a key does the same";
            tlTool(g, mx, my, "Copy", false, this::tlCopy).tooltip = "Copy keys: the selection (Ctrl+C)";
            if (sp == HologramTimeline.Prop.TINT) {
                int swx = tlFlow(TL_SWATCHES.length * 11 + 2);
                for (int i = 0; i < TL_SWATCHES.length; i++) {
                    int c = TL_SWATCHES[i];
                    int sx = swx + 1 + i * 11;
                    boolean cur = ((int) selKey.value() & 0xFFFFFF) == c;
                    g.fill(sx, this.tlFlowY + 1, sx + 10, this.tlFlowY + ROW - 2, 0xFF000000 | c);
                    outline(g, sx, this.tlFlowY + 1, 10, ROW - 3, cur ? GOLD : hair(0x40));
                    Hit sh = hit(sx, this.tlFlowY + 1, 10, ROW - 3);
                    sh.tooltip = String.format(Locale.ROOT, "Tint key: #%06X", c);
                    sh.click = () -> tlSetValue(c);
                }
            }
        }
        if (!tlClipboard.isEmpty())
            tlTool(g, mx, my, "Paste", false, this::tlPaste).tooltip =
                    "Paste keys at the playhead (Ctrl+V): " + tlClipboard.size() + (tlClipboard.size() == 1 ? " key" : " keys");
        Hit snap = tlTool(g, mx, my, tlSnapName(), tlSnapMode != 0, () ->
                tlSnapMode = Math.floorMod(tlSnapMode + dir(), TL_SNAPS.length));
        snap.cyc().tooltip = "Snap: " + tlSnapName().substring(5) + ". Click to cycle (off, 0.05, 0.1, 0.25 s, beat); Shift drags free";
        if (TL_SNAPS[tlSnapMode] < 0.0F) {
            Hit bpm = tlTool(g, mx, my, "BPM " + tlBpm, false, () -> {
                int i = 0;
                for (int k = 0; k < TL_BPMS.length; k++)
                    if (TL_BPMS[k] <= tlBpm)
                        i = k;
                tlBpm = TL_BPMS[Math.floorMod(i + dir(), TL_BPMS.length)];
            });
            bpm.tooltip = "BPM: " + tlBpm + ", one beat " + String.format(Locale.ROOT, "%.3f", 60.0F / tlBpm)
                    + " s. Click to cycle, scroll to change by 1, right-click to type";
            bpm.wheel = d -> tlBpm = Mth.clamp(tlBpm + (int) Math.signum(d), 20, 300);
            bpm.noUndo = true;
            Num bpmNum = new Num(20.0, 300.0, tlBpm, v -> tlBpm = (int) Math.round(v), true);
            tlTyped(g, bpm, "BPM", bpmNum, false);
            tlDoubleClickChip(bpm, "BPM", bpmNum);
        }
        tlTool(g, mx, my, "Fit", tlZoomed(), this::tlFit).tooltip =
                tlZoomed() ? "Fit: show the whole clip again" : "Fit: zoom the ruler to the keys";
        tlTool(g, mx, my, "Curves", this.tlCurves, () -> this.tlCurves = !this.tlCurves).tooltip = this.tlCurves
                ? "Curves: on. The lanes show " + tlTargetName() + "'s values as lines; drag a dot up or down to change it, "
                + "sideways to move it. Click to go back to the lanes"
                : "Curves: show " + tlTargetName() + "'s move, turn, size and effect values as lines you can drag";
        String clock = this.tlGameClock ? "Clock: Game" : "Clock: Editor";
        tlTool(g, mx, my, clock, this.tlGameClock, this::tlToggleClock).cyc().tooltip = this.tlGameClock
                ? "Clock: Game. The preview runs on the world's clock with its start trigger. Click to cycle back to the editor's playhead"
                : "Clock: Editor. The playhead is yours. Click to cycle to the world's clock (start trigger, loop)";
        String hint = this.tlPlaying ? "Playing. Pause to edit keys"
                : this.tlGameClock ? "World clock. Click the ruler to edit again"
                : tlColumns(tl, tlTargetKind(), tlTargetId()).isEmpty()
                ? "Pick a part, pose it with Move/Turn/Size, press Key; repeat at another time"
                : "Moves on a key time change that key. Shift-drag a lane: box select";
        int hintW = this.tlFlowR - this.tlFlowX;
        if (hintW > 30)
            g.drawString(this.font, ellipsize(hint, hintW), this.tlFlowX, this.tlFlowY + 3, FAINT, false);
        y = this.dockY + 5 + ROW + 2 + tlToolRows(w) * ROW + 4;
        tlPlaceBox(g);

        // Ruler + rows
        int labelW = Mth.clamp(w * 24 / 100, 60, 110);
        int laneX = x + labelW + 4, laneW = x + w - laneX - 4;
        this.tlLaneX = laneX;
        this.tlLaneW = laneW;
        float v0 = tlV0(), v1 = tlV1();
        float pxPerSec = laneW / Math.max(1.0E-3F, v1 - v0);
        float[] steps = { 0.05F, 0.1F, 0.25F, 0.5F, 1, 2, 5, 10, 15, 30, 60 };
        float step = 60;
        for (float s : steps)
            if (s * pxPerSec >= 26) {
                step = s;
                break;
            }
        g.fill(laneX, y, laneX + laneW, y + 10, tlZoomed() ? accentA(0x40) : hair(0x30));
        for (int i = (int) Math.ceil(v0 / step - 1.0E-4); i * step <= v1 + 1.0E-3F; i++) {
            int tx = tlX(i * step);
            g.fill(tx, y + 6, tx + 1, y + 10, MUTED);
            String lbl = step < 1 ? String.format(Locale.ROOT, "%.2f", i * step).replaceAll("0+$", "").replaceAll("\\.$", "")
                    : String.valueOf(Math.round(i * step));
            if (tx + 2 + this.font.width(lbl) * 3 / 4 <= laneX + laneW)
                small(g, lbl, tx + 2 + this.font.width(lbl) * 3 / 8, y + 1, MUTED);
        }
        Hit ruler = hit(laneX - 3, y, laneW + 6, 10);
        this.tlRulerY = y;
        ruler.tooltip = "Scrub: drag to move the playhead, scroll to step. Ctrl+scroll zooms, Shift+scroll or middle-drag pans";
        ruler.noUndo = true;
        ruler.drag = (ax, ay) -> tlSeek(tlTimeAt(ax));
        ruler.wheel = this::tlWheel;
        y += 11;

        List<HologramLayer> layers = this.editor.creatorLayers();
        List<HologramGroup> groupList = this.editor.creatorGroups();
        List<TlRow> rowList = tlRows();
        int rows = rowList.size();
        // Curves view: the lanes' room holds the graph, so no lane rows are drawn (shown = 0) and the graph fills it.
        int shown = this.tlCurves ? 0 : (this.dockY + this.dockH - 5 - y) / 12;
        int maxScroll = Math.max(0, rows - shown);
        this.tlScroll = Mth.clamp(this.tlScroll, 0, maxScroll);
        int rowsTop = y;
        this.tlPlots.clear();
        this.tlDots.clear();
        boolean rootSel = this.editor.creatorRootSelected();
        int sel0 = this.editor.creatorSelectedLayer();
        String gsel = this.editor.creatorSelectedGroup();
        this.tlKeyPos.clear();
        for (int r = 0; r < shown && r + this.tlScroll < rows; r++) {
            TlRow row = rowList.get(r + this.tlScroll);
            HologramTimeline.TargetKind kind = row.kind();
            String id = row.id();
            String name = row.name();
            int idx = row.layer();
            boolean sub = row.prop() != null;
            boolean isGroup = kind == HologramTimeline.TargetKind.GROUP;
            int li = idx;
            Runnable select = () -> {
                if (kind == HologramTimeline.TargetKind.ROOT)
                    this.editor.creatorSelectRoot();
                else if (kind == HologramTimeline.TargetKind.GROUP)
                    this.editor.creatorSelectGroup(id);
                else
                    this.editor.creatorSelectLayer(li);
                this.hsvSource = -1;
            };
            if (sub)
                tlSubRow(g, mx, my, tl, row, x, y, labelW, laneX, laneW, select);
            else
                tlMainRow(g, mx, my, tl, row, x, y, w, labelW, laneX, laneW, now, layers, groupList, rootSel, sel0, gsel,
                        maxScroll, ruler.wheel, select, isGroup);
            y += 12;
        }
        if (maxScroll > 0 && !this.tlCurves)
            scrollbar(g, x + labelW, rowsTop, shown * 12, this.tlScroll * 12, maxScroll * 12);
        if (this.tlCurves) {
            y = this.dockY + this.dockH - 5;
            tlCurvesView(g, mx, my, tl, x, labelW, laneX, laneW, rowsTop, y, step, ruler.wheel);
        }
        // Playhead over ruler and rows
        if (tlInView(now)) {
            int px = tlX(now);
            g.fill(px, rowsTop - 11, px + 1, y, this.tlGameClock ? 0xFFFF9A3C : GOLD);
            g.fill(px - 2, rowsTop - 11, px + 3, rowsTop - 9, this.tlGameClock ? 0xFFFF9A3C : GOLD);
        }
        if (this.tlBoxRect != null) {
            int[] b = this.tlBoxRect;
            int bx0 = Math.min(b[0], b[2]), by0 = Math.min(b[1], b[3]), bx1 = Math.max(b[0], b[2]), by1 = Math.max(b[1], b[3]);
            g.fill(bx0, by0, bx1, by1, accentA(0x30));
            outline(g, bx0, by0, Math.max(1, bx1 - bx0), Math.max(1, by1 - by0), ACCENT);
        }
        if (this.tlCurveOpen)
            tlCurvePopover(g, mx, my, tl);
        if (this.tlMenu != null)
            tlMenuPopover(g, mx, my);
    }

    // ---- curves view: the lanes' room shows the selected target's single-value tracks as lines

    /** Turn X/Y/Z are drawn as dashes, so six curves in three axis colours stay six curves. */
    private static boolean tlDashed(HologramTimeline.Prop prop) {
        return prop == HologramTimeline.Prop.ROT_X || prop == HologramTimeline.Prop.ROT_Y || prop == HologramTimeline.Prop.ROT_Z;
    }

    private static int tlPlotColour(HologramTimeline.Prop prop) {
        return switch (prop) {
            case OFFSET_X -> 0xFFFF4D5A;
            case OFFSET_Y -> 0xFF4DFF88;
            case OFFSET_Z -> 0xFF4CC9F0;
            // The axis colours again: tlDashed tells Turn from Move.
            case ROT_X -> 0xFFFF4D5A;
            case ROT_Y -> 0xFF4DFF88;
            case ROT_Z -> 0xFF4CC9F0;
            case SCALE -> GOLD;
            case EFFECT -> 0xFFB9A6FF;
            case EFFECT_SPEED -> 0xFFFF7AD9;
            default -> MUTED;
        };
    }

    /** Every numeric track of the selected target (tint and visibility are not plottable), in property order. */
    private List<HologramTimeline.Track> tlPlotTracks(HologramTimeline tl) {
        HologramTimeline.TargetKind kind = tlTargetKind();
        String id = tlTargetId();
        List<HologramTimeline.Track> out = new ArrayList<>();
        for (HologramTimeline.Track t : tl.tracks())
            if (t.target() == kind && t.id().equals(id) && t.prop() != HologramTimeline.Prop.VISIBLE
                    && t.prop() != HologramTimeline.Prop.TINT && !t.keys().isEmpty())
                out.add(t);
        out.sort(Comparator.<HologramTimeline.Track>comparingInt(t -> t.prop().ordinal()).thenComparingInt(HologramTimeline.Track::effect));
        return out;
    }

    private void tlToggleSolo(HologramTimeline.TargetKind kind, String id, HologramTimeline.Prop prop, int effect) {
        TlRef r = new TlRef(kind, id, prop, effect, 0.0F);
        boolean same = this.tlSolo != null && this.tlSolo.kind() == kind && this.tlSolo.id().equals(id)
                && this.tlSolo.prop() == prop && this.tlSolo.effect() == effect;
        this.tlSolo = same ? null : r;
    }

    /** The widest value a key of this track may hold (the property's range, narrowed to the effect's own). */
    private float[] tlValueRange(HologramTimeline.TargetKind kind, String id, HologramTimeline.Prop prop, int effect) {
        float lo = prop.min(), hi = prop.max();
        if (prop == HologramTimeline.Prop.EFFECT) {
            List<HologramEffect> fx = this.editor.creatorTargetEffects(kind, id);
            if (effect >= 0 && effect < fx.size()) {
                HologramEffect.Type type = fx.get(effect).type();
                if (type.isFx()) {
                    lo = 0.0F;
                    hi = 2.0F;
                } else if (type.usesAmount()) {
                    lo = Math.max(lo, type.minAmount());
                    hi = Math.min(hi, type.maxAmount());
                }
            }
        }
        return new float[] { lo, hi };
    }

    /**
     * Moves one key to (time, value): the key keeps its easing and handles, a key already at the new time is replaced.
     * No undo step (the drag pushes one). Returns the key's new ref, or null when the caps refused it.
     */
    @Nullable
    private TlRef tlDotSet(TlRef ref, float time, float value) {
        HologramTimeline tl = tlBase();
        List<HologramTimeline.Track> tracks = new ArrayList<>(tl.tracks());
        for (int i = 0; i < tracks.size(); i++) {
            HologramTimeline.Track t = tracks.get(i);
            if (!ref.sameTrack(t))
                continue;
            HologramTimeline.Key old = null;
            for (HologramTimeline.Key k : t.keys())
                if (ref.at(k.time()))
                    old = k;
            if (old == null)
                return null;
            List<HologramTimeline.Key> keys = new ArrayList<>(t.keys());
            keys.removeIf(k -> ref.at(k.time()) || Math.abs(k.time() - time) < 5.0E-4F);
            keys.add(new HologramTimeline.Key(time, value, old.ease(), old.x1(), old.y1(), old.x2(), old.y2()));
            keys.sort(Comparator.comparingDouble(HologramTimeline.Key::time));
            tracks.set(i, t.withKeys(keys));
            if (!tlApply(tl.withTracks(tracks), false))
                return null;
            return new TlRef(ref.kind(), ref.id(), ref.prop(), ref.effect(), time);
        }
        return null;
    }

    /** One pixel-thin polyline segment, two pixels thick on its short axis. */
    private static void tlThickLine(GuiGraphics g, int x0, int y0, int x1, int y1, int col) {
        int dx = x1 - x0, dy = y1 - y0;
        int n = Math.max(Math.abs(dx), Math.abs(dy));
        boolean shallow = Math.abs(dx) >= Math.abs(dy);
        for (int i = 0; i <= n; i++) {
            int px = n == 0 ? x0 : x0 + Math.round((float) dx * i / n);
            int py = n == 0 ? y0 : y0 + Math.round((float) dy * i / n);
            if (shallow)
                g.fill(px, py, px + 1, py + 2, col);
            else
                g.fill(px, py, px + 2, py + 1, col);
        }
    }

    private static String tlPlotKey(HologramTimeline.Prop prop, int effect) {
        return prop.name() + ":" + effect;
    }

    /** A dot's mouse path: press selects + seeks; past a 3 px dead zone, sideways moves its time and up/down its value. */
    private DragFn tlDotDrag(TlRef start, float plotLo, float plotHi, int gy, int gh, float[] clampRange) {
        TlRef[] cur = { start };
        boolean[] xOn = { false }, yOn = { false }, undone = { false };
        double[] press = new double[2];
        return (ax, ay) -> {
            HologramTimeline tl = tlBase();
            if (this.tlDragPress) {
                press[0] = ax;
                press[1] = ay;
                xOn[0] = yOn[0] = undone[0] = false;
                this.tlDotDragging = true;
                this.tlFrozen.put(tlPlotKey(start.prop(), start.effect()), new float[] { plotLo, plotHi });
                if (tlShift()) {
                    tlToggleRefs(tl, List.of(cur[0]));
                    return;
                }
                List<TlRef> sel = tlSelection(tl);
                if (!tlContains(sel, cur[0])) {
                    tlSelectRefs(List.of(cur[0]));
                    tlSeek(cur[0].time());
                } else if (sel.size() > 1) {
                    TlRef keep = cur[0];
                    this.tlNarrowOnRelease = () -> {
                        tlSelectRefs(List.of(keep));
                        tlSeek(keep.time());
                    };
                }
                return;
            }
            if (!this.tlDotDragging || tlFind(tl, cur[0]) == null)
                return;
            if (Math.abs(ax - press[0]) > 3.0)
                xOn[0] = true;
            if (Math.abs(ay - press[1]) > 3.0)
                yOn[0] = true;
            if (!xOn[0] && !yOn[0])
                return;
            HologramTimeline.Key key = tlFind(tl, cur[0]);
            float time = key.time(), value = key.value();
            if (xOn[0])
                time = Math.round((float) tlTimeAt(ax) * 1000.0F) / 1000.0F;
            if (yOn[0]) {
                double n = 1.0 - (ay - gy - 4.0) / Math.max(1, gh - 8);
                value = (float) (plotLo + n * (plotHi - plotLo));
                value = Mth.clamp(Math.round(value * 1000.0F) / 1000.0F, clampRange[0], clampRange[1]);
            }
            if (Math.abs(time - key.time()) < 5.0E-4F && Math.abs(value - key.value()) < 5.0E-4F)
                return;
            if (!undone[0]) {
                // One undo step per drag, at the first real change; a press that only selects is no edit.
                undone[0] = true;
                this.tlNarrowOnRelease = null;
                this.editor.creatorPushUndo();
                tlSelectRefs(List.of(cur[0]));
            }
            TlRef moved = tlDotSet(cur[0], time, value);
            if (moved == null)
                return;
            cur[0] = moved;
            tlSelectRefs(List.of(moved));
            if (xOn[0])
                tlSeek(time);
        };
    }

    private void tlCurvesView(GuiGraphics g, int mx, int my, HologramTimeline tl, int x, int labelW, int laneX, int laneW,
                              int top, int bottom, float step, DoubleConsumer rulerWheel) {
        int gh = Math.max(8, bottom - top);
        this.tlGraphX = laneX;
        this.tlGraphY = top;
        this.tlGraphW = laneW;
        this.tlGraphH = gh;
        float len = tl.length();
        float v0 = tlV0(), v1 = tlV1();
        List<HologramTimeline.Track> all = tlPlotTracks(tl);
        boolean soloOn = false;
        if (this.tlSolo != null)
            for (HologramTimeline.Track t : all)
                soloOn |= this.tlSolo.sameTrack(t);
        List<TlRef> selection = tlSelection(tl);

        // Graph background: grid at the ruler's ticks, a hit that scrubs like the ruler.
        g.fill(laneX, top, laneX + laneW, top + gh, hair(0x14));
        for (int i = (int) Math.ceil(v0 / step - 1.0E-4); i * step <= v1 + 1.0E-3F; i++) {
            int tx = tlX(i * step);
            if (tx >= laneX && tx < laneX + laneW)
                g.fill(tx, top, tx + 1, top + gh, hair(0x12));
        }
        Hit bg = hit(laneX - 3, top, laneW + 6, gh);
        bg.tooltip = "Graph: click or drag to move the playhead, scroll to step. Ctrl+scroll zooms, Shift+scroll pans";
        bg.noUndo = true;
        bg.drag = (ax, ay) -> tlSeek(tlTimeAt(ax));
        bg.wheel = rulerWheel;
        if (all.isEmpty()) {
            String none = "No value tracks yet. Key a part with ◆ Key and its moves show here as lines";
            g.drawString(this.font, ellipsize(none, laneW - 8), laneX + 4, top + gh / 2 - 4, FAINT, false);
            return;
        }

        // Legend: one row per track in the label column; click shows only that curve.
        int legendRows = Math.max(1, gh / 12);
        int maxScroll = Math.max(0, all.size() - legendRows);
        this.tlScroll = Mth.clamp(this.tlScroll, 0, maxScroll);
        int ly = top;
        List<float[]> ranges = new ArrayList<>();
        for (int idx = 0; idx < all.size(); idx++) {
            HologramTimeline.Track t = all.get(idx);
            float[] range = new float[] { Float.MAX_VALUE, -Float.MAX_VALUE };
            float[] frozen = this.tlDotDragging ? this.tlFrozen.get(tlPlotKey(t.prop(), t.effect())) : null;
            if (frozen != null) {
                range = frozen;
            } else {
                for (HologramTimeline.Key k : t.keys()) {
                    range[0] = Math.min(range[0], k.value());
                    range[1] = Math.max(range[1], k.value());
                }
                // Sampled across the whole clip: easing can swing past the keys (bounce, elastic, custom curves).
                int n = 160;
                for (int i = 0; i <= n; i++) {
                    float v = HologramTimelineEval.sample(t, (double) len * i / n);
                    range[0] = Math.min(range[0], v);
                    range[1] = Math.max(range[1], v);
                }
                float pad = Math.max(1.0E-3F, (range[1] - range[0]) * 0.08F);
                if (range[1] - range[0] < 1.0E-4F) {
                    range[0] -= 0.5F;
                    range[1] += 0.5F;
                } else {
                    range[0] -= pad;
                    range[1] += pad;
                }
            }
            ranges.add(range);
        }
        for (int idx = 0; idx < all.size(); idx++) {
            HologramTimeline.Track t = all.get(idx);
            boolean shown = !soloOn || this.tlSolo.sameTrack(t);
            int col = tlPlotColour(t.prop());
            String label = tlPropName(t.target(), t.id(), t.prop(), t.effect());
            float[] range = ranges.get(idx);
            int row = idx - this.tlScroll;
            if (row >= 0 && row < legendRows) {
                int ry = ly + row * 12;
                String rangeText = trimNumber(range[0]) + " to " + trimNumber(range[1]);
                if (soloOn && shown)
                    g.fill(x, ry, x + labelW, ry + 11, ACCENT_BG);
                int swatch = shown ? col : (col & 0x00FFFFFF) | 0x55000000;
                if (tlDashed(t.prop())) {
                    g.fill(x + 1, ry + 5, x + 4, ry + 7, swatch);
                    g.fill(x + 6, ry + 5, x + 9, ry + 7, swatch);
                } else {
                    g.fill(x + 2, ry + 3, x + 7, ry + 8, swatch);
                }
                int textX = x + 10, textR = x + labelW - 2;
                String shownLabel = ellipsize(label, Math.max(4, textR - textX));
                int lw = this.font.width(shownLabel);
                g.drawString(this.font, shownLabel, textX, ry + 2, shown ? TEXT : FAINT, false);
                noteFit("curve legend " + label, textX, textX + lw, x, x + labelW);
                // The range, small, when the row has room for it beside the label.
                int rw = this.font.width(rangeText) * 3 / 4;
                if (textX + lw + 4 + rw <= textR)
                    small(g, rangeText, textR - rw / 2 - 1, ry + 2, shown ? MUTED : FAINT);
                Hit lh = hit(x, ry, labelW, 11);
                lh.tooltip = "Curve legend: " + label + ", from " + trimNumber(range[0]) + " to " + trimNumber(range[1])
                        + ". Click to show only this curve, click again for all";
                lh.noUndo = true;
                HologramTimeline.Track tt = t;
                lh.click = () -> tlToggleSolo(tt.target(), tt.id(), tt.prop(), tt.effect());
                lh.wheel = d -> this.tlScroll = Mth.clamp(this.tlScroll - (int) Math.signum(d), 0, maxScroll);
            }
        }
        if (maxScroll > 0)
            scrollbar(g, x + labelW, top, legendRows * 12, this.tlScroll * 12, maxScroll * 12);

        // Curves, then dots on top.
        int plotTop = top + 4, plotH = Math.max(1, gh - 8);
        int samples = laneW / 2 + 1;
        for (int idx = 0; idx < all.size(); idx++) {
            HologramTimeline.Track t = all.get(idx);
            if (soloOn && !this.tlSolo.sameTrack(t))
                continue;
            float[] range = ranges.get(idx);
            int col = tlPlotColour(t.prop());
            float[] ts = new float[samples], vals = new float[samples];
            int[] ys = new int[samples];
            int pxPrev = 0, pyPrev = 0;
            for (int i = 0; i < samples; i++) {
                int px = Math.min(laneX + laneW - 1, laneX + i * 2);
                float time = (float) Mth.clamp(v0 + (px - laneX) / (double) Math.max(1, laneW) * (v1 - v0), 0.0, len);
                float v = HologramTimelineEval.sample(t, time);
                float nrm = (v - range[0]) / Math.max(1.0E-4F, range[1] - range[0]);
                int py = Mth.clamp(plotTop + Math.round((1.0F - nrm) * plotH), top, top + gh - 1);
                ts[i] = time;
                vals[i] = v;
                ys[i] = py;
                if (i > 0 && !(tlDashed(t.prop()) && i % 6 >= 4))
                    tlThickLine(g, pxPrev, pyPrev, px, py, col);
                pxPrev = px;
                pyPrev = py;
            }
            String label = tlPropName(t.target(), t.id(), t.prop(), t.effect());
            this.tlPlots.add(new DevPlot(t.prop(), t.effect(), label, col, range[0], range[1], ts, vals, ys));
            float[] clamp = tlValueRange(t.target(), t.id(), t.prop(), t.effect());
            for (HologramTimeline.Key k : t.keys()) {
                if (!tlInView(k.time()))
                    continue;
                int kx = tlX(k.time());
                float nrm = (k.value() - range[0]) / Math.max(1.0E-4F, range[1] - range[0]);
                int ky = Mth.clamp(plotTop + Math.round((1.0F - nrm) * plotH), top + 2, top + gh - 3);
                TlRef ref = new TlRef(t.target(), t.id(), t.prop(), t.effect(), k.time());
                boolean picked = tlContains(selection, ref);
                boolean hover = mx >= kx - 4 && mx <= kx + 4 && my >= ky - 4 && my <= ky + 4;
                g.fill(kx - 3, ky - 3, kx + 4, ky + 4, WELL);
                g.fill(kx - 2, ky - 2, kx + 3, ky + 3, picked ? GOLD : hover ? 0xFFFFFFFF : col);
                this.tlDots.add(new DevDot(kx, ky, t.prop(), t.effect(), k.time(), k.value()));
                Hit kh = hit(kx - 4, ky - 4, 9, 9);
                kh.tooltip = String.format(Locale.ROOT, "Curve key at %.2f s on %s: %s. Drag up or down for the value, sideways for the time; "
                        + "Shift adds, right-click deletes", k.time(), label, tlValueText(t.prop(), k.value()));
                kh.noUndo = true;
                kh.drag = tlDotDrag(ref, range[0], range[1], top, gh, clamp);
                HologramTimeline.Track tt = t;
                float kt = k.time();
                kh.rightClick = () -> {
                    TlRef r = new TlRef(tt.target(), tt.id(), tt.prop(), tt.effect(), kt);
                    if (tlApply(tlEdit(tlBase(), List.of(r), kk -> null), true)) {
                        this.tlPicked.removeIf(p -> p.sameTrack(tt) && p.at(kt));
                        toast(String.format(Locale.ROOT, "Deleted key at %.2f s", kt));
                    }
                };
            }
        }
    }

    private void tlMainRow(GuiGraphics g, int mx, int my, HologramTimeline tl, TlRow row, int x, int y, int w, int labelW,
                           int laneX, int laneW, double now, List<HologramLayer> layers, List<HologramGroup> groupList,
                           boolean rootSel, int sel, @Nullable String gsel, int maxScroll, DoubleConsumer rulerWheel,
                           Runnable select, boolean isGroup) {
        HologramTimeline.TargetKind kind = row.kind();
        String id = row.id();
        String name = row.name();
        int idx = row.layer();
        boolean on = kind == HologramTimeline.TargetKind.ROOT ? rootSel
                : isGroup ? !rootSel && id.equals(gsel)
                : !rootSel && gsel == null && sel == idx;
        if (on)
            g.fill(x, y, x + w, y + 11, ACCENT_BG);
        HologramGroup rowGroup = isGroup ? groupById(groupList, id) : null;
        boolean hidden = idx >= 0 ? !layers.get(idx).visible() || !tlVisibleAt(tl, kind, id, now)
                : rowGroup != null && (!rowGroup.visible() || !tlVisibleAt(tl, kind, id, now));
        int ind = row.indent() ? 7 : 0;
        int ntracks = 0;
        for (HologramTimeline.Track t : tl.tracks())
            if (t.target() == kind && t.id().equals(id))
                ntracks++;
        boolean open = tlExpanded.contains(row.fold());
        // Fold glyph (only with tracks), label, audio mark, "+" at the label's right end.
        int fx = x + 1 + ind;
        if (ntracks > 0) {
            g.drawString(this.font, open ? "▾" : "▸", fx, y + 2, open ? ACCENT : MUTED, false);
            Hit fh = hit(fx - 1, y, 8, 11);
            fh.tooltip = (open ? "Fold: hide " : "Fold: show ") + name + "'s " + ntracks + (ntracks == 1 ? " track" : " tracks");
            fh.noUndo = true;
            fh.click = () -> {
                if (!tlExpanded.remove(row.fold()))
                    tlExpanded.add(row.fold());
            };
        }
        boolean audio = !tl.audioOf(kind, id).isEmpty();
        int plusW = 8;
        int textX = fx + 8;
        int textR = x + labelW - plusW - (audio ? 8 : 0) - 1;
        String label = name;
        String shownLabel = ellipsize(label, Math.max(4, textR - textX));
        g.drawString(this.font, shownLabel, textX, y + 2,
                on ? TEXT : hidden ? FAINT : isGroup ? AMBER_A : MUTED, false);
        noteFit("track " + name, textX, textX + this.font.width(shownLabel), x, x + labelW);
        if (audio)
            g.drawString(this.font, "♪", textR + 1, y + 2, VIOLET, false);
        Hit lab = hit(textX, y, Math.max(1, textR - textX), 11);
        lab.tooltip = "Track: " + name + (isGroup ? ". Click to select this group" : ". Click to select this part")
                + (audio ? ". Reacts to music (MUSIC in its settings)" : "");
        lab.click = select;
        lab.wheel = d -> this.tlScroll = Mth.clamp(this.tlScroll - (int) Math.signum(d), 0, maxScroll);
        lab.noUndo = true;
        int px = x + labelW - plusW;
        boolean plusOn = this.tlMenu != null && this.tlMenu.kind() == kind && this.tlMenu.id().equals(id);
        boolean plusHover = mx >= px && mx < px + plusW && my >= y && my < y + 11;
        g.drawString(this.font, "+", px + 1, y + 2, plusOn || plusHover ? ACCENT : FAINT, false);
        Hit ph = hit(px, y, plusW, 11);
        ph.tooltip = "+ Track: add a track to " + name;
        ph.noUndo = true;
        ph.click = () -> tlOpenMenu(row);
        g.fill(laneX, y + 5, laneX + laneW, y + 6, hair(0x30));
        Hit lane = hit(laneX - 3, y, laneW + 6, 11);
        lane.tooltip = "Lane: " + name + ". Click to select it and move the playhead there; Shift-drag to box select keys";
        lane.noUndo = true;
        lane.drag = tlLaneDrag(select);
        lane.wheel = rulerWheel;
        List<TlRef> selection = tlSelection(tl);
        for (float kt : tlColumns(tl, kind, id)) {
            if (!tlInView(kt))
                continue;
            int kx = tlX(kt);
            List<TlRef> refs = tlColumnRefs(tl, kind, id, kt);
            boolean picked = !refs.isEmpty();
            for (TlRef ref : refs)
                picked &= tlContains(selection, ref);
            boolean hover = mx >= kx - 4 && mx <= kx + 4 && my >= y && my < y + 11;
            diamond(g, kx, y + 5, picked ? GOLD : hover ? 0xFFFFFFFF : ACCENT);
            this.tlKeyPos.add(new TlKeyPos(kx, y + 5, refs));
            Hit kh = hit(kx - 4, y, 9, 11);
            kh.tooltip = String.format(Locale.ROOT, "Key at %.2f s on %s. Click selects, drag moves, right-click deletes", kt, name);
            float[] cur = { kt };
            kh.drag = tlKeyDrag(select, () -> tlColumnRefs(tlBase(), kind, id, cur[0]), refsNow -> {
                if (this.tlPicked.isEmpty() || tlShift())
                    return;
            }, () -> tlSelectColumn(kind, id, cur[0]), t -> cur[0] = t);
            kh.noUndo = true;
            kh.rightClick = () -> tlDeleteColumn(kind, id, cur[0]);
        }
    }

    private void tlSubRow(GuiGraphics g, int mx, int my, HologramTimeline tl, TlRow row, int x, int y, int labelW, int laneX,
                          int laneW, Runnable select) {
        HologramTimeline.TargetKind kind = row.kind();
        String id = row.id();
        HologramTimeline.Prop prop = row.prop();
        int effect = row.effect();
        HologramTimeline.Track track = tlTrack(tl, kind, id, prop, effect);
        if (track == null)
            return;
        int ind = 15;
        String label = row.name();
        int textR = x + labelW - 9;
        String shownLabel = ellipsize(label, Math.max(4, textR - x - ind - 2));
        g.drawString(this.font, shownLabel, x + ind, y + 2, prop == HologramTimeline.Prop.TINT ? 0xFFFFB0D0
                : prop.isEffect() ? 0xFFB9A6FF : MUTED, false);
        noteFit("sub-track " + label, x + ind, x + ind + this.font.width(shownLabel), x, x + labelW);
        String owner = tlRowOwnerName(kind, id);
        Hit lab = hit(x + ind, y, Math.max(1, textR - x - ind), 11);
        lab.tooltip = "Sub-track: " + owner + " " + label + ". Click selects the part and picks this track for Curves, right-click removes the track";
        lab.noUndo = true;
        // Clicking it also picks it for the Curves view, which then draws only this track (click again for all).
        lab.click = () -> {
            select.run();
            tlToggleSolo(kind, id, prop, effect);
        };
        lab.rightClick = () -> tlRemoveTrack(kind, id, prop, effect);
        int kbx = x + labelW - 9;
        boolean kHover = mx >= kbx && mx < kbx + 9 && my >= y && my < y + 11;
        g.drawString(this.font, "◆", kbx + 1, y + 2, kHover ? ACCENT : FAINT, false);
        Hit kb = hit(kbx, y, 9, 11);
        kb.tooltip = "Key track: " + owner + " " + label + " at the playhead";
        kb.click = () -> tlKeyTrack(kind, id, prop, effect);
        g.fill(laneX, y + 5, laneX + laneW, y + 6, hair(0x20));
        Hit lane = hit(laneX - 3, y, laneW + 6, 11);
        lane.tooltip = "Lane: " + owner + " " + label + ". Click moves the playhead; Shift-drag to box select keys";
        lane.noUndo = true;
        lane.drag = tlLaneDrag(select);
        lane.wheel = this::tlWheel;
        List<TlRef> selection = tlSelection(tl);
        // Tint keys: the band between keys shows the colour they fade through.
        if (prop == HologramTimeline.Prop.TINT && track.keys().size() > 0) {
            for (int px = laneX; px < laneX + laneW; px += 2) {
                float t = (float) (tlV0() + (px - laneX) / (double) laneW * (tlV1() - tlV0()));
                int c = (int) HologramTimelineEval.sample(track, t) & 0xFFFFFF;
                g.fill(px, y + 4, px + 2, y + 7, 0xA0000000 | c);
            }
        }
        for (HologramTimeline.Key k : track.keys()) {
            if (!tlInView(k.time()))
                continue;
            int kx = tlX(k.time());
            TlRef ref = new TlRef(kind, id, prop, effect, k.time());
            boolean picked = tlContains(selection, ref);
            boolean hover = mx >= kx - 4 && mx <= kx + 4 && my >= y && my < y + 11;
            int col = prop == HologramTimeline.Prop.TINT ? 0xFF000000 | ((int) k.value() & 0xFFFFFF)
                    : prop.isEffect() ? 0xFFB9A6FF : ACCENT;
            if (picked || hover)
                diamond(g, kx, y + 5, picked ? GOLD : 0xFFFFFFFF);
            for (int d = 0; d <= 2; d++)
                g.fill(kx - 2 + d, y + 5 - d, kx + 3 - d, y + 5 + d + 1, col);
            this.tlKeyPos.add(new TlKeyPos(kx, y + 5, List.of(ref)));
            Hit kh = hit(kx - 4, y, 9, 11);
            kh.tooltip = String.format(Locale.ROOT, "Track key at %.2f s on %s %s: %s. Click selects, Shift adds, drag moves, right-click deletes",
                    k.time(), owner, label, tlValueText(prop, k.value()));
            float[] cur = { k.time() };
            kh.drag = tlKeyDrag(select, () -> List.of(new TlRef(kind, id, prop, effect, cur[0])), refs -> {
            }, () -> tlSelectRefs(List.of(new TlRef(kind, id, prop, effect, cur[0]))), t -> cur[0] = t);
            kh.noUndo = true;
            kh.rightClick = () -> {
                HologramTimeline b = tlBase();
                if (tlApply(tlEdit(b, List.of(new TlRef(kind, id, prop, effect, cur[0])), kk -> null), true)) {
                    this.tlPicked.removeIf(p -> p.kind() == kind && p.id().equals(id) && p.prop() == prop && p.effect() == effect && p.at(cur[0]));
                    toast(String.format(Locale.ROOT, "Deleted key at %.2f s", cur[0]));
                }
            };
        }
    }

    private String tlRowOwnerName(HologramTimeline.TargetKind kind, String id) {
        if (kind == HologramTimeline.TargetKind.ROOT)
            return "Whole hologram";
        if (kind == HologramTimeline.TargetKind.GROUP) {
            HologramGroup gr = groupById(this.editor.creatorGroups(), id);
            return gr == null ? "group" : gr.name();
        }
        List<HologramLayer> layers = this.editor.creatorLayers();
        for (int i = 0; i < layers.size(); i++)
            if (this.editor.creatorLayerUid(i).equals(id))
                return layers.get(i).shortName();
        return "part";
    }

    /**
     * A key's mouse path. The press selects (Shift: adds or removes) and seeks; a drag after a press on an already
     * selected key moves the whole selection by the snapped amount, as one block.
     */
    private DragFn tlKeyDrag(Runnable selectPart, java.util.function.Supplier<List<TlRef>> refsOf,
                             java.util.function.Consumer<List<TlRef>> unused, Runnable selectOnly,
                             java.util.function.Consumer<Float> moved) {
        boolean[] moving = { false };
        boolean[] undone = { false };
        float[] anchor = { Float.NaN };
        return (ax, ay) -> {
            HologramTimeline tl = tlBase();
            List<TlRef> refs = refsOf.get();
            if (refs.isEmpty())
                return;
            float kt = refs.get(0).time();
            if (this.tlDragPress) {
                moving[0] = false;
                undone[0] = false;
                List<TlRef> sel = tlSelection(tl);
                boolean in = true;
                for (TlRef r : refs)
                    in &= tlContains(sel, r);
                if (tlShift()) {
                    tlToggleRefs(tl, refs);
                    return;
                }
                if (!in) {
                    selectPart.run();
                    selectOnly.run();
                    tlSeek(kt);
                } else if (sel.size() > refs.size()) {
                    // A click on a key that is part of a bigger selection narrows to it, unless the press turns into a move.
                    this.tlNarrowOnRelease = () -> {
                        selectPart.run();
                        selectOnly.run();
                        tlSeek(kt);
                    };
                }
                moving[0] = true;
                anchor[0] = kt;
                return;
            }
            if (!moving[0])
                return;
            float to = (float) tlTimeAt(ax);
            float dt = to - anchor[0];
            if (Math.abs(dt) < 5.0E-4F)
                return;
            List<TlRef> sel = tlSelection(tl);
            float before = this.tlPicked.isEmpty() ? this.tlSelTime : Float.NaN;
            if (!undone[0]) {
                // One undo step per drag, taken at the first real move (a press that only selects is no edit).
                undone[0] = true;
                this.tlNarrowOnRelease = null;
                this.editor.creatorPushUndo();
            }
            List<TlRef> movedRefs = tlMoveRefs(sel, dt, false);
            if (movedRefs == null)
                return;
            float realDt = movedRefs.get(0).time() - sel.get(0).time();
            anchor[0] += realDt;
            moved.accept(kt + realDt);
            if (!Float.isNaN(before))
                this.tlSelTime = before + realDt;
            else
                tlSelectRefs(movedRefs);
            tlSeek(anchor[0]);
        };
    }

    /** A lane's mouse path: a click selects the row and seeks; Shift (or Ctrl) drags a box that selects keys. */
    private DragFn tlLaneDrag(Runnable select) {
        boolean[] boxing = { false };
        DragFn[] self = new DragFn[1];
        self[0] = (ax, ay) -> {
            if (this.tlDragPress) {
                boxing[0] = false;
                if (tlShift() || hasControlDown()) {
                    boxing[0] = true;
                    this.tlBoxRect = new int[] { (int) ax, (int) ay, (int) ax, (int) ay };
                    this.tlBoxFn = self[0];
                    return;
                }
            }
            if (boxing[0]) {
                if (this.tlBoxRect == null)
                    return;
                this.tlBoxRect[2] = (int) ax;
                this.tlBoxRect[3] = (int) ay;
                tlBoxSelect();
                return;
            }
            select.run();
            tlSeek(tlTimeAt(ax));
        };
        return self[0];
    }

    private void tlBoxSelect() {
        int[] b = this.tlBoxRect;
        if (b == null)
            return;
        int x0 = Math.min(b[0], b[2]), y0 = Math.min(b[1], b[3]), x1 = Math.max(b[0], b[2]), y1 = Math.max(b[1], b[3]);
        List<TlRef> out = new ArrayList<>();
        for (TlKeyPos p : this.tlKeyPos)
            if (p.x() >= x0 && p.x() <= x1 && p.y() >= y0 - 3 && p.y() <= y1 + 3)
                for (TlRef r : p.refs())
                    if (!tlContains(out, r))
                        out.add(r);
        tlSelectRefs(out);
    }

    // ---- "+ Track" popover

    private void tlOpenMenu(TlRow row) {
        TlRow base = new TlRow(row.kind(), row.id(), row.name(), -1, false);
        this.tlMenu = base.equals(this.tlMenu) ? null : base;
        this.tlCurveOpen = false;
    }

    private void tlMenuPopover(GuiGraphics g, int mx, int my) {
        TlRow row = this.tlMenu;
        if (row == null)
            return;
        List<int[]> items = tlUntracked(row.kind(), row.id());
        int itemW = 70;
        for (int[] it : items)
            itemW = Math.max(itemW, this.font.width(tlPropName(row.kind(), row.id(), HologramTimeline.Prop.values()[it[0]], it[1])) + 10);
        int cols = Math.max(1, Math.min(4, (this.dockW - 12) / (itemW + 4)));
        int lines = Math.max(1, (items.size() + cols - 1) / cols);
        int pw = cols * (itemW + 4) + 8, ph = 16 + lines * ROW + 4;
        int px = Mth.clamp(this.dockX + 6, 4, this.width - pw - 4);
        int py = Math.max(4, this.dockY - ph - 4);
        this.tlMenuX = px;
        this.tlMenuY = py;
        this.tlMenuW = pw;
        this.tlMenuH = ph;
        panel(g, px, py, pw, ph);
        Hit bg = hit(px, py, pw, ph);
        bg.noUndo = true;
        bg.click = () -> {
        };
        String title = "Add a track to " + row.name();
        g.drawString(this.font, ellipsize(title, pw - 10), px + 5, py + 4, TEXT, false);
        noteFit("track menu title", px + 5, px + 5 + this.font.width(ellipsize(title, pw - 10)), px, px + pw);
        if (items.isEmpty())
            g.drawString(this.font, ellipsize("Every value already has a track", pw - 10), px + 5, py + 16 + 3, FAINT, false);
        for (int i = 0; i < items.size(); i++) {
            int[] it = items.get(i);
            HologramTimeline.Prop p = HologramTimeline.Prop.values()[it[0]];
            String name = tlPropName(row.kind(), row.id(), p, it[1]);
            int cx = px + 4 + (i % cols) * (itemW + 4), cy = py + 16 + (i / cols) * ROW;
            chip(g, mx, my, cx, cy, itemW, name, false, () -> {
                this.tlMenu = null;
                tlAddTrack(row.kind(), row.id(), p, it[1]);
            }).tooltip = "Add track: " + name + " of " + row.name() + ", keyed at the playhead";
        }
    }

    // ---- curve popover

    private int tlCurveGX, tlCurveGY, tlCurveGW, tlCurveGH;
    /** The curve popover's own box, for {@link #gizmoCovered}. */
    private int tlCurvePX, tlCurvePY, tlCurvePW, tlCurvePH;
    /**
     * The graph's value range. At least -0.5..1.5, widened to the handles and the curve itself (Back, Elastic and a
     * handle dragged to 2.5 used to be cut flat at the edge). Frozen while a handle is dragged, or the scale would move
     * under the mouse.
     */
    private float tlCurveLo = -0.5F, tlCurveHi = 1.5F;

    private void tlCurvePopover(GuiGraphics g, int mx, int my, HologramTimeline tl) {
        TlRef kr = tlCurveRef(tl);
        HologramTimeline.Key k = kr == null ? null : tlFind(tl, kr);
        if (k == null) {
            this.tlCurveOpen = false;
            return;
        }
        boolean mixed = tlCurveMixed(tl);
        String[] names = { "Linear", "In", "Out", "Smooth", "Hold", "Back", "Bounce", "Elastic" };
        int chipsW = 0;
        for (String n : names)
            chipsW += this.font.width(n) + 10 + 3;
        int gw = 120, gh = 70;
        int pw = Math.max(gw + 16, Math.min(chipsW + 8, this.dockW - 12)) , ph = 0;
        int chipRows = 1, cxw = 0;
        for (String n : names) {
            int cw = this.font.width(n) + 10;
            if (cxw > 0 && cxw + cw > pw - 8) {
                chipRows++;
                cxw = 0;
            }
            cxw += cw + 3;
        }
        ph = 14 + chipRows * ROW + 4 + gh + 6 + 2 * (ROW + 1) + 2;
        int px = Mth.clamp(this.dockX + this.dockW - pw - 6, 4, this.width - pw - 4);
        int py = Math.max(4, this.dockY - ph - 4);
        this.tlCurvePX = px;
        this.tlCurvePY = py;
        this.tlCurvePW = pw;
        this.tlCurvePH = ph;
        panel(g, px, py, pw, ph);
        Hit bg = hit(px, py, pw, ph);
        bg.noUndo = true;
        bg.click = () -> {
        };
        String title = mixed ? "Curve: Mixed" : "Curve: " + tlEaseName(k.ease());
        g.drawString(this.font, ellipsize(title, pw - 10), px + 5, py + 3, TEXT, false);
        noteFit("curve title", px + 5, px + 5 + this.font.width(ellipsize(title, pw - 10)), px, px + pw);
        int cx = px + 4, cy = py + 14;
        for (int i = 0; i < names.length; i++) {
            String n = names[i];
            int cw = this.font.width(n) + 10;
            if (cx > px + 4 && cx + cw > px + pw - 4) {
                cx = px + 4;
                cy += ROW;
            }
            HologramTimeline.Ease e = switch (i) {
                case 0 -> HologramTimeline.Ease.LINEAR;
                case 1 -> HologramTimeline.Ease.EASE_IN;
                case 2 -> HologramTimeline.Ease.EASE_OUT;
                case 3 -> HologramTimeline.Ease.EASE_IN_OUT;
                case 4 -> HologramTimeline.Ease.HOLD;
                case 6 -> HologramTimeline.Ease.BOUNCE;
                case 7 -> HologramTimeline.Ease.ELASTIC;
                default -> HologramTimeline.Ease.CUBIC;
            };
            boolean back = i == 5;
            boolean on = !mixed && (back ? k.ease() == HologramTimeline.Ease.CUBIC && Math.abs(k.y1() - 1.56F) < 1.0E-3F
                    : k.ease() == e);
            chip(g, mx, my, cx, cy, cw, n, on, () -> {
                if (back)
                    tlSetEase(HologramTimeline.Ease.CUBIC, 0.34F, 1.56F, 0.64F, 1.0F, true);
                else
                    tlSetEase(e, k.x1(), k.y1(), k.x2(), k.y2(), true);
            }).tooltip = "Curve preset: " + n + (back ? " (overshoots, then settles)" : i == 6 ? " (lands and bounces)"
                    : i == 7 ? " (springs past, then settles)" : "");
            cx += cw + 3;
        }
        int gx = px + (pw - gw) / 2, gy = cy + ROW + 2;
        this.tlCurveGX = gx;
        this.tlCurveGY = gy;
        this.tlCurveGW = gw;
        this.tlCurveGH = gh;
        g.fill(gx, gy, gx + gw, gy + gh, WELL);
        outline(g, gx, gy, gw, gh, hair(0x30));
        float[] hd = tlHandles(k);
        if (this.activeDrag == null) {
            float lo = Math.min(-0.5F, Math.min(hd[1], hd[3])), hi = Math.max(1.5F, Math.max(hd[1], hd[3]));
            for (int i = 0; i <= 60; i++) {
                float v = HologramTimelineEval.ease(k.ease(), k.x1(), k.y1(), k.x2(), k.y2(), i / 60.0F);
                lo = Math.min(lo, v);
                hi = Math.max(hi, v);
            }
            this.tlCurveLo = lo < -0.5F ? lo - 0.1F : lo;
            this.tlCurveHi = hi > 1.5F ? hi + 0.1F : hi;
        }
        int y0 = tlCurveY(0.0F), y1 = tlCurveY(1.0F);
        g.fill(gx, y0, gx + gw, y0 + 1, hair(0x30));
        g.fill(gx, y1, gx + gw, y1 + 1, hair(0x30));
        int h1x = gx + Math.round(hd[0] * gw), h1y = tlCurveY(hd[1]);
        int h2x = gx + Math.round(hd[2] * gw), h2y = tlCurveY(hd[3]);
        tlLine(g, gx, y0, h1x, h1y, 0x80FFC44D);
        tlLine(g, gx + gw, y1, h2x, h2y, 0x80FFC44D);
        int prevX = gx, prevY = y0;
        for (int i = 1; i <= gw; i++) {
            float u = i / (float) gw;
            float v = HologramTimelineEval.ease(k.ease(), k.x1(), k.y1(), k.x2(), k.y2(), u);
            int yy = tlCurveY(v);
            tlLine(g, prevX, prevY, gx + i, yy, ACCENT);
            prevX = gx + i;
            prevY = yy;
        }
        for (int h = 0; h < 2; h++) {
            int hx = h == 0 ? h1x : h2x, hy = h == 0 ? h1y : h2y;
            boolean hover = Math.abs(mx - hx) <= 4 && Math.abs(my - hy) <= 4;
            g.fill(hx - 3, hy - 3, hx + 3, hy + 3, hover ? 0xFFFFFFFF : GOLD);
            Hit hh = hit(hx - 4, hy - 4, 9, 9);
            hh.tooltip = "Curve handle " + (h + 1) + String.format(Locale.ROOT, ": %.2f, %.2f. Drag to shape the curve",
                    hd[h * 2], hd[h * 2 + 1]) + (mixed ? " of this key only (curves differ)" : "");
            int which = h;
            hh.drag = (ax, ay) -> tlDragHandle(which, ax, ay);
        }
        // The four handle values as typeable chips: x clamps to 0..1, y to -2..3, like dragging.
        String[] vn = { "x1", "y1", "x2", "y2" };
        int chipW = (pw - 12) / 2;
        for (int i = 0; i < 4; i++) {
            int idx = i;
            int qx = px + 4 + (i % 2) * (chipW + 4), qy = gy + gh + 4 + (i / 2) * (ROW + 1);
            String label = vn[i] + " " + String.format(Locale.ROOT, "%.2f", hd[i]);
            Hit ch = chip(g, mx, my, qx, qy, chipW, label, false, () -> {
            });
            ch.tooltip = "Curve " + vn[i] + (i % 2 == 0 ? " (0 to 1)" : " (-2 to 3)") + ": double-click or right-click to type"
                    + (mixed ? " · changes this key only (curves differ)" : "");
            double lo = i % 2 == 0 ? 0.0 : -2.0, hi = i % 2 == 0 ? 1.0 : 3.0;
            tlTyped(g, ch, "Curve " + vn[i], new Num(lo, hi, hd[idx], v -> tlCurveSetHandle(idx, (float) v), false), true);
        }
    }

    /** Typed handle value: same rule as dragging (mixed: the primary key only; shared: every selected key). No undo here. */
    private void tlCurveSetHandle(int idx, float v) {
        HologramTimeline tl = tlBase();
        TlRef kr = tlCurveRef(tl);
        HologramTimeline.Key k = kr == null ? null : tlFind(tl, kr);
        if (k == null)
            return;
        float[] hd = tlHandles(k);
        hd[idx] = idx % 2 == 0 ? Mth.clamp(v, 0.0F, 1.0F) : Mth.clamp(v, -2.0F, 3.0F);
        tlCurveCommit(tl, kr, hd, tlCurveMixed(tl));
    }

    private void tlCurveCommit(HologramTimeline tl, TlRef kr, float[] hd, boolean mixed) {
        if (mixed)
            tlApply(tlEdit(tl, List.of(kr), o -> new HologramTimeline.Key(o.time(), o.value(), HologramTimeline.Ease.CUBIC,
                    hd[0], hd[1], hd[2], hd[3])), false);
        else
            tlSetEase(HologramTimeline.Ease.CUBIC, hd[0], hd[1], hd[2], hd[3], false);
    }

    /** Dev checks: the primary key's curve handles x1, y1, x2, y2, or null with no curve popover key. */
    @Nullable
    public float[] devCurveHandles() {
        HologramTimeline tl = tlBase();
        TlRef kr = tlCurveRef(tl);
        HologramTimeline.Key k = kr == null ? null : tlFind(tl, kr);
        return k == null ? null : tlHandles(k);
    }

    /** Dev checks: every selected key's handles (x1, y1, x2, y2 each), in selection order. */
    public List<float[]> devSelectedCurves() {
        HologramTimeline tl = tlBase();
        List<float[]> out = new ArrayList<>();
        for (TlRef r : tlSelection(tl)) {
            HologramTimeline.Key k = tlFind(tl, r);
            if (k != null && r.prop() != HologramTimeline.Prop.VISIBLE)
                out.add(tlHandles(k));
        }
        return out;
    }

    private int tlCurveY(float v) {
        float c = Mth.clamp(v, this.tlCurveLo, this.tlCurveHi);
        return this.tlCurveGY + Math.round((this.tlCurveHi - c) / (this.tlCurveHi - this.tlCurveLo) * this.tlCurveGH);
    }

    /** Set on a handle press: the selection's curves differed, so this drag reshapes only the primary key. */
    private boolean tlCurveDragMixed;

    /**
     * Moves one curve handle to screen point (ax, ay); the easing becomes CUBIC. When every selected key shares one
     * curve all of them follow; when they differ ("Mixed") only the key the popover was opened from does, and the
     * others keep their own handles. The press already pushed the drag's one undo step.
     */
    private void tlDragHandle(int which, double ax, double ay) {
        HologramTimeline tl = tlBase();
        TlRef kr = tlCurveRef(tl);
        HologramTimeline.Key k = kr == null ? null : tlFind(tl, kr);
        if (k == null)
            return;
        if (this.tlDragPress)
            this.tlCurveDragMixed = tlCurveMixed(tl);
        float hx = (float) Mth.clamp((ax - this.tlCurveGX) / this.tlCurveGW, 0.0, 1.0);
        float hy = (float) (this.tlCurveHi - (ay - this.tlCurveGY) / this.tlCurveGH * (this.tlCurveHi - this.tlCurveLo));
        hy = Mth.clamp(Math.round(hy * 100.0F) / 100.0F, -2.0F, 3.0F);
        hx = Math.round(hx * 100.0F) / 100.0F;
        float[] hd = tlHandles(k);
        hd[which * 2] = hx;
        hd[which * 2 + 1] = hy;
        tlCurveCommit(tl, kr, hd, this.tlCurveDragMixed);
    }

    private static void tlLine(GuiGraphics g, int x0, int y0, int x1, int y1, int color) {
        int n = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
        for (int i = 0; i <= n; i++) {
            int x = x0 + (n == 0 ? 0 : (x1 - x0) * i / n), y = y0 + (n == 0 ? 0 : (y1 - y0) * i / n);
            g.fill(x, y, x + 1, y + 1, color);
        }
    }

    // ---- inline exact entry

    private EditBox tlEnsureBox() {
        if (this.tlBox == null) {
            this.tlBox = new PlainEditBox(this.font, 0, 0, 60, 10, Component.literal("timeline value")).setShadowless(true);
            this.tlBox.setBordered(false);
            this.tlBox.setMaxLength(12);
            this.tlBox.setTextColor(TEXT);
            this.tlBox.visible = false;
        }
        if (!children().contains(this.tlBox))
            addRenderableWidget(this.tlBox);
        return this.tlBox;
    }

    private void tlOpenBox(int field) {
        HologramTimeline tl = tlBase();
        List<TlRef> sel = tlSelection(tl);
        HologramTimeline.Key k = tlSelKey(tl);
        if (sel.isEmpty() || k == null)
            return;
        EditBox box = tlEnsureBox();
        float first = Float.MAX_VALUE;
        for (TlRef r : sel)
            first = Math.min(first, r.time());
        HologramTimeline.Prop p = tlSelProp(sel);
        String text = field == 0 ? String.format(Locale.ROOT, "%.3f", first).replaceAll("0+$", "").replaceAll("\\.$", "")
                : p == HologramTimeline.Prop.TINT ? String.format(Locale.ROOT, "%06X", ((int) k.value()) & 0xFFFFFF)
                : p == HologramTimeline.Prop.VISIBLE ? (k.value() >= 0.5F ? "1" : "0")
                : String.format(Locale.ROOT, "%.3f", k.value()).replaceAll("0+$", "").replaceAll("\\.$", "");
        this.tlBoxField = field;
        box.setValue(text);
        box.moveCursorToEnd(false);
        box.setHighlightPos(0);
        setFocused(box);
        box.setFocused(true);
    }

    /** Puts the box over its chip; called after the tool rows are laid out. */
    private void tlPlaceBox(GuiGraphics g) {
        if (this.tlBoxField < 0 || this.tlBox == null)
            return;
        String prefix = this.tlBoxField == 0 ? "Key time:" : "Key value:";
        Hit chipHit = null;
        for (Hit h : this.hits)
            if (h.tooltip != null && h.tooltip.startsWith(prefix))
                chipHit = h;
        if (chipHit == null) {
            tlCloseBox();
            return;
        }
        this.tlBox.setX(chipHit.x + 3);
        this.tlBox.setY(chipHit.y + 3);
        this.tlBox.setWidth(Math.max(30, chipHit.w - 4));
        // The box draws after the panel (widgets render last): cover the chip's label under it.
        g.fill(chipHit.x + 1, chipHit.y + 1, chipHit.x + chipHit.w - 1, chipHit.y + chipHit.h - 1, WELL);
        // Same red border as the sliders' number box when the text is not something Enter could apply.
        boolean bad = tlBoxValue(this.tlBox.getValue()) == null;
        outline(g, chipHit.x, chipHit.y, chipHit.w, chipHit.h, bad ? NUM_BAD : ACCENT);
        this.tlBox.setTextColor(bad ? NUM_BAD : TEXT);
        this.tlBoxShown = true;
    }

    private void tlCloseBox() {
        this.tlBoxField = -1;
        if (this.tlBox != null) {
            this.tlBox.setFocused(false);
            if (getFocused() == this.tlBox)
                setFocused(null);
        }
    }

    /**
     * What the open box's text means, or null when Enter cannot apply it: a time or number in the sliders' own format
     * ({@link #parseNumber}: "1,5", "2s", "45°"), a hex colour for a tint, on/off for visibility.
     */
    @Nullable
    private Float tlBoxValue(String raw) {
        String s = raw.trim();
        if (this.tlBoxField == 0) {
            Double t = parseNumber(s.endsWith("s") ? s.substring(0, s.length() - 1) : s);
            return t == null ? null : t.floatValue();
        }
        HologramTimeline.Prop p = tlSelProp(tlSelection(tlBase()));
        if (p == HologramTimeline.Prop.TINT) {
            String h = s.startsWith("#") ? s.substring(1) : s;
            if (!h.matches("[0-9A-Fa-f]{1,6}"))
                return null;
            return (float) (Integer.parseInt(h, 16) & 0xFFFFFF);
        }
        if (p == HologramTimeline.Prop.VISIBLE) {
            String l = s.toLowerCase(Locale.ROOT);
            if (l.equals("on") || l.equals("1") || l.equals("true") || l.equals("yes"))
                return 1.0F;
            if (l.equals("off") || l.equals("0") || l.equals("false") || l.equals("no"))
                return 0.0F;
            return null;
        }
        Double v = parseNumber(s);
        return v == null ? null : v.floatValue();
    }

    /** Enter in the box: a time moves the selection there as a block; a value sets every selected key. */
    private void tlCommitBox() {
        if (this.tlBox == null || this.tlBoxField < 0)
            return;
        String s = this.tlBox.getValue().trim();
        int field = this.tlBoxField;
        tlCloseBox();
        HologramTimeline tl = tlBase();
        List<TlRef> sel = tlSelection(tl);
        if (sel.isEmpty())
            return;
        this.tlBoxField = field; // tlBoxValue reads which field the text is for
        Float parsed = tlBoxValue(s);
        this.tlBoxField = -1;
        if (parsed == null) {
            toast("Not a " + (field == 0 ? "time" : "value") + ": " + s);
            return;
        }
        if (field == 0) {
            float first = Float.MAX_VALUE;
            for (TlRef r : sel)
                first = Math.min(first, r.time());
            float t = Mth.clamp(parsed, 0.0F, tlLength());
            if (Math.abs(t - parsed) > 1.0E-6F)
                toast("Key time limited to " + trimNumber(t) + " s");
            tlNudge(t - first, true);
            return;
        }
        HologramTimeline.Prop p = tlSelProp(sel);
        if (p == null)
            return;
        // Clamped like a key the editor makes itself: a typed scale of -3 or an offset of 99999 used to go straight in.
        float v = Mth.clamp(parsed, p.min(), p.max());
        if (p != HologramTimeline.Prop.TINT && p != HologramTimeline.Prop.VISIBLE && Math.abs(v - parsed) > 1.0E-6F)
            toast("Key value limited to " + trimNumber(v));
        tlSetValue(v);
    }

    /** Keys while the strip is open; true when consumed. Runs before the Creator's own shortcuts. */
    private boolean tlKeyPressed(int key, int mods) {
        boolean ctrl = (mods & GLFW.GLFW_MOD_CONTROL) != 0;
        boolean shift = (mods & GLFW.GLFW_MOD_SHIFT) != 0;
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (this.tlMenu != null) {
                this.tlMenu = null;
                return true;
            }
            if (this.tlCurveOpen) {
                this.tlCurveOpen = false;
                return true;
            }
            if (this.tlCurves) {
                this.tlCurves = false;
                return true;
            }
            tlSetOpen(false);
            return true;
        }
        if (key == GLFW.GLFW_KEY_SPACE) {
            tlTogglePlay();
            return true;
        }
        if (key == GLFW.GLFW_KEY_K) {
            tlKey();
            return true;
        }
        // , and . jump between keys; with Shift they step one game tick (0.05 s). Home / End: start / end of the clip.
        if (key == GLFW.GLFW_KEY_COMMA || key == GLFW.GLFW_KEY_PERIOD) {
            int dir = key == GLFW.GLFW_KEY_PERIOD ? 1 : -1;
            if (shift)
                tlJump(Mth.clamp(tlNow() + dir * 0.05, 0.0, tlLength()));
            else
                tlJumpKey(dir);
            return true;
        }
        if (key == GLFW.GLFW_KEY_HOME || key == GLFW.GLFW_KEY_END) {
            tlJump(key == GLFW.GLFW_KEY_HOME ? 0.0 : tlLength());
            return true;
        }
        HologramTimeline tl = tlBase();
        boolean any = !tlSelection(tl).isEmpty();
        if (key == GLFW.GLFW_KEY_DELETE || key == GLFW.GLFW_KEY_BACKSPACE) {
            // With the strip open, Delete only ever deletes keys: falling through would remove the selected part.
            if (any)
                tlDeleteSelection();
            else
                toast("No key selected · close the timeline to delete parts");
            return true;
        }
        if (ctrl && key == GLFW.GLFW_KEY_C && any) {
            tlCopy();
            return true;
        }
        if (ctrl && key == GLFW.GLFW_KEY_V && !tlClipboard.isEmpty()) {
            tlPaste();
            return true;
        }
        if ((key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT) && any) {
            float step = shift ? 0.01F : tlSnapStep() > 0.0F ? tlSnapStep() : 0.05F;
            tlNudge(key == GLFW.GLFW_KEY_LEFT ? -step : step, true);
            return true;
        }
        return false;
    }

    /** A click while the "+ Track" popover is open: outside it (and its toggles) closes it and is consumed. */
    private boolean tlMenuClickOutside(double mx, double my) {
        if (this.tlMenu == null)
            return false;
        if (mx >= this.tlMenuX && mx < this.tlMenuX + this.tlMenuW && my >= this.tlMenuY && my < this.tlMenuY + this.tlMenuH)
            return false;
        for (Hit h : this.hits)
            if (h.tooltip != null && h.tooltip.startsWith("+ Track") && h.contains(mx, my))
                return false;
        this.tlMenu = null;
        return true;
    }

    // ---- dev hooks for HologramTimelineCheck / HologramTimeline2Check ----

    public boolean devTimelineOpen() {
        return this.tlOpen;
    }

    @Nullable
    public HologramTimeline devTimeline() {
        return this.editor.creatorTimeline();
    }

    public double devTimelineTime() {
        return tlNow();
    }

    /** The selected column's time, else the earliest picked key's; NaN when nothing is selected. */
    public float devSelectedKeyTime() {
        if (!Float.isNaN(this.tlSelTime) || this.tlPicked.isEmpty())
            return this.tlSelTime;
        float t = Float.MAX_VALUE;
        for (TlRef r : this.tlPicked)
            t = Math.min(t, r.time());
        return t;
    }

    /** How many single keys are selected. */
    public int devSelectedKeyCount() {
        return tlSelection(tlBase()).size();
    }

    /** Hold Shift for the strip's clicks and drags (box select, Shift-click, free drags). */
    public static void devShift(boolean on) {
        devShift = on;
    }

    private static boolean devCtrl;

    /** Dev checks: pretend Ctrl is held (timeline zoom). */
    public static void devCtrl(boolean on) {
        devCtrl = on;
    }

    /** Dev checks: one wheel notch over the control under {@code prefix}, at fraction {@code frac} of its width. */
    public boolean devWheel(String prefix, double d, double frac) {
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            Hit h = this.hits.get(i);
            if (h.tooltip != null && h.tooltip.startsWith(prefix) && h.wheel != null) {
                double cx = h.x + frac * h.w, cy = h.y + h.h / 2.0;
                return h.contains(cx, cy) && mouseScrolled(cx, cy, 0, d);
            }
        }
        return false;
    }

    /** Dev checks: middle-button drag across the control under {@code prefix} from one width fraction to another. */
    public boolean devMiddleDrag(String prefix, double fromFrac, double toFrac) {
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            Hit h = this.hits.get(i);
            if (h.tooltip != null && h.tooltip.startsWith(prefix)) {
                double cy = h.y + h.h / 2.0, x0 = h.x + fromFrac * h.w, x1 = h.x + toFrac * h.w;
                if (!mouseClicked(x0, cy, 2) || !this.tlPanning)
                    return false;
                mouseDragged(x1, cy, 2, x1 - x0, 0);
                mouseReleased(x1, cy, 2);
                return true;
            }
        }
        return false;
    }

    /** Dev checks: picks the Grab card, exactly what clicking it on the start or add cards runs. */
    public boolean devGrab() {
        pickCard(CARD_GRAB);
        return true;
    }

    /** Presses a key with modifiers through keyPressed, as the keyboard would. */
    public boolean devKey(int key, int mods) {
        return keyPressed(key, 0, mods);
    }

    /** Types one character through charTyped, as the keyboard would after the key press. */
    public boolean devChar(char c) {
        return charTyped(c, 0);
    }

    /** Dev checks: the "···" menu's entries in order; a caption is "[Edit]". */
    public List<String> devBarMenu() {
        List<String> out = new ArrayList<>();
        if (!this.barMenu)
            return out;
        for (MenuItem it : barMenuItems())
            out.add(it.isCaption() ? "[" + it.label() + "]" : it.label());
        return out;
    }

    /** Dev checks: the "···" menu is open, and how far down it is scrolled / how far it can scroll. */
    public boolean devBarMenuOpen() {
        return this.barMenu;
    }

    public int devBarMenuScroll() {
        return this.barMenuScroll;
    }

    /** Dev checks: the menu's rectangle (x, y, w, h) while open. */
    public int[] devBarMenuRect() {
        return this.barMenu ? new int[] { this.barMenuX, this.barMenuY, this.barMenuW, this.barMenuH } : null;
    }

    /** Dev checks: opens or closes a drawer section by enum name (its header has no tooltip to click by). */
    public static void devSetSection(String name, boolean open) {
        Section s = Section.valueOf(name);
        if (open)
            collapsed.remove(s);
        else
            collapsed.add(s);
    }

    /** Dev checks: is the root drawer section ATTACH / PATH open? */
    public static boolean devSectionOpen(String name) {
        return !collapsed.contains(Section.valueOf(name));
    }

    /** Dev checks: the styles panel's search box has focus. */
    public boolean devLookSearchFocused() {
        return this.lookSearch.isFocused();
    }

    /** Dev checks: the styles search text. */
    public String devLookSearchText() {
        return this.lookSearch.getValue();
    }

    /** Types into the focused inline time/value box (replacing what is there) and presses Enter or Esc. */
    public boolean devTypeBox(String text, boolean enter) {
        if (this.tlBox == null || !this.tlBox.isFocused())
            return false;
        this.tlBox.setValue(text);
        return keyPressed(enter ? GLFW.GLFW_KEY_ENTER : GLFW.GLFW_KEY_ESCAPE, 0, 0);
    }

    public boolean devBoxOpen() {
        return this.tlBox != null && this.tlBox.isFocused() && this.tlBoxField >= 0;
    }

    /** Dev checks: the inline time/value box's text is something Enter could not apply (drawn red). */
    public boolean devBoxInvalid() {
        return this.tlBox != null && this.tlBoxField >= 0 && tlBoxValue(this.tlBox.getValue()) == null;
    }

    /** Dev checks: the part row's right-click menu is open. */
    public boolean devCtxMenuOpen() {
        return this.ctxMenu != null;
    }

    /** Dev checks: the curve popover's graph range (low, high), which grows to show handles outside -0.5..1.5. */
    public float[] devCurveRange() {
        return new float[] { this.tlCurveLo, this.tlCurveHi };
    }

    /** Dev checks: how many undo steps the editor holds. */
    public int devUndoDepth() {
        return this.editor.creatorUndoDepth();
    }

    public void devSnapMode(int mode) {
        tlSnapMode = Mth.clamp(mode, 0, TL_SNAPS.length - 1);
    }

    public float devSnapStep() {
        return tlSnapStep();
    }

    public boolean devZoomed() {
        return tlZoomed();
    }

    public float[] devView() {
        return new float[] { tlV0(), tlV1() };
    }

    public boolean devGameClock() {
        return this.tlGameClock;
    }

    /** Scrolls the strip's lane list so row {@code rows} is the first one shown (clamped when drawn). */
    public void devTlScroll(int rows) {
        this.tlScroll = Math.max(0, rows);
    }

    public void devExpand(HologramTimeline.TargetKind kind, String id, boolean open) {
        if (open)
            tlExpanded.add(kind.name() + ":" + id);
        else
            tlExpanded.remove(kind.name() + ":" + id);
    }

    /** Replaces the selected target's effect stack through the same bridge as the drawer (reorder, sliders). */
    public void devSetEffects(List<HologramEffect> effects) {
        this.editor.creatorPushUndo(); // the drawer controls push undo on press
        this.editor.creatorSetEffects(effects);
    }

    public List<HologramEffect> devEffects() {
        return this.editor.creatorEffects();
    }

    public boolean devCurveOpen() {
        return this.tlCurveOpen;
    }

    // ---- dev hooks: value curves view and resizable strip

    public boolean devCurves() {
        return this.tlCurves;
    }

    /** The curves drawn last frame (empty while the lanes show). */
    public List<DevPlot> devPlots() {
        return List.copyOf(this.tlPlots);
    }

    public List<DevDot> devDots() {
        return List.copyOf(this.tlDots);
    }

    /** The graph's rectangle {x, y, w, h}. */
    public int[] devGraph() {
        return new int[] { this.tlGraphX, this.tlGraphY, this.tlGraphW, this.tlGraphH };
    }

    /** Which curve is shown alone (prop name + ":" + effect), or null for all. */
    @Nullable
    public String devSolo() {
        return this.tlSolo == null ? null : tlPlotKey(this.tlSolo.prop(), this.tlSolo.effect());
    }

    /** The strip's rectangle {x, y, w, h}. */
    public int[] devStrip() {
        return new int[] { this.dockX, this.dockY, this.dockW, this.dockH };
    }

    /** The strip's smallest and tallest height right now. */
    public int[] devStripLimits() {
        return new int[] { this.tlMinH, this.tlMaxH };
    }

    /** The parts list's rectangle {x, y, w, h}, and the drawer's {x, y, w, h} (w 0 = none). */
    public int[] devPartsRect() {
        return new int[] { this.leftX, this.panelTop, this.leftW, this.partsH };
    }

    public int[] devDrawerRect() {
        return new int[] { this.rightX, this.panelTop, this.rightW, this.panelBottom - this.panelTop };
    }

    /** Whether the gizmo's pivot test treats {@code (x, y)} as covered (the strip's rows are). */
    public boolean devGizmoCovered(int x, int y) {
        return gizmoCovered(x, y);
    }

    public int devGripHeight() {
        return tlHeightPx;
    }

    /** Forgets the session's strip height so the next layout reloads it from the prefs file. */
    public static void devForgetHeight() {
        tlHeightPx = -1;
    }

    /**
     * Drags the strip's top edge until the strip is {@code height} tall, through the real mouse path (press on the
     * grip, move, release). Returns false when the grip was not drawn.
     */
    public boolean devGripDrag(int height) {
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            Hit h = this.hits.get(i);
            if (h.tooltip != null && h.tooltip.startsWith("Resize:") && h.drag != null) {
                double cx = h.x + h.w / 2.0, cy = h.y + h.h / 2.0;
                double ty = cy - (height - this.dockH);
                mouseClicked(cx, cy, 0);
                mouseDragged(cx, ty, 0, 0, 0);
                mouseReleased(cx, ty, 0);
                return true;
            }
        }
        return false;
    }

    /** The grip's hit rectangle {x, y, w, h}, or null when it is not drawn. */
    @Nullable
    public int[] devGripRect() {
        for (Hit h : this.hits)
            if (h.tooltip != null && h.tooltip.startsWith("Resize:"))
                return new int[] { h.x, h.y, h.w, h.h };
        return null;
    }

    /**
     * Presses the dot of curve ({@code prop}, {@code effect}) at {@code time}, then drags it so its value becomes
     * {@code toValue} and/or its time {@code toSeconds} (NaN keeps that axis), releases. Uses the range the graph
     * was drawn with; returns false when no such dot is on screen.
     */
    public boolean devDragDot(HologramTimeline.Prop prop, int effect, float time, double toSeconds, double toValue) {
        DevPlot plot = null;
        for (DevPlot p : this.tlPlots)
            if (p.prop() == prop && p.effect() == effect)
                plot = p;
        for (DevDot d : this.tlDots) {
            if (d.prop() != prop || d.effect() != effect || Math.abs(d.time() - time) > 5.0E-4F)
                continue;
            double tx = Double.isNaN(toSeconds) ? d.x() : tlX(toSeconds);
            double ty = d.y();
            if (!Double.isNaN(toValue) && plot != null) {
                double n = (toValue - plot.lo()) / (plot.hi() - plot.lo());
                int plotTop = this.tlGraphY + 4, plotH = Math.max(1, this.tlGraphH - 8);
                ty = plotTop + (1.0 - n) * plotH;
            }
            mouseClicked(d.x(), d.y(), 0);
            mouseDragged(tx, ty, 0, 0, 0);
            mouseReleased(tx, ty, 0);
            return true;
        }
        return false;
    }

    /** Clicks the topmost control whose tooltip starts with {@code start} and contains {@code needle}. */
    public boolean devClickMatching(String start, String needle) {
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            Hit h = this.hits.get(i);
            if (h.tooltip != null && h.tooltip.startsWith(start) && h.tooltip.contains(needle)) {
                double cx = h.x + h.w / 2.0, cy = h.y + h.h / 2.0;
                if (!h.contains(cx, cy))
                    return false;
                mouseClicked(cx, cy, 0);
                mouseReleased(cx, cy, 0);
                return true;
            }
        }
        return false;
    }

    /** Presses a dot and releases without moving it (selects it). */
    public boolean devClickDot(HologramTimeline.Prop prop, int effect, float time) {
        for (DevDot d : this.tlDots)
            if (d.prop() == prop && d.effect() == effect && Math.abs(d.time() - time) < 5.0E-4F) {
                mouseClicked(d.x(), d.y(), 0);
                mouseReleased(d.x(), d.y(), 0);
                return true;
            }
        return false;
    }

    /** True when any control drawn last frame has a tooltip containing {@code needle} (not cut like devTooltips). */
    public boolean devHasTooltip(String needle) {
        for (Hit h : this.hits)
            if (h.tooltip != null && h.tooltip.contains(needle))
                return true;
        return false;
    }

    /** True while the selected keys' curves differ (the popover's "Mixed"). */
    public boolean devCurveMixed() {
        return tlCurveMixed(tlBase());
    }

    public boolean devMenuOpen() {
        return this.tlMenu != null;
    }

    /** Drags the box over the lanes from clip time {@code t0} to {@code t1}, covering every row on screen. */
    public boolean devBoxSelect(double t0, double t1) {
        Hit lane = null;
        Hit lastLane = null;
        for (Hit h : this.hits)
            if (h.tooltip != null && h.tooltip.startsWith("Lane: ")) {
                if (lane == null)
                    lane = h;
                lastLane = h;
            }
        if (lane == null)
            return false;
        double x0 = tlX(t0), x1 = tlX(t1);
        double y0 = lane.y + 1, y1 = lastLane.y + lastLane.h - 1;
        boolean was = devShift;
        devShift = true;
        try {
            mouseClicked(x0, y0, 0);
            mouseDragged(x1, y1, 0, 0, 0);
            mouseReleased(x1, y1, 0);
        } finally {
            devShift = was;
        }
        return true;
    }

    /** Drags curve handle {@code which} (0, 1) to curve coordinates (x 0..1, y) through the mouse path. */
    public boolean devDragHandle(int which, float hx, float hy) {
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            Hit h = this.hits.get(i);
            if (h.tooltip != null && h.tooltip.startsWith("Curve handle " + (which + 1))) {
                double cx = h.x + h.w / 2.0, cy = h.y + h.h / 2.0;
                double tx = this.tlCurveGX + hx * this.tlCurveGW;
                double ty = this.tlCurveGY + (this.tlCurveHi - hy) / (this.tlCurveHi - this.tlCurveLo) * this.tlCurveGH;
                mouseClicked(cx, cy, 0);
                mouseDragged(tx, ty, 0, 0, 0);
                mouseReleased(tx, ty, 0);
                return true;
            }
        }
        return false;
    }

    /** Tooltips of every control drawn last frame (diagnostics for a failed dev click). */
    public List<String> devTooltips() {
        List<String> out = new ArrayList<>();
        for (Hit h : this.hits)
            if (h.tooltip != null)
                out.add(h.tooltip.length() > 24 ? h.tooltip.substring(0, 24) : h.tooltip);
        return out;
    }

    public void devSelectLayer(int index) {
        this.editor.creatorSelectLayer(index);
    }

    @Nullable
    public String devToast() {
        return this.toast != null && System.currentTimeMillis() < this.toastUntil ? this.toast : null;
    }

    /** Drags the key whose tooltip starts with {@code prefix} to clip time {@code seconds}, through the mouse path. */
    public boolean devDragKey(String prefix, double seconds) {
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            Hit h = this.hits.get(i);
            if (h.tooltip != null && h.tooltip.startsWith(prefix) && h.drag != null) {
                double cx = h.x + h.w / 2.0, cy = h.y + h.h / 2.0;
                double tx = tlX(seconds);
                mouseClicked(cx, cy, 0);
                mouseReleased(cx, cy, 0);
                mouseClicked(cx, cy, 0);
                mouseDragged(tx, cy, 0, 0, 0);
                mouseReleased(tx, cy, 0);
                return true;
            }
        }
        return false;
    }

    private static void diamond(GuiGraphics g, int cx, int cy, int color) {
        for (int d = 0; d <= 3; d++)
            g.fill(cx - 3 + d, cy - d, cx + 4 - d, cy + d + 1, color);
    }

    // ---------------------------------------------------------------- drawing primitives

    private Hit hit(int x, int y, int w, int h) {
        Hit hit = new Hit(x, y, w, h);
        hit.clipTop = this.hitClipTop;
        hit.clipBottom = this.hitClipBottom;
        this.hits.add(hit);
        return hit;
    }

    private void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, PANEL_BG);
        outline(g, x, y, w, h, PANEL_BORDER);
    }

    private static void outline(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }

    private Hit button(GuiGraphics g, int mx, int my, int x, int y, int w, int h, String label, boolean active,
                       boolean enabled, Runnable onClick) {
        noteChip("button " + label, label, x, w, y);
        boolean hover = enabled && mx >= x && mx < x + w && my >= y && my < y + h;
        g.fill(x, y, x + w, y + h, active ? ACCENT_FILL : (hover ? SURFACE_HOT : SURFACE));
        outline(g, x, y, w, h, active ? ACCENT : (hover ? hair(0x60) : hair(0x25)));
        int color = !enabled ? FAINT : (active ? ACTIVE_TEXT : TEXT);
        g.drawString(this.font, label, x + (w - this.font.width(label)) / 2, y + (h - 8) / 2, color, false);
        Hit hit = hit(x, y, w, h);
        if (enabled)
            hit.click = onClick;
        return hit;
    }

    /**
     * Deletes the whole hologram, but only on a second click within {@link #DELETE_ARM_MS}:
     * the Creator sits next to Done and Cancel, and a stray click must not throw away a finished hologram.
     */
    private void deleteButton(GuiGraphics g, int mx, int my, int x, int y, int w, int h) {
        boolean armed = System.currentTimeMillis() < this.deleteArmedUntil;
        boolean hover = mx >= x && mx < x + w && my >= y && my < y + h;
        g.fill(x, y, x + w, y + h, armed ? 0xFFB3261E : (hover ? 0xFF5A1F1F : SURFACE));
        outline(g, x, y, w, h, armed || hover ? DANGER : hair(0x25));
        String label = armed ? "Sure?" : "Del";
        int color = armed ? 0xFFFFFFFF : (hover ? DANGER_SOFT : DANGER);
        g.drawString(this.font, label, x + (w - this.font.width(label)) / 2, y + (h - 8) / 2, color, false);
        Hit hit = hit(x, y, w, h);
        hit.tooltip = armed ? "Click again to delete this hologram" : "Delete this hologram (click twice)";
        hit.click = () -> {
            if (System.currentTimeMillis() < this.deleteArmedUntil)
                this.editor.deleteAndClose();
            else
                this.deleteArmedUntil = System.currentTimeMillis() + DELETE_ARM_MS;
        };
    }

    private Hit primaryButton(GuiGraphics g, int mx, int my, int x, int y, int w, int h, String label, Runnable onClick) {
        boolean hover = mx >= x && mx < x + w && my >= y && my < y + h;
        g.fill(x, y, x + w, y + h, hover ? ACCENT_HOT : ACCENT);
        g.drawString(this.font, label, x + (w - this.font.width(label)) / 2, y + (h - 8) / 2, ON_ACCENT, false);
        Hit hit = hit(x, y, w, h);
        hit.click = onClick;
        return hit;
    }

    private void iconButton(GuiGraphics g, int mx, int my, int x, int y, int w, int h, String glyph, boolean enabled,
                            String tooltip, Runnable onClick) {
        boolean hover = enabled && mx >= x && mx < x + w && my >= y && my < y + h;
        g.fill(x, y, x + w, y + h, hover ? SURFACE_HOT : SURFACE);
        g.drawString(this.font, glyph, x + (w - this.font.width(glyph)) / 2 + 1, y + (h - 8) / 2 + 1,
                enabled ? (hover ? ACCENT : TEXT) : FAINT, false);
        Hit hit = hit(x, y, w, h);
        hit.tooltip = tooltip;
        if (enabled)
            hit.click = onClick;
    }

    private Hit chip(GuiGraphics g, int mx, int my, int x, int y, int w, String label, boolean on, Runnable onClick) {
        noteChip("chip " + label, label, x, w, y);
        boolean hover = mx >= x && mx < x + w && my >= y && my < y + ROW;
        g.fill(x, y, x + w, y + ROW - 1, on ? ACCENT_BG : (hover ? SURFACE_HOT : SURFACE));
        outline(g, x, y, w, ROW - 1, on ? ACCENT : (hover ? hair(0x50) : hair(0x20)));
        String text = this.font.plainSubstrByWidth(label, w - 4);
        g.drawString(this.font, text, x + (w - this.font.width(text)) / 2, y + 3, on ? ACCENT : TEXT, false);
        Hit hit = hit(x, y, w, ROW - 1);
        hit.click = onClick;
        return hit;
    }

    private int slider(GuiGraphics g, int mx, int my, int x, int y, int w, String label, String value, float t,
                       int color, boolean compact, DoubleConsumer set, DoubleConsumer wheel, String tooltip) {
        return slider(g, mx, my, x, y, w, label, value, t, color, compact, set, wheel, tooltip, null);
    }

    /**
     * Label, value and a draggable bar on one row. Returns the next row's y. With {@code num} the value text can be
     * typed: double-click it, or right-click it or the bar, and a box opens on it ({@link #commitNumber}).
     */
    private int slider(GuiGraphics g, int mx, int my, int x, int y, int w, String label, String value, float t,
                       int color, boolean compact, DoubleConsumer set, DoubleConsumer wheel, String tooltip,
                       @Nullable Num num) {
        int labelW = Math.max(compact ? 38 : 34, this.font.width(label) + 6);
        String key = num == null ? null : label + "|" + x + "|" + y;
        boolean editing = key != null && key.equals(this.numKey);
        g.drawString(this.font, label, x, y + 3, MUTED, false);
        int vw = this.font.width(value);
        if (!editing)
            g.drawString(this.font, value, x + w - vw, y + 3, TEXT, false);
        int bx = x + labelW;
        int bw = w - labelW - vw - 6;
        Runnable open = num == null ? null : () -> openNumber(key, label, num);
        if (bw > 8) {
            bar(g, bx, y + 6, bw, t, 0.0F, color);
            Hit h = hit(bx - 3, y, bw + 6, ROW - 1);
            h.drag = (ax, ay) -> set.accept(Mth.clamp((ax - bx) / bw, 0.0, 1.0));
            h.wheel = wheel;
            h.tooltip = tooltip;
            if (open != null)
                h.rightClick = open;
        }
        if (num != null) {
            Hit vh = hit(x + w - vw - 2, y, vw + 2, ROW - 1);
            vh.noUndo = true;
            vh.numLabel = label;
            vh.wheel = wheel;
            vh.tooltip = label + ": double-click or right-click to type a number";
            vh.rightClick = open;
            vh.click = () -> {
                long now = System.currentTimeMillis();
                if (key.equals(this.lastNumClick) && now - this.lastNumClickMs < 400L) {
                    this.lastNumClick = "";
                    open.run();
                } else {
                    this.lastNumClick = key;
                    this.lastNumClickMs = now;
                }
            };
            if (editing) {
                // The shared box sits over the value: red border while the text is not a number.
                this.numShown = true;
                this.numActive = num;
                int bw2 = Math.max(vw + 12, 50);
                int bx2 = x + w - bw2;
                boolean bad = parseNumber(this.numberBox.getValue()) == null;
                g.fill(bx2, y, x + w, y + ROW - 1, WELL);
                outline(g, bx2, y, bw2, ROW - 1, bad ? NUM_BAD : ACCENT);
                this.numberBox.setX(bx2 + 3);
                this.numberBox.setY(y + 3);
                this.numberBox.setWidth(bw2 - 6);
                this.numberBox.setTextColor(bad ? NUM_BAD : TEXT);
            }
        }
        return y + ROW;
    }

    private static void bar(GuiGraphics g, int x, int y, int w, float t, float zero, int color) {
        t = Mth.clamp(t, 0.0F, 1.0F);
        g.fill(x, y - 1, x + w, y + 2, SURFACE_HOT);
        int z = x + Math.round(zero * w);
        int k = x + Math.round(t * w);
        g.fill(Math.min(z, k), y - 1, Math.max(z, k), y + 2, color);
        g.fill(k - 2, y - 3, k + 2, y + 4, 0xFFFFFFFF);
    }

    private static void scrollbar(GuiGraphics g, int x, int y, int h, int scroll, int max) {
        g.fill(x, y, x + 2, y + h, hair(0x20));
        int thumb = Math.max(12, h * h / (h + max));
        int ty = y + (int) ((h - thumb) * (scroll / (float) max));
        g.fill(x, ty, x + 2, ty + thumb, hair(0x90));
    }

    private void label(GuiGraphics g, String text, int x, int y, int w, int color) {
        String t = this.font.plainSubstrByWidth(text, w);
        g.drawString(this.font, t, x + (w - this.font.width(t)) / 2, y, color, false);
    }

    /** Text at 3/4 size, centred on {@code cx}. */
    private void small(GuiGraphics g, String text, int cx, int y, int color) {
        g.pose().pushPose();
        g.pose().translate(cx, y, 0);
        g.pose().scale(0.75F, 0.75F, 1.0F);
        g.drawString(this.font, text, -this.font.width(text) / 2, 0, color, false);
        g.pose().popPose();
    }

    private void drawLookTile(GuiGraphics g, int x, int y, int w, int h, int c1, int c2, boolean stripes, boolean rainbow,
                              boolean hover) {
        if (rainbow) {
            for (int i = 0; i < w; i++)
                g.fill(x + i, y, x + i + 1, y + h, Mth.hsvToRgb(i / (float) w, 0.65F, 0.95F) | 0xFF000000);
        } else if (stripes) {
            g.fill(x, y, x + w, y + h, c2);
            for (int yy = y; yy < y + h; yy += 3)
                g.fill(x, yy, x + w, Math.min(yy + 1, y + h), c1);
        } else {
            for (int i = 0; i < w; i++)
                g.fill(x + i, y, x + i + 1, y + h, lerpColour(c1, c2, i / (float) Math.max(1, w - 1)));
        }
        outline(g, x, y, w, h, hover ? ACCENT : hair(0x40));
    }

    private void drawLayerIcon(GuiGraphics g, HologramLayer layer, int x, int y) {
        ItemStack icon = ItemStack.EMPTY;
        switch (layer.kind()) {
            case BLOCK -> {
                var block = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.tryParse(layer.id())).orElse(null);
                if (block != null)
                    icon = new ItemStack(block.asItem());
            }
            case ITEM -> {
                var item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.tryParse(layer.id())).orElse(null);
                if (item != null && item != Items.AIR)
                    icon = new ItemStack(item);
            }
            case ENTITY -> {
                var type = BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.tryParse(layer.id())).orElse(null);
                SpawnEggItem egg = type == null ? null : SpawnEggItem.byId(type);
                icon = egg != null ? new ItemStack(egg) : new ItemStack(Items.ARMOR_STAND);
            }
            case PARTICLE -> {
                g.drawString(this.font, "✧", x + 4, y + 4, GOLD, false);
                return;
            }
            case STRUCTURE -> {
                g.drawString(this.font, "⊞", x + 4, y + 4, ACCENT, false);
                return;
            }
            case IMAGE -> {
                g.drawString(this.font, "I", x + 6, y + 4, ACCENT, false);
                return;
            }
            case MODEL -> {
                g.drawString(this.font, "M", x + 5, y + 4, ACCENT, false);
                return;
            }
            case FX -> {
                g.drawString(this.font, "✦", x + 4, y + 4, GOLD, false);
                return;
            }
            case PIXEL -> {
                g.drawString(this.font, "▦", x + 4, y + 4, GOLD, false);
                return;
            }
            case CIRCLE -> {
                g.drawString(this.font, "◎", x + 4, y + 4, ACCENT, false);
                return;
            }
            case TEXT -> {
                g.drawString(this.font, "T", x + 6, y + 4, GOLD, false);
                return;
            }
            case LIGHT -> {
                g.drawString(this.font, "☀", x + 4, y + 4, 0xFFFFE680, false);
                return;
            }
            case LENS, RIPPLE, HAZE, VORTEX, CHROMA, GLITCH, ZOOM, FROST, TINT, KALEIDO, PIXELATE, SHIMMER, CAUSTICS, SCANNER, RAIN, SHIELD, LIGHTNING, VHS, GODRAYS, SONAR, FLARE, MIST, AURORA, STARFIELD, BUBBLE, RIFT, AETHER, ARC, ENCHANT, ORRERY, ORB, HELIX, HYPERCUBE, SLINGRING, SPARKS, SKYBOX -> {
                String glyph = HologramLens.glyph(layer.kind());
                g.drawString(this.font, glyph, x + 4, y + 4, 0xFF000000 | HologramLens.color(layer), false);
                return;
            }
        }
        if (icon.isEmpty()) {
            g.drawString(this.font, "▣", x + 4, y + 4, MUTED, false);
            return;
        }
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(0.875F, 0.875F, 1.0F);
        g.renderItem(icon, 0, 0);
        g.pose().popPose();
    }

    private static int lerpColour(int a, int b, float t) {
        int ar = a >> 16 & 0xFF, ag = a >> 8 & 0xFF, ab = a & 0xFF;
        int br = b >> 16 & 0xFF, bg = b >> 8 & 0xFF, bb = b & 0xFF;
        return 0xFF000000 | Math.round(ar + (br - ar) * t) << 16 | Math.round(ag + (bg - ag) * t) << 8
                | Math.round(ab + (bb - ab) * t);
    }

    /** A 128px hue/saturation disc at full value; brightness is applied with the shader colour when drawn. */
    private static void ensureWheelTexture() {
        if (wheelReady)
            return;
        NativeImage img = new NativeImage(128, 128, true);
        for (int py = 0; py < 128; py++) {
            for (int px = 0; px < 128; px++) {
                double dx = px + 0.5 - 64.0;
                double dy = 64.0 - (py + 0.5);
                double r = Math.sqrt(dx * dx + dy * dy) / 64.0;
                if (r > 1.0) {
                    img.setPixelRGBA(px, py, 0);
                    continue;
                }
                float h = (float) ((Math.atan2(dy, dx) / (Math.PI * 2) + 1.0) % 1.0);
                int rgb = Mth.hsvToRgb(h, (float) r, 1.0F);
                // Soft 1px edge so the disc doesn't look jagged at GUI scale 2.
                int a = r > 0.985 ? (int) (255 * (1.0 - r) / 0.015) : 255;
                int red = rgb >> 16 & 0xFF, green = rgb >> 8 & 0xFF, blue = rgb & 0xFF;
                img.setPixelRGBA(px, py, (a << 24) | (blue << 16) | (green << 8) | red); // ABGR
            }
        }
        Minecraft.getInstance().getTextureManager().register(WHEEL_TEX, new DynamicTexture(img));
        wheelReady = true;
    }

    // ---------------------------------------------------------------- dev-check hooks

    /** The editor behind this screen, for dev checks. */
    public HologramScreen editor() {
        return this.editor;
    }

    /**
     * Dev checks: press the control whose tooltip starts with {@code prefix} through the real mouse path, at the
     * centre of its hit box from the last frame. Returns false when nothing on screen matches.
     */
    public boolean devClick(String prefix, int button) {
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            Hit h = this.hits.get(i);
            if (h.tooltip != null && h.tooltip.startsWith(prefix)) {
                double cx = h.x + h.w / 2.0;
                double cy = h.y + h.h / 2.0;
                if (!h.contains(cx, cy))
                    return false; // scrolled out of view: a user could not click it either
                mouseClicked(cx, cy, button);
                mouseReleased(cx, cy, button);
                return true;
            }
        }
        return false;
    }

    /** Dev checks: drag the control under {@code prefix} to fraction {@code t} of its width (sliders). */
    public boolean devDrag(String prefix, double t) {
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            Hit h = this.hits.get(i);
            if (h.tooltip != null && h.tooltip.startsWith(prefix) && h.drag != null) {
                double cy = h.y + h.h / 2.0;
                mouseClicked(h.x + 1, cy, 0);
                mouseDragged(h.x + t * h.w, cy, 0, 0, 0);
                mouseReleased(h.x + t * h.w, cy, 0);
                return true;
            }
        }
        return false;
    }

    /**
     * Dev checks: scroll the inspector so the control under {@code prefix} is in view (takes effect next frame).
     * Returns false when no such control exists.
     */
    public boolean devReveal(String prefix) {
        for (Hit h : this.hits) {
            if (h.tooltip != null && h.tooltip.startsWith(prefix)) {
                int mid = (h.clipTop == Integer.MIN_VALUE ? 0 : (h.clipTop + h.clipBottom) / 2);
                if (h.clipTop != Integer.MIN_VALUE && !(h.y >= h.clipTop && h.y + h.h <= h.clipBottom))
                    this.rightScroll = Math.max(0, this.rightScroll + (h.y + h.h / 2) - mid);
                return true;
            }
        }
        return false;
    }

    private void openPictures() {
        openPictures(null);
    }

    /**
     * Change picture / model: the library swaps part {@code sel}'s content in place, so its place, size, effects,
     * group and timeline stay. Switching between picture and model resets the kind-specific settings.
     */
    private void openReplacePictures(int sel) {
        if (this.minecraft == null)
            return;
        this.minecraft.setScreen(new HologramAssetScreen(this.editor, this, null).replacer((id, model) -> {
            HologramLayer.Kind kind = model ? HologramLayer.Kind.MODEL : HologramLayer.Kind.IMAGE;
            this.editor.creatorPushUndo();
            this.editor.creatorUpdateLayer(sel, l -> l.kind() == kind ? l.withContent(kind, id, l.props(), l.data())
                    : l.withContent(kind, id, Map.of(), new net.minecraft.nbt.CompoundTag()));
            toast(model ? "Model changed" : "Picture changed");
        }));
    }

    private void openPictures(String firstImport) {
        if (this.minecraft != null)
            this.minecraft.setScreen(new HologramAssetScreen(this.editor, this, firstImport));
    }

    /** A file dragged onto the window: open the picture library and upload it. */
    @Override
    public void onFilesDrop(java.util.List<java.nio.file.Path> files) {
        if (!files.isEmpty() && this.editor.creatorLayers().size() < HologramLayer.MAX_LAYERS)
            openPictures(files.get(0).toString());
    }

    /** Dev checks: read and write the target through the bridge (it is package-private). */
    public String devGizmoMode() {
        return String.valueOf(this.editor.creatorGizmoMode());
    }

    public boolean devRootSelected() {
        return this.editor.creatorRootSelected();
    }

    public float devPlace(int i) {
        return this.editor.creatorPlace(i);
    }

    public void devSetPlace(int i, float v) {
        this.editor.creatorSetPlace(i, v);
    }

    public float devTargetScale() {
        return this.editor.creatorTargetScale();
    }

    public void devSetTargetScale(float v) {
        this.editor.creatorSetTargetScale(v);
    }

    public int devLayerCount() {
        return this.editor.creatorLayers().size();
    }

    /** Dev checks: free width between the two panels. */
    public int devFreeWidth() {
        return this.rightX - (this.leftX + this.leftW);
    }

    /** Dev checks: collapse or open every inspector section. */
    public void devCollapseAll(boolean collapse) {
        stretchOpen = !collapse;
        collapsed.clear();
        if (collapse)
            collapsed.addAll(EnumSet.allOf(Section.class));
    }

    /** Dev checks: scroll the inspector to its end, so lower sections are on screen. */
    public void devScrollRight(int pixels) {
        this.rightScroll = Math.max(0, pixels);
    }

    // ---- dev hooks for HologramGroupsCheck ----

    public List<HologramGroup> devGroups() {
        return this.editor.creatorGroups();
    }

    public List<HologramLayer> devLayers() {
        return this.editor.creatorLayers();
    }

    @Nullable
    public String devSelectedGroup() {
        return this.editor.creatorSelectedGroup();
    }

    public boolean devGroupSoloed(String gid) {
        return this.editor.creatorGroupSoloed(gid);
    }

    public void devRenamePart(int li) {
        startRenamePart(li);
    }

    public boolean devRenaming() {
        return renaming() && this.groupBox.isFocused();
    }

    /** Dev checks: type into the focused rename box through the real key path, then press Enter. */
    public void devTypeRename(String text) {
        this.groupBox.setValue("");
        for (char c : text.toCharArray())
            charTyped(c, 0);
        keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0);
    }

    /** Dev checks: scroll the parts list (rows). */
    public void devPartsScroll(int rows) {
        this.partsScroll = Math.max(0, rows);
    }

    /**
     * Dev checks: press on the control under {@code fromPrefix}, drag in steps to the centre of the one under
     * {@code toPrefix} and release there, through the real mouse path. Returns false when either is not on screen.
     */
    public boolean devDragTo(String fromPrefix, String toPrefix) {
        this.lastHeaderClick = ""; // dev clicks come faster than a person double-clicks
        return devDragToAt(fromPrefix, toPrefix, 0.5);
    }

    /** Like {@link #devDragTo} but releases at fraction {@code frac} (0 top .. 1 bottom) of the target's height. */
    public boolean devDragToAt(String fromPrefix, String toPrefix, double frac) {
        Hit from = null, to = null;
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            Hit h = this.hits.get(i);
            if (h.tooltip == null)
                continue;
            if (from == null && h.tooltip.startsWith(fromPrefix))
                from = h;
            if (to == null && h.tooltip.startsWith(toPrefix))
                to = h;
        }
        if (from == null || to == null)
            return false;
        double fx = from.x + from.w / 2.0, fy = from.y + from.h / 2.0;
        double tx = to.x + to.w / 2.0, ty = to.y + to.h * frac;
        mouseClicked(fx, fy, 0);
        for (int s = 1; s <= 6; s++)
            mouseDragged(fx + (tx - fx) * s / 6.0, fy + (ty - fy) * s / 6.0, 0, 0, 0);
        mouseReleased(tx, ty, 0);
        return true;
    }

    // ---- dev hooks for HologramTypedCheck ----

    /**
     * Dev checks: open the number box on the {@code nth} (0-based, drawing order) slider labelled {@code label} that is
     * on screen, with a right click or a double click on its value text, through the real mouse path.
     */
    public boolean devOpenNumber(String label, int nth, boolean rightClick) {
        int seen = 0;
        for (Hit h : this.hits) {
            if (!label.equals(h.numLabel))
                continue;
            if (seen++ != nth)
                continue;
            double cx = h.x + h.w / 2.0;
            double cy = h.y + h.h / 2.0;
            if (!h.contains(cx, cy))
                return false; // scrolled out of view: a user could not click it either
            if (rightClick) {
                mouseClicked(cx, cy, 1);
                mouseReleased(cx, cy, 1);
            } else {
                for (int i = 0; i < 2; i++) {
                    mouseClicked(cx, cy, 0);
                    mouseReleased(cx, cy, 0);
                }
            }
            return true;
        }
        return false;
    }

    /** Dev checks: scroll the inspector so the {@code nth} slider labelled {@code label} is in view (next frame). */
    public boolean devRevealNumber(String label, int nth) {
        int seen = 0;
        for (Hit h : this.hits) {
            if (!label.equals(h.numLabel))
                continue;
            if (seen++ != nth)
                continue;
            if (h.clipTop != Integer.MIN_VALUE && !(h.y >= h.clipTop && h.y + h.h <= h.clipBottom))
                this.rightScroll = Math.max(0, this.rightScroll + (h.y + h.h / 2) - (h.clipTop + h.clipBottom) / 2);
            return true;
        }
        return false;
    }

    /** Dev checks: append a default effect of {@code type} to the selected target and return its index. */
    public int devAddEffect(HologramEffect.Type type) {
        List<HologramEffect> cur = new ArrayList<>(this.editor.creatorEffects());
        cur.add(HologramEffect.of(type));
        this.editor.creatorSetEffects(cur);
        return cur.size() - 1;
    }

    /** Dev checks: expand the stack row of effect {@code index} (what a click on its name does). */
    public void devExpandEffect(int index) {
        this.expanded = index;
    }

    public void devSelectRoot() {
        this.editor.creatorSelectRoot();
    }

    /** Dev checks: how many sliders labelled {@code label} are on screen with a typeable value. */
    public int devNumberSliders(String label) {
        int n = 0;
        for (Hit h : this.hits)
            if (label.equals(h.numLabel) && h.contains(h.x + h.w / 2.0, h.y + h.h / 2.0))
                n++;
        return n;
    }

    public boolean devNumberOpen() {
        return this.numKey != null && this.numberBox.isFocused();
    }

    public String devNumberText() {
        return this.numberBox.getValue();
    }

    public String devNumberLabel() {
        return this.numKey == null ? "" : this.numLabel;
    }

    /** True while the open box holds text that is not a number (drawn with the red border). */
    public boolean devNumberInvalid() {
        return this.numKey != null && parseNumber(this.numberBox.getValue()) == null;
    }

    /** Dev checks: replace the open box's text, one real key char at a time. */
    public void devNumberType(String text) {
        this.numberBox.setValue("");
        for (char c : text.toCharArray())
            charTyped(c, 0);
    }

    public boolean devNumberKey(int glfwKey) {
        return keyPressed(glfwKey, 0, 0);
    }

    // ---- dev hooks for HologramSimpleECheck ----

    /** Dev checks: pretend Shift/Ctrl is held for part-row presses. */
    public static void devMultiKey(boolean on) {
        devMultiKey = on;
    }

    /** The drawn list row of part {@code layerIndex}: rows are listed in part order, so same-named parts count off in turn. */
    @Nullable
    private Hit partRowHit(int layerIndex) {
        List<HologramLayer> layers = this.editor.creatorLayers();
        if (layerIndex < 0 || layerIndex >= layers.size())
            return null;
        String name = layers.get(layerIndex).shortName();
        String prefix = "Part: " + name;
        int nth = 0;
        for (PartRow row : partRows(layers, this.editor.creatorGroups())) {
            if (row.layer == layerIndex)
                break;
            if (row.layer >= 0 && layers.get(row.layer).shortName().equals(name))
                nth++;
        }
        List<Hit> rows = new ArrayList<>();
        for (Hit h : this.hits)
            if (h.tooltip != null && h.tooltip.startsWith(prefix) && h.drag != null)
                rows.add(h);
        return rows.isEmpty() ? null : rows.get(Math.min(nth, rows.size() - 1));
    }

    @Nullable
    private Hit groupRowHit(String gid) {
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            Hit h = this.hits.get(i);
            if (h.tooltip == null || h.drag == null || !h.tooltip.startsWith("Group: "))
                continue;
            for (HologramGroup cand : this.editor.creatorGroups())
                if (cand.id().equals(gid) && h.tooltip.startsWith("Group: " + cand.name() + " ("))
                    return h;
        }
        return null;
    }

    /**
     * Dev checks: press (and release) the list row of part {@code layerIndex} through the real mouse path, holding
     * Shift/Ctrl when {@code multi}. False when its row is not on screen.
     */
    private static int devMouseX = -1, devMouseY = -1;

    /** Dev checks: put the (virtual) mouse over part {@code layerIndex}'s row; false when the row is not on screen. */
    public boolean devHoverPart(int layerIndex) {
        Hit h = partRowHit(layerIndex);
        if (h == null)
            return false;
        devMouseX = h.x + h.w / 2;
        devMouseY = h.y + h.h / 2;
        return true;
    }

    /** Dev checks: put the (virtual) mouse over the header of group {@code gid}. */
    public boolean devHoverGroup(String gid) {
        for (DropRow r : this.dropRows)
            if (r.layer() < 0 && gid.equals(r.group())) {
                devMouseX = r.x() + r.w() / 2;
                devMouseY = r.y() + r.h() / 2;
                return true;
            }
        return false;
    }

    /** Dev checks: swap part {@code index}'s id (same kind), e.g. to draw every pixel effect once. */
    public void devSetLayerId(int index, String id) {
        this.editor.creatorUpdateLayer(index, l -> l.withContent(l.kind(), id, l.props(), l.data()));
    }

    public static void devHoverOff() {
        devMouseX = devMouseY = -1;
    }

    /** Dev checks: width of {@code text} in the font this screen draws with now. */
    public int devFontWidth(String text) {
        return this.font.width(text);
    }

    public boolean devSmoothFont() {
        return this.font != this.minecraft.font;
    }

    public boolean devClickPart(int layerIndex, boolean multi) {
        return devPressPart(layerIndex, multi, 0);
    }

    /** Same with a mouse button: 1 = right-click (removes the part, or the whole selection when the row is part of one). */
    public boolean devPressPart(int layerIndex, boolean multi, int button) {
        this.lastHeaderClick = ""; // dev clicks come faster than a person double-clicks
        Hit h = partRowHit(layerIndex);
        if (h == null)
            return false;
        double cx = h.x + h.w / 2.0, cy = h.y + h.h / 2.0;
        if (!h.contains(cx, cy))
            return false;
        boolean before = devMultiKey;
        devMultiKey = multi;
        try {
            mouseClicked(cx, cy, button);
            mouseReleased(cx, cy, button);
        } finally {
            devMultiKey = before;
        }
        return true;
    }

    /** Dev checks: press part {@code layerIndex}'s row, drag in steps onto group {@code gid}'s header and release there. */
    public boolean devDragPartToGroup(int layerIndex, String gid) {
        this.lastHeaderClick = ""; // dev clicks come faster than a person double-clicks
        Hit from = partRowHit(layerIndex), to = groupRowHit(gid);
        if (from == null || to == null)
            return false;
        double fx = from.x + from.w / 2.0, fy = from.y + from.h / 2.0, tx = to.x + to.w / 2.0, ty = to.y + to.h / 2.0;
        mouseClicked(fx, fy, 0);
        for (int st = 1; st <= 6; st++)
            mouseDragged(fx + (tx - fx) * st / 6.0, fy + (ty - fy) * st / 6.0, 0, 0, 0);
        mouseReleased(tx, ty, 0);
        return true;
    }

    /** Dev checks: the kind chips the banner row offers ("Text (1)", "Block (2)", "Group (1)"), the shown one first marked with *. */
    public List<String> devKindChips() {
        List<String> out = new ArrayList<>();
        for (HologramScreen.KindChip c : this.editor.creatorKindChips())
            out.add(c.label() + (c.current() ? "*" : ""));
        return out;
    }

    /** Dev checks: press a group header (by group id) through the real mouse path; false when it is not listed. */
    public boolean devClickGroup(String gid, boolean multi) {
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            Hit h = this.hits.get(i);
            if (h.tooltip == null || h.drag == null || !h.tooltip.startsWith("Group: "))
                continue;
            HologramGroup grp = null;
            for (HologramGroup cand : this.editor.creatorGroups())
                if (cand.id().equals(gid))
                    grp = cand;
            if (grp == null || !h.tooltip.startsWith("Group: " + grp.name() + " ("))
                continue;
            double cx = h.x + h.w / 2.0, cy = h.y + h.h / 2.0;
            if (!h.contains(cx, cy))
                continue;
            boolean before = devMultiKey;
            devMultiKey = multi;
            try {
                mouseClicked(cx, cy, 0);
                mouseReleased(cx, cy, 0);
            } finally {
                devMultiKey = before;
            }
            return true;
        }
        return false;
    }

    /** Dev checks: whether the group is in the selection. */
    public boolean devGroupSelected(String gid) {
        return this.editor.creatorGroupSelected(gid);
    }

    /** Dev checks: the "Editing N ..." banner the last frame drew in the dock ({@code dock}) or drawer, or null. */
    @Nullable
    public String devBanner(boolean dock) {
        return this.drawnBanners.get(dock ? "dock banner" : "drawer banner");
    }

    /** Dev checks: true when a control drawn last frame has a tooltip starting with {@code start} that carries the "~" hint. */
    public boolean devHint(String start) {
        for (Hit h : this.hits)
            if (h.tooltip != null && h.tooltip.startsWith(start))
                return h.tooltip.contains("the selected items differ");
        return false;
    }

    /** Dev checks: true when a control drawn last frame has a tooltip starting with {@code start}. */
    public boolean devHasTooltipStart(String start) {
        for (Hit h : this.hits)
            if (h.tooltip != null && h.tooltip.startsWith(start))
                return true;
        return false;
    }

    /** Dev checks: the "Applies to N of M parts" line the last frame drew in the drawer, or null. */
    @Nullable
    public String devAppliesLine() {
        return this.drawnApplies;
    }

    /** Dev checks: press the effect tile for {@code type} (LOOK FX and motion tiles) through the real mouse path. */
    public boolean devClickTile(HologramEffect.Type type) {
        return devClickTile(type, 0);
    }

    /** Button 1 on a motion tile removes that motion. */
    public boolean devClickTile(HologramEffect.Type type, int button) {
        return devClick(describe(type) + "  ·", button);
    }

    /** Dev checks: scrolls the drawer to the tile of an effect or motion. */
    public boolean devRevealTile(HologramEffect.Type type) {
        return devReveal(describe(type) + "  ·");
    }

    /** Dev checks: the selection count shown in the PARTS header. */
    public int devSelectionCount() {
        return this.editor.creatorSelectionCount();
    }

    /** Dev checks: true when the hidden-handles chip was drawn this frame. */
    public boolean devGizmoChipShown() {
        return this.gizmoChipShown;
    }

    /** Dev checks: click the hidden-handles chip through the real mouse path. */
    public boolean devClickGizmoChip() {
        if (!this.gizmoChipShown)
            return false;
        double cx = this.gizmoChipX + this.gizmoChipW / 2.0, cy = this.gizmoChipY + 7;
        mouseClicked(cx, cy, 0);
        mouseReleased(cx, cy, 0);
        return true;
    }

    /** Dev checks: true when {@link #gizmoCovered} says a handle here would be hidden. */
    public boolean devGizmoCovered(double x, double y) {
        return gizmoCovered(x, y);
    }

    /** Dev checks: true when (x, y) is on a panel, the bar or the dock (a click there belongs to it). */
    public boolean devInsidePanel(double x, double y) {
        return insidePanels(x, y);
    }

    /** Dev checks: the primary selected part's index, or -1. */
    public int devSelectedLayerIndex() {
        return this.editor.creatorSelectedLayer();
    }

    /** Dev checks: true when part {@code index} is in the selection (primary or picked with Shift/Ctrl). */
    public boolean devPartSelected(int index) {
        return this.editor.creatorSelectionHas(index);
    }

    /** Dev checks (mutation): turn the handle clip off, as before this fix, to prove the panel check can fail. */
    public static void devGizmoClipOff(boolean off) {
        HologramGizmo.devClipOff = off;
    }

    // ---- dev hooks for HologramSimpleDCheck ----

    /** Dev checks: screen point of a gizmo handle of the selected target, or null (see {@link HologramGizmo#devPoint}). */
    @Nullable
    public int[] devGizmoPoint(int axis, double v) {
        double[] p = this.editor.creatorGizmoPoint(axis, v);
        return p == null ? null : new int[] { (int) Math.round(p[0]), (int) Math.round(p[1]) };
    }

    /** Dev checks: true when a click here lands on the world (not on a panel, the bar or the dock). */
    public boolean devOverWorld(double x, double y) {
        return overWorld(x, y);
    }

    // ---- dev hooks for HologramSimpleJCheck ----

    /** Dev checks: the part a world click at (x, y) would pick, or -1. */
    public int devPickAt(double x, double y) {
        return pickAt(x, y);
    }

    /** Dev checks: a left click on the world through the real mouse path (press and release at one point). */
    public void devWorldClick(double x, double y, boolean multi) {
        boolean before = devMultiKey;
        devMultiKey = multi;
        try {
            mouseClicked(x, y, 0);
            mouseReleased(x, y, 0);
        } finally {
            devMultiKey = before;
        }
    }

    /** Dev checks: the part the world hover outlined in the last frame (-1 = none). */
    public int devWorldHoverPart() {
        return this.worldHoverPart;
    }

    /** Dev checks: the gizmo number readout the last frame drew (null = none), and the text the gizmo would show now. */
    @Nullable
    public String devReadoutShown() {
        return this.readoutShown;
    }

    @Nullable
    public String devReadoutNow() {
        return this.editor.creatorGizmoReadout();
    }

    /** Dev checks: screen point of the middle of part {@code index}'s box, or null. */
    @Nullable
    public int[] devPartScreen(int index) {
        return this.editor.creatorPartScreen(index, this.width, this.height);
    }

    public boolean devPartLocked(int index) {
        return this.editor.creatorPartLocked(index);
    }

    /** Dev checks: the lock toggle of part {@code index} (what the icon and the menu entry call). */
    public void devToggleLocked(int index) {
        this.editor.creatorToggleLocked(index);
    }

    public int devArrangeCount() {
        return this.editor.creatorArrangeCount();
    }

    public boolean devAlign(int axis, int mode) {
        return this.editor.creatorAlign(axis, mode);
    }

    public boolean devDistribute(int axis) {
        return this.editor.creatorDistribute(axis);
    }

    /** Dev checks: the labels of the open right-click menu, in order (empty when none). */
    public List<String> devMenuLabels() {
        List<String> out = new ArrayList<>();
        if (this.ctxMenu != null)
            for (MenuItem m : this.ctxMenu)
                out.add(m.label() + (m.enabled() ? "" : " (off)"));
        return out;
    }

    /** Dev checks: runs the entry of the open right-click menu with this label (the menu closes first, like a click). */
    public boolean devMenuPick(String label) {
        if (this.ctxMenu == null)
            return false;
        for (MenuItem m : new ArrayList<>(this.ctxMenu))
            if (m.label().equals(label) && m.enabled()) {
                List<MenuItem> before = this.ctxMenu;
                this.ctxMenu = null;
                m.run().run();
                return before != null;
            }
        return false;
    }

    /** Dev checks: x, y, w, h of the readout label drawn last frame (valid while {@link #devReadoutShown} is not null). */
    public int[] devReadoutRect() {
        return this.readoutRect.clone();
    }

    /** Dev checks: x, y, w, h of the open right-click menu's box. */
    public int[] devMenuRect() {
        return new int[] { this.ctxX - 1, this.ctxY - 1, this.ctxW + 2, this.ctxH + 2 };
    }

    /** Dev checks: put the (virtual) mouse at a point of the world. */
    public static void devMouseAt(int x, int y) {
        devMouseX = x;
        devMouseY = y;
    }

    /** Dev checks: set part {@code index}'s offset (no undo step). */
    public void devSetPartOffset(int index, float x, float y, float z) {
        this.editor.creatorUpdateLayerOnly(index, l -> l.withOffset(x, y, z));
    }

    /** Dev checks: opens the right-click menu of a part, as the real right-click on its row does. */
    public void devOpenPartMenu(int li) {
        this.lastMouseX = this.width * 0.5;
        this.lastMouseY = this.height * 0.4;
        openPartMenu(li);
    }

    /** Dev checks: true while the part right-click menu is open. */
    public boolean devPartMenuOpen() {
        return this.ctxMenu != null;
    }

    private static boolean devAlt;

    private boolean altHeld() {
        return devAlt || hasAltDown();
    }

    /** Dev checks: hold/release virtual Alt for Alt+drag crop handles. */
    public static void devAlt(boolean down) {
        devAlt = down;
    }

    /** Dev checks: screen point of a local-space crop handle on the primary layer (axis 0..2, maxSide true=+, false=-). */
    @Nullable
    public int[] devCropHandlePoint(int axis, boolean maxSide, double v) {
        double[] p = this.editor.creatorCropHandlePoint(axis, maxSide, v);
        return p == null ? null : new int[] { (int) Math.round(p[0]), (int) Math.round(p[1]) };
    }

    /** Dev checks: press the left button at a point through the real path; true when a handle drag began. */
    public boolean devGizmoPress(double x, double y) {
        mouseClicked(x, y, 0);
        return this.editor.creatorGizmoDragging();
    }

    public void devGizmoMove(double x, double y) {
        mouseDragged(x, y, 0, 0, 0);
    }

    public void devGizmoRelease(double x, double y) {
        mouseReleased(x, y, 0);
    }

    public boolean devGizmoDragging() {
        return this.editor.creatorGizmoDragging();
    }

    /** Dev checks: Esc through the real key path. */
    public boolean devEscape() {
        return keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0);
    }

    /** Dev checks: open or close the colour popover; it closes by itself next frame when no colour control is drawn. */
    public void devColourPopover(boolean open) {
        this.colourPop = open;
        this.hsvSource = -1;
    }

    public boolean devColourPopoverOpen() {
        return this.colourPop;
    }

    /** Dev checks: the colour wheel's current hue (0..1), saturation and brightness. */
    public float[] devHsv() {
        return new float[] { this.hue, this.sat, this.val };
    }

    /** Dev checks: left-click an empty spot of the inspector panel (no control there), through the real mouse path. */
    public boolean devClickAway() {
        for (int y = this.panelTop + 6; y < this.panelBottom - 4; y += 3) {
            for (int x = this.rightX + 3; x < this.rightX + this.rightW - 3; x += 5) {
                boolean free = true;
                for (Hit h : this.hits)
                    if (h.contains(x, y)) {
                        free = false;
                        break;
                    }
                if (free && insidePanels(x, y) && !this.numberBox.isMouseOver(x, y)) {
                    mouseClicked(x, y, 0);
                    mouseReleased(x, y, 0);
                    return true;
                }
            }
        }
        return false;
    }
}
