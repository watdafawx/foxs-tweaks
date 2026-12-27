package dev.watdafawx.foxstweaks.client.datawb;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.lwjgl.glfw.GLFW;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;

import dev.watdafawx.foxstweaks.client.DataWorkbenchNames;
import dev.watdafawx.foxstweaks.client.DataWorkbenchScreen;
import dev.watdafawx.foxstweaks.client.WorkbenchLook;
import io.github.watdafawx.foxui.KitSprites;
import dev.watdafawx.foxstweaks.client.WorkbenchUi;
import io.github.watdafawx.foxui.KitEditBox;
import dev.watdafawx.foxstweaks.client.datawb.ItemPickerScreen.Choice;
import dev.watdafawx.foxstweaks.client.datawb.RecipeLayout.Cell;
import dev.watdafawx.foxstweaks.client.datawb.RecipeLayout.Kind;
import dev.watdafawx.foxstweaks.datawb.RecipeSlots;
import dev.watdafawx.foxstweaks.datawb.RecipeSlots.Form;
import dev.watdafawx.foxstweaks.datawb.RecipeSlots.Slot;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.fml.ModList;

/**
 * The visual recipe editor: the recipe's slots on a crafting grid or a generic row (see {@link RecipeLayout}), click a
 * slot to pick an item / tag / count / chance, right-click to take a list slot out, top-level numbers as fields, undo.
 * It edits a copy of the recipe JSON in place (so unknown keys and item components survive) and hands the result back
 * to the Recipes tab, which saves it the usual way (server-side {@code Recipe.CODEC} check, KubeJS or datapack output).
 * With JEI loaded the same recipe can be shown and edited on JEI's own layout for its category.
 */
public final class RecipeStudioScreen extends StudioScreen {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final int RIGHT_W = 132;
    private static final int UNDO_MAX = 60;
    private static boolean jeiOn;

    private JsonObject json;
    private String id;
    private RecipeLayout layout;
    private final Deque<String> undo = new ArrayDeque<>();
    private String lastNumber;
    private String problem;
    private final Map<String, List<ItemStack>> ingredientCache = new HashMap<>();
    private StudioJei jei;
    private boolean jeiOk;
    private int cx, cy, cw, ch, ox, oy, zoom = 1;

    public RecipeStudioScreen(DataWorkbenchScreen wb, String id, JsonObject recipe) {
        super("Recipe editor", wb, wb);
        this.id = id;
        this.json = recipe.deepCopy();
        relayout();
    }

    private void relayout() {
        layout = RecipeLayout.of(json, net.minecraft.client.Minecraft.getInstance().font);
        problem = validate();
        ingredientCache.clear();

        if (jei != null)
            jeiOk = problem == null && holder() != null && jei.show(holder());
    }

    private RegistryOps<JsonElement> ops() {
        var conn = net.minecraft.client.Minecraft.getInstance().getConnection();
        return conn == null ? null : conn.registryAccess().createSerializationContext(JsonOps.INSTANCE);
    }

    /** Null when the recipe decodes here (the server checks again on save), else the codec's complaint. */
    private String validate() {
        var ops = ops();

        if (ops == null)
            return null;

        JsonObject stripped = json.deepCopy();
        stripped.remove("neoforge:conditions");

        try {
            return Recipe.CODEC.parse(ops, stripped).error().map(e -> e.message()).orElse(null);
        } catch (RuntimeException e) {
            return String.valueOf(e.getMessage());
        }
    }

