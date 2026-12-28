package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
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
import io.github.watdafawx.foxui.KitCheckbox;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitIconButton;
import io.github.watdafawx.foxui.KitPopover;
import io.github.watdafawx.foxui.KitScrollbar;
import io.github.watdafawx.foxui.KitSprites;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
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

/**
 * The filters of the magnet and the Magnetar. The front page is one row of filter slots with a badge for what each does, and
 * Rest and Full. A slot opens into a page of its own: what the filter does, a grid of its entries (items, tags and mods,
 * mixed), a line for typing one, and the player's inventory, whose items go into the grid with a click. Nothing in the
 * inventory moves: a click only puts the item's name on the filter. A click on an entry opens a menu that turns it into a tag
 * or a mod of that item, sets its conditions or removes it.
 *
 * <p>{@link #place} adds the widgets, {@link #drawSlots} what is behind them and {@link #render} what is in front.
 */
public final class FilterPanel {
    public static final int WIDTH = 162;
    /** The whole window's height with a slot's page on it, which is the tallest there is, and with the row of slots. */
    static final int HEIGHT = 231;
    private static final int FRONT = 88;
    /** Where the parts start in the window: the row, then those of a slot's page. */
    private static final int SLOTS = 23, VERBS = 22, AMOUNT = 40, NOTE = 58, GRID = 74, TYPED = 130, INVENTORY = 149, HOTBAR = 57;
    private static final int REST_X = 110, FULL_X = 137, WORD_W = 25, PAUSE_W = 38, CLEAR_W = 34;
    private static final int COLUMNS = 9, ROWS = 3;
    /** Picked in place of an entry: whose popover is open. */
    private static final int REST = -1, FULL = -2;
    private static final int POPOVER = 154, MENU = 126, MENU_TAGS = 5, LINE = 17;
    /** Entries one filter takes from the screen; an older one may hold more. */
    private static final int MOST = 54;
    private static final int[] DURABILITY = {0, Rule.UNUSED, 10, 25, 50};
    private static final int GREEN = 0xFF5FB84F, BLUE = 0xFF38B9D2, AMBER = 0xFFD9A43B, RED = 0xFFE0573A, GREY = 0xFF9C9EAA, INK = 0xFF101114;

    /** The device behind the page. */
    interface Host {
        FilterList filters();

        void save(FilterList next);

        boolean magnetar();

        /** One of {@link dev.watdafawx.foxstweaks.magnet.MagnetNetwork}'s AE2 states. */
        int ae();

        /** Whether the network can be reached, and what to do about it if not. */
        Component network();

        /** Below the choice for a full inventory: a magnet's "follow", a Magnetar's "use the chest". */
        boolean leftovers();

        void leftovers(boolean on);

        /** A Magnetar only: what stands there, and the page to pick another place. */
        default ItemButton.Art picture(Dest dest) {
            return ItemButton.mono("box");
        }

        default Component place(Dest dest) {
            return Component.empty();
        }

        /** The same in a word, for a small button. */
        default Component shortPlace(Dest dest) {
            return Component.empty();
        }

        default String letter(Dest dest) {
            return "";
        }

        default void pickPlace(AbstractWidget anchor, Component title, Supplier<Dest> now, boolean auto, boolean network, Consumer<Dest> set) {
        }
    }

    private final Screen screen;
    private final Supplier<GuiKitTheme> theme;
    private final Runnable rebuild;
    private final Host host;
    private int x, y;
    /** The six slots on show, and the filter whose page is open. */
    private int page, picked;
    private boolean open;
    /** First row of entries in sight. */
    private int scroll;
    private @Nullable KitEditBox typed;
    /** What is written in it, kept while the page is laid out anew. */
    private String line = "";
    private @Nullable Stepper number;
    private TextButton rest, full;
    /** The open menu of an entry, or of Rest or Full, and which of them. */
    private @Nullable KitPopover popover;
    private int popoverOf;
    private @Nullable Component notice;
    private long noticeUntil;
    /** The filter or the inventory slot the mouse button went down on, and where; the scrollbar. */
    private int dragged = -1, taken = -1;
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

