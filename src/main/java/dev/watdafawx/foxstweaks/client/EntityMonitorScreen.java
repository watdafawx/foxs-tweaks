package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.lwjgl.glfw.GLFW;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.watdafawx.foxstweaks.entitymon.EntityMonitorNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Tick Monitor: general server tick profiler covering Overview (tick budget stacked bar, MSPT avg/max, TPS,
 * per-dimension breakdown), Entities (by type or chunk, with Find, Tp, inline Kill, and Kill-all confirm modal),
 * Block Entities (by type or chunk, with Find and Tp), and combined Chunks.
 *
 * <p>Rows default to <b>Freeze</b> mode: values smooth and update in place without reordering rows until the user
 * clicks <b>Re-sort</b> or switches to <b>Live</b>. Stale rows remain greyed in place; newly appearing rows append to
 * the bottom with a {@code +new} marker. Rows never move while an inline or modal confirm is open, and routine 1 Hz
 * snapshots never rebuild widgets so scroll position, fold state, search focus, and hover stay steady.
 */
public class EntityMonitorScreen extends Screen {
    public static final int TAB_OVERVIEW = 0;
    public static final int TAB_ENTITIES = 1;
    public static final int TAB_BE = 2;
    public static final int TAB_CHUNKS = 3;

    public static final int VIEW_TYPES = 0;
    public static final int VIEW_PLACES = 1;

    private static final int ROW = 20;
    private static final int GROUP_ROW = 14;
    private static final long INLINE_CONFIRM_MS = 4500L;
    private static final double SMOOTH_ALPHA = 0.35;

    // Phase bar colors (shared by Overview bar & legend)
    private static final int COL_ENTITIES = 0xFFE86A58;
    private static final int COL_BE = 0xFFE8B848;
    private static final int COL_RANDOM = 0xFF58C878;
    private static final int COL_SCHEDULED = 0xFF58A8E8;
    private static final int COL_CHUNKS = 0xFFA878E8;
    private static final int COL_OTHER = 0xFF7A8494;

    private static int lastTab = TAB_ENTITIES;
    private static int lastView = VIEW_TYPES;
    /** "" = every dimension. */
    private static String lastDim = "";
    private static boolean keepNamed = true;
    /** Default true: rows keep their order across scans; numbers update in place until Re-sort or Live. */
    private static boolean freezeOrder = true;
    /** Folded dimension headers, "tab:view:dim"; kept while the game runs. */
    private static final Set<String> folded = new HashSet<>();

    private final Screen parent;
    private JsonObject snap;
    private long lastAppliedSeq = -1L;
    private boolean permitted = true;
    private boolean enabled = true;
    private int level = 2;
    private boolean waiting;
    private String status = "";
    private boolean statusOk = true;
    private String query = "";
    private int scroll;
    private int overviewScroll;
    private int ticks;

    // Inline row Kill confirm (fixed button width so layout never shifts)
    private String confirmRowKey = "";
    private long confirmStartMs;
    private long confirmUntilMs;

    // Top-bar Kill-all confirm modal popup
    private boolean killAllPopupOpen;
    private List<Row> killAllTargets = List.of();
    private int killAllTotalEst;
    private List<String> killAllTypeSummary = List.of();
    private int popX, popY, popW, popH;
    private int popCancelX, popCancelY, popCancelW, popCancelH;
    private int popConfirmX, popConfirmY, popConfirmW, popConfirmH;

    // Stable ordering + EMA smoothing state per (tab:view:dim)
    private static final class RowData {
        final String key;
        final String dim;
        JsonObject raw;
        double smoothMs;
        double rawMs;
        int count;
        boolean stale;
        boolean isNew;

        RowData(String key, String dim, JsonObject raw, double ms, int count, boolean isNew) {
            this.key = key;
            this.dim = dim;
            this.raw = raw;
            this.smoothMs = ms;
            this.rawMs = ms;
            this.count = count;
            this.isNew = isNew;
        }
    }

    private final Map<String, List<String>> pinnedOrder = new HashMap<>();
    private final Map<String, RowData> rowCache = new HashMap<>();

    private record Row(String key, String dim, JsonObject o, double smoothMs, int count, boolean stale, boolean isNew) {
    }

    private record Entry(String key, String title, String right, Row row) {
        boolean header() {
            return row == null;
        }
    }

    private record Placed(Entry entry, int y, int h) {
    }

