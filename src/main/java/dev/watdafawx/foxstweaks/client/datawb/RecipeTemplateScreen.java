package dev.watdafawx.foxstweaks.client.datawb;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.watdafawx.foxstweaks.client.DataWorkbenchNames;
import dev.watdafawx.foxstweaks.client.DataWorkbenchScreen;
import dev.watdafawx.foxstweaks.client.WorkbenchLook;
import dev.watdafawx.foxstweaks.client.WorkbenchUi;
import dev.watdafawx.foxstweaks.client.search.SearchWords;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import io.github.watdafawx.foxui.KitEditBox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import dev.watdafawx.foxstweaks.TextMatch;

/**
 * New recipe from a template: pick any registered recipe type (filter by mod, search), pick which of its recipes to
 * copy, and open the copy in the visual editor under a free {@code kubejs:workbench/...} id. Nothing is written until
 * the editor saves. "Blank shaped" is the old shaped template for the inspected item.
 */
public final class RecipeTemplateScreen extends StudioScreen {
    private static final int ROW = 14;
    private static JsonObject typesCache;
    private static String mod = "";
    private static String query = "";

    private JsonObject types;
    private final List<JsonObject> rows = new ArrayList<>();
    private final List<String> mods = new ArrayList<>();
    private String selType = "";
    private JsonObject template;
    private boolean waiting;
    private int scroll, sScroll;
    private int lx, ly, lw, lh, sx, sw;

    public RecipeTemplateScreen(DataWorkbenchScreen wb) {
        super("New recipe from a type", wb, wb);
        types = typesCache;

        if (types == null) {
            waiting = true;
            send("types", new JsonObject());
        }

        filter();
    }

    @Override
    public void receive(JsonObject json) {
        if (!"feature".equals(str(json, "kind")))
            return;

        String op = str(json, "op");

        if ("types".equals(op)) {
            waiting = false;
            types = json;
            typesCache = json;
            filter();
            rebuildWidgets();
        }
        else if ("template".equals(op) && str(json, "type").equals(selType)) {
            waiting = false;
            template = json;

            if (json.has("error"))
                setStatus(str(json, "error"), false);
            else
                setStatus("Copying " + str(json, "from") + " as " + str(json, "newId") + ".", true);

            rebuildWidgets();
        }
        else if (json.has("message"))
            setStatus(str(json, "message"), !json.has("ok") || json.get("ok").getAsBoolean());
    }

    /** Dropped when the data reloads (a type's recipe count changes). */
    public static void invalidate() {
        typesCache = null;
    }

