package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.FoxsTweaksItems;
import dev.watdafawx.foxstweaks.ServerConfig;
import org.anti_ad.mc.ipn.api.IPNButton;
import org.anti_ad.mc.ipn.api.IPNGuiHint;
import org.anti_ad.mc.ipn.api.IPNPlayerSideOnly;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.magnet.CollectorXp;
import dev.watdafawx.foxstweaks.magnet.FilterList;
import dev.watdafawx.foxstweaks.magnet.ItemCollectorBlock;
import dev.watdafawx.foxstweaks.magnet.ItemCollectorBlockEntity;
import dev.watdafawx.foxstweaks.magnet.LevelPoints;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocker;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Action;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Dest;
import dev.watdafawx.foxstweaks.magnet.MagnetMenu;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import dev.watdafawx.foxstweaks.magnet.Outputs;
import io.github.watdafawx.foxui.KitPopover;
import io.github.watdafawx.foxui.KitScaleBinding;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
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
 * The Magnetar's window: the area it works in, its experience and its filters, with where everything goes in the panel at the
 * right. Every change is sent at once. It can be dragged aside to see the area in the world.
 */
@IPNPlayerSideOnly
@IPNGuiHint(button = IPNButton.SORT, bottom = MagnetWindow.IPN_BELOW)
@IPNGuiHint(button = IPNButton.SORT_COLUMNS, bottom = MagnetWindow.IPN_BELOW)
@IPNGuiHint(button = IPNButton.SORT_ROWS, bottom = MagnetWindow.IPN_BELOW)
@IPNGuiHint(button = IPNButton.MOVE_TO_CONTAINER, horizontalOffset = MagnetWindow.IPN_AWAY)
@IPNGuiHint(button = IPNButton.MOVE_TO_PLAYER, horizontalOffset = MagnetWindow.IPN_AWAY)
@IPNGuiHint(button = IPNButton.CONTINUOUS_CRAFTING, horizontalOffset = MagnetWindow.IPN_AWAY)
@IPNGuiHint(button = IPNButton.PROFILE_SELECTOR, hide = true)
public class MagnetarScreen extends MagnetWindow implements OutputsPanel.Host {
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen(FoxKit.PREFS, "collector", 320, 240);
    private static final boolean AE = ModList.get().isLoaded("ae2");
    private static final int H = 236, XP_COLOR = 0xFF5FA82E;
    /** Parts of the window: the switches, the experience. Parts of the panel: the net, what is below it. */
    private static final int ICONS = 49, XP_AT = 76, NET = 20, LEGEND = 101, HINT = 124, BUTTONS = 136;
    /** Fluids in a row of the popover. */
    private static final int FLUIDS = 7;

    private final AreaEditor area;
    private final OutputsPanel net = new OutputsPanel(this::theme, this);
    private FilterList filters = FilterList.MAGNETAR;
    private CollectorXp.Settings xp = CollectorXp.Settings.NONE;
    private final List<Fluid> fluids = CollectorXp.fluids();
    private TextButton store, retrieve;
    private ItemButton shape;
    /** The area was changed with this window open: it is worth seeing. */
    private boolean shaping;

    MagnetarScreen(MagnetMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, FoxKit.windowDrag("magnetar"));
        area = new AreaEditor(menu.magnetar, this::theme);

        MagnetarScreen was = before(MagnetarScreen.class);
        if (was != null && was.area.settings.at().equals(area.settings.at())) {
            resume(was);
            shaping = was.shaping;
        }