    private record TabBox(int id, String label, int x, int y, int w, int h) {
        boolean hit(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private record DimChip(String dimId, String label, String msText, double ms, int accent, int x, int y, int w, int h, JsonObject dimObj) {
        boolean hit(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final List<Entry> entries = new ArrayList<>();
    private final List<Row> shown = new ArrayList<>();
    private final List<TabBox> topTabs = new ArrayList<>();
    private final List<DimChip> dimChips = new ArrayList<>();
    private int dimScrollOffset;
    private boolean dimCanLeft, dimCanRight;
    private int dimLeftX, dimRightX, dimBarY;

    // Clear highlight pill rect in top bar (custom drawn to avoid widget rebuilds)
    private int clearX, clearY, clearW, clearH;

    private int px, pw, top, toolbarY, dimY, summaryY, contentBottom, listTop;
    private EditBox searchBox;
    private Button viewBtn, freezeBtn, resortBtn, keepBtn, killAllBtn;
    private int killAllW;

    public EntityMonitorScreen(Screen parent) {
        this(parent, -1);
    }

    public EntityMonitorScreen(Screen parent, int initialTab) {
        super(Component.literal("Tick Monitor"));
        this.parent = parent;
        if (initialTab >= TAB_OVERVIEW && initialTab <= TAB_CHUNKS)
            lastTab = initialTab;
        settingsOpen = false;
    }

    public static void open(Screen parent) {
        Minecraft.getInstance().setScreen(new EntityMonitorScreen(parent, -1));
    }

    public static void open(Screen parent, int tab) {
        Minecraft.getInstance().setScreen(new EntityMonitorScreen(parent, tab));
    }

    /** Network entry point (client thread). */
    public static void receive(String json) {
        JsonObject obj = JsonParser.parseString(json).getAsJsonObject();

        // Always apply highlight even if the screen just closed (e.g. Tp + highlight).
        if (obj.has("highlight") && obj.get("highlight").isJsonObject())
            TickMonitorHighlight.apply(obj.getAsJsonObject("highlight"));

        if (Minecraft.getInstance().screen instanceof EntityMonitorScreen screen)
            screen.accept(obj);
    }

    public static boolean serverHasIt() {
        var conn = Minecraft.getInstance().getConnection();
        return conn != null && conn.hasChannel(EntityMonitorNetwork.Request.TYPE);
    }

    // ---- networking ----

    private void send(int action, JsonObject body) {
        if (!serverHasIt()) {
            setStatus("The server does not have Fox's Tweaks (or an older version).", false);
            return;
        }

        PacketDistributor.sendToServer(new EntityMonitorNetwork.Request(action, body.toString()));
    }

    private void accept(JsonObject json) {
        boolean prevEnabled = enabled;
        boolean prevPermitted = permitted;
        waiting = false;
        enabled = !json.has("enabled") || json.get("enabled").getAsBoolean();
        permitted = !json.has("permitted") || json.get("permitted").getAsBoolean();
        level = intOr(json, "level", 2);

        if (!enabled) {
            snap = null;
            setStatus("The Tick Monitor is turned off on this server.", false);
        } else if (!permitted) {
            snap = null;
            setStatus("Needs permission level " + level + " (op).", false);
        } else {
            if (json.has("snapshot") && json.get("snapshot").isJsonObject()) {
                JsonObject s = json.getAsJsonObject("snapshot");
                snap = s;
                long seq = s.has("seq") ? s.get("seq").getAsLong() : (lastAppliedSeq + 1);

                if (seq != lastAppliedSeq) {
                    lastAppliedSeq = seq;
                    ingestSnapshot(s, false);
                }
            }

            if (json.has("message"))
                setStatus(str(json, "message", ""), !json.has("error"));
            else if (status.startsWith("Measuring"))
                setStatus("", true);

            if (json.has("teleported") && json.get("teleported").getAsBoolean()) {
                onClose();
                return;
            }
        }

        refilter();
        layoutDimChips();

        // Only rebuild widgets if permission/enabled flipped; never rebuild on routine scans so focus/scroll/hover never jump!
        if (prevEnabled != enabled || prevPermitted != permitted)
            rebuildWidgets();
    }

    @Override
    public void tick() {
        super.tick();

        if (!confirmRowKey.isEmpty() && System.currentTimeMillis() >= confirmUntilMs)
            confirmRowKey = "";

        if (ticks++ % 20 == 0) {
            send(EntityMonitorNetwork.SNAPSHOT, new JsonObject());

            if (snap == null && status.isEmpty())
                setStatus("Measuring... the first numbers take about 2 seconds.", true);
        }
    }

    // ---- snapshot ingestion & stable ordering ----

    private boolean isConfirmOpen() {
        if (killAllPopupOpen)
            return true;

        return !confirmRowKey.isEmpty() && System.currentTimeMillis() < confirmUntilMs;
    }

    private void ingestSnapshot(JsonObject s, boolean forceResort) {
        if (s == null || !s.has("dims"))
            return;

        boolean lockOrder = !forceResort && (freezeOrder || isConfirmOpen());

        if (forceResort) {
            pinnedOrder.clear();
            rowCache.values().removeIf(r -> r.stale);
            for (RowData r : rowCache.values())
                r.isNew = false;
        }

        for (JsonElement de : s.getAsJsonArray("dims")) {
            JsonObject d = de.getAsJsonObject();
            String dim = str(d, "dim", "");
            ingestGroup(TAB_ENTITIES, VIEW_TYPES, dim, arrayOf(d, "types"), lockOrder);
            ingestGroup(TAB_ENTITIES, VIEW_PLACES, dim, arrayOf(d, "chunks"), lockOrder);
            ingestGroup(TAB_BE, VIEW_TYPES, dim, arrayOf(d, "beTypes"), lockOrder);
            ingestGroup(TAB_BE, VIEW_PLACES, dim, arrayOf(d, "beChunks"), lockOrder);
            ingestGroup(TAB_CHUNKS, VIEW_PLACES, dim, arrayOf(d, "allChunks"), lockOrder);
        }
    }

    private void ingestGroup(int tab, int view, String dim, JsonArray arr, boolean lockOrder) {
        String gk = groupKey(tab, view, dim);
        Map<String, JsonObject> fresh = new LinkedHashMap<>();

        for (JsonElement el : arr) {
            JsonObject o = el.getAsJsonObject();
            String rk = rowKey(tab, view, dim, o);
            fresh.put(rk, o);
        }

        List<String> existing = pinnedOrder.get(gk);

        if (existing == null || existing.isEmpty() || !lockOrder) {
            // Fresh sort by smoothed (or raw) ms descending, tie-broken deterministically by key.
            List<RowData> sorted = new ArrayList<>(fresh.size());

            for (var e : fresh.entrySet()) {
                String rk = e.getKey();
                JsonObject o = e.getValue();
                double rawMs = dblOr(o, "ms", 0.0);
                int count = intOr(o, "count", 0);
                RowData prev = rowCache.get(rk);

                if (prev == null) {
                    prev = new RowData(rk, dim, o, rawMs, count, false);
                    rowCache.put(rk, prev);
                } else {
                    prev.raw = o;
                    prev.rawMs = rawMs;
                    prev.smoothMs = prev.stale ? rawMs : prev.smoothMs * (1.0 - SMOOTH_ALPHA) + rawMs * SMOOTH_ALPHA;
                    prev.count = count;
                    prev.stale = false;
                    prev.isNew = false;
                }

                sorted.add(prev);
            }

            sorted.sort(Comparator.comparingDouble((RowData r) -> r.smoothMs).reversed().thenComparing(r -> r.key));
            List<String> keys = new ArrayList<>(sorted.size());

            for (RowData r : sorted)
                keys.add(r.key);

            pinnedOrder.put(gk, keys);
            return;
        }

        // Frozen order: keep existing keys at exact indices, update values in place, grey out missing, append new at bottom.
        Set<String> seen = new HashSet<>(existing.size() * 2);

        for (String rk : existing) {
            seen.add(rk);
            JsonObject o = fresh.get(rk);
            RowData rd = rowCache.get(rk);

            if (o != null) {
                double rawMs = dblOr(o, "ms", 0.0);
                int count = intOr(o, "count", 0);

                if (rd == null) {
                    rd = new RowData(rk, dim, o, rawMs, count, false);
                    rowCache.put(rk, rd);
                } else {
                    rd.raw = o;
                    rd.rawMs = rawMs;
                    rd.smoothMs = rd.stale ? rawMs : rd.smoothMs * (1.0 - SMOOTH_ALPHA) + rawMs * SMOOTH_ALPHA;
                    rd.count = count;
                    rd.stale = false;
                }
            } else if (rd != null) {
                rd.stale = true;
                rd.rawMs = 0.0;
                rd.count = 0;
            }
        }

        // Append newly arrived rows at the bottom (sorted among themselves by ms desc) with +new marker.
        List<Map.Entry<String, JsonObject>> added = new ArrayList<>();

        for (var e : fresh.entrySet()) {
            if (!seen.contains(e.getKey()))
                added.add(e);
        }

        added.sort(Comparator.comparingDouble((Map.Entry<String, JsonObject> e) -> dblOr(e.getValue(), "ms", 0.0)).reversed()
                .thenComparing(Map.Entry::getKey));

        for (var e : added) {
            String rk = e.getKey();
            JsonObject o = e.getValue();
            double rawMs = dblOr(o, "ms", 0.0);
            int count = intOr(o, "count", 0);
            RowData rd = new RowData(rk, dim, o, rawMs, count, true);
            rowCache.put(rk, rd);
            existing.add(rk);
        }
    }

    private void resortNow() {
        confirmRowKey = "";
        killAllPopupOpen = false;
        if (snap != null)
            ingestSnapshot(snap, true);
        refilter();
        layoutDimChips();
        send(EntityMonitorNetwork.SNAPSHOT, new JsonObject());
        setStatus("Re-sorted by latest tick cost.", true);
    }

    private static String groupKey(int tab, int view, String dim) {
        return tab + ":" + view + ":" + dim;
    }

    private static String rowKey(int tab, int view, String dim, JsonObject o) {
        if (tab == TAB_ENTITIES)
            return view == VIEW_TYPES
                    ? dim + "|et|" + str(o, "type", "")
                    : dim + "|ec|" + intOr(o, "cx", 0) + "," + intOr(o, "cz", 0);

        if (tab == TAB_BE)
            return view == VIEW_TYPES
                    ? dim + "|bt|" + str(o, "type", "")
                    : dim + "|bc|" + intOr(o, "cx", 0) + "," + intOr(o, "cz", 0);

        return dim + "|ac|" + intOr(o, "cx", 0) + "," + intOr(o, "cz", 0);
    }

    // ---- model helpers ----

    private JsonArray dims() {
        return snap != null && snap.has("dims") ? snap.getAsJsonArray("dims") : new JsonArray();
    }

    private double mspt() {
        return snap == null ? 0.0 : dblOr(snap, "mspt", 0.0);
    }

    private double msptMax() {
        return snap == null ? 0.0 : dblOr(snap, "msptMax", mspt());
    }

    private double tps() {
        return snap == null ? 20.0 : dblOr(snap, "tps", 20.0);
    }

    private int activeView() {
        return lastTab == TAB_CHUNKS ? VIEW_PLACES : lastView;
    }

    private static String dimName(String id) {
        return switch (id) {
            case "minecraft:overworld" -> "Overworld";
            case "minecraft:the_nether" -> "The Nether";
            case "minecraft:the_end" -> "The End";
            default -> {
                String ns = DataWorkbenchNames.namespace(id);
                String name = DataWorkbenchNames.words(DataWorkbenchNames.path(id));
                yield ns.equals("minecraft") ? name : name + " (" + DataWorkbenchNames.mod(ns) + ")";
            }
        };
    }

    private static String dimShortName(String id) {
        return switch (id) {
            case "" -> "All";
            case "minecraft:overworld" -> "Overworld";
            case "minecraft:the_nether" -> "Nether";
            case "minecraft:the_end" -> "End";
            default -> DataWorkbenchNames.words(DataWorkbenchNames.path(id));
        };
    }

    private static int dimAccent(String id) {
        return switch (id) {
            case "" -> 0x7FB8FF;
            case "minecraft:overworld" -> 0x55CC66;
            case "minecraft:the_nether" -> 0xE85848;
            case "minecraft:the_end" -> 0xB878F0;
            default -> {
                int h = Math.abs(id.hashCode());
                float hue = (h % 360) / 360.0f;
                yield java.awt.Color.HSBtoRGB(hue, 0.58f, 0.90f) & 0xFFFFFF;
            }
        };
    }

    private static String entityName(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl == null ? id : BuiltInRegistries.ENTITY_TYPE.getOptional(rl).map(t -> t.getDescription().getString())
                .orElseGet(() -> DataWorkbenchNames.words(rl.getPath()));
    }

    private static String beName(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);

        if (rl == null)
            return id;

        BlockEntityType<?> bet = BuiltInRegistries.BLOCK_ENTITY_TYPE.getOptional(rl).orElse(null);

        if (bet != null) {
            for (Block b : bet.getValidBlocks())
                return b.getName().getString();
        }

        return DataWorkbenchNames.words(rl.getPath());
    }

    private static final Map<String, ItemStack> ENTITY_ICONS = new HashMap<>();
    private static final Map<String, ItemStack> BE_ICONS = new HashMap<>();

    private static ItemStack iconForEntity(String id) {
        return ENTITY_ICONS.computeIfAbsent(id, k -> {
            ResourceLocation rl = ResourceLocation.tryParse(k);
            EntityType<?> type = rl == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(rl).orElse(null);

            if (type == null)
                return new ItemStack(Items.BARRIER);

            if (type == EntityType.ITEM)
                return new ItemStack(Items.ITEM_FRAME);

            if (type == EntityType.EXPERIENCE_ORB)
                return new ItemStack(Items.EXPERIENCE_BOTTLE);

            if (type == EntityType.ARROW)
                return new ItemStack(Items.ARROW);

            SpawnEggItem egg = SpawnEggItem.byId(type);
            Item item = egg != null ? egg : Items.PAPER;
            return new ItemStack(item);
        });
    }

    private static ItemStack iconForBe(String id) {
        return BE_ICONS.computeIfAbsent(id, k -> {
            ResourceLocation rl = ResourceLocation.tryParse(k);
            BlockEntityType<?> bet = rl == null ? null : BuiltInRegistries.BLOCK_ENTITY_TYPE.getOptional(rl).orElse(null);

            if (bet != null) {
                for (Block b : bet.getValidBlocks()) {
                    Item item = b.asItem();

                    if (item != Items.AIR)
                        return new ItemStack(item);
                }
            }

            return new ItemStack(Items.FURNACE);
        });
    }

    /** One unspawned client-side copy per living type, for drawing its model; null = no model, use the spawn egg. */
    private final Map<String, LivingEntity> models = new HashMap<>();
    private final Set<String> noModel = new HashSet<>();

    private LivingEntity model(String id) {
        if (noModel.contains(id))
            return null;

        LivingEntity m = models.get(id);

        if (m != null)
            return m;

        ResourceLocation rl = ResourceLocation.tryParse(id);
        EntityType<?> type = rl == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(rl).orElse(null);

        try {
            if (type != null && minecraft != null && minecraft.level != null && type.create(minecraft.level) instanceof LivingEntity living) {
                models.put(id, living);
                return living;
            }
        } catch (RuntimeException e) {
            // A modded type that cannot be built outside the world: fall back to its icon.
        }

        noModel.add(id);
        return null;
    }

    private void drawEntityIcon(GuiGraphics g, String id, int x, int y) {
        LivingEntity m = model(id);

        if (m != null) {
            try {
                float size = Math.max(m.getBbHeight(), m.getBbWidth());
                int scale = Math.max(1, (int) (14 / Math.max(0.25f, size)));
                g.enableScissor(x, y, x + 16, y + 16);
                InventoryScreen.renderEntityInInventoryFollowsAngle(g, x, y, x + 16, y + 16, scale, 0.0625F, 0.0F, 0.0F, m);
                g.disableScissor();
                return;
            } catch (RuntimeException e) {
                g.disableScissor();
                models.remove(id);
                noModel.add(id);
            }
        }

        g.renderItem(iconForEntity(id), x, y);
    }

    private boolean matches(String haystack) {
        if (query.isBlank())
            return true;

        String low = haystack.toLowerCase(Locale.ROOT);

        for (String w : query.toLowerCase(Locale.ROOT).trim().split("\\s+"))
            if (!w.isEmpty() && !low.contains(w))
                return false;

        return true;
    }

    private static String where(JsonObject c) {
        return "x " + (intOr(c, "cx", 0) * 16 + 8) + ", z " + (intOr(c, "cz", 0) * 16 + 8);
    }

    private static String topNames(JsonObject c, int tab) {
        List<String> parts = new ArrayList<>();
        JsonArray top = arrayOf(c, "top");

        for (JsonElement e : top) {
            JsonArray a = e.getAsJsonArray();

            if (tab == TAB_CHUNKS && a.size() >= 3) {
                String k = a.get(0).getAsString();
                String id = a.get(1).getAsString();
                int cnt = a.get(2).getAsInt();
                parts.add((k.equals("b") ? beName(id) : entityName(id)) + " x" + cnt);
            } else if (a.size() >= 2) {
                String id = a.get(0).getAsString();
                int cnt = a.get(1).getAsInt();
                parts.add((tab == TAB_BE ? beName(id) : entityName(id)) + " x" + cnt);
            }
        }

        return String.join(", ", parts);
    }

    private void refilter() {
        entries.clear();
        shown.clear();

        if (lastTab == TAB_OVERVIEW)
            return;

        int tab = lastTab;
        int view = activeView();

        for (JsonElement de : dims()) {
            JsonObject d = de.getAsJsonObject();
            String dim = str(d, "dim", "");

            if (!lastDim.isEmpty() && !dim.equals(lastDim))
                continue;

            List<String> keys = pinnedOrder.getOrDefault(groupKey(tab, view, dim), List.of());
            List<Row> rows = new ArrayList<>();

            for (String rk : keys) {
                RowData rd = rowCache.get(rk);

                if (rd == null || rd.raw == null)
                    continue;

                JsonObject o = rd.raw;
                String hay = switch (tab) {
                    case TAB_ENTITIES -> view == VIEW_TYPES
                            ? entityName(str(o, "type", "")) + " " + str(o, "type", "") + " " + DataWorkbenchNames.mod(DataWorkbenchNames.namespace(str(o, "type", "")))
                            : where(o) + " " + topNames(o, tab);
                    case TAB_BE -> view == VIEW_TYPES
                            ? beName(str(o, "type", "")) + " " + str(o, "type", "") + " " + DataWorkbenchNames.mod(DataWorkbenchNames.namespace(str(o, "type", "")))
                            : where(o) + " " + topNames(o, tab);
                    default -> where(o) + " " + topNames(o, tab);
                };

                if (matches(hay))
                    rows.add(new Row(rd.key, dim, o, rd.smoothMs, rd.count, rd.stale, rd.isNew));
            }

            if (rows.isEmpty() && !query.isBlank())
                continue;

            String right = switch (tab) {
                case TAB_ENTITIES -> intOr(d, "ticking", 0) + " ticking · " + ms(dblOr(d, "ms", 0.0));
                case TAB_BE -> intOr(d, "beTicking", 0) + " ticking · " + ms(dblOr(d, "beMs", 0.0));
                default -> (intOr(d, "ticking", 0) + intOr(d, "beTicking", 0)) + " active · "
                        + ms(dblOr(d, "ms", 0.0) + dblOr(d, "beMs", 0.0));
            };

            entries.add(new Entry(dim, dimName(dim), right, null));
            shown.addAll(rows);

            if (!folded.contains(tab + ":" + view + ":" + dim))
                for (Row r : rows)
                    entries.add(new Entry(dim, "", "", r));
        }

        int max = maxScroll();
        scroll = Math.max(0, Math.min(scroll, max));
    }

    private static String ms(double v) {
        return String.format(Locale.ROOT, v >= 10 ? "%.1f ms" : "%.2f ms", v);
    }

    private static String msCompact(double v) {
        return String.format(Locale.ROOT, v >= 10 ? "%.1fms" : v >= 1 ? "%.1fms" : "%.2fms", v);
    }

    private static int heat(double ms) {
        return ms >= 2.0 ? 0xFF6060 : ms >= 0.5 ? 0xFFC060 : 0xA0E0A0;
    }

    // ---- layout & widgets ----

    @Override
    protected void init() {
        pw = Math.min(width - 16, 560);
        px = (width - pw) / 2;
        top = 4;
        toolbarY = top + 18;
        dimY = toolbarY + 21;
        summaryY = lastTab == TAB_OVERVIEW ? toolbarY + 2 : dimY + 19;
        listTop = lastTab == TAB_OVERVIEW ? summaryY + 2 : summaryY + 15;
        contentBottom = height - 20;

        layoutTopTabs();

        searchBox = null;
        viewBtn = null;
        freezeBtn = null;
        resortBtn = null;
        keepBtn = null;
        killAllBtn = null;

        if (lastTab != TAB_OVERVIEW) {
            int y = toolbarY;
            boolean isEnt = lastTab == TAB_ENTITIES;
            boolean hasView = lastTab == TAB_ENTITIES || lastTab == TAB_BE;

            int viewW = hasView ? 46 : 0;
            int freezeW = 48;
            int resortW = 46;
            int keepW = isEnt ? 64 : 0;
            int allW = isEnt ? 74 : 0;

            int countBtns = (hasView ? 1 : 0) + 2 + (isEnt ? 2 : 0);
            int gaps = countBtns * 2;
            int minSearch = 64;
            int btnTotal = viewW + freezeW + resortW + keepW + allW;
            int availForBtns = Math.max(120, pw - minSearch - gaps);

            if (btnTotal > availForBtns) {
                double k = availForBtns / (double) btnTotal;
                viewW = hasView ? Math.max(38, (int) (viewW * k)) : 0;
                freezeW = Math.max(40, (int) (freezeW * k));
                resortW = Math.max(40, (int) (resortW * k));
                keepW = isEnt ? Math.max(54, (int) (keepW * k)) : 0;
                allW = isEnt ? Math.max(60, (int) (allW * k)) : 0;
                btnTotal = viewW + freezeW + resortW + keepW + allW;
            }

            int searchW = Math.max(50, pw - btnTotal - gaps);
            killAllW = allW;

            searchBox = new EditBox(font, px, y, searchW, 18, Component.literal("Search"));
            searchBox.setMaxLength(100);
            searchBox.setValue(query);
            String hint = switch (lastTab) {
                case TAB_ENTITIES -> lastView == VIEW_TYPES ? "filter by entity or mod" : "filter by place or entity";
                case TAB_BE -> lastView == VIEW_TYPES ? "filter by block entity or mod" : "filter by place or block";
                default -> "filter by coords or contents";
            };
            searchBox.setHint(Component.literal(hint).withStyle(ChatFormatting.DARK_GRAY));
            searchBox.setResponder(v -> {
                query = v;
                scroll = 0;
                confirmRowKey = "";
                refilter();
            });
            addRenderableWidget(searchBox);
            int x = px + searchW + 2;

            if (hasView) {
                viewBtn = Button.builder(Component.literal(fit(lastView == VIEW_TYPES ? "Types" : "Places", viewW - 6)), b -> {
                            lastView = lastView == VIEW_TYPES ? VIEW_PLACES : VIEW_TYPES;
                            scroll = 0;
                            confirmRowKey = "";
                            refilter();
                            rebuildWidgets();
                        }).bounds(x, y, viewW, 18)
                        .tooltip(Tooltip.create(Component.literal("Switch between Types (grouped by type) and Places (costliest chunks).")))
                        .build();
                addRenderableWidget(viewBtn);
                x += viewW + 2;
            }

            freezeBtn = Button.builder(Component.literal(fit(freezeOrder ? "Freeze" : "Live", freezeW - 6)), b -> {
                        freezeOrder = !freezeOrder;
                        if (!freezeOrder && snap != null && !isConfirmOpen())
                            ingestSnapshot(snap, true);
                        refilter();
                        rebuildWidgets();
                    }).bounds(x, y, freezeW, 18)
                    .tooltip(Tooltip.create(Component.literal(freezeOrder
                            ? "Freeze ON: rows stay in place while values smooth & update live. Dropped rows grey out; new rows appear at the bottom with +new. Click to switch to Live."
                            : "Live mode: rows re-sort every scan. Click to freeze row positions.")))
                    .build();
            addRenderableWidget(freezeBtn);
            x += freezeW + 2;

            resortBtn = Button.builder(Component.literal(fit("Re-sort", resortW - 6)), b -> resortNow())
                    .bounds(x, y, resortW, 18)
                    .tooltip(Tooltip.create(Component.literal("Re-sort rows by current tick cost, drop greyed rows and clear +new markers.")))
                    .build();
            addRenderableWidget(resortBtn);
            x += resortW + 2;

            if (isEnt) {
                keepBtn = Button.builder(Component.literal(fit("Named:" + (keepNamed ? "on" : "off"), keepW - 6)), b -> {
                            keepNamed = !keepNamed;
                            rebuildWidgets();
                        }).bounds(x, y, keepW, 18)
                        .tooltip(Tooltip.create(Component.literal(
                                "Keep named: ON spares entities with a custom name, tamed pets, and leashed animals. Players are never removed.")))
                        .build();
                addRenderableWidget(keepBtn);
                x += keepW + 2;

                killAllBtn = Button.builder(Component.literal(fit(killAllLabel(), allW - 6)), b -> openKillAllPopup())
                        .bounds(x, y, allW, 18)
                        .tooltip(Tooltip.create(Component.literal(!permitted ? "Needs op"
                                : "Remove everything the list below shows (dimension tab and search apply). Opens a confirmation popup.")))
                        .build();
                addRenderableWidget(killAllBtn);
            }
        }

        layoutDimChips();
        initSettings();
        refilter();
    }

    private void layoutTopTabs() {
        topTabs.clear();
        String title = "Tick Monitor";
        int titleW = font.width(title);
        int rightReserve = gearW() + 4 + (TickMonitorHighlight.hasActive() ? 58 : 0);
        int startX = px + titleW + 8;
        int avail = Math.max(120, px + pw - rightReserve - startX);
        boolean compact = avail < 230;
        String[] labels = compact
                ? new String[]{"Overview", "Entities", "Blocks", "Chunks"}
                : new String[]{"Overview", "Entities", "Block Entities", "Chunks"};
        int[] widths = new int[labels.length];
        int sum = 0;

        for (int i = 0; i < labels.length; i++) {
            widths[i] = font.width(labels[i]) + 10;
            sum += widths[i] + (i > 0 ? 2 : 0);
        }

        if (sum > avail) {
            double k = (avail - (labels.length - 1) * 2.0) / Math.max(1, sum - (labels.length - 1) * 2);
            for (int i = 0; i < labels.length; i++)
                widths[i] = Math.max(28, (int) (widths[i] * k));
        }

        int x = startX;
        for (int i = 0; i < labels.length; i++) {
            topTabs.add(new TabBox(i, labels[i], x, top, widths[i], 14));
            x += widths[i] + 2;
        }
    }

    private void layoutDimChips() {
        dimChips.clear();
        dimCanLeft = false;
        dimCanRight = false;

        if (lastTab == TAB_OVERVIEW)
            return;

        JsonArray ds = dims();
        List<DimChip> raw = new ArrayList<>();
        double allMs = 0.0;
        Set<String> validIds = new HashSet<>();
        validIds.add("");

        for (JsonElement e : ds) {
            JsonObject d = e.getAsJsonObject();
            String id = str(d, "dim", "");
            validIds.add(id);
            double dms = dimTabMs(d);
            allMs += dms;
        }

        if (!validIds.contains(lastDim))
            lastDim = "";

        // Build unpositioned chips
        raw.add(makeChip("", "All", allMs, null));

        for (JsonElement e : ds) {
            JsonObject d = e.getAsJsonObject();
            String id = str(d, "dim", "");
            raw.add(makeChip(id, dimShortName(id), dimTabMs(d), d));
        }

        int totalW = 0;
        for (int i = 0; i < raw.size(); i++)
            totalW += raw.get(i).w + (i > 0 ? 2 : 0);

        dimBarY = dimY;

        if (totalW <= pw) {
            dimScrollOffset = 0;
            int x = px;
            for (DimChip c : raw) {
                dimChips.add(new DimChip(c.dimId, c.label, c.msText, c.ms, c.accent, x, dimBarY, c.w, 16, c.dimObj));
                x += c.w + 2;
            }
            return;
        }

        // First pass: compact labels slightly if they nearly fit.
        int arrowW = 12;
        int innerLeft = px + arrowW + 2;
        int innerRight = px + pw - arrowW - 2;
        dimLeftX = px;
        dimRightX = px + pw - arrowW;
        int avail = Math.max(60, innerRight - innerLeft);
        dimScrollOffset = Math.max(0, Math.min(dimScrollOffset, Math.max(0, raw.size() - 1)));
        dimCanLeft = dimScrollOffset > 0;

        int x = innerLeft;
        int placed = 0;

        for (int i = dimScrollOffset; i < raw.size(); i++) {
            DimChip c = raw.get(i);
            int w = Math.min(c.w, avail);

            if (placed > 0 && x + w > innerRight) {
                dimCanRight = true;
                break;
            }

            dimChips.add(new DimChip(c.dimId, c.label, c.msText, c.ms, c.accent, x, dimBarY, w, 16, c.dimObj));
            x += w + 2;
            placed++;
        }

        if (dimScrollOffset + placed < raw.size())
            dimCanRight = true;
    }

    private DimChip makeChip(String id, String name, double msVal, JsonObject dimObj) {
        String msStr = snap == null ? "" : msCompact(msVal);
        int dotW = id.isEmpty() ? 0 : 7;
        int textW = font.width(name) + (msStr.isEmpty() ? 0 : 4 + font.width(msStr));
        int w = Math.min(126, Math.max(38, dotW + textW + 10));
        return new DimChip(id, name, msStr, msVal, dimAccent(id), 0, dimY, w, 16, dimObj);
    }

    private double dimTabMs(JsonObject d) {
        return switch (lastTab) {
            case TAB_ENTITIES -> dblOr(d, "ms", 0.0);
            case TAB_BE -> dblOr(d, "beMs", 0.0);
            default -> dblOr(d, "ms", 0.0) + dblOr(d, "beMs", 0.0);
        };
    }

    private int activeShownCount() {
        int n = 0;

        for (Row r : shown)
            if (!r.stale)
                n++;

        return n;
    }

    private String killAllLabel() {
        return "Kill all (" + activeShownCount() + ")";
    }

    // ---- actions: Kill, Locate (Find), Tp ----

    private JsonObject killTarget(Row r) {
        JsonObject t = new JsonObject();
        t.addProperty("dim", r.dim);

        if (lastView == VIEW_TYPES)
            t.addProperty("type", str(r.o, "type", ""));
        else {
            t.addProperty("cx", intOr(r.o, "cx", 0));
            t.addProperty("cz", intOr(r.o, "cz", 0));
        }

        return t;
    }

    private void sendKill(List<Row> rows) {
        if (!permitted || waiting || rows.isEmpty())
            return;

        List<Row> live = new ArrayList<>();

        for (Row r : rows)
            if (!r.stale)
                live.add(r);

        if (live.isEmpty())
            return;

        JsonObject body = new JsonObject();
        JsonArray targets = new JsonArray();
        live.forEach(r -> targets.add(killTarget(r)));
        body.add("targets", targets);
        body.addProperty("keepNamed", keepNamed);
        waiting = true;
        setStatus("Removing...", true);
        send(EntityMonitorNetwork.KILL, body);
    }

    private void killRowClicked(Row r) {
        if (!permitted || waiting || r.stale)
            return;

        long now = System.currentTimeMillis();

        if (!confirmRowKey.equals(r.key) || now >= confirmUntilMs) {
            confirmRowKey = r.key;
            confirmStartMs = now;
            confirmUntilMs = now + INLINE_CONFIRM_MS;
            return;
        }

        confirmRowKey = "";
        sendKill(List.of(r));
    }

    private void openKillAllPopup() {
        if (!permitted || waiting || lastTab != TAB_ENTITIES)
            return;

        List<Row> live = new ArrayList<>();

        for (Row r : shown)
            if (!r.stale)
                live.add(r);

        if (live.isEmpty())
            return;

        confirmRowKey = "";
        killAllTargets = live;
        int total = 0;
        Map<String, Integer> byType = new LinkedHashMap<>();

        for (Row r : live) {
            total += Math.max(1, r.count);

            if (lastView == VIEW_TYPES) {
                String name = entityName(str(r.o, "type", ""));
                byType.merge(name, Math.max(1, r.count), Integer::sum);
            } else {
                JsonArray top = arrayOf(r.o, "top");

                for (JsonElement el : top) {
                    JsonArray a = el.getAsJsonArray();
                    if (a.size() >= 2)
                        byType.merge(entityName(a.get(0).getAsString()), a.get(1).getAsInt(), Integer::sum);
                }
            }
        }

        killAllTotalEst = total;
        List<Map.Entry<String, Integer>> sorted = new ArrayList<>(byType.entrySet());
        sorted.sort(Comparator.comparingInt((Map.Entry<String, Integer> e) -> e.getValue()).reversed());
        List<String> lines = new ArrayList<>();
        int cap = 6;

        for (int i = 0; i < Math.min(cap, sorted.size()); i++) {
            var e = sorted.get(i);
            lines.add("• " + e.getKey() + " (x" + e.getValue() + ")");
        }

        if (sorted.size() > cap)
            lines.add("...and " + (sorted.size() - cap) + " more type(s)");

        killAllTypeSummary = lines;
        killAllPopupOpen = true;
    }

    private void sendLocate(Row r, boolean tp) {
        if (!permitted)
            return;

        confirmRowKey = "";
        JsonObject body = new JsonObject();
        body.addProperty("dim", r.dim);
        body.addProperty("tp", tp);
        body.addProperty("ms", r.smoothMs);

        if (lastTab == TAB_ENTITIES) {
            if (lastView == VIEW_TYPES) {
                String tid = str(r.o, "type", "");
                body.addProperty("kind", "entity_type");
                body.addProperty("type", tid);
                body.addProperty("label", entityName(tid));
            } else {
                int cx = intOr(r.o, "cx", 0), cz = intOr(r.o, "cz", 0);
                body.addProperty("kind", "entity_chunk");
                body.addProperty("cx", cx);
                body.addProperty("cz", cz);
                body.addProperty("label", "Chunk (" + cx + ", " + cz + ")");
            }
        } else if (lastTab == TAB_BE) {
            if (lastView == VIEW_TYPES) {
                String tid = str(r.o, "type", "");
                body.addProperty("kind", "be_type");
                body.addProperty("type", tid);
                body.addProperty("label", beName(tid));
            } else {
                int cx = intOr(r.o, "cx", 0), cz = intOr(r.o, "cz", 0);
                body.addProperty("kind", "be_chunk");
                body.addProperty("cx", cx);
                body.addProperty("cz", cz);
                body.addProperty("label", "BE Chunk (" + cx + ", " + cz + ")");
            }
        } else {
            int cx = intOr(r.o, "cx", 0), cz = intOr(r.o, "cz", 0);
            body.addProperty("kind", "chunk");
            body.addProperty("cx", cx);
            body.addProperty("cz", cz);
            body.addProperty("label", "Chunk (" + cx + ", " + cz + ")");
        }

        send(tp ? EntityMonitorNetwork.TELEPORT : EntityMonitorNetwork.LOCATE, body);
    }

    // ---- list layout ----

    private int heightOf(Entry e) {
        return e.header() ? GROUP_ROW : ROW;
    }

    private int space() {
        return Math.max(20, contentBottom - 10 - listTop);
    }

    private int maxScroll() {
        int used = 0;

        for (int i = entries.size() - 1; i >= 0; i--) {
            used += heightOf(entries.get(i));

            if (used > space())
                return i + 1;
        }

        return 0;
    }

    private List<Placed> place() {
        List<Placed> out = new ArrayList<>();
        int y = listTop;

        for (int i = scroll; i < entries.size(); i++) {
            int h = heightOf(entries.get(i));

            if (y + h > listTop + space())
                break;

            out.add(new Placed(entries.get(i), y, h));
            y += h;
        }

        return out;
    }

    /**
     * Fixed-width row buttons right-to-left: {@code {killX, tpX, findX, y, killW, tpW, findW, h}}.
     * {@code killX < 0} on tabs that do not support Kill (Block Entities, Chunks).
     * Fixed width for Kill (46 px) guarantees "Kill" -> "Confirm?" never shifts any button or row.
     */
    private int[] rowButtons(Placed p) {
        int kw = 46, tw = 22, fw = 28, h = 14, gap = 2;
        boolean hasKill = lastTab == TAB_ENTITIES;
        int right = px + pw - 2;
        int killX = hasKill ? right - kw : -1;
        int tpX = (hasKill ? killX - gap : right) - tw;
        int findX = tpX - gap - fw;
        return new int[]{killX, tpX, findX, p.y + 3, kw, tw, fw, h};
    }

    // ---- rendering ----

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);

        // Suppress hover highlights on underlying UI while modal or settings popover is open.
        int effMx = (killAllPopupOpen || settingsOpen) ? -1000 : mouseX;
        int effMy = (killAllPopupOpen || settingsOpen) ? -1000 : mouseY;

        if (killAllBtn != null) {
            killAllBtn.setMessage(Component.literal(fit(killAllLabel(), killAllW - 6)));
            killAllBtn.active = permitted && enabled && activeShownCount() > 0 && !waiting;
        }

        WorkbenchUi.Tip deferredTip = renderTopBar(g, effMx, effMy);

        if (lastTab == TAB_OVERVIEW) {
            WorkbenchUi.Tip ovTip = renderOverview(g, effMx, effMy);
            if (deferredTip == null)
                deferredTip = ovTip;
        } else {
            WorkbenchUi.Tip dimTip = renderDimTabs(g, effMx, effMy);
            if (deferredTip == null)
                deferredTip = dimTip;
            renderSummary(g);
            WorkbenchUi.Tip listTip = renderList(g, effMx, effMy);
            if (deferredTip == null)
                deferredTip = listTip;
        }

        // Status line at bottom
        String st = waiting ? "Working..." : status;
        if (!st.isEmpty())
            g.drawString(font, fit(st, pw), px, height - 13, statusOk ? 0xA0E0A0 : 0xFF8080);

        if (deferredTip != null && !killAllPopupOpen && !settingsOpen)
            WorkbenchUi.drawTip(g, font, deferredTip, width, mouseX, mouseY);

        if (killAllPopupOpen)
            renderKillAllPopup(g, mouseX, mouseY);

        renderSettings(g, mouseX, mouseY, partialTick);
    }

