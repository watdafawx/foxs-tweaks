package dev.watdafawx.foxstweaks.client.crafttime;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import appeng.api.stacks.AEKey;
import appeng.client.gui.AEBaseScreen;
import appeng.client.gui.me.crafting.AbstractTableRenderer;
import appeng.client.gui.me.crafting.CraftConfirmScreen;
import appeng.client.gui.me.crafting.CraftingCPUScreen;
import appeng.client.gui.style.PaletteColor;
import appeng.client.gui.widgets.Scrollbar;
import appeng.menu.me.crafting.CraftConfirmMenu;
import appeng.menu.me.crafting.CraftingPlanSummaryEntry;
import appeng.menu.me.crafting.CraftingStatus;
import appeng.menu.me.crafting.CraftingStatusEntry;
import dev.watdafawx.foxstweaks.crafttime.Guard;
import dev.watdafawx.foxstweaks.crafttime.Report.Click;
import dev.watdafawx.foxstweaks.crafttime.Report.Line;
import dev.watdafawx.foxstweaks.crafttime.Report.State;
import io.github.watdafawx.foxui.GuiKitTheme;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ContainerScreenEvent;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2i;

/**
 * The time under each item in the boxes of AE2's crafting plan and status, more of it below AE2's own tooltip, and a click that outlines
 * the item's pattern providers. AE2's table is only read, never changed: which box holds what is worked out from the list and the scroll
 * bar as the table itself does. The screens that NeoECO and Applied Enhancements put in place of AE2's are read by {@link CraftTimesAddons}.
 */
public final class CraftTimesCells {
    /** AE2's table: three columns of boxes with a line between them. */
    static final int W = 67, H = 22, COLUMNS = 3;
    private static final Map<String, Field> FIELDS = new HashMap<>();

    /** A box on the screen that holds something with a time. */
    public record Cell(int x, int y, int w, int h, boolean row, Line line) {
        /** One of AE2's boxes, with the icon at its right. */
        Cell(int x, int y, Line line) {
            this(x, y, W, H, false, line);
        }

        boolean has(double mx, double my) {
            return mx >= x && my >= y && mx < x + w && my < y + h;
        }
    }

    /** Where AE2's tooltip was drawn this frame: left, top, bottom. */
    static int @Nullable [] theirs;
    private static boolean ours, pressed;

    private CraftTimesCells() {
    }

    static void init() {
        var bus = NeoForge.EVENT_BUS;
        bus.addListener((ScreenEvent.Render.Pre e) -> theirs = null);
        // Right after the table, in the same depth: what an addon opens over the table covers this too.
        bus.addListener((ContainerScreenEvent.Render.Foreground e) -> Guard.run(Guard.Part.CELLS, () -> {
            var g = e.getGuiGraphics();
            g.pose().pushPose();
            g.pose().translate(-e.getContainerScreen().getGuiLeft(), -e.getContainerScreen().getGuiTop(), 0);

            for (var cell : cells(e.getContainerScreen()))
                draw(g, cell, ink(e.getContainerScreen()));

            g.pose().popPose();
        }));
        bus.addListener(EventPriority.LOWEST, (RenderTooltipEvent.Pre e) -> {
            if (!ours && (Minecraft.getInstance().screen instanceof AEBaseScreen<?> || CraftTimesBar.shown(Minecraft.getInstance().screen)
                    || !CraftTimesHints.boxes(Minecraft.getInstance().screen).isEmpty()))
                Guard.run(Guard.Part.CELLS, () -> theirs = place(e));
        });
        bus.addListener((ScreenEvent.Render.Post e) -> Guard.run(Guard.Part.CELLS, () -> {
            if (under(e.getScreen(), e.getMouseX(), e.getMouseY()) instanceof Cell cell && theirs != null)
                tooltip(e.getScreen(), e.getGuiGraphics(), words(cell.line), theirs);
        }));
        bus.addListener(EventPriority.NORMAL, false, ScreenEvent.MouseButtonPressed.Pre.class, e -> Guard.run(Guard.Part.CELLS, () -> {
            // With Shift it is ExtendedAE Plus' click.
            if (e.getButton() == 0 && !Screen.hasShiftDown() && (!(e.getScreen() instanceof AEBaseScreen<?>) || free(e.getScreen(), e.getMouseX(), e.getMouseY()))
                    && under(e.getScreen(), e.getMouseX(), e.getMouseY()) instanceof Cell cell) {
                click(cell.line.what());
                pressed = true;
                e.setCanceled(true);
            }
        }));
        bus.addListener(EventPriority.NORMAL, false, ScreenEvent.MouseButtonReleased.Pre.class, e -> {
            if (pressed) {
                pressed = false;
                e.setCanceled(true);
            }
        });
    }

