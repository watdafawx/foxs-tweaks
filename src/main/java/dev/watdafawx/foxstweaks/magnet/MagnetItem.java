package dev.watdafawx.foxstweaks.magnet;

import java.util.List;

import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** The wearable item magnet. Right-click opens its menu, sneak + right-click switches it on or off. */
public class MagnetItem extends Item {
    public MagnetItem(Properties properties) {
        super(properties);
    }

    public static MagnetSettings settings(ItemStack stack) {
        return stack.getOrDefault(FoxsTweaksComponents.MAGNET.get(), MagnetSettings.DEFAULT);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);

        if (player instanceof ServerPlayer server) {
            if (player.isShiftKeyDown())
                MagnetHandler.toggle(server, stack);
            else
                MagnetNetwork.sendState(server, true, true);
        }

        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        MagnetSettings s = settings(stack);
        lines.add(Component.translatable(s.flags().enabled() ? "foxstweaks.magnet.on" : "foxstweaks.magnet.off")
                .withStyle(s.flags().enabled() ? ChatFormatting.GREEN : ChatFormatting.RED));
        lines.add(Component.translatable("foxstweaks.magnet.tooltip.range", s.range()).withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("foxstweaks.magnet.tooltip.use").withStyle(ChatFormatting.DARK_GRAY));
    }
}