    private WorkbenchUi.Tip renderTopBar(GuiGraphics g, int mouseX, int mouseY) {
        layoutTopTabs();
        g.drawString(font, "Tick Monitor", px, top + 3, 0xFFFFFF);
        WorkbenchUi.Tip tip = null;

        for (TabBox t : topTabs) {
            boolean active = t.id == lastTab;
            boolean over = t.hit(mouseX, mouseY);
            int bg = active ? 0xF028364A : over ? 0xD0242D3C : 0xB0161B24;
            int border = active ? 0xFF66B8FF : over ? 0xFF5A6A80 : 0xFF343E4E;
            g.fill(t.x, t.y, t.x + t.w, t.y + t.h, bg);
            g.renderOutline(t.x, t.y, t.w, t.h, border);

            if (active)
                g.fill(t.x + 1, t.y + t.h - 2, t.x + t.w - 1, t.y + t.h, 0xFF66B8FF);

            g.drawCenteredString(font, fit(t.label, t.w - 4), t.x + t.w / 2, t.y + 3, active ? 0xFFFFFF : over ? 0xE0E6F0 : 0xA0AAB8);
        }

        // Clear highlights pill (visible only when a highlight is active)
        clearW = 0;

        if (TickMonitorHighlight.hasActive()) {
            String lbl = "Clear (" + TickMonitorHighlight.remainingSeconds() + "s)";
            clearW = font.width(lbl) + 8;
            clearH = 14;
            clearX = px + pw - gearW() - 3 - clearW;
            clearY = top;
            boolean over = mouseX >= clearX && mouseX < clearX + clearW && mouseY >= clearY && mouseY < clearY + clearH;
            g.fill(clearX, clearY, clearX + clearW, clearY + clearH, over ? 0xFF4A6E78 : 0xFF2C444E);
            g.renderOutline(clearX, clearY, clearW, clearH, 0xFF58D8E8);
            g.drawCenteredString(font, lbl, clearX + clearW / 2, clearY + 3, 0xFFFFFF);

            if (over) {
                tip = new WorkbenchUi.Tip()
                        .title("Clear in-world highlight", 0x58D8E8)
                        .field("Active", TickMonitorHighlight.activeSummary())
                        .note("Removes the beam and outlines immediately.", WorkbenchUi.MUTED);
            }
        }

        return tip;
    }

