package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;

import dev.watdafawx.foxstweaks.FoxsTweaksItems;
import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.magnet.CollectorXp;
import dev.watdafawx.foxstweaks.magnet.ItemCollectorBlock;
import dev.watdafawx.foxstweaks.magnet.ItemCollectorBlockEntity;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocker;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocks;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import dev.watdafawx.foxstweaks.magnet.MagnetSettings;
import dev.watdafawx.foxstweaks.magnet.Routing;
import dev.watdafawx.foxstweaks.magnet.Rule;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitPopover;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import io.github.watdafawx.foxui.KitWindowDrag;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The Magnetar's one window: the area it works in, what it collects, what it destroys and which neighbouring block each
 * item goes to. Every change is sent at once. Laid out as {@link MagnetScreen}: as wide as the inventory screen, as tall as
 * the tab needs. It can be dragged aside to see the area in the world.
 */
public class MagnetarScreen extends Screen implements KitScaled, GhostFilters {
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen(FoxKit.PREFS, "collector", 320, 240);
    private static final int W = MagnetScreen.W, MARGIN = MagnetScreen.MARGIN, BODY = MagnetScreen.BODY;

    /** In the Area tab: its height, where the numbers and the state start, and the room for the numbers' names. */
    private static final int AREA_H = 102, STEPPERS = 54, STATE = 93, LABEL = 26;
    /** The height of a line of settings or tools. */
    private static final int LINE = 20;

    private final AreaEditor area;
    private final KitWindowDrag move = FoxKit.windowDrag("magnetar");
    private final FilterPanel panel = new FilterPanel(this, this::theme, this::rebuildWidgets);
    private GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    private MagnetSettings.Filter collect = new MagnetSettings.Filter(false, List.of());
    private List<Rule> voids = List.of();
    private enum Tab {
        AREA, COLLECT, VOID, OUTPUT, XP;

        /** Whether the tab is a list of entries over the inventory. */
        boolean lists() {
            return this == COLLECT || this == VOID || this == OUTPUT;
        }
    }

    /** In the Experience tab: where the bar, the picked fluid's name and the fluids start. More rows would not fit most screens. */
    private static final int XP_BAR = 43, XP_NAME = 61, XP_FLUIDS = 73, XP_BELOW = 13, XP_ROWS = 6;
    private static final int XP_COLOR = 0xFF5FA82E;

