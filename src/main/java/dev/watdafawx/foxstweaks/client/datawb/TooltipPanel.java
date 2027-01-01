package dev.watdafawx.foxstweaks.client.datawb;

import io.github.watdafawx.foxui.KitEditBox;
import com.google.gson.*;
import java.util.*;
import dev.watdafawx.foxstweaks.client.WorkbenchLook;
import dev.watdafawx.foxstweaks.client.WorkbenchTextBox;
import dev.watdafawx.foxstweaks.client.WorkbenchUi;
import dev.watdafawx.foxstweaks.client.search.SearchWords;
import dev.watdafawx.foxstweaks.datawb.feature.TooltipRules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import dev.watdafawx.foxstweaks.TextMatch;

public final class TooltipPanel extends WorkbenchPanel {
    private String key = "", text = "", hide = "", search = "", original = "";
    private boolean replace, under, shift, browser, loaded, permitted;
    private int scroll, previewScroll;
    private List<TooltipRules.Rule> rules = List.of();
    private List<TooltipRules.Rule> synced = TooltipClient.rules();
    private static TooltipPanel active;
    public static TooltipPanel active() { return active; }
    @Override public String id() { return "tooltips"; }
    @Override public String label() { return "Tooltips"; }
    @Override public String tooltip() { return "Edit item descriptions; colours and styles with & codes"; }
    private Button button(String label, int x, int y, int w, Runnable run) {
        return button(label, null, x, y, w, run);
    }
    private Button button(String label, String tip, int x, int y, int w, Runnable run) {
        return host.add(Button.builder(Component.literal(label), b -> run.run()).bounds(x, y, w, 18)
                .tooltip(tip == null ? null : Tooltip.create(Component.literal(tip))).build());
    }
    /** Room for the three captions over the buttons; a very low screen has only their tooltips. */
    private int captions() { return host.contentBottom() - host.contentTop() >= 160 ? 10 : 0; }
    private EditBox box(String label, String value, int x, int y, int w, java.util.function.Consumer<String> set) {
        var b = host.add(new KitEditBox(WorkbenchLook::theme, host.font(), x, y, w, 18, Component.literal(label)));
        b.setMaxLength(4000);
        // Registered before the first value, so a restored query is judged by the rule names.
        if (label.equals("Search rules"))
            SearchWords.of(b, () -> rules.stream().flatMap(r -> java.util.stream.Stream.of(name(r.key()), r.key())).toList());
        b.setValue(value); b.moveCursorToStart(false); b.setResponder(set); b.setHint(Component.literal(label).withColor(WorkbenchUi.MUTED)); return b;
    }
    @Override public void init() {
        if (Boolean.getBoolean("foxstweaks.tooltipCheck")) active = this;
        int x = host.left(), y = host.contentTop(), w = (host.contentWidth() - 10) / 2;
        if (key.isEmpty() && !host.stack().isEmpty()) key = BuiltInRegistries.ITEM.getKey(host.stack().getItem()).toString();
        button(browser ? "Edit rule" : "Browse rules", x, y, w / 2 - 2, () -> { browser = !browser; host.rebuild(); });
        button("Use picked item", x + w / 2 + 2, y, w / 2 - 2, () -> {
            if (!host.stack().isEmpty()) select(rules.stream().filter(r -> r.key().equals(BuiltInRegistries.ITEM.getKey(host.stack().getItem()).toString())).findFirst().orElse(new TooltipRules.Rule(BuiltInRegistries.ITEM.getKey(host.stack().getItem()).toString(), "", "", false, false, false)));
        });
        if (browser) {
            box("Search rules", search, x, y + 22, w, s -> { search = s; scroll = 0; });
        } else {
            box("Item id or #tag", key, x, y + 22, w, s -> key = s);
            int third = w / 3;
            y += captions();
            button(replace ? "Replace" : "Add lines", "Action: add the lines below, or replace everything under the name with them", x, y + 44, third - 2, () -> { replace = !replace; host.rebuild(); });
            button(under ? "Under name" : "At end", "Where: right under the item name, or at the end of the tooltip", x + third, y + 44, third - 2, () -> { under = !under; host.rebuild(); });
            button(shift ? "Shift only" : "Always", "When: always, or only while Shift is held", x + third * 2, y + 44, w - third * 2, () -> { shift = !shift; host.rebuild(); });
            int h = Math.max(16, host.contentBottom() - y - 102);
            var edit = host.add(new WorkbenchTextBox(host.font(), x, y + 66, w - WorkbenchTextBox.BAR, h, Component.literal("Lines; &a green, &l bold"), Component.literal("Tooltip lines")));
            edit.setCharacterLimit(16000); edit.setValue(text); edit.setValueListener(s -> text = s);
            box("Hide lines containing text", hide, x, host.contentBottom() - 18, w, s -> hide = s);
            int by = host.actionBarY(), bh = host.actionBarHeight(), right = host.left() + host.contentWidth();
            Button save = WorkbenchLook.primary(host.add(Button.builder(Component.literal("Save"), b -> send("save")).bounds(right - 52, by, 52, bh).build()));
            save.active = permitted;
            Button del = host.add(Button.builder(Component.literal("Delete"), b -> send("delete")).bounds(right - 104, by, 50, bh).build());
            del.active = permitted && !original.isEmpty();
            host.reserveBottomRight(108);
        }
        if (!loaded) { loaded = true; JsonObject b = new JsonObject(); b.addProperty("action", "list"); host.send(id(), b); }
    }
    private TooltipRules.Rule draft() { return TooltipRules.read(raw()); }
    private JsonObject raw() {
        return TooltipRules.json(new TooltipRules.Rule(key, text, hide, replace, under, shift));
    }
    private void send(String action) {
        try {
            JsonObject b = action.equals("save") ? TooltipRules.json(draft()) : raw();
            b.addProperty("action", action); b.addProperty("oldKey", original);
            if (action.equals("delete")) b.addProperty("key", original);
            host.send(id(), b);
        } catch (IllegalArgumentException e) { host.status(e.getMessage(), false); }
    }
    private void select(TooltipRules.Rule r) {
        original = r.key(); key = r.key(); text = r.lines(); hide = r.hide(); replace = r.replace(); under = r.underName(); shift = r.shift();
        browser = false; previewScroll = 0; host.rebuild();
    }
    @Override public void receive(JsonObject json) {
        if (json.has("rules")) {
            rules = TooltipRules.parse(json.get("rules").toString());
            permitted = json.has("permitted") && json.get("permitted").getAsBoolean();
            original = rules.stream().anyMatch(r -> r.key().equals(key)) ? key : "";
            host.rebuild();
        }
        if (json.has("message")) host.status(json.get("message").getAsString(), json.has("ok") && json.get("ok").getAsBoolean());
    }
    private String name(String id) {
        if (!id.startsWith("#")) return dev.watdafawx.foxstweaks.client.DataWorkbenchNames.itemName(id);
        return "Tag: " + dev.watdafawx.foxstweaks.client.DataWorkbenchNames.words(id.substring(id.indexOf(':') + 1));
    }
    private List<TooltipRules.Rule> filtered() {
        String[] words = TextMatch.words(search);
        var out = new java.util.ArrayList<>(rules.stream().filter(r -> TextMatch.matches(words, name(r.key()), r.key())).toList());
        TextMatch.sort(out, words, r -> name(r.key()));
        return out;
    }
    private ItemStack sample() {
        if (!host.stack().isEmpty()) return host.stack();
        try {
            if (!key.startsWith("#")) return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(key)));
            var tag = net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM, ResourceLocation.parse(key.substring(1)));
            return BuiltInRegistries.ITEM.getTag(tag).flatMap(s -> s.stream().findFirst()).map(h -> new ItemStack(h.value())).orElse(ItemStack.EMPTY);
        } catch (Exception e) { return ItemStack.EMPTY; }
    }
    public List<Component> preview() {
        ItemStack stack = sample(); if (stack.isEmpty()) return List.of(Component.literal("Pick an item to preview."));
        var mc = Minecraft.getInstance(); List<Component> lines;
        TooltipClient.nativeOnly = true;
        try { lines = new ArrayList<>(stack.getTooltipLines(Item.TooltipContext.of(mc.level), mc.player, TooltipFlag.NORMAL)); }
        finally { TooltipClient.nativeOnly = false; }
        var draftRules = new ArrayList<>(rules);
        draftRules.removeIf(r -> r.key().equals(original) || r.key().equals(key));
        try { draftRules.add(draft()); } catch (Exception ignored) {}
        draftRules.sort(Comparator.comparing(TooltipRules.Rule::key));
        TooltipClient.apply(stack, lines, draftRules, net.minecraft.client.gui.screens.Screen.hasShiftDown());
        return lines;
    }
    @Override public void render(GuiGraphics g, int mx, int my) {
        int x = host.left(), y = host.contentTop(), w = (host.contentWidth() - 10) / 2, rx = x + w + 10, bottom = host.contentBottom();
        if (browser) {
            WorkbenchLook.inset(g, x, y + 44, x + w, bottom);
            var rows = filtered(); int count = Math.max(1, (bottom - y - 48) / 26);
            scroll = Math.min(scroll, Math.max(0, rows.size() - count));
            for (int i = scroll; i < Math.min(rows.size(), scroll + count); i++) {
                int ry = y + 46 + (i - scroll) * 26; var r = rows.get(i);
                WorkbenchUi.fill(g, x + 1, ry, x + w - 1, ry + 25, my >= ry && my < ry + 25 ? WorkbenchUi.HOVER : (i % 2 == 1 ? WorkbenchUi.STRIPE : 0x00000000));
                WorkbenchUi.text(g, host.font(), WorkbenchUi.fit(host.font(), name(r.key()), w - 8), x + 4, ry + 3, WorkbenchUi.TITLE);
                WorkbenchUi.text(g, host.font(), WorkbenchUi.fit(host.font(), r.key(), w - 8), x + 4, ry + 14, WorkbenchUi.ID);
            }
            if (rows.isEmpty()) WorkbenchUi.text(g, host.font(), "No matching rules", x + 4, y + 50, WorkbenchUi.MUTED);
        }
        if (!browser && captions() > 0)
            for (int i = 0; i < 3; i++)
                WorkbenchUi.text(g, host.font(), new String[] {"Action", "Where", "When"}[i], x + w / 3 * i + 1, y + 44, WorkbenchUi.MUTED);
        WorkbenchUi.text(g, host.font(), "Live tooltip preview", rx, y + 3, WorkbenchUi.TITLE);
        WorkbenchUi.text(g, host.font(), "&a colour  &l bold  &o italic  &r reset", rx, y + 17, WorkbenchUi.MUTED);
        WorkbenchLook.inset(g, rx, y + 29, rx + w, bottom);
        g.fill(rx + 1, y + 30, rx + w - 1, bottom - 1, 0xE8100018);
        g.renderOutline(rx + 2, y + 31, w - 4, bottom - y - 33, 0x605000FF);
        g.enableScissor(rx + 4, y + 34, rx + w - 4, bottom - 4);
        var wrapped = preview().stream().flatMap(c -> host.font().split(c, w - 14).stream()).toList();
        previewScroll = Math.max(0, Math.min(previewScroll, Math.max(0, wrapped.size() * 10 - (bottom - y - 40))));
        int py = y + 36 - previewScroll;
        for (var line : wrapped) { g.drawString(host.font(), line, rx + 7, py, 0xFFFFFF); py += 10; }
        g.disableScissor();
    }
    @Override public void tick() {
        if (synced != TooltipClient.rules()) { synced = TooltipClient.rules(); rules = synced; }
    }
    @Override public boolean mouseClicked(double mx, double my, int button) {
        int w = (host.contentWidth() - 10) / 2, y = host.contentTop() + 48;
        if (browser && button == 0 && mx >= host.left() && mx < host.left() + w && my >= y && my < host.contentBottom()) {
            var rows = filtered(); int i = scroll + (int)(my - y) / 26;
            if (i < rows.size()) select(rows.get(i)); return true;
        }
        return false;
    }
    @Override public boolean mouseScrolled(double mx, double my, double amount) {
        if (my < host.contentTop() || my >= host.contentBottom()) return false;
        if (mx > host.left() + host.contentWidth() / 2) previewScroll = Math.max(0, previewScroll - (int)amount * 20);
        else if (browser) scroll = Math.max(0, scroll - (int)amount);
        else return false;
        return true;
    }
}
