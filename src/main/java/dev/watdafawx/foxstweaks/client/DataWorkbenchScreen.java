package dev.watdafawx.foxstweaks.client;

import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Locale;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.watdafawx.foxstweaks.client.datawb.PanelHost;
import dev.watdafawx.foxstweaks.client.datawb.WorkbenchPanel;
import dev.watdafawx.foxstweaks.client.datawb.WorkbenchPanels;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitIconButton;
import dev.watdafawx.foxstweaks.client.search.SearchWords;
import dev.watdafawx.foxstweaks.datawb.DataWorkbenchNetwork;
import net.minecraft.ChatFormatting;
import dev.watdafawx.foxstweaks.client.WorkbenchUi.Tip;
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
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.watdafawx.foxstweaks.TextMatch;

/**
 * Data Workbench screen: inspect an item (tags, recipes, Botany Pots status) and edit its Botany Pots crop.
 * All data comes from the server as JSON ({@link DataWorkbenchNetwork}); saving sends the finished recipe JSON, which
 * the server validates with Botany Pots' own codec before writing it and reloading.
 *
 * <p>The crop editor works on a copy of a base recipe (the item's current crop, else Botany Pots' generator-style
 * suggestion) and only overwrites the keys it shows, so fields it does not know (display, functions, load conditions)
 * survive a save.
 */
public class DataWorkbenchScreen extends Screen implements KitScaled {
    @Override
    public KitScaleBinding scaleBinding() {
        return HologramEditorScale.workbenchBinding();
    }

    private static final int TAB_INSPECT = 0;
    private static final int TAB_CROP = 1;
    private static final int TAB_RECIPES = 2;
    private static final int TAB_MISSING = 3;
    private static final int TAB_BROKEN = 4;
    private static final int TAB_MARKET = 5;
    private static final int TAB_TAGS = 6;
    /** Plug-in panels ({@code client/datawb}) are tab {@code TAB_PANELS + index}, on a second tab row. */
    private static final int TAB_PANELS = 7;
    private static final int MARKET_ROW = 20;
    private static final int[] MARKET_COUNTS = {1, 2, 4, 8, 16, 32, 64};
    private static final int MISSING_ROW = 20;
    private static final String[] MODES = {"item", "search", "changed", "added", "removed"};
    private static final String[] MODE_LABELS = {"Item", "All", "Changed", "Added", "Removed"};
    private static final int LIST_ROW = 20;
    private static final int ROW = 22;
    /** The row of column names above the drop list. */
    private static final int DROP_HEAD = 10;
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
    private final List<WorkbenchPanel> panels = WorkbenchPanels.create(new Host());
    private JsonObject data;
    private boolean waiting;
    /** The last inspect reply, kept while {@link #data} is being asked for again. */
    private JsonObject shownData;
    private int contextTicks;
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
    /** Ticks until the Broken search is sent to the server (the list is capped, so the server filters too). */
    private int bQueryTicks = -1;
    private JsonObject recipeList;
    private boolean listWaiting;
    private int listScroll;
    private String selectedId = "";
    private JsonObject recipe;
    private String recipeText = "";
    private String recipeIdField = "";
    private int rTarget = -1;
    private net.minecraft.client.gui.components.MultiLineEditBox recipeBox;
    /** The tab the widgets were last built for, so a rebuild only carries text focus across a tab switch for the item id box. */
    private int focusTab;
    private int listX, listW, listTop, rx, rw, scriptsY;

    // Missing crops state.
    private static boolean mSaplings;
    private JsonObject missing;
    private boolean missingWaiting;
    private String mQuery = "";
    private int mScroll;
    private int mTarget = -1;
    private long fixArmedUntil;
    private int mListTop;
    private Button mFixAll;
    private int mFixW;

    // Market state (Farming for Blockheads). The price and category survive reopening the screen.
    private static String marketMode = "unsold";
    private static String marketCat = "auto";
    private static String marketPay = "minecraft:emerald";
    private static int marketCount = 1;
    /** "plants" (candidates found through tags and pot crops) or "any" (the whole item registry). */
    private static String marketScope = "plants";
    /** Any scope: rows asked of the server (grows by a page when the list is scrolled to its end). */
    private int mkLimit = 100;
    /** Any scope: the item listed first (the inspected or held one). */
    private String mkFirst = "";
    private boolean mkSeeded;
    private Button mkHeld;
    private JsonObject market;
    private boolean marketWaiting;
    private String mkQuery = "";
    private int mkScroll;
    private int mkTarget = -1;
    private long mkArmedUntil;
    private int mkListTop;
    /** Ticks until the search is sent to the server (the list is capped, so it filters too); -1 = none. */
    private int mkQueryTicks = -1;
    /** Ticks until a list request the server rate-limited is sent again; -1 = none. */
    private int mkRetryTicks = -1;
    private Button mkAddAll;
    private int mkAddAllW;
    /** The Inspect tab's "Add to market" button, null when it does not apply. */
    private Button marketAddButton;
    private boolean marketAddedFromInspect;
    /** The Inspect tab's "Tags..." button, null when no item is inspected. */
    private Button inspectTagsButton;

    // Broken recipes state.
    private JsonObject broken;
    private boolean brokenWaiting;
    private String bQuery = "";
    private int bScroll;
    private int bTarget = -1;
    private long bArmedUntil;
    private int bListTop, bListBottom;
    private Button bFixAll;
    private int bFixW;
    private String bSelected = "";
    private JsonObject bDetail;
    private int bDetailScroll;

    // Reload: off = save several changes and reload once (the server then reminds in chat).
    private static boolean autoReload = true;
    // A dedicated server whose watchdog (max-tick-time) is armed can be killed by a slow reload: Auto goes off once per
    // session when the server says so, and turning it back on warns.
    private static long watchdogMs = -1;
    private static boolean watchdogHandled;
    private boolean unreloaded;
    private Button reloadButton;

    // Layout, set in init.
    private int px, pw, top, contentTop, contentBottom, leftW;
    /** Height of the tool row and of the bottom bar's buttons. */
    private static final int BAR = 18;
    /** Under the tool row; the rows of a full-width well, inside its edge; where the recipe's two info lines end. */
    private int bodyTop, lx, lw, rHeadRight;
    private int actionBarY, bottomRightW, globalLeft, headerIconX = -1;
    private boolean headerSub;
    private int inspectScrollR, inspectLeftW;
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
        // The recipe studio's own screens (client/datawb) take their replies while they are open. Anything else (a
        // batched reload finishing, an inspect answer) still goes to the workbench underneath, or it would keep
        // stale data and a waiting flag that never clears.
        else if (Minecraft.getInstance().screen instanceof dev.watdafawx.foxstweaks.client.datawb.WorkbenchSubScreen sub) {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();

            if (str(o, "kind", "").equals("feature") && str(o, "feature", "").equals(dev.watdafawx.foxstweaks.client.datawb.StudioScreen.FEATURE))
                sub.receive(o);
            else
                sub.workbench().accept(o);
        }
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

        if (json.has("unreloaded"))
            unreloaded = json.get("unreloaded").getAsBoolean();

        if (kind.equals("reload")) {
            waiting = false;
            boolean ok = json.has("ok") && json.get("ok").getAsBoolean();
            setStatus(str(json, "message", ""), ok);

            if (ok) {
                // Everything shown came from the old data.
                data = null;
                loadedFor = "";
                recipeList = null;
                missing = null;
                market = null;
                tgList = null;
                tgDetail = null;
                broken = null;
                bDetail = null;
                panels.forEach(WorkbenchPanel::invalidate);

                if (!selectedId.isEmpty() && tab == TAB_RECIPES)
                    selectRecipe(selectedId);

                if (!bSelected.isEmpty())
                    requestBrokenDetail(bSelected);
            }

            rebuildWidgets();
            return;
        }

        if (kind.equals("feature")) {
            waiting = false;

            if (json.has("message"))
                setStatus(str(json, "message", ""), !json.has("ok") || json.get("ok").getAsBoolean());

            for (WorkbenchPanel p : panels)
                if (p.id().equals(str(json, "feature", "")))
                    p.receive(json);

            return;
        }

        if (kind.equals("tags")) {
            tgListWaiting = false;

            // The server turned the list away (one a second): ask again shortly.
            if (json.has("limited")) {
                tgRetryTicks = 22;
                return;
            }

            // A list for the other registry (switched while it was in flight): the right one is on its way.
            if (!str(json, "registry", tgRegistry()).equals(tgRegistry()))
                return;

            tgList = json;

            if (json.has("error"))
                setStatus(str(json, "error", ""), false);

            rebuildWidgets();
            return;
        }

        if (kind.equals("tagMembers") || kind.equals("tagItem")) {
            tgDetailWaiting = false;

            if (json.has("message")) {
                waiting = false;
                setStatus(str(json, "message", ""), !json.has("ok") || json.get("ok").getAsBoolean());

                // Replace in recipes: a preview arms the confirm click, a failure or the real run disarms it.
                if (json.has("repPreview")) {
                    tgRepCount = json.get("repPreview").getAsInt();
                    tgRepUntil = tgRepCount > 0 ? System.currentTimeMillis() + 8000 : 0;
                }
                else if (json.has("repDone") || (json.has("ok") && !json.get("ok").getAsBoolean()))
                    tgRepUntil = 0;

                // A written tag changes the inspected item's tags and every count in the list.
                if (json.has("saved")) {
                    data = null;
                    loadedFor = "";
                    tgList = null;
                }
            }

            if (json.has("error")) {
                tgDetail = null;
                setStatus(str(json, "error", ""), false);
                rebuildWidgets();
                return;
            }

            // An answer to a tag or item the player has left since: the newer request is on its way.
            boolean fresh = kind.equals(tgItemMode ? "tagItem" : "tagMembers") && str(json, "tag", "").equals(tgNorm())
                    && str(json, "registry", tgRegistry()).equals(tgRegistry())
                    && (!tgItemMode || str(json, "item", "").equals(tgItemId()));

            if (!fresh) {
                if (json.has("message"))
                    rebuildWidgets();

                return;
            }

            tgDetail = json;
            java.util.Set<String> valid = new java.util.HashSet<>(tgAddable());
            tgChecked.retainAll(valid);

            if (tgItemMode && !tgItemId().equals(tgItemFor)) {
                tgItemFor = tgItemId();
                tgChecked.clear();
                tgAutoSet = new java.util.LinkedHashSet<>();
                tgUserOn.clear();
                tgUserOff.clear();
                tgAutoFor = "";

                for (JsonObject r : tgRows("suggestions"))
                    if (flag(r, "self") && !flag(r, "inTarget"))
                        tgChecked.add(str(r, "item", ""));
            }

            // The server's smart picks: fill an empty box, check what belongs with the item (a follow-up request may follow).
            if (tgApplySmart())
                return;

            rebuildWidgets();
            return;
        }

        if (kind.equals("market")) {
            marketWaiting = false;
            waiting = false;

            // The server turned the scan away (one a second): ask again shortly instead of waiting for ever.
            if (json.has("limited")) {
                mkRetryTicks = 22;
                return;
            }

            // An answer to a list the player has left (mode switched while it was in flight): ask for the current one.
            // (A plain list also has to be for the search now in the box; a write's reply is kept, it carries the message.)
            if (json.has("mode") && (!str(json, "mode", "").equals(marketMode) || !str(json, "scope", "plants").equals(marketScope)
                    || !json.has("message") && !str(json, "query", "").equals(mkQuery.trim()))) {
                market = null;
                requestMarket();
                return;
            }

            market = json;

            if (json.has("error"))
                setStatus(str(json, "error", ""), false);
            else if (json.has("message"))
                setStatus(str(json, "message", ""), !json.has("ok") || json.get("ok").getAsBoolean());

            // The Inspect tab's "sold" follows an add made from it without a new inspect: asking again right after a
            // write can land inside the server's inspect gap, which drops the request without a reply.
            JsonObject info = marketInfo();

            if (json.has("fixed") && info != null && marketAddedFromInspect)
                info.addProperty("sold", true);

            marketAddedFromInspect = false;

            rebuildWidgets();
            return;
        }

        if (kind.equals("broken")) {
            brokenWaiting = false;
            waiting = false;
            broken = json;

            if (json.has("message"))
                setStatus(str(json, "message", ""), !json.has("ok") || json.get("ok").getAsBoolean());

            if (json.has("fixed")) {
                recipeList = null;

                // Re-inspected when an item tab opens: asking now can land inside the server's inspect gap,
                // which drops the request and left the screen waiting for good.
                data = null;
                loadedFor = "";

                if (!bSelected.isEmpty())
                    requestBrokenDetail(bSelected);
            }

            rebuildWidgets();
            return;
        }

        if (kind.equals("brokenDetail")) {
            if (str(json, "id", "").equals(bSelected)) {
                bDetail = json;
                bDetailScroll = 0;
            }

            return;
        }

        if (kind.equals("preview")) {
            if (json.has("drops")) {
                preview = json.getAsJsonArray("drops");
                previewFor = str(json, "block", "");
            }
            else
                setStatus(str(json, "error", "No preview"), false);
            return;
        }

        if (kind.equals("missing")) {
            missingWaiting = false;
            waiting = false;
            missing = json;

            if (json.has("error"))
                setStatus(str(json, "error", ""), false);
            else if (json.has("message"))
                setStatus(str(json, "message", ""), !json.has("ok") || json.get("ok").getAsBoolean());

            // A fix changed crops: the inspected item's data is stale now.
            if (json.has("fixed") && !stack.isEmpty()) {
                data = null;
                loadedFor = "";
            }

            rebuildWidgets();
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
        shownData = json;

        if (json.has("maxTickMs") && json.get("maxTickMs").isJsonPrimitive()) {
            watchdogMs = json.get("maxTickMs").getAsLong();

            if (watchdogMs > 0 && !watchdogHandled) {
                watchdogHandled = true;
                autoReload = false;
                setStatus("This server stops itself if a tick takes over " + (watchdogMs / 1000) + " s (max-tick-time), and a reload in a big pack can. Auto is off: save, then press Reload.", false);
            }
        }

        if (json.has("enabled") && !json.get("enabled").getAsBoolean())
            setStatus("The Data Workbench is turned off on this server.", false);
        else if (json.has("message"))
            setStatus(json.get("message").getAsString(), !json.has("ok") || json.get("ok").getAsBoolean());

        String item = str(json, "item", "");
        boolean saved = json.has("ok") && json.get("ok").getAsBoolean();

        if (!item.equals(loadedFor) || saved)
            loadEditor();

        // The plug-in tabs show nothing of this but the context column, which reads it live: rebuilding would take the cursor out of a field.
        if (panel() == null)
            rebuildWidgets();
    }

    /** What the context column shows: the current reply, or the last one for the same item while a new one is on its way. */
    private JsonObject contextData() {
        return data != null ? data : shownData;
    }

    /**
     * A save or reload drops {@link #data}, and only the item tabs ask for it again, so the context column beside the others
     * would say "Loading..." for good. The server turns away an inspect within 250 ms of the last one without a reply: ask again.
     */
    private void refreshContext() {
        if (context == null || data != null || waiting || stack.isEmpty() || !serverHasIt() || --contextTicks > 0)
            return;

        contextTicks = 20;
        PacketDistributor.sendToServer(new DataWorkbenchNetwork.Request(DataWorkbenchNetwork.INSPECT, stack, "{}"));
    }

    public ItemStack devStack() {
        return stack;
    }

    /** For the dev checks: whether the context column has something to show for the picked item. */
    public boolean devContextLoaded() {
        JsonObject d = contextData();
        return context == null || stack.isEmpty() || d != null && str(d, "item", "").equals(stackId());
    }

    public boolean devContextFresh() {
        return context == null || stack.isEmpty() || data != null;
    }

    private void sendEdit(int action, JsonObject body) {
        if (!serverHasIt())
            return;

        waiting = true;
        setStatus((action == DataWorkbenchNetwork.DELETE ? "Deleting" : "Saving") + (autoReload ? " and reloading..." : "..."), true);
        PacketDistributor.sendToServer(new DataWorkbenchNetwork.Request(action, stack, withReload(body).toString()));
    }

    /** Every write says whether the server reloads after it (Auto) or leaves that to Reload / /reload. */
    private static JsonObject withReload(JsonObject body) {
        body.addProperty("reload", autoReload);
        return body;
    }

    private void reloadNow() {
        if (!serverHasIt() || waiting)
            return;

        waiting = true;
        setStatus("Reloading data packs and scripts...", true);
        PacketDistributor.sendToServer(new DataWorkbenchNetwork.Request(DataWorkbenchNetwork.RELOAD, ItemStack.EMPTY, "{}"));
        rebuildWidgets();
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

    /**
     * Every reply, tab switch and keystroke-driven filter calls rebuildWidgets(), which throws all widgets away and
     * makes new ones, so the box you were typing in lost focus mid-word. Remember the focused text box by its label
     * and cursor and give focus back to its replacement.
     */
    @Override
    protected void rebuildWidgets() {
        String label = null;
        int cursor = 0;
        boolean recipeFocused = recipeBox != null && getFocused() == recipeBox && recipeBox.isFocused();
        int recipeCursor = 0;
        boolean sameTab = focusTab == tab;

        if (getFocused() instanceof EditBox eb && eb.isFocused()) {
            label = eb.getMessage().getString();
            cursor = eb.getCursorPosition();
        }

        if (recipeFocused) {
            recipeCursor = recipeBox.textField.cursor();
        }

        super.rebuildWidgets();
        focusTab = tab;

        // The multi-line recipe editor is not an EditBox: give it its focus and cursor back too.
        if (recipeFocused && recipeBox != null) {
            setFocused(recipeBox);
            recipeBox.setFocused(true);
            recipeBox.textField.seekCursor(net.minecraft.client.gui.components.Whence.ABSOLUTE, Math.min(recipeCursor, recipeBox.getValue().length()));
        }

        if (label == null)
            return;

        // Another tab's "Search" box is not this one: only the item id box exists on every tab.
        if (!sameTab && !label.equals("Item id") && !label.equals("Search items"))
            return;

        for (var child : children()) {
            if (child instanceof EditBox eb && eb.getMessage().getString().equals(label)) {
                setFocused(eb);
                eb.setFocused(true);
                eb.setCursorPosition(Math.min(cursor, eb.getValue().length()));
                eb.setHighlightPos(eb.getCursorPosition());
                break;
            }
        }
    }

    @Override
    protected void init() {
        WorkbenchLook.refreshTheme();
        focusTab = tab;

        if (tab == TAB_MARKET && !marketLoaded())
            tab = TAB_INSPECT;

        layout();
        bottomRightW = 0;
        initHeader();
        initSidebar();
        initColumns();
        recipeBox = null;
        mFixAll = null;
        bFixAll = null;
        mkAddAll = null;
        marketAddButton = null;
        inspectTagsButton = null;
        tgAdd = null;
        tgAll = null;

        // A window too small for a grid column shows the grid instead of the tab while "Items" is on.
        if (gridW == 0 && gridOpen) {
            initGrid(px, pw);
            return;
        }

        if (panel() != null) {
            panel().init();
            return;
        }

        if (tab == TAB_TAGS) {
            initTags();
            return;
        }

        if (tab == TAB_MARKET) {
            if (market == null && !marketWaiting)
                requestMarket();

            initMarket();
            return;
        }

        if (tab == TAB_BROKEN) {
            if (broken == null && !brokenWaiting)
                requestBroken();

            initBroken();
            return;
        }

        if (tab == TAB_MISSING) {
            if (missing == null && !missingWaiting)
                requestMissing();

            initMissing();
            return;
        }

        if (tab == TAB_CROP)
            initCrop();
        else if (tab == TAB_INSPECT)
            initInspect();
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
        leftW = Math.min(256, (int) (pw * 0.56));
        saveButton = null;
        deleteButton = null;

        if (botany() == null || base == null)
            return;

        int x = px, y = contentTop + 14, lab = 42, w = leftW;

        EditBox blockBox = box(x + lab, y, w - lab - 46, block, v -> block = v, "block id");
        addRenderableWidget(blockBox);
        addRenderableWidget(Button.builder(Component.literal("Drops"), b -> requestPreview())
                .bounds(x + w - 44, y, 44, 18)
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

        // Evenly distribute Grow s, Light, Yield across the left column.
        int numAvail = w - lab;
        int lightLabW = font.width("Light") + 6;
        int yieldLabW = font.width("Yield") + 6;
        int boxSum = Math.max(72, numAvail - lightLabW - yieldLabW - 4);
        int growW = Math.max(26, boxSum * 38 / 100);
        int lightW = Math.max(22, boxSum * 28 / 100);
        int yieldW = Math.max(24, boxSum - growW - lightW);
        int gx = x + lab;
        int lx = gx + growW + 2 + lightLabW;
        int yx = lx + lightW + 2 + yieldLabW;
        addRenderableWidget(box(gx, y, growW, grow, v -> grow = v, "s"));
        addRenderableWidget(box(lx, y, lightW, light, v -> light = v, "0"));
        addRenderableWidget(box(yx, y, Math.max(22, x + w - yx), yield, v -> yield = v, "1"));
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
            y += DROP_HEAD;

            for (int r = 0; r < shownDropRows(); r++) {
                final int row = r;
                addRenderableWidget(box(x, y, w - 82, dropRows[r][0], v -> dropRows[row][0] = v, "item id"));
                addRenderableWidget(box(x + w - 78, y, 30, dropRows[r][1], v -> dropRows[row][1] = v, "n"));
                addRenderableWidget(box(x + w - 44, y, 44, dropRows[r][2], v -> dropRows[row][2] = v, "0-1"));
                y += ROW;
            }
        }

        // Unified bottom bar: Output target, Reset, Delete file, Save & reload.
        boolean permitted = data != null && data.has("permitted") && data.get("permitted").getAsBoolean();
        int right = px + pw;
        int ax = right;
        int saveW = 84;
        ax -= saveW;
        saveButton = WorkbenchLook.primary(Button.builder(Component.literal("Save & reload"), b -> save()).bounds(ax, actionBarY, saveW, 18).build());
        int delW = 66;
        ax -= delW + 2;
        deleteButton = Button.builder(Component.literal("Delete file"), b -> delete()).bounds(ax, actionBarY, delW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Remove this file from the selected output and reload (the mod's own crop comes back)")))
                .build();
        int resW = 42;
        ax -= resW + 2;
        Button reset = Button.builder(Component.literal("Reset"), b -> {
                    loadEditor();
                    rebuildWidgets();
                }).bounds(ax, actionBarY, resW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Discard edits")))
                .build();

        if (!targets().isEmpty()) {
            int outW = Math.min(72, Math.max(52, font.width(targetLabel()) + 10));
            ax -= outW + 2;
            Button out = Button.builder(Component.literal(fit(targetLabel(), outW - 6)), b -> {
                        target = (target + 1) % targets().size();
                        pickedTarget = str(targets().get(target).getAsJsonObject(), "id", null);
                        rebuildWidgets();
                    })
                    .bounds(ax, actionBarY, outW, 18)
                    .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(targetHint())))
                    .build();
            out.active = targets().size() > 1;
            addRenderableWidget(out);
        }

        saveButton.active = permitted && !waiting;
        deleteButton.active = permitted && !waiting && fileInTarget();

        if (!permitted) {
            saveButton.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Needs op (permission level from the server config)")));
        }

        addRenderableWidget(saveButton);
        addRenderableWidget(deleteButton);
        addRenderableWidget(reset);
        bottomRightW = right - ax + 4;
    }

    /** The first of these hints that fits in the box; the last one when none does. */
    private String hintFor(EditBox box, String... hints) {
        for (String hint : hints)
            if (font.width(hint) <= box.getWidth() - 8)
                return hint;

        return hints[hints.length - 1];
    }

    /** Drop rows that fit under the form at this GUI scale (block, soil, grow, drops = 4 rows besides + section header). */
    private int shownDropRows() {
        int free = (contentBottom + 2 - (contentTop + 14) - DROP_HEAD) / ROW - 4;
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
        EditBox box = new KitEditBox(WorkbenchLook::theme, font, x, y, w, 18, Component.literal(hint));
        box.setMaxLength(200);
        box.setValue(value);
        box.moveCursorToStart(false);
        box.setHint(Component.literal(hint));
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
        gridOpen = false;

        if (tab != t)
            clearStatus();

        tab = t;
        lastTab = t;

        if (t == TAB_MARKET)
            marketPrefill();

        rebuildWidgets();
    }

    /** A new item was picked: the Tags tab's By item view starts over for it. */
    private void itemChanged() {
        clearStatus();
        tgDetail = null;
        tgChecked.clear();
        tgItemFor = "";
        tgRScroll = 0;

        if (tab == TAB_TAGS && tgItemMode)
            requestTagDetail();
    }

    private void inspectTyped() {
        ResourceLocation id = ResourceLocation.tryParse(itemField.trim());

        if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) {
            setStatus("Unknown item: " + itemField, false);
            return;
        }

        stack = new ItemStack(BuiltInRegistries.ITEM.get(id));
        itemChanged();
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
        itemChanged();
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
        setStatus((action == DataWorkbenchNetwork.SAVE_RECIPE ? "Saving" : action == DataWorkbenchNetwork.REMOVE_RECIPE
                ? "Removing" : "Undoing") + (autoReload ? " and reloading..." : "..."), true);
        PacketDistributor.sendToServer(new DataWorkbenchNetwork.Request(action, stack, withReload(body).toString()));
        rebuildWidgets();
    }

    // ---- recipe studio (client/datawb) ----

    /** The editor's text as a recipe object, or null when it is not one. */
    private JsonObject studioJson() {
        try {
            JsonElement el = JsonParser.parseString(recipeText);
            return el.isJsonObject() && el.getAsJsonObject().has("type") ? el.getAsJsonObject() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Opens the visual editor on the text box's recipe. An untouched live recipe whose file loads as it is starts from
     * the file instead, so keys the codec drops (and conditions) survive the save.
     */
    private void openStudio() {
        JsonObject json = studioJson();

        if (json == null)
            return;

        if (recipe != null && recipeIdField.trim().equals(selectedId) && recipeText.equals(str(recipe, "live", "")) && recipe.has("original")
                && str(recipe, "origin", "").equals("file")) {
            try {
                json = JsonParser.parseString(str(recipe, "original", "")).getAsJsonObject();
            } catch (RuntimeException ignored) {
            }
        }

        minecraft.setScreen(new dev.watdafawx.foxstweaks.client.datawb.RecipeStudioScreen(this, recipeIdField.trim(), json));
    }

    /** For the studio's screens: requests go out as feature requests with this screen's item and reload choice. */
    public PanelHost studioHost() {
        return new Host();
    }

    public String studioTargetId() {
        JsonObject t = rCurrentTarget();
        return t == null ? "" : str(t, "id", "");
    }

    public String studioTargetLabel() {
        return rTargetLabel();
    }

    public boolean studioPermitted() {
        return rPermitted();
    }

    /** Back from the studio with a recipe: it goes into the Recipes tab's editor and, with {@code save}, is saved there. */
    public void studioApply(String id, String json, boolean save) {
        minecraft.setScreen(this);
        setTab(TAB_RECIPES);
        recipeIdField = id;
        recipeText = json;

        if (save)
            recipeAction(DataWorkbenchNetwork.SAVE_RECIPE);
        else
            rebuildWidgets();
    }

    /** Recipes changed behind the tab's back (a removal rule was saved or deleted): drop cached lists. */
    public void studioChanged() {
        recipeList = null;
        listWaiting = false;
        data = null;
        loadedFor = "";
        recipe = null;
        broken = null;
    }

    public void devOpenStudio() {
        openStudio();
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
        int split = Math.max(132, Math.min(230, (int) (pw * 0.40)));
        listX = lx;
        listW = split - 4;
        rx = px + split + 6;
        rw = pw - split - 6;
        listTop = bodyTop + 2;
        var modes = new Button[MODES.length];

        for (int i = 0; i < MODES.length; i++) {
            String m = MODES[i];
            Button b = Button.builder(Component.literal(MODE_LABELS[i]), x -> setMode(m))
                    .bounds(0, 0, font.width(MODE_LABELS[i]) + 8, BAR)
                    .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(switch (m) {
                        case "item" -> "Recipes making or using the inspected item";
                        case "search" -> "Every recipe (filtered by the search box)";
                        case "changed" -> "Recipes a script changed after loading (live differs from the file)";
                        case "added" -> "Recipes with no file: added by scripts or code";
                        default -> "Recipe files that are not loaded: removed by a script, or conditions off";
                    })))
                    .build();
            WorkbenchLook.picked(b, m.equals(mode));
            modes[i] = b;
        }

        EditBox search = new KitEditBox(WorkbenchLook::theme, font, 0, 0, 60, BAR, Component.literal("Search"));
        search.setMaxLength(100);
        SearchWords.paged(search, "recipes", () -> names(listRows(), "id", "type", "result"));
        search.setValue(query);
        search.setResponder(v -> {
            if (!v.equals(query)) {
                query = v;
                queryTicks = 8;
            }
        });
        Button rules = Button.builder(Component.literal("Rules"), b -> minecraft.setScreen(new dev.watdafawx.foxstweaks.client.datawb.RemovalRulesScreen(this)))
                .bounds(0, 0, fitW("Rules"), BAR)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Removal rules: remove every recipe by output, input, type, mod or id")))
                .build();
        Button fresh = Button.builder(Component.literal("+ New"), b -> minecraft.setScreen(new dev.watdafawx.foxstweaks.client.datawb.RecipeTemplateScreen(this)))
                .bounds(0, 0, fitW("+ New"), BAR)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("New recipe: copy one of any recipe type and edit it visually")))
                .build();
        addTools(search, null, modes[0], modes[1], modes[2], modes[3], modes[4], null, rules, fresh);
        search.setHint(Component.literal(hintFor(search, "search id, type, result", "id, type, result", "search")).withStyle(ChatFormatting.DARK_GRAY));

