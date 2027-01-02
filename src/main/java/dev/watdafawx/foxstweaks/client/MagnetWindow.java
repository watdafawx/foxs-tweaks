package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.magnet.MagnetMenu;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitScaled;
import io.github.watdafawx.foxui.KitWindowDrag;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The window of the magnet and of the Magnetar: as wide as the inventory screen and all on one page. Its title line has a dot
 * for the AE2 link, the look menu, the on/off button and one that opens the device's own panel at the right. A filter opens
 * in a panel at the left ({@link FilterPanel}). Where the screen is too narrow for both, one takes the other's place.
 *
 * <p>The inventory in it is the real one of a {@link MagnetMenu}, so the game and other mods treat it as any other. Only three
 * things differ: Shift-click adds the item to a filter, one put on a filter is only named there, and both panels count as part
 * of the window.
 */
public abstract class MagnetWindow extends AbstractContainerScreen<MagnetMenu> implements KitScaled, GhostFilters, FilterPanel.Host {
    /** Moves Inventory Profiles Next's buttons from our title line and choices to just below the window: from its lower edge, 85 is its own. */
    static final int IPN_BELOW = -97;
    /** Its buttons for a container's side, which these windows do not have, go off the screen: it does not heed "hide" for them. */
    static final int IPN_AWAY = 10_000;

    static final int W = 176, MARGIN = 7, WIDTH = FilterPanel.WIDTH;
    /** The panel at the right, and the room its content has. */
    static final int SIDE_W = 108, SIDE_INNER = SIDE_W - 2 * MARGIN;
    /** From here on both panels fit. */
    static final int BOTH = 430;
    private static final int LEFT = FilterPanel.PANEL_W + FilterPanel.GAP;
    /** Of {@link MagnetNetwork}'s AE2 states. */
    private static final int[] LINK = {0, 0xFF8C8F9B, 0xFFF0B63C, 0xFF5FD66A};

    final FilterPanel panel = new FilterPanel(this, this::theme, this::rebuildWidgets, this);
    GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    /** Whether the panel at the right is open. */
    boolean side;
    /** Null for a window that stays where it is. */
    private final @Nullable KitWindowDrag move;
    /** The slot an item was just taken from, as it may be dragged onto a filter. */
    private @Nullable Slot taken;
    /** Mouse buttons (one bit each) whose press was the window's own business, so their release is no slot's. */
    private int ours;
    /** Within the release of a button: what is moved by Shift then was double-clicked. */
    private boolean releasing;
    /** A window that was left for the world and asked the server to open again: the next one takes over where it was. */
    private static @Nullable MagnetWindow waiting;

    MagnetWindow(MagnetMenu menu, Inventory inventory, Component title, @Nullable KitWindowDrag move) {
        super(menu, inventory, title);
        this.move = move;
        imageWidth = W;
        imageHeight = height();
    }

    /** The window this one is the return of, or null. */
    static <T extends MagnetWindow> @Nullable T before(Class<T> type) {
        MagnetWindow was = waiting;
        waiting = null;
        return type.isInstance(was) ? type.cast(was) : null;
    }

    /** The same panels are open as in that one. */
    void resume(MagnetWindow was) {
        side = was.side;
        panel.resume(was.panel);
    }

    /** Back from the world: its menu was closed for that, so the server opens it anew. */
    void comeBack() {
        waiting = this;
        askOpen();
    }

    abstract void askOpen();

    /** Out into the world. Only hiding the window would leave its menu open on the server. */
    static void leave() {
        Minecraft.getInstance().player.closeContainer();
    }

    static void forget() {
        waiting = null;
    }

    GuiKitTheme theme() {
        return theme;
    }

    /** The world is watched, so it is neither dimmed nor blurred. */
    abstract boolean watching();

    abstract int height();

    /** Height of the panel at the right. */
    abstract int sideHeight();

    /** How wide the panel at the right is. */
    int sideWidth() {
        return SIDE_W;
    }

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
        super.init();
        theme = FoxKit.PREFS.loadTheme();
        // Laid out anew, also without the screen event that does this.
        FoxKit.POPOVERS.forget(this);

        if (side && panel.isOpen() && width < BOTH)
            side = false;

        int home = (width - W) / 2;
        leftPos = move == null ? home : move.x(home, W, width);
        topPos = move == null ? homeY() : move.y(homeY(), height(), height);
        // Moved over as far as an open panel needs.
        int least = panel.isOpen() ? LEFT : 0;
        leftPos = Mth.clamp(leftPos, least, Math.max(least, width - W - (side ? sideWidth() + FilterPanel.GAP : 0)));