    private WorkbenchUi.Tip renderDimTabs(GuiGraphics g, int mouseX, int mouseY) {
        layoutDimChips();
        WorkbenchUi.Tip tip = null;

        if (dimCanLeft || dimCanRight) {
            boolean overL = dimCanLeft && mouseX >= dimLeftX && mouseX < dimLeftX + 12 && mouseY >= dimBarY && mouseY < dimBarY + 16;
            boolean overR = dimCanRight && mouseX >= dimRightX && mouseX < dimRightX + 12 && mouseY >= dimBarY && mouseY < dimBarY + 16;
            g.fill(dimLeftX, dimBarY, dimLeftX + 12, dimBarY + 16, overL ? 0xD038465A : 0xB0181D26);
            g.renderOutline(dimLeftX, dimBarY, 12, 16, dimCanLeft ? 0xFF607088 : 0xFF28303C);
            g.drawCenteredString(font, "<", dimLeftX + 6, dimBarY + 4, dimCanLeft ? 0xFFFFFF : 0x505868);

            g.fill(dimRightX, dimBarY, dimRightX + 12, dimBarY + 16, overR ? 0xD038465A : 0xB0181D26);
            g.renderOutline(dimRightX, dimBarY, 12, 16, dimCanRight ? 0xFF607088 : 0xFF28303C);
            g.drawCenteredString(font, ">", dimRightX + 6, dimBarY + 4, dimCanRight ? 0xFFFFFF : 0x505868);
        }

        for (DimChip c : dimChips) {
            boolean active = c.dimId.equals(lastDim);
            boolean over = c.hit(mouseX, mouseY);
            int bg = active ? 0xF02A3748 : over ? 0xD0222B38 : 0xB0141922;
            int border = active ? (0xFF000000 | c.accent) : over ? 0xFF5A687C : 0xFF2E3644;
            g.fill(c.x, c.y, c.x + c.w, c.y + c.h, bg);
            g.renderOutline(c.x, c.y, c.w, c.h, border);

            if (active)
                g.fill(c.x + 1, c.y + c.h - 2, c.x + c.w - 1, c.y + c.h, 0xFF000000 | c.accent);

            int cx = c.x + 4;

            if (!c.dimId.isEmpty()) {
                g.fill(cx, c.y + 5, cx + 4, c.y + 9, 0xFF000000 | c.accent);
                cx += 7;
            }

            int msW = c.msText.isEmpty() ? 0 : font.width(c.msText);
            int nameMaxW = Math.max(12, c.x + c.w - 4 - cx - (msW > 0 ? msW + 3 : 0));
            String name = fit(c.label, nameMaxW);
            g.drawString(font, name, cx, c.y + 4, active ? 0xFFFFFF : over ? 0xE0E6F0 : 0xB0BAC8, false);

            if (msW > 0 && cx + font.width(name) + 3 + msW <= c.x + c.w - 3) {
                int msCol = c.ms <= 0.005 ? 0x707884 : heat(c.ms);
                g.drawString(font, c.msText, c.x + c.w - 4 - msW, c.y + 4, msCol, false);
            }

            if (over) {
                WorkbenchUi.Tip t = new WorkbenchUi.Tip();

                if (c.dimId.isEmpty()) {
                    t.title("All dimensions", 0xFFFFFF)
                            .field("Cost", ms(c.ms) + " per tick");
                } else {
                    t.title(dimName(c.dimId), 0xFF000000 | c.accent);
                    if (c.dimObj != null) {
                        t.field("Players", Integer.toString(intOr(c.dimObj, "players", 0)))
                                .field("Entities", intOr(c.dimObj, "ticking", 0) + " ticking / " + intOr(c.dimObj, "loaded", 0) + " loaded (" + ms(dblOr(c.dimObj, "ms", 0.0)) + ")")
                                .field("Block entities", intOr(c.dimObj, "beTicking", 0) + " ticking (" + ms(dblOr(c.dimObj, "beMs", 0.0)) + ")");
                    }
                    t.id(c.dimId);
                }

                tip = t;
            }
        }

        return tip;
    }

