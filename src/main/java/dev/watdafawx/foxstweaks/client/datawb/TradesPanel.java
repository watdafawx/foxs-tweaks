package dev.watdafawx.foxstweaks.client.datawb;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import dev.watdafawx.foxstweaks.client.TradeNames;
import dev.watdafawx.foxstweaks.client.WorkbenchLook;
import dev.watdafawx.foxstweaks.client.WorkbenchUi;
import dev.watdafawx.foxstweaks.client.search.SearchWords;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import io.github.watdafawx.foxui.KitEditBox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import dev.watdafawx.foxstweaks.TextMatch;

/**
 * Villager and wandering trader trades. Three columns: the trade list's source (with search), that source's offers at
 * one level, and the editor of the picked offer. The server ({@code datawb/feature/TradesFeature}) samples the offers
 * and keeps the changes; unsaved edits live here as drafts until saved or discarded.
 */
public final class TradesPanel extends WorkbenchPanel {
    static final String WANDERER = "wanderer";
    private static final String NEW = "new";
    private static final String[] LEVELS = {"Novice", "Apprentice", "Journeyman", "Expert", "Master"};
    private static final int SOURCE_ROW = 12, OFFER_ROW = 22;
    /** Editor x offsets of the item icon and the item box, right of the row labels. */
    private static final int ICON_X = 36, BOX_X = 54;

    /** The open screen's panel, for the dev check. */
    public static TradesPanel current;

    private String source = "minecraft:farmer";
    private int level = 1;
    private boolean rare;
    private String query = "";
    private int sourceScroll, offerScroll;
    private JsonObject sources;
    private boolean sourcesPending;
    private final Map<String, JsonObject> pools = new HashMap<>();
    private final Set<String> pending = new HashSet<>();
    private final Map<String, String> selected = new HashMap<>();
    /** Unsaved edits, per trade ({@code pool|ref}). */
    private final Map<String, TradeForm> drafts = new HashMap<>();
    private String savingDraft = "";
    /** A change is on its way; further writes wait for the answer, so a double click cannot add a trade twice. */
    private boolean awaiting;
    private boolean permitted = true;
    private final List<Button> writeButtons = new ArrayList<>();
    private EditBox searchBox;
    private Button discard;

    private int sx, sw, ox, ow, ex, ew, top, bottom, listTop, listBottom;
    /** Editor row tops: the three items, then the numbers. */
    private final int[] rowY = new int[4];
    private boolean names;
    private int noteY, noteBottom;

    @Override
    public String id() {
        return "trades";
    }

    @Override
    public String label() {
        return "Trades";
    }

    @Override
    public String tooltip() {
        return "Change what villagers and wandering traders offer";
    }

    private String pool() {
        return source.equals(WANDERER) ? "wanderer/" + (rare ? "rare" : "generic") : source + "/" + level;
    }

    private String picked() {
        return selected.getOrDefault(pool(), "");
    }

    private String draftKey(String ref) {
        return pool() + "|" + ref;
    }

    // ---- layout ----

    private void layout() {
        top = host.contentTop();
        bottom = host.contentBottom();
        int width = host.contentWidth();
        sx = host.left();
        sw = Math.max(90, Math.min(118, width * 22 / 100));
        ew = Math.max(196, Math.min(232, width * 46 / 100));
        ow = width - sw - ew - 8;
        ox = sx + sw + 4;
        ex = ox + ow + 4;
        listTop = top + 30;
        listBottom = bottom - 19;
        names = bottom - top >= 170;
        int step = names ? 27 : 18;

        for (int i = 0; i < 4; i++)
            rowY[i] = top + 14 + i * step;

        noteY = rowY[3] + 20;
        noteBottom = bottom - 3;
    }

    @Override
    public void init() {
        current = this;
        layout();
        writeButtons.clear();
        discard = null;
        searchBox = host.add(new KitEditBox(WorkbenchLook::theme, host.font(), sx, top, sw, 16, Component.literal("Search trade sources")));
        searchBox.setHint(Component.literal("search...").withStyle(ChatFormatting.DARK_GRAY));
        SearchWords.of(searchBox, () -> sourceList("").stream().flatMap(s -> Stream.of(s.name, s.id)).toList());
        searchBox.setValue(query);
        searchBox.setResponder(v -> {
            query = v;
            sourceScroll = 0;
        });
        initPools();

        if (sources == null && !sourcesPending)
            requestSources();

        if (!pools.containsKey(pool()) && !pending.contains(pool()))
            requestPool();

        initEditor();
    }

