package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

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
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Entity Monitor: how many entities tick, what they cost per tick, where the cost sits, and a Kill button, across every
 * dimension. Laid out like the {@link DataWorkbenchScreen} (same header rows, dark list panel, foldable group headers,
 * row buttons, tooltips, status line, own GUI scale). Data is JSON from {@code entitymon.EntityMonitor}, re-requested
 * every second while this screen is open (the server only measures while someone asks).
 *
 * <p>Two views: <b>Types</b> (one row per entity type per dimension) and <b>Places</b> (the costliest chunks). Kill is
 * two clicks, on a row (everything of that type, or everything in that chunk) and on the list as a whole.
 */
public class EntityMonitorScreen extends Screen {
    private static final int ROW = 20;
    private static final int GROUP_ROW = 14;
    private static final int VIEW_TYPES = 0;
    private static final int VIEW_PLACES = 1;
    private static int lastView = VIEW_TYPES;
    /** "" = every dimension. */
    private static String lastDim = "";
    private static boolean keepNamed = true;
    /** Folded dimension headers, "view:dim"; kept while the game runs. */
    private static final Set<String> folded = new HashSet<>();

    private final Screen parent;
    private JsonObject snap;
    private boolean permitted = true;
    private boolean enabled = true;
    private int level = 2;
    private boolean waiting;
    private String status = "";
    private boolean statusOk = true;
    private String query = "";
    private int scroll;
    private int ticks;
    private String armedKey = "";
    private long armedUntil;

    private record Row(String dim, JsonObject o) {
    }

    private record Entry(String key, String title, String right, Row row) {
        boolean header() {
            return row == null;
        }
    }

    private record Placed(Entry entry, int y, int h) {
    }

    private final List<Entry> entries = new ArrayList<>();
    private final List<Row> shown = new ArrayList<>();
    private int px, pw, top, contentTop, contentBottom, listTop;
    private Button killAll;
    private int killAllW;

    public EntityMonitorScreen(Screen parent) {
        super(Component.literal("Entity Monitor"));
        this.parent = parent;
        settingsOpen = false;
    }

    public static void open(Screen parent) {
        Minecraft.getInstance().setScreen(new EntityMonitorScreen(parent));
    }

