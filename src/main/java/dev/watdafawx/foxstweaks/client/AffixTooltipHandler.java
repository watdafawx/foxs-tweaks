package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import com.mojang.datafixers.util.Either;
import dev.watdafawx.foxstweaks.client.compat.ApothicTooltip;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import org.joml.Vector2ic;

import java.util.ArrayList;
import java.util.List;

/**
 * Draws a second tooltip beside the main one listing an item's Apotheosis sockets and affixes,
 * while {@link FoxsTweaksKeys#SHOW_AFFIX_INFO} is held. The main tooltip is never modified.
 *
 * <p>Apotheosis hides affix-granted attribute lines from the normal tooltip (through
 * {@code GatherSkippedAttributeTooltipsEvent}) because it renders its own affix block instead, and
 * that block is easy to miss. Rather than fight over the same tooltip, this puts the information in
 * its own panel next to it.
 *
 * <p>This applies to any item with affixes or sockets, from any mod - there is no relic check.
 */
@EventBusSubscriber(modid = FoxsTweaks.MODID, value = Dist.CLIENT)
public class AffixTooltipHandler {
    /** Gap between the main tooltip and the panel. */
    private static final int GAP = 8;

    /** The default tooltip positioner offsets by (+12, -12) from the position handed to it. */
    private static final int POSITIONER_X_OFFSET = 12;
    private static final int POSITIONER_Y_OFFSET = 12;

    /**
     * Roughly the border and padding vanilla draws around tooltip content, plus slack for the
     * decorative rarity-tier border Apotheosis draws outside that content box (the ornate corners
     * on a mythic/ancient item's tooltip). {@code mainWidth}/{@code mainHeight} below only measure
     * the plain content box, so without this slack a rarity border can still visually touch the
     * panel even though the boxes themselves do not overlap.
     */
    private static final int FRAME = 14;

    /** Closest the panel's text comes to the screen edge. */
    private static final int EDGE = 6;

    /** Narrower than this a wrapped panel is a column of single words, so it goes below or above instead. */
    private static final int MIN_WRAP = 120;

    /** Left edge, width, screen width, top, height and screen height of the last panel drawn, for the dev check. */
    public static int[] lastPanel;

    /** Elements the last panel was measured with, and how many reached the tooltip, for the dev check: they must be equal. */
    public static int devMeasuredLines, devDrawnLines;

    /**
     * Drawing a tooltip fires this same event again, so without this the first hover would recurse
     * until the stack overflows.
     */
    private static boolean rendering;

    private static Boolean apotheosisLoaded;

    @SubscribeEvent
    public static void onRenderTooltipPre(RenderTooltipEvent.Pre event) {
        if (rendering || !Config.AFFIX_TOOLTIP_PANEL.get() || !isApotheosisLoaded() || !FoxsTweaksKeys.isShowAffixInfoHeld())
            return;

        ItemStack stack = event.getItemStack();

        if ((stack == null || stack.isEmpty()) && Config.CURIOS_TOOLTIP_WORKAROUND.get())
            stack = recoverHoveredStack();

        if (stack == null || stack.isEmpty() || !ApothicTooltip.hasInfo(stack))
            return;

        var elements = ApothicTooltip.build(stack);

        if (elements.isEmpty())
            return;

        Font font = event.getFont();
        List<ClientTooltipComponent> components = event.getComponents();

        // Reproduce vanilla's own measurement and positioning (GuiGraphics#renderTooltipInternal),
        // using the very positioner it is about to use, so the panel lands against the real edge of
        // the tooltip rather than an estimate of it. NeoForge exposes no post-render tooltip event
        // in 1.21.1, so this is the only way to know the final geometry without a mixin.
        int mainWidth = 0;
        int mainHeight = components.size() == 1 ? -2 : 0;

        for (ClientTooltipComponent component : components) {
            mainWidth = Math.max(mainWidth, component.getWidth(font));
            mainHeight += component.getHeight();
        }

        Vector2ic anchor = event.getTooltipPositioner().positionTooltip(
                event.getScreenWidth(), event.getScreenHeight(),
                event.getX(), event.getY(),
                mainWidth, mainHeight);

        Panel panel = fit(event, elements, anchor, mainWidth, mainHeight);

        lastPanel = new int[]{panel.x, panel.drawnWidth(font), event.getScreenWidth(), panel.y, panel.drawnHeight(font), event.getScreenHeight()};
        draw(event, panel, stack);
    }

