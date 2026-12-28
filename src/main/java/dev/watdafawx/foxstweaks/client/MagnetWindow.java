package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitCheckbox;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitIconButton;
import io.github.watdafawx.foxui.KitRail;
import io.github.watdafawx.foxui.KitRailButton;
import io.github.watdafawx.foxui.KitScaled;
import io.github.watdafawx.foxui.KitSprites;
import io.github.watdafawx.foxui.KitWindowDrag;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The window of the magnet and of the Magnetar: as wide as the inventory screen, a title with the look menu and the on/off
 * button, and a rail of pages at its right side. The first page is the {@link FilterPanel}, where a slot opens a taller page
 * with buttons of its own in the title line. Every page starts at the same height, so the rail stays put.
 */
public abstract class MagnetWindow extends Screen implements KitScaled, GhostFilters, FilterPanel.Host {
    static final int W = 176, MARGIN = 7, BODY = 23, WIDTH = FilterPanel.WIDTH;
    private static final int RAIL = 24, TOTAL = W + RAIL + 1;

    final FilterPanel panel = new FilterPanel(this, this::theme, this::rebuildWidgets, this);
    GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    int left, top, h;
    private KitRail rail;
    /** Null for a window that stays where it is. */
    private final @Nullable KitWindowDrag move;

    MagnetWindow(Component title, @Nullable KitWindowDrag move) {
        super(title);
        this.move = move;
    }

    GuiKitTheme theme() {
        return theme;
    }

    /** Whether the page with the filters is open. */
    abstract boolean filtering();

    /** The world is watched on this page, so it is neither dimmed nor blurred. */
    abstract boolean watching();

    /** Height of the open page under the title, unless it is the filters. */
    abstract int page();

    /** Adds the open page's widgets at that place, unless it is the filters. */
    abstract void initPage(int x, int y);

    abstract void initTabs();

    abstract Component heading();

    abstract boolean on();

    abstract void power();

    abstract Component powerTip();

