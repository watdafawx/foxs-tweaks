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
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The area of a Magnetar while its screen is open: the settings, sent to the server as they change,
 * and the size and move steppers.
 */
final class AreaEditor {
    /** Width, height and depth of the ready-made areas. */
    static final Vec3i[] SIZES = {new Vec3i(7, 5, 7), MagnetBlocker.DEFAULT_SIZE, new Vec3i(33, 17, 33)};
    static final String[] SIZE_NAMES = {"small", "medium", "large"};

    MagnetBlocker settings;
    final boolean canEdit;
    final int maxRange;
    private final Supplier<GuiKitTheme> theme;
    /** From a short key to the block's own language key. */
    private final UnaryOperator<String> text;
    final Stepper[] sizes = new Stepper[3], offsets = new Stepper[3];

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
}
