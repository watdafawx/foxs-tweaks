package dev.watdafawx.foxstweaks.client.datawb;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import dev.watdafawx.foxstweaks.client.DataWorkbenchScreen;
import dev.watdafawx.foxstweaks.client.WorkbenchLook;
import dev.watdafawx.foxstweaks.client.WorkbenchUi;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import io.github.watdafawx.foxui.PlainEditBox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Removal rules: remove every recipe by output item, input item or tag, recipe type, mod or id. Preview asks the server
 * for the impact list (which live recipes the rule hits); only then does the confirm button save it. Saved rules of
 * every output are listed with a delete button, which is the rule's undo. The Recipes tab's output decides where a new
 * rule goes (KubeJS: a filter in the generated script; a datapack output: one disabled file per hit recipe).
 */
public final class RemovalRulesScreen extends StudioScreen {
    private static final String[] KINDS = {"output", "input", "type", "mod", "id"};
    private static final String[] LABELS = {"Output", "Input", "Type", "Mod", "Id"};
    private static final String[] HINTS = {"item id, e.g. minecraft:stick", "item id or #tag, e.g. #minecraft:planks", "recipe type, e.g. minecraft:smelting",
            "mod id, e.g. create", "recipe id, e.g. minecraft:torch"};
    private static final int IROW = 18, RROW = 22;

    private int kind;
    private String value = "";
    private JsonObject impact;
    private JsonObject rules;
    private boolean waiting;
    private boolean changed;
    private int iScroll, rScroll;
    private int lx, ly, lw, lh, rx, rw;
    private String armedDelete = "";
    private long armedUntil;

    public RemovalRulesScreen(DataWorkbenchScreen wb) {
        super("Removal rules", wb, wb);
        waiting = true;
        send("rules", new JsonObject());
    }

    @Override
    public void receive(JsonObject json) {
        if (!"feature".equals(str(json, "kind")) || !StudioScreen.FEATURE.equals(str(json, "feature")))
            return;

        String op = str(json, "op");

        if ("impact".equals(op)) {
            waiting = false;

            // An answer for a rule the player has changed since is stale.
            if (str(json, "ruleKind").equals(KINDS[kind]) && str(json, "value").equals(value.trim())) {
                impact = json;
                iScroll = 0;

                if (json.has("error"))
                    setStatus(str(json, "error"), false);
                else
                    setStatus(json.get("count").getAsInt() + " recipe" + (json.get("count").getAsInt() == 1 ? "" : "s") + " match. Check the list, then save the rule.", true);
            }
        }
        else if ("rules".equals(op)) {
            waiting = false;
            rules = json;

            if (json.has("written")) {
                changed = true;
                impact = null;
                RecipeTemplateScreen.invalidate();
            }

            if (json.has("message"))
                setStatus(str(json, "message"), !json.has("ok") || json.get("ok").getAsBoolean());
        }
        else if (json.has("message")) {
            waiting = false;
            setStatus(str(json, "message"), !json.has("ok") || json.get("ok").getAsBoolean());
        }

        rebuildWidgets();
    }

