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
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import io.github.watdafawx.foxui.KitSlider;
import io.github.watdafawx.foxui.KitToggleButton;
import net.minecraft.client.gui.GuiGraphics;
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
 */
public class MagnetScreen extends Screen implements KitScaled, GhostFilters {
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen(FoxKit.PREFS, "magnet", 360, 250);
    private static final int W = 344, H = 244;
    private static final int ZONE_ROWS = 8, ZONE_H = 13;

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
    private int left, top;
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
    }

    @Override
    protected void init() {
        theme = FoxKit.PREFS.loadTheme();
        left = (width - W) / 2;
        top = (height - H) / 2;

        icons.clear();
        int tabW = (W - 20) / Tab.values().length;
        ItemStack[] tabIcons = {new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get()), new ItemStack(Items.HOPPER), aeIcon(),
                new ItemStack(Items.LAVA_BUCKET), new ItemStack(MagnetBlocks.MAGNET_BLOCKER_ITEM.get())};
        for (Tab t : Tab.values()) {
            int x = left + 10 + t.ordinal() * tabW;
            String name = "foxstweaks.magnet.tab." + t.name().toLowerCase(java.util.Locale.ROOT);
            Tips.tip(addRenderableWidget(new KitButton(this::theme, x, top + 24, tabW - 2, 18,
                    Component.literal(PAD).append(Component.translatable(name)), b -> show(t))), name).setSelected(t == tab);
            icons.add(new Icon(tabIcons[t.ordinal()], x + 3, top + 24));
        }

        KitDisplayMenu display = new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, this::theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode);
            rebuildWidgets();
        }, SCALE);
        addRenderableWidget(display.trigger(left + W - 26, top + 5));

        int y = top + 48;

        switch (tab) {
            case GENERAL -> initGeneral(y);
            case PICKUP -> {
                mode(left + 10, y, 160, "pickup", settings.pickup(), f -> settings.withPickup(f));
                filters(() -> settings.pickup().rules(), r -> settings.withPickup(new MagnetSettings.Filter(settings.pickup().whitelist(), r)),
                        settings.pickup().whitelist() ? "amount.limit" : null);
            }
            case AE2 -> {
                flag(left + 10, y, 100, 6, "ae_on");
                flag(left + 114, y, 100, 7, "ae_overflow");
                mode(left + 218, y, 116, "ae", settings.ae(), f -> settings.withAe(f));
                filters(() -> settings.ae().rules(), r -> settings.withAe(new MagnetSettings.Filter(settings.ae().whitelist(), r)),
                        settings.ae().whitelist() ? "amount.stay" : null);
            }
            case VOID -> {
                flag(left + 10, y, 160, 8, "void_on");
                flag(left + 174, y, 160, 9, "protect");
                filters(() -> settings.voids(), r -> settings.withVoids(r), "amount.keep");
            }
            case ZONES -> initZones(y);
        }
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
        flag(x, y, w, bit, key, false);
    }

    private void flag(int x, int y, int w, int bit, String key, boolean iconed) {
        Tips.tip(addRenderableWidget(new KitToggleButton(this::theme, x, y, w, 18,
                Component.literal(iconed ? PAD : "").append(Component.translatable("foxstweaks.magnet." + key)),
                () -> settings.flags().get(bit),
                b -> change(settings.withFlags(settings.flags().toggled(bit))))), "foxstweaks.magnet." + key);
    }

    /** A square toggle that shows only an icon and is lit while on; its tooltip names it. */
    private void iconFlag(int x, int y, int bit, String key, ItemStack icon) {
        KitButton button = new KitButton(this::theme, x, y, 18, 18, Component.empty(), b -> {
            change(settings.withFlags(settings.flags().toggled(bit)));
            ((KitButton) b).setSelected(settings.flags().get(bit));
        });
        button.setSelected(settings.flags().get(bit));
        Tips.tip(addRenderableWidget(button), "foxstweaks.magnet." + key);
        icons.add(new Icon(icon, x + 3, y));
    }

    private void mode(int x, int y, int w, String key, MagnetSettings.Filter filter,
            java.util.function.Function<MagnetSettings.Filter, MagnetSettings> apply) {
        String label = "foxstweaks.magnet." + key + (filter.whitelist() ? ".white" : ".black");
        Tips.tip(addRenderableWidget(new KitButton(this::theme, x, y, w, 18, Component.translatable(label), b -> {
            change(apply.apply(new MagnetSettings.Filter(!filter.whitelist(), filter.rules())));
            rebuildWidgets();
        })), label);
    }

    private void initGeneral(int y) {
        String[] keys = {"enabled", "instant", "follow", "xp", "sneak", "own"};
        ItemStack[] art = {new ItemStack(Items.LEVER), new ItemStack(Items.ENDER_PEARL), new ItemStack(Items.CHEST),
                new ItemStack(Items.EXPERIENCE_BOTTLE), new ItemStack(Items.LEATHER_BOOTS), new ItemStack(Items.DROPPER)};
        for (int bit = 0; bit < keys.length; bit++) {
            int x = left + 10 + bit % 2 * 164, rowY = y + bit / 2 * 22;
            // Instant pickup is a split button: its right end is the no-pickup-delay switch.
            flag(x, rowY, bit == 1 ? 141 : 160, bit, keys[bit], true);
            icons.add(new Icon(art[bit], x + 4, rowY));

            if (bit == 1)
                iconFlag(x + 142, rowY, 10, "no_delay", new ItemStack(Items.CLOCK));
        }

        Tips.tip(addRenderableWidget(new KitSlider(this::theme, left + 10, y + 70, W - 20, 18,
                Component.translatable("foxstweaks.magnet.range").getString(), 1, maxRange,
                Math.min(settings.range(), maxRange), "", 0xFF56B4E9, v -> change(settings.withRange(v)))), "foxstweaks.magnet.range");
        button(left + 10, y + 140, 160, "hud.edit", () -> minecraft.setScreen(new MagnetHudScreen(this)));
    }

    private void filters(Supplier<List<Rule>> rules, Function<List<Rule>, MagnetSettings> apply, String amount) {
        panel.init(left + 10, top + 80, rules, r -> change(apply.apply(r)), amount);
    }

    private void initZones(int y) {
        button(left + 10, y, 106, "zone.a", () -> cornerA = here());
        button(left + 119, y, 106, "zone.b", () -> cornerB = here());
        button(left + 228, y, 106, "zone.add", () -> {
            if (cornerA != null && cornerB != null)
                addZone(cornerA, cornerB);
        });
        button(left + 10, y + 22, 106, "zone.around", () -> {
            BlockPos at = minecraft.player.blockPosition();
            addZone(at.offset(-radius, -radius, -radius), at.offset(radius, radius, radius));
        });
        Tips.tip(addRenderableWidget(new KitSlider(this::theme, left + 119, y + 22, 215, 18,
                Component.translatable("foxstweaks.magnet.zone.radius").getString(), 1, 64, radius, "", 0xFF56B4E9,
                v -> radius = v)), "foxstweaks.magnet.zone.radius");
        Tips.tip(addRenderableWidget(new KitToggleButton(this::theme, left + 10, y + 44, 160, 18,
                Component.translatable("foxstweaks.magnet.zone.everyone"), () -> everyone, b -> everyone = !everyone)),
                "foxstweaks.magnet.zone.everyone");
        Tips.tip(addRenderableWidget(new KitToggleButton(this::theme, left + 174, y + 44, 160, 18,
                Component.translatable("foxstweaks.magnet.zone.show"), () -> MagnetClient.showOutlines,
                b -> MagnetClient.showOutlines = !MagnetClient.showOutlines)), "foxstweaks.magnet.zone.show");
    }

    private void button(int x, int y, int w, String key, Runnable action) {
        Tips.tip(addRenderableWidget(new KitButton(this::theme, x, y, w, 18, Component.translatable("foxstweaks.magnet." + key),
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
        theme.drawPanel(g, left, top, W, H);
        g.drawString(font, title, left + 10, top + 9, theme.text, false);

        if (listTab()) {
            panel.drawSlots(g);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int y = top + 48;

        // Small item icons sitting in the space the labels leave at their left.
        for (Icon icon : icons) {
            g.pose().pushPose();
            g.pose().translate(icon.x(), icon.y() + 3, 0);
            g.pose().scale(0.75F, 0.75F, 1.0F);
            g.renderItem(icon.stack(), 0, 0);
            g.pose().popPose();
        }

        if (tab == Tab.GENERAL) {
            g.drawWordWrap(font, Component.translatable("foxstweaks.magnet.tooltip.use"), left + 10, y + 100, W - 20, theme.muted);
        } else if (tab == Tab.ZONES) {
            renderZones(g, y + 68);
        } else {
            Component status = Component.translatable(tab == Tab.AE2 ? "foxstweaks.magnet.ae.status" + ae : "foxstweaks.magnet.list_help");
            g.drawString(font, status, left + 10, y + 22, theme.muted, false);
            panel.render(g, font, mouseX, mouseY);
        }
    }

    private void renderZones(GuiGraphics g, int y) {
        if (zones.isEmpty()) {
            g.drawString(font, Component.translatable("foxstweaks.magnet.zone.none"), left + 10, y, theme.muted, false);
        }

        zoneScroll = Mth.clamp(zoneScroll, 0, Math.max(0, zones.size() - ZONE_ROWS));

        for (int i = 0; i < ZONE_ROWS && zoneScroll + i < zones.size(); i++) {
            MagnetZones.Zone z = zones.get(zoneScroll + i);
            String text = z.min().toShortString() + " -> " + z.max().toShortString() + "  " + z.dimension().location().getPath()
                    + (z.everyone() ? "  (all)" : "");
            g.drawString(font, font.plainSubstrByWidth(text, W - 40), left + 10, y + i * ZONE_H, theme.text, false);
            g.drawString(font, "x", left + W - 18, y + i * ZONE_H, 0xFFFF6060, false);
        }

        String corners = "A: " + (cornerA == null ? "-" : cornerA.toShortString()) + "   B: " + (cornerB == null ? "-" : cornerB.toShortString());
        g.drawString(font, corners, left + 10, top + H - 14, theme.muted, false);
    }

    // ---- input ----

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button))
            return true;

        if (listTab()) {
            return panel.clicked(mouseX, mouseY, button);
        } else if (tab == Tab.ZONES && mouseX >= left + W - 22 && mouseX < left + W - 10) {
            int row = Mth.floor((mouseY - (top + 48 + 68)) / ZONE_H);
            if (row >= 0 && row < ZONE_ROWS && zoneScroll + row < zones.size()) {
                PacketDistributor.sendToServer(new MagnetNetwork.EditZone(held, true, zones.get(zoneScroll + row)));
                return true;
            }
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
        return new int[] {left, top, W, H};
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
