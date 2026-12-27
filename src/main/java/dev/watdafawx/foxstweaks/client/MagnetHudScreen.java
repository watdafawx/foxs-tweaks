package dev.watdafawx.foxstweaks.client;

import java.util.Locale;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.ClientConfig.MagnetHudAnimation;
import dev.watdafawx.foxstweaks.ClientConfig.MagnetHudSpot;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitSlider;
import io.github.watdafawx.foxui.KitToggleButton;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** Puts the magnet's HUD icon where the player wants it: drag it, nudge it, or pick a preset. */
public class MagnetHudScreen extends Screen {
    private static final int W = 236, H = 170;

    private final Screen back;
    private final GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    private MagnetHudSpot spot = ClientConfig.MAGNET_HUD_SPOT.get();
    private int offsetX = ClientConfig.MAGNET_HUD_X.get(), offsetY = ClientConfig.MAGNET_HUD_Y.get();
    private int preview = MagnetNetwork.HUD_ON;
    private boolean dragging;
    private double grabX, grabY;
    private int left, top;
    private final KitButton[] spotButtons = new KitButton[MagnetHudSpot.values().length];

    public MagnetHudScreen(Screen back) {
        super(Component.translatable("foxstweaks.magnet.hud.title"));
        this.back = back;
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = Math.max(2, (height - H) / 2 - 20);

        MagnetHudSpot[] spots = MagnetHudSpot.values();
        for (MagnetHudSpot s : spots) {
            int i = s.ordinal();
            spotButtons[i] = addRenderableWidget(new KitButton(() -> theme, left + 8 + i % 3 * 74, top + 30 + i / 3 * 18, 72, 16,
                    text("spot." + s.name().toLowerCase(Locale.ROOT)), b -> place(s, 0, 0)));
        }

        // The last preset row has one button; the preview switch shares it.
        Tips.tip(addRenderableWidget(new KitButton(() -> theme, left + 82, top + 84, 146, 16,
                text("preview", text("state" + preview)), b -> {
                    preview = preview % MagnetNetwork.HUD_SNEAK + 1;
                    rebuildWidgets();
                })), "foxstweaks.magnet.hud.preview");

        Tips.tip(addRenderableWidget(new KitButton(() -> theme, left + 8, top + 104, 146, 16,
                text("animation." + ClientConfig.MAGNET_HUD_ANIMATION.get().name().toLowerCase(Locale.ROOT)), b -> {
                    MagnetHudAnimation[] all = MagnetHudAnimation.values();
                    ClientConfig.MAGNET_HUD_ANIMATION.set(all[(ClientConfig.MAGNET_HUD_ANIMATION.get().ordinal() + 1) % all.length]);
                    rebuildWidgets();
                })), "foxstweaks.magnet.hud.animation");
        Tips.tip(addRenderableWidget(new KitToggleButton(() -> theme, left + 156, top + 104, 72, 16, text("shown"),
                () -> ClientConfig.MAGNET_HUD.get(), b -> ClientConfig.MAGNET_HUD.set(!ClientConfig.MAGNET_HUD.get()))), "foxstweaks.magnet.hud.shown");
        Tips.tip(addRenderableWidget(new KitToggleButton(() -> theme, left + 8, top + 123, 220, 16, text("background"),
                () -> ClientConfig.MAGNET_HUD_BACKGROUND.get(),
                b -> ClientConfig.MAGNET_HUD_BACKGROUND.set(!ClientConfig.MAGNET_HUD_BACKGROUND.get()))), "foxstweaks.magnet.hud.background");
        Tips.tip(addRenderableWidget(new KitSlider(() -> theme, left + 8, top + 144, 98, 18, text("size").getString(), 50, 300,
                ClientConfig.MAGNET_HUD_SCALE.get(), "", 0xFF56B4E9, v -> ClientConfig.MAGNET_HUD_SCALE.set(v))), "foxstweaks.magnet.hud.size");
        Tips.tip(addRenderableWidget(new KitButton(() -> theme, left + 108, top + 145, 58, 16, text("reset"), b -> {
            ClientConfig.MAGNET_HUD_SCALE.set(100);
            place(MagnetHudSpot.LEFT_OF_HOTBAR, 0, 0);
            rebuildWidgets();
        })), "foxstweaks.magnet.hud.reset");
        Tips.tip(addRenderableWidget(new KitButton(() -> theme, left + 170, top + 145, 58, 16, text("done"), b -> onClose())), "foxstweaks.magnet.hud.done");
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("foxstweaks.magnet.hud." + key, args);
    }

    private int size() {
        return Math.round(MagnetHud.SIZE * MagnetHud.scale());
    }

    private int iconX() {
        return Mth.clamp(MagnetHud.baseX(spot, width, size()) + offsetX, 0, width - size());
    }

    private int iconY() {
        return Mth.clamp(MagnetHud.baseY(spot, height, size()) + offsetY, 0, height - size());
    }

    private void place(MagnetHudSpot next, int x, int y) {
        spot = next;
        offsetX = x;
        offsetY = y;
    }

    /** Hangs a dragged position from the nearest preset, so it stays put across window and GUI scale changes. */
    private void dragTo(int x, int y) {
        x = Mth.clamp(x, 0, width - size());
        y = Mth.clamp(y, 0, height - size());
        MagnetHudSpot best = spot;
        double closest = Double.MAX_VALUE;

        for (MagnetHudSpot s : MagnetHudSpot.values()) {
            double dx = x - MagnetHud.baseX(s, width, size()), dy = y - MagnetHud.baseY(s, height, size());
            if (dx * dx + dy * dy < closest) {
                closest = dx * dx + dy * dy;
                best = s;
            }
        }

        place(best, x - MagnetHud.baseX(best, width, size()), y - MagnetHud.baseY(best, height, size()));
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // The icon stands on a preset only until it is dragged or nudged off it.
        for (MagnetHudSpot s : MagnetHudSpot.values())
            spotButtons[s.ordinal()].setSelected(s == spot && offsetX == 0 && offsetY == 0);

        // No dimming: the icon has to be judged against the world.
        theme.drawPanel(g, left, top, W, H);
        g.drawString(font, title, left + 8, top + 8, theme.text, false);
        g.drawString(font, text("help"), left + 8, top + 19, theme.muted, false);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int x = iconX(), y = iconY(), size = size();
        g.renderOutline(x - 1, y - 1, size + 2, size + 2, 0xFFFFFFFF);
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        MagnetHud.draw(g, x, y, MagnetHud.scale(), preview);
        g.pose().popPose();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int x = iconX(), y = iconY();

        // The icon first: it may have been dragged over the panel.
        if (button == 0 && mouseX >= x && mouseX < x + size() && mouseY >= y && mouseY < y + size()) {
            dragging = true;
            grabX = mouseX - x;
            grabY = mouseY - y;
            return true;
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (!dragging)
            return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);

        dragTo((int) Math.round(mouseX - grabX), (int) Math.round(mouseY - grabY));
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        dragging = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // GLFW right, left, down, up.
        if (keyCode >= 262 && keyCode <= 265) {
            int step = hasShiftDown() ? 10 : 1;
            dragTo(iconX() + (keyCode == 262 ? step : keyCode == 263 ? -step : 0),
                    iconY() + (keyCode == 264 ? step : keyCode == 265 ? -step : 0));
            return true;
        }

        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        ClientConfig.MAGNET_HUD_SPOT.set(spot);
        ClientConfig.MAGNET_HUD_X.set(offsetX);
        ClientConfig.MAGNET_HUD_Y.set(offsetY);
        ClientConfig.SPEC.save();
        minecraft.setScreen(back);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
