package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.function.BooleanSupplier;
import java.util.function.UnaryOperator;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.magnet.FilterList;
import dev.watdafawx.foxstweaks.magnet.FilterList.Full;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Action;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Dest;
import dev.watdafawx.foxstweaks.magnet.Rule;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitIconButton;
import io.github.watdafawx.foxui.KitPopover;
import io.github.watdafawx.foxui.KitScrollbar;
import io.github.watdafawx.foxui.KitSprites;
import net.neoforged.fml.ModList;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.InventoryMenu;
import dev.watdafawx.foxstweaks.FoxsTweaksItems;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import dev.watdafawx.foxstweaks.client.search.SearchAssist;

/**
 * The filters of the magnet and the Magnetar, over two places. In the window: one row of filter slots with a badge for what
 * each does, the buttons for everything else (Others) and for a full inventory (No room), and the player's inventory. In a
 * panel to its left, the open filter: what it does, a grid of its entries (items, tags and mods, mixed) and a line for typing
 * one. The inventory works as anywhere, by the game's own clicks; Shift-click, or putting what is carried on a filter, only
 * puts the item's name there. A click on an
 * entry opens a menu that sets its number and its conditions, turns it into a tag or a mod of that item or removes it. The wheel over
 * an entry sets its number too.
 *
 * <p>{@link #place} adds the widgets, {@link #drawSlots} what is behind them and {@link #render} what is in front.
 */
public final class FilterPanel {
    /** The content of the window, and the whole panel beside it. */
    public static final int WIDTH = 162, PANEL_W = 122;
    /** Between the window and a panel. */
    static final int GAP = 2;
    private static final int COLUMNS = 6, INNER = COLUMNS * 18;
    /** Where the parts start in the panel. */
    private static final int VERBS = 20, GRID = 39;
    /** Below the row of slots. */
    private static final int BADGE = 19, CHOICES = 32, HOTBAR = 56;
    private static final int MENU = 126, MENU_TAGS = 5, LINE = 17, TAG_H = 13;
    /** Entries one filter takes from the screen; an older one may hold more. */
    private static final int MOST = 54;
    private static final int[] DURABILITY = {0, Rule.UNUSED, 10, 25, 50};
    static final int GREEN = 0xFF5FB84F, BLUE = 0xFF38B9D2, AMBER = 0xFFD9A43B, RED = 0xFFE0573A, GREY = 0xFF9C9EAA, INK = 0xFF101114;

    /** The device behind the filters. */
    interface Host {
        FilterList filters();

        void save(FilterList next);

        boolean magnetar();

        /** Whether this player may change anything. */
        boolean editable();

        /** One of {@link dev.watdafawx.foxstweaks.magnet.MagnetNetwork}'s AE2 states. */
        int ae();

        /** Whether the network can be reached, and what to do about it if not. */
        Component network();

        /** Where the row of slots and the inventory start in the window. */
        int row();

        int inventory();

        /** Before the panel opens: another one may have to make room. */
        void opening();

        /** A Magnetar only: what stands there. */
        default Component place(Dest dest) {
            return Component.empty();
        }
    }

    private final Screen screen;
    private final Supplier<GuiKitTheme> theme;
    private final Runnable rebuild;
    private final Host host;
    /** The window's content and the panel's. */
    private int x, y, px, height;
    /** Rows of entries in sight, as many as the panel has room for, and the line for typing one below them. */
    private int rows, typedAt;
    /** The slots on show, and the filter that is or was open. */
    private int page, picked;
    private boolean open;
    /** First row of entries in sight. */
    private int scroll;
    private @Nullable KitEditBox typed;
    /** What is written in it, kept while the page is laid out anew. */
    private String line = "";
    private @Nullable Stepper number;
    /** The open menu of an entry, and of which. */
    private @Nullable KitPopover popover;
    private int popoverOf;
    private @Nullable Component notice;
    private long noticeUntil;
    /** The filter or the inventory slot the mouse button went down on, and where; the scrollbar. */
    private int dragged = -1, taken = -1;
    /** The list of completions under the typed line, for what it was made, the lit one and the first in sight. */
    private List<FilterSuggest.Entry> found = List.of();
    private @Nullable String foundFor;
    /** The line the list was put away for with Escape. */
    private @Nullable String dismissed;
    private int lit, first;
    /** The item the mouse is on, whose own tooltip is shown. */
    private ItemStack pointed = ItemStack.EMPTY;
    private boolean sliding;
    private double fromX, fromY;
    private double mouseX, mouseY;
    /** What stands for a tag or a mod. */
    private final Map<String, List<ItemStack>> members = new HashMap<>();
    /** Lines that were too long for their place, for client/dev/MagnetCheck. */
    private final Set<String> cut = new TreeSet<>();

    FilterPanel(Screen screen, Supplier<GuiKitTheme> theme, Runnable rebuild, Host host) {
        this.screen = screen;
        this.theme = theme;
        this.rebuild = rebuild;
        this.host = host;
    }

    private static MutableComponent text(String key, Object... args) {
        return Component.translatable("foxstweaks.filter." + key, args);
    }

    /** Wording that depends on the device. */
    private String own(String key) {
        return key + (host.magnetar() ? ".star" : ".me");
    }

    // ---- the filters ----

    private List<MagnetFilter> list() {
        return host.filters().filters();
    }

    /** The one that is open. */
    private @Nullable MagnetFilter filter() {
        return open && picked < list().size() ? list().get(picked) : null;
    }

    private static boolean empty(@Nullable MagnetFilter filter) {
        return filter == null || filter.rules().isEmpty();
    }

    private void change(UnaryOperator<MagnetFilter> how) {
        commit();
        if (filter() != null)
            host.save(host.filters().with(picked, how.apply(filter())));
        rebuild.run();
    }

    private void commit() {
        if (number != null)
            number.commit();
    }

    boolean isOpen() {
        return open;
    }

    /** The filter the Outputs panel is about: the open one, or the last that was. */
    int selected() {
        return picked;
    }

    /** Puts the panel away. */
    void close() {
        commit();
        open = false;
        dragged = taken = -1;
        tidy();
    }

    /** Nothing stays on the mouse once the window is gone: the server puts it back among the rest. */
    private void putBack() {
        var minecraft = Minecraft.getInstance();
        if (minecraft.player == null || carriedStack().isEmpty() || minecraft.getConnection() == null)
            return;

        minecraft.getConnection().send(new ServerboundContainerClosePacket(minecraft.player.inventoryMenu.containerId));
        minecraft.player.inventoryMenu.setCarried(ItemStack.EMPTY);
    }

    /** Whether that point is on the window or one of its panels. */
    private boolean onWindows(double mx, double my) {
        return in(mx, my, x - 7, y, WIDTH + 14, height) || open && in(mx, my, px - 7, y, PANEL_W, height)
                || mx >= x + WIDTH + 7 && mx < x + WIDTH + 7 + 120 && my >= y && my < y + height;
    }

    /** The window goes away, maybe only while JEI shows a recipe: the panel is still there afterwards. */
    void leave() {
        commit();
        putBack();
        if (empty(filter()))
            open = false;
        tidy();
    }

    /** A filter without entries is only kept while it is open. */
    private void tidy() {
        if (!host.editable() || list().stream().noneMatch(f -> f.rules().isEmpty()))
            return;

        picked = moved(picked);
        host.save(host.filters().withFilters(list().stream().filter(f -> !f.rules().isEmpty()).toList()));
    }

    /** Which number a filter has once the empty ones are gone. */
    private int moved(int index) {
        return index - (int) list().stream().limit(index).filter(f -> f.rules().isEmpty()).count();
    }

    /** Opens a slot; an empty one becomes a new filter, the one after the last. */
    private void open(int index) {
        host.opening();
        int next = moved(index);
        close();
        if (next >= list().size())
            host.save(host.filters().with(list().size(), MagnetFilter.of(Action.TAKE)));
        picked = Math.min(next, list().size() - 1);
        page = picked / FilterList.SLOTS;
        open = true;
        scroll = 0;
        line = "";
        rebuild.run();
    }

    private void back() {
        close();
        rebuild.run();
    }

    private void clear() {
        List<MagnetFilter> next = new ArrayList<>(list());
        if (picked < next.size())
            next.remove(picked);
        // A number typed for it is of no use any more.
        number = null;
        host.save(host.filters().withFilters(next));
        back();
    }

    private void move(int from, int to) {
        List<MagnetFilter> next = new ArrayList<>(list());
        MagnetFilter moved = next.remove(from), shown = picked < list().size() ? list().get(picked) : null;
        next.add(Math.min(to, next.size()), moved);
        // The open one stays the open one.
        for (int i = 0; i < next.size(); i++)
            if (next.get(i) == shown)
                picked = i;
        host.save(host.filters().withFilters(next));
        rebuild.run();
    }

