package dev.watdafawx.foxstweaks.client.wires;

import java.util.function.LongConsumer;
import java.util.function.Supplier;

import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitNumericStepper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** As {@link KitNumericStepper}, with a step per modifier key and numbers of any size. The wheel works all over it. */
final class WireStepper extends AbstractWidget {
    private final Supplier<GuiKitTheme> theme;
    private final long min, max;
    private final long[] steps;
    private final String unit;
    private final LongConsumer set;
    private long value;

    /** @param steps what a click or a turn of the wheel adds: alone, with Shift, with Ctrl and with both */
    WireStepper(Supplier<GuiKitTheme> theme, int w, Component name, long min, long max, long value, long[] steps, String unit, LongConsumer set) {
        super(0, 0, w, 16, name);
        this.theme = theme;
        this.min = min;
        this.max = max;
        this.value = value;
        this.steps = steps;
        this.unit = unit;
        this.set = set;
    }

    /** To the next multiple of the step, so that Shift leads from 1 to 16 and not to 17. */
    void step(int way, boolean shift, boolean ctrl) {
        var by = steps[(shift ? 1 : 0) + (ctrl ? 2 : 0)];
        var next = Math.clamp(way > 0 ? (value / by + 1) * by : (Math.ceilDiv(value, by) - 1) * by, min, max);

        if (next == value)
            return;

        value = next;
        set.accept(value);
    }

    @Override
    public void onClick(double mouseX, double mouseY) {
        var part = KitNumericStepper.partAt(getX(), width, height, mouseX);

        if (part == KitNumericStepper.MINUS || part == KitNumericStepper.PLUS)
            step(part == KitNumericStepper.PLUS ? 1 : -1, Screen.hasShiftDown(), Screen.hasControlDown());
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        // Shift makes the wheel a sideways one on some systems.
        var way = scrollY != 0 ? scrollY : scrollX;

        if (way == 0 || !isMouseOver(mouseX, mouseY))
            return false;

        step(way > 0 ? 1 : -1, Screen.hasShiftDown(), Screen.hasControlDown());
        return true;
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        var font = Minecraft.getInstance().font;
        var hover = isHovered() ? KitNumericStepper.partAt(getX(), width, height, mouseX) : KitNumericStepper.NONE;
        KitNumericStepper.paint(g, theme.get(), getX(), getY(), width, height, Component.literal(AmountText.fitting(font, value, width - 40 - font.width(unit)) + unit),
                value > min, value < max, hover, true);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput narration) {
        defaultButtonNarrationText(narration);
    }
}
