package dev.watdafawx.foxstweaks.client;

import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

import org.lwjgl.glfw.GLFW;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.magnet.Degausser;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import io.github.watdafawx.foxui.KitToggleButton;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The Degausser's screen: live top and side views of the field on the left (drag an edge to resize it, the middle to
 * move it; dropped items show as dots, red when shielded), per-axis size and offset, shape and switches on the right.
 * Changes apply at once.
 */
public class DegausserScreen extends Screen implements KitScaled {
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen(FoxKit.PREFS, "degausser", 396, 264);
    private static final int W = 380, H = 250, VIEW_W = 156;
    private static final int FIELD = 0xFF33E6FF, FIELD_OFF = 0xFF7A8290;
    private static final int[] AXIS = {0xFFFF6B6B, 0xFF6DFF8A, 0xFF6BA8FF};

    private final int maxRange;
    private final boolean canEdit;
    private Degausser settings;
    private GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    private int left, top;
    private final View[] views = {new View(2), new View(1)};
    private final Stepper[] sizes = new Stepper[3], offsets = new Stepper[3];
    private View dragged;

    public DegausserScreen(MagnetNetwork.DegausserState state) {
        super(Component.translatable("block.foxstweaks.degausser"));
        settings = state.degausser();
        canEdit = state.canEdit();
        maxRange = state.maxRange();
    }

    public Degausser settings() {
        return settings;
    }

    /** For client/dev/MagnetCheck: a click, a bigger step, a typed value past the limit and a negative offset. */
    public void devSteppers() {
        sizes[0].nudge(1);
        sizes[1].nudge(6);
        sizes[2].typed = "999";
        sizes[2].commit();
        offsets[1].nudge(-2);
    }

    private GuiKitTheme theme() {
        return theme;
    }

    private static String text(String key) {
        return "foxstweaks.degausser." + key;
    }

