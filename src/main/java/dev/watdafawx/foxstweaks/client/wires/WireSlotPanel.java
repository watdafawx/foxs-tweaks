package dev.watdafawx.foxstweaks.client.wires;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import dev.watdafawx.foxstweaks.client.search.SearchAssist;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.SlotRules;
import dev.watdafawx.foxstweaks.wires.SlotRules.Rule;
import dev.watdafawx.foxstweaks.wires.SlotView;
import dev.watdafawx.foxstweaks.wires.Wire;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitIconButton;
import io.github.watdafawx.foxui.KitSegmentedControl;
import io.github.watdafawx.foxui.KitSprites;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Choosing the slots of an item wire ({@link SlotRules}), in the panel beside its window: the real slots of a block with what is in them, for all
 * blocks of an end or for one, and what may be in the focused one. What is set in all is a list in the window itself, below its filters, where
 * a click on a line goes to it. The blocks are only known to the server: they are asked for once a second ({@link SlotView}).
 */
final class WireSlotPanel {
    private static final int INNER = WireSettingsScreen.INNER, CELL = 18, LINE = 10;
    /** How high the slots may be: large ones with their names, or a grid of two rows. */
    private static final int TILES = 38, GRID = 2;
    private static final int COLUMNS = 6, ROWS = SlotRules.ENTRIES / COLUMNS;
    private static final int GREEN = 0xFF5FB84F, BLUE = 0xFF38B9D2, RED = 0xFFE0573A;
    /** Nobody's: for asking only what is gone. */
    private static final UUID NOBODY = new UUID(0, 0);
    private static final String[] TICK = { "......#", ".....##", "#...##.", "##.##..", ".###...", "..#...." };

    /** @param gone a chosen slot the block does not have any more */
    private record Cell(Rule slot, SlotView.@Nullable Tile tile, boolean gone) {
    }

    /** One rule in the list of all. */
    private record Line(boolean source, int index, Rule rule) {
    }

    /** What screens of blocks said about slots that the blocks say nothing about, by block and slot. */
    private static final Map<List<Object>, String> LEARNED = new HashMap<>();

    private final WireSettingsScreen in;
    /** 0 the source, 1 the target, -1 while it is closed. */
    private int end = -1;
    /** The block it is about, null for all of them. */
    private @Nullable UUID block;
    private @Nullable Rule focus;
    private @Nullable String picked;
    private String line = "";
    private int page, scroll, listScroll, ticks;
    private final Map<List<Object>, SlotView.Slots> seen = new HashMap<>();
    private List<SlotView.Broken> broken = List.of();
    // Where its parts are.
    private int px, captionY, tilesY, editY, entriesY, noteY;

    WireSlotPanel(WireSettingsScreen in) {
        this.in = in;
    }

    int end() {
        return end;
    }

    boolean isOpen() {
        return end >= 0;
    }

    // ---- data

    private boolean source() {
        return end == 0;
    }

    private List<NodeRef> nodes(boolean source) {
        var wire = in.wire();
        var box = in.graph().boxes().get(source ? wire.from() : wire.to());
        return box == null ? List.of() : WireLook.members(in.graph(), box);
    }

    private List<Rule> rules() {
        return in.wire().slots().at(source());
    }

    private Optional<UUID> node() {
        return Optional.ofNullable(block);
    }

    private SlotView.@Nullable Slots answer() {
        return seen.get(List.of(source(), node()));
    }

    /** What counts for a slot here. */
    private @Nullable Rule counting(Rule slot) {
        return SlotRules.counting(rules(), node(), slot);
    }

    private boolean used(Rule slot) {
        var rule = counting(slot);
        return rule != null && rule.use();
    }

    private List<Cell> cells() {
        var answer = answer();

        if (answer == null)
            return List.of();

        List<Cell> cells = new ArrayList<>();
        var whole = !answer.machines().isEmpty();

        for (var machine : answer.machines()) {
            whole &= machine.state() == SlotView.State.OK && machine.total() == machine.tiles().size();

            for (var tile : machine.tiles().stream().map(t -> named(machine.block(), t, source())).toList())
                cells.add(new Cell(tile.rule(Optional.empty(), machine.block()), tile, false));
        }

        if (!whole)
            return cells;

        // Chosen once and not there now: it stays in sight until it is taken off.
        for (var rule : rules())
            if ((rule.node().isEmpty() || rule.node().equals(node())) && cells.stream().noneMatch(c -> shows(c, rule)))
                cells.add(0, new Cell(rule.of(Optional.empty()), null, true));

        return cells;
    }

    private static List<Object> key(String block, SlotView.Tile tile) {
        return List.of(block, tile.slot(), tile.size(), tile.face());
    }

    static void learn(String block, SlotView.Tile tile, String role) {
        if (tile.role().isEmpty() && !role.isEmpty())
            LEARNED.put(key(block, tile), role);
    }

    private static SlotView.Tile named(String block, SlotView.Tile tile, boolean source) {
        return tile.role().isEmpty() && LEARNED.get(key(block, tile)) instanceof String role ? tile.as(role, source) : tile;
    }

