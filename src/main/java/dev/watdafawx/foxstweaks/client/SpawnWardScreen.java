package dev.watdafawx.foxstweaks.client;

import java.util.Locale;
import java.util.function.BooleanSupplier;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.ClientConfig.SpawnWardThemeMode;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.spawnward.OpenSpawnWardPayload;
import dev.watdafawx.foxstweaks.spawnward.SpawnWardAccess;
import dev.watdafawx.foxstweaks.spawnward.SpawnWardBoxesPayload;
import dev.watdafawx.foxstweaks.spawnward.UpdateSpawnWardPayload;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The Spawn Ward's screen: two switches (the Mega Torch half and the Dread Lamp half), two corners of a box in X and Z
 * with an in-world block picker, a height range, a "radius around the block" shortcut, access control, a top-down
 * preview and a quick light/dark toggle.
 *
 * <p>Nothing is sent until Apply or Done; the server re-checks everything and clamps the corners to its configured range.
 * While it is open (and while picking a corner in the world) the box is drawn live via {@link SpawnWardOutline}, and the
 * screen draws no blur so the world behind it stays sharp. All edits live in {@link Draft} so resizing the window or
 * returning from {@link SpawnWardPicker} preserves every typed value.
 */
public class SpawnWardScreen extends Screen {
    private static final int PANEL_W = 344;
    private static final int PANEL_H = 238;
    private static final int PREVIEW = 76;
    private static final int GOLD = 0xFFFFC933;
    private static final int MAX_SCALE = 6;
    private static final ResourceLocation THEME_ICONS = ResourceLocation.fromNamespaceAndPath(
            FoxsTweaks.MODID, "textures/gui/spawn_ward_theme_icons.png");

    /** Mutable working state that survives {@link #init()} rebuilds and in-world corner picking. */
    static final class Draft {
        final OpenSpawnWardPayload start;
        boolean mega;
        boolean dread;
        SpawnWardAccess access;
        String ax;
        String az;
        String bx;
        String bz;
        String y1;
        String y2;
        String radius;

        Draft(OpenSpawnWardPayload p) {
            this.start = p;
            this.mega = p.mega();
            this.dread = p.dread();
            this.access = SpawnWardAccess.of(p.access());
            this.ax = String.valueOf(p.minX());
            this.az = String.valueOf(p.minZ());
            this.bx = String.valueOf(p.maxX());
            this.bz = String.valueOf(p.maxZ());
            this.y1 = String.valueOf(p.minY());
            this.y2 = String.valueOf(p.maxY());
            this.radius = "64";
        }

        int clampXZ(int value, int centre) {
            int maxRange = start.maxRange();
            return Math.max(centre - maxRange, Math.min(centre + maxRange, value));
        }

        int clampY(int value) {
            return Math.max(start.worldMinY(), Math.min(start.worldMaxY(), value));
        }

        static int parse(String raw, int fallback) {
            try {
                return Integer.parseInt(raw.trim());
            } catch (NumberFormatException e) {
                return fallback;
            }
        }

        int[] box() {
            return boxWithCorner(-1, null);
        }

        int[] boxWithCorner(int overrideCorner, @Nullable BlockPos overridePos) {
            BlockPos pos = start.pos();
            int x1 = clampXZ(overrideCorner == 0 && overridePos != null ? overridePos.getX() : parse(ax, start.minX()), pos.getX());
            int z1 = clampXZ(overrideCorner == 0 && overridePos != null ? overridePos.getZ() : parse(az, start.minZ()), pos.getZ());
            int x2 = clampXZ(overrideCorner == 1 && overridePos != null ? overridePos.getX() : parse(bx, start.maxX()), pos.getX());
            int z2 = clampXZ(overrideCorner == 1 && overridePos != null ? overridePos.getZ() : parse(bz, start.maxZ()), pos.getZ());
            int ya = clampY(parse(y1, start.minY()));
            int yb = clampY(parse(y2, start.maxY()));
            return new int[] {Math.min(x1, x2), Math.max(x1, x2), Math.min(ya, yb), Math.max(ya, yb), Math.min(z1, z2), Math.max(z1, z2)};
        }
    }

    private final Draft draft;
    private final BlockPos pos;
    private final int maxRange;
    private final int worldMinY;
    private final int worldMaxY;
    private final boolean canEdit;
    private final String ownerName;
    private final boolean canChangeAccess;
    private final boolean teamsAvailable;

    private SpawnWardTheme theme = SpawnWardTheme.load();
    private boolean enteringPick;

