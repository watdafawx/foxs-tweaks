package dev.watdafawx.foxstweaks.client.wires;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.Box;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireSnapshot;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitScrollbar;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

/**
 * One box up close: what comes in on its left, what it sends out on its right, a straight lane for every wire. Drawn in
 * its own units, which are smaller than GUI pixels where the chart is narrow (large GUI scales).
 */
final class WireFocus {
    private static final int PITCH = 42, BOX_H = 32, HEAD = 26, FOOT = 30, PAD = 12, MIN_W = 400;

    private record Lane(Wire wire, Box other, boolean in, int middle) {
    }

    private final Font font = Minecraft.getInstance().font;
    private final WireChart chart;
    private final List<Lane> lanes = new ArrayList<>();
    /** What does not fit, and how far down it is; left, then right. */
    private final int[] hidden = new int[2], scroll = new int[2];
    private GuiKitTheme theme;
    private WireSnapshot data;
    private Box box;
    private double zoom = 1;
    private int x, y, w, h, wide, high, hubW, boxW, hubTop, hubBottom;

    WireFocus(WireChart chart) {
        this.chart = chart;
    }

    void area(int left, int top, int width, int height) {
        x = left;
        y = top;
        w = width;
        h = height;
        var scale = Minecraft.getInstance().getWindow().getGuiScale();
        var levels = WireChart.levels().stream().filter(l -> l <= 1 && l * scale >= 0.99).toList();
        zoom = levels.stream().filter(l -> width / l >= MIN_W).max(Double::compare).orElse(levels.getFirst());
        wide = (int) (w / zoom);
        high = (int) (h / zoom);
        hubW = Mth.clamp(wide * 17 / 100, 72, 120);
        boxW = Mth.clamp(wide * 22 / 100, 96, 128);
    }

    void show(GuiKitTheme theme, WireSnapshot data, Box box) {
        if (this.box == null || this.box.id() != box.id())
            scroll[0] = scroll[1] = 0;

        this.theme = theme;
        this.data = data;
        this.box = box;
        place();
    }

    private void place() {
        lanes.clear();
        var tallest = 0;

        for (var in : new boolean[] { true, false }) {
            // Wires of the same neighbour lie next to each other.
            Map<Integer, List<Wire>> near = new LinkedHashMap<>();

            for (var wire : data.graph().wires().values())
                if ((in ? wire.to() : wire.from()) == box.id())
                    near.computeIfAbsent(in ? wire.from() : wire.to(), k -> new ArrayList<>()).add(wire);

            // From top to bottom as on the overview.
            var wires = near.entrySet().stream().sorted(Comparator.comparingDouble(e -> chart.boxY(data.graph().boxes().get(e.getKey()))))
                    .flatMap(e -> e.getValue().stream()).toList();
            int side = in ? 0 : 1, room = bottom() - HEAD, height = wires.size() * PITCH;
            hidden[side] = Math.max(0, height - room);
            scroll[side] = Mth.clamp(scroll[side], 0, hidden[side]);
            tallest = Math.max(tallest, height);
            var at = HEAD + Math.max(0, (room - height) / 2) - scroll[side];

            for (var wire : wires) {
                lanes.add(new Lane(wire, data.graph().boxes().get(in ? wire.from() : wire.to()), in, at + PITCH / 2));
                at += PITCH;
            }
        }

        var hub = Math.min(bottom() - HEAD, Math.max(tallest - PITCH + BOX_H, 104));
        hubTop = (HEAD + bottom() - hub) / 2;
        hubBottom = hubTop + hub;
    }

    private int bottom() {
        return high - FOOT;
    }

    private int hubX() {
        return (wide - hubW) / 2;
    }

    private int boxX(Lane lane) {
        return lane.in ? PAD : wide - PAD - boxW;
    }

    private int laneX(Lane lane) {
        return lane.in ? PAD + boxW : hubX() + hubW;
    }

    private int laneW() {
        return hubX() - PAD - boxW;
    }

    private Component addText(boolean in) {
        return WireLook.text(in ? "wire_from" : "wire_to");
    }

    private int addW(boolean in) {
        return font.width(addText(in)) + 16;
    }

    /** Below the box in the middle, each on the side its wire will be on; the corners are the screen's. */
    private int addX(boolean in) {
        return in ? wide / 2 - 3 - addW(true) : wide / 2 + 3;
    }

    // ---- what is under the mouse

    private double localX(double screenX) {
        return (screenX - x) / zoom;
    }

    private double localY(double screenY) {
        return (screenY - y) / zoom;
    }

