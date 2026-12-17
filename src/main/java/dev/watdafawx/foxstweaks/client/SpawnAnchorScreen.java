package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.client.kit.KitPreferences;
import dev.watdafawx.foxstweaks.ClientConfig.SpawnWardThemeMode;
import dev.watdafawx.foxstweaks.anchor.AnchorNetwork;
import dev.watdafawx.foxstweaks.anchor.OpenAnchorGuiPayload;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import dev.watdafawx.foxstweaks.client.kit.KitDisplayMenu;
import dev.watdafawx.foxstweaks.client.kit.KitScaleBinding;
import dev.watdafawx.foxstweaks.client.kit.KitScaled;
import io.github.watdafawx.foxui.KitToggleButton;
import io.github.watdafawx.foxui.KitValueButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.ModList;

/**
 * Clean AE2-kit configuration GUI for a placed Spawn Anchor dummy: toggle ON/OFF, adjust loaded chunk
 * radius with a live recessed chunk-grid preview, set the Apotheosis world tier it carries, hide its
 * floating name, or pick the anchor back up.
 */
public class SpawnAnchorScreen extends Screen implements KitScaled {
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen("spawn_anchor", 300, 300);

    @Override
    public KitScaleBinding scaleBinding() {
        return SCALE;
    }

    private static final int PANEL_W = 256;
    private static final int PANEL_H = 266;
    private static final int GOLD = 0xFFFFC933;

    /** Cycle order for the tier button. {@code ""} is "off"; {@code followOwner} follows the placer. */
    private static final String[] TIERS = { "haven", "frontier", "ascent", "summit", "pinnacle" };

    private final int entityId;
    private final int maxRadius;
    private final int blockX;
    private final int blockY;
    private final int blockZ;
    private final String dimension;
    private final String ownerName;

    private boolean enabled;
    private int radius;
    private String tier;
    private boolean followOwner;
    private boolean hideName;

    private GuiKitTheme theme = KitPreferences.load();

    private KitToggleButton toggleBtn;
    private KitButton minusBtn;
    private KitButton plusBtn;
    private KitValueButton tierBtn;
    private KitToggleButton nameBtn;
    private KitDisplayMenu display;

    private int left;
    private int top;

    public SpawnAnchorScreen(OpenAnchorGuiPayload p) {
        super(Component.translatable("screen.foxstweaks.spawn_anchor.title"));
        this.entityId = p.entityId();
        this.enabled = p.enabled();
        this.radius = p.radius();
        this.maxRadius = Math.max(1, Math.min(8, p.maxRadius()));
        this.blockX = p.blockX();
        this.blockY = p.blockY();
        this.blockZ = p.blockZ();
        this.dimension = p.dimension();
        this.tier = p.tier();
        this.followOwner = p.followOwner();
        this.ownerName = p.ownerName();
        this.hideName = p.hideName();
    }

    public static void open(OpenAnchorGuiPayload payload) {
        Minecraft.getInstance().setScreen(new SpawnAnchorScreen(payload));
    }

    private GuiKitTheme currentTheme() {
        return theme;
    }