        // Right pane: info lines with the views at their right, the id, the editor.
        scriptsY = bodyTop + 22;
        int ry = bodyTop + 33;
        EditBox idBox = new KitEditBox(WorkbenchLook::theme, font, rx, ry, rw, BAR, Component.literal("Recipe id"));
        idBox.setMaxLength(200);
        idBox.setValue(recipeIdField);
        idBox.moveCursorToStart(false);
        idBox.setHint(Component.literal("recipe id").withStyle(ChatFormatting.DARK_GRAY));
        idBox.setResponder(v -> recipeIdField = v);
        Button live = Button.builder(Component.literal("Live"), b -> {
                    recipeText = str(recipe, "live", recipeText);
                    rebuildWidgets();
                }).bounds(0, 0, fitW("Live"), BAR)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Load the recipe as the game has it now (after scripts)")))
                .build();
        Button orig = Button.builder(Component.literal("File"), b -> {
                    recipeText = str(recipe, "original", recipeText);
                    rebuildWidgets();
                }).bounds(0, 0, fitW("File"), BAR)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Load the recipe file as the mod or datapack wrote it (before scripts)")))
                .build();
        live.active = recipe != null && recipe.has("live");
        orig.active = recipe != null && recipe.has("original");
        Button visual = Button.builder(Component.literal("Visual"), b -> openStudio()).bounds(0, 0, fitW("Visual"), BAR)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Edit this recipe on its slot layout (click a slot to change it)")))
                .build();
        visual.active = studioJson() != null;
        orig.setPosition(rx + rw - orig.getWidth(), bodyTop);
        live.setPosition(orig.getX() - 3 - live.getWidth(), bodyTop);
        visual.setPosition(live.getX() - 3 - visual.getWidth(), bodyTop);
        rHeadRight = visual.getX() - 4;
        addRenderableWidget(idBox);
        addRenderableWidget(visual);
        addRenderableWidget(live);
        addRenderableWidget(orig);
        ry += BAR + 3;

        recipeBox = new WorkbenchTextBox(font, rx, ry, rw - WorkbenchTextBox.BAR, Math.max(30, contentBottom + 2 - ry),
                Component.literal("Pick a recipe on the left, or + New"), Component.literal("Recipe JSON"));
        // No setCharacterLimit: with one the box draws an "n/limit" counter under itself, over the Save row. Size is checked on send.
        recipeBox.setValue(recipeText);
        ((WorkbenchTextBox) recipeBox).showStart();
        recipeBox.setValueListener(v -> recipeText = v);
        addRenderableWidget(recipeBox);

