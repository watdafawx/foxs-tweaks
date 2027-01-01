package dev.watdafawx.foxstweaks.client.datawb;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.lwjgl.glfw.GLFW;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import dev.watdafawx.foxstweaks.client.LootNames;
import dev.watdafawx.foxstweaks.client.WorkbenchLook;
import dev.watdafawx.foxstweaks.client.WorkbenchTextBox;
import dev.watdafawx.foxstweaks.client.WorkbenchUi;
import dev.watdafawx.foxstweaks.client.search.SearchWords;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import io.github.watdafawx.foxui.KitEditBox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;

/**
 * The Loot tab: a searchable list of the server's loot tables on the left, the picked one on the right as a form, raw
 * JSON or a simulated drop preview. The form edits the table's JSON in place, so whatever it does not show survives.
 */
public final class LootPanel extends WorkbenchPanel {
    private static final String[] CATS = {"all", "entities", "blocks", "chests", "other", "edited"};
    private static final String[] CAT_LABELS = {"All", "Entities", "Blocks", "Chests", "Other", "Edited"};
    private static final int[] ROLLS = {100, 1000, 10000};
    private static final int LIST_ROW = 20, ROW = 16, HINT_ROW = 16;
    private static final int MAX_TEXT = 200_000;
    private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private enum View {
        FORM, JSON, PREVIEW
    }

    private enum Kind {
        POOL, ENTRY, ADD_POOL, NOTE
    }

    private record Row(Kind kind, JsonObject obj, JsonArray parent, int depth, String key, String text, int color) {
        static Row note(String text, int color) {
            return new Row(Kind.NOTE, null, null, 0, "", text, color);
        }
    }

    /** A row placed on screen, with what to draw beside its widgets. */
    private record Placed(Row row, int y) {
    }

    private static LootPanel current;

    // The table list.
    private String query = "";
    private int queryTicks = -1;
    private int cat;
    private boolean dropsOnly;
    private final List<JsonObject> rows = new ArrayList<>();
    private int total = -1;
    private boolean listWaiting;
    private int listScroll;

    // The picked table.
    private String selected = "";
    private JsonObject table;
    private String loaded = "";
    private boolean ours;
    private String source = "";
    private String pack = "";
    private final List<String> warnings = new ArrayList<>();
    private boolean tableWaiting, tableFailed;
    private View view = View.FORM;
    private int formScroll;
    private String jsonText = "";
    private final Map<JsonObject, Map<String, String>> bad = new IdentityHashMap<>();
    private final Map<JsonObject, String[]> counts = new IdentityHashMap<>();
    private final Map<JsonObject, Map<String, String>> otherNames = new IdentityHashMap<>();

    // Writing.
    private boolean permitted = true;
    private JsonArray targets = new JsonArray();
    private String picked;
    private long replaceUntil;
    private String discardId = "";
    private long discardUntil;
    /** The table as it was when a write was sent; an edit made while the server reloads is kept. */
    private String sent = "";
    private boolean unsaved;

    // Preview.
    private int rollsIndex = 1;
    private boolean killer = true, tool;
    private JsonObject preview;
    private int previewTicks = -1;
    private int previewScroll;
    private boolean previewFailed;

    // Id suggestions for the box being typed in.
    private String typedKey;
    private String hintsFor = "";
    private List<LootLookup.Hint> hints = List.of();
    private int[] hintRect;
    private int tableQueryTicks = -1;

    private Item seenItem;
    private final Map<String, AbstractWidget> widgets = new LinkedHashMap<>();
    private final List<Placed> placed = new ArrayList<>();
    private final List<int[]> badges = new ArrayList<>();
    private final List<List<String>> badgeTips = new ArrayList<>();
    private int leftW, bodyY, rx, rw, formTop, formBottom, visibleRows;

    @Override
    public String id() {
        return "loot";
    }

    @Override
    public String label() {
        return "Loot";
    }

    @Override
    public String tooltip() {
        return "Loot tables of entities, blocks and containers";
    }

    // ---- layout ----

    @Override
    public void init() {
        current = this;
        widgets.clear();
        placed.clear();
        badges.clear();
        badgeTips.clear();
        int left = host.left(), width = host.contentWidth(), top = host.contentTop(), bottom = host.contentBottom();
        leftW = Math.max(120, Math.min(200, width * 32 / 100));
        bodyY = host.bodyTop();
        rx = left + leftW + 6;
        // The form's scroll mark is in the 4 px right of it.
        rw = width - leftW - 10;
        formTop = bodyY + 31;
        formBottom = bottom;
        followItem();

        EditBox search = new KitEditBox(WorkbenchLook::theme, host.font(), left, top, leftW, 18, Component.literal("Search loot tables"));
        search.setMaxLength(100);
        SearchWords.paged(search, "loot", () -> rows.stream().map(r -> LootModel.string(r, "id")).toList());
        search.setValue(query);
        search.setHint(Component.literal("search: cow, dungeon...").withStyle(ChatFormatting.DARK_GRAY));
        search.setResponder(v -> {
            if (!v.equals(query)) {
                query = v;
                queryTicks = 6;
            }
        });
        add("search", search);

        Button show = button("cat", rx, top, host.font().width("Show: Entities") + 10 + WorkbenchLook.CYCLE_W, 18, "Show: " + CAT_LABELS[cat], "Which kind of table to list", () -> {
            cat = (cat + 1) % CATS.length;
            widgets.get("cat").setMessage(Component.literal("Show: " + CAT_LABELS[cat]));
            requestList(0);
        });
        WorkbenchLook.cycle(show, "");
        Button drops = button("drops", rx, top, 56, 18, dropsOnly ? "[x] Drops" : "[ ] Drops",
                host.stack().isEmpty() ? "Pick an item above to list only the tables that drop it."
                        : "Only tables that can drop " + host.stack().getHoverName().getString(),
                () -> {
                    dropsOnly = !dropsOnly;
                    requestList(0);
                    refresh();
                });
        drops.active = dropsOnly || !host.stack().isEmpty();

        if (host.stack().getItem() instanceof BlockItem blockItem) {
            var key = blockItem.getBlock().getLootTable().location();
            Button block = button("blockTable", rx, top, host.font().width("Its block") + 10, 18, "Its block", "Open the table of what breaking " + host.stack().getHoverName().getString() + " drops",
                    () -> select(key.toString()));
            block.active = !key.toString().equals("minecraft:empty");
            host.tools(search, show, drops, block);
        }
        else
            host.tools(search, show, drops);

        if (table != null)
            initTable();
        else if (!selected.isEmpty() && !tableWaiting && !tableFailed)
            requestTable();

        if (total < 0 && !listWaiting)
            requestList(0);

        unsaved = dirty();
    }

