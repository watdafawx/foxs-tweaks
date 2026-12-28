package dev.watdafawx.foxstweaks.client;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

import dev.watdafawx.foxstweaks.FoxsTweaksItems;
import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.magnet.CollectorXp;
import dev.watdafawx.foxstweaks.magnet.FilterList;
import dev.watdafawx.foxstweaks.magnet.ItemCollectorBlock;
import dev.watdafawx.foxstweaks.magnet.ItemCollectorBlockEntity;
import dev.watdafawx.foxstweaks.magnet.LevelPoints;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocker;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Dest;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitCheckbox;
import io.github.watdafawx.foxui.KitPopover;
import io.github.watdafawx.foxui.KitScaleBinding;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The Magnetar's window: its filters, the area it works in, and its experience. Every change is sent at once. It can be
 * dragged aside to see the area in the world.
 */
public class MagnetarScreen extends MagnetWindow {
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen(FoxKit.PREFS, "collector", 320, 240);
    private static final boolean AE = ModList.get().isLoaded("ae2");
    private static final int XP_COLOR = 0xFF5FA82E;
    /** Fluids in a row of the popover. */
    private static final int FLUIDS = 7;

    private enum Tab {
        FILTERS, AREA, XP
    }

    private static Tab open = Tab.FILTERS;
    private final AreaEditor area;
    /** The Area page's own page with the exact numbers. */
    private boolean numbers;
    private FilterList filters = FilterList.MAGNETAR;
    private CollectorXp.Settings xp = CollectorXp.Settings.NONE;
    private final List<Fluid> fluids = CollectorXp.fluids();
    private TextButton store, retrieve;

    MagnetarScreen(MagnetNetwork.MagnetBlockerState state) {
        super(Component.translatable("block.foxstweaks.item_collector"), FoxKit.windowDrag("magnetar"));
        area = new AreaEditor(state, this::theme, this::text);

        // Someone else's: only what the area shows is theirs to see.
        if (!area.canEdit)
            open = Tab.AREA;

        if (collector() != null) {
            filters = collector().filters();
            xp = collector().xp().settings();
        }
    }

    private ItemCollectorBlockEntity collector() {
        return Minecraft.getInstance().level.getBlockEntity(area.settings.at().pos()) instanceof ItemCollectorBlockEntity c ? c : null;
    }

    MagnetBlocker settings() {
        return area.settings;
    }

    private void show(Tab next) {
        panel.close();
        numbers = false;
        open = next;
        rebuildWidgets();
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

    // ---- the window ----

    @Override
    boolean filtering() {
        return open == Tab.FILTERS;
    }

    /** The area is outlined in the world while its page is open. */
    @Override
    boolean watching() {
        return open == Tab.AREA;
    }

    @Override
    boolean editable() {
        return area.canEdit;
    }

    @Override
    int page() {
        return open == Tab.XP ? 117 : numbers ? 85 : 135;
    }

    @Override
    void initTabs() {
        ItemStack[] icons = {new ItemStack(Items.CHEST), new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get()), new ItemStack(Items.EXPERIENCE_BOTTLE)};
        for (Tab t : Tab.values())
            tab(icons[t.ordinal()], "foxstweaks.magnetar.tab." + t.name().toLowerCase(Locale.ROOT), t == open, () -> show(t))
                    .active = t == Tab.AREA || area.canEdit;
    }

    @Override
    void initPage(int x, int y) {
        if (open == Tab.XP)
            initXp(x, y);
        else if (numbers)
            initNumbers(x, y);
        else
            initArea(x, y);
    }

    @Override
    Component heading() {
        if (open == Tab.FILTERS)
            return on() ? title : Component.translatable("foxstweaks.magnet.title.off", title);
        return Component.translatable("foxstweaks.magnetar." + (numbers ? "numbers" : "tab." + open.name().toLowerCase(Locale.ROOT)));
    }

    @Override
    int titleInset() {
        return numbers ? 19 : 0;
    }

