package dev.watdafawx.foxstweaks.wires.node;

import java.util.List;

import dev.watdafawx.foxstweaks.wires.WireHand;
import dev.watdafawx.foxstweaks.wires.me.MeLink;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The wrench. Its right button is watched by the client ({@code WireHandClient}): only a click arrives here, as soon as the button is let
 * go. What that does is in {@link WireHand}.
 */
public class WireToolItem extends Item {
    public WireToolItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (!level.isClientSide() && player instanceof ServerPlayer serverPlayer)
            WireHand.air(serverPlayer);

        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide());
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        var player = context.getPlayer();

        if (player == null)
            return InteractionResult.PASS;

        if (context.getLevel().isClientSide())
            return InteractionResult.SUCCESS;

        if (!(player instanceof ServerPlayer serverPlayer))
            return InteractionResult.FAIL;

        return WireHand.block(serverPlayer, context.getClickedPos(), context.getClickedFace(), context.getItemInHand());
    }

    /** Its left click takes nodes off. A second one, or a button held too long, must not take the chest with it. */
    @Override
    public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
        return false;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        for (var line : List.of("pull", "many", "turn", "click", "remove"))
            tooltip.add(Component.translatable("foxstweaks.wires.tool.tip." + line).withStyle(ChatFormatting.GRAY));

        var link = MeLink.tip(stack);

        if (link != null)
            tooltip.add(link);
    }
}
