package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import java.util.Collections;
import java.util.Locale;
import java.util.Set;
import java.util.WeakHashMap;

import dev.watdafawx.foxstweaks.ClientConfig;
import io.github.watdafawx.foxui.GuiKitTheme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.ResourceLocation;

/**
 * The looks the Data Workbench can wear: same layout, different materials. The default look ({@link #VANILLA}) is
 * backed by the shared AE2-style {@link GuiKitTheme}; the other three keep their built-in material skins. Buttons are
 * reskinned through {@code mixin/WorkbenchButtonSkinMixin} while {@link #skinning} is set, which only the workbench
 * and its sub-screens do.
 */
public enum WorkbenchLook {
    VANILLA("Vanilla"),
    PARCHMENT("Cartographer"),
    WORKBENCH("Workbench"),
    BARE("Bare");

    private static final ResourceLocation PAPER = sprite("textures/map/map_background.png"),
            DARK = sprite("textures/block/dark_oak_planks.png"),
            SPRUCE = sprite("textures/block/spruce_planks.png");

    /** What {@link #inset} is filled with, dark and light: {@link WorkbenchUi#text} fits its colours to the one in use. */
    private static final int MONITOR_WELL_BG = 0xFF151822, LIGHT_WELL_BG = 0xFFE2E4EB;

    /** True while the workbench draws its widgets. */
    private static boolean skinning;

    private static GuiKitTheme cachedTheme;
    private static GuiKitTheme.Mode cachedMode;

    public final String label;

    WorkbenchLook(String label) {
        this.label = label;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public WorkbenchLook next() {
        return values()[(ordinal() + 1) % values().length];
    }

    public static WorkbenchLook current() {
        String id = DataWorkbenchPrefs.look();

        for (WorkbenchLook l : values())
            if (l.id().equals(id))
                return l;

        return VANILLA;
    }

    public static GuiKitTheme theme() {
        GuiKitTheme.Mode mode = FoxKit.PREFS.themeMode();

        if (cachedTheme == null || cachedMode != mode || cachedTheme.glass != FoxKit.PREFS.glass()) {
            cachedMode = mode;
            cachedTheme = FoxKit.PREFS.loadTheme();
        }

        return cachedTheme;
    }

    /** The workbench wears the light theme. The three material looks are always dark. */
    public static boolean light() {
        return current() == VANILLA && !theme().dark;
    }

    public static GuiKitTheme refreshTheme() {
        cachedMode = FoxKit.PREFS.themeMode();
        cachedTheme = FoxKit.PREFS.loadTheme();
        return cachedTheme;
    }

    public static void skinning(boolean on) {
        skinning = on;
    }

    public static boolean skinning() {
        return skinning;
    }

    private static ResourceLocation sprite(String path) {
        return ResourceLocation.withDefaultNamespace(path);
    }

    /** Dims the world and frames the whole workbench. */
    public static void frame(GuiGraphics g, int width, int height) {
        switch (current()) {
            case VANILLA -> {
                g.fill(0, 0, width, height, 0x98000000);
                theme().drawPanel(g, 2, 2, Math.max(8, width - 4), Math.max(8, height - 4));
            }
            case PARCHMENT -> {
                g.fill(0, 0, width, height, 0xC0140C04);
                paper(g, 0, 0, width, height);
                g.fill(4, 4, width - 4, height - 4, 0xF22B1F12);
            }
            case WORKBENCH -> {
                g.fill(0, 0, width, height, 0xC0100A04);
                board(g, DARK, 1, 1, width - 2, height - 2);
                g.fill(4, 4, width - 4, height - 4, 0xEC140C04);
            }
            case BARE -> g.fill(0, 0, width, height, 0xC0000000);
        }
    }

    public static void divider(GuiGraphics g, int x, int y, int w) {
        switch (current()) {
            case VANILLA -> theme().drawDivider(g, x, y, w);
            case PARCHMENT -> g.fill(x, y, x + w, y + 1, 0xFF8A6A40);
            case WORKBENCH -> tile(g, SPRUCE, x, y, w, 2, 0, 0, 16, 16, 16);
            case BARE -> g.fill(x, y, x + w, y + 1, 0x40FFFFFF);
        }
    }

    /** {@link #divider} turned upright. */
    public static void verticalDivider(GuiGraphics g, int x, int y, int h) {
        switch (current()) {
            case VANILLA -> theme().drawVerticalDivider(g, x, y, h);
            case PARCHMENT -> g.fill(x, y, x + 1, y + h, 0xFF8A6A40);
            case WORKBENCH -> tile(g, SPRUCE, x, y, 2, h, 0, 0, 16, 16, 16);
            case BARE -> g.fill(x, y, x + 1, y + h, 0x40FFFFFF);
        }
    }

    /** A sunken area: a list, a preview, a column. Corners, like {@code GuiGraphics.fill}. */
    public static void inset(GuiGraphics g, int x1, int y1, int x2, int y2) {
        if (current() == VANILLA) {
            theme().drawInsetFrame(g, x1, y1, Math.max(1, x2 - x1), Math.max(1, y2 - y1), light() ? LIGHT_WELL_BG : MONITOR_WELL_BG);
            return;
        }

        g.fill(x1, y1, x2, y2, 0x80000000);
        g.renderOutline(x1 - 1, y1 - 1, x2 - x1 + 2, y2 - y1 + 2, switch (current()) {
            case VANILLA -> 0xFF555555;
            case PARCHMENT -> 0xFF8A6A40;
            case WORKBENCH -> 0xFF6B4A26;
            case BARE -> 0x20FFFFFF;
        });
    }

    public static void button(GuiGraphics g, int x, int y, int w, int h, boolean active, boolean hovered, boolean selected) {
        switch (current()) {
            case VANILLA -> theme().drawButtonBg(g, x, y, w, h, active, hovered, selected);
            case PARCHMENT -> {
                paper(g, x, y, w, h);
                g.fill(x + 1, y + 1, x + w - 1, y + h - 1,
                        selected ? 0xD0902A1A : !active ? 0xE0332C22 : hovered ? 0xB06E4A24 : 0xD04A3018);
            }
            case WORKBENCH -> {
                board(g, active || selected ? SPRUCE : DARK, x + 1, y + 1, w - 2, h - 2);

                if (hovered && active)
                    g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0x38FFE0A0);

                if (selected)
                    g.renderOutline(x, y, w, h, 0xFFF0C75A);
            }
            case BARE -> {
                g.fill(x, y, x + w, y + h, selected || hovered && active ? 0x58FFFFFF : active ? 0x28FFFFFF : 0x10FFFFFF);

                if (selected)
                    g.fill(x + 3, y + h - 2, x + w - 3, y + h - 1, 0xFFFFFFFF);
            }
        }
    }