    private static Tab open = Tab.AREA;
    private Routing routing = Routing.NONE;
    private CollectorXp.Settings xp = CollectorXp.Settings.NONE;
    private final List<Fluid> fluids = CollectorXp.fluids();
    private boolean protect = true;
    private int left, top, h;
    private ItemButton redstone;
    /** What the open tab keeps out of sight: the area's shape and presets, or where items go. */
    private KitPopover popover;
    private ItemButton opener;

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
            xp = collector.xp().settings();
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
        var button = addRenderableWidget(new ItemButton(this::theme, left + MARGIN + own.ordinal() * 33, top + 22, 30,
                ItemButton.item(new ItemStack(icon)), Component.translatable(key(own)), () -> show(own)));
        button.explain(() -> Component.translatable(key(own) + ".tip")).tab(open == own);
        button.active = own == Tab.AREA || area.canEdit
                && (own != Tab.XP || minecraft.getConnection().hasChannel(MagnetNetwork.CollectorXpSave.TYPE));
    }

    private void show(Tab own) {
        open = own;
        panel.close();
        rebuildWidgets();
    }

    MagnetBlocker settings() {
        return area.settings;
    }

    /** Wording: {@code item_collector}'s where it has its own, {@code magnet_blocker}'s (its area and redstone) otherwise. */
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
        var button = tool(x, y, art, text(key + (on ? ".on" : ".off")), press);
        button.setSelected(on);
        return button;
    }

    /** What the block does: a tick box with a short name. */
    private void mode(int x, int y, int w, String name, boolean on, Supplier<MagnetBlocker> next) {
        String key = "foxstweaks.magnetar." + name;
        tool(x, y, ItemButton.word(Component.empty()), key, () -> area.change(next.get()))
                .explain(() -> Component.translatable(key + (on ? ".on" : ".off"))).toggles(() -> on)
                .tick(Component.translatable(key + ".short"), w);
    }

    /** What it does; whether it runs, and what is done in the world; then the exact numbers. Shape and presets are in {@link #areaPopover}. */
    private void initArea(int x, int y) {
        // For the pictures only: a press starts from the settings of that moment, which the popover may have changed.
        MagnetBlocker now = area.settings;
        mode(x, y, 65, "collects", now.collects(), () -> area.settings.modes(now.magnets(), !now.collects()));
        mode(x + 65, y, 97, "magnets", now.magnets(), () -> area.settings.modes(!now.magnets(), now.collects()));

        int tools = y + LINE;
        state(x, tools, ItemButton.mono("power"), "enabled", now.enabled(),
                () -> area.change(area.settings.switches(!now.enabled(), area.settings.redstone(), area.settings.ownerPasses())));
        redstone = tool(x + 20, tools, area.redstoneArt(), text("redstone." + now.redstone().name().toLowerCase(Locale.ROOT)),
                area::nextRedstone);
        // Done or seen in the world.
        tool(x + 84, tools, ItemButton.mono("mark"), text("mark"), area::markCorners);
        tool(x + 104, tools, ItemButton.mono("adjust"), "foxstweaks.magnet.zone.adjust", () -> area.shapeInWorld(() -> minecraft.setScreen(this)));
        state(x + 124, tools, ItemButton.mono("outlines"), "show", area.pinned(), area::togglePin).active = true;

        areaPopover(now.magnets());
        opener(x + 144, tools, this::drawShape,
                "foxstweaks.magnetar.more").active = area.canEdit;

        area.steppers(this::addRenderableWidget, x, y + STEPPERS, FilterPanel.WIDTH, LABEL);
    }

    private static String shapeName(MagnetBlocker.Shape shape) {
        return shape.name().toLowerCase(Locale.ROOT);
    }

    private void drawShape(GuiGraphics g, int x, int y, int color) {
        ItemButton.mono(shapeName(area.settings.shape())).draw(g, x, y, color);
    }

    /** The button that opens the tab's popover. */
    private ItemButton opener(int x, int y, ItemButton.Art art, String key) {
        opener = addRenderableWidget(new ItemButton(this::theme, x, y, art, key,
                () -> popover.toggle(opener, KitPopover.Side.BELOW, width, height))).litWhile(() -> popover.isOpen());
        return opener;
    }

    /** What is set once: shape, ready-made sizes, where the box sits, and whether the owner's own magnet is blocked too. */
    private void areaPopover(boolean blocks) {
        popover = new KitPopover(this::theme, 104, 0).title(Component.translatable("foxstweaks.magnetar.more"));
        String[] rows = {"shape", "size", "place", "own"};
        popover.content((g, t, font, px, py, w, h, mx, my) -> {
            for (int i = 0; i < rows.length; i++)
                GuiKitTheme.drawClippedText(g, font, Component.translatable("foxstweaks.magnetar.more." + rows[i]), px, px + 43,
                        py + 5 + i * 20, t.text, false);
        });

        for (MagnetBlocker.Shape shape : MagnetBlocker.Shape.values())
            inPopover(shape.ordinal(), 0, ItemButton.mono(shapeName(shape)), "shape." + shapeName(shape), () -> area.settings.shaped(shape))
                    .litWhile(() -> area.settings.shape() == shape);

        for (int i = 0; i < AreaEditor.SIZES.length; i++) {
            Vec3i size = AreaEditor.SIZES[i];
            inPopover(i, 1, ItemButton.glyph(AreaEditor.SIZE_NAMES[i].substring(0, 1).toUpperCase(Locale.ROOT)), "preset." + AreaEditor.SIZE_NAMES[i], () -> area.sized(size))
                    .litWhile(() -> area.sized(size).equals(area.settings));
        }

        inPopover(0, 2, ItemButton.mono("square"), "preset.square", area::square);
        inPopover(1, 2, ItemButton.mono("centre"), "preset.centre", area::centred);
        inPopover(2, 2, ItemButton.mono("floor"), "preset.above", area::onFloor);

        var own = new ItemButton(this::theme, 0, 0, ItemButton.item(new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get())),
                "foxstweaks.magnetar.own", () -> area.change(area.settings.switches(area.settings.enabled(), area.settings.redstone(),
                        !area.settings.ownerPasses()))).toggles(() -> area.settings.ownerPasses());
        // Only means something while magnets are blocked.
        own.active = blocks;
        popover.add(own, 46, 60);
        popover.attach(FoxKit.POPOVERS, this);
    }

    private ItemButton inPopover(int column, int row, ItemButton.Art icon, String key, Supplier<MagnetBlocker> next) {
        String name = text(key);
        return popover.add(new ItemButton(this::theme, 0, 0, ItemButton.SIZE, icon, Component.translatable(name),
                () -> area.change(next.get())), 46 + column * 20, row * 20).explain(() -> Component.translatable(name + ".tip"));
    }

    /** What it is doing, or why it does nothing. */
    private Component working() {
        MagnetBlocker now = area.settings;

        if (!area.canEdit)
            return Component.translatable(text("read_only"), now.ownerName());

        if (!now.magnets() && !now.collects() && xp.collects() && now.active())
            return Component.translatable("foxstweaks.magnetar.xp.only");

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

    /** The button that shows where items go and opens the unfolded block to change it. */
    private void output(int x, int y) {
        boolean entry = panel.editing() >= 0;
        var sides = new SidePopover(this::theme, Component.translatable("foxstweaks.sides.title." + (entry ? "entry" : "rest")),
                this::destination, AE)
                .sides(this::neighbour, this::blockName, this::takesItems, () -> toMe() ? null : chosen(),
                        side -> side == mounted() ? Component.translatable("foxstweaks.sides.mounted").withStyle(ChatFormatting.GRAY) : null,
                        this::choose);

        if (AE) {
            sides.extra(0, MagnetScreen::aeIcon, meLabel("network"), () -> Component.empty().append(meLabel("tip")).append("\n")
                    .append(meLabel(status()).copy().withStyle(online() ? ChatFormatting.GREEN : ChatFormatting.RED)),
                    this::toMe, () -> choose(null));
            // What the network refuses, the same for every entry; nothing to choose while nothing is sent there.
            if (toMe() || routing.me() || routing.rules().stream().anyMatch(Rule::me))
                sides.lowest(meLabel("full.short"), () -> routing.fallback() ? neighbour(mounted()) : ItemStack.EMPTY, ItemButton.Icon.GROUND,
                    meLabel("full"), () -> Component.empty().append(meLabel(routing.fallback() ? "mount" : "ground")).append("\n")
                            .append(meLabel("refusal").copy().withStyle(ChatFormatting.GRAY)), () -> {
                                routing = new Routing(routing.rules(), routing.rest(), routing.me(), !routing.fallback(), routing.automatic());
                                save();
                            });
        }

        popover = sides.popover().attach(FoxKit.POPOVERS, this);
        opener(x, y, this::drawTarget, "foxstweaks.sides.open")
                .explain(() -> Component.empty().append(destination()).append("\n").append(Component.translatable("foxstweaks.sides.open.tip")));
    }

    /** The block items go to, with an arrow into it; a red one while the network cannot be reached. */
    private void drawTarget(GuiGraphics g, int x, int y, int color) {
        ItemStack block = toMe() ? MagnetScreen.aeIcon() : neighbour(chosen());
        (block.isEmpty() ? ItemButton.mono("box") : ItemButton.item(block))
                .under(toMe() && !online() ? ItemButton.Icon.OUT_BROKEN : ItemButton.Icon.OUT).draw(g, x, y, color);
    }

    private void saveXp(CollectorXp.Settings next) {
        xp = next;
        PacketDistributor.sendToServer(new MagnetNetwork.CollectorXpSave(area.settings.at().pos(), xp));
    }

    private int fluidRows() {
        int fit = (height - 2 - BODY - XP_FLUIDS - XP_BELOW - MARGIN) / 18;
        return Math.clamp((fluids.size() + 8) / 9, 1, Math.clamp(fit, 1, XP_ROWS));
    }

    /** Collecting and the overflow, then where it goes; under them the buffer and every XP fluid there is. */
    private void initXp(int x, int y) {
        addRenderableWidget(new ItemButton(this::theme, x, y, ItemButton.word(Component.empty()),
                "foxstweaks.magnetar.xp.collect", () -> saveXp(xp.collecting(!xp.collects())))).toggles(() -> xp.collects())
                .tick(Component.translatable("foxstweaks.magnetar.xp.collect"), 86);
        addRenderableWidget(new ItemButton(this::theme, x + 86, y, ItemButton.word(Component.empty()),
                "foxstweaks.magnetar.xp.void", () -> saveXp(xp.voiding(!xp.voids())))).toggles(() -> xp.voids())
                .tick(Component.translatable("foxstweaks.magnetar.xp.void.short"), 76)
                .active = ServerConfig.magnetAllowVoid();

        var sides = new SidePopover(this::theme, Component.translatable("foxstweaks.magnetar.xp.sides"), this::xpTarget, AE)
                .sides(this::neighbour, this::blockName, this::takesFluid, () -> xp.me() || !takesFluid(xpSide()) ? null : xpSide(),
                        side -> side == mounted() ? Component.translatable("foxstweaks.sides.mounted").withStyle(ChatFormatting.GRAY) : null,
                        side -> xpTo(side == mounted() ? Optional.empty() : Optional.of(side), false));
        if (AE)
            sides.extra(0, MagnetScreen::aeIcon, meLabel("network"), () -> Component.empty()
                    .append(Component.translatable("foxstweaks.magnetar.xp.me")).append("\n")
                    .append(meLabel(status()).copy().withStyle(online() ? ChatFormatting.GREEN : ChatFormatting.RED)),
                    () -> xp.me(), () -> xpTo(Optional.empty(), true));

        popover = sides.popover().attach(FoxKit.POPOVERS, this);
        opener(x, y + LINE, (g, px, py, color) -> {
            ItemStack block = xp.me() ? MagnetScreen.aeIcon() : takesFluid(xpSide()) ? neighbour(xpSide()) : ItemStack.EMPTY;
            (block.isEmpty() ? ItemButton.mono("box") : ItemButton.item(block))
                    .under(xp.me() && !online() ? ItemButton.Icon.OUT_BROKEN : ItemButton.Icon.OUT).draw(g, px, py, color);
        }, "foxstweaks.magnetar.xp.sides").explain(() -> Component.empty().append(xpTarget()).append("\n")
                .append(Component.translatable("foxstweaks.magnetar.xp.sides.tip")));

        for (int i = 0; i < Math.min(fluids.size(), fluidRows() * 9); i++) {
            Fluid fluid = fluids.get(i);
            var id = BuiltInRegistries.FLUID.getKey(fluid);
            addRenderableWidget(new ItemButton(this::theme, x + i % 9 * 18, y + XP_FLUIDS + i / 9 * 18, ItemButton.SIZE, fluidArt(fluid),
                    fluidName(fluid), () -> saveXp(xp.as(picked(fluid) ? Optional.empty() : Optional.of(id)))))
                    .litWhile(() -> picked(fluid))
                    // Many of them have the same name, so the mod is what tells them apart.
                    .explain(() -> Component.empty().append(Component.literal(modName(id.getNamespace())).withStyle(ChatFormatting.BLUE))
                            .append("\n").append(Component.translatable("foxstweaks.magnetar.xp.rate", CollectorXp.rate(fluid))));
        }
    }

    private boolean picked(Fluid fluid) {
        return xp.fluid().equals(Optional.of(BuiltInRegistries.FLUID.getKey(fluid)));
    }

    private static Component fluidName(Fluid fluid) {
        return new FluidStack(fluid, 1).getHoverName();
    }

    private static String modName(String id) {
        return ModList.get().getModContainerById(id).map(c -> c.getModInfo().getDisplayName()).orElse(id);
    }

    private static ItemButton.Art fluidArt(Fluid fluid) {
        var look = IClientFluidTypeExtensions.of(fluid);
        return (g, x, y, color) -> {
            int tint = look.getTintColor();
            g.blit(x, y, 0, ItemButton.ICON, ItemButton.ICON,
                    Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(look.getStillTexture()),
                    (tint >> 16 & 255) / 255F, (tint >> 8 & 255) / 255F, (tint & 255) / 255F, 1);
        };
    }

    private Direction xpSide() {
        return xp.side().orElse(mounted());
    }

    private void xpTo(Optional<Direction> side, boolean me) {
        saveXp(xp.to(side, me));
        rebuildWidgets();
    }

    private Component xpTarget() {
        return xp.me() ? meLabel("network") : !takesFluid(xpSide()) ? Component.translatable("foxstweaks.magnetar.xp.sides.none") : Component.empty().append(sideName(xpSide())).append(": ").append(blockName(xpSide()));
    }

    /** A modded tank may only answer on the server, so of the rest only what is known to hold items is left out. */
    private boolean takesFluid(Direction side) {
        BlockPos pos = area.settings.at().pos().relative(side);
        return minecraft.level.getCapability(Capabilities.FluidHandler.BLOCK, pos, side.getOpposite()) != null
                || minecraft.level.getBlockEntity(pos) != null
                && minecraft.level.getCapability(Capabilities.ItemHandler.BLOCK, pos, side.getOpposite()) == null;
    }

    /** The level a player would have with that many points, with the part of the next one behind the point. */
    private static double level(int points) {
        if (points < 352)
            return Math.sqrt(points + 9.0) - 3;
        if (points < 1507)
            return 8.1 + Math.sqrt(0.4 * (points - 195.975));
        return 325 / 18.0 + Math.sqrt(2 / 9.0 * (points - 54215 / 72.0));
    }

    /** For client/dev/MagnetCheck: which line the Experience tab showed last. */
    public String devXpState = "";

    private void drawXp(GuiGraphics g, int x, int y) {
        var collector = minecraft.level.getBlockEntity(area.settings.at().pos()) instanceof ItemCollectorBlockEntity c ? c : null;
        int points = collector == null ? 0 : collector.xp().points();
        boolean full = collector != null && collector.xp().full();
        int w = FilterPanel.WIDTH, right = x + w;

        GuiKitTheme.drawClippedText(g, font, xpTarget(), x + 23, right, y + LINE + 5, xp.me() && !online() ? theme.error : theme.text, false);

        g.fill(x, y + XP_BAR, right, y + XP_BAR + 14, theme.dark ? 0xFF08080C : 0xFF3C3D4A);
        g.fill(x + 1, y + XP_BAR + 1, right - 1, y + XP_BAR + 13, 0xFF1B1D22);
        // How far into the level, as the game's own bar: against all it can hold it would never move.
        double level = level(points);
        g.fill(x + 1, y + XP_BAR + 1, x + 1 + (int) ((level - Math.floor(level)) * (w - 2)), y + XP_BAR + 13, XP_COLOR);
        Component amount = Component.translatable("foxstweaks.magnetar.xp.amount", String.format("%,d", points), String.format("%,d", (int) level));
        g.drawString(font, amount, x + (w - font.width(amount)) / 2, y + XP_BAR + 3, 0xFFFFFFFF, false);

        Fluid fluid = fluids.stream().filter(this::picked).findFirst().orElse(null);
        Component line = fluids.isEmpty() ? Component.translatable("foxstweaks.magnetar.xp.no_fluids")
                : fluid == null ? Component.translatable("foxstweaks.magnetar.xp.pick")
                : Component.translatable("foxstweaks.magnetar.xp.as", fluidName(fluid), modName(BuiltInRegistries.FLUID.getKey(fluid).getNamespace()));
        GuiKitTheme.drawClippedText(g, font, line, x, right, y + XP_NAME, theme.text, false);

        MagnetBlocker now = area.settings;
        String state = !now.enabled() ? "off" : !now.active() ? "waits"
                // What becomes of the orbs comes before why nothing leaves.
                : xp.collects() && full ? xp.voids() && ServerConfig.magnetAllowVoid() ? "voiding" : "full"
                : fluid != null && collector != null && collector.xp().stuck() ? "stuck"
                : !xp.collects() ? "idle" : fluid == null ? "stores" : "active";
        devXpState = state;
        GuiKitTheme.drawClippedText(g, font, Component.translatable("foxstweaks.magnetar.xp.state." + state), x, right,
                y + XP_FLUIDS + fluidRows() * 18 + 4, state.equals("active") || state.equals("stores") ? theme.accentBlue : theme.error, false);
    }

    /** A modded inventory may only answer on the server, so anything with a block entity can be picked. */
    private boolean takesItems(Direction side) {
        BlockPos pos = area.settings.at().pos().relative(side);
        return minecraft.level.getCapability(Capabilities.ItemHandler.BLOCK, pos, side.getOpposite()) != null
                || minecraft.level.getBlockEntity(pos) != null;
    }

    private Component destination() {
        return toMe() ? meLabel("network") : Component.empty().append(sideName(chosen())).append(": ").append(blockName(chosen()));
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

    @Override
    protected void init() {
        theme = FoxKit.PREFS.loadTheme();
        // Laid out anew, also without the screen event that does this.
        FoxKit.POPOVERS.forget(this);
        popover = null;
        boolean entry = panel.editing() >= 0;
        // The side has a line of its own above the list or the entry, a setting one above the list.
        int above = open == Tab.OUTPUT || open == Tab.VOID && !entry ? BODY + LINE : BODY;
        panel.tools(open == Tab.COLLECT ? 1 : 0);
        panel.describe(open != Tab.COLLECT ? null : collect.whitelist() ? "white" : "black", () -> false);
        int body = switch (open) {
            case AREA -> AREA_H;
            case XP -> XP_FLUIDS + fluidRows() * 18 + XP_BELOW;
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
                if (added) {
                    panel.open(r.size() - 1);
                    opener.onPress();
                }
            }, FilterPanel.PRIORITY, "foxstweaks.item_collector.output.help");
        };
        h = above + body + MARGIN;
        left = move.x((width - W) / 2, W, width);
        top = move.y(MagnetScreen.place(height, h), h, height);

        int x = left + MARGIN, y = top + BODY;
        tab(Tab.AREA, MagnetBlocks.ITEM_COLLECTOR.get().asItem());
        tab(Tab.COLLECT, Items.CHEST);
        tab(Tab.VOID, Items.LAVA_BUCKET);
        tab(Tab.OUTPUT, Items.BARREL);
        tab(Tab.XP, Items.EXPERIENCE_BOTTLE);
        addRenderableWidget(new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, this::theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode);
            rebuildWidgets();
        }, SCALE).trigger(left + W - MARGIN - 16, top + 4));

        if (open == Tab.AREA) {
            initArea(x, y);
            return;
        }

        if (open == Tab.XP) {
            initXp(x, y);
            return;
        }

        if (open == Tab.OUTPUT) {
            output(x, y);
        } else if (open == Tab.VOID && !entry) {
            addRenderableWidget(new ItemButton(this::theme, x, y, ItemButton.word(Component.empty()),
                    "foxstweaks.magnet.protect", () -> {
                        protect = !protect;
                        save();
                    })).toggles(() -> protect).tick(Component.translatable("foxstweaks.magnet.protect"), FilterPanel.WIDTH);
        } else if (open == Tab.COLLECT && !entry) {
            addRenderableWidget(MagnetScreen.listMode(this::theme, x, y, "foxstweaks.item_collector.collect", collect.whitelist(), () -> {
                collect = new MagnetSettings.Filter(!collect.whitelist(), collect.rules());
                save();
                rebuildWidgets();
            }));
        }

        panel.place(x, top + above);

        if (open == Tab.OUTPUT)
            panel.annotate(rule -> AE && rule.me() ? Component.translatable("foxstweaks.sides.letter.me")
                    .withStyle(online() ? ChatFormatting.AQUA : ChatFormatting.RED)
                    : Component.translatable("foxstweaks.sides.letter." + rule.side().orElse(mounted()).getSerializedName()), rule -> {
                if (AE && rule.me())
                    return meLabel("network");
                Direction side = rule.side().orElse(mounted());
                return Component.translatable("foxstweaks.item_collector.output.to", sideName(side), blockName(side));
            });
    }

    /** The area is outlined in the world while its tab is open. */
    @Override
    public boolean blursWorld() {
        return open != Tab.AREA;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // The area is drawn in the world, so nothing dims that while it is being set.
        if (open != Tab.AREA)
            g.fill(0, 0, width, height, 0x68000000);
        theme.drawPanel(g, left, top, W, h);
        GuiKitTheme.drawClippedText(g, font, Component.empty().append(title).append(": ").append(ItemButton.titled(this, Component.translatable(key(open)))),
                left + MARGIN + 1, left + W - MARGIN - 20, top + 8, theme.text, false);

        if (open == Tab.OUTPUT)
            GuiKitTheme.drawClippedText(g, font, target(), left + MARGIN + 23, left + W - MARGIN, top + BODY + 5,
                    toMe() && !online() ? theme.error : theme.text, false);

        if (open.lists()) {
            panel.drawSlots(g);
            return;
        }

        int x = left + MARGIN, y = top + BODY;
        if (open == Tab.XP) {
            drawXp(g, x, y);
            return;
        }

        area.labels(g, x, y + STEPPERS, FilterPanel.WIDTH, LABEL);
        GuiKitTheme.drawClippedText(g, font, working(), x, x + FilterPanel.WIDTH, y + STATE,
                area.settings.active() && area.canEdit ? theme.accentBlue : theme.error, false);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);

        // Under an open popover nothing is pointed at.
        if (FoxKit.POPOVERS.open(this) != null)
            mouseX = mouseY = -1;

        if (open == Tab.XP)
            return;

        if (open.lists()) {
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
        } else if (open.lists() && panel.clicked(mouseX, mouseY, button)) {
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
        return open.lists() && panel.scrolled(mouseX, mouseY, scrollY) || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (open.lists() && panel.keyPressed(keyCode, scanCode))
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
        return open.lists() && panel.released(mouseX, mouseY, button) || super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public void removed() {
        panel.release();
    }

    @Override
    public FilterPanel ghostPanel() {
        return open.lists() ? panel : null;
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
    public void devXp() {
        show(Tab.XP);
    }

    /** For client/dev/MagnetCheck. */
    public void devCollect() {
        show(Tab.COLLECT);
    }

    /** For client/dev/MagnetCheck: opens the tab's popover, as its button does. */
    public void devPopover() {
        opener.onPress();
    }

    /** For client/dev/MagnetCheck. */
    public void devRedstone() {
        redstone.onPress();
    }

    public String devRedstoneMode() {
        return area.settings.redstone().name().toLowerCase(Locale.ROOT);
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
