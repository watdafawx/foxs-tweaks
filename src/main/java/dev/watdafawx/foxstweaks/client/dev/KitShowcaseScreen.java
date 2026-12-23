package dev.watdafawx.foxstweaks.client.dev;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitCheckbox;
import io.github.watdafawx.foxui.KitIconButton;
import io.github.watdafawx.foxui.KitPopover;
import io.github.watdafawx.foxui.KitRail;
import io.github.watdafawx.foxui.KitRailButton;
import io.github.watdafawx.foxui.KitScrollbar;
import io.github.watdafawx.foxui.KitSlider;
import io.github.watdafawx.foxui.KitSprites;
import io.github.watdafawx.foxui.KitSwitch;
import io.github.watdafawx.foxui.KitToggleButton;
import io.github.watdafawx.foxui.KitTrackSlider;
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

    private GuiKitTheme theme = FoxKit.PREFS.loadTheme();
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
    public int railSelected = 2;
    public int railClicks;
    public final KitRailButton[] railButtons = new KitRailButton[7];
    private static final net.minecraft.world.item.Item[] RAIL_ITEMS = {Items.COMPASS, Items.SPYGLASS, Items.CRAFTING_TABLE,
            Items.NAME_TAG, Items.CHEST, Items.EMERALD, Items.BARRIER};
    private static final String[] RAIL_NAMES = {"Search", "Inspect", "Recipes", "Tags", "Loot", "Trades", "Broken"};
    private final java.util.List<KitRailButton> railAll = new java.util.ArrayList<>();
    /** Dev checks only: where the cursor is taken to be, so a shot can show a hovered plate (-1 = the real cursor). */
    public static int devMouseX = -1;
    public static int devMouseY = -1;
    private KitRail vRail;
    private KitRail wRail;
    private KitRail hRail;

    public KitShowcaseScreen() {
        super(Component.literal("GUI kit showcase"));
        devMouseX = -1;
        devMouseY = -1;
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        super.render(gg, devMouseX >= 0 ? devMouseX : mouseX, devMouseX >= 0 ? devMouseY : mouseY, partialTick);
    }

    @Override
    protected void init() {
        theme = FoxKit.PREFS.loadTheme();
        com.mojang.logging.LogUtils.getLogger().info("KitShowcase skin={} dark={} mode={}", theme.skin, theme.dark, theme.mode);
        px = (width - PW) / 2;
        py = (height - PH) / 2;
        int x = px + 10;
        int y = py + 22;

        menuPop = new KitPopover(() -> theme, 96, 0).title(Component.literal("Actions")).attach(FoxKit.POPOVERS, this);
        menuPop.addMenuItem(Component.literal("Rename"), () -> menuPicks++);
        menuPop.addMenuItem(Component.literal("Duplicate"), () -> menuPicks++);
        menuPop.addMenuItem(Component.literal("Delete"), () -> menuPicks++);
        optionsPop = new KitPopover(() -> theme, 150, 0).title(Component.literal("Display")).attach(FoxKit.POPOVERS, this);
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

        menuTrigger = addRenderableWidget(new KitButton(() -> theme, x + 300, y + 54, 50, 20, Component.literal("Menu"),
                b -> menuPop.toggle(b, KitPopover.Side.BELOW, width, height)));
        optionsTrigger = addRenderableWidget(new KitButton(() -> theme, x + 300, y + 78, 54, 20, Component.literal("Options"),
                b -> optionsPop.toggle(b, KitPopover.Side.BELOW, width, height)));

        KitSprites.Icon[] icons = KitSprites.Icon.values();
        // Fox UI keeps adding icons, so the row shrinks its step to fit the screen (never under the 15 px icon-button minimum).
        int step = Math.max(17, Math.min(22, (width - 4 - x) / icons.length));
        int ix = x;
        for (KitSprites.Icon icon : icons) {
            addRenderableWidget(new KitIconButton(() -> theme, ix, y + 26, step - 2, icon, Component.literal(icon.name()), b -> iconClicks++));
            ix += step;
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

        // Rails: icon-only against the LEFT edge of the panel, a wide labelled one on the RIGHT, a horizontal one inside the panel.
        // Every plate is a button on its own: zebra tones, hover lift, the picked one lit with a bar on the content side.
        railAll.clear();
        vRail = new KitRail(() -> theme, KitRail.Orientation.VERTICAL, px - 26, py + 22, 24, KitRail.Edge.RIGHT);
        for (int i = 0; i < RAIL_ITEMS.length; i++) {
            railButtons[i] = railPlate(vRail, i, 20, false);
            if (i == 0)
                vRail.gap(4);
        }
        wRail = new KitRail(() -> theme, KitRail.Orientation.VERTICAL, px + PW + 4, py + 80, 84, KitRail.Edge.LEFT);
        for (int i = 0; i < 5; i++)
            railPlate(wRail, i, 20, true);
        hRail = new KitRail(() -> theme, KitRail.Orientation.HORIZONTAL, px + 210, py + PH - 38, 28, KitRail.Edge.BOTTOM);
        for (int i = 0; i < RAIL_ITEMS.length; i++)
            railPlate(hRail, i, 22, false);
    }

    private KitRailButton railPlate(KitRail rail, int i, int along, boolean label) {
        KitRailButton b = rail.add(KitRailButton.item(() -> theme, 0, 0, 0, 0, new ItemStack(RAIL_ITEMS[i]), Component.literal(RAIL_NAMES[i]),
                Component.literal(RAIL_NAMES[i]), x0 -> pickRail(i)).setSelected(i == railSelected).setShowLabel(label), along);
        b.active = i != RAIL_ITEMS.length - 1; // the last one is the disabled sample
        railAll.add(b);
        return addRenderableWidget(b);
    }

    private void pickRail(int index) {
        railSelected = index;
        railClicks++;
        for (int i = 0; i < railAll.size(); i++)
            railAll.get(i).setSelected(RAIL_NAMES[index].equals(railAll.get(i).getMessage().getString()));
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

        // Rails (the plates draw themselves as widgets).
        vRail.render(gg);
        wRail.render(gg);
        hRail.render(gg);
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
