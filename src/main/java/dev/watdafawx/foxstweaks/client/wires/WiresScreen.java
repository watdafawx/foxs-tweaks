package dev.watdafawx.foxstweaks.client.wires;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.wires.Box;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.Split;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireEdit;
import dev.watdafawx.foxstweaks.wires.WireGraph;
import dev.watdafawx.foxstweaks.wires.WireNetwork;
import dev.watdafawx.foxstweaks.wires.WireSnapshot;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitDropdown;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitNumericStepper;
import io.github.watdafawx.foxui.KitPopover;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import io.github.watdafawx.foxui.KitScrollbar;
import io.github.watdafawx.foxui.KitSegmentedControl;
import io.github.watdafawx.foxui.KitSwitch;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The player's whole wiring as one chart: boxes are nodes or groups, a line is a route. Every change is made here at once
 * and sent to the server, whose next snapshot replaces what is shown.
 */
public final class WiresScreen extends Screen implements KitScaled {
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen(FoxKit.PREFS, "wires", 600, 330);
    private static final int PAD = 6, BAR = 26, SIDE_W = 192, NOTE_H = 14, ROW = 20, ROUTE_H = 24, MEMBER_H = 20;
    /** How long an unanswered change keeps older snapshots off the screen. */
    private static final int ANSWER_TICKS = 60;

    private enum Drag {
        NONE, PAN, BAND, MOVE, CONNECT
    }

    /** A text field and what happens with it once the player is done typing. */
    private record Field(String name, KitEditBox box, String before, Consumer<String> commit) {
    }

    private final WireChart chart = new WireChart();
    private final Map<String, Field> fields = new HashMap<>();
    private final Set<Integer> selected = new LinkedHashSet<>();
    private GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    private WireSnapshot data;
    private Component note = WireLook.text("note.start");
    private int selectedWire = -1, hotRoute = -1;
    private int ticks, awaiting, lastSent = -ANSWER_TICKS;

    private Drag drag = Drag.NONE;
    private int dragButton;
    private double startX, startY, lastX, lastY;
    private boolean dragged;
    private @Nullable Box wiring;

    private KitDisplayMenu display;
    private KitButton group, ungroup, delete;
    private KitScrollbar routeBar, memberBar;
    private KitDropdown<Optional<Direction>> fromSide;
    private WireSlots.Filter slots;
    private KitPopover picker;
    private int sideX, panelY, panelBottom, membersY, membersH, routesY, routesH, routeScroll, memberScroll;
    /** What the side panel was built from; it is built again only when that changed. */
    private Object builtFrom;
    private boolean stale;

    WiresScreen(WireSnapshot data) {
        super(WireLook.text("title"));
        this.data = data;
        chart.data(data);
    }

    // ---- data

    void update(WireSnapshot snapshot) {
        awaiting = Math.max(0, awaiting - 1);

        // Sent before the server saw the newest change here: showing it would undo that for a moment.
        if (awaiting > 0 && ticks - lastSent < ANSWER_TICKS)
            return;

        data = snapshot;
        chart.data(snapshot);
        selected.retainAll(graph().boxes().keySet());

        if (!graph().wires().containsKey(selectedWire))
            selectedWire = -1;

        if (!source().equals(builtFrom))
            stale = true;
    }

    private WireGraph graph() {
        return data.graph();
    }

    private @Nullable Wire wire() {
        return graph().wires().get(selectedWire);
    }

    /** The one selected box, or null when none or several are. */
    private @Nullable Box box() {
        return selected.size() == 1 ? graph().boxes().get(selected.iterator().next()) : null;
    }

    private Object source() {
        var wire = wire();
        var box = box();

        if (wire != null)
            return List.of(wire, graph().boxes().get(wire.from()), graph().boxes().get(wire.to()));

        if (box != null) {
            var nodes = WireLook.members(graph(), box);
            return List.of(box, nodes, nodes.stream().map(n -> data.unloaded().contains(n.id())).toList());
        }

        return List.copyOf(selected);
    }

    private boolean connected() {
        return minecraft != null && minecraft.getConnection() != null && minecraft.getConnection().hasChannel(WireNetwork.Edit.TYPE);
    }

    /** Applies a change here and on the server. */
    private void edit(WireEdit edit) {
        edit.apply(graph());

        if (!connected())
            return;

        PacketDistributor.sendToServer(new WireNetwork.Edit(edit));
        awaiting++;
        lastSent = ticks;
    }

    /** Changes the selected wire's settings. Its panel shows them already, so it stays as it is. */
    private void setWire(UnaryOperator<Wire> change) {
        var wire = wire();

        if (wire == null)
            return;

        edit(WireEdit.update(change.apply(wire)));
        builtFrom = source();
    }

    private static Wire with(Wire w, Kind kind, List<String> filter, boolean deny, long keep, int priority) {
        return new Wire(w.id(), w.from(), w.to(), kind, filter, deny, keep, priority, w.split(), w.enabled(), w.fromSide(), w.toSide());
    }

    private static Wire with(Wire w, Split split, boolean enabled, Optional<Direction> fromSide, Optional<Direction> toSide) {
        return new Wire(w.id(), w.from(), w.to(), w.kind(), w.filter(), w.deny(), w.keep(), w.priority(), split, enabled, fromSide, toSide);
    }

