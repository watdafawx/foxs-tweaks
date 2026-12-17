package dev.watdafawx.foxstweaks.client.dev;

import dev.watdafawx.foxstweaks.client.WardMapScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;

/** Shared in-game scenario. Both fixtures place their block at (0, -60, 8). */
final class WardMapCheck {
    static WardMapScreen map() { return (WardMapScreen) Minecraft.getInstance().screen; }

    static void click(String label) {
        var screen = Minecraft.getInstance().screen;
        for (var widget : screen.children()) {
            if (widget instanceof Button b && b.getMessage().getString().startsWith(label)) {
                int x = b.getX()+b.getWidth()/2, y = b.getY()+b.getHeight()/2;
                if (!screen.mouseClicked(x,y,0)) throw new AssertionError("Disabled " + label);
                screen.mouseReleased(x,y,0);
                return;
            }
        }
        throw new AssertionError("Missing " + label);
    }

    static void exercise(WardMapScreen map) {
        click("Select all");
        if (map.selectedCount() != 4096 - 64) throw new AssertionError("range " + map.selectedCount());
        click("Fit area");
        click("Clear selection");
        click("Fit area");
        map.mouseScrolled(map.mapX(0),map.mapZ(8),0,-3);
        int x = map.mapX(-24), y = map.mapZ(-24), a = map.mapX(40), b = map.mapZ(40);
        map.mouseClicked(x,y,0);
        map.mouseDragged(a,b,0,a-x,b-y);
        map.mouseReleased(a,b,0);
        if (map.selectedCount() != 25) throw new AssertionError("drag " + map.selectedCount());
        for (int i = 0; i < 2; i++) {
            map.mouseClicked(map.mapX(8),map.mapZ(8),0);
            map.mouseReleased(map.mapX(8),map.mapZ(8),0);
        }
        if (map.selectedCount() != 24) throw new AssertionError("double click");
        if (map.width >= 577) {
            click("Add");
            map.mouseClicked(map.mapX(8),map.mapZ(8),0);
            map.mouseReleased(map.mapX(8),map.mapZ(8),0);
            if (map.selectedCount() != 25) throw new AssertionError("add");
            click("Remove");
            map.mouseClicked(map.mapX(8),map.mapZ(8),0);
            map.mouseReleased(map.mapX(8),map.mapZ(8),0);
            if (map.selectedCount() != 24) throw new AssertionError("remove");
            click("Replace");
        }
        click("Expand");
        if (map.selectedCount() != 49) throw new AssertionError("expand");
        click("Undo");
        if (map.selectedCount() != 24) throw new AssertionError("undo");
        click("Redo");
        if (map.selectedCount() != 49) throw new AssertionError("redo");
        click("Undo");
        click("Fit area");
    }
}