    /** A newly picked block item opens its block's table; the drop filter follows the item. */
    private void followItem() {
        Item item = host.stack().isEmpty() ? null : host.stack().getItem();

        if (item == seenItem)
            return;

        seenItem = item;

        if (dropsOnly) {
            dropsOnly = item != null;
            total = -1;
            listWaiting = false;
        }

        if (item instanceof BlockItem blockItem && !dirty()) {
            String key = blockItem.getBlock().getLootTable().location().toString();

            if (!key.equals("minecraft:empty") && !key.equals(selected)) {
                selected = key;
                table = null;
                preview = null;
                formScroll = 0;
                replaceUntil = 0;
                tableFailed = false;
                tableWaiting = false;
            }
        }
    }

    private void initTable() {
        int x = rx + rw + 4;
        x -= 48;
        view("preview", x, 48, "Preview", View.PREVIEW, "Roll the table many times and see what comes out");
        x -= 34;
        view("json", x, 32, "JSON", View.JSON, "The whole table as text, for anything the form does not show");
        x -= 34;
        view("form", x, 32, "Form", View.FORM, "Pools and entries");

        switch (view) {
            case FORM -> initForm();
            case JSON -> initJson();
            case PREVIEW -> initPreview();
        }

        initActions();
    }

    private void view(String name, int x, int w, String label, View target, String tip) {
        WorkbenchLook.picked(button("view." + name, x, bodyY, w, 16, label, tip, () -> setView(target)), view == target);
    }

    private void initActions() {
        int y = host.actionBarY(), h = host.actionBarHeight();
        int right = host.left() + host.contentWidth();
        int x = right - 48;
        boolean replace = System.currentTimeMillis() < replaceUntil;
        Button save = WorkbenchLook.primary(button("save", x, y, 48, h, replace ? "Replace" : "Save",
                "Write a datapack file that overrides this table and reload. Global loot modifiers and LootJS scripts can still change drops.",
                this::save));
        save.active = permitted;
        x -= 40;
        button("clear", x, y, 38, h, "Clear", "Remove every pool, so it drops nothing (then Save)", this::clear).active = permitted;
        x -= 40;
        button("undo", x, y, 38, h, "Undo", "Delete the workbench's file for this table", this::undo).active = permitted && ours;
        JsonObject target = target();

        if (target != null) {
            int w = Math.min(104, Math.max(54, host.contentWidth() / 4));
            x -= w + 2;
            String label = LootModel.string(target, "label");
            button("target", x, y, w, h, WorkbenchUi.fit(host.font(), "To: " + label, w - 6),
                    label + ": " + LootModel.string(target, "hint") + ". Click to change.", () -> {
                        int i = 0;

                        for (int j = 0; j < targets.size(); j++)
                            if (targets.get(j) == target)
                                i = j;

                        picked = LootModel.string(targets.get((i + 1) % targets.size()).getAsJsonObject(), "id");
                        replaceUntil = 0;
                        refresh();
                    });
        }

        host.reserveBottomRight(right - x + 4);
    }

    private JsonObject target() {
        for (JsonElement e : targets)
            if (LootModel.string(e.getAsJsonObject(), "id").equals(picked))
                return e.getAsJsonObject();

        return null;
    }

    private void initJson() {
        int y = bodyY + 19;
        MultiLineEditBox box = new WorkbenchTextBox(host.font(), rx, y, rw + 4 - WorkbenchTextBox.BAR, formBottom - y, Component.literal("{ }"),
                Component.literal("Loot table JSON"));
        box.setValue(jsonText);
        ((WorkbenchTextBox) box).showStart();
        box.setValueListener(v -> jsonText = v);
        add("json", box);
    }

    private void initPreview() {
        int y = bodyY + 19;
        int x = rx;
        // Each as wide as the longest of its values, so none is cut and nothing moves.
        int pad = 9 + WorkbenchLook.CYCLE_W, rollsW = host.font().width("10000 rolls") + pad;
        int killerW = host.font().width("Other death") + pad, toolW = host.font().width("Bare hand") + pad;
        cycle("rolls", x, y, rollsW, 18, ROLLS[rollsIndex] + " rolls", "How many times to roll the table", () -> {
            rollsIndex = (rollsIndex + 1) % ROLLS.length;
            requestPreview();
            refresh();
        });
        x += rollsW + 2;

        if (selected.substring(selected.indexOf(':') + 1).startsWith("entities/")) {
            cycle("killer", x, y, killerW, 18, killer ? "Player kill" : "Other death", "Many drops need a player to have killed it", () -> {
                killer = !killer;
                requestPreview();
                refresh();
            });
            x += killerW + 2;
        }

        cycle("tool", x, y, toolW, 18, tool ? "Held item" : "Bare hand",
                "Roll as if broken or killed with what you hold (Silk Touch, Fortune, Looting), or with nothing", () -> {
                    tool = !tool;
                    requestPreview();
                    refresh();
                });
        x += toolW + 2;
        button("roll", x, y, Math.min(40, rx + rw + 4 - x), 18, "Roll", "Roll again", this::requestPreview);
    }

    // ---- the form ----

    private List<Row> formRows() {
        List<Row> out = new ArrayList<>();
        JsonArray pools = LootModel.array(table, "pools");

        if (pools.isEmpty())
            out.add(Row.note("No pools: this table drops nothing.", WorkbenchUi.WARN));

        for (int i = 0; i < pools.size(); i++) {
            if (!pools.get(i).isJsonObject())
                continue;

            JsonObject pool = pools.get(i).getAsJsonObject();
            out.add(new Row(Kind.POOL, pool, pools, 0, "p" + i, "Pool " + (i + 1), 0));
            entries(out, LootModel.array(pool, "entries"), 0, "e" + i);
        }

        out.add(new Row(Kind.ADD_POOL, null, null, 0, "", "", 0));
        warnings.forEach(w -> out.add(Row.note(w, WorkbenchUi.WARN)));
        String note = "Global loot modifiers and LootJS can still change drops.";

        // One row per line, so the whole note shows on a narrow screen.
        for (var line : host.font().getSplitter().splitLines(note, Math.max(60, rw - 2), net.minecraft.network.chat.Style.EMPTY))
            out.add(Row.note(line.getString(), WorkbenchUi.MUTED));

        return out;
    }

    private void entries(List<Row> out, JsonArray entries, int depth, String key) {
        for (int i = 0; i < entries.size(); i++) {
            if (!entries.get(i).isJsonObject())
                continue;

            JsonObject e = entries.get(i).getAsJsonObject();
            out.add(new Row(Kind.ENTRY, e, entries, depth, key + "." + i, "", 0));

            if (LootModel.composite(e))
                entries(out, LootModel.array(e, "children"), Math.min(3, depth + 1), key + "." + i);
        }
    }

