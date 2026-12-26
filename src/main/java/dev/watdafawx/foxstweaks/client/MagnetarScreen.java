package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;

import dev.watdafawx.foxstweaks.FoxsTweaksItems;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.magnet.ItemCollectorBlock;
import dev.watdafawx.foxstweaks.magnet.ItemCollectorBlockEntity;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocker;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocks;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import dev.watdafawx.foxstweaks.magnet.MagnetSettings;
import dev.watdafawx.foxstweaks.magnet.Routing;
import dev.watdafawx.foxstweaks.magnet.Rule;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import io.github.watdafawx.foxui.KitWindowDrag;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The Magnetar's one window: the area it works in, what it collects, what it destroys and which neighbouring block each
 * item goes to. Every change is sent at once. Laid out as {@link MagnetScreen}: as wide as the inventory screen, as tall as
 * the tab needs. It can be dragged aside to see the area in the world.
 */
public class MagnetarScreen extends Screen implements KitScaled, GhostFilters {
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen(FoxKit.PREFS, "collector", 320, 240);
    private static final int W = MagnetScreen.W, MARGIN = MagnetScreen.MARGIN, BODY = 44;
    private static final Direction[] SIDES = {Direction.UP, Direction.DOWN, Direction.NORTH, Direction.SOUTH,
            Direction.WEST, Direction.EAST};

    /** In the Area tab: its height, where the numbers and the state start, and the room for the numbers' names. */
    private static final int AREA_H = 100, STEPPERS = 52, STATE = 91, LABEL = 26;

    private final AreaEditor area;
    private final KitWindowDrag move = FoxKit.windowDrag("magnetar");
    private final FilterPanel panel = new FilterPanel(this, this::theme, this::rebuildWidgets);
    private GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    private MagnetSettings.Filter collect = new MagnetSettings.Filter(false, List.of());
    private List<Rule> voids = List.of();
    private enum Tab {
        AREA, COLLECT, VOID, OUTPUT
    }

    private static Tab open = Tab.AREA;
    private Routing routing = Routing.NONE;
    private boolean protect = true;
    private int left, top, h;
    private ItemButton redstone;

