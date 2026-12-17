package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.spawnward.OpenSpawnWardPayload;
import dev.watdafawx.foxstweaks.spawnward.SpawnWardAccess;
import dev.watdafawx.foxstweaks.spawnward.SpawnWardBoxesPayload;
import dev.watdafawx.foxstweaks.spawnward.UpdateSpawnWardPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The Spawn Ward's screen: two switches (the Mega Torch half and the Dread Lamp half), two corners of a box in X and Z, a
 * height range, a "radius around the block" shortcut and a top-down preview of where the box sits.
 *
 * <p>Nothing is sent until Apply or Done; the server re-checks everything and clamps the corners to its configured range.
 * While it is open the box is drawn in the world from the numbers typed here ({@link SpawnWardOutline}), and the screen
 * draws no blur so the world behind it stays sharp. The panel is vanilla's popup sprite and the text colours come from
 * {@link SpawnWardTheme}, so a resource pack (AE2 Darkmode) switches it between light and dark.
 */
public class SpawnWardScreen extends Screen {
    private static final int PANEL_W = 340;
    private static final int PANEL_H = 268;
    private static final ResourceLocation PANEL = ResourceLocation.withDefaultNamespace("popup/background");
    private static final ResourceLocation AE2_PANEL = ResourceLocation.fromNamespaceAndPath("ae2", "textures/guis/background.png");
    private static final int ACCENT_ON = 0xFF55FF55;
    private static final int ACCENT_OFF = 0xFFFF5555;
    private static final int GOLD = 0xFFFFAA00;
    private static final int PREVIEW = 76;

    private final BlockPos pos;
    private final int maxRange;
    private final int worldMinY;
    private final int worldMaxY;
    private final boolean canEdit;
    private final String ownerName;
    private final OpenSpawnWardPayload start;
    private final boolean canChangeAccess;
    private final boolean teamsAvailable;
    private SpawnWardTheme theme = SpawnWardTheme.load();

    private boolean mega;
    private boolean dread;
    private SpawnWardAccess access;
    private Button accessBtn;
    private Button showBtn;

    private EditBox ax;
    private EditBox az;
    private EditBox bx;
    private EditBox bz;
    private EditBox y1;
    private EditBox y2;
    private EditBox radius;
    private Button megaBtn;
    private Button dreadBtn;

    private int left;
    private int top;

    public SpawnWardScreen(OpenSpawnWardPayload p) {
        super(Component.translatable("screen.foxstweaks.spawn_ward.title"));
        this.start = p;
        this.pos = p.pos();
        this.mega = p.mega();
        this.dread = p.dread();
        this.maxRange = p.maxRange();
        this.worldMinY = p.worldMinY();
        this.worldMaxY = p.worldMaxY();
        this.canEdit = p.canEdit();
        this.ownerName = p.ownerName();
        this.access = SpawnWardAccess.of(p.access());
        this.canChangeAccess = p.canChangeAccess();
        this.teamsAvailable = p.teamsAvailable();
    }

    public static void open(OpenSpawnWardPayload payload) {
        Minecraft.getInstance().setScreen(new SpawnWardScreen(payload));
    }

