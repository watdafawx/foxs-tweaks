package dev.watdafawx.foxstweaks.wires.node;

import java.util.List;

import dev.watdafawx.foxstweaks.wires.WireNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/**
 * Opens the wiring chart when used on air or any block; sneak-use on a block with a node removes that node
 * (owner or op only).
 */
public class WireToolItem extends Item {
    public WireToolItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (!level.isClientSide() && player instanceof ServerPlayer serverPlayer)
            WireNetwork.send(serverPlayer, true);

        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide());
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        var level = context.getLevel();
        var player = context.getPlayer();

        if (player == null)
            return InteractionResult.PASS;

        var pos = context.getClickedPos();

        if (player.isShiftKeyDown()) {
            var node = WireNodePlacement.findAt(level, pos);

            if (node != null) {
                if (level.isClientSide())
                    return InteractionResult.SUCCESS;

                if (!(player instanceof ServerPlayer serverPlayer))
                    return InteractionResult.FAIL;

                if (!node.canRemove(serverPlayer)) {
                    serverPlayer.displayClientMessage(Component.translatable("foxstweaks.wires.not_owner"), true);
                    return InteractionResult.FAIL;
                }

                node.removeAndDrop(serverPlayer);
                level.playSound(null, pos, SoundEvents.COPPER_BREAK, SoundSource.BLOCKS, 0.9F, 1.15F);
                return InteractionResult.CONSUME;
            }
        }

        if (!level.isClientSide() && player instanceof ServerPlayer serverPlayer)
            WireNetwork.send(serverPlayer, true);

        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("foxstweaks.wires.tool.tip").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("foxstweaks.wires.tool.tip_sneak").withStyle(ChatFormatting.DARK_GRAY));
    }
}
