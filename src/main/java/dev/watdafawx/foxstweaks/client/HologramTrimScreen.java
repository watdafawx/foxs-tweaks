package dev.watdafawx.foxstweaks.client;

import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import com.mojang.blaze3d.platform.NativeImage;
import dev.watdafawx.foxstweaks.client.asset.HologramAssetFit;
import dev.watdafawx.foxstweaks.client.asset.HologramAssetImport;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitIconButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * In-game trim screen in the simple hologram editor look: chooses {@code [start, start + length)} for an
 * animation (GIF/APNG) or video before upload. Shows client-decoded start and end frames for animations,
 * a visual timeline range bar, and draggable / scrollable Start and Length sliders.
 */
public final class HologramTrimScreen extends Screen implements KitScaled {
    @Override
    public KitScaleBinding scaleBinding() {
        return HologramEditorScale.editorBinding();
    }

    private static final int MIN_LENGTH_MS = 100;
    private static final int PREVIEW_CAP = 160;

    private final HologramAssetImport.TrimRequest request;
    private final Screen returnTo;
    @Nullable
    private final Runnable onCancel;

    private final int maxLengthMs;
    /** Effective upper bound of the timeline in ms (real duration, or a fallback when video duration is unknown). */
    private final int totalMs;
    private final boolean durationKnown;

    private int startMs;
    private int lengthMs;
    private boolean submitted;

    // Layout
    private int px0, py0, px1, py1;
    @Nullable
    private KitIconButton themeBtn;
    private KitDisplayMenu display;
    private final List<HologramUi.Hit> hits = new ArrayList<>();
    @Nullable
    private HologramUi.DragFn activeDrag;
    private int lastEdited = 0; // 0 = start, 1 = end/length

    // Client-side GIF preview textures (at most two tiny reused DynamicTextures, freed on close/remove)
    @Nullable
    private DynamicTexture startTex;
    @Nullable
    private ResourceLocation startLoc;
    private int startTexFrame = -1;
    private int startTexW, startTexH;

    @Nullable
    private DynamicTexture endTex;
    @Nullable
    private ResourceLocation endLoc;
    private int endTexFrame = -1;
    private int endTexW, endTexH;

    public HologramTrimScreen(HologramAssetImport.TrimRequest request, Screen returnTo, @Nullable Runnable onCancel) {
        super(Component.literal("Trim"));
        this.request = request;
        this.returnTo = returnTo;
        this.onCancel = onCancel;
        this.maxLengthMs = Math.max(MIN_LENGTH_MS, request.limits().seconds() * 1000);
        this.durationKnown = request.durationMs() > 0;
        this.totalMs = this.durationKnown
                ? Math.max(MIN_LENGTH_MS, request.durationMs())
                : Math.max(60_000, this.maxLengthMs * 6);
        this.startMs = 0;
        this.lengthMs = Math.min(this.maxLengthMs, this.totalMs);
    }