    private void initForm() {
        List<Row> all = formRows();
        visibleRows = Math.max(1, (formBottom - formTop) / ROW);
        formScroll = Math.max(0, Math.min(formScroll, all.size() - visibleRows));

        for (int i = 0; i < visibleRows && formScroll + i < all.size(); i++) {
            Row row = all.get(formScroll + i);
            int y = formTop + i * ROW;
            placed.add(new Placed(row, y));

            switch (row.kind()) {
                case POOL -> poolRow(row, y);
                case ENTRY -> entryRow(row, y);
                case ADD_POOL -> button("addPool", rx, y, 64, 14, "+ Pool", "Another pool, rolled on its own", () -> {
                    LootModel.attach(table, "pools").add(LootModel.pool());
                    formScroll = Integer.MAX_VALUE;
                    refresh();
                });
                default -> {
                }
            }
        }
    }

    private void poolRow(Row row, int y) {
        JsonObject pool = row.obj();
        String k = row.key();
        numberBox(k + ".rolls", pool, "rolls", rx + 62, y, 40, "Times this pool is rolled: 3, or 1-3 for a random number");
        numberBox(k + ".bonus", pool, "bonus_rolls", rx + 136, y, 28, "Bonus rolls: extra rolls per point of luck");
        badge(rx + 167, y, LootModel.kept(pool));
        button(k + ".add", rx + rw - 68, y, 50, 14, "+ Entry", "Add an item to this pool", () -> {
            LootModel.attach(pool, "entries").add(LootModel.itemEntry());
            refresh();
        });
        button(k + ".del", rx + rw - 14, y, 14, 14, "x", "Remove this pool", () -> {
            row.parent().remove(pool);
            refresh();
        });
    }

    private void numberBox(String key, JsonObject owner, String field, int x, int y, int w, String tip) {
        String value = LootModel.range(owner.get(field));
        String typed = bad.getOrDefault(owner, Map.of()).get(field);
        EditBox box = box(key, x, y, w, typed != null ? typed : value == null ? "custom" : value, tip, v -> {
            var parsed = LootModel.provider(v);

            if (v.isBlank() && field.equals("bonus_rolls")) {
                owner.remove(field);
                markBad(owner, field, null);
            }
            else if (parsed != null) {
                owner.add(field, parsed);
                markBad(owner, field, null);
            }
            else
                markBad(owner, field, v);
        });

        if (value == null) {
            box.setEditable(false);
            box.setTooltip(Tooltip.create(Component.literal("A special number provider; edit it in JSON.")));
        }

        color(box, typed != null);
    }

    /** Columns of an entry row, from the right: x(12), badge(14), max, min, quality, weight. */
    private int colX(int column) {
        int right = rx + rw;
        return switch (column) {
            case 0 -> right - 12;
            case 1 -> right - 27;
            case 2 -> right - 55;
            case 3 -> right - 83;
            case 4 -> right - 107;
            default -> right - 137;
        };
    }

    private void entryRow(Row row, int y) {
        JsonObject e = row.obj();
        String k = row.key();
        int x = rx + row.depth() * 8;
        String type = LootModel.type(e);
        button(k + ".del", colX(0), y, 12, 14, "x", "Remove this entry", () -> {
            row.parent().remove(e);
            refresh();
        });
        badge(colX(1), y, LootModel.kept(e));

        if (LootModel.composite(e)) {
            button(k + ".add", colX(2), y, 26, 14, "+", "Add an item inside", () -> {
                LootModel.attach(e, "children").add(LootModel.itemEntry());
                refresh();
            });
            return;
        }

        boolean single = type.equals("item") || type.equals("tag") || type.equals("loot_table") || type.equals("empty");

        if (single)
            button(k + ".type", x, y, 32, 14, typeLabel(type), "Item, item tag, another loot table, or nothing. Click to change.", () -> {
                cycleType(e);
                refresh();
            });

        // Every entry that is not a group of others has a weight and a luck bonus.
        if (single || type.equals("dynamic")) {
            intBox(k + ".weight", e, "weight", colX(5), y, 28, 0, "Weight: how likely this entry is compared to the others (blank = 1)");
            intBox(k + ".quality", e, "quality", colX(4), y, 22, Integer.MIN_VALUE, "Quality: weight added per point of luck (blank = 0)");
        }

        if (type.equals("item") || type.equals("tag"))
            countBoxes(k, e, y);

        if (!single || type.equals("empty"))
            return;

        String field = type.equals("loot_table") ? "value" : "name";

        if (e.has(field) && !e.get(field).isJsonPrimitive())
            return;

        int bx = x + 50;
        int end = colX(5) - 3;

        if (type.equals("tag")) {
            boolean one = LootModel.flag(e, "expand");
            end -= 26;
            button(k + ".expand", end + 2, y, 24, 14, one ? "One" : "All",
                    one ? "Drops one random item of the tag (each counts with this weight)" : "Drops every item of the tag at once", () -> {
                        e.addProperty("expand", !one);
                        refresh();
                    });
        }

        String key = k + ".name";
        String value = LootModel.string(e, field);
        EditBox box = new KitEditBox(WorkbenchLook::theme, host.font(), bx, y, end - bx, 14, Component.literal("Id"));
        box.setMaxLength(200);
        // The vanilla namespace is left off so long ids fit; it is put back when typed text is stored.
        box.setValue(LootModel.bare(value));
        box.moveCursorToStart(false);
        box.setHint(Component.literal(type.equals("item") ? "item" : type.equals("tag") ? "item tag" : "loot table").withStyle(ChatFormatting.DARK_GRAY));
        box.setResponder(v -> {
            String id = LootModel.full(type.equals("tag") && v.startsWith("#") ? v.substring(1) : v);
            e.addProperty(field, id);
            typedKey = key;
            color(box, !valid(type, id));

            if (type.equals("loot_table"))
                tableQueryTicks = 5;
        });
        color(box, !valid(type, value));
        add(key, box);
    }

    private static boolean valid(String type, String id) {
        ResourceLocation rl = id.isEmpty() ? null : ResourceLocation.tryParse(id);

        if (rl == null)
            return false;

        return !type.equals("item") || BuiltInRegistries.ITEM.containsKey(rl);
    }

    private static String typeLabel(String type) {
        return switch (type) {
            case "item" -> "Item";
            case "tag" -> "Tag";
            case "loot_table" -> "Table";
            default -> "None";
        };
    }

    private void cycleType(JsonObject e) {
        String type = LootModel.type(e);
        String next = switch (type) {
            case "item" -> "tag";
            case "tag" -> "loot_table";
            case "loot_table" -> "empty";
            default -> "item";
        };
        // Cycling past a type and back keeps what was typed for it.
        var names = otherNames.computeIfAbsent(e, x -> new java.util.HashMap<>());

        for (String field : new String[] {"name", "value"})
            if (e.has(field) && e.get(field).isJsonPrimitive())
                names.put(type, e.get(field).getAsString());

        e.remove("name");
        e.remove("value");
        e.remove("expand");
        e.addProperty("type", "minecraft:" + next);

        if (next.equals("item") || next.equals("tag"))
            e.addProperty("name", names.getOrDefault(next, ""));

        if (next.equals("tag"))
            e.addProperty("expand", true);

        if (next.equals("loot_table"))
            e.addProperty("value", names.getOrDefault(next, ""));
    }