    /** "#1 Fuel · Side" */
    static Component about(SlotView.Tile tile, String block) {
        var cell = new Cell(tile.rule(Optional.empty(), block), tile, false);
        var side = sides(cell);
        return Component.empty().append(name(cell.slot)).append(side.getString().isEmpty() ? "" : " \u00b7 ").append(side);
    }

    /** A slot without a number of its own may be seen from another side than the one it was chosen through. */
    private static boolean shows(Cell cell, Rule rule) {
        return cell.slot.same(rule) || cell.tile != null && cell.slot.slot() == rule.slot() && cell.slot.size() == rule.size() && cell.slot.block().equals(rule.block())
                && cell.tile.shows(rule.face());
    }

    /** The slot of a cell as a rule names it that is there already. */
    private Rule slotOf(Cell cell) {
        for (var own : List.of(node(), Optional.<UUID>empty()))
            for (var rule : rules())
                if (rule.node().equals(own) && shows(cell, rule))
                    return rule;

        return cell.slot;
    }

    // ---- changes

    private void store(List<Rule> rules) {
        if (rules.size() > SlotRules.MOST) {
            in.say("slots.too_many");
            return;
        }

        broken = List.of();
        in.change(w -> w.withSlots(w.slots().with(source(), rules)));
        ask();
    }

    private void edit(UnaryOperator<Rule> change) {
        if (focus == null)
            return;

        var counts = counting(focus);
        var own = SlotRules.find(rules(), node(), focus);
        var next = change.apply(counts != null ? counts : focus).of(node());
        var rules = new ArrayList<>(rules());

        if (own == null)
            rules.add(next);
        else
            rules.set(rules.indexOf(own), next);

        store(rules);
    }

    /** Uses the focused slot, or no more. One block can also leave out a slot all others use. */
    private void toggle() {
        if (focus == null)
            return;

        if (!used(focus)) {
            edit(rule -> rule.used(true));
        } else if (block != null && SlotRules.find(rules(), Optional.empty(), focus) != null) {
            edit(rule -> rule.used(false));
        } else {
            var rules = new ArrayList<>(rules());
            rules.remove(SlotRules.find(rules, node(), focus));
            store(rules);
        }
    }

    private void reset() {
        store(rules().stream().filter(r -> !r.node().equals(node())).toList());
    }

    private List<String> filter() {
        var rule = focus == null ? null : counting(focus);
        return rule == null ? List.of() : rule.filter();
    }

    private void filter(List<String> next) {
        edit(rule -> rule.filtered(rule.deny(), next));
    }

    private boolean add(String entry) {
        if (focus == null) {
            in.say("slots.no_focus");
            return false;
        }

        if (filter().contains(entry) || filter().size() >= SlotRules.ENTRIES) {
            in.say(filter().contains(entry) ? "note.filter_has" : "note.filter_full");
            return false;
        }

        var next = new ArrayList<>(filter());
        next.add(entry);
        picked = entry;
        filter(next);
        return true;
    }

    private void remove(String entry) {
        filter(filter().stream().filter(e -> !e.equals(entry)).toList());
    }

    /** A click on something in the inventory. */
    void take(ItemStack stack) {
        var entry = WireLook.entryOf(Kind.ITEM, stack);

        if (entry != null && focus != null && !net.minecraft.client.gui.screens.Screen.hasShiftDown() && filter().contains(entry))
            remove(entry);
        else if (entry != null)
            add(entry);
    }

    boolean filters(ItemStack stack) {
        return !stack.isEmpty() && filter().stream().anyMatch(e -> in.types(e).contains(stack.getItem()));
    }

    void addTyped() {
        var entry = line.isBlank() ? null : WireLook.parse(Kind.ITEM, line);

        if (entry == null) {
            if (!line.isBlank()) {
                ((KitEditBox) in.dev("slot_typed")).setInvalid(true);
                in.say("note.no_item", line.strip());
            }

            return;
        }

        line = "";

        if (add(entry) && in.dev("slot_typed") instanceof KitEditBox typed) {
            typed.setValue("");
            in.setFocused(typed);
        }
    }

    // ---- what it is about

    /** Opens it for an end, or closes it. */
    void open(int next) {
        if (next != end) {
            block = null;
            focus = null;
            page = 0;
        }

        end = next;
        scroll = 0;
        line = "";
        picked = null;
        ask();
    }

    /** Back from the screen of a block. */
    void back(int at, @Nullable UUID about, @Nullable Rule slot) {
        end = at;
        block = about;
        focus = slot == null ? null : slot.of(Optional.empty());
        ask();
    }

    private void pick() {
        WirePick.start(in.devChart(), new SlotView.Ask(in.devChart().data().info().id(), in.devWire(), source(), node()), end, block, focus);
    }

    private void scope(@Nullable UUID next) {
        block = next;
        picked = null;
        ask();
        in.rebuildWidgets();
    }

    private void focus(Rule slot) {
        focus = slot.of(Optional.empty());
        picked = null;
        in.rebuildWidgets();
    }

