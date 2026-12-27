package dev.watdafawx.foxstweaks.client;

import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

import dev.watdafawx.foxstweaks.FoxsTweaksItems;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocks;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import dev.watdafawx.foxstweaks.magnet.MagnetSettings;
import dev.watdafawx.foxstweaks.magnet.MagnetZones;
import dev.watdafawx.foxstweaks.magnet.Rule;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitIconButton;
import io.github.watdafawx.foxui.KitPopover;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import io.github.watdafawx.foxui.KitScrollbar;
import io.github.watdafawx.foxui.KitSlider;
import io.github.watdafawx.foxui.KitSprites;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The magnet's quick menu. Every change is sent to the server at once. Filter lists are filled from
 * the inventory shown at the bottom (see {@link FilterPanel}) or by typing a tag / mod, so no container menu is needed.
 * As wide as the inventory screen; as tall as the tab needs.
 */
public class MagnetScreen extends Screen implements KitScaled, GhostFilters {
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen(FoxKit.PREFS, "magnet", 320, 240);
    static final int W = 176, MARGIN = 7;
    /** Every tab starts where a window this tall would, so the tab buttons stay put when the height changes. */
    private static final int NOMINAL_H = 186;
    /** Below the title and the tabs. */
    private static final int BODY = 44;
    private static final int ZONE_ROWS = 6, ZONE_H = 20, ZONE_LIST = 22;

    public enum Tab {
        GENERAL, PICKUP, AE2, VOID, ZONES
    }

    private static Tab tab = Tab.GENERAL;
    private GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    private final boolean held;
    private final int maxRange;
    private MagnetSettings settings;
    private int ae;
    private List<MagnetZones.Zone> zones;
    private final FilterPanel panel = new FilterPanel(this, this::theme, this::rebuildWidgets);
    private int left, top, h = NOMINAL_H;
    /** Shows the network's state, which arrives while the screen is open. */
    private ItemButton aeSwitch;
    /** Where the help line or the zone list starts. */
    private int textY;
    /** The zone whose page is open, null for the list. */
    private MagnetZones.Zone zone;
    /** Answers of the server to wait for before an open zone that is not listed counts as gone. */
    private int awaited;
    /** A name being typed, sent once the page or the screen is left. */
    private String typedName;
    private static int radius = 8;
    private int zoneScroll;
    /** Null while every zone fits. */
    private KitScrollbar zoneBar;
    private MagnetZones.Zone hovered;
    private ItemButton around;
    /** How far a zone around the player reaches; the box shows in the world meanwhile. */
    private KitPopover reach;

    public MagnetScreen(MagnetNetwork.State state) {
        super(Component.translatable("foxstweaks.magnet.title"));
        held = state.held();
        maxRange = state.maxRange();
        settings = state.settings();
        ae = state.ae();
        zones = state.zones();
    }

    void update(MagnetNetwork.State state) {
        zones = state.zones();
        ae = state.ae();

        if (aeSwitch != null)
            aeSwitch.refresh();

        awaited--;

        if (zone != null && (awaited > 0 || zones.contains(zone)))
            return;

        // The list is as long as its zones; an open one that is gone leads back to it.
        zone = null;
        typedName = null;
        if (tab == Tab.ZONES && minecraft != null)
            rebuildWidgets();
    }

