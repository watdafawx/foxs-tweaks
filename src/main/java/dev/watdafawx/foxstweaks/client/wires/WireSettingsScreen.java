package dev.watdafawx.foxstweaks.client.wires;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.SlotView;
import dev.watdafawx.foxstweaks.wires.Split;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireEdit;
import dev.watdafawx.foxstweaks.wires.WireFilter;
import dev.watdafawx.foxstweaks.wires.WireGraph;
import dev.watdafawx.foxstweaks.wires.WirePace;
import dev.watdafawx.foxstweaks.wires.WireWheel;
import dev.watdafawx.foxstweaks.wires.carry.Carrier;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitDropdown;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitIconButton;
import io.github.watdafawx.foxui.KitNumericStepper;
import io.github.watdafawx.foxui.KitPopover;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import io.github.watdafawx.foxui.KitSegmentedControl;
import io.github.watdafawx.foxui.KitSprites;
import io.github.watdafawx.foxui.KitSwitch;
import net.neoforged.fml.ModList;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.registries.BuiltInRegistries;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import dev.watdafawx.foxstweaks.client.search.SearchAssist;

/**
 * The settings of one wire, in a window over the chart ({@link WiresScreen}), which stays in sight and keeps the data: this screen is a layer on
 * top of it. Two columns: what the wire does at the left, its filters and the inventory at the right, that one exactly as wide as an
 * inventory. An open filter, or the block of an end for picking its side ({@link WireSideView}), is a panel beside the window, so that
 * nothing in the inventory moves.
 *
 * <p>Keep it to one line and one height for every setting. What does not fit goes into a tooltip.
 */
public final class WireSettingsScreen extends Screen implements KitScaled {
    static final int PAD = 7, LEFT_W = 166, GAP = 10, RIGHT_W = 162, W = PAD + LEFT_W + GAP + RIGHT_W + PAD;
    /** Every control starts at the same place and ends with the column. */
    private static final int AT = 62, CONTROL = LEFT_W - AT, HALF = (CONTROL - 8) / 2;
    /** Below the start of the inventory: its hotbar and its end. */
    private static final int HOTBAR = 58, INVENTORY = 76;
    /** The filter slots, larger than those of the inventory. */
    private static final int SLOT = 22, PITCH = (RIGHT_W - SLOT) / (WireFilter.SLOTS - 1);
    /** The panel of an open filter. */
    static final int COLUMNS = 6, INNER = COLUMNS * 18, PANEL_W = INNER + 14, GRID = 25;
    /** An entry's slot is taller than wide: below the icon is room for the strip of one with amounts of its own. */
    private static final int STRIP = 2, CELL = 18 + STRIP;
    /** Kept free at the edge of the screen. */
    private static final int EDGE = 2;
    /** The room for the rate, "10,000 items/t". */
    private static final int RATE = 70;
    /** In a filter's panel: where the amounts of an entry start, beside their label, and how wide each is. */
    private static final int REMOVE = 42, OWN_AT = 26, OWN = (INNER - OWN_AT - 8) / 2;
    private static final int GREEN = 0xFF5FB84F, BLUE = 0xFF38B9D2, AMBER = 0xFFD9A43B, RED = 0xFFE0573A, GREY = 0xFF9C9EAA, INK = 0xFF101114;
    private static final long[] ITEM_STEPS = {1, 16, 64, 1000}, DELAY_STEPS = {1, 5, 20, 100};
    private static final long UNSET = WireFilter.Entry.UNSET;

    private record Label(int x, int y, int w, Component text, @Nullable Component tip) {
    }

    private final WiresScreen chart;
    /** The wire it is about. Its ends too: they say where to go on when it is gone. */
    private int id, from, to;
    private GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    private int left, top, tall;
    /** From one setting to the next: a pixel less where the screen is low. */
    private int row = 17;
    /** Where the parts start: both columns, the tabs, the body and the inventory. */
    private int lx, rx, tabs, body, slots, inventory, headH;
    private final List<Label> labels = new ArrayList<>();
    /** The widgets by what they set, for keeping the focus when all are made anew, and for the checks. */
    private final Map<String, AbstractWidget> named = new LinkedHashMap<>();
    /** The filter in the panel, -1 for none. One more than there are: a new one, not there before it has an entry. */
    private int open = -1;
    /** The end whose block is in that panel instead: 0 the source, 1 the target, -1 none. */
    private int picking = -1;
    /** The slots of an end, in that panel as well. */
    private final WireSlotPanel slotPanel = new WireSlotPanel(this);
    private final WireSideView.Motion motion = new WireSideView.Motion();
    /** The entry of it whose amounts are in the panel. */
    private @Nullable String picked;
    private int scroll, rows, nameY;
    private String line = "";
    private boolean sure;
    private Component notice = Component.empty();
    private long noticeUntil;
    /** What the ME storage has of the upgrades, empty until the server has said so. */
    private List<WireWheel.Stock> stored = List.of();
    private @Nullable KitPopover upgrades;
    private final Map<String, List<Object>> members = new HashMap<>();
    /** What the window was built from; it is built again only when that changed. */
    private Object builtFrom = "";
    private boolean stale;
    private int ticks;

    WireSettingsScreen(WiresScreen chart, Wire wire) {
        super(WireLook.text("wire.title"));
        this.chart = chart;
        become(wire);
    }

    private void become(Wire wire) {
        id = wire.id();
        from = wire.from();
        to = wire.to();
    }

    // ---- data

    WireGraph graph() {
        return chart.data().graph();
    }

    /** Never null while the window shows: {@link #refresh} leaves a wire that is gone. */
    Wire wire() {
        var wire = graph().wires().get(id);
        return wire != null ? wire : Wire.create(id, from, to, Kind.ITEM);
    }

    /** All wires between the two boxes, whichever way they point. */
    private List<Wire> pair() {
        return graph().between(from, to).stream().map(graph().wires()::get).toList();
    }

    private Tier tier() {
        return WireLook.tier(chart.data(), wire());
    }

    private Status status(Wire wire) {
        return WireLook.status(chart.data().status(), wire);
    }

    private Object source() {
        return Arrays.asList(wire(), pair(), chart.data().info().tier(), chart.data().info().id(), graph().boxes().get(from), graph().boxes().get(to), stored);
    }

    /** The chart has new data. */
    void refresh() {
        if (!graph().wires().containsKey(id)) {
            leave();
            return;
        }

        become(wire());
        stale |= !source().equals(builtFrom);
    }

    /** The wire is gone: on to the next one between the same boxes, or back to the chart. */
    private void leave() {
        var rest = pair();

        if (rest.isEmpty())
            minecraft.tell(this::onClose);
        else
            show(rest.getFirst());
    }

    void stored(List<WireWheel.Stock> levels) {
        stored = levels;
        stale |= !source().equals(builtFrom);
    }

    /** Something for the player to know. The chart has a line for that too, and calls {@link #tell}. */
    void say(String key, Object... args) {
        chart.notice(WireLook.text(key, args));
    }

    void tell(Component what) {
        notice = what;
        noticeUntil = Util.getMillis() + 3000;
    }

    /** Changes the wire here and on the server. What is on screen shows it already. */
    private void set(UnaryOperator<Wire> change) {
        chart.edit(WireEdit.update(change.apply(wire())));
        sure = false;
        builtFrom = source();
    }

    /** The same for a change that moves or renames something in the window. */
    void change(UnaryOperator<Wire> change) {
        set(change);
        rebuildWidgets();
    }

    private WireFilter filters() {
        return wire().filters();
    }

    private List<WireFilter.Entry> entries(int slot) {
        return slot >= 0 && slot < filters().slots().size() ? filters().slots().get(slot) : List.of();
    }

    private @Nullable WireFilter.Entry picked() {
        return entries(open).stream().filter(e -> e.id().equals(picked)).findFirst().orElse(null);
    }

    // ---- layout

    @Override
    public KitScaleBinding scaleBinding() {
        return WiresScreen.SCALE;
    }

    GuiKitTheme theme() {
        return theme;
    }

    private Component name(boolean source) {
        var box = graph().boxes().get(source ? from : to);
        return box == null ? Component.literal("?") : WireLook.title(graph(), box);
    }

    private List<FormattedCharSequence> nameLines(boolean source) {
        return font.split(name(source), (source ? LEFT_W : RIGHT_W) - 22);
    }

    <T extends AbstractWidget> T put(String key, T widget, int x, int y, @Nullable Component tip) {
        widget.setPosition(x, y);

        if (tip != null)
            widget.setTooltip(Tooltip.create(tip));

        named.put(key, widget);
        return addRenderableWidget(widget);
    }

    KitButton key(int w, int h, Component label, Runnable press) {
        return new KitButton(this::theme, 0, 0, w, h, label, b -> press.run());
    }

    private static MutableComponent lines(Component... all) {
        var text = Component.empty();

        for (var one : all)
            if (!one.getString().isEmpty())
                text.append(text.getSiblings().isEmpty() ? "" : "\n").append(one);

        return text;
    }