    private static String str(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    private void filter() {
        rows.clear();
        mods.clear();

        if (types == null)
            return;

        TreeSet<String> ns = new TreeSet<>();
        String q = query.trim().toLowerCase(Locale.ROOT);

        for (JsonElement e : types.getAsJsonArray("types")) {
            JsonObject row = e.getAsJsonObject();
            String type = str(row, "type");
            String n = type.substring(0, type.indexOf(':'));
            ns.add(n);

            if (!mod.isEmpty() && !n.equals(mod))
                continue;

            
            if (!TextMatch.matches(TextMatch.words(q), type, DataWorkbenchNames.recipeType(type)))
                continue;

            rows.add(row);
        }

        // Usable types first (they have recipes to copy), then by id.
        TextMatch.sort(rows, TextMatch.words(q), r -> DataWorkbenchNames.recipeType(str(r, "type")));
        rows.sort((a, b) -> Boolean.compare(!usable(a), !usable(b)));
        mods.addAll(ns);
    }

    private List<String> typeNames() {
        List<String> out = new ArrayList<>();

        if (types != null)
            for (JsonElement e : types.getAsJsonArray("types")) {
                String type = str(e.getAsJsonObject(), "type");
                out.add(type);
                out.add(DataWorkbenchNames.recipeType(type));
            }

        return out;
    }

    private static boolean usable(JsonObject row) {
        return row.get("count").getAsInt() > 0 && !row.has("special");
    }

    @Override
    protected void init() {
        addDisplay();
        lx = 8;
        ly = 40;
        lw = Math.max(160, (width - 16) * 11 / 20);
        lh = height - ly - 48;
        sx = lx + lw + 8;
        sw = width - 8 - sx;
        int modW = Math.min(110, lw / 2);
        EditBox search = new KitEditBox(WorkbenchLook::theme, font, lx, 18, lw - modW - 2, 16, Component.literal("Search"));
        search.setMaxLength(100);
        SearchWords.of(search, this::typeNames);
        search.setValue(query);
        search.setHint(Component.literal("search recipe types").withStyle(ChatFormatting.DARK_GRAY));
        search.setResponder(v -> {
            if (!v.equals(query)) {
                query = v;
                scroll = 0;
                filter();
            }
        });
        addRenderableWidget(search);
        button(mod.isEmpty() ? "All mods" : DataWorkbenchNames.mod(mod), lx + lw - modW, 18, modW, 16, "Show the types of one mod (click to cycle)", b -> {
            int i = mods.indexOf(mod);
            mod = i + 1 >= mods.size() ? "" : mods.get(i + 1);
            scroll = 0;
            filter();
            rebuildWidgets();
        });

        int by = height - 22;
        button("Back", 8, by, 50, 18, null, b -> onClose());
        button("Blank shaped", 60, by, 90, 18, "A blank shaped crafting recipe making the inspected item", b -> blankShaped());
        Button copy = button("Copy and edit", width - 8 - 110, by, 110, 18, "Open a copy of the picked recipe in the visual editor (saved only when you save there)", b -> copy());
        copy.active = template != null && template.has("recipe") && !waiting;
    }

    private void blankShaped() {
        ItemStack stack = host.stack();
        String result = stack.isEmpty() ? "minecraft:stick" : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        String json = "{\"type\":\"minecraft:crafting_shaped\",\"category\":\"misc\",\"pattern\":[\"##\",\"##\"],\"key\":{\"#\":{\"item\":\"minecraft:oak_planks\"}},"
                + "\"result\":{\"id\":\"" + result + "\",\"count\":1}}";
        minecraft.setScreen(new RecipeStudioScreen(wb, "kubejs:workbench/" + ResourceLocation.parse(result).getPath(), JsonParser.parseString(json).getAsJsonObject()));
    }

    private void copy() {
        if (template == null || !template.has("recipe"))
            return;

        minecraft.setScreen(new RecipeStudioScreen(wb, str(template, "newId"), template.getAsJsonObject("recipe")));
    }

    private void pickType(String type) {
        selType = type;
        template = null;
        sScroll = 0;
        waiting = true;
        JsonObject body = new JsonObject();
        body.addProperty("type", type);
        send("template", body);
        rebuildWidgets();
    }

    private void pickSample(String from) {
        waiting = true;
        JsonObject body = new JsonObject();
        body.addProperty("type", selType);
        body.addProperty("from", from);
        send("template", body);
        rebuildWidgets();
    }

    private List<String> samples() {
        List<String> out = new ArrayList<>();

        if (template != null && template.has("samples"))
            for (JsonElement e : template.getAsJsonArray("samples"))
                out.add(e.getAsString());

        return out;
    }

    private static final int S_HEAD = 36, S_ROW = 18;

    private int visibleSamples() {
        return Math.max(1, (lh - S_HEAD) / S_ROW);
    }

    private int visible() {
        return Math.max(1, (lh - 4) / ROW);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sxd, double syd) {
        int step = -(int) Math.signum(syd) * 3;

        if (mx < sx)
            scroll = Math.max(0, Math.min(Math.max(0, rows.size() - visible()), scroll + step));
        else
            sScroll = Math.max(0, Math.min(Math.max(0, samples().size() - visibleSamples()), sScroll + step));

        return true;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0 && my >= ly + 2 && my < ly + 2 + visible() * ROW) {
            int r = (int) (my - ly - 2) / ROW;

            if (mx >= lx && mx < lx + lw && scroll + r < rows.size()) {
                JsonObject row = rows.get(scroll + r);

                if (usable(row))
                    pickType(str(row, "type"));
                else
                    setStatus(row.has("special") ? "Only code-made (special) recipes: nothing to copy." : "No recipe of this type is loaded to copy.", false);

                return true;
            }

        }

        List<String> s = samples();

        if (button == 0 && mx >= sx && mx < sx + sw && my >= ly + S_HEAD) {
            int sr = (int) (my - ly - S_HEAD) / S_ROW;

            if (sr < visibleSamples() && sScroll + sr < s.size()) {
                pickSample(s.get(sScroll + sr));
                return true;
            }
        }

        return super.mouseClicked(mx, my, button);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        WorkbenchUi.text(g, font, WorkbenchUi.fit(font, title.getString(), width - 16), 8, 6, WorkbenchUi.TITLE, false);
        WorkbenchLook.inset(g, lx, ly, lx + lw, ly + lh);
        WorkbenchLook.inset(g, sx, ly, sx + sw, ly + lh);

        if (types == null)
            WorkbenchUi.text(g, font, "Loading recipe types...", lx + 4, ly + 4, WorkbenchUi.MUTED, false);

        for (int i = 0; i < visible() && scroll + i < rows.size(); i++) {
            JsonObject row = rows.get(scroll + i);
            String type = str(row, "type");
            int y = ly + 2 + i * ROW;
            boolean ok = usable(row);

            if (type.equals(selType))
                WorkbenchUi.fill(g, lx, y, lx + lw, y + ROW, 0x6040A0FF);
            else if (mouseX >= lx && mouseX < lx + lw && mouseY >= y && mouseY < y + ROW)
                WorkbenchUi.fill(g, lx, y, lx + lw, y + ROW, WorkbenchUi.HOVER);

            String count = row.has("special") ? "code" : String.valueOf(row.get("count").getAsInt());
            WorkbenchUi.text(g, font, count, lx + lw - 4 - font.width(count), y + 3, WorkbenchUi.MUTED, false);
            WorkbenchUi.text(g, font, WorkbenchUi.fit(font, DataWorkbenchNames.recipeType(type), lw - 14 - font.width(count)), lx + 4, y + 3, ok ? 0xFFFFFF : 0x707070, false);
        }

        // Right: the picked type and which recipe to copy.
        int y = ly + 4;

        if (selType.isEmpty())
            WorkbenchUi.text(g, font, WorkbenchUi.fit(font, "Pick a recipe type on the left.", sw - 8), sx + 4, y, WorkbenchUi.MUTED, false);
        else {
            WorkbenchUi.text(g, font, WorkbenchUi.fit(font, DataWorkbenchNames.recipeType(selType), sw - 8), sx + 4, y, WorkbenchUi.TITLE, false);
            WorkbenchUi.text(g, font, WorkbenchUi.fit(font, selType, sw - 8), sx + 4, y + 10, WorkbenchUi.ID, false);
            WorkbenchUi.text(g, font, WorkbenchUi.fit(font, waiting || template == null ? "Loading..." : "Copy which one? (" + template.get("total").getAsInt() + ")", sw - 8), sx + 4, y + 22, WorkbenchUi.MUTED, false);
            List<String> s = samples();
            String from = template == null ? "" : str(template, "from");

            var conn = minecraft.getConnection();

            for (int i = 0; i < visibleSamples() && sScroll + i < s.size(); i++) {
                int ry = ly + S_HEAD + i * S_ROW;
                String id = s.get(sScroll + i);

                if (id.equals(from))
                    WorkbenchUi.fill(g, sx, ry, sx + sw, ry + S_ROW, 0x6040A0FF);
                else if (mouseX >= sx && mouseX < sx + sw && mouseY >= ry && mouseY < ry + S_ROW)
                    WorkbenchUi.fill(g, sx, ry, sx + sw, ry + S_ROW, WorkbenchUi.HOVER);

                // The result as an icon (from the client's copy of the recipes), then the id.
                ResourceLocation rl = ResourceLocation.tryParse(id);

                if (conn != null && rl != null)
                    try {
                        conn.getRecipeManager().byKey(rl).ifPresent(h -> g.renderItem(h.value().getResultItem(conn.registryAccess()), sx + 2, ry + 1));
                    } catch (RuntimeException ignored) {
                    }

                WorkbenchUi.text(g, font, WorkbenchUi.fit(font, id, sw - 26), sx + 22, ry + 5, 0xFFFFFF, false);
            }
        }

        drawStatus(g, 8, height - 34, width - 16);
    }