    private WardToggleButton megaBtn;
    private WardToggleButton dreadBtn;
    private WardButton accessBtn;
    private WardToggleButton showBtn;
    private ThemeToggleButton themeBtn;
    private WardButton scaleBtn;

    private WardEditBox ax;
    private WardEditBox az;
    private WardEditBox bx;
    private WardEditBox bz;
    private WardEditBox y1;
    private WardEditBox y2;
    private WardEditBox radius;

    private int left;
    private int top;

    public SpawnWardScreen(OpenSpawnWardPayload p) {
        this(new Draft(p));
    }

    SpawnWardScreen(Draft draft) {
        super(Component.translatable(key(draft.start.rain(), "title")));
        this.draft = draft;
        OpenSpawnWardPayload p = draft.start;
        this.pos = p.pos();
        this.maxRange = p.maxRange();
        this.worldMinY = p.worldMinY();
        this.worldMaxY = p.worldMaxY();
        this.canEdit = p.canEdit();
        this.ownerName = p.ownerName();
        this.canChangeAccess = p.canChangeAccess();
        this.teamsAvailable = p.teamsAvailable();
    }

    /** Texts that differ between the Spawn Ward and the Rain Shield (the same screen serves both). */
    private static String key(boolean rain, String suffix) {
        return "screen.foxstweaks." + (rain ? "rain_shield." : "spawn_ward.") + suffix;
    }

    private String k(String suffix) {
        return key(draft.start.rain(), suffix);
    }

    public static void open(OpenSpawnWardPayload payload) {
        Minecraft.getInstance().setScreen(new SpawnWardScreen(payload));
    }

    /** Diagnostic for the dev check: active skin, mode and WCAG contrast numbers. */
    public String debugThemeSummary() {
        return theme.contrastSummary();
    }

    public SpawnWardThemeMode debugThemeMode() {
        return theme.mode;
    }

    public boolean debugThemeIsDark() {
        return theme.dark;
    }

    static int savedGuiScale() {
        return ClientConfig.SPEC.isLoaded() ? ClientConfig.SPAWN_WARD_GUI_SCALE.get() : 0;
    }

    private static void saveGuiScale(int scale) {
        if (ClientConfig.SPEC.isLoaded()) {
            ClientConfig.SPAWN_WARD_GUI_SCALE.set(scale);
            ClientConfig.SPAWN_WARD_GUI_SCALE.save();
        }
    }

