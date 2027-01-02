package dev.watdafawx.foxstweaks.client;

import java.util.List;
import java.util.Locale;

import org.anti_ad.mc.ipn.api.IPNButton;
import org.anti_ad.mc.ipn.api.IPNGuiHint;
import org.anti_ad.mc.ipn.api.IPNPlayerSideOnly;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.magnet.FilterList;
import dev.watdafawx.foxstweaks.magnet.MagnetMenu;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import dev.watdafawx.foxstweaks.magnet.MagnetSettings;
import dev.watdafawx.foxstweaks.magnet.MagnetSettings.Flags;
import dev.watdafawx.foxstweaks.magnet.MagnetZones;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitIconButton;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitSlider;
import io.github.watdafawx.foxui.KitSprites;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The magnet's menu: how it pulls and its filters, with the zones where it does not in the panel at the right. Every change is
 * sent to the server at once.
 */
@IPNPlayerSideOnly
@IPNGuiHint(button = IPNButton.SORT, bottom = MagnetWindow.IPN_BELOW)
@IPNGuiHint(button = IPNButton.SORT_COLUMNS, bottom = MagnetWindow.IPN_BELOW)
@IPNGuiHint(button = IPNButton.SORT_ROWS, bottom = MagnetWindow.IPN_BELOW)
@IPNGuiHint(button = IPNButton.MOVE_TO_CONTAINER, horizontalOffset = MagnetWindow.IPN_AWAY)
@IPNGuiHint(button = IPNButton.MOVE_TO_PLAYER, horizontalOffset = MagnetWindow.IPN_AWAY)
@IPNGuiHint(button = IPNButton.CONTINUOUS_CRAFTING, horizontalOffset = MagnetWindow.IPN_AWAY)
@IPNGuiHint(button = IPNButton.PROFILE_SELECTOR, hide = true)
public class MagnetScreen extends MagnetWindow {
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen(FoxKit.PREFS, "magnet", 320, 240);
    private static final int H = 195, ZONE_ROWS = 5, ZONE_H = 19, ZONE_TOP = 20;
    private static final ChatFormatting[] LINK_TEXT = {ChatFormatting.GRAY, ChatFormatting.RED, ChatFormatting.GOLD, ChatFormatting.GREEN};
    /** The row of switches, with the bit of each in {@link Flags}. */
    private static final String[] SWITCHES = {"instant", "no_delay", "xp", "sneak", "own", "follow"};
    private static final int[] FLAGS = {Flags.INSTANT, Flags.NO_DELAY, Flags.XP, Flags.SNEAK_PAUSES, Flags.IGNORE_OWN, Flags.FOLLOW};
    private static final Item[] PICTURES = {Items.ENDER_PEARL, Items.CLOCK, Items.EXPERIENCE_BOTTLE, Items.LEATHER_BOOTS, Items.SNOWBALL, Items.LEAD};

    private final boolean held;
    private final int maxRange;
    private MagnetSettings settings;
    private int ae;
    private List<MagnetZones.Zone> zones;
    /** The zone whose page is open in the panel, null for the list. */
    private MagnetZones.Zone zone;
    /** Answers of the server to wait for before an open zone that is not listed counts as gone. */
    private int awaited;
    /** A name being typed, sent once the page or the screen is left. */
    private String typedName;
    /** How far a zone around the player reaches; the box shows in the world while that is pointed at. */
    private static int radius = 8;
    private int zoneScroll;
    private MagnetZones.Zone hovered;
    private TextButton around;
    private Stepper reach;

    MagnetScreen(MagnetMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, null);
        MagnetNetwork.State state = menu.magnet;
        held = state.held();
        maxRange = state.maxRange();
        settings = state.settings();
        ae = state.ae();
        zones = state.zones();
        MagnetClient.zones(zones);

        MagnetScreen was = before(MagnetScreen.class);
        if (was == null)
            return;

