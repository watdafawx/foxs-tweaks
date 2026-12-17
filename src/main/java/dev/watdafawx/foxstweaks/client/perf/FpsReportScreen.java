package dev.watdafawx.foxstweaks.client.perf;

import dev.watdafawx.foxstweaks.client.kit.KitPreferences;
import dev.watdafawx.foxstweaks.ClientConfig.SpawnWardThemeMode;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitScrollbar;
import dev.watdafawx.foxstweaks.client.kit.KitDisplayMenu;
import dev.watdafawx.foxstweaks.client.kit.KitScaleBinding;
import dev.watdafawx.foxstweaks.client.kit.KitScaled;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The full FPS hotspot report: every type (or every single thing) with what it costs, how much FPS it would
 * give back, where it is, and buttons to show it in the world, look at it, teleport next to it or copy its
 * coordinates. Opens from {@code /foxstweaks fps report}, the chat summary or {@code key.foxstweaks.open_fps_report}.
 *
 * <p>Two lists, same data: <b>By type</b> adds every instance of a block entity / entity type together (the
 * "212 drawers" view), <b>Individual</b> ranks single things. The game keeps running behind it so positions and
 * the in-world highlight stay live.
 */
public final class FpsReportScreen extends Screen implements KitScaled {
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen("fps_report", 660, 360);

    @Override
    public KitScaleBinding scaleBinding() {
        return SCALE;
    }

    private static final int ROW_H = 20;
    private static final int PAD = 8;

    private record Row(String label, String typeId, boolean group, double us, int count, double calls,
                       List<FpsProfiler.Hotspot> members) {
    }

    private int tab; // 0 = by type, 1 = individual
    private int selected;
    private int memberSel;
    private int scroll;
    private KitScrollbar listBar;

    private int left, top, bottom, panelW, listW, detailX, detailW, listTop, headerH;
    private int memberListTop = Integer.MAX_VALUE;

    private GuiKitTheme theme = KitPreferences.load();
    private KitButton showBtn, lookBtn, tpBtn, copyBtn, hideBtn, stopBtn, sparkBtn, typeTab, itemTab;
    private KitDisplayMenu display;

    public FpsReportScreen() {
        super(Component.literal("FPS Hotspot Report"));
    }

    private GuiKitTheme currentTheme() {
        return theme;
    }

    private void setThemeMode(SpawnWardThemeMode mode) {
        KitPreferences.saveMode(mode);
        theme = KitPreferences.load(mode);
    }

