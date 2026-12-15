package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.perf.PerfOverlayRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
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
public class PerfOverlayScreen extends Screen {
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

    private Button placementBtn;
    private Button scaleBtn;

    public PerfOverlayScreen(Screen parent) {
        super(Component.translatable("screen.foxstweaks.perf_placement.title"));
        this.parent = parent;
        this.placement = Config.perfOverlayPlacement();
        this.offsetX = Config.perfOverlayOffsetX();
        this.offsetY = Config.perfOverlayOffsetY();
        this.guiScale = Config.perfOverlayGuiScale();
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
        snapBlockToConfig();

        int left = width / 2 - 153;
        int row1Y = height - 54;
        int row2Y = height - 30;

        placementBtn = addRenderableWidget(Button.builder(placementLabel(), b -> {
            int index = PLACEMENTS.indexOf(placement);
            placement = PLACEMENTS.get((index + 1) % PLACEMENTS.size());
            offsetX = 0;
            offsetY = 0;
            snapBlockToConfig();
            placementBtn.setMessage(placementLabel());
        }).bounds(left, row1Y, 166, 20).build());

        addRenderableWidget(Button.builder(Component.literal("-"), b -> stepScale(-1))
                .bounds(left + 170, row1Y, 20, 20).build());

        scaleBtn = addRenderableWidget(Button.builder(scaleLabel(), b -> {
            guiScale = (guiScale + 1) % 5; // 0 (Game) -> 1 -> 2 -> 3 -> 4 -> 0
            onScaleChanged();
        }).bounds(left + 192, row1Y, 92, 20).build());

        addRenderableWidget(Button.builder(Component.literal("+"), b -> stepScale(1))
                .bounds(left + 286, row1Y, 20, 20).build());

        addRenderableWidget(Button.builder(Component.translatable("screen.foxstweaks.perf_placement.reset"), b -> {
            offsetX = 0;
            offsetY = 0;
            guiScale = 0;
            onScaleChanged();
            snapBlockToConfig();
        }).bounds(left, row2Y, 98, 20).build());

        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(left + 104, row2Y, 202, 20).build());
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
        int highlight = dragging ? 0xFFF59E0B : overBlock ? 0x88FFFFFF : 0;

        PerfOverlayRenderer.drawGlassShell(gg, blockX, blockY, w, h);
        if (highlight != 0) {
            gg.renderOutline(blockX, blockY, w, h, highlight);
        }

        if (PerfOverlayRenderer.isHorizontalPlacement(placement) || "flank".equals(placement)) {
            int midX = blockX + w / 2;
            gg.fill(midX, blockY + 8, midX + 1, blockY + h - 8, 0x22FFFFFF);
            gg.drawCenteredString(font, Component.translatable("screen.foxstweaks.perf_placement.server"),
                    blockX + w / 4, blockY + h / 2 - 4, 0xFFF59E0B);
            gg.drawCenteredString(font, Component.translatable("screen.foxstweaks.perf_placement.client"),
                    blockX + (w * 3) / 4, blockY + h / 2 - 4, 0xFF38BDF8);
        } else {
            int midY = blockY + h / 2;
            gg.fill(blockX + 8, midY, blockX + w - 8, midY + 1, 0x22FFFFFF);
            gg.drawCenteredString(font, Component.translatable("screen.foxstweaks.perf_placement.server"),
                    blockX + w / 2, blockY + h / 4 - 4, 0xFFF59E0B);
            gg.drawCenteredString(font, Component.translatable("screen.foxstweaks.perf_placement.client"),
                    blockX + w / 2, blockY + (h * 3) / 4 - 4, 0xFF38BDF8);
        }

        gg.drawCenteredString(font, Component.translatable("screen.foxstweaks.perf_placement.hint"),
                width / 2, 12, 0xFFBFC8D6);
        gg.drawCenteredString(font, Component.translatable("screen.foxstweaks.perf_placement.scale_hint"),
                width / 2, 24, 0xFF7C889B);

        if ("flank".equals(placement)) {
            gg.drawCenteredString(font, Component.translatable("screen.foxstweaks.perf_placement.flank_note"),
                    width / 2, height - 70, 0xFFF59E0B);
        }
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
