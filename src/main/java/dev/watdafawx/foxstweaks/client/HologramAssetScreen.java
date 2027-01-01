package dev.watdafawx.foxstweaks.client;

import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.watdafawx.foxstweaks.client.asset.HologramAssetImport;
import dev.watdafawx.foxstweaks.client.asset.HologramAssetSearch;
import dev.watdafawx.foxstweaks.client.asset.HologramAssets;
import dev.watdafawx.foxstweaks.client.asset.HologramJarImport;
import dev.watdafawx.foxstweaks.client.asset.HologramPackZip;
import dev.watdafawx.foxstweaks.client.search.SearchWords;
import dev.watdafawx.foxstweaks.hologram.HologramImage;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramModelSettings;
import dev.watdafawx.foxstweaks.hologram.asset.AssetPayload;
import dev.watdafawx.foxstweaks.hologram.model.jar.JarImporter;
import dev.watdafawx.foxstweaks.hologram.HologramNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import io.github.watdafawx.foxui.KitEditBox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import dev.watdafawx.foxstweaks.TextMatch;

/**
 * The world's asset library (pictures, GIFs, converted videos, 3D models) in the simple hologram editor look,
 * with folders &amp; drag-and-drop, drop-a-{@code .zip} pack browser, a drop-a-mod-{@code .jar} block/item browser
 * ({@link HologramJarImport}), in-game trim before upload, and keyless
 * online CDN lookup.
 *
 * <p>It owns no hologram state: it only calls {@link HologramScreen#creatorAddLayer} and goes back to its caller.
 */
public final class HologramAssetScreen extends Screen implements KitScaled {
    @Override
    public KitScaleBinding scaleBinding() {
        return HologramEditorScale.editorBinding();
    }

    private static final int FOLDER_BG = 0xFF1A222E;
    private static final int FOLDER_GOLD = 0xFFE6B450;

    private static final int GAP = 6;
    private static final int LABEL = 20;
    private static final String[] TABS = { "World", "Images", "GIFs", "3D" };

    /** Empty user-created folders kept across screen opens in the current session. */
    private static final Set<String> EMPTY_FOLDERS = new LinkedHashSet<>();

    private record Asset(String id, String name, String type, int width, int height, int frames, long durationMs) {
        String folder() {
            int slash = this.name.indexOf('/');
            return slash > 0 ? this.name.substring(0, slash) : "";
        }

        String displayName() {
            int slash = this.name.indexOf('/');
            String base = slash > 0 ? this.name.substring(slash + 1) : this.name;
            return base.isEmpty() ? this.id.substring(0, Math.min(8, this.id.length())) : base;
        }
    }

    private record GridItem(@Nullable String folder, boolean back, @Nullable Asset asset) {
    }

    private final HologramScreen editor;
    private final Screen returnTo;
    private final List<Asset> assets = new ArrayList<>();
    private final String firstImport;
    private final List<HologramUi.Hit> hits = new ArrayList<>();

    private int activeTab = 0; // 0 = World, 1 = Images, 2 = GIFs, 3 = 3D
    private HologramPackZip.Pack activePack = null;
    private final List<HologramPackZip.Entry> packQueue = new ArrayList<>();
    private int packQueueTotal = 0;
    private int packQueueDone = 0;
    private int packQueueFailed = 0;

    // Jar browser: blocks and items taken out of a mod jar (see HologramJarImport). Null when not browsing a jar.
    private static final int JAR_ROW = 12;
    private static final String[] TINT_NAMES = { "No tint", "Grass", "Foliage", "Water" };
    private static final int[] TINT_RGB = { 0xFFFFFF, 0x91BD59, 0x77AB2F, 0x3F76E4 };
    @Nullable
    private HologramJarImport jar;
    /** A jar being opened; kept so leaving before it is ready still closes it. */
    @Nullable
    private HologramJarImport jarOpening;
    private int jarCategory;
    @Nullable
    private JarImporter.Entry jarSelected;
    private int jarVariant;
    private int jarTint;
    private boolean jarBusy;
    private long jarLastClick;
    /** An uploaded import that came with warnings, waiting for "Place"; its animation. */
    @Nullable
    private String jarPlaceHash;
    private String jarPlaceAnimation = "";
    private List<String> jarWarnings = List.of();
    private String jarFilterKey = "";
    private List<JarImporter.Entry> jarFiltered = List.of();
    private String currentFolder = "";
    private boolean creatingFolder = false;
    private boolean trimOnDrop = false;
    private List<HologramAssetSearch.Result> onlineResults = List.of();
    private boolean onlineLoading = false;
    private String lastOnlineKey = "";

    @Nullable
    private Asset dragAsset;
    private double dragStartX, dragStartY;
    private boolean dragging;

    private KitEditBox source;
    private KitEditBox search;
    private String pendingDelete = "";
    private boolean canUpload = true;
    private boolean loading = true;
    private int total;
    private String status = "";
    private int statusColour = HologramUi.MUTED;
    private double scroll;
    private int px0, py0, px1, py1, gridTop, gridBottom, cols, cell;
    private io.github.watdafawx.foxui.KitDisplayMenu display;
    private boolean opened;

    /** {@code firstImport}: a path to upload as soon as the screen is up (a file dropped on the Creator). May be null. */
    /**
     * Set for "choose a picture" mode (a text board's background): a click on a picture hands its asset id here instead
     * of adding a layer. Models and streamed URLs are refused in this mode.
     */
    private java.util.function.Consumer<String> chooser;

    /** Dev checks: true when this library was opened to pick one picture. */
    public boolean devChooser() {
        return this.chooser != null;
    }

    /** Dev checks: picks {@code id} as a click on its tile would. */
    public void devChoose(String id) {
        if (this.chooser != null)
            this.chooser.accept(id);
        onClose();
    }

    public HologramAssetScreen chooser(java.util.function.Consumer<String> pick) {
        this.chooser = pick;
        return this;
    }

    /**
     * Set for "change picture / model" mode: a click on a tile (or a streamed URL) hands the id and whether it is a
     * model here, and the caller swaps the selected part's content in place instead of adding a new part.
     */
    private java.util.function.BiConsumer<String, Boolean> replacer;

    public HologramAssetScreen replacer(java.util.function.BiConsumer<String, Boolean> pick) {
        this.replacer = pick;
        return this;
    }

    /** Dev checks: true when this library was opened to swap a part's picture or model. */
    public boolean devReplacer() {
        return this.replacer != null;
    }

    /** Dev checks: picks {@code id} in replace mode as a click on its tile would. */
    public void devReplace(String id, boolean model) {
        if (this.replacer != null)
            this.replacer.accept(id, model);
        onClose();
    }

    /** Asset id whose delete was refused because parts use it; the next right-click deletes it anyway. */
    private String pendingForce = "";

    public HologramAssetScreen(HologramScreen editor, Screen returnTo, String firstImport) {
        super(Component.literal("Pictures"));
        this.editor = editor;
        this.returnTo = returnTo;
        this.firstImport = firstImport;
    }