    // ---- which box holds what

    public static List<Cell> cells(@Nullable Screen screen) {
        if (!CraftTimesBar.shown(screen) || !Guard.on(Guard.Part.CELLS))
            return List.of();

        var lines = new HashMap<AEKey, Line>();
        for (var line : CraftTimesClient.report.lines())
            lines.put(line.what(), line);

        if (CraftTimesAddons.is(screen))
            return CraftTimesAddons.cells(screen, lines);

        Class<?> type = screen instanceof CraftingCPUScreen<?> ? CraftingCPUScreen.class : screen instanceof CraftConfirmScreen ? CraftConfirmScreen.class : null;

        try {
            if (type == null || !(field(type, "table").get(screen) instanceof AbstractTableRenderer<?> table) || !(field(type, "scrollbar").get(screen) instanceof Scrollbar bar))
                return List.of();

            var ae = (AEBaseScreen<?>) screen;
            var keys = keys(ae);
            int x = ae.getGuiLeft() + field(AbstractTableRenderer.class, "x").getInt(table), y = ae.getGuiTop() + field(AbstractTableRenderer.class, "y").getInt(table);
            int from = bar.getCurrentScroll() * COLUMNS, most = field(AbstractTableRenderer.class, "rows").getInt(table) * COLUMNS;
            var cells = new ArrayList<Cell>();

            for (var i = 0; i < most && from + i < keys.size(); i++)
                if (lines.get(keys.get(from + i)) instanceof Line line)
                    cells.add(new Cell(x + i % COLUMNS * (W + 1), y + i / COLUMNS * (H + 1), line));

            return cells;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static List<AEKey> keys(AEBaseScreen<?> screen) throws ReflectiveOperationException {
        if (screen.getMenu() instanceof CraftConfirmMenu menu)
            return menu.getPlan() == null ? List.of() : menu.getPlan().getEntries().stream().map(CraftingPlanSummaryEntry::getWhat).toList();

        return field(CraftingCPUScreen.class, "status").get(screen) instanceof CraftingStatus status ? status.getEntries().stream().map(CraftingStatusEntry::getWhat).toList() : List.of();
    }

    private static Field field(Class<?> type, String name) throws ReflectiveOperationException {
        var field = FIELDS.get(type.getName() + name);

        if (field == null) {
            field = type.getDeclaredField(name);
            field.setAccessible(true);
            FIELDS.put(type.getName() + name, field);
        }
        return field;
    }

    private static @Nullable Cell under(Screen screen, double mx, double my) {
        for (var cell : cells(screen))
            if (cell.has(mx, my))
                return cell;

        return null;
    }

    /** False where a widget of an addon lies over the table. */
    private static boolean free(Screen screen, double mx, double my) {
        return screen.getChildAt(mx, my).isEmpty();
    }

    // ---- drawing

    static int ink(Screen screen) {
        return screen instanceof AEBaseScreen<?> ae ? ae.getStyle().getColor(PaletteColor.DEFAULT_TEXT_COLOR).toARGB() | 0xFF000000 : 0xFF413F54;
    }

    /** In the letters AE2 uses there, below the icon, where it writes nothing itself. */
    private static void draw(GuiGraphics g, Cell cell, int ink) {
        var line = cell.line;
        var stuck = line.state().stuck();
        // No number on a stuck one: it would be read as the time left.
        var text = stuck ? Component.translatable("foxstweaks.crafttime.stuck").getString() : line.ticks() < 0 ? "?" : CraftTimesClient.time(line.ticks());
        label(g, text, cell.row ? cell.x + 27 : cell.x + cell.w - 1, cell.y + cell.h, !cell.row, stuck, ink);
    }

    /** Half as high as other text. {@code x} is where it ends, or where it starts. */
    static void label(GuiGraphics g, String text, int x, int bottom, boolean ends, boolean stuck, int ink) {
        var font = Minecraft.getInstance().font;
        g.pose().pushPose();
        // Over the icon, under every tooltip.
        g.pose().translate(ends ? x - font.width(text) / 2F : x, bottom - 4.5F, 200);
        g.pose().scale(0.5F, 0.5F, 1);

        // The icon behind it can have any colour. AE2's ink is light with a dark resource pack.
        g.fill(-2, -2, font.width(text) + 1, 9, stuck ? 0xFFB3261E : GuiKitTheme.relativeLuminance(ink) > 0.4 ? 0xD8262731 : 0xD8E2E4EE);
        g.drawString(font, text, 0, 0, stuck ? 0xFFFFFFFF : ink, false);
        g.pose().popPose();
    }

    private static int[] place(RenderTooltipEvent.Pre e) {
        var h = e.getComponents().size() == 1 ? -2 : 0;
        var w = 0;

        for (var part : e.getComponents()) {
            h += part.getHeight();
            w = Math.max(w, part.getWidth(e.getFont()));
        }

        var at = e.getTooltipPositioner().positionTooltip(e.getScreenWidth(), e.getScreenHeight(), e.getX(), e.getY(), w, h);
        // AE2 draws it from inside its window.
        var pose = e.getGraphics().pose().last().pose();
        return new int[] {at.x() + Math.round(pose.m30()), at.y() + Math.round(pose.m31()), at.y() + Math.round(pose.m31()) + h};
    }

    /** Below AE2's own tooltip, or above it if there is no room. */
    static void tooltip(Screen screen, GuiGraphics g, List<Component> words, int[] by) {
        var font = Minecraft.getInstance().font;
        var text = new ArrayList<FormattedCharSequence>();
        for (var part : words)
            text.addAll(font.split(part, 220));

        int h = text.size() * 10, below = by[2] + 9;
        var y = below + h + 4 <= screen.height ? below : by[1] - 9 - h >= 4 ? by[1] - 9 - h : screen.height - h - 4;
        ours = true;

        try {
            g.renderTooltip(font, text, (sw, sh, mx, my, w, th) -> new Vector2i(Math.max(4, Math.min(by[0], sw - w - 4)), y), 0, 0);
        } finally {
            ours = false;
        }
    }

    private static List<Component> words(Line line) {
        var lines = new ArrayList<Component>();
        if (line.state().stuck())
            lines.add(Component.translatable("foxstweaks.crafttime.stuck").withColor(CraftTimesClient.onDark(line.state()) & 0xFFFFFF));
        else
            lines.add(line.ticks() < 0 ? grey(Component.translatable("foxstweaks.crafttime.tip.no_time")) : Component.translatable(
                line.state() == State.PLANNED ? "foxstweaks.crafttime.tip.takes" : "foxstweaks.crafttime.tip.time", CraftTimesClient.time(line.ticks())));

        if (line.state() != State.PLANNED)
            lines.add(Component.translatable("foxstweaks.crafttime.state." + CraftTimesClient.name(line.state()), line.why().map(AEKey::getDisplayName).orElse(Component.empty()),
                    CraftTimesClient.time(line.idle())).withColor(line.state().stuck() ? 0xFFFFFF : CraftTimesClient.onDark(line.state()) & 0xFFFFFF));
        if (line.providers() > 0)
            lines.add(grey(Component.translatable("foxstweaks.crafttime.tip.providers", line.providers())));

        lines.add(Component.translatable("foxstweaks.crafttime.tip.click").withStyle(ChatFormatting.GRAY));
        if (line.ticks() >= 0)
            lines.add(Component.translatable("foxstweaks.crafttime.tip.forget").withStyle(ChatFormatting.GRAY));

        return lines;
    }

    private static Component grey(MutableComponent text) {
        return text.withStyle(ChatFormatting.GRAY);
    }

    // ---- clicks

    private static void click(AEKey what) {
        if (Screen.hasControlDown() && Screen.hasAltDown()) {
            CraftTimesClient.click(Click.What.FORGET, what);
            CraftTimesBar.note(Component.translatable("foxstweaks.crafttime.forgotten", what.getDisplayName()));
        } else
            CraftTimesClient.click(Click.What.SHOW, what);

        CraftTimesBar.sound();
    }
}
