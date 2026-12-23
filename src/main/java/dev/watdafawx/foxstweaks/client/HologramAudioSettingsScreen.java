package dev.watdafawx.foxstweaks.client;

import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.client.audio.AudioHub;
import dev.watdafawx.foxstweaks.client.audio.AudioPrefs;
import dev.watdafawx.foxstweaks.client.audio.SystemAudio;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitIconButton;
import dev.watdafawx.foxstweaks.hologram.HologramAudioMod;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * This player's own audio settings for music-reactive holograms: whether this PC's sound may be listened to (off
 * until switched on), which device, and where a jukebox's distance is measured from. Opened from the ♪ panel and
 * with {@code /foxstweaks audio}. The settings live in {@code config/foxstweaks-audio.json} on this PC only.
 *
 * <p>Never the vanilla blur, like every hologram screen: it can be opened over the editor.
 */
public final class HologramAudioSettingsScreen extends Screen implements KitScaled {
    @Override
    public KitScaleBinding scaleBinding() {
        return HologramEditorScale.editorBinding();
    }


    private static final String PRIVACY = "System audio lets holograms react to what this PC plays (Spotify, a browser, "
            + "anything through your speakers) or to a microphone. It is off until you switch it on, it applies to "
            + "you only, and nothing is recorded, stored or sent anywhere: the sound is turned into five levels "
            + "(level, bass, mid, high, beat) on this PC and thrown away. Capture runs only while a hologram that "
            + "listens to it is in view, or this screen is open.";

    private record Hit(int x, int y, int w, int h, String label, Runnable click) {
        boolean contains(double mx, double my) {
            return mx >= this.x && mx < this.x + this.w && my >= this.y && my < this.y + this.h;
        }
    }

    @Nullable
    private final Screen returnTo;
    private GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    @Nullable
    private KitIconButton themeBtn;
    private KitDisplayMenu display;
    private final List<Hit> hits = new ArrayList<>();
    private final float[] meter = new float[5];
    private int deviceScroll;

    public HologramAudioSettingsScreen(@Nullable Screen returnTo) {
        super(Component.literal("Hologram audio"));
        this.returnTo = returnTo;
    }