    private void pause(int index) {
        commit();
        MagnetFilter f = list().get(index);
        host.save(host.filters().with(index, f.paused(!f.paused())));
    }

    // ---- entries ----

    private List<Rule> rules() {
        return filter() == null ? List.of() : filter().rules();
    }

    private void save(List<Rule> rules) {
        host.save(host.filters().with(picked, filter().withRules(rules)));
        scroll = Math.min(scroll, lastRow());
    }

    /** Adds an entry to that filter, or makes one of it in an empty slot. */
    private boolean add(int index, Rule rule) {
        index = Math.min(index, list().size());
        MagnetFilter f = index < list().size() ? list().get(index) : MagnetFilter.of(Action.TAKE);

        if (f.rules().size() >= MOST) {
            say(text("refused.full"));
            return false;
        }

        if (f.rules().stream().anyMatch(r -> r.same(rule))) {
            say(text("refused.listed"));
            return false;
        }

        List<Rule> rules = new ArrayList<>(f.rules());
        rules.add(rule);
        host.save(host.filters().with(index, f.withRules(rules)));
        // Where it went is in sight.
        if (open && index == picked)
            scroll = lastRow();
        return true;
    }

    private void take(int index) {
        List<Rule> rules = new ArrayList<>(rules());
        rules.remove(index);
        save(rules);
    }

    /** Lets an entry stand for something else, unless that is in the filter already: then one of them is enough. */
    private void turn(int index, Rule.By by, String value) {
        List<Rule> rules = new ArrayList<>(rules());
        Rule next = rules.remove(index).matching(by, value);
        if (rules.stream().anyMatch(r -> r.same(next)))
            say(text("refused.listed"));
        else
            rules.add(index, next);
        save(rules);
    }

    private void narrow(int index, UnaryOperator<Rule> how) {
        List<Rule> rules = new ArrayList<>(rules());
        rules.set(index, how.apply(rules.get(index)));
        save(rules);
    }

    /** The wheel over an entry: up or down from its number, 0 is none. False if there is nothing to count. */
    private boolean count(int filter, int entry, int way) {
        MagnetFilter f = list().get(filter);
        if (!host.editable() || f.action() == Action.LEAVE)
            return false;

        List<Rule> rules = new ArrayList<>(f.rules());
        rules.set(entry, rules.get(entry).counted(Stepper.counted(rules.get(entry).amount(), way)));
        host.save(host.filters().with(filter, f.withRules(rules)));
        return true;
    }

    private void addTyped() {
        if (line.isBlank())
            return;

        Rule rule = Rule.parse(line);
        if (rule == null)
            say(text("refused.invalid"));
        typed.setInvalid(rule == null);
        if (rule != null && add(picked, rule))
            typed.setValue("");
    }

    /** Shown for a moment over the title of the panel, or of the window without it. */
    private void say(Component why) {
        notice = why;
        noticeUntil = Util.getMillis() + 3000;
    }

    private @Nullable Component news() {
        return notice != null && Util.getMillis() < noticeUntil ? notice : null;
    }

    /** What to say in place of the window's title. */
    @Nullable
    Component notice() {
        return open ? null : news();
    }

    // ---- layout ----

    private <W extends AbstractWidget> W widget(W w) {
        return screen.addRenderableWidget(w);
    }

    private TextButton button(int bx, int by, int w, Component label, Runnable press) {
        return new TextButton(theme, bx, by, w, label, press);
    }

    /** @param left the left edge of the window's content, {@code top} the top of the window and the panel, {@code height} of both */
    void place(int left, int top, int height) {
        x = left;
        y = top;
        this.height = height;
        typedAt = height - 25;
        rows = (typedAt - GRID) / 18;
        px = left - 7 - GAP - PANEL_W + 7;
        typed = null;
        number = null;
        dragged = taken = -1;
        sliding = false;
        popover = null;
        cut.clear();

        // The filter may be gone since, a Magnetar's by another player.
        if (open && picked >= list().size())
            open = false;

        page = Math.min(page, pages() - 1);
        placeWindow();
        if (open)
            placePanel();
    }

    int pages() {
        return Math.max(1, (list().size() + FilterList.SLOTS - 1) / FilterList.SLOTS);
    }

    private void placeWindow() {
        // Only for settings from before 1.177.0 that made more than fit.
        if (pages() > 1) {
            var back = widget(new KitIconButton(theme, x + 78, y + 3, 15, KitSprites.Icon.ARROW_LEFT, text("page.back"), b -> turn(-1)));
            var on = widget(new KitIconButton(theme, x + 93, y + 3, 15, KitSprites.Icon.ARROW_RIGHT, text("page.on"), b -> turn(1)));
            back.active = page > 0;
            on.active = page < pages() - 1;
        }

        int by = y + host.row() + CHOICES;
        var rest = widget(new TextButton(theme, x, by, 80, () -> text("rest", text(verb(shown(host.filters().rest()), true))), () -> {
            Action now = shown(host.filters().rest()), next = next(List.of(Action.TAKE, Action.AE2, Action.LEAVE), now);
            MagnetFilter turned = host.filters().rest().act(next);
            host.save(host.filters().withRest(turned.to() == Dest.AUTO ? turned.to(Dest.MOUNTED) : turned));
        })).tall(15).tight().tip(() -> {
            MagnetFilter now = host.filters().rest();
            var tip = text("rest.tip").append("\n").append(does(now).withStyle(ChatFormatting.GRAY));
            if (now.still())
                tip.append("\n").append(text("still").withStyle(ChatFormatting.GRAY));
            if (shown(now) == Action.AE2)
                tip.append("\n").append(host.network());
            return tip.append("\n").append(text("cycle").withStyle(ChatFormatting.DARK_GRAY));
        });
        var full = widget(new TextButton(theme, x + 82, by, 80, () -> text("full", text(verb(full(), true))),
                () -> host.save(host.filters().withFull(Full.valueOf(next(List.of(Action.LEAVE, Action.AE2, Action.VOID), full()).name())))))
                .tall(15).tight().tip(() -> text(own("full.title")).append("\n")
                        .append(text(own("full." + name(full())) + ".tip").withStyle(ChatFormatting.GRAY))
                        .append("\n").append(text("cycle").withStyle(ChatFormatting.DARK_GRAY)));
        rest.active = full.active = host.editable();
    }

    private Action full() {
        return Action.valueOf(host.filters().full().name());
    }

    /** What the rest does as the player sees it: a Magnetar that chooses by itself is on AE2 while it is linked. */
    private Action shown(MagnetFilter rest) {
        return host.magnetar() && rest.action() == Action.TAKE && rest.to() == Dest.AUTO && host.ae() > 1 ? Action.AE2 : rest.action();
    }

    /** The one after it that can be had here. */
    private Action next(List<Action> all, Action now) {
        Action next = now;
        do {
            next = all.get((all.indexOf(next) + 1) % all.size());
        } while (!usable(next));
        return next;
    }

    private void turn(int by) {
        page = Math.clamp(page + by, 0, pages() - 1);
        rebuild.run();
    }

    private static String name(Enum<?> e) {
        return e.name().toLowerCase(Locale.ROOT);
    }

    private void placePanel() {
        MagnetFilter f = filter();

        icon(px + INNER - 16, "trash", "clear", this::clear);
        icon(px + INNER - 33, "pause", "pause", () -> pause(picked)).litWhile(() -> filter() != null && filter().paused());
        if (f.still())
            icon(px + INNER - 50, "walk", "still", () -> change(m -> m.still(false))).litWhile(() -> true);

        placeVerbs(f);
        scroll = Math.min(scroll, lastRow());

        typed = SearchAssist.entryBox(new KitEditBox(theme, Minecraft.getInstance().font, px, y + typedAt, INNER - 17, 16, text("add_hint")).setPlaceholder(text("add_hint")));
        typed.setMaxLength(128);
        typed.setValue(line);
        typed.setResponder(value -> line = value);
        typed.setTooltip(Tooltip.create(text("add_hint.tip")));
        widget(typed);
        widget(button(px + INNER - 16, y + typedAt, 16, Component.literal("+"), this::addTyped)).tip(() -> text("add.tip"));
    }

    private ItemButton icon(int bx, String art, String key, Runnable press) {
        return widget(new ItemButton(theme, bx, y + 3, ItemButton.mono(art), "foxstweaks.filter." + key, press).square(16));
    }

