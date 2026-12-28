package dev.watdafawx.foxstweaks.client;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import org.jetbrains.annotations.Nullable;

import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/**
 * A button with a word on it: a small picture before it, a ">" after it when it opens something. Nothing is drawn along its edges: the lower
 * ones are what gives it its bevel (gui-kit/README.md, "Selection").
 */
class TextButton extends KitButton {
    static final int HEIGHT = 16;

    private @Nullable Supplier<Component> text, tip;
    private @Nullable Supplier<ItemButton.Art> icon;
    private @Nullable BooleanSupplier lit;
    private boolean left, more, mayCut;
    private int pad = 3;
    /** 1 draws a + instead of the word, -1 a -; the word still names it. */
    private int sign;

    TextButton(Supplier<GuiKitTheme> theme, int x, int y, int w, Component text, Runnable press) {
        super(theme, x, y, w, HEIGHT, text, b -> press.run());
    }

    /** A label that follows what it stands for. */
    TextButton(Supplier<GuiKitTheme> theme, int x, int y, int w, Supplier<Component> text, Runnable press) {
        this(theme, x, y, w, text.get(), press);
        this.text = text;
    }

    /** What it does; asked again after every press. */
    TextButton tip(Supplier<Component> tip) {
        this.tip = tip;
        refresh();
        return this;
    }

    TextButton icon(Supplier<ItemButton.Art> icon) {
        this.icon = icon;
        left = true;
        return this;
    }

    TextButton left() {
        left = true;
        return this;
    }

    /** It opens a page or a popover. */
    TextButton more() {
        more = true;
        return this;
    }

    /** Hardly any room beside the word. */
    TextButton tight() {
        pad = 1;
        return this;
    }

    /** Room before the word for something else. */
    TextButton indent(int by) {
        pad = by;
        return this;
    }

    /** A square key with + or - on it, as a {@link Stepper} has. */
    TextButton sign(boolean plus) {
        sign = plus ? 1 : -1;
        return this;
    }

    TextButton tall(int height) {
        setHeight(height);
        return this;
    }

    TextButton litWhile(BooleanSupplier lit) {
        this.lit = lit;
        return this;
    }

    /** A name from the world, which may be too long; the tooltip has all of it. */
    TextButton mayCut() {
        mayCut = true;
        return this;
    }

    void refresh() {
        if (text != null)
            setMessage(text.get());
        if (tip != null)
            setTooltip(Tooltip.create(tip.get()));
    }

    /** For client/dev/MagnetCheck: whether the word is cut off. */
    boolean devCut() {
        return sign == 0 && !mayCut && Minecraft.getInstance().font.width(getMessage()) > room();
    }

    private int room() {
        return width - 2 * pad - (icon == null ? 0 : 17) - (more ? 8 : 0);
    }

    @Override
    public void onPress() {
        super.onPress();
        refresh();
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (text != null)
            setMessage(text.get());
        if (lit != null)
            setSelected(lit.getAsBoolean());

        super.renderWidget(g, mouseX, mouseY, partialTick);

        if (!active && icon != null) {
            g.pose().pushPose();
            g.pose().translate(0, 0, 250);
            g.fill(getX() + 1, getY() + 1, getX() + 19, getY() + height - 1, theme().dark ? 0xA0202028 : 0x90606478);
            g.pose().popPose();
        }
    }

    @Override
    protected void renderLabel(GuiGraphics g, int color, int yOff) {
        if (sign != 0) {
            // Drawn, not typed: the font's own - is too thin to find on the key.
            int cx = getX() + width / 2, cy = getY() + height / 2 - 1 + yOff;
            // Green puts in, red takes out, readable on whatever face the resource pack gives the key.
            if (active) {
                GuiKitTheme t = theme();
                color = GuiKitTheme.ensureContrast(sign > 0 ? t.accentGreen : t.error, isHovered() ? t.btnHoverBg : t.btnBg, 4.5);
            }
            g.fill(cx - 3, cy, cx + 3, cy + 2, color);
            if (sign > 0)
                g.fill(cx - 1, cy - 2, cx + 1, cy + 4, color);
            return;
        }

        var font = Minecraft.getInstance().font;
        int y = getY() + (height - 7) / 2 + yOff, from = getX() + pad;

        if (icon != null) {
            icon.get().draw(g, from + 2, getY() + (height - 14) / 2 + yOff, color);
            from += 18;
        }

        int wide = font.width(getMessage()), room = room();
        if (!left)
            from += Math.max(0, (room - wide) / 2);

        GuiKitTheme.drawClippedText(g, font, getMessage(), from, getX() + width - pad - (more ? 8 : 0), y, color, false);
        if (more)
            g.drawString(font, ">", getX() + width - 8, y, color, false);
    }
}
