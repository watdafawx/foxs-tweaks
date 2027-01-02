package dev.watdafawx.foxstweaks.client;

import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import org.lwjgl.glfw.GLFW;

import io.github.watdafawx.foxui.GuiKitTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * A number with - and + either side. Click: 1, Shift: 5, Ctrl: 10, or as {@link #counting} says; the wheel does the same; clicking
 * the number lets it be typed.
 */
final class Stepper extends AbstractWidget {
    private int button = 12;
    private final Supplier<GuiKitTheme> theme;
    private final int min, max;
    private final IntSupplier value;
    private final IntConsumer set;
    String typed;
    /** Stands in for the number, which then cannot be typed. */
    private String caption;
    private boolean counting;
    private String before = "";
    /** For client/dev/MagnetCheck, which cannot hold a key: the step of {@link #counted}, 0 for what the keyboard says. */
    static int devBy;

    Stepper(Supplier<GuiKitTheme> theme, int x, int y, int width, int min, int max, IntSupplier value, IntConsumer set) {
        super(x, y, width, 16, Component.empty());
        this.theme = theme;
        this.min = min;
        this.max = max;
        this.value = value;
        this.set = set;
    }

    Stepper caption(String caption) {
        this.caption = caption;
        return this;
    }

    /** Written before the number while it is not typed. */
    Stepper before(String sign) {
        before = sign;
        return this;
    }

    /** For tight places: narrower buttons, and that high. */
    Stepper compact(int height) {
        button = 10;
        setHeight(height);
        return this;
    }

    /** It counts items: Shift goes to the next multiple of 16, Ctrl to that of 64. */
    Stepper counting() {
        counting = true;
        return this;
    }

    /** The next number of items up or down from there, with Shift and Ctrl as they are held. From 5, Shift leads to 16 and not 21. */
    static int counted(int from, int way) {
        int by = devBy > 0 ? devBy : Screen.hasControlDown() ? 64 : Screen.hasShiftDown() ? 16 : 1;
        return way > 0 ? (Math.floorDiv(from, by) + 1) * by : (Math.ceilDiv(from, by) - 1) * by;
    }

    /** Which way the wheel was turned; Shift makes it a sideways one on some systems. */
    static int wheel(double scrollX, double scrollY) {
        return (int) Math.signum(scrollY != 0 ? scrollY : scrollX);
    }

    boolean typing() {
        return typed != null;
    }

    private void step(int way) {
        nudge(counting ? counted(value.getAsInt(), way) - value.getAsInt()
                : way * (Screen.hasControlDown() ? 10 : Screen.hasShiftDown() ? 5 : 1));
    }

    void nudge(int by) {
        typed = null;
        set.accept(Mth.clamp(value.getAsInt() + by, min, max));
    }

    void commit() {
        if (typed != null && typed.matches("-?\\d{1,5}"))
            set.accept(Mth.clamp(Integer.parseInt(typed), min, max));
        typed = null;
    }

    /** In thousands or millions. */
    static String brief(int number) {
        return number >= 1_000_000 ? number / 1_000_000 + "M" : number >= 1000 ? number / 1000 + "k" : Integer.toString(number);
    }

    @Override
    public void onClick(double mouseX, double mouseY) {
        if (mouseX < getX() + button)
            step(-1);
        else if (mouseX >= getX() + width - button)
            step(1);
        else if (caption == null)
            typed = "";
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int way = wheel(scrollX, scrollY);

        if (!active || !isMouseOver(mouseX, mouseY) || way == 0)
            return false;

        step(way);
        return true;
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (typed == null || !(Character.isDigit(c) || c == '-' && typed.isEmpty()) || typed.length() >= 5)
            return false;

        typed += c;
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (typed == null)
            return false;

        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)
            commit();
        else if (key == GLFW.GLFW_KEY_ESCAPE)
            typed = null;
        else if (key == GLFW.GLFW_KEY_BACKSPACE && !typed.isEmpty())
            typed = typed.substring(0, typed.length() - 1);

        return true;
    }

    @Override
    public void setFocused(boolean focused) {
        super.setFocused(focused);
        if (!focused)
            commit();
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        var font = Minecraft.getInstance().font;
        var t = theme.get();
        t.drawFieldBg(g, getX() + button, getY(), width - button * 2, height, active, typed != null);

        for (int side = 0; side < 2; side++) {
            int bx = side == 0 ? getX() : getX() + width - button;
            boolean hover = active && mouseX >= bx && mouseX < bx + button && mouseY >= getY() && mouseY < getY() + height;
            t.drawButtonBg(g, bx, getY(), button, height, active, hover);
            // Drawn, not typed: the font's own - is too thin to find on the key.
            int ink = !active ? t.btnDisabledText : hover ? t.btnHoverText : t.btnText;
            int cx = bx + button / 2, cy = t.buttonTextY(getY(), height, active, hover) + 3;
            g.fill(cx - 3, cy, cx + 3, cy + 2, ink);
            if (side == 1)
                g.fill(cx - 1, cy - 2, cx + 1, cy + 4, ink);
        }

        int room = width - button * 2 - 2;
        String shown = caption != null ? caption : typed == null ? before + value.getAsInt()
                : typed + (System.currentTimeMillis() / 500 % 2 == 0 ? "_" : " ");
        // Too long for its place: the end of what is typed, or the number in thousands.
        while (font.width(shown) > room && typed != null)
            shown = shown.substring(1);
        if (font.width(shown) > room && caption == null)
            shown = brief(value.getAsInt());
        g.drawString(font, shown, getX() + (width - font.width(shown)) / 2, t.centredTextY(getY(), height) + 1,
                active ? t.fieldText : t.fieldDisabledText, false);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput narration) {
        narration.add(net.minecraft.client.gui.narration.NarratedElementType.TITLE, Component.literal(Integer.toString(value.getAsInt())));
    }
}
