package dev.watdafawx.foxstweaks.client.crafttime;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import appeng.api.stacks.AEKey;
import appeng.client.gui.AEBaseScreen;
import appeng.client.gui.widgets.Scrollbar;
import appeng.menu.me.crafting.CraftConfirmMenu;
import appeng.menu.me.crafting.CraftingPlanSummary;
import appeng.menu.me.crafting.CraftingPlanSummaryEntry;
import dev.watdafawx.foxstweaks.client.crafttime.CraftTimesCells.Cell;
import dev.watdafawx.foxstweaks.crafttime.EcoStatus;
import dev.watdafawx.foxstweaks.crafttime.Guard;
import dev.watdafawx.foxstweaks.crafttime.Report.Line;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * Where the items are on the crafting screens that addons put in place of AE2's: NeoECO's plan and status, Applied Enhancements' plan. By
 * name; if one of them changes, its items have no times any more, the line stays.
 */
final class CraftTimesAddons {
    private static final String ECO_PLAN = "cn.dancingsnow.neoecoae.client.gui.crafting.ECOCraftConfirmScreen", AELIS_PLAN = "com.appliedenhancements.client.plan.AelisCraftConfirmScreen";
    /** NeoECO's status: where its items and its CPUs start, and where the lower part of its window, the one below AE2's boxes, is. */
    private static final int ECO_X = 105, ECO_CPU_X = 11, ECO_Y = 27, ECO_LOWER = 95, ECO_LOWER_W = 237;
    /** Applied Enhancements' list. */
    private static final int AELIS_X = 14, AELIS_Y = 108, AELIS_H = 22;

    private CraftTimesAddons() {
    }

    /** Whether it has other boxes than AE2's. */
    static boolean is(@Nullable Screen screen) {
        return screen != null && (screen.getClass().getName().equals(ECO_PLAN) || screen.getClass().getName().equals(AELIS_PLAN) || !(screen instanceof AEBaseScreen<?>));
    }

    static List<Cell> cells(Screen screen, Map<AEKey, Line> lines) {
        var cells = new ArrayList<Cell>();
        Guard.run(Guard.Part.ADDONS, () -> {
            switch (screen.getClass().getName()) {
                case ECO_PLAN -> ecoPlan((AEBaseScreen<?>) screen, lines, cells);
                case AELIS_PLAN -> aelis((AEBaseScreen<?>) screen, lines, cells);
                default -> {
                    if (screen instanceof AbstractContainerScreen<?> s && EcoStatus.panel(s.getMenu()) instanceof Object panel)
                        ecoStatus(s.getMenu(), panel, lines, cells);
                }
            }
        });
        return cells;
    }

    /** AE2's kind of table with more rows, or one like it that lists the same in another order. */
    private static void ecoPlan(AEBaseScreen<?> screen, Map<AEKey, Line> lines, List<Cell> cells) {
        var keys = new ArrayList<AEKey>();
        var table = "table";

        if ((boolean) EcoStatus.call(screen, "shouldUseExactMaterialTable")) {
            table = "exactTable";
            for (var node : (List<?>) EcoStatus.call(screen, "exactMaterials"))
                keys.add((AEKey) EcoStatus.call(node, "key"));
        } else
            for (var entry : ((CraftConfirmMenu) screen.getMenu()).getPlan() instanceof CraftingPlanSummary plan ? plan.getEntries()
                    : List.<CraftingPlanSummaryEntry>of())
                keys.add(entry.getWhat());

        var boxes = EcoStatus.get(screen, table);
        int x = screen.getGuiLeft() + (int) EcoStatus.get(boxes, "x"), y = screen.getGuiTop() + (int) EcoStatus.get(boxes, "y"), rows = (int) EcoStatus.get(boxes, "rows");
        var from = ((Scrollbar) EcoStatus.get(screen, "scrollbar")).getCurrentScroll() * CraftTimesCells.COLUMNS;

        for (var i = 0; i < rows * CraftTimesCells.COLUMNS && from + i < keys.size(); i++)
            if (lines.get(keys.get(from + i)) instanceof Line line)
                cells.add(new Cell(x + i % CraftTimesCells.COLUMNS * (CraftTimesCells.W + 1), y + i / CraftTimesCells.COLUMNS * (CraftTimesCells.H + 1), line));
    }