    /** The things that can happen, the chosen one lit: each as wide as its word and an equal share of what is left. */
    private void placeVerbs(MagnetFilter f) {
        Action[] all = Action.values();
        Font font = Minecraft.getInstance().font;
        int spare = INNER - (all.length - 1), at = px;
        for (Action action : all)
            spare -= font.width(text(verb(action, false)));

        for (int i = 0; i < all.length; i++) {
            Action action = all[i];
            int w = font.width(text(verb(action, false))) + spare / all.length + (i < spare % all.length ? 1 : 0);
            var b = widget(button(at, y + VERBS, w, text(verb(action, false)), () -> change(m -> m.act(action)))).tall(15).tight()
                    .litWhile(() -> filter() != null && filter().action() == action).tip(() -> why(action));
            b.active = usable(action);
            at += w + 1;
        }
    }

    /** What happens as a word. Of a Magnetar's filter LEAVE is Skip, of the two buttons in the window it is Leave. */
    private String verb(Action action, boolean window) {
        return "do." + (!host.magnetar() ? name(action) : action == Action.TAKE ? "store" : action == Action.LEAVE && !window ? "skip" : name(action));
    }

    private boolean usable(Action action) {
        return action == Action.VOID ? ServerConfig.magnetAllowVoid() : action != Action.AE2 || host.ae() > 0;
    }

    private Component why(Action action) {
        if (!usable(action))
            return text(action == Action.VOID ? "do.void.off" : "do.ae2.none");

        var tip = text(own("do." + name(action)) + ".tip");
        if (action == Action.AE2)
            tip.append("\n").append(host.network());
        else if (host.magnetar() && action == Action.TAKE && filter() != null)
            tip.append("\n").append(text("place", host.place(filter().to())).withStyle(ChatFormatting.GRAY));
        return tip;
    }

    private static int color(Action action) {
        return switch (action) {
            case TAKE -> GREEN;
            case AE2 -> BLUE;
            case VOID -> RED;
            case LEAVE -> GREY;
        };
    }

    /** What the number of an entry means, the end of a language key: where to stop, or how many to keep where. */
    private String meaning(Action action) {
        return action == Action.VOID ? own("keep") : action == Action.AE2 && !host.magnetar() ? "keep.ae2" : own("stop");
    }

    /** The row of an entry's menu with its number. */
    private void addNumber(KitPopover pop, List<KitPopover.Content> parts, int index, Rule rule, int w, int ry) {
        Action action = filter().action();
        int of = picked;
        Component label = text(meaning(action).startsWith("keep") ? "keep" : "stop");
        parts.add((g, t, font, cx, cy, cw, ch, mx, my) -> words(g, font, label, cx + 1, cx + w - 66, cy + ry + 4, t.text));
        number = pop.add(new Stepper(theme, 0, 0, 64, 0, Rule.MAX_AMOUNT, () -> index < rules().size() ? rules().get(index).amount() : 0, value -> {
            // A number left half typed is taken late: by then this entry may be gone.
            if (picked == of && index < rules().size() && rules().get(index).same(rule))
                narrow(index, r -> r.counted(value));
        }).counting().compact(16), w - 64, ry);
        number.setTooltip(Tooltip.create(text(meaning(action) + ".tip").append("\n").append(text("number.tip").withStyle(ChatFormatting.GRAY))));
    }

    // ---- popovers ----

    private boolean shows(int what) {
        return popover != null && popover.isOpen() && popoverOf == what;
    }

    private void shut() {
        if (popover != null)
            popover.close();
    }

    /** An empty popover, in place of the one that is open. */
    private KitPopover popover(int of, @Nullable Component title, int w, int h) {
        shut();
        popoverOf = of;
        popover = new KitPopover(theme, w, h).title(title).attach(FoxKit.POPOVERS, screen);
        return popover;
    }

    /** Beside an entry, as wide as its longest line if there is that much room. */
    private void openAt(int index, KitPopover pop) {
        pop.open(cellX(index), cellY(index), 18, 18, cellX(index) + 9 < screen.width / 2 ? KitPopover.Side.RIGHT : KitPopover.Side.LEFT,
                screen.width, screen.height);
    }

    private int menuWidth(int index, List<Component> lines) {
        // The popover's own padding, its caret and a gap to the edge of the screen.
        int room = Math.max(cellX(index), screen.width - cellX(index) - 18) - 2 * KitPopover.PAD - KitPopover.CARET - 5;
        int longest = lines.stream().mapToInt(Minecraft.getInstance().font::width).max().orElse(0) + 8;
        return Math.max(MENU, Math.min(longest, room));
    }

    /** What an entry can be turned into: its item, any of that item's tags, its mod. The item stays known, so all of it can be undone. */
    private void openMenu(int index) {
        Rule rule = rules().get(index);
        List<String> tags = new ArrayList<>(item(rule.item()).getTags().map(t -> t.location().toString()).sorted().toList());
        // One that was typed has no item behind it.
        if (rule.by() == Rule.By.TAG && !tags.contains(rule.value()))
            tags.addFirst(rule.value());
        List<String> mods = new ArrayList<>();
        if (!rule.item().isEmpty())
            mods.add(ResourceLocation.parse(rule.item()).getNamespace());
        if (rule.by() == Rule.By.MOD && !mods.contains(rule.value()))
            mods.addFirst(rule.value());

        Component title = rule.item().isEmpty() ? title(rule) : item(rule.item()).getHoverName();
        Component from = Component.literal(mods.isEmpty() ? "" : modName(mods.getFirst()));
        int shown = Math.min(MENU_TAGS, tags.size()), bar = tags.size() > shown ? KitScrollbar.SMALL_W + 1 : 0;
        List<Component> lines = new ArrayList<>(List.of(Component.literal("      ").append(title), Component.literal("      ").append(from)));
        tags.forEach(t -> lines.add(Component.literal("#" + t + (bar > 0 ? "  " : ""))));
        int w = menuWidth(index, lines);
        var pop = popover(index, null, w, 0);
        // What is drawn behind the buttons; a popover takes one renderer, so the parts are gathered.
        List<KitPopover.Content> parts = new ArrayList<>();

        // Whose entry this is: its picture, its name and the mod it is from.
        parts.add((g, t, font, cx, cy, cw, ch, mx, my) -> {
            KitSprites.drawSlot(g, t, cx, cy + 1);
            g.renderItem(rule.item().isEmpty() ? icon(rule) : item(rule.item()), cx + 1, cy + 2);
            GuiKitTheme.drawClippedText(g, font, title, cx + 23, cx + w, cy + (from.getString().isEmpty() ? 6 : 1), t.text, false);
            GuiKitTheme.drawClippedText(g, font, from, cx + 23, cx + w, cy + 12, t.accentBlue, false);
            t.drawDivider(g, cx, cy + 22, w);
        });
        int z = 26;

        // This item and its mod, side by side.
        List<TextButton> scopes = new ArrayList<>();
        int across = (rule.item().isEmpty() && rule.by() != Rule.By.ANY ? 0 : 1) + mods.size(), each = (w - (across - 1) * 2) / Math.max(1, across);
        if (!rule.item().isEmpty())
            scopes.add(choice(each, text("by.item"), text("by.item.tip"), rule.by() == Rule.By.ITEM, () -> turn(index, Rule.By.ITEM, "")));
        if (rule.by() == Rule.By.ANY)
            scopes.add(choice(each, text("any_item"), text("by.any.tip"), true, () -> {
            }));
        for (String mod : mods)
            scopes.add(new TextButton(theme, 0, 0, each, text("all_of", "@" + mod), () -> {
                shut();
                turn(index, Rule.By.MOD, mod);
            }) {
                @Override
                protected void renderLabel(GuiGraphics g, int color, int yOff) {
                    // The whole sentence is the button's name; what is written on it is the mod.
                    GuiKitTheme.drawClippedText(g, Minecraft.getInstance().font, Component.literal("@" + mod), getX() + 3, getX() + width - 3,
                            getY() + (height - 7) / 2 + yOff, color, false);
                }
            }.mayCut().litWhile(() -> rule.by() == Rule.By.MOD && rule.value().equals(mod))
                    .tip(() -> Component.literal("@" + mod).append("\n").append(text("by.mod.tip").withStyle(ChatFormatting.GRAY))));
        for (int i = 0; i < scopes.size(); i++)
            pop.add(scopes.get(i), i * (each + 2), z);
        if (!scopes.isEmpty())
            z += LINE + 2;

        if (shown > 0) {
            int head = z, well = z + 10, tall = shown * TAG_H + 2;
            Component count = Component.literal(String.valueOf(tags.size()));
            parts.add((g, t, font, cx, cy, cw, ch, mx, my) -> {
                g.drawString(font, text("tags"), cx + 1, cy + head, t.muted, false);
                g.drawString(font, count, cx + w - font.width(count) - 1, cy + head, t.muted, false);
                g.fill(cx, cy + well, cx + w, cy + well + tall, t.dark ? 0xFF1E1F2A : 0xFFD2D4DE);
            });

            int[] first = {Math.clamp(tags.indexOf(rule.value()) - shown + 1, 0, tags.size() - shown)};
            List<TagRow> rows = new ArrayList<>();
            KitScrollbar slider = bar == 0 ? null : new KitScrollbar(theme, 0, 0, shown * TAG_H, true, v -> {
                first[0] = v;
                rows.forEach(TextButton::refresh);
            });
            for (int i = 0; i < shown; i++) {
                int at = i;
                Supplier<String> tag = () -> tags.get(first[0] + at);
                rows.add(pop.add(new TagRow(w - bar - 2, tag, () -> {
                    shut();
                    turn(index, Rule.By.TAG, tag.get());
                }, slider, () -> rule.by() == Rule.By.TAG && rule.value().equals(tag.get())), 1, well + 1 + i * TAG_H));
            }
            if (slider != null) {
                slider.setRange(0, tags.size() - shown, 1);
                slider.setValue(first[0]);
                pop.add(slider, w - KitScrollbar.SMALL_W, well + 1);
            }
            z = well + tall + 3;
        }

        int rule2 = z;
        parts.add((g, t, font, cx, cy, cw, ch, mx, my) -> t.drawDivider(g, cx, cy + rule2, w));
        z += 4;
        if (filter().action() != Action.LEAVE) {
            addNumber(pop, parts, index, rule, w, z);
            z += LINE + 2;
        }

        int remove = Minecraft.getInstance().font.width(text("remove")) + 14;
        pop.add(button(0, 0, w - remove - 2, text("conditions"), () -> openConditions(index)).left().more().litWhile(rule::narrowed).tip(() -> {
            List<Component> set = new ArrayList<>();
            conditions(rule, set);
            var tip = text("conditions.tip");
            set.forEach(c -> tip.append("\n").append(Component.empty().append(c).withStyle(ChatFormatting.AQUA)));
            return tip;
        }), 0, z);
        pop.add(new TextButton(theme, 0, 0, remove, text("remove"), () -> {
            shut();
            take(index);
        }) {
            @Override
            protected void renderLabel(GuiGraphics g, int color, int yOff) {
                var t = theme.get();
                super.renderLabel(g, GuiKitTheme.ensureContrast(t.error, isHovered() ? t.btnHoverBg : t.btnBg, 4.5), yOff);
            }
        }.tip(() -> text("remove.tip")), w - remove, z);
        pop.content((g, t, font, cx, cy, cw, ch, mx, my) -> parts.forEach(part -> part.render(g, t, font, cx, cy, cw, ch, mx, my)));
        openAt(index, pop);
    }