    private double[] screen(double localX, double localY) {
        return new double[] { x + localX * zoom, y + localY * zoom };
    }

    private boolean inRows(double localY) {
        return localY >= HEAD && localY < bottom();
    }

    @Nullable
    Box boxAt(double mouseX, double mouseY) {
        double lx = localX(mouseX), ly = localY(mouseY);

        if (lx >= hubX() && lx < hubX() + hubW && ly >= hubTop && ly < hubBottom)
            return box;

        return !inRows(ly) ? null : lanes.stream().filter(l -> lx >= boxX(l) && lx < boxX(l) + boxW && Math.abs(ly - l.middle) <= BOX_H / 2.0)
                .map(Lane::other).findFirst().orElse(null);
    }

    @Nullable
    Wire wireAt(double mouseX, double mouseY) {
        double lx = localX(mouseX), ly = localY(mouseY);
        return !inRows(ly) ? null : lanes.stream().filter(l -> lx >= laneX(l) && lx < laneX(l) + laneW() && Math.abs(ly - l.middle) < PITCH / 2.0)
                .map(Lane::wire).findFirst().orElse(null);
    }

    /** Over "Wire from" (true) or "Wire to" (false), or neither. */
    @Nullable
    Boolean addAt(double mouseX, double mouseY) {
        double lx = localX(mouseX), ly = localY(mouseY);

        if (ly < high - 24 || ly >= high - 6)
            return null;

        for (var in : new boolean[] { true, false })
            if (lx >= addX(in) && lx < addX(in) + addW(in))
                return in;

        return null;
    }

    /** The side whose scrollbar is here: 0 left, 1 right, -1 none. */
    int barAt(double mouseX, double mouseY) {
        double lx = localX(mouseX);
        var side = lx < PAD ? 0 : lx >= wide - PAD ? 1 : -1;
        return side >= 0 && hidden[side] > 0 && inRows(localY(mouseY)) ? side : -1;
    }

    void scrollTo(int side, double mouseY) {
        double span = bottom() - HEAD - KitScrollbar.THUMB_H;
        scroll[side] = (int) Math.round(hidden[side] * Mth.clamp((localY(mouseY) - HEAD - KitScrollbar.THUMB_H / 2.0) / span, 0, 1));
        place();
    }

    void wheel(double mouseX, int steps) {
        scroll[localX(mouseX) < wide / 2.0 ? 0 : 1] -= steps * PITCH;
        place();
    }

    // ---- drawing

    void render(GuiGraphics g, int mouseX, int mouseY, Set<Integer> selected, int selectedWire, @Nullable Box pulling) {
        WireChart.canvas(g, x, y, w, h, x + w / 2.0, y + h / 2.0, 12);
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale((float) zoom, (float) zoom, 1);
        heading(g, true);
        heading(g, false);

        for (var in : new boolean[] { true, false }) {
            var hot = pulling == null && Boolean.valueOf(in).equals(addAt(mouseX, mouseY));
            theme.drawButtonBg(g, addX(in), high - 24, addW(in), 18, true, hot);
            g.drawString(font, addText(in), addX(in) + 8, theme.buttonTextY(high - 24, 18, true, hot), hot ? theme.btnHoverText : theme.btnText, false);
        }

        g.flush();
        g.enableScissor(x, y + (int) (HEAD * zoom), x + w, y + (int) (bottom() * zoom));
        var target = boxAt(mouseX, mouseY);
        var hotWire = pulling == null ? wireAt(mouseX, mouseY) : null;

        for (var lane : lanes) {
            if (lane.middle < HEAD - PITCH || lane.middle > bottom() + PITCH)
                continue;

            lane(g, lane, lane.wire.id() == selectedWire, hotWire == lane.wire);
            neighbour(g, lane, selected.contains(lane.other.id()), target != null && target.id() == lane.other.id(), pulling != null && target != pulling);
        }

        hub(g, selected.contains(box.id()), pulling != null && target == box && pulling != box);

        for (var lane : lanes)
            if (lane.middle > HEAD - PITCH && lane.middle < bottom() + PITCH) {
                var ink = ink(lane.wire);
                WireChart.port(g, laneX(lane), lane.middle, 0, ink, true);
                WireChart.port(g, laneX(lane) + laneW(), lane.middle, 0, ink, true);
            }

        for (var side = 0; side < 2; side++)
            if (hidden[side] > 0) {
                var track = bottom() - HEAD;
                KitScrollbar.paint(g, theme, side == 0 ? 2 : wide - 2 - KitScrollbar.SMALL_W, HEAD, KitScrollbar.SMALL_W, track,
                        HEAD + (track - KitScrollbar.THUMB_H) * scroll[side] / hidden[side], true, false);
            }

        WireChart.clearDepth(g);

        if (pulling != null)
            new WirePath((float) pullX, (float) pullY, (float) localX(mouseX), (float) localY(mouseY)).ribbon(g, (float) (2 / zoom), 0, WireChart.PULL);

        g.flush();
        g.disableScissor();
        g.pose().popPose();
    }

