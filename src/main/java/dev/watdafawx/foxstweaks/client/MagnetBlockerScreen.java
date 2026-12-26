package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import org.lwjgl.glfw.GLFW;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocker;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocks;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import io.github.watdafawx.foxui.KitWindowDrag;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import dev.watdafawx.foxstweaks.magnet.ItemCollectorBlock;
import dev.watdafawx.foxstweaks.magnet.ItemCollectorBlockEntity;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The Magnet Blocker's screen. It opens simple, docked to the left so the area itself shows in the world: ready-made
 * sizes, size and move per axis, and marking two corners by right-clicking them. "More options" has the precise controls:
 * shape and views from above and from the side that can be dragged. Both panels can be dragged. Changes apply at once.
 */
public class MagnetBlockerScreen extends Screen implements KitScaled {
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen(FoxKit.PREFS, "magnet_blocker", 396, 264);
    private static final int W = 380, H = 212, VIEW_W = 156;
    private static final int SIMPLE_W = 212, SIMPLE_H = 202;
    /** The Magnetar's row of two modes, which the old blocker has no use for. */
    private static final int MODES = 22;
    /** Width, height and depth of the ready-made areas. */
    private static final Vec3i[] SIZES = {new Vec3i(7, 5, 7), MagnetBlocker.DEFAULT_SIZE, new Vec3i(33, 17, 33)};
    private static final String[] SIZE_NAMES = {"small", "medium", "large"};
    /** Which of the two the player left open last. */
    private static boolean advanced;
    private static final int FIELD = 0xFF33E6FF, FIELD_OFF = 0xFF7A8290;
    private static final int[] AXIS = {0xFFFF6B6B, 0xFF6DFF8A, 0xFF6BA8FF};

    private final int maxRange;
    private final boolean canEdit;
    private MagnetBlocker settings;
    private GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    private int left, top;
    private final View[] views = {new View(2), new View(1)};
    private final KitButton[] presets = new KitButton[SIZES.length];
    private final Stepper[] sizes = new Stepper[3], offsets = new Stepper[3];
    private View dragged;
    /** Icons drawn over their buttons after the widgets. */
    private final List<Icon> icons = new ArrayList<>();
    private KitButton redstone;
    /** KitButton does not say whether it is selected. */
    private final Map<KitButton, Boolean> selected = new IdentityHashMap<>();
    /** The same screen sets the area of a Magnetar, which also collects items. */
    private final boolean collector;
    /** Each layout remembers where the player put it. */
    private final KitWindowDrag simpleMove = FoxKit.windowDrag("magnet_blocker");
    private final KitWindowDrag advancedMove = FoxKit.windowDrag("magnet_blocker.more");

    public MagnetBlockerScreen(MagnetNetwork.MagnetBlockerState state) {
        super(Component.translatable(collects(state.blocker())
                ? "block.foxstweaks.item_collector" : "block.foxstweaks.magnet_blocker"));
        collector = collects(state.blocker());
        settings = state.blocker();
        canEdit = state.canEdit();
        maxRange = state.maxRange();
    }

    private static boolean collects(MagnetBlocker at) {
        return Minecraft.getInstance().level.getBlockState(at.at().pos()).is(MagnetBlocks.ITEM_COLLECTOR.get());
    }

    public MagnetBlocker settings() {
        return settings;
    }

    /** Closes the screen; the next two right-clicks in the world are opposite corners of the area. */
    private void markCorners() {
        MagnetBlockerPicker.start(new MagnetNetwork.MagnetBlockerState(true, settings, canEdit, maxRange));
    }

    /** A ready-made area: it stands on the floor the block is on. */
    private MagnetBlocker sized(Vec3i size) {
        int widest = maxRange * 2 + 1;
        var fitted = new Vec3i(Math.min(size.getX(), widest), Math.min(size.getY(), widest), Math.min(size.getZ(), widest));

        return settings.shaped(MagnetBlocker.Shape.BOX).area(fitted, new Vec3i(0, (fitted.getY() - 1) / 2, 0));
    }