    @Override
    protected void extraLayoutProblems(List<String> out) {
        if (visible() < 6)
            out.add("type list shorter than 6 rows");

        if (sw < 100)
            out.add("sample column narrower than 100");
    }

    // ---- dev hooks ----

    public boolean devReady() {
        return types != null && !waiting;
    }

    public List<String> devTypes() {
        return rows.stream().map(r -> str(r, "type")).toList();
    }

    public void devSearch(String q) {
        query = q;
        scroll = 0;
        filter();
        rebuildWidgets();
    }

    /** Clicks the type's row (scrolling it into view first). */
    public boolean devPickType(String type) {
        for (int i = 0; i < rows.size(); i++)
            if (str(rows.get(i), "type").equals(type)) {
                scroll = Math.max(0, Math.min(i, Math.max(0, rows.size() - visible())));
                return mouseClicked(lx + 10, ly + 2 + (i - scroll) * ROW + 5, 0);
            }

        return false;
    }

    public boolean devPickSample(String id) {
        List<String> s = samples();
        int i = s.indexOf(id);

        if (i < 0)
            return false;

        sScroll = i;
        return mouseClicked(sx + 10, ly + S_HEAD + 5, 0);
    }

    public JsonObject devTemplate() {
        return waiting ? null : template;
    }

    public void devCopy() {
        copy();
    }

    public static void devResetFilters() {
        mod = "";
        query = "";
    }
}
