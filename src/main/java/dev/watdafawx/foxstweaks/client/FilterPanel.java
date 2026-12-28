package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.ServerConfig;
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
 * The main page of the magnet and the Magnetar: one row of filter slots with what each does written under it, the settings
 * of the slot that is picked, and the player's inventory, whose items go into that slot with a click. The inventory never
 * moves and nothing in it does either: a click only puts the item's name on the filter.
 *
 * <p>{@link #place} adds the widgets, {@link #drawSlots} what is behind them and {@link #render} what is in front.
 */
public final class FilterPanel {
    public static final int WIDTH = 162;
    /** The whole window's height with this page on it, and where the parts start in it. */
    static final int HEIGHT = 214;
    private static final int SLOTS = 23, DETAIL = 55, DETAIL_H = 73, PAGE_H = DETAIL + DETAIL_H - SLOTS, INVENTORY = 132, HOTBAR = 57;
    private static final int REST_X = 110, FULL_X = 137, WORD_W = 25;
    /** Picked instead of a filter's number. */
    private static final int REST = -1, FULL = -2;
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
    private int picked, page;
    /** The page about what the picked filter matches, and the entry picked on it. */
    private boolean what;
    private int entry, entryScroll;
    private @Nullable KitEditBox typed;
    private @Nullable Stepper number;
    private @Nullable Component notice;
    private long noticeUntil;
    /** The filter or the inventory slot the mouse button went down on, and where. */
    private int dragged = -1, taken = -1;
    private double fromX, fromY;
    private double mouseX, mouseY;
    /** What stands for a tag or a mod. */
    private final Map<String, List<ItemStack>> members = new HashMap<>();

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

    // ---- the picked filter ----

    private List<MagnetFilter> list() {
        return host.filters().filters();
    }

    private @Nullable MagnetFilter filter() {
        return picked >= 0 && picked < list().size() ? list().get(picked) : null;
    }

    private static boolean empty(@Nullable MagnetFilter filter) {
        return filter == null || filter.rules().isEmpty();
    }

    private void change(UnaryOperator<MagnetFilter> how) {
        commit();
        if (picked == REST)
            host.save(host.filters().withRest(how.apply(host.filters().rest())));
        else if (filter() != null)
            host.save(host.filters().with(picked, how.apply(filter())));
        rebuild.run();
    }

    private void commit() {
        if (number != null)
            number.commit();
    }

    /** Takes a half typed number and drops a filter that was emptied, for when the page is left. */
    void close() {
        commit();
        what = false;
        dragged = taken = -1;
        tidy();
    }

    private void tidy() {
        List<MagnetFilter> kept = list().stream().filter(f -> !f.rules().isEmpty()).toList();
        if (kept.size() == list().size())
            return;

        if (picked > 0)
            picked -= (int) list().stream().limit(picked).filter(f -> f.rules().isEmpty()).count();
        host.save(host.filters().withFilters(kept));
    }

    private void pick(int next) {
        commit();
        what = false;
        entry = entryScroll = 0;
        // Leaving an emptied filter takes it away, and what is behind it moves up.
        MagnetFilter target = next >= 0 && next < list().size() ? list().get(next) : null;
        tidy();
        for (int i = 0; target != null && i < list().size(); i++)
            if (list().get(i) == target)
                next = i;
        // Any empty slot is the first empty one.
        picked = Math.min(next, list().size());
        rebuild.run();
    }

    private void remove() {
        List<MagnetFilter> next = new ArrayList<>(list());
        if (picked >= 0 && picked < next.size())
            next.remove(picked);
        entry = entryScroll = 0;
        what = false;
        host.save(host.filters().withFilters(next));
        rebuild.run();
    }

    private void move(int from, int to) {
        List<MagnetFilter> next = new ArrayList<>(list());
        MagnetFilter moved = next.remove(from);
        int at = Math.min(to, next.size());
        next.add(at, moved);
        picked = at;
        host.save(host.filters().withFilters(next));
        rebuild.run();
    }

    private void pause(int index) {
        MagnetFilter f = list().get(index);
        host.save(host.filters().with(index, f.paused(!f.paused())));
        rebuild.run();
    }

    /** Adds an entry to the picked filter, or to a new one when Rest or Full is picked. */
    private boolean add(Rule rule) {
        if (picked < 0)
            picked = list().size();

        MagnetFilter f = filter();
        if (f == null) {
            if (list().size() >= FilterList.SLOTS) {
                picked = Math.min(picked, list().size() - 1);
                say(text("refused.slots"));
                return false;
            }
            f = MagnetFilter.of(Action.TAKE);
            picked = list().size();
        }

        if (f.rules().size() >= MOST) {
            say(text("refused.full"));
            return false;
        }

        if (!f.rules().isEmpty())
            rule = rule.narrowedLike(f.rules().getFirst());

        for (int i = 0; i < f.rules().size(); i++)
            if (f.rules().get(i).same(rule)) {
                entry = i;
                say(text("refused.listed"));
                return false;
            }

        List<Rule> rules = new ArrayList<>(f.rules());
        rules.add(rule);
        entry = rules.size() - 1;
        host.save(host.filters().with(picked, f.withRules(rules)));
        return true;
    }

    /** Shown in place of the window's title for a moment. */
    private void say(Component why) {
        notice = why;
        noticeUntil = Util.getMillis() + 3000;
    }

    @Nullable
    Component notice() {
        return notice != null && Util.getMillis() < noticeUntil ? notice : null;
    }

    /** The page's own title, or null for the window's. */
    @Nullable
    Component title() {
        return what ? text("what") : null;
    }

    /** Room taken at the start of the title line. */
    int titleInset() {
        return what ? 19 : 0;
    }

    // ---- layout ----

    private <W extends AbstractWidget> W widget(W w) {
        return screen.addRenderableWidget(w);
    }

    private TextButton button(int bx, int by, int w, Component label, Runnable press) {
        return widget(new TextButton(theme, bx, by, w, label, press));
    }

    private KitCheckbox tick(int by, String key, boolean on, Consumer<Boolean> set) {
        var box = widget(new KitCheckbox(theme, x + 4, by, text(key), on, value -> {
            commit();
            set.accept(value);
        }));
        box.setWidth(Math.min(box.getWidth(), WIDTH - 8));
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

        if (picked > list().size() || picked == list().size() && picked >= FilterList.SLOTS)
            picked = list().size() - 1;
        int pages = pages();
        page = picked >= 0 ? picked / FilterList.SLOTS : Math.min(page, pages - 1);

        if (what && picked >= 0) {
            placeWhat();
            return;
        }

        what = false;
        // Only for settings from before 1.177.0 that made more than fit.
        if (pages > 1) {
            var back = widget(new KitIconButton(theme, x + WIDTH - 69, y + 4, 15, KitSprites.Icon.ARROW_LEFT, text("page.back"), b -> turn(-1)));
            var on = widget(new KitIconButton(theme, x + WIDTH - 53, y + 4, 15, KitSprites.Icon.ARROW_RIGHT, text("page.on"), b -> turn(1)));
            back.active = page > 0;
            on.active = page < pages - 1;
        }

        button(x + REST_X, y + SLOTS, WORD_W, text("rest"), () -> pick(REST)).tall(18).tight().litWhile(() -> picked == REST)
                .tip(() -> text("rest.tip").append("\n").append(does(host.filters().rest(), true).withStyle(ChatFormatting.GRAY)));
        button(x + FULL_X, y + SLOTS, WORD_W, text("full"), () -> pick(FULL)).tall(18).tight().litWhile(() -> picked == FULL)
                .tip(() -> text("full.tip").append("\n").append(text(own("full." + name(host.filters().full()))).withStyle(ChatFormatting.GRAY)));

        int z = y + DETAIL + 4;
        if (picked == REST)
            placeRest(z);
        else if (picked == FULL)
            placeFull(z);
        else
            placeFilter(z);
    }

    int pages() {
        return Math.max(1, (list().size() + FilterList.SLOTS - 1) / FilterList.SLOTS);
    }

    private void turn(int by) {
        pick((page + by) * FilterList.SLOTS);
    }

    private static String name(Enum<?> e) {
        return e.name().toLowerCase(Locale.ROOT);
    }

    private void placeFilter(int z) {
        MagnetFilter f = filter();
        int a = x + 4, w = WIDTH - 8;
        boolean fresh = empty(f);

        // An empty slot has no trash can: the name takes its place.
        button(a, z, fresh ? w : w - 36, fresh ? text("empty") : title(f), () -> {
            commit();
            what = true;
            rebuild.run();
        }).left().more().mayCut().tip(() -> text("what.tip"));

        if (fresh)
            return;

        widget(new ItemButton(theme, a + w - 34, z, 16, f.paused() ? FilterPanel::play : FilterPanel::bars,
                text(f.paused() ? "resume" : "pause"), () -> pause(picked))).explain(() -> text("pause.tip")).setHeight(16);
        widget(new ItemButton(theme, a + w - 16, z, 16, ItemButton.mono("trash"), text("remove"), this::remove))
                .explain(() -> text("remove.tip")).setHeight(16);

        verbs(z + 18, List.of(Action.values()), f.action(), next -> change(m -> m.act(next)));
        placeAmount(z + 36, f);

        if (f.still())
            tick(z + 53, "still", true, on -> change(m -> m.still(on)));
        else if (f.action() == Action.VOID)
            protect(z + 53);
    }

    private static void bars(GuiGraphics g, int x, int y, int color) {
        g.fill(x + 3, y + 1, x + 5, y + 9, color);
        g.fill(x + 7, y + 1, x + 9, y + 9, color);
    }

    private static void play(GuiGraphics g, int x, int y, int color) {
        for (int i = 0; i < 5; i++)
            g.fill(x + 4 + i, y + 1 + i, x + 5 + i, y + 10 - i, color);
    }

    private void verbs(int by, List<Action> all, Action now, Consumer<Action> set) {
        int w = WIDTH - 8, each = w / all.size();

        for (int i = 0; i < all.size(); i++) {
            Action action = all.get(i);
            boolean last = i == all.size() - 1;
            var b = button(x + 4 + i * each, by, last ? w - i * each : each - 1, text(verb(action)), () -> set.accept(action))
                    .litWhile(() -> action == now).line(color(action)).tip(() -> why(action));
            b.active = usable(action);
        }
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
        int a = x + 4, w = WIDTH - 8;
        boolean star = host.magnetar();

        if (f.action() == Action.LEAVE)
            return;

        boolean sided = star && f.action() != Action.AE2;
        int wide = !sided ? 78 : f.action() == Action.VOID ? 60 : 66;
        if (sided) {
            int from = f.action() == Action.VOID ? 38 : 0;
            place(a + from, z, w - wide - 2 - from, f, false, f.action() == Action.VOID && host.ae() > 0);
        }

        String key = star && f.action() == Action.VOID ? "keep.star" : f.action() == Action.TAKE || star ? "stop" + (star ? ".star" : ".me")
                : f.action() == Action.AE2 ? "keep.ae2" : "keep.me";
        int index = picked;
        number = widget(new Stepper(theme, a + w - wide, z, wide, 0, MagnetFilter.MAX_AMOUNT,
                () -> index < list().size() ? list().get(index).amount() : 0, value -> {
                    // A number left half typed is taken late: by then this filter may be gone.
                    if (index < list().size() && list().get(index).action() == f.action())
                        host.save(host.filters().with(index, list().get(index).counted(value)));
                }).shift(() -> 64).none(text(key.startsWith("stop") ? "stop.none" : "keep.none")));
        number.setTooltip(Tooltip.create(text(key + ".tip").append("\n").append(text("number.tip").withStyle(ChatFormatting.GRAY))));
    }

    /** The button that shows where a Magnetar puts it. */
    private void place(int bx, int by, int w, MagnetFilter f, boolean auto, boolean network) {
        var self = new TextButton[1];
        self[0] = widget(new TextButton(theme, bx, by, w, () -> w < 90 ? host.shortPlace(current(f).to()) : host.place(current(f).to()),
                () -> host.pickPlace(self[0],
                auto ? text("rest.title") : title(f), () -> current(f).to(), auto, network, to -> change(m -> m.to(to)))))
                .icon(() -> host.picture(current(f).to())).mayCut()
                .tip(() -> {
                    var tip = Component.empty().append(host.place(current(f).to())).append("\n").append(text("place.tip").withStyle(ChatFormatting.GRAY));
                    for (Dest next : current(f).spill())
                        tip.append("\n").append(text("spill", host.place(next)).withStyle(ChatFormatting.GRAY));
                    return tip;
                });
    }

    /** The filter as it is now; the given one if it is gone. */
    private MagnetFilter current(MagnetFilter f) {
        return picked == REST ? host.filters().rest() : filter() != null ? filter() : f;
    }

    private void protect(int z) {
        tick(z, "protect", host.filters().protect(), on -> host.save(host.filters().withProtect(on)));
    }

    private void placeRest(int z) {
        MagnetFilter rest = host.filters().rest();
        verbs(z + 18, List.of(Action.TAKE, Action.AE2, Action.LEAVE), rest.action(), next -> change(m -> m.act(next)));

        if (host.magnetar() && rest.action() == Action.TAKE)
            place(x + 4, z + 36, WIDTH - 8, rest, true, false);
        if (rest.still())
            tick(z + 53, "still", true, on -> change(m -> m.still(on)));
    }

    private void placeFull(int z) {
        int w = WIDTH - 8, each = w / 3;
        Full[] all = {Full.LEAVE, Full.AE2, Full.VOID};

        for (int i = 0; i < 3; i++) {
            Full full = all[i];
            Action like = full == Full.AE2 ? Action.AE2 : full == Full.VOID ? Action.VOID : Action.LEAVE;
            var b = button(x + 4 + i * each, z + 18, i == 2 ? w - 2 * each : each - 1, text("do." + name(like)), () -> {
                host.save(host.filters().withFull(full));
                rebuild.run();
            }).litWhile(() -> host.filters().full() == full).line(color(like))
                    .tip(() -> usable(like) ? text(own("full." + name(full)) + ".tip") : why(like));
            b.active = usable(like);
        }

        tick(z + 37, host.magnetar() ? "chest" : "follow", host.leftovers(), host::leftovers);
        if (host.filters().full() == Full.VOID)
            protect(z + 52);
    }

    // ---- what it matches ----

    private void placeWhat() {
        MagnetFilter f = filter();
        List<Rule> rules = f == null ? List.of() : f.rules();
        entry = Math.clamp(entry, 0, Math.max(0, rules.size() - 1));
        Rule rule = rules.isEmpty() ? null : rules.get(entry);
        int a = x + 4, w = WIDTH - 8, z = y + SLOTS + 4;

        widget(new KitIconButton(theme, x, y + 4, 15, KitSprites.Icon.ARROW_LEFT, text("done"), b -> {
            commit();
            what = false;
            rebuild.run();
        }));

        String item = rule == null ? "" : rule.item();
        List<String> tags = item(item).getTags().map(t -> t.location().toString()).sorted().toList();
        String mod = item.isEmpty() ? "" : ResourceLocation.parse(item).getNamespace();
        kind(0, z, Rule.By.ITEM, rule, !item.isEmpty(), () -> turn(rule.matching(Rule.By.ITEM, "")));
        kind(1, z, Rule.By.TAG, rule, !tags.isEmpty(), () -> {
            int step = Screen.hasShiftDown() ? tags.size() - 1 : 1;
            int at = rule.by() == Rule.By.TAG ? tags.indexOf(rule.value()) : -step;
            turn(rule.matching(Rule.By.TAG, tags.get(Math.floorMod(at + step, tags.size()))));
        }).tip(() -> {
            var tip = text(tags.isEmpty() ? "by.tag.none.tip" : "by.tag.tip");
            for (String t : tags)
                tip.append(Component.literal("\n#" + t).withStyle(rule.by() == Rule.By.TAG && t.equals(rule.value()) ? ChatFormatting.AQUA
                        : ChatFormatting.GRAY));
            return tip;
        });
        kind(2, z, Rule.By.MOD, rule, !mod.isEmpty(), () -> turn(rule.matching(Rule.By.MOD, mod)));
        // An empty slot can be made to match everything at once.
        kind(3, z, Rule.By.ANY, rule, true, () -> {
            if (rule != null)
                turn(rule.matching(Rule.By.ANY, ""));
            else if (add(Rule.parse("*")))
                rebuild.run();
        });

        if (rules.size() > ENTRIES) {
            int last = rules.size() - ENTRIES + 1;
            entryScroll = Math.clamp(entryScroll, 0, last);
            widget(new KitIconButton(theme, a + w - 15, z + 19, 15, KitSprites.Icon.ARROW_RIGHT, text("entries.more"), b -> {
                entryScroll = entryScroll >= last ? 0 : Math.min(last, entryScroll + ENTRIES - 1);
            }));
        } else {
            entryScroll = 0;
        }

        typed = new KitEditBox(theme, Minecraft.getInstance().font, a, z + 39, w - 18, 16, text("add_hint")).setPlaceholder(text("add_hint"));
        typed.setMaxLength(128);
        typed.setTooltip(Tooltip.create(text("add_hint.tip")));
        widget(typed);
        button(a + w - 16, z + 39, 16, Component.literal("+"), this::addTyped).tip(() -> text("add.tip"));

        if (rule == null)
            return;

        // These narrow every entry of the filter.
        int half = w / 2 - 1;
        var name = new KitEditBox(theme, Minecraft.getInstance().font, a, z + 57, half, 16, text("name")).setPlaceholder(text("name"));
        name.setMaxLength(64);
        name.setValue(rule.name());
        name.setResponder(value -> all(r -> r.named(value)));
        name.setTooltip(Tooltip.create(text("name.tip")));
        widget(name);

        button(a + half + 2, z + 57, w - half - 2, text("enchanted." + rule.enchanted().ordinal()), () -> {
            all(r -> r.enchanted(Rule.Tri.values()[(rule.enchanted().ordinal() + 1) % 3]));
            rebuild.run();
        }).tip(() -> text("enchanted.tip")).litWhile(() -> rule.enchanted() != Rule.Tri.EITHER);

        Component wear = rule.durability() > 0 ? text("durability.short", rule.durability())
                : text(rule.durability() == Rule.UNUSED ? "durability.unused" : "durability.any");
        button(a, z + 75, half, wear, () -> {
            int at = 0;
            for (int i = 0; i < DURABILITY.length; i++)
                if (DURABILITY[i] == rule.durability())
                    at = i;
            int next = DURABILITY[(at + 1) % DURABILITY.length];
            all(r -> r.worn(next));
            rebuild.run();
        }).tip(() -> text("durability.tip")).litWhile(() -> rule.durability() != 0);

        boolean exact = rules.stream().anyMatch(r -> r.data().isPresent());
        var data = button(a + half + 2, z + 75, w - half - 2, text(exact ? "data.exact" : "data.any"), () -> {
            all(r -> r.exact(exact ? Optional.empty() : r.by() != Rule.By.ITEM || carried(r.item()).isEmpty() ? Optional.empty()
                    : Optional.of(carried(r.item()).getComponentsPatch())));
            rebuild.run();
        }).tip(() -> text("data.tip")).litWhile(() -> exact);
        data.active = exact || rules.stream().anyMatch(r -> r.by() == Rule.By.ITEM && !carried(r.item()).isEmpty());
    }

    /** Entries in sight on that page, one less with the button to more of them. */
    private static final int ENTRIES = 8;

    private TextButton kind(int column, int by, Rule.By kind, @Nullable Rule rule, boolean can, Runnable press) {
        int w = WIDTH - 8, each = w / 4;
        var b = button(x + 4 + column * each, by, column == 3 ? w - 3 * each : each - 1, text("by." + name(kind)), press)
                .litWhile(() -> rule != null && rule.by() == kind).tip(() -> text("by." + name(kind) + ".tip"));
        b.active = can;
        return b;
    }

    /** Swaps the picked entry for another, unless that is in the filter already. */
    private void turn(Rule next) {
        List<Rule> rules = new ArrayList<>(filter().rules());
        for (int i = 0; i < rules.size(); i++)
            if (i != entry && rules.get(i).same(next)) {
                rules.remove(entry);
                entry = i > entry ? i - 1 : i;
                host.save(host.filters().with(picked, filter().withRules(rules)));
                rebuild.run();
                return;
            }

        rules.set(entry, next);
        host.save(host.filters().with(picked, filter().withRules(rules)));
        rebuild.run();
    }

    private void all(UnaryOperator<Rule> how) {
        MagnetFilter f = filter();
        if (f != null)
            host.save(host.filters().with(picked, f.withRules(f.rules().stream().map(how).toList())));
    }

    private void take(int index) {
        List<Rule> rules = new ArrayList<>(filter().rules());
        rules.remove(index);
        entry = Math.min(entry, Math.max(0, rules.size() - 1));
        host.save(host.filters().with(picked, filter().withRules(rules)));
        rebuild.run();
    }

    private void addTyped() {
        if (typed.getValue().isBlank())
            return;

        Rule rule = Rule.parse(typed.getValue());
        if (rule == null)
            say(text("refused.invalid"));
        typed.setInvalid(rule == null);
        if (rule != null && add(rule)) {
            typed.setValue("");
            rebuild.run();
        }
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

    private static Component title(MagnetFilter f) {
        return f.rules().size() < 2 ? title(f.rules().getFirst()) : text("title.more", title(f.rules().getFirst()), f.rules().size() - 1);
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

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /** The number of the filter whose slot is there, also of an empty one; -1 for none. */
    private int filterAt(double mx, double my) {
        if (what || !in(mx, my, x, y + SLOTS, FilterList.SLOTS * 18, 29))
            return -1;

        int index = page * FilterList.SLOTS + (int) (mx - x) / 18;
        return index < Math.max(list().size(), FilterList.SLOTS) ? index : -1;
    }

    private int invSlotAt(double mx, double my) {
        for (int i = 0; i < 36; i++)
            if (in(mx, my, slotX(i), slotY(i), 18, 18))
                return i;

        return -1;
    }

    private int entryAt(double mx, double my) {
        MagnetFilter f = filter();
        if (!what || f == null || f.rules().size() < 2 || !in(mx, my, x + 4, y + SLOTS + 4 + 18, ENTRIES * 18, 18))
            return -1;

        int column = (int) (mx - x - 4) / 18, index = entryScroll + column;
        return index < f.rules().size() && column < shownEntries(f) ? index : -1;
    }

    private static int shownEntries(MagnetFilter f) {
        return f.rules().size() > ENTRIES ? ENTRIES - 1 : ENTRIES;
    }

    void drawSlots(GuiGraphics g) {
        GuiKitTheme t = theme.get();

        for (int i = 0; i < 36; i++)
            KitSprites.drawSlot(g, t, slotX(i), slotY(i));

        if (what) {
            t.drawInsetFrame(g, x + 1, y + SLOTS + 1, WIDTH - 2, PAGE_H - 2, t.panelBg);
            return;
        }

        for (int i = 0; i < FilterList.SLOTS; i++)
            KitSprites.drawSlot(g, t, x + i * 18, y + SLOTS);

        t.drawInsetFrame(g, x + 1, y + DETAIL + 1, WIDTH - 2, DETAIL_H - 2, t.panelBg);
        // A notch points at what the settings below belong to.
        int at = picked == REST ? x + REST_X + WORD_W / 2 : picked == FULL ? x + FULL_X + WORD_W / 2 : x + picked % FilterList.SLOTS * 18 + 9;
        for (int i = 0; i < 3; i++) {
            g.fill(at - i - 1, y + DETAIL - 3 + i, at + i + 1, y + DETAIL - 2 + i, t.insetRim);
            if (i > 0)
                g.fill(at - i, y + DETAIL - 3 + i, at + i, y + DETAIL - 2 + i, t.panelBg | 0xFF000000);
        }
        g.fill(at - 2, y + DETAIL, at + 2, y + DETAIL + 1, t.panelBg | 0xFF000000);
    }

    void render(GuiGraphics g, Font font, int mouseX, int mouseY) {
        this.mouseX = mouseX;
        this.mouseY = mouseY;
        GuiKitTheme t = theme.get();
        MagnetFilter now = filter();

        if (what)
            renderWhat(g, font, now);
        else
            renderRow(g, font);

        // Lit: the picked filter covers it.
        var items = Minecraft.getInstance().player.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack stack = items.getItem(i);
            int sx = slotX(i) + 1, sy = slotY(i) + 1;
            if (!stack.isEmpty() && now != null && now.matches(stack)) {
                g.fill(sx - 1, sy - 1, sx + 17, sy + 17, t.btnSelectedBg | 0xFF000000);
                g.fill(sx, sy, sx + 16, sy + 16, t.dark ? 0xFF3B5468 : 0xFF7FA6C4);
            }
            g.renderItem(stack, sx, sy);
            g.renderItemDecorations(font, stack, sx, sy);
        }

        boolean moving = (dragged >= 0 || taken >= 0) && Math.hypot(mouseX - fromX, mouseY - fromY) > 4 && mouseX >= 0;
        if (moving) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 300);
            if (dragged >= 0 && dragged < list().size())
                picture(g, font, list().get(dragged), mouseX - 8, mouseY - 8);
            else if (taken >= 0)
                g.renderItem(items.getItem(taken), mouseX - 8, mouseY - 8);
            g.pose().popPose();
            return;
        }

        int slot = invSlotAt(mouseX, mouseY), over = filterAt(mouseX, mouseY), part = entryAt(mouseX, mouseY);
        List<Component> lines = new ArrayList<>();

        if (slot >= 0) {
            AbstractContainerScreen.renderSlotHighlight(g, slotX(slot) + 1, slotY(slot) + 1, 0);
            ItemStack stack = items.getItem(slot);
            if (!stack.isEmpty()) {
                lines.add(stack.getHoverName());
                lines.add(text(entryOf(now, stack) >= 0 ? "inventory.out" : empty(now) ? "inventory.new" : "inventory.in")
                        .withStyle(ChatFormatting.GRAY));
            }
        } else if (over >= 0 && over < list().size() && !empty(list().get(over))) {
            describe(list().get(over), lines);
        } else if (over >= 0 && over < FilterList.SLOTS) {
            lines.add(text("empty"));
            lines.add(text("empty.tip").withStyle(ChatFormatting.GRAY));
        } else if (part >= 0) {
            lines.add(title(now.rules().get(part)));
            conditions(now.rules().get(part), lines);
            lines.add(text("entry_help").withStyle(ChatFormatting.DARK_GRAY));
        }

        if (!lines.isEmpty())
            g.renderComponentTooltip(font, lines, mouseX, mouseY);
    }

    private void describe(MagnetFilter f, List<Component> lines) {
        for (Rule rule : f.rules().stream().limit(6).toList())
            lines.add(title(rule));
        if (f.rules().size() > 6)
            lines.add(text("and_more", f.rules().size() - 6));
        List<Component> narrow = new ArrayList<>();
        conditions(f.rules().getFirst(), narrow);
        narrow.forEach(c -> lines.add(Component.empty().append(c).withStyle(ChatFormatting.AQUA)));
        lines.add(does(f, false).withStyle(s -> s.withColor(color(f.action()) & 0xFFFFFF)));
        if (f.still())
            lines.add(text("still").withStyle(ChatFormatting.GRAY));
        if (f.paused())
            lines.add(text("paused").withStyle(ChatFormatting.GOLD));
        lines.add(text("slot_help").withStyle(ChatFormatting.DARK_GRAY));
    }

    private void renderRow(GuiGraphics g, Font font) {
        GuiKitTheme t = theme.get();
        List<MagnetFilter> all = list();

        for (int i = 0; i < FilterList.SLOTS; i++) {
            int index = page * FilterList.SLOTS + i, sx = x + i * 18 + 1, sy = y + SLOTS + 1;
            MagnetFilter f = index < all.size() ? all.get(index) : null;

            if (index == filterAt(mouseX, mouseY))
                g.fill(sx, sy, sx + 16, sy + 16, 0x50FFFFFF);
            if (empty(f)) {
                if (index != picked && index < FilterList.SLOTS) {
                    g.fill(sx + 5, sy + 7, sx + 11, sy + 9, 0x70FFFFFF);
                    g.fill(sx + 7, sy + 5, sx + 9, sy + 11, 0x70FFFFFF);
                }
            } else {
                picture(g, font, f, sx, sy);
                glyph(g, font, sx - 1, y + SLOTS + 19, 17, f.paused() ? Action.LEAVE : f.action(), f.to(), f.paused());
            }
            if (index == picked)
                g.renderOutline(sx - 2, sy - 2, 20, 20, t.dark ? 0xFFFFFFFF : 0xFF1B2B66);
        }

        MagnetFilter rest = host.filters().rest();
        glyph(g, font, x + REST_X, y + SLOTS + 19, WORD_W, rest.action(), rest.to(), false);
        Full full = host.filters().full();
        glyph(g, font, x + FULL_X, y + SLOTS + 19, WORD_W, full == Full.AE2 ? Action.AE2 : full == Full.VOID ? Action.VOID : Action.LEAVE,
                Dest.MOUNTED, false);

        renderDetail(g, font);
    }

    private void line(GuiGraphics g, Font font, Component line, int dy, int color) {
        GuiKitTheme.drawClippedText(g, font, line, x + 5, x + WIDTH - 5, y + DETAIL + 4 + dy, color, false);
    }

    /** The words between the widgets. */
    private void renderDetail(GuiGraphics g, Font font) {
        GuiKitTheme t = theme.get();
        MagnetFilter f = picked == REST ? host.filters().rest() : filter();
        boolean star = host.magnetar(), off = host.ae() == 1 || host.ae() == 2;

        if (picked == FULL) {
            line(g, font, text(own("full.title")), 4, t.text);
            return;
        }

        if (picked == REST) {
            line(g, font, text("rest.title"), 4, t.text);
            if (f.action() == Action.AE2 && off)
                line(g, font, offline(), 40, t.accentGold);
            else if (f.action() != Action.TAKE || !star)
                line(g, font, text(own("rest." + name(f.action()))), 40, t.muted);
            return;
        }

        if (empty(f)) {
            line(g, font, text("empty.1"), 24, t.muted);
            line(g, font, text("empty.2"), 35, t.muted);
            return;
        }

        if (f.action() == Action.LEAVE)
            line(g, font, text(own("leave.note")), 40, t.muted);
        else if (!star || f.action() != Action.TAKE)
            line(g, font, text(f.action() == Action.TAKE || star && f.action() == Action.AE2 ? "stop" : star ? "keep.in" : "keep"), 40, t.text);
        if (f.action() == Action.AE2 && off && !f.still())
            line(g, font, offline(), 56, t.accentGold);
    }

    private Component offline() {
        String state = host.ae() == 1 ? "unlinked." : "offline.";
        return text(state + (!host.magnetar() ? "me" : host.filters().chest() ? "chest" : "wait"));
    }

    private void renderWhat(GuiGraphics g, Font font, @Nullable MagnetFilter f) {
        GuiKitTheme t = theme.get();
        int a = x + 4, by = y + SLOTS + 4 + 18, w = WIDTH - 8;

        if (empty(f)) {
            GuiKitTheme.drawClippedText(g, font, text("empty.1"), a + 1, a + w, by + 5, t.muted, false);
            return;
        }

        if (f.rules().size() == 1) {
            Rule rule = f.rules().getFirst();
            g.renderItem(icon(rule), a + 1, by + 1);
            GuiKitTheme.drawClippedText(g, font, title(rule), a + 21, a + w, by + 5, t.text, false);
            return;
        }

        for (int i = 0; i < shownEntries(f) && entryScroll + i < f.rules().size(); i++) {
            int index = entryScroll + i, sx = a + i * 18 + 1, sy = by + 1;
            Rule rule = f.rules().get(index);
            if (index == entry)
                g.fill(sx - 1, sy - 1, sx + 17, sy + 17, t.btnSelectedBg | 0xFF000000);
            g.renderItem(icon(rule), sx, sy);
            mark(g, font, rule, sx, sy);
        }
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

    /** Puts an item of the inventory into the picked filter, or takes it out again. */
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
        Rule rule = Rule.of(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        MagnetFilter f = filter();
        // A filter that compares data compares this one's as well.
        if (f != null && f.rules().stream().anyMatch(r -> r.data().isPresent()))
            rule = rule.exact(Optional.of(stack.getComponentsPatch()));
        add(rule);
        rebuild.run();
    }

    boolean clicked(double mx, double my, int button) {
        commit();
        int index = filterAt(mx, my), slot = invSlotAt(mx, my), part = entryAt(mx, my);
        fromX = mx;
        fromY = my;

        if (button > 1)
            return false;

        if (index >= 0) {
            boolean filled = index < list().size() && !empty(list().get(index));
            if (button == 1) {
                if (filled)
                    pause(index);
                return true;
            }
            if (index >= FilterList.SLOTS && index >= list().size())
                return true;
            pick(index);
            // Rebuilding forgets what is held.
            dragged = filled ? picked : -1;
            return true;
        }

        if (part >= 0) {
            if (button == 1) {
                take(part);
            } else {
                entry = part;
                rebuild.run();
            }
            return true;
        }

        if (slot < 0)
            return false;

        if (button == 0 && !Minecraft.getInstance().player.getInventory().getItem(slot).isEmpty())
            taken = slot;
        return true;
    }

    /** Lets go: a filter on another slot takes that place; an item where it was, or on a filter, goes into the filter. */
    boolean released(double mx, double my) {
        int filter = dragged, slot = taken, over = filterAt(mx, my);
        dragged = taken = -1;

        if (filter >= 0 && filter < list().size() && over >= 0 && over != filter) {
            move(filter, over);
            return true;
        }

        if (slot < 0)
            return false;

        ItemStack stack = Minecraft.getInstance().player.getInventory().getItem(slot);
        if (over >= 0 && !stack.isEmpty())
            dropAt(stack, mx, my);
        else if (invSlotAt(mx, my) == slot)
            clickInventory(slot);
        return true;
    }

    /** x, y, width, height of where an item dragged out of JEI or EMI may be let go: the row and the settings under it. */
    public int[] dropArea() {
        return new int[] {x, y + SLOTS, WIDTH, PAGE_H};
    }

    /** An item let go over a filter's slot goes into that one, anywhere else into the picked one. */
    public void drop(ItemStack stack) {
        if (stack.isEmpty())
            return;

        var minecraft = Minecraft.getInstance();
        double mx = minecraft.mouseHandler.xpos() * screen.width / minecraft.getWindow().getScreenWidth();
        double my = minecraft.mouseHandler.ypos() * screen.height / minecraft.getWindow().getScreenHeight();
        dropAt(stack, mx, my);
    }

    void dropAt(ItemStack stack, double mx, double my) {
        commit();
        int over = filterAt(mx, my);
        if (over >= 0 && over != picked) {
            entry = entryScroll = 0;
            picked = Math.min(over, list().size());
        }
        if (entryOf(filter(), stack) < 0)
            addItem(stack);
        else
            rebuild.run();
    }

    boolean keyPressed(int keyCode) {
        if (typed != null && screen.getFocused() == typed && (keyCode == 257 || keyCode == 335)) {
            addTyped();
            return true;
        }

        // Escape leads back from the page about what a filter matches.
        if (what && keyCode == 256 && !(screen.getFocused() instanceof Stepper s && s.typing())) {
            what = false;
            rebuild.run();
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

    /** The filter slots, the settings under them and the inventory, each as x, y, width, height. */
    public List<int[]> devAreas() {
        List<int[]> areas = new ArrayList<>();
        if (!what)
            areas.add(new int[] {x, y + SLOTS, FilterList.SLOTS * 18, 29});
        areas.add(new int[] {x, y + INVENTORY, WIDTH, 54});
        areas.add(new int[] {x, y + INVENTORY + HOTBAR, WIDTH, 18});
        return areas;
    }

    /** Picks a filter by number, -1 for Rest and -2 for Full. */
    public void devPick(int index) {
        pick(index);
    }

    public int devPicked() {
        return picked;
    }

    public void devWhat(boolean open) {
        what = open;
        rebuild.run();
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

    public void devDrop(ItemStack stack, int filter) {
        double[] at = devFilter(filter);
        dropAt(stack, at[0], at[1]);
    }

    public String devNotice() {
        return notice() == null ? "" : notice().getString();
    }
}
