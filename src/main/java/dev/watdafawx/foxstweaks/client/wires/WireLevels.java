package dev.watdafawx.foxstweaks.client.wires;

import java.util.List;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.me.MeLink;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitPopover;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/** Choosing the speed level of a wire or a whole network: a button with the level it has, and a list with what each one moves and costs. */
final class WireLevels {
    private static final int ROW = 20, MENU_W = 148;

    private final WiresScreen screen;
    private @Nullable KitPopover menu;

    WireLevels(WiresScreen screen) {
        this.screen = screen;
    }

    /**
     * @param shown the level on the button
     * @param own   the level that was put there, marked in the list
     * @param kinds whose numbers the tooltips give
     * @param cost  how many items a level takes
     */
    KitButton button(int x, int y, int w, Tier shown, Tier own, List<Kind> kinds, int cost, Component tip, Consumer<Tier> pick) {
        var button = new WireNetPanel.MarkedButton(screen::theme, x, y, w, 18, shown.title(), WireLook.color(shown), shown.icon(), b -> open((KitButton) b, own, kinds, cost, pick))
                .opensMenu();
        button.setTooltip(Tooltip.create(tip));
        return button;
    }

    static Component rates(Tier tier, List<Kind> kinds) {
        var text = Component.empty();

        for (var i = 0; i < kinds.size(); i++)
            text.append(i == 0 ? "" : "\n").append(tier.rate(kinds.get(i)).copy().withStyle(ChatFormatting.GRAY));

        return text;
    }

    private void open(KitButton at, Tier own, List<Kind> kinds, int cost, Consumer<Tier> pick) {
        menu = new KitPopover(screen::theme, MENU_W, Tier.values().length * ROW - 2).attach(FoxKit.POPOVERS, screen);
        var player = Minecraft.getInstance().player;

        for (var tier : Tier.values()) {
            var tip = Component.empty().append(tier.title()).append("\n").append(rates(tier, kinds));

            if (tier == own && tier != Tier.BASIC) {
                tip.append("\n").append(WireLook.text("level.here"));
            } else if (tier == Tier.BASIC) {
                tip.append("\n").append(WireLook.text(own == tier ? "level.none" : "level.take_off"));
            } else if (!player.hasInfiniteMaterials()) {
                var have = player.getInventory().items.stream().filter(s -> Tier.of(s) == tier).mapToInt(s -> s.getCount()).sum();
                tip.append("\n").append(WireLook.text("level.cost", cost, tier.icon().getHoverName(), have).withStyle(have < cost ? ChatFormatting.RED : ChatFormatting.WHITE));

                if (have < cost && MeLink.linked(player))
                    tip.append("\n").append(WireLook.text("level.me").withStyle(ChatFormatting.GREEN));
            }

            var row = new WireNetPanel.MarkedButton(screen::theme, 0, 0, MENU_W, 18, tier.title(), WireLook.color(tier), tier.icon(), b -> {
                menu.close();

                if (tier != own)
                    pick.accept(tier);
            });
            row.setSelected(tier == own);
            row.setTooltip(Tooltip.create(tip));
            menu.add(row, 0, tier.ordinal() * ROW);
        }

        menu.open(at, KitPopover.Side.BELOW, screen.width, screen.height);
    }

    // ---- for the check

    @Nullable KitPopover menu() {
        return menu != null && menu.isOpen() ? menu : null;
    }
}
