package dev.watdafawx.foxstweaks.client.tagbus;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.menu.AEBaseMenu;
import appeng.menu.SlotSemantics;
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.client.TagGhostIcons;
import dev.watdafawx.foxstweaks.tag.TagExpression;
import dev.watdafawx.foxstweaks.tagcard.TagCardFilter;
import dev.watdafawx.foxstweaks.tagcard.TagCardNetwork;
import dev.watdafawx.foxstweaks.tagcard.TagCards;
import dev.watdafawx.foxstweaks.tagcard.TagOptions;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * A Tag Card on a device's own screen: the wheel over a filter slot picks what its item stands for, right-click excludes
 * it, the slot's tooltip lists the choices, and two buttons switch any/all and open the expression editor.
 */
public final class TagCardSlots {
    private static final int MATCH_X = 84, EDITOR_X = 110, BUTTON_Y = 3;
    private static final int SHOWN = 9;

    private TagCardSlots() {
    }

    public static void init() {
        TagBusClient.watchTicks();
        TagGhostIcons.icon = TagCardSlots::ghostIcon;
        NeoForge.EVENT_BUS.addListener(TagCardSlots::onInit);
        NeoForge.EVENT_BUS.addListener(TagCardSlots::onFrame);
        NeoForge.EVENT_BUS.addListener(TagCardSlots::onRender);
        NeoForge.EVENT_BUS.addListener(TagCardSlots::onScroll);
        NeoForge.EVENT_BUS.addListener(TagCardSlots::onClick);
        NeoForge.EVENT_BUS.addListener(TagCardSlots::onTooltip);
        NeoForge.EVENT_BUS.addListener((TagsUpdatedEvent e) -> ICONS.clear());
    }

    private static final long CYCLE_MS = 900;
    private static final int MAX_ICONS = 256;
    private static final Map<String, List<ItemStack>> ICONS = new HashMap<>();

    /** A filter slot standing for a tag shows everything the tag covers, one after the other. */
    private static ItemStack ghostIcon(Slot slot, ItemStack stack) {
        if (stack.isEmpty() || !(Minecraft.getInstance().screen instanceof AbstractContainerScreen<?> screen)
                || !(screen.getMenu() instanceof AEBaseMenu menu) || !menu.getSlots(SlotSemantics.CONFIG).contains(slot))
            return stack;

        var card = TagCards.cardSlot(menu);
        var pick = card == null ? null : filter(card).picks().get(key(slot).getId().toString());

        if (pick == null || pick.term().isEmpty())
            return stack;

        boolean fluid = key(slot) instanceof AEFluidKey;
        var icons = ICONS.computeIfAbsent((fluid ? "fluid " : "item ") + pick.term(), k -> matching(pick.term(), fluid));
        return icons.isEmpty() ? stack : icons.get((int) (Util.getMillis() / CYCLE_MS % icons.size()));
    }

    private static List<ItemStack> matching(String term, boolean fluid) {
        var expression = TagExpression.parse(TagExpression.storable(term));
        var keys = fluid ? BuiltInRegistries.FLUID.stream()
                .filter(f -> f.isSource(f.defaultFluidState())).map(f -> (AEKey) AEFluidKey.of(f))
                : BuiltInRegistries.ITEM.stream().filter(i -> i != Items.AIR).map(i -> (AEKey) AEItemKey.of(i));

        return keys.filter(k -> expression.eval(TagOptions.inputs(k)) == 1).limit(MAX_ICONS)
                .map(k -> k instanceof AEItemKey item ? item.toStack() : GenericStack.wrapInItemStack(k, 1)).toList();
    }

    private static TagCardFilter filter(Slot card) {
        return card.getItem().getOrDefault(FoxsTweaksComponents.TAG_CARD_FILTER, TagCardFilter.EMPTY);
    }

    /** Sends the change and shows it at once; the server's own sync follows. */
    private static void save(AbstractContainerScreen<?> screen, Slot card, TagCardFilter filter) {
        card.getItem().set(FoxsTweaksComponents.TAG_CARD_FILTER, filter);
        PacketDistributor.sendToServer(new TagCardNetwork.Installed(screen.getMenu().containerId, filter));
    }

