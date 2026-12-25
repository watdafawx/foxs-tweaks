package dev.watdafawx.foxstweaks.client;

import java.util.ArrayList;
import java.util.List;

import dev.watdafawx.foxstweaks.FoxsTweaksItems;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocks;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import dev.watdafawx.foxstweaks.magnet.MagnetSettings;
import dev.watdafawx.foxstweaks.magnet.MagnetZones;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import io.github.watdafawx.foxui.KitSlider;
import io.github.watdafawx.foxui.KitSprites;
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
 * The magnet's quick menu. Every change is sent to the server at once. Filter lists are filled by clicking items in
 * the inventory shown at the bottom (or typing a tag / mod), so no container menu is needed.
 */
public class MagnetScreen extends Screen implements KitScaled {
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen(FoxKit.PREFS, "magnet", 360, 250);
    private static final int W = 344, H = 238;
    private static final int COLS = 18, ENTRY_ROWS = 3;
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
    private KitEditBox typed;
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
            addRenderableWidget(new KitButton(this::theme, x, top + 24, tabW - 2, 18, Component.literal(PAD)
                    .append(Component.translatable("foxstweaks.magnet.tab." + t.name().toLowerCase(java.util.Locale.ROOT))), b -> show(t)))
                    .setSelected(t == tab);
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
                initTypedRow(y);
            }
            case AE2 -> {
                flag(left + 10, y, 100, 6, "ae_on");
                flag(left + 114, y, 100, 7, "ae_overflow");
                mode(left + 218, y, 116, "ae", settings.ae(), f -> settings.withAe(f));
                initTypedRow(y);
            }
            case VOID -> {
                flag(left + 10, y, 160, 8, "void_on");
                flag(left + 174, y, 160, 9, "protect");
                initTypedRow(y);
            }
            case ZONES -> initZones(y);
        }
    }

    private GuiKitTheme theme() {
        return theme;
    }

    public void show(Tab next) {
        tab = next;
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
        addRenderableWidget(new KitToggleButton(this::theme, x, y, w, 18,
                Component.literal(iconed ? PAD : "").append(Component.translatable("foxstweaks.magnet." + key)),
                () -> settings.flags().get(bit),
                b -> change(settings.withFlags(settings.flags().toggled(bit)))));
    }

    private void mode(int x, int y, int w, String key, MagnetSettings.Filter filter,
            java.util.function.Function<MagnetSettings.Filter, MagnetSettings> apply) {
        addRenderableWidget(new KitButton(this::theme, x, y, w, 18,
                Component.translatable("foxstweaks.magnet." + key + (filter.whitelist() ? ".white" : ".black")), b -> {
                    change(apply.apply(new MagnetSettings.Filter(!filter.whitelist(), filter.entries())));
                    rebuildWidgets();
                }));
    }

    private void initGeneral(int y) {
        String[] keys = {"enabled", "instant", "follow", "xp", "sneak", "own"};
        ItemStack[] art = {new ItemStack(Items.LEVER), new ItemStack(Items.ENDER_PEARL), new ItemStack(Items.CHEST),
                new ItemStack(Items.EXPERIENCE_BOTTLE), new ItemStack(Items.LEATHER_BOOTS), new ItemStack(Items.DROPPER)};
        for (int bit = 0; bit < keys.length; bit++) {
            int x = left + 10 + bit % 2 * 164, rowY = y + bit / 2 * 22;
            flag(x, rowY, 160, bit, keys[bit], true);
            icons.add(new Icon(art[bit], x + 4, rowY));
        }

        addRenderableWidget(new KitSlider(this::theme, left + 10, y + 70, W - 20, 18,
                Component.translatable("foxstweaks.magnet.range").getString(), 1, maxRange,
                Math.min(settings.range(), maxRange), "", 0xFF56B4E9, v -> change(settings.withRange(v))));
    }

    private void initTypedRow(int y) {
        typed = new KitEditBox(this::theme, font, left + 10, y + 90, W - 70, 16, Component.translatable("foxstweaks.magnet.add_hint"))
                .setPlaceholder(Component.translatable("foxstweaks.magnet.add_hint"));
        typed.setMaxLength(128);
        addRenderableWidget(typed);
        addRenderableWidget(new KitButton(this::theme, left + W - 56, y + 89, 46, 18,
                Component.translatable("foxstweaks.magnet.add"), b -> addTyped()));
    }

    private void addTyped() {
        String entry = MagnetSettings.normalise(typed.getValue());

        if (entry != null) {
            add(entry);
            typed.setValue("");
        }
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
        addRenderableWidget(new KitSlider(this::theme, left + 119, y + 22, 215, 18,
                Component.translatable("foxstweaks.magnet.zone.radius").getString(), 1, 64, radius, "", 0xFF56B4E9, v -> radius = v));
        addRenderableWidget(new KitToggleButton(this::theme, left + 10, y + 44, 160, 18,
                Component.translatable("foxstweaks.magnet.zone.everyone"), () -> everyone, b -> everyone = !everyone));
        addRenderableWidget(new KitToggleButton(this::theme, left + 174, y + 44, 160, 18,
                Component.translatable("foxstweaks.magnet.zone.show"), () -> MagnetClient.showOutlines,
                b -> MagnetClient.showOutlines = !MagnetClient.showOutlines));
    }

    private void button(int x, int y, int w, String key, Runnable action) {
        addRenderableWidget(new KitButton(this::theme, x, y, w, 18, Component.translatable("foxstweaks.magnet." + key), b -> action.run()));
    }

    private BlockPos here() {
        return looked != null ? looked : minecraft.player.blockPosition();
    }

    private void addZone(BlockPos a, BlockPos b) {
        var zone = new MagnetZones.Zone(minecraft.player.getUUID(), minecraft.level.dimension(), a, b, everyone);
        PacketDistributor.sendToServer(new MagnetNetwork.EditZone(held, false, zone));
    }

    // ---- filter lists ----

    private List<String> entries() {
        return switch (tab) {
            case PICKUP -> settings.pickup().entries();
            case AE2 -> settings.ae().entries();
            case VOID -> settings.voids().stream().map(MagnetSettings.VoidRule::match).toList();
            default -> List.of();
        };
    }

    /** Replaces entry {@code index} (-1 appends); a null value removes it. */
    private void edit(int index, String value) {
        if (tab == Tab.VOID) {
            List<MagnetSettings.VoidRule> rules = new ArrayList<>(settings.voids());
            if (index < 0)
                rules.add(new MagnetSettings.VoidRule(value, 0));
            else if (value == null)
                rules.remove(index);
            else
                rules.set(index, new MagnetSettings.VoidRule(value, rules.get(index).keep()));
            change(settings.withVoids(rules));
            return;
        }

        MagnetSettings.Filter filter = tab == Tab.AE2 ? settings.ae() : settings.pickup();
        List<String> list = new ArrayList<>(filter.entries());
        if (index < 0)
            list.add(value);
        else if (value == null)
            list.remove(index);
        else
            list.set(index, value);
        var next = new MagnetSettings.Filter(filter.whitelist(), List.copyOf(list));
        change(tab == Tab.AE2 ? settings.withAe(next) : settings.withPickup(next));
    }

    private void add(String entry) {
        if (entries().size() < MagnetSettings.MAX_ENTRIES && !entries().contains(entry))
            edit(-1, entry);
    }

    private static ItemStack icon(String entry) {
        if (entry.startsWith("@") || entry.startsWith("#")) {
            var matching = BuiltInRegistries.ITEM.stream().map(ItemStack::new)
                    .filter(s -> !s.isEmpty() && MagnetSettings.matches(entry, s)).limit(32).toList();
            return matching.isEmpty() ? ItemStack.EMPTY : matching.get((int) (System.currentTimeMillis() / 1000 % matching.size()));
        }

        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(entry)));
    }

    /** item -> each of its tags -> its mod -> item again. */
    private static String cycle(String entry) {
        ItemStack sample = icon(entry);
        if (sample.isEmpty())
            return entry;

        List<String> forms = new ArrayList<>();
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(sample.getItem());
        forms.add(id.toString());
        sample.getTags().map(t -> "#" + t.location()).sorted().forEach(forms::add);
        forms.add("@" + id.getNamespace());
        return forms.get((forms.indexOf(entry) + 1) % forms.size());
    }

    private int entryX() {
        return left + 10;
    }

    private int entryY() {
        return top + 48 + 32;
    }

    private int invX() {
        return left + (W - 162) / 2;
    }

    private int invY() {
        return top + 48 + 112;
    }

    private int entryAt(double mouseX, double mouseY) {
        int col = Mth.floor((mouseX - entryX()) / 18), row = Mth.floor((mouseY - entryY()) / 18);
        return col >= 0 && col < COLS && row >= 0 && row < ENTRY_ROWS ? row * COLS + col : -1;
    }

    /** Inventory index under the mouse: main rows first, hotbar last, as the inventory screen lays them out. */
    private int invSlotAt(double mouseX, double mouseY) {
        int col = Mth.floor((mouseX - invX()) / 18), row = Mth.floor((mouseY - invY()) / 18);
        if (col < 0 || col >= 9 || row < 0 || row >= 4)
            return -1;
        return row == 3 ? col : 9 + row * 9 + col;
    }

    private boolean listTab() {
        return tab == Tab.PICKUP || tab == Tab.AE2 || tab == Tab.VOID;
    }

    // ---- drawing ----

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0x68000000);
        theme.drawPanel(g, left, top, W, H);
        g.drawString(font, title, left + 10, top + 9, theme.text, false);

        if (listTab()) {
            for (int i = 0; i < COLS * ENTRY_ROWS; i++)
                KitSprites.drawSlot(g, theme, entryX() + i % COLS * 18, entryY() + i / COLS * 18);
            for (int i = 0; i < 36; i++)
                KitSprites.drawSlot(g, theme, invX() + i % 9 * 18, invY() + i / 9 * 18);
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
            Component status = tab == Tab.AE2 ? Component.translatable("foxstweaks.magnet.ae.status" + ae)
                    : Component.translatable(tab == Tab.VOID ? "foxstweaks.magnet.keep_help" : "foxstweaks.magnet.list_help");
            g.drawString(font, status, left + 10, y + 22, theme.muted, false);
            renderList(g, mouseX, mouseY);
        }
    }

    private void renderList(GuiGraphics g, int mouseX, int mouseY) {
        List<String> entries = entries();

        for (int i = 0; i < entries.size() && i < COLS * ENTRY_ROWS; i++) {
            int x = entryX() + i % COLS * 18 + 1, y = entryY() + i / COLS * 18 + 1;
            String entry = entries.get(i);
            ItemStack icon = icon(entry);
            g.renderItem(icon, x, y);

            String mark = entry.startsWith("#") ? "#" : entry.startsWith("@") ? "@" : "";
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            g.drawString(font, mark, x, y, 0xFFFFD54A, true);
            if (tab == Tab.VOID) {
                int keep = settings.voids().get(i).keep();
                g.pose().translate(x + 16, y + 11, 0);
                g.pose().scale(0.67F, 0.67F, 1.0F);
                String text = Integer.toString(keep);
                g.drawString(font, text, -font.width(text), 0, keep == 0 ? 0xFFFF7070 : 0xFFFFFFFF, true);
            }
            g.pose().popPose();
        }

        var inventory = minecraft.player.getInventory();
        for (int i = 0; i < 36; i++) {
            int row = i < 9 ? 3 : (i - 9) / 9;
            ItemStack stack = inventory.getItem(i);
            g.renderItem(stack, invX() + i % 9 * 18 + 1, invY() + row * 18 + 1);
            g.renderItemDecorations(font, stack, invX() + i % 9 * 18 + 1, invY() + row * 18 + 1);
        }

        int hovered = entryAt(mouseX, mouseY);
        int slot = invSlotAt(mouseX, mouseY);

        if (hovered >= 0 && hovered < entries.size()) {
            List<Component> lines = new ArrayList<>();
            String entry = entries.get(hovered);
            lines.add(entry.startsWith("#") || entry.startsWith("@") ? Component.literal(entry) : icon(entry).getHoverName());
            if (tab == Tab.VOID) {
                int keep = settings.voids().get(hovered).keep();
                lines.add(keep == 0 ? Component.translatable("foxstweaks.magnet.keep_all")
                        : Component.translatable("foxstweaks.magnet.keep", keep));
            }
            lines.add(Component.translatable("foxstweaks.magnet.entry_help").withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
            g.renderComponentTooltip(font, lines, mouseX, mouseY);
        } else if (slot >= 0 && !inventory.getItem(slot).isEmpty()) {
            g.renderTooltip(font, inventory.getItem(slot), mouseX, mouseY);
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
            int index = entryAt(mouseX, mouseY);
            if (index >= 0 && index < entries().size()) {
                edit(index, button == 1 ? cycle(entries().get(index)) : null);
                return true;
            }

            int slot = invSlotAt(mouseX, mouseY);
            if (slot >= 0 && !minecraft.player.getInventory().getItem(slot).isEmpty()) {
                add(BuiltInRegistries.ITEM.getKey(minecraft.player.getInventory().getItem(slot).getItem()).toString());
                return true;
            }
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
        if (tab == Tab.VOID) {
            int index = entryAt(mouseX, mouseY);
            if (index >= 0 && index < settings.voids().size()) {
                List<MagnetSettings.VoidRule> rules = new ArrayList<>(settings.voids());
                MagnetSettings.VoidRule rule = rules.get(index);
                ItemStack icon = icon(rule.match());
                int step = Screen.hasShiftDown() || icon.isEmpty() ? 1 : icon.getMaxStackSize();
                int keep = Math.clamp(rule.keep() + (int) Math.signum(scrollY) * step, 0, MagnetSettings.MAX_KEEP);
                rules.set(index, new MagnetSettings.VoidRule(rule.match(), keep));
                change(settings.withVoids(rules));
                return true;
            }
        } else if (tab == Tab.ZONES) {
            zoneScroll -= (int) Math.signum(scrollY);
            return true;
        }

        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (getFocused() == typed && typed != null && (keyCode == 257 || keyCode == 335)) {
            addTyped();
            return true;
        }

        if (keyCode != 256 && getFocused() != typed && (FoxsTweaksKeys.MAGNET.matches(keyCode, scanCode)
                || minecraft.options.keyInventory.matches(keyCode, scanCode))) {
            onClose();
            return true;
        }

        return super.keyPressed(keyCode, scanCode, modifiers);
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
        int row = slot < 9 ? 3 : (slot - 9) / 9;
        mouseClicked(invX() + slot % 9 * 18 + 9, invY() + row * 18 + 9, 0);
    }
}