    /** For client/dev/MagnetCheck. */
    public void devSimple() {
        advanced = false;
        rebuildWidgets();
    }

    /** For client/dev/MagnetCheck. */
    public void devAdvanced() {
        advanced = true;
        rebuildWidgets();
    }

    /** For client/dev/MagnetCheck: a click, a bigger step, a typed value past the limit and a negative offset. */
    public void devSteppers() {
        sizes[0].nudge(1);
        sizes[1].nudge(6);
        sizes[2].typed = "999";
        sizes[2].commit();
        offsets[1].nudge(-2);
    }

    /** For client/dev/MagnetCheck. */
    public void devRedstone() {
        redstone.onPress();
    }

    /** For client/dev/MagnetCheck: what the collector's filter button does. */
    public void devFilters() {
        minecraft.setScreen(new CollectorFilterScreen(new MagnetNetwork.MagnetBlockerState(true, settings, canEdit, maxRange)));
    }

    /** For client/dev/MagnetCheck: where the panel is. */
    public int devLeft() {
        return left;
    }

    private KitWindowDrag move() {
        return advanced ? advancedMove : simpleMove;
    }

    private int homeX() {
        return advanced ? (width - W) / 2 : 8;
    }

    private int homeY() {
        return (height - panelHeight()) / 2;
    }

    private int panelWidth() {
        return advanced ? W : SIMPLE_W;
    }

    private int panelHeight() {
        return advanced ? H : SIMPLE_H + (collector ? MODES : 0);
    }

    /** Size and move on all three axes, one column each. */
    private void areaSteppers(int x, int y, int w, int label) {
        int column = (w - label) / 3;

        for (int axis = 0; axis < 3; axis++) {
            int a = axis, sx = x + label + axis * column;
            sizes[axis] = addRenderableWidget(new Stepper(sx, y, column - 2, 1, maxRange * 2 + 1,
                    () -> part(settings.size(), a), v -> change(settings.area(with(settings.size(), a, v), settings.offset()))));
            offsets[axis] = addRenderableWidget(new Stepper(sx, y + 19, column - 2, -maxRange, maxRange,
                    () -> part(settings.offset(), a), v -> change(settings.area(settings.size(), with(settings.offset(), a, v)))));
        }
    }

    /** The column titles and row labels around {@link #areaSteppers}. */
    private void areaLabels(GuiGraphics g, int x, int y, int w, int label) {
        String[] names = {"width", "height", "depth"};
        int column = (w - label) / 3;

        for (int axis = 0; axis < 3; axis++) {
            Component name = Component.translatable(text(names[axis]));
            g.drawString(font, name, x + label + axis * column + (column - 2 - font.width(name)) / 2, y - 10, AXIS[axis], false);
        }

        g.drawString(font, Component.translatable(text("size")), x, y + 4, theme.text, false);
        g.drawString(font, Component.translatable(text("offset")), x, y + 23, theme.text, false);
    }

    private GuiKitTheme theme() {
        return theme;
    }

    /** The blocker's wording, except where the collector has its own. */
    private String text(String key) {
        // What the area is for follows the modes.
        if (collector && settings.collects() && settings.magnets() && (key.equals("area") || key.equals("legend.items")
                || key.equals("status.active")))
            return "foxstweaks.magnetar.both." + key;

        String own = "foxstweaks.item_collector." + key;
        boolean collects = collector && (settings.collects() || !key.equals("area") && !key.equals("legend.items")
                && !key.equals("status.active"));
        return collects && I18n.exists(own) ? own : "foxstweaks.magnet_blocker." + key;
    }