    /** Where the panel goes and how much smaller than the GUI scale it is drawn. */
    private record Panel(List<Either<FormattedText, TooltipComponent>> elements, int x, int y, float scale) {
        int drawnWidth(Font font) {
            return Math.round(ApothicTooltip.width(font, this.elements) * this.scale);
        }

        int drawnHeight(Font font) {
            return Math.round(ApothicTooltip.height(font, this.elements) * this.scale);
        }
    }

    /**
     * The biggest panel that fits. An item with very many affixes is taller than the screen at a large GUI scale, so
     * the panel then goes down in whole screen pixels per GUI pixel, which keeps the font sharp. What does not fit
     * even at the smallest size is cut, and the last line says how much is missing.
     */
    private static Panel fit(RenderTooltipEvent.Pre event, List<Either<FormattedText, TooltipComponent>> elements,
                             Vector2ic anchor, int mainWidth, int mainHeight) {
        Font font = event.getFont();
        int gui = Math.max(1, (int) Minecraft.getInstance().getWindow().getGuiScale());
        int room = event.getScreenHeight() - 2 * EDGE;
        Panel overlapping = null;
        Panel panel = null;

        for (int pixels = gui; pixels >= 1; pixels--) {
            panel = place(event, elements, anchor, mainWidth, mainHeight, pixels / (float) gui);

            if (panel.drawnHeight(font) > room)
                continue;

            boolean beside = panel.x >= anchor.x() + mainWidth || panel.x + panel.drawnWidth(font) <= anchor.x();
            boolean clear = beside || panel.y >= anchor.y() + mainHeight || panel.y + panel.drawnHeight(font) <= anchor.y();

            if (clear)
                return panel;

            if (overlapping == null)
                overlapping = panel;
        }

        // Nothing leaves the main tooltip free: cover part of it at the most readable size.
        if (overlapping != null)
            return overlapping;

        var kept = new ArrayList<>(panel.elements);
        int cut = 0;

        while (kept.size() > 1 && (ApothicTooltip.height(font, kept) + 10) * panel.scale > room) {
            kept.removeLast();
            cut++;
        }

        kept.add(Either.left(Component.translatable("foxstweaks.affix_panel.more", cut).withStyle(ChatFormatting.GRAY)));
        return new Panel(kept, panel.x, EDGE, panel.scale);
    }

    /** Beside the main tooltip, or below or above it when both sides are too narrow to read, at one size. */
    private static Panel place(RenderTooltipEvent.Pre event, List<Either<FormattedText, TooltipComponent>> elements,
                               Vector2ic anchor, int mainWidth, int mainHeight, float scale) {
        Font font = event.getFont();
        int screenWidth = event.getScreenWidth();
        int width = Math.round(ApothicTooltip.width(font, elements) * scale);
        int x = anchor.x() + mainWidth + GAP;
        int y = anchor.y();
        int right = screenWidth - FRAME - x;
        int left = anchor.x() - FRAME - GAP - EDGE;

        // Flip to the left of the main tooltip rather than letting the positioner shove the panel
        // back inside the screen, where it would land on top of the tooltip it belongs to. When it fits
        // on neither side, wrap it into the wider one; when both are too narrow to read, go below or above.
        if (width > right) {
            if (width > left && Math.max(left, right) < MIN_WRAP * scale) {
                elements = wrap(font, elements, screenWidth - 2 * FRAME, scale, screenWidth);
                width = Math.round(ApothicTooltip.width(font, elements) * scale);
                int height = Math.round(ApothicTooltip.height(font, elements) * scale);
                int below = y + mainHeight + FRAME;

                x = Math.max(EDGE, Math.min(anchor.x(), screenWidth - width - FRAME));
                y = below + height + EDGE <= event.getScreenHeight() ? below : y - height - FRAME;
            } else {
                if (width > left) {
                    elements = wrap(font, elements, Math.max(left, right), scale, screenWidth);
                    width = Math.round(ApothicTooltip.width(font, elements) * scale);
                }

                if (width > right)
                    x = anchor.x() - width - FRAME - GAP;
            }
        }

        int height = Math.round(ApothicTooltip.height(font, elements) * scale);

        return new Panel(elements, x, Math.max(EDGE, Math.min(y, event.getScreenHeight() - height - EDGE)), scale);
    }