    @Override
    protected void init() {
        left = (width - PANEL_W) / 2;
        top = (height - PANEL_H) / 2;
        theme = SpawnWardTheme.load();
        enteringPick = false;

        int half = 158;
        megaBtn = addRenderableWidget(new WardToggleButton(
                left + 10, top + 33, half, 18,
                Component.translatable(k("mega_short")),
                () -> draft.mega,
                b -> {
                    draft.mega = !draft.mega;
                    b.setMessage(megaLabel());
                }));
        megaBtn.setMessage(megaLabel());
        megaBtn.setTooltip(Tooltip.create(Component.translatable(k("mega_tip"))));

        dreadBtn = addRenderableWidget(new WardToggleButton(
                left + 176, top + 33, half, 18,
                Component.translatable(k("dread_short")),
                () -> draft.dread,
                b -> {
                    draft.dread = !draft.dread;
                    b.setMessage(dreadLabel());
                }));
        dreadBtn.setMessage(dreadLabel());
        dreadBtn.setTooltip(Tooltip.create(Component.translatable(k("dread_tip"))));

        ax = field(left + 70, top + 64, draft.ax, "screen.foxstweaks.spawn_ward.coord_x_tip", v -> draft.ax = v);
        az = field(left + 136, top + 64, draft.az, "screen.foxstweaks.spawn_ward.coord_z_tip", v -> draft.az = v);
        bx = field(left + 70, top + 85, draft.bx, "screen.foxstweaks.spawn_ward.coord_x_tip", v -> draft.bx = v);
        bz = field(left + 136, top + 85, draft.bz, "screen.foxstweaks.spawn_ward.coord_z_tip", v -> draft.bz = v);
        y1 = field(left + 70, top + 106, draft.y1, "screen.foxstweaks.spawn_ward.coord_y_tip", v -> draft.y1 = v);
        y2 = field(left + 136, top + 106, draft.y2, "screen.foxstweaks.spawn_ward.coord_y_tip", v -> draft.y2 = v);
        radius = field(left + 70, top + 127, draft.radius, "screen.foxstweaks.spawn_ward.radius_tip", v -> draft.radius = v);

        WardButton pickA = addRenderableWidget(new WardButton(
                left + 192, top + 63, 54, 18,
                Component.translatable("screen.foxstweaks.spawn_ward.pick"), true,
                b -> onPickButton(0)));
        pickA.setTooltip(Tooltip.create(Component.translatable("screen.foxstweaks.spawn_ward.pick_tip",
                Component.translatable("screen.foxstweaks.spawn_ward.corner_a"))));

        WardButton pickB = addRenderableWidget(new WardButton(
                left + 192, top + 84, 54, 18,
                Component.translatable("screen.foxstweaks.spawn_ward.pick"), true,
                b -> onPickButton(1)));
        pickB.setTooltip(Tooltip.create(Component.translatable("screen.foxstweaks.spawn_ward.pick_tip",
                Component.translatable("screen.foxstweaks.spawn_ward.corner_b"))));

        WardButton full = addRenderableWidget(new WardButton(
                left + 192, top + 105, 54, 18,
                Component.translatable("screen.foxstweaks.spawn_ward.full_height"), false,
                b -> {
                    y1.setValue(String.valueOf(worldMinY));
                    y2.setValue(String.valueOf(worldMaxY));
                }));
        full.setTooltip(Tooltip.create(Component.translatable("screen.foxstweaks.spawn_ward.full_height_tip")));

        WardButton centre = addRenderableWidget(new WardButton(
                left + 128, top + 126, 118, 18,
                Component.translatable("screen.foxstweaks.spawn_ward.centre"), false,
                b -> centreOnBlock()));
        centre.setTooltip(Tooltip.create(Component.translatable("screen.foxstweaks.spawn_ward.centre_tip")));

        accessBtn = addRenderableWidget(new WardValueButton(
                left + 10, top + 159, half, 18,
                Component.translatable("screen.foxstweaks.spawn_ward.access_short"),
                this::accessValueLabel,
                b -> {
                    draft.access = draft.access.next(teamsAvailable);
                    b.setMessage(accessLabel());
                }));
        accessBtn.setMessage(accessLabel());
        accessBtn.setTooltip(Tooltip.create(Component.translatable("screen.foxstweaks.spawn_ward.access_tip")));
        accessBtn.active = canEdit && canChangeAccess;

        showBtn = addRenderableWidget(new WardToggleButton(
                left + 176, top + 159, half, 18,
                Component.translatable("screen.foxstweaks.spawn_ward.show_short"),
                () -> SpawnWardOutline.isPinned(pos),
                b -> {
                    SpawnWardOutline.setPinned(pos, !SpawnWardOutline.isPinned(pos));
                    b.setMessage(showLabel());
                }));
        showBtn.setMessage(showLabel());
        showBtn.setTooltip(Tooltip.create(Component.translatable("screen.foxstweaks.spawn_ward.show_tip")));

        WardButton apply = addRenderableWidget(new WardButton(
                left + 10, top + PANEL_H - 25, 96, 18,
                Component.translatable("screen.foxstweaks.spawn_ward.apply"), false,
                b -> send()));
        apply.setTooltip(Tooltip.create(Component.translatable("screen.foxstweaks.spawn_ward.apply_tip")));

        WardButton done = addRenderableWidget(new WardButton(
                left + PANEL_W - 10 - 96, top + PANEL_H - 25, 96, 18,
                Component.translatable("gui.done"), false,
                b -> {
                    send();
                    onClose();
                }));
        done.setTooltip(Tooltip.create(Component.translatable(canEdit
                ? "screen.foxstweaks.spawn_ward.done_tip"
                : "screen.foxstweaks.spawn_ward.done_readonly_tip")));

        // Placed last in widget order so indices 0..9 stay stable for automated checks; drawn in top-right inside panel.
        themeBtn = addRenderableWidget(new ThemeToggleButton(left + PANEL_W - 10 - 16, top + 7, 16, 16, b -> cycleTheme()));
        scaleBtn = addRenderableWidget(new WardButton(
                left + PANEL_W - 10 - 16 - 4 - 62, top + 7, 62, 16,
                scaleLabel(), false,
                b -> cycleGuiScale()));
        scaleBtn.setTooltip(Tooltip.create(Component.translatable("screen.foxstweaks.spawn_ward.scale.tip")));
        refreshThemeWidgets();

        if (!canEdit) {
            for (AbstractWidget w : new AbstractWidget[] {megaBtn, dreadBtn, ax, az, bx, bz, y1, y2, radius,
                    pickA, pickB, full, centre, apply}) {
                w.active = false;
                if (w instanceof EditBox eb)
                    eb.setEditable(false);
            }
        }
    }