    private void renderSummary(GuiGraphics g) {
        if (snap == null) {
            g.drawString(font, enabled && permitted ? "Waiting for the server..." : "", px, summaryY + 2, 0xA0A0A0);
            return;
        }

        double msVal = 0.0;
        long activeCnt = 0, loadedCnt = 0;

        for (JsonElement e : dims()) {
            JsonObject d = e.getAsJsonObject();

            if (!lastDim.isEmpty() && !str(d, "dim", "").equals(lastDim))
                continue;

            if (lastTab == TAB_ENTITIES) {
                msVal += dblOr(d, "ms", 0.0);
                activeCnt += intOr(d, "ticking", 0);
                loadedCnt += intOr(d, "loaded", 0);
            } else if (lastTab == TAB_BE) {
                msVal += dblOr(d, "beMs", 0.0);
                activeCnt += intOr(d, "beTicking", 0);
            } else {
                msVal += dblOr(d, "ms", 0.0) + dblOr(d, "beMs", 0.0);
                activeCnt += intOr(d, "ticking", 0) + intOr(d, "beTicking", 0);
            }
        }

        double mspt = mspt();
        double pct = mspt <= 0 ? 0 : msVal / mspt * 100.0;
        String text = switch (lastTab) {
            case TAB_ENTITIES -> activeCnt + " ticking of " + loadedCnt + " loaded · " + ms(msVal) + "/t · " + Math.round(pct) + "% of " + ms(mspt) + " tick";
            case TAB_BE -> activeCnt + " ticking block entities · " + ms(msVal) + "/t · " + Math.round(pct) + "% of " + ms(mspt) + " tick";
            default -> activeCnt + " active (E+BE) · " + ms(msVal) + "/t · " + Math.round(pct) + "% of " + ms(mspt) + " tick";
        };
        g.drawString(font, fit(text, pw), px, summaryY + 1, heat(msVal));
        int bw = (int) (pw * Math.min(1.0, pct / 100.0));
        g.fill(px, summaryY + 11, px + pw, summaryY + 13, 0x40FFFFFF);
        g.fill(px, summaryY + 11, px + Math.max(1, bw), summaryY + 13, 0xFF000000 | heat(msVal));
    }

    // ---- Overview tab rendering & click ----

    private record DimOvRow(String dim, int y, int h, double eMs, double beMs) {
    }

    private final List<DimOvRow> ovDimRows = new ArrayList<>();
    private final int[][] ovLegendBoxes = new int[6][4]; // x, y, w, h for clickable phase legend entries

    private WorkbenchUi.Tip renderOverview(GuiGraphics g, int mouseX, int mouseY) {
        int panelTop = summaryY;
        int panelBot = contentBottom;
        g.fill(px - 2, panelTop - 2, px + pw + 2, panelBot + 2, 0x80000000);
        ovDimRows.clear();

        if (snap == null) {
            if (enabled && permitted)
                g.drawString(font, "Measuring... open for a moment while the server samples ticks.", px + 4, panelTop + 6, 0xA0A0A0);
            return null;
        }

        WorkbenchUi.Tip tip = null;
        double avgMspt = mspt();
        double maxMspt = msptMax();
        double tpsVal = tps();
        double budgetPct = avgMspt / 50.0 * 100.0;

        int y = panelTop + 3;
        // Row 1: KPI summary strip
        int tpsCol = tpsVal >= 19.0 ? 0xA0E0A0 : tpsVal >= 15.0 ? 0xFFC060 : 0xFF6060;
        int msCol = avgMspt < 30.0 ? 0xA0E0A0 : avgMspt < 45.0 ? 0xFFC060 : 0xFF6060;
        String tpsStr = String.format(Locale.ROOT, "TPS %.1f", tpsVal);
        String avgStr = "Avg " + ms(avgMspt);
        String maxStr = "Max " + ms(maxMspt);
        String budStr = Math.round(budgetPct) + "% of 50 ms budget";

        int kx = px + 4;
        g.drawString(font, tpsStr, kx, y, tpsCol);
        kx += font.width(tpsStr) + 12;
        g.drawString(font, avgStr, kx, y, msCol);
        kx += font.width(avgStr) + 12;
        g.drawString(font, maxStr, kx, y, heat(maxMspt / 5.0));
        kx += font.width(maxStr) + 12;
        if (kx + font.width(budStr) <= px + pw - 4)
            g.drawString(font, budStr, px + pw - 4 - font.width(budStr), y, 0xA0AAB8);

        y += 14;

        // Row 2: Stacked tick budget bar (vs 50 ms budget)
        JsonObject phases = snap.has("phases") && snap.get("phases").isJsonObject() ? snap.getAsJsonObject("phases") : new JsonObject();
        JsonObject hooks = phases.has("hooks") && phases.get("hooks").isJsonObject() ? phases.getAsJsonObject("hooks") : new JsonObject();
        double[] pVals = {
                dblOr(phases, "entities", 0.0),
                dblOr(phases, "blockEntities", 0.0),
                dblOr(phases, "randomTicks", 0.0),
                dblOr(phases, "scheduledTicks", 0.0),
                dblOr(phases, "chunkMgmt", 0.0),
                dblOr(phases, "other", 0.0)
        };
        String[] pNames = {"Entities", "Block Entities", "Random Ticks", "Scheduled Ticks", "Chunks & Spawning", "Other"};
        int[] pCols = {COL_ENTITIES, COL_BE, COL_RANDOM, COL_SCHEDULED, COL_CHUNKS, COL_OTHER};
        boolean[] pMeasured = {
                !hooks.has("entities") || hooks.get("entities").getAsBoolean() || pVals[0] > 0,
                !hooks.has("blockEntities") || hooks.get("blockEntities").getAsBoolean() || pVals[1] > 0,
                !hooks.has("randomTicks") || hooks.get("randomTicks").getAsBoolean() || pVals[2] > 0,
                !hooks.has("scheduledTicks") || hooks.get("scheduledTicks").getAsBoolean() || pVals[3] > 0,
                !hooks.has("chunkMgmt") || hooks.get("chunkMgmt").getAsBoolean() || pVals[4] > 0,
                true
        };

        int barX = px + 4, barW = pw - 8, barH = 14;
        g.fill(barX, y, barX + barW, y + barH, 0xFF1A202B);
        g.renderOutline(barX, y, barW, barH, 0xFF404C60);

        double phaseSum = 0.0;
        for (double v : pVals)
            phaseSum += Math.max(0.0, v);
        double scaleMax = Math.max(50.0, Math.max(avgMspt, phaseSum));

        int segX = barX + 1;
        int innerW = barW - 2;

        for (int i = 0; i < pVals.length; i++) {
            double v = Math.max(0.0, pVals[i]);

            if (v <= 0.0)
                continue;

            int sw = Math.max(1, (int) Math.round(v / scaleMax * innerW));

            if (segX + sw > barX + barW - 1)
                sw = Math.max(0, barX + barW - 1 - segX);

            if (sw > 0) {
                g.fill(segX, y + 1, segX + sw, y + barH - 1, pCols[i]);

                if (mouseX >= segX && mouseX < segX + sw && mouseY >= y && mouseY < y + barH) {
                    double pctTick = avgMspt > 0 ? v / avgMspt * 100.0 : 0.0;
                    tip = new WorkbenchUi.Tip()
                            .title(pNames[i], pCols[i])
                            .field("Cost", ms(v) + " per tick")
                            .field("Share of tick", String.format(Locale.ROOT, "%.1f%%", pctTick))
                            .field("Of 50 ms budget", String.format(Locale.ROOT, "%.1f%%", v / 50.0 * 100.0));
                }

                segX += sw;
            }
        }

        // Draw 50 ms budget marker when overloaded
        if (scaleMax > 50.5) {
            int mx50 = barX + 1 + (int) Math.round(50.0 / scaleMax * innerW);
            g.fill(mx50, y - 1, mx50 + 1, y + barH + 1, 0xFFFFFFFF);
        }

        y += barH + 5;

        // Row 3: 2x3 Legend grid (compact, clickable for Entities / Block Entities)
        int colW = (pw - 12) / 2;

        for (int i = 0; i < 6; i++) {
            int col = i % 2;
            int row = i / 2;
            int lx = px + 4 + col * (colW + 4);
            int ly = y + row * 12;
            ovLegendBoxes[i][0] = lx;
            ovLegendBoxes[i][1] = ly;
            ovLegendBoxes[i][2] = colW;
            ovLegendBoxes[i][3] = 11;

            boolean clickable = i == 0 || i == 1;
            boolean over = mouseX >= lx && mouseX < lx + colW && mouseY >= ly && mouseY < ly + 11;

            if (over && clickable)
                g.fill(lx - 1, ly - 1, lx + colW, ly + 10, 0x28FFFFFF);

            g.fill(lx, ly + 2, lx + 6, ly + 8, pCols[i]);
            String valStr = !pMeasured[i] && pVals[i] <= 0.0 ? "n/a"
                    : ms(pVals[i]) + (avgMspt > 0 ? " (" + Math.round(pVals[i] / avgMspt * 100.0) + "%)" : "");
            int vw = font.width(valStr);
            g.drawString(font, fit(pNames[i], colW - vw - 12), lx + 9, ly + 1, clickable ? 0xFFFFFF : 0xD0D8E4, false);
            g.drawString(font, valStr, lx + colW - vw - 2, ly + 1, 0xA0AAB8, false);

            if (over && tip == null) {
                WorkbenchUi.Tip lt = new WorkbenchUi.Tip()
                        .title(pNames[i], pCols[i])
                        .field("Cost", ms(pVals[i]) + " per tick");
                if (clickable)
                    lt.note("Click to open the " + pNames[i] + " tab.", WorkbenchUi.GOOD);
                tip = lt;
            }
        }

        y += 39;

        // Row 4: Per-dimension breakdown header + scrollable rows
        g.fill(px - 1, y, px + pw + 1, y + 13, 0x60303A4A);
        g.fill(px - 1, y + 12, px + pw + 1, y + 13, 0x40FFFFFF);
        g.drawString(font, "Dimensions (click a row to inspect)", px + 4, y + 3, 0xFFD080, false);
        y += 15;

        JsonArray ds = dims();
        int rowH = 18;
        int availRows = Math.max(1, (panelBot - y) / rowH);
        int maxOvScroll = Math.max(0, ds.size() - availRows);
        overviewScroll = Math.max(0, Math.min(overviewScroll, maxOvScroll));

        for (int i = overviewScroll; i < ds.size() && y + rowH <= panelBot; i++) {
            JsonObject d = ds.get(i).getAsJsonObject();
            String dim = str(d, "dim", "");
            double eMs = dblOr(d, "ms", 0.0);
            double beMs = dblOr(d, "beMs", 0.0);
            int eTick = intOr(d, "ticking", 0);
            int beTick = intOr(d, "beTicking", 0);
            int players = intOr(d, "players", 0);
            boolean over = mouseX >= px && mouseX < px + pw && mouseY >= y && mouseY < y + rowH;

            if ((i - overviewScroll) % 2 == 1)
                g.fill(px - 1, y, px + pw + 1, y + rowH, 0x14FFFFFF);

            if (over)
                g.fill(px - 1, y, px + pw + 1, y + rowH, 0x2EFFFFFF);

            g.fill(px + 4, y + 6, px + 8, y + 10, 0xFF000000 | dimAccent(dim));
            String rightStats = "E: " + eTick + " (" + msCompact(eMs) + ")  BE: " + beTick + " (" + msCompact(beMs) + ")";
            int rw = font.width(rightStats);
            String leftTitle = dimName(dim) + (players > 0 ? " · " + players + "p" : "");
            g.drawString(font, fit(leftTitle, pw - rw - 20), px + 12, y + 5, 0xFFFFFF, false);
            g.drawString(font, rightStats, px + pw - rw - 4, y + 5, heat(eMs + beMs), false);

            ovDimRows.add(new DimOvRow(dim, y, rowH, eMs, beMs));

            if (over && tip == null) {
                tip = new WorkbenchUi.Tip()
                        .title(dimName(dim), 0xFF000000 | dimAccent(dim))
                        .field("Entities", eTick + " ticking / " + intOr(d, "loaded", 0) + " loaded · " + ms(eMs))
                        .field("Block entities", beTick + " ticking · " + ms(beMs))
                        .field("Total measured", ms(dblOr(d, "dimMs", eMs + beMs)))
                        .note("Click to inspect this dimension.", WorkbenchUi.GOOD)
                        .id(dim);
            }

            y += rowH;
        }

        return tip;
    }

