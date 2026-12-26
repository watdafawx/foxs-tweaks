package dev.watdafawx.foxstweaks.raven;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;

/** Shows the settings a picked-up shelf carries. */
public class RavenShelfItem extends BlockItem {
    public RavenShelfItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        super.appendHoverText(stack, context, lines, flag);
        lines.add(Component.translatable("foxstweaks.raven_shelf.item").withStyle(ChatFormatting.GRAY));
        var s = stack.get(RavenShelf.SETTINGS.get());
        if (s != null)
            lines.add(Component.translatable("foxstweaks.raven_shelf.item.stats", s.eterna(), s.quanta(), s.arcana()).withStyle(ChatFormatting.DARK_PURPLE));
    }
}
