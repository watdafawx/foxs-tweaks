package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.ModList;
import org.lwjgl.glfw.GLFW;
import dev.watdafawx.foxstweaks.TextMatch;
import java.util.Arrays;

/**
 * Every registered item as a searchable grid, pinned and recently picked ones on top. Click picks, right-click pins,
 * Ctrl+click collects several for a batch action. Search words: plain = name or id, {@code @mod}, {@code #tag}.
 */
final class WorkbenchItemGrid extends AbstractWidget {
    private static final int CELL = 18;
    private static final int LABEL = 11;

    private record Cell(Item item, ItemStack stack, String id, String text, String mod) {
    }

    private static List<Cell> all;
    private static String query = "";
    private static int scroll;
    static final Set<String> SELECTED = new LinkedHashSet<>();

    private final Consumer<ItemStack> pick;
    private final Runnable selectionChanged;
    private final String current;
    private List<Cell> results = List.of();
    private int headRows;

    WorkbenchItemGrid(int x, int y, int w, int h, String current, Consumer<ItemStack> pick, Runnable selectionChanged) {
        super(x, y, w, h, Component.literal("Items"));
        this.current = current;
        this.pick = pick;
        this.selectionChanged = selectionChanged;
        filter();
    }

    static String query() {
        return query;
    }

    static List<String> names() {
        List<String> out = new ArrayList<>();
        all().forEach(c -> {
            out.add(c.stack.getHoverName().getString());
            out.add(c.id);
        });
        return out;
    }

    void setQuery(String q) {
        if (q.equals(query))
            return;

        query = q;
        scroll = 0;
        filter();
    }

    private static List<Cell> all() {
        if (all != null && !all.isEmpty())
            return all;

        all = new ArrayList<>();

        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR)
                continue;

