package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.magnet.ItemCollectorBlock;
import dev.watdafawx.foxstweaks.magnet.ItemCollectorBlockEntity;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import dev.watdafawx.foxstweaks.magnet.MagnetSettings;
import dev.watdafawx.foxstweaks.magnet.Routing;
import dev.watdafawx.foxstweaks.magnet.Rule;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import io.github.watdafawx.foxui.KitToggleButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * What an Item Collector takes, what it destroys and which neighbouring block each item goes to. Every change is sent
 * at once.
 */
public class CollectorFilterScreen extends Screen implements KitScaled, GhostFilters {
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen(FoxKit.PREFS, "collector", 360, 268);
    private static final int W = 344, H = 244, OUTPUT_H = 262;
    private static final Direction[] SIDES = {Direction.UP, Direction.DOWN, Direction.NORTH, Direction.SOUTH,
            Direction.WEST, Direction.EAST};

    private final MagnetNetwork.MagnetBlockerState back;
    private final FilterPanel panel = new FilterPanel(this, this::theme, this::rebuildWidgets);
    private GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    private MagnetSettings.Filter collect = new MagnetSettings.Filter(false, List.of());
    private List<Rule> voids = List.of();
    private enum Tab {
        COLLECT, VOID, OUTPUT
    }

    private Tab open = Tab.COLLECT;
    private Routing routing = Routing.NONE;
    private boolean protect = true;
    private int left, top;

    CollectorFilterScreen(MagnetNetwork.MagnetBlockerState back) {
        super(Component.translatable("block.foxstweaks.item_collector"));
        this.back = back;

        if (Minecraft.getInstance().level.getBlockEntity(back.blocker().at().pos()) instanceof ItemCollectorBlockEntity collector) {
            collect = collector.filter();
            voids = collector.voids();
            protect = collector.protect();
            routing = collector.routing();
        }
    }

    private GuiKitTheme theme() {
        return theme;
    }

    private void save() {
        PacketDistributor.sendToServer(new MagnetNetwork.CollectorFilters(back.blocker().at().pos(), collect, voids, protect, routing));
    }

    private void tab(int x, Tab own) {
        String name = "foxstweaks.item_collector." + own.name().toLowerCase(Locale.ROOT);
        Tips.tip(addRenderableWidget(new KitButton(this::theme, x, top + 24, 54, 18, Component.translatable(name), b -> {
            open = own;
            panel.close();
            rebuildWidgets();
        })), name).setSelected(open == own);
    }

    private Direction mounted() {
        BlockPos pos = back.blocker().at().pos();
        var state = minecraft.level.getBlockState(pos);
        return state.hasProperty(ItemCollectorBlock.FACING) ? state.getValue(ItemCollectorBlock.FACING) : Direction.DOWN;
    }

    private ItemStack neighbour(Direction side) {
        BlockPos pos = back.blocker().at().pos().relative(side);
        return new ItemStack(minecraft.level.getBlockState(pos).getBlock());
    }

    private Component sideName(Direction side) {
        return Component.translatable("foxstweaks.item_collector.side." + side.getSerializedName());
    }

    private Component blockName(Direction side) {
        return minecraft.level.getBlockState(back.blocker().at().pos().relative(side)).getBlock().getName();
    }

    /** The side the selected entry, or else everything unlisted, goes to now. */
    private static final boolean AE = net.neoforged.fml.ModList.get().isLoaded("ae2");

    private static Component meLabel(String key) {
        return Component.translatable("foxstweaks.item_collector.me." + key);
    }

    private String status() {
        return minecraft.level.getBlockEntity(back.blocker().at().pos()) instanceof ItemCollectorBlockEntity collector
                ? collector.status() : "unlinked";
    }

    private boolean toMe() {
        int i = panel.editing();
        return AE && (i >= 0 && i < routing.rules().size() ? routing.rules().get(i).me()
                : routing.me() || routing.automatic() && !status().equals("unlinked"));
    }

    private Direction chosen() {
        int i = panel.editing();
        return (i >= 0 && i < routing.rules().size() ? routing.rules().get(i).side() : routing.rest()).orElse(mounted());
    }

