package dev.watdafawx.foxstweaks.client.tagpattern;

import appeng.api.crafting.PatternDetailsHelper;
import appeng.crafting.pattern.AECraftingPattern;
import appeng.crafting.pattern.AEProcessingPattern;
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.tagpattern.TagPatternExpander;
import dev.watdafawx.foxstweaks.tagpattern.TagPatterns;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterItemDecorationsEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** The held-pattern side of Tag Patterns: right-click opens the editor, the tooltip and a "#" say what it is. */
public final class TagPatternClient {
    private TagPatternClient() {
    }

    public static void init(IEventBus modBus) {
        NeoForge.EVENT_BUS.addListener(TagPatternClient::onUse);
        NeoForge.EVENT_BUS.addListener(TagPatternClient::onTooltip);
        modBus.addListener(TagPatternClient::onDecorations);
        TagPatternTerminal.init();
    }

    static boolean editable(ItemStack stack) {
        var level = Minecraft.getInstance().level;

        if (level == null || !PatternDetailsHelper.isEncodedPattern(stack))
            return false;

        var details = PatternDetailsHelper.decodePattern(stack, level);
        return (details instanceof AEProcessingPattern || details instanceof AECraftingPattern)
                && !TagPatternExpander.variableInputs(details).isEmpty();
    }

    private static void onUse(PlayerInteractEvent.RightClickItem event) {
        // Shift + right-click is AE2's "clear this pattern".
        if (!event.getLevel().isClientSide || event.getEntity().isShiftKeyDown() || !editable(event.getItemStack()))
            return;

        event.setCanceled(true);
        var hand = event.getHand();
        var player = Minecraft.getInstance().player;
        Minecraft.getInstance().setScreen(new TagPatternScreen(() -> player.getItemInHand(hand),
                rule -> PacketDistributor.sendToServer(new TagPatterns.Save(-1, hand == InteractionHand.OFF_HAND, rule)), null));
    }

    private static void onTooltip(ItemTooltipEvent event) {
        var stack = event.getItemStack();

        if (!editable(stack))
            return;

        var rule = stack.get(FoxsTweaksComponents.TAG_PATTERN);

        if (rule == null) {
            event.getToolTip().add(Component.translatable("foxstweaks.tagpattern.hint").withStyle(ChatFormatting.DARK_GRAY));
            return;
        }

        var level = Minecraft.getInstance().level;
        int count = TagPatternExpander.patterns(stack, rule, level).size();
        event.getToolTip().add(1, Component.translatable("foxstweaks.tagpattern.tooltip", "#" + rule.tag(), count)
                .withStyle(ChatFormatting.AQUA));
    }

    private static void onDecorations(RegisterItemDecorationsEvent event) {
        for (var name : new String[] {"processing_pattern", "crafting_pattern"}) {
            var item = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("ae2", name));
            event.register(item, TagPatternClient::mark);
        }
    }

    private static boolean mark(GuiGraphics g, net.minecraft.client.gui.Font font, ItemStack stack, int x, int y) {
        if (!stack.has(FoxsTweaksComponents.TAG_PATTERN))
            return false;

        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        g.drawString(font, "#", x, y, 0x7FD4FF, true);
        g.pose().popPose();
        return true;
    }
}
