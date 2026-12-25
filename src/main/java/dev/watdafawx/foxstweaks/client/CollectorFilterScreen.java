package dev.watdafawx.foxstweaks.client;

import java.util.List;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.magnet.ItemCollectorBlockEntity;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import dev.watdafawx.foxstweaks.magnet.MagnetSettings;
import dev.watdafawx.foxstweaks.magnet.Rule;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import io.github.watdafawx.foxui.KitToggleButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** What an Item Collector takes and what it destroys. Every change is sent at once. */
public class CollectorFilterScreen extends Screen implements KitScaled {
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen(FoxKit.PREFS, "collector", 360, 250);
    private static final int W = 344, H = 244;

    private final MagnetNetwork.MagnetBlockerState back;
    private final FilterPanel panel = new FilterPanel(this, this::theme, this::rebuildWidgets);
    private GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    private MagnetSettings.Filter collect = new MagnetSettings.Filter(false, List.of());
    private List<Rule> voids = List.of();
    private boolean destroying;
    private boolean protect = true;
    private int left, top;

    CollectorFilterScreen(MagnetNetwork.MagnetBlockerState back) {
        super(Component.translatable("block.foxstweaks.item_collector"));
        this.back = back;

        if (Minecraft.getInstance().level.getBlockEntity(back.blocker().at().pos()) instanceof ItemCollectorBlockEntity collector) {
            collect = collector.filter();
            voids = collector.voids();
            protect = collector.protect();
        }
    }

    private GuiKitTheme theme() {
        return theme;
    }

    private void save() {
        PacketDistributor.sendToServer(new MagnetNetwork.CollectorFilters(back.blocker().at().pos(), collect, voids, protect));
    }

    private void tab(int x, String key, boolean own) {
        addRenderableWidget(new KitButton(this::theme, x, top + 24, 80, 18, Component.translatable("foxstweaks.item_collector." + key),
                b -> {
                    destroying = own;
                    panel.close();
                    rebuildWidgets();
                })).setSelected(destroying == own);
    }

    @Override
    protected void init() {
        theme = FoxKit.PREFS.loadTheme();
        left = (width - W) / 2;
        top = (height - H) / 2;

        tab(left + 10, "collect", false);
        tab(left + 92, "void", true);
        addRenderableWidget(new KitButton(this::theme, left + W - 64, top + 5, 54, 18,
                Component.translatable("foxstweaks.item_collector.back"), b -> onClose()));

        if (destroying) {
            addRenderableWidget(new KitToggleButton(this::theme, left + 174, top + 24, 160, 18,
                    Component.translatable("foxstweaks.magnet.protect"), () -> protect, b -> {
                        protect = !protect;
                        save();
                    }));
            panel.init(left + 10, top + 80, () -> voids, r -> {
                voids = r;
                save();
            }, "amount.keep");
            return;
        }

        addRenderableWidget(new KitButton(this::theme, left + 10, top + 48, 160, 18,
                Component.translatable("foxstweaks.item_collector.collect." + (collect.whitelist() ? "white" : "black")), b -> {
                    collect = new MagnetSettings.Filter(!collect.whitelist(), collect.rules());
                    save();
                    rebuildWidgets();
                }));
        panel.init(left + 10, top + 80, () -> collect.rules(), r -> {
            collect = new MagnetSettings.Filter(collect.whitelist(), r);
            save();
        }, collect.whitelist() ? "amount.limit" : null);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0x68000000);
        theme.drawPanel(g, left, top, W, H);
        g.drawString(font, title, left + 10, top + 9, theme.text, false);

        if (destroying)
            g.drawString(font, Component.translatable("foxstweaks.item_collector.void.help"), left + 10, top + 53, theme.muted, false);

        g.drawString(font, Component.translatable("foxstweaks.magnet.list_help"), left + 10, top + 70, theme.muted, false);
        panel.drawSlots(g);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        panel.render(g, font, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        return super.mouseClicked(mouseX, mouseY, button) || panel.clicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        return panel.scrolled(mouseX, mouseY, scrollY) || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (panel.keyPressed(keyCode))
            return true;

        if (keyCode != 256 && !(getFocused() instanceof KitEditBox) && minecraft.options.keyInventory.matches(keyCode, scanCode)) {
            onClose();
            return true;
        }

        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /** Back to the area screen. */
    @Override
    public void onClose() {
        minecraft.setScreen(new MagnetBlockerScreen(back));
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
    public void devDestroyTab() {
        destroying = true;
        panel.close();
        rebuildWidgets();
    }

    /** For client/dev/MagnetCheck. */
    public void devClickInventory(int slot) {
        panel.clickInventory(slot);
    }
}