    MagnetarScreen(MagnetNetwork.MagnetBlockerState state) {
        super(Component.translatable("block.foxstweaks.item_collector"));
        area = new AreaEditor(state, this::theme, this::text);

        if (!area.canEdit)
            open = Tab.AREA;

        if (Minecraft.getInstance().level.getBlockEntity(state.blocker().at().pos()) instanceof ItemCollectorBlockEntity collector) {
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
        PacketDistributor.sendToServer(new MagnetNetwork.CollectorFilters(area.settings.at().pos(), collect, voids, protect, routing));
    }

    private static String key(Tab tab) {
        return "foxstweaks.item_collector." + tab.name().toLowerCase(Locale.ROOT);
    }

    private void tab(Tab own, Item icon) {
        var button = addRenderableWidget(new ItemButton(this::theme, left + MARGIN + own.ordinal() * 41, top + 22, 39,
                ItemButton.item(new ItemStack(icon)), Component.translatable(key(own)), () -> show(own)));
        button.explain(() -> Component.translatable(key(own) + ".tip")).setSelected(open == own);
        button.active = own == Tab.AREA || area.canEdit;
    }

    private void show(Tab own) {
        open = own;
        panel.close();
        rebuildWidgets();
    }

    MagnetBlocker settings() {
        return area.settings;
    }

    /** The old blocks' wording: a collector's where it has its own, a blocker's otherwise. */
    private String text(String key) {
        boolean ofMode = key.equals("status.active");
        // What the area is for follows the modes.
        if (ofMode && area.settings.collects() && area.settings.magnets())
            return "foxstweaks.magnetar.both." + key;

        String own = "foxstweaks.item_collector." + key;
        return (!ofMode || area.settings.collects()) && I18n.exists(own) ? own : "foxstweaks.magnet_blocker." + key;
    }

    /** A button of the Area tab: its name, and under it what a click does. */
    private ItemButton tool(int x, int y, ItemButton.Art art, String key, Runnable press) {
        String tip = I18n.exists(key + ".tip") ? key : key.replace("item_collector", "magnet_blocker");
        var button = addRenderableWidget(new ItemButton(this::theme, x, y, ItemButton.SIZE, art, Component.translatable(key), () -> {
            press.run();
            // Marking corners or shaping it in the world has closed the screen.
            if (minecraft.screen == this)
                rebuildWidgets();
        })).explain(() -> Component.translatable(tip + ".tip"));
        button.active = area.canEdit;
        return button;
    }

    /** The same for something that is on or off, where the name already says which. */
    private ItemButton state(int x, int y, ItemButton.Art art, String key, boolean on, Runnable press) {
        var button = tool(x, y, on ? art : art.under(ItemButton.Icon.OFF), text(key + (on ? ".on" : ".off")), press);
        button.setSelected(on);
        return button;
    }

    private void mode(int x, int y, Item icon, String name, boolean on, Supplier<MagnetBlocker> next) {
        String key = "foxstweaks.magnetar." + name;
        tool(x, y, ItemButton.item(new ItemStack(icon)), key, () -> area.change(next.get()))
                .explain(() -> Component.translatable(key + (on ? ".on" : ".off"))).toggles(() -> on);
    }

    /** What it does in the first row, the area in the second, then the exact numbers. */
    private void initArea(int x, int y) {
        MagnetBlocker now = area.settings;
        state(x, y, ItemButton.mono("power"), "enabled", now.enabled(),
                () -> area.change(now.switches(!now.enabled(), now.redstone(), now.ownerPasses())));
        redstone = tool(x + 22, y, ItemButton.mono(area.redstoneIcon()), text("redstone." + now.redstone().name().toLowerCase(Locale.ROOT)),
                area::nextRedstone);
        mode(x + 42, y, Items.HOPPER, "collects", now.collects(), () -> now.modes(now.magnets(), !now.collects()));
        mode(x + 62, y, MagnetBlocks.MAGNET_BLOCKER_ITEM.get(), "magnets", now.magnets(), () -> now.modes(!now.magnets(), now.collects()));
        // Only means something while magnets are blocked.
        state(x + 84, y, ItemButton.item(new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get())), "owner_passes", now.ownerPasses(),
                () -> area.change(now.switches(now.enabled(), now.redstone(), !now.ownerPasses()))).active = area.canEdit && now.magnets();
        // What is done or seen in the world.
        tool(x + 104, y, ItemButton.mono("mark"), text("mark"), area::markCorners);
        tool(x + 124, y, ItemButton.Icon.SHAPE, "foxstweaks.magnet.zone.adjust", () -> area.shapeInWorld(() -> minecraft.setScreen(this)));
        state(x + 144, y, ItemButton.Icon.OUTLINES, "show", area.pinned(), area::togglePin).active = true;

        int row = y + 20;
        String shape = now.shape().name().toLowerCase(Locale.ROOT);
        var shapes = MagnetBlocker.Shape.values();
        tool(x, row, ItemButton.mono(shape), text("shape." + shape),
                () -> area.change(now.shaped(shapes[(now.shape().ordinal() + (hasShiftDown() ? shapes.length - 1 : 1)) % shapes.length])))
                .explain(() -> Component.empty().append(Component.translatable(text("shape." + shape + ".tip"))).append(" ")
                        .append(Component.translatable("foxstweaks.magnetar.shape.next")));

        for (int i = 0; i < AreaEditor.SIZES.length; i++) {
            Vec3i size = AreaEditor.SIZES[i];
            preset(x + 22 + i * 20, row, AreaEditor.SIZE_NAMES[i], AreaEditor.SIZE_NAMES[i], () -> area.sized(size))
                    .litWhile(() -> area.sized(size).equals(area.settings));
        }

        preset(x + 104, row, "square", "square", area::square);
        preset(x + 124, row, "centre", "centre", area::centred);
        preset(x + 144, row, "floor", "above", area::onFloor);

        area.steppers(this::addRenderableWidget, x, y + STEPPERS, FilterPanel.WIDTH, LABEL);
    }

    private ItemButton preset(int x, int y, String icon, String key, Supplier<MagnetBlocker> next) {
        return tool(x, y, ItemButton.mono(icon), text("preset." + key), () -> area.change(next.get()));
    }