    private RecipeHolder<?> holder() {
        var ops = ops();
        ResourceLocation rl = ResourceLocation.tryParse(id);

        if (ops == null || rl == null)
            return null;

        JsonObject stripped = json.deepCopy();
        stripped.remove("neoforge:conditions");

        try {
            return Recipe.CODEC.parse(ops, stripped).result().map(r -> new RecipeHolder<>(rl, r)).orElse(null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private String type() {
        return json.has("type") && json.get("type").isJsonPrimitive() ? json.get("type").getAsString() : "?";
    }

    // ---- widgets ----

    @Override
    protected void init() {
        addDisplay();
        cx = 8;
        cy = 40;
        cw = width - 16 - RIGHT_W - 6;
        ch = height - cy - 48;
        int rx = width - 8 - RIGHT_W;

        if (jei == null && ModList.get().isLoaded("jei")) {
            jei = dev.watdafawx.foxstweaks.client.compat.RecipeStudioJei.create();
            relayout();
        }

        EditBox idBox = new KitEditBox(WorkbenchLook::theme, font, cx, 18, cw, 16, Component.literal("Recipe id"));
        idBox.setMaxLength(200);
        idBox.setValue(id);
        idBox.setHint(Component.literal("recipe id, e.g. kubejs:my_recipe"));
        idBox.setResponder(v -> {
            id = v.trim();

            if (jei != null)
                jeiOk = problem == null && holder() != null && jei.show(holder());
        });
        addRenderableWidget(idBox);

        // Top-level numbers (cooking time, experience, processing time...).
        int y = 46;
        int shown = 0;

        for (var e : RecipeSlots.numbers(json).entrySet()) {
            if (y + 26 > height - 22 - 40)
                break;

            String key = e.getKey();
            EditBox box = new KitEditBox(WorkbenchLook::theme, font, rx, y + 10, RIGHT_W, 16, Component.literal(key));
            box.setMaxLength(20);
            box.setValue(number(json.get(key)));
            box.setResponder(v -> setNumber(key, v));
            addRenderableWidget(box);
            y += 30;
            shown++;
        }

        hiddenNumbers = RecipeSlots.numbers(json).size() - shown;

        // Bottom row.
        int by = height - 22;
        int x = 8;
        Button u = button("Undo", x, by, 40, 18, "Undo the last change (Ctrl+Z)", b -> undo());
        u.active = !undo.isEmpty();
        x += 42;
        button("Text", x, by, 40, 18, "Put this into the Recipes tab's text box without saving", b -> wb.studioApply(id, GSON.toJson(json), false));
        x += 42;

        if (jei != null) {
            Button j = button(jeiOn ? "Grid" : "JEI", x, by, 40, 18, jeiOn ? "Back to the plain slot layout" : "Edit on JEI's own layout for this recipe type", b -> {
                jeiOn = !jeiOn;
                rebuildWidgets();
            });
            j.active = jeiOk || jeiOn;
            x += 42;
        }

        button("Cancel", x, by, 48, 18, "Back without saving", b -> onClose());
        x += 50;
        Button save = button("Save (" + wb.studioTargetLabel() + ")", x, by, width - 8 - x, 18,
                wb.studioPermitted() ? "Save under the id above to the Recipes tab's output and reload" : "Needs op (permission level from the server config)",
                b -> save());
        save.active = wb.studioPermitted() && validId();
    }

    private int hiddenNumbers;

    private static String number(JsonElement el) {
        double d = el.getAsDouble();
        return d == Math.rint(d) && !el.getAsString().contains(".") ? String.valueOf((long) d) : el.getAsString();
    }

    private void setNumber(String key, String text) {
        JsonElement old = json.get(key);
        JsonPrimitive value;

        try {
            value = text.contains(".") ? new JsonPrimitive(Double.parseDouble(text.trim())) : new JsonPrimitive(Long.parseLong(text.trim()));
        } catch (NumberFormatException e) {
            return;
        }

        if (value.equals(old))
            return;

        // One undo step per field being typed in, not per key press.
        if (!key.equals(lastNumber))
            pushUndo(json.toString());

        lastNumber = key;
        json.add(key, value);
        problem = validate();
    }

    private boolean validId() {
        return ResourceLocation.tryParse(id) != null && id.contains(":");
    }

    private void save() {
        if (!validId()) {
            setStatus("Recipe id must look like namespace:path.", false);
            return;
        }

        wb.studioApply(id, GSON.toJson(json), true);
    }

    private void pushUndo(String state) {
        undo.push(state);

        while (undo.size() > UNDO_MAX)
            undo.removeLast();
    }

    private void undo() {
        if (undo.isEmpty())
            return;

        json = JsonParser.parseString(undo.pop()).getAsJsonObject();
        lastNumber = null;
        relayout();
        setStatus("Undone.", true);
        rebuildWidgets();
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_Z && (mods & GLFW.GLFW_MOD_CONTROL) != 0 && !(getFocused() instanceof EditBox eb && eb.isFocused())) {
            undo();
            return true;
        }

        return super.keyPressed(key, scan, mods);
    }

    // ---- slots ----

    private boolean jeiShown() {
        return jeiOn && jei != null && jeiOk;
    }

    private void place() {
        if (jeiShown()) {
            zoom = 1;
            ox = cx + (cw - jei.width()) / 2;
            oy = cy + (ch - jei.height()) / 2;
            return;
        }

        zoom = Math.max(1, Math.min(3, Math.min((cw - 8) / Math.max(1, layout.w), (ch - 8) / Math.max(1, layout.h))));
        ox = cx + (cw - layout.w * zoom) / 2;
        oy = cy + (ch - layout.h * zoom) / 2;
    }

    private Cell cellAt(double mx, double my) {
        if (jeiShown()) {
            StudioJei.Hit hit = jei.hit(mx, my);
            return hit == null ? null : fromJei(hit);
        }

        double lx = (mx - ox) / zoom;
        double ly = (my - oy) / zoom;

        for (Cell c : layout.cells)
            if (lx >= c.x() && ly >= c.y() && lx < c.x() + RecipeLayout.S && ly < c.y() + RecipeLayout.S)
                return c;

        return null;
    }

    /** The plain-layout cell a JEI slot stands for: grid position for crafting, else the slot showing the same items. */
    private Cell fromJei(StudioJei.Hit hit) {
        if (!hit.output() && hit.gridCell() >= 0 && layout.kind == Kind.SHAPED)
            for (Cell c : layout.cells)
                if (c.grid() == hit.gridCell())
                    return c;

        List<Cell> same = new ArrayList<>();

        for (Cell c : layout.cells) {
            boolean out = c.slot() != null && c.slot().role() == RecipeSlots.Role.OUTPUT;

            if ((c.slot() != null || c.grid() >= 0) && out == hit.output())
                same.add(c);
        }

        if (!hit.items().isEmpty())
            for (Cell c : same)
                if (!java.util.Collections.disjoint(itemsOf(c), hit.items()))
                    return c;

        // An empty crafting cell: the first free one (shapeless order does not follow positions).
        if (hit.items().isEmpty())
            for (Cell c : same)
                if (c.grid() >= 0 && c.slot() == null && layout.kind == Kind.SHAPELESS)
                    return c;

        List<Cell> filled = same.stream().filter(c -> c.slot() != null).toList();
        return hit.index() < filled.size() ? filled.get(hit.index()) : null;
    }

    private Set<String> itemsOf(Cell c) {
        Set<String> out = new HashSet<>();

        for (ItemStack s : allStacks(c))
            out.add(BuiltInRegistries.ITEM.getKey(s.getItem()).toString());

        return out;
    }

    private List<ItemStack> allStacks(Cell c) {
        if (layout.kind == Kind.SHAPED && c.grid() >= 0)
            return layout.grid[c.grid()] == null ? List.of() : ingredient(layout.grid[c.grid()]);

        if (c.slot() == null)
            return List.of();

        Slot s = c.slot();
        JsonElement el = RecipeSlots.get(json, s.path());

        if (el == null)
            return List.of();

        if (s.form() == Form.STACK || s.form() == Form.STRING) {
            ItemStack st = stack(s, el);
            return st.isEmpty() ? List.of() : List.of(st);
        }

        return ingredient(el);
    }

    private ItemStack stack(Slot s, JsonElement el) {
        var ops = ops();

        if (s.form() == Form.STACK && ops != null && el.isJsonObject() && el.getAsJsonObject().has("id")) {
            JsonObject copy = el.getAsJsonObject().deepCopy();
            copy.remove("chance");

            try {
                var r = ItemStack.CODEC.parse(ops, copy).result();

                if (r.isPresent())
                    return r.get();
            } catch (RuntimeException ignored) {
            }
        }

        ItemStack st = stackOf(RecipeSlots.item(json, s)).copy();

        if (!st.isEmpty())
            st.setCount(Math.max(1, Math.min(99, RecipeSlots.count(json, s))));

        return st;
    }

    private List<ItemStack> ingredient(JsonElement el) {
        return ingredientCache.computeIfAbsent(el.toString(), k -> {
            var ops = ops();

            if (ops == null)
                return List.of();

            try {
                return Ingredient.CODEC.parse(ops, el).result().map(i -> List.of(i.getItems())).orElse(List.of());
            } catch (RuntimeException e) {
                return List.of();
            }
        });
    }

    private ItemStack shown(Cell c) {
        List<ItemStack> all = allStacks(c);

        if (all.isEmpty())
            return ItemStack.EMPTY;

        ItemStack s = all.get((int) (System.currentTimeMillis() / 1000 % all.size())).copy();

        if (c.slot() != null && c.slot().form() != Form.STACK && RecipeSlots.countable(c.slot()))
            s.setCount(Math.max(1, Math.min(99, RecipeSlots.count(json, c.slot()))));

        return s;
    }

    /** What the picker offers for this cell, and what it starts with. */
    private ItemPickerScreen.Options options(Cell c) {
        if (c.grid() >= 0 && layout.kind == Kind.SHAPED)
            return new ItemPickerScreen.Options("Crafting grid slot " + (c.grid() + 1), true, false, false, layout.grid[c.grid()] != null, false);

        if (c.grid() >= 0 && c.slot() == null)
            return new ItemPickerScreen.Options("Add an ingredient", true, false, false, false, false);

        Slot s = c.slot() != null ? c.slot() : c.grow();
        boolean tag = s.form() == Form.INGREDIENT || s.form() == Form.ALTERNATIVES || s.form() == Form.CUSTOM;
        String title = (c.grow() != null ? "Add to " : "") + RecipeLayout.nice(s.label());
        return new ItemPickerScreen.Options(title, tag, RecipeSlots.countable(s) || s.form() == Form.STACK, RecipeSlots.chanceable(json, s),
                c.slot() != null && s.inList(), s.form() == Form.STACK || s.form() == Form.STRING);
    }

    private Choice current(Cell c) {
        if (c.grid() >= 0 && layout.kind == Kind.SHAPED) {
            JsonElement el = layout.grid[c.grid()];

            if (el != null && el.isJsonObject()) {
                JsonObject o = el.getAsJsonObject();
                return Choice.of(o.has("item") ? o.get("item").getAsString() : null, o.has("tag") ? o.get("tag").getAsString() : null, 1, 1);
            }

            return null;
        }

        if (c.slot() == null)
            return null;

        return Choice.of(RecipeSlots.item(json, c.slot()), RecipeSlots.tag(json, c.slot()), RecipeSlots.count(json, c.slot()), RecipeSlots.chance(json, c.slot()));
    }

    private void openPicker(Cell c) {
        minecraft.setScreen(new ItemPickerScreen(wb, this, options(c), current(c), choice -> edit(c, choice)));
    }

    private boolean clearable(Cell c) {
        return c.grid() >= 0 && layout.kind == Kind.SHAPED ? layout.grid[c.grid()] != null : c.slot() != null && c.slot().inList();
    }

    /** Applies a picker choice to the cell; on a refusal the recipe is left as it was. */
    private void edit(Cell c, Choice choice) {
        String before = json.toString();
        String err = null;

        if (layout.kind == Kind.SHAPED && c.grid() >= 0) {
            JsonElement[] g = layout.grid.clone();
            g[c.grid()] = choice.clear() ? null : ingredientFor(g[c.grid()], choice);
            RecipeLayout.ShapedGrid.write(json, g);
        }
        else if (c.grid() >= 0 && c.slot() == null) {
            if (!choice.clear())
                json.getAsJsonArray("ingredients").add(ingredientFor(null, choice));
        }
        else if (c.grow() != null) {
            Slot added = RecipeSlots.grow(json, c.grow());
            err = added == null ? "Cannot add to that list." : apply(added, choice);
        }
        else
            err = apply(c.slot(), choice);

        if (err != null) {
            json = JsonParser.parseString(before).getAsJsonObject();
            setStatus(err, false);
            return;
        }

        if (!json.toString().equals(before)) {
            pushUndo(before);
            lastNumber = null;
        }

        relayout();
        setStatus(problem == null ? "Changed. Save to write it." : "Changed, but it does not load yet: see below.", problem == null);
        rebuildWidgets();
    }

    private String apply(Slot s, Choice choice) {
        if (choice.clear())
            return RecipeSlots.clear(json, s);

        if (choice.tag() != null)
            return RecipeSlots.setTag(json, s, choice.tag(), choice.count());

        return RecipeSlots.setItem(json, s, choice.item(), choice.count(), choice.chance());
    }

    private static JsonObject ingredientFor(JsonElement old, Choice choice) {
        JsonObject o = old != null && old.isJsonObject() && RecipeSlots.isIngredient(old.getAsJsonObject()) ? old.getAsJsonObject().deepCopy() : new JsonObject();
        o.remove("item");
        o.remove("tag");

        if (choice.tag() != null)
            o.addProperty("tag", choice.tag());
        else
            o.addProperty("item", choice.item());

        return o;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        Cell c = cellAt(mx, my);

        if (c != null && (c.slot() != null || c.grid() >= 0 || c.grow() != null)) {
            if (button == 1 && clearable(c))
                edit(c, new Choice(null, null, 1, 1, true));
            else if (button == 0)
                openPicker(c);

            return true;
        }

        if (c == null && jeiShown() && mx >= ox && my >= oy && mx < ox + jei.width() && my < oy + jei.height() && jei.hit(mx, my) != null) {
            setStatus("That JEI slot has no place in the recipe JSON; switch to Grid to see every slot.", false);
            return true;
        }

        return super.mouseClicked(mx, my, button);
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        place();
        int rx = width - 8 - RIGHT_W;
        WorkbenchUi.text(g, font, WorkbenchUi.fit(font, "Recipe editor: " + DataWorkbenchNames.recipeType(type()), cw), 8, 6, WorkbenchUi.panelTitle(), false);
        WorkbenchUi.text(g, font, WorkbenchUi.fit(font, "Saves to " + wb.studioTargetLabel(), RIGHT_W), rx, 6, WorkbenchUi.panelMuted(), false);
        String kind = jeiShown() ? "JEI: " + jei.category() : layout.kind == Kind.ROW ? "Slots found in the JSON" : "Crafting grid";
        WorkbenchUi.text(g, font, WorkbenchUi.fit(font, kind, RIGHT_W), rx, 22, WorkbenchUi.panelText(), false);
        WorkbenchUi.text(g, font, WorkbenchUi.fit(font, layout.slots.size() + " slot" + (layout.slots.size() == 1 ? "" : "s"), RIGHT_W), rx, 32, WorkbenchUi.panelMuted(), false);

        int y = 46;

        for (String key : RecipeSlots.numbers(json).keySet()) {
            if (y + 26 > height - 22 - 40)
                break;

            WorkbenchUi.text(g, font, WorkbenchUi.fit(font, RecipeLayout.nice(key), RIGHT_W), rx, y, WorkbenchUi.panelMuted(), false);
            y += 30;
        }

        if (hiddenNumbers > 0)
            WorkbenchUi.text(g, font, WorkbenchUi.fit(font, "+" + hiddenNumbers + " more (Text to edit)", RIGHT_W), rx, y, WorkbenchUi.panelMuted(), false);

        // The hint, bottom of the right column.
        List<FormattedCharSequence> hint = font.split(Component.literal("Click a slot to change it. Right-click takes a list slot out."), RIGHT_W);
        int hy = height - 26 - hint.size() * 10;

        if (hy > y + 10)
            for (FormattedCharSequence line : hint) {
                WorkbenchUi.text(g, font, line, rx, hy, WorkbenchUi.panelMuted(), false);
                hy += 10;
            }

        WorkbenchLook.inset(g, cx, cy, cx + cw, cy + ch);
        Cell hovered = cellAt(mouseX, mouseY);

        if (jeiShown())
            jei.render(g, ox, oy, mouseX, mouseY);
        else
            drawLayout(g, hovered);

        if (problem != null)
            WorkbenchUi.text(g, font, WorkbenchUi.fit(font, "Does not load: " + problem, cw + RIGHT_W), 8, height - 44, WorkbenchUi.panelError(), false);
        else
            WorkbenchUi.text(g, font, WorkbenchUi.fit(font, "Loads as a " + DataWorkbenchNames.recipeType(type()) + " recipe.", cw + RIGHT_W), 8, height - 44, WorkbenchUi.panelGood(), false);

        drawStatus(g, 8, height - 33, width - 16);

        if (jeiShown())
            jei.tooltip(g, mouseX, mouseY);
        else if (hovered != null)
            g.renderComponentTooltip(font, tip(hovered), mouseX, mouseY);
    }

    private void drawLayout(GuiGraphics g, Cell hovered) {
        var pose = g.pose();
        pose.pushPose();
        pose.translate(ox, oy, 0);
        pose.scale(zoom, zoom, 1);

        // Arrow.
        int ax = layout.arrowX, ay = layout.arrowY + 7;
        WorkbenchUi.fill(g, ax, ay, ax + 14, ay + 2, 0xFFB0B0B0);
        WorkbenchUi.fill(g, ax + 10, ay - 2, ax + 12, ay + 4, 0xFFB0B0B0);
        WorkbenchUi.fill(g, ax + 12, ay - 1, ax + 14, ay + 3, 0xFFB0B0B0);

        for (Cell c : layout.cells) {
            int x = c.x(), y = c.y();
            slotBox(g, x, y, c == hovered);

            if (c.grow() != null) {
                WorkbenchUi.text(g, font, "+", x + 6, y + 5, WorkbenchUi.MUTED, false);
                continue;
            }

            ItemStack s = shown(c);

            if (!s.isEmpty()) {
                g.renderItem(s, x + 1, y + 1);
                g.renderItemDecorations(font, s, x + 1, y + 1);
            }
            else if (c.slot() != null && RecipeSlots.get(json, c.slot().path()) != null)
                WorkbenchUi.text(g, font, "?", x + 6, y + 5, WorkbenchUi.ERROR, false);

            pose.pushPose();
            pose.translate(0, 0, 250);
            pose.scale(0.5f, 0.5f, 1);

            if (isTag(c))
                WorkbenchUi.text(g, font, "#", (x + 1) * 2, (y + 1) * 2, WorkbenchUi.TITLE, false);
            else if (c.slot() != null && c.slot().form() == Form.CUSTOM)
                WorkbenchUi.text(g, font, "*", (x + 1) * 2, (y + 1) * 2, WorkbenchUi.TITLE, false);

            if (c.slot() != null && RecipeSlots.chanceable(json, c.slot()) && RecipeSlots.chance(json, c.slot()) < 1) {
                String pct = Math.round(RecipeSlots.chance(json, c.slot()) * 100) + "%";
                WorkbenchUi.text(g, font, pct, (x + 17) * 2 - font.width(pct), (y + 1) * 2, 0xFFE080, true);
            }

            pose.popPose();
        }

        pose.popPose();

        // Labels at normal size, right-aligned against their (zoomed) slot.
        for (Cell c : layout.cells)
            if (c.label() != null)
                WorkbenchUi.text(g, font, c.label(), ox + c.x() * zoom - font.width(c.label()) - 4, oy + c.y() * zoom + (18 * zoom - 8) / 2, WorkbenchUi.MUTED, false);
    }

    private boolean isTag(Cell c) {
        if (layout.kind == Kind.SHAPED && c.grid() >= 0)
            return layout.grid[c.grid()] != null && layout.grid[c.grid()].isJsonObject() && layout.grid[c.grid()].getAsJsonObject().has("tag");

        return c.slot() != null && RecipeSlots.tag(json, c.slot()) != null;
    }

    private void slotBox(GuiGraphics g, int x, int y, boolean hover) {
        // The kit's slot cell (AE2's own on AE2), so the grid matches the rest of the screen in light and dark.
        KitSprites.drawSlot(g, WorkbenchLook.theme(), x, y);
        if (hover)
            WorkbenchUi.fill(g, x + 1, y + 1, x + 17, y + 17, 0x5588C4FF);
    }

    private List<Component> tip(Cell c) {
        WorkbenchUi.Tip t = new WorkbenchUi.Tip();

        if (c.grow() != null) {
            t.title("Add to " + RecipeLayout.nice(c.grow().label()), WorkbenchUi.TITLE);
            t.note("Appends a copy of the last entry with the item you pick.", WorkbenchUi.MUTED);
            return t.lines;
        }

        ItemStack s = shown(c);
        String tag = layout.kind == Kind.SHAPED && c.grid() >= 0 ? isTag(c) ? layout.grid[c.grid()].getAsJsonObject().get("tag").getAsString() : null
                : c.slot() == null ? null : RecipeSlots.tag(json, c.slot());

        if (tag != null)
            t.title("Any #" + tag, WorkbenchUi.TITLE);
        else if (!s.isEmpty())
            t.title(s.getHoverName().getString(), 0xFFFFFF);
        else if (c.slot() != null && RecipeSlots.item(json, c.slot()) != null)
            t.title(RecipeSlots.item(json, c.slot()) + " (not an item here)", WorkbenchUi.WARN);
        else
            t.title(c.grid() >= 0 ? "Empty" : "Custom ingredient", WorkbenchUi.MUTED);

        if (c.grid() >= 0)
            t.field("Slot", "grid " + (c.grid() / 3 + 1) + "," + (c.grid() % 3 + 1));
        else if (c.slot() != null) {
            t.field("Slot", (c.slot().role() == RecipeSlots.Role.OUTPUT ? "output " : "input ") + c.slot().pathString());

            if (RecipeSlots.countable(c.slot()) || c.slot().form() == Form.STACK)
                t.field("Count", String.valueOf(RecipeSlots.count(json, c.slot())));

            if (RecipeSlots.chanceable(json, c.slot()))
                t.field("Chance", Math.round(RecipeSlots.chance(json, c.slot()) * 1000) / 10.0 + "%");

            JsonElement el = RecipeSlots.get(json, c.slot().path());

            if (el != null && el.isJsonObject() && el.getAsJsonObject().has("components"))
                t.note("Has item components (kept).", WorkbenchUi.MUTED);
        }

        t.note("Click to change" + (clearable(c) ? ", right-click to take out." : "."), WorkbenchUi.MUTED);

        if (!s.isEmpty())
            t.id(BuiltInRegistries.ITEM.getKey(s.getItem()).toString());

        return t.lines;
    }

    @Override
    protected void extraLayoutProblems(List<String> out) {
        place();

        if (!jeiShown() && (layout.w * zoom > cw || layout.h * zoom > ch))
            out.add("recipe layout bigger than its canvas: " + layout.w * zoom + "x" + layout.h * zoom + " > " + cw + "x" + ch);

        if (jeiShown() && (jei.width() > cw || jei.height() > ch))
            out.add("JEI layout bigger than the canvas");

        if (ch < 60)
            out.add("canvas shorter than 60");
    }

    // ---- dev hooks ----

    public JsonObject devJson() {
        return json;
    }

    public String devKind() {
        return layout.kind.name();
    }

    public String devProblem() {
        return problem;
    }

    public int devCells() {
        return layout.cells.size();
    }

    /** Index of the cell for a grid position, a slot path ("results/1") or "+results" (the list's add cell); -1 if none. */
    public int devCell(String which) {
        for (int i = 0; i < layout.cells.size(); i++) {
            Cell c = layout.cells.get(i);

            if (which.startsWith("grid") && c.grid() == Integer.parseInt(which.substring(4)))
                return i;

            if (which.startsWith("+") && c.grow() != null && String.join("/", c.grow().listPath().stream().map(String::valueOf).toList()).equals(which.substring(1)))
                return i;

            if (c.slot() != null && c.slot().pathString().equals(which))
                return i;
        }

        return -1;
    }

    /** Clicks the middle of a cell with the real mouse handler (left opens the picker, right takes it out). */
    public boolean devClickCell(int index, int button) {
        if (index < 0 || index >= layout.cells.size())
            return false;

        place();
        Cell c = layout.cells.get(index);
        return mouseClicked(ox + (c.x() + 9) * zoom, oy + (c.y() + 9) * zoom, button);
    }

    public boolean devSetNumber(String key, String value) {
        for (var c : children())
            if (c instanceof EditBox eb && eb.getMessage().getString().equals(key)) {
                eb.setValue(value);
                return true;
            }

        return false;
    }

    public void devSetId(String value) {
        for (var c : children())
            if (c instanceof EditBox eb && eb.getMessage().getString().equals("Recipe id"))
                eb.setValue(value);
    }

    public void devUndo() {
        undo();
    }

    public int devUndoDepth() {
        return undo.size();
    }

    public void devSave() {
        save();
    }

    public boolean devJeiAvailable() {
        return jei != null && jeiOk;
    }

    public void devJei(boolean on) {
        jeiOn = on;
        rebuildWidgets();
    }

    public boolean devJeiShown() {
        return jeiShown();
    }

    /** Clicks a JEI slot (role, index in JEI's order) as the player would. */
    public boolean devJeiClick(boolean output, int index) {
        if (!jeiShown())
            return false;

        // The JEI layout knows its position from the last frame drawn.
        int[] p = jei.slotCenter(output, index);
        return p != null && mouseClicked(p[0], p[1], 0);
    }

    public static void devResetJei() {
        jeiOn = false;
    }
}
