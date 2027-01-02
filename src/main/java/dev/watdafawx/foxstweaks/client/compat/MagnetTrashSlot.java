package dev.watdafawx.foxstweaks.client.compat;

import java.util.ArrayList;
import java.util.List;

import dev.watdafawx.foxstweaks.client.GhostFilters;
import dev.watdafawx.foxstweaks.client.MagnetScreen;
import dev.watdafawx.foxstweaks.client.MagnetarScreen;
import net.blay09.mods.trashslot.api.IGuiContainerLayout;
import net.blay09.mods.trashslot.api.SlotRenderStyle;
import net.blay09.mods.trashslot.api.Snap;
import net.blay09.mods.trashslot.api.TrashSlotAPI;
import net.minecraft.Util;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import org.jetbrains.annotations.Nullable;

/**
 * Where TrashSlot's slot is on the windows of the magnet and the Magnetar. It is saved as a distance from the window, but the
 * panels beside that open and close, so wherever it was put it steps aside for them. Loaded with TrashSlot only.
 */
public final class MagnetTrashSlot implements IGuiContainerLayout {
    private static final int SIZE = SlotRenderStyle.LONE.getRenderWidth();
    /** Further than any screen: with no room left at all it is not shown, rather than over a panel. */
    private static final int AWAY = 10_000;

    /** How far it has to step aside, from the place it was last asked to be drawn at. */
    private int asideX, asideY;

    /** Where it was last drawn, and when: it is not asked about while the player has it switched off. */
    private static int lastX, lastY;
    private static long lastAsked;

    private MagnetTrashSlot() {
    }

    /** x, y, width and height of the slot, for EMI to keep clear (TrashSlot itself tells only JEI), or null. */
    public static int @Nullable [] spot() {
        return lastX < AWAY / 2 && Util.getMillis() - lastAsked < 500 ? new int[] {lastX, lastY, SIZE, SIZE} : null;
    }

    public static void register() {
        TrashSlotAPI.registerLayout(MagnetScreen.class, new MagnetTrashSlot());
        TrashSlotAPI.registerLayout(MagnetarScreen.class, new MagnetTrashSlot());
    }

    private static List<int[]> panels(AbstractContainerScreen<?> screen) {
        return ((GhostFilters) screen).panels();
    }

    @Override
    public List<Rect2i> getCollisionAreas(AbstractContainerScreen<?> screen) {
        return panels(screen).stream().map(p -> new Rect2i(p[0], p[1], p[2], p[3])).toList();
    }

    /** To the corners of every panel. */
    @Override
    public List<Snap> getSnaps(AbstractContainerScreen<?> screen, SlotRenderStyle style) {
        List<Snap> snaps = new ArrayList<>();
        for (int[] p : panels(screen)) {
            snaps.add(new Snap(Snap.Type.HORIZONTAL, 0, p[1]));
            snaps.add(new Snap(Snap.Type.HORIZONTAL, 0, p[1] + p[3] - SIZE));
            snaps.add(new Snap(Snap.Type.VERTICAL, p[0], 0));
            snaps.add(new Snap(Snap.Type.VERTICAL, p[0] + p[2] - SIZE, 0));
        }
        return snaps;
    }

    /** Asked before every picture, which makes it the place to look for the nearest free spot. */
    @Override
    public SlotRenderStyle getSlotRenderStyle(AbstractContainerScreen<?> screen, int x, int y) {
        List<int[]> panels = panels(screen);
        List<Integer> across = new ArrayList<>(List.of(x)), down = new ArrayList<>(List.of(y));
        for (int[] p : panels) {
            across.addAll(List.of(p[0] - SIZE, p[0] + p[2]));
            down.addAll(List.of(p[1] - SIZE, p[1] + p[3]));
        }

        int best = Integer.MAX_VALUE;
        asideX = asideY = AWAY;
        for (int sx : across)
            for (int sy : down) {
                int far = Math.abs(sx - x) + Math.abs(sy - y);
                if (far < best && sx >= 0 && sy >= 0 && sx + SIZE <= screen.width && sy + SIZE <= screen.height
                        && panels.stream().noneMatch(p -> sx < p[0] + p[2] && p[0] < sx + SIZE && sy < p[1] + p[3] && p[1] < sy + SIZE)) {
                    best = far;
                    asideX = sx - x;
                    asideY = sy - y;
                }
            }
        lastX = x + asideX;
        lastY = y + asideY;
        lastAsked = Util.getMillis();
        return SlotRenderStyle.LONE;
    }

    /** At the window's lower right corner, from its middle. */
    @Override
    public int getDefaultSlotX(AbstractContainerScreen<?> screen) {
        return screen.getXSize() / 2;
    }

    /** Beside the Magnetar, which fills a small screen from top to bottom, JEI has its buttons at the very bottom. */
    @Override
    public int getDefaultSlotY(AbstractContainerScreen<?> screen) {
        return screen.getYSize() / 2 - SIZE - (screen instanceof MagnetarScreen ? 24 : 0);
    }

    @Override
    public boolean isEnabledByDefault() {
        return true;
    }

    @Override
    public int getSlotOffsetX(AbstractContainerScreen<?> screen, SlotRenderStyle style) {
        return asideX;
    }

    @Override
    public int getSlotOffsetY(AbstractContainerScreen<?> screen, SlotRenderStyle style) {
        return asideY;
    }
}
