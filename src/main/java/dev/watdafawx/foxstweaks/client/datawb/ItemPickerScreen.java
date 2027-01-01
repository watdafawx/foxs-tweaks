package dev.watdafawx.foxstweaks.client.datawb;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

import dev.watdafawx.foxstweaks.client.DataWorkbenchScreen;
import dev.watdafawx.foxstweaks.client.WorkbenchLook;
import dev.watdafawx.foxstweaks.client.WorkbenchUi;
import dev.watdafawx.foxstweaks.client.search.SearchWords;
import io.github.watdafawx.foxui.KitEditBox;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import dev.watdafawx.foxstweaks.TextMatch;

/**
 * Picks an item (or an item tag) for a recipe slot, with a count and, for outputs, a chance. Search matches every word
 * against the id and the display name; {@code @mod} narrows to a namespace. Double-click picks at once.
 */
public final class ItemPickerScreen extends StudioScreen {
    private static final int CELL = 18;

    /** What was picked: {@code item} (an id, maybe typed by hand) or {@code tag}, or {@code clear}. */
    public record Choice(String item, String tag, int count, double chance, boolean clear) {
        public static Choice of(String item, String tag, int count, double chance) {
            return new Choice(item, tag, count, chance, false);
        }
    }

    /** What this slot accepts. */
    public record Options(String title, boolean tag, boolean count, boolean chance, boolean clear, boolean text) {
    }

    private static Map<Item, String> names;
    private final Options opt;
    private final Consumer<Choice> done;
    private boolean tags;
    private String query = "";
    private String selItem;
    private String selTag;
    private String countText;
    private String chanceText;
    private List<Item> items = List.of();
    private List<TagKey<Item>> tagList = List.of();
    private int scroll;
    private int gx, gy, gw, gh, cols, rows, rpx, rpW;
    private long lastClick;
    private int lastIndex = -1;

    public ItemPickerScreen(DataWorkbenchScreen wb, Screen back, Options opt, Choice initial, Consumer<Choice> done) {
        super(opt.title(), wb, back);
        this.opt = opt;
        this.done = done;
        selItem = initial == null ? null : initial.item();
        selTag = initial == null || !opt.tag() ? null : initial.tag();
        tags = selTag != null;
        countText = String.valueOf(initial == null ? 1 : Math.max(1, initial.count()));
        chanceText = trim(initial == null ? 100 : initial.chance() * 100);
        filter();

        // Start the list at the current item.
        if (!tags && selItem != null) {
            ItemStack s = stackOf(selItem);

            if (!s.isEmpty())
                pendingScrollTo = s.getItem();
        }
    }

    private Item pendingScrollTo;
    private boolean scrollToTag = true;

    private static String trim(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(Math.round(d * 100) / 100.0);
    }

    private static Map<Item, String> names() {
        if (names == null || names.size() != BuiltInRegistries.ITEM.size()) {
            Map<Item, String> m = new HashMap<>();

            for (Item item : BuiltInRegistries.ITEM) {
                String name;

                try {
                    name = new ItemStack(item).getHoverName().getString();
                } catch (RuntimeException e) {
                    name = "";
                }

                m.put(item, (BuiltInRegistries.ITEM.getKey(item) + " " + name).toLowerCase(Locale.ROOT));
            }

            names = m;
        }

        return names;
    }

    /** Name and id apart: the filter joins them, but "pickaxe minecraft" is nothing to suggest. */
    private static List<String> itemWords() {
        List<String> out = new ArrayList<>();

        for (String text : names().values()) {
            int id = text.indexOf(' ');
            out.add(text.substring(0, id));
            out.add(text.substring(id + 1));
        }

        return out;
    }

    private void filter() {
        String q = query.trim().toLowerCase(Locale.ROOT);
        String mod = null;
        List<String> words = new ArrayList<>();

        for (String w : q.split("\\s+")) {
            if (w.isEmpty())
                continue;

            if (w.startsWith("@") && w.length() > 1)
                mod = w.substring(1);
            else
                words.add(TextMatch.fold(w));
        }

        String[] typed = words.toArray(new String[0]);

        if (tags) {
            List<TagKey<Item>> out = new ArrayList<>();
            String m = mod;
            BuiltInRegistries.ITEM.getTagNames().sorted((a, b) -> a.location().toString().compareTo(b.location().toString())).forEach(t -> {
                String id = t.location().toString();

                // Empty tags (creative tab markers and the like) fit nothing.
                if ((m == null || t.location().getNamespace().startsWith(m)) && TextMatch.matches(typed, id)
                        && BuiltInRegistries.ITEM.getTag(t).map(HolderSet::size).orElse(0) > 0)
                    out.add(t);
            });
            TextMatch.sort(out, typed, t -> t.location().getPath());
            tagList = out;
        }
        else {
            List<Item> out = new ArrayList<>();
            Map<Item, String> n = names();

            for (Item item : BuiltInRegistries.ITEM) {
                if (item == Items.AIR)
                    continue;

                String text = n.getOrDefault(item, "");

                if (mod != null && !BuiltInRegistries.ITEM.getKey(item).getNamespace().startsWith(mod))
                    continue;

                if (TextMatch.matches(typed, text))
                    out.add(item);
            }

            TextMatch.sort(out, typed, i -> i.getDescription().getString());

            items = out;
        }

        scroll = 0;
    }

