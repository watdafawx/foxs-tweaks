package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitIconButton;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import dev.watdafawx.foxstweaks.hologram.HologramSkyMask;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayDeque;
import java.util.BitSet;
import java.util.Deque;
import java.util.function.Consumer;

public final class HologramSkyMaskScreen extends Screen implements KitScaled {
    @Override
    public KitScaleBinding scaleBinding() {
        return HologramEditorScale.editorBinding();
    }

    private static final int SIZE = HologramSkyMask.SIZE;
    private final Screen parent;
    private final Consumer<String> apply;
    private final float aspect;
    private final Deque<BitSet> undo = new ArrayDeque<>();
    private GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    private KitIconButton themeBtn;
    private KitDisplayMenu display;
    private BitSet pixels;
    private int px0, py0, pw, ph;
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
        this.theme = FoxKit.PREFS.loadTheme();
        int maxWidth = Math.min(width - 44, 288);
        int maxHeight = Math.max(24, height - 116);
        w = Math.clamp(Math.round(Math.min(maxWidth, maxHeight * aspect)), 20, maxWidth);
        h = Math.clamp(Math.round(w / aspect), 20, maxHeight);

        pw = Math.min(width - 12, Math.max(256, w + 24));
        ph = Math.min(height - 12, h + 104);
        px0 = (width - pw) / 2;
        py0 = (height - ph) / 2;

        x = px0 + (pw - w) / 2;
        y = py0 + 38 + Math.max(0, (ph - 104 - h) / 2);

        this.display = new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, () -> this.theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode); this.theme = FoxKit.PREFS.loadTheme();
        }, HologramEditorScale.editorBinding());
        this.themeBtn = addRenderableWidget(this.display.trigger(px0 + pw - 8 - 16, py0 + 6, 16));

        int controls = py0 + ph - 52;
        int bottom = py0 + ph - 28;
        int cx = px0 + pw / 2;
        addRenderableWidget(new KitButton(() -> this.theme, cx - 117, controls, 54, 20, Component.literal("Undo"), b -> undo()));
        addRenderableWidget(new KitButton(() -> this.theme, cx - 59, controls, 54, 20, Component.literal("Clear"), b -> {
            remember();
            pixels.clear();
        }));
        addRenderableWidget(new KitButton(() -> this.theme, cx + 1, controls, 58, 20, Component.literal("Brush " + radius), b -> {
            radius = radius % 8 + 1;
            b.setMessage(Component.literal("Brush " + radius));
        }));
        addRenderableWidget(new KitButton(() -> this.theme, cx + 63, controls, 54, 20, Component.literal("Fill"), b -> {
            remember();
            pixels.set(0, SIZE * SIZE);
        }));
        addRenderableWidget(new KitButton(() -> this.theme, cx - 67, bottom, 64, 20, Component.literal("Cancel"), b -> onClose()));
        addRenderableWidget(new KitButton(() -> this.theme, cx + 3, bottom, 64, 20, Component.literal("Apply"), b -> {
            apply.accept(HologramSkyMask.encode(pixels));
            onClose();
        }));
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float tick) {
        g.fill(0, 0, this.width, this.height, 0x80000000);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float tick) {
        renderBackground(g, mx, my, tick);
        GuiKitTheme t = this.theme;
        t.drawPanel(g, px0, py0, pw, ph);
        g.drawString(font, title, px0 + 10, py0 + 10, t.text, false);
        HologramUi.drawCentered(g, font, "Left drag paints · Right drag erases", px0 + pw / 2, py0 + 26, t.muted);
        t.drawDivider(g, px0 + 8, py0 + 22, pw - 16);
        t.drawInsetFrame(g, x, y, w, h, 0xFF202A38);
        for (int row = 0; row < SIZE; row++) {
            for (int col = 0; col < SIZE; col++) {
                int color = pixels.get(row * SIZE + col) ? 0xFF7BC7FF
                        : ((row / 4 + col / 4) & 1) == 0 ? 0xFF202A38 : 0xFF293648;
                g.fill(x + col * w / SIZE, y + row * h / SIZE, x + (col + 1) * w / SIZE, y + (row + 1) * h / SIZE, color);
            }
        }
        super.render(g, mx, my, tick);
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