    private void initPools() {
        if (source.equals(WANDERER)) {
            int w = (ow - 2) / 2;
            WorkbenchLook.picked(button("Common", ox, top, w, 16, "The wandering trader picks 5 of these", () -> pickRare(false)), !rare);
            WorkbenchLook.picked(button("Rare", ox + w + 2, top, ow - w - 2, 16, "The wandering trader picks 1 of these", () -> pickRare(true)), rare);
        }
        else {
            int w = (ow - 8) / 5;

            for (int i = 0; i < 5; i++) {
                int l = i + 1;
                WorkbenchLook.picked(button(Integer.toString(l), ox + i * (w + 2), top, i == 4 ? ow - 4 * (w + 2) : w, 16,
                        LEVELS[i] + " (level " + l + ")", () -> {
                            level = l;
                            offerScroll = 0;
                            host.rebuild();
                        }), level == l);
            }
        }

        Button add = button("+ New trade", ox, bottom - 16, ow, 16, "Add an offer to this list", () -> select(NEW));
        add.active = permitted;
    }

    private void pickRare(boolean value) {
        rare = value;
        offerScroll = 0;
        host.rebuild();
    }

    private Button button(String label, int x, int y, int w, int h, String tip, Runnable action) {
        var builder = Button.builder(Component.literal(WorkbenchUi.fit(host.font(), label, w - 4)), b -> action.run()).bounds(x, y, w, h);

        if (tip != null)
            builder.tooltip(Tooltip.create(Component.literal(tip)));

        return host.add(builder.build());
    }

    private void select(String ref) {
        selected.put(pool(), ref);
        host.rebuild();
    }

    // ---- editor ----

    /** The row behind the selection; null for none, a new trade, or one that is gone. */
    private JsonObject row(String ref) {
        JsonObject data = pools.get(pool());

        if (data == null)
            return null;

        for (JsonElement e : data.getAsJsonArray("rows"))
            if (e.getAsJsonObject().get("ref").getAsString().equals(ref))
                return e.getAsJsonObject();

        return null;
    }

    private static String str(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    private static boolean flag(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).getAsBoolean();
    }

    /** What the picked trade is now, as form text; null when it cannot be edited. */
    private TradeForm saved(String ref) {
        if (ref.equals(NEW))
            return TradeForm.NEW;

        JsonObject row = row(ref);

        if (row == null || flag(row, "map") || str(row, "state").equals("removed") || str(row, "state").equals("orphan"))
            return null;

        return row.has("form") ? TradeForm.of(row.getAsJsonObject("form")) : row.has("problem") ? TradeForm.NEW : null;
    }

    private TradeForm form(String ref) {
        TradeForm draft = drafts.get(draftKey(ref));
        return draft != null ? draft : saved(ref);
    }

    private void edit(String ref, int field, String value) {
        TradeForm form = form(ref).with(field, value);

        if (form.equals(saved(ref)))
            drafts.remove(draftKey(ref));
        else
            drafts.put(draftKey(ref), form);

        if (discard != null)
            discard.active = drafts.containsKey(draftKey(ref));
    }

    private EditBox box(String ref, int field, String label, int x, int y, int w, int max) {
        var box = new KitEditBox(WorkbenchLook::theme, host.font(), x, y, w, 16, Component.literal(label));
        box.setMaxLength(max);
        box.setValue(form(ref).get(field));
        box.moveCursorToStart(false);
        box.setResponder(v -> edit(ref, field, v));
        return host.add(box);
    }