    /** What the filter slot under the mouse holds, or null when it is not a filled filter slot. */
    private static AEKey hovered(AbstractContainerScreen<?> screen) {
        var slot = screen.getSlotUnderMouse();

        if (slot == null || !slot.hasItem() || !(screen.getMenu() instanceof AEBaseMenu menu)
                || !menu.getSlots(SlotSemantics.CONFIG).contains(slot))
            return null;

        return key(slot);
    }

    private static AEKey key(Slot slot) {
        var stack = slot.getItem();
        var wrapped = GenericStack.unwrapItemStack(stack);
        return wrapped != null ? wrapped.what() : AEItemKey.of(stack);
    }

    private static void onScroll(ScreenEvent.MouseScrolled.Pre event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen) || event.getScrollDeltaY() == 0)
            return;

        var card = TagCards.cardSlot(screen.getMenu());
        var key = card == null ? null : hovered(screen);

        if (key == null)
            return;

        var options = TagOptions.options(key);
        var id = key.getId().toString();
        var pick = filter(card).picks().get(id);
        int at = pick == null ? 0 : Math.max(0, options.indexOf(pick.term()));
        int next = Math.floorMod(at + (event.getScrollDeltaY() < 0 ? 1 : -1), options.size());
        save(screen, card, filter(card).withPick(id, new TagCardFilter.Pick(options.get(next), pick != null && pick.exclude())));
        event.setCanceled(true);
    }

    private static void onClick(ScreenEvent.MouseButtonPressed.Pre event) {
        // With something on the cursor a right-click still sets the slot, as AE2 does it.
        if (event.getButton() != 1 || !(event.getScreen() instanceof AbstractContainerScreen<?> screen)
                || !screen.getMenu().getCarried().isEmpty())
            return;

        var card = TagCards.cardSlot(screen.getMenu());
        var key = card == null ? null : hovered(screen);

        if (key == null)
            return;

        var id = key.getId().toString();
        var pick = filter(card).picks().get(id);
        save(screen, card, filter(card).withPick(id,
                new TagCardFilter.Pick(pick == null ? "" : pick.term(), pick == null || !pick.exclude())));
        event.setCanceled(true);
    }

    private static void onTooltip(ItemTooltipEvent event) {
        if (!(Minecraft.getInstance().screen instanceof AbstractContainerScreen<?> screen) || event.getEntity() == null)
            return;

        var card = TagCards.cardSlot(screen.getMenu());

        // Compared by value: AE2's ghost slots build a new stack on every read.
        if (card == null || screen.getSlotUnderMouse() == null
                || !ItemStack.matches(screen.getSlotUnderMouse().getItem(), event.getItemStack()))
            return;

        var key = hovered(screen);

        if (key == null)
            return;

        var options = TagOptions.options(key);
        var pick = filter(card).picks().get(key.getId().toString());
        int at = pick == null ? 0 : Math.max(0, options.indexOf(pick.term()));
        boolean excluded = pick != null && pick.exclude();
        // A window over long tag lists, keeping the chosen line in view.
        int from = Math.max(0, Math.min(at - SHOWN / 2, options.size() - SHOWN));
        var lines = event.getToolTip();

        if (from > 0)
            lines.add(Component.literal("  ...").withStyle(ChatFormatting.DARK_GRAY));

        for (int i = from; i < Math.min(options.size(), from + SHOWN); i++) {
            var term = options.get(i);
            Component name = term.isEmpty() ? Component.translatable("foxstweaks.tagcard.exact")
                    : term.contains("*") ? Component.translatable("foxstweaks.tagcard.allOf", term)
                    : Component.literal("#" + term);
            var mark = i != at ? "  " : excluded ? "✗ " : "▶ ";
            lines.add(Component.literal(mark).append(name)
                    .withStyle(i != at ? ChatFormatting.GRAY : excluded ? ChatFormatting.RED : ChatFormatting.GREEN));
        }

        if (from + SHOWN < options.size())
            lines.add(Component.literal("  ...").withStyle(ChatFormatting.DARK_GRAY));

        lines.add(Component.translatable("foxstweaks.tagcard.wheel").withStyle(ChatFormatting.DARK_GRAY));
    }

    private static void onFrame(ScreenEvent.Render.Pre event) {
        for (var child : event.getScreen().children())
            if (child instanceof CardButton button)
                button.refresh();
    }

    private static void onRender(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen) || !(screen.getMenu() instanceof AEBaseMenu menu))
            return;

        var card = TagCards.cardSlot(menu);

        if (card == null)
            return;

        var picks = filter(card).picks();
        var g = event.getGuiGraphics();
        var font = Minecraft.getInstance().font;

        for (var slot : menu.getSlots(SlotSemantics.CONFIG)) {
            var pick = slot.hasItem() && slot.isActive() ? picks.get(key(slot).getId().toString()) : null;

            if (pick == null)
                continue;

            var mark = (pick.exclude() ? "!" : "") + (pick.term().isEmpty() ? "" : "#");
            g.pose().pushPose();
            // Above the item (z 150-250), below the tooltip (z 400).
            g.pose().translate(0, 0, 300);
            g.drawString(font, mark, screen.getGuiLeft() + slot.x + 17 - font.width(mark),
                    screen.getGuiTop() + slot.y + 9, pick.exclude() ? 0xFFFF6060 : 0xFFFFFFFF);
            g.pose().popPose();
        }
    }

    private static void onInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen) || !(screen.getMenu() instanceof AEBaseMenu menu)
                || menu.getSlots(SlotSemantics.UPGRADE).isEmpty() || menu.getSlots(SlotSemantics.CONFIG).isEmpty())
            return;

        var match = new CardButton(screen, MATCH_X, 24, () -> {
            var card = TagCards.cardSlot(menu);

            if (card != null)
                save(screen, card, filter(card).withMatchAll(!filter(card).matchAll()));
        }, f -> f.matchAll() ? "all" : "any");
        var editor = new CardButton(screen, EDITOR_X, 40,
                () -> Minecraft.getInstance().setScreen(new TagBusEditorScreen(screen, new Target(screen))), f -> "editor");
        event.addListener(match);
        event.addListener(editor);
    }

    /** A small dark button in the title row, there only while the device holds a Tag Card. */
    private static final class CardButton extends Button {
        private final AbstractContainerScreen<?> screen;
        private final java.util.function.Function<TagCardFilter, String> label;
        private String shown = "";

        CardButton(AbstractContainerScreen<?> screen, int x, int w, Runnable press,
                java.util.function.Function<TagCardFilter, String> label) {
            super(screen.getGuiLeft() + x, screen.getGuiTop() + BUTTON_Y, w, 12, Component.empty(), b -> press.run(),
                    DEFAULT_NARRATION);
            this.screen = screen;
            this.label = label;
        }

        /** Run before the frame: a hidden widget is never asked to render, so it cannot bring itself back. */
        void refresh() {
            var card = TagCards.cardSlot(screen.getMenu());
            visible = card != null;

            if (visible) {
                var now = label.apply(filter(card));

                if (!now.equals(shown)) {
                    shown = now;
                    boolean editor = now.equals("editor");
                    setMessage(Component.translatable(editor ? "foxstweaks.tagbus.button" : "foxstweaks.tagcard." + now));
                    setTooltip(Tooltip.create(Component.translatable("foxstweaks.tagcard." + now + ".tip")));
                }
            }
        }

        @Override
        protected void renderWidget(net.minecraft.client.gui.GuiGraphics g, int mouseX, int mouseY, float partial) {
            boolean hot = isHovered();
            g.fill(getX(), getY(), getX() + width, getY() + height, hot ? 0xF0303A4A : 0xE0181C24);
            g.renderOutline(getX(), getY(), width, height, hot ? 0xFFFFD080 : 0xFF7A8AA0);
            g.drawCenteredString(Minecraft.getInstance().font, getMessage(), getX() + width / 2, getY() + 2,
                    hot ? 0xFFFFD080 : 0xFFE0E0E0);
        }
    }

    /** The editor working on the card inside the open device. */
    private record Target(AbstractContainerScreen<?> screen) implements TagBusScreenAccess {
        private TagCardFilter current() {
            var card = TagCards.cardSlot(screen.getMenu());
            return card == null ? TagCardFilter.EMPTY : filter(card);
        }

        @Override
        public String foxstweaks$filter(boolean white) {
            return white ? current().include() : current().exclude();
        }

        @Override
        public void foxstweaks$setFilter(boolean white, String text) {
            var card = TagCards.cardSlot(screen.getMenu());

            if (card != null)
                save(screen, card, white ? current().withExpressions(text, current().exclude())
                        : current().withExpressions(current().include(), text));
        }

        @Override
        public boolean foxstweaks$exportBus() {
            return false;
        }

        @Override
        public boolean foxstweaks$card() {
            return true;
        }
    }
}