    @Override
    protected void init() {
        theme = FoxKit.PREFS.loadTheme();
        FoxKit.POPOVERS.forget(this);
        left = (width - W) / 2;
        aeSwitch = null;
        reach = null;

        // The height first: the panel's follows from the room under what the tab puts above it. An open entry is a page of
        // its own, without the tab's switches.
        boolean entry = listTab() && panel.editing() >= 0;
        panel.tools(tab == Tab.PICKUP ? 1 : tab == Tab.AE2 ? 3 : 2);
        switch (tab) {
            case PICKUP -> panel.describe(settings.pickup().whitelist() ? "white" : "black", () -> false);
            case AE2 -> panel.describe(settings.ae().whitelist() ? "white" : "black", () -> !settings.flags().get(6));
            default -> panel.describe(null, () -> tab == Tab.VOID && !settings.flags().get(8));
        }
        int body = switch (tab) {
            case GENERAL -> 123;
            case ZONES -> zone != null ? 100 : ZONE_LIST + Mth.clamp(zones.size(), 1, ZONE_ROWS) * ZONE_H;
            case PICKUP -> plan(() -> settings.pickup().rules(),
                    r -> settings.withPickup(new MagnetSettings.Filter(settings.pickup().whitelist(), r)),
                    settings.pickup().whitelist() ? "amount.limit" : null);
            case AE2 -> plan(() -> settings.ae().rules(),
                    r -> settings.withAe(new MagnetSettings.Filter(settings.ae().whitelist(), r)),
                    settings.ae().whitelist() ? "amount.stay" : null);
            case VOID -> plan(() -> settings.voids(), r -> settings.withVoids(r), "amount.keep");
        };
        h = BODY + body + MARGIN;
        top = place(height, h);

        int x = left + MARGIN;
        ItemStack[] tabIcons = {new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get()), new ItemStack(Items.HOPPER), aeIcon(),
                new ItemStack(Items.LAVA_BUCKET), new ItemStack(MagnetBlocks.MAGNET_BLOCKER_ITEM.get())};
        for (Tab t : Tab.values()) {
            addRenderableWidget(new ItemButton(this::theme, x + t.ordinal() * 33, top + 22, 30, ItemButton.item(tabIcons[t.ordinal()]),
                    name(t), () -> show(t))).explain(() -> Component.translatable(key(t) + ".tip")).setSelected(t == tab);
        }