            var id = BuiltInRegistries.ITEM.getKey(item);
            ItemStack stack = new ItemStack(item);
            String mod = ModList.get().getModContainerById(id.getNamespace())
                    .map(c -> c.getModInfo().getDisplayName()).orElse(id.getNamespace());
            all.add(new Cell(item, stack, id.toString(),
                    (stack.getHoverName().getString() + " " + id.getPath()).toLowerCase(Locale.ROOT),
                    (id.getNamespace() + " " + mod).toLowerCase(Locale.ROOT)));
        }

        return all;
    }

    private void filter() {
        String[] words = TextMatch.words(query);
        String[] plain = Arrays.stream(words).filter(w -> !w.startsWith("@") && !w.startsWith("#")).toArray(String[]::new);
        List<Cell> out = new ArrayList<>();

        for (Cell c : all()) {
            boolean ok = true;

            for (String w : words) {
                if (w.isEmpty() || w.equals("@") || w.equals("#"))
                    continue;

                ok = switch (w.charAt(0)) {
                    case '@' -> TextMatch.fold(c.mod).contains(w.substring(1));
                    case '#' -> c.item.builtInRegistryHolder().tags()
                            .anyMatch(t -> TextMatch.fold(t.location().toString()).contains(w.substring(1)));
                    default -> TextMatch.matches(new String[] { w }, c.text, c.id);
                };

                if (!ok)
                    break;
            }

            if (ok)
                out.add(c);
        }

        TextMatch.sort(out, plain, c -> c.stack.getHoverName().getString());
        results = out;
    }

    /** Pinned, then recent, at most two rows. */
    private List<Cell> head() {
        Set<String> ids = new LinkedHashSet<>(DataWorkbenchPrefs.pins());
        ids.addAll(DataWorkbenchPrefs.recents());
        List<Cell> out = new ArrayList<>();
        int max = columns() * (height > 200 ? 2 : 1);

        for (String id : ids) {
            if (out.size() >= max)
                break;

            find(id).ifPresent(out::add);
        }

        return out;
    }

    private static Optional<Cell> find(String id) {
        return all().stream().filter(c -> c.id.equals(id)).findFirst();
    }

    private int columns() {
        return Math.max(1, (width - 2) / CELL);
    }

    private int resultsTop() {
        return getY() + 1 + (headRows == 0 ? LABEL : LABEL * 2 + headRows * CELL);
    }

    private int visibleRows() {
        return Math.max(1, (getY() + height - resultsTop()) / CELL);
    }

    private Cell at(double mx, double my) {
        int col = (int) ((mx - getX() - 1) / CELL);

        if (col < 0 || col >= columns() || mx < getX() + 1)
            return null;

        List<Cell> head = head();
        int headTop = getY() + 1 + LABEL;

        if (headRows > 0 && my >= headTop && my < headTop + headRows * CELL) {
            int i = (int) ((my - headTop) / CELL) * columns() + col;
            return i < head.size() ? head.get(i) : null;
        }

        if (my < resultsTop() || my >= resultsTop() + visibleRows() * CELL)
            return null;

        int i = (scroll + (int) ((my - resultsTop()) / CELL)) * columns() + col;
        return i >= 0 && i < results.size() ? results.get(i) : null;
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        var font = Minecraft.getInstance().font;
        List<Cell> head = head();
        headRows = head.isEmpty() ? 0 : (head.size() + columns() - 1) / columns();
        int cols = columns();
        WorkbenchLook.inset(g, getX(), getY(), getX() + width, getY() + height);
        Cell hover = at(mouseX, mouseY);
        int y = getY() + 2;

        if (headRows > 0) {
            WorkbenchUi.text(g, font, "Pinned and recent", getX() + 3, y + 1, 0xFF9EA6BC, false);

            for (int i = 0; i < head.size(); i++)
                cell(g, head.get(i), getX() + 1 + (i % cols) * CELL, y + LABEL - 1 + (i / cols) * CELL, hover);

            y += LABEL + headRows * CELL;
        }

        String count = results.size() + (results.size() == 1 ? " item" : " items");
        WorkbenchUi.text(g, font, WorkbenchUi.fit(font, count, width - 6), getX() + 3, y + 1, 0xFF9EA6BC, false);
        int rows = (results.size() + cols - 1) / cols;
        scroll = Math.max(0, Math.min(scroll, rows - visibleRows()));

        for (int r = 0; r < visibleRows(); r++) {
            for (int c = 0; c < cols; c++) {
                int i = (scroll + r) * cols + c;

                if (i < results.size())
                    cell(g, results.get(i), getX() + 1 + c * CELL, resultsTop() + r * CELL, hover);
            }
        }

        if (rows > visibleRows()) {
            int track = visibleRows() * CELL;
            int bar = Math.max(8, track * visibleRows() / rows);
            int by = resultsTop() + (track - bar) * scroll / (rows - visibleRows());
            WorkbenchUi.fill(g, getX() + width - 2, by, getX() + width, by + bar, 0xA0FFFFFF);
        }
    }

    private void cell(GuiGraphics g, Cell c, int x, int y, Cell hover) {
        boolean marked = SELECTED.contains(c.id);

        if (c.id.equals(current))
            g.renderOutline(x, y, CELL, CELL, 0xFFFFFF55);

        if (marked)
            WorkbenchUi.fill(g, x, y, x + CELL, y + CELL, 0x8060C060);
        else if (hover != null && hover.id.equals(c.id))
            WorkbenchUi.fill(g, x, y, x + CELL, y + CELL, 0x40FFFFFF);

        g.renderItem(c.stack, x + 1, y + 1);
    }

    /** Drawn by the screen after everything else. */
    void renderHover(GuiGraphics g, int mouseX, int mouseY) {
        if (!visible || !isMouseOver(mouseX, mouseY))
            return;

        Cell c = at(mouseX, mouseY);

        if (c == null)
            return;

        g.renderComponentTooltip(Minecraft.getInstance().font, List.of(c.stack.getHoverName(),
                Component.literal(c.id).withStyle(ChatFormatting.DARK_GRAY),
                Component.literal("Right-click: pin. Ctrl+click: collect several").withStyle(ChatFormatting.GRAY)), mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!visible || !isMouseOver(mouseX, mouseY))
            return false;

        Cell c = at(mouseX, mouseY);

        if (c == null)
            return true;

        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            DataWorkbenchPrefs.togglePin(c.id);
            return true;
        }

        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT)
            return true;

        if (Screen.hasControlDown()) {
            if (!SELECTED.remove(c.id))
                SELECTED.add(c.id);

            selectionChanged.run();
            return true;
        }

        DataWorkbenchPrefs.addRecent(c.id);
        pick.accept(c.stack.copy());
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll = Math.max(0, scroll - (int) Math.signum(scrollY) * 3);
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput out) {
        defaultButtonNarrationText(out);
    }
}
