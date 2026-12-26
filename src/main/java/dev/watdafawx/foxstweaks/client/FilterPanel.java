package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.magnet.MagnetSettings;
import dev.watdafawx.foxstweaks.magnet.Rule;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitSprites;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * A filter list inside a screen, used by the magnet and the item collector: a grid of ghost slots filled from the
 * player's inventory (or typed), and, for a clicked entry, its conditions in place of the inventory. {@value #WIDTH}
 * wide, 156 tall from the grid's top.
 *
 * <p>The inventory behaves like a real one: the screen has no menu of its own, so clicks go to the player's inventory
 * menu, which is the open one while a plain screen is up. Shift+click, or dragging an item onto the entry slots,
 * adds it to the filter without using it up.
 */
public final class FilterPanel {
    public static final int WIDTH = 324;
    private static final int COLS = 18, ROWS = 3;
    private static final int[] DURABILITY = {0, Rule.UNUSED, 10, 25, 50};

    private final Screen screen;
    private final Supplier<GuiKitTheme> theme;
    private final Runnable rebuild;
    private Supplier<List<Rule>> rules = List::of;
    private Consumer<List<Rule>> save = r -> {
    };
    /** Passed as the amount key where the number set is a rule's priority instead. */
    static final String PRIORITY = "priority";
    /** What a rule's amount means here, as a language key; null where it means nothing. */
    private @Nullable String amount;
    private KitEditBox typed;
    private int editing = -1;
    /** A small picture on each entry and a line in its tooltip; null for none. */
    private @Nullable Function<Rule, ItemStack> badge;
    private @Nullable Function<Rule, Component> note;
    private int x, y;
    private int mouseX, mouseY;
    /** The inventory slot the cursor stack was picked up from, and the one a held mouse button picked from; -1 for none. */
    private int origin = -1, pressed = -1;

    public FilterPanel(Screen screen, Supplier<GuiKitTheme> theme, Runnable rebuild) {
        this.screen = screen;
        this.theme = theme;
        this.rebuild = rebuild;
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("foxstweaks.filter." + key, args);
    }

    /** Back to the inventory, for when the list under the panel changes. */
    public void close() {
        editing = -1;
        release();
    }

    public int editing() {
        return editing;
    }

    /** Lasts until the next {@link #init}. */
    public void annotate(Function<Rule, ItemStack> badge, Function<Rule, Component> note) {
        this.badge = badge;
        this.note = note;
    }

    public void open(int index) {
        editing = index;
        rebuild.run();
    }

    public void init(int left, int top, Supplier<List<Rule>> rules, Consumer<List<Rule>> save, @Nullable String amount) {
        this.x = left;
        this.y = top;
        this.rules = rules;
        this.save = save;
        this.amount = amount;
        typed = null;
        badge = null;
        note = null;

        if (editing >= rules.get().size())
            editing = -1;

        if (editing < 0)
            initTyped();
        else
            initRule(rules.get().get(editing));
    }

    private void initTyped() {
        typed = new KitEditBox(theme, Minecraft.getInstance().font, x, y + 58, WIDTH - 50, 16, text("add_hint"))
                .setPlaceholder(text("add_hint"));
        typed.setMaxLength(128);
        screen.addRenderableWidget(typed);
        Tips.tip(button(x + WIDTH - 46, y + 57, 46, text("add"), this::addTyped), "foxstweaks.filter.add");
    }

    private KitButton button(int bx, int by, int w, Component label, Runnable press) {
        return screen.addRenderableWidget(new KitButton(theme, bx, by, w, 18, label, b -> press.run()));
    }