    private void go(Line to) {
        if (end != (to.source ? 0 : 1))
            in.openSlots(to.source ? 0 : 1);

        block = to.rule.node().orElse(null);
        focus = to.rule.of(Optional.empty());
        picked = null;
        var at = IntStream.range(0, nodes(to.source).size()).filter(i -> nodes(to.source).get(i).id().equals(block)).findFirst().orElse(0);
        page = Math.max(0, at - 2);
        ask();
        in.rebuildWidgets();
    }

    /** Another wire is shown. */
    void forget() {
        end = -1;
        focus = null;
        block = null;
        seen.clear();
        broken = List.of();
        listScroll = 0;
        ticks = 19;
    }

    void tick() {
        if (++ticks % 20 == 0)
            ask();
    }

    private void ask() {
        var wire = in.wire();
        var connection = Minecraft.getInstance().getConnection();

        if (wire.kind() == Kind.ITEM && (isOpen() || !wire.slots().isEmpty()) && connection != null && connection.hasChannel(SlotView.Ask.TYPE))
            PacketDistributor.sendToServer(new SlotView.Ask(in.devChart().data().info().id(), wire.id(), source(), isOpen() ? node() : Optional.of(NOBODY)));
    }

    void receive(SlotView.Slots slots) {
        if (slots.of().wire() != in.devWire())
            return;

        var before = cells();
        seen.put(List.of(slots.of().source(), slots.of().node()), slots);
        broken = slots.broken();

        // The contents are drawn as they come; only other slots need other buttons.
        if (isOpen() && (before.isEmpty() || !shape(before).equals(shape(cells())) || focus == null && !cells().isEmpty()))
            in.again();
    }

    private static List<Object> shape(List<Cell> cells) {
        return cells.stream().map(c -> (Object) List.of(c.slot, c.gone, c.tile == null || c.tile.usable())).toList();
    }

    // ---- names

    private static MutableComponent text(String key, Object... args) {
        return WireLook.text("slots." + key, args);
    }

    /** "2 slots" for the button of an end. */
    Component key(boolean source) {
        var rules = in.wire().slots().at(source);

        if (rules.isEmpty())
            return text("any");

        List<Rule> different = new ArrayList<>();
        rules.stream().filter(r -> r.use() && different.stream().noneMatch(r::same)).forEach(different::add);
        return text(different.size() == 1 ? "one" : "several", different.size());
    }

    private static MutableComponent role(Rule slot) {
        return slot.role().isEmpty() ? Component.empty() : text("role." + slot.role());
    }

    private static MutableComponent name(Rule slot) {
        return Component.literal("#" + slot.slot()).append(slot.role().isEmpty() ? "" : " ").append(role(slot));
    }

    private static Component blockName(String block) {
        return WireLook.blockName(ResourceLocation.parse(block));
    }

    /** "Furnace 2", or the block alone when there is one. */
    private Component blockName(boolean source, UUID node) {
        var nodes = nodes(source);

        for (var i = 0; i < nodes.size(); i++)
            if (nodes.get(i).id().equals(node))
                return nodes.size() == 1 ? WireLook.blockName(nodes.get(i).block()) : text("nth", WireLook.blockName(nodes.get(i).block()), i + 1);

        return Component.literal("?");
    }

    private Component scopeName(boolean source, Optional<UUID> node) {
        var nodes = nodes(source);
        return node.isPresent() ? blockName(source, node.get()) : nodes.size() == 1 ? WireLook.blockName(nodes.getFirst().block()) : text("all_of", nodes.size());
    }

    /** The side or sides a slot is on. Nothing when every one shows it. */
    private static Component sides(Cell cell) {
        var face = cell.slot.face();

        if (cell.tile != null && cell.tile.sides() == 63)
            return Component.empty();

        var around = cell.tile != null && Direction.Plane.HORIZONTAL.stream().allMatch(cell.tile::shows);
        return text(around && face.getAxis().isHorizontal() ? "face.side" : "face." + face.getName());
    }

    private boolean broken(Line line) {
        return broken.stream().anyMatch(b -> b.source() == line.source && b.rule() == line.index);
    }

    boolean broken(boolean source) {
        return broken.stream().anyMatch(b -> b.source() == source);
    }

    // ---- the panel

