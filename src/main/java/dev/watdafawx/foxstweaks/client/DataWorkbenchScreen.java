package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.watdafawx.foxstweaks.datawb.DataWorkbenchNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Data Workbench screen: inspect an item (tags, recipes, Botany Pots status) and edit its Botany Pots crop.
 * All data comes from the server as JSON ({@link DataWorkbenchNetwork}); saving sends the finished recipe JSON, which
 * the server validates with Botany Pots' own codec before writing it and reloading.
 *
 * <p>The crop editor works on a copy of a base recipe (the item's current crop, else Botany Pots' generator-style
 * suggestion) and only overwrites the keys it shows, so fields it does not know (display, functions, load conditions)
 * survive a save.
 */
public class DataWorkbenchScreen extends Screen {
    private static final int TAB_INSPECT = 0;
    private static final int TAB_CROP = 1;
    private static final int TAB_RECIPES = 2;
    private static final String[] MODES = {"item", "search", "changed", "added", "removed"};
    private static final String[] MODE_LABELS = {"Item", "All", "Changed", "Added", "Removed"};
    private static final int LIST_ROW = 11;
    private static final int ROW = 22;
    private static final int DROP_ROWS = 4;
    private static final String DEFAULT_SOIL = "";
    private static final String KEEP = "<keep>";

    private enum Drops { AUTO, LIST, KEEP }

    private static int lastTab = TAB_INSPECT;
    private static String lastMode = "item";

    private final Screen parent;
    private ItemStack stack;
    private String itemField;
    private int tab = lastTab;
    private JsonObject data;
    private boolean waiting;
    private String status = "";
    private boolean statusOk = true;
    private int scroll;
    private int infoScroll;

    // Crop editor state (strings, so a rebuild of the widgets keeps what was typed).
    private JsonObject base;
    private String writeId = "";
    private String loadedFor = "";
    private String block = "";
    private final List<String> soilOptions = new ArrayList<>();
    private int soil;
    private String grow = "60";
    private String light = "0";
    private String yield = "1";
    private Drops drops = Drops.AUTO;
    private boolean canKeepDrops;
    private final String[][] dropRows = new String[DROP_ROWS][3];
    private int target;
    /** Output the player picked this session; kept when a reply reloads the editor (else a World save snapped back to the default). */
    private String pickedTarget;
    /** Serverbound packets are capped at 32 KiB, and the request also carries the item and the id: stay well under. */
    private static final int MAX_RECIPE_BYTES = 24000;
    private JsonArray preview;
    private String previewFor = "";

    // Recipe browser state.
    private String mode = lastMode;
    private String query = "";
    private int queryTicks = -1;
    private JsonObject recipeList;
    private boolean listWaiting;
    private int listScroll;
    private String selectedId = "";
    private JsonObject recipe;
    private String recipeText = "";
    private String recipeIdField = "";
    private int rTarget = -1;
    private net.minecraft.client.gui.components.MultiLineEditBox recipeBox;
    private int listX, listW, listTop, rx, rw, scriptsY;

    // Layout, set in init.
    private int px, pw, top, contentTop, contentBottom, leftW;
    private Button saveButton, deleteButton;

    public DataWorkbenchScreen(ItemStack stack, Screen parent) {
        super(Component.literal("Data Workbench"));
        this.parent = parent;
        this.stack = stack.copyWithCount(1);
        this.itemField = stack.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        clearDropRows();
    }

    public static void open(ItemStack stack, Screen parent) {
        Minecraft.getInstance().setScreen(new DataWorkbenchScreen(stack, parent));
    }

    /** Network entry point (client thread). */
    public static void receive(String json) {
        if (Minecraft.getInstance().screen instanceof DataWorkbenchScreen screen)
            screen.accept(JsonParser.parseString(json).getAsJsonObject());
    }

    public static boolean serverHasIt() {
        var conn = Minecraft.getInstance().getConnection();
        return conn != null && conn.hasChannel(DataWorkbenchNetwork.Request.TYPE);
    }

    // ---- networking ----

    private void request() {
        if (!serverHasIt()) {
            setStatus("The server does not have Fox's Tweaks (or an older version).", false);
            return;
        }

        if (stack.isEmpty()) {
            setStatus("Hold an item, hover one in a menu, or type an item id above.", true);
            return;
        }

        waiting = true;
        PacketDistributor.sendToServer(new DataWorkbenchNetwork.Request(DataWorkbenchNetwork.INSPECT, stack, "{}"));
    }

    private void accept(JsonObject json) {
        String kind = str(json, "kind", "inspect");

        if (kind.equals("preview")) {
            if (json.has("drops")) {
                preview = json.getAsJsonArray("drops");
                previewFor = str(json, "block", "");
            }
            else
                setStatus(str(json, "error", "No preview"), false);
            return;
        }

        if (kind.equals("recipes")) {
            listWaiting = false;
            recipeList = json;
            listScroll = 0;
            rebuildWidgets();
            return;
        }

        if (kind.equals("recipe")) {
            waiting = false;
            boolean saved = json.has("ok") && json.get("ok").getAsBoolean();

            if (json.has("message"))
                setStatus(json.get("message").getAsString(), !json.has("ok") || saved);

            if (json.has("id")) {
                // A failed save keeps what was typed; a successful one or a fresh pick loads the server's view.
                boolean fresh = !str(json, "id", "").equals(selectedId) || saved || !json.has("ok");
                recipe = json;

                if (fresh) {
                    selectedId = str(json, "id", "");
                    recipeIdField = selectedId;
                    recipeText = json.has("live") ? str(json, "live", "") : str(json, "original", "");
                }
            }

            if (saved)
                requestList();

            rebuildWidgets();
            return;
        }

        waiting = false;
        data = json;

        if (json.has("enabled") && !json.get("enabled").getAsBoolean())
            setStatus("The Data Workbench is turned off on this server.", false);
        else if (json.has("message"))
            setStatus(json.get("message").getAsString(), !json.has("ok") || json.get("ok").getAsBoolean());

        String item = str(json, "item", "");
        boolean saved = json.has("ok") && json.get("ok").getAsBoolean();

        if (!item.equals(loadedFor) || saved)
            loadEditor();

        rebuildWidgets();
    }

    private void sendEdit(int action, JsonObject body) {
        if (!serverHasIt())
            return;

        waiting = true;
        setStatus(action == DataWorkbenchNetwork.DELETE ? "Deleting and reloading..." : "Saving and reloading...", true);
        PacketDistributor.sendToServer(new DataWorkbenchNetwork.Request(action, stack, body.toString()));
    }

    private void requestPreview() {
        if (!serverHasIt() || block.isBlank())
            return;

        JsonObject body = new JsonObject();
        body.addProperty("block", block.trim());
        PacketDistributor.sendToServer(new DataWorkbenchNetwork.Request(DataWorkbenchNetwork.PREVIEW, stack, body.toString()));
    }

    // ---- editor model ----

    private JsonObject botany() {
        return data != null && data.has("botany") && data.get("botany").isJsonObject() ? data.getAsJsonObject("botany") : null;
    }

    private JsonArray crops() {
        JsonObject b = botany();
        return b != null && b.has("crops") ? b.getAsJsonArray("crops") : new JsonArray();
    }