    private void initRule(Rule rule) {
        ItemStack sample = item(rule.item());
        List<String> tags = sample.getTags().map(t -> t.location().toString()).sorted().toList();
        String mod = rule.item().isEmpty() ? (rule.by() == Rule.By.MOD ? rule.value() : "")
                : ResourceLocation.parse(rule.item()).getNamespace();
        boolean tagged = rule.by() == Rule.By.TAG;
        int quarter = (WIDTH + 2) / 4;

        var one = button(x, y + 58, quarter - 2, text("by.item"), () -> update(rule.matching(Rule.By.ITEM, "")));
        Tips.tip(one, "foxstweaks.filter.by.item");
        one.active = !sample.isEmpty();
        one.setSelected(rule.by() == Rule.By.ITEM);

        var tag = button(x + quarter, y + 58, quarter - 2,
                tagged ? Component.literal("#" + ResourceLocation.parse(rule.value()).getPath()) : text("by.tag"), () -> {
                    int step = Screen.hasShiftDown() ? tags.size() - 1 : 1;
                    int at = tagged ? tags.indexOf(rule.value()) : -step;
                    update(rule.matching(Rule.By.TAG, tags.get(Math.floorMod(at + step, tags.size()))));
                });
        tag.active = !tags.isEmpty();
        tag.setSelected(tagged);
        if (!tags.isEmpty()) {
            MutableComponent tip = Component.empty().append(text("by.tag.tip"));
            for (String t : tags)
                tip.append(Component.literal("\n#" + t).withStyle(t.equals(rule.value()) ? ChatFormatting.AQUA : ChatFormatting.GRAY));
            tag.setTooltip(Tooltip.create(tip));
        } else {
            Tips.tip(tag, "foxstweaks.filter.by.tag.none");
        }

        var whole = button(x + 2 * quarter, y + 58, quarter - 2, text("by.mod"), () -> update(rule.matching(Rule.By.MOD, mod)));
        Tips.tip(whole, "foxstweaks.filter.by.mod");
        whole.active = !mod.isEmpty();
        whole.setSelected(rule.by() == Rule.By.MOD);
        if (!mod.isEmpty())
            whole.setTooltip(Tooltip.create(text("by.mod.tip").copy().append(" @" + mod)));

        var any = button(x + 3 * quarter, y + 58, quarter - 2, text("by.any"), () -> update(rule.matching(Rule.By.ANY, "")));
        Tips.tip(any, "foxstweaks.filter.by.any").setSelected(rule.by() == Rule.By.ANY);

        int third = (WIDTH + 2) / 3;
        var enchanted = button(x, y + 78, third - 2, text("enchanted." + rule.enchanted().ordinal()),
                () -> update(rule.enchanted(Rule.Tri.values()[(rule.enchanted().ordinal() + 1) % 3])));
        Tips.tip(enchanted, "foxstweaks.filter.enchanted").setSelected(rule.enchanted() != Rule.Tri.EITHER);

        var worn = button(x + third, y + 78, third - 2, rule.durability() > 0 ? text("durability.below", rule.durability())
                : text(rule.durability() == Rule.UNUSED ? "durability.unused" : "durability.any"), () -> {
                    int at = 0;
                    for (int i = 0; i < DURABILITY.length; i++)
                        if (DURABILITY[i] == rule.durability())
                            at = i;
                    update(rule.worn(DURABILITY[(at + 1) % DURABILITY.length]));
                });
        Tips.tip(worn, "foxstweaks.filter.durability").setSelected(rule.durability() != 0);

        ItemStack held = carried(rule.item());
        var exact = button(x + 2 * third, y + 78, third - 2, text(rule.data().isPresent() ? "data.exact" : "data.any"),
                () -> update(rule.exact(rule.data().isPresent() ? Optional.empty() : Optional.of(held.getComponentsPatch()))));
        exact.active = rule.data().isPresent() || !held.isEmpty();
        exact.setSelected(rule.data().isPresent());
        exact.setTooltip(Tooltip.create(text("data.tip")));

        var name = new KitEditBox(theme, Minecraft.getInstance().font, x, y + 99, WIDTH, 16, text("name"))
                .setPlaceholder(text("name"));
        name.setMaxLength(64);
        name.setValue(rule.name());
        int index = editing;
        name.setResponder(value -> replace(index, rules.get().get(index).named(value)));
        screen.addRenderableWidget(name);

        if (amount != null) {
            var less = button(x + WIDTH - 108, y + 118, 24, Component.literal("-"), () -> count(index, -1));
            var more = button(x + WIDTH - 24, y + 118, 24, Component.literal("+"), () -> count(index, 1));
            Tips.tip(less, "foxstweaks.filter." + amount);
            Tips.tip(more, "foxstweaks.filter." + amount);
        }

        Tips.tip(button(x, y + 138, 100, text("remove"), () -> {
            remove(index);
            rebuild.run();
        }), "foxstweaks.filter.remove");
        Tips.tip(button(x + WIDTH - 100, y + 138, 100, text("done"), () -> {
            close();
            rebuild.run();
        }), "foxstweaks.filter.done");
    }

