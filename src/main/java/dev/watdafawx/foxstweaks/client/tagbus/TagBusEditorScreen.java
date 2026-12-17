package dev.watdafawx.foxstweaks.client.tagbus;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import org.lwjgl.glfw.GLFW;

import dev.watdafawx.foxstweaks.ClientConfig.SpawnWardThemeMode;
import dev.watdafawx.foxstweaks.client.HologramEditorScale;
import dev.watdafawx.foxstweaks.client.WorkbenchUi;
import dev.watdafawx.foxstweaks.client.WorkbenchUi.Tip;
import dev.watdafawx.foxstweaks.client.kit.GuiKitTheme;
import dev.watdafawx.foxstweaks.client.kit.KitButton;
import dev.watdafawx.foxstweaks.client.kit.KitThemeToggle;
import dev.watdafawx.foxstweaks.client.tagbus.TagExpression.Kind;
import dev.watdafawx.foxstweaks.client.tagbus.TagExpression.Problem;
import dev.watdafawx.foxstweaks.client.tagbus.TagExpression.Severity;
import dev.watdafawx.foxstweaks.client.tagbus.TagExpression.Token;
import dev.watdafawx.foxstweaks.client.tagbus.TagUniverse.Entry;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * The large filter editor for ExtendedAE's Tag Storage Bus and Tag Export Bus. Opened on top of the bus screen by the
 * "Editor" button ({@link TagBusClient}); the bus screen is kept as {@link #parent} and its container stays open on
 * the server, so Done / Esc return to it. Everything the editor writes goes through the bus screen's own two filter
 * boxes ({@link TagBusScreenAccess}), which send ExtendedAE's own packet.
 *
 * <p>Left: the text editor (coloured syntax, red underlines, autocomplete) and the same expression as chips. Right:
 * a live preview of what the list matches, and the player's items to pick tags from. JEI / EMI drops and inventory
 * clicks all land in {@link #acceptDrop}, which opens the tag picker.
 */
public final class TagBusEditorScreen extends Screen {
    private static final int LH = 10;
    private static final int MAX_SUGGESTIONS = 9;
    private static final long TYPE_COALESCE_MS = 600;
    private static final int EDIT_TYPE = 1, EDIT_DELETE = 2, EDIT_OTHER = 3;

    private static final int C_TAG = 0xFF8CC8FF, C_ID = 0xFFC8A8FF, C_WILD = 0xFFFFB060, C_UNKNOWN = 0xFFB4B4B4,
            C_OP = 0xFFFFD080, C_NOT = 0xFFFF9090, C_BAD = 0xFFFF6060, C_PLAIN = 0xFFE0E0E0;
    private static final int[] C_PARENS = {0xFFE0E0E0, 0xFF80E0C0, 0xFFE0A0E0, 0xFFA0C0FF};
    private static final int BORDER = 0xFF7A8AA0, BOX = 0xF0181C24;

    private final Screen parent;
    private final TagBusScreenAccess bus;
    private final boolean export;
    private final String[] original = new String[2];
    private final String[] doc = new String[2];
    private final int[] cursors = new int[2];
    @SuppressWarnings("unchecked")
    private final Deque<Snap>[] undo = new Deque[] {new ArrayDeque<Snap>(), new ArrayDeque<Snap>()};
    @SuppressWarnings("unchecked")
    private final Deque<Snap>[] redo = new Deque[] {new ArrayDeque<Snap>(), new ArrayDeque<Snap>()};
    private final TagExpression[] parsed = new TagExpression[2];
    private int list;
    private long lastEditAt;
    private int lastEditKind;
    private boolean returning;

    private TagTextField field;
    private TagExpression expr;
    private final List<Problem> problems = new ArrayList<>();
    private int[] colors = new int[0];
    private int edScroll;
    private boolean selectingDrag;
    private long lastClickAt;
    private int lastClickPos = -1;

    private volatile TagUniverse universe;
    private boolean universeApplied;

    // autocomplete
    private record Suggestion(String insert, String label, int kind, String kindKey, int count, Entry sample, boolean keepOpen) {
    }

    private static final int S_WORD = 0, S_NS = 1, S_WILD = 2, S_OP = 3;
    private final List<Suggestion> suggestions = new ArrayList<>();
    private int suggSel;
    private int suggStart;
    private boolean suggOpen;
    private int suggX, suggY, suggW;

    // preview (computed off-thread)
    private record Preview(int gen, int list, String text, int items, int fluids, List<Entry> first, Map<String, Integer> termCounts,
            Map<String, Entry> termSample, int busItems, int busFluids, boolean busAll, boolean valid) {
    }

    private volatile Preview preview;
    private volatile int previewGen;
    private long previewDue = 1;
    private int previewScroll;

    // chips
    private record Chip(int kind, int token, int x, int y, int w, int h) {
    }

    private static final int CH_TERM = 0, CH_OP = 1, CH_NOT = 2, CH_PAREN = 3, CH_ADD = 4;
    private final List<Chip> chips = new ArrayList<>();
    private int chipsScroll;
    private int chipsContentH;
    private int pressChip = -1;
    private double pressX, pressY;
    private boolean draggingChip;

    // picker
    private final class Picker {
        final ItemStack stack;
        final FluidStack fluid;
        final List<TagUniverse.Option> options;
        final boolean[] selected;
        Kind join = Kind.OR;
        int scroll;

        Picker(ItemStack stack, FluidStack fluid, List<TagUniverse.Option> options) {
            this.stack = stack;
            this.fluid = fluid;
            this.options = options;
            this.selected = new boolean[options.size()];
        }

        int count() {
            int n = 0;

            for (boolean b : selected)
                if (b)
                    n++;

            return n;
        }

        String name() {
            if (stack != null && !stack.isEmpty())
                return stack.getHoverName().getString();

            return fluid != null && !fluid.isEmpty() ? fluid.getHoverName().getString() : "?";
        }
    }

    private Picker picker;

    // messages
    private String flash;
    private int flashColor;
    private long flashUntil;

    // layout
    private int px, pw, top, bottom, tabsY, mainY, mainB;
    private int lx, lw, rx, rw;
    private int ex, ey, ew, eh;
    private int cx, cy, cw, ch;
    private int prY, prH, invY, invH;
    private GuiKitTheme theme = GuiKitTheme.load();
    private KitButton undoButton, redoButton, revertButton, saveButton, doneButton, scaleButton;
    private KitThemeToggle themeBtn;
    private final List<Button> opButtons = new ArrayList<>();
    private Tip pendingTip;

    private GuiKitTheme currentTheme() {
        return theme;
    }

    private void cycleTheme() {
        SpawnWardThemeMode next = theme.nextMode();
        GuiKitTheme.saveMode(next);
        theme = GuiKitTheme.load(next);
        if (themeBtn != null)
            themeBtn.updateTooltip();
    }

    private record Snap(String text, int cursor) {
    }

    public TagBusEditorScreen(Screen parent, TagBusScreenAccess bus) {
        super(Component.translatable("foxstweaks.tagbus.title"));
        this.parent = parent;
        this.bus = bus;
        this.export = bus.foxstweaks$exportBus();

        for (int i = 0; i < 2; i++) {
            String v = bus.foxstweaks$filter(i == 0);
            original[i] = v == null ? "" : v;
            doc[i] = original[i];
            cursors[i] = doc[i].length();
            parsed[i] = TagExpression.parse(doc[i]);
        }

        CompletableFuture.supplyAsync(TagUniverse::get, Util.backgroundExecutor()).thenAccept(u -> universe = u);
    }

    private static String tr(String key, Object... args) {
        return I18n.get("foxstweaks.tagbus." + key, args);
    }

    /** Room kept free on the right for JEI's / EMI's item list, so items can be dragged in. */
    static int viewerRoom() {
        return ModList.get().isLoaded("jei") || ModList.get().isLoaded("emi") ? 150 : 0;
    }

    // ---- layout ----

    /**
     * Vanilla focuses the first button on open when the last input was a key, and a focused button shows its tooltip:
     * after typing, every re-init (scale change, resize) pinned the Scale tooltip over the toolbar. Keys belong to the
     * expression here, never to button navigation.
     */
    @Override
    protected void setInitialFocus() {
    }

    @Override
    protected void init() {
        theme = GuiKitTheme.load();
        int room = viewerRoom();
        pw = Math.min(width - 16 - room, 640);
        px = room > 0 ? 8 : (width - pw) / 2;
        top = 6;
        bottom = height - 6;
        tabsY = top + 20;
        mainY = tabsY + 22;
        mainB = bottom - 38;
        lw = Math.max(160, pw * 60 / 100);
        lx = px;
        rx = lx + lw + 6;
        rw = px + pw - rx;
        ex = lx;
        ey = mainY + 12;
        ew = lw;
        eh = Math.max(40, (mainB - ey) * 45 / 100);
        cx = lx;
        cy = ey + eh + 16;
        cw = lw;
        ch = Math.max(20, mainB - cy);
        prY = mainY + 12;
        prH = Math.max(40, (mainB - prY) * 58 / 100);
        invY = prY + prH + 16;
        invH = Math.max(20, mainB - invY);

        String value = doc[list];
        field = new TagTextField(font, ew - 10);
        field.setCharacterLimit(TagExpression.MAX_LENGTH);
        field.setValue(value);
        field.moveTo(Math.min(cursors[list], value.length()));

        themeBtn = addRenderableWidget(new KitThemeToggle(this::currentTheme, px + pw - 16, top, 16, 16, b -> cycleTheme()));
        scaleButton = new KitButton(this::currentTheme, px + pw - 16 - 2 - 62, top, 62, 16, Component.literal(scaleLabel()), b -> cycleScale());
        scaleButton.setTooltip(Tooltip.create(Component.translatable("foxstweaks.tagbus.scale.tip")));
        addRenderableWidget(scaleButton);

        opButtons.clear();
        String[][] ops = {{"&", "and"}, {"|", "or"}, {"^", "xor"}, {"!", "not"}, {"( )", "parens"}, {"*", "wild"}};
        int ox = px + pw - ops.length * 22 + 2;

        for (String[] op : ops) {
            KitButton b = new KitButton(this::currentTheme, ox, tabsY, 20, 16, Component.literal(op[0]), x -> toolbar(op[1]));
            b.setTooltip(Tooltip.create(Component.translatable("foxstweaks.tagbus.op." + op[1] + ".tip")));
            opButtons.add(addRenderableWidget(b));
            ox += 22;
        }

        int by = bottom - 20;
        undoButton = new KitButton(this::currentTheme, px, by, 50, 20, Component.translatable("foxstweaks.tagbus.undo"), b -> undo());
        undoButton.setTooltip(Tooltip.create(Component.translatable("foxstweaks.tagbus.undo.tip")));
        addRenderableWidget(undoButton);

        redoButton = new KitButton(this::currentTheme, px + 52, by, 50, 20, Component.translatable("foxstweaks.tagbus.redo"), b -> redo());
        redoButton.setTooltip(Tooltip.create(Component.translatable("foxstweaks.tagbus.redo.tip")));
        addRenderableWidget(redoButton);

        doneButton = new KitButton(this::currentTheme, px + pw - 60, by, 60, 20, Component.translatable("foxstweaks.tagbus.done"), b -> onClose())
                .setPrimary(true);
        doneButton.setTooltip(Tooltip.create(Component.translatable("foxstweaks.tagbus.done.tip")));
        addRenderableWidget(doneButton);

        saveButton = new KitButton(this::currentTheme, px + pw - 122, by, 60, 20, Component.translatable("foxstweaks.tagbus.save"), b -> save());
        saveButton.setTooltip(Tooltip.create(Component.translatable("foxstweaks.tagbus.save.tip")));
        addRenderableWidget(saveButton);

        revertButton = new KitButton(this::currentTheme, px + pw - 184, by, 60, 20, Component.translatable("foxstweaks.tagbus.revert"), b -> revert());
        revertButton.setTooltip(Tooltip.create(Component.translatable("foxstweaks.tagbus.revert.tip")));
        addRenderableWidget(revertButton);

        reparse();
        ensureCaretVisible();
    }

    private String scaleLabel() {
        int p = TagBusEditorPrefs.guiScale();

        if (p == HologramEditorScale.AUTO)
            return tr("scale.auto", HologramEditorScale.tagBusAuto());

        return p == 0 ? tr("scale.game") : tr("scale.fixed", p);
    }

    private void cycleScale() {
        int p = TagBusEditorPrefs.guiScale();
        int max = Math.min(TagBusEditorPrefs.MAX_SCALE, HologramEditorScale.windowMax());
        int next = hasShiftDown() ? p - 1 : p + 1;

        if (next > max)
            next = HologramEditorScale.AUTO;
        else if (next < HologramEditorScale.AUTO)
            next = max;

        TagBusEditorPrefs.setGuiScale(next);
        HologramEditorScale.apply();
        rebuildWidgets();
    }

    // ---- parsing, colours, problems ----

    private void reparse() {
        String v = field.value();
        doc[list] = v;
        expr = TagExpression.parse(v);
        parsed[list] = expr;
        problems.clear();
        problems.addAll(expr.problems());
        TagUniverse u = universe;
        Preview p = preview;

        if (u != null)
            for (Token t : expr.tokens()) {
                if (t.kind() != Kind.TAG)
                    continue;

                if (!wildcard(t.text())) {
                    if (u.word(t.text()) == null)
                        problems.add(new Problem(Severity.WARNING, t.start(), t.end(), "unknown", t.text()));
                } else if (p != null && p.list == list && p.text.equals(v) && p.termCounts.getOrDefault(t.text(), 1) == 0)
                    problems.add(new Problem(Severity.WARNING, t.start(), t.end(), "noMatch", t.text()));
            }

        colors = colorize(v, expr, u);
        rebuildChips();
        previewDue = Util.getMillis() + 120;
    }

    /** True when the bus would read the term as a pattern rather than a plain string ('*' and '.' are regex). */
    static boolean wildcard(String term) {
        return term.indexOf('*') >= 0 || term.indexOf('.') >= 0;
    }

    private static int[] colorize(String v, TagExpression e, TagUniverse u) {
        int[] c = new int[v.length()];
        java.util.Arrays.fill(c, C_BAD);

        for (int i = 0; i < v.length(); i++)
            if (Character.isWhitespace(v.charAt(i)))
                c[i] = C_PLAIN;

        int depth = 0;

        for (Token t : e.tokens()) {
            int col = switch (t.kind()) {
                case AND, OR, XOR -> C_OP;
                case NOT -> C_NOT;
                case LP -> C_PARENS[depth++ % C_PARENS.length];
                case RP -> C_PARENS[Math.max(0, --depth) % C_PARENS.length];
                case TAG -> termColor(t.text(), u);
            };

            for (int i = t.start(); i < t.end() && i < c.length; i++) {
                if (Character.isWhitespace(v.charAt(i)))
                    continue;

                c[i] = t.kind() == Kind.TAG && (v.charAt(i) == '*' || v.charAt(i) == '.') ? C_WILD : col;
            }
        }

        return c;
    }

    private static int termColor(String term, TagUniverse u) {
        if (u == null)
            return C_TAG;

        if (wildcard(term))
            return C_TAG;

        TagUniverse.Word w = u.word(term);

        if (w == null)
            return C_UNKNOWN;

        return w.isTag() ? C_TAG : C_ID;
    }

    // ---- editing core ----

    /** Runs an edit on the field; records undo when the text changed. Returns whether it changed. */
    private boolean mutate(int kind, Runnable action) {
        String before = field.value();
        int bc = field.cursor();
        action.run();

        if (field.value().equals(before))
            return false;

        long now = Util.getMillis();
        boolean coalesce = kind != EDIT_OTHER && kind == lastEditKind && now - lastEditAt < TYPE_COALESCE_MS && !undo[list].isEmpty();

        if (!coalesce) {
            undo[list].push(new Snap(before, bc));

            while (undo[list].size() > 200)
                undo[list].removeLast();
        }

        redo[list].clear();
        lastEditAt = now;
        lastEditKind = kind;
        cursors[list] = field.cursor();
        reparse();
        ensureCaretVisible();
        return true;
    }

    private int selectionLength() {
        return field.selectionEnd() - field.selectionStart();
    }

    /** Inserts at the cursor (replacing the selection), refusing what would pass the bus's 1024 characters. */
    private boolean insert(String text, int kind) {
        int room = TagExpression.MAX_LENGTH - (field.value().length() - selectionLength());

        if (text.length() > room) {
            if (room <= 0 || kind == EDIT_TYPE) {
                flash(tr("warn.length", TagExpression.MAX_LENGTH), WorkbenchUi.ERROR);
                return false;
            }

            text = text.substring(0, room);
            flash(tr("warn.trimmed", TagExpression.MAX_LENGTH), WorkbenchUi.WARN);
        }

        String t = text;
        return mutate(kind, () -> field.insertText(t));
    }

    /** Replaces the whole text (one undo step) and puts the cursor at {@code cursor}. */
    private boolean replaceAll(String text, int cursor) {
        if (text.length() > TagExpression.MAX_LENGTH) {
            flash(tr("warn.length", TagExpression.MAX_LENGTH), WorkbenchUi.ERROR);
            return false;
        }

        return mutate(EDIT_OTHER, () -> {
            field.setValue(text);
            field.moveTo(Math.max(0, Math.min(cursor, text.length())));
        });
    }

    private void paste() {
        int[] dropped = new int[1];
        String clip = TagExpression.sanitize(minecraft.keyboardHandler.getClipboard(), dropped);

        if (dropped[0] > 0)
            flash(tr("warn.pasteDropped", dropped[0]), WorkbenchUi.WARN);

        if (!clip.isEmpty())
            insert(clip, EDIT_OTHER);
    }

    private void undo() {
        if (undo[list].isEmpty())
            return;

        redo[list].push(new Snap(field.value(), field.cursor()));
        restore(undo[list].pop());
    }

    private void redo() {
        if (redo[list].isEmpty())
            return;

        undo[list].push(new Snap(field.value(), field.cursor()));
        restore(redo[list].pop());
    }

    private void restore(Snap s) {
        field.setValue(s.text);
        field.moveTo(Math.min(s.cursor, s.text.length()));
        lastEditKind = 0;
        cursors[list] = field.cursor();
        reparse();
        ensureCaretVisible();
        closeSuggestions();
    }

    private void revert() {
        for (int i = 0; i < 2; i++) {
            if (i == list) {
                replaceAll(original[i], original[i].length());
                continue;
            }

            if (!doc[i].equals(original[i])) {
                undo[i].push(new Snap(doc[i], cursors[i]));
                redo[i].clear();
                doc[i] = original[i];
                cursors[i] = doc[i].length();
                parsed[i] = TagExpression.parse(doc[i]);
            }
        }

        flash(tr("reverted"), WorkbenchUi.MUTED);
    }

    private void toolbar(String op) {
        switch (op) {
            case "and" -> insertOperator("&");
            case "or" -> insertOperator("|");
            case "xor" -> insertOperator("^");
            case "not" -> insert("!", EDIT_OTHER);
            case "parens" -> {
                if (field.hasSelection()) {
                    String sel = field.getSelectedText();
                    int s = field.selectionStart();

                    if (insert("(" + sel + ")", EDIT_OTHER))
                        field.select(s, s + sel.length() + 2);
                } else if (insert("()", EDIT_OTHER))
                    field.moveTo(field.cursor() - 1);
            }
            default -> {
                insert("*", EDIT_OTHER);
                updateSuggestions(true, false);
            }
        }
    }

    /** Inserts " op " with spaces only where needed. */
    private void insertOperator(String sym) {
        String v = field.value();
        int c = field.selectionStart();
        boolean spaceBefore = c > 0 && !Character.isWhitespace(v.charAt(c - 1));
        insert((spaceBefore ? " " : "") + sym + " ", EDIT_OTHER);
    }

    // ---- lists ----

    private void setList(int l) {
        if (l == list)
            return;

        cursors[list] = field.cursor();
        list = l;
        edScroll = 0;
        chipsScroll = 0;
        previewScroll = 0;
        closeSuggestions();
        field.setValue(doc[list]);
        field.moveTo(Math.min(cursors[list], doc[list].length()));
        lastEditKind = 0;
        reparse();
        ensureCaretVisible();
    }

    private static String listKey(int l) {
        return l == 0 ? "tab.white" : "tab.black";
    }

    // ---- saving ----

    /** True when both lists equal what the bus screen's boxes hold. */
    public boolean saved() {
        return doc[0].equals(bus.foxstweaks$filter(true)) && doc[1].equals(bus.foxstweaks$filter(false));
    }

    /** Writes both lists through the bus screen's own boxes (their setValue sends ExtendedAE's packet). */
    private void save() {
        boolean wrote = false;

        for (int i = 0; i < 2; i++) {
            boolean white = i == 0;

            if (doc[i].equals(bus.foxstweaks$filter(white)))
                continue;

            bus.foxstweaks$setFilter(white, doc[i]);
            wrote = true;
            String back = bus.foxstweaks$filter(white);

            if (!back.equals(doc[i])) {
                // The box filtered or cut something; show what the bus really has.
                flash(tr("saved.changed", tr(listKey(i))), WorkbenchUi.WARN);
                doc[i] = back;
                parsed[i] = TagExpression.parse(back);

                if (i == list) {
                    field.setValue(back);
                    reparse();
                }
            }
        }

        if (!wrote)
            return;

        for (int i = 0; i < 2; i++)
            if (!parsed[i].blank() && parsed[i].hasErrors()) {
                flash(tr("saved.invalid", tr(listKey(i))), WorkbenchUi.ERROR);
                return;
            }

        flash(tr("saved.flash"), WorkbenchUi.GOOD);
    }

    @Override
    public void onClose() {
        save();
        returning = true;
        minecraft.setScreen(parent);
    }

    @Override
    public void removed() {
        // Leaving any other way (the container closed under us, another mod's screen) still saves while the menu exists.
        if (!returning) {
            save();

            if (parent instanceof AbstractContainerScreen<?> acs)
                TagBusClient.watchMenu(acs.getMenu());
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** The bus screen this editor returns to. */
    public Screen parent() {
        return parent;
    }

    AbstractContainerMenu parentMenu() {
        return parent instanceof AbstractContainerScreen<?> acs ? acs.getMenu() : null;
    }

    // ---- tick ----

    @Override
    public void tick() {
        if (universe != null && !universeApplied) {
            universeApplied = true;
            reparse();
            previewDue = 1;
        }

        if (previewDue > 0 && Util.getMillis() >= previewDue && universe != null) {
            previewDue = 0;
            launchPreview();
        }
    }

    private void launchPreview() {
        int gen = ++previewGen;
        int l = list;
        String w = doc[0], b = doc[1];
        TagUniverse u = universe;
        CompletableFuture.supplyAsync(() -> computePreview(u, gen, l, w, b), Util.backgroundExecutor()).thenAccept(p -> {
            if (p.gen == previewGen) {
                preview = p;
                minecraft.execute(() -> {
                    if (preview == p && field != null && p.text.equals(field.value()))
                        reparse0KeepPreview();
                });
            }
        });
    }

    /** Re-runs the problem pass now that term counts exist, without scheduling another preview. */
    private void reparse0KeepPreview() {
        long due = previewDue;
        reparse();
        previewDue = due;
    }

    private static Preview computePreview(TagUniverse u, int gen, int l, String white, String black) {
        TagExpression w = TagExpression.parse(white), b = TagExpression.parse(black);
        TagExpression cur = l == 0 ? w : b;
        int items = 0, fluids = 0, busItems = 0, busFluids = 0;
        List<Entry> first = new ArrayList<>();
        Map<String, Integer> counts = new HashMap<>();
        Map<String, Entry> sample = new HashMap<>();
        List<TagExpression.Term> wild = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();

        for (Token t : cur.tokens())
            if (t.kind() == Kind.TAG && seen.add(t.text())) {
                if (wildcard(t.text()))
                    wild.add(new TagExpression.Term(t, TagExpression.regex(t.text())));
                else {
                    TagUniverse.Word word = u.word(t.text());
                    counts.put(t.text(), word == null ? 0 : word.count);
                    List<Entry> s = word == null ? List.of() : u.samples(word);

                    if (!s.isEmpty())
                        sample.put(t.text(), s.get(0));
                }
            }

        for (TagExpression.Term t : wild)
            counts.put(t.token().text(), 0);

        boolean wa = !w.blank(), ba = !b.blank();

        for (Entry e : u.entries) {
            String[] in = e.inputs();

            if (!cur.blank() && cur.eval(in) == 1) {
                if (e.fluid())
                    fluids++;
                else
                    items++;

                if (first.size() < 400)
                    first.add(e);
            }

            for (TagExpression.Term t : wild)
                if (TagExpression.matches(t, in)) {
                    counts.merge(t.token().text(), 1, Integer::sum);
                    sample.putIfAbsent(t.token().text(), e);
                }

            boolean pass = (!wa || w.eval(in) == 1) && (!ba || b.eval(in) == -1);

            if (pass) {
                if (e.fluid())
                    busFluids++;
                else
                    busItems++;
            }
        }

        String text = l == 0 ? white : black;
        return new Preview(gen, l, text, items, fluids, first, counts, sample, busItems, busFluids, !wa && !ba, cur.valid());
    }

    // ---- chips ----

    private void rebuildChips() {
        chips.clear();

        if (expr == null)
            return;

        List<Token> tk = expr.tokens();
        int x = cx + 4, y = 4, rowH = 16, maxX = cx + cw - 4;

        for (int i = 0; i < tk.size(); i++) {
            Token t = tk.get(i);
            int kind, w, h;

            switch (t.kind()) {
                case TAG -> {
                    kind = CH_TERM;
                    w = termChipWidth(i);
                    h = 16;
                }
                case NOT -> {
                    // A '!' right before a term is drawn inside the term's chip.
                    if (notBeforeTerm(tk, i))
                        continue;

                    kind = CH_NOT;
                    w = font.width("NOT") + 8;
                    h = 12;
                }
                case LP, RP -> {
                    kind = CH_PAREN;
                    w = 8;
                    h = 16;
                }
                default -> {
                    kind = CH_OP;
                    w = font.width(opName(t.kind())) + 8;
                    h = 12;
                }
            }

            if (x + w > maxX && x > cx + 4) {
                x = cx + 4;
                y += rowH + 3;
            }

            chips.add(new Chip(kind, i, x, y + (rowH - h) / 2, w, h));
            x += w + 3;
        }

        int aw = 16;

        if (x + aw > maxX && x > cx + 4) {
            x = cx + 4;
            y += rowH + 3;
        }

        chips.add(new Chip(CH_ADD, -1, x, y, aw, 16));
        chipsContentH = y + rowH + 4;
        chipsScroll = Math.max(0, Math.min(chipsScroll, chipsContentH - ch));
    }

    private static boolean notBeforeTerm(List<Token> tk, int i) {
        int j = i;

        while (j < tk.size() && tk.get(j).kind() == Kind.NOT)
            j++;

        return j < tk.size() && tk.get(j).kind() == Kind.TAG;
    }

    private int negations(int tagIndex) {
        List<Token> tk = expr.tokens();
        int n = 0;

        for (int j = tagIndex - 1; j >= 0 && tk.get(j).kind() == Kind.NOT; j--)
            n++;

        return n;
    }

    private static String opName(Kind k) {
        return switch (k) {
            case AND -> "AND";
            case OR -> "OR";
            case XOR -> "XOR";
            default -> "NOT";
        };
    }

    private int termChipWidth(int tagIndex) {
        String text = expr.tokens().get(tagIndex).text();
        String count = countLabel(text);
        return 2 + 10 + 13 + Math.min(150, font.width(text)) + 4 + font.width(count) + 4 + 9;
    }

    private String countLabel(String term) {
        Integer n = termCount(term);
        return n == null ? "?" : String.valueOf(n);
    }

    private Integer termCount(String term) {
        Preview p = preview;

        if (p != null && p.termCounts.containsKey(term) && p.list == list)
            return p.termCounts.get(term);

        TagUniverse u = universe;

        if (u == null || wildcard(term))
            return null;

        TagUniverse.Word w = u.word(term);
        return w == null ? 0 : w.count;
    }

    private Entry termSample(String term) {
        Preview p = preview;

        if (p != null && p.termSample.containsKey(term))
            return p.termSample.get(term);

        TagUniverse u = universe;

        if (u == null || wildcard(term))
            return null;

        TagUniverse.Word w = u.word(term);

        if (w == null)
            return null;

        List<Entry> s = u.samples(w);
        return s.isEmpty() ? null : s.get(0);
    }

    private int chipAt(double mx, double my) {
        if (mx < cx || mx >= cx + cw || my < cy || my >= cy + ch)
            return -1;

        for (int i = 0; i < chips.size(); i++) {
            Chip c = chips.get(i);
            int y = cy + c.y - chipsScroll;

            if (mx >= c.x && mx < c.x + c.w && my >= y && my < y + c.h)
                return i;
        }

        return -1;
    }

    private void chipClicked(int index, int button, double mx) {
        Chip c = chips.get(index);

        switch (c.kind) {
            case CH_ADD -> addAtEnd();
            case CH_OP -> {
                Token t = expr.tokens().get(c.token);
                Kind next = button == 1 ? (t.kind() == Kind.AND ? Kind.XOR : t.kind() == Kind.OR ? Kind.AND : Kind.OR)
                        : (t.kind() == Kind.AND ? Kind.OR : t.kind() == Kind.OR ? Kind.XOR : Kind.AND);
                String v = field.value();
                replaceAll(v.substring(0, t.start()) + TagExpression.symbol(next) + v.substring(t.end()), field.cursor());
            }
            case CH_NOT -> {
                Token t = expr.tokens().get(c.token);
                String v = field.value();
                replaceAll(v.substring(0, t.start()) + v.substring(t.end()), t.start());
            }
            case CH_TERM -> {
                if (button == 1 || mx >= c.x + c.w - 9)
                    removeTerm(c.token);
                else if (mx < c.x + 12)
                    toggleNot(c.token);
                else {
                    Token t = expr.tokens().get(c.token);
                    field.select(t.start(), t.end());
                    ensureCaretVisible();
                    closeSuggestions();
                }
            }
            default -> {
            }
        }
    }

    private void addAtEnd() {
        String v = field.value();
        String s = v.stripTrailing();
        boolean needOp = false;

        if (!s.isEmpty()) {
            char last = s.charAt(s.length() - 1);
            needOp = TagExpression.tagChar(last) || last == ')';
        }

        String text = needOp ? s + " | " : s;

        if (!text.equals(v))
            replaceAll(text, text.length());
        else
            field.moveTo(v.length());

        ensureCaretVisible();
        updateSuggestions(true, false);
    }

    private void toggleNot(int tagIndex) {
        List<Token> tk = expr.tokens();
        String v = field.value();
        int n = negations(tagIndex);
        Token t = tk.get(tagIndex);

        if (n > 0) {
            int s = tk.get(tagIndex - n).start();
            replaceAll(v.substring(0, s) + v.substring(t.start()), field.cursor());
        } else
            replaceAll(v.substring(0, t.start()) + "!" + v.substring(t.start()), field.cursor() + (field.cursor() > t.start() ? 1 : 0));
    }

    /** Removes a term with the operator that joined it, keeping the rest of the expression intact. */
    private void removeTerm(int tagIndex) {
        List<Token> tk = expr.tokens();
        String v = field.value();
        int ui = tagIndex - negations(tagIndex);
        int us = tk.get(ui).start(), ue = tk.get(tagIndex).end();
        int s, e;

        if (tagIndex + 1 < tk.size() && tk.get(tagIndex + 1).isBinary()) {
            s = us;
            e = tagIndex + 2 < tk.size() ? tk.get(tagIndex + 2).start() : v.length();
        } else if (ui > 0 && tk.get(ui - 1).isBinary()) {
            s = ui > 1 ? tk.get(ui - 2).end() : tk.get(ui - 1).start();
            e = ue;
        } else {
            s = us;
            e = ue;
        }

        String out = v.substring(0, s) + v.substring(e);
        String prev;

        do {
            prev = out;
            out = out.replaceAll("\\(\\s*\\)", "");
        } while (!out.equals(prev));

        out = out.replaceAll(" {2,}", " ").strip();
        replaceAll(out, Math.min(s, out.length()));
    }

    private void swapTerms(int a, int b) {
        int[] ra = expr.unitRange(a), rb = expr.unitRange(b);

        if (ra[0] > rb[0]) {
            int[] t = ra;
            ra = rb;
            rb = t;
        }

        String v = field.value();
        String out = v.substring(0, ra[0]) + v.substring(rb[0], rb[1]) + v.substring(ra[1], rb[0]) + v.substring(ra[0], ra[1]) + v.substring(rb[1]);
        replaceAll(out, field.cursor());
    }

    // ---- autocomplete ----

    private void closeSuggestions() {
        suggOpen = false;
        suggestions.clear();
    }

    /**
     * Rebuilds the popup for the word at the cursor: namespaces then tags/ids for a bare word, tags/ids and a wildcard
     * for {@code ns:path}, operators right after a finished term ({@code afterSpace}, or {@code force} via Ctrl+Space).
     */
    private void updateSuggestions(boolean force, boolean afterSpace) {
        TagUniverse u = universe;
        suggestions.clear();

        if (u == null || picker != null || (field.hasSelection() && !force)) {
            suggOpen = false;
            return;
        }

        String v = field.value();
        int c = field.cursor();
        int s = c;

        while (s > 0 && TagExpression.tagChar(v.charAt(s - 1)))
            s--;

        String prefix = v.substring(s, c);
        suggStart = s;

        if (prefix.isEmpty()) {
            int p = c - 1;

            while (p >= 0 && Character.isWhitespace(v.charAt(p)))
                p--;

            boolean afterTerm = p >= 0 && (TagExpression.tagChar(v.charAt(p)) || v.charAt(p) == ')');

            if (afterTerm && (afterSpace || force)) {
                for (String[] op : new String[][] {{"&", "and"}, {"|", "or"}, {"^", "xor"}})
                    suggestions.add(new Suggestion(op[0] + " ", op[0] + "  " + tr("op." + op[1]), S_OP, "op", -1, null, true));
            } else if (force) {
                List<Map.Entry<String, Integer>> ns = new ArrayList<>(u.tagNamespaces.entrySet());
                ns.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));

                for (var e : ns.subList(0, Math.min(MAX_SUGGESTIONS, ns.size())))
                    suggestions.add(new Suggestion(e.getKey() + ":", e.getKey() + ":", S_NS, "namespace", e.getValue(), null, true));
            }
        } else if (prefix.indexOf(':') < 0) {
            int nsAdded = 0;

            for (var e : u.tagNamespaces.entrySet())
                if (e.getKey().startsWith(prefix) && nsAdded < 3) {
                    suggestions.add(new Suggestion(e.getKey() + ":", e.getKey() + ":", S_NS, "namespace", e.getValue(), null, true));
                    nsAdded++;
                }

            for (TagUniverse.Word w : u.search(prefix, MAX_SUGGESTIONS - nsAdded))
                suggestions.add(word(u, w));
        } else {
            if (prefix.indexOf('*') < 0)
                for (TagUniverse.Word w : u.search(prefix, MAX_SUGGESTIONS - 1))
                    suggestions.add(word(u, w));

            String wild = prefix.endsWith("*") ? prefix : prefix + "*";
            int n = u.wildcardWords(wild);

            if (n > 1 || prefix.indexOf('*') >= 0)
                suggestions.add(new Suggestion(TagExpression.storable(wild), wild, S_WILD, "wild", n, null, false));
        }

        // A popup that only repeats what is typed is noise.
        if (suggestions.size() == 1 && suggestions.get(0).insert.equals(prefix))
            suggestions.clear();

        suggOpen = !suggestions.isEmpty();
        suggSel = Math.max(0, Math.min(suggSel, suggestions.size() - 1));

        if (!force && !afterSpace)
            suggSel = 0;
    }

    private Suggestion word(TagUniverse u, TagUniverse.Word w) {
        List<Entry> s = u.samples(w);
        return new Suggestion(TagExpression.storable(w.id), w.id, S_WORD, TagUniverse.kindKey(w.kinds), w.count, s.isEmpty() ? null : s.get(0), false);
    }

    private void acceptSuggestion() {
        if (!suggOpen || suggestions.isEmpty())
            return;

        Suggestion s = suggestions.get(suggSel);
        int c = field.cursor();
        String text = s.insert;

        if (s.kind == S_OP) {
            String v = field.value();
            text = (c > 0 && !Character.isWhitespace(v.charAt(c - 1)) ? " " : "") + text;
        }

        field.select(suggStart, c);
        insert(text, EDIT_OTHER);
        suggSel = 0;

        if (s.keepOpen)
            updateSuggestions(true, false);
        else
            closeSuggestions();
    }

    // ---- drops / picker ----

    /** The shared drop path: JEI, EMI, inventory and preview clicks all end here. Opens the tag picker. */
    public void acceptDrop(ItemStack stack, FluidStack fluid) {
        TagUniverse u = universe;

        if (u == null)
            u = TagUniverse.get();

        List<TagUniverse.Option> opts = u.optionsFor(stack, fluid);

        if (opts.isEmpty())
            return;

        // A status flashed by an earlier action (a refused character, "Saved") would still sit in the footer under
        // the modal picker and read as if the drop caused it.
        flash = null;
        picker = new Picker(stack, fluid, opts);
        closeSuggestions();
    }

    /** Screen area where JEI / EMI drops are accepted: the editor and the chips. */
    public int[] dropArea() {
        return new int[] {ex, ey, ew, cy + ch - ey};
    }

    public boolean inDropArea(double mx, double my) {
        int[] a = dropArea();
        return mx >= a[0] && mx < a[0] + a[2] && my >= a[1] && my < a[1] + a[3];
    }

    /** The panel JEI and EMI must keep their lists away from. */
    public int[] panelBounds() {
        return new int[] {px, top, pw, bottom - top};
    }

    private void pickerAdd() {
        Picker p = picker;
        List<String> terms = new ArrayList<>();

        for (int i = 0; i < p.options.size(); i++)
            if (p.selected[i])
                terms.add(TagExpression.storable(p.options.get(i).id()));

        if (terms.isEmpty())
            return;

        String out = TagExpression.append(field.value(), terms, p.join);

        if (replaceAll(out, out.length())) {
            picker = null;
            flash(tr("picker.added", terms.size(), tr(listKey(list))), WorkbenchUi.GOOD);
        }
    }

    private int[] pickerBox() {
        int w = Math.min(320, width - 20), h = Math.min(height - 20, 260);
        return new int[] {(width - w) / 2, (height - h) / 2, w, h};
    }

    private int pickerRows(int[] b) {
        return (b[3] - 30 - 26) / 14;
    }

    // ---- rendering ----

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.renderBackground(g, mouseX, mouseY, partial);
        pendingTip = null;
        boolean modal = picker != null;
        int mx = modal ? -1 : mouseX, my = modal ? -1 : mouseY;

        theme.drawPanel(g, px - 6, top - 4, pw + 12, bottom - top + 8);
        theme.drawDivider(g, px, top + 17, pw);
        drawHeader(g, mx, my);
        drawTabs(g, mx, my);
        drawEditor(g, mx, my);
        drawChips(g, mx, my);
        drawPreview(g, mx, my);
        drawInventory(g, mx, my);
        drawStatus(g);
        undoButton.active = !undo[list].isEmpty();
        redoButton.active = !redo[list].isEmpty();
        saveButton.active = !saved();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);

        if (suggOpen && picker == null)
            drawSuggestions(g, mouseX, mouseY);

        if (draggingChip && pressChip >= 0 && pressChip < chips.size())
            drawDragGhost(g, mouseX, mouseY);

        if (picker != null)
            drawPicker(g, mouseX, mouseY);

        g.pose().popPose();

        if (pendingTip != null && picker == null)
            WorkbenchUi.drawTip(g, font, pendingTip, width, mouseX, mouseY);
    }

    private void drawHeader(GuiGraphics g, int mx, int my) {
        g.drawString(font, title, px, top + 4, theme.text, false);
        int x = px + font.width(title) + 6;
        String sub = tr(export ? "sub.export" : "sub.storage");
        g.drawString(font, sub, x, top + 4, theme.muted, false);
        x += font.width(sub) + 8;
        boolean saved = saved();
        String pill = tr(saved ? "saved" : "unsaved");
        int pw0 = font.width(pill) + 8;
        theme.drawPill(g, font, x, top + 2, pw0, 12, Component.literal(pill),
                saved ? GuiKitTheme.PILL_ON : GuiKitTheme.PILL_AMBER);

        if (mx >= x && mx < x + pw0 && my >= top + 2 && my < top + 14)
            pendingTip = new Tip().title(pill, saved ? WorkbenchUi.GOOD : WorkbenchUi.WARN).note(tr(saved ? "saved.tip" : "unsaved.tip"), 0xFFFFFF);
    }

    private void drawTabs(GuiGraphics g, int mx, int my) {
        int x = px;

        for (int i = 0; i < 2; i++) {
            String label = tr(listKey(i));
            TagExpression e = parsed[i];
            String state = e.blank() ? tr("state.off") : e.hasErrors() ? tr("state.error") : tr("state.ok");
            int rawStateCol = e.blank() ? 0xFF9EA6BC : e.hasErrors() ? 0xFFE84848 : 0xFF3CB868;
            int w = font.width(label) + font.width(state) + 22;
            boolean active = i == list;
            boolean over = mx >= x && mx < x + w && my >= tabsY && my < tabsY + 16;
            theme.drawButtonBg(g, x, tabsY, w, 16, true, over);
            if (active) {
                int barCol = theme.dark ? 0xFF7CC0F5 : 0xFF1D62A8;
                g.fill(x + 2, tabsY + 14, x + w - 2, tabsY + 16, barCol);
                g.renderOutline(x, tabsY, w, 16, barCol);
            }

            int btnBg = over ? theme.btnHoverBg : theme.btnBg;
            int lblCol = over ? theme.btnHoverText : theme.btnText;
            int stateColor = GuiKitTheme.ensureContrast(rawStateCol, btnBg, 4.7);
            int yOff = theme.buttonTextYOffset(true, over);
            g.drawString(font, label, x + 6, tabsY + 4 + yOff, lblCol, false);
            g.fill(x + 8 + font.width(label), tabsY + 6 + yOff, x + 12 + font.width(label), tabsY + 10 + yOff, 0xFF000000 | rawStateCol);
            g.drawString(font, state, x + 16 + font.width(label), tabsY + 4 + yOff, stateColor, false);

            if (over)
                pendingTip = new Tip().title(label, WorkbenchUi.TITLE).note(tr(listKey(i) + ".tip"), 0xFFFFFF)
                        .field(tr("chars"), doc[i].length() + " / " + TagExpression.MAX_LENGTH);

            x += w + 3;
        }
    }

    private int tabAt(double mx, double my) {
        if (my < tabsY || my >= tabsY + 16)
            return -1;

        int x = px;

        for (int i = 0; i < 2; i++) {
            TagExpression e = parsed[i];
            String state = e.blank() ? tr("state.off") : e.hasErrors() ? tr("state.error") : tr("state.ok");
            int w = font.width(tr(listKey(i))) + font.width(state) + 22;

            if (mx >= x && mx < x + w)
                return i;

            x += w + 3;
        }

        return -1;
    }

    private int textX() {
        return ex + 5;
    }

    private int textY() {
        return ey + 4;
    }

    private int visibleLines() {
        return Math.max(1, (eh - 8) / LH);
    }

    private void drawEditor(GuiGraphics g, int mx, int my) {
        g.drawString(font, tr("editor.title"), ex, mainY + 1, theme.accentGold, false);
        String hint = tr("editor.hint");
        g.drawString(font, WorkbenchUi.fit(font, hint, ew - font.width(tr("editor.title")) - 8), ex + font.width(tr("editor.title")) + 6, mainY + 1, theme.muted, false);
        // ME monitor charcoal code surface so syntax-highlighted tokens keep >= 7:1 contrast in both themes.
        theme.drawInsetFrame(g, ex, ey, ew, eh, 0xFF151822);

        String v = field.value();
        List<int[]> lines = field.lines();
        int vis = visibleLines();
        int tx = textX(), ty = textY();
        int sel0 = field.selectionStart(), sel1 = field.selectionEnd();
        int cur = field.cursor();
        int[] match = matchingParens(cur);
        g.enableScissor(ex + 1, ey + 1, ex + ew - 1, ey + eh - 1);

        if (v.isEmpty())
            g.drawString(font, tr("editor.empty"), tx, ty + 1, WorkbenchUi.ID, false);

        for (int li = edScroll; li < lines.size() && li < edScroll + vis; li++) {
            int[] ln = lines.get(li);
            int y = ty + (li - edScroll) * LH;

            // selection
            int a = Math.max(sel0, ln[0]), b = Math.min(sel1, ln[1]);

            if (a < b)
                g.fill(tx + font.width(v.substring(ln[0], a)), y, tx + font.width(v.substring(ln[0], b)), y + LH - 1, 0xA02E5FA8);

            // matched parentheses
            if (match != null)
                for (int m : match)
                    if (m >= ln[0] && m < ln[1]) {
                        int x0 = tx + font.width(v.substring(ln[0], m));
                        g.fill(x0 - 1, y, x0 + font.width(String.valueOf(v.charAt(m))) + 1, y + LH - 1, 0x70FFFFFF);
                    }

            // text, one run per colour
            int x = tx;
            int i = ln[0];

            while (i < ln[1]) {
                int col = i < colors.length ? colors[i] : C_PLAIN;
                int j = i + 1;

                while (j < ln[1] && (j < colors.length ? colors[j] : C_PLAIN) == col)
                    j++;

                String run = v.substring(i, j);
                g.drawString(font, run, x, y + 1, col, false);
                x += font.width(run);
                i = j;
            }

            // problems
            for (Problem p : problems) {
                if (p.end() <= ln[0] || p.start() >= ln[1])
                    continue;

                int s = Math.max(p.start(), ln[0]), e = Math.min(p.end(), ln[1]);

                int x1 = tx + font.width(v.substring(ln[0], s));
                int x2 = tx + font.width(v.substring(ln[0], e));

                if (x2 - x1 < 4)
                    x2 = x1 + 4;

                squiggle(g, x1, x2, y + 9, p.severity() == Severity.ERROR ? 0xFFFF4040 : 0xFFFFC040);

                if (mx >= x1 && mx < x2 && my >= y && my < y + LH)
                    pendingTip = problemTip(p);
            }

            // caret
            if (cur >= ln[0] && cur <= ln[1] && (cur < ln[1] || li == lines.size() - 1 || lines.get(li + 1)[0] > cur)
                    && (Util.getMillis() / 500) % 2 == 0 && picker == null) {
                int x0 = tx + font.width(v.substring(ln[0], cur));
                g.fill(x0, y - 1, x0 + 1, y + LH - 1, 0xFFFFFFFF);
            }
        }

        g.disableScissor();

        if (lines.size() > vis) {
            int track = eh - 4;
            int bar = Math.max(8, track * vis / lines.size());
            int by = ey + 2 + (track - bar) * edScroll / Math.max(1, lines.size() - vis);
            g.fill(ex + ew - 4, by, ex + ew - 2, by + bar, 0x80FFFFFF);
        }
    }

    private static void squiggle(GuiGraphics g, int x1, int x2, int y, int color) {
        for (int x = x1; x < x2; x += 2) {
            int dy = ((x - x1) / 2) % 2;
            g.fill(x, y + dy, Math.min(x + 2, x2), y + dy + 1, color);
        }
    }

    private Tip problemTip(Problem p) {
        boolean err = p.severity() == Severity.ERROR;
        return new Tip().title(tr(err ? "problem.error" : "problem.warning"), err ? WorkbenchUi.ERROR : WorkbenchUi.WARN)
                .note(tr("problem." + p.key(), p.arg() == null ? "" : p.arg()), 0xFFFFFF);
    }

    /** Positions of the parenthesis at/before the cursor and its partner, or null. */
    private int[] matchingParens(int cur) {
        if (expr == null)
            return null;

        List<Token> tk = expr.tokens();
        Deque<Integer> stack = new ArrayDeque<>();
        Map<Integer, Integer> pair = new HashMap<>();

        for (Token t : tk) {
            if (t.kind() == Kind.LP)
                stack.push(t.start());
            else if (t.kind() == Kind.RP && !stack.isEmpty()) {
                int o = stack.pop();
                pair.put(o, t.start());
                pair.put(t.start(), o);
            }
        }

        for (int pos : new int[] {cur, cur - 1})
            if (pair.containsKey(pos))
                return new int[] {pos, pair.get(pos)};

        return null;
    }

    private void drawChips(GuiGraphics g, int mx, int my) {
        g.drawString(font, tr("chips.title"), cx, cy - 11, theme.accentGold, false);
        g.drawString(font, WorkbenchUi.fit(font, tr("chips.hint"), cw - font.width(tr("chips.title")) - 8), cx + font.width(tr("chips.title")) + 6, cy - 11, theme.muted, false);
        theme.drawInsetFrame(g, cx, cy, cw, ch, theme.wellBg);
        g.enableScissor(cx + 1, cy + 1, cx + cw - 1, cy + ch - 1);
        List<Token> tk = expr.tokens();
        int hover = chipAt(mx, my);
        int depth = 0;

        for (int ci = 0; ci < chips.size(); ci++) {
            Chip c = chips.get(ci);
            int y = cy + c.y - chipsScroll;
            boolean over = ci == hover;

            if (draggingChip && ci == pressChip)
                over = false;

            switch (c.kind) {
                case CH_TERM -> drawTermChip(g, c, y, over, mx, draggingChip && hover == ci && chips.get(pressChip).kind == CH_TERM && ci != pressChip);
                case CH_OP -> {
                    Kind k = tk.get(c.token).kind();
                    int bg = over ? 0xFF4A3512 : 0xFF2D210B;
                    g.fill(c.x, y, c.x + c.w, y + c.h, bg);
                    g.renderOutline(c.x, y, c.w, c.h, 0xFFFFD080);
                    g.drawString(font, opName(k), c.x + 4, y + 2, 0xFFFFD26E, false);

                    if (over)
                        pendingTip = new Tip().title(opName(k), WorkbenchUi.TITLE).note(tr("op." + opName(k).toLowerCase(java.util.Locale.ROOT) + ".tip"), 0xFFFFFF)
                                .gap().note(tr("chips.op.tip"), WorkbenchUi.MUTED);
                }
                case CH_NOT -> {
                    int bg = over ? 0xFF5A1E24 : 0xFF3D1619;
                    g.fill(c.x, y, c.x + c.w, y + c.h, bg);
                    g.renderOutline(c.x, y, c.w, c.h, 0xFFFF9696);
                    g.drawString(font, "NOT", c.x + 4, y + 2, 0xFFFF9696, false);

                    if (over)
                        pendingTip = new Tip().title("NOT", C_NOT & 0xFFFFFF).note(tr("chips.not.tip"), 0xFFFFFF);
                }
                case CH_PAREN -> {
                    Kind k = tk.get(c.token).kind();
                    int col = k == Kind.LP ? C_PARENS[depth++ % C_PARENS.length] : C_PARENS[Math.max(0, --depth) % C_PARENS.length];
                    g.drawString(font, k == Kind.LP ? "(" : ")", c.x + 2, y + 4, GuiKitTheme.ensureContrast(col, theme.wellBg, 5.0), false);
                }
                case CH_ADD -> {
                    int bg = over ? 0xFF1F4E2B : 0xFF14341D;
                    g.fill(c.x, y, c.x + c.w, y + c.h, bg);
                    g.renderOutline(c.x, y, c.w, c.h, 0xFF6EFF92);
                    g.drawString(font, "+", c.x + 5, y + 4, 0xFF6EFF92, false);

                    if (over)
                        pendingTip = new Tip().title(tr("chips.add"), WorkbenchUi.GOOD).note(tr("chips.add.tip"), 0xFFFFFF);
                }
                default -> {
                }
            }
        }

        g.disableScissor();

        if (chips.size() <= 1 && expr.tokens().isEmpty())
            g.drawString(font, tr("chips.empty"), cx + 24, cy + 8, GuiKitTheme.ensureContrast(theme.rowMuted, theme.wellBg, 4.7), false);
    }

    private void drawTermChip(GuiGraphics g, Chip c, int y, boolean over, int mx, boolean dropTarget) {
        Token t = expr.tokens().get(c.token);
        String text = t.text();
        boolean neg = negations(c.token) % 2 == 1;
        int col = termColor(text, universe);
        boolean wild = wildcard(text);

        if (wild)
            col = C_WILD;

        if (hasError(t))
            col = C_BAD;

        // Solid dark backlit chip surface guarantees >= 6:1 contrast for syntax colours in both light and dark themes.
        int fill = dropTarget ? 0xFF1F477A : over ? 0xFF283144 : 0xFF1A202D;
        g.fill(c.x, y, c.x + c.w, y + c.h, fill);
        g.renderOutline(c.x, y, c.w, c.h, (over ? 0xFF000000 : 0xCC000000) | (col & 0xFFFFFF));

        // NOT badge / toggle
        boolean overNot = over && mx < c.x + 12;
        g.fill(c.x + 1, y + 1, c.x + 11, y + c.h - 1, neg ? 0xFF6E1A26 : overNot ? 0xFF42222A : 0x00000000);
        g.drawString(font, "!", c.x + 5, y + 4, neg ? 0xFFFFB8B8 : overNot ? 0xFFFF9696 : 0xFF6D768A, false);

        int x = c.x + 12;
        Entry sample = termSample(text);

        if (sample != null)
            smallIcon(g, sample, x, y + 2);
        else
            g.drawString(font, "*", x + 3, y + 4, C_WILD, false);

        x += 13;
        String shown = WorkbenchUi.fit(font, text, 150);
        g.drawString(font, shown, x, y + 4, GuiKitTheme.ensureContrast(col, fill, 5.5), false);
        x += Math.min(150, font.width(text)) + 4;
        String count = countLabel(text);
        g.drawString(font, count, x, y + 4, 0xFF9EA6BC, false);

        boolean overX = over && mx >= c.x + c.w - 9;
        g.drawString(font, "x", c.x + c.w - 7, y + 4, overX ? 0xFFFF7878 : 0xFF9EA6BC, false);

        if (over && !draggingChip) {
            TagUniverse u = universe;
            TagUniverse.Word w = u == null ? null : u.word(text);
            Tip tip = new Tip().title(text, col & 0xFFFFFF);

            if (neg)
                tip.note(tr("chips.negated"), C_NOT & 0xFFFFFF);

            tip.field(tr("chips.kind"), wild ? tr("kind.wild") : w == null ? tr("kind.unknown") : tr("kind." + TagUniverse.kindKey(w.kinds)));
            tip.field(tr("chips.members"), count);

            if (sample != null)
                tip.field(tr("chips.example"), name(sample));

            tip.gap().note(overNot ? tr("chips.not.toggle") : overX ? tr("chips.remove") : tr("chips.term.tip"), WorkbenchUi.MUTED);
            pendingTip = tip;
        }
    }

    private boolean hasError(Token t) {
        for (Problem p : problems)
            if (p.severity() == Severity.ERROR && p.start() < t.end() && p.end() > t.start())
                return true;

        return false;
    }

    private void drawDragGhost(GuiGraphics g, int mx, int my) {
        Chip c = chips.get(pressChip);

        if (c.kind != CH_TERM)
            return;

        String text = expr.tokens().get(c.token).text();
        int w = font.width(text) + 8;
        g.fill(mx + 4, my + 4, mx + 4 + w, my + 18, 0xE0303A4A);
        g.renderOutline(mx + 4, my + 4, w, 14, 0xFFFFD080);
        g.drawString(font, text, mx + 8, my + 7, C_TAG, false);
    }

    private void drawPreview(GuiGraphics g, int mx, int my) {
        Preview p = preview;
        boolean current = p != null && p.list == list && p.text.equals(field.value());
        String head = tr(list == 0 ? "preview.accepts" : "preview.blocks");
        g.drawString(font, head, rx, mainY + 1, theme.accentGold, false);

        if (current && !expr.blank())
            g.drawString(font, WorkbenchUi.fit(font, tr("preview.count", p.items, p.fluids), rw - font.width(head) - 6), rx + font.width(head) + 6, mainY + 1,
                    p.items + p.fluids == 0 ? theme.accentGold : theme.muted, false);

        theme.drawInsetFrame(g, rx, prY, rw, prH, theme.wellBg);
        int wellMuted = GuiKitTheme.ensureContrast(theme.rowMuted, theme.wellBg, 4.7);
        int wellWarn = GuiKitTheme.ensureContrast(theme.accentGold, theme.wellBg, 4.7);
        int wellErr = GuiKitTheme.ensureContrast(theme.error, theme.wellBg, 4.7);
        int cols = Math.max(1, (rw - 4) / 18);
        int rows = Math.max(1, (prH - 16) / 18);

        if (universe == null || !current && p == null) {
            g.drawString(font, tr("preview.loading"), rx + 4, prY + 4, wellMuted, false);
        } else if (expr.blank()) {
            drawWrapped(g, tr(list == 0 ? "preview.whiteOff" : "preview.blackOff"), rx + 4, prY + 4, rw - 8, wellMuted);
        } else if (!expr.valid()) {
            drawWrapped(g, tr("preview.invalid"), rx + 4, prY + 4, rw - 8, wellErr);
        } else if (current) {
            List<Entry> first = p.first;
            int total = p.items + p.fluids;

            if (total == 0)
                drawWrapped(g, tr("preview.none"), rx + 4, prY + 4, rw - 8, wellWarn);

            int maxScroll = Math.max(0, (first.size() + cols - 1) / cols - rows);
            previewScroll = Math.min(previewScroll, maxScroll);
            int start = previewScroll * cols;

            for (int i = start; i < first.size() && i < start + cols * rows; i++) {
                int k = i - start;
                int x = rx + 3 + (k % cols) * 18, y = prY + 3 + (k / cols) * 18;
                Entry e = first.get(i);
                boolean over = mx >= x && mx < x + 18 && my >= y && my < y + 18;

                if (over)
                    g.fill(x, y, x + 18, y + 18, theme.rowHoverBg);

                drawEntry(g, e, x + 1, y + 1);

                if (over)
                    pendingTip = entryTip(e);
            }

            if (total > first.size() || maxScroll > 0) {
                String more = tr("preview.more", Math.max(0, total - Math.min(first.size(), start + cols * rows)));
                g.drawString(font, more, rx + rw - font.width(more) - 4, prY + prH - 11, wellMuted, false);
            }
        } else
            g.drawString(font, tr("preview.loading"), rx + 4, prY + 4, wellMuted, false);

        // what the bus as a whole takes, both lists together
        if (p != null) {
            String bus = p.busAll ? tr("preview.busAll") : tr("preview.bus", p.busItems, p.busFluids);
            g.drawString(font, WorkbenchUi.fit(font, bus, rw - 8), rx + 4, prY + prH - 11, wellMuted, false);
        }
    }

    private void drawWrapped(GuiGraphics g, String text, int x, int y, int w, int color) {
        for (var line : font.split(Component.literal(text), w)) {
            g.drawString(font, line, x, y, color, false);
            y += 10;
        }
    }

    private List<ItemStack> inventoryStacks() {
        List<ItemStack> out = new ArrayList<>();
        Set<Item> seen = new LinkedHashSet<>();

        if (minecraft.player == null)
            return out;

        var inv = minecraft.player.getInventory();

        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);

            if (!s.isEmpty() && seen.add(s.getItem()))
                out.add(s);
        }

        return out;
    }

    private void drawInventory(GuiGraphics g, int mx, int my) {
        g.drawString(font, tr("inv.title"), rx, invY - 11, theme.accentGold, false);
        theme.drawInsetFrame(g, rx, invY, rw, invH, theme.wellBg);
        int wellMuted = GuiKitTheme.ensureContrast(theme.rowMuted, theme.wellBg, 4.7);
        List<ItemStack> stacks = inventoryStacks();
        int cols = Math.max(1, (rw - 4) / 18);
        int rows = Math.max(0, (invH - 14) / 18);

        if (stacks.isEmpty())
            g.drawString(font, tr("inv.empty"), rx + 4, invY + 4, wellMuted, false);

        for (int i = 0; i < stacks.size() && i < cols * rows; i++) {
            int x = rx + 3 + (i % cols) * 18, y = invY + 3 + (i / cols) * 18;
            boolean over = mx >= x && mx < x + 18 && my >= y && my < y + 18;

            if (over)
                g.fill(x, y, x + 18, y + 18, theme.rowHoverBg);

            g.renderItem(stacks.get(i), x + 1, y + 1);

            if (over)
                pendingTip = new Tip().title(stacks.get(i).getHoverName().getString(), 0xFFFFFF).gap().note(tr("icon.click"), WorkbenchUi.MUTED);
        }

        String hint = tr(viewerRoom() > 0 ? "inv.drop" : "inv.hint");
        g.drawString(font, WorkbenchUi.fit(font, hint, rw - 8), rx + 4, invY + invH - 11, wellMuted, false);
    }

    private void drawStatus(GuiGraphics g) {
        int y = mainB + 6;
        String chars = tr("status.chars", field.value().length(), TagExpression.MAX_LENGTH);
        int len = field.value().length();
        int cc = len >= TagExpression.MAX_LENGTH ? theme.error : len > TagExpression.MAX_LENGTH * 9 / 10 ? theme.accentGold : theme.muted;
        g.drawString(font, chars, px + pw - font.width(chars), y, cc, false);
        int room = pw - font.width(chars) - 8;
        String msg;
        int color;

        if (flash != null && Util.getMillis() < flashUntil) {
            msg = flash;
            color = GuiKitTheme.ensureContrast(flashColor, theme.panelBg, 4.7);
        } else {
            Problem first = null;

            for (Problem p : problems)
                if (first == null || p.severity() == Severity.ERROR && first.severity() != Severity.ERROR)
                    first = p;

            if (first != null) {
                boolean err = first.severity() == Severity.ERROR;
                msg = (err ? "✖ " : "⚠ ") + tr("problem." + first.key(), first.arg() == null ? "" : first.arg());

                if (problems.size() > 1)
                    msg += "  " + tr("status.more", problems.size() - 1);

                color = err ? theme.error : theme.accentGold;
            } else if (expr.blank()) {
                msg = tr(list == 0 ? "status.whiteOff" : "status.blackOff");
                color = theme.muted;
            } else {
                msg = "✔ " + tr("status.valid");
                color = theme.accentGreen;
            }
        }

        g.drawString(font, WorkbenchUi.fit(font, msg, room), px, y, color, false);
    }

    private void drawSuggestions(GuiGraphics g, int mx, int my) {
        List<int[]> lines = field.lines();
        String v = field.value();
        int li = lineOf(lines, suggStart);
        int[] ln = lines.get(Math.max(0, li));
        int x = textX() + font.width(v.substring(ln[0], Math.max(ln[0], Math.min(suggStart, ln[1])))) - 2;
        int y = textY() + (li - edScroll + 1) * LH + 1;
        int rowH = 14;
        int w = 0;

        for (Suggestion s : suggestions)
            w = Math.max(w, font.width(s.label) + 12 + 70);

        w = Math.min(Math.max(w, 180), pw - 8);
        int h = suggestions.size() * rowH + 14;

        if (y + h > height - 4)
            y = Math.max(4, textY() + (li - edScroll) * LH - h - 1);

        x = Math.max(px, Math.min(x, px + pw - w));
        suggX = x;
        suggY = y;
        suggW = w;
        g.fill(x, y, x + w, y + h, BOX);
        g.renderOutline(x, y, w, h, BORDER);

        for (int i = 0; i < suggestions.size(); i++) {
            Suggestion s = suggestions.get(i);
            int ry = y + 1 + i * rowH;
            boolean sel = i == suggSel;
            boolean over = mx >= x && mx < x + w && my >= ry && my < ry + rowH;

            if (sel)
                g.fill(x + 1, ry, x + w - 1, ry + rowH, 0x803A5070);
            else if (over)
                g.fill(x + 1, ry, x + w - 1, ry + rowH, WorkbenchUi.HOVER);

            if (s.sample != null)
                smallIcon(g, s.sample, x + 2, ry + 1);

            int col = switch (s.kind) {
                case S_NS -> 0xFFE0E0E0;
                case S_WILD -> C_WILD;
                case S_OP -> C_OP;
                default -> s.kindKey.equals("item") || s.kindKey.equals("fluid") ? C_ID : C_TAG;
            };
            String kindLabel = tr("kind." + s.kindKey);
            String count = s.count < 0 ? "" : String.valueOf(s.count);
            int right = x + w - 3;
            int pillX = WorkbenchUi.tag(g, font, kindLabel, right, ry + 1, col & 0xFFFFFF);
            g.drawString(font, count, pillX - 3 - font.width(count), ry + 3, WorkbenchUi.MUTED, false);
            int textRoom = pillX - 6 - font.width(count) - (x + 16);
            drawSuggestionLabel(g, s, x + 16, ry + 3, textRoom, col);
        }

        Suggestion s = suggestions.get(suggSel);
        String foot = switch (s.kind) {
            case S_NS -> tr("sugg.ns", s.count);
            case S_WILD -> tr("sugg.wild", s.count);
            case S_OP -> tr("op." + (s.insert.startsWith("&") ? "and" : s.insert.startsWith("|") ? "or" : "xor") + ".tip");
            default -> s.sample != null ? tr("sugg.members", s.count, name(s.sample)) : tr("sugg.count", s.count);
        };
        g.fill(x + 1, y + h - 13, x + w - 1, y + h - 1, 0x60303A4A);
        g.drawString(font, WorkbenchUi.fit(font, foot + "  ·  " + tr("sugg.keys"), w - 8), x + 4, y + h - 11, WorkbenchUi.MUTED, false);
    }

    /** The suggestion with the typed part in white and the rest in its colour. */
    private void drawSuggestionLabel(GuiGraphics g, Suggestion s, int x, int y, int room, int col) {
        String label = WorkbenchUi.fit(font, s.label, room);
        String typed = field.value().substring(suggStart, Math.min(field.cursor(), field.value().length()));

        if (s.kind != S_OP && !typed.isEmpty() && label.startsWith(typed)) {
            g.drawString(font, typed, x, y, 0xFFFFFFFF, false);
            g.drawString(font, label.substring(typed.length()), x + font.width(typed), y, col, false);
        } else
            g.drawString(font, label, x, y, col, false);
    }

    private int suggestionAt(double mx, double my) {
        if (!suggOpen || mx < suggX || mx >= suggX + suggW || my < suggY + 1)
            return -1;

        int i = (int) ((my - suggY - 1) / 14);
        return i < suggestions.size() ? i : -1;
    }

    private void drawPicker(GuiGraphics g, int mx, int my) {
        g.fill(0, 0, width, height, 0x90000000);
        int[] b = pickerBox();
        int x0 = b[0], y0 = b[1], w = b[2], h = b[3];
        theme.drawPanel(g, x0, y0, w, h);
        Picker p = picker;

        if (p.stack != null && !p.stack.isEmpty())
            g.renderItem(p.stack, x0 + 6, y0 + 5);
        else if (p.fluid != null && !p.fluid.isEmpty())
            drawFluid(g, p.fluid.getFluid(), x0 + 6, y0 + 5);

        g.drawString(font, WorkbenchUi.fit(font, p.name(), w - 34), x0 + 26, y0 + 5, theme.text, false);
        g.drawString(font, WorkbenchUi.fit(font, tr("picker.title", tr(listKey(list))), w - 34), x0 + 26, y0 + 15, theme.muted, false);

        int rows = pickerRows(b);
        int ly = y0 + 26;
        int listH = Math.max(14, rows * 14);
        theme.drawInsetFrame(g, x0 + 6, ly, w - 12, listH, 0xFF151822);
        p.scroll = Math.max(0, Math.min(p.scroll, p.options.size() - rows));

        for (int i = p.scroll; i < p.options.size() && i < p.scroll + rows; i++) {
            TagUniverse.Option o = p.options.get(i);
            int ry = ly + (i - p.scroll) * 14;
            boolean over = mx >= x0 + 6 && mx < x0 + w - 6 && my >= ry && my < ry + 14;

            if (over)
                g.fill(x0 + 7, ry, x0 + w - 7, ry + 14, 0xFF28344A);
            else if (i % 2 == 1)
                g.fill(x0 + 7, ry, x0 + w - 7, ry + 14, 0xFF1C202E);

            g.renderOutline(x0 + 9, ry + 3, 8, 8, 0xFFB0B8C8);

            if (p.selected[i])
                g.fill(x0 + 11, ry + 5, x0 + 15, ry + 9, 0xFF6EFF92);

            boolean id = (o.kinds() & (TagUniverse.KIND_ITEM_ID | TagUniverse.KIND_FLUID_ID)) != 0;
            int col = id ? C_ID : C_TAG;
            String kind = id ? tr("picker.exact") : tr("kind." + TagUniverse.kindKey(o.kinds()));
            int pill = WorkbenchUi.tag(g, font, kind, x0 + w - 9, ry + 1, col & 0xFFFFFF);
            String count = String.valueOf(o.count());
            g.drawString(font, count, pill - 4 - font.width(count), ry + 3, 0xFF9EA6BC, false);
            g.drawString(font, WorkbenchUi.fit(font, o.id(), pill - 10 - font.width(count) - (x0 + 22)), x0 + 22, ry + 3, col, false);
        }

        if (p.options.size() > rows) {
            String more = (p.scroll + 1) + "-" + Math.min(p.options.size(), p.scroll + rows) + " / " + p.options.size();
            g.drawString(font, more, x0 + w - 8 - font.width(more), y0 + 15, theme.muted, false);
        }

        int fy = y0 + h - 22;
        pickerButton(g, x0 + 4, fy, 86, tr("picker.join", p.join == Kind.OR ? "OR" : "AND"), mx, my, true);
        pickerButton(g, x0 + w - 4 - 70, fy, 70, tr("picker.add", p.count()), mx, my, p.count() > 0);
        pickerButton(g, x0 + w - 4 - 70 - 4 - 56, fy, 56, tr("picker.cancel"), mx, my, true);

        if (mx >= x0 + 4 && mx < x0 + 90 && my >= fy && my < fy + 18)
            WorkbenchUi.drawTip(g, font, new Tip().note(tr("picker.join.tip"), 0xFFFFFF), width, mx, my);
    }

    private void pickerButton(GuiGraphics g, int x, int y, int w, String label, int mx, int my, boolean enabled) {
        boolean over = enabled && mx >= x && mx < x + w && my >= y && my < y + 18;
        theme.drawButtonBg(g, x, y, w, 18, enabled, over);
        int col = !enabled ? theme.btnDisabledText : (over ? theme.btnHoverText : theme.btnText);
        int yOff = theme.buttonTextYOffset(enabled, over);
        g.drawString(font, label, x + (w - font.width(label)) / 2, y + 5 + yOff, col, false);
    }

    private boolean pickerClick(double mx, double my, int button) {
        Picker p = picker;
        int[] b = pickerBox();
        int x0 = b[0], y0 = b[1], w = b[2], h = b[3];

        if (mx < x0 || mx >= x0 + w || my < y0 || my >= y0 + h) {
            picker = null;
            return true;
        }

        int fy = y0 + h - 22;

        if (my >= fy && my < fy + 18) {
            if (mx >= x0 + 4 && mx < x0 + 90)
                p.join = p.join == Kind.OR ? Kind.AND : Kind.OR;
            else if (mx >= x0 + w - 74 && mx < x0 + w - 4)
                pickerAdd();
            else if (mx >= x0 + w - 134 && mx < x0 + w - 78)
                picker = null;

            return true;
        }

        int ly = y0 + 26;
        int i = p.scroll + (int) ((my - ly) / 14);

        if (my >= ly && i >= 0 && i < p.options.size() && i < p.scroll + pickerRows(b))
            p.selected[i] = !p.selected[i];

        return true;
    }

    // ---- icons ----

    private void smallIcon(GuiGraphics g, Entry e, int x, int y) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(0.75f, 0.75f, 1f);
        drawEntry(g, e, 0, 0);
        g.pose().popPose();
    }

    private void drawEntry(GuiGraphics g, Entry e, int x, int y) {
        if (e.key() instanceof Item item)
            g.renderItem(new ItemStack(item), x, y);
        else
            drawFluid(g, (Fluid) e.key(), x, y);
    }

    private void drawFluid(GuiGraphics g, Fluid fluid, int x, int y) {
        var ext = IClientFluidTypeExtensions.of(fluid);
        ResourceLocation tex = ext.getStillTexture();

        if (tex == null)
            return;

        TextureAtlasSprite sprite = minecraft.getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(tex);
        int c = ext.getTintColor();
        g.blit(x, y, 0, 16, 16, sprite, ((c >> 16) & 255) / 255f, ((c >> 8) & 255) / 255f, (c & 255) / 255f, 1f);
    }

    private static String name(Entry e) {
        if (e.key() instanceof Item item)
            return new ItemStack(item).getHoverName().getString();

        return new FluidStack((Fluid) e.key(), 1000).getHoverName().getString();
    }

    private Tip entryTip(Entry e) {
        return new Tip().title(name(e), 0xFFFFFF).id(e.id()).gap().note(tr("icon.click"), WorkbenchUi.MUTED);
    }

    private Entry previewAt(double mx, double my) {
        Preview p = preview;

        if (p == null || p.list != list || !p.text.equals(field.value()) || mx < rx || mx >= rx + rw || my < prY || my >= prY + prH)
            return null;

        int cols = Math.max(1, (rw - 4) / 18), rows = Math.max(1, (prH - 16) / 18);
        int col = (int) ((mx - rx - 3) / 18), row = (int) ((my - prY - 3) / 18);

        if (col < 0 || col >= cols || row < 0 || row >= rows)
            return null;

        int i = (previewScroll + row) * cols + col;
        return i < p.first.size() ? p.first.get(i) : null;
    }

    private ItemStack inventoryAt(double mx, double my) {
        if (mx < rx || mx >= rx + rw || my < invY || my >= invY + invH)
            return null;

        int cols = Math.max(1, (rw - 4) / 18), rows = Math.max(0, (invH - 14) / 18);
        int col = (int) ((mx - rx - 3) / 18), row = (int) ((my - invY - 3) / 18);

        if (col < 0 || col >= cols || row < 0 || row >= rows)
            return null;

        List<ItemStack> stacks = inventoryStacks();
        int i = row * cols + col;
        return i < stacks.size() ? stacks.get(i) : null;
    }

    // ---- editor geometry ----

    private static int lineOf(List<int[]> lines, int pos) {
        for (int i = 0; i < lines.size(); i++) {
            int[] ln = lines.get(i);

            if (pos >= ln[0] && (pos < ln[1] || pos == ln[1] && (i == lines.size() - 1 || lines.get(i + 1)[0] > pos)))
                return i;
        }

        return Math.max(0, lines.size() - 1);
    }

    private void ensureCaretVisible() {
        List<int[]> lines = field.lines();
        int li = lineOf(lines, field.cursor());
        int vis = visibleLines();

        if (li < edScroll)
            edScroll = li;
        else if (li >= edScroll + vis)
            edScroll = li - vis + 1;

        edScroll = Math.max(0, Math.min(edScroll, Math.max(0, lines.size() - vis)));
    }

    private int posAt(double mx, double my) {
        List<int[]> lines = field.lines();
        int li = (int) Math.floor((my - textY()) / LH) + edScroll;
        li = Math.max(0, Math.min(li, lines.size() - 1));
        int[] ln = lines.get(li);
        String v = field.value();
        double rel = mx - textX();
        int x = 0;

        for (int i = ln[0]; i < ln[1]; i++) {
            int cw0 = font.width(String.valueOf(v.charAt(i)));

            if (rel < x + cw0 / 2.0)
                return i;

            x += cw0;
        }

        return ln[1];
    }

    private boolean inEditor(double mx, double my) {
        return mx >= ex && mx < ex + ew && my >= ey && my < ey + eh;
    }

    // ---- input ----

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (picker != null)
            return pickerClick(mx, my, button);

        int si = suggestionAt(mx, my);

        if (si >= 0) {
            suggSel = si;
            acceptSuggestion();
            return true;
        }

        if (suggOpen && !inEditor(mx, my))
            closeSuggestions();

        int tab = tabAt(mx, my);

        if (tab >= 0) {
            setList(tab);
            return true;
        }

        if (inEditor(mx, my)) {
            int pos = posAt(mx, my);
            long now = Util.getMillis();

            if (button == 0 && pos == lastClickPos && now - lastClickAt < 300) {
                selectWordAt(pos);
            } else {
                field.setSelecting(hasShiftDown());
                field.seekCursor(net.minecraft.client.gui.components.Whence.ABSOLUTE, pos);
                field.setSelecting(false);
                selectingDrag = button == 0;
            }

            lastClickAt = now;
            lastClickPos = pos;
            closeSuggestions();
            return true;
        }

        int chip = chipAt(mx, my);

        if (chip >= 0) {
            if (button == 0 && chips.get(chip).kind == CH_TERM && mx >= chips.get(chip).x + 12 && mx < chips.get(chip).x + chips.get(chip).w - 9) {
                pressChip = chip;
                pressX = mx;
                pressY = my;
                draggingChip = false;
            } else
                chipClicked(chip, button, mx);

            return true;
        }

        Entry e = previewAt(mx, my);

        if (e != null) {
            if (e.key() instanceof Item item)
                acceptDrop(new ItemStack(item), null);
            else
                acceptDrop(ItemStack.EMPTY, new FluidStack((Fluid) e.key(), 1000));

            return true;
        }

        ItemStack inv = inventoryAt(mx, my);

        if (inv != null) {
            acceptDrop(inv.copyWithCount(1), null);
            return true;
        }

        boolean handled = super.mouseClicked(mx, my, button);
        // A clicked button keeps focus, and vanilla shows a focused widget's tooltip once the last input was a key:
        // typing in the editor after pressing Scale/Save would pin that tooltip over the toolbar.
        setFocused(null);
        return handled;
    }

    private void selectWordAt(int pos) {
        if (expr == null)
            return;

        for (Token t : expr.tokens())
            if (t.kind() == Kind.TAG && pos >= t.start() && pos <= t.end()) {
                field.select(t.start(), t.end());
                return;
            }
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (picker != null)
            return true;

        if (selectingDrag) {
            int pos = posAt(mx, my);
            field.setSelecting(true);
            field.seekCursor(net.minecraft.client.gui.components.Whence.ABSOLUTE, pos);
            field.setSelecting(false);

            if (my < ey)
                edScroll = Math.max(0, edScroll - 1);
            else if (my > ey + eh)
                ensureCaretVisible();

            return true;
        }

        if (pressChip >= 0) {
            if (!draggingChip && Math.abs(mx - pressX) + Math.abs(my - pressY) > 4)
                draggingChip = true;

            return true;
        }

        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        selectingDrag = false;

        if (pressChip >= 0) {
            int from = pressChip;
            pressChip = -1;

            if (draggingChip) {
                draggingChip = false;
                int to = chipAt(mx, my);

                if (to >= 0 && to != from && chips.get(to).kind == CH_TERM && chips.get(from).kind == CH_TERM)
                    swapTerms(chips.get(from).token, chips.get(to).token);
            } else
                chipClicked(from, button, mx);

            return true;
        }

        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        int d = sy > 0 ? -1 : sy < 0 ? 1 : 0;

        if (picker != null) {
            picker.scroll += d * 2;
            return true;
        }

        if (inEditor(mx, my)) {
            int max = Math.max(0, field.lines().size() - visibleLines());
            edScroll = Math.max(0, Math.min(max, edScroll + d));
            return true;
        }

        if (mx >= cx && mx < cx + cw && my >= cy && my < cy + ch) {
            chipsScroll = Math.max(0, Math.min(Math.max(0, chipsContentH - ch), chipsScroll + d * 10));
            return true;
        }

        if (mx >= rx && mx < rx + rw && my >= prY && my < prY + prH) {
            previewScroll = Math.max(0, previewScroll + d);
            return true;
        }

        return super.mouseScrolled(mx, my, sx, sy);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (picker != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE)
                picker = null;
            else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)
                pickerAdd();

            return true;
        }

        if (suggOpen) {
            switch (key) {
                case GLFW.GLFW_KEY_UP -> {
                    suggSel = (suggSel + suggestions.size() - 1) % suggestions.size();
                    return true;
                }
                case GLFW.GLFW_KEY_DOWN -> {
                    suggSel = (suggSel + 1) % suggestions.size();
                    return true;
                }
                case GLFW.GLFW_KEY_TAB, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                    acceptSuggestion();
                    return true;
                }
                case GLFW.GLFW_KEY_ESCAPE -> {
                    closeSuggestions();
                    return true;
                }
                default -> {
                }
            }
        }

        if (key == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }

        // The event's own modifier bits as well as the live key state, so synthetic key events (the dev check) work too.
        boolean ctrl = hasControlDown() || (mods & (net.minecraft.client.Minecraft.ON_OSX ? GLFW.GLFW_MOD_SUPER : GLFW.GLFW_MOD_CONTROL)) != 0;
        boolean shift = hasShiftDown() || (mods & GLFW.GLFW_MOD_SHIFT) != 0;

        if (ctrl && key == GLFW.GLFW_KEY_Z) {
            if (shift)
                redo();
            else
                undo();

            return true;
        }

        if (ctrl && key == GLFW.GLFW_KEY_Y) {
            redo();
            return true;
        }

        if (ctrl && key == GLFW.GLFW_KEY_S) {
            save();
            return true;
        }

        if (ctrl && key == GLFW.GLFW_KEY_SPACE) {
            updateSuggestions(true, false);
            return true;
        }

        if (ctrl && key == GLFW.GLFW_KEY_TAB) {
            setList(1 - list);
            return true;
        }

        if (key == GLFW.GLFW_KEY_TAB) {
            updateSuggestions(true, false);
            return true;
        }

        if (isPaste(key)) {
            paste();
            closeSuggestions();
            return true;
        }

        if ((key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) && field.value().length() - selectionLength() >= TagExpression.MAX_LENGTH) {
            flash(tr("warn.length", TagExpression.MAX_LENGTH), WorkbenchUi.ERROR);
            return true;
        }

        int kind = key == GLFW.GLFW_KEY_BACKSPACE || key == GLFW.GLFW_KEY_DELETE ? EDIT_DELETE : EDIT_OTHER;
        boolean[] handled = new boolean[1];
        boolean changed = mutate(kind, () -> handled[0] = field.keyPressed(key));

        if (changed && kind == EDIT_DELETE && suggOpen)
            updateSuggestions(false, false);
        else if (!changed || kind != EDIT_DELETE)
            closeSuggestions();

        ensureCaretVisible();
        return handled[0] || super.keyPressed(key, scan, mods);
    }

    @Override
    public boolean charTyped(char c, int mods) {
        if (picker != null)
            return true;

        char n = TagExpression.normalize(c);

        if (n == 0) {
            flash(tr("warn.char", String.valueOf(c)), WorkbenchUi.WARN);
            return true;
        }

        if (insert(String.valueOf(n), EDIT_TYPE)) {
            if (n == ' ')
                updateSuggestions(false, true);
            else if (TagExpression.tagChar(n))
                updateSuggestions(false, false);
            else
                closeSuggestions();
        }

        return true;
    }

    private void flash(String text, int color) {
        flash = text;
        flashColor = color;
        flashUntil = Util.getMillis() + 3500;
    }

    // ---- dev hooks (TagBusCheck) ----

    public String devText() {
        return field.value();
    }

    public String devDoc(int l) {
        return doc[l];
    }

    public int devList() {
        return list;
    }

    public void devSetList(int l) {
        setList(l);
    }

    public boolean devUniverseReady() {
        return universe != null && universeApplied;
    }

    public boolean devSuggestionsOpen() {
        return suggOpen;
    }

    public List<String> devSuggestions() {
        List<String> out = new ArrayList<>();

        for (Suggestion s : suggestions)
            out.add(s.insert);

        return out;
    }

    public int devSuggestionIndex() {
        return suggSel;
    }

    /** Term chips, in order, as their text (with a leading '!' when negated). */
    public List<String> devChips() {
        List<String> out = new ArrayList<>();

        for (Chip c : chips)
            if (c.kind == CH_TERM)
                out.add((negations(c.token) % 2 == 1 ? "!" : "") + expr.tokens().get(c.token).text());

        return out;
    }

    /** Screen rectangle of the term chip with this text (x, y, w, h), or null. */
    public int[] devChipRect(String term) {
        for (Chip c : chips)
            if (c.kind == CH_TERM && expr.tokens().get(c.token).text().equals(term))
                return new int[] {c.x, cy + c.y - chipsScroll, c.w, c.h};

        return null;
    }

    /** {ready, items, fluids, icons} for the open list's current text; ready 0 while it is computing. */
    public int[] devPreview() {
        Preview p = preview;

        if (p == null || p.list != list || !p.text.equals(field.value()) || previewDue > 0)
            return new int[] {0, 0, 0, 0};

        return new int[] {1, p.items, p.fluids, p.first.size()};
    }

    public List<String> devProblems() {
        List<String> out = new ArrayList<>();

        for (Problem p : problems)
            out.add(p.severity() + " " + p.key() + "@" + p.start() + "-" + p.end());

        return out;
    }

    /** The flashed footer message if one is still showing, else null. */
    public String devFlash() {
        return flash != null && Util.getMillis() < flashUntil ? flash : null;
    }

    /** Kind key of each picker option (item, tag, blockTag, ...), parallel to devPickerOptions. */
    public List<String> devPickerKinds() {
        List<String> out = new ArrayList<>();

        if (picker != null)
            for (TagUniverse.Option o : picker.options)
                out.add(TagUniverse.kindKey(o.kinds()));

        return out;
    }

    public boolean devPickerOpen() {
        return picker != null;
    }

    public List<String> devPickerOptions() {
        List<String> out = new ArrayList<>();

        if (picker != null)
            for (TagUniverse.Option o : picker.options)
                out.add(o.id());

        return out;
    }

    /** Screen point of a picker row's checkbox, or null. */
    public int[] devPickerRow(String id) {
        if (picker == null)
            return null;

        int[] b = pickerBox();
        int i = devPickerOptions().indexOf(id);

        if (i < 0)
            return null;

        picker.scroll = Math.max(0, Math.min(i, picker.options.size() - pickerRows(b)));
        return new int[] {b[0] + 9, b[1] + 26 + (i - picker.scroll) * 14 + 7};
    }

    /** Screen point of the picker's Add button. */
    public int[] devPickerAddButton() {
        int[] b = pickerBox();
        return new int[] {b[0] + b[2] - 39, b[1] + b[3] - 13};
    }

    /** Named regions of the layout for the overlap check: x, y, w, h. */
    public Map<String, int[]> devRegions() {
        Map<String, int[]> out = new LinkedHashMap<>();
        int titleW = font.width(title) + 6 + font.width(tr(export ? "sub.export" : "sub.storage")) + 8 + font.width(tr(saved() ? "saved" : "unsaved")) + 6;
        out.put("header", new int[] {px, top, titleW, 14});
        int tabsW = 0;

        for (int i = 0; i < 2; i++) {
            TagExpression e = parsed[i];
            String state = e.blank() ? tr("state.off") : e.hasErrors() ? tr("state.error") : tr("state.ok");
            tabsW += font.width(tr(listKey(i))) + font.width(state) + 22 + 3;
        }

        out.put("tabs", new int[] {px, tabsY, tabsW, 16});
        out.put("editorTitle", new int[] {ex, mainY, ew, 10});
        out.put("editor", new int[] {ex, ey, ew, eh});
        out.put("chipsTitle", new int[] {cx, cy - 12, cw, 10});
        out.put("chips", new int[] {cx, cy, cw, ch});
        out.put("previewTitle", new int[] {rx, mainY, rw, 10});
        out.put("preview", new int[] {rx, prY, rw, prH});
        out.put("invTitle", new int[] {rx, invY - 12, rw, 10});
        out.put("inventory", new int[] {rx, invY, rw, invH});
        out.put("status", new int[] {px, mainB + 5, pw, 10});
        int i = 0;

        for (var r : renderables)
            if (r instanceof Button b)
                out.put("button" + (i++) + ":" + b.getMessage().getString(), new int[] {b.getX(), b.getY(), b.getWidth(), b.getHeight()});

        return out;
    }

    public int[] devPanel() {
        return new int[] {px, top, pw, bottom - top};
    }
}
