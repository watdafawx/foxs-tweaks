package dev.watdafawx.foxstweaks.client.wires;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.WireManage;
import dev.watdafawx.foxstweaks.wires.WireNetwork.Networks;
import dev.watdafawx.foxstweaks.wires.WireSnapshot;
import io.github.watdafawx.foxui.KitButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

/** The row of networks above the chart: one click each, and a plus for a new one. Names get shorter first, then the row scrolls. */
final class WireNetTabs {
    private static final int GAP = 2, HIGH = 16, PLUS = 16, ARROW = 12, WIDEST = 130, NARROWEST = 58;

    private final WiresScreen screen;
    private final Map<String, KitButton> shown = new HashMap<>();
    private int first, most, count;
    /** Whose tab was brought into view; after that the player scrolls as they like. */
    private @Nullable UUID current;

    WireNetTabs(WiresScreen screen) {
        this.screen = screen;
    }

    void build(int x, int y, int room, List<Networks.Entry> networks, WireSnapshot.Info info) {
        shown.clear();
        List<Networks.Entry> all = new ArrayList<>(networks);

        // The list comes in a packet of its own, maybe after the chart.
        if (all.stream().noneMatch(n -> n.id().equals(info.id())))
            all.addFirst(new Networks.Entry(info.id(), info.name(), info.color(), info.ownerName(), true, false));

        count = all.size();
        room -= PLUS + GAP;
        var widest = WIDEST;

        while (widest > NARROWEST && width(all, widest) > room)
            widest--;

        var scrolls = width(all, widest) > room;
        most = 0;

        if (scrolls) {
            room -= 2 * (ARROW + GAP);

            // As far as it takes to show the last one.
            while (most < count - 1 && width(all.subList(most, count), widest) > room)
                most++;

            for (var i = 0; i < count && !info.id().equals(current); i++)
                if (all.get(i).id().equals(info.id()) && (i < first || width(all.subList(Math.min(first, i), i + 1), widest) > room))
                    first = i;

            first = Mth.clamp(first, 0, most);
            arrow(x, y, "<", first > 0, -1);
            x += ARROW + GAP;
        } else {
            first = 0;
        }

        current = info.id();
        var end = x + room;

        for (var i = first; i < count; i++) {
            var net = all.get(i);
            var chosen = net.id().equals(info.id());
            // What the chart shows is newer.
            var name = chosen ? info.name() : net.name();
            var color = chosen ? info.color() : net.color();
            var wide = wide(name, widest);

            if (scrolls && x + wide > end)
                break;

            var tab = new WireNetPanel.MarkedButton(screen::theme, x, y, wide, HIGH, Component.literal(screen.cut(name, wide - 21)),
                    color.getTextureDiffuseColor(), ItemStack.EMPTY, b -> screen.switchTo(net.id()));
            tab.setSelected(chosen);
            screen.side(tab, null).setTooltip(Tooltip.create(WireLook.text(net.operator() ? "network.operator" : "network.of", name, net.owner())));
            shown.put(name, tab);
            x += wide + GAP;
        }

        if (scrolls) {
            arrow(end + GAP, y, ">", first < most, 1);
            x = end + GAP + ARROW + GAP;
        }

        screen.side(new KitButton(screen::theme, x, y, PLUS, HIGH, Component.literal("+"), b -> screen.manage(WireManage.Op.CREATE, "", null, false)), "new_network");
    }

    private static int wide(String name, int widest) {
        return Math.min(Minecraft.getInstance().font.width(name) + 22, widest);
    }

    private static int width(List<Networks.Entry> all, int widest) {
        return all.stream().mapToInt(n -> wide(n.name(), widest) + GAP).sum();
    }

    private void arrow(int x, int y, String label, boolean active, int by) {
        screen.side(new KitButton(screen::theme, x, y, ARROW, HIGH, Component.literal(label), b -> go(by)), null).active = active;
    }

    private void go(int by) {
        first = Mth.clamp(first + by, 0, most);
        screen.rebuild();
    }

    /** The wheel over the row. */
    boolean scroll(double by) {
        if (most == 0 || by == 0)
            return false;

        go(by > 0 ? -1 : 1);
        return true;
    }

    // ---- for the check

    @Nullable KitButton devTab(String name) {
        return shown.get(name);
    }

    int devCount() {
        return shown.size();
    }
}