    @Override
    protected void init() {
        theme = KitPreferences.load();
        int w = Math.min(width - 20, 620);
        panelW = w;
        left = (width - w) / 2;
        top = 8;
        bottom = height - 8;
        listW = (int) (w * 0.52);
        detailX = left + listW + PAD;
        detailW = w - listW - PAD;
        headerH = 52;
        int tabY = top + headerH;
        listTop = tabY + 22;

        listBar = addWidget(new KitScrollbar(this::currentTheme, left + listW - KitScrollbar.SMALL_W, listTop + 1,
                Math.max(ROW_H, bottom - listTop) - 2, true, v -> scroll = v));

        typeTab = new KitButton(this::currentTheme, left, tabY, 76, 18, Component.literal("By type"), b -> setTab(0));
        typeTab.setTooltip(Tooltip.create(Component.literal(
                "Every instance of a type added together. Finds hundreds of cheap things.")));
        addRenderableWidget(typeTab);

        itemTab = new KitButton(this::currentTheme, left + 80, tabY, 76, 18, Component.literal("Individual"), b -> setTab(1));
        itemTab.setTooltip(Tooltip.create(Component.literal(
                "Single block entities / entities, most expensive first.")));
        addRenderableWidget(itemTab);

        display = new KitDisplayMenu(this, this::currentTheme, this::setThemeMode, SCALE);
        addRenderableWidget(display.trigger(left + w - 16, top + 2, 16));

        sparkBtn = new KitButton(this::currentTheme, left + w - 16 - 4 - 112, top + 2, 112, 16,
                Component.literal("Copy spark link"), b -> {
            String url = FpsProfiler.getSparkUrl();
            if (url != null)
                minecraft.keyboardHandler.setClipboard(url);
        });
        addRenderableWidget(sparkBtn);

        int bw = (detailW - 4) / 2;
        int y3 = bottom - 20;
        int y2 = y3 - 23;
        int y1 = y2 - 23;
        showBtn = new KitButton(this::currentTheme, detailX, y1, bw, 20, Component.literal("Show in world"), b -> showInWorld());
        showBtn.setTooltip(Tooltip.create(Component.literal(
                "Closes this screen and highlights it (every one of the type, or just this one).")));
        addRenderableWidget(showBtn);

        lookBtn = new KitButton(this::currentTheme, detailX + bw + 4, y1, bw, 20, Component.literal("Look at it"), b -> {
            FpsProfiler.Hotspot t = target();
            if (t != null) {
                FpsActions.look(t);
                onClose();
            }
        });
        lookBtn.setTooltip(Tooltip.create(Component.literal(
                "Turns your view toward the picked one. No permissions needed.")));
        addRenderableWidget(lookBtn);

        tpBtn = new KitButton(this::currentTheme, detailX, y2, bw, 20, Component.literal("Teleport next to it"), b -> {
            FpsProfiler.Hotspot t = target();
            if (t != null && FpsActions.teleport(t))
                onClose();
        });
        tpBtn.setTooltip(Tooltip.create(Component.literal(
                "Runs /tp to a free spot a few blocks from it, facing it. Needs op / cheats.")));
        addRenderableWidget(tpBtn);

        copyBtn = new KitButton(this::currentTheme, detailX + bw + 4, y2, bw, 20, Component.literal("Copy coordinates"), b -> {
            FpsProfiler.Hotspot t = target();
            if (t != null)
                FpsActions.copy(t);
        });
        addRenderableWidget(copyBtn);

        hideBtn = new KitButton(this::currentTheme, detailX, y3, bw, 20, Component.literal("Ignore this type"), b -> {
            Row r = row();
            if (r != null) {
                FpsProfiler.ignoreType(r.typeId());
                selected = 0;
                memberSel = 0;
            }
        });
        hideBtn.setTooltip(Tooltip.create(Component.literal(
                "Remove this type from every list and highlight until the next /foxstweaks fps clear.")));
        addRenderableWidget(hideBtn);

        stopBtn = new KitButton(this::currentTheme, detailX + bw + 4, y3, bw, 20, Component.literal("Stop highlighting"),
                b -> FpsProfiler.clearFocus());
        stopBtn.setTooltip(Tooltip.create(Component.literal(
                "Back to the normal top hotspots in the world.")));
        addRenderableWidget(stopBtn);
        updateButtons();
    }

    /** Dev check only: switch tab / pick a row without a mouse. */
    public void devSetTab(int t) {
        setTab(t);
    }

    public void devSelect(int index) {
        selected = index;
        memberSel = 0;
    }

    private void setTab(int t) {
        tab = t;
        selected = 0;
        memberSel = 0;
        scroll = 0;
    }

    // ---- Data ----

    private List<Row> rows() {
        List<Row> out = new ArrayList<>();
        if (tab == 0) {
            for (FpsProfiler.Group g : FpsProfiler.getGroups())
                out.add(new Row(g.label(), g.typeId(), true, g.microsPerFrame(), g.count(), g.callsPerFrame(), g.members()));
        } else {
            for (FpsProfiler.Hotspot h : FpsProfiler.getInstances())
                out.add(new Row(h.label(), h.typeId(), false, h.microsPerFrame(), 1, h.callsPerFrame(), List.of(h)));
        }
        return out;
    }

    private Row row() {
        List<Row> rows = rows();
        return selected >= 0 && selected < rows.size() ? rows.get(selected) : null;
    }

    private FpsProfiler.Hotspot target() {
        Row r = row();
        if (r == null || r.members().isEmpty())
            return null;
        return r.members().get(Mth.clamp(memberSel, 0, r.members().size() - 1));
    }

