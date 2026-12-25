package dev.watdafawx.foxstweaks.client.tagpattern;

import appeng.client.gui.me.items.PatternEncodingTermScreen;
import appeng.menu.SlotSemantics;
import appeng.menu.me.items.PatternEncodingTermMenu;
import appeng.parts.encoding.EncodingMode;
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.tagpattern.TagPatternRule;
import dev.watdafawx.foxstweaks.tagpattern.TagPatterns;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The "#" button under AE2's little buttons in the pattern encoding terminal: encodes the grid as the arrow would, then
 * opens the Tag Pattern editor on the result.
 */
final class TagPatternTerminal {
    /** The server needs a moment to put the pattern in its slot; after this long it is not coming. */
    private static final int SETTLE = 5, GIVE_UP = 40;

    private static PatternEncodingTermScreen<?> pending;
    private static TagPatternRule previous;
    private static int waited;
    private static Hash button;

    private TagPatternTerminal() {
    }

    static void init() {
        NeoForge.EVENT_BUS.addListener(TagPatternTerminal::onInit);
        NeoForge.EVENT_BUS.addListener(TagPatternTerminal::onRender);
        NeoForge.EVENT_BUS.addListener(TagPatternTerminal::onTick);
    }

    private static void onInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof PatternEncodingTermScreen<?> screen))
            return;

        button = new Hash(() -> encode(screen));
        button.setTooltip(Tooltip.create(Component.translatable("foxstweaks.tagpattern.button")
                .append(CommonComponents.NEW_LINE)
                .append(Component.translatable("foxstweaks.tagpattern.button.tip"))));
        place(screen);
        event.addListener(button);
    }

    /** The mode can change at any time, and each mode has its little buttons somewhere else. */
    private static void onRender(ScreenEvent.Render.Pre event) {
        if (button != null && event.getScreen() instanceof PatternEncodingTermScreen<?> screen)
            place(screen);
    }

    private static void place(PatternEncodingTermScreen<?> screen) {
        var mode = screen.getMenu().getMode();
        button.visible = mode == EncodingMode.CRAFTING || mode == EncodingMode.PROCESSING;
        // Under AE2's "clear" button, by the offsets of its screen files.
        button.setPosition(screen.getGuiLeft() + (mode == EncodingMode.CRAFTING ? 70 : 79),
                screen.getGuiTop() + screen.getYSize() - 149);
    }

    private static ItemStack encoded(PatternEncodingTermMenu menu) {
        var slots = menu.getSlots(SlotSemantics.ENCODED_PATTERN);
        return slots.isEmpty() ? ItemStack.EMPTY : slots.getFirst().getItem();
    }

    private static void encode(PatternEncodingTermScreen<?> screen) {
        previous = encoded(screen.getMenu()).get(FoxsTweaksComponents.TAG_PATTERN);
        screen.getMenu().encode();
        pending = screen;
        waited = 0;
    }

    private static void onTick(ClientTickEvent.Post event) {
        if (pending == null)
            return;

        var mc = Minecraft.getInstance();

        if (mc.screen != pending || ++waited > GIVE_UP) {
            pending = null;
            return;
        }

        var menu = pending.getMenu();

        if (waited < SETTLE || !TagPatternClient.editable(encoded(menu)))
            return;

        pending = null;
        mc.pushGuiLayer(new TagPatternScreen(() -> encoded(menu),
                rule -> PacketDistributor.sendToServer(new TagPatterns.Save(menu.containerId, false, rule)), previous));
    }

    /** The size and look of AE2's half-size buttons. */
    private static final class Hash extends AbstractButton {
        private final Runnable press;

        Hash(Runnable press) {
            super(0, 0, 8, 8, Component.literal("#"));
            this.press = press;
        }

        @Override
        public void onPress() {
            press.run();
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
            g.fill(getX(), getY(), getX() + 8, getY() + 8, isHoveredOrFocused() ? 0xFF6B7284 : 0xFF17181D);
            g.pose().pushPose();
            g.pose().translate(getX() + 1.5f, getY() + 0.5f, 0);
            g.pose().scale(0.875f, 0.875f, 1);
            g.drawString(Minecraft.getInstance().font, "#", 0, 0, 0xFF7FD4FF, false);
            g.pose().popPose();
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }
}