    private void replace(int index, Rule next) {
        List<Rule> list = new ArrayList<>(rules.get());
        list.set(index, next);
        save.accept(List.copyOf(list));
    }

    private void update(Rule next) {
        replace(editing, next);
        rebuild.run();
    }

    private void remove(int index) {
        List<Rule> list = new ArrayList<>(rules.get());
        list.remove(index);
        editing = -1;
        save.accept(List.copyOf(list));
    }

    /** One click is one item, a stack with Shift. */
    private void count(int index, int way) {
        Rule rule = rules.get().get(index);
        if (PRIORITY.equals(amount)) {
            replace(index, rule.ranked(rule.priority() + way * (Screen.hasShiftDown() ? 10 : 1)));
            return;
        }

        ItemStack sample = icon(rule);
        replace(index, rule.counted(rule.amount() + way * (Screen.hasShiftDown() ? Math.max(1, sample.getMaxStackSize()) : 1)));
    }

    private void add(Rule rule) {
        List<Rule> list = new ArrayList<>(rules.get());

        if (list.size() >= MagnetSettings.MAX_ENTRIES || list.contains(rule))
            return;

        list.add(rule);
        save.accept(List.copyOf(list));
    }

    private void addTyped() {
        Rule rule = Rule.parse(typed.getValue());

        if (rule != null) {
            typed.setValue("");
            add(rule);
        }
    }

