package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.client.kit.KitPreferences;
import dev.watdafawx.foxstweaks.ClientConfig.SpawnWardThemeMode;
import dev.watdafawx.foxstweaks.Config;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import dev.watdafawx.foxstweaks.client.kit.KitDisplayMenu;
import dev.watdafawx.foxstweaks.client.kit.KitScaleBinding;
import dev.watdafawx.foxstweaks.client.kit.KitScaled;
import dev.watdafawx.foxstweaks.perf.PerfOverlayRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * Drag-to-place and scale screen for the Tab performance overlay, opened by the
 * "Move Performance Overlay" key.
 *
 * <p>Shows an Obsidian Glass stand-in matching the live overlay's shape and independent GUI scale:
 * drag it anywhere and releasing snaps to the nearest edge/corner preset plus pixel offset.
 * Quick scale controls ({@code -} / {@code Scale} / {@code +} or mouse wheel) adjust
 * {@link Config#PERF_OVERLAY_GUI_SCALE} independently of the game's GUI scale (0 = linked to game).
 */
public class PerfOverlayScreen extends Screen implements KitScaled {
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen("perf_overlay", 360, 200);

    @Override
    public KitScaleBinding scaleBinding() {
        return SCALE;
    }

    private static final List<String> PLACEMENTS = List.of(
            "bottomCenter", "flank", "topLeft", "topCenter", "topRight", "bottomLeft", "bottomRight");

    private final Screen parent;
    private String placement;
    private int offsetX;
    private int offsetY;
    private int guiScale;

    private int blockX;
    private int blockY;
    private boolean dragging;
    private int dragGrabX;
    private int dragGrabY;

    private GuiKitTheme theme = KitPreferences.load();
    private KitButton placementBtn;
    private KitButton scaleBtn;
    private KitDisplayMenu display;
    private int barLeft, barTop, barW, barH;

    public PerfOverlayScreen(Screen parent) {
        super(Component.translatable("screen.foxstweaks.perf_placement.title"));
        this.parent = parent;
        this.placement = Config.perfOverlayPlacement();
        this.offsetX = Config.perfOverlayOffsetX();
        this.offsetY = Config.perfOverlayOffsetY();
        this.guiScale = Config.perfOverlayGuiScale();
    }

    private GuiKitTheme currentTheme() {
        return theme;
    }

    private void setThemeMode(SpawnWardThemeMode mode) {
        KitPreferences.saveMode(mode);
        theme = KitPreferences.load(mode);
    }

    private float scaleFactor() {
        Minecraft mc = this.minecraft != null ? this.minecraft : Minecraft.getInstance();
        return PerfOverlayRenderer.scaleFactor(mc, guiScale);
    }

    private int blockW() {
        return Math.max(40, Math.round(PerfOverlayRenderer.previewWidth(placement) * scaleFactor()));
    }

    private int blockH() {
        return Math.max(30, Math.round(PerfOverlayRenderer.previewHeight(placement) * scaleFactor()));
    }

    /** Public so automated checks can grab the stand-in reliably regardless of default placement. */
    public int previewCenterX() {
        return blockX + blockW() / 2;
    }

    public int previewCenterY() {
        return blockY + blockH() / 2;
    }

    @Override
    protected void init() {
        theme = KitPreferences.load();
        snapBlockToConfig();

        int left = width / 2 - 153;
        int row1Y = height - 54;
        int row2Y = height - 30;
        barLeft = left - 8;
        barTop = row1Y - 6;
        barW = 306 + 16;
        barH = 54;

        placementBtn = addRenderableWidget(new KitButton(this::currentTheme, left, row1Y, 166, 20, placementLabel(), b -> {
            int index = PLACEMENTS.indexOf(placement);
            placement = PLACEMENTS.get((index + 1) % PLACEMENTS.size());
            offsetX = 0;
            offsetY = 0;
            snapBlockToConfig();
            placementBtn.setMessage(placementLabel());
        }));

        addRenderableWidget(new KitButton(this::currentTheme, left + 170, row1Y, 20, 20, Component.literal("-"), b -> stepScale(-1)));

        scaleBtn = addRenderableWidget(new KitButton(this::currentTheme, left + 192, row1Y, 92, 20, scaleLabel(), b -> {
            guiScale = (guiScale + 1) % 5; // 0 (Game) -> 1 -> 2 -> 3 -> 4 -> 0
            onScaleChanged();
        }));

        addRenderableWidget(new KitButton(this::currentTheme, left + 286, row1Y, 20, 20, Component.literal("+"), b -> stepScale(1)));

        addRenderableWidget(new KitButton(this::currentTheme, left, row2Y, 96, 20,
                Component.translatable("screen.foxstweaks.perf_placement.reset"), b -> {
            offsetX = 0;
            offsetY = 0;
            guiScale = 0;
            onScaleChanged();
            snapBlockToConfig();
        }));

        addRenderableWidget(new KitButton(this::currentTheme, left + 100, row2Y, 182, 20,
                Component.translatable("gui.done"), b -> onClose()).setPrimary(true));

        display = new KitDisplayMenu(this, this::currentTheme, this::setThemeMode, SCALE);
        addRenderableWidget(display.trigger(left + 286, row2Y, 20));
    }

    private void stepScale(int delta) {
        guiScale = Math.max(0, Math.min(4, guiScale + delta));
        onScaleChanged();
    }

    private void onScaleChanged() {
        if (scaleBtn != null)
            scaleBtn.setMessage(scaleLabel());
        snapBlockToConfig();
    }

    /** Where the block sits for the current placement, scale, and offsets (in real GUI pixels). */
    private void snapBlockToConfig() {
        int bw = blockW();
        int bh = blockH();
        int maxY = Math.max(4, height - bh - 62);
        if ("flank".equals(placement)) {
            blockX = Math.max(4, (width - bw) / 2);
            blockY = Math.max(4, Math.min(height / 2 - bh / 2, maxY));
            return;
        }
        int bottomMargin = PerfOverlayRenderer.isHorizontalPlacement(placement)
                ? (minecraft != null && minecraft.gameMode != null && minecraft.gameMode.canHurtPlayer() ? 66 : 62)
                : 62;
        int ax = PerfOverlayRenderer.anchorX(placement, width, bw);
        int ay = PerfOverlayRenderer.anchorY(placement, height, bh, bottomMargin);
        blockX = Math.max(4, Math.min(ax + offsetX, Math.max(4, width - bw - 4)));
        blockY = Math.max(4, Math.min(ay + offsetY, maxY));
    }

    private Component placementLabel() {
        return Component.translatable("screen.foxstweaks.perf_placement.placement",
                Component.translatable("screen.foxstweaks.perf_placement." + placement));
    }

    private Component scaleLabel() {
        if (guiScale <= 0) {
            int cur = (int) Math.round(Minecraft.getInstance().getWindow().getGuiScale());
            return Component.translatable("screen.foxstweaks.perf_placement.scale_game", cur);
        }
        return Component.translatable("screen.foxstweaks.perf_placement.scale_fixed", guiScale);
    }

    @Override
    public void renderBackground(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(gg, mouseX, mouseY, partialTick);

        int w = blockW();
        int h = blockH();
        boolean overBlock = isOverBlock(mouseX, mouseY);
        int highlight = dragging ? 0xFFF59E0B : overBlock ? theme.focusRing : 0;

        PerfOverlayRenderer.drawGlassShell(gg, blockX, blockY, w, h);
        if (highlight != 0) {
            gg.renderOutline(blockX, blockY, w, h, highlight);
        }

        Component srv = Component.translatable("screen.foxstweaks.perf_placement.server");
        Component cli = Component.translatable("screen.foxstweaks.perf_placement.client");
        if (PerfOverlayRenderer.isHorizontalPlacement(placement) || "flank".equals(placement)) {
            int midX = blockX + w / 2;
            gg.fill(midX, blockY + 8, midX + 1, blockY + h - 8, 0x22FFFFFF);
            gg.drawString(font, srv, blockX + w / 4 - font.width(srv) / 2, blockY + h / 2 - 4, 0xFFF59E0B, false);
            gg.drawString(font, cli, blockX + (w * 3) / 4 - font.width(cli) / 2, blockY + h / 2 - 4, 0xFF38BDF8, false);
        } else {
            int midY = blockY + h / 2;
            gg.fill(blockX + 8, midY, blockX + w - 8, midY + 1, 0x22FFFFFF);
            gg.drawString(font, srv, blockX + w / 2 - font.width(srv) / 2, blockY + h / 4 - 4, 0xFFF59E0B, false);
            gg.drawString(font, cli, blockX + w / 2 - font.width(cli) / 2, blockY + (h * 3) / 4 - 4, 0xFF38BDF8, false);
        }

        // Top hint banner in a compact AE2 overlay box so text stays high-contrast over any world backdrop.
        Component hint1 = Component.translatable("screen.foxstweaks.perf_placement.hint");
        Component hint2 = Component.translatable("screen.foxstweaks.perf_placement.scale_hint");
        int hw = Math.min(width - 16, Math.max(font.width(hint1), font.width(hint2)) + 20);
        int hx = (width - hw) / 2;
        theme.drawOverlayBox(gg, hx, 6, hw, 28);
        gg.drawString(font, hint1, width / 2 - font.width(hint1) / 2, 11, theme.overlayText, false);
        gg.drawString(font, hint2, width / 2 - font.width(hint2) / 2, 22, theme.overlayMuted, false);

        if ("flank".equals(placement)) {
            Component note = Component.translatable("screen.foxstweaks.perf_placement.flank_note");
            int nw = Math.min(width - 16, font.width(note) + 16);
            theme.drawOverlayBox(gg, (width - nw) / 2, barTop - 18, nw, 14);
            gg.drawString(font, note, width / 2 - font.width(note) / 2, barTop - 15, theme.overlayAccent, false);
        }

        // Bottom control bar framed with the AE2 kit panel.
        theme.drawPanel(gg, barLeft, barTop, barW, barH);
    }

    private boolean isOverBlock(double mouseX, double mouseY) {
        return mouseX >= blockX && mouseX <= blockX + blockW()
                && mouseY >= blockY && mouseY <= blockY + blockH();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && isOverBlock(mouseX, mouseY)) {
            dragging = true;
            dragGrabX = (int) mouseX - blockX;
            dragGrabY = (int) mouseY - blockY;
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (dragging) {
            int maxY = Math.max(4, height - blockH() - 62);
            blockX = (int) Math.max(4, Math.min(mouseX - dragGrabX, Math.max(4, width - blockW() - 4)));
            blockY = (int) Math.max(4, Math.min(mouseY - dragGrabY, maxY));
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (dragging) {
            dragging = false;
            commitFromBlock((int) mouseX);
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY > 0) {
            stepScale(1);
            return true;
        } else if (scrollY < 0) {
            stepScale(-1);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        int step = Screen.hasShiftDown() ? 1 : 5;
        int dx = 0;
        int dy = 0;
        if (keyCode == GLFW.GLFW_KEY_LEFT) dx = -step;
        if (keyCode == GLFW.GLFW_KEY_RIGHT) dx = step;
        if (keyCode == GLFW.GLFW_KEY_UP) dy = -step;
        if (keyCode == GLFW.GLFW_KEY_DOWN) dy = step;

        if (dx != 0 || dy != 0) {
            int maxY = Math.max(4, height - blockH() - 62);
            blockX = Math.max(4, Math.min(blockX + dx, Math.max(4, width - blockW() - 4)));
            blockY = Math.max(4, Math.min(blockY + dy, maxY));
            commitFromBlock();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /** Turns the block's position into the nearest preset plus the leftover as a pixel offset. */
    private void commitFromBlock() {
        commitFromBlock(-1);
    }

    private void commitFromBlock(int releaseMouseX) {
        int bw = blockW();
        int bh = blockH();
        int centreX = blockX + bw / 2;
        int centreY = blockY + bh / 2;

        String vertical = centreY < height / 2 ? "top" : "bottom";
        String horizontal;
        // Edge snap + cursor hint: a wide horizontal dock can be dragged to the left/right edge
        // without its geometric centre crossing width/3.
        int refX = releaseMouseX >= 0 ? releaseMouseX : centreX;
        if (blockX <= 12 || refX < width / 3)
            horizontal = "Left";
        else if (blockX + bw >= width - 12 || refX > width * 2 / 3)
            horizontal = "Right";
        else
            horizontal = "Center";

        placement = vertical + horizontal;
        int newW = blockW();
        int newH = blockH();
        int bottomMargin = PerfOverlayRenderer.isHorizontalPlacement(placement)
                ? (minecraft != null && minecraft.gameMode != null && minecraft.gameMode.canHurtPlayer() ? 66 : 62)
                : 62;
        // When snapping from a wide dock to a narrower corner card, align the corner card to the edge.
        if (newW != bw) {
            blockX = Math.max(4, Math.min(
                    horizontal.equals("Left") ? 6 : horizontal.equals("Right") ? width - newW - 6 : centreX - newW / 2,
                    Math.max(4, width - newW - 4)));
        }
        offsetX = blockX - PerfOverlayRenderer.anchorX(placement, width, newW);
        offsetY = blockY - PerfOverlayRenderer.anchorY(placement, height, newH, bottomMargin);
        if (placementBtn != null)
            placementBtn.setMessage(placementLabel());
    }

    @Override
    public void onClose() {
        Config.setPerfOverlayPosition(placement, offsetX, offsetY);
        Config.setPerfOverlayGuiScale(guiScale);
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
