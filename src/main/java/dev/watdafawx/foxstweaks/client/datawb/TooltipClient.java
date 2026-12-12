package dev.watdafawx.foxstweaks.client.datawb;

import java.util.*;
import dev.watdafawx.foxstweaks.datawb.feature.TooltipRules;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.*;
import net.minecraft.core.registries.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.bus.api.*;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

@EventBusSubscriber(modid = "foxstweaks", value = Dist.CLIENT)
public final class TooltipClient {
    private static List<TooltipRules.Rule> rules = List.of();
    static boolean nativeOnly;
    public static void receive(String json) { rules = TooltipRules.parse(json); }
    public static List<TooltipRules.Rule> rules() { return rules; }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e) { rules = List.of(); }
    @SubscribeEvent(priority = EventPriority.LOWEST) public static void tooltip(ItemTooltipEvent e) {
        if (!nativeOnly) apply(e.getItemStack(), e.getToolTip(), rules, Screen.hasShiftDown());
    }
    public static void apply(ItemStack stack, List<Component> lines, List<TooltipRules.Rule> rules, boolean shift) {
        for (var r : rules) {
            boolean match = r.key().startsWith("#") ? stack.is(TagKey.create(Registries.ITEM, ResourceLocation.parse(r.key().substring(1))))
                : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(r.key());
            if (!match || (r.shift() && !shift) || lines.isEmpty()) continue;
            if (r.replace()) lines.subList(1, lines.size()).clear();
            if (!r.hide().isEmpty()) lines.subList(1, lines.size()).removeIf(c -> Arrays.stream(r.hide().split("\n")).filter(s -> !s.isEmpty()).anyMatch(c.getString()::contains));
            if (!r.lines().isEmpty()) {
                var added = Arrays.stream(r.lines().split("\n", -1)).map(TooltipClient::formatted).toList();
                lines.addAll(r.underName() ? 1 : lines.size(), added);
            }
        }
    }
    public static Component formatted(String text) {
        MutableComponent out = Component.empty(); Style style = Style.EMPTY;
        StringBuilder part = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            ChatFormatting code = text.charAt(i) == '&' && i + 1 < text.length() ? ChatFormatting.getByCode(text.charAt(i + 1)) : null;
            if (code != null) {
                if (!part.isEmpty()) out.append(Component.literal(part.toString()).setStyle(style)); part.setLength(0); i++;
                style = code == ChatFormatting.RESET ? Style.EMPTY : code.isColor() ? Style.EMPTY.applyFormat(code) : style.applyFormat(code);
            } else part.append(text.charAt(i));
        }
        return out.append(Component.literal(part.toString()).setStyle(style));
    }
}
