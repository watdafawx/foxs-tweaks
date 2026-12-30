package dev.watdafawx.foxstweaks.client.wires;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.WireWheel;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitPopover;
import io.github.watdafawx.foxui.KitSprites;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;

/**
 * The list of Wire Upgrades of {@link WireSettingsScreen}: a slot and a button per level, with its batch, its delay and what the ME storage
 * has. What nobody could put on now is greyed out.
 */
final class WireUpgradeMenu {
    private static final int BLUE = 0xFF38B9D2, AMBER = 0xFFD9A43B, INK = 0xFF101114, ROW = 18, KEY_AT = 20, KEY_W = 194;

    private final Supplier<GuiKitTheme> theme;
    private final Font font = Minecraft.getInstance().font;
    private final Kind kind;
    private final Tier own;
    /** What the ME storage has of {@link Tier#UPGRADES}; empty until the server has said so. */
    private final List<WireWheel.Stock> stored;

    private WireUpgradeMenu(Supplier<GuiKitTheme> theme, Kind kind, Tier own, List<WireWheel.Stock> stored) {
        this.theme = theme;
        this.kind = kind;
        this.own = own;
        this.stored = stored;
    }

    static KitPopover of(Screen screen, Supplier<GuiKitTheme> theme, Kind kind, Tier own, List<WireWheel.Stock> stored, Consumer<Tier> pick) {
        var all = new WireUpgradeMenu(theme, kind, own, stored);
        var menu = new KitPopover(theme, KEY_AT + KEY_W, Tier.values().length * (ROW + 2) - 2).attach(FoxKit.POPOVERS, screen);

        for (var tier : Tier.values())
            menu.add(all.new Level(tier, menu, pick), 0, tier.ordinal() * (ROW + 2));

        return menu;
    }

    /** The upgrade's picture; also of none, which has no item. */
    static void icon(GuiGraphics g, Tier tier, int x, int y, int size, float alpha) {
        var sprite = Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS)
                .apply(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "item/wire_upgrade_" + tier.lower()));
        g.blit(x, y, 0, size, size, sprite, 1, 1, 1, alpha);
    }

    private int stored(Tier tier) {
        return tier == Tier.BASIC || stored.isEmpty() ? 0 : stored.get(tier.ordinal() - 1).count();
    }

    private boolean craftable(Tier tier) {
        return tier != Tier.BASIC && !stored.isEmpty() && stored.get(tier.ordinal() - 1).craftable();
    }

    private static int carried(Tier tier) {
        var inventory = Minecraft.getInstance().player.getInventory();
        var there = 0;

        for (var i = 0; tier != Tier.BASIC && i < inventory.getContainerSize(); i++)
            if (Tier.of(inventory.getItem(i)) == tier)
                there += inventory.getItem(i).getCount();

        return there;
    }

    private boolean usable(Tier tier) {
        return tier == Tier.BASIC || tier == own || Minecraft.getInstance().player.hasInfiniteMaterials() || carried(tier) > 0 || stored(tier) > 0 || craftable(tier);
    }

    private final class Level extends KitButton {
        private final Tier tier;

        Level(Tier tier, KitPopover menu, Consumer<Tier> pick) {
            super(theme, 0, 0, KEY_AT + KEY_W, ROW, tier.title(), b -> {
                menu.close();
                pick.accept(tier);
            });
            this.tier = tier;
            active = usable(tier);
            setSelected(tier == own);
            var says = WireLook.text("upgrade.level", tier.title(), AmountText.full(tier.amount(kind)) + WireLook.unit(kind), tier.ticks(kind));

            if (tier != Tier.BASIC)
                says.append("\n").append(WireLook.text("upgrade.inventory", carried(tier))).append("\n")
                        .append(WireLook.text(craftable(tier) ? "upgrade.me.craft" : "upgrade.me", stored(tier)));

            setTooltip(Tooltip.create(says));
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            var t = theme.get();
            var hot = active && isHoveredOrFocused();
            KitSprites.drawSlot(g, t, getX(), getY());
            icon(g, tier, getX() + 1, getY() + 1, 16, active ? 1 : 0.35F);
            var have = carried(tier);

            // Also for one: none and one are not the same here.
            if (have > 0)
                g.drawString(font, "" + have, getX() + 18 - font.width("" + have), getY() + 10, 0xFFFFFFFF, true);

            t.drawButtonBg(g, getX() + KEY_AT, getY(), KEY_W, height, active, hot, isSelected());
            int y = getY() + 5 + t.buttonTextYOffset(active, hot), end = getX() + width - 41;
            var color = !active ? t.btnDisabledText : isSelected() ? t.btnSelectedText : hot ? t.btnHoverText : t.btnText;
            var unit = WireLook.unit(kind);
            g.drawString(font, getMessage(), getX() + KEY_AT + 5, y, color, false);
            right(g, tier.ticks(kind) + "t", end, y, color);
            // A longer batch is shortened to what "10,000 items" takes.
            right(g, AmountText.fitting(font, tier.amount(kind), font.width("10,000 items") - font.width(unit)) + unit, end - font.width("20t") - 8, y, color);

            if (stored(tier) > 0)
                badge(g, end + 4, y - 2, WireLook.text("upgrade.stored", AmountText.brief(Math.min(stored(tier), 999))).getString(), BLUE);
            else if (craftable(tier))
                badge(g, end + 4, y - 2, WireLook.text("upgrade.craft").getString(), AMBER);
        }

        private void right(GuiGraphics g, String text, int end, int y, int color) {
            g.drawString(font, text, end - font.width(text), y, color, false);
        }

        private void badge(GuiGraphics g, int x, int y, String text, int color) {
            var w = 34;
            g.fill(x, y, x + w, y + 11, INK);
            g.fill(x + 1, y + 1, x + w - 1, y + 10, color);
            g.drawString(font, text, x + (w - font.width(text) + 1) / 2, y + 2, INK, false);
        }
    }
}