    // ---- List rendering (Entities, Block Entities, Chunks) ----

    private WorkbenchUi.Tip renderList(GuiGraphics g, int mouseX, int mouseY) {
        g.fill(px - 2, listTop - 2, px + pw + 2, contentBottom + 2, 0x80000000);
        scroll = Math.max(0, Math.min(scroll, maxScroll()));

        if (snap == null) {
            if (enabled && permitted)
                g.drawString(font, "Measuring... open for a moment while the server samples ticks.", px + 4, listTop + 4, 0xA0A0A0);
            return null;
        }

        if (entries.isEmpty()) {
            String emptyMsg = query.isBlank()
                    ? (lastTab == TAB_BE ? "No block entities ticked in this window." : "Nothing ticked in this window.")
                    : "No match. Clear the search.";
            g.drawString(font, emptyMsg, px + 4, listTop + 4, 0xA0E0A0);
            return null;
        }

        double mspt = mspt();
        WorkbenchUi.Tip tip = null;
        int rowIndex = 0;
        int tab = lastTab;
        int view = activeView();
        long now = System.currentTimeMillis();

        for (Placed p : place()) {
            Entry e = p.entry;

            if (e.header()) {
                boolean over = mouseX >= px && mouseX < px + pw && mouseY >= p.y && mouseY < p.y + p.h;
                g.fill(px - 1, p.y, px + pw + 1, p.y + p.h - 1, over ? 0x704A5A70 : 0x60303A4A);
                g.fill(px - 1, p.y + p.h - 1, px + pw + 1, p.y + p.h, 0x40FFFFFF);
                String arrow = folded.contains(tab + ":" + view + ":" + e.key) ? "▸ " : "▾ ";
                int rw = font.width(e.right);
                g.drawString(font, fit(arrow + e.title, pw - rw - 10), px + 2, p.y + 3, 0xFFFFFF);
                g.drawString(font, e.right, px + pw - rw - 2, p.y + 3, 0xA0A8B8);
                rowIndex = 0;
                continue;
            }

            Row r = e.row;
            JsonObject o = r.o;
            boolean types = view == VIEW_TYPES;
            int[] bt = rowButtons(p);
            boolean rowHover = mouseX >= px && mouseX < px + pw && mouseY >= p.y && mouseY < p.y + p.h;
            double rowMs = r.stale ? 0.0 : r.smoothMs;
            int count = r.count;

            if (rowIndex++ % 2 == 1)
                g.fill(px - 1, p.y, px + pw + 1, p.y + p.h, 0x14FFFFFF);

            if (rowHover)
                g.fill(px - 1, p.y, px + pw + 1, p.y + p.h, 0x30FFFFFF);

            // Icon
            if (tab == TAB_ENTITIES) {
                JsonArray topArr = types ? null : arrayOf(o, "top");
                String typeId = types ? str(o, "type", "")
                        : topArr.isEmpty() ? "" : topArr.get(0).getAsJsonArray().get(0).getAsString();
                drawEntityIcon(g, typeId, px + 1, p.y + 2);
            } else if (tab == TAB_BE) {
                JsonArray topArr = types ? null : arrayOf(o, "top");
                String typeId = types ? str(o, "type", "")
                        : topArr.isEmpty() ? "" : topArr.get(0).getAsJsonArray().get(0).getAsString();
                g.renderItem(iconForBe(typeId), px + 1, p.y + 2);
            } else {
                // Combined chunk tab icon: top contributor's icon
                JsonArray topArr = arrayOf(o, "top");
                if (!topArr.isEmpty() && topArr.get(0).getAsJsonArray().size() >= 2) {
                    String k = topArr.get(0).getAsJsonArray().get(0).getAsString();
                    String id = topArr.get(0).getAsJsonArray().get(1).getAsString();
                    if (k.equals("b"))
                        g.renderItem(iconForBe(id), px + 1, p.y + 2);
                    else
                        drawEntityIcon(g, id, px + 1, p.y + 2);
                } else {
                    g.renderItem(new ItemStack(Items.COMPASS), px + 1, p.y + 2);
                }
            }

            // Right-aligned tags before buttons
            int leftEdge = bt[2]; // findX is leftmost button
            int kx = leftEdge - 4;

            if (r.stale) {
                kx = tag(g, "gone", kx, p.y + 1, 0x7A8290);
            } else {
                int pctNum = mspt <= 0 ? 0 : (int) Math.round(rowMs / mspt * 100.0);
                kx = tag(g, ms(rowMs), kx, p.y + 1, heat(rowMs));
                kx = tag(g, pctNum + "%", kx - 2, p.y + 1, 0x9FC8E8);
                if (r.isNew)
                    kx = tag(g, "+new", kx - 2, p.y + 1, 0x70E0A0);
            }

            int tx = px + 21;
            int tw = Math.max(20, kx - 4 - tx);
            int titleColor = r.stale ? 0x707882 : 0xFFFFFF;
            int subColor = r.stale ? 0x545A64 : 0x909090;

            String title;
            String sub;

            if (tab == TAB_ENTITIES) {
                String tid = str(o, "type", "");
                title = types ? entityName(tid) + (r.stale ? "" : "  x" + count)
                        : where(o) + (r.stale ? "" : " · " + count + " ticking");
                sub = types
                        ? DataWorkbenchNames.mod(DataWorkbenchNames.namespace(tid))
                                + (r.stale ? " · dropped out (Re-sort to clear)"
                                        : " · ~" + String.format(Locale.ROOT, "%.0f", rowMs / Math.max(1, count) * 1000) + " µs each")
                        : topNames(o, tab);
            } else if (tab == TAB_BE) {
                String tid = str(o, "type", "");
                title = types ? beName(tid) + (r.stale ? "" : "  x" + count)
                        : where(o) + (r.stale ? "" : " · " + count + " BE");
                sub = types
                        ? DataWorkbenchNames.mod(DataWorkbenchNames.namespace(tid))
                                + (r.stale ? " · dropped out (Re-sort to clear)"
                                        : " · ~" + String.format(Locale.ROOT, "%.0f", rowMs / Math.max(1, count) * 1000) + " µs each")
                        : topNames(o, tab);
            } else {
                title = where(o) + " (c " + intOr(o, "cx", 0) + "," + intOr(o, "cz", 0) + ")";
                sub = "E: " + msCompact(dblOr(o, "eMs", 0.0)) + " · BE: " + msCompact(dblOr(o, "beMs", 0.0))
                        + (topNames(o, tab).isEmpty() ? "" : " · " + topNames(o, tab));
            }

            g.drawString(font, fit(title, tw), tx, p.y + 1, titleColor);
            g.drawString(font, fit(sub, Math.max(20, leftEdge - 4 - tx)), tx, p.y + 10, subColor);

            // Row action buttons: [Find] [Tp] ([Kill / Confirm?])
            boolean ok = permitted && !waiting;
            int killX = bt[0], tpX = bt[1], findX = bt[2], by = bt[3], kw = bt[4], twBtn = bt[5], fw = bt[6], bh = bt[7];

            boolean overFind = mouseX >= findX && mouseX < findX + fw && mouseY >= by && mouseY < by + bh;
            boolean overTp = mouseX >= tpX && mouseX < tpX + twBtn && mouseY >= by && mouseY < by + bh;
            boolean overKill = killX >= 0 && mouseX >= killX && mouseX < killX + kw && mouseY >= by && mouseY < by + bh;

            // Find button
            g.fill(findX, by, findX + fw, by + bh, !ok ? 0xFF303030 : overFind ? 0xFF447A8A : 0xFF2E5460);
            g.renderOutline(findX, by, fw, bh, ok ? 0xFF70C8DC : 0xFF505050);
            g.drawCenteredString(font, "Find", findX + fw / 2, by + 3, ok ? 0xFFFFFF : 0x808080);

            // Tp button
            g.fill(tpX, by, tpX + twBtn, by + bh, !ok ? 0xFF303030 : overTp ? 0xFF6A8A5A : 0xFF4A5A44);
            g.renderOutline(tpX, by, twBtn, bh, ok ? 0xFFA0C090 : 0xFF505050);
            g.drawCenteredString(font, "Tp", tpX + twBtn / 2, by + 3, ok ? 0xFFFFFF : 0x808080);

            // Kill / Confirm? inline button (fixed 46 px width, shrinking countdown bar)
            if (killX >= 0) {
                boolean confirming = confirmRowKey.equals(r.key) && now < confirmUntilMs;
                boolean killOk = ok && !r.stale;
                int fill = !killOk ? 0xFF282828
                        : confirming ? (overKill ? 0xFFD04040 : 0xFFA83030)
                        : overKill ? 0xFF7A5656 : 0xFF564040;
                int outline = !killOk ? 0xFF484848 : confirming ? 0xFFFF9090 : 0xFFC09090;
                g.fill(killX, by, killX + kw, by + bh, fill);
                g.renderOutline(killX, by, kw, bh, outline);
                g.drawCenteredString(font, confirming ? "Confirm?" : "Kill", killX + kw / 2, by + 3, killOk ? 0xFFFFFF : 0x707070);

                if (confirming) {
                    float frac = Math.max(0f, Math.min(1f, (confirmUntilMs - now) / (float) INLINE_CONFIRM_MS));
                    int barPx = Math.max(1, Math.round((kw - 2) * frac));
                    g.fill(killX + 1, by + bh - 2, killX + 1 + barPx, by + bh - 1, 0xFFFFE070);
                }
            }

            // Tooltips
            if (overKill && killX >= 0) {
                boolean confirming = confirmRowKey.equals(r.key) && now < confirmUntilMs;
                tip = new WorkbenchUi.Tip()
                        .title(confirming ? "Click again to confirm kill" : "Kill " + (types ? entityName(str(o, "type", "")) : "entities in chunk"),
                                confirming ? 0xFF8080 : 0xFFFFFF)
                        .note(types
                                ? "Removes every " + entityName(str(o, "type", "")) + " in " + dimName(r.dim) + " (no drops, no XP)."
                                : "Removes every entity in this chunk of " + dimName(r.dim) + " (no drops, no XP).", 0xC8D0DC)
                        .note(keepNamed ? "Named, tamed and leashed ones stay." : "Named, tamed and leashed ones go too!",
                                keepNamed ? WorkbenchUi.GOOD : WorkbenchUi.WARN);
                if (confirming)
                    tip.note("Esc or click elsewhere to cancel.", WorkbenchUi.MUTED);
            } else if (overFind) {
                tip = new WorkbenchUi.Tip()
                        .title("Highlight in world (15 s)", 0x70E0F0)
                        .note(types
                                ? "Draws glowing outlines (up to 64) + a beacon beam without teleporting."
                                : "Draws a chunk column box, beacon beam and label without teleporting.", 0xC8D0DC);
            } else if (overTp) {
                tip = new WorkbenchUi.Tip()
                        .title("Teleport + highlight", 0xA0E0A0)
                        .note("Teleports you to this target in " + dimName(r.dim) + " and highlights it for 15 s.", 0xC8D0DC);
            } else if (rowHover && tip == null) {
                tip = buildRowTip(tab, types, r, rowMs, mspt);
            }
        }

        int total = shown.size();
        String foot = total + " rows" + (entries.size() > place().size() ? " · scroll for more" : "")
                + (freezeOrder ? " · order frozen" : " · live sort");
        g.drawString(font, fit(foot, pw - 4), px + 1, contentBottom - 8, 0x808080);

        return tip;
    }