    private static String modName(String mod) {
        return ModList.get().getModContainerById(mod).map(c -> c.getModInfo().getDisplayName()).orElse(mod);
    }

    /** One tag in the menu's list: the namespace stands back, so that the tags themselves can be run down by eye. */
    private class TagRow extends TextButton {
        private final Supplier<String> tag;
        private final @Nullable KitScrollbar slider;
        private final BooleanSupplier chosen;

        TagRow(int w, Supplier<String> tag, Runnable press, @Nullable KitScrollbar slider, BooleanSupplier chosen) {
            super(FilterPanel.this.theme, 0, 0, w, () -> text("all_of", "#" + tag.get()), press);
            this.tag = tag;
            this.slider = slider;
            this.chosen = chosen;
            tall(TAG_H);
            mayCut();
            tip(() -> Component.literal("#" + tag.get()).append("\n").append(text("by.tag.tip").withStyle(ChatFormatting.GRAY)));
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            GuiKitTheme t = theme.get();
            setMessage(text("all_of", "#" + tag.get()));
            boolean on = chosen.getAsBoolean();

            if (on || isHoveredOrFocused())
                g.fill(getX(), getY(), getX() + width, getY() + height, on ? t.dark ? 0xFF3B5468 : 0xFF9CC0DE : t.dark ? 0xFF2C2E3C : 0xFFC2C5D1);
            if (on)
                g.fill(getX(), getY(), getX() + 2, getY() + height, t.accentBlue);

            String id = tag.get();
            int colon = id.indexOf(':') + 1;
            var line = Component.literal("#" + id.substring(0, colon)).withStyle(s -> s.withColor(t.muted & 0xFFFFFF))
                    .append(Component.literal(id.substring(colon)).withStyle(s -> s.withColor(t.text & 0xFFFFFF)));
            GuiKitTheme.drawClippedText(g, Minecraft.getInstance().font, line, getX() + 5, getX() + width - 2, getY() + 3, t.text, false);
        }

        @Override
        public boolean mouseScrolled(double mx, double my, double sx, double sy) {
            return slider != null && slider.scroll(sy);
        }
    }

    private TextButton choice(int w, Component label, Component tip, boolean lit, Runnable press) {
        return button(0, 0, w, label, () -> {
            shut();
            press.run();
        }).left().mayCut().litWhile(() -> lit).tip(() -> tip);
    }

    /** What else an item must be to count for this entry. */
    private void openConditions(int index) {
        var pop = popover(index, text("conditions"), MENU, 0);
        Supplier<Rule> now = () -> index < rules().size() ? rules().get(index) : Rule.of("");

        var name = SearchAssist.entryBox(new KitEditBox(theme, Minecraft.getInstance().font, 0, 0, MENU, 16, text("name")).setPlaceholder(text("name")));
        name.setMaxLength(64);
        name.setValue(now.get().name());
        name.setResponder(value -> narrow(index, r -> r.named(value)));
        name.setTooltip(Tooltip.create(text("name.tip")));
        pop.add(name, 0, 0);

        pop.add(new TextButton(theme, 0, 0, MENU, () -> text("enchanted." + now.get().enchanted().ordinal()),
                () -> narrow(index, r -> r.enchanted(Rule.Tri.values()[(r.enchanted().ordinal() + 1) % 3])))
                .tip(() -> text("enchanted.tip")).litWhile(() -> now.get().enchanted() != Rule.Tri.EITHER), 0, LINE);

        pop.add(new TextButton(theme, 0, 0, MENU, () -> wear(now.get().durability()), () -> narrow(index, r -> r.worn(worse(r.durability()))))
                .tip(() -> text("durability.tip")).litWhile(() -> now.get().durability() != 0), 0, 2 * LINE);

        // Taken from the one the player carries, so there has to be one; what is set can always be taken off.
        ItemStack carried = carried(now.get().item());
        var data = pop.add(new TextButton(theme, 0, 0, MENU, () -> text(now.get().data().isPresent() ? "data.exact" : "data.any"),
                () -> narrow(index, r -> r.exact(r.data().isPresent() || carried.isEmpty() ? Optional.empty() : Optional.of(carried.getComponentsPatch()))))
                .tip(() -> text(carried.isEmpty() ? "data.none.tip" : "data.tip")).litWhile(() -> now.get().data().isPresent()), 0, 3 * LINE);
        data.active = now.get().data().isPresent() || !carried.isEmpty();

        pop.add(button(0, 0, MENU, text("done"), () -> openMenu(index)).tip(() -> text("conditions.back.tip")), 0, 4 * LINE + 3);
        openAt(index, pop);
    }

    private static Component wear(int durability) {
        return durability > 0 ? text("durability.short", durability) : text(durability == Rule.UNUSED ? "durability.unused" : "durability.any");
    }

    private static int worse(int durability) {
        int at = 0;
        for (int i = 0; i < DURABILITY.length; i++)
            if (DURABILITY[i] == durability)
                at = i;
        return DURABILITY[(at + 1) % DURABILITY.length];
    }

    // ---- names ----