    /** Network entry point (client thread). */
    public static void receive(String json) {
        if (Minecraft.getInstance().screen instanceof EntityMonitorScreen screen)
            screen.accept(JsonParser.parseString(json).getAsJsonObject());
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
        waiting = false;
        enabled = !json.has("enabled") || json.get("enabled").getAsBoolean();
        permitted = !json.has("permitted") || json.get("permitted").getAsBoolean();
        level = intOr(json, "level", 2);

        if (!enabled) {
            snap = null;
            setStatus("The Entity Monitor is turned off on this server.", false);
        }
        else if (!permitted) {
            snap = null;
            setStatus("Needs permission level " + level + " (op).", false);
        }
        else {
            if (json.has("snapshot") && json.get("snapshot").isJsonObject())
                snap = json.getAsJsonObject("snapshot");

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
        rebuildWidgets();
    }

    @Override
    public void tick() {
        super.tick();

        if (ticks++ % 20 == 0) {
            send(EntityMonitorNetwork.SNAPSHOT, new JsonObject());

            if (snap == null && status.isEmpty())
                setStatus("Measuring... the first numbers take about 2 seconds.", true);
        }
    }

    // ---- model ----

    private JsonArray dims() {
        return snap != null && snap.has("dims") ? snap.getAsJsonArray("dims") : new JsonArray();
    }

    private double mspt() {
        return snap == null || !snap.has("mspt") ? 0 : snap.get("mspt").getAsDouble();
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

    private static String entityName(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl == null ? id : BuiltInRegistries.ENTITY_TYPE.getOptional(rl).map(t -> t.getDescription().getString())
                .orElseGet(() -> DataWorkbenchNames.words(rl.getPath()));
    }

    private static final Map<String, ItemStack> ICONS = new HashMap<>();

    private static ItemStack iconFor(String id) {
        return ICONS.computeIfAbsent(id, k -> {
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
            if (type != null && minecraft.level != null && type.create(minecraft.level) instanceof LivingEntity living) {
                models.put(id, living);
                return living;
            }
        } catch (RuntimeException e) {
            // A modded type that cannot be built outside the world: fall back to its icon.
        }

        noModel.add(id);
        return null;
    }

    /** The mob's own model when it has one (shrunk to fit the 16 px slot), else its spawn egg or a stand-in item. */
    private void icon(GuiGraphics g, String id, int x, int y) {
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

        g.renderItem(iconFor(id), x, y);
    }

    private boolean matches(String haystack) {
        for (String w : query.toLowerCase(Locale.ROOT).trim().split("\\s+"))
            if (!w.isEmpty() && !haystack.toLowerCase(Locale.ROOT).contains(w))
                return false;

        return true;
    }

    private static String where(JsonObject c) {
        return "x " + (c.get("cx").getAsInt() * 16 + 8) + ", z " + (c.get("cz").getAsInt() * 16 + 8);
    }

    private static String topNames(JsonObject c) {
        List<String> parts = new ArrayList<>();

        for (JsonElement e : c.getAsJsonArray("top"))
            parts.add(entityName(e.getAsJsonArray().get(0).getAsString()) + " x" + e.getAsJsonArray().get(1).getAsInt());

        return String.join(", ", parts);
    }

    private void refilter() {
        entries.clear();
        shown.clear();
        int view = lastView;

        for (JsonElement de : dims()) {
            JsonObject d = de.getAsJsonObject();
            String dim = str(d, "dim", "");

            if (!lastDim.isEmpty() && !dim.equals(lastDim))
                continue;

            List<Row> rows = new ArrayList<>();

            for (JsonElement e : d.getAsJsonArray(view == VIEW_TYPES ? "types" : "chunks")) {
                JsonObject o = e.getAsJsonObject();
                String hay = view == VIEW_TYPES
                        ? entityName(str(o, "type", "")) + " " + str(o, "type", "") + " " + DataWorkbenchNames.mod(DataWorkbenchNames.namespace(str(o, "type", "")))
                        : where(o) + " " + topNames(o);

                if (matches(hay))
                    rows.add(new Row(dim, o));
            }

            if (rows.isEmpty() && !query.isBlank())
                continue;

            String right = intOr(d, "ticking", 0) + " ticking, " + ms(d.get("ms").getAsDouble());
            entries.add(new Entry(dim, dimName(dim), right, null));
            shown.addAll(rows);

            if (!folded.contains(view + ":" + dim))
                for (Row r : rows)
                    entries.add(new Entry(dim, "", "", r));
        }

        int max = maxScroll();
        scroll = Math.max(0, Math.min(scroll, max));
    }

    private static String ms(double v) {
        return String.format(Locale.ROOT, v >= 10 ? "%.1f ms" : "%.2f ms", v);
    }

    private static int heat(double ms) {
        return ms >= 2 ? 0xFF6060 : ms >= 0.5 ? 0xFFC060 : 0xA0E0A0;
    }

    // ---- widgets ----

    @Override
    protected void init() {
        pw = Math.min(width - 16, 500);
        px = (width - pw) / 2;
        top = 6;
        contentTop = top + 62;
        contentBottom = height - 30;
        listTop = contentTop + 16;

        int viewW = 66, keepW = 84, allW = 92;
        int searchW = Math.max(60, pw - viewW - keepW - allW - 6);
        double k = Math.min(1.0, (pw - searchW - 6) / (double) (viewW + keepW + allW));
        viewW = (int) (viewW * k);
        keepW = (int) (keepW * k);
        allW = pw - searchW - 6 - viewW - keepW;
        killAllW = allW;
        int y = top + 14;

        EditBox search = new EditBox(font, px, y, searchW, 18, Component.literal("Search"));
        search.setMaxLength(100);
        search.setValue(query);
        search.setHint(Component.literal(lastView == VIEW_TYPES ? "filter by entity or mod" : "filter by place or entity").withStyle(ChatFormatting.DARK_GRAY));
        search.setResponder(v -> {
            query = v;
            scroll = 0;
            armedUntil = 0;
            refilter();
        });
        addRenderableWidget(search);
        int x = px + searchW + 2;

        addRenderableWidget(Button.builder(Component.literal(fit("View: " + (lastView == VIEW_TYPES ? "Types" : "Places"), viewW - 6)), b -> {
                    lastView = lastView == VIEW_TYPES ? VIEW_PLACES : VIEW_TYPES;
                    scroll = 0;
                    armedUntil = 0;
                    refilter();
                    rebuildWidgets();
                }).bounds(x, y, viewW, 18)
                .tooltip(Tooltip.create(Component.literal("Types: what kind of entity costs the most. Places: which chunks cost the most, with coordinates and a teleport button.")))
                .build());
        x += viewW + 2;

        addRenderableWidget(Button.builder(Component.literal(fit("Keep named: " + (keepNamed ? "on" : "off"), keepW - 6)), b -> {
                    keepNamed = !keepNamed;
                    rebuildWidgets();
                }).bounds(x, y, keepW, 18)
                .tooltip(Tooltip.create(Component.literal(
                        "On: Kill spares entities with a custom name, tamed pets and leashed animals. Players are never removed.")))
                .build());
        x += keepW + 2;

        killAll = Button.builder(Component.literal(killAllLabel()), b -> killAllClicked()).bounds(x, y, allW, 18)
                .tooltip(Tooltip.create(Component.literal(!permitted ? "Needs op"
                        : "Remove everything the list below shows (the dimension tab and the search apply). Click twice to confirm.")))
                .build();
        addRenderableWidget(killAll);

        // Dimension tabs: All, then one per loaded dimension.
        int n = dims().size();
        int ty = top + 38;
        int tabW = Math.min(90, (pw - 2 * n) / (n + 1));
        List<String> ids = new ArrayList<>();
        ids.add("");

        for (JsonElement e : dims())
            ids.add(str(e.getAsJsonObject(), "dim", ""));

        for (int i = 0; i < ids.size(); i++) {
            String id = ids.get(i);
            Button tab = Button.builder(Component.literal(fit(id.isEmpty() ? "All" : dimName(id), tabW - 6)), b -> {
                        lastDim = id;
                        scroll = 0;
                        armedUntil = 0;
                        refilter();
                        rebuildWidgets();
                    }).bounds(px + i * (tabW + 2), ty, tabW, 18)
                    .tooltip(Tooltip.create(Component.literal(id.isEmpty() ? "Every dimension" : dimName(id) + "  " + id)))
                    .build();
            tab.active = !id.equals(lastDim);
            addRenderableWidget(tab);
        }

        if (!ids.contains(lastDim))
            lastDim = "";

        initSettings();
        refilter();
    }

    private String killAllLabel() {
        return armedFor("all") ? "Confirm (" + shown.size() + ")" : "Kill all (" + shown.size() + ")";
    }

    private boolean armedFor(String key) {
        return armedKey.equals(key) && System.currentTimeMillis() < armedUntil;
    }

    // ---- kill ----

    private JsonObject target(Row r) {
        JsonObject t = new JsonObject();
        t.addProperty("dim", r.dim);

        if (lastView == VIEW_TYPES)
            t.addProperty("type", str(r.o, "type", ""));
        else {
            t.addProperty("cx", r.o.get("cx").getAsInt());
            t.addProperty("cz", r.o.get("cz").getAsInt());
        }

        return t;
    }

    private static String keyOf(Row r) {
        return r.dim + "|" + (r.o.has("type") ? str(r.o, "type", "") : r.o.get("cx").getAsInt() + "," + r.o.get("cz").getAsInt());
    }

    private void sendKill(List<Row> rows) {
        if (!permitted || waiting || rows.isEmpty())
            return;

        JsonObject body = new JsonObject();
        JsonArray targets = new JsonArray();
        rows.forEach(r -> targets.add(target(r)));
        body.add("targets", targets);
        body.addProperty("keepNamed", keepNamed);
        waiting = true;
        setStatus("Removing...", true);
        send(EntityMonitorNetwork.KILL, body);
    }

    private void killRow(Row r) {
        String key = lastView + keyOf(r);

        if (!armedFor(key)) {
            armedKey = key;
            armedUntil = System.currentTimeMillis() + 3000;
            return;
        }

        armedUntil = 0;
        sendKill(List.of(r));
    }

    private void killAllClicked() {
        if (!armedFor("all")) {
            armedKey = "all";
            armedUntil = System.currentTimeMillis() + 4000;
            setStatus("Click Confirm to remove everything in the list (" + shown.size() + " rows).", true);
            return;
        }

        armedUntil = 0;
        sendKill(new ArrayList<>(shown));
    }

    private void teleport(Row r) {
        if (!permitted)
            return;

        JsonObject body = new JsonObject();
        body.addProperty("dim", r.dim);
        body.addProperty("cx", r.o.get("cx").getAsInt());
        body.addProperty("cz", r.o.get("cz").getAsInt());
        send(EntityMonitorNetwork.TELEPORT, body);
    }

    // ---- list layout ----

    private int heightOf(Entry e) {
        return e.header() ? GROUP_ROW : ROW;
    }

    private int space() {
        return contentBottom - 10 - listTop;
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

    /** Buttons of a row, right to left: {killX, tpX (or -1), y, w, h}. */
    private int[] buttons(Placed p) {
        int kw = 34, tw = 22, h = 14;
        int killX = px + pw - kw - 2;
        int tpX = lastView == VIEW_PLACES ? killX - tw - 3 : -1;
        return new int[]{killX, tpX, p.y + 3, kw, tw, h};
    }

    // ---- rendering ----

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.drawString(font, "Entity Monitor", px, top + 2, 0xFFFFFF);
        String right = snap == null ? "" : "average of the last " + (snap.has("window") ? snap.get("window").getAsInt() / 20.0 : 2) + " s";
        g.drawString(font, right, px + pw - gearW() - 4 - font.width(right), top + 2, 0x808080);

        if (killAll != null) {
            killAll.setMessage(Component.literal(fit(killAllLabel(), killAllW - 6)));
            killAll.active = permitted && enabled && !shown.isEmpty() && !waiting;
        }

        renderSummary(g);
        renderList(g, mouseX, mouseY);

        List<FormattedCharSequence> lines = font.split(Component.literal(waiting ? "Working..." : status), Math.max(60, pw));

        for (int i = 0; i < Math.min(2, lines.size()); i++)
            g.drawString(font, lines.get(i), px, height - 26 + i * 10, statusOk ? 0xA0E0A0 : 0xFF8080);

        renderSettings(g, mouseX, mouseY, partialTick);
    }

    private void renderSummary(GuiGraphics g) {
        if (snap == null) {
            g.drawString(font, enabled && permitted ? "Waiting for the server..." : "", px, contentTop + 2, 0xA0A0A0);
            return;
        }

        double ms = 0;
        long ticking = 0, loaded = 0;

        for (JsonElement e : dims()) {
            JsonObject d = e.getAsJsonObject();

            if (!lastDim.isEmpty() && !str(d, "dim", "").equals(lastDim))
                continue;

            ms += d.get("ms").getAsDouble();
            ticking += d.get("ticking").getAsLong();
            loaded += d.get("loaded").getAsLong();
        }

        double mspt = mspt();
        double pct = mspt <= 0 ? 0 : ms / mspt * 100;
        String text = ticking + " ticking of " + loaded + " loaded  ·  " + ms(ms) + " per tick  ·  " + Math.round(pct) + "% of the " + ms(mspt) + " tick";
        g.drawString(font, fit(text, pw), px, contentTop + 1, heat(ms));
        int bw = (int) (pw * Math.min(1.0, pct / 100));
        g.fill(px, contentTop + 12, px + pw, contentTop + 14, 0x40FFFFFF);
        g.fill(px, contentTop + 12, px + Math.max(1, bw), contentTop + 14, 0xFF000000 | heat(ms));
    }

    private void renderList(GuiGraphics g, int mouseX, int mouseY) {
        g.fill(px - 2, listTop - 2, px + pw + 2, contentBottom + 2, 0x80000000);
        scroll = Math.max(0, Math.min(scroll, maxScroll()));

        if (snap == null) {
            if (enabled && permitted)
                g.drawString(font, "Measuring... open for a moment while the server samples entity ticks.", px + 2, listTop + 2, 0xA0A0A0);

            return;
        }

        if (entries.isEmpty()) {
            g.drawString(font, query.isBlank() ? "No entities ticked in this window." : "No match. Clear the search.", px + 2, listTop + 2, 0xA0E0A0);
            return;
        }

        double mspt = mspt();
        List<Component> tip = null;
        int rowIndex = 0;

        for (Placed p : place()) {
            Entry e = p.entry;

            if (e.header()) {
                boolean over = mouseX >= px && mouseX < px + pw && mouseY >= p.y && mouseY < p.y + p.h;
                g.fill(px - 1, p.y, px + pw + 1, p.y + p.h - 1, over ? 0x704A5A70 : 0x60303A4A);
                g.fill(px - 1, p.y + p.h - 1, px + pw + 1, p.y + p.h, 0x40FFFFFF);
                String arrow = folded.contains(lastView + ":" + e.key) ? "▸ " : "▾ ";
                int rw = font.width(e.right);
                g.drawString(font, fit(arrow + e.title, pw - rw - 10), px + 2, p.y + 3, 0xFFFFFF);
                g.drawString(font, e.right, px + pw - rw - 2, p.y + 3, 0xA0A8B8);
                rowIndex = 0;
                continue;
            }

            Row r = e.row;
            JsonObject o = r.o;
            boolean types = lastView == VIEW_TYPES;
            int[] bt = buttons(p);
            boolean rowHover = mouseX >= px && mouseX < px + pw && mouseY >= p.y && mouseY < p.y + p.h;
            double rowMs = o.get("ms").getAsDouble();
            int count = o.get("count").getAsInt();

            if (rowIndex++ % 2 == 1)
                g.fill(px - 1, p.y, px + pw + 1, p.y + p.h, 0x14FFFFFF);

            if (rowHover)
                g.fill(px - 1, p.y, px + pw + 1, p.y + p.h, 0x30FFFFFF);

            JsonArray topTypes = types ? null : o.getAsJsonArray("top");
            String typeId = types ? str(o, "type", "")
                    : topTypes.isEmpty() ? "" : topTypes.get(0).getAsJsonArray().get(0).getAsString();

            icon(g, typeId, px + 1, p.y + 2);

            int pctNum = mspt <= 0 ? 0 : (int) Math.round(rowMs / mspt * 100);
            int leftEdge = bt[1] >= 0 ? bt[1] : bt[0];
            int kx = tag(g, ms(rowMs), leftEdge - 4, p.y + 1, heat(rowMs));
            kx = tag(g, pctNum + "%", kx - 2, p.y + 1, 0x9FC8E8);
            int tx = px + 21, tw = kx - 4 - tx;
            String title = types ? entityName(typeId) + "  x" + count : where(o) + "  ·  " + count + " ticking";
            g.drawString(font, fit(title, tw), tx, p.y + 1, 0xFFFFFF);
            String sub = types
                    ? DataWorkbenchNames.mod(DataWorkbenchNames.namespace(typeId)) + "  ·  about "
                            + String.format(Locale.ROOT, "%.0f", rowMs / Math.max(1, count) * 1000) + " µs each"
                    : topNames(o);
            g.drawString(font, fit(sub, leftEdge - 4 - tx), tx, p.y + 10, 0x909090);

            String key = lastView + keyOf(r);
            boolean armed = armedFor(key);
            boolean ok = permitted && !waiting;
            boolean overKill = mouseX >= bt[0] && mouseX < bt[0] + bt[3] && mouseY >= bt[2] && mouseY < bt[2] + bt[5];
            boolean overTp = bt[1] >= 0 && mouseX >= bt[1] && mouseX < bt[1] + bt[4] && mouseY >= bt[2] && mouseY < bt[2] + bt[5];
            int fill = !ok ? 0xFF303030 : armed ? (overKill ? 0xFFB04040 : 0xFF8A3030) : overKill ? 0xFF7A5A5A : 0xFF5A4444;
            g.fill(bt[0], bt[2], bt[0] + bt[3], bt[2] + bt[5], fill);
            g.renderOutline(bt[0], bt[2], bt[3], bt[5], ok ? armed ? 0xFFFF8080 : 0xFFC09090 : 0xFF505050);
            g.drawCenteredString(font, armed ? "Sure?" : "Kill", bt[0] + bt[3] / 2, bt[2] + 3, ok ? 0xFFFFFF : 0x808080);

            if (bt[1] >= 0) {
                g.fill(bt[1], bt[2], bt[1] + bt[4], bt[2] + bt[5], !ok ? 0xFF303030 : overTp ? 0xFF6A8A5A : 0xFF4A5A44);
                g.renderOutline(bt[1], bt[2], bt[4], bt[5], ok ? 0xFFA0C090 : 0xFF505050);
                g.drawCenteredString(font, "Tp", bt[1] + bt[4] / 2, bt[2] + 3, ok ? 0xFFFFFF : 0x808080);
            }

            if (overKill)
                tip = lines(
                        armed ? "Click again to remove" : "Kill " + (types ? entityName(typeId) : "everything in this chunk"),
                        armed ? 0xFF8080 : 0xFFFFFF,
                        types ? "Removes every " + entityName(typeId) + " in " + dimName(r.dim) + " (no drops, no XP)."
                                : "Removes every entity in this chunk of " + dimName(r.dim) + " (no drops, no XP).",
                        keepNamed ? "Named, tamed and leashed ones stay." : "Named, tamed and leashed ones go too.");
            else if (overTp)
                tip = lines("Teleport here", 0xFFFFFF, "Moves you to the middle of this chunk in " + dimName(r.dim) + ".");
            else if (rowHover && tip == null) {
                if (types)
                    tip = lines(entityName(typeId), 0xFFFFFF, "From: " + DataWorkbenchNames.mod(DataWorkbenchNames.namespace(typeId)),
                            "In: " + dimName(r.dim), "Ticking now: " + count, "Cost: " + ms(rowMs) + " per tick (" + pctNum + "% of the tick)", typeId);
                else
                    tip = lines(where(o) + "  (chunk " + o.get("cx").getAsInt() + ", " + o.get("cz").getAsInt() + ")", 0xFFFFFF,
                            "In: " + dimName(r.dim), "Ticking: " + count, "Cost: " + ms(rowMs) + " per tick (" + pctNum + "% of the tick)",
                            "Mostly: " + topNames(o));
            }
        }

        int total = shown.size();
        String foot = total + " rows" + (lastView == VIEW_TYPES ? "" : " (the costliest chunks per dimension)")
                + (entries.size() > place().size() ? "  ·  scroll for more" : "");
        g.drawString(font, fit(foot, pw - 4), px + 1, contentBottom - 8, 0x808080);

        if (tip != null)
            drawTip(g, tip, mouseX, mouseY);
    }

    private static List<Component> lines(String title, int color, String... rest) {
        List<Component> out = new ArrayList<>();
        out.add(Component.literal(title).withColor(color));

        for (String s : rest)
            if (s != null && !s.isEmpty())
                out.add(Component.literal(s).withColor(0xC0C0C0));

        return out;
    }

    private void drawTip(GuiGraphics g, List<Component> tip, int mouseX, int mouseY) {
        int w = Math.max(150, Math.min(260, width / 3));
        List<FormattedCharSequence> out = new ArrayList<>();

        for (Component c : tip)
            out.addAll(font.split(c, w));

        g.renderTooltip(font, out, mouseX, mouseY);
    }

    /** A small coloured tag right-aligned at {@code right}; returns its left edge. */
    private int tag(GuiGraphics g, String text, int right, int y, int color) {
        int w = font.width(text) + 6;
        int x = right - w;
        g.fill(x, y, x + w, y + 11, 0x38000000 | (color & 0xFFFFFF));
        g.renderOutline(x, y, w, 11, 0xA0000000 | (color & 0xFFFFFF));
        g.drawString(font, text, x + 3, y + 2, color, false);
        return x;
    }

    // ---- input ----

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll = Math.max(0, Math.min(maxScroll(), scroll - (int) Math.signum(scrollY) * 3));
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (settingsOpen && clickSettings(mouseX, mouseY, button))
            return true;

        if (button == 0 && mouseX >= px && mouseX < px + pw && mouseY >= listTop && mouseY < listTop + space()) {
            for (Placed p : place()) {
                if (mouseY < p.y || mouseY >= p.y + p.h)
                    continue;

                if (p.entry.header()) {
                    String key = lastView + ":" + p.entry.key;

                    if (!folded.remove(key))
                        folded.add(key);

                    refilter();
                    return true;
                }

                int[] bt = buttons(p);

                if (mouseY >= bt[2] && mouseY < bt[2] + bt[5]) {
                    if (mouseX >= bt[0] && mouseX < bt[0] + bt[3]) {
                        if (permitted && !waiting)
                            killRow(p.entry.row);

                        return true;
                    }

                    if (bt[1] >= 0 && mouseX >= bt[1] && mouseX < bt[1] + bt[4]) {
                        teleport(p.entry.row);
                        return true;
                    }
                }
            }
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- settings (own GUI scale, same as the Data Workbench's but saved on its own) ----

    private static final String GEAR_LABEL = "Scale";
    /** Kept across the resize a scale change causes, so the panel stays open while trying scales. */
    private static boolean settingsOpen;
    private Button gear;
    private ScaleSlider scaleSlider;
    private int sX, sY, sW, sH;

    private int gearW() {
        return font.width(GEAR_LABEL) + 10;
    }

    /** Choices on the slider: Auto, Game, then every fixed scale the window allows. */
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

    /** Snaps to one choice; the scale is applied on release (a resize mid-drag would rebuild the slider under the mouse). */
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
            // Snap so the knob sits on a choice.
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
                }).bounds(px + pw - gearW(), top - 2, gearW(), 14)
                .tooltip(Tooltip.create(Component.literal("Entity Monitor settings: GUI scale (" + scaleLabel(EntityMonitorPrefs.guiScale()) + ")")))
                .build();
        addRenderableWidget(gear);
        scaleSlider = null;

        if (!settingsOpen)
            return;

        sW = Math.min(190, pw);
        sH = 74;
        sX = px + pw - sW;
        sY = top + 14;
        scaleSlider = new ScaleSlider(sX + 6, sY + 18, sW - 12);
        // Not a renderable: drawn over the panel in renderSettings, after everything else.
        addWidget(scaleSlider);
    }

    private void renderSettings(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (!settingsOpen || scaleSlider == null)
            return;

        g.pose().pushPose();
        g.pose().translate(0, 0, 450);
        g.fill(sX - 1, sY - 1, sX + sW + 1, sY + sH + 1, 0xFF7A8AA0);
        g.fill(sX, sY, sX + sW, sY + sH, 0xF0181C24);
        g.drawString(font, "Entity Monitor settings", sX + 6, sY + 6, 0xFFFFFF);
        scaleSlider.render(g, mouseX, mouseY, partialTick);
        List<FormattedCharSequence> help = font.split(Component.literal(
                "Only this screen. Game = the game's GUI scale, Auto = biggest that fits."), sW - 12);

        for (int i = 0; i < Math.min(3, help.size()); i++)
            g.drawString(font, help.get(i), sX + 6, sY + 44 + i * 10, 0x9AA3B0);

        g.pose().popPose();
    }

    /** Clicks while the panel is open: inside goes to the slider, outside closes it (the gear still toggles). */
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

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (settingsOpen && key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            settingsOpen = false;
            rebuildWidgets();
            return true;
        }

        return super.keyPressed(key, scan, mods);
    }

    // ---- helpers ----

    private void setStatus(String text, boolean ok) {
        status = text;
        statusOk = ok;
    }

    private String fit(String s, int w) {
        return font.width(s) <= w ? s : font.plainSubstrByWidth(s, w - font.width("...")) + "...";
    }

    private static String str(JsonObject o, String key, String def) {
        return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : def;
    }

    private static int intOr(JsonObject o, String key, int def) {
        try {
            return o.has(key) ? o.get(key).getAsInt() : def;
        } catch (RuntimeException e) {
            return def;
        }
    }
}