    @Override
    protected void init() {
        addDisplay();
        rpW = 124;
        rpx = width - 8 - rpW;
        int modeW = 44;
        EditBox search = new KitEditBox(WorkbenchLook::theme, font, 8, 18, (opt.tag() ? rpx - 8 - 6 - 2 * modeW - 2 : rpx - 8 - 6), 16, Component.literal("Search"));
        search.setMaxLength(100);
        SearchWords.of(search, () -> tags ? BuiltInRegistries.ITEM.getTagNames().map(t -> t.location().toString()).toList()
                : itemWords());
        search.setValue(query);
        search.setHint(Component.literal("search name or id, @mod"));
        search.setResponder(v -> {
            if (!v.equals(query)) {
                query = v;
                filter();
            }
        });
        addRenderableWidget(search);
        setInitialFocus(search);

        if (opt.tag()) {
            Button it = button("Items", rpx - 6 - 2 * modeW - 2, 18, modeW, 16, "Pick one item", b -> mode(false));
            Button tg = button("Tags", rpx - 6 - modeW, 18, modeW, 16, "Pick an item tag: any of its items fits", b -> mode(true));
            it.active = tags;
            tg.active = !tags;
        }

        gx = 8;
        gy = 40;
        gw = rpx - 6 - gx;
        gh = height - 22 - gy;
        cols = Math.max(1, gw / CELL);
        rows = Math.max(1, gh / CELL);

        if (pendingScrollTo != null) {
            int i = items.indexOf(pendingScrollTo);

            if (i >= 0)
                scroll = Math.max(0, i / cols - rows / 2);

            pendingScrollTo = null;
        }

        if (scrollToTag && selTag != null) {
            int i = indexOfTag(selTag);

            if (i >= 0)
                scroll = Math.max(0, i - rows / 2);

            scrollToTag = false;
        }

        int y = 80;

        if (opt.count()) {
            EditBox count = new KitEditBox(WorkbenchLook::theme, font, rpx + 50, y, rpW - 50, 16, Component.literal("Count"));
            count.setMaxLength(5);
            count.setValue(countText);
            count.setResponder(v -> countText = v);
            addRenderableWidget(count);
            y += 20;
        }

        if (opt.chance()) {
            EditBox chance = new KitEditBox(WorkbenchLook::theme, font, rpx + 50, y, rpW - 50, 16, Component.literal("Chance %"));
            chance.setMaxLength(7);
            chance.setValue(chanceText);
            chance.setResponder(v -> chanceText = v);
            addRenderableWidget(chance);
            y += 20;
        }

        y += 4;

        if (opt.text()) {
            Button typed = button("Use typed id", rpx, y, rpW, 18, "Use the search text as the id as it is (ids that are not items, like a gun id)", b -> pickTyped());
            typed.active = ResourceLocation.tryParse(query.trim()) != null && query.contains(":");
            y += 20;
        }

        if (opt.clear()) {
            button("Clear slot", rpx, y, rpW, 18, "Take this slot out of the recipe", b -> finish(new Choice(null, null, 1, 1, true)));
        }

        int bw = (rpW - 2) / 2;
        button("Cancel", rpx, height - 26, bw, 18, null, b -> onClose());
        Button ok = button("OK", rpx + bw + 2, height - 26, rpW - bw - 2, 18, "Use the picked item", b -> pickSelected());
        ok.active = selItem != null && !tags || selTag != null && tags;
    }

    private void mode(boolean t) {
        tags = t;
        filter();
        rebuildWidgets();
    }

    @Override
    public void tick() {
        super.tick();
        // The typed-id button follows the search box.
        if (opt.text())
            for (var c : children())
                if (c instanceof Button b && b.getMessage().getString().equals("Use typed id"))
                    b.active = ResourceLocation.tryParse(query.trim()) != null && query.contains(":");
    }