    @Override
    protected void init() {
        theme = FoxKit.PREFS.loadTheme();
        FoxKit.POPOVERS.forget(this);
        labels.clear();
        named.clear();
        upgrades = null;
        stale = false;
        builtFrom = source();
        var wire = wire();
        var filters = wire.kind().filterable();

        if (!filters)
            open = -1;

        if (wire.kind() != Kind.ITEM)
            slotPanel.forget();

        if (!wire.kind().moves())
            picking = -1;

        open = Math.min(open, Math.min(filters().slots().size(), WireFilter.SLOTS - 1));

        // Heights first, as the window is centred.
        var lines = Math.max(nameLines(true).size(), nameLines(false).size());
        headH = lines > 1 ? 10 * lines - 1 : 19;
        var places = placeTabs();
        var tabRows = places.getLast()[1] + 1;
        // With a line more for the slots of an item wire.
        int settings = wire.kind() == Kind.ITEM ? 7 : wire.kind().moves() ? 6 : 3, bodyH;
        row = 18;

        do {
            row--;
            var upgrade = 3 * row;
            bodyH = Math.max(filters ? settings * row + upgrade + 5 + 18 : settings * row + 5 + 18,
                    INVENTORY + 11 + (filters ? 0 : wire.kind().moves() ? upgrade + 6 : 6));
            tall = 7 + headH + 9 + tabRows * row - 1 + 10 + bodyH + PAD;
        } while (tall > height && row > 16);

        left = Math.max((width - W) / 2, beside() ? EDGE + PANEL_W + 2 : 0);
        left = Math.max(0, Math.min(left, width - W - EDGE));
        top = Math.max(0, (height - tall) / 2);
        lx = left + PAD;
        rx = lx + LEFT_W + GAP;
        tabs = top + 7 + headH + 9;
        body = tabs + tabRows * row - 1 + 10;
        inventory = body + bodyH - INVENTORY;
        // Halfway between the line above and the inventory's.
        slots = slotPanel.lists() ? body + 18 : (body + 16 + inventory - 11 - SLOT) / 2;

        addTabs(places);
        addSettings(wire);

        if (wire.kind().moves())
            addUpgrade(wire, filters ? lx : rx, filters ? body + settings * row : body);

        addActions(wire, body + bodyH - 18);

        if (filters)
            put("mode", new KitSegmentedControl(this::theme, 0, 0, RIGHT_W - 44, 16, List.of(WireLook.text("allow"), WireLook.text("deny")), wire.deny() ? 1 : 0,
                    i -> change(w -> w.withFilter(w.filters(), i == 1))), rx + 44, body, WireLook.text("mode.tip"));

        if (open >= 0)
            addFilter(wire);
        else if (picking >= 0)
            addPicker();
        else if (slotPanel.isOpen())
            slotPanel.init();
    }

    /** Someone else's change must not take what is being typed, nor store it half. */
    @Override
    protected void rebuildWidgets() {
        var typing = named.entrySet().stream().filter(e -> e.getValue() == getFocused() && e.getValue() instanceof KitEditBox).findFirst().orElse(null);

        if (typing == null) {
            super.rebuildWidgets();
            return;
        }

        var box = (KitEditBox) typing.getValue();
        var text = box.getValue();
        var cursor = box.getCursorPosition();

        if (box instanceof Amount amount)
            amount.cancel();

        super.rebuildWidgets();

        if (named.get(typing.getKey()) instanceof KitEditBox again) {
            again.setValue(text);
            again.setCursorPosition(cursor);
            again.setHighlightPos(cursor);
            setFocused(again);
        }
    }

    @Override
    protected void setInitialFocus() {
        // Nothing: a focused button would swallow the first key.
    }

    // ---- the tabs

    private Component title(Wire wire) {
        var kind = WireLook.text("kind." + WireLook.lower(wire.kind()));
        var same = pair().stream().filter(o -> o.kind() == wire.kind()).toList();
        return same.size() < 2 ? kind : kind.append(" " + (same.indexOf(wire) + 1));
    }

    private int tabW(Wire wire) {
        return font.width(title(wire)) + 17;
    }

    private int addW() {
        return font.width(WireLook.text("wire.add")) + 12;
    }

    /** Where each wire's tab goes, and last the one that adds: x and row. The end of the first row is the look menu's. */
    private List<int[]> placeTabs() {
        List<int[]> places = new ArrayList<>();
        var pair = pair();
        int x = 0, line = 0;

        for (var i = 0; i <= pair.size(); i++) {
            var w = i < pair.size() ? tabW(pair.get(i)) : addW();

            if (x + w > W - 2 * PAD - (line == 0 ? 20 : 0)) {
                x = 0;
                line++;
            }

            places.add(new int[] { x, line });
            x += w + 2;
        }

        return places;
    }