    private void showInWorld() {
        Row r = row();
        if (r == null)
            return;
        if (r.group())
            FpsProfiler.focusType(r.typeId());
        else
            FpsProfiler.focusItem(r.members().get(0));
        onClose();
    }

    private void updateButtons() {
        Row r = row();
        boolean has = r != null;
        showBtn.active = has;
        showBtn.setPrimary(has);
        lookBtn.active = has;
        copyBtn.active = has;
        hideBtn.active = has;
        tpBtn.active = has && FpsActions.canTeleport();
        stopBtn.active = FpsProfiler.getFocusItem() != null || FpsProfiler.getFocusType() != null;
        sparkBtn.active = FpsProfiler.getSparkUrl() != null;
        typeTab.active = tab != 0;
        typeTab.setSelected(tab == 0);
        itemTab.active = tab != 1;
        itemTab.setSelected(tab == 1);
    }

    @Override
    public void tick() {
        updateButtons();
    }

    // ---- Drawing ----

    @Override
    public void renderBackground(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        // A light tint, not vanilla's blur: the highlights in the world stay visible behind the report.
        gg.fill(0, 0, width, height, 0x66000000);
        theme.drawPanel(gg, left - 8, top - 4, panelW + 16, bottom - top + 8);
        theme.drawDivider(gg, left, top + headerH - 4, panelW);
        theme.drawVerticalDivider(gg, left + listW + 3, top + headerH, bottom - (top + headerH));
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        super.render(gg, mouseX, mouseY, partialTick);

        drawHeader(gg);

        List<Row> rows = rows();
        int listH = Math.max(ROW_H, bottom - listTop);
        int visible = Math.max(1, listH / ROW_H);
        scroll = Mth.clamp(scroll, 0, Math.max(0, rows.size() - visible));
        selected = Mth.clamp(selected, 0, Math.max(0, rows.size() - 1));

        // active tab underline
        int tabAccent = theme.dark ? 0xFF7CC0F5 : 0xFF1D62A8;
        gg.fill(left + (tab == 0 ? 0 : 80), top + headerH + 19, left + (tab == 0 ? 76 : 156), top + headerH + 21, tabAccent);

        // Recessed list well
        theme.drawInsetFrame(gg, left, listTop, listW, listH, theme.wellBg);

        if (rows.isEmpty()) {
            gg.drawString(font, FpsProfiler.sampling ? "Scanning..." : "Nothing heavy found.", left + 5, listTop + 5,
                    GuiKitTheme.ensureContrast(theme.rowMuted, theme.wellBg, 4.7), false);
        }

        double maxUs = rows.isEmpty() ? 1.0 : Math.max(1.0, rows.get(0).us());
        boolean hasScroll = rows.size() > visible;
        int rowW = listW - (hasScroll ? 8 : 2);
        gg.enableScissor(left + 1, listTop + 1, left + listW - 1, listTop + listH - 1);
        for (int i = 0; i < visible && scroll + i < rows.size(); i++) {
            int idx = scroll + i;
            Row r = rows.get(idx);
            int y = listTop + i * ROW_H;
            boolean sel = idx == selected;
            boolean hover = mouseX >= left && mouseX < left + listW && mouseY >= y && mouseY < y + ROW_H;
            int rowBg = sel ? theme.rowSelBg : hover ? theme.rowHoverBg : (i % 2 == 1 ? theme.rowBg : theme.wellBg);
            gg.fill(left + 1, y, left + 1 + rowW, y + ROW_H - 1, rowBg);
            if (sel)
                gg.renderOutline(left + 1, y, rowW, ROW_H - 1, theme.rowSelBorder);

            int barW = (int) ((rowW - 4) * Math.min(1.0, r.us() / maxUs));
            gg.fill(left + 2, y + ROW_H - 4, left + rowW - 2, y + ROW_H - 2, 0xFF0D1018);
            gg.fill(left + 2, y + ROW_H - 4, left + 2 + barW, y + ROW_H - 2, FpsProfiler.heatArgb(r.us()));

            String right = rightText(r.us());
            int rw = font.width(right);
            int rankCol = GuiKitTheme.ensureContrast(theme.rowMuted, rowBg, 4.5);
            int nameCol = GuiKitTheme.ensureContrast(theme.rowText, rowBg, 5.5);
            int heatCol = GuiKitTheme.ensureContrast(FpsProfiler.heatArgb(r.us()), rowBg, 4.7);
            gg.drawString(font, String.valueOf(idx + 1), left + 4, y + 4, rankCol, false);
            String name = r.group() && r.count() > 1 ? r.label() + "  x" + r.count() : r.label();
            if (!r.group() && !r.members().isEmpty())
                name += "  " + FpsActions.coords(r.members().get(0));
            gg.drawString(font, font.plainSubstrByWidth(name, Math.max(12, rowW - rw - 34)), left + 22, y + 4, nameCol, false);
            gg.drawString(font, right, left + rowW - rw - 2, y + 4, heatCol, false);
        }
        gg.disableScissor();

        listBar.visible = hasScroll;
        if (hasScroll) {
            listBar.setRange(0, rows.size() - visible, 2);
            listBar.setValue(scroll);
            listBar.render(gg, mouseX, mouseY, 0f);
        }

        drawDetail(gg, mouseX, mouseY);
    }