    @Override
    protected void init() {
        theme = FoxKit.PREFS.loadTheme();
        left = (width - W) / 2;
        top = (height - H) / 2;
        views[0].place(left + 10, top + 30, VIEW_W, 130);
        views[1].place(left + 10, top + 164, VIEW_W, 76);
        int x = left + VIEW_W + 18, w = W - VIEW_W - 28;

        var display = new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, this::theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode);
            rebuildWidgets();
        }, SCALE);
        addRenderableWidget(display.trigger(left + W - 26, top + 6));

        for (Degausser.Shape shape : Degausser.Shape.values()) {
            var button = addRenderableWidget(new KitButton(this::theme, x + shape.ordinal() * (w / 3), top + 30, w / 3 - 2, 18,
                    Component.translatable(text("shape." + shape.name().toLowerCase(Locale.ROOT))), b -> {
                        change(settings.shaped(shape));
                        rebuildWidgets();
                    }));
            button.setSelected(settings.shape() == shape);
            button.active = canEdit;
        }

        int column = (w - 38) / 3;

        for (int axis = 0; axis < 3; axis++) {
            int a = axis, sx = x + 38 + axis * column;
            sizes[axis] = addRenderableWidget(new Stepper(sx, top + 62, column - 2, 1, maxRange * 2 + 1,
                    () -> part(settings.size(), a), v -> change(settings.area(with(settings.size(), a, v), settings.offset()))));
            offsets[axis] = addRenderableWidget(new Stepper(sx, top + 82, column - 2, -maxRange, maxRange,
                    () -> part(settings.offset(), a), v -> change(settings.area(settings.size(), with(settings.offset(), a, v)))));
        }

        preset(x, top + 102, w / 3 - 2, "centre", () -> settings.area(settings.size(), Vec3i.ZERO));
        preset(x + w / 3, top + 102, w / 3 - 2, "square",
                () -> settings.area(with(settings.size(), 2, settings.size().getX()), settings.offset()));
        // Offset so that the field's lowest layer is the floor the block stands on.
        preset(x + 2 * (w / 3), top + 102, w / 3 - 2, "above",
                () -> settings.area(settings.size(), with(settings.offset(), 1, Math.min(maxRange, (settings.size().getY() - 1) / 2))));

        toggle(x, top + 148, w, "enabled", () -> settings.enabled(),
                () -> change(settings.switches(!settings.enabled(), settings.redstone(), settings.ownerPasses())));
        toggle(x, top + 170, w, "redstone", () -> settings.redstone(),
                () -> change(settings.switches(settings.enabled(), !settings.redstone(), settings.ownerPasses())));
        toggle(x, top + 192, w, "owner_passes", () -> settings.ownerPasses(),
                () -> change(settings.switches(settings.enabled(), settings.redstone(), !settings.ownerPasses())));

        addRenderableWidget(new KitToggleButton(this::theme, x, top + 222, w, 18,
                Component.translatable(text("show")), () -> MagnetClient.pinned.containsKey(settings.at()),
                b -> {
                    if (MagnetClient.pinned.remove(settings.at()) == null)
                        MagnetClient.pinned.put(settings.at(), settings);
                }));
    }

    private void preset(int x, int y, int w, String key, java.util.function.Supplier<Degausser> next) {
        addRenderableWidget(new KitButton(this::theme, x, y, w, 16, Component.translatable(text("preset." + key)),
                b -> change(next.get()))).active = canEdit;
    }

    private void toggle(int x, int y, int w, String key, BooleanSupplier state, Runnable flip) {
        addRenderableWidget(new KitToggleButton(this::theme, x, y, w, 18, Component.translatable(text(key)), state,
                b -> flip.run())).active = canEdit;
    }

    private static int part(Vec3i v, int axis) {
        return axis == 0 ? v.getX() : axis == 1 ? v.getY() : v.getZ();
    }

    private static Vec3i with(Vec3i v, int axis, int value) {
        return new Vec3i(axis == 0 ? value : v.getX(), axis == 1 ? value : v.getY(), axis == 2 ? value : v.getZ());
    }

    private void change(Degausser next) {
        if (!canEdit || next.equals(settings))
            return;

        settings = next;
        if (MagnetClient.pinned.containsKey(next.at()))
            MagnetClient.pinned.put(next.at(), next);
        PacketDistributor.sendToServer(new MagnetNetwork.DegausserSave(next));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button))
            return true;

        setFocused(null);

        for (View view : views) {
            if (canEdit && button == 0 && view.grab(mouseX, mouseY)) {
                dragged = view;
                return true;
            }
        }

        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (dragged == null)
            return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);

        dragged.drag(mouseX, mouseY);
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        dragged = null;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        theme.drawPanel(g, left, top, W, H);
        g.drawString(font, title, left + 10, top + 8, theme.text, false);
        Component sub = !canEdit ? Component.translatable(text("read_only"), settings.ownerName())
                : settings.ownerName().isEmpty() ? Component.empty()
                        : Component.translatable(text("owner"), settings.ownerName());
        g.drawString(font, sub, left + 10, top + 19, canEdit ? theme.muted : theme.error, false);

        String status = !settings.enabled() ? "off" : settings.active() ? "active" : "powered";
        Component line = Component.translatable(text("status." + status));
        g.drawString(font, line, left + W - 32 - font.width(line), top + 11, settings.active() ? theme.accentBlue : theme.muted, false);

        int x = left + VIEW_W + 18, w = W - VIEW_W - 28, column = (w - 38) / 3;

        for (int axis = 0; axis < 3; axis++) {
            String name = "XYZ".substring(axis, axis + 1);
            g.drawString(font, name, x + 38 + axis * column + (column - 2 - font.width(name)) / 2, top + 52, AXIS[axis], false);
        }

        g.drawString(font, Component.translatable(text("size")), x, top + 66, theme.text, false);
        g.drawString(font, Component.translatable(text("offset")), x, top + 86, theme.text, false);
        hint(g, "hint.steps", x, top + 123, w);
        hint(g, "hint.drag", x, top + 133, w);

        views[0].draw(g, "top");
        views[1].draw(g, "side");
    }

    private void hint(GuiGraphics g, String key, int x, int y, int w) {
        Component hint = Component.translatable(text(key));
        g.pose().pushPose();
        g.pose().translate(x + w / 2.0F, y, 0);
        g.pose().scale(0.8F, 0.8F, 1.0F);
        g.drawString(font, hint, -font.width(hint) / 2, 0, theme.muted, false);
        g.pose().popPose();
    }

    @Override
    public KitScaleBinding scaleBinding() {
        return SCALE;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /**
     * One view of the field, the block kept in the middle: top (X across, Z down, north up) or side (X across, Y up).
     * {@code v} is the world axis drawn vertically.
     */
    private final class View {
        private final int v;
        private int x, y, w, h;
        private double scale = 1;
        private double pressX, pressY;
        private Degausser pressed;
        /** Per screen direction: -1 the low edge is held, 1 the high edge, 0 the whole field moves. */
        private int edgeU, edgeV;

        private View(int v) {
            this.v = v;
        }

        private void place(int x, int y, int w, int h) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }

        /** Blocks from the middle of the degausser to the field's furthest side on an axis. */
        private double reach(int axis) {
            int low = Degausser.low(part(settings.size(), axis), part(settings.offset(), axis));
            return Math.max(2, Math.max(0.5 - low, low + part(settings.size(), axis) - 0.5));
        }

        private double px(double blocks) {
            return x + w / 2.0 + (blocks - 0.5) * scale;
        }

        private double py(double blocks) {
            return y + h / 2.0 + (v == 1 ? -1 : 1) * (blocks - 0.5) * scale;
        }

        private int[] rect(Degausser d) {
            int lu = Degausser.low(d.size().getX(), d.offset().getX());
            int lv = Degausser.low(part(d.size(), v), part(d.offset(), v));
            double a = py(lv), b = py(lv + part(d.size(), v));

            return new int[] {(int) Math.round(px(lu)), (int) Math.round(Math.min(a, b)),
                    (int) Math.round(px(lu + d.size().getX())), (int) Math.round(Math.max(a, b))};
        }

        private boolean grab(double mouseX, double mouseY) {
            int[] r = rect(settings);

            if (mouseX < x || mouseX >= x + w || mouseY < y || mouseY >= y + h
                    || mouseX < r[0] - 4 || mouseX > r[2] + 4 || mouseY < r[1] - 4 || mouseY > r[3] + 4)
                return false;

            edgeU = Math.abs(mouseX - r[0]) <= 4 ? -1 : Math.abs(mouseX - r[2]) <= 4 ? 1 : 0;
            // On the side view up is positive, so the rectangle's top is the high edge.
            int screenEdge = Math.abs(mouseY - r[1]) <= 4 ? -1 : Math.abs(mouseY - r[3]) <= 4 ? 1 : 0;
            edgeV = v == 1 ? -screenEdge : screenEdge;
            pressX = mouseX;
            pressY = mouseY;
            pressed = settings;
            return true;
        }

        private void drag(double mouseX, double mouseY) {
            int du = (int) Math.round((mouseX - pressX) / scale);
            int dv = (int) Math.round((mouseY - pressY) / scale) * (v == 1 ? -1 : 1);
            Degausser next = pressed;

            // Grabbing an edge or a corner resizes only; grabbing the middle moves.
            if (edgeU == 0 && edgeV == 0)
                next = move(move(next, 0, du), v, dv);
            else
                next = resize(resize(next, 0, edgeU, du), v, edgeV, dv);

            change(next);
        }

        private Degausser move(Degausser d, int axis, int by) {
            int offset = Mth.clamp(part(d.offset(), axis) + by, -maxRange, maxRange);
            return d.area(d.size(), with(d.offset(), axis, offset));
        }

        private Degausser resize(Degausser d, int axis, int edge, int by) {
            if (edge == 0)
                return d;

            int size = part(d.size(), axis), low = Degausser.low(size, part(d.offset(), axis)), high = low + size;

            if (edge < 0)
                low = Math.min(low + by, high - 1);
            else
                high = Math.max(high + by, low + 1);

            int next = Math.min(high - low, maxRange * 2 + 1);
            int offset = Mth.clamp(low + (next - 1) / 2, -maxRange, maxRange);
            return d.area(with(d.size(), axis, next), with(d.offset(), axis, offset));
        }

        private void draw(GuiGraphics g, String name) {
            // Held still while dragging, or the picture would rescale under the mouse.
            if (dragged != this)
                scale = Math.min((w / 2 - 8) / reach(0), (h / 2 - 10) / reach(v));

            theme.drawInsetFrame(g, x, y, w, h, 0xFF10131C);
            g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);

            int every = scale >= 4 ? 1 : 8;
            int span = (int) (w / 2 / scale) + 1;

            for (int i = -span; i <= span; i++) {
                if (i % every == 0) {
                    int lineX = (int) Math.round(px(i)), lineY = (int) Math.round(py(i));
                    g.fill(lineX, y + 1, lineX + 1, y + h - 1, i % 8 == 0 ? 0x22FFFFFF : 0x10FFFFFF);
                    g.fill(x + 1, lineY, x + w - 1, lineY + 1, i % 8 == 0 ? 0x22FFFFFF : 0x10FFFFFF);
                }
            }

            int colour = settings.active() ? FIELD : FIELD_OFF;
            int[] r = rect(settings);
            boolean round = settings.shape() == Degausser.Shape.SPHERE
                    || settings.shape() == Degausser.Shape.CYLINDER && v == 2;

            shape(g, r, round, colour & 0x00FFFFFF | 0x26000000, colour);

            // A ring travelling inwards: the field "cancelling".
            if (settings.active()) {
                double time = (System.currentTimeMillis() % 2000) / 2000.0;

                for (int i = 0; i < 2; i++) {
                    double phase = (time + i * 0.5) % 1.0;
                    int du = (int) ((r[2] - r[0]) / 2 * phase), dv = (int) ((r[3] - r[1]) / 2 * phase);
                    shape(g, new int[] {r[0] + du, r[1] + dv, r[2] - du, r[3] - dv}, round, 0,
                            colour & 0x00FFFFFF | (int) (phase * 130) << 24);
                }
            }

            // Handles.
            if (canEdit) {
                int mx = (r[0] + r[2]) / 2, my = (r[1] + r[3]) / 2;
                dot(g, r[0], my, AXIS[0]);
                dot(g, r[2] - 1, my, AXIS[0]);
                dot(g, mx, r[1], AXIS[v]);
                dot(g, mx, r[3] - 1, AXIS[v]);
            }

            BlockPos pos = settings.at().pos();

            for (ItemEntity item : minecraft.level.getEntitiesOfClass(ItemEntity.class, settings.bounds().inflate(span))) {
                double u = item.getX() - pos.getX(), other = v == 1 ? item.getY() - pos.getY() : item.getZ() - pos.getZ();
                boolean shielded = settings.active() && settings.inside(item.position());
                dot(g, (int) px(u), (int) py(other), shielded ? 0xFFFF5A5A : 0xFFFFD54A);
            }

            var player = minecraft.player;
            double other = v == 1 ? player.getY() - pos.getY() : player.getZ() - pos.getZ();
            dot(g, Mth.clamp((int) px(player.getX() - pos.getX()), x + 4, x + w - 5),
                    Mth.clamp((int) py(other), y + 4, y + h - 5), 0xFF6DFF8A);

            // The degausser itself.
            int half = Math.max(2, (int) (scale / 2));
            int bx = (int) Math.round(px(0.5)), by = (int) Math.round(py(0.5));
            g.fill(bx - half, by - half, bx + half, by + half, 0xFFC87A45);
            g.renderOutline(bx - half, by - half, half * 2, half * 2, 0xFF5A2F17);
            g.disableScissor();

            g.drawString(font, Component.translatable(text("view." + name)), x + 4, y + 3, 0xFF8B93A6, false);
            String size = settings.size().getX() + " x " + part(settings.size(), v);
            g.drawString(font, size, x + w - font.width(size) - 4, y + h - 10, 0xFF8B93A6, false);
        }

        private void shape(GuiGraphics g, int[] r, boolean round, int fill, int edge) {
            int width = r[2] - r[0], height = r[3] - r[1];

            if (width < 2 || height < 2)
                return;

            if (!round) {
                g.fill(r[0], r[1], r[2], r[3], fill);
                g.renderOutline(r[0], r[1], width, height, edge);
                return;
            }

            double cx = (r[0] + r[2]) / 2.0, rx = width / 2.0, ry = height / 2.0;

            for (int row = 0; row < height && fill != 0; row++) {
                double n = (row + 0.5 - ry) / ry;
                int half = (int) (rx * Math.sqrt(1 - n * n));
                g.fill((int) cx - half, r[1] + row, (int) cx + half, r[1] + row + 1, fill);
            }

            int steps = width + height + 8;

            for (int i = 0; i < steps; i++) {
                double a = i * Math.PI * 2 / steps;
                int px = (int) (cx + Math.cos(a) * (rx - 0.5)), py = (int) (r[1] + ry + Math.sin(a) * (ry - 0.5));
                g.fill(px, py, px + 1, py + 1, edge);
            }
        }

        private void dot(GuiGraphics g, int dx, int dy, int colour) {
            g.fill(dx - 2, dy - 1, dx + 3, dy + 2, colour);
            g.fill(dx - 1, dy - 2, dx + 2, dy + 3, colour);
        }
    }

    /**
     * A number with - and + either side. Click: 1, Shift: 5, Ctrl: 10; the wheel does the same; clicking the number
     * lets it be typed.
     */
    private final class Stepper extends AbstractWidget {
        private static final int BUTTON = 12;
        private final int min, max;
        private final IntSupplier value;
        private final IntConsumer set;
        private String typed;

        private Stepper(int x, int y, int width, int min, int max, IntSupplier value, IntConsumer set) {
            super(x, y, width, 16, Component.empty());
            this.min = min;
            this.max = max;
            this.value = value;
            this.set = set;
            active = canEdit;
        }

        private static int step() {
            return hasControlDown() ? 10 : hasShiftDown() ? 5 : 1;
        }

        private void nudge(int by) {
            typed = null;
            set.accept(Mth.clamp(value.getAsInt() + by, min, max));
        }

        private void commit() {
            if (typed != null && typed.matches("-?\\d{1,4}"))
                set.accept(Mth.clamp(Integer.parseInt(typed), min, max));
            typed = null;
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            if (mouseX < getX() + BUTTON)
                nudge(-step());
            else if (mouseX >= getX() + width - BUTTON)
                nudge(step());
            else
                typed = "";
        }

        @Override
        public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
            // Shift turns the wheel sideways on some systems.
            double amount = scrollY != 0 ? scrollY : scrollX;

            if (!active || !isMouseOver(mouseX, mouseY) || amount == 0)
                return false;

            nudge((int) Math.signum(amount) * step());
            return true;
        }

        @Override
        public boolean charTyped(char c, int modifiers) {
            if (typed == null || !(Character.isDigit(c) || c == '-' && typed.isEmpty()) || typed.length() >= 4)
                return false;

            typed += c;
            return true;
        }

        @Override
        public boolean keyPressed(int key, int scan, int modifiers) {
            if (typed == null)
                return false;

            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)
                commit();
            else if (key == GLFW.GLFW_KEY_ESCAPE)
                typed = null;
            else if (key == GLFW.GLFW_KEY_BACKSPACE && !typed.isEmpty())
                typed = typed.substring(0, typed.length() - 1);

            return true;
        }

        @Override
        public void setFocused(boolean focused) {
            super.setFocused(focused);
            if (!focused)
                commit();
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            theme.drawInsetFrame(g, getX() + BUTTON, getY(), width - BUTTON * 2, height, 0xFF10131C);

            for (int side = 0; side < 2; side++) {
                int bx = side == 0 ? getX() : getX() + width - BUTTON;
                boolean hover = active && mouseX >= bx && mouseX < bx + BUTTON && mouseY >= getY() && mouseY < getY() + height;
                theme.drawPanel(g, bx, getY(), BUTTON, height);
                g.drawCenteredString(font, side == 0 ? "-" : "+", bx + BUTTON / 2, getY() + 4,
                        hover ? FIELD : active ? 0xFFFFFFFF : FIELD_OFF);
            }

            String shown = typed == null ? Integer.toString(value.getAsInt())
                    : typed + (System.currentTimeMillis() / 500 % 2 == 0 ? "_" : " ");
            g.drawCenteredString(font, shown, getX() + width / 2, getY() + 4, typed == null ? 0xFFFFFFFF : FIELD);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput narration) {
            narration.add(net.minecraft.client.gui.narration.NarratedElementType.TITLE, Component.literal(Integer.toString(value.getAsInt())));
        }
    }
}
