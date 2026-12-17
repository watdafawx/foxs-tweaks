package dev.watdafawx.foxstweaks.client.dev;

import dev.watdafawx.foxstweaks.client.kit.GuiKitTheme;
import dev.watdafawx.foxstweaks.client.kit.KitButton;
import dev.watdafawx.foxstweaks.client.kit.KitCheckbox;
import dev.watdafawx.foxstweaks.client.kit.KitIconButton;
import dev.watdafawx.foxstweaks.client.kit.KitPopover;
import dev.watdafawx.foxstweaks.client.kit.KitScrollbar;
import dev.watdafawx.foxstweaks.client.kit.KitSlider;
import dev.watdafawx.foxstweaks.client.kit.KitSprites;
import dev.watdafawx.foxstweaks.client.kit.KitSwitch;
import dev.watdafawx.foxstweaks.client.kit.KitToggleButton;
import dev.watdafawx.foxstweaks.client.kit.KitTrackSlider;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Every GUI kit component on one screen, in the active theme. Dev only: {@link GuiKitPreviewCheck} opens it in light and
 * dark and drives each widget. Also the quickest way to see what a theme change does to the whole library.
 */
public final class KitShowcaseScreen extends Screen {
    private static final int PW = 420;
    private static final int PH = 250;
    private static final int ROWS = 6;
    private static final int ROW_H = 12;
    private static final int ITEMS = 24;

    private GuiKitTheme theme = GuiKitTheme.load();
    private int px;
    private int py;

    public KitSwitch switchOn;
    public KitSwitch switchOff;
    public KitSwitch switchDisabled;
    public KitCheckbox boxOn;
    public KitCheckbox boxOff;
    public KitCheckbox boxDisabled;
    public KitTrackSlider trackSlider;
    public KitSlider barSlider;
    public KitScrollbar bigBar;
    public KitScrollbar smallBar;
    public int listScroll;
    public KitPopover menuPop;
    public KitPopover optionsPop;
    public KitButton menuTrigger;
    public KitButton optionsTrigger;
    public int iconClicks;
    public int menuPicks;
    public boolean toggled;

    public KitShowcaseScreen() {
        super(Component.literal("GUI kit showcase"));
    }

