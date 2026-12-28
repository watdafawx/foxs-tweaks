package dev.watdafawx.foxstweaks.client;

import java.util.List;
import java.util.Locale;

import dev.watdafawx.foxstweaks.FoxsTweaksItems;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.magnet.FilterList;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import dev.watdafawx.foxstweaks.magnet.MagnetSettings;
import dev.watdafawx.foxstweaks.magnet.MagnetSettings.Flags;
import dev.watdafawx.foxstweaks.magnet.MagnetZones;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitPopover;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScrollbar;
import io.github.watdafawx.foxui.KitSlider;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;

/** The magnet's menu: its filters, how it pulls, and the zones where it does not. Every change is sent to the server at once. */
public class MagnetScreen extends MagnetWindow {
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen(FoxKit.PREFS, "magnet", 320, 240);
    private static final int ZONE_ROWS = 6, ZONE_H = 20, ZONE_LIST = 19;
    private static final ChatFormatting[] LINK_TEXT = {ChatFormatting.GRAY, ChatFormatting.RED, ChatFormatting.GOLD, ChatFormatting.GREEN};

    public enum Tab {
        FILTERS, PULLING, ZONES
    }

    private static Tab tab = Tab.FILTERS;
    private final boolean held;
    private final int maxRange;
    private MagnetSettings settings;
    private int ae;
    private List<MagnetZones.Zone> zones;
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
    private TextButton around;
    /** How far a zone around the player reaches; the box shows in the world meanwhile. */
    private KitPopover reach;

    public MagnetScreen(MagnetNetwork.State state) {
        super(Component.translatable("foxstweaks.magnet.title"), null);
        held = state.held();
        maxRange = state.maxRange();
        settings = state.settings();
        ae = state.ae();
        zones = state.zones();
    }

    void update(MagnetNetwork.State state) {
        zones = state.zones();
        ae = state.ae();
        awaited--;

        if (zone != null && (awaited > 0 || zones.contains(zone)))
            return;

        // The list is as long as its zones; an open one that is gone leads back to it.
        zone = null;
        typedName = null;
        if (tab == Tab.ZONES && minecraft != null)
            rebuildWidgets();
    }

    private void change(MagnetSettings next) {
        settings = next;
        PacketDistributor.sendToServer(new MagnetNetwork.Save(held, next));
    }

    public void show(Tab next) {
        leaveZone();
        panel.close();
        tab = next;
        rebuildWidgets();
    }

    // ---- the window ----

    @Override
    boolean filtering() {
        return tab == Tab.FILTERS;
    }

    /** The zones are outlined in the world while their page is open. */
    @Override
    boolean watching() {
        return tab == Tab.ZONES;
    }

    @Override
    int page() {
        return tab == Tab.PULLING ? 111 : zone != null ? 113 : ZONE_LIST + Mth.clamp(zones.size(), 1, ZONE_ROWS) * ZONE_H + 14;
    }

