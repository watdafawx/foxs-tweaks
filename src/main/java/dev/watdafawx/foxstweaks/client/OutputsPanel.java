package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Dest;
import dev.watdafawx.foxstweaks.magnet.Outputs;
import dev.watdafawx.foxstweaks.magnet.Outputs.Kind;
import io.github.watdafawx.foxui.GuiKitTheme;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * The net of a Magnetar in its Outputs panel: its block unfolded, as Mekanism's side configuration does, and the AE2 network.
 * The middle is the side that faces the player, so left in the window is left in the world. A click goes through what the face
 * can take ({@link Outputs#clicked}); its colour and its corner say what that is.
 */
final class OutputsPanel {
    static final int FACE = 24, PITCH = 26, NET = 3 * PITCH - 2;
    static final int FILTER = 0xFFF2C35A, OTHERS = 0xFF5FD66A, XP = 0xFF5FD6EA, ALL = 0xFFFFFFFF;
    private static final String[] NAMES = {"front", "right", "back", "left"};
    /** Column and row of each, in the order of {@link #NAMES}, then up, down and AE2. */
    private static final int[][] AT = {{1, 1}, {2, 1}, {2, 2}, {0, 1}, {1, 0}, {1, 2}, {2, 0}};

    /** The Magnetar behind it. */
    interface Host {
        Outputs outputs();

        void save(Outputs next);

        /** The filter the panel is about. */
        int selected();

        /** What XP is sent as until something is picked, null in a pack without any XP fluid. */
        @Nullable
        ResourceLocation fluid();

        /** The block at that side, or what stands for AE2. */
        ItemStack picture(Dest face);

        Component blockName(Direction side);

        Component network();

        /** Whether anything at that side can take items, or the XP. */
        boolean takes(Direction side, boolean xp);

        boolean editable();
    }

    private final Host host;
    private final java.util.function.Supplier<GuiKitTheme> theme;
    /** The face that is being clicked through, for which filter, and what was there before. */
    private @Nullable Dest turning;
    private int turningFor;
    private @Nullable Outputs before, left;

    OutputsPanel(java.util.function.Supplier<GuiKitTheme> theme, Host host) {
        this.theme = theme;
        this.host = host;
    }

    private static MutableComponent text(String key, Object... args) {
        return Component.translatable("foxstweaks.outputs." + key, args);
    }

    /** Adds the faces, AE2 only if there is such a thing. */
    void place(Consumer<AbstractWidget> add, int x, int y, boolean ae) {
        Direction ahead = Minecraft.getInstance().player.getDirection();
        List<Direction> sides = List.of(ahead.getOpposite(), ahead.getClockWise(), ahead, ahead.getCounterClockWise(), Direction.UP, Direction.DOWN);

        for (int i = 0; i < AT.length; i++) {
            if (i == 6 && !ae)
                continue;

            Direction side = i == 6 ? null : sides.get(i);
            Component name = side == null ? text("ae2") : i > 3 ? compass(side) : Component.translatable("foxstweaks.sides." + NAMES[i], compass(side));
            var face = new Face(x + AT[i][0] * PITCH, y + AT[i][1] * PITCH, side == null ? Dest.ME : Dest.of(side), side, name);
            face.active = host.editable();
            add.accept(face);
        }
    }

    private static Component compass(Direction side) {
        return Component.translatable("foxstweaks.item_collector.side." + side.getSerializedName());
    }

    private void click(Dest face) {
        Outputs now = host.outputs();
        // Only while nothing else changed in between, else what was there before is out of date.
        if (turning != face || turningFor != host.selected() || !now.equals(left))
            before = now;

        turning = face;
        turningFor = host.selected();
        left = now.clicked(face, host.selected(), before, host.fluid());
        host.save(left);
    }

    /** A thing on a face: how the corner names it, its colour, and what the tooltip says. */
    private record Tag(String sign, int color, Component words) {
    }

    private List<Tag> on(Dest face) {
        Outputs now = host.outputs();
        List<Tag> tags = new ArrayList<>();
        for (int i : now.filtersOn(face))
            tags.add(new Tag(Integer.toString(i + 1), FILTER, Component.translatable("foxstweaks.filter.slot", i + 1)));
        if (now.face(now.filters().rest()) == face)
            tags.add(new Tag("O", OTHERS, text("others")));
        if (now.xpFace() == face)
            tags.add(new Tag("XP", XP, text("xp")));
        return tags;
    }

    /** Whether everything that can go there does. */
    private boolean all(Dest face) {
        List<Kind> choices = host.outputs().choices(face, host.selected(), host.fluid() != null);
        return choices.size() > 1 && host.outputs().on(face, host.selected(), choices).size() == choices.size()
                && on(face).size() == choices.size();
    }

    /** What the colours mean, in two columns. */
    void legend(GuiGraphics g, Font font, int x, int y) {
        Component[] words = {Component.translatable("foxstweaks.filter.slot", host.selected() + 1), text("others"), text("xp"), text("all")};
        int[] colors = {FILTER, OTHERS, XP, ALL};
        for (int i = 0; i < 4; i++) {
            int lx = x + i % 2 * 52, ly = y + i / 2 * 11;
            g.fill(lx, ly, lx + 7, ly + 7, 0xFF101114);
            g.fill(lx + 1, ly + 1, lx + 6, ly + 6, colors[i]);
            g.drawString(font, words[i], lx + 9, ly, theme.get().text, false);
        }
    }

    private class Face extends AbstractButton {
        private final Dest face;
        private final @Nullable Direction side;

        Face(int x, int y, Dest face, @Nullable Direction side, Component name) {
            super(x, y, FACE, FACE, name);
            this.face = face;
            this.side = side;
        }

        @Override
        public void onPress() {
            click(face);
        }

        private Component tip(List<Tag> tags) {
            var tip = Component.empty().append(getMessage());
            if (side == null)
                tip.append("\n").append(host.network());
            else
                tip.append(": ").append(host.blockName(side));

            Function<Integer, Integer> rgb = c -> c & 0xFFFFFF;
            for (Tag tag : tags)
                tip.append("\n").append(Component.empty().append(tag.words).withStyle(s -> s.withColor(rgb.apply(tag.color))));
            if (side != null && side == host.outputs().mounted())
                tip.append("\n").append(text("mounted").withStyle(ChatFormatting.GRAY));
            if (broken(tags))
                tip.append("\n").append(text("nothing").withStyle(ChatFormatting.RED));
            if (host.editable())
                tip.append("\n").append((host.outputs().choices(face, host.selected(), host.fluid() != null).isEmpty() ? text("no_choice")
                        : text("help")).withStyle(ChatFormatting.DARK_GRAY));
            return tip;
        }

        /** Something is sent there, and nothing there takes it. */
        private boolean broken(List<Tag> tags) {
            return side != null && tags.stream().anyMatch(t -> !host.takes(side, t.color == XP));
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            GuiKitTheme t = theme.get();
            Font font = Minecraft.getInstance().font;
            int x = getX(), y = getY(), r = x + FACE, b = y + FACE;
            List<Tag> tags = on(face);
            if (isHovered())
                setTooltip(Tooltip.create(tip(tags)));

            g.fill(x, y, r, b, t.dark ? 0xFF08080C : 0xFF3C3D4A);
            g.fill(x + 1, y + 1, r - 1, b - 1, t.btnBg | 0xFF000000);
            if (!tags.isEmpty()) {
                // Of two different things each colours two edges.
                boolean all = all(face);
                int first = all ? ALL : tags.getFirst().color, last = all ? ALL : tags.getLast().color;
                g.fill(x, y, r, y + 2, first);
                g.fill(x, y, x + 2, b, first);
                g.fill(x + 2, b - 2, r, b, last);
                g.fill(r - 2, y + 2, r, b, last);
            }

            ItemStack shown = host.picture(face);
            g.renderItem(shown, x + 4, y + 4);

            // In front of the item.
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            if (side != null && !host.takes(side, false) && !host.takes(side, true))
                g.fill(x + 2, y + 2, r - 2, b - 2, t.dark ? 0x90202028 : 0x80606478);
            if (side != null && side == host.outputs().mounted()) {
                // Where it sits: what has no face of its own ends up here.
                g.fill(x + 3, y + 3, x + 8, y + 8, 0xFF101114);
                g.fill(x + 4, y + 4, x + 7, y + 7, 0xFFFF994D);
            }
            if (broken(tags)) {
                g.fill(r - 8, y + 3, r - 3, y + 11, 0xFF101114);
                g.fill(r - 6, y + 4, r - 5, y + 8, 0xFFFF5555);
                g.fill(r - 6, y + 9, r - 5, y + 10, 0xFFFF5555);
            }
            if (!tags.isEmpty()) {
                String sign = all(face) ? text("all").getString() : tags.getFirst().sign + (tags.size() > 1 ? "+" : "");
                int w = font.width(sign);
                g.fill(r - w - 3, b - 11, r - 2, b - 2, 0xFF101114);
                g.drawString(font, sign, r - w - 2, b - 10, all(face) ? ALL : tags.getFirst().color, false);
            }
            if (isHovered())
                g.fill(x + 1, y + 1, r - 1, b - 1, 0x30FFFFFF);
            g.pose().popPose();
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput out) {
            defaultButtonNarrationText(out);
        }
    }

    // ---- hooks for client/dev/MagnetCheck ----

    /** The signs on a face, such as "1 O XP". */
    String devOn(Dest face) {
        return String.join(" ", on(face).stream().map(Tag::sign).toList());
    }
}
