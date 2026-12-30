package dev.watdafawx.foxstweaks.client.wires;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireFilter;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitSprites;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

/** A grid of item cells: the player's inventory to pick from. Clicking a cell reports its number. */
abstract class WireSlots extends AbstractWidget {
    static final int CELL = 18;

    protected final Supplier<GuiKitTheme> theme;
    private final int columns, rows;
    private int hovered = -1;

    WireSlots(Supplier<GuiKitTheme> theme, int x, int y, int columns, int rows, Component name) {
        super(x, y, columns * CELL, rows * CELL, name);
        this.theme = theme;
        this.columns = columns;
        this.rows = rows;
    }

    abstract void cell(GuiGraphics g, int index, int cellX, int cellY);

    boolean drawn(int index) {
        return true;
    }

    /** Null when there is nothing to say about that cell. */
    abstract Component tip(int index);

    abstract void click(int index);

    private int cellAt(double mouseX, double mouseY) {
        int column = Mth.floor((mouseX - getX()) / CELL), row = Mth.floor((mouseY - getY()) / CELL);
        return column < 0 || row < 0 || column >= columns || row >= rows ? -1 : row * columns + column;
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        var over = isHovered() ? cellAt(mouseX, mouseY) : -1;

        for (var i = 0; i < columns * rows; i++) {
            if (!drawn(i))
                continue;

            int cellX = getX() + i % columns * CELL, cellY = getY() + i / columns * CELL;
            KitSprites.drawSlot(g, theme.get(), cellX, cellY);
            cell(g, i, cellX + 1, cellY + 1);

            if (i == over)
                overlay(g, () -> g.fill(cellX + 1, cellY + 1, cellX + 17, cellY + 17, 0x60FFFFFF));
        }

        // A widget has one tooltip; it follows the cell under the mouse.
        if (over != hovered || over >= 0) {
            hovered = over;
            var tip = over < 0 ? null : tip(over);
            setTooltip(tip == null ? null : Tooltip.create(tip));
        }
    }

    /** In front of the items. */
    protected static void overlay(GuiGraphics g, Runnable draw) {
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        draw.run();
        g.pose().popPose();
    }

    @Override
    public void onClick(double mouseX, double mouseY) {
        var index = cellAt(mouseX, mouseY);

        if (index >= 0)
            click(index);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }

    /** The player's inventory: a click puts what a cell holds into the filter, another takes it out again. */
    static final class Inventory extends WireSlots {
        private final Supplier<Wire> wire;
        private final Consumer<List<String>> change;

        Inventory(Supplier<GuiKitTheme> theme, Supplier<Wire> wire, Consumer<List<String>> change) {
            super(theme, 0, 0, 9, 4, WireLook.text("picker"));
            this.wire = wire;
            this.change = change;
        }

        /** Laid out as in every inventory: the hotbar is the last row. */
        private ItemStack stack(int index) {
            var player = Minecraft.getInstance().player;
            return player == null ? ItemStack.EMPTY : player.getInventory().getItem((index + 9) % 36);
        }

        private Kind kind() {
            return wire.get().kind();
        }

        @Override
        void cell(GuiGraphics g, int index, int cellX, int cellY) {
            var stack = stack(index);

            if (stack.isEmpty())
                return;

            var entry = WireLook.entryOf(kind(), stack);
            g.renderItem(stack, cellX, cellY);

            if (entry == null)
                overlay(g, () -> g.fill(cellX, cellY, cellX + 16, cellY + 16, 0xB0404048));
            else if (wire.get().filter().contains(entry))
                overlay(g, () -> g.renderOutline(cellX - 1, cellY - 1, 18, 18, 0xFF5CC8FF));
        }

        @Override
        Component tip(int index) {
            var stack = stack(index);

            if (stack.isEmpty())
                return null;

            var entry = WireLook.entryOf(kind(), stack);
            return entry == null ? WireLook.text("picker.no_" + WireLook.lower(kind())) : WireLook.entryName(kind(), entry);
        }

        @Override
        void click(int index) {
            var entry = WireLook.entryOf(kind(), stack(index));

            if (entry == null)
                return;

            List<String> filter = new ArrayList<>(wire.get().filter());

            if (!filter.remove(entry) && filter.size() < WireFilter.SLOTS * WireFilter.ENTRIES)
                filter.add(entry);

            change.accept(filter);
        }
    }
}