    private int count() {
        try {
            return Math.max(1, Math.min(9999, Integer.parseInt(countText.trim())));
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    private double chance() {
        try {
            return Math.max(0, Math.min(100, Double.parseDouble(chanceText.trim().replace("%", "")))) / 100.0;
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    private void pickSelected() {
        if (tags && selTag != null)
            finish(Choice.of(null, selTag, count(), chance()));
        else if (!tags && selItem != null)
            finish(Choice.of(selItem, null, count(), chance()));
    }

    private void pickTyped() {
        finish(Choice.of(query.trim(), null, count(), chance()));
    }

    private void finish(Choice c) {
        minecraft.setScreen(back);
        done.accept(c);
    }

    private int total() {
        return tags ? tagList.size() : items.size();
    }

    private int perRow() {
        return tags ? 1 : cols;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int maxScroll = Math.max(0, (total() + perRow() - 1) / perRow() - rows);
        scroll = Math.max(0, Math.min(maxScroll, scroll - (int) Math.signum(scrollY) * (tags ? 3 : 2)));
        return true;
    }

    private int indexAt(double mx, double my) {
        if (mx < gx || my < gy || mx >= gx + (tags ? gw : cols * CELL) || my >= gy + rows * CELL)
            return -1;

        int r = (int) (my - gy) / CELL;
        int i = (scroll + r) * perRow() + (tags ? 0 : (int) (mx - gx) / CELL);
        return i < total() ? i : -1;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int i = indexAt(mx, my);

        if (i >= 0 && button == 0) {
            if (tags)
                selTag = tagList.get(i).location().toString();
            else
                selItem = BuiltInRegistries.ITEM.getKey(items.get(i)).toString();

            long now = System.currentTimeMillis();
            boolean twice = i == lastIndex && now - lastClick < 350;
            lastIndex = i;
            lastClick = now;

            if (twice)
                pickSelected();
            else
                rebuildWidgets();

            return true;
        }

        return super.mouseClicked(mx, my, button);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        WorkbenchUi.text(g, font, WorkbenchUi.fit(font, title.getString(), rpx - 16), 8, 6, WorkbenchUi.panelTitle(), false);
        WorkbenchLook.inset(g, gx - 1, gy - 1, gx + gw + 1, gy + rows * CELL + 1);
        int hovered = indexAt(mouseX, mouseY);

        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < perRow(); c++) {
                int i = (scroll + r) * perRow() + c;

                if (i >= total())
                    break;

                int x = gx + c * CELL;
                int y = gy + r * CELL;

                if (tags) {
                    TagKey<Item> t = tagList.get(i);
                    boolean sel = t.location().toString().equals(selTag);

                    if (sel || i == hovered)
                        WorkbenchUi.fill(g, gx, y, gx + gw, y + CELL, sel ? 0x6040A0FF : WorkbenchUi.HOVER);

                    var set = BuiltInRegistries.ITEM.getTag(t);
                    int n = set.map(HolderSet::size).orElse(0);

                    if (n > 0)
                        g.renderItem(new ItemStack(set.get().get((int) (System.currentTimeMillis() / 1000 % n))), x + 1, y + 1);

                    String countLabel = String.valueOf(n);
                    WorkbenchUi.text(g, font, WorkbenchUi.fit(font, "#" + t.location(), gw - 24 - font.width(countLabel) - 6), x + 20, y + 5, 0xFFFFFF, false);
                    WorkbenchUi.text(g, font, countLabel, gx + gw - 3 - font.width(countLabel), y + 5, WorkbenchUi.MUTED, false);
                }
                else {
                    Item item = items.get(i);
                    boolean sel = BuiltInRegistries.ITEM.getKey(item).toString().equals(selItem);

                    if (sel)
                        WorkbenchUi.fill(g, x, y, x + CELL, y + CELL, 0x8040A0FF);
                    else if (i == hovered)
                        WorkbenchUi.fill(g, x, y, x + CELL, y + CELL, WorkbenchUi.HOVER);

                    g.renderItem(new ItemStack(item), x + 1, y + 1);
                }
            }
        }

        if (total() == 0)
            WorkbenchUi.text(g, font, "Nothing matches.", gx + 4, gy + 4, WorkbenchUi.MUTED, false);

        // Right panel: what is picked.
        int y = 40;
        WorkbenchLook.inset(g, rpx, y, rpx + 36, y + 36);
        ItemStack shown = tags ? tagIcon() : stackOf(selItem);

        if (!shown.isEmpty()) {
            g.pose().pushPose();
            g.pose().translate(rpx + 2, y + 2, 0);
            g.pose().scale(2, 2, 1);
            g.renderItem(shown, 0, 0);
            g.pose().popPose();
        }

        String name = tags ? (selTag == null ? "No tag picked" : "#" + selTag) : selItem == null ? "Nothing picked" : shown.isEmpty() ? selItem : shown.getHoverName().getString();
        WorkbenchUi.text(g, font, WorkbenchUi.fit(font, name, rpW - 40), rpx + 40, y + 6, WorkbenchUi.panelText(), false);

        if (!tags && selItem != null)
            WorkbenchUi.text(g, font, WorkbenchUi.fit(font, selItem, rpW - 40), rpx + 40, y + 18, WorkbenchUi.panelMuted(), false);

        int ly = 80;

        if (opt.count()) {
            WorkbenchUi.text(g, font, "Count", rpx, ly + 4, WorkbenchUi.panelMuted(), false);
            ly += 20;
        }

        if (opt.chance())
            WorkbenchUi.text(g, font, "Chance %", rpx, ly + 4, WorkbenchUi.panelMuted(), false);

        if (hovered >= 0) {
            if (tags) {
                TagKey<Item> t = tagList.get(hovered);
                List<Component> lines = new ArrayList<>();
                lines.add(Component.literal("#" + t.location()).withColor(WorkbenchUi.TITLE));
                BuiltInRegistries.ITEM.getTag(t).ifPresent(set -> {
                    set.stream().limit(6).forEach(h -> lines.add(Component.literal(new ItemStack(h).getHoverName().getString())));

                    if (set.size() > 6)
                        lines.add(Component.literal("+" + (set.size() - 6) + " more").withColor(WorkbenchUi.MUTED));
                });
                g.renderComponentTooltip(font, lines, mouseX, mouseY);
            }
            else
                g.renderTooltip(font, new ItemStack(items.get(hovered)), mouseX, mouseY);
        }

        drawStatus(g, 8, height - 14, rpx - 16);

        if (status.isEmpty())
            WorkbenchUi.text(g, font, WorkbenchUi.fit(font, total() + (tags ? " tag" : " item") + (total() == 1 ? "" : "s") + ". Click to pick, double-click for OK.", rpx - 16), 8, height - 14, WorkbenchUi.panelMuted(), false);
    }

    private ItemStack tagIcon() {
        if (selTag == null)
            return ItemStack.EMPTY;

        var set = BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, ResourceLocation.parse(selTag)));
        return set.isEmpty() || set.get().size() == 0 ? ItemStack.EMPTY : new ItemStack(set.get().get(0));
    }

