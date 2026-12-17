package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.spawnward.OpenSpawnWardPayload;
import dev.watdafawx.foxstweaks.spawnward.UpdateSpawnWardPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The Spawn Ward's screen: two switches (the Mega Torch half and the Dread Lamp half), two corners of a box in X and Z, a
 * height range, a "radius around the block" shortcut and a top-down preview of where the box sits.
 *
 * <p>Nothing is sent until Apply or Done; the server re-checks everything and clamps the corners to its configured range.
 */
public class SpawnWardScreen extends Screen {
    private static final int PANEL_W = 340;
    private static final int PANEL_H = 244;
    private static final int BG_COLOR = 0xD80B0D12;
    private static final int BORDER_COLOR = 0x66FFFFFF;
    private static final int ACCENT_ON = 0xFF55FF55;
    private static final int ACCENT_OFF = 0xFFFF5555;
    private static final int GOLD = 0xFFFFAA00;
    private static final int MUTED = 0xFF9AA5B4;
    private static final int TEXT = 0xFFE8EDF5;
    private static final int PREVIEW = 76;

    private final BlockPos pos;
    private final int maxRange;
    private final int worldMinY;
    private final int worldMaxY;
    private final boolean canEdit;
    private final String ownerName;
    private final OpenSpawnWardPayload start;

    private boolean mega;
    private boolean dread;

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
    }

    public static void open(OpenSpawnWardPayload payload) {
        Minecraft.getInstance().setScreen(new SpawnWardScreen(payload));
    }

    @Override
    protected void init() {
        left = (width - PANEL_W) / 2;
        top = (height - PANEL_H) / 2;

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
        PacketDistributor.sendToServer(new UpdateSpawnWardPayload(pos, mega, dread, b[0], b[1], b[2], b[3], b[4], b[5]));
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

    @Override
    public void renderBackground(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(gg, mouseX, mouseY, partialTick);

        int accent = mega || dread ? ACCENT_ON : ACCENT_OFF;
        gg.fill(left, top, left + PANEL_W, top + PANEL_H, BG_COLOR);
        gg.renderOutline(left, top, PANEL_W, PANEL_H, BORDER_COLOR);
        gg.fill(left + 1, top + 1, left + PANEL_W - 1, top + 3, accent);

        gg.drawCenteredString(font, title, left + PANEL_W / 2, top + 9, GOLD);
        Component sub = canEdit
                ? Component.translatable("screen.foxstweaks.spawn_ward.owner", ownerName.isEmpty() ? "-" : ownerName)
                : Component.translatable("screen.foxstweaks.spawn_ward.read_only", ownerName);
        gg.drawCenteredString(font, sub, left + PANEL_W / 2, top + 22, canEdit ? MUTED : ACCENT_OFF);

        gg.drawString(font, Component.translatable("screen.foxstweaks.spawn_ward.corner_a"), left + 12, top + 75, TEXT);
        gg.drawString(font, Component.translatable("screen.foxstweaks.spawn_ward.corner_b"), left + 12, top + 99, TEXT);
        gg.drawString(font, Component.translatable("screen.foxstweaks.spawn_ward.y"), left + 12, top + 123, TEXT);
        gg.drawString(font, Component.translatable("screen.foxstweaks.spawn_ward.radius"), left + 12, top + 147, TEXT);
        gg.drawString(font, "X", left + 68, top + 75, MUTED);
        gg.drawString(font, "Z", left + 136, top + 75, MUTED);
        gg.drawString(font, "X", left + 68, top + 99, MUTED);
        gg.drawString(font, "Z", left + 136, top + 99, MUTED);
        gg.drawString(font, "Y", left + 68, top + 123, MUTED);
        gg.drawString(font, "Y", left + 136, top + 123, MUTED);

        int[] b = box();
        gg.drawString(font, Component.translatable("screen.foxstweaks.spawn_ward.size", b[1] - b[0] + 1, b[3] - b[2] + 1, b[5] - b[4] + 1),
                left + 12, top + 172, TEXT);
        gg.drawString(font, Component.translatable("screen.foxstweaks.spawn_ward.limit", maxRange), left + 12, top + 186, MUTED);

        drawPreview(gg, b);
    }

    /** The box seen from above, with the ward in gold and the player in white. */
    private void drawPreview(GuiGraphics gg, int[] b) {
        int px = left + PANEL_W - 12 - PREVIEW;
        int py = top + 76;
        gg.drawString(font, Component.translatable("screen.foxstweaks.spawn_ward.preview"), px, py - 11, MUTED);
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