    @Override
    protected void init() {
        this.font = HologramUiFont.font(this.minecraft.font);
        HologramUi.refreshTheme();
        int w = Math.min(this.width - 16, 360);
        int h = Math.min(this.height - 16, this.height >= 320 ? 286 : 250);
        this.px0 = (this.width - w) / 2;
        this.py0 = (this.height - h) / 2;
        this.px1 = this.px0 + w;
        this.py1 = this.py0 + h;
        int closeX = this.px1 - 8 - 14;
        this.display = new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, HologramUi::theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode); HologramUi.refreshTheme();
        }, HologramEditorScale.editorBinding());
        this.themeBtn = addRenderableWidget(this.display.trigger(closeX - 18, this.py0 + 6, 14));
        syncPreviews();
    }

    private int maxStartMs() {
        return Math.max(0, this.totalMs - MIN_LENGTH_MS);
    }

    private int maxLenAtStart() {
        return Math.max(MIN_LENGTH_MS, Math.min(this.maxLengthMs, this.totalMs - this.startMs));
    }

    private void setStartMs(int ms) {
        this.startMs = Mth.clamp(snapMs(ms), 0, maxStartMs());
        int cap = maxLenAtStart();
        if (this.lengthMs > cap)
            this.lengthMs = cap;
        this.lastEdited = 0;
        syncPreviews();
    }

    private void setLengthMs(int ms) {
        this.lengthMs = Mth.clamp(snapMs(ms), MIN_LENGTH_MS, maxLenAtStart());
        this.lastEdited = 1;
        syncPreviews();
    }

    private static int snapMs(int ms) {
        return Math.round(ms / 100.0F) * 100;
    }

    private static int wheelStepMs() {
        if (hasControlDown())
            return 2000;
        if (hasShiftDown())
            return 100;
        return 500;
    }

    private void confirmUpload() {
        if (this.submitted)
            return;
        this.submitted = true;
        releaseTextures();
        if (this.minecraft != null)
            this.minecraft.setScreen(this.returnTo);
        HologramAssetImport.uploadTrimmed(this.request, this.startMs, this.lengthMs);
    }

    private void cancelTrim() {
        if (this.submitted)
            return;
        this.submitted = true;
        releaseTextures();
        if (this.onCancel != null)
            this.onCancel.run();
        if (this.minecraft != null)
            this.minecraft.setScreen(this.returnTo);
    }

    // ---------------------------------------------------------------- preview textures

    private void syncPreviews() {
        HologramAssetFit.DecodedAnimation anim = this.request.animation();
        if (anim == null || anim.frames().isEmpty() || this.minecraft == null)
            return;
        int sIdx = anim.frameAt(this.startMs);
        int endTime = Math.max(this.startMs, Math.min(this.totalMs - 1, this.startMs + this.lengthMs - 1));
        int eIdx = anim.frameAt(endTime);
        if (sIdx != this.startTexFrame) {
            this.startTexFrame = sIdx;
            updateTexture(true, anim.frames().get(sIdx));
        }
        if (eIdx != this.endTexFrame) {
            this.endTexFrame = eIdx;
            updateTexture(false, anim.frames().get(eIdx));
        }
    }

    private void updateTexture(boolean isStart, BufferedImage src) {
        int sw = src.getWidth();
        int sh = src.getHeight();
        double scale = Math.min(1.0, PREVIEW_CAP / (double) Math.max(1, Math.max(sw, sh)));
        int w = Math.max(1, (int) Math.round(sw * scale));
        int h = Math.max(1, (int) Math.round(sh * scale));

        BufferedImage scaled;
        if (w == sw && h == sh && src.getType() == BufferedImage.TYPE_INT_ARGB) {
            scaled = src;
        } else {
            scaled = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = scaled.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(src, 0, 0, w, h, null);
            g.dispose();
        }

        NativeImage ni = new NativeImage(NativeImage.Format.RGBA, w, h, false);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = scaled.getRGB(x, y);
                int a = (argb >>> 24) & 0xFF;
                int r = (argb >>> 16) & 0xFF;
                int gr = (argb >>> 8) & 0xFF;
                int b = argb & 0xFF;
                ni.setPixelRGBA(x, y, (a << 24) | (b << 16) | (gr << 8) | r);
            }
        }

        var tm = this.minecraft.getTextureManager();
        if (isStart) {
            if (this.startTex != null && this.startTex.getPixels() != null
                    && this.startTexW == w && this.startTexH == h) {
                this.startTex.getPixels().copyFrom(ni);
                this.startTex.upload();
                ni.close();
            } else {
                if (this.startLoc != null)
                    tm.release(this.startLoc);
                this.startTex = new DynamicTexture(ni);
                this.startLoc = tm.register("hologram_trim_start", this.startTex);
                this.startTexW = w;
                this.startTexH = h;
            }
        } else {
            if (this.endTex != null && this.endTex.getPixels() != null
                    && this.endTexW == w && this.endTexH == h) {
                this.endTex.getPixels().copyFrom(ni);
                this.endTex.upload();
                ni.close();
            } else {
                if (this.endLoc != null)
                    tm.release(this.endLoc);
                this.endTex = new DynamicTexture(ni);
                this.endLoc = tm.register("hologram_trim_end", this.endTex);
                this.endTexW = w;
                this.endTexH = h;
            }
        }
    }

    private void releaseTextures() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getTextureManager() != null) {
            if (this.startLoc != null)
                mc.getTextureManager().release(this.startLoc);
            if (this.endLoc != null)
                mc.getTextureManager().release(this.endLoc);
        }
        this.startLoc = null;
        this.startTex = null;
        this.endLoc = null;
        this.endTex = null;
        this.startTexFrame = -1;
        this.endTexFrame = -1;
    }

    // ---------------------------------------------------------------- render

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Drawn manually in render() so there is no vanilla blur or double dim.
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        this.hits.clear();
        g.fill(0, 0, this.width, this.height, HologramUi.MODAL_DIM);
        int pw = this.px1 - this.px0;
        int ph = this.py1 - this.py0;
        HologramUi.panel(g, this.px0, this.py0, pw, ph);

        int pad = 8;
        int innerX = this.px0 + pad;
        int innerW = pw - pad * 2;
        int y = this.py0 + 8;

        // Header
        GuiKitTheme t = HologramUi.theme();
        String title = this.request.video() ? "Trim video" : "Trim animation";
        g.drawString(this.font, title, innerX, y + 1, t.text, false);
        int closeX = this.px1 - pad - 14;
        var closeHit = HologramUi.button(g, this.font, this.hits, mx, my, closeX, y - 2, 14, 14, "×", false, true, this::cancelTrim);
        closeHit.tooltip = "Cancel (Esc)";
        String fileLabel = HologramUi.ellipsize(this.font, this.request.name(), Math.max(0, closeX - 20 - innerX - this.font.width(title) - 10));
        if (!fileLabel.isEmpty())
            g.drawString(this.font, fileLabel, innerX + this.font.width(title) + 6, y + 1, t.muted, false);
        y += 14;
        t.drawDivider(g, innerX, y, innerW);
        y += 4;

        String info = this.durationKnown
                ? HologramUi.formatTime(this.totalMs) + " total · server max " + this.request.limits().seconds() + "s"
                : "Length unknown · server max " + this.request.limits().seconds() + "s";
        g.drawString(this.font, HologramUi.ellipsize(this.font, info, innerW), innerX, y, t.muted, false);
        y += 12;

        // Footer reserves 26 px, sliders + timeline + readout reserve 74 px
        int footerY = this.py1 - 24;
        int controlsTop = footerY - 74;
        int previewH = Math.max(44, controlsTop - y - 6);

        renderPreview(g, innerX, y, innerW, previewH);

        // Timeline range bar
        int ty = controlsTop;
        renderTimeline(g, innerX, ty, innerW, 12);

        // Start slider
        int sy = ty + 18;
        int maxS = maxStartMs();
        float startT = maxS > 0 ? this.startMs / (float) maxS : 0.0F;
        sy = HologramUi.slider(g, this.font, this.hits, innerX, sy, innerW,
                "Start", HologramUi.formatTime(this.startMs), startT, t.focusRing,
                tVal -> setStartMs((int) Math.round(tVal * maxS)),
                delta -> setStartMs(this.startMs + (int) Math.round(delta * wheelStepMs())),
                "Start time (drag or scroll)");
        sy += 3;

        // Length slider
        int maxL = maxLenAtStart();
        float lenT = maxL > MIN_LENGTH_MS ? (this.lengthMs - MIN_LENGTH_MS) / (float) (maxL - MIN_LENGTH_MS) : 1.0F;
        String lenStr = String.format(Locale.ROOT, "%.1fs", this.lengthMs / 1000.0);
        sy = HologramUi.slider(g, this.font, this.hits, innerX, sy, innerW,
                "Length", lenStr, lenT, t.focusRing,
                tVal -> setLengthMs(MIN_LENGTH_MS + (int) Math.round(tVal * (maxL - MIN_LENGTH_MS))),
                delta -> setLengthMs(this.lengthMs + (int) Math.round(delta * wheelStepMs())),
                "Clip length (drag or scroll)");
        sy += 3;

        // Duration readout
        int endMs = Math.min(this.totalMs, this.startMs + this.lengthMs);
        String summary;
        if (this.request.animation() != null) {
            int estFrames = this.request.animation().plannedFrames(this.startMs, this.lengthMs, this.request.limits());
            summary = "Keeps " + HologramUi.formatTime(this.startMs) + " – " + HologramUi.formatTime(endMs)
                    + " (" + String.format(Locale.ROOT, "%.1fs", (endMs - this.startMs) / 1000.0)
                    + " · " + estFrames + (estFrames == 1 ? " frame)" : " frames)");
        } else {
            summary = "Keeps " + HologramUi.formatTime(this.startMs) + " – " + HologramUi.formatTime(endMs)
                    + " (" + String.format(Locale.ROOT, "%.1fs", (endMs - this.startMs) / 1000.0) + ")";
        }
        g.drawString(this.font, HologramUi.ellipsize(this.font, summary, innerW), innerX, sy, t.text, false);

        // Footer buttons
        int cancelW = 54;
        int uploadW = 72;
        var cancelHit = HologramUi.button(g, this.font, this.hits, mx, my,
                this.px1 - pad - uploadW - 6 - cancelW, footerY, cancelW, 16, "Cancel", false, true, this::cancelTrim);
        cancelHit.tooltip = "Cancel trim (Esc)";

        var uploadHit = HologramUi.primaryButton(g, this.font, this.hits, mx, my,
                this.px1 - pad - uploadW, footerY, uploadW, 16, "Upload", true, this::confirmUpload);
        uploadHit.tooltip = "Upload trimmed clip (Enter)";

        super.render(g, mx, my, partial);

        if (this.activeDrag == null) {
            for (int i = this.hits.size() - 1; i >= 0; i--) {
                HologramUi.Hit h = this.hits.get(i);
                if (h.tooltip != null && h.contains(mx, my)) {
                    g.renderTooltip(this.font, Component.literal(h.tooltip), mx, my);
                    break;
                }
            }
        }
    }

    private void renderPreview(GuiGraphics g, int x, int y, int w, int h) {
        HologramAssetFit.DecodedAnimation anim = this.request.animation();
        if (anim != null) {
            int gap = 6;
            int cardW = (w - gap) / 2;
            int endMs = Math.min(this.totalMs, this.startMs + this.lengthMs);
            drawFrameCard(g, x, y, cardW, h, this.startLoc, this.startTexW, this.startTexH,
                    "Start · " + HologramUi.formatTime(this.startMs), this.lastEdited == 0);
            drawFrameCard(g, x + cardW + gap, y, w - cardW - gap, h, this.endLoc, this.endTexW, this.endTexH,
                    "End · " + HologramUi.formatTime(endMs), this.lastEdited == 1);
        } else {
            GuiKitTheme t = HologramUi.theme();
            HologramUi.inset(g, x, y, w, h);
            int cy = y + h / 2;
            String badge = "VIDEO · " + formatSize(this.request.rawBytes().length);
            HologramUi.drawCentered(g, this.font, badge, x + w / 2, cy - 10,
                    GuiKitTheme.ensureContrast(t.accentBlue, t.wellBg, 4.7));
            String note = HologramUi.ellipsize(this.font, "Server ffmpeg seeks to start and keeps this clip", w - 12);
            HologramUi.drawCentered(g, this.font, note, x + w / 2, cy + 2,
                    GuiKitTheme.ensureContrast(t.rowMuted, t.wellBg, 4.7));
        }
    }

    private void drawFrameCard(GuiGraphics g, int x, int y, int w, int h, @Nullable ResourceLocation tex,
                               int tw, int th, String caption, boolean highlight) {
        GuiKitTheme t = HologramUi.theme();
        HologramUi.inset(g, x, y, w, h);
        if (highlight)
            HologramUi.outline(g, x, y, w, h, t.focusRing);
        int captionH = 12;
        int imgX = x + 3;
        int imgY = y + 3;
        int imgW = Math.max(1, w - 6);
        int imgH = Math.max(1, h - captionH - 4);
        if (tex != null && tw > 0 && th > 0) {
            double s = Math.min(imgW / (double) tw, imgH / (double) th);
            int dw = Math.max(1, (int) Math.round(tw * s));
            int dh = Math.max(1, (int) Math.round(th * s));
            g.blit(tex, imgX + (imgW - dw) / 2, imgY + (imgH - dh) / 2, dw, dh, 0.0F, 0.0F, tw, th, tw, th);
        } else {
            HologramUi.drawCentered(g, this.font, "…", x + w / 2, imgY + imgH / 2 - 4,
                    GuiKitTheme.ensureContrast(t.rowMuted, t.wellBg, 4.7));
        }
        g.fill(x + 1, y + h - captionH, x + w - 1, y + h - 1, 0xD8121620);
        String cap = HologramUi.ellipsize(this.font, caption, w - 6);
        HologramUi.drawCentered(g, this.font, cap, x + w / 2, y + h - captionH + 2,
                highlight ? 0xFF7AD8FF : 0xFFE4E8F2);
    }

    private void renderTimeline(GuiGraphics g, int x, int y, int w, int h) {
        GuiKitTheme t = HologramUi.theme();
        HologramUi.inset(g, x, y, w, h);
        int endMs = Math.min(this.totalMs, this.startMs + this.lengthMs);
        int x0 = x + 1 + Math.round((this.startMs / (float) this.totalMs) * (w - 2));
        int x1 = x + 1 + Math.round((endMs / (float) this.totalMs) * (w - 2));
        x1 = Math.max(x0 + 3, Math.min(x + w - 1, x1));
        g.fill(x0, y + 1, x1, y + h - 1, t.dark ? 0x554CC9F0 : 0x552878C8);
        g.fill(x0, y + 1, Math.min(x0 + 2, x1), y + h - 1, t.focusRing);
        g.fill(Math.max(x0, x1 - 2), y + 1, x1, y + h - 1, t.focusRing);

        HologramUi.Hit hit = new HologramUi.Hit(x, y, w, h);
        hit.tooltip = "Drag or scroll to shift clip window";
        hit.drag = (ax, ay) -> {
            double frac = Mth.clamp((ax - x) / w, 0.0, 1.0);
            int centerMs = (int) Math.round(frac * this.totalMs);
            int maxShift = Math.max(0, this.totalMs - this.lengthMs);
            this.startMs = Mth.clamp(snapMs(centerMs - this.lengthMs / 2), 0, maxShift);
            this.lastEdited = 0;
            syncPreviews();
        };
        hit.wheel = delta -> {
            int maxShift = Math.max(0, this.totalMs - this.lengthMs);
            this.startMs = Mth.clamp(snapMs(this.startMs + (int) Math.round(delta * wheelStepMs())), 0, maxShift);
            this.lastEdited = 0;
            syncPreviews();
        };
        this.hits.add(hit);
    }

    private static String formatSize(int bytes) {
        if (bytes < 1024)
            return bytes + " B";
        if (bytes < 1024 * 1024)
            return (bytes / 1024) + " KB";
        return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    // ---------------------------------------------------------------- input

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button))
            return true;
        if (button != 0)
            return false;
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            HologramUi.Hit h = this.hits.get(i);
            if (!h.contains(mx, my))
                continue;
            if (h.drag != null) {
                this.activeDrag = h.drag;
                h.drag.at(mx, my);
                return true;
            }
            if (h.click != null) {
                h.click.run();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (button == 0 && this.activeDrag != null) {
            this.activeDrag.at(mx, my);
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (button == 0 && this.activeDrag != null) {
            this.activeDrag = null;
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            HologramUi.Hit h = this.hits.get(i);
            if (h.wheel != null && h.contains(mx, my)) {
                h.wheel.accept(dy);
                return true;
            }
        }
        return super.mouseScrolled(mx, my, dx, dy);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            cancelTrim();
            return true;
        }
        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            confirmUpload();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void removed() {
        releaseTextures();
        super.removed();
    }

    @Override
    public void onClose() {
        cancelTrim();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---------------------------------------------------------------- dev hooks

    public int devStartMs() {
        return this.startMs;
    }

    public int devLengthMs() {
        return this.lengthMs;
    }

    public int devTotalMs() {
        return this.totalMs;
    }

    public int devStartFrameIndex() {
        return this.startTexFrame;
    }

    public int devEndFrameIndex() {
        return this.endTexFrame;
    }

    public void devSetRange(int startMs, int lengthMs) {
        setStartMs(startMs);
        setLengthMs(lengthMs);
    }

    public boolean devClick(String tooltipPrefix) {
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            HologramUi.Hit h = this.hits.get(i);
            if (h.tooltip != null && h.tooltip.startsWith(tooltipPrefix)) {
                double cx = h.x + h.w / 2.0;
                double cy = h.y + h.h / 2.0;
                if (!h.contains(cx, cy))
                    return false;
                mouseClicked(cx, cy, 0);
                mouseReleased(cx, cy, 0);
                return true;
            }
        }
        return false;
    }

    public boolean devDrag(String tooltipPrefix, double t) {
        for (int i = this.hits.size() - 1; i >= 0; i--) {
            HologramUi.Hit h = this.hits.get(i);
            if (h.tooltip != null && h.tooltip.startsWith(tooltipPrefix) && h.drag != null) {
                double cy = h.y + h.h / 2.0;
                double bx = h.x + 3;
                double bw = Math.max(1.0, h.w - 6);
                mouseClicked(bx, cy, 0);
                mouseDragged(bx + t * bw, cy, 0, 0, 0);
                mouseReleased(bx + t * bw, cy, 0);
                return true;
            }
        }
        return false;
    }
}