        addRenderableWidget(new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, this::theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode);
            rebuildWidgets();
        }, scaleBinding()).trigger(leftPos + 117, topPos + 3));

        var power = addRenderableWidget(new ItemButton(this::theme, leftPos + 135, topPos + 3, 16, ItemButton.mono("power"),
                Component.translatable("foxstweaks.magnet.power"), () -> {
                    power();
                    rebuildWidgets();
                })).square(16);
        power.explain(this::powerTip).toggles(this::on);
        power.active = editable();

        addRenderableWidget(new ItemButton(this::theme, leftPos + 153, topPos + 3, ItemButton.item(sideIcon()), sideKey(), this::toggleSide))
                .square(16).litWhile(() -> side);

        initWindow(leftPos + MARGIN, topPos);
        panel.place(leftPos + MARGIN, topPos, height());
        if (side)
            initSide(leftPos + W + FilterPanel.GAP + MARGIN, topPos);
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
        var b = addRenderableWidget(new ItemButton(this::theme, leftPos + MARGIN + Math.round(i * (WIDTH - 19) / 7F), y, art, key, press)).square(19);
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
    public void renderTransparentBackground(GuiGraphics g) {
        if (!watching())
            g.fill(0, 0, width, height, 0x68000000);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        theme.drawPanel(g, leftPos, topPos, W, height());
        Component notice = panel.notice();
        GuiKitTheme.drawClippedText(g, font, notice != null ? notice : heading(), leftPos + 8, leftPos + 115, topPos + 7,
                notice != null || trouble() ? theme.error : theme.text, false);
        if (notice == null && ae() != MagnetNetwork.NO_AE2) {
            g.fill(dotX(), topPos + 8, dotX() + 5, topPos + 13, 0xFF101114);
            g.fill(dotX() + 1, topPos + 9, dotX() + 4, topPos + 12, LINK[ae()]);
        }

        drawWindow(g, leftPos + MARGIN, topPos);
        panel.drawSlots(g, height());

        if (side) {
            theme.drawPanel(g, leftPos + W + FilterPanel.GAP, topPos, sideWidth(), sideHeight());
            drawSide(g, leftPos + W + FilterPanel.GAP + MARGIN, topPos);
        }
    }

    /** The title is drawn with the window, and the inventory has none. */
    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
    }

    private int dotX() {
        return leftPos + 13 + font.width(heading());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);

        if (FoxKit.POPOVERS.open(this) != null)
            mouseX = mouseY = -1;

        panel.render(g, font, mouseX, mouseY, side && magnetar(), menu.getCarried());
        renderTooltip(g, mouseX, mouseY);
        overWindow(g, leftPos + MARGIN, topPos, mouseX, mouseY);

        if (panel.notice() != null || mouseY < topPos + 4 || mouseY >= topPos + 17 || mouseX < leftPos + 6)
            return;
        if (mouseX < dotX() - 3)
            g.renderComponentTooltip(font, about(), mouseX, mouseY);
        else if (mouseX < dotX() + 8 && ae() != MagnetNetwork.NO_AE2)
            g.renderTooltip(font, font.split(network(), 170), mouseX, mouseY);
    }

    /** A popover and the list of completions lie over the slots. */
    @Override
    protected boolean isHovering(int x, int y, int w, int h, double mouseX, double mouseY) {
        return FoxKit.POPOVERS.open(this) == null && !panel.onList(mouseX, mouseY) && super.isHovering(x, y, w, h, mouseX, mouseY);
    }

    private @Nullable Slot slotAt(double mouseX, double mouseY) {
        for (Slot slot : menu.slots)
            if (isHovering(slot.x, slot.y, 16, 16, mouseX, mouseY))
                return slot;

        return null;
    }

    @Override
    protected List<Component> getTooltipFromContainerItem(ItemStack stack) {
        List<Component> lines = new ArrayList<>(super.getTooltipFromContainerItem(stack));
        panel.hint(stack, lines);
        return lines;
    }

    /** What is carried is thrown out beside the panels too, not by a click on one. */
    @Override
    protected boolean hasClickedOutside(double mouseX, double mouseY, int left, int top, int button) {
        return panels().stream().noneMatch(p -> mouseX >= p[0] && mouseX < p[0] + p[2] && mouseY >= p[1] && mouseY < p[1] + p[3]);
    }

    @Override
    protected void slotClicked(@Nullable Slot slot, int id, int button, ClickType type) {
        // Let go on a panel, where there is no slot.
        if (slot == null && id != AbstractContainerMenu.SLOT_CLICKED_OUTSIDE)
            return;

        if (type != ClickType.QUICK_MOVE) {
            super.slotClicked(slot, id, button, type);
            return;
        }

        // A double click with Shift means all of the same kind: that one is in the filter already.
        if (slot != null && slot.hasItem() && !(releasing && menu.getCarried().isEmpty()))
            panel.put(slot.getItem());
    }

    /** What the window does with a press that is no slot's: its buttons, the filters, moving it. */
    private boolean pressed(double mouseX, double mouseY, int button) {
        for (GuiEventListener child : List.copyOf(children()))
            if (child.mouseClicked(mouseX, mouseY, button)) {
                setFocused(child);
                if (button == 0)
                    setDragging(true);
                return true;
            }

        // A number being typed is taken once it is left.
        setFocused(null);
        if (panel.clicked(mouseX, mouseY, button))
            return true;

        // Anywhere else on the window moves it; a right click puts it back.
        if (move == null || !move.press(mouseX, mouseY, button, leftPos, topPos, W, height()))
            return false;

        if (button == 1)
            rebuildWidgets();
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        ours |= 1 << button;
        taken = null;
        if (FoxKit.POPOVERS.open(this) == null && panel.clickedFirst(mouseX, mouseY, button, menu.getCarried()))
            return true;

        Slot slot = slotAt(mouseX, mouseY);
        if (slot == null && !hasClickedOutside(mouseX, mouseY, leftPos, topPos, button))
            return pressed(mouseX, mouseY, button);

        ours &= ~(1 << button);
        setFocused(null);
        panel.commit();
        boolean empty = menu.getCarried().isEmpty();
        boolean done = super.mouseClicked(mouseX, mouseY, button);
        if (slot != null && button == 0 && empty && !menu.getCarried().isEmpty())
            taken = slot;
        return done;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (move != null && move.held()) {
            if (move.drag(mouseX, mouseY, (width - W) / 2, homeY(), W, height(), width, height))
                rebuildWidgets();
            return true;
        }

        // A container keeps drags from its widgets, and there is a slider here.
        if (getFocused() != null && isDragging() && button == 0 && getFocused().mouseDragged(mouseX, mouseY, button, dragX, dragY))
            return true;
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY) || panel.scrolled(mouseX, mouseY, Stepper.wheel(scrollX, scrollY));
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        Slot from = taken;
        taken = null;
        if (move != null)
            move.release();
        if (panel.released(mouseX, mouseY))
            return true;

        // An item dragged onto a filter is named there, and goes back to where it was.
        if (from != null && button == 0 && panel.takes(mouseX, mouseY)) {
            panel.dropAt(menu.getCarried(), mouseX, mouseY);
            slotClicked(from, from.index, 0, ClickType.PICKUP);
            return true;
        }

        if ((ours & 1 << button) != 0) {
            ours &= ~(1 << button);
            GuiEventListener held = button == 0 && isDragging() ? getFocused() : null;
            setDragging(false);
            return held != null ? held.mouseReleased(mouseX, mouseY, button)
                    : getChildAt(mouseX, mouseY).filter(c -> c.mouseReleased(mouseX, mouseY, button)).isPresent();
        }

        releasing = true;
        try {
            return super.mouseReleased(mouseX, mouseY, button);
        } finally {
            releasing = false;
        }
    }

    /** Keys other than the inventory's that close the window. */
    boolean closes(int keyCode, int scanCode) {
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // An open popover has the first say about Escape, then the panels.
        boolean number = getFocused() instanceof Stepper s && s.typing(), typing = number || getFocused() instanceof EditBox;
        if (FoxKit.POPOVERS.open(this) == null) {
            if (panel.keyPressed(keyCode, scanCode))
                return true;
            if (keyCode == 256 && side && !number) {
                toggleSide();
                return true;
            }
        }

        // What is typed is neither the key of a slot nor one that closes the window.
        if (typing && keyCode != 256 && keyCode != 258) {
            getFocused().keyPressed(keyCode, scanCode, modifiers);
            return true;
        }

        if (!typing && closes(keyCode, scanCode)) {
            onClose();
            return true;
        }

        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void removed() {
        panel.leave();
        super.removed();
    }

    @Override
    public FilterPanel ghostPanel() {
        return panel;
    }

    @Override
    public int[] panelBounds() {
        int from = leftPos - (panel.isOpen() ? LEFT : 0);
        return new int[] {from, topPos, leftPos + W + (side ? sideWidth() + FilterPanel.GAP : 0) - from, height()};
    }

    /** Each panel on show as x, y, width, height: the window, the filter's, the one at the right. */
    @Override
    public List<int[]> panels() {
        List<int[]> all = new ArrayList<>(List.of(new int[] {leftPos, topPos, W, height()}));
        if (panel.isOpen())
            all.add(new int[] {leftPos - LEFT, topPos, FilterPanel.PANEL_W, height()});
        if (side)
            all.add(new int[] {leftPos + W + FilterPanel.GAP, topPos, sideWidth(), sideHeight()});
        return all;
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

    /** Shift with a click on that place of the inventory: the key itself cannot be held in a check. */
    public void devShift(int index) {
        for (Slot slot : menu.slots)
            if (slot.getContainerSlot() == index)
                slotClicked(slot, slot.index, 0, ClickType.QUICK_MOVE);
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