    private void setFilter(List<String> filter) {
        setWire(w -> with(w, w.kind(), filter, w.deny(), w.keep(), w.priority()));
    }

    private void selectWire(int id) {
        selected.clear();
        selectedWire = id;
        note = WireLook.text("note.start");
        stale = true;
    }

    private void selectBoxes(List<Integer> ids) {
        selectedWire = -1;
        selected.clear();
        selected.addAll(ids);
        memberScroll = 0;
        note = WireLook.text("note.start");
        stale = true;
    }

    // ---- actions

    private void group() {
        if (selected.size() < 2)
            return;

        var parts = selected.stream().map(graph().boxes()::get).toList();
        var typed = fields.containsKey("group") ? fields.get("group").box.getValue().strip() : "";
        var name = !typed.isEmpty() ? typed : parts.stream().map(Box::name).filter(n -> !n.isEmpty()).findFirst().orElse("");
        var node = parts.getFirst().nodes().getFirst();
        var before = graph().wires().size();
        edit(WireEdit.group(List.copyOf(selected), name));
        var merged = graph().boxOf(node);

        if (merged != null)
            selectBoxes(List.of(merged.id()));

        note = WireLook.text(graph().wires().size() < before ? "note.grouped_wires" : "note.grouped");
    }

    private void ungroup() {
        var box = box();

        if (box == null || box.nodes().size() < 2)
            return;

        edit(WireEdit.ungroup(box.id()));
        selectBoxes(List.of());
        note = WireLook.text("note.ungrouped");
    }

    private void delete() {
        if (wire() != null) {
            edit(WireEdit.disconnect(selectedWire));
            selectWire(-1);
            note = WireLook.text("note.deleted");
            return;
        }

        var gone = graph().wires().values().stream().filter(w -> selected.contains(w.from()) || selected.contains(w.to())).map(Wire::id).toList();

        if (selected.isEmpty())
            return;

        gone.forEach(id -> edit(WireEdit.disconnect(id)));
        note = WireLook.text("note.box_wires_deleted");
    }

    private void connect(Box from, Box to) {
        // A second pull between the same boxes means another kind: the first route is there already.
        for (var kind : Kind.values()) {
            if (route(from, to, kind) != null)
                continue;

            edit(WireEdit.connect(from.id(), to.id(), kind));
            var made = route(from, to, kind);

            if (made != null) {
                selectWire(made.id());
                note = WireLook.text(kind == Kind.ITEM ? "note.wired" : "note.wired_more", WireLook.text("kind." + WireLook.lower(kind)));
            }

            return;
        }

        note = WireLook.text("note.wired_already");
    }

    private @Nullable Wire route(Box from, Box to, Kind kind) {
        return graph().wires().values().stream().filter(w -> w.from() == from.id() && w.to() == to.id() && w.kind() == kind).findFirst().orElse(null);
    }

    private void show(NodeRef node) {
        onClose();
        WireHighlight.show(node.dimension(), node.pos());
    }

    private void addTyped(String typed) {
        var wire = wire();

        if (wire == null || typed.isBlank())
            return;

        var entry = WireLook.parse(wire.kind(), typed);
        var box = fields.get("filter").box;
        box.setInvalid(entry == null);

        if (entry == null) {
            note = WireLook.text(wire.kind() == Kind.FLUID ? "note.no_fluid" : "note.no_item", typed.strip());
            return;
        }

        if (!wire.filter().contains(entry) && wire.filter().size() < Wire.MAX_FILTER) {
            List<String> more = new ArrayList<>(wire.filter());
            more.add(entry);
            setFilter(more);
        }

        box.setValue("");
    }

    // ---- layout