    @Override
    protected void init() {
        theme = GuiKitTheme.load();
        com.mojang.logging.LogUtils.getLogger().info("KitShowcase skin={} dark={} mode={}", theme.skin, theme.dark, theme.mode);
        px = (width - PW) / 2;
        py = (height - PH) / 2;
        int x = px + 10;
        int y = py + 22;

        // Popovers first, as input-only children, so they win every hit test while open (see KitPopover).
        menuPop = addWidget(new KitPopover(() -> theme, 96, 0).title(Component.literal("Actions")));
        menuPop.addMenuItem(Component.literal("Rename"), () -> menuPicks++);
        menuPop.addMenuItem(Component.literal("Duplicate"), () -> menuPicks++);
        menuPop.addMenuItem(Component.literal("Delete"), () -> menuPicks++);
        optionsPop = addWidget(new KitPopover(() -> theme, 150, 0).title(Component.literal("Display")));
        optionsPop.add(new KitSwitch(() -> theme, 0, 0, Component.literal("Labels"), true, v -> {
        }), 0, 0);
        optionsPop.add(new KitCheckbox(() -> theme, 0, 18, Component.literal("Compact"), false, v -> {
        }), 0, 18);
        optionsPop.add(new KitTrackSlider(() -> theme, 0, 38, 150, 14, Component.literal("Zoom"), 40, 0, 100, 60, " %", v -> {
        }), 0, 38);

        addRenderableWidget(new KitButton(() -> theme, x, y, 70, 20, Component.literal("Button"), b -> {
        }));
        addRenderableWidget(new KitToggleButton(() -> theme, x + 76, y, 110, 20, Component.literal("Toggle"), () -> toggled,
                b -> toggled = !toggled));
        addRenderableWidget(new KitButton(() -> theme, x + 192, y, 70, 20, Component.literal("Selected"), b -> {
        }).setSelected(true));
        KitButton off = addRenderableWidget(new KitButton(() -> theme, x + 268, y, 70, 20, Component.literal("Disabled"), b -> {
        }));
        off.active = false;

        menuTrigger = addRenderableWidget(new KitButton(() -> theme, x + 296, y + 26, 50, 20, Component.literal("Menu"),
                b -> menuPop.toggle(b, KitPopover.Side.BELOW, width, height)));
        optionsTrigger = addRenderableWidget(new KitButton(() -> theme, x + 350, y + 26, 54, 20, Component.literal("Options"),
                b -> optionsPop.toggle(b, KitPopover.Side.BELOW, width, height)));

        KitSprites.Icon[] icons = KitSprites.Icon.values();
        int ix = x;
        for (KitSprites.Icon icon : icons) {
            addRenderableWidget(new KitIconButton(() -> theme, ix, y + 26, 20, icon, Component.literal(icon.name()), b -> iconClicks++));
            ix += 22;
        }

        int sy = y + 54;
        switchOn = addRenderableWidget(new KitSwitch(() -> theme, x, sy, Component.literal("Switch on"), true, v -> {
        }));
        switchOff = addRenderableWidget(new KitSwitch(() -> theme, x + 90, sy, Component.literal("Switch off"), false, v -> {
        }));
        switchDisabled = addRenderableWidget(new KitSwitch(() -> theme, x + 180, sy, Component.literal("Disabled"), true, v -> {
        }));
        switchDisabled.active = false;

        int cy = sy + 18;
        boxOn = addRenderableWidget(new KitCheckbox(() -> theme, x, cy, Component.literal("Checked"), true, v -> {
        }));
        boxOff = addRenderableWidget(new KitCheckbox(() -> theme, x + 90, cy, Component.literal("Unchecked"), false, v -> {
        }));
        boxDisabled = addRenderableWidget(new KitCheckbox(() -> theme, x + 180, cy, Component.literal("Disabled"), true, v -> {
        }));
        boxDisabled.active = false;

        trackSlider = addRenderableWidget(new KitTrackSlider(() -> theme, x, cy + 22, 260, 14, Component.literal("Range"), 40,
                0, 100, 40, " %", v -> {
                }));
        barSlider = addRenderableWidget(new KitSlider(() -> theme, x, cy + 42, 260, 16, "Progress bar", 0, 64, 20, " m",
                0xFF4ADE80, v -> {
                }));

        // Scroll list with both scrollbar widths.
        int ly = cy + 68;
        bigBar = addRenderableWidget(new KitScrollbar(() -> theme, x + 150, ly, ROWS * ROW_H + 8, false, v -> {
            listScroll = v;
            smallBar.setValue(v);
        }));
        smallBar = addRenderableWidget(new KitScrollbar(() -> theme, x + 168, ly, ROWS * ROW_H + 8, true, v -> {
            listScroll = v;
            bigBar.setValue(v);
        }));
        bigBar.setRange(0, ITEMS - ROWS, 1);
        smallBar.setRange(0, ITEMS - ROWS, 1);

        // Icon rail against the LEFT edge of the panel (the sprite is open on its right side).
        int rx = px - 26;
        int ry = py + 22 + 26 + 60;
        KitSprites.Icon[] rail = {KitSprites.Icon.COG, KitSprites.Icon.LOCKED, KitSprites.Icon.HELP};
        for (int i = 0; i < rail.length; i++)
            addRenderableWidget(new KitIconButton(() -> theme, rx + 3, ry + 4 + i * 22, 20, rail[i], Component.literal(rail[i].name()), b -> {
            }));
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        boolean pop = menuPop.isOpen() || optionsPop.isOpen();
        // Keep the widgets underneath from lighting up while a popover is open.
        super.render(gg, pop ? -1000 : mouseX, pop ? -1000 : mouseY, partialTick);
        menuPop.render(gg, mouseX, mouseY, partialTick);
        optionsPop.render(gg, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (menuPop.keyPressed(keyCode, scanCode, modifiers) || optionsPop.keyPressed(keyCode, scanCode, modifiers))
            return true;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void renderBackground(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(gg, mouseX, mouseY, partialTick);
        theme.drawPanel(gg, px, py, PW, PH);
        gg.drawString(font, title, px + 10, py + 8, theme.text, false);

        int x = px + 10;
        int ly = py + 22 + 54 + 18 + 68;
        // Scroll list well.
        theme.drawInsetFrame(gg, x, ly, 144, ROWS * ROW_H + 8, theme.wellBg);
        for (int i = 0; i < ROWS; i++) {
            int idx = listScroll + i;
            int ry = ly + 4 + i * ROW_H;
            gg.fill(x + 2, ry, x + 142, ry + ROW_H - 1, i == 1 ? theme.rowSelBg : theme.rowBg);
            gg.drawString(font, "Entry " + (idx + 1), x + 6, ry + 2, theme.rowText, false);
        }

        // Slot grid.
        int sx = x + 200;
        gg.drawString(font, "Slots", sx, ly - 10, theme.muted, false);
        for (int i = 0; i < 8; i++) {
            int cx = sx + (i % 4) * 18;
            int cy = ly + (i / 4) * 18;
            KitSprites.drawSlot(gg, theme, cx, cy);
            if (i < 5)
                gg.renderItem(new ItemStack(i % 2 == 0 ? Items.DIAMOND : Items.IRON_INGOT), cx + 1, cy + 1);
        }

        // Rail.
        int rx = px - 26;
        int ry = py + 22 + 26 + 60;
        KitSprites.drawButtonRail(gg, theme, rx, ry, 26, 76);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (super.mouseScrolled(mouseX, mouseY, scrollX, scrollY))
            return true;
        if (bigBar.scroll(scrollY)) {
            smallBar.setValue(bigBar.value());
            return true;
        }
        return false;
    }
}