    private void intBox(String key, JsonObject e, String field, int x, int y, int w, int least, String tip) {
        String typed = bad.getOrDefault(e, Map.of()).get(field);
        EditBox box = box(key, x, y, w, typed != null ? typed : LootModel.string(e, field), tip, v -> {
            markBad(e, field, LootModel.setInt(e, field, v, least) ? null : v);
        });
        color(box, typed != null);
    }

    private void countBoxes(String k, JsonObject e, int y) {
        String[] held = counts.get(e);
        String[] shown = held != null ? held : LootModel.count(e);
        boolean custom = shown == null;

        for (int i = 0; i < 2; i++) {
            int part = i;
            String field = i == 0 ? "min" : "max";
            EditBox box = box(k + "." + field, colX(i == 0 ? 3 : 2), y, 26, custom ? "?" : shown[i],
                    custom ? "The stack size is set in a way the form cannot show; edit it in JSON."
                            : (i == 0 ? "Smallest" : "Largest") + " stack size (both blank = 1)",
                    v -> {
                        String[] now = counts.computeIfAbsent(e, x -> LootModel.count(x));
                        now[part] = v;
                        markBad(e, "count", LootModel.setCount(e, now[0], now[1]) ? null : now[0] + "-" + now[1]);
                    });
            box.setEditable(!custom);
            color(box, bad.getOrDefault(e, Map.of()).containsKey("count"));
        }
    }

    private static void color(EditBox box, boolean wrong) {
        box.setTextColor(wrong ? 0xFF7070 : 0xE0E0E0);
    }

    private void markBad(JsonObject owner, String field, String text) {
        if (text != null)
            bad.computeIfAbsent(owner, x -> new java.util.HashMap<>()).put(field, text);
        else if (bad.containsKey(owner)) {
            bad.get(owner).remove(field);

            if (bad.get(owner).isEmpty())
                bad.remove(owner);
        }
    }

    /** Whether a field of something still in the table holds text that could not be written. */
    private boolean hasBad() {
        return !bad.isEmpty() && table != null && inTree(table);
    }

    private boolean inTree(JsonElement e) {
        if (e.isJsonArray()) {
            for (JsonElement child : e.getAsJsonArray())
                if (inTree(child))
                    return true;

            return false;
        }

        if (!e.isJsonObject())
            return false;

        if (bad.containsKey(e.getAsJsonObject()))
            return true;

        for (var child : e.getAsJsonObject().entrySet())
            if (inTree(child.getValue()))
                return true;

        return false;
    }

    private void badge(int x, int y, List<String> kept) {
        if (kept.isEmpty())
            return;

        badges.add(new int[] {x, y});
        badgeTips.add(kept);
    }

    // ---- widgets ----

    private <T extends AbstractWidget> T add(String key, T widget) {
        widgets.put(key, widget);
        return host.add(widget);
    }

    private Button button(String key, int x, int y, int w, int h, String label, String tip, Runnable press) {
        Button b = Button.builder(Component.literal(label), x0 -> press.run()).bounds(x, y, w, h)
                .tooltip(Tooltip.create(Component.literal(tip))).build();
        return add(key, b);
    }

    private Button cycle(String key, int x, int y, int w, int h, String label, String tip, Runnable press) {
        Button b = button(key, x, y, w, h, label, tip, press);
        WorkbenchLook.cycle(b, "");
        return b;
    }

    private EditBox box(String key, int x, int y, int w, String value, String tip, Consumer<String> changed) {
        EditBox box = new KitEditBox(WorkbenchLook::theme, host.font(), x, y, w, 14, Component.literal(key));
        box.setMaxLength(40);
        box.setValue(value);
        box.moveCursorToStart(false);
        box.setResponder(changed);
        box.setTooltip(Tooltip.create(Component.literal(tip)));
        return add(key, box);
    }

    private String focusedKey() {
        for (var e : widgets.entrySet())
            if (e.getValue().isFocused() && (e.getValue() instanceof EditBox || e.getValue() instanceof MultiLineEditBox))
                return e.getKey();

        return null;
    }

    /** Rebuilds the screen, keeping the text box the player was in. */
    private void refresh() {
        String key = focusedKey();
        int cursor = key != null && widgets.get(key) instanceof EditBox b ? b.getCursorPosition() : 0;
        host.rebuild();

        if (key != null && widgets.get(key) instanceof AbstractWidget w) {
            host.screen().setFocused(w);
            w.setFocused(true);

            if (w instanceof EditBox b)
                b.moveCursorTo(Math.min(cursor, b.getValue().length()), false);
        }
    }

    // ---- requests ----

    private void send(String op, JsonObject body) {
        body.addProperty("op", op);
        body.addProperty("id", body.has("id") ? body.get("id").getAsString() : selected);

        if (picked != null)
            body.addProperty("target", picked);

        host.send("loot", body);
    }

    private JsonObject listBody(String text, int offset) {
        JsonObject body = new JsonObject();
        body.addProperty("query", text);
        body.addProperty("offset", offset);
        JsonArray extra = new JsonArray();
        LootLookup.tablesNamed(text).forEach(extra::add);
        body.add("extra", extra);
        return body;
    }

    private String dropsItem() {
        return dropsOnly && !host.stack().isEmpty() ? BuiltInRegistries.ITEM.getKey(host.stack().getItem()).toString() : "";
    }

    private void requestList(int offset) {
        if (offset == 0)
            listScroll = 0;

        JsonObject body = listBody(query, offset);
        body.addProperty("cat", CATS[cat]);
        body.addProperty("drops", dropsItem());
        listWaiting = true;
        send("list", body);
    }

    private void requestTable() {
        tableWaiting = true;
        send("get", new JsonObject());
    }

    private void select(String id) {
        if (!id.equals(selected) && dirty() && !(id.equals(discardId) && System.currentTimeMillis() < discardUntil)) {
            discardId = id;
            discardUntil = System.currentTimeMillis() + 5000;
            host.status("Unsaved changes. Click again to throw them away.", false);
            return;
        }

        selected = id;
        table = null;
        loaded = "";
        preview = null;
        replaceUntil = 0;
        formScroll = 0;
        tableFailed = false;
        typedKey = null;
        requestTable();
        host.rebuild();
    }

    private String parsedFrom;
    private JsonObject parsed;

    private JsonObject parsedJson() {
        if (!jsonText.equals(parsedFrom)) {
            parsedFrom = jsonText;
            parsed = null;

            try {
                JsonElement e = JsonParser.parseString(jsonText);
                parsed = e.isJsonObject() ? e.getAsJsonObject() : null;
            } catch (JsonParseException e) {
                // Stays null: not JSON.
            }
        }

        return parsed;
    }