    private static String rightText(double us) {
        return FpsProfiler.frameMicros() > 0.0
                ? String.format(Locale.ROOT, "%.1f%%  %.0f µs", FpsProfiler.share(us) * 100.0, us)
                : String.format(Locale.ROOT, "%.0f µs", us);
    }

    private void drawHeader(GuiGraphics gg) {
        int x = left;
        int y = top + 2;
        gg.drawString(font, FpsProfiler.sampling ? "FPS Hotspot Report  (still scanning...)" : "FPS Hotspot Report",
                x, y, theme.text, false);
        y += 12;
        double fm = FpsProfiler.frameMicros();
        String stats = fm > 0
                ? String.format(Locale.ROOT, "%d frames in %.1fs  ·  avg frame %.1f ms (%.0f FPS)",
                        FpsProfiler.getFrameCount(), FpsProfiler.getScanSeconds(), fm / 1000.0, 1_000_000.0 / fm)
                : String.format(Locale.ROOT, "%d frames in %.1fs", FpsProfiler.getFrameCount(), FpsProfiler.getScanSeconds());
        double you = FpsProfiler.playerMicros();
        if (you >= 1.0) {
            stats += String.format(Locale.ROOT, "  ·  you: %.2f ms%s", you / 1000.0,
                    fm > 0 ? String.format(Locale.ROOT, " (%.1f%%)", FpsProfiler.share(you) * 100.0) : "");
        }
        gg.drawString(font, font.plainSubstrByWidth(stats, panelW - 138), x, y, theme.text, false);
        y += 12;
        gg.drawWordWrap(font, Component.literal(
                        "Each number is the time spent drawing that thing, per frame (µs = millionths of a second; "
                                + "self time only). % is its share of the average frame. Shader packs draw things "
                                + "again for shadows, and that cost counts."),
                x, y, panelW - 4, theme.muted);
    }