    private WardEditBox field(int x, int y, String value, String tipKey, java.util.function.Consumer<String> onChange) {
        WardEditBox box = new WardEditBox(font, x, y, 50, 16);
        box.setMaxLength(8);
        box.setFilter(s -> s.matches("-?\\d{0,7}"));
        box.setValue(value);
        box.setResponder(onChange);
        box.setTooltip(Tooltip.create(Component.translatable(tipKey)));
        return addRenderableWidget(box);
    }

    private void onPickButton(int corner) {
        if (!canEdit)
            return;
        if (Screen.hasShiftDown()) {
            BlockPos p = playerPos();
            if (corner == 0) {
                ax.setValue(String.valueOf(p.getX()));
                az.setValue(String.valueOf(p.getZ()));
            } else {
                bx.setValue(String.valueOf(p.getX()));
                bz.setValue(String.valueOf(p.getZ()));
            }
            return;
        }
        enteringPick = true;
        SpawnWardPicker.begin(draft, corner);
    }

    private void cycleTheme() {
        SpawnWardThemeMode next = theme.nextMode();
        SpawnWardTheme.saveMode(next);
        theme = SpawnWardTheme.load(next);
        refreshThemeWidgets();
    }

    private void cycleGuiScale() {
        int cur = savedGuiScale();
        int max = Math.min(MAX_SCALE, HologramEditorScale.windowMax());
        // Order: Game (0) -> Auto (-1) -> 1 -> 2 -> ... -> max -> Game (0)
        int next;
        if (Screen.hasShiftDown()) {
            if (cur == 0)
                next = max;
            else if (cur == HologramEditorScale.AUTO)
                next = 0;
            else if (cur == 1)
                next = HologramEditorScale.AUTO;
            else
                next = cur - 1;
        } else {
            if (cur == 0)
                next = HologramEditorScale.AUTO;
            else if (cur == HologramEditorScale.AUTO)
                next = 1;
            else if (cur >= max)
                next = 0;
            else
                next = cur + 1;
        }
        saveGuiScale(next);
        HologramEditorScale.apply();
        if (scaleBtn != null)
            scaleBtn.setMessage(scaleLabel());
    }

    private Component scaleLabel() {
        int s = savedGuiScale();
        if (s == HologramEditorScale.AUTO)
            return Component.translatable("screen.foxstweaks.spawn_ward.scale.auto", HologramEditorScale.spawnWardAuto());
        if (s == 0)
            return Component.translatable("screen.foxstweaks.spawn_ward.scale.game");
        return Component.translatable("screen.foxstweaks.spawn_ward.scale.fixed", s);
    }

    private void refreshThemeWidgets() {
        for (WardEditBox box : new WardEditBox[] {ax, az, bx, bz, y1, y2, radius}) {
            if (box != null)
                box.applyTheme(theme);
        }
        if (themeBtn != null)
            themeBtn.updateTooltip();
    }

    private BlockPos playerPos() {
        var player = Minecraft.getInstance().player;
        return player == null ? pos : player.blockPosition();
    }

    /** A cube of the typed radius around the block, like TorchMaster's own torches. */
    private void centreOnBlock() {
        int r = Math.max(1, Math.min(maxRange, Draft.parse(radius.getValue(), 64)));
        radius.setValue(String.valueOf(r));
        ax.setValue(String.valueOf(pos.getX() - r));
        az.setValue(String.valueOf(pos.getZ() - r));
        bx.setValue(String.valueOf(pos.getX() + r));
        bz.setValue(String.valueOf(pos.getZ() + r));
        y1.setValue(String.valueOf(draft.clampY(pos.getY() - r)));
        y2.setValue(String.valueOf(draft.clampY(pos.getY() + r)));
    }

    private void send() {
        if (!canEdit)
            return;
        int[] b = draft.box();
        PacketDistributor.sendToServer(new UpdateSpawnWardPayload(pos, draft.mega, draft.dread,
                b[0], b[1], b[2], b[3], b[4], b[5], draft.access.ordinal(), draft.start.rain()));
        SpawnWardOutline.requestNow();
    }

    private Component accessLabel() {
        return Component.translatable("screen.foxstweaks.spawn_ward.access", accessValueLabel());
    }

    private Component accessValueLabel() {
        return Component.translatable("screen.foxstweaks.spawn_ward.access." + draft.access.name().toLowerCase(Locale.ROOT));
    }

    private Component showLabel() {
        return Component.translatable("screen.foxstweaks.spawn_ward.show", onOffText(SpawnWardOutline.isPinned(pos)));
    }

    private Component megaLabel() {
        return Component.translatable(k("mega"), onOffText(draft.mega));
    }

    private Component dreadLabel() {
        return Component.translatable(k("dread"), onOffText(draft.dread));
    }