    private boolean dirty() {
        if (table == null)
            return false;

        JsonObject now = view == View.JSON ? parsedJson() : table;
        return now == null || !now.toString().equals(loaded) || view != View.JSON && hasBad();
    }

    /** Takes over what was typed in the JSON box; false (with a message) when it is not a JSON object. */
    private boolean readJson() {
        if (view != View.JSON)
            return true;

        JsonObject typed = parsedJson();

        if (typed == null) {
            host.status("Not valid JSON: fix it first (or pick the table again to start over).", false);
            return false;
        }

        if (!typed.equals(table)) {
            table = typed.deepCopy();
            bad.clear();
            counts.clear();
        }

        return true;
    }

    private void setView(View next) {
        if (next == view || !readJson())
            return;

        if (next != View.FORM && hasBad()) {
            host.status("Fix the red fields first.", false);
            return;
        }

        view = next;
        typedKey = null;

        if (next == View.JSON)
            jsonText = PRETTY.toJson(table);

        if (next == View.PREVIEW)
            requestPreview();

        host.rebuild();
    }

    private void requestPreview() {
        if (table == null)
            return;

        JsonObject body = new JsonObject();

        if (permitted && table.toString().length() <= MAX_TEXT)
            body.add("table", table);

        body.addProperty("rolls", ROLLS[rollsIndex]);
        body.addProperty("killer", killer);
        body.addProperty("tool", tool);
        preview = null;
        previewFailed = false;
        previewScroll = 0;
        // The server drops a second roll within a moment of the first, so ask again if nothing comes back.
        previewTicks = 50;
        send("preview", body);
    }

    private void save() {
        if (table == null || !readJson())
            return;

        if (hasBad()) {
            host.status("Nothing saved: fix the red fields first.", false);
            return;
        }

        if (table.toString().length() > MAX_TEXT) {
            host.status("Nothing saved: the table is too large to send.", false);
            return;
        }

        JsonObject body = new JsonObject();
        body.add("table", table);

        if (System.currentTimeMillis() < replaceUntil)
            body.addProperty("overwrite", true);

        replaceUntil = 0;
        sent = table.toString();
        host.status("Saving...", true);
        send("save", body);
    }

    private void undo() {
        sent = table == null ? "" : table.toString();
        host.status("Removing...", true);
        send("undo", new JsonObject());
    }

    private void clear() {
        if (table == null || !readJson())
            return;

        table.add("pools", new JsonArray());
        bad.clear();
        counts.clear();
        jsonText = PRETTY.toJson(table);
        host.status("Emptied. Press Save to make this table drop nothing.", true);

        if (view == View.PREVIEW)
            requestPreview();

        host.rebuild();
    }

    // ---- replies ----

    @Override
    public void receive(JsonObject json) {
        if (json.has("permitted"))
            permitted = json.get("permitted").getAsBoolean();

        if (json.has("targets")) {
            targets = json.getAsJsonArray("targets");

            if (target() == null)
                picked = LootModel.string(json, "defaultTarget");
        }

        switch (LootModel.string(json, "op")) {
            case "list" -> receiveList(json);
            case "table" -> receiveTable(json);
            case "confirm" -> {
                replaceUntil = System.currentTimeMillis() + 8000;
                refresh();
            }
            case "saved" -> receiveSaved(json);
            case "preview" -> {
                if (LootModel.string(json, "id").equals(selected)) {
                    preview = json;
                    previewTicks = -1;
                }
            }
            default -> {
                // A refusal: nothing else is coming for whatever was asked.
                if (tableWaiting) {
                    tableWaiting = false;
                    tableFailed = true;
                }

                listWaiting = false;

                if (previewTicks >= 0) {
                    previewTicks = -1;
                    previewFailed = true;
                }
            }
        }
    }

    private void receiveList(JsonObject json) {
        if (json.get("suggest").getAsBoolean()) {
            List<LootLookup.Hint> out = new ArrayList<>();

            for (JsonElement e : json.getAsJsonArray("rows")) {
                String id = LootModel.string(e.getAsJsonObject(), "id");
                out.add(new LootLookup.Hint(id, id, net.minecraft.world.item.ItemStack.EMPTY));
            }

            hintsFor = "loot_table:" + LootModel.string(json, "query");
            hints = out;
            return;
        }

        // A reply for an older search: the one for this search is on its way.
        if (!LootModel.string(json, "query").equals(query) || !LootModel.string(json, "cat").equals(CATS[cat])
                || !LootModel.string(json, "drops").equals(dropsItem()))
            return;

        listWaiting = false;
        total = json.get("total").getAsInt();

        if (json.get("offset").getAsInt() == 0)
            rows.clear();

        json.getAsJsonArray("rows").forEach(e -> rows.add(e.getAsJsonObject()));
    }

    private void receiveTable(JsonObject json) {
        if (!LootModel.string(json, "id").equals(selected))
            return;

        tableWaiting = false;
        table = json.getAsJsonObject("table");
        loaded = table.toString();
        jsonText = PRETTY.toJson(table);
        ours = json.get("ours").getAsBoolean();
        source = LootModel.string(json, "source");
        pack = LootModel.string(json, "pack");
        warnings.clear();
        json.getAsJsonArray("warnings").forEach(e -> warnings.add(e.getAsString()));
        bad.clear();
        counts.clear();
        otherNames.clear();

        if (view == View.PREVIEW)
            requestPreview();

        refresh();
    }

    private void receiveSaved(JsonObject json) {
        total = -1;
        requestList(0);

        if (LootModel.string(json, "id").equals(selected)) {
            // Read back what the server has now, unless something was typed since.
            JsonObject now = view == View.JSON ? parsedJson() : table;

            if (now != null && now.toString().equals(sent))
                requestTable();
            else
                refresh();
        }
    }

    @Override
    public void invalidate() {
        total = -1;
        listWaiting = false;
        tableWaiting = false;
        tableFailed = false;
        LootLookup.clear();

        if (table != null && !dirty())
            table = null;
    }

    // ---- input ----

    @Override
    public void tick() {
        unsaved = dirty();

        if (queryTicks >= 0 && queryTicks-- == 0) {
            total = -1;
            requestList(0);
        }

        if (tableQueryTicks >= 0 && tableQueryTicks-- == 0 && typedKey != null && widgets.get(typedKey) instanceof EditBox box) {
            JsonObject body = listBody(box.getValue(), 0);
            body.addProperty("suggest", true);
            send("list", body);
        }

        if (previewTicks >= 0 && previewTicks-- == 0 && view == View.PREVIEW && preview == null)
            requestPreview();
    }

    private int listTop() {
        return bodyY + 2;
    }

