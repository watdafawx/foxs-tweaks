package dev.watdafawx.foxstweaks.client.compat;

import java.util.Map;
import java.util.Objects;

import appeng.client.gui.style.ScreenStyle;
import appeng.client.gui.style.WidgetStyle;
import appeng.menu.SlotSemantics;
import appeng.menu.implementations.PatternProviderMenu;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.compat.Ae2HelpersImports;
import net.minecraft.world.inventory.Slot;
import net.neoforged.fml.ModList;

/**
 * Moves ae2helpers' import card panel below the upgrade column when the two overlap. It only acts on an actual overlap,
 * so an ae2helpers that places its panel clear of the column by itself is left alone.
 */
public final class Ae2HelpersCardPanel {
    private static final String PANEL = "importupgrades";
    private static boolean broken;

    private Ae2HelpersCardPanel() {
    }

    @SuppressWarnings("unchecked")
    public static void moveBelowUpgrades(PatternProviderMenu menu, ScreenStyle style) {
        if (broken || !ModList.get().isLoaded("ae2helpers") || Ae2HelpersImports.fixedUpstream()) {
            return;
        }
        int others = (int) menu.getSlots(SlotSemantics.UPGRADE).stream().filter(Slot::isActive).count();
        if (others == 0) {
            return;
        }

        try {
            var field = ScreenStyle.class.getDeclaredField("widgets");
            field.setAccessible(true);
            var widgets = (Map<String, WidgetStyle>) field.get(style);
            WidgetStyle column = widgets.get("upgrades");
            WidgetStyle panel = widgets.get(PANEL);
            if (column == null || panel == null || column.getTop() == null || panel.getTop() == null
                    || !Objects.equals(column.getLeft(), panel.getLeft())
                    || !Objects.equals(column.getRight(), panel.getRight())) {
                return;
            }

            // AE2's upgrade panel is 18 per slot, 8 rows at most, plus a border
            int height = Math.min(others, 8) * 18 + 14;
            int gap = panel.getTop() - column.getTop();
            // our one-slot panel is 32 high
            if (gap >= height || gap <= -32) {
                return;
            }

            // without AppFlux ae2helpers reuses the column's own style object, so never edit it in place
            var moved = new WidgetStyle();
            moved.setLeft(panel.getLeft());
            moved.setRight(panel.getRight());
            moved.setTop(column.getTop() + height);
            moved.setWidth(panel.getWidth());
            moved.setHeight(panel.getHeight());
            moved.setHideEdge(panel.isHideEdge());
            widgets.put(PANEL, moved);
        } catch (ReflectiveOperationException | ClassCastException e) {
            broken = true;
            LogUtils.getLogger().warn("AE2 changed: the ae2helpers card panel is not moved", e);
        }
    }
}
