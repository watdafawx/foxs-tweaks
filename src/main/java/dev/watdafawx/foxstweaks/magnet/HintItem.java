package dev.watdafawx.foxstweaks.magnet;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;

/**
 * A block item that says what it does: the {@code .1} and {@code .2} lines of its key. Item searches read tooltips, so
 * the Magnetar is found by the names of the two blocks it replaced.
 */
class HintItem extends BlockItem {
    private final String key;

    HintItem(Block block, String key) {
        super(block, new Properties());
        this.key = key;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        int xp = stack.getOrDefault(dev.watdafawx.foxstweaks.FoxsTweaksComponents.STORED_XP.get(), 0);
        if (xp > 0)
            lines.add(Component.translatable("foxstweaks.magnetar.xp.stored", String.format("%,d", xp)).withStyle(ChatFormatting.GREEN));

        lines.add(Component.translatable(key + ".1").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable(key + ".2").withStyle(ChatFormatting.DARK_GRAY));
    }
}
