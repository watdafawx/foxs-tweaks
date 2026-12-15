package dev.watdafawx.foxstweaks.perf;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Renders the Obsidian Glass Tab performance overlay and matching pinned Mini-HUD.
 *
 * <p>Default placement ({@code bottomCenter}) docks a compact horizontal Server | Client bar
 * cleanly above the hotbar/status bars so it never shifts when the Tab player list grows.
 * Holding Shift while holding Tab expands a detail drawer above the dock with full per-dimension
 * bars and min/max/GC breakdowns. Supports an independent GUI scale ({@code perfOverlayGuiScale},
 * linked to the game's GUI scale by default).
 */
@EventBusSubscriber(modid = FoxsTweaks.MODID, value = Dist.CLIENT)
public final class PerfOverlayRenderer {
    // Obsidian Glass palette: calm neutral values, semantic color reserved for status/bars/warnings.
    private static final int BG_TOP = 0xE20E1118;
    private static final int BG_BOT = 0xEC090B11;
    private static final int BORDER_OUTER = 0x24FFFFFF;
    private static final int BORDER_TOP_HI = 0x1AFFFFFF;
    private static final int DIVIDER_COLOR = 0x18FFFFFF;
    private static final int TRACK_BG = 0x1BFFFFFF;
    private static final int SPARK_BG = 0x4C000000;
    private static final int SPARK_BORDER = 0x14FFFFFF;
    private static final int BUDGET_LINE = 0x7AF87171;

    private static final int SERVER_ACCENT = 0xFFF59E0B;
    private static final int CLIENT_ACCENT = 0xFF38BDF8;

    private static final int COL_NEUTRAL = 0xFFE6ECF5;
    private static final int COL_LABEL = 0xFF9BA7BA;
    private static final int COL_MUTED = 0xFF7C889B;
    private static final int COL_DIM = 0xFF6B778C;
    private static final int COL_GREEN = 0xFF4ADE80;
    private static final int COL_YELLOW = 0xFFFBBF24;
    private static final int COL_RED = 0xFFF87171;
    private static final int COL_BLUE = 0xFF60A5FA;

    // Virtual (overlay-scaled) dimensions
    private static final int PAD_X = 8;
    private static final int HALF_W = 184;
    private static final int VDIV_GAP = 13; // 6px + 1px divider + 6px
    private static final int DOCK_DUAL_W = HALF_W * 2 + VDIV_GAP; // 381
    private static final int DOCK_SINGLE_W = 198;
    private static final int DOCK_COMPACT_H = 84;
    private static final int CORNER_W = 198;
    private static final int CORNER_SEC_H = 70;
    private static final int CORNER_FOOT_H = 14;
    private static final int FLANK_W = 188;
    private static final int FLANK_H = 84;
    private static final int CARD_GAP = 6;
    private static final int SPARK_W = 70;
    private static final int SPARK_H = 22;

    private static final long FADE_DURATION_NS = 120_000_000L; // 120ms ease-out
    private static final long SCALE_TOAST_NS = 1_200_000_000L; // 1.2s feedback pill

    private static boolean vanillaTabRenderedThisFrame;
    private static int tabMinX;
    private static int tabMinY;
    private static int tabMaxX;
    private static int tabMaxY;

    private static boolean wasTabVisible;
    private static long tabShownAtNs;
    private static long scaleToastUntilNs;
    private static String scaleToastText = "";

    /** Last observed vanilla Tab bounds & placement mode (for diagnostics / tests). */
    public static int lastVanillaTabBottomY;
    public static boolean lastFlankedVanillaTab;

    /** Where a pinned block was last drawn in real GUI pixels (0 when flanked); for checks. */
    public static int lastBlockX;
    public static int lastBlockY;
    public static int lastBlockW;
    public static int lastBlockH;

    private PerfOverlayRenderer() {
    }

    public static void beginVanillaTab() {
        vanillaTabRenderedThisFrame = true;
        tabMinX = Integer.MAX_VALUE;
        tabMinY = Integer.MAX_VALUE;
        tabMaxX = 0;
        tabMaxY = 0;
    }

    public static void recordVanillaTabBounds(int minX, int minY, int maxX, int maxY) {
        if (!vanillaTabRenderedThisFrame)
            return;
        if (minX < tabMinX) tabMinX = minX;
        if (minY < tabMinY) tabMinY = minY;
        if (maxX > tabMaxX) tabMaxX = maxX;
        if (maxY > tabMaxY) tabMaxY = maxY;
    }

    /**
     * Pose scale multiplier for the performance overlay relative to the current window GUI scale.
     * {@code scalePref == 0} follows the game's GUI scale ({@code 1.0f}).
     */
    public static float scaleFactor(Minecraft mc, int scalePref) {
        if (scalePref <= 0)
            return 1.0f;
        double current = Math.max(1.0, mc.getWindow().getGuiScale());
        double target = mc.getWindow().calculateScale(scalePref, mc.isEnforceUnicode());
        return (float) (target / current);
    }

    public static float currentScaleFactor() {
        return scaleFactor(Minecraft.getInstance(), Config.perfOverlayGuiScale());
    }

    /** Shows a brief toast pill above the overlay after a live Tab +/-/0 scale or placement change. */
    public static void notifyScaleChanged(int scalePref) {
        if (scalePref <= 0) {
            int game = (int) Math.round(Minecraft.getInstance().getWindow().getGuiScale());
            scaleToastText = "Scale: Game (" + game + "x)";
        } else {
            scaleToastText = "Scale: " + scalePref + "x  (0 = Game)";
        }
        scaleToastUntilNs = System.nanoTime() + SCALE_TOAST_NS;
    }

    /** Shows a brief toast pill above the overlay after cycling placement while holding Tab. */
    public static void notifyPlacementChanged(String placement) {
        String label = Component.translatable("screen.foxstweaks.perf_placement." + placement).getString();
        scaleToastText = "Placement: " + label;
        scaleToastUntilNs = System.nanoTime() + SCALE_TOAST_NS;
    }

    @SubscribeEvent
    public static void onRenderTabLayer(RenderGuiLayerEvent.Post event) {
        if (!event.getName().equals(VanillaGuiLayers.TAB_LIST))
            return;

        boolean hasVanilla = vanillaTabRenderedThisFrame && tabMaxY > 0 && tabMaxX > tabMinX;
        int vMinX = tabMinX;
        int vMinY = tabMinY;
        int vMaxX = tabMaxX;
        int vMaxY = tabMaxY;
        vanillaTabRenderedThisFrame = false;
        lastVanillaTabBottomY = hasVanilla ? vMaxY : 0;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            wasTabVisible = false;
            return;
        }

        GuiGraphics gg = event.getGuiGraphics();
        Font font = mc.font;

        boolean tabVisible = ClientPerfTracker.isTabOverlayVisible();
        if (tabVisible) {
            if (!wasTabVisible) {
                tabShownAtNs = System.nanoTime();
                wasTabVisible = true;
            }
            renderTabOverlay(mc, gg, font, hasVanilla, vMinX, vMinY, vMaxX, vMaxY);
        } else {
            wasTabVisible = false;
            lastFlankedVanillaTab = false;
            if (ClientPerfTracker.isMiniHudVisible()) {
                renderMiniHud(mc, gg, font);
            }
        }
    }

    private static void renderTabOverlay(Minecraft mc, GuiGraphics gg, Font font,
                                         boolean hasVanilla, int vMinX, int vMinY, int vMaxX, int vMaxY) {
        PerfSnapshotPayload srv = Config.perfOverlayServerCard() ? ClientPerfTracker.serverSnapshot() : null;
        boolean showClient = Config.perfOverlayClientCard();
        if (srv == null && !showClient)
            return;

        ClientPerfTracker.ClientStats cli = ClientPerfTracker.clientStats();
        float[] cliFrames = ClientPerfTracker.recentFrameTimesMs(PerfSnapshotPayload.SPARKLINE_SAMPLES);

        float sf = scaleFactor(mc, Config.perfOverlayGuiScale());
        int screenW = gg.guiWidth();
        int screenH = gg.guiHeight();
        int vw = Math.max(1, Math.round(screenW / sf));
        int vh = Math.max(1, Math.round(screenH / sf));

        // 120ms ease-out fade + 4px slide (instant during automated screenshot checks)
        float anim = ClientPerfTracker.forceTabForTest
                ? 1.0f
                : clamp01((System.nanoTime() - tabShownAtNs) / (float) FADE_DURATION_NS);
        float ease = 1.0f - (1.0f - anim) * (1.0f - anim) * (1.0f - anim);
        boolean expanded = !ClientPerfTracker.forceTabForTest && Screen.hasShiftDown();

        String placement = Config.perfOverlayPlacement();

        boolean fadeActive = ease < 0.995f;
        if (fadeActive) {
            gg.flush();
            RenderSystem.setShaderColor(1f, 1f, 1f, ease);
        }

        var pose = gg.pose();
        pose.pushPose();
        if (Math.abs(sf - 1.0f) > 0.001f) {
            pose.scale(sf, sf, 1.0f);
        }

        try {
            if ("flank".equals(placement)) {
                renderFlank(gg, font, hasVanilla,
                        Math.round(vMinX / sf), Math.round(vMinY / sf),
                        Math.round(vMaxX / sf), Math.round(vMaxY / sf),
                        vw, vh, srv, showClient, cli, cliFrames, ease);
            } else if (isHorizontalPlacement(placement)) {
                renderHorizontalDock(mc, gg, font, placement, sf, vw, vh,
                        srv, showClient, cli, cliFrames, expanded, ease);
            } else {
                renderCornerCard(gg, font, placement, sf, vw, vh,
                        srv, showClient, cli, cliFrames, expanded, ease);
            }
        } finally {
            pose.popPose();
            if (fadeActive) {
                gg.flush();
                RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            }
        }
    }

    /** Horizontal dock (bottomCenter / topCenter) — Server | Client side-by-side with optional Shift drawer. */
    private static void renderHorizontalDock(Minecraft mc, GuiGraphics gg, Font font, String placement,
                                             float sf, int vw, int vh,
                                             PerfSnapshotPayload srv, boolean showClient,
                                             ClientPerfTracker.ClientStats cli, float[] cliFrames,
                                             boolean expanded, float ease) {
        lastFlankedVanillaTab = false;
        boolean dual = srv != null && showClient;
        int w = dual ? DOCK_DUAL_W : DOCK_SINGLE_W;
        // If screen is too narrow for dual side-by-side, fall back to compact stacked corner card.
        if (dual && w > vw - 8) {
            renderCornerCard(gg, font, placement, sf, vw, vh, srv, showClient, cli, cliFrames, expanded, ease);
            return;
        }

        int drawerH = expanded ? drawerHeight(srv) : 0;
        int h = DOCK_COMPACT_H + drawerH;

        int offX = Math.round(Config.perfOverlayOffsetX() / sf);
        int offY = Math.round(Config.perfOverlayOffsetY() / sf);
        int baseX = anchorX(placement, vw, w);
        int baseY = anchorY(placement, vh, h, bottomClearanceVirtual(mc, sf));
        int x = clampCoord(baseX + offX, 4, vw - w - 4);
        int y = clampCoord(baseY + offY, 4, vh - h - 4);

        // Slide up from bottom, or down from top
        int slide = Math.round((1f - ease) * 4f);
        int drawY = placement.startsWith("bottom") ? y + slide : y - slide;

        recordLastBlock(x, y, w, h, sf);

        drawGlassShell(gg, x, drawY, w, h);

        int mainY = drawY;
        if (expanded && drawerH > 0) {
            drawExpandedDrawer(gg, font, x, drawY, w, drawerH, srv, showClient ? cli : null);
            mainY = drawY + drawerH;
            gg.fill(x + PAD_X, mainY, x + w - PAD_X, mainY + 1, DIVIDER_COLOR);
        }

        if (dual) {
            drawServerHalf(gg, font, x + PAD_X, mainY + 6, HALF_W - PAD_X, srv);
            int divX = x + HALF_W + VDIV_GAP / 2;
            gg.fill(divX, mainY + 7, divX + 1, mainY + 68, DIVIDER_COLOR);
            drawClientHalf(gg, font, divX + VDIV_GAP / 2 + 1, mainY + 6, HALF_W - PAD_X, cli, cliFrames);
        } else if (srv != null) {
            drawServerHalf(gg, font, x + PAD_X, mainY + 6, w - PAD_X * 2, srv);
        } else {
            drawClientHalf(gg, font, x + PAD_X, mainY + 6, w - PAD_X * 2, cli, cliFrames);
        }

        drawDockFooter(gg, font, x, mainY + 70, w, srv, showClient ? cli : null, expanded);
        drawScaleToast(gg, font, x + w / 2, drawY - 14);
        drawMoveHint(gg, font, x, drawY + h, vw);
    }

    /** Unified compact stacked card for corner placements (topLeft, topRight, bottomLeft, bottomRight). */
    private static void renderCornerCard(GuiGraphics gg, Font font, String placement,
                                         float sf, int vw, int vh,
                                         PerfSnapshotPayload srv, boolean showClient,
                                         ClientPerfTracker.ClientStats cli, float[] cliFrames,
                                         boolean expanded, float ease) {
        lastFlankedVanillaTab = false;
        boolean dual = srv != null && showClient;
        int w = CORNER_W;
        int dimsExtra = (expanded && srv != null && !srv.dims().isEmpty())
                ? 13 + Math.min(srv.dims().size(), 4) * 10
                : 0;
        int h = (dual ? CORNER_SEC_H * 2 + 5 : CORNER_SEC_H + 2) + CORNER_FOOT_H + dimsExtra;

        int offX = Math.round(Config.perfOverlayOffsetX() / sf);
        int offY = Math.round(Config.perfOverlayOffsetY() / sf);
        int baseX = anchorX(placement, vw, w);
        int baseY = anchorY(placement, vh, h, 6);
        int x = clampCoord(baseX + offX, 4, vw - w - 4);
        int y = clampCoord(baseY + offY, 4, vh - h - 4);

        int slide = Math.round((1f - ease) * 4f);
        int drawY = placement.startsWith("bottom") ? y + slide : y - slide;

        recordLastBlock(x, y, w, h, sf);

        drawGlassShell(gg, x, drawY, w, h);

        int cy = drawY + 6;
        if (srv != null) {
            drawServerHalf(gg, font, x + PAD_X, cy, w - PAD_X * 2, srv);
            cy += CORNER_SEC_H - 4;
        }
        if (dual) {
            gg.fill(x + PAD_X, cy, x + w - PAD_X, cy + 1, DIVIDER_COLOR);
            cy += 5;
        }
        if (showClient) {
            drawClientHalf(gg, font, x + PAD_X, cy, w - PAD_X * 2, cli, cliFrames);
            cy += CORNER_SEC_H - 4;
        }
        if (dimsExtra > 0) {
            gg.fill(x + PAD_X, cy, x + w - PAD_X, cy + 1, DIVIDER_COLOR);
            drawDimList(gg, font, x + PAD_X, cy + 4, w - PAD_X * 2, srv);
            cy += dimsExtra;
        }

        drawCornerFooter(gg, font, x, cy, w, srv, showClient ? cli : null, expanded);
        drawScaleToast(gg, font, x + w / 2, placement.startsWith("bottom") ? drawY - 14 : drawY + h + 4);
        drawMoveHint(gg, font, x, drawY + h, vw);
    }

    /** Slim flanking wings beside the vanilla Tab list (legacy/optional {@code flank} placement). */
    private static void renderFlank(GuiGraphics gg, Font font, boolean hasVanilla,
                                    int vMinX, int vMinY, int vMaxX, int vMaxY,
                                    int vw, int vh, PerfSnapshotPayload srv, boolean showClient,
                                    ClientPerfTracker.ClientStats cli, float[] cliFrames, float ease) {
        int slide = Math.round((1f - ease) * 4f);
        if (hasVanilla && showClient && srv != null) {
            int leftX = vMinX - CARD_GAP - FLANK_W;
            int rightX = vMaxX + CARD_GAP;
            if (leftX >= 4 && rightX + FLANK_W <= vw - 4) {
                lastFlankedVanillaTab = true;
                int y = clampCoord(vMinY, 4, vh - FLANK_H - 4) - slide;
                drawSlimWingServer(gg, font, leftX, y, FLANK_W, FLANK_H, srv);
                drawSlimWingClient(gg, font, rightX, y, FLANK_W, FLANK_H, cli, cliFrames);
                return;
            }
        }

        lastFlankedVanillaTab = false;
        int startY = (hasVanilla ? vMaxY + CARD_GAP : 10) - slide;
        int cards = (srv != null ? 1 : 0) + (showClient ? 1 : 0);
        int combinedW = cards == 2 ? FLANK_W * 2 + CARD_GAP : FLANK_W;
        if (combinedW <= vw - 8) {
            int y = clampCoord(startY, 4, vh - FLANK_H - 4);
            int x = (vw - combinedW) / 2;
            if (srv != null) {
                drawSlimWingServer(gg, font, x, y, FLANK_W, FLANK_H, srv);
                x += FLANK_W + CARD_GAP;
            }
            if (showClient) {
                drawSlimWingClient(gg, font, x, y, FLANK_W, FLANK_H, cli, cliFrames);
            }
        } else {
            int x = Math.max(4, (vw - FLANK_W) / 2);
            int y = clampCoord(startY, 4, vh - FLANK_H * 2 - CARD_GAP - 4);
            if (srv != null) {
                drawSlimWingServer(gg, font, x, y, FLANK_W, FLANK_H, srv);
                y += FLANK_H + CARD_GAP;
            }
            if (showClient) {
                drawSlimWingClient(gg, font, x, y, FLANK_W, FLANK_H, cli, cliFrames);
            }
        }
    }

    private static void drawSlimWingServer(GuiGraphics gg, Font font, int x, int y, int w, int h, PerfSnapshotPayload s) {
        drawGlassShell(gg, x, y, w, h);
        drawServerHalf(gg, font, x + PAD_X, y + 6, w - PAD_X * 2, s);
        int fy = y + h - 13;
        gg.fill(x + PAD_X, fy - 2, x + w - PAD_X, fy - 1, DIVIDER_COLOR);
        MutableComponent left = txt(fmtInt(s.loadedChunks()), COL_NEUTRAL)
                .append(txt("ch · ", COL_MUTED))
                .append(txt(fmtInt(s.loadedEntities()), COL_NEUTRAL))
                .append(txt("e", COL_MUTED));
        gg.drawString(font, left, x + PAD_X, fy + 1, COL_MUTED, false);
        if (!s.dims().isEmpty()) {
            var top = s.dims().get(0);
            int extra = Math.max(0, s.totalDims() - 1);
            MutableComponent right = txt(trimToWidth(font, shortDimName(top.name()), 44) + " ", COL_MUTED)
                    .append(txt(fmt1(top.mspt()) + "ms", colTextMs(top.mspt(), 20f, 35f)));
            if (extra > 0)
                right.append(txt(" +" + extra, COL_DIM));
            gg.drawString(font, right, x + w - PAD_X - font.width(right), fy + 1, COL_MUTED, false);
        }
    }

    private static void drawSlimWingClient(GuiGraphics gg, Font font, int x, int y, int w, int h,
                                           ClientPerfTracker.ClientStats c, float[] frames) {
        drawGlassShell(gg, x, y, w, h);
        drawClientHalf(gg, font, x + PAD_X, y + 6, w - PAD_X * 2, c, frames);
        int fy = y + h - 13;
        gg.fill(x + PAD_X, fy - 2, x + w - PAD_X, fy - 1, DIVIDER_COLOR);
        MutableComponent left = txt("View ", COL_MUTED)
                .append(txt(c.renderDistance() + "ch", COL_NEUTRAL))
                .append(txt(" · ", COL_DIM))
                .append(txt(fmtInt(c.clientEntities()), COL_NEUTRAL))
                .append(txt("e", COL_MUTED));
        gg.drawString(font, left, x + PAD_X, fy + 1, COL_MUTED, false);
        Component right = txt(c.localServer() ? "Single" : "Multi", COL_DIM);
        gg.drawString(font, right, x + w - PAD_X - font.width(right), fy + 1, COL_DIM, false);
    }

    /** Draws the Server telemetry section (header + hero/sparkline + 3-column mini-gauges). */
    private static void drawServerHalf(GuiGraphics gg, Font font, int x, int y, int w, PerfSnapshotPayload s) {
        // Header: amber dot + SERVER + status pill
        gg.fill(x, y + 2, x + 4, y + 6, SERVER_ACCENT);
        gg.drawString(font, txt("SERVER", COL_LABEL), x + 7, y, COL_LABEL, false);

        float tps5s = s.tps()[0];
        float med10s = s.mspt10s()[1];
        float p9510s = s.mspt10s()[2];
        float max10s = s.mspt10s()[3];
        String pillText;
        int pillCol;
        if (tps5s < 18.0f || med10s >= 50.0f) {
            pillText = "LAGGING";
            pillCol = COL_RED;
        } else if (tps5s < 19.5f || p9510s >= 40.0f || max10s >= 100.0f) {
            pillText = "SPIKING";
            pillCol = COL_YELLOW;
        } else {
            pillText = "HEALTHY";
            pillCol = COL_GREEN;
        }
        drawPill(gg, font, x + w, y - 1, pillText, pillCol);

        // Hero TPS + Area Sparkline
        int heroY = y + 13;
        String heroStr = tps5s >= 19.95f ? "20.0" : fmt1(tps5s);
        int tpsCol = tps5s >= 19.5f ? COL_NEUTRAL : (tps5s >= 17.0f ? COL_YELLOW : COL_RED);
        drawScaledString(gg, font, heroStr, x, heroY, 1.35f, tpsCol);
        int heroW = Math.round(font.width(heroStr) * 1.35f);
        gg.drawString(font, txt("TPS", COL_MUTED), x + heroW + 3, heroY + 3, COL_MUTED, false);

        MutableComponent tpsSub = txt("1m ", COL_MUTED)
                .append(txt(fmt1(s.tps()[2]), tps5s >= 19.5f ? COL_NEUTRAL : colTextTps(s.tps()[2])))
                .append(txt(" · 15m ", COL_DIM))
                .append(txt(fmt1(s.tps()[4]), colTextTps(s.tps()[4])));
        gg.drawString(font, tpsSub, x, heroY + 14, COL_MUTED, false);

        drawAreaSparkline(gg, x + w - SPARK_W, heroY, SPARK_W, SPARK_H,
                s.recentTicksMs(), 50.0f, 70.0f, 40.0f, 50.0f);

        // 3-column mini-gauges: Tick | CPU | Heap
        int my = y + 40;
        int gap = 6;
        int c1W = Math.round((w - gap * 2) * 0.38f);
        int c2W = Math.round((w - gap * 2) * 0.25f);
        int c3W = w - gap * 2 - c1W - c2W;

        // Tick
        drawMiniGauge(gg, font, x, my, c1W,
                "Tick", fmt1(med10s) + "ms", colTextMs(med10s, 40f, 50f),
                clamp01(med10s / 50f), colorMs(med10s, 40f, 50f),
                clamp01(p9510s / 50f), withAlpha(colorMs(p9510s, 40f, 50f), 0x60),
                "p95 " + fmt1(p9510s), COL_DIM);

        // CPU
        float procCpu = s.cpuProcess()[0];
        String cpuStr = procCpu >= 0f ? Math.round(procCpu) + "%" : "--";
        drawMiniGauge(gg, font, x + c1W + gap, my, c2W,
                "CPU", cpuStr, procCpu >= 0f ? colTextCpu(procCpu) : COL_MUTED,
                procCpu >= 0f ? clamp01(procCpu / 100f) : 0f, procCpu >= 0f ? colorCpu(procCpu) : COL_MUTED,
                0f, 0,
                "proc", COL_DIM);

        // RAM
        float heapFrac = s.heapMaxMb() > 0 ? clamp01((float) s.heapUsedMb() / s.heapMaxMb()) : 0f;
        int heapPct = Math.round(heapFrac * 100f);
        int gcCol = s.gcTimeMs1m() < 200 ? COL_DIM : (s.gcTimeMs1m() < 800 ? COL_YELLOW : COL_RED);
        drawMiniGauge(gg, font, x + c1W + gap + c2W + gap, my, c3W,
                "RAM", fmtMem(s.heapUsedMb()), colTextPct(heapPct),
                heapFrac, colorPct(heapPct),
                0f, 0,
                heapPct + "% · " + s.gcCount1m() + "x GC", gcCol);
    }

    /** Draws the Client telemetry section (header + hero/sparkline + 3-column mini-gauges). */
    private static void drawClientHalf(GuiGraphics gg, Font font, int x, int y, int w,
                                       ClientPerfTracker.ClientStats c, float[] recentFramesMs) {
        gg.fill(x, y + 2, x + 4, y + 6, CLIENT_ACCENT);
        gg.drawString(font, txt("CLIENT", COL_LABEL), x + 7, y, COL_LABEL, false);

        String pingPill;
        int pingCol;
        if (c.localServer()) {
            pingPill = "LOCAL";
            pingCol = COL_GREEN;
        } else if (c.pingMs() >= 0) {
            pingPill = c.pingMs() + "ms";
            pingCol = colorPing(c.pingMs());
        } else {
            pingPill = "--";
            pingCol = COL_MUTED;
        }
        drawPill(gg, font, x + w, y - 1, pingPill, pingCol);

        // Hero FPS + Area Sparkline
        int heroY = y + 13;
        String fpsStr = String.valueOf(c.fps());
        int fpsCol = c.fps() >= 60 ? COL_NEUTRAL : (c.fps() >= 30 ? COL_YELLOW : COL_RED);
        drawScaledString(gg, font, fpsStr, x, heroY, 1.35f, fpsCol);
        int heroW = Math.round(font.width(fpsStr) * 1.35f);
        gg.drawString(font, txt("FPS", COL_MUTED), x + heroW + 3, heroY + 3, COL_MUTED, false);

        MutableComponent fpsSub = txt("1% ", COL_MUTED)
                .append(txt(String.valueOf(c.fpsOnePercentLow()), c.fpsOnePercentLow() >= 60 ? COL_NEUTRAL : (c.fpsOnePercentLow() >= 30 ? COL_NEUTRAL : COL_YELLOW)))
                .append(txt(" · med ", COL_DIM))
                .append(txt(fmt1(c.frameMedMs()) + "ms", colTextMs(c.frameMedMs(), 16.7f, 33.3f)));
        gg.drawString(font, fpsSub, x, heroY + 14, COL_MUTED, false);

        drawAreaSparkline(gg, x + w - SPARK_W, heroY, SPARK_W, SPARK_H,
                recentFramesMs, 16.7f, 35.0f, 16.7f, 33.3f);

        // 3-column mini-gauges: Frame | CPU | Heap
        int my = y + 40;
        int gap = 6;
        int c1W = Math.round((w - gap * 2) * 0.38f);
        int c2W = Math.round((w - gap * 2) * 0.25f);
        int c3W = w - gap * 2 - c1W - c2W;

        drawMiniGauge(gg, font, x, my, c1W,
                "Frame", fmt1(c.frameMedMs()) + "ms", colTextMs(c.frameMedMs(), 16.7f, 33.3f),
                clamp01(c.frameMedMs() / 33.3f), colorMs(c.frameMedMs(), 16.7f, 33.3f),
                clamp01(c.frameP95Ms() / 33.3f), withAlpha(colorMs(c.frameP95Ms(), 16.7f, 33.3f), 0x60),
                "p95 " + fmt1(c.frameP95Ms()), COL_DIM);

        String cpuStr = c.cpuProc10s() >= 0f ? Math.round(c.cpuProc10s()) + "%" : "--";
        String sysSub = c.cpuSys10s() >= 0f ? "sys " + Math.round(c.cpuSys10s()) + "%" : "proc";
        drawMiniGauge(gg, font, x + c1W + gap, my, c2W,
                "CPU", cpuStr, COL_NEUTRAL,
                c.cpuProc10s() >= 0f ? clamp01(c.cpuProc10s() / 100f) : 0f, CLIENT_ACCENT,
                c.cpuSys10s() >= 0f ? clamp01(c.cpuSys10s() / 100f) : 0f, 0x4494A3B8,
                sysSub, COL_DIM);

        float heapFrac = c.heapMaxMb() > 0 ? clamp01((float) c.heapUsedMb() / c.heapMaxMb()) : 0f;
        int heapPct = Math.round(heapFrac * 100f);
        int gcCol = c.gcTimeMs1m() < 200 ? COL_DIM : (c.gcTimeMs1m() < 800 ? COL_YELLOW : COL_RED);
        drawMiniGauge(gg, font, x + c1W + gap + c2W + gap, my, c3W,
                "RAM", fmtMem(c.heapUsedMb()), colTextPct(heapPct),
                heapFrac, colorPct(heapPct),
                0f, 0,
                heapPct + "% · " + c.gcCount1m() + "x GC", gcCol);
    }

    /** Footer strip inside the horizontal dock: either an automatic bottleneck callout or calm world+dims summary. */
    private static void drawDockFooter(GuiGraphics gg, Font font, int x, int y, int w,
                                       PerfSnapshotPayload srv, ClientPerfTracker.ClientStats cli, boolean expanded) {
        gg.fill(x + PAD_X, y - 2, x + w - PAD_X, y - 1, DIVIDER_COLOR);

        // Right side: subtle "Shift details" / "Shift less" key badge
        String hintLabel = expanded ? "less" : "details";
        int hintW = font.width(hintLabel);
        int kbdW = font.width("Shift") + 6;
        int hintRight = x + w - PAD_X;
        gg.drawString(font, txt(hintLabel, COL_DIM), hintRight - hintW, y + 2, COL_DIM, false);
        int kbdX = hintRight - hintW - 3 - kbdW;
        gg.fill(kbdX, y + 1, kbdX + kbdW, y + 10, 0x16FFFFFF);
        gg.drawString(font, txt("Shift", COL_LABEL), kbdX + 3, y + 2, COL_LABEL, false);

        int maxLeftW = kbdX - (x + PAD_X) - 8;
        Callout callout = detectBottleneck(srv, cli);
        if (callout != null) {
            String msg = trimToWidth(font, "! " + callout.text(), maxLeftW - 8);
            int pw = font.width(msg) + 6;
            gg.fill(x + PAD_X, y + 1, x + PAD_X + pw, y + 10, withAlpha(callout.color(), 0x24));
            gg.renderOutline(x + PAD_X, y + 1, pw, 9, withAlpha(callout.color(), 0x66));
            gg.drawString(font, txt(msg, callout.color()), x + PAD_X + 3, y + 2, callout.color(), false);
            return;
        }

        // Calm summary: chunks/entities + top 2 dimensions (or client view if server card is hidden)
        int cx = x + PAD_X;
        if (srv != null) {
            MutableComponent world = txt(fmtInt(srv.loadedChunks()), COL_NEUTRAL)
                    .append(txt(" ch · ", COL_MUTED))
                    .append(txt(fmtInt(srv.loadedEntities()), COL_NEUTRAL))
                    .append(txt(" ent", COL_MUTED));
            gg.drawString(font, world, cx, y + 2, COL_MUTED, false);
            cx += font.width(world) + 6;

            int shown = Math.min(srv.dims().size(), 2);
            if (shown > 0 && cx + 40 < x + PAD_X + maxLeftW) {
                gg.fill(cx, y + 2, cx + 1, y + 9, 0x28FFFFFF);
                cx += 6;
                for (int i = 0; i < shown; i++) {
                    var d = srv.dims().get(i);
                    int dotCol = d.mspt() >= 20f ? colorMs(d.mspt(), 20f, 35f) : COL_BLUE;
                    MutableComponent chip = txt(shortDimName(d.name()) + " ", COL_MUTED)
                            .append(txt(fmt1(d.mspt()) + "ms", colTextMs(d.mspt(), 20f, 35f)));
                    int chipW = 5 + font.width(chip);
                    if (cx + chipW > x + PAD_X + maxLeftW)
                        break;
                    gg.fill(cx, y + 4, cx + 3, y + 7, dotCol);
                    gg.drawString(font, chip, cx + 5, y + 2, COL_MUTED, false);
                    cx += chipW + 7;
                }
                int rest = Math.max(0, srv.totalDims() - shown);
                if (rest > 0 && cx + 22 < x + PAD_X + maxLeftW) {
                    gg.drawString(font, txt("+" + rest, COL_DIM), cx, y + 2, COL_DIM, false);
                }
            }
        } else if (cli != null) {
            MutableComponent view = txt("View ", COL_MUTED)
                    .append(txt(cli.renderDistance() + " ch", COL_NEUTRAL))
                    .append(txt(" · ", COL_DIM))
                    .append(txt(fmtInt(cli.clientEntities()), COL_NEUTRAL))
                    .append(txt(" ent · ", COL_MUTED))
                    .append(txt(cli.localServer() ? "Singleplayer" : "Multiplayer", COL_DIM));
            gg.drawString(font, view, cx, y + 2, COL_MUTED, false);
        }
    }

    private static void drawCornerFooter(GuiGraphics gg, Font font, int x, int y, int w,
                                         PerfSnapshotPayload srv, ClientPerfTracker.ClientStats cli, boolean expanded) {
        gg.fill(x + PAD_X, y, x + w - PAD_X, y + 1, DIVIDER_COLOR);
        int ty = y + 4;
        Callout callout = detectBottleneck(srv, cli);
        if (callout != null) {
            String msg = trimToWidth(font, "! " + callout.text(), w - PAD_X * 2 - 4);
            gg.drawString(font, txt(msg, callout.color()), x + PAD_X, ty, callout.color(), false);
            return;
        }
        if (srv != null) {
            MutableComponent left = txt(fmtInt(srv.loadedChunks()), COL_NEUTRAL)
                    .append(txt("ch · ", COL_MUTED))
                    .append(txt(fmtInt(srv.loadedEntities()), COL_NEUTRAL))
                    .append(txt("e", COL_MUTED));
            gg.drawString(font, left, x + PAD_X, ty, COL_MUTED, false);
        } else if (cli != null) {
            MutableComponent left = txt("View ", COL_MUTED)
                    .append(txt(cli.renderDistance() + "ch", COL_NEUTRAL));
            gg.drawString(font, left, x + PAD_X, ty, COL_MUTED, false);
        }
        Component hint = txt(expanded ? "Shift: less" : "Shift: dims", COL_DIM);
        gg.drawString(font, hint, x + w - PAD_X - font.width(hint), ty, COL_DIM, false);
    }

    private static int drawerHeight(PerfSnapshotPayload srv) {
        int dimRows = srv != null ? Math.min(srv.dims().size(), 4) : 0;
        return Math.max(48, 18 + dimRows * 10);
    }

    /** Expanded detail drawer shown above the dock while holding Shift + Tab. */
    private static void drawExpandedDrawer(GuiGraphics gg, Font font, int x, int y, int w, int h,
                                           PerfSnapshotPayload srv, ClientPerfTracker.ClientStats cli) {
        boolean dual = srv != null && cli != null && w >= DOCK_DUAL_W;
        if (dual) {
            int divX = x + HALF_W + VDIV_GAP / 2;
            drawDimList(gg, font, x + PAD_X, y + 6, HALF_W - PAD_X, srv);
            gg.fill(divX, y + 6, divX + 1, y + h - 5, DIVIDER_COLOR);
            drawDetailedBreakdown(gg, font, divX + VDIV_GAP / 2 + 1, y + 6, HALF_W - PAD_X, srv, cli);
        } else if (srv != null) {
            drawDimList(gg, font, x + PAD_X, y + 6, w - PAD_X * 2, srv);
        } else if (cli != null) {
            drawDetailedBreakdown(gg, font, x + PAD_X, y + 6, w - PAD_X * 2, null, cli);
        }
    }

    private static void drawDimList(GuiGraphics gg, Font font, int x, int y, int w, PerfSnapshotPayload s) {
        gg.drawString(font, txt("DIMENSIONS", COL_DIM), x, y, COL_DIM, false);
        int shown = Math.min(s.dims().size(), 4);
        int hidden = Math.max(0, s.totalDims() - shown);
        if (hidden > 0) {
            Component idleTxt = txt("+" + hidden + " idle", COL_DIM);
            gg.drawString(font, idleTxt, x + w - font.width(idleTxt), y, COL_DIM, false);
        }
        if (shown == 0) {
            gg.drawString(font, txt("No active dimensions", COL_DIM), x, y + 11, COL_DIM, false);
            return;
        }

        float maxDimMs = 5.0f;
        for (int i = 0; i < shown; i++) {
            maxDimMs = Math.max(maxDimMs, s.dims().get(i).mspt());
        }
        float barScale = Math.max(25.0f, maxDimMs);
        int barW = 46;
        int msColW = 34;
        int barX = x + w - msColW - barW - 4;
        int nameMaxW = barX - x - 4;

        int dy = y + 11;
        for (int i = 0; i < shown; i++) {
            var d = s.dims().get(i);
            String name = trimToWidth(font, formatDimName(d.name()), nameMaxW);
            gg.drawString(font, txt(name, COL_NEUTRAL), x, dy, COL_NEUTRAL, false);

            int barY = dy + 3;
            gg.fill(barX, barY, barX + barW, barY + 2, TRACK_BG);
            int fillW = Math.max(d.mspt() >= 0.05f ? 1 : 0, Math.round(clamp01(d.mspt() / barScale) * barW));
            int bCol = d.mspt() >= 20f ? colorMs(d.mspt(), 20f, 35f) : COL_BLUE;
            if (fillW > 0)
                gg.fill(barX, barY, barX + fillW, barY + 2, bCol);

            Component msTxt = txt(fmt1(d.mspt()) + "ms", colTextMs(d.mspt(), 20f, 35f));
            gg.drawString(font, msTxt, x + w - font.width(msTxt), dy, COL_NEUTRAL, false);
            dy += 10;
        }
    }

    private static void drawDetailedBreakdown(GuiGraphics gg, Font font, int x, int y, int w,
                                              PerfSnapshotPayload srv, ClientPerfTracker.ClientStats cli) {
        gg.drawString(font, txt("BREAKDOWN", COL_DIM), x, y, COL_DIM, false);
        Component sub = txt("10s / 1m", COL_DIM);
        gg.drawString(font, sub, x + w - font.width(sub), y, COL_DIM, false);

        int ry = y + 11;
        if (srv != null) {
            drawKvLine(gg, font, x, ry, w, "Srv min/max",
                    fmt1(srv.mspt10s()[0]) + "/" + fmt0(srv.mspt10s()[3]) + "ms",
                    colTextMs(srv.mspt10s()[3], 50f, 100f));
            ry += 10;
            drawKvLine(gg, font, x, ry, w, "Srv RAM / GC",
                    fmtMem(srv.heapUsedMb()) + "/" + fmtMem(srv.heapMaxMb())
                            + " · " + srv.gcCount1m() + "x " + srv.gcTimeMs1m() + "ms",
                    COL_NEUTRAL);
            ry += 10;
        }
        if (cli != null) {
            drawKvLine(gg, font, x, ry, w, "Cli min/max",
                    fmt1(cli.frameMinMs()) + "/" + fmt0(cli.frameMaxMs()) + "ms",
                    colTextMs(cli.frameMaxMs(), 33.3f, 66.7f));
            ry += 10;
            String right = fmtMem(cli.heapUsedMb()) + "/" + fmtMem(cli.heapMaxMb())
                    + (cli.gpuPercent() >= 0f ? " · GPU " + Math.round(cli.gpuPercent()) + "%" : " · " + cli.renderDistance() + "ch");
            drawKvLine(gg, font, x, ry, w, "Cli RAM", right, COL_NEUTRAL);
        }
    }

    private static void drawKvLine(GuiGraphics gg, Font font, int x, int y, int w,
                                   String key, String val, int valCol) {
        gg.drawString(font, txt(key, COL_MUTED), x, y, COL_MUTED, false);
        String trimmed = trimToWidth(font, val, Math.max(30, w - font.width(key) - 6));
        gg.drawString(font, txt(trimmed, valCol), x + w - font.width(trimmed), y, valCol, false);
    }

    private record Callout(String text, int color) {
    }

    /** Picks the single clearest bottleneck message when Server or Client is struggling, or null when healthy. */
    private static Callout detectBottleneck(PerfSnapshotPayload srv, ClientPerfTracker.ClientStats cli) {
        if (srv != null) {
            float tps = srv.tps()[0];
            float med = srv.mspt10s()[1];
            float p95 = srv.mspt10s()[2];
            int heapPct = srv.heapMaxMb() > 0 ? Math.round(srv.heapUsedMb() * 100f / srv.heapMaxMb()) : 0;
            boolean lagging = tps < 18.0f || med >= 50.0f;
            boolean spiking = tps < 19.5f || p95 >= 40.0f || srv.mspt10s()[3] >= 100.0f;
            if (lagging || spiking) {
                int col = lagging ? COL_RED : COL_YELLOW;
                List<String> parts = new ArrayList<>(2);
                if (!srv.dims().isEmpty() && srv.dims().get(0).mspt() >= 18f) {
                    var top = srv.dims().get(0);
                    parts.add(shortDimName(top.name()) + " " + fmt1(top.mspt()) + "ms");
                }
                if (heapPct >= 85 || srv.gcTimeMs1m() >= 800) {
                    parts.add("Srv RAM " + heapPct + "% (GC " + srv.gcTimeMs1m() + "ms)");
                } else if (srv.cpuProcess()[0] >= 85f) {
                    parts.add("Srv CPU " + Math.round(srv.cpuProcess()[0]) + "%");
                }
                if (parts.isEmpty()) {
                    parts.add("Tick max " + fmt0(srv.mspt10s()[3]) + "ms");
                }
                return new Callout(String.join(" · ", parts), col);
            }
        }
        if (cli != null) {
            int heapPct = cli.heapMaxMb() > 0 ? Math.round(cli.heapUsedMb() * 100f / cli.heapMaxMb()) : 0;
            if (cli.fps() > 0 && cli.fps() < 30) {
                String why = cli.gcTimeMs1m() >= 800
                        ? "Client GC " + cli.gcTimeMs1m() + "ms"
                        : heapPct >= 88
                        ? "Client RAM " + heapPct + "%"
                        : "Frame p95 " + fmt1(cli.frameP95Ms()) + "ms";
                return new Callout(why, COL_RED);
            }
            if (cli.gcTimeMs1m() >= 800 || heapPct >= 88) {
                return new Callout("Client RAM " + heapPct + "% · GC " + cli.gcTimeMs1m() + "ms", COL_YELLOW);
            }
        }
        return null;
    }

    /** Restyled Obsidian Glass Mini-HUD (when pinned without holding Tab). */
    private static void renderMiniHud(Minecraft mc, GuiGraphics gg, Font font) {
        PerfSnapshotPayload srv = ClientPerfTracker.serverSnapshot();
        ClientPerfTracker.ClientStats cli = ClientPerfTracker.clientStats();

        List<Component> lines = new ArrayList<>(2);
        if (srv != null) {
            float tps = srv.tps()[0];
            float med = srv.mspt10s()[1];
            float p95 = srv.mspt10s()[2];
            MutableComponent l1 = txt("SRV ", SERVER_ACCENT)
                    .append(txt(tps >= 19.95f ? "20.0" : fmt1(tps), colTextTps(tps)))
                    .append(txt(" TPS · ", COL_MUTED))
                    .append(txt(fmt1(med) + "ms", colTextMs(med, 40f, 50f)))
                    .append(txt(" (p95 ", COL_DIM))
                    .append(txt(fmt1(p95), colTextMs(p95, 40f, 50f)))
                    .append(txt(") · ", COL_DIM))
                    .append(formatMemShort(srv.heapUsedMb(), srv.heapMaxMb()));
            lines.add(l1);
        }

        MutableComponent l2 = txt("CLI ", CLIENT_ACCENT)
                .append(txt(cli.fps() + " FPS", cli.fps() >= 60 ? COL_NEUTRAL : (cli.fps() >= 30 ? COL_YELLOW : COL_RED)))
                .append(txt(" (1% ", COL_DIM))
                .append(txt(String.valueOf(cli.fpsOnePercentLow()), cli.fpsOnePercentLow() >= 30 ? COL_NEUTRAL : COL_YELLOW))
                .append(txt(") · ", COL_DIM))
                .append(txt(fmt1(cli.frameMedMs()) + "ms", colTextMs(cli.frameMedMs(), 16.7f, 33.3f)))
                .append(txt(" · ", COL_DIM))
                .append(formatMemShort(cli.heapUsedMb(), cli.heapMaxMb()));
        if (!cli.localServer() && cli.pingMs() >= 0) {
            l2.append(txt(" · ", COL_DIM))
                    .append(txt(cli.pingMs() + "ms", colorPing(cli.pingMs())));
        }
        lines.add(l2);

        float sf = scaleFactor(mc, Config.perfOverlayGuiScale());
        var pose = gg.pose();
        pose.pushPose();
        if (Math.abs(sf - 1.0f) > 0.001f) {
            pose.scale(sf, sf, 1.0f);
        }
        try {
            int maxW = 0;
            for (Component line : lines) {
                maxW = Math.max(maxW, font.width(line));
            }
            int x = 6;
            int y = 6;
            int w = maxW + PAD_X * 2;
            int h = lines.size() * 11 + 8;

            drawGlassShell(gg, x, y, w, h);
            int cy = y + 5;
            for (Component line : lines) {
                gg.drawString(font, line, x + PAD_X, cy, COL_NEUTRAL, false);
                cy += 11;
            }
        } finally {
            pose.popPose();
        }
    }

    /** Chamfered Obsidian Glass panel with subtle top bevel and hairline border. */
    public static void drawGlassShell(GuiGraphics gg, int x, int y, int w, int h) {
        if (w < 4 || h < 4)
            return;
        // Main gradient body (inset 1px top/bottom for crisp 1px rounded corners)
        gg.fillGradient(x + 1, y + 1, x + w - 1, y + h - 1, BG_TOP, BG_BOT);
        gg.fill(x + 1, y, x + w - 1, y + 1, BG_TOP);
        gg.fill(x + 1, y + h - 1, x + w - 1, y + h, BG_BOT);
        gg.fill(x, y + 1, x + 1, y + h - 1, BG_TOP);
        gg.fill(x + w - 1, y + 1, x + w, y + h - 1, BG_BOT);

        // Soft 1px hairline border (chamfered corners)
        gg.fill(x + 1, y, x + w - 1, y + 1, BORDER_OUTER);
        gg.fill(x + 1, y + h - 1, x + w - 1, y + h, BORDER_OUTER);
        gg.fill(x, y + 1, x + 1, y + h - 1, BORDER_OUTER);
        gg.fill(x + w - 1, y + 1, x + w, y + h - 1, BORDER_OUTER);

        // Subtle 1px top inner highlight bevel
        gg.fill(x + 2, y + 1, x + w - 2, y + 2, BORDER_TOP_HI);
    }

    private static void drawPill(GuiGraphics gg, Font font, int rightX, int y, String label, int col) {
        int tw = font.width(label);
        int pw = tw + 8;
        int ph = 11;
        int px = rightX - pw;
        gg.fill(px + 1, y, px + pw - 1, y + ph, withAlpha(col, 0x20));
        gg.fill(px, y + 1, px + 1, y + ph - 1, withAlpha(col, 0x20));
        gg.fill(px + pw - 1, y + 1, px + pw, y + ph - 1, withAlpha(col, 0x20));
        // Soft tinted outline
        int edge = withAlpha(col, 0x72);
        gg.fill(px + 1, y, px + pw - 1, y + 1, edge);
        gg.fill(px + 1, y + ph - 1, px + pw - 1, y + ph, edge);
        gg.fill(px, y + 1, px + 1, y + ph - 1, edge);
        gg.fill(px + pw - 1, y + 1, px + pw, y + ph - 1, edge);
        gg.drawString(font, txt(label, col), px + 4, y + 2, col, false);
    }

    private static void drawScaledString(GuiGraphics gg, Font font, String text, int x, int y, float scale, int col) {
        var pose = gg.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.scale(scale, scale, 1.0f);
        gg.drawString(font, text, 0, 0, col, false);
        pose.popPose();
    }

    /**
     * Smooth 1px-interpolated area wave sparkline with auto-scaled vertical range, subtle inset
     * background (no harsh border), connected ridge line, and optional budget hairline.
     */
    private static void drawAreaSparkline(GuiGraphics gg, int x, int y, int w, int h,
                                          float[] samples, float budgetMs, float maxScaleMs,
                                          float warnMs, float badMs) {
        // Soft inset well + subtle bottom baseline (no harsh box outline)
        gg.fill(x, y, x + w, y + h, 0x26000000);
        gg.fill(x, y + h - 1, x + w, y + h, 0x16FFFFFF);

        int innerX = x + 1;
        int innerY = y + 2;
        int innerW = w - 2;
        int innerH = h - 3;
        if (innerW <= 2 || innerH <= 2)
            return;

        if (samples == null || samples.length == 0)
            return;

        // Dynamic ceiling so healthy graphs breathe across 35-75% of the height instead of hugging the floor.
        float peak = 0f;
        for (float v : samples) {
            if (v > peak) peak = v;
        }
        float minFloor = budgetMs * 0.55f;
        float dynScale = Math.min(maxScaleMs, Math.max(minFloor, peak * 1.28f));

        // Subtle dashed budget line only when within visible scale (or near it)
        if (budgetMs <= dynScale) {
            int budgetY = innerY + innerH - Math.round(clamp01(budgetMs / dynScale) * innerH);
            for (int dx = 0; dx < innerW; dx += 4) {
                gg.fill(innerX + dx, budgetY, Math.min(innerX + innerW, innerX + dx + 2), budgetY + 1, 0x55F87171);
            }
        }

        int n = samples.length;
        int prevTopY = -1;
        int bottomY = innerY + innerH;

        for (int px = 0; px < innerW; px++) {
            float pos = n > 1 ? (px * (n - 1f)) / (innerW - 1f) : 0f;
            int i0 = Math.min(n - 1, (int) pos);
            int i1 = Math.min(n - 1, i0 + 1);
            float frac = pos - i0;
            float v = samples[i0] + (samples[i1] - samples[i0]) * frac;

            int bh = Math.max(1, Math.round(clamp01(v / dynScale) * (innerH - 1)));
            int topY = bottomY - bh;
            int col = colorMs(v, warnMs, badMs);
            int bx = innerX + px;

            // Smooth vertical area gradient under the wave
            if (topY + 1 < bottomY) {
                gg.fillGradient(bx, topY + 1, bx + 1, bottomY,
                        withAlpha(col, 0x3C), withAlpha(col, 0x05));
            }

            // Connected 1px ridge (bridges vertical jumps > 1px so there are no gaps)
            if (prevTopY >= 0 && Math.abs(topY - prevTopY) > 1) {
                int yLo = Math.min(topY, prevTopY);
                int yHi = Math.max(topY, prevTopY);
                gg.fill(bx, yLo, bx + 1, yHi + 1, withAlpha(col, 0xDD));
            } else {
                gg.fill(bx, topY, bx + 1, topY + 1, withAlpha(col, 0xEE));
            }
            prevTopY = topY;
        }
    }

    /** Compact mini-gauge cell: label + right-aligned value, 2px micro-bar (optional secondary), muted subtext. */
    private static void drawMiniGauge(GuiGraphics gg, Font font, int x, int y, int w,
                                      String label, String value, int valueCol,
                                      float primaryFrac, int primaryCol,
                                      float secondaryFrac, int secondaryCol,
                                      String subText, int subCol) {
        gg.drawString(font, txt(label, COL_MUTED), x, y, COL_MUTED, false);
        int vw = font.width(value);
        gg.drawString(font, txt(value, valueCol), x + w - vw, y, valueCol, false);

        int barY = y + 10;
        int barH = 2;
        gg.fill(x, barY, x + w, barY + barH, TRACK_BG);

        int secW = Math.round(clamp01(secondaryFrac) * w);
        if (secW > 0 && secondaryCol != 0) {
            gg.fill(x, barY, x + secW, barY + barH, secondaryCol);
        }
        int priW = Math.round(clamp01(primaryFrac) * w);
        if (priW > 0) {
            gg.fill(x, barY, x + priW, barY + barH, primaryCol);
        }

        if (subText != null && !subText.isEmpty()) {
            String sub = trimToWidth(font, subText, w);
            gg.drawString(font, txt(sub, subCol), x, y + 14, subCol, false);
        }
    }

    private static void drawScaleToast(GuiGraphics gg, Font font, int centerX, int y) {
        if (scaleToastText.isEmpty() || System.nanoTime() > scaleToastUntilNs)
            return;
        int tw = font.width(scaleToastText);
        int pw = tw + 10;
        int px = centerX - pw / 2;
        int py = Math.max(4, y);
        gg.fill(px + 1, py, px + pw - 1, py + 12, 0xE60D1017);
        gg.fill(px, py + 1, px + 1, py + 11, 0xE60D1017);
        gg.fill(px + pw - 1, py + 1, px + pw, py + 11, 0xE60D1017);
        gg.renderOutline(px, py, pw, 12, 0x4438BDF8);
        gg.drawString(font, txt(scaleToastText, COL_NEUTRAL), px + 5, py + 2, COL_NEUTRAL, false);
    }

    /** "Move: <key>" chip under the block when bound. */
    public static void drawMoveHint(GuiGraphics gg, Font font, int x, int y, int screenW) {
        var key = dev.watdafawx.foxstweaks.client.FoxsTweaksKeys.MOVE_PERF_OVERLAY;
        if (key.getKey().getValue() == com.mojang.blaze3d.platform.InputConstants.UNKNOWN.getValue())
            return;

        String k = key.getTranslatedKeyMessage().getString();
        String prefix = "Move ";
        int pw = font.width(prefix) + font.width(k) + 12;
        int px = clampCoord(x, 4, screenW - pw - 4);
        int py = y + 3;
        gg.fill(px, py, px + pw, py + 11, 0x880A0C12);
        gg.renderOutline(px, py, pw, 11, 0x16FFFFFF);
        gg.drawString(font, txt(prefix, COL_DIM), px + 4, py + 2, COL_DIM, false);
        int kx = px + 4 + font.width(prefix);
        int kw = font.width(k) + 4;
        gg.fill(kx, py + 1, kx + kw, py + 10, 0x18FFFFFF);
        gg.drawString(font, txt(k, COL_LABEL), kx + 2, py + 2, COL_LABEL, false);
    }

    // ---- Layout & coordinate helpers (also used by PerfOverlayScreen) ----

    public static boolean isHorizontalPlacement(String placement) {
        return "bottomCenter".equals(placement) || "topCenter".equals(placement);
    }

    /** Bottom clearance in virtual pixels so bottomCenter sits cleanly above hearts/armor/XP/hotbar. */
    public static int bottomClearanceVirtual(Minecraft mc, float scaleFactor) {
        boolean survival = mc.gameMode != null && mc.gameMode.canHurtPlayer();
        int realPx = survival ? 56 : 28;
        return Math.round(realPx / Math.max(0.25f, scaleFactor));
    }

    public static int previewWidth(String placement) {
        boolean srv = Config.perfOverlayServerCard();
        boolean cli = Config.perfOverlayClientCard();
        boolean dual = srv && cli;
        if (isHorizontalPlacement(placement))
            return dual ? DOCK_DUAL_W : DOCK_SINGLE_W;
        if ("flank".equals(placement))
            return dual ? FLANK_W * 2 + CARD_GAP : FLANK_W;
        return CORNER_W;
    }

    public static int previewHeight(String placement) {
        boolean srv = Config.perfOverlayServerCard();
        boolean cli = Config.perfOverlayClientCard();
        boolean dual = srv && cli;
        if (isHorizontalPlacement(placement))
            return DOCK_COMPACT_H;
        if ("flank".equals(placement))
            return FLANK_H;
        return (dual ? CORNER_SEC_H * 2 + 5 : CORNER_SEC_H + 2) + CORNER_FOOT_H;
    }

    public static int anchorX(String placement, int screenW, int blockW) {
        if (placement.endsWith("Left"))
            return 6;
        if (placement.endsWith("Right"))
            return screenW - blockW - 6;
        return (screenW - blockW) / 2;
    }

    public static int anchorY(String placement, int screenH, int blockH, int bottomMargin) {
        return placement.startsWith("bottom") ? screenH - blockH - bottomMargin : 6;
    }

    /** Legacy overload kept for callers passing default card width. */
    public static int anchorX(String placement, int screenW) {
        return anchorX(placement, screenW, previewWidth(placement));
    }

    /** Legacy overload kept for callers passing default margin. */
    public static int anchorY(String placement, int screenH, int totalH) {
        return anchorY(placement, screenH, totalH, 6);
    }

    public static int clampX(int x, int screenW) {
        return clampCoord(x, 4, screenW - CORNER_W - 4);
    }

    public static int cardWidth() {
        return CORNER_W;
    }

    public static int cardGap() {
        return CARD_GAP;
    }

    public static int clientCardHeight() {
        return DOCK_COMPACT_H;
    }

    private static void recordLastBlock(int vx, int vy, int vw, int vh, float sf) {
        lastBlockX = Math.round(vx * sf);
        lastBlockY = Math.round(vy * sf);
        lastBlockW = Math.round(vw * sf);
        lastBlockH = Math.round(vh * sf);
    }

    private static int clampCoord(int v, int min, int max) {
        if (max < min)
            return min;
        return Math.max(min, Math.min(v, max));
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    private static int withAlpha(int rgb, int alphaByte) {
        return (alphaByte << 24) | (rgb & 0x00FFFFFF);
    }

    private static String shortDimName(String raw) {
        String full = formatDimName(raw);
        if (full.endsWith(" World"))
            return full.substring(0, full.length() - 6);
        return full;
    }

    private static String formatDimName(String raw) {
        return switch (raw) {
            case "overworld" -> "Overworld";
            case "nether" -> "Nether";
            case "end" -> "The End";
            default -> {
                StringBuilder sb = new StringBuilder(raw.length());
                boolean cap = true;
                for (int i = 0; i < raw.length(); i++) {
                    char ch = raw.charAt(i);
                    if (ch == '_' || ch == '-' || ch == '/') {
                        sb.append(' ');
                        cap = true;
                    } else {
                        sb.append(cap ? Character.toUpperCase(ch) : ch);
                        cap = false;
                    }
                }
                yield sb.toString();
            }
        };
    }

    private static String trimToWidth(Font font, String s, int maxW) {
        if (font.width(s) <= maxW)
            return s;
        String ell = "..";
        int ellW = font.width(ell);
        int end = s.length();
        while (end > 1 && font.width(s.substring(0, end)) + ellW > maxW) {
            end--;
        }
        return s.substring(0, end) + ell;
    }

    private static Component formatMemShort(int usedMb, int maxMb) {
        int pct = maxMb > 0 ? Math.min(100, Math.round(usedMb * 100f / maxMb)) : 0;
        return txt(fmtMem(usedMb) + "/" + fmtMem(maxMb), colTextPct(pct));
    }

    private static String fmtMem(int mb) {
        if (mb >= 1024)
            return String.format(Locale.ROOT, "%.1fG", mb / 1024.0);
        return mb + "M";
    }

    private static String fmt1(float v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }

    private static String fmt0(float v) {
        return v >= 100f ? String.valueOf(Math.round(v)) : fmt1(v);
    }

    private static String fmtInt(int v) {
        return String.format(Locale.ROOT, "%,d", v);
    }

    private static int colTextTps(float tps) {
        return tps >= 19.5f ? COL_NEUTRAL : (tps >= 17.0f ? COL_YELLOW : COL_RED);
    }

    private static int colTextCpu(float pct) {
        return pct < 60f ? COL_NEUTRAL : (pct < 85f ? COL_YELLOW : COL_RED);
    }

    private static int colTextPct(int pct) {
        return pct < 70 ? COL_NEUTRAL : (pct < 85 ? COL_YELLOW : COL_RED);
    }

    private static int colTextMs(float ms, float warn, float bad) {
        return ms < warn ? COL_NEUTRAL : (ms < bad ? COL_YELLOW : COL_RED);
    }

    private static int colorCpu(float pct) {
        return pct < 60f ? COL_GREEN : (pct < 85f ? COL_YELLOW : COL_RED);
    }

    private static int colorPct(int pct) {
        return pct < 70 ? COL_GREEN : (pct < 85 ? COL_YELLOW : COL_RED);
    }

    private static int colorMs(float ms, float warn, float bad) {
        return ms < warn ? COL_GREEN : (ms < bad ? COL_YELLOW : COL_RED);
    }

    private static int colorPing(int ms) {
        return ms < 60 ? COL_GREEN : (ms < 150 ? COL_YELLOW : COL_RED);
    }

    private static MutableComponent txt(String s, int rgb) {
        return Component.literal(s).withStyle(st -> st.withColor(rgb & 0xFFFFFF));
    }
}
