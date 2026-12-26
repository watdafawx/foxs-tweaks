package dev.watdafawx.foxstweaks.client.tagpattern;

import appeng.client.gui.me.items.PatternEncodingTermScreen;
import appeng.menu.SlotSemantics;
import appeng.menu.me.items.PatternEncodingTermMenu;
import appeng.parts.encoding.EncodingMode;
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.tagpattern.TagPatternRule;
import dev.watdafawx.foxstweaks.tagpattern.TagPatterns;
import java.util.List;
import com.mojang.logging.LogUtils;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import org.jetbrains.annotations.Nullable;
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
 * The "#" button under the little buttons of a pattern encoding panel (AE2's terminals, and WCWT's all-in-one one):
 * encodes the grid as the arrow would, then opens the Tag Pattern editor on the result.
 */
final class TagPatternTerminal {
    /** The server needs a moment to put the pattern in its slot; after this long it is not coming. */
    private static final int SETTLE = 5, GIVE_UP = 40;
    /** Reached by name: nothing here may load a WCWT class. */
    private static final String WCWT = "com.lhy.wcwt.client.WirelessComprehensiveWorkTerminalScreen";

    private static AbstractContainerScreen<?> pending;
    private static TagPatternRule previous;
    /** What each slot held before encoding: WCWT puts a new pattern in whichever cache slot is free. */
    private static List<ItemStack> before;
    private static int waited;
    private static Hash button;

    private TagPatternTerminal() {
    }

    static void init() {
        NeoForge.EVENT_BUS.addListener(TagPatternTerminal::onInit);
        NeoForge.EVENT_BUS.addListener(TagPatternTerminal::onRender);
        NeoForge.EVENT_BUS.addListener(TagPatternTerminal::onTick);
    }

    private static boolean wcwt(Screen screen) {
        return screen.getClass().getName().equals(WCWT);
    }

    private static void onInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen)
                || !(screen instanceof PatternEncodingTermScreen<?> || wcwt(screen)))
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
        if (button != null && event.getScreen() instanceof AbstractContainerScreen<?> screen)
            place(screen);
    }

    private static void place(AbstractContainerScreen<?> screen) {
        if (screen instanceof PatternEncodingTermScreen<?> term) {
            var mode = term.getMenu().getMode();
            button.visible = usable(mode);
            // Under AE2's "clear" button, by the offsets of its screen files.
            button.setPosition(screen.getGuiLeft() + (mode == EncodingMode.CRAFTING ? 70 : 79),
                    screen.getGuiTop() + screen.getYSize() - 149);
        } else if (wcwt(screen)) {
            // WCWT moves its panel about, so go by where its own "clear" button is.
            button.visible = false;

            if (field(screen, "clearPatternEncodingButton") instanceof AbstractWidget clear && clear.visible
                    && usable((EncodingMode) call(screen.getMenu(), "getPatternEncodingMode"))) {
                button.visible = true;
                button.setPosition(clear.getX(), clear.getY() + clear.getHeight() + 1);
            }
        }
    }

    private static boolean usable(EncodingMode mode) {
        return mode == EncodingMode.CRAFTING || mode == EncodingMode.PROCESSING;
    }

    private static int encodedSlot(AbstractContainerMenu menu) {
        if (menu instanceof PatternEncodingTermMenu term) {
            var slots = term.getSlots(SlotSemantics.ENCODED_PATTERN);
            return slots.isEmpty() ? -1 : menu.slots.indexOf(slots.getFirst());
        }

        return menu.slots.indexOf((Slot) call(menu, "getEncodedPatternSlot"));
    }

    private static ItemStack item(AbstractContainerMenu menu, int slot) {
        return slot < 0 ? ItemStack.EMPTY : menu.slots.get(slot).getItem();
    }

    private static void encode(AbstractContainerScreen<?> screen) {
        var menu = screen.getMenu();
        previous = item(menu, encodedSlot(menu)).get(FoxsTweaksComponents.TAG_PATTERN);
        before = menu.slots.stream().map(s -> s.getItem().copy()).toList();

        if (menu instanceof PatternEncodingTermMenu term) {
            term.encode();
        } else {
            var mode = (EncodingMode) call(menu, "getPatternEncodingMode");

            // The two "false": no auto upload to a provider, which would take the pattern away before it has a rule.
            try {
                menu.getClass().getMethod("encodePattern", EncodingMode.class, boolean.class, String.class, boolean.class)
                        .invoke(menu, mode, false, "", false);
            } catch (ReflectiveOperationException e) {
                LogUtils.getLogger().error("Could not encode in WCWT", e);
                return;
            }
        }

        pending = screen;
        waited = 0;
    }

    /** The encode slot, else whichever empty slot a pattern turned up in. */
    private static int newPattern(AbstractContainerMenu menu) {
        for (int i = 0; i < Math.min(before.size(), menu.slots.size()); i++)
            if (before.get(i).isEmpty() && TagPatternClient.editable(menu.slots.get(i).getItem()))
                return i;

        int encoded = encodedSlot(menu);
        return TagPatternClient.editable(item(menu, encoded)) ? encoded : -1;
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

        if (waited < SETTLE)
            return;

        int slot = newPattern(menu);

        if (slot < 0)
            return;

        pending = null;
        mc.pushGuiLayer(new TagPatternScreen(() -> item(menu, slot),
                rule -> PacketDistributor.sendToServer(new TagPatterns.Save(menu.containerId, slot, rule)), previous));
    }

    private static Object call(Object target, String method) {
        try {
            return target.getClass().getMethod(method).invoke(target);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("WCWT changed: " + method, e);
        }
    }

    @Nullable
    private static Object field(Object target, String name) {
        try {
            var field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException e) {
            return null;
        }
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