    private int listVisible() {
        return Math.max(1, (host.contentBottom() - 11 - listTop()) / LIST_ROW);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (hintRect != null && inside(mouseX, mouseY, hintRect)) {
            int i = (int) ((mouseY - hintRect[1] - 1) / HINT_ROW);

            if (button == 0 && i >= 0 && i < hints.size())
                pick(hints.get(i));

            return true;
        }

        if (button == 0 && mouseX >= host.left() && mouseX < host.left() + leftW && mouseY >= listTop()
                && mouseY < listTop() + listVisible() * LIST_ROW) {
            int i = listScroll + (int) ((mouseY - listTop()) / LIST_ROW);

            if (i < rows.size())
                select(LootModel.string(rows.get(i), "id"));

            return true;
        }

        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        int step = (int) Math.signum(amount);

        if (mouseX < rx - 3) {
            listScroll = Math.max(0, Math.min(listScroll - step * 3, rows.size() - listVisible()));

            if (listScroll + listVisible() >= rows.size() && rows.size() < total && !listWaiting)
                requestList(rows.size());

            return true;
        }

        if (table == null)
            return false;

        if (view == View.FORM) {
            int next = Math.max(0, Math.min(formScroll - step * 2, formRows().size() - visibleRows));

            if (next != formScroll) {
                formScroll = next;
                typedKey = null;
                // A focused box may scroll out of view.
                host.screen().setFocused(null);
                host.rebuild();
            }

            return true;
        }

        if (view == View.PREVIEW) {
            previewScroll = Math.max(0, previewScroll - step * 2);
            return true;
        }

        return false;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_TAB && hintRect != null && !hints.isEmpty()) {
            pick(hints.get(0));
            return true;
        }

