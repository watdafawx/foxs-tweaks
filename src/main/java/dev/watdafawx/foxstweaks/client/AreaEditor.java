package dev.watdafawx.foxstweaks.client;

import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import dev.watdafawx.foxstweaks.magnet.MagnetBlocker;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import dev.watdafawx.foxstweaks.magnet.MagnetZones;
import io.github.watdafawx.foxui.GuiKitTheme;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The area of a Magnet Blocker or a Magnetar while its screen is open: the settings, sent to the server as they change,
 * the size and move steppers, and the two pictures that can be dragged.
 */
final class AreaEditor {
    /** Width, height and depth of the ready-made areas. */
    static final Vec3i[] SIZES = {new Vec3i(7, 5, 7), MagnetBlocker.DEFAULT_SIZE, new Vec3i(33, 17, 33)};
    static final String[] SIZE_NAMES = {"small", "medium", "large"};
    private static final int FIELD = 0xFF33E6FF, FIELD_OFF = 0xFF7A8290, FIELD_ON_LIGHT = 0xFF006C8C;

    MagnetBlocker settings;
    final boolean canEdit;
    final int maxRange;
    private final Supplier<GuiKitTheme> theme;
    /** From a short key to the block's own language key. */
    private final UnaryOperator<String> text;
    final View[] views = {new View(2), new View(1)};
    final Stepper[] sizes = new Stepper[3], offsets = new Stepper[3];
    private View dragged;

    AreaEditor(MagnetNetwork.MagnetBlockerState state, Supplier<GuiKitTheme> theme, UnaryOperator<String> text) {
        settings = state.blocker();
        canEdit = state.canEdit();
        maxRange = state.maxRange();
        this.theme = theme;
        this.text = text;
    }

    /** Closes the screen; the next two right-clicks in the world are opposite corners of the area. */
    void markCorners() {
        MagnetBlockerPicker.start(new MagnetNetwork.MagnetBlockerState(true, settings, canEdit, maxRange));
    }

    /** Closes the screen; the area is pulled into shape where it is, then {@code then} runs. */
    void shapeInWorld(Runnable then) {
        BlockPos at = settings.at().pos();
        BlockPos min = at.offset(low(0), low(1), low(2));
        var start = new MagnetZones.Zone(Minecraft.getInstance().player.getUUID(), settings.at().dimension(), min,
                min.offset(settings.size()).offset(-1, -1, -1), false, "");

        ZoneAdjuster.start(start, z -> {
            MagnetBlocker next = shaped(z);
            for (int axis = 0; axis < 3; axis++)
                if (part(next.size(), axis) > maxRange * 2 + 1 || Math.abs(part(next.offset(), axis)) > maxRange)
                    return false;
            return true;
        }, z -> {
            if (z != null)
                change(shaped(z));
            then.run();
        });
    }

    private int low(int axis) {
        return MagnetBlocker.low(part(settings.size(), axis), part(settings.offset(), axis));
    }

    private MagnetBlocker shaped(MagnetZones.Zone z) {
        Vec3i size = z.max().subtract(z.min()).offset(1, 1, 1);
        BlockPos low = z.min().subtract(settings.at().pos());
        return settings.area(size, low.offset((size.getX() - 1) / 2, (size.getY() - 1) / 2, (size.getZ() - 1) / 2));
    }

    void change(MagnetBlocker next) {
        if (!canEdit || next.equals(settings))
            return;

        settings = next;
        if (MagnetClient.pinned.containsKey(next.at()))
            MagnetClient.pinned.put(next.at(), next);
        PacketDistributor.sendToServer(new MagnetNetwork.MagnetBlockerSave(next));
    }

    boolean pinned() {
        return MagnetClient.pinned.containsKey(settings.at());
    }

    void togglePin() {
        if (MagnetClient.pinned.remove(settings.at()) == null)
            MagnetClient.pinned.put(settings.at(), settings);
    }

    void nextRedstone() {
        change(settings.switches(settings.enabled(),
                MagnetBlocker.Redstone.values()[(settings.redstone().ordinal() + (Screen.hasShiftDown() ? 3 : 1)) % 4],
                settings.ownerPasses()));
    }

    /** The redstone mode as most tech mods show it: with the game's own items. */
    ItemButton.Art redstoneArt() {
        return switch (settings.redstone()) {
            case IGNORED -> ItemButton.item(new ItemStack(Items.GUNPOWDER));
            case LOW -> ItemButton.sprite("block/redstone_torch_off", 3);
            case HIGH -> ItemButton.sprite("block/redstone_torch", 3);
            case PULSE -> ItemButton.item(new ItemStack(Items.REPEATER));
        };
    }

    /** A ready-made area: it stands on the floor the block is on. */
    MagnetBlocker sized(Vec3i size) {
        int widest = maxRange * 2 + 1;
        var fitted = new Vec3i(Math.min(size.getX(), widest), Math.min(size.getY(), widest), Math.min(size.getZ(), widest));

        return settings.shaped(MagnetBlocker.Shape.BOX).area(fitted, new Vec3i(0, (fitted.getY() - 1) / 2, 0));
    }

