package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.hologram.HologramSkyMask;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayDeque;
import java.util.BitSet;
import java.util.Deque;
import java.util.function.Consumer;

public final class HologramSkyMaskScreen extends Screen {
    private static final int SIZE = HologramSkyMask.SIZE;
    private final Screen parent;
    private final Consumer<String> apply;
    private final float aspect;
    private final Deque<BitSet> undo = new ArrayDeque<>();
    private BitSet pixels;
    private int x, y, w, h;
    private int radius = 2;
    private int stroke = -1;
    private int lastX, lastY;

    public HologramSkyMaskScreen(Screen parent, String mask, float aspect, Consumer<String> apply) {
        super(Component.literal("Skybox mask"));
        this.parent = parent;
        this.apply = apply;
        this.aspect = aspect;
        this.pixels = HologramSkyMask.decode(mask);
        if (this.pixels == null)
            this.pixels = new BitSet(SIZE * SIZE);
    }

    @Override
    protected void init() {
        int maxWidth = Math.min(width - 20, 288);
        int maxHeight = Math.max(24, height - 92);
        w = Math.clamp(Math.round(Math.min(maxWidth, maxHeight * aspect)), 20, maxWidth);
        h = Math.clamp(Math.round(w / aspect), 20, maxHeight);
        x = (width - w) / 2;
        y = 39 + (maxHeight - h) / 2;
        int controls = height - 47;
        addRenderableWidget(Button.builder(Component.literal("Undo"), b -> undo())
                .bounds(width / 2 - 117, controls, 54, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Clear"), b -> {
            remember();
            pixels.clear();
        }).bounds(width / 2 - 59, controls, 54, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Brush " + radius), b -> {
            radius = radius % 8 + 1;
            b.setMessage(Component.literal("Brush " + radius));
        }).bounds(width / 2 + 1, controls, 58, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Fill"), b -> {
            remember();
            pixels.set(0, SIZE * SIZE);
        }).bounds(width / 2 + 63, controls, 54, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose())
                .bounds(width / 2 - 67, height - 23, 64, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Apply"), b -> {
            apply.accept(HologramSkyMask.encode(pixels));
            onClose();
        }).bounds(width / 2 + 3, height - 23, 64, 20).build());
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float tick) {
        super.render(g, mx, my, tick);
        g.drawCenteredString(font, title, width / 2, 10, 0xFFFFFFFF);
        g.drawCenteredString(font, "Left drag paints · Right drag erases", width / 2, 24, 0xFFBACBDC);
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xFF607487);
        for (int row = 0; row < SIZE; row++) {
            for (int col = 0; col < SIZE; col++) {
                int color = pixels.get(row * SIZE + col) ? 0xFF7BC7FF
                        : ((row / 4 + col / 4) & 1) == 0 ? 0xFF202A38 : 0xFF293648;
                g.fill(x + col * w / SIZE, y + row * h / SIZE, x + (col + 1) * w / SIZE, y + (row + 1) * h / SIZE, color);
            }
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if ((button == 0 || button == 1) && mx >= x && my >= y && mx < x + w && my < y + h) {
            remember();
            stroke = button;
            lastX = (int) ((mx - x) * SIZE / w);
            lastY = (int) ((my - y) * SIZE / h);
            dab(lastX, lastY);
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (stroke != button)
            return super.mouseDragged(mx, my, button, dx, dy);
        int col = Math.clamp((int) ((mx - x) * SIZE / w), 0, SIZE - 1);
        int row = Math.clamp((int) ((my - y) * SIZE / h), 0, SIZE - 1);
        int steps = Math.max(1, Math.max(Math.abs(col - lastX), Math.abs(row - lastY)));
        for (int i = 1; i <= steps; i++)
            dab(lastX + (col - lastX) * i / steps, lastY + (row - lastY) * i / steps);
        lastX = col;
        lastY = row;
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (stroke == button) {
            stroke = -1;
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    private void dab(int x, int y) {
        for (int row = Math.max(0, y - radius); row <= Math.min(SIZE - 1, y + radius); row++) {
            for (int col = Math.max(0, x - radius); col <= Math.min(SIZE - 1, x + radius); col++) {
                if ((col - x) * (col - x) + (row - y) * (row - y) <= radius * radius)
                    pixels.set(row * SIZE + col, stroke == 0);
            }
        }
    }

    private void remember() {
        undo.addLast((BitSet) pixels.clone());
        if (undo.size() > 24)
            undo.removeFirst();
    }

    private void undo() {
        if (!undo.isEmpty())
            pixels = undo.removeLast();
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(parent);
    }
}