    private static void aelis(AEBaseScreen<?> screen, Map<AEKey, Line> lines, List<Cell> cells) {
        // It can also show the plan as a tree.
        if (!((Enum<?>) EcoStatus.get(screen, "view")).name().equals("LIST"))
            return;

        var rows = (List<?>) EcoStatus.get(screen, "visible");
        var layout = EcoStatus.get(screen, "layout");
        int from = (int) EcoStatus.get(screen, "scroll"), most = (int) EcoStatus.call(layout, "visibleRows"), w = (int) EcoStatus.call(layout, "tableRight") - 25;

        for (var i = 0; i < most && from + i < rows.size(); i++)
            if (lines.get((AEKey) EcoStatus.call(rows.get(from + i), "key")) instanceof Line line)
                cells.add(new Cell(screen.getGuiLeft() + AELIS_X, screen.getGuiTop() + AELIS_Y + i * AELIS_H, w, AELIS_H, true, line));
    }

    private static void ecoStatus(AbstractContainerMenu menu, Object panel, Map<AEKey, Line> lines, List<Cell> cells) {
        if (!(at(menu, panel) instanceof Vector3f at))
            return;

        var ui = EcoStatus.get(menu, "modularUI");
        var items = EcoStatus.get(panel, "itemHit");
        float px = (float) EcoStatus.call(panel, "getPositionX"), py = (float) EcoStatus.call(panel, "getPositionY");

        for (int i = 0, most = (int) EcoStatus.get(panel, "rows") * CraftTimesCells.COLUMNS; i < most; i++) {
            int x = ECO_X + i % CraftTimesCells.COLUMNS * (CraftTimesCells.W + 1), y = ECO_Y + i / CraftTimesCells.COLUMNS * (CraftTimesCells.H + 1);
            var item = EcoStatus.call(panel, "itemAt", px + x + 33, py + y + 11);

            // Not where one of its own windows lies over the items.
            if (item != null && lines.get((AEKey) EcoStatus.call(item, "key")) instanceof Line line && EcoStatus.call(ui, "hitTestAtScreen", at.x + x + 33, at.y + y + 11) == items)
                cells.add(new Cell(Math.round(at.x) + x, Math.round(at.y) + y, line));
        }
    }

    interface EcoCpu {
        void at(int serial, int x, int y);
    }

    /** The CPUs in NeoECO's list that can be seen, and the corners of their boxes. */
    static void ecoCpus(AbstractContainerMenu menu, Object panel, EcoCpu each) {
        Guard.run(Guard.Part.ADDONS, () -> {
            if (!(at(menu, panel) instanceof Vector3f at))
                return;

            Object ui = EcoStatus.get(menu, "modularUI"), page = EcoStatus.get(panel, "cpuPage"), list = EcoStatus.get(panel, "cpuHit");

            for (int i = 0, rows = (int) EcoStatus.get(panel, "rows"); i < (int) EcoStatus.call(page, "size"); i++) {
                int row = (int) EcoStatus.call(page, "row", i), y = ECO_Y + row * (CraftTimesCells.H + 1);

                // It keeps some above and below what is shown.
                if (row >= 0 && row < rows && EcoStatus.call(ui, "hitTestAtScreen", at.x + ECO_CPU_X + 33, at.y + y + 11) == list)
                    each.at((int) EcoStatus.call(EcoStatus.call(page, "get", i), "serial"), Math.round(at.x) + ECO_CPU_X, Math.round(at.y) + y);
            }
        });
    }

    /** The lower part of NeoECO's status window, and how far up the window goes. */
    static @Nullable Rect2i window(AbstractContainerMenu menu) {
        var window = new Rect2i[1];
        Guard.run(Guard.Part.ADDONS, () -> {
            if (EcoStatus.panel(menu) instanceof Object panel && at(menu, panel) instanceof Vector3f at)
                window[0] = new Rect2i(Math.round(at.x) + ECO_LOWER, Math.round(at.y), ECO_LOWER_W, Math.round((float) EcoStatus.call(panel, "getSizeHeight")));
        });
        return window[0];
    }

    /** The corner of NeoECO's panel on the screen. Null while it is not shown or drawn smaller than it is. */
    private static @Nullable Vector3f at(AbstractContainerMenu menu, Object panel) {
        if (!(boolean) EcoStatus.call(panel, "isDisplayed") || !(EcoStatus.get(EcoStatus.get(menu, "modularUI"), "lastDrawPose") instanceof Matrix4f pose) || Math.abs(pose.m00() - 1) > 0.01)
            return null;

        return pose.transformPosition(new Vector3f((float) EcoStatus.call(panel, "getPositionX"), (float) EcoStatus.call(panel, "getPositionY"), 0));
    }
}