    /** What it is doing, or why it does nothing. */
    private Component working() {
        MagnetBlocker now = area.settings;

        if (!area.canEdit)
            return Component.translatable(text("read_only"), now.ownerName());

        if (!now.magnets() && !now.collects())
            return Component.translatable("foxstweaks.magnetar.idle");

        if (now.collects() && now.active() && !hasInventory())
            return Component.translatable("foxstweaks.magnetar." + (now.magnets() ? "both." : "") + "no_inventory");

        return Component.translatable(text("status." + (!now.enabled() ? "off" : now.active() ? "active"
                : now.powered() ? "powered" : "unpowered")));
    }

    /** Whether there is a block that can take what is collected, as far as the client can tell. */
    private boolean hasInventory() {
        return !routing.rules().isEmpty()
                || minecraft.level.getBlockEntity(area.settings.at().pos().relative(routing.rest().orElse(mounted()))) != null;
    }

    private Direction mounted() {
        BlockPos pos = area.settings.at().pos();
        var state = minecraft.level.getBlockState(pos);
        return state.hasProperty(ItemCollectorBlock.FACING) ? state.getValue(ItemCollectorBlock.FACING) : Direction.DOWN;
    }

    private ItemStack neighbour(Direction side) {
        BlockPos pos = area.settings.at().pos().relative(side);
        return new ItemStack(minecraft.level.getBlockState(pos).getBlock());
    }

    private Component sideName(Direction side) {
        return Component.translatable("foxstweaks.item_collector.side." + side.getSerializedName());
    }

    private Component blockName(Direction side) {
        return minecraft.level.getBlockState(area.settings.at().pos().relative(side)).getBlock().getName();
    }

    /** The side the selected entry, or else everything unlisted, goes to now. */
    private static final boolean AE = net.neoforged.fml.ModList.get().isLoaded("ae2");

    private static Component meLabel(String key) {
        return Component.translatable("foxstweaks.item_collector.me." + key);
    }

    private String status() {
        return minecraft.level.getBlockEntity(area.settings.at().pos()) instanceof ItemCollectorBlockEntity collector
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
        // The ME network is one more side, where there is one.
        int pitch = AE ? 23 : 27;

        for (int i = 0; i < SIDES.length; i++) {
            Direction side = SIDES[i];
            BlockPos pos = area.settings.at().pos().relative(side);
            boolean inventory = minecraft.level.getCapability(Capabilities.ItemHandler.BLOCK, pos, side.getOpposite()) != null;
            var button = addRenderableWidget(new SideButton(left + MARGIN + i * pitch, top + BODY + 11, pitch - 2, side));
            // A modded inventory may only answer on the server, so anything with a block entity can be picked.
            button.active = inventory || minecraft.level.getBlockEntity(pos) != null;
            button.setSelected(!toMe() && chosen() == side);
            button.setTooltip(Tooltip.create(Component.empty().append(sideName(side)).append(": ")
                    .append(button.active ? blockName(side) : Component.translatable("foxstweaks.item_collector.side.none"))));
        }

        if (AE) {
            var me = addRenderableWidget(new KitButton(this::theme, left + MARGIN + 6 * pitch, top + BODY + 11, 24, 18,
                    Component.literal("ME"), b -> choose(null)));
            me.setSelected(toMe());
            me.setTooltip(Tooltip.create(Component.empty().append(meLabel("tip")).append("\n")
                    .append(meLabel(status()).copy().withStyle(online() ? ChatFormatting.GREEN : ChatFormatting.RED))));
        }
    }

    private boolean online() {
        return status().equals("cable") || status().equals("wireless");
    }

    /** Where the open entry, or else everything unlisted, goes now. */
    private Component target() {
        String who = panel.editing() >= 0 ? "entry" : "rest";

        if (!toMe())
            return Component.translatable("foxstweaks.item_collector.output." + who, sideName(chosen()), blockName(chosen()));

        Component me = meLabel(who);
        return online() ? me : Component.empty().append(me).append(" ").append(meLabel("down"));
    }

    /**
     * The side's first letter and the block there. 18 tall like every other button here: the kit draws a disabled or
     * selected face up to 2 px above the box, and past the art's 20 px its rows repeat as stripes.
     */
    private class SideButton extends KitButton {
        private final Direction side;