        return false;
    }

    private void pick(LootLookup.Hint hint) {
        if (typedKey != null && widgets.get(typedKey) instanceof EditBox box)
            box.setValue(LootModel.bare(hint.id()));

        typedKey = null;
        hintRect = null;
    }

    private static boolean inside(double x, double y, int[] r) {
        return x >= r[0] && x < r[0] + r[2] && y >= r[1] && y < r[1] + r[3];
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY) {
        WorkbenchUi.Tip tip = renderList(g, mouseX, mouseY);

        if (table == null) {
            String text = tableWaiting ? "Loading..." : selected.isEmpty() ? "Pick a loot table on the left." : "Could not load " + selected + ".";
            WorkbenchUi.text(g, host.font(), WorkbenchUi.fit(host.font(), text, rw), rx, bodyY + 3, WorkbenchUi.MUTED);
        }
        else {
            WorkbenchUi.Tip header = renderHeader(g, mouseX, mouseY);
            tip = header != null ? header : tip;

            if (view == View.FORM) {
                WorkbenchUi.Tip form = renderForm(g, mouseX, mouseY);
                tip = form != null ? form : tip;
            }
            else if (view == View.PREVIEW)
                renderPreview(g);
        }

        if (!renderHints(g, mouseX, mouseY) && tip != null)
            WorkbenchUi.drawTip(g, host.font(), tip, host.screen().width, mouseX, mouseY);
    }

    private WorkbenchUi.Tip renderList(GuiGraphics g, int mouseX, int mouseY) {
        var font = host.font();
        int x = host.left(), top = listTop(), bottom = host.contentBottom();
        WorkbenchUi.Tip tip = null;
        WorkbenchLook.inset(g, x, bodyY, x + leftW, bottom);
        listScroll = Math.max(0, Math.min(listScroll, rows.size() - listVisible()));

        for (int i = 0; i < listVisible() && listScroll + i < rows.size(); i++) {
            JsonObject row = rows.get(listScroll + i);
            String id = LootModel.string(row, "id");
            int y = top + i * LIST_ROW;
            boolean over = mouseX >= x && mouseX < x + leftW && mouseY >= y && mouseY < y + LIST_ROW;

            if (id.equals(selected))
                WorkbenchLook.pickedRow(g, x + 1, y, x + leftW - 1, y + LIST_ROW);
            else if (over)
                WorkbenchUi.fill(g, x + 1, y, x + leftW - 1, y + LIST_ROW, WorkbenchUi.HOVER);

            g.renderItem(LootLookup.icon(id, LootModel.string(row, "cat")), x + 2, y + 2);
            boolean mine = row.has("ours");
            int textW = leftW - 23 - (mine ? 7 : 0);
            WorkbenchUi.text(g, font, WorkbenchUi.fit(font, LootLookup.title(id), textW), x + 21, y + 1, mine ? WorkbenchUi.GOOD : 0xFFFFFF);
            WorkbenchUi.text(g, font, WorkbenchUi.fit(font, LootLookup.subtitle(id), textW), x + 21, y + 11, WorkbenchUi.ID);

            if (mine)
                WorkbenchUi.text(g, font, "*", x + leftW - 7, y + 6, WorkbenchUi.GOOD);

            if (over)
                tip = new WorkbenchUi.Tip().title(LootLookup.title(id), WorkbenchUi.TITLE).field("From", LootLookup.subtitle(id))
                        .note(mine ? "Edited with the workbench" : "", WorkbenchUi.GOOD).id(id);
        }

        String foot = total < 0 ? "Loading..." : total == 0 ? "No table matches." : total + (total == 1 ? " table" : " tables");
        WorkbenchUi.text(g, font, foot, x + 2, bottom - 10, 0x808080);
        return tip;
    }

    private WorkbenchUi.Tip renderHeader(GuiGraphics g, int mouseX, int mouseY) {
        var font = host.font();
        int right = rx + rw + 4 - 119;

        if (ours)
            right = WorkbenchUi.tag(g, font, "Edited", right, bodyY + 3, WorkbenchUi.GOOD) - 3;

        if (unsaved)
            right = WorkbenchUi.tag(g, font, "Unsaved", right, bodyY + 3, WorkbenchUi.WARN) - 3;
        else if (!warnings.isEmpty())
            right = WorkbenchUi.tag(g, font, "!", right, bodyY + 3, WorkbenchUi.WARN) - 3;

        String name = WorkbenchUi.fit(font, LootLookup.title(selected), Math.max(20, right - rx));
        WorkbenchUi.text(g, font, name, rx + 1, bodyY + 4, WorkbenchUi.TITLE);

        if (mouseX < rx || mouseX >= rx + rw + 4 - 119 || mouseY < bodyY || mouseY >= bodyY + 14)
            return null;

        var tip = new WorkbenchUi.Tip().title(LootLookup.title(selected), WorkbenchUi.TITLE).field("From", LootLookup.subtitle(selected))
                .field("File", source.equals("code") ? "none (made in code)" : pack.isEmpty() ? "" : LootNames.source(pack));
        warnings.forEach(w -> tip.note(w, WorkbenchUi.WARN));
        return tip.id(selected);
    }

    private WorkbenchUi.Tip renderForm(GuiGraphics g, int mouseX, int mouseY) {
        var font = host.font();
        WorkbenchUi.Tip tip = null;
        int labelY = bodyY + 20;
        WorkbenchUi.text(g, font, "Entry", rx + 1, labelY, WorkbenchUi.MUTED);
        WorkbenchUi.text(g, font, "Weight", colX(5) - 6, labelY, WorkbenchUi.MUTED);
        WorkbenchUi.text(g, font, "Qual", colX(4) + 1, labelY, WorkbenchUi.MUTED);
        WorkbenchUi.text(g, font, "Min", colX(3) + 5, labelY, WorkbenchUi.MUTED);
        WorkbenchUi.text(g, font, "Max", colX(2) + 4, labelY, WorkbenchUi.MUTED);

        for (Placed p : placed) {
            Row row = p.row();
            int y = p.y();
            boolean over = mouseX >= rx && mouseX < rx + rw && mouseY >= y && mouseY < y + 14;

            if (row.kind() == Kind.NOTE) {
                WorkbenchUi.text(g, font, WorkbenchUi.fit(font, row.text(), rw), rx + 1, y + 3, row.color());

                if (over && font.width(row.text()) > rw)
                    tip = WorkbenchUi.Tip.of(row.text());
            }
            else if (row.kind() == Kind.POOL) {
                WorkbenchUi.fill(g, rx - 2, y - 2, rx + rw, y - 1, 0x80FFD080);
                WorkbenchUi.text(g, font, row.text(), rx + 1, y + 3, WorkbenchUi.TITLE);
                WorkbenchUi.text(g, font, "Rolls", rx + 36, y + 3, 0xFFFFFF);
                WorkbenchUi.text(g, font, "Bonus", rx + 104, y + 3, 0xFFFFFF);
            }
            else if (row.kind() == Kind.ENTRY) {
                JsonObject e = row.obj();
                String type = LootModel.type(e);
                int x = rx + row.depth() * 8;

                if (row.depth() > 0)
                    WorkbenchUi.fill(g, x - 5, y, x - 4, y + ROW, 0x60FFFFFF);

                if (LootModel.composite(e)) {
                    WorkbenchUi.text(g, font, switch (type) {
                        case "alternatives" -> "First of these that passes:";
                        case "group" -> "All of these:";
                        default -> "These in order, until one fails:";
                    }, x + 1, y + 3, WorkbenchUi.MUTED);
                }
                else if (type.equals("item")) {
                    String id = LootModel.string(e, "name");
                    var stack = LootNames.item(id);

                    if (!stack.isEmpty())
                        g.renderItem(stack, x + 33, y - 1);

                    if (over && !stack.isEmpty() && mouseX >= x + 33 && mouseX < x + 49)
                        tip = new WorkbenchUi.Tip().title(stack.getHoverName().getString(), WorkbenchUi.TITLE).id(id);
                }
                else if (type.equals("empty"))
                    WorkbenchUi.text(g, font, "Nothing", x + 36, y + 3, WorkbenchUi.MUTED);
                else if (type.equals("loot_table") && e.has("value") && !e.get("value").isJsonPrimitive())
                    WorkbenchUi.text(g, font, "A table written here (see JSON)", x + 36, y + 3, WorkbenchUi.MUTED);
                else if (!type.equals("tag") && !type.equals("loot_table"))
                    WorkbenchUi.text(g, font, "Other: " + LootNames.words(type.substring(type.indexOf(':') + 1)), x + 1, y + 3, WorkbenchUi.MUTED);
            }
        }

        for (int i = 0; i < badges.size(); i++) {
            int[] b = badges.get(i);
            List<String> kept = badgeTips.get(i);
            WorkbenchUi.text(g, font, "+" + kept.size(), b[0], b[1] + 3, WorkbenchUi.WARN);

            if (mouseX >= b[0] && mouseX < b[0] + 14 && mouseY >= b[1] && mouseY < b[1] + 14) {
                var t = new WorkbenchUi.Tip().title("Kept as they are", WorkbenchUi.TITLE);
                kept.forEach(line -> t.note(line, 0xFFFFFF));
                tip = t.note("Edit these in JSON.", WorkbenchUi.MUTED);
            }
        }

        int rowCount = formRows().size();

        if (rowCount > visibleRows) {
            int h = visibleRows * ROW;
            int thumb = Math.max(8, h * visibleRows / rowCount);
            int ty = formTop + (h - thumb) * formScroll / Math.max(1, rowCount - visibleRows);
            WorkbenchUi.fill(g, rx + rw + 2, formTop, rx + rw + 4, formTop + h, 0x40FFFFFF);
            WorkbenchUi.fill(g, rx + rw + 2, ty, rx + rw + 4, ty + thumb, 0xC0FFFFFF);
        }

        return tip;
    }

    private void renderPreview(GuiGraphics g) {
        var font = host.font();
        int top = bodyY + 43, bottom = formBottom;
        WorkbenchLook.inset(g, rx, top - 3, rx + rw + 4, bottom);

        if (preview == null) {
            WorkbenchUi.text(g, font, previewFailed ? "Not rolled." : "Rolling...", rx + 2, top + 2, WorkbenchUi.MUTED);
            return;
        }

        JsonArray items = preview.getAsJsonArray("items");
        String note = LootModel.string(preview, "note");
        int rolls = preview.get("rolls").getAsInt();
        String head = rolls + " rolls · " + percent(preview.get("empty").getAsDouble()) + " give nothing"
                + (note.isEmpty() ? " · loot modifiers not included" : " · " + note);
        int listTop = top + 1;

        for (var line : font.split(net.minecraft.network.chat.Component.literal(head), rw - 2)) {
            WorkbenchUi.text(g, font, line, rx + 3, listTop - 1, note.isEmpty() ? WorkbenchUi.MUTED : WorkbenchUi.WARN);
            listTop += 10;
        }

        int visible = Math.max(1, (bottom - listTop) / HINT_ROW);
        previewScroll = Math.max(0, Math.min(previewScroll, items.size() - visible));

        if (items.isEmpty()) {
            WorkbenchUi.text(g, font, "No items came out.", rx + 2, listTop + 4, 0xFFFFFF);
            return;
        }

        for (int i = 0; i < visible && previewScroll + i < items.size(); i++) {
            JsonObject row = items.get(previewScroll + i).getAsJsonObject();
            String id = LootModel.string(row, "item");
            int y = listTop + i * HINT_ROW;
            String numbers = percent(row.get("chance").getAsDouble()) + "   " + average(row.get("avg").getAsDouble()) + " per roll";
            g.renderItem(LootNames.item(id), rx + 1, y - 1);
            WorkbenchUi.text(g, font, WorkbenchUi.fit(font, LootNames.itemName(id), rw - font.width(numbers) - 28), rx + 20, y + 4, 0xFFFFFF);
            WorkbenchUi.text(g, font, numbers, rx + rw - font.width(numbers) - 3, y + 4, WorkbenchUi.GOOD);
        }
    }

    private static String percent(double d) {
        double p = d * 100;

        if (p == 0 || p == 100)
            return (int) p + "%";

        return String.format(java.util.Locale.ROOT, p < 1 ? "%.2f%%" : "%.1f%%", p);
    }

    private static String average(double d) {
        return String.format(java.util.Locale.ROOT, d < 0.1 ? "%.3f" : "%.2f", d);
    }

    private boolean renderHints(GuiGraphics g, int mouseX, int mouseY) {
        hintRect = null;

        if (view != View.FORM || table == null || typedKey == null || !(widgets.get(typedKey) instanceof EditBox box) || !box.isFocused())
            return false;

        JsonObject entry = entryOf(typedKey);

        if (entry == null)
            return false;

        String type = LootModel.type(entry);
        String typed = box.getValue();
        String want = type + ":" + typed;

        if (!want.equals(hintsFor) && !type.equals("loot_table")) {
            hintsFor = want;
            hints = type.equals("tag") ? LootLookup.suggestTags(typed, 5) : LootLookup.suggestItems(typed, 5);
        }

        if (hints.isEmpty() || hints.size() == 1 && hints.get(0).id().equals(LootModel.full(typed)) || !hintsFor.startsWith(type + ":"))
            return false;

        var font = host.font();
        int w = box.getWidth();

        for (var h : hints)
            w = Math.max(w, font.width(h.label().equals(h.id()) ? h.id() : h.label() + "  " + h.id()) + 24);

        w = Math.min(w, host.contentWidth());
        int height = hints.size() * HINT_ROW + 2;
        int x = Math.min(box.getX(), host.left() + host.contentWidth() - w);
        int y = box.getY() + 15;

        if (y + height > host.screen().height - 2)
            y = box.getY() - height - 1;

        hintRect = new int[] {x, y, w, height};
        g.pose().pushPose();
        g.pose().translate(0, 0, 350);
        g.fill(x - 1, y - 1, x + w + 1, y + height + 1, 0xFF7A8AA0);
        g.fill(x, y, x + w, y + height, 0xFF181C24);

        for (int i = 0; i < hints.size(); i++) {
            var h = hints.get(i);
            int hy = y + 1 + i * HINT_ROW;

            if (mouseX >= x && mouseX < x + w && mouseY >= hy && mouseY < hy + HINT_ROW)
                g.fill(x, hy, x + w, hy + HINT_ROW, WorkbenchUi.HOVER);

            if (!h.icon().isEmpty())
                g.renderItem(h.icon(), x + 2, hy);

            boolean named = !h.label().equals(h.id()) && !h.label().equals("#" + h.id());
            String first = h.label();
            int tx = x + (h.icon().isEmpty() ? 4 : 21);
            g.drawString(font, WorkbenchUi.fit(font, first, x + w - tx - 3), tx, hy + 4, 0xFFFFFF);

            if (named) {
                int ix = tx + font.width(first) + 8;

                if (x + w - ix > 30)
                    g.drawString(font, WorkbenchUi.fit(font, h.id(), x + w - ix - 3), ix, hy + 4, WorkbenchUi.ID);
            }
        }

        g.pose().popPose();
        return true;
    }

    /** The entry an "e<pool>.<i>[.<j>].name" box edits. */
    private JsonObject entryOf(String key) {
        String[] parts = key.substring(1, key.length() - ".name".length()).split("\\.");
        JsonArray pools = LootModel.array(table, "pools");
        JsonObject at = pools.get(Integer.parseInt(parts[0])).getAsJsonObject();
        JsonArray list = LootModel.array(at, "entries");

        for (int i = 1; i < parts.length; i++) {
            at = list.get(Integer.parseInt(parts[i])).getAsJsonObject();
            list = LootModel.array(at, "children");
        }

        return at;
    }

    // ---- dev hooks (client/dev/LootCheck) ----

    public static LootPanel devCurrent() {
        return current;
    }

    public AbstractWidget devWidget(String key) {
        return widgets.get(key);
    }

    /** Scrolls the form until the widget of that key is built; false when the form has no such row. */
    public boolean devReveal(String key) {
        if (widgets.containsKey(key))
            return true;

        for (formScroll = 0; formScroll < 200; formScroll++) {
            host.rebuild();

            if (widgets.containsKey(key))
                return true;

            if (formScroll >= formRows().size() - visibleRows)
                break;
        }

        return false;
    }

    public void devScrollForm(int row) {
        formScroll = row;
        host.rebuild();
    }

    public boolean devBusy() {
        return listWaiting || tableWaiting || queryTicks >= 0 || view == View.PREVIEW && table != null && preview == null && !previewFailed;
    }

    public List<String> devRows() {
        return rows.stream().map(r -> LootModel.string(r, "id")).toList();
    }

    public int devTotal() {
        return total;
    }

    /** A point on the list row of that table (scrolled into view), or null when it is not listed. */
    public int[] devRowPoint(String id) {
        int i = devRows().indexOf(id);

        if (i < 0)
            return null;

        listScroll = Math.max(0, Math.min(i, rows.size() - listVisible()));
        return new int[] {host.left() + 40, listTop() + (i - listScroll) * LIST_ROW + 8};
    }

    public int[] devHintPoint(String id) {
        if (hintRect == null)
            return null;

        for (int i = 0; i < hints.size(); i++)
            if (hints.get(i).id().equals(id))
                return new int[] {hintRect[0] + 8, hintRect[1] + 1 + i * HINT_ROW + 8};

        return null;
    }

    public String devSelected() {
        return selected;
    }

    public JsonObject devTable() {
        return table;
    }

    public boolean devOurs() {
        return ours;
    }

    public JsonObject devPreview() {
        return preview;
    }

    /** Widgets outside the content area or on top of each other. */
    public List<String> devLayoutProblems() {
        List<String> out = new ArrayList<>();
        var list = new ArrayList<>(widgets.entrySet());
        int left = host.left(), right = left + host.contentWidth();

        for (int i = 0; i < list.size(); i++) {
            AbstractWidget a = list.get(i).getValue();

            if (!host.inBounds(a.getX(), a.getY(), a.getWidth(), a.getHeight()))
                out.add(list.get(i).getKey() + " outside the content area");

            if (a.getWidth() < 10)
                out.add(list.get(i).getKey() + " is " + a.getWidth() + " px wide");

            for (int j = i + 1; j < list.size(); j++) {
                AbstractWidget b = list.get(j).getValue();

                if (a.getX() < b.getX() + b.getWidth() && b.getX() < a.getX() + a.getWidth()
                        && a.getY() < b.getY() + b.getHeight() && b.getY() < a.getY() + a.getHeight())
                    out.add(list.get(i).getKey() + " overlaps " + list.get(j).getKey());
            }
        }

        return out;
    }
}
