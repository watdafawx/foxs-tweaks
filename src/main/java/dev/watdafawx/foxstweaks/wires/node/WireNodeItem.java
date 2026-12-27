package dev.watdafawx.foxstweaks.wires.node;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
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

        if (level.isClientSide() || !(level instanceof ServerLevel serverLevel))
            return InteractionResult.SUCCESS;

        var pos = context.getClickedPos();
        var result = WireNodePlacement.place(serverLevel, pos, context.getClickedFace(), player.getUUID());

        if (result != WireNodePlacement.Result.OK) {
            switch (result) {
                case NO_CAPABILITY -> player.displayClientMessage(
                        Component.translatable("foxstweaks.wires.no_capability"), true);
                case ALREADY_EXISTS -> player.displayClientMessage(
                        Component.translatable("foxstweaks.wires.already_exists"), true);
                case LIMIT_REACHED -> player.displayClientMessage(
                        Component.translatable("foxstweaks.wires.limit_reached"), true);
                case AIR, FAILED, OK -> {
                }
            }
            return InteractionResult.FAIL;
        }

        serverLevel.playSound(null, pos, SoundEvents.COPPER_PLACE, SoundSource.BLOCKS, 0.9F, 1.15F);

        if (!player.hasInfiniteMaterials())
            context.getItemInHand().shrink(1);

        return InteractionResult.CONSUME;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("foxstweaks.wires.node.tip").withStyle(ChatFormatting.GRAY));
    }
}
