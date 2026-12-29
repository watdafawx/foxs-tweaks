package dev.watdafawx.foxstweaks.client.wires;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.me.MeLink;
import io.github.watdafawx.foxui.KitButton;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/** Choosing the speed level of a wire or a whole network: a row of all five, whose tooltips say what each one moves and costs. */
final class WireLevels {
    private final WiresScreen screen;

    WireLevels(WiresScreen screen) {
        this.screen = screen;
    }

    static Component rates(Tier tier, List<Kind> kinds) {
        var text = Component.empty();

        for (var i = 0; i < kinds.size(); i++)
            text.append(i == 0 ? "" : "\n").append(tier.rate(kinds.get(i)).copy().withStyle(ChatFormatting.GRAY));

        return text;
    }

    /**
     * @param own   the level that was put there, which is lit
     * @param kinds whose numbers the tooltips give
     * @param cost  how many items a level takes
     * @param about said with the level that is on it
     * @param why   why the player may not change it, or null
     */
    List<KitButton> row(int x, int y, int w, int h, int gap, Tier own, List<Kind> kinds, int cost, Component about, @Nullable Component why, Consumer<Tier> pick) {
        List<KitButton> keys = new ArrayList<>();
        var count = Tier.values().length;
        var wide = (w - gap * (count - 1)) / count;

        for (var tier : Tier.values()) {
            var icon = tier.icon();
            var key = new KitButton(screen::theme, x + tier.ordinal() * (wide + gap), y, wide, h, tier.title(), b -> {
                if (tier != own)
                    pick.accept(tier);
            }) {
                @Override
                protected void renderLabel(GuiGraphics g, int color, int yOff) {
                    if (icon.isEmpty())
                        g.fill(getX() + width / 2 - 3, getY() + height / 2 - 1 + yOff, getX() + width / 2 + 3, getY() + height / 2 + yOff, color);
                    else
                        g.renderItem(icon, getX() + (width - 16) / 2, getY() + (height - 16) / 2 + yOff);
                }
            };
            key.setSelected(tier == own);
            key.active = why == null;
            key.setTooltip(Tooltip.create(why == null ? tip(tier, own, kinds, cost, about)
                    : Component.empty().append(tier.title()).append("\n").append(rates(tier, kinds)).append("\n").append(why)));
            keys.add(screen.side(key, null));
        }

        return keys;
    }

    private static Component tip(Tier tier, Tier own, List<Kind> kinds, int cost, Component about) {
        var player = Minecraft.getInstance().player;
        var tip = Component.empty().append(tier.title()).append("\n").append(rates(tier, kinds));

        if (tier == own)
            return tip.append("\n").append(WireLook.text(tier == Tier.BASIC ? "level.none" : "level.here")).append("\n").append(about.copy().withStyle(ChatFormatting.GRAY));

        if (tier == Tier.BASIC)
            return tip.append("\n").append(WireLook.text("level.take_off"));

        if (player.hasInfiniteMaterials())
            return tip;

        var have = player.getInventory().items.stream().filter(s -> Tier.of(s) == tier).mapToInt(s -> s.getCount()).sum();
        tip.append("\n").append(WireLook.text("level.cost", cost, tier.icon().getHoverName(), have).withStyle(have < cost ? ChatFormatting.RED : ChatFormatting.WHITE));

        if (have < cost && MeLink.linked(player))
            tip.append("\n").append(WireLook.text("level.me").withStyle(ChatFormatting.GREEN));

        return tip;
    }
}
