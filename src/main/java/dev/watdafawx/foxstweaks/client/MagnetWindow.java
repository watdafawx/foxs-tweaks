package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitScaled;
import io.github.watdafawx.foxui.KitWindowDrag;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The window of the magnet and of the Magnetar: as wide as the inventory screen and all on one page. Its title line has a dot
 * for the AE2 link, the look menu, the on/off button and one that opens the device's own panel at the right. A filter opens
 * in a panel at the left ({@link FilterPanel}). Where the screen is too narrow for both, one takes the other's place.
 */
public abstract class MagnetWindow extends Screen implements KitScaled, GhostFilters, FilterPanel.Host {
    static final int W = 176, MARGIN = 7, WIDTH = FilterPanel.WIDTH;
    /** The panel at the right, and the room its content has. */
    static final int SIDE_W = 108, SIDE_INNER = SIDE_W - 2 * MARGIN;
    /** From here on both panels fit. */
    static final int BOTH = 430;
    private static final int LEFT = FilterPanel.PANEL_W + FilterPanel.GAP, RIGHT = SIDE_W + FilterPanel.GAP;
    /** Of {@link MagnetNetwork}'s AE2 states. */
    private static final int[] LINK = {0, 0xFF8C8F9B, 0xFFF0B63C, 0xFF5FD66A};

    final FilterPanel panel = new FilterPanel(this, this::theme, this::rebuildWidgets, this);
    GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    int left, top;
    /** Whether the panel at the right is open. */
    boolean side;
    /** Null for a window that stays where it is. */
    private final @Nullable KitWindowDrag move;

    MagnetWindow(Component title, @Nullable KitWindowDrag move) {
        super(title);
        this.move = move;
    }

    GuiKitTheme theme() {
        return theme;
    }

    /** The world is watched, so it is neither dimmed nor blurred. */
    abstract boolean watching();

    abstract int height();

    /** Height of the panel at the right. */
    abstract int sideHeight();

    /** Adds what is above the filters. */
    abstract void initWindow(int x, int y);

    /** Adds the panel's widgets; x is its content's left edge, y the window's top. */
    abstract void initSide(int x, int y);

    abstract void drawWindow(GuiGraphics g, int x, int y);

    abstract void drawSide(GuiGraphics g, int x, int y);

    /** In front of the widgets; the mouse is nowhere while a popover is open. */
    void overWindow(GuiGraphics g, int x, int y, int mouseX, int mouseY) {
    }

    /** What opens the panel at the right: its picture and its language key, explained by the same with {@code .tip}. */
    abstract ItemStack sideIcon();

    abstract String sideKey();

    abstract boolean on();

    abstract void power();

    abstract Component powerTip();

    /** What the title says when pointed at. */
    abstract List<Component> about();

    /** Something is wrong that the title should show. */
    boolean trouble() {
        return false;
    }

    Component heading() {
        return title;
    }

