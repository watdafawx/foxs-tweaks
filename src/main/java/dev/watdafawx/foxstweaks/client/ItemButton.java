package dev.watdafawx.foxstweaks.client;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitCheckbox;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;

/**
 * An 18 px high button that shows a small picture instead of its label, as tech mods do, or a tick box with a short name
 * for a setting ({@link #tick}). The label is what the narrator reads and the first line of the tooltip, which every such
 * button must have ({@link #explain}). A switch is lit while on.
 */
class ItemButton extends KitButton {
    static final int SIZE = 18, ICON = 12, TAB = 20;
    private static final ResourceLocation SHEET = ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "textures/gui/filter_icons.png");

    /** A {@value #ICON} px square picture. */
    interface Art {
        void draw(GuiGraphics g, int x, int y, int color);

        default Art under(Art over) {
            return (g, x, y, color) -> {
                draw(g, x, y, color);
                g.pose().pushPose();
                // In front of an item.
                g.pose().translate(0, 0, 200);
                over.draw(g, x, y, color);
                g.pose().popPose();
            };
        }
    }

    /** The columns of filter_icons.png, which tools/filter-icons/make.py draws. */
    enum Icon implements Art {
        OUT, OUT_BROKEN, OFF, GROUND;

        @Override
        public void draw(GuiGraphics g, int x, int y, int color) {
            g.blit(SHEET, x, y, ordinal() * ICON, 0, ICON, ICON, values().length * ICON, ICON);
        }
    }

    /** The item at its own 16 px, so that no pixel of it is scaled: around the {@value #ICON} px and one lower. */
    static Art item(ItemStack stack) {
        return (g, x, y, color) -> g.renderItem(stack, x - 2, y - 1);
    }

    /** A 16 px picture of the block atlas, moved up by that much: a torch stands on the bottom of its texture. */
    static Art sprite(String name, int up) {
        return (g, x, y, color) -> g.blit(x - 2, y - 1 - up, 0, 16, 16, Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS)
                .apply(ResourceLocation.withDefaultNamespace(name)));
    }

    /** A short word where no picture says it; the button must be wide enough. */
    static Art word(Component text) {
        return (g, x, y, color) -> {
            var font = Minecraft.getInstance().font;
            g.drawString(font, text, x + (ICON - font.width(text) + 1) / 2, y + 2, color, false);
        };
    }

    /** A sign such as # in the colour of a label. */
    static Art glyph(String text) {
        return (g, x, y, color) -> {
            var font = Minecraft.getInstance().font;
            g.drawString(font, text, x + (ICON - font.width(text) + 1) / 2, y + (text.equals("*") ? 4 : 2), color, false);
        };
    }

    /** A white picture of textures/gui/magnet_blocker in the colour of a label: the middle of its 16 px. */
    static Art mono(String name) {
        ResourceLocation at = ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "textures/gui/magnet_blocker/" + name + ".png");
        return (g, x, y, color) -> {
            g.setColor((color >> 16 & 255) / 255F, (color >> 8 & 255) / 255F, (color & 255) / 255F, 1);
            g.blit(at, x, y, 2, 2, ICON, ICON, 16, 16);
            g.setColor(1, 1, 1, 1);
        };
    }

    /** A few digits in the lower right corner, as a stack's count. */
    static Art corner(String text) {
        return (g, x, y, color) -> {
            var font = Minecraft.getInstance().font;
            g.pose().pushPose();
            g.pose().translate(x + ICON + 1, y + ICON - 4, 0);
            g.pose().scale(0.67F, 0.67F, 1.0F);
            g.drawString(font, text, -font.width(text), 0, 0xFFFFFFFF, true);
            g.pose().popPose();
        };
    }

    /** What a window is titled: the button under the mouse, as pictures cannot say it, else {@code open}. */
    static Component titled(net.minecraft.client.gui.screens.Screen screen, Component open) {
        for (var child : screen.children())
            if (child instanceof ItemButton b && b.visible && b.isHovered())
                return b.getMessage();

        return open;
    }

    private final Art art;
    private @Nullable BooleanSupplier on, lit;
    private @Nullable Supplier<Component> tip;
    /** A short name beside the picture; the whole width is the button then. */
    private @Nullable Component label;
    /** Drawn as a tick box rather than a key. */
    private boolean box;

    ItemButton(Supplier<GuiKitTheme> theme, int x, int y, int w, Art art, Component name, Runnable press) {
        super(theme, x, y, w, SIZE, name, b -> press.run());
        this.art = art;
    }

    /** Named by a language key, explained by the same key with {@code .tip}. */
    ItemButton(Supplier<GuiKitTheme> theme, int x, int y, Art art, String key, Runnable press) {
        this(theme, x, y, SIZE, art, Component.translatable(key), press);
        if (I18n.exists(key + ".tip"))
            explain(() -> Component.translatable(key + ".tip"));
        else
            explain(null);
    }

    /** What the button does, under its name. */
    ItemButton explain(@Nullable Supplier<Component> tip) {
        this.tip = tip;
        refresh();
        return this;
    }

    ItemButton toggles(BooleanSupplier on) {
        this.on = on;
        refresh();
        return this;
    }

    /** Lit while that holds, for a choice rather than a switch. */
    ItemButton litWhile(BooleanSupplier lit) {
        this.lit = lit;
        return this;
    }

    /** Writes a short name to the right of the picture, up to the button's width. */
    ItemButton label(Component label) {
        this.label = label;
        return this;
    }

    /** A setting: a tick box with a short name, over that width. */
    ItemButton tick(Component label, int width) {
        box = true;
        setWidth(width);
        return label(label);
    }

    /** One of the window's tabs, tall enough for a whole item. */
    ItemButton tab(boolean open) {
        setHeight(TAB);
        setSelected(open);
        return this;
    }

    /** For client/dev/MagnetCheck: whether the short name does not fit. */
    boolean devLabelCut() {
        return label != null && Minecraft.getInstance().font.width(label) > width - SIZE - 2;
    }

    /** Writes the tooltip anew: name, on or off, explanation. */
    void refresh() {
        MutableComponent text = Component.empty().append(getMessage());
        if (on != null)
            text.append(": ").append(Component.translatable(on.getAsBoolean() ? "options.on" : "options.off")
                    .withStyle(on.getAsBoolean() ? ChatFormatting.GREEN : ChatFormatting.RED));
        if (tip != null)
            text.append("\n").append(Component.empty().append(tip.get()).withStyle(ChatFormatting.GRAY));
        setTooltip(Tooltip.create(text));
    }

    @Override
    public void onPress() {
        super.onPress();
        refresh();
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (on != null)
            setSelected(on.getAsBoolean());
        else if (lit != null)
            setSelected(lit.getAsBoolean());
        // Only the key is drawn as a button, the name beside it belongs to it all the same.
        int whole = width;
        width = label == null ? whole : SIZE;
        if (box)
            KitCheckbox.paint(g, theme(), getX() + 2, getY() + 2, on != null && on.getAsBoolean(), isHot(this), active);
        else
            super.renderWidget(g, mouseX, mouseY, partialTick);
        if (!active && !box) {
            // The kit's disabled key is as bright as the window, and the picture on it would stay in full colour.
            g.pose().pushPose();
            g.pose().translate(0, 0, 250);
            g.fill(getX(), getY(), getX() + width, getY() + height, theme().dark ? 0xA0202028 : 0x90606478);
            g.pose().popPose();
        }
        width = whole;

        if (label != null)
            GuiKitTheme.drawClippedText(g, Minecraft.getInstance().font, label, getX() + SIZE + 2, getX() + width, getY() + 5,
                    active && (on == null || on.getAsBoolean()) ? theme().text : theme().muted, false);
    }

    @Override
    protected void renderLabel(GuiGraphics g, int color, int yOff) {
        art.draw(g, getX() + (width - ICON) / 2, getY() + 3 + yOff, color);
    }
}
