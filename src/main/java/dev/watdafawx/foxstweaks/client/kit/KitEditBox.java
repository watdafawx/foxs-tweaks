package dev.watdafawx.foxstweaks.client.kit;

import java.util.function.Supplier;

import org.jetbrains.annotations.Nullable;

import net.minecraft.Util;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * AE2-styled text field backed by {@link GuiKitTheme#drawFieldBg}, with shadowless contrast-checked text,
 * blinking cursor, selection highlight, and optional placeholder text.
 */
public class KitEditBox extends EditBox {
    private final Font fontRef;
    private final Supplier<GuiKitTheme> themeSupplier;
    private long focusStartMs = Util.getMillis();
    private boolean editableFlag = true;
    @Nullable
    private Component placeholder;

    public KitEditBox(Supplier<GuiKitTheme> themeSupplier, Font font, int x, int y, int w, int h) {
        this(themeSupplier, font, x, y, w, h, Component.empty());
    }

    public KitEditBox(Supplier<GuiKitTheme> themeSupplier, Font font, int x, int y, int w, int h, Component narration) {
        super(font, x, y, w, h, narration);
        this.fontRef = font;
        this.themeSupplier = themeSupplier;
        applyTheme(themeSupplier.get());
    }

    /** Vanilla hints (setHint) show as the placeholder, so screens can swap an EditBox for this without touching their hint calls. */
    @Override
    public void setHint(Component hint) {
        super.setHint(hint);
        this.placeholder = hint;
    }

    public KitEditBox setPlaceholder(@Nullable Component placeholder) {
        this.placeholder = placeholder;
        return this;
    }

    public void applyTheme(GuiKitTheme t) {
        setTextColor(t.fieldText);
        setTextColorUneditable(t.fieldDisabledText);
    }

    @Override
    public void setEditable(boolean editable) {
        this.editableFlag = editable;
        super.setEditable(editable);
    }

    @Override
    public void setFocused(boolean focused) {
        if (focused && !isFocused())
            focusStartMs = Util.getMillis();
        super.setFocused(focused);
    }

    @Override
    public void renderWidget(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        if (!isVisible())
            return;
        GuiKitTheme theme = themeSupplier.get();
        boolean editable = this.editableFlag && this.active;
        boolean focused = this.isFocused();
        theme.drawFieldBg(gg, getX(), getY(), width, height, editable, focused);

        int textColor = editable ? theme.fieldText : theme.fieldDisabledText;
        int padX = 4;
        int innerW = Math.max(4, width - padX * 2);
        int textX = getX() + padX;
        int textY = getY() + (height - 8) / 2;

        String full = getValue();
        gg.enableScissor(getX() + 2, getY() + 1, getX() + width - 2, getY() + height - 1);

        if (full.isEmpty() && !focused && placeholder != null) {
            String ph = fontRef.plainSubstrByWidth(placeholder.getString(), innerW);
            gg.drawString(fontRef, ph, textX, textY, theme.fieldHint, false);
            gg.disableScissor();
            return;
        }

        int cursor = Mth.clamp(getCursorPosition(), 0, full.length());
        int displayPos = 0;
        if (fontRef.width(full) > innerW) {
            String upToCursor = full.substring(0, cursor);
            while (displayPos < cursor && fontRef.width(upToCursor.substring(displayPos)) > innerW - 4)
                displayPos++;
        }
        String shown = fontRef.plainSubstrByWidth(full.substring(displayPos), innerW);

        String highlighted = getHighlighted();
        if (editable && focused && !highlighted.isEmpty()) {
            int selStart = full.indexOf(highlighted, Math.max(0, cursor - highlighted.length()));
            if (selStart >= 0) {
                int selEnd = selStart + highlighted.length();
                int a = Mth.clamp(selStart - displayPos, 0, shown.length());
                int b = Mth.clamp(selEnd - displayPos, 0, shown.length());
                if (b > a) {
                    int sx0 = textX + fontRef.width(shown.substring(0, a));
                    int sx1 = textX + fontRef.width(shown.substring(0, b));
                    gg.fill(sx0, textY - 1, sx1, textY + 9, theme.dark ? 0x883A86CC : 0x885CA8F0);
                }
            }
        }
        gg.drawString(fontRef, shown, textX, textY, textColor, false);

        if (editable && focused) {
            boolean blink = ((Util.getMillis() - focusStartMs) / 400L) % 2L == 0L;
            if (blink) {
                int relCursor = Mth.clamp(cursor - displayPos, 0, shown.length());
                int cx = textX + fontRef.width(shown.substring(0, relCursor));
                gg.fill(cx, textY - 1, cx + 1, textY + 9, textColor);
            }
        }
        gg.disableScissor();
    }
}