    /** The one whose page is open. */
    private @Nullable MagnetFilter filter() {
        return picked < list().size() ? list().get(picked) : null;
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

    private void changeRest(UnaryOperator<MagnetFilter> how) {
        host.save(host.filters().withRest(how.apply(host.filters().rest())));
        rest.refresh();
    }

    private void commit() {
        if (number != null)
            number.commit();
    }

    /** Back to the row, for when another tab is shown. */
    void close() {
        commit();
        open = false;
        dragged = taken = -1;
        tidy();
    }

    /** The window goes away, maybe only while JEI shows a recipe: a slot's page is still there afterwards. */
    void leave() {
        commit();
        if (empty(filter()))
            open = false;
        tidy();
    }

    /** A filter without entries is only kept while its page is open. */
    private void tidy() {
        List<MagnetFilter> kept = list().stream().filter(f -> !f.rules().isEmpty()).toList();
        if (kept.size() == list().size())
            return;

        picked -= (int) list().stream().limit(picked).filter(f -> f.rules().isEmpty()).count();
        host.save(host.filters().withFilters(kept));
    }

    /** Shows a slot's page; an empty slot becomes a new filter, the one after the last. */
    private void open(int index) {
        if (index >= list().size())
            host.save(host.filters().with(list().size(), MagnetFilter.of(Action.TAKE)));
        picked = Math.min(index, list().size() - 1);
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
        MagnetFilter moved = next.remove(from);
        next.add(Math.min(to, next.size()), moved);
        host.save(host.filters().withFilters(next));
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

    /** Adds an entry to the picked filter, or makes one of it in an empty slot. */
    private boolean add(Rule rule) {
        MagnetFilter f = filter() == null ? MagnetFilter.of(Action.TAKE) : filter();
        picked = Math.min(picked, list().size());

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
        host.save(host.filters().with(picked, f.withRules(rules)));
        // Where it went is in sight.
        scroll = lastRow();
        return true;
    }

    private void take(int index) {
        List<Rule> rules = new ArrayList<>(rules());
        rules.remove(index);
        save(rules);
    }

    /** Swaps an entry for another, unless that is in the filter already: then one of them is enough. */
    private void turn(int index, Rule next) {
        List<Rule> rules = new ArrayList<>(rules());
        rules.remove(index);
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

    private void addTyped() {
        if (line.isBlank())
            return;

        Rule rule = Rule.parse(line);
        if (rule == null)
            say(text("refused.invalid"));
        typed.setInvalid(rule == null);
        if (rule != null && add(rule))
            typed.setValue("");
    }

    /** Shown for a moment: in place of the window's title, or over the line above the grid. */
    private void say(Component why) {
        notice = why;
        noticeUntil = Util.getMillis() + 3000;
    }

    private @Nullable Component news() {
        return notice != null && Util.getMillis() < noticeUntil ? notice : null;
    }

    // ---- the title line ----

    @Nullable
    Component notice() {
        return open ? null : news();
    }

    /** The page's own title, or null for the window's. */
    @Nullable
    Component title() {
        return open ? text("slot", picked + 1) : null;
    }

    /** Room taken at the start of the title line. */
    int titleInset() {
        return open ? 19 : 0;
    }

    /** And at its end. */
    int titleEnd() {
        return open ? PAUSE_W + CLEAR_W + 4 : 38 + (pages() > 1 && notice() == null ? 34 : 0);
    }

    /** Whether a slot's page is open, whose title line has no room for the window's own buttons. */
    boolean inSlot() {
        return open;
    }

    int height() {
        return open ? HEIGHT : FRONT;
    }

    // ---- layout ----

    private <W extends AbstractWidget> W widget(W w) {
        return screen.addRenderableWidget(w);
    }

    private TextButton button(int bx, int by, int w, Component label, Runnable press) {
        return new TextButton(theme, bx, by, w, label, press);
    }

    private KitCheckbox tick(int bx, int by, int w, String key, boolean on, Consumer<Boolean> set) {
        var box = new KitCheckbox(theme, bx, by, text(key), on, value -> {
            commit();
            set.accept(value);
        });
        box.setWidth(Math.min(box.getWidth(), w));
        box.setTooltip(Tooltip.create(text(key + ".tip")));
        return box;
    }

    /** @param left the content's left edge, {@code top} the window's top */
    void place(int left, int top) {
        x = left;
        y = top;
        typed = null;
        number = null;
        dragged = taken = -1;
        sliding = false;
        popover = null;
        cut.clear();

        // The filter may be gone since, a Magnetar's by another player.
        if (open && filter() == null)
            open = false;

        page = open ? picked / FilterList.SLOTS : Math.min(page, pages() - 1);
        if (open)
            placeSlot();
        else
            placeFront();
    }

    int pages() {
        return Math.max(1, (list().size() + FilterList.SLOTS - 1) / FilterList.SLOTS);
    }

    private void placeFront() {
        // Only for settings from before 1.177.0 that made more than fit.
        if (pages() > 1) {
            var back = widget(new KitIconButton(theme, x + WIDTH - 69, y + 4, 15, KitSprites.Icon.ARROW_LEFT, text("page.back"), b -> turn(-1)));
            var on = widget(new KitIconButton(theme, x + WIDTH - 53, y + 4, 15, KitSprites.Icon.ARROW_RIGHT, text("page.on"), b -> turn(1)));
            back.active = page > 0;
            on.active = page < pages() - 1;
        }

        rest = widget(button(x + REST_X, y + SLOTS, WORD_W, text("rest"), this::openRest)).tall(18).tight().litWhile(() -> shows(REST))
                .tip(() -> text("rest.tip").append("\n").append(does(host.filters().rest(), true).withStyle(ChatFormatting.GRAY)));
        full = widget(button(x + FULL_X, y + SLOTS, WORD_W, text("full"), this::openFull)).tall(18).tight().litWhile(() -> shows(FULL))
                .tip(() -> text("full.tip").append("\n").append(text(own("full." + name(host.filters().full()))).withStyle(ChatFormatting.GRAY)));
    }

    private void turn(int by) {
        page += by;
        rebuild.run();
    }

    private static String name(Enum<?> e) {
        return e.name().toLowerCase(Locale.ROOT);
    }

    private void placeSlot() {
        MagnetFilter f = filter();

        widget(new KitIconButton(theme, x, y + 4, 15, KitSprites.Icon.ARROW_LEFT, text("done"), b -> back()));
        widget(button(x + WIDTH - CLEAR_W, y + 3, CLEAR_W, text("clear"), this::clear)).tip(() -> text("clear.tip"));
        widget(button(x + WIDTH - CLEAR_W - PAUSE_W - 1, y + 3, PAUSE_W, text("pause"), () -> pause(picked)))
                .litWhile(() -> filter() != null && filter().paused()).tip(() -> text("pause.tip"));

        verbs(x, y + VERBS, WIDTH, List.of(Action.values()), f::action, this::why, next -> change(m -> m.act(next))).forEach(this::widget);
        placeAmount(y + AMOUNT, f);

        if (f.still())
            widget(tick(x, y + NOTE, WIDTH, "still", true, on -> change(m -> m.still(on))));
        else if (f.action() == Action.VOID)
            widget(protect(x, y + NOTE, WIDTH));

        typed = new KitEditBox(theme, Minecraft.getInstance().font, x, y + TYPED, WIDTH - 18, 16, text("add_hint")).setPlaceholder(text("add_hint"));
        typed.setMaxLength(128);
        typed.setValue(line);
        typed.setResponder(value -> line = value);
        typed.setTooltip(Tooltip.create(text("add_hint.tip")));
        widget(typed);
        widget(button(x + WIDTH - 16, y + TYPED, 16, Component.literal("+"), this::addTyped)).tip(() -> text("add.tip"));
    }

    /** A row of the things that can happen, the chosen one lit. */
    private List<TextButton> verbs(int bx, int by, int w, List<Action> all, Supplier<Action> now, Function<Action, Component> tip,
            Consumer<Action> set) {
        int each = w / all.size();
        List<TextButton> row = new ArrayList<>();

        for (int i = 0; i < all.size(); i++) {
            Action action = all.get(i);
            boolean last = i == all.size() - 1;
            var b = button(bx + i * each, by, last ? w - i * each : each - 1, text(verb(action)), () -> set.accept(action))
                    .litWhile(() -> action == now.get()).line(color(action)).tip(() -> usable(action) ? tip.apply(action) : why(action));
            b.active = usable(action);
            row.add(b);
        }

        return row;
    }

    private String verb(Action action) {
        return "do." + (action == Action.TAKE && host.magnetar() ? "store" : name(action));
    }

    private boolean usable(Action action) {
        return action == Action.VOID ? ServerConfig.magnetAllowVoid() : action != Action.AE2 || host.ae() > 0;
    }

    private Component why(Action action) {
        return action == Action.VOID && !usable(action) ? text("do.void.off")
                : action == Action.AE2 && !usable(action) ? text("do.ae2.none") : action != Action.AE2 ? text(own("do." + name(action)) + ".tip")
                : text(own("do.ae2") + ".tip").append("\n").append(host.network());
    }

    private static int color(Action action) {
        return switch (action) {
            case TAKE -> GREEN;
            case AE2 -> BLUE;
            case VOID -> RED;
            case LEAVE -> GREY;
        };
    }

    private void placeAmount(int z, MagnetFilter f) {
        boolean star = host.magnetar();

        if (f.action() == Action.LEAVE)
            return;

        boolean sided = star && f.action() != Action.AE2;
        int wide = !sided ? 78 : f.action() == Action.VOID ? 60 : 66;
        if (sided) {
            int from = f.action() == Action.VOID ? 38 : 0;
            var self = new TextButton[1];
            self[0] = widget(destination(x + from, z, WIDTH - wide - 2 - from, () -> filter() == null ? f : filter(), () -> host.pickPlace(self[0],
                    text("slot", picked + 1), () -> filter() == null ? f.to() : filter().to(), false, f.action() == Action.VOID && host.ae() > 0,
                    to -> change(m -> m.to(to)))));
        }

        String key = star && f.action() == Action.VOID ? "keep.star" : f.action() == Action.TAKE || star ? "stop" + (star ? ".star" : ".me")
                : f.action() == Action.AE2 ? "keep.ae2" : "keep.me";
        int index = picked;
        number = widget(new Stepper(theme, x + WIDTH - wide, z, wide, 0, MagnetFilter.MAX_AMOUNT,
                () -> index < list().size() ? list().get(index).amount() : 0, value -> {
                    // A number left half typed is taken late: by then this filter may be gone.
                    if (index < list().size() && list().get(index).action() == f.action())
                        host.save(host.filters().with(index, list().get(index).counted(value)));
                }).shift(() -> 64).none(text(key.startsWith("stop") ? "stop.none" : "keep.none")));
        number.setTooltip(Tooltip.create(text(key + ".tip").append("\n").append(text("number.tip").withStyle(ChatFormatting.GRAY))));
    }

    /** The button that shows where a Magnetar puts it. */
    private TextButton destination(int bx, int by, int w, Supplier<MagnetFilter> now, Runnable press) {
        return new TextButton(theme, bx, by, w, () -> w < 100 ? host.shortPlace(now.get().to()) : host.place(now.get().to()), press)
                .icon(() -> host.picture(now.get().to())).mayCut()
                .tip(() -> {
                    var tip = Component.empty().append(host.place(now.get().to())).append("\n").append(text("place.tip").withStyle(ChatFormatting.GRAY));
                    for (Dest next : now.get().spill())
                        tip.append("\n").append(text("spill", host.place(next)).withStyle(ChatFormatting.GRAY));
                    return tip;
                });
    }

    private KitCheckbox protect(int bx, int by, int w) {
        return tick(bx, by, w, "protect", host.filters().protect(), on -> host.save(host.filters().withProtect(on)));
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
    private KitPopover popover(int of, Component title, int w, int h) {
        shut();
        popoverOf = of;
        popover = new KitPopover(theme, w, h).title(title).attach(FoxKit.POPOVERS, screen);
        return popover;
    }

    private void openRest() {
        MagnetFilter now = host.filters().rest();
        boolean sided = host.magnetar() && now.action() == Action.TAKE, off = now.action() == Action.AE2 && offline() != null;
        var pop = popover(REST, text("rest.title"), POPOVER, 30).content((g, t, font, px, py, w, h, mx, my) -> {
            if (!sided)
                words(g, font, off ? offline() : text(own("rest." + name(now.action()))), px + 1, px + w, py + 21, off ? t.accentGold : t.text);
        });

        verbs(0, 0, POPOVER, List.of(Action.TAKE, Action.AE2, Action.LEAVE), now::action, this::why, next -> {
            changeRest(m -> m.act(next));
            openRest();
        }).forEach(b -> pop.add(b, b.getX(), b.getY()));
        if (sided)
            pop.add(destination(0, 0, POPOVER, () -> host.filters().rest(), () -> {
                shut();
                host.pickPlace(rest, text("rest.title"), () -> host.filters().rest().to(), true, false, to -> {
                    changeRest(m -> m.to(to));
                    // Back to where it was picked from.
                    openRest();
                });
            }), 0, 19);
        if (now.still())
            pop.add(tick(0, 0, POPOVER, "still", true, on -> changeRest(m -> m.still(on))), 0, 37);
        pop.open(rest, KitPopover.Side.BELOW, screen.width, screen.height);
    }

    private void openFull() {
        var pop = popover(FULL, text(own("full.title")), POPOVER, 0);
        Full now = host.filters().full();

        verbs(0, 0, POPOVER, List.of(Action.LEAVE, Action.AE2, Action.VOID), () -> Action.valueOf(now.name()),
                like -> text(own("full." + name(like)) + ".tip"), next -> {
                    host.save(host.filters().withFull(Full.valueOf(next.name())));
                    full.refresh();
                    openFull();
                }).forEach(b -> pop.add(b, b.getX(), b.getY()));
        pop.add(tick(0, 0, POPOVER, host.magnetar() ? "chest" : "follow", host.leftovers(), host::leftovers), 0, 20);
        if (now == Full.VOID)
            pop.add(protect(0, 0, POPOVER), 0, 36);
        pop.open(full, KitPopover.Side.BELOW, screen.width, screen.height);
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
        int shown = Math.min(MENU_TAGS, tags.size()), bar = tags.size() > shown ? KitScrollbar.SMALL_W + 1 : 0;
        List<Component> lines = new ArrayList<>(List.of(title));
        tags.forEach(t -> lines.add(text("all_of", "#" + t).append(bar > 0 ? "  " : "")));
        mods.forEach(m -> lines.add(text("all_of", "@" + m)));
        int w = menuWidth(index, lines);
        var pop = popover(index, title, w, 0);
        int z = 0;

        if (!rule.item().isEmpty()) {
            pop.add(choice(w, text("by.item"), text("by.item.tip"), rule.by() == Rule.By.ITEM, () -> turn(index, rule.matching(Rule.By.ITEM, ""))), 0, z);
            z += LINE;
        }
        if (rule.by() == Rule.By.ANY) {
            pop.add(choice(w, text("any_item"), text("by.any.tip"), true, () -> {
            }), 0, z);
            z += LINE;
        }

        int[] first = {Math.clamp(tags.indexOf(rule.value()) - shown + 1, 0, tags.size() - shown)};
        List<TextButton> rows = new ArrayList<>();
        KitScrollbar slider = bar == 0 ? null : new KitScrollbar(theme, 0, 0, shown * LINE - 1, true, v -> {
            first[0] = v;
            rows.forEach(TextButton::refresh);
        });
        for (int i = 0; i < shown; i++) {
            int at = i;
            Supplier<String> tag = () -> tags.get(first[0] + at);
            rows.add(pop.add(new TextButton(theme, 0, 0, w - bar, () -> text("all_of", "#" + tag.get()), () -> {
                shut();
                turn(index, rule.matching(Rule.By.TAG, tag.get()));
            }) {
                @Override
                public boolean mouseScrolled(double mx, double my, double sx, double sy) {
                    return slider != null && slider.scroll(sy);
                }
            }.left().mayCut().litWhile(() -> rule.by() == Rule.By.TAG && rule.value().equals(tag.get()))
                    .tip(() -> Component.literal("#" + tag.get()).append("\n").append(text("by.tag.tip").withStyle(ChatFormatting.GRAY))), 0, z));
            z += LINE;
        }
        if (slider != null) {
            slider.setRange(0, tags.size() - shown, 1);
            slider.setValue(first[0]);
            pop.add(slider, w - KitScrollbar.SMALL_W, z - shown * LINE);
        }

        for (String mod : mods) {
            pop.add(choice(w, text("all_of", "@" + mod), Component.literal("@" + mod).append("\n").append(text("by.mod.tip").withStyle(ChatFormatting.GRAY)),
                    rule.by() == Rule.By.MOD && rule.value().equals(mod), () -> turn(index, rule.matching(Rule.By.MOD, mod))), 0, z);
            z += LINE;
        }

        z += 3;
        pop.add(button(0, 0, w, text("conditions"), () -> openConditions(index)).left().more().litWhile(() -> narrowed(rule)).tip(() -> {
            List<Component> set = new ArrayList<>();
            conditions(rule, set);
            var tip = text("conditions.tip");
            set.forEach(c -> tip.append("\n").append(Component.empty().append(c).withStyle(ChatFormatting.AQUA)));
            return tip;
        }), 0, z);
        pop.add(choice(w, text("remove"), text("remove.tip"), false, () -> take(index)), 0, z + LINE);
        openAt(index, pop);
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

        var name = new KitEditBox(theme, Minecraft.getInstance().font, 0, 0, MENU, 16, text("name")).setPlaceholder(text("name"));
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

    private static boolean narrowed(Rule rule) {
        return !rule.name().isEmpty() || rule.enchanted() != Rule.Tri.EITHER || rule.durability() != 0 || rule.data().isPresent()
                || rule.also().isPresent();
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
    private MutableComponent does(MagnetFilter f, boolean rest) {
        boolean star = host.magnetar();
        MutableComponent line = switch (f.action()) {
            case TAKE -> star ? text("does.store", host.place(f.to())) : text("does.take");
            case AE2 -> text(host.ae() == 3 || host.ae() == 0 ? "does.ae2" : star ? "does.ae2.star.off" : "does.ae2.me.off");
            case VOID -> text(f.amount() > 0 ? "does.void.rest" : "does.void");
            case LEAVE -> text(star ? "does.leave.star" : "does.leave.me");
        };
        if (!rest && f.amount() > 0)
            line.append(", ").append(text(f.action() == Action.TAKE || star && f.action() == Action.AE2 ? "does.stop" : "does.keep", f.amount()));
        if (f.limit() > 0)
            line.append(", ").append(text("does.stop", f.limit()));
        return line;
    }

    // ---- drawing ----

    private int slotX(int index) {
        return x + index % 9 * 18;
    }

    /** Where an inventory index is drawn: main rows first, the hotbar last and set apart, as in any inventory. */
    private int slotY(int index) {
        return y + INVENTORY + (index < 9 ? HOTBAR : (index - 9) / 9 * 18);
    }

    private int cellX(int entry) {
        return x + entry % COLUMNS * 18;
    }

    private int cellY(int entry) {
        return y + GRID + (entry / COLUMNS - scroll) * 18;
    }

    /** The furthest the grid scrolls. */
    private int lastRow() {
        return Math.max(0, (rules().size() + COLUMNS - 1) / COLUMNS - ROWS);
    }

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /** The number of the filter whose slot is there, also of an empty one; -1 for none. */
    private int filterAt(double mx, double my) {
        if (open || !in(mx, my, x, y + SLOTS, FilterList.SLOTS * 18, 29))
            return -1;

        int index = page * FilterList.SLOTS + (int) (mx - x) / 18;
        return index < Math.max(list().size(), FilterList.SLOTS) ? index : -1;
    }

    private int invSlotAt(double mx, double my) {
        for (int i = 0; open && i < 36; i++)
            if (in(mx, my, slotX(i), slotY(i), 18, 18))
                return i;

        return -1;
    }

    private boolean inGrid(double mx, double my) {
        return open && in(mx, my, x, y + GRID, WIDTH, ROWS * 18);
    }

    private int entryAt(double mx, double my) {
        if (!inGrid(mx, my))
            return -1;

        int index = ((int) (my - y - GRID) / 18 + scroll) * COLUMNS + (int) (mx - x) / 18;
        return index < rules().size() ? index : -1;
    }

    void drawSlots(GuiGraphics g) {
        GuiKitTheme t = theme.get();

        if (!open) {
            for (int i = 0; i < FilterList.SLOTS; i++)
                KitSprites.drawSlot(g, t, x + i * 18, y + SLOTS);
            return;
        }

        for (int i = 0; i < 36; i++)
            KitSprites.drawSlot(g, t, slotX(i), slotY(i));
        for (int i = 0; i < ROWS * COLUMNS; i++)
            KitSprites.drawSlot(g, t, x + i % COLUMNS * 18, y + GRID + i / COLUMNS * 18);
    }

    void render(GuiGraphics g, Font font, int mouseX, int mouseY) {
        this.mouseX = mouseX;
        this.mouseY = mouseY;

        List<Component> lines = new ArrayList<>();
        if (open)
            renderSlot(g, font, lines);
        else
            renderRow(g, font, lines);

        if ((dragged >= 0 || taken >= 0) && Math.hypot(mouseX - fromX, mouseY - fromY) > 4 && mouseX >= 0) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 300);
            if (dragged >= 0 && dragged < list().size())
                picture(g, font, list().get(dragged), mouseX - 8, mouseY - 8);
            else if (taken >= 0)
                g.renderItem(Minecraft.getInstance().player.getInventory().getItem(taken), mouseX - 8, mouseY - 8);
            g.pose().popPose();
        } else if (!lines.isEmpty()) {
            g.renderComponentTooltip(font, lines, mouseX, mouseY);
        }
    }

    /** Text that should fit; what does not is reported to client/dev/MagnetCheck. */
    private void words(GuiGraphics g, Font font, Component line, int from, int to, int at, int color) {
        if (font.width(line) > to - from)
            cut.add(line.getString());
        GuiKitTheme.drawClippedText(g, font, line, from, to, at, color, false);
    }

    private void describe(MagnetFilter f, List<Component> lines) {
        for (Rule rule : f.rules().stream().limit(6).toList()) {
            lines.add(title(rule));
            List<Component> narrow = new ArrayList<>();
            conditions(rule, narrow);
            narrow.forEach(c -> lines.add(Component.literal("  ").append(c).withStyle(ChatFormatting.AQUA)));
        }
        if (f.rules().size() > 6)
            lines.add(text("and_more", f.rules().size() - 6));
        lines.add(does(f, false).withStyle(s -> s.withColor(color(f.action()) & 0xFFFFFF)));
        if (f.still())
            lines.add(text("still").withStyle(ChatFormatting.GRAY));
        if (f.paused())
            lines.add(text("paused").withStyle(ChatFormatting.GOLD));
        lines.add(text("slot_help").withStyle(ChatFormatting.DARK_GRAY));
    }

    private void renderRow(GuiGraphics g, Font font, List<Component> lines) {
        GuiKitTheme t = theme.get();
        List<MagnetFilter> all = list();
        int over = filterAt(mouseX, mouseY);

        for (int i = 0; i < FilterList.SLOTS; i++) {
            int index = page * FilterList.SLOTS + i, sx = x + i * 18 + 1, sy = y + SLOTS + 1;
            MagnetFilter f = index < all.size() ? all.get(index) : null;

            if (index == over)
                g.fill(sx, sy, sx + 16, sy + 16, 0x50FFFFFF);
            if (!empty(f)) {
                picture(g, font, f, sx, sy);
                glyph(g, font, sx - 1, y + SLOTS + 19, 17, f.paused() ? Action.LEAVE : f.action(), f.to(), f.paused());
            } else if (index < FilterList.SLOTS) {
                g.fill(sx + 5, sy + 7, sx + 11, sy + 9, 0x70FFFFFF);
                g.fill(sx + 7, sy + 5, sx + 9, sy + 11, 0x70FFFFFF);
            }
        }

        MagnetFilter other = host.filters().rest();
        glyph(g, font, x + REST_X, y + SLOTS + 19, WORD_W, other.action(), other.to(), false);
        glyph(g, font, x + FULL_X, y + SLOTS + 19, WORD_W, Action.valueOf(host.filters().full().name()), Dest.MOUNTED, false);

        words(g, font, text("front.1"), x + 1, x + WIDTH, y + 59, t.muted);
        words(g, font, text("front.2"), x + 1, x + WIDTH, y + 70, t.muted);

        if (over >= 0 && over < all.size() && !empty(all.get(over))) {
            describe(all.get(over), lines);
        } else if (over >= 0) {
            lines.add(text("empty"));
            lines.add(text("empty.tip").withStyle(ChatFormatting.GRAY));
        }
    }

    private void renderSlot(GuiGraphics g, Font font, List<Component> lines) {
        GuiKitTheme t = theme.get();
        MagnetFilter f = filter();
        if (f == null)
            return;

        boolean star = host.magnetar();
        if (f.action() == Action.LEAVE)
            words(g, font, text(own("leave.note")), x + 1, x + WIDTH, y + AMOUNT + 4, t.muted);
        else if (!star || f.action() != Action.TAKE)
            words(g, font, text(f.action() == Action.TAKE || star && f.action() == Action.AE2 ? "stop" : star ? "keep.in" : "keep"), x + 1,
                    x + WIDTH - 80, y + AMOUNT + 4, t.text);

        renderNote(g, font, t, f);
        renderGrid(g, font, t, f, lines);

        // Lit: the filter covers it.
        var items = Minecraft.getInstance().player.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack stack = items.getItem(i);
            int sx = slotX(i) + 1, sy = slotY(i) + 1;
            if (!stack.isEmpty() && f.matches(stack)) {
                g.fill(sx - 1, sy - 1, sx + 17, sy + 17, t.btnSelectedBg | 0xFF000000);
                g.fill(sx, sy, sx + 16, sy + 16, t.dark ? 0xFF3B5468 : 0xFF7FA6C4);
            }
            g.renderItem(stack, sx, sy);
            g.renderItemDecorations(font, stack, sx, sy);
        }

        int slot = invSlotAt(mouseX, mouseY);
        if (slot >= 0) {
            AbstractContainerScreen.renderSlotHighlight(g, slotX(slot) + 1, slotY(slot) + 1, 0);
            ItemStack stack = items.getItem(slot);
            if (!stack.isEmpty()) {
                lines.add(stack.getHoverName());
                lines.add(text(entryOf(f, stack) >= 0 ? "inventory.out" : "inventory.in").withStyle(ChatFormatting.GRAY));
            }
        }
    }

    /** The line over the grid, where some filters have a tick box: what was refused, what is wrong, or what to do. */
    private void renderNote(GuiGraphics g, Font font, GuiKitTheme t, MagnetFilter f) {
        int at = y + NOTE + 3;

        if (news() != null) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 250);
            g.fill(x, y + NOTE, x + WIDTH, y + NOTE + 14, t.panelBg | 0xFF000000);
            words(g, font, news(), x + 1, x + WIDTH, at, t.error);
            g.pose().popPose();
            return;
        }

        if (f.still() || f.action() == Action.VOID)
            return;

        if (f.action() == Action.AE2 && offline() != null)
            words(g, font, offline(), x + 1, x + WIDTH, at, t.accentGold);
        else if (lastRow() > 0)
            words(g, font, text("shown", scroll * COLUMNS + 1, Math.min(f.rules().size(), (scroll + ROWS) * COLUMNS), f.rules().size()), x + 1,
                    x + WIDTH, at, t.muted);
        else
            words(g, font, text(empty(f) ? "hint.empty" : "hint"), x + 1, x + WIDTH, at, t.muted);
    }

    private void renderGrid(GuiGraphics g, Font font, GuiKitTheme t, MagnetFilter f, List<Component> lines) {
        if (sliding && mouseY >= 0)
            scroll = Math.clamp(Math.round((mouseY - y - GRID - thumb() / 2.0) / (ROWS * 18 - thumb()) * lastRow()), 0, lastRow());

        int over = entryAt(mouseX, mouseY);
        for (int i = scroll * COLUMNS; i < Math.min(f.rules().size(), (scroll + ROWS) * COLUMNS); i++) {
            int sx = cellX(i) + 1, sy = cellY(i) + 1;
            if (shows(i))
                g.fill(sx - 1, sy - 1, sx + 17, sy + 17, t.btnSelectedBg | 0xFF000000);
            g.renderItem(icon(f.rules().get(i)), sx, sy);
            mark(g, font, f.rules().get(i), sx, sy);
        }

        if (lastRow() > 0) {
            // In the margin, as the nine columns take the whole width; the wheel does the same.
            int bx = x + WIDTH + 1, by = y + GRID, tall = ROWS * 18;
            int from = by + Math.round((tall - thumb()) * (float) scroll / lastRow());
            g.fill(bx, by, bx + 3, by + tall, t.scrollTrack | 0xFF000000);
            g.fill(bx, from, bx + 3, from + thumb(), sliding || onBar(mouseX, mouseY) ? t.btnHoverText | 0xFF000000 : t.accentBlue);
        }

        if (over < 0)
            return;

        AbstractContainerScreen.renderSlotHighlight(g, cellX(over) + 1, cellY(over) + 1, 0);
        lines.add(title(f.rules().get(over)));
        conditions(f.rules().get(over), lines);
        lines.add(text("entry_help").withStyle(ChatFormatting.DARK_GRAY));
    }

    private int thumb() {
        return Math.max(10, ROWS * 18 * ROWS / (lastRow() + ROWS));
    }

    private boolean onBar(double mx, double my) {
        return open && lastRow() > 0 && in(mx, my, x + WIDTH, y + GRID, 6, ROWS * 18);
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

    private void mark(GuiGraphics g, Font font, Rule rule, int sx, int sy) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        String sign = rule.by() == Rule.By.TAG ? "#" : rule.by() == Rule.By.MOD ? "@" : rule.by() == Rule.By.ANY ? "*" : "";
        g.drawString(font, sign, sx, sy, 0xFFFFD54A, true);
        if (narrowed(rule))
            g.fill(sx + 12, sy, sx + 16, sy + 4, 0xFF40E0FF);
        g.pose().popPose();
    }

    /** What happens, as a coloured sign: an arrow or a side's letter, ME (amber while it cannot be reached), a cross, a dash. */
    private void glyph(GuiGraphics g, Font font, int gx, int gy, int w, Action action, Dest to, boolean paused) {
        boolean star = host.magnetar();
        boolean auto = star && action == Action.TAKE && to == Dest.AUTO && host.ae() > 1;
        boolean network = action == Action.AE2 || auto;
        int face = network ? host.ae() == 3 ? BLUE : AMBER : color(action), cx = gx + w / 2;

        g.fill(gx, gy, gx + w, gy + 10, 0xFF0D0D11);
        g.fill(gx + 1, gy, gx + w - 1, gy + 9, face);

        if (paused) {
            g.fill(cx - 2, gy + 1, cx, gy + 8, INK);
            g.fill(cx + 1, gy + 1, cx + 3, gy + 8, INK);
        } else if (network) {
            g.drawString(font, "ME", cx - 5, gy + 1, INK, false);
        } else if (action == Action.VOID) {
            for (int i = 0; i < 5; i++) {
                g.fill(cx - 3 + i, gy + 2 + i, cx - 1 + i, gy + 3 + i, INK);
                g.fill(cx + 1 - i, gy + 2 + i, cx + 3 - i, gy + 3 + i, INK);
            }
        } else if (action == Action.LEAVE) {
            g.fill(cx - 3, gy + 4, cx + 3, gy + 6, INK);
        } else if (star) {
            String letter = host.letter(to);
            g.drawString(font, letter, cx - font.width(letter) / 2, gy + 1, INK, false);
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

    /** Puts an item of the inventory into the open filter, or takes it out again. */
    public void clickInventory(int slot) {
        ItemStack stack = Minecraft.getInstance().player.getInventory().getItem(slot);
        if (stack.isEmpty())
            return;

        commit();
        int there = entryOf(filter(), stack);
        if (there >= 0)
            take(there);
        else
            addItem(stack);
    }

    private void addItem(ItemStack stack) {
        add(Rule.of(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()));
    }

    boolean clicked(double mx, double my, int button) {
        commit();
        int index = filterAt(mx, my), slot = invSlotAt(mx, my), part = entryAt(mx, my);
        fromX = mx;
        fromY = my;

        if (button > 1)
            return false;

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

        if (button == 0 && !Minecraft.getInstance().player.getInventory().getItem(slot).isEmpty())
            taken = slot;
        return true;
    }

    /** Lets go: a filter where it was opens, on another slot it takes that place; an item where it was, or on the grid, goes in. */
    boolean released(double mx, double my) {
        int filter = dragged, slot = taken, over = filterAt(mx, my);
        boolean slid = sliding;
        dragged = taken = -1;
        sliding = false;

        if (filter >= 0) {
            if (over == filter)
                open(filter);
            else if (over >= 0 && filter < list().size())
                move(filter, over);
            return true;
        }

        if (slot < 0)
            return slid;

        if (inGrid(mx, my))
            dropAt(Minecraft.getInstance().player.getInventory().getItem(slot), mx, my);
        else if (invSlotAt(mx, my) == slot)
            clickInventory(slot);
        return true;
    }

    boolean scrolled(double mx, double my, double by) {
        if (by == 0 || lastRow() == 0 || !inGrid(mx, my) && !onBar(mx, my))
            return false;

        scroll = Math.clamp(scroll - (int) Math.signum(by), 0, lastRow());
        return true;
    }

    /** x, y, width, height of where an item dragged out of JEI or EMI may be let go: the grid, or the row of slots. */
    public int[] dropArea() {
        return open ? new int[] {x, y + GRID, WIDTH, ROWS * 18} : new int[] {x, y + SLOTS, FilterList.SLOTS * 18, 18};
    }

    /** An item let go over the grid goes into the open filter, over a slot into that one. */
    public void drop(ItemStack stack) {
        var minecraft = Minecraft.getInstance();
        double mx = minecraft.mouseHandler.xpos() * screen.width / minecraft.getWindow().getScreenWidth();
        double my = minecraft.mouseHandler.ypos() * screen.height / minecraft.getWindow().getScreenHeight();
        dropAt(stack, mx, my);
    }

    void dropAt(ItemStack stack, double mx, double my) {
        if (stack.isEmpty())
            return;

        commit();
        if (!open) {
            int over = filterAt(mx, my);
            if (over < 0)
                return;
            picked = Math.min(over, list().size());
        }

        if (entryOf(filter(), stack) < 0)
            addItem(stack);
        else
            say(text("refused.listed"));
    }

    boolean keyPressed(int keyCode) {
        if (typed != null && screen.getFocused() == typed && (keyCode == 257 || keyCode == 335)) {
            addTyped();
            return true;
        }

        // Escape leads back to the row first.
        if (open && keyCode == 256 && !(screen.getFocused() instanceof Stepper s && s.typing())) {
            back();
            return true;
        }

        return false;
    }

    // ---- hooks for client/dev/MagnetCheck ----

    public double[] devSlot(int index) {
        return new double[] {slotX(index) + 9, slotY(index) + 9};
    }

    public double[] devFilter(int index) {
        return new double[] {x + index % FilterList.SLOTS * 18 + 9, y + SLOTS + 9};
    }

    public double[] devEntry(int index) {
        return new double[] {cellX(index) + 9, cellY(index) + 9};
    }

    /** The filter slots, or the grid and the inventory, each as x, y, width, height. */
    public List<int[]> devAreas() {
        return !open ? List.of(new int[] {x, y + SLOTS, FilterList.SLOTS * 18, 29})
                : List.of(new int[] {x, y + GRID, WIDTH, ROWS * 18}, new int[] {x, y + INVENTORY, WIDTH, 54},
                        new int[] {x, y + INVENTORY + HOTBAR, WIDTH, 18});
    }

    Set<String> devCut() {
        return cut;
    }

    /** Opens the page of a filter by number, the row with -1. */
    public void devOpen(int index) {
        close();
        if (index >= 0)
            open(index);
        else
            rebuild.run();
    }

    /** The number of the open filter, -1 for the row. */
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

    /** Digits typed and not taken yet. */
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
