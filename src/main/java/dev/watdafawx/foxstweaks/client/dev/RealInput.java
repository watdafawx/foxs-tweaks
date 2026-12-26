package dev.watdafawx.foxstweaks.client.dev;

import java.lang.reflect.Method;

import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.components.AbstractWidget;

/**
 * Dev-only: input that enters where GLFW's does, in Minecraft's own mouse and keyboard handlers, so a check covers the screen
 * events and their cancelling too. Calling a screen's {@code mouseClicked} skips both. Positions are GUI pixels.
 */
final class RealInput {
    private RealInput() {
    }

    /** Puts the cursor there without a button, so the next frames draw the held stack and hovers at that point. */
    static void move(double x, double y) {
        var mc = Minecraft.getInstance();
        var w = mc.getWindow();
        try {
            for (var at : new Object[][] {{"xpos", x * w.getScreenWidth() / w.getGuiScaledWidth()}, {"ypos", y * w.getScreenHeight() / w.getGuiScaledHeight()}}) {
                var f = MouseHandler.class.getDeclaredField((String) at[0]);
                f.setAccessible(true);
                f.setDouble(mc.mouseHandler, (double) at[1]);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static void press(double x, double y) {
        button(x, y, 0, 1);
    }

    static void release(double x, double y) {
        button(x, y, 0, 0);
    }

    static void click(double x, double y) {
        press(x, y);
        release(x, y);
    }

    static void rightClick(double x, double y) {
        button(x, y, 1, 1);
        button(x, y, 1, 0);
    }

    /** A real move event: drags when a button is held. Takes effect on the next frame. */
    static void drag(double x, double y) {
        var mc = Minecraft.getInstance();
        var w = mc.getWindow();
        // The handler ignores moves of a window in the background, and the test window may be one.
        mc.setWindowActive(true);
        call(MouseHandler.class, mc.mouseHandler, "onMove", new Class<?>[] {long.class, double.class, double.class}, w.getWindow(),
                x * w.getScreenWidth() / w.getGuiScaledWidth(), y * w.getScreenHeight() / w.getGuiScaledHeight());
    }

    static void scroll(double x, double y, double amount) {
        move(x, y);
        call(MouseHandler.class, Minecraft.getInstance().mouseHandler, "onScroll", new Class<?>[] {long.class, double.class, double.class},
                Minecraft.getInstance().getWindow().getWindow(), 0.0, amount);
    }

    static void click(AbstractWidget w) {
        click(w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0);
    }

    static void key(int key) {
        var mc = Minecraft.getInstance();
        long window = mc.getWindow().getWindow();
        mc.keyboardHandler.keyPress(window, key, 0, 1, 0);
        mc.keyboardHandler.keyPress(window, key, 0, 0, 0);
    }

    /** Letters as a keyboard sends them: the key, then the character. */
    static void type(String text) {
        var mc = Minecraft.getInstance();
        for (char c : text.toCharArray()) {
            mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), Character.toUpperCase(c), 0, 1, 0);
            call(KeyboardHandler.class, mc.keyboardHandler, "charTyped", new Class<?>[] {long.class, int.class, int.class},
                    mc.getWindow().getWindow(), (int) c, 0);
            mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), Character.toUpperCase(c), 0, 0, 0);
        }
    }

    private static void button(double x, double y, int button, int action) {
        var mc = Minecraft.getInstance();
        var w = mc.getWindow();
        move(x, y);
        call(MouseHandler.class, mc.mouseHandler, "onPress", new Class<?>[] {long.class, int.class, int.class, int.class}, w.getWindow(), button, action, 0);
    }

    private static void call(Class<?> owner, Object target, String name, Class<?>[] types, Object... args) {
        try {
            Method m = owner.getDeclaredMethod(name, types);
            m.setAccessible(true);
            m.invoke(target, args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(name, e);
        }
    }
}