    private void initEditor() {
        String ref = picked();
        JsonObject row = row(ref);

        if (ref.isEmpty() || !ref.equals(NEW) && row == null)
            return;

        String state = str(row, "state");
        boolean editable = form(ref) != null;

        if (editable) {
            String[] label = {"Cost 1", "Cost 2", "Result"};
            int padX = ex + 4, innerW = ew - 8;
            int boxX = padX + BOX_X, boxW = innerW - BOX_X - 58;

            for (int i = 0; i < 3; i++) {
                int item = i * 2, y = rowY[i];
                EditBox itemBox = box(ref, item, "Trade " + label[i] + " item", boxX, y, boxW, 32000);

                if (i == 1)
                    itemBox.setHint(Component.literal("(none)").withStyle(ChatFormatting.DARK_GRAY));

                box(ref, item + 1, "Trade " + label[i] + " count", boxX + boxW + 2, y, 22, 2);
                int slot = i;
                button("Held", boxX + boxW + 26, y, 32, 16, "Copy the item in your main hand, with its count and data (enchantments, name...)",
                        () -> copyHeld(ref, slot));
            }

            int third = innerW / 3;
            box(ref, 6, "Trade max uses", padX + 26, rowY[3], third - 30, 6);
            box(ref, 7, "Trade villager xp", padX + third + 16, rowY[3], third - 20, 5);
            box(ref, 8, "Trade price multiplier", padX + 2 * third + 28, rowY[3], innerW - 2 * third - 28, 6);
        }

        // Unified bottom bar actions, right-aligned.
        int by = host.actionBarY(), bh = host.actionBarHeight();
        int right = host.left() + host.contentWidth();
        int ax = right;

        if (editable) {
            int saveW = 46;
            ax -= saveW;
            WorkbenchLook.primary(write("Save", ax, by, saveW, bh, "Save this trade; new offers use it at once", () -> save(ref)));
            int discW = host.font().width("Discard draft") + 10;
            ax -= discW + 2;
            discard = button("Discard draft", ax, by, discW, bh, "Forget the unsaved edit", () -> {
                drafts.remove(draftKey(ref));

                if (ref.equals(NEW))
                    selected.remove(pool());

                host.rebuild();
            });
            discard.active = drafts.containsKey(draftKey(ref));
        }

        if (!ref.equals(NEW)) {
            boolean mine = ref.startsWith("n:");

            switch (state) {
                case "orphan" -> {
                    int w = Math.min(100, host.font().width("Delete this entry") + 8);
                    ax -= w + (editable ? 2 : 0);
                    write("Delete this entry", ax, by, w, bh, "Delete the saved change from the file", () -> act("restore", ref));
                }
                case "removed" -> {
                    int w = Math.min(92, host.font().width("Restore original") + 8);
                    ax -= w + (editable ? 2 : 0);
                    write("Restore original", ax, by, w, bh, "Bring the trade back as it was", () -> act("restore", ref));
                }
                default -> {
                    boolean off = state.equals("off");

                    if (!mine) {
                        int rw = 44;
                        ax -= rw + (editable ? 2 : 0);
                        write("Restore", ax, by, rw, bh, "Undo your changes to this trade",
                                () -> act("restore", ref)).active = permitted && (off || state.equals("changed"));
                    }

                    int delW = 44;
                    ax -= delW + (ax < right ? 2 : 0);
                    write(mine ? "Delete" : "Remove", ax, by, delW, bh,
                            mine ? "Delete the trade you added" : "Take it out of the list; Restore brings it back", () -> act("remove", ref));

                    int disW = 44;
                    ax -= disW + 2;
                    write(off ? "Enable" : "Disable", ax, by, disW, bh,
                            off ? "Offer this trade again" : "Stop offering it, keeping it in the list",
                            () -> act(off ? "on" : "off", ref));
                }
            }
        }

        if (ax < right)
            host.reserveBottomRight(right - ax + 4);
    }

    private Button write(String label, int x, int y, int w, int h, String tip, Runnable action) {
        Button b = button(label, x, y, w, h, tip, action);
        b.active = permitted;
        writeButtons.add(b);
        return b;
    }

    private void copyHeld(String ref, int slot) {
        ItemStack held = Minecraft.getInstance().player.getMainHandItem();

        if (held.isEmpty()) {
            host.status("Your main hand is empty.", false);
            return;
        }

        int count = Math.min(held.getCount(), held.getMaxStackSize());
        edit(ref, slot * 2, TradeItems.serialize(held));
        edit(ref, slot * 2 + 1, Integer.toString(count));
        host.status("Copied " + held.getHoverName().getString() + (slot < 2 && !held.getComponentsPatch().isEmpty()
                ? ". The price asks for exactly this data." : "."), true);
        host.rebuild();
    }

    // ---- requests ----

    private void requestSources() {
        sourcesPending = true;
        JsonObject body = new JsonObject();
        body.addProperty("action", "sources");
        host.send(id(), body);
    }

    private void requestPool() {
        pending.add(pool());
        JsonObject body = new JsonObject();
        body.addProperty("action", "pool");
        body.addProperty("pool", pool());
        host.send(id(), body);
    }

    private void save(String ref) {
        if (awaiting)
            return;

        TradeForm form = form(ref);
        JsonObject body = new JsonObject();
        body.addProperty("action", ref.equals(NEW) ? "add" : "save");
        body.addProperty("pool", pool());
        body.addProperty("ref", ref);
        body.add("trade", form.json());
        savingDraft = draftKey(ref);

        if (body.toString().length() > 200000) {
            host.status("These items carry too much data to save.", false);
            return;
        }

        awaiting = true;
        host.send(id(), body);
    }

