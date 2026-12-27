package dev.watdafawx.foxstweaks.wires.node;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import dev.watdafawx.foxstweaks.wires.WireStore;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;

/** Attaches a {@link WireNodeEntity} to any block with an item, fluid or energy capability. */
public class WireNodeItem extends Item {
    public WireNodeItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        var level = context.getLevel();
        var player = context.getPlayer();

        if (player == null)
            return InteractionResult.PASS;

        if (level.isClientSide())
            return InteractionResult.SUCCESS;

        if (!(player instanceof ServerPlayer serverPlayer))
            return InteractionResult.FAIL;

        var stack = context.getItemInHand();
        var refused = WireNodePlacement.put(serverPlayer, context.getClickedPos(), context.getClickedFace(), stack, stack, null);
        player.displayClientMessage(refused != null ? refused
                : Component.translatable("foxstweaks.wires.placed", WireStore.get(serverPlayer.server).current(serverPlayer).name()), true);
        return refused != null ? InteractionResult.FAIL : InteractionResult.CONSUME;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("foxstweaks.wires.node.tip").withStyle(ChatFormatting.GRAY));
    }
}
