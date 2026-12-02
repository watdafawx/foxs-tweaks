package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.hologram.HologramAudioMod;
import dev.watdafawx.foxstweaks.hologram.HologramEffect;
import dev.watdafawx.foxstweaks.hologram.HologramGroup;
import dev.watdafawx.foxstweaks.hologram.HologramImage;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramNetwork;
import dev.watdafawx.foxstweaks.hologram.HologramOpenPayload;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.HologramStates;
import dev.watdafawx.foxstweaks.hologram.HologramStructure;
import dev.watdafawx.foxstweaks.hologram.HologramTimeline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;

/**
 * 3D-studio hologram editor with unified Layers & Groups, independent per-layer & per-group
 * animation/FX, solo editing, live multiplayer preview streaming, full Undo/Redo history, and
 * selection-driven 3D gizmos.
 */
public class HologramScreen extends Screen {
    // ---- Palette ----
    private static final int DIM = 0x1A000000;
    private static final int PANEL_BG = 0xE80D1117;
    private static final int PANEL_BORDER = 0x40FFFFFF;
    private static final int SURFACE = 0xFF161C24;
    private static final int SURFACE_HOT = 0xFF212B38;
    private static final int SURFACE_ACTIVE = 0x404CC9F0;
    private static final int SOLO_BG = 0x55FFB84D;
    private static final int SOLO_BORDER = 0xFFFFB84D;
    private static final int ACCENT = 0xFF4CC9F0;
    private static final int TEXT = 0xFFE8EDF5;
    private static final int MUTED = 0xFF8B97A8;
    private static final int DANGER_BG = 0x30FF4D5A;
    private static final int DANGER_HOT = 0x55FF4D5A;
    private static final int DANGER_TEXT = 0xFFFF7A85;
    private static final int AXIS_X = 0xFFFF5E6C;
    private static final int AXIS_Y = 0xFF5EE877;
    private static final int AXIS_Z = 0xFF5CA0FF;

    private static final int PANEL_H = 284;
    private static final int CELL = 18;
    private static final int GRID_ROWS = 5;
    private static final int LIST_ROW_H = 15;
    private static final int LIST_VISIBLE = 6;
    private static final int PROP_ROWS = 5;
    private static final int PROP_PITCH = 15;
    private static final int MAX_EFFECTS = HologramSpec.MAX_EFFECTS;
    private static final int MAX_HISTORY = 64;
    private static final long LIVE_SYNC_INTERVAL_MS = 100L;
    private static final String[] REVEAL_NAMES = { "Rise", "Pop", "Unfold", "Spin", "Drop", "Glitch" };

    public static final int TAB_LAYERS = 0;
    public static final int TAB_MAIN = 1;
    public static final int TAB_ANIMATE = 2;
    public static final int TAB_FX = 3;
    private static final String[] TAB_LABELS = { "Layers", "Main", "Anim", "FX" };

    public static final int PICK_BLOCKS = 0;
    public static final int PICK_ENTITIES = 1;
    public static final int PICK_PARTICLES = 2;
    public static final int PICK_ITEMS = 3;
    private static final String[] PICK_LABELS = { "Block", "Entity", "Particle" };

    private static final int[] TINT_COLORS = {
            0x66E0FF, 0xFF4D5A, 0x5CE67A, 0xFFD24D, 0xB86BFF, 0xFF6EC7, 0xFFFFFF, 0xFF8C3B, 0x4D88FF
    };

    private static List<Block> ALL_BLOCKS;
    private static List<EntityEntry> ALL_ENTITIES;
    private static List<String> ALL_PARTICLES;

    public enum TargetKind {
        ROOT,
        GROUP,
        LAYER
    }

    private record EntityEntry(EntityType<?> type, String id, String displayName, ItemStack icon) {
    }

    private record EditorSnapshot(
            float rootOx, float rootOy, float rootOz,
            float rootYaw, float rootPitch, float rootRoll, float rootScale,
            int renderDistance, float appearRadius, float appearSeconds, int appearStyle,
            List<HologramGroup> groups,
            List<HologramLayer> layers,
            @Nullable HologramTimeline timeline,
            @Nullable dev.watdafawx.foxstweaks.hologram.HologramAttach attach,
            @Nullable dev.watdafawx.foxstweaks.hologram.HologramPath path,
            TargetKind targetKind,
            int selectedLayer,
            @Nullable String selectedGroupId
    ) {
    }

    private record TreeRow(TargetKind kind, int layerIndex, @Nullable String groupId, boolean indented) {
    }

    private record NumControl(
            int x, int y, int w, int h,
            String prefix, int prefixColor,
            boolean isSlider,
            double min, double max, double step, double defaultVal,
            DoubleSupplier get, DoubleConsumer set,
            String suffix, int decimals
    ) {
        boolean hit(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }

        String formatVal(double v) {
            String fmt = decimals == 0 ? "%.0f" : (decimals == 1 ? "%.1f" : "%.2f");
            return String.format(Locale.ROOT, fmt, v) + suffix;
        }
    }