    private double pullX, pullY;

    void pullFrom(double mouseX, double mouseY) {
        pullX = localX(mouseX);
        pullY = localY(mouseY);
    }

    private void heading(GuiGraphics g, boolean in) {
        var count = lanes.stream().filter(l -> l.in == in).count();
        var text = WireLook.text(count == 0 ? in ? "in.none" : "out.none" : in ? "in" : "out", count);
        g.drawString(font, text, in ? PAD : wide - PAD - font.width(text), 10, WireChart.quiet(), false);
    }

    private void lane(GuiGraphics g, Lane lane, boolean selected, boolean hot) {
        var status = WireLook.status(data.status(), lane.wire);
        var off = status == Status.OFF;
        var color = off ? WireChart.quiet() : WireChart.color(lane.wire.kind());
        int left = laneX(lane), width = laneW(), middle = lane.middle;

        var moving = chart.moving(lane.wire);
        var ink = ink(lane.wire);

        if (selected || hot)
            g.fill(left, middle - 17, left + width, middle + 17, WireChart.faded(color, selected ? 0.24F : 0.12F));

        var path = new WirePath(left + 3, middle, left + width - 7, middle);
        var thick = (ink == WireChart.IDLE ? 1 : 2) + (selected ? 1 : 0);

        if (off || status == Status.UNLOADED || status == Status.PAUSED)
            path.dashes(g, thick, 0, 6, 11, 0, ink);
        else
            path.ribbon(g, thick, 0, ink);

        if (moving)
            path.dashes(g, thick, 0, 6, 16, WireChart.beat() * 16, WireChart.bright(ink));

        WireChart.arrow(g, left + width - 4, middle, 1, ink);

        // As many arrow heads as steps up, so it reads without knowing the colours.
        var tier = WireLook.tier(data, lane.wire);
        var says = WireLook.speaks(status) ? (status == Status.NOTHING_TO_MOVE && lane.wire.kind().moves() ? WireLook.text("lane.idle") : WireLook.briefly(data, lane.wire, status)).getString() : "";
        var heads = tier == Tier.BASIC ? 0 : 10 + tier.ordinal() * 5;

        // Beside the status, or not at all: what is wrong matters more than how fast it would be.
        if (font.width(says) > width - heads - 4)
            heads = 0;

        for (var i = 0; heads > 0 && i < tier.ordinal(); i++)
            WireChart.arrow(g, left + 12 + i * 5, middle + 11, 1, off ? WireChart.quiet() : WireLook.color(tier));

        g.flush();
        centred(g, WireLook.what(lane.wire).getString(), left, width, middle - 13, color);

        if (!says.isEmpty())
            centred(g, says, left + heads, width - heads, middle + 6, WireChart.color(status));
    }

    /** The kind is written in its colour above the lane; the line itself only has it while something runs. */
    private int ink(Wire wire) {
        var status = WireLook.status(data.status(), wire);
        return WireLook.problem(status) ? WireChart.color(status) : chart.moving(wire) || status == Status.CRAFTING ? WireChart.color(wire.kind()) : WireChart.IDLE;
    }

    private void centred(GuiGraphics g, String text, int left, int width, int top, int color) {
        var fits = chart.cut(text, width - 4);
        g.drawString(font, fits, left + (width - font.width(fits)) / 2, top, color, false);
    }

