package dev.watdafawx.foxstweaks.tagcard;

import java.util.List;

import appeng.items.materials.UpgradeCardItem;
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** Right-click in the air edits the card, sneak + right-click clears it. Sneak on a device still inserts it (AE2). */
public final class TagCardItem extends UpgradeCardItem {
    public TagCardItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);

        if (player.isSecondaryUseActive()) {
            if (stack.remove(FoxsTweaksComponents.TAG_CARD_FILTER) != null && level.isClientSide)
                player.displayClientMessage(Component.translatable("foxstweaks.tagcard.cleared"), true);
        } else if (level.isClientSide)
            dev.watdafawx.foxstweaks.client.tagbus.TagCardTarget.open(hand);

        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        var filter = stack.getOrDefault(FoxsTweaksComponents.TAG_CARD_FILTER, TagCardFilter.EMPTY);

        if (filter.blank())
            lines.add(Component.translatable("foxstweaks.tagcard.blank").withStyle(ChatFormatting.GRAY));

        if (!filter.include().isBlank())
            lines.add(Component.literal("+ " + shorten(filter.include())).withStyle(ChatFormatting.GREEN));

        if (!filter.exclude().isBlank())
            lines.add(Component.literal("- " + shorten(filter.exclude())).withStyle(ChatFormatting.RED));

        filter.picks().forEach((id, pick) -> lines.add(Component.literal((pick.exclude() ? "- " : "+ ")
                + (pick.term().isEmpty() ? id : "#" + pick.term()))
                .withStyle(pick.exclude() ? ChatFormatting.RED : ChatFormatting.GREEN)));

        if (filter.matchAll())
            lines.add(Component.translatable("foxstweaks.tagcard.matchAll").withStyle(ChatFormatting.GOLD));

        lines.add(Component.translatable("foxstweaks.tagcard.hint").withStyle(ChatFormatting.DARK_GRAY));
        super.appendHoverText(stack, context, lines, flag);
    }

    private static String shorten(String s) {
        var flat = s.strip().replaceAll("\\s+", " ");
        return flat.length() <= 48 ? flat : flat.substring(0, 45) + "...";
    }
}