    @Override
    protected void init() {
        theme = FoxKit.PREFS.loadTheme();
        // Laid out anew, also without the screen event that does this.
        FoxKit.POPOVERS.forget(this);

        h = filtering() ? panel.height() : BODY + page() + MARGIN;
        left = (width - TOTAL) / 2;
        top = place(height, h);
        if (move != null) {
            left = move.x(left, TOTAL, width);
            top = move.y(top, h, height);
        }

        rail = new KitRail(this::theme, KitRail.Orientation.VERTICAL, left + W + 1, top + BODY - 2, RAIL, KitRail.Edge.LEFT);
        initTabs();

        if (filtering() && panel.inSlot()) {
            panel.place(left + MARGIN, top);
            return;
        }

        var power = addRenderableWidget(new ItemButton(this::theme, left + W - MARGIN - 16, top + 3, 16, ItemButton.mono("power"),
                Component.translatable("foxstweaks.magnet.power"), () -> {
                    power();
                    rebuildWidgets();
                }));
        power.explain(this::powerTip).toggles(this::on).setHeight(16);
        power.active = editable();
        addRenderableWidget(new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, this::theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode);
            rebuildWidgets();
        }, scaleBinding()).trigger(left + W - MARGIN - 34, top + 3));

        if (filtering())
            panel.place(left + MARGIN, top);
        else
            initPage(left + MARGIN, top + BODY);
    }

    boolean editable() {
        return true;
    }

    /** The top of a window that tall: where the tallest one starts, unless it would leave the screen at the bottom. */
    static int place(int screenH, int windowH) {
        return Math.max(0, Math.min((screenH - FilterPanel.HEIGHT) / 2, screenH - windowH - 2));
    }

    /** A page in the rail, named by a language key and explained by the same with {@code .tip}. */
    KitRailButton tab(ItemStack icon, String key, boolean open, Runnable show) {
        Component name = Component.translatable(key);
        return addRenderableWidget(rail.add(KitRailButton.item(this::theme, 0, 0, 0, 0, icon, name,
                Component.empty().append(name).append("\n").append(Component.translatable(key + ".tip").withStyle(net.minecraft.ChatFormatting.GRAY)),
                b -> show.run()), 20).setSelected(open));
    }

    /** A setting: a tick box with a few words. */
    KitCheckbox tick(int x, int y, int w, String key, boolean on, Consumer<Boolean> set) {
        var box = addRenderableWidget(new KitCheckbox(this::theme, x, y, Component.translatable(key), on, set));
        box.setWidth(Math.min(box.getWidth(), w));
        box.setTooltip(Tooltip.create(Component.translatable(key + ".tip")));
        return box;
    }

    TextButton button(int x, int y, int w, String key, Runnable press) {
        return addRenderableWidget(new TextButton(this::theme, x, y, w, Component.translatable(key), press))
                .tip(() -> Component.translatable(key + ".tip"));
    }

    /** The way back from a page that belongs to another. */
    void back(Runnable go) {
        addRenderableWidget(new KitIconButton(this::theme, left + MARGIN, top + 4, 15, KitSprites.Icon.ARROW_LEFT,
                Component.translatable("foxstweaks.filter.done"), b -> {
                    go.run();
                    rebuildWidgets();
                }));
    }

    static ItemStack aeIcon() {
        Item item = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("ae2", "item_storage_cell_1k"));
        return new ItemStack(item == Items.AIR ? Items.ENDER_CHEST : item);
    }

    /** Room the open page's own buttons take at the start and the end of the title line. */
    int titleInset() {
        return panel.titleInset();
    }

    int titleEnd() {
        return 0;
    }

    @Override
    public boolean blursWorld() {
        return !watching();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (!watching())
            g.fill(0, 0, width, height, 0x68000000);

        theme.drawPanel(g, left, top, W, h);
        rail.render(g);

        Component notice = filtering() ? panel.notice() : null;
        Component line = notice != null ? notice : filtering() && panel.title() != null ? panel.title() : heading();
        int end = filtering() ? panel.titleEnd() : 38 + titleEnd();
        GuiKitTheme.drawClippedText(g, font, line, left + MARGIN + 1 + (filtering() ? panel.titleInset() : titleInset()),
                left + W - MARGIN - end, top + 8, notice != null ? theme.error : theme.text, false);

        if (filtering())
            panel.drawSlots(g);
        else
            drawPage(g, left + MARGIN, top + BODY);
    }

    void drawPage(GuiGraphics g, int x, int y) {
    }

    /** In front of the widgets; the mouse is nowhere while a popover is open. */
    void overPage(GuiGraphics g, int x, int y, int mouseX, int mouseY) {
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);

        if (FoxKit.POPOVERS.open(this) != null)
            mouseX = mouseY = -1;

        if (filtering())
            panel.render(g, font, mouseX, mouseY);
        else
            overPage(g, left + MARGIN, top + BODY, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button))
            return true;

        // A number being typed is taken once it is left.
        setFocused(null);
        if (filtering() ? panel.clicked(mouseX, mouseY, button) : clickedPage(mouseX, mouseY, button))
            return true;

        // Anywhere else on the window moves it; a right click puts it back.
        if (move == null || !move.press(mouseX, mouseY, button, left, top, W, h))
            return false;

        if (button == 1)
            rebuildWidgets();
        return true;
    }

    boolean clickedPage(double mouseX, double mouseY, int button) {
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (move == null || !move.held())
            return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);

        if (move.drag(mouseX, mouseY, (width - TOTAL) / 2, place(height, h), TOTAL, h, width, height))
            rebuildWidgets();
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY) || filtering() && panel.scrolled(mouseX, mouseY, scrollY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (move != null)
            move.release();
        return filtering() && panel.released(mouseX, mouseY) || super.mouseReleased(mouseX, mouseY, button);
    }

    /** Keys other than the inventory's that close the window. */
    boolean closes(int keyCode, int scanCode) {
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // An open popover has the first say about Escape.
        if (FoxKit.POPOVERS.open(this) == null && filtering() && panel.keyPressed(keyCode))
            return true;

        if (keyCode != 256 && !(getFocused() instanceof KitEditBox) && !(getFocused() instanceof Stepper s && s.typing())
                && (closes(keyCode, scanCode) || minecraft.options.keyInventory.matches(keyCode, scanCode))) {
            onClose();
            return true;
        }

        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void removed() {
        panel.leave();
    }

    @Override
    public FilterPanel ghostPanel() {
        return filtering() ? panel : null;
    }

    @Override
    public int[] panelBounds() {
        return new int[] {left, top, TOTAL, h};
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- hooks for client/dev/MagnetCheck ----

    public FilterPanel devPanel() {
        return panel;
    }

    /** Words that do not fit their button, tick box or line, here and in the open popover. */
    public List<String> devCut() {
        List<GuiEventListener> all = new ArrayList<>(children());
        var popover = FoxKit.POPOVERS.open(this);
        if (popover != null)
            all.addAll(popover.childWidgets());
        List<String> cut = new ArrayList<>(filtering() ? panel.devCut() : List.of());
        for (var c : all)
            if (c instanceof TextButton b && b.devCut() || c instanceof KitCheckbox k && font.width(k.getMessage()) + KitCheckbox.SIZE + 4 > k.getWidth())
                cut.add(((net.minecraft.client.gui.components.AbstractWidget) c).getMessage().getString());
        return cut;
    }
}
