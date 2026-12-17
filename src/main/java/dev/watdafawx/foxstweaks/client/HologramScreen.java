package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.hologram.HologramAudioMod;
import dev.watdafawx.foxstweaks.hologram.HologramCrop;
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
import net.minecraft.world.phys.AABB;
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
 * State and logic of one hologram edit: layers, groups, timeline, undo/redo, live preview streaming, the studio
 * camera and the 3D gizmo. Never shown itself: {@link HologramCreatorScreen} draws the editor and works through
 * the package-private {@code creator*} bridge. It stays a {@link Screen} because the picker, grab, chat and asset
 * screens hand control back to it and it needs {@code minecraft}/{@code font} from {@link #init}.
 */
public class HologramScreen extends Screen {
    // ---- Palette ----
    private static final int DIM = 0x1A000000;
    private static int PANEL_BG = 0xE80D1117;
    private static int PANEL_BORDER = 0x40FFFFFF;
    private static int SURFACE = 0xFF161C24;
    private static int SURFACE_HOT = 0xFF212B38;
    private static int SURFACE_ACTIVE = 0x404CC9F0;
    private static int ACCENT = 0xFF4CC9F0;
    private static int TEXT = 0xFFE8EDF5;
    private static int MUTED = 0xFF8B97A8;
    private static int DANGER_BG = 0x30FF4D5A;
    private static int DANGER_TEXT = 0xFFFF7A85;
    private static final int AXIS_X = 0xFFFF5E6C;
    private static final int AXIS_Y = 0xFF5EE877;
    private static final int AXIS_Z = 0xFF5CA0FF;

    private static final int PANEL_H = 284;
    private static final int MAX_EFFECTS = HologramSpec.MAX_EFFECTS;
    private static final int MAX_HISTORY = 64;
    private static final long LIVE_SYNC_INTERVAL_MS = 100L;

    public static final int TAB_MAIN = 1;

    public static final int PICK_BLOCKS = 0;
    public static final int PICK_ENTITIES = 1;
    public static final int PICK_PARTICLES = 2;
    public static final int PICK_ITEMS = 3;



    public enum TargetKind {
        ROOT,
        GROUP,
        LAYER
    }


    private record EditorSnapshot(
            float rootOx, float rootOy, float rootOz,
            float rootYaw, float rootPitch, float rootRoll, float rootScale,
            int renderDistance, float appearRadius, float appearSeconds, int appearStyle,
            dev.watdafawx.foxstweaks.hologram.HologramBounds bounds,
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
    private dev.watdafawx.foxstweaks.hologram.HologramBounds bounds = dev.watdafawx.foxstweaks.hologram.HologramBounds.NONE;
    private List<HologramGroup> groups;
    private List<HologramLayer> layers;
    /** Edited in the Creator's timeline strip. */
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
    private int scroll;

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


    // Computed layout
    private int leftX, leftW;
    private int rightX, rightW;
    private int top;



    public HologramScreen(HologramOpenPayload payload) {
        super(Component.translatable("screen.foxstweaks.hologram.title"));
        HologramSpec spec = payload.spec();
        this.initialSpec = spec;
        this.creatorFresh = payload.fresh();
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
        this.bounds = spec.bounds();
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
        this.cachedSpec = null;
        syncPickerToSelection();
    }

    public static void open(HologramOpenPayload payload) {
        if (payload.spec() == null)
            return;
        HologramScreen editor = new HologramScreen(payload);
        Minecraft.getInstance().setScreen(new HologramCreatorScreen(editor));
    }

    // ---------------------------------------------------------------- layout & lifecycle





    /** Palette from the shared GUI kit theme (light or dark): see {@link HologramSimpleTheme#refresh()}. */
    static void refreshPalette() {
        HologramSimpleTheme.refresh();
        PANEL_BG = HologramSimpleTheme.PANEL_BG;
        PANEL_BORDER = HologramSimpleTheme.PANEL_BORDER;
        SURFACE = HologramSimpleTheme.SURFACE;
        SURFACE_HOT = HologramSimpleTheme.SURFACE_HOT;
        SURFACE_ACTIVE = HologramSimpleTheme.ACCENT_BG;
        ACCENT = HologramSimpleTheme.ACCENT;
        TEXT = HologramSimpleTheme.TEXT;
        MUTED = HologramSimpleTheme.MUTED;
        DANGER_BG = (0x30 << 24) | (HologramSimpleTheme.DANGER & 0xFFFFFF);
        DANGER_TEXT = HologramSimpleTheme.DANGER;
    }

    @Override
    protected void init() {
        refreshPalette();
        // The Creator draws everything; this instance keeps the hologram state, preview and camera.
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
        this.targetKind = TargetKind.ROOT;
        this.multi.clear();
        this.multiGroups.clear();
    }

    private void selectGroup(String groupId) {
        if (indexOfGroup(groupId) < 0)
            return;
        this.targetKind = TargetKind.GROUP;
        this.selectedGroupId = groupId;
        this.multi.clear();
        this.multiGroups.clear();
    }

    private void selectLayer(int index) {
        if (index < 0 || index >= this.layers.size())
            return;
        this.targetKind = TargetKind.LAYER;
        this.selectedLayer = index;
        this.multi.clear(); // a plain pick is a single selection again
        this.multiGroups.clear();
        syncPickerToSelection();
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




    // ---------------------------------------------------------------- history (undo / redo / revert)

    private EditorSnapshot snapshot() {
        return new EditorSnapshot(
                this.rootOffsetX, this.rootOffsetY, this.rootOffsetZ,
                this.rootYaw, this.rootPitch, this.rootRoll, this.rootScale,
                this.renderDistance, this.appearRadius, this.appearSeconds, this.appearStyle, this.bounds,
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
        this.bounds = snap.bounds();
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
        refresh();
    }

    // ---------------------------------------------------------------- UI builders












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
        refresh();
    }










    // ---------------------------------------------------------------- target property getters/setters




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
            case ROOT -> this.rootScale = Mth.clamp(v, HologramSpec.MIN_ROOT_SCALE, HologramSpec.MAX_SCALE);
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
        refresh();
    }

    private void toggleGroupVisible(String groupId) {
        int idx = indexOfGroup(groupId);
        if (idx < 0)
            return;
        pushUndo();
        HologramGroup g = this.groups.get(idx);
        this.groups.set(idx, g.withVisible(!g.visible()));
        refresh();
    }



    private void duplicateLayer(int index) {
        if (index < 0 || index >= this.layers.size() || this.layers.size() >= HologramLayer.MAX_LAYERS)
            return;
        pushUndo();
        HologramLayer src = this.layers.get(index);
        HologramLayer copy = src.withOffset(src.offsetX(), src.offsetY() + 0.5F, src.offsetZ()).withName(copyName(src));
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

    /**
     * Placement origin for newly added parts: center of the existing parts' bounding box
     * (snapped to 0.25) instead of stacking vertically above the highest part.
     */
    private float[] newPartOrigin() {
        if (this.layers.isEmpty())
            return new float[]{0.0F, 0.0F, 0.0F};
        float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
        float minZ = Float.POSITIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        for (HologramLayer l : this.layers) {
            float ox = l.offsetX();
            float oy = l.offsetY();
            float oz = l.offsetZ();
            float h = layerStackHeight(l);
            minX = Math.min(minX, ox);
            maxX = Math.max(maxX, ox);
            minY = Math.min(minY, oy);
            maxY = Math.max(maxY, oy + h);
            minZ = Math.min(minZ, oz);
            maxZ = Math.max(maxZ, oz);
        }
        float cx = Math.round(((minX + maxX) * 0.5F) * 4.0F) / 4.0F;
        float spanY = maxY - minY;
        float cy = spanY <= 1.01F
                ? minY
                : Math.round(((minY + maxY - 1.0F) * 0.5F) * 4.0F) / 4.0F;
        float cz = Math.round(((minZ + maxZ) * 0.5F) * 4.0F) / 4.0F;
        return new float[]{cx, cy, cz};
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
        refresh();
    }

    public void addGrabbedLayers(List<HologramLayer> grabbed) {
        addGrabbedLayers(grabbed, false, null);
    }

    public void addGrabbedLayers(List<HologramLayer> grabbed, boolean preserveLayout, @Nullable String groupLabel) {
        if (grabbed == null || grabbed.isEmpty() || this.layers.size() >= HologramLayer.MAX_LAYERS)
            return;
        pushUndo();
        float[] origin = preserveLayout ? new float[]{0.0F, 0.0F, 0.0F} : newPartOrigin();
        String groupId = (this.targetKind == TargetKind.GROUP && this.selectedGroupId != null)
                ? this.selectedGroupId : "";
        boolean createdGroup = false;
        if (preserveLayout && groupId.isEmpty() && grabbed.size() > 1
                && this.groups.size() < HologramGroup.MAX_GROUPS) {
            int n = 1;
            while (indexOfGroup("g" + n) >= 0)
                n++;
            String gid = "g" + n;
            String gname = (groupLabel != null && !groupLabel.isBlank()) ? groupLabel.trim() : ("Area " + n);
            if (gname.length() > 32)
                gname = gname.substring(0, 32).trim();
            this.groups.add(HologramGroup.create(gid, gname));
            groupId = gid;
            createdGroup = true;
        }
        for (HologramLayer incoming : grabbed) {
            if (this.layers.size() >= HologramLayer.MAX_LAYERS)
                break;
            HologramLayer placed = incoming.withOffset(
                    origin[0] + incoming.offsetX(),
                    origin[1] + incoming.offsetY(),
                    origin[2] + incoming.offsetZ());
            if (!groupId.isEmpty() && placed.groupId().isEmpty())
                placed = placed.withGroupId(groupId);
            this.layers.add(placed);
        }
        if (createdGroup) {
            this.targetKind = TargetKind.GROUP;
            this.selectedGroupId = groupId;
        } else {
            this.targetKind = TargetKind.LAYER;
            this.selectedLayer = this.layers.size() - 1;
        }
        syncPickerToSelection();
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




    // ---------------------------------------------------------------- registries & filtering









    // ---------------------------------------------------------------- render








    // ---------------------------------------------------------------- input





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
        if (this.gizmo.isCropDragging()) {
            this.gizmo.updateCropDrag(mouseX, mouseY, this.width, this.height, hasControlDown(), next -> {
                updateCurrentLayer(l -> l.withCrop(next));
                refresh();
            });
            return;
        }
        if (this.gizmo.isStretchDragging()) {
            this.gizmo.updateStretchDrag(mouseX, mouseY, this.width, this.height, hasShiftDown(), (axis, value) -> {
                if (this.targetKind == TargetKind.LAYER) {
                    updateCurrentLayer(l -> l.withStretch(
                            axis == 0 ? value : l.stretchX(),
                            axis == 1 ? value : l.stretchY(),
                            axis == 2 ? value : l.stretchZ()));
                    refresh();
                } else if (this.targetKind == TargetKind.GROUP && this.selectedGroupId != null) {
                    int gi = indexOfGroup(this.selectedGroupId);
                    if (gi >= 0) {
                        HologramGroup gr = this.groups.get(gi);
                        this.groups.set(gi, gr.withStretch(
                                axis == 0 ? value : gr.stretchX(),
                                axis == 1 ? value : gr.stretchY(),
                                axis == 2 ? value : gr.stretchZ()));
                        refresh();
                    }
                }
            });
            return;
        }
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
            float sc = Mth.clamp(s[6] * factor, HologramSpec.MIN_LAYER_SCALE, HologramSpec.MAX_SCALE); // each part/group clamps to its own minimum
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
            if (i >= 0 && !covered(this.layers.get(i)) && !this.layers.get(i).locked())
                this.multiStart.put("L:" + uid, poseOf(this.layers.get(i)));
        }
        for (String gid : this.multiGroups) {
            int i = indexOfGroup(gid);
            if (i >= 0)
                this.multiStart.put("G:" + gid, poseOf(this.groups.get(i)));
        }
    }






    private float targetFrameRadius() {
        float s = (float) getTargetScale();
        HologramLayer l = currentLayer();
        if (l == null)
            return s;
        return switch (l.kind()) {
            case STRUCTURE -> {
                int[] d = HologramStructure.dimensions(l.data());
                int max = Math.max(d[0], Math.max(d[1], d[2]));
                yield Math.max(s, max * 0.5F * s);
            }
            case IMAGE -> {
                HologramImage image = l.image();
                yield Math.max(s, Math.max(image.width(), image.heightFor(l.id())) * 0.5F * s);
            }
            case PIXEL -> Math.max(s, HologramPixel.height(l) * 0.5F * s);
            case FX -> Math.max(s, Math.max(HologramProcedural.height(l) * 0.5F,
                    HologramProcedural.num(l, "radius", 1.0F, 0.1F, 8.0F)) * s);
            case CIRCLE -> Math.max(s, HologramProcedural.num(l, "size", 5.0F, 0.5F, 32.0F) * 0.5F * s);
            case TEXT -> Math.max(s, HologramTextRenderer.height(l) * 0.5F * s);
            case LIGHT -> Math.max(s, 0.5F * s);
            case LENS, RIPPLE, HAZE, VORTEX, CHROMA, GLITCH, ZOOM, FROST, TINT, KALEIDO, PIXELATE, SHIMMER, CAUSTICS, SCANNER, RAIN, SHIELD, LIGHTNING, VHS, GODRAYS, SONAR, FLARE, MIST, AURORA, STARFIELD, BUBBLE, RIFT, AETHER, ARC, ENCHANT, ORRERY, ORB, HELIX, HYPERCUBE, SLINGRING, SPARKS, SKYBOX -> Math.max(s, dev.watdafawx.foxstweaks.hologram.HologramLens.field(l) * s);
            case MODEL -> {
                float mh = l.model().height() > 0.0F ? l.model().height() : HologramModels.nativeHeight(l.id());
                yield Math.max(s, Math.max(1.0F, mh) * 0.5F * s);
            }
            default -> s;
        };
    }

    private void frameCamera() {
        HologramCamera.frame(gizmoCenter(), targetFrameRadius());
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


    /**
     * What the asset browser hands back: either replaces the selected layer's content, or (also when no layer
     * is selected) appends a new layer on top of the stack, like the in-panel "+ Add layer".
     */
    public void applyPickerChoice(HologramLayer.Kind kind, String id, Map<String, String> props, boolean asNewLayer) {
        applyPickerChoice(kind, id, props, new CompoundTag(), null, asNewLayer);
    }

    public void applyPickerChoice(HologramLayer.Kind kind, String id, Map<String, String> props,
                                  CompoundTag data, @Nullable String partName, boolean asNewLayer) {
        if (kind == HologramLayer.Kind.STRUCTURE || kind == HologramLayer.Kind.IMAGE)
            return;
        CompoundTag safeData = data == null ? new CompoundTag() : data;
        HologramLayer cur = this.targetKind == TargetKind.LAYER ? currentLayer() : null;
        if (!asNewLayer && cur != null && cur.fixedContent())
            return;
        if (!asNewLayer && cur != null) {
            pushUndo();
            updateCurrentLayer(l -> {
                HologramLayer next = l.withContent(kind, id, props, safeData);
                return partName != null && !partName.isBlank() ? next.withName(partName) : next;
            });
        } else {
            if (this.layers.size() >= HologramLayer.MAX_LAYERS)
                return;
            pushUndo();
            float[] origin = newPartOrigin();
            HologramLayer created = switch (kind) {
                case ITEM -> HologramLayer.item(id, origin[1]).withOffset(origin[0], origin[1], origin[2]);
                case ENTITY -> (props.isEmpty()
                        ? HologramLayer.entity(id, origin[1])
                        : HologramLayer.entity(id, origin[1]).withContent(HologramLayer.Kind.ENTITY, id, props, safeData))
                        .withOffset(origin[0], origin[1], origin[2]);
                case PARTICLE -> HologramLayer.particle(id, origin[1] + 0.5F).withOffset(origin[0], origin[1] + 0.5F, origin[2]);
                default -> (safeData.isEmpty()
                        ? HologramLayer.block(id, props, origin[1])
                        : HologramLayer.block(id, props, safeData))
                        .withOffset(origin[0], origin[1], origin[2]);
            };
            if (partName != null && !partName.isBlank())
                created = created.withName(partName);
            if (this.targetKind == TargetKind.GROUP && this.selectedGroupId != null)
                created = created.withGroupId(this.selectedGroupId);
            this.layers.add(created);
            this.targetKind = TargetKind.LAYER;
            this.selectedLayer = this.layers.size() - 1;
        }
        syncPickerToSelection();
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



    // ---------------------------------------------------------------- world center & spec building

    private Vec3 targetWorldCenter() {
        HologramSpec spec = previewSpec();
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

    /** World position of a part's pivot: its visible model centre pushed through the root, its group and its own pose. */
    private static Vec3 layerCenter(HologramSpec spec, Matrix4f root, HologramLayer l) {
        Matrix4f m = new Matrix4f(root);
        Vector3f v = new Vector3f(0.0F, 0.5F, 0.0F);
        HologramGroup g = spec.groupById(l.groupId());
        if (g != null)
            m.mul(HologramSpec.groupMatrix(g));
        m.mul(HologramSpec.layerMatrix(l));
        float bx0 = -0.5F, by0 = 0.0F, bz0 = -0.5F, bx1 = 0.5F, by1 = 1.0F, bz1 = 0.5F;
        boolean hasBox = false;
        if (l.kind() == HologramLayer.Kind.PARTICLE) {
            v.set(0.0F, 0.0F, 0.0F);
        } else if (l.kind() == HologramLayer.Kind.BLOCK) {
            float[] fb = net.neoforged.fml.ModList.get().isLoaded("immersive_furniture")
                    ? dev.watdafawx.foxstweaks.compat.ImmersiveFurnitureCompat.layerLocalBounds(l)
                    : null;
            if (fb != null) {
                bx0 = fb[0]; by0 = fb[1]; bz0 = fb[2];
                bx1 = fb[3]; by1 = fb[4]; bz1 = fb[5];
            }
            hasBox = true;
        } else if (l.kind() == HologramLayer.Kind.STRUCTURE) {
            int[] d = HologramStructure.dimensions(l.data());
            bx0 = -d[0] * 0.5F; bx1 = d[0] * 0.5F;
            by0 = 0.0F; by1 = d[1];
            bz0 = -d[2] * 0.5F; bz1 = d[2] * 0.5F;
            hasBox = true;
        } else if (l.kind() == HologramLayer.Kind.IMAGE && l.image().billboard() == HologramImage.Billboard.FIXED) {
            float iw = l.image().width(), ih = l.image().heightFor(l.id());
            bx0 = -iw * 0.5F; bx1 = iw * 0.5F;
            by0 = 0.0F; by1 = ih;
            bz0 = 0.0F; bz1 = 0.0F;
            hasBox = true;
        } else if (l.kind() == HologramLayer.Kind.PIXEL) {
            v.set(0.0F, HologramPixel.height(l) * 0.5F, 0.0F);
        } else if (l.kind() == HologramLayer.Kind.FX) {
            v.set(0.0F, HologramProcedural.height(l) * 0.5F, 0.0F);
        } else if (l.kind() == HologramLayer.Kind.CIRCLE) {
            v.set(0.0F, 0.05F, 0.0F);
        } else if (l.kind() == HologramLayer.Kind.TEXT) {
            float[] tb = HologramTextRenderer.localBounds(l);
            bx0 = tb[0]; by0 = tb[1]; bz0 = tb[2];
            bx1 = tb[3]; by1 = tb[4]; bz1 = tb[5];
            hasBox = true;
        } else if (l.kind() == HologramLayer.Kind.MODEL) {
            float mh = l.model().height() > 0.0F ? l.model().height() : HologramModels.nativeHeight(l.id());
            float h = Math.max(0.5F, mh);
            bx0 = -0.5F; bx1 = 0.5F;
            by0 = 0.0F; by1 = h;
            bz0 = -0.5F; bz1 = 0.5F;
            hasBox = true;
        } else if (HologramCrop.supports(l.kind())) {
            hasBox = true;
        }
        if (hasBox) {
            HologramCrop crop = l.crop();
            if (crop.isActiveFor(l.kind())) {
                float cx0 = Mth.lerp(crop.minX(), bx0, bx1);
                float cx1 = Mth.lerp(crop.maxX(), bx0, bx1);
                float cy0 = Mth.lerp(crop.minY(), by0, by1);
                float cy1 = Mth.lerp(crop.maxY(), by0, by1);
                bx0 = cx0; bx1 = cx1;
                by0 = cy0; by1 = cy1;
                if (!HologramCrop.is2D(l.kind())) {
                    float cz0 = Mth.lerp(crop.minZ(), bz0, bz1);
                    float cz1 = Mth.lerp(crop.maxZ(), bz0, bz1);
                    bz0 = cz0; bz1 = cz1;
                }
            }
            v.set((bx0 + bx1) * 0.5F, (by0 + by1) * 0.5F, (bz0 + bz1) * 0.5F);
        }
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
        HologramSpec spec = previewSpec();
        Matrix4f root = spec.rootMatrix(Minecraft.getInstance().level, 1.0F);
        if (root == null)
            root = spec.rootMatrix();
        Vec3 first = targetWorldCenter();
        double x = first.x, y = first.y, z = first.z;
        int n = 1;
        for (String uid : this.multi) {
            int i2 = indexOfUid(uid);
            if (i2 < 0 || covered(this.layers.get(i2)) || this.layers.get(i2).locked())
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


    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    @Nullable
    private HologramSpec cachedSpec;

    /** Last built spec snapshot (kept fresh by {@link #buildSpec()}); avoids rebuilding every frame in render queries. */
    private HologramSpec previewSpec() {
        return this.cachedSpec != null ? this.cachedSpec : buildSpec();
    }

    private HologramSpec buildSpec() {
        HologramSpec spec = new HologramSpec(this.id, this.pos,
                this.rootOffsetX, this.rootOffsetY, this.rootOffsetZ,
                this.rootYaw, this.rootPitch, this.rootRoll, this.rootScale,
                true, this.renderDistance, this.owner, this.ownerName,
                this.appearRadius, this.appearSeconds, this.appearStyle,
                this.groups, this.layers, this.timeline, this.attach, this.path,
                this.attach == null ? this.initialSpec.contraption() : null, this.bounds);
        this.cachedSpec = spec;
        return spec;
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


    public void saveAndClose() {
        tlEnd();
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

    /** The newest undo step (identity only): lets the Creator tell whether anything was pushed since its own last step. */
    @Nullable
    Object creatorUndoTop() {
        return this.undoStack.peek();
    }

    int creatorUndoDepth() {
        return this.undoStack.size();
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
        float[] origin = newPartOrigin();
        this.layers.add(layer.withOffset(
                origin[0] + layer.offsetX(),
                origin[1] + layer.offsetY(),
                origin[2] + layer.offsetZ()));
        this.targetKind = TargetKind.LAYER;
        this.selectedLayer = this.layers.size() - 1;
        this.multi.clear();
        this.multiGroups.clear();
        syncPickerToSelection();
        refresh();
    }

    void creatorRemoveLayer(int index) {
        if (this.layers.size() <= 1)
            return;
        removeLayer(index);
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
                this.layers.add(i + 1, src.withOffset(src.offsetX(), src.offsetY() + 0.5F, src.offsetZ()).withName(copyName(src)));
        }
        tlEnsureUids();
        List<String> fresh = new ArrayList<>();
        for (HologramLayer l : this.layers)
            if (!old.contains(l.uid()))
                fresh.add(l.uid());
        selectLayer(Math.max(0, indexOfUid(fresh.get(0))));
        for (int i = 1; i < fresh.size(); i++)
            this.multi.add(fresh.get(i));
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
        refresh();
    }

    /** Makes the group the main item without touching the selection (see {@link #creatorMakePrimaryPart}). */
    void creatorMakePrimaryGroup(String groupId) {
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

    dev.watdafawx.foxstweaks.hologram.HologramBounds creatorBounds() {
        return this.bounds;
    }

    /** No undo here: the caller pushes it (one step per drag or typed value). */
    void creatorSetBounds(dev.watdafawx.foxstweaks.hologram.HologramBounds bounds) {
        this.bounds = bounds == null ? dev.watdafawx.foxstweaks.hologram.HologramBounds.NONE : bounds;
        refresh();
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
        HologramGrab.beginRecapture(this, returnTo, this.selectedLayer);
    }

    /** Grab from world, coming back to {@code returnTo} (the Creator) instead of this screen. */
    void creatorGrab(Screen returnTo) {
        if (this.layers.size() >= HologramLayer.MAX_LAYERS)
            return;
        HologramGrab.begin(this, returnTo);
    }

    /** The asset browser, coming back to {@code returnTo} (the Creator). */
    void creatorOpenPicker(Screen returnTo) {
        if (this.minecraft == null)
            return;
        ensureLayerTarget();
        this.minecraft.setScreen(new HologramPickerScreen(this, this.pickMode, currentLayer()).returnTo(returnTo));
    }

    /** The picker opened on one kind (blocks, mobs, particles), for the simple editor's start cards. */
    void creatorOpenPicker(Screen returnTo, int mode) {
        this.pickMode = mode;
        creatorOpenPicker(returnTo);
    }

    /** True only when the editor was opened straight from creating a brand-new hologram. */
    final boolean creatorFresh;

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

    // ---- blueprints (saved holograms kept in HologramEditorPrefs)

    /**
     * The whole content as a spec tag for a blueprint: parts, groups, timeline, path and root settings. Not the hologram's
     * own id or position, and never the player attachment or the contraption it rides (those belong to this hologram).
     */
    net.minecraft.nbt.CompoundTag creatorBlueprintTag() {
        net.minecraft.nbt.CompoundTag tag = buildSpec().toTag();
        tag.remove("attach");
        tag.remove("contraption");
        tag.remove("owner");
        tag.putString("ownerName", "");
        tag.putString("id", "blueprint");
        tag.putLong("pos", 0L);
        return tag;
    }

    /** Name for a new blueprint: the first part's name; empty lets the store number it ("Blueprint n"). */
    String creatorBlueprintName() {
        return this.layers.isEmpty() ? "" : this.layers.get(0).shortName();
    }

    /**
     * Replaces the content with a blueprint, as one undo step. This hologram keeps its own attachment (the blueprint has
     * none) and the selection is reset. Returns how many picture/model assets the blueprint uses that the client has not
     * seen in the world's library (the server refuses a save whose assets it lacks), or -1 when the tag is unreadable.
     */
    int creatorApplyBlueprint(net.minecraft.nbt.CompoundTag tag) {
        HologramSpec spec = HologramSpec.fromTag(tag);
        if (spec == null)
            return -1;
        var keepAttach = this.attach;
        pushUndo();
        loadFromSpec(spec);
        this.attach = keepAttach;
        this.multi.clear();
        this.multiGroups.clear();
        this.soloLayerIndex = -1;
        this.soloGroupId = null;
        HologramClient.clearSolo();
        refresh();
        int unknown = 0;
        for (HologramLayer l : spec.layers()) {
            String hash = switch (l.kind()) {
                case IMAGE, MODEL -> l.id();
                case TEXT -> l.props().getOrDefault("bgimg", "");
                default -> "";
            };
            if (!hash.isEmpty() && dev.watdafawx.foxstweaks.client.asset.HologramAssets.knownName(hash) == null)
                unknown++;
        }
        return unknown;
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

    /** The whole hologram's size, whichever part is selected (the bottom bar edits it from any selection). */
    float creatorRootScale() {
        return this.rootScale;
    }

    void creatorSetRootScale(float scale) {
        this.rootScale = Mth.clamp(scale, HologramSpec.MIN_ROOT_SCALE, HologramSpec.MAX_SCALE);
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

    /**
     * A name for a copy of {@code src} that no part has yet: "Café Luna" -> "Café Luna 2", "Café Luna 2" -> "Café Luna 3".
     * Two rows with the same name could not be told apart in the list.
     */
    String copyName(HologramLayer src) {
        String base = src.shortName();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(.*\\S) (\\d{1,3})$").matcher(base);
        if (m.matches())
            base = m.group(1);
        java.util.Set<String> taken = new java.util.HashSet<>();
        for (HologramLayer l : this.layers)
            taken.add(l.shortName());
        for (int n = 2; n < 1000; n++) {
            String suffix = " " + n;
            String head = base.length() + suffix.length() > HologramLayer.MAX_NAME
                    ? base.substring(0, HologramLayer.MAX_NAME - suffix.length()).strip() : base;
            if (!taken.contains(head + suffix))
                return head + suffix;
        }
        return base;
    }

    /** Names a part ("" = back to the automatic name); one undo step, nothing when the name does not change. */
    void creatorRenameLayer(int index, String name) {
        if (index < 0 || index >= this.layers.size())
            return;
        HologramLayer layer = this.layers.get(index);
        String clean = HologramLayer.cleanName(name);
        // Typing the automatic name back in (or clearing the box) means "no own name".
        if (!layer.name().isEmpty() && clean.equals(layer.withName("").shortName()))
            clean = "";
        if (clean.equals(layer.name()) || (layer.name().isEmpty() && clean.equals(layer.shortName())))
            return;
        pushUndo();
        this.layers.set(index, layer.withName(clean));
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
        refresh();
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
        creatorGizmoRender(g, font, mx, my, w, h, false, false, false);
    }

    void creatorGizmoRender(GuiGraphics g, net.minecraft.client.gui.Font font, int mx, int my, int w, int h,
                            boolean altHeld, boolean shiftHeld) {
        creatorGizmoRender(g, font, mx, my, w, h, altHeld, shiftHeld, false);
    }

    void creatorGizmoRender(GuiGraphics g, net.minecraft.client.gui.Font font, int mx, int my, int w, int h,
                            boolean altHeld, boolean shiftHeld, boolean ctrlHeld) {
        if (HologramClient.previewAnchored())
            return;
        if (creatorPrimaryLocked()) { // a locked part shows no handles, so none can be hovered either
            this.gizmo.clearHover();
            return;
        }
        this.gizmo.render(g, font, mx, my, w, h, gizmoCenter(), (float) getTargetScale(),
                primaryCropContext(), primaryStretchContext(), altHeld, shiftHeld, ctrlHeld);
    }

    /** True when the current editor target is an unlocked layer or group that supports per-axis stretch. */
    boolean creatorTargetSupportsStretch() {
        if (this.targetKind == TargetKind.LAYER) {
            HologramLayer l = currentLayer();
            return l != null && !l.locked();
        }
        return this.targetKind == TargetKind.GROUP && currentGroup() != null;
    }

    @Nullable
    private HologramGizmo.StretchContext primaryStretchContext() {
        if (this.targetKind == TargetKind.LAYER) {
            HologramLayer l = currentLayer();
            if (l == null || l.locked())
                return null;
            HologramSpec spec = previewSpec();
            Matrix4f m = spec.rootMatrix(Minecraft.getInstance().level, 1.0F);
            if (m == null)
                m = spec.rootMatrix();
            HologramGroup g = spec.groupById(l.groupId());
            if (g != null)
                m.mul(HologramSpec.groupMatrix(g));
            m.mul(HologramSpec.layerMatrix(l));
            return new HologramGizmo.StretchContext(m, gizmoCenter(), l.stretchX(), l.stretchY(), l.stretchZ());
        }
        if (this.targetKind == TargetKind.GROUP) {
            HologramGroup g = currentGroup();
            if (g == null)
                return null;
            HologramSpec spec = previewSpec();
            Matrix4f m = spec.rootMatrix(Minecraft.getInstance().level, 1.0F);
            if (m == null)
                m = spec.rootMatrix();
            m.mul(HologramSpec.groupMatrix(g));
            return new HologramGizmo.StretchContext(m, gizmoCenter(), g.stretchX(), g.stretchY(), g.stretchZ());
        }
        return null;
    }

    /** True when the current editor target is an unlocked layer that supports cropping. */
    boolean creatorTargetSupportsCrop() {
        HologramLayer l = this.targetKind == TargetKind.LAYER ? currentLayer() : null;
        return l != null && !l.locked() && HologramCrop.supports(l.kind());
    }

    /** Builds the local-to-world frame and bounds of the primary layer when it supports cropping, else null. */
    @Nullable
    private HologramGizmo.CropContext primaryCropContext() {
        if (this.targetKind != TargetKind.LAYER)
            return null;
        HologramLayer l = currentLayer();
        if (l == null || l.locked() || !HologramCrop.supports(l.kind()))
            return null;
        HologramSpec spec = previewSpec();
        Matrix4f m = spec.rootMatrix(Minecraft.getInstance().level, 1.0F);
        if (m == null)
            m = spec.rootMatrix();
        HologramGroup g = spec.groupById(l.groupId());
        if (g != null)
            m.mul(HologramSpec.groupMatrix(g));
        m.mul(HologramSpec.layerMatrix(l));
        float[] b = localBoundsForCrop(l);
        return new HologramGizmo.CropContext(m, b[0], b[1], b[2], b[3], b[4], b[5], l.crop(), HologramCrop.is2D(l.kind()));
    }

    private float[] localBoundsForCrop(HologramLayer l) {
        return switch (l.kind()) {
            case BLOCK -> {
                if (net.neoforged.fml.ModList.get().isLoaded("immersive_furniture")) {
                    BlockState state = HologramStates.resolve(l.id(), l.props());
                    if (state != null
                            && dev.watdafawx.foxstweaks.client.compat.ImmersiveFurnitureClientCompat.isFurniture(state)) {
                        float[] fb = dev.watdafawx.foxstweaks.client.compat.ImmersiveFurnitureClientCompat.blockBounds(
                                state, null, l.data());
                        if (fb != null)
                            yield new float[] { fb[0] - 0.5F, fb[1], fb[2] - 0.5F, fb[3] - 0.5F, fb[4], fb[5] - 0.5F };
                    }
                }
                yield new float[] { -0.5F, 0.0F, -0.5F, 0.5F, 1.0F, 0.5F };
            }
            case STRUCTURE -> {
                int[] d = HologramStructure.dimensions(l.data());
                yield new float[] { -d[0] * 0.5F, 0.0F, -d[2] * 0.5F, d[0] * 0.5F, d[1], d[2] * 0.5F };
            }
            case MODEL -> {
                float[] mb = HologramModels.scaledBounds(l);
                yield mb != null ? mb : new float[] { -0.5F, 0.0F, -0.5F, 0.5F, 1.0F, 0.5F };
            }
            case ENTITY -> {
                var ent = HologramEntities.get(this.id, l, 0.0, 0.0, 0.0, 0.0F, 0.0F);
                float halfXZ = ent == null ? 0.5F : Math.max(0.5F, ent.getBbWidth() * 0.5F);
                float bh = ent == null ? 1.8F : Math.max(0.5F, ent.getBbHeight());
                yield new float[] { -halfXZ, 0.0F, -halfXZ, halfXZ, bh, halfXZ };
            }
            case IMAGE -> {
                float iw = l.image().width();
                float ih = l.image().heightFor(l.id());
                yield new float[] { -iw * 0.5F, 0.0F, -0.02F, iw * 0.5F, ih, 0.02F };
            }
            case TEXT -> HologramTextRenderer.localBounds(l);
            default -> new float[] { -0.5F, 0.0F, -0.5F, 0.5F, 1.0F, 0.5F };
        };
    }

    /** True when handles are on but their pivot is off screen or under a panel (so the Creator offers to re-frame). */
    boolean creatorGizmoHidden(int w, int h) {
        if (HologramClient.previewAnchored() || this.gizmo.mode() == HologramGizmo.Mode.OFF || creatorPrimaryLocked())
            return false;
        return !this.gizmo.pivotShown(gizmoCenter(), w, h);
    }

    /** Starts a handle drag at the mouse; true (with one undo step pushed) when a handle was hit. */
    boolean creatorGizmoBegin(double mx, double my, int w, int h) {
        return creatorGizmoBegin(mx, my, w, h, false, false, false);
    }

    boolean creatorGizmoBegin(double mx, double my, int w, int h, boolean altHeld, boolean shiftHeld) {
        return creatorGizmoBegin(mx, my, w, h, altHeld, shiftHeld, false);
    }

    /** Starts a handle drag (Alt+drag crop or Ctrl+drag stretch) at the mouse; pushes one undo step on hit. */
    boolean creatorGizmoBegin(double mx, double my, int w, int h, boolean altHeld, boolean shiftHeld, boolean ctrlHeld) {
        if (HologramClient.previewAnchored() || creatorPrimaryLocked())
            return false;
        if (altHeld) {
            HologramGizmo.CropContext ctx = primaryCropContext();
            if (ctx != null && this.gizmo.beginCropDrag(mx, my, w, h, ctx, (float) getTargetScale(), shiftHeld)) {
                pushUndo();
                return true;
            }
        } else if (ctrlHeld) {
            HologramGizmo.StretchContext ctx = primaryStretchContext();
            if (ctx != null && this.gizmo.beginStretchDrag(mx, my, w, h, ctx, (float) getTargetScale())) {
                pushUndo();
                return true;
            }
        }
        if (!this.gizmo.beginDrag(mx, my, w, h, gizmoCenter(), gizmoParentToWorld(),
                (float) getTargetOffsetX(), (float) getTargetOffsetY(), (float) getTargetOffsetZ(),
                (float) getTargetYaw(), (float) getTargetPitch(), (float) getTargetRoll(),
                (float) getTargetScale()))
            return false;
        pushUndo();
        multiBegin();
        return true;
    }

    /**
     * Parent-to-world transform of the current gizmo Move target: ROOT offsets live in world space (identity),
     * GROUP offsets live in root space, and LAYER offsets live in group (or root) space.
     */
    private Matrix4f gizmoParentToWorld() {
        if (this.targetKind == TargetKind.ROOT)
            return new Matrix4f();
        HologramSpec spec = previewSpec();
        Matrix4f m = spec.rootMatrix(Minecraft.getInstance().level, 1.0F);
        if (m == null)
            m = spec.rootMatrix();
        if (this.targetKind == TargetKind.LAYER) {
            HologramLayer l = currentLayer();
            if (l != null) {
                HologramGroup g = spec.groupById(l.groupId());
                if (g != null)
                    m.mul(HologramSpec.groupMatrix(g));
            }
        }
        return m;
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
    }

    void creatorGizmoDrag(double mx, double my) {
        if (this.gizmo.isDragging()) {
            gizmoUpdate(mx, my);
            if (!this.gizmo.isCropDragging() && !this.gizmo.isStretchDragging())
                tlAutoKey();
        }
    }

    void creatorGizmoEnd() {
        if (this.gizmo.isDragging()) {
            this.gizmo.cancelDrag();
            this.multiStart.clear();
        }
    }

    /** Dev checks: the screen point of a handle of the selected target (see {@link HologramGizmo#devPoint}). */
    double[] creatorGizmoPoint(int axis, double v) {
        return this.gizmo.devPoint(axis, v, gizmoCenter(), (float) getTargetScale(), this.width, this.height);
    }

    /** Dev checks: the screen point of a local-space crop handle on the primary layer. */
    @Nullable
    double[] creatorCropHandlePoint(int axis, boolean maxSide, double v) {
        HologramGizmo.CropContext ctx = primaryCropContext();
        return ctx == null ? null : this.gizmo.devCropPoint(axis, maxSide, v, ctx, (float) getTargetScale(), this.width, this.height);
    }

    /** Esc during a drag: drop the handle and take the drag back (every selected part, one undo step). */
    void creatorGizmoCancel() {
        if (this.gizmo.isDragging()) {
            this.gizmo.cancelDrag();
            this.multiStart.clear();
            undo();
        }
    }

    // ---- world pick, lock, number readout, align / distribute (batch J)

    /** True when the primary item is a locked part: no handles, nothing for a drag to move. */
    boolean creatorPrimaryLocked() {
        HologramLayer l = this.targetKind == TargetKind.LAYER ? currentLayer() : null;
        return l != null && l.locked();
    }

    boolean creatorPartLocked(int index) {
        return index >= 0 && index < this.layers.size() && this.layers.get(index).locked();
    }

    /**
     * Locks or unlocks part {@code index}, and the whole selection when it is one of several (one undo step). The new
     * state is the opposite of the clicked part's, so a mixed selection ends up all alike.
     */
    void creatorToggleLocked(int index) {
        if (index < 0 || index >= this.layers.size())
            return;
        boolean to = !this.layers.get(index).locked();
        List<String> uids = bulkUids(index);
        pushUndo();
        for (String uid : uids) {
            int i = indexOfUid(uid);
            if (i >= 0)
                this.layers.set(i, this.layers.get(i).withLocked(to));
        }
        refresh();
    }

    /** True when the mouse was over a handle the last time they were drawn. */
    boolean creatorGizmoHovering() {
        return this.gizmo.hovering();
    }

    /** The drag's number readout ("+1.25, 0, -0.5", "15\u00B0", "\u00D71.50"), or null when no handle is being dragged. */
    @Nullable
    String creatorGizmoReadout() {
        return this.gizmo.readout();
    }

    /** True when the screen rectangle (grown by pad) touches a handle drawn this frame. */
    boolean creatorGizmoOverlaps(int x, int y, int w, int h, int pad) {
        return this.gizmo.overlapsHandles(x, y, w, h, pad);
    }

    /** Screen bounds (x0, y0, x1, y1) of the handles drawn this frame, or null. */
    @Nullable
    int[] creatorGizmoBounds() {
        return this.gizmo.handleBounds();
    }

    /** The handles' pivot on screen, or null when it is behind the camera. */
    @Nullable
    int[] creatorGizmoPivotScreen(int w, int h) {
        return this.gizmo.pivotScreen(gizmoCenter(), w, h);
    }

    /**
     * The part whose box the view ray through the screen point hits first, or -1. Hidden and locked parts (and parts
     * the solo leaves out) are never picked; the ray is the one the handles use, built from the last world render.
     */
    int creatorPickPart(double mx, double my, int w, int h) {
        if (HologramClient.previewAnchored() || this.layers.isEmpty())
            return -1;
        var level = Minecraft.getInstance().level;
        HologramSpec spec = previewSpec();
        Matrix4f root = spec.rootMatrix(level, 1.0F);
        if (root == null)
            return -1;
        Vec3 cam = HologramRenderer.lastCamera();
        Vec3 end = cam.add(HologramGizmo.pickDirection(mx, my, w, h).scale(512.0));
        int best = -1;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < this.layers.size(); i++) {
            HologramLayer l = this.layers.get(i);
            if (l.locked() || !l.visible())
                continue;
            if (this.soloLayerIndex >= 0 && this.soloLayerIndex != i)
                continue;
            if (this.soloGroupId != null && !this.soloGroupId.equals(l.groupId()))
                continue;
            AABB box = spec.layerBox(root, i);
            if (box == null)
                continue;
            box = box.inflate(0.03);
            double d;
            if (box.contains(cam)) {
                d = 0.0;
            } else {
                var hit = box.clip(cam, end);
                if (hit.isEmpty())
                    continue;
                d = hit.get().distanceToSqr(cam);
            }
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    /** Dev checks: where the middle of part {@code index}'s box is on screen, or null when it has no box or is behind the camera. */
    @Nullable
    int[] creatorPartScreen(int index, int w, int h) {
        if (index < 0 || index >= this.layers.size())
            return null;
        final int idx = index;
        AABB box = buildSpec().partBox(Minecraft.getInstance().level, 1.0F, k -> k == idx);
        return box == null ? null : this.gizmo.pivotScreen(box.getCenter(), w, h);
    }

    /** Selected parts an arrange acts on: not covered by a selected group, not locked. Layer indices, list order. */
    private List<Integer> arrangeIndices() {
        tlEnsureUids();
        List<Integer> out = new ArrayList<>();
        for (String uid : selectedUids()) {
            int i = indexOfUid(uid);
            if (i >= 0 && !covered(this.layers.get(i)) && !this.layers.get(i).locked() && !out.contains(i))
                out.add(i);
        }
        out.sort(Integer::compare);
        return out;
    }

    /** How many parts Align acts on (Distribute needs three). */
    int creatorArrangeCount() {
        return this.targetKind == TargetKind.ROOT ? 0 : arrangeIndices().size();
    }

    private static float axisOffset(HologramLayer l, int axis) {
        return axis == 0 ? l.offsetX() : axis == 1 ? l.offsetY() : l.offsetZ();
    }

    private static HologramLayer withAxisOffset(HologramLayer l, int axis, float v) {
        return l.withOffset(axis == 0 ? v : l.offsetX(), axis == 1 ? v : l.offsetY(), axis == 2 ? v : l.offsetZ());
    }

    /**
     * Aligns the selected parts' offsets on {@code axis} (0 X, 1 Y, 2 Z) to their lowest ({@code mode} 0), middle (1)
     * or highest (2) value. One undo step; false (nothing pushed) when fewer than two parts qualify or nothing moves.
     */
    boolean creatorAlign(int axis, int mode) {
        List<Integer> idx = arrangeIndices();
        if (idx.size() < 2 || axis < 0 || axis > 2)
            return false;
        float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
        for (int i : idx) {
            float v = axisOffset(this.layers.get(i), axis);
            lo = Math.min(lo, v);
            hi = Math.max(hi, v);
        }
        float target = mode <= 0 ? lo : mode == 1 ? (lo + hi) * 0.5F : hi;
        boolean any = false;
        for (int i : idx)
            if (Math.abs(axisOffset(this.layers.get(i), axis) - target) > 1.0E-5F)
                any = true;
        if (!any)
            return false;
        pushUndo();
        for (int i : idx)
            this.layers.set(i, withAxisOffset(this.layers.get(i), axis, target));
        tlAutoKey();
        refresh();
        return true;
    }

    /**
     * Spaces the selected parts' offsets on {@code axis} evenly between the lowest and the highest one (they stay
     * where they are; the others are ordered by their current value). Needs three parts; one undo step.
     */
    boolean creatorDistribute(int axis) {
        List<Integer> idx = arrangeIndices();
        if (idx.size() < 3 || axis < 0 || axis > 2)
            return false;
        List<Integer> order = new ArrayList<>(idx);
        order.sort((a, b) -> Float.compare(axisOffset(this.layers.get(a), axis), axisOffset(this.layers.get(b), axis)));
        float lo = axisOffset(this.layers.get(order.get(0)), axis);
        float hi = axisOffset(this.layers.get(order.get(order.size() - 1)), axis);
        boolean any = false;
        float[] to = new float[order.size()];
        for (int k = 0; k < order.size(); k++) {
            to[k] = lo + (hi - lo) * k / (order.size() - 1);
            if (Math.abs(axisOffset(this.layers.get(order.get(k)), axis) - to[k]) > 1.0E-5F)
                any = true;
        }
        if (!any)
            return false;
        pushUndo();
        for (int k = 0; k < order.size(); k++)
            this.layers.set(order.get(k), withAxisOffset(this.layers.get(order.get(k)), axis, to[k]));
        tlAutoKey();
        refresh();
        return true;
    }

    Vec3 creatorTargetCenter() {
        return targetWorldCenter();
    }

    /** Keeps the live multiplayer preview flowing while the Creator screen is the one ticking. */
    void creatorTick() {
        tick();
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

    BlockPos creatorPos() {
        return this.pos;
    }

    /** True once the editor was saved, cancelled or deleted: whatever finishes later must leave the hologram alone. */
    boolean creatorClosed() {
        return this.finalized;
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
                    case SCALE -> this.rootScale = Mth.clamp(v, HologramSpec.MIN_ROOT_SCALE, HologramSpec.MAX_SCALE);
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
        return l == null ? "Part" : "Part " + (this.selectedLayer + 1) + " " + l.id();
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


    /** The ♪ panel for the selected root / group / layer, opened on {@code param}. */
    void openTargetAudio(Screen returnTo, HologramAudioMod.Param param) {
        if (this.minecraft == null)
            return;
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
        HologramEffect e = fx.get(index);
        float base = param == HologramAudioMod.Param.STRENGTH ? e.strength() : 0.0F;
        this.minecraft.setScreen(new HologramAudioScreen(returnTo, this, audioTargetName() + " \u00B7 " + e.label(),
                () -> audioEffectMods(index), mods -> audioSetEffectMods(index, mods),
                HologramAudioMod.Param.effectParams(), param, base, null));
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
        refresh();
    }

    public void devSetAppearRadius(float radius) {
        pushUndo();
        this.appearRadius = (float) clamp(radius, 0.0, 64.0);
        refresh();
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
        refresh();
    }



    public List<HologramEffect> devEffects() {
        return List.copyOf(getTargetEffects());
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

    public void devRemoveLayer(int index) {
        if (index >= 0 && index < this.layers.size())
            creatorRemoveLayer(index);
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
            case LIGHT -> HologramLayer.light(Map.of(), 0.5F);
            case LENS, RIPPLE, HAZE, VORTEX, CHROMA, GLITCH, ZOOM, FROST, TINT, KALEIDO, PIXELATE, SHIMMER, CAUSTICS, SCANNER, RAIN, SHIELD, LIGHTNING, VHS, GODRAYS, SONAR, FLARE, MIST, AURORA, STARFIELD, BUBBLE, RIFT, AETHER, ARC, ENCHANT, ORRERY, ORB, HELIX, HYPERCUBE, SLINGRING, SPARKS, SKYBOX -> HologramLayer.screenFx(kind, id, Map.of(), 0.5F);
            case BLOCK, STRUCTURE -> HologramLayer.block(id, Map.of(), 1.0F);
        };
        this.layers.add(layer);
        selectLayer(this.layers.size() - 1);
        refresh();
    }


    public int devLayerCount() {
        return this.layers.size();
    }




    /** Dev checks: the editor behind the Creator on screen, or null. */
    @Nullable
    public static HologramScreen devEditorOn(@Nullable Screen screen) {
        return screen instanceof HologramCreatorScreen c ? c.editor() : null;
    }

    /**
     * Dev checks written for the old Studio: "Grab", "Done" and "Browse" run the Creator's own path for them (Grab card,
     * saveAndClose, B); any other label presses the Creator control whose tooltip starts with it.
     */
    public boolean devClick(String label) {
        if (!(Minecraft.getInstance().screen instanceof HologramCreatorScreen c) || c.editor() != this)
            return false;
        return switch (label) {
            case "Grab" -> c.devGrab();
            case "Done" -> {
                saveAndClose();
                yield true;
            }
            case "Browse" -> c.devKey(GLFW.GLFW_KEY_B, 0);
            default -> c.devClick(label, 0);
        };
    }

    /** Dev checks: a key pressed on the Creator showing this editor. */
    public boolean devKey(int key) {
        return Minecraft.getInstance().screen instanceof HologramCreatorScreen c && c.editor() == this && c.devKey(key, 0);
    }
}
