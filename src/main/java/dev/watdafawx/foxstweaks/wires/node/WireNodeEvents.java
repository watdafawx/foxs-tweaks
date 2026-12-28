package dev.watdafawx.foxstweaks.wires.node;

import dev.watdafawx.foxstweaks.wires.WireHand;
import dev.watdafawx.foxstweaks.wires.me.MeLink;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

/** World event handlers for wire nodes: immediate cleanup on block break and bypassing container GUIs on use. */
public final class WireNodeEvents {
    private WireNodeEvents() {
    }

    /**
     * Lets right-clicking a chest/machine with the node item or wire tool act on the node instead of opening its GUI. A claim mod
     * cancels the click before this, or only forbids using the block: then nobody wires it either.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        var stack = event.getItemStack();

        if (!(stack.getItem() instanceof WireNodeItem) && !(stack.getItem() instanceof WireToolItem))
            return;

        if (event.getUseBlock() == TriState.FALSE) {
            event.setUseItem(TriState.FALSE);

            if (event.getEntity() instanceof ServerPlayer player)
                player.displayClientMessage(Component.translatable("foxstweaks.wires.hand.not_allowed").withStyle(ChatFormatting.RED), true);
        }

        // Shift-click uses the block, except where it already unlinks the tool. Leave useItem alone:
        // a Shift-drag also posts this event to check claims for each block.
        if (!event.getUseBlock().isFalse() && stack.getItem() instanceof WireToolItem && event.getEntity().isShiftKeyDown()
                && !MeLink.isAccessPoint(event.getLevel(), event.getPos()))
            event.setUseBlock(TriState.TRUE);
        else
            event.setUseBlock(TriState.FALSE);
    }

    /** On both sides: the client would start to break the block. Not reached when a claim mod cancelled the click. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (!(event.getItemStack().getItem() instanceof WireToolItem))
            return;

        if (event.getAction() == PlayerInteractEvent.LeftClickBlock.Action.START && event.getEntity() instanceof ServerPlayer player
                && event.getUseBlock() != TriState.FALSE && event.getUseItem() != TriState.FALSE)
            WireHand.remove(player, event.getPos(), event.getFace() == null ? Direction.UP : event.getFace());

        event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.isCanceled() || event.getLevel().isClientSide()
                || !(event.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }

        // Fake players sometimes fire probe BreakEvents; if a block really breaks, the entity's 20-tick check cleans up.
        if (event.getPlayer() != null && event.getPlayer().isFakePlayer())
            return;

        var node = WireNodePlacement.findAt(serverLevel, event.getPos());

        if (node == null)
            return;

        if (event.getPlayer() instanceof ServerPlayer player && player.hasInfiniteMaterials())
            node.discard();
        else
            node.removeAndDrop(null);
    }
}