    private record FlatBtn(int x, int y, int w, int h, String label, boolean active, boolean danger,
                           boolean solo, boolean enabled, Runnable onClick) {
        FlatBtn(int x, int y, int w, int h, String label, boolean active, boolean danger,
                boolean enabled, Runnable onClick) {
            this(x, y, w, h, label, active, danger, false, enabled, onClick);
        }

        boolean hit(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    // ---- Identity & initial saved copy ----
    private final String id;
    private final BlockPos pos;
    private final int maxRenderDistance;
    @Nullable
    private final UUID owner;
    private final String ownerName;
    private final HologramSpec initialSpec;

    // ---- Live edited spec state ----
    private float rootOffsetX, rootOffsetY, rootOffsetZ;
    private float rootYaw, rootPitch, rootRoll;
    private float rootScale;
    private int renderDistance;
    private float appearRadius;
    private float appearSeconds;
    private int appearStyle;
    private List<HologramGroup> groups;
    private List<HologramLayer> layers;
    /** Edited only in the web editor; the Studio and Creator just carry it through to the save. */
    @Nullable
    private HologramTimeline timeline;
    @Nullable
    private dev.watdafawx.foxstweaks.hologram.HologramAttach attach;
    @Nullable
    private dev.watdafawx.foxstweaks.hologram.HologramPath path;

    // ---- Selection & Solo ----
    private TargetKind targetKind = TargetKind.LAYER;
    private int selectedLayer = 0;
    @Nullable
    private String selectedGroupId;
    private int soloLayerIndex = -1;
    @Nullable
    private String soloGroupId;

    // ---- UI state ----
    private int tab = TAB_MAIN;
    private int pickMode = PICK_BLOCKS;
    private boolean pickerCollapsed;
    private int scroll;
    private int layerScroll;
    private int fxScroll;
    private int animScroll;
    /** Animations copied from one layer/group, pasted onto another. Survives closing the editor. */
    private static List<HologramEffect> animClipboard = List.of();
    private boolean draggingScrollbar;

    private String pickedBlockId = "minecraft:glass";
    private String pickedEntityId = "";
    private String pickedParticleId = "minecraft:end_rod";

    private final HologramGizmo gizmo = new HologramGizmo();
    private final Deque<EditorSnapshot> undoStack = new ArrayDeque<>();
    private final Deque<EditorSnapshot> redoStack = new ArrayDeque<>();
    private boolean orbiting;
    private boolean panning;

    // Live multiplayer preview throttle
    private boolean liveDirty;
    private long lastLiveSyncMs;
    private boolean finalized; // true once Save or Delete sent (so onClose won't send CANCEL)

    // Active drag-scrub or slider drag
    @Nullable
    private NumControl activeNum;
    private double numDragStartX;
    private double numDragStartVal;
    private boolean numDragged;
    private boolean numUndoPushed;

    @Nullable
    private EditBox inlineBox;
    @Nullable
    private NumControl inlineControl;
    private EditBox search;

    // Computed layout
    private int leftX, leftW;
    private int rightX, rightW;
    private int top;
    private int gridCols = 8;

    private List<Block> filteredBlocks = List.of();
    private List<EntityEntry> filteredEntities = List.of();
    private List<String> filteredParticles = List.of();
    @Nullable
    private Block hoveredGridBlock;
    @Nullable
    private EntityEntry hoveredEntity;
    @Nullable
    private String hoveredParticle;
    private int hoveredItemY;

    private final List<NumControl> numControls = new ArrayList<>();
    private final List<FlatBtn> flatBtns = new ArrayList<>();

    public HologramScreen(HologramOpenPayload payload) {
        super(Component.translatable("screen.foxstweaks.hologram.title"));
        HologramSpec spec = payload.spec();
        this.initialSpec = spec;
        this.id = spec.id();
        this.pos = spec.pos();
        this.maxRenderDistance = Math.max(16, payload.maxRenderDistance());
        this.owner = spec.owner();
        this.ownerName = spec.ownerName();
        loadFromSpec(spec);
    }

    private void loadFromSpec(HologramSpec spec) {
        this.rootOffsetX = spec.offsetX();
        this.rootOffsetY = spec.offsetY();
        this.rootOffsetZ = spec.offsetZ();
        this.rootYaw = spec.yaw();
        this.rootPitch = spec.pitch();
        this.rootRoll = spec.roll();
        this.rootScale = spec.scale();
        this.renderDistance = Math.min(spec.renderDistance(), this.maxRenderDistance);
        this.appearRadius = spec.appearRadius();
        this.appearSeconds = spec.appearSeconds();
        this.appearStyle = spec.appearStyle();
        this.groups = new ArrayList<>(spec.groups());
        this.layers = new ArrayList<>(spec.layers());
        this.timeline = spec.timeline();
        this.attach = spec.attach();
        this.path = spec.path();
        if (this.layers.isEmpty())
            this.layers.add(HologramLayer.block("minecraft:stone", Map.of(), new CompoundTag()));

        this.targetKind = TargetKind.LAYER;
        this.selectedLayer = 0;
        this.selectedGroupId = null;
        syncPickerToSelection();
    }

    public static void open(HologramOpenPayload payload) {
        if (payload.spec() == null)
            return;
        HologramScreen editor = new HologramScreen(payload);
        Minecraft.getInstance().setScreen(HologramEditorPrefs.startInCreator() ? new HologramCreatorScreen(editor) : editor);
    }

    // ---------------------------------------------------------------- layout & lifecycle

    private int gridWidth() {
        return this.gridCols * CELL;
    }

    private int gridTop() {
        return this.top + 56;
    }

    private int gridHeight() {
        return GRID_ROWS * CELL;
    }

    private int scrollbarX() {
        return this.leftX + 8 + gridWidth() + 3;
    }

    @Override
    protected void init() {
        int gap = Math.max(96, this.width * 18 / 100);
        int remaining = Math.max(240, this.width - 16 - gap);
        this.rightW = Mth.clamp((int) (remaining * 0.54), 178, 232);
        int leftTarget = remaining - this.rightW;
        this.gridCols = Mth.clamp((leftTarget - 22) / CELL, 4, 8);
        this.leftW = this.gridCols * CELL + 22;

        this.leftX = 8;
        this.rightX = this.width - this.rightW - 8;
        this.top = Math.max(24, (this.height - PANEL_H) / 2);

        this.search = new EditBox(this.font, this.leftX + 8, this.top + 38, this.leftW - 16, 13,
                Component.literal("Search"));
        this.search.setBordered(false);
        this.search.setTextColor(TEXT);
        updateSearchHint();
        this.search.setResponder(text -> {
            this.scroll = 0;
            refreshFilter();
        });
        addRenderableWidget(this.search);
        this.search.visible = !this.pickerCollapsed;

        if (this.pickedEntityId.isEmpty() && !allEntities().isEmpty())
            this.pickedEntityId = allEntities().get(0).id();

        refreshFilter();
        rebuildInspector();
        applyLocalPreviewOnly();
        if (!HologramCamera.isActive())
            HologramCamera.begin(targetWorldCenter(), targetFrameRadius());
    }

    @Override
    public void tick() {
        super.tick();
        if (this.liveDirty && !this.finalized) {
            long now = System.currentTimeMillis();
            if (now - this.lastLiveSyncMs >= LIVE_SYNC_INTERVAL_MS)
                flushLivePreview();
        }
    }

    private void flushLivePreview() {
        this.liveDirty = false;
        this.lastLiveSyncMs = System.currentTimeMillis();
        HologramNetwork.sendPreview(buildSpec());
    }

    private void applyLocalPreviewOnly() {
        HologramClient.setPreview(buildSpec());
    }

    private void refresh() {
        HologramClient.setPreview(buildSpec());
        this.liveDirty = true;
        long now = System.currentTimeMillis();
        if (now - this.lastLiveSyncMs >= LIVE_SYNC_INTERVAL_MS)
            flushLivePreview();
    }

    // ---------------------------------------------------------------- selection & solo helpers

    @Nullable
    private HologramLayer currentLayer() {
        if (this.targetKind != TargetKind.LAYER)
            return null;
        if (this.selectedLayer < 0 || this.selectedLayer >= this.layers.size())
            return null;
        return this.layers.get(this.selectedLayer);
    }

    @Nullable
    private HologramGroup currentGroup() {
        if (this.targetKind != TargetKind.GROUP || this.selectedGroupId == null)
            return null;
        for (HologramGroup g : this.groups) {
            if (g.id().equals(this.selectedGroupId))
                return g;
        }
        return null;
    }

    private int indexOfGroup(String groupId) {
        if (groupId == null)
            return -1;
        for (int i = 0; i < this.groups.size(); i++) {
            if (this.groups.get(i).id().equals(groupId))
                return i;
        }
        return -1;
    }

    private void selectRoot() {
        commitInlineBox();
        this.targetKind = TargetKind.ROOT;
        this.multi.clear();
        this.multiGroups.clear();
        rebuildInspector();
    }

    private void selectGroup(String groupId) {
        commitInlineBox();
        if (indexOfGroup(groupId) < 0)
            return;
        this.targetKind = TargetKind.GROUP;
        this.selectedGroupId = groupId;
        this.multi.clear();
        this.multiGroups.clear();
        rebuildInspector();
    }

    private void selectLayer(int index) {
        commitInlineBox();
        if (index < 0 || index >= this.layers.size())
            return;
        this.targetKind = TargetKind.LAYER;
        this.selectedLayer = index;
        this.multi.clear(); // a plain pick is a single selection again
        this.multiGroups.clear();
        syncPickerToSelection();
        rebuildInspector();
    }

    private void syncPickerToSelection() {
        HologramLayer layer = currentLayer();
        if (layer == null)
            return;
        switch (layer.kind()) {
            case BLOCK -> {
                this.pickedBlockId = layer.id();
                this.pickMode = PICK_BLOCKS;
            }
            case ENTITY -> {
                this.pickedEntityId = layer.id();
                this.pickMode = PICK_ENTITIES;
            }
            case PARTICLE -> {
                this.pickedParticleId = layer.id();
                this.pickMode = PICK_PARTICLES;
            }
            case STRUCTURE -> {
            }
        }
        if (this.search != null)
            updateSearchHint();
        refreshFilter();
    }

    private void toggleSoloLayer(int index) {
        if (this.soloLayerIndex == index) {
            this.soloLayerIndex = -1;
            this.soloGroupId = null;
            HologramClient.clearSolo();
        } else {
            this.soloLayerIndex = index;
            this.soloGroupId = null;
            HologramClient.setSoloLayer(this.id, index);
        }
        rebuildInspector();
    }

    private void toggleSoloGroup(String groupId) {
        if (groupId.equals(this.soloGroupId)) {
            this.soloGroupId = null;
            this.soloLayerIndex = -1;
            HologramClient.clearSolo();
        } else {
            this.soloGroupId = groupId;
            this.soloLayerIndex = -1;
            HologramClient.setSoloGroup(this.id, groupId);
        }
        rebuildInspector();
    }

    private void clearSoloIfInvalid() {
        if (this.soloLayerIndex >= this.layers.size()) {
            this.soloLayerIndex = -1;
            HologramClient.clearSolo();
        }
        if (this.soloGroupId != null && indexOfGroup(this.soloGroupId) < 0) {
            this.soloGroupId = null;
            HologramClient.clearSolo();
        }
    }

    private String targetLabel() {
        if (this.targetKind == TargetKind.ROOT)
            return "Root (All)";
        if (this.targetKind == TargetKind.GROUP) {
            HologramGroup g = currentGroup();
            return g == null ? "Group" : g.name();
        }
        HologramLayer l = currentLayer();
        return l == null ? "Layer" : ((this.selectedLayer + 1) + ". " + l.shortName());
    }

    private void cycleTarget(int delta) {
        List<TreeRow> rows = buildTreeRows();
        if (rows.isEmpty())
            return;
        int cur = 0;
        for (int i = 0; i < rows.size(); i++) {
            TreeRow r = rows.get(i);
            if (r.kind == this.targetKind
                    && (r.kind == TargetKind.ROOT
                    || (r.kind == TargetKind.LAYER && r.layerIndex == this.selectedLayer)
                    || (r.kind == TargetKind.GROUP && r.groupId != null && r.groupId.equals(this.selectedGroupId)))) {
                cur = i;
                break;
            }
        }
        TreeRow next = rows.get(Math.floorMod(cur + delta, rows.size()));
        if (next.kind == TargetKind.ROOT)
            selectRoot();
        else if (next.kind == TargetKind.GROUP && next.groupId != null)
            selectGroup(next.groupId);
        else
            selectLayer(next.layerIndex);
    }

    private List<TreeRow> buildTreeRows() {
        List<TreeRow> rows = new ArrayList<>();
        rows.add(new TreeRow(TargetKind.ROOT, -1, null, false));
        for (HologramGroup g : this.groups) {
            rows.add(new TreeRow(TargetKind.GROUP, -1, g.id(), false));
            for (int i = 0; i < this.layers.size(); i++) {
                if (g.id().equals(this.layers.get(i).groupId()))
                    rows.add(new TreeRow(TargetKind.LAYER, i, g.id(), true));
            }
        }
        for (int i = 0; i < this.layers.size(); i++) {
            String gid = this.layers.get(i).groupId();
            if (gid.isEmpty() || indexOfGroup(gid) < 0)
                rows.add(new TreeRow(TargetKind.LAYER, i, null, false));
        }
        return rows;
    }

    // ---------------------------------------------------------------- history (undo / redo / revert)

    private EditorSnapshot snapshot() {
        return new EditorSnapshot(
                this.rootOffsetX, this.rootOffsetY, this.rootOffsetZ,
                this.rootYaw, this.rootPitch, this.rootRoll, this.rootScale,
                this.renderDistance, this.appearRadius, this.appearSeconds, this.appearStyle,
                List.copyOf(this.groups), List.copyOf(this.layers), this.timeline, this.attach, this.path,
                this.targetKind, this.selectedLayer, this.selectedGroupId);
    }

    private void restoreSnapshot(EditorSnapshot snap) {
        this.rootOffsetX = snap.rootOx();
        this.rootOffsetY = snap.rootOy();
        this.rootOffsetZ = snap.rootOz();
        this.rootYaw = snap.rootYaw();
        this.rootPitch = snap.rootPitch();
        this.rootRoll = snap.rootRoll();
        this.rootScale = snap.rootScale();
        this.renderDistance = snap.renderDistance();
        this.appearRadius = snap.appearRadius();
        this.appearSeconds = snap.appearSeconds();
        this.appearStyle = snap.appearStyle();
        this.groups = new ArrayList<>(snap.groups());
        this.layers = new ArrayList<>(snap.layers());
        this.timeline = snap.timeline();
        this.attach = snap.attach();
        this.path = snap.path();
        this.targetKind = snap.targetKind();
        this.selectedLayer = Mth.clamp(snap.selectedLayer(), 0, Math.max(0, this.layers.size() - 1));
        this.selectedGroupId = snap.selectedGroupId();
        if (this.targetKind == TargetKind.GROUP && indexOfGroup(this.selectedGroupId) < 0)
            this.targetKind = TargetKind.LAYER;
        clearSoloIfInvalid();
        syncPickerToSelection();
        rebuildInspector();
        refresh();
    }

    private void pushUndo() {
        this.undoStack.push(snapshot());
        while (this.undoStack.size() > MAX_HISTORY)
            this.undoStack.removeLast();
        this.redoStack.clear();
    }

    public void undo() {
        EditorSnapshot prev = this.undoStack.poll();
        if (prev == null)
            return;
        this.redoStack.push(snapshot());
        restoreSnapshot(prev);
    }

    public void redo() {
        EditorSnapshot next = this.redoStack.poll();
        if (next == null)
            return;
        this.undoStack.push(snapshot());
        restoreSnapshot(next);
    }

    public void revertToSaved() {
        pushUndo();
        loadFromSpec(this.initialSpec);
        this.soloLayerIndex = -1;
        this.soloGroupId = null;
        HologramClient.clearSolo();
        rebuildInspector();
        refresh();
    }

    // ---------------------------------------------------------------- UI builders

    private void setPickMode(int mode) {
        this.pickMode = Mth.clamp(mode, PICK_BLOCKS, PICK_PARTICLES);
        this.scroll = 0;
        this.draggingScrollbar = false;
        if (this.search != null) {
            this.search.setValue("");
            updateSearchHint();
        }
        refreshFilter();
        rebuildInspector();
    }

    private void setPickerCollapsed(boolean collapsed) {
        this.pickerCollapsed = collapsed;
        if (this.search != null) {
            this.search.visible = !collapsed;
            if (collapsed && this.search.isFocused())
                setFocused(null);
        }
        rebuildInspector();
    }

    private void updateSearchHint() {
        if (this.search == null)
            return;
        String hint = switch (this.pickMode) {
            case PICK_ENTITIES -> "search (@mod $tag)...";
            case PICK_PARTICLES -> "search (@mod)...";
            default -> "search (@mod #tip $tag)";
        };
        this.search.setHint(Component.literal(hint).withStyle(style -> style.withColor(MUTED)));
    }

    private void rebuildInspector() {
        this.numControls.clear();
        this.flatBtns.clear();

        // ---- Top-center gizmo, history & camera toolbar ----
        HologramGizmo.Mode[] modes = HologramGizmo.Mode.values();
        String[] modeLabels = { "Move", "Rotate", "Scale", "Off" };
        int btnW = 36;
        int utilGap = 4;
        int totalW = modes.length * (btnW + 2) + utilGap + 32 + 2 + 32 + 2 + 38 + 2 + 30 + 2 + 30
                + 2 + 38 + 2 + 26 + 2 + 34 + 2 + 46 + 2 + 30;
        int gx = (this.width - totalW) / 2;
        for (int i = 0; i < modes.length; i++) {
            HologramGizmo.Mode m = modes[i];
            this.flatBtns.add(new FlatBtn(gx + i * (btnW + 2), 5, btnW, 15, modeLabels[i],
                    this.gizmo.mode() == m, false, true, () -> {
                this.gizmo.setMode(m);
                rebuildInspector();
            }));
        }
        int ux = gx + modes.length * (btnW + 2) + utilGap;
        this.flatBtns.add(new FlatBtn(ux, 5, 32, 15, "Undo", false, false, !this.undoStack.isEmpty(), this::undo));
        this.flatBtns.add(new FlatBtn(ux + 34, 5, 32, 15, "Redo", false, false, !this.redoStack.isEmpty(), this::redo));
        this.flatBtns.add(new FlatBtn(ux + 68, 5, 38, 15, "Revert", false, false, true, this::revertToSaved));
        this.flatBtns.add(new FlatBtn(ux + 108, 5, 30, 15, "Zero", false, false, canZeroTarget(), this::zeroTarget));
        this.flatBtns.add(new FlatBtn(ux + 140, 5, 30, 15, "Cam", false, false, true, this::frameCamera));
        this.flatBtns.add(new FlatBtn(ux + 172, 5, 38, 15, HologramRenderer.isPaused() ? "Play" : "Pause",
                HologramRenderer.isPaused(), false, true, () -> {
            HologramRenderer.setPaused(!HologramRenderer.isPaused());
            rebuildInspector();
        }));
        this.flatBtns.add(new FlatBtn(ux + 212, 5, 26, 15, "T=0", false, false, true,
                HologramRenderer::restartClock));
        this.flatBtns.add(new FlatBtn(ux + 240, 5, 34, 15, "Grab", false, false,
                this.layers.size() < HologramLayer.MAX_LAYERS, this::startGrabMode));
        this.flatBtns.add(new FlatBtn(ux + 276, 5, 46, 15, "< Simple", false, false, true, this::openCreator));
        this.flatBtns.add(new FlatBtn(ux + 324, 5, 30, 15, "Web", HologramWebBridge.activeFor(this), false, true,
                () -> HologramWebBridge.open(this)));

        // ---- Left panel header / collapse & add-layer button ----
        if (this.pickerCollapsed) {
            this.flatBtns.add(new FlatBtn(this.leftX, this.top, 64, 18, "Content >", false, false, true,
                    () -> setPickerCollapsed(false)));
        } else {
            this.flatBtns.add(new FlatBtn(this.leftX + this.leftW - 22, this.top + 4, 16, 13, "<", false, false, true,
                    () -> setPickerCollapsed(true)));
            int browseW = Math.min(46, this.leftW - 52 - 26);
            this.flatBtns.add(new FlatBtn(this.leftX + this.leftW - 26 - browseW, this.top + 4, browseW, 13,
                    "Browse", false, false, true, this::openPicker));
            int pTabW = (this.leftW - 16 - 4) / 3;
            for (int i = 0; i < 3; i++) {
                int m = i;
                this.flatBtns.add(new FlatBtn(this.leftX + 8 + i * (pTabW + 2), this.top + 20, pTabW, 14,
                        PICK_LABELS[i], this.pickMode == m, false, true, () -> setPickMode(m)));
            }
            boolean canAdd = this.layers.size() < HologramLayer.MAX_LAYERS;
            String addLabel = canAdd
                    ? ("+ Add " + PICK_LABELS[this.pickMode] + " Layer (" + this.layers.size() + "/" + HologramLayer.MAX_LAYERS + ")")
                    : ("Max " + HologramLayer.MAX_LAYERS + " Layers");
            this.flatBtns.add(new FlatBtn(this.leftX + 8, this.top + PANEL_H - 22, this.leftW - 16, 15,
                    addLabel, false, false, canAdd, this::addLayerFromPicker));
        }

        // ---- Right Inspector tabs (4 tabs: Layers | Main | Anim | FX) ----
        int rx = this.rightX + 8;
        int rw = this.rightW - 16;
        int tabW = (rw - (TAB_LABELS.length - 1) * 2) / TAB_LABELS.length;
        for (int i = 0; i < TAB_LABELS.length; i++) {
            int idx = i;
            this.flatBtns.add(new FlatBtn(rx + i * (tabW + 2), this.top + 20, tabW, 15, TAB_LABELS[i],
                    this.tab == idx, false, true, () -> {
                commitInlineBox();
                this.tab = idx;
                rebuildInspector();
            }));
        }

        // ---- Persistent Target Selector Bar (right under tabs) ----
        int barY = this.top + 38;
        boolean soloActive = this.soloLayerIndex >= 0 || this.soloGroupId != null;
        int soloBtnW = soloActive ? 34 : 0;
        int navW = 14;
        int labelW = rw - navW * 2 - 4 - (soloActive ? soloBtnW + 2 : 0);
        this.flatBtns.add(new FlatBtn(rx, barY, navW, 14, "<", false, false, true, () -> cycleTarget(-1)));
        this.flatBtns.add(new FlatBtn(rx + navW + 2, barY, labelW, 14, targetLabel(),
                this.tab == TAB_LAYERS, false, true, () -> {
            this.tab = TAB_LAYERS;
            rebuildInspector();
        }));
        int nextX = rx + navW + 2 + labelW + 2;
        this.flatBtns.add(new FlatBtn(nextX, barY, navW, 14, ">", false, false, true, () -> cycleTarget(1)));
        if (soloActive) {
            this.flatBtns.add(new FlatBtn(nextX + navW + 2, barY, soloBtnW, 14, "Solo", false, false, true, true, () -> {
                this.soloLayerIndex = -1;
                this.soloGroupId = null;
                HologramClient.clearSolo();
                rebuildInspector();
            }));
        }

        // ---- Tab Body ----
        int y = this.top + 58;
        if (this.tab == TAB_LAYERS) {
            buildLayersTab(rx, rw, y);
        } else if (this.tab == TAB_MAIN) {
            buildMainTab(rx, rw, y);
        } else if (this.tab == TAB_ANIMATE) {
            buildAnimTab(rx, rw, y);
        } else {
            buildFxTab(rx, rw, y);
        }

        // ---- Right Inspector Footer: Done | Cancel | Del ----
        int footY = this.top + PANEL_H - 25;
        int delW = 36;
        int mainBtnsW = rw - delW - 4;
        int doneW = (mainBtnsW - 2) / 2;
        int cancelW = mainBtnsW - 2 - doneW;
        this.flatBtns.add(new FlatBtn(rx, footY, doneW, 17, "Done", true, false, true, this::saveAndClose));
        this.flatBtns.add(new FlatBtn(rx + doneW + 2, footY, cancelW, 17, "Cancel", false, false, true, this::cancelAndClose));
        this.flatBtns.add(new FlatBtn(rx + doneW + 2 + cancelW + 4, footY, delW, 17, "Del", false, true, true,
                this::deleteAndClose));
    }

    private void buildLayersTab(int rx, int rw, int y) {
        // Row 1: +Layer | +Group | Copy | Paste | New
        int b1 = (rw - 8) / 5;
        int rem = rw - (b1 + 2) * 4;
        this.flatBtns.add(new FlatBtn(rx, y, b1, 15, "+Layer", false, false,
                this.layers.size() < HologramLayer.MAX_LAYERS, this::addLayerFromPicker));
        this.flatBtns.add(new FlatBtn(rx + (b1 + 2), y, b1, 15, "+Grp", false, false,
                this.groups.size() < HologramGroup.MAX_GROUPS, this::addGroup));
        this.flatBtns.add(new FlatBtn(rx + (b1 + 2) * 2, y, b1, 15, "Copy", false, false, true, () -> {
            HologramClipboard.copy(buildSpec());
            rebuildInspector();
        }));
        this.flatBtns.add(new FlatBtn(rx + (b1 + 2) * 3, y, b1, 15, "Paste", false, false,
                HologramClipboard.has(), this::applyClipboard));
        this.flatBtns.add(new FlatBtn(rx + (b1 + 2) * 4, y, rem, 15, "New", false, false,
                HologramClipboard.has(), this::duplicateBesideMe));
        y += 19;

        // Scrollable hierarchy tree
        List<TreeRow> rows = buildTreeRows();
        int maxVis = 8;
        this.layerScroll = Mth.clamp(this.layerScroll, 0, Math.max(0, rows.size() - maxVis));
        int rowH = 17;
        for (int v = 0; v < maxVis; v++) {
            int rIdx = this.layerScroll + v;
            if (rIdx >= rows.size())
                break;
            TreeRow row = rows.get(rIdx);
            int ry = y + v * (rowH + 2);

            if (row.kind == TargetKind.ROOT) {
                boolean sel = this.targetKind == TargetKind.ROOT;
                this.flatBtns.add(new FlatBtn(rx, ry, rw, rowH,
                        "Root (All - " + this.layers.size() + " layers)", sel, false, true, this::selectRoot));
            } else if (row.kind == TargetKind.GROUP && row.groupId != null) {
                HologramGroup grp = currentGroupById(row.groupId);
                if (grp == null)
                    continue;
                String gid = grp.id();
                boolean sel = this.targetKind == TargetKind.GROUP && gid.equals(this.selectedGroupId);
                boolean soloed = gid.equals(this.soloGroupId);

                int btnSmall = 15;
                int x = rx;
                this.flatBtns.add(new FlatBtn(x, ry, btnSmall, rowH, grp.visible() ? "V" : "-",
                        grp.visible(), false, true, () -> toggleGroupVisible(gid)));
                x += btnSmall + 2;
                this.flatBtns.add(new FlatBtn(x, ry, btnSmall, rowH, "S", false, false, soloed, true,
                        () -> toggleSoloGroup(gid)));
                x += btnSmall + 2;
                int mainW = rw - (x - rx) - (btnSmall + 2);
                String fxTag = grp.effects().isEmpty() && grp.spin() == 0 && grp.hover() == 0 ? "" : " *";
                this.flatBtns.add(new FlatBtn(x, ry, mainW, rowH, grp.name() + fxTag, sel, false, true,
                        () -> selectGroup(gid)));
                this.flatBtns.add(new FlatBtn(rx + rw - btnSmall, ry, btnSmall, rowH, "x", false, true, true,
                        () -> removeGroup(gid)));
            } else {
                int lIdx = row.layerIndex;
                HologramLayer layer = this.layers.get(lIdx);
                boolean sel = this.targetKind == TargetKind.LAYER && this.selectedLayer == lIdx;
                boolean soloed = this.soloLayerIndex == lIdx;

                int indent = row.indented ? 8 : 0;
                int btnSmall = 14;
                int grpBtnW = this.groups.isEmpty() ? 0 : 18;
                int x = rx + indent;
                this.flatBtns.add(new FlatBtn(x, ry, btnSmall, rowH, layer.visible() ? "V" : "-",
                        layer.visible(), false, true, () -> toggleLayerVisible(lIdx)));
                x += btnSmall + 2;
                this.flatBtns.add(new FlatBtn(x, ry, btnSmall, rowH, "S", false, false, soloed, true,
                        () -> toggleSoloLayer(lIdx)));
                x += btnSmall + 2;

                int rightUsed = btnSmall + 2 + btnSmall + (grpBtnW > 0 ? grpBtnW + 2 : 0);
                int mainW = Math.max(24, (rx + rw) - x - rightUsed - 2);
                this.flatBtns.add(new FlatBtn(x, ry, mainW, rowH, (lIdx + 1) + ". " + layer.label(),
                        sel, false, true, () -> selectLayer(lIdx)));

                int rightXPos = rx + rw - rightUsed;
                if (grpBtnW > 0) {
                    String gLbl = layer.groupId().isEmpty() ? "--" : layer.groupId().toUpperCase(Locale.ROOT);
                    this.flatBtns.add(new FlatBtn(rightXPos, ry, grpBtnW, rowH, gLbl,
                            !layer.groupId().isEmpty(), false, true, () -> cycleLayerGroup(lIdx)));
                    rightXPos += grpBtnW + 2;
                }
                this.flatBtns.add(new FlatBtn(rightXPos, ry, btnSmall, rowH, "+", false, false,
                        this.layers.size() < HologramLayer.MAX_LAYERS, () -> duplicateLayer(lIdx)));
                rightXPos += btnSmall + 2;
                this.flatBtns.add(new FlatBtn(rightXPos, ry, btnSmall, rowH, "x", false, true,
                        this.layers.size() > 1, () -> removeLayer(lIdx)));
            }
        }

        // Bottom utility row: Up / Down for selected layer
        int utilY = this.top + PANEL_H - 46;
        int halfW = (rw - 4) / 2;
        boolean canUp = this.targetKind == TargetKind.LAYER && this.selectedLayer > 0;
        boolean canDown = this.targetKind == TargetKind.LAYER && this.selectedLayer >= 0
                && this.selectedLayer < this.layers.size() - 1;
        this.flatBtns.add(new FlatBtn(rx, utilY, halfW, 15, "Move Up", false, false, canUp,
                () -> moveLayer(this.selectedLayer, -1)));
        this.flatBtns.add(new FlatBtn(rx + halfW + 4, utilY, rw - halfW - 4, 15, "Move Down", false, false, canDown,
                () -> moveLayer(this.selectedLayer, 1)));
    }

    private void buildMainTab(int rx, int rw, int y) {
        int colW = (rw - 6) / 3;
        HologramLayer layer = currentLayer();
        HologramGroup group = currentGroup();

        // Position X / Y / Z
        addAudioChip(rx + rw - 14, y - 1, HologramAudioMod.Param.OFFSET_Y, HologramAudioMod.Param.OFFSET_X, HologramAudioMod.Param.OFFSET_Y, HologramAudioMod.Param.OFFSET_Z);
        y += 10;
        this.numControls.add(new NumControl(rx, y, colW, 17, "X", AXIS_X, false,
                -16.0, 16.0, 0.25, 0.0, this::getTargetOffsetX, v -> setTargetOffsetX((float) v), "", 2));
        this.numControls.add(new NumControl(rx + colW + 3, y, colW, 17, "Y", AXIS_Y, false,
                -16.0, 16.0, 0.25, 0.0, this::getTargetOffsetY, v -> setTargetOffsetY((float) v), "", 2));
        this.numControls.add(new NumControl(rx + (colW + 3) * 2, y, rw - (colW + 3) * 2, 17, "Z", AXIS_Z, false,
                -16.0, 16.0, 0.25, 0.0, this::getTargetOffsetZ, v -> setTargetOffsetZ((float) v), "", 2));
        y += 23;

        if (layer != null && layer.kind() == HologramLayer.Kind.PARTICLE) {
            // Particle-specific controls: Spread, Rate, Rise Speed
            y += 10;
            this.numControls.add(new NumControl(rx, y, rw, 17, "Spread", TEXT, true,
                    0.05, 4.0, 0.05, 0.35, this::getTargetScale, v -> setTargetScale((float) v), "m", 2));
            y += 22;
            this.numControls.add(new NumControl(rx, y, rw, 17, "Rate", TEXT, true,
                    1.0, 40.0, 1.0, 10.0,
                    () -> {
                        HologramLayer l = currentLayer();
                        return l == null ? 10.0 : l.particleRate();
                    },
                    v -> updateCurrentLayer(l -> l.withParticle((float) v, l.particleSpeed())), "/s", 0));
            y += 22;
            this.numControls.add(new NumControl(rx, y, rw, 17, "Rise", TEXT, true,
                    -0.5, 0.5, 0.01, 0.01,
                    () -> {
                        HologramLayer l = currentLayer();
                        return l == null ? 0.01 : l.particleSpeed();
                    },
                    v -> updateCurrentLayer(l -> l.withParticle(l.particleRate(), (float) v)), "", 2));
            return;
        }

        // Rotation Pitch / Yaw / Roll
        addAudioChip(rx + rw - 14, y - 1, HologramAudioMod.Param.ROT_Y, HologramAudioMod.Param.ROT_X, HologramAudioMod.Param.ROT_Y, HologramAudioMod.Param.ROT_Z);
        y += 10;
        this.numControls.add(new NumControl(rx, y, colW, 17, "P", AXIS_X, false,
                -180.0, 180.0, 15.0, 0.0, this::getTargetPitch, v -> setTargetPitch(wrap(v)), "°", 0));
        this.numControls.add(new NumControl(rx + colW + 3, y, colW, 17, "Y", AXIS_Y, false,
                -180.0, 180.0, 15.0, 0.0, this::getTargetYaw, v -> setTargetYaw(wrap(v)), "°", 0));
        this.numControls.add(new NumControl(rx + (colW + 3) * 2, y, rw - (colW + 3) * 2, 17, "R", AXIS_Z, false,
                -180.0, 180.0, 15.0, 0.0, this::getTargetRoll, v -> setTargetRoll(wrap(v)), "°", 0));
        y += 23;

        // Scale slider (its ♪ also covers visible and brightness, which have no control of their own)
        addAudioChip(rx + rw - 14, y - 1, HologramAudioMod.Param.SCALE, HologramAudioMod.Param.SCALE, HologramAudioMod.Param.VISIBLE, HologramAudioMod.Param.BRIGHT);
        y += 10;
        double minScale = this.targetKind == TargetKind.ROOT ? 0.25 : 0.1;
        this.numControls.add(new NumControl(rx, y, rw, 17, "Scale", TEXT, true,
                minScale, 8.0, 0.25, 1.0, this::getTargetScale, v -> setTargetScale((float) v), "x", 2));
        y += 23;

        if (this.targetKind == TargetKind.ROOT) {
            this.numControls.add(new NumControl(rx, y, rw, 17, "Range", TEXT, true,
                    8.0, this.maxRenderDistance, 8.0, 48.0,
                    () -> this.renderDistance,
                    v -> this.renderDistance = (int) clamp(Math.round(v), 8, this.maxRenderDistance), "m", 0));
            y += 23;
            this.flatBtns.add(new FlatBtn(rx, y, rw, 17,
                    "In-Front Preview: " + (HologramClient.previewAnchored() ? "On" : "Off"),
                    HologramClient.previewAnchored(), false, true, () -> {
                HologramClient.setPreviewAnchored(!HologramClient.previewAnchored());
                rebuildInspector();
                applyLocalPreviewOnly();
            }));
            y += 22;
            String attachText = this.attach == null
                    ? "Attach to Me: Off"
                    : "Attached: " + (this.attach.playerName().isEmpty() ? "Player" : this.attach.playerName());
            this.flatBtns.add(new FlatBtn(rx, y, rw, 17, attachText, this.attach != null, false, true, () -> {
                creatorToggleAttachSelf();
                rebuildInspector();
            }));
            if (this.attach != null) {
                y += 20;
                int halfW = (rw - 4) / 2;
                this.flatBtns.add(new FlatBtn(rx, y, halfW, 16,
                        "Follow: " + this.attach.follow().label, true, false, true, () -> {
                    creatorCycleAttachFollow();
                    rebuildInspector();
                }));
                this.flatBtns.add(new FlatBtn(rx + halfW + 4, y, rw - halfW - 4, 16,
                        "1st: " + (this.attach.hideFirstPerson() ? "Hide" : "Show"),
                        this.attach.hideFirstPerson(), false, true, () -> {
                    creatorToggleAttachHideFirstPerson();
                    rebuildInspector();
                }));
            }
            y += 22;
            int pathPts = this.path == null ? 0 : this.path.points().size();
            int ptW = (rw - 8) / 3;
            this.flatBtns.add(new FlatBtn(rx, y, ptW + 6, 17,
                    pathPts == 0 ? "+ Path Pt" : "+ Pt (" + pathPts + ")", pathPts > 0, false, true, () -> {
                creatorAddPathPoint();
                rebuildInspector();
            }));
            this.flatBtns.add(new FlatBtn(rx + ptW + 10, y, ptW - 3, 17, "Undo", false, false, pathPts > 0, () -> {
                creatorUndoPathPoint();
                rebuildInspector();
            }));
            this.flatBtns.add(new FlatBtn(rx + ptW * 2 + 11, y, rw - (ptW * 2 + 11), 17, "Clear", false, true, pathPts > 0, () -> {
                creatorClearPath();
                rebuildInspector();
            }));
            if (this.path != null && pathPts > 0) {
                y += 21;
                this.numControls.add(new NumControl(rx, y, rw, 16, "Spd ", 0xFF7AD7F0, true,
                        0.1, 20.0, 0.1, 2.0, () -> this.path != null ? this.path.speed() : 2.0,
                        v -> creatorSetPathSpeed((float) v), " b/s", 1));
                y += 20;
                int tw = (rw - 8) / 3;
                this.flatBtns.add(new FlatBtn(rx, y, tw, 16, this.path.mode().label, true, false, true, () -> {
                    creatorCyclePathMode();
                    rebuildInspector();
                }));
                this.flatBtns.add(new FlatBtn(rx + tw + 4, y, tw, 16, this.path.smooth() ? "Smooth" : "Linear",
                        this.path.smooth(), false, true, () -> {
                    creatorTogglePathSmooth();
                    rebuildInspector();
                }));
                this.flatBtns.add(new FlatBtn(rx + tw * 2 + 8, y, rw - (tw * 2 + 8), 16,
                        "Face: " + (this.path.faceMovement() ? "On" : "Off"),
                        this.path.faceMovement(), false, true, () -> {
                    creatorTogglePathFace();
                    rebuildInspector();
                }));
            }
        } else if (group != null) {
            int halfW = (rw - 4) / 2;
            this.flatBtns.add(new FlatBtn(rx, y, halfW, 17,
                    "Glow: " + (group.fullbright() ? "On" : "Off"), group.fullbright(), false, true, () -> {
                pushUndo();
                updateCurrentGroup(g -> g.withFullbright(!g.fullbright()));
                rebuildInspector();
                refresh();
            }));
            this.flatBtns.add(new FlatBtn(rx + halfW + 4, y, rw - halfW - 4, 17,
                    "Visible: " + (group.visible() ? "On" : "Off"), group.visible(), false, true, () -> {
                toggleGroupVisible(group.id());
            }));
        } else if (layer != null) {
            int halfW = (rw - 4) / 2;
            this.flatBtns.add(new FlatBtn(rx, y, halfW, 17,
                    "Glow: " + (layer.fullbright() ? "On" : "Off"), layer.fullbright(), false, true, () -> {
                pushUndo();
                updateCurrentLayer(l -> l.withFullbright(!l.fullbright()));
                rebuildInspector();
                refresh();
            }));
            this.flatBtns.add(new FlatBtn(rx + halfW + 4, y, rw - halfW - 4, 17,
                    "Preview: " + (HologramClient.previewAnchored() ? "On" : "Off"),
                    HologramClient.previewAnchored(), false, true, () -> {
                HologramClient.setPreviewAnchored(!HologramClient.previewAnchored());
                rebuildInspector();
                applyLocalPreviewOnly();
            }));
            y += 22;

            if (layer.kind() == HologramLayer.Kind.IMAGE) {
                y = buildImageRows(rx, rw, y);
            }

            // Block layer BE capture controls
            if (layer.kind() == HologramLayer.Kind.BLOCK) {
                String dataLabel = layer.data().isEmpty() ? "Capture BE" : ("Re-cap (" + layer.data().sizeInBytes() + "B)");
                this.flatBtns.add(new FlatBtn(rx, y, halfW, 16, dataLabel, false, false, true,
                        () -> HologramNetwork.sendRecapture(this.id, this.selectedLayer)));
                this.flatBtns.add(new FlatBtn(rx + halfW + 4, y, rw - halfW - 4, 16, "Clear BE",
                        false, true, !layer.data().isEmpty(), () -> {
                    pushUndo();
                    updateCurrentLayer(l -> l.withData(new CompoundTag()));
                    rebuildInspector();
                    refresh();
                }));
            }
        }
    }

    private void buildAnimTab(int rx, int rw, int y) {
        if (this.targetKind == TargetKind.ROOT) {
            // Walk-in reveal controls live on Root
            y += 10;
            this.numControls.add(new NumControl(rx, y, rw, 17, "Appear", TEXT, true,
                    0.0, 64.0, 2.0, 0.0, () -> this.appearRadius,
                    v -> this.appearRadius = (float) clamp(v, 0.0, 64.0), "m", 0));
            y += 22;
            this.numControls.add(new NumControl(rx, y, rw, 17, "Ease", TEXT, true,
                    0.0, 5.0, 0.2, 0.6, () -> this.appearSeconds,
                    v -> this.appearSeconds = (float) clamp(v, 0.0, 10.0), "s", 1));
            y += 24;
            int rW = (rw - 4) / 3;
            for (int i = 0; i < REVEAL_NAMES.length; i++) {
                int st = i;
                int bx = rx + (i % 3) * (rW + 2);
                int by = y + (i / 3) * 18;
                this.flatBtns.add(new FlatBtn(bx, by, rW, 15, REVEAL_NAMES[i],
                        this.appearStyle == st, false, true, () -> {
                    pushUndo();
                    this.appearStyle = st;
                    rebuildInspector();
                    refresh();
                }));
            }
            return;
        }
        // Group or Layer: a stackable list of animations (motion + entity), instead of one Spin and one Hover.
        List<HologramEffect> list = getTargetEffects();
        boolean entityTarget = this.targetKind == TargetKind.GROUP
                || (currentLayer() != null && currentLayer().kind() == HologramLayer.Kind.ENTITY);

        // Presets: replace the motion animations with a ready-made combo (FX and entity animations stay).
        String[] presets = HologramEffect.PRESETS;
        int presetW = (rw - (presets.length - 1) * 2) / presets.length;
        for (int i = 0; i < presets.length; i++) {
            String name = presets[i];
            this.flatBtns.add(new FlatBtn(rx + i * (presetW + 2), y, presetW, 15, "~" + name, false, false, true,
                    () -> applyPreset(name)));
        }
        y += 19;

        // Row 1-2: motion pills. Clicking one adds another, so "Spin" can be on X and Y at once.
        List<HologramEffect.Type> motions = HologramEffect.Type.motionTypes();
        int perRow = 5;
        int pillW = (rw - (perRow - 1) * 2) / perRow;
        for (int i = 0; i < motions.size(); i++) {
            HologramEffect.Type type = motions.get(i);
            boolean has = indexOfEffect(list, type) >= 0;
            this.flatBtns.add(new FlatBtn(rx + (i % perRow) * (pillW + 2), y + (i / perRow) * 17, pillW, 15,
                    type.shortName(), has, false, list.size() < MAX_EFFECTS, () -> addEffect(type)));
        }
        y += ((motions.size() + perRow - 1) / perRow) * 17;

        // Row 3: entity animations, only where an entity can be drawn.
        if (entityTarget) {
            List<HologramEffect.Type> ents = this.targetKind == TargetKind.GROUP
                    ? this.layers.stream().filter(l -> l.kind() == HologramLayer.Kind.ENTITY && l.groupId().equals(this.selectedGroupId))
                            .flatMap(l -> HologramEntityLife.offered(l.id()).stream()).distinct().toList()
                    : HologramEntityLife.offered(currentLayer().id());
            int eW = (rw - (perRow - 1) * 2) / perRow;
            for (int i = 0; i < ents.size(); i++) {
                HologramEffect.Type type = ents.get(i);
                boolean has = indexOfEffect(list, type) >= 0;
                this.flatBtns.add(new FlatBtn(rx + (i % perRow) * (eW + 2), y + (i / perRow) * 17, eW, 15, type.shortName(), has, false,
                        has || list.size() < MAX_EFFECTS, () -> toggleEffect(type)));
            }
            y += ((ents.size() + perRow - 1) / perRow) * 17;
        }
        y += 3;

        // Old saves and commands still hold a single Spin/Hover on the layer itself; offer to fold them in.
        if (hasLegacyMotion()) {
            this.flatBtns.add(new FlatBtn(rx, y, rw, 15, "Convert old Spin/Hover to animations", false, false,
                    list.size() + 2 <= MAX_EFFECTS, this::convertLegacyMotion));
            y += 19;
        }

        // Copy / paste, pinned under the card list.
        int copyY = this.top + PANEL_H - 58;
        int halfW = (rw - 2) / 2;
        this.flatBtns.add(new FlatBtn(rx, copyY, halfW, 15, "Copy anims", false, false,
                !effectIndices(true).isEmpty(), this::copyAnims));
        this.flatBtns.add(new FlatBtn(rx + halfW + 2, copyY, rw - halfW - 2, 15, "Paste anims", false, false,
                !animClipboard.isEmpty(), this::pasteAnims));

        int maxCardY = copyY - 4;
        List<Integer> idxs = effectIndices(true);
        this.animScroll = Mth.clamp(this.animScroll, 0, Math.max(0, idxs.size() - 1));
        for (int n = this.animScroll; n < idxs.size(); n++) {
            int idx = idxs.get(n);
            HologramEffect fx = list.get(idx);
            if (y + 21 > maxCardY)
                break;

            HologramEffect.Type type = fx.type();
            int xBtn = 17;
            int axisW = type.usesAxis() ? 22 : 0;
            boolean amount = type.usesAmount();
            boolean speed = type.usesSpeed();
            boolean phase = type.usesPhase();
            int controls = (amount ? 1 : 0) + (speed ? 1 : 0) + (phase ? 1 : 0);
            int trigW = 30;
            int audioW = 13;
            int items = controls + (type.usesAxis() ? 1 : 0) + 3;
            int avail = rw - xBtn - axisW - trigW - audioW - 3 * (items - 1);
            int weightSum = (amount ? 4 : 0) + (speed ? 3 : 0) + (phase ? 3 : 0);
            int amountW = amount ? avail * 4 / Math.max(1, weightSum) : 0;
            int speedW = speed ? avail * 3 / Math.max(1, weightSum) : 0;
            int phaseW = phase ? avail - amountW - speedW : 0;
            int cx = rx;

            if (!amount && !speed) {
                this.flatBtns.add(new FlatBtn(cx, y, avail, 17, type.shortName() + " (on)", true, false, false,
                        () -> {
                        }));
            }
            if (amount) {
                this.numControls.add(new NumControl(cx, y, amountW, 17, type.shortName(), TEXT, true,
                        type.minAmount(), type.maxAmount(), type.amountStep(), HologramEffect.of(type).strength(),
                        () -> {
                            List<HologramEffect> cur = getTargetEffects();
                            return idx < cur.size() ? cur.get(idx).strength() : 0.0;
                        },
                        v -> setEffectStrength(idx, (float) v), unitOf(type), type.amountDecimals()));
                cx += amountW + 3;
            }
            if (speed) {
                this.numControls.add(new NumControl(cx, y, speedW, 17, "Hz", MUTED, false,
                        0.05, 20.0, 0.05, HologramEffect.of(type).speed(),
                        () -> {
                            List<HologramEffect> cur = getTargetEffects();
                            return idx < cur.size() ? cur.get(idx).speed() : 1.0;
                        },
                        v -> setEffectSpeed(idx, (float) v), "", 2));
                cx += speedW + 3;
            }
            if (phase) {
                this.numControls.add(new NumControl(cx, y, phaseW, 17, "Ph", MUTED, false,
                        0.0, 1.0, 0.05, 0.0,
                        () -> {
                            List<HologramEffect> cur = getTargetEffects();
                            return idx < cur.size() ? cur.get(idx).phase() : 0.0;
                        },
                        v -> setEffectPhase(idx, (float) v), "", 2));
                cx += phaseW + 3;
            }
            this.flatBtns.add(new FlatBtn(cx, y, trigW, 17, fx.trigger().shortLabel(),
                    fx.trigger() != HologramEffect.Trigger.ALWAYS, false, true, () -> cycleEffectTrigger(idx)));
            cx += trigW + 3;
            addEffectAudioChip(cx, y, 17, idx, fx);
            cx += audioW + 3;
            if (type.usesAxis()) {
                this.flatBtns.add(new FlatBtn(cx, y, axisW, 17, fx.axisLabel(), false, false, true,
                        () -> cycleEffectAxis(idx)));
            }
            this.flatBtns.add(new FlatBtn(rx + rw - xBtn, y, xBtn, 17, "x", false, true, true,
                    () -> removeEffect(idx)));
            y += 24;
        }
    }

    /** ♪ at the end of a section label: opens the audio panel on {@code open}; lit when any of {@code lit} reacts. */
    private void addAudioChip(int x, int y, HologramAudioMod.Param open, HologramAudioMod.Param... lit) {
        this.flatBtns.add(new FlatBtn(x, y, 14, 10, "\u266A", audioTargetHas(lit), false, true,
                () -> openTargetAudio(this, open)));
    }

    /** ♪ on an effect row; lit when the effect has audio. */
    private void addEffectAudioChip(int x, int y, int h, int idx, HologramEffect fx) {
        this.flatBtns.add(new FlatBtn(x, y, 13, h, "\u266A", fx.hasAudio(), false, true,
                () -> openEffectAudio(this, idx, HologramAudioMod.Param.STRENGTH)));
    }

    private static String unitOf(HologramEffect.Type type) {
        return switch (type) {
            case SPIN -> "\u00B0/s";
            case SWAY, FLIP -> "\u00B0";
            case BOB, ORBIT, SLIDE, BOUNCE -> "m";
            default -> "";
        };
    }

    /** Indices into the target's effect list for the Anim tab ({@code anim} true) or the FX tab. */
    private List<Integer> effectIndices(boolean anim) {
        List<HologramEffect> all = getTargetEffects();
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).type().isAnim() == anim)
                out.add(i);
        }
        return out;
    }

    private boolean hasLegacyMotion() {
        return getTargetSpin() != 0.0 || getTargetHover() != 0.0;
    }

    private void convertLegacyMotion() {
        List<HologramEffect> next = new ArrayList<>(getTargetEffects());
        double spin = getTargetSpin();
        double hover = getTargetHover();
        if (spin != 0.0 && next.size() < MAX_EFFECTS) {
            next.add(HologramEffect.of(HologramEffect.Type.SPIN)
                    .withAxis(getTargetSpinAxis()).withStrength((float) spin));
        }
        if (hover != 0.0 && next.size() < MAX_EFFECTS) {
            float period = (float) Math.max(0.5, getTargetHoverPeriod());
            next.add(HologramEffect.of(HologramEffect.Type.BOB)
                    .withAxis(HologramSpec.AXIS_Y).withStrength((float) hover).withSpeed(1.0F / period));
        }
        pushUndo();
        setTargetEffects(next);
        setTargetSpin(0.0F);
        setTargetHover(0.0F);
        rebuildInspector();
        refresh();
    }

    private void setEffectPhase(int index, float phase) {
        List<HologramEffect> cur = getTargetEffects();
        if (index < 0 || index >= cur.size())
            return;
        List<HologramEffect> next = new ArrayList<>(cur);
        next.set(index, cur.get(index).withPhase(phase));
        setTargetEffects(next);
        refresh();
    }

    /** The target's effects with its motion animations swapped for {@code motions} (everything else is kept). */
    private void replaceMotions(List<HologramEffect> motions, boolean entityToo) {
        List<HologramEffect> next = new ArrayList<>();
        for (HologramEffect fx : getTargetEffects()) {
            boolean drop = fx.type().isMotion() || (entityToo && fx.type().isEntityAnim());
            if (!drop)
                next.add(fx);
        }
        for (HologramEffect fx : motions) {
            if (next.size() < MAX_EFFECTS)
                next.add(fx);
        }
        pushUndo();
        setTargetEffects(next);
        rebuildInspector();
        refresh();
    }

    private void applyPreset(String name) {
        replaceMotions(HologramEffect.preset(name), false);
    }

    private void copyAnims() {
        List<HologramEffect> out = new ArrayList<>();
        for (HologramEffect fx : getTargetEffects()) {
            if (fx.type().isAnim())
                out.add(fx);
        }
        animClipboard = List.copyOf(out);
        rebuildInspector();
    }

    private void pasteAnims() {
        if (!animClipboard.isEmpty())
            replaceMotions(animClipboard, true);
    }

    private void addEffect(HologramEffect.Type type) {
        List<HologramEffect> cur = getTargetEffects();
        if (cur.size() >= MAX_EFFECTS)
            return;
        pushUndo();
        List<HologramEffect> next = new ArrayList<>(cur);
        next.add(HologramEffect.addable(type, cur));
        setTargetEffects(next);
        rebuildInspector();
        refresh();
    }

    private void cycleEffectTrigger(int index) {
        List<HologramEffect> cur = getTargetEffects();
        if (index < 0 || index >= cur.size())
            return;
        pushUndo();
        List<HologramEffect> next = new ArrayList<>(cur);
        next.set(index, cur.get(index).withTrigger(cur.get(index).trigger().next()));
        setTargetEffects(next);
        rebuildInspector();
        refresh();
    }

    private void cycleEffectAxis(int index) {
        List<HologramEffect> cur = getTargetEffects();
        if (index < 0 || index >= cur.size())
            return;
        pushUndo();
        HologramEffect old = cur.get(index);
        int[] order = { HologramSpec.AXIS_X, HologramSpec.AXIS_Y, HologramSpec.AXIS_Z };
        int pos = 0;
        for (int i = 0; i < order.length; i++) {
            if (order[i] == old.axis())
                pos = i;
        }
        List<HologramEffect> next = new ArrayList<>(cur);
        next.set(index, old.withAxis(order[(pos + 1) % order.length]));
        setTargetEffects(next);
        rebuildInspector();
        refresh();
    }

    private void buildFxTab(int rx, int rw, int y) {
        if (this.targetKind == TargetKind.ROOT) {
            this.flatBtns.add(new FlatBtn(rx, y + 26, rw, 18, "Edit Layer 1 FX", false, false, true,
                    () -> selectLayer(0)));
            if (this.groups.isEmpty()) {
                this.flatBtns.add(new FlatBtn(rx, y + 48, rw, 18, "+ Create Group for Shared FX", false, false, true,
                        this::addGroup));
            }
            return;
        }

        List<HologramEffect> fxList = getTargetEffects();
        List<HologramEffect.Type> allTypes = HologramEffect.Type.fxTypes();
        int row1W = (rw - 8) / 5;
        for (int i = 0; i < 5; i++) {
            HologramEffect.Type type = allTypes.get(i);
            boolean has = indexOfEffect(fxList, type) >= 0;
            this.flatBtns.add(new FlatBtn(rx + i * (row1W + 2), y, row1W, 15, type.shortName(),
                    has, false, has || fxList.size() < MAX_EFFECTS, () -> toggleEffect(type)));
        }
        y += 17;
        int row2W = (rw - 6) / 4;
        for (int i = 5; i < allTypes.size(); i++) {
            HologramEffect.Type type = allTypes.get(i);
            boolean has = indexOfEffect(fxList, type) >= 0;
            this.flatBtns.add(new FlatBtn(rx + (i - 5) * (row2W + 2), y, row2W, 15, type.shortName(),
                    has, false, has || fxList.size() < MAX_EFFECTS, () -> toggleEffect(type)));
        }
        y += 20;

        int maxCardY = this.top + PANEL_H - 32;
        List<Integer> fxIdx = effectIndices(false);
        this.fxScroll = Mth.clamp(this.fxScroll, 0, Math.max(0, fxIdx.size() - 1));
        for (int n = this.fxScroll; n < fxIdx.size(); n++) {
            int idx = fxIdx.get(n);
            HologramEffect fx = fxList.get(idx);
            int cardH = fx.type() == HologramEffect.Type.TINT ? 38 : 21;
            if (y + cardH > maxCardY)
                break;
            int trigW = 30;
            int audioW = 15; // the ♪ chip between trigger and remove
            int strW = fx.type() == HologramEffect.Type.TINT ? rw - 23 - trigW - audioW
                    : (rw - 27 - trigW - audioW) * 60 / 100;
            this.numControls.add(new NumControl(rx, y, strW, 17, fx.label(), TEXT, true,
                    0.0, 2.0, 0.1, 0.5,
                    () -> {
                        List<HologramEffect> cur = getTargetEffects();
                        return idx < cur.size() ? cur.get(idx).strength() : 0.0;
                    },
                    v -> setEffectStrength(idx, (float) v), "", 2));
            if (fx.type() != HologramEffect.Type.TINT) {
                int spdX = rx + strW + 3;
                int spdW = rw - strW - 26 - trigW - audioW;
                this.numControls.add(new NumControl(spdX, y, spdW, 17, "Hz", MUTED, false,
                        0.1, 20.0, 0.5, 1.0,
                        () -> {
                            List<HologramEffect> cur = getTargetEffects();
                            return idx < cur.size() ? cur.get(idx).speed() : 1.0;
                        },
                        v -> setEffectSpeed(idx, (float) v), "", 1));
            }
            this.flatBtns.add(new FlatBtn(rx + rw - 20 - trigW - audioW, y, trigW, 17, fx.trigger().shortLabel(),
                    fx.trigger() != HologramEffect.Trigger.ALWAYS, false, true, () -> cycleEffectTrigger(idx)));
            addEffectAudioChip(rx + rw - 17 - audioW, y, 17, idx, fx);
            this.flatBtns.add(new FlatBtn(rx + rw - 17, y, 17, 17, "x", false, true, true,
                    () -> removeEffect(idx)));
            y += cardH + 3;
        }
    }

    // ---------------------------------------------------------------- target property getters/setters

    @Nullable
    private HologramGroup currentGroupById(String groupId) {
        for (HologramGroup g : this.groups) {
            if (g.id().equals(groupId))
                return g;
        }
        return null;
    }

    /**
     * Width and billboard of an image layer. Height follows the picture's aspect ratio unless the web editor set
     * one; everything else about images (upload, playback) lives in the web editor.
     */
    private int buildImageRows(int rx, int rw, int y) {
        int halfW = (rw - 4) / 2;
        this.numControls.add(new NumControl(rx, y, halfW, 16, "W", TEXT, true,
                HologramImage.MIN_SIZE, HologramImage.MAX_SIZE, 0.25, 1.0,
                () -> {
                    HologramLayer l = currentLayer();
                    return l == null || l.kind() != HologramLayer.Kind.IMAGE ? 1.0 : l.image().width();
                },
                v -> updateCurrentLayer(l -> resizeImage(l, (float) v)), "m", 2));
        HologramLayer layer = currentLayer();
        HologramImage.Billboard billboard = layer == null ? HologramImage.Billboard.FIXED : layer.image().billboard();
        String label = switch (billboard) {
            case FIXED -> "Fixed";
            case FACE -> "Face me";
            case FACE_Y -> "Face me (Y)";
        };
        this.flatBtns.add(new FlatBtn(rx + halfW + 4, y, rw - halfW - 4, 16, label,
                billboard != HologramImage.Billboard.FIXED, false, true, () -> {
            pushUndo();
            updateCurrentLayer(l -> {
                if (l.kind() != HologramLayer.Kind.IMAGE)
                    return l;
                HologramImage.Billboard[] all = HologramImage.Billboard.values();
                return l.withImage(l.image().withBillboard(all[(l.image().billboard().ordinal() + 1) % all.length]));
            });
            rebuildInspector();
            refresh();
        }));
        return y + 20;
    }

    /** A set height scales with the width, so the picture keeps the proportions it had. */
    private static HologramLayer resizeImage(HologramLayer layer, float width) {
        if (layer.kind() != HologramLayer.Kind.IMAGE)
            return layer;
        HologramImage image = layer.image();
        float height = image.keepAspect() ? 0.0F : image.height() * width / image.width();
        return layer.withImage(image.withSize(width, height));
    }

    private void updateCurrentLayer(java.util.function.UnaryOperator<HologramLayer> fn) {
        if (this.targetKind != TargetKind.LAYER || this.selectedLayer < 0 || this.selectedLayer >= this.layers.size())
            return;
        HologramLayer before = this.layers.get(this.selectedLayer);
        HologramLayer after = fn.apply(before);
        this.layers.set(this.selectedLayer, after);
        // A whole-stack look (ALL/FX) fans out even when the primary already wears it: the others may not.
        HologramMultiEdit.Effects mode = takeEffectsMode();
        if ((!after.equals(before) || mode != HologramMultiEdit.Effects.EDIT) && multiEditsOn())
            fanOut(HologramMultiEdit.diff(before, after, mode));
    }

    private void updateCurrentGroup(java.util.function.UnaryOperator<HologramGroup> fn) {
        if (this.targetKind != TargetKind.GROUP || this.selectedGroupId == null)
            return;
        int idx = indexOfGroup(this.selectedGroupId);
        if (idx >= 0) {
            HologramGroup before = this.groups.get(idx);
            HologramGroup after = fn.apply(before);
            this.groups.set(idx, after);
            HologramMultiEdit.Effects mode = takeEffectsMode();
            if ((!after.equals(before) || mode != HologramMultiEdit.Effects.EDIT) && multiEditsOn())
                fanOut(HologramMultiEdit.diff(before, after, mode));
        }
    }

    private double getTargetOffsetX() {
        return switch (this.targetKind) {
            case ROOT -> this.rootOffsetX;
            case GROUP -> {
                HologramGroup g = currentGroup();
                yield g == null ? 0.0 : g.offsetX();
            }
            case LAYER -> {
                HologramLayer l = currentLayer();
                yield l == null ? 0.0 : l.offsetX();
            }
        };
    }

    private double getTargetOffsetY() {
        return switch (this.targetKind) {
            case ROOT -> this.rootOffsetY;
            case GROUP -> {
                HologramGroup g = currentGroup();
                yield g == null ? 0.0 : g.offsetY();
            }
            case LAYER -> {
                HologramLayer l = currentLayer();
                yield l == null ? 0.0 : l.offsetY();
            }
        };
    }

    private double getTargetOffsetZ() {
        return switch (this.targetKind) {
            case ROOT -> this.rootOffsetZ;
            case GROUP -> {
                HologramGroup g = currentGroup();
                yield g == null ? 0.0 : g.offsetZ();
            }
            case LAYER -> {
                HologramLayer l = currentLayer();
                yield l == null ? 0.0 : l.offsetZ();
            }
        };
    }

    private void setTargetOffsetX(float v) {
        switch (this.targetKind) {
            case ROOT -> this.rootOffsetX = Mth.clamp(v, -16.0F, 16.0F);
            case GROUP -> updateCurrentGroup(g -> g.withOffset(v, g.offsetY(), g.offsetZ()));
            case LAYER -> updateCurrentLayer(l -> l.withOffset(v, l.offsetY(), l.offsetZ()));
        }
    }

    private void setTargetOffsetY(float v) {
        switch (this.targetKind) {
            case ROOT -> this.rootOffsetY = Mth.clamp(v, -16.0F, 16.0F);
            case GROUP -> updateCurrentGroup(g -> g.withOffset(g.offsetX(), v, g.offsetZ()));
            case LAYER -> updateCurrentLayer(l -> l.withOffset(l.offsetX(), v, l.offsetZ()));
        }
    }

    private void setTargetOffsetZ(float v) {
        switch (this.targetKind) {
            case ROOT -> this.rootOffsetZ = Mth.clamp(v, -16.0F, 16.0F);
            case GROUP -> updateCurrentGroup(g -> g.withOffset(g.offsetX(), g.offsetY(), v));
            case LAYER -> updateCurrentLayer(l -> l.withOffset(l.offsetX(), l.offsetY(), v));
        }
    }

    private double getTargetYaw() {
        return switch (this.targetKind) {
            case ROOT -> this.rootYaw;
            case GROUP -> {
                HologramGroup g = currentGroup();
                yield g == null ? 0.0 : g.yaw();
            }
            case LAYER -> {
                HologramLayer l = currentLayer();
                yield l == null ? 0.0 : l.yaw();
            }
        };
    }

    private double getTargetPitch() {
        return switch (this.targetKind) {
            case ROOT -> this.rootPitch;
            case GROUP -> {
                HologramGroup g = currentGroup();
                yield g == null ? 0.0 : g.pitch();
            }
            case LAYER -> {
                HologramLayer l = currentLayer();
                yield l == null ? 0.0 : l.pitch();
            }
        };
    }

    private double getTargetRoll() {
        return switch (this.targetKind) {
            case ROOT -> this.rootRoll;
            case GROUP -> {
                HologramGroup g = currentGroup();
                yield g == null ? 0.0 : g.roll();
            }
            case LAYER -> {
                HologramLayer l = currentLayer();
                yield l == null ? 0.0 : l.roll();
            }
        };
    }

    private void setTargetYaw(float v) {
        switch (this.targetKind) {
            case ROOT -> this.rootYaw = Mth.wrapDegrees(v);
            case GROUP -> updateCurrentGroup(g -> g.withRotation(v, g.pitch(), g.roll()));
            case LAYER -> updateCurrentLayer(l -> l.withRotation(v, l.pitch(), l.roll()));
        }
    }

    private void setTargetPitch(float v) {
        switch (this.targetKind) {
            case ROOT -> this.rootPitch = Mth.wrapDegrees(v);
            case GROUP -> updateCurrentGroup(g -> g.withRotation(g.yaw(), v, g.roll()));
            case LAYER -> updateCurrentLayer(l -> l.withRotation(l.yaw(), v, l.roll()));
        }
    }

    private void setTargetRoll(float v) {
        switch (this.targetKind) {
            case ROOT -> this.rootRoll = Mth.wrapDegrees(v);
            case GROUP -> updateCurrentGroup(g -> g.withRotation(g.yaw(), g.pitch(), v));
            case LAYER -> updateCurrentLayer(l -> l.withRotation(l.yaw(), l.pitch(), v));
        }
    }

    private double getTargetScale() {
        return switch (this.targetKind) {
            case ROOT -> this.rootScale;
            case GROUP -> {
                HologramGroup g = currentGroup();
                yield g == null ? 1.0 : g.scale();
            }
            case LAYER -> {
                HologramLayer l = currentLayer();
                yield l == null ? 1.0 : l.scale();
            }
        };
    }

    private void setTargetScale(float v) {
        switch (this.targetKind) {
            case ROOT -> this.rootScale = Mth.clamp(v, 0.25F, 8.0F);
            case GROUP -> updateCurrentGroup(g -> g.withScale(v));
            case LAYER -> updateCurrentLayer(l -> l.withScale(v));
        }
    }

    private double getTargetSpin() {
        if (this.targetKind == TargetKind.GROUP) {
            HologramGroup g = currentGroup();
            return g == null ? 0.0 : g.spin();
        }
        HologramLayer l = currentLayer();
        return l == null ? 0.0 : l.spin();
    }

    private int getTargetSpinAxis() {
        if (this.targetKind == TargetKind.GROUP) {
            HologramGroup g = currentGroup();
            return g == null ? HologramSpec.AXIS_Y : g.spinAxis();
        }
        HologramLayer l = currentLayer();
        return l == null ? HologramSpec.AXIS_Y : l.spinAxis();
    }

    private void setTargetSpin(float v) {
        if (this.targetKind == TargetKind.GROUP)
            updateCurrentGroup(g -> g.withSpin(v, g.spinAxis()));
        else
            updateCurrentLayer(l -> l.withSpin(v, l.spinAxis()));
    }

    private void setTargetSpinAxis(int axis) {
        if (this.targetKind == TargetKind.GROUP)
            updateCurrentGroup(g -> g.withSpin(g.spin(), axis));
        else
            updateCurrentLayer(l -> l.withSpin(l.spin(), axis));
    }

    private double getTargetHover() {
        if (this.targetKind == TargetKind.GROUP) {
            HologramGroup g = currentGroup();
            return g == null ? 0.0 : g.hover();
        }
        HologramLayer l = currentLayer();
        return l == null ? 0.0 : l.hover();
    }

    private double getTargetHoverPeriod() {
        if (this.targetKind == TargetKind.GROUP) {
            HologramGroup g = currentGroup();
            return g == null ? 4.0 : g.hoverPeriod();
        }
        HologramLayer l = currentLayer();
        return l == null ? 4.0 : l.hoverPeriod();
    }

    private void setTargetHover(float v) {
        if (this.targetKind == TargetKind.GROUP)
            updateCurrentGroup(g -> g.withHover(v, g.hoverPeriod()));
        else
            updateCurrentLayer(l -> l.withHover(v, l.hoverPeriod()));
    }

    private void setTargetHoverPeriod(float v) {
        if (this.targetKind == TargetKind.GROUP)
            updateCurrentGroup(g -> g.withHover(g.hover(), v));
        else
            updateCurrentLayer(l -> l.withHover(l.hover(), v));
    }

    private List<HologramEffect> getTargetEffects() {
        if (this.targetKind == TargetKind.GROUP) {
            HologramGroup g = currentGroup();
            return g == null ? List.of() : g.effects();
        }
        if (this.targetKind == TargetKind.LAYER) {
            HologramLayer l = currentLayer();
            return l == null ? List.of() : l.effects();
        }
        return List.of();
    }

    private void setTargetEffects(List<HologramEffect> next) {
        if (this.targetKind == TargetKind.GROUP)
            updateCurrentGroup(g -> g.withEffects(next));
        else if (this.targetKind == TargetKind.LAYER)
            updateCurrentLayer(l -> l.withEffects(next));
    }

    private boolean canZeroTarget() {
        return getTargetOffsetX() != 0.0 || getTargetOffsetY() != 0.0 || getTargetOffsetZ() != 0.0;
    }

    private void zeroTarget() {
        pushUndo();
        setTargetOffsetX(0.0F);
        setTargetOffsetY(0.0F);
        setTargetOffsetZ(0.0F);
        rebuildInspector();
        refresh();
    }

    // ---------------------------------------------------------------- layer & group mutations

    private void addGroup() {
        if (this.groups.size() >= HologramGroup.MAX_GROUPS)
            return;
        pushUndo();
        int n = 1;
        while (indexOfGroup("g" + n) >= 0)
            n++;
        String gid = "g" + n;
        this.groups.add(HologramGroup.create(gid, "Group " + n));
        this.targetKind = TargetKind.GROUP;
        this.selectedGroupId = gid;
        rebuildInspector();
        refresh();
    }

    private void removeGroup(String groupId) {
        int idx = indexOfGroup(groupId);
        if (idx < 0)
            return;
        pushUndo();
        this.groups.remove(idx);
        for (int i = 0; i < this.layers.size(); i++) {
            if (groupId.equals(this.layers.get(i).groupId()))
                this.layers.set(i, this.layers.get(i).withGroupId(""));
        }
        if (this.targetKind == TargetKind.GROUP && groupId.equals(this.selectedGroupId)) {
            this.targetKind = TargetKind.LAYER;
            this.selectedLayer = 0;
            this.selectedGroupId = null;
        }
        clearSoloIfInvalid();
        rebuildInspector();
        refresh();
    }

    private void toggleGroupVisible(String groupId) {
        int idx = indexOfGroup(groupId);
        if (idx < 0)
            return;
        pushUndo();
        HologramGroup g = this.groups.get(idx);
        this.groups.set(idx, g.withVisible(!g.visible()));
        rebuildInspector();
        refresh();
    }

    private void toggleLayerVisible(int index) {
        if (index < 0 || index >= this.layers.size())
            return;
        pushUndo();
        HologramLayer l = this.layers.get(index);
        this.layers.set(index, l.withVisible(!l.visible()));
        rebuildInspector();
        refresh();
    }

    private void cycleLayerGroup(int index) {
        if (index < 0 || index >= this.layers.size() || this.groups.isEmpty())
            return;
        pushUndo();
        HologramLayer l = this.layers.get(index);
        String cur = l.groupId();
        String next;
        if (cur.isEmpty()) {
            next = this.groups.get(0).id();
        } else {
            int gIdx = indexOfGroup(cur);
            next = (gIdx < 0 || gIdx + 1 >= this.groups.size()) ? "" : this.groups.get(gIdx + 1).id();
        }
        this.layers.set(index, l.withGroupId(next));
        rebuildInspector();
        refresh();
    }

    private void duplicateLayer(int index) {
        if (index < 0 || index >= this.layers.size() || this.layers.size() >= HologramLayer.MAX_LAYERS)
            return;
        pushUndo();
        HologramLayer src = this.layers.get(index);
        HologramLayer copy = src.withOffset(src.offsetX(), src.offsetY() + 0.5F, src.offsetZ());
        this.layers.add(index + 1, copy);
        selectLayer(index + 1);
        refresh();
    }

    private void removeLayer(int index) {
        if (this.layers.size() <= 1 || index < 0 || index >= this.layers.size())
            return;
        pushUndo();
        this.layers.remove(index);
        if (this.selectedLayer >= this.layers.size())
            this.selectedLayer = this.layers.size() - 1;
        clearSoloIfInvalid();
        syncPickerToSelection();
        rebuildInspector();
        refresh();
    }

    private void moveLayer(int index, int delta) {
        int dst = index + delta;
        if (index < 0 || index >= this.layers.size() || dst < 0 || dst >= this.layers.size())
            return;
        pushUndo();
        HologramLayer moved = this.layers.remove(index);
        this.layers.add(dst, moved);
        this.selectedLayer = dst;
        if (this.soloLayerIndex == index) {
            this.soloLayerIndex = dst;
            HologramClient.setSoloLayer(this.id, dst);
        }
        rebuildInspector();
        refresh();
    }

    private static float layerStackHeight(HologramLayer l) {
        if (l.kind() == HologramLayer.Kind.PARTICLE)
            return 0.5F;
        if (l.kind() == HologramLayer.Kind.STRUCTURE)
            return HologramStructure.dimensions(l.data())[1] * l.scale();
        if (l.kind() == HologramLayer.Kind.IMAGE)
            return l.image().heightFor(l.id()) * l.scale();
        return l.scale();
    }

    private void addLayerFromPicker() {
        if (this.layers.size() >= HologramLayer.MAX_LAYERS)
            return;
        pushUndo();
        float topY = 0.0F;
        for (HologramLayer l : this.layers)
            topY = Math.max(topY, l.offsetY() + layerStackHeight(l));

        HologramLayer created = switch (this.pickMode) {
            case PICK_ENTITIES -> HologramLayer.entity(
                    this.pickedEntityId.isEmpty() ? "minecraft:zombie" : this.pickedEntityId, topY);
            case PICK_PARTICLES -> HologramLayer.particle(
                    this.pickedParticleId.isEmpty() ? "minecraft:end_rod" : this.pickedParticleId, topY + 0.5F);
            default -> HologramLayer.block(
                    this.pickedBlockId.isEmpty() ? "minecraft:glass" : this.pickedBlockId, Map.of(), topY);
        };
        if (this.targetKind == TargetKind.GROUP && this.selectedGroupId != null)
            created = created.withGroupId(this.selectedGroupId);

        this.layers.add(created);
        this.targetKind = TargetKind.LAYER;
        this.selectedLayer = this.layers.size() - 1;
        rebuildInspector();
        refresh();
    }

    private void startGrabMode() {
        commitInlineBox();
        HologramGrab.begin(this);
    }

    /** Appends layers grabbed from the world, stacking them on top and recording one undo step. */
    /**
     * Re-grab: part {@code index} takes the grabbed block, its state and its saved contents (chest items, sign text);
     * its place, size, effects and group stay. One undo step.
     */
    public void recaptureLayer(int index, HologramLayer grabbed) {
        if (index < 0 || index >= this.layers.size() || grabbed.kind() != HologramLayer.Kind.BLOCK)
            return;
        pushUndo();
        HologramLayer old = this.layers.get(index);
        this.layers.set(index, old.withContent(HologramLayer.Kind.BLOCK, grabbed.id(), grabbed.props(), grabbed.data()));
        this.targetKind = TargetKind.LAYER;
        this.selectedLayer = index;
        syncPickerToSelection();
        rebuildInspector();
        refresh();
    }

    public void addGrabbedLayers(List<HologramLayer> grabbed) {
        if (grabbed == null || grabbed.isEmpty() || this.layers.size() >= HologramLayer.MAX_LAYERS)
            return;
        pushUndo();
        float topY = 0.0F;
        for (HologramLayer l : this.layers)
            topY = Math.max(topY, l.offsetY() + layerStackHeight(l));
        String groupId = (this.targetKind == TargetKind.GROUP && this.selectedGroupId != null)
                ? this.selectedGroupId : "";
        for (HologramLayer incoming : grabbed) {
            if (this.layers.size() >= HologramLayer.MAX_LAYERS)
                break;
            HologramLayer placed = incoming.withOffset(incoming.offsetX(), topY + incoming.offsetY(), incoming.offsetZ());
            if (!groupId.isEmpty() && placed.groupId().isEmpty())
                placed = placed.withGroupId(groupId);
            this.layers.add(placed);
            topY = Math.max(topY, placed.offsetY() + layerStackHeight(placed));
        }
        this.targetKind = TargetKind.LAYER;
        this.selectedLayer = this.layers.size() - 1;
        syncPickerToSelection();
        rebuildInspector();
        refresh();
    }

    // ---------------------------------------------------------------- effects mutations

    private static int indexOfEffect(List<HologramEffect> list, HologramEffect.Type type) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).type() == type)
                return i;
        }
        return -1;
    }

    private void toggleEffect(HologramEffect.Type type) {
        List<HologramEffect> cur = getTargetEffects();
        int existing = indexOfEffect(cur, type);
        if (existing >= 0) {
            removeEffect(existing);
            return;
        }
        if (cur.size() >= MAX_EFFECTS)
            return;
        pushUndo();
        List<HologramEffect> next = new ArrayList<>(cur);
        next.add(HologramEffect.of(type));
        setTargetEffects(next);
        rebuildInspector();
        refresh();
    }

    private void removeEffect(int index) {
        List<HologramEffect> cur = getTargetEffects();
        if (index < 0 || index >= cur.size())
            return;
        pushUndo();
        List<HologramEffect> next = new ArrayList<>(cur);
        next.remove(index);
        setTargetEffects(next);
        rebuildInspector();
        refresh();
    }

    private void setEffectStrength(int index, float strength) {
        List<HologramEffect> cur = getTargetEffects();
        if (index < 0 || index >= cur.size())
            return;
        HologramEffect old = cur.get(index);
        List<HologramEffect> next = new ArrayList<>(cur);
        next.set(index, old.withStrength(strength));
        setTargetEffects(next);
        refresh();
    }

    private void setEffectSpeed(int index, float speed) {
        List<HologramEffect> cur = getTargetEffects();
        if (index < 0 || index >= cur.size())
            return;
        HologramEffect old = cur.get(index);
        List<HologramEffect> next = new ArrayList<>(cur);
        next.set(index, old.withSpeed(speed));
        setTargetEffects(next);
        refresh();
    }

    private void setEffectColor(int index, int color) {
        List<HologramEffect> cur = getTargetEffects();
        if (index < 0 || index >= cur.size())
            return;
        pushUndo();
        HologramEffect old = cur.get(index);
        List<HologramEffect> next = new ArrayList<>(cur);
        next.set(index, old.withColor(color));
        setTargetEffects(next);
        refresh();
    }

    // ---------------------------------------------------------------- inline number input

    private void openInlineBox(NumControl ctrl) {
        commitInlineBox();
        this.inlineControl = ctrl;
        this.inlineBox = new EditBox(this.font, ctrl.x + 2, ctrl.y + 4, ctrl.w - 4, ctrl.h - 6,
                Component.literal(ctrl.prefix));
        this.inlineBox.setBordered(false);
        this.inlineBox.setTextColor(ACCENT);
        String fmt = ctrl.decimals == 0 ? "%.0f" : (ctrl.decimals == 1 ? "%.1f" : "%.2f");
        this.inlineBox.setValue(String.format(Locale.ROOT, fmt, ctrl.get.getAsDouble()));
        this.inlineBox.moveCursorToEnd(false);
        this.inlineBox.setHighlightPos(0);
        addRenderableWidget(this.inlineBox);
        setFocused(this.inlineBox);
    }

    private void commitInlineBox() {
        if (this.inlineBox == null || this.inlineControl == null)
            return;
        try {
            double parsed = Double.parseDouble(this.inlineBox.getValue().trim());
            if (!Double.isNaN(parsed) && !Double.isInfinite(parsed)) {
                pushUndo();
                this.inlineControl.set.accept(clamp(parsed, this.inlineControl.min, this.inlineControl.max));
                refresh();
            }
        } catch (NumberFormatException ignored) {
        }
        cancelInlineBox();
    }

    private void cancelInlineBox() {
        if (this.inlineBox != null) {
            removeWidget(this.inlineBox);
            this.inlineBox = null;
        }
        this.inlineControl = null;
    }

    // ---------------------------------------------------------------- registries & filtering

    private static List<Block> allBlocks() {
        if (ALL_BLOCKS == null) {
            ALL_BLOCKS = BuiltInRegistries.BLOCK.stream()
                    .filter(block -> block.asItem() != Items.AIR)
                    .filter(block -> block.defaultBlockState().getRenderShape() == RenderShape.MODEL
                            || block.defaultBlockState().getRenderShape() == RenderShape.ENTITYBLOCK_ANIMATED
                            || block instanceof EntityBlock)
                    .sorted(Comparator.comparing(block -> BuiltInRegistries.BLOCK.getKey(block).toString()))
                    .toList();
        }
        return ALL_BLOCKS;
    }

    private static List<EntityEntry> allEntities() {
        if (ALL_ENTITIES == null) {
            List<EntityEntry> list = new ArrayList<>();
            for (var entry : BuiltInRegistries.ENTITY_TYPE.entrySet()) {
                ResourceLocation key = entry.getKey().location();
                EntityType<?> type = entry.getValue();
                Item egg = SpawnEggItem.byId(type);
                list.add(new EntityEntry(type, key.toString(), type.getDescription().getString(),
                        egg != null ? new ItemStack(egg) : ItemStack.EMPTY));
            }
            list.sort(Comparator.comparing(EntityEntry::id));
            ALL_ENTITIES = List.copyOf(list);
        }
        return ALL_ENTITIES;
    }

    private static List<String> allParticles() {
        if (ALL_PARTICLES == null) {
            ALL_PARTICLES = BuiltInRegistries.PARTICLE_TYPE.entrySet().stream()
                    .filter(entry -> HologramParticles.isSupported(entry.getKey().location(), entry.getValue()))
                    .map(entry -> entry.getKey().location().toString())
                    .sorted().toList();
        }
        return ALL_PARTICLES;
    }

    private void refreshFilter() {
        HologramSearch query = HologramSearch.parse(this.search == null ? "" : this.search.getValue());
        if (this.pickMode == PICK_BLOCKS) {
            List<Block> blocks = allBlocks();
            if (query.isEmpty()) {
                this.filteredBlocks = blocks;
            } else {
                List<Block> matches = new ArrayList<>();
                for (Block b : blocks) {
                    if (query.matchesBlock(b))
                        matches.add(b);
                }
                this.filteredBlocks = matches;
            }
        } else if (this.pickMode == PICK_ENTITIES) {
            List<EntityEntry> entities = allEntities();
            if (query.isEmpty()) {
                this.filteredEntities = entities;
            } else {
                List<EntityEntry> matches = new ArrayList<>();
                for (EntityEntry e : entities) {
                    if (query.matchesEntity(e.type(), e.id(), e.displayName()))
                        matches.add(e);
                }
                this.filteredEntities = matches;
            }
        } else {
            List<String> particles = allParticles();
            if (query.isEmpty()) {
                this.filteredParticles = particles;
            } else {
                List<String> matches = new ArrayList<>();
                for (String p : particles) {
                    if (query.matchesParticle(p))
                        matches.add(p);
                }
                this.filteredParticles = matches;
            }
        }
        this.scroll = Mth.clamp(this.scroll, 0, maxLeftScroll());
    }

    private int maxLeftScroll() {
        if (this.pickMode == PICK_BLOCKS)
            return Math.max(0, (this.filteredBlocks.size() + this.gridCols - 1) / this.gridCols - GRID_ROWS);
        if (this.pickMode == PICK_ENTITIES)
            return Math.max(0, this.filteredEntities.size() - LIST_VISIBLE);
        return Math.max(0, this.filteredParticles.size() - LIST_VISIBLE);
    }

    private int leftTotalRows() {
        if (this.pickMode == PICK_BLOCKS)
            return Math.max(1, (this.filteredBlocks.size() + this.gridCols - 1) / this.gridCols);
        if (this.pickMode == PICK_ENTITIES)
            return Math.max(1, this.filteredEntities.size());
        return Math.max(1, this.filteredParticles.size());
    }

    private int leftVisibleRows() {
        return this.pickMode == PICK_BLOCKS ? GRID_ROWS : LIST_VISIBLE;
    }

    private static String shortId(String id) {
        int colon = id.indexOf(':');
        return colon >= 0 ? id.substring(colon + 1) : id;
    }

    // ---------------------------------------------------------------- render

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, this.width, this.height, DIM);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        HologramCamera.setMovementBlocked(getFocused() instanceof EditBox || this.gizmo.isDragging()
                || this.activeNum != null || isInsidePanel(mouseX, mouseY));
        HologramCamera.setAnchor(targetWorldCenter());
        renderBackground(graphics, mouseX, mouseY, partialTick);
        this.gizmo.setClip(null); // the Creator sets its own on its frames; this editor's handles are never clipped

        if (!HologramClient.previewAnchored()) {
            this.gizmo.render(graphics, this.font, mouseX, mouseY, this.width, this.height,
                    targetWorldCenter(), (float) getTargetScale());
        }

        this.hoveredGridBlock = null;
        this.hoveredEntity = null;
        this.hoveredParticle = null;
        if (!this.pickerCollapsed)
            renderLeftPanel(graphics, mouseX, mouseY);
        renderRightPanel(graphics, mouseX, mouseY);

        for (FlatBtn btn : this.flatBtns)
            drawFlatBtn(graphics, btn, mouseX, mouseY);
        for (NumControl ctrl : this.numControls)
            drawNumControl(graphics, ctrl, mouseX, mouseY);

        String hint = "WASD/Space/Shift: fly  |  Scroll: zoom  |  R-drag: look  |  M-drag: pan  |  1-4 gizmo  |  F: frame cam  |  T: chat";
        int hintW = this.font.width(hint);
        int hintX = (this.width - hintW) / 2;
        int hintY = this.height - 13;
        graphics.fill(hintX - 6, hintY - 2, hintX + hintW + 6, hintY + 10, 0xA00D1117);
        graphics.drawString(this.font, hint, hintX, hintY, MUTED, false);

        super.render(graphics, mouseX, mouseY, partialTick);

        if (!this.pickerCollapsed) {
            int cardX = this.leftX + this.leftW + 6;
            double secs = HologramRenderer.animSeconds();
            if (this.hoveredGridBlock != null) {
                HologramPickerPreview.renderBlockCard(graphics, this.font, this.hoveredGridBlock,
                        cardX, this.hoveredItemY, this.height);
            } else if (this.hoveredEntity != null) {
                HologramPickerPreview.renderEntityCard(graphics, this.font,
                        this.hoveredEntity.id(), this.hoveredEntity.displayName(), this.hoveredEntity.icon(),
                        cardX, this.hoveredItemY, this.height, secs);
            } else if (this.hoveredParticle != null) {
                HologramPickerPreview.renderParticleCard(graphics, this.font, this.hoveredParticle,
                        cardX, this.hoveredItemY, this.height, secs);
            }
        }
    }

    private void drawPanel(GuiGraphics graphics, int x, int y, int w, int h, String title) {
        graphics.fill(x, y, x + w, y + h, PANEL_BG);
        graphics.renderOutline(x, y, w, h, PANEL_BORDER);
        graphics.drawString(this.font, title, x + 8, y + 6, ACCENT, false);
    }

    private void drawFlatBtn(GuiGraphics graphics, FlatBtn btn, int mouseX, int mouseY) {
        boolean hot = btn.enabled && btn.hit(mouseX, mouseY);
        int bg, border, txt;
        if (!btn.enabled) {
            bg = 0x55161C24;
            border = 0x22FFFFFF;
            txt = 0xFF556070;
        } else if (btn.solo) {
            bg = hot ? 0x77FFB84D : SOLO_BG;
            border = SOLO_BORDER;
            txt = 0xFFFFE4B5;
        } else if (btn.danger) {
            bg = hot ? DANGER_HOT : DANGER_BG;
            border = hot ? 0xAAFF5E6C : 0x44FF5E6C;
            txt = DANGER_TEXT;
        } else if (btn.active) {
            bg = hot ? 0x604CC9F0 : SURFACE_ACTIVE;
            border = ACCENT;
            txt = TEXT;
        } else {
            bg = hot ? SURFACE_HOT : SURFACE;
            border = hot ? 0x55FFFFFF : 0x28FFFFFF;
            txt = hot ? TEXT : MUTED;
        }
        graphics.fill(btn.x, btn.y, btn.x + btn.w, btn.y + btn.h, bg);
        graphics.renderOutline(btn.x, btn.y, btn.w, btn.h, border);
        String label = this.font.plainSubstrByWidth(btn.label, Math.max(4, btn.w - 4));
        graphics.drawString(this.font, label,
                btn.x + (btn.w - this.font.width(label)) / 2,
                btn.y + (btn.h - 8) / 2, txt, false);
    }

    private void drawNumControl(GuiGraphics graphics, NumControl ctrl, int mouseX, int mouseY) {
        boolean isEditing = this.inlineControl == ctrl;
        boolean hot = ctrl.hit(mouseX, mouseY) || this.activeNum == ctrl;
        graphics.fill(ctrl.x, ctrl.y, ctrl.x + ctrl.w, ctrl.y + ctrl.h, hot ? SURFACE_HOT : SURFACE);

        double val = ctrl.get.getAsDouble();
        if (ctrl.isSlider && !isEditing) {
            double frac = Mth.clamp((val - ctrl.min) / Math.max(1.0E-5, ctrl.max - ctrl.min), 0.0, 1.0);
            int fillW = (int) Math.round(frac * (ctrl.w - 2));
            if (fillW > 0)
                graphics.fill(ctrl.x + 1, ctrl.y + 1, ctrl.x + 1 + fillW, ctrl.y + ctrl.h - 1, 0x384CC9F0);
        }

        graphics.renderOutline(ctrl.x, ctrl.y, ctrl.w, ctrl.h,
                isEditing ? ACCENT : (hot ? 0x664CC9F0 : 0x28FFFFFF));

        if (!isEditing) {
            int ty = ctrl.y + (ctrl.h - 8) / 2;
            graphics.drawString(this.font, ctrl.prefix, ctrl.x + 4, ty, ctrl.prefixColor, false);
            String valStr = ctrl.formatVal(val);
            graphics.drawString(this.font, valStr, ctrl.x + ctrl.w - 4 - this.font.width(valStr), ty, ACCENT, false);
        }
    }

    private void renderLeftPanel(GuiGraphics graphics, int mouseX, int mouseY) {
        drawPanel(graphics, this.leftX, this.top, this.leftW, PANEL_H, "Content");

        graphics.fill(this.leftX + 8, this.top + 36, this.leftX + this.leftW - 8, this.top + 51, SURFACE);
        graphics.renderOutline(this.leftX + 8, this.top + 36, this.leftW - 16, 15,
                this.search != null && this.search.isFocused() ? ACCENT : 0x28FFFFFF);

        int gridX = this.leftX + 8;
        int gridY = gridTop();
        int gridW = gridWidth();
        int gridH = gridHeight();
        int maxScroll = maxLeftScroll();
        this.scroll = Mth.clamp(this.scroll, 0, maxScroll);

        HologramLayer selLayer = currentLayer();
        String activeId = selLayer == null ? "" : selLayer.id();

        if (this.pickMode == PICK_BLOCKS) {
            int first = this.scroll * this.gridCols;
            for (int index = 0; index < this.gridCols * GRID_ROWS; index++) {
                int entry = first + index;
                if (entry >= this.filteredBlocks.size())
                    break;
                Block entryBlock = this.filteredBlocks.get(entry);
                int x = gridX + (index % this.gridCols) * CELL;
                int y = gridY + (index / this.gridCols) * CELL;

                boolean hot = mouseX >= x && mouseX < x + CELL && mouseY >= y && mouseY < y + CELL;
                String bKey = BuiltInRegistries.BLOCK.getKey(entryBlock).toString();
                boolean selected = selLayer != null && selLayer.kind() == HologramLayer.Kind.BLOCK && bKey.equals(activeId);
                if (hot) {
                    this.hoveredGridBlock = entryBlock;
                    this.hoveredItemY = y;
                }
                if (selected)
                    graphics.fill(x, y, x + CELL, y + CELL, SURFACE_ACTIVE);
                else if (hot)
                    graphics.fill(x, y, x + CELL, y + CELL, SURFACE_HOT);

                graphics.renderItem(new ItemStack(entryBlock.asItem()), x + 1, y + 1);
            }
        } else if (this.pickMode == PICK_ENTITIES) {
            double secs = HologramRenderer.animSeconds();
            for (int row = 0; row < LIST_VISIBLE; row++) {
                int entryIdx = this.scroll + row;
                if (entryIdx >= this.filteredEntities.size())
                    break;
                EntityEntry e = this.filteredEntities.get(entryIdx);
                int y = gridY + row * LIST_ROW_H;
                boolean hot = mouseX >= gridX && mouseX < gridX + gridW && mouseY >= y && mouseY < y + LIST_ROW_H - 1;
                if (hot) {
                    this.hoveredEntity = e;
                    this.hoveredItemY = y;
                }
                boolean selected = selLayer != null && selLayer.kind() == HologramLayer.Kind.ENTITY && e.id().equals(activeId);
                graphics.fill(gridX, y, gridX + gridW, y + LIST_ROW_H - 1,
                        selected ? SURFACE_ACTIVE : (hot ? SURFACE_HOT : SURFACE));
                boolean drew3d = HologramPickerPreview.drawEntityIcon(
                        graphics, e.id(), gridX + 1, y + 1, 13, 30.0F, secs);
                if (!drew3d && !e.icon().isEmpty()) {
                    graphics.pose().pushPose();
                    graphics.pose().translate(gridX + 1, y + 1, 0);
                    graphics.pose().scale(0.75F, 0.75F, 1.0F);
                    graphics.renderItem(e.icon(), 0, 0);
                    graphics.pose().popPose();
                }
                int textX = gridX + 16;
                String label = this.font.plainSubstrByWidth(e.displayName(), gridW - (textX - gridX) - 2);
                graphics.drawString(this.font, label, textX, y + 3, selected ? ACCENT : TEXT, false);
            }
        } else {
            double secs = HologramRenderer.animSeconds();
            for (int row = 0; row < LIST_VISIBLE; row++) {
                int entryIdx = this.scroll + row;
                if (entryIdx >= this.filteredParticles.size())
                    break;
                String p = this.filteredParticles.get(entryIdx);
                int y = gridY + row * LIST_ROW_H;
                boolean hot = mouseX >= gridX && mouseX < gridX + gridW && mouseY >= y && mouseY < y + LIST_ROW_H - 1;
                if (hot) {
                    this.hoveredParticle = p;
                    this.hoveredItemY = y;
                }
                boolean selected = selLayer != null && selLayer.kind() == HologramLayer.Kind.PARTICLE && p.equals(activeId);
                graphics.fill(gridX, y, gridX + gridW, y + LIST_ROW_H - 1,
                        selected ? SURFACE_ACTIVE : (hot ? SURFACE_HOT : SURFACE));
                HologramPickerPreview.drawParticleIcon(graphics, p, gridX + 2, y + 1, 12, secs);
                String label = this.font.plainSubstrByWidth(shortId(p), gridW - 18);
                graphics.drawString(this.font, label, gridX + 16, y + 3, selected ? ACCENT : TEXT, false);
            }
        }

        if (maxScroll > 0) {
            int barX = scrollbarX();
            int barHeight = Math.max(14, gridH * leftVisibleRows() / leftTotalRows());
            int barY = gridY + (gridH - barHeight) * this.scroll / maxScroll;
            boolean barHot = this.draggingScrollbar
                    || (mouseX >= barX - 2 && mouseX <= barX + 6 && mouseY >= gridY && mouseY < gridY + gridH);
            graphics.fill(barX, gridY, barX + 4, gridY + gridH, 0x28FFFFFF);
            graphics.fill(barX, barY, barX + 4, barY + barHeight, barHot ? ACCENT : 0xAA4CC9F0);
        }

        int infoY = gridY + gridH + 6;
        if (selLayer != null && selLayer.kind() == HologramLayer.Kind.STRUCTURE) {
            int[] dims = HologramStructure.dimensions(selLayer.data());
            int blocks = HologramStructure.blockCount(selLayer.data());
            graphics.drawString(this.font, this.font.plainSubstrByWidth(
                    "Structure " + dims[0] + "x" + dims[1] + "x" + dims[2], this.leftW - 16),
                    this.leftX + 8, infoY, ACCENT, false);
            graphics.drawString(this.font, blocks + (blocks == 1 ? " block" : " blocks"),
                    this.leftX + 8, infoY + 12, TEXT, false);
            graphics.drawString(this.font, "Replace disabled", this.leftX + 8, infoY + 25, MUTED, false);
            graphics.drawString(this.font, "+ Add below: new layer", this.leftX + 8, infoY + 37, MUTED, false);
        } else if (selLayer != null && selLayer.kind() == HologramLayer.Kind.IMAGE) {
            HologramImage image = selLayer.image();
            String size = String.format(Locale.ROOT, "%.2f x %.2f blocks", image.width(), image.heightFor(selLayer.id()));
            graphics.drawString(this.font, this.font.plainSubstrByWidth(selLayer.shortName(), this.leftW - 16),
                    this.leftX + 8, infoY, ACCENT, false);
            graphics.drawString(this.font, size, this.leftX + 8, infoY + 12, TEXT, false);
            graphics.drawString(this.font, "Replace disabled", this.leftX + 8, infoY + 25, MUTED, false);
            // Uploading needs a file picker and the asset library; only the web editor has those.
            graphics.drawString(this.font, this.font.plainSubstrByWidth("New images: Web editor", this.leftW - 16),
                    this.leftX + 8, infoY + 37, MUTED, false);
        } else if (this.pickMode == PICK_BLOCKS) {
            BlockState state = currentBlockState();
            Block currentBlock = state == null ? HologramStates.blockOf(this.pickedBlockId) : state.getBlock();
            String name = currentBlock == null ? "none" : currentBlock.getName().getString();
            graphics.drawString(this.font, this.font.plainSubstrByWidth(name, this.leftW - 16),
                    this.leftX + 8, infoY, TEXT, false);

            if (state != null) {
                List<Property<?>> properties = HologramStates.properties(state);
                for (int i = 0; i < Math.min(properties.size(), PROP_ROWS); i++) {
                    Property<?> property = properties.get(i);
                    int y = infoY + 12 + i * PROP_PITCH;
                    boolean hot = mouseX >= this.leftX + 8 && mouseX < this.leftX + this.leftW - 8
                            && mouseY >= y && mouseY < y + PROP_PITCH - 2;
                    graphics.fill(this.leftX + 8, y, this.leftX + this.leftW - 8, y + PROP_PITCH - 2,
                            hot ? SURFACE_HOT : SURFACE);
                    graphics.drawString(this.font, property.getName(), this.leftX + 12, y + 3, MUTED, false);
                    String value = HologramStates.valueOf(state, property);
                    graphics.drawString(this.font, value,
                            this.leftX + this.leftW - 12 - this.font.width(value), y + 3, ACCENT, false);
                }
            }
        } else if (this.pickMode == PICK_ENTITIES) {
            HologramLayer cur = currentLayer();
            String entityId = (cur != null && cur.kind() == HologramLayer.Kind.ENTITY) ? cur.id() : this.pickedEntityId;
            graphics.drawString(this.font, this.font.plainSubstrByWidth(entityId, this.leftW - 16),
                    this.leftX + 8, infoY, ACCENT, false);
            if (cur != null && cur.kind() == HologramLayer.Kind.ENTITY) {
                List<String[]> rows = entityPropRows(cur);
                for (int i = 0; i < Math.min(rows.size(), PROP_ROWS); i++) {
                    String[] row = rows.get(i);
                    int y = infoY + 12 + i * PROP_PITCH;
                    boolean hot = mouseX >= this.leftX + 8 && mouseX < this.leftX + this.leftW - 8
                            && mouseY >= y && mouseY < y + PROP_PITCH - 2;
                    graphics.fill(this.leftX + 8, y, this.leftX + this.leftW - 8, y + PROP_PITCH - 2,
                            hot ? SURFACE_HOT : SURFACE);
                    graphics.drawString(this.font, row[0], this.leftX + 12, y + 3, MUTED, false);
                    String value = this.font.plainSubstrByWidth(row[1], this.leftW - 76);
                    graphics.drawString(this.font, value,
                            this.leftX + this.leftW - 12 - this.font.width(value), y + 3, ACCENT, false);
                }
            } else {
                graphics.drawString(this.font, "Click: set selected layer", this.leftX + 8, infoY + 14, MUTED, false);
                graphics.drawString(this.font, "+ Add below: new layer", this.leftX + 8, infoY + 26, MUTED, false);
            }
        } else {
            graphics.drawString(this.font, this.font.plainSubstrByWidth(this.pickedParticleId, this.leftW - 16),
                    this.leftX + 8, infoY, ACCENT, false);
            graphics.drawString(this.font, "Click: set selected layer", this.leftX + 8, infoY + 14, MUTED, false);
            graphics.drawString(this.font, "+ Add below: new layer", this.leftX + 8, infoY + 26, MUTED, false);
        }
    }

    private void renderRightPanel(GuiGraphics graphics, int mouseX, int mouseY) {
        drawPanel(graphics, this.rightX, this.top, this.rightW, PANEL_H, "Inspector");
        int rx = this.rightX + 8;
        int rw = this.rightW - 16;
        if (this.timeline != null) {
            // Read only: keyframes are edited in the web editor, the Studio only carries them to the save.
            int tx = rx + this.font.width("Inspector") + 8;
            int tw = this.rightX + this.rightW - 8 - tx;
            String line = timelineLabel(this.timeline.summary(), tw);
            graphics.drawString(this.font, line, this.rightX + this.rightW - 8 - this.font.width(line), this.top + 6,
                    0xFFE0B860, false);
            if (mouseX >= tx && mouseX < tx + tw && mouseY >= this.top + 4 && mouseY < this.top + 16)
                graphics.renderComponentTooltip(this.font, List.of(
                        net.minecraft.network.chat.Component.literal("Timeline: " + this.timeline.summary()),
                        net.minecraft.network.chat.Component.literal("Read only here: keyframes are edited in the Web editor.")
                                .withStyle(net.minecraft.ChatFormatting.GRAY)), mouseX, mouseY);
        }

        if (this.tab == TAB_MAIN) {
            HologramLayer layer = currentLayer();
            graphics.drawString(this.font, "Position", rx, this.top + 58, MUTED, false);
            if (layer != null && layer.kind() == HologramLayer.Kind.PARTICLE) {
                graphics.drawString(this.font, "Particle Emitter", rx, this.top + 91, MUTED, false);
            } else {
                graphics.drawString(this.font, "Rotation", rx, this.top + 91, MUTED, false);
                graphics.drawString(this.font, "Display", rx, this.top + 124, MUTED, false);
                if (layer != null && layer.kind() == HologramLayer.Kind.STRUCTURE) {
                    int[] dims = HologramStructure.dimensions(layer.data());
                    int blocks = HologramStructure.blockCount(layer.data());
                    int bes = HologramStructure.blockEntityCount(layer.data());
                    String info = dims[0] + "x" + dims[1] + "x" + dims[2] + " \u00B7 "
                            + blocks + (blocks == 1 ? " block" : " blocks")
                            + (bes > 0 ? (" \u00B7 " + bes + " BE") : "");
                    int sy = this.top + 186;
                    graphics.fill(rx, sy, rx + rw, sy + 16, SURFACE);
                    graphics.renderOutline(rx, sy, rw, 16, 0x334CC9F0);
                    graphics.drawString(this.font, this.font.plainSubstrByWidth(info, rw - 8),
                            rx + 4, sy + 4, ACCENT, false);
                }
            }
        } else if (this.tab == TAB_ANIMATE) {
            if (this.targetKind == TargetKind.ROOT) {
                graphics.drawString(this.font, "Walk-in Reveal (Whole Hologram)", rx, this.top + 58, MUTED, false);
            } else if (this.targetKind == TargetKind.LAYER) {
                HologramLayer l = currentLayer();
                if (l != null && !l.groupId().isEmpty()) {
                    HologramGroup g = currentGroupById(l.groupId());
                    if (g != null) {
                        graphics.drawString(this.font, "Stacks with " + g.name(),
                                rx, this.top + PANEL_H - 42, 0xFF7FA8C9, false);
                    }
                }
            }
            if (this.targetKind != TargetKind.ROOT && effectIndices(true).isEmpty()) {
                graphics.drawString(this.font, "Click a pill to add an animation.", rx, this.top + PANEL_H - 92, MUTED, false);
                graphics.drawString(this.font, "Add the same one twice for 2 axes.", rx, this.top + PANEL_H - 81, MUTED, false);
            }
        } else if (this.tab == TAB_FX) {
            if (this.targetKind == TargetKind.ROOT) {
                graphics.drawString(this.font, "FX are per-layer or per-group", rx, this.top + 62, MUTED, false);
                graphics.drawString(this.font, "so layers stay independent.", rx, this.top + 73, MUTED, false);
            } else {
                List<HologramEffect> fxList = getTargetEffects();
                List<Integer> fxIdx = effectIndices(false);
                if (fxIdx.isEmpty()) {
                    graphics.drawString(this.font, "Click an effect pill above", rx, this.top + 104, MUTED, false);
                } else {
                    int y = this.top + 95;
                    int maxCardY = this.top + PANEL_H - 32;
                    for (int n = this.fxScroll; n < fxIdx.size(); n++) {
                        HologramEffect fx = fxList.get(fxIdx.get(n));
                        int cardH = fx.type() == HologramEffect.Type.TINT ? 38 : 21;
                        if (y + cardH > maxCardY)
                            break;
                        if (fx.type() == HologramEffect.Type.TINT) {
                            int swY = y + 20;
                            int swW = (rw - (TINT_COLORS.length - 1) * 2) / TINT_COLORS.length;
                            for (int c = 0; c < TINT_COLORS.length; c++) {
                                int sx = rx + c * (swW + 2);
                                boolean sel = fx.color() == TINT_COLORS[c];
                                graphics.fill(sx, swY, sx + swW, swY + 13, 0xFF000000 | TINT_COLORS[c]);
                                graphics.renderOutline(sx, swY, swW, 13, sel ? 0xFFFFFFFF : 0x55000000);
                            }
                        }
                        y += cardH + 3;
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- input

    private boolean isInsidePanel(double mouseX, double mouseY) {
        boolean inLeft = !this.pickerCollapsed
                && mouseX >= this.leftX && mouseX < this.leftX + this.leftW
                && mouseY >= this.top && mouseY < this.top + PANEL_H;
        boolean inRight = mouseX >= this.rightX && mouseX < this.rightX + this.rightW
                && mouseY >= this.top && mouseY < this.top + PANEL_H;
        boolean inTopBar = mouseY >= 3 && mouseY <= 23;
        return inLeft || inRight || inTopBar;
    }

    private void updateScrollFromMouseY(double mouseY) {
        int maxScroll = maxLeftScroll();
        if (maxScroll <= 0)
            return;
        int gridY = gridTop();
        int gridH = gridHeight();
        int barHeight = Math.max(14, gridH * leftVisibleRows() / leftTotalRows());
        int track = Math.max(1, gridH - barHeight);
        double frac = Mth.clamp((mouseY - gridY - barHeight * 0.5) / track, 0.0, 1.0);
        this.scroll = (int) Math.round(frac * maxScroll);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (this.inlineBox != null && this.inlineControl != null && !this.inlineControl.hit(mouseX, mouseY))
            commitInlineBox();

        if (super.mouseClicked(mouseX, mouseY, button))
            return true;

        if (button == 0) {
            for (FlatBtn btn : this.flatBtns) {
                if (btn.enabled && btn.hit(mouseX, mouseY)) {
                    btn.onClick.run();
                    return true;
                }
            }
        }

        // TINT swatches on FX tab
        if (this.tab == TAB_FX && this.targetKind != TargetKind.ROOT && button == 0) {
            List<HologramEffect> fxList = getTargetEffects();
            int rx = this.rightX + 8;
            int rw = this.rightW - 16;
            int y = this.top + 95;
            int maxCardY = this.top + PANEL_H - 32;
            List<Integer> fxIdx = effectIndices(false);
            for (int n = this.fxScroll; n < fxIdx.size(); n++) {
                int i = fxIdx.get(n);
                HologramEffect fx = fxList.get(i);
                int cardH = fx.type() == HologramEffect.Type.TINT ? 38 : 21;
                if (y + cardH > maxCardY)
                    break;
                if (fx.type() == HologramEffect.Type.TINT) {
                    int swY = y + 20;
                    int swW = (rw - (TINT_COLORS.length - 1) * 2) / TINT_COLORS.length;
                    for (int c = 0; c < TINT_COLORS.length; c++) {
                        int sx = rx + c * (swW + 2);
                        if (mouseX >= sx && mouseX < sx + swW && mouseY >= swY && mouseY < swY + 13) {
                            setEffectColor(i, TINT_COLORS[c]);
                            return true;
                        }
                    }
                }
                y += cardH + 3;
            }
        }

        // Numeric controls
        for (NumControl ctrl : this.numControls) {
            if (!ctrl.hit(mouseX, mouseY))
                continue;
            if (button == 1) {
                pushUndo();
                ctrl.set.accept(ctrl.defaultVal);
                refresh();
                return true;
            }
            if (button == 0) {
                this.activeNum = ctrl;
                this.numDragStartX = mouseX;
                this.numDragStartVal = ctrl.get.getAsDouble();
                this.numDragged = false;
                this.numUndoPushed = false;
                if (ctrl.isSlider) {
                    pushUndo();
                    this.numUndoPushed = true;
                    applySlider(ctrl, mouseX);
                }
                return true;
            }
        }

        if (!this.pickerCollapsed && clickLeftPanel(mouseX, mouseY, button))
            return true;

        if (!isInsidePanel(mouseX, mouseY)) {
            setFocused(null);
            if (button == 1) {
                this.orbiting = true;
                return true;
            }
            if (button == 2) {
                this.panning = true;
                return true;
            }
            if (button == 0) {
                if (!HologramClient.previewAnchored()
                        && this.gizmo.beginDrag(mouseX, mouseY, this.width, this.height, targetWorldCenter(),
                        (float) getTargetOffsetX(), (float) getTargetOffsetY(), (float) getTargetOffsetZ(),
                        (float) getTargetYaw(), (float) getTargetPitch(), (float) getTargetRoll(),
                        (float) getTargetScale())) {
                    pushUndo();
                    return true;
                }
                this.orbiting = true;
                return true;
            }
        }
        return false;
    }

    private void applySlider(NumControl ctrl, double mouseX) {
        double frac = Mth.clamp((mouseX - (ctrl.x + 2)) / Math.max(1.0, ctrl.w - 4), 0.0, 1.0);
        double raw = ctrl.min + frac * (ctrl.max - ctrl.min);
        if (!hasShiftDown() && ctrl.step > 0.0)
            raw = Math.rint(raw / ctrl.step) * ctrl.step;
        ctrl.set.accept(clamp(raw, ctrl.min, ctrl.max));
        refresh();
    }

    private void gizmoUpdate(double mouseX, double mouseY) {
        // The drag moves the others itself from their own start poses (multiFollow), so the diff hook stays off.
        this.replicating++;
        try {
            gizmoUpdateInner(mouseX, mouseY);
        } finally {
            this.replicating--;
        }
    }

    private void gizmoUpdateInner(double mouseX, double mouseY) {
        this.gizmo.updateDrag(mouseX, mouseY, this.width, this.height,
                1.0F, hasShiftDown(), new HologramGizmo.Target() {
                    @Override
                    public void setOffset(float x, float y, float z) {
                        setTargetOffsetX(x);
                        setTargetOffsetY(y);
                        setTargetOffsetZ(z);
                        multiFollow();
                        refresh();
                    }

                    @Override
                    public void setRotation(float y, float p, float r) {
                        setTargetYaw(y);
                        setTargetPitch(p);
                        setTargetRoll(r);
                        multiFollow();
                        refresh();
                    }

                    @Override
                    public void setScale(float s) {
                        setTargetScale(s);
                        multiFollow();
                        refresh();
                    }
                });
    }

    // ---------------------------------------------------------------- several selected items (Creator)
    //
    // The primary item (a part, selectedLayer, or a group, selectedGroupId) is what every control and the gizmo's
    // absolute values talk about. `multi` holds the uids of the other parts and `multiGroups` the ids of the other
    // groups picked with Shift/Ctrl-click. Two ways an edit reaches them (see HologramMultiEdit):
    //  - the gizmo reads the primary's new absolute value, turns it into a change since the drag began and gives every
    //    other item its own start value plus that change (Move: same step; Turn: same angles round each item's own
    //    pivot; Size: each item's size times the same factor);
    //  - every other edit (sliders, chips, tiles, typed values) goes through updateCurrentLayer/Group, which diffs the
    //    primary before and after and fans the difference out (fanOut). One undo step: the Creator pushes it once.
    // A part whose group is also selected is "covered": the group already moves/glows/tints it, so it is left out of
    // pose and shared changes (no double transform) and only gets part-only ones (stretch, props of the same kind).

    /** Uids of the selected parts besides the primary one, in the order they were picked. */
    private final java.util.LinkedHashSet<String> multi = new java.util.LinkedHashSet<>();
    /** Ids of the selected groups besides the primary one. */
    private final java.util.LinkedHashSet<String> multiGroups = new java.util.LinkedHashSet<>();
    /** Drag start: "L:uid" / "G:id" -> offset x/y/z, yaw, pitch, roll, scale of each extra item; empty when no multi drag runs. */
    private final Map<String, float[]> multiStart = new java.util.HashMap<>();
    private float[] multiPrimaryStart = new float[7];
    /** >0 while a write must not fan out (a gizmo drag follows by itself, a fanned-out write is not an edit). */
    private int replicating;
    /** How the next effect-list edit of the primary reaches the others (see {@link HologramMultiEdit.Effects}). */
    private HologramMultiEdit.Effects effectsMode = HologramMultiEdit.Effects.EDIT;
    /** Dev checks: switches fan-out off, so the same checks must fail ("-PprimaryOnly"). */
    static final boolean PRIMARY_ONLY = Boolean.getBoolean("foxstweaks.multiPrimaryOnly");

    private int indexOfUid(String uid) {
        for (int i = 0; i < this.layers.size(); i++)
            if (uid.equals(this.layers.get(i).uid()))
                return i;
        return -1;
    }

    /**
     * Drops stale entries (removed items, the primary itself) and everything when the root is selected. A primary part
     * whose own group is also selected hands the primary role to that group: the group is what the handles and the
     * sliders then move, and the part stays selected (covered) so part-only settings still reach it.
     */
    private void pruneMulti() {
        if (this.targetKind == TargetKind.ROOT) {
            this.multi.clear();
            this.multiGroups.clear();
            return;
        }
        HologramLayer primary = currentLayer();
        HologramGroup pg = currentGroup();
        this.multi.removeIf(uid -> indexOfUid(uid) < 0 || (primary != null && uid.equals(primary.uid())));
        this.multiGroups.removeIf(gid -> indexOfGroup(gid) < 0 || (pg != null && gid.equals(pg.id())));
        if (primary != null && !primary.groupId().isEmpty() && this.multiGroups.contains(primary.groupId())) {
            String gid = primary.groupId();
            this.multiGroups.remove(gid);
            this.multi.add(primary.uid());
            this.targetKind = TargetKind.GROUP;
            this.selectedGroupId = gid;
            rebuildInspector();
        }
    }

    private HologramMultiEdit.Effects takeEffectsMode() {
        HologramMultiEdit.Effects m = this.effectsMode;
        this.effectsMode = HologramMultiEdit.Effects.EDIT;
        return m;
    }

    private boolean multiEditsOn() {
        if (PRIMARY_ONLY || this.replicating > 0)
            return false;
        pruneMulti();
        if (this.multi.isEmpty() && this.multiGroups.isEmpty())
            return false;
        var screen = Minecraft.getInstance().screen;
        // The ♪ panel is its own screen: edits made there still belong to the Creator's selection.
        return screen instanceof HologramCreatorScreen || (screen instanceof HologramAudioScreen && this.audioFromCreator);
    }

    /** True while the ♪ panel was opened from the Creator, so its edits reach the whole selection. */
    private boolean audioFromCreator;

    /** True when one of the part's own group is selected (the primary group or another picked one). */
    private boolean covered(HologramLayer l) {
        String g = l.groupId();
        return !g.isEmpty() && (this.multiGroups.contains(g) || (this.targetKind == TargetKind.GROUP && g.equals(this.selectedGroupId)));
    }

    /** The primary part first, then the other selected parts; one entry or none when a single thing is selected. */
    private List<HologramLayer> multiSelection() {
        pruneMulti();
        List<HologramLayer> out = new ArrayList<>();
        HologramLayer primary = currentLayer();
        if (primary != null)
            out.add(primary);
        for (String uid : this.multi) {
            int i = indexOfUid(uid);
            if (i >= 0)
                out.add(this.layers.get(i));
        }
        return out;
    }

    private static float[] poseOf(HologramLayer l) {
        return new float[] { l.offsetX(), l.offsetY(), l.offsetZ(), l.yaw(), l.pitch(), l.roll(), l.scale() };
    }

    private static float[] poseOf(HologramGroup g) {
        return new float[] { g.offsetX(), g.offsetY(), g.offsetZ(), g.yaw(), g.pitch(), g.roll(), g.scale() };
    }

    private float[] primaryPose() {
        HologramLayer l = currentLayer();
        if (l != null)
            return poseOf(l);
        HologramGroup g = currentGroup();
        return g != null ? poseOf(g) : new float[] { 0, 0, 0, 0, 0, 0, 1 };
    }

    /** Every other selected item takes the change the primary just made. */
    private void fanOut(HologramMultiEdit.Change c) {
        if (c.isEmpty())
            return;
        for (String uid : List.copyOf(this.multi)) {
            int i = indexOfUid(uid);
            if (i < 0)
                continue;
            HologramLayer t = this.layers.get(i);
            HologramLayer n = HologramMultiEdit.apply(t, c, covered(t));
            if (n.equals(t))
                continue;
            this.layers.set(i, n);
            if (!n.effects().equals(t.effects()))
                tlRemapEffects(HologramTimeline.TargetKind.LAYER, uid, tlEffectMap(t.effects(), n.effects()));
        }
        for (String gid : List.copyOf(this.multiGroups)) {
            int i = indexOfGroup(gid);
            if (i < 0)
                continue;
            HologramGroup t = this.groups.get(i);
            HologramGroup n = HologramMultiEdit.apply(t, c);
            if (n.equals(t))
                continue;
            this.groups.set(i, n);
            if (!n.effects().equals(t.effects()))
                tlRemapEffects(HologramTimeline.TargetKind.GROUP, gid, tlEffectMap(t.effects(), n.effects()));
        }
    }

    /** Timeline address of every other selected item that takes pose and shared changes (covered parts left out). */
    private List<Map.Entry<HologramTimeline.TargetKind, String>> otherTargets() {
        List<Map.Entry<HologramTimeline.TargetKind, String>> out = new ArrayList<>();
        pruneMulti();
        for (String uid : this.multi) {
            int i = indexOfUid(uid);
            if (i >= 0 && !covered(this.layers.get(i)))
                out.add(Map.entry(HologramTimeline.TargetKind.LAYER, uid));
        }
        for (String gid : this.multiGroups)
            if (indexOfGroup(gid) >= 0)
                out.add(Map.entry(HologramTimeline.TargetKind.GROUP, gid));
        return out;
    }

    /** Keeps every other selected item in step with the primary while a handle is dragged. */
    private void multiFollow() {
        if (this.multiStart.isEmpty())
            return;
        float[] p = primaryPose();
        float dx = p[0] - this.multiPrimaryStart[0], dy = p[1] - this.multiPrimaryStart[1], dz = p[2] - this.multiPrimaryStart[2];
        float dyaw = Mth.wrapDegrees(p[3] - this.multiPrimaryStart[3]);
        float dpitch = Mth.wrapDegrees(p[4] - this.multiPrimaryStart[4]);
        float droll = Mth.wrapDegrees(p[5] - this.multiPrimaryStart[5]);
        float factor = this.multiPrimaryStart[6] > 1.0E-4F ? p[6] / this.multiPrimaryStart[6] : 1.0F;
        for (var e : this.multiStart.entrySet()) {
            float[] s = e.getValue();
            float ox = Mth.clamp(s[0] + dx, -16.0F, 16.0F), oy = Mth.clamp(s[1] + dy, -16.0F, 16.0F), oz = Mth.clamp(s[2] + dz, -16.0F, 16.0F);
            float sc = Mth.clamp(s[6] * factor, 0.25F, 8.0F);
            if (e.getKey().startsWith("L:")) {
                int i = indexOfUid(e.getKey().substring(2));
                if (i >= 0)
                    this.layers.set(i, this.layers.get(i).withOffset(ox, oy, oz)
                            .withRotation(Mth.wrapDegrees(s[3] + dyaw), Mth.wrapDegrees(s[4] + dpitch), Mth.wrapDegrees(s[5] + droll))
                            .withScale(sc));
            } else {
                int i = indexOfGroup(e.getKey().substring(2));
                if (i >= 0)
                    this.groups.set(i, this.groups.get(i).withOffset(ox, oy, oz)
                            .withRotation(Mth.wrapDegrees(s[3] + dyaw), Mth.wrapDegrees(s[4] + dpitch), Mth.wrapDegrees(s[5] + droll))
                            .withScale(sc));
            }
        }
    }

    /** Remembers the pose of every selected item that follows the primary when a handle drag starts. */
    private void multiBegin() {
        this.multiStart.clear();
        if (PRIMARY_ONLY)
            return;
        pruneMulti();
        if (this.multi.isEmpty() && this.multiGroups.isEmpty())
            return;
        this.multiPrimaryStart = primaryPose();
        for (String uid : this.multi) {
            int i = indexOfUid(uid);
            if (i >= 0 && !covered(this.layers.get(i)))
                this.multiStart.put("L:" + uid, poseOf(this.layers.get(i)));
        }
        for (String gid : this.multiGroups) {
            int i = indexOfGroup(gid);
            if (i >= 0)
                this.multiStart.put("G:" + gid, poseOf(this.groups.get(i)));
        }
    }

    private boolean clickLeftPanel(double mouseX, double mouseY, int button) {
        int gridX = this.leftX + 8;
        int gridY = gridTop();
        int gridW = gridWidth();
        int gridH = gridHeight();
        int barX = scrollbarX();

        if (maxLeftScroll() > 0 && mouseX >= barX - 2 && mouseX <= barX + 8
                && mouseY >= gridY && mouseY < gridY + gridH) {
            this.draggingScrollbar = true;
            updateScrollFromMouseY(mouseY);
            return true;
        }

        if (this.pickMode == PICK_BLOCKS) {
            if (mouseX >= gridX && mouseX < gridX + gridW && mouseY >= gridY && mouseY < gridY + gridH) {
                int col = (int) ((mouseX - gridX) / CELL);
                int row = (int) ((mouseY - gridY) / CELL);
                int entry = (this.scroll + row) * this.gridCols + col;
                if (entry >= 0 && entry < this.filteredBlocks.size()) {
                    pickBlock(this.filteredBlocks.get(entry));
                    return true;
                }
                return false;
            }

            BlockState state = currentBlockState();
            if (state != null) {
                List<Property<?>> properties = HologramStates.properties(state);
                int infoY = gridY + gridH + 6;
                for (int i = 0; i < Math.min(properties.size(), PROP_ROWS); i++) {
                    int y = infoY + 12 + i * PROP_PITCH;
                    if (mouseX >= this.leftX + 8 && mouseX < this.leftX + this.leftW - 8
                            && mouseY >= y && mouseY < y + PROP_PITCH - 2) {
                        cycleProperty(properties.get(i), state, button == 1 ? -1 : 1);
                        return true;
                    }
                }
            }
            return false;
        }

        if (mouseX >= gridX && mouseX < gridX + gridW && mouseY >= gridY && mouseY < gridY + gridH) {
            int row = (int) ((mouseY - gridY) / LIST_ROW_H);
            int entryIdx = this.scroll + row;
            if (this.pickMode == PICK_ENTITIES && entryIdx >= 0 && entryIdx < this.filteredEntities.size()) {
                pickEntity(this.filteredEntities.get(entryIdx).id());
                return true;
            }
            if (this.pickMode == PICK_PARTICLES && entryIdx >= 0 && entryIdx < this.filteredParticles.size()) {
                pickParticle(this.filteredParticles.get(entryIdx));
                return true;
            }
        }
        if (this.pickMode == PICK_ENTITIES) {
            HologramLayer cur = currentLayer();
            if (cur != null && cur.kind() == HologramLayer.Kind.ENTITY) {
                int infoY = gridY + gridH + 6;
                int count = Math.min(entityPropRows(cur).size(), PROP_ROWS);
                for (int i = 0; i < count; i++) {
                    int y = infoY + 12 + i * PROP_PITCH;
                    if (mouseX >= this.leftX + 8 && mouseX < this.leftX + this.leftW - 8
                            && mouseY >= y && mouseY < y + PROP_PITCH - 2) {
                        cycleEntityPropRow(cur, i, button == 1 ? -1 : 1);
                        return true;
                    }
                }
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.draggingScrollbar) {
            updateScrollFromMouseY(mouseY);
            return true;
        }
        if (this.activeNum != null) {
            if (Math.abs(mouseX - this.numDragStartX) > 3.0) {
                if (!this.numDragged && !this.numUndoPushed) {
                    pushUndo();
                    this.numUndoPushed = true;
                }
                this.numDragged = true;
            }
            if (this.activeNum.isSlider) {
                applySlider(this.activeNum, mouseX);
            } else if (this.numDragged) {
                double dx = mouseX - this.numDragStartX;
                double sensitivity = (hasShiftDown() ? 0.25 : 1.0) * this.activeNum.step / 8.0;
                double next = this.numDragStartVal + dx * sensitivity;
                if (!hasShiftDown() && this.activeNum.step > 0.0)
                    next = Math.rint(next / this.activeNum.step) * this.activeNum.step;
                this.activeNum.set.accept(clamp(next, this.activeNum.min, this.activeNum.max));
                refresh();
            }
            return true;
        }
        if (this.orbiting) {
            if (HologramCamera.isActive())
                HologramCamera.turn(dragX, dragY);
            else if (this.minecraft != null && this.minecraft.player != null)
                this.minecraft.player.turn(dragX * 4.0, dragY * 4.0);
            return true;
        }
        if (this.panning) {
            if (HologramCamera.isActive())
                HologramCamera.pan(dragX, dragY);
            return true;
        }
        if (this.gizmo.isDragging()) {
            gizmoUpdate(mouseX, mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        this.draggingScrollbar = false;
        this.orbiting = false;
        this.panning = false;
        if (this.activeNum != null) {
            NumControl released = this.activeNum;
            boolean wasDragged = this.numDragged;
            this.activeNum = null;
            this.numDragged = false;
            this.numUndoPushed = false;
            if (!wasDragged && !released.isSlider)
                openInlineBox(released);
            return true;
        }
        if (this.gizmo.isDragging()) {
            this.gizmo.cancelDrag();
            rebuildInspector();
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int dir = (int) Math.signum(scrollY);
        if (dir == 0)
            return false;

        for (NumControl ctrl : this.numControls) {
            if (ctrl.hit(mouseX, mouseY)) {
                pushUndo();
                double mult = hasControlDown() ? 4.0 : (hasShiftDown() ? 0.25 : 1.0);
                double next = ctrl.get.getAsDouble() + dir * ctrl.step * mult;
                ctrl.set.accept(clamp(next, ctrl.min, ctrl.max));
                refresh();
                return true;
            }
        }

        if (mouseX >= this.rightX && mouseX < this.rightX + this.rightW
                && mouseY >= this.top + 54 && mouseY < this.top + PANEL_H - 30) {
            if (this.tab == TAB_LAYERS) {
                int max = Math.max(0, buildTreeRows().size() - 8);
                if (max > 0) {
                    this.layerScroll = Mth.clamp(this.layerScroll - dir, 0, max);
                    rebuildInspector();
                    return true;
                }
            }
            if (this.tab == TAB_FX && effectIndices(false).size() > 3) {
                this.fxScroll = Mth.clamp(this.fxScroll - dir, 0, Math.max(0, effectIndices(false).size() - 1));
                rebuildInspector();
                return true;
            }
            if (this.tab == TAB_ANIMATE && this.targetKind != TargetKind.ROOT && effectIndices(true).size() > 3) {
                this.animScroll = Mth.clamp(this.animScroll - dir, 0, Math.max(0, effectIndices(true).size() - 1));
                rebuildInspector();
                return true;
            }
        }

        if (!this.pickerCollapsed) {
            if (this.pickMode == PICK_BLOCKS) {
                BlockState state = currentBlockState();
                if (state != null) {
                    List<Property<?>> properties = HologramStates.properties(state);
                    int infoY = gridTop() + gridHeight() + 6;
                    for (int i = 0; i < Math.min(properties.size(), PROP_ROWS); i++) {
                        int y = infoY + 12 + i * PROP_PITCH;
                        if (mouseX >= this.leftX + 8 && mouseX < this.leftX + this.leftW - 8
                                && mouseY >= y && mouseY < y + PROP_PITCH - 2) {
                            cycleProperty(properties.get(i), state, dir);
                            return true;
                        }
                    }
                }
            } else if (this.pickMode == PICK_ENTITIES) {
                HologramLayer cur = currentLayer();
                if (cur != null && cur.kind() == HologramLayer.Kind.ENTITY) {
                    int infoY = gridTop() + gridHeight() + 6;
                    int count = Math.min(entityPropRows(cur).size(), PROP_ROWS);
                    for (int i = 0; i < count; i++) {
                        int y = infoY + 12 + i * PROP_PITCH;
                        if (mouseX >= this.leftX + 8 && mouseX < this.leftX + this.leftW - 8
                                && mouseY >= y && mouseY < y + PROP_PITCH - 2) {
                            cycleEntityPropRow(cur, i, dir);
                            return true;
                        }
                    }
                }
            }

            int gridX = this.leftX + 8;
            int gridY = gridTop();
            if (mouseX >= gridX && mouseX < scrollbarX() + 8
                    && mouseY >= gridY && mouseY < gridY + gridHeight()) {
                this.scroll = Mth.clamp(this.scroll - dir, 0, maxLeftScroll());
                return true;
            }
        }
        if (!isInsidePanel(mouseX, mouseY) && HologramCamera.isActive()) {
            HologramCamera.dolly(dir * (hasShiftDown() ? 0.35 : 1.0));
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.inlineBox != null && this.inlineBox.isFocused()) {
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                commitInlineBox();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                cancelInlineBox();
                return true;
            }
            return super.keyPressed(keyCode, scanCode, modifiers);
        }

        if (keyCode == GLFW.GLFW_KEY_ESCAPE && this.gizmo.isDragging()) {
            this.gizmo.cancelDrag();
            undo();
            return true;
        }
        if (!(getFocused() instanceof EditBox)) {
            if (keyCode == GLFW.GLFW_KEY_1) {
                this.gizmo.setMode(HologramGizmo.Mode.MOVE);
                rebuildInspector();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_2) {
                this.gizmo.setMode(HologramGizmo.Mode.ROTATE);
                rebuildInspector();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_3) {
                this.gizmo.setMode(HologramGizmo.Mode.SCALE);
                rebuildInspector();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_4) {
                this.gizmo.setMode(HologramGizmo.Mode.OFF);
                rebuildInspector();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_F) {
                frameCamera();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_B) {
                openPicker();
                return true;
            }
            if (this.minecraft != null && this.minecraft.player != null) {
                if (this.minecraft.options.keyChat.matches(keyCode, scanCode)) {
                    openChat("");
                    return true;
                }
                if (this.minecraft.options.keyCommand.matches(keyCode, scanCode)) {
                    openChat("/");
                    return true;
                }
            }
            if (keyCode == GLFW.GLFW_KEY_Z && hasControlDown()) {
                if (hasShiftDown())
                    redo();
                else
                    undo();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_Y && hasControlDown()) {
                redo();
                return true;
            }
            if ((keyCode == GLFW.GLFW_KEY_DELETE || keyCode == GLFW.GLFW_KEY_BACKSPACE)
                    && this.targetKind == TargetKind.LAYER && this.layers.size() > 1
                    && this.selectedLayer >= 0 && this.selectedLayer < this.layers.size()) {
                creatorRemoveLayer(this.selectedLayer);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_D && hasControlDown()
                    && this.targetKind == TargetKind.LAYER && this.selectedLayer >= 0
                    && this.layers.size() < HologramLayer.MAX_LAYERS) {
                creatorDuplicateLayer(this.selectedLayer);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_S && hasControlDown()) {
                saveAndClose();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_H && !hasControlDown()
                    && this.targetKind == TargetKind.LAYER && this.selectedLayer >= 0
                    && this.selectedLayer < this.layers.size()) {
                pushUndo();
                updateCurrentLayer(l -> l.withVisible(!l.visible()));
                rebuildInspector();
                refresh();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_P && !hasControlDown()) {
                HologramRenderer.setPaused(!HologramRenderer.isPaused());
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private float targetFrameRadius() {
        float s = (float) getTargetScale();
        HologramLayer l = currentLayer();
        if (l != null && l.kind() == HologramLayer.Kind.STRUCTURE) {
            int[] d = HologramStructure.dimensions(l.data());
            int max = Math.max(d[0], Math.max(d[1], d[2]));
            return Math.max(s, max * 0.5F * s);
        }
        if (l != null && l.kind() == HologramLayer.Kind.IMAGE) {
            HologramImage image = l.image();
            return Math.max(s, Math.max(image.width(), image.heightFor(l.id())) * 0.5F * s);
        }
        return s;
    }

    private void frameCamera() {
        HologramCamera.frame(gizmoCenter(), targetFrameRadius());
    }

    /** Opens the normal chat box over the editor; closing or sending returns here with everything as it was. */
    private void openChat(String initial) {
        Minecraft mc = this.minecraft;
        if (mc == null)
            return;
        commitInlineBox();
        // Deferred so the key's own character event lands on this screen, not in the new chat box.
        mc.tell(() -> mc.setScreen(new HologramChatScreen(initial, this)));
    }

    // ---------------------------------------------------------------- picker content actions

    /** Like {@link #ensureLayerTarget} but keeps a selected group: groups carry their own effect stack. */
    private void ensureEffectTarget() {
        if (this.targetKind == TargetKind.GROUP && currentGroup() != null)
            return;
        ensureLayerTarget();
    }

    private void ensureLayerTarget() {
        if (this.targetKind != TargetKind.LAYER) {
            this.targetKind = TargetKind.LAYER;
            this.selectedLayer = Mth.clamp(this.selectedLayer, 0, Math.max(0, this.layers.size() - 1));
        }
    }

    /** Opens the full-screen asset browser; its choice comes back through {@link #applyPickerChoice}. */
    public void openPicker() {
        if (this.minecraft == null)
            return;
        commitInlineBox();
        HologramLayer cur = currentLayer();
        int initialMode = cur != null && cur.kind() == HologramLayer.Kind.ITEM ? PICK_ITEMS : this.pickMode;
        this.minecraft.setScreen(new HologramPickerScreen(this, initialMode, cur));
    }

    /**
     * What the asset browser hands back: either replaces the selected layer's content, or (also when no layer
     * is selected) appends a new layer on top of the stack, like the in-panel "+ Add layer".
     */
    public void applyPickerChoice(HologramLayer.Kind kind, String id, Map<String, String> props, boolean asNewLayer) {
        if (kind == HologramLayer.Kind.STRUCTURE || kind == HologramLayer.Kind.IMAGE)
            return;
        HologramLayer cur = this.targetKind == TargetKind.LAYER ? currentLayer() : null;
        if (!asNewLayer && cur != null && cur.fixedContent())
            return;
        if (!asNewLayer && cur != null) {
            pushUndo();
            updateCurrentLayer(l -> l.withContent(kind, id, props, new CompoundTag()));
        } else {
            if (this.layers.size() >= HologramLayer.MAX_LAYERS)
                return;
            pushUndo();
            float topY = 0.0F;
            for (HologramLayer l : this.layers)
                topY = Math.max(topY, l.offsetY() + layerStackHeight(l));
            HologramLayer created = switch (kind) {
                case ITEM -> HologramLayer.item(id, topY);
                case ENTITY -> props.isEmpty()
                        ? HologramLayer.entity(id, topY)
                        : HologramLayer.entity(id, topY).withContent(HologramLayer.Kind.ENTITY, id, props, new CompoundTag());
                case PARTICLE -> HologramLayer.particle(id, topY + 0.5F);
                default -> HologramLayer.block(id, props, topY);
            };
            if (this.targetKind == TargetKind.GROUP && this.selectedGroupId != null)
                created = created.withGroupId(this.selectedGroupId);
            this.layers.add(created);
            this.targetKind = TargetKind.LAYER;
            this.selectedLayer = this.layers.size() - 1;
        }
        syncPickerToSelection();
        rebuildInspector();
        refresh();
    }

    public void pickBlock(Block block) {
        String next = BuiltInRegistries.BLOCK.getKey(block).toString();
        this.pickedBlockId = next;
        ensureLayerTarget();
        HologramLayer cur = currentLayer();
        if (cur == null || cur.fixedContent())
            return;
        if (cur.kind() != HologramLayer.Kind.BLOCK || !next.equals(cur.id())) {
            pushUndo();
            updateCurrentLayer(l -> l.withContent(HologramLayer.Kind.BLOCK, next, Map.of(), new CompoundTag()));
            rebuildInspector();
            refresh();
        }
    }

    public void pickEntity(String entityId) {
        this.pickedEntityId = entityId;
        ensureLayerTarget();
        HologramLayer cur = currentLayer();
        if (cur == null || cur.fixedContent())
            return;
        if (cur.kind() != HologramLayer.Kind.ENTITY || !entityId.equals(cur.id())) {
            pushUndo();
            updateCurrentLayer(l -> l.withContent(HologramLayer.Kind.ENTITY, entityId, Map.of(), new CompoundTag()));
            rebuildInspector();
            refresh();
        }
    }

    public void pickParticle(String particleId) {
        this.pickedParticleId = particleId;
        ensureLayerTarget();
        HologramLayer cur = currentLayer();
        if (cur == null || cur.fixedContent())
            return;
        if (cur.kind() != HologramLayer.Kind.PARTICLE || !particleId.equals(cur.id())) {
            pushUndo();
            updateCurrentLayer(l -> l.withContent(HologramLayer.Kind.PARTICLE, particleId, Map.of(), new CompoundTag()));
            rebuildInspector();
            refresh();
        }
    }

    private void cycleProperty(Property<?> property, BlockState state, int direction) {
        if (direction == 0)
            return;
        HologramLayer cur = currentLayer();
        if (cur == null || cur.kind() != HologramLayer.Kind.BLOCK)
            return;
        pushUndo();
        String current = HologramStates.valueOf(state, property);
        String next = HologramStates.cycle(property, current, direction);
        Map<String, String> nextProps = new LinkedHashMap<>(cur.props());
        nextProps.put(property.getName(), next);
        updateCurrentLayer(l -> l.withProps(nextProps));
        refresh();
    }

    private List<String[]> entityPropRows(HologramLayer layer) {
        List<String[]> rows = new ArrayList<>();
        List<String> clips = HologramEntityStates.animations(layer.id());
        if (!clips.isEmpty()) {
            String anim = layer.props().getOrDefault(HologramEntityStates.ANIM_KEY, "");
            rows.add(new String[] { "anim", anim.isEmpty() ? "idle" : anim });
        }
        for (HologramEntityStates.Prop prop : HologramEntityStates.properties(layer.id())) {
            rows.add(new String[] { prop.key(), HologramEntityStates.valueOf(layer.props(), prop) });
        }
        return rows;
    }

    private void cycleEntityPropRow(HologramLayer cur, int rowIndex, int direction) {
        if (direction == 0)
            return;
        List<String> clips = HologramEntityStates.animations(cur.id());
        boolean hasAnim = !clips.isEmpty();
        if (hasAnim && rowIndex == 0) {
            List<String> cycle = new ArrayList<>();
            cycle.add("");
            cycle.addAll(clips);
            String curAnim = cur.props().getOrDefault(HologramEntityStates.ANIM_KEY, "");
            int idx = cycle.indexOf(curAnim);
            String next = cycle.get(Math.floorMod((idx < 0 ? 0 : idx) + direction, cycle.size()));
            pushUndo();
            Map<String, String> nextProps = new LinkedHashMap<>(cur.props());
            if (next.isEmpty())
                nextProps.remove(HologramEntityStates.ANIM_KEY);
            else
                nextProps.put(HologramEntityStates.ANIM_KEY, next);
            updateCurrentLayer(l -> l.withProps(nextProps));
            refresh();
            return;
        }
        int propIdx = hasAnim ? rowIndex - 1 : rowIndex;
        List<HologramEntityStates.Prop> props = HologramEntityStates.properties(cur.id());
        if (propIdx < 0 || propIdx >= props.size())
            return;
        HologramEntityStates.Prop prop = props.get(propIdx);
        String current = HologramEntityStates.valueOf(cur.props(), prop);
        String next = HologramEntityStates.cycle(prop, current, direction);
        pushUndo();
        Map<String, String> nextProps = new LinkedHashMap<>(cur.props());
        if (next.equals(prop.defaultValue()))
            nextProps.remove(prop.key());
        else
            nextProps.put(prop.key(), next);
        updateCurrentLayer(l -> l.withProps(nextProps));
        refresh();
    }

    // ---------------------------------------------------------------- world center & spec building

    private Vec3 targetWorldCenter() {
        HologramSpec spec = buildSpec();
        Matrix4f m = spec.rootMatrix(Minecraft.getInstance().level, 1.0F);
        if (m == null)
            m = spec.rootMatrix();
        Vector3f v = new Vector3f(0.0F, 0.5F, 0.0F);
        if (this.targetKind == TargetKind.GROUP) {
            HologramGroup g = currentGroup();
            if (g != null)
                m.mul(HologramSpec.groupMatrix(g));
        } else if (this.targetKind == TargetKind.LAYER) {
            HologramLayer l = currentLayer();
            if (l != null)
                return layerCenter(spec, m, l);
        }
        m.transformPosition(v);
        return new Vec3(v.x, v.y, v.z);
    }

    /** World position of a part's pivot: its model centre pushed through the root, its group and its own pose. */
    private static Vec3 layerCenter(HologramSpec spec, Matrix4f root, HologramLayer l) {
        Matrix4f m = new Matrix4f(root);
        Vector3f v = new Vector3f(0.0F, 0.5F, 0.0F);
        HologramGroup g = spec.groupById(l.groupId());
        if (g != null)
            m.mul(HologramSpec.groupMatrix(g));
        m.mul(HologramSpec.layerMatrix(l));
        if (l.kind() == HologramLayer.Kind.PARTICLE)
            v.set(0.0F, 0.0F, 0.0F);
        else if (l.kind() == HologramLayer.Kind.STRUCTURE)
            v.set(0.0F, HologramStructure.dimensions(l.data())[1] * 0.5F, 0.0F);
        else if (l.kind() == HologramLayer.Kind.IMAGE && l.image().billboard() == HologramImage.Billboard.FIXED)
            v.set(0.0F, l.image().heightFor(l.id()) * 0.5F, 0.0F);
        m.transformPosition(v);
        return new Vec3(v.x, v.y, v.z);
    }

    /**
     * Where the Creator's handles sit: the selected part's pivot, or with several parts selected the middle of their
     * pivots. Move needs no pivot (every part gets the same step); turn and size work round each part's own pivot.
     */
    private Vec3 gizmoCenter() {
        pruneMulti();
        if (this.multi.isEmpty() && this.multiGroups.isEmpty())
            return targetWorldCenter();
        HologramSpec spec = buildSpec();
        Matrix4f root = spec.rootMatrix(Minecraft.getInstance().level, 1.0F);
        if (root == null)
            root = spec.rootMatrix();
        Vec3 first = targetWorldCenter();
        double x = first.x, y = first.y, z = first.z;
        int n = 1;
        for (String uid : this.multi) {
            int i2 = indexOfUid(uid);
            if (i2 < 0 || covered(this.layers.get(i2)))
                continue;
            Vec3 c = layerCenter(spec, root, this.layers.get(i2));
            x += c.x;
            y += c.y;
            z += c.z;
            n++;
        }
        for (String gid : this.multiGroups) {
            int g2 = indexOfGroup(gid);
            if (g2 < 0)
                continue;
            Matrix4f m = new Matrix4f(root);
            m.mul(HologramSpec.groupMatrix(this.groups.get(g2)));
            Vector3f v = new Vector3f(0.0F, 0.5F, 0.0F);
            m.transformPosition(v);
            x += v.x;
            y += v.y;
            z += v.z;
            n++;
        }
        return new Vec3(x / n, y / n, z / n);
    }

    private static float wrap(double degrees) {
        return Mth.wrapDegrees((float) degrees);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private HologramSpec buildSpec() {
        return new HologramSpec(this.id, this.pos,
                this.rootOffsetX, this.rootOffsetY, this.rootOffsetZ,
                this.rootYaw, this.rootPitch, this.rootRoll, this.rootScale,
                true, this.renderDistance, this.owner, this.ownerName,
                this.appearRadius, this.appearSeconds, this.appearStyle,
                this.groups, this.layers, this.timeline, this.attach, this.path,
                this.attach == null ? this.initialSpec.contraption() : null);
    }

    @Nullable
    private BlockState currentBlockState() {
        HologramLayer l = currentLayer();
        if (l == null || l.kind() != HologramLayer.Kind.BLOCK)
            return null;
        return HologramStates.resolve(l.id(), l.props());
    }

    private void applyClipboard() {
        HologramSpec clip = HologramClipboard.peek();
        if (clip == null)
            return;
        pushUndo();
        loadFromSpec(clip);
        rebuildInspector();
        refresh();
    }

    private void duplicateBesideMe() {
        HologramSpec clip = HologramClipboard.peek();
        var player = this.minecraft == null ? null : this.minecraft.player;
        if (clip == null || player == null)
            return;
        var target = BlockPos.containing(player.getEyePosition().add(player.getViewVector(1.0F).scale(3.0)));
        HologramNetwork.sendCreate(target, clip);
    }

    /**
     * The read-only timeline note, as much of it as fits in {@code width}: the full hint first, then shorter
     * wordings, and an ellipsis only as the last resort. A hard cut ("Timeline (edit in Web") read as broken.
     */
    private String timelineLabel(String summary, int width) {
        String[] variants = {
                "◆ Timeline (edit in Web): " + summary,
                "◆ Timeline: " + summary,
                "◆ Timeline (edit in Web)",
                "◆ Timeline",
        };
        for (String variant : variants) {
            if (this.font.width(variant) <= width)
                return variant;
        }

        int dots = this.font.width("…");
        return this.font.plainSubstrByWidth("◆ Timeline", Math.max(0, width - dots)) + "…";
    }

    public void saveAndClose() {
        tlEnd();
        commitInlineBox();
        this.finalized = true;
        this.liveDirty = false;
        HologramCamera.end();
        HologramRenderer.setPaused(false);
        HologramNetwork.sendSave(buildSpec());
        HologramClient.clearPreview();
        if (this.minecraft != null)
            this.minecraft.setScreen(null);
    }

    public void cancelAndClose() {
        tlEnd();
        cancelInlineBox();
        this.finalized = true;
        this.liveDirty = false;
        HologramCamera.end();
        HologramRenderer.setPaused(false);
        HologramNetwork.sendCancel(this.id);
        HologramClient.clearPreview();
        if (this.minecraft != null)
            this.minecraft.setScreen(null);
    }

    public void deleteAndClose() {
        tlEnd();
        cancelInlineBox();
        this.finalized = true;
        this.liveDirty = false;
        HologramCamera.end();
        HologramRenderer.setPaused(false);
        HologramNetwork.sendDelete(this.id);
        HologramClient.clearPreview();
        if (this.minecraft != null)
            this.minecraft.setScreen(null);
    }

    @Override
    public void onClose() {
        tlEnd();
        cancelInlineBox();
        HologramCamera.end();
        HologramRenderer.setPaused(false);
        if (!this.finalized) {
            this.finalized = true;
            this.liveDirty = false;
            HologramNetwork.sendCancel(this.id);
        }
        HologramClient.clearPreview();
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---------------------------------------------------------------- Creator bridge
    //
    // HologramCreatorScreen is the simple editor. It owns no hologram state: it drives this instance through
    // the methods below, so switching between the two modes keeps every edit, the undo history and the camera.
    // Package-private on purpose; nothing else should reach into the editor this way.

    List<HologramLayer> creatorLayers() {
        return List.copyOf(this.layers);
    }

    int creatorSelectedLayer() {
        return this.targetKind == TargetKind.LAYER ? this.selectedLayer : -1;
    }

    void creatorSelectLayer(int index) {
        selectLayer(index);
    }

    /** The selected layer's or group's effects; from the root it switches to the selected layer (root has none). */
    List<HologramEffect> creatorEffects() {
        ensureEffectTarget();
        return getTargetEffects();
    }

    /** Replaces the selected layer's (or group's) effects. The caller pushes undo first when this starts a new edit. */
    void creatorSetEffects(List<HologramEffect> effects) {
        creatorSetEffects(effects, HologramMultiEdit.Effects.EDIT);
    }

    /**
     * Same, and says how the other selected items follow: one effect added/changed/removed (EDIT), the whole stack
     * copied (ALL: pasting a stack, a saved look) or only the look FX replaced (FX: a built-in look).
     */
    void creatorSetEffects(List<HologramEffect> effects, HologramMultiEdit.Effects mode) {
        ensureEffectTarget();
        List<HologramEffect> old = getTargetEffects();
        List<HologramEffect> next = List.copyOf(effects);
        tlRemapEffects(audioTargetKind(), audioTargetId(), tlEffectMap(old, next));
        this.effectsMode = mode;
        try {
            setTargetEffects(next);
        } finally {
            this.effectsMode = HologramMultiEdit.Effects.EDIT;
        }
        tlAutoKey();
        refresh();
    }

    /** Edits part {@code index}; when that is the primary part, the other selected items take the same edit. */
    void creatorUpdateLayer(int index, java.util.function.UnaryOperator<HologramLayer> fn) {
        if (index < 0 || index >= this.layers.size())
            return;
        if (this.targetKind == TargetKind.LAYER && index == this.selectedLayer) {
            updateCurrentLayer(fn);
        } else {
            this.layers.set(index, fn.apply(this.layers.get(index)));
        }
        refresh();
    }

    /** Edits one part and nothing else, even when it is selected with others (row-level controls: eye, solo ...). */
    void creatorUpdateLayerOnly(int index, java.util.function.UnaryOperator<HologramLayer> fn) {
        if (index < 0 || index >= this.layers.size())
            return;
        this.layers.set(index, fn.apply(this.layers.get(index)));
        refresh();
    }

    void creatorPushUndo() {
        pushUndo();
    }

    boolean creatorCanUndo() {
        return !this.undoStack.isEmpty();
    }

    boolean creatorCanRedo() {
        return !this.redoStack.isEmpty();
    }

    void creatorAddLayer(HologramLayer layer) {
        if (this.layers.size() >= HologramLayer.MAX_LAYERS)
            return;
        pushUndo();
        float topY = 0.0F;
        for (HologramLayer l : this.layers)
            topY = Math.max(topY, l.offsetY() + layerStackHeight(l));
        this.layers.add(layer.withOffset(layer.offsetX(), topY, layer.offsetZ()));
        this.targetKind = TargetKind.LAYER;
        this.selectedLayer = this.layers.size() - 1;
        this.multi.clear();
        this.multiGroups.clear();
        syncPickerToSelection();
        rebuildInspector();
        refresh();
    }

    void creatorRemoveLayer(int index) {
        if (this.layers.size() <= 1)
            return;
        removeLayer(index);
    }

    void creatorDuplicateLayer(int index) {
        duplicateLayer(index);
    }

    // ---- actions on the whole selection (Simple-mode G)
    //
    // A row button acts on the whole selection when its row is part of a selection of several items, else on that
    // row only. Rename and reorder stay single-item on purpose (one name, one position); timeline keys have their own
    // key selection. -PprimaryOnly (PRIMARY_ONLY) switches all of this back to the row only.

    /** True when the action started on part {@code index} reaches more than that part. */
    private boolean bulkFor(int index) {
        return !PRIMARY_ONLY && creatorSelectionHas(index) && creatorSelectionCount() > 1;
    }

    /** Uids of every selected part (the primary one first when it is a part, covered parts included). */
    private List<String> selectedUids() {
        pruneMulti();
        List<String> out = new ArrayList<>();
        HologramLayer p = currentLayer();
        if (p != null)
            out.add(p.uid());
        out.addAll(this.multi);
        return out;
    }

    /** Uids the action started on part {@code index} reaches: the selected parts when it is one of them, else just it. */
    private List<String> bulkUids(int index) {
        tlEnsureUids();
        return bulkFor(index) ? selectedUids() : List.of(this.layers.get(index).uid());
    }

    /**
     * Removes every selected part when {@code index} is one of several (one undo step); else just that part. At least
     * one part always stays: when the selection holds every part, the main one is kept.
     */
    void creatorRemoveSelection(int index) {
        if (index < 0 || index >= this.layers.size())
            return;
        List<String> uids = bulkUids(index);
        if (uids.size() <= 1) {
            creatorRemoveLayer(index);
            return;
        }
        java.util.Set<String> gone = new java.util.HashSet<>(uids);
        if (gone.size() >= this.layers.size())
            gone.remove(uids.get(0));
        if (gone.isEmpty())
            return;
        pushUndo();
        int removedBefore = 0;
        for (int i = 0; i < index; i++)
            if (gone.contains(this.layers.get(i).uid()))
                removedBefore++;
        this.layers.removeIf(l -> gone.contains(l.uid()));
        clearSoloIfInvalid();
        selectLayer(Mth.clamp(index - removedBefore, 0, this.layers.size() - 1));
        refresh();
    }

    /**
     * Duplicates every selected part when {@code index} is one of several (one undo step, each copy next to its source,
     * all copies become the selection); else just that part. Nothing when the copies would not fit.
     */
    void creatorDuplicateSelection(int index) {
        if (index < 0 || index >= this.layers.size())
            return;
        List<String> uids = bulkUids(index);
        if (uids.size() <= 1) {
            duplicateLayer(index);
            return;
        }
        if (this.layers.size() + uids.size() > HologramLayer.MAX_LAYERS)
            return;
        pushUndo();
        java.util.Set<String> old = new java.util.HashSet<>();
        for (HologramLayer l : this.layers)
            old.add(l.uid());
        for (int i = this.layers.size() - 1; i >= 0; i--) {
            HologramLayer src = this.layers.get(i);
            if (uids.contains(src.uid()))
                this.layers.add(i + 1, src.withOffset(src.offsetX(), src.offsetY() + 0.5F, src.offsetZ()));
        }
        tlEnsureUids();
        List<String> fresh = new ArrayList<>();
        for (HologramLayer l : this.layers)
            if (!old.contains(l.uid()))
                fresh.add(l.uid());
        selectLayer(Math.max(0, indexOfUid(fresh.get(0))));
        for (int i = 1; i < fresh.size(); i++)
            this.multi.add(fresh.get(i));
        rebuildInspector();
        refresh();
    }

    /** New group holding every selected part when {@code index} is one of several (else just that part); null at the cap. */
    @Nullable
    String creatorAddGroupFromSelection(int index) {
        if (index < 0 || index >= this.layers.size())
            return null;
        List<String> uids = bulkUids(index);
        String gid = creatorAddGroup(index);
        if (gid == null)
            return null;
        for (int i = 0; i < this.layers.size(); i++)
            if (uids.contains(this.layers.get(i).uid()))
                this.layers.set(i, this.layers.get(i).withGroupId(gid));
        this.multi.clear();
        this.multiGroups.clear();
        rebuildInspector();
        refresh();
        return gid;
    }

    /** Puts every selected part into the group ("" = ungrouped) when {@code index} is one of several, one undo step. */
    void creatorSetSelectionGroup(int index, String groupId) {
        if (index < 0 || index >= this.layers.size())
            return;
        List<String> uids = bulkUids(index);
        if (uids.size() <= 1) {
            creatorSetLayerGroup(index, groupId);
            return;
        }
        String gid = groupId == null || indexOfGroup(groupId) < 0 ? "" : groupId;
        boolean any = false;
        for (HologramLayer l : this.layers)
            any |= uids.contains(l.uid()) && !gid.equals(l.groupId());
        if (!any)
            return;
        pushUndo();
        for (int i = 0; i < this.layers.size(); i++)
            if (uids.contains(this.layers.get(i).uid()))
                this.layers.set(i, this.layers.get(i).withGroupId(gid));
        rebuildInspector();
        refresh();
    }

    /** Eye of part {@code index}: on a selected row every selected part and group takes the new state, else just the row. */
    void creatorToggleLayerEye(int index) {
        if (index < 0 || index >= this.layers.size())
            return;
        boolean to = !this.layers.get(index).visible();
        boolean bulk = bulkFor(index);
        pushUndo();
        if (bulk)
            setSelectionVisible(to);
        else
            this.layers.set(index, this.layers.get(index).withVisible(to));
        rebuildInspector();
        refresh();
    }

    /** Eye of a group header: same rule as {@link #creatorToggleLayerEye}. */
    void creatorToggleGroupEye(String groupId) {
        int idx = indexOfGroup(groupId);
        if (idx < 0)
            return;
        boolean to = !this.groups.get(idx).visible();
        boolean bulk = !PRIMARY_ONLY && creatorGroupSelected(groupId) && creatorSelectionCount() > 1;
        pushUndo();
        if (bulk)
            setSelectionVisible(to);
        else
            this.groups.set(idx, this.groups.get(idx).withVisible(to));
        rebuildInspector();
        refresh();
    }

    private void setSelectionVisible(boolean to) {
        for (int i = 0; i < this.layers.size(); i++)
            if (creatorSelectionHas(i))
                this.layers.set(i, this.layers.get(i).withVisible(to));
        for (int i = 0; i < this.groups.size(); i++)
            if (creatorGroupSelected(this.groups.get(i).id()))
                this.groups.set(i, this.groups.get(i).withVisible(to));
    }

    /** One chip of the multi banner: a kind of selected part (or the selected groups) the primary can switch to. */
    record KindChip(String label, boolean current, @Nullable String uid, @Nullable String groupId, int count) {
    }

    /**
     * The kinds in the selection, for the banner's chip row: "Text (1)", "Block (2)" ... plus "Group (n)" when groups
     * are selected. Parts whose own group is selected are covered (they cannot be the primary), so they are left out.
     * Empty unless there are at least two chips. A block chip is per block id.
     */
    List<KindChip> creatorKindChips() {
        List<KindChip> out = new ArrayList<>();
        if (this.targetKind == TargetKind.ROOT)
            return out;
        pruneMulti();
        HologramLayer primary = currentLayer();
        java.util.LinkedHashMap<String, List<HologramLayer>> classes = new java.util.LinkedHashMap<>();
        // In part-list order, so the chips (and the part a chip picks) do not change as the primary changes.
        List<HologramLayer> sel = new ArrayList<>();
        for (int i = 0; i < this.layers.size(); i++) {
            HologramLayer l = this.layers.get(i);
            if (l == primary || (!l.uid().isEmpty() && this.multi.contains(l.uid())))
                sel.add(l);
        }
        java.util.Set<String> blockIds = new java.util.HashSet<>();
        for (HologramLayer l : sel)
            if (!covered(l)) {
                classes.computeIfAbsent(kindKey(l), k -> new ArrayList<>()).add(l);
                if (l.kind() == HologramLayer.Kind.BLOCK)
                    blockIds.add(l.id());
            }
        for (List<HologramLayer> group : classes.values()) {
            HologramLayer first = group.get(0);
            String name = kindName(first.kind());
            if (first.kind() == HologramLayer.Kind.BLOCK && blockIds.size() > 1)
                name += " " + first.id().substring(first.id().indexOf(':') + 1);
            boolean cur = primary != null && group.contains(primary);
            out.add(new KindChip(name + " (" + group.size() + ")", cur, (cur ? primary : first).uid(), null, group.size()));
        }
        int groupsSel = (this.targetKind == TargetKind.GROUP ? 1 : 0) + this.multiGroups.size();
        if (groupsSel > 0) {
            String gid = this.targetKind == TargetKind.GROUP ? this.selectedGroupId : this.multiGroups.iterator().next();
            out.add(new KindChip("Group (" + groupsSel + ")", this.targetKind == TargetKind.GROUP, null, gid, groupsSel));
        }
        if (out.size() < 2)
            out.clear();
        return out;
    }

    private static String kindKey(HologramLayer l) {
        return l.kind() == HologramLayer.Kind.BLOCK ? "BLOCK:" + l.id() : l.kind().name();
    }

    static String kindName(HologramLayer.Kind kind) {
        String n = kind.name().toLowerCase(java.util.Locale.ROOT);
        return Character.toUpperCase(n.charAt(0)) + n.substring(1);
    }

    /**
     * Makes part {@code uid} the main item without touching the selection: its own controls show, and edits reach the
     * other selected parts of the same kind as before. The old main item stays selected. Covered parts are refused.
     */
    void creatorMakePrimaryPart(String uid) {
        commitInlineBox();
        pruneMulti();
        int i = indexOfUid(uid);
        HologramLayer cur = currentLayer();
        if (i < 0 || this.targetKind == TargetKind.ROOT || (cur != null && uid.equals(cur.uid())) || covered(this.layers.get(i)))
            return;
        if (cur != null)
            this.multi.add(cur.uid());
        else if (this.selectedGroupId != null)
            this.multiGroups.add(this.selectedGroupId);
        this.multi.remove(uid);
        this.targetKind = TargetKind.LAYER;
        this.selectedLayer = i;
        syncPickerToSelection();
        rebuildInspector();
        refresh();
    }

    /** Makes the group the main item without touching the selection (see {@link #creatorMakePrimaryPart}). */
    void creatorMakePrimaryGroup(String groupId) {
        commitInlineBox();
        pruneMulti();
        if (indexOfGroup(groupId) < 0 || this.targetKind == TargetKind.ROOT
                || (this.targetKind == TargetKind.GROUP && groupId.equals(this.selectedGroupId)))
            return;
        HologramLayer cur = currentLayer();
        if (cur != null)
            this.multi.add(cur.uid());
        this.multiGroups.remove(groupId);
        this.targetKind = TargetKind.GROUP;
        this.selectedGroupId = groupId;
        rebuildInspector();
        refresh();
    }

    float creatorScale() {
        ensureLayerTarget();
        return (float) getTargetScale();
    }

    void creatorSetScale(float scale) {
        ensureLayerTarget();
        setTargetScale(scale);
        tlAutoKey();
        refresh();
    }

    /** Read-only summary for the Creator's footer; null without a timeline. */
    @Nullable
    String creatorTimelineSummary() {
        return this.timeline == null ? null : this.timeline.summary();
    }

    float creatorAppearRadius() {
        return this.appearRadius;
    }

    int creatorAppearStyle() {
        return this.appearStyle;
    }

    void creatorSetAppear(float radius, int style) {
        this.appearRadius = (float) clamp(radius, 0.0, 64.0);
        this.appearStyle = style;
        refresh();
    }

    /** Re-grab for the selected block part, coming back to {@code returnTo}. */
    void creatorRecapture(Screen returnTo) {
        if (this.targetKind != TargetKind.LAYER || currentLayer() == null || currentLayer().kind() != HologramLayer.Kind.BLOCK)
            return;
        commitInlineBox();
        HologramGrab.beginRecapture(this, returnTo, this.selectedLayer);
    }

    /** Grab from world, coming back to {@code returnTo} (the Creator) instead of this screen. */
    void creatorGrab(Screen returnTo) {
        if (this.layers.size() >= HologramLayer.MAX_LAYERS)
            return;
        commitInlineBox();
        HologramGrab.begin(this, returnTo);
    }

    /** The asset browser, coming back to {@code returnTo} (the Creator). */
    void creatorOpenPicker(Screen returnTo) {
        if (this.minecraft == null)
            return;
        commitInlineBox();
        ensureLayerTarget();
        this.minecraft.setScreen(new HologramPickerScreen(this, this.pickMode, currentLayer()).returnTo(returnTo));
    }

    /** The picker opened on one kind (blocks, mobs, particles), for the simple editor's start cards. */
    void creatorOpenPicker(Screen returnTo, int mode) {
        setPickMode(mode);
        creatorOpenPicker(returnTo);
    }

    /** Set once the simple editor's "What do you want to make?" cards were answered for this editing session. */
    boolean creatorStartSeen;

    void creatorFrameCamera() {
        frameCamera();
    }

    void creatorCopyHologram() {
        HologramClipboard.copy(buildSpec());
    }

    // Simple editor parity bridge: paste, reveal ease, legacy motion.

    boolean creatorCanPasteHologram() {
        return HologramClipboard.has();
    }

    /** True while the editor holds something other than what was opened. */
    boolean creatorChangedSinceOpen() {
        return !buildSpec().equals(this.initialSpec);
    }

    /** Back to what was opened, as one undo step; the editor stays open and the selection is reset. */
    void creatorRevertToSaved() {
        this.multi.clear();
        this.multiGroups.clear();
        revertToSaved();
    }

    void creatorPasteHologram() {
        applyClipboard();
    }

    void creatorPlaceCopyBesideMe() {
        duplicateBesideMe();
    }

    float creatorAppearSeconds() {
        return this.appearSeconds;
    }

    void creatorSetAppearSeconds(float seconds) {
        this.appearSeconds = (float) clamp(seconds, 0.0, 10.0);
        refresh();
    }

    /** True when the selected layer or group still carries the old single spin/hover fields. */
    boolean creatorHasLegacyMotion() {
        return this.targetKind != TargetKind.ROOT && hasLegacyMotion();
    }

    /** Turns legacy spin/hover into effects; false (nothing changed) when the effect list has no room. */
    boolean creatorConvertLegacyMotion() {
        int need = (getTargetSpin() != 0.0 ? 1 : 0) + (getTargetHover() != 0.0 ? 1 : 0);
        if (need == 0 || getTargetEffects().size() + need > MAX_EFFECTS)
            return false;
        convertLegacyMotion();
        return true;
    }

    // Placement: the whole hologram (root) or the selected layer, as numbers. Index 0-2 = offset X/Y/Z, 3-5 = yaw/pitch/roll.

    boolean creatorRootSelected() {
        return this.targetKind == TargetKind.ROOT;
    }

    void creatorSelectRoot() {
        selectRoot();
    }

    float creatorPlace(int i) {
        return (float) switch (i) {
            case 0 -> getTargetOffsetX();
            case 1 -> getTargetOffsetY();
            case 2 -> getTargetOffsetZ();
            case 3 -> getTargetYaw();
            case 4 -> getTargetPitch();
            default -> getTargetRoll();
        };
    }

    void creatorSetPlace(int i, float v) {
        switch (i) {
            case 0 -> setTargetOffsetX(v);
            case 1 -> setTargetOffsetY(v);
            case 2 -> setTargetOffsetZ(v);
            case 3 -> setTargetYaw(v);
            case 4 -> setTargetPitch(v);
            default -> setTargetRoll(v);
        }
        tlAutoKey();
        refresh();
    }

    /** Current target's scale (root or layer), without switching the target like {@link #creatorScale} does. */
    float creatorTargetScale() {
        return (float) getTargetScale();
    }

    void creatorSetTargetScale(float scale) {
        setTargetScale(scale);
        tlAutoKey();
        refresh();
    }

    boolean creatorCanZero() {
        return canZeroTarget();
    }

    void creatorZeroPlace() {
        zeroTarget();
    }

    int creatorRange() {
        return this.renderDistance;
    }

    int creatorMaxRange() {
        return this.maxRenderDistance;
    }

    void creatorSetRange(int blocks) {
        this.renderDistance = (int) clamp(Math.round(blocks), 8, this.maxRenderDistance);
    }

    @Nullable
    dev.watdafawx.foxstweaks.hologram.HologramAttach creatorAttach() {
        return this.attach;
    }

    void creatorToggleAttachSelf() {
        pushUndo();
        if (this.attach != null) {
            this.attach = null;
        } else {
            var player = Minecraft.getInstance().player;
            if (player != null)
                this.attach = dev.watdafawx.foxstweaks.hologram.HologramAttach.of(player);
        }
        refresh();
    }

    void creatorCycleAttachFollow() {
        if (this.attach == null)
            return;
        pushUndo();
        this.attach = this.attach.withFollow(this.attach.follow().next());
        refresh();
    }

    void creatorToggleAttachHideFirstPerson() {
        if (this.attach == null)
            return;
        pushUndo();
        this.attach = this.attach.withHideFirstPerson(!this.attach.hideFirstPerson());
        refresh();
    }

    void creatorToggleAttachScaleWithPlayer() {
        if (this.attach == null)
            return;
        pushUndo();
        this.attach = this.attach.withScaleWithPlayer(!this.attach.scaleWithPlayer());
        refresh();
    }

    void creatorApplyAttachPreset(dev.watdafawx.foxstweaks.hologram.HologramAttach.Follow follow,
                                  float ox, float oy, float oz, float scale) {
        if (this.attach == null)
            return;
        pushUndo();
        this.attach = this.attach.withFollow(follow);
        this.rootOffsetX = ox;
        this.rootOffsetY = oy;
        this.rootOffsetZ = oz;
        this.rootScale = scale;
        refresh();
    }

    @Nullable
    dev.watdafawx.foxstweaks.hologram.HologramPath creatorPath() {
        return this.path;
    }

    void creatorAddPathPoint() {
        var mc = Minecraft.getInstance();
        net.minecraft.world.phys.Vec3 at = HologramCamera.isActive()
                ? mc.gameRenderer.getMainCamera().getPosition()
                : (mc.player != null ? mc.player.position() : null);
        if (at == null)
            return;
        pushUndo();
        var base = this.path != null ? this.path : dev.watdafawx.foxstweaks.hologram.HologramPath.empty();
        float rx = (float) (at.x - (this.pos.getX() + this.rootOffsetX + 0.5));
        float ry = (float) (at.y - (this.pos.getY() + this.rootOffsetY));
        float rz = (float) (at.z - (this.pos.getZ() + this.rootOffsetZ + 0.5));
        this.path = base.withPoint(new dev.watdafawx.foxstweaks.hologram.HologramPath.Point(rx, ry, rz));
        refresh();
    }

    void creatorAddPathOrigin() {
        pushUndo();
        var base = this.path != null ? this.path : dev.watdafawx.foxstweaks.hologram.HologramPath.empty();
        this.path = base.withPoint(new dev.watdafawx.foxstweaks.hologram.HologramPath.Point(0.0F, 0.0F, 0.0F));
        refresh();
    }

    void creatorRemovePathPoint(int index) {
        if (this.path == null || index < 0 || index >= this.path.points().size())
            return;
        pushUndo();
        var next = this.path.withoutIndex(index);
        this.path = next.points().isEmpty() ? null : next;
        refresh();
    }

    void creatorFlattenPathY() {
        if (this.path == null || this.path.points().isEmpty())
            return;
        pushUndo();
        this.path = this.path.flattenedY(0.0F);
        refresh();
    }

    void creatorReversePath() {
        if (this.path == null || this.path.points().size() < 2)
            return;
        pushUndo();
        this.path = this.path.reversed();
        refresh();
    }

    void creatorSetPathPreset(dev.watdafawx.foxstweaks.hologram.HologramPath preset) {
        pushUndo();
        this.path = preset;
        refresh();
    }

    void creatorUndoPathPoint() {
        if (this.path == null || this.path.points().isEmpty())
            return;
        pushUndo();
        var next = this.path.withoutLast();
        this.path = next.points().isEmpty() ? null : next;
        refresh();
    }

    void creatorClearPath() {
        if (this.path == null)
            return;
        pushUndo();
        this.path = null;
        refresh();
    }

    void creatorSetPathSpeed(float speed) {
        if (this.path == null)
            return;
        this.path = this.path.withSpeed(speed);
        refresh();
    }

    void creatorCyclePathMode() {
        if (this.path == null)
            return;
        pushUndo();
        this.path = this.path.withMode(this.path.mode().next());
        refresh();
    }

    void creatorTogglePathSmooth() {
        if (this.path == null)
            return;
        pushUndo();
        this.path = this.path.withSmooth(!this.path.smooth());
        refresh();
    }

    void creatorTogglePathFace() {
        if (this.path == null)
            return;
        pushUndo();
        this.path = this.path.withFaceMovement(!this.path.faceMovement());
        refresh();
    }

    void creatorMoveLayer(int index, int delta) {
        moveLayer(index, delta);
    }

    void creatorToggleSolo(int index) {
        toggleSoloLayer(index);
    }

    boolean creatorSoloed(int index) {
        return this.soloLayerIndex == index;
    }

    // Groups, for the simple Creator's parts list and its group drawer. Every mutation pushes one undo step.

    List<HologramGroup> creatorGroups() {
        return List.copyOf(this.groups);
    }

    @Nullable
    String creatorSelectedGroup() {
        return this.targetKind == TargetKind.GROUP && indexOfGroup(this.selectedGroupId) >= 0 ? this.selectedGroupId : null;
    }

    void creatorSelectGroup(String groupId) {
        selectGroup(groupId);
    }

    /**
     * New group holding the layer at {@code layerIndex} (or none when -1), selected; null when the hologram already has
     * {@link HologramGroup#MAX_GROUPS} (the spec would silently drop the extra one).
     */
    @Nullable
    String creatorAddGroup(int layerIndex) {
        if (this.groups.size() >= HologramGroup.MAX_GROUPS)
            return null;
        pushUndo();
        int n = 1;
        while (indexOfGroup("g" + n) >= 0)
            n++;
        String gid = "g" + n;
        this.groups.add(HologramGroup.create(gid, "Group " + n));
        if (layerIndex >= 0 && layerIndex < this.layers.size())
            this.layers.set(layerIndex, this.layers.get(layerIndex).withGroupId(gid));
        this.targetKind = TargetKind.GROUP;
        this.selectedGroupId = gid;
        rebuildInspector();
        refresh();
        return gid;
    }

    /** Deletes the group; its layers stay, ungrouped, and its timeline tracks go with it (one undo step). */
    void creatorRemoveGroup(String groupId) {
        if (indexOfGroup(groupId) < 0)
            return;
        removeGroup(groupId);
        if (this.timeline != null) {
            List<HologramTimeline.Track> kept = new ArrayList<>();
            for (HologramTimeline.Track t : this.timeline.tracks())
                if (!(t.target() == HologramTimeline.TargetKind.GROUP && t.id().equals(groupId)))
                    kept.add(t);
            if (kept.size() != this.timeline.tracks().size())
                this.timeline = this.timeline.withTracks(kept);
        }
        if (this.targetKind == TargetKind.LAYER && this.layers.isEmpty())
            this.targetKind = TargetKind.ROOT;
        refresh();
    }

    void creatorRenameGroup(String groupId, String name) {
        int idx = indexOfGroup(groupId);
        String clean = name == null ? "" : name.strip();
        if (idx < 0 || clean.isEmpty() || clean.equals(this.groups.get(idx).name()))
            return;
        if (clean.length() > 32)
            clean = clean.substring(0, 32);
        pushUndo();
        this.groups.set(idx, this.groups.get(idx).withName(clean));
        rebuildInspector();
        refresh();
    }

    /** Moves the group to {@code toIndex} in the group list (the parts list order), one undo step; nothing when it is already there. */
    void creatorMoveGroup(String groupId, int toIndex) {
        int from = indexOfGroup(groupId);
        if (from < 0 || toIndex < 0 || toIndex >= this.groups.size() || toIndex == from)
            return;
        pushUndo();
        HologramGroup moved = this.groups.remove(from);
        this.groups.add(toIndex, moved);
        rebuildInspector();
        refresh();
    }

    void creatorToggleGroupVisible(String groupId) {
        toggleGroupVisible(groupId);
    }

    /** The drawer's Visible chip of the selected group: the other selected items take the new value. */
    void creatorToggleGroupVisibleAll(String groupId) {
        int idx = indexOfGroup(groupId);
        if (idx < 0)
            return;
        HologramGroup before = this.groups.get(idx);
        toggleGroupVisible(groupId);
        if (this.targetKind == TargetKind.GROUP && groupId.equals(this.selectedGroupId) && multiEditsOn())
            fanOut(HologramMultiEdit.diff(before, this.groups.get(idx), HologramMultiEdit.Effects.EDIT));
    }

    void creatorToggleSoloGroup(String groupId) {
        if (indexOfGroup(groupId) >= 0)
            toggleSoloGroup(groupId);
    }

    boolean creatorGroupSoloed(String groupId) {
        return groupId != null && groupId.equals(this.soloGroupId);
    }

    /** Puts the layer into the group ("" = ungrouped), one undo step; nothing when it is already there. */
    void creatorSetLayerGroup(int index, String groupId) {
        if (index < 0 || index >= this.layers.size())
            return;
        String gid = groupId == null || indexOfGroup(groupId) < 0 ? "" : groupId;
        if (gid.equals(this.layers.get(index).groupId()))
            return;
        pushUndo();
        this.layers.set(index, this.layers.get(index).withGroupId(gid));
        rebuildInspector();
        refresh();
    }

    /** Edits one group in place; the caller pushes undo when this starts a new edit. */
    void creatorUpdateGroup(String groupId, java.util.function.UnaryOperator<HologramGroup> fn) {
        int idx = indexOfGroup(groupId);
        if (idx < 0)
            return;
        if (this.targetKind == TargetKind.GROUP && groupId.equals(this.selectedGroupId)) {
            updateCurrentGroup(fn);
        } else {
            this.groups.set(idx, fn.apply(this.groups.get(idx)));
        }
        refresh();
    }

    /** Edits one group and nothing else (row-level controls). */
    void creatorUpdateGroupOnly(String groupId, java.util.function.UnaryOperator<HologramGroup> fn) {
        int idx = indexOfGroup(groupId);
        if (idx < 0)
            return;
        this.groups.set(idx, fn.apply(this.groups.get(idx)));
        refresh();
    }

    // The 3D gizmo (Move / Rotate / Scale handles over the hologram), shared with the Creator so both editors
    // drag the same selected layer through the same maths.

    HologramGizmo.Mode creatorGizmoMode() {
        return this.gizmo.mode();
    }

    void creatorSetGizmoMode(HologramGizmo.Mode mode) {
        this.gizmo.setMode(mode);
    }

    boolean creatorGizmoDragging() {
        return this.gizmo.isDragging();
    }

    /** Where the handles must not be drawn or grabbed (set by the Creator every frame). */
    void creatorGizmoClip(@Nullable HologramGizmo.Clip clip) {
        this.gizmo.setClip(clip);
    }

    void creatorGizmoRender(GuiGraphics g, net.minecraft.client.gui.Font font, int mx, int my, int w, int h) {
        if (HologramClient.previewAnchored())
            return;
        this.gizmo.render(g, font, mx, my, w, h, gizmoCenter(), (float) getTargetScale());
    }

    /** True when handles are on but their pivot is off screen or under a panel (so the Creator offers to re-frame). */
    boolean creatorGizmoHidden(int w, int h) {
        if (HologramClient.previewAnchored() || this.gizmo.mode() == HologramGizmo.Mode.OFF)
            return false;
        return !this.gizmo.pivotShown(gizmoCenter(), w, h);
    }

    /** Starts a handle drag at the mouse; true (with one undo step pushed) when a handle was hit. */
    boolean creatorGizmoBegin(double mx, double my, int w, int h) {
        if (HologramClient.previewAnchored())
            return false;
        if (!this.gizmo.beginDrag(mx, my, w, h, gizmoCenter(),
                (float) getTargetOffsetX(), (float) getTargetOffsetY(), (float) getTargetOffsetZ(),
                (float) getTargetYaw(), (float) getTargetPitch(), (float) getTargetRoll(),
                (float) getTargetScale()))
            return false;
        pushUndo();
        multiBegin();
        return true;
    }

    /** How many items (parts and groups) edits and handles act on: 1 for a single part, group or the whole hologram. */
    int creatorSelectionCount() {
        if (this.targetKind == TargetKind.ROOT)
            return 1;
        pruneMulti();
        return 1 + this.multi.size() + this.multiGroups.size();
    }

    /** Selected parts, the primary one included when it is a part. */
    int creatorSelectedParts() {
        if (this.targetKind == TargetKind.ROOT)
            return 0;
        pruneMulti();
        return this.multi.size() + (this.targetKind == TargetKind.LAYER ? 1 : 0);
    }

    /** Selected groups, the primary one included when it is a group. */
    int creatorSelectedGroups() {
        if (this.targetKind == TargetKind.ROOT)
            return 0;
        pruneMulti();
        return this.multiGroups.size() + (this.targetKind == TargetKind.GROUP ? 1 : 0);
    }

    /**
     * How many selected parts a part-only setting reaches: those of the primary's kind (a block only when it is the
     * same block). A group primary has no part-only settings, so 0.
     */
    int creatorSameKindParts() {
        HologramLayer primary = currentLayer();
        if (primary == null)
            return 0;
        int n = 1;
        for (String uid : this.multi) {
            int i = indexOfUid(uid);
            if (i >= 0 && HologramMultiEdit.sameKind(this.layers.get(i), primary.kind(), primary.id()))
                n++;
        }
        return n;
    }

    /** True when part {@code index} is selected: the primary one or one of the others picked with Shift/Ctrl. */
    boolean creatorSelectionHas(int index) {
        if (index < 0 || index >= this.layers.size() || this.targetKind == TargetKind.ROOT)
            return false;
        pruneMulti();
        return (this.targetKind == TargetKind.LAYER && index == this.selectedLayer)
                || this.multi.contains(this.layers.get(index).uid());
    }

    /** True when the group is selected: the primary one or one of the others picked with Shift/Ctrl. */
    boolean creatorGroupSelected(String groupId) {
        if (groupId == null || this.targetKind == TargetKind.ROOT)
            return false;
        pruneMulti();
        return (this.targetKind == TargetKind.GROUP && groupId.equals(this.selectedGroupId))
                || this.multiGroups.contains(groupId);
    }

    /** What a Creator control shows, for the "mixed" hint (see {@link #creatorMixed}). */
    enum Mixed { OFFSET_X, OFFSET_Y, OFFSET_Z, YAW, PITCH, ROLL, SCALE, VISIBLE, GLOW, STRETCH_X, STRETCH_Y, STRETCH_Z, EFFECTS }

    /**
     * True when another selected item holds a different value than the primary of what {@code what} shows. Exact:
     * numbers differ by more than 1e-4, effects lists are compared whole. Only the items the control's edit would
     * reach count (a covered part is not moved by the group's slider, so it cannot make Move "mixed"; groups have no
     * stretch). Controls other than these show the primary's value with no hint.
     */
    boolean creatorMixed(Mixed what) {
        if (this.targetKind == TargetKind.ROOT || !multiEditsOnQuiet())
            return false;
        Object mine = mixedValue(what, currentLayer(), currentGroup());
        for (String uid : this.multi) {
            int i = indexOfUid(uid);
            if (i < 0)
                continue;
            HologramLayer l = this.layers.get(i);
            boolean poseOrShared = what.ordinal() <= Mixed.GLOW.ordinal() || what == Mixed.EFFECTS;
            if (poseOrShared && covered(l))
                continue;
            if (mixedDiffers(mine, mixedValue(what, l, null)))
                return true;
        }
        if (what.ordinal() < Mixed.STRETCH_X.ordinal() || what == Mixed.EFFECTS)
            for (String gid : this.multiGroups) {
                int i = indexOfGroup(gid);
                if (i >= 0 && mixedDiffers(mine, mixedValue(what, null, this.groups.get(i))))
                    return true;
            }
        return false;
    }

    private boolean multiEditsOnQuiet() {
        pruneMulti();
        return !this.multi.isEmpty() || !this.multiGroups.isEmpty();
    }

    private static boolean mixedDiffers(Object a, Object b) {
        if (a instanceof Float fa && b instanceof Float fb)
            return Math.abs(fa - fb) > 1.0E-4F;
        return !java.util.Objects.equals(a, b);
    }

    private static Object mixedValue(Mixed what, @Nullable HologramLayer l, @Nullable HologramGroup g) {
        float[] pose = l != null ? poseOf(l) : g != null ? poseOf(g) : new float[7];
        return switch (what) {
            case OFFSET_X -> pose[0];
            case OFFSET_Y -> pose[1];
            case OFFSET_Z -> pose[2];
            case YAW -> pose[3];
            case PITCH -> pose[4];
            case ROLL -> pose[5];
            case SCALE -> pose[6];
            case VISIBLE -> l != null ? l.visible() : g != null && g.visible();
            case GLOW -> l != null ? l.fullbright() : g != null && g.fullbright();
            case STRETCH_X -> l != null ? l.stretchX() : 1.0F;
            case STRETCH_Y -> l != null ? l.stretchY() : 1.0F;
            case STRETCH_Z -> l != null ? l.stretchZ() : 1.0F;
            case EFFECTS -> l != null ? l.effects() : g != null ? g.effects() : List.of();
        };
    }

    /** The primary's own kind of thing: parts, groups or neither (the whole hologram). */
    boolean creatorPrimaryIsGroup() {
        return this.targetKind == TargetKind.GROUP;
    }

    /**
     * Shift/Ctrl-click on a part: adds it to the selection or takes it out. Taking out the primary hands the primary
     * role to another picked item (a part first); the last item cannot be taken out. From the root it just selects.
     */
    void creatorToggleLayerSelection(int index) {
        commitInlineBox();
        if (index < 0 || index >= this.layers.size())
            return;
        tlEnsureUids();
        if (this.targetKind == TargetKind.ROOT) {
            selectLayer(index);
            return;
        }
        pruneMulti();
        String uid = this.layers.get(index).uid();
        if (this.targetKind == TargetKind.LAYER && index == this.selectedLayer) {
            handPrimaryOn();
        } else if (!this.multi.remove(uid)) {
            this.multi.add(uid);
        }
        pruneMulti();
    }

    /** Shift/Ctrl-click on a group header: the same toggle for groups, in the one selection. */
    void creatorToggleGroupSelection(String groupId) {
        commitInlineBox();
        if (groupId == null || indexOfGroup(groupId) < 0)
            return;
        if (this.targetKind == TargetKind.ROOT) {
            selectGroup(groupId);
            return;
        }
        pruneMulti();
        if (this.targetKind == TargetKind.GROUP && groupId.equals(this.selectedGroupId)) {
            handPrimaryOn();
        } else if (!this.multiGroups.remove(groupId)) {
            this.multiGroups.add(groupId);
        }
        pruneMulti();
    }

    /** Takes the primary out of the selection: the next picked part (else group) becomes primary; no-op when alone. */
    private void handPrimaryOn() {
        if (!this.multi.isEmpty()) {
            String next = this.multi.iterator().next();
            this.multi.remove(next);
            this.targetKind = TargetKind.LAYER;
            this.selectedLayer = Math.max(0, indexOfUid(next));
            syncPickerToSelection();
        } else if (!this.multiGroups.isEmpty()) {
            String next = this.multiGroups.iterator().next();
            this.multiGroups.remove(next);
            this.targetKind = TargetKind.GROUP;
            this.selectedGroupId = next;
        } else {
            return;
        }
        rebuildInspector();
    }

    void creatorGizmoDrag(double mx, double my) {
        if (this.gizmo.isDragging()) {
            gizmoUpdate(mx, my);
            tlAutoKey();
        }
    }

    void creatorGizmoEnd() {
        if (this.gizmo.isDragging()) {
            this.gizmo.cancelDrag();
            this.multiStart.clear();
            rebuildInspector();
        }
    }

    /** Dev checks: the screen point of a handle of the selected target (see {@link HologramGizmo#devPoint}). */
    double[] creatorGizmoPoint(int axis, double v) {
        return this.gizmo.devPoint(axis, v, gizmoCenter(), (float) getTargetScale(), this.width, this.height);
    }

    /** Esc during a drag: drop the handle and take the drag back (every selected part, one undo step). */
    void creatorGizmoCancel() {
        if (this.gizmo.isDragging()) {
            this.gizmo.cancelDrag();
            this.multiStart.clear();
            undo();
        }
    }

    Vec3 creatorTargetCenter() {
        return targetWorldCenter();
    }

    /** Keeps the live multiplayer preview flowing while the Creator screen is the one ticking. */
    void creatorTick() {
        tick();
    }

    void creatorPickBlock(String blockId) {
        Block block = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.tryParse(blockId)).orElse(null);
        if (block != null)
            pickBlock(block);
    }

    // ---------------------------------------------------------------- timeline bridge (the simple Creator's strip)
    //
    // While the strip is open (tlTime is a number) the static base of every keyed pose property mirrors the timeline
    // at the playhead (tlSync), so the handles and sliders start from what is on screen. An edit of a keyed property
    // then writes a key at the playhead (After Effects' stopwatch rule, as the web editor does with a track present);
    // an edit of a property without a track only changes the static base, which applies at every time. Keyed values
    // replace the static base when drawn, so mirroring them into it changes nothing on screen or in the save.

    static final HologramTimeline.Prop[] TL_POSE = {
            HologramTimeline.Prop.OFFSET_X, HologramTimeline.Prop.OFFSET_Y, HologramTimeline.Prop.OFFSET_Z,
            HologramTimeline.Prop.ROT_X, HologramTimeline.Prop.ROT_Y, HologramTimeline.Prop.ROT_Z,
            HologramTimeline.Prop.SCALE };

    private double tlTime = Double.NaN;
    /** Static base value of each keyed pose property right after the last sync, by {@link #tlKey}. */
    private final Map<String, Float> tlSynced = new java.util.HashMap<>();
    @Nullable
    private String tlRefused;

    String creatorId() {
        return this.id;
    }

    @Nullable
    HologramTimeline creatorTimeline() {
        return this.timeline;
    }

    /**
     * Replaces the timeline (the caller pushes undo). Refused, with the reason, when it would grow past the server's
     * caps: the server would reject the whole save. A timeline that only shrinks is always taken.
     */
    @Nullable
    String creatorTimelineApply(@Nullable HologramTimeline next) {
        String problem = tlCapProblem(next);
        if (problem != null)
            return problem;
        this.timeline = next;
        tlSync();
        refresh();
        return null;
    }

    /** Starts (a time) or ends (NaN) keying at the playhead. */
    void creatorTimelineSetTime(double t) {
        this.tlTime = Double.isNaN(t) ? Double.NaN : Math.round(t * 1000.0) / 1000.0;
        this.tlSynced.clear();
        if (!Double.isNaN(this.tlTime)) {
            tlEnsureUids();
            if (tlSync())
                refresh();
        }
    }

    double creatorTimelineTime() {
        return this.tlTime;
    }

    /** Re-mirrors the keyed values; the Creator calls it every frame while the strip is open (undo, redo, key moves). */
    void creatorTimelineSync() {
        if (Double.isNaN(this.tlTime))
            return;
        tlEnsureUids();
        if (tlSync())
            refresh();
    }

    /** The layer's stable id for timeline tracks, assigned first when it has none (fresh or duplicated layers). */
    String creatorLayerUid(int index) {
        tlEnsureUids();
        return index >= 0 && index < this.layers.size() ? this.layers.get(index).uid() : "";
    }

    /** Why the last auto-key was dropped (caps), once; null when nothing was refused. */
    @Nullable
    String creatorTimelineRefused() {
        String r = this.tlRefused;
        this.tlRefused = null;
        return r;
    }

    /**
     * The "Key" button: keys all seven pose properties of one target (root or a layer) at the playhead with its
     * current values. Null on success, else why not (caps, strip closed, unknown target).
     */
    @Nullable
    String creatorTimelineKeyPose(HologramTimeline.TargetKind kind, String id) {
        if (Double.isNaN(this.tlTime))
            return "Open the timeline first";
        HologramTimeline base = this.timeline == null ? HologramTimeline.empty(4.0F) : this.timeline;
        List<HologramTimeline.Track> tracks = new ArrayList<>(base.tracks());
        for (HologramTimeline.Prop prop : TL_POSE) {
            float v = tlBase(kind, id, prop);
            if (Float.isNaN(v))
                return "Nothing to key";
            int at = tlTrackIndex(tracks, kind, id, prop);
            if (at < 0)
                tracks.add(new HologramTimeline.Track(kind, id, prop, 0, List.of(HologramTimeline.Key.linear((float) this.tlTime, v))));
            else
                tracks.set(at, tracks.get(at).withKeys(tlUpsert(tracks.get(at).keys(), (float) this.tlTime, v)));
        }
        return creatorTimelineApply(base.withTracks(tracks));
    }

    static int tlTrackIndex(List<HologramTimeline.Track> tracks, HologramTimeline.TargetKind kind, String id,
                            HologramTimeline.Prop prop) {
        for (int i = 0; i < tracks.size(); i++) {
            HologramTimeline.Track t = tracks.get(i);
            if (t.target() == kind && t.id().equals(id) && t.prop() == prop)
                return i;
        }
        return -1;
    }

    /** {@code keys} with a key at {@code time} set to {@code value}: an existing one keeps its easing. */
    static List<HologramTimeline.Key> tlUpsert(List<HologramTimeline.Key> keys, float time, float value) {
        List<HologramTimeline.Key> out = new ArrayList<>(keys.size() + 1);
        boolean placed = false;
        for (HologramTimeline.Key k : keys) {
            if (!placed && Math.abs(k.time() - time) < 5.0E-4F) {
                out.add(new HologramTimeline.Key(k.time(), value, k.ease(), k.x1(), k.y1(), k.x2(), k.y2()));
                placed = true;
            } else {
                out.add(k);
            }
        }
        if (!placed)
            out.add(HologramTimeline.Key.linear(time, value));
        out.sort(Comparator.comparingDouble(HologramTimeline.Key::time));
        return out;
    }

    @Nullable
    private static String tlCapProblem(@Nullable HologramTimeline next) {
        if (next == null)
            return null;
        return next.checkCaps(dev.watdafawx.foxstweaks.ServerConfig.hologramTimelineMaxTracks(),
                dev.watdafawx.foxstweaks.ServerConfig.hologramTimelineMaxKeys());
    }

    private static boolean tlIsPose(HologramTimeline.Prop prop) {
        return prop.ordinal() <= HologramTimeline.Prop.SCALE.ordinal();
    }

    private static String tlKey(HologramTimeline.TargetKind kind, String id, HologramTimeline.Prop prop) {
        return tlKey(kind, id, prop, 0);
    }

    private static String tlKey(HologramTimeline.TargetKind kind, String id, HologramTimeline.Prop prop, int effect) {
        return kind.name() + ':' + id + ':' + prop.name() + (prop.isEffect() ? "#" + effect : "");
    }

    /** Pose and effect strength/speed tracks mirror into a static value; VISIBLE and TINT have none to mirror. */
    private static boolean tlMirrors(HologramTimeline.Prop prop) {
        return tlIsPose(prop) || prop.isEffect();
    }

    private void tlEnsureUids() {
        List<HologramLayer> fixed = HologramSpec.withUids(this.layers);
        for (int i = 0; i < fixed.size() && i < this.layers.size(); i++)
            if (!fixed.get(i).uid().equals(this.layers.get(i).uid()))
                this.layers.set(i, this.layers.get(i).withUid(fixed.get(i).uid()));
    }

    /** Writes every keyed pose value at the playhead into the static base. True when something changed. */
    private boolean tlSync() {
        if (Double.isNaN(this.tlTime) || this.timeline == null)
            return false;
        boolean changed = false;
        for (HologramTimeline.Track t : this.timeline.tracks()) {
            if (!tlMirrors(t.prop()) || t.keys().isEmpty())
                continue;
            float before = tlBase(t.target(), t.id(), t.prop(), t.effect());
            if (Float.isNaN(before))
                continue;
            float v = dev.watdafawx.foxstweaks.hologram.HologramTimelineEval.sample(t, this.tlTime);
            if (before != v)
                tlSetBase(t.target(), t.id(), t.prop(), t.effect(), v);
            float after = tlBase(t.target(), t.id(), t.prop(), t.effect());
            changed |= after != before;
            this.tlSynced.put(tlKey(t.target(), t.id(), t.prop(), t.effect()), after);
        }
        return changed;
    }

    /** After an edit: every keyed pose property whose static value moved away from its synced value gets a key. */
    private void tlAutoKey() {
        if (Double.isNaN(this.tlTime) || this.timeline == null)
            return;
        List<HologramTimeline.Track> tracks = null;
        List<HologramTimeline.Track> cur = this.timeline.tracks();
        for (int i = 0; i < cur.size(); i++) {
            HologramTimeline.Track t = cur.get(i);
            if (!tlMirrors(t.prop()) || t.keys().isEmpty())
                continue;
            Float synced = this.tlSynced.get(tlKey(t.target(), t.id(), t.prop(), t.effect()));
            float now = tlBase(t.target(), t.id(), t.prop(), t.effect());
            if (synced == null || Float.isNaN(now) || Math.abs(now - synced) < 1.0E-5F)
                continue;
            float v = now;
            if (t.prop() == HologramTimeline.Prop.ROT_X || t.prop() == HologramTimeline.Prop.ROT_Y
                    || t.prop() == HologramTimeline.Prop.ROT_Z) {
                // The base is wrapped to +-180; a key may hold several turns. Add the turn the user made instead.
                float s = dev.watdafawx.foxstweaks.hologram.HologramTimelineEval.sample(t, this.tlTime);
                v = s + Mth.wrapDegrees(now - synced);
            }
            if (tracks == null)
                tracks = new ArrayList<>(cur);
            tracks.set(i, t.withKeys(tlUpsert(t.keys(), (float) this.tlTime, v)));
        }
        if (tracks == null)
            return;
        HologramTimeline next = this.timeline.withTracks(tracks);
        String problem = tlCapProblem(next);
        if (problem != null) {
            this.tlRefused = problem;
            return;
        }
        this.timeline = next;
        tlSync();
    }

    /**
     * The static value a track of this property starts from: pose fields, the effect's strength (EFFECT) or speed
     * (EFFECT_SPEED), white
     * (TINT: a tint track multiplies, so white is "no tint") or the visible flag (VISIBLE, layers and groups). NaN
     * when the target or effect does not exist.
     */
    float creatorTimelineBase(HologramTimeline.TargetKind kind, String id, HologramTimeline.Prop prop, int effect) {
        return switch (prop) {
            case TINT -> kind == HologramTimeline.TargetKind.ROOT || tlTargetExists(kind, id) ? 0xFFFFFF : Float.NaN;
            case VISIBLE -> {
                if (kind == HologramTimeline.TargetKind.GROUP) {
                    int gi = indexOfGroup(id);
                    yield gi < 0 ? Float.NaN : this.groups.get(gi).visible() ? 1.0F : 0.0F;
                }
                if (kind == HologramTimeline.TargetKind.LAYER)
                    for (HologramLayer l : this.layers)
                        if (l.uid().equals(id))
                            yield l.visible() ? 1.0F : 0.0F;
                yield Float.NaN;
            }
            default -> tlBase(kind, id, prop, effect);
        };
    }

    private boolean tlTargetExists(HologramTimeline.TargetKind kind, String id) {
        if (kind == HologramTimeline.TargetKind.GROUP)
            return indexOfGroup(id) >= 0;
        for (HologramLayer l : this.layers)
            if (l.uid().equals(id))
                return true;
        return false;
    }

    /** Effects of any target by timeline address (the root has none). */
    List<HologramEffect> creatorTargetEffects(HologramTimeline.TargetKind kind, String id) {
        if (kind == HologramTimeline.TargetKind.GROUP) {
            int gi = indexOfGroup(id);
            return gi < 0 ? List.of() : this.groups.get(gi).effects();
        }
        if (kind == HologramTimeline.TargetKind.LAYER)
            for (HologramLayer l : this.layers)
                if (l.uid().equals(id))
                    return l.effects();
        return List.of();
    }

    private float tlBase(HologramTimeline.TargetKind kind, String id, HologramTimeline.Prop prop, int effect) {
        if (prop.isEffect()) {
            List<HologramEffect> fx = creatorTargetEffects(kind, id);
            if (effect < 0 || effect >= fx.size())
                return Float.NaN;
            return prop == HologramTimeline.Prop.EFFECT_SPEED ? fx.get(effect).speed() : fx.get(effect).strength();
        }
        return tlBase(kind, id, prop);
    }

    private void tlSetBase(HologramTimeline.TargetKind kind, String id, HologramTimeline.Prop prop, int effect, float v) {
        if (!prop.isEffect()) {
            tlSetBase(kind, id, prop, v);
            return;
        }
        List<HologramEffect> fx = creatorTargetEffects(kind, id);
        if (effect < 0 || effect >= fx.size())
            return;
        List<HologramEffect> next = new ArrayList<>(fx);
        HologramEffect e = fx.get(effect);
        next.set(effect, prop == HologramTimeline.Prop.EFFECT_SPEED ? e.withSpeed(v)
                : e.withStrength(Mth.clamp(v, e.type().isFx() ? 0.0F : e.type().minAmount(), e.type().isFx() ? 2.0F : e.type().maxAmount())));
        if (kind == HologramTimeline.TargetKind.GROUP) {
            int gi = indexOfGroup(id);
            if (gi >= 0)
                this.groups.set(gi, this.groups.get(gi).withEffects(next));
        } else {
            for (int i = 0; i < this.layers.size(); i++)
                if (this.layers.get(i).uid().equals(id)) {
                    this.layers.set(i, this.layers.get(i).withEffects(next));
                    break;
                }
        }
    }

    /**
     * Old effect index -> new index after an edit of one effect list (-1 = removed). Effects have no id, so an
     * effect is followed by identity (a move or a removal keeps the other instances), else by an equal type at the
     * same index (an edit makes a new instance in place). The web editor's {@code effectRemoved/effectsSwapped}.
     */
    static int[] tlEffectMap(List<HologramEffect> old, List<HologramEffect> now) {
        int[] map = new int[old.size()];
        java.util.Arrays.fill(map, -1);
        boolean[] taken = new boolean[now.size()];
        for (int i = 0; i < old.size(); i++)
            for (int j = 0; j < now.size(); j++)
                if (!taken[j] && now.get(j) == old.get(i)) {
                    map[i] = j;
                    taken[j] = true;
                    break;
                }
        for (int i = 0; i < old.size(); i++)
            if (map[i] < 0 && i < now.size() && !taken[i] && now.get(i).type() == old.get(i).type()) {
                map[i] = i;
                taken[i] = true;
            }
        return map;
    }

    /** Moves (or drops) the EFFECT and EFFECT_SPEED tracks of one target, and their synced values, by {@link #tlEffectMap}. */
    private void tlRemapEffects(HologramTimeline.TargetKind kind, String id, int[] map) {
        if (this.timeline != null)
            this.timeline = tlRemapEffects(this.timeline, kind, id, map);
        Map<String, Float> moved = new java.util.HashMap<>();
        for (HologramTimeline.Prop p : new HologramTimeline.Prop[] { HologramTimeline.Prop.EFFECT, HologramTimeline.Prop.EFFECT_SPEED }) {
            for (int i = 0; i < map.length; i++) {
                Float v = this.tlSynced.remove(tlKey(kind, id, p, i));
                if (v != null && map[i] >= 0)
                    moved.put(tlKey(kind, id, p, map[i]), v);
            }
        }
        this.tlSynced.putAll(moved);
    }

    static HologramTimeline tlRemapEffects(HologramTimeline tl, HologramTimeline.TargetKind kind, String id, int[] map) {
        boolean identity = true;
        for (int i = 0; i < map.length; i++)
            identity &= map[i] == i;
        if (identity)
            return tl;
        List<HologramTimeline.Track> out = new ArrayList<>(tl.tracks().size());
        boolean changed = false;
        for (HologramTimeline.Track t : tl.tracks()) {
            if (!t.prop().isEffect() || t.target() != kind || !t.id().equals(id)) {
                out.add(t);
                continue;
            }
            int to = t.effect() < map.length ? map[t.effect()] : -1;
            changed |= to != t.effect();
            if (to >= 0)
                out.add(to == t.effect() ? t : new HologramTimeline.Track(t.target(), t.id(), t.prop(), to, t.keys()));
        }
        return changed ? tl.withTracks(out) : tl;
    }

    private float tlBase(HologramTimeline.TargetKind kind, String id, HologramTimeline.Prop prop) {
        switch (kind) {
            case ROOT -> {
                return switch (prop) {
                    case OFFSET_X -> this.rootOffsetX;
                    case OFFSET_Y -> this.rootOffsetY;
                    case OFFSET_Z -> this.rootOffsetZ;
                    case ROT_X -> this.rootPitch;
                    case ROT_Y -> this.rootYaw;
                    case ROT_Z -> this.rootRoll;
                    case SCALE -> this.rootScale;
                    default -> Float.NaN;
                };
            }
            case GROUP -> {
                int gi = indexOfGroup(id);
                if (gi < 0)
                    return Float.NaN;
                HologramGroup g = this.groups.get(gi);
                return switch (prop) {
                    case OFFSET_X -> g.offsetX();
                    case OFFSET_Y -> g.offsetY();
                    case OFFSET_Z -> g.offsetZ();
                    case ROT_X -> g.pitch();
                    case ROT_Y -> g.yaw();
                    case ROT_Z -> g.roll();
                    case SCALE -> g.scale();
                    default -> Float.NaN;
                };
            }
            default -> {
                for (HologramLayer l : this.layers) {
                    if (!l.uid().equals(id))
                        continue;
                    return switch (prop) {
                        case OFFSET_X -> l.offsetX();
                        case OFFSET_Y -> l.offsetY();
                        case OFFSET_Z -> l.offsetZ();
                        case ROT_X -> l.pitch();
                        case ROT_Y -> l.yaw();
                        case ROT_Z -> l.roll();
                        case SCALE -> l.scale();
                        default -> Float.NaN;
                    };
                }
                return Float.NaN;
            }
        }
    }

    private void tlSetBase(HologramTimeline.TargetKind kind, String id, HologramTimeline.Prop prop, float v) {
        switch (kind) {
            case ROOT -> {
                switch (prop) {
                    case OFFSET_X -> this.rootOffsetX = Mth.clamp(v, -16.0F, 16.0F);
                    case OFFSET_Y -> this.rootOffsetY = Mth.clamp(v, -16.0F, 16.0F);
                    case OFFSET_Z -> this.rootOffsetZ = Mth.clamp(v, -16.0F, 16.0F);
                    case ROT_X -> this.rootPitch = Mth.wrapDegrees(v);
                    case ROT_Y -> this.rootYaw = Mth.wrapDegrees(v);
                    case ROT_Z -> this.rootRoll = Mth.wrapDegrees(v);
                    case SCALE -> this.rootScale = Mth.clamp(v, 0.25F, 8.0F);
                    default -> {
                    }
                }
            }
            case GROUP -> {
                int gi = indexOfGroup(id);
                if (gi >= 0)
                    this.groups.set(gi, tlWithProp(this.groups.get(gi), prop, v));
            }
            default -> {
                for (int i = 0; i < this.layers.size(); i++) {
                    HologramLayer l = this.layers.get(i);
                    if (!l.uid().equals(id))
                        continue;
                    this.layers.set(i, switch (prop) {
                        case OFFSET_X -> l.withOffset(v, l.offsetY(), l.offsetZ());
                        case OFFSET_Y -> l.withOffset(l.offsetX(), v, l.offsetZ());
                        case OFFSET_Z -> l.withOffset(l.offsetX(), l.offsetY(), v);
                        case ROT_X -> l.withRotation(l.yaw(), v, l.roll());
                        case ROT_Y -> l.withRotation(v, l.pitch(), l.roll());
                        case ROT_Z -> l.withRotation(l.yaw(), l.pitch(), v);
                        case SCALE -> l.withScale(v);
                        default -> l;
                    });
                    return;
                }
            }
        }
    }

    private static HologramGroup tlWithProp(HologramGroup g, HologramTimeline.Prop prop, float v) {
        return switch (prop) {
            case OFFSET_X -> g.withOffset(v, g.offsetY(), g.offsetZ());
            case OFFSET_Y -> g.withOffset(g.offsetX(), v, g.offsetZ());
            case OFFSET_Z -> g.withOffset(g.offsetX(), g.offsetY(), v);
            case ROT_X -> g.withRotation(g.yaw(), v, g.roll());
            case ROT_Y -> g.withRotation(v, g.pitch(), g.roll());
            case ROT_Z -> g.withRotation(g.yaw(), g.pitch(), v);
            case SCALE -> g.withScale(v);
            default -> g;
        };
    }

    /** Ends the strip's preview playhead when the editor closes; the game clock takes the hologram back. */
    private void tlEnd() {
        this.tlTime = Double.NaN;
        if (HologramTimelinePlayer.playheadMode(this.id) != HologramTimelinePlayer.PlayheadMode.LIVE)
            HologramTimelinePlayer.clearPlayhead();
    }

    /** Switches to the full editor, remembering the choice for the next time a hologram is opened. */
    void openStudio() {
        HologramEditorPrefs.setStartInCreator(false);
        if (this.minecraft != null)
            this.minecraft.setScreen(this);
    }

    private void openCreator() {
        commitInlineBox();
        HologramEditorPrefs.setStartInCreator(true);
        if (this.minecraft != null)
            this.minecraft.setScreen(new HologramCreatorScreen(this));
    }

    // ---------------------------------------------------------------- audio bridge
    //
    // HologramAudioScreen (the ♪ panel) edits audio modulations through these, like the Creator does: undo, the
    // live preview and saving stay here. Root / group / layer values are links on the timeline, so a hologram
    // without one gets an audio-only timeline (no tracks) the first time something reacts to music.

    HologramTimeline.TargetKind audioTargetKind() {
        return switch (this.targetKind) {
            case ROOT -> HologramTimeline.TargetKind.ROOT;
            case GROUP -> HologramTimeline.TargetKind.GROUP;
            case LAYER -> HologramTimeline.TargetKind.LAYER;
        };
    }

    String audioTargetId() {
        if (this.targetKind == TargetKind.GROUP)
            return this.selectedGroupId == null ? "" : this.selectedGroupId;
        if (this.targetKind == TargetKind.LAYER) {
            HologramLayer l = currentLayer();
            return l == null ? "" : l.uid();
        }
        return "";
    }

    String audioTargetName() {
        if (this.targetKind == TargetKind.ROOT)
            return "Whole hologram";
        if (this.targetKind == TargetKind.GROUP) {
            HologramGroup g = currentGroup();
            return g == null ? "Group" : "Group " + g.name();
        }
        HologramLayer l = currentLayer();
        return l == null ? "Layer" : "Layer " + (this.selectedLayer + 1) + " " + l.id();
    }

    List<HologramAudioMod> audioTargetMods() {
        return this.timeline == null ? List.of() : this.timeline.audioOf(audioTargetKind(), audioTargetId());
    }

    void audioSetTargetMods(List<HologramAudioMod> mods) {
        HologramTimeline base = this.timeline == null ? HologramTimeline.empty(4.0F) : this.timeline;
        HologramTimeline next = base.withAudioOf(audioTargetKind(), audioTargetId(), mods);
        // Removing the last modulation of an audio-only timeline removes the timeline it needed.
        this.timeline = next.tracks().isEmpty() && next.audio().isEmpty() ? null : next;
        if (multiEditsOn())
            for (var t : otherTargets()) {
                HologramTimeline b2 = this.timeline == null ? HologramTimeline.empty(4.0F) : this.timeline;
                HologramTimeline n2 = b2.withAudioOf(t.getKey(), t.getValue(), mods);
                this.timeline = n2.tracks().isEmpty() && n2.audio().isEmpty() ? null : n2;
            }
        refresh();
    }

    void audioApplyPreset(HologramAudioMod.Preset preset) {
        this.timeline = preset.applyTo(this.timeline, audioTargetKind(), audioTargetId());
        if (multiEditsOn())
            for (var t : otherTargets())
                this.timeline = preset.applyTo(this.timeline, t.getKey(), t.getValue());
        refresh();
    }

    List<HologramAudioMod> audioEffectMods(int index) {
        List<HologramEffect> fx = getTargetEffects();
        return index >= 0 && index < fx.size() ? fx.get(index).audio() : List.of();
    }

    void audioSetEffectMods(int index, List<HologramAudioMod> mods) {
        List<HologramEffect> fx = new ArrayList<>(getTargetEffects());
        if (index < 0 || index >= fx.size())
            return;
        fx.set(index, fx.get(index).withAudio(mods));
        setTargetEffects(List.copyOf(fx));
        refresh();
    }

    boolean audioTargetHas(HologramAudioMod.Param... params) {
        for (HologramAudioMod m : audioTargetMods())
            for (HologramAudioMod.Param p : params)
                if (m.param() == p)
                    return true;
        return false;
    }

    /** The ♪ panel for the selected root / group / layer, opened on {@code param}. */
    void openTargetAudio(Screen returnTo, HologramAudioMod.Param param) {
        if (this.minecraft == null)
            return;
        commitInlineBox();
        List<HologramAudioMod.Param> params = new ArrayList<>(HologramAudioMod.Param.propParams());
        if (this.targetKind == TargetKind.ROOT)
            params.add(HologramAudioMod.Param.RATE);
        this.audioFromCreator = returnTo instanceof HologramCreatorScreen;
        this.minecraft.setScreen(new HologramAudioScreen(returnTo, this, audioTargetName(), this::audioTargetMods,
                this::audioSetTargetMods, params, param, 0.0F, this::audioApplyPreset));
    }

    /** The ♪ panel for effect {@code index} of the selected group / layer. */
    void openEffectAudio(Screen returnTo, int index, HologramAudioMod.Param param) {
        List<HologramEffect> fx = getTargetEffects();
        if (this.minecraft == null || index < 0 || index >= fx.size())
            return;
        commitInlineBox();
        HologramEffect e = fx.get(index);
        float base = param == HologramAudioMod.Param.STRENGTH ? e.strength() : 0.0F;
        this.minecraft.setScreen(new HologramAudioScreen(returnTo, this, audioTargetName() + " \u00B7 " + e.label(),
                () -> audioEffectMods(index), mods -> audioSetEffectMods(index, mods),
                HologramAudioMod.Param.effectParams(), param, base, null));
    }

    // ---------------------------------------------------------------- web companion bridge
    //
    // client/web drives this editor through HologramWebBridge, the same way the Creator does: the browser is a
    // second view, this instance keeps the preview, the undo history and save/cancel. Package-private on purpose.

    int webMaxRenderDistance() {
        return this.maxRenderDistance;
    }

    boolean webAlive() {
        return !this.finalized;
    }

    dev.watdafawx.foxstweaks.client.web.WebEditor.Selection webSelection() {
        String kind = switch (this.targetKind) {
            case ROOT -> "root";
            case GROUP -> "group";
            case LAYER -> "layer";
        };
        return new dev.watdafawx.foxstweaks.client.web.WebEditor.Selection(kind, this.selectedLayer,
                this.selectedGroupId, this.soloLayerIndex, this.soloGroupId);
    }

    /** Takes everything but identity from {@code spec} (already validated by the caller), keeping the selection. */
    void webApply(HologramSpec spec, boolean newUndoStep) {
        cancelInlineBox();
        if (newUndoStep)
            pushUndo();
        this.rootOffsetX = spec.offsetX();
        this.rootOffsetY = spec.offsetY();
        this.rootOffsetZ = spec.offsetZ();
        this.rootYaw = spec.yaw();
        this.rootPitch = spec.pitch();
        this.rootRoll = spec.roll();
        this.rootScale = spec.scale();
        this.renderDistance = Math.min(spec.renderDistance(), this.maxRenderDistance);
        this.appearRadius = spec.appearRadius();
        this.appearSeconds = spec.appearSeconds();
        this.appearStyle = spec.appearStyle();
        this.groups = new ArrayList<>(spec.groups());
        this.layers = new ArrayList<>(spec.layers());
        this.timeline = spec.timeline();
        this.attach = spec.attach();
        this.path = spec.path();
        if (this.layers.isEmpty())
            this.layers.add(HologramLayer.block("minecraft:stone", Map.of(), new CompoundTag()));
        this.selectedLayer = Mth.clamp(this.selectedLayer, 0, this.layers.size() - 1);
        if (this.targetKind == TargetKind.GROUP && indexOfGroup(this.selectedGroupId) < 0)
            this.targetKind = this.groups.isEmpty() ? TargetKind.LAYER : TargetKind.GROUP;
        if (this.targetKind == TargetKind.GROUP && indexOfGroup(this.selectedGroupId) < 0)
            this.selectedGroupId = this.groups.get(0).id();
        clearSoloIfInvalid();
        rebuildInspector();
        refresh();
    }

    void webSelect(String kind, int layer, @Nullable String group) {
        switch (kind) {
            case "root" -> selectRoot();
            case "group" -> {
                if (group != null)
                    selectGroup(group);
            }
            case "layer" -> selectLayer(layer);
            default -> {
            }
        }
    }

    /** Solo exactly one layer, one group, or (both unset) nothing; not a toggle, so repeats are harmless. */
    void webSolo(int layer, @Nullable String group) {
        if (group != null && indexOfGroup(group) >= 0) {
            if (!group.equals(this.soloGroupId))
                toggleSoloGroup(group);
        } else if (layer >= 0 && layer < this.layers.size()) {
            if (this.soloLayerIndex != layer)
                toggleSoloLayer(layer);
        } else if (this.soloLayerIndex >= 0 || this.soloGroupId != null) {
            this.soloLayerIndex = -1;
            this.soloGroupId = null;
            HologramClient.clearSolo();
            rebuildInspector();
        }
    }

    // ---------------------------------------------------------------- dev-check hooks

    public HologramSpec current() {
        return buildSpec();
    }

    public List<Property<?>> currentProperties() {
        BlockState state = currentBlockState();
        return state == null ? List.of() : HologramStates.properties(state);
    }

    public void devCycleProperty(int index, int direction) {
        BlockState state = currentBlockState();
        if (state == null)
            return;
        List<Property<?>> properties = HologramStates.properties(state);
        if (index < 0 || index >= properties.size())
            return;
        cycleProperty(properties.get(index), state, direction);
    }

    public void devSetScale(float scale) {
        pushUndo();
        setTargetScale(scale);
        refresh();
    }

    public void devSetSpin(float spin) {
        pushUndo();
        setTargetSpin(spin);
        refresh();
    }

    public void devSetOffset(float x, float y, float z) {
        pushUndo();
        setTargetOffsetX(x);
        setTargetOffsetY(y);
        setTargetOffsetZ(z);
        rebuildInspector();
        refresh();
    }

    public void devSetAppearRadius(float radius) {
        pushUndo();
        this.appearRadius = (float) clamp(radius, 0.0, 64.0);
        refresh();
    }

    public void devLeftMode(int mode) {
        setPickMode(mode);
    }

    public int devSearch(String query) {
        if (this.search != null)
            this.search.setValue(query);
        refreshFilter();
        return switch (this.pickMode) {
            case PICK_ENTITIES -> this.filteredEntities.size();
            case PICK_PARTICLES -> this.filteredParticles.size();
            default -> this.filteredBlocks.size();
        };
    }

    public void devCollapsePicker(boolean collapsed) {
        setPickerCollapsed(collapsed);
    }

    public int devScroll() {
        return this.scroll;
    }

    public void devDragScrollbar(double fraction) {
        int gridY = gridTop();
        int gridH = gridHeight();
        double y = gridY + Mth.clamp(fraction, 0.0, 1.0) * gridH;
        this.draggingScrollbar = true;
        updateScrollFromMouseY(y);
        this.draggingScrollbar = false;
    }

    public int devTab() {
        return this.tab;
    }

    public void devTab(int tab) {
        this.tab = Mth.clamp(tab, TAB_LAYERS, TAB_FX);
        rebuildInspector();
    }

    public int devNumControlCount() {
        return this.numControls.size();
    }

    public void devSelectRoot() {
        selectRoot();
    }

    public void devSelectLayer(int idx) {
        selectLayer(idx);
    }

    public void devSelectGroup(String gid) {
        selectGroup(gid);
    }

    public String devAddGroup() {
        addGroup();
        return this.selectedGroupId == null ? "" : this.selectedGroupId;
    }

    public void devAssignLayerGroup(int layerIdx, String groupId) {
        if (layerIdx < 0 || layerIdx >= this.layers.size())
            return;
        pushUndo();
        this.layers.set(layerIdx, this.layers.get(layerIdx).withGroupId(groupId));
        rebuildInspector();
        refresh();
    }

    /** Clicks the first enabled button with this label through the real mouse path. Dev check only. */
    public boolean devClick(String label) {
        for (FlatBtn btn : this.flatBtns) {
            if (btn.enabled && btn.label.equals(label))
                return mouseClicked(btn.x + btn.w / 2.0, btn.y + btn.h / 2.0, 0);
        }
        return false;
    }

    public boolean devHasButton(String label) {
        for (FlatBtn btn : this.flatBtns) {
            if (btn.label.equals(label))
                return true;
        }
        return false;
    }

    public List<HologramEffect> devEffects() {
        return List.copyOf(getTargetEffects());
    }

    public void devCycleTrigger(int index) {
        cycleEffectTrigger(index);
    }

    public void devSetEffectPhase(int index, float phase) {
        setEffectPhase(index, phase);
    }

    public void devKey(int keyCode) {
        keyPressed(keyCode, 0, 0);
    }

    public void devToggleSoloLayer(int idx) {
        toggleSoloLayer(idx);
    }

    public void devToggleEffect(HologramEffect.Type type) {
        toggleEffect(type);
    }

    public void devSetEffectStrength(int index, float strength) {
        setEffectStrength(index, strength);
    }

    public void devSetEffectColor(int index, int color) {
        setEffectColor(index, color);
    }

    public void devSetEffectSpeed(int index, float speed) {
        setEffectSpeed(index, speed);
    }

    public void devRemoveEffect(int index) {
        removeEffect(index);
    }

    public void devPickEntity(String id) {
        pickEntity(id);
    }

    /** Gives every part its id now (a part gets one when it first meets a timeline or a copy), so a check can tell parts apart. */
    public void devEnsureUids() {
        tlEnsureUids();
    }

    public void devAddLayer(HologramLayer.Kind kind, String id) {
        if (this.layers.size() >= HologramLayer.MAX_LAYERS || kind == HologramLayer.Kind.STRUCTURE)
            return;
        pushUndo();
        HologramLayer layer = switch (kind) {
            case ITEM -> HologramLayer.item(id, 1.0F);
            case ENTITY -> HologramLayer.entity(id, 1.0F);
            case PARTICLE -> HologramLayer.particle(id, 1.5F);
            case IMAGE -> HologramLayer.image(id, 1.0F);
            case MODEL -> HologramLayer.model(id, 0.0F);
            case FX -> HologramLayer.fx(id, Map.of(), 0.0F);
            case CIRCLE -> HologramLayer.circle(id, Map.of(), 0.0F);
            case PIXEL -> HologramLayer.pixel(id, Map.of(), 0.0F);
            case TEXT -> HologramLayer.text(id, dev.watdafawx.foxstweaks.hologram.HologramText.preset("sign"), 0.0F);
            case BLOCK, STRUCTURE -> HologramLayer.block(id, Map.of(), 1.0F);
        };
        this.layers.add(layer);
        selectLayer(this.layers.size() - 1);
        refresh();
    }

    public void devFlushLive() {
        flushLivePreview();
    }

    public int devLayerCount() {
        return this.layers.size();
    }

    public int devGridCols() {
        return this.gridCols;
    }

    public int devFreeWidth() {
        int leftEdge = this.pickerCollapsed ? this.leftX + 64 : this.leftX + this.leftW;
        return this.rightX - leftEdge;
    }
}