    private void addTabs(List<int[]> places) {
        var pair = pair();

        for (var i = 0; i < pair.size(); i++) {
            var wire = pair.get(i);
            var tab = new KitButton(this::theme, 0, 0, tabW(wire), 16, title(wire), b -> show(wire)) {
                private Status told;

                @Override
                protected void renderLabel(GuiGraphics g, int color, int yOff) {
                    var is = status(graph().wires().getOrDefault(wire.id(), wire));

                    if (is != told) {
                        told = is;
                        setTooltip(Tooltip.create(getMessage().copy().append(": ").append(WireLook.now(chart.data(), wire, is))
                                .append(wire.from() == from ? "" : "\n").append(wire.from() == from ? Component.empty() : WireLook.text("wire.other_way"))));
                    }

                    int x = getX() + 4, y = getY() + 5 + yOff;
                    g.fill(x, y, x + 5, y + 5, INK);
                    g.fill(x + 1, y + 1, x + 4, y + 4, color(wire.kind(), is));
                    g.drawString(font, getMessage(), getX() + 12, getY() + 4 + yOff, color, false);
                }
            };
            put("tab" + i, tab.setSelected(wire.id() == id), lx + places.get(i)[0], tabs + places.get(i)[1] * row, null);
        }

        var last = places.getLast();
        var kinds = Kind.usable().stream().filter(k -> freeSide(k) != null).toList();
        var menu = new KitPopover(this::theme, 72, 0).attach(FoxKit.POPOVERS, this);
        put("add", new KitButton(this::theme, 0, 0, addW(), 16, WireLook.text("wire.add"), b -> menu.toggle(b, KitPopover.Side.BELOW, width, height)),
                lx + last[0], tabs + last[1] * row, WireLook.text("wire.add.tip")).active = !kinds.isEmpty();

        for (var kind : kinds)
            menu.addMenuItem(WireLook.text("kind." + WireLook.lower(kind)), () -> add(kind));

        var look = new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, this::theme, next -> {
            FoxKit.PREFS.saveThemeMode(next);
            chart.retheme();
            rebuildWidgets();
        }, WiresScreen.SCALE);
        named.put("look", addRenderableWidget(look.trigger(left + W - PAD - 16, tabs)));
    }

    /**
     * The side of the target for one more wire of that kind this way, empty for Auto: two of a kind must differ in their sides. Null when there
     * can be none. Of what has no filter there is only one, a second could do nothing else.
     */
    @SuppressWarnings("OptionalAssignedToNull")
    private @Nullable Optional<Direction> freeSide(Kind kind) {
        var same = pair().stream().filter(w -> w.kind() == kind && w.from() == from).toList();

        if (same.isEmpty())
            return Optional.empty();

        if (!kind.filterable())
            return null;

        return Stream.of(Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.DOWN).map(Optional::of)
                .filter(side -> graph().find(from, to, kind, same.getFirst().fromSide(), side) == null).findFirst().orElse(null);
    }

    private void add(Kind kind) {
        var side = freeSide(kind);
        var refused = chart.refused(from, to);

        if (side == null || refused != null) {
            if (refused != null)
                chart.notice(refused);

            return;
        }

        var twin = pair().stream().filter(w -> w.kind() == kind && w.from() == from).findFirst();
        var source = twin.flatMap(Wire::fromSide);
        chart.edit(WireEdit.connect(from, to, kind, source, side));
        var made = graph().find(from, to, kind, source, side);

        if (made == null)
            return;

        // Beside one that may take everything, only what goes first gets anything.
        if (twin.isPresent())
            chart.edit(WireEdit.update(made.withPriority(Math.min(999, twin.get().priority() + 1))));

        show(made);
        say(twin.isPresent() ? "note.another" : kind.filterable() ? "note.wired" : "note.wired_plain");
    }

    private void show(Wire next) {
        become(next);
        chart.shown(next);
        slotPanel.forget();
        open = -1;
        scroll = 0;
        line = "";
        sure = false;
        rebuildWidgets();
    }

    // ---- the settings

    private void label(int line, String key, Component tip) {
        label(lx, body + line * row, WireLook.text(key), tip);
    }

    private void label(int x, int y, Component text, @Nullable Component tip) {
        labels.add(new Label(x, y, font.width(text), text, tip));
    }

    private static Component kind(Kind kind) {
        return WireLook.text("kind." + WireLook.lower(kind));
    }

    private void addSettings(Wire wire) {
        var y = body;
        // Also over what it says beside the label. Its words are made in render, they change without a new window.
        labels.add(new Label(lx, y, LEFT_W - KitSwitch.W - 2, WireLook.text("status"), null));
        put("enabled", new KitSwitch(this::theme, 0, 0, Component.empty(), wire.enabled(), on -> change(w -> w.withEnabled(on))), lx + LEFT_W - KitSwitch.W, y + 2,
                lines(WireLook.text(wire.enabled() ? "on" : "off"), WireLook.text("enabled.tip")));

        label(1, "carries", WireLook.text("carries.tip"));
        var kinds = Kind.usable().stream().filter(k -> k == wire.kind() || k.filterable() || pair().stream().noneMatch(w -> w.kind() == k && w.from() == from)).toList();
        put("carries", new KitDropdown<>(this::theme, FoxKit.POPOVERS, CONTROL, 16, kinds, wire.kind(), WireSettingsScreen::kind, this::turn), lx + AT, y + row,
                WireLook.text("carries.tip"));

        if (wire.kind() == Kind.SOUL) {
            label(2, "boost", WireLook.text("boost.tip"));
            put("boost", new KitSegmentedControl(this::theme, 0, 0, CONTROL, 16, IntStream.rangeClosed(1, Wire.MAX_BOOST).mapToObj(n -> (Component) Component.literal("" + n)).toList(),
                    wire.boost() - 1, i -> change(w -> w.withBoost(i + 1))), lx + AT, y + 2 * row, WireLook.text("boost.tip"));
            label(lx, y + 3 * row, WireLook.text(wire.boost() == 1 ? "boost.cost.one" : "boost.cost", wire.boost()), WireLook.text("soul.about"));
        }

        if (wire.kind() == Kind.REDSTONE)
            label(lx, y + 2 * row, WireLook.text("signal.short"), WireLook.text("signal.about"));

        if (!wire.kind().moves())
            return;

        label(2, "sides", WireLook.text("sides.tip"));
        put("from_side", sideKey(0), lx + AT, y + 2 * row, WireLook.text(whole(0) ? "side.whole.tip" : "from_side.tip"));
        put("to_side", sideKey(1), lx + LEFT_W - HALF, y + 2 * row, WireLook.text(whole(1) ? "side.whole.tip" : "to_side.tip"));

        var after = 3;

        if (wire.kind() == Kind.ITEM) {
            after++;
            label(3, "slots", WireLook.text("slots.tip"));
            put("slots_from", slotsKey(0), lx + AT, y + 3 * row, WireLook.text(whole(0) ? "slots.whole.tip" : "slots.from.tip"));
            put("slots_to", slotsKey(1), lx + LEFT_W - HALF, y + 3 * row, WireLook.text(whole(1) ? "slots.whole.tip" : "slots.to.tip"));
        }

        label(after + 1, "split", WireLook.text("split.tip"));
        put("split", new KitDropdown<>(this::theme, FoxKit.POPOVERS, CONTROL, 16, List.of(Split.values()), wire.split(), s -> WireLook.text("split." + WireLook.lower(s)),
                s -> change(w -> w.withSplit(s))), lx + AT, y + (after + 1) * row, WireLook.text("split.tip"));

        label(after + 2, "priority", WireLook.text("priority.tip"));
        put("priority", new KitNumericStepper(this::theme, 0, 0, CONTROL, 16, wire.priority(), -999, 999, 1, 10, n -> set(w -> w.withPriority(n))), lx + AT, y + (after + 2) * row,
                lines(WireLook.text("priority.tip"), WireLook.text("priority.steps")));

        var stocks = wire.kind().filterable();
        Component keepTip = WireLook.text("keep.tip"), stockTip = lines(WireLook.text("stock.tip"), WireLook.canCraft(graph(), wire) ? WireLook.text("stock.crafts") : Component.empty());
        label(after, "keep", stocks ? WireLook.text("keep.both", keepTip, WireLook.text("stock.tip")) : keepTip);
        put("keep", new Amount(stocks ? HALF : CONTROL, WireLook.text("keep.name"), keepTip, wire.keep(), true, null, n -> set(w -> w.withKeep(n))), lx + AT, y + after * row, null);

        // Each under the side it is about.
        if (stocks)
            put("stock", new Amount(HALF, WireLook.text("stock.name"), stockTip, wire.craft(), wire.canStock(), null, n -> set(w -> w.withCraft(n))), lx + LEFT_W - HALF,
                    y + after * row, null);
    }

    /** Which slots an end uses. Of an ME storage there are none to choose, only to take off again. */
    private KitButton slotsKey(int end) {
        var key = key(HALF, 16, slotPanel.key(end == 0), () -> openSlots(slotPanel.end() == end ? -1 : end)).setSelected(slotPanel.end() == end);
        key.active = !whole(end) || !wire().slots().at(end == 0).isEmpty();
        return key;
    }

    void openSlots(int end) {
        open = -1;
        picking = -1;
        line = "";
        slotPanel.open(end);
        rebuildWidgets();
    }

    void back(int end, @Nullable java.util.UUID block, dev.watdafawx.foxstweaks.wires.SlotRules.@Nullable Rule slot) {
        slotPanel.back(end, block, slot);
        rebuildWidgets();
    }

    void slots(SlotView.Slots answer) {
        slotPanel.receive(answer);
    }

    /** Laid out anew with the next frame. */
    void again() {
        stale = true;
    }

    int top() {
        return top;
    }

    int tall() {
        return tall;
    }

    int rightX() {
        return rx;
    }

    int filtersEnd() {
        return slots + SLOT;
    }

    int inventoryY() {
        return inventory;
    }

    private void sides(Optional<Direction> source, Optional<Direction> target) {
        var there = graph().find(from, to, wire().kind(), source, target);

        if (there != null && there.id() != id) {
            say("note.sides_taken");
            rebuildWidgets();
        } else {
            change(w -> w.withSides(source, target));
        }
    }

    // ---- the sides

    private static Component side(Optional<Direction> side) {
        return side.map(d -> WireLook.text("side." + WireLook.lower(d))).orElseGet(() -> WireLook.text("side.auto"));
    }

    private Optional<Direction> side(int end) {
        return end == 0 ? wire().fromSide() : wire().toSide();
    }

    private KitButton sideKey(int end) {
        return key(HALF, 16, whole(end) ? WireLook.text("side.whole.key") : side(side(end)), () -> openPicker(picking == end ? -1 : end)).setSelected(picking == end);
    }

    /** An end on an AE2 interface that stands for its whole network: sides change nothing there, as the engine asks the grid itself. */
    private boolean whole(int end) {
        var box = graph().boxes().get(end == 0 ? from : to);

        if (box == null || box.nodes().isEmpty() || wire().kind() == Kind.ENERGY && !ModList.get().isLoaded("appflux"))
            return false;

        return box.nodes().stream().map(graph().nodes()::get).allMatch(node -> node != null && node.storageNetwork());
    }

    private void openPicker(int end) {
        if (end >= 0 && end != picking) {
            motion.appear();
            var node = node(end);
            var to = WireSideView.toPlayer(node == null ? null : node.pos());

            // A picked side is what is wanted in view, else the block as the player sees it.
            if (side(end).isPresent())
                motion.look(side(end).get());
            else if (to != null)
                motion.lookFrom(to.x, to.z);
        }

        picking = end;

        if (end >= 0) {
            open = -1;
            slotPanel.open(-1);
            line = "";
        }

        rebuildWidgets();
    }

    private void pickSide(Optional<Direction> side) {
        if (whole(picking))
            return;

        motion.look(side.orElse(null));

        if (picking == 0)
            sides(side, wire().toSide());
        else
            sides(wire().fromSide(), side);
    }

    /** Null for a box of a linked network, or one whose blocks this player is not told. */
    private @Nullable NodeRef node(int end) {
        var box = graph().boxes().get(end == 0 ? from : to);
        return box == null || box.nodes().isEmpty() ? null : graph().nodes().get(box.nodes().getFirst());
    }

    /** The block of an end as it stands in the world, or as it comes when it is not loaded here. */
    private WireSideView.End end() {
        var end = picking;
        var wire = wire();
        var node = node(end);
        var level = minecraft.level;
        var here = node != null && level != null && level.dimension().location().equals(node.dimension()) && level.isLoaded(node.pos());
        var state = here ? level.getBlockState(node.pos())
                : node != null ? BuiltInRegistries.BLOCK.get(node.block()).defaultBlockState() : Blocks.STONE.defaultBlockState();

        if (state.isAir())
            state = BuiltInRegistries.BLOCK.get(node.block()).defaultBlockState();

        Map<Direction, BlockState> around = new EnumMap<>(Direction.class);

        if (here)
            for (var face : Direction.values())
                around.put(face, level.getBlockState(node.pos().relative(face)));

        return new WireSideView.End(state, here ? node.pos() : null, around, side(end), end == 0, flow(end), face -> taken(end, face),
                node == null ? null : node.face(), whole(end));
    }

    /** How the wires of that end's box use each of its faces, this one among them. */
    private Map<Direction, Integer> flow(int end) {
        var box = end == 0 ? from : to;
        Map<Direction, Integer> flow = new EnumMap<>(Direction.class);

        for (var other : graph().wires().values()) {
            if (!other.kind().moves())
                continue;

            if (other.from() == box)
                other.fromSide().ifPresent(face -> flow.merge(face, WireSideView.OUT, (a, b) -> a | b));

            if (other.to() == box)
                other.toSide().ifPresent(face -> flow.merge(face, WireSideView.IN, (a, b) -> a | b));
        }

        return flow;
    }

    private boolean taken(int end, Direction face) {
        var wire = wire();
        var there = graph().find(from, to, wire.kind(), end == 0 ? Optional.of(face) : wire.fromSide(), end == 0 ? wire.toSide() : Optional.of(face));
        return there != null && there.id() != id;
    }

    private void addPicker() {
        int px = panelX(), auto = top + tall - PAD - 16, keys = auto - 19, view = top + 38;
        put("end", new KitSegmentedControl(this::theme, 0, 0, INNER, 16, List.of(WireLook.text("side.from"), WireLook.text("side.to")), picking,
                this::openPicker), px, top + 7, null);
        put("view", new WireSideView(INNER, keys - 14 - view, this::end, motion, face -> pickSide(Optional.of(face))), px, view, null);
        put("around", aroundKey(), px + INNER - 16, view + 2,
                WireLook.text("side.around." + (ClientConfig.WIRES_SIDE_NEIGHBOURS.get() ? "on" : "off")));
        var i = 0;
        var whole = whole(picking);

        for (var face : Direction.values()) {
            var key = key(INNER / 6, 16, WireLook.text("side.key." + WireLook.lower(face)), () -> pickSide(Optional.of(face)))
                    .setSelected(!whole && side(picking).filter(face::equals).isPresent());
            key.active = !whole;
            put("face_" + WireLook.lower(face), key, px + i++ * (INNER / 6), keys, WireLook.text("side." + WireLook.lower(face)));
        }

        var any = key(INNER, 16, WireLook.text(whole ? "side.whole" : "side.auto"), () -> pickSide(Optional.empty()))
                .setSelected(whole || side(picking).isEmpty());
        any.active = !whole;
        put("face_auto", any, px, auto, WireLook.text(whole ? "side.whole.tip" : "side.auto.tip"));
    }

    private static final String[] EYE = { "..#####..", ".#.....#.", "#..###..#", ".#.###.#.", "..#####.." };

    /** Shows or hides the blocks around the one in view: an eye, struck through while they are hidden. */
    private KitButton aroundKey() {
        var on = ClientConfig.WIRES_SIDE_NEIGHBOURS.get();
        var key = new KitButton(this::theme, 0, 0, 14, 13, Component.empty(), b -> {
            ClientConfig.WIRES_SIDE_NEIGHBOURS.set(!on);
            ClientConfig.WIRES_SIDE_NEIGHBOURS.save();
            rebuildWidgets();
        }) {
            @Override
            protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
                // It lies on the preview, so in front of all that is drawn there.
                g.pose().pushPose();
                g.pose().translate(0, 0, 280);
                super.renderWidget(g, mouseX, mouseY, partialTick);
                var color = theme().text | 0xFF000000;
                int x = getX() + 2, y = getY() + 3;

                for (var line = 0; line < EYE.length; line++)
                    for (var column = 0; column < EYE[line].length(); column++)
                        if (EYE[line].charAt(column) == '#')
                            g.fill(x + column, y + line, x + column + 1, y + line + 1, color);

                if (!on)
                    for (var i = 0; i < 7; i++)
                        g.fill(x + 1 + i, y + 5 - i, x + 2 + i, y + 6 - i, color);

                g.pose().popPose();
            }
        };
        return key.setSelected(on);
    }

    /** Another kind drops what was set up for this one, so it asks first. */
    private void turn(Kind next) {
        var wire = wire();

        if (next == wire.kind())
            return;

        if (graph().find(from, to, next, wire.fromSide(), wire.toSide()) != null) {
            say("note.kind_taken");
            stale = true;
            return;
        }

        // Later: the list it was picked from is still closing.
        minecraft.tell(() -> {
            if (wire.filters().isEmpty() && !wire.deny() && wire.keep() == 0 && wire.craft() == 0 && wire.pace().equals(WirePace.FULL) && wire.slots().isEmpty())
                turned(next);
            else
                ask(next);
        });
    }

    private void ask(Kind next) {
        rebuildWidgets();
        var ask = new KitPopover(this::theme, 124, 0).title(WireLook.text("confirm.kind", kind(next))).attach(FoxKit.POPOVERS, this);
        ask.content((g, t, f, x, y, w, h, mx, my) -> g.drawString(f, WireLook.text("confirm.kind.about"), x, y + 1, t.muted, false));
        ask.add(key(61, 16, WireLook.text("change"), () -> {
            ask.close();
            turned(next);
        }), 0, 14);
        ask.add(key(61, 16, WireLook.text("cancel"), ask::close), 63, 14);
        ask.open(lx + AT, body + row, CONTROL, 16, KitPopover.Side.BELOW, width, height);
    }

    private void turned(Kind next) {
        var upgraded = wire().tier() != Tier.BASIC;
        open = -1;
        change(w -> w.withKind(next));

        // A signal has no speed: what was paid for it comes back.
        if (upgraded && !next.moves())
            chart.send(WireEdit.upgrade(id, Tier.BASIC));
    }

    private void addActions(Wire wire, int y) {
        var swaps = wire.canStock() ? WireLook.text("reverse.swaps") : Component.empty();
        put("reverse", key(50, 18, WireLook.text("reverse"), () -> reverse(List.of(id))), lx, y, lines(WireLook.text("reverse.tip"), swaps));
        put("reverse_all", key(66, 18, WireLook.text("reverse_all"), () -> reverse(graph().between(from, to))), lx + 52, y, lines(WireLook.text("reverse_all.tip"), swaps))
                .active = pair().size() > 1;
        put("delete", key(LEFT_W - 120, 18, WireLook.text(sure ? "wire.sure" : "delete_wire"), this::delete), lx + 120, y,
                WireLook.text(sure ? "wire.sure.tip" : "delete_wire.tip"));
    }

    private void reverse(List<Integer> wires) {
        if (!graph().canReverse(wires)) {
            say("note.reverse_taken");
            return;
        }

        var swaps = wires.stream().map(graph().wires()::get).anyMatch(Wire::swaps);
        chart.edit(WireEdit.reverse(wires));
        become(wire());
        sure = false;
        say(swaps ? "note.reversed_swapped" : "note.reversed");
        rebuildWidgets();
    }

    private void delete() {
        if (!sure) {
            sure = true;
            rebuildWidgets();
            return;
        }

        chart.edit(WireEdit.disconnect(id));
        leave();
        say("note.deleted");
    }

    // ---- the upgrade, batch and delay

    /** What is set, always for one tick: "2,000 items/t", "0.8 items/t". */
    private String rate() {
        var wire = wire();
        var unit = WireLook.unit(wire.kind()) + "/t";
        return AmountText.rate(font, (double) wire.pace().batch(tier(), wire.kind()) / wire.pace().delay(tier(), wire.kind()), RATE - font.width(unit)) + unit;
    }

    private void addUpgrade(Wire wire, int x, int y) {
        var at = x + (x == lx ? LEFT_W : RIGHT_W) - CONTROL;
        var menu = upgrades = WireUpgradeMenu.of(this, this::theme, wire.kind(), wire.tier(), stored, next -> {
            // Not shown before the server has taken the items.
            if (next != wire().tier())
                chart.send(WireEdit.upgrade(id, next));
        });
        var network = chart.data().info().tier();
        var control = new KitButton(this::theme, 0, 0, CONTROL, 16, wire.tier().title(), b -> {
            chart.askStored();
            menu.toggle(b, KitPopover.Side.RIGHT, width, height);
        }) {
            private String told = "";

            @Override
            protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
                if (!told.equals(rate())) {
                    told = rate();
                    setTooltip(Tooltip.create(lines(WireLook.text("upgrade.now", wire.tier().title(), told), WireLook.text("upgrade.click"),
                            network.compareTo(wire.tier()) > 0 ? WireLook.text("upgrade.network", network.title()) : Component.empty())));
                }

                super.renderWidget(g, mouseX, mouseY, partialTick);
            }

            @Override
            protected void renderLabel(GuiGraphics g, int color, int yOff) {
                int x = getX(), y = getY() + yOff;
                // Three quarters of its size, to stay inside the frame.
                WireUpgradeMenu.icon(g, wire.tier(), x + 4, y + 2, 12, 1);
                g.drawString(font, getMessage(), x + (width - 14 - font.width(getMessage())) / 2, y + 4, color, false);
                KitSprites.drawIcon(g, theme, KitSprites.Icon.CHEVRON_DOWN, x + width - 16, y, color);
            }
        };
        label(x, y, WireLook.text("upgrade"), WireLook.text("upgrade.tip"));
        put("upgrade", control, at, y, null);

        var most = tier().amount(wire.kind());
        var least = tier().ticks(wire.kind());
        var unit = WireLook.unit(wire.kind());
        var batchTip = lines(WireLook.text("batch.tip", AmountText.full(most) + unit), steps(batchSteps(wire.kind(), most), ""));
        label(x, y + row, WireLook.text("batch"), batchTip);
        put("batch", new WireStepper(this::theme, CONTROL, WireLook.text("batch"), 1, most, wire.pace().batch(tier(), wire.kind()), batchSteps(wire.kind(), most),
                wire.kind() != Kind.ITEM ? unit : "", n -> set(w -> w.withPace(new WirePace(n == most ? 0 : n, w.pace().delay())))), at, y + row, batchTip);

        var delayTip = lines(WireLook.text("delay.tip", least), steps(DELAY_STEPS, "t"));
        label(x, y + 2 * row, WireLook.text("delay"), delayTip);
        put("delay", new WireStepper(this::theme, CONTROL, WireLook.text("delay"), least, WirePace.LONGEST, wire.pace().delay(tier(), wire.kind()), DELAY_STEPS, "t",
                n -> set(w -> w.withPace(new WirePace(w.pace().batch(), n == least ? 0 : (int) n)))), at, y + 2 * row, delayTip);
    }

    /** Items by stacks; the rest from about a thousandth of the most one send carries, ten times more with each key. */
    private static long[] batchSteps(Kind kind, long most) {
        if (kind == Kind.ITEM)
            return ITEM_STEPS;

        var one = Math.max(1, (long) Math.pow(10, Math.floor(Math.log10(most)) - 3));
        return new long[] { one, 10 * one, 100 * one, 1000 * one };
    }

    private static Component steps(long[] steps, String unit) {
        return Component.literal("\n").append(WireLook.text("steps", Arrays.stream(steps).mapToObj(n -> AmountText.full(n) + unit).toArray()));
    }

    /** An amount in short ("12.8k"), with its unit at the end of the field when there is room. It is stored when the field is left. */
    private final class Amount extends KitEditBox {
        private final Component about;
        private final boolean can;
        /** What counts while an entry has no amount of its own; null for the wire's. */
        private final @Nullable LongSupplier inherited;
        /** What an empty field stands for. */
        private final long none;
        private final LongConsumer commit;
        private long value;
        private String told = "";

        Amount(int w, Component name, Component about, long value, boolean can, @Nullable LongSupplier inherited, LongConsumer commit) {
            super(WireSettingsScreen.this::theme, WireSettingsScreen.this.font, 0, 0, w, 16, name);
            this.about = about;
            this.can = can;
            this.inherited = inherited;
            this.commit = commit;
            this.value = value;
            none = inherited == null ? 0 : UNSET;
            setMaxLength(24);
            setFilter(s -> s.matches("[0-9.,kKmMgGtT ]*"));
            setValue(shown());
            setEditable(can);
            active = can;
            setResponder(s -> setInvalid(read() == null));
        }

        private String shown() {
            return value == none ? "" : AmountText.brief(value);
        }

        /** Null for what is no amount. */
        private @Nullable Long read() {
            if (getValue().isBlank())
                return none;

            var n = AmountText.parse(getValue());
            return n == AmountText.NONE ? null : n;
        }

        private void explain() {
            var typed = read();
            long n = typed == null ? value : typed;
            var wires = n == UNSET;
            n = wires ? inherited.getAsLong() : n;
            var amount = n == 0 ? WireLook.text("amount.off") : Component.literal(AmountText.full(n) + WireLook.unit(wire().kind()));
            var now = lines(getMessage().copy().append(": ").append(wires ? WireLook.text("amount.inherited", amount) : amount),
                    typed == null ? WireLook.text("amount.invalid") : about, can ? Component.empty() : WireLook.text("stock.needs"));

            if (!now.getString().equals(told)) {
                told = now.getString();
                setTooltip(Tooltip.create(now));
            }
        }

        /** Not while typing: on its way to 10k it would be 1 and then 10. What is no amount changes nothing. */
        @Override
        public void setFocused(boolean focused) {
            var left = isFocused() && !focused;
            super.setFocused(focused);

            if (!left)
                return;

            var typed = read();

            if (typed != null && typed != value) {
                value = typed;
                commit.accept(typed);
            }

            setValue(shown());
        }

        void cancel() {
            setValue(shown());
            WireSettingsScreen.this.setFocused(null);
        }

        @Override
        public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            explain();

            if (isFocused()) {
                super.renderWidget(g, mouseX, mouseY, partialTick);
                return;
            }

            theme.drawFieldBg(g, getX(), getY(), width, height, true, false);
            // Off for now, whatever it was set to: only a whitelist says what to stock.
            var own = can && value != none;
            var n = !can ? 0 : own ? value : inherited == null ? 0 : inherited.getAsLong();
            var text = n == 0 ? WireLook.text("off").getString() : AmountText.brief(n);
            // A number that cannot be shortened is written smaller, never rounded.
            float scale = 1;

            while (font.width(text) * scale > width - 6 && scale > 0.5F)
                scale -= 0.25F;

            if (font.width(text) * scale > width - 6)
                text = chart.cut(text, (int) ((width - 6) / scale));

            g.pose().pushPose();
            g.pose().translate(getX() + 4, getY() + 8 - 4 * scale, 0);
            g.pose().scale(scale, scale, 1);
            g.drawString(font, text, 0, 0, own ? theme.fieldText : theme.fieldHint, false);
            g.pose().popPose();
            var unit = wire().kind() == Kind.ITEM ? "" : WireLook.unit(wire().kind()).strip();

            if (n != 0 && font.width(text) + font.width(unit) < width - 12)
                right(g, unit, getX() + width - 4, getY() + 4, theme.fieldHint);

            // Faded like a button that does nothing now; the kit's own look for it is the darkest thing in the window.
            if (!can)
                g.fill(getX(), getY(), getX() + width, getY() + height, theme.panelBg & 0xFFFFFF | 0x90000000);
        }
    }

    // ---- the open filter

    /** Whether the panel beside the window is there. */
    private boolean beside() {
        return open >= 0 || picking >= 0 || slotPanel.isOpen();
    }

    int panelX() {
        return left - 2 - PANEL_W + 7;
    }

    private void addFilter(Wire wire) {
        int px = panelX(), typedY = top + tall - PAD - 16;
        // What a blacklist names never moves, so there is nothing to keep or stock of it.
        var amountsY = typedY - 4 - row;
        nameY = wire.deny() ? amountsY : amountsY - row;
        rows = (nameY - 3 - top - GRID) / CELL;
        scroll = Mth.clamp(scroll, 0, lastRow());

        if (picked() == null)
            picked = entries(open).isEmpty() ? null : entries(open).getFirst().id();

        put("clear", key(36, 16, WireLook.text("filter.clear"), () -> {
            var slot = open;
            close();

            if (!entries(slot).isEmpty())
                change(w -> w.withFilter(w.filters().with(slot, List.of()), w.deny()));
        }), px + INNER - 54, top + 5, WireLook.text("filter.clear.tip"));
        put("close", new KitIconButton(this::theme, 0, 0, 16, KitSprites.Icon.CLEAR, WireLook.text("filter.close"), b -> close()), px + INNER - 16, top + 5, null);

        var hint = WireLook.text(wire.kind() == Kind.ITEM ? "filter.hint.item" : "filter.hint");
        var typed = SearchAssist.entryBox(new KitEditBox(this::theme, font, 0, 0, INNER - 18, 16, hint).setPlaceholder(hint));
        typed.setMaxLength(128);
        typed.setValue(line);
        typed.setResponder(s -> {
            line = s;
            typed.setInvalid(false);
        });
        put("typed", typed, px, typedY, WireLook.text("filter.tip"));
        put("add_typed", key(16, 16, Component.literal("+"), this::addTyped), px + INNER - 16, typedY, WireLook.text("add.tip"));
        var entry = picked();

        if (entry == null)
            return;

        var name = WireLook.entryName(wire.kind(), entry.id());
        put("remove", key(REMOVE, 16, WireLook.text("filter.remove"), () -> remove(entry.id())), px + INNER - REMOVE, nameY, WireLook.text("filter.remove.tip", name));
        labels.add(new Label(px, nameY, INNER - REMOVE - 2, Component.literal(chart.cut(name.getString(), INNER - REMOVE - 3)), name));

        if (wire.deny())
            return;

        var each = lines(entry.group() ? WireLook.text(entry.id().startsWith("#") ? "own.tag" : "own.mod") : Component.empty(), WireLook.text("own.empty"));
        label(px, amountsY, WireLook.text("keep"), lines(WireLook.text("own.tip", name), each));
        put("own_keep", new Amount(OWN, WireLook.text("keep.name"), lines(WireLook.text("keep.tip"), each), entry.keep(), true, () -> wire().keep(),
                n -> own(entry.id(), n, null)), px + OWN_AT, amountsY, null);
        put("own_stock", new Amount(OWN, WireLook.text("stock.name"), lines(WireLook.text("own.stock.tip"), each), entry.stock(), true, () -> wire().craft(),
                n -> own(entry.id(), null, n)), px + INNER - OWN, amountsY, null);
    }

    /** The amounts of an entry of the open filter; null leaves one as it is. */
    private void own(String entry, @Nullable Long keep, @Nullable Long stock) {
        if (entries(open).isEmpty())
            return;

        set(w -> w.withFilter(w.filters().with(open, entries(open).stream().map(e -> !e.id().equals(entry) ? e
                : new WireFilter.Entry(entry, keep == null ? e.keep() : keep, stock == null ? e.stock() : stock)).toList()), w.deny()));
    }

    /** The next entry is then the one with its amounts in the panel. */
    private void remove(String entry) {
        var before = entries(open);
        var at = IntStream.range(0, before.size()).filter(i -> before.get(i).id().equals(entry)).findFirst().orElse(-1);

        if (at < 0)
            return;

        var rest = new ArrayList<>(before);
        rest.remove(at);

        if (entry.equals(picked))
            picked = rest.isEmpty() ? null : rest.get(Math.min(at, rest.size() - 1)).id();

        var slot = open;

        // Without entries there is no such filter: the panel is about a new one then.
        if (rest.isEmpty())
            open = filters().slots().size() - 1;

        change(w -> w.withFilter(w.filters().with(slot, rest), w.deny()));
    }

    private void close() {
        open = -1;
        picking = -1;
        line = "";

        if (slotPanel.isOpen())
            slotPanel.open(-1);

        rebuildWidgets();
    }

    private void openFilter(int index) {
        var next = index == open ? -1 : Math.min(index, filters().slots().size());
        open = next;
        picking = -1;

        if (slotPanel.isOpen())
            slotPanel.open(-1);

        line = "";
        picked = null;
        scroll = 0;
        rebuildWidgets();
    }

    private int lastRow() {
        return Math.max(0, (entries(open).size() + COLUMNS - 1) / COLUMNS - rows);
    }

    private void addTyped() {
        if (line.isBlank())
            return;

        var entry = WireLook.parse(wire().kind(), line);

        if (entry == null) {
            ((KitEditBox) named.get("typed")).setInvalid(true);
            say("note.no_" + WireLook.lower(wire().kind()), line.strip());
            return;
        }

        if (add(entry)) {
            line = "";
            rebuildWidgets();

            if (named.get("typed") instanceof KitEditBox typed) {
                typed.setValue("");
                setFocused(typed);
            }
        }
    }

    /** Puts an entry into the open filter, or into a new one. */
    private boolean add(String entry) {
        var there = entries(open);

        if (there.stream().anyMatch(e -> e.id().equals(entry)) || there.size() >= WireFilter.ENTRIES) {
            say(there.size() < WireFilter.ENTRIES ? "note.filter_has" : "note.filter_full");
            return false;
        }

        var more = new ArrayList<>(there);
        more.add(new WireFilter.Entry(entry));
        picked = entry;
        // Clamped to the last row when the panel is built.
        scroll = Integer.MAX_VALUE;
        change(w -> w.withFilter(w.filters().with(open, more), w.deny()));
        return true;
    }

    /** With a filter open an item goes in, or out again. Without one it makes a new filter, which opens unless Shift is held. */
    private void take(ItemStack stack) {
        var entry = WireLook.entryOf(wire().kind(), stack);

        if (entry == null) {
            say("picker.no_" + WireLook.lower(wire().kind()));
            return;
        }

        if (slotPanel.isOpen()) {
            slotPanel.take(stack);
            return;
        }

        if (open >= 0) {
            if (!hasShiftDown() && entries(open).stream().anyMatch(e -> e.id().equals(entry)))
                remove(entry);
            else
                add(entry);

            return;
        }

        var count = filters().slots().size();

        if (count >= WireFilter.SLOTS) {
            say("note.no_free_filter");
            return;
        }

        open = hasShiftDown() ? -1 : count;
        picked = null;
        change(w -> w.withFilter(w.filters().with(count, List.of(new WireFilter.Entry(entry))), w.deny()));
    }

    /** What an entry stands for. */
    List<Object> types(String entry) {
        return members.computeIfAbsent(wire().kind() + entry, k -> WireLook.members(wire().kind(), entry));
    }

    private boolean covered(ItemStack stack) {
        if (slotPanel.isOpen())
            return slotPanel.filters(stack);

        var type = open < 0 || stack.isEmpty() ? null : Carrier.of(wire().kind()).named(stack);
        return type != null && entries(open).stream().anyMatch(e -> types(e.id()).contains(type));
    }

    // ---- drawing

    private static int color(Kind kind, Status status) {
        return switch (status) {
            case MOVING -> GREEN;
            case NOTHING_TO_MOVE -> kind == Kind.REDSTONE ? GREY : AMBER;
            case CRAFTING -> BLUE;
            default -> WireLook.problem(status) ? RED : GREY;
        };
    }

    private int ink(int color) {
        return GuiKitTheme.ensureContrast(color, theme.panelBg, 4.5);
    }

    /** Six pixels wide, centred on that line. */
    private void arrow(GuiGraphics g, int x, int y) {
        g.fill(x, y, x + 6, y + 1, theme.text);
        g.fill(x + 4, y - 1, x + 5, y + 2, theme.text);
        g.fill(x + 3, y - 2, x + 4, y + 3, theme.text);
    }

    private static void plus(GuiGraphics g, int cx, int cy) {
        g.fill(cx - 3, cy - 1, cx + 3, cy + 1, 0x90FFFFFF);
        g.fill(cx - 1, cy - 3, cx + 1, cy + 3, 0x90FFFFFF);
    }

    /** A slot of any size out of the four corners of the theme's own. */
    private void bigSlot(GuiGraphics g, int x, int y, int w, int h) {
        for (var i = 0; i < 4; i++) {
            int cx = x + i % 2 * (w / 2), cy = y + i / 2 * (h / 2);
            g.enableScissor(cx, cy, cx + w / 2, cy + h / 2);
            KitSprites.drawSlot(g, theme, x + i % 2 * (w - 18), y + i / 2 * (h - 18));
            g.disableScissor();
        }
    }

    private void right(GuiGraphics g, String text, int end, int y, int color) {
        g.drawString(font, text, end - font.width(text), y, color, false);
    }

    private int slotX(int i) {
        return rx + i % 9 * 18;
    }

    /** An inventory index: main rows first, the hotbar last and set apart. */
    private int slotY(int i) {
        return inventory + (i < 9 ? HOTBAR : (i - 9) / 9 * 18);
    }

    private ItemStack stack(int i) {
        return minecraft.player.getInventory().getItem(i);
    }

    private void panel(GuiGraphics g, int x, int w) {
        // Glass alone would let the chart's text shine through between ours.
        if (theme.glass)
            g.fill(x + 1, top + 1, x + w - 1, top + tall - 1, theme.panelBg & 0xFFFFFF | 0xB0000000);

        theme.drawPanel(g, x, top, w, tall);
    }

    /** Not the usual blur: the chart below is to stay readable. */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0x60000000);
        panel(g, left, W);

        if (beside())
            panel(g, panelX() - 7, PANEL_W);

        if (picking >= 0) {
            var name = chart.cut(name(picking == 0).getString(), INNER);
            g.drawString(font, name, panelX() + (INNER - font.width(name)) / 2, top + 27, theme.text, false);
        }

        for (var label : labels)
            g.drawString(font, label.text, label.x, label.y + 5, theme.text, false);

        renderEnd(g, true, lx);
        renderEnd(g, false, rx);
        KitSprites.drawIcon(g, theme, KitSprites.Icon.ARROW_RIGHT, lx + LEFT_W + GAP / 2 - 10, top + 8, theme.text);
        theme.drawDivider(g, lx, tabs - 6, W - 2 * PAD);
        theme.drawDivider(g, lx, body - 7, W - 2 * PAD);

        var wire = wire();
        var status = status(wire);
        // While it moves, how fast says more than that it does.
        g.drawString(font, status == Status.MOVING && wire.kind().moves() ? rate() : WireLook.shortly(wire.kind(), status).getString(), lx + AT, body + 5,
                ink(color(wire.kind(), status)), false);

        if (wire.kind().moves())
            arrow(g, lx + AT + CONTROL / 2 - 3, body + 2 * row + 8);

        if (wire.kind().filterable())
            arrow(g, lx + AT + CONTROL / 2 - 3, body + 3 * row + 8);

        if (wire.kind() == Kind.ITEM)
            arrow(g, lx + AT + CONTROL / 2 - 3, body + 4 * row + 8);

        for (var i = 0; i < 36; i++)
            KitSprites.drawSlot(g, theme, slotX(i), slotY(i));

        var news = Util.getMillis() < noticeUntil;
        g.drawString(font, news ? chart.cut(notice.getString(), RIGHT_W) : (slotPanel.isOpen() ? slotPanel.inventoryTitle() : WireLook.text("inventory")).getString(), rx, inventory - 11, theme.text, false);

        if (!wire.kind().filterable())
            return;

        if (!news && !slotPanel.isOpen())
            right(g, WireLook.text("inventory.click").getString(), rx + RIGHT_W, inventory - 11, theme.muted);

        g.drawString(font, WireLook.text("filters"), rx, body + 5, theme.text, false);

        for (var i = 0; i < WireFilter.SLOTS; i++)
            bigSlot(g, rx + i * PITCH, slots, SLOT, SLOT);

        if (slotPanel.isOpen())
            slotPanel.background(g);

        if (open < 0)
            return;

        g.drawString(font, WireLook.text("filter.number", open + 1), panelX(), top + 10, theme.text, false);

        for (var i = 0; i < rows * COLUMNS; i++)
            bigSlot(g, panelX() + i % COLUMNS * 18, top + GRID + i / COLUMNS * CELL, 18, CELL);

        if (picked() == null)
            g.drawString(font, WireLook.text("filter.from_inventory"), panelX(), nameY + 5, theme.muted, false);
        else if (!wire.deny())
            arrow(g, panelX() + OWN_AT + OWN + 1, nameY + row + 8);
    }

    private void renderEnd(GuiGraphics g, boolean source, int x) {
        var y = top + 7;
        var box = graph().boxes().get(source ? from : to);
        KitSprites.drawSlot(g, theme, x, y);

        if (box != null)
            g.renderItem(WireLook.icon(graph(), box), x + 1, y + 1);

        // Two long names need the room, and which is which the arrow says too.
        if (nameLines(true).size() + nameLines(false).size() == 2)
            g.drawString(font, WireLook.text(source ? "source" : "target"), x + 22, y, theme.muted, false);
        else
            y -= 10;

        for (var part : nameLines(source))
            g.drawString(font, part, x + 22, y += 10, theme.text, false);
    }

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private int filterAt(double mx, double my) {
        for (var i = 0; wire().kind().filterable() && i < WireFilter.SLOTS; i++)
            if (in(mx, my, rx + i * PITCH, slots, SLOT, SLOT))
                return i;

        return -1;
    }

    private int inventoryAt(double mx, double my) {
        for (var i = 0; i < 36; i++)
            if (in(mx, my, slotX(i), slotY(i), 18, 18))
                return i;

        return -1;
    }

    private int entryAt(double mx, double my) {
        if (open < 0 || !in(mx, my, panelX(), top + GRID, INNER, rows * CELL))
            return -1;

        var i = ((int) (my - top - GRID) / CELL + scroll) * COLUMNS + (int) (mx - panelX()) / 18;
        return i < entries(open).size() ? i : -1;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        var popover = FoxKit.POPOVERS.open(this) != null;

        // A popover hangs on a widget, so the window waits until it is closed. The upgrades only wait for the server's answer.
        if (stale && (!popover || upgrades != null && upgrades.isOpen())) {
            var again = popover;
            rebuildWidgets();

            if (again && upgrades != null)
                upgrades.open(named.get("upgrade"), KitPopover.Side.RIGHT, width, height);
        }

        if (theme.glass != FoxKit.PREFS.glass())
            theme = FoxKit.PREFS.loadTheme();

        if (picking >= 0) {
            Direction pointed = null;

            for (var face : Direction.values()) {
                var key = named.get("face_" + WireLook.lower(face));

                if (key != null && key.isHovered())
                    pointed = face;
            }

            motion.preview(popover ? null : pointed);
        }

        super.render(g, mouseX, mouseY, partialTick);

        if (picking >= 0 && named.get("view") instanceof WireSideView view) {
            var caption = chart.cut(view.caption().getString(), INNER);
            g.drawString(font, caption, panelX() + (INNER - font.width(caption)) / 2, view.getY() + view.getHeight() + 3, theme.text, false);
        }

        if (popover)
            mouseX = mouseY = -1;

        List<Component> lines = new ArrayList<>();
        renderInventory(g, mouseX, mouseY, lines);

        if (wire().kind().filterable())
            renderFilters(g, mouseX, mouseY, lines);

        if (open >= 0)
            renderEntries(g, mouseX, mouseY, lines);

        slotPanel.renderList(g, mouseX, mouseY, lines);

        if (slotPanel.isOpen())
            slotPanel.render(g, mouseX, mouseY, lines);

        if (!lines.isEmpty())
            g.renderComponentTooltip(font, lines, mouseX, mouseY);

        if (named.get("view") instanceof WireSideView view && view.isHovered()) {
            var about = view.tip(mouseX, mouseY);

            if (!about.isEmpty())
                g.renderComponentTooltip(font, about, mouseX, mouseY);
        }

        var tip = tipAt(mouseX, mouseY);

        if (tip != null)
            g.renderTooltip(font, font.split(tip, 170), mouseX, mouseY);
    }

    /** What is said about the parts that are no widgets. */
    private @Nullable Component tipAt(int mouseX, int mouseY) {
        for (var label : labels)
            if (in(mouseX, mouseY, label.x, label.y, label.w, 16))
                return label.tip != null ? label.tip : label.y != body ? null
                        : lines(WireLook.now(chart.data(), wire(), status(wire())), WireLook.text("enabled.tip"));

        // In full, where the line is too short for it.
        if (Util.getMillis() < noticeUntil && in(mouseX, mouseY, rx, inventory - 13, RIGHT_W, 12))
            return notice;

        return null;
    }

    private static MutableComponent gray(MutableComponent text) {
        return text.withStyle(ChatFormatting.GRAY);
    }

    private void renderInventory(GuiGraphics g, int mouseX, int mouseY, List<Component> lines) {
        var filters = wire().kind().filterable();

        for (var i = 0; i < 36; i++) {
            int x = slotX(i) + 1, y = slotY(i) + 1;

            if (filters && covered(stack(i)))
                lit(g, x - 1, y - 1, 18);

            g.renderItem(stack(i), x, y);
            g.renderItemDecorations(font, stack(i), x, y);
        }

        var over = inventoryAt(mouseX, mouseY);

        if (over < 0)
            return;

        AbstractContainerScreen.renderSlotHighlight(g, slotX(over) + 1, slotY(over) + 1, 0);

        if (stack(over).isEmpty())
            return;

        lines.add(stack(over).getHoverName());

        if (filters)
            lines.add(gray(slotPanel.isOpen() ? slotPanel.inventoryTip().copy() : open < 0 ? WireLook.text("inventory.make") : WireLook.text("inventory.put", open + 1)));
    }

    /** The ground of a chosen slot. */
    void lit(GuiGraphics g, int x, int y, int h) {
        g.fill(x, y, x + 18, y + h, theme.btnSelectedBg | 0xFF000000);
        g.fill(x + 1, y + 1, x + 17, y + h - 1, theme.dark ? 0xFF3B5468 : 0xFF7FA6C4);
    }

    private void renderFilters(GuiGraphics g, int mouseX, int mouseY, List<Component> lines) {
        var over = filterAt(mouseX, mouseY);

        for (var i = 0; i < WireFilter.SLOTS; i++) {
            var x = rx + i * PITCH;

            if (i == open)
                g.renderOutline(x, slots, SLOT, SLOT, theme.btnSelectedBg | 0xFF000000);

            if (i == over)
                g.fill(x + 1, slots + 1, x + SLOT - 1, slots + SLOT - 1, 0x50FFFFFF);

            if (entries(i).isEmpty())
                plus(g, x + SLOT / 2, slots + SLOT / 2);
            else
                picture(g, entries(i), x + 1, slots + 1);
        }

        if (over < 0)
            return;

        var entries = entries(over);
        var name = WireLook.text("filter.number", over + 1);
        lines.add(entries.isEmpty() ? name : WireLook.text(entries.size() == 1 ? "filter.entry" : "filter.entries", name, entries.size()));
        // Those with amounts of their own first, as the slot itself does not show them.
        Stream.concat(entries.stream().filter(this::own), entries.stream().filter(e -> !own(e))).limit(6).forEach(e -> lines.add(gray(described(e))));

        if (entries.size() > 6)
            lines.add(gray(WireLook.text("more", entries.size() - 6)));

        lines.add(gray(WireLook.text(over == open ? "filter.click.close" : entries.isEmpty() ? "filter.click.make" : "filter.click.open")));
    }

    private boolean own(WireFilter.Entry entry) {
        return !wire().deny() && entry.own();
    }

    /** "Iron Ingot: keep 10,000, stock 256" */
    private MutableComponent described(WireFilter.Entry entry) {
        var name = WireLook.entryName(wire().kind(), entry.id()).copy();

        if (!own(entry))
            return name;

        var says = Stream.of(amount("filter.keeps", entry.keep()), amount("filter.stocks", entry.stock())).filter(Objects::nonNull).map(Component::getString)
                .collect(Collectors.joining(", "));
        return name.append(": " + says);
    }

    private static @Nullable Component amount(String key, long n) {
        return n == UNSET ? null : WireLook.text(key, n == 0 ? WireLook.text("amount.off") : AmountText.full(n));
    }

    /** The kit's amber; where slots are light a stronger one, as its accentGold is for text and brown there. */
    private int gold() {
        return theme.dark ? GuiKitTheme.PILL_AMBER.text() : AMBER;
    }

    /** One entry at full size, else up to four at half of it. Of more than that two, and below them how many are left. */
    private void picture(GuiGraphics g, List<WireFilter.Entry> entries, int x, int y) {
        if (entries.size() == 1) {
            icon(g, entries.getFirst().id(), x + 2, y + 2);
            return;
        }

        var more = entries.size() > 4;

        for (var i = 0; i < Math.min(entries.size(), more ? 2 : 4); i++) {
            g.pose().pushPose();
            g.pose().translate(x + 1 + i % 2 * 10, y + 1 + i / 2 * 10, 0);
            g.pose().scale(0.5F, 0.5F, 0.5F);
            icon(g, entries.get(i).id(), 0, 0);
            g.pose().popPose();
        }

        if (!more)
            return;

        // A plus of three pixels, as with the font's own two digits would touch both edges.
        var rest = "" + (entries.size() - 2);
        var color = GuiKitTheme.ensureContrast(theme.text | 0xFF000000, theme.slotBg | 0xFF000000, 4.5);
        int tx = x + (SLOT - 2 - 4 - font.width(rest)) / 2, ty = y + 11;
        g.fill(tx, ty + 3, tx + 3, ty + 4, color);
        g.fill(tx + 1, ty + 2, tx + 2, ty + 5, color);
        g.drawString(font, rest, tx + 5, ty, color, false);
    }

    /** With its sign for a tag or a mod, whose members take turns. */
    void icon(GuiGraphics g, String entry, int x, int y) {
        var all = types(entry);

        if (all.isEmpty() || !WireLook.typeIcon(g, wire().kind(), all.get((int) (Util.getMillis() / 1000 % all.size())), x, y))
            g.renderItem(new ItemStack(Items.BARRIER), x, y);

        if (!entry.startsWith("#") && !entry.startsWith("@"))
            return;

        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        g.drawString(font, entry.substring(0, 1), x, y, 0xFFFFD54A, true);
        g.pose().popPose();
    }

    private void renderEntries(GuiGraphics g, int mouseX, int mouseY, List<Component> lines) {
        var entries = entries(open);

        for (var i = scroll * COLUMNS; i < Math.min(entries.size(), (scroll + rows) * COLUMNS); i++) {
            int x = panelX() + i % COLUMNS * 18, y = top + GRID + (i / COLUMNS - scroll) * CELL;

            if (entries.get(i).id().equals(picked))
                lit(g, x, y, CELL);

            if (own(entries.get(i)))
                g.fill(x + 1, y + 17, x + 17, y + 17 + STRIP, gold());

            icon(g, entries.get(i).id(), x + 1, y + 1);
        }

        if (lastRow() > 0) {
            int x = panelX() + INNER + 1, y = top + GRID, h = rows * CELL, thumb = h * rows / (rows + lastRow());
            g.fill(x, y, x + 3, y + h, theme.scrollTrack | 0xFF000000);
            y += (h - thumb) * scroll / lastRow();
            g.fill(x, y, x + 3, y + thumb, theme.accentBlue);
        }

        var over = entryAt(mouseX, mouseY);

        if (over < 0)
            return;

        int x = panelX() + over % COLUMNS * 18 + 1, y = top + GRID + (over / COLUMNS - scroll) * CELL + 1;
        g.fill(RenderType.guiOverlay(), x, y, x + 16, y + CELL - 2, 0x80FFFFFF);
        lines.add(described(entries.get(over)));
        lines.add(gray(WireLook.text("filter.click.entry")));
    }

    // ---- input

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        // Before the click changes the wire or shows another one.
        if (getFocused() instanceof Amount amount && !amount.isMouseOver(mx, my))
            setFocused(null);

        if (super.mouseClicked(mx, my, button))
            return true;

        setFocused(null);
        int filter = filterAt(mx, my), slot = inventoryAt(mx, my), entry = entryAt(mx, my);

        if (slotPanel.click(mx, my, button))
            return true;

        if (filter >= 0) {
            openFilter(filter);
        } else if (entry >= 0) {
            var clicked = entries(open).get(entry).id();

            if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                remove(clicked);
            } else {
                picked = clicked;
                rebuildWidgets();
            }
        } else if (slot >= 0 && wire().kind().filterable() && !stack(slot).isEmpty()) {
            take(stack(slot));
        } else if (!in(mx, my, left, top, W, tall) && !(beside() && in(mx, my, panelX() - 7, top, PANEL_W, tall))) {
            // Beside the window: back to the chart.
            onClose();
        }

        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (super.mouseScrolled(mx, my, scrollX, scrollY))
            return true;

        if (slotPanel.scrolled(mx, my, scrollY))
            return true;

        if (open < 0 || !in(mx, my, panelX(), top + GRID, INNER + 6, rows * CELL))
            return false;

        scroll = Mth.clamp(scroll - (int) Math.signum(scrollY), 0, lastRow());
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        var typing = getFocused() instanceof EditBox box && box.canConsumeInput();
        var enter = key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER;

        if (typing && enter) {
            if (getFocused() == named.get("typed"))
                addTyped();
            else if (getFocused() == named.get("slot_typed"))
                slotPanel.addTyped();
            else
                setFocused(null);

            return true;
        }

        if (key == GLFW.GLFW_KEY_ESCAPE && getFocused() instanceof Amount amount) {
            amount.cancel();
            return true;
        }

        if (key == GLFW.GLFW_KEY_ESCAPE && beside()) {
            close();
            return true;
        }

        if (!typing && key == GLFW.GLFW_KEY_DELETE) {
            delete();
            return true;
        }

        // Closes everything, as it does on the chart.
        if (!typing && minecraft.options.keyInventory.matches(key, scan)) {
            onClose();
            chart.onClose();
            return true;
        }

        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public void tick() {
        chart.tick();
        slotPanel.tick();

        if (upgrades != null && upgrades.isOpen() && ++ticks % 20 == 0)
            chart.askStored();
    }

    @Override
    public void removed() {
        // Takes over what was typed.
        setFocused(null);
        super.removed();
        chart.settingsClosed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- hooks for the checks

    public int devWire() {
        return id;
    }

    public WiresScreen devChart() {
        return chart;
    }

    /** The widget that sets that: "keep", "own_stock", "tab0", "reverse_all". Null when there is none now. */
    public @Nullable AbstractWidget dev(String name) {
        return named.get(name);
    }

    public Map<String, AbstractWidget> devAll() {
        return named;
    }

    public int devSlots() {
        return slotPanel.end();
    }

    /** The chosen slot of the panel. */
    public dev.watdafawx.foxstweaks.wires.SlotRules.@Nullable Rule devFocus() {
        return slotPanel.devFocus();
    }

    public double @Nullable [] devCell(int slot) {
        return slotPanel.devCell(slot);
    }

    public double[] devSlotEntry(int i) {
        return slotPanel.devEntry(i);
    }

    public double[] devLine(int i) {
        return slotPanel.devLine(i);
    }

    public List<String> devLines() {
        return slotPanel.devLines();
    }

    public int devOpen() {
        return open;
    }

    /** Opens the block of an end, with a face picked or none, for the live preview. */
    public void devPick(int end, @Nullable Direction face) {
        openPicker(end);

        if (face != null)
            pickSide(Optional.of(face));
    }

    public int devPicking() {
        return picking;
    }

    public @Nullable KitPopover devUpgrades() {
        return upgrades;
    }

    /** The middle of a filter slot, of an inventory slot, of an entry of the open filter. */
    public double[] devFilter(int i) {
        return new double[] { rx + i * PITCH + SLOT / 2, slots + SLOT / 2 };
    }

    public double[] devInventory(int i) {
        return new double[] { slotX(i) + 9, slotY(i) + 9 };
    }

    public double[] devEntry(int i) {
        return new double[] { panelX() + i % COLUMNS * 18 + 9, top + GRID + (i / COLUMNS - scroll) * CELL + 9 };
    }

    /** x, y, width and height of the window, with the panel of an open filter. */
    public int[] devWindow() {
        var start = beside() ? panelX() - 7 : left;
        return new int[] { start, top, left + W - start, tall };
    }

    /** What runs into something else or out of the window, though everything here has a place of its own. */
    public List<String> devMess() {
        List<String> wrong = new ArrayList<>();
        var window = devWindow();
        var all = children().stream().filter(c -> c instanceof AbstractWidget w && w.visible).map(AbstractWidget.class::cast).toList();

        if (window[0] < 0 || window[1] < 0 || window[0] + window[2] > width || window[1] + window[3] > height)
            wrong.add("the window leaves the screen: " + Arrays.toString(window) + " in " + width + " x " + height);

        for (var one : all) {
            if (one.getX() < window[0] + 4 || one.getX() + one.getWidth() > window[0] + window[2] - 4 || one.getY() < window[1] || one.getY() + one.getHeight() > window[1] + window[3] - 4)
                wrong.add(one.getMessage().getString() + " leaves the window");

            for (var other : all)
                // The eye lies on the block's view on purpose.
                if (one != other && !(one instanceof WireSideView && other == named.get("around") || other instanceof WireSideView && one == named.get("around"))
                        && one.getX() < other.getX() + other.getWidth() && other.getX() < one.getX() + one.getWidth() && one.getY() < other.getY() + other.getHeight()
                        && other.getY() < one.getY() + one.getHeight())
                    wrong.add(one.getMessage().getString() + " on " + other.getMessage().getString());

            for (var label : labels)
                if (label.x < one.getX() + one.getWidth() && label.x + font.width(label.text) > one.getX() && label.y + 5 < one.getY() + one.getHeight() && label.y + 13 > one.getY())
                    wrong.add(label.text.getString() + " under " + one.getMessage().getString());
        }

        for (var part : slotPanel.devParts()) {
            if (part[0] < window[0] + 4 || part[0] + part[2] > window[0] + window[2] - 4 || part[1] < window[1] + 4 || part[1] + part[3] > window[1] + window[3] - 4)
                wrong.add("a part of the slots leaves the window: " + Arrays.toString(part));

            for (var one : all)
                if (one.getX() < part[0] + part[2] && part[0] < one.getX() + one.getWidth() && one.getY() < part[1] + part[3] && part[1] < one.getY() + one.getHeight())
                    wrong.add("a part of the slots under " + one.getMessage().getString());

            if (part[0] >= rx && (part[3] < 50 || part[1] + part[3] > inventory - 11 || part[1] < slots + SLOT))
                wrong.add("no room for the list of slots: " + Arrays.toString(part));
        }

        var status = status(wire());
        var says = status == Status.MOVING && wire().kind().moves() ? rate() : WireLook.shortly(wire().kind(), status).getString();

        if (font.width(says) > CONTROL - KitSwitch.W - 2)
            wrong.add("status too long: " + says);

        return wrong;
    }
}