    @Override
    boolean on() {
        return area.settings.enabled();
    }

    @Override
    void power() {
        area.change(area.settings.switches(!on(), area.settings.redstone(), area.settings.ownerPasses()));
    }

    @Override
    Component powerTip() {
        return Component.translatable("foxstweaks.magnetar.power.tip");
    }

    @Override
    public KitScaleBinding scaleBinding() {
        return SCALE;
    }

    // ---- filters ----

    @Override
    public FilterList filters() {
        return filters;
    }

    @Override
    public void save(FilterList next) {
        filters = next;
        PacketDistributor.sendToServer(new MagnetNetwork.CollectorFilters(area.settings.at().pos(), next));
    }

    @Override
    public boolean magnetar() {
        return true;
    }

    private String status() {
        return collector() == null ? "unlinked" : collector().status();
    }

    @Override
    public int ae() {
        return !AE ? MagnetNetwork.NO_AE2 : switch (status()) {
            case "unlinked" -> MagnetNetwork.UNLINKED;
            case "offline" -> MagnetNetwork.OFFLINE;
            default -> MagnetNetwork.ONLINE;
        };
    }

    @Override
    public Component network() {
        return meLabel(status()).copy().withStyle(ae() == MagnetNetwork.ONLINE ? ChatFormatting.GREEN : ChatFormatting.RED);
    }

    @Override
    public boolean leftovers() {
        return filters.chest();
    }

    @Override
    public void leftovers(boolean on) {
        save(filters.withChest(on));
    }