    /** The mounted block is stored as "none", so it stays right wherever the collector is put. */
    private void choose(Direction side) {
        Optional<Direction> next = side == mounted() ? Optional.empty() : Optional.ofNullable(side);
        int i = panel.editing();

        if (i >= 0 && i < routing.rules().size()) {
            var rules = new ArrayList<>(routing.rules());
            rules.set(i, side == null ? rules.get(i).toMe() : rules.get(i).to(next));
            routing = routing.withRules(List.copyOf(rules));
        } else {
            routing = new Routing(routing.rules(), next, side == null, routing.fallback(), false);
        }

        save();
        rebuildWidgets();
    }

    /** One button per neighbour, showing the block that is there. */
    private void sides() {
        for (int i = 0; i < SIDES.length; i++) {
            Direction side = SIDES[i];
            BlockPos pos = back.blocker().at().pos().relative(side);
            boolean inventory = minecraft.level.getCapability(Capabilities.ItemHandler.BLOCK, pos, side.getOpposite()) != null;
            var button = addRenderableWidget(new SideButton(left + 10 + i * 54, top + 58, side));
            // A modded inventory may only answer on the server, so anything with a block entity can be picked.
            button.active = inventory || minecraft.level.getBlockEntity(pos) != null;
            button.setSelected(!toMe() && chosen() == side);
            button.setTooltip(Tooltip.create(Component.empty().append(sideName(side)).append(": ")
                    .append(button.active ? blockName(side) : Component.translatable("foxstweaks.item_collector.side.none"))));
        }
    }

    /**
     * A neighbour's block beside the side's name, the pair centred. 18 tall like every other button here: the kit draws a
     * disabled or selected face up to 2 px above the box, and past the art's 20 px its rows repeat as stripes.
     */
    private class SideButton extends KitButton {
        private final Direction side;

        SideButton(int x, int y, Direction side) {
            super(CollectorFilterScreen.this::theme, x, y, 52, 18, sideName(side), b -> choose(side));
            this.side = side;
        }

        @Override
        protected void renderLabel(GuiGraphics g, int color, int yOff) {
            ItemStack block = neighbour(side);
            // Three quarters size, so the block stays on the face.
            int icon = block.isEmpty() ? 0 : 14;
            int x = getX() + (width - icon - font.width(getMessage())) / 2;
            int y = getY() + (height - 7) / 2 + yOff;

            if (icon > 0) {
                g.pose().pushPose();
                g.pose().translate(x, y - 2.5F, 0);
                g.pose().scale(0.75F, 0.75F, 0.75F);
                g.renderItem(block, 0, 0);
                g.pose().popPose();
            }

            g.drawString(font, getMessage(), x + icon, y, color, false);
        }
    }

    @Override
    protected void init() {
        theme = FoxKit.PREFS.loadTheme();
        left = (width - W) / 2;
        top = (height - OUTPUT_H) / 2;

        tab(left + 10, Tab.COLLECT);
        tab(left + 66, Tab.VOID);
        tab(left + 122, Tab.OUTPUT);
        Tips.tip(addRenderableWidget(new KitButton(this::theme, left + W - 64, top + 5, 54, 18,
                Component.translatable("foxstweaks.item_collector.back"), b -> onClose())), "foxstweaks.item_collector.back");

        if (open == Tab.VOID) {
            Tips.tip(addRenderableWidget(new KitToggleButton(this::theme, left + 180, top + 24, 154, 18,
                    Component.translatable("foxstweaks.magnet.protect"), () -> protect, b -> {
                        protect = !protect;
                        save();
                    })), "foxstweaks.item_collector.protect");
            panel.init(left + 10, top + 80, () -> voids, r -> {
                voids = r;
                save();
            }, "amount.keep");
            return;
        }

        if (open == Tab.OUTPUT) {
            panel.init(left + 10, top + 98, () -> routing.rules(), r -> {
                boolean added = r.size() > routing.rules().size();
                routing = routing.withRules(r);
                save();
                // A new entry opens at once, ready for its side to be picked.
                if (added)
                    panel.open(r.size() - 1);
            }, FilterPanel.PRIORITY);
            if (AE) {
                var me = addRenderableWidget(new KitButton(this::theme, left + 180, top + 24, 68, 18,
                        meLabel("network"), b -> choose(null)));
                me.setSelected(toMe());
                me.setTooltip(Tooltip.create(meLabel("tip")));
                var fallback = addRenderableWidget(new KitButton(this::theme, left + 250, top + 24, 84, 18,
                        meLabel(routing.fallback() ? "mount" : "ground"), b -> {
                            routing = new Routing(routing.rules(), routing.rest(), routing.me(), !routing.fallback(), routing.automatic());
                            save();
                            rebuildWidgets();
                        }));
                fallback.setTooltip(Tooltip.create(meLabel("refusal")));
            }
            panel.annotate(rule -> AE && rule.me() ? ItemStack.EMPTY : neighbour(rule.side().orElse(mounted())), rule -> {
                if (AE && rule.me())
                    return meLabel("network");
                Direction side = rule.side().orElse(mounted());
                return Component.translatable("foxstweaks.item_collector.output.to", sideName(side), blockName(side));
            });
            sides();
            return;
        }

        String mode = "foxstweaks.item_collector.collect." + (collect.whitelist() ? "white" : "black");
        Tips.tip(addRenderableWidget(new KitButton(this::theme, left + 10, top + 48, 160, 18, Component.translatable(mode), b -> {
            collect = new MagnetSettings.Filter(!collect.whitelist(), collect.rules());
            save();
            rebuildWidgets();
        })), mode);
        panel.init(left + 10, top + 80, () -> collect.rules(), r -> {
            collect = new MagnetSettings.Filter(collect.whitelist(), r);
            save();
        }, collect.whitelist() ? "amount.limit" : null);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0x68000000);
        theme.drawPanel(g, left, top, W, open == Tab.OUTPUT ? OUTPUT_H : H);
        if (open == Tab.OUTPUT && AE)
            g.drawString(font, meLabel(status()), left + 116, top + 9, theme.text, false);
        g.drawString(font, title, left + 10, top + 9, theme.text, false);