    /** The vanilla buttons that stand for the open view: vanilla has no such state. */
    private static final Set<AbstractButton> PICKED = Collections.newSetFromMap(new WeakHashMap<>());

    /** One of a row of views: the open one is lit and takes no clicks, instead of looking like it is out of order. */
    public static void picked(AbstractButton b, boolean picked) {
        b.active = !picked;

        if (picked)
            PICKED.add(b);
        else
            PICKED.remove(b);
    }

    /** Buttons that step through values, with the caption shown before the value. */
    private static final java.util.Map<AbstractButton, String> CYCLES = new WeakHashMap<>();
    private static final Set<AbstractButton> PRIMARY = Collections.newSetFromMap(new WeakHashMap<>());
    /** Room for the mark of a {@link #cycle} button. */
    public static final int CYCLE_W = 9;

    /** A button whose label is a value and whose click picks the next one: it gets two small arrows, an action does not. */
    public static void cycle(AbstractButton b, String caption) {
        CYCLES.put(b, caption);
    }

    /** Buttons that open a list of their values. */
    private static final Set<AbstractButton> DROPDOWNS = Collections.newSetFromMap(new WeakHashMap<>());

    /** A button whose label is the current value and whose click lists every value: it gets a down chevron. */
    public static void dropdown(AbstractButton b) {
        DROPDOWNS.add(b);
    }

    /** A boxed row on a page's panel, lighter than the panel in the dark theme and darker in the light one. */
    public static void card(GuiGraphics g, int x1, int y1, int x2, int y2) {
        g.fill(x1, y1, x2, y2, light() ? 0x14000000 : 0x16FFFFFF);
        g.renderOutline(x1, y1, x2 - x1, y2 - y1, light() ? 0x40000000 : 0x30FFFFFF);
    }

    /** The page's main action, one per page. */
    public static <T extends AbstractButton> T primary(T b) {
        PRIMARY.add(b);
        return b;
    }

    /** The picked row of a list: tinted, with a light-blue edge on its left. Corners, like {@code GuiGraphics.fill}. */
    public static void pickedRow(GuiGraphics g, int x1, int y1, int x2, int y2) {
        g.fill(x1, y1, x2, y2, light() ? 0x704A90D0 : 0x804A78A8);
        g.fill(x1, y1, x1 + 2, y2, current() == VANILLA ? theme().btnSelectedBg : 0xFFE0E0E0);
    }


