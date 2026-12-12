package dev.watdafawx.foxstweaks.client.datawb;

import java.util.List;

/** The plug-in tabs, in tab order. */
public final class WorkbenchPanels {
    private WorkbenchPanels() {
    }

    public static List<WorkbenchPanel> create(PanelHost host) {
        List<WorkbenchPanel> panels = List.of(new LootPanel(), new TradesPanel(), new TooltipPanel());
        panels.forEach(p -> p.attach(host));
        return panels;
    }
}