    @Override
    protected void init() {
        theme = FoxKit.PREFS.loadTheme();
        chart.theme(theme);
        var typing = fields.values().stream().filter(f -> f.box.isFocused()).findFirst().orElse(null);
        fields.clear();
        stale = false;
        builtFrom = source();
        routeBar = memberBar = null;
        fromSide = null;
        slots = null;
        picker = null;

        var x = PAD + 6 + font.width(title) + 10;
        group = bar(x, "group", this::group);
        ungroup = bar(group.getX() + group.getWidth() + 3, "ungroup", this::ungroup);
        delete = bar(ungroup.getX() + ungroup.getWidth() + 3, "delete", this::delete);
        bar(delete.getX() + delete.getWidth() + 10, "fit", chart::fit);
        display = new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, () -> theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode);
            retheme();
        }, SCALE);
        addRenderableWidget(display.trigger(width - PAD - 22, PAD, 16));

        sideX = width - PAD - 4 - SIDE_W;
        chart.area(PAD + 4, BAR, sideX - PAD - 12, height - BAR - NOTE_H - PAD);
        panelY = BAR;
        panelBottom = height - PAD - 4;
        membersH = 0;
        int y;

        if (wire() != null)
            y = wirePanel(wire());
        else if (box() != null)
            y = boxPanel(box());
        else if (selected.size() > 1)
            y = groupPanel();
        else
            y = panelY;

        // The routes take what is left; when that is not even one row, they wait until nothing is selected.
        routesY = y + 14;
        routesH = panelBottom - routesY;

        if (routesH >= ROUTE_H) {
            routeBar = addRenderableWidget(new KitScrollbar(() -> theme, sideX + SIDE_W - KitScrollbar.SMALL_W, routesY, routesH, true, v -> routeScroll = v));
            routeBar.setRange(0, Math.max(0, graph().wires().size() * ROUTE_H - routesH), ROUTE_H);
        } else {
            routesH = 0;
        }

        var again = typing == null ? null : fields.get(typing.name);

        if (again != null) {
            again.box.setValue(typing.box.getValue());
            again.box.setCursorPosition(typing.box.getCursorPosition());
            again.box.setHighlightPos(typing.box.getCursorPosition());
            setFocused(again.box);
        }
    }

    @Override
    protected void setInitialFocus() {
        // Nothing: a focused button would swallow the first key.
    }

    private void retheme() {
        theme = FoxKit.PREFS.loadTheme();
        chart.theme(theme);
    }

    private KitButton bar(int x, String key, Runnable action) {
        var label = WireLook.text(key);
        var button = new KitButton(() -> theme, x, PAD, font.width(label) + 14, 16, label, b -> action.run());
        button.setTooltip(tip(key));
        return addRenderableWidget(button);
    }

    private static Tooltip tip(String key) {
        return Tooltip.create(WireLook.text(key + ".tip"));
    }

    private <T extends AbstractWidget> T side(T widget, @Nullable String tip) {
        if (tip != null)
            widget.setTooltip(tip(tip));

        return addRenderableWidget(widget);
    }

    private KitEditBox field(String name, int x, int y, int w, String value, int length, Consumer<String> commit) {
        var box = new KitEditBox(() -> theme, font, x, y, w, 16, WireLook.text(name));
        box.setMaxLength(length);
        box.setValue(value);
        box.moveCursorToStart(false);
        fields.put(name, new Field(name, box, value, commit));
        return side(box, name);
    }

    private static List<Component> names(String prefix, Enum<?>[] values) {
        return Arrays.stream(values).<Component>map(v -> WireLook.text(prefix + "." + WireLook.lower(v))).toList();
    }

    /** Labels drawn left of the panel's widgets, collected while it is built. */
    private record Label(int x, int y, Component text, boolean title) {
    }

    private final List<Label> labels = new ArrayList<>();

    private void label(int y, String key) {
        labels.add(new Label(sideX, y + 5, WireLook.text(key), false));
    }

    private static final int LABEL_W = 44;

    private int wirePanel(Wire wire) {
        labels.clear();
        var x = sideX + LABEL_W;
        var w = SIDE_W - LABEL_W;
        // The title and the status line are drawn in render: they change without a new panel.
        var y = panelY + 24;

        label(y, "carries");
        side(new KitSegmentedControl(() -> theme, x, y, w, 16, names("kind", Kind.values()), wire.kind().ordinal(), i -> {
            var kind = Kind.values()[i];
            var from = graph().boxes().get(wire.from());
            var taken = route(from, graph().boxes().get(wire.to()), kind);

            if (taken != null && taken.id() != wire.id())
                note = WireLook.text("note.kind_taken");
            else
                // A filter of item ids means nothing to a fluid wire.
                setWire(v -> with(v, kind, List.of(), false, 0, v.priority()));

            stale = true;
        }), "carries");
        y += ROW;

        if (wire.kind() != Kind.ENERGY) {
            side(new KitSegmentedControl(() -> theme, sideX, y, SIDE_W, 16, List.of(WireLook.text("allow"), WireLook.text("deny")), wire.deny() ? 1 : 0,
                    i -> setWire(v -> with(v, v.kind(), v.filter(), i == 1, v.keep(), v.priority()))), "mode");
            y += ROW;
            slots = side(new WireSlots.Filter(() -> theme, sideX + (SIDE_W - WireSlots.Filter.COLUMNS * WireSlots.CELL) / 2, y, this::wireOrNone, this::setFilter, this::openPicker), null);
            y += slots.getHeight() + 3;
            field("filter", sideX, y, SIDE_W - 39, "", 128, this::addTyped).setPlaceholder(WireLook.text(wire.kind() == Kind.FLUID ? "filter.hint_fluid" : "filter.hint"));
            side(new KitButton(() -> theme, sideX + SIDE_W - 36, y, 36, 16, WireLook.text("add"), b -> addTyped(fields.get("filter").box.getValue())), "add");
            y += ROW;
        }

        label(y, "keep");
        var keep = field("keep", x, y, 58, wire.keep() == 0 ? "" : Long.toString(wire.keep()), 12, typed -> {
            var amount = typed.isEmpty() ? 0 : Long.parseLong(typed);
            setWire(v -> with(v, v.kind(), v.filter(), v.deny(), amount, v.priority()));
        });
        keep.setFilter(s -> s.chars().allMatch(c -> c >= '0' && c <= '9'));
        keep.setPlaceholder(Component.literal("0"));
        labels.add(new Label(x + 63, y + 5, WireLook.text("keep.where." + WireLook.lower(wire.kind())), false));
        y += ROW;

        label(y, "split");
        side(new KitSegmentedControl(() -> theme, x, y, w, 16, names("split", Split.values()), wire.split().ordinal(),
                i -> setWire(v -> with(v, Split.values()[i], v.enabled(), v.fromSide(), v.toSide()))), "split");
        y += ROW;

        label(y, "priority");
        side(new KitNumericStepper(() -> theme, x, y, 70, 16, wire.priority(), -999, 999, 1, 10,
                p -> setWire(v -> with(v, v.kind(), v.filter(), v.deny(), v.keep(), p))), "priority");
        y += ROW;

        label(y, "sides");
        fromSide = sideChoice(x, y, (w - 14) / 2, wire.fromSide(), s -> setWire(v -> with(v, v.split(), v.enabled(), s, v.toSide())), "from_side");
        labels.add(new Label(x + (w - 14) / 2 + 4, y + 5, Component.literal("\u2192"), false));
        sideChoice(x + w - (w - 14) / 2, y, (w - 14) / 2, wire.toSide(), s -> setWire(v -> with(v, v.split(), v.enabled(), v.fromSide(), s)), "to_side");
        y += ROW;

        side(new KitSwitch(() -> theme, sideX, y + 2, WireLook.text("enabled"), wire.enabled(),
                on -> setWire(v -> with(v, v.split(), on, v.fromSide(), v.toSide()))), "enabled");
        var text = WireLook.text("delete_wire");
        side(new KitButton(() -> theme, sideX + SIDE_W - font.width(text) - 14, y, font.width(text) + 14, 16, text, b -> delete()), null);
        return y + ROW;
    }

    private Wire wireOrNone() {
        var wire = wire();
        return wire != null ? wire : Wire.create(-1, -1, -1, Kind.ITEM);
    }

    private KitDropdown<Optional<Direction>> sideChoice(int x, int y, int w, Optional<Direction> value, Consumer<Optional<Direction>> pick, String tip) {
        List<Optional<Direction>> options = new ArrayList<>(List.of(Optional.empty()));
        Arrays.stream(Direction.values()).map(Optional::of).forEach(options::add);
        var dropdown = new KitDropdown<>(() -> theme, FoxKit.POPOVERS, w, 16, options, value,
                d -> d.map(s -> WireLook.text("side." + WireLook.lower(s))).orElseGet(() -> WireLook.text("side.auto")), pick);
        dropdown.setPosition(x, y);
        return side(dropdown, tip);
    }

    private void openPicker() {
        picker = new KitPopover(() -> theme, 9 * WireSlots.CELL, 4 * WireSlots.CELL).title(WireLook.text("picker")).attach(FoxKit.POPOVERS, this);
        picker.add(new WireSlots.Inventory(() -> theme, this::wireOrNone, this::setFilter), 0, 0);
        picker.open(slots, KitPopover.Side.LEFT, width, height);
    }

    private int boxPanel(Box box) {
        labels.clear();
        var nodes = WireLook.members(graph(), box);
        var blocks = WireLook.blocks(graph(), box);
        var y = panelY;
        label(y, "name");
        field("name", sideX + LABEL_W, y, SIDE_W - LABEL_W, box.name(), WireGraph.NAME_LENGTH, name -> {
            edit(WireEdit.rename(box.id(), name));
            stale = true;
        }).setPlaceholder(WireLook.title(graph(), box.withName("")));
        y += ROW + 2;

        if (blocks.size() > 1) {
            label(y + 1, "icon");
            var shown = WireLook.icon(graph(), box).getItem();
            var x = sideX + LABEL_W;

            for (var block : blocks) {
                var icon = WireLook.blockIcon(block);

                if (icon.isEmpty() || x + 20 > sideX + SIDE_W)
                    continue;

                var key = new KitButton(() -> theme, x, y, 20, 20, WireLook.blockName(block), b -> {
                    edit(WireEdit.icon(box.id(), net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(icon.getItem()).toString()));
                    stale = true;
                }) {
                    @Override
                    protected void renderLabel(GuiGraphics g, int color, int yOff) {
                        g.renderItem(icon, getX() + 2, getY() + 1 + yOff);
                    }
                };
                key.setSelected(icon.is(shown));
                key.setTooltip(Tooltip.create(WireLook.blockName(block)));
                addRenderableWidget(key);
                x += 22;
            }

            y += 24;
        }

        labels.add(new Label(sideX, y, nodes.size() == 1 ? WireLook.text("node") : WireLook.text("nodes", nodes.size()), true));
        membersY = y + 12;
        List<Object> rows = memberRows(nodes);
        var most = Math.max(2 * MEMBER_H, (panelBottom - membersY) * (nodes.size() > 1 ? 6 : 10) / 10 / MEMBER_H * MEMBER_H);
        membersH = Math.min(rows.size() * MEMBER_H, most);
        var fit = membersH / MEMBER_H;
        var room = SIDE_W;

        if (rows.size() > fit) {
            room -= KitScrollbar.SMALL_W + 2;
            memberBar = addRenderableWidget(new KitScrollbar(() -> theme, sideX + SIDE_W - KitScrollbar.SMALL_W, membersY, membersH, true, v -> {
                memberScroll = v;
                stale = true;
            }));
            memberBar.setRange(0, rows.size() - fit, 1);
        }

        memberScroll = Mth.clamp(memberScroll, 0, Math.max(0, rows.size() - fit));

        if (memberBar != null)
            memberBar.setValue(memberScroll);

        var show = WireLook.text("show");

        for (var i = 0; i < fit; i++) {
            var rowY = membersY + i * MEMBER_H;

            if (rows.get(memberScroll + i) instanceof NodeRef node)
                side(new KitButton(() -> theme, sideX + room - font.width(show) - 12, rowY + 2, font.width(show) + 12, 16, show, b -> show(node)), "show");
            else if (rows.get(memberScroll + i) instanceof Storage storage)
                side(new KitSwitch(() -> theme, sideX + 20, rowY + 3, WireLook.text("storage"), storage.node.storageNetwork(), on -> {
                    edit(WireEdit.storage(storage.node.id(), on));
                    stale = true;
                }), "storage");
        }

        return membersY + membersH + 6;
    }

    /** The second row of an AE2 interface: what a wire at it means. */
    private record Storage(NodeRef node) {
    }

    private static List<Object> memberRows(List<NodeRef> nodes) {
        List<Object> rows = new ArrayList<>();

        for (var node : nodes) {
            rows.add(node);

            if (WireLook.isInterface(node))
                rows.add(new Storage(node));
        }

        return rows;
    }

    private int groupPanel() {
        labels.clear();
        labels.add(new Label(sideX, panelY + 2, WireLook.text("picked", selected.size()), true));
        var y = panelY + 16;
        label(y, "name");
        field("group", sideX + LABEL_W, y, SIDE_W - LABEL_W, "", WireGraph.NAME_LENGTH, typed -> {
        }).setPlaceholder(WireLook.text("group.hint"));
        y += ROW;
        var button = side(new KitButton(() -> theme, sideX + LABEL_W, y, SIDE_W - LABEL_W, 16, WireLook.text("group"), b -> group()), "group");
        button.setPrimary(true);
        return y + ROW + 2;
    }

    // ---- drawing

    @Override
    public KitScaleBinding scaleBinding() {
        return SCALE;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, theme.backdropFill);
        theme.drawPanel(g, 2, 2, width - 4, height - 4);
        g.drawString(font, title, PAD + 4, PAD + 4, theme.text, false);

        var count = WireLook.text("count", graph().nodes().size(), graph().wires().size());
        var countX = width - PAD - 30 - font.width(count);

        if (countX > delete.getX() + delete.getWidth() + 50)
            g.drawString(font, count, countX, PAD + 4, theme.muted, false);

        g.drawString(font, noteThatFits(sideX - PAD - 16), PAD + 4, height - PAD - 11, theme.muted, false);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        var popover = FoxKit.POPOVERS.open(this) != null;

        // A popover hangs on a widget of the panel, so the panel waits until it is closed.
        if (stale && !popover)
            rebuildWidgets();

        if (theme.glass != FoxKit.PREFS.glass())
            retheme();

        group.active = selected.size() > 1;
        ungroup.active = box() != null && box().nodes().size() > 1;
        delete.active = wire() != null || !selected.isEmpty();
        super.render(g, mouseX, mouseY, partialTick);

        var over = drag == Drag.NONE && !popover;
        var hoverBox = over && chart.inside(mouseX, mouseY) ? chart.boxAt(mouseX, mouseY) : null;
        var hoverWire = over && hoverBox == null && chart.inside(mouseX, mouseY) && chart.portAt(mouseX, mouseY) == null ? chart.wireAt(mouseX, mouseY) : null;
        hotRoute = over ? routeAt(mouseX, mouseY) : -1;
        chart.render(g, over || drag == Drag.CONNECT ? mouseX : -1000, over || drag == Drag.CONNECT ? mouseY : -1000, selected, selectedWire, hotRoute,
                drag == Drag.CONNECT ? wiring : null);

        if (drag == Drag.BAND && dragged)
            band(g, mouseX, mouseY);

        if (graph().boxes().isEmpty())
            empty(g);

        panel(g);
        routes(g, mouseX, mouseY);

        if (hoverBox != null)
            setTooltipForNextRenderPass(about(hoverBox));
        else if (hoverWire != null)
            setTooltipForNextRenderPass(about(hoverWire));
    }

    private void empty(GuiGraphics g) {
        var lines = font.split(WireLook.text("empty"), sideX - 60);
        var y = height / 2 - lines.size() * 5;

        for (var line : lines) {
            g.drawString(font, line, (sideX - font.width(line)) / 2, y, chart.quiet(), false);
            y += 11;
        }
    }

    private void band(GuiGraphics g, int mouseX, int mouseY) {
        int x1 = (int) Math.min(startX, mouseX), x2 = (int) Math.max(startX, mouseX);
        int y1 = (int) Math.min(startY, mouseY), y2 = (int) Math.max(startY, mouseY);
        g.fill(x1, y1, x2, y2, 0x306BD4FF);
        g.renderOutline(x1, y1, x2 - x1, y2 - y1, 0xFF6BD4FF);
    }

    private Component name(int box) {
        var found = graph().boxes().get(box);
        return found == null ? Component.literal("?") : WireLook.title(graph(), found);
    }

    private String between(Wire wire) {
        return name(wire.from()).getString() + " \u2192 " + name(wire.to()).getString();
    }

    private void panel(GuiGraphics g) {
        var wire = wire();

        if (wire == null && selected.isEmpty())
            return;

        for (var label : labels)
            g.drawString(font, label.text, label.x, label.y, label.title ? theme.text : theme.muted, false);

        if (wire != null) {
            var status = WireLook.status(data.status(), wire);
            g.drawString(font, chart.cut(between(wire), SIDE_W), sideX, panelY + 1, theme.text, false);
            var color = status == Status.MOVING ? theme.accentGreen : status == Status.FULL ? theme.accentGold : status == Status.UNLOADED ? theme.error : theme.muted;
            g.drawString(font, chart.cut(WireLook.text("now." + WireLook.lower(status)).getString(), SIDE_W), sideX, panelY + 12, color, false);
        } else if (box() != null) {
            members(g, WireLook.members(graph(), box()));
        }
    }

    private void members(GuiGraphics g, List<NodeRef> nodes) {
        var rows = memberRows(nodes);

        for (var i = 0; i < membersH / MEMBER_H && memberScroll + i < rows.size(); i++) {
            if (!(rows.get(memberScroll + i) instanceof NodeRef node))
                continue;

            var y = membersY + i * MEMBER_H;
            var icon = WireLook.blockIcon(node.block());

            if (!icon.isEmpty())
                g.renderItem(icon, sideX, y + 2);
            else
                g.drawString(font, "?", sideX + 5, y + 6, theme.muted, false);

            var gone = data.unloaded().contains(node.id());
            var text = gone ? WireLook.place(node).getString() + " " + WireLook.text("unloaded").getString() : WireLook.place(node).getString();
            var room = SIDE_W - 20 - font.width(WireLook.text("show")) - 16 - (memberBar == null ? 0 : KitScrollbar.SMALL_W + 2);
            g.drawString(font, chart.cut(text, room), sideX + 20, y + 6, gone ? theme.error : theme.text, false);
        }
    }

    /** The wire of the route row under the mouse, or -1. */
    private int routeAt(double mouseX, double mouseY) {
        if (routesH <= 0 || mouseX < sideX || mouseX >= sideX + SIDE_W - KitScrollbar.SMALL_W - 2 || mouseY < routesY || mouseY >= routesY + routesH)
            return -1;

        var index = (int) (mouseY - routesY + routeScroll) / ROUTE_H;
        var wires = List.copyOf(graph().wires().values());
        return index < wires.size() ? wires.get(index).id() : -1;
    }

    private void routes(GuiGraphics g, int mouseX, int mouseY) {
        if (routesH <= 0)
            return;

        routeBar.setRange(0, Math.max(0, graph().wires().size() * ROUTE_H - routesH), ROUTE_H);
        routeScroll = routeBar.value();
        g.drawString(font, WireLook.text("routes"), sideX, routesY - 11, theme.text, false);
        var w = SIDE_W - KitScrollbar.SMALL_W - 3;
        theme.drawInsetFrame(g, sideX, routesY, w, routesH, theme.wellBg);
        g.enableScissor(sideX, routesY, sideX + w, routesY + routesH);

        if (graph().wires().isEmpty())
            g.drawString(font, chart.cut(WireLook.text("routes.none").getString(), w - 8), sideX + 4, routesY + 6, theme.rowMuted, false);

        var y = routesY - routeScroll;

        for (var wire : graph().wires().values()) {
            if (y + ROUTE_H > routesY && y < routesY + routesH) {
                var on = wire.id() == selectedWire;
                var status = WireLook.status(data.status(), wire);
                theme.drawRow(g, sideX, y, w, ROUTE_H - 1, wire.id() == hotRoute, on);
                g.fill(sideX, y, sideX + 3, y + ROUTE_H - 1, chart.color(wire.kind()));
                g.drawString(font, chart.cut(between(wire), w - 10), sideX + 7, y + 3, on ? theme.rowSelText : theme.rowText, false);
                g.drawString(font, chart.cut(line(wire, status), w - 10), sideX + 7, y + 13,
                        on ? theme.rowSelText : chart.rowColor(status), false);
            }

            y += ROUTE_H;
        }

        g.disableScissor();
    }

    /** What a route carries and how, on one line; what is wrong with it comes first. */
    private static String line(Wire wire, Status status) {
        var text = new StringBuilder();

        if (WireLook.speaks(status))
            text.append(WireLook.text("status." + WireLook.lower(status)).getString()).append(" \u00b7 ");

        text.append(WireLook.what(wire).getString());

        if (wire.keep() > 0)
            text.append(" \u00b7 ").append(WireLook.text("route.keep", wire.keep()).getString());

        if (wire.priority() != 0)
            text.append(" \u00b7 ").append(WireLook.text("route.priority", wire.priority()).getString());

        return text.toString();
    }

    private List<FormattedCharSequence> about(Box box) {
        List<Component> lines = new ArrayList<>(List.of(WireLook.title(graph(), box)));
        var nodes = WireLook.members(graph(), box);
        nodes.stream().limit(8).forEach(n -> lines.add(Component.empty().append(WireLook.blockName(n.block())).append(" \u00b7 ").append(WireLook.place(n))
                .withStyle(data.unloaded().contains(n.id()) ? ChatFormatting.RED : ChatFormatting.GRAY)));

        if (nodes.size() > 8)
            lines.add(WireLook.text("more", nodes.size() - 8).withStyle(ChatFormatting.DARK_GRAY));

        return lines.stream().map(Component::getVisualOrderText).toList();
    }

    private List<FormattedCharSequence> about(Wire wire) {
        List<Component> lines = new ArrayList<>(List.of(Component.literal(between(wire))));
        var status = WireLook.status(data.status(), wire);
        lines.add(Component.literal(line(wire, Status.IDLE)).withStyle(ChatFormatting.GRAY));

        if (wire.filter().size() > 1)
            lines.add(Component.literal(WireLook.joined(wire.kind(), wire.filter(), 5)).withStyle(ChatFormatting.GRAY));

        lines.add(WireLook.text("now." + WireLook.lower(status)).withStyle(ChatFormatting.GRAY));
        return lines.stream().map(Component::getVisualOrderText).toList();
    }

    // ---- input

    private boolean typing() {
        return fields.values().stream().anyMatch(f -> f.box.isFocused());
    }

    /** Takes over what was typed, except in the field at that place. */
    private void commit(double mouseX, double mouseY) {
        for (var field : List.copyOf(fields.values())) {
            if (!field.box.isFocused() || field.box.isMouseOver(mouseX, mouseY))
                continue;

            field.box.setFocused(false);

            // A half-typed filter entry is only taken with Enter or the button beside it.
            if (!field.name.equals("filter"))
                commit(field);
        }
    }

    private void commit(Field field) {
        var typed = field.box.getValue();

        if (field.name.equals("filter") || !typed.equals(field.before)) {
            fields.put(field.name, new Field(field.name, field.box, typed, field.commit));
            field.commit.accept(typed);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        commit(mouseX, mouseY);

        if (chart.inside(mouseX, mouseY)) {
            setFocused(null);

            if (drag == Drag.NONE)
                press(mouseX, mouseY, button);

            return true;
        }

        var route = routeAt(mouseX, mouseY);

        if (route >= 0 && button == 0) {
            selectWire(route);
            return true;
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void press(double mouseX, double mouseY, int button) {
        startX = lastX = mouseX;
        startY = lastY = mouseY;
        dragButton = button;
        dragged = false;

        if (button == 1 || button == 2) {
            drag = Drag.PAN;
            return;
        }

        if (button != 0)
            return;

        var port = chart.portAt(mouseX, mouseY);
        var box = chart.boxAt(mouseX, mouseY);

        if (port != null) {
            wiring = port;
            drag = Drag.CONNECT;
        } else if (box != null) {
            pressBox(box);
        } else {
            var wire = chart.wireAt(mouseX, mouseY);

            if (wire != null) {
                selectWire(wire.id());
                return;
            }

            if (!shift())
                selectBoxes(List.of());

            drag = Drag.BAND;
        }
    }

    private void pressBox(Box box) {
        if (shift()) {
            List<Integer> ids = new ArrayList<>(selected);

            if (!ids.remove((Integer) box.id()))
                ids.add(box.id());

            selectBoxes(ids);
            return;
        }

        if (!selected.contains(box.id()))
            selectBoxes(List.of(box.id()));

        drag = Drag.MOVE;
    }

    private void dragTo(double mouseX, double mouseY) {
        // A hand that shakes while clicking does not move the box.
        if (!dragged && Math.hypot(mouseX - startX, mouseY - startY) < 3)
            return;

        dragged = true;

        if (drag == Drag.PAN) {
            chart.pan(mouseX - lastX, mouseY - lastY);
        } else if (drag == Drag.MOVE) {
            chart.moving = Set.copyOf(selected);
            chart.moveX = chart.chartX(mouseX) - chart.chartX(startX);
            chart.moveY = chart.chartY(mouseY) - chart.chartY(startY);
        }

        lastX = mouseX;
        lastY = mouseY;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (drag == Drag.NONE)
            return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);

        dragTo(mouseX, mouseY);
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (drag == Drag.NONE)
            return super.mouseReleased(mouseX, mouseY, button);

        if (button != dragButton)
            return true;

        dragTo(mouseX, mouseY);
        var was = drag;
        var from = wiring;
        stopDrag();

        if (was == Drag.CONNECT && from != null) {
            // The box may have changed or gone while the line was pulled.
            var source = graph().boxes().get(from.id());
            var target = chart.inside(mouseX, mouseY) ? chart.boxAt(mouseX, mouseY) : null;

            if (source != null && target != null && target.id() != source.id())
                connect(source, target);
        } else if (was == Drag.BAND && dragged) {
            Set<Integer> ids = new LinkedHashSet<>(selected);
            ids.addAll(chart.boxesIn(startX, startY, mouseX, mouseY));
            selectBoxes(List.copyOf(ids));
        } else if (was == Drag.MOVE && dragged) {
            for (var id : List.copyOf(selected)) {
                var box = graph().boxes().get(id);

                if (box != null)
                    edit(WireEdit.move(id, (int) Math.round(box.x() + chart.moveX), (int) Math.round(box.y() + chart.moveY)));
            }

            builtFrom = source();
        }

        return true;
    }

    private void stopDrag() {
        drag = Drag.NONE;
        wiring = null;
        chart.moving = Set.of();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (chart.inside(mouseX, mouseY)) {
            if (drag == Drag.NONE && scrollY != 0)
                chart.zoom(scrollY > 0 ? 1 : -1, mouseX, mouseY);

            return true;
        }

        if (routeBar != null && mouseX >= sideX && mouseY >= routesY)
            return routeBar.scroll(scrollY);

        if (memberBar != null && mouseX >= sideX && mouseY >= membersY && mouseY < membersY + membersH)
            return memberBar.scroll(scrollY);

        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        var typing = fields.values().stream().filter(f -> f.box.isFocused()).findFirst().orElse(null);

        if (typing != null) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                // Enter in the group's name makes the group.
                if (typing.name.equals("group"))
                    group();
                else
                    commit(typing);
            } else if (key == GLFW.GLFW_KEY_ESCAPE) {
                typing.box.setValue(typing.before);
                setFocused(null);
            } else {
                super.keyPressed(key, scan, modifiers);
            }

            return true;
        }

        if (key == GLFW.GLFW_KEY_ESCAPE && drag != Drag.NONE) {
            stopDrag();
            return true;
        }

        if (key == GLFW.GLFW_KEY_G) {
            group();
            return true;
        }

        if (key == GLFW.GLFW_KEY_DELETE) {
            delete();
            return true;
        }

        if (minecraft.options.keyInventory.matches(key, scan)) {
            onClose();
            return true;
        }

        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public void tick() {
        // Not while something is held: the answer could take it out of the player's hand.
        if (++ticks % 20 == 0 && drag == Drag.NONE && connected()) {
            PacketDistributor.sendToServer(new WireNetwork.Request(false));
            awaiting++;
        }
    }

    @Override
    public void onClose() {
        commit(-1, -1);
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- hooks for client/dev/WiresShot

    /** Stands in for a held Shift: that is asked of the real keyboard, which a check cannot press. */
    public static boolean devShift;

    private static boolean shift() {
        return devShift || hasShiftDown();
    }

    public WireSnapshot devData() {
        return data;
    }

    public Set<Integer> devSelected() {
        return selected;
    }

    public int devWire() {
        return selectedWire;
    }

    public int devHot() {
        return hotRoute;
    }

    public KitDisplayMenu devDisplay() {
        return display;
    }

    public KitEditBox devField(String name) {
        return fields.get(name).box;
    }

    public AbstractWidget devSlots() {
        return slots;
    }

    public AbstractWidget devFromSide() {
        return fromSide;
    }

    public @Nullable KitPopover devPicker() {
        return picker;
    }

    /** The middle of a box, or its right port. */
    public double[] devBox(int id, boolean port) {
        var box = graph().boxes().get(id);
        return new double[] { chart.screenX(box.x() + (port ? WireChart.BOX_W : WireChart.BOX_W / 2.0)), chart.screenY(box.y() + WireChart.BOX_H / 2.0) };
    }

    public double @Nullable [] devLabel(int wire) {
        return chart.labelAt(wire);
    }

    public double[] devRoute(int row) {
        return new double[] { sideX + 40, routesY + row * ROUTE_H + 8 - routeScroll };
    }

    /** x, y, width, height of what is drawn without a widget: the chart and the routes. */
    public List<int[]> devAreas() {
        List<int[]> areas = new ArrayList<>(List.of(new int[] { PAD + 4, BAR, sideX - PAD - 12, height - BAR - NOTE_H - PAD }));

        if (routesH > 0)
            areas.add(new int[] { sideX, routesY - 11, SIDE_W - KitScrollbar.SMALL_W - 2, routesH + 11 });

        return areas;
    }

    /** Labels of the side panel that run into a widget or out of the panel. */
    public List<String> devLabelsCut() {
        List<String> wrong = new ArrayList<>();

        if (wire() == null && selected.isEmpty())
            return wrong;

        for (var label : labels) {
            var right = label.x + font.width(label.text);

            if (right > sideX + SIDE_W)
                wrong.add(label.text.getString() + " leaves the panel");

            for (var child : children())
                if (child instanceof AbstractWidget w && w.visible && label.x < w.getX() + w.getWidth() && right > w.getX() && label.y < w.getY() + w.getHeight()
                        && label.y + 8 > w.getY())
                    wrong.add(label.text.getString() + " under " + w.getMessage().getString());
        }

        return wrong;
    }

    /** The bottom line. Where it is too long (large GUI scales) whole sentences go before any letters do. */
    private String noteThatFits(int width) {
        var text = note.getString();
        while (font.width(text) > width) {
            int end = text.lastIndexOf(". ");
            if (end < 0) return chart.cut(text, width);

            text = text.substring(0, end + 1);
        }

        return text;
    }
}