    @Override
    void initTabs() {
        ItemStack[] icons = {new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get()), new ItemStack(Items.ENDER_PEARL), new ItemStack(Items.BARRIER)};
        for (Tab t : Tab.values())
            tab(icons[t.ordinal()], "foxstweaks.magnet.tab." + t.name().toLowerCase(Locale.ROOT), t == tab, () -> show(t));
    }

    @Override
    void initPage(int x, int y) {
        if (tab == Tab.PULLING)
            initPulling(x, y);
        else
            initZones(x, y);
    }

    @Override
    Component heading() {
        if (tab == Tab.PULLING)
            return Component.translatable("foxstweaks.magnet.tab.pulling");
        if (tab == Tab.ZONES)
            return zone != null ? title(zone) : Component.translatable("foxstweaks.magnet.zone.count", zones.size(), MagnetZones.MAX_PER_PLAYER);
        return on() ? title : Component.translatable("foxstweaks.magnet.title.off", title);
    }

    @Override
    boolean on() {
        return settings.flags().enabled();
    }

    @Override
    void power() {
        flip(Flags.ENABLED);
    }

    @Override
    Component powerTip() {
        return Component.empty().append(Component.translatable("foxstweaks.magnet.use.hand")).append("\n")
                .append(FoxsTweaksKeys.MAGNET.isUnbound() ? Component.translatable("foxstweaks.magnet.use.no_key")
                        : Component.translatable("foxstweaks.magnet.use.key", FoxsTweaksKeys.MAGNET.getTranslatedKeyMessage()));
    }

    @Override
    boolean closes(int keyCode, int scanCode) {
        return FoxsTweaksKeys.MAGNET.matches(keyCode, scanCode);
    }

    @Override
    public KitScaleBinding scaleBinding() {
        return SCALE;
    }

    private void flip(int flag) {
        change(settings.withFlags(settings.flags().toggled(flag)));
    }

    // ---- filters ----

    @Override
    public FilterList filters() {
        return settings.filters();
    }

    @Override
    public void save(FilterList next) {
        change(settings.withFilters(next));
    }

    @Override
    public boolean magnetar() {
        return false;
    }

    @Override
    public int ae() {
        return ae;
    }

    @Override
    public Component network() {
        return Component.empty().append(Component.translatable("foxstweaks.magnet.ae.status" + ae).withStyle(LINK_TEXT[ae])).append(". ")
                .append(Component.translatable("foxstweaks.magnet.ae.status" + ae + ".tip"));
    }

    @Override
    public boolean leftovers() {
        return settings.flags().follow();
    }

    @Override
    public void leftovers(boolean on) {
        if (on != leftovers())
            flip(Flags.FOLLOW);
    }

    // ---- pulling ----

    private void initPulling(int x, int y) {
        String[] keys = {"instant", "no_delay", "xp", "sneak", "own"};
        int[] flags = {Flags.INSTANT, Flags.NO_DELAY, Flags.XP, Flags.SNEAK_PAUSES, Flags.IGNORE_OWN};
        for (int i = 0; i < keys.length; i++) {
            int flag = flags[i];
            tick(x, y + i * 15, WIDTH, "foxstweaks.magnet." + keys[i], settings.flags().get(flag), on -> flip(flag));
        }

        Tips.tip(addRenderableWidget(new KitSlider(this::theme, x, y + 76, WIDTH, 18, Component.translatable("foxstweaks.magnet.range").getString(),
                1, maxRange, Math.min(settings.range(), maxRange), "", 0xFF56B4E9, v -> change(settings.withRange(v)))), "foxstweaks.magnet.range");
        button(x, y + 96, WIDTH, "foxstweaks.magnet.hud.edit", () -> minecraft.setScreen(new MagnetHudScreen(this))).more();
    }

    // ---- zones ----

    /** Whether the zones are on show, here and in the world. */
    boolean showsZones() {
        return tab == Tab.ZONES;
    }

    /** The zone to show with faces in the world: the open one, the one under the mouse, or what the button would make. */
    MagnetZones.Zone picked() {
        return tab != Tab.ZONES ? null : zone != null ? zone : hovered != null ? hovered
                : around != null && (around.isHovered() || reach != null && reach.isOpen()) ? aroundMe() : null;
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

    @Override
    int titleInset() {
        return zone != null ? 19 : super.titleInset();
    }

    @Override
    int titleEnd() {
        return zone != null ? 18 : 0;
    }

    private void initZones(int x, int y) {
        around = null;
        zoneBar = null;
        hovered = null;

        if (zone != null) {
            initZone(x, y);
            return;
        }

        around = button(x, y, 80, "foxstweaks.magnet.zone.around", () -> reach.toggle(around, KitPopover.Side.BELOW, width, height));
        around.litWhile(() -> reach.isOpen());
        reach = new KitPopover(this::theme, 120, 0).title(Component.translatable("foxstweaks.magnet.zone.around"));
        Tips.tip(reach.add(new KitSlider(this::theme, 0, 0, 120, 18, Component.translatable("foxstweaks.magnet.zone.radius").getString(),
                1, 64, radius, "", 0xFF56B4E9, v -> radius = v), 0, 0), "foxstweaks.magnet.zone.radius");
        reach.add(new KitButton(this::theme, 0, 0, 120, 18, Component.translatable("foxstweaks.magnet.zone.add"), b -> {
            put(null, aroundMe());
            rebuildWidgets();
        }), 0, 21);
        reach.attach(FoxKit.POPOVERS, this);
        button(x + 82, y, 80, "foxstweaks.magnet.zone.mark", () -> MagnetBlockerPicker.startZone(made -> {
            put(null, made);
            minecraft.setScreen(this);
        }));

        int rows = Mth.clamp(zones.size(), 1, ZONE_ROWS);
        if (zones.size() > ZONE_ROWS) {
            zoneBar = addRenderableWidget(new KitScrollbar(this::theme, x + WIDTH - KitScrollbar.SMALL_W, y + ZONE_LIST,
                    ZONE_ROWS * ZONE_H - 2, true, v -> zoneScroll = v));
            zoneBar.setRange(0, zones.size() - ZONE_ROWS, 1);
            zoneBar.setValue(zoneScroll);
        }
        tick(x, y + ZONE_LIST + rows * ZONE_H, WIDTH, "foxstweaks.magnet.zone.show", MagnetClient.showOutlines, on -> MagnetClient.showOutlines = on);
    }

    /** One zone as a page of its own: name, shaping it in the world, whom it stops, exact numbers. */
    private void initZone(int x, int y) {
        boolean mine = editable(zone);
        back(this::leaveZone);

        var trash = addRenderableWidget(new ItemButton(this::theme, left + W - MARGIN - 52, top + 3, 16, ItemButton.mono("trash"),
                Component.translatable("foxstweaks.magnet.zone.remove"), () -> {
                    drop(zone);
                    rebuildWidgets();
                }));
        trash.explain(() -> Component.translatable("foxstweaks.magnet.zone.remove.tip")).setHeight(16);
        trash.active = removable(zone);

        var name = new KitEditBox(this::theme, font, x, y, WIDTH, 16, Component.translatable("foxstweaks.magnet.zone.name"))
                .setPlaceholder(Component.translatable("foxstweaks.magnet.zone.name"));
        name.setMaxLength(MagnetZones.Zone.NAME);
        name.setValue(typedName != null ? typedName : zone.name());
        name.setResponder(value -> typedName = value);
        name.setEditable(mine);
        addRenderableWidget(name);

        button(x, y + 19, WIDTH, "foxstweaks.magnet.zone.adjust", () -> ZoneAdjuster.start(zone, shaped -> {
            if (shaped != null)
                put(zone, shaped);
            minecraft.setScreen(this);
        })).active = mine;
        tick(x, y + 38, WIDTH, "foxstweaks.magnet.zone.everyone", zone.everyone(), on -> put(zone, zone.forEveryone(on))).active = mine;

        for (Direction.Axis axis : Direction.Axis.values()) {
            int sx = x + 27 + axis.ordinal() * 45;
            int most = axis.isHorizontal() ? MagnetZones.MAX_SIZE : 4096;
            Direction up = Direction.get(Direction.AxisDirection.POSITIVE, axis);
            Stepper size = new Stepper(this::theme, sx, y + 66, 43, 1, most,
                    () -> zone == null ? 0 : zone.max().get(axis) - zone.min().get(axis) + 1,
                    v -> put(zone, zone.between(zone.min(), zone.max().relative(up, v - 1 - zone.max().get(axis) + zone.min().get(axis)))));
            Stepper move = new Stepper(this::theme, sx, y + 84, 43, -30_000_000, 30_000_000,
                    () -> zone == null ? 0 : zone.min().get(axis), v -> {
                        int by = v - zone.min().get(axis);
                        put(zone, zone.between(zone.min().relative(up, by), zone.max().relative(up, by)));
                    }).caption(axis.getName().toUpperCase(Locale.ROOT));
            size.active = move.active = mine;
            addRenderableWidget(size);
            addRenderableWidget(move);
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

    @Override
    void drawPage(GuiGraphics g, int x, int y) {
        if (tab != Tab.ZONES || zone == null)
            return;

        String[] names = {"width", "height", "depth"};
        for (int i = 0; i < 3; i++) {
            Component name = Component.translatable("foxstweaks.magnet_blocker." + names[i]);
            g.drawString(font, name, x + 27 + i * 45 + (43 - font.width(name)) / 2, y + 56, theme.muted, false);
        }
        g.drawString(font, Component.translatable("foxstweaks.magnet_blocker.size"), x, y + 70, theme.text, false);
        g.drawString(font, Component.translatable("foxstweaks.magnet_blocker.offset"), x, y + 88, theme.text, false);
        GuiKitTheme.drawClippedText(g, font, corners(zone), x, x + WIDTH, y + 104, theme.muted, false);
    }

    @Override
    void overPage(GuiGraphics g, int x, int y, int mouseX, int mouseY) {
        if (tab != Tab.ZONES || zone != null)
            return;

        int first = y + ZONE_LIST;
        if (zones.isEmpty())
            GuiKitTheme.drawClippedText(g, font, Component.translatable("foxstweaks.magnet.zone.none"), x, x + WIDTH, first + 5, theme.muted, false);

        List<MagnetZones.Zone> all = sorted();
        zoneScroll = Mth.clamp(zoneScroll, 0, Math.max(0, all.size() - ZONE_ROWS));
        hovered = zoneAt(all, mouseX, mouseY);
        int rowW = rowWidth(), end = x + rowW;

        if (zoneBar != null)
            zoneBar.setValue(zoneScroll);

        for (int i = 0; i < ZONE_ROWS && zoneScroll + i < all.size(); i++) {
            MagnetZones.Zone z = all.get(zoneScroll + i);
            int row = first + i * ZONE_H;
            theme.drawButtonBg(g, x, row, rowW, ZONE_H - 2, true, z.equals(hovered), false);
            int ink = z.equals(hovered) ? theme.btnHoverText : theme.btnText, press = theme.buttonTextYOffset(true, z.equals(hovered));
            // The colour it has in the world.
            g.fill(x + 3, row + 3 + press, x + 6, row + ZONE_H - 6 + press, z.everyone() ? 0xFFFFA64D : 0xFF33E6FF);
            Component way = way(z);
            GuiKitTheme.drawClippedText(g, font, title(z), x + 10, end - 8 - font.width(way), row + 5 + press, ink, false);
            g.drawString(font, way, end - 4 - font.width(way), row + 5 + press, ink, false);
        }

        if (hovered != null)
            g.renderComponentTooltip(font, List.of(title(hovered), corners(hovered), where(hovered),
                    Component.translatable("foxstweaks.magnet.zone.row_help").withStyle(ChatFormatting.DARK_GRAY)), mouseX, mouseY);
    }

    private int rowWidth() {
        return WIDTH - (zoneBar == null ? 0 : KitScrollbar.SMALL_W + 1);
    }

    private MagnetZones.Zone zoneAt(List<MagnetZones.Zone> all, double mouseX, double mouseY) {
        int row = Mth.floor((mouseY - top - BODY - ZONE_LIST) / ZONE_H);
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

    @Override
    boolean clickedPage(double mouseX, double mouseY, int button) {
        MagnetZones.Zone at = tab == Tab.ZONES && zone == null ? zoneAt(sorted(), mouseX, mouseY) : null;
        if (at == null || button > 1)
            return false;

        if (button == 0)
            zone = at;
        else if (removable(at))
            drop(at);
        rebuildWidgets();
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (super.mouseScrolled(mouseX, mouseY, scrollX, scrollY))
            return true;
        if (tab != Tab.ZONES || zone != null)
            return false;

        zoneScroll -= (int) Math.signum(scrollY);
        return true;
    }

    @Override
    public void removed() {
        // Kept for the way back from shaping it in the world.
        if (zone != null && typedName != null)
            put(zone, zone);
        super.removed();
    }

    // ---- hooks for client/dev/MagnetCheck ----

    public MagnetSettings devSettings() {
        return settings;
    }

    public void devClickInventory(int slot) {
        panel.clickInventory(slot);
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
}