    private void drawDetail(GuiGraphics gg, int mouseX, int mouseY) {
        int x = detailX;
        int y = top + headerH + 4;
        memberListTop = Integer.MAX_VALUE;

        Row r = row();
        if (r == null) {
            gg.drawString(font, "Pick something on the left.", x, y, theme.muted, false);
            return;
        }

        int heat = GuiKitTheme.ensureContrast(FpsProfiler.heatArgb(r.us()), theme.panelBg, 4.7);
        gg.drawString(font, font.plainSubstrByWidth(r.label(), detailW), x, y, heat, false);
        y += 11;
        gg.drawString(font, font.plainSubstrByWidth(r.typeId() + "  ·  " + FpsProfiler.modName(r.typeId()), detailW),
                x, y, theme.muted, false);
        y += 14;

        gg.drawString(font, String.format(Locale.ROOT, "%.2f ms per frame", r.us() / 1000.0), x, y, heat, false);
        y += 11;
        if (FpsProfiler.frameMicros() > 0.0) {
            gg.drawString(font, String.format(Locale.ROOT, "%.1f%% of the average frame", FpsProfiler.share(r.us()) * 100.0),
                    x, y, theme.text, false);
            y += 11;
            double fm = FpsProfiler.frameMicros();
            double gain = FpsProfiler.fpsGain(r.us());
            if (gain > 0.0) {
                gg.drawString(font, String.format(Locale.ROOT, "If it cost nothing: %.0f → %.0f FPS  (+%.0f)",
                        1_000_000.0 / fm, 1_000_000.0 / (fm - r.us()), gain), x, y, theme.accentGreen, false);
                y += 11;
            }
        }
        y += 3;

        if (r.group()) {
            gg.drawString(font, String.format(Locale.ROOT, "%d loaded  ·  %.0f µs each  ·  %.0f draws/frame",
                    r.count(), r.us() / Math.max(1, r.count()), r.calls()), x, y, theme.text, false);
            y += 15;

            gg.drawString(font, "Hottest ones (click to pick):", x, y, theme.muted, false);
            y += 12;
            memberListTop = y;
            int shown = Math.min(7, r.members().size());
            int wellH = Math.max(14, shown * 11 + 2);
            theme.drawInsetFrame(gg, x, y - 1, detailW, wellH, theme.wellBg);
            for (int i = 0; i < shown; i++) {
                FpsProfiler.Hotspot h = r.members().get(i);
                boolean sel = i == Mth.clamp(memberSel, 0, r.members().size() - 1);
                boolean hover = mouseX >= x && mouseX < x + detailW && mouseY >= y && mouseY < y + 11;
                int rowBg = sel ? theme.rowSelBg : hover ? theme.rowHoverBg : (i % 2 == 1 ? theme.rowBg : theme.wellBg);
                gg.fill(x + 1, y, x + detailW - 1, y + 11, rowBg);
                if (sel)
                    gg.renderOutline(x + 1, y, detailW - 2, 11, theme.rowSelBorder);
                double dist = FpsActions.distance(h);
                String line = String.format(Locale.ROOT, "%.0f µs  %s  %s %s", h.microsPerFrame(), FpsActions.coords(h),
                        dist >= 0 ? String.format(Locale.ROOT, "%.0fm", dist) : "", FpsActions.arrow(h));
                gg.drawString(font, font.plainSubstrByWidth(line, detailW - 6), x + 3, y + 2,
                        GuiKitTheme.ensureContrast(theme.rowText, rowBg, 5.5), false);
                y += 11;
            }
            if (r.count() > shown) {
                gg.drawString(font, "+" + (r.count() - shown) + " more", x, y + 3, theme.muted, false);
            }
        } else {
            FpsProfiler.Hotspot h = r.members().get(0);
            gg.drawString(font, String.format(Locale.ROOT, "%.0f draws per frame", r.calls()), x, y, theme.text, false);
            y += 11;
            double dist = FpsActions.distance(h);
            gg.drawString(font, "At " + FpsActions.coords(h) + (dist >= 0
                            ? String.format(Locale.ROOT, "  ·  %.0f blocks %s", dist, FpsActions.arrow(h)) : ""),
                    x, y, theme.text, false);
        }
    }

    // ---- Input ----

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button))
            return true;

        // list rows
        if (mouseX >= left && mouseX < left + listW && mouseY >= listTop && mouseY < bottom) {
            int idx = scroll + (int) ((mouseY - listTop) / ROW_H);
            if (idx >= 0 && idx < rows().size()) {
                selected = idx;
                memberSel = 0;
                return true;
            }
        }

        // hottest-ones list in the detail panel
        Row r = row();
        if (r != null && r.group() && mouseX >= detailX && mouseX < detailX + detailW && mouseY >= memberListTop) {
            int i = (int) ((mouseY - memberListTop) / 11);
            if (i >= 0 && i < Math.min(7, r.members().size())) {
                memberSel = i;
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (mouseX >= left && mouseX < left + listW) {
            scroll -= (int) Math.signum(scrollY) * 2;
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
