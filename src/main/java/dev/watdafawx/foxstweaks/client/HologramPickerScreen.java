package dev.watdafawx.foxstweaks.client;

import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.watdafawx.foxstweaks.client.search.SearchWords;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramStates;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import io.github.watdafawx.foxui.PlainEditBox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Quaternionf;
import org.joml.Vector2i;
import org.joml.Vector2ic;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.IntConsumer;

/**
 * Full-screen asset browser for the hologram editor: blocks, mobs and particles with search, colour and shape
 * filters, favourites and recents, a rotating 3D preview and generic blockstate variant controls.
 *
 * <p>Opened from {@link HologramScreen#openPicker()}; the choice goes back through
 * {@link HologramScreen#applyPickerChoice} and the same editor instance is shown again. Everything is drawn in
 * immediate mode: each frame {@link #render} rebuilds {@link #hits}, and clicks, wheel and drags are routed to
 * the last-drawn rectangle under the cursor. The dev check clicks through the very same list by label.
 */
public class HologramPickerScreen extends Screen implements KitScaled {
    @Override
    public KitScaleBinding scaleBinding() {
        return HologramEditorScale.editorBinding();
    }

    // The simple editor's palette (HologramSimpleTheme), under the names this screen always used.
    private static int ACCENT = HologramSimpleTheme.ACCENT;
    private static int ACCENT_BG = HologramSimpleTheme.ACCENT_BG;
    private static int TEXT = HologramSimpleTheme.TEXT;
    private static int MUTED = HologramSimpleTheme.MUTED;
    private static int FAINT = HologramSimpleTheme.FAINT;
    private static int GOLD = HologramSimpleTheme.GOLD;
    private static int SURFACE = HologramSimpleTheme.SURFACE;
    private static int SURFACE_HOT = HologramSimpleTheme.SURFACE_HOT;
    private static int OUTLINE_HOT = HologramSimpleTheme.OUTLINE_HOT;
    private static int ON_ACCENT = HologramSimpleTheme.ON_ACCENT;
    private static int ACCENT_HOT = HologramSimpleTheme.ACCENT_HOT;
    private static int WELL = HologramSimpleTheme.WELL;

    /** Smallest tile cell, its height, and the scale of the two-line name under the icon. */
    private static final int CELL_MIN_W = 46;
    private static final int CELL_H = 48;
    private static final float NAME_SCALE = 0.8F;

    private static final int F_FULL = 1;
    private static final int F_STAIR = 2;
    private static final int F_ANIM = 4;
    private static final int F_LIGHT = 8;
    private static final String[] SHAPE_LABELS = { "Full block", "Slabs/stairs", "Animated", "Has light" };

    private enum Collection {
        ALL("All"), FAVOURITES("★ Favourites"), RECENT("◷ Recent"), IN_HOLOGRAM("⊞ In hologram");

        final String label;

        Collection(String label) {
            this.label = label;
        }
    }

    private record Entry(HologramLayer.Kind kind, String id, String name, String ns, @Nullable Block block,
                         @Nullable EntityType<?> type, ItemStack icon, String lower,
                         @Nullable ResourceLocation mobEffect, @Nullable net.minecraft.nbt.CompoundTag beData) {
        Entry(HologramLayer.Kind kind, String id, String name, String ns, @Nullable Block block,
              @Nullable EntityType<?> type, ItemStack icon, String lower) {
            this(kind, id, name, ns, block, type, icon, lower, null, null);
        }

        Entry(HologramLayer.Kind kind, String id, String name, String ns, @Nullable Block block,
              @Nullable EntityType<?> type, ItemStack icon, String lower, @Nullable ResourceLocation mobEffect) {
            this(kind, id, name, ns, block, type, icon, lower, mobEffect, null);
        }
    }

    private interface Drag {
        void drag(double mx, double my, double dx, double dy);
    }

    private static final class Hit {
        final int x, y, w, h;
        final int cx0, cy0, cx1, cy1;
        final String label;
        final Runnable click;
        @Nullable
        Runnable right;
        @Nullable
        IntConsumer wheel;
        @Nullable
        Drag drag;
        @Nullable
        String tooltip;