    /** A vanilla widget button drawn in the current look, with its own label. */
    public static void button(GuiGraphics g, Font font, AbstractButton b) {
        boolean hovered = b.active && b.isHoveredOrFocused();
        boolean picked = PICKED.contains(b), live = b.active || picked;
        boolean primary = PRIMARY.contains(b) && b.active && !picked;

        if (primary && current() == VANILLA)
            theme().drawPrimaryButton(g, b.getX(), b.getY(), b.getWidth(), b.getHeight(), true, hovered);
        else
            button(g, b.getX(), b.getY(), b.getWidth(), b.getHeight(), live, hovered, picked || primary);

        Component text = b.getMessage();
        String raw = text.getString();
        String caption = CYCLES.get(b);
        int room = b.getWidth() - 4;
        boolean dropdown = DROPDOWNS.contains(b);

        if (dropdown)
            room -= CYCLE_W;

        if (caption != null) {
            room -= CYCLE_W;

            // The value matters more than its caption.
            if (font.width(caption + raw) > room)
                caption = "";
        }

        String s = WorkbenchUi.fit(font, raw, caption == null ? room : room - font.width(caption));
        int left = caption == null ? b.getX() + (b.getWidth() - font.width(s) - (dropdown ? CYCLE_W : 0)) / 2 : b.getX() + 5;

        if (current() == VANILLA) {
            GuiKitTheme t = theme();
            int bg = picked ? t.btnSelectedBg : !b.active ? t.btnDisabledBg : (hovered ? t.btnHoverBg : t.btnBg);
            int color = primary ? t.btnPrimaryText : picked ? t.btnSelectedText : !b.active ? t.btnDisabledText : (hovered ? t.btnHoverText : t.btnText);
            TextColor styled = text.getStyle().getColor();

            if (live && styled != null)
                color = GuiKitTheme.ensureContrast(0xFF000000 | styled.getValue(), bg, 4.8);

            int ty = t.buttonTextY(b.getY(), b.getHeight(), live, hovered);

            if (caption != null) {
                int faint = b.active ? GuiKitTheme.ensureContrast(t.muted, bg, 4.6) : color;
                g.drawString(font, caption, left, ty, faint, false);
                left += font.width(caption);
                arrows(g, b.getX() + b.getWidth() - 10, ty, faint);
            }

            g.drawString(font, s, left, ty, color, false);

            if (dropdown)
                chevron(g, b.getX() + b.getWidth() - 10, ty, color);

            return;
        }

        int color = live ? 0xFFFFFFFF : 0xFFA0A0A0;
        int ty = b.getY() + (b.getHeight() - 8) / 2;

        if (caption != null) {
            g.drawString(font, caption, left, ty, 0xFFB0B0B0, false);
            left += font.width(caption);
            arrows(g, b.getX() + b.getWidth() - 10, ty, 0xFFB0B0B0);
        }

        if (dropdown)
            chevron(g, b.getX() + b.getWidth() - 10, ty, color);

        // The label keeps its own style (the gold "Reload*") unless it had to be cut.
        if (s.equals(raw))
            g.drawString(font, text, left, ty, color, false);
        else
            g.drawString(font, s, left, ty, color, false);
    }

    private static void chevron(GuiGraphics g, int x, int y, int color) {
        for (int i = 0; i < 3; i++) {
            g.fill(x + i, y + 2 + i, x + i + 1, y + 3 + i, color);
            g.fill(x + 4 - i, y + 2 + i, x + 5 - i, y + 3 + i, color);
        }
    }

    /** One arrow up, one down, 5 px wide and as high as the text beside them. */
    private static void arrows(GuiGraphics g, int x, int y, int color) {
        for (int i = 0; i < 3; i++) {
            g.fill(x + 2 - i, y + i, x + 3 + i, y + 1 + i, color);
            g.fill(x + i, y + 4 + i, x + 5 - i, y + 5 + i, color);
        }
    }

    private static void board(GuiGraphics g, ResourceLocation wood, int x, int y, int w, int h) {
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xFF1C1106);
        tile(g, wood, x, y, w, h, 0, 0, 16, 16, 16);
        g.fill(x, y, x + w, y + 1, 0x50FFFFFF);
        g.fill(x, y + h - 1, x + w, y + h, 0x70000000);
    }

    /** The map background with its ragged edge kept at the edge, whatever the size. */
    private static void paper(GuiGraphics g, int x, int y, int w, int h) {
        int size = 64, b = 4, inner = size - b * 2, far = size - b;
        tile(g, PAPER, x + b, y + b, w - b * 2, h - b * 2, b, b, inner, inner, size);
        tile(g, PAPER, x + b, y, w - b * 2, b, b, 0, inner, b, size);
        tile(g, PAPER, x + b, y + h - b, w - b * 2, b, b, far, inner, b, size);
        tile(g, PAPER, x, y + b, b, h - b * 2, 0, b, b, inner, size);
        tile(g, PAPER, x + w - b, y + b, b, h - b * 2, far, b, b, inner, size);
        g.blit(PAPER, x, y, 0, 0, b, b, size, size);
        g.blit(PAPER, x + w - b, y, far, 0, b, b, size, size);
        g.blit(PAPER, x, y + h - b, 0, far, b, b, size, size);
        g.blit(PAPER, x + w - b, y + h - b, far, far, b, b, size, size);
    }

    private static void tile(GuiGraphics g, ResourceLocation texture, int x, int y, int w, int h,
            int u, int v, int uw, int vh, int size) {
        for (int dy = 0; dy < h; dy += vh)
            for (int dx = 0; dx < w; dx += uw)
                g.blit(texture, x + dx, y + dy, u, v, Math.min(uw, w - dx), Math.min(vh, h - dy), size, size);
    }
}