    private void loadEditor() {
        JsonObject b = botany();
        loadedFor = str(data, "item", "");
        preview = null;
        previewFor = "";
        soilOptions.clear();
        soilOptions.add(DEFAULT_SOIL);

        if (b == null) {
            base = null;
            return;
        }

        if (b.has("soilTags"))
            for (JsonElement e : b.getAsJsonArray("soilTags"))
                soilOptions.add(e.getAsString());

        JsonArray crops = crops();
        JsonObject first = crops.isEmpty() ? null : crops.get(0).getAsJsonObject();

        if (first != null && first.has("json")) {
            base = first.getAsJsonObject("json").deepCopy();
            writeId = str(first, "id", "");
        }
        else {
            writeId = str(b, "newId", "");

            if (b.has("suggestion"))
                base = b.getAsJsonObject("suggestion").deepCopy();
            else {
                base = new JsonObject();
                base.addProperty("type", "botanypots:block_derived_crop");
                JsonObject input = new JsonObject();
                input.addProperty("item", loadedFor);
                base.add("input", input);
            }
        }

        if (first == null && b.has("drops")) {
            preview = b.getAsJsonArray("drops");
            previewFor = str(base, "block", "");
        }

        block = str(base, "block", "");
        soil = 0;

        if (base.has("soil")) {
            JsonElement s = base.get("soil");

            if (s.isJsonObject() && s.getAsJsonObject().has("tag") && s.getAsJsonObject().size() == 1) {
                String tag = s.getAsJsonObject().get("tag").getAsString();
                int i = soilOptions.indexOf(tag);

                if (i < 0) {
                    soilOptions.add(tag);
                    i = soilOptions.size() - 1;
                }

                soil = i;
            }
            else {
                soilOptions.add(KEEP);
                soil = soilOptions.size() - 1;
            }
        }

        grow = fmt(intOr(base, "grow_time", 1200) / 20.0);
        light = Integer.toString(intOr(base, "light_level", 0));
        yield = base.has("yield") ? fmt(base.get("yield").getAsDouble()) : "1";
        clearDropRows();
        canKeepDrops = false;
        drops = Drops.AUTO;

        if (base.has("drops")) {
            if (readDropRows(base.get("drops")))
                drops = Drops.LIST;
            else {
                canKeepDrops = true;
                drops = Drops.KEEP;
            }
        }

        String def = pickedTarget != null ? pickedTarget : str(data, "defaultTarget", "kubejs");
        JsonArray targets = targets();
        target = 0;

        for (int i = 0; i < targets.size(); i++)
            if (str(targets.get(i).getAsJsonObject(), "id", "").equals(def))
                target = i;
    }

    /** Reads plain item drops ({@code botanypots:items}) into the rows; false for anything else (loot tables etc). */
    private boolean readDropRows(JsonElement el) {
        JsonArray providers = el.isJsonArray() ? el.getAsJsonArray() : new JsonArray();

        if (el.isJsonObject())
            providers.add(el);

        int row = 0;

        for (JsonElement p : providers) {
            if (!p.isJsonObject() || !"botanypots:items".equals(str(p.getAsJsonObject(), "type", "")))
                return false;

            // Botany Pots writes a one-entry list as a bare object, so accept both shapes.
            JsonElement itemsEl = p.getAsJsonObject().get("items");
            JsonArray items = itemsEl != null && itemsEl.isJsonArray() ? itemsEl.getAsJsonArray() : new JsonArray();

            if (itemsEl != null && itemsEl.isJsonObject())
                items.add(itemsEl);
            else if (itemsEl == null || !itemsEl.isJsonArray())
                return false;

            for (JsonElement d : items) {
                if (row >= DROP_ROWS || !d.isJsonObject())
                    return false;

                JsonObject drop = d.getAsJsonObject();
                JsonObject result = drop.getAsJsonObject("result");

                if (result == null || result.has("components"))
                    return false;

                dropRows[row][0] = str(result, "id", "");
                dropRows[row][1] = Integer.toString(intOr(result, "count", 1));
                dropRows[row][2] = drop.has("chance") ? fmt(drop.get("chance").getAsDouble()) : "1";
                row++;
            }
        }

        return true;
    }

    private void clearDropRows() {
        for (String[] r : dropRows) {
            r[0] = "";
            r[1] = "1";
            r[2] = "1";
        }
    }

    /** The recipe to save, or null with the status set. */
    private JsonObject buildRecipe() {
        if (base == null)
            return null;

        JsonObject out = base.deepCopy();
        String b = block.trim();

        if (!b.isEmpty()) {
            out.addProperty("type", "botanypots:block_derived_crop");
            out.addProperty("block", b);
        }
        else if ("botanypots:block_derived_crop".equals(str(out, "type", ""))) {
            setStatus("Pick the block the crop grows as (e.g. minecraft:wheat).", false);
            return null;
        }

        String s = soilOptions.isEmpty() ? DEFAULT_SOIL : soilOptions.get(soil);

        if (s.equals(DEFAULT_SOIL))
            out.remove("soil");
        else if (!s.equals(KEEP)) {
            JsonObject tag = new JsonObject();
            tag.addProperty("tag", s);
            out.add("soil", tag);
        }

        Double g = num(grow), l = num(light), y = num(yield);

        if (g == null || g <= 0 || l == null || l < 0 || l > 15 || y == null || y < 0) {
            setStatus("Grow time > 0 s, light 0-15, yield >= 0.", false);
            return null;
        }

        out.addProperty("grow_time", Math.max(1, (int) Math.round(g * 20)));

        if (l.intValue() == 0)
            out.remove("light_level");
        else
            out.addProperty("light_level", l.intValue());

        if (y == 1.0)
            out.remove("yield");
        else
            out.addProperty("yield", y.floatValue());

        if (drops == Drops.AUTO) {
            if (!out.has("block")) {
                setStatus("Auto drops need a block.", false);
                return null;
            }

            out.remove("drops");
        }
        else if (drops == Drops.LIST) {
            JsonArray items = new JsonArray();

            for (String[] r : dropRows) {
                if (r[0].isBlank())
                    continue;

                Double count = num(r[1]), chance = num(r[2]);

                if (ResourceLocation.tryParse(r[0].trim()) == null || count == null || count < 1 || chance == null || chance <= 0 || chance > 1) {
                    setStatus("Each drop needs an item id, count >= 1 and chance 0-1.", false);
                    return null;
                }

                JsonObject result = new JsonObject();
                result.addProperty("id", r[0].trim());
                result.addProperty("count", count.intValue());
                JsonObject drop = new JsonObject();
                drop.add("result", result);
                drop.addProperty("chance", chance.floatValue());
                items.add(drop);
            }

            if (items.isEmpty()) {
                setStatus("Add at least one drop, or switch drops to Auto.", false);
                return null;
            }

            JsonObject provider = new JsonObject();
            provider.addProperty("type", "botanypots:items");
            provider.add("items", items);
            JsonArray providers = new JsonArray();
            providers.add(provider);
            out.add("drops", providers);
        }

        if (!out.has("input")) {
            JsonObject input = new JsonObject();
            input.addProperty("item", loadedFor);
            out.add("input", input);
        }

        return out;
    }

    private JsonArray targets() {
        return data != null && data.has("targets") ? data.getAsJsonArray("targets") : new JsonArray();
    }

    private JsonObject currentTarget() {
        JsonArray t = targets();
        return t.isEmpty() ? null : t.get(Math.min(target, t.size() - 1)).getAsJsonObject();
    }