        Hit(int x, int y, int w, int h, int[] clip, String label, Runnable click) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.cx0 = clip[0];
            this.cy0 = clip[1];
            this.cx1 = clip[2];
            this.cy1 = clip[3];
            this.label = label;
            this.click = click;
        }

        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h
                    && mx >= cx0 && mx < cx1 && my >= cy0 && my < cy1;
        }
    }

    private record Chip(String label, String hit, boolean on, Runnable click) {
    }

    // ---- data shared by every opening
    private static List<Entry> BLOCKS;
    private static List<Entry> ITEMS;
    private static List<Entry> MOBS;
    private static List<Entry> PARTICLES;
    private static List<Entry> EFFECTS;
    private static List<Block> BLOCK_LIST;
    private static final Map<String, Entry> INDEX = new HashMap<>();
    private static final Map<Block, Integer> SHAPE_FLAGS = new HashMap<>();
    private static final Map<String, String> MOD_NAMES = new HashMap<>();
    private static final Map<HologramLayer.Kind, TreeMap<String, Integer>> MOD_COUNTS = new HashMap<>();

    // ---- identity
    private final HologramScreen editor;
    @Nullable
    private final HologramLayer current;
    /** Where Esc/choose go back to: the Creator driving the editor. */
    private Screen returnTo;
    private final Map<HologramLayer.Kind, List<String>> inHologram = new HashMap<>();
    private final int editorLayerCount;

    // ---- view state
    private HologramLayer.Kind kind;
    private boolean effectTab;
    private boolean furnitureTab;
    private List<Entry> furnitureEntries = List.of();
    private Collection collection = Collection.ALL;
    @Nullable
    private String modFilter;
    @Nullable
    private HologramBlockColors.Hue hue;
    private int shapeMask;
    private boolean mobsEggsOnly;
    private float previewZoom = 1.0F;
    private String searchText = "";
    private EditBox search;
    private String suggestion = "";
    private List<Entry> results = List.of();
    @Nullable
    private Entry selected;
    @Nullable
    private Entry hovered;
    private int scroll;
    private int cols = 8;
    private int visRows = 6;
    private int frame;

    // ---- block variant state: only values that differ from the block's default state
    private final Map<String, String> props = new LinkedHashMap<>();
    @Nullable
    private Map<String, String> hoverNow;
    @Nullable
    private Map<String, String> hoverNext;
    private int rightScroll;
    private int rightMax;
    private int famPage;
    private int swapPage;

    // ---- preview
    private float yaw = 225.0F;
    private float pitch = 30.0F;
    private boolean orbiting;
    private long lastNanos = System.nanoTime();

    // ---- dropdown
    private boolean dropdownOpen;
    private int dropdownScroll;
    private int popupX, popupY, popupW, popupH;

    // ---- click memory
    @Nullable
    private String lastClickKey;
    private long lastClickMs;

    // ---- layout, set in init()
    private int px0, py0, px1, py1;
    private int midX, midW, rightX, rightW;
    private int searchY, searchW, modW;
    private int closeX, tabsRight;
    private io.github.watdafawx.foxui.KitDisplayMenu display;
    private int cellW = CELL_MIN_W;
    private int gridX, gridY, gridW, gridH;
    private int flowX0, flowX1, flowX, flowY;
    private final List<String> cutText = new ArrayList<>();
    private final Map<String, String[]> nameCache = new HashMap<>();
    private int pvH;
    private int regionX, regionY, regionW, regionH;

    private final List<Hit> hits = new ArrayList<>();
    @Nullable
    private Hit dragHit;
    private int[] clip = { 0, 0, 100000, 100000 };
    private boolean backgroundDrawn;

    public HologramPickerScreen(HologramScreen editor, int mode, @Nullable HologramLayer current) {
        super(Component.literal("Browse"));
        ensureData();
        this.editor = editor;
        this.returnTo = editor;
        this.current = current;
        this.kind = switch (mode) {
            case HologramScreen.PICK_ITEMS -> HologramLayer.Kind.ITEM;
            case HologramScreen.PICK_ENTITIES -> HologramLayer.Kind.ENTITY;
            case HologramScreen.PICK_PARTICLES -> HologramLayer.Kind.PARTICLE;
            default -> HologramLayer.Kind.BLOCK;
        };

        var layers = editor.current().layers();
        this.editorLayerCount = layers.size();
        for (HologramLayer layer : layers) {
            List<String> ids = this.inHologram.computeIfAbsent(layer.kind(), k -> new ArrayList<>());
            if (!ids.contains(layer.id()))
                ids.add(layer.id());
        }
        preselectCurrent();
    }

    // ================================================================ data

    private static void ensureData() {
        if (BLOCKS != null)
            return;

        List<Entry> blocks = new ArrayList<>();
        List<Block> blockList = new ArrayList<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            if (block.asItem() == Items.AIR)
                continue;
            RenderShape shape = block.defaultBlockState().getRenderShape();
            if (shape != RenderShape.MODEL && shape != RenderShape.ENTITYBLOCK_ANIMATED && !(block instanceof EntityBlock))
                continue;
            ResourceLocation key = BuiltInRegistries.BLOCK.getKey(block);
            String name = block.getName().getString();
            blocks.add(new Entry(HologramLayer.Kind.BLOCK, key.toString(), name, key.getNamespace(), block, null,
                    new ItemStack(block.asItem()), name.toLowerCase(Locale.ROOT)));
        }
        blocks.sort(Comparator.comparing(Entry::id));
        blocks = disambiguated(blocks);
        for (Entry e : blocks)
            blockList.add(e.block());

        List<Entry> mobs = new ArrayList<>();
        for (var entry : BuiltInRegistries.ENTITY_TYPE.entrySet()) {
            ResourceLocation key = entry.getKey().location();
            EntityType<?> type = entry.getValue();
            Item egg = SpawnEggItem.byId(type);
            String name = cleanEntityName(type.getDescription().getString(), key);
            mobs.add(new Entry(HologramLayer.Kind.ENTITY, key.toString(), name, key.getNamespace(), null, type,
                    egg != null ? new ItemStack(egg) : ItemStack.EMPTY, name.toLowerCase(Locale.ROOT)));
        }
        mobs.sort(Comparator.comparing(Entry::id));

        List<Entry> particles = new ArrayList<>();
        for (var entry : BuiltInRegistries.PARTICLE_TYPE.entrySet()) {
            ResourceLocation key = entry.getKey().location();
            if (!HologramParticles.isSupported(key, entry.getValue()))
                continue;
            String name = key.getPath().replace('_', ' ');
            particles.add(new Entry(HologramLayer.Kind.PARTICLE, key.toString(), name, key.getNamespace(), null, null,
                    ItemStack.EMPTY, name.toLowerCase(Locale.ROOT)));
        }
        particles.sort(Comparator.comparing(Entry::id));

        List<Entry> effects = new ArrayList<>();
        for (var entry : BuiltInRegistries.MOB_EFFECT.entrySet()) {
            ResourceLocation key = entry.getKey().location();
            String name = entry.getValue().getDisplayName().getString();
            effects.add(new Entry(HologramLayer.Kind.ENTITY, key.toString(), name, key.getNamespace(), null, null,
                    ItemStack.EMPTY, name.toLowerCase(Locale.ROOT), key));
        }
        effects.sort(Comparator.comparing(Entry::name, String.CASE_INSENSITIVE_ORDER));

        List<Entry> items = new ArrayList<>();
        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR)
                continue;
            ResourceLocation key = BuiltInRegistries.ITEM.getKey(item);
            ItemStack stack = new ItemStack(item);
            String name = stack.getHoverName().getString();
            items.add(new Entry(HologramLayer.Kind.ITEM, key.toString(), name, key.getNamespace(), null, null,
                    stack, name.toLowerCase(Locale.ROOT)));
        }
        items.sort(Comparator.comparing(Entry::id));

        for (List<Entry> list : List.of(blocks, items, mobs, particles)) {
            for (Entry e : list)
                INDEX.put(HologramPickerFavorites.key(e.kind(), e.id()), e);
        }
        BLOCK_LIST = List.copyOf(blockList);
        ITEMS = List.copyOf(items);
        MOBS = List.copyOf(mobs);
        PARTICLES = List.copyOf(particles);
        EFFECTS = List.copyOf(effects);
        BLOCKS = List.copyOf(blocks);
    }

    /** Gives blocks that share a display name a tag (see {@link HologramBlockNames}). */
    private static List<Entry> disambiguated(List<Entry> blocks) {
        Map<String, String> names = new LinkedHashMap<>();
        for (Entry e : blocks)
            names.put(e.id(), e.name());

        Map<String, String> changed = HologramBlockNames.disambiguate(names);
        if (changed.isEmpty())
            return blocks;

        List<Entry> out = new ArrayList<>(blocks.size());
        for (Entry e : blocks) {
            String name = changed.get(e.id());
            out.add(name == null ? e : new Entry(e.kind(), e.id(), name, e.ns(), e.block(), e.type(), e.icon(),
                    name.toLowerCase(Locale.ROOT)));
        }
        return out;
    }

    private static List<Entry> all(HologramLayer.Kind kind) {
        return switch (kind) {
            case BLOCK -> BLOCKS;
            case ITEM -> ITEMS;
            case ENTITY -> MOBS;
            case PARTICLE -> PARTICLES;
            case STRUCTURE, IMAGE, MODEL, FX, CIRCLE, PIXEL, TEXT, LIGHT, LENS, RIPPLE, HAZE, VORTEX, CHROMA, GLITCH, ZOOM, FROST, TINT, KALEIDO, PIXELATE, SHIMMER, CAUSTICS, SCANNER, RAIN, SHIELD, LIGHTNING, VHS, GODRAYS, SONAR, FLARE, MIST, AURORA, STARFIELD, BUBBLE, RIFT, AETHER, ARC, ENCHANT, ORRERY, ORB, HELIX, HYPERCUBE, SLINGRING, SPARKS, SKYBOX -> List.of();
        };
    }

    @Nullable
    private static Entry entryOf(HologramLayer.Kind kind, String id) {
        return INDEX.get(HologramPickerFavorites.key(kind, id));
    }

    private static String modName(String ns) {
        return MOD_NAMES.computeIfAbsent(ns, key -> ModList.get().getModContainerById(key)
                .map(container -> container.getModInfo().getDisplayName()).orElse(key));
    }

    private static TreeMap<String, Integer> modCounts(HologramLayer.Kind kind) {
        return MOD_COUNTS.computeIfAbsent(kind, k -> {
            TreeMap<String, Integer> counts = new TreeMap<>();
            for (Entry e : all(k))
                counts.merge(e.ns(), 1, Integer::sum);
            return counts;
        });
    }

    private static int flags(Block block) {
        return SHAPE_FLAGS.computeIfAbsent(block, b -> {
            BlockState state = b.defaultBlockState();
            int f = 0;
            try {
                if (state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO))
                    f |= F_FULL;
            } catch (Throwable ignored) {
            }
            if (b instanceof SlabBlock || b instanceof StairBlock)
                f |= F_STAIR;
            if (state.getRenderShape() != RenderShape.MODEL || b instanceof EntityBlock)
                f |= F_ANIM;
            if (state.getLightEmission() > 0)
                f |= F_LIGHT;
            return f;
        });
    }

    private void preselectCurrent() {
        this.selected = null;
        this.props.clear();
        if (this.current != null && this.current.kind() == this.kind) {
            Entry e = entryOf(this.kind, this.current.id());
            if (e != null) {
                this.selected = e;
                if (this.kind == HologramLayer.Kind.BLOCK)
                    this.props.putAll(this.current.props());
                normalise();
            }
        }
    }

    // ================================================================ lifecycle

    /** A hairline or soft highlight: the theme's text colour at this alpha (was always white). */
    private static int hair(int a) {
        return (a << 24) | (TEXT & 0xFFFFFF);
    }

    /** Palette from the shared GUI kit theme (light or dark): see {@link HologramSimpleTheme#refresh()}. */
    static void refreshPalette() {
        HologramSimpleTheme.refresh();
        ACCENT = HologramSimpleTheme.ACCENT;
        ACCENT_BG = HologramSimpleTheme.ACCENT_BG;
        TEXT = HologramSimpleTheme.TEXT;
        MUTED = HologramSimpleTheme.MUTED;
        FAINT = HologramSimpleTheme.FAINT;
        GOLD = HologramSimpleTheme.GOLD;
        SURFACE = HologramSimpleTheme.SURFACE;
        SURFACE_HOT = HologramSimpleTheme.SURFACE_HOT;
        OUTLINE_HOT = HologramSimpleTheme.OUTLINE_HOT;
        ON_ACCENT = HologramSimpleTheme.ON_ACCENT;
        ACCENT_HOT = HologramSimpleTheme.ACCENT_HOT;
        WELL = HologramSimpleTheme.WELL;
    }

    @Override
    protected void init() {
        refreshPalette();
        this.font = HologramUiFont.font(this.minecraft.font);
        // One centred panel; the world stays visible around it.
        int pw = Math.min(this.width - 16, 720);
        int ph = Math.min(this.height - 16, 460);
        this.px0 = (this.width - pw) / 2;
        this.py0 = (this.height - ph) / 2;
        this.px1 = this.px0 + pw;
        this.py1 = this.py0 + ph;
        this.rightW = Mth.clamp(pw * 34 / 100, 150, 210);
        this.rightX = this.px1 - 8 - this.rightW;
        this.midX = this.px0 + 8;
        this.midW = this.rightX - 8 - this.midX;
        this.searchY = this.py0 + 26;
        this.modW = Mth.clamp(this.midW * 30 / 100, 70, 120);
        this.searchW = this.midW - this.modW - 4;

        int panelH = this.py1 - this.py0;
        this.pvH = Mth.clamp((panelH - 90) * 40 / 100, 56, 130);
        this.nameCache.clear();

        // The display cog sits left of the close chip (drawn in drawHeader); the tabs stop before it.
        this.display = new io.github.watdafawx.foxui.KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, HologramUi::theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode);
            HologramUi.refreshTheme();
            refreshPalette();
        }, HologramEditorScale.editorBinding());
        addRenderableWidget(this.display.trigger(this.px1 - 8 - 16 - 4 - 15, this.py0 + 5, 15));

        this.search = new PlainEditBox(this.font, this.midX + 5, this.searchY + 4, this.searchW - 24, 10, Component.literal("Search query")).setShadowless(true);
        this.search.setBordered(false);
        this.search.setTextColor(TEXT);
        this.search.setMaxLength(80);
        // The grey rest of the name is this screen's own (updateSuggestion); the list is for "Did you mean".
        SearchWords.of(this.search, () -> baseList().stream().map(Entry::name).toList());
        this.search.setValue(this.searchText);
        this.search.setResponder(text -> {
            this.searchText = text;
            this.scroll = 0;
            refilter(true);
        });
        updateHint();
        addRenderableWidget(this.search);

        HologramBlockColors.queue(BLOCK_LIST);
        refilter(true);
        if (this.selected != null)
            ensureVisible(this.results.indexOf(this.selected));
    }

    @Override
    public void onClose() {
        if (this.minecraft != null)
            this.minecraft.setScreen(this.returnTo);
    }

    /** Come back to {@code screen} (the Creator) instead of the bare editor state. */
    public HologramPickerScreen returnTo(Screen screen) {
        this.returnTo = screen;
        return this;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (this.backgroundDrawn)
            return;
        this.backgroundDrawn = true;
        graphics.fill(0, 0, this.width, this.height, HologramSimpleTheme.DIM);
    }

    private void updateHint() {
        String hint = this.furnitureTab ? "search Immersive Furniture..."
                : this.effectTab ? "search status effects (@mod)..." : switch (this.kind) {
            case ITEM -> "search items (@mod #tip $tag)...";
            case ENTITY -> "search mobs (@mod $tag)...";
            case PARTICLE -> "search particles (@mod)...";
            default -> "search blocks (@mod #tip $tag)...";
        };
        this.search.setHint(Component.literal(hint).withStyle(style -> style.withColor(FAINT)));
    }

    // ================================================================ filtering

    private List<Entry> baseList() {
        if (this.furnitureTab)
            return this.furnitureEntries;
        if (this.effectTab)
            return EFFECTS == null ? List.of() : EFFECTS;
        switch (this.collection) {
            case FAVOURITES:
                return byIds(HologramPickerFavorites.favourites(this.kind));
            case RECENT:
                return byIds(HologramPickerFavorites.recent(this.kind));
            case IN_HOLOGRAM:
                return byIds(this.inHologram.getOrDefault(this.kind, List.of()));
            default:
                return all(this.kind);
        }
    }

    private List<Entry> byIds(List<String> ids) {
        List<Entry> out = new ArrayList<>();
        for (String id : ids) {
            Entry e = entryOf(this.kind, id);
            if (e != null)
                out.add(e);
        }
        return out;
    }

    private void refilter(boolean requeue) {
        HologramSearch query = HologramSearch.parse(this.searchText);
        List<Entry> out = new ArrayList<>();
        List<Entry> preHue = new ArrayList<>();
        for (Entry e : baseList()) {
            if (this.modFilter != null && !this.modFilter.equals(e.ns()))
                continue;
            if (this.kind == HologramLayer.Kind.ENTITY && !this.effectTab && this.mobsEggsOnly && e.icon().isEmpty())
                continue;
            boolean ok = query.isEmpty() || (this.furnitureTab ? matchesFurniture(e.lower(), this.searchText)
                    : switch (e.kind()) {
                case BLOCK -> query.matchesBlock(e.block());
                case ITEM -> query.matchesItem(e.icon().getItem());
                case ENTITY -> query.matchesEntity(e.type(), e.id(), e.name());
                case PARTICLE -> query.matchesParticle(e.id());
                case STRUCTURE, IMAGE, MODEL, FX, CIRCLE, PIXEL, TEXT, LIGHT, LENS, RIPPLE, HAZE, VORTEX, CHROMA, GLITCH, ZOOM, FROST, TINT, KALEIDO, PIXELATE, SHIMMER, CAUSTICS, SCANNER, RAIN, SHIELD, LIGHTNING, VHS, GODRAYS, SONAR, FLARE, MIST, AURORA, STARFIELD, BUBBLE, RIFT, AETHER, ARC, ENCHANT, ORRERY, ORB, HELIX, HYPERCUBE, SLINGRING, SPARKS, SKYBOX -> false;
            });
            if (!ok)
                continue;
            if (!this.furnitureTab && this.kind == HologramLayer.Kind.BLOCK && this.shapeMask != 0
                    && (flags(e.block()) & this.shapeMask) != this.shapeMask)
                continue;
            preHue.add(e);
        }

        // A search ranks by how well the name answers it; an empty one keeps the list's own (id) order.
        // The sort is stable, so equal ranks stay in id order.
        if (!query.isEmpty()) {
            preHue.sort(Comparator.<Entry>comparingInt(e -> query.rank(e.lower()))
                    .thenComparingInt(e -> e.lower().length()));
        }

        if (this.kind == HologramLayer.Kind.BLOCK && this.hue != null) {
            if (requeue) {
                List<Block> blocks = new ArrayList<>(preHue.size());
                for (Entry e : preHue)
                    blocks.add(e.block());
                HologramBlockColors.queue(blocks);
            }
            for (Entry e : preHue) {
                if (HologramBlockColors.hueOf(e.block()) == this.hue)
                    out.add(e);
            }
        } else {
            out = preHue;
        }

        this.results = out;
        this.scroll = Mth.clamp(this.scroll, 0, maxScroll());
        updateSuggestion();
    }

    private void updateSuggestion() {
        this.suggestion = "";
        if (this.search == null)
            return;
        // An older completion must not linger on the box once the text it completed is gone.
        this.search.setSuggestion(null);
        String raw = this.searchText;
        // A misspelling reaches us corrected; the rest of the right word does not belong behind the wrong one.
        if (raw.isEmpty() || !raw.equals(this.search.getValue()))
            return;
        for (int i = 0; i < raw.length(); i++) {
            if (" @#$&-|\"".indexOf(raw.charAt(i)) >= 0) {
                this.search.setSuggestion("");
                return;
            }
        }
        String lower = raw.toLowerCase(Locale.ROOT);
        for (Entry e : this.results) {
            if (e.lower().startsWith(lower) && e.name().length() > raw.length()) {
                this.suggestion = e.name().substring(raw.length());
                break;
            }
        }
        this.search.setSuggestion(this.suggestion.isEmpty() ? null : this.suggestion);
    }

    private int maxScroll() {
        int rows = (this.results.size() + this.cols - 1) / Math.max(1, this.cols);
        return Math.max(0, rows - this.visRows);
    }

    private void ensureVisible(int index) {
        if (index < 0)
            return;
        int row = index / Math.max(1, this.cols);
        if (row < this.scroll)
            this.scroll = row;
        else if (row >= this.scroll + this.visRows)
            this.scroll = row - this.visRows + 1;
        this.scroll = Mth.clamp(this.scroll, 0, maxScroll());
    }

    // ================================================================ state changes

    private static boolean matchesFurniture(String lowerName, String rawQuery) {
        String q = rawQuery == null ? "" : rawQuery.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty())
            return true;
        for (String tok : q.split("\\s+")) {
            if (!tok.isEmpty() && !lowerName.contains(tok))
                return false;
        }
        return true;
    }

    private void setFurnitureTab() {
        if (!net.neoforged.fml.ModList.get().isLoaded("immersive_furniture"))
            return;
        this.furnitureTab = true;
        this.effectTab = false;
        this.kind = HologramLayer.Kind.BLOCK;
        this.modFilter = null;
        this.hue = null;
        this.shapeMask = 0;
        this.scroll = 0;
        this.rightScroll = 0;
        this.dropdownOpen = false;
        this.selected = null;
        var list = dev.watdafawx.foxstweaks.client.compat.ImmersiveFurnitureClientCompat.listFurniture();
        Block block = HologramStates.blockOf("immersive_furniture:furniture_entity");
        List<Entry> built = new ArrayList<>(list.size());
        for (var f : list) {
            built.add(new Entry(HologramLayer.Kind.BLOCK, "immersive_furniture:furniture_entity",
                    f.name(), "immersive_furniture", block, null, f.icon(),
                    (f.name() + " " + f.source()).toLowerCase(Locale.ROOT), null, f.beData()));
        }
        this.furnitureEntries = built;
        updateHint();
        refilter(false);
    }

    private void setEffectTab() {
        if (this.effectTab)
            return;
        this.furnitureTab = false;
        this.effectTab = true;
        this.kind = HologramLayer.Kind.ENTITY;
        this.modFilter = null;
        this.hue = null;
        this.shapeMask = 0;
        this.scroll = 0;
        this.rightScroll = 0;
        this.dropdownOpen = false;
        this.selected = null;
        updateHint();
        refilter(true);
    }

    private void setKind(HologramLayer.Kind next) {
        if (!this.effectTab && !this.furnitureTab && next == this.kind)
            return;
        this.furnitureTab = false;
        this.effectTab = false;
        this.kind = next;
        this.modFilter = null;
        this.hue = null;
        this.shapeMask = 0;
        this.scroll = 0;
        this.rightScroll = 0;
        this.dropdownOpen = false;
        preselectCurrent();
        updateHint();
        refilter(true);
        if (next == HologramLayer.Kind.BLOCK)
            HologramBlockColors.queue(BLOCK_LIST);
    }

    private void setCollection(Collection next) {
        this.collection = next;
        this.scroll = 0;
        refilter(true);
    }

    private void setHue(@Nullable HologramBlockColors.Hue next) {
        this.hue = this.hue == next ? null : next;
        this.scroll = 0;
        refilter(true);
        if (this.hue == null)
            HologramBlockColors.queue(BLOCK_LIST);
    }

    private void toggleShape(int bit) {
        this.shapeMask ^= bit;
        this.scroll = 0;
        refilter(true);
    }

    private void setMod(@Nullable String ns) {
        this.modFilter = ns;
        this.dropdownOpen = false;
        this.scroll = 0;
        refilter(true);
    }

    private void select(Entry entry) {
        this.selected = entry;
        this.props.clear();
        if (this.current != null && this.current.kind() == entry.kind() && this.current.id().equals(entry.id())
                && (entry.kind() == HologramLayer.Kind.BLOCK
                || (entry.kind() == HologramLayer.Kind.ENTITY && entry.mobEffect() == null)))
            this.props.putAll(this.current.props());
        normalise();
        this.famPage = 0;
        this.swapPage = 0;
        this.rightScroll = 0;
        this.previewZoom = 1.0F;
    }

    /** Switches block while keeping every property the new block also has, with a value it accepts. */
    private void swapBlock(Entry entry) {
        if (entry.block() == null)
            return;
        Map<String, String> old = new LinkedHashMap<>(this.props);
        this.selected = entry;
        this.props.clear();
        BlockState next = entry.block().defaultBlockState();
        for (Map.Entry<String, String> p : old.entrySet()) {
            Property<?> property = HologramStates.property(next, p.getKey());
            if (property != null && property.getValue(p.getValue()).isPresent())
                this.props.put(p.getKey(), p.getValue());
        }
        normalise();
        this.famPage = 0;
        int index = this.results.indexOf(entry);
        if (index >= 0)
            ensureVisible(index);
    }

    private void normalise() {
        if (this.selected == null) {
            this.props.clear();
            return;
        }
        if (this.selected.kind() == HologramLayer.Kind.ENTITY && this.selected.mobEffect() == null)
            return;
        if (this.selected.block() == null) {
            this.props.clear();
            return;
        }
        BlockState def = this.selected.block().defaultBlockState();
        this.props.entrySet().removeIf(p -> {
            Property<?> property = HologramStates.property(def, p.getKey());
            return property == null || property.getValue(p.getValue()).isEmpty()
                    || HologramStates.valueOf(def, property).equals(p.getValue());
        });
    }

    private void setProp(String name, String value) {
        if (this.selected == null || this.selected.block() == null)
            return;
        this.props.put(name, value);
        normalise();
    }

    private Map<String, String> merged(Map<String, String> over) {
        Map<String, String> out = new LinkedHashMap<>(this.props);
        out.putAll(over);
        if (this.selected != null && this.selected.block() != null) {
            BlockState def = this.selected.block().defaultBlockState();
            out.entrySet().removeIf(p -> {
                Property<?> property = HologramStates.property(def, p.getKey());
                return property == null || HologramStates.valueOf(def, property).equals(p.getValue());
            });
        }
        return out;
    }

    private void toggleFavourite(@Nullable Entry entry) {
        if (entry == null)
            return;
        HologramPickerFavorites.toggleFavourite(entry.kind(), entry.id());
        if (this.collection == Collection.FAVOURITES)
            refilter(false);
    }

    private void apply(boolean asNew) {
        Entry entry = this.selected;
        if (entry == null || this.minecraft == null)
            return;
        boolean fixedCurrent = this.current != null && this.current.fixedContent();
        if (!asNew && fixedCurrent && entry.mobEffect() == null)
            return;
        boolean forceNew = asNew || this.current == null || (entry.mobEffect() != null && fixedCurrent);
        if (forceNew && this.editorLayerCount >= HologramLayer.MAX_LAYERS)
            return;
        if (entry.mobEffect() != null) {
            Map<String, String> chosen = new LinkedHashMap<>();
            String targetEntity;
            if (!forceNew && this.current != null && this.current.kind() == HologramLayer.Kind.ENTITY) {
                targetEntity = this.current.id();
                chosen.putAll(this.current.props());
                chosen.put("effect", entry.id());
            } else {
                targetEntity = "minecraft:armor_stand";
                chosen.put("effect", entry.id());
                chosen.put("invisible", "true");
            }
            this.editor.applyPickerChoice(HologramLayer.Kind.ENTITY, targetEntity, chosen, forceNew);
            this.minecraft.setScreen(this.returnTo);
            return;
        }
        if (entry.beData() != null) {
            Map<String, String> chosen = new LinkedHashMap<>(this.props);
            this.editor.applyPickerChoice(entry.kind(), entry.id(), chosen, entry.beData().copy(), entry.name(), forceNew);
            this.minecraft.setScreen(this.returnTo);
            return;
        }
        HologramPickerFavorites.addRecent(entry.kind(), entry.id());
        Map<String, String> chosen = (entry.kind() == HologramLayer.Kind.BLOCK || entry.kind() == HologramLayer.Kind.ENTITY)
                ? new LinkedHashMap<>(this.props) : Map.of();
        this.editor.applyPickerChoice(entry.kind(), entry.id(), chosen, forceNew);
        this.minecraft.setScreen(this.returnTo);
    }

    // ================================================================ input

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (this.dropdownOpen && !inPopup(mx, my)) {
            this.dropdownOpen = false;
            return true;
        }
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            Hit hit = this.hits.get(i);
            if (!hit.contains(mx, my))
                continue;
            if (this.search != null) {
                this.search.setFocused(false);
                setFocused(null);
            }
            if (button == 1 && hit.right != null) {
                hit.right.run();
                return true;
            }
            if (button == 0) {
                hit.click.run();
                if (hit.drag != null) {
                    this.dragHit = hit;
                    hit.drag.drag(mx, my, 0.0, 0.0);
                }
                return true;
            }
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        this.dragHit = null;
        this.orbiting = false;
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (this.dragHit != null && button == 0 && this.dragHit.drag != null) {
            this.dragHit.drag.drag(mx, my, dx, dy);
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        int dir = sy > 0 ? -1 : (sy < 0 ? 1 : 0);
        if (dir == 0)
            return false;
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            Hit hit = this.hits.get(i);
            if (hit.wheel != null && hit.contains(mx, my)) {
                hit.wheel.accept(dir);
                return true;
            }
        }
        if (mx >= this.regionX && mx < this.regionX + this.regionW && my >= this.regionY && my < this.regionY + this.regionH) {
            this.rightScroll = Mth.clamp(this.rightScroll + dir * 16, 0, this.rightMax);
            return true;
        }
        if (mx >= this.gridX && mx < this.gridX + this.gridW + 8 && my >= this.gridY && my < this.gridY + this.gridH) {
            this.scroll = Mth.clamp(this.scroll + dir * (hasShiftDown() ? 3 : 1), 0, maxScroll());
            return true;
        }
        return super.mouseScrolled(mx, my, sx, sy);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (this.dropdownOpen) {
                this.dropdownOpen = false;
                return true;
            }
            onClose();
            return true;
        }
        boolean typing = this.search != null && this.search.isFocused();
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            if (hasShiftDown() || hasControlDown())
                apply(true);
            else
                pick();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_TAB) {
            if (typing && !this.suggestion.isEmpty()) {
                this.search.setValue(this.searchText + this.suggestion);
                this.search.moveCursorToEnd(false);
            } else if (!typing || !this.search.keyPressed(keyCode, scanCode, modifiers)) {
                setFocused(this.search);
                this.search.setFocused(true);
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_UP || keyCode == GLFW.GLFW_KEY_DOWN) {
            move(0, keyCode == GLFW.GLFW_KEY_UP ? -1 : 1);
            return true;
        }
        if (!typing) {
            if (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_RIGHT) {
                move(keyCode == GLFW.GLFW_KEY_LEFT ? -1 : 1, 0);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_F) {
                toggleFavourite(this.selected);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_SLASH) {
                setFocused(this.search);
                this.search.setFocused(true);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_1) {
                setKind(HologramLayer.Kind.BLOCK);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_2) {
                setKind(HologramLayer.Kind.ENTITY);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_3) {
                setKind(HologramLayer.Kind.PARTICLE);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_4) {
                setEffectTab();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_5) {
                setKind(HologramLayer.Kind.ITEM);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_6 && net.neoforged.fml.ModList.get().isLoaded("immersive_furniture")) {
                setFurnitureTab();
                return true;
            }
        }
        if (keyCode == GLFW.GLFW_KEY_F && hasControlDown()) {
            setFocused(this.search);
            this.search.setFocused(true);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (this.search != null && !this.search.isFocused() && Character.isLetterOrDigit(c)
                && c != 'f' && c != 'F' && (c < '1' || c > '5')) {
            setFocused(this.search);
            this.search.setFocused(true);
            return this.search.charTyped(c, modifiers);
        }
        if (this.search != null && !this.search.isFocused() && (c == 'f' || c == 'F' || c == '/' || (c >= '1' && c <= '4')))
            return true;
        return super.charTyped(c, modifiers);
    }

    private void move(int dx, int dy) {
        if (this.results.isEmpty())
            return;
        int index = this.selected == null ? -1 : this.results.indexOf(this.selected);
        int next;
        if (index < 0)
            next = 0;
        else
            next = Mth.clamp(index + dx + dy * this.cols, 0, this.results.size() - 1);
        Entry entry = this.results.get(next);
        if (entry != this.selected)
            select(entry);
        ensureVisible(next);
    }

    private boolean inPopup(double mx, double my) {
        return mx >= this.popupX && mx < this.popupX + this.popupW && my >= this.popupY && my < this.popupY + this.popupH;
    }

    // ================================================================ hit helpers

    private Hit addHit(int x, int y, int w, int h, String label, Runnable click) {
        Hit hit = new Hit(x, y, w, h, this.clip, label, click);
        this.hits.add(hit);
        return hit;
    }

    private void setClip(int x0, int y0, int x1, int y1) {
        this.clip = new int[] { x0, y0, x1, y1 };
    }

    private void clearClip() {
        this.clip = new int[] { 0, 0, 100000, 100000 };
    }

    private boolean unclipped() {
        return this.clip[2] > 90000;
    }

    private static boolean over(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private Hit chip(GuiGraphics g, int mx, int my, int x, int y, int w, int h, String label, String hitLabel,
                     boolean on, Runnable click) {
        boolean hot = over(mx, my, x, y, w, h) && over(mx, my, this.clip[0], this.clip[1],
                this.clip[2] - this.clip[0], this.clip[3] - this.clip[1]);
        g.fill(x, y, x + w, y + h, on ? ACCENT_BG : (hot ? SURFACE_HOT : SURFACE));
        outline(g, x, y, w, h, on ? ACCENT : (hot ? OUTLINE_HOT : hair(0x20)));
        // a chip that is on screen and still too narrow for its words is a layout bug (scrolled-away ones are not)
        if (this.font.width(label) > w - 4 && y >= this.clip[1] && y + h <= this.clip[3])
            this.cutText.add(hitLabel + ": " + label);
        String text = ellipsize(label, w - 4);
        g.drawString(this.font, text, x + (w - this.font.width(text)) / 2, y + (h - 8) / 2 + 1,
                on ? ACCENT : TEXT, false);
        return addHit(x, y, w, h, hitLabel, click);
    }

    /** The filled accent button (the Creator's primary button); a disabled one has no hit at all. */
    private void primary(GuiGraphics g, int mx, int my, int x, int y, int w, int h, String label, String hitLabel,
                         boolean enabled, Runnable click, String tip) {
        boolean hot = enabled && over(mx, my, x, y, w, h);
        g.fill(x, y, x + w, y + h, enabled ? (hot ? ACCENT_HOT : ACCENT) : SURFACE);
        if (!enabled)
            outline(g, x, y, w, h, hair(0x15));
        String text = this.font.plainSubstrByWidth(label, w - 4);
        g.drawString(this.font, text, x + (w - this.font.width(text)) / 2, y + (h - 8) / 2 + 1,
                enabled ? ON_ACCENT : FAINT, false);
        if (enabled)
            addHit(x, y, w, h, hitLabel, click).tooltip = tip;
    }

    private void panel(GuiGraphics g, int x, int y, int w, int h) {
        HologramSimpleTheme.panel(g, x, y, w, h);
    }

    private static void outline(GuiGraphics g, int x, int y, int w, int h, int color) {
        HologramSimpleTheme.outline(g, x, y, w, h, color);
    }

    private void tiny(GuiGraphics g, String text, float x, float y, int color) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0.0F);
        g.pose().scale(0.5F, 0.5F, 1.0F);
        g.drawString(this.font, text, 0, 0, color, false);
        g.pose().popPose();
    }

    private void scaledCentered(GuiGraphics g, String text, float cx, float y, float scale, int color) {
        g.pose().pushPose();
        g.pose().translate(Math.round(cx - this.font.width(text) * scale / 2.0F), Math.round(y), 0.0F);
        g.pose().scale(scale, scale, 1.0F);
        g.drawString(this.font, text, 0, 0, color, false);
        g.pose().popPose();
    }

    // ---------------------------------------------------------------- wrapping chip rows

    private void flowStart(int x0, int y, int x1) {
        this.flowX0 = x0;
        this.flowX1 = x1;
        this.flowX = x0;
        this.flowY = y;
    }

    /** Reserves a {@code w}-wide slot in the row, wrapping to the next row (15 px lower) when it does not fit. */
    private int flowSlot(int w) {
        if (this.flowX != this.flowX0 && this.flowX + w > this.flowX1) {
            this.flowX = this.flowX0;
            this.flowY += 15;
        }
        int x = this.flowX;
        this.flowX += w + 3;
        return x;
    }

    private int flowEnd() {
        return this.flowY + 15;
    }

    private Hit flowChip(GuiGraphics g, int mx, int my, String label, String hitLabel, boolean on, Runnable click) {
        int w = Math.min(this.flowX1 - this.flowX0, this.font.width(label) + 12);
        int x = flowSlot(w);
        return chip(g, mx, my, x, this.flowY, w, 13, label, hitLabel, on, click);
    }

    // ================================================================ render

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        long now = System.nanoTime();
        float dt = Math.min(0.1F, (now - this.lastNanos) / 1.0E9F);
        this.lastNanos = now;
        if (!this.orbiting)
            this.yaw = (this.yaw + dt * 28.0F) % 360.0F;
        this.frame++;
        this.backgroundDrawn = false;
        HologramCamera.setMovementBlocked(true);

        this.hits.clear();
        this.cutText.clear();
        clearClip();
        this.hovered = null;
        this.hoverNow = this.hoverNext;
        this.hoverNext = null;

        if (!HologramBlockColors.done()) {
            int done = HologramBlockColors.step(3_000_000L);
            if (done > 0 && this.hue != null && this.kind == HologramLayer.Kind.BLOCK && this.frame % 6 == 0)
                refilter(false);
        }

        renderBackground(g, mx, my, partial);
        double secs = HologramRenderer.animSeconds();

        panel(g, this.px0, this.py0, this.px1 - this.px0, this.py1 - this.py0);
        drawHeader(g, mx, my);
        drawLeft(g, mx, my, secs);
        drawRight(g, mx, my, secs);
        if (this.dropdownOpen)
            drawDropdown(g, mx, my);

        super.render(g, mx, my, partial);

        if (this.dropdownOpen || this.orbiting)
            return;
        // Name, id and mod of the hovered entry are in the side pane, which a tooltip would cover.
        if (this.hovered != null)
            return;
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            Hit hit = this.hits.get(i);
            if (hit.tooltip != null && hit.contains(mx, my)) {
                renderPickerTooltip(g, List.of(Component.literal(hit.tooltip)), mx, my);
                break;
            }
        }
    }

    private void renderPickerTooltip(GuiGraphics g, List<Component> lines, int mx, int my) {
        List<FormattedCharSequence> seqs = new ArrayList<>(lines.size());
        for (Component line : lines)
            seqs.add(line.getVisualOrderText());
        ClientTooltipPositioner positioner = this::positionTooltipAvoidingPreview;
        g.renderTooltip(this.font, seqs, positioner, mx, my);
    }

    /** Keeps picker tooltips from covering the 3D preview box by flipping left of cursor (or snapping clear). */
    private Vector2ic positionTooltipAvoidingPreview(int screenW, int screenH, int mx, int my, int tipW, int tipH) {
        int x = mx + 12;
        int y = my - 12;
        if (x + tipW > screenW - 4)
            x = Math.max(4, mx - 16 - tipW);
        if (y + tipH + 6 > screenH)
            y = screenH - tipH - 6;
        y = Math.max(4, y);

        int fx0 = this.rightX - 5;
        int fy0 = this.searchY - 5;
        int fx1 = this.rightX + this.rightW + 5;
        int fy1 = this.searchY + this.pvH + 5;
        if (!(x < fx1 && x + tipW > fx0 && y < fy1 && y + tipH > fy0))
            return new Vector2i(x, y);

        int leftOfCursor = mx - 16 - tipW;
        if (leftOfCursor >= 4 && leftOfCursor + tipW <= fx0)
            return new Vector2i(leftOfCursor, y);

        int flushLeft = fx0 - tipW;
        if (flushLeft >= 4)
            return new Vector2i(flushLeft, y);

        int clampedX = Mth.clamp(x, 4, Math.max(4, screenW - tipW - 4));
        int belowY = fy1 + 2;
        if (belowY + tipH + 4 <= screenH)
            return new Vector2i(clampedX, belowY);

        int aboveY = fy0 - tipH - 2;
        if (aboveY >= 4)
            return new Vector2i(clampedX, aboveY);

        return new Vector2i(x, y);
    }

    // ---------------------------------------------------------------- header

    private String titleText() {
        if (this.furnitureTab)
            return "Pick furniture";
        if (this.effectTab)
            return "Pick a status effect";
        return switch (this.kind) {
            case ITEM -> "Pick an item";
            case ENTITY -> "Pick a mob";
            case PARTICLE -> "Pick a particle";
            default -> "Pick a block";
        };
    }

    private void drawHeader(GuiGraphics g, int mx, int my) {
        int y = this.py0 + 5;
        int closeW = 16;
        this.closeX = this.px1 - 8 - closeW;
        chip(g, mx, my, this.closeX, y, closeW, 15, "×", "close", false, this::onClose).tooltip = "Cancel and go back (Esc)";

        record Tab(String label, String hit, boolean on, Runnable click, String tip) {
        }
        List<Tab> tabs = new ArrayList<>();
        HologramLayer.Kind[] kinds = {
                HologramLayer.Kind.BLOCK, HologramLayer.Kind.ENTITY, HologramLayer.Kind.PARTICLE, HologramLayer.Kind.ITEM
        };
        String[] names = { "Blocks", "Mobs", "Particles", "Items" };
        String[] keys = { "1", "2", "3", "5" };
        for (int i = 0; i < kinds.length; i++) {
            HologramLayer.Kind k = kinds[i];
            tabs.add(new Tab(names[i], "tab:" + k.name(), !this.effectTab && !this.furnitureTab && this.kind == k, () -> setKind(k),
                    names[i] + " (" + keys[i] + "): " + all(k).size() + " to choose from"));
        }
        tabs.add(new Tab("Effects", "tab:EFFECTS", this.effectTab, this::setEffectTab,
                "Status effects (4): " + (EFFECTS == null ? 0 : EFFECTS.size()) + " to choose from"));
        if (net.neoforged.fml.ModList.get().isLoaded("immersive_furniture")) {
            tabs.add(new Tab("Furniture", "tab:FURNITURE", this.furnitureTab, this::setFurnitureTab,
                    "Immersive Furniture (6): inventory, world and saved pieces"));
        }

        int total = 0;
        for (Tab t : tabs)
            total += this.font.width(t.label()) + 14 + 3;
        int x = this.px0 + 8;
        String title = titleText();
        int titleW = this.font.width(title);
        if (x + titleW + 12 + total <= this.closeX - 25) {
            g.drawString(this.font, title, x, y + 4, TEXT, false);
            x += titleW + 12;
        }
        for (Tab t : tabs) {
            int w = this.font.width(t.label()) + 14;
            chip(g, mx, my, x, y, w, 15, t.label(), t.hit(), t.on(), t.click()).tooltip = t.tip();
            x += w + 3;
        }
        this.tabsRight = x - 3;
    }

    // ---------------------------------------------------------------- left: search, filters, grid

    private void drawLeft(GuiGraphics g, int mx, int my, double secs) {
        int sy = this.searchY;
        g.fill(this.midX, sy, this.midX + this.searchW, sy + 15, WELL);
        outline(g, this.midX, sy, this.searchW, 15,
                this.search != null && this.search.isFocused() ? ACCENT : HologramSimpleTheme.OUTLINE);
        if (!this.searchText.isEmpty() && this.search != null) {
            chip(g, mx, my, this.midX + this.searchW - 15, sy + 1, 13, 13, "×", "search:clear", false, () -> {
                this.search.setValue("");
                setFocused(this.search);
                this.search.setFocused(true);
            }).tooltip = "Clear the search";
        }

        String modLabel = this.modFilter == null ? "All mods" : modName(this.modFilter);
        int modX = this.midX + this.midW - this.modW;
        chip(g, mx, my, modX, sy, this.modW, 15, modLabel + " ▾", "mod", this.modFilter != null, () -> {
            this.dropdownOpen = !this.dropdownOpen;
            this.dropdownScroll = 0;
        }).tooltip = "Only show the entries of one mod";

        // ---- quick filters: collections, then the kind's own (colour and shape, spawn eggs)
        flowStart(this.midX, sy + 19, this.midX + this.midW);
        if (!this.effectTab && !this.furnitureTab) {
            for (Collection c : Collection.values()) {
                int count = switch (c) {
                    case ALL -> all(this.kind).size();
                    case FAVOURITES -> byIds(HologramPickerFavorites.favourites(this.kind)).size();
                    case RECENT -> byIds(HologramPickerFavorites.recent(this.kind)).size();
                    case IN_HOLOGRAM -> this.inHologram.getOrDefault(this.kind, List.of()).size();
                };
                flowChip(g, mx, my, c.label, "col:" + c.name(), this.collection == c, () -> setCollection(c))
                        .tooltip = c.label + ": " + count;
            }
        }
        if (this.kind == HologramLayer.Kind.ENTITY && !this.effectTab) {
            flowChip(g, mx, my, "All mobs", "mobs:all", !this.mobsEggsOnly, () -> {
                if (this.mobsEggsOnly) {
                    this.mobsEggsOnly = false;
                    this.scroll = 0;
                    refilter(false);
                }
            });
            flowChip(g, mx, my, "Spawn eggs", "mobs:eggs", this.mobsEggsOnly, () -> {
                if (!this.mobsEggsOnly) {
                    this.mobsEggsOnly = true;
                    this.scroll = 0;
                    refilter(false);
                }
            }).tooltip = "Only mobs that have a spawn egg";
        }
        if (this.kind == HologramLayer.Kind.BLOCK && !this.effectTab && !this.furnitureTab) {
            flowChip(g, mx, my, "All colours", "hue:all", this.hue == null, () -> setHue(null));
            int swatch = 12;
            for (HologramBlockColors.Hue h : HologramBlockColors.Hue.values()) {
                int x = flowSlot(swatch);
                int y = this.flowY + 1;
                boolean hot = over(mx, my, x, y, swatch, swatch);
                g.fill(x, y, x + swatch, y + swatch, h.swatch);
                outline(g, x - 1, y - 1, swatch + 2, swatch + 2,
                        this.hue == h ? ACCENT : (hot ? hair(0xAA) : 0x44000000));
                if (this.hue == h)
                    outline(g, x - 2, y - 2, swatch + 4, swatch + 4, ACCENT);
                addHit(x, y, swatch, swatch, "hue:" + h.label, () -> setHue(h)).tooltip = "Colour: " + h.label;
            }
            String[] shortShapes = { "Full", "Slab/stair", "Animated", "Light" };
            for (int i = 0; i < SHAPE_LABELS.length; i++) {
                int bit = 1 << i;
                flowChip(g, mx, my, shortShapes[i], "shape:" + bit, (this.shapeMask & bit) != 0,
                        () -> toggleShape(bit)).tooltip = "Shape: " + SHAPE_LABELS[i];
            }
        }
        boolean hasFilters = this.modFilter != null || this.hue != null || this.shapeMask != 0
                || this.mobsEggsOnly || !this.searchText.isEmpty();
        if (hasFilters) {
            flowChip(g, mx, my, "Reset filters", "filters:reset", false, () -> {
                this.modFilter = null;
                this.hue = null;
                this.shapeMask = 0;
                this.mobsEggsOnly = false;
                if (this.search != null)
                    this.search.setValue("");
                this.scroll = 0;
                refilter(false);
            }).tooltip = "Clear the search and every filter";
        }

        // ---- grid
        this.gridX = this.midX;
        this.gridY = flowEnd() + 1;
        int gridBottom = this.py1 - 18;
        this.cols = Math.max(1, (this.midW - 8) / CELL_MIN_W);
        this.cellW = (this.midW - 8) / this.cols;
        this.gridW = this.cols * this.cellW;
        this.gridH = gridBottom - this.gridY;
        this.visRows = Math.max(1, this.gridH / CELL_H);
        this.scroll = Mth.clamp(this.scroll, 0, maxScroll());

        int gridPx = this.visRows * CELL_H;
        g.fill(this.gridX, this.gridY, this.gridX + this.midW, this.gridY + gridPx + 1, WELL);

        int first = this.scroll * this.cols;
        g.enableScissor(this.gridX, this.gridY, this.gridX + this.gridW, this.gridY + gridPx);
        setClip(this.gridX, this.gridY, this.gridX + this.gridW, this.gridY + gridPx);
        for (int i = 0; i < this.cols * this.visRows; i++) {
            int index = first + i;
            if (index >= this.results.size())
                break;
            Entry e = this.results.get(index);
            int tx = this.gridX + (i % this.cols) * this.cellW + 1;
            int ty = this.gridY + (i / this.cols) * CELL_H + 1;
            int tw = this.cellW - 2;
            int th = CELL_H - 2;
            boolean hot = over(mx, my, tx, ty, tw, th) && over(mx, my, this.gridX, this.gridY, this.gridW, gridPx);
            if (hot)
                this.hovered = e;
            drawTile(g, e, tx, ty, tw, th, e == this.selected, hot, secs);
            Hit hit = addHit(tx, ty, tw, th, "tile:" + e.id(), () -> clickTile(e));
            hit.right = () -> toggleFavourite(e);
        }
        g.flush();
        g.disableScissor();
        clearClip();

        if (this.results.isEmpty()) {
            String none = this.collection == Collection.ALL ? "Nothing matches" : "Nothing here yet";
            g.drawString(this.font, none, this.gridX + 8, this.gridY + 8, MUTED, false);
        }

        // scrollbar
        int max = maxScroll();
        int barX = this.gridX + this.gridW + 3;
        g.fill(barX, this.gridY, barX + 3, this.gridY + gridPx, hair(0x22));
        if (max > 0) {
            int total = (this.results.size() + this.cols - 1) / this.cols;
            int thumb = Math.max(14, gridPx * this.visRows / Math.max(1, total));
            int thumbY = this.gridY + (gridPx - thumb) * this.scroll / max;
            g.fill(barX, thumbY, barX + 3, thumbY + thumb, ACCENT);
            int top = this.gridY;
            int travel = Math.max(1, gridPx - thumb);
            Hit bar = addHit(barX - 3, this.gridY, 9, gridPx, "scrollbar", () -> {
            });
            bar.drag = (dx, dy, ddx, ddy) -> this.scroll = Mth.clamp(
                    (int) Math.round((dy - top - thumb / 2.0) / travel * max), 0, max);
        }

        // footer
        String foot = this.results.size() + " results";
        for (String more : new String[]{" · arrows move · Enter pick · Shift+Enter add · F favourite",
                " · Enter pick · Shift+Enter add · F favourite", " · Enter pick · F favourite", " · Enter pick"}) {
            if (this.font.width(foot + more) <= this.midW - 4) {
                foot += more;
                break;
            }
        }
        if (this.kind == HologramLayer.Kind.BLOCK && this.hue != null && !HologramBlockColors.done())
            foot = this.results.size() + " results · colouring "
                    + Math.round(HologramBlockColors.progress() * 100.0F) + "%";
        g.drawString(this.font, this.font.plainSubstrByWidth(foot, this.midW - 4), this.midX + 2, this.py1 - 14, MUTED, false);
    }

    private void clickTile(Entry e) {
        long now = System.currentTimeMillis();
        String key = e.kind() + ":" + e.id();
        boolean twice = key.equals(this.lastClickKey) && now - this.lastClickMs < 350L;
        this.lastClickKey = key;
        this.lastClickMs = now;
        if (this.selected != e)
            select(e);
        if (hasShiftDown())
            apply(true);
        else if (twice)
            pick();
    }

    private void drawTile(GuiGraphics g, Entry e, int x, int y, int w, int h, boolean sel, boolean hot, double secs) {
        g.fill(x, y, x + w, y + h, hot && !sel ? SURFACE_HOT : SURFACE);
        if (sel)
            g.fill(x, y, x + w, y + h, ACCENT_BG);
        outline(g, x, y, w, h, sel ? ACCENT : (hot ? OUTLINE_HOT : hair(0x18)));

        int ix = x + (w - 20) / 2;
        int iy = y + 3;
        switch (e.kind()) {
            case BLOCK, ITEM -> drawStack(g, e.icon(), ix, iy);
            case ENTITY -> {
                if (e.mobEffect() != null) {
                    var holder = BuiltInRegistries.MOB_EFFECT.getHolder(e.mobEffect()).orElse(null);
                    if (holder != null && this.minecraft != null) {
                        var sprite = this.minecraft.getMobEffectTextures().get(holder);
                        g.blit(ix + 1, iy + 1, 0, 18, 18, sprite);
                    }
                } else if (!e.icon().isEmpty()) {
                    drawStack(g, e.icon(), ix, iy);
                } else {
                    int hash = Math.abs(e.ns().hashCode());
                    float hue = (hash % 360) / 360.0F;
                    int badgeRgb = Mth.hsvToRgb(hue, 0.38F, 0.32F);
                    int textRgb = Mth.hsvToRgb(hue, 0.45F, 0.88F);
                    g.fill(ix, iy, ix + 20, iy + 18, 0xCC000000 | badgeRgb);
                    String letters = e.name().length() >= 2 ? e.name().substring(0, 2) : e.name();
                    g.drawString(this.font, letters, ix + (20 - this.font.width(letters)) / 2, iy + 5, 0xFF000000 | textRgb, false);
                }
            }
            case PARTICLE -> HologramPickerPreview.drawParticleIcon(g, e.id(), ix, iy, 20, secs);
            case STRUCTURE, IMAGE, MODEL, FX, CIRCLE, PIXEL, TEXT, LIGHT, LENS, RIPPLE, HAZE, VORTEX, CHROMA, GLITCH, ZOOM, FROST, TINT, KALEIDO, PIXELATE, SHIMMER, CAUSTICS, SCANNER, RAIN, SHIELD, LIGHTNING, VHS, GODRAYS, SONAR, FLARE, MIST, AURORA, STARFIELD, BUBBLE, RIFT, AETHER, ARC, ENCHANT, ORRERY, ORB, HELIX, HYPERCUBE, SLINGRING, SPARKS, SKYBOX -> {
            }
        }

        String[] lines = nameLines(e.name(), (int) ((w - 4) / NAME_SCALE));
        int color = sel || hot ? TEXT : MUTED;
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].isEmpty())
                scaledCentered(g, lines[i], x + w / 2.0F, y + 26 + i * 7, NAME_SCALE, color);
        }

        if (HologramPickerFavorites.isFavourite(e.kind(), e.id())) {
            g.pose().pushPose();
            g.pose().translate(0.0F, 0.0F, 300.0F);
            g.drawString(this.font, "★", x + w - 9, y + 2, GOLD, true);
            g.pose().popPose();
        }
    }

    private String[] nameLines(String name, int maxPx) {
        if (this.nameCache.size() > 4000)
            this.nameCache.clear();
        return this.nameCache.computeIfAbsent(maxPx + "|" + name, k -> wrapName(name, maxPx));
    }

    /** Two lines at most: words wrap greedily, whatever does not fit is cut with "...". */
    private String[] wrapName(String name, int maxPx) {
        List<String> lines = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String word : name.split(" ")) {
            if (word.isEmpty())
                continue;
            String trial = cur.length() == 0 ? word : cur + " " + word;
            if (this.font.width(trial) <= maxPx) {
                cur.setLength(0);
                cur.append(trial);
                continue;
            }
            if (cur.length() > 0) {
                lines.add(cur.toString());
                cur.setLength(0);
            }
            cur.append(word);
        }
        if (cur.length() > 0)
            lines.add(cur.toString());
        String[] out = { "", "" };
        if (lines.isEmpty())
            return out;
        out[0] = ellipsize(lines.get(0), maxPx);
        if (lines.size() > 1)
            out[1] = ellipsize(String.join(" ", lines.subList(1, lines.size())), maxPx);
        return out;
    }

    private String ellipsize(String text, int maxPx) {
        if (this.font.width(text) <= maxPx)
            return text;
        return this.font.plainSubstrByWidth(text, Math.max(0, maxPx - this.font.width("..."))) + "...";
    }

    private void drawStack(GuiGraphics g, ItemStack stack, int x, int y) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0.0F);
        g.pose().scale(1.25F, 1.25F, 1.0F);
        g.renderItem(stack, 0, 0);
        g.pose().popPose();
    }

    private void drawDropdown(GuiGraphics g, int mx, int my) {
        List<String> options = new ArrayList<>();
        options.add(null);
        TreeMap<String, Integer> counts = modCounts(this.kind);
        List<String> namespaces = new ArrayList<>(counts.keySet());
        namespaces.sort(Comparator.comparing(ns -> modName(ns).toLowerCase(Locale.ROOT)));
        options.addAll(namespaces);

        this.popupW = Math.min(190, this.midW);
        this.popupX = this.midX + this.midW - this.popupW;
        this.popupY = this.searchY + 17;
        int rowH = 12;
        int fit = Math.max(3, (this.py1 - this.popupY - 6) / rowH);
        int rows = Math.min(options.size(), fit);
        this.dropdownScroll = Mth.clamp(this.dropdownScroll, 0, Math.max(0, options.size() - rows));
        this.popupH = rows * rowH + 4;

        // Added first so the option rows (added after it) win the click and the backdrop only takes the wheel.
        Hit wheel = addHit(this.popupX, this.popupY, this.popupW, this.popupH, "popup", () -> {
        });
        wheel.wheel = dir -> this.dropdownScroll = Mth.clamp(this.dropdownScroll + dir * 2, 0,
                Math.max(0, options.size() - rows));

        g.pose().pushPose();
        g.pose().translate(0.0F, 0.0F, 400.0F);
        g.fill(this.popupX, this.popupY, this.popupX + this.popupW, this.popupY + this.popupH, WELL);
        outline(g, this.popupX, this.popupY, this.popupW, this.popupH, ACCENT);
        for (int i = 0; i < rows; i++) {
            String ns = options.get(this.dropdownScroll + i);
            int y = this.popupY + 2 + i * rowH;
            boolean hot = over(mx, my, this.popupX + 2, y, this.popupW - 4, rowH);
            boolean on = ns == null ? this.modFilter == null : ns.equals(this.modFilter);
            if (hot || on)
                g.fill(this.popupX + 2, y, this.popupX + this.popupW - 2, y + rowH, on ? ACCENT_BG : SURFACE_HOT);
            String label = ns == null ? "All mods" : modName(ns);
            String count = ns == null ? String.valueOf(all(this.kind).size()) : String.valueOf(counts.get(ns));
            int countW = this.font.width(count);
            g.drawString(this.font, this.font.plainSubstrByWidth(label, this.popupW - countW - 16),
                    this.popupX + 6, y + 2, hot || on ? TEXT : MUTED, false);
            g.drawString(this.font, count, this.popupX + this.popupW - countW - 6, y + 2, FAINT, false);
            addHit(this.popupX + 2, y, this.popupW - 4, rowH, "modopt:" + (ns == null ? "" : ns), () -> setMod(ns));
        }
        g.pose().popPose();
    }

    // ---------------------------------------------------------------- right: preview, pick buttons, variants

    private boolean canReplace() {
        return this.selected != null && this.current != null && this.current.kind() != HologramLayer.Kind.STRUCTURE
                && !(this.current.fixedContent() && this.selected.mobEffect() == null);
    }

    private boolean canAdd() {
        return this.selected != null && this.editorLayerCount < HologramLayer.MAX_LAYERS;
    }

    /** What Enter, a double click and the Pick button do: replace the part being edited, else add a new one. */
    private void pick() {
        apply(!canReplace());
    }

    private void drawRight(GuiGraphics g, int mx, int my, double secs) {
        Entry shown = this.hovered != null ? this.hovered : this.selected;

        int bx = this.rightX;
        int bw = this.rightW;
        int by = this.searchY;
        g.fill(bx, by, bx + bw, by + this.pvH, WELL);
        outline(g, bx, by, bw, this.pvH, HologramSimpleTheme.OUTLINE);

        if (shown == null) {
            g.drawString(this.font, "Nothing selected", bx + 8, by + 8, MUTED, false);
        } else {
            drawPreview(g, shown, bx, by, bw, this.pvH, secs);
        }
        Hit orbit = addHit(bx, by, bw, this.pvH, "preview", () -> this.orbiting = true);
        orbit.drag = (dx, dy, ddx, ddy) -> {
            this.yaw += (float) ddx * 1.2F;
            this.pitch = Mth.clamp(this.pitch + (float) ddy * 0.8F, -10.0F, 70.0F);
        };
        orbit.wheel = dir -> this.previewZoom = Mth.clamp(this.previewZoom * (dir < 0 ? 1.15F : 1.0F / 1.15F), 0.2F, 3.0F);
        orbit.right = () -> this.previewZoom = 1.0F;
        g.pose().pushPose();
        g.pose().translate(0.0F, 0.0F, 300.0F);
        String pvHint = Math.abs(this.previewZoom - 1.0F) > 0.02F
                ? String.format(Locale.ROOT, "drag orbit · scroll zoom (%.1f× · r-click reset)", this.previewZoom)
                : "drag orbit · scroll zoom";
        tiny(g, pvHint, bx + 4, by + this.pvH - 8, FAINT);
        g.pose().popPose();

        int y = by + this.pvH + 4;
        Entry target = this.selected;
        if (shown != null) {
            g.drawString(this.font, this.font.plainSubstrByWidth(shown.name(), bw), bx, y, TEXT, false);
            g.drawString(this.font, this.font.plainSubstrByWidth(shown.id(), bw), bx, y + 10, MUTED, false);
            g.drawString(this.font, this.font.plainSubstrByWidth(modName(shown.ns()), bw), bx, y + 20, FAINT, false);
        }
        y += 32;

        // ---- favourite, Pick, Add as new, Cancel
        boolean fav = target != null && HologramPickerFavorites.isFavourite(target.kind(), target.id());
        int star = 18;
        Hit starHit = chip(g, mx, my, bx, y, star, 15, "★", "btn:fav", fav, () -> toggleFavourite(this.selected));
        starHit.tooltip = "Favourite (F, or right-click a tile)";
        if (fav)
            g.drawString(this.font, "★", bx + (star - this.font.width("★")) / 2, y + 4, GOLD, false);
        starHit.right = starHit.click;

        boolean replace = canReplace();
        boolean add = canAdd();
        int pickX = bx + star + 4;
        int pickW = bw - star - 4;
        if (replace)
            primary(g, mx, my, pickX, y, pickW, 15, "Pick", "btn:replace", true, () -> apply(false),
                    "Use this for the part you are editing (Enter, or double-click)");
        else
            primary(g, mx, my, pickX, y, pickW, 15, "Pick", "btn:add", add, () -> apply(true),
                    "Add this as a new part (Enter, or double-click)");
        y += 18;

        if (replace && add) {
            int half = (bw - 3) / 2;
            chip(g, mx, my, bx, y, half, 15, "Add as new", "btn:add", false, () -> apply(true)).tooltip =
                    "Keep the current part and add this as another (Shift+Enter, or Shift+click)";
            chip(g, mx, my, bx + half + 3, y, bw - half - 3, 15, "Cancel", "btn:cancel", false, this::onClose)
                    .tooltip = "Go back without changing anything (Esc)";
        } else {
            chip(g, mx, my, bx, y, bw, 15, "Cancel", "btn:cancel", false, this::onClose).tooltip =
                    "Go back without changing anything (Esc)";
        }
        y += 19;

        this.regionX = bx;
        this.regionY = y;
        this.regionW = bw;
        this.regionH = Math.max(0, this.py1 - 6 - y);
        if (this.regionH < 12)
            return;

        g.fill(this.regionX, this.regionY - 1, this.regionX + bw, this.regionY, hair(0x33));
        g.enableScissor(this.regionX, this.regionY, this.regionX + this.regionW, this.regionY + this.regionH);
        setClip(this.regionX, this.regionY, this.regionX + this.regionW, this.regionY + this.regionH);
        int end = this.regionY - this.rightScroll;
        // The preview shows the hovered entry, and these settings would be the selected one's.
        if (this.hovered != null && this.hovered != this.selected)
            end = drawHoverNote(g, this.regionX, this.regionY + 3 - this.rightScroll, this.regionW - 6);
        else if (this.selected != null && this.kind == HologramLayer.Kind.BLOCK && this.selected.block() != null)
            end = drawBlockControls(g, mx, my, this.regionX, this.regionY + 3 - this.rightScroll, this.regionW - 6);
        else if (this.selected != null && this.kind == HologramLayer.Kind.ENTITY && this.selected.mobEffect() == null)
            end = drawEntityControls(g, mx, my, this.regionX, this.regionY + 3 - this.rightScroll, this.regionW - 6);
        else if (this.selected != null)
            end = drawNote(g, this.regionX, this.regionY + 3 - this.rightScroll, this.regionW - 6);
        g.flush();
        g.disableScissor();
        clearClip();

        int content = end - (this.regionY - this.rightScroll);
        this.rightMax = Math.max(0, content - this.regionH + 4);
        this.rightScroll = Mth.clamp(this.rightScroll, 0, this.rightMax);
        if (this.rightMax > 0) {
            int barX = this.regionX + this.regionW - 3;
            int thumb = Math.max(12, this.regionH * this.regionH / Math.max(1, content));
            int thumbY = this.regionY + (this.regionH - thumb) * this.rightScroll / this.rightMax;
            g.fill(barX, this.regionY, barX + 3, this.regionY + this.regionH, hair(0x22));
            g.fill(barX, thumbY, barX + 3, thumbY + thumb, ACCENT);
        }
    }

    private int drawHoverNote(GuiGraphics g, int x, int y, int w) {
        for (String line : new String[] { "Click: select it" + (this.kind == HologramLayer.Kind.BLOCK || this.kind == HologramLayer.Kind.ENTITY
                ? " and set it up here" : ""), "Double-click: pick it", "Shift+click: add it as new", "Right-click: favourite" })
            for (FormattedCharSequence part : this.font.split(Component.literal(line), w)) {
                g.drawString(this.font, part, x, y + 1, MUTED, false);
                y += 11;
            }
        return y;
    }

    private static String cleanEntityName(String raw, ResourceLocation key) {
        if (raw != null && !raw.isEmpty() && !raw.startsWith("entity."))
            return raw;
        String path = key.getPath();
        StringBuilder sb = new StringBuilder();
        boolean cap = true;
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c == '_' || c == '/' || c == '-') {
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != ' ')
                    sb.append(' ');
                cap = true;
            } else {
                sb.append(cap ? Character.toUpperCase(c) : c);
                cap = false;
            }
        }
        return sb.length() > 0 ? sb.toString() : path;
    }

    private int drawEntityControls(GuiGraphics g, int mx, int my, int x, int y, int w) {
        if (this.selected == null)
            return y;
        String id = this.selected.id();
        List<String> clips = HologramEntityStates.animations(id);
        if (!clips.isEmpty()) {
            g.drawString(this.font, "ANIMATION", x, y + 1, MUTED, false);
            y += 11;
            String curAnim = this.props.getOrDefault(HologramEntityStates.ANIM_KEY, "");
            String label = "Anim: " + (curAnim.isEmpty() ? "idle" : curAnim.replace('_', ' '));
            Hit h = chip(g, mx, my, x, y, w, 15, label, "eprop:anim", !curAnim.isEmpty(),
                    () -> cyclePickerEntityAnim(clips, hasShiftDown() ? -1 : 1));
            h.right = () -> cyclePickerEntityAnim(clips, -1);
            y += 18;
        }
        List<HologramEntityStates.Prop> eProps = HologramEntityStates.properties(id);
        if (!eProps.isEmpty()) {
            g.drawString(this.font, "STATE", x, y + 1, MUTED, false);
            y += 11;
            // two columns while every "Label: value" fits one, else one per row
            int cw = (w - 4) / 2;
            boolean twoCols = true;
            for (HologramEntityStates.Prop prop : eProps)
                for (String v : prop.values())
                    if (this.font.width(prop.label() + ": " + v.replace('_', ' ')) > cw - 4)
                        twoCols = false;
            int cols = twoCols ? 2 : 1;
            for (int i = 0; i < eProps.size(); i++) {
                HologramEntityStates.Prop prop = eProps.get(i);
                String val = HologramEntityStates.valueOf(this.props, prop);
                boolean mod = !val.equals(prop.defaultValue());
                String text = prop.label() + ": " + val.replace('_', ' ');
                int px = x + (i % cols) * (cw + 4);
                int py = y + (i / cols) * 17;
                int pw = cols == 1 ? w : (i % 2 == 0 ? cw : w - cw - 4);
                Hit h = chip(g, mx, my, px, py, pw, 15, text, "eprop:" + prop.key(), mod,
                        () -> cyclePickerEntityProp(prop, hasShiftDown() ? -1 : 1));
                h.right = () -> cyclePickerEntityProp(prop, -1);
            }
            y += ((eProps.size() + cols - 1) / cols) * 17 + 2;
        }
        if (!this.props.isEmpty()) {
            chip(g, mx, my, x, y, w, 14, "Reset state", "eprop:reset", false, () -> this.props.clear());
            y += 16;
        }
        if (clips.isEmpty() && eProps.isEmpty())
            return drawNote(g, x, y, w);
        return y;
    }

    private void cyclePickerEntityAnim(List<String> clips, int dir) {
        List<String> cycle = new ArrayList<>();
        cycle.add("");
        cycle.addAll(clips);
        String cur = this.props.getOrDefault(HologramEntityStates.ANIM_KEY, "");
        int idx = cycle.indexOf(cur);
        String next = cycle.get(Math.floorMod((idx < 0 ? 0 : idx) + dir, cycle.size()));
        if (next.isEmpty())
            this.props.remove(HologramEntityStates.ANIM_KEY);
        else
            this.props.put(HologramEntityStates.ANIM_KEY, next);
    }

    private void cyclePickerEntityProp(HologramEntityStates.Prop prop, int dir) {
        String cur = HologramEntityStates.valueOf(this.props, prop);
        String next = HologramEntityStates.cycle(prop, cur, dir);
        if (next.equals(prop.defaultValue()))
            this.props.remove(prop.key());
        else
            this.props.put(prop.key(), next);
    }

    private int drawNote(GuiGraphics g, int x, int y, int w) {
        String note = switch (this.kind) {
            case ITEM -> "Items render like in an item frame. Pick swaps the part you are editing, Add as new keeps it.";
            case ENTITY -> "Mobs have no variants. Pick swaps the part you are editing, Add as new keeps it.";
            default -> "Particles have no variants. Pick swaps the part you are editing, Add as new keeps it.";
        };
        for (var line : this.font.split(Component.literal(note), w)) {
            g.drawString(this.font, line, x, y, MUTED, false);
            y += 10;
        }
        return y;
    }

    // ---------------------------------------------------------------- preview

    private void drawPreview(GuiGraphics g, Entry e, int x, int y, int w, int h, double secs) {
        int size = Math.min(w, h) - 6;
        switch (e.kind()) {
            case BLOCK -> {
                if (e.beData() != null && !e.icon().isEmpty()) {
                    drawItem3d(g, e.icon(), x + w / 2.0F, y + h / 2.0F, size * 0.72F * this.previewZoom, this.yaw, this.pitch);
                    break;
                }
                Map<String, String> p = this.hoverNow != null && e == this.selected ? this.hoverNow
                        : (e == this.selected ? this.props : Map.of());
                BlockState state = HologramStates.resolve(e.id(), p);
                if (state != null)
                    drawBlock3d(g, state, e.block(), x + w / 2.0F, y + h / 2.0F, size * 0.58F * this.previewZoom, this.yaw, this.pitch);
            }
            case ITEM -> drawItem3d(g, e.icon(), x + w / 2.0F, y + h / 2.0F, size * 0.72F * this.previewZoom, this.yaw, this.pitch);
            case ENTITY -> {
                if (e.mobEffect() != null) {
                    int fit = Math.round(size * 0.86F);
                    int ex = x + (w - fit) / 2;
                    int ey = y + (h - fit) / 2;
                    HologramPickerPreview.drawEffectEntityIcon(g, "minecraft:armor_stand", e.id(), ex, ey, fit, this.yaw, secs);
                    var holder = BuiltInRegistries.MOB_EFFECT.getHolder(e.mobEffect()).orElse(null);
                    if (holder != null && this.minecraft != null) {
                        var sprite = this.minecraft.getMobEffectTextures().get(holder);
                        g.blit(x + 4, y + 4, 0, 18, 18, sprite);
                    }
                    break;
                }
                // A little inside the box: wide models (squids, dragons) otherwise touch the scissor edge.
                int fit = Math.round(size * 0.86F);
                int ex = x + (w - fit) / 2;
                int ey = y + (h - fit) / 2;
                Map<String, String> p = e == this.selected ? this.props : Map.of();
                if (!HologramPickerPreview.drawEntityIcon(g, e.id(), p, ex, ey, fit, this.yaw, secs, this.previewZoom)
                        && !e.icon().isEmpty()) {
                    g.pose().pushPose();
                    g.pose().translate(x + w / 2.0F - 24, y + h / 2.0F - 24, 0.0F);
                    g.pose().scale(3.0F, 3.0F, 1.0F);
                    g.renderItem(e.icon(), 0, 0);
                    g.pose().popPose();
                }
            }
            case PARTICLE -> {
                int ps = Math.min(size, 80);
                HologramPickerPreview.drawParticleIcon(g, e.id(), x + (w - ps) / 2, y + (h - ps) / 2, ps, secs);
            }
            case STRUCTURE -> {
            }
        }
    }

    /** Draws an item in 3D using {@link ItemDisplayContext#FIXED}, matching how it renders in an item frame. */
    private void drawItem3d(GuiGraphics g, ItemStack stack, float cx, float cy, float size,
                            float yawDeg, float pitchDeg) {
        if (stack.isEmpty())
            return;
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(cx, cy, 120.0F);
        pose.scale(size, -size, size);
        pose.mulPose(new Quaternionf().rotationXYZ((float) Math.toRadians(pitchDeg), (float) Math.toRadians(yawDeg), 0.0F));
        Lighting.setupFor3DItems();
        try {
            Minecraft mc = Minecraft.getInstance();
            mc.getItemRenderer().renderStatic(stack, ItemDisplayContext.FIXED, 0xF000F0,
                    OverlayTexture.NO_OVERLAY, pose, g.bufferSource(), mc.level, 0);
            g.flush();
        } finally {
            Lighting.setupFor3DItems();
            pose.popPose();
        }
    }

    /**
     * Draws a block the way the inventory draws one: a unit cube scaled to {@code size} pixels, tilted and turned,
     * lit from the same direction as GUI items. Blocks with no baked model (chests, signs) fall back to their item.
     */
    private void drawBlock3d(GuiGraphics g, BlockState state, Block block, float cx, float cy, float size,
                             float yawDeg, float pitchDeg) {
        if (state.getRenderShape() != RenderShape.MODEL) {
            float s = size * 1.35F / 16.0F;
            g.pose().pushPose();
            g.pose().translate(cx - 8.0F * s, cy - 8.0F * s, 0.0F);
            g.pose().scale(s, s, 1.0F);
            g.renderItem(new ItemStack(block.asItem()), 0, 0);
            g.pose().popPose();
            return;
        }
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(cx, cy, 120.0F);
        pose.scale(size, -size, size);
        pose.mulPose(new Quaternionf().rotationXYZ((float) Math.toRadians(pitchDeg), (float) Math.toRadians(yawDeg), 0.0F));
        pose.translate(-0.5F, -0.5F, -0.5F);
        Lighting.setupFor3DItems();
        try {
            Minecraft.getInstance().getBlockRenderer().renderSingleBlock(state, pose, g.bufferSource(), 0xF000F0,
                    OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
        } catch (Throwable ignored) {
        }
        g.flush();
        pose.popPose();
    }

    // ---------------------------------------------------------------- block controls

    private int drawBlockControls(GuiGraphics g, int mx, int my, int x, int y, int w) {
        Entry sel = this.selected;
        Block block = sel.block();
        BlockState state = HologramStates.resolve(sel.id(), this.props);
        if (state == null)
            return y;

        // --- family: same material (start of the path), other shapes
        List<Block> material = HologramPickerFamilies.sameMaterial(block, BLOCK_LIST);
        if (!material.isEmpty()) {
            y = section(g, x, y, "Also in this family");
            y = chipsFor(g, mx, my, x, y, w, material, b -> HologramPickerFamilies.tail(b, block), "fam:",
                    this.famPage, 8, () -> this.famPage++);
        }

        // --- per property controls
        List<Property<?>> properties = HologramStates.properties(state);
        if (!properties.isEmpty()) {
            y = section(g, x, y, "Variants");
            for (Property<?> property : properties)
                y = drawProperty(g, mx, my, x, y, w, state, property);
        }

        // --- thumbnails of the first one or two properties
        List<Map<String, String>> variants = variantMaps(properties);
        if (variants.size() > 1) {
            y = section(g, x, y, "All variants");
            int cell = 26;
            int perRow = Math.max(1, w / cell);
            for (int i = 0; i < variants.size(); i++) {
                int cx = x + (i % perRow) * cell;
                int cy = y + (i / perRow) * cell;
                Map<String, String> vp = variants.get(i);
                boolean on = vp.equals(this.props);
                boolean hot = over(mx, my, cx, cy, cell - 2, cell - 2)
                        && over(mx, my, this.clip[0], this.clip[1], this.clip[2] - this.clip[0], this.clip[3] - this.clip[1]);
                if (hot)
                    this.hoverNext = vp;
                if (cy + cell >= this.regionY && cy <= this.regionY + this.regionH) {
                    g.fill(cx, cy, cx + cell - 2, cy + cell - 2, on ? ACCENT_BG : (hot ? SURFACE_HOT : SURFACE));
                    outline(g, cx, cy, cell - 2, cell - 2, on ? ACCENT : hair(0x22));
                    BlockState st = HologramStates.resolve(sel.id(), vp);
                    if (st != null)
                        drawBlock3d(g, st, block, cx + (cell - 2) / 2.0F, cy + (cell - 2) / 2.0F, (cell - 2) * 0.5F, 225.0F, 30.0F);
                }
                addHit(cx, cy, cell - 2, cell - 2, "var:" + i, () -> {
                    this.props.clear();
                    this.props.putAll(vp);
                    normalise();
                });
            }
            y += ((variants.size() + perRow - 1) / perRow) * cell + 2;
        }

        // --- same shape, other material
        List<Block> shape = HologramPickerFamilies.sameShape(block, BLOCK_LIST);
        if (!shape.isEmpty()) {
            y = section(g, x, y, "Swap material, keep shape");
            y = chipsFor(g, mx, my, x, y, w, shape, b -> HologramPickerFamilies.label(b, block), "swap:",
                    this.swapPage, 6, () -> this.swapPage++);
        }
        return y + 4;
    }

    private int section(GuiGraphics g, int x, int y, String title) {
        g.drawString(this.font, title, x, y + 2, TEXT, false);
        return y + 13;
    }

    private int chipsFor(GuiGraphics g, int mx, int my, int x, int y, int w, List<Block> blocks,
                         java.util.function.Function<Block, String> label, String prefix, int page, int pageSize,
                         Runnable more) {
        int pages = (blocks.size() + pageSize - 1) / pageSize;
        int from = (page % Math.max(1, pages)) * pageSize;
        List<Chip> chips = new ArrayList<>();
        for (int i = from; i < Math.min(blocks.size(), from + pageSize); i++) {
            Block b = blocks.get(i);
            Entry entry = entryOf(HologramLayer.Kind.BLOCK, BuiltInRegistries.BLOCK.getKey(b).toString());
            if (entry == null)
                continue;
            chips.add(new Chip(label.apply(b).replace('_', ' '), prefix + entry.id(), false, () -> swapBlock(entry)));
        }
        if (pages > 1)
            chips.add(new Chip("+" + (blocks.size() - pageSize) + " more", prefix + "more", false, more));
        return flow(g, mx, my, x, y, w, chips);
    }

    private int flow(GuiGraphics g, int mx, int my, int x, int y, int w, List<Chip> chips) {
        int cx = x;
        int cy = y;
        for (Chip c : chips) {
            int cw = Math.min(w, this.font.width(c.label()) + 8);
            if (cx != x && cx + cw > x + w) {
                cx = x;
                cy += 15;
            }
            if (cy + 13 >= this.regionY && cy <= this.regionY + this.regionH)
                chip(g, mx, my, cx, cy, cw, 13, c.label(), c.hit(), c.on(), c.click());
            cx += cw + 3;
        }
        return cy + 17;
    }

    private int drawProperty(GuiGraphics g, int mx, int my, int x, int y, int w, BlockState state, Property<?> property) {
        String name = property.getName();
        String now = HologramStates.valueOf(state, property);
        List<String> values = values(property);

        g.drawString(this.font, name, x, y, MUTED, false);
        y += 10;

        if (property instanceof IntegerProperty && values.size() > 2) {
            int n = values.size();
            int sx = x;
            int sw = w - 2;
            g.fill(sx, y, sx + sw, y + 11, WELL);
            outline(g, sx, y, sw, 11, HologramSimpleTheme.OUTLINE);
            int idx = Math.max(0, values.indexOf(now));
            int fill = (int) Math.round((sw - 2) * (n <= 1 ? 1.0 : idx / (double) (n - 1)));
            g.fill(sx + 1, y + 1, sx + 1 + Math.max(1, fill), y + 10, HologramSimpleTheme.ACCENT_FILL);
            String label = now;
            g.drawString(this.font, label, sx + sw / 2 - this.font.width(label) / 2, y + 2, TEXT, false);
            Hit hit = addHit(sx, y, sw, 11, "prop:" + name, () -> {
            });
            hit.drag = (dx, dy, ddx, ddy) -> {
                double f = Mth.clamp((dx - sx) / (double) sw, 0.0, 1.0);
                setProp(name, values.get((int) Math.round(f * (n - 1))));
            };
            hit.wheel = dir -> setProp(name, values.get(Mth.clamp(values.indexOf(now) + dir, 0, n - 1)));
            return y + 15;
        }

        if (values.size() > 6 && !(property instanceof DirectionProperty)) {
            int arrow = 16;
            int vw = w - arrow * 2 - 6;
            chip(g, mx, my, x, y, arrow, 13, "<", "prop:" + name + ":prev", false,
                    () -> setProp(name, HologramStates.cycle(property, now, -1)));
            Hit mid = chip(g, mx, my, x + arrow + 3, y, vw, 13, now, "prop:" + name, false, () -> setProp(name,
                    HologramStates.cycle(property, now, 1)));
            mid.wheel = dir -> setProp(name, HologramStates.cycle(property, now, dir));
            chip(g, mx, my, x + arrow + vw + 6, y, arrow, 13, ">", "prop:" + name + ":next", false,
                    () -> setProp(name, HologramStates.cycle(property, now, 1)));
            return y + 17;
        }

        List<Chip> chips = new ArrayList<>();
        boolean bool = property instanceof BooleanProperty;
        boolean direction = property instanceof DirectionProperty;
        for (String value : values) {
            String label = bool ? ("true".equals(value) ? "On" : "Off") : (direction ? compass(value) : value);
            chips.add(new Chip(label, "prop:" + name + "=" + value, value.equals(now), () -> setProp(name, value)));
        }
        return flow(g, mx, my, x, y, w, chips);
    }

    private static String compass(String direction) {
        return switch (direction) {
            case "north" -> "N";
            case "east" -> "E";
            case "south" -> "S";
            case "west" -> "W";
            case "up" -> "Up";
            case "down" -> "Down";
            default -> direction;
        };
    }

    /** Every state of the first one or two properties (at most 16), other properties kept as chosen. */
    private List<Map<String, String>> variantMaps(List<Property<?>> properties) {
        List<Map<String, String>> out = new ArrayList<>();
        if (properties.isEmpty())
            return out;
        Property<?> p0 = properties.get(0);
        List<String> v0 = values(p0);
        Property<?> p1 = properties.size() > 1 ? properties.get(1) : null;
        List<String> v1 = p1 == null ? List.of() : values(p1);
        boolean both = p1 != null && v0.size() * v1.size() <= 16 && v1.size() > 1;
        if (both) {
            for (String a : v0) {
                for (String b : v1)
                    out.add(merged(Map.of(p0.getName(), a, p1.getName(), b)));
            }
        } else {
            for (int i = 0; i < Math.min(16, v0.size()); i++)
                out.add(merged(Map.of(p0.getName(), v0.get(i))));
        }
        return out;
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static String valueName(Property property, Object value) {
        return property.getName((Comparable) value);
    }

    private static List<String> values(Property<?> property) {
        List<String> out = new ArrayList<>();
        for (Object value : property.getPossibleValues())
            out.add(valueName(property, value));
        return out;
    }

    // ================================================================ dev-check hooks

    public boolean devClick(String label) {
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            Hit hit = this.hits.get(i);
            if (hit.label.equals(label)) {
                hit.click.run();
                return true;
            }
        }
        return false;
    }

    public boolean devRightClick(String label) {
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            Hit hit = this.hits.get(i);
            if (hit.label.equals(label) && hit.right != null) {
                hit.right.run();
                return true;
            }
        }
        return false;
    }

    public boolean devHasHit(String label) {
        for (Hit hit : this.hits) {
            if (hit.label.equals(label))
                return true;
        }
        return false;
    }

    public List<String> devLabels(String prefix) {
        List<String> out = new ArrayList<>();
        for (Hit hit : this.hits) {
            if (hit.label.startsWith(prefix))
                out.add(hit.label);
        }
        return out;
    }

    public void devSetSearch(String text) {
        if (this.search != null)
            this.search.setValue(text);
    }

    public boolean devKey(int keyCode) {
        return keyPressed(keyCode, 0, 0);
    }

    public int devResultCount() {
        return this.results.size();
    }

    public List<String> devResultIds(int max) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < Math.min(max, this.results.size()); i++)
            out.add(this.results.get(i).id());
        return out;
    }

    /** Display names of the first {@code max} results, in the order the grid shows them. */
    public List<String> devResultNames(int max) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < Math.min(max, this.results.size()); i++)
            out.add(this.results.get(i).name());
        return out;
    }

    /** Block names that appear more than once inside one mod, as "mod|name" (empty once disambiguated). */
    public static List<String> devDuplicateBlockNames() {
        ensureData();
        Map<String, Integer> seen = new HashMap<>();
        for (Entry e : BLOCKS)
            seen.merge(e.ns() + "|" + e.lower(), 1, Integer::sum);
        List<String> out = new ArrayList<>();
        seen.forEach((name, count) -> {
            if (count > 1)
                out.add(name);
        });
        return out;
    }

    public static String devNameOf(String blockId) {
        ensureData();
        Entry e = entryOf(HologramLayer.Kind.BLOCK, blockId);
        return e == null ? "" : e.name();
    }

    public String devSelectedId() {
        return this.selected == null ? "" : this.selected.id();
    }

    public Map<String, String> devProps() {
        return new LinkedHashMap<>(this.props);
    }

    public String devKind() {
        return this.kind.name();
    }

    public void devApply(boolean asNew) {
        apply(asNew);
    }

    public int devRightMax() {
        return this.rightMax;
    }

    public void devScrollRight(int amount) {
        this.rightScroll = Mth.clamp(this.rightScroll + amount, 0, this.rightMax);
    }

    public int devColourPercent() {
        return Math.round(HologramBlockColors.progress() * 100.0F);
    }

    public boolean devColourDone() {
        return HologramBlockColors.done();
    }

    public int devGridCols() {
        return this.cols;
    }

    public int devFreeWidth() {
        return this.midW;
    }

    public int devRegionHeight() {
        return this.regionH;
    }

    public String devCurrentTitle() {
        return titleText();
    }

    /** The label of the main button ("Pick"), and which hit it answers to (btn:replace or btn:add). */
    public boolean devCanReplace() {
        return canReplace();
    }

    public void devPick() {
        pick();
    }

    /**
     * What the last frame drew wrong: the panel leaving the screen, a control that is not inside the panel or runs
     * under another, and chip text cut off. Controls inside a scrolling region (the grid, the variants) may be
     * partly hidden by design and are not checked.
     */
    public List<String> devLayoutProblems() {
        List<String> out = new ArrayList<>();
        if (this.px0 < 0 || this.py0 < 0 || this.px1 > this.width || this.py1 > this.height)
            out.add("panel leaves the screen: " + this.px0 + "," + this.py0 + " - " + this.px1 + "," + this.py1
                    + " of " + this.width + "x" + this.height);
        for (Hit hit : this.hits) {
            if (hit.cx1 < 90000 || hit.label.equals("popup") || hit.label.startsWith("modopt:"))
                continue;
            if (hit.x < this.px0 || hit.y < this.py0 || hit.x + hit.w > this.px1 || hit.y + hit.h > this.py1)
                out.add(hit.label + " leaves the panel");
        }
        if (this.tabsRight > this.closeX - 21)
            out.add("tabs run into the close button: " + this.tabsRight + " > " + this.closeX);
        if (this.cols < 2)
            out.add("grid has one column");
        for (String cut : this.cutText)
            out.add("cut text " + cut);
        return out;
    }

    /** Where the first tile sits, for a check that has to hover it. */
    public int[] devTileRect(String id) {
        for (Hit hit : this.hits) {
            if (hit.label.equals("tile:" + id))
                return new int[] { hit.x, hit.y, hit.w, hit.h };
        }
        return null;
    }

    public String devSearchText() {
        return this.searchText;
    }

    public boolean devDropdownOpen() {
        return this.dropdownOpen;
    }

    public Set<String> devModOptions() {
        return new LinkedHashSet<>(modCounts(this.kind).keySet());
    }

    public Set<String> devHueOf(String blockId) {
        Entry e = entryOf(HologramLayer.Kind.BLOCK, blockId);
        Set<String> out = new HashSet<>();
        if (e != null && e.block() != null) {
            var h = HologramBlockColors.hueOf(e.block());
            if (h != null)
                out.add(h.label);
        }
        return out;
    }

    /** Presses a slider/drag control at {@code fraction} (0..1) of its width. */
    public boolean devDrag(String label, double fraction) {
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            Hit hit = this.hits.get(i);
            if (hit.label.equals(label) && hit.drag != null) {
                hit.drag.drag(hit.x + fraction * hit.w, hit.y + hit.h / 2.0, 0.0, 0.0);
                return true;
            }
        }
        return false;
    }

    public static java.nio.file.Path devStoreFile() {
        return HologramPickerFavorites.file();
    }

    /** Drops the in-memory favourites so the next read comes from the file. */
    public static void devForgetStore() {
        HologramPickerFavorites.forgetMemory();
    }

    public static boolean devIsFavourite(HologramLayer.Kind kind, String id) {
        return HologramPickerFavorites.isFavourite(kind, id);
    }

    public void devSelect(String id) {
        Entry e = entryOf(this.kind, id);
        if (e != null) {
            select(e);
            ensureVisible(this.results.indexOf(e));
        }
    }
}
