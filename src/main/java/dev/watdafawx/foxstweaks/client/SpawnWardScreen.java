package dev.watdafawx.foxstweaks.client;

import java.util.Locale;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.ClientConfig.SpawnWardThemeMode;
import dev.watdafawx.foxstweaks.client.kit.GuiKitTheme;
import dev.watdafawx.foxstweaks.client.kit.KitButton;
import dev.watdafawx.foxstweaks.client.kit.KitEditBox;
import dev.watdafawx.foxstweaks.client.kit.KitDisplayMenu;
import dev.watdafawx.foxstweaks.client.kit.KitToggleButton;
import dev.watdafawx.foxstweaks.client.kit.KitValueButton;
import dev.watdafawx.foxstweaks.spawnward.OpenSpawnWardPayload;
import dev.watdafawx.foxstweaks.spawnward.SpawnWardAccess;
import dev.watdafawx.foxstweaks.spawnward.SpawnWardBoxesPayload;
import dev.watdafawx.foxstweaks.spawnward.UpdateSpawnWardPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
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

    private GuiKitTheme theme = GuiKitTheme.load();
    private boolean enteringPick;

    private KitToggleButton megaBtn;
    private KitToggleButton dreadBtn;
    private KitValueButton accessBtn;
    private KitToggleButton showBtn;
    private KitDisplayMenu display;

    private KitEditBox ax;
    private KitEditBox az;
    private KitEditBox bx;
    private KitEditBox bz;
    private KitEditBox y1;
    private KitEditBox y2;
    private KitEditBox radius;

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
        return GuiKitTheme.savedGuiScale();
    }

    private GuiKitTheme currentTheme() {
        return theme;
    }

    @Override
    protected void init() {
        left = (width - PANEL_W) / 2;
        top = (height - PANEL_H) / 2;
        theme = GuiKitTheme.load();
        enteringPick = false;

        // The display popover goes in first so it wins every click while open (see KitPopover).
        display = new KitDisplayMenu(this, this::currentTheme, this::setThemeMode);
        addWidget(display.popover);

        int half = 158;
        megaBtn = addRenderableWidget(new KitToggleButton(
                this::currentTheme,
                left + 10, top + 33, half, 18,
                Component.translatable(k("mega_short")),
                () -> draft.mega,
                b -> {
                    draft.mega = !draft.mega;
                    b.setMessage(megaLabel());
                }));
        megaBtn.setMessage(megaLabel());
        megaBtn.setTooltip(Tooltip.create(Component.translatable(k("mega_tip"))));

        dreadBtn = addRenderableWidget(new KitToggleButton(
                this::currentTheme,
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

        KitButton pickA = addRenderableWidget(new KitButton(
                this::currentTheme,
                left + 192, top + 63, 54, 18,
                Component.translatable("screen.foxstweaks.spawn_ward.pick"), true,
                b -> onPickButton(0)));
        pickA.setTooltip(Tooltip.create(Component.translatable("screen.foxstweaks.spawn_ward.pick_tip",
                Component.translatable("screen.foxstweaks.spawn_ward.corner_a"))));

        KitButton pickB = addRenderableWidget(new KitButton(
                this::currentTheme,
                left + 192, top + 84, 54, 18,
                Component.translatable("screen.foxstweaks.spawn_ward.pick"), true,
                b -> onPickButton(1)));
        pickB.setTooltip(Tooltip.create(Component.translatable("screen.foxstweaks.spawn_ward.pick_tip",
                Component.translatable("screen.foxstweaks.spawn_ward.corner_b"))));

        KitButton full = addRenderableWidget(new KitButton(
                this::currentTheme,
                left + 192, top + 105, 54, 18,
                Component.translatable("screen.foxstweaks.spawn_ward.full_height"), false,
                b -> {
                    y1.setValue(String.valueOf(worldMinY));
                    y2.setValue(String.valueOf(worldMaxY));
                }));
        full.setTooltip(Tooltip.create(Component.translatable("screen.foxstweaks.spawn_ward.full_height_tip")));

        KitButton centre = addRenderableWidget(new KitButton(
                this::currentTheme,
                left + 128, top + 126, 118, 18,
                Component.translatable("screen.foxstweaks.spawn_ward.centre"), false,
                b -> centreOnBlock()));
        centre.setTooltip(Tooltip.create(Component.translatable("screen.foxstweaks.spawn_ward.centre_tip")));

        accessBtn = addRenderableWidget(new KitValueButton(
                this::currentTheme,
                left + 10, top + 159, half, 18,
                Component.translatable("screen.foxstweaks.spawn_ward.access_short"),
                this::accessValueLabel,
                this::accessPillColors,
                b -> {
                    draft.access = draft.access.next(teamsAvailable);
                    b.setMessage(accessLabel());
                }));
        accessBtn.setMessage(accessLabel());
        accessBtn.setTooltip(Tooltip.create(Component.translatable("screen.foxstweaks.spawn_ward.access_tip")));
        accessBtn.active = canEdit && canChangeAccess;

        showBtn = addRenderableWidget(new KitToggleButton(
                this::currentTheme,
                left + 176, top + 159, half, 18,
                Component.translatable("screen.foxstweaks.spawn_ward.show_short"),
                () -> SpawnWardOutline.isPinned(pos),
                b -> {
                    SpawnWardOutline.setPinned(pos, !SpawnWardOutline.isPinned(pos));
                    b.setMessage(showLabel());
                }));
        showBtn.setMessage(showLabel());
        showBtn.setTooltip(Tooltip.create(Component.translatable("screen.foxstweaks.spawn_ward.show_tip")));

        KitButton apply = addRenderableWidget(new KitButton(
                this::currentTheme,
                left + 10, top + PANEL_H - 25, 96, 18,
                Component.translatable("screen.foxstweaks.spawn_ward.apply"), false,
                b -> send()));
        apply.setTooltip(Tooltip.create(Component.translatable("screen.foxstweaks.spawn_ward.apply_tip")));

        KitButton done = addRenderableWidget(new KitButton(
                this::currentTheme,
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
        addRenderableWidget(display.trigger(left + PANEL_W - 10 - 16, top + 7));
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

    private GuiKitTheme.PillColors accessPillColors() {
        return switch (draft.access) {
            case TEAM -> GuiKitTheme.PILL_TEAL;
            case PUBLIC -> GuiKitTheme.PILL_AMBER;
            default -> GuiKitTheme.PILL_SAPPHIRE;
        };
    }

    private KitEditBox field(int x, int y, String value, String tipKey, java.util.function.Consumer<String> onChange) {
        KitEditBox box = new KitEditBox(this::currentTheme, font, x, y, 50, 16);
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

    private void setThemeMode(SpawnWardThemeMode mode) {
        GuiKitTheme.saveMode(mode);
        theme = GuiKitTheme.load(mode);
        refreshThemeWidgets();
    }

    @Override
    public void render(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        boolean pop = display.popover.isOpen();
        // Keep the widgets underneath from lighting up while the popover is open.
        super.render(gg, pop ? -1000 : mouseX, pop ? -1000 : mouseY, partialTick);
        display.popover.render(gg, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (display.popover.keyPressed(keyCode, scanCode, modifiers))
            return true;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    public KitDisplayMenu devDisplay() {
        return display;
    }

    private void refreshThemeWidgets() {
        for (KitEditBox box : new KitEditBox[] {ax, az, bx, bz, y1, y2, radius}) {
            if (box != null)
                box.applyTheme(theme);
        }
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

        // Native AE2 left-aligned header with room for the top-right scale & theme controls.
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
}