    @Override
    protected void init() {
        theme = FoxKit.PREFS.loadTheme();
        icons.clear();
        selected.clear();

        if (!advanced) {
            initSimple();
            return;
        }

        place();
        views[0].place(left + 10, top + 30, VIEW_W, 108);
        views[1].place(left + 10, top + 142, VIEW_W, 62);
        int x = left + VIEW_W + 18, w = W - VIEW_W - 28;

        var display = new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, this::theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode);
            rebuildWidgets();
        }, SCALE);
        addRenderableWidget(display.trigger(left + W - 26, top + 6));
        explain(addRenderableWidget(new KitButton(this::theme, left + W - 84, top + 6, 54, 18, Component.translatable(text("simple")), b -> {
            advanced = false;
            rebuildWidgets();
        })), "simple");

        for (MagnetBlocker.Shape shape : MagnetBlocker.Shape.values()) {
            String name = shape.name().toLowerCase(Locale.ROOT);
            var button = iconText(x + shape.ordinal() * (w / 3), top + 30, w / 3 - 2, 18, name, "shape." + name, () -> {
                change(settings.shaped(shape));
                rebuildWidgets();
            });
            lit(button, settings.shape() == shape);
            button.active = canEdit;
        }

        areaSteppers(x, top + 62, w, 38);

        preset(x, top + 102, w / 3 - 2, "centre", () -> settings.area(settings.size(), Vec3i.ZERO));
        preset(x + w / 3, top + 102, w / 3 - 2, "square",
                () -> settings.area(with(settings.size(), 2, settings.size().getX()), settings.offset()));
        // Offset so that the field's lowest layer is the floor the block stands on.
        preset(x + 2 * (w / 3), top + 102, w / 3 - 2, "above",
                () -> settings.area(settings.size(), with(settings.offset(), 1, Math.min(maxRange, (settings.size().getY() - 1) / 2))));

        if (collector)
            modes(x, top + 148, w);

        switches(x, top + 176, w);
    }

    /** What the Magnetar does with its area. */
    private void modes(int x, int y, int w) {
        mode(x, y, w / 2 - 1, "magnets", settings.magnets(), () -> settings.modes(!settings.magnets(), settings.collects()));
        mode(x + w / 2 + 1, y, w / 2 - 1, "collects", settings.collects(),
                () -> settings.modes(settings.magnets(), !settings.collects()));
    }

    private void mode(int x, int y, int w, String name, boolean on, Supplier<MagnetBlocker> next) {
        String key = "foxstweaks.magnetar." + name;
        var button = addRenderableWidget(new KitButton(this::theme, x, y, w, 18, Component.translatable(key), b -> {
            change(next.get());
            rebuildWidgets();
        }));
        lit(button, on);
        button.setTooltip(Tooltip.create(Component.translatable(key + (on ? ".on" : ".off"))));
        button.active = canEdit;
    }

    /** For client/dev/MagnetCheck. */
    public void devModes(boolean magnets, boolean collects) {
        change(settings.modes(magnets, collects));
        rebuildWidgets();
    }

    private void place() {
        left = move().x(homeX(), panelWidth(), width);
        top = move().y(homeY(), panelHeight(), height);
    }

    private void initSimple() {
        place();
        int x = left + 8, w = SIMPLE_W - 16, third = w / 3;

        var display = new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, this::theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode);
            rebuildWidgets();
        }, SCALE);
        addRenderableWidget(display.trigger(left + SIMPLE_W - 24, top + 6));

        for (int i = 0; i < SIZES.length; i++) {
            Vec3i size = SIZES[i];
            presets[i] = iconText(x + i * third, top + 44, third - 2, 18, SIZE_NAMES[i], "preset." + SIZE_NAMES[i],
                    () -> change(sized(size)));
            presets[i].active = canEdit;
        }

        // The modes go first, as they say what the area below is for.
        int shift = 0;

        if (collector) {
            modes(x, top + 44, w);
            shift = MODES;

            for (var preset : presets)
                preset.setY(preset.getY() + shift);
        }

        areaSteppers(x, top + 74 + shift, w, 30);

        iconText(x, top + 112 + shift, w, 20, "mark", "mark", this::markCorners).active = canEdit;

        switches(x, top + 150 + shift, w);

        iconText(x, top + 176 + shift, w, 18, "more", "more", () -> {
            advanced = true;
            rebuildWidgets();
        });
    }

    /** The square buttons every mod has, centred: on/off, redstone mode, what belongs to each mode, the area outline. */
    private void switches(int left, int y, int width) {
        boolean magnets = !collector || settings.magnets(), collects = collector && settings.collects();
        int count = 3 + (magnets ? 1 : 0) + (collects ? 1 : 0);
        int x = left + (width - (count * 24 - 4)) / 2;

        iconButton(x, y, "power", () -> Component.translatable(text("enabled." + (settings.enabled() ? "on" : "off"))),
                () -> settings.enabled(),
                () -> change(settings.switches(!settings.enabled(), settings.redstone(), settings.ownerPasses()))).active = canEdit;
        redstone = iconButton(x += 24, y, null, () -> Component.translatable(text("redstone." + mode())), () -> false,
                () -> change(settings.switches(settings.enabled(),
                        MagnetBlocker.Redstone.values()[(settings.redstone().ordinal() + (hasShiftDown() ? 3 : 1)) % 4],
                        settings.ownerPasses())));
        redstone.active = canEdit;

        if (magnets)
            iconButton(x += 24, y, "magnet",
                    () -> Component.translatable(text("owner_passes." + (settings.ownerPasses() ? "on" : "off"))),
                    () -> settings.ownerPasses(),
                    () -> change(settings.switches(settings.enabled(), settings.redstone(), !settings.ownerPasses()))).active = canEdit;

        if (collects)
            iconButton(x += 24, y, "whitelist", () -> Component.translatable(text("filters")), () -> false, () -> minecraft.tell(
                    () -> minecraft.setScreen(new CollectorFilterScreen(
                            new MagnetNetwork.MagnetBlockerState(true, settings, canEdit, maxRange))))).active = canEdit;

        iconButton(x + 24, y, "area", () -> Component.translatable(text("show." + (MagnetClient.pinned.containsKey(settings.at()) ? "on" : "off"))),
                () -> MagnetClient.pinned.containsKey(settings.at()), () -> {
                    if (MagnetClient.pinned.remove(settings.at()) == null)
                        MagnetClient.pinned.put(settings.at(), settings);
                });
    }

    private void lit(KitButton button, boolean on) {
        button.setSelected(on);
        selected.put(button, on);
    }

    private record Icon(KitButton button, String name, int size) {
    }

    private String mode() {
        return settings.redstone().name().toLowerCase(Locale.ROOT);
    }

    /** A 20x20 button showing an icon; a null icon is the redstone mode's. Lit when {@code on}. */
    private KitButton iconButton(int x, int y, String name, Supplier<Component> tip, BooleanSupplier on, Runnable press) {
        var button = addRenderableWidget(new KitButton(this::theme, x, y, 20, 20, Component.empty(), b -> {
            press.run();
            rebuildWidgets();
        }));
        lit(button, on.getAsBoolean());
        // The state, then in grey what a click does.
        Component state = tip.get();
        String key = state.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t ? t.getKey() : "";
        key = I18n.exists(key + ".tip") ? key : key.replace("item_collector", "magnet_blocker");
        button.setTooltip(Tooltip.create(I18n.exists(key + ".tip") ? Component.empty().append(state).append("\n")
                .append(Component.translatable(key + ".tip").withStyle(net.minecraft.ChatFormatting.GRAY)) : state));
        icons.add(new Icon(button, name, 16));
        return button;
    }

    /** A text button with its icon at the left; the label makes room for it. */
    private KitButton iconText(int x, int y, int w, int h, String name, String key, Runnable press) {
        var button = addRenderableWidget(new KitButton(this::theme, x, y, w, h,
                Component.literal("    ").append(Component.translatable(text(key))), b -> press.run()));
        icons.add(new Icon(button, name, 12));
        return explain(button, key);
    }

    private KitButton explain(KitButton button, String key) {
        String tip = text(key + ".tip");

        if (I18n.exists(tip))
            button.setTooltip(Tooltip.create(Component.translatable(tip)));

        return button;
    }

    private void preset(int x, int y, int w, String key, Supplier<MagnetBlocker> next) {
        iconText(x, y, w, 16, key.equals("above") ? "floor" : key, "preset." + key, () -> change(next.get())).active = canEdit;
    }

    private static int part(Vec3i v, int axis) {
        return axis == 0 ? v.getX() : axis == 1 ? v.getY() : v.getZ();
    }

    private static Vec3i with(Vec3i v, int axis, int value) {
        return new Vec3i(axis == 0 ? value : v.getX(), axis == 1 ? value : v.getY(), axis == 2 ? value : v.getZ());
    }

    private void change(MagnetBlocker next) {
        if (!canEdit || next.equals(settings))
            return;

        settings = next;
        if (MagnetClient.pinned.containsKey(next.at()))
            MagnetClient.pinned.put(next.at(), next);
        PacketDistributor.sendToServer(new MagnetNetwork.MagnetBlockerSave(next));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button))
            return true;

        setFocused(null);

        for (View view : views) {
            if (advanced && canEdit && button == 0 && view.grab(mouseX, mouseY)) {
                dragged = view;
                return true;
            }
        }

        // Anywhere else on the panel moves it.
        if (move().press(mouseX, mouseY, button, left, top, panelWidth(), panelHeight())) {
            if (button == 1)
                rebuildWidgets();
            return true;
        }

        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (move().held()) {
            if (move().drag(mouseX, mouseY, homeX(), homeY(), panelWidth(), panelHeight(), width, height))
                rebuildWidgets();
            return true;
        }

        if (dragged == null)
            return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);

        dragged.drag(mouseX, mouseY);
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        dragged = null;
        move().release();
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (!advanced) {
            drawSimple(g);
            return;
        }

        theme.drawPanel(g, left, top, W, H);
        g.drawString(font, title, left + 10, top + 8, theme.text, false);
        Component sub = !canEdit ? Component.translatable(text("read_only"), settings.ownerName())
                : settings.ownerName().isEmpty() ? Component.empty()
                        : Component.translatable(text("owner"), settings.ownerName());
        g.drawString(font, sub, left + 10, top + 19, canEdit ? theme.muted : theme.error, false);

        Component line = status();
        g.drawString(font, line, left + W - 90 - font.width(line), top + 11, settings.active() ? theme.accentBlue : theme.muted, false);

        int x = left + VIEW_W + 18, w = W - VIEW_W - 28;
        areaLabels(g, x, top + 62, w, 38);
        hint(g, "hint.steps", x, top + 123, w);
        hint(g, "hint.drag", x, top + 133, w);

        views[0].draw(g, "top");
        views[1].draw(g, "side");
    }

    private Component status() {
        if (collector && !settings.magnets() && !settings.collects())
            return Component.translatable("foxstweaks.magnetar.idle");

        if (collector && settings.collects() && settings.active() && !hasInventory())
            return Component.translatable("foxstweaks.magnetar." + (settings.magnets() ? "both." : "") + "no_inventory");

        return Component.translatable(text("status." + (!settings.enabled() ? "off" : settings.active() ? "active"
                : settings.powered() ? "powered" : "unpowered")));
    }

    /** Whether the block this one is mounted on can take items, as far as the client can tell. */
    private boolean hasInventory() {
        var level = minecraft.level;
        BlockPos pos = settings.at().pos();
        var state = level.getBlockState(pos);

        if (!(level.getBlockEntity(pos) instanceof ItemCollectorBlockEntity collects)
                || !state.hasProperty(ItemCollectorBlock.FACING))
            return false;

        Direction side = collects.routing().rest().orElse(state.getValue(ItemCollectorBlock.FACING));

        return !collects.routing().rules().isEmpty() || level.getBlockEntity(pos.relative(side)) != null;
    }

    private void drawSimple(GuiGraphics g) {
        theme.drawPanel(g, left, top, SIMPLE_W, panelHeight());
        g.drawString(font, title, left + 8, top + 9, theme.text, false);
        g.drawString(font, status(), left + 8, top + 21, settings.active() ? theme.accentBlue : theme.error, false);
        g.drawString(font, Component.translatable(text(canEdit ? "area" : "read_only"), settings.ownerName()), left + 8, top + 33,
                canEdit ? theme.muted : theme.error, false);
        int shift = collector ? MODES : 0;
        areaLabels(g, left + 8, top + 74 + shift, SIMPLE_W - 16, 30);
        hint(g, "hint.mark", left + 8, top + 137 + shift, SIMPLE_W - 16);

        for (int i = 0; i < SIZES.length; i++)
            lit(presets[i], sized(SIZES[i]).equals(settings));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);

        for (Icon icon : icons) {
            var button = icon.button();
            String name = icon.name() != null ? icon.name() : switch (settings.redstone()) {
                case IGNORED -> "ignore";
                case LOW -> "low";
                case HIGH -> "high";
                case PULSE -> "pulse";
            };
            // The icons are white: tinted like the button's label, and moved with it when the face is pressed.
            boolean lit = Boolean.TRUE.equals(selected.get(button));
            int ink = KitButton.labelColor(theme, button, lit);
            int press = theme.buttonTextYOffset(button.active, KitButton.isHot(button)) + 1;
            g.setColor((ink >> 16 & 255) / 255F, (ink >> 8 & 255) / 255F, (ink & 255) / 255F, 1);
            // Square buttons show the whole 16x16 icon; text buttons its middle 12x12.
            int size = icon.size();
            int crop = (16 - size) / 2;
            int inset = size == 16 ? 2 : 3;
            g.blit(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "textures/gui/magnet_blocker/" + name + ".png"),
                    button.getX() + inset, button.getY() + (button.getHeight() - size) / 2 + press - 1, crop, crop, size, size, 16, 16);
        }

        g.setColor(1, 1, 1, 1);

        if (!advanced)
            return;

        for (View view : views)
            if (dragged == null && view.over(mouseX, mouseY))
                g.renderComponentTooltip(font, List.of(Component.translatable(text("legend.drag")),
                        Component.translatable(text("legend.block")), Component.translatable(text("legend.you")),
                        Component.translatable(text("legend.items"))), mouseX, mouseY);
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
        private MagnetBlocker pressed;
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

        private boolean over(double mouseX, double mouseY) {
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

            for (ItemEntity item : minecraft.level.getEntitiesOfClass(ItemEntity.class, settings.bounds().inflate(span))) {
                double u = item.getX() - pos.getX(), other = v == 1 ? item.getY() - pos.getY() : item.getZ() - pos.getZ();
                g.pose().pushPose();
                g.pose().translate((float) px(u) - 4, (float) py(other) - 4, 0);
                g.pose().scale(0.5F, 0.5F, 0.5F);
                g.renderItem(item.getItem(), 0, 0);
                g.pose().popPose();
            }

            var player = minecraft.player;
            double other = v == 1 ? player.getY() - pos.getY() : player.getZ() - pos.getZ();
            dot(g, Mth.clamp((int) px(player.getX() - pos.getX()), x + 4, x + w - 5),
                    Mth.clamp((int) py(other), y + 4, y + h - 5), 0xFF6DFF8A);

            // The blocker itself.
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
