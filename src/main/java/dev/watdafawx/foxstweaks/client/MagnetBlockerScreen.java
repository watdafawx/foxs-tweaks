package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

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
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * The Magnet Blocker's screen. It opens simple, docked to the left so the area itself shows in the world: ready-made
 * sizes, size and move per axis, and marking two corners by right-clicking them. "More options" has the precise controls:
 * shape and views from above and from the side that can be dragged. Both panels can be dragged. Changes apply at once.
 */
public class MagnetBlockerScreen extends Screen implements KitScaled {
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen(FoxKit.PREFS, "magnet_blocker", 396, 264);
    private static final int W = 380, H = 212, VIEW_W = 156;
    private static final int SIMPLE_W = 212, SIMPLE_H = 202;
    /** Which of the two the player left open last. */
    private static boolean advanced;
    private final AreaEditor area;
    private GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    private int left, top;
    private final KitButton[] presets = new KitButton[AreaEditor.SIZES.length];
    /** Icons drawn over their buttons after the widgets. */
    private final List<Icon> icons = new ArrayList<>();
    private KitButton redstone;
    /** KitButton does not say whether it is selected. */
    private final Map<KitButton, Boolean> selected = new IdentityHashMap<>();
    /** Each layout remembers where the player put it. */
    private final KitWindowDrag simpleMove = FoxKit.windowDrag("magnet_blocker");
    private final KitWindowDrag advancedMove = FoxKit.windowDrag("magnet_blocker.more");

    public MagnetBlockerScreen(MagnetNetwork.MagnetBlockerState state) {
        super(Component.translatable("block.foxstweaks.magnet_blocker"));
        area = new AreaEditor(state, this::theme, MagnetBlockerScreen::text);
    }

    /** The screen of the block that was opened: a Magnetar has more to set than its area. */
    static Screen of(MagnetNetwork.MagnetBlockerState state) {
        return Minecraft.getInstance().level.getBlockState(state.blocker().at().pos()).is(MagnetBlocks.ITEM_COLLECTOR.get())
                ? new MagnetarScreen(state) : new MagnetBlockerScreen(state);
    }