    @Override
    protected void init() {
        this.font = HologramUiFont.font(this.minecraft.font);
        this.theme = FoxKit.PREFS.loadTheme();
        this.display = new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, () -> this.theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode); this.theme = FoxKit.PREFS.loadTheme();
        }, HologramEditorScale.editorBinding());
        this.themeBtn = addRenderableWidget(this.display.trigger(0, 0, 14));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // Drawn by render() itself: Screen#render would otherwise paint it again over the panel.
    }

    @Override
    public void tick() {
        if (this.returnTo instanceof HologramAudioScreen
                || this.returnTo instanceof HologramCreatorScreen)
            this.returnTo.tick(); // keeps the editor's live preview flowing
    }

    @Override
    public void onClose() {
        if (this.minecraft != null)
            this.minecraft.setScreen(this.returnTo);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        g.fill(0, 0, this.width, this.height, 0x60000000);
        this.hits.clear();
        GuiKitTheme t = this.theme;
        int w = Math.min(320, this.width - 20);
        int x0 = (this.width - w) / 2;
        int x = x0 + 8;
        int iw = w - 16;
        boolean on = AudioPrefs.systemEnabled();
        var privacy = this.font.split(Component.literal(PRIVACY), iw);
        // Height from the content (the device list only shows while system audio is on), so nothing spills.
        int deviceRows = on ? Math.min(5, Math.max(1, SystemAudio.devices().size())) : 0;
        int h = 7 + 16 + privacy.size() * 9 + 5 + 19 + (on ? 16 + deviceRows * 14 + 4 : 0) + 11 + 23 + 15 + 26;
        int y0 = Math.max(6, (this.height - h) / 2);
        int y1 = Math.min(this.height - 6, y0 + h);
        t.drawPanel(g, x0, y0, w, y1 - y0);
        if (this.themeBtn != null)
            this.themeBtn.setPosition(x0 + w - 8 - 14, y0 + 5);
        int y = y0 + 7;
        g.drawString(this.font, "♪ Hologram audio", x, y + 1, t.accentGold, false);
        y += 13;
        t.drawDivider(g, x, y, iw);
        y += 4;
        for (var line : privacy) {
            g.drawString(this.font, line, x, y, t.muted, false);
            y += 9;
        }
        y += 5;

        // System audio toggle button with backlit ON/OFF pill
        boolean sysHot = inside(mx, my, x, y, iw, 15);
        t.drawButtonBg(g, x, y, iw, 15, true, sysHot);
        int sysTextY = t.buttonTextY(y, 15, true, sysHot);
        int pillW = 28;
        int pillX = x + iw - pillW - 6; // same inset as the label on the left
        int labelFg = sysHot ? t.btnHoverText : t.btnText;
        g.drawString(this.font, "System audio", x + 6, sysTextY, labelFg, false);
        t.drawPill(g, this.font, pillX, sysTextY - 2, pillW, 11, Component.literal(on ? "ON" : "OFF"),
                on ? GuiKitTheme.PILL_ON : GuiKitTheme.PILL_OFF);
        this.hits.add(new Hit(x, y, iw, 15, "system", () -> {
            AudioPrefs.setSystemEnabled(!AudioPrefs.systemEnabled());
            SystemAudio.reset();
        }));
        y += 19;

        if (on) {
            String status = SystemAudio.status();
            g.drawString(this.font, ellipsize(status, iw - 60), x, y + 3, SystemAudio.failed() ? t.error : t.muted, false);
            button(g, mx, my, x + iw - 56, y, 56, 13, SystemAudio.failed() ? "Retry" : "Refresh", "refresh", t.btnText, () -> {
                SystemAudio.refreshDevices();
                SystemAudio.reset();
            });
            y += 16;
            List<SystemAudio.Device> devices = SystemAudio.devices();
            int rows = Math.min(5, Math.max(1, devices.size()));
            this.deviceScroll = Mth.clamp(this.deviceScroll, 0, Math.max(0, devices.size() - rows));
            String chosen = AudioPrefs.deviceId();
            if (devices.isEmpty())
                g.drawString(this.font, "Looking for devices...", x, y + 3, t.muted, false);
            for (int r = 0; r < rows && r + this.deviceScroll < devices.size(); r++) {
                SystemAudio.Device d = devices.get(r + this.deviceScroll);
                boolean sel = d.id().equals(chosen);
                int ry = y + r * 14;
                boolean hot = inside(mx, my, x, ry, iw, 13);
                int rbg = sel ? t.rowSelBg : hot ? t.rowHoverBg : t.rowBg;
                g.fill(x, ry, x + iw, ry + 13, rbg);
                if (sel)
                    g.renderOutline(x, ry, iw, 13, t.rowSelBorder);
                int rfg = sel ? GuiKitTheme.ensureContrast(t.rowText, rbg, 5.0) : t.rowText;
                g.drawString(this.font, ellipsize((d.output() ? "▶ " : "● ") + d.name(), iw - 6), x + 3, ry + 3,
                        rfg, false);
                this.hits.add(new Hit(x, ry, iw, 13, "device " + d.name(), () -> {
                    AudioPrefs.setDeviceId(d.id());
                    SystemAudio.reset();
                }));
            }
            y += rows * 14 + 4;
        }

        // Meter: what holograms set to "Any music" hear right now, from where you stand.
        AudioHub.meter(on ? HologramAudioMod.Source.SYSTEM : HologramAudioMod.Source.AUTO, this.meter);
        String[] names = { "Level", "Bass", "Mid", "High", "Beat" };
        g.drawString(this.font, on ? "System audio now:" : "Music now:", x, y, t.muted, false);
        y += 11;
        int bw = (iw - 4 * 4) / 5;
        for (int i = 0; i < 5; i++) {
            int bx = x + i * (bw + 4);
            t.drawInsetFrame(g, bx + 1, y + 1, bw - 2, 6, t.wellBg);
            int innerW = Math.max(0, bw - 2);
            int fw = Math.round(Mth.clamp(this.meter[i], 0.0F, 1.0F) * innerW);
            if (fw > 0)
                g.fill(bx + 1, y + 1, bx + 1 + fw, y + 7, i == 4 ? 0xFFF5B841 : 0xFF3CC2EC);
            HologramUi.drawCentered(g, this.font, names[i], bx + bw / 2, y + 10, t.muted);
        }
        y += 23;

        boolean atPlayer = AudioPrefs.listenAtPlayer();
        button(g, mx, my, x, y, iw, 15, "Jukebox distance from: " + (atPlayer ? "me" : "each hologram"), "listen", t.btnText,
                () -> AudioPrefs.setListenAtPlayer(!AudioPrefs.listenAtPlayer()));

        button(g, mx, my, x0 + w - 8 - 60, y1 - 19, 60, 14, "Back", "back", t.accentBlue, this::onClose);
        super.render(g, mx, my, partial);
    }

    private void button(GuiGraphics g, int mx, int my, int x, int y, int w, int h, String text, String key, int color,
                        Runnable click) {
        GuiKitTheme t = this.theme;
        boolean hot = inside(mx, my, x, y, w, h);
        t.drawButtonBg(g, x, y, w, h, true, hot);
        int bg = hot ? t.btnHoverBg : t.btnBg;
        int fg = (color == t.btnText) ? (hot ? t.btnHoverText : t.btnText)
                : GuiKitTheme.ensureContrast(color, bg, 4.8);
        HologramUi.drawCentered(g, this.font, text, x + w / 2, t.buttonTextY(y, h, true, hot), fg);
        this.hits.add(new Hit(x, y, w, h, key, click));
    }

    private static boolean inside(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private String ellipsize(String s, int w) {
        if (this.font.width(s) <= w)
            return s;
        return this.font.plainSubstrByWidth(s, Math.max(0, w - this.font.width("..."))) + "...";
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0) {
            for (Hit h : this.hits) {
                if (h.contains(mx, my)) {
                    h.click().run();
                    return true;
                }
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        this.deviceScroll -= (int) Math.signum(sy);
        return true;
    }

    /** Presses the control whose key starts with {@code prefix}, as laid out last frame. */
    public boolean devClick(String prefix) {
        for (Hit h : this.hits) {
            if (h.label().startsWith(prefix)) {
                h.click().run();
                return true;
            }
        }
        return false;
    }
}