    @Override
    protected void init() {
        theme = FoxKit.PREFS.loadTheme();
        // Laid out anew, also without the screen event that does this.
        FoxKit.POPOVERS.forget(this);

        if (side && panel.isOpen() && width < BOTH)
            side = false;

        int home = (width - W) / 2;
        left = move == null ? home : move.x(home, W, width);
        top = move == null ? homeY() : move.y(homeY(), height(), height);
        // Moved over as far as an open panel needs.
        int least = panel.isOpen() ? LEFT : 0;
        left = Mth.clamp(left, least, Math.max(least, width - W - (side ? RIGHT : 0)));

        addRenderableWidget(new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, this::theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode);
            rebuildWidgets();
        }, scaleBinding()).trigger(left + 117, top + 3));

        var power = addRenderableWidget(new ItemButton(this::theme, left + 135, top + 3, 16, ItemButton.mono("power"),
                Component.translatable("foxstweaks.magnet.power"), () -> {
                    power();
                    rebuildWidgets();
                })).square(16);
        power.explain(this::powerTip).toggles(this::on);
        power.active = editable();

        addRenderableWidget(new ItemButton(this::theme, left + 153, top + 3, ItemButton.item(sideIcon()), sideKey(), this::toggleSide))
                .square(16).litWhile(() -> side);

        initWindow(left + MARGIN, top);
        panel.place(left + MARGIN, top, height());
        if (side)
            initSide(left + W + FilterPanel.GAP + MARGIN, top);
    }

    private int homeY() {
        return Math.max(0, (height - height()) / 2);
    }

    void toggleSide() {
        side = !side;
        if (side && width < BOTH)
            panel.close();
        rebuildWidgets();
    }

    @Override
    public void opening() {
        if (width < BOTH)
            side = false;
    }

    @Override
    public boolean editable() {
        return true;
    }

    /** A switch in the row of icons, {@code i} from the left: its picture says what, its tooltip the rest. */
    ItemButton icon(int i, int y, ItemButton.Art art, String key, @Nullable BooleanSupplier on, Runnable press) {
        var b = addRenderableWidget(new ItemButton(this::theme, left + MARGIN + Math.round(i * (WIDTH - 19) / 7F), y, art, key, press)).square(19);
        if (on != null)
            b.toggles(on);
        b.active = editable();
        return b;
    }

    TextButton button(int x, int y, int w, String key, Runnable press) {
        return addRenderableWidget(new TextButton(this::theme, x, y, w, Component.translatable(key), press)).tall(15).tight()
                .tip(() -> Component.translatable(key + ".tip"));
    }

    static ItemStack aeIcon() {
        Item item = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("ae2", "item_storage_cell_1k"));
        return new ItemStack(item == Items.AIR ? Items.ENDER_CHEST : item);
    }

    @Override
    public boolean blursWorld() {
        return !watching();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (!watching())
            g.fill(0, 0, width, height, 0x68000000);

        theme.drawPanel(g, left, top, W, height());
        Component notice = panel.notice();
        GuiKitTheme.drawClippedText(g, font, notice != null ? notice : heading(), left + 8, left + 115, top + 7,
                notice != null || trouble() ? theme.error : theme.text, false);
        if (notice == null && ae() != MagnetNetwork.NO_AE2) {
            g.fill(dotX(), top + 8, dotX() + 5, top + 13, 0xFF101114);
            g.fill(dotX() + 1, top + 9, dotX() + 4, top + 12, LINK[ae()]);
        }

        drawWindow(g, left + MARGIN, top);
        panel.drawSlots(g, height());

        if (side) {
            theme.drawPanel(g, left + W + FilterPanel.GAP, top, SIDE_W, sideHeight());
            drawSide(g, left + W + FilterPanel.GAP + MARGIN, top);
        }
    }

    private int dotX() {
        return left + 13 + font.width(heading());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);

        if (FoxKit.POPOVERS.open(this) != null)
            mouseX = mouseY = -1;

        panel.render(g, font, mouseX, mouseY, side && magnetar());
        overWindow(g, left + MARGIN, top, mouseX, mouseY);

        if (panel.notice() != null || mouseY < top + 4 || mouseY >= top + 17 || mouseX < left + 6)
            return;
        if (mouseX < dotX() - 3)
            g.renderComponentTooltip(font, about(), mouseX, mouseY);
        else if (mouseX < dotX() + 8 && ae() != MagnetNetwork.NO_AE2)
            g.renderTooltip(font, font.split(network(), 170), mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (FoxKit.POPOVERS.open(this) == null && panel.clickedFirst(mouseX, mouseY, button))
            return true;

        if (super.mouseClicked(mouseX, mouseY, button))
            return true;

        // A number being typed is taken once it is left.
        setFocused(null);
        if (panel.clicked(mouseX, mouseY, button))
            return true;

        // Anywhere else on the window moves it; a right click puts it back.
        if (move == null || !move.press(mouseX, mouseY, button, left, top, W, height()))
            return false;

        if (button == 1)
            rebuildWidgets();
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (move == null || !move.held())
            return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);

        if (move.drag(mouseX, mouseY, (width - W) / 2, homeY(), W, height(), width, height))
            rebuildWidgets();
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY) || panel.scrolled(mouseX, mouseY, Stepper.wheel(scrollX, scrollY));
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (move != null)
            move.release();
        return panel.released(mouseX, mouseY) || super.mouseReleased(mouseX, mouseY, button);
    }

    /** Keys other than the inventory's that close the window. */
    boolean closes(int keyCode, int scanCode) {
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // An open popover has the first say about Escape, then the panels.
        boolean typing = getFocused() instanceof Stepper s && s.typing();
        if (FoxKit.POPOVERS.open(this) == null) {
            if (panel.keyPressed(keyCode, scanCode))
                return true;
            if (keyCode == 256 && side && !typing) {
                toggleSide();
                return true;
            }
        }

        if (keyCode != 256 && !(getFocused() instanceof KitEditBox) && !typing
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
        return panel;
    }

    @Override
    public int[] panelBounds() {
        int from = left - (panel.isOpen() ? LEFT : 0);
        return new int[] {from, top, left + W + (side ? RIGHT : 0) - from, height()};
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- hooks for client/dev/MagnetCheck ----

    public FilterPanel devPanel() {
        return panel;
    }

    public void devSide(boolean open) {
        if (side != open)
            toggleSide();
    }

    public boolean devSideOpen() {
        return side;
    }

    /** Each panel on show as x, y, width, height: the window, the filter's, the one at the right. */
    public List<int[]> devPanels() {
        List<int[]> all = new ArrayList<>(List.of(new int[] {left, top, W, height()}));
        if (panel.isOpen())
            all.add(new int[] {left - LEFT, top, FilterPanel.PANEL_W, height()});
        if (side)
            all.add(new int[] {left + W + FilterPanel.GAP, top, SIDE_W, sideHeight()});
        return all;
    }

    /** Words that do not fit their button or line, here and in the open popover. */
    public List<String> devCut() {
        List<GuiEventListener> all = new ArrayList<>(children());
        var popover = FoxKit.POPOVERS.open(this);
        if (popover != null)
            all.addAll(popover.childWidgets());
        List<String> cut = new ArrayList<>(panel.devCut());
        for (var c : all)
            if (c instanceof TextButton b && b.devCut() || c instanceof ItemButton i && i.devLabelCut())
                cut.add(((net.minecraft.client.gui.components.AbstractWidget) c).getMessage().getString());
        return cut;
    }
}
