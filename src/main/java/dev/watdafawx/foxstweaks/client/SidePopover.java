package dev.watdafawx.foxstweaks.client;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.jetbrains.annotations.Nullable;

import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitPopover;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * Picks one side of a block on the block unfolded, as Mekanism's side configuration does. The middle is the side that faces
 * the player, so left in the window is left in the world. Each side shows the block standing there; what cannot take items
 * is dark. Places that are no side, such as the ME network, stand in a column of their own.
 */
final class SidePopover {
    static final int FACE = 22, PITCH = FACE + 1, WIDTH = 114;
    private static final int COLUMN = WIDTH - FACE;
    private static final String[] NAMES = {"front", "right", "back", "left"};

    private final Supplier<GuiKitTheme> theme;
    private final KitPopover popover;
    private final Supplier<Component> current;
    private final int left;
    private @Nullable Face pointed;
    /** Written over the lowest place of the extra column. */
    private @Nullable Component caption;

    /**
     * @param current what is chosen now, written under the sides while the mouse is on none
     * @param column  whether there will be an {@link #extra}
     */
    SidePopover(Supplier<GuiKitTheme> theme, Component title, Supplier<Component> current, boolean column) {
        this.theme = theme;
        this.current = current;
        left = column ? 0 : (WIDTH - 3 * PITCH + 1) / 2;
        popover = new KitPopover(theme, WIDTH, 3 * PITCH + 11).title(title).content((g, t, font, x, y, w, h, mx, my) -> {
            Component line = pointed != null && pointed.isHovered() ? pointed.getMessage() : current.get();
            GuiKitTheme.drawClippedText(g, font, line, x, x + w, y + 3 * PITCH + 3, t.text, false);
            if (caption != null)
                g.drawString(font, caption, x + COLUMN + (FACE - font.width(caption)) / 2, y + 2 * PITCH - 10, t.text, false);
        });
    }

    KitPopover popover() {
        return popover;
    }

    /** All six sides; {@code chosen} gives null while the choice is none of them. */
    SidePopover sides(Function<Direction, ItemStack> block, Function<Direction, Component> blockName, Predicate<Direction> usable,
            Supplier<Direction> chosen, Function<Direction, @Nullable Component> note, Consumer<Direction> pick) {
        Direction ahead = Minecraft.getInstance().player.getDirection();
        // Column and row of each, in the order of NAMES, then up and down.
        List<Direction> order = List.of(ahead.getOpposite(), ahead.getClockWise(), ahead, ahead.getCounterClockWise(),
                Direction.UP, Direction.DOWN);
        int[][] at = {{1, 1}, {2, 1}, {0, 2}, {0, 1}, {1, 0}, {1, 2}};

        for (int i = 0; i < order.size(); i++) {
            Direction side = order.get(i);
            Component compass = Component.translatable("foxstweaks.item_collector.side." + side.getSerializedName());
            Component where = i > 3 ? compass
                    : Component.translatable("foxstweaks.sides." + NAMES[i], compass);
            boolean can = usable.test(side);
            Component label = Component.empty().append(where).append(": ")
                    .append(can ? blockName.apply(side) : Component.translatable("foxstweaks.item_collector.side.none"));
            Face face = add(left + at[i][0] * PITCH, at[i][1] * PITCH, () -> block.apply(side), label, () -> chosen.get() == side,
                    () -> pick.accept(side));
            face.active = can;
            Component extra = note.apply(side);
            face.setTooltip(Tooltip.create(extra == null ? label : Component.empty().append(label).append("\n").append(extra)));
        }

        return this;
    }

    /** Something beside the sides, from the top down. */
    Face extra(int row, Supplier<ItemStack> picture, Component label, Supplier<Component> tip, Supplier<Boolean> lit, Runnable press) {
        Face[] self = new Face[1];
        self[0] = add(COLUMN, row * PITCH, picture, label, lit, () -> {
            press.run();
            self[0].setTooltip(Tooltip.create(tip.get()));
        });
        self[0].setTooltip(Tooltip.create(tip.get()));
        return self[0];
    }

    /** The lowest place of that column, under a word of its own; {@code empty} is drawn while there is no picture. */
    void lowest(Component caption, Supplier<ItemStack> picture, ItemButton.Art empty, Component label, Supplier<Component> tip, Runnable press) {
        this.caption = caption;
        extra(2, picture, label, tip, () -> false, press).empty = empty;
    }

    private Face add(int x, int y, Supplier<ItemStack> picture, Component label, Supplier<Boolean> lit, Runnable press) {
        return popover.add(new Face(picture, label, lit, press), x, y);
    }

    /** One side: a square with the whole block in it. The kit's button art is not this tall. */
    private class Face extends AbstractButton {
        private final Supplier<ItemStack> picture;
        private final Supplier<Boolean> lit;
        private final Runnable press;
        private ItemButton.@Nullable Art empty;

        Face(Supplier<ItemStack> picture, Component label, Supplier<Boolean> lit, Runnable press) {
            super(0, 0, FACE, FACE, label);
            this.picture = picture;
            this.lit = lit;
            this.press = press;
        }

        @Override
        public void onPress() {
            press.run();
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            GuiKitTheme t = theme.get();
            int x = getX(), y = getY(), r = x + FACE, b = y + FACE;
            boolean on = lit.get();
            if (isHovered())
                pointed = this;

            g.fill(x, y, r, b, t.dark ? 0xFF08080C : 0xFF3C3D4A);
            g.fill(x + 1, y + 1, r - 1, b - 1, on ? t.accentBlue : active ? t.btnBg : t.wellBg);
            if (on)
                g.fill(x + 3, y + 3, r - 3, b - 3, t.btnBg);
            ItemStack shown = picture.get();
            if (shown.isEmpty() && empty != null)
                empty.draw(g, x + (FACE - ItemButton.ICON) / 2, y + (FACE - ItemButton.ICON) / 2, t.btnText);
            else
                g.renderItem(shown, x + 3, y + 3);

            if (active && !isHovered())
                return;

            // In front of the item: what cannot be picked is greyed over, what is pointed at lights up.
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            g.fill(x + 1, y + 1, r - 1, b - 1, active ? 0x40FFFFFF : t.dark ? 0xA0202028 : 0x90606478);
            g.pose().popPose();
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput out) {
            defaultButtonNarrationText(out);
        }
    }
}