        resume(was);
        zoneScroll = was.zoneScroll;
        zone = was.zone != null && zones.contains(was.zone) ? was.zone : null;
    }

    @Override
    void askOpen() {
        PacketDistributor.sendToServer(new MagnetNetwork.Key(true));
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
        if (side && minecraft != null)
            rebuildWidgets();
    }

    private void change(MagnetSettings next) {
        settings = next;
        PacketDistributor.sendToServer(new MagnetNetwork.Save(held, next));
    }

    // ---- the window ----

    /** The zones are outlined in the world while their panel is open. */
    @Override
    boolean watching() {
        return side;
    }

    @Override
    int height() {
        return H;
    }

    @Override
    public int row() {
        return 63;
    }

    @Override
    public int inventory() {
        return MagnetMenu.MAGNET_Y;
    }

    @Override
    void initWindow(int x, int y) {
        for (int i = 0; i < SWITCHES.length; i++) {
            int flag = FLAGS[i];
            icon(i, y + 20, ItemButton.item(new ItemStack(PICTURES[i])), "foxstweaks.magnet." + SWITCHES[i], () -> settings.flags().get(flag),
                    () -> flip(flag));
        }
        icon(6, y + 20, ItemButton.item(new ItemStack(Items.DIAMOND_SWORD)), "foxstweaks.filter.protect", () -> filters().protect(),
                () -> save(filters().withProtect(!filters().protect())));
        icon(7, y + 20, ItemButton.item(new ItemStack(Items.PAPER)), "foxstweaks.magnet.hud.edit", null,
                () -> minecraft.setScreen(new MagnetHudScreen(this)));

        Tips.tip(addRenderableWidget(new KitSlider(this::theme, x, y + 42, WIDTH, 15, Component.translatable("foxstweaks.magnet.range").getString(),
                1, maxRange, Math.min(settings.range(), maxRange), "", 0xFF56B4E9, v -> change(settings.withRange(v)))), "foxstweaks.magnet.range");
    }

    @Override
    void drawWindow(GuiGraphics g, int x, int y) {
        theme.drawDivider(g, x, y + 59, WIDTH);
    }

    @Override
    List<Component> about() {
        return List.of(title, Component.translatable("foxstweaks.magnet." + (on() ? "on" : "off")).withStyle(on() ? ChatFormatting.GREEN : ChatFormatting.RED));
    }

    @Override
    ItemStack sideIcon() {
        return new ItemStack(Items.BARRIER);
    }

    @Override
    String sideKey() {
        return "foxstweaks.magnet.zones";
    }

    @Override
    void toggleSide() {
        leaveZone();
        super.toggleSide();
    }

    @Override
    public void opening() {
        if (width < BOTH)
            leaveZone();
        super.opening();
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

    // ---- zones ----

    /** Whether the zones are on show, here and in the world. */
    boolean showsZones() {
        return side;
    }

    /** The zone to show with faces in the world: the open one, the one under the mouse, or what the button would make. */
    MagnetZones.Zone picked() {
        return !side ? null : zone != null ? zone : hovered != null ? hovered
                : around != null && (around.isHovered() || reach.isHovered() || reach.typing()) ? aroundMe() : null;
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

    /** Swaps a zone for a changed one, or adds one. An open one stays open. */
    private void put(MagnetZones.Zone old, MagnetZones.Zone next) {
        if (typedName != null)
            next = next.named(typedName);
        typedName = null;

        if (next.equals(old))
            return;

        if (old != null)
            PacketDistributor.sendToServer(new MagnetNetwork.EditZone(held, true, old));
        PacketDistributor.sendToServer(new MagnetNetwork.EditZone(held, false, next));
        if (zone == null)
            return;

        zone = next;
        awaited = 2;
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

    private int rows() {
        return Mth.clamp(zones.size(), 1, ZONE_ROWS);
    }

    @Override
    int sideHeight() {
        return zone != null ? 155 : ZONE_TOP + rows() * ZONE_H + 59;
    }

    @Override
    void initSide(int x, int y) {
        around = null;
        hovered = null;
        if (zone != null)
            initZone(x, y);
        else
            initZones(x, y);
    }

    private void initZones(int x, int y) {
        List<MagnetZones.Zone> all = sorted();
        zoneScroll = Mth.clamp(zoneScroll, 0, Math.max(0, all.size() - ZONE_ROWS));

        for (int i = 0; i < ZONE_ROWS && zoneScroll + i < all.size(); i++) {
            MagnetZones.Zone z = all.get(zoneScroll + i);
            int row = y + ZONE_TOP + i * ZONE_H;

            addRenderableWidget(new ZoneButton(x, row, z));
            var everyone = addRenderableWidget(new ItemButton(this::theme, x + 61, row, ItemButton.mono("everyone"), "foxstweaks.magnet.zone.everyone",
                    () -> put(z, z.forEveryone(!z.everyone())))).square(16).toggles(z::everyone);
            everyone.active = editable(z);
            var remove = addRenderableWidget(new ItemButton(this::theme, x + 78, row, ItemButton.mono("trash"), "foxstweaks.magnet.zone.remove",
                    () -> drop(z))).square(16);
            remove.active = removable(z);
        }

        int at = y + ZONE_TOP + rows() * ZONE_H + 3;
        around = button(x, at, SIDE_INNER, "foxstweaks.magnet.zone.around", () -> put(null, aroundMe()));
        reach = addRenderableWidget(new Stepper(this::theme, x + SIDE_INNER - 49, at + 17, 49, 1, 64, () -> radius, v -> radius = v).compact(14));
        reach.setTooltip(Tooltip.create(Component.translatable("foxstweaks.magnet.zone.radius.tip")));
        button(x, at + 33, SIDE_INNER - 18, "foxstweaks.magnet.zone.mark", () -> MagnetBlockerPicker.startZone(made -> {
            put(null, made);
            comeBack();
        })).tall(16);
        addRenderableWidget(new ItemButton(this::theme, x + SIDE_INNER - 16, at + 33, ItemButton.mono("outlines"), "foxstweaks.magnet.zone.show",
                () -> MagnetClient.showOutlines = !MagnetClient.showOutlines)).square(16).toggles(() -> MagnetClient.showOutlines);
    }

    /** One zone in the list: the colour it has in the world, and its name. */
    private class ZoneButton extends TextButton {
        private final MagnetZones.Zone zone;

        ZoneButton(int x, int y, MagnetZones.Zone zone) {
            super(MagnetScreen.this::theme, x, y, 60, name(zone), () -> {
                MagnetScreen.this.zone = zone;
                rebuildWidgets();
            });
            this.zone = zone;
            left().indent(5).mayCut().tip(() -> name(zone).append("\n").append(way(zone)).append("\n").append(Component.empty().append(corners(zone))
                    .append("\n").append(where(zone)).append("\n").append(Component.translatable("foxstweaks.magnet.zone.row_help")).withStyle(ChatFormatting.GRAY)));
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            super.renderWidget(g, mouseX, mouseY, partialTick);
            g.fill(getX() + 1, getY() + 1, getX() + 3, getY() + height - 2, zone.everyone() ? 0xFFFFA64D : 0xFF33E6FF);
        }
    }

    /** One zone as a page of its own: name, shaping it in the world, whom it stops, exact numbers. */
    private void initZone(int x, int y) {
        boolean mine = editable(zone);
        addRenderableWidget(new KitIconButton(this::theme, x - 2, y + 3, 16, KitSprites.Icon.ARROW_LEFT,
                Component.translatable("foxstweaks.magnet.zone.back"), b -> {
                    leaveZone();
                    rebuildWidgets();
                }));

        var everyone = addRenderableWidget(new ItemButton(this::theme, x + SIDE_INNER - 33, y + 3, ItemButton.mono("everyone"),
                "foxstweaks.magnet.zone.everyone", () -> {
                    put(zone, zone.forEveryone(!zone.everyone()));
                    rebuildWidgets();
                })).square(16).toggles(() -> zone != null && zone.everyone());
        everyone.active = mine;
        var trash = addRenderableWidget(new ItemButton(this::theme, x + SIDE_INNER - 16, y + 3, ItemButton.mono("trash"), "foxstweaks.magnet.zone.remove", () -> {
            drop(zone);
            rebuildWidgets();
        })).square(16);
        trash.active = removable(zone);

        Component hint = Component.translatable("foxstweaks.magnet.zone.name");
        var name = new KitEditBox(this::theme, font, x, y + 22, SIDE_INNER, 16, hint).setPlaceholder(hint);
        name.setMaxLength(MagnetZones.Zone.NAME);
        name.setValue(typedName != null ? typedName : zone.name());
        name.setResponder(value -> typedName = value);
        name.setEditable(mine);
        addRenderableWidget(name);

        button(x, y + 41, SIDE_INNER, "foxstweaks.magnet.zone.adjust", () -> ZoneAdjuster.start(zone, shaped -> {
            // A name typed before is newer than the one it was shaped with.
            if (shaped != null)
                put(zone, shaped.named(zone.name()));
            comeBack();
        })).active = mine;

        for (Direction.Axis axis : Direction.Axis.values()) {
            int row = y + 70 + axis.ordinal() * 17, most = axis.isHorizontal() ? MagnetZones.MAX_SIZE : 4096;
            Direction up = Direction.get(Direction.AxisDirection.POSITIVE, axis);
            Stepper size = new Stepper(this::theme, x + 9, row, 43, 1, most,
                    () -> zone == null ? 0 : zone.max().get(axis) - zone.min().get(axis) + 1,
                    v -> put(zone, zone.between(zone.min(), zone.max().relative(up, v - 1 - zone.max().get(axis) + zone.min().get(axis))))).compact(16);
            Stepper move = new Stepper(this::theme, x + SIDE_INNER - 41, row, 41, -30_000_000, 30_000_000,
                    () -> zone == null ? 0 : zone.min().get(axis), v -> {
                        int by = v - zone.min().get(axis);
                        put(zone, zone.between(zone.min().relative(up, by), zone.max().relative(up, by)));
                    }).caption(axis.getName().toUpperCase(Locale.ROOT)).compact(16);
            size.setTooltip(Tooltip.create(Component.translatable("foxstweaks.magnet.zone.size.tip")));
            move.setTooltip(Tooltip.create(Component.translatable("foxstweaks.magnet.zone.move.tip")));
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

    private static MutableComponent name(MagnetZones.Zone z) {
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
    void drawSide(GuiGraphics g, int x, int y) {
        if (zone == null) {
            g.drawString(font, Component.translatable("foxstweaks.magnet.zones.title"), x + 1, y + 7, theme.text, false);
            Component count = Component.literal(zones.size() + "/" + MagnetZones.MAX_PER_PLAYER);
            g.drawString(font, count, x + SIDE_INNER - font.width(count), y + 7, theme.muted, false);
            if (zones.isEmpty())
                GuiKitTheme.drawClippedText(g, font, Component.translatable("foxstweaks.magnet.zone.none"), x + 1, x + SIDE_INNER, y + ZONE_TOP + 5, theme.muted, false);
            g.drawString(font, Component.translatable("foxstweaks.magnet.zone.radius"), x + 1, y + ZONE_TOP + rows() * ZONE_H + 24, theme.text, false);

            if (zones.size() > ZONE_ROWS) {
                int bx = x + SIDE_INNER + 1, by = y + ZONE_TOP, tall = ZONE_ROWS * ZONE_H - 3, thumb = tall * ZONE_ROWS / zones.size();
                int from = by + (tall - thumb) * zoneScroll / (zones.size() - ZONE_ROWS);
                g.fill(bx, by, bx + 3, by + tall, theme.scrollTrack | 0xFF000000);
                g.fill(bx, from, bx + 3, from + thumb, theme.accentBlue);
            }
            return;
        }

        GuiKitTheme.drawClippedText(g, font, Component.translatable("foxstweaks.magnet.zone"), x + 17, x + SIDE_INNER - 35, y + 7, theme.text, false);
        String[] heads = {"size", "offset"};
        for (int i = 0; i < 2; i++) {
            Component head = Component.translatable("foxstweaks.magnet_blocker." + heads[i]);
            g.drawString(font, head, (i == 0 ? x + 30 : x + SIDE_INNER - 20) - font.width(head) / 2, y + 60, theme.muted, false);
        }
        for (int i = 0; i < 3; i++)
            g.drawString(font, "XYZ".substring(i, i + 1), x + 1, y + 75 + i * 17, theme.text, false);
        for (int i = 0; i < 2; i++) {
            BlockPos at = i == 0 ? zone.min() : zone.max();
            GuiKitTheme.drawClippedText(g, font, Component.literal(at.getX() + " " + at.getY() + " " + at.getZ()), x + 1, x + SIDE_INNER + 4,
                    y + 125 + i * 11, theme.muted, false);
        }
    }

    @Override
    void overWindow(GuiGraphics g, int x, int y, int mouseX, int mouseY) {
        hovered = null;
        for (var child : children())
            if (child instanceof ZoneButton b && mouseX >= 0 && b.isHovered())
                hovered = b.zone;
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
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (super.mouseScrolled(mouseX, mouseY, scrollX, scrollY))
            return true;
        if (!side || zone != null || zones.size() <= ZONE_ROWS || mouseX < leftPos + W || scrollY == 0)
            return false;

        zoneScroll -= (int) Math.signum(scrollY);
        rebuildWidgets();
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