    MagnetBlocker centred() {
        return settings.area(settings.size(), Vec3i.ZERO);
    }

    MagnetBlocker square() {
        return settings.area(with(settings.size(), 2, settings.size().getX()), settings.offset());
    }

    /** Offset so that the field's lowest layer is the floor the block stands on. */
    MagnetBlocker onFloor() {
        return settings.area(settings.size(), with(settings.offset(), 1, Math.min(maxRange, (settings.size().getY() - 1) / 2)));
    }

    /** Size and move on all three axes, one column each. */
    void steppers(Consumer<Stepper> add, int x, int y, int w, int label) {
        int column = (w - label) / 3;

        for (int axis = 0; axis < 3; axis++) {
            int a = axis, sx = x + label + axis * column;
            add.accept(sizes[axis] = new Stepper(theme, sx, y, column - 2, 1, maxRange * 2 + 1,
                    () -> part(settings.size(), a), v -> change(settings.area(with(settings.size(), a, v), settings.offset()))));
            add.accept(offsets[axis] = new Stepper(theme, sx, y + 19, column - 2, -maxRange, maxRange,
                    () -> part(settings.offset(), a), v -> change(settings.area(settings.size(), with(settings.offset(), a, v)))));
            sizes[axis].active = offsets[axis].active = canEdit;
        }
    }

    /** The column titles and row labels around {@link #steppers}. */
    void labels(GuiGraphics g, int x, int y, int w, int label) {
        var font = Minecraft.getInstance().font;
        String[] names = {"width", "height", "depth"};
        int column = (w - label) / 3;

        for (int axis = 0; axis < 3; axis++) {
            Component name = Component.translatable(text.apply(names[axis]));
            g.drawString(font, name, x + label + axis * column + (column - 2 - font.width(name)) / 2, y - 10, theme.get().text, false);
        }

        g.drawString(font, Component.translatable(text.apply("size")), x, y + 4, theme.get().text, false);
        g.drawString(font, Component.translatable(text.apply("offset")), x, y + 23, theme.get().text, false);
    }

    /** Takes hold of the field in one of the pictures, if the mouse is on it. */
    boolean grab(double mouseX, double mouseY, int button) {
        for (View view : views)
            if (canEdit && button == 0 && view.grab(mouseX, mouseY)) {
                dragged = view;
                return true;
            }

        return false;
    }

    boolean drag(double mouseX, double mouseY) {
        if (dragged == null)
            return false;

        dragged.drag(mouseX, mouseY);
        return true;
    }

    void release() {
        dragged = null;
    }

    /** What the pictures show, while the mouse rests on one. */
    void legend(GuiGraphics g, int mouseX, int mouseY) {
        for (View view : views)
            if (dragged == null && view.over(mouseX, mouseY))
                g.renderComponentTooltip(Minecraft.getInstance().font, java.util.stream.Stream.of("drag", "block", "you", "items")
                        .<Component>map(line -> Component.translatable(text.apply("legend." + line))).toList(), mouseX, mouseY);
    }

    /** For client/dev/MagnetCheck: a click, a bigger step, a typed value past the limit and a negative offset. */
    void devSteppers() {
        sizes[0].nudge(1);
        sizes[1].nudge(6);
        sizes[2].typed = "999";
        sizes[2].commit();
        offsets[1].nudge(-2);
    }

    static int part(Vec3i v, int axis) {
        return axis == 0 ? v.getX() : axis == 1 ? v.getY() : v.getZ();
    }

    static Vec3i with(Vec3i v, int axis, int value) {
        return new Vec3i(axis == 0 ? value : v.getX(), axis == 1 ? value : v.getY(), axis == 2 ? value : v.getZ());
    }

    /**
     * One view of the field, the block kept in the middle: top (X across, Z down, north up) or side (X across, Y up).
     * {@code v} is the world axis drawn vertically.
     */
    final class View {
        private final int v;
        private int x, y, w, h;
        private double scale = 1;
        private double pressX, pressY;
        private MagnetBlocker pressed;
        /** Per screen direction: -1 the low edge is held, 1 the high edge, 0 the whole field moves. */
        private int edgeU, edgeV;

        private View(int v) {
            this.v = v;
        }

        void place(int x, int y, int w, int h) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }

        /** Blocks from the middle of the blocker to the field's furthest side on an axis. */
        private double reach(int axis) {
            int low = MagnetBlocker.low(part(settings.size(), axis), part(settings.offset(), axis));
            return Math.max(2, Math.max(0.5 - low, low + part(settings.size(), axis) - 0.5));
        }

        private double px(double blocks) {
            return x + w / 2.0 + (blocks - 0.5) * scale;
        }

        private double py(double blocks) {
            return y + h / 2.0 + (v == 1 ? -1 : 1) * (blocks - 0.5) * scale;
        }

        private int[] rect(MagnetBlocker d) {
            int lu = MagnetBlocker.low(d.size().getX(), d.offset().getX());
            int lv = MagnetBlocker.low(part(d.size(), v), part(d.offset(), v));
            double a = py(lv), b = py(lv + part(d.size(), v));

            return new int[] {(int) Math.round(px(lu)), (int) Math.round(Math.min(a, b)),
                    (int) Math.round(px(lu + d.size().getX())), (int) Math.round(Math.max(a, b))};
        }