    private void act(String action, String ref) {
        if (awaiting)
            return;

        awaiting = true;
        JsonObject body = new JsonObject();
        body.addProperty("action", action);
        body.addProperty("pool", pool());
        body.addProperty("ref", ref);
        savingDraft = action.equals("restore") || action.equals("remove") ? draftKey(ref) : "";
        host.send(id(), body);
    }

    @Override
    public void receive(JsonObject json) {
        permitted = flag(json, "permitted");
        awaiting = false;
        String type = str(json, "type");

        if (type.equals("sources")) {
            sources = json;
            sourcesPending = false;
        }
        else if (type.equals("pool")) {
            String pool = str(json, "pool");
            pools.put(pool, json);
            pending.remove(pool);

            if (flag(json, "saved")) {
                drafts.remove(savingDraft);

                if (json.has("select")) {
                    String select = str(json, "select");
                    selected.put(pool, select);
                }

                requestSources();
            }

            if (json.has("warning"))
                host.status(str(json, "warning"), false);

            if (json.has("error"))
                host.status(str(json, "error"), false);
        }
        else
            return;

        // Only rebuild while this tab is the one on screen.
        if (host.screen().children().contains(searchBox))
            host.rebuild();
    }

    @Override
    public void invalidate() {
        pools.clear();
        pending.clear();
        sources = null;
        sourcesPending = false;
        awaiting = false;
    }

    // ---- input ----

    private record Source(String id, String name, int edits) {
    }

    private List<Source> sourceList() {
        return sourceList(query);
    }

    private List<Source> sourceList(String query) {
        List<Source> out = new ArrayList<>();

        if (sources == null)
            return out;

        for (JsonElement e : sources.getAsJsonArray("professions")) {
            JsonObject p = e.getAsJsonObject();
            String id = p.get("id").getAsString();
            out.add(new Source(id, TradeNames.profession(id), sum(p.getAsJsonArray("edits"))));
        }

        out.sort(Comparator.comparing((Source s) -> s.name.toLowerCase(Locale.ROOT)));
        out.add(0, new Source(WANDERER, "Wandering Trader", sum(sources.getAsJsonArray("wanderer"))));
        String[] words = TextMatch.words(query);
        out.removeIf(s -> !TextMatch.matches(words, s.name, s.id));
        TextMatch.sort(out, words, s -> s.name);

        return out;
    }

    private static int sum(JsonArray a) {
        int n = 0;

        for (JsonElement e : a)
            n += e.getAsInt();

        return n;
    }

    /** The list's refs, a new trade's draft first. */
    private List<String> offerRefs() {
        List<String> out = new ArrayList<>();
        JsonObject data = pools.get(pool());

        if (picked().equals(NEW) || drafts.containsKey(draftKey(NEW)))
            out.add(NEW);

        if (data != null)
            for (JsonElement e : data.getAsJsonArray("rows"))
                out.add(e.getAsJsonObject().get("ref").getAsString());

        return out;
    }

    private int sourceRows() {
        return Math.max(1, (bottom - top - 19) / SOURCE_ROW);
    }

    private int offerRows() {
        return Math.max(1, (listBottom - listTop) / OFFER_ROW);
    }

    private static int clamp(int scroll, int size, int visible) {
        return Math.max(0, Math.min(scroll, size - visible));
    }

    private String sourceAt(double x, double y) {
        if (x < sx || x >= sx + sw || y < top + 19)
            return null;

        List<Source> list = sourceList();
        int i = (int) (y - top - 19) / SOURCE_ROW;
        return i < sourceRows() && i + sourceScroll < list.size() ? list.get(i + sourceScroll).id : null;
    }

    private String offerAt(double x, double y) {
        if (x < ox || x >= ox + ow || y < listTop)
            return null;

        List<String> refs = offerRefs();
        int i = (int) (y - listTop) / OFFER_ROW;
        return i < offerRows() && i + offerScroll < refs.size() ? refs.get(i + offerScroll) : null;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0)
            return false;

        String s = sourceAt(mouseX, mouseY);

        if (s != null) {
            if (!s.equals(source)) {
                source = s;
                offerScroll = 0;
                host.rebuild();
            }

            return true;
        }

        String ref = offerAt(mouseX, mouseY);

        if (ref != null) {
            select(ref);
            return true;
        }

        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        int step = -(int) Math.signum(amount);

