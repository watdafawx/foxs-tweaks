package dev.watdafawx.foxstweaks.client.quantum;

import java.util.ArrayList;
import java.util.List;

import appeng.api.client.AEKeyRendering;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AmountFormat;
import appeng.client.gui.me.common.StackSizeRenderer;
import dev.watdafawx.foxstweaks.quantum.CrafterStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import org.jetbrains.annotations.Nullable;

/**
 * A pattern's tooltip below its name: the slot's lamps beside the state, then its ingredients. The name stays a line of vanilla's, for mods
 * that look for one. Numbers as in the approved mock (art/quantum-crafter/rack), whose y counts from the name.
 */
public final class QuantumTooltip implements ClientTooltipComponent {
    static final int BACKGROUND = 0xFF17111F;
    private static final int CELL = 0xFF231B30, NAME = 0xFFE8E8EC, MUTED = 0xFFB4B5C0, DIM = 0xFF8B8C98, SHADOW = 0xFF2A2433;
    /** Vanilla puts what follows the first line so far below it, of which it counts only the line itself. */
    private static final int BELOW_NAME = 12, NAME_HEIGHT = 10;
    private static final int ROW = 18, SMALL = 11, LINES = 5, ACROSS = 9;
    /** From one icon to the next: wider than a slot, or a long count runs into its neighbour's. */
    private static final int PITCH = 20;

    /** What the event carries. */
    public record Content(Component name, CrafterStatus status) implements TooltipComponent {
        /** For checks: all it says. */
        public String describe() {
            return new QuantumTooltip(this).describe();
        }
    }

    /** An ingredient. The line under it is only drawn with a need. */
    private record Row(AEKey icon, Component name, String amount, long have, long need) {
    }

    private final Content content;
    final RackLook look;
    private final Component headline;
    private final List<Row> rows = new ArrayList<>();
    /** What one craft takes, as icons side by side. */
    private final List<CrafterStatus.Item> uses;
    @Nullable
    private Component more, again, foot;

    QuantumTooltip(Content content) {
        this.content = content;
        var status = content.status;
        var items = status.items();
        look = RackLook.of(status.state());
        uses = status.state() == CrafterStatus.State.CRAFTING ? items : List.of();
        headline = text(switch (status.state()) {
            case NO_RECIPE, MISSING -> "no_recipe";
            default -> status.state().name().toLowerCase(java.util.Locale.ROOT);
        });

        switch (status.state()) {
            case WAITING -> {
                items.stream().limit(LINES).forEach(item -> rows.add(new Row(item.what(), item.what().getDisplayName(), number(item.what(), item.a()), 0, 0)));
                foot = text("carries_on");
            }
            case NO_RECIPE -> {
                items.stream().limit(LINES).forEach(item -> rows.add(progress(item, item.what().getDisplayName())));
                foot = text("enough");
            }
            case MISSING -> {
                rows.add(progress(items.getFirst(), items.getFirst().what().getDisplayName()));
                foot = text("needed_for", items.getLast().what().getDisplayName());
            }
            case LOOP -> rows.add(progress(items.getFirst(), items.getFirst().what().getDisplayName()));
            case MINIMUM -> {
                rows.add(progress(items.getFirst(), items.getFirst().what().getDisplayName()));
                var kept = items.getLast();
                rows.add(new Row(kept.what(), kept.what().getDisplayName(), text("keep", number(kept.what(), kept.a())).getString(), 0, 0));
            }
            case NO_CPU, STOPPED -> again = text("again", status.a());
            case LIMIT -> rows.add(progress(items.getFirst(), text("in_stock")));
            default -> {
            }
        }

        if (uses.isEmpty() && items.size() > LINES)
            more = text("more", items.size() - LINES);
    }

    private static Row progress(CrafterStatus.Item item, Component name) {
        return new Row(item.what(), name, number(item.what(), item.a()) + " / " + number(item.what(), item.b()), item.a(), item.b());
    }

    private static String number(AEKey what, long amount) {
        return what instanceof AEItemKey ? Long.toString(amount) : what.formatAmount(amount, AmountFormat.FULL);
    }

    private static Component text(String key, Object... with) {
        return Component.translatable("foxstweaks.quantum." + key, with);
    }

