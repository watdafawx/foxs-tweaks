package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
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
import io.github.watdafawx.foxui.KitCheckbox;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import io.github.watdafawx.foxui.KitSlider;
import io.github.watdafawx.foxui.KitToggleButton;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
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
    private static final int NOMINAL_H = 236;
    /** Below the title and the tabs. */
    private static final int BODY = 44;
    private static final int ZONE_ROWS = 5, ZONE_H = 20;

    public enum Tab {
        GENERAL, PICKUP, AE2, VOID, ZONES
    }

    private static Tab tab = Tab.GENERAL;
    private static BlockPos cornerA, cornerB;
    private static boolean everyone;
    private static int radius = 8;

    private record Icon(ItemStack stack, int x, int y) {
    }

    /** Room left at the start of a label for its icon. */
    private static final String PAD = "    ";

    private final List<Icon> icons = new ArrayList<>();
    private GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    private final boolean held;
    private final int maxRange;
    private MagnetSettings settings;
    private int ae;
    private List<MagnetZones.Zone> zones;
    private int zoneScroll;
    private final FilterPanel panel = new FilterPanel(this, this::theme, this::rebuildWidgets);
    private int left, top, h = NOMINAL_H;
    /** Where the AE2 status line or the zone list starts. */
    private int textY;
    /** The block looked at when the menu was opened, for the zone corners. */
    private final BlockPos looked;

    public MagnetScreen(MagnetNetwork.State state) {
        super(Component.translatable("foxstweaks.magnet.title"));
        held = state.held();
        maxRange = state.maxRange();
        settings = state.settings();
        ae = state.ae();
        zones = state.zones();

        HitResult hit = net.minecraft.client.Minecraft.getInstance().hitResult;
        looked = hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK ? block.getBlockPos() : null;
    }

    void update(MagnetNetwork.State state) {
        zones = state.zones();
        ae = state.ae();

        // The list is as long as its zones.
        if (tab == Tab.ZONES && minecraft != null)
            rebuildWidgets();
    }

    @Override
    protected void init() {
        theme = FoxKit.PREFS.loadTheme();
        left = (width - W) / 2;
        icons.clear();

        // The height first: the panel's follows from the room under what the tab puts above it. An open entry is a page of
        // its own, without the tab's switches.
        boolean entry = listTab() && panel.editing() >= 0;
        int above = entry ? BODY : switch (tab) {
            case GENERAL, ZONES -> BODY;
            case PICKUP -> BODY + 21;
            case AE2 -> BODY + 48;
            case VOID -> BODY + 35;
        };
        int body = switch (tab) {
            case GENERAL -> 178;
            case ZONES -> 82 + Mth.clamp(zones.size(), 1, ZONE_ROWS) * ZONE_H;
            case PICKUP -> plan(above, () -> settings.pickup().rules(),
                    r -> settings.withPickup(new MagnetSettings.Filter(settings.pickup().whitelist(), r)),
                    settings.pickup().whitelist() ? "amount.limit" : null);
            case AE2 -> plan(above, () -> settings.ae().rules(),
                    r -> settings.withAe(new MagnetSettings.Filter(settings.ae().whitelist(), r)),
                    settings.ae().whitelist() ? "amount.stay" : null);
            case VOID -> plan(above, () -> settings.voids(), r -> settings.withVoids(r), "amount.keep");
        };
        h = above + body + MARGIN;
        top = place(height, h);

        int x = left + MARGIN;
        ItemStack[] tabIcons = {new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get()), new ItemStack(Items.HOPPER), aeIcon(),
                new ItemStack(Items.LAVA_BUCKET), new ItemStack(MagnetBlocks.MAGNET_BLOCKER_ITEM.get())};
        for (Tab t : Tab.values()) {
            KitButton button = addRenderableWidget(new ItemButton(this::theme, x + t.ordinal() * 33, top + 22, 30,
                    tabIcons[t.ordinal()], name(t), () -> show(t)));
            button.setSelected(t == tab);
            button.setTooltip(Tooltip.create(Component.empty().append(name(t)).append("\n")
                    .append(Component.translatable(key(t) + ".tip").withStyle(ChatFormatting.GRAY))));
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
                    tick(x, y + 20, 6, "ae_on");
                    tick(x + 90, y + 20, 7, "ae_overflow");
                    textY = y + 36;
                }
                case VOID -> {
                    tick(x, y, 8, "void_on");
                    tick(x, y + 16, 9, "protect");
                }
                case ZONES -> initZones(x, y);
            }

        if (listTab())
            panel.place(x, top + above);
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

    private GuiKitTheme theme() {
        return theme;
    }

    public void show(Tab next) {
        tab = next;
        panel.close();
        rebuildWidgets();
    }

    private void change(MagnetSettings next) {
        settings = next;
        PacketDistributor.sendToServer(new MagnetNetwork.Save(held, next));
    }

    private static ItemStack aeIcon() {
        Item cell = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("ae2", "item_storage_cell_1k"));
        return new ItemStack(cell == Items.AIR ? Items.ENDER_CHEST : cell);
    }

    private void flag(int x, int y, int w, int bit, String key) {
        Tips.tip(addRenderableWidget(new KitToggleButton(this::theme, x, y, w, 18,
                Component.literal(PAD).append(Component.translatable("foxstweaks.magnet." + key)),
                () -> settings.flags().get(bit),
                b -> change(settings.withFlags(settings.flags().toggled(bit))))), "foxstweaks.magnet." + key);
    }

    /** The same as a tick box, where two share a row. */
    private void tick(int x, int y, int bit, String key) {
        Tips.tip(addRenderableWidget(new KitCheckbox(this::theme, x, y, Component.translatable("foxstweaks.magnet." + key),
                settings.flags().get(bit), on -> change(settings.withFlags(settings.flags().toggled(bit))))),
                "foxstweaks.magnet." + key);
    }

    /** A square toggle that shows only an icon and is lit while on; its tooltip names it. */
    private void iconFlag(int x, int y, int bit, String key, ItemStack icon) {
        KitButton button = addRenderableWidget(new ItemButton(this::theme, x, y, 18, icon,
                Component.translatable("foxstweaks.magnet." + key), () -> {
                    change(settings.withFlags(settings.flags().toggled(bit)));
                    rebuildWidgets();
                }));
        Tips.tip(button, "foxstweaks.magnet." + key).setSelected(settings.flags().get(bit));
    }

    private void mode(int x, int y, String key, MagnetSettings.Filter filter,
            java.util.function.Function<MagnetSettings.Filter, MagnetSettings> apply) {
        String label = "foxstweaks.magnet." + key + (filter.whitelist() ? ".white" : ".black");
        Tips.tip(addRenderableWidget(new KitButton(this::theme, x, y, FilterPanel.WIDTH, 18, Component.translatable(label), b -> {
            change(apply.apply(new MagnetSettings.Filter(!filter.whitelist(), filter.rules())));
            rebuildWidgets();
        })), label);
    }

    private void initGeneral(int x, int y) {
        String[] keys = {"enabled", "instant", "follow", "xp", "sneak", "own"};
        ItemStack[] art = {new ItemStack(Items.LEVER), new ItemStack(Items.ENDER_PEARL), new ItemStack(Items.CHEST),
                new ItemStack(Items.EXPERIENCE_BOTTLE), new ItemStack(Items.LEATHER_BOOTS), new ItemStack(Items.DROPPER)};
        for (int bit = 0; bit < keys.length; bit++) {
            int rowY = y + bit * 20;
            // Instant pickup is a split button: its right end is the no-pickup-delay switch.
            flag(x, rowY, bit == 1 ? 142 : FilterPanel.WIDTH, bit, keys[bit]);
            icons.add(new Icon(art[bit], x + 4, rowY));

            if (bit == 1)
                iconFlag(x + 144, rowY, 10, "no_delay", new ItemStack(Items.CLOCK));
        }

        Tips.tip(addRenderableWidget(new KitSlider(this::theme, x, y + 120, FilterPanel.WIDTH, 18,
                Component.translatable("foxstweaks.magnet.range").getString(), 1, maxRange,
                Math.min(settings.range(), maxRange), "", 0xFF56B4E9, v -> change(settings.withRange(v)))), "foxstweaks.magnet.range");
        button(x, y + 140, FilterPanel.WIDTH, "hud.edit", () -> minecraft.setScreen(new MagnetHudScreen(this)));
        textY = y + 161;
    }

    private int plan(int above, Supplier<List<Rule>> rules, Function<List<Rule>, MagnetSettings> apply, String amount) {
        return panel.plan(above, rules, r -> change(apply.apply(r)), amount, "foxstweaks.magnet.list_help");
    }

    /** Sets a corner; the button then says which block it is. */
    private void corner(int x, int y, String key, String letter, BlockPos at, Runnable set) {
        Component label = at == null ? Component.translatable("foxstweaks.magnet." + key)
                : Component.literal(letter + ": " + at.getX() + " " + at.getY() + " " + at.getZ());
        Tips.tip(addRenderableWidget(new KitButton(this::theme, x, y, 80, 18, label, b -> {
            set.run();
            rebuildWidgets();
        })), "foxstweaks.magnet." + key);
    }

    private void initZones(int x, int y) {
        corner(x, y, "zone.a", "A", cornerA, () -> cornerA = here());
        corner(x + 82, y, "zone.b", "B", cornerB, () -> cornerB = here());
        button(x, y + 20, FilterPanel.WIDTH, "zone.add", () -> addZone(cornerA, cornerB)).active = cornerA != null && cornerB != null;
        button(x, y + 40, 84, "zone.around", () -> {
            BlockPos at = minecraft.player.blockPosition();
            addZone(at.offset(-radius, -radius, -radius), at.offset(radius, radius, radius));
        });
        Tips.tip(addRenderableWidget(new KitSlider(this::theme, x + 86, y + 40, 76, 18,
                Component.translatable("foxstweaks.magnet.zone.radius").getString(), 1, 64, radius, "", 0xFF56B4E9,
                v -> radius = v)), "foxstweaks.magnet.zone.radius");
        Tips.tip(addRenderableWidget(new KitCheckbox(this::theme, x, y + 61,
                Component.translatable("foxstweaks.magnet.zone.everyone"), everyone, on -> everyone = on)),
                "foxstweaks.magnet.zone.everyone");
        Tips.tip(addRenderableWidget(new KitCheckbox(this::theme, x + 96, y + 61,
                Component.translatable("foxstweaks.magnet.zone.show"), MagnetClient.showOutlines,
                on -> MagnetClient.showOutlines = on)), "foxstweaks.magnet.zone.show");
        textY = y + 82;
    }

    private KitButton button(int x, int y, int w, String key, Runnable action) {
        return Tips.tip(addRenderableWidget(new KitButton(this::theme, x, y, w, 18, Component.translatable("foxstweaks.magnet." + key),
                b -> action.run())), "foxstweaks.magnet." + key);
    }

    private BlockPos here() {
        return looked != null ? looked : minecraft.player.blockPosition();
    }

    private void addZone(BlockPos a, BlockPos b) {
        var zone = new MagnetZones.Zone(minecraft.player.getUUID(), minecraft.level.dimension(), a, b, everyone);
        PacketDistributor.sendToServer(new MagnetNetwork.EditZone(held, false, zone));
    }

    private static boolean listTab() {
        return tab == Tab.PICKUP || tab == Tab.AE2 || tab == Tab.VOID;
    }

    // ---- drawing ----

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0x68000000);
        theme.drawPanel(g, left, top, W, h);
        // The tabs are pictures, so the title names the open one.
        GuiKitTheme.drawClippedText(g, font, Component.empty().append(title).append(": ").append(name(tab)), left + MARGIN + 1,
                left + W - MARGIN - 20, top + 8, theme.text, false);

        if (listTab()) {
            panel.drawSlots(g);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int x = left + MARGIN;

        // Small item icons sitting in the space the labels leave at their left.
        for (Icon icon : icons)
            ItemButton.draw(g, icon.stack(), icon.x(), icon.y() + 3);

        if (tab == Tab.GENERAL) {
            g.drawWordWrap(font, Component.translatable("foxstweaks.magnet.tooltip.use"), x, textY, FilterPanel.WIDTH, theme.muted);
        } else if (tab == Tab.ZONES) {
            renderZones(g, x, mouseX, mouseY);
        } else {
            if (tab == Tab.AE2 && panel.editing() < 0) {
                GuiKitTheme.drawClippedText(g, font, Component.translatable("foxstweaks.magnet.ae.status" + ae), x,
                        x + FilterPanel.WIDTH, textY, ae == 3 ? theme.accentGreen : theme.muted, false);

                if (mouseX >= x && mouseX < x + FilterPanel.WIDTH && mouseY >= textY - 1 && mouseY < textY + 9)
                    g.renderTooltip(font, font.split(Component.translatable("foxstweaks.magnet.ae.status" + ae + ".tip"), 170),
                            mouseX, mouseY);
            }

            panel.render(g, font, mouseX, mouseY);
        }
    }

    /** The listed zone under the mouse, -1 for none. */
    private int zoneAt(double mouseX, double mouseY) {
        int row = Mth.floor((mouseY - textY) / ZONE_H);
        return mouseX >= left + MARGIN && mouseX < left + W - MARGIN && row >= 0 && row < ZONE_ROWS && zoneScroll + row < zones.size()
                ? zoneScroll + row : -1;
    }

    /** Two lines a zone: its first corner and size (the tooltip has both corners), then the dimension and whom it stops. The cross takes it away. */
    private void renderZones(GuiGraphics g, int x, int mouseX, int mouseY) {
        int right = x + FilterPanel.WIDTH;
        theme.drawDivider(g, x, textY - 4, FilterPanel.WIDTH);

        if (zones.isEmpty())
            g.drawString(font, Component.translatable("foxstweaks.magnet.zone.none"), x, textY + 1, theme.muted, false);

        zoneScroll = Mth.clamp(zoneScroll, 0, Math.max(0, zones.size() - ZONE_ROWS));

        for (int i = 0; i < ZONE_ROWS && zoneScroll + i < zones.size(); i++) {
            MagnetZones.Zone z = zones.get(zoneScroll + i);
            int y = textY + 1 + i * ZONE_H;
            GuiKitTheme.drawClippedText(g, font, size(z), x, right - 12, y, theme.text, false);
            GuiKitTheme.drawClippedText(g, font, where(z), x, right - 12, y + 9, theme.muted, false);
            g.drawString(font, "x", right - 7, y, theme.error, false);
        }

        int hovered = zoneAt(mouseX, mouseY);
        if (hovered >= 0)
            g.renderComponentTooltip(font, mouseX >= right - 12 ? List.of(Component.translatable("foxstweaks.magnet.zone.remove"))
                    : List.of(corners(zones.get(hovered)), where(zones.get(hovered))), mouseX, mouseY);
    }

    private static Component size(MagnetZones.Zone z) {
        return Component.literal(z.min().getX() + " " + z.min().getY() + " " + z.min().getZ() + ", "
                + (z.max().getX() - z.min().getX() + 1) + "x" + (z.max().getY() - z.min().getY() + 1) + "x"
                + (z.max().getZ() - z.min().getZ() + 1));
    }

    private static Component corners(MagnetZones.Zone z) {
        return Component.literal(z.min().getX() + " " + z.min().getY() + " " + z.min().getZ() + " \u2192 "
                + z.max().getX() + " " + z.max().getY() + " " + z.max().getZ());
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
        } else if (tab == Tab.ZONES && mouseX >= left + W - MARGIN - 12 && zoneAt(mouseX, mouseY) >= 0) {
            PacketDistributor.sendToServer(new MagnetNetwork.EditZone(held, true, zones.get(zoneAt(mouseX, mouseY))));
            return true;
        }

        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (listTab()) {
            if (panel.scrolled(mouseX, mouseY, scrollY))
                return true;
        } else if (tab == Tab.ZONES) {
            zoneScroll -= (int) Math.signum(scrollY);
            return true;
        }

        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (listTab() && panel.keyPressed(keyCode, scanCode))
            return true;

        if (keyCode != 256 && !(getFocused() instanceof KitEditBox) && (FoxsTweaksKeys.MAGNET.matches(keyCode, scanCode)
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

    public FilterPanel devPanel() {
        return panel;
    }

    /** Opens the settings of a listed rule. */
    public void devEditRule(int index) {
        panel.open(index);
    }
}
