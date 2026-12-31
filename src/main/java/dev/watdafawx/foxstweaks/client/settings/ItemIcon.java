package dev.watdafawx.foxstweaks.client.settings;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.layout.Node;
import io.github.watdafawx.foxui.layout.Size;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** An item in the middle of a square, with a slot behind it or without. */
final class ItemIcon extends Node {
    private final Supplier<GuiKitTheme> theme;
    private final ItemStack stack;
    private final int side, scale;
    private final boolean slot;
    /** Greyed out: switched off, or its mod is missing. */
    BooleanSupplier faded = () -> false;
    /** A small mark in the corner: something here is not at its default. */
    BooleanSupplier marked = () -> false;

    ItemIcon(Supplier<GuiKitTheme> theme, ItemStack stack, int side, int scale, boolean slot) {
        super(Size.fixed(side), Size.fixed(side));
        this.theme = theme;
        this.stack = stack;
        this.side = side;
        this.scale = scale;
        this.slot = slot;
    }

    /** The first of these items that is in the game. */
    static ItemStack stack(List<String> ids) {
        for (String id : ids) {
            var item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(id));
            if (item.isPresent() && item.get() != Items.AIR)
                return new ItemStack(item.get());
        }
        return new ItemStack(Items.PAPER);
    }

    @Override
    protected void draw(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        GuiKitTheme t = theme.get();

        if (slot)
            t.drawInsetFrame(g, x() + 1, y() + 1, side - 2, side - 2, t.slotBg);

        int in = (side - 16 * scale) / 2;
        g.pose().pushPose();
        g.pose().translate(x() + in, y() + in, 0);
        g.pose().scale(scale, scale, 1);
        g.renderFakeItem(stack, 0, 0);
        g.pose().popPose();

        if (!faded.getAsBoolean() && !marked.getAsBoolean())
            return;

        // Over the item, which is drawn up to z 200
        g.pose().pushPose();
        g.pose().translate(0, 0, 210);

        if (faded.getAsBoolean())
            g.fill(x() + 1, y() + 1, x() + side - 1, y() + side - 1, 0xA0000000 | (slot ? t.slotBg : t.wellBg) & 0xFFFFFF);

        if (marked.getAsBoolean()) {
            g.fill(x() + side - 5, y() - 1, x() + side + 1, y() + 5, 0xFF000000 | t.wellBg & 0xFFFFFF);
            g.fill(x() + side - 4, y(), x() + side, y() + 4, t.accentGold);
        }

        g.pose().popPose();
    }
}