    /** True when the selected output already has a file for {@link #writeId}. */
    private boolean fileInTarget() {
        JsonObject t = currentTarget();
        JsonObject b = botany();

        if (t == null || b == null)
            return false;

        String tid = str(t, "id", "");
        JsonArray files = null;

        for (JsonElement c : crops())
            if (str(c.getAsJsonObject(), "id", "").equals(writeId))
                files = c.getAsJsonObject().getAsJsonArray("files");

        if (files == null && writeId.equals(str(b, "newId", "")))
            files = b.getAsJsonArray("newFiles");

        if (files != null)
            for (JsonElement f : files)
                if (str(f.getAsJsonObject(), "target", "").equals(tid))
                    return true;

        return false;
    }

    // ---- widgets ----

    @Override
    protected void init() {
        pw = Math.min(width - 16, 500);
        px = (width - pw) / 2;
        top = 6;
        contentTop = top + 62;
        contentBottom = height - 30;

        EditBox item = new EditBox(font, px, top + 14, pw - 128, 18, Component.literal("Item id"));
        item.setMaxLength(200);
        item.setValue(itemField);
        item.setHint(Component.literal("item id, e.g. minecraft:wheat_seeds").withStyle(ChatFormatting.DARK_GRAY));
        item.setResponder(v -> itemField = v);
        addRenderableWidget(item);
        addRenderableWidget(Button.builder(Component.literal("Inspect"), b -> inspectTyped())
                .bounds(px + pw - 124, top + 14, 60, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Inspect the typed item id")))
                .build());
        addRenderableWidget(Button.builder(Component.literal("Held"), b -> useHeld())
                .bounds(px + pw - 62, top + 14, 62, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Inspect the item in your hand")))
                .build());

        Button inspectTab = Button.builder(Component.literal("Inspect"), b -> setTab(TAB_INSPECT)).bounds(px, top + 38, 80, 18).build();
        Button cropTab = Button.builder(Component.literal("Pot crop"), b -> setTab(TAB_CROP)).bounds(px + 82, top + 38, 80, 18).build();
        Button recipesTab = Button.builder(Component.literal("Recipes"), b -> setTab(TAB_RECIPES)).bounds(px + 164, top + 38, 80, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Browse recipes, see what scripts changed, edit or add them")))
                .build();
        inspectTab.active = tab != TAB_INSPECT;
        cropTab.active = tab != TAB_CROP;
        recipesTab.active = tab != TAB_RECIPES;
        addRenderableWidget(inspectTab);
        addRenderableWidget(cropTab);
        addRenderableWidget(recipesTab);
        recipeBox = null;

        if (tab == TAB_CROP)
            initCrop();
        else if (tab == TAB_RECIPES) {
            initRecipes();

            if (recipeList == null && !listWaiting)
                requestList();
        }

        if (data == null && !waiting && !stack.isEmpty())
            request();
        else if (stack.isEmpty() && status.isEmpty())
            setStatus("Hold an item, hover one in a menu, or type an item id above.", true);
    }

    private void initCrop() {
        leftW = Math.min(270, (int) (pw * 0.56));
        saveButton = null;
        deleteButton = null;

        if (botany() == null || base == null)
            return;

        int x = px, y = contentTop, lab = 44, w = leftW;

        EditBox blockBox = box(x + lab, y, w - lab - 48, block, v -> block = v, "block id");
        addRenderableWidget(blockBox);
        addRenderableWidget(Button.builder(Component.literal("Drops"), b -> requestPreview())
                .bounds(x + w - 46, y, 46, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Preview what this block drops when fully grown")))
                .build());
        y += ROW;

        addRenderableWidget(Button.builder(Component.literal(soilLabel()), b -> {
                    soil = (soil + (hasShiftDown() ? soilOptions.size() - 1 : 1)) % soilOptions.size();
                    b.setMessage(Component.literal(soilLabel()));
                })
                .bounds(x + lab, y, w - lab, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Soil the seed accepts (click cycles, Shift+click back). Tags from botanypots:soil/*")))
                .build());
        y += ROW;

        addRenderableWidget(box(x + lab, y, 38, grow, v -> grow = v, "s"));
        addRenderableWidget(box(x + lab + 78, y, 26, light, v -> light = v, "0"));
        addRenderableWidget(box(x + lab + 148, y, Math.max(30, w - lab - 148), yield, v -> yield = v, "1"));
        y += ROW;

        addRenderableWidget(Button.builder(Component.literal(dropsLabel()), b -> {
                    Drops[] modes = canKeepDrops ? Drops.values() : new Drops[]{Drops.AUTO, Drops.LIST};
                    int i = 0;

                    for (int k = 0; k < modes.length; k++)
                        if (modes[k] == drops)
                            i = k;

                    drops = modes[(i + 1) % modes.length];
                    rebuildWidgets();
                })
                .bounds(x + lab, y, w - lab, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Auto = the block's own loot when fully grown. List = items you pick.")))
                .build());
        y += ROW;

        if (drops == Drops.LIST) {
            for (int r = 0; r < shownDropRows(); r++) {
                final int row = r;
                addRenderableWidget(box(x, y, w - 82, dropRows[r][0], v -> dropRows[row][0] = v, "item id"));
                addRenderableWidget(box(x + w - 78, y, 30, dropRows[r][1], v -> dropRows[row][1] = v, "n"));
                addRenderableWidget(box(x + w - 44, y, 44, dropRows[r][2], v -> dropRows[row][2] = v, "0-1"));
                y += ROW;
            }
        }

        if (!targets().isEmpty()) {
            addRenderableWidget(Button.builder(Component.literal(targetLabel()), b -> {
                        target = (target + 1) % targets().size();
                        pickedTarget = str(targets().get(target).getAsJsonObject(), "id", null);
                        rebuildWidgets();
                    })
                    .bounds(x + lab, y, w - lab, 18)
                    .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(targetHint())))
                    .build());
        }

        boolean permitted = data != null && data.has("permitted") && data.get("permitted").getAsBoolean();
        int bw = 88, bx = px + pw - bw;
        saveButton = Button.builder(Component.literal("Save & reload"), b -> save()).bounds(bx, height - 26, bw, 20).build();
        deleteButton = Button.builder(Component.literal("Delete file"), b -> delete()).bounds(bx - 74, height - 26, 72, 20)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Remove this file from the selected output and reload (the mod's own crop comes back)")))
                .build();
        Button reset = Button.builder(Component.literal("Reset"), b -> {
                    loadEditor();
                    rebuildWidgets();
                }).bounds(bx - 124, height - 26, 48, 20)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Discard edits")))
                .build();
        saveButton.active = permitted && !waiting;
        deleteButton.active = permitted && !waiting && fileInTarget();

        if (!permitted) {
            saveButton.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Needs op (permission level from the server config)")));
        }

        addRenderableWidget(saveButton);
        addRenderableWidget(deleteButton);
        addRenderableWidget(reset);
    }

    /** Drop rows that fit under the form at this GUI scale (block, soil, grow, drops, target = 5 rows besides). */
    private int shownDropRows() {
        int free = (height - 30 - contentTop) / ROW - 5;
        return Math.max(1, Math.min(DROP_ROWS, free));
    }

    private int hiddenDropRows() {
        int hidden = 0;

        for (int r = shownDropRows(); r < DROP_ROWS; r++)
            if (!dropRows[r][0].isBlank())
                hidden++;

        return hidden;
    }

    private EditBox box(int x, int y, int w, String value, java.util.function.Consumer<String> set, String hint) {
        EditBox box = new EditBox(font, x, y, w, 18, Component.literal(hint));
        box.setMaxLength(200);
        box.setValue(value);
        box.setHint(Component.literal(hint).withStyle(ChatFormatting.DARK_GRAY));
        box.setResponder(set);
        return box;
    }

    private String soilLabel() {
        String s = soilOptions.isEmpty() ? DEFAULT_SOIL : soilOptions.get(soil);

        if (s.equals(DEFAULT_SOIL))
            return "Dirt (default)";
        if (s.equals(KEEP))
            return "Keep current soil";

        return s.startsWith("botanypots:soil/") ? "Soil: " + s.substring("botanypots:soil/".length()) : s;
    }

    private String dropsLabel() {
        return switch (drops) {
            case AUTO -> "Auto (block's loot)";
            case LIST -> "Item list";
            case KEEP -> "Keep current drops";
        };
    }

    private String targetLabel() {
        JsonObject t = currentTarget();
        return t == null ? "-" : str(t, "label", "?");
    }

    private String targetHint() {
        JsonObject t = currentTarget();
        return t == null ? "" : str(t, "label", "") + ": " + str(t, "hint", "") + ". Click to change.";
    }

    private void setTab(int t) {
        tab = t;
        lastTab = t;
        rebuildWidgets();
    }

    private void inspectTyped() {
        ResourceLocation id = ResourceLocation.tryParse(itemField.trim());

        if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) {
            setStatus("Unknown item: " + itemField, false);
            return;
        }

        stack = new ItemStack(BuiltInRegistries.ITEM.get(id));
        data = null;
        recipeList = null;
        listWaiting = false;
        loadedFor = "";
        request();

        if (tab == TAB_RECIPES)
            requestList();
    }

    private void useHeld() {
        var player = Minecraft.getInstance().player;

        if (player == null)
            return;

        ItemStack held = player.getMainHandItem().isEmpty() ? player.getOffhandItem() : player.getMainHandItem();
        stack = held.copyWithCount(1);
        recipeList = null;
        listWaiting = false;
        itemField = held.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
        data = null;
        loadedFor = "";
        rebuildWidgets();
        request();

        if (tab == TAB_RECIPES)
            requestList();
    }

    private void save() {
        JsonObject recipe = buildRecipe();
        JsonObject t = currentTarget();

        if (recipe == null || t == null)
            return;

        JsonObject body = new JsonObject();
        body.addProperty("target", str(t, "id", ""));
        body.addProperty("id", writeId);
        body.add("recipe", recipe);
        sendEdit(DataWorkbenchNetwork.SAVE_CROP, body);
        rebuildWidgets();
    }

    private void delete() {
        JsonObject t = currentTarget();

        if (t == null)
            return;

        JsonObject body = new JsonObject();
        body.addProperty("target", str(t, "id", ""));
        body.addProperty("id", writeId);
        sendEdit(DataWorkbenchNetwork.DELETE, body);
        rebuildWidgets();
    }

    // ---- recipes ----

    private void requestList() {
        if (!serverHasIt())
            return;

        String m = mode.equals("item") && stack.isEmpty() ? "search" : mode;
        JsonObject body = new JsonObject();
        body.addProperty("mode", m);
        body.addProperty("query", query.trim());
        listWaiting = true;
        PacketDistributor.sendToServer(new DataWorkbenchNetwork.Request(DataWorkbenchNetwork.RECIPE_LIST, stack, body.toString()));
    }

    private void selectRecipe(String id) {
        if (!serverHasIt())
            return;

        selectedId = id;
        recipe = null;
        recipeText = "";
        recipeIdField = id;
        JsonObject body = new JsonObject();
        body.addProperty("id", id);
        waiting = true;
        PacketDistributor.sendToServer(new DataWorkbenchNetwork.Request(DataWorkbenchNetwork.RECIPE_GET, stack, body.toString()));
        rebuildWidgets();
    }

    private void setMode(String m) {
        mode = m;
        lastMode = m;
        requestList();
        rebuildWidgets();
    }

    private JsonArray rTargets() {
        for (JsonObject o : new JsonObject[]{recipeList, recipe, data})
            if (o != null && o.has("targets"))
                return o.getAsJsonArray("targets");

        return new JsonArray();
    }

    private JsonObject rCurrentTarget() {
        JsonArray t = rTargets();

        if (t.isEmpty())
            return null;

        if (rTarget < 0 || rTarget >= t.size()) {
            rTarget = 0;
            String def = "";

            for (JsonObject o : new JsonObject[]{recipeList, recipe, data})
                if (o != null && o.has("defaultTarget")) {
                    def = str(o, "defaultTarget", "");
                    break;
                }

            for (int i = 0; i < t.size(); i++)
                if (str(t.get(i).getAsJsonObject(), "id", "").equals(def))
                    rTarget = i;
        }

        return t.get(rTarget).getAsJsonObject();
    }

    private boolean rPermitted() {
        for (JsonObject o : new JsonObject[]{recipe, recipeList, data})
            if (o != null && o.has("permitted"))
                return o.get("permitted").getAsBoolean();

        return false;
    }

    /** True when our own output already holds an edit of this id (crop file, recipe file or KubeJS entry). */
    private boolean rEditedHere() {
        JsonObject t = rCurrentTarget();

        if (recipe == null || t == null || !recipe.has("edits") || !recipeIdField.trim().equals(selectedId))
            return false;

        for (JsonElement e : recipe.getAsJsonArray("edits"))
            if (str(e.getAsJsonObject(), "target", "").equals(str(t, "id", "")))
                return true;

        return false;
    }

    private void recipeAction(int action) {
        JsonObject t = rCurrentTarget();
        String id = recipeIdField.trim();

        if (t == null || !serverHasIt())
            return;

        if (ResourceLocation.tryParse(id) == null || !id.contains(":")) {
            setStatus("Recipe id must look like namespace:path (e.g. kubejs:my_stick).", false);
            return;
        }

        int bytes = recipeText.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;

        if (bytes > MAX_RECIPE_BYTES) {
            setStatus("Recipe JSON is too big (" + bytes + " / " + MAX_RECIPE_BYTES + " bytes).", false);
            return;
        }

        JsonObject body = new JsonObject();
        body.addProperty("target", str(t, "id", ""));
        body.addProperty("id", id);

        if (action == DataWorkbenchNetwork.SAVE_RECIPE) {
            JsonElement parsed;

            try {
                parsed = JsonParser.parseString(recipeText);
            } catch (RuntimeException e) {
                setStatus("Not JSON: " + e.getMessage(), false);
                return;
            }

            if (!parsed.isJsonObject()) {
                setStatus("The recipe must be a JSON object.", false);
                return;
            }

            body.add("recipe", parsed);
        }

        selectedId = id;
        waiting = true;
        setStatus(action == DataWorkbenchNetwork.SAVE_RECIPE ? "Saving and reloading..." : action == DataWorkbenchNetwork.REMOVE_RECIPE
                ? "Removing and reloading..." : "Undoing and reloading...", true);
        PacketDistributor.sendToServer(new DataWorkbenchNetwork.Request(action, stack, body.toString()));
        rebuildWidgets();
    }

    /** A shaped crafting template making the inspected item (or a stick). */
    private void newRecipe() {
        String result = stack.isEmpty() ? "minecraft:stick" : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        ResourceLocation rl = ResourceLocation.parse(result);
        selectedId = "";
        recipe = null;
        recipeIdField = "kubejs:workbench/" + rl.getPath();
        recipeText = "{\n  \"type\": \"minecraft:crafting_shaped\",\n  \"category\": \"misc\",\n  \"pattern\": [\n    \"##\",\n    \"##\"\n  ],\n"
                + "  \"key\": {\n    \"#\": { \"item\": \"minecraft:oak_planks\" }\n  },\n  \"result\": { \"id\": \"" + result + "\", \"count\": 1 }\n}";
        setStatus("New recipe: edit the JSON and the id, then Save.", true);
        rebuildWidgets();
    }

    private void initRecipes() {
        listW = Math.max(150, Math.min(230, (int) (pw * 0.45)));
        listX = px;
        rx = px + listW + 8;
        rw = pw - listW - 8;
        int y = contentTop;
        // Buttons sized to their labels; on a very narrow screen they share the width and labels shorten.
        int[] mws = new int[MODES.length];
        int sum = 0;

        for (int i = 0; i < MODES.length; i++)
            sum += mws[i] = font.width(MODE_LABELS[i]) + 8;

        int spare = listW - sum - (MODES.length - 1);

        for (int i = 0, mx = listX; i < MODES.length; i++) {
            mws[i] = spare >= 0 ? mws[i] + spare / MODES.length : Math.max(16, mws[i] + spare / MODES.length - 1);
            int bx = mx;
            mx += mws[i] + 1;
            final int mw = mws[i];
            String m = MODES[i];
            Button b = Button.builder(Component.literal(fit(MODE_LABELS[i], mw - 4)), x -> setMode(m))
                    .bounds(bx, y, mw, 16)
                    .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(switch (m) {
                        case "item" -> "Recipes making or using the inspected item";
                        case "search" -> "Every recipe (filtered by the search box)";
                        case "changed" -> "Recipes a script changed after loading (live differs from the file)";
                        case "added" -> "Recipes with no file: added by scripts or code";
                        default -> "Recipe files that are not loaded: removed by a script, or conditions off";
                    })))
                    .build();
            b.active = !m.equals(mode);
            addRenderableWidget(b);
        }

        y += 18;
        EditBox search = new EditBox(font, listX, y, listW - 40, 16, Component.literal("Search"));
        search.setMaxLength(100);
        search.setValue(query);
        search.setHint(Component.literal("search id, type, result").withStyle(ChatFormatting.DARK_GRAY));
        search.setResponder(v -> {
            if (!v.equals(query)) {
                query = v;
                queryTicks = 8;
            }
        });
        addRenderableWidget(search);
        addRenderableWidget(Button.builder(Component.literal("+ New"), b -> newRecipe()).bounds(listX + listW - 38, y, 38, 16)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Start a new shaped recipe for this item")))
                .build());
        listTop = y + 20;

        // Right pane: info lines, id + JSON source row, editor, action row.
        int ry = contentTop + 30;
        scriptsY = contentTop + 20;
        EditBox idBox = new EditBox(font, rx, ry, rw - 80, 16, Component.literal("Recipe id"));
        idBox.setMaxLength(200);
        idBox.setValue(recipeIdField);
        idBox.setHint(Component.literal("recipe id").withStyle(ChatFormatting.DARK_GRAY));
        idBox.setResponder(v -> recipeIdField = v);
        addRenderableWidget(idBox);
        Button live = Button.builder(Component.literal("Live"), b -> {
                    recipeText = str(recipe, "live", recipeText);
                    rebuildWidgets();
                }).bounds(rx + rw - 78, ry, 38, 16)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Load the recipe as the game has it now (after scripts)")))
                .build();
        Button orig = Button.builder(Component.literal("File"), b -> {
                    recipeText = str(recipe, "original", recipeText);
                    rebuildWidgets();
                }).bounds(rx + rw - 38, ry, 38, 16)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Load the recipe file as the mod or datapack wrote it (before scripts)")))
                .build();
        live.active = recipe != null && recipe.has("live");
        orig.active = recipe != null && recipe.has("original");
        addRenderableWidget(live);
        addRenderableWidget(orig);
        ry += 20;

        int actionY = contentBottom - 18;
        recipeBox = new net.minecraft.client.gui.components.MultiLineEditBox(font, rx, ry, rw, Math.max(30, actionY - 4 - ry),
                Component.literal("Pick a recipe on the left, or + New"), Component.literal("Recipe JSON"));
        // No setCharacterLimit: with one the box draws an "n/limit" counter under itself, over the Save row. Size is checked on send.
        recipeBox.setValue(recipeText);
        recipeBox.setValueListener(v -> recipeText = v);
        addRenderableWidget(recipeBox);

        boolean permitted = rPermitted();
        boolean hasText = !recipeText.isBlank();
        int bw = (rw - 6) / 4;
        Button out = Button.builder(Component.literal(fit(rTargetLabel(), bw - 6)), b -> {
                    rTarget = (rTarget + 1) % Math.max(1, rTargets().size());
                    rebuildWidgets();
                }).bounds(rx, actionY, bw, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(rTargetHint())))
                .build();
        Button undo = Button.builder(Component.literal("Undo"), b -> recipeAction(DataWorkbenchNetwork.UNDO_RECIPE)).bounds(rx + bw + 2, actionY, bw, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Drop your own edit of this id from the selected output and reload")))
                .build();
        Button remove = Button.builder(Component.literal("Remove"), b -> recipeAction(DataWorkbenchNetwork.REMOVE_RECIPE)).bounds(rx + 2 * (bw + 2), actionY, bw, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Remove this recipe from the game (undo brings it back)")))
                .build();
        Button save = Button.builder(Component.literal("Save"), b -> recipeAction(DataWorkbenchNetwork.SAVE_RECIPE)).bounds(rx + 3 * (bw + 2), actionY, rw - 3 * (bw + 2), 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(permitted
                        ? "Save the JSON under the id above to the selected output and reload. A new id adds a recipe."
                        : "Needs op (permission level from the server config)")))
                .build();
        out.active = rTargets().size() > 1;
        undo.active = permitted && !waiting && rEditedHere();
        remove.active = permitted && !waiting && recipe != null && recipe.has("live") && recipeIdField.trim().equals(selectedId);
        save.active = permitted && !waiting && hasText;
        addRenderableWidget(out);
        addRenderableWidget(undo);
        addRenderableWidget(remove);
        addRenderableWidget(save);
    }

    private String rTargetLabel() {
        JsonObject t = rCurrentTarget();
        return t == null ? "-" : str(t, "label", "?");
    }

    private String rTargetHint() {
        JsonObject t = rCurrentTarget();

        if (t == null)
            return "";

        return "Save to " + str(t, "label", "") + ": " + str(t, "hint", "") + (str(t, "id", "").equals("kubejs")
                ? ". Written as kubejs/server_scripts/foxstweaks_workbench.js, which runs after the pack's scripts."
                : ". A KubeJS script that changes the same recipe still wins over a datapack file.") + " Click to change.";
    }

    @Override
    public void tick() {
        super.tick();

        if (queryTicks > 0 && --queryTicks == 0) {
            queryTicks = -1;

            if (mode.equals("item") && !query.isBlank()) {
                mode = "search";
                lastMode = mode;
                rebuildWidgets();
            }

            requestList();
        }
    }

    private JsonArray listRows() {
        return recipeList != null && recipeList.has("rows") ? recipeList.getAsJsonArray("rows") : new JsonArray();
    }

    private int listVisible() {
        return Math.max(1, (contentBottom - listTop - 10) / LIST_ROW);
    }

    private static int originColor(String origin) {
        return switch (origin) {
            case "changed" -> 0xFFD060;
            case "added" -> 0x80E080;
            case "removed" -> 0xFF7070;
            case "disabled" -> 0xA05050;
            default -> 0xD0D0D0;
        };
    }

    private static String originLetter(String origin) {
        return switch (origin) {
            case "changed" -> "C";
            case "added" -> "A";
            case "removed" -> "R";
            case "disabled" -> "D";
            default -> "F";
        };
    }

    private static String originText(String origin, String source) {
        String where = source.isEmpty() ? "" : " (" + source + ")";
        return switch (origin) {
            case "changed" -> "changed by a script" + where;
            case "added" -> "added by a script or code (no file)";
            case "removed" -> "removed by a script" + where;
            case "disabled" -> "file not loaded: its conditions are off" + where;
            case "unknown" -> "unknown";
            default -> (source.startsWith("mod") || source.equals("vanilla") ? "from mod file" : "from datapack") + where;
        };
    }

    private void renderRecipes(GuiGraphics g, int mouseX, int mouseY) {
        g.fill(listX - 2, listTop - 2, listX + listW + 2, contentBottom + 2, 0x80000000);
        JsonArray rows = listRows();
        int visible = listVisible();
        listScroll = Math.max(0, Math.min(listScroll, rows.size() - visible));
        String hover = null;

        if (listWaiting && recipeList == null)
            g.drawString(font, "Loading...", listX + 2, listTop + 1, 0xA0A0A0);
        else if (rows.isEmpty())
            g.drawString(font, "No recipes.", listX + 2, listTop + 1, 0xA0A0A0);

        for (int i = 0; i < visible && i + listScroll < rows.size(); i++) {
            JsonObject r = rows.get(i + listScroll).getAsJsonObject();
            String id = str(r, "id", "?");
            String origin = str(r, "origin", "file");
            int y = listTop + i * LIST_ROW;

            if (id.equals(selectedId))
                g.fill(listX - 1, y - 1, listX + listW + 1, y + LIST_ROW - 1, 0x60FFFFFF);

            String role = str(r, "role", "");
            String lead = originLetter(origin) + (r.has("edited") ? "*" : " ") + (role.isEmpty() ? "" : role.equals("makes") ? "> " : "< ");
            g.drawString(font, lead, listX + 1, y, originColor(origin));
            int lw = font.width(lead);
            g.drawString(font, fit(id, listW - lw - 2), listX + 1 + lw, y, 0xE0E0E0);

            if (mouseX >= listX && mouseX < listX + listW && mouseY >= y && mouseY < y + LIST_ROW)
                hover = id + "\n" + str(r, "type", "") + (r.has("result") && !str(r, "result", "").isEmpty() ? "\nmakes " + str(r, "result", "") : "")
                        + "\n" + originText(origin, str(r, "source", "")) + (role.isEmpty() ? "" : role.equals("makes") ? "\n> makes this item" : "\n< uses this item")
                        + (r.has("edited") ? "\n* edited by you (KubeJS output)" : "");
        }

        int total = recipeList == null ? 0 : recipeList.get("total").getAsInt();
        String foot = rows.isEmpty() ? "" : (listScroll + 1) + "-" + Math.min(rows.size(), listScroll + visible) + " of " + total
                + (total > rows.size() ? " (first " + rows.size() + ")" : "");
        g.drawString(font, fit(foot, listW - 30), listX + 1, contentBottom - 8, 0x808080);
        g.drawString(font, "?", listX + listW - 8, contentBottom - 8, 0x808080);

        if (mouseX >= listX + listW - 10 && mouseX < listX + listW && mouseY >= contentBottom - 9 && mouseY < contentBottom + 1)
            hover = "F = file (mod or datapack)\nC = changed by a script\nA = added (no file)\nR = removed by a script\nD = file with its conditions off\n* = your edit\n> makes / < uses the item";

        // Right pane header.
        if (recipe != null) {
            String origin = str(recipe, "origin", "unknown");
            g.drawString(font, fit(str(recipe, "id", ""), rw), rx, contentTop, 0xFFFFFF);
            g.drawString(font, fit(str(recipe, "type", "?") + "  ·  " + originText(origin, str(recipe, "source", "")), rw), rx, contentTop + 10, originColor(origin));
            JsonArray hits = recipe.has("scripts") ? recipe.getAsJsonArray("scripts") : new JsonArray();
            String line;

            if (hits.isEmpty())
                line = "No KubeJS script names this id.";
            else {
                JsonObject h = hits.get(0).getAsJsonObject();
                line = "Script: " + str(h, "file", "") + ":" + str(h, "line", "") + (hits.size() > 1 ? "  (+" + (hits.size() - 1) + ", hover)" : "  (hover)");
            }

            g.drawString(font, fit(line, rw), rx, scriptsY, hits.isEmpty() ? 0x808080 : 0xFFD060);

            if (!hits.isEmpty() && mouseX >= rx && mouseX < rx + rw && mouseY >= scriptsY && mouseY < scriptsY + 9) {
                StringBuilder sb = new StringBuilder("KubeJS lines naming this id:");

                for (JsonElement e : hits) {
                    JsonObject h = e.getAsJsonObject();

                    if (h.has("more"))
                        sb.append("\n... ").append(h.get("more").getAsInt()).append(" more");
                    else
                        sb.append("\n").append(str(h, "file", "")).append(":").append(str(h, "line", "")).append("  ").append(str(h, "text", ""));
                }

                hover = sb.toString();
            }
        }
        else if (!selectedId.isEmpty() && waiting)
            g.drawString(font, "Loading " + fit(selectedId, rw - 50) + "...", rx, contentTop, 0xA0A0A0);
        else if (recipeText.isBlank())
            g.drawString(font, "Pick a recipe on the left.", rx, contentTop, 0xA0A0A0);
        else
            g.drawString(font, "New recipe", rx, contentTop, 0xFFFFFF);

        if (hover != null) {
            List<FormattedCharSequence> lines = new ArrayList<>();

            for (String part : hover.split("\n"))
                lines.addAll(font.split(Component.literal(part), Math.max(160, width / 2)));

            g.renderTooltip(font, lines, mouseX, mouseY);
        }
    }

    private boolean clickList(double mouseX, double mouseY) {
        if (mouseX < listX || mouseX >= listX + listW || mouseY < listTop || mouseY >= listTop + listVisible() * LIST_ROW)
            return false;

        int i = (int) ((mouseY - listTop) / LIST_ROW) + listScroll;
        JsonArray rows = listRows();

        if (i < 0 || i >= rows.size())
            return false;

        selectRecipe(str(rows.get(i).getAsJsonObject(), "id", ""));
        return true;
    }

    // ---- rendering ----

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);

        if (!stack.isEmpty()) {
            g.renderItem(stack, px, top - 2);
            g.drawString(font, fit(stack.getHoverName().getString() + "  " + itemField, pw - 140), px + 20, top + 2, 0xFFFFFF);
        }
        else
            g.drawString(font, "Data Workbench", px, top + 2, 0xFFFFFF);

        g.drawString(font, "Data Workbench", px + pw - font.width("Data Workbench"), top + 2, 0x808080);

        if (tab == TAB_INSPECT)
            renderInspect(g);
        else if (tab == TAB_CROP)
            renderCrop(g);
        else
            renderRecipes(g, mouseX, mouseY);

        int statusW = tab == TAB_CROP && saveButton != null ? pw - 216 : pw;
        String line = waiting ? "Working..." : status;
        List<FormattedCharSequence> lines = font.split(Component.literal(line), Math.max(60, statusW));

        for (int i = 0; i < Math.min(2, lines.size()); i++)
            g.drawString(font, lines.get(i), px, height - 26 + i * 10, statusOk ? 0xA0E0A0 : 0xFF8080);
    }

    private void renderInspect(GuiGraphics g) {
        List<Line> lines = inspectLines();
        int lineH = 10;
        int visible = (contentBottom - contentTop) / lineH;
        scroll = Math.max(0, Math.min(scroll, lines.size() - visible));
        g.fill(px - 4, contentTop - 4, px + pw + 4, contentBottom + 2, 0x80000000);

        for (int i = 0; i < visible && i + scroll < lines.size(); i++) {
            Line l = lines.get(i + scroll);
            g.drawString(font, fit(l.text, pw - l.indent), px + l.indent, contentTop + i * lineH, l.color);
        }

        if (lines.size() > visible)
            g.drawString(font, (scroll + 1) + "-" + Math.min(lines.size(), scroll + visible) + "/" + lines.size(),
                    px + pw - 50, contentBottom - 9, 0x808080);
    }

    private record Line(String text, int color, int indent) {
    }

    private List<Line> inspectLines() {
        List<Line> out = new ArrayList<>();

        if (data == null) {
            out.add(new Line(waiting ? "Loading..." : "Nothing inspected yet.", 0xA0A0A0, 0));
            return out;
        }

        if (!data.has("item"))
            return out;

        JsonObject b = botany();

        if (b != null) {
            out.add(new Line("Botany Pots", 0xFFD080, 0));

            if (b.has("error"))
                out.add(new Line("error: " + str(b, "error", ""), 0xFF8080, 8));
            else {
                JsonArray crops = crops();

                if (crops.isEmpty())
                    out.add(new Line("Crop: none - this item does not grow in a pot. Open the Pot crop tab to add one.", 0xFF8080, 8));
                else {
                    for (JsonElement c : crops)
                        out.add(new Line("Crop: " + str(c.getAsJsonObject(), "id", "?") + "  (" + str(c.getAsJsonObject(), "type", "?") + ")" + fileNote(c.getAsJsonObject()), 0xA0E0A0, 8));

                    if (crops.size() > 1)
                        out.add(new Line(crops.size() + " crops match this item; the pot uses only one of them.", 0xFFC060, 8));
                }

                JsonArray soils = b.getAsJsonArray("soils");
                out.add(new Line(soils.isEmpty() ? "Soil: no" : "Soil: " + join(soils), 0xD0D0D0, 8));
            }
        }
        else
            out.add(new Line("Botany Pots: not installed", 0x808080, 0));

        section(out, "Item tags", data.getAsJsonArray("tags"), -1);

        if (data.has("blockTags")) {
            out.add(new Line("Places block: " + str(data, "block", "?"), 0xFFD080, 0));
            section(out, "Block tags", data.getAsJsonArray("blockTags"), -1);
        }

        recipeSection(out, "Recipes using it", "recipesUsing");
        recipeSection(out, "Recipes making it", "recipesMaking");
        return out;
    }

    private String fileNote(JsonObject crop) {
        JsonArray files = crop.getAsJsonArray("files");
        return files == null || files.isEmpty() ? "" : "  [edited: " + str(files.get(0).getAsJsonObject(), "path", "") + "]";
    }

    private void section(List<Line> out, String title, JsonArray arr, int total) {
        int n = arr == null ? 0 : arr.size();
        out.add(new Line(title + " (" + (total >= 0 ? total : n) + ")", 0xFFD080, 0));

        if (arr != null)
            for (JsonElement e : arr)
                out.add(new Line(e.getAsString(), 0xD0D0D0, 8));
    }

    private void recipeSection(List<Line> out, String title, String key) {
        JsonArray arr = data.has(key) ? data.getAsJsonArray(key) : new JsonArray();
        int total = data.has(key + "Count") ? data.get(key + "Count").getAsInt() : arr.size();
        out.add(new Line(title + " (" + total + (total > arr.size() ? ", first " + arr.size() + " shown" : "") + ")", 0xFFD080, 0));

        for (JsonElement e : arr) {
            JsonObject o = e.getAsJsonObject();
            out.add(new Line(str(o, "id", "?") + "  " + str(o, "type", ""), 0xD0D0D0, 8));
        }
    }

    private void renderCrop(GuiGraphics g) {
        JsonObject b = botany();

        if (data == null) {
            g.drawString(font, waiting ? "Loading..." : "Nothing inspected yet.", px, contentTop, 0xA0A0A0);
            return;
        }

        if (b == null || base == null) {
            g.drawString(font, "Botany Pots is not installed on the server.", px, contentTop, 0xFF8080);
            return;
        }

        int x = px, y = contentTop + 5;
        g.drawString(font, "Block", x, y, 0xD0D0D0);
        y += ROW;
        g.drawString(font, "Soil", x, y, 0xD0D0D0);
        y += ROW;
        g.drawString(font, "Grow s", x, y, 0xD0D0D0);
        g.drawString(font, "Light", x + 44 + 44, y, 0xD0D0D0);
        g.drawString(font, "Yield", x + 44 + 110, y, 0xD0D0D0);
        y += ROW;
        g.drawString(font, "Drops", x, y, 0xD0D0D0);
        y += ROW;

        if (drops == Drops.LIST) {
            g.drawString(font, "item / count / chance", x, y - 13, 0x808080);
            y += ROW * shownDropRows();
        }

        g.drawString(font, "Save to", x, y, 0xD0D0D0);

        // Right column: what the crop is now, where it saves, drops preview.
        int rx = px + leftW + 10, rw = pw - leftW - 10;
        List<Line> info = new ArrayList<>();
        JsonArray crops = crops();

        if (crops.isEmpty())
            info.add(new Line("No crop yet. Saving adds one.", 0xFFC060, 0));
        else {
            info.add(new Line("Editing crop " + writeId, 0xA0E0A0, 0));

            if (crops.size() > 1)
                info.add(new Line(crops.size() + " crops match this item.", 0xFFC060, 0));
        }

        if (writeId.startsWith("foxstweaks:") || crops.isEmpty())
            info.add(new Line("Recipe id: " + writeId, 0xA0A0A0, 0));
        else
            info.add(new Line("Saving overrides the mod's file with the same id; Delete file brings it back.", 0xA0A0A0, 0));

        JsonObject t = currentTarget();

        if (t != null) {
            ResourceLocation rl = ResourceLocation.tryParse(writeId);
            String rel = rl == null ? "?" : "data/" + rl.getNamespace() + "/recipe/" + rl.getPath() + ".json";
            info.add(new Line("File: " + rel, 0xA0A0A0, 0));
            info.add(new Line("In: " + str(t, "hint", ""), 0xA0A0A0, 0));

            if (fileInTarget())
                info.add(new Line("A file already exists there.", 0xFFC060, 0));
        }

        if (drops == Drops.LIST && hiddenDropRows() > 0)
            info.add(new Line(hiddenDropRows() + " more drop row(s) kept but hidden at this GUI scale.", 0xFFC060, 0));

        if (!data.has("permitted") || !data.get("permitted").getAsBoolean())
            info.add(new Line("You can look, but saving needs op.", 0xFF8080, 0));

        if (preview != null) {
            info.add(new Line("", 0, 0));
            info.add(new Line("Drops of " + (previewFor.isEmpty() ? "block" : previewFor) + " (avg of 20, no tool):", 0xFFD080, 0));

            if (preview.isEmpty())
                info.add(new Line("nothing - use an item list", 0xFF8080, 0));

            for (JsonElement e : preview) {
                JsonObject d = e.getAsJsonObject();

                if (d.has("error"))
                    info.add(new Line("error: " + str(d, "error", ""), 0xFF8080, 0));
                else
                    info.add(new Line(String.format(Locale.ROOT, "%.2f x %s", d.get("avg").getAsDouble(), str(d, "item", "?")), 0xD0D0D0, 0));
            }
        }

        int iy = contentTop;
        List<FormattedCharSequence> wrapped = new ArrayList<>();
        List<Integer> colors = new ArrayList<>();

        for (Line l : info)
            for (FormattedCharSequence s : font.split(Component.literal(l.text), Math.max(40, rw))) {
                wrapped.add(s);
                colors.add(l.color);
            }

        int visible = (contentBottom - contentTop) / 10;
        infoScroll = Math.max(0, Math.min(infoScroll, wrapped.size() - visible));

        for (int i = 0; i < visible && i + infoScroll < wrapped.size(); i++)
            g.drawString(font, wrapped.get(i + infoScroll), rx, iy + i * 10, colors.get(i + infoScroll));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (tab == TAB_INSPECT) {
            scroll -= (int) Math.signum(scrollY) * 3;
            return true;
        }

        if (tab == TAB_RECIPES) {
            if (mouseX < listX + listW + 4) {
                listScroll -= (int) Math.signum(scrollY) * 3;
                return true;
            }

            return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        }

        if (mouseX > px + leftW) {
            infoScroll -= (int) Math.signum(scrollY) * 2;
            return true;
        }

        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (tab == TAB_RECIPES && button == 0 && clickList(mouseX, mouseY))
            return true;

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

    private static Double num(String s) {
        try {
            return Double.parseDouble(s.trim().replace(',', '.'));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String fmt(double d) {
        return d == Math.rint(d) ? Long.toString((long) d) : String.format(Locale.ROOT, "%.2f", d).replaceAll("0+$", "");
    }

    private static String join(JsonArray arr) {
        List<String> parts = new ArrayList<>();
        arr.forEach(e -> parts.add(e.getAsString()));
        return String.join(", ", parts);
    }

    // ---- dev hooks ----

    public JsonObject devData() {
        return data;
    }

    public JsonObject devBuildRecipe() {
        return buildRecipe();
    }

    public boolean devWaiting() {
        return waiting;
    }

    public String devStatus() {
        return status;
    }

    public void devTab(int t) {
        setTab(t);
    }

    public void devSetBlock(String b) {
        block = b;
        rebuildWidgets();
    }

    public void devSetGrow(String s) {
        grow = s;
        rebuildWidgets();
    }

    public void devSave() {
        save();
    }

    public void devDelete() {
        delete();
    }

    public String devWriteId() {
        return writeId;
    }

    public boolean devSetTarget(String id) {
        JsonArray t = targets();

        for (int i = 0; i < t.size(); i++) {
            if (str(t.get(i).getAsJsonObject(), "id", "").equals(id)) {
                target = i;
                pickedTarget = id;
                rebuildWidgets();
                return true;
            }
        }

        return false;
    }

    public String devTarget() {
        JsonObject t = currentTarget();
        return t == null ? null : str(t, "id", "");
    }

    public void devSetDrops(String item, int count, double chance) {
        drops = Drops.LIST;
        clearDropRows();
        dropRows[0][0] = item;
        dropRows[0][1] = Integer.toString(count);
        dropRows[0][2] = fmt(chance);
        rebuildWidgets();
    }

    public JsonArray devPreview() {
        return preview;
    }

    public void devPreviewDrops() {
        requestPreview();
    }

    public void devInspect(String id) {
        itemField = id;
        rebuildWidgets();
        inspectTyped();
    }

    public void devRecipeMode(String m, String q) {
        query = q;
        queryTicks = -1;
        mode = m;
        lastMode = m;
        recipeList = null;
        requestList();
        rebuildWidgets();
    }

    public JsonObject devRecipeList() {
        return listWaiting ? null : recipeList;
    }

    public void devSelectRecipe(String id) {
        selectRecipe(id);
    }

    /** The selected recipe's detail once it has arrived for that id, else null. */
    public JsonObject devRecipe() {
        return recipe != null && str(recipe, "id", "").equals(selectedId) ? recipe : null;
    }

    public String devRecipeText() {
        return recipeText;
    }

    public void devSetRecipeText(String text) {
        recipeText = text;
        rebuildWidgets();
    }

    public void devSetRecipeId(String id) {
        recipeIdField = id;
        rebuildWidgets();
    }

    public boolean devSetRecipeTarget(String id) {
        JsonArray t = rTargets();

        for (int i = 0; i < t.size(); i++) {
            if (str(t.get(i).getAsJsonObject(), "id", "").equals(id)) {
                rTarget = i;
                rebuildWidgets();
                return true;
            }
        }

        return false;
    }

    public void devRecipeSave() {
        recipeAction(DataWorkbenchNetwork.SAVE_RECIPE);
    }

    public void devRecipeRemove() {
        recipeAction(DataWorkbenchNetwork.REMOVE_RECIPE);
    }

    public void devRecipeUndo() {
        recipeAction(DataWorkbenchNetwork.UNDO_RECIPE);
    }

    public void devNewRecipe() {
        newRecipe();
    }

    public void devClickRow(int index) {
        clickList(listX + 4, listTop + (index - listScroll) * LIST_ROW + 2);
    }

    /** Widgets that stick out of the screen, overlap each other, or labels wider than their button. */
    public List<String> devLayoutProblems() {
        List<String> out = new ArrayList<>();
        var widgets = children().stream().filter(c -> c instanceof net.minecraft.client.gui.components.AbstractWidget)
                .map(c -> (net.minecraft.client.gui.components.AbstractWidget) c).toList();

        for (int i = 0; i < widgets.size(); i++) {
            var a = widgets.get(i);

            if (a.getX() < 0 || a.getY() < 0 || a.getX() + a.getWidth() > width || a.getY() + a.getHeight() > height)
                out.add("off screen: " + a.getMessage().getString() + " " + a.getRectangle());

            if (a instanceof Button && font.width(a.getMessage()) > a.getWidth() - 4)
                out.add("label cut: " + a.getMessage().getString() + " (" + font.width(a.getMessage()) + " > " + (a.getWidth() - 4) + ")");

            for (int j = i + 1; j < widgets.size(); j++) {
                var b = widgets.get(j);

                if (a.getRectangle().overlaps(b.getRectangle()))
                    out.add("overlap: " + a.getMessage().getString() + " / " + b.getMessage().getString());
            }
        }

        if (tab == TAB_CROP && contentTop + ROW * (drops == Drops.LIST ? 5 + shownDropRows() : 5) > height - 30)
            out.add("crop form taller than the screen");

        return out;
    }
}
