package dev.watdafawx.foxstweaks.wires.node;

import java.util.List;

import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.Tier;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/** Makes one wire faster, or a whole network. */
public class WireUpgradeItem extends Item {
    private final Tier tier;

    public WireUpgradeItem(Tier tier, Properties properties) {
        super(properties);
        this.tier = tier;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("foxstweaks.wires.upgrade.tip").withStyle(ChatFormatting.GRAY));

        // No world yet, so no numbers of one.
        if (!ServerConfig.SPEC.isLoaded())
            return;

        for (var kind : Kind.moving())
            tooltip.add(tier.rate(kind).copy().withStyle(ChatFormatting.DARK_AQUA));

        tooltip.add(Component.translatable("foxstweaks.wires.upgrade.tip.network", ServerConfig.WIRES_NETWORK_UPGRADE_COST.get()).withStyle(ChatFormatting.GRAY));
    }
}