    private static ItemStack item(String id) {
        return id.isEmpty() ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id)));
    }

    /** The first stack of the item the player carries, for copying its exact data. */
    private static ItemStack carried(String id) {
        var inventory = Minecraft.getInstance().player.getInventory();

        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (!stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(id))
                return stack;
        }

        return ItemStack.EMPTY;
    }

    /** What stands for a rule in its slot; a tag or mod shows its items in turn. */
    private static ItemStack icon(Rule rule) {
        if (rule.by() == Rule.By.TAG || rule.by() == Rule.By.MOD) {
            Rule kind = Rule.of("").matching(rule.by(), rule.value());
            var matching = BuiltInRegistries.ITEM.stream().map(ItemStack::new).filter(s -> !s.isEmpty() && kind.matches(s))
                    .limit(32).toList();
            return matching.isEmpty() ? new ItemStack(Items.NAME_TAG)
                    : matching.get((int) (System.currentTimeMillis() / 1000 % matching.size()));
        }

        return rule.by() == Rule.By.ITEM ? item(rule.item()) : new ItemStack(Items.NAME_TAG);
    }

    private static Component title(Rule rule) {
        return switch (rule.by()) {
            case ITEM -> item(rule.item()).getHoverName();
            case TAG -> Component.literal("#" + rule.value());
            case MOD -> Component.literal("@" + rule.value());
            case ANY -> text("by.any");
        };
    }

    private int invX() {
        return x + (WIDTH - 162) / 2;
    }

    private int invY() {
        return y + 80;
    }

    private int entryAt(double mouseX, double mouseY) {
        int col = Mth.floor((mouseX - x) / 18), row = Mth.floor((mouseY - y) / 18);
        return col >= 0 && col < COLS && row >= 0 && row < ROWS ? row * COLS + col : -1;
    }

    /** Inventory index under the mouse: main rows first, hotbar last, as the inventory screen lays them out. */
    private int invSlotAt(double mouseX, double mouseY) {
        int col = Mth.floor((mouseX - invX()) / 18), row = Mth.floor((mouseY - invY()) / 18);
        if (editing >= 0 || col < 0 || col >= 9 || row < 0 || row >= 4)
            return -1;
        return row == 3 ? col : 9 + row * 9 + col;
    }

    public void drawSlots(GuiGraphics g) {
        for (int i = 0; i < COLS * ROWS; i++)
            KitSprites.drawSlot(g, theme.get(), x + i % COLS * 18, y + i / COLS * 18);

        for (int i = 0; i < 36 && editing < 0; i++)
            KitSprites.drawSlot(g, theme.get(), invX() + i % 9 * 18, invY() + i / 9 * 18);
    }

    public void render(GuiGraphics g, Font font, int mouseX, int mouseY) {
        List<Rule> list = rules.get();
        this.mouseX = mouseX;
        this.mouseY = mouseY;

        for (int i = 0; i < list.size() && i < COLS * ROWS; i++) {
            int sx = x + i % COLS * 18 + 1, sy = y + i / COLS * 18 + 1;
            Rule rule = list.get(i);

            if (i == editing)
                g.fill(sx - 1, sy - 1, sx + 17, sy + 17, 0x8040C0FF);

            g.renderItem(icon(rule), sx, sy);
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            String mark = rule.by() == Rule.By.TAG ? "#" : rule.by() == Rule.By.MOD ? "@" : rule.by() == Rule.By.ANY ? "*" : "";
            g.drawString(font, mark, sx, sy, 0xFFFFD54A, true);
            boolean narrowed = !rule.name().isEmpty() || rule.enchanted() != Rule.Tri.EITHER || rule.durability() != 0
                    || rule.data().isPresent();
            if (narrowed)
                g.fill(sx + 12, sy, sx + 16, sy + 4, 0xFF40E0FF);
            if (PRIORITY.equals(amount) && rule.priority() != 0) {
                String rank = Integer.toString(rule.priority());
                g.pose().pushPose();
                g.pose().translate(sx, sy + 11, 0);
                g.pose().scale(0.67F, 0.67F, 1.0F);
                g.drawString(font, rank, 0, 0, rule.priority() < 0 ? 0xFFFF7070 : 0xFFFFFFFF, true);
                g.pose().popPose();
            }
            if (amount != null && !amount.equals(PRIORITY) && (rule.amount() > 0 || amount.equals("amount.keep"))) {
                String count = Integer.toString(rule.amount());
                g.pose().translate(sx + 16, sy + 11, 0);
                g.pose().scale(0.67F, 0.67F, 1.0F);
                g.drawString(font, count, -font.width(count), 0, rule.amount() == 0 ? 0xFFFF7070 : 0xFFFFFFFF, true);
            }
            if (badge != null) {
                g.pose().translate(sx + 8, sy + 8, 0);
                g.pose().scale(0.5F, 0.5F, 0.5F);
                g.renderItem(badge.apply(rule), 0, 0);
            }
            g.pose().popPose();
        }

        if (editing >= 0 && editing < list.size() && amount != null) {
            Rule rule = list.get(editing);
            g.drawString(font, text(amount), x, y + 123, theme.get().text, false);
            Component count = amount.equals(PRIORITY) ? Component.literal(Integer.toString(rule.priority()))
                    : rule.amount() == 0 ? text(amount + ".none") : Component.literal(Integer.toString(rule.amount()));
            g.drawString(font, count, x + WIDTH - 54 - font.width(count) / 2, y + 123, theme.get().text, false);
        }

        var inventory = Minecraft.getInstance().player.getInventory();
        for (int i = 0; i < 36 && editing < 0; i++) {
            int row = i < 9 ? 3 : (i - 9) / 9;
            ItemStack stack = inventory.getItem(i);
            g.renderItem(stack, invX() + i % 9 * 18 + 1, invY() + row * 18 + 1);
            g.renderItemDecorations(font, stack, invX() + i % 9 * 18 + 1, invY() + row * 18 + 1);
        }

        int hovered = entryAt(mouseX, mouseY);
        int slot = invSlotAt(mouseX, mouseY);

        if (!cursor().isEmpty()) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 300);
            g.renderItem(cursor(), mouseX - 8, mouseY - 8);
            g.renderItemDecorations(font, cursor(), mouseX - 8, mouseY - 8);
            g.pose().popPose();
        } else if (hovered >= 0 && hovered < list.size()) {
            Rule rule = list.get(hovered);
            List<Component> lines = new ArrayList<>();
            lines.add(title(rule));
            if (!rule.name().isEmpty())
                lines.add(text("named", rule.name()));
            if (rule.enchanted() != Rule.Tri.EITHER)
                lines.add(text("enchanted." + rule.enchanted().ordinal()));
            if (rule.durability() != 0)
                lines.add(rule.durability() > 0 ? text("durability.below", rule.durability()) : text("durability.unused"));
            if (rule.data().isPresent())
                lines.add(text("data.exact"));
            if (PRIORITY.equals(amount))
                lines.add(Component.empty().append(text(amount)).append(" " + rule.priority()));
            else if (amount != null && rule.amount() > 0)
                lines.add(Component.empty().append(text(amount)).append(" " + rule.amount()));
            if (note != null)
                lines.add(note.apply(rule));
            lines.add(text("entry_help").copy().withStyle(ChatFormatting.DARK_GRAY));
            g.renderComponentTooltip(font, lines, mouseX, mouseY);
        } else if (slot >= 0 && !inventory.getItem(slot).isEmpty()) {
            g.renderTooltip(font, inventory.getItem(slot), mouseX, mouseY);
        }
    }

    private static ItemStack cursor() {
        var player = Minecraft.getInstance().player;
        return player == null ? ItemStack.EMPTY : player.inventoryMenu.getCarried();
    }

    /** The inventory menu's number for an inventory index: the hotbar comes after the main rows there. */
    private static int menuSlot(int index) {
        return index < 9 ? 36 + index : index;
    }

    /** The same click the inventory screen would send. */
    private static void send(int slot, int button, ClickType type) {
        var minecraft = Minecraft.getInstance();
        minecraft.gameMode.handleInventoryMouseClick(minecraft.player.inventoryMenu.containerId, slot, button, type,
                minecraft.player);
    }

    private boolean outside(double mouseX, double mouseY) {
        if (!(screen instanceof GhostFilters window))
            return false;

        int[] at = window.panelBounds();
        return mouseX < at[0] || mouseY < at[1] || mouseX >= at[0] + at[2] || mouseY >= at[1] + at[3];
    }

    /** Puts the cursor stack back where it came from, if that slot can still take it. */
    private void putBack() {
        if (cursor().isEmpty() || origin < 0)
            return;

        ItemStack there = Minecraft.getInstance().player.getInventory().getItem(origin);
        if (there.isEmpty() || ItemStack.isSameItemSameComponents(there, cursor()))
            send(menuSlot(origin), 0, ClickType.PICKUP);
    }

    /** Nothing stays on the cursor once the inventory is gone from the screen. */
    public void release() {
        pressed = -1;
        putBack();

        if (cursor().isEmpty())
            return;

        // Closing the inventory menu is what makes the server give the stack back.
        var player = Minecraft.getInstance().player;
        player.connection.send(new ServerboundContainerClosePacket(player.inventoryMenu.containerId));
        player.inventoryMenu.setCarried(ItemStack.EMPTY);
    }

    public boolean clicked(double mouseX, double mouseY, int button) {
        int index = entryAt(mouseX, mouseY);
        int slot = invSlotAt(mouseX, mouseY);

        if (!cursor().isEmpty()) {
            if (index >= 0) {
                drop(cursor());
                putBack();
            } else if (button > 1) {
                return false;
            } else if (slot >= 0) {
                send(menuSlot(slot), button, ClickType.PICKUP);
            } else if (outside(mouseX, mouseY)) {
                send(AbstractContainerMenu.SLOT_CLICKED_OUTSIDE, button, ClickType.PICKUP);
            } else {
                return false;
            }
            return true;
        }

        if (index >= 0 && index < rules.get().size()) {
            if (button == 1 || Screen.hasShiftDown())
                remove(index);
            else
                editing = editing == index ? -1 : index;
            rebuild.run();
            return true;
        }

        if (slot < 0 || button > 1)
            return false;

        if (Screen.hasShiftDown()) {
            clickInventory(slot);
            return true;
        }

        send(menuSlot(slot), button, ClickType.PICKUP);
        if (!cursor().isEmpty())
            origin = pressed = slot;
        return true;
    }

    /** Lets go of a dragged item: onto the entries to filter it, onto another slot to move it, outside to throw it. */
    public boolean released(double mouseX, double mouseY, int button) {
        int from = pressed;
        pressed = -1;

        if (from < 0 || cursor().isEmpty())
            return false;

        int slot = invSlotAt(mouseX, mouseY);

        if (entryAt(mouseX, mouseY) >= 0) {
            drop(cursor());
            putBack();
        } else if (slot >= 0 && slot != from) {
            send(menuSlot(slot), 0, ClickType.PICKUP);
        } else if (outside(mouseX, mouseY)) {
            send(AbstractContainerMenu.SLOT_CLICKED_OUTSIDE, button, ClickType.PICKUP);
        } else {
            return false;
        }
        return true;
    }

    /** x, y, width, height of the entry slots: where an item dragged out of JEI or EMI may be let go. */
    public int[] dropArea() {
        return new int[] {x, y, COLS * 18, ROWS * 18};
    }

    /** An item dragged out of JEI or EMI becomes an entry, as a clicked inventory item does. */
    public void drop(ItemStack stack) {
        if (!stack.isEmpty())
            add(Rule.of(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()));
    }

    public void clickInventory(int slot) {
        drop(Minecraft.getInstance().player.getInventory().getItem(slot));
    }

    /** The wheel changes an entry's amount, a stack at a time (one with Shift). */
    public boolean scrolled(double mouseX, double mouseY, double scrollY) {
        int index = entryAt(mouseX, mouseY);

        if (amount == null || index < 0 || index >= rules.get().size())
            return false;

        Rule rule = rules.get().get(index);
        if (amount.equals(PRIORITY)) {
            replace(index, rule.ranked(rule.priority() + (int) Math.signum(scrollY) * (Screen.hasShiftDown() ? 10 : 1)));
            return true;
        }

        int step = Screen.hasShiftDown() ? 1 : Math.max(1, icon(rule).getMaxStackSize());
        replace(index, rule.counted(rule.amount() + (int) Math.signum(scrollY) * step));
        return true;
    }

    public boolean keyPressed(int keyCode, int scanCode) {
        if (typed != null && screen.getFocused() == typed && (keyCode == 257 || keyCode == 335)) {
            addTyped();
            return true;
        }

        int slot = invSlotAt(mouseX, mouseY);
        if (screen.getFocused() instanceof KitEditBox || slot < 0 || !cursor().isEmpty())
            return false;

        var options = Minecraft.getInstance().options;

        if (options.keyDrop.matches(keyCode, scanCode)) {
            send(menuSlot(slot), Screen.hasControlDown() ? 1 : 0, ClickType.THROW);
            return true;
        }

        if (options.keySwapOffhand.matches(keyCode, scanCode)) {
            send(menuSlot(slot), 40, ClickType.SWAP);
            return true;
        }

        for (int i = 0; i < 9; i++)
            if (options.keyHotbarSlots[i].matches(keyCode, scanCode)) {
                send(menuSlot(slot), i, ClickType.SWAP);
                return true;
            }

        return false;
    }

    /** For client/dev/MagnetCheck: the middle of an inventory slot, and of the first entry slot. */
    public double[] devSlot(int index) {
        return new double[] {invX() + index % 9 * 18 + 9, invY() + (index < 9 ? 3 : (index - 9) / 9) * 18 + 9};
    }

    public double[] devEntries() {
        return new double[] {x + 9, y + 9};
    }
}