    void init() {
        px = in.panelX();
        var y = in.top() + 7;
        in.put("slots_end", new KitSegmentedControl(in::theme, 0, 0, INNER - 18, 16, List.of(WireLook.text("side.from"), WireLook.text("side.to")), end, in::openSlots), px, y, null);
        in.put("slots_close", new KitIconButton(in::theme, 0, 0, 16, KitSprites.Icon.CLEAR, WireLook.text("filter.close"), b -> in.openSlots(-1)), px + INNER - 16, y, null);
        y += 19;
        var nodes = nodes(source());

        if (block != null && nodes.stream().noneMatch(n -> n.id().equals(block)))
            block = null;

        // One block needs no choice, but what was its own while it was in a group has to be reached.
        if (nodes.size() > 1 || !nodes.isEmpty() && rules().stream().anyMatch(r -> r.node().filter(nodes.getFirst().id()::equals).isPresent())) {
            pills(nodes, y);
            y += 15;
        }

        captionY = y;
        tilesY = y + 11;
        y = tilesY + TILES + 2;
        in.put("slots_pick", in.key(INNER, 13, text("pick_in"), this::pick), px, y, text("pick_in.tip")).active = WirePick.available() && answer() != null
                && answer().machines().stream().anyMatch(m -> m.state() == SlotView.State.OK);
        y += 15;
        var cells = cells();

        if (focus == null || !cells.isEmpty() && cells.stream().noneMatch(c -> shows(c, focus)))
            focus = cells.stream().filter(c -> used(slotOf(c))).findFirst().or(() -> cells.stream().filter(c -> c.tile == null || c.tile.usable()).findFirst())
                    .map(c -> slotOf(c).of(Optional.empty())).orElse(null);

        scroll = Mth.clamp(scroll, 0, lastRow(cells.size()));
        var cell = cells.stream().filter(c -> focus != null && shows(c, focus)).findFirst().orElse(null);
        var on = focus != null && used(focus);
        var useKey = new KitButton(in::theme, 0, 0, INNER - 42, 16, text("use"), b -> toggle()) {
            @Override
            protected void renderLabel(GuiGraphics g, int color, int yOff) {
                var font = Minecraft.getInstance().font;
                var w = font.width(getMessage()) + (on ? 11 : 0);
                int x = getX() + (width - w) / 2, ty = getY() + 4 + yOff;

                if (on) {
                    color = GuiKitTheme.ensureContrast(GREEN, KitButton.isHot(this) ? theme().btnHoverBg : theme().btnBg, 4.5);
                    KitSprites.drawMask(g, TICK, x, ty + 1, color);
                    x += 11;
                }

                g.drawString(font, getMessage(), x, ty, color, false);
            }
        };
        in.put("slot_use", useKey, px, y, text(on ? "used.tip" : "use.tip")).active = focus != null && (on || cell == null || cell.gone || cell.tile.usable());
        in.put("slot_reset", in.key(40, 16, text("reset"), this::reset), px + INNER - 40, y, text(block == null ? "reset.all.tip" : "reset.tip")).active = rules().stream()
                .anyMatch(r -> r.node().equals(node()));
        y += 20;
        editY = y;
        var rule = focus == null ? null : counting(focus);
        var mode = new KitSegmentedControl(in::theme, 0, 0, 62, 16, List.of(text("allow"), text("deny")), rule != null && rule.deny() ? 1 : 0,
                i -> edit(r -> r.filtered(i == 1, r.filter())));
        in.put("slot_mode", mode, px + INNER - 62, y, text("mode.tip")).active = focus != null;
        entriesY = y + 18;
        y = entriesY + ROWS * CELL + 2;

        if (picked == null || !filter().contains(picked))
            picked = filter().isEmpty() ? null : filter().getFirst();

        if (picked != null) {
            var entry = picked;
            in.put("slot_remove", in.key(42, 16, WireLook.text("filter.remove"), () -> remove(entry)), px + INNER - 42, y, null);
        }

        y += 17;
        var hint = WireLook.text("filter.hint.item");
        var typed = SearchAssist.entryBox(new KitEditBox(in::theme, Minecraft.getInstance().font, 0, 0, INNER - 18, 16, hint).setPlaceholder(hint));
        typed.setMaxLength(128);
        typed.setValue(line);
        typed.setResponder(s -> {
            line = s;
            typed.setInvalid(false);
        });
        in.put("slot_typed", typed, px, y, WireLook.text("filter.tip"));
        in.put("slot_add", in.key(16, 16, Component.literal("+"), this::addTyped), px + INNER - 16, y, WireLook.text("add.tip"));
        noteY = y + 19;
    }

    private void pills(List<NodeRef> nodes, int y) {
        var all = nodes.size() <= 5;
        var shown = all ? nodes.size() : 3;
        page = all ? 0 : Mth.clamp(page, 0, nodes.size() - shown);
        pill("scope_all", text("all"), null, 24, px, y, text("all.tip", nodes.size()));
        int x = px + 26, w = all ? 15 : 17;

        if (!all) {
            in.put("scope_prev", in.key(12, 13, Component.literal("<"), () -> turn(-shown)), x, y, null).active = page > 0;
            in.put("scope_next", in.key(12, 13, Component.literal(">"), () -> turn(shown)), px + INNER - 12, y, null).active = page + shown < nodes.size();
            x += 14;
        }

        for (var i = page; i < page + shown; i++) {
            var node = nodes.get(i);
            pill("scope_" + (i + 1), Component.literal("" + (i + 1)), node.id(), w, x, y,
                    Component.empty().append(blockName(source(), node.id())).append("\n").append(Component.empty().append(WireLook.place(node)).withStyle(ChatFormatting.GRAY)));
            x += w + (all ? 2 : 1);
        }
    }

    private void turn(int by) {
        page += by;
        in.rebuildWidgets();
    }