    @Override
    protected void init() {
        left = (width - PANEL_W) / 2;
        top = (height - PANEL_H) / 2;
        theme = SpawnWardTheme.load();

        int half = (PANEL_W - 36) / 2;
        megaBtn = addRenderableWidget(Button.builder(megaLabel(), b -> {
            mega = !mega;
            b.setMessage(megaLabel());
        }).bounds(left + 12, top + 38, half, 20).build());
        dreadBtn = addRenderableWidget(Button.builder(dreadLabel(), b -> {
            dread = !dread;
            b.setMessage(dreadLabel());
        }).bounds(left + 24 + half, top + 38, half, 20).build());

        ax = field(left + 76, top + 70, String.valueOf(start.minX()));
        az = field(left + 144, top + 70, String.valueOf(start.minZ()));
        bx = field(left + 76, top + 94, String.valueOf(start.maxX()));
        bz = field(left + 144, top + 94, String.valueOf(start.maxZ()));
        y1 = field(left + 76, top + 118, String.valueOf(start.minY()));
        y2 = field(left + 144, top + 118, String.valueOf(start.maxY()));
        radius = field(left + 76, top + 142, "64");

        Button hereA = addRenderableWidget(Button.builder(Component.translatable("screen.foxstweaks.spawn_ward.here"), b -> {
            BlockPos p = playerPos();
            ax.setValue(String.valueOf(p.getX()));
            az.setValue(String.valueOf(p.getZ()));
        }).bounds(left + 204, top + 69, 40, 20).tooltip(Tooltip.create(Component.translatable("screen.foxstweaks.spawn_ward.here_tip"))).build());
        Button hereB = addRenderableWidget(Button.builder(Component.translatable("screen.foxstweaks.spawn_ward.here"), b -> {
            BlockPos p = playerPos();
            bx.setValue(String.valueOf(p.getX()));
            bz.setValue(String.valueOf(p.getZ()));
        }).bounds(left + 204, top + 93, 40, 20).tooltip(Tooltip.create(Component.translatable("screen.foxstweaks.spawn_ward.here_tip"))).build());
        Button full = addRenderableWidget(Button.builder(Component.translatable("screen.foxstweaks.spawn_ward.full_height"), b -> {
            y1.setValue(String.valueOf(worldMinY));
            y2.setValue(String.valueOf(worldMaxY));
        }).bounds(left + 204, top + 117, 40, 20).tooltip(Tooltip.create(Component.translatable("screen.foxstweaks.spawn_ward.full_height_tip"))).build());
        Button centre = addRenderableWidget(Button.builder(Component.translatable("screen.foxstweaks.spawn_ward.centre"), b -> centreOnBlock())
                .bounds(left + 136, top + 141, 108, 20).tooltip(Tooltip.create(Component.translatable("screen.foxstweaks.spawn_ward.centre_tip"))).build());

        accessBtn = addRenderableWidget(Button.builder(accessLabel(), b -> {
            access = access.next(teamsAvailable);
            b.setMessage(accessLabel());
        }).bounds(left + 12, top + 170, half, 20)
                .tooltip(Tooltip.create(Component.translatable("screen.foxstweaks.spawn_ward.access_tip"))).build());
        accessBtn.active = canEdit && canChangeAccess;
        showBtn = addRenderableWidget(Button.builder(showLabel(), b -> {
            SpawnWardOutline.setPinned(pos, !SpawnWardOutline.isPinned(pos));
            b.setMessage(showLabel());
        }).bounds(left + 24 + half, top + 170, half, 20)
                .tooltip(Tooltip.create(Component.translatable("screen.foxstweaks.spawn_ward.show_tip"))).build());

        Button apply = addRenderableWidget(Button.builder(Component.translatable("screen.foxstweaks.spawn_ward.apply"), b -> send())
                .bounds(left + 12, top + PANEL_H - 30, 100, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> {
            send();
            onClose();
        }).bounds(left + PANEL_W - 12 - 100, top + PANEL_H - 30, 100, 20).build());

        if (!canEdit) {
            for (var w : new net.minecraft.client.gui.components.AbstractWidget[] {megaBtn, dreadBtn, ax, az, bx, bz, y1, y2, radius,
                    hereA, hereB, full, centre, apply})
                w.active = false;
        }
    }

    private EditBox field(int x, int y, String value) {
        EditBox box = new EditBox(font, x, y, 54, 18, Component.empty());
        box.setMaxLength(8);
        box.setFilter(s -> s.matches("-?\\d{0,7}"));
        box.setValue(value);
        return addRenderableWidget(box);
    }

    private BlockPos playerPos() {
        var player = Minecraft.getInstance().player;
        return player == null ? pos : player.blockPosition();
    }