        SideButton(int x, int y, int w, Direction side) {
            super(MagnetarScreen.this::theme, x, y, w, 18, sideName(side), b -> choose(side));
            this.side = side;
        }

        @Override
        protected void renderLabel(GuiGraphics g, int color, int yOff) {
            ItemStack block = neighbour(side);
            String letter = getMessage().getString().substring(0, 1);
            int icon = block.isEmpty() ? 0 : ItemButton.ICON;
            int x = getX() + (width - icon - font.width(letter) + 1) / 2;

            g.drawString(font, letter, x, getY() + (height - 7) / 2 + yOff, color, false);
            if (icon > 0)
                ItemButton.draw(g, block, x + font.width(letter), getY() + 3 + yOff);
        }
    }

    @Override
    protected void init() {
        theme = FoxKit.PREFS.loadTheme();
        boolean entry = panel.editing() >= 0;
        // An entry's side is picked above its settings.
        int above = open == Tab.OUTPUT ? BODY + 32 : BODY;
        panel.tools(open != Tab.OUTPUT || AE ? 1 : 0);
        int body = switch (open) {
            case AREA -> AREA_H;
            case COLLECT -> panel.plan(above, () -> collect.rules(), r -> {
                collect = new MagnetSettings.Filter(collect.whitelist(), r);
                save();
            }, collect.whitelist() ? "amount.limit" : null, "foxstweaks.magnet.list_help");
            case VOID -> panel.plan(above, () -> voids, r -> {
                voids = r;
                save();
            }, "amount.keep", "foxstweaks.item_collector.void.help");
            case OUTPUT -> panel.plan(above, () -> routing.rules(), r -> {
                boolean added = r.size() > routing.rules().size();
                routing = routing.withRules(r);
                save();
                // A new entry opens at once, ready for its side to be picked.
                if (added)
                    panel.open(r.size() - 1);
            }, FilterPanel.PRIORITY, "foxstweaks.item_collector.output.help");
        };
        h = above + body + MARGIN;
        left = move.x((width - W) / 2, W, width);
        top = move.y(MagnetScreen.place(height, h), h, height);

        int x = left + MARGIN, y = top + BODY;
        tab(Tab.AREA, MagnetBlocks.ITEM_COLLECTOR.get().asItem());
        tab(Tab.COLLECT, Items.HOPPER);
        tab(Tab.VOID, Items.LAVA_BUCKET);
        tab(Tab.OUTPUT, Items.CHEST);
        addRenderableWidget(new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, this::theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode);
            rebuildWidgets();
        }, SCALE).trigger(left + W - MARGIN - 16, top + 4));

        if (open == Tab.AREA) {
            initArea(x, y);
            return;
        }

        if (open == Tab.OUTPUT) {
            sides();

            if (AE && !entry)
                addRenderableWidget(new ItemButton(this::theme, x, y + 32,
                        ItemButton.item(routing.fallback() ? neighbour(mounted()) : new ItemStack(Items.GRASS_BLOCK)),
                        "foxstweaks.item_collector.me." + (routing.fallback() ? "mount" : "ground"), () -> {
                            routing = new Routing(routing.rules(), routing.rest(), routing.me(), !routing.fallback(), routing.automatic());
                            save();
                            rebuildWidgets();
                        })).explain(() -> meLabel("refusal"));
        } else if (open == Tab.VOID && !entry) {
            addRenderableWidget(new ItemButton(this::theme, x, y, ItemButton.item(new ItemStack(Items.NAME_TAG)),
                    "foxstweaks.magnet.protect", () -> {
                        protect = !protect;
                        save();
                    })).toggles(() -> protect);
        } else if (open == Tab.COLLECT && !entry) {
            addRenderableWidget(MagnetScreen.listMode(this::theme, x, y, "foxstweaks.item_collector.collect", collect.whitelist(), () -> {
                collect = new MagnetSettings.Filter(!collect.whitelist(), collect.rules());
                save();
                rebuildWidgets();
            }));
        }

        panel.place(x, top + above);

        if (open == Tab.OUTPUT)
            panel.annotate(rule -> AE && rule.me() ? ItemStack.EMPTY : neighbour(rule.side().orElse(mounted())), rule -> {
                if (AE && rule.me())
                    return meLabel("network");
                Direction side = rule.side().orElse(mounted());
                return Component.translatable("foxstweaks.item_collector.output.to", sideName(side), blockName(side));
            });
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // The area is drawn in the world, so nothing dims that while it is being set.
        if (open != Tab.AREA)
            g.fill(0, 0, width, height, 0x68000000);
        theme.drawPanel(g, left, top, W, h);
        GuiKitTheme.drawClippedText(g, font, Component.empty().append(title).append(": ").append(Component.translatable(key(open))),
                left + MARGIN + 1, left + W - MARGIN - 20, top + 8, theme.text, false);

        if (open == Tab.OUTPUT)
            GuiKitTheme.drawClippedText(g, font, target(), left + MARGIN, left + W - MARGIN, top + BODY,
                    toMe() && !online() ? theme.error : theme.text, false);

        if (open != Tab.AREA) {
            panel.drawSlots(g);
            return;
        }

        int x = left + MARGIN, y = top + BODY;
        area.labels(g, x, y + STEPPERS, FilterPanel.WIDTH, LABEL);
        GuiKitTheme.drawClippedText(g, font, working(), x, x + FilterPanel.WIDTH, y + STATE,
                area.settings.active() && area.canEdit ? theme.accentBlue : theme.error, false);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);

        if (open != Tab.AREA) {
            panel.render(g, font, mouseX, mouseY);
            return;
        }

        if (!area.settings.ownerName().isEmpty() && mouseX >= left + MARGIN && mouseX < left + W - MARGIN
                && mouseY >= top + h - MARGIN - 10 && mouseY < top + h - MARGIN)
            g.renderTooltip(font, Component.translatable(text("owner"), area.settings.ownerName()), mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button))
            return true;

        if (open == Tab.AREA) {
            // A number being typed is taken once it is left.
            setFocused(null);
        } else if (panel.clicked(mouseX, mouseY, button)) {
            return true;
        }

        // Anywhere else on the window moves it; a right click puts it back.
        if (!move.press(mouseX, mouseY, button, left, top, W, h))
            return false;

        if (button == 1)
            rebuildWidgets();
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (move.held()) {
            if (move.drag(mouseX, mouseY, (width - W) / 2, MagnetScreen.place(height, h), W, h, width, height))
                rebuildWidgets();
            return true;
        }

        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        return open != Tab.AREA && panel.scrolled(mouseX, mouseY, scrollY) || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (open != Tab.AREA && panel.keyPressed(keyCode, scanCode))
            return true;

        if (keyCode != 256 && !(getFocused() instanceof KitEditBox) && !(getFocused() instanceof Stepper s && s.typing()) && minecraft.options.keyInventory.matches(keyCode, scanCode)) {
            onClose();
            return true;
        }

        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        move.release();
        return open != Tab.AREA && panel.released(mouseX, mouseY, button) || super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public void removed() {
        panel.release();
    }

    @Override
    public FilterPanel ghostPanel() {
        return open == Tab.AREA ? null : panel;
    }

    @Override
    public int[] panelBounds() {
        return new int[] {left, top, W, h};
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
    public void devArea() {
        show(Tab.AREA);
    }

    /** For client/dev/MagnetCheck. */
    public void devCollect() {
        show(Tab.COLLECT);
    }

    /** For client/dev/MagnetCheck. */
    public void devRedstone() {
        redstone.onPress();
    }

    /** For client/dev/MagnetCheck. */
    public void devSteppers() {
        area.devSteppers();
    }

    /** For client/dev/MagnetCheck. */
    public void devModes(boolean magnets, boolean collects) {
        area.change(area.settings.modes(magnets, collects));
        rebuildWidgets();
    }

    /** For client/dev/MagnetCheck. */
    public void devDestroyTab() {
        open = Tab.VOID;
        panel.close();
        rebuildWidgets();
    }

    /** For client/dev/MagnetCheck: a tab by number, with that list on it. */
    public void devShow(int tab, List<Rule> rules) {
        open = Tab.values()[tab + 1];
        collect = new MagnetSettings.Filter(true, rules);
        voids = rules;
        routing = routing.withRules(rules);
        save();
        devOutputList();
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
