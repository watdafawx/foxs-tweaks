package dev.watdafawx.foxstweaks.client.wires;

import java.util.stream.IntStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.client.FoxsTweaksKeys;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.wires.Box;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.LinkState;
import dev.watdafawx.foxstweaks.wires.Linked;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.Split;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireEdit;
import dev.watdafawx.foxstweaks.wires.WireGraph;
import dev.watdafawx.foxstweaks.wires.WireManage;
import dev.watdafawx.foxstweaks.wires.WireNetwork;
import dev.watdafawx.foxstweaks.wires.WireSnapshot;
import dev.watdafawx.foxstweaks.wires.node.WireNodes;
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
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * One network's wiring, for everyone who may edit it, in a window over the world whose corner the player drags. The overview shows every box
 * and which feeds which; a click on a box shows that one with its wires. The side panel holds one thing at a time: a wire, a box, or else the
 * network itself with what is stuck in it. Every change is made here at once and
 * sent to the server, whose next snapshot, also after a change of someone else, replaces what is shown.
 */
public final class WiresScreen extends Screen implements KitScaled {
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen(FoxKit.PREFS, "wires", 556, 280);
    /** The smallest window; where the screen itself is smaller, so is the window. */
    static final int MIN_W = 440, MIN_H = 240;
    private static final int PAD = 6, SIDE_W = 152, NOTE_H = 13, ROW = 18, TROUBLE_H = 24, MEMBER_H = 20, GRIP = 10;
    /** How long an unanswered change keeps older snapshots off the screen. */
    private static final int ANSWER_TICKS = 60;

    private enum Drag {
        NONE, PAN, BAND, MOVE, CONNECT, SCROLL
    }

    /** A text field and what happens with it once the player is done typing. */
    private record Field(String name, KitEditBox box, String before, Consumer<String> commit) {
    }

    /** The other end of a new wire is being chosen on the overview. {@code in}: the wire comes from there. */
    private record Pick(int box, boolean in) {
    }

    /** Kept while the game runs, like the view. */
    private static boolean showAll;

    private final WireChart chart = new WireChart();
    private final WireFocus focusView = new WireFocus(chart);
    private final Map<String, Field> fields = new HashMap<>();
    private final Set<Integer> selected = new LinkedHashSet<>();
    private GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    private WireSnapshot data;
    private Component note = WireLook.text("note.start");
    /** The box shown up close, or -1 for the overview. */
    private int focus = -1;
    private int selectedWire = -1, hotTrouble = -1;
    private @Nullable Pick picking;
    /** Where the boxes were that Tidy took from their place. */
    private Map<Integer, int[]> untidy = Map.of();
    /** Counts the changes sent, over all charts: the server never takes a number back. */
    private static int sent;
    /** Snapshots older than this change are not shown. */
    private int waitFor;
    private int ticks, lastSent = -ANSWER_TICKS;
    /** Came in while the mouse held something. */
    private @Nullable WireSnapshot held;
    /** The network to ask for, or null while the server makes one. */
    private @Nullable UUID wanted;
    private final WireNetPanel netPanel = new WireNetPanel(this);
    private final WireNetTabs tabs = new WireNetTabs(this);
    private KitButton framesButton;
    private @Nullable KitButton alarmButton;
    /** Buttons that lie on the chart. */
    private final List<KitButton> chartButtons = new ArrayList<>();
    private int left, top, w, h;
    /** Where a drag of the window's corner began: mouse, width and height. Null when not dragging. */
    private double @Nullable [] grip;
    private List<Wire> troubles = List.of();

    private Drag drag = Drag.NONE;
    private int dragButton;
    private double startX, startY, lastX, lastY;
    private boolean dragged;
    private @Nullable Box wiring, pressed;
    private int scrolling;

    private KitDisplayMenu display;
    private KitScrollbar troubleBar, memberBar;
    private KitDropdown<Optional<Direction>> fromSide;
    private KitDropdown<Kind> kindChoice;
    private KitButton reverseKey, anotherKey;
    private List<KitButton> levelKeys = List.of();
    private KitSwitch craftSwitch;
    private final WireLevels levels = new WireLevels(this);
    private WireSlots.Filter slots;
    private KitPopover picker;
    private int sideX, panelY, panelBottom, chartX, chartW, chartH, membersY, membersH, troubleY, troubleH, memberScroll;
    /** Row height of the wire panel: lower where the screen is. */
    private int row = ROW;
    /** What the side panel was built from; it is built again only when that changed. */
    private Object builtFrom;
    private boolean stale;

    WiresScreen(WireSnapshot data) {
        super(WireLook.text("title"));
        this.data = data;
        wanted = data.info().id();
        chart.data(data);
        findTroubles();
    }

    // ---- data

    void update(WireSnapshot snapshot) {
        // It could take what the mouse holds out of the player's hand.
        if (drag != Drag.NONE) {
            held = snapshot;
            return;
        }

        // Taken before the server saw the newest change here: showing it would undo that for a moment.
        if (snapshot.ack() < waitFor && ticks - lastSent < ANSWER_TICKS)
            return;

        if (!snapshot.info().id().equals(data.info().id())) {
            enter(snapshot);
            return;
        }

        // Idle only says that the engine has not looked yet since the last change. What was true before still is, or every
        // edit would make all problems blink.
        for (var wire : snapshot.graph().wires().values())
            if (snapshot.status().get(wire.id()) == Status.IDLE && wire.equals(graph().wires().get(wire.id())) && data.status().containsKey(wire.id()))
                snapshot.status().put(wire.id(), data.status().get(wire.id()));

        var first = graph().boxes().isEmpty();
        data = snapshot;
        chart.data(snapshot);
        findTroubles();

        // Nothing was there to look at, so the view is nowhere in particular.
        if (first)
            chart.fit();

        selected.retainAll(graph().boxes().keySet());

        if (picking != null && !graph().boxes().containsKey(picking.box))
            picking = null;

        if (focus >= 0 && !graph().boxes().containsKey(focus))
            focus = -1;

        if (!graph().wires().containsKey(selectedWire))
            selectedWire = -1;

        if (!source().equals(builtFrom))
            stale = true;
    }

    /** Shows another network: chosen, just made, or because the last one is out of reach. */
    private void enter(WireSnapshot snapshot) {
        var made = wanted == null;
        data = snapshot;
        wanted = snapshot.info().id();
        chart.data(snapshot);
        chart.fit();
        findTroubles();
        untidy = Map.of();
        var popover = FoxKit.POPOVERS.open(this);

        if (popover != null)
            popover.close();

        toOverview();

        if (made) {
            netPanel.open(WireNetPanel.Tab.NETWORK);
            note = WireLook.text("note.network_made");
        }
    }

    WireSnapshot data() {
        return data;
    }

    WireLevels levels() {
        return levels;
    }

    WireChart chart() {
        return chart;
    }

    /** The player's networks changed: one more, one less, another name. */
    void networksChanged() {
        stale = true;
    }

    GuiKitTheme theme() {
        return theme;
    }

    UUID me() {
        return minecraft.player.getUUID();
    }

    String cut(String text, int room) {
        return chart.cut(text, room);
    }

    void rebuild() {
        stale = true;
    }

    void clearNote() {
        note = startNote();
    }

    void notice(Component text) {
        note = text;
    }