    private static int parse(EditBox box, int fallback) {
        try {
            return Integer.parseInt(box.getValue().trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private int clampXZ(int value, int centre) {
        return Math.max(centre - maxRange, Math.min(centre + maxRange, value));
    }

    private int clampY(int value) {
        return Math.max(worldMinY, Math.min(worldMaxY, value));
    }

    /** A cube of the typed radius around the block, like TorchMaster's own torches. */
    private void centreOnBlock() {
        int r = Math.max(1, Math.min(maxRange, parse(radius, 64)));
        radius.setValue(String.valueOf(r));
        ax.setValue(String.valueOf(pos.getX() - r));
        az.setValue(String.valueOf(pos.getZ() - r));
        bx.setValue(String.valueOf(pos.getX() + r));
        bz.setValue(String.valueOf(pos.getZ() + r));
        y1.setValue(String.valueOf(clampY(pos.getY() - r)));
        y2.setValue(String.valueOf(clampY(pos.getY() + r)));
    }

    private int[] box() {
        int x1 = clampXZ(parse(ax, start.minX()), pos.getX());
        int z1 = clampXZ(parse(az, start.minZ()), pos.getZ());
        int x2 = clampXZ(parse(bx, start.maxX()), pos.getX());
        int z2 = clampXZ(parse(bz, start.maxZ()), pos.getZ());
        int ya = clampY(parse(y1, start.minY()));
        int yb = clampY(parse(y2, start.maxY()));
        return new int[] {Math.min(x1, x2), Math.max(x1, x2), Math.min(ya, yb), Math.max(ya, yb), Math.min(z1, z2), Math.max(z1, z2)};
    }

    private void send() {
        if (!canEdit)
            return;
        int[] b = box();
        PacketDistributor.sendToServer(new UpdateSpawnWardPayload(pos, mega, dread, b[0], b[1], b[2], b[3], b[4], b[5],
                access.ordinal()));
        SpawnWardOutline.requestNow();
    }

    private Component accessLabel() {
        return Component.translatable("screen.foxstweaks.spawn_ward.access",
                Component.translatable("screen.foxstweaks.spawn_ward.access." + access.name().toLowerCase(java.util.Locale.ROOT)));
    }

    private Component showLabel() {
        return Component.translatable("screen.foxstweaks.spawn_ward.show", onOff(SpawnWardOutline.isPinned(pos)));
    }

    @Override
    public void tick() {
        int[] b = box();
        SpawnWardOutline.setLive(new SpawnWardBoxesPayload.Box(pos, mega, dread, b[0], b[1], b[2], b[3], b[4], b[5]));
    }

    @Override
    public void removed() {
        SpawnWardOutline.clearLive(pos);
    }

    private Component megaLabel() {
        return Component.translatable("screen.foxstweaks.spawn_ward.mega", onOff(mega));
    }

    private Component dreadLabel() {
        return Component.translatable("screen.foxstweaks.spawn_ward.dread", onOff(dread));
    }

    private static Component onOff(boolean on) {
        return Component.translatable(on ? "screen.foxstweaks.spawn_ward.on" : "screen.foxstweaks.spawn_ward.off")
                .withStyle(st -> st.withColor((on ? ACCENT_ON : ACCENT_OFF) & 0xFFFFFF));
    }

    /** No blur: the world, with the box drawn in it, stays sharp behind the panel. */
    @Override
    public void renderBackground(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        if (theme.ae2())
            nineSlice(gg, AE2_PANEL, left, top, PANEL_W, PANEL_H, 256, 4);
        else
            gg.blitSprite(PANEL, left, top, PANEL_W, PANEL_H);

        int text = theme.text();
        int muted = theme.muted();
        gg.drawCenteredString(font, title, left + PANEL_W / 2, top + 9, text);
        Component sub = canEdit
                ? Component.translatable("screen.foxstweaks.spawn_ward.owner", ownerName.isEmpty() ? "-" : ownerName)
                : Component.translatable("screen.foxstweaks.spawn_ward.read_only", ownerName);
        gg.drawCenteredString(font, sub, left + PANEL_W / 2, top + 22, canEdit ? muted : ACCENT_OFF);

        gg.drawString(font, Component.translatable("screen.foxstweaks.spawn_ward.corner_a"), left + 12, top + 75, text, false);
        gg.drawString(font, Component.translatable("screen.foxstweaks.spawn_ward.corner_b"), left + 12, top + 99, text, false);
        gg.drawString(font, Component.translatable("screen.foxstweaks.spawn_ward.y"), left + 12, top + 123, text, false);
        gg.drawString(font, Component.translatable("screen.foxstweaks.spawn_ward.radius"), left + 12, top + 147, text, false);
        for (int row : new int[] {75, 99, 123}) {
            gg.drawString(font, row == 123 ? "Y" : "X", left + 68, top + row, muted, false);
            gg.drawString(font, row == 123 ? "Y" : "Z", left + 136, top + row, muted, false);
        }

        int[] b = box();
        gg.drawString(font, Component.translatable("screen.foxstweaks.spawn_ward.size", b[1] - b[0] + 1, b[3] - b[2] + 1, b[5] - b[4] + 1),
                left + 12, top + 198, text, false);
        gg.drawString(font, Component.translatable("screen.foxstweaks.spawn_ward.limit", maxRange), left + 12, top + 211, muted, false);
        gg.drawString(font, Component.translatable("screen.foxstweaks.spawn_ward.colours"), left + 12, top + 224, muted, false);

        drawPreview(gg, b);
    }

    /** Draws a square texture as a nine-patch with a {@code border}-pixel frame, the way AE2 draws its own screens. */
    private static void nineSlice(GuiGraphics gg, ResourceLocation tex, int x, int y, int w, int h, int size, int b) {
        int mid = size - 2 * b;
        int iw = w - 2 * b;
        int ih = h - 2 * b;
        gg.blit(tex, x, y, b, b, 0, 0, b, b, size, size);
        gg.blit(tex, x + w - b, y, b, b, size - b, 0, b, b, size, size);
        gg.blit(tex, x, y + h - b, b, b, 0, size - b, b, b, size, size);
        gg.blit(tex, x + w - b, y + h - b, b, b, size - b, size - b, b, b, size, size);
        gg.blit(tex, x + b, y, iw, b, b, 0, mid, b, size, size);
        gg.blit(tex, x + b, y + h - b, iw, b, b, size - b, mid, b, size, size);
        gg.blit(tex, x, y + b, b, ih, 0, b, b, mid, size, size);
        gg.blit(tex, x + w - b, y + b, b, ih, size - b, b, b, mid, size, size);
        gg.blit(tex, x + b, y + b, iw, ih, b, b, mid, mid, size, size);
    }

    /** The box seen from above, with the ward in gold and the player in white. */
    private void drawPreview(GuiGraphics gg, int[] b) {
        int px = left + PANEL_W - 12 - PREVIEW;
        int py = top + 76;
        gg.drawString(font, Component.translatable("screen.foxstweaks.spawn_ward.preview"), px, py - 11, theme.muted(), false);
        gg.fill(px, py, px + PREVIEW, py + PREVIEW, 0x66000000);
        gg.renderOutline(px - 1, py - 1, PREVIEW + 2, PREVIEW + 2, 0x33FFFFFF);

        var player = Minecraft.getInstance().player;
        int wx0 = Math.min(b[0], pos.getX());
        int wx1 = Math.max(b[1] + 1, pos.getX() + 1);
        int wz0 = Math.min(b[4], pos.getZ());
        int wz1 = Math.max(b[5] + 1, pos.getZ() + 1);
        double span = Math.max(Math.max(wx1 - wx0, wz1 - wz0), 1);
        double scale = (PREVIEW - 8) / span;
        double ox = px + (PREVIEW - (wx1 - wx0) * scale) / 2.0;
        double oz = py + (PREVIEW - (wz1 - wz0) * scale) / 2.0;

        int x0 = (int) Math.round(ox + (b[0] - wx0) * scale);
        int x1 = (int) Math.round(ox + (b[1] + 1 - wx0) * scale);
        int z0 = (int) Math.round(oz + (b[4] - wz0) * scale);
        int z1 = (int) Math.round(oz + (b[5] + 1 - wz0) * scale);
        int fill = mega || dread ? 0x6633CC55 : 0x55AA4444;
        gg.fill(x0, z0, Math.max(x1, x0 + 1), Math.max(z1, z0 + 1), fill);
        gg.renderOutline(x0, z0, Math.max(x1 - x0, 1), Math.max(z1 - z0, 1), mega || dread ? 0xFF55FF55 : 0xFFFF5555);

        int bx0 = (int) Math.round(ox + (pos.getX() - wx0) * scale);
        int bz0 = (int) Math.round(oz + (pos.getZ() - wz0) * scale);
        gg.fill(bx0 - 1, bz0 - 1, bx0 + 2, bz0 + 2, GOLD);
        if (player != null) {
            int ppx = (int) Math.round(ox + (player.getBlockX() - wx0) * scale);
            int ppz = (int) Math.round(oz + (player.getBlockZ() - wz0) * scale);
            if (ppx >= px && ppx < px + PREVIEW && ppz >= py && ppz < py + PREVIEW)
                gg.fill(ppx, ppz, ppx + 2, ppz + 2, 0xFFFFFFFF);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