    /** With a dot where something is set. */
    private void pill(String key, Component label, @Nullable UUID about, int w, int x, int y, Component tip) {
        var set = rules().stream().anyMatch(r -> r.node().equals(Optional.ofNullable(about)));
        var gone = about != null && broken.stream().anyMatch(b -> b.source() == source() && b.node().equals(about));
        var pill = new KitButton(in::theme, 0, 0, w, 13, label, b -> scope(about)) {
            @Override
            protected void renderLabel(GuiGraphics g, int color, int yOff) {
                // Three figures would touch the edges.
                var font = Minecraft.getInstance().font;
                g.drawString(font, getMessage(), getX() + (width - font.width(getMessage()) + 1) / 2, getY() + 3 + yOff, color, false);

                if (set || gone)
                    g.fill(getX() + width - 4, getY() + 2, getX() + width - 2, getY() + 4, gone ? RED : about == null ? GREEN : isSelected() ? 0xFF1B4F6B : BLUE);
            }
        };
        in.put(key, pill.setSelected(java.util.Objects.equals(block, about)), x, y, tip);
    }

    private static int lastRow(int cells) {
        return large(cells) ? 0 : Math.max(0, (cells + COLUMNS - 1) / COLUMNS - GRID);
    }

    /** The corner of a slot that is in sight, or null. */
    private int @Nullable [] place(int i, int count) {
        if (large(count)) {
            int of = Math.max(3, count), w = INNER / of;
            return new int[] { px + i * w, tilesY, w - (i == of - 1 ? 0 : 1), TILES };
        }

        var row = i / COLUMNS - scroll;
        return row < 0 || row >= GRID ? null : new int[] { px + i % COLUMNS * CELL, tilesY + row * (CELL + 1), CELL, CELL };
    }

    private static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private int cellAt(double mx, double my) {
        var count = cells().size();

        for (var i = 0; i < count; i++)
            if (place(i, count) instanceof int[] at && in(mx, my, at[0], at[1], at[2], at[3]))
                return i;

        return -1;
    }

    private int entryAt(double mx, double my) {
        var i = in(mx, my, px, entriesY, INNER, ROWS * CELL) ? (int) (my - entriesY) / CELL * COLUMNS + (int) (mx - px) / CELL : -1;
        return i < filter().size() ? i : -1;
    }

    /** In three quarters or so, always whole pixels of the screen; full size where that would be too small to read. */
    private static float small() {
        var scale = Minecraft.getInstance().getWindow().getGuiScale();
        return scale >= 3 ? (float) ((scale - 1) / scale) : 1;
    }

    /** Whether that many have room for their names. Four do where the letters can be smaller. */
    private static boolean large(int count) {
        return count <= 3 || count == 4 && small() < 1;
    }