    @Override
    protected void init() {
        theme = KitPreferences.load();
        left = (width - PANEL_W) / 2;
        top = (height - PANEL_H) / 2;

        int pad = 10;
        int innerW = PANEL_W - pad * 2;

        // Widget indices 0..6 are kept stable for AnchorCheck & AnchorTierCheck:
        // 0 toggle, 1 minus, 2 plus, 3 tier, 4 name, 5 pickup, 6 done, 7 theme (last).
        int btnY = top + 148;
        toggleBtn = addRenderableWidget(new KitToggleButton(
                this::currentTheme,
                left + pad, btnY, 114, 18,
                Component.translatable("screen.foxstweaks.spawn_anchor.status_short"),
                () -> enabled,
                b -> {
                    enabled = !enabled;
                    refreshButtons();
                    send();
                }));

        minusBtn = addRenderableWidget(new KitButton(
                this::currentTheme,
                left + 132, btnY, 22, 18,
                Component.literal("-"),
                b -> {
                    if (radius > 1) {
                        radius--;
                        refreshButtons();
                        send();
                    }
                }));

        plusBtn = addRenderableWidget(new KitButton(
                this::currentTheme,
                left + PANEL_W - pad - 22, btnY, 22, 18,
                Component.literal("+"),
                b -> {
                    if (radius < maxRadius) {
                        radius++;
                        refreshButtons();
                        send();
                    }
                }));

        tierBtn = addRenderableWidget(new KitValueButton(
                this::currentTheme,
                left + pad, top + 170, innerW, 18,
                Component.translatable("screen.foxstweaks.spawn_anchor.tier_short"),
                this::tierValueLabel,
                this::tierPillColors,
                b -> {
                    nextTier();
                    refreshButtons();
                    send();
                }));

        nameBtn = addRenderableWidget(new KitToggleButton(
                this::currentTheme,
                left + pad, top + 192, innerW, 18,
                Component.translatable("screen.foxstweaks.spawn_anchor.name_short"),
                () -> !hideName,
                Component.translatable("screen.foxstweaks.spawn_anchor.shown"),
                Component.translatable("screen.foxstweaks.spawn_anchor.hidden"),
                b -> {
                    hideName = !hideName;
                    refreshButtons();
                    send();
                }));

        addRenderableWidget(new KitButton(
                this::currentTheme,
                left + pad, top + 221, 122, 18,
                Component.translatable("screen.foxstweaks.spawn_anchor.pickup"),
                b -> {
                    AnchorNetwork.sendUpdate(entityId, false, radius, tier, followOwner, hideName, true);
                    onClose();
                }));

        addRenderableWidget(new KitButton(
                this::currentTheme,
                left + PANEL_W - pad - 84, top + 221, 84, 18,
                Component.translatable("gui.done"),
                b -> onClose()));

        display = new KitDisplayMenu(this, this::currentTheme, this::setThemeMode, SCALE);
        addRenderableWidget(display.trigger(left + PANEL_W - pad - 16, top + 7, 16));

        refreshButtons();
    }

    private void setThemeMode(SpawnWardThemeMode mode) {
        KitPreferences.saveMode(mode);
        theme = KitPreferences.load(mode);
    }

    private void send() {
        AnchorNetwork.sendUpdate(entityId, enabled, radius, tier, followOwner, hideName, false);
    }

    /** off -> haven -> ... -> pinnacle -> follows owner -> off. */
    private void nextTier() {
        if (followOwner) {
            followOwner = false;
            tier = "";
            return;
        }
        if (tier.isEmpty()) {
            tier = TIERS[0];
            return;
        }
        for (int i = 0; i < TIERS.length; i++) {
            if (TIERS[i].equals(tier)) {
                if (i + 1 < TIERS.length)
                    tier = TIERS[i + 1];
                else if (!ownerName.isEmpty()) {
                    // Only offer "follows owner" when there is an owner to follow.
                    tier = "";
                    followOwner = true;
                } else {
                    tier = "";
                }
                return;
            }
        }
        tier = "";
    }

    private void refreshButtons() {
        if (toggleBtn != null)
            toggleBtn.setMessage(Component.literal(enabled ? "Status: ON" : "Status: OFF"));
        if (minusBtn != null)
            minusBtn.active = radius > 1;
        if (plusBtn != null)
            plusBtn.active = radius < maxRadius;
        if (tierBtn != null) {
            tierBtn.setMessage(Component.literal("Tier: " + tierValueLabel().getString()));
            tierBtn.active = apotheosisLoaded();
        }
        if (nameBtn != null)
            nameBtn.setMessage(Component.literal(hideName ? "Name: hidden" : "Name: shown"));
    }

    private Component tierValueLabel() {
        if (!apotheosisLoaded())
            return Component.literal("Needs Apotheosis");
        if (followOwner)
            return Component.literal("Follows " + ownerName);
        if (tier.isEmpty())
            return Component.literal("Off");
        return Component.literal(capitalise(tier));
    }

