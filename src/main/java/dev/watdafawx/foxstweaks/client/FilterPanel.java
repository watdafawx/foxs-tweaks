package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.magnet.MagnetSettings;
import dev.watdafawx.foxstweaks.magnet.Rule;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitCollapsibleHeader;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitIconButton;
import io.github.watdafawx.foxui.KitSprites;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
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
 * A filter list inside a screen, used by the magnet and the item collector: a grid of ghost slots, a field to type into
 * and the player's inventory, {@value #WIDTH} wide so the window is as wide as the inventory screen. The grid is folded
 * to one row; its header unfolds it to every slot an entry can take, and the window grows with it. A clicked entry shows its
 * conditions in place of the field and the inventory.
 *
 * <p>A screen first calls {@link #plan}, which says how tall the panel will be, then {@link #place}.
 *
 * <p>The inventory behaves like a real one: the screen has no menu of its own, so clicks go to the player's inventory
 * menu, which is the open one while a plain screen is up. Shift+click, or dragging an item onto the entry slots,
 * adds it to the filter without using it up.
 */
public final class FilterPanel {
    public static final int WIDTH = 162;
    private static final int COLS = 9, ALL_ROWS = (MagnetSettings.MAX_ENTRIES + COLS - 1) / COLS;
    private static final int HEADER = 20, TYPED = 21;
    /** Main rows, vanilla's gap, hotbar. */
    private static final int HOTBAR = 58, INVENTORY = HOTBAR + 18;
    /** With less than this many rows of an unfolded grid in sight, the inventory gives up its place. */
    private static final int FEW_ROWS = 3;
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
    /** A letter or two on each entry and a line in its tooltip; null for none. */
    private @Nullable Function<Rule, Component> badge;
    private @Nullable Function<Rule, Component> note;
    private int x, y;
    /** Unfolded or not is kept while the game runs, for both screens. */
    private static boolean unfolded;
    /** The grid's top, how many of its rows are in sight and which is the first of them. */
    private int gridY, rows = 1, scroll;
    private boolean inventory = true;
    /** Room the screen's own buttons take at the start of the header line. */
    private int tools;
    private String help = "foxstweaks.magnet.list_help";
    private @Nullable KitCollapsibleHeader header;
    private @Nullable KitIconButton up, down;
    /** The end of a language key, white (only the list) or black (all but the list), null where the list is neither. */
    private @Nullable String mode;
    private BooleanSupplier off = () -> false;
    /** The open entry's number, which may be half typed. */
    private @Nullable Stepper number;
    /** Why the last entry was refused, until when that is shown, and the entry that is in the way. */
    private @Nullable Component refusal;
    private long refusedUntil;
    private int listed = -1;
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

    /** What the header says about the list; {@code off} while it is not used at all. Lasts until it is called again. */
    public void describe(@Nullable String mode, BooleanSupplier off) {
        this.mode = mode;
        this.off = off;
    }

    /** Takes a number that is still being typed. */
    private void commit() {
        if (number != null)
            number.commit();
    }

    /** Back to the inventory, for when the list under the panel changes. */
    public void close() {
        commit();
        editing = -1;
        release();
    }

    public int editing() {
        return editing;
    }

    /** Lasts until the next {@link #init}. */
    public void annotate(Function<Rule, Component> badge, Function<Rule, Component> note) {
        this.badge = badge;
        this.note = note;
    }

    public void open(int index) {
        commit();
        editing = index;
        rebuild.run();
    }

    /** How many of the screen's {@link ItemButton}s stand at the start of the header line, {@link #TOOL} px apart. */
    public void tools(int count) {
        tools = count * TOOL;
    }

    static final int TOOL = ItemButton.SIZE + 2;
    /** The one button of an entry's page that is a word: no picture for "the same data" was ever understood. */
    private static final int EXACT_W = 38;

    /**
     * Takes the list to show and works out what fits {@code offset} below the window's top.
     *
     * @return the panel's height
     */
    public int plan(int offset, Supplier<List<Rule>> rules, Consumer<List<Rule>> save, @Nullable String amount, String help) {
        this.rules = rules;
        this.save = save;
        this.amount = amount;
        this.help = help;
        typed = null;
        badge = null;
        note = null;
        header = null;
        up = down = null;
        number = null;

        if (editing >= rules.get().size())
            editing = -1;

        if (editing >= 0) {
            rows = 1;
            inventory = false;
            scroll = editing / COLS;
            return 18 + 3 + (amount == null ? 56 : 77);
        }

        // The window's bottom margin, and 2 px of world above and below it.
        int room = screen.height - offset - 7 - 4 - HEADER - TYPED;
        int fit = (room - INVENTORY) / 18;
        inventory = !unfolded || fit >= FEW_ROWS;
        rows = unfolded ? Mth.clamp(inventory ? fit : room / 18, 1, ALL_ROWS) : 1;
        scroll = Mth.clamp(scroll, 0, lastScroll());

        if (!inventory)
            release();

        return HEADER + rows * 18 + TYPED + (inventory ? INVENTORY : -2);
    }

    /** Adds the widgets, at the place the height from {@link #plan} led to. */
    public void place(int left, int top) {
        x = left;
        y = top;
        gridY = editing < 0 ? top + HEADER : top;

        if (editing < 0)
            initList();
        else
            initRule(rules.get().get(editing));
    }

    /** Folded, the grid can be walked down to the first free slot; unfolded, to the last slot there is. */
    private int lastScroll() {
        int used = Math.min(rules.get().size() + 1, MagnetSettings.MAX_ENTRIES);
        return Math.max(0, (unfolded ? ALL_ROWS : (used + COLS - 1) / COLS) - rows);
    }

    private void scroll(int by) {
        scroll = Mth.clamp(scroll + by, 0, lastScroll());
    }

    private void initList() {
        header = screen.addRenderableWidget(new KitCollapsibleHeader(theme, x + tools, y + 2, WIDTH - tools, 14, Component.empty(), unfolded, open -> {
            unfolded = open;
            scroll = 0;
            rebuild.run();
        }));
        header.setTooltip(Tooltip.create(Component.empty().append(Component.translatable(help)).append("\n")
                .append(text(unfolded ? "fold" : "unfold", MagnetSettings.MAX_ENTRIES).copy().withStyle(ChatFormatting.GRAY))));
        up = screen.addRenderableWidget(new KitIconButton(theme, x + WIDTH - 31, y + 1, 15, KitSprites.Icon.ARROW_UP,
                text("up"), b -> scroll(-1)));
        down = screen.addRenderableWidget(new KitIconButton(theme, x + WIDTH - 15, y + 1, 15, KitSprites.Icon.ARROW_DOWN,
                text("down"), b -> scroll(1)));
        syncHeader();

        int fieldY = gridY + rows * 18 + 3;
        typed = new KitEditBox(theme, Minecraft.getInstance().font, x, fieldY, WIDTH - 20, 16, text("add_hint"))
                .setPlaceholder(text("add_hint"));
        typed.setMaxLength(128);
        typed.setResponder(value -> refusedUntil = 0);
        typed.setTooltip(Tooltip.create(text("add_hint.tip")));
        screen.addRenderableWidget(typed);
        tool(x + WIDTH - 18, fieldY - 1, ItemButton.glyph("+"), "add", this::addTyped);
    }

    /** The list can grow without the screen being laid out again, so the header follows it. */
    private void syncHeader() {
        if (header == null)
            return;

        boolean arrows = lastScroll() > 0;
        scroll(0);
        up.visible = down.visible = arrows;
        up.active = scroll > 0;
        down.active = scroll < lastScroll();
        int room = WIDTH - tools - (arrows ? 33 : 0);
        header.setWidth(room);
        header.setMessage(headline(room - 20));
    }

    /** What the list does and how full it is, or how to fill it: as much of it as there is room for. */
    private Component headline(int room) {
        int size = rules.get().size();
        Component count = text("count", size, MagnetSettings.MAX_ENTRIES);
        List<Component> lines = new ArrayList<>();

        if (size == 0 && !off.getAsBoolean())
            lines.add(text(mode == null ? "empty" : "empty." + mode));

        if (off.getAsBoolean() || mode != null) {
            Component what = off.getAsBoolean() ? text("off").copy().withColor(theme.get().error & 0xFFFFFF) : text("mode." + mode);
            lines.add(Component.empty().append(what).append(" ").append(count));
            lines.add(Component.empty().append(what).append(" " + size));
            lines.add(what);
        } else {
            lines.add(count);
        }

        var font = Minecraft.getInstance().font;
        return lines.stream().filter(line -> font.width(line) <= room).findFirst().orElse(lines.getLast());
    }

    private ItemButton tool(int bx, int by, ItemButton.Art art, String key, Runnable press) {
        return screen.addRenderableWidget(new ItemButton(theme, bx, by, art, "foxstweaks.filter." + key, press));
    }

    private void initRule(Rule rule) {
        ItemStack sample = item(rule.item());
        List<String> tags = sample.getTags().map(t -> t.location().toString()).sorted().toList();
        String mod = rule.item().isEmpty() ? (rule.by() == Rule.By.MOD ? rule.value() : "")
                : ResourceLocation.parse(rule.item()).getNamespace();
        boolean tagged = rule.by() == Rule.By.TAG;
        int row = gridY + 21;
        int index = editing;

        // As a page of its own: back, the entry's name, remove.
        var back = screen.addRenderableWidget(new KitIconButton(theme, x, row, 18, KitSprites.Icon.ARROW_LEFT, text("done"), b -> {
            close();
            rebuild.run();
        }));
        Tips.tip(back, "foxstweaks.filter.done");
        tool(x + WIDTH - 18, row, ItemButton.mono("trash"), "remove", () -> {
            remove(index);
            rebuild.run();
        });
        row += 20;

        // What it matches, with the signs its slot and the text field use.
        var one = tool(x, row, sample.isEmpty() ? ItemButton.glyph("1") : ItemButton.item(sample), "by.item",
                () -> update(r -> r.matching(Rule.By.ITEM, "")));
        one.active = !sample.isEmpty();
        one.setSelected(rule.by() == Rule.By.ITEM);

        var tag = tool(x + TOOL, row, ItemButton.glyph("#"), "by.tag", () -> {
            int step = Screen.hasShiftDown() ? tags.size() - 1 : 1;
            int at = tagged ? tags.indexOf(rule.value()) : -step;
            update(r -> r.matching(Rule.By.TAG, tags.get(Math.floorMod(at + step, tags.size()))));
        });
        tag.active = !tags.isEmpty();
        tag.setSelected(tagged);
        tag.explain(() -> {
            if (tags.isEmpty())
                return text("by.tag.none.tip");

            MutableComponent tip = Component.empty().append(text("by.tag.tip"));
            for (String t : tags)
                tip.append(Component.literal("\n#" + t).withStyle(t.equals(rule.value()) ? ChatFormatting.AQUA : ChatFormatting.GRAY));
            return tip;
        });

        var whole = tool(x + 2 * TOOL, row, ItemButton.glyph("@"), "by.mod", () -> update(r -> r.matching(Rule.By.MOD, mod)));
        whole.active = !mod.isEmpty();
        whole.setSelected(rule.by() == Rule.By.MOD);
        if (!mod.isEmpty())
            whole.explain(() -> text("by.mod.tip").copy().append(" @" + mod));

        tool(x + 3 * TOOL, row, ItemButton.glyph("*"), "by.any", () -> update(r -> r.matching(Rule.By.ANY, "")))
                .setSelected(rule.by() == Rule.By.ANY);

        // What narrows it, apart at the right end; lit while it does.
        int right = x + WIDTH - 2 * TOOL - EXACT_W;
        ItemButton.Art book = ItemButton.item(new ItemStack(Items.ENCHANTED_BOOK));
        tool(right, row, rule.enchanted() == Rule.Tri.NO ? book.under(ItemButton.Icon.OFF) : book, "enchanted." + rule.enchanted().ordinal(),
                () -> update(r -> r.enchanted(Rule.Tri.values()[(rule.enchanted().ordinal() + 1) % 3])))
                .explain(() -> text("enchanted.tip")).setSelected(rule.enchanted() != Rule.Tri.EITHER);

        ItemButton.Art pick = ItemButton.item(new ItemStack(Items.IRON_PICKAXE));
        Component wear = rule.durability() > 0 ? text("durability.below", rule.durability())
                : text(rule.durability() == Rule.UNUSED ? "durability.unused" : "durability.any");
        screen.addRenderableWidget(new ItemButton(theme, right + TOOL, row, ItemButton.SIZE, rule.durability() == 0 ? pick
                : pick.under(ItemButton.corner(rule.durability() > 0 ? "<" + rule.durability() : "100")), wear, () -> {
                    int at = 0;
                    for (int i = 0; i < DURABILITY.length; i++)
                        if (DURABILITY[i] == rule.durability())
                            at = i;
                    int next = DURABILITY[(at + 1) % DURABILITY.length];
                    update(r -> r.worn(next));
                })).explain(() -> text("durability.tip")).setSelected(rule.durability() != 0);

        ItemStack held = carried(rule.item());
        var exact = tool(right + 2 * TOOL, row, ItemButton.word(text("data.short")),
                rule.data().isPresent() ? "data.exact" : "data.any",
                () -> update(r -> r.exact(rule.data().isPresent() ? Optional.empty() : Optional.of(held.getComponentsPatch()))));
        exact.setWidth(EXACT_W);
        exact.explain(() -> text("data.tip"));
        exact.active = rule.data().isPresent() || !held.isEmpty();
        exact.setSelected(rule.data().isPresent());
        row += 20;

        var name = new KitEditBox(theme, Minecraft.getInstance().font, x, row, WIDTH, 16, text("name"))
                .setPlaceholder(text("name"));
        name.setMaxLength(64);
        name.setValue(rule.name());
        name.setResponder(value -> replace(index, rules.get().get(index).named(value)));
        screen.addRenderableWidget(name);
        row += 19;

        if (amount != null) {
            boolean ranks = amount.equals(PRIORITY);
            number = new Stepper(theme, x + WIDTH - 90, row + 1, 90, ranks ? -Rule.MAX_PRIORITY : 0, ranks ? Rule.MAX_PRIORITY : Rule.MAX_AMOUNT,
                    () -> {
                        Rule now = index < rules.get().size() ? rules.get().get(index) : rule;
                        return ranks ? now.priority() : now.amount();
                    }, value -> {
                        // A number left half typed is taken late: by then another entry may be open, or this one gone.
                        if (editing == index && index < rules.get().size())
                            replace(index, ranks ? rules.get().get(index).ranked(value) : rules.get().get(index).counted(value));
                    }).shift(() -> ranks ? 10 : Math.max(1, icon(rule).getMaxStackSize()));
            if (!ranks)
                number.none(text(amount + ".none"));
            screen.addRenderableWidget(Tips.tip(number, "foxstweaks.filter." + amount));
        }
    }

    private void replace(int index, Rule next) {
        List<Rule> list = new ArrayList<>(rules.get());
        list.set(index, next);
        save.accept(List.copyOf(list));
    }

    /** Changes the open entry as it is now: its name or number may have been typed since the buttons were made. */
    private void update(UnaryOperator<Rule> change) {
        commit();
        replace(editing, change.apply(rules.get().get(editing)));
        rebuild.run();
    }

    private void remove(int index) {
        List<Rule> list = new ArrayList<>(rules.get());
        list.remove(index);
        editing = -1;
        save.accept(List.copyOf(list));
    }

    private void add(Rule rule) {
        List<Rule> list = new ArrayList<>(rules.get());

        if (list.contains(rule) || list.size() >= MagnetSettings.MAX_ENTRIES) {
            refuse(list.contains(rule) ? "listed" : "full", list.indexOf(rule));
            return;
        }

        list.add(rule);
        save.accept(List.copyOf(list));

        // The new entry is always in sight, however the grid is folded.
        if (editing < 0)
            reveal(list.size() - 1);
    }

    private void reveal(int index) {
        int row = index / COLS;
        if (row < scroll || row >= scroll + rows)
            scroll = Mth.clamp(row - rows + 1, 0, lastScroll());
    }

    private void addTyped() {
        if (typed.getValue().isBlank())
            return;

        Rule rule = Rule.parse(typed.getValue());
        if (rule == null) {
            refuse("invalid", -1);
            return;
        }

        // Emptied first: a new entry may open at once, and the field is gone then.
        if (!rules.get().contains(rule) && rules.get().size() < MagnetSettings.MAX_ENTRIES)
            typed.setValue("");
        add(rule);
    }

    /** Says for a moment why nothing was added, and lights the entry that is there already. */
    private void refuse(String why, int there) {
        refusal = text("refused." + why);
        refusedUntil = Util.getMillis() + 3000;
        listed = there;
        if (there >= 0 && editing < 0)
            reveal(there);
    }

    private boolean refused() {
        return refusal != null && Util.getMillis() < refusedUntil;
    }

    /** The reason stands at the end of the field, over whatever is typed there. */
    private void drawRefusal(GuiGraphics g, Font font) {
        typed.setInvalid(refused());
        typed.setPlaceholder(refused() ? Component.empty() : text("add_hint"));
        if (!refused())
            return;

        int right = typed.getX() + typed.getWidth() - 4, y = typed.getY(), ground = theme.get().fieldBg | 0xFF000000;
        g.fill(right - font.width(refusal) - 4, y + 3, right + 2, y + typed.getHeight() - 1, ground);
        g.drawString(font, refusal, right - font.width(refusal), y + 4, GuiKitTheme.ensureContrast(theme.get().error, ground, 4.5), false);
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
            case ANY -> text("any_item");
        };
    }

    private int invY() {
        return gridY + rows * 18 + TYPED;
    }

    /** Where an inventory index is drawn: main rows first, the hotbar last and set apart, as in any inventory. */
    private int slotX(int index) {
        return x + index % 9 * 18;
    }

    private int slotY(int index) {
        return invY() + (index < 9 ? HOTBAR : (index - 9) / 9 * 18);
    }

    private int entryAt(double mouseX, double mouseY) {
        int col = Mth.floor((mouseX - x) / 18), row = Mth.floor((mouseY - gridY) / 18);
        int index = (row + scroll) * COLS + col;
        return col >= 0 && col < COLS && row >= 0 && row < rows && index < MagnetSettings.MAX_ENTRIES ? index : -1;
    }

    /** Inventory index under the mouse, -1 for none (between the main rows and the hotbar, too). */
    private int invSlotAt(double mouseX, double mouseY) {
        for (int i = 0; i < 36 && inventory; i++)
            if (mouseX >= slotX(i) && mouseX < slotX(i) + 18 && mouseY >= slotY(i) && mouseY < slotY(i) + 18)
                return i;

        return -1;
    }

    /** On the entries or what belongs to them, so a dragged item is easy to let go on a folded grid. */
    private boolean onList(double mouseX, double mouseY) {
        int[] a = dropArea();
        return mouseX >= a[0] && mouseX < a[0] + a[2] && mouseY >= a[1] && mouseY < a[1] + a[3];
    }

    public void drawSlots(GuiGraphics g) {
        syncHeader();

        for (int i = 0; i < COLS * rows; i++)
            KitSprites.drawSlot(g, theme.get(), x + i % COLS * 18, gridY + i / COLS * 18);

        for (int i = 0; i < 36 && inventory; i++)
            KitSprites.drawSlot(g, theme.get(), slotX(i), slotY(i));
    }

    public void render(GuiGraphics g, Font font, int mouseX, int mouseY) {
        List<Rule> list = rules.get();
        this.mouseX = mouseX;
        this.mouseY = mouseY;

        for (int i = scroll * COLS; i < list.size() && i < (scroll + rows) * COLS; i++) {
            int sx = x + i % COLS * 18 + 1, sy = gridY + (i / COLS - scroll) * 18 + 1;
            Rule rule = list.get(i);

            if (i == editing || i == listed && editing < 0 && refused())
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
            if (amount != null && !amount.equals(PRIORITY) && rule.amount() > 0) {
                String count = Integer.toString(rule.amount());
                g.pose().translate(sx + 16, sy + 11, 0);
                g.pose().scale(0.67F, 0.67F, 1.0F);
                g.drawString(font, count, -font.width(count), 0, 0xFFFFFFFF, true);
            }
            if (badge != null) {
                Component letter = badge.apply(rule);
                g.drawString(font, letter, sx + 17 - font.width(letter), sy + 9, 0xFFFFFFFF, true);
            }
            g.pose().popPose();
        }

        if (editing < 0 && off.getAsBoolean()) {
            // In front of the items: the list can be edited, but nothing uses it.
            g.pose().pushPose();
            g.pose().translate(0, 0, 260);
            g.fill(x, gridY, x + WIDTH, gridY + rows * 18, theme.get().panelFill & 0xFFFFFF | 0x99000000);
            g.pose().popPose();
        }

        if (typed != null)
            drawRefusal(g, font);

        if (editing >= 0 && editing < list.size()) {
            Rule rule = list.get(editing);
            GuiKitTheme.drawClippedText(g, font, title(rule), x + 23, x + WIDTH - 22, gridY + 26, theme.get().text, false);

            if (amount != null) {
                int line = gridY + 21 + 59 + 5;
                GuiKitTheme.drawClippedText(g, font, text(amount), x, x + WIDTH - 93, line, theme.get().text, false);
            }
        }

        var items = Minecraft.getInstance().player.getInventory();
        for (int i = 0; i < 36 && inventory; i++) {
            ItemStack stack = items.getItem(i);
            g.renderItem(stack, slotX(i) + 1, slotY(i) + 1);
            g.renderItemDecorations(font, stack, slotX(i) + 1, slotY(i) + 1);
        }

        int hovered = entryAt(mouseX, mouseY);
        int slot = invSlotAt(mouseX, mouseY);

        if (slot >= 0)
            AbstractContainerScreen.renderSlotHighlight(g, slotX(slot) + 1, slotY(slot) + 1, 0);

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
            else if ("amount.keep".equals(amount))
                lines.add(text("amount.keep.all"));
            if (note != null)
                lines.add(note.apply(rule));
            lines.add(text("entry_help").copy().withStyle(ChatFormatting.DARK_GRAY));
            g.renderComponentTooltip(font, lines, mouseX, mouseY);
        } else if (slot >= 0 && !items.getItem(slot).isEmpty()) {
            g.renderTooltip(font, items.getItem(slot), mouseX, mouseY);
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

    /** Nothing stays on the cursor, or half typed, once the inventory is gone from the screen. */
    public void release() {
        commit();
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
        commit();
        int index = entryAt(mouseX, mouseY);
        int slot = invSlotAt(mouseX, mouseY);

        if (!cursor().isEmpty()) {
            if (onList(mouseX, mouseY)) {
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

        if (onList(mouseX, mouseY)) {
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

    /** x, y, width, height of where an item dragged out of JEI or EMI may be let go: header, entry slots and field. */
    public int[] dropArea() {
        return editing >= 0 ? new int[] {x, gridY, WIDTH, 18} : new int[] {x, y, WIDTH, HEADER + rows * 18 + TYPED - 2};
    }

    /** An item dragged out of JEI or EMI becomes an entry, as a clicked inventory item does. */
    public void drop(ItemStack stack) {
        if (!stack.isEmpty())
            add(Rule.of(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()));
    }

    public void clickInventory(int slot) {
        drop(Minecraft.getInstance().player.getInventory().getItem(slot));
    }

    /** The wheel only ever moves the rows; an entry's number is set on its own page. */
    public boolean scrolled(double mouseX, double mouseY, double scrollY) {
        if (!onList(mouseX, mouseY))
            return false;

        scroll(-(int) Math.signum(scrollY));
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
        return new double[] {slotX(index) + 9, slotY(index) + 9};
    }

    public double[] devEntries() {
        return new double[] {x + 9, gridY + 9};
    }

    /** For client/dev/MagnetCheck: the entry slots, the main rows and the hotbar, each as x, y, width, height. */
    public List<int[]> devAreas() {
        List<int[]> areas = new ArrayList<>();
        areas.add(new int[] {x, gridY, WIDTH, rows * 18});
        if (inventory) {
            areas.add(new int[] {x, invY(), WIDTH, 54});
            areas.add(new int[] {x, invY() + HOTBAR, WIDTH, 18});
        }
        return areas;
    }

    /** For client/dev/MagnetCheck: the middle of an entry's slot, or null while it is not in sight. */
    public double @Nullable [] devEntry(int index) {
        int row = index / COLS - scroll;
        return row < 0 || row >= rows ? null : new double[] {x + index % COLS * 18 + 9, gridY + row * 18 + 9};
    }

    /** For client/dev/MagnetCheck: types a line and adds it, as Enter does; gives back what is left in the field. */
    public String devType(String line) {
        KitEditBox field = typed;
        field.setValue(line);
        addTyped();
        return field.getValue();
    }

    public boolean devRefused() {
        return refused();
    }

    /** For client/dev/MagnetCheck: a number typed into the open entry, then the entry left without Enter. */
    public void devNumber(String digits) {
        number.typed = digits;
        close();
        rebuild.run();
    }

    public String devHeadline() {
        return header == null ? "" : header.getMessage().getString();
    }

    public boolean devUnfolded() {
        return unfolded;
    }
}
