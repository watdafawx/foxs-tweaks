package dev.watdafawx.foxstweaks.client.kit;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import org.jetbrains.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Routes drawing and input to a screen's open {@link KitPopover} through screen events, so a host screen needs no glue code:
 * {@code popover.attach(this)} in {@code init()} is all. The popover is drawn after the screen, and while one is open it takes
 * every mouse and key event (Esc closes it first) before the screen sees them. Dev checks that call a screen's handlers directly
 * go through {@link #mouseClicked} and friends so they behave like real input.
 */
public final class KitPopovers {
    private static final Map<Screen, List<KitPopover>> BY_SCREEN = new WeakHashMap<>();
    private static boolean installed;

    private KitPopovers() {
    }

    public static void init() {
        if (installed)
            return;

        installed = true;
        var bus = NeoForge.EVENT_BUS;
        // A screen being (re)built drops its old popovers; the new init() registers fresh ones.
        bus.addListener((ScreenEvent.Init.Pre e) -> BY_SCREEN.remove(e.getScreen()));
        bus.addListener((ScreenEvent.Render.Post e) -> render(e.getScreen(), e.getGuiGraphics(), e.getMouseX(), e.getMouseY(), e.getPartialTick()));
        bus.addListener((ScreenEvent.MouseButtonPressed.Pre e) -> {
            if (mouseClicked(e.getScreen(), e.getMouseX(), e.getMouseY(), e.getButton()))
                e.setCanceled(true);
        });
        bus.addListener((ScreenEvent.MouseButtonReleased.Pre e) -> {
            if (mouseReleased(e.getScreen(), e.getMouseX(), e.getMouseY(), e.getButton()))
                e.setCanceled(true);
        });
        bus.addListener((ScreenEvent.MouseDragged.Pre e) -> {
            if (mouseDragged(e.getScreen(), e.getMouseX(), e.getMouseY(), e.getMouseButton(), e.getDragX(), e.getDragY()))
                e.setCanceled(true);
        });
        bus.addListener((ScreenEvent.MouseScrolled.Pre e) -> {
            if (mouseScrolled(e.getScreen(), e.getMouseX(), e.getMouseY(), e.getScrollDeltaX(), e.getScrollDeltaY()))
                e.setCanceled(true);
        });
        bus.addListener((ScreenEvent.KeyPressed.Pre e) -> {
            if (keyPressed(e.getScreen(), e.getKeyCode(), e.getScanCode(), e.getModifiers()))
                e.setCanceled(true);
        });
        bus.addListener((ScreenEvent.CharacterTyped.Pre e) -> {
            if (charTyped(e.getScreen(), e.getCodePoint(), e.getModifiers()))
                e.setCanceled(true);
        });
    }

    static void register(Screen screen, KitPopover popover) {
        BY_SCREEN.computeIfAbsent(screen, s -> new ArrayList<>()).add(popover);
    }

    public static @Nullable KitPopover open(@Nullable Screen screen) {
        List<KitPopover> list = screen == null ? null : BY_SCREEN.get(screen);
        if (list == null)
            return null;

        for (KitPopover p : list)
            if (p.isOpen())
                return p;
        return null;
    }

    public static void render(Screen screen, net.minecraft.client.gui.GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        List<KitPopover> list = BY_SCREEN.get(screen);
        if (list == null)
            return;

        for (KitPopover p : list)
            p.render(gg, mouseX, mouseY, partialTick);
    }

    public static boolean mouseClicked(Screen screen, double x, double y, int button) {
        KitPopover p = open(screen);
        return p != null && p.mouseClicked(x, y, button);
    }

    public static boolean mouseReleased(Screen screen, double x, double y, int button) {
        KitPopover p = open(screen);
        return p != null && p.mouseReleased(x, y, button);
    }

    public static boolean mouseDragged(Screen screen, double x, double y, int button, double dx, double dy) {
        KitPopover p = open(screen);
        return p != null && p.mouseDragged(x, y, button, dx, dy);
    }

    public static boolean mouseScrolled(Screen screen, double x, double y, double sx, double sy) {
        KitPopover p = open(screen);
        return p != null && p.mouseScrolled(x, y, sx, sy);
    }

    public static boolean keyPressed(Screen screen, int key, int scan, int mods) {
        KitPopover p = open(screen);
        return p != null && p.keyPressed(key, scan, mods);
    }

    public static boolean charTyped(Screen screen, char c, int mods) {
        KitPopover p = open(screen);
        return p != null && p.charTyped(c, mods);
    }

    /** Convenience for dev checks: a press and release at a point, delivered the way the event hooks deliver them. */
    public static void click(Screen screen, double x, double y) {
        if (!mouseClicked(screen, x, y, 0))
            screen.mouseClicked(x, y, 0);
        if (!mouseReleased(screen, x, y, 0))
            screen.mouseReleased(x, y, 0);
    }

    public static boolean anyOpen() {
        Screen s = Minecraft.getInstance().screen;
        return open(s) != null;
    }
}