    private static Component meLabel(String key) {
        return Component.translatable("foxstweaks.item_collector.me." + key);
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

    private static Component sideName(Direction side) {
        return Component.translatable("foxstweaks.item_collector.side." + side.getSerializedName());
    }

    private Component blockName(Direction side) {
        return minecraft.level.getBlockState(area.settings.at().pos().relative(side)).getBlock().getName();
    }

    private boolean toNetwork(Dest dest) {
        return dest == Dest.ME || dest == Dest.AUTO && ae() > MagnetNetwork.UNLINKED;
    }

    @Override
    public ItemButton.Art picture(Dest dest) {
        ItemStack block = toNetwork(dest) ? aeIcon() : neighbour(dest.side(mounted()));
        return block.isEmpty() ? ItemButton.mono("box") : ItemButton.item(block);
    }

    @Override
    public Component place(Dest dest) {
        Direction side = dest.side(mounted());
        Component name = toNetwork(dest) ? meLabel("network") : Component.empty().append(sideName(side)).append(": ").append(blockName(side));
        return dest == Dest.AUTO ? Component.translatable("foxstweaks.sides.auto", name) : name;
    }

    @Override
    public Component shortPlace(Dest dest) {
        return toNetwork(dest) ? Component.literal("AE2") : sideName(dest.side(mounted()));
    }

    @Override
    public String letter(Dest dest) {
        return Component.translatable("foxstweaks.sides.letter." + dest.side(mounted()).getSerializedName()).getString();
    }

    private static Component mountedNote(Direction side, Direction mounted) {
        return side == mounted ? Component.translatable("foxstweaks.sides.mounted").withStyle(ChatFormatting.GRAY) : null;
    }

    /** The mounted block is stored as such, so it stays right wherever the Magnetar is put. */
    @Override
    public void pickPlace(AbstractWidget anchor, Component title, Supplier<Dest> now, boolean auto, boolean network, Consumer<Dest> set) {
        var sides = new SidePopover(this::theme, title, () -> place(now.get()), auto || network)
                .sides(this::neighbour, this::blockName, this::takesItems, () -> now.get() == Dest.AUTO || now.get() == Dest.ME ? null
                        : now.get().side(mounted()), side -> mountedNote(side, mounted()), side -> set.accept(side == mounted() ? Dest.MOUNTED : Dest.of(side)));

        if (network)
            sides.extra(0, MagnetWindow::aeIcon, meLabel("network"), this::network, () -> now.get() == Dest.ME, () -> set.accept(Dest.ME));
        if (auto)
            sides.extra(0, () -> new ItemStack(Items.COMPASS), Component.translatable("foxstweaks.sides.auto.short"),
                    () -> Component.translatable("foxstweaks.sides.auto.tip"), () -> now.get() == Dest.AUTO, () -> set.accept(Dest.AUTO));

        sides.popover().attach(FoxKit.POPOVERS, this).open(anchor, KitPopover.Side.BELOW, width, height);
    }

    /** A modded inventory may only answer on the server, so anything with a block entity can be picked. */
    private boolean takesItems(Direction side) {
        BlockPos pos = area.settings.at().pos().relative(side);
        return minecraft.level.getCapability(Capabilities.ItemHandler.BLOCK, pos, side.getOpposite()) != null
                || minecraft.level.getBlockEntity(pos) != null;
    }

    // ---- area ----

    private void area(Supplier<MagnetBlocker> next) {
        area.change(next.get());
        rebuildWidgets();
    }

    private KitCheckbox areaTick(int x, int y, int w, String key, boolean on, Supplier<MagnetBlocker> next) {
        var box = tick(x, y, w, key, on, now -> area(next));
        box.active = area.canEdit;
        return box;
    }

    private void initArea(int x, int y) {
        // What is shown; a press starts from the settings of that moment.
        MagnetBlocker now = area.settings;
        areaTick(x, y, WIDTH, "foxstweaks.magnetar.collects", now.collects(), () -> area.settings.modes(area.settings.magnets(), !now.collects()));
        areaTick(x, y + 15, WIDTH, "foxstweaks.magnetar.magnets", now.magnets(), () -> area.settings.modes(!now.magnets(), area.settings.collects()));
        // Only means something while magnets are blocked.
        areaTick(x + 12, y + 30, WIDTH - 12, "foxstweaks.magnetar.own", now.ownerPasses(),
                () -> area.settings.switches(area.settings.enabled(), area.settings.redstone(), !now.ownerPasses())).active = area.canEdit && now.magnets();

        button(x, y + 48, WIDTH, "foxstweaks.magnet.zone.adjust", () -> area.shapeInWorld(() -> minecraft.setScreen(this))).active = area.canEdit;
        button(x, y + 66, 80, "foxstweaks.magnetar.mark", area::markCorners).active = area.canEdit;
        Vec3i size = now.size();
        var sized = addRenderableWidget(new TextButton(this::theme, x + 82, y + 66, 80,
                Component.literal(size.getX() + " x " + size.getY() + " x " + size.getZ()), () -> {
                    numbers = true;
                    rebuildWidgets();
                })).more().tip(() -> Component.translatable("foxstweaks.magnetar.numbers.tip"));
        sized.active = area.canEdit;

        String shape = "foxstweaks.magnetar.shape." + now.shape().name().toLowerCase(Locale.ROOT);
        var shapes = addRenderableWidget(new TextButton(this::theme, x, y + 84, 80, Component.translatable(shape),
                () -> area(() -> area.settings.shaped(MagnetBlocker.Shape.values()[(now.shape().ordinal() + (Screen.hasShiftDown() ? 2 : 1)) % 3]))))
                .tip(() -> Component.translatable(shape + ".tip"));
        shapes.active = area.canEdit;
        tick(x + 84, y + 85, 78, "foxstweaks.magnetar.outline", area.pinned(), on -> area.togglePin());

        String redstone = "foxstweaks.magnetar.redstone." + now.redstone().name().toLowerCase(Locale.ROOT);
        addRenderableWidget(new TextButton(this::theme, x, y + 105, WIDTH, Component.translatable(redstone), () -> {
            area.nextRedstone();
            rebuildWidgets();
        }).tall(18).icon(area::redstoneArt).tip(() -> Component.translatable(redstone + ".tip"))).active = area.canEdit;
    }

    private void initNumbers(int x, int y) {
        back(() -> numbers = false);

        int third = WIDTH / 3;
        for (int i = 0; i < 3; i++) {
            Vec3i size = AreaEditor.SIZES[i];
            preset(x + i * third, y, third - (i < 2 ? 1 : 0), "preset." + AreaEditor.SIZE_NAMES[i], () -> area.sized(size))
                    .litWhile(() -> area.sized(size).equals(area.settings));
        }

        area.steppers(this::addRenderableWidget, x, y + 30, WIDTH, 26);
        preset(x, y + 69, third - 1, "preset.square", area::square);
        preset(x + third, y + 69, third - 1, "preset.centre", area::centred);
        preset(x + 2 * third, y + 69, third, "preset.above", area::onFloor);
    }

    private TextButton preset(int x, int y, int w, String key, Supplier<MagnetBlocker> next) {
        return button(x, y, w, text(key), () -> area(next));
    }

    /** What it is doing, or why it does nothing. */
    private Component working() {
        MagnetBlocker now = area.settings;

        if (!area.canEdit)
            return Component.translatable(text("read_only"), now.ownerName());

        if (!now.magnets() && !now.collects() && now.active())
            return Component.translatable("foxstweaks.magnetar." + (xp.collects() ? "xp.only" : "idle"));

        if (now.collects() && now.active() && ae() < MagnetNetwork.OFFLINE && filters.filters().isEmpty()
                && !takesItems(filters.rest().to().side(mounted())))
            return Component.translatable("foxstweaks.magnetar." + (now.magnets() ? "both." : "") + "no_inventory");

        return Component.translatable(text("status." + (!now.enabled() ? "off" : now.active() ? "active"
                : now.powered() ? "powered" : "unpowered")));
    }

    // ---- experience ----

    private void saveXp(CollectorXp.Settings next) {
        xp = next;
        PacketDistributor.sendToServer(new MagnetNetwork.CollectorXpSave(area.settings.at().pos(), xp));
        rebuildWidgets();
    }

    private void initXp(int x, int y) {
        tick(x, y, WIDTH, "foxstweaks.magnetar.xp.collect", xp.collects(), on -> saveXp(xp.collecting(on)));
        tick(x, y + 15, WIDTH, "foxstweaks.magnetar.xp.void", xp.voids(), on -> saveXp(xp.voiding(on))).active = ServerConfig.magnetAllowVoid();

        store = button(x, y + 50, 80, "foxstweaks.magnetar.xp.store", () -> move(true));
        retrieve = button(x + 82, y + 50, 80, "foxstweaks.magnetar.xp.retrieve", () -> move(false));

        var to = new TextButton[1];
        to[0] = addRenderableWidget(new TextButton(this::theme, x, y + 69, WIDTH, () -> Component.translatable("foxstweaks.magnetar.xp.to", xpTarget()),
                () -> pickTank(to[0]))).tall(18).icon(() -> {
                    ItemStack block = xp.me() ? aeIcon() : takesFluid(xpSide()) ? neighbour(xpSide()) : ItemStack.EMPTY;
                    return block.isEmpty() ? ItemButton.mono("box") : ItemButton.item(block);
                }).mayCut().tip(() -> Component.empty().append(xpTarget()).append("\n")
                        .append(Component.translatable("foxstweaks.magnetar.xp.sides.tip").withStyle(ChatFormatting.GRAY)));

        Fluid sent = sent();
        var as = new TextButton[1];
        as[0] = addRenderableWidget(new TextButton(this::theme, x, y + 88, WIDTH, fluids.isEmpty() ? Component.translatable("foxstweaks.magnetar.xp.no_fluids")
                : sent == null ? Component.translatable("foxstweaks.magnetar.xp.unsent")
                : Component.translatable("foxstweaks.magnetar.xp.as", fluidName(sent)), () -> pickFluid(as[0]))).tall(18)
                .icon(() -> sent == null ? ItemButton.item(new ItemStack(Items.BARRIER)) : fluidArt(sent)).mayCut()
                .tip(() -> Component.translatable(fluids.isEmpty() ? "foxstweaks.magnetar.xp.no_fluids" : "foxstweaks.magnetar.xp.as.tip"));
        as[0].active = !fluids.isEmpty();
    }

    private void move(boolean in) {
        PacketDistributor.sendToServer(new MagnetNetwork.CollectorXpMove(area.settings.at().pos(), in,
                Screen.hasControlDown() ? MagnetNetwork.CollectorXpMove.ALL : Screen.hasShiftDown() ? 10 : 1));
    }

    private void pickTank(AbstractWidget anchor) {
        var sides = new SidePopover(this::theme, Component.translatable("foxstweaks.magnetar.xp.sides"), this::xpTarget, AE)
                .sides(this::neighbour, this::blockName, this::takesFluid, () -> xp.me() || !takesFluid(xpSide()) ? null : xpSide(),
                        side -> mountedNote(side, mounted()),
                        side -> saveXp(xp.to(side == mounted() ? Optional.empty() : Optional.of(side), false)));
        if (AE)
            sides.extra(0, MagnetWindow::aeIcon, meLabel("network"), this::network, () -> xp.me(), () -> saveXp(xp.to(Optional.empty(), true)));

        sides.popover().attach(FoxKit.POPOVERS, this).open(anchor, KitPopover.Side.ABOVE, width, height);
    }

    /** Every XP fluid there is, and none of them. */
    private void pickFluid(AbstractWidget anchor) {
        var popover = new KitPopover(this::theme, FLUIDS * 18, 0).title(Component.translatable("foxstweaks.magnetar.xp.pick")).maxContentHeight(108);
        popover.add(new ItemButton(this::theme, 0, 0, ItemButton.item(new ItemStack(Items.BARRIER)), "foxstweaks.magnetar.xp.unsent",
                () -> saveXp(xp.as(Optional.empty()))), 0, 0).litWhile(() -> sent() == null);

        for (int i = 0; i < fluids.size(); i++) {
            Fluid fluid = fluids.get(i);
            var id = BuiltInRegistries.FLUID.getKey(fluid);
            popover.add(new ItemButton(this::theme, 0, 0, ItemButton.SIZE, fluidArt(fluid), fluidName(fluid),
                    () -> saveXp(xp.as(Optional.of(id)))), (i + 1) % FLUIDS * 18, (i + 1) / FLUIDS * 18)
                    .litWhile(() -> fluid == sent())
                    // Many of them have the same name, so the mod is what tells them apart.
                    .explain(() -> Component.empty().append(Component.literal(modName(id.getNamespace())).withStyle(ChatFormatting.BLUE))
                            .append("\n").append(Component.translatable("foxstweaks.magnetar.xp.rate", CollectorXp.rate(fluid))));
        }

        popover.attach(FoxKit.POPOVERS, this).open(anchor, KitPopover.Side.ABOVE, width, height);
    }

    /** The fluid that was picked, or null. */
    private Fluid sent() {
        return fluids.stream().filter(f -> xp.fluid().equals(Optional.of(BuiltInRegistries.FLUID.getKey(f)))).findFirst().orElse(null);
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

    private Component xpTarget() {
        return xp.me() ? meLabel("network") : !takesFluid(xpSide()) ? Component.translatable("foxstweaks.magnetar.xp.sides.none")
                : Component.empty().append(sideName(xpSide())).append(": ").append(blockName(xpSide()));
    }

    /** A modded tank may only answer on the server, so of the rest only what is known to hold items is left out. */
    private boolean takesFluid(Direction side) {
        BlockPos pos = area.settings.at().pos().relative(side);
        return minecraft.level.getCapability(Capabilities.FluidHandler.BLOCK, pos, side.getOpposite()) != null
                || minecraft.level.getBlockEntity(pos) != null
                && minecraft.level.getCapability(Capabilities.ItemHandler.BLOCK, pos, side.getOpposite()) == null;
    }

    /** For client/dev/MagnetCheck: which line the page showed last. */
    public String devXpState = "";

    private void drawXp(GuiGraphics g, int x, int y) {
        var collector = collector();
        int points = collector == null ? 0 : collector.xp().points();
        boolean full = collector != null && collector.xp().full();
        int bar = y + 33;

        store.active = !full && (minecraft.player.experienceLevel > 0 || minecraft.player.experienceProgress > 0);
        retrieve.active = points > 0;

        g.fill(x, bar, x + WIDTH, bar + 14, theme.dark ? 0xFF08080C : 0xFF3C3D4A);
        g.fill(x + 1, bar + 1, x + WIDTH - 1, bar + 13, 0xFF1B1D22);
        // How far into the level, as the game's own bar: against all it can hold it would never move.
        int level = LevelPoints.level(points);
        double part = (points - LevelPoints.total(level)) / (double) (LevelPoints.total(level + 1) - LevelPoints.total(level));
        g.fill(x + 1, bar + 1, x + 1 + (int) (part * (WIDTH - 2)), bar + 13, XP_COLOR);
        Component amount = Component.translatable("foxstweaks.magnetar.xp.amount", String.format("%,d", points), String.format("%,d", level));
        g.drawString(font, amount, x + (WIDTH - font.width(amount)) / 2, bar + 3, 0xFFFFFFFF, false);

        MagnetBlocker now = area.settings;
        Fluid fluid = sent();
        String state = !now.enabled() ? "off" : !now.active() ? "waits"
                // What becomes of the orbs comes before why nothing leaves.
                : xp.collects() && full ? xp.voids() && ServerConfig.magnetAllowVoid() ? "voiding" : "full"
                : fluid != null && collector != null && collector.xp().stuck() ? "stuck"
                : !xp.collects() ? "idle" : fluid == null ? "stores" : "active";
        devXpState = state;
        GuiKitTheme.drawClippedText(g, font, Component.translatable("foxstweaks.magnetar.xp.state." + state), x, x + WIDTH,
                y + 109, state.equals("active") || state.equals("stores") ? theme.accentBlue : theme.error, false);
    }

    // ---- drawing ----

    @Override
    void drawPage(GuiGraphics g, int x, int y) {
        if (open == Tab.XP) {
            drawXp(g, x, y);
        } else if (numbers) {
            area.labels(g, x, y + 30, WIDTH, 26);
        } else {
            GuiKitTheme.drawClippedText(g, font, working(), x, x + WIDTH, y + 127,
                    area.settings.active() && area.canEdit ? theme.accentBlue : theme.error, false);
        }
    }

    @Override
    void overPage(GuiGraphics g, int x, int y, int mouseX, int mouseY) {
        if (open == Tab.AREA && !numbers && !area.settings.ownerName().isEmpty() && mouseX >= x && mouseX < x + WIDTH && mouseY >= y + 125
                && mouseY < y + 136)
            g.renderTooltip(font, Component.translatable(text("owner"), area.settings.ownerName()), mouseX, mouseY);
    }

    // ---- hooks for client/dev/MagnetCheck ----

    /** Opens a page: filters, area, xp. */
    public void devShow(String tab) {
        show(Tab.valueOf(tab.toUpperCase(Locale.ROOT)));
    }

    public void devNumbers() {
        numbers = true;
        rebuildWidgets();
    }

    public void devSteppers() {
        area.devSteppers();
    }

    public void devModes(boolean magnets, boolean collects) {
        area.change(area.settings.modes(magnets, collects));
        rebuildWidgets();
    }

    public String devRedstoneMode() {
        return area.settings.redstone().name().toLowerCase(Locale.ROOT);
    }

    public CollectorXp.Settings devXp() {
        return xp;
    }

    public void devClickInventory(int slot) {
        panel.clickInventory(slot);
    }
}
