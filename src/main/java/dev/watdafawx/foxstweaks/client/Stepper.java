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
 * A number with - and + either side. Click: 1, Shift: 5, Ctrl: 10; the wheel does the same; clicking the number
 * lets it be typed.
 */
final class Stepper extends AbstractWidget {
    private static final int BUTTON = 12;
    private static final int FIELD = 0xFF33E6FF, FIELD_OFF = 0xFF7A8290;
    private final Supplier<GuiKitTheme> theme;
    private final int min, max;
    private final IntSupplier value;
    private final IntConsumer set;
    String typed;
    /** Stands in for the number, which then cannot be typed. */
    private String caption;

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

    boolean typing() {
        return typed != null;
    }

    private static int step() {
        return Screen.hasControlDown() ? 10 : Screen.hasShiftDown() ? 5 : 1;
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

    @Override
    public void onClick(double mouseX, double mouseY) {
        if (mouseX < getX() + BUTTON)
            nudge(-step());
        else if (mouseX >= getX() + width - BUTTON)
            nudge(step());
        else if (caption == null)
            typed = "";
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        // Shift turns the wheel sideways on some systems.
        double amount = scrollY != 0 ? scrollY : scrollX;

        if (!active || !isMouseOver(mouseX, mouseY) || amount == 0)
            return false;

        nudge((int) Math.signum(amount) * step());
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
        theme.get().drawInsetFrame(g, getX() + BUTTON, getY(), width - BUTTON * 2, height, 0xFF10131C);

        for (int side = 0; side < 2; side++) {
            int bx = side == 0 ? getX() : getX() + width - BUTTON;
            boolean hover = active && mouseX >= bx && mouseX < bx + BUTTON && mouseY >= getY() && mouseY < getY() + height;
            theme.get().drawPanel(g, bx, getY(), BUTTON, height);
            g.drawCenteredString(font, side == 0 ? "-" : "+", bx + BUTTON / 2, getY() + 4,
                    hover ? FIELD : active ? 0xFFFFFFFF : FIELD_OFF);
        }

        String shown = caption != null ? caption : typed == null ? Integer.toString(value.getAsInt())
                : typed + (System.currentTimeMillis() / 500 % 2 == 0 ? "_" : " ");
        g.drawCenteredString(font, shown, getX() + width / 2, getY() + 4, typed == null ? 0xFFFFFFFF : FIELD);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput narration) {
        narration.add(net.minecraft.client.gui.narration.NarratedElementType.TITLE, Component.literal(Integer.toString(value.getAsInt())));
    }
}