    private void small(GuiGraphics g, String text, int cx, int y, int w, int color) {
        var font = Minecraft.getInstance().font;
        var scale = small();
        text = in.devChart().cut(text, (int) (w / scale));
        g.pose().pushPose();
        g.pose().translate(cx - Math.round(font.width(text) * scale / 2), y, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(font, text, 0, 0, color, false);
        g.pose().popPose();
    }

    /** "#0 Extra" where there is room for it beside the two keys. */
    private Component heading() {
        if (focus == null)
            return text("slot_none");

        var name = name(focus);
        return !focus.role().isEmpty() && Minecraft.getInstance().font.width(name) <= INNER - 64 ? name : text("slot", focus.slot());
    }

    void background(GuiGraphics g) {
        var font = Minecraft.getInstance().font;
        var theme = in.theme();
        g.drawString(font, caption(), px, captionY, theme.muted, false);
        theme.drawDivider(g, px, editY - 3, INNER);
        g.drawString(font, heading(), px, editY + 5, theme.text, false);

        for (var i = 0; i < SlotRules.ENTRIES; i++)
            KitSprites.drawSlot(g, theme, px + i % COLUMNS * CELL, entriesY + i / COLUMNS * CELL);

        var nameY = entriesY + ROWS * CELL + 7;

        if (picked != null)
            g.drawString(font, in.devChart().cut(WireLook.entryName(Kind.ITEM, picked).getString(), INNER - 45), px, nameY, theme.text, false);
        else
            g.drawString(font, in.devChart().cut(text(focus == null ? "pick" : "anything").getString(), INNER), px, nameY, theme.muted, false);

        var gone = focus != null && cells().stream().anyMatch(c -> c.gone && shows(c, focus));
        var y = noteY;

        for (var part : font.split(note(gone), INNER)) {
            if (y + 9 > in.top() + in.tall() - 5)
                break;

            g.drawString(font, part, px, y, gone ? GuiKitTheme.ensureContrast(RED, theme.panelBg, 4.5) : theme.muted, false);
            y += 10;
        }
    }

    private String caption() {
        Component about = scopeName(source(), node());

        if (block != null)
            about = text(rules().stream().anyMatch(r -> r.node().equals(node())) ? "own" : "like_all", about);

        return in.devChart().cut(about.getString(), INNER);
    }

    /** What the player should know about what is in view. */
    private Component note(boolean gone) {
        if (gone)
            return text("gone", name(focus));

        var answer = answer();
        var shared = focus != null && block != null && SlotRules.find(rules(), node(), focus) == null && SlotRules.find(rules(), Optional.empty(), focus) != null;

        if (answer != null && answer.machines().stream().anyMatch(m -> m.total() > m.tiles().size()))
            return text("first", SlotView.SHOWN);

        return shared ? text("from_all", name(focus)) : rules().isEmpty() ? text("note.any") : text(source() ? "note.from" : "note.to");
    }

    void render(GuiGraphics g, int mouseX, int mouseY, List<Component> lines) {
        var cells = cells();
        var font = Minecraft.getInstance().font;
        var theme = in.theme();

        if (cells.isEmpty()) {
            var answer = answer();
            var state = answer == null ? "looking" : answer.machines().isEmpty() ? "unknown" : switch (answer.machines().getFirst().state()) {
                case UNLOADED -> "unloaded";
                case NETWORK -> "network";
                case OK -> "none";
            };
            var y = tilesY + 8;

            for (var part : font.split(text("state." + state), INNER)) {
                g.drawString(font, part, px, y, theme.muted, false);
                y += 10;
            }
        }

        for (var i = 0; i < cells.size(); i++)
            if (place(i, cells.size()) instanceof int[] at)
                cell(g, cells.get(i), at, large(cells.size()));

        if (lastRow(cells.size()) > 0) {
            int h = GRID * (CELL + 1) - 1, rows = GRID + lastRow(cells.size()), thumb = Math.max(4, h * GRID / rows), y = tilesY + (h - thumb) * scroll / lastRow(cells.size());
            g.fill(px + INNER + 1, tilesY, px + INNER + 4, tilesY + h, theme.scrollTrack | 0xFF000000);
            g.fill(px + INNER + 1, y, px + INNER + 4, y + thumb, theme.accentBlue);
        }

        var entries = filter();

        for (var i = 0; i < entries.size(); i++) {
            int x = px + i % COLUMNS * CELL, y = entriesY + i / COLUMNS * CELL;

            if (entries.get(i).equals(picked))
                in.lit(g, x, y, CELL);

            in.icon(g, entries.get(i), x + 1, y + 1);
        }

        int over = cellAt(mouseX, mouseY), entry = entryAt(mouseX, mouseY);

        if (over >= 0)
            tip(cells.get(over), lines);

        if (entry >= 0) {
            lines.add(WireLook.entryName(Kind.ITEM, entries.get(entry)));
            lines.add(WireLook.text("filter.click.entry").withStyle(ChatFormatting.GRAY));
        }
    }

    private void tip(Cell cell, List<Component> lines) {
        var slot = slotOf(cell);
        var side = sides(cell);
        lines.add(Component.empty().append(name(slot)).append(side.getString().isEmpty() ? "" : " \u00b7 ").append(side));

        if (answer() != null && answer().machines().size() > 1)
            lines.add(Component.empty().append(blockName(slot.block())).withStyle(ChatFormatting.GRAY));

        if (cell.gone)
            lines.add(text("gone.short").withStyle(ChatFormatting.RED));
        else if (!cell.tile.stack().isEmpty())
            lines.add(Component.literal(cell.tile.stack().getCount() + "x ").append(cell.tile.stack().getHoverName()).withStyle(ChatFormatting.GRAY));

        if (used(slot))
            lines.add(what(counting(slot)).withStyle(ChatFormatting.GREEN));
        else if (!cell.gone && !cell.tile.usable())
            lines.add(text("output").withStyle(ChatFormatting.GRAY));
    }

    private static MutableComponent what(Rule rule) {
        if (!rule.use())
            return text("off");

        var names = WireLook.joined(Kind.ITEM, rule.filter(), 4);
        return rule.filter().isEmpty() ? text("takes.any") : text(rule.deny() ? "takes.not" : "takes", names);
    }

    private void cell(GuiGraphics g, Cell cell, int[] at, boolean large) {
        var theme = in.theme();
        int x = at[0], y = at[1], w = at[2], h = at[3];
        var slot = slotOf(cell);
        boolean on = used(slot), lit = focus != null && shows(cell, focus), dim = !on && !cell.gone && !cell.tile.usable();
        int ground = theme.slotBg | 0xFF000000, ix = x + (w - 16) / 2, iy = large ? y + 11 : y + 1;

        if (large) {
            g.fill(x, y, x + w, y + h, theme.slotShade | 0xFF000000);
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, ground);
        } else {
            KitSprites.drawSlot(g, theme, x, y);
        }

        if (cell.tile != null && !cell.tile.stack().isEmpty()) {
            g.renderItem(cell.tile.stack(), ix, iy);
            g.renderItemDecorations(Minecraft.getInstance().font, cell.tile.stack(), ix, iy);
        } else if (on && !counting(slot).filter().isEmpty() && !counting(slot).deny()) {
            // What it waits for, faint.
            in.icon(g, counting(slot).filter().getFirst(), ix, iy);
            g.pose().pushPose();
            g.pose().translate(0, 0, 210);
            g.fill(ix, iy, ix + 16, iy + 16, ground & 0xFFFFFF | 0xA0000000);
            g.pose().popPose();
        }

        g.pose().pushPose();
        g.pose().translate(0, 0, 220);

        if (dim)
            g.fill(x + 1, y + 1, x + w - 1, y + h - 1, ground & 0xFFFFFF | 0x90000000);

        if (large) {
            var ink = GuiKitTheme.ensureContrast(dim ? theme.muted : theme.text, ground, 4.5);
            // At full size there is only room for one of them.
            var name = small() < 1 && w > 30 || slot.role().isEmpty() ? name(slot) : role(slot);
            small(g, name.getString(), x + w / 2, y + 3, w - 2, cell.gone ? GuiKitTheme.ensureContrast(RED, ground, 4.5) : ink);
            small(g, (cell.gone ? text("gone.short") : sides(cell)).getString(), x + w / 2, y + h - 9, w - 2,
                    cell.gone ? GuiKitTheme.ensureContrast(RED, ground, 4.5) : GuiKitTheme.ensureContrast(lit ? BLUE : theme.muted, ground, 4.5));
        }

        if (on) {
            int tx = x + w - 10, ty = large ? y + 11 : y;
            g.fill(tx, ty, tx + 9, ty + 8, 0xFF17401C);
            KitSprites.drawMask(g, TICK, tx + 1, ty + 1, 0xFF7BE36A);
        }

        if (on || cell.gone)
            g.renderOutline(x, y, w, h, cell.gone ? RED : GREEN);

        if (lit)
            g.renderOutline(x, y, w, h, theme.dark ? theme.btnSelectedBg | 0xFF000000 : 0xFF1F7FC0);

        g.pose().popPose();
    }