    private static String str(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    @Override
    public void onClose() {
        if (changed)
            wb.studioChanged();

        super.onClose();
    }

    @Override
    protected void init() {
        addDisplay();
        lx = 8;
        ly = 40;
        lw = Math.max(170, (width - 16) * 11 / 20);
        lh = height - ly - 48;
        rx = lx + lw + 8;
        rw = width - 8 - rx;
        int kw = 56, pw = 34, vw = 56;
        int x = 8;
        button(LABELS[kind], x, 18, kw, 16, "What the rule matches (click to cycle)", b -> {
            kind = (kind + 1) % KINDS.length;
            impact = null;
            rebuildWidgets();
        });
        x += kw + 2;
        EditBox box = new PlainEditBox(font, x, 18, width - 8 - x - pw - vw - 4, 16, Component.literal("Rule value")).setShadowless(true);
        box.setMaxLength(200);
        box.setValue(value);
        box.setHint(Component.literal(HINTS[kind]).withStyle(ChatFormatting.DARK_GRAY));
        box.setResponder(v -> {
            if (!v.equals(value)) {
                value = v;
                impact = null;
            }
        });
        addRenderableWidget(box);
        x = width - 8 - pw - vw - 2;
        Button pick = button("Pick", x, 18, pw, 16, "Pick the item (or, for Input, a tag)", b -> pick());
        pick.active = kind < 2;
        button("Preview", width - 8 - vw, 18, vw, 16, "List the recipes this rule removes", b -> preview());

        // Saved rules: one delete button per visible row.
        List<JsonObject> rs = ruleRows();

        for (int i = 0; i < visibleRules() && rScroll + i < rs.size(); i++) {
            JsonObject r = rs.get(rScroll + i);
            String key = str(r, "target") + "|" + str(r, "kind") + "|" + str(r, "value");
            boolean armed = key.equals(armedDelete) && System.currentTimeMillis() < armedUntil;
            int bw = armed ? font.width("Sure?") + 8 : 18;
            Button del = button(armed ? "Sure?" : "x", rx + rw - bw - 2, ly + 2 + i * RROW + 2, bw, 16,
                    "Delete this rule: the recipes it removed come back after the reload", b -> delete(r, key));
            del.active = wb.studioPermitted() && !waiting;
        }

        int by = height - 22;
        button("Back", 8, by, 50, 18, null, b -> onClose());
        int n = impact == null || impact.has("error") ? 0 : impact.get("writes").getAsInt();
        Button save = button(n > 0 ? "Save rule (" + n + " recipe" + (n == 1 ? "" : "s") + ")" : "Save rule", width - 8 - 150, by, 150, 18,
                wb.studioPermitted() ? "Save the rule to " + wb.studioTargetLabel() + " and reload" : "Needs op (permission level from the server config)", b -> save());
        save.active = wb.studioPermitted() && !waiting && n > 0;
    }

    private void pick() {
        boolean input = KINDS[kind].equals("input");
        var opt = new ItemPickerScreen.Options(input ? "Rule: recipes using..." : "Rule: recipes making...", input, false, false, false, false);
        ItemPickerScreen.Choice now = value.startsWith("#") ? ItemPickerScreen.Choice.of(null, value.substring(1), 1, 1) : ItemPickerScreen.Choice.of(value.isBlank() ? null : value.trim(), null, 1, 1);
        minecraft.setScreen(new ItemPickerScreen(wb, this, opt, now, c -> {
            value = c.tag() != null ? "#" + c.tag() : c.item();
            impact = null;
            preview();
        }));
    }

    private JsonObject body() {
        JsonObject body = new JsonObject();
        body.addProperty("kind", KINDS[kind]);
        body.addProperty("value", value.trim());
        body.addProperty("target", wb.studioTargetId());
        return body;
    }

    private void preview() {
        if (value.isBlank()) {
            setStatus("Type what to remove first.", false);
            return;
        }

        waiting = true;
        impact = null;
        setStatus("Looking for matching recipes...", true);
        send("impact", body());
        rebuildWidgets();
    }

    private void save() {
        waiting = true;
        setStatus("Saving the rule...", true);
        send("addRule", body());
        rebuildWidgets();
    }

    private void delete(JsonObject r, String key) {
        if (!key.equals(armedDelete) || System.currentTimeMillis() >= armedUntil) {
            armedDelete = key;
            armedUntil = System.currentTimeMillis() + 4000;
            rebuildWidgets();
            return;
        }

        armedDelete = "";
        waiting = true;
        JsonObject body = new JsonObject();
        body.addProperty("kind", str(r, "kind"));
        body.addProperty("value", str(r, "value"));
        body.addProperty("target", str(r, "target"));
        setStatus("Deleting the rule...", true);
        send("deleteRule", body);
        rebuildWidgets();
    }

    private List<JsonObject> ruleRows() {
        List<JsonObject> out = new ArrayList<>();

        if (rules != null && rules.has("rules"))
            for (JsonElement e : rules.getAsJsonArray("rules"))
                out.add(e.getAsJsonObject());

        return out;
    }

    private List<JsonObject> impactRows() {
        List<JsonObject> out = new ArrayList<>();

        if (impact != null && impact.has("ids"))
            for (JsonElement e : impact.getAsJsonArray("ids"))
                out.add(e.getAsJsonObject());

        return out;
    }

    private int visibleImpact() {
        return Math.max(1, (lh - 16) / IROW);
    }

    private int visibleRules() {
        return Math.max(1, (lh - 16) / RROW);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        int step = -(int) Math.signum(sy) * 2;

        if (mx < rx)
            iScroll = Math.max(0, Math.min(Math.max(0, impactRows().size() - visibleImpact()), iScroll + step));
        else {
            rScroll = Math.max(0, Math.min(Math.max(0, ruleRows().size() - visibleRules()), rScroll + step));
            rebuildWidgets();
        }

        return true;
    }

    @Override
    public void tick() {
        super.tick();

        // A delete armed and not confirmed in time goes back to "x".
        if (!armedDelete.isEmpty() && System.currentTimeMillis() >= armedUntil) {
            armedDelete = "";
            rebuildWidgets();
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        WorkbenchUi.text(g, font, title.getString(), 8, 6, WorkbenchUi.TITLE, false);
        String to = "New rules go to " + wb.studioTargetLabel();
        WorkbenchUi.text(g, font, to, width - 8 - 16 - 6 - font.width(to), 6, WorkbenchUi.MUTED, false);
        WorkbenchLook.inset(g, lx, ly, lx + lw, ly + lh);
        WorkbenchLook.inset(g, rx, ly, rx + rw, ly + lh);

        // Left: the impact list.
        List<JsonObject> hits = impactRows();
        String head = impact == null ? "Preview shows what the rule hits." : impact.has("error") ? "Not usable" : impactHead();
        WorkbenchUi.text(g, font, WorkbenchUi.fit(font, head, lw - 8), lx + 4, ly + 4, impact != null && !impact.has("error") ? 0xFFFFFF : WorkbenchUi.MUTED, false);
        var rm = Minecraft.getInstance().getConnection() == null ? null : Minecraft.getInstance().getConnection().getRecipeManager();
        var access = Minecraft.getInstance().getConnection() == null ? null : Minecraft.getInstance().getConnection().registryAccess();

        for (int i = 0; i < visibleImpact() && iScroll + i < hits.size(); i++) {
            JsonObject row = hits.get(iScroll + i);
            int y = ly + 16 + i * IROW;
            String id = str(row, "id");
            ItemStack icon = ItemStack.EMPTY;

            if (rm != null && ResourceLocation.tryParse(id) != null)
                try {
                    icon = rm.byKey(ResourceLocation.parse(id)).map(h -> h.value().getResultItem(access)).orElse(ItemStack.EMPTY);
                } catch (RuntimeException ignored) {
                }

            if (!icon.isEmpty())
                g.renderItem(icon, lx + 2, y + 1);

            String state = str(row, "state");
            String tag = state.equals("nofile") ? "script" : state.equals("taken") ? "skipped" : state.equals("share") ? "shared" : "";
            int right = lx + lw - 4;

            if (!tag.isEmpty())
                right = WorkbenchUi.tag(g, font, tag, right, y + 4, tag.equals("shared") ? WorkbenchUi.MUTED : WorkbenchUi.WARN) - 3;

            WorkbenchUi.text(g, font, WorkbenchUi.fit(font, id, right - lx - 22), lx + 22, y + 5, 0xFFFFFF, false);
        }

        if (impact != null && !impact.has("error") && hits.size() < impact.get("count").getAsInt() && iScroll + visibleImpact() >= hits.size())
            WorkbenchUi.text(g, font, "+" + (impact.get("count").getAsInt() - hits.size()) + " more", lx + 4, ly + lh - 10, WorkbenchUi.MUTED, false);

        // Right: saved rules.
        List<JsonObject> rs = ruleRows();
        WorkbenchUi.text(g, font, rules == null ? "Loading rules..." : rs.isEmpty() ? "No rules yet." : "Saved rules (" + rs.size() + ")", rx + 4, ly + 4, WorkbenchUi.MUTED, false);

        for (int i = 0; i < visibleRules() && rScroll + i < rs.size(); i++) {
            JsonObject r = rs.get(rScroll + i);
            int y = ly + 16 + i * RROW;
            String line = LABELS[java.util.Arrays.asList(KINDS).indexOf(str(r, "kind"))] + ": " + str(r, "value");
            WorkbenchUi.text(g, font, WorkbenchUi.fit(font, line, rw - 30), rx + 4, y + 1, 0xFFFFFF, false);
            int n = r.has("count") ? r.get("count").getAsInt() : 0;
            WorkbenchUi.text(g, font, WorkbenchUi.fit(font, str(r, "targetLabel") + " · " + n + " recipe" + (n == 1 ? "" : "s") + " when saved", rw - 30), rx + 4, y + 11,
                    WorkbenchUi.MUTED, false);
        }

        drawStatus(g, 8, height - 34, width - 16);
    }

    private String impactHead() {
        int count = impact.get("count").getAsInt();
        StringBuilder b = new StringBuilder(count + " recipe" + (count == 1 ? "" : "s") + " match");
        int unreachable = impact.get("unreachable").getAsInt();
        int taken = impact.get("taken").getAsInt();

        if (unreachable > 0)
            b.append(", ").append(unreachable).append(" made by scripts (needs KubeJS)");

        if (taken > 0)
            b.append(", ").append(taken).append(" skipped (file there)");

        return b.toString();
    }

    @Override
    protected void extraLayoutProblems(List<String> out) {
        if (visibleImpact() < 4)
            out.add("impact list shorter than 4 rows");

        if (rw < 120)
            out.add("rules column narrower than 120");
    }

    // ---- dev hooks ----

    public boolean devIdle() {
        return !waiting && rules != null;
    }

    public void devRule(String k, String v) {
        kind = java.util.Arrays.asList(KINDS).indexOf(k);
        value = v;
        impact = null;
        rebuildWidgets();
    }

    public void devPreview() {
        preview();
    }

    public JsonObject devImpact() {
        return waiting ? null : impact;
    }

    public List<String> devImpactIds() {
        return impactRows().stream().map(r -> str(r, "id")).toList();
    }

    /** Presses the Save rule button (false when it is greyed out). */
    public boolean devSave() {
        for (var c : children())
            if (c instanceof Button b && b.getMessage().getString().startsWith("Save rule")) {
                if (!b.active)
                    return false;

                b.onPress();
                return true;
            }

        return false;
    }

    public List<JsonObject> devRules() {
        return ruleRows();
    }

    /** Presses a rule's delete button twice (arm, confirm), as the player would. */
    public boolean devDelete(String k, String v) {
        List<JsonObject> rs = ruleRows();

        for (int i = 0; i < rs.size(); i++)
            if (str(rs.get(i), "kind").equals(k) && str(rs.get(i), "value").equals(v)) {
                JsonObject r = rs.get(i);
                String key = str(r, "target") + "|" + k + "|" + v;
                delete(r, key);
                delete(r, key);
                return true;
            }

        return false;
    }

    public boolean devPick() {
        for (var c : children())
            if (c instanceof Button b && b.getMessage().getString().equals("Pick") && b.active) {
                b.onPress();
                return true;
            }

        return false;
    }
}