    /** Wraps to {@code room} on the screen. Never wider than the screen unscaled, or NeoForge would wrap the lines again. */
    private static List<Either<FormattedText, TooltipComponent>> wrap(Font font, List<Either<FormattedText, TooltipComponent>> elements,
                                                                     int room, float scale, int screenWidth) {
        return ApothicTooltip.wrap(font, elements, Math.min((int) (room / scale), screenWidth - 2 * FRAME));
    }

    private static void draw(RenderTooltipEvent.Pre event, Panel panel, ItemStack stack) {
        var graphics = event.getGraphics();
        // The positioner works in unscaled pixels and pushes a panel taller than the screen up by this much.
        int pushed = Math.max(0, ApothicTooltip.height(event.getFont(), panel.elements) + 3 - event.getScreenHeight());

        devMeasuredLines = panel.elements.size();
        rendering = true;
        graphics.pose().pushPose();

        try {
            if (panel.scale == 1F) {
                graphics.renderComponentTooltipFromElements(event.getFont(), panel.elements,
                        panel.x - POSITIONER_X_OFFSET, panel.y + POSITIONER_Y_OFFSET, stack);
            } else {
                graphics.pose().translate(panel.x, panel.y + pushed * panel.scale, 0);
                graphics.pose().scale(panel.scale, panel.scale, 1);
                graphics.renderComponentTooltipFromElements(event.getFont(), panel.elements,
                        -POSITIONER_X_OFFSET, POSITIONER_Y_OFFSET, stack);
            }
        } finally {
            graphics.pose().popPose();
            rendering = false;
        }
    }

    /**
     * A disabled affix (see {@code compat.ApothicAffixToggle}) is actually removed from Apotheosis'
     * own affix component, so it disappears from the item's normal tooltip entirely - not just from
     * this panel. Appends the same red X lines {@link ApothicTooltip#disabledAffixLines} builds for
     * the panel to the real tooltip too, unconditionally (no key needed), so a disabled affix still
     * reads as "present but off" rather than vanishing outright.
     */
    // LOWEST: after Apotheosis' own GatherComponents listener has swapped its marker lines for
    // components, so the list we splice into and index into is the one that actually gets drawn.
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onGatherComponents(RenderTooltipEvent.GatherComponents event) {
        ItemStack stack = event.getItemStack();

        // The panel lists its disabled affixes itself, and counted its height without a second copy of them.
        if (stack.isEmpty() || rendering) {
            if (rendering)
                devDrawnLines = event.getTooltipElements().size();

            return;
        }

        List<Either<FormattedText, TooltipComponent>> elements = event.getTooltipElements();

        if (Config.AFFIX_TOGGLE_GUI.get() && isApotheosisLoaded())
            ApothicTooltip.insertDisabledLines(stack, elements);
    }

    private static boolean isApotheosisLoaded() {
        if (apotheosisLoaded == null)
            apotheosisLoaded = ModList.get().isLoaded(FoxsTweaks.APOTHEOSIS);

        return apotheosisLoaded;
    }

    /**
     * Some screens forget to pass the hovered {@link ItemStack} into their {@code GuiGraphics}
     * tooltip call, which leaves {@link RenderTooltipEvent.Pre#getItemStack()} empty even though a
     * real item is being hovered. Curios' own inventory screen does this for every populated curio
     * slot - {@code CuriosScreen#renderTooltip} calls the {@code GuiGraphics#renderTooltip} overload
     * that takes no stack, instead of the one vanilla's own {@link AbstractContainerScreen} uses
     * (TheIllusiveC4/Curios#536) - so this panel would otherwise never appear there.
     *
     * <p>Reads the generic {@link AbstractContainerScreen#hoveredSlot} field (widened by the access
     * transformer) rather than anything Curios-specific, so it fixes any screen with the same bug,
     * not just Curios', and needs no reference to a Curios type. It cannot recover Apotheosis' own
     * tooltip content, which reads the same broken event from Apotheosis' own code.
     */
    private static ItemStack recoverHoveredStack() {
        if (Minecraft.getInstance().screen instanceof AbstractContainerScreen<?> screen && screen.hoveredSlot != null)
            return screen.hoveredSlot.getItem();

        return ItemStack.EMPTY;
    }
}