    private static Component onOffText(boolean on) {
        return Component.translatable(on ? "screen.foxstweaks.spawn_ward.on" : "screen.foxstweaks.spawn_ward.off");
    }

    @Override
    public void tick() {
        int[] b = draft.box();
        SpawnWardOutline.setLive(new SpawnWardBoxesPayload.Box(pos, draft.mega, draft.dread, b[0], b[1], b[2], b[3], b[4], b[5],
                draft.start.rain()));
    }

    @Override
    public void removed() {
        if (!enteringPick)
            SpawnWardOutline.clearLive(pos);
    }

    /** No blur: the world, with the box drawn in it, stays sharp behind the panel. */
    @Override
    public void renderBackground(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        theme.drawPanel(gg, left, top, PANEL_W, PANEL_H);

        int text = theme.text;
        int muted = theme.muted;

        // Native AE2 left-aligned header with room for the top-right theme icon button.
        gg.drawString(font, title, left + 10, top + 8, text, false);
        Component sub = canEdit
                ? Component.translatable("screen.foxstweaks.spawn_ward.owner", ownerName.isEmpty() ? "-" : ownerName)
                : Component.translatable("screen.foxstweaks.spawn_ward.read_only", ownerName);
        gg.drawString(font, sub, left + 10, top + 19, canEdit ? muted : theme.error, false);

        theme.drawDivider(gg, left + 10, top + 56, PANEL_W - 20);

        gg.drawString(font, Component.translatable("screen.foxstweaks.spawn_ward.corner_a"), left + 10, top + 68, text, false);
        gg.drawString(font, Component.translatable("screen.foxstweaks.spawn_ward.corner_b"), left + 10, top + 89, text, false);
        gg.drawString(font, Component.translatable("screen.foxstweaks.spawn_ward.y"), left + 10, top + 110, text, false);
        gg.drawString(font, Component.translatable("screen.foxstweaks.spawn_ward.radius"), left + 10, top + 131, text, false);
        for (int row : new int[] {68, 89, 110}) {
            gg.drawString(font, row == 110 ? "Y" : "X", left + 62, top + row, muted, false);
            gg.drawString(font, row == 110 ? "Y" : "Z", left + 128, top + row, muted, false);
        }

        theme.drawDivider(gg, left + 10, top + 153, PANEL_W - 20);

        int[] b = draft.box();
        gg.drawString(font, Component.translatable("screen.foxstweaks.spawn_ward.size",
                        b[1] - b[0] + 1, b[3] - b[2] + 1, b[5] - b[4] + 1),
                left + 10, top + 181, text, false);
        gg.drawString(font, Component.translatable("screen.foxstweaks.spawn_ward.limit", maxRange),
                left + 10, top + 191, muted, false);
        gg.drawString(font, Component.translatable(k("colours")),
                left + 10, top + 201, muted, false);

        drawPreview(gg, b);
    }

    /** The box seen from above in an AE2-style recessed monitor cutout, matching the in-world outline colours. */
    private void drawPreview(GuiGraphics gg, int[] b) {
        int px = left + PANEL_W - 10 - PREVIEW;
        int py = top + 72;
        gg.drawString(font, Component.translatable("screen.foxstweaks.spawn_ward.preview"), px, py - 10, theme.muted, false);
        gg.drawString(font, "N", px + PREVIEW - font.width("N"), py - 10, theme.muted, false);
        theme.drawInsetFrame(gg, px, py, PREVIEW, PREVIEW, 0xFF151822);

        // Subtle centre crosshairs inside the dark radar view.
        int midX = px + PREVIEW / 2;
        int midY = py + PREVIEW / 2;
        gg.fill(px + 1, midY, px + PREVIEW - 1, midY + 1, 0xFF212636);
        gg.fill(midX, py + 1, midX + 1, py + PREVIEW - 1, 0xFF212636);

        var player = Minecraft.getInstance().player;
        int wx0 = Math.min(b[0], pos.getX());
        int wx1 = Math.max(b[1] + 1, pos.getX() + 1);
        int wz0 = Math.min(b[4], pos.getZ());
        int wz1 = Math.max(b[5] + 1, pos.getZ() + 1);
        double span = Math.max(Math.max(wx1 - wx0, wz1 - wz0), 1);
        double scale = (PREVIEW - 12) / span;
        double ox = px + (PREVIEW - (wx1 - wx0) * scale) / 2.0;
        double oz = py + (PREVIEW - (wz1 - wz0) * scale) / 2.0;

        int x0 = (int) Math.round(ox + (b[0] - wx0) * scale);
        int x1 = (int) Math.round(ox + (b[1] + 1 - wx0) * scale);
        int z0 = (int) Math.round(oz + (b[4] - wz0) * scale);
        int z1 = (int) Math.round(oz + (b[5] + 1 - wz0) * scale);

        int outlineRgb = boxRgb(draft.start.rain(), draft.mega, draft.dread);
        int fill = 0x48000000 | outlineRgb;
        int edge = 0xFF000000 | outlineRgb;
        gg.fill(x0, z0, Math.max(x1, x0 + 1), Math.max(z1, z0 + 1), fill);
        gg.renderOutline(x0, z0, Math.max(x1 - x0, 1), Math.max(z1 - z0, 1), edge);

        int bx0 = (int) Math.round(ox + (pos.getX() - wx0) * scale);
        int bz0 = (int) Math.round(oz + (pos.getZ() - wz0) * scale);
        gg.fill(bx0 - 1, bz0 - 1, bx0 + 2, bz0 + 2, GOLD);
        if (player != null) {
            int ppx = (int) Math.round(ox + (player.getBlockX() - wx0) * scale);
            int ppz = (int) Math.round(oz + (player.getBlockZ() - wz0) * scale);
            if (ppx >= px + 1 && ppx < px + PREVIEW - 2 && ppz >= py + 1 && ppz < py + PREVIEW - 2)
                gg.fill(ppx, ppz, ppx + 2, ppz + 2, 0xFFFFFFFF);
        }
    }