    void boxes(UUID network, Map<Integer, Linked> boxes) {
        netPanel.boxes(network, boxes);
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

    private boolean overview() {
        return focus < 0 || picking != null;
    }

    private Object source() {
        return List.of(focus, picking == null ? "" : picking, data.info().name(), data.info().color(), WiresClient.networks(), showsNetwork() ? List.of(data.info(), netPanel.state()) : shown());
    }

    /** Whenever nothing on the chart is chosen, the side panel is about the network. */
    private boolean showsNetwork() {
        return wire() == null && selected.isEmpty();
    }

    private Object shown() {
        var wire = wire();
        var box = box();

        if (wire != null)
            return List.of(wire, data.info().tier(), graph().boxes().get(wire.from()), graph().boxes().get(wire.to()));

        if (box != null) {
            var nodes = WireLook.members(graph(), box);
            var linked = WireLook.linked(graph(), box);
            return List.of(box, nodes, nodes.stream().map(n -> data.unloaded().contains(n.id())).toList(), linked == null ? "" : linked);
        }

        return List.copyOf(selected);
    }

    private boolean connected() {
        return minecraft != null && minecraft.getConnection() != null && minecraft.getConnection().hasChannel(WireNetwork.Edit.TYPE);
    }

    /** Applies a change here and on the server. */
    void edit(WireEdit edit) {
        edit.apply(graph());
        chart.data(data);
        findTroubles();
        send(edit);
    }

    /** Only asks the server for a change. */
    private void send(WireEdit edit) {
        if (!connected())
            return;

        PacketDistributor.sendToServer(new WireNetwork.Edit(data.info().id(), number(), edit));
    }

    /** For the next change: what the server sends from before it is not shown. */
    private int number() {
        lastSent = ticks;
        waitFor = ++sent;
        return sent;
    }

    /** Asks the server to change the network itself; the answer is a snapshot, and a message when it refuses. */
    void manage(WireManage.Op op, String text, @Nullable UUID other, boolean on) {
        if (!connected())
            return;

        // Asking for the old one before the new one is here would go back to it.
        if (op == WireManage.Op.CREATE)
            wanted = null;

        PacketDistributor.sendToServer(new WireNetwork.Manage(data.info().id(), number(), op, text, Optional.ofNullable(other), on));
    }

    void switchTo(UUID network) {
        if (!connected() || network.equals(data.info().id()))
            return;

        wanted = network;
        PacketDistributor.sendToServer(new WireNetwork.Request(WireNetwork.Look.KEEP, Optional.of(network), number()));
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
        return new Wire(w.id(), w.from(), w.to(), kind, filter, deny, keep, priority, w.split(), w.enabled(), w.fromSide(), w.toSide(), w.upgrade(), kind == w.kind() ? w.craft() : 0, w.boost());
    }

    private static Wire with(Wire w, Split split, boolean enabled, Optional<Direction> fromSide, Optional<Direction> toSide) {
        return new Wire(w.id(), w.from(), w.to(), w.kind(), w.filter(), w.deny(), w.keep(), w.priority(), split, enabled, fromSide, toSide, w.upgrade(), w.craft(), w.boost());
    }

    private void setFilter(List<String> filter) {
        setWire(w -> with(w, w.kind(), filter, w.deny(), w.keep(), w.priority()));
    }

    private void selectWire(int id) {
        select(focus < 0 ? List.of() : List.of(focus), id);
    }

    private void selectBoxes(List<Integer> ids) {
        select(ids, -1);
    }

    private void select(List<Integer> boxes, int wire) {
        selected.clear();
        selected.addAll(boxes);
        selectedWire = wire;
        memberScroll = 0;
        netPanel.calm();
        note = startNote();
        stale = true;
    }

    private Component startNote() {
        return WireLook.text(focus < 0 ? "note.start" : "note.focus");
    }

    private void focusOn(int box) {
        focus = box;
        picking = null;
        selectBoxes(List.of(box));
    }

    /** Shows a wire where it can be read: up close at one of its ends. */
    private void openWire(Wire wire) {
        if (focus != wire.from() && focus != wire.to())
            focus = wire.from();

        picking = null;
        selectWire(wire.id());
    }

    private void toOverview() {
        focus = -1;
        picking = null;
        selectBoxes(List.of());
    }

    private void pick(boolean in) {
        picking = new Pick(focus, in);
        selectWire(-1);
        note = WireLook.text("note.pick");
    }

    private void toggle(Box box) {
        List<Integer> ids = new ArrayList<>(selected);

        if (!ids.remove((Integer) box.id()))
            ids.add(box.id());

        selectBoxes(ids);
    }

    // ---- actions

    private void group() {
        if (selected.size() < 2)
            return;

        // Boxes of another network are not this one's to group.
        var parts = selected.stream().map(graph().boxes()::get).filter(b -> b.remote().isEmpty()).toList();

        if (parts.size() < 2) {
            note = WireLook.text("note.group_linked");
            return;
        }

        var typed = fields.containsKey("group") ? fields.get("group").box.getValue().strip() : "";
        var name = !typed.isEmpty() ? typed : parts.stream().map(Box::name).filter(n -> !n.isEmpty()).findFirst().orElse("");
        var node = parts.getFirst().nodes().getFirst();
        var before = graph().wires().size();
        edit(WireEdit.group(List.copyOf(selected), name));
        var merged = graph().boxOf(node);

        if (merged != null) {
            if (focus >= 0 && !graph().boxes().containsKey(focus))
                focus = merged.id();

            selectBoxes(List.of(focus >= 0 ? focus : merged.id()));
        }

        note = WireLook.text(graph().wires().size() < before ? "note.grouped_wires" : "note.grouped");
    }

    private void ungroup() {
        var box = box();

        if (box == null || box.nodes().size() < 2)
            return;

        edit(WireEdit.ungroup(box.id()));
        toOverview();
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

    private void reverse(List<Integer> wires) {
        if (!graph().canReverse(wires)) {
            note = WireLook.text("note.reverse_taken");
            return;
        }

        var crafts = wires.stream().map(graph().wires()::get).anyMatch(w -> w.craft() > 0);
        edit(WireEdit.reverse(wires));
        note = WireLook.text(crafts ? "note.reversed_craft" : "note.reversed");
        stale = true;
    }

    private void connect(Box from, Box to) {
        for (var end : List.of(from, to)) {
            var linked = WireLook.linked(graph(), end);

            if (linked != null && (linked.state() != LinkState.OK || !linked.access())) {
                note = WireLook.text(linked.access() ? "link." + WireLook.lower(linked.state()) : "note.not_yours", linked.networkName());
                return;
            }
        }

        // A second pull between the same boxes means another kind: the first route is there already.
        for (var kind : Kind.usable()) {
            if (route(from, to, kind) != null)
                continue;

            edit(WireEdit.connect(from.id(), to.id(), kind));
            var made = route(from, to, kind);

            if (made != null) {
                if (focus >= 0)
                    openWire(made);
                else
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

    /** Every box goes where the flow puts it, those the player moved too; pressed again, those go back. */
    private void tidy() {
        if (!untidy.isEmpty()) {
            untidy.forEach((id, at) -> edit(WireEdit.move(id, at[0], at[1])));
            untidy = Map.of();
            note = WireLook.text("note.untidied");
        } else {
            Map<Integer, int[]> before = new HashMap<>();
            graph().boxes().values().stream().filter(WireGraph::placedByHand).forEach(b -> before.put(b.id(), new int[] { b.x(), b.y() }));
            before.keySet().forEach(id -> edit(WireEdit.move(id, WireGraph.NOWHERE, WireGraph.NOWHERE)));
            untidy = before;
            note = WireLook.text(before.isEmpty() ? "note.tidy_already" : "note.tidied");
        }

        chart.fit();
        stale = true;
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
            note = WireLook.text("note.no_" + WireLook.lower(wire.kind()), typed.strip());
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
        chartButtons.clear();
        stale = false;
        builtFrom = source();
        troubleBar = memberBar = null;
        fromSide = null;
        slots = null;
        picker = null;

        w = Math.min(Math.max(ClientConfig.WIRES_CHART_WIDTH.get(), MIN_W), width - 4);
        h = Math.min(Math.max(ClientConfig.WIRES_CHART_HEIGHT.get(), MIN_H), height - 4);
        left = (width - w) / 2;
        top = (height - h) / 2;
        // A low window gives its spare pixels to the panel, which needs them.
        panelY = top + (h < 250 ? 26 : 28);
        panelBottom = top + h - 5;
        sideX = left + w - PAD - SIDE_W;
        chartX = left + PAD;
        chartW = sideX - PAD - chartX;
        chartH = top + h - PAD - NOTE_H - panelY;
        chart.area(chartX, panelY, chartW, chartH);
        focusView.area(chartX, panelY, chartW, chartH);
        chart.all = showAll;

        var right = left + w - PAD - 16;
        display = new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, () -> theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode);
            retheme();
        }, SCALE);
        addRenderableWidget(display.trigger(right, top + PAD, 16));
        framesButton = icon(right - 18, top + PAD, this::framesIcon, b -> {
            note = WiresClient.nextFrames();
            framesTip();
        });
        framesTip();
        alarmButton = addRenderableWidget(new KitButton(() -> theme, right - 18 - 30, top + PAD, 28, 16, WireLook.text("alarm"), b -> nextTrouble()) {
            @Override
            protected void renderLabel(GuiGraphics g, int color, int yOff) {
                var worst = troubles.stream().anyMatch(w -> WireLook.status(data.status(), w) != Status.FULL) ? Status.PAUSED : Status.FULL;
                WireChart.mark(g, getX() + 8, getY() + 7 + yOff, WireChart.color(worst));
                g.drawString(font, troubles.size() > 9 ? "9+" : Integer.toString(troubles.size()), getX() + 15, getY() + 4 + yOff, color, false);
            }
        });
        showAlarm();
        // The place of the alarm is kept free, or the tabs would jump whenever something gets stuck.
        tabs.build(chartX, top + PAD, right - 18 - 30 - 6 - chartX, WiresClient.networks(), data.info());

        if (picking != null) {
            onChart("cancel", this::cancelPick);
        } else if (overview()) {
            onChart(untidy.isEmpty() ? "tidy" : "untidy", this::tidy);
            onChart("show_all", () -> {
                showAll = !showAll;
                stale = true;
            }).setSelected(showAll);
            onChart("fit", chart::fit);
        } else {
            onChart("back", this::toOverview);
        }

        membersH = troubleH = 0;

        labels.clear();
        dividers.clear();

        if (showsNetwork())
            netPanel.build(sideX, panelY, panelBottom, SIDE_W);
        else if (wire() != null)
            wirePanel(wire());
        else if (box() != null)
            boxPanel(box());
        else
            groupPanel();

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

    /** A small button with an item instead of text. */
    private KitButton icon(int x, int y, Supplier<ItemStack> item, Consumer<KitButton> action) {
        return addRenderableWidget(new KitButton(() -> theme, x, y, 16, 16, Component.empty(), b -> action.accept((KitButton) b)) {
            @Override
            protected void renderLabel(GuiGraphics g, int color, int yOff) {
                g.pose().pushPose();
                g.pose().translate(getX() + 2, getY() + 1 + yOff, 0);
                g.pose().scale(0.75F, 0.75F, 1);
                g.renderItem(item.get(), 0, 0);
                g.pose().popPose();
            }
        });
    }

    /** An open eye shows frames, a closed one does not, the tool only while it is in hand. */
    private ItemStack framesIcon() {
        return switch (WiresClient.frames()) {
            case ALWAYS -> new ItemStack(Items.ENDER_EYE);
            case HOLDING -> new ItemStack(WireNodes.WIRE_TOOL_ITEM.get());
            case NEVER -> new ItemStack(Items.ENDER_PEARL);
        };
    }

    private void framesTip() {
        var tip = Component.empty().append(WiresClient.framesText()).append("\n").append(WireLook.text("frames.tip").withStyle(ChatFormatting.GRAY));

        if (!FoxsTweaksKeys.WIRE_FRAMES.isUnbound())
            tip.append("\n").append(WireLook.text("frames.key", FoxsTweaksKeys.WIRE_FRAMES.getTranslatedKeyMessage()).withStyle(ChatFormatting.GRAY));

        framesButton.setMessage(WiresClient.framesText());
        framesButton.setTooltip(Tooltip.create(tip));
    }

    /** The next one from the left in the bottom left corner of the chart. */
    private KitButton onChart(String key, Runnable action) {
        var label = WireLook.text(key);
        var last = chartButtons.isEmpty() ? null : chartButtons.getLast();
        var button = new KitButton(() -> theme, last == null ? chartX + 4 : last.getX() + last.getWidth() + 1, panelY + chartH - 20, font.width(label) + 10, 16, label,
                b -> action.run());
        button.setTooltip(tip(key));
        chartButtons.add(button);
        return addRenderableWidget(button);
    }

    private void cancelPick() {
        picking = null;
        selectWire(-1);
    }

    static Tooltip tip(String key) {
        return Tooltip.create(WireLook.text(key + ".tip"));
    }

    <T extends AbstractWidget> T side(T widget, @Nullable String tip) {
        if (tip != null)
            widget.setTooltip(tip(tip));

        return addRenderableWidget(widget);
    }

    KitEditBox field(String name, int x, int y, int w, String value, int length, Consumer<String> commit) {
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
    /** Where the panel is cut into groups. */
    private final List<Integer> dividers = new ArrayList<>();
    /** The two ends of a wire have a line each. */
    private boolean tallHead;

    void label(int x, int y, Component text, boolean title) {
        labels.add(new Label(x, y, text, title));
    }

    private void label(int y, String key) {
        labels.add(new Label(sideX, y + 5, WireLook.text(key), false));
    }

    private static final int LABEL_W = 44;

    /** Room for the list of what is stuck, which the network's panel leaves free. */
    void troubleArea(int y, int bottom) {
        troubleY = y;
        troubleH = (bottom - y) / TROUBLE_H * TROUBLE_H;

        if (troubleH > 0)
            troubleBar = addRenderableWidget(new KitScrollbar(() -> theme, sideX + SIDE_W - KitScrollbar.SMALL_W, troubleY, troubleH - 2, true, v -> {
            }));
    }

    private void showAlarm() {
        if (alarmButton == null)
            return;

        alarmButton.visible = !troubles.isEmpty();
        alarmButton.setTooltip(Tooltip.create(WireLook.text(troubles.size() == 1 ? "alarm.one" : "alarm.tip", troubles.size())));
    }

    /** Goes through what is stuck, one click after the other. */
    private void nextTrouble() {
        if (troubles.isEmpty())
            return;

        var at = -1;

        for (var i = 0; i < troubles.size(); i++)
            if (troubles.get(i).id() == selectedWire)
                at = i;

        openWire(troubles.get((at + 1) % troubles.size()));
    }

    /** How the panel of a wire fits into the window: a lower one gives these up one after the other, see {@link #fit}. */
    private record Fit(int filterRows, boolean says, boolean tall, int gap) {
    }

    private static final List<Fit> FITS = List.of(new Fit(2, true, true, 4), new Fit(1, true, true, 4), new Fit(1, false, true, 4),
            new Fit(1, false, false, 4), new Fit(1, false, false, 1), new Fit(1, false, false, 0));

    private Fit fit(Wire wire, boolean crafts) {
        var room = panelBottom - panelY;

        for (var fit : FITS)
            for (row = 20; row >= 16; row--) {
                var filter = wire.kind().filterable() ? 2 * row + fit.filterRows * WireSlots.CELL + 2 : 0;
                // Head, kind, speed, keep, craft, three rows of routing, the bottom row and the gaps.
                var high = (fit.tall ? 32 : 22) + row + Math.max(18, row) + (fit.says ? 11 : 0) + filter + row + (crafts ? row : 0) + 3 * row + 16 + 3 * fit.gap;

                if (high <= room)
                    return fit;
            }

        row = 16;
        return FITS.getLast();
    }

    private void wirePanel(Wire wire) {
        labels.clear();
        var crafts = WireLook.canCraft(graph(), wire) || wire.craft() > 0;
        var fit = wire.kind().moves() ? fit(wire, crafts) : FITS.getFirst();

        if (!wire.kind().moves())
            row = ROW;

        final int ROW = row;
        tallHead = fit.tall;
        var x = sideX + LABEL_W;
        var w = SIDE_W - LABEL_W;
        var home = focus >= 0 ? focus : wire.from();
        side(new KitButton(() -> theme, sideX, panelY + 1, 16, 16, Component.literal("\u2190 ").append(name(home)), b -> focusOn(home)) {
            @Override
            protected void renderLabel(GuiGraphics g, int color, int yOff) {
                g.drawString(font, "\u2190", getX() + (width - font.width("\u2190")) / 2 + 1, getY() + 4 + yOff, color, false);
            }
        }, "back_to_box");
        // The ends and the status line are drawn in render: they change without a new panel.
        var y = panelY + (fit.tall ? 32 : 22);
        label(y, "carries");

        // What has a filter can be told apart by it, so it may have another wire for other sides.
        var twin = wire.kind().filterable() ? 18 : 0;
        var kinds = new KitDropdown<>(() -> theme, FoxKit.POPOVERS, w - twin, 16, Kind.usable(), wire.kind(), k -> WireLook.text("kind." + WireLook.lower(k)), kind -> {
            var from = graph().boxes().get(wire.from());
            var taken = route(from, graph().boxes().get(wire.to()), kind);

            if (taken != null && taken.id() != wire.id())
                note = WireLook.text("note.kind_taken");
            else if (taken == null && (!wire.filter().isEmpty() || wire.deny() || wire.keep() > 0 || wire.craft() > 0))
                // Later: the list it was picked from is still open.
                minecraft.tell(() -> confirmKind(kind));
            else if (taken == null)
                changeKind(kind);

            stale = true;
        });
        kinds.setPosition(x, y);
        kindChoice = side(kinds, "carries");

        if (twin > 0)
            anotherKey = side(new KitButton(() -> theme, sideX + SIDE_W - 16, y, 16, 16, Component.literal("+"), b -> another(wire)), "another");

        levelKeys = List.of();
        y += ROW;

        // A signal is there or not, souls are used up: no amounts, no sharing out.
        if (!wire.kind().moves()) {
            var souls = wire.kind() == Kind.SOUL;

            if (souls) {
                label(y, "boost");
                side(new KitSegmentedControl(() -> theme, x, y, w, 16, IntStream.rangeClosed(1, Wire.MAX_BOOST).mapToObj(n -> (Component) Component.literal(Integer.toString(n))).toList(),
                        wire.boost() - 1, i -> setWire(v -> v.withBoost(i + 1))), "boost");
                y += ROW;
                var cost = Component.literal(chart.cut(WireLook.text(wire.boost() == 1 ? "boost.cost.one" : "boost.cost", wire.boost()).getString(), SIDE_W));
                labels.add(new Label(sideX, y, cost, false));
                y += 10;
            }

            y = divider(y, fit);

            for (var part : font.getSplitter().splitLines(WireLook.text(souls ? "soul.about" : "signal.about"), SIDE_W, net.minecraft.network.chat.Style.EMPTY)) {
                labels.add(new Label(sideX, y + 2, Component.literal(part.getString()), false));
                y += 10;
            }

            switches(wire, fit);
            return;
        }

        label(y + 1, "level");
        var tier = WireLook.tier(data, wire);
        var fromNetwork = data.info().tier() != Tier.BASIC && data.info().tier().compareTo(wire.tier()) >= 0;
        levelKeys = levels.row(x, y, w, 18, 2, wire.tier(), List.of(wire.kind()), 1, WireLook.text(fromNetwork ? "level.of_network" : "level.tip"), null, chosen -> {
            // Not shown before the server has taken the items.
            send(WireEdit.upgrade(wire.id(), chosen));
            clearNote();
        });
        y += Math.max(18, ROW);

        if (fit.says) {
            var speed = WireLook.speed(tier, wire.kind());
            var line = Component.literal(chart.cut(WireLook.text(fromNetwork ? "level.by_network" : "level.now", tier.title(), speed).getString(), w));
            labels.add(new Label(x, y + 1, line, false));
            y += 11;
        }

        y = divider(y, fit);

        if (wire.kind().filterable()) {
            side(new KitSegmentedControl(() -> theme, sideX, y, SIDE_W, 16, List.of(WireLook.text("allow"), WireLook.text("deny")), wire.deny() ? 1 : 0,
                    i -> {
                        setWire(v -> with(v, v.kind(), v.filter(), i == 1, v.keep(), v.priority()));
                        // Crafting needs a list of what.
                        stale |= crafts;
                    }), "mode");
            y += ROW;
            slots = side(new WireSlots.Filter(() -> theme, sideX + (SIDE_W - WireSlots.Filter.COLUMNS * WireSlots.CELL) / 2, y, fit.filterRows, this::wireOrNone, this::setFilter,
                    this::openPicker), null);
            y += slots.getHeight() + 2;
            field("filter", sideX, y, SIDE_W - 39, "", 128, this::addTyped).setPlaceholder(WireLook.text("filter.hint." + WireLook.lower(wire.kind())));
            side(new KitButton(() -> theme, sideX + SIDE_W - 36, y, 36, 16, WireLook.text("add"), b -> addTyped(fields.get("filter").box.getValue())), "add");
            y += ROW;
        }

        label(y, "keep");
        // Beside the field, where it stays when a number is in it.
        var unit = wire.kind() == Kind.FLUID || wire.kind() == Kind.CHEMICAL ? "mB" : wire.kind() == Kind.ENERGY ? "FE" : "";
        var taken = unit.isEmpty() ? 0 : font.width(unit) + 4;

        if (!unit.isEmpty())
            labels.add(new Label(sideX + SIDE_W - font.width(unit), y + 5, Component.literal(unit), false));

        var keep = field("keep", x, y, w - taken, wire.keep() == 0 ? "" : Long.toString(wire.keep()), 12, typed -> {
            var amount = typed.isEmpty() ? 0 : Long.parseLong(typed);
            setWire(v -> with(v, v.kind(), v.filter(), v.deny(), amount, v.priority()));
        });
        keep.setFilter(s -> s.chars().allMatch(c -> c >= '0' && c <= '9'));
        keep.setPlaceholder(Component.literal("0"));
        y += ROW;

        if (crafts) {
            var one = wire.kind() == Kind.FLUID ? 1000 : 64;
            craftSwitch = side(new KitSwitch(() -> theme, sideX, y + 2, WireLook.text("craft"), wire.craft() > 0, on -> {
                setWire(v -> v.withCraft(on ? one : 0));
                stale = true;
            }), wire.deny() ? "craft.denied" : "craft");
            craftSwitch.active = !wire.deny();
            var amount = field("craft", sideX + SIDE_W - 48, y, 48, wire.craft() == 0 ? "" : Long.toString(wire.craft()), 7, typed -> {
                var stock = typed.isEmpty() ? 0 : Long.parseLong(typed);
                setWire(v -> v.withCraft(stock));
                stale = true;
            });
            amount.setFilter(t -> t.chars().allMatch(c -> c >= '0' && c <= '9'));
            amount.setPlaceholder(WireLook.text("craft.off"));
            amount.active = !wire.deny();
            y += ROW;
        }

        y = divider(y, fit);
        label(y, "split");
        side(new KitSegmentedControl(() -> theme, x, y, w, 16, names("split", Split.values()), wire.split().ordinal(),
                i -> setWire(v -> with(v, Split.values()[i], v.enabled(), v.fromSide(), v.toSide()))), "split");
        y += ROW;

        label(y, "priority");
        side(new KitNumericStepper(() -> theme, x, y, w, 16, wire.priority(), -999, 999, 1, 10,
                p -> setWire(v -> with(v, v.kind(), v.filter(), v.deny(), v.keep(), p))), "priority");
        y += ROW;

        label(y, "sides");
        // Its names are longer than the label.
        int half = (SIDE_W - 32 - 12) / 2, first = sideX + 32;
        fromSide = sideChoice(first, y, half, wire.fromSide(), s -> setSides(wire, s, wire.toSide()), "from_side");
        labels.add(new Label(first + half + 3, y + 5, Component.literal("\u2192"), false));
        sideChoice(first + half + 12, y, half, wire.toSide(), s -> setSides(wire, wire.fromSide(), s), "to_side");
        switches(wire, fit);
    }

    /** A line between two groups of settings. Returns where the next one starts. */
    private int divider(int y, Fit fit) {
        if (fit.gap >= 4)
            dividers.add(y);

        return y + fit.gap;
    }

    /** A second wire of the same kind, with sides no other one uses. Its filter goes first. */
    private void another(Wire wire) {
        for (var side : List.of(Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.DOWN)) {
            var target = Optional.of(side);

            if (graph().find(wire.from(), wire.to(), wire.kind(), wire.fromSide(), target) != null)
                continue;

            edit(WireEdit.connect(wire.from(), wire.to(), wire.kind(), wire.fromSide(), target));

            if (graph().find(wire.from(), wire.to(), wire.kind(), wire.fromSide(), target) instanceof Wire made) {
                edit(WireEdit.update(with(made, made.kind(), made.filter(), made.deny(), made.keep(), Math.min(999, wire.priority() + 1))));
                openWire(made);
                note = WireLook.text("note.another");
                stale = true;
            }

            return;
        }
    }

    /** An end of a wire by name, with its side when one is chosen. */
    private String end(int box, Optional<Direction> side) {
        return name(box).getString() + side.map(s -> ", " + WireLook.text("side." + WireLook.lower(s)).getString().toLowerCase(java.util.Locale.ROOT)).orElse("");
    }

    private void changeKind(Kind kind) {
        // A filter of item ids means nothing to a fluid wire.
        setWire(v -> with(v, kind, List.of(), false, 0, v.priority()));
        stale = true;
    }

    /** Another kind drops what was set up for this one, so it asks first. */
    private void confirmKind(Kind kind) {
        var lines = font.split(WireLook.text("confirm.kind.about"), 130);
        var ask = new KitPopover(() -> theme, 130, lines.size() * 10 + 22).title(WireLook.text("confirm.kind", WireLook.text("kind." + WireLook.lower(kind))))
                .attach(FoxKit.POPOVERS, this);
        var y = 0;

        for (var line : lines) {
            ask.add(new net.minecraft.client.gui.components.StringWidget(130, 9, Component.empty(), font) {
                @Override
                public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
                    g.drawString(font, line, getX(), getY(), theme.text, false);
                }
            }, 0, y);
            y += 10;
        }

        ask.add(new KitButton(() -> theme, 0, 0, 62, 16, WireLook.text("change"), b -> {
            ask.close();
            changeKind(kind);
        }), 0, y + 4);
        ask.add(new KitButton(() -> theme, 0, 0, 62, 16, WireLook.text("cancel"), b -> ask.close()), 68, y + 4);
        ask.open(kindChoice, KitPopover.Side.LEFT, width, height);
    }

    /** The bottom row, which every kind has in the same place. */
    private void setSides(Wire wire, Optional<Direction> source, Optional<Direction> target) {
        var there = graph().find(wire.from(), wire.to(), wire.kind(), source, target);

        if (there != null && there.id() != wire.id())
            note = WireLook.text("note.sides_taken");
        else
            setWire(v -> with(v, v.split(), v.enabled(), source, target));

        stale = true;
    }

    private void switches(Wire wire, Fit fit) {
        var y = panelBottom - 16;

        if (fit.gap >= 4)
            dividers.add(y - fit.gap);

        side(new KitSwitch(() -> theme, sideX, y + 2, WireLook.text("enabled"), wire.enabled(),
                on -> setWire(v -> with(v, v.split(), on, v.fromSide(), v.toSide()))), "enabled");
        var several = graph().between(wire.from(), wire.to()).size() > 1;
        var turn = WireLook.text("reverse");
        var reverse = new KitButton(() -> theme, sideX + 40, y, font.width(turn) + 10, 16, turn, b -> {
            if (several)
                askReverse(wire, b);
            else
                reverse(List.of(wire.id()));
        });
        reverseKey = side(reverse, several ? "reverse_some" : "reverse");

        var text = WireLook.text("delete_wire");
        side(new KitButton(() -> theme, sideX + SIDE_W - 6 - font.width(text) - 14, y, font.width(text) + 14, 16, text, b -> delete()), "delete_wire");
    }

    /** With more than one wire between the two boxes, which of them is to be turned round. */
    private void askReverse(Wire wire, AbstractWidget from) {
        var pair = graph().between(wire.from(), wire.to());
        var one = WireLook.text("reverse_this");
        var all = WireLook.text("reverse_all", pair.size());
        var wide = Math.max(font.width(one), font.width(all)) + 14;
        var menu = new KitPopover(() -> theme, wide, 34).attach(FoxKit.POPOVERS, this);
        menu.add(new KitButton(() -> theme, 0, 0, wide, 16, one, b -> {
            menu.close();
            reverse(List.of(wire.id()));
        }), 0, 0);
        menu.add(new KitButton(() -> theme, 0, 0, wide, 16, all, b -> {
            menu.close();
            reverse(graph().between(wire.from(), wire.to()));
        }), 0, 18);
        menu.open(from, KitPopover.Side.ABOVE, width, height);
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

    private void boxPanel(Box box) {
        labels.clear();
        var nodes = WireLook.members(graph(), box);
        var blocks = WireLook.blocks(graph(), box);
        var y = panelY;
        var linked = WireLook.linked(graph(), box);

        if (linked != null) {
            linkedPanel(box, linked, nodes);
            return;
        }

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
        memberButtons(nodes, true, 22);

        var wired = graph().wires().values().stream().anyMatch(w -> w.from() == box.id() || w.to() == box.id());
        var bottom = panelBottom - 16;

        if (nodes.size() > 1)
            side(new KitButton(() -> theme, sideX, bottom, font.width(WireLook.text("ungroup")) + 14, 16, WireLook.text("ungroup"), b -> ungroup()), "ungroup");

        var text = WireLook.text("remove_wires");
        side(new KitButton(() -> theme, sideX + SIDE_W - 6 - font.width(text) - 14, bottom, font.width(text) + 14, 16, text, b -> delete()), "remove_wires").active = wired;
    }

    /** A box of another network: what it is and where it is changed. */
    private void linkedPanel(Box box, Linked linked, List<NodeRef> nodes) {
        labels.add(new Label(sideX, panelY + 2, Component.literal(chart.cut(WireLook.title(graph(), box).getString(), SIDE_W)), true));
        labels.add(new Label(sideX + 8, panelY + 15, Component.literal(chart.cut(WireLook.text("from", linked.networkName()).getString(), SIDE_W - 8)), false));
        var y = panelY + 30;

        // Drawn in render, over as many lines as it needs.
        if (linked.state() != LinkState.OK || !linked.access())
            y += font.split(linkedText(linked), SIDE_W).size() * 10 + 6;

        labels.add(new Label(sideX, y, linked.count() == 1 ? WireLook.text("node") : WireLook.text("nodes", linked.count()), true));
        membersY = y + 12;
        memberButtons(nodes, false, linked.access() ? 40 : 22);
        var bottom = panelBottom - 16;
        var remove = WireLook.text("remove_linked");
        side(new KitButton(() -> theme, sideX, bottom, font.width(remove) + 14, 16, remove, b -> {
            edit(WireEdit.removeLinked(box.id()));
            toOverview();
            note = WireLook.text("note.linked_removed");
        }), "remove_linked");

        if (linked.access()) {
            var open = WireLook.text("open_network");
            side(new KitButton(() -> theme, sideX, bottom - 18, font.width(open) + 14, 16, open, b -> switchTo(linked.network())), "open_network");
        }
    }

    private static Component linkedText(Linked linked) {
        return linked.state() != LinkState.OK ? WireLook.text("link." + WireLook.lower(linked.state()), linked.networkName()) : WireLook.text("note.not_yours", linked.networkName());
    }

    /** The buttons in the rows of nodes; {@link #members} draws the rest. */
    private void memberButtons(List<NodeRef> nodes, boolean own, int below) {
        List<Object> rows = memberRows(nodes, own);
        var most = Math.max(MEMBER_H, (panelBottom - membersY - below) / MEMBER_H * MEMBER_H);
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

            if (rows.get(memberScroll + i) instanceof NodeRef node) {
                var left = sideX + room - font.width(show) - 12;
                side(new KitButton(() -> theme, left, rowY + 2, font.width(show) + 12, 16, show, b -> show(node)), "show");

                if (own)
                    icon(left - 18, rowY + 2, () -> new ItemStack(node.hidden() ? Items.ENDER_PEARL : Items.ENDER_EYE), b -> {
                        edit(WireEdit.hide(node.id(), !node.hidden()));
                        stale = true;
                    }).setTooltip(tip(node.hidden() ? "hidden" : "visible"));
            } else if (rows.get(memberScroll + i) instanceof Storage storage)
                side(new KitSwitch(() -> theme, sideX + 20, rowY + 3, WireLook.text("storage"), storage.node.storageNetwork(), on -> {
                    edit(WireEdit.storage(storage.node.id(), on));
                    stale = true;
                }), "storage");
        }
    }

    /** The second row of an AE2 interface: what a wire at it means. */
    private record Storage(NodeRef node) {
    }

    private static List<Object> memberRows(List<NodeRef> nodes, boolean own) {
        List<Object> rows = new ArrayList<>();

        for (var node : nodes) {
            rows.add(node);

            if (own && WireLook.isInterface(node))
                rows.add(new Storage(node));
        }

        return rows;
    }

    private void groupPanel() {
        labels.clear();
        labels.add(new Label(sideX, panelY + 2, WireLook.text("picked", selected.size()), true));
        var y = panelY + 16;
        label(y, "name");
        field("group", sideX + LABEL_W, y, SIDE_W - LABEL_W, "", WireGraph.NAME_LENGTH, typed -> {
        }).setPlaceholder(WireLook.text("group.hint"));
        y += ROW;
        var button = side(new KitButton(() -> theme, sideX + LABEL_W, y, SIDE_W - LABEL_W, 16, WireLook.text("group"), b -> group()), "group");
        button.setPrimary(true);
    }

    // ---- drawing

    @Override
    public KitScaleBinding scaleBinding() {
        return SCALE;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        theme.drawPanel(g, left, top, w, h);
        g.drawString(font, noteThatFits(chartW), chartX, top + h - PAD - 8, theme.muted, false);

        // Three short diagonals: drag to resize.
        for (var i = 0; i < 3; i++)
            for (var j = 0; j <= i; j++)
                g.fill(left + w - 4 - j * 3, top + h - 4 - (i - j) * 3, left + w - 2 - j * 3, top + h - 2 - (i - j) * 3, overGrip(mouseX, mouseY) || grip != null ? theme.text : theme.muted);

        // The buttons on the chart come after it.
        var before = System.nanoTime();
        drawChart(g, mouseX, mouseY);
        chartNanos += System.nanoTime() - before;
        chartFrames++;
        panel(g, mouseX, mouseY);

        if (showsNetwork())
            netPanel.render(g);

        trouble(g);
    }

    /** For the check: what the chart costs. */
    private static long chartNanos, chartFrames;

    private boolean overGrip(double x, double y) {
        return x >= left + w - GRIP && x < left + w + 2 && y >= top + h - GRIP && y < top + h + 2;
    }

    /** One of the buttons on the chart is there, which counts before the chart. */
    private boolean overButton(double x, double y) {
        return chartButtons.stream().anyMatch(b -> x >= b.getX() && x < b.getX() + b.getWidth() && y >= b.getY() && y < b.getY() + b.getHeight());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        var popover = FoxKit.POPOVERS.open(this) != null;

        // A popover hangs on a widget of the panel, so the panel waits until it is closed.
        if (stale && !popover)
            rebuildWidgets();

        // The button that opened it would show its tooltip on top.
        if (popover && !typing())
            setFocused(null);

        if (theme.glass != FoxKit.PREFS.glass())
            retheme();

        super.render(g, mouseX, mouseY, partialTick);
    }

    private void drawChart(GuiGraphics g, int mouseX, int mouseY) {
        var over = drag == Drag.NONE && grip == null && FoxKit.POPOVERS.open(this) == null;
        var inside = over && chart.inside(mouseX, mouseY) && !overButton(mouseX, mouseY);
        var hoverBox = inside ? overview() ? chart.boxAt(mouseX, mouseY) : focusView.boxAt(mouseX, mouseY) : null;
        var hoverLine = inside && hoverBox == null && overview() && picking == null && chart.portAt(mouseX, mouseY) == null ? chart.lineAt(mouseX, mouseY) : null;
        var hoverWire = inside && !overview() ? focusView.wireAt(mouseX, mouseY) : null;
        hotTrouble = over ? troubleAt(mouseX, mouseY) : -1;
        var points = inside || drag == Drag.CONNECT;
        int atX = points ? mouseX : -1000, atY = points ? mouseY : -1000;
        var pulling = drag == Drag.CONNECT && (dragged || overview()) ? wiring : null;

        if (overview()) {
            var source = picking != null ? graph().boxes().get(picking.box) : pulling;
            var lit = hotTrouble >= 0 ? hotTrouble : hoverLine != null ? hoverLine.wires().getFirst().id() : selectedWire;
            chart.render(g, atX, atY, selected, source == null && hoverBox != null ? hoverBox.id() : -1, lit, source, picking != null && picking.in);
            var last = chartButtons.getLast();
            chart.legend(g, last.getX() + last.getWidth() + 6);
        } else {
            focusView.show(theme, data, graph().boxes().get(focus));
            focusView.render(g, atX, atY, selected, selectedWire, pulling);
        }

        if (drag == Drag.BAND && dragged)
            band(g, mouseX, mouseY);

        if (graph().boxes().isEmpty())
            empty(g);

        if (picking != null)
            banner(g);

        if (hoverBox != null)
            setTooltipForNextRenderPass(about(hoverBox));
        else if (hoverWire != null)
            setTooltipForNextRenderPass(about(List.of(hoverWire)));
        else if (hoverLine != null)
            setTooltipForNextRenderPass(about(hoverLine.wires()));
    }

    private void empty(GuiGraphics g) {
        var lines = font.split(WireLook.text("empty"), chartW - 40);
        var y = panelY + chartH / 2 - lines.size() * 5;

        for (var line : lines) {
            g.drawString(font, line, chartX + (chartW - font.width(line)) / 2, y, WireChart.quiet(), false);
            y += 11;
        }
    }

    /** What a click means while the other end of a wire is chosen. */
    private void banner(GuiGraphics g) {
        var text = chart.cut(WireLook.text(picking.in ? "pick_from" : "pick_to", name(picking.box)).getString(), chartW - 28);
        int wide = font.width(text) + 16, left = chartX + (chartW - wide) / 2;
        theme.drawOverlayBox(g, left, panelY + 5, wide, 18);
        g.drawString(font, text, left + 8, panelY + 10, theme.overlayText, false);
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

    private void panel(GuiGraphics g, int mouseX, int mouseY) {
        var wire = wire();

        for (var label : labels)
            g.drawString(font, label.text, label.x, label.y, label.title ? theme.text : theme.muted, false);

        if (wire != null) {
            for (var y : dividers)
                theme.drawDivider(g, sideX, y + 1, SIDE_W);

            var status = WireLook.status(data.status(), wire);
            var now = WireLook.now(data, wire, status);
            var color = status == Status.MOVING ? theme.accentGreen : status == Status.FULL ? theme.accentGold : WireLook.problem(status) ? theme.error : theme.muted;

            if (tallHead) {
                g.drawString(font, chart.cut(end(wire.from(), wire.fromSide()), SIDE_W - 20), sideX + 20, panelY, theme.text, false);
                g.drawString(font, chart.cut("\u2192 " + end(wire.to(), wire.toSide()), SIDE_W - 20), sideX + 20, panelY + 10, theme.text, false);
                g.drawString(font, chart.cut(now.getString(), SIDE_W), sideX, panelY + 21, color, false);
            } else {
                g.drawString(font, chart.cut(between(wire), SIDE_W - 20), sideX + 20, panelY, theme.text, false);
                g.drawString(font, chart.cut(now.getString(), SIDE_W - 20), sideX + 20, panelY + 11, color, false);
            }

            // In full, for where the panel is too narrow for it.
            if (mouseX >= sideX + 20 && mouseX < sideX + SIDE_W && mouseY >= panelY && mouseY < panelY + (tallHead ? 30 : 20) && FoxKit.POPOVERS.open(this) == null)
                setTooltipForNextRenderPass(font.split(Component.literal(end(wire.from(), wire.fromSide()) + " \u2192 " + end(wire.to(), wire.toSide()) + "\n").append(now), 220));
        } else if (box() != null) {
            var linked = WireLook.linked(graph(), box());

            if (linked != null) {
                g.fill(sideX, panelY + 14, sideX + 4, panelY + 24, WireLook.color(linked.color(), theme.panelBg));

                if (linked.state() != LinkState.OK || !linked.access()) {
                    var y = panelY + 30;

                    for (var line : font.split(linkedText(linked), SIDE_W)) {
                        g.drawString(font, line, sideX, y, linked.state() != LinkState.OK ? theme.error : theme.muted, false);
                        y += 10;
                    }
                }
            }

            members(g, WireLook.members(graph(), box()), linked == null);
        }
    }

    private void members(GuiGraphics g, List<NodeRef> nodes, boolean own) {
        var rows = memberRows(nodes, own);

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
            var level = minecraft.level;
            var away = level != null && !level.dimension().location().equals(node.dimension()) ? WireLook.dimension(node.dimension()).getString() : "";
            var second = gone ? WireLook.text("unloaded").getString() + (away.isEmpty() ? "" : " \u00b7 " + away) : away;
            var room = SIDE_W - 20 - font.width(WireLook.text("show")) - 14 - (own ? 18 : 0) - (memberBar == null ? 0 : KitScrollbar.SMALL_W + 2);
            var color = gone ? theme.error : theme.text;
            chart.small(g, node.pos().toShortString(), sideX + 20, y + (second.isEmpty() ? 7 : 3), room, color, 1);

            if (!second.isEmpty())
                chart.small(g, second, sideX + 20, y + 11, room, gone ? theme.error : theme.muted, 1);
        }
    }

    private void findTroubles() {
        troubles = graph().wires().values().stream().filter(w -> WireLook.problem(WireLook.status(data.status(), w))).toList();
        showAlarm();
    }

    /** The wire of the row under the mouse, or -1. */
    private int troubleAt(double mouseX, double mouseY) {
        if (troubleH <= 0 || mouseX < sideX || mouseX >= sideX + troubleW() || mouseY < troubleY || mouseY >= troubleY + troubleH)
            return -1;

        var index = (int) (mouseY - troubleY + troubleBar.value()) / TROUBLE_H;
        var wires = troubles;
        return index < wires.size() ? wires.get(index).id() : -1;
    }

    private int troubleW() {
        return troubleBar.visible ? SIDE_W - KitScrollbar.SMALL_W - 3 : SIDE_W;
    }

    private void trouble(GuiGraphics g) {
        if (troubleH <= 0)
            return;

        troubleBar.setRange(0, Math.max(0, troubles.size() * TROUBLE_H - troubleH), TROUBLE_H);
        troubleBar.visible = troubleBar.scrollable();
        var w = troubleW();

        if (troubles.isEmpty()) {
            g.drawString(font, WireLook.text(graph().wires().isEmpty() ? "no_wires" : "all_good"), sideX, troubleY + 4, theme.muted, false);
            return;
        }

        g.enableScissor(sideX, troubleY, sideX + w, troubleY + troubleH);
        var y = troubleY - troubleBar.value();

        for (var wire : troubles) {
            if (y > troubleY - TROUBLE_H && y < troubleY + troubleH) {
                var status = WireLook.status(data.status(), wire);
                theme.drawRow(g, sideX, y, w, TROUBLE_H - 2, wire.id() == hotTrouble, false);
                g.fill(sideX, y, sideX + 3, y + TROUBLE_H - 2, WireChart.color(status));
                g.drawString(font, chart.cut(between(wire), w - 10), sideX + 7, y + 3, theme.rowText, false);
                chart.small(g, WireLook.briefly(data, wire, status).getString() + " \u00b7 " + WireLook.what(wire).getString(), sideX + 7, y + 13, w - 10, chart.rowColor(status), 1);
            }

            y += TROUBLE_H;
        }

        g.disableScissor();
    }

    /** What a route carries and how, on one line; what is wrong with it comes first. */
    private String line(Wire wire, Status status) {
        var text = new StringBuilder();

        if (WireLook.speaks(status))
            text.append(WireLook.briefly(data, wire, status).getString()).append(" \u00b7 ");

        text.append(WireLook.what(wire).getString());

        if (wire.toSide().isPresent())
            text.append(" \u00b7 ").append(WireLook.text("side." + WireLook.lower(wire.toSide().get())).getString());

        if (wire.keep() > 0)
            text.append(" \u00b7 ").append(WireLook.text("route.keep", wire.keep()).getString());

        if (wire.crafts())
            text.append(" \u00b7 ").append(WireLook.text("route.craft", wire.craft()).getString());

        if (wire.priority() != 0)
            text.append(" \u00b7 ").append(WireLook.text("route.priority", wire.priority()).getString());

        if (WireLook.tier(data, wire) != Tier.BASIC)
            text.append(" \u00b7 ").append(WireLook.tier(data, wire).title().getString());

        return text.toString();
    }

    private List<FormattedCharSequence> about(Box box) {
        List<Component> lines = new ArrayList<>(List.of(WireLook.title(graph(), box)));
        var nodes = WireLook.members(graph(), box);
        var linked = WireLook.linked(graph(), box);

        if (linked != null) {
            lines.add(WireLook.text("from", linked.networkName()).withStyle(s -> s.withColor(linked.color().getTextColor())));

            if (linked.state() != LinkState.OK || !linked.access())
                lines.add(linkedText(linked).copy().withStyle(linked.state() != LinkState.OK ? ChatFormatting.RED : ChatFormatting.GRAY));
        }

        nodes.stream().limit(8).forEach(n -> lines.add(Component.empty().append(WireLook.blockName(n.block())).append(" \u00b7 ").append(WireLook.place(n))
                .withStyle(data.unloaded().contains(n.id()) ? ChatFormatting.RED : ChatFormatting.GRAY)));

        if (nodes.size() > 8)
            lines.add(WireLook.text("more", nodes.size() - 8).withStyle(ChatFormatting.DARK_GRAY));

        // The marks on the box in words.
        for (var wire : graph().wires().values()) {
            var status = WireLook.status(data.status(), wire);

            if (wire.from() == box.id() && chart.isReturn(wire))
                lines.add(WireLook.text("returns_to", name(wire.to())).withStyle(ChatFormatting.AQUA));

            if (WireLook.problem(status) && (wire.to() == box.id() || wire.from() == box.id() && chart.isReturn(wire)))
                lines.add(Component.literal(between(wire) + ": ").append(WireLook.briefly(data, wire, status))
                        .withStyle(status == Status.FULL ? ChatFormatting.GOLD : ChatFormatting.RED));

            if (lines.size() > 16)
                break;
        }

        return lines.stream().distinct().map(Component::getVisualOrderText).toList();
    }

    private List<FormattedCharSequence> about(List<Wire> wires) {
        List<Component> lines = new ArrayList<>(List.of(Component.literal(between(wires.getFirst()))));

        for (var wire : wires) {
            var status = WireLook.status(data.status(), wire);
            lines.add(Component.empty().append(WireLook.text("kind." + WireLook.lower(wire.kind()))).append(" \u00b7 ").append(line(wire, status))
                    .withStyle(status == Status.FULL ? ChatFormatting.GOLD : WireLook.problem(status) ? ChatFormatting.RED : ChatFormatting.GRAY));

            if (wires.size() == 1 && wire.filter().size() > 1)
                lines.add(Component.literal(WireLook.joined(wire.kind(), wire.filter(), 5)).withStyle(ChatFormatting.GRAY));
        }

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
        if (button == 0 && drag == Drag.NONE && overGrip(mouseX, mouseY)) {
            grip = new double[] { mouseX, mouseY, w, h };
            return true;
        }

        commit(mouseX, mouseY);

        if (chart.inside(mouseX, mouseY) && !overButton(mouseX, mouseY)) {
            setFocused(null);

            if (drag == Drag.NONE)
                press(mouseX, mouseY, button);

            return true;
        }

        var trouble = troubleAt(mouseX, mouseY);

        if (trouble >= 0 && button == 0) {
            openWire(graph().wires().get(trouble));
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
            if (overview())
                drag = Drag.PAN;

            return;
        }

        if (button != 0)
            return;

        if (picking != null)
            pickAt(mouseX, mouseY);
        else if (focus >= 0)
            pressFocus(mouseX, mouseY);
        else
            pressOverview(mouseX, mouseY);
    }

    private void pickAt(double mouseX, double mouseY) {
        var end = chart.boxAt(mouseX, mouseY);
        var box = graph().boxes().get(picking.box);
        var in = picking.in;

        if (end != null && end.id() == box.id())
            return;

        cancelPick();

        if (end != null)
            connect(in ? end : box, in ? box : end);
    }

    private void pressOverview(double mouseX, double mouseY) {
        var port = chart.portAt(mouseX, mouseY);
        pressed = chart.boxAt(mouseX, mouseY);
        var line = chart.lineAt(mouseX, mouseY);

        if (port != null) {
            wiring = port;
            drag = Drag.CONNECT;
        } else if (pressed != null) {
            if (shift())
                toggle(pressed);
            else
                drag = Drag.MOVE;
        } else if (line != null) {
            openWire(line.wires().stream().filter(w -> WireLook.problem(WireLook.status(data.status(), w))).findFirst().orElse(line.wires().getFirst()));
        } else {
            if (!shift())
                selectBoxes(List.of());

            drag = Drag.BAND;
        }
    }

    private void pressFocus(double mouseX, double mouseY) {
        var box = focusView.boxAt(mouseX, mouseY);
        var wire = focusView.wireAt(mouseX, mouseY);
        var add = focusView.addAt(mouseX, mouseY);
        scrolling = focusView.barAt(mouseX, mouseY);

        if (scrolling >= 0) {
            drag = Drag.SCROLL;
            focusView.scrollTo(scrolling, mouseY);
        } else if (add != null) {
            pick(add);
        } else if (box != null && shift()) {
            toggle(box);
        } else if (box != null) {
            wiring = box;
            focusView.pullFrom(mouseX, mouseY);
            drag = Drag.CONNECT;
        } else if (wire != null) {
            openWire(wire);
        } else {
            toOverview();
        }
    }

    private void dragTo(double mouseX, double mouseY) {
        // A hand that shakes while clicking does not move the box.
        if (!dragged && Math.hypot(mouseX - startX, mouseY - startY) < 3)
            return;

        dragged = true;

        if (drag == Drag.PAN) {
            chart.pan(mouseX - lastX, mouseY - lastY);
        } else if (drag == Drag.MOVE) {
            chart.moving = selected.contains(pressed.id()) ? Set.copyOf(selected) : Set.of(pressed.id());
            chart.moveX = chart.chartX(mouseX) - chart.chartX(startX);
            chart.moveY = chart.chartY(mouseY) - chart.chartY(startY);
        } else if (drag == Drag.SCROLL) {
            focusView.scrollTo(scrolling, mouseY);
        }

        lastX = mouseX;
        lastY = mouseY;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (grip != null) {
            resizeTo(mouseX, mouseY);
            return true;
        }

        if (drag == Drag.NONE)
            return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);

        dragTo(mouseX, mouseY);
        return true;
    }

    /** The window stays in the middle, so its edge moves half as far as its size changes. */
    private void resizeTo(double mouseX, double mouseY) {
        int wide = Math.min(Math.max((int) (grip[2] + 2 * (mouseX - grip[0])), MIN_W), width - 4);
        int tall = Math.min(Math.max((int) (grip[3] + 2 * (mouseY - grip[1])), MIN_H), height - 4);

        if (wide == w && tall == h)
            return;

        ClientConfig.WIRES_CHART_WIDTH.set(wide);
        ClientConfig.WIRES_CHART_HEIGHT.set(tall);
        rebuildWidgets();
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (grip != null) {
            grip = null;
            ClientConfig.WIRES_CHART_WIDTH.save();
            return true;
        }

        if (drag == Drag.NONE)
            return super.mouseReleased(mouseX, mouseY, button);

        if (button != dragButton)
            return true;

        dragTo(mouseX, mouseY);
        var was = drag;
        var from = wiring;
        var moved = moved();
        stopDrag();

        if (was == Drag.CONNECT && from != null) {
            // The box may have changed or gone while the line was pulled.
            var source = graph().boxes().get(from.id());
            var target = !chart.inside(mouseX, mouseY) ? null : focus < 0 ? chart.boxAt(mouseX, mouseY) : focusView.boxAt(mouseX, mouseY);

            // A click on a box up close goes to that one; dragged onto another one it makes a wire.
            if (focus >= 0 && !dragged && source != null)
                focusOn(source.id());
            else if (source != null && target != null && target.id() != source.id())
                connect(source, target);
        } else if (was == Drag.BAND && dragged) {
            Set<Integer> ids = new LinkedHashSet<>(selected);
            ids.addAll(chart.boxesIn(startX, startY, mouseX, mouseY));
            selectBoxes(List.copyOf(ids));
        } else if (was == Drag.MOVE && dragged) {
            moved.forEach((id, at) -> edit(WireEdit.move(id, at[0], at[1])));

            if (!untidy.isEmpty()) {
                untidy = Map.of();
                stale = true;
            }

            builtFrom = stale ? builtFrom : source();
        } else if (was == Drag.MOVE && graph().boxes().containsKey(pressed.id())) {
            focusOn(pressed.id());
        }

        return true;
    }

    /** Where the dragged boxes are now. */
    private Map<Integer, int[]> moved() {
        Map<Integer, int[]> places = new HashMap<>();

        for (var id : chart.moving) {
            var box = graph().boxes().get(id);

            if (box == null)
                continue;

            var at = box.at(Math.round(chart.boxX(box)), Math.round(chart.boxY(box)));
            // Dropped exactly on a spot that means "has no place": one unit beside it.
            places.put(id, new int[] { WireGraph.placedByHand(at) ? at.x() : at.x() + 1, at.y() });
        }

        return places;
    }

    private void stopDrag() {
        drag = Drag.NONE;
        wiring = null;
        chart.moving = Set.of();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (chart.inside(mouseX, mouseY)) {
            var step = scrollY > 0 ? 1 : -1;

            if (drag == Drag.NONE && scrollY != 0 && overview())
                chart.zoom(step, mouseX, mouseY);
            else if (drag == Drag.NONE && scrollY != 0)
                focusView.wheel(mouseX, step);

            return true;
        }

        if (mouseY >= top && mouseY < panelY && tabs.scroll(scrollY))
            return true;

        if (troubleBar != null && mouseX >= sideX && mouseY >= troubleY && mouseY < troubleY + troubleH)
            return troubleBar.scroll(scrollY);

        if (showsNetwork() && netPanel.scroll(mouseX, mouseY, scrollY))
            return true;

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

        if (key == GLFW.GLFW_KEY_ESCAPE && (drag != Drag.NONE || picking != null || focus >= 0 || selectedWire >= 0 || !selected.isEmpty())) {
            if (drag != Drag.NONE)
                stopDrag();
            else if (picking != null)
                cancelPick();
            else
                toOverview();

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
        // Says that the chart is still open, and fetches what the wires are doing.
        if (++ticks % 20 == 0 && connected())
            PacketDistributor.sendToServer(new WireNetwork.Request(WireNetwork.Look.KEEP, Optional.ofNullable(wanted), sent));

        if (held != null && drag == Drag.NONE) {
            var late = held;
            held = null;
            update(late);
        }

        if (showsNetwork())
            netPanel.tick();
    }

    @Override
    public void removed() {
        if (connected())
            PacketDistributor.sendToServer(new WireNetwork.Request(WireNetwork.Look.CLOSE, Optional.empty(), sent));

        super.removed();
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

    /** For the live entries: shows the panel of the first wire of that kind. False when there is none yet. */
    public boolean devShow(Kind kind) {
        var wire = data == null ? null : data.graph().wires().values().stream().filter(w -> w.kind() == kind).findFirst().orElse(null);

        if (wire != null)
            openWire(wire);

        return wire != null;
    }

    public int devWire() {
        return selectedWire;
    }

    public int devHot() {
        return hotTrouble;
    }

    /** As Reverse does with more than one wire between the two boxes. */
    public void devAskReverse() {
        askReverse(wire(), reverseKey);
    }

    /** As picking it from the list does for a wire with something set up. */
    public void devAskKind(Kind kind) {
        confirmKind(kind);
    }

    /** As the Delete button under the wire's settings. */
    public void devDelete() {
        delete();
    }

    public AbstractWidget devAnother() {
        return anotherKey;
    }

    public AbstractWidget devKind() {
        return kindChoice;
    }

    public AbstractWidget devCraft() {
        return craftSwitch;
    }

    /** The five keys for the speed, of the wire or of the network. */
    public List<KitButton> devLevels() {
        return showsNetwork() ? netPanel.devLevels() : levelKeys;
    }

    /** The tab of a network, or null while it is scrolled away. */
    public @Nullable AbstractWidget devTab(String name) {
        return tabs.devTab(name);
    }

    public int devTabs() {
        return tabs.devCount();
    }

    public @Nullable AbstractWidget devAlarm() {
        return alarmButton != null && alarmButton.visible ? alarmButton : null;
    }

    /** x, y, width and height of the window. */
    public int[] devWindow() {
        return new int[] { left, top, w, h };
    }

    /** x, y, width and height of the chart. */
    public int[] devChart() {
        return new int[] { chartX, panelY, chartW, chartH };
    }

    public double[] devGrip() {
        return new double[] { left + w - 5, top + h - 5 };
    }

    /** A spot of a box's view where nothing is. */
    public double[] devEmpty() {
        return focusView.emptyAt();
    }

    /** What the chart took a frame since the last time this was asked, in milliseconds. */
    public static double devCost() {
        var cost = chartFrames == 0 ? 0 : chartNanos / 1e6 / chartFrames;
        chartNanos = chartFrames = 0;
        return cost;
    }

    public AbstractWidget devFrames() {
        return framesButton;
    }

    public @Nullable KitPopover devNetPopover() {
        return netPanel.devPopover();
    }

    public @Nullable AbstractWidget devBoxesButton(UUID network) {
        return netPanel.devBoxes(network).orElse(null);
    }

    public boolean devSettings() {
        return showsNetwork();
    }

    public Component devNote() {
        return note;
    }

    public int devFocus() {
        return focus;
    }

    public boolean devPicking() {
        return picking != null;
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

    /** The middle of a box on the overview, or its right port. */
    public double[] devBox(int id, boolean port) {
        var box = graph().boxes().get(id);
        return new double[] { chart.screenX(chart.boxX(box) + (port ? WireChart.BOX_W : WireChart.BOX_W / 2.0)), chart.screenY(chart.boxY(box) + WireChart.BOX_H / 2.0) };
    }

    /** Where a box lies on the chart, in chart units. */
    public double[] devPlace(int id) {
        var box = graph().boxes().get(id);
        return new double[] { chart.boxX(box), chart.boxY(box) };
    }

    /** The middle of the line between two boxes on the overview, or null when none is drawn. */
    public double @Nullable [] devLine(int from, int to) {
        return chart.lineMiddle(from, to);
    }

    /** Up close: the lane of a wire, the box at its far end, the box in the middle, and the buttons for a new wire. Null when scrolled away. */
    public double @Nullable [] devLane(int wire) {
        return focusView.laneAt(wire);
    }

    public double @Nullable [] devNeighbour(int wire) {
        return focusView.boxOf(wire);
    }

    public double[] devHub() {
        return focusView.hubAt();
    }

    public double[] devAdd(boolean in) {
        return focusView.addPlace(in);
    }

    public double[] devTrouble(int row) {
        return new double[] { sideX + 40, troubleY + row * TROUBLE_H + 10 - troubleBar.value() };
    }

    public int devTroubles() {
        return troubles.size();
    }

    /** x, y, width, height of what is drawn without a widget: the problems, and the legend on the chart. */
    public List<int[]> devAreas() {
        List<int[]> areas = new ArrayList<>();

        if (troubleH > 0)
            areas.add(new int[] { sideX, troubleY, troubleW(), troubleH });

        if (overview() && chart.legendAt()[2] > 0)
            areas.add(chart.legendAt());

        return areas;
    }

    /** Boxes of the overview that cover each other, and lines that run under a box, none of them placed by the player. */
    public List<String> devMess() {
        List<String> wrong = new ArrayList<>(overview() ? chart.crossings() : List.of());
        var boxes = List.copyOf(graph().boxes().values());

        for (var i = 0; i < boxes.size(); i++)
            for (var other : boxes.subList(i + 1, boxes.size()))
                if (Math.abs(chart.boxX(boxes.get(i)) - chart.boxX(other)) < WireChart.BOX_W && Math.abs(chart.boxY(boxes.get(i)) - chart.boxY(other)) < WireChart.BOX_H)
                    wrong.add("box " + boxes.get(i).id() + " on " + other.id());

        return wrong;
    }

    /** Labels of the side panel that run into a widget or out of the panel. */
    public List<String> devLabelsCut() {
        List<String> wrong = new ArrayList<>();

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