        KitDisplayMenu display = new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, this::theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode);
            rebuildWidgets();
        }, SCALE);
        addRenderableWidget(display.trigger(left + W - MARGIN - 16, top + 4));

        int y = top + BODY;

        if (!entry)
            switch (tab) {
                case GENERAL -> initGeneral(x, y);
                case PICKUP -> mode(x, y, "pickup", settings.pickup(), f -> settings.withPickup(f));
                case AE2 -> {
                    mode(x, y, "ae", settings.ae(), f -> settings.withAe(f));
                    aeSwitch = flag(x + FilterPanel.TOOL, y, 6, "ae_on", ItemButton.item(aeIcon()));
                    aeSwitch.explain(() -> Component.empty().append(Component.translatable("foxstweaks.magnet.ae_on.tip")).append("\n")
                            .append(Component.translatable("foxstweaks.magnet.ae.status" + ae).withStyle(LINK_TEXT[ae])).append(". ")
                            .append(Component.translatable("foxstweaks.magnet.ae.status" + ae + ".tip")));
                    flag(x + 2 * FilterPanel.TOOL, y, 7, "ae_overflow", ItemButton.Icon.OVERFLOW);
                }
                case VOID -> {
                    flag(x, y, 8, "void_on", ItemButton.item(new ItemStack(Items.LAVA_BUCKET)));
                    flag(x + FilterPanel.TOOL, y, 9, "protect", ItemButton.item(new ItemStack(Items.NAME_TAG)));
                }
                case ZONES -> initZones(x, y);
            }

        if (listTab())
            panel.place(x, y);
    }

    /** The top of a window that tall: where the usual one starts, unless it would leave the screen at the bottom. */
    static int place(int screenH, int windowH) {
        return Math.max(0, Math.min((screenH - NOMINAL_H) / 2, screenH - windowH - 2));
    }

    private static String key(Tab t) {
        return "foxstweaks.magnet.tab." + t.name().toLowerCase(java.util.Locale.ROOT);
    }

    private static Component name(Tab t) {
        return Component.translatable(key(t));
    }

    /** Whether the zones are on show, here and in the world. */
    boolean showsZones() {
        return tab == Tab.ZONES;
    }

    /** The zone to show with faces in the world: the open one, the one under the mouse, or what the button would make. */
    MagnetZones.Zone picked() {
        return tab != Tab.ZONES ? null : zone != null ? zone : hovered != null ? hovered
                : around != null && (around.isHovered() || reach != null && reach.isOpen()) ? aroundMe() : null;
    }

    private GuiKitTheme theme() {
        return theme;
    }

    public void show(Tab next) {
        leaveZone();
        tab = next;
        panel.close();
        rebuildWidgets();
    }

    private void change(MagnetSettings next) {
        settings = next;
        PacketDistributor.sendToServer(new MagnetNetwork.Save(held, next));
    }

    static ItemStack aeIcon() {
        Item cell = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("ae2", "item_storage_cell_1k"));
        return new ItemStack(cell == Items.AIR ? Items.ENDER_CHEST : cell);
    }

    private static final ChatFormatting[] LINK_TEXT = {ChatFormatting.GRAY, ChatFormatting.RED, ChatFormatting.GOLD, ChatFormatting.GREEN};

    /** The network's state in a word or two, at the right end of the title. */
    private Component link() {
        int color = ae == 0 ? theme.muted : ae == 1 ? theme.error : ae == 2 ? theme.accentGold : theme.accentGreen;
        return Component.translatable("foxstweaks.magnet.ae.short" + ae).withColor(color & 0xFFFFFF);
    }

    private ItemButton flag(int x, int y, int bit, String key, ItemButton.Art art) {
        return addRenderableWidget(new ItemButton(this::theme, x, y, art, "foxstweaks.magnet." + key,
                () -> change(settings.withFlags(settings.flags().toggled(bit))))).toggles(() -> settings.flags().get(bit));
    }

    /** White or black sheet of paper: only the list, or all but the list. */
    private void mode(int x, int y, String key, MagnetSettings.Filter filter,
            java.util.function.Function<MagnetSettings.Filter, MagnetSettings> apply) {
        addRenderableWidget(listMode(this::theme, x, y, "foxstweaks.magnet." + key, filter.whitelist(), () -> {
            change(apply.apply(new MagnetSettings.Filter(!filter.whitelist(), filter.rules())));
            rebuildWidgets();
        }));
    }

    static ItemButton listMode(Supplier<GuiKitTheme> theme, int x, int y, String key, boolean white, Runnable flip) {
        return new ItemButton(theme, x, y, white ? ItemButton.Icon.WHITELIST : ItemButton.Icon.BLACKLIST,
                key + (white ? ".white" : ".black"), flip);
    }

    /** The place of the n-th switch: two columns, each a picture and a short name. */
    private static int column(int x, int n) {
        return x + n % 2 * SWITCH_W;
    }

    private static final int SWITCH_W = FilterPanel.WIDTH / 2, SWITCH_H = 20;

    private void initGeneral(int x, int y) {
        String[] keys = {"enabled", "instant", "no_delay", "follow", "xp", "sneak", "own"};
        int[] bits = {0, 1, 10, 2, 3, 4, 5};
        Item[] art = {FoxsTweaksItems.ITEM_MAGNET.get(), Items.ENDER_PEARL, Items.CLOCK, Items.CHEST, Items.EXPERIENCE_BOTTLE, Items.LEATHER_BOOTS, Items.DROPPER};
        for (int i = 0; i < keys.length; i++)
            wide(flag(column(x, i), y + i / 2 * SWITCH_H, bits[i], keys[i], ItemButton.item(new ItemStack(art[i]))), keys[i]);
        wide(addRenderableWidget(new ItemButton(this::theme, column(x, keys.length), y + keys.length / 2 * SWITCH_H, ItemButton.Icon.HUD,
                "foxstweaks.magnet.hud.edit", () -> minecraft.setScreen(new MagnetHudScreen(this)))), "hud");

        Tips.tip(addRenderableWidget(new KitSlider(this::theme, x, y + 82, FilterPanel.WIDTH, 18,
                Component.translatable("foxstweaks.magnet.range").getString(), 1, maxRange,
                Math.min(settings.range(), maxRange), "", 0xFF56B4E9, v -> change(settings.withRange(v)))), "foxstweaks.magnet.range");
        textY = y + 104;
    }

    private static void wide(ItemButton button, String key) {
        button.setWidth(SWITCH_W);
        button.label(Component.translatable("foxstweaks.magnet.short." + key));
    }

    private int plan(Supplier<List<Rule>> rules, Function<List<Rule>, MagnetSettings> apply, String amount) {
        return panel.plan(BODY, rules, r -> change(apply.apply(r)), amount, "foxstweaks.magnet.list_help");
    }

    private MagnetZones.Zone aroundMe() {
        BlockPos at = minecraft.player.blockPosition();
        return MagnetZones.Zone.of(minecraft.player.getUUID(), minecraft.level.dimension(), at.offset(-radius, -radius, -radius),
                at.offset(radius, radius, radius), false);
    }

    /** Own zones in this dimension: the server puts what it is sent under the player's name, in the player's dimension. */
    private boolean editable(MagnetZones.Zone z) {
        return z.owner().equals(minecraft.player.getUUID()) && z.dimension() == minecraft.level.dimension();
    }

    private boolean removable(MagnetZones.Zone z) {
        return z.owner().equals(minecraft.player.getUUID()) || minecraft.player.hasPermissions(2);
    }

    /** Swaps a zone for a changed one, or adds one, and keeps its page open. */
    private void put(MagnetZones.Zone old, MagnetZones.Zone next) {
        if (typedName != null)
            next = next.named(typedName);
        typedName = null;

        if (next.equals(old))
            return;

        if (old != null)
            PacketDistributor.sendToServer(new MagnetNetwork.EditZone(held, true, old));
        PacketDistributor.sendToServer(new MagnetNetwork.EditZone(held, false, next));
        zone = next;
        awaited = old == null ? 1 : 2;
    }

    private void drop(MagnetZones.Zone z) {
        typedName = null;
        zone = null;
        PacketDistributor.sendToServer(new MagnetNetwork.EditZone(held, true, z));
    }

    /** Back to the list, with what was typed kept. */
    private void leaveZone() {
        if (zone != null && typedName != null)
            put(zone, zone);
        zone = null;
        typedName = null;
    }

    private void initZones(int x, int y) {
        around = null;
        zoneBar = null;
        hovered = null;

        if (zone != null) {
            initZone(x, y);
            return;
        }

        around = addRenderableWidget(new ItemButton(this::theme, x, y, ItemButton.Icon.AROUND, "foxstweaks.magnet.zone.around",
                () -> reach.toggle(around, KitPopover.Side.BELOW, width, height))).litWhile(() -> reach.isOpen());
        reach = new KitPopover(this::theme, 120, 0).title(Component.translatable("foxstweaks.magnet.zone.around"));
        Tips.tip(reach.add(new KitSlider(this::theme, 0, 0, 120, 18, Component.translatable("foxstweaks.magnet.zone.radius").getString(),
                1, 64, radius, "", 0xFF56B4E9, v -> radius = v), 0, 0), "foxstweaks.magnet.zone.radius");
        reach.add(new KitButton(this::theme, 0, 0, 120, 18, Component.translatable("foxstweaks.magnet.zone.add"), b -> {
            put(null, aroundMe());
            rebuildWidgets();
        }), 0, 21);
        reach.attach(FoxKit.POPOVERS, this);
        addRenderableWidget(new ItemButton(this::theme, x + 20, y, ItemButton.mono("mark"), "foxstweaks.magnet.zone.mark",
                () -> MagnetBlockerPicker.startZone(made -> {
                    put(null, made);
                    minecraft.setScreen(this);
                })));
        outlines(x + 144, y);
        textY = y + ZONE_LIST;

        if (zones.size() > ZONE_ROWS) {
            zoneBar = addRenderableWidget(new KitScrollbar(this::theme, x + FilterPanel.WIDTH - KitScrollbar.SMALL_W, textY,
                    ZONE_ROWS * ZONE_H - 2, true, v -> zoneScroll = v));
            zoneBar.setRange(0, zones.size() - ZONE_ROWS, 1);
            zoneBar.setValue(zoneScroll);
        }
    }

    private void outlines(int x, int y) {
        addRenderableWidget(new ItemButton(this::theme, x, y, ItemButton.Icon.OUTLINES, "foxstweaks.magnet.zone.show",
                () -> MagnetClient.showOutlines = !MagnetClient.showOutlines)).toggles(() -> MagnetClient.showOutlines);
    }

    /** One zone as a page of its own: name, shaping it in the world, whom it stops, exact numbers. */
    private void initZone(int x, int y) {
        boolean mine = editable(zone);
        addRenderableWidget(new KitIconButton(this::theme, x, y, 18, KitSprites.Icon.ARROW_LEFT,
                Component.translatable("foxstweaks.magnet.zone.back"), b -> {
                    leaveZone();
                    rebuildWidgets();
                }));

        var name = new KitEditBox(this::theme, font, x + 20, y + 1, 122, 16, Component.translatable("foxstweaks.magnet.zone.name"))
                .setPlaceholder(Component.translatable("foxstweaks.magnet.zone.name"));
        name.setMaxLength(MagnetZones.Zone.NAME);
        name.setValue(typedName != null ? typedName : zone.name());
        name.setResponder(value -> typedName = value);
        name.setEditable(mine);
        addRenderableWidget(name);

        addRenderableWidget(new ItemButton(this::theme, x + 144, y, ItemButton.Icon.TRASH, "foxstweaks.magnet.zone.remove", () -> {
            drop(zone);
            rebuildWidgets();
        })).active = removable(zone);

        int row = y + 21;
        addRenderableWidget(new ItemButton(this::theme, x, row, ItemButton.Icon.SHAPE, "foxstweaks.magnet.zone.adjust",
                () -> ZoneAdjuster.start(zone, shaped -> {
                    if (shaped != null)
                        put(zone, shaped);
                    minecraft.setScreen(this);
                }))).active = mine;
        addRenderableWidget(new ItemButton(this::theme, x + 20, row, ItemButton.item(new ItemStack(Items.PLAYER_HEAD)),
                "foxstweaks.magnet.zone.everyone", () -> put(zone, zone.forEveryone(!zone.everyone()))))
                .toggles(() -> zone != null && zone.everyone()).active = mine;
        outlines(x + 144, row);

        textY = y + 42;
        for (Direction.Axis axis : Direction.Axis.values()) {
            int sx = x + 27 + axis.ordinal() * 45;
            int most = axis.isHorizontal() ? MagnetZones.MAX_SIZE : 4096;
            Direction up = Direction.get(Direction.AxisDirection.POSITIVE, axis);
            Stepper size = new Stepper(this::theme, sx, textY + 10, 43, 1, most,
                    () -> zone == null ? 0 : zone.max().get(axis) - zone.min().get(axis) + 1,
                    v -> put(zone, zone.between(zone.min(), zone.max().relative(up, v - 1 - zone.max().get(axis) + zone.min().get(axis)))));
            Stepper move = new Stepper(this::theme, sx, textY + 29, 43, -30_000_000, 30_000_000,
                    () -> zone == null ? 0 : zone.min().get(axis), v -> {
                        int by = v - zone.min().get(axis);
                        put(zone, zone.between(zone.min().relative(up, by), zone.max().relative(up, by)));
                    }).caption(axis.getName().toUpperCase(java.util.Locale.ROOT));
            size.active = move.active = mine;
            addRenderableWidget(size);
            addRenderableWidget(move);
        }
    }

    private static boolean listTab() {
        return tab == Tab.PICKUP || tab == Tab.AE2 || tab == Tab.VOID;
    }

    // ---- drawing ----

    /** The zones are outlined in the world while their tab is open. */
    @Override
    public boolean blursWorld() {
        return tab != Tab.ZONES;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // The zones are outlined in the world while their tab is open.
        if (tab != Tab.ZONES)
            g.fill(0, 0, width, height, 0x68000000);
        theme.drawPanel(g, left, top, W, h);
        // The buttons are pictures, so the title names the one under the mouse, else the open tab.
        Component line = Component.empty().append(title).append(": ").append(ItemButton.titled(this, name(tab)));
        int from = left + MARGIN + 1, to = left + W - MARGIN - 20;
        GuiKitTheme.drawClippedText(g, font, line, from, to, top + 8, theme.text, false);

        // Gives way to the longer name of a button.
        if (tab == Tab.AE2 && from + font.width(line) + 6 + font.width(link()) <= to)
            g.drawString(font, link(), to - font.width(link()), top + 8, theme.text, false);

        if (listTab()) {
            panel.drawSlots(g);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);

        // Under an open popover nothing is pointed at.
        if (FoxKit.POPOVERS.open(this) != null)
            mouseX = mouseY = -1;
        int x = left + MARGIN;

        if (tab == Tab.GENERAL) {
            // The first only works with the magnet in the hand, so the second says whether there is a key.
            boolean none = FoxsTweaksKeys.MAGNET.isUnbound();
            int right = x + FilterPanel.WIDTH;
            GuiKitTheme.drawClippedText(g, font, Component.translatable("foxstweaks.magnet.use.hand"), x, right, textY, theme.muted, false);
            GuiKitTheme.drawClippedText(g, font, none ? Component.translatable("foxstweaks.magnet.use.no_key")
                    : Component.translatable("foxstweaks.magnet.use.key", FoxsTweaksKeys.MAGNET.getTranslatedKeyMessage()), x, right, textY + 10,
                    none ? theme.error : theme.muted, false);
        } else if (tab == Tab.ZONES) {
            renderZones(g, x, mouseX, mouseY);
        } else {
            panel.render(g, font, mouseX, mouseY);
        }
    }

    /** Nearest first, those of other dimensions last. */
    private List<MagnetZones.Zone> sorted() {
        return zones.stream().sorted(java.util.Comparator.comparingInt(z -> z.dimension() == minecraft.level.dimension() ? far(z)
                : Integer.MAX_VALUE)).toList();
    }

    private static Component title(MagnetZones.Zone z) {
        return z.name().isBlank() ? Component.translatable("foxstweaks.magnet.zone.unnamed",
                Math.floorDiv(z.min().getX() + z.max().getX(), 2), Math.floorDiv(z.min().getZ() + z.max().getZ(), 2)) : Component.literal(z.name());
    }

    /** How to get there: inside, or how far and which way from where the player looks; the dimension if it is another. */
    private Component way(MagnetZones.Zone z) {
        if (z.dimension() != minecraft.level.dimension())
            return Component.literal(z.dimension().location().getPath());

        int far = far(z);
        if (far == 0)
            return Component.translatable("foxstweaks.magnet.zone.inside");

        double dx = (z.min().getX() + z.max().getX() + 1) / 2.0 - minecraft.player.getX();
        double dz = (z.min().getZ() + z.max().getZ() + 1) / 2.0 - minecraft.player.getZ();
        double turn = Math.toDegrees(Math.atan2(-dx, dz)) - minecraft.player.getYRot();
        String arrow = "\u2191\u2197\u2192\u2198\u2193\u2199\u2190\u2196".substring(Math.floorMod(Math.round(turn / 45), 8)).substring(0, 1);
        return Component.translatable("foxstweaks.magnet.zone.far", far, arrow);
    }

    private void renderZones(GuiGraphics g, int x, int mouseX, int mouseY) {
        int right = x + FilterPanel.WIDTH;

        if (zone != null) {
            GuiKitTheme.drawClippedText(g, font, way(zone), x + 44, x + 140, textY - 16, theme.muted, false);
            String[] names = {"width", "height", "depth"};
            for (int i = 0; i < 3; i++) {
                Component name = Component.translatable("foxstweaks.magnet_blocker." + names[i]);
                g.drawString(font, name, x + 27 + i * 45 + (43 - font.width(name)) / 2, textY, theme.text, false);
            }
            g.drawString(font, Component.translatable("foxstweaks.magnet_blocker.size"), x, textY + 14, theme.text, false);
            g.drawString(font, Component.translatable("foxstweaks.magnet_blocker.offset"), x, textY + 33, theme.text, false);
            GuiKitTheme.drawClippedText(g, font, corners(zone), x, right, textY + 49, theme.muted, false);
            return;
        }

        Component count = Component.literal(zones.size() + " / " + MagnetZones.MAX_PER_PLAYER);
        g.drawString(font, count, x + 92 - font.width(count) / 2, textY - ZONE_LIST + 5, theme.muted, false);

        if (zones.isEmpty())
            GuiKitTheme.drawClippedText(g, font, Component.translatable("foxstweaks.magnet.zone.none"), x, right, textY + 5, theme.muted, false);

        List<MagnetZones.Zone> all = sorted();
        zoneScroll = Mth.clamp(zoneScroll, 0, Math.max(0, all.size() - ZONE_ROWS));
        hovered = zoneAt(all, mouseX, mouseY);
        int rowW = rowWidth(), end = x + rowW;

        if (zoneBar != null)
            zoneBar.setValue(zoneScroll);

        for (int i = 0; i < ZONE_ROWS && zoneScroll + i < all.size(); i++) {
            MagnetZones.Zone z = all.get(zoneScroll + i);
            int y = textY + i * ZONE_H;
            theme.drawButtonBg(g, x, y, rowW, ZONE_H - 2, true, z.equals(hovered), false);
            int ink = z.equals(hovered) ? theme.btnHoverText : theme.btnText, press = theme.buttonTextYOffset(true, z.equals(hovered));
            // The colour it has in the world.
            g.fill(x + 3, y + 3 + press, x + 6, y + ZONE_H - 6 + press, z.everyone() ? 0xFFFFA64D : 0xFF33E6FF);
            Component way = way(z);
            GuiKitTheme.drawClippedText(g, font, title(z), x + 10, end - 8 - font.width(way), y + 5 + press, ink, false);
            g.drawString(font, way, end - 4 - font.width(way), y + 5 + press, ink, false);
        }

        if (hovered != null)
            g.renderComponentTooltip(font, List.of(title(hovered), corners(hovered), where(hovered),
                    Component.translatable("foxstweaks.filter.entry_help").withStyle(ChatFormatting.DARK_GRAY)), mouseX, mouseY);
    }

    private int rowWidth() {
        return FilterPanel.WIDTH - (zoneBar == null ? 0 : KitScrollbar.SMALL_W + 1);
    }

    private MagnetZones.Zone zoneAt(List<MagnetZones.Zone> all, double mouseX, double mouseY) {
        int row = Mth.floor((mouseY - textY) / ZONE_H);
        return mouseX >= left + MARGIN && mouseX < left + MARGIN + rowWidth() && row >= 0 && row < ZONE_ROWS && zoneScroll + row < all.size()
                ? all.get(zoneScroll + row) : null;
    }

    /** Blocks from the player to the zone's nearest side, 0 inside. */
    private int far(MagnetZones.Zone z) {
        var at = minecraft.player.position();
        double dx = Math.max(0, Math.max(z.min().getX() - at.x, at.x - z.max().getX() - 1));
        double dz = Math.max(0, Math.max(z.min().getZ() - at.z, at.z - z.max().getZ() - 1));
        return (int) Math.sqrt(dx * dx + dz * dz);
    }

    private static Component corners(MagnetZones.Zone z) {
        return Component.literal(z.min().getX() + " " + z.min().getY() + " " + z.min().getZ() + " \u2192 "
                + z.max().getX() + " " + z.max().getY() + " " + z.max().getZ() + " (" + z.size() + ")");
    }

    private static Component where(MagnetZones.Zone z) {
        Component place = Component.literal(z.dimension().location().getPath());
        return z.everyone() ? Component.empty().append(place).append(", ").append(Component.translatable("foxstweaks.magnet.zone.all")) : place;
    }

    // ---- input ----

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button))
            return true;

        if (listTab()) {
            return panel.clicked(mouseX, mouseY, button);
        } else if (tab == Tab.ZONES) {
            // A number being typed is taken once it is left.
            setFocused(null);
            MagnetZones.Zone at = zone == null ? zoneAt(sorted(), mouseX, mouseY) : null;
            if (at == null || button > 1)
                return false;

            if (button == 0)
                zone = at;
            else if (removable(at))
                drop(at);
            rebuildWidgets();
            return true;
        }

        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (listTab()) {
            if (panel.scrolled(mouseX, mouseY, scrollY))
                return true;
        } else if (tab == Tab.ZONES && zone == null && textY <= mouseY) {
            zoneScroll -= (int) Math.signum(scrollY);
            return true;
        }

        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (listTab() && panel.keyPressed(keyCode, scanCode))
            return true;

        if (keyCode != 256 && !(getFocused() instanceof KitEditBox) && !(getFocused() instanceof Stepper s && s.typing()) && (FoxsTweaksKeys.MAGNET.matches(keyCode, scanCode)
                || minecraft.options.keyInventory.matches(keyCode, scanCode))) {
            onClose();
            return true;
        }

        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        return listTab() && panel.released(mouseX, mouseY, button) || super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public void removed() {
        // Kept for the way back from shaping it in the world.
        if (zone != null && typedName != null)
            put(zone, zone);
        panel.release();
    }

    @Override
    public FilterPanel ghostPanel() {
        return listTab() ? panel : null;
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

    // ---- hooks for client/dev/MagnetCheck ----

    public MagnetSettings devSettings() {
        return settings;
    }

    public void devClickInventory(int slot) {
        panel.clickInventory(slot);
    }

    /** The short names in the General tab that are wider than their place. */
    public List<String> devCut() {
        return children().stream().filter(c -> c instanceof ItemButton b && b.devLabelCut())
                .map(c -> ((ItemButton) c).getMessage().getString()).toList();
    }

    public MagnetZones.Zone devPicked() {
        return picked();
    }

    public MagnetZones.Zone devZone() {
        return zone;
    }

    /** Opens the page of the n-th listed zone, or the list again. */
    public void devOpenZone(int index) {
        leaveZone();
        if (index >= 0)
            zone = sorted().get(index);
        rebuildWidgets();
    }

    public void devNameZone(String name) {
        typedName = name;
        leaveZone();
        rebuildWidgets();
    }

    public FilterPanel devPanel() {
        return panel;
    }

    /** Opens the settings of a listed rule. */
    public void devEditRule(int index) {
        panel.open(index);
    }
}