    static ItemStack item(String id) {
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

    /** What stands for an entry; a tag or mod shows its items in turn. */
    private ItemStack icon(Rule rule) {
        if (rule.by() == Rule.By.ITEM)
            return item(rule.item());
        if (rule.by() == Rule.By.ANY)
            return new ItemStack(Items.NAME_TAG);

        List<ItemStack> some = members.computeIfAbsent(title(rule).getString(), k -> {
            var items = rule.by() == Rule.By.TAG ? BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, ResourceLocation.parse(rule.value())))
                    .stream().flatMap(set -> set.stream()).map(h -> h.value())
                    : BuiltInRegistries.ITEM.stream().filter(i -> BuiltInRegistries.ITEM.getKey(i).getNamespace().equals(rule.value()));
            return items.map(ItemStack::new).filter(s -> !s.isEmpty()).limit(32).toList();
        });
        return some.isEmpty() ? new ItemStack(Items.NAME_TAG) : some.get((int) (System.currentTimeMillis() / 1000 % some.size()));
    }

    private static Component title(Rule rule) {
        return switch (rule.by()) {
            case ITEM -> item(rule.item()).getHoverName();
            case TAG -> Component.literal("#" + rule.value());
            case MOD -> Component.literal("@" + rule.value());
            case ANY -> text("any_item");
        };
    }

    private static void conditions(Rule rule, List<Component> lines) {
        if (!rule.name().isEmpty())
            lines.add(text("named", rule.name()));
        if (rule.enchanted() != Rule.Tri.EITHER)
            lines.add(text("enchanted." + rule.enchanted().ordinal()));
        if (rule.durability() != 0)
            lines.add(rule.durability() > 0 ? text("durability.below", rule.durability()) : text("durability.unused"));
        if (rule.data().isPresent())
            lines.add(text("data.exact"));
        if (rule.also().isPresent()) {
            lines.add(text("also", title(rule.also().get())));
            conditions(rule.also().get(), lines);
        }
    }

    /** One line about what happens to it. */
    private MutableComponent does(MagnetFilter f) {
        boolean star = host.magnetar();
        return switch (f.action()) {
            case TAKE -> star ? text("does.store", host.place(f.to())) : text("does.take");
            case AE2 -> text(host.ae() == 3 || host.ae() == 0 ? "does.ae2" : star ? "does.ae2.star.off" : "does.ae2.me.off");
            case VOID -> text("does.void");
            case LEAVE -> text(star ? "does.leave.star" : "does.leave.me");
        };
    }

    /** What stands for the number of an entry in the filter's own tooltip, after its name; nothing without one. */
    private Component brief(Action action, Rule rule) {
        var line = Component.empty().withStyle(ChatFormatting.YELLOW);
        if (action != Action.LEAVE && rule.amount() > 0)
            line.append(", ").append(text(meaning(action).startsWith("keep") ? "does.keep" : "does.stop", rule.amount()));
        if (action != Action.LEAVE && rule.limit() > 0)
            line.append(", ").append(text("does.stop", rule.limit()));
        return line;
    }

    // ---- drawing ----

    private int slotX(int index) {
        return x + index % 9 * 18;
    }

    /** Where an inventory index is drawn: main rows first, the hotbar last and set apart, as in any inventory. */
    private int slotY(int index) {
        return y + host.inventory() + (index < 9 ? HOTBAR : (index - 9) / 9 * 18);
    }

    private int cellX(int entry) {
        return px + entry % COLUMNS * 18;
    }

    private int cellY(int entry) {
        return y + GRID + (entry / COLUMNS - scroll) * 18;
    }

    /** The furthest the grid scrolls. */
    private int lastRow() {
        return Math.max(0, (rules().size() + COLUMNS - 1) / COLUMNS - rows);
    }

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /** The number of the filter whose slot is there, also of an empty one; -1 for none. */
    private int filterAt(double mx, double my) {
        return in(mx, my, x, y + host.row(), WIDTH, BADGE + 10) ? page * FilterList.SLOTS + (int) (mx - x) / 18 : -1;
    }

    private int invSlotAt(double mx, double my) {
        for (int i = 0; i < 36; i++)
            if (in(mx, my, slotX(i), slotY(i), 18, 18))
                return i;

        return -1;
    }

    private boolean inGrid(double mx, double my) {
        return open && in(mx, my, px, y + GRID, INNER, rows * 18);
    }

    private int entryAt(double mx, double my) {
        if (!inGrid(mx, my))
            return -1;

        int index = ((int) (my - y - GRID) / 18 + scroll) * COLUMNS + (int) (mx - px) / 18;
        return index < rules().size() ? index : -1;
    }

    /** Whether that point is on the panel beside the window. */
    boolean covers(double mx, double my, int height) {
        return open && in(mx, my, px - 7, y, PANEL_W, height);
    }

    void drawSlots(GuiGraphics g, int height) {
        GuiKitTheme t = theme.get();

        for (int i = 0; i < FilterList.SLOTS; i++)
            KitSprites.drawSlot(g, t, x + i * 18, y + host.row());
        for (int i = 0; i < 36; i++)
            KitSprites.drawSlot(g, t, slotX(i), slotY(i));

        if (!open)
            return;

        t.drawPanel(g, px - 7, y, PANEL_W, height);
        for (int i = 0; i < rows * COLUMNS; i++)
            KitSprites.drawSlot(g, t, px + i % COLUMNS * 18, y + GRID + i / COLUMNS * 18);
    }

    /** @param pointing whether the Outputs panel is about the selected filter, which is framed then */
    void render(GuiGraphics g, Font font, int mouseX, int mouseY, boolean pointing) {
        this.mouseX = mouseX;
        this.mouseY = mouseY;

        List<Component> lines = new ArrayList<>();
        pointed = ItemStack.EMPTY;
        renderRow(g, font, lines, pointing);
        renderInventory(g, font, lines);
        if (filter() != null)
            renderPanel(g, font, filter(), lines);

        boolean over = onList(mouseX, mouseY);
        renderList(g, font);

        boolean dragging = (dragged >= 0 || taken >= 0) && Math.hypot(mouseX - fromX, mouseY - fromY) > 4;
        ItemStack carried = carriedStack();
        if ((dragging && dragged >= 0 || !carried.isEmpty()) && mouseX >= 0) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 300);
            if (dragged >= 0 && dragged < list().size() && !empty(list().get(dragged)))
                picture(g, font, list().get(dragged), mouseX - 8, mouseY - 8);
            else {
                g.renderItem(carried, mouseX - 8, mouseY - 8);
                g.renderItemDecorations(font, carried, mouseX - 8, mouseY - 8);
            }
            g.pose().popPose();
        } else if (!over && !lines.isEmpty()) {
            if (pointed.isEmpty())
                g.renderComponentTooltip(font, lines, mouseX, mouseY);
            else
                g.renderTooltip(font, lines, pointed.getTooltipImage(), pointed, mouseX, mouseY);
        }
    }

    /** Text that should fit; what does not is reported to client/dev/MagnetCheck. */
    private void words(GuiGraphics g, Font font, Component line, int from, int to, int at, int color) {
        if (font.width(line) > to - from)
            cut.add(line.getString());
        GuiKitTheme.drawClippedText(g, font, line, from, to, at, color, false);
    }

    private void describe(int index, MagnetFilter f, List<Component> lines) {
        for (Rule rule : f.rules().stream().limit(6).toList()) {
            lines.add(Component.empty().append(title(rule)).append(brief(f.action(), rule)));
            List<Component> narrow = new ArrayList<>();
            conditions(rule, narrow);
            narrow.forEach(c -> lines.add(Component.literal("  ").append(c).withStyle(ChatFormatting.AQUA)));
        }
        if (f.rules().size() > 6)
            lines.add(text("and_more", f.rules().size() - 6));
        lines.add(does(f).withStyle(s -> s.withColor(color(f.action()) & 0xFFFFFF)));
        for (Dest next : f.spill())
            lines.add(text("spill", host.place(next)).withStyle(ChatFormatting.GRAY));
        if (f.action() == Action.AE2 && offline() != null)
            lines.add(offline().copy().withStyle(ChatFormatting.GOLD));
        if (f.still())
            lines.add(text("still").withStyle(ChatFormatting.GRAY));
        if (f.paused())
            lines.add(text("paused").withStyle(ChatFormatting.GOLD));
        if (host.editable()) {
            lines.add(text(open && index == picked ? "slot_help.open" : "slot_help").withStyle(ChatFormatting.DARK_GRAY));
            lines.add(text("slot_help.order").withStyle(ChatFormatting.DARK_GRAY));
            if (f.rules().size() == 1 && f.action() != Action.LEAVE)
                lines.add(text("wheel").withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    private void renderRow(GuiGraphics g, Font font, List<Component> lines, boolean pointing) {
        GuiKitTheme t = theme.get();
        List<MagnetFilter> all = list();
        int over = filterAt(mouseX, mouseY), sy = y + host.row() + 1;

        for (int i = 0; i < FilterList.SLOTS; i++) {
            int index = page * FilterList.SLOTS + i, sx = x + i * 18 + 1;
            MagnetFilter f = index < all.size() ? all.get(index) : null;

            if (index == picked && (open || pointing && f != null))
                g.renderOutline(sx - 1, sy - 1, 18, 18, t.btnSelectedBg | 0xFF000000);
            if (index == over)
                g.fill(sx, sy, sx + 16, sy + 16, 0x50FFFFFF);
            if (!empty(f)) {
                picture(g, font, f, sx, sy);
                badge(g, font, sx, sy - 1 + BADGE, f);
            } else {
                g.fill(sx + 5, sy + 7, sx + 11, sy + 9, 0x70FFFFFF);
                g.fill(sx + 7, sy + 5, sx + 9, sy + 11, 0x70FFFFFF);
            }
        }

        if (over >= 0 && over < all.size() && !empty(all.get(over))) {
            // A title of its own: tooltip mods set the first line apart, which split the entries.
            lines.add(text("slot", over + 1));
            describe(over, all.get(over), lines);
        } else if (over >= 0) {
            lines.add(text("empty"));
            lines.add(text("empty.tip").withStyle(ChatFormatting.GRAY));
        }
    }

    private void renderInventory(GuiGraphics g, Font font, List<Component> lines) {
        GuiKitTheme t = theme.get();
        MagnetFilter f = filter();
        var items = Minecraft.getInstance().player.getInventory();

        for (int i = 0; i < 36; i++) {
            ItemStack stack = items.getItem(i);
            int sx = slotX(i) + 1, sy = slotY(i) + 1;
            // Lit: the open filter covers it.
            if (f != null && !stack.isEmpty() && f.matches(stack)) {
                g.fill(sx - 1, sy - 1, sx + 17, sy + 17, t.btnSelectedBg | 0xFF000000);
                g.fill(sx, sy, sx + 16, sy + 16, t.dark ? 0xFF3B5468 : 0xFF7FA6C4);
            }
            g.renderItem(stack, sx, sy);
            g.renderItemDecorations(font, stack, sx, sy);
        }

        int slot = invSlotAt(mouseX, mouseY);
        if (slot < 0)
            return;

        AbstractContainerScreen.renderSlotHighlight(g, slotX(slot) + 1, slotY(slot) + 1, 0);
        ItemStack stack = items.getItem(slot);
        if (stack.isEmpty())
            return;

        itemTip(stack, lines);
        if (host.editable())
            lines.add(text(f == null ? "inventory" : entryOf(f, stack) >= 0 ? "inventory.listed" : "inventory.in").withStyle(ChatFormatting.GRAY));
    }

    private void renderPanel(GuiGraphics g, Font font, MagnetFilter f, List<Component> lines) {
        GuiKitTheme t = theme.get();

        words(g, font, text("slot", picked + 1), px + 1, px + INNER - (f.still() ? 52 : 35), y + 7, t.text);
        if (news() != null) {
            // Over the title line and its buttons, for the moment it is there.
            g.pose().pushPose();
            g.pose().translate(0, 0, 250);
            g.fill(px - 1, y + 3, px + INNER + 1, y + 19, t.panelBg | 0xFF000000);
            words(g, font, news(), px + 1, px + INNER, y + 7, t.error);
            g.pose().popPose();
        }

        renderGrid(g, font, t, f, lines);
    }

    private void renderGrid(GuiGraphics g, Font font, GuiKitTheme t, MagnetFilter f, List<Component> lines) {
        if (sliding && mouseY >= 0)
            scroll = Math.clamp(Math.round((mouseY - y - GRID - thumb() / 2.0) / (rows * 18 - thumb()) * lastRow()), 0, lastRow());

        for (int i = scroll * COLUMNS; i < Math.min(f.rules().size(), (scroll + rows) * COLUMNS); i++) {
            int sx = cellX(i) + 1, sy = cellY(i) + 1;
            if (shows(i))
                g.fill(sx - 1, sy - 1, sx + 17, sy + 17, t.btnSelectedBg | 0xFF000000);
            g.renderItem(icon(f.rules().get(i)), sx, sy);
            mark(g, font, f.rules().get(i), sx, sy);
            count(g, font, f, f.rules().get(i), sx, sy);
        }

        if (lastRow() > 0) {
            // In the margin, as the six columns take the whole width; the wheel does the same.
            int bx = px + INNER + 1, by = y + GRID, tall = rows * 18;
            int from = by + Math.round((tall - thumb()) * (float) scroll / lastRow());
            g.fill(bx, by, bx + 3, by + tall, t.scrollTrack | 0xFF000000);
            g.fill(bx, from, bx + 3, from + thumb(), sliding || onBar(mouseX, mouseY) ? t.btnHoverText | 0xFF000000 : t.accentBlue);
        }

        int over = entryAt(mouseX, mouseY);
        if (over >= 0) {
            AbstractContainerScreen.renderSlotHighlight(g, cellX(over) + 1, cellY(over) + 1, 0);
            // Again, over the highlight: this is the number the wheel is turning.
            count(g, font, f, f.rules().get(over), cellX(over) + 1, cellY(over) + 1);
            Rule hovered = f.rules().get(over);
            if (hovered.by() == Rule.By.ITEM)
                itemTip(item(hovered.item()), lines);
            else
                lines.add(title(hovered));
            conditions(f.rules().get(over), lines);
            if (f.action() != Action.LEAVE) {
                Rule rule = f.rules().get(over);
                if (rule.amount() > 0)
                    lines.add(text("number." + meaning(f.action()), rule.amount()).withStyle(ChatFormatting.YELLOW));
                if (rule.limit() > 0)
                    lines.add(text("number.stop.me", rule.limit()).withStyle(ChatFormatting.YELLOW));
            }
            if (host.editable()) {
                lines.add(text("entry_help").withStyle(ChatFormatting.DARK_GRAY));
                if (f.action() != Action.LEAVE)
                    lines.add(text("wheel").withStyle(ChatFormatting.DARK_GRAY));
            }
        } else if (inGrid(mouseX, mouseY) && f.rules().isEmpty()) {
            lines.add(text("hint.empty").withStyle(ChatFormatting.GRAY));
        }
    }

    /** The item's tooltip as it is anywhere else, with its mod and whatever other mods add. */
    private void itemTip(ItemStack stack, List<Component> lines) {
        pointed = stack;
        lines.addAll(Screen.getTooltipFromItem(Minecraft.getInstance(), stack));
    }

    // ---- completions ----

    private static final int SUGGESTIONS = 6, SUGGESTION_H = 11;

    /** Brings the list up to date with the line; false while there is none to show. */
    private boolean listShown() {
        if (typed == null || screen.getFocused() != typed || FoxKit.POPOVERS.open(screen) != null || line.equals(dismissed))
            return false;

        if (!line.equals(foundFor)) {
            foundFor = line;
            found = FilterSuggest.find(line);
            lit = first = 0;
        }

        return !found.isEmpty();
    }

    /** x, y, width, height: above the line, as wide as what is in it, over the window if need be. */
    private int[] listBox() {
        Font font = Minecraft.getInstance().font;
        int widest = found.stream().skip(first).limit(SUGGESTIONS)
                .mapToInt(e -> font.width(e.value()) + (e.name().isEmpty() ? 0 : font.width(e.name()) + 10)).max().orElse(0);
        int w = Math.clamp(widest + 8, INNER + 2, Math.max(INNER + 2, screen.width - px - 4));
        int h = Math.min(SUGGESTIONS, found.size()) * SUGGESTION_H + 2;
        return new int[] {px - 1, y + typedAt - h - 1, w, h};
    }

    private boolean onList(double mx, double my) {
        if (!listShown())
            return false;

        int[] b = listBox();
        return in(mx, my, b[0], b[1], b[2], b[3]);
    }

    private int listRow(double my) {
        return Math.min(first + (int) (my - listBox()[1] - 1) / SUGGESTION_H, found.size() - 1);
    }

    private void renderList(GuiGraphics g, Font font) {
        if (!listShown())
            return;

        GuiKitTheme t = theme.get();
        int[] b = listBox();
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.fill(b[0] - 1, b[1] - 1, b[0] + b[2] + 1, b[1] + b[3] + 1, t.btnSelectedBg | 0xFF000000);
        g.fill(b[0], b[1], b[0] + b[2], b[1] + b[3], t.panelBg | 0xFF000000);

        for (int i = first; i < Math.min(found.size(), first + SUGGESTIONS); i++) {
            var entry = found.get(i);
            int row = b[1] + 1 + (i - first) * SUGGESTION_H, right = b[0] + b[2] - 3;
            if (i == lit)
                g.fill(b[0] + 1, row, b[0] + b[2] - 1, row + SUGGESTION_H, t.dark ? 0xFF3B5468 : 0xFF7FA6C4);

            int name = entry.name().isEmpty() ? 0 : Math.min(font.width(entry.name()), right - b[0] - 13 - font.width(entry.value()));
            GuiKitTheme.drawClippedText(g, font, Component.literal(entry.value()), b[0] + 3, right - (name > 0 ? name + 8 : 0), row + 2, t.text, false);
            if (name > 0)
                GuiKitTheme.drawClippedText(g, font, Component.literal(entry.name()), right - name, right, row + 2, t.muted, false);
        }

        g.pose().popPose();
    }

    private void moveLit(int by) {
        lit = Math.floorMod(lit + by, found.size());
        first = Math.clamp(first, Math.max(0, lit - SUGGESTIONS + 1), lit);
    }

    /** Adds that completion; what cannot be added stays written. */
    private void pick(int index) {
        typed.setValue(found.get(index).value());
        addTyped();
    }

    private int thumb() {
        return Math.max(10, rows * 18 * rows / (lastRow() + rows));
    }

    private boolean onBar(double mx, double my) {
        return open && lastRow() > 0 && in(mx, my, px + INNER, y + GRID, 6, rows * 18);
    }

    /** What an AE2 filter does while the network is out of reach, null while it is not. */
    private @Nullable Component offline() {
        if (host.ae() != 1 && host.ae() != 2)
            return null;

        String state = host.ae() == 1 ? "unlinked." : "offline.";
        return text(state + (!host.magnetar() ? "me" : host.filters().chest() ? "chest" : "wait"));
    }

    /** A filter in 16 px: its item, or up to four of them at half the size. */
    private void picture(GuiGraphics g, Font font, MagnetFilter f, int sx, int sy) {
        List<Rule> rules = f.rules();

        if (rules.size() == 1) {
            g.renderItem(icon(rules.getFirst()), sx, sy);
            count(g, font, f, rules.getFirst(), sx, sy);
        } else {
            for (int i = 0; i < Math.min(rules.size(), rules.size() > 4 ? 3 : 4); i++) {
                g.pose().pushPose();
                g.pose().translate(sx + i % 2 * 8, sy + i / 2 * 8, 0);
                g.pose().scale(0.5F, 0.5F, 0.5F);
                g.renderItem(icon(rules.get(i)), 0, 0);
                g.pose().popPose();
            }
            if (rules.size() > 4) {
                g.fill(sx + 11, sy + 9, sx + 13, sy + 15, 0xFFE8E8EC);
                g.fill(sx + 9, sy + 11, sx + 15, sy + 13, 0xFFE8E8EC);
            }
        }

        mark(g, font, rules.getFirst(), sx, sy);

        if (f.paused()) {
            // Still there to be read, but plainly not in use.
            g.pose().pushPose();
            g.pose().translate(0, 0, 250);
            g.fill(sx, sy, sx + 16, sy + 16, theme.get().dark ? 0xB82A2B31 : 0xB88C8E9C);
            g.pose().popPose();
        }
    }

    /** The number of an entry where a stack has its count, in yellow; one too long for the slot in thousands. */
    private void count(GuiGraphics g, Font font, MagnetFilter f, Rule rule, int sx, int sy) {
        if (rule.amount() == 0 || f.action() == Action.LEAVE)
            return;

        String number = Stepper.brief(rule.amount());
        float scale = Math.min(1, 18F / font.width(number));
        g.pose().pushPose();
        g.pose().translate(sx + 17, sy + 17, 200);
        g.pose().scale(scale, scale, 1);
        // Outlined, as yellow alone is lost on the light theme's slots.
        int from = -font.width(number);
        for (int[] off : new int[][] {{-1, 0}, {1, 0}, {0, -1}, {0, 1}, {1, 1}})
            g.drawString(font, number, from + off[0], -8 + off[1], INK, false);
        g.pose().translate(0, 0, 1);
        g.drawString(font, number, from, -8, 0xFFFFD75E, false);
        g.pose().popPose();
    }

    private void mark(GuiGraphics g, Font font, Rule rule, int sx, int sy) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        String sign = rule.by() == Rule.By.TAG ? "#" : rule.by() == Rule.By.MOD ? "@" : rule.by() == Rule.By.ANY ? "*" : "";
        g.drawString(font, sign, sx, sy, 0xFFFFD54A, true);
        if (rule.narrowed())
            g.fill(sx + 12, sy, sx + 16, sy + 4, 0xFF40E0FF);
        g.pose().popPose();
    }

    /** What happens, as a coloured sign: an arrow, ME (amber while it cannot be reached), a cross, a dash; two bars while paused. */
    private void badge(GuiGraphics g, Font font, int gx, int gy, MagnetFilter f) {
        Action action = f.paused() ? Action.LEAVE : f.action();
        int face = action == Action.AE2 && host.ae() != 3 ? AMBER : color(action), cx = gx + 8;

        g.fill(gx, gy, gx + 16, gy + 10, 0xFF0D0D11);
        g.fill(gx + 1, gy, gx + 15, gy + 9, face);

        if (f.paused()) {
            g.fill(cx - 2, gy + 1, cx, gy + 8, INK);
            g.fill(cx + 1, gy + 1, cx + 3, gy + 8, INK);
        } else if (action == Action.AE2) {
            g.drawString(font, "ME", cx - 5, gy + 1, INK, false);
        } else if (action == Action.VOID) {
            for (int i = 0; i < 5; i++) {
                g.fill(cx - 3 + i, gy + 2 + i, cx - 1 + i, gy + 3 + i, INK);
                g.fill(cx + 1 - i, gy + 2 + i, cx + 3 - i, gy + 3 + i, INK);
            }
        } else if (action == Action.LEAVE) {
            g.fill(cx - 3, gy + 4, cx + 3, gy + 6, INK);
        } else {
            g.fill(cx - 1, gy + 1, cx + 1, gy + 4, INK);
            for (int i = 0; i < 3; i++)
                g.fill(cx - 3 + i, gy + 4 + i, cx + 3 - i, gy + 5 + i, INK);
        }
    }

    // ---- input ----

    /** The entry for exactly this item in a filter, -1 for none. */
    private static int entryOf(@Nullable MagnetFilter f, ItemStack stack) {
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();

        for (int i = 0; f != null && i < f.rules().size(); i++)
            if (f.rules().get(i).by() == Rule.By.ITEM && f.rules().get(i).item().equals(id))
                return i;

        return -1;
    }

    /** What is on the mouse: the game's own carried stack, as in any inventory. */
    private static ItemStack carriedStack() {
        return Minecraft.getInstance().player.inventoryMenu.getCarried();
    }

    /**
     * A click on the player's own inventory as its screen would send it, -1 for beside every window. There is no menu of our
     * own: with none open the player's is the one the server listens to.
     */
    private void send(int slot, int button, ClickType type) {
        var minecraft = Minecraft.getInstance();
        var player = minecraft.player;
        if (player.containerMenu != player.inventoryMenu)
            return;

        // The magnet whose settings these are stays where it is.
        if (!host.magnetar() && slot >= 0 && (player.getInventory().getItem(slot).is(FoxsTweaksItems.ITEM_MAGNET.get())
                || type == ClickType.SWAP && player.getInventory().getItem(button).is(FoxsTweaksItems.ITEM_MAGNET.get())))
            return;

        int at = slot < 0 ? AbstractContainerMenu.SLOT_CLICKED_OUTSIDE : slot < 9 ? InventoryMenu.USE_ROW_SLOT_START + slot : slot;
        minecraft.gameMode.handleInventoryMouseClick(player.inventoryMenu.containerId, at, button, type, player);
    }

    /** An item of the inventory was clicked. A click picks it up; with Shift it goes into the open filter, else into the first empty slot. */
    public void clickInventory(int slot, boolean shift) {
        if (!shift) {
            send(slot, 0, ClickType.PICKUP);
            return;
        }

        ItemStack stack = Minecraft.getInstance().player.getInventory().getItem(slot);
        if (stack.isEmpty() || !host.editable())
            return;

        commit();
        if (filter() != null)
            addItem(picked, stack);
        else if (list().size() == pages() * FilterList.SLOTS)
            say(text("refused.slots"));
        else if (addItem(list().size(), stack))
            page = (list().size() - 1) / FilterList.SLOTS;
    }

    /** What comes before the widgets: the list of completions lies over them, and what is carried may go down anywhere. */
    boolean clickedFirst(double mx, double my, int button) {
        if (button < 2 && onList(mx, my)) {
            pick(listRow(my));
            return true;
        }

        ItemStack carried = carriedStack();
        if (carried.isEmpty() || button > 1)
            return false;

        if (filterAt(mx, my) >= 0 || inGrid(mx, my)) {
            dropAt(carried, mx, my);
            return true;
        }

        // Beside every window it is thrown out, as anywhere.
        if (!onWindows(mx, my)) {
            send(-1, button, ClickType.PICKUP);
            return true;
        }

        return false;
    }

    private boolean addItem(int index, ItemStack stack) {
        return add(index, Rule.of(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()));
    }

    boolean clicked(double mx, double my, int button) {
        commit();
        int index = filterAt(mx, my), slot = invSlotAt(mx, my), part = entryAt(mx, my);
        fromX = mx;
        fromY = my;

        if (button > 1)
            return false;

        if (!host.editable())
            return index >= 0 || slot >= 0;

        if (index >= 0) {
            // A slot opens when the button comes up again, as it may be dragged until then.
            if (button == 0)
                dragged = index;
            else if (index < list().size())
                pause(index);
            return true;
        }

        if (part >= 0) {
            if (button == 1)
                take(part);
            else
                openMenu(part);
            return true;
        }

        if (button == 0 && onBar(mx, my)) {
            sliding = true;
            return true;
        }

        if (slot < 0)
            return inGrid(mx, my);

        if (button == 0 && Screen.hasShiftDown() && carriedStack().isEmpty()) {
            clickInventory(slot, true);
            return true;
        }

        boolean empty = carriedStack().isEmpty();
        send(slot, button, ClickType.PICKUP);
        // It may be dragged on from here.
        if (button == 0 && empty && !carriedStack().isEmpty())
            taken = slot;
        return true;
    }

    /** Lets go: a filter where it was opens or closes, on another slot it takes that place; an item where it was, on a filter's slot or on the grid goes in. */
    boolean released(double mx, double my) {
        int filter = dragged, slot = taken, over = filterAt(mx, my);
        boolean slid = sliding;
        dragged = taken = -1;
        sliding = false;

        if (filter >= 0) {
            if (over == filter && open && filter == picked)
                back();
            else if (over == filter)
                open(filter);
            else if (over >= 0 && filter < list().size())
                move(filter, over);
            return true;
        }

        if (slot < 0)
            return slid;

        int onto = invSlotAt(mx, my);
        // A drag onto a filter names the item there and brings it back; onto another slot it moves, as anywhere.
        if (over >= 0 || inGrid(mx, my)) {
            dropAt(carriedStack(), mx, my);
            send(slot, 0, ClickType.PICKUP);
        } else if (onto >= 0 && onto != slot && !carriedStack().isEmpty())
            send(onto, 0, ClickType.PICKUP);
        return true;
    }

    /** The wheel over an entry, or over a slot with only one, sets its number; elsewhere on the row or the grid it scrolls. */
    boolean scrolled(double mx, double my, int way) {
        if (way == 0)
            return false;

        if (onList(mx, my)) {
            first = Math.clamp(first - way, 0, Math.max(0, found.size() - SUGGESTIONS));
            lit = Math.clamp(lit, first, Math.min(found.size(), first + SUGGESTIONS) - 1);
            return true;
        }

        int slot = filterAt(mx, my), entry = entryAt(mx, my);
        if (slot >= 0 && slot < list().size() && list().get(slot).rules().size() == 1 && count(slot, 0, way)
                || entry >= 0 && count(picked, entry, way))
            return true;

        if (pages() > 1 && (slot >= 0 || in(mx, my, x + 78, y + 3, 30, 16))) {
            turn(-way);
            return true;
        }

        if (lastRow() == 0 || !inGrid(mx, my) && !onBar(mx, my))
            return false;

        scroll = Math.clamp(scroll - way, 0, lastRow());
        return true;
    }

    /** Where an item dragged out of JEI or EMI may be let go, each as x, y, width, height: the row of slots, and the grid. */
    public List<int[]> dropAreas() {
        int[] row = {x, y + host.row(), WIDTH, 18};
        return !host.editable() ? List.of() : open ? List.of(row, new int[] {px, y + GRID, INNER, rows * 18}) : List.of(row);
    }

    /** An item let go over the grid goes into the open filter, over a slot into that one. */
    public void drop(ItemStack stack) {
        var minecraft = Minecraft.getInstance();
        double mx = minecraft.mouseHandler.xpos() * screen.width / minecraft.getWindow().getScreenWidth();
        double my = minecraft.mouseHandler.ypos() * screen.height / minecraft.getWindow().getScreenHeight();
        dropAt(stack, mx, my);
    }

    void dropAt(ItemStack stack, double mx, double my) {
        int over = filterAt(mx, my);
        if (stack.isEmpty() || over < 0 && !inGrid(mx, my))
            return;

        commit();
        int index = over < 0 ? picked : Math.min(over, list().size());
        if (index < list().size() && entryOf(list().get(index), stack) >= 0)
            say(text("refused.listed"));
        else
            addItem(index, stack);
    }

    boolean keyPressed(int keyCode, int scanCode) {
        if (inventoryKey(keyCode, scanCode))
            return true;

        boolean list = listShown();
        if (list && (keyCode == 264 || keyCode == 265)) {
            moveLit(keyCode == 264 ? 1 : -1);
            return true;
        }

        if (list && keyCode == 258) {
            typed.setValue(found.get(lit).value());
            return true;
        }

        if (list && keyCode == 256) {
            dismissed = line;
            return true;
        }

        if (typed != null && screen.getFocused() == typed && (keyCode == 257 || keyCode == 335)) {
            // A whole item id means itself.
            Rule whole = Rule.parse(line);
            if (list && (whole == null || whole.by() != Rule.By.ITEM))
                pick(lit);
            else
                addTyped();
            return true;
        }

        // Escape puts the panel away first.
        if (open && keyCode == 256 && !(screen.getFocused() instanceof Stepper s && s.typing())) {
            back();
            return true;
        }

        return false;
    }

    /** The drop, hotbar and off hand keys over an inventory slot. Not while something is being typed. */
    private boolean inventoryKey(int keyCode, int scanCode) {
        var options = Minecraft.getInstance().options;
        int slot = invSlotAt(mouseX, mouseY);
        if (slot < 0 || !carriedStack().isEmpty() || screen.getFocused() instanceof EditBox || screen.getFocused() instanceof Stepper s && s.typing())
            return false;

        if (options.keyDrop.matches(keyCode, scanCode)) {
            send(slot, Screen.hasControlDown() ? 1 : 0, ClickType.THROW);
            return true;
        }

        if (options.keySwapOffhand.matches(keyCode, scanCode)) {
            send(slot, Inventory.SLOT_OFFHAND, ClickType.SWAP);
            return true;
        }

        for (int i = 0; i < options.keyHotbarSlots.length; i++)
            if (options.keyHotbarSlots[i].matches(keyCode, scanCode)) {
                send(slot, i, ClickType.SWAP);
                return true;
            }

        return false;
    }

    // ---- hooks for client/dev/MagnetCheck ----

    public double[] devSlot(int index) {
        return new double[] {slotX(index) + 9, slotY(index) + 9};
    }

    public double[] devFilter(int index) {
        return new double[] {x + index % FilterList.SLOTS * 18 + 9, y + host.row() + 9};
    }

    public double[] devEntry(int index) {
        return new double[] {cellX(index) + 9, cellY(index) + 9};
    }

    /** The row, the inventory and the open panel's grid, each as x, y, width, height. */
    public List<int[]> devAreas() {
        List<int[]> all = new ArrayList<>(List.of(new int[] {x, y + host.row(), WIDTH, BADGE + 10},
                new int[] {x, y + host.inventory(), WIDTH, 54}, new int[] {x, y + host.inventory() + HOTBAR, WIDTH, 18}));
        if (open)
            all.add(new int[] {px, y + GRID, INNER, rows * 18});
        return all;
    }

    Set<String> devCut() {
        return cut;
    }

    /** Opens a filter by number, closes the panel with -1. */
    public void devOpen(int index) {
        if (index >= 0)
            open(index);
        else
            back();
    }

    /** The number of the open filter, -1 for none. */
    public int devOpened() {
        return open ? picked : -1;
    }

    public int devPage() {
        return page;
    }

    public int devScroll() {
        return scroll;
    }

    /** Written in the line for it, and not added yet. */
    public void devTyping(String line) {
        typed.setValue(line);
    }

    public void devType(String line) {
        typed.setValue(line);
        addTyped();
    }

    /** Focuses the line, as a click in it would. */
    public void devFocusTyping() {
        screen.setFocused(typed);
    }

    /** The completions on show. */
    public List<String> devFound() {
        return listShown() ? found.stream().map(FilterSuggest.Entry::value).toList() : List.of();
    }

    public String devHeld() {
        return carriedStack().isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(carriedStack().getItem()).toString();
    }

    public int devRows() {
        return rows;
    }

    /** As if Shift (16) or Ctrl (64) was held, 0 for neither. */
    public static void devHold(int by) {
        Stepper.devBy = by;
    }

    /** The -, the number and the + in the open menu of an entry. */
    public double[][] devStepper() {
        double cy = number.getY() + 8;
        return new double[][] {{number.getX() + 5, cy}, {number.getX() + 32, cy}, {number.getX() + 59, cy}};
    }

    /** The bar beside the grid. */
    public double[] devBar() {
        return new double[] {px + INNER + 2, y + GRID + 9};
    }

    /** Digits typed into the open menu of an entry, and not taken yet. */
    public void devHalf(String digits) {
        number.typed = digits;
    }

    public void devNumber(String digits) {
        number.typed = digits;
        commit();
    }

    public String devNotice() {
        return news() == null ? "" : news().getString();
    }
}