    @Override
    protected void extraLayoutProblems(List<String> out) {
        if (rows < 4)
            out.add("picker list shorter than 4 rows");

        if (height - 26 < 80 + (opt.count() ? 20 : 0) + (opt.chance() ? 20 : 0) + 4 + (opt.text() ? 20 : 0) + (opt.clear() ? 18 : 0))
            out.add("picker side panel taller than the screen");
    }

    // ---- dev hooks ----

    public void devSearch(String text) {
        query = text;
        filter();
        rebuildWidgets();
    }

    public void devTags(boolean on) {
        mode(on);
    }

    public List<String> devShown() {
        List<String> out = new ArrayList<>();

        if (tags)
            tagList.stream().limit(50).forEach(t -> out.add("#" + t.location()));
        else
            items.stream().limit(50).forEach(i -> out.add(BuiltInRegistries.ITEM.getKey(i).toString()));

        return out;
    }

    /** Clicks the shown row/cell of that id (as the player would), then sets count/chance and presses OK. */
    public boolean devPick(String id, int count, double chancePercent) {
        int i = tags ? indexOfTag(id) : items.indexOf(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id)));

        if (i < 0)
            return false;

        scroll = Math.max(0, i / perRow());
        int r = i / perRow() - scroll;
        double mx = tags ? gx + 30 : gx + (i % cols) * CELL + 8;
        double my = gy + r * CELL + 8;
        lastIndex = -1;
        mouseClicked(mx, my, 0);
        countText = String.valueOf(count);
        chanceText = trim(chancePercent);
        pickSelected();
        return true;
    }

    private int indexOfTag(String id) {
        String t = id.startsWith("#") ? id.substring(1) : id;

        for (int i = 0; i < tagList.size(); i++)
            if (tagList.get(i).location().toString().equals(t))
                return i;

        return -1;
    }

    public String devSelectedTag() {
        return selTag;
    }

    public boolean devTagMode() {
        return tags;
    }

    public boolean devCount() {
        return opt.count();
    }

    public boolean devChance() {
        return opt.chance();
    }

    public void devClear() {
        finish(new Choice(null, null, 1, 1, true));
    }
}