    private WorkbenchUi.Tip buildRowTip(int tab, boolean types, Row r, double rowMs, double mspt) {
        JsonObject o = r.o;
        int pctNum = mspt <= 0 ? 0 : (int) Math.round(rowMs / mspt * 100.0);
        WorkbenchUi.Tip t = new WorkbenchUi.Tip();

        if (tab == TAB_ENTITIES && types) {
            String tid = str(o, "type", "");
            t.title(entityName(tid), 0xFFFFFF)
                    .field("Mod", DataWorkbenchNames.mod(DataWorkbenchNames.namespace(tid)))
                    .field("Dimension", dimName(r.dim))
                    .field("Ticking", Integer.toString(r.count))
                    .field("Cost", ms(rowMs) + " / tick (" + pctNum + "% of tick)")
                    .id(tid);
        } else if (tab == TAB_BE && types) {
            String tid = str(o, "type", "");
            t.title(beName(tid), 0xFFFFFF)
                    .field("Mod", DataWorkbenchNames.mod(DataWorkbenchNames.namespace(tid)))
                    .field("Dimension", dimName(r.dim))
                    .field("Ticking", Integer.toString(r.count))
                    .field("Cost", ms(rowMs) + " / tick (" + pctNum + "% of tick)")
                    .id(tid);
        } else {
            t.title(where(o) + "  (chunk " + intOr(o, "cx", 0) + ", " + intOr(o, "cz", 0) + ")", 0xFFFFFF)
                    .field("Dimension", dimName(r.dim))
                    .field("Active", Integer.toString(r.count))
                    .field("Cost", ms(rowMs) + " / tick (" + pctNum + "% of tick)")
                    .field("Mostly", topNames(o, tab));
        }

        if (r.stale)
            t.note("Dropped out of latest scan. Press Re-sort to remove.", WorkbenchUi.MUTED);
        else if (r.isNew)
            t.note("Appeared since last Re-sort (placed at bottom).", WorkbenchUi.GOOD);

        return t;
    }

    // ---- Kill-all modal popup ----

    private void renderKillAllPopup(GuiGraphics g, int mouseX, int mouseY) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.fill(0, 0, width, height, 0xA0000000);

        popW = Math.min(310, Math.max(210, pw - 20));
        int listLines = killAllTypeSummary.size();
        popH = 74 + listLines * 10 + (listLines > 0 ? 6 : 0);
        popX = (width - popW) / 2;
        popY = (height - popH) / 2;

        g.fill(popX - 1, popY - 1, popX + popW + 1, popY + popH + 1, 0xFFFF7070);
        g.fill(popX, popY, popX + popW, popY + popH, 0xF5181C24);

        int y = popY + 8;
        g.drawString(font, "Confirm: Kill all shown", popX + 8, y, 0xFFFF8080);
        y += 13;

        String scope = lastDim.isEmpty() ? "all dimensions" : dimName(lastDim);
        String summary = "~" + killAllTotalEst + " entities across " + killAllTargets.size() + " row(s) in " + scope;
        g.drawString(font, fit(summary, popW - 16), popX + 8, y, 0xFFFFFF);
        y += 11;

        String namedNote = keepNamed
                ? "Keep named: ON (named, tamed & leashed spared)"
                : "Keep named: OFF (named & tamed WILL be removed!)";
        g.drawString(font, fit(namedNote, popW - 16), popX + 8, y, keepNamed ? 0xA0E0A0 : 0xFFC060);
        y += 13;

        for (String line : killAllTypeSummary) {
            g.drawString(font, fit(line, popW - 20), popX + 10, y, 0xC0C8D4);
            y += 10;
        }

        // Popup buttons: Cancel (left) and Confirm Kill (right)
        int btnY = popY + popH - 24;
        int btnH = 18;
        popCancelW = 76;
        popConfirmW = 92;
        popCancelX = popX + 10;
        popCancelY = btnY;
        popCancelH = btnH;
        popConfirmX = popX + popW - 10 - popConfirmW;
        popConfirmY = btnY;
        popConfirmH = btnH;

        boolean overCancel = mouseX >= popCancelX && mouseX < popCancelX + popCancelW && mouseY >= popCancelY && mouseY < popCancelY + popCancelH;
        boolean overConfirm = mouseX >= popConfirmX && mouseX < popConfirmX + popConfirmW && mouseY >= popConfirmY && mouseY < popConfirmY + popConfirmH;

        g.fill(popCancelX, popCancelY, popCancelX + popCancelW, popCancelY + popCancelH, overCancel ? 0xFF485264 : 0xFF323A48);
        g.renderOutline(popCancelX, popCancelY, popCancelW, popCancelH, 0xFF8090A8);
        g.drawCenteredString(font, "Cancel", popCancelX + popCancelW / 2, popCancelY + 5, 0xFFFFFF);

        g.fill(popConfirmX, popConfirmY, popConfirmX + popConfirmW, popConfirmY + popConfirmH, overConfirm ? 0xFFD04040 : 0xFFA42E2E);
        g.renderOutline(popConfirmX, popConfirmY, popConfirmW, popConfirmH, 0xFFFF9090);
        g.drawCenteredString(font, "Confirm Kill", popConfirmX + popConfirmW / 2, popConfirmY + 5, 0xFFFFFF);

        g.pose().popPose();
    }

    private int tag(GuiGraphics g, String text, int right, int y, int color) {
        return WorkbenchUi.tag(g, font, text, right, y, color);
    }

    // ---- input ----

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (killAllPopupOpen || settingsOpen)
            return true;

        int delta = -(int) Math.signum(scrollY);

        if (lastTab == TAB_OVERVIEW) {
            overviewScroll = Math.max(0, overviewScroll + delta);
            return true;
        }

        scroll = Math.max(0, Math.min(maxScroll(), scroll + delta * 3));
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (settingsOpen && clickSettings(mouseX, mouseY, button))
            return true;

        if (killAllPopupOpen) {
            if (button == 0) {
                if (mouseX >= popConfirmX && mouseX < popConfirmX + popConfirmW && mouseY >= popConfirmY && mouseY < popConfirmY + popConfirmH) {
                    List<Row> targets = new ArrayList<>(killAllTargets);
                    killAllPopupOpen = false;
                    killAllTargets = List.of();
                    sendKill(targets);
                    return true;
                }

                if (mouseX >= popCancelX && mouseX < popCancelX + popCancelW && mouseY >= popCancelY && mouseY < popCancelY + popCancelH) {
                    killAllPopupOpen = false;
                    return true;
                }

                // Click outside modal cancels it without passing through.
                if (mouseX < popX || mouseX >= popX + popW || mouseY < popY || mouseY >= popY + popH) {
                    killAllPopupOpen = false;
                    return true;
                }
            }

            return true;
        }

        if (button == 0) {
            // Top bar tabs
            for (TabBox t : topTabs) {
                if (t.hit(mouseX, mouseY)) {
                    confirmRowKey = "";
                    if (lastTab != t.id) {
                        lastTab = t.id;
                        scroll = 0;
                        refilter();
                        rebuildWidgets();
                    }
                    return true;
                }
            }

            // Clear highlight pill
            if (clearW > 0 && mouseX >= clearX && mouseX < clearX + clearW && mouseY >= clearY && mouseY < clearY + clearH) {
                confirmRowKey = "";
                TickMonitorHighlight.clear();
                setStatus("Cleared in-world highlight.", true);
                return true;
            }

            // Overview clicks (legend & dimension rows)
            if (lastTab == TAB_OVERVIEW) {
                for (int i = 0; i < 2; i++) {
                    int[] b = ovLegendBoxes[i];
                    if (mouseX >= b[0] && mouseX < b[0] + b[2] && mouseY >= b[1] && mouseY < b[1] + b[3]) {
                        lastTab = i == 0 ? TAB_ENTITIES : TAB_BE;
                        scroll = 0;
                        refilter();
                        rebuildWidgets();
                        return true;
                    }
                }

                for (DimOvRow dr : ovDimRows) {
                    if (mouseX >= px && mouseX < px + pw && mouseY >= dr.y && mouseY < dr.y + dr.h) {
                        lastDim = dr.dim;
                        lastTab = dr.beMs > dr.eMs ? TAB_BE : TAB_ENTITIES;
                        scroll = 0;
                        refilter();
                        rebuildWidgets();
                        return true;
                    }
                }
            } else {
                // Dimension tab strip scroll arrows
                if (dimCanLeft && mouseX >= dimLeftX && mouseX < dimLeftX + 12 && mouseY >= dimBarY && mouseY < dimBarY + 16) {
                    dimScrollOffset = Math.max(0, dimScrollOffset - 1);
                    layoutDimChips();
                    return true;
                }

                if (dimCanRight && mouseX >= dimRightX && mouseX < dimRightX + 12 && mouseY >= dimBarY && mouseY < dimBarY + 16) {
                    dimScrollOffset++;
                    layoutDimChips();
                    return true;
                }

                // Dimension chips
                for (DimChip c : dimChips) {
                    if (c.hit(mouseX, mouseY)) {
                        confirmRowKey = "";
                        if (!lastDim.equals(c.dimId)) {
                            lastDim = c.dimId;
                            scroll = 0;
                            refilter();
                            layoutDimChips();
                        }
                        return true;
                    }
                }

                // List rows
                if (mouseX >= px && mouseX < px + pw && mouseY >= listTop && mouseY < listTop + space()) {
                    for (Placed p : place()) {
                        if (mouseY < p.y || mouseY >= p.y + p.h)
                            continue;

                        if (p.entry.header()) {
                            confirmRowKey = "";
                            String fk = lastTab + ":" + activeView() + ":" + p.entry.key;

                            if (!folded.remove(fk))
                                folded.add(fk);

                            refilter();
                            return true;
                        }

                        int[] bt = rowButtons(p);
                        int killX = bt[0], tpX = bt[1], findX = bt[2], by = bt[3], kw = bt[4], twBtn = bt[5], fw = bt[6], bh = bt[7];

                        if (mouseY >= by && mouseY < by + bh) {
                            if (killX >= 0 && mouseX >= killX && mouseX < killX + kw) {
                                killRowClicked(p.entry.row);
                                return true;
                            }

                            if (mouseX >= tpX && mouseX < tpX + twBtn) {
                                sendLocate(p.entry.row, true);
                                return true;
                            }

                            if (mouseX >= findX && mouseX < findX + fw) {
                                sendLocate(p.entry.row, false);
                                return true;
                            }
                        }

                        // Clicked a row outside its Confirm? button -> cancel inline confirm.
                        confirmRowKey = "";
                        return true;
                    }
                }
            }
        }

