package dev.watdafawx.foxstweaks.client.tagbus;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.MultilineTextField;
import net.minecraft.client.gui.components.Whence;

/**
 * Vanilla's multi-line text model (cursor, selection, word wrap, arrow keys, copy/cut) with the parts the tag editor
 * needs to draw its own coloured text: the wrapped lines as plain index pairs and the selection range. Its line type is
 * protected, hence the subclass.
 */
final class TagTextField extends MultilineTextField {
    TagTextField(Font font, int width) {
        super(font, width);
    }

    /** Wrapped display lines as {begin, end} into {@link #value()}. */
    List<int[]> lines() {
        List<int[]> out = new ArrayList<>();

        for (StringView v : iterateLines())
            out.add(new int[] {v.beginIndex(), v.endIndex()});

        return out;
    }

    int selectionStart() {
        return getSelected().beginIndex();
    }

    int selectionEnd() {
        return getSelected().endIndex();
    }

    /** Puts the cursor at {@code pos} with nothing selected. */
    void moveTo(int pos) {
        setSelecting(false);
        seekCursor(Whence.ABSOLUTE, pos);
    }

    /** Selects [start, end) with the cursor at the end. */
    void select(int start, int end) {
        moveTo(start);
        setSelecting(true);
        seekCursor(Whence.ABSOLUTE, end);
        setSelecting(false);
    }
}