        if (mouseX >= sx && mouseX < sx + sw)
            sourceScroll = clamp(sourceScroll + step * 3, sourceList().size(), sourceRows());
        else if (mouseX >= ox && mouseX < ox + ow)
            offerScroll = clamp(offerScroll + step, offerRefs().size(), offerRows());
        else
            return false;

        return true;
    }

    // ---- rendering ----

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY) {
        WorkbenchUi.Tip tip = renderSources(g, mouseX, mouseY);
        WorkbenchUi.Tip offers = renderOffers(g, mouseX, mouseY);
        ItemStack hovered = renderEditor(g, mouseX, mouseY);

        if (offers != null)
            tip = offers;

        if (!hovered.isEmpty())
            g.renderTooltip(host.font(), hovered, mouseX, mouseY);
        else if (tip != null)
            WorkbenchUi.drawTip(g, host.font(), tip, host.screen().width, mouseX, mouseY);
    }

    private WorkbenchUi.Tip renderSources(GuiGraphics g, int mouseX, int mouseY) {
        var font = host.font();
        int y0 = top + 19;
        WorkbenchLook.inset(g, sx, y0 - 1, sx + sw, bottom);
        List<Source> list = sourceList();
        sourceScroll = clamp(sourceScroll, list.size(), sourceRows());
        String over = sourceAt(mouseX, mouseY);
        WorkbenchUi.Tip tip = null;

        if (sources == null)
            WorkbenchUi.text(g, font, "Loading...", sx + 3, y0 + 2, WorkbenchUi.MUTED);
        else if (list.isEmpty())
            WorkbenchUi.text(g, font, "No match", sx + 3, y0 + 2, WorkbenchUi.MUTED);

        for (int i = 0; i < sourceRows() && i + sourceScroll < list.size(); i++) {
            Source s = list.get(i + sourceScroll);
            int y = y0 + i * SOURCE_ROW;

            if (s.id.equals(source))
                WorkbenchUi.fill(g, sx, y, sx + sw, y + SOURCE_ROW, WorkbenchUi.HEADER);

            if (s.id.equals(over)) {
                WorkbenchUi.fill(g, sx, y, sx + sw, y + SOURCE_ROW, WorkbenchUi.HOVER);
                tip = new WorkbenchUi.Tip().title(s.name, WorkbenchUi.TITLE);

                if (!s.id.equals(WANDERER)) {
                    tip.field("Mod", TradeNames.mod(s.id));
                    tip.id(s.id);
                }

                if (s.edits > 0)
                    tip.note(s.edits + (s.edits == 1 ? " change" : " changes") + " of yours", WorkbenchUi.WARN);
            }

            int w = sw - 4 - (s.edits > 0 ? 7 : 0);
            WorkbenchUi.text(g, font, WorkbenchUi.fit(font, s.name, w), sx + 3, y + 2, s.id.equals(source) ? 0xFFFFFF : 0xD0D0D0, false);

            if (s.edits > 0)
                WorkbenchUi.text(g, font, "*", sx + sw - 8, y + 2, WorkbenchUi.WARN, false);
        }

        return tip;
    }

    private ItemStack side(JsonObject row, String key) {
        if (row == null || !row.has(key))
            return ItemStack.EMPTY;

        JsonObject s = row.getAsJsonObject(key);
        return TradeItems.stack(s.get("item").getAsString(), s.get("count").getAsInt());
    }

    /** A form's side as an icon stack. */
    private ItemStack typed(String item, String count) {
        int n;

        try {
            n = Integer.parseInt(count.trim());
        } catch (NumberFormatException e) {
            n = 1;
        }

        return TradeItems.stack(TradeItems.resolve(item), n);
    }

    private void icon(GuiGraphics g, ItemStack stack, int x, int y) {
        if (stack.isEmpty()) {
            g.renderOutline(x + 1, y + 1, 14, 14, 0x40FFFFFF);
            return;
        }

        g.renderItem(stack, x, y);
        g.renderItemDecorations(host.font(), stack, x, y);
    }

    private static String stateName(String state) {
        return switch (state) {
            case "changed" -> "Edited";
            case "added" -> "Added";
            case "off" -> "Off";
            case "removed" -> "Removed";
            case "orphan" -> "Not found";
            default -> "";
        };
    }

    private static int stateColor(String state) {
        return switch (state) {
            case "changed" -> 0x7FB8FF;
            case "added" -> WorkbenchUi.GOOD;
            case "removed", "orphan" -> WorkbenchUi.ERROR;
            default -> WorkbenchUi.MUTED;
        };
    }

    private WorkbenchUi.Tip renderOffers(GuiGraphics g, int mouseX, int mouseY) {
        var font = host.font();
        JsonObject data = pools.get(pool());
        String head;

        if (data == null)
            head = "Loading...";
        else {
            int picks = data.get("picks").getAsInt(), active = data.get("active").getAsInt();
            String who = source.equals(WANDERER) ? "Picks " : LEVELS[level - 1] + ": picks ";
            head = active == 0 ? "No offers here" : who + Math.min(picks, active) + " of " + active;
        }

        WorkbenchUi.text(g, font, WorkbenchUi.fit(font, head, ow), ox + 1, top + 19, WorkbenchUi.MUTED);
        WorkbenchLook.inset(g, ox, listTop - 1, ox + ow, listBottom);
        List<String> refs = offerRefs();
        offerScroll = clamp(offerScroll, refs.size(), offerRows());
        String over = offerAt(mouseX, mouseY);
        WorkbenchUi.Tip tip = null;

        for (int i = 0; i < offerRows() && i + offerScroll < refs.size(); i++) {
            String ref = refs.get(i + offerScroll);
            JsonObject row = row(ref);
            int y = listTop + i * OFFER_ROW;

            if (ref.equals(picked()))
                WorkbenchUi.fill(g, ox, y, ox + ow, y + OFFER_ROW, WorkbenchUi.HEADER);
            else if (i % 2 == 1)
                WorkbenchUi.fill(g, ox, y, ox + ow, y + OFFER_ROW, WorkbenchUi.STRIPE);

            if (ref.equals(over)) {
                WorkbenchUi.fill(g, ox, y, ox + ow, y + OFFER_ROW, WorkbenchUi.HOVER);
                tip = offerTip(row);
            }

            TradeForm draft = drafts.get(draftKey(ref));
            ItemStack a, b, out;

            if (draft != null) {
                a = typed(draft.aItem(), draft.aCount());
                b = typed(draft.bItem(), draft.bCount());
                out = typed(draft.outItem(), draft.outCount());
            }
            else {
                a = side(row, "a");
                b = side(row, "b");
                out = side(row, "out");
            }

            icon(g, a, ox + 1, y + 3);

            if (!b.isEmpty())
                icon(g, b, ox + 18, y + 3);

            WorkbenchUi.text(g, font, ">", ox + 36, y + 7, WorkbenchUi.MUTED, false);
            icon(g, out, ox + 43, y + 3);

            String state = str(row, "state");
            String name = !out.isEmpty() ? out.getHoverName().getString() : state.equals("orphan") ? str(row, "label") : ref.equals(NEW)
                    ? "New trade" : "No offer";
            List<String> marks = new ArrayList<>();

            if (draft != null)
                marks.add("Draft");

            if (!stateName(state).isEmpty())
                marks.add(stateName(state));

            if (flag(row, "random"))
                marks.add("Random");

            if (row != null && row.has("problem"))
                marks.add("Broken");

            int tx = ox + 62, tw = ow - 64;
            boolean dim = state.equals("off") || state.equals("removed") || state.equals("orphan");
            WorkbenchUi.text(g, font, WorkbenchUi.fit(font, name, tw), tx, marks.isEmpty() ? y + 7 : y + 2, dim ? 0x808080 : 0xFFFFFF, false);

            if (!marks.isEmpty())
                WorkbenchUi.text(g, font, WorkbenchUi.fit(font, String.join(", ", marks), tw), tx, y + 12,
                        draft != null ? WorkbenchUi.WARN : row != null && row.has("problem") ? WorkbenchUi.ERROR
                                : state.equals("original") ? WorkbenchUi.WARN : stateColor(state), false);
        }

        return tip;
    }

    private static String amount(ItemStack stack, JsonObject row, String range) {
        String n = row != null && row.has(range)
                ? row.getAsJsonArray(range).get(0).getAsInt() + "-" + row.getAsJsonArray(range).get(1).getAsInt()
                : Integer.toString(stack.getCount());
        return n + " " + stack.getHoverName().getString();
    }

    private String costText(JsonObject row) {
        ItemStack a = side(row, "a"), b = side(row, "b");

        if (a.isEmpty())
            return "";

        return amount(a, row, "aRange") + (b.isEmpty() ? "" : " + " + amount(b, row, "bRange"));
    }

    private WorkbenchUi.Tip offerTip(JsonObject row) {
        if (row == null)
            return new WorkbenchUi.Tip().title("New trade", WorkbenchUi.TITLE).note("Not saved yet.", WorkbenchUi.WARN);

        ItemStack out = side(row, "out");
        var tip = new WorkbenchUi.Tip().title(out.isEmpty() ? str(row, "label") : amount(out, row, "outRange"), WorkbenchUi.TITLE);
        tip.field("Costs", costText(row));

        if (row.has("form")) {
            JsonObject f = row.getAsJsonObject("form");
            tip.field("Uses", str(f, "maxUses"));
            tip.field("Villager XP", str(f, "xp"));
            tip.field("Price multiplier", TradeForm.of(f).multiplier());
        }

        if (flag(row, "random"))
            tip.note("Random: each villager rolls its own. These are samples.", WorkbenchUi.WARN);

        if (row.has("examples")) {
            for (JsonElement e : row.getAsJsonArray("examples")) {
                JsonObject s = e.getAsJsonObject();
                ItemStack stack = TradeItems.stack(s.get("item").getAsString(), 1);

                if (!stack.isEmpty())
                    tip.note("  " + describe(stack), 0xD0D0D0);
            }
        }

        if (row.has("was")) {
            JsonObject was = row.getAsJsonObject("was");
            ItemStack before = side(was, "out");

            if (!before.isEmpty())
                tip.field("Was", costText(was) + " for " + amount(before, was, "outRange"));
        }

        switch (str(row, "state")) {
            case "off" -> tip.note("Turned off: not offered.", WorkbenchUi.MUTED);
            case "removed" -> tip.note("Removed. Restore brings it back.", WorkbenchUi.ERROR);
            case "orphan" -> tip.note("This trade is no longer there (a mod changed or left). Nothing is changed by it.", WorkbenchUi.ERROR);
            default -> {
            }
        }

        tip.note(str(row, "note"), WorkbenchUi.MUTED);
        tip.note(str(row, "problem"), WorkbenchUi.ERROR);
        return tip;
    }

    /** The item's name with its enchantments, the data a sample usually differs in. */
    private static String describe(ItemStack stack) {
        List<Component> lines = new ArrayList<>();
        var level = Minecraft.getInstance().level;

        for (var type : List.of(net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS,
                net.minecraft.core.component.DataComponents.ENCHANTMENTS)) {
            var enchantments = stack.get(type);

            if (enchantments != null)
                enchantments.addToTooltip(net.minecraft.world.item.Item.TooltipContext.of(level), lines::add,
                        net.minecraft.world.item.TooltipFlag.NORMAL);
        }

        String name = stack.getHoverName().getString();

        if (!lines.isEmpty())
            name += " (" + String.join(", ", lines.stream().map(Component::getString).toList()) + ")";

        return name;
    }

    @Override
    public void renderBackground(GuiGraphics g) {
        WorkbenchLook.inset(g, ex, top, ex + ew, bottom);
    }

    private ItemStack renderEditor(GuiGraphics g, int mouseX, int mouseY) {
        var font = host.font();
        int padX = ex + 4, innerW = ew - 8;
        String ref = picked();
        JsonObject row = row(ref);

        if (ref.isEmpty() || !ref.equals(NEW) && row == null) {
            wrap(g, "Pick a trade to change it, or add one with + New trade.", padX, top + 12, innerW, bottom, WorkbenchUi.MUTED);
            wrap(g, "Villagers that already rolled their offers keep them.", padX, top + 40, innerW, bottom, WorkbenchUi.MUTED);
            return ItemStack.EMPTY;
        }

        String state = str(row, "state");
        String title = ref.equals(NEW) ? "New trade" : state.equals("added") || ref.startsWith("n:") ? "Your trade" : "Trade";

        if (flag(row, "random"))
            title += " (random, one sample)";
        else if (!stateName(state).isEmpty() && !ref.startsWith("n:"))
            title += " (" + stateName(state).toLowerCase(Locale.ROOT) + ")";

        WorkbenchUi.text(g, font, WorkbenchUi.fit(font, title, innerW), padX, top + 3, WorkbenchUi.TITLE);
        TradeForm form = form(ref);
        ItemStack hovered = ItemStack.EMPTY;

        if (form == null) {
            // Nothing to type into: show what there is.
            ItemStack out = side(row, "out");
            String what = out.isEmpty() ? str(row, "label") : costText(row) + " for " + amount(out, row, "outRange");
            int y = wrap(g, what, padX, top + 16, innerW, bottom - 4, 0xFFFFFF);
            y = wrap(g, str(row, "note"), padX, y + 3, innerW, bottom - 4, WorkbenchUi.MUTED);

            if (state.equals("orphan"))
                wrap(g, "No trade matches this saved change any more.", padX, y + 3, innerW, bottom - 4, WorkbenchUi.ERROR);
            else if (state.equals("removed"))
                wrap(g, "Removed from the list.", padX, y + 3, innerW, bottom - 4, WorkbenchUi.ERROR);

            return hovered;
        }

        String[] label = {"Cost 1", "Cost 2", "Result"};

        for (int i = 0; i < 3; i++) {
            int y = rowY[i];
            ItemStack stack = typed(form.get(i * 2), form.get(i * 2 + 1));
            WorkbenchUi.text(g, font, label[i], padX, y + 4, WorkbenchUi.MUTED);
            icon(g, stack, padX + ICON_X, y);

            if (!stack.isEmpty() && mouseX >= padX + ICON_X && mouseX < padX + ICON_X + 16 && mouseY >= y && mouseY < y + 16)
                hovered = stack;

            if (names && !form.get(i * 2).isBlank())
                WorkbenchUi.text(g, font, WorkbenchUi.fit(font, stack.isEmpty() ? "Unknown item" : describe(stack), innerW - BOX_X),
                        padX + BOX_X, y + 18, stack.isEmpty() ? WorkbenchUi.ERROR : 0xD0D0D0, false);
        }

        int third = innerW / 3, y = rowY[3] + 4;
        WorkbenchUi.text(g, font, "Uses", padX, y, WorkbenchUi.MUTED);
        WorkbenchUi.text(g, font, "XP", padX + third, y, WorkbenchUi.MUTED);
        WorkbenchUi.text(g, font, "Price", padX + 2 * third + 2, y, WorkbenchUi.MUTED);

        String note = str(row, "problem");
        int color = WorkbenchUi.ERROR;

        if (note.isEmpty()) {
            color = WorkbenchUi.WARN;

            if (flag(row, "random"))
                note = "Saving fixes this random offer to exactly what is shown.";
            else {
                note = str(row, "note");
                color = WorkbenchUi.MUTED;
            }
        }

        wrap(g, note, padX, noteY, innerW, noteBottom, color);
        return hovered;
    }

    /** Draws wrapped text from {@code y}, as many lines as end above {@code maxY}; returns the next free y. */
    private int wrap(GuiGraphics g, String text, int x, int y, int w, int maxY, int color) {
        if (text.isEmpty())
            return y;

        for (FormattedCharSequence line : host.font().split(Component.literal(text), w)) {
            if (y + 9 > maxY)
                break;

            WorkbenchUi.text(g, host.font(), line, x, y, color);
            y += 10;
        }

        return y;
    }

    // ---- dev hooks (TradesCheck) ----

    /** The centre of a source's row, scrolled into view; null when it is not listed. */
    public int[] devSourcePoint(String id) {
        List<Source> list = sourceList();

        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(id)) {
                sourceScroll = clamp(i, list.size(), sourceRows());
                return new int[]{sx + sw / 2, top + 19 + (i - sourceScroll) * SOURCE_ROW + SOURCE_ROW / 2};
            }
        }

        return null;
    }

    public int[] devOfferPoint(String ref) {
        List<String> refs = offerRefs();
        int i = refs.indexOf(ref);

        if (i < 0)
            return null;

        offerScroll = clamp(i, refs.size(), offerRows());
        return new int[]{ox + ow / 2, listTop + (i - offerScroll) * OFFER_ROW + OFFER_ROW / 2};
    }

    public JsonObject devPool() {
        return pools.get(pool());
    }

    public String devPoolId() {
        return pool();
    }

    public String devSelected() {
        return picked();
    }

    public boolean devBusy() {
        return awaiting || !pending.isEmpty() || sourcesPending || !pools.containsKey(pool());
    }

    public boolean devHasDraft(String ref) {
        return drafts.containsKey(draftKey(ref));
    }

    public boolean devFits() {
        // Every widget of this tab stays inside the content area or unified bottom action bar.
        for (var child : host.screen().children())
            if (child instanceof net.minecraft.client.gui.components.AbstractWidget w && w.getY() >= top
                    && !((dev.watdafawx.foxstweaks.client.DataWorkbenchScreen) host.screen()).devFrameWidget(w)
                    && !host.inBounds(w.getX(), w.getY(), w.getWidth(), w.getHeight()))
                return false;

        return rowY[3] + 16 <= bottom && offerRows() >= 3;
    }
}
