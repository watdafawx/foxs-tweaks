package dev.watdafawx.foxstweaks.client.toolbox;

import dev.watdafawx.foxstweaks.client.kit.KitPreferences;
import static dev.watdafawx.foxstweaks.client.toolbox.ToolboxGui.PANEL_H;
import static dev.watdafawx.foxstweaks.client.toolbox.ToolboxGui.PANEL_W;
import static dev.watdafawx.foxstweaks.client.toolbox.ToolboxGui.PLAYER_H;
import static dev.watdafawx.foxstweaks.client.toolbox.ToolboxGui.PLAYER_W;
import static dev.watdafawx.foxstweaks.client.toolbox.ToolboxGui.inside;
import static dev.watdafawx.foxstweaks.toolbox.LargeToolboxInventory.COMPARTMENTS;
import static dev.watdafawx.foxstweaks.toolbox.LargeToolboxInventory.PAGES;
import static dev.watdafawx.foxstweaks.toolbox.LargeToolboxInventory.PER_PAGE;
import static dev.watdafawx.foxstweaks.toolbox.LargeToolboxInventory.STACKS;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.ClientConfig.SpawnWardThemeMode;
import io.github.watdafawx.foxui.GuiKitTheme;
import dev.watdafawx.foxstweaks.client.kit.KitDisplayMenu;
import dev.watdafawx.foxstweaks.client.kit.KitScaleBinding;
import dev.watdafawx.foxstweaks.client.kit.KitScaled;
import dev.watdafawx.foxstweaks.toolbox.LargeToolboxMenu;
import dev.watdafawx.foxstweaks.toolbox.LargeToolboxNetwork;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The Large Toolbox's screen: Create's toolbox GUI, with the compartments in one of two arrangements.
 *
 * <ul>
 *   <li><b>Circle</b> - Create's own ring of eight, {@link #page} choosing which eight of the sixteen. Scroll, or use the
 *       arrows in the bottom bar, to turn the page.</li>
 *   <li><b>Rows</b> - the same compartments in two rows of eight, all visible at once.</li>
 * </ul>
 * The button at the bottom left switches, and the choice is remembered ({@link ClientConfig#LARGE_TOOLBOX_ROWS}).
 *
 * <p>The menu's compartment slots are never active (see {@link LargeToolboxMenu}), so this screen owns hit-testing and
 * item drawing for them, and sends the clicks through {@link #slotClicked}. Window geometry is Create's (a 30px margin left
 * of the panel for the player inventory's overhang, shifted 11px left), so the two screens line up exactly.
 */
public class LargeToolboxScreen extends AbstractContainerScreen<LargeToolboxMenu> implements KitScaled {
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen("large_toolbox", 320, 260);

    @Override
    public KitScaleBinding scaleBinding() {
        return SCALE;
    }

    /** Slot positions of Create's ring, relative to the window origin (item top-left). */
    private static final int[] RING_X = {79, 112, 145, 151, 145, 112, 79, 73};
    private static final int[] RING_Y = {37, 31, 37, 70, 103, 109, 103, 70};
    private static final int RING_SQUARE = 26;
    private static final int RING_PAD = 5;

    private static final int PANEL_LEFT = 30;
    // Rows view, relative to the panel: square size, spacing and where the first one sits.
    private static final int ROW_SQUARE = 20;
    private static final int ROW_PAD = 2;
    private static final int ROW_X = 6;
    private static final int ROW_Y = 42;
    private static final int ROW_PITCH_X = 21;
    private static final int ROW_PITCH_Y = 25;

    // Buttons, relative to the panel.
    // The bottom bar (y 147 on) is half under the player inventory, so only Create's confirm button lives there; ours sit
    // in free corners of the brown area: toggle top-left, page controls in a column right of the ring.
    private static final int CONFIRM_X = 155;
    private static final int BAR_Y = 147;
    private static final int TOGGLE_X = 8;
    private static final int TOGGLE_Y = 22;
    private static final int PAGE_X = 152;
    private static final int PREV_Y = 44;
    private static final int NEXT_Y = 80;

    private boolean rows = readRows();
    private int page;
    private int hovered = -1;
    private List<Component> buttonTip = List.of();
    private GuiKitTheme theme = KitPreferences.load();
    private KitDisplayMenu display;

    public LargeToolboxScreen(LargeToolboxMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = PANEL_LEFT + PANEL_W;
        imageHeight = PANEL_H + PLAYER_H - 24;
    }

    private GuiKitTheme currentTheme() {
        return theme;
    }

    private void setThemeMode(SpawnWardThemeMode mode) {
        KitPreferences.saveMode(mode);
        theme = KitPreferences.load(mode);
    }

    private static boolean readRows() {
        try {
            return ClientConfig.LARGE_TOOLBOX_ROWS.get();
        } catch (IllegalStateException notLoaded) {
            return false;
        }
    }

    @Override
    protected void init() {
        super.init();
        theme = KitPreferences.load();
        leftPos -= 11;
        display = new KitDisplayMenu(this, this::currentTheme, this::setThemeMode, SCALE);
        addRenderableWidget(display.trigger(panelX() + PANEL_W - 20, topPos + 2, 14));
    }

    private int panelX() {
        return leftPos + PANEL_LEFT;
    }

    /** Where compartment {@code c}'s item is drawn, or null when it is not on screen (other page of the circle). */
    private int[] itemPos(int c) {
        if (rows) {
            int row = c / PER_PAGE;
            int col = c % PER_PAGE;
            return new int[] {panelX() + ROW_X + ROW_PAD + col * ROW_PITCH_X, topPos + ROW_Y + ROW_PAD + row * ROW_PITCH_Y};
        }
        if (c / PER_PAGE != page)
            return null;
        int i = c % PER_PAGE;
        return new int[] {leftPos + RING_X[i], topPos + RING_Y[i]};
    }

    /** Square around the item: {x, y, size}. */
    private int[] squareOf(int c) {
        int[] p = itemPos(c);
        if (p == null)
            return null;
        return rows ? new int[] {p[0] - ROW_PAD, p[1] - ROW_PAD, ROW_SQUARE} : new int[] {p[0] - RING_PAD, p[1] - RING_PAD, RING_SQUARE};
    }

    private int compartmentAt(double mx, double my) {
        for (int c = 0; c < COMPARTMENTS; c++) {
            int[] s = squareOf(c);
            if (s != null && inside(mx, my, s[0], s[1], s[2], s[2]))
                return c;
        }
        return -1;
    }

    private int disposeX() {
        return panelX() + 81;
    }

    private int disposeY() {
        return topPos + (rows ? 103 : 69);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int px = panelX();
        int py = topPos;

        // Upper toolbox panel in the AE2 kit skin
        theme.drawPanel(g, px, py, PANEL_W, PANEL_H);
        g.drawString(font, title, px + 8, py + 6, theme.text, false);
        theme.drawDivider(g, px + 6, py + 17, PANEL_W - 12);

        // Recessed compartment arena
        theme.drawInsetFrame(g, px + 5, py + 21, PANEL_W - 10, 122, theme.wellBg);

        // Lower player inventory panel in the AE2 kit skin with vanilla-style slot squares
        int invY = topPos + imageHeight - PLAYER_H;
        theme.drawPanel(g, leftPos, invY, PLAYER_W, PLAYER_H);
        g.drawString(font, playerInventoryTitle, leftPos + 8, invY + 6, theme.text, false);
        for (Slot slot : menu.slots) {
            if (slot.isActive()) {
                ToolboxGui.slotSquare(g, leftPos + slot.x - 1, topPos + slot.y - 1, 18);
            }
        }

        // Compartment slot squares (vanilla style in both rows and circle views)
        for (int c = 0; c < COMPARTMENTS; c++) {
            int[] s = squareOf(c);
            if (s != null)
                ToolboxGui.slotSquare(g, s[0], s[1], s[2]);
        }

        buttons(g, mouseX, mouseY);
        compartments(g, mouseX, mouseY);
        renderToolbox(g, px + PANEL_W + 50, py + PANEL_H + 12, partialTick);
    }

    /** The little 3D toolbox beside the panel, its lid and drawers following the real box's: Create's own placement. The lid
     * opens to 105 degrees here (135 on the block in the world), as in Create's screen. */
    private void renderToolbox(GuiGraphics g, int x, int y, float partialTick) {
        var pose = g.pose();
        var models = minecraft.getModelManager();
        var state = menu.box.getBlockState();
        var color = state.getBlock() instanceof dev.watdafawx.foxstweaks.toolbox.LargeToolboxBlock b ? b.color() : dev.watdafawx.foxstweaks.toolbox.LargeToolbox.DEFAULT_COLOR;
        pose.pushPose();
        pose.translate(x, y, 100);
        pose.scale(50, -50, 50);
        // Y is flipped above (GUI y points down), so a positive tilt shows the top face.
        pose.mulPose(Axis.XP.rotationDegrees(22));
        pose.mulPose(Axis.YP.rotationDegrees(-202));
        pose.translate(-.5, -.5, -.5);

        Lighting.setupFor3DItems();
        var buffers = g.bufferSource();
        var consumer = buffers.getBuffer(RenderType.cutoutMipped());
        var modelRenderer = minecraft.getBlockRenderer().getModelRenderer();
        int light = LightTexture.FULL_BRIGHT;
        int overlay = OverlayTexture.NO_OVERLAY;

        // The lid and drawers are the same models whatever the box's facing; the body must be too. A placed box's blockstate
        // turns the body to its facing, which left the lid and drawers pointing the wrong way against it.
        var body = minecraft.getBlockRenderer().getBlockModel(state.setValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING, net.minecraft.core.Direction.SOUTH));
        modelRenderer.renderModel(pose.last(), consumer, state, body, 1f, 1f, 1f, light, overlay);

        pose.pushPose();
        pose.translate(0, 6 / 16f, 12 / 16f);
        pose.mulPose(Axis.XP.rotationDegrees(105 * menu.box.lid(partialTick)));
        pose.translate(0, -6 / 16f, -12 / 16f);
        modelRenderer.renderModel(pose.last(), consumer, state, models.getModel(LargeToolboxRenderer.lid(color)), 1f, 1f, 1f, light, overlay);
        pose.popPose();

        float drawers = menu.box.drawers(partialTick);
        for (int offset = 0; offset <= 1; offset++) {
            pose.pushPose();
            pose.translate(0, offset / 8f, -drawers * .175f * (2 - offset));
            modelRenderer.renderModel(pose.last(), consumer, state, models.getModel(LargeToolboxRenderer.drawer(color)), 1f, 1f, 1f, light, overlay);
            pose.popPose();
        }
        g.flush();
        Lighting.setupForFlatItems();
        pose.popPose();
    }

    private void drawKitIconBtn(GuiGraphics g, int x, int y, boolean hovered, int[] icon) {
        theme.drawButtonBg(g, x, y, 18, 18, true, hovered);
        int bg = hovered ? theme.btnHoverBg : theme.btnBg;
        boolean lightSurface = GuiKitTheme.relativeLuminance(bg) >= 0.25;
        int yOff = theme.buttonTextYOffset(true, hovered);
        if (lightSurface)
            RenderSystem.setShaderColor(0.12F, 0.14F, 0.22F, 1.0F);
        g.blit(ToolboxGui.ICONS, x + 1, y + 1 + yOff, icon[0] * 16, icon[1] * 16, 16, 16);
        if (lightSurface)
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private void drawKitTextBtn(GuiGraphics g, int x, int y, boolean hovered, String text) {
        theme.drawButtonBg(g, x, y, 18, 18, true, hovered);
        int col = hovered ? theme.btnHoverText : theme.btnText;
        g.drawString(font, text, x + (18 - font.width(text)) / 2, theme.buttonTextY(y, 18, true, hovered), col, false);
    }

    private void buttons(GuiGraphics g, int mx, int my) {
        int px = panelX();
        var tip = new ArrayList<Component>();

        int ty = topPos + BAR_Y;
        int toggleY = topPos + TOGGLE_Y;
        boolean overToggle = inside(mx, my, px + TOGGLE_X, toggleY, 18, 18);
        drawKitIconBtn(g, px + TOGGLE_X, toggleY, overToggle, rows ? ToolboxGui.ICON_TARGET : ToolboxGui.ICON_GRID);
        if (overToggle)
            tip.add(Component.translatable(rows ? "foxstweaks.toolbox.view_circle" : "foxstweaks.toolbox.view_rows"));

        boolean overConfirm = inside(mx, my, px + CONFIRM_X, ty, 18, 18);
        drawKitIconBtn(g, px + CONFIRM_X, ty, overConfirm, ToolboxGui.ICON_CONFIRM);

        boolean overDispose = inside(mx, my, disposeX(), disposeY(), 18, 18);
        drawKitIconBtn(g, disposeX(), disposeY(), overDispose, ToolboxGui.ICON_TOOLBOX);
        if (overDispose)
            tip.add(Component.translatable("create.toolbox.depositBox"));

        if (!rows) {
            boolean overPrev = inside(mx, my, px + PAGE_X, topPos + PREV_Y, 18, 18);
            boolean overNext = inside(mx, my, px + PAGE_X, topPos + NEXT_Y, 18, 18);
            drawKitTextBtn(g, px + PAGE_X, topPos + PREV_Y, overPrev, "^");
            drawKitTextBtn(g, px + PAGE_X, topPos + NEXT_Y, overNext, "v");
            String pg = (page + 1) + "/" + PAGES;
            int pgCol = GuiKitTheme.ensureContrast(theme.accentGold, theme.wellBg, 4.8);
            g.drawString(font, pg, px + PAGE_X + 9 - font.width(pg) / 2, topPos + PREV_Y + 22, pgCol, false);
            if (overPrev || overNext)
                tip.add(Component.translatable("foxstweaks.toolbox.page_hint"));
        }
        buttonTip = tip;
    }

    private void compartments(GuiGraphics g, int mx, int my) {
        hovered = -1;
        var pose = g.pose();
        for (int c = 0; c < COMPARTMENTS; c++) {
            int[] p = itemPos(c);
            if (p == null)
                continue;
            Slot slot = menu.compartmentSlot(c);
            ItemStack stack = slot.getItem();
            if (stack.isEmpty())
                stack = menu.filter(c);

            if (!stack.isEmpty()) {
                pose.pushPose();
                pose.translate(0, 0, 100);
                RenderSystem.enableDepthTest();
                g.renderItem(minecraft.player, stack, p[0], p[1], 0);
                g.renderItemDecorations(font, stack, p[0], p[1], String.valueOf(menu.totalCount(c)));
                pose.popPose();
            }

            if (inside(mx, my, squareOf(c)[0], squareOf(c)[1], squareOf(c)[2], squareOf(c)[2])) {
                hovered = c;
                RenderSystem.disableDepthTest();
                RenderSystem.colorMask(true, true, true, false);
                g.fillGradient(p[0], p[1], p[0] + 16, p[1] + 16, 0x80FFFFFF, 0x80FFFFFF);
                RenderSystem.colorMask(true, true, true, true);
                RenderSystem.enableDepthTest();
            }
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        // Both labels are drawn in renderBg, under the panels' own overlap, not here.
    }

    @Override
    protected void renderTooltip(GuiGraphics g, int mouseX, int mouseY) {
        if (!buttonTip.isEmpty()) {
            g.renderComponentTooltip(font, buttonTip, mouseX, mouseY);
            return;
        }
        if (hovered >= 0 && menu.getCarried().isEmpty()) {
            Slot slot = menu.compartmentSlot(hovered);
            if (slot.hasItem()) {
                hoveredSlot = slot;
            } else if (!menu.filter(hovered).isEmpty()) {
                ItemStack filter = menu.filter(hovered);
                var lines = new ArrayList<>(getTooltipFromContainerItem(filter));
                lines.add(Component.translatable("foxstweaks.toolbox.empty_compartment").withStyle(net.minecraft.ChatFormatting.GRAY));
                g.renderComponentTooltip(font, lines, mouseX, mouseY);
                return;
            }
        }
        super.renderTooltip(g, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int px = panelX();
        int ty = topPos + BAR_Y;

        if (button == 0) {
            if (inside(mx, my, px + TOGGLE_X, topPos + TOGGLE_Y, 18, 18)) {
                click();
                rows = !rows;
                try {
                    ClientConfig.LARGE_TOOLBOX_ROWS.set(rows);
                    ClientConfig.LARGE_TOOLBOX_ROWS.save();
                } catch (IllegalStateException notLoaded) {
                    // Not persisted; the choice still holds for this screen.
                }
                return true;
            }
            if (inside(mx, my, px + CONFIRM_X, ty, 18, 18)) {
                click();
                onClose();
                return true;
            }
            if (inside(mx, my, disposeX(), disposeY(), 18, 18)) {
                click();
                PacketDistributor.sendToServer(new LargeToolboxNetwork.Dispose(menu.box.getBlockPos()));
                return true;
            }
            if (!rows && inside(mx, my, px + PAGE_X, topPos + PREV_Y, 18, 18)) {
                click();
                turnPage(-1);
                return true;
            }
            if (!rows && inside(mx, my, px + PAGE_X, topPos + NEXT_Y, 18, 18)) {
                click();
                turnPage(1);
                return true;
            }
        }

        if (button == 0 || button == 1) {
            int c = compartmentAt(mx, my);
            if (c >= 0) {
                slotClicked(menu.compartmentSlot(c), c * STACKS, button, hasShiftDown() ? ClickType.QUICK_MOVE : ClickType.PICKUP);
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (!rows && scrollY != 0) {
            turnPage(scrollY < 0 ? 1 : -1);
            return true;
        }
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }

    private void turnPage(int delta) {
        page = Math.floorMod(page + delta, PAGES);
    }

    private void click() {
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }
}