    private void neighbour(GuiGraphics g, Lane lane, boolean selected, boolean hot, boolean target) {
        var graph = data.graph();
        int left = boxX(lane), top = lane.middle - BOX_H / 2, room = boxW - 30;
        var linked = WireLook.linked(graph, lane.other);
        var edge = hot && target ? WireChart.PULL : selected ? WireChart.CARD_PICKED_EDGE : hot ? WireChart.quiet()
                : linked != null ? WireLook.color(linked.color(), WireChart.GROUND) : WireChart.CARD_EDGE;
        var stripe = linked != null ? WireLook.color(linked.color(), WireChart.GROUND) : chart.moving(lane.wire) ? WireChart.color(lane.wire.kind()) : WireChart.IDLE;
        WireChart.card(g, left, top, boxW, BOX_H, edge, selected, WireLook.size(graph, lane.other) > 1, stripe, linked != null);
        g.fill(left + 5, top + 7, left + 23, top + 25, 0xFF15161F);
        chart.icon(g, WireLook.icon(graph, lane.other), left + 6, top + 8, WireChart.CARD_TEXT);
        var name = WireLook.title(graph, lane.other).getString();
        var gone = lane.other.nodes().stream().anyMatch(data.unloaded()::contains);

        // Where it is from matters more than the end of a long name.
        if (font.width(name) <= room || gone || linked != null) {
            var small = gone ? WireLook.text("unloaded") : WireLook.subtitle(graph, lane.other);
            g.drawString(font, chart.cut(name, room), left + 27, top + 7, WireChart.CARD_TEXT, false);
            g.drawString(font, chart.cut(small.getString(), room), left + 27, top + 18,
                    gone ? WireChart.color(Status.UNLOADED) : selected ? WireChart.CARD_TEXT : WireChart.CARD_MUTED, false);
            return;
        }

        // A long name is worth more than the small line.
        var first = font.plainSubstrByWidth(name, room);
        var space = first.lastIndexOf(' ');
        first = space > 0 ? first.substring(0, space) : first;
        g.drawString(font, first, left + 27, top + 7, WireChart.CARD_TEXT, false);
        g.drawString(font, chart.cut(name.substring(first.length()).strip(), room), left + 27, top + 18, WireChart.CARD_TEXT, false);
    }

    private void hub(GuiGraphics g, boolean selected, boolean target) {
        var graph = data.graph();
        int left = hubX(), middle = left + hubW / 2;
        var linked = WireLook.linked(graph, box);
        var edge = target ? WireChart.PULL : selected ? WireChart.CARD_PICKED_EDGE : WireChart.quiet();
        WireChart.card(g, left, hubTop, hubW, hubBottom - hubTop, edge, false, WireLook.size(graph, box) > 1, WireChart.CARD, false);

        if (linked != null)
            g.fill(left + 2, hubTop + 1, left + hubW - 2, hubTop + 5, WireLook.color(linked.color(), WireChart.GROUND));

        var gone = box.nodes().stream().filter(data.unloaded()::contains).count();
        var name = lines(WireLook.title(graph, box), 3);
        var small = lines(gone == 0 ? WireLook.subtitle(graph, box) : box.nodes().size() == 1 ? WireLook.text("unloaded")
                : WireLook.text("unloaded.some", gone, box.nodes().size()), 2);
        var at = (hubTop + hubBottom - 32 - 8 - 10 * name.size() - 4 - 10 * small.size()) / 2;
        var icon = WireLook.icon(graph, box);
        g.pose().pushPose();
        g.pose().translate(middle - 16, at, 0);
        g.pose().scale(2, 2, 1);
        chart.icon(g, icon, 0, 0, WireChart.CARD_TEXT);
        g.pose().popPose();
        at += 40;

        for (var line : name) {
            g.drawString(font, line, middle - font.width(line) / 2, at, WireChart.CARD_TEXT, false);
            at += 10;
        }

        at += 4;

        for (var line : small) {
            g.drawString(font, line, middle - font.width(line) / 2, at, gone > 0 ? WireChart.color(Status.UNLOADED) : WireChart.CARD_MUTED, false);
            at += 10;
        }
    }

    private List<FormattedCharSequence> lines(Component text, int most) {
        var lines = font.split(text, hubW - 10);
        return lines.subList(0, Math.min(most, lines.size()));
    }

    // ---- for the check

    double[] hubAt() {
        return screen(hubX() + hubW / 2.0, (hubTop + hubBottom) / 2.0);
    }

    /** A spot where nothing is. */
    double[] emptyAt() {
        return screen(wide / 2.0, 8);
    }

    double[] addPlace(boolean in) {
        return screen(addX(in) + 10, high - 15);
    }

    double @Nullable [] laneAt(int wire) {
        return lanes.stream().filter(l -> l.wire.id() == wire && inRows(l.middle)).findFirst().map(l -> screen(laneX(l) + laneW() / 2.0, l.middle)).orElse(null);
    }

    double @Nullable [] boxOf(int wire) {
        return lanes.stream().filter(l -> l.wire.id() == wire && inRows(l.middle)).findFirst().map(l -> screen(boxX(l) + boxW / 2.0, l.middle)).orElse(null);
    }

    int laneRoom() {
        return laneW();
    }
}