    private static int boxRgb(boolean rain, boolean mega, boolean dread) {
        if (rain) {
            if (mega && dread)
                return 0xA87CFF;
            if (mega)
                return 0x3FD8F2;
            if (dread)
                return 0xFFD23F;
            return 0x9A9A9A;
        }
        if (mega && dread)
            return 0x44FF66;
        if (mega)
            return 0xFF6A33;
        if (dread)
            return 0x4DB3FF;
        return 0x9A9A9A;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- AE2-styled widgets ----------------------------------------------------------------------------------------

    private class WardButton extends Button {
        private final boolean crosshairIcon;

        WardButton(int x, int y, int w, int h, Component msg, boolean crosshairIcon, OnPress onPress) {
            super(x, y, w, h, msg, onPress, DEFAULT_NARRATION);
            this.crosshairIcon = crosshairIcon;
        }

        @Override
        protected void renderWidget(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
            boolean hovered = this.active && this.isHovered();
            theme.drawButtonBg(gg, getX(), getY(), width, height, active, hovered);
            if (this.active && this.isFocused() && !hovered
                    && Minecraft.getInstance().getLastInputType().isKeyboard())
                gg.renderOutline(getX(), getY(), width, height, theme.focusRing);

            int color = !active ? theme.btnDisabledText : (hovered ? theme.btnHoverText : theme.btnText);
            int yOff = theme.buttonTextYOffset(active, hovered);
            renderLabel(gg, color, yOff);
        }

        protected void renderLabel(GuiGraphics gg, int color, int yOff) {
            Component msg = getMessage();
            int textW = font.width(msg);
            int iconW = crosshairIcon ? 10 : 0;
            int totalW = iconW + textW;
            int startX = getX() + Math.max(3, (width - totalW) / 2);
            int textY = getY() + (height - 7) / 2 + yOff;
            if (crosshairIcon)
                drawCrosshair(gg, startX, textY, color);
            drawClippedText(gg, msg, startX + iconW, getX() + width - 3, textY, color, theme.btnShadow);
        }

        private void drawCrosshair(GuiGraphics gg, int x, int y, int color) {
            // 7x7 crisp pixel-art target reticle
            gg.fill(x + 3, y, x + 4, y + 2, color);
            gg.fill(x + 3, y + 5, x + 4, y + 7, color);
            gg.fill(x, y + 3, x + 2, y + 4, color);
            gg.fill(x + 5, y + 3, x + 7, y + 4, color);
            gg.fill(x + 1, y + 1, x + 2, y + 2, color);
            gg.fill(x + 5, y + 1, x + 6, y + 2, color);
            gg.fill(x + 1, y + 5, x + 2, y + 6, color);
            gg.fill(x + 5, y + 5, x + 6, y + 6, color);
            gg.fill(x + 3, y + 3, x + 4, y + 4, color);
        }
    }

    private final class WardToggleButton extends WardButton {
        private final Component shortLabel;
        private final BooleanSupplier state;

        WardToggleButton(int x, int y, int w, int h, Component shortLabel, BooleanSupplier state, OnPress onPress) {
            super(x, y, w, h, shortLabel, false, onPress);
            this.shortLabel = shortLabel;
            this.state = state;
        }

        @Override
        protected void renderLabel(GuiGraphics gg, int color, int yOff) {
            boolean on = state.getAsBoolean();
            int pillW = 24;
            int pillH = 12;
            int pillX = getX() + width - pillW - 4;
            int pillY = getY() + 3 + yOff;

            int labelX = getX() + 6;
            int labelY = getY() + 5 + yOff;
            drawClippedText(gg, shortLabel, labelX, pillX - 4, labelY, color, theme.btnShadow);

            int pillBg = !active ? theme.pillDisBg : (on ? theme.pillOnBg : theme.pillOffBg);
            int pillBorder = !active ? theme.pillDisBorder : (on ? theme.pillOnBorder : theme.pillOffBorder);
            int pillText = !active
                    ? (on ? theme.pillDisOnText : theme.pillDisOffText)
                    : (on ? theme.pillOnText : theme.pillOffText);

            gg.fill(pillX, pillY, pillX + pillW, pillY + pillH, pillBorder);
            gg.fill(pillX + 1, pillY + 1, pillX + pillW - 1, pillY + pillH - 1, pillBg);
            Component stateWord = onOffText(on);
            int sw = font.width(stateWord);
            gg.drawString(font, stateWord, pillX + (pillW - sw) / 2, pillY + 2, pillText, false);
        }
    }

    /** Matches {@link WardToggleButton}'s left-label + right-pill grammar with distinct semantic accents per access mode. */
    private final class WardValueButton extends WardButton {
        private final Component shortLabel;
        private final java.util.function.Supplier<Component> valueSupplier;

        WardValueButton(int x, int y, int w, int h, Component shortLabel,
                        java.util.function.Supplier<Component> valueSupplier, OnPress onPress) {
            super(x, y, w, h, shortLabel, false, onPress);
            this.shortLabel = shortLabel;
            this.valueSupplier = valueSupplier;
        }

        @Override
        protected void renderLabel(GuiGraphics gg, int color, int yOff) {
            Component val = valueSupplier.get();
            int pillW = Math.min(width - 52, Math.max(48, font.width(val) + 12));
            int pillH = 12;
            int pillX = getX() + width - pillW - 4;
            int pillY = getY() + 3 + yOff;

            int labelX = getX() + 6;
            int labelY = getY() + 5 + yOff;
            drawClippedText(gg, shortLabel, labelX, pillX - 4, labelY, color, theme.btnShadow);

            int pillBg;
            int pillBorder;
            int pillText;
            if (!active) {
                pillBg = theme.pillDisBg;
                pillBorder = theme.pillDisBorder;
                pillText = 0xFFB8C0D2;
            } else {
                switch (draft.access) {
                    case TEAM -> {
                        pillBg = 0xFF12363A;
                        pillBorder = 0xFF081C1F;
                        pillText = 0xFF72F0F5;
                    }
                    case PUBLIC -> {
                        pillBg = 0xFF3E290D;
                        pillBorder = 0xFF211506;
                        pillText = 0xFFFFD26E;
                    }
                    default -> {
                        pillBg = 0xFF1C2947;
                        pillBorder = 0xFF0D1528;
                        pillText = 0xFFA2C8FF;
                    }
                }
            }
            gg.fill(pillX, pillY, pillX + pillW, pillY + pillH, pillBorder);
            gg.fill(pillX + 1, pillY + 1, pillX + pillW - 1, pillY + pillH - 1, pillBg);
            int vw = font.width(val);
            drawClippedText(gg, val, pillX + Math.max(4, (pillW - vw) / 2), pillX + pillW - 4, pillY + 2, pillText, false);
        }
    }

    private final class ThemeToggleButton extends WardButton {
        ThemeToggleButton(int x, int y, int w, int h, OnPress onPress) {
            super(x, y, w, h, Component.translatable("screen.foxstweaks.spawn_ward.theme.narration"), false, onPress);
        }

        void updateTooltip() {
            String curKey = switch (theme.mode) {
                case AUTO -> theme.packIsDark
                        ? "screen.foxstweaks.spawn_ward.theme.auto_dark"
                        : "screen.foxstweaks.spawn_ward.theme.auto_light";
                case LIGHT -> "screen.foxstweaks.spawn_ward.theme.light";
                case DARK -> "screen.foxstweaks.spawn_ward.theme.dark";
            };
            String nextKey = switch (theme.nextMode()) {
                case AUTO -> "screen.foxstweaks.spawn_ward.theme.next_auto";
                case LIGHT -> "screen.foxstweaks.spawn_ward.theme.next_light";
                case DARK -> "screen.foxstweaks.spawn_ward.theme.next_dark";
            };
            setTooltip(Tooltip.create(Component.translatable(curKey).append("\n").append(Component.translatable(nextKey))));
        }

        @Override
        protected void renderLabel(GuiGraphics gg, int color, int yOff) {
            boolean hovered = this.active && this.isHovered();
            int bg = hovered ? theme.btnHoverBg : theme.btnBg;
            boolean lightBg = SpawnWardTheme.relativeLuminance(bg) >= 0.25;
            int col = switch (theme.mode) {
                case AUTO -> 0;
                case LIGHT -> 1;
                case DARK -> 2;
            };
            int u = col * 12;
            int v = lightBg ? 12 : 0;
            int ix = getX() + (width - 12) / 2;
            int iy = getY() + (height - 12) / 2 + yOff - 1;
            gg.blit(THEME_ICONS, ix, iy, u, v, 12, 12, 36, 24);
        }
    }

    private final class WardEditBox extends EditBox {
        private long focusStartMs = Util.getMillis();
        private boolean editableFlag = true;

        WardEditBox(Font font, int x, int y, int w, int h) {
            super(font, x, y, w, h, Component.empty());
        }

        void applyTheme(SpawnWardTheme t) {
            setTextColor(t.fieldText);
            setTextColorUneditable(t.fieldDisabledText);
        }

        @Override
        public void setEditable(boolean editable) {
            this.editableFlag = editable;
            super.setEditable(editable);
        }

        @Override
        public void setFocused(boolean focused) {
            if (focused && !isFocused())
                focusStartMs = Util.getMillis();
            super.setFocused(focused);
        }

        @Override
        public void renderWidget(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
            if (!isVisible())
                return;
            boolean editable = this.editableFlag && this.active;
            boolean focused = this.isFocused();
            theme.drawFieldBg(gg, getX(), getY(), width, height, editable, focused);

            int textColor = editable ? theme.fieldText : theme.fieldDisabledText;
            int padX = 4;
            int innerW = Math.max(4, width - padX * 2);
            int textX = getX() + padX;
            int textY = getY() + 4;

            String full = getValue();
            int cursor = Mth.clamp(getCursorPosition(), 0, full.length());
            int displayPos = 0;
            if (font.width(full) > innerW) {
                String upToCursor = full.substring(0, cursor);
                while (displayPos < cursor && font.width(upToCursor.substring(displayPos)) > innerW - 4)
                    displayPos++;
            }
            String shown = font.plainSubstrByWidth(full.substring(displayPos), innerW);

            gg.enableScissor(getX() + 2, getY() + 1, getX() + width - 2, getY() + height - 1);
            String highlighted = getHighlighted();
            if (editable && focused && !highlighted.isEmpty()) {
                int selStart = full.indexOf(highlighted, Math.max(0, cursor - highlighted.length()));
                if (selStart >= 0) {
                    int selEnd = selStart + highlighted.length();
                    int a = Mth.clamp(selStart - displayPos, 0, shown.length());
                    int b = Mth.clamp(selEnd - displayPos, 0, shown.length());
                    if (b > a) {
                        int sx0 = textX + font.width(shown.substring(0, a));
                        int sx1 = textX + font.width(shown.substring(0, b));
                        gg.fill(sx0, textY - 1, sx1, textY + 9, theme.dark ? 0x883A86CC : 0x885CA8F0);
                    }
                }
            }
            gg.drawString(font, shown, textX, textY, textColor, false);

            if (editable && focused) {
                boolean blink = ((Util.getMillis() - focusStartMs) / 400L) % 2L == 0L;
                if (blink) {
                    int relCursor = Mth.clamp(cursor - displayPos, 0, shown.length());
                    int cx = textX + font.width(shown.substring(0, relCursor));
                    gg.fill(cx, textY - 1, cx + 1, textY + 9, textColor);
                }
            }
            gg.disableScissor();
        }
    }

    private void drawClippedText(GuiGraphics gg, Component text, int minX, int maxX, int y, int color, boolean shadow) {
        int avail = maxX - minX;
        if (avail <= 0)
            return;
        int w = font.width(text);
        if (w <= avail) {
            gg.drawString(font, text, minX, y, color, shadow);
            return;
        }
        gg.enableScissor(minX, y - 1, maxX, y + 10);
        int overflow = w - avail;
        double t = (Math.sin(Util.getMillis() / 1000.0 * 1.4) + 1.0) * 0.5;
        gg.drawString(font, text, minX - (int) Math.round(overflow * t), y, color, shadow);
        gg.disableScissor();
    }
}