        // Unified bottom bar: Output target, Undo, Remove, Save.
        boolean permitted = rPermitted();
        boolean hasText = !recipeText.isBlank();
        int right = px + pw, ax = right;
        int saveW = 50, remW = 52, undoW = 42, outW = Math.min(72, Math.max(52, font.width(rTargetLabel()) + 10));
        ax -= saveW;
        Button save = WorkbenchLook.primary(Button.builder(Component.literal("Save"), b -> recipeAction(DataWorkbenchNetwork.SAVE_RECIPE)).bounds(ax, actionBarY, saveW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(permitted
                        ? "Save the JSON under the id above to the selected output and reload. A new id adds a recipe."
                        : "Needs op (permission level from the server config)")))
                .build());
        ax -= remW + 2;
        Button remove = Button.builder(Component.literal("Remove"), b -> recipeAction(DataWorkbenchNetwork.REMOVE_RECIPE)).bounds(ax, actionBarY, remW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Remove this recipe from the game (undo brings it back)")))
                .build();
        ax -= undoW + 2;
        Button undo = Button.builder(Component.literal("Undo"), b -> recipeAction(DataWorkbenchNetwork.UNDO_RECIPE)).bounds(ax, actionBarY, undoW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Drop your own edit of this id from the selected output and reload")))
                .build();
        ax -= outW + 2;
        Button out = Button.builder(Component.literal(fit(rTargetLabel(), outW - 6)), b -> {
                    rTarget = (rTarget + 1) % Math.max(1, rTargets().size());
                    rebuildWidgets();
                }).bounds(ax, actionBarY, outW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(rTargetHint())))
                .build();
        out.active = rTargets().size() > 1;
        undo.active = permitted && !waiting && rEditedHere();
        remove.active = permitted && !waiting && recipe != null && recipe.has("live") && recipeIdField.trim().equals(selectedId);
        save.active = permitted && !waiting && hasText;
        addRenderableWidget(out);
        addRenderableWidget(undo);
        addRenderableWidget(remove);
        addRenderableWidget(save);
        bottomRightW = right - ax + 4;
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
        refreshContext();

        if (panel() != null)
            panel().tick();

        if (queryTicks > 0 && --queryTicks == 0) {
            queryTicks = -1;

            if (mode.equals("item") && !query.isBlank()) {
                mode = "search";
                lastMode = mode;
                rebuildWidgets();
            }

            requestList();
        }

        if (tab == TAB_MARKET && (mkQueryTicks > 0 && --mkQueryTicks == 0 || mkRetryTicks > 0 && --mkRetryTicks == 0)) {
            mkQueryTicks = -1;
            mkRetryTicks = -1;
            requestMarket();
        }

        if (tab == TAB_TAGS) {
            if (tgQueryTicks > 0 && --tgQueryTicks == 0 || tgRetryTicks > 0 && --tgRetryTicks == 0) {
                tgQueryTicks = -1;
                tgRetryTicks = -1;
                requestTagList();
            }

            if (tgNameTicks > 0 && --tgNameTicks == 0) {
                tgNameTicks = -1;
                requestTagDetail();
            }

            // The checked set changed: score the candidate tags over it again (the list and the boxes stay as they are).
            if (tgCandTicks > 0 && --tgCandTicks == 0) {
                tgCandTicks = -1;
                requestTagDetail();
            }
        }

        if (bQueryTicks > 0 && --bQueryTicks == 0) {
            bQueryTicks = -1;
            requestBroken();
        }
    }

    private static JsonArray rows(JsonObject reply) {
        return reply != null && reply.has("rows") ? reply.getAsJsonArray("rows") : new JsonArray();
    }

    /** What a search over {@code rows} looks through: those fields, and the display name of any item among them. */
    private static List<String> names(JsonArray rows, String... keys) {
        List<String> out = new ArrayList<>();

        for (JsonElement e : rows)
            for (String key : keys) {
                String text = str(e.getAsJsonObject(), key, "");
                out.add(text);

                if (key.equals("item"))
                    out.add(itemName(text));
            }

        return out;
    }

    private JsonArray listRows() {
        return recipeList != null && recipeList.has("rows") ? recipeList.getAsJsonArray("rows") : new JsonArray();
    }

    private int listBottom() {
        return contentBottom - 11;
    }

    /** Recipe rows under headers: "Makes this item" / "Uses this item" in Item mode, else one per mod. */
    private List<Entry> recipeEntries() {
        List<JsonObject> rows = new ArrayList<>();
        listRows().forEach(e -> rows.add(e.getAsJsonObject()));
        return group("r:", rows,
                r -> r.has("role") ? "@" + str(r, "role", "") : DataWorkbenchNames.namespace(str(r, "id", "")),
                k -> k.equals("@makes") ? "Makes this item" : k.equals("@uses") ? "Uses this item" : DataWorkbenchNames.mod(k),
                r -> !"file".equals(str(r, "origin", "file")) || r.has("edited"));
    }

    private Tip recipeTip(JsonObject r) {
        String id = str(r, "id", "?");
        String result = str(r, "result", "");
        String origin = str(r, "origin", "file");
        String role = str(r, "role", "");
        Tip t = new Tip().title(result.isEmpty() ? DataWorkbenchNames.recipeName(id) : DataWorkbenchNames.itemName(result), 0xFFFFFF);
        t.field("Recipe", DataWorkbenchNames.recipeType(str(r, "type", "")));

        if (!result.isEmpty())
            t.field("Makes", DataWorkbenchNames.itemName(result) + (DataWorkbenchNames.item(result).isEmpty() ? " (not in the game)" : ""));

        t.field("From", DataWorkbenchNames.source(str(r, "source", "")));

        if (!origin.equals("file"))
            t.note(switch (origin) {
                case "changed" -> "Changed by a script: the game's recipe differs from the file.";
                case "added" -> "Added by a script or by code: there is no file.";
                case "removed" -> "Removed by a script: the file is there, the game has no recipe.";
                case "disabled" -> "Not loaded: the file's conditions are off.";
                default -> "";
            }, originColor(origin));

        if (!role.isEmpty())
            t.note(role.equals("makes") ? "Makes the inspected item." : "Uses the inspected item.", 0xA0C8FF);

        if (r.has("edited"))
            t.note("Edited by you (KubeJS output).", 0xFFD060);

        return t.gap().id(id);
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
        WorkbenchLook.inset(g, listX - 2, listTop - 2, listX + listW + 2, contentBottom + 2);
        JsonArray rows = listRows();
        List<Entry> entries = recipeEntries();
        listScroll = Math.max(0, Math.min(listScroll, maxScroll(entries, listBottom() - listTop, LIST_ROW)));
        Tip hover = null;

        if (listWaiting && recipeList == null)
            WorkbenchUi.text(g, font, "Loading...", listX + 2, listTop + 2, 0xA0A0A0);
        else if (rows.isEmpty())
            WorkbenchUi.text(g, font, "No recipes.", listX + 2, listTop + 2, 0xA0A0A0);

        List<Placed> placed = place(entries, listScroll, listTop, listBottom(), LIST_ROW);

        for (Placed p : placed) {
            boolean over = mouseX >= listX && mouseX < listX + listW && mouseY >= p.y && mouseY < p.y + p.h;

            if (p.entry.header()) {
                drawHeader(g, p, listX, listW, String.valueOf(p.entry.count), mouseX, mouseY, "r:");

                if (over)
                    hover = new Tip().title(p.entry.title, 0xFFFFFF).field("Recipes", String.valueOf(p.entry.count))
                            .field("Changed, added or removed", p.entry.extra == 0 ? "" : String.valueOf(p.entry.extra))
                            .note("Click to " + (folded.contains("r:" + p.entry.key) ? "show" : "hide") + " them.", 0x9AA3B0);
                continue;
            }

            JsonObject r = p.entry.row;
            String id = str(r, "id", "?");
            String origin = str(r, "origin", "file");
            String result = str(r, "result", "");
            int y = p.y;

            if (id.equals(selectedId))
                WorkbenchLook.pickedRow(g, listX - 1, y, listX + listW + 1, y + p.h);
            else if (over)
                WorkbenchUi.fill(g, listX - 1, y, listX + listW + 1, y + p.h, 0x30FFFFFF);
            else if (p.index % 2 == 0)
                WorkbenchUi.fill(g, listX - 1, y, listX + listW + 1, y + p.h, 0x14FFFFFF);

            if (result.isEmpty())
                WorkbenchUi.text(g, font, "?", listX + 7, y + 6, 0x707070);
            else
                icon(g, result, listX + 1, y + 2);

            int right = listX + listW - 1;

            if (r.has("edited"))
                right = tag(g, "Yours", right, y + 4, 0xFFD060) - 2;

            String on = DataWorkbenchNames.originName(origin);

            if (!on.isEmpty())
                right = tag(g, on, right, y + 4, originColor(origin)) - 2;

            int tx = listX + 20, tw = right - tx - 1;
            String name = result.isEmpty() ? DataWorkbenchNames.recipeName(id) : DataWorkbenchNames.itemName(result);
            WorkbenchUi.text(g, font, fit(name, tw), tx, y + 2, origin.equals("removed") || origin.equals("disabled") ? 0xC08080 : 0xFFFFFF);
            WorkbenchUi.text(g, font, fit(DataWorkbenchNames.recipeType(str(r, "type", "")), tw), tx, y + 11, 0x8A93A0);

            if (over)
                hover = recipeTip(r);
        }

        int total = recipeList == null ? 0 : recipeList.get("total").getAsInt();
        String foot = rows.isEmpty() ? "" : rows.size() + (total > rows.size() ? " of " + total + " (first " + rows.size() + ")" : "") + (rows.size() == 1 && total <= 1 ? " recipe" : " recipes");
        WorkbenchUi.text(g, font, fit(foot, listW - 30), listX + 1, contentBottom - 8, 0x808080);
        WorkbenchUi.text(g, font, "?", listX + listW - 8, contentBottom - 8, 0x808080);

        if (mouseX >= listX + listW - 10 && mouseX < listX + listW && mouseY >= contentBottom - 9 && mouseY < contentBottom + 1)
            hover = new Tip().title("Recipe list", 0xFFFFFF)
                    .note("Grouped by mod; click a header to fold it.", 0x9AA3B0).gap()
                    .note("Changed: a script changed it", originColor("changed"))
                    .note("Added: made by a script or code, no file", originColor("added"))
                    .note("Removed: a script removed it", originColor("removed"))
                    .note("Off: the file's conditions are off", originColor("disabled"))
                    .note("Yours: your own edit (KubeJS output)", 0xFFD060)
                    .note("No tag: plain recipe from a mod or datapack", 0xD0D0D0);

        // Right pane header.
        if (recipe != null) {
            String origin = str(recipe, "origin", "unknown");
            String rid = str(recipe, "id", "");
            String result = "";

            for (JsonElement e : rows)
                if (str(e.getAsJsonObject(), "id", "").equals(rid))
                    result = str(e.getAsJsonObject(), "result", "");

            int tx = rx;

            if (!result.isEmpty()) {
                icon(g, result, rx, bodyTop + 1);
                tx = rx + 20;
            }

            String name = result.isEmpty() ? DataWorkbenchNames.recipeName(rid) : DataWorkbenchNames.itemName(result);
            String on = DataWorkbenchNames.originName(origin);
            int right = rHeadRight;

            if (!on.isEmpty())
                right = tag(g, on, right, bodyTop, originColor(origin)) - 3;

            WorkbenchUi.text(g, font, fit(name, right - tx), tx, bodyTop + 1, 0xFFFFFF);
            WorkbenchUi.text(g, font, fit(DataWorkbenchNames.recipeType(str(recipe, "type", "?")) + " · " + DataWorkbenchNames.source(str(recipe, "source", "")),
                    rHeadRight - tx), tx, bodyTop + 11, 0x9AA3B0);

            if (mouseX >= rx && mouseX < rHeadRight && mouseY >= bodyTop && mouseY < scriptsY)
                hover = new Tip().title(name, 0xFFFFFF).field("Recipe", DataWorkbenchNames.recipeType(str(recipe, "type", "?")))
                        .field("From", DataWorkbenchNames.source(str(recipe, "source", "")))
                        .note(originText(origin, ""), originColor(origin)).gap().id(rid);
            JsonArray hits = recipe.has("scripts") ? recipe.getAsJsonArray("scripts") : new JsonArray();
            String line;

            if (hits.isEmpty())
                line = "No KubeJS script names this id.";
            else {
                JsonObject h = hits.get(0).getAsJsonObject();
                line = "Script: " + str(h, "file", "") + ":" + str(h, "line", "") + (hits.size() > 1 ? "  (+" + (hits.size() - 1) + ", hover)" : "  (hover)");
            }

            WorkbenchUi.text(g, font, fit(line, rw), rx, scriptsY, hits.isEmpty() ? 0x808080 : 0xFFD060);

            if (!hits.isEmpty() && mouseX >= rx && mouseX < rx + rw && mouseY >= scriptsY && mouseY < scriptsY + 9) {
                Tip t = new Tip().title("KubeJS lines naming this recipe", 0xFFD060);

                for (JsonElement e : hits) {
                    JsonObject h = e.getAsJsonObject();

                    if (h.has("more"))
                        t.note("... and " + h.get("more").getAsInt() + " more", 0x9AA3B0);
                    else
                        t.gap().note(str(h, "file", "") + ", line " + str(h, "line", ""), 0xA0C8FF).id(str(h, "text", "").trim());
                }

                hover = t;
            }
        }
        else if (!selectedId.isEmpty() && waiting)
            WorkbenchUi.text(g, font, "Loading " + fit(selectedId, rw - 50) + "...", rx, bodyTop, 0xA0A0A0);
        else if (recipeText.isBlank())
            WorkbenchUi.text(g, font, "Pick a recipe on the left.", rx, bodyTop, 0xA0A0A0);
        else
            WorkbenchUi.text(g, font, "New recipe", rx, bodyTop, 0xFFFFFF);

        if (hover != null)
            drawTip(g, hover, mouseX, mouseY);
    }

    private boolean clickList(double mouseX, double mouseY) {
        if (mouseX < listX || mouseX >= listX + listW || mouseY < listTop || mouseY >= listBottom())
            return false;

        for (Placed p : place(recipeEntries(), listScroll, listTop, listBottom(), LIST_ROW)) {
            if (mouseY < p.y || mouseY >= p.y + p.h)
                continue;

            if (p.entry.header()) {
                if (!folded.remove("r:" + p.entry.key))
                    folded.add("r:" + p.entry.key);
            }
            else
                selectRecipe(str(p.entry.row, "id", ""));

            return true;
        }

        return false;
    }

    // ---- missing crops ----

    private void requestMissing() {
        if (!serverHasIt())
            return;

        missingWaiting = true;
        PacketDistributor.sendToServer(new DataWorkbenchNetwork.Request(DataWorkbenchNetwork.MISSING_LIST, ItemStack.EMPTY, "{}"));
    }

    private JsonArray mTargets() {
        return missing != null && missing.has("targets") ? missing.getAsJsonArray("targets") : new JsonArray();
    }

    private JsonObject mCurrentTarget() {
        JsonArray t = mTargets();

        if (t.isEmpty())
            return null;

        if (mTarget < 0) {
            String def = pickedTarget != null ? pickedTarget : str(missing, "defaultTarget", "kubejs");
            mTarget = 0;

            for (int i = 0; i < t.size(); i++)
                if (str(t.get(i).getAsJsonObject(), "id", "").equals(def))
                    mTarget = i;
        }

        return t.get(Math.min(mTarget, t.size() - 1)).getAsJsonObject();
    }

    private boolean mPermitted() {
        return missing != null && missing.has("permitted") && missing.get("permitted").getAsBoolean();
    }

    /** Rows after the sapling toggle and the search box (id or display name, every word). */
    private List<JsonObject> missingRows() {
        List<JsonObject> out = new ArrayList<>();

        if (missing == null || !missing.has("rows"))
            return out;

        String[] words = TextMatch.words(mQuery);

        for (JsonElement e : missing.getAsJsonArray("rows")) {
            JsonObject r = e.getAsJsonObject();

            if (!mSaplings && "sapling".equals(str(r, "kind", "")))
                continue;

            if (TextMatch.matches(words, str(r, "item", ""), itemName(str(r, "item", ""))))
                out.add(r);
        }

        TextMatch.sort(out, words, r -> itemName(str(r, "item", "")));

        return out;
    }

    private static ItemStack itemStack(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl == null || !BuiltInRegistries.ITEM.containsKey(rl) ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(rl));
    }

    private static String itemName(String id) {
        ItemStack s = itemStack(id);
        return s.isEmpty() ? id : s.getHoverName().getString();
    }

    private boolean fixArmed() {
        return System.currentTimeMillis() < fixArmedUntil;
    }

    /** Rows Fix may write: not marked "own data" / "own hook" by the server. */
    private int fixableCount() {
        int n = 0;

        for (JsonObject r : missingRows())
            if (!r.has("own"))
                n++;

        return n;
    }

    private static String ownTagLabel(String own) {
        return "data".equals(own) ? "Own data" : "Own hook";
    }

    private static String ownWhy(String own) {
        return "data".equals(own)
                ? "A crop already takes this item only with specific data on the stack, so one crop entry for the item id would match every stack of it, "
                        + "including the wrong ones. Fix and Fix all skip it."
                : "Another mod makes this item's crop through its own mechanism, so a Botany Pots crop entry keyed by the item id would not work. "
                        + "Fix and Fix all skip it.";
    }

    private void initMissing() {
        int y = contentTop;
        int sapW = 78, refW = 52;
        int searchW = Math.max(80, pw - sapW - refW - 4);
        int spare = pw - searchW - 4;
        double k = Math.min(1.0, spare / (double) (sapW + refW));
        sapW = (int) (sapW * k);
        refW = pw - searchW - 4 - sapW;

        EditBox search = new KitEditBox(WorkbenchLook::theme, font, px, y, searchW, 18, Component.literal("Search"));
        search.setMaxLength(100);
        SearchWords.of(search, () -> names(rows(missing), "item"));
        search.setValue(mQuery);
        search.setHint(Component.literal("filter by name or id").withStyle(ChatFormatting.DARK_GRAY));
        search.setResponder(v -> {
            mQuery = v;
            mScroll = 0;
            fixArmedUntil = 0;
        });
        addRenderableWidget(search);
        int x = px + searchW + 2;

        addRenderableWidget(Button.builder(Component.literal(fit("Saplings: " + (mSaplings ? "on" : "off"), sapW - 6)), b -> {
                    mSaplings = !mSaplings;
                    mScroll = 0;
                    fixArmedUntil = 0;
                    rebuildWidgets();
                }).bounds(x, y, sapW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                        "List saplings too. Botany Pots leaves them out by default: many modded trees grow through their own crop type.")))
                .build());
        x += sapW + 2;

        Button refresh = Button.builder(Component.literal(fit("Refresh", refW - 6)), b -> requestMissing()).bounds(x, y, refW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Scan again (after a /reload or a pack change)")))
                .build();
        refresh.active = !missingWaiting && !waiting;
        addRenderableWidget(refresh);
        mListTop = y + 22;

        // Unified bottom bar: Output target, Fix all (N).
        int right = px + pw, ax = right;
        int fixW = 88;
        int n = fixableCount();
        String label = fixArmed() ? "Confirm (" + n + ")" : "Fix all (" + n + ")";
        ax -= fixW;
        Button fixAll = WorkbenchLook.primary(Button.builder(Component.literal(fit(label, fixW - 6)), b -> fixAllClicked()).bounds(ax, actionBarY, fixW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(!mPermitted()
                        ? "Needs op (permission level from the server config)"
                        : "Write a Botany Pots crop for every item in the list below (what the search and Saplings show), then reload once. "
                                + "Click twice to confirm.")))
                .build());
        fixAll.active = mPermitted() && n > 0 && !waiting && !missingWaiting;
        addRenderableWidget(fixAll);
        mFixAll = fixAll;
        mFixW = fixW;

        JsonObject t = mCurrentTarget();
        int outW = Math.min(72, Math.max(52, font.width(t == null ? "-" : str(t, "label", "?")) + 10));
        ax -= outW + 2;
        Button out = Button.builder(Component.literal(fit(t == null ? "-" : str(t, "label", "?"), outW - 6)), b -> {
                    mTarget = (mTarget + 1) % Math.max(1, mTargets().size());
                    JsonObject nt = mCurrentTarget();
                    pickedTarget = nt == null ? null : str(nt, "id", null);
                    rebuildWidgets();
                }).bounds(ax, actionBarY, outW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(t == null ? ""
                        : "Save to " + str(t, "label", "") + ": " + str(t, "hint", "") + ". Click to change.")))
                .build();
        out.active = mTargets().size() > 1;
        addRenderableWidget(out);
        bottomRightW = right - ax + 4;
    }

    private void fixAllClicked() {
        if (!fixArmed()) {
            fixArmedUntil = System.currentTimeMillis() + 4000;
            setStatus("Click Confirm to add " + fixableCount() + " crop(s).", true);
            rebuildWidgets();
            return;
        }

        fixArmedUntil = 0;
        JsonObject body = new JsonObject();

        if (mQuery.isBlank()) {
            body.addProperty("all", true);
            body.addProperty("saplings", mSaplings);
        }
        else {
            JsonArray ids = new JsonArray();
            missingRows().stream().filter(r -> !r.has("own")).forEach(r -> ids.add(str(r, "item", "")));
            body.add("items", ids);
        }

        sendFix(body);
    }

    private void fixOne(String item) {
        JsonObject body = new JsonObject();
        JsonArray ids = new JsonArray();
        ids.add(item);
        body.add("items", ids);
        sendFix(body);
    }

    private void sendFix(JsonObject body) {
        if (!serverHasIt())
            return;

        JsonObject t = mCurrentTarget();

        if (t == null)
            return;

        body.addProperty("target", str(t, "id", ""));
        body.addProperty("query", bQuery.trim());
        String json = withReload(body).toString();

        if (json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_RECIPE_BYTES) {
            setStatus("Too many items for one request; narrow the search or clear it to fix all.", false);
            return;
        }

        waiting = true;
        setStatus(autoReload ? "Adding crops and reloading..." : "Adding crops...", true);
        PacketDistributor.sendToServer(new DataWorkbenchNetwork.Request(DataWorkbenchNetwork.FIX_MISSING, ItemStack.EMPTY, json));
        rebuildWidgets();
    }

    private void editMissing(String item) {
        itemField = item;
        tab = TAB_CROP;
        lastTab = tab;
        inspectTyped();
        rebuildWidgets();
    }

    private int missingVisible() {
        return Math.max(1, (contentBottom - mListTop - 10) / MISSING_ROW);
    }

    /** Fix and Edit button boxes of a visible row: {fixX, editX, y, w, h}. */
    private int[] rowButtons(int i) {
        int y = mListTop + i * MISSING_ROW;
        int w = 26, h = 14;
        int fixX = lx + lw - w - 2;
        return new int[]{fixX, fixX - w - 3, y + 3, w, h};
    }

    private static String kindLabel(String kind) {
        return switch (kind) {
            case "seed" -> "Seed";
            case "sapling" -> "Sapling";
            case "flower" -> "Flower";
            default -> "Plant";
        };
    }

    private void renderMissing(GuiGraphics g, int mouseX, int mouseY) {
        if (mFixAll != null) {
            // Count follows the search box as it is typed; the confirm state runs out by itself.
            int n = fixableCount();
            mFixAll.setMessage(Component.literal(fit((fixArmed() ? "Confirm (" : "Fix all (") + n + ")", mFixW - 6)));
            mFixAll.active = mPermitted() && n > 0 && !waiting && !missingWaiting;
        }

        WorkbenchLook.inset(g, lx - 2, mListTop - 2, lx + lw + 2, contentBottom + 2);
        List<JsonObject> rows = missingRows();
        int visible = missingVisible();
        mScroll = Math.max(0, Math.min(mScroll, rows.size() - visible));
        String hover = null;

        if (missing == null)
            WorkbenchUi.text(g, font, missingWaiting ? "Scanning every item..." : "Nothing scanned yet.", lx + 2, mListTop + 2, 0xA0A0A0);
        else if (missing.has("error"))
            WorkbenchUi.text(g, font, fit(str(missing, "error", ""), lw - 4), lx + 2, mListTop + 2, 0xFF8080);
        else if (rows.isEmpty())
            WorkbenchUi.text(g, font, missing.getAsJsonArray("rows").isEmpty() ? "Nothing missing: every seed and plant grows in a pot."
                    : mQuery.isBlank() ? "Only saplings are missing. Turn Saplings on to see them."
                    : "No match. Clear the search" + (mSaplings ? "." : " or turn Saplings on."), lx + 2, mListTop + 2, 0xA0E0A0);

        boolean permitted = mPermitted() && !waiting;
        Tip hover2 = null;

        for (int i = 0; i < visible && i + mScroll < rows.size(); i++) {
            JsonObject r = rows.get(i + mScroll);
            String id = str(r, "item", "?");
            int y = mListTop + i * MISSING_ROW;
            int[] bt = rowButtons(i);
            boolean rowHover = mouseX >= lx && mouseX < lx + lw && mouseY >= y && mouseY < y + MISSING_ROW;

            if (i % 2 == 1)
                WorkbenchUi.fill(g, lx - 1, y, lx + lw + 1, y + MISSING_ROW, 0x14FFFFFF);

            if (rowHover)
                WorkbenchUi.fill(g, lx - 1, y, lx + lw + 1, y + MISSING_ROW, 0x30FFFFFF);

            icon(g, id, lx + 1, y + 2);
            String kind = kindLabel(str(r, "kind", ""));
            int kx = tag(g, kind, bt[1] - 4, y + 1, 0x9FC8E8);
            boolean warn = r.has("noDrops") || r.has("error");

            if (warn)
                kx = tag(g, r.has("error") ? "Error" : "No drops", kx - 2, y + 1, 0xFFB050);

            String own = str(r, "own", "");

            if (!own.isEmpty())
                kx = tag(g, ownTagLabel(own), kx - 2, y + 1, 0xD8A0F0);

            int tx = lx + 21, tw = kx - 4 - tx;
            WorkbenchUi.text(g, font, fit(itemName(id), tw), tx, y + 1, warn ? 0xFFC060 : 0xFFFFFF);
            String soil = str(r, "soil", "");
            String sub = DataWorkbenchNames.mod(DataWorkbenchNames.namespace(id))
                    + (soil.isEmpty() ? "" : "  ·  soil: " + DataWorkbenchNames.words(DataWorkbenchNames.path(soil).replace("soil/", "")));
            WorkbenchUi.text(g, font, fit(sub, kx - 4 - tx), tx, y + 10, 0x909090);

            hover2 = drawRowButton(g, bt[1], bt[2], bt[3], bt[4], "Edit", true, mouseX, mouseY,
                    new Tip().title("Edit " + itemName(id), 0xFFFFFF).note("Opens the Pot crop editor, filled with the suggested crop.", 0xC0C0C0), hover2);
            boolean fixable = own.isEmpty();
            hover2 = drawRowButton(g, bt[0], bt[2], bt[3], bt[4], "Fix", permitted && fixable, mouseX, mouseY,
                    !fixable ? new Tip().title("Cannot fix " + itemName(id), 0xD8A0F0).note(ownWhy(own), 0xC0C0C0)
                            : permitted ? new Tip().title("Fix " + itemName(id), 0x7FD67F).note("Adds the suggested crop and reloads.", 0xC0C0C0)
                            : new Tip().title("Needs op", 0xFF8080), hover2);

            if (rowHover && hover2 == null && mouseX < bt[0]) {
                Tip t = new Tip().title(itemName(id), 0xFFFFFF)
                        .field("From", DataWorkbenchNames.mod(DataWorkbenchNames.namespace(id)))
                        .field("Kind", kind)
                        .field("Grows as", str(r, "block", "").isEmpty() ? "" : DataWorkbenchNames.itemName(str(r, "block", "")))
                        .field("Soil", soil.isEmpty() ? "Botany Pots' default (dirt-like soils)" : DataWorkbenchNames.words(DataWorkbenchNames.path(soil).replace("soil/", "")))
                        .field("Crop type", DataWorkbenchNames.words(DataWorkbenchNames.path(str(r, "type", "?"))));

                if (!own.isEmpty())
                    t.gap().note(ownTagLabel(own) + ": " + ownWhy(own) + " Edit still opens the editor for a hand-made crop.", 0xD8A0F0);

                if (r.has("noDrops"))
                    t.gap().note("The block drops nothing when harvested, so the crop would give nothing. Use Edit and add a drop list.", 0xFFB050);

                if (r.has("error"))
                    t.gap().note(str(r, "error", ""), 0xFF8080);

                hover2 = t.gap().id(id);
            }
        }

        int total = missing == null || !missing.has("total") ? 0 : missing.get("total").getAsInt();
        String foot = missing == null ? "" : rows.isEmpty() ? total + " missing in all" : (mScroll + 1) + "-" + Math.min(rows.size(), mScroll + visible)
                + " of " + rows.size() + " shown, " + total + " missing in all";
        WorkbenchUi.text(g, font, fit(foot, lw - 4), lx + 1, contentBottom - 8, 0x808080);

        if (hover2 != null)
            drawTip(g, hover2, mouseX, mouseY);
        else if (hover != null)
            drawTip(g, Tip.of(hover), mouseX, mouseY);
    }

    private Tip drawRowButton(GuiGraphics g, int x, int y, int w, int h, String label, boolean active, int mouseX, int mouseY, Tip tip, Tip hover) {
        boolean over = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;

        if (WorkbenchLook.current() == WorkbenchLook.VANILLA) {
            var t = WorkbenchLook.theme();
            WorkbenchLook.button(g, x, y, w, h, active, over && active, false);
            g.drawString(font, label, x + (w - font.width(label)) / 2, t.buttonTextY(y, h, active, over && active),
                    !active ? t.btnDisabledText : over ? t.btnHoverText : t.btnText, false);
            return over ? tip : hover;
        }

        g.fill(x, y, x + w, y + h, !active ? 0xFF303030 : over ? 0xFF6A8A5A : 0xFF4A5A44);
        g.renderOutline(x, y, w, h, active ? 0xFFA0C090 : 0xFF505050);
        g.drawCenteredString(font, label, x + w / 2, y + 3, active ? 0xFFFFFF : 0x808080);
        return over ? tip : hover;
    }

    private boolean clickMissing(double mouseX, double mouseY) {
        if (mouseY < mListTop || mouseY >= mListTop + missingVisible() * MISSING_ROW || mouseX < lx || mouseX >= lx + lw)
            return false;

        int i = (int) ((mouseY - mListTop) / MISSING_ROW);
        List<JsonObject> rows = missingRows();

        if (i + mScroll >= rows.size())
            return false;

        String id = str(rows.get(i + mScroll), "item", "");
        String own = str(rows.get(i + mScroll), "own", "");
        int[] bt = rowButtons(i);

        if (mouseY < bt[2] || mouseY >= bt[2] + bt[4])
            return false;

        if (mouseX >= bt[0] && mouseX < bt[0] + bt[3]) {
            if (!own.isEmpty())
                setStatus("Not fixed: " + itemName(id) + " is marked " + ownTagLabel(own) + " (a crop keyed by the item id would be wrong). Hover Fix for why.", false);
            else if (mPermitted() && !waiting)
                fixOne(id);
            return true;
        }

        if (mouseX >= bt[1] && mouseX < bt[1] + bt[3]) {
            editMissing(id);
            return true;
        }

        return false;
    }

    // ---- market (Farming for Blockheads) ----

    private static boolean marketLoaded() {
        return net.neoforged.fml.ModList.get().isLoaded("farmingforblockheads");
    }

    private void requestMarket() {
        if (!serverHasIt())
            return;

        marketWaiting = true;
        JsonObject body = new JsonObject();
        marketSearchBody(body);
        PacketDistributor.sendToServer(new DataWorkbenchNetwork.Request(DataWorkbenchNetwork.MARKET_LIST, ItemStack.EMPTY, body.toString()));
    }

    private static boolean mkAny() {
        return marketScope.equals("any");
    }

    /** Mode, search and (Any scope) scope, row cap, first item and the ids whose display name matches, which a dedicated server cannot see. */
    private void marketSearchBody(JsonObject body) {
        body.addProperty("mode", marketMode);
        body.addProperty("query", mkQuery.trim());

        if (!mkAny())
            return;

        body.addProperty("scope", "any");
        body.addProperty("limit", mkLimit);

        if (!mkFirst.isEmpty())
            body.addProperty("first", mkFirst);

        JsonArray extra = nameMatches(mkQuery);

        if (!extra.isEmpty())
            body.add("extra", extra);
    }

    private static List<net.minecraft.world.item.Item> nameItems = List.of();
    private static String[] nameHay = new String[0];
    private static int nameSize = -1;

    /** Up to 200 item ids whose id or display name has every word of {@code query}; the display names are built once per registry size. */
    private static JsonArray nameMatches(String query) {
        JsonArray out = new JsonArray();

        if (query.isBlank())
            return out;

        if (nameSize != BuiltInRegistries.ITEM.size()) {
            List<net.minecraft.world.item.Item> items = new ArrayList<>();
            List<String> hay = new ArrayList<>();

            for (net.minecraft.world.item.Item item : BuiltInRegistries.ITEM) {
                if (item == net.minecraft.world.item.Items.AIR)
                    continue;

                String name;

                try {
                    name = new ItemStack(item).getHoverName().getString();
                } catch (RuntimeException e) {
                    name = "";
                }

                items.add(item);
                hay.add((BuiltInRegistries.ITEM.getKey(item) + " " + name).toLowerCase(Locale.ROOT));
            }

            nameItems = items;
            nameHay = hay.toArray(new String[0]);
            nameSize = BuiltInRegistries.ITEM.size();
        }

        String[] words = query.toLowerCase(Locale.ROOT).trim().split("\\s+");

        for (int i = 0; i < nameItems.size() && out.size() < 200; i++) {
            boolean all = true;

            for (String w : words)
                if (nameHay[i] == null || !nameHay[i].contains(w)) {
                    all = false;
                    break;
                }

            if (all)
                out.add(BuiltInRegistries.ITEM.getKey(nameItems.get(i)).toString());
        }

        return out;
    }

    /** What the Inspect reply says about the market: {@code {sold, recipe?, category}}, null without FFB. */
    private JsonObject marketInfo() {
        return data != null && data.has("market") && data.get("market").isJsonObject() ? data.getAsJsonObject("market") : null;
    }

    private JsonArray mkTargets() {
        return market != null && market.has("targets") ? market.getAsJsonArray("targets") : new JsonArray();
    }

    private JsonObject mkCurrentTarget() {
        JsonArray t = mkTargets();

        if (t.isEmpty())
            return null;

        if (mkTarget < 0) {
            String def = pickedTarget != null ? pickedTarget : str(market, "defaultTarget", "kubejs");
            mkTarget = 0;

            for (int i = 0; i < t.size(); i++)
                if (str(t.get(i).getAsJsonObject(), "id", "").equals(def))
                    mkTarget = i;
        }

        return t.get(Math.min(mkTarget, t.size() - 1)).getAsJsonObject();
    }

    private boolean mkPermitted() {
        return market != null && market.has("permitted") && market.get("permitted").getAsBoolean();
    }

    private boolean mkSold() {
        return marketMode.equals("sold");
    }

    private boolean mkArmed() {
        return System.currentTimeMillis() < mkArmedUntil;
    }

    /** Rows after the search box (id or display name, every word); the server already applied its own filter. */
    private List<JsonObject> marketRows() {
        List<JsonObject> out = new ArrayList<>();

        if (market == null || !market.has("rows"))
            return out;

        String[] words = TextMatch.words(mkQuery);

        for (JsonElement e : market.getAsJsonArray("rows")) {
            JsonObject r = e.getAsJsonObject();
            if (TextMatch.matches(words, str(r, "item", ""), itemName(str(r, "item", ""))))
                out.add(r);
        }

        TextMatch.sort(out, words, r -> itemName(str(r, "item", "")));

        return out;
    }

    /** How many items Add all would add: the server's total when nothing is typed (the list is capped), else what shows. */
    private int marketAddCount() {
        if (mkSold() || market == null)
            return 0;

        // Any scope: the server counts what matches and is unsold (the list shows one page of it).
        if (mkAny())
            return market.has("unsoldTotal") ? market.get("unsoldTotal").getAsInt() : 0;

        return mkQuery.isBlank() && market.has("total") ? market.get("total").getAsInt() : marketRows().size();
    }

    private static String catName(String id) {
        return id.equals("auto") ? "Auto" : DataWorkbenchNames.words(DataWorkbenchNames.path(id));
    }

    private static int catColor(String id) {
        return switch (DataWorkbenchNames.path(id)) {
            case "seeds" -> 0x9FE08A;
            case "saplings" -> 0x6FCFA8;
            case "flowers" -> 0xE8A0D0;
            case "other" -> 0xD8B880;
            default -> 0xB0B0B0;
        };
    }

    private static String srcName(String src) {
        return switch (src) {
            case "crop" -> "Pot crop";
            case "seed" -> "Seed tag";
            case "crop item" -> "Crop tag";
            case "sapling" -> "Sapling";
            case "flower" -> "Flower";
            case "mushroom" -> "Mushroom";
            case "item" -> "Any item";
            default -> src;
        };
    }

    /** The cycle of categories: Auto, then what the server knows (FFB's four plus any a pack adds). */
    private List<String> marketCategories() {
        List<String> out = new ArrayList<>();
        out.add("auto");

        if (market != null && market.has("categories"))
            for (JsonElement e : market.getAsJsonArray("categories"))
                out.add(e.getAsString());

        return out;
    }

    /** The payment item id typed in, or null with the status set. */
    private String marketPayId() {
        ResourceLocation rl = ResourceLocation.tryParse(marketPay.trim());

        if (rl == null || !BuiltInRegistries.ITEM.containsKey(rl)) {
            setStatus("Unknown payment item: " + marketPay, false);
            return null;
        }

        return rl.toString();
    }

    private void initMarket() {
        if (!mkSeeded) {
            mkSeeded = true;
            marketPrefill();
        }

        EditBox search = new KitEditBox(WorkbenchLook::theme, font, 0, 0, 60, BAR, Component.literal("Search"));
        search.setMaxLength(100);
        SearchWords.paged(search, "market", () -> names(rows(market), "item"));
        search.setValue(mkQuery);
        search.setResponder(v -> {
            // Moving the cursor (the row's layout does) calls this too: the same text is not typing, and must not undo Confirm or the scroll.
            if (v.equals(mkQuery))
                return;

            mkQueryTicks = 8;
            mkLimit = MARKET_PAGE;
            mkFirst = "";
            mkQuery = v;
            mkScroll = 0;
            mkArmedUntil = 0;
        });
        Button scope = cycle(Button.builder(Component.literal(mkAny() ? "Any item" : "Plants"), b -> {
                    marketScope = mkAny() ? "plants" : "any";

                    if (!mkAny() && marketMode.equals("all"))
                        marketMode = "unsold";

                    market = null;
                    mkScroll = 0;
                    mkLimit = MARKET_PAGE;
                    mkArmedUntil = 0;
                    marketPrefill();
                    rebuildWidgets();
                }).bounds(0, 0, cycleW("", "Any item"), BAR)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(mkAny()
                        ? "Searching every item in the game. Click to go back to plants only."
                        : "Showing plants only (Botany Pots crop inputs and the seed, crop, sapling, flower and mushroom tags). Click to search every item in the game.")))
                .build(), "");

        Button modes = cycle(Button.builder(Component.literal(mkSold() ? "Sold" : marketMode.equals("all") ? "All" : "Unsold"), b -> {
                    marketMode = mkSold() ? "unsold" : mkAny() && marketMode.equals("unsold") ? "all" : mkAny() && marketMode.equals("all") ? "sold" : "sold";
                    market = null;
                    mkScroll = 0;
                    mkLimit = MARKET_PAGE;
                    mkArmedUntil = 0;
                    rebuildWidgets();
                }).bounds(0, 0, cycleW("", "Unsold"), BAR)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(mkSold()
                        ? "Showing what the market sells now. Click to list what it does not sell yet."
                        : marketMode.equals("all")
                        ? "Showing every match, unsold first, then what the market sells (marked Sold). Click to list only what it sells."
                        : mkAny() ? "Showing items the market does not sell yet. Click to also show what it sells."
                        : "Showing plants the market does not sell yet (Botany Pots crop inputs and the seed, crop, sapling, flower and mushroom tags). Click to list what it sells now.")))
                .build(), "");

        mkHeld = Button.builder(Component.literal("Held"), b -> marketHeld()).bounds(0, 0, fitW("Held"), BAR)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                        "Find the item in your hand in the list (Any item scope), to sell it.")))
                .build();
        mkHeld.active = heldStack() != null;

        Button refresh = Button.builder(Component.literal("Refresh"), b -> {
                    market = null;
                    rebuildWidgets();
                }).bounds(0, 0, fitW("Refresh"), BAR)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Scan again (after a /reload or a pack change)")))
                .build();
        refresh.active = !marketWaiting && !waiting;
        addTools(search, scope, modes, mkHeld, null, refresh);
        search.setHint(Component.literal(hintFor(search, "filter by name or id", "name or id")).withStyle(ChatFormatting.DARK_GRAY));

        // Second row: what new entries are filed under and what they cost.
        int y = bodyTop;
        List<String> cats = marketCategories();
        int ci = Math.max(0, cats.indexOf(marketCat));
        Button category = cycle(Button.builder(Component.literal(catName(cats.get(ci))), b -> {
                    List<String> now = marketCategories();
                    int i = Math.max(0, now.indexOf(marketCat));
                    marketCat = now.get((i + (hasShiftDown() ? now.size() - 1 : 1)) % now.size());
                    mkArmedUntil = 0;
                    rebuildWidgets();
                }).bounds(0, 0, Math.min(150, cycleW("Category: ", catName(cats.get(ci)))), BAR)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                        "Market category for new entries. Auto: saplings in Saplings, flowers in Flowers, mushrooms in Other, the rest in Seeds. Click cycles, Shift+click back.")))
                .build(), "Category: ");

        EditBox pay = new KitEditBox(WorkbenchLook::theme, font, 0, 0, 60, BAR, Component.literal("Payment item"));
        pay.setMaxLength(100);
        pay.setValue(marketPay);
        pay.setHint(Component.literal("payment item").withStyle(ChatFormatting.DARK_GRAY));
        pay.setResponder(v -> marketPay = v);
        pay.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("What a player pays, e.g. minecraft:emerald")));
        Button price = cycle(Button.builder(Component.literal("x" + marketCount), b -> {
                    int i = 0;

                    for (int c = 0; c < MARKET_COUNTS.length; c++)
                        if (MARKET_COUNTS[c] == marketCount)
                            i = c;

                    marketCount = MARKET_COUNTS[(i + (hasShiftDown() ? MARKET_COUNTS.length - 1 : 1)) % MARKET_COUNTS.length];
                    rebuildWidgets();
                }).bounds(0, 0, cycleW("Price: ", "x64"), BAR)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                        "How many payment items one purchase costs (1, 2, 4, 8, 16, 32, 64). Click cycles, Shift+click back.")))
                .build(), "Price: ");
        // The category reads first, so the row is laid out from the right and the category moved to its start.
        row(px + category.getWidth() + 2 + price.getWidth() + 2, pw - category.getWidth() - price.getWidth() - 4, y, pay);
        category.setPosition(px, y);
        price.setPosition(px + category.getWidth() + 2, y);
        addRenderableWidget(category);
        addRenderableWidget(price);
        addRenderableWidget(pay);

        mkListTop = y + BAR + 5;

        // Unified bottom bar: Output target, Add all (N).
        int right = px + pw, ax = right;
        int allW = 90;
        int n = marketAddCount();
        ax -= allW;
        Button addAll = WorkbenchLook.primary(Button.builder(Component.literal(fit(mkSold() ? "Add all" : (mkArmed() ? "Confirm (" : "Add all (") + n + ")", allW - 6)), b -> marketAddAllClicked())
                .bounds(ax, actionBarY, allW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(!mkPermitted()
                        ? "Needs op (permission level from the server config)"
                        : mkSold() ? "Switch to Unsold to add items."
                        : "Add every item in the list (what the search shows) to the market with this category and price, then reload once. Click twice to confirm.")))
                .build());
        addAll.active = mkPermitted() && !mkSold() && n > 0 && !waiting && !marketWaiting;
        addAll.visible = true;
        addRenderableWidget(addAll);
        mkAddAll = addAll;
        mkAddAllW = allW;

        JsonObject t = mkCurrentTarget();
        int outW = Math.min(72, Math.max(52, font.width(t == null ? "-" : str(t, "label", "?")) + 10));
        ax -= outW + 2;
        Button out = Button.builder(Component.literal(fit(t == null ? "-" : str(t, "label", "?"), outW - 6)), b -> {
                    mkTarget = (mkTarget + 1) % Math.max(1, mkTargets().size());
                    JsonObject nt = mkCurrentTarget();
                    pickedTarget = nt == null ? null : str(nt, "id", null);
                    rebuildWidgets();
                }).bounds(ax, actionBarY, outW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(t == null ? ""
                        : "Save to " + str(t, "label", "") + ": " + str(t, "hint", "") + ". Click to change.")))
                .build();
        out.active = mkTargets().size() > 1;
        addRenderableWidget(out);
        bottomRightW = right - ax + 4;
    }

    private static final int MARKET_PAGE = 100;

    /** The item in the player's hand (main, else off hand), or null. */
    private static ItemStack heldStack() {
        var player = Minecraft.getInstance().player;

        if (player == null)
            return null;

        ItemStack held = player.getMainHandItem().isEmpty() ? player.getOffhandItem() : player.getMainHandItem();
        return held.isEmpty() ? null : held;
    }

    /**
     * Any scope with an empty search: the inspected item's name goes in the box and the item is listed first, so
     * the tab opens on the thing the player was looking at.
     */
    private void marketPrefill() {
        if (!mkAny() || !mkQuery.isBlank() || stack == null || stack.isEmpty())
            return;

        mkQuery = stack.getHoverName().getString();
        mkFirst = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        mkScroll = 0;
        market = null;
    }

    /** "Held": switches to the Any scope, searches the held item's name and lists it first (shown even when it is already sold). */
    private void marketHeld() {
        ItemStack held = heldStack();

        if (held == null) {
            setStatus("Hold an item first.", false);
            return;
        }

        marketScope = "any";

        if (marketMode.equals("unsold"))
            marketMode = "all";

        mkQuery = held.getHoverName().getString();
        mkFirst = BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
        mkScroll = 0;
        mkLimit = MARKET_PAGE;
        mkArmedUntil = 0;
        market = null;
        rebuildWidgets();
    }

    private void marketAddAllClicked() {
        if (!mkArmed()) {
            mkArmedUntil = System.currentTimeMillis() + 4000;
            setStatus("Click Confirm to add " + marketAddCount() + " item(s) to the market.", true);
            rebuildWidgets();
            return;
        }

        mkArmedUntil = 0;
        JsonObject body = new JsonObject();
        List<JsonObject> rows = marketRows();

        // Typed ids stay under the 32 KiB packet cap up to a few hundred rows; past that the server applies the same search itself.
        // Any scope: the list is one page of a longer one, so only a list that holds everything is sent as ids.
        List<JsonObject> unsoldRows = rows.stream().filter(r -> !r.has("recipe")).toList();
        boolean whole = !mkAny() || unsoldRows.size() >= marketAddCount();

        if (!whole || mkQuery.isBlank() || unsoldRows.size() > 400)
            body.addProperty("all", true);
        else {
            JsonArray ids = new JsonArray();
            unsoldRows.forEach(r -> ids.add(str(r, "item", "")));
            body.add("items", ids);
        }

        sendMarket(DataWorkbenchNetwork.MARKET_ADD, body, "Adding to the market");
    }

    private void marketAddOne(String item) {
        JsonObject body = new JsonObject();
        JsonArray ids = new JsonArray();
        ids.add(item);
        body.add("items", ids);
        sendMarket(DataWorkbenchNetwork.MARKET_ADD, body, "Adding to the market");
    }

    private void marketRemoveOne(String recipe) {
        JsonObject body = new JsonObject();
        JsonArray ids = new JsonArray();
        ids.add(recipe);
        body.add("ids", ids);
        sendMarket(DataWorkbenchNetwork.MARKET_REMOVE, body, "Removing from the market");
    }

    /** Adds the category, price, output and reload choice to {@code body} and sends it; the reply is a fresh list. */
    private void sendMarket(int action, JsonObject body, String working) {
        if (!serverHasIt())
            return;

        JsonObject t = tab == TAB_MARKET ? mkCurrentTarget() : currentTarget();

        if (t == null) {
            setStatus("No output is available here.", false);
            return;
        }

        if (action == DataWorkbenchNetwork.MARKET_ADD) {
            String pay = marketPayId();

            if (pay == null)
                return;

            body.addProperty("payment", pay);
            body.addProperty("count", marketCount);
            body.addProperty("category", marketCat);
        }

        body.addProperty("target", str(t, "id", ""));
        // The reply is a fresh market list; asking for the Market tab's own mode and search keeps it valid there.
        marketSearchBody(body);
        String json = withReload(body).toString();

        if (json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_RECIPE_BYTES) {
            setStatus("Too many items for one request; narrow the search.", false);
            return;
        }

        waiting = true;
        setStatus(working + (autoReload ? " and reloading..." : "..."), true);
        PacketDistributor.sendToServer(new DataWorkbenchNetwork.Request(action, ItemStack.EMPTY, json));
        rebuildWidgets();
    }

    private void marketAddInspected() {
        String item = str(data, "item", "");

        if (item.isEmpty() || waiting)
            return;

        marketAddedFromInspect = true;
        marketAddOne(item);
    }

    /** The Inspect tab's bottom-bar actions: Tags... and (when FFB is here and not sold) Add to market. */
    private void initInspect() {
        int right = px + pw, ax = right;

        if (data != null && data.has("item")) {
            int tagsW = 58;
            ax -= tagsW;
            inspectTagsButton = Button.builder(Component.literal("Tags..."), b -> openTagsForInspected())
                    .bounds(ax, actionBarY, tagsW, 18)
                    .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                            "Open the Tags tab for this item: see its tags and unify it with the same thing from other mods under one tag.")))
                    .build();
            addRenderableWidget(inspectTagsButton);
        }

        JsonObject info = marketInfo();

        if (info != null && marketLoaded() && !(info.has("sold") && info.get("sold").getAsBoolean())) {
            boolean permitted = data.has("permitted") && data.get("permitted").getAsBoolean();
            int bw = 90;
            ax -= bw + (ax < right ? 2 : 0);
            marketAddButton = WorkbenchLook.primary(Button.builder(Component.literal("Add to market"), b -> marketAddInspected())
                    .bounds(ax, actionBarY, bw, 18)
                    .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(!permitted
                            ? "Needs op (permission level from the server config)"
                            : "Sell this item in the Farming for Blockheads market. Category, price and output come from the Market tab (Auto, 1 emerald by default).")))
                    .build());
            marketAddButton.active = permitted && !waiting && currentTarget() != null;
            addRenderableWidget(marketAddButton);
        }

        if (ax < right)
            bottomRightW = right - ax + 4;
    }

    private int marketVisible() {
        return Math.max(1, (contentBottom - mkListTop - 10) / MARKET_ROW);
    }

    /** Action button box of a visible row: {x, y, w, h}. */
    private int[] marketButton(int i) {
        int w = 42, h = 14;
        return new int[]{lx + lw - w - 2, mkListTop + i * MARKET_ROW + 3, w, h};
    }

    private void renderMarket(GuiGraphics g, int mouseX, int mouseY) {
        if (mkAddAll != null) {
            int n = marketAddCount();
            mkAddAll.setMessage(Component.literal(fit(mkSold() ? "Add all" : (mkArmed() ? "Confirm (" : "Add all (") + n + ")", mkAddAllW - 6)));
            mkAddAll.active = mkPermitted() && !mkSold() && n > 0 && !waiting && !marketWaiting;
        }

        WorkbenchLook.inset(g, lx - 2, mkListTop - 2, lx + lw + 2, contentBottom + 2);
        List<JsonObject> rows = marketRows();
        int visible = marketVisible();
        mkScroll = Math.max(0, Math.min(mkScroll, rows.size() - visible));

        // Any scope: the server sends one page; reaching the end of it asks for the next (the reply keeps the scroll position).
        if (mkAny() && market != null && !marketWaiting && !waiting && mkRetryTicks <= 0 && mkQueryTicks <= 0 && !market.has("error")
                && market.has("total") && market.getAsJsonArray("rows").size() < market.get("total").getAsInt()
                && market.getAsJsonArray("rows").size() >= mkLimit && mkScroll + visible >= rows.size() - 1 && mkLimit < 1000) {
            mkLimit = Math.min(1000, market.getAsJsonArray("rows").size() + MARKET_PAGE);
            requestMarket();
        }

        if (market == null)
            WorkbenchUi.text(g, font, marketWaiting || mkRetryTicks > 0 ? "Scanning the recipes..." : "Nothing scanned yet.", lx + 2, mkListTop + 2, 0xA0A0A0);
        else if (market.has("error"))
            WorkbenchUi.text(g, font, fit(str(market, "error", ""), lw - 4), lx + 2, mkListTop + 2, 0xFF8080);
        else if (rows.isEmpty())
            WorkbenchUi.text(g, font, fit(!mkQuery.isBlank() ? "No match. Clear the search."
                    : mkSold() ? "The market sells nothing yet." : mkAny() ? "Nothing left to add." : "Nothing left to add: every plant found is already sold.", lw - 4), lx + 2, mkListTop + 2, 0xA0E0A0);

        boolean permitted = mkPermitted() && !waiting;
        Tip hover = null;

        for (int i = 0; i < visible && i + mkScroll < rows.size(); i++) {
            JsonObject r = rows.get(i + mkScroll);
            String id = str(r, "item", "?");
            int y = mkListTop + i * MARKET_ROW;
            int[] bt = marketButton(i);
            boolean rowHover = mouseX >= lx && mouseX < lx + lw && mouseY >= y && mouseY < y + MARKET_ROW;

            if (i % 2 == 1)
                WorkbenchUi.fill(g, lx - 1, y, lx + lw + 1, y + MARKET_ROW, 0x14FFFFFF);

            if (rowHover)
                WorkbenchUi.fill(g, lx - 1, y, lx + lw + 1, y + MARKET_ROW, 0x30FFFFFF);

            icon(g, id, lx + 1, y + 2);
            boolean rs = r.has("recipe");
            String cat = !rs && !marketCat.equals("auto") ? marketCat : str(r, "category", "");
            boolean pending = r.has("pending");
            int kx = bt[0] - 4;

            if (pending)
                kx = tag(g, "Not reloaded", kx, y + 1, 0xFFC060) - 2;

            if (!cat.isEmpty())
                kx = tag(g, catName(cat), kx, y + 1, catColor(cat)) - 2;

            int tx = lx + 21, tw = kx - 2 - tx;
            WorkbenchUi.text(g, font, fit(itemName(id), tw), tx, y + 1, 0xFFFFFF);
            String sub = DataWorkbenchNames.mod(DataWorkbenchNames.namespace(id));

            if (rs && !pending)
                sub += "  ·  " + (mkAny() && !mkSold() ? "Sold  ·  " : "") + str(r, "count", "1") + " x " + payName(str(r, "payment", "?"));
            else if (!rs)
                sub += "  ·  " + srcName(str(r, "src", ""));

            WorkbenchUi.text(g, font, fit(sub, kx - 2 - tx), tx, y + 10, 0x909090);

            String label = rs ? "Remove" : "Add";
            boolean active = permitted;
            Tip tip = rs
                    ? (permitted ? new Tip().title("Remove " + itemName(id), 0xFF9090)
                            .note(r.has("ours") && r.get("ours").getAsBoolean()
                                    ? "Deletes the entry this workbench added, then reloads."
                                    : "Writes a recipe file at the entry's own id with a false condition, which switches it off (Delete file in the Recipes tab brings it back).", 0xC0C0C0)
                            : new Tip().title("Needs op", 0xFF8080))
                    : (permitted ? new Tip().title("Add " + itemName(id), 0x7FD67F)
                            .note("Sell it in the market (" + catName(cat) + ", " + marketCount + " x " + payName(marketPay) + ") and reload.", 0xC0C0C0)
                            : new Tip().title("Needs op", 0xFF8080));
            Tip over = drawRowButton(g, bt[0], bt[1], bt[2], bt[3], label, active, mouseX, mouseY, tip, null);

            if (over != null)
                hover = over;
            else if (rowHover && hover == null && mouseX < bt[0]) {
                Tip t = new Tip().title(itemName(id), 0xFFFFFF)
                        .field("From", DataWorkbenchNames.mod(DataWorkbenchNames.namespace(id)))
                        .field("Category", cat.isEmpty() ? "" : catName(cat));

                if (rs) {
                    t.field("Price", pending ? "" : str(r, "count", "1") + " x " + payName(str(r, "payment", "?")))
                            .field("Entry", str(r, "recipe", ""))
                            .field("Added by", r.has("ours") && r.get("ours").getAsBoolean() ? "this workbench" : "a mod or pack");

                    if (pending)
                        t.gap().note("Written but not reloaded yet.", 0xFFC060);
                }
                else
                    t.field("Found as", srcName(str(r, "src", "")))
                            .field("Price", marketCount + " x " + payName(marketPay));

                hover = t.gap().id(id);
            }
        }

        int total = market == null || !market.has("total") ? 0 : market.get("total").getAsInt();
        String what = mkSold() ? "sold" : marketMode.equals("all") ? "items" : "to add";
        String foot = market == null ? "" : rows.isEmpty() ? total + " " + what + " in all" : (mkScroll + 1) + "-" + Math.min(rows.size(), mkScroll + visible)
                + " of " + rows.size() + " shown, " + total + " " + what + " in all";

        // Any scope stops at 1000 rows: say so instead of leaving a list that just ends.
        if (mkAny() && market != null && market.has("rows") && market.getAsJsonArray("rows").size() < total && mkLimit >= 1000)
            foot += ", refine your search";
        WorkbenchUi.text(g, font, fit(foot, lw - 4), lx + 1, contentBottom - 8, 0x808080);

        if (hover != null)
            drawTip(g, hover, mouseX, mouseY);
    }

    private static String payName(String id) {
        if (id.startsWith("#"))
            return DataWorkbenchNames.words(DataWorkbenchNames.path(id.substring(1)));

        return itemName(id);
    }

    private boolean clickMarket(double mouseX, double mouseY) {
        if (mouseY < mkListTop || mouseY >= mkListTop + marketVisible() * MARKET_ROW || mouseX < lx || mouseX >= lx + lw)
            return false;

        int i = (int) ((mouseY - mkListTop) / MARKET_ROW);
        List<JsonObject> rows = marketRows();

        if (i + mkScroll >= rows.size())
            return false;

        JsonObject r = rows.get(i + mkScroll);
        int[] bt = marketButton(i);

        if (mouseX < bt[0] || mouseX >= bt[0] + bt[2] || mouseY < bt[1] || mouseY >= bt[1] + bt[3])
            return false;

        if (mkPermitted() && !waiting) {
            if (r.has("recipe"))
                marketRemoveOne(str(r, "recipe", ""));
            else
                marketAddOne(str(r, "item", ""));
        }

        return true;
    }

    // ---- tags ----

    private static final int TAG_ROW = 20;
    private boolean tgItemMode;
    /** True = the right list shows suggestions, false = the target tag's members. */
    private boolean tgSuggest;
    private JsonObject tgList;
    private boolean tgListWaiting;
    private String tgQuery = "";
    private int tgScroll, tgRScroll;
    /** Ticks until the tag search / the typed tag is sent; the search is also retried when the server rate-limited it. */
    private int tgQueryTicks = -1, tgRetryTicks = -1, tgNameTicks = -1;
    /** The tag being edited (as typed): the open tag in By tag, the tag the item is unified under in By item. */
    private String tgTag = "";
    private JsonObject tgDetail;
    private boolean tgDetailWaiting;
    private final java.util.Set<String> tgChecked = new java.util.LinkedHashSet<>();
    private String tgItemFor = "";
    private int tgOut = -1;
    private long tgArmedUntil;
    private int tgLTop, tgRTop, tgLeftW, tgRx, tgRw;
    private Button tgAdd, tgAll, tgRep;
    private int tgAddW, tgAllW, tgHeadW;
    /** True = the Tags tab edits block tags instead of item tags. */
    private boolean tgBlocks;
    /** Recipes a Replace in recipes preview counted (the confirm click is armed until {@code tgRepUntil}). */
    private int tgRepCount = -1;
    private long tgRepUntil;
    private static ItemStack tagIcon;
    /**
     * Smart target (server picks, see TagSmart): off = no auto-fill of the box and no auto-check (dev checks of the plain flow
     * turn it off); chips and the live line always show.
     */
    private static boolean tgAuto = true;
    /** Keys ({@code registry|item}, {@code registry|item|tag}) the box was filled / the checks were set for, so each happens once. */
    private String tgPickFor = "", tgAutoFor = "";
    /** Ids the screen checked on its own, and ids the user checked / unchecked by hand (those win over the next auto run). */
    private java.util.Set<String> tgAutoSet = new java.util.LinkedHashSet<>();
    private final java.util.Set<String> tgUserOn = new java.util.HashSet<>(), tgUserOff = new java.util.HashSet<>();
    /** Ticks until the checked set is sent again (the candidate tags are scored over it). */
    private int tgCandTicks = -1;
    private Button tgPickBtn;
    /** Hit boxes of the near-duplicate hint and the "Uncheck auto" link, set while drawing: {x, y, w, h}. */
    private int[] tgNearRect, tgUndoAutoRect;
    /** The live line as drawn (after fitting), for the dev checks. */
    private String tgLiveShown = "";
    private static final int TG_LIVE_Y = 44, TG_CHIP_Y = 56, TG_RIGHT_Y = 74;

    private JsonObject tgTyped() {
        return tgDetail != null && tgDetail.has("typed") && tgDetail.get("typed").isJsonObject() ? tgDetail.getAsJsonObject("typed") : new JsonObject();
    }

    private String tgPick() {
        return tgDetail == null ? "" : str(tgDetail, "pick", "");
    }

    /** Forgets what the smart target did (another item, tag or registry): the next reply starts from the server's picks again. */
    private void tgResetSmart() {
        tgPickFor = "";
        tgAutoFor = "";
        tgAutoSet = new java.util.LinkedHashSet<>();
        tgUserOn.clear();
        tgUserOff.clear();
        tgCandTicks = -1;
    }

    private String tgItemKey() {
        return tgRegistry() + "|" + tgItemId();
    }

    /** Uses this tag as the target: the box, the detail and the auto-checks follow it. */
    private void tgUseTag(String tag) {
        if (!tgItemMode) {
            selectTag(tag);
            return;
        }

        tgTag = tag;
        tgNameTicks = -1;
        tgDetail = null;
        tgRScroll = 0;
        tgArmedUntil = 0;
        tgRepUntil = 0;
        requestTagDetail();
        rebuildWidgets();
    }

    /** The Pick for me button: the server's best guess goes in the box, or the player is told there is none. */
    private void tgPickClicked() {
        if (tgDetail == null)
            return;

        if (tgPick().isEmpty()) {
            setStatus(tgItemMode ? "No good guess: no tag the similar items share and none named like this item. Type one, or pick a chip."
                    : "Pick a tag on the left, or type one: nothing to base a guess on in this view.", false);
            return;
        }

        // tgUseTag clears the detail the pick came from, so name it first.
        String picked = tgPick();
        tgUseTag(picked);
        setStatus("Picked " + picked + ". Change it any time.", true);
    }

    /**
     * Runs once per reply the player is looking at: fills an empty box with the server's pick (once per item) and checks the
     * suggestions the server marked {@code auto} (once per target; items the player unchecked by hand stay unchecked).
     * True when it asked for a new reply and the caller should wait for that.
     */
    private boolean tgApplySmart() {
        if (!tgAuto || tgDetail == null)
            return false;

        if (tgItemMode && tgNorm().isEmpty() && !tgPick().isEmpty() && !tgPickFor.equals(tgItemKey())) {
            tgPickFor = tgItemKey();
            tgTag = tgPick();
            tgNameTicks = -1;
            tgDetail = null;
            requestTagDetail();
            rebuildWidgets();
            return true;
        }

        if (tgNorm().isEmpty())
            return false;

        String key = tgItemKey() + "|" + tgNorm();

        if (key.equals(tgAutoFor))
            return false;

        tgAutoFor = key;
        java.util.Set<String> now = new java.util.LinkedHashSet<>();

        for (JsonObject r : tgRows("suggestions"))
            if (str(r, "fit", "").equals("auto") && !flag(r, "inTarget") && !flag(r, "self"))
                now.add(str(r, "item", ""));

        boolean changed = false;

        for (String id : tgAutoSet)
            if (!now.contains(id) && !tgUserOn.contains(id))
                changed |= tgChecked.remove(id);

        for (String id : now)
            if (!tgUserOff.contains(id))
                changed |= tgChecked.add(id);

        tgAutoSet = now;

        if (changed)
            tgCandTicks = 3;

        return false;
    }

    /** One click undoes everything the screen checked on its own. */
    private void tgUncheckAuto() {
        for (String id : tgAutoSet)
            if (tgChecked.remove(id))
                tgUserOff.add(id);

        tgAutoSet = new java.util.LinkedHashSet<>();
        tgCandTicks = 3;
        rebuildWidgets();
    }

    private int tgAutoChecked() {
        int n = 0;

        for (String id : tgAutoSet)
            if (tgChecked.contains(id))
                n++;

        return n;
    }

    /** A checkbox was clicked by hand: remember it so the next auto run leaves it alone, and re-score the candidates. */
    private void tgToggleChecked(String id) {
        if (tgChecked.remove(id)) {
            tgUserOn.remove(id);
            tgUserOff.add(id);
        }
        else {
            tgChecked.add(id);
            tgUserOff.remove(id);
            tgUserOn.add(id);
        }

        tgArmedUntil = 0;
        tgCandTicks = 8;
        rebuildWidgets();
    }

    /** Rects of the candidate chips as {x, y, w, h, index}, laid out in one row under the Replace button. */
    private List<int[]> tgChipRects() {
        List<int[]> out = new ArrayList<>();
        List<JsonObject> cands = tgRows("candidates");

        if (cands.isEmpty())
            return out;

        int gap = 3;
        int n = Math.min(cands.size(), 5);
        int[] nat = new int[n];
        int total = 0;

        for (int i = 0; i < n; i++) {
            nat[i] = font.width(tgChipLabel(cands.get(i))) + 8;
            total += nat[i];
        }

        int avail = tgRw - gap * (n - 1);
        double k = total > avail ? (double) avail / total : 1.0;
        int x = tgRx;

        for (int i = 0; i < n; i++) {
            int w = Math.max(24, (int) (nat[i] * k));
            out.add(new int[]{x, contentTop + TG_CHIP_Y, w, 14, i});
            x += w + gap;
        }

        return out;
    }

    /** "crops/coffee · 3", "crops/olive · new": the id without {@code c:}, then the member count or "new". */
    private static String tgChipLabel(JsonObject c) {
        String tag = str(c, "tag", "");
        String shown = tag.startsWith("c:") ? tag.substring(2) : tag;
        return shown + " · " + (flag(c, "isNew") ? "new" : intOr(c, "count", 0));
    }

    private String tgNorm() {
        String t = tgTag.trim();

        if (t.startsWith("#"))
            t = t.substring(1);

        if (t.isEmpty())
            return "";

        ResourceLocation rl = ResourceLocation.tryParse(t);
        return rl == null || rl.getPath().isBlank() ? "" : rl.toString();
    }

    private String tgRegistry() {
        return tgBlocks ? "block" : "item";
    }

    /** The inspected item's id, or in block mode the id of its block ("" when the item places none). */
    private String tgItemId() {
        if (stack.isEmpty())
            return "";

        if (tgBlocks) {
            net.minecraft.world.level.block.Block b = net.minecraft.world.level.block.Block.byItem(stack.getItem());
            return b == net.minecraft.world.level.block.Blocks.AIR ? "" : BuiltInRegistries.BLOCK.getKey(b).toString();
        }

        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private JsonObject tgBody() {
        JsonObject body = new JsonObject();
        body.addProperty("registry", tgRegistry());
        return body;
    }

    /** Name of a row's entry: item or block name, or the raw {@code #tag} for a tag reference. */
    private String tgName(String id) {
        if (id.startsWith("#"))
            return id;

        if (!tgBlocks)
            return itemName(id);

        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl == null || !BuiltInRegistries.BLOCK.containsKey(rl) ? id : BuiltInRegistries.BLOCK.get(rl).getName().getString();
    }

    private void tgIcon(GuiGraphics g, String id, int x, int y) {
        if (id.startsWith("#")) {
            g.renderItem(tagIcon, x, y);
            return;
        }

        if (!tgBlocks) {
            icon(g, id, x, y);
            return;
        }

        ResourceLocation rl = ResourceLocation.tryParse(id);
        ItemStack s = rl == null || !BuiltInRegistries.BLOCK.containsKey(rl) ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.BLOCK.get(rl));
        g.renderItem(s.isEmpty() ? new ItemStack(net.minecraft.world.item.Items.BARRIER) : s, x, y);
    }

    private void requestTagList() {
        if (!serverHasIt())
            return;

        tgListWaiting = true;
        JsonObject body = tgBody();
        body.addProperty("query", tgQuery.trim());
        PacketDistributor.sendToServer(new DataWorkbenchNetwork.Request(DataWorkbenchNetwork.TAG_LIST, ItemStack.EMPTY, body.toString()));
    }

    /** Asks for the open tag (By tag) or the inspected item with the typed target (By item); nothing when there is nothing to ask about. */
    private void requestTagDetail() {
        if (!serverHasIt())
            return;

        JsonObject body = tgBody();
        JsonArray checked = new JsonArray();
        int cap = 40;

        for (String id : tgChecked)
            if (cap-- > 0 && !id.startsWith("#"))
                checked.add(id);

        body.add("checked", checked);

        if (tgItemMode) {
            if (tgItemId().isEmpty())
                return;

            body.addProperty("item", tgItemId());
            body.addProperty("tag", tgNorm());
            PacketDistributor.sendToServer(new DataWorkbenchNetwork.Request(DataWorkbenchNetwork.TAG_ITEM, ItemStack.EMPTY, body.toString()));
        }
        else {
            if (tgNorm().isEmpty())
                return;

            body.addProperty("tag", tgNorm());
            PacketDistributor.sendToServer(new DataWorkbenchNetwork.Request(DataWorkbenchNetwork.TAG_MEMBERS, ItemStack.EMPTY, body.toString()));
        }

        tgDetailWaiting = true;
    }

    private JsonObject tgSource() {
        return tgDetail != null && tgDetail.has("targets") ? tgDetail : tgList;
    }

    private JsonArray tgTargets() {
        JsonObject src = tgSource();
        return src != null && src.has("targets") ? src.getAsJsonArray("targets") : new JsonArray();
    }

    private JsonObject tgCurrentTarget() {
        JsonArray t = tgTargets();

        if (t.isEmpty())
            return null;

        if (tgOut < 0) {
            String def = pickedTarget != null ? pickedTarget : str(tgSource(), "defaultTarget", "kubejs");
            tgOut = 0;

            for (int i = 0; i < t.size(); i++)
                if (str(t.get(i).getAsJsonObject(), "id", "").equals(def))
                    tgOut = i;
        }

        return t.get(Math.min(tgOut, t.size() - 1)).getAsJsonObject();
    }

    private boolean tgPermitted() {
        JsonObject src = tgSource();
        return src != null && src.has("permitted") && src.get("permitted").getAsBoolean();
    }

    private boolean tgArmed() {
        return System.currentTimeMillis() < tgArmedUntil;
    }

    private JsonArray tgArr(String key) {
        return tgDetail != null && tgDetail.has(key) && tgDetail.get(key).isJsonArray() ? tgDetail.getAsJsonArray(key) : new JsonArray();
    }

    private List<JsonObject> tgRows(String key) {
        List<JsonObject> out = new ArrayList<>();
        tgArr(key).forEach(e -> out.add(e.getAsJsonObject()));
        return out;
    }

    private static boolean flag(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() && o.get(key).getAsBoolean();
    }

    /** Suggestions that can still be added (not in the target tag yet). */
    private List<String> tgAddable() {
        List<String> out = new ArrayList<>();

        for (JsonObject r : tgRows("suggestions"))
            if (!flag(r, "inTarget"))
                out.add(str(r, "item", ""));

        return out;
    }

    private List<String> tgCheckedAddable() {
        List<String> out = new ArrayList<>();

        for (String id : tgAddable())
            if (tgChecked.contains(id))
                out.add(id);

        return out;
    }

    /** Left list rows: every tag (By tag, after the search) or the inspected item's tags (By item). */
    private List<JsonObject> tgLeftRows() {
        List<JsonObject> out = new ArrayList<>();

        if (tgItemMode) {
            out.addAll(tgRows("tags"));
            return out;
        }

        if (tgList == null || !tgList.has("rows"))
            return out;

        String[] words = tgQuery.toLowerCase(Locale.ROOT).trim().split("\\s+");

        for (JsonElement e : tgList.getAsJsonArray("rows")) {
            JsonObject r = e.getAsJsonObject();
            String tag = str(r, "tag", "");
            String hay = (tag + " " + DataWorkbenchNames.path(tag).replaceAll("[_/]", " ")).toLowerCase(Locale.ROOT);
            boolean all = true;

            for (String w : words)
                if (!w.isEmpty() && !hay.contains(w))
                    all = false;

            if (all)
                out.add(r);
        }

        return out;
    }

    private void selectTag(String tag) {
        tgTag = tag;
        tgDetail = null;
        tgRScroll = 0;
        tgArmedUntil = 0;
        tgResetSmart();

        if (!tgItemMode) {
            tgSuggest = false;
            tgChecked.clear();
        }

        requestTagDetail();
        rebuildWidgets();
    }

    private void setTagMode(boolean item) {
        tgItemMode = item;
        tgResetSmart();
        tgSuggest = item;
        tgScroll = 0;
        tgRScroll = 0;
        tgDetail = null;
        tgChecked.clear();
        tgItemFor = "";
        tgArmedUntil = 0;
        tgRepUntil = 0;

        if (item && stack.isEmpty())
            setStatus("Type an item id above and press Inspect (or Held) to unify it.", true);

        requestTagDetail();
        rebuildWidgets();
    }

    /** Switches between item tags and block tags: every list starts over. */
    private void setTagRegistry(boolean blocks) {
        tgBlocks = blocks;
        tgResetSmart();
        tgList = null;
        tgListWaiting = false;
        tgScroll = 0;
        tgRScroll = 0;
        tgDetail = null;
        tgDetailWaiting = false;
        tgChecked.clear();
        tgItemFor = "";
        tgArmedUntil = 0;
        tgRepUntil = 0;
        tgTag = "";

        if (tgItemMode && !stack.isEmpty() && tgItemId().isEmpty())
            setStatus("That item places no block; type a block item to edit block tags.", false);

        rebuildWidgets();
    }

    /** The Inspect tab's "Tags..." button: the Tags tab in By item mode for the inspected item. */
    private void openTagsForInspected() {
        tgTag = "";
        setTagMode(true);
        setTab(TAB_TAGS);
    }

    private void initTags() {
        if (!tgItemMode && tgList == null && !tgListWaiting)
            requestTagList();

        if (tgDetail == null && !tgDetailWaiting)
            requestTagDetail();

        int y = contentTop;
        tgLeftW = Math.min(190, (int) (pw * 0.40));
        tgRx = px + tgLeftW + 6;
        tgRw = pw - tgLeftW - 6;
        tgLTop = y + 24;
        tgRTop = y + TG_RIGHT_Y;

        int modeW = Math.min(50, tgLeftW / 3);
        int regW = Math.min(46, tgLeftW / 3);
        tgHeadW = modeW + regW + 4;
        addRenderableWidget(Button.builder(Component.literal(fit(tgBlocks ? "Blocks" : "Items", regW - 6)), b -> setTagRegistry(!tgBlocks))
                .bounds(px + modeW + 2, y, regW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(tgBlocks
                        ? "Editing block tags (minecraft:mineable/..., c:ores/...). Click for item tags."
                        : "Editing item tags (what recipes use). Click for block tags.")))
                .build());
        addRenderableWidget(Button.builder(Component.literal(fit(tgItemMode ? "By item" : "By tag", modeW - 6)), b -> setTagMode(!tgItemMode))
                .bounds(px, y, modeW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(tgItemMode
                        ? "By item: the inspected item's tags, and items that look like the same thing. Click to browse every tag instead."
                        : "By tag: every item tag in the game. Click to start from an item (the one in the box above) instead.")))
                .build());

        if (!tgItemMode) {
            EditBox search = new KitEditBox(WorkbenchLook::theme, font, px + tgHeadW, y, tgLeftW - tgHeadW, 18, Component.literal("Search tags"));
            search.setMaxLength(100);
            SearchWords.paged(search, "tags", () -> names(rows(tgList), "tag"));
            search.setValue(tgQuery);
            search.setHint(Component.literal(hintFor(search, "search tags", "search")).withStyle(ChatFormatting.DARK_GRAY));
            search.setResponder(v -> {
                if (!v.equals(tgQuery))
                    tgQueryTicks = 8;

                tgQuery = v;
                tgScroll = 0;
            });
            addRenderableWidget(search);
        }

        int nameW = Math.min(52, tgRw / 5);
        String pickLabel = font.width("Pick for me") + 10 <= Math.min(70, tgRw / 5) ? "Pick for me" : "Pick";
        int pickW = Math.max(font.width(pickLabel) + 10, Math.min(70, tgRw / 5));
        EditBox tag = new KitEditBox(WorkbenchLook::theme, font, tgRx, y, tgRw - nameW - pickW - 4, 18, Component.literal("Tag"));
        tag.setMaxLength(120);
        tag.setValue(tgTag);
        tag.setHint(Component.literal("tag, e.g. c:crops/coffee").withStyle(ChatFormatting.DARK_GRAY));
        tag.setResponder(v -> {
            if (!v.equals(tgTag))
                tgNameTicks = 10;

            tgTag = v;
            tgArmedUntil = 0;
            tgRepUntil = 0;
        });
        tag.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(tgItemMode
                ? "The tag to put the checked items under. Type a new name to create the tag."
                : "The tag shown below. Type a new name to create it.")));
        addRenderableWidget(tag);
        JsonArray names = tgArr("names");
        Button nameBtn = Button.builder(Component.literal(fit("Names", nameW - 6)), b -> {
                    JsonArray now = tgArr("names");

                    if (now.isEmpty())
                        return;

                    int i = -1;

                    for (int k = 0; k < now.size(); k++)
                        if (now.get(k).getAsString().equals(tgNorm()))
                            i = k;

                    int n = now.size();
                    int next = i < 0 ? (hasShiftDown() ? n - 1 : 0) : (i + (hasShiftDown() ? n - 1 : 1)) % n;
                    tgTag = now.get(next).getAsString();
                    tgNameTicks = -1;
                    tgDetail = null;
                    tgArmedUntil = 0;
                    tgRepUntil = 0;
                    requestTagDetail();
                    rebuildWidgets();
                }).bounds(tgRx + tgRw - nameW, y, nameW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(names.isEmpty()
                        ? "No tag names to suggest yet."
                        : "Tag names that fit these items: existing tags first, then common-tag style names. Click cycles, Shift+click back.")))
                .build();
        nameBtn.active = !names.isEmpty();
        addRenderableWidget(nameBtn);
        tgPickBtn = Button.builder(Component.literal(pickLabel), b -> tgPickClicked())
                .bounds(tgRx + tgRw - nameW - pickW - 2, y, pickW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(tgItemMode
                        ? "Fills the box with the tag that fits best: one the similar items already share, one named like this item, or the pattern of its own tags. Does nothing when there is no good guess."
                        : "Needs By item: a guess comes from the item's own tags and the similar items.")))
                .build();
        tgPickBtn.active = tgDetail != null && !tgDetail.has("error");
        addRenderableWidget(tgPickBtn);

        // Row 2: view toggle (Suggest / Members) and Replace in recipes.
        y += 22;
        boolean fileThere = tgDetail != null && flag(tgDetail, "file");
        boolean canWrite = tgPermitted() && !waiting && !tgNorm().isEmpty();
        int nSug = tgAddable().size();
        int nMem = intOr(tgDetail, "membersTotal", 0);
        int viewW = Math.min(96, Math.max(70, tgRw * 42 / 100));
        addRenderableWidget(Button.builder(Component.literal(fit(tgSuggest ? "Suggest (" + nSug + ")" : "Members (" + nMem + ")", viewW - 6)), b -> {
                    tgSuggest = !tgSuggest;
                    tgRScroll = 0;
                    tgArmedUntil = 0;
                    rebuildWidgets();
                }).bounds(tgRx, y, viewW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(tgSuggest
                        ? "Showing items that look like the same thing. Click to see the tag's members instead."
                        : "Showing the tag's members. Click to see items that look like the same thing.")))
                .build());

        int repW = tgRw - viewW - 4;
        tgRep = Button.builder(Component.literal(fit("Replace in recipes", repW - 6)), b -> tgReplaceClicked())
                .bounds(tgRx + viewW + 4, y, repW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(!tgPermitted()
                        ? "Needs op (permission level from the server config)"
                        : tgBlocks ? "Recipes name items: switch to Items to use this."
                        : "Rewrite recipes that name one of this tag's members so they accept the tag instead. The first click counts the recipes, the second writes them (Undo per recipe in the Recipes tab).")))
                .build();
        tgRep.active = canWrite && !tgBlocks && nMem > 0;
        addRenderableWidget(tgRep);

        // Unified bottom bar: Output target, Undo, Add (n), All (n).
        int right = px + pw, ax = right;
        tgAllW = 54;
        ax -= tgAllW;
        tgAll = Button.builder(Component.literal(fit((tgArmed() ? "Confirm (" : "All (") + nSug + ")", tgAllW - 6)), b -> tgAddAllClicked())
                .bounds(ax, actionBarY, tgAllW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(!tgPermitted()
                        ? "Needs op (permission level from the server config)"
                        : "Put every listed suggestion in the tag. Click twice to confirm.")))
                .build();
        tgAll.active = canWrite && tgSuggest && nSug > 0;
        addRenderableWidget(tgAll);

        tgAddW = 56;
        ax -= tgAddW + 2;
        tgAdd = WorkbenchLook.primary(Button.builder(Component.literal(fit("Add (" + tgCheckedAddable().size() + ")", tgAddW - 6)), b -> tgAddChecked())
                .bounds(ax, actionBarY, tgAddW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(!tgPermitted()
                        ? "Needs op (permission level from the server config)"
                        : "Put the checked suggestions in the tag (one tag file, then a reload). Click a row to check it.")))
                .build());
        tgAdd.active = canWrite && tgSuggest && !tgCheckedAddable().isEmpty();
        addRenderableWidget(tgAdd);

        int undoW = 40;
        ax -= undoW + 2;
        Button undo = Button.builder(Component.literal(fit("Undo", undoW - 6)), b -> {
                    JsonObject body = new JsonObject();
                    sendTag(DataWorkbenchNetwork.TAG_UNDO, body, "Removing our tag file");
                }).bounds(ax, actionBarY, undoW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(!tgPermitted()
                        ? "Needs op (permission level from the server config)"
                        : "Delete the tag file this workbench wrote for this tag (everything it added or removed), then reload.")))
                .build();
        undo.active = canWrite && fileThere;
        addRenderableWidget(undo);

        JsonObject t = tgCurrentTarget();
        int outW = Math.min(72, Math.max(52, font.width(t == null ? "-" : str(t, "label", "?")) + 10));
        ax -= outW + 2;
        Button out = Button.builder(Component.literal(fit(t == null ? "-" : str(t, "label", "?"), outW - 6)), b -> {
                    tgOut = (tgOut + 1) % Math.max(1, tgTargets().size());
                    JsonObject nt = tgCurrentTarget();
                    pickedTarget = nt == null ? null : str(nt, "id", null);
                    rebuildWidgets();
                }).bounds(ax, actionBarY, outW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(t == null ? ""
                        : "Save to " + str(t, "label", "") + ": " + str(t, "hint", "") + ". Click to change.")))
                .build();
        out.active = tgTargets().size() > 1;
        addRenderableWidget(out);
        bottomRightW = right - ax + 4;
    }

    private boolean tgRepArmed() {
        return tgRepCount > 0 && System.currentTimeMillis() < tgRepUntil;
    }

    private void tgReplaceClicked() {
        JsonObject body = new JsonObject();
        body.addProperty("all", true);
        boolean apply = tgRepArmed();
        body.addProperty("preview", !apply);
        sendTag(DataWorkbenchNetwork.TAG_REPLACE, body, apply ? "Rewriting recipes" : "Counting recipes");
    }

    private void tgAddChecked() {
        List<String> ids = tgCheckedAddable();

        if (ids.isEmpty())
            return;

        JsonObject body = new JsonObject();
        JsonArray add = new JsonArray();
        ids.forEach(add::add);
        body.add("add", add);
        sendTag(DataWorkbenchNetwork.TAG_SAVE, body, "Adding " + ids.size() + " item(s) to the tag");
    }

    private void tgAddAllClicked() {
        List<String> ids = tgAddable();

        if (ids.isEmpty())
            return;

        if (!tgArmed()) {
            tgArmedUntil = System.currentTimeMillis() + 4000;
            setStatus("Click Confirm to put " + ids.size() + " item(s) in " + tgNorm() + ".", true);
            rebuildWidgets();
            return;
        }

        tgArmedUntil = 0;
        JsonObject body = new JsonObject();
        JsonArray add = new JsonArray();
        ids.forEach(add::add);
        body.add("add", add);
        sendTag(DataWorkbenchNetwork.TAG_SAVE, body, "Adding " + ids.size() + " item(s) to the tag");
    }

    private void tgAddOne(String item) {
        JsonObject body = new JsonObject();
        JsonArray add = new JsonArray();
        add.add(item);
        body.add("add", add);
        sendTag(DataWorkbenchNetwork.TAG_SAVE, body, "Adding to the tag");
    }

    private void tgRemoveOne(String item) {
        JsonObject body = new JsonObject();
        JsonArray remove = new JsonArray();
        remove.add(item);
        body.add("remove", remove);
        sendTag(DataWorkbenchNetwork.TAG_SAVE, body, "Removing from the tag");
    }

    /** Adds the registry, tag, output, view and reload choice to {@code body} and sends it; the reply is the tag's fresh view. */
    private void sendTag(int action, JsonObject body, String working) {
        if (!serverHasIt())
            return;

        String tag = tgNorm();

        if (tag.isEmpty()) {
            setStatus("Type a tag name first, like c:crops/coffee.", false);
            return;
        }

        JsonObject t = tgCurrentTarget();

        if (t == null) {
            setStatus("No output is available here.", false);
            return;
        }

        body.addProperty("registry", tgRegistry());
        body.addProperty("tag", tag);
        body.addProperty("target", str(t, "id", ""));

        if (action != DataWorkbenchNetwork.TAG_REPLACE)
            tgRepUntil = 0;

        body.addProperty("mode", tgItemMode ? "item" : "tag");

        if (tgItemMode)
            body.addProperty("item", tgItemId());

        String json = withReload(body).toString();

        if (json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_RECIPE_BYTES) {
            setStatus("Too many items for one request.", false);
            return;
        }

        waiting = true;
        setStatus(working + (autoReload ? " and reloading..." : "..."), true);
        PacketDistributor.sendToServer(new DataWorkbenchNetwork.Request(action, ItemStack.EMPTY, json));
        rebuildWidgets();
    }

    private int tgLeftVisible() {
        return Math.max(1, (contentBottom - tgLTop - 10) / TAG_ROW);
    }

    private int tgRightVisible() {
        return Math.max(1, (contentBottom - tgRTop - 10) / TAG_ROW);
    }

    /** Remove box of a visible left row (By item only): {x, y, w, h}. */
    private int[] tgLeftButton(int i) {
        int w = 44, h = 14;
        return new int[]{px + tgLeftW - w - 2, tgLTop + i * TAG_ROW + 3, w, h};
    }

    /** Add / Remove box of a visible right row: {x, y, w, h}. */
    private int[] tgRightButton(int i) {
        int w = 42, h = 14;
        return new int[]{tgRx + tgRw - w - 2, tgRTop + i * TAG_ROW + 3, w, h};
    }

    /** The reason from the server with a tag id turned into words ("also in c:seeds" -> "also in Seeds"). */
    private static String reasonText(String reason) {
        StringBuilder sb = new StringBuilder();

        for (String part : reason.split("; ")) {
            if (!sb.isEmpty())
                sb.append("; ");

            sb.append(part.startsWith("also in ") ? "also in " + DataWorkbenchNames.words(DataWorkbenchNames.path(part.substring(8))) : part);
        }

        return sb.toString();
    }

    private void renderTags(GuiGraphics g, int mouseX, int mouseY) {
        if (tgAdd != null) {
            tgAdd.setMessage(Component.literal(fit("Add (" + tgCheckedAddable().size() + ")", tgAddW - 6)));
            tgAdd.active = tgPermitted() && !waiting && !tgNorm().isEmpty() && tgSuggest && !tgCheckedAddable().isEmpty();
        }

        if (tgAll != null) {
            int n = tgAddable().size();
            tgAll.setMessage(Component.literal(fit((tgArmed() ? "Confirm (" : "All (") + n + ")", tgAllW - 6)));
            tgAll.active = tgPermitted() && !waiting && !tgNorm().isEmpty() && tgSuggest && n > 0;
        }

        if (tgRep != null) {
            tgRep.setMessage(Component.literal(fit(tgRepArmed() ? "Confirm (" + tgRepCount + " recipes)" : "Replace in recipes", tgRep.getWidth() - 6)));
            tgRep.active = tgPermitted() && !waiting && !tgBlocks && !tgNorm().isEmpty() && tgDetail != null && intOr(tgDetail, "membersTotal", 0) > 0;
        }

        if (tagIcon == null)
            tagIcon = new ItemStack(net.minecraft.world.item.Items.NAME_TAG);

        Tip hover = null;
        boolean permitted = tgPermitted() && !waiting;

        // ---- smart target: the live line and the candidate chips ----
        tgNearRect = null;
        tgUndoAutoRect = null;
        tgLiveShown = "";

        if (tgPickBtn != null)
            tgPickBtn.active = tgDetail != null && !tgDetail.has("error");

        if (tgDetail != null && !tgDetail.has("error")) {
            JsonObject ty = tgTyped();
            String near = str(ty, "near", "");
            List<JsonObject> cands = tgRows("candidates");
            String live;
            int liveColor = 0xA0A0A0;

            if (tgNorm().isEmpty()) {
                live = !cands.isEmpty() ? "No tag yet. Click a suggestion below, or Pick for me." : tgItemMode ? "No good guess for this item. Type a tag name." : "";
            }
            else if (flag(ty, "exists")) {
                int mem = intOr(ty, "members", 0);
                int selTotal = intOr(ty, "selTotal", 0);
                live = "Exists, " + mem + (mem == 1 ? " member" : " members")
                        + (selTotal > 0 ? ", " + intOr(ty, "selIn", 0) + " of " + selTotal + " checked already in it" : "");
                liveColor = 0x80E080;
            }
            else if (!near.isEmpty()) {
                live = "New tag, but " + near + " exists. Click to use it.";
                liveColor = 0xFFB050;
            }
            else {
                live = "New tag";
                liveColor = 0xFFD060;
            }

            int autos = tgAutoChecked();
            String undoText = autos > 0 ? "Uncheck auto (" + autos + ")" : "";
            int undoW = undoText.isEmpty() ? 0 : font.width(undoText) + 4;
            String shown = fit(live, tgRw - undoW - 6);
            tgLiveShown = shown;
            WorkbenchUi.text(g, font, shown, tgRx + 1, contentTop + TG_LIVE_Y + 1, liveColor);

            if (!shown.equals(live) && mouseX >= tgRx && mouseX < tgRx + tgRw - undoW && mouseY >= contentTop + TG_LIVE_Y && mouseY < contentTop + TG_LIVE_Y + 10)
                hover = Tip.of(live);

            if (!near.isEmpty() && !flag(ty, "exists") && !tgNorm().isEmpty())
                tgNearRect = new int[]{tgRx, contentTop + TG_LIVE_Y, Math.min(tgRw - undoW, font.width(shown) + 2), 10};

            if (autos > 0) {
                int ux = tgRx + tgRw - undoW + 2;
                boolean uh = mouseX >= ux - 2 && mouseX < tgRx + tgRw && mouseY >= contentTop + TG_LIVE_Y - 1 && mouseY < contentTop + TG_LIVE_Y + 10;
                WorkbenchUi.text(g, font, undoText, ux, contentTop + TG_LIVE_Y + 1, uh ? 0xFFFFFF : 0x9FC8E8);
                WorkbenchUi.fill(g, ux, contentTop + TG_LIVE_Y + 10, ux + font.width(undoText), contentTop + TG_LIVE_Y + 11, uh ? 0xFFFFFFFF : 0xFF9FC8E8);
                tgUndoAutoRect = new int[]{ux - 2, contentTop + TG_LIVE_Y - 1, tgRx + tgRw - ux + 2, 12};

                if (uh)
                    hover = new Tip().title("Uncheck what was checked for you", 0x9FC8E8)
                            .note("Leaves the rows you checked yourself. Each row can also be unchecked on its own.", 0xC0C0C0).gap();
            }

            String sel = tgNorm();

            for (int[] rc : tgChipRects()) {
                JsonObject c = cands.get(rc[4]);
                String ctag = str(c, "tag", "");
                boolean chover = mouseX >= rc[0] && mouseX < rc[0] + rc[2] && mouseY >= rc[1] && mouseY < rc[1] + rc[3];

                if (WorkbenchLook.current() == WorkbenchLook.VANILLA) {
                    var t = WorkbenchLook.theme();
                    boolean isSel = ctag.equals(sel);
                    int bg = isSel ? t.btnSelectedBg : chover ? t.btnHoverBg : t.wellBg;
                    int edge = isSel ? t.accentBlue : ctag.equals(tgPick()) ? t.accentGreen : t.dividerDark;
                    int fg = isSel ? t.btnSelectedText : flag(c, "isNew") ? t.accentBlue : t.text;
                    g.fill(rc[0], rc[1], rc[0] + rc[2], rc[1] + rc[3], bg);
                    g.renderOutline(rc[0], rc[1], rc[2], rc[3], edge);
                    g.drawString(font, fit(tgChipLabel(c), rc[2] - 6), rc[0] + 4, rc[1] + 3, io.github.watdafawx.foxui.GuiKitTheme.ensureContrast(fg, bg, 4.5), false);
                }
                else {
                    int edge = ctag.equals(sel) ? 0xFFFFD060 : ctag.equals(tgPick()) ? 0xFF7FD67F : 0xFF707070;
                    WorkbenchUi.fill(g, rc[0], rc[1], rc[0] + rc[2], rc[1] + rc[3], chover ? 0xFF3A3A3A : 0xFF222222);
                    g.renderOutline(rc[0], rc[1], rc[2], rc[3], edge);
                    WorkbenchUi.text(g, font, fit(tgChipLabel(c), rc[2] - 6), rc[0] + 4, rc[1] + 3, flag(c, "isNew") ? 0x9FC8E8 : 0xFFFFFF);
                }

                if (chover) {
                    Tip t = new Tip().title(ctag, 0xFFFFFF)
                            .field(flag(c, "isNew") ? "Tag" : "Members", flag(c, "isNew") ? "new, not created yet" : Integer.toString(intOr(c, "count", 0)))
                            .field("Why", reasonText(str(c, "reason", "")));

                    if (ctag.equals(tgPick()))
                        t.note("Best guess: Pick for me uses this one.", 0x7FD67F);

                    hover = t.note(ctag.equals(sel) ? "Already the target." : "Click to use it as the target tag.", 0xC0C0C0).gap().id(ctag);
                }
            }
        }

        // ---- left: tags ----
        WorkbenchLook.inset(g, px, tgLTop - 2, px + tgLeftW, contentBottom + 2);

        if (tgItemMode) {
            int ix = px + tgHeadW;

            if (stack.isEmpty())
                WorkbenchUi.text(g, font, fit("No item yet", px + tgLeftW - ix), ix, contentTop + 5, 0xA0A0A0);
            else if (tgBlocks && tgItemId().isEmpty())
                WorkbenchUi.text(g, font, fit("No block", px + tgLeftW - ix), ix, contentTop + 5, 0xFFB050);
            else {
                tgIcon(g, tgItemId().isEmpty() ? BuiltInRegistries.ITEM.getKey(stack.getItem()).toString() : tgItemId(), ix, contentTop + 1);
                WorkbenchUi.text(g, font, fit(stack.getHoverName().getString(), px + tgLeftW - ix - 20), ix + 20, contentTop + 5, 0xFFFFFF);
            }
        }

        List<JsonObject> left = tgLeftRows();
        int lv = tgLeftVisible();
        tgScroll = Math.max(0, Math.min(tgScroll, left.size() - lv));

        if (left.isEmpty()) {
            String msg = tgItemMode ? (stack.isEmpty() ? "Inspect an item above." : tgItemId().isEmpty() ? "That item places no block." : tgDetail == null ? "Loading..." : "This item is in no tag.")
                    : tgList == null ? (tgListWaiting || tgRetryTicks > 0 ? "Loading the tags..." : "Nothing loaded yet.")
                    : tgList.has("error") ? str(tgList, "error", "") : "No tag matches.";
            note(g, msg, px + 4, tgLTop + 2, tgLeftW - 8, 0xA0A0A0);
        }

        String sel = tgNorm();

        for (int i = 0; i < lv && i + tgScroll < left.size(); i++) {
            JsonObject r = left.get(i + tgScroll);
            String tag = str(r, "tag", "?");
            int y = tgLTop + i * TAG_ROW;
            boolean rowHover = mouseX >= px && mouseX < px + tgLeftW && mouseY >= y && mouseY < y + TAG_ROW;

            if (tag.equals(sel))
                WorkbenchUi.fill(g, px + 1, y, px + tgLeftW - 1, y + TAG_ROW, 0x40FFD060);
            else if (rowHover)
                WorkbenchUi.fill(g, px + 1, y, px + tgLeftW - 1, y + TAG_ROW, 0x30FFFFFF);
            else if (i % 2 == 1)
                WorkbenchUi.fill(g, px + 1, y, px + tgLeftW - 1, y + TAG_ROW, 0x14FFFFFF);

            g.renderItem(tagIcon, px + 1, y + 2);
            int right = tgItemMode ? tgLeftButton(i)[0] - 4 : px + tgLeftW - 2;
            boolean ours = flag(r, "ours");

            if (ours)
                right = tag(g, flag(r, "pending") ? "Not reloaded" : flag(r, "emptied") ? "Emptied" : "Edited", right, y + 1, 0xFFD060) - 2;

            int tx = px + 21;
            WorkbenchUi.text(g, font, fit(DataWorkbenchNames.words(DataWorkbenchNames.path(tag)), right - tx), tx, y + 1, 0xFFFFFF);
            int cnt = intOr(r, "count", 0);
            int subRight = tgItemMode ? tgLeftButton(i)[0] - 4 : px + tgLeftW - 2;
            WorkbenchUi.text(g, font, fit(DataWorkbenchNames.mod(DataWorkbenchNames.namespace(tag)) + "  ·  " + cnt + (cnt == 1 ? " item" : " items"),
                    subRight - tx), tx, y + 10, 0x909090);

            if (tgItemMode) {
                int[] bt = tgLeftButton(i);
                Tip tip = permitted ? new Tip().title("Take " + stackName() + " out of this tag", 0xFF9090)
                        .note(ours ? "Drops it from the tag file this workbench wrote." : "Writes it into the remove list of our tag file for this tag, which hides it from the tag.", 0xC0C0C0)
                        : new Tip().title("Needs op", 0xFF8080);
                Tip over = drawRowButton(g, bt[0], bt[1], bt[2], bt[3], "Remove", permitted, mouseX, mouseY, tip, null);

                if (over != null)
                    hover = over;
            }

            if (hover == null && rowHover && !(tgItemMode && mouseX >= tgLeftButton(i)[0])) {
                Tip t = new Tip().title(DataWorkbenchNames.words(DataWorkbenchNames.path(tag)), 0xFFFFFF)
                        .field("From", DataWorkbenchNames.mod(DataWorkbenchNames.namespace(tag)))
                        .field("Items", Integer.toString(cnt));

                if (ours)
                    t.note(flag(r, "emptied") ? "Emptied by this workbench: the tag stays, with no members." : "Edited by this workbench.", 0xFFD060);

                hover = t.gap().id(tag);
            }
        }

        String lfoot = tgItemMode ? left.size() + " tag(s)"
                : tgList == null ? "" : left.isEmpty() ? intOr(tgList, "total", 0) + " in all"
                : (tgScroll + 1) + "-" + Math.min(left.size(), tgScroll + lv) + " of " + left.size() + " shown, " + intOr(tgList, "total", 0) + " in all";
        WorkbenchUi.text(g, font, fit(lfoot, tgLeftW - 6), px + 3, contentBottom - 8, 0x808080);

        // ---- right: members or suggestions ----
        WorkbenchLook.inset(g, tgRx, tgRTop - 2, px + pw, contentBottom + 2);
        List<JsonObject> rows = tgRows(tgSuggest ? "suggestions" : "members");
        int rv = tgRightVisible();
        tgRScroll = Math.max(0, Math.min(tgRScroll, rows.size() - rv));

        if (tgDetail == null)
            note(g, tgDetailWaiting ? "Loading..." : tgItemMode && stack.isEmpty() ? "Type an item id above, then Inspect (or Held)."
                    : tgItemMode && tgItemId().isEmpty() ? "That item places no block."
                    : !tgItemMode && sel.isEmpty() ? "Pick a tag on the left, or type a tag name above." : "Nothing loaded.", tgRx + 4, tgRTop + 2, tgRw - 8, 0xA0A0A0);
        else if (tgDetail.has("error"))
            note(g, str(tgDetail, "error", ""), tgRx + 4, tgRTop + 2, tgRw - 8, 0xFF8080);
        else if (rows.isEmpty())
            note(g, tgSuggest ? (tgDetail.has("suggestNote") ? str(tgDetail, "suggestNote", "") : "No similar items found.")
                    : sel.isEmpty() ? "Type a tag name above." : "No members yet. Add items from the suggestions.", tgRx + 4, tgRTop + 2, tgRw - 8, 0xA0E0A0);

        for (int i = 0; i < rv && i + tgRScroll < rows.size(); i++) {
            JsonObject r = rows.get(i + tgRScroll);
            String id = str(r, "item", "?");
            int y = tgRTop + i * TAG_ROW;
            int[] bt = tgRightButton(i);
            boolean rowHover = mouseX >= tgRx && mouseX < px + pw && mouseY >= y && mouseY < y + TAG_ROW;
            boolean in = tgSuggest && flag(r, "inTarget");
            boolean self = tgSuggest && flag(r, "self");
            String fit = tgSuggest ? str(r, "fit", "") : "";
            boolean dim = fit.equals("no") && !in;

            if (rowHover)
                WorkbenchUi.fill(g, tgRx + 1, y, px + pw - 1, y + TAG_ROW, 0x30FFFFFF);
            else if (i % 2 == 1)
                WorkbenchUi.fill(g, tgRx + 1, y, px + pw - 1, y + TAG_ROW, 0x14FFFFFF);

            int ix = tgRx + 1;

            if (tgSuggest) {
                int cx = tgRx + 2, cy = y + 6;
                WorkbenchUi.fill(g, cx, cy, cx + 9, cy + 9, 0xFF202020);
                g.renderOutline(cx, cy, 9, 9, in ? 0xFF505050 : dim ? 0xFF707070 : 0xFFA0A0A0);

                if (tgChecked.contains(id) && !in)
                    WorkbenchUi.fill(g, cx + 2, cy + 2, cx + 7, cy + 7, 0xFF7FD67F);

                ix = tgRx + 14;
            }

            tgIcon(g, id, ix, y + 2);
            int kx = bt[0] - 4;
            boolean ref = flag(r, "ref");

            if (in)
                kx = tag(g, "In tag", kx, y + 1, 0x80E080) - 2;
            else if (self)
                kx = tag(g, "Inspected", kx, y + 1, 0x7FB8FF) - 2;
            else if (dim)
                kx = tag(g, "Other kind", kx, y + 1, 0xC09070) - 2;
            else if (tgSuggest && fit.equals("auto") && tgChecked.contains(id))
                kx = tag(g, "Auto", kx, y + 1, 0x7FD67F) - 2;
            else if (!tgSuggest && ref)
                kx = tag(g, "Tag", kx, y + 1, 0x9FC8E8) - 2;
            else if (!tgSuggest && flag(r, "ours"))
                kx = tag(g, "Added by you", kx, y + 1, 0xFFD060) - 2;

            int tx = ix + 20;
            WorkbenchUi.text(g, font, fit(tgName(id), kx - 2 - tx), tx, y + 1, dim ? 0x808080 : 0xFFFFFF);
            String sub = ref ? "Tag reference, read-only" : DataWorkbenchNames.mod(DataWorkbenchNames.namespace(id));

            if (tgSuggest)
                sub += "  ·  " + (dim ? str(r, "fitWhy", "").replace("Not checked: ", "Not checked, ") : reasonText(str(r, "reason", "")));

            WorkbenchUi.text(g, font, fit(sub, kx - 2 - tx), tx, y + 10, dim ? 0xA08060 : 0x909090);

            boolean active = permitted && !tgNorm().isEmpty() && !in;
            String label = tgSuggest ? "Add" : "Remove";
            Tip tip = !tgPermitted() ? new Tip().title("Needs op", 0xFF8080)
                    : tgSuggest ? new Tip().title("Add " + tgName(id) + " to the tag", 0x7FD67F)
                            .note(in ? "Already in the tag." : tgNorm().isEmpty() ? "Type a tag name first." : "Puts it in " + tgNorm() + " and reloads.", 0xC0C0C0)
                    : ref ? new Tip().title("Remove the reference " + id, 0xFF9090).note("Drops the #tag entry from the tag file this workbench wrote.", 0xC0C0C0)
                    : new Tip().title("Remove " + tgName(id) + " from the tag", 0xFF9090)
                            .note(flag(r, "ours") ? "Drops it from the tag file this workbench wrote." : "Another pack put it there: our tag file hides it with a remove entry.", 0xC0C0C0);
            Tip over = drawRowButton(g, bt[0], bt[1], bt[2], bt[3], label, tgSuggest ? active : permitted, mouseX, mouseY, tip, null);

            if (over != null)
                hover = over;
            else if (rowHover && hover == null && mouseX < bt[0]) {
                Tip t = new Tip().title(tgName(id), 0xFFFFFF)
                        .field("From", ref ? "A tag it includes" : DataWorkbenchNames.mod(DataWorkbenchNames.namespace(id)));

                if (tgSuggest) {
                    t.field("Why", reasonText(str(r, "reason", "")));

                    if (!str(r, "fitWhy", "").isEmpty())
                        t.note(str(r, "fitWhy", ""), dim ? 0xC09070 : 0x7FD67F);

                    t.note(in ? "Already in the tag." : tgChecked.contains(id) ? "Checked: Add (n) puts it in the tag. Click to uncheck." : "Click to check it for Add (n).", 0xC0C0C0);
                }
                else if (flag(r, "ours"))
                    t.note("Added by this workbench.", 0xFFD060);

                hover = t.gap().id(id);
            }
        }

        String what = tgSuggest ? "suggestions" : "members";
        int total = tgSuggest ? rows.size() : intOr(tgDetail, "membersTotal", rows.size());
        String foot = tgDetail == null ? "" : rows.isEmpty() ? "0 " + what : (tgRScroll + 1) + "-" + Math.min(rows.size(), tgRScroll + rv) + " of " + total + " " + what
                + (tgDetail != null && intOr(tgDetail, "removedByUs", 0) > 0 ? ", " + intOr(tgDetail, "removedByUs", 0) + " hidden by us" : "");
        WorkbenchUi.text(g, font, fit(foot, tgRw - 6), tgRx + 3, contentBottom - 8, 0x808080);

        if (hover != null)
            drawTip(g, hover, mouseX, mouseY);
    }

    private String stackName() {
        return stack.isEmpty() ? "the item" : stack.getHoverName().getString();
    }

    private boolean clickTags(double mouseX, double mouseY) {
        // Candidate chips, the near-duplicate hint and the undo link under the target row.
        List<JsonObject> cands = tgRows("candidates");

        for (int[] rc : tgChipRects())
            if (mouseX >= rc[0] && mouseX < rc[0] + rc[2] && mouseY >= rc[1] && mouseY < rc[1] + rc[3]) {
                tgUseTag(str(cands.get(rc[4]), "tag", ""));
                return true;
            }

        if (tgNearRect != null && mouseX >= tgNearRect[0] && mouseX < tgNearRect[0] + tgNearRect[2] && mouseY >= tgNearRect[1] && mouseY < tgNearRect[1] + tgNearRect[3]) {
            tgUseTag(str(tgTyped(), "near", ""));
            return true;
        }

        if (tgUndoAutoRect != null && mouseX >= tgUndoAutoRect[0] && mouseX < tgUndoAutoRect[0] + tgUndoAutoRect[2]
                && mouseY >= tgUndoAutoRect[1] && mouseY < tgUndoAutoRect[1] + tgUndoAutoRect[3]) {
            tgUncheckAuto();
            return true;
        }

        // Left list.
        if (mouseX >= px && mouseX < px + tgLeftW && mouseY >= tgLTop && mouseY < tgLTop + tgLeftVisible() * TAG_ROW) {
            int i = (int) ((mouseY - tgLTop) / TAG_ROW);
            List<JsonObject> left = tgLeftRows();

            if (i + tgScroll >= left.size())
                return false;

            String tag = str(left.get(i + tgScroll), "tag", "");

            if (tgItemMode) {
                int[] bt = tgLeftButton(i);

                if (mouseX >= bt[0] && mouseX < bt[0] + bt[2] && mouseY >= bt[1] && mouseY < bt[1] + bt[3]) {
                    if (tgPermitted() && !waiting && !tgItemId().isEmpty()) {
                        tgTag = tag;
                        tgRemoveOne(tgItemId());
                    }

                    return true;
                }
            }

            selectTag(tag);
            return true;
        }

        // Right list.
        if (mouseX >= tgRx && mouseX < px + pw && mouseY >= tgRTop && mouseY < tgRTop + tgRightVisible() * TAG_ROW) {
            int i = (int) ((mouseY - tgRTop) / TAG_ROW);
            List<JsonObject> rows = tgRows(tgSuggest ? "suggestions" : "members");

            if (i + tgRScroll >= rows.size())
                return false;

            JsonObject r = rows.get(i + tgRScroll);
            String id = str(r, "item", "");
            int[] bt = tgRightButton(i);

            if (mouseX >= bt[0] && mouseX < bt[0] + bt[2] && mouseY >= bt[1] && mouseY < bt[1] + bt[3]) {
                if (tgPermitted() && !waiting) {
                    if (tgSuggest) {
                        if (!flag(r, "inTarget"))
                            tgAddOne(id);
                    }
                    else
                        tgRemoveOne(id);
                }

                return true;
            }

            if (tgSuggest && !flag(r, "inTarget"))
                tgToggleChecked(id);

            return true;
        }

        return false;
    }

    // ---- broken recipes ----


    private static final int BROKEN_ROW = 20;

    private void requestBroken() {
        if (!serverHasIt())
            return;

        brokenWaiting = true;
        JsonObject body = new JsonObject();
        body.addProperty("query", bQuery.trim());
        PacketDistributor.sendToServer(new DataWorkbenchNetwork.Request(DataWorkbenchNetwork.BROKEN_LIST, ItemStack.EMPTY, body.toString()));
    }

    private void requestBrokenDetail(String id) {
        if (!serverHasIt())
            return;

        JsonObject body = new JsonObject();
        body.addProperty("id", id);
        PacketDistributor.sendToServer(new DataWorkbenchNetwork.Request(DataWorkbenchNetwork.BROKEN_DETAIL, ItemStack.EMPTY, body.toString()));
    }

    private JsonArray bTargets() {
        return broken != null && broken.has("targets") ? broken.getAsJsonArray("targets") : new JsonArray();
    }

    private JsonObject bCurrentTarget() {
        JsonArray t = bTargets();

        if (t.isEmpty())
            return null;

        if (bTarget < 0) {
            String def = pickedTarget != null ? pickedTarget : str(broken, "defaultTarget", "kubejs");
            bTarget = 0;

            for (int i = 0; i < t.size(); i++)
                if (str(t.get(i).getAsJsonObject(), "id", "").equals(def))
                    bTarget = i;
        }

        return t.get(Math.min(bTarget, t.size() - 1)).getAsJsonObject();
    }

    private boolean bPermitted() {
        return broken != null && broken.has("permitted") && broken.get("permitted").getAsBoolean();
    }

    /** Rows matching every word of the search in id, pack or error. */
    private List<JsonObject> brokenRows() {
        List<JsonObject> out = new ArrayList<>();

        if (broken == null || !broken.has("rows"))
            return out;

        String[] words = bQuery.toLowerCase(Locale.ROOT).trim().split("\\s+");

        for (JsonElement e : broken.getAsJsonArray("rows")) {
            JsonObject r = e.getAsJsonObject();
            String hay = (str(r, "id", "") + " " + str(r, "source", "") + " " + str(r, "error", "")).toLowerCase(Locale.ROOT);
            boolean all = true;

            for (String w : words)
                if (!w.isEmpty() && !hay.contains(w))
                    all = false;

            if (all)
                out.add(r);
        }

        return out;
    }

    private int brokenFixable(List<JsonObject> rows) {
        // The server's count covers rows past the list cap, once it has answered for this search.
        if (broken != null && broken.has("fixable") && str(broken, "query", "").equals(bQuery.trim()))
            return broken.get("fixable").getAsInt();

        int n = 0;

        for (JsonObject r : rows)
            if (!str(r, "fix", "").isEmpty())
                n++;

        return n;
    }

    private boolean bArmed() {
        return System.currentTimeMillis() < bArmedUntil;
    }

    private void initBroken() {
        int y = contentTop;
        int refW = 54;
        int searchW = pw - refW - 2;

        EditBox search = new KitEditBox(WorkbenchLook::theme, font, px, y, searchW, 18, Component.literal("Search"));
        search.setMaxLength(100);
        SearchWords.paged(search, "broken", () -> names(rows(broken), "id", "source", "error"));
        search.setValue(bQuery);
        search.setHint(Component.literal("filter by id, pack or error").withStyle(ChatFormatting.DARK_GRAY));
        search.setResponder(v -> {
            if (!v.equals(bQuery))
                bQueryTicks = 8;

            bQuery = v;
            bScroll = 0;
            bArmedUntil = 0;
        });
        addRenderableWidget(search);
        int x = px + searchW + 2;

        Button refresh = Button.builder(Component.literal(fit("Refresh", refW - 6)), b -> requestBroken()).bounds(x, y, refW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Scan again (after a /reload or a pack change)")))
                .build();
        refresh.active = !brokenWaiting && !waiting;
        addRenderableWidget(refresh);

        bListTop = y + 24;
        // List on top, the selected recipe's error and fixes below it.
        int listRows = Math.max(3, (contentBottom - bListTop - 10) / BROKEN_ROW / 3);
        bListBottom = bSelected.isEmpty() ? contentBottom - 12 : bListTop + listRows * BROKEN_ROW;

        // Unified bottom bar: Output target, Fix all (N).
        int right = px + pw, ax = right;
        int fixW = 88;
        int n = brokenFixable(brokenRows());
        ax -= fixW;
        Button fixAll = WorkbenchLook.primary(Button.builder(Component.literal(fit((bArmed() ? "Confirm (" : "Fix all (") + n + ")", fixW - 6)), b -> brokenFixAllClicked())
                .bounds(ax, actionBarY, fixW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(!bPermitted()
                        ? "Needs op (permission level from the server config)"
                        : "Apply the suggested fix of every recipe in the list that has one (repairs and missing-mod guards, never Disable). "
                                + "Click twice to confirm.")))
                .build());
        fixAll.active = bPermitted() && n > 0 && !waiting && !brokenWaiting;
        addRenderableWidget(fixAll);
        bFixAll = fixAll;
        bFixW = fixW;

        JsonObject t = bCurrentTarget();
        int outW = Math.min(72, Math.max(52, font.width(t == null ? "-" : str(t, "label", "?")) + 10));
        ax -= outW + 2;
        Button out = Button.builder(Component.literal(fit(t == null ? "-" : str(t, "label", "?"), outW - 6)), b -> {
                    bTarget = (bTarget + 1) % Math.max(1, bTargets().size());
                    JsonObject nt = bCurrentTarget();
                    pickedTarget = nt == null ? null : str(nt, "id", null);
                    rebuildWidgets();
                }).bounds(ax, actionBarY, outW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(t == null ? ""
                        : "Fixes are written to " + str(t, "label", "") + ": " + str(t, "hint", "")
                                + ". A fix is a recipe file at the same id, which replaces the broken one. Click to change.")))
                .build();
        out.active = bTargets().size() > 1;
        addRenderableWidget(out);
        bottomRightW = right - ax + 4;
    }

    private void brokenFixAllClicked() {
        if (!bArmed()) {
            bArmedUntil = System.currentTimeMillis() + 4000;
            setStatus("Click Confirm to fix " + brokenFixable(brokenRows()) + " recipe(s).", true);
            rebuildWidgets();
            return;
        }

        bArmedUntil = 0;
        JsonObject body = new JsonObject();

        // The server applies the same search, so this also reaches rows past the list cap.
        body.addProperty("all", true);
        sendBrokenFix(body);
    }

    private void brokenFixOne(String id, String kind) {
        JsonObject body = new JsonObject();
        body.addProperty("id", id);
        body.addProperty("fix", kind);
        sendBrokenFix(body);
    }

    private void sendBrokenFix(JsonObject body) {
        if (!serverHasIt())
            return;

        JsonObject t = bCurrentTarget();

        if (t == null)
            return;

        body.addProperty("target", str(t, "id", ""));
        body.addProperty("query", bQuery.trim());
        String json = withReload(body).toString();

        if (json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_RECIPE_BYTES) {
            setStatus("Too many recipes for one request; narrow the search or clear it to fix all.", false);
            return;
        }

        waiting = true;
        setStatus(autoReload ? "Writing fixes and reloading..." : "Writing fixes...", true);
        PacketDistributor.sendToServer(new DataWorkbenchNetwork.Request(DataWorkbenchNetwork.BROKEN_FIX, ItemStack.EMPTY, json));
        rebuildWidgets();
    }

    private void selectBroken(String id) {
        boolean wasEmpty = bSelected.isEmpty();
        bSelected = id.equals(bSelected) ? "" : id;
        bDetail = null;

        if (!bSelected.isEmpty())
            requestBrokenDetail(bSelected);

        if (wasEmpty != bSelected.isEmpty())
            rebuildWidgets();
    }

    /** Broken rows under one header per recipe namespace (the mod the recipe belongs to). */
    private List<Entry> brokenEntries() {
        return group("b:", brokenRows(), r -> DataWorkbenchNames.namespace(str(r, "id", "")),
                ns -> DataWorkbenchNames.mod(ns) + (DataWorkbenchNames.loaded(ns) ? "" : "  (not installed)"),
                r -> !str(r, "fix", "").isEmpty());
    }

    private List<Placed> brokenPlaced() {
        return place(brokenEntries(), bScroll, bListTop, bListBottom, BROKEN_ROW);
    }

    /** The Fix box of a row placed at {@code y}: {x, y, w, h}. */
    private int[] brokenFixBox(int y) {
        int w = 26, h = 14;
        return new int[]{lx + lw - w - 2, y + 3, w, h};
    }

    private Tip brokenTip(JsonObject r) {
        String id = str(r, "id", "?");
        String fix = str(r, "fix", "");
        Tip t = new Tip().title(DataWorkbenchNames.recipeName(id), 0xFFFFFF)
                .field("Recipe", DataWorkbenchNames.recipeType(str(r, "type", "")))
                .field("Folder", DataWorkbenchNames.recipeFolder(id))
                .field("From", DataWorkbenchNames.source(str(r, "source", "")))
                .gap()
                .note(DataWorkbenchNames.problem(str(r, "error", "")), 0xFF9A9A)
                .gap();

        if (fix.isEmpty())
            t.note(DataWorkbenchNames.fixHelp(""), 0xB0B0B0);
        else
            t.field("Suggested fix", DataWorkbenchNames.fixName(fix)).note(DataWorkbenchNames.fixHelp(fix), 0xB0B0B0);

        return t.gap().note("Click for the full error and every fix.", 0x8FB8E8).id(id);
    }

    /** Fix buttons of the detail pane, as laid out by the last render: {x, y, w, h} per fix, in detail order. */
    private final List<int[]> bFixBoxes = new ArrayList<>();

    private void renderBroken(GuiGraphics g, int mouseX, int mouseY) {
        List<JsonObject> rows = brokenRows();

        if (bFixAll != null) {
            int n = brokenFixable(rows);
            bFixAll.setMessage(Component.literal(fit((bArmed() ? "Confirm (" : "Fix all (") + n + ")", bFixW - 6)));
            bFixAll.active = bPermitted() && n > 0 && !waiting && !brokenWaiting;
        }

        WorkbenchLook.inset(g, lx - 2, bListTop - 2, lx + lw + 2, bListBottom + 2);
        List<Entry> entries = brokenEntries();
        bScroll = Math.max(0, Math.min(bScroll, maxScroll(entries, bListBottom - bListTop, BROKEN_ROW)));
        Tip hover = null;
        boolean permitted = bPermitted() && !waiting;

        if (broken == null)
            WorkbenchUi.text(g, font, brokenWaiting ? "Decoding every recipe file..." : "Nothing scanned yet.", lx + 2, bListTop + 2, 0xA0A0A0);
        else if (rows.isEmpty())
            WorkbenchUi.text(g, font, broken.getAsJsonArray("rows").isEmpty() ? "No broken recipes: every recipe file loads (or is switched off on purpose)."
                    : "No match. Clear the search.", lx + 2, bListTop + 2, 0xA0E0A0);

        int stripe = 0;

        for (Placed p : place(entries, bScroll, bListTop, bListBottom, BROKEN_ROW)) {
            int y = p.y;

            if (p.entry.header()) {
                stripe = 0;
                int n = p.entry.count, fixable = p.entry.extra;
                drawHeader(g, p, lx, lw, n + " broken" + (fixable > 0 ? " · " + fixable + " fixable" : ""), mouseX, mouseY, "b:");

                if (mouseX >= lx && mouseX < lx + lw && mouseY >= y && mouseY < y + p.h)
                    hover = new Tip().title(p.entry.title.trim(), 0xFFFFFF)
                            .note(n + " recipe file(s) that do not load, " + fixable + " with a suggested fix.", 0xC0C0C0)
                            .note(folded.contains("b:" + p.entry.key) ? "Click to show them." : "Click to fold.", 0x8FB8E8);

                continue;
            }

            JsonObject r = p.entry.row;
            String id = str(r, "id", "?");
            int[] bt = brokenFixBox(y);
            boolean selected = id.equals(bSelected);
            boolean rowHover = mouseX >= lx && mouseX < lx + lw && mouseY >= y && mouseY < y + p.h;

            if (stripe++ % 2 == 1)
                WorkbenchUi.fill(g, lx - 1, y, lx + lw + 1, y + p.h, 0x14FFFFFF);

            if (selected)
                WorkbenchUi.fill(g, lx - 1, y, lx + lw + 1, y + p.h, 0x50608060);
            else if (rowHover)
                WorkbenchUi.fill(g, lx - 1, y, lx + lw + 1, y + p.h, 0x30FFFFFF);

            icon(g, str(r, "icon", ""), lx + 1, y + 2);
            String fix = str(r, "fix", "");
            int right = fix.isEmpty() ? lx + lw - 2 : bt[0] - 3;
            int tagX = fix.isEmpty() ? right : tag(g, DataWorkbenchNames.fixName(fix), right, y + 1, DataWorkbenchNames.fixColor(fix));
            int tx = lx + 21;
            String name = fit(DataWorkbenchNames.recipeName(id), tagX - 4 - tx);
            WorkbenchUi.text(g, font, name, tx, y + 1, 0xFFFFFF);
            int typeX = tx + font.width(name) + 6;

            if (typeX < tagX - 20)
                WorkbenchUi.text(g, font, fit(DataWorkbenchNames.recipeType(str(r, "type", "")), tagX - 4 - typeX), typeX, y + 1, 0x8A93A0);

            WorkbenchUi.text(g, font, fit(DataWorkbenchNames.problem(str(r, "error", "")), tagX - 4 - tx), tx, y + 10, 0xE89090);

            if (!fix.isEmpty())
                hover = drawRowButton(g, bt[0], bt[1], bt[2], bt[3], "Fix", permitted, mouseX, mouseY,
                        permitted ? new Tip().title(DataWorkbenchNames.fixName(fix) + ": " + DataWorkbenchNames.recipeName(id), DataWorkbenchNames.fixColor(fix))
                                .note(DataWorkbenchNames.fixHelp(fix), 0xC0C0C0)
                                .note(autoReload ? "Writes the fix and reloads." : "Writes the fix; reload to apply it.", 0x8FB8E8)
                                : new Tip().title("Needs op", 0xFF8080), hover);

            if (rowHover && hover == null && mouseX < bt[0])
                hover = brokenTip(r);
        }

        int total = broken == null || !broken.has("total") ? 0 : broken.get("total").getAsInt();
        int fixable = broken == null || !broken.has("fixable") ? 0 : broken.get("fixable").getAsInt();
        String foot = broken == null ? "" : total + " broken recipes · " + fixable + " with a suggested fix"
                + (rows.size() < total ? " · " + rows.size() + " shown" : "");

        if (bSelected.isEmpty())
            WorkbenchUi.text(g, font, fit(foot, lw - 4), lx + 1, contentBottom - 8, 0x808080);
        else {
            WorkbenchUi.text(g, font, fit(foot, lw - 4), lx + 1, bListBottom + 4, 0x808080);
            hover = renderBrokenDetail(g, mouseX, mouseY, bListBottom + 16, hover);
        }

        if (hover != null)
            drawTip(g, hover, mouseX, mouseY);
    }

    /** Problem, full error (wrapped, scrolls) and one row per fix; hovering a fix shows the JSON it would write. */
    private Tip renderBrokenDetail(GuiGraphics g, int mouseX, int mouseY, int y0, Tip hover) {
        bFixBoxes.clear();
        WorkbenchLook.inset(g, lx - 2, y0 - 2, lx + lw + 2, contentBottom + 2);

        if (bDetail == null) {
            WorkbenchUi.text(g, font, "Loading " + DataWorkbenchNames.recipeName(bSelected) + "...", lx + 2, y0 + 2, 0xA0A0A0);
            return hover;
        }

        if (bDetail.has("gone")) {
            WorkbenchUi.text(g, font, fit(DataWorkbenchNames.recipeName(bSelected) + " loads now (fixed, or the files changed).", lw - 4), lx + 2, y0 + 2, 0xA0E0A0);
            return hover;
        }

        JsonArray fixes = bDetail.has("fixes") ? bDetail.getAsJsonArray("fixes") : new JsonArray();
        int fixH = 16;
        int fixesTop = contentBottom - fixes.size() * (fixH + 2);
        boolean permitted = bPermitted() && !waiting;

        icon(g, str(bDetail, "icon", ""), lx + 1, y0);
        String title = fit(DataWorkbenchNames.recipeName(bSelected), lw / 2);
        WorkbenchUi.text(g, font, title, lx + 21, y0 + 1, 0xFFFFFF);
        int sx = lx + 21 + font.width(title) + 6;
        WorkbenchUi.text(g, font, fit(DataWorkbenchNames.recipeType(str(bDetail, "type", "")) + " · " + DataWorkbenchNames.source(str(bDetail, "source", "")),
                lx + lw - 2 - sx), sx, y0 + 1, 0x8A93A0);
        WorkbenchUi.text(g, font, fit(bSelected, lw - 24), lx + 21, y0 + 10, 0x6E7480);

        if (mouseY >= y0 && mouseY < y0 + 18 && mouseX >= lx && mouseX < lx + lw)
            hover = new Tip().title(DataWorkbenchNames.recipeName(bSelected), 0xFFFFFF)
                    .field("Recipe", DataWorkbenchNames.recipeType(str(bDetail, "type", "")))
                    .field("Folder", DataWorkbenchNames.recipeFolder(bSelected))
                    .field("From", DataWorkbenchNames.source(str(bDetail, "source", "")))
                    .id(bSelected);

        int py = y0 + 22;
        // The list row's error is the short, already-picked cause; the detail's is DFU's whole "either" chain.
        String shortError = brokenRows().stream().filter(r -> bSelected.equals(str(r, "id", ""))).map(r -> str(r, "error", ""))
                .findFirst().orElse(str(bDetail, "error", ""));
        List<FormattedCharSequence> prob = font.split(Component.literal(DataWorkbenchNames.problem(shortError)), lw - 6);

        for (int i = 0; i < Math.min(2, prob.size()); i++)
            WorkbenchUi.text(g, font, prob.get(i), lx + 2, py + i * 10, 0xFF9A9A);

        List<FormattedCharSequence> err = font.split(Component.literal(str(bDetail, "error", "")), lw - 6);
        int errTop = py + Math.min(2, prob.size()) * 10 + 4;
        // The raw error only gets the room left above the fixes (none on a small window; the hover still has it).
        int errLines = Math.max(0, (fixesTop - 4 - errTop) / 10);
        bDetailScroll = Math.max(0, Math.min(bDetailScroll, err.size() - errLines));

        for (int i = 0; i < errLines && i + bDetailScroll < err.size(); i++)
            WorkbenchUi.text(g, font, err.get(i + bDetailScroll), lx + 2, errTop + i * 10, 0x8A8F98);

        if (mouseY >= errTop && mouseY < fixesTop && mouseX >= lx && mouseX < lx + lw && bDetail.has("file"))
            hover = new Tip().title("The file now", 0xFFFFFF).id(str(bDetail, "file", ""));

        for (int i = 0; i < fixes.size(); i++) {
            JsonObject f = fixes.get(i).getAsJsonObject();
            int y = fixesTop + i * (fixH + 2);
            int bw = 44;
            int[] box = {lx + lw - bw - 2, y, bw, fixH};
            bFixBoxes.add(box);
            String kind = str(f, "kind", "");
            int tx = tag(g, DataWorkbenchNames.fixName(kind), lx + 2 + font.width("Mod check") + 6, y + 2, DataWorkbenchNames.fixColor(kind));
            int labelX = lx + 2 + font.width("Mod check") + 10;
            WorkbenchUi.text(g, font, fit(str(f, "label", ""), box[0] - 6 - labelX), labelX, y + 4, kind.equals("disable") ? 0xC8C8C8 : 0xFFFFFF);
            boolean overLabel = mouseY >= y && mouseY < y + fixH && mouseX >= tx && mouseX < box[0];
            Tip writes = new Tip().title(str(f, "label", ""), DataWorkbenchNames.fixColor(kind)).note(DataWorkbenchNames.fixHelp(kind), 0xC0C0C0).gap()
                    .note("Writes:", 0x9AA3B0).id(str(f, "json", ""));
            hover = drawRowButton(g, box[0], box[1], box[2], box[3], "Apply", permitted, mouseX, mouseY,
                    permitted ? writes.note(autoReload ? "Click to write it and reload." : "Click to write it (reload to apply).", 0x8FB8E8)
                            : new Tip().title("Needs op", 0xFF8080), hover);

            if (overLabel)
                hover = writes;
        }

        return hover;
    }

    private boolean clickBroken(double mouseX, double mouseY) {
        if (mouseX < lx || mouseX >= lx + lw)
            return false;

        if (!bSelected.isEmpty() && bDetail != null && bDetail.has("fixes")) {
            JsonArray fixes = bDetail.getAsJsonArray("fixes");

            for (int i = 0; i < bFixBoxes.size() && i < fixes.size(); i++) {
                int[] b = bFixBoxes.get(i);

                if (mouseX >= b[0] && mouseX < b[0] + b[2] && mouseY >= b[1] && mouseY < b[1] + b[3]) {
                    if (bPermitted() && !waiting)
                        brokenFixOne(bSelected, str(fixes.get(i).getAsJsonObject(), "kind", ""));
                    return true;
                }
            }
        }

        if (mouseY < bListTop || mouseY >= bListBottom)
            return false;

        for (Placed p : brokenPlaced()) {
            if (mouseY < p.y || mouseY >= p.y + p.h)
                continue;

            if (p.entry.header()) {
                if (!folded.remove("b:" + p.entry.key))
                    folded.add("b:" + p.entry.key);
                return true;
            }

            JsonObject r = p.entry.row;
            String id = str(r, "id", "");
            int[] bt = brokenFixBox(p.y);

            if (!str(r, "fix", "").isEmpty() && mouseX >= bt[0] && mouseX < bt[0] + bt[2] && mouseY >= bt[1] && mouseY < bt[1] + bt[3]) {
                if (bPermitted() && !waiting)
                    brokenFixOne(id, "best");
                return true;
            }

            selectBroken(id);
            return true;
        }

        return false;
    }

    // ---- rendering ----

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (devMouseX >= 0) {
            // Dev checks only: a real cursor cannot be moved over an unfocused window.
            mouseX = devMouseX;
            mouseY = devMouseY;
        }

        WorkbenchLook.skinning(true);
        WorkbenchUi.flat = WorkbenchLook.current() == WorkbenchLook.VANILLA;

        try {
            super.render(g, mouseX, mouseY, partialTick);
            WorkbenchLook.skinning(false);
            renderPage(g, mouseX, mouseY);
        }
        finally {
            WorkbenchLook.skinning(false);
            WorkbenchUi.flat = false;
        }
    }

    private void renderPage(GuiGraphics g, int mouseX, int mouseY) {
        // Top bar chrome: brand above sidebar, page title + picked item (or subtitle), and global controls divider.
        WorkbenchUi.text(g, font, fit("WORKBENCH", railW - 4), margin + 3, top + 5, WorkbenchUi.panelMuted(), false);

        if (gridW > 0)
            WorkbenchUi.text(g, font, fit("ITEMS", gridW - 4), gridX + 2, top + 5, WorkbenchUi.panelMuted(), false);

        String pTitle = pageTitle();
        WorkbenchUi.text(g, font, pTitle, px, top + 5, WorkbenchUi.panelTitle(), false);

        if (headerIconX >= 0) {
            WorkbenchLook.inset(g, headerIconX, top, headerIconX + 18, top + 18);

            if (!stack.isEmpty())
                g.renderItem(stack, headerIconX + 1, top + 1);
        }

        String sub = pageSubtitle();
        int subX = px + font.width(pTitle) + 6;
        int subW = (headerIconX >= 0 ? headerIconX : globalLeft - 10) - subX;

        if (headerSub && !sub.isEmpty() && subW > 30)
            WorkbenchUi.text(g, font, fit("·  " + sub, subW), subX, top + 5, WorkbenchUi.panelMuted(), false);

        if (globalLeft > px)
            WorkbenchLook.verticalDivider(g, globalLeft - 3, top + 1, 16);

        WorkbenchLook.divider(g, margin, contentTop - 4, width - margin * 2);
        WorkbenchLook.divider(g, px, actionBarY - 4, pw);

        if (reloadButton != null) {
            reloadButton.setMessage(unreloaded ? Component.literal("Reload*").withStyle(ChatFormatting.GOLD) : Component.literal("Reload"));
            reloadButton.active = !waiting;
        }

        if (gridW == 0 && gridOpen) {
            // the grid widget draws itself
        }
        else if (panel() != null)
            panel().render(g, mouseX, mouseY);
        else if (tab == TAB_INSPECT)
            renderInspect(g, mouseX, mouseY);
        else if (tab == TAB_CROP)
            renderCrop(g, mouseX, mouseY);
        else if (tab == TAB_MISSING)
            renderMissing(g, mouseX, mouseY);
        else if (tab == TAB_BROKEN)
            renderBroken(g, mouseX, mouseY);
        else if (tab == TAB_MARKET)
            renderMarket(g, mouseX, mouseY);
        else if (tab == TAB_TAGS)
            renderTags(g, mouseX, mouseY);
        else
            renderRecipes(g, mouseX, mouseY);

        int statusW = Math.max(48, pw - bottomRightW - 6);
        String line = waiting ? "Working..." : status;

        if (!line.isEmpty()) {
            List<FormattedCharSequence> lines = font.split(Component.literal(line), statusW);
            int sy = lines.size() == 1 ? actionBarY + 5 : actionBarY;

            for (int i = 0; i < Math.min(2, lines.size()); i++)
                WorkbenchUi.text(g, font, lines.get(i), px, sy + i * 9,
                        WorkbenchUi.statusColor(line, statusOk), false);

            if (lines.size() > 2 && mouseX >= px && mouseX < px + statusW && mouseY >= actionBarY && mouseY < actionBarY + BAR)
                drawTip(g, Tip.of(line), mouseX, mouseY);
        }

        if (headerIconX >= 0 && !stack.isEmpty() && FoxKit.POPOVERS.open(this) == null
                && mouseX >= headerIconX && mouseX < headerIconX + 18 && mouseY >= top && mouseY < top + 18)
            drawTip(g, new Tip().title(stack.getHoverName().getString(), 0xFFFFFF).id(stackId()), mouseX, mouseY);

        if (grid != null && FoxKit.POPOVERS.open(this) == null)
            grid.renderHover(g, mouseX, mouseY);

        if (context != null && FoxKit.POPOVERS.open(this) == null)
            context.renderHover(g, mouseX, mouseY);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        WorkbenchLook.frame(g, width, height);

        var theme = WorkbenchLook.current() == WorkbenchLook.VANILLA ? WorkbenchLook.theme() : null;

        for (var head : navHeads) {
            String name = head.getKey();
            int y = head.getValue();

            if (name.isEmpty()) {
                WorkbenchLook.divider(g, margin, y, railW);
                continue;
            }

            int side = (railW - font.width(name)) / 2;
            WorkbenchLook.divider(g, margin, y, side - 4);
            WorkbenchLook.divider(g, margin + railW - side + 4, y, side - 4);
            g.drawString(font, name, margin + side, y - 3, theme != null ? theme.accentBlue : 0xFF9EA6BC, false);
        }

        WorkbenchLook.verticalDivider(g, margin + railW + 3, contentTop - 4, height - 6 - (contentTop - 4));

        if (!(gridW == 0 && gridOpen) && panel() != null)
            panel().renderBackground(g);
    }

    private void renderInspect(GuiGraphics g, int mouseX, int mouseY) {
        inspectLeftW = Math.max(140, (pw - 6) * 46 / 100);
        int irx = px + inspectLeftW + 6, irw = pw - inspectLeftW - 6;

        // Left well: status summary (Botany Pots, Market) + Item/Block tags.
        WorkbenchLook.inset(g, px, contentTop, px + inspectLeftW, contentBottom + 2);
        // Right well: Recipes making & using this item.
        WorkbenchLook.inset(g, irx, contentTop, irx + irw, contentBottom + 2);

        if (data == null) {
            WorkbenchUi.text(g, font, waiting ? "Loading..." : "Nothing inspected yet.", px + 5, contentTop + 5, WorkbenchUi.MUTED, false);
            return;
        }

        if (!data.has("item"))
            return;

        int lx = px + 5, lw = inspectLeftW - 10, ly = contentTop + 4;
        boolean overLeft = mouseX >= px && mouseX < px + inspectLeftW, overRight = mouseX >= irx && mouseX < irx + irw;
        Tip hover = null;
        JsonObject b = botany();

        if (b != null) {
            JsonArray crops = crops();
            boolean hasCrop = !b.has("error") && !crops.isEmpty();
            int pillLeft = tag(g, b.has("error") ? "Error" : hasCrop ? "Grows" : "No crop",
                    px + inspectLeftW - 4, ly - 1, b.has("error") ? 0xFF8080 : hasCrop ? 0x80E080 : 0xFF8080);
            WorkbenchUi.text(g, font, fit("Botany Pots", pillLeft - lx - 2), lx, ly + 1, WorkbenchUi.TITLE, false);
            ly += 13;

            if (b.has("error")) {
                WorkbenchUi.text(g, font, fit(str(b, "error", ""), lw), lx + 2, ly, WorkbenchUi.ERROR, false);
                ly += 10;
            }
            else if (crops.isEmpty()) {
                WorkbenchUi.text(g, font, fit("Open Pot crop to add one.", lw), lx + 2, ly, WorkbenchUi.MUTED, false);
                ly += 10;
            }
            else {
                JsonObject c0 = crops.get(0).getAsJsonObject();
                WorkbenchUi.text(g, font, fit(DataWorkbenchNames.recipeName(str(c0, "id", "?")) + fileNote(c0), lw), lx + 2, ly, 0xD0D0D0, false);
                ly += 10;

                if (crops.size() > 1) {
                    WorkbenchUi.text(g, font, fit(crops.size() + " crops match this item", lw), lx + 2, ly, WorkbenchUi.WARN, false);
                    ly += 10;
                }
            }

            JsonArray soils = b.has("soils") ? b.getAsJsonArray("soils") : new JsonArray();
            WorkbenchUi.text(g, font, fit(soils.isEmpty() ? "Soil: no" : "Soil: " + join(soils), lw), lx + 2, ly, WorkbenchUi.MUTED, false);
            ly += 12;

            // The rows show names and are cut; everything about the crops is in the tooltip.
            if (overLeft && mouseY >= contentTop && mouseY < ly) {
                hover = new Tip().title("Botany Pots", 0xFFD080);

                if (b.has("error"))
                    hover.note(str(b, "error", ""), WorkbenchUi.ERROR);
                else if (crops.isEmpty())
                    hover.note("Crop: none - this item does not grow in a pot. Open the Pot crop page to add one.", 0xFF8080);

                for (JsonElement c : crops)
                    hover.note("Crop: " + str(c.getAsJsonObject(), "id", "?") + "  (" + str(c.getAsJsonObject(), "type", "?") + ")" + fileNote(c.getAsJsonObject()), 0xA0E0A0);

                if (crops.size() > 1)
                    hover.note(crops.size() + " crops match this item; the pot uses only one of them.", 0xFFC060);

                hover.note(soils.isEmpty() ? "Soil: no" : "Soil: " + join(soils), 0xD0D0D0);
            }
        }
        else {
            WorkbenchUi.text(g, font, fit("Botany Pots: not installed", lw), lx, ly + 1, WorkbenchUi.MUTED, false);
            ly += 13;
        }

        JsonObject mk = marketInfo();

        if (mk != null) {
            boolean sold = mk.has("sold") && mk.get("sold").getAsBoolean();
            int pillLeft = tag(g, sold ? "Sold" : "Not sold", px + inspectLeftW - 4, ly - 1, sold ? 0x80E080 : 0xFFC060);
            WorkbenchUi.text(g, font, fit("Market", pillLeft - lx - 2), lx, ly + 1, WorkbenchUi.TITLE, false);
            ly += 13;
            String mSub = sold ? (mk.has("recipe") ? str(mk, "recipe", "") : "In market")
                    : "Category: " + catName(str(mk, "category", ""));
            WorkbenchUi.text(g, font, fit(mSub, lw), lx + 2, ly, WorkbenchUi.MUTED, false);
            ly += 12;

            if (overLeft && mouseY >= ly - 25 && mouseY < ly)
                hover = new Tip().title("Farming for Blockheads market", 0xFFD080).note(sold ? "Sold" + (mk.has("recipe") ? " by " + str(mk, "recipe", "") : "")
                        : "Not sold: Add to market (bottom right) puts it in the " + catName(str(mk, "category", "")) + " category.", sold ? 0xA0E0A0 : 0xFFC060);
        }

        WorkbenchLook.divider(g, lx, ly, lw);
        ly += 5;

        // Scrollable tags in the lower half of the left well.
        List<Line> tagLines = new ArrayList<>();
        section(tagLines, "Item tags", data.getAsJsonArray("tags"), -1);

        if (data.has("blockTags")) {
            tagLines.add(new Line("Block: " + str(data, "block", "?"), WorkbenchUi.TITLE, 0));
            section(tagLines, "Block tags", data.getAsJsonArray("blockTags"), -1);
        }

        int lineH = 10;
        int lVis = Math.max(1, (contentBottom - 2 - ly) / lineH);
        scroll = Math.max(0, Math.min(scroll, tagLines.size() - lVis));

        for (int i = 0; i < lVis && i + scroll < tagLines.size(); i++) {
            Line l = tagLines.get(i + scroll);
            WorkbenchUi.text(g, font, fit(l.text, lw - l.indent), lx + l.indent, ly + i * lineH, l.color, false);

            if (overLeft && mouseY >= ly + i * lineH && mouseY < ly + (i + 1) * lineH && font.width(l.text) > lw - l.indent)
                hover = Tip.of(l.text);
        }

        if (tagLines.size() > lVis)
            WorkbenchUi.text(g, font, (scroll + 1) + "-" + Math.min(tagLines.size(), scroll + lVis) + "/" + tagLines.size(),
                    px + inspectLeftW - 44, contentBottom - 8, 0xFF9EA6BC, false);

        // Right well: recipes making & using this item.
        List<Line> recLines = new ArrayList<>();
        List<Tip> recTips = new ArrayList<>();
        recipeSection(recLines, recTips, "Recipes making it", "recipesMaking");
        recipeSection(recLines, recTips, "Recipes using it", "recipesUsing");
        int rx0 = irx + 5, rw0 = irw - 10, ry0 = contentTop + 4;
        int rVis = Math.max(1, (contentBottom - 2 - ry0) / lineH);
        inspectScrollR = Math.max(0, Math.min(inspectScrollR, recLines.size() - rVis));

        for (int i = 0; i < rVis && i + inspectScrollR < recLines.size(); i++) {
            Line l = recLines.get(i + inspectScrollR);
            WorkbenchUi.text(g, font, fit(l.text, rw0 - l.indent), rx0 + l.indent, ry0 + i * lineH, l.color, false);

            if (overRight && mouseY >= ry0 + i * lineH && mouseY < ry0 + (i + 1) * lineH)
                hover = recTips.get(i + inspectScrollR);
        }

        if (recLines.size() > rVis)
            WorkbenchUi.text(g, font, (inspectScrollR + 1) + "-" + Math.min(recLines.size(), inspectScrollR + rVis) + "/" + recLines.size(),
                    irx + irw - 44, contentBottom - 8, 0xFF9EA6BC, false);

        if (hover != null)
            drawTip(g, hover, mouseX, mouseY);
    }

    private record Line(String text, int color, int indent) {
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

    /** One line per recipe; {@code tips} gets the full ids, line for line. */
    private void recipeSection(List<Line> out, List<Tip> tips, String title, String key) {
        JsonArray arr = data.has(key) ? data.getAsJsonArray(key) : new JsonArray();
        int total = data.has(key + "Count") ? data.get(key + "Count").getAsInt() : arr.size();
        out.add(new Line(title + " (" + total + (total > arr.size() ? ", first " + arr.size() + " shown" : "") + ")", 0xFFD080, 0));
        tips.add(null);

        for (JsonElement e : arr) {
            JsonObject o = e.getAsJsonObject();
            String id = str(o, "id", "?");
            String type = DataWorkbenchNames.recipeType(str(o, "type", ""));
            out.add(new Line(DataWorkbenchNames.recipeName(id) + "  ·  " + type, 0xD0D0D0, 6));
            tips.add(new Tip().title(DataWorkbenchNames.recipeName(id), 0xFFFFFF).field("Type", str(o, "type", "")).gap().id(id));
        }
    }

    private void renderCrop(GuiGraphics g, int mouseX, int mouseY) {
        JsonObject b = botany();

        if (data == null) {
            WorkbenchUi.text(g, font, waiting ? "Loading..." : "Nothing inspected yet.", px, contentTop, WorkbenchUi.panelMuted(), false);
            return;
        }

        if (b == null || base == null) {
            WorkbenchUi.text(g, font, "Botany Pots is not installed on the server.", px, contentTop, WorkbenchUi.panelError(), false);
            return;
        }

        // Left column: structured crop form.
        int x = px, y = contentTop + 14 + 5, lab = 42, w = leftW;
        WorkbenchUi.text(g, font, "Crop settings", x, contentTop + 2, WorkbenchUi.panelTitle(), false);
        int labelCol = WorkbenchUi.panelText();
        WorkbenchUi.text(g, font, "Block", x, y, labelCol, false);
        y += ROW;
        WorkbenchUi.text(g, font, "Soil", x, y, labelCol, false);
        y += ROW;

        int numAvail = w - lab;
        int lightLabW = font.width("Light") + 6;
        int yieldLabW = font.width("Yield") + 6;
        int boxSum = Math.max(72, numAvail - lightLabW - yieldLabW - 4);
        int growW = Math.max(26, boxSum * 38 / 100);
        int lightW = Math.max(22, boxSum * 28 / 100);
        int gx = x + lab;
        int lx = gx + growW + 2 + lightLabW;
        WorkbenchUi.text(g, font, "Grow s", x, y, labelCol, false);
        WorkbenchUi.text(g, font, "Light", gx + growW + 4, y, labelCol, false);
        WorkbenchUi.text(g, font, "Yield", lx + lightW + 4, y, labelCol, false);
        y += ROW;

        WorkbenchUi.text(g, font, "Drops", x, y, labelCol, false);
        y += ROW;

        if (drops == Drops.LIST) {
            WorkbenchUi.text(g, font, "Item", x, y - 5, WorkbenchUi.panelMuted(), false);
            WorkbenchUi.text(g, font, "Count", x + leftW - 78, y - 5, WorkbenchUi.panelMuted(), false);
            WorkbenchUi.text(g, font, "Chance", x + leftW - 44, y - 5, WorkbenchUi.panelMuted(), false);
        }

        // Right column: recessed status & harvest preview card.
        int crx = px + leftW + 8, crw = pw - leftW - 8;
        WorkbenchLook.inset(g, crx, contentTop, crx + crw, contentBottom + 2);
        int ix = crx + 5, iw = crw - 10, iy = contentTop + 5;
        Tip hover = null;

        JsonArray crops = crops();
        boolean existing = !crops.isEmpty();
        int pillX = tag(g, existing ? "Active crop" : "New crop", crx + crw - 4, iy - 1, existing ? 0x80E080 : 0xFFC060);
        WorkbenchUi.text(g, font, fit(DataWorkbenchNames.recipeName(writeId.isEmpty() ? stackId() : writeId), pillX - ix - 2), ix, iy + 1, 0xFFFFFF, false);
        iy += 14;

        // Under the name everything wraps and scrolls together, so no line is lost on a small window.
        List<CropRow> rows = new ArrayList<>();

        if (crops.size() > 1)
            cropText(rows, crops.size() + " crops match this item", WorkbenchUi.WARN, iw);

        JsonObject t = currentTarget();
        String rel = "", why = existing && !writeId.startsWith("foxstweaks:") ? "Saving overrides the mod's file with the same id; Delete file brings it back."
                : existing ? "" : "No crop yet. Saving adds one.";

        if (!why.isEmpty())
            cropText(rows, why, existing ? WorkbenchUi.MUTED : WorkbenchUi.WARN, iw);

        if (t != null) {
            ResourceLocation rl = ResourceLocation.tryParse(writeId);
            rel = rl == null ? "?" : "data/" + rl.getNamespace() + "/recipe/" + rl.getPath() + ".json";
            cropText(rows, "File: " + rel, WorkbenchUi.ID, iw);
            cropText(rows, "In: " + str(t, "hint", ""), WorkbenchUi.MUTED, iw);

            if (fileInTarget())
                cropText(rows, "A file already exists there.", WorkbenchUi.WARN, iw);
        }

        if (drops == Drops.LIST && hiddenDropRows() > 0)
            cropText(rows, hiddenDropRows() + " more drop row(s) kept but hidden at this GUI scale.", WorkbenchUi.WARN, iw);

        if (!data.has("permitted") || !data.get("permitted").getAsBoolean())
            cropText(rows, "You can look, but saving needs op.", WorkbenchUi.ERROR, iw);

        int head = rows.size();
        rows.add(new CropRow("Harvest preview", WorkbenchUi.TITLE, null, 18));

        if (preview == null)
            cropText(rows, "Press Drops to preview.", WorkbenchUi.MUTED, iw);
        else if (preview.isEmpty())
            cropText(rows, "No drops: switch Drops to Item list.", WorkbenchUi.ERROR, iw);
        else
            for (JsonElement e : preview) {
                JsonObject d = e.getAsJsonObject();

                if (d.has("error"))
                    cropText(rows, "Error: " + str(d, "error", ""), WorkbenchUi.ERROR, iw);
                else
                    rows.add(new CropRow("", 0, d, 18));
            }

        // The last start from which everything to the end fits.
        int room = contentBottom - 1 - iy, last = rows.size();

        for (int h = 0; last > 0 && h + rows.get(last - 1).h <= room; last--)
            h += rows.get(last - 1).h;

        infoScroll = Math.max(0, Math.min(infoScroll, last));

        for (int i = infoScroll; i < rows.size() && iy + rows.get(i).h <= contentBottom - 1; i++) {
            CropRow r = rows.get(i);
            boolean over = mouseX >= crx && mouseX < crx + crw && mouseY >= iy && mouseY < iy + r.h;

            if (i == head) {
                WorkbenchLook.divider(g, ix, iy + 1, iw);
                WorkbenchUi.text(g, font, r.text, ix, iy + 6, r.color, false);
            }
            else if (r.drop != null) {
                String itemId = str(r.drop, "item", "?");
                String qty = String.format(Locale.ROOT, "%.2fx", r.drop.get("avg").getAsDouble());
                int qw = font.width(qty);
                icon(g, itemId, ix, iy + 1);
                WorkbenchUi.text(g, font, fit(DataWorkbenchNames.itemName(itemId), iw - qw - 24), ix + 20, iy + 5, 0xFFFFFF, false);
                WorkbenchUi.text(g, font, qty, ix + iw - qw, iy + 5, WorkbenchUi.GOOD, false);

                if (over)
                    hover = new Tip().title(DataWorkbenchNames.itemName(itemId), 0xFFFFFF).field("Average", qty).id(itemId);
            }
            else
                WorkbenchUi.text(g, font, r.text, ix, iy, r.color, false);

            if (over && hover == null)
                hover = i < head ? new Tip().title(existing ? "Editing existing crop" : "New crop", existing ? 0x80E080 : 0xFFC060)
                        .field("Recipe id", writeId)
                        .field("File", rel)
                        .field("Output", t == null ? "" : str(t, "label", "") + " (" + str(t, "hint", "") + ")")
                        .note(why, WorkbenchUi.MUTED)
                        : preview == null ? null : new Tip().title("Drops of " + (previewFor.isEmpty() ? "the block" : previewFor), 0xFFD080)
                                .note("Average of 20 harvests, no tool.", WorkbenchUi.MUTED);

            iy += r.h;
        }

        if (last > 0) {
            int track = contentBottom - contentTop - 16, bar = Math.max(8, track * (rows.size() - last) / rows.size());
            int at = contentTop + 16 + (track - bar) * infoScroll / last;
            WorkbenchUi.fill(g, crx + crw - 3, at, crx + crw - 1, at + bar, 0xA0FFFFFF);
        }

        if (hover != null)
            drawTip(g, hover, mouseX, mouseY);
    }

    /** One line of the Pot crop page's card, or one drop. */
    private record CropRow(String text, int color, JsonObject drop, int h) {
    }

    private void cropText(List<CropRow> out, String text, int color, int w) {
        for (String line : wrap(text, w))
            out.add(new CropRow(line, color, null, 10));
    }

    /** A list's "nothing here" text, wrapped. */
    private void note(GuiGraphics g, String text, int x, int y, int w, int color) {
        for (String line : wrap(text, w)) {
            WorkbenchUi.text(g, font, line, x, y, color, false);
            y += 10;
        }
    }

    /** Wraps at spaces and, as ids have none, after the signs in them. */
    private List<String> wrap(String text, int w) {
        List<String> out = new ArrayList<>();
        String rest = text;

        while (font.width(rest) > w) {
            int fits = Math.max(1, font.plainSubstrByWidth(rest, w).length()), cut = 0;

            for (int i = 0; i < fits; i++)
                if (" /:_".indexOf(rest.charAt(i)) >= 0)
                    cut = i + 1;

            // A space right after the last word that fits is as good a place.
            if (fits < rest.length() && rest.charAt(fits) == ' ')
                cut = fits;

            int space = rest.lastIndexOf(' ', Math.min(fits, rest.length() - 1));

            // Words first: an id only breaks when it is too long for a line of its own.
            if (space > 0 && font.width(rest.substring(space + 1).split(" ")[0]) <= w)
                cut = space;

            cut = cut == 0 ? fits : cut;
            out.add(rest.substring(0, cut));
            rest = rest.substring(cut).stripLeading();
        }

        out.add(rest);
        return out;
    }


    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (grid != null && grid.isMouseOver(mouseX, mouseY))
            return grid.mouseScrolled(mouseX, mouseY, scrollX, scrollY);

        if (context != null && context.isMouseOver(mouseX, mouseY))
            return context.mouseScrolled(mouseX, mouseY, scrollX, scrollY);

        if (gridW == 0 && gridOpen)
            return false;

        if (panel() != null)
            return panel().mouseScrolled(mouseX, mouseY, scrollY) || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);

        if (tab == TAB_INSPECT) {
            if (mouseX >= px + inspectLeftW + 3)
                inspectScrollR = Math.max(0, inspectScrollR - (int) Math.signum(scrollY) * 3);
            else
                scroll = Math.max(0, scroll - (int) Math.signum(scrollY) * 3);
            return true;
        }

        if (tab == TAB_MISSING) {
            mScroll -= (int) Math.signum(scrollY) * 3;
            mScroll = Math.max(0, mScroll);
            return true;
        }

        if (tab == TAB_MARKET) {
            mkScroll = Math.max(0, mkScroll - (int) Math.signum(scrollY) * 3);
            return true;
        }

        if (tab == TAB_TAGS) {
            if (mouseX < tgRx - 3)
                tgScroll = Math.max(0, tgScroll - (int) Math.signum(scrollY) * 3);
            else
                tgRScroll = Math.max(0, tgRScroll - (int) Math.signum(scrollY) * 3);

            return true;
        }

        if (tab == TAB_BROKEN) {
            if (bSelected.isEmpty() || mouseY < bListBottom + 12)
                bScroll = Math.max(0, bScroll - (int) Math.signum(scrollY) * 3);
            else
                bDetailScroll = Math.max(0, bDetailScroll - (int) Math.signum(scrollY) * 2);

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
        if (gridW == 0 && gridOpen)
            return super.mouseClicked(mouseX, mouseY, button);

        if (panel() != null && panel().mouseClicked(mouseX, mouseY, button))
            return true;

        if (tab == TAB_RECIPES && button == 0 && clickList(mouseX, mouseY))
            return true;

        if (tab == TAB_MISSING && button == 0 && clickMissing(mouseX, mouseY))
            return true;

        if (tab == TAB_MARKET && button == 0 && clickMarket(mouseX, mouseY))
            return true;

        if (tab == TAB_TAGS && button == 0 && clickTags(mouseX, mouseY))
            return true;

        if (tab == TAB_BROKEN && button == 0 && clickBroken(mouseX, mouseY))
            return true;

        return super.mouseClicked(mouseX, mouseY, button);
    }

    // ---- the frame: sidebar, item grid, tab, context ----

    private final int margin = 6;
    private int titleW, railW, gridX, gridW, ctxX, ctxW;
    private static boolean gridOpen;
    private static boolean gridSearchFocus;
    private WorkbenchItemGrid grid;
    private WorkbenchContext context;
    private EditBox gridSearch;

    /** A button's width for its label. */
    private int fitW(String label) {
        return font.width(label) + 10;
    }

    /** The same for one that steps through values, with its mark and caption. */
    private int cycleW(String caption, String label) {
        return font.width(caption + label) + 10 + WorkbenchLook.CYCLE_W;
    }

    /** A button that steps through values: drawn with a mark, and with a muted caption in front of its value. */
    private static <B extends net.minecraft.client.gui.components.AbstractButton> B cycle(B b, String caption) {
        WorkbenchLook.cycle(b, caption);
        return b;
    }

    /**
     * The tool row: the first widget takes what the others leave, null is a gap between groups. Buttons share the width when it is short.
     */
    private void placeTools(net.minecraft.client.gui.components.AbstractWidget first, net.minecraft.client.gui.components.AbstractWidget... rest) {
        row(px, pw, contentTop, first, rest);
    }

    private static void row(int x, int w, int y, net.minecraft.client.gui.components.AbstractWidget first,
            net.minecraft.client.gui.components.AbstractWidget... rest) {
        int sum = 0, gaps = 0;

        for (var b : rest) {
            sum += b == null ? 0 : b.getWidth();
            gaps += b == null ? 4 : 2;
        }

        int min = Math.min(60, w / 4);
        double k = Math.min(1, (w - min - gaps) / (double) Math.max(1, sum));
        int at = x + w;

        for (int i = rest.length - 1; i >= 0; i--) {
            var b = rest[i];

            if (b == null) {
                at -= 4;
                continue;
            }

            b.setWidth((int) (b.getWidth() * k));
            at -= b.getWidth();
            b.setPosition(at, y);
            b.setHeight(BAR);
            at -= 2;
        }

        first.setPosition(x, y);
        first.setWidth(Math.max(20, at - x));
        first.setHeight(BAR);

        // It was filled at another width: show as much of the text as fits now.
        if (first instanceof EditBox box) {
            box.moveCursorToStart(false);
            box.moveCursorToEnd(false);
        }
    }

    private void addTools(net.minecraft.client.gui.components.AbstractWidget first, net.minecraft.client.gui.components.AbstractWidget... rest) {
        placeTools(first, rest);
        addRenderableWidget(first);

        for (var b : rest)
            if (b != null)
                addRenderableWidget(b);
    }

    /** Sidebar, then (when there is room) the item grid, the open tab, and the context column. */
    private void layout() {
        top = 7;
        contentTop = top + 25;
        bodyTop = contentTop + BAR + 3;
        actionBarY = height - 25;
        // Rows end here; the wells around them 2 px lower, clear of the bottom bar's line.
        contentBottom = actionBarY - 8;
        // Wide enough for the longest page name: 82 where there is room to spare, no more than it needs on a small screen.
        int names = Math.max(font.width("Search"), navs().stream().mapToInt(n -> font.width(n.name())).max().orElse(0));
        int fitted = WorkbenchNavButton.TEXT_X + names + WorkbenchNavButton.TEXT_END;
        railW = width < 700 ? fitted : Math.max(82, fitted);
        int x = margin + railW + 9;
        int room = width - margin - x;
        int want = Math.max(100, Math.min(240, (int) (room * 0.26F)));
        gridW = room - want - 6 >= 440 ? want : room - 446 >= 100 ? room - 446 : 0;
        gridX = x;

        if (gridW > 0) {
            x += gridW + 6;
            room -= gridW + 6;
            gridOpen = false;
        }

        ctxW = room - 6 >= 600 ? Math.min(180, room - 6 - 470) : 0;
        px = x;
        pw = room - (ctxW > 0 ? ctxW + 6 : 0);
        lx = px + 2;
        lw = pw - 4;
        ctxX = px + pw + 6;
        titleW = Math.max(40, Math.min(150, width / 5));
    }

    private String pageTitle() {
        if (gridW == 0 && gridOpen)
            return "Search";

        if (panel() != null)
            return panel().label();

        return switch (tab) {
            case TAB_INSPECT -> "Inspect";
            case TAB_CROP -> "Pot crop";
            case TAB_RECIPES -> "Recipes";
            case TAB_TAGS -> "Tags";
            case TAB_MARKET -> "Market";
            case TAB_MISSING -> "Missing";
            case TAB_BROKEN -> "Broken";
            default -> "Data Workbench";
        };
    }

    private String pageSubtitle() {
        if (gridW == 0 && gridOpen)
            return "Browse & pick any item";

        if (panel() != null && panel().id().equals("trades"))
            return "Villager & trader offers";

        return switch (tab) {
            case TAB_MARKET -> "Farming for Blockheads";
            case TAB_MISSING -> "Plants missing pot crops";
            case TAB_BROKEN -> "Recipe files failing to load";
            default -> "";
        };
    }

    private KitDisplayMenu display;

    private void initHeader() {
        int autoW = Math.max(44, font.width("Auto: off") + 8);
        int relW = Math.max(44, font.width("Reload*") + 8);
        int right = width - margin - 2;

        // Global controls: always in one fixed place at top-right on every page.
        display = new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, WorkbenchLook::theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode);
            WorkbenchLook.refreshTheme();
        }, HologramEditorScale.workbenchBinding());
        display.addButton(Component.literal("Look: " + WorkbenchLook.current().label), () -> {
            DataWorkbenchPrefs.setLook(WorkbenchLook.current().next().id());
            display.keepOpenOnRebuild();
            rebuildWidgets();
        });
        addRenderableWidget(display.trigger(right - 18, top, 18));
        right -= 20;

        reloadButton = Button.builder(unreloaded ? Component.literal("Reload*").withStyle(ChatFormatting.GOLD) : Component.literal("Reload"), b -> reloadNow())
                .bounds(right - relW, top, relW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                        "Reload data packs and KubeJS scripts now, like /reload. * = saved changes are waiting for it.")))
                .build();
        reloadButton.active = !waiting;
        right -= relW + 2;
        Button auto = Button.builder(Component.literal("Auto: " + (autoReload ? "on" : "off")), b -> {
                    autoReload = !autoReload;
                    if (autoReload && watchdogMs > 0)
                        setStatus("Auto is on, but this server stops itself if a tick takes over " + (watchdogMs / 1000) + " s (max-tick-time). A slow reload can crash it.", false);
                    else
                        setStatus(autoReload ? "Every change now reloads by itself." : "Changes now wait: press Reload (or run /reload) when you are done.", true);
                    rebuildWidgets();
                }).bounds(right - autoW, top, autoW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(
                        "On: reload after every change. Off: save several changes, then press Reload once (a reload takes a while in a big pack).")))
                .build();
        right -= autoW;
        globalLeft = right;
        addRenderableWidget(auto);
        addRenderableWidget(reloadButton);

        // The item picker is on every page. Short of room the subtitle goes: it is only a repeat of the sidebar's tooltip.
        int heldW = 30;
        int inspW = 44;
        int titleEnd = px + font.width(pageTitle()) + 8;
        int subW = pageSubtitle().isEmpty() ? 0 : font.width("·  " + pageSubtitle()) + 6;
        boolean both = globalLeft - 7 - heldW - inspW - 4 - 20 - titleEnd - subW >= 100;
        headerSub = both;

        if (both)
            titleEnd += subW;

        headerIconX = titleEnd;
        int boxLeft = headerIconX + 20;
        int maxBoxW = globalLeft - 7 - heldW - 2 - inspW - 2 - boxLeft;
        int boxW = Math.max(54, Math.min(220, maxBoxW));
        int inspX = boxLeft + boxW + 2;
        int heldX = inspX + inspW + 2;

        EditBox item = new KitEditBox(WorkbenchLook::theme, font, boxLeft, top, boxW, 18, Component.literal("Item id"));
        item.setMaxLength(200);
        item.setValue(itemField);
        item.moveCursorToStart(false);
        item.setHint(Component.literal("item id, e.g. minecraft:wheat_seeds"));
        item.setResponder(v -> itemField = v);
        Button inspect = Button.builder(Component.literal("Inspect"), b -> inspectTyped()).bounds(inspX, top, inspW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Inspect the typed item id")))
                .build();
        Button held = Button.builder(Component.literal("Held"), b -> useHeld()).bounds(heldX, top, heldW, 18)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Inspect the item in your hand")))
                .build();
        addRenderableWidget(item);
        addRenderableWidget(inspect);
        addRenderableWidget(held);
    }

    private record Nav(String group, int tab, String name, String tip) {
    }

    private List<Nav> navs() {
        List<Nav> out = new ArrayList<>(List.of(
                new Nav("Item", TAB_INSPECT, "Inspect", "Everything about the picked item"),
                new Nav("Item", TAB_CROP, "Pot crop", "Botany Pots crop of the item"),
                new Nav("Data", TAB_RECIPES, "Recipes", "Browse recipes, see what scripts changed, edit or add them"),
                new Nav("Data", TAB_TAGS, "Tags", "Put items from different mods under one tag"),
                new Nav("Data", panelTab("loot"), "Loot", "Loot tables of entities, blocks and containers"),
                new Nav("World", panelTab("trades"), "Trades", "Villager and wandering trader offers")));

        if (marketLoaded())
            out.add(new Nav("World", TAB_MARKET, "Market", "The Farming for Blockheads market"));

        out.add(new Nav("World", panelTab("tooltips"), "Tooltips", "Add, replace or hide item tooltip lines"));
        out.add(new Nav("Fix", TAB_MISSING, "Missing", "Seeds and plants that do not grow in a Botany Pot yet"));
        out.add(new Nav("Fix", TAB_BROKEN, "Broken", "Recipe files that fail to load, with suggested fixes"));
        return out;
    }

    private int panelTab(String id) {
        for (int i = 0; i < panels.size(); i++)
            if (panels.get(i).id().equals(id))
                return TAB_PANELS + i;

        return TAB_INSPECT;
    }

    /** Where each sidebar group starts: its divider's y, and its name (empty on a screen too short for names). */
    private final List<Map.Entry<String, Integer>> navHeads = new ArrayList<>();

    private void initSidebar() {
        List<Nav> navs = navs();
        boolean items = gridW == 0;
        // Nothing is under the sidebar here: it has the height down to the frame.
        int free = height - 9 - (contentTop - 2);
        int groups = (int) navs.stream().map(Nav::group).distinct().count();
        int count = navs.size() + (items ? 1 : 0);
        int headH = Math.min(20, Math.max(13, (free - count * 14) / groups));

        if ((free - groups * headH) / count < 11)
            headH = 5;

        int rowH = Math.min(19, (free - groups * headH) / count);
        int y = contentTop - 2;
        navHeads.clear();

        if (items) {
            addRenderableWidget(new WorkbenchNavButton(margin, y, railW, rowH, "Search", "Search every item", gridOpen, b -> {
                gridOpen = !gridOpen;
                rebuildWidgets();
            }));
            y += rowH;
        }

        String group = "";

        for (Nav n : navs) {
            if (!n.group().equals(group)) {
                group = n.group();

                navHeads.add(Map.entry(headH > 5 ? group.toUpperCase(Locale.ROOT) : "", y + (headH - 1) / 2));

                y += headH;
            }

            addRenderableWidget(new WorkbenchNavButton(margin, y, railW, rowH, n.name(), n.tip(),
                    tab == n.tab() && !(items && gridOpen), b -> setTab(n.tab())));
            y += rowH;
        }
    }

    private void initColumns() {
        grid = null;
        context = null;
        gridSearch = null;

        if (gridW > 0)
            initGrid(gridX, gridW);

        if (ctxW > 0) {
            context = addRenderableWidget(new WorkbenchContext(ctxX, contentTop, ctxW, contentBottom + 2 - contentTop,
                    this::contextData, this::stackId, new WorkbenchContext.Links() {
                        @Override
                        public void recipe(String id) {
                            setTab(TAB_RECIPES);
                            selectRecipe(id);
                        }

                        @Override
                        public void tag(String tag) {
                            tgBlocks = false;
                            setTagMode(false);
                            setTab(TAB_TAGS);
                            selectTag(tag);
                        }

                        @Override
                        public void loot() {
                            setTab(panelTab("loot"));
                        }

                        @Override
                        public void trades() {
                            setTab(panelTab("trades"));
                        }
                    }));
        }
    }

    private String stackId() {
        return stack.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private void initGrid(int x, int w) {
        int count = WorkbenchItemGrid.SELECTED.size();
        int barH = count > 0 && gridW > 0 ? 22 : 0;
        gridSearch = new KitEditBox(WorkbenchLook::theme, font, x, contentTop, w, 18, Component.literal("Search items"));
        gridSearch.setMaxLength(100);
        SearchWords.of(gridSearch, WorkbenchItemGrid::names);
        gridSearch.setValue(WorkbenchItemGrid.query());
        gridSearch.setHint(Component.literal("name @mod #tag"));
        addRenderableWidget(gridSearch);
        grid = addRenderableWidget(new WorkbenchItemGrid(x, contentTop + 20, w, contentBottom + 2 - contentTop - 20 - barH,
                stackId(), this::pickItem, this::rebuildWidgets));
        gridSearch.setResponder(grid::setQuery);

        if (count == 0)
            return;

        boolean market = marketLoaded();
        int n = market ? 3 : 2;

        if (gridW == 0) {
            int buttons = Math.min(w, 228);
            x += w - buttons;
            w = buttons;
            bottomRightW = buttons + 4;
        }

        int bw = (w - (n - 1) * 2) / n;
        int y = gridW == 0 ? actionBarY : contentBottom - 18;
        int h = gridW == 0 ? 18 : 20;
        Button tag = addRenderableWidget(Button.builder(Component.literal(fit(tab == TAB_TAGS ? "Add " + count : "Tag " + count, bw - 4)), b -> batchTag())
                .bounds(x, y, bw, h)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(tab == TAB_TAGS
                        ? "Add the " + count + " collected items to the tag in the target box"
                        : "Open the Tags tab to put the " + count + " collected items in one tag")))
                .build());

        if (gridW == 0)
            WorkbenchLook.primary(tag);

        if (market)
            addRenderableWidget(Button.builder(Component.literal(fit("Market", bw - 4)), b -> batchMarket())
                    .bounds(x + bw + 2, y, bw, h)
                    .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Put the " + count + " collected items in the market")))
                    .build());

        addRenderableWidget(Button.builder(Component.literal(fit("Clear", bw - 4)), b -> {
            WorkbenchItemGrid.SELECTED.clear();
            rebuildWidgets();
        }).bounds(x + (n - 1) * (bw + 2), y, bw, h).build());
    }

    private void pickItem(ItemStack picked) {
        stack = picked.copyWithCount(1);
        itemField = stackId();
        gridOpen = false;
        itemChanged();
        data = null;
        recipeList = null;
        listWaiting = false;
        loadedFor = "";
        rebuildWidgets();
        request();

        if (tab == TAB_RECIPES)
            requestList();
    }

    private void batchTag() {
        if (tab != TAB_TAGS || gridOpen) {
            setTab(TAB_TAGS);
            setStatus("Pick or type the tag, then press Add " + WorkbenchItemGrid.SELECTED.size() + " under the item grid.", true);
            return;
        }

        if (tgNorm().isEmpty()) {
            setStatus("Type the tag to add to in the target box first.", false);
            return;
        }

        JsonObject body = new JsonObject();
        JsonArray add = new JsonArray();
        WorkbenchItemGrid.SELECTED.stream().limit(200).forEach(add::add);
        body.add("add", add);
        sendTag(DataWorkbenchNetwork.TAG_SAVE, body, "Adding " + add.size() + " item(s) to the tag");
    }

    private void batchMarket() {
        setTab(TAB_MARKET);
        JsonObject body = new JsonObject();
        JsonArray ids = new JsonArray();
        WorkbenchItemGrid.SELECTED.stream().limit(400).forEach(ids::add);
        body.add("items", ids);
        sendMarket(DataWorkbenchNetwork.MARKET_ADD, body, "Adding to the market");
    }

    // ---- plug-in panels ----

    private WorkbenchPanel panel() {
        int i = tab - TAB_PANELS;
        return i >= 0 && i < panels.size() ? panels.get(i) : null;
    }

    private final class Host implements PanelHost {
        @Override
        public net.minecraft.client.gui.Font font() {
            return font;
        }

        @Override
        public int left() {
            return px;
        }

        @Override
        public int contentWidth() {
            return pw;
        }

        @Override
        public int contentTop() {
            return contentTop;
        }

        @Override
        public int contentBottom() {
            return contentBottom + 2;
        }

        @Override
        public int actionBarY() {
            return actionBarY;
        }

        @Override
        public int bodyTop() {
            return bodyTop;
        }

        @Override
        public void tools(net.minecraft.client.gui.components.AbstractWidget first, net.minecraft.client.gui.components.AbstractWidget... rest) {
            placeTools(first, rest);
        }

        @Override
        public int actionBarHeight() {
            return BAR;
        }

        @Override
        public void reserveBottomRight(int width) {
            bottomRightW = Math.max(bottomRightW, width);
        }

        @Override
        public <T extends net.minecraft.client.gui.components.events.GuiEventListener
                & net.minecraft.client.gui.components.Renderable
                & net.minecraft.client.gui.narration.NarratableEntry> T add(T widget) {
            return addRenderableWidget(widget);
        }

        @Override
        public void rebuild() {
            rebuildWidgets();
        }

        @Override
        public void send(String feature, JsonObject body) {
            if (!serverHasIt()) {
                setStatus("The server does not have Fox's Tweaks (or an older version).", false);
                return;
            }

            body.addProperty("feature", feature);
            PacketDistributor.sendToServer(new DataWorkbenchNetwork.Request(DataWorkbenchNetwork.FEATURE, stack, withReload(body).toString()));
        }

        @Override
        public void status(String text, boolean ok) {
            setStatus(text, ok);
        }

        @Override
        public ItemStack stack() {
            return stack;
        }

        @Override
        public Screen screen() {
            return DataWorkbenchScreen.this;
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (panel() != null && panel().keyPressed(key, scan, mods))
            return true;

        return super.keyPressed(key, scan, mods);
    }

    // ---- list and tooltip drawing ----

    private static final int GROUP_ROW = 14;
    /** Folded group headers, per list ("b:" broken, "r:" recipes) and group key; kept while the game runs. */
    private static final java.util.Set<String> folded = new java.util.HashSet<>();

    /** A list line: a group header ({@code row == null}) or a row. {@code count}/{@code extra} are header counts. */
    private record Entry(String key, String title, JsonObject row, int count, int extra) {
        boolean header() {
            return row == null;
        }
    }

    /** An entry as laid out on screen. */
    private record Placed(Entry entry, int index, int y, int h) {
    }

    /** Rows grouped under one header per key, in the rows' own order of first appearance. */
    private static List<Entry> group(String list, List<JsonObject> rows, java.util.function.Function<JsonObject, String> keyOf,
            java.util.function.Function<String, String> titleOf, java.util.function.Predicate<JsonObject> extraOf) {
        java.util.LinkedHashMap<String, List<JsonObject>> groups = new java.util.LinkedHashMap<>();

        for (JsonObject r : rows)
            groups.computeIfAbsent(keyOf.apply(r), k -> new ArrayList<>()).add(r);

        List<Entry> out = new ArrayList<>();

        for (var e : groups.entrySet()) {
            int extra = (int) e.getValue().stream().filter(extraOf).count();
            out.add(new Entry(e.getKey(), titleOf.apply(e.getKey()), null, e.getValue().size(), extra));

            if (!folded.contains(list + e.getKey()))
                for (JsonObject r : e.getValue())
                    out.add(new Entry(e.getKey(), "", r, 0, 0));
        }

        return out;
    }

    private static int heightOf(Entry e, int rowH) {
        return e.header() ? GROUP_ROW : rowH;
    }

    /** Largest scroll index that still fills the space below it. */
    private static int maxScroll(List<Entry> entries, int space, int rowH) {
        int used = 0;

        for (int i = entries.size() - 1; i >= 0; i--) {
            used += heightOf(entries.get(i), rowH);

            if (used > space)
                return i + 1;
        }

        return 0;
    }

    private static List<Placed> place(List<Entry> entries, int scroll, int top, int bottom, int rowH) {
        List<Placed> out = new ArrayList<>();
        int y = top;

        for (int i = scroll; i < entries.size(); i++) {
            int h = heightOf(entries.get(i), rowH);

            if (y + h > bottom)
                break;

            out.add(new Placed(entries.get(i), i, y, h));
            y += h;
        }

        return out;
    }

    /** Scroll that shows entry {@code index} near the top. */
    private static int scrollTo(List<Entry> entries, int index, int space, int rowH) {
        return Math.max(0, Math.min(index - 1, maxScroll(entries, space, rowH)));
    }

    private void drawHeader(GuiGraphics g, Placed p, int x, int w, String right, int mouseX, int mouseY, String list) {
        boolean over = mouseX >= x && mouseX < x + w && mouseY >= p.y && mouseY < p.y + p.h;
        WorkbenchUi.fill(g, x - 1, p.y, x + w + 1, p.y + p.h - 1, over ? 0x704A5A70 : 0x60303A4A);
        WorkbenchUi.fill(g, x - 1, p.y + p.h - 1, x + w + 1, p.y + p.h, 0x40FFFFFF);
        String arrow = folded.contains(list + p.entry.key) ? "▸ " : "▾ ";
        int rw = font.width(right);
        WorkbenchUi.text(g, font, fit(arrow + p.entry.title, w - rw - 10), x + 2, p.y + 3, 0xFFFFFF);
        WorkbenchUi.text(g, font, right, x + w - rw - 2, p.y + 3, 0xA0A8B8);
    }

    /** A small coloured tag right-aligned at {@code right}; returns its left edge. */
    private int tag(GuiGraphics g, String text, int right, int y, int color) {
        return WorkbenchUi.tag(g, font, text, right, y, color);
    }

    /** Item icon, or a barrier when the item is not in the game. */
    private void icon(GuiGraphics g, String itemId, int x, int y) {
        ItemStack s = DataWorkbenchNames.item(itemId);
        g.renderItem(s.isEmpty() ? new ItemStack(net.minecraft.world.item.Items.BARRIER) : s, x, y);
    }

    private void drawTip(GuiGraphics g, Tip tip, int mouseX, int mouseY) {
        WorkbenchUi.drawTip(g, font, tip, width, mouseX, mouseY);
    }

    // ---- helpers ----

    /** What the last save said is about another tab or item. */
    private void clearStatus() {
        setStatus("", true);
    }

    private void setStatus(String text, boolean ok) {
        status = text;
        statusOk = ok;
    }

    private String fit(String s, int w) {
        return WorkbenchUi.fit(font, s, w);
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

    public void devSettings(boolean open) {
        if (open != display.popover.isOpen())
            devClickGear();
    }

    public boolean devSettingsOpen() {
        return display != null && display.popover.isOpen();
    }

    /** Moves the scale slider to that saved scale and commits it, as a release would; false when the popover is closed or the scale is not offered. */
    public boolean devScaleSlider(int pref) {
        if (!display.popover.isOpen() || !display.devOffers(pref))
            return false;

        display.devSetScaleStep(KitDisplayMenu.stepOf(pref));
        return true;
    }

    public String devScaleLabel() {
        return display.popover.isOpen() ? display.devScaleLabel() : null;
    }

    /** Clicks the cog through the real click path. */
    public void devClickGear() {
        var cog = display.devTrigger();
        FoxKit.POPOVERS.click(this, cog.getX() + cog.getWidth() / 2.0, cog.getY() + cog.getHeight() / 2.0);
    }

    private static int devMouseX = -1, devMouseY = -1;

    /** Draws as if the mouse were at (x, y); negative = the real mouse again. */
    public static void devHover(int x, int y) {
        devMouseX = x;
        devMouseY = y;
    }

    /** Hovers the name of the broken row of that id; false when it is not shown. */
    public boolean devHoverBroken(String id) {
        Placed p = devShowBroken(id);

        if (p != null)
            devHover(px + 40, p.y + 5);

        return p != null;
    }

    /** Hovers the first recipe row (not a header); false when the list is empty. */
    public boolean devHoverRecipe() {
        for (Placed p : place(recipeEntries(), listScroll, listTop, listBottom(), LIST_ROW))
            if (!p.entry.header()) {
                devHover(listX + 40, p.y + 5);
                return true;
            }

        return false;
    }

    /** Hovers the first Missing row's name; false when the list is empty. */
    public boolean devHoverMissing() {
        if (missingRows().isEmpty())
            return false;

        devHover(px + 40, mListTop + 5);
        return true;
    }

    /** Hovers the named Missing row's name (scrolls it into view); false when it is not in the shown list. */
    public boolean devHoverMissing(String item) {
        List<JsonObject> rows = missingRows();

        for (int i = 0; i < rows.size(); i++) {
            if (str(rows.get(i), "item", "").equals(item)) {
                mScroll = Math.max(0, Math.min(i, rows.size() - missingVisible()));
                devHover(px + 40, mListTop + (i - mScroll) * MISSING_ROW + 5);
                return true;
            }
        }

        return false;
    }

    /** Hovers the named row's Fix box (scrolls it into view). */
    public boolean devHoverMissingFix(String item) {
        List<JsonObject> rows = missingRows();

        for (int i = 0; i < rows.size(); i++) {
            if (str(rows.get(i), "item", "").equals(item)) {
                mScroll = Math.max(0, Math.min(i, rows.size() - missingVisible()));
                int[] bt = rowButtons(i - mScroll);
                devHover(bt[0] + 3, bt[2] + 3);
                return true;
            }
        }

        return false;
    }

    /** Sends a Fix for the item straight to the server, skipping the row's own refusal (tests the server side). */
    public void devMissingForceFix(String item) {
        fixOne(item);
    }

    public JsonObject devData() {
        return data;
    }

    public JsonObject devBuildRecipe() {
        return buildRecipe();
    }

    public boolean devWaiting() {
        return waiting;
    }

    /** One line of the recipe state, for a dev check's timeout message. */
    public String devRecipeState() {
        return "tab " + tab + ", selected '" + selectedId + "', recipe " + (recipe == null ? "null" : "'" + str(recipe, "id", "?") + "'")
                + ", list " + (recipeList == null ? "null" : "ok") + ", listWaiting " + listWaiting + ", data " + (data == null ? "null" : "ok")
                + ", text '" + recipeText.substring(0, Math.min(160, recipeText.length())).replace('\n', ' ') + "'";
    }

    public String devStatus() {
        return status;
    }

    public void devTab(int t) {
        setTab(t);
    }

    /** The text box with this label (its accessible name), or null. */
    public EditBox devBox(String label) {
        for (var child : children())
            if (child instanceof EditBox eb && eb.getMessage().getString().equals(label))
                return eb;

        return null;
    }

    /** The multi-line recipe editor on the Recipes tab, or null. */
    public net.minecraft.client.gui.components.MultiLineEditBox devRecipeBox() {
        return recipeBox;
    }

    /** The same widget rebuild every server reply does. */
    public void devRebuild() {
        rebuildWidgets();
    }

    /** What the screen has focused (the focused child), or null. */
    public net.minecraft.client.gui.components.events.GuiEventListener devFocused() {
        return getFocused();
    }

    /** The market list once it has arrived (null while scanning). */
    public JsonObject devMarket() {
        return marketWaiting ? null : market;
    }

    /** Item ids the Market tab shows (after its search). */
    public List<String> devMarketIds() {
        return marketRows().stream().map(r -> str(r, "item", "")).toList();
    }

    /** Switches the Unsold / Sold list as the button does. */
    public void devMarketMode(String mode) {
        marketMode = mode;
        market = null;
        mkScroll = 0;
        rebuildWidgets();
    }

    public void devMarketSearch(String q) {
        mkQuery = q;
        mkFirst = "";
        mkLimit = MARKET_PAGE;
        market = null;
        rebuildWidgets();
    }

    /** Switches the Plants / Any item scope as the button does ("plants" or "any"); the search is cleared. */
    public void devMarketScope(String scope) {
        marketScope = scope;

        if (!mkAny() && marketMode.equals("all"))
            marketMode = "unsold";

        mkQuery = "";
        mkFirst = "";
        mkLimit = MARKET_PAGE;
        mkScroll = 0;
        market = null;
        rebuildWidgets();
    }

    /** Presses the Held button; false when it is off. */
    public boolean devMarketHeld() {
        if (mkHeld == null || !mkHeld.active)
            return false;

        mkHeld.onPress();
        return true;
    }

    public String devMarketQuery() {
        return mkQuery;
    }

    /** Scrolls the market list to its end (the next page is requested on the next frame). */
    public void devMarketScrollEnd() {
        mkScroll = Integer.MAX_VALUE / 2;
    }

    /** Clicks the row's Add (or Remove, in Sold mode) button; false when the row is not on screen. */
    public boolean devMarketClick(String item) {
        List<JsonObject> rows = marketRows();

        for (int i = mkScroll; i < rows.size() && i < mkScroll + marketVisible(); i++) {
            if (str(rows.get(i), "item", "").equals(item)) {
                int[] bt = marketButton(i - mkScroll);
                return clickMarket(bt[0] + 2, bt[1] + 2);
            }
        }

        return false;
    }

    public void devMarketScrollTo(String item) {
        List<JsonObject> rows = marketRows();

        for (int i = 0; i < rows.size(); i++)
            if (str(rows.get(i), "item", "").equals(item))
                mkScroll = Math.max(0, i - 1);
    }

    /** Clicks the Inspect tab's Add to market button; false when it is not shown or off. */
    public boolean devMarketInspectAdd() {
        if (marketAddButton == null || !marketAddButton.active)
            return false;

        marketAddButton.onPress();
        return true;
    }

    public String devMarketAddAllLabel() {
        return mkAddAll == null ? null : mkAddAll.getMessage().getString();
    }

    public void devMarketAddAll() {
        if (mkAddAll != null && mkAddAll.active)
            mkAddAll.onPress();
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

    /** Clicks the recipe row of that index in the list's rows (unfolding its group). */
    public void devClickRow(int index) {
        JsonArray rows = listRows();

        if (index < 0 || index >= rows.size())
            return;

        JsonObject row = rows.get(index).getAsJsonObject();
        folded.removeIf(k -> k.startsWith("r:"));
        List<Entry> entries = recipeEntries();

        for (int i = 0; i < entries.size(); i++)
            if (entries.get(i).row == row || (!entries.get(i).header() && str(entries.get(i).row, "id", "").equals(str(row, "id", "")))) {
                listScroll = scrollTo(entries, i, listBottom() - listTop, LIST_ROW);

                for (Placed p : place(entries, listScroll, listTop, listBottom(), LIST_ROW))
                    if (p.index == i)
                        clickList(listX + 4, p.y + 2);

                return;
            }
    }

    /** The missing list once it has arrived (null while scanning). */
    public JsonObject devMissing() {
        return missingWaiting ? null : missing;
    }

    /** Item ids the list shows right now (search and Saplings applied). */
    public List<String> devMissingIds() {
        return missingRows().stream().map(r -> str(r, "item", "")).toList();
    }

    /** The row's own mark ("data", "hook") or "" when it is fixable; null when the item is not in the shown list. */
    public String devMissingOwn(String item) {
        for (JsonObject r : missingRows())
            if (str(r, "item", "").equals(item))
                return str(r, "own", "");

        return null;
    }

    public int devFixableCount() {
        return fixableCount();
    }

    public void devMissingQuery(String q) {
        mQuery = q;
        mScroll = 0;
        rebuildWidgets();
    }

    public void devMissingSaplings(boolean on) {
        mSaplings = on;
        rebuildWidgets();
    }

    public void devMissingRefresh() {
        requestMissing();
    }

    public boolean devMissingSetTarget(String id) {
        JsonArray t = mTargets();

        for (int i = 0; i < t.size(); i++) {
            if (str(t.get(i).getAsJsonObject(), "id", "").equals(id)) {
                mTarget = i;
                pickedTarget = id;
                rebuildWidgets();
                return true;
            }
        }

        return false;
    }

    /** Clicks the row's real Fix (or Edit) box; false when the item is not in the shown list. */
    public boolean devMissingClick(String item, boolean fix) {
        List<JsonObject> rows = missingRows();

        for (int i = 0; i < rows.size(); i++) {
            if (!str(rows.get(i), "item", "").equals(item))
                continue;

            mScroll = Math.max(0, i - 1);
            int[] bt = rowButtons(i - mScroll);
            return clickMissing((fix ? bt[0] : bt[1]) + 3, bt[2] + 3);
        }

        return false;
    }

    /** Presses the Fix all button (first press arms it, second confirms). */
    public void devMissingFixAll() {
        if (mFixAll != null && mFixAll.active)
            mFixAll.onPress();
    }

    public String devFixAllLabel() {
        return mFixAll == null ? null : mFixAll.getMessage().getString();
    }

    // ---- broken recipes (dev) ----

    public JsonObject devBroken() {
        return brokenWaiting ? null : broken;
    }

    public List<String> devBrokenIds() {
        return brokenRows().stream().map(r -> str(r, "id", "")).toList();
    }

    public void devBrokenQuery(String q) {
        bQuery = q;
        bScroll = 0;
        rebuildWidgets();
    }

    public void devBrokenRefresh() {
        requestBroken();
    }

    public boolean devBrokenSetTarget(String id) {
        JsonArray t = bTargets();

        for (int i = 0; i < t.size(); i++) {
            if (str(t.get(i).getAsJsonObject(), "id", "").equals(id)) {
                bTarget = i;
                pickedTarget = id;
                rebuildWidgets();
                return true;
            }
        }

        return false;
    }

    /** Scrolls the broken list to the row of that id (unfolding its group); its placed geometry, or null. */
    private Placed devShowBroken(String id) {
        folded.remove("b:" + DataWorkbenchNames.namespace(id));
        List<Entry> entries = brokenEntries();

        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).header() || !str(entries.get(i).row, "id", "").equals(id))
                continue;

            bScroll = scrollTo(entries, i, bListBottom - bListTop, BROKEN_ROW);

            for (Placed p : brokenPlaced())
                if (p.index == i)
                    return p;
        }

        return null;
    }

    /** Clicks the row (select) through the real click path; false when the id is not shown. */
    public boolean devBrokenSelect(String id) {
        Placed p = devShowBroken(id);
        return p != null && clickBroken(px + 4, p.y + 5);
    }

    public JsonObject devBrokenDetail() {
        return bDetail;
    }

    /** Presses the Apply box of the detail pane's fix of that kind (needs the detail loaded and drawn once). */
    public boolean devBrokenApply(String kind) {
        if (bDetail == null || !bDetail.has("fixes"))
            return false;

        JsonArray fixes = bDetail.getAsJsonArray("fixes");

        for (int i = 0; i < fixes.size() && i < bFixBoxes.size(); i++)
            if (str(fixes.get(i).getAsJsonObject(), "kind", "").equals(kind)) {
                int[] b = bFixBoxes.get(i);
                return clickBroken(b[0] + 3, b[1] + 3);
            }

        return false;
    }

    /** Presses the row's own Fix box (best fix). */
    public boolean devBrokenRowFix(String id) {
        Placed p = devShowBroken(id);

        if (p == null)
            return false;

        int[] bt = brokenFixBox(p.y);
        return clickBroken(bt[0] + 3, bt[1] + 3);
    }

    public void devBrokenFixAll() {
        if (bFixAll != null && bFixAll.active)
            bFixAll.onPress();
    }

    public String devBrokenFixAllLabel() {
        return bFixAll == null ? null : bFixAll.getMessage().getString();
    }

    // ---- tags (dev) ----

    /** The tag list once it has arrived (null while loading). */
    public JsonObject devTags() {
        return tgListWaiting ? null : tgList;
    }

    /** The open tag's or item's reply once it has arrived for what is shown (null while loading). */
    public JsonObject devTagDetail() {
        return tgDetailWaiting ? null : tgDetail;
    }

    public List<String> devTagIds() {
        return tgLeftRows().stream().map(r -> str(r, "tag", "")).toList();
    }

    public List<String> devTagSuggestions() {
        return tgRows("suggestions").stream().map(r -> str(r, "item", "")).toList();
    }

    public List<String> devTagMembers() {
        return tgRows("members").stream().map(r -> str(r, "item", "")).toList();
    }

    public List<String> devTagItemTags() {
        return tgRows("tags").stream().map(r -> str(r, "tag", "")).toList();
    }

    public List<String> devTagNames() {
        List<String> out = new ArrayList<>();
        tgArr("names").forEach(e -> out.add(e.getAsString()));
        return out;
    }

    /** Turns the smart target (box fill, auto-check) on or off; the plain-flow checks run with it off. */
    public static void devTagAuto(boolean on) {
        tgAuto = on;
    }

    /** By item for this item with an empty box, as the Inspect + Tags... way in does: the server's pick and checks apply on their own. */
    public void devTagSmartItem(String itemId) {
        stack = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(itemId)));
        itemField = itemId;
        tgItemMode = true;
        tgSuggest = true;
        tgTag = "";
        tgResetSmart();
        itemChanged();
        requestTagDetail();
        rebuildWidgets();
    }

    /** Types into the target box (the typed tag is sent at once instead of after the debounce). */
    public void devTagType(String text) {
        tgTag = text;
        tgNameTicks = -1;
        tgDetail = null;
        requestTagDetail();
        rebuildWidgets();
    }

    public List<String> devTagCandidates() {
        return tgRows("candidates").stream().map(r -> str(r, "tag", "")).toList();
    }

    public JsonObject devTagCandidate(String tag) {
        for (JsonObject r : tgRows("candidates"))
            if (str(r, "tag", "").equals(tag))
                return r;

        return null;
    }

    public String devTagPick() {
        return tgPick();
    }

    public JsonObject devTagTyped() {
        return tgTyped();
    }

    /** "auto", "no" or "" for a suggestion row. */
    public String devTagFit(String item) {
        for (JsonObject r : tgRows("suggestions"))
            if (str(r, "item", "").equals(item))
                return str(r, "fit", "");

        return null;
    }

    public String devTagFitWhy(String item) {
        for (JsonObject r : tgRows("suggestions"))
            if (str(r, "item", "").equals(item))
                return str(r, "fitWhy", "");

        return null;
    }

    public List<String> devTagCheckedIds() {
        return new ArrayList<>(tgChecked);
    }

    public int devTagAutoChecked() {
        return tgAutoChecked();
    }

    public String devTagLive() {
        return tgLiveShown;
    }

    /** Clicks the chip for this tag (the real hit box); false when it is not on screen. */
    public boolean devTagChipClick(String tag) {
        List<JsonObject> cands = tgRows("candidates");

        for (int[] rc : tgChipRects())
            if (str(cands.get(rc[4]), "tag", "").equals(tag))
                return clickTags(rc[0] + rc[2] / 2.0, rc[1] + rc[3] / 2.0);

        return false;
    }

    /** Presses the Pick for me button. */
    public boolean devTagPickClick() {
        if (tgPickBtn == null || !tgPickBtn.active)
            return false;

        tgPickBtn.onPress();
        return true;
    }

    /** Clicks the "Uncheck auto" link (it exists after a frame has been drawn with something auto-checked). */
    public boolean devTagUndoAuto() {
        if (tgUndoAutoRect == null)
            return false;

        return clickTags(tgUndoAutoRect[0] + tgUndoAutoRect[2] / 2.0, tgUndoAutoRect[1] + tgUndoAutoRect[3] / 2.0);
    }

    /** Clicks the live line's near-duplicate hint. */
    public boolean devTagNearClick() {
        if (tgNearRect == null)
            return false;

        return clickTags(tgNearRect[0] + 2, tgNearRect[1] + 4);
    }

    /** Hovers the first chip. */
    public boolean devHoverChip() {
        List<int[]> r = tgChipRects();

        if (r.isEmpty())
            return false;

        devHover(r.get(0)[0] + r.get(0)[2] / 2, r.get(0)[1] + 6);
        return true;
    }

    /** Smart-target drawing problems: chips out of the right pane or over each other, a chip label cut. */
    public List<String> devTagSmartProblems() {
        List<String> out = new ArrayList<>();
        List<int[]> rects = tgChipRects();
        List<JsonObject> cands = tgRows("candidates");

        for (int i = 0; i < rects.size(); i++) {
            int[] a = rects.get(i);

            if (a[0] < tgRx || a[0] + a[2] > tgRx + tgRw || a[1] + a[3] > tgRTop)
                out.add("chip outside the pane: " + str(cands.get(a[4]), "tag", ""));

            if (font.width(fit(tgChipLabel(cands.get(a[4])), a[2] - 6)) > a[2] - 6)
                out.add("chip label wider than its box: " + str(cands.get(a[4]), "tag", ""));

            for (int j = i + 1; j < rects.size(); j++)
                if (a[0] < rects.get(j)[0] + rects.get(j)[2] && rects.get(j)[0] < a[0] + a[2])
                    out.add("chips overlap");
        }

        if (font.width(tgLiveShown) > tgRw)
            out.add("live line wider than the pane");

        if (tgPickBtn != null && tgPickBtn.getY() + tgPickBtn.getHeight() > contentTop + TG_LIVE_Y)
            out.add("target row runs into the live line");

        return out;
    }

    public void devTagQuery(String q) {
        tgQuery = q;
        tgScroll = 0;
        tgList = null;
        rebuildWidgets();
    }

    /** By tag with this tag open (members view), as a click on its row does. */
    public void devTagOpen(String tag) {
        tgItemMode = false;
        tgChecked.clear();
        selectTag(tag);
    }

    /** By item for this item with this target tag typed in, as Inspect + Tags... + typing does. */
    public void devTagItem(String itemId, String target) {
        stack = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(itemId)));
        itemField = itemId;
        tgItemMode = true;
        tgSuggest = true;
        tgTag = target;
        itemChanged();
        requestTagDetail();
        rebuildWidgets();
    }

    /** Clicks Inspect then Tags..., the real way in. */
    public boolean devInspectTagsButton() {
        if (inspectTagsButton == null)
            return false;

        inspectTagsButton.onPress();
        return true;
    }

    public boolean devTagItemMode() {
        return tgItemMode;
    }

    /** Clicks the Items / Blocks switch (the real button); the label it shows now. */
    public String devTagRegistryLabel() {
        for (var c : children())
            if (c instanceof Button b && (b.getMessage().getString().equals("Items") || b.getMessage().getString().equals("Blocks")))
                return b.getMessage().getString();

        return null;
    }

    public void devTagToggleRegistry() {
        for (var c : children())
            if (c instanceof Button b && (b.getMessage().getString().equals("Items") || b.getMessage().getString().equals("Blocks"))) {
                b.onPress();
                return;
            }
    }

    public String devTagReplaceLabel() {
        return tgRep == null ? null : tgRep.getMessage().getString();
    }

    public boolean devTagReplaceEnabled() {
        return tgRep != null && tgRep.active;
    }

    /** Presses Replace in recipes (first press counts, second writes). */
    public void devTagReplace() {
        if (tgRep != null && tgRep.active)
            tgRep.onPress();
    }

    public int devTagRepCount() {
        return tgRepArmed() ? tgRepCount : -1;
    }

    public String devTagText() {
        return tgTag;
    }

    public void devTagView(boolean suggest) {
        tgSuggest = suggest;
        tgRScroll = 0;
        rebuildWidgets();
    }

    /** Clicks the suggestion row's checkbox (the row, left of its button); false when it is not listed. */
    public boolean devTagCheck(String item) {
        List<JsonObject> rows = tgRows("suggestions");

        for (int i = 0; i < rows.size(); i++)
            if (str(rows.get(i), "item", "").equals(item)) {
                tgSuggest = true;
                tgRScroll = Math.max(0, Math.min(i, rows.size() - tgRightVisible()));
                return clickTags(tgRx + 4, tgRTop + (i - tgRScroll) * TAG_ROW + 8);
            }

        return false;
    }

    public int devTagCheckedCount() {
        return tgCheckedAddable().size();
    }

    public boolean devTagChecked(String item) {
        return tgChecked.contains(item);
    }

    public String devTagAddLabel() {
        return tgAdd == null ? null : tgAdd.getMessage().getString();
    }

    public boolean devTagAddEnabled() {
        return tgAdd != null && tgAdd.active;
    }

    public void devTagAdd() {
        if (tgAdd != null && tgAdd.active)
            tgAdd.onPress();
    }

    public String devTagAllLabel() {
        return tgAll == null ? null : tgAll.getMessage().getString();
    }

    public void devTagAddAll() {
        if (tgAll != null && tgAll.active)
            tgAll.onPress();
    }

    /** Clicks the row's own Add / Remove button in the right list (needs the matching view); false when the item is not listed. */
    public boolean devTagRowButton(String item) {
        List<JsonObject> rows = tgRows(tgSuggest ? "suggestions" : "members");

        for (int i = 0; i < rows.size(); i++)
            if (str(rows.get(i), "item", "").equals(item)) {
                tgRScroll = Math.max(0, Math.min(i, rows.size() - tgRightVisible()));
                int[] bt = tgRightButton(i - tgRScroll);
                return clickTags(bt[0] + 3, bt[1] + 3);
            }

        return false;
    }

    public boolean devTagUndoActive() {
        for (var c : children())
            if (c instanceof Button b && b.getMessage().getString().equals("Undo"))
                return b.active;

        return false;
    }

    /** Presses the Undo button. */
    public boolean devTagUndo() {
        for (var c : children())
            if (c instanceof Button b && b.getMessage().getString().equals("Undo") && b.active) {
                b.onPress();
                return true;
            }

        return false;
    }

    public boolean devTagSetTarget(String id) {
        JsonArray t = tgTargets();

        for (int i = 0; i < t.size(); i++)
            if (str(t.get(i).getAsJsonObject(), "id", "").equals(id)) {
                tgOut = i;
                pickedTarget = id;
                rebuildWidgets();
                return true;
            }

        return false;
    }

    /** Hovers the first right-list row's name (or the left list's); false when the list is empty. */
    public boolean devHoverTags(boolean right) {
        if (right ? tgRows(tgSuggest ? "suggestions" : "members").isEmpty() : tgLeftRows().isEmpty())
            return false;

        devHover(right ? tgRx + 40 : px + 40, (right ? tgRTop : tgLTop) + 5);
        return true;
    }

    public void devAutoReload(boolean on) {
        autoReload = on;
        rebuildWidgets();
    }

    public boolean devUnreloaded() {
        return unreloaded;
    }

    public void devReloadNow() {
        if (reloadButton != null && reloadButton.active)
            reloadButton.onPress();
    }

    public String devReloadLabel() {
        return reloadButton == null ? null : reloadButton.getMessage().getString();
    }

    /** Widgets that stick out of the screen, overlap each other, or labels wider than their button. */
    public boolean devPressNav(String name) {
        for (var c : children())
            if (c instanceof Button b && b instanceof WorkbenchNavButton && b.getMessage().getString().equals(name)) {
                b.onPress();
                return true;
            }

        return false;
    }

    /** True for the frame's own widgets (sidebar, item grid, context column), which sit outside every tab. */
    public boolean devFrameWidget(Object widget) {
        return widget instanceof WorkbenchNavButton || widget == grid || widget == gridSearch || widget == context;
    }

    public List<String> devLayoutProblems() {
        List<String> out = new ArrayList<>();
        var widgets = children().stream().filter(c -> c instanceof net.minecraft.client.gui.components.AbstractWidget)
                .map(c -> (net.minecraft.client.gui.components.AbstractWidget) c).toList();

        for (int i = 0; i < widgets.size(); i++) {
            var a = widgets.get(i);

            if (a.getX() < 0 || a.getY() < 0 || a.getX() + a.getWidth() > width || a.getY() + a.getHeight() > height)
                out.add("off screen: " + a.getMessage().getString() + " " + a.getRectangle());

            if (a instanceof Button && !(a instanceof WorkbenchNavButton) && !(a instanceof KitIconButton) && font.width(a.getMessage()) > a.getWidth() - 4)
                out.add("label cut: " + a.getMessage().getString() + " (" + font.width(a.getMessage()) + " > " + (a.getWidth() - 4) + ")");

            for (int j = i + 1; j < widgets.size(); j++) {
                var b = widgets.get(j);

                if (a.getRectangle().overlaps(b.getRectangle()))
                    out.add("overlap: " + a.getMessage().getString() + " / " + b.getMessage().getString());
            }
        }

        if (tab == TAB_CROP && contentTop + 14 + (drops == Drops.LIST ? DROP_HEAD + ROW * (4 + shownDropRows()) : ROW * 4) > contentBottom + 2)
            out.add("crop form taller than the screen");

        if (display != null && display.popover.isOpen()) {
            var pop = display.popover;
            if (pop.getX() < 0 || pop.getY() < 0 || pop.getX() + pop.getWidth() > width || pop.getY() + pop.getHeight() > height)
                out.add("display popover off screen");
        }

        return out;
    }
}