    private GuiKitTheme.PillColors tierPillColors() {
        if (!apotheosisLoaded())
            return GuiKitTheme.PILL_DIS_NEUTRAL;
        if (followOwner)
            return GuiKitTheme.PILL_TEAL;
        if (tier.isEmpty())
            return GuiKitTheme.PILL_SLATE;
        return switch (tier) {
            case "pinnacle", "summit" -> GuiKitTheme.PILL_AMBER;
            case "ascent" -> GuiKitTheme.PILL_VIOLET;
            default -> GuiKitTheme.PILL_SAPPHIRE;
        };
    }

    private static boolean apotheosisLoaded() {
        return ModList.get().isLoaded("apotheosis");
    }

    private static String capitalise(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    @Override
    public void renderBackground(GuiGraphics gg, int mouseX, int mouseY, float partialTick) {
        theme.drawPanel(gg, left, top, PANEL_W, PANEL_H);

        // Left-aligned header with room for the top-right theme toggle
        gg.drawString(font, title, left + 10, top + 8, theme.text, false);
        String loc = blockX + ", " + blockY + ", " + blockZ + "  (" + shortDim(dimension) + ")";
        gg.drawString(font, font.plainSubstrByWidth(loc, PANEL_W - 40), left + 10, top + 19, theme.muted, false);

        theme.drawDivider(gg, left + 10, top + 31, PANEL_W - 20);

        // Visual chunk grid inside recessed ME monitor cutout
        int gridR = Math.max(4, maxRadius);
        int gridSide = gridR * 2 + 1;
        int cellSize = gridSide <= 9 ? 8 : 6;
        int gap = 1;
        int gridPx = gridSide * (cellSize + gap) - gap;
        int gx = left + (PANEL_W - gridPx) / 2;
        int gy = top + 40;

        theme.drawInsetFrame(gg, gx - 3, gy - 3, gridPx + 6, gridPx + 6, 0xFF151822);

        for (int dz = -gridR; dz <= gridR; dz++) {
            for (int dx = -gridR; dx <= gridR; dx++) {
                int cx = gx + (dx + gridR) * (cellSize + gap);
                int cy = gy + (dz + gridR) * (cellSize + gap);
                int cheb = Math.max(Math.abs(dx), Math.abs(dz));
                int col;
                if (dx == 0 && dz == 0) {
                    col = enabled ? GOLD : 0xFF8A6824;
                } else if (cheb <= radius) {
                    col = enabled ? 0xFF33CC66 : 0xFF8C363B;
                } else {
                    col = 0xFF232838;
                }
                gg.fill(cx, cy, cx + cellSize, cy + cellSize, col);
            }
        }

        // Chunk count summary directly under grid
        int side = radius * 2 + 1;
        int totalChunks = side * side;
        int infoY = gy + gridPx + 9;
        String summary = enabled
                ? "Loading " + side + "x" + side + " (" + totalChunks + " chunks)"
                : "Paused (" + side + "x" + side + " / " + totalChunks + " chunks)";
        gg.drawString(font, summary, left + (PANEL_W - font.width(summary)) / 2, infoY, theme.text, false);

        theme.drawDivider(gg, left + 10, top + 141, PANEL_W - 20);

        // Radius label centered between - and + buttons
        String radStr = "R=" + radius;
        int midLeft = left + 132 + 22;
        int midRight = left + PANEL_W - 10 - 22;
        gg.drawString(font, radStr, midLeft + (midRight - midLeft - font.width(radStr)) / 2, top + 153, theme.text, false);

        theme.drawDivider(gg, left + 10, top + 215, PANEL_W - 20);

        // Footer hint inside panel
        Component hint = Component.translatable("screen.foxstweaks.spawn_anchor.hint");
        String clippedHint = font.plainSubstrByWidth(hint.getString(), PANEL_W - 20);
        gg.drawString(font, clippedHint, left + (PANEL_W - font.width(clippedHint)) / 2, top + 247, theme.muted, false);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static String shortDim(String dim) {
        int idx = dim.indexOf(':');
        return idx >= 0 ? dim.substring(idx + 1) : dim;
    }
}