        if (collector() != null) {
            filters = collector().filters();
            xp = collector().xp().settings();
        }
    }

    @Override
    void askOpen() {
        PacketDistributor.sendToServer(new MagnetNetwork.MagnetarOpen(area.settings.at().pos()));
    }

    private @Nullable ItemCollectorBlockEntity collector() {
        return Minecraft.getInstance().level.getBlockEntity(area.settings.at().pos()) instanceof ItemCollectorBlockEntity c ? c : null;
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

    // ---- the window ----

    /** The area is outlined in the world all along, and in plain sight once it is being changed. */
    @Override
    boolean watching() {
        return shaping || area.pinned();
    }

    @Override
    public boolean editable() {
        return area.canEdit;
    }

    @Override
    int height() {
        return H;
    }

    @Override
    int sideHeight() {
        return H;
    }

    @Override
    public int row() {
        return 104;
    }

    @Override
    public int inventory() {
        return MagnetMenu.MAGNETAR_Y;
    }

    @Override
    ItemStack sideIcon() {
        return new ItemStack(Items.BARREL);
    }

    @Override
    String sideKey() {
        return "foxstweaks.outputs";
    }

    /** Someone else's says whose. */
    @Override
    Component heading() {
        return area.canEdit ? title : Component.translatable("foxstweaks.magnet_blocker.read_only", area.settings.ownerName());
    }

    @Override
    boolean trouble() {
        return area.settings.enabled() && idle();
    }

    @Override
    List<Component> about() {
        List<Component> lines = new ArrayList<>(List.of(title,
                working().copy().withStyle(area.settings.active() && !idle() ? ChatFormatting.GREEN : ChatFormatting.RED)));
        if (!area.settings.ownerName().isEmpty())
            lines.add(Component.translatable("foxstweaks.magnet_blocker.owner", area.settings.ownerName()).withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("foxstweaks.magnetar.drag").withStyle(ChatFormatting.DARK_GRAY));
        return lines;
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
        return Component.empty().append(Component.translatable("foxstweaks.magnetar.power.tip")).append("\n").append(working());
    }

    @Override
    public KitScaleBinding scaleBinding() {
        return SCALE;
    }

    @Override
    void initWindow(int x, int y) {
        area.steppers(this::addRenderableWidget, x, y + 20);

        MagnetBlocker now = area.settings;
        int at = y + ICONS;
        icon(0, at, ItemButton.item(new ItemStack(Items.CHEST)), "foxstweaks.magnetar.collects", () -> area.settings.collects(),
                () -> area(area.settings.modes(area.settings.magnets(), !area.settings.collects())));
        icon(1, at, ItemButton.item(new ItemStack(Items.BARRIER)), "foxstweaks.magnetar.magnets", () -> area.settings.magnets(),
                () -> area(area.settings.modes(!area.settings.magnets(), area.settings.collects())));
        // Only means something while magnets are stopped.
        icon(2, at, ItemButton.item(new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get())), "foxstweaks.magnetar.own", () -> area.settings.ownerPasses(),
                () -> area(area.settings.switches(area.settings.enabled(), area.settings.redstone(), !area.settings.ownerPasses())))
                .active = area.canEdit && now.magnets();

        String form = now.shape().name().toLowerCase(Locale.ROOT), key = "foxstweaks.magnetar.shape." + form;
        shape = icon(3, at, ItemButton.mono(form), key, null, () -> {
            shaping = true;
            area.nextShape();
            rebuildWidgets();
        }).explain(() -> Component.empty().append(Component.translatable(key + ".tip")).append("\n").append(Component.translatable("foxstweaks.magnetar.shape.more")));
        icon(4, at, ItemButton.mono("outlines"), "foxstweaks.magnetar.outline", area::pinned, area::togglePin).active = true;
        icon(5, at, ItemButton.mono("mark"), "foxstweaks.magnetar.mark", null, () -> area.markCorners(this::comeBack));
        icon(6, at, ItemButton.mono("adjust"), "foxstweaks.magnet.zone.adjust", null, () -> area.shapeInWorld(this::comeBack));
        icon(7, at, area.redstoneArt(), "foxstweaks.magnetar.redstone." + now.redstone().name().toLowerCase(Locale.ROOT), null, () -> {
            area.nextRedstone();
            rebuildWidgets();
        });

        var collect = addRenderableWidget(new ItemButton(this::theme, x, y + XP_AT, ItemButton.item(new ItemStack(Items.EXPERIENCE_BOTTLE)),
                "foxstweaks.magnetar.xp.collect", () -> saveXp(xp.collecting(!xp.collects())))).square(20).toggles(() -> xp.collects());
        collect.active = area.canEdit;
        // Either side of the bar: - takes levels out of the Magnetar, + puts them in.
        retrieve = button(x + 22, y + XP_AT, 20, "foxstweaks.magnetar.xp.retrieve", () -> move(false)).sign(false).tall(20);
        store = button(x + WIDTH - 20, y + XP_AT, 20, "foxstweaks.magnetar.xp.store", () -> move(true)).sign(true).tall(20);
    }

    @Override
    void drawWindow(GuiGraphics g, int x, int y) {
        area.labels(g, x, y + 20);
        theme.drawDivider(g, x, y + 71, WIDTH);
        theme.drawDivider(g, x, y + 100, WIDTH);
        drawXp(g, x + 44, y + XP_AT, WIDTH - 66);
    }

    @Override
    void overWindow(GuiGraphics g, int x, int y, int mouseX, int mouseY) {
        if (mouseX < x + 44 || mouseX >= x + WIDTH - 22 || mouseY < y + XP_AT || mouseY >= y + XP_AT + 20)
            return;

        int points = points();
        g.renderComponentTooltip(font, List.of(Component.translatable("foxstweaks.magnetar.xp.amount", String.format("%,d", points),
                String.format("%,d", LevelPoints.level(points))), xpState().copy().withStyle(xpFine() ? ChatFormatting.GRAY : ChatFormatting.RED)), mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 1 && FoxKit.POPOVERS.open(this) == null && shape.active && shape.isMouseOver(mouseX, mouseY)) {
            pickSize();
            return true;
        }
        if (super.mouseClicked(mouseX, mouseY, button)) {
            shaping |= getFocused() instanceof Stepper s && area.owns(s);
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        MagnetBlocker was = area.settings;
        boolean done = super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        shaping |= !was.equals(area.settings);
        return done;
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
        return Component.translatable("foxstweaks.item_collector.me." + status())
                .withStyle(ae() == MagnetNetwork.ONLINE ? ChatFormatting.GREEN : ChatFormatting.RED);
    }

    private Direction mounted() {
        var state = minecraft.level.getBlockState(area.settings.at().pos());
        return state.hasProperty(ItemCollectorBlock.FACING) ? state.getValue(ItemCollectorBlock.FACING) : Direction.DOWN;
    }

    @Override
    public Component blockName(Direction side) {
        return minecraft.level.getBlockState(area.settings.at().pos().relative(side)).getBlock().getName();
    }

    @Override
    public Component place(Dest dest) {
        if (dest == Dest.ME || dest == Dest.AUTO && ae() > MagnetNetwork.UNLINKED)
            return Component.translatable("foxstweaks.item_collector.me.network");

        Direction side = dest.side(mounted());
        return Component.empty().append(Component.translatable("foxstweaks.item_collector.side." + side.getSerializedName())).append(": ")
                .append(blockName(side));
    }

    // ---- outputs ----

    @Override
    public Outputs outputs() {
        return new Outputs(filters, xp, mounted(), ae() > MagnetNetwork.UNLINKED);
    }

    @Override
    public void save(Outputs next) {
        if (!next.filters().equals(filters))
            save(next.filters());
        if (!next.xp().equals(xp))
            saveXp(next.xp());
    }

    @Override
    public int selected() {
        return panel.selected();
    }

    @Override
    public @Nullable ResourceLocation fluid() {
        return fluids.isEmpty() ? null : BuiltInRegistries.FLUID.getKey(fluids.getFirst());
    }

    @Override
    public ItemStack picture(Dest face) {
        return face == Dest.ME ? aeIcon()
                : new ItemStack(minecraft.level.getBlockState(area.settings.at().pos().relative(face.side(mounted()))).getBlock());
    }

    /** A modded block may only answer on the server, so one with a block entity counts, unless it is known to hold only the other. */
    @Override
    public boolean takes(Direction side, boolean fluid) {
        BlockPos pos = area.settings.at().pos().relative(side);
        boolean items = minecraft.level.getCapability(Capabilities.ItemHandler.BLOCK, pos, side.getOpposite()) != null;
        boolean tank = minecraft.level.getCapability(Capabilities.FluidHandler.BLOCK, pos, side.getOpposite()) != null;
        return fluid ? tank || !items && minecraft.level.getBlockEntity(pos) != null : items || minecraft.level.getBlockEntity(pos) != null;
    }

    @Override
    void initSide(int x, int y) {
        net.place(this::addRenderableWidget, x + (SIDE_INNER - OutputsPanel.NET) / 2, y + NET, AE);

        int at = y + BUTTONS;
        var extra = addRenderableWidget(new TextButton(this::theme, x, at, SIDE_INNER, () -> Component.translatable("foxstweaks.magnetar.xp.extra."
                + (voidsXp() ? "void" : "keep")), () -> saveXp(xp.voiding(!xp.voids())))).tall(15).tight()
                .tip(() -> Component.translatable("foxstweaks.magnetar.xp.extra." + (voidsXp() ? "void" : "keep") + ".tip"));
        extra.active = area.canEdit && ServerConfig.magnetAllowVoid();

        var as = new TextButton[1];
        as[0] = addRenderableWidget(new TextButton(this::theme, x, at + 17, SIDE_INNER, () -> fluids.isEmpty() ? Component.translatable("foxstweaks.magnetar.xp.no_fluids")
                : Component.translatable("foxstweaks.magnetar.xp.fluid", sent() == null ? Component.translatable("foxstweaks.magnetar.xp.fluid.none") : fluidName(sent())),
                () -> pickFluid(as[0]))).tall(15).tight().mayCut().tip(() -> Component.translatable(fluids.isEmpty() ? "foxstweaks.magnetar.xp.no_fluids.tip"
                        : "foxstweaks.magnetar.xp.as.tip"));
        as[0].active = area.canEdit && !fluids.isEmpty();

        // For every filter at once, and with AE2 about where things go.
        choice(x, at + 35, "protect", () -> filters.protect(), () -> save(filters.withProtect(!filters.protect())), Items.DIAMOND_SWORD);
        if (AE)
            choice(x, at + 54, "chest", () -> filters.chest(), () -> save(filters.withChest(!filters.chest())), Items.CHEST);
    }

    private void choice(int x, int y, String key, java.util.function.BooleanSupplier on, Runnable flip, net.minecraft.world.item.Item item) {
        addRenderableWidget(new ItemButton(this::theme, x, y, ItemButton.item(new ItemStack(item)), "foxstweaks.filter." + key, flip).toggles(on)
                .label(Component.translatable("foxstweaks.filter." + key + ".short"), SIDE_INNER)).active = area.canEdit;
    }

    @Override
    void drawSide(GuiGraphics g, int x, int y) {
        g.drawString(font, Component.translatable("foxstweaks.outputs"), x + 1, y + 7, theme.text, false);
        net.legend(g, font, x + 1, y + LEGEND);
        g.drawString(font, Component.translatable("foxstweaks.outputs.cycle"), x + 1, y + HINT, theme.muted, false);

        int at = y + BUTTONS + (AE ? 74 : 55);
        for (var row : font.split(xpState(), SIDE_INNER)) {
            if (at + 8 <= y + H - 5)
                g.drawString(font, row, x + 1, at, xpFine() ? theme.muted : theme.error, false);
            at += 9;
        }
    }

    // ---- area ----

    private void area(MagnetBlocker next) {
        area.change(next);
        rebuildWidgets();
    }

    /** Ready-made sizes and places, on a right click on the shape. */
    private void pickSize() {
        var popover = new KitPopover(this::theme, 150, 0).title(Component.translatable("foxstweaks.magnetar.numbers"));
        for (int i = 0; i < 3; i++) {
            Vec3i size = AreaEditor.SIZES[i];
            preset(popover, i, 0, "preset." + AreaEditor.SIZE_NAMES[i], () -> area.sized(size)).litWhile(() -> area.sized(size).equals(area.settings));
        }
        preset(popover, 0, 1, "preset.square", area::square);
        preset(popover, 1, 1, "preset.centre", area::centred);
        preset(popover, 2, 1, "preset.above", area::onFloor);
        popover.attach(FoxKit.POPOVERS, this).open(shape, KitPopover.Side.BELOW, width, height);
    }

    private TextButton preset(KitPopover popover, int column, int row, String key, Supplier<MagnetBlocker> next) {
        String at = "foxstweaks.magnet_blocker." + key;
        return popover.add(new TextButton(this::theme, 0, 0, 49, Component.translatable(at), () -> {
            shaping = true;
            area.change(next.get());
        }).tight().tip(() -> Component.translatable(at + ".tip")), column * 50 + column / 2, row * 18);
    }

    /** Nothing comes of it as it is set, though it is on. */
    private boolean idle() {
        MagnetBlocker now = area.settings;
        return now.active() && (!now.magnets() && !now.collects() && !xp.collects() || nowhere());
    }

    private boolean nowhere() {
        return area.settings.collects() && ae() < MagnetNetwork.OFFLINE && filters.filters().isEmpty() && filters.rest().action() != Action.LEAVE
                && !takes(filters.rest().to().side(mounted()), false);
    }

    /** What it is doing, or why it does nothing. */
    private Component working() {
        MagnetBlocker now = area.settings;

        if (!now.magnets() && !now.collects() && now.active())
            return Component.translatable("foxstweaks.magnetar." + (xp.collects() ? "xp.only" : "idle"));

        if (now.active() && nowhere())
            return Component.translatable("foxstweaks.magnetar." + (now.magnets() ? "both." : "") + "no_inventory");

        return Component.translatable(text("status." + (!now.enabled() ? "off" : now.active() ? "active"
                : now.powered() ? "powered" : "unpowered")));
    }

    // ---- experience ----

    private void saveXp(CollectorXp.Settings next) {
        xp = next;
        PacketDistributor.sendToServer(new MagnetNetwork.CollectorXpSave(area.settings.at().pos(), xp));
    }

    private boolean voidsXp() {
        return xp.voids() && ServerConfig.magnetAllowVoid();
    }

    private int points() {
        return collector() == null ? 0 : collector().xp().points();
    }

    private void move(boolean in) {
        PacketDistributor.sendToServer(new MagnetNetwork.CollectorXpMove(area.settings.at().pos(), in,
                Screen.hasControlDown() ? MagnetNetwork.CollectorXpMove.ALL : Screen.hasShiftDown() ? 10 : 1));
    }

    /** Every XP fluid there is, none of them, and the network, which is no face for XP but took it before 1.177.0. */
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
        if (AE)
            popover.add(new ItemButton(this::theme, 0, 0, ItemButton.item(aeIcon()), "foxstweaks.magnetar.xp.me", () -> {
                boolean on = xp.to().equals(Optional.of(Dest.ME));
                saveXp(on ? xp.to(Optional.empty()) : xp.to(Optional.of(Dest.ME)).as(xp.fluid().isPresent() ? xp.fluid() : Optional.ofNullable(fluid())));
            }).toggles(() -> xp.to().equals(Optional.of(Dest.ME))).label(Component.translatable("foxstweaks.magnetar.xp.me"), FLUIDS * 18),
                    0, (fluids.size() / FLUIDS + 1) * 18 + 2);

        popover.attach(FoxKit.POPOVERS, this).open(anchor, KitPopover.Side.ABOVE, width, height);
    }

    /** The fluid that was picked, or null. */
    private @Nullable Fluid sent() {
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

    /** What becomes of the orbs and of what is stored. */
    private String xpDoes() {
        MagnetBlocker now = area.settings;
        var collector = collector();
        boolean sends = sent() != null && xp.to().isPresent();
        return !now.enabled() ? "off" : !now.active() ? "waits"
                // What becomes of the orbs comes before why nothing leaves.
                : xp.collects() && collector != null && collector.xp().full() ? voidsXp() ? "voiding" : "full"
                : sends && collector != null && collector.xp().stuck() ? "stuck"
                : !xp.collects() ? "idle" : sends ? "active" : "stores";
    }

    private Component xpState() {
        return Component.translatable("foxstweaks.magnetar.xp.state." + xpDoes());
    }

    private boolean xpFine() {
        return switch (xpDoes()) {
            case "active", "stores", "idle" -> true;
            default -> false;
        };
    }

    private void drawXp(GuiGraphics g, int x, int y, int w) {
        int points = points(), level = LevelPoints.level(points);
        boolean full = collector() != null && collector().xp().full();
        store.active = area.canEdit && !full && (minecraft.player.experienceLevel > 0 || minecraft.player.experienceProgress > 0);
        retrieve.active = area.canEdit && points > 0;

        g.fill(x, y, x + w, y + 20, theme.dark ? 0xFF08080C : 0xFF3C3D4A);
        // How far into the level, as the game's own bar: against all it can hold it would never move.
        double part = (points - LevelPoints.total(level)) / (double) (LevelPoints.total(level + 1) - LevelPoints.total(level));
        g.fill(x + 1, y + 1, x + 1 + (int) (part * (w - 2)), y + 19, XP_COLOR);
        Component line = Component.translatable("foxstweaks.magnetar.xp.level", String.format("%,d", level));
        g.drawString(font, line, x + (w - font.width(line)) / 2, y + 6, xp.collects() && !xpFine() ? 0xFFFF8080 : 0xFFFFFFFF, false);
    }

    // ---- hooks for client/dev/MagnetCheck ----

    public void devSteppers() {
        area.devSteppers();
    }

    public void devSizes() {
        pickSize();
    }

    public void devModes(boolean magnets, boolean collects) {
        area(area.settings.modes(magnets, collects));
    }

    public String devRedstoneMode() {
        return area.settings.redstone().name().toLowerCase(Locale.ROOT);
    }

    public CollectorXp.Settings devXp() {
        return xp;
    }

    /** What becomes of the experience: off, waits, voiding, full, stuck, idle, active, stores. */
    public String devXpState() {
        return xpDoes();
    }

    /** What is on a face of the net, such as "1 O XP". */
    public String devOn(Dest face) {
        return net.devOn(face);
    }

    public String devWorking() {
        return working().getString();
    }
}