        if (open == Tab.VOID)
            g.drawString(font, Component.translatable("foxstweaks.item_collector.void.help"), left + 10, top + 53, theme.muted, false);

        if (open == Tab.OUTPUT)
            g.drawString(font, toMe() ? meLabel(panel.editing() >= 0 ? "entry" : "rest")
                    : Component.translatable(panel.editing() >= 0
                    ? "foxstweaks.item_collector.output.entry" : "foxstweaks.item_collector.output.rest",
                    sideName(chosen()), blockName(chosen())), left + 10, top + 47, theme.text, false);

        g.drawString(font, Component.translatable(open == Tab.OUTPUT
                ? "foxstweaks.item_collector.output.help" : "foxstweaks.magnet.list_help"), left + 10,
                top + (open == Tab.OUTPUT ? 87 : 70), theme.muted, false);
        panel.drawSlots(g);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);

        panel.render(g, font, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        return super.mouseClicked(mouseX, mouseY, button) || panel.clicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        return panel.scrolled(mouseX, mouseY, scrollY) || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (panel.keyPressed(keyCode, scanCode))
            return true;

        if (keyCode != 256 && !(getFocused() instanceof KitEditBox) && minecraft.options.keyInventory.matches(keyCode, scanCode)) {
            onClose();
            return true;
        }

        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        return panel.released(mouseX, mouseY, button) || super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public void removed() {
        panel.release();
    }

    /** Back to the area screen. */
    @Override
    public void onClose() {
        minecraft.setScreen(new MagnetBlockerScreen(back));
    }

    @Override
    public FilterPanel ghostPanel() {
        return panel;
    }

    @Override
    public int[] panelBounds() {
        return new int[] {left, top, W, open == Tab.OUTPUT ? OUTPUT_H : H};
    }

    @Override
    public KitScaleBinding scaleBinding() {
        return SCALE;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** For client/dev/MagnetCheck. */
    public void devDestroyTab() {
        open = Tab.VOID;
        panel.close();
        rebuildWidgets();
    }

    /** For client/dev/MagnetCheck: the output tab with an entry selected and sent to a side. */
    public void devOutputTab(int entry, Direction side) {
        open = Tab.OUTPUT;
        panel.open(entry);
        choose(side);
    }

    /** For client/dev/MagnetCheck: types a line into the output list, then sends that entry to a side. */
    public void devAddOutput(String typed, Direction side) {
        var rules = new ArrayList<>(routing.rules());
        rules.add(Rule.parse(typed));
        routing = routing.withRules(List.copyOf(rules));
        devOutputTab(rules.size() - 1, side);
    }

    /** For client/dev/MagnetCheck: the output list with nothing selected. */
    public void devOutputList() {
        panel.close();
        rebuildWidgets();
    }

    /** For client/dev/MagnetCheck. */
    public void devClickInventory(int slot) {
        panel.clickInventory(slot);
    }
}