    @Override
    protected void init() {
        this.font = HologramUiFont.font(this.minecraft.font);
        int marginX = 8;
        int marginY = this.height < 290 ? 6 : 12;
        int w = Math.min(this.width - marginX * 2, 464);
        int h = this.height - marginY * 2;
        this.px0 = (this.width - w) / 2;
        this.py0 = marginY;
        this.px1 = this.px0 + w;
        this.py1 = this.py0 + h;
        this.cell = this.height < 290 ? 56 : 64;
        this.gridTop = this.py0 + 26;
        this.gridBottom = this.py1 - 52;
        this.cols = Math.max(1, (w - 16 + GAP) / (this.cell + GAP));

        int footerButtonsW = 42 + 3 + 34 + 3 + 48; // Stream + Trim + Upload
        int sourceW = Math.max(60, w - 16 - footerButtonsW - 4);
        String keep = this.source == null ? "" : this.source.getValue();
        this.source = new KitEditBox(HologramUi::theme, this.font, this.px0 + 8, this.py1 - 36, sourceW, 14, Component.literal("Path or address"));
        this.source.setMaxLength(1024);
        this.source.setHint(Component.literal(this.creatingFolder ? "Folder name (Enter to create)" : "File path or http(s) address"));
        this.source.setValue(keep);
        this.addRenderableWidget(this.source);

        int searchX = tabEndX() + 6;
        int searchW = Math.max(50, searchRight() - searchX);
        String keepSearch = this.search == null ? "" : this.search.getValue();
        this.search = new KitEditBox(HologramUi::theme, this.font, searchX, this.py0 + 4, searchW, HDR, Component.literal("Search"));
        this.search.setMaxLength(64);
        this.search.setHint(Component.literal("Search"));
        SearchWords.of(this.search, this::searchNames);
        this.search.setValue(keepSearch);
        this.search.setResponder(v -> {
            if (this.activeTab == 0)
                this.scroll = 0;
        });
        this.addRenderableWidget(this.search);

        this.display = new io.github.watdafawx.foxui.KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, HologramUi::theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode);
            HologramUi.refreshTheme();
        }, HologramEditorScale.editorBinding());
        this.addRenderableWidget(this.display.trigger(cogX(), this.py0 + 4, HDR));

        if (!this.opened) {
            this.opened = true;
            reload();
            if (this.firstImport != null && !this.firstImport.isEmpty())
                startImport(this.firstImport, false);
        }
    }

    private int tabX(int idx) {
        int x = this.px0 + 8;
        for (int i = 0; i < idx; i++)
            x += tabW(i) + 3;
        return x;
    }

    private int tabW(int idx) {
        return this.font.width(TABS[idx]) + 10;
    }

    private int tabEndX() {
        return tabX(TABS.length - 1) + tabW(TABS.length - 1);
    }

    /** Height of every header control (tabs, search, action, display cog, close): one row, all the same height, so they line up. */
    private static final int HDR = 16;

    private int closeBtnX() {
        return this.px1 - 8 - HDR;
    }

    /** The display cog sits left of the action button; the search box ends before it in every mode (jar browser included). */
    private int cogX() {
        return rightBtnX() - 4 - HDR;
    }

    private int searchRight() {
        return cogX() - 4;
    }

    private int rightBtnX() {
        return closeBtnX() - 4 - 42;
    }

    private int uploadX() {
        return this.px1 - 8 - 48;
    }

    private int trimX() {
        return uploadX() - 3 - 34;
    }

    private int streamX() {
        return trimX() - 3 - 42;
    }

    /** The search box sits after the library's tabs, or after the jar's category chips, which are wider. */
    private void layoutSearch() {
        int x = (this.jar == null ? tabEndX() : jarChipsEnd()) + 6;
        this.search.setX(x);
        this.search.setWidth(Math.max(50, searchRight() - x));
    }

    private void selectTab(int tab) {
        closeJar();
        this.packQueue.clear();
        this.activePack = null;
        this.creatingFolder = false;
        this.dragAsset = null;
        this.dragging = false;
        if (tab == this.activeTab) {
            if (tab == 0 && !this.currentFolder.isEmpty()) {
                this.currentFolder = "";
                this.scroll = 0;
            }
            return;
        }
        this.activeTab = tab;
        this.scroll = 0;
        this.pendingDelete = "";
        if (tab > 0)
            triggerOnlineSearch(false);
    }

    private HologramAssetSearch.Kind onlineKind() {
        return switch (this.activeTab) {
            case 2 -> HologramAssetSearch.Kind.GIF;
            case 3 -> HologramAssetSearch.Kind.MODEL;
            default -> HologramAssetSearch.Kind.IMAGE;
        };
    }

    private void triggerOnlineSearch(boolean force) {
        if (this.activeTab == 0)
            return;
        HologramAssetSearch.Kind kind = onlineKind();
        String q = this.search == null ? "" : this.search.getValue().trim();
        String key = kind.name() + ":" + q.toLowerCase(Locale.ROOT);
        if (!force && key.equals(this.lastOnlineKey) && !this.onlineResults.isEmpty())
            return;
        this.lastOnlineKey = key;
        this.onlineLoading = true;
        this.onlineResults = List.of();
        this.scroll = 0;
        say("Searching " + kind.label + "...", HologramUi.MUTED);
        HologramAssetSearch.search(kind, q, results -> {
            if (!key.equals(this.lastOnlineKey))
                return;
            this.onlineLoading = false;
            this.onlineResults = results;
            say(results.isEmpty() ? "No online results for '" + q + "'."
                    : results.size() + " results. Click to import, Shift+click to stream.", HologramUi.MUTED);
        }, err -> {
            if (!key.equals(this.lastOnlineKey))
                return;
            this.onlineLoading = false;
            say("Search failed: " + err, HologramUi.DANGER);
        });
    }

    private void reload() {
        this.assets.clear();
        this.loading = true;
        page(0);
    }

    private void page(int offset) {
        HologramAssets.requestListing(offset, json -> {
            if (json.has("error")) {
                this.loading = false;
                say(json.get("error").getAsString(), HologramUi.DANGER);
                return;
            }
            this.canUpload = !json.has("canUpload") || json.get("canUpload").getAsBoolean();
            if (json.has("dimension"))
                HologramAssetImport.serverLimits(json.get("maxBytes").getAsInt(), json.get("dimension").getAsInt(),
                        json.get("fps").getAsInt(), json.get("seconds").getAsInt());
            this.total = json.has("count") ? json.get("count").getAsInt() : 0;
            JsonArray entries = json.has("entries") ? json.getAsJsonArray("entries") : new JsonArray();
            for (JsonElement e : entries) {
                JsonObject o = e.getAsJsonObject();
                this.assets.add(new Asset(
                        o.get("id").getAsString(),
                        o.has("name") ? o.get("name").getAsString() : "",
                        o.has("type") ? o.get("type").getAsString() : "",
                        o.has("width") ? o.get("width").getAsInt() : 0,
                        o.has("height") ? o.get("height").getAsInt() : 0,
                        o.has("frames") ? o.get("frames").getAsInt() : 1,
                        o.has("durationMs") ? o.get("durationMs").getAsLong() : 0L));
            }
            if (!entries.isEmpty() && this.assets.size() < this.total)
                page(this.assets.size());
            else
                this.loading = false;
        });
    }

    private void say(String text, int colour) {
        this.status = text;
        this.statusColour = colour;
    }

    private HologramAssets.UploadListener uploadListener(boolean switchToWorld) {
        return new HologramAssets.UploadListener() {
            @Override
            public void progress(int percent, String stage) {
                String msg = switch (stage) {
                    case "downloading" -> "Downloading...";
                    case "trimming" -> "Trimming frames...";
                    default -> "Uploading " + percent + "% (" + stage + ")";
                };
                say(msg, HologramUi.MUTED);
            }

            @Override
            public void done(boolean ok, String message) {
                say(ok ? "Added to the library. Click it to use it." : message, ok ? HologramUi.GOOD : HologramUi.DANGER);
                if (ok) {
                    if (HologramAssetScreen.this.source != null)
                        HologramAssetScreen.this.source.setValue("");
                    if (switchToWorld)
                        HologramAssetScreen.this.activeTab = 0;
                    reload();
                }
            }
        };
    }

    private void openTrim(HologramAssetImport.TrimRequest req) {
        if (this.minecraft == null)
            return;
        this.minecraft.setScreen(new HologramTrimScreen(req, this, () -> say("Trim cancelled.", HologramUi.MUTED)));
    }

    private void startImport(String text) {
        boolean force = this.trimOnDrop;
        this.trimOnDrop = false;
        startImport(text, force);
    }

    private void startImport(String text, boolean forceTrim) {
        String trimmed = text == null ? "" : text.trim();
        if (trimmed.length() >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\""))
            trimmed = trimmed.substring(1, trimmed.length() - 1).trim();
        if (trimmed.toLowerCase(Locale.ROOT).endsWith(".jar") && !trimmed.toLowerCase(Locale.ROOT).startsWith("http")) {
            try {
                Path jp = trimmed.toLowerCase(Locale.ROOT).startsWith("file:") ? Path.of(java.net.URI.create(trimmed)) : Path.of(trimmed);
                if (Files.isRegularFile(jp)) {
                    openJar(jp);
                    return;
                }
            } catch (RuntimeException ignored) {
            }
        }
        if (trimmed.toLowerCase(Locale.ROOT).endsWith(".zip") && !trimmed.toLowerCase(Locale.ROOT).startsWith("http")) {
            try {
                Path zp = trimmed.toLowerCase(Locale.ROOT).startsWith("file:") ? Path.of(java.net.URI.create(trimmed)) : Path.of(trimmed);
                if (Files.isRegularFile(zp)) {
                    openZipPack(zp);
                    return;
                }
            } catch (RuntimeException ignored) {
            }
        }
        boolean started = HologramAssetImport.start(text, this.currentFolder, forceTrim, this::openTrim, uploadListener(true));
        if (!started)
            say("Another upload is still running", HologramUi.DANGER);
    }

    private void onTrimButton() {
        if (!this.canUpload) {
            say("This server does not let you upload", HologramUi.DANGER);
            return;
        }
        String raw = this.source == null ? "" : this.source.getValue().trim();
        if (!raw.isEmpty()) {
            this.trimOnDrop = false;
            startImport(raw, true);
        } else {
            this.trimOnDrop = !this.trimOnDrop;
            say(this.trimOnDrop
                    ? "Trim on: drop a GIF or video (or enter a path) to trim before upload."
                    : "Auto-trim: animations/videos over server limit open the trimmer.",
                    this.trimOnDrop ? HologramUi.ACCENT : HologramUi.MUTED);
        }
    }

    private void beginCreateFolder() {
        this.creatingFolder = true;
        this.activePack = null;
        this.activeTab = 0;
        if (this.source != null) {
            this.source.setValue("");
            this.source.setHint(Component.literal("Folder name (Enter to create)"));
            this.setFocused(this.source);
            this.source.setFocused(true);
        }
        say("Type a folder name below and press Enter (or click Create).", HologramUi.ACCENT);
    }

    private void confirmCreateFolder() {
        String raw = this.source == null ? "" : this.source.getValue();
        String clean = HologramPackZip.cleanFolderName(raw);
        this.creatingFolder = false;
        if (this.source != null) {
            this.source.setValue("");
            this.source.setHint(Component.literal("File path or http(s) address"));
        }
        if (clean.isEmpty()) {
            say("Folder name cannot be empty.", HologramUi.DANGER);
            return;
        }
        EMPTY_FOLDERS.add(clean);
        this.currentFolder = "";
        this.scroll = 0;
        say("Created folder '" + clean + "'. Drag assets onto it to organize.", HologramUi.GOOD);
    }

    private void moveAssetToFolder(Asset asset, String targetFolder) {
        String clean = HologramPackZip.cleanFolderName(targetFolder);
        String base = asset.displayName();
        String newName = clean.isEmpty() ? base : clean + "/" + base;
        if (newName.equals(asset.name()))
            return;
        HologramAssets.requestRename(asset.id(), newName, err -> {
            if (err == null) {
                say(clean.isEmpty() ? "Moved '" + base + "' to root." : "Moved '" + base + "' into " + clean + ".", HologramUi.GOOD);
                reload();
            } else {
                say(err, HologramUi.DANGER);
            }
        });
    }

    private void deleteFolder(String folder) {
        EMPTY_FOLDERS.remove(folder);
        List<Asset> inside = new ArrayList<>();
        for (Asset a : this.assets) {
            if (folder.equals(a.folder()))
                inside.add(a);
        }
        if (inside.isEmpty()) {
            say("Removed empty folder '" + folder + "'.", HologramUi.GOOD);
            return;
        }
        say("Deleting " + inside.size() + " asset(s) in '" + folder + "'...", HologramUi.MUTED);
        deleteNextInFolder(inside, 0, folder, 0, 0);
    }

    private void deleteNextInFolder(List<Asset> list, int idx, String folder, int deleted, int kept) {
        if (idx >= list.size()) {
            say("Deleted folder '" + folder + "' (" + deleted + " removed"
                    + (kept > 0 ? ", " + kept + " in use kept" : "") + ").", kept > 0 ? HologramUi.MUTED : HologramUi.GOOD);
            reload();
            return;
        }
        Asset a = list.get(idx);
        HologramAssets.requestDelete(a.id(), false, err -> {
            if (err == null)
                deleteNextInFolder(list, idx + 1, folder, deleted + 1, kept);
            else
                deleteNextInFolder(list, idx + 1, folder, deleted, kept + 1);
        });
    }

    private void startImportAllPack() {
        if (this.activePack == null)
            return;
        if (!this.canUpload) {
            say("This server does not let you upload", HologramUi.DANGER);
            return;
        }
        if (!this.packQueue.isEmpty()) {
            this.packQueue.clear();
            say("Cancelled batch import.", HologramUi.MUTED);
            return;
        }
        List<HologramPackZip.Entry> targets = visiblePackEntries();
        if (targets.isEmpty())
            return;
        this.packQueue.clear();
        this.packQueue.addAll(targets);
        this.packQueueTotal = targets.size();
        this.packQueueDone = 0;
        this.packQueueFailed = 0;
        pumpPackQueue();
    }

    private void pumpPackQueue() {
        if (this.activePack == null || this.packQueue.isEmpty()) {
            int okCount = this.packQueueDone;
            int failCount = this.packQueueFailed;
            String folder = this.activePack != null ? HologramPackZip.cleanFolderName(this.activePack.packName()) : "";
            this.packQueueTotal = 0;
            if (okCount > 0 || failCount > 0) {
                this.activePack = null;
                this.activeTab = 0;
                this.currentFolder = folder;
                this.scroll = 0;
                reload();
                say("Imported " + okCount + " model(s) into '" + folder + "'"
                        + (failCount > 0 ? " (" + failCount + " skipped)" : "."), failCount > 0 ? HologramUi.MUTED : HologramUi.GOOD);
            }
            return;
        }
        HologramPackZip.Entry next = this.packQueue.remove(0);
        int num = this.packQueueDone + this.packQueueFailed + 1;
        int totalCount = this.packQueueTotal;
        say("Importing " + num + "/" + totalCount + ": " + next.name() + "...", HologramUi.MUTED);
        boolean started = HologramPackZip.importEntry(this.activePack, next, new HologramAssets.UploadListener() {
            @Override
            public void progress(int percent, String stage) {
                say("Importing " + num + "/" + totalCount + ": " + next.name() + " (" + percent + "%)", HologramUi.MUTED);
            }

            @Override
            public void done(boolean ok, String message) {
                if (ok) {
                    HologramAssetScreen.this.packQueueDone++;
                } else {
                    String low = message == null ? "" : message.toLowerCase(Locale.ROOT);
                    if (low.contains("rate limit")) {
                        HologramAssetScreen.this.packQueue.add(0, next);
                        java.util.concurrent.CompletableFuture.delayedExecutor(1100, java.util.concurrent.TimeUnit.MILLISECONDS)
                                .execute(() -> Minecraft.getInstance().execute(HologramAssetScreen.this::pumpPackQueue));
                        return;
                    }
                    HologramAssetScreen.this.packQueueFailed++;
                    if (low.contains("cap") || low.contains("quota") || low.contains("permission") || low.contains("disconnected")) {
                        HologramAssetScreen.this.packQueue.clear();
                        say("Stopped: " + message, HologramUi.DANGER);
                        reload();
                        return;
                    }
                }
                java.util.concurrent.CompletableFuture.delayedExecutor(200, java.util.concurrent.TimeUnit.MILLISECONDS)
                        .execute(() -> Minecraft.getInstance().execute(HologramAssetScreen.this::pumpPackQueue));
            }
        });
        if (!started) {
            this.packQueue.add(0, next);
            say("Waiting for current upload to finish...", HologramUi.MUTED);
        }
    }

    private void openZipPack(Path zipPath) {
        closeJar();
        say("Scanning " + zipPath.getFileName() + "...", HologramUi.MUTED);
        Thread t = new Thread(() -> {
            try {
                HologramPackZip.Pack pack = HologramPackZip.scan(zipPath);
                Minecraft.getInstance().execute(() -> {
                    if (pack.entries().isEmpty()) {
                        say("No .glb, .gltf, .obj, or .fbx models found in " + pack.packName(), HologramUi.DANGER);
                    } else {
                        this.activePack = pack;
                        this.scroll = 0;
                        if (this.search != null)
                            this.search.setValue("");
                        say(pack.entries().size() + " models in " + pack.packName() + ". Click to import into folder.", HologramUi.GOOD);
                    }
                });
            } catch (Exception e) {
                String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                Minecraft.getInstance().execute(() -> say("Could not open zip: " + msg, HologramUi.DANGER));
            }
        }, "FoxsTweaks zip scan");
        t.setDaemon(true);
        t.start();
    }

    private List<HologramPackZip.Entry> visiblePackEntries() {
        if (this.activePack == null)
            return List.of();
        String[] words = TextMatch.words(this.search == null ? "" : this.search.getValue());
        if (words.length == 0)
            return this.activePack.entries();
        List<HologramPackZip.Entry> out = new ArrayList<>();
        for (HologramPackZip.Entry e : this.activePack.entries()) {
            if (TextMatch.matches(words, e.name(), e.format().label))
                out.add(e);
        }
        TextMatch.sort(out, words, HologramPackZip.Entry::name);
        return out;
    }

    private HologramPackZip.Entry packTileAt(double mx, double my) {
        if (this.activePack == null || this.jar != null || my < this.gridTop || my >= this.gridBottom)
            return null;
        List<HologramPackZip.Entry> list = visiblePackEntries();
        for (int i = 0; i < list.size(); i++) {
            int x = tileX(i);
            int y = tileY(i);
            if (mx >= x && mx < x + this.cell && my >= y && my < y + this.cell + LABEL)
                return list.get(i);
        }
        return null;
    }

    private void pickOnlineResult(HologramAssetSearch.Result r) {
        if (Screen.hasShiftDown() && !r.polyHaven()) {
            startStream(r.downloadUrl());
            return;
        }
        if (!this.canUpload) {
            if (!r.polyHaven())
                startStream(r.downloadUrl());
            else
                say("Uploads are disabled on this server.", HologramUi.DANGER);
            return;
        }
        if (r.polyHaven()) {
            boolean started = HologramAssetSearch.importPolyHaven(r, uploadListener(true));
            if (!started)
                say("Another upload is still running", HologramUi.DANGER);
        } else {
            startImport(r.downloadUrl());
        }
    }

    // ---------------------------------------------------------------- input

    @Override
    public void onFilesDrop(List<Path> files) {
        if (!files.isEmpty())
            startImport(files.get(0).toString());
    }

    private void startStream(String raw) {
        String url = raw == null ? "" : raw.trim();
        if (!HologramNetwork.isExternalUrl(url)) {
            say("Enter an http:// or https:// URL to stream directly.", HologramUi.DANGER);
            return;
        }
        String clean = url.split("\\?")[0].split("#")[0].toLowerCase(Locale.ROOT);
        boolean model = clean.endsWith(".glb") || clean.endsWith(".gltf") || clean.endsWith(".bbmodel") || clean.endsWith(".json");
        if (this.chooser != null) {
            say("A board background must be a picture in this world's library: upload it instead of streaming.", HologramUi.DANGER);
            return;
        }
        if (this.replacer != null)
            this.replacer.accept(url, model);
        else if (this.editor != null)
            this.editor.creatorAddLayer(model ? HologramLayer.model(url, 0.0F) : HologramLayer.image(url, 0.0F));
        onClose();
    }

    /** The names in the list on screen. An online search has none until it answers, so it gets no suggestions. */
    private List<String> searchNames() {
        if (this.jar != null) {
            HologramJarImport.Category category = jarCategory();
            return category == null ? List.of() : category.entries().stream().map(JarImporter.Entry::name).toList();
        }
        if (this.activePack != null)
            return this.activePack.entries().stream().map(HologramPackZip.Entry::name).toList();
        return this.activeTab == 0 ? this.assets.stream().map(Asset::name).toList() : List.of();
    }

    private List<Asset> visible() {
        String q = this.search == null ? "" : this.search.getValue().trim().toLowerCase(Locale.ROOT);
        String[] words = TextMatch.words(q);
        if (words.length == 0)
            return this.assets;
        List<Asset> out = new ArrayList<>();
        for (Asset a : this.assets) {
            if (TextMatch.matches(words, a.name(), a.type()) || a.id().startsWith(q))
                out.add(a);
        }
        TextMatch.sort(out, words, Asset::name);
        return out;
    }

    private int countInFolder(String folder) {
        int n = 0;
        for (Asset a : this.assets)
            if (folder.equals(a.folder()))
                n++;
        return n;
    }

    private List<GridItem> worldGridItems() {
        String q = this.search == null ? "" : this.search.getValue().trim().toLowerCase(Locale.ROOT);
        List<GridItem> out = new ArrayList<>();
        if (!q.isEmpty()) {
            for (Asset a : visible())
                out.add(new GridItem(null, false, a));
            return out;
        }
        if (this.currentFolder.isEmpty()) {
            Set<String> folders = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            folders.addAll(EMPTY_FOLDERS);
            for (Asset a : this.assets) {
                String f = a.folder();
                if (!f.isEmpty())
                    folders.add(f);
            }
            for (String f : folders)
                out.add(new GridItem(f, false, null));
            for (Asset a : this.assets) {
                if (a.folder().isEmpty())
                    out.add(new GridItem(null, false, a));
            }
        } else {
            out.add(new GridItem(null, true, null));
            for (Asset a : this.assets) {
                if (this.currentFolder.equals(a.folder()))
                    out.add(new GridItem(null, false, a));
            }
        }
        return out;
    }

    private int tileX(int index) {
        return this.px0 + 8 + (index % this.cols) * (this.cell + GAP);
    }

    private int tileY(int index) {
        return this.gridTop + (index / this.cols) * (this.cell + LABEL + GAP) - (int) this.scroll;
    }

    private int contentHeight() {
        if (this.jar != null)
            return jarEntries().size() * JAR_ROW;
        int count = this.activePack != null ? visiblePackEntries().size()
                : (this.activeTab == 0 ? worldGridItems().size() : this.onlineResults.size());
        int rows = (count + this.cols - 1) / this.cols;
        return rows * (this.cell + LABEL + GAP);
    }

    @Nullable
    private GridItem worldItemAt(double mx, double my) {
        if (this.activeTab != 0 || this.activePack != null || this.jar != null || my < this.gridTop || my >= this.gridBottom)
            return null;
        List<GridItem> list = worldGridItems();
        for (int i = 0; i < list.size(); i++) {
            int x = tileX(i);
            int y = tileY(i);
            if (mx >= x && mx < x + this.cell && my >= y && my < y + this.cell + LABEL)
                return list.get(i);
        }
        return null;
    }

    private HologramAssetSearch.Result onlineTileAt(double mx, double my) {
        if (this.activeTab == 0 || this.activePack != null || this.jar != null || my < this.gridTop || my >= this.gridBottom)
            return null;
        for (int i = 0; i < this.onlineResults.size(); i++) {
            int x = tileX(i);
            int y = tileY(i);
            if (mx >= x && mx < x + this.cell && my >= y && my < y + this.cell + LABEL)
                return this.onlineResults.get(i);
        }
        return null;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button))
            return true;
        if (button == 1 && this.activeTab == 0 && this.activePack == null && this.jar == null) {
            GridItem gi = worldItemAt(mx, my);
            if (gi == null || gi.back())
                return false;
            if (gi.folder() != null) {
                String key = "folder:" + gi.folder();
                if (!key.equals(this.pendingDelete)) {
                    this.pendingDelete = key;
                    int cnt = countInFolder(gi.folder());
                    say("Delete folder '" + gi.folder() + "'" + (cnt > 0 ? " and its " + cnt + " item(s)" : "")
                            + "? Right-click again to confirm.", HologramUi.DANGER);
                } else {
                    this.pendingDelete = "";
                    deleteFolder(gi.folder());
                }
                return true;
            }
            Asset d = gi.asset();
            if (d == null)
                return false;
            String label = d.displayName();
            if (d.id().equals(this.pendingForce)) {
                // Third right-click after "Used by N layers": delete anyway; those parts show an empty frame.
                this.pendingForce = "";
                this.pendingDelete = "";
                HologramAssets.requestDelete(d.id(), true, err -> {
                    if (err == null) {
                        say("Deleted " + label + " (parts that used it are now empty).", HologramUi.GOOD);
                        reload();
                    } else {
                        say(err, HologramUi.DANGER);
                    }
                });
            } else if (!d.id().equals(this.pendingDelete)) {
                this.pendingDelete = d.id();
                this.pendingForce = "";
                say("Delete " + label + "? Right-click it again to confirm.", HologramUi.DANGER);
            } else {
                HologramAssets.requestDelete(d.id(), false, err -> {
                    if (err == null) {
                        this.pendingDelete = "";
                        say("Deleted " + label + ".", HologramUi.GOOD);
                        reload();
                    } else if (err.startsWith("Used by ")) {
                        this.pendingForce = d.id();
                        say(err + ". Right-click again to delete it anyway: those parts go empty.", HologramUi.DANGER);
                    } else {
                        this.pendingDelete = "";
                        say(err, HologramUi.DANGER);
                    }
                });
            }
            return true;
        }
        if (button != 0)
            return false;

        // Immediate-mode buttons & chips (header tabs, right action, close, Stream, Trim, Upload)
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            HologramUi.Hit h = this.hits.get(i);
            if (h.click != null && h.contains(mx, my)) {
                h.click.run();
                return true;
            }
        }

        if (this.jar != null) {
            JarImporter.Entry entry = jarRowAt(mx, my);
            if (entry == null)
                return false;
            long now = System.currentTimeMillis();
            boolean twice = entry == this.jarSelected && now - this.jarLastClick < 400;
            this.jarLastClick = now;
            if (entry != this.jarSelected) {
                this.jarSelected = entry;
                this.jarVariant = 0;
                this.jarPlaceHash = null;
                this.jarWarnings = List.of();
                say("", HologramUi.MUTED);
            }
            if (twice)
                jarImport();
            return true;
        }
        if (this.activePack != null) {
            HologramPackZip.Entry pe = packTileAt(mx, my);
            if (pe != null) {
                if (!this.canUpload) {
                    say("This server does not let you upload", HologramUi.DANGER);
                } else if (!HologramPackZip.importEntry(this.activePack, pe, uploadListener(false))) {
                    say("Another upload is still running", HologramUi.DANGER);
                }
                return true;
            }
            return false;
        }
        if (this.activeTab == 0) {
            GridItem gi = worldItemAt(mx, my);
            if (gi != null) {
                if (gi.back()) {
                    this.currentFolder = "";
                    this.scroll = 0;
                    return true;
                }
                if (gi.folder() != null) {
                    this.currentFolder = gi.folder();
                    this.scroll = 0;
                    this.pendingDelete = "";
                    return true;
                }
                if (gi.asset() != null) {
                    this.dragAsset = gi.asset();
                    this.dragStartX = mx;
                    this.dragStartY = my;
                    this.dragging = false;
                    return true;
                }
            }
        } else {
            HologramAssetSearch.Result r = onlineTileAt(mx, my);
            if (r != null) {
                pickOnlineResult(r);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (button == 0 && this.dragAsset != null) {
            if (!this.dragging && Math.hypot(mx - this.dragStartX, my - this.dragStartY) > 5.0)
                this.dragging = true;
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (button == 0 && this.dragAsset != null) {
            Asset dropped = this.dragAsset;
            boolean wasDrag = this.dragging;
            this.dragAsset = null;
            this.dragging = false;
            if (wasDrag) {
                GridItem target = worldItemAt(mx, my);
                if (target != null && target.folder() != null)
                    moveAssetToFolder(dropped, target.folder());
                else if (target != null && target.back())
                    moveAssetToFolder(dropped, "");
                return true;
            }
            if (this.chooser != null) {
                if ("MODEL".equals(dropped.type())) {
                    say("Pick a picture, not a 3D model.", HologramUi.DANGER);
                    return true;
                }
                this.chooser.accept(dropped.id());
                onClose();
                return true;
            }
            if (this.replacer != null)
                this.replacer.accept(dropped.id(), "MODEL".equals(dropped.type()));
            else if (this.editor != null)
                this.editor.creatorAddLayer("MODEL".equals(dropped.type())
                        ? HologramLayer.model(dropped.id(), 0.0F) : HologramLayer.image(dropped.id(), 0.0F));
            onClose();
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (this.jar != null && my >= this.py1 - 38 && my < this.py1 - 20 && jarVariants().size() > 1) {
            jarCycleVariant(dy > 0 ? -1 : 1);
            return true;
        }
        double max = Math.max(0, contentHeight() - (this.gridBottom - this.gridTop));
        this.scroll = Mth.clamp(this.scroll - dy * 24, 0, max);
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_ESCAPE && this.jar != null) {
            closeJar();
            say("", HologramUi.MUTED);
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE && this.creatingFolder) {
            this.creatingFolder = false;
            if (this.source != null) {
                this.source.setValue("");
                this.source.setHint(Component.literal("File path or http(s) address"));
            }
            say("", HologramUi.MUTED);
            return true;
        }
        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            if (this.source.isFocused()) {
                if (this.creatingFolder)
                    confirmCreateFolder();
                else if (this.canUpload)
                    startImport(this.source.getValue());
                return true;
            }
            if (this.search.isFocused() && this.activeTab > 0) {
                triggerOnlineSearch(true);
                return true;
            }
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void onClose() {
        closeJar();
        HologramAssetSearch.clearThumbnails();
        if (this.minecraft != null)
            this.minecraft.setScreen(this.returnTo);
    }

    @Override
    public void removed() {
        // Another screen took over (or the game left the world): the jar must not stay open behind it.
        closeJar();
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---------------------------------------------------------------- render

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Drawn manually at the start of render() so super.render() never blurs or double-dims thumbnails.
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        this.hits.clear();
        int pw = this.px1 - this.px0;
        int ph = this.py1 - this.py0;
        g.fill(0, 0, this.width, this.height, HologramUi.MODAL_DIM);
        HologramUi.panel(g, this.px0, this.py0, pw, ph);

        // Header bar (tabs + search + action + close)
        int headerY = this.py0 + 4;
        if (this.jar != null) {
            renderJarHeader(g, mx, my, headerY);
        } else for (int i = 0; i < TABS.length; i++) {
            final int tab = i;
            boolean active = this.activePack == null && i == this.activeTab;
            var h = HologramUi.chip(g, this.font, this.hits, mx, my, tabX(i), headerY, tabW(i), HDR, TABS[i], active, true,
                    () -> selectTab(tab));
            h.tooltip = switch (i) {
                case 0 -> "World asset library";
                case 1 -> "Search online images";
                case 2 -> "Search online GIFs";
                default -> "Search online 3D models";
            };
        }

        int rx = rightBtnX();
        boolean batching = !this.packQueue.isEmpty();
        String rightLbl = this.activePack != null ? (batching ? "Stop" : "All") : (this.activeTab > 0 ? "Go" : "+ Dir");
        if (this.jar != null) {
            // The jar browser's actions live in the footer.
        } else if (batching) {
            boolean hov = mx >= rx && mx < rx + 42 && my >= headerY && my < headerY + HDR;
            g.fill(rx, headerY, rx + 42, headerY + HDR, hov ? HologramUi.DANGER_ARMED : HologramUi.DANGER_BG);
            HologramUi.outline(g, rx, headerY, 42, HDR, HologramUi.DANGER_BORDER);
            HologramUi.drawCentered(g, this.font, rightLbl, rx + 21, headerY + (HDR - 8) / 2, HologramUi.TEXT);
            HologramUi.Hit h = new HologramUi.Hit(rx, headerY, 42, HDR);
            h.click = this::startImportAllPack;
            h.tooltip = "Stop importing pack";
            this.hits.add(h);
        } else {
            var h = HologramUi.button(g, this.font, this.hits, mx, my, rx, headerY, 42, HDR, rightLbl, false, true, () -> {
                if (this.activePack != null)
                    startImportAllPack();
                else if (this.activeTab > 0)
                    triggerOnlineSearch(true);
                else
                    beginCreateFolder();
            });
            h.tooltip = this.activePack != null ? "Import all matching models from pack"
                    : (this.activeTab > 0 ? "Run online search (Enter)" : "Create a library folder");
        }

        var closeHit = HologramUi.button(g, this.font, this.hits, mx, my, closeBtnX(), headerY, HDR, HDR, "×", false, true, this::onClose);
        closeHit.tooltip = "Close (Esc)";

        g.fill(this.px0 + 1, this.gridTop - 3, this.px1 - 1, this.gridTop - 2, 0x20FFFFFF);

        // Tile grid
        String hoverTip = null;
        g.enableScissor(this.px0 + 1, this.gridTop, this.px1 - 1, this.gridBottom);
        if (this.jar != null) {
            hoverTip = renderJarRows(g, mx, my);
        } else if (this.activePack != null) {
            HologramPackZip.Entry hover = packTileAt(mx, my);
            List<HologramPackZip.Entry> shown = visiblePackEntries();
            for (int i = 0; i < shown.size(); i++) {
                int y = tileY(i);
                if (y + this.cell + LABEL < this.gridTop || y > this.gridBottom)
                    continue;
                HologramPackZip.Entry e = shown.get(i);
                boolean isHov = e == hover;
                drawPackTile(g, e, tileX(i), y, isHov);
                if (isHov)
                    hoverTip = e.name() + " (" + e.format().label + ") — click to import";
            }
        } else if (this.activeTab == 0) {
            GridItem hover = worldItemAt(mx, my);
            List<GridItem> shown = worldGridItems();
            for (int i = 0; i < shown.size(); i++) {
                int y = tileY(i);
                if (y + this.cell + LABEL < this.gridTop || y > this.gridBottom)
                    continue;
                GridItem gi = shown.get(i);
                boolean isHov = gi == hover;
                if (gi.back()) {
                    drawBackTile(g, tileX(i), y, isHov);
                    if (isHov)
                        hoverTip = "Return to root folder";
                } else if (gi.folder() != null) {
                    drawFolderTile(g, gi.folder(), tileX(i), y, isHov);
                    if (isHov)
                        hoverTip = gi.folder() + " — click to open, right-click twice to delete";
                } else if (gi.asset() != null) {
                    drawTile(g, gi.asset(), tileX(i), y, isHov);
                    if (isHov)
                        hoverTip = tileTooltip(gi.asset());
                }
            }
        } else {
            HologramAssetSearch.Result hover = onlineTileAt(mx, my);
            for (int i = 0; i < this.onlineResults.size(); i++) {
                int y = tileY(i);
                if (y + this.cell + LABEL < this.gridTop || y > this.gridBottom)
                    continue;
                HologramAssetSearch.Result r = this.onlineResults.get(i);
                boolean isHov = r == hover;
                drawOnlineTile(g, r, tileX(i), y, isHov);
                if (isHov)
                    hoverTip = r.title() + " — click to import" + (r.polyHaven() ? "" : ", Shift+click to stream");
            }
        }
        g.flush();
        g.disableScissor();

        // Empty states
        int midX = (this.px0 + this.px1) / 2;
        int emptyY = this.gridTop + Math.min(30, Math.max(12, (this.gridBottom - this.gridTop) / 3));
        if (this.jar != null) {
            if (jarEntries().isEmpty())
                HologramUi.drawCentered(g, this.font, "Nothing matches that search.", midX, emptyY, HologramUi.MUTED);
        } else if (this.activePack != null) {
            if (visiblePackEntries().isEmpty())
                HologramUi.drawCentered(g, this.font, "No models in pack match that search.", midX, emptyY, HologramUi.MUTED);
        } else if (this.activeTab == 0) {
            if (!this.assets.isEmpty() && worldGridItems().isEmpty() && !this.loading) {
                HologramUi.drawCentered(g, this.font, "Nothing matches that search.", midX, emptyY, HologramUi.MUTED);
            }
            if (this.assets.isEmpty() && EMPTY_FOLDERS.isEmpty() && !this.loading) {
                HologramUi.drawCentered(g, this.font, HologramUi.ellipsize(this.font,
                        "Nothing here yet. Drop a file, .zip pack, or paste a URL.", pw - 20), midX, emptyY, HologramUi.MUTED);
                HologramUi.drawCentered(g, this.font, HologramUi.ellipsize(this.font,
                        "Or switch to Images / GIFs / 3D above.", pw - 20), midX, emptyY + 12, HologramUi.FAINT);
            }
        } else if (this.onlineLoading) {
            HologramUi.drawCentered(g, this.font, "Searching public CDN...", midX, emptyY, HologramUi.MUTED);
        } else if (this.onlineResults.isEmpty()) {
            HologramUi.drawCentered(g, this.font, "Type a keyword above and press Enter or Go.", midX, emptyY, HologramUi.MUTED);
        }

        // Scrollbar
        int viewH = this.gridBottom - this.gridTop;
        int maxScroll = Math.max(0, contentHeight() - viewH);
        if (maxScroll > 0)
            HologramUi.scrollbar(g, this.px1 - 5, this.gridTop, viewH, (int) this.scroll, maxScroll);

        // Footer divider + drop hint + buttons
        g.fill(this.px0 + 1, this.gridBottom + 1, this.px1 - 1, this.gridBottom + 2, 0x20FFFFFF);

        String barLabel = this.jar != null ? jarBarLabel() : this.creatingFolder
                ? "New folder name (Enter or Create; Esc cancels)"
                : (this.canUpload
                        ? "Drop image, GIF, video, 3D model, .zip pack or mod .jar — or paste path/URL"
                        : "Uploads are not allowed for you here");
        g.drawString(this.font, HologramUi.ellipsize(this.font, barLabel, pw - 16), this.px0 + 8, this.py1 - 48,
                this.creatingFolder ? HologramUi.ACCENT : HologramUi.MUTED, false);

        this.source.visible = this.jar == null;
        layoutSearch();
        super.render(g, mx, my, partial);

        int btnY = this.py1 - 36;
        boolean busy = HologramAssetImport.busy();
        if (this.jar != null) {
            renderJarFooter(g, mx, my, btnY);
        } else {
        if (!this.creatingFolder) {
            String rawUrl = this.source == null ? "" : this.source.getValue().trim();
            boolean validUrl = HologramNetwork.isExternalUrl(rawUrl);
            var streamHit = HologramUi.button(g, this.font, this.hits, mx, my, streamX(), btnY, 42, 14,
                    "Stream", false, validUrl, () -> startStream(this.source.getValue()));
            streamHit.tooltip = validUrl ? "Stream URL directly without uploading" : "Enter an http(s):// URL to stream";

            boolean canTrim = this.canUpload && !busy;
            var trimHit = HologramUi.chip(g, this.font, this.hits, mx, my, trimX(), btnY, 34, 14,
                    "Trim", this.trimOnDrop, canTrim, this::onTrimButton);
            trimHit.tooltip = this.trimOnDrop
                    ? "Trim next drop (ON) — click to disable, or paste a path to trim now"
                    : "Trim GIF/video before upload (or click empty to arm next drop)";
        }

        boolean canClickAction = this.creatingFolder || (this.canUpload && !busy);
        var uploadHit = HologramUi.primaryButton(g, this.font, this.hits, mx, my, uploadX(), btnY, 48, 14,
                this.creatingFolder ? "Create" : "Upload", canClickAction, () -> {
                    if (this.creatingFolder)
                        confirmCreateFolder();
                    else if (this.canUpload)
                        startImport(this.source.getValue());
                    else
                        say("This server does not let you upload", HologramUi.DANGER);
                });
        uploadHit.tooltip = this.creatingFolder ? "Create folder (Enter)" : "Import file or URL into the library (Enter)";
        }

        String fallbackHint = this.jar != null
                ? "Click to pick · double-click to import · Esc leaves the jar"
                : this.activeTab == 0
                ? (this.currentFolder.isEmpty()
                        ? "Click to add · Drag onto folder to move · Right-click twice to delete"
                        : "Folder: " + this.currentFolder + " · Drag onto '..' to move to root")
                : "Click to import · Shift+click to stream URL · Enter searches";
        String line = HologramUi.ellipsize(this.font, this.status.isEmpty() ? fallbackHint : this.status, pw - 16);
        g.drawString(this.font, line, this.px0 + 8, this.py1 - 15, this.status.isEmpty() ? HologramUi.FAINT : this.statusColour, false);

        // Floating drag ghost
        if (this.dragging && this.dragAsset != null) {
            String ghost = this.dragAsset.displayName();
            int gw = Math.min(120, this.font.width(ghost) + 10);
            g.fill(mx + 8, my - 8, mx + 8 + gw, my + 8, HologramUi.PANEL_BG);
            HologramUi.outline(g, mx + 8, my - 8, gw, 16, HologramUi.ACCENT);
            g.drawString(this.font, HologramUi.ellipsize(this.font, ghost, gw - 6), mx + 11, my - 4, HologramUi.TEXT, false);
            return;
        }

        if (this.jar != null && !this.jarWarnings.isEmpty() && my >= this.py1 - 17 && my < this.py1 - 5
                && mx >= this.px0 && mx < this.px1) {
            List<Component> lines = new ArrayList<>();
            lines.add(Component.literal("Left out of this import:"));
            for (String w : this.jarWarnings)
                lines.add(Component.literal("• " + w));
            g.renderComponentTooltip(this.font, lines, mx, my);
            return;
        }

        // Hover tooltip (controls take priority over grid tiles)
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            HologramUi.Hit h = this.hits.get(i);
            if (h.tooltip != null && h.contains(mx, my)) {
                g.renderTooltip(this.font, Component.literal(h.tooltip), mx, my);
                return;
            }
        }
        if (hoverTip != null)
            g.renderTooltip(this.font, Component.literal(hoverTip), mx, my);
    }

    private String tileTooltip(Asset a) {
        if ("MODEL".equals(a.type())) {
            String anims = a.frames() > 0 ? " · " + a.frames() + (a.frames() == 1 ? " anim" : " anims") : "";
            return a.displayName() + " (3D model" + anims + ")";
        }
        if (a.frames() > 1) {
            String dur = a.durationMs() > 0 ? " · " + HologramUi.formatShortDuration(a.durationMs()) : "";
            return a.displayName() + " (" + a.width() + "x" + a.height() + " · " + a.frames() + "f" + dur + ")";
        }
        return a.displayName() + " (" + a.width() + "x" + a.height() + ")";
    }

    private void drawFolderTile(GuiGraphics g, String folder, int x, int y, boolean hover) {
        boolean armed = ("folder:" + folder).equals(this.pendingDelete);
        boolean dropHighlight = this.dragging && hover;
        g.fill(x, y, x + this.cell, y + this.cell,
                armed ? HologramUi.DANGER_BG : dropHighlight ? 0xFF243B4E : hover ? HologramUi.SURFACE_HOT : FOLDER_BG);
        HologramUi.outline(g, x, y, this.cell, this.cell,
                armed ? HologramUi.DANGER_BORDER : dropHighlight ? HologramUi.GOOD : hover ? FOLDER_GOLD : 0x20FFFFFF);
        int pad = Math.max(8, this.cell / 5);
        g.fill(x + pad, y + pad + 4, x + pad + 16, y + pad + 9, FOLDER_GOLD);
        g.fill(x + pad, y + pad + 8, x + this.cell - pad, y + this.cell - pad - 2, FOLDER_GOLD);
        g.fill(x + pad + 2, y + pad + 10, x + this.cell - pad - 2, y + this.cell - pad - 4, 0xFFBD8D34);
        if (armed)
            drawBadge(g, x + this.cell - 2, y + 2, "Del?", HologramUi.DANGER_ARMED, HologramUi.TEXT);
        int cnt = countInFolder(folder);
        g.drawString(this.font, HologramUi.ellipsize(this.font, folder, this.cell), x, y + this.cell + 2, FOLDER_GOLD, false);
        g.drawString(this.font, cnt + (cnt == 1 ? " item" : " items"), x, y + this.cell + 11, HologramUi.FAINT, false);
    }

    private void drawBackTile(GuiGraphics g, int x, int y, boolean hover) {
        boolean dropHighlight = this.dragging && hover;
        g.fill(x, y, x + this.cell, y + this.cell,
                dropHighlight ? 0xFF243B4E : hover ? HologramUi.SURFACE_HOT : HologramUi.SURFACE);
        HologramUi.outline(g, x, y, this.cell, this.cell,
                dropHighlight ? HologramUi.GOOD : hover ? HologramUi.ACCENT : 0x20FFFFFF);
        HologramUi.drawCentered(g, this.font, "..", x + this.cell / 2, y + this.cell / 2 - 4, HologramUi.ACCENT);
        g.drawString(this.font, "Back", x, y + this.cell + 2, HologramUi.TEXT, false);
        g.drawString(this.font, this.dragging ? "Drop->root" : "to root", x, y + this.cell + 11, HologramUi.FAINT, false);
    }

    private void drawTile(GuiGraphics g, Asset a, int x, int y, boolean hover) {
        boolean armed = a.id().equals(this.pendingDelete);
        g.fill(x, y, x + this.cell, y + this.cell,
                armed ? HologramUi.DANGER_BG : hover ? HologramUi.SURFACE_HOT : HologramUi.SURFACE);
        HologramUi.outline(g, x, y, this.cell, this.cell,
                armed ? HologramUi.DANGER_BORDER : hover ? HologramUi.ACCENT : 0x20FFFFFF);

        boolean model = "MODEL".equals(a.type());
        double sampleTime = hover && !model && a.frames() > 1 ? (System.currentTimeMillis() % 60_000L) / 1000.0 : 0.0;
        ResourceLocation tex = model ? HologramModelThumbs.thumbnail(a.id()) : HologramAssets.texture(a.id(), sampleTime);
        if (model) {
            if (tex != null) {
                g.blit(tex, x + 2, y + 2, this.cell - 4, this.cell - 4, 0.0F, 0.0F, 96, 96, 96, 96);
            } else {
                HologramUi.drawCentered(g, this.font, "3D", x + this.cell / 2, y + this.cell / 2 - 4, HologramUi.ACCENT);
            }
            g.fill(x + 2, y + 2, x + 16, y + 12, 0xC00D1117);
            g.drawString(this.font, "3D", x + 4, y + 3, HologramUi.ACCENT, false);
        } else if (tex != null && a.width() > 0 && a.height() > 0) {
            double s = Math.min((this.cell - 4) / (double) a.width(), (this.cell - 4) / (double) a.height());
            int w = Math.max(1, (int) Math.round(a.width() * s));
            int h = Math.max(1, (int) Math.round(a.height() * s));
            g.blit(tex, x + (this.cell - w) / 2, y + (this.cell - h) / 2, w, h, 0.0F, 0.0F, a.width(), a.height(), a.width(), a.height());
        } else {
            HologramUi.drawCentered(g, this.font, "…", x + this.cell / 2, y + this.cell / 2 - 4, HologramUi.FAINT);
        }

        if (armed) {
            drawBadge(g, x + this.cell - 2, y + 2, "Del?", HologramUi.DANGER_ARMED, HologramUi.TEXT);
        } else if (model && a.frames() > 0) {
            String badge = a.frames() + (a.frames() == 1 ? " anim" : " anims");
            drawBadge(g, x + this.cell - 2, y + 2, badge, 0xC00D1117, HologramUi.ACCENT);
        } else if (!model && a.frames() > 1) {
            String dur = HologramUi.formatShortDuration(a.durationMs());
            String badge = dur.isEmpty() ? a.frames() + "f" : dur;
            drawBadge(g, x + this.cell - 2, y + 2, badge, 0xC00D1117, HologramUi.ACCENT);
        }

        g.drawString(this.font, HologramUi.ellipsize(this.font, a.displayName(), this.cell),
                x, y + this.cell + 2, HologramUi.TEXT, false);
        String sub = model ? "model"
                : a.frames() > 1 ? a.width() + "x" + a.height() + " · " + a.frames() + "f"
                        : a.width() + "x" + a.height();
        g.drawString(this.font, HologramUi.ellipsize(this.font, sub, this.cell),
                x, y + this.cell + 11, HologramUi.FAINT, false);
    }

    private void drawBadge(GuiGraphics g, int rightX, int topY, String text, int bg, int fg) {
        int bw = this.font.width(text) + 4;
        g.fill(rightX - bw, topY, rightX, topY + 10, bg);
        g.drawString(this.font, text, rightX - bw + 2, topY + 1, fg, false);
    }

    private void drawOnlineTile(GuiGraphics g, HologramAssetSearch.Result r, int x, int y, boolean hover) {
        g.fill(x, y, x + this.cell, y + this.cell, hover ? HologramUi.SURFACE_HOT : HologramUi.SURFACE);
        HologramUi.outline(g, x, y, this.cell, this.cell, hover ? HologramUi.ACCENT : 0x20FFFFFF);

        ResourceLocation tex = HologramAssetSearch.thumbnail(r.thumbUrl());
        if (tex != null) {
            g.blit(tex, x + 2, y + 2, this.cell - 4, this.cell - 4, 0.0F, 0.0F, 128, 128, 128, 128);
        } else {
            HologramUi.drawCentered(g, this.font, r.kind() == HologramAssetSearch.Kind.MODEL ? "3D" : "…",
                    x + this.cell / 2, y + this.cell / 2 - 4,
                    r.kind() == HologramAssetSearch.Kind.MODEL ? HologramUi.ACCENT : HologramUi.FAINT);
        }
        if (r.kind() == HologramAssetSearch.Kind.GIF) {
            drawBadge(g, x + this.cell - 2, y + 2, "GIF", 0xC00D1117, HologramUi.ACCENT);
        } else if (r.kind() == HologramAssetSearch.Kind.MODEL) {
            drawBadge(g, x + this.cell - 2, y + 2, r.polyHaven() ? "CC0" : "GLB", 0xC00D1117, HologramUi.ACCENT);
        }
        g.drawString(this.font, HologramUi.ellipsize(this.font, r.title(), this.cell),
                x, y + this.cell + 2, HologramUi.TEXT, false);
        g.drawString(this.font, HologramUi.ellipsize(this.font, r.subtitle(), this.cell),
                x, y + this.cell + 11, HologramUi.FAINT, false);
    }

    private void drawPackTile(GuiGraphics g, HologramPackZip.Entry e, int x, int y, boolean hover) {
        g.fill(x, y, x + this.cell, y + this.cell, hover ? HologramUi.SURFACE_HOT : HologramUi.SURFACE);
        HologramUi.outline(g, x, y, this.cell, this.cell, hover ? HologramUi.ACCENT : 0x20FFFFFF);
        HologramUi.drawCentered(g, this.font, "3D", x + this.cell / 2, y + this.cell / 2 - 4, HologramUi.ACCENT);
        String badge = e.format().label;
        drawBadge(g, x + this.cell - 2, y + 2, badge, 0xC00D1117, HologramUi.ACCENT);
        g.drawString(this.font, HologramUi.ellipsize(this.font, e.name(), this.cell),
                x, y + this.cell + 2, HologramUi.TEXT, false);
        g.drawString(this.font, HologramUi.ellipsize(this.font, badge + " pack", this.cell),
                x, y + this.cell + 11, HologramUi.FAINT, false);
    }

    // ---------------------------------------------------------------- jar browser

    private void openJar(Path path) {
        if (this.chooser != null) {
            say("Pick a picture here, not a mod jar.", HologramUi.DANGER);
            return;
        }
        closeJar();
        this.activePack = null;
        this.packQueue.clear();
        say("Reading " + path.getFileName() + "...", HologramUi.MUTED);
        this.jarOpening = HologramJarImport.open(path, opened -> {
            if (opened != this.jarOpening)
                return;
            this.jarOpening = null;
            if (opened.categories().isEmpty()) {
                opened.close();
                say("No blocks or items found in " + opened.name(), HologramUi.DANGER);
                return;
            }
            this.jar = opened;
            this.jarCategory = 0;
            this.jarSelected = null;
            this.jarVariant = 0;
            this.jarPlaceHash = null;
            this.jarWarnings = List.of();
            this.jarFilterKey = "";
            this.scroll = 0;
            if (this.search != null)
                this.search.setValue("");
            if (this.source != null)
                this.source.setValue("");
            int total = 0;
            for (HologramJarImport.Category c : opened.categories())
                total += c.entries().size();
            say(total + " things in " + opened.name() + ". Pick one, then Import.", HologramUi.GOOD);
        }, error -> {
            this.jarOpening = null;
            say("Could not read the jar: " + error, HologramUi.DANGER);
        });
    }

    private void closeJar() {
        if (this.jarOpening != null) {
            this.jarOpening.close();
            this.jarOpening = null;
        }
        if (this.jar == null)
            return;
        this.jar.close();
        this.jar = null;
        this.jarSelected = null;
        this.jarPlaceHash = null;
        this.jarWarnings = List.of();
        this.jarFiltered = List.of();
        this.jarFilterKey = "";
        this.jarBusy = false;
        this.scroll = 0;
        // What was searched for in the jar would filter the library down to nothing.
        if (this.search != null)
            this.search.setValue("");
    }

    @Nullable
    private HologramJarImport.Category jarCategory() {
        if (this.jar == null || this.jar.categories().isEmpty())
            return null;
        return this.jar.categories().get(Mth.clamp(this.jarCategory, 0, this.jar.categories().size() - 1));
    }

    private List<JarImporter.Entry> jarEntries() {
        HologramJarImport.Category category = jarCategory();
        if (category == null)
            return List.of();
        String q = this.search == null ? "" : this.search.getValue().trim().toLowerCase(Locale.ROOT);
        String key = category.label() + "\n" + q;
        if (!key.equals(this.jarFilterKey)) {
            this.jarFilterKey = key;
            if (q.isEmpty()) {
                this.jarFiltered = category.entries();
            } else {
                List<JarImporter.Entry> out = new ArrayList<>();
                String[] words = TextMatch.words(q);
                for (JarImporter.Entry e : category.entries())
                    if (TextMatch.matches(words, e.name(), e.id()))
                        out.add(e);
                TextMatch.sort(out, words, JarImporter.Entry::name);
                this.jarFiltered = out;
            }
            this.scroll = Mth.clamp(this.scroll, 0, Math.max(0, this.jarFiltered.size() * JAR_ROW - (this.gridBottom - this.gridTop)));
        }
        return this.jarFiltered;
    }

    @Nullable
    private JarImporter.Entry jarRowAt(double mx, double my) {
        if (this.jar == null || my < this.gridTop || my >= this.gridBottom || mx < this.px0 + 4 || mx >= this.px1 - 8)
            return null;
        int index = (int) Math.floor((my - this.gridTop + this.scroll) / JAR_ROW);
        List<JarImporter.Entry> list = jarEntries();
        return index >= 0 && index < list.size() ? list.get(index) : null;
    }

    private List<String> jarVariants() {
        return this.jarSelected == null ? List.of() : this.jarSelected.variants();
    }

    /** The variant to build: "" (the importer's default) when there is no choice or the first one is shown. */
    private String jarVariant() {
        List<String> variants = jarVariants();
        return variants.isEmpty() || this.jarVariant <= 0 ? "" : variants.get(Math.min(this.jarVariant, variants.size() - 1));
    }

    private String jarVariantLabel() {
        List<String> variants = jarVariants();
        if (variants.isEmpty())
            return "Only one look";
        String v = variants.get(Mth.clamp(this.jarVariant, 0, variants.size() - 1));
        return (this.jarVariant + 1) + "/" + variants.size() + ": " + (v.isEmpty() ? "default" : v);
    }

    private void jarCycleVariant(int step) {
        int n = jarVariants().size();
        if (n <= 1)
            return;
        this.jarVariant = Math.floorMod(this.jarVariant + step, n);
        this.jarPlaceHash = null;
    }

    private String jarBarLabel() {
        if (this.jarSelected == null)
            return "Pick a block or item from " + this.jar.name() + " (search above)";
        return this.jarSelected.name() + " · " + this.jarSelected.id();
    }

    private void renderJarHeader(GuiGraphics g, int mx, int my, int y) {
        int x = this.px0 + 8;
        var back = HologramUi.button(g, this.font, this.hits, mx, my, x, y, 16, HDR, "<", false, true, () -> {
            closeJar();
            say("", HologramUi.MUTED);
        });
        back.tooltip = "Leave the jar (Esc)";
        x += 19;
        int limit = closeBtnX() - 60; // leaves the search box its minimum width
        List<HologramJarImport.Category> categories = this.jar.categories();
        for (int i = 0; i < categories.size(); i++) {
            final int index = i;
            HologramJarImport.Category c = categories.get(i);
            int w = this.font.width(c.label()) + 10;
            if (x + w > limit && i > 0)
                break;
            var h = HologramUi.chip(g, this.font, this.hits, mx, my, x, y, Math.min(w, limit - x), HDR, c.label(),
                    i == this.jarCategory, true, () -> {
                        if (this.jarCategory != index) {
                            this.jarCategory = index;
                            this.jarSelected = null;
                            this.jarPlaceHash = null;
                            this.scroll = 0;
                        }
                    });
            h.tooltip = c.entries().size() + " " + c.label().toLowerCase(Locale.ROOT) + " in " + this.jar.name();
            x += w + 3;
        }
    }

    private int jarChipsEnd() {
        int x = this.px0 + 8 + 19;
        for (HologramJarImport.Category c : this.jar.categories())
            x += this.font.width(c.label()) + 13;
        return Math.min(x - 3, closeBtnX() - 60);
    }

    @Nullable
    private String renderJarRows(GuiGraphics g, int mx, int my) {
        List<JarImporter.Entry> list = jarEntries();
        JarImporter.Entry hover = jarRowAt(mx, my);
        int first = Math.max(0, (int) (this.scroll / JAR_ROW));
        int x0 = this.px0 + 6, x1 = this.px1 - 8;
        String tip = null;
        for (int i = first; i < list.size(); i++) {
            int y = this.gridTop + i * JAR_ROW - (int) this.scroll;
            if (y > this.gridBottom)
                break;
            JarImporter.Entry e = list.get(i);
            boolean selected = e == this.jarSelected;
            if (selected || e == hover)
                g.fill(x0, y, x1, y + JAR_ROW, selected ? HologramUi.ACCENT_BG : HologramUi.SURFACE_HOT);
            int idW = Math.min(this.font.width(e.id()), (x1 - x0) / 2 - 8);
            String id = HologramUi.ellipsize(this.font, e.id(), idW);
            g.drawString(this.font, id, x1 - 4 - this.font.width(id), y + 2, HologramUi.FAINT, false);
            String label = e.name() + (e.variants().size() > 1 ? "  (" + e.variants().size() + ")" : "");
            g.drawString(this.font, HologramUi.ellipsize(this.font, label, x1 - x0 - idW - 16), x0 + 4, y + 2,
                    selected ? HologramUi.ACCENT : HologramUi.TEXT, false);
            if (e == hover)
                tip = e.name() + " (" + e.id() + ")" + (e.variants().size() > 1 ? " · " + e.variants().size() + " looks" : "");
        }
        return tip;
    }

    private void renderJarFooter(GuiGraphics g, int mx, int my, int y) {
        int x = this.px0 + 8;
        int importW = 48, tintW = 52;
        int importX = this.px1 - 8 - importW;
        int tintX = importX - 3 - tintW;
        int variantW = tintX - 3 - x;
        boolean many = jarVariants().size() > 1;
        var prev = HologramUi.button(g, this.font, this.hits, mx, my, x, y, 14, 14, "<", false, many, () -> jarCycleVariant(-1));
        prev.tooltip = "Previous look (or scroll)";
        g.fill(x + 16, y, x + variantW - 16, y + 14, HologramUi.SURFACE);
        HologramUi.outline(g, x + 16, y, variantW - 32, 14, 0x20FFFFFF);
        String label = this.jarSelected == null ? "No selection" : jarVariantLabel();
        g.drawString(this.font, HologramUi.ellipsize(this.font, label, variantW - 38), x + 19, y + 3,
                many ? HologramUi.TEXT : HologramUi.FAINT, false);
        var next = HologramUi.button(g, this.font, this.hits, mx, my, x + variantW - 14, y, 14, 14, ">", false, many,
                () -> jarCycleVariant(1));
        next.tooltip = "Next look (or scroll)";
        if (many && mx >= x + 16 && mx < x + variantW - 16 && my >= y && my < y + 14) {
            HologramUi.Hit h = new HologramUi.Hit(x + 16, y, variantW - 32, 14);
            h.tooltip = jarVariants().get(Mth.clamp(this.jarVariant, 0, jarVariants().size() - 1));
            this.hits.add(h);
        }

        var tint = HologramUi.chip(g, this.font, this.hits, mx, my, tintX, y, tintW, 14, TINT_NAMES[this.jarTint],
                this.jarTint != 0, true, () -> {
                    this.jarTint = (this.jarTint + 1) % TINT_NAMES.length;
                    this.jarPlaceHash = null;
                });
        tint.tooltip = "Colour for tinted faces (grass, leaves, water); the game colours them by code";

        boolean placing = this.jarPlaceHash != null;
        boolean busy = this.jarBusy || HologramAssetImport.busy() || HologramAssets.uploading();
        boolean enabled = placing || this.jarSelected != null && this.canUpload && !busy;
        var go = HologramUi.primaryButton(g, this.font, this.hits, mx, my, importX, y, importW, 14,
                placing ? "Place" : busy && this.jarBusy ? "..." : "Import", enabled, placing ? this::jarPlace : this::jarImport);
        go.tooltip = placing ? "Use the imported model in the hologram"
                : !this.canUpload ? "This server does not let you upload"
                : "Upload this as a 3D model and place it (double-click a row does the same)";
    }

    private void jarImport() {
        HologramJarImport browser = this.jar;
        JarImporter.Entry entry = this.jarSelected;
        HologramJarImport.Category category = jarCategory();
        if (browser == null || entry == null || category == null || this.jarBusy)
            return;
        if (!this.canUpload) {
            say("This server does not let you upload", HologramUi.DANGER);
            return;
        }
        if (HologramAssetImport.busy() || HologramAssets.uploading()) {
            say("Another upload is still running", HologramUi.DANGER);
            return;
        }
        String variant = jarVariant();
        this.jarBusy = true;
        this.jarPlaceHash = null;
        this.jarWarnings = List.of();
        say("Building " + entry.name() + "...", HologramUi.MUTED);
        browser.build(category, entry, variant, TINT_RGB[this.jarTint], built -> {
            if (browser != this.jar) {
                this.jarBusy = false;
                return;
            }
            this.jarWarnings = built.warnings();
            String folder = HologramPackZip.cleanFolderName(browser.name());
            String name = entry.name() + (variant.isEmpty() ? "" : " (" + variant + ")");
            String upload = folder.isEmpty() ? name : folder + "/" + name;
            jarUpload(upload, built, 0);
        }, error -> {
            this.jarBusy = false;
            say(entry.name() + ": " + error, HologramUi.DANGER);
        });
    }

    /** Uploads once the server's one-a-second limit allows, then places (or waits for Place if there are warnings). */
    private void jarUpload(String name, HologramJarImport.Built built, int tries) {
        long wait = HologramJarImport.uploadWait();
        if (wait > 0 && tries < 5) {
            java.util.concurrent.CompletableFuture.delayedExecutor(wait + 20, java.util.concurrent.TimeUnit.MILLISECONDS)
                    .execute(() -> Minecraft.getInstance().execute(() -> jarUpload(name, built, tries + 1)));
            return;
        }
        HologramJarImport.uploaded();
        try {
            HologramAssets.uploadBytes(name, built.bytes(), AssetPayload.MODE_MODEL, new HologramAssets.UploadListener() {
                @Override
                public void progress(int percent, String stage) {
                    say("Uploading " + percent + "% (" + stage + ")", HologramUi.MUTED);
                }

                @Override
                public void done(boolean ok, String message) {
                    HologramAssetScreen.this.jarBusy = false;
                    HologramJarImport.uploaded();
                    if (!ok) {
                        say(message, HologramUi.DANGER);
                        return;
                    }
                    reload();
                    HologramAssetScreen.this.jarPlaceHash = message;
                    HologramAssetScreen.this.jarPlaceAnimation = built.animation();
                    if (built.warnings().isEmpty() && HologramAssetScreen.this.jar != null) {
                        jarPlace();
                    } else {
                        int n = built.warnings().size();
                        say("Uploaded with " + n + (n == 1 ? " warning" : " warnings") + " (hover here): "
                                + built.warnings().get(0) + ". Press Place to use it.", HologramUi.GOLD);
                    }
                }
            });
        } catch (java.io.IOException e) {
            this.jarBusy = false;
            say(e.getMessage(), HologramUi.DANGER);
        }
    }

    private void jarPlace() {
        String hash = this.jarPlaceHash;
        if (hash == null)
            return;
        HologramModelSettings settings = new HologramModelSettings(HologramModelSettings.DEFAULT.height(),
                this.jarPlaceAnimation, HologramImage.Playback.LOOP, 1.0F, 0.0F);
        if (this.replacer != null)
            this.replacer.accept(hash, true);
        else if (this.editor != null)
            this.editor.creatorAddLayer(HologramLayer.model(hash, 0.0F).withModel(settings));
        onClose();
    }

    // ---------------------------------------------------------------- dev checks

    /** Dev checks: how many pictures the library page list holds. */
    public int devAssetCount() {
        return this.assets.size();
    }

    public boolean devLoading() {
        return this.loading;
    }

    public String devStatus() {
        return this.status;
    }

    public void devSearch(String text) {
        this.search.setValue(text);
    }

    public int devVisibleCount() {
        return visible().size();
    }

    @Nullable
    public String devFirstAssetId() {
        return this.assets.isEmpty() ? null : this.assets.getFirst().id();
    }

    /** Dev checks: right-click the first tile, as a user would. */
    public boolean devRightClickFirst() {
        if (visible().isEmpty())
            return false;
        return mouseClicked(tileX(0) + 4, tileY(0) + 4, 1);
    }

    public void devImport(String text) {
        startImport(text);
    }

    /** Dev checks: import {@code text} through the explicit Trim button path. */
    public void devImportTrim(String text) {
        startImport(text, true);
    }

    /** Dev checks: click a header/footer control by tooltip prefix. */
    public boolean devClick(String tooltipPrefix) {
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            HologramUi.Hit h = this.hits.get(i);
            if (h.tooltip != null && h.tooltip.startsWith(tooltipPrefix) && h.click != null) {
                double cx = h.x + h.w / 2.0;
                double cy = h.y + h.h / 2.0;
                if (!h.contains(cx, cy))
                    return false;
                mouseClicked(cx, cy, 0);
                mouseReleased(cx, cy, 0);
                return true;
            }
        }
        return false;
    }

    /** Dev checks: click the first tile, as a user would. */
    public boolean devPickFirst() {
        if (visible().isEmpty())
            return false;
        boolean down = mouseClicked(tileX(0) + 4, tileY(0) + 4, 0);
        boolean up = mouseReleased(tileX(0) + 4, tileY(0) + 4, 0);
        return down || up;
    }
}