        // Any click away cancels inline confirm.
        confirmRowKey = "";
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (settingsOpen) {
                settingsOpen = false;
                rebuildWidgets();
                return true;
            }

            if (killAllPopupOpen) {
                killAllPopupOpen = false;
                return true;
            }

            if (!confirmRowKey.isEmpty()) {
                confirmRowKey = "";
                return true;
            }
        }

        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- settings (own GUI scale, same as the Data Workbench's) ----

    private static final String GEAR_LABEL = "Scale";
    private static boolean settingsOpen;
    private Button gear;
    private ScaleSlider scaleSlider;
    private int sX, sY, sW, sH;

    private int gearW() {
        return font.width(GEAR_LABEL) + 10;
    }

    private static List<Integer> scaleChoices() {
        List<Integer> out = new ArrayList<>(List.of(HologramEditorScale.AUTO, 0));
        int max = Math.min(EntityMonitorPrefs.MAX_SCALE, Math.max(1, HologramEditorScale.windowMax()));

        for (int i = 1; i <= max; i++)
            out.add(i);

        return out;
    }

    private static String scaleLabel(int pref) {
        Minecraft mc = Minecraft.getInstance();

        if (pref == HologramEditorScale.AUTO)
            return "Auto (" + HologramEditorScale.workbenchAuto() + ")";

        if (pref == 0)
            return "Game (" + mc.getWindow().calculateScale(mc.options.guiScale().get(), mc.isEnforceUnicode()) + ")";

        return Integer.toString(pref);
    }

    private final class ScaleSlider extends net.minecraft.client.gui.components.AbstractSliderButton {
        private final List<Integer> choices = scaleChoices();

        ScaleSlider(int x, int y, int w) {
            super(x, y, w, 20, Component.empty(), 0);
            int i = Math.max(0, choices.indexOf(EntityMonitorPrefs.guiScale()));
            value = choices.size() < 2 ? 0 : (double) i / (choices.size() - 1);
            updateMessage();
        }

        int pick() {
            return choices.get((int) Math.round(value * (choices.size() - 1)));
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.literal("GUI scale: " + scaleLabel(pick())));
        }

        @Override
        protected void applyValue() {
            value = choices.size() < 2 ? 0 : (double) Math.round(value * (choices.size() - 1)) / (choices.size() - 1);
        }

        @Override
        public void onRelease(double mouseX, double mouseY) {
            super.onRelease(mouseX, mouseY);
            commitScale(pick());
        }

        @Override
        public boolean keyPressed(int key, int scan, int mods) {
            boolean r = super.keyPressed(key, scan, mods);

            if (r)
                commitScale(pick());

            return r;
        }
    }

    private void commitScale(int pref) {
        if (pref == EntityMonitorPrefs.guiScale())
            return;

        EntityMonitorPrefs.setGuiScale(pref);
        HologramEditorScale.apply();
    }

    private void initSettings() {
        gear = Button.builder(Component.literal(GEAR_LABEL), b -> {
                    settingsOpen = !settingsOpen;
                    rebuildWidgets();
                }).bounds(px + pw - gearW(), top, gearW(), 14)
                .tooltip(Tooltip.create(Component.literal("Tick Monitor settings: GUI scale (" + scaleLabel(EntityMonitorPrefs.guiScale()) + ")")))
                .build();
        addRenderableWidget(gear);
        scaleSlider = null;

        if (!settingsOpen)
            return;

        sW = Math.min(190, pw);
        sH = 74;
        sX = px + pw - sW;
        sY = top + 16;
        scaleSlider = new ScaleSlider(sX + 6, sY + 18, sW - 12);
        addWidget(scaleSlider);
    }

    private void renderSettings(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (!settingsOpen || scaleSlider == null)
            return;

        g.pose().pushPose();
        g.pose().translate(0, 0, 450);
        g.fill(sX - 1, sY - 1, sX + sW + 1, sY + sH + 1, 0xFF7A8AA0);
        g.fill(sX, sY, sX + sW, sY + sH, 0xF0181C24);
        g.drawString(font, "Tick Monitor settings", sX + 6, sY + 6, 0xFFFFFF);
        scaleSlider.render(g, mouseX, mouseY, partialTick);
        List<FormattedCharSequence> help = font.split(Component.literal(
                "Only this screen. Game = the game's GUI scale, Auto = biggest that fits."), sW - 12);

        for (int i = 0; i < Math.min(3, help.size()); i++)
            g.drawString(font, help.get(i), sX + 6, sY + 44 + i * 10, 0x9AA3B0);

        g.pose().popPose();
    }

    private boolean clickSettings(double mouseX, double mouseY, int button) {
        if (gear != null && gear.isMouseOver(mouseX, mouseY))
            return false;

        if (mouseX >= sX && mouseX < sX + sW && mouseY >= sY && mouseY < sY + sH) {
            if (scaleSlider != null && scaleSlider.mouseClicked(mouseX, mouseY, button)) {
                setFocused(scaleSlider);

                if (button == 0)
                    setDragging(true);
            }

            return true;
        }

        settingsOpen = false;
        rebuildWidgets();
        return true;
    }

    // ---- dev test hooks (package/dev check use only) ----

    public int devTab() {
        return lastTab;
    }

    public void devSetTab(int tab) {
        lastTab = tab;
        scroll = 0;
        confirmRowKey = "";
        killAllPopupOpen = false;
        refilter();
        rebuildWidgets();
    }

    public void devSetView(int view) {
        lastView = view;
        scroll = 0;
        confirmRowKey = "";
        refilter();
        rebuildWidgets();
    }

    public void devSetDim(String dim) {
        lastDim = dim == null ? "" : dim;
        scroll = 0;
        refilter();
        layoutDimChips();
    }

    public boolean devFreeze() {
        return freezeOrder;
    }

    public void devSetFreeze(boolean f) {
        freezeOrder = f;
        rebuildWidgets();
    }

    public void devClickResort() {
        resortNow();
    }

    public void devSetKeepNamed(boolean k) {
        keepNamed = k;
        rebuildWidgets();
    }

    public long devSnapSeq() {
        return lastAppliedSeq;
    }

    public JsonObject devSnapshot() {
        return snap;
    }

    public List<String> devRowKeys() {
        List<String> out = new ArrayList<>();

        for (Entry e : entries)
            if (!e.header())
                out.add(e.row.key);

        return out;
    }

    public Map<String, Integer> devRowYs() {
        Map<String, Integer> out = new LinkedHashMap<>();

        for (Placed p : place())
            if (!p.entry.header())
                out.put(p.entry.row.key, p.y);

        return out;
    }

    public int devScroll() {
        return scroll;
    }

    public void devSetScroll(int s) {
        scroll = Math.max(0, Math.min(maxScroll(), s));
    }

    public boolean devToggleFold(String dim) {
        String fk = lastTab + ":" + activeView() + ":" + dim;
        boolean nowFolded;

        if (!folded.remove(fk)) {
            folded.add(fk);
            nowFolded = true;
        } else {
            nowFolded = false;
        }

        refilter();
        return nowFolded;
    }

    public boolean devIsFolded(String dim) {
        return folded.contains(lastTab + ":" + activeView() + ":" + dim);
    }

    public boolean devClickRowButton(String keySubstring, String which) {
        for (Placed p : place()) {
            if (p.entry.header())
                continue;

            if (keySubstring != null && !keySubstring.isEmpty() && !p.entry.row.key.contains(keySubstring))
                continue;

            int[] bt = rowButtons(p);
            int x = switch (which) {
                case "kill" -> bt[0] >= 0 ? bt[0] + bt[4] / 2 : -1;
                case "tp" -> bt[1] + bt[5] / 2;
                case "find" -> bt[2] + bt[6] / 2;
                default -> -1;
            };

            if (x < 0)
                return false;

            mouseClicked(x, bt[3] + bt[7] / 2.0, 0);
            return true;
        }

        return false;
    }

    public String devConfirmRowKey() {
        return confirmRowKey;
    }

    public void devOpenKillAll() {
        openKillAllPopup();
    }

    public boolean devIsKillAllPopupOpen() {
        return killAllPopupOpen;
    }

    public void devConfirmKillAll() {
        if (killAllPopupOpen)
            mouseClicked(popConfirmX + popConfirmW / 2.0, popConfirmY + popConfirmH / 2.0, 0);
    }

    public void devCancelKillAll() {
        if (killAllPopupOpen)
            keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0);
    }

    public boolean devClickClearHighlight() {
        if (clearW <= 0)
            return false;

        return mouseClicked(clearX + clearW / 2.0, clearY + clearH / 2.0, 0);
    }

    /** Returns any layout overlap or out-of-bounds clipping issues across top tabs, toolbar widgets, and dim chips. */
    public List<String> devLayoutProblems() {
        List<String> problems = new ArrayList<>();
        layoutTopTabs();
        layoutDimChips();

        // Top tabs must fit inside [px, px + pw - gearW()] without overlapping each other or Scale button.
        int gearLeft = gear != null ? gear.getX() : px + pw;

        for (int i = 0; i < topTabs.size(); i++) {
            TabBox a = topTabs.get(i);

            if (a.x < px || a.x + a.w > gearLeft)
                problems.add("topTab " + a.label + " out of bounds [" + a.x + ".." + (a.x + a.w) + "] vs gear@" + gearLeft);

            if (i + 1 < topTabs.size()) {
                TabBox b = topTabs.get(i + 1);
                if (a.x + a.w > b.x)
                    problems.add("topTab overlap " + a.label + " and " + b.label);
            }
        }

        // Dim chips must stay within [px, px + pw] without overlapping.
        for (int i = 0; i < dimChips.size(); i++) {
            DimChip a = dimChips.get(i);

            if (a.x < px || a.x + a.w > px + pw)
                problems.add("dimChip " + a.label + " out of bounds [" + a.x + ".." + (a.x + a.w) + "] vs panel [" + px + ".." + (px + pw) + "]");

            if (i + 1 < dimChips.size()) {
                DimChip b = dimChips.get(i + 1);
                if (a.x + a.w > b.x)
                    problems.add("dimChip overlap " + a.label + " and " + b.label);
            }
        }

        // Toolbar widgets must not overlap or exceed panel width.
        List<net.minecraft.client.gui.components.AbstractWidget> bar = new ArrayList<>();
        for (var w : List.of(searchBox, viewBtn, freezeBtn, resortBtn, keepBtn, killAllBtn))
            if (w != null)
                bar.add(w);

        for (int i = 0; i < bar.size(); i++) {
            var a = bar.get(i);

            if (a.getX() < px || a.getX() + a.getWidth() > px + pw + 1)
                problems.add("toolbar widget " + i + " out of bounds [" + a.getX() + ".." + (a.getX() + a.getWidth()) + "]");

            if (i + 1 < bar.size()) {
                var b = bar.get(i + 1);
                if (a.getX() + a.getWidth() > b.getX())
                    problems.add("toolbar widget overlap between " + i + " and " + (i + 1));
            }
        }

        return problems;
    }

    // ---- helpers ----

    private void setStatus(String text, boolean ok) {
        status = text;
        statusOk = ok;
    }

    private String fit(String s, int w) {
        return WorkbenchUi.fit(font, s, Math.max(8, w));
    }

    private static String str(JsonObject o, String key, String def) {
        return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : def;
    }

    private static int intOr(JsonObject o, String key, int def) {
        try {
            return o != null && o.has(key) ? o.get(key).getAsInt() : def;
        } catch (RuntimeException e) {
            return def;
        }
    }

    private static double dblOr(JsonObject o, String key, double def) {
        try {
            return o != null && o.has(key) ? o.get(key).getAsDouble() : def;
        } catch (RuntimeException e) {
            return def;
        }
    }

    private static JsonArray arrayOf(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonArray() ? o.getAsJsonArray(key) : new JsonArray();
    }
}
