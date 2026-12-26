package dev.watdafawx.foxstweaks.client.raven;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.raven.RavenShelfBlockEntity;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;

/** Dev-only door for {@code client.dev.RavenShelfCheck}: forces what the shelf thinks it sees, and reads its state. */
public final class RavenShelfDev {
    private RavenShelfDev() {
    }

    public static void watched(@Nullable Boolean value) {
        RavenShelfFx.devWatched = value;
    }

    public static void aimed(@Nullable Boolean value) {
        RavenShelfFx.devAimed = value;
    }

    public static void eye(@Nullable Boolean value) {
        RavenShelfFx.devEye = value;
    }

    /** 0 calm, 1 sleepy, 2 curious, 3 restless, 4 proud, 5 mischievous; negative: by the day. */
    public static void mood(int index) {
        RavenShelfFx.devMood = index < 0 ? null : RavenMood.values()[index];
    }

    public static String moodName(RavenShelfBlockEntity shelf) {
        return RavenShelfFx.of(shelf).mood.label().getString();
    }

    public static void reset(RavenShelfBlockEntity shelf) {
        shelf.fx = null;
    }

    /** The order of the books, to tell one arrangement from another. */
    public static String arrangement(RavenShelfBlockEntity shelf) {
        var sb = new StringBuilder();
        for (var b : RavenShelfFx.of(shelf).books)
            sb.append(b.row).append(':').append((int) b.x).append(' ');
        return sb.toString();
    }

    public static float familiar(RavenShelfBlockEntity shelf) {
        return RavenShelfFx.of(shelf).familiar.now;
    }

    /** How many different titles the next {@code n} looks bring. */
    public static int differentTitles(int n) {
        var seen = new java.util.HashSet<Integer>();
        int last = -1;
        for (int i = 0; i < n; i++)
            seen.add(last = RavenShelfFx.nextTitle(last));
        return seen.size();
    }

    /** The table or machine the runes run to. */
    @Nullable
    public static net.minecraft.core.BlockPos runeTarget(RavenShelfBlockEntity shelf) {
        return RavenShelfFx.of(shelf).reader;
    }

    public static float awake(RavenShelfBlockEntity shelf) {
        return RavenShelfFx.of(shelf).awake.now;
    }

    /** Slider {@code row}'s point for a value, in GUI pixels. */
    public static double[] sliderAt(Screen screen, int row, int value) {
        var s = (RavenShelfScreen) screen;
        return new double[] {s.left + RavenShelfScreen.BAR_X + value * RavenShelfScreen.BAR_W / 100.0, s.top + RavenShelfScreen.ROW_Y + row * RavenShelfScreen.ROW_H + 5.5};
    }

    public static double[] switchAt(Screen screen, int index) {
        for (var c : screen.children())
            if (c instanceof RavenShelfScreen.Switch w && w.index == index)
                return new double[] {w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0};
        throw new IllegalStateException("no switch " + index);
    }

    public static boolean isOpen(@Nullable Screen screen) {
        return screen instanceof RavenShelfScreen;
    }

    /** Null when every widget is on screen, inside the panel and clear of the others; else what is wrong. */
    @Nullable
    public static String layout(Screen screen) {
        var s = (RavenShelfScreen) screen;
        if (s.left < 0 || s.top < 0 || s.left + RavenShelfScreen.W > s.width || s.top + RavenShelfScreen.H > s.height)
            return "panel off screen at " + s.left + "," + s.top;

        var widgets = s.children().stream().filter(AbstractWidget.class::isInstance).map(AbstractWidget.class::cast).toList();
        for (int i = 0; i < widgets.size(); i++) {
            var a = widgets.get(i);
            if (a.getX() < s.left + 3 || a.getY() < s.top + 3 || a.getRight() > s.left + RavenShelfScreen.W - 3 || a.getBottom() > s.top + RavenShelfScreen.H - 3)
                return a.getMessage().getString() + " leaves the panel";
            for (int j = i + 1; j < widgets.size(); j++) {
                var b = widgets.get(j);
                if (a.getX() < b.getRight() && b.getX() < a.getRight() && a.getY() < b.getBottom() && b.getY() < a.getBottom())
                    return a.getMessage().getString() + " overlaps " + b.getMessage().getString();
            }
        }
        return null;
    }
}