    public MagnetBlocker settings() {
        return area.settings;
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

    /** For client/dev/MagnetCheck. */
    public void devSteppers() {
        area.devSteppers();
    }

    /** For client/dev/MagnetCheck. */
    public void devRedstone() {
        redstone.onPress();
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
        return advanced ? H : SIMPLE_H;
    }

    private GuiKitTheme theme() {
        return theme;
    }

    private static String text(String key) {
        return "foxstweaks.magnet_blocker." + key;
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
        area.views[0].place(left + 10, top + 30, VIEW_W, 108);
        area.views[1].place(left + 10, top + 142, VIEW_W, 62);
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
                area.change(area.settings.shaped(shape));
                rebuildWidgets();
            });
            lit(button, area.settings.shape() == shape);
            button.active = area.canEdit;
        }

        area.steppers(this::addRenderableWidget, x, top + 62, w, 38);
        preset(x, top + 102, w / 3 - 2, "centre", area::centred);
        preset(x + w / 3, top + 102, w / 3 - 2, "square", area::square);
        preset(x + 2 * (w / 3), top + 102, w / 3 - 2, "above", area::onFloor);
        switches(x, top + 176, w);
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

        for (int i = 0; i < AreaEditor.SIZES.length; i++) {
            Vec3i size = AreaEditor.SIZES[i];
            presets[i] = iconText(x + i * third, top + 44, third - 2, 18, AreaEditor.SIZE_NAMES[i], "preset." + AreaEditor.SIZE_NAMES[i],
                    () -> area.change(area.sized(size)));
            presets[i].active = area.canEdit;
        }

        area.steppers(this::addRenderableWidget, x, top + 74, w, 30);

        iconText(x, top + 112, w, 20, "mark", "mark", area::markCorners).active = area.canEdit;

        switches(x, top + 150, w);

        iconText(x, top + 176, w, 18, "more", "more", () -> {
            advanced = true;
            rebuildWidgets();
        });
    }

    /** The square buttons every mod has, centred: on/off, redstone mode, the owner's magnet, the area outline. */
    private void switches(int left, int y, int width) {
        int x = left + (width - (4 * 24 - 4)) / 2;

        iconButton(x, y, "power", () -> Component.translatable(text("enabled." + (area.settings.enabled() ? "on" : "off"))),
                () -> area.settings.enabled(),
                () -> area.change(area.settings.switches(!area.settings.enabled(), area.settings.redstone(), area.settings.ownerPasses()))).active = area.canEdit;
        redstone = iconButton(x + 24, y, null, () -> Component.translatable(text("redstone." + mode())), () -> false, area::nextRedstone);
        redstone.active = area.canEdit;
        iconButton(x + 48, y, "magnet", () -> Component.translatable(text("owner_passes." + (area.settings.ownerPasses() ? "on" : "off"))),
                () -> area.settings.ownerPasses(),
                () -> area.change(area.settings.switches(area.settings.enabled(), area.settings.redstone(), !area.settings.ownerPasses()))).active = area.canEdit;
        iconButton(x + 72, y, "area", () -> Component.translatable(text("show." + (area.pinned() ? "on" : "off"))), area::pinned,
                area::togglePin);
    }

    private void lit(KitButton button, boolean on) {
        button.setSelected(on);
        selected.put(button, on);
    }

    private record Icon(KitButton button, String name, int size) {
    }

    private String mode() {
        return area.settings.redstone().name().toLowerCase(Locale.ROOT);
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
        iconText(x, y, w, 16, key.equals("above") ? "floor" : key, "preset." + key, () -> area.change(next.get())).active = area.canEdit;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button))
            return true;

        setFocused(null);

        if (advanced && area.grab(mouseX, mouseY, button))
            return true;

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

        return area.drag(mouseX, mouseY) || super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        area.release();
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
        Component sub = !area.canEdit ? Component.translatable(text("read_only"), area.settings.ownerName())
                : area.settings.ownerName().isEmpty() ? Component.empty()
                        : Component.translatable(text("owner"), area.settings.ownerName());
        g.drawString(font, sub, left + 10, top + 19, area.canEdit ? theme.muted : theme.error, false);

        Component line = status();
        g.drawString(font, line, left + W - 90 - font.width(line), top + 11, area.settings.active() ? theme.accentBlue : theme.muted, false);

        int x = left + VIEW_W + 18, w = W - VIEW_W - 28;
        area.labels(g, x, top + 62, w, 38);
        hint(g, "hint.steps", x, top + 123, w);
        hint(g, "hint.drag", x, top + 133, w);

        area.views[0].draw(g, "top");
        area.views[1].draw(g, "side");
    }

    private Component status() {
        return Component.translatable(text("status." + (!area.settings.enabled() ? "off" : area.settings.active() ? "active"
                : area.settings.powered() ? "powered" : "unpowered")));
    }

    private void drawSimple(GuiGraphics g) {
        theme.drawPanel(g, left, top, SIMPLE_W, panelHeight());
        g.drawString(font, title, left + 8, top + 9, theme.text, false);
        g.drawString(font, status(), left + 8, top + 21, area.settings.active() ? theme.accentBlue : theme.error, false);
        g.drawString(font, Component.translatable(text(area.canEdit ? "area" : "read_only"), area.settings.ownerName()), left + 8, top + 33,
                area.canEdit ? theme.muted : theme.error, false);
        area.labels(g, left + 8, top + 74, SIMPLE_W - 16, 30);
        hint(g, "hint.mark", left + 8, top + 137, SIMPLE_W - 16);

        for (int i = 0; i < AreaEditor.SIZES.length; i++)
            lit(presets[i], area.sized(AreaEditor.SIZES[i]).equals(area.settings));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);

        for (Icon icon : icons) {
            var button = icon.button();
            // The icons are white: tinted like the button's label, and moved with it when the face is pressed.
            boolean lit = Boolean.TRUE.equals(selected.get(button));
            int ink = KitButton.labelColor(theme, button, lit);
            int press = theme.buttonTextYOffset(button.active, KitButton.isHot(button)) + 1;
            if (icon.name() == null) {
                g.setColor(1, 1, 1, 1);
                area.redstoneArt().draw(g, button.getX() + 2 + (icon.size() == 16 ? 2 : 1), button.getY() + (button.getHeight() - 12) / 2 + press - 1, ink);
                continue;
            }

            g.setColor((ink >> 16 & 255) / 255F, (ink >> 8 & 255) / 255F, (ink & 255) / 255F, 1);
            // Square buttons show the whole 16x16 icon; text buttons its middle 12x12.
            int size = icon.size();
            int crop = (16 - size) / 2;
            int inset = size == 16 ? 2 : 3;
            g.blit(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "textures/gui/magnet_blocker/" + icon.name() + ".png"),
                    button.getX() + inset, button.getY() + (button.getHeight() - size) / 2 + press - 1, crop, crop, size, size, 16, 16);
        }

        g.setColor(1, 1, 1, 1);

        if (advanced)
            area.legend(g, mouseX, mouseY);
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
}