        boolean over(double mouseX, double mouseY) {
            return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        }

        private void handle(GuiGraphics g, int hx, int hy) {
            g.fill(hx - 2, hy - 2, hx + 3, hy + 3, 0xFF10131C);
            g.fill(hx - 1, hy - 1, hx + 2, hy + 2, 0xFFFFFFFF);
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
            MagnetBlocker next = pressed;

            // Grabbing an edge or a corner resizes only; grabbing the middle moves.
            if (edgeU == 0 && edgeV == 0)
                next = move(move(next, 0, du), v, dv);
            else
                next = resize(resize(next, 0, edgeU, du), v, edgeV, dv);

            change(next);
        }

        private MagnetBlocker move(MagnetBlocker d, int axis, int by) {
            int offset = Mth.clamp(part(d.offset(), axis) + by, -maxRange, maxRange);
            return d.area(d.size(), with(d.offset(), axis, offset));
        }

        private MagnetBlocker resize(MagnetBlocker d, int axis, int edge, int by) {
            if (edge == 0)
                return d;

            int size = part(d.size(), axis), low = MagnetBlocker.low(size, part(d.offset(), axis)), high = low + size;

            if (edge < 0)
                low = Math.min(low + by, high - 1);
            else
                high = Math.max(high + by, low + 1);

            int next = Math.min(high - low, maxRange * 2 + 1);
            int offset = Mth.clamp(low + (next - 1) / 2, -maxRange, maxRange);
            return d.area(with(d.size(), axis, next), with(d.offset(), axis, offset));
        }

        void draw(GuiGraphics g, String name) {
            var font = Minecraft.getInstance().font;
            // Held still while dragging, or the picture would rescale under the mouse.
            if (dragged != this)
                scale = Math.min((w / 2 - 8) / reach(0), (h / 2 - 10) / reach(v));

            var t = theme.get();
            int grid = t.fieldText & 0x00FFFFFF;
            t.drawInsetFrame(g, x, y, w, h, t.fieldBg);
            g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);

            int every = scale >= 4 ? 1 : 8;
            int span = (int) (w / 2 / scale) + 1;

            for (int i = -span; i <= span; i++) {
                if (i % every == 0) {
                    int lineX = (int) Math.round(px(i)), lineY = (int) Math.round(py(i));
                    g.fill(lineX, y + 1, lineX + 1, y + h - 1, grid | (i % 8 == 0 ? 0x30000000 : 0x14000000));
                    g.fill(x + 1, lineY, x + w - 1, lineY + 1, grid | (i % 8 == 0 ? 0x30000000 : 0x14000000));
                }
            }

            // The world's cyan is too pale to find on a light picture.
            int colour = !settings.active() ? FIELD_OFF : t.dark ? FIELD : FIELD_ON_LIGHT;
            int[] r = rect(settings);
            boolean round = settings.shape() == MagnetBlocker.Shape.SPHERE
                    || settings.shape() == MagnetBlocker.Shape.CYLINDER && v == 2;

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
                handle(g, r[0], my);
                handle(g, r[2] - 1, my);
                handle(g, mx, r[1]);
                handle(g, mx, r[3] - 1);
            }

            BlockPos pos = settings.at().pos();

            for (ItemEntity item : Minecraft.getInstance().level.getEntitiesOfClass(ItemEntity.class, settings.bounds().inflate(span))) {
                double u = item.getX() - pos.getX(), other = v == 1 ? item.getY() - pos.getY() : item.getZ() - pos.getZ();
                g.pose().pushPose();
                g.pose().translate((float) px(u) - 4, (float) py(other) - 4, 0);
                g.pose().scale(0.5F, 0.5F, 0.5F);
                g.renderItem(item.getItem(), 0, 0);
                g.pose().popPose();
            }

            var player = Minecraft.getInstance().player;
            double other = v == 1 ? player.getY() - pos.getY() : player.getZ() - pos.getZ();
            dot(g, Mth.clamp((int) px(player.getX() - pos.getX()), x + 4, x + w - 5),
                    Mth.clamp((int) py(other), y + 4, y + h - 5), t.dark ? 0xFF6DFF8A : 0xFF1C7A34);

            // The blocker itself.
            int half = Math.max(2, (int) (scale / 2));
            int bx = (int) Math.round(px(0.5)), by = (int) Math.round(py(0.5));
            g.fill(bx - half, by - half, bx + half, by + half, 0xFFC87A45);
            g.renderOutline(bx - half, by - half, half * 2, half * 2, 0xFF5A2F17);
            g.disableScissor();

            g.drawString(font, Component.translatable(text.apply("view." + name)), x + 4, y + 3, t.fieldText, false);
            String size = settings.size().getX() + " x " + part(settings.size(), v);
            g.drawString(font, size, x + w - font.width(size) - 4, y + h - 10, t.fieldText, false);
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
}