    // ---- the list of all rules, in the window

    /** Whether the window shows it: then the filters make room. */
    boolean lists() {
        return in.wire().kind() == Kind.ITEM && (isOpen() || !in.wire().slots().isEmpty());
    }

    private int listY() {
        return in.filtersEnd() + 3;
    }

    private int listRows() {
        return Math.max(0, (in.inventoryY() - 12 - listY()) / LINE);
    }

    private List<Line> list() {
        List<Line> list = new ArrayList<>();
        Wire wire = in.wire();

        for (var source : new boolean[] { true, false }) {
            var rules = wire.slots().at(source);
            List<Optional<UUID>> scopes = new ArrayList<>(List.of(Optional.empty()));
            nodes(source).forEach(n -> scopes.add(Optional.of(n.id())));

            for (var scope : scopes)
                for (var i = 0; i < rules.size(); i++)
                    if (rules.get(i).node().equals(scope))
                        list.add(new Line(source, i, rules.get(i)));
        }

        return list;
    }

    private MutableComponent title(Line line, boolean both) {
        var title = Component.empty();

        if (both)
            title.append(WireLook.text(line.source ? "side.from" : "side.to")).append(" ");

        return title.append(scopeName(line.source, line.rule.node())).append(" \u00b7 ").append(name(line.rule));
    }

    void renderList(GuiGraphics g, int mouseX, int mouseY, List<Component> lines) {
        if (!lists())
            return;

        var font = Minecraft.getInstance().font;
        var theme = in.theme();
        int x = in.rightX(), y = listY(), w = WireSettingsScreen.RIGHT_W, rows = listRows();
        var list = list();
        listScroll = Mth.clamp(listScroll, 0, Math.max(0, list.size() - rows));

        if (list.isEmpty()) {
            for (var part : font.split(text("list.empty"), w)) {
                g.drawString(font, part, x, y + 4, theme.muted, false);
                y += 10;
            }

            return;
        }

        var both = !in.wire().slots().from().isEmpty() && !in.wire().slots().to().isEmpty();
        var more = list.size() > rows;
        var wide = more ? w - 5 : w;

        for (var i = 0; i < Math.min(rows, list.size()); i++, y += LINE) {
            var line = list.get(i + listScroll);
            var rule = line.rule;
            boolean here = isOpen() && line.source == source() && rule.node().equals(node()) && focus != null && rule.same(focus), wrong = broken(line);
            var over = in(mouseX, mouseY, x, y, wide, LINE);
            var ground = here ? theme.rowSelBg : over ? theme.rowHoverBg : theme.rowBg;
            g.fill(x, y, x + wide, y + LINE - 1, ground | 0xFF000000);
            var ink = GuiKitTheme.ensureContrast(wrong ? RED : theme.rowText, ground | 0xFF000000, wrong ? 4.5 : 7);
            var right = x + wide - 2;
            var muted = GuiKitTheme.ensureContrast(theme.rowMuted, ground | 0xFF000000, 4.5);

            if (wrong || !rule.use() || rule.filter().isEmpty()) {
                var says = text(wrong ? "gone.short" : !rule.use() ? "off" : "takes.any").getString();
                right -= font.width(says);
                g.drawString(font, says, right, y + 1, wrong ? ink : muted, false);
            } else {
                var shown = Math.min(5, rule.filter().size());

                for (var n = shown - 1; n >= 0; n--) {
                    right -= 9;
                    g.pose().pushPose();
                    g.pose().translate(right, y + 0.5, 0);
                    g.pose().scale(0.5F, 0.5F, 0.5F);
                    in.icon(g, rule.filter().get(n), 0, 0);
                    g.pose().popPose();
                }

                if (rule.deny() || rule.filter().size() > shown) {
                    var says = (rule.deny() ? text("not").getString() : "") + (rule.filter().size() > shown ? "+" + (rule.filter().size() - shown) : "");
                    right -= font.width(says) + 2;
                    g.drawString(font, says, right, y + 1, muted, false);
                }
            }

            g.drawString(font, in.devChart().cut(title(line, both).getString(), right - x - 5), x + 2, y + 1, ink, false);

            if (over) {
                lines.add(title(line, true));
                lines.add(wrong ? text("gone", name(rule)).withStyle(ChatFormatting.RED) : what(rule).withStyle(ChatFormatting.GRAY));
                lines.add(text("list.click").withStyle(ChatFormatting.GRAY));
            }
        }

        if (more) {
            int h = rows * LINE - 1, thumb = Math.max(4, h * rows / list.size()), top = listY() + (h - thumb) * listScroll / (list.size() - rows);
            g.fill(x + w - 3, listY(), x + w, listY() + h, theme.scrollTrack | 0xFF000000);
            g.fill(x + w - 3, top, x + w, top + thumb, theme.accentBlue);
        }
    }