    private String describe() {
        var all = new ArrayList<String>();
        all.add(content.name.getString());
        all.add(headline.getString());
        rows.forEach(row -> all.add(row.name.getString() + " " + row.amount));
        uses.forEach(use -> all.add(number(use.what(), use.a()) + " " + use.what().getDisplayName().getString()));

        for (var line : new Component[] {more, again, foot})
            if (line != null)
                all.add(line.getString());

        return String.join("|", all);
    }

    /** From the name's first pixel to the last one of the content. */
    private int height() {
        var height = 23 + rows.size() * ROW + icons();

        for (var line : new Component[] {more, again, foot})
            if (line != null)
                height += SMALL;

        return height;
    }

    /** How high the icons of {@link #uses} are. */
    private int icons() {
        return uses.isEmpty() ? 0 : (uses.size() + ACROSS - 1) / ACROSS * ROW + 1;
    }

    @Override
    public int getHeight() {
        return height() - NAME_HEIGHT;
    }

    @Override
    public int getWidth(Font font) {
        var width = Math.max(font.width(content.name), 19 + font.width(headline));
        width = Math.max(width, Math.min(uses.size(), ACROSS) * PITCH - (PITCH - ROW + 1));

        for (var row : rows)
            width = Math.max(width, 20 + font.width(row.name) + 10 + font.width(row.amount));

        for (var line : new Component[] {more, again, foot})
            if (line != null)
                width = Math.max(width, font.width(line) - 1);

        return width;
    }

    @Override
    public void renderImage(Font font, int x, int below, GuiGraphics graphics) {
        var t = QuantumCrafterClient.clock.getAsLong();
        int width = getWidth(font), height = height(), top = below - BELOW_NAME;

        // Vanilla lets the sides run from the upper colour to the lower one.
        graphics.fill(x - 3, top - 2, x - 2, top + height + 2, look.lo);
        graphics.fill(x + width + 2, top - 2, x + width + 3, top + height + 2, look.lo);

        for (var i = 0; i < RackLook.LAMPS; i++) {
            var colour = look.lamp(i, t, content.status);

            if (colour != 0)
                graphics.fill(x + i * 3, top + 13, x + i * 3 + 2, top + 16, colour);
        }

        graphics.drawString(font, headline, x + 20, top + 12, SHADOW, false);
        graphics.drawString(font, headline, x + 19, top + 11, look.text, false);
        var y = top + 22;

        for (var row : rows) {
            graphics.fill(x, y, x + width, y + ROW - 1, CELL);
            AEKeyRendering.drawInGui(Minecraft.getInstance(), graphics, x, y, row.icon);
            graphics.drawString(font, row.name, x + 20, y + 4, NAME, false);
            graphics.drawString(font, row.amount, x + width - 1 - font.width(row.amount), y + 4, look.text, false);

            if (row.need > 0) {
                var full = width - 22;
                graphics.fill(x + 20, y + 14, x + 20 + full, y + 15, look.lo);
                graphics.fill(x + 20, y + 14, x + 20 + (int) Math.round((double) full * Math.min(row.have, row.need) / row.need), y + 15, look.mid);
            }

            y += ROW;
        }

        for (var i = 0; i < uses.size(); i++)
            use(graphics, font, uses.get(i), x + i % ACROSS * PITCH, y + i / ACROSS * ROW);

        y += icons();

        for (var line : new Component[] {more, again, foot})
            if (line != null) {
                graphics.drawString(font, line, x, y + 1, line == foot ? DIM : MUTED, false);
                y += SMALL;
            }
    }

    private static void use(GuiGraphics graphics, Font font, CrafterStatus.Item use, int x, int y) {
        graphics.fill(x, y, x + 17, y + 17, CELL);
        AEKeyRendering.drawInGui(Minecraft.getInstance(), graphics, x, y, use.what());

        if (use.what() instanceof AEItemKey && use.a() <= 1)
            return;

        var amount = use.what().formatAmount(use.a(), AmountFormat.SLOT);

        if (font.width(amount) > ROW) {
            StackSizeRenderer.renderSizeLabel(graphics, font, x, y, amount, false);
            return;
        }

        graphics.pose().pushPose();
        // Above the item.
        graphics.pose().translate(0, 0, 200);
        graphics.drawString(font, amount, x + 18 - font.width(amount), y + 9, 0xFFFFFFFF, true);
        graphics.pose().popPose();
    }
}
