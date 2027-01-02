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
    private static final int MISSING_ROW = 20;
    private static final String[] MODES = {"item", "search", "changed", "added", "removed"};
    private static final String[] MODE_LABELS = {"Item", "All", "Changed", "Added", "Removed"};
    private static final int LIST_ROW = 20;
    private static final int ROW = 22;
    private static final int DROP_ROWS = 4;
    private static final int CROP_MAIN = 0, CROP_GROWTH = 1, CROP_FILES = 2, CROP_PREVIEW = 3;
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
    private int px, pw, top, contentTop, contentBottom;
    /** Height of the tool row and of the bottom bar's buttons. */
    private static final int BAR = 18;
    /** Under the tool row; the rows of a full-width well, inside its edge; where the recipe's two info lines end. */
    private int bodyTop, lx, lw;
    private int actionBarY, bottomRightW, bottomLeftW, globalLeft, headerIconX = -1;
    /** Width of the picked item's name beside its icon in the header; 0 when there is no room for it. */
    private int headerNameW;
    /** Where the header ends and the sidebar begins ({@link #contentTop} is lower on a page with a panel). */
    private int navTop;
    /** The page panel of a simplified page, see {@link #pageFrame}. */
    private int panelX, panelY, panelW, panelH;
    /** A small window: one title line and tighter rows. */
    private boolean compact;
    /** The open dropdown of the page, if any. */
    private io.github.watdafawx.foxui.KitPopover menu;
    /** Inspect: the full two-column listing instead of the summary. */
    private boolean inspectAll;
    private int cropView = CROP_MAIN;
    /** Drop rows opened with "+ Add drop", on top of the filled ones. */
    private int dropAdded;
    /** Recipes: the id, source and JSON of the recipe instead of the list and its picture. */
    private boolean recipeCode;
    /** Tags: the view that names the target tag. ({@link #tgSuggest} is the view that reviews suggestions.) */
    private boolean tgNaming;
    private int tgLBottom, tgRBottom, tgLiveY, tgChipY;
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
        dropAdded = 0;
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
        bottomLeftW = 0;
        menu = null;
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
        tgRep = null;
        tgPickBtn = null;

        // A window too small for a grid column shows the grid instead of the tab while "Items" is on.
        if (gridW == 0 && gridOpen) {
            initGrid(px, pw);
            return;
        }

        if (simpleTab())
            pageFrame();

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

    private static final int CROP_LABEL = 66;

    private int cropPitch() {
        return compact ? 20 : 26;
    }

    /** Right edge of the form's fields; the side buttons start 8 px further. */
    private int cropFieldW() {
        return Math.min(236, pw - CROP_LABEL - 102);
    }

    private int cropRowY(int row) {
        // A little air above the drops where there is room.
        return contentTop + 2 + row * cropPitch() + (!compact && row >= 3 ? 4 : 0);
    }

    private int dropRowCount() {
        int used = 1;

        for (int r = 0; r < DROP_ROWS; r++)
            if (!dropRows[r][0].isBlank())
                used = r + 1;

        return Math.min(DROP_ROWS, Math.max(used, dropAdded));
    }

    private int dropRowY(int row) {
        return cropRowY(4) + row * (compact ? 20 : 22);
    }

    private void removeDrop(int row) {
        int count = dropRowCount();

        for (int r = row; r < DROP_ROWS - 1; r++)
            System.arraycopy(dropRows[r + 1], 0, dropRows[r], 0, 3);

        dropRows[DROP_ROWS - 1][0] = "";
        dropRows[DROP_ROWS - 1][1] = "";
        dropRows[DROP_ROWS - 1][2] = "";
        dropAdded = count - 1;
        rebuildWidgets();
    }

    private void pickItemInto(String title, String current, java.util.function.Consumer<String> set) {
        var options = new dev.watdafawx.foxstweaks.client.datawb.ItemPickerScreen.Options(title, false, false, false, false, false);
        var start = dev.watdafawx.foxstweaks.client.datawb.ItemPickerScreen.Choice.of(current.isBlank() ? null : current, null, 1, 1);
        minecraft.setScreen(new dev.watdafawx.foxstweaks.client.datawb.ItemPickerScreen(this, this, options, start, choice -> {
            if (choice.item() != null)
                set.accept(choice.item());

            rebuildWidgets();
        }));
    }

    /** The block an item places; an item that places none still names a block of the same id (wheat). */
    private void pickedBlock(String item) {
        ResourceLocation rl = ResourceLocation.tryParse(item);

        if (rl != null && BuiltInRegistries.ITEM.get(rl) instanceof net.minecraft.world.item.BlockItem place)
            block = BuiltInRegistries.BLOCK.getKey(place.getBlock()).toString();
        else if (rl != null && BuiltInRegistries.BLOCK.containsKey(rl))
            block = item;
        else
            setStatus(item + " places no block: type the block's id.", false);
    }

    /** A chance of 0 to 1 as it is shown, in percent. */
    private static String percent(String chance) {
        try {
            return new java.math.BigDecimal(chance.trim()).movePointRight(2).setScale(4, java.math.RoundingMode.HALF_UP)
                    .stripTrailingZeros().toPlainString() + "%";
        } catch (NumberFormatException e) {
            return chance;
        }
    }

    /** What was typed as a percentage, back to 0 to 1; anything else is kept so that Save can complain about it. */
    private static String fromPercent(String typed) {
        String t = typed.trim();

        if (t.endsWith("%"))
            t = t.substring(0, t.length() - 1).trim();

        try {
            return new java.math.BigDecimal(t).movePointLeft(2).stripTrailingZeros().toPlainString();
        } catch (NumberFormatException e) {
            return typed;
        }
    }

    private void cropSubView(int view) {
        cropView = view;
        infoScroll = 0;
        rebuildWidgets();
    }

    private void initCrop() {
        saveButton = null;
        deleteButton = null;

        if (botany() == null || base == null)
            return;

        initCropBar();
        int fx = px + CROP_LABEL, fw = cropFieldW();
        int sx = fx + fw + 8, sw = Math.min(100, px + pw - sx);

        if (cropView != CROP_MAIN) {
            button("< Back", px, contentTop, 48, "Back to the crop", () -> cropSubView(CROP_MAIN));

            if (cropView == CROP_GROWTH) {
                addRenderableWidget(box(fx, cropRowY(1), 56, light, v -> light = v, "0"));
                addRenderableWidget(box(fx, cropRowY(2), 56, yield, v -> yield = v, "1"));
            }

            if (cropView == CROP_FILES) {
                Button reset = button("Reset", px + pw - 170, contentTop, 60, "Discard edits", () -> {
                    loadEditor();
                    rebuildWidgets();
                });
                reset.active = !waiting;
                deleteButton = button("Delete file", px + pw - 106, contentTop, 106,
                        "Remove this file from the selected output and reload (the mod's own crop comes back)", this::delete);
                boolean permitted = data != null && data.has("permitted") && data.get("permitted").getAsBoolean();
                deleteButton.active = permitted && !waiting && fileInTarget();
            }

            return;
        }

        addRenderableWidget(box(fx, cropRowY(0), fw, block, v -> block = v, "block id"));
        button("Pick block", sx, cropRowY(0), sw, "Pick the block from its item", () -> pickItemInto("Grows into", block, this::pickedBlock));

        List<String> soils = new ArrayList<>();
        int keep = soil;

        for (int i = 0; i < soilOptions.size(); i++) {
            soil = i;
            soils.add(soilLabel());
        }

        soil = keep;
        dropdown(fx, cropRowY(1), fw, soilLabel(), "Soil the seed accepts. Tags from botanypots:soil/*", soils, soil, i -> {
            soil = i;
            rebuildWidgets();
        });
        addRenderableWidget(box(fx, cropRowY(2), 56, grow, v -> grow = v, "s"));
        button("Light & yield >", sx, cropRowY(2), sw, "Light level and yield of the crop", () -> cropSubView(CROP_GROWTH));

        Drops[] modes = canKeepDrops ? Drops.values() : new Drops[]{Drops.AUTO, Drops.LIST};
        List<String> dropModes = new ArrayList<>();
        Drops now = drops;

        for (Drops m : modes) {
            drops = m;
            dropModes.add(dropsLabel());
        }

        drops = now;
        dropdown(fx, cropRowY(3), Math.min(132, fw), dropsLabel(), "Auto = the block's own loot when fully grown. List = items you pick.",
                dropModes, List.of(modes).indexOf(drops), i -> {
                    drops = modes[i];
                    rebuildWidgets();
                });
        button("Use block drops", sx, cropRowY(3), sw, "Drop what the block drops when fully grown", () -> {
            drops = Drops.AUTO;
            rebuildWidgets();
        }).active = drops != Drops.AUTO;

        int shown = drops == Drops.LIST ? dropRowCount() : 0;

        for (int r = 0; r < shown; r++) {
            final int row = r;
            int y = dropRowY(r);
            String item = dropRows[r][0];
            int[] c = dropColumns();
            button(item.isBlank() ? "Pick item" : itemName(item), px + 20, y, c[0] - px - 24, item.isBlank() ? "Pick the dropped item" : item,
                    () -> pickItemInto("Dropped item", dropRows[row][0], v -> dropRows[row][0] = v));
            addRenderableWidget(box(c[1], y, 30, dropRows[r][1], v -> dropRows[row][1] = v, "n"));
            EditBox chance = box(c[3], y, 44, percent(dropRows[r][2]), v -> dropRows[row][2] = fromPercent(v), "100%");
            chance.setTooltip(tooltip("Chance of this drop, in percent"));
            addRenderableWidget(chance);
            button("X", px + pw - 20, y, 20, "Take this drop out", () -> removeDrop(row));
        }

        // Under the drop rows.
        int y = drops == Drops.LIST ? dropRowY(shown) : cropRowY(4);
        int x = px;

        if (drops == Drops.LIST) {
            Button add = button("+ Add drop", x, y, 74, "Another drop row (four at most)", () -> {
                dropAdded = dropRowCount() + 1;
                rebuildWidgets();
            });
            add.active = shown < DROP_ROWS;
            x += 76;
        }

        button("Preview drops", x, y, 84, "Preview what this block drops when fully grown", () -> {
            if (block.isBlank()) {
                setStatus("Set what it grows into first.", false);
                return;
            }

            requestPreview();
            cropSubView(CROP_PREVIEW);
        });
        button("Files & reset...", px + pw - 100, y, 100, "Where the crop is written, Reset and Delete file", () -> cropSubView(CROP_FILES));
    }

    /** Of a drop row: where "Count", its box, "Chance" and its box start. */
    private int[] dropColumns() {
        int chance = px + pw - 20 - 4 - 44;
        int chanceLabel = chance - font.width("Chance") - 4;
        int count = chanceLabel - 36;
        return new int[]{count - font.width("Count") - 4, count, chanceLabel, chance};
    }

    /** Output on the left, Save on the right: on the crop page and all its sub-views. */
    private void initCropBar() {
        boolean permitted = data != null && data.has("permitted") && data.get("permitted").getAsBoolean();

        if (!targets().isEmpty()) {
            outputDropdown(px, actionBarY, 76, targets(), currentTarget(), targetHint().replace(" Click to change.", ""), i -> {
                target = i;
                pickedTarget = str(targets().get(target).getAsJsonObject(), "id", null);
                rebuildWidgets();
            });
            bottomLeftW = 82;
        }

        saveButton = WorkbenchLook.primary(button("Save & reload", px + pw - 96, actionBarY, 96,
                permitted ? null : "Needs op (permission level from the server config)", this::save));
        saveButton.active = permitted && !waiting;
        bottomRightW = 100;
    }


    /** The first of these hints that fits in the box; the last one when none does. */
    private String hintFor(EditBox box, String... hints) {
        for (String hint : hints)
            if (font.width(hint) <= box.getWidth() - 8)
                return hint;

        return hints[hints.length - 1];
    }

    /** Drop rows that fit under the form at this GUI scale (block, soil, grow, drops = 4 rows besides + section header). */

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

        if (tab != t) {
            clearStatus();
            inspectAll = false;
            cropView = CROP_MAIN;
            recipeCode = false;
            tgNaming = false;
            tgSuggest = false;
        }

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
        else {
            // Applied but not written: show the JSON that now differs.
            recipeCode = true;
            rebuildWidgets();
        }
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
        recipeCode = true;
        setStatus("New recipe: edit the JSON and the id, then Save.", true);
        rebuildWidgets();
    }

    private void initRecipes() {
        int split = Math.max(132, Math.min(230, (int) (pw * 0.46)));
        listX = lx;
        listW = split - 4;
        rx = px + split + 6;
        rw = pw - split - 6;
        listTop = bodyTop + 2;

        if (recipeCode)
            initRecipeCode();
        else
            initRecipeList();
    }

    private void initRecipeList() {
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
        boolean item = mode.equals("item");
        Button scope = dropdown(0, 0, cycleW("", "All recipes"), item ? "This item" : "All recipes",
                "This item: recipes making or using the inspected item. All recipes: every recipe (filtered by the search box).",
                List.of("This item", "All recipes"), item ? 0 : 1, i -> setMode(i == 0 ? "item" : "search"));
        int state = Math.max(0, List.of("changed", "added", "removed").indexOf(mode) + 1);
        List<String> states = List.of("All states", "Changed", "Added", "Removed");
        Button states_ = dropdown(0, 0, cycleW("", "All states"), states.get(state),
                "Changed: a script changed the recipe after loading. Added: no file, made by a script or code. "
                        + "Removed: the file is there but not loaded.",
                states, state, i -> setMode(i == 0 ? mode.equals("item") ? "item" : "search" : MODES[i + 1]));
        Button rules = button("Rules", 0, 0, fitW("Rules"), "Removal rules: remove every recipe by output, input, type, mod or id",
                () -> minecraft.setScreen(new dev.watdafawx.foxstweaks.client.datawb.RemovalRulesScreen(this)));
        Button fresh = button("+ New", 0, 0, fitW("+ New"), "New recipe: copy one of any recipe type and edit it visually",
                () -> minecraft.setScreen(new dev.watdafawx.foxstweaks.client.datawb.RecipeTemplateScreen(this)));
        placeTools(search, scope, states_, rules, fresh);
        addRenderableWidget(search);
        search.setHint(Component.literal(hintFor(search, "search recipes...", "search id, type", "search")).withStyle(ChatFormatting.DARK_GRAY));

        // The picked recipe's actions, under its picture.
        boolean permitted = rPermitted();
        int bx = rx + 6, bw = (rw - 14) / 2;
        int y = recipeButtonsY();
        Button visual = WorkbenchLook.primary(button("Edit visually", bx, y, bw,
                "Edit this recipe on its slot layout (click a slot to change it)", this::openStudio));
        visual.active = studioJson() != null;
        button("Code & files", bx + bw + 2, y, bw, "The recipe's id and JSON, the live and file versions, and where it is written", () -> {
            recipeCode = true;
            rebuildWidgets();
        });
        y += BAR + 3;
        Button undo = button("Undo", bx, y, bw, "Drop your own edit of this id from " + rTargetLabel() + " and reload",
                () -> recipeAction(DataWorkbenchNetwork.UNDO_RECIPE));
        undo.active = permitted && !waiting && rEditedHere();
        Button remove = button("Remove", bx + bw + 2, y, bw, "Remove this recipe from the game (undo brings it back)",
                () -> recipeAction(DataWorkbenchNetwork.REMOVE_RECIPE));
        remove.active = permitted && !waiting && recipe != null && recipe.has("live") && recipeIdField.trim().equals(selectedId);

        Button save = WorkbenchLook.primary(button("Save changes", px + pw - 96, actionBarY, 96, permitted
                ? "Save the recipe under its id to " + rTargetLabel() + " and reload. Code & files changes the id or the output."
                : "Needs op (permission level from the server config)", () -> recipeAction(DataWorkbenchNetwork.SAVE_RECIPE)));
        save.active = permitted && !waiting && !recipeText.isBlank();
        bottomRightW = 100;
    }

    private int recipeButtonsY() {
        return listTop + (compact ? 85 : 98);
    }

    private void initRecipeCode() {
        button("< Back", px, contentTop, 48, "Back to the recipe list", () -> {
            recipeCode = false;
            rebuildWidgets();
        });
        int liveW = fitW("Live"), fileW = fitW("File");
        EditBox idBox = new KitEditBox(WorkbenchLook::theme, font, px + 50, contentTop, pw - 50 - liveW - fileW - 4, BAR, Component.literal("Recipe id"));
        idBox.setMaxLength(200);
        idBox.setValue(recipeIdField);
        idBox.moveCursorToStart(false);
        idBox.setHint(Component.literal("recipe id").withStyle(ChatFormatting.DARK_GRAY));
        idBox.setResponder(v -> recipeIdField = v);
        addRenderableWidget(idBox);
        Button live = button("Live", px + pw - fileW - 2 - liveW, contentTop, liveW, "Load the recipe as the game has it now (after scripts)", () -> {
            recipeText = str(recipe, "live", recipeText);
            rebuildWidgets();
        });
        Button orig = button("File", px + pw - fileW, contentTop, fileW, "Load the recipe file as the mod or datapack wrote it (before scripts)", () -> {
            recipeText = str(recipe, "original", recipeText);
            rebuildWidgets();
        });
        live.active = recipe != null && recipe.has("live");
        orig.active = recipe != null && recipe.has("original");

        scriptsY = contentTop + 22;
        int ry = scriptsY + 11;
        recipeBox = new WorkbenchTextBox(font, px, ry, pw - WorkbenchTextBox.BAR, Math.max(30, contentBottom - ry),
                Component.literal("Pick a recipe on the left, or + New"), Component.literal("Recipe JSON"));
        // No setCharacterLimit: with one the box draws an "n/limit" counter under itself, over the Save row. Size is checked on send.
        recipeBox.setValue(recipeText);
        ((WorkbenchTextBox) recipeBox).showStart();
        recipeBox.setValueListener(v -> recipeText = v);
        addRenderableWidget(recipeBox);

        boolean permitted = rPermitted();
        outputDropdown(px, actionBarY, 76, rTargets(), rCurrentTarget(), rTargetHint().replace(" Click to change.", ""), i -> {
            rTarget = i;
            rebuildWidgets();
        });
        bottomLeftW = 82;
        Button save = WorkbenchLook.primary(button("Save", px + pw - 60, actionBarY, 60, permitted
                ? "Save the JSON under the id above to the selected output and reload. A new id adds a recipe."
                : "Needs op (permission level from the server config)", () -> recipeAction(DataWorkbenchNetwork.SAVE_RECIPE)));
        save.active = permitted && !waiting && !recipeText.isBlank();
        bottomRightW = 64;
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
        return contentBottom;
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

    private Tip recipeLegend() {
        return new Tip().title("Recipe list", 0xFFFFFF)
                .note("Grouped by mod; click a header to fold it.", 0x9AA3B0).gap()
                .note("Changed: a script changed it", originColor("changed"))
                .note("Added: made by a script or code, no file", originColor("added"))
                .note("Removed: a script removed it", originColor("removed"))
                .note("Off: the file's conditions are off", originColor("disabled"))
                .note("Yours: your own edit (KubeJS output)", 0xFFD060)
                .note("Under the name: the mod of a plain recipe from a mod or datapack", 0xD0D0D0);
    }

    private void renderRecipes(GuiGraphics g, int mouseX, int mouseY) {
        JsonArray rows = listRows();

        if (recipeCode) {
            renderRecipeScripts(g, mouseX, mouseY, px, scriptsY, pw);
            return;
        }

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
            int tx = listX + 20, tw = right - tx - 1;
            String name = result.isEmpty() ? DataWorkbenchNames.recipeName(id) : DataWorkbenchNames.itemName(result);
            WorkbenchUi.text(g, font, fit(name, tw), tx, y + 2, origin.equals("removed") || origin.equals("disabled") ? 0xC08080 : 0xFFFFFF);
            WorkbenchUi.text(g, font, fit(on.isEmpty() ? DataWorkbenchNames.mod(DataWorkbenchNames.namespace(id)) : on, tw), tx, y + 11,
                    on.isEmpty() ? 0x8A93A0 : originColor(origin));

            if (over)
                hover = recipeTip(r);
        }

        Tip side = renderRecipeCard(g, mouseX, mouseY);

        if (side != null)
            hover = side;

        if (hover != null)
            drawTip(g, hover, mouseX, mouseY);
    }

    /** The picked recipe: name, type and source, and a picture of what goes in and comes out. */
    private Tip renderRecipeCard(GuiGraphics g, int mouseX, int mouseY) {
        WorkbenchLook.card(g, rx, listTop, px + pw, contentBottom);
        int x = rx + 6, w = rw - 12;
        JsonObject json = studioJson();

        if (recipe == null && !selectedId.isEmpty() && waiting) {
            WorkbenchUi.text(g, font, fit("Loading " + selectedId + "...", w), x, listTop + 5, 0xA0A0A0);
            return null;
        }

        if (recipe == null && recipeText.isBlank()) {
            WorkbenchUi.text(g, font, fit("Pick a recipe on the left.", w), x, listTop + 5, 0xA0A0A0);
            return null;
        }

        Tip hover = null;
        String origin = recipe == null ? "" : str(recipe, "origin", "unknown");
        String rid = recipe == null ? recipeIdField : str(recipe, "id", "");
        String result = "";

        for (JsonElement e : listRows())
            if (str(e.getAsJsonObject(), "id", "").equals(rid))
                result = str(e.getAsJsonObject(), "result", "");

        String name = recipe == null ? "New recipe" : result.isEmpty() ? DataWorkbenchNames.recipeName(rid) : DataWorkbenchNames.itemName(result);
        String on = DataWorkbenchNames.originName(origin);
        int right = px + pw - 6;

        if (!on.isEmpty())
            right = tag(g, on, right, listTop + 4, originColor(origin)) - 3;

        WorkbenchUi.text(g, font, fit(name, right - x), x, listTop + 5, 0xFFFFFF);
        String type = json == null ? "" : DataWorkbenchNames.recipeType(str(json, "type", "?"));
        String from = recipe == null ? "" : "  /  " + DataWorkbenchNames.source(str(recipe, "source", ""));
        WorkbenchUi.text(g, font, fit(type + from, w), x, listTop + 15, 0x9AA3B0);

        if (mouseX >= x && mouseX < px + pw && mouseY >= listTop && mouseY < listTop + 25)
            hover = new Tip().title(name, 0xFFFFFF).field("Recipe", type)
                    .field("From", recipe == null ? "" : DataWorkbenchNames.source(str(recipe, "source", "")))
                    .note(recipe == null ? "" : originText(origin, ""), originColor(origin)).gap().id(rid);

        if (json != null) {
            int pictureW = dev.watdafawx.foxstweaks.client.datawb.RecipePreview.WIDTH;
            dev.watdafawx.foxstweaks.client.datawb.RecipePreview.draw(g, font, json, x + Math.max(0, (w - pictureW) / 2), listTop + (compact ? 27 : 32));
        }
        else
            WorkbenchUi.text(g, font, fit("The JSON does not parse: see Code & files.", w), x, listTop + 40, WorkbenchUi.ERROR);

        int sy = recipeButtonsY() + 2 * BAR + 6;

        if (recipe != null && sy + 9 <= contentBottom) {
            Tip scripts = renderRecipeScripts(g, mouseX, mouseY, x, sy, w);

            if (scripts != null)
                return scripts;
        }

        return hover;
    }

    /** Which KubeJS lines name the picked recipe; draws its own tooltip in the code view, and returns it. */
    private Tip renderRecipeScripts(GuiGraphics g, int mouseX, int mouseY, int x, int y, int w) {
        if (recipe == null)
            return null;

        JsonArray hits = recipe.has("scripts") ? recipe.getAsJsonArray("scripts") : new JsonArray();
        String line;

        if (hits.isEmpty())
            line = "No KubeJS script names this id.";
        else {
            JsonObject h = hits.get(0).getAsJsonObject();
            line = "Script: " + str(h, "file", "") + ":" + str(h, "line", "") + (hits.size() > 1 ? "  (+" + (hits.size() - 1) + ", hover)" : "  (hover)");
        }

        WorkbenchUi.text(g, font, fit(line, w), x, y, hits.isEmpty() ? 0x808080 : 0xFFD060);

        if (hits.isEmpty() || mouseX < x || mouseX >= x + w || mouseY < y || mouseY >= y + 9)
            return null;

        Tip t = new Tip().title("KubeJS lines naming this recipe", 0xFFD060);

        for (JsonElement e : hits) {
            JsonObject h = e.getAsJsonObject();

            if (h.has("more"))
                t.note("... and " + h.get("more").getAsInt() + " more", 0x9AA3B0);
            else
                t.gap().note(str(h, "file", "") + ", line " + str(h, "line", ""), 0xA0C8FF).id(str(h, "text", "").trim());
        }

        if (recipeCode)
            drawTip(g, t, mouseX, mouseY);

        return t;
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
        Button scope = dropdown(0, 0, cycleW("", "Any item"), mkAny() ? "Any item" : "Plants",
                "Plants: Botany Pots crop inputs and the seed, crop, sapling, flower and mushroom tags. Any item: every item in the game.",
                List.of("Plants", "Any item"), mkAny() ? 1 : 0, i -> {
                    marketScope = i == 1 ? "any" : "plants";

                    if (!mkAny() && marketMode.equals("all"))
                        marketMode = "unsold";

                    market = null;
                    mkScroll = 0;
                    mkLimit = MARKET_PAGE;
                    mkArmedUntil = 0;
                    marketPrefill();
                    rebuildWidgets();
                });
        List<String> modeValues = mkAny() ? List.of("unsold", "all", "sold") : List.of("unsold", "sold");
        List<String> modeNames = mkAny() ? List.of("Unsold", "All", "Sold") : List.of("Unsold", "Sold");
        int modeAt = Math.max(0, modeValues.indexOf(marketMode));
        Button modes = dropdown(0, 0, cycleW("", "Unsold"), modeNames.get(modeAt),
                "Unsold: what the market does not sell yet. Sold: what it sells now. All (any item): both, unsold first.",
                modeNames, modeAt, i -> {
                    marketMode = modeValues.get(i);
                    market = null;
                    mkScroll = 0;
                    mkLimit = MARKET_PAGE;
                    mkArmedUntil = 0;
                    rebuildWidgets();
                });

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
        JsonObject t = mkCurrentTarget();
        Button out = outputDropdown(0, 0, cycleW("", "Datapack"), mkTargets(), t,
                t == null ? "" : "Save to " + str(t, "label", "") + ": " + str(t, "hint", ""), i -> {
                    mkTarget = i;
                    JsonObject nt = mkCurrentTarget();
                    pickedTarget = nt == null ? null : str(nt, "id", null);
                    rebuildWidgets();
                });
        placeTools(search, scope, modes, mkHeld, refresh, out);
        addRenderableWidget(search);
        addRenderableWidget(mkHeld);
        addRenderableWidget(refresh);
        search.setHint(Component.literal(hintFor(search, "filter by name or id", "name or id")).withStyle(ChatFormatting.DARK_GRAY));

        // Second row, in its own box: what new entries cost and what they are filed under.
        int y = bodyTop + 3;
        EditBox pay = new KitEditBox(WorkbenchLook::theme, font, marketPayX(), y, marketPayW(), BAR, Component.literal("Payment item"));
        pay.setMaxLength(100);
        pay.setValue(marketPay);
        pay.setHint(Component.literal("payment item").withStyle(ChatFormatting.DARK_GRAY));
        pay.setResponder(v -> marketPay = v);
        pay.setTooltip(tooltip("What a player pays, e.g. minecraft:emerald"));
        addRenderableWidget(pay);
        EditBox count = new KitEditBox(WorkbenchLook::theme, font, marketPayX() + marketPayW() + 3, y, 24, BAR, Component.literal("Price count"));
        count.setMaxLength(2);
        count.setFilter(v -> v.isEmpty() || v.matches("\\d{1,2}"));
        count.setValue(Integer.toString(marketCount));
        count.setResponder(v -> {
            if (!v.isEmpty())
                marketCount = Math.max(1, Math.min(64, Integer.parseInt(v)));
        });
        count.setTooltip(tooltip("How many payment items one purchase costs (1 to 64)"));
        addRenderableWidget(count);

        List<String> cats = marketCategories();
        int ci = Math.max(0, cats.indexOf(marketCat));
        List<String> catNames = cats.stream().map(DataWorkbenchScreen::catName).toList();
        int cx = marketPayX() + marketPayW() + 3 + 24 + font.width("Category") + 12;
        dropdown(cx, y, Math.min(120, px + pw - 3 - cx), catNames.get(ci),
                "Market category for new entries. Auto: saplings in Saplings, flowers in Flowers, mushrooms in Other, the rest in Seeds.",
                catNames, ci, i -> {
                    marketCat = cats.get(i);
                    mkArmedUntil = 0;
                    rebuildWidgets();
                });

        mkListTop = y + BAR + 6;

        // Bottom bar: Add all (N).
        int allW = 96;
        int n = marketAddCount();
        Button addAll = WorkbenchLook.primary(button(mkSold() ? "Add all" : (mkArmed() ? "Confirm (" : "Add all (") + n + ")", px + pw - allW, actionBarY, allW,
                !mkPermitted()
                        ? "Needs op (permission level from the server config)"
                        : mkSold() ? "Switch to Unsold to add items."
                        : "Add every item in the list (what the search shows) to the market with this category and price, then reload once. Click twice to confirm.",
                this::marketAddAllClicked));
        addAll.active = mkPermitted() && !mkSold() && n > 0 && !waiting && !marketWaiting;
        mkAddAll = addAll;
        mkAddAllW = allW;
        bottomRightW = allW + 4;
    }

    private int marketPayX() {
        return px + 10 + font.width("Price") + 22;
    }

    private int marketPayW() {
        return Math.max(60, Math.min(140, pw - 10 - font.width("Price") - 22 - 27 - font.width("Category") - 12 - 90));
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
    /** The summary's rows, in order; a row whose mod is absent is left out. */
    private enum InfoRow { TAGS, RECIPES, MARKET, SOIL }

    private List<InfoRow> infoRows() {
        List<InfoRow> out = new ArrayList<>(List.of(InfoRow.TAGS, InfoRow.RECIPES));

        if (marketInfo() != null && marketLoaded())
            out.add(InfoRow.MARKET);

        if (botany() != null)
            out.add(InfoRow.SOIL);

        return out;
    }

    private int heroY() {
        return contentTop + (compact ? 0 : 4);
    }

    private int heroH() {
        return compact ? 30 : 44;
    }

    private int infoRowH() {
        return compact ? 27 : 36;
    }

    private int infoRowY(int i) {
        return heroY() + heroH() + (compact ? 2 : 8) + i * (infoRowH() + (compact ? 3 : 5));
    }

    private static final int INFO_BUTTON = 100;

    private void initInspect() {
        int right = px + pw;

        if (data == null || !data.has("item"))
            return;

        if (inspectAll) {
            button("Back", right - 50, actionBarY, 50, "Back to the summary", () -> {
                inspectAll = false;
                rebuildWidgets();
            });
            bottomRightW = 54;
            return;
        }

        WorkbenchLook.primary(button("All details", right - 96, actionBarY, 96,
                "Every tag and block tag, every recipe id, and everything about its pot crop", () -> {
                    inspectAll = true;
                    rebuildWidgets();
                }));
        bottomRightW = 100;

        if (botany() != null)
            WorkbenchLook.primary(button(crops().isEmpty() ? "Set up crop" : "Edit crop", right - INFO_BUTTON - 6, heroY() + (heroH() - BAR) / 2,
                    INFO_BUTTON, "Open the Pot crop page for this item", () -> setTab(TAB_CROP)));

        List<InfoRow> rows = infoRows();

        for (int i = 0; i < rows.size(); i++) {
            int x = right - INFO_BUTTON - 6, y = infoRowY(i) + (infoRowH() - BAR) / 2;

            switch (rows.get(i)) {
                case TAGS -> inspectTagsButton = button("Tags...", x, y, INFO_BUTTON,
                        "Open the Tags tab for this item: see its tags and unify it with the same thing from other mods under one tag.",
                        this::openTagsForInspected);
                case RECIPES -> button("View recipes", x, y, INFO_BUTTON, "The recipes making or using this item", () -> {
                    mode = "item";
                    lastMode = mode;
                    recipeList = null;
                    listWaiting = false;
                    listScroll = 0;
                    setTab(TAB_RECIPES);
                });
                case MARKET -> {
                    JsonObject info = marketInfo();

                    if (info.has("sold") && info.get("sold").getAsBoolean()) {
                        button("Open market", x, y, INFO_BUTTON, "The Farming for Blockheads market", () -> setTab(TAB_MARKET));
                        break;
                    }

                    boolean permitted = data.has("permitted") && data.get("permitted").getAsBoolean();
                    marketAddButton = button("Add to market", x, y, INFO_BUTTON, !permitted
                            ? "Needs op (permission level from the server config)"
                            : "Sell this item in the Farming for Blockheads market. Category, price and output come from the Market tab (Auto, 1 emerald by default).",
                            this::marketAddInspected);
                    marketAddButton.active = permitted && !waiting && currentTarget() != null;
                }
                case SOIL -> button("Pot details", x, y, INFO_BUTTON, "Everything Botany Pots knows about this item", () -> {
                    inspectAll = true;
                    rebuildWidgets();
                });
            }
        }
    }

    private int marketVisible() {
        return Math.max(1, (contentBottom - mkListTop) / MARKET_ROW);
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

        // The price row's box and labels.
        int py = bodyTop + 3;
        WorkbenchLook.card(g, px, py - 3, px + pw, py + BAR + 3);
        WorkbenchUi.text(g, font, "Price", px + 7, py + 5, 0xFFFFFF);
        ResourceLocation payRl = ResourceLocation.tryParse(marketPay.trim());

        if (payRl != null && BuiltInRegistries.ITEM.containsKey(payRl))
            icon(g, payRl.toString(), marketPayX() - 19, py + 1);

        WorkbenchUi.text(g, font, "Category", marketPayX() + marketPayW() + 3 + 24 + 8, py + 5, 0xFFFFFF);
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

            int catX = lx + lw * 52 / 100;

            if (!cat.isEmpty())
                WorkbenchUi.text(g, font, fit(catName(cat), kx - 2 - catX), catX, y + 6, catColor(cat));

            int tx = lx + 21;
            WorkbenchUi.text(g, font, fit(itemName(id), (cat.isEmpty() ? kx : catX) - 4 - tx), tx, y + 6, 0xFFFFFF);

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
    private int tgAddW, tgAllW;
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

        if (cands.isEmpty() || !tgSuggest && !tgNaming)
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
            out.add(new int[]{x, tgChipY, w, 14, i});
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
        tgSuggest = false;
        tgNaming = false;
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
        boolean main = !tgSuggest && !tgNaming;
        tgLeftW = Math.min(190, (int) (pw * 0.42));
        tgRx = main ? px + tgLeftW + 8 : px;
        tgRw = main ? pw - tgLeftW - 8 : pw;
        tgLTop = bodyTop + 2 + (tgItemMode ? 0 : BAR + 3);
        tgLBottom = contentBottom;
        tgLiveY = tgNaming ? bodyTop + 24 : bodyTop + 2;
        tgChipY = tgLiveY + 12;
        tgRTop = main ? bodyTop + 2 + 26 : tgChipY + 19;
        tgRBottom = main ? contentBottom - 52 : contentBottom;

        // The tool row: how to get at tags, which kind, and the ways to name one.
        int x = px;
        Button byItem = button("By item", x, y, fitW("By item"), "By item: the inspected item's tags, and items that look like the same thing.",
                () -> setTagMode(true));
        x += byItem.getWidth() + 2;
        Button byTag = button("By tag", x, y, fitW("By tag"), "By tag: every tag in the game.", () -> setTagMode(false));
        x += byTag.getWidth() + 6;
        WorkbenchLook.picked(byItem, tgItemMode);
        WorkbenchLook.picked(byTag, !tgItemMode);
        Button registry = dropdown(x, y, cycleW("", "Blocks") + 4, tgBlocks ? "Blocks" : "Items",
                "Item tags are what recipes use; block tags are minecraft:mineable/..., c:ores/... and the like.",
                List.of("Items", "Blocks"), tgBlocks ? 1 : 0, i -> {
                    if (i == 1 != tgBlocks)
                        setTagRegistry(i == 1);
                });
        x += registry.getWidth() + 6;
        Button names_ = button("Names & IDs", x, y, fitW("Names & IDs"), "Type the tag's id, cycle the names that fit, or let Pick for me choose.",
                () -> tgView(true, false));
        x += names_.getWidth() + 2;
        int newW = Math.min(fitW("+ New tag"), px + pw - x);
        button("+ New tag", px + pw - newW, y, newW, "Name a new tag", () -> {
            tgTag = "";
            tgDetail = null;
            tgView(true, false);
            requestTagDetail();

            if (devBox("Tag") != null)
                setFocused(devBox("Tag"));
        });

        boolean fileThere = tgDetail != null && flag(tgDetail, "file");
        boolean canWrite = tgPermitted() && !waiting && !tgNorm().isEmpty();

        // Output and Undo on every view of the page.
        JsonObject t = tgCurrentTarget();
        outputDropdown(px, actionBarY, 76, tgTargets(), t, t == null ? "" : "Save to " + str(t, "label", "") + ": " + str(t, "hint", ""), i -> {
            tgOut = i;
            JsonObject nt = tgCurrentTarget();
            pickedTarget = nt == null ? null : str(nt, "id", null);
            rebuildWidgets();
        });
        Button undo = button("Undo", px + 78, actionBarY, 40, !tgPermitted()
                ? "Needs op (permission level from the server config)"
                : "Delete the tag file this workbench wrote for this tag (everything it added or removed), then reload.",
                () -> sendTag(DataWorkbenchNetwork.TAG_UNDO, new JsonObject(), "Removing our tag file"));
        undo.active = canWrite && fileThere;
        bottomLeftW = 122;

        if (tgNaming)
            initTagNaming();
        else if (tgSuggest)
            initTagReview(canWrite);
        else {
            if (!tgItemMode)
                initTagSearch();

            initTagMain(canWrite);
        }
    }

    private void tgView(boolean naming, boolean review) {
        tgNaming = naming;
        tgSuggest = review;
        tgRScroll = 0;
        tgArmedUntil = 0;
        rebuildWidgets();
    }

    private void initTagSearch() {
        EditBox search = new KitEditBox(WorkbenchLook::theme, font, px, bodyTop + 2, tgLeftW, BAR, Component.literal("Search tags"));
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

    /** Under the picked tag's members: review the suggestions, collect items by hand, or use the tag in recipes. */
    private void initTagMain(boolean canWrite) {
        int x = tgRx + 6, w = tgRw - 12;
        int y = contentBottom - 40;
        int bw = (w - 2) / 2;
        WorkbenchLook.primary(button("Review & add...", x, y, bw, "The items that look like the same thing, to check and add", () -> tgView(false, true)));
        button("Pick items", x + bw + 2, y, w - bw - 2, "Collect items in the item grid (Ctrl+click), then add them under it", () -> {
            gridOpen = true;
            rebuildWidgets();
        });
        int nMem = intOr(tgDetail, "membersTotal", 0);
        tgRep = button("Replace in recipes", x, y + BAR + 2, w, !tgPermitted()
                ? "Needs op (permission level from the server config)"
                : tgBlocks ? "Recipes name items: switch to Items to use this."
                : "Rewrite recipes that name one of this tag's members so they accept the tag instead. The first click counts the recipes, the second writes them (Undo per recipe in the Recipes tab).",
                this::tgReplaceClicked);
        tgRep.active = canWrite && !tgBlocks && nMem > 0;
    }

    private void initTagReview(boolean canWrite) {
        int nSug = tgAddable().size();
        int ax = px + pw;
        tgAllW = 54;
        ax -= tgAllW;
        tgAll = button((tgArmed() ? "Confirm (" : "All (") + nSug + ")", ax, actionBarY, tgAllW, !tgPermitted()
                ? "Needs op (permission level from the server config)"
                : "Put every listed suggestion in the tag. Click twice to confirm.", this::tgAddAllClicked);
        tgAll.active = canWrite && nSug > 0;
        tgAddW = 56;
        ax -= tgAddW + 2;
        tgAdd = WorkbenchLook.primary(button("Add (" + tgCheckedAddable().size() + ")", ax, actionBarY, tgAddW, !tgPermitted()
                ? "Needs op (permission level from the server config)"
                : "Put the checked suggestions in the tag (one tag file, then a reload). Click a row to check it.", this::tgAddChecked));
        tgAdd.active = canWrite && !tgCheckedAddable().isEmpty();
        ax -= 46;
        button("< Back", ax, actionBarY, 44, "Back to the tag", () -> tgView(false, false));
        bottomRightW = px + pw - ax + 4;
    }

    private void initTagNaming() {
        int y = bodyTop + 2;
        int nameW = fitW("Names");
        int pickW = fitW("Pick for me");
        EditBox tag = new KitEditBox(WorkbenchLook::theme, font, px, y, pw - nameW - pickW - 4, BAR, Component.literal("Tag"));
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
        tag.setTooltip(tooltip(tgItemMode
                ? "The tag to put the checked items under. Type a new name to create the tag."
                : "The tag to work on. Type a new name to create it."));
        addRenderableWidget(tag);
        tgPickBtn = button("Pick for me", px + pw - nameW - pickW - 2, y, pickW, tgItemMode
                ? "Fills the box with the tag that fits best: one the similar items already share, one named like this item, or the pattern of its own tags. Does nothing when there is no good guess."
                : "Needs By item: a guess comes from the item's own tags and the similar items.", this::tgPickClicked);
        tgPickBtn.active = tgDetail != null && !tgDetail.has("error");
        JsonArray names = tgArr("names");
        Button nameBtn = button("Names", px + pw - nameW, y, nameW, names.isEmpty()
                ? "No tag names to suggest yet."
                : "Tag names that fit these items: existing tags first, then common-tag style names. Click cycles, Shift+click back.", () -> {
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
        });
        nameBtn.active = !names.isEmpty();
        WorkbenchLook.primary(button("Done", px + pw - 50, actionBarY, 50, "Back to the tag", () -> tgView(false, false)));
        bottomRightW = 54;
    }

    /** The rows of the right-hand list: suggestions in the review view, else the members with the inspected item first. */
    private List<JsonObject> tgShownRows() {
        if (tgSuggest)
            return tgRows("suggestions");

        List<JsonObject> rows = new ArrayList<>(tgRows("members"));
        String own = tgItemMode ? tgItemId() : "";

        if (!own.isEmpty())
            rows.sort(java.util.Comparator.comparing(r -> !own.equals(str(r, "item", ""))));

        return rows;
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
        return Math.max(1, (tgLBottom - tgLTop - 10) / TAG_ROW);
    }

    private int tgRightVisible() {
        return Math.max(1, (tgRBottom - tgRTop - 10) / TAG_ROW);
    }


    /** Add / Remove box of a visible right row: {x, y, w, h}. */
    private int[] tgRightButton(int i) {
        int w = 42, h = 14;
        return new int[]{tgRx + tgRw - w - 3, tgRTop + i * TAG_ROW + 3, w, h};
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
            tgAdd.active = tgPermitted() && !waiting && !tgNorm().isEmpty() && !tgCheckedAddable().isEmpty();
        }

        if (tgAll != null) {
            int n = tgAddable().size();
            tgAll.setMessage(Component.literal(fit((tgArmed() ? "Confirm (" : "All (") + n + ")", tgAllW - 6)));
            tgAll.active = tgPermitted() && !waiting && !tgNorm().isEmpty() && n > 0;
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

        if ((tgSuggest || tgNaming) && tgDetail != null && !tgDetail.has("error")) {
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
            WorkbenchUi.text(g, font, shown, tgRx + 1, tgLiveY + 1, liveColor);

            if (!shown.equals(live) && mouseX >= tgRx && mouseX < tgRx + tgRw - undoW && mouseY >= tgLiveY && mouseY < tgLiveY + 10)
                hover = Tip.of(live);

            if (!near.isEmpty() && !flag(ty, "exists") && !tgNorm().isEmpty())
                tgNearRect = new int[]{tgRx, tgLiveY, Math.min(tgRw - undoW, font.width(shown) + 2), 10};

            if (autos > 0) {
                int ux = tgRx + tgRw - undoW + 2;
                boolean uh = mouseX >= ux - 2 && mouseX < tgRx + tgRw && mouseY >= tgLiveY - 1 && mouseY < tgLiveY + 10;
                WorkbenchUi.text(g, font, undoText, ux, tgLiveY + 1, uh ? 0xFFFFFF : 0x9FC8E8);
                WorkbenchUi.fill(g, ux, tgLiveY + 10, ux + font.width(undoText), tgLiveY + 11, uh ? 0xFFFFFFFF : 0xFF9FC8E8);
                tgUndoAutoRect = new int[]{ux - 2, tgLiveY - 1, tgRx + tgRw - ux + 2, 12};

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

        if (tgNaming) {
            note(g, "Type a tag id, pick one of the names that fit, or click a suggestion above. A new name creates the tag.",
                    px, tgRTop + 2, pw, WorkbenchUi.MUTED);

            if (hover != null)
                drawTip(g, hover, mouseX, mouseY);

            return;
        }

        String sel = tgNorm();

        if (!tgSuggest)
            hover = renderTagList(g, mouseX, mouseY, hover);

        // ---- right: members or suggestions ----
        if (!tgSuggest) {
            WorkbenchLook.card(g, tgRx, bodyTop + 2, px + pw, contentBottom);
            int members = intOr(tgDetail, "membersTotal", 0), suggested = tgAddable().size();
            WorkbenchUi.text(g, font, fit(sel.isEmpty() ? "No tag picked" : sel, tgRw - 12), tgRx + 6, bodyTop + 7, 0xFFFFFF);

            if (tgDetail != null && !tgDetail.has("error"))
                WorkbenchUi.text(g, font, fit(members + (members == 1 ? " member" : " members")
                        + (intOr(tgDetail, "removedByUs", 0) > 0 ? ", " + intOr(tgDetail, "removedByUs", 0) + " hidden by us" : ""), tgRw - 12),
                        tgRx + 6, bodyTop + 17, 0x909090);

            WorkbenchLook.divider(g, tgRx + 6, contentBottom - 53, tgRw - 12);
            WorkbenchUi.text(g, font, fit(suggested + (suggested == 1 ? " suggested match" : " suggested matches"), tgRw - 12),
                    tgRx + 6, contentBottom - 50, suggested > 0 ? 0xFFD060 : 0x909090);
        }

        List<JsonObject> rows = tgShownRows();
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
        // Under the members the count is already in the card's title: only a list that scrolls needs to say where it is.
        if (tgSuggest || rows.size() > rv)
            WorkbenchUi.text(g, font, fit(foot, tgRw - 6), tgRx + 3, tgRBottom - 8, 0x808080);

        if (hover != null)
            drawTip(g, hover, mouseX, mouseY);
    }

    /** By item: the inspected item's tags. By tag: every tag. Returns the tooltip to show. */
    private Tip renderTagList(GuiGraphics g, int mouseX, int mouseY, Tip hover) {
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
                WorkbenchLook.pickedRow(g, px, y, px + tgLeftW, y + TAG_ROW);
            else if (rowHover)
                WorkbenchUi.fill(g, px + 1, y, px + tgLeftW - 1, y + TAG_ROW, 0x30FFFFFF);
            else if (i % 2 == 1)
                WorkbenchUi.fill(g, px + 1, y, px + tgLeftW - 1, y + TAG_ROW, 0x14FFFFFF);

            g.renderItem(tagIcon, px + 1, y + 2);
            int right = px + tgLeftW - 2;
            boolean ours = flag(r, "ours");

            if (ours)
                right = tag(g, flag(r, "pending") ? "Not reloaded" : flag(r, "emptied") ? "Emptied" : "Edited", right, y + 1, 0xFFD060) - 2;

            int tx = px + 21;
            WorkbenchUi.text(g, font, fit(DataWorkbenchNames.words(DataWorkbenchNames.path(tag)), right - tx), tx, y + 1, 0xFFFFFF);
            int cnt = intOr(r, "count", 0);
            WorkbenchUi.text(g, font, fit(DataWorkbenchNames.mod(DataWorkbenchNames.namespace(tag)) + "  ·  " + cnt + (cnt == 1 ? " item" : " items"),
                    px + tgLeftW - 2 - tx), tx, y + 10, 0x909090);

            if (hover == null && rowHover) {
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
        WorkbenchUi.text(g, font, fit(lfoot, tgLeftW - 6), px + 3, tgLBottom - 8, 0x808080);

        return hover;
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
        if (!tgSuggest && !tgNaming && mouseX >= px && mouseX < px + tgLeftW && mouseY >= tgLTop && mouseY < tgLTop + tgLeftVisible() * TAG_ROW) {
            int i = (int) ((mouseY - tgLTop) / TAG_ROW);
            List<JsonObject> left = tgLeftRows();

            if (i + tgScroll >= left.size())
                return false;

            String tag = str(left.get(i + tgScroll), "tag", "");

            selectTag(tag);
            return true;
        }

        // Right list.
        if (!tgNaming && mouseX >= tgRx && mouseX < px + pw && mouseY >= tgRTop && mouseY < tgRTop + tgRightVisible() * TAG_ROW) {
            int i = (int) ((mouseY - tgRTop) / TAG_ROW);
            List<JsonObject> rows = tgShownRows();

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

    /** The scan has run and found nothing at all. */
    private boolean brokenClean() {
        return broken != null && !broken.has("error") && broken.has("rows") && broken.getAsJsonArray("rows").isEmpty() && bQuery.isBlank();
    }

    private void initBroken() {
        int y = contentTop;
        EditBox search = new KitEditBox(WorkbenchLook::theme, font, px, y, 60, BAR, Component.literal("Search"));
        search.setMaxLength(100);
        SearchWords.paged(search, "broken", () -> names(rows(broken), "id", "source", "error"));
        search.setValue(bQuery);
        search.setResponder(v -> {
            // Laying the row out moves the cursor, which calls this too: that is not typing, and must not undo Confirm or the scroll.
            if (v.equals(bQuery))
                return;

            bQueryTicks = 8;
            bQuery = v;
            bScroll = 0;
            bArmedUntil = 0;
        });

        JsonObject t = bCurrentTarget();
        Button out = outputDropdown(0, 0, cycleW("", "Datapack"), bTargets(), t, t == null ? ""
                : "Fixes are written to " + str(t, "label", "") + ": " + str(t, "hint", "")
                        + ". A fix is a recipe file at the same id, which replaces the broken one.", i -> {
            bTarget = i;
            JsonObject nt = bCurrentTarget();
            pickedTarget = nt == null ? null : str(nt, "id", null);
            rebuildWidgets();
        });
        Button refresh = button("Refresh", 0, 0, fitW("Refresh"), "Scan again (after a /reload or a pack change)", this::requestBroken);
        refresh.active = !brokenWaiting && !waiting;

        // Fix all only when there is something it could fix.
        int n = brokenFixable(brokenRows());

        if (n > 0) {
            bFixW = fitW("Confirm (" + n + ")") + 12;
            Button fixAll = WorkbenchLook.primary(button((bArmed() ? "Confirm (" : "Fix all (") + n + ")", 0, 0, bFixW, !bPermitted()
                    ? "Needs op (permission level from the server config)"
                    : "Apply the suggested fix of every recipe in the list that has one (repairs and missing-mod guards, never Disable). "
                            + "Click twice to confirm.", this::brokenFixAllClicked));
            fixAll.active = bPermitted() && !waiting && !brokenWaiting;
            bFixAll = fixAll;
            placeTools(search, out, refresh, fixAll);
        }
        else
            placeTools(search, out, refresh);

        addRenderableWidget(search);
        search.setHint(Component.literal(hintFor(search, "filter by id, pack or error", "id, pack or error", "search")).withStyle(ChatFormatting.DARK_GRAY));

        bListTop = y + 24;
        // List on top, the selected recipe's error and fixes below it.
        int listRows = Math.max(3, (contentBottom - bListTop) / BROKEN_ROW / 3);
        bListBottom = bSelected.isEmpty() ? contentBottom : bListTop + listRows * BROKEN_ROW;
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

    private void centred(GuiGraphics g, String text, int cx, int y, int color) {
        WorkbenchUi.text(g, font, text, cx - font.width(text) / 2, y, color);
    }

    private void renderBroken(GuiGraphics g, int mouseX, int mouseY) {
        List<JsonObject> rows = brokenRows();

        if (bFixAll != null) {
            int n = brokenFixable(rows);
            bFixAll.setMessage(Component.literal(fit((bArmed() ? "Confirm (" : "Fix all (") + n + ")", bFixW - 6)));
            bFixAll.active = bPermitted() && n > 0 && !waiting && !brokenWaiting;
        }

        if (brokenClean()) {
            int cx = px + pw / 2, cy = (bListTop + contentBottom) / 2;
            bigIcon(g, new ItemStack(net.minecraft.world.item.Items.EMERALD), cx - 16, cy - 50, 2);
            centred(g, "No broken recipes", cx, cy - 8, WorkbenchUi.GOOD);
            int y = cy + 8;

            for (String line : wrap("Every recipe loaded or was switched off on purpose.", pw - 8))
                centred(g, line, cx, y += 10, WorkbenchUi.MUTED);

            y += 6;

            for (String line : wrap("If a recipe fails, select it here to see the error and suggested fix.", pw - 8))
                centred(g, line, cx, y += 10, WorkbenchUi.MUTED);

            return;
        }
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

        if (!bSelected.isEmpty())
            hover = renderBrokenDetail(g, mouseX, mouseY, bListBottom + 6, hover);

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
        // Top bar: the picked item, then the global controls.
        if (headerIconX >= 0) {
            WorkbenchLook.inset(g, headerIconX, top, headerIconX + 18, top + 18);

            if (!stack.isEmpty())
                g.renderItem(stack, headerIconX + 1, top + 1);

            if (headerNameW > 0)
                WorkbenchUi.text(g, font, fit(stack.getHoverName().getString(), headerNameW), headerIconX + 22, top + 5, WorkbenchUi.panelText(), false);
        }

        WorkbenchLook.verticalDivider(g, globalLeft - 4, top + 1, 16);
        WorkbenchLook.divider(g, margin, navTop - 4, width - margin * 2);
        boolean page = simpleTab() && !picking();

        if (page)
            renderTitle(g, mouseX, mouseY);
        else
            WorkbenchLook.divider(g, px, actionBarY - 4, pw);

        if (reloadButton != null) {
            reloadButton.setMessage(unreloaded ? Component.literal("Reload*").withStyle(ChatFormatting.GOLD) : Component.literal("Reload"));
            reloadButton.active = !waiting;
        }

        if (picking()) {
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

        int sx = px + bottomLeftW;
        int statusW = Math.max(48, pw - bottomLeftW - bottomRightW - 6);
        String line = waiting ? "Working..." : status;

        if (!line.isEmpty()) {
            List<FormattedCharSequence> lines = font.split(Component.literal(line), statusW);
            int sy = lines.size() == 1 ? actionBarY + 5 : actionBarY;

            for (int i = 0; i < Math.min(2, lines.size()); i++)
                WorkbenchUi.text(g, font, lines.get(i), sx, sy + i * 9,
                        WorkbenchUi.statusColor(line, statusOk), false);

            if (lines.size() > 2 && mouseX >= sx && mouseX < sx + statusW && mouseY >= actionBarY && mouseY < actionBarY + BAR)
                drawTip(g, Tip.of(line), mouseX, mouseY);
        }
        else if (page) {
            String foot = footer();
            String shown = fit(foot, statusW);
            WorkbenchUi.text(g, font, shown, sx, actionBarY + 5, WorkbenchUi.MUTED);

            if (mouseX >= sx && mouseX < sx + font.width(shown) && mouseY >= actionBarY && mouseY < actionBarY + BAR) {
                if (tab == TAB_RECIPES)
                    drawTip(g, recipeLegend(), mouseX, mouseY);
                else if (!shown.equals(foot))
                    drawTip(g, Tip.of(foot), mouseX, mouseY);
            }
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

        if (simpleTab() && !picking())
            WorkbenchLook.inset(g, panelX, panelY, panelX + panelW, panelY + panelH);
        else
            WorkbenchLook.verticalDivider(g, margin + railW + 3, navTop - 4, height - 6 - (navTop - 4));

        if (!(gridW == 0 && gridOpen) && panel() != null)
            panel().renderBackground(g);
    }

    /** "Animal Foods, Chicken Food + 3", as many names as fit in {@code w}. */
    private String tagSummary(JsonArray tags, int w) {
        if (tags == null || tags.isEmpty())
            return "It is in no tag.";

        StringBuilder out = new StringBuilder();
        int n = 0;

        for (JsonElement e : tags) {
            String name = DataWorkbenchNames.words(DataWorkbenchNames.path(e.getAsString()));
            String next = n == 0 ? name : out + ", " + name;
            int rest = tags.size() - n - 1;

            if (n > 0 && font.width(next + (rest > 0 ? " + " + rest : "")) > w)
                break;

            out = new StringBuilder(next);
            n++;
        }

        return out + (n < tags.size() ? " + " + (tags.size() - n) : "");
    }

    private Tip potTip() {
        JsonObject b = botany();
        JsonArray crops = crops();
        JsonArray soils = b.has("soils") ? b.getAsJsonArray("soils") : new JsonArray();
        Tip hover = new Tip().title("Botany Pots", 0xFFD080);

        if (b.has("error"))
            hover.note(str(b, "error", ""), WorkbenchUi.ERROR);
        else if (crops.isEmpty())
            hover.note("Crop: none - this item does not grow in a pot. Open the Pot crop page to add one.", 0xFF8080);

        for (JsonElement c : crops)
            hover.note("Crop: " + str(c.getAsJsonObject(), "id", "?") + "  (" + str(c.getAsJsonObject(), "type", "?") + ")" + fileNote(c.getAsJsonObject()), 0xA0E0A0);

        if (crops.size() > 1)
            hover.note(crops.size() + " crops match this item; the pot uses only one of them.", 0xFFC060);

        hover.note(soils.isEmpty() ? "Soil: no" : "Soil: " + join(soils), 0xD0D0D0);
        return hover;
    }

    private void bigIcon(GuiGraphics g, ItemStack icon, int x, int y, int scale) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.renderItem(icon, 0, 0);
        g.pose().popPose();
    }

    private void renderInspect(GuiGraphics g, int mouseX, int mouseY) {
        if (data == null) {
            WorkbenchUi.text(g, font, waiting ? "Loading..." : "Nothing inspected yet.", px + 5, contentTop + 5, WorkbenchUi.MUTED, false);
            return;
        }

        if (!data.has("item"))
            return;

        if (inspectAll) {
            renderInspectAll(g, mouseX, mouseY);
            return;
        }

        Tip hover = null;
        int right = px + pw;

        // The one thing that matters most: does it grow in a pot.
        JsonObject b = botany();
        int hy = heroY(), hh = heroH();
        int icon = compact ? 1 : 2;
        bigIcon(g, stack, px + 4, hy + (hh - 16 * icon) / 2, icon);
        int tx = px + 16 * icon + 16;
        int tw = right - tx - (b == null ? 0 : INFO_BUTTON + 12);
        String head, text;
        int color;

        if (b == null) {
            head = "Botany Pots is not installed";
            text = "Pot crops need the Botany Pots mod.";
            color = WorkbenchUi.MUTED;
        }
        else if (b.has("error")) {
            head = "Botany Pots error";
            text = str(b, "error", "");
            color = WorkbenchUi.ERROR;
        }
        else if (crops().isEmpty()) {
            head = "No pot crop found";
            text = "Botany Pots cannot grow this item yet.";
            color = WorkbenchUi.WARN;
        }
        else {
            JsonObject crop = crops().get(0).getAsJsonObject();
            head = "Grows in a pot";
            text = (crops().size() > 1 ? crops().size() + " crops match: " : "") + DataWorkbenchNames.recipeName(str(crop, "id", "?")) + fileNote(crop);
            color = WorkbenchUi.GOOD;
        }

        WorkbenchUi.text(g, font, fit(head, tw), tx, hy + hh / 2 - 10, color);
        WorkbenchUi.text(g, font, fit(text, tw), tx, hy + hh / 2 + 2, WorkbenchUi.MUTED);

        if (b != null && mouseX >= px && mouseX < tx + tw && mouseY >= hy && mouseY < hy + hh)
            hover = potTip();

        List<InfoRow> rows = infoRows();
        int rh = infoRowH();
        int textW = pw - 30 - INFO_BUTTON - 14;

        for (int i = 0; i < rows.size(); i++) {
            int y = infoRowY(i);
            WorkbenchLook.card(g, px, y, right, y + rh);
            ItemStack rowIcon;
            String title, sub;
            Tip tip = null;

            switch (rows.get(i)) {
                case TAGS -> {
                    JsonArray tags = data.getAsJsonArray("tags");
                    int n = tags == null ? 0 : tags.size();
                    rowIcon = new ItemStack(net.minecraft.world.item.Items.NAME_TAG);
                    title = n + (n == 1 ? " item tag" : " item tags");
                    sub = tagSummary(tags, textW);
                    tip = new Tip().title(title, 0xFFD080);

                    if (tags != null)
                        for (JsonElement e : tags)
                            tip.note(e.getAsString(), 0xD0D0D0);
                }
                case RECIPES -> {
                    rowIcon = new ItemStack(net.minecraft.world.item.Items.CRAFTING_TABLE);
                    title = "Recipes";
                    sub = intOr(data, "recipesMakingCount", 0) + " make this item    /    " + intOr(data, "recipesUsingCount", 0) + " use it";
                }
                case MARKET -> {
                    JsonObject mk = marketInfo();
                    boolean sold = mk.has("sold") && mk.get("sold").getAsBoolean();
                    rowIcon = new ItemStack(net.minecraft.world.item.Items.GOLD_INGOT);
                    title = "Market";
                    sub = sold ? "Sold" + (mk.has("recipe") ? "    /    " + str(mk, "recipe", "") : "")
                            : "Not sold yet    /    " + catName(str(mk, "category", ""));
                    tip = new Tip().title("Farming for Blockheads market", 0xFFD080).note(sold ? "Sold" + (mk.has("recipe") ? " by " + str(mk, "recipe", "") : "")
                            : "Not sold: Add to market puts it in the " + catName(str(mk, "category", "")) + " category.", sold ? 0xA0E0A0 : 0xFFC060);
                }
                default -> {
                    JsonArray soils = b.has("soils") ? b.getAsJsonArray("soils") : new JsonArray();
                    rowIcon = new ItemStack(net.minecraft.world.item.Items.FLOWER_POT);
                    title = "Soil";
                    sub = soils.isEmpty() ? "This item is not a soil." : "Soil: " + join(soils);
                    tip = potTip();
                }
            }

            g.renderItem(rowIcon, px + 7, y + (rh - 16) / 2);
            WorkbenchUi.text(g, font, fit(title, textW), px + 30, y + rh / 2 - 10, 0xFFFFFF);
            WorkbenchUi.text(g, font, fit(sub, textW), px + 30, y + rh / 2 + 2, WorkbenchUi.MUTED);

            if (tip != null && mouseX >= px && mouseX < px + 30 + textW && mouseY >= y && mouseY < y + rh)
                hover = tip;
        }

        if (hover != null)
            drawTip(g, hover, mouseX, mouseY);
    }

    private void renderInspectAll(GuiGraphics g, int mouseX, int mouseY) {
        inspectLeftW = Math.max(140, (pw - 6) * 46 / 100);
        int irx = px + inspectLeftW + 6, irw = pw - inspectLeftW - 6;

        // Left well: status summary (Botany Pots, Market) + Item/Block tags.
        WorkbenchLook.inset(g, px, contentTop, px + inspectLeftW, contentBottom + 2);
        // Right well: Recipes making & using this item.
        WorkbenchLook.inset(g, irx, contentTop, irx + irw, contentBottom + 2);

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
                        : "Not sold: Add to market (on the summary) puts it in the " + catName(str(mk, "category", "")) + " category.", sold ? 0xA0E0A0 : 0xFFC060);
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
        if (data == null) {
            WorkbenchUi.text(g, font, waiting ? "Loading..." : "Nothing inspected yet.", px, contentTop, WorkbenchUi.MUTED);
            return;
        }

        if (botany() == null || base == null) {
            WorkbenchUi.text(g, font, "Botany Pots is not installed on the server.", px, contentTop, WorkbenchUi.ERROR);
            return;
        }

        if (cropView == CROP_FILES) {
            renderCropFiles(g);
            return;
        }

        if (cropView == CROP_PREVIEW) {
            renderCropPreview(g, mouseX, mouseY);
            return;
        }

        int fx = px + CROP_LABEL;

        if (cropView == CROP_GROWTH) {
            WorkbenchUi.text(g, font, "Light level", px, cropRowY(1) + 5, 0xFFFFFF);
            WorkbenchUi.text(g, font, "Yield", px, cropRowY(2) + 5, 0xFFFFFF);
            note(g, "The least light the crop needs, and how much it yields for each harvest.", px, cropRowY(3) + 5, pw, WorkbenchUi.MUTED);
            return;
        }

        String[] labels = {"Grows into", "Soil", "Grow time", "Drops"};

        for (int i = 0; i < labels.length; i++)
            WorkbenchUi.text(g, font, labels[i], px, cropRowY(i) + 5, 0xFFFFFF);

        WorkbenchUi.text(g, font, "seconds", fx + 60, cropRowY(2) + 5, WorkbenchUi.MUTED);

        if (drops != Drops.LIST)
            return;

        int[] c = dropColumns();

        for (int r = 0; r < dropRowCount(); r++) {
            int y = dropRowY(r);

            if (!dropRows[r][0].isBlank())
                icon(g, dropRows[r][0], px, y + 1);

            WorkbenchUi.text(g, font, "Count", c[0], y + 5, WorkbenchUi.MUTED);
            WorkbenchUi.text(g, font, "Chance", c[2], y + 5, WorkbenchUi.MUTED);
        }
    }

    private void renderCropFiles(GuiGraphics g) {
        boolean existing = !crops().isEmpty();
        List<CropRow> rows = new ArrayList<>();
        JsonObject t = currentTarget();
        cropText(rows, "Recipe id: " + (writeId.isEmpty() ? stackId() : writeId), 0xFFFFFF, pw);

        if (crops().size() > 1)
            cropText(rows, crops().size() + " crops match this item", WorkbenchUi.WARN, pw);

        if (existing && !writeId.startsWith("foxstweaks:"))
            cropText(rows, "Saving overrides the mod's file with the same id; Delete file brings it back.", WorkbenchUi.MUTED, pw);
        else if (!existing)
            cropText(rows, "No crop yet. Saving adds one.", WorkbenchUi.WARN, pw);

        if (t != null) {
            ResourceLocation rl = ResourceLocation.tryParse(writeId);
            cropText(rows, "File: " + (rl == null ? "?" : "data/" + rl.getNamespace() + "/recipe/" + rl.getPath() + ".json"), WorkbenchUi.ID, pw);
            cropText(rows, "In: " + str(t, "label", "") + " (" + str(t, "hint", "") + ")", WorkbenchUi.MUTED, pw);

            if (fileInTarget())
                cropText(rows, "A file already exists there.", WorkbenchUi.WARN, pw);
        }

        if (!data.has("permitted") || !data.get("permitted").getAsBoolean())
            cropText(rows, "You can look, but saving needs op.", WorkbenchUi.ERROR, pw);

        int y = contentTop + 24;

        for (CropRow r : rows) {
            if (y + r.h > contentBottom)
                break;

            WorkbenchUi.text(g, font, r.text, px, y, r.color);
            y += r.h + 1;
        }
    }

    private void renderCropPreview(GuiGraphics g, int mouseX, int mouseY) {
        int top = contentTop + 24;
        WorkbenchUi.text(g, font, fit("Harvest preview" + (previewFor.isEmpty() ? "" : " of " + previewFor), pw - 54), px + 54, contentTop + 5, WorkbenchUi.TITLE);
        List<CropRow> rows = new ArrayList<>();

        if (preview == null)
            cropText(rows, "Loading...", WorkbenchUi.MUTED, pw);
        else if (preview.isEmpty())
            cropText(rows, "No drops: switch Drops to Item list.", WorkbenchUi.ERROR, pw);
        else {
            cropText(rows, "Average of 20 harvests, no tool.", WorkbenchUi.MUTED, pw);

            for (JsonElement e : preview) {
                JsonObject d = e.getAsJsonObject();

                if (d.has("error"))
                    cropText(rows, "Error: " + str(d, "error", ""), WorkbenchUi.ERROR, pw);
                else
                    rows.add(new CropRow("", 0, d, 18));
            }
        }

        // The last start from which everything to the end fits.
        int room = contentBottom - top, last = rows.size();

        for (int h = 0; last > 0 && h + rows.get(last - 1).h <= room; last--)
            h += rows.get(last - 1).h;

        infoScroll = Math.max(0, Math.min(infoScroll, last));
        int y = top;
        Tip hover = null;

        for (int i = infoScroll; i < rows.size() && y + rows.get(i).h <= contentBottom; i++) {
            CropRow r = rows.get(i);

            if (r.drop != null) {
                String itemId = str(r.drop, "item", "?");
                String qty = String.format(Locale.ROOT, "%.2fx", r.drop.get("avg").getAsDouble());
                icon(g, itemId, px, y + 1);
                WorkbenchUi.text(g, font, fit(DataWorkbenchNames.itemName(itemId), pw - font.width(qty) - 26), px + 20, y + 5, 0xFFFFFF);
                WorkbenchUi.text(g, font, qty, px + pw - font.width(qty) - 2, y + 5, WorkbenchUi.GOOD);

                if (mouseX >= px && mouseX < px + pw && mouseY >= y && mouseY < y + r.h)
                    hover = new Tip().title(DataWorkbenchNames.itemName(itemId), 0xFFFFFF).field("Average", qty).id(itemId);
            }
            else
                WorkbenchUi.text(g, font, r.text, px, y, r.color);

            y += r.h;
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

        if (picking())
            return false;

        if (panel() != null)
            return panel().mouseScrolled(mouseX, mouseY, scrollY) || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);

        if (tab == TAB_INSPECT && inspectAll) {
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
            if (bSelected.isEmpty() || mouseY < bListBottom + 4)
                bScroll = Math.max(0, bScroll - (int) Math.signum(scrollY) * 3);
            else
                bDetailScroll = Math.max(0, bDetailScroll - (int) Math.signum(scrollY) * 2);

            return true;
        }

        if (tab == TAB_RECIPES) {
            if (!recipeCode && mouseX < listX + listW + 4) {
                listScroll -= (int) Math.signum(scrollY) * 3;
                return true;
            }

            return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        }

        if (tab == TAB_CROP && cropView == CROP_PREVIEW) {
            infoScroll -= (int) Math.signum(scrollY) * 2;
            return true;
        }

        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (picking())
            return super.mouseClicked(mouseX, mouseY, button);

        if (panel() != null && panel().mouseClicked(mouseX, mouseY, button))
            return true;

        if (tab == TAB_RECIPES && !recipeCode && button == 0 && clickList(mouseX, mouseY))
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
    private int railW, gridX, gridW, ctxX, ctxW;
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
        navTop = contentTop;
        bodyTop = contentTop + BAR + 3;
        actionBarY = height - 25;
        // Rows end here; the wells around them 2 px lower, clear of the bottom bar's line.
        contentBottom = actionBarY - 8;
        // Wide enough for the longest page name: 82 where there is room to spare, no more than it needs on a small screen.
        int names = navs().stream().mapToInt(n -> font.width(n.name())).max().orElse(0);
        int fitted = WorkbenchNavButton.TEXT_X + names + WorkbenchNavButton.TEXT_END;
        railW = width < 700 ? fitted : Math.max(82, fitted);
        int x = margin + railW + 9;
        int room = width - margin - x;
        int want = Math.max(100, Math.min(240, (int) (room * 0.26F)));
        // A simplified page has no item column: "Pick item" shows the grid in its place.
        gridW = simpleTab() ? 0 : room - want - 6 >= 440 ? want : room - 446 >= 100 ? room - 446 : 0;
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
    }

    /** The pages laid out as one panel with a title: all but Missing and the plug-in panels. */
    private boolean simpleTab() {
        return tab < TAB_PANELS && tab != TAB_MISSING;
    }

    /** Whether the item grid covers the page ("Pick item"). */
    private boolean picking() {
        return gridW == 0 && gridOpen;
    }

    /** Puts the page in its panel: the page's own widgets are placed inside {@code px..px+pw}, {@code contentTop..actionBarY}. */
    private void pageFrame() {
        compact = height < 330;
        panelX = px;
        panelY = navTop - 1;
        panelW = pw;
        panelH = height - 7 - panelY;
        px = panelX + 9;
        pw = panelW - 18;
        lx = px + 2;
        lw = pw - 4;
        contentTop = panelY + (compact ? 22 : 40);
        bodyTop = contentTop + BAR + 3;
        actionBarY = panelY + panelH - (compact ? 21 : 24);
        contentBottom = actionBarY - (compact ? 5 : 7);
    }

    private String pageHeading() {
        String name = stack.isEmpty() ? "no item" : stack.getHoverName().getString();

        return switch (tab) {
            case TAB_INSPECT -> "Inspect  /  " + name;
            case TAB_CROP -> "Pot crop  /  " + name;
            case TAB_RECIPES -> "Recipes  /  " + (mode.equals("item") ? name : List.of(MODES).indexOf(mode) > 1 ? MODE_LABELS[List.of(MODES).indexOf(mode)] : "All recipes");
            case TAB_TAGS -> "Tags  /  " + (tgItemMode ? name : "All tags");
            case TAB_MARKET -> "Market  /  " + (mkSold() ? "Sold " : marketMode.equals("all") ? "All " : "Unsold ") + (mkAny() ? "items" : "plants");
            default -> "Broken recipes";
        };
    }

    private String pageSub() {
        return switch (tab) {
            case TAB_INSPECT -> stack.isEmpty() ? "Hold an item, pick one, or paste its id above."
                    : DataWorkbenchNames.mod(DataWorkbenchNames.namespace(stackId())) + "    " + stackId();
            case TAB_CROP -> data == null || base == null ? "Botany Pots crop of the item."
                    : crops().isEmpty() ? "New crop  -  Save to let Botany Pots grow this item." : "Active crop  -  Save to change how it grows.";
            case TAB_RECIPES -> "Select a recipe to see what changed and edit its ingredients.";
            case TAB_TAGS -> "Choose a tag to check its members or add matching items.";
            case TAB_MARKET -> market == null || market.has("error") ? "The Farming for Blockheads market."
                    : mkSold() ? "What the Farming for Blockheads market sells."
                    : marketAddCount() + " items can be added to the Farming for Blockheads market.";
            default -> "Check recipe errors after a pack change or reload.";
        };
    }

    private void renderTitle(GuiGraphics g, int mouseX, int mouseY) {
        String head = pageHeading(), sub = pageSub();
        String shownHead = fit(head, pw), shownSub = fit(sub, pw);
        int hy = panelY + (compact ? 7 : 8);
        WorkbenchUi.text(g, font, shownHead, px, hy, 0xFFFFFF);

        if (!compact)
            WorkbenchUi.text(g, font, shownSub, px, panelY + 20, WorkbenchUi.MUTED);

        WorkbenchLook.divider(g, px, panelY + (compact ? 18 : 33), pw);

        if (mouseX >= px && mouseX < px + pw && mouseY >= hy && mouseY < panelY + (compact ? 17 : 30)
                && (!shownHead.equals(head) || !compact && !shownSub.equals(sub)))
            drawTip(g, Tip.of(head + " - " + sub), mouseX, mouseY);
    }

    /** What the status line says while there is nothing to report. */
    private String footer() {
        switch (tab) {
            case TAB_INSPECT:
                return inspectAll ? "" : "Pick an item or paste its ID above.";
            case TAB_RECIPES: {
                JsonArray rows = listRows();

                if (recipeCode || rows.isEmpty())
                    return "";

                int total = recipeList.get("total").getAsInt(), changed = 0;

                for (JsonElement e : rows)
                    if (!"file".equals(str(e.getAsJsonObject(), "origin", "file")) || e.getAsJsonObject().has("edited"))
                        changed++;

                return rows.size() + (total > rows.size() ? " of " + total : "") + (total == 1 ? " recipe" : " recipes") + "  /  " + changed + " changed  (?)";
            }
            case TAB_MARKET: {
                if (market == null)
                    return "";

                int shown = marketRows().size(), total = market.has("total") ? market.get("total").getAsInt() : 0;
                String more = shown > marketVisible() ? "  /  Scroll for more" : "";

                // Any scope stops at 1000 rows: say so instead of leaving a list that just ends.
                if (mkAny() && market.has("rows") && market.getAsJsonArray("rows").size() < total && mkLimit >= 1000)
                    more = "  /  Refine your search";

                return shown == 0 ? total + " in all" : (mkScroll + 1) + "-" + Math.min(shown, mkScroll + marketVisible()) + " of " + shown
                        + (total > shown ? " (" + total + " in all)" : "") + more;
            }
            case TAB_BROKEN: {
                if (broken == null)
                    return "";

                int total = broken.has("total") ? broken.get("total").getAsInt() : 0;
                int fixable = broken.has("fixable") ? broken.get("fixable").getAsInt() : 0;
                int shown = brokenRows().size();
                return total + " errors  /  " + fixable + " suggested fixes" + (shown < total ? "  /  " + shown + " shown" : "");
            }
            default:
                return "";
        }
    }

    // ---- small builders ----

    private static net.minecraft.client.gui.components.Tooltip tooltip(String text) {
        return net.minecraft.client.gui.components.Tooltip.create(Component.literal(text));
    }

    private Button button(String label, int x, int y, int w, String tip, Runnable action) {
        Button b = Button.builder(Component.literal(fit(label, w - 6)), p -> action.run()).bounds(x, y, w, BAR).build();

        if (tip != null)
            b.setTooltip(tooltip(tip));

        return addRenderableWidget(b);
    }

    /** A button showing the current value; pressing it lists every value under it. */
    private Button dropdown(int x, int y, int w, String label, String tip, List<String> values, int selected, java.util.function.IntConsumer pick) {
        Button b = Button.builder(Component.literal(fit(label, w - 6 - WorkbenchLook.CYCLE_W)), p -> openMenu(p, values, selected, pick))
                .bounds(x, y, w, BAR).build();

        if (tip != null)
            b.setTooltip(tooltip(tip));

        WorkbenchLook.dropdown(b);
        return addRenderableWidget(b);
    }

    private void openMenu(Button anchor, List<String> values, int selected, java.util.function.IntConsumer pick) {
        int w = anchor.getWidth() - 12;

        for (String v : values)
            w = Math.max(w, font.width(v) + 16);

        w = Math.min(w, width - 40);
        menu = new io.github.watdafawx.foxui.KitPopover(WorkbenchLook::theme, w, 0).maxContentHeight(Math.max(60, height / 2))
                .attach(FoxKit.POPOVERS, this);

        for (int i = 0; i < values.size(); i++) {
            int at = i;
            menu.addMenuItem(Component.literal(fit(values.get(i), w - 8)), () -> pick.accept(at)).setSelected(i == selected);
        }

        menu.toggle(anchor, io.github.watdafawx.foxui.KitPopover.Side.BELOW, width, height);
    }

    /** The "where is it written" dropdown of a page. */
    private Button outputDropdown(int x, int y, int w, JsonArray targets, JsonObject current, String tip, java.util.function.IntConsumer pick) {
        List<String> values = new ArrayList<>();
        int selected = 0;

        for (int i = 0; i < targets.size(); i++) {
            JsonObject t = targets.get(i).getAsJsonObject();
            values.add(str(t, "label", "?"));

            if (t == current)
                selected = i;
        }

        Button b = dropdown(x, y, w, current == null ? "-" : str(current, "label", "?"), tip, values, selected, pick);
        b.active = targets.size() > 1;
        return b;
    }

    private KitDisplayMenu display;

    private void initHeader() {
        int autoW = font.width("Auto: off") + 8;
        int relW = font.width("Reload*") + 8;
        int optW = font.width("Options") + 8;
        int right = width - margin;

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
        // The display menu's own trigger is a cog; it stays off screen and only anchors the menu under our labelled button.
        display.trigger(right - optW, top, BAR).setWidth(optW);
        button("Options", right - optW, top, optW, "Theme, look and GUI scale. Ctrl+click flips light and dark, Shift+click steps the GUI scale.",
                () -> display.press(hasControlDown(), hasShiftDown()));
        right -= optW + 2;

        reloadButton = Button.builder(unreloaded ? Component.literal("Reload*").withStyle(ChatFormatting.GOLD) : Component.literal("Reload"), b -> reloadNow())
                .bounds(right - relW, top, relW, BAR)
                .tooltip(tooltip("Reload data packs and KubeJS scripts now, like /reload. * = saved changes are waiting for it."))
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
                }).bounds(right - autoW, top, autoW, BAR)
                .tooltip(tooltip("On: reload after every change. Off: save several changes, then press Reload once (a reload takes a while in a big pack)."))
                .build();
        right -= autoW;
        globalLeft = right;
        addRenderableWidget(auto);
        addRenderableWidget(reloadButton);

        // The item controls are on every page: the picked item, its id, and the three ways to change it.
        int inspW = font.width("Inspect") + 8;
        int pickW = font.width("Pick item") + 8;
        int heldW = font.width("Held") + 8;
        headerIconX = margin + 2;
        int room = globalLeft - 8 - headerIconX - 20 - inspW - pickW - heldW - 6;
        int nameW = stack.isEmpty() ? 0 : Math.min(100, font.width(stack.getHoverName().getString()));
        headerNameW = nameW > 0 && room - nameW - 6 >= 90 ? nameW : 0;
        int boxLeft = headerIconX + 20 + (headerNameW > 0 ? headerNameW + 6 : 0);
        int boxW = Math.max(54, Math.min(220, room - (headerNameW > 0 ? headerNameW + 6 : 0)));
        int x = boxLeft + boxW + 2;

        EditBox item = new KitEditBox(WorkbenchLook::theme, font, boxLeft, top, boxW, BAR, Component.literal("Item id"));
        item.setMaxLength(200);
        item.setValue(itemField);
        item.moveCursorToStart(false);
        item.setHint(Component.literal("item id, e.g. minecraft:wheat_seeds"));
        item.setResponder(v -> itemField = v);
        addRenderableWidget(item);
        button("Inspect", x, top, inspW, "Inspect the typed item id", this::inspectTyped);
        x += inspW + 2;
        Button pick = button("Pick item", x, top, pickW, "Search every item by name, @mod or #tag. Press again to go back.", this::pickClicked);

        if (picking())
            WorkbenchLook.primary(pick);

        x += pickW + 2;
        button("Held", x, top, heldW, "Inspect the item in your hand", this::useHeld);
    }

    /** "Pick item": the item grid over the page, or into its search box where the page has the grid beside it. */
    private void pickClicked() {
        if (gridW > 0) {
            if (gridSearch != null)
                setFocused(gridSearch);

            return;
        }

        gridOpen = !gridOpen;
        rebuildWidgets();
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
        // Nothing is under the sidebar here: it has the height down to the frame.
        int free = height - 9 - (navTop - 2);
        int groups = (int) navs.stream().map(Nav::group).distinct().count();
        int count = navs.size();
        int headH = Math.min(20, Math.max(13, (free - count * 14) / groups));

        if ((free - groups * headH) / count < 11)
            headH = 5;

        int rowH = Math.min(19, (free - groups * headH) / count);
        int y = navTop - 2;
        navHeads.clear();

        String group = "";

        for (Nav n : navs) {
            if (!n.group().equals(group)) {
                group = n.group();

                navHeads.add(Map.entry(headH > 5 ? group.toUpperCase(Locale.ROOT) : "", y + (headH - 1) / 2));

                y += headH;
            }

            addRenderableWidget(new WorkbenchNavButton(margin, y, railW, rowH, n.name(), n.tip(),
                    tab == n.tab() && !picking(), b -> setTab(n.tab())));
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
        if (tab != TAB_TAGS) {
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
        for (var child : children())
            if (child instanceof Button b && b.getMessage().getString().equals("Options")) {
                FoxKit.POPOVERS.click(this, b.getX() + b.getWidth() / 2.0, b.getY() + b.getHeight() / 2.0);
                return;
            }
    }

    /** Presses "Pick item" in the header. */
    public void devPickItem() {
        pickClicked();
    }

    /** Presses the row of the open dropdown with this label; false when no dropdown is open or it has no such row. */
    public boolean devMenuPick(String label) {
        if (menu == null || !menu.isOpen())
            return false;

        for (var w : menu.childWidgets())
            if (w instanceof io.github.watdafawx.foxui.KitButton b && b.getMessage().getString().equals(label)) {
                b.onPress();
                return true;
            }

        return false;
    }

    /** Every page's second views, by the button a player presses. */
    public boolean devPress(String label) {
        for (var child : children())
            if (child instanceof Button b && b.active && b.getMessage().getString().equals(label)) {
                b.onPress();
                return true;
            }

        return false;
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
        tgNaming = false;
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
        // The button lives on the naming view.
        if (tgPickBtn == null)
            devPress("Names & IDs");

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

        if (tgPickBtn != null && tgPickBtn.getY() + tgPickBtn.getHeight() > tgLiveY)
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
        tgNaming = false;
        tgSuggest = false;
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
        tgNaming = false;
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
        String now = devTagRegistryLabel();

        if (now != null && devPress(now))
            devMenuPick(now.equals("Items") ? "Blocks" : "Items");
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
        tgNaming = false;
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
        List<JsonObject> rows = tgShownRows();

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

        if (tab == TAB_CROP && cropView == CROP_MAIN && !picking() && base != null
                && (drops == Drops.LIST ? dropRowY(dropRowCount()) : cropRowY(4)) + BAR > contentBottom + 2)
            out.add("crop form taller than the screen");

        if (display != null && display.popover.isOpen()) {
            var pop = display.popover;
            if (pop.getX() < 0 || pop.getY() < 0 || pop.getX() + pop.getWidth() > width || pop.getY() + pop.getHeight() > height)
                out.add("display popover off screen");
        }

        if (menu != null && menu.isOpen() && (menu.getX() < 0 || menu.getY() < 0 || menu.getX() + menu.getWidth() > width || menu.getY() + menu.getHeight() > height))
            out.add("dropdown off screen");

        return out;
    }
}