    private int lineAt(double mx, double my) {
        var i = lists() && in(mx, my, in.rightX(), listY(), WireSettingsScreen.RIGHT_W, listRows() * LINE) ? (int) (my - listY()) / LINE + listScroll : -1;
        return i < list().size() ? i : -1;
    }

    // ---- input

    boolean click(double mx, double my, int button) {
        var line = lineAt(mx, my);

        if (line >= 0) {
            go(list().get(line));
            return true;
        }

        if (!isOpen())
            return false;

        int cell = cellAt(mx, my), entry = entryAt(mx, my);

        if (cell >= 0) {
            focus(slotOf(cells().get(cell)));
        } else if (entry >= 0) {
            picked = filter().get(entry);

            if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT)
                remove(picked);
            else
                in.rebuildWidgets();
        }

        return cell >= 0 || entry >= 0;
    }

    boolean scrolled(double mx, double my, double by) {
        var step = (int) Math.signum(by);

        if (lists() && in(mx, my, in.rightX(), listY(), WireSettingsScreen.RIGHT_W, listRows() * LINE)) {
            listScroll = Mth.clamp(listScroll - step, 0, Math.max(0, list().size() - listRows()));
            return true;
        }

        if (!isOpen() || !in(mx, my, px, tilesY, INNER + 6, TILES))
            return false;

        scroll = Mth.clamp(scroll - step, 0, lastRow(cells().size()));
        return true;
    }

    // ---- what the window says

    /** Above the inventory, instead of its usual words. */
    Component inventoryTitle() {
        return focus == null ? text("slot_none") : text("inventory", focus.slot());
    }

    Component inventoryTip() {
        return focus == null ? text("no_focus") : text("inventory.put", focus.slot());
    }

    // ---- hooks for the checks

    /** The middle of the slot with that number, of an entry of its filter, of a line of the list; null when it is not in sight. */
    double @Nullable [] devCell(int slot) {
        var cells = cells();

        for (var i = 0; i < cells.size(); i++)
            if (cells.get(i).slot.slot() == slot && place(i, cells.size()) instanceof int[] at)
                return new double[] { at[0] + at[2] / 2.0, at[1] + at[3] / 2.0 };

        return null;
    }

    double[] devEntry(int i) {
        return new double[] { px + i % COLUMNS * CELL + 9, entriesY + i / COLUMNS * CELL + 9 };
    }

    double[] devLine(int i) {
        return new double[] { in.rightX() + 20, listY() + (i - listScroll) * LINE + 4 };
    }

    List<String> devLines() {
        return list().stream().map(l -> title(l, true).getString() + ": " + (broken(l) ? "gone" : what(l.rule).getString())).toList();
    }

    int devRows() {
        return listRows();
    }

    @Nullable Rule devFocus() {
        return focus;
    }

    /** What is drawn here and is no widget, for the check whether anything lies over anything: x, y, width, height. */
    List<int[]> devParts() {
        List<int[]> parts = new ArrayList<>();

        if (lists())
            parts.add(new int[] { in.rightX(), listY(), WireSettingsScreen.RIGHT_W, listRows() * LINE });

        if (isOpen()) {
            parts.add(new int[] { px, captionY, INNER, 9 });
            parts.add(new int[] { px, tilesY, INNER, TILES });
            parts.add(new int[] { px, entriesY, INNER, ROWS * CELL });
            parts.add(new int[] { px, noteY, INNER, 9 });
        }

        return parts;
    }
}
