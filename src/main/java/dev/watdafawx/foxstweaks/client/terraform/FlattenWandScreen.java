package dev.watdafawx.foxstweaks.client.terraform;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.ServerConfig;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitSlider;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import io.github.watdafawx.foxui.KitToggleButton;
import io.github.watdafawx.foxui.KitValueButton;
import dev.watdafawx.foxstweaks.terraform.FlattenWandConfig;
import dev.watdafawx.foxstweaks.terraform.FlattenWandItem;
import dev.watdafawx.foxstweaks.terraform.TerraformNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;

/**
 * Compact, AE2-kit side-docked settings & confirmation panel for the Terrain Flattener Wand.
 * Includes 1-click shape presets, recessed sliders (with mouse-wheel nudging), segmented mode
 * buttons, backlit value/toggle pills, live cut/fill stats, and instant-stamp toggle.
 */
public final class FlattenWandScreen extends Screen implements KitScaled {
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen(FoxKit.PREFS, "flatten_wand", 310, 330);

    @Override
    public KitScaleBinding scaleBinding() {
        return SCALE;
    }

    private final InteractionHand hand;
    private FlattenWandConfig cfg;
    private GuiKitTheme theme = FoxKit.PREFS.loadTheme();

    private int panelX, panelY, panelW = 264, panelH;
    private int statsY;
    private int divAfterModeY;
    private int divAfterTargetY;

    @Nullable
    private KitButton rollBtn;
    @Nullable
    private KitDisplayMenu display;

    public FlattenWandScreen(InteractionHand hand, ItemStack stack) {
        super(Component.translatable("screen.foxstweaks.terrain_flattener.title"));
        this.hand = hand;
        this.cfg = FlattenWandItem.getConfig(stack);
    }

    private GuiKitTheme currentTheme() {
        return theme;
    }

    @Override
    protected void init() {
        theme = FoxKit.PREFS.loadTheme();
        boolean isBrush = cfg.mode() == FlattenWandConfig.Mode.BRUSH;
        boolean isCustomY = cfg.targetYMode() == FlattenWandConfig.TargetYMode.CUSTOM;

        int pad = 10;
        int w = panelW - pad * 2;
        panelX = 10;
        panelY = 10;
        int x = panelX + pad;
        int y = panelY + 28;

        // 1) Mode segmented bar: [Brush] [Box] (+ [Instant ON/OFF] in Brush mode)
        if (isBrush) {
            int mW = 48;
            int stampW = w - (mW * 2) - 6;
            addRenderableWidget(new KitButton(this::currentTheme, x, y, mW, 18, Component.literal("Brush"), b -> {})
                    .setSelected(true));
            addRenderableWidget(new KitButton(this::currentTheme, x + mW + 2, y, mW, 18, Component.literal("Box"), b -> {
                cfg = cfg.withMode(FlattenWandConfig.Mode.BOX);
                syncConfig(false);
                rebuildWidgets();
            }));
            KitToggleButton stampBtn = new KitToggleButton(
                    this::currentTheme, x + mW * 2 + 6, y, stampW, 18,
                    Component.literal("Instant"),
                    () -> cfg.instantStamp(),
                    b -> {
                        cfg = cfg.withInstantStamp(!cfg.instantStamp());
                        syncConfig(false);
                        rebuildWidgets();
                    });
            stampBtn.setMessage(Component.literal(cfg.instantStamp() ? "Stamp: ON" : "Preview Only"));
            stampBtn.setTooltip(Tooltip.create(Component.literal(
                    "ON: right-click stamps instantly. OFF: preview only, right-click ground to pin the preview, then right-click air to apply")));
            addRenderableWidget(stampBtn);
        } else {
            int half = (w - 4) / 2;
            addRenderableWidget(new KitButton(this::currentTheme, x, y, half, 18, Component.literal("Brush"), b -> {
                cfg = cfg.withMode(FlattenWandConfig.Mode.BRUSH);
                syncConfig(false);
                rebuildWidgets();
            }));
            addRenderableWidget(new KitButton(this::currentTheme, x + half + 4, y, w - half - 4, 18, Component.literal("Box"), b -> {})
                    .setSelected(true));
        }
        y += 21;

        // 2) 1-click shape presets row
        FlattenWandConfig.Preset[] presets = FlattenWandConfig.Preset.values();
        int gap = 3;
        int pW = (w - gap * (presets.length - 1)) / presets.length;
        for (int i = 0; i < presets.length; i++) {
            FlattenWandConfig.Preset p = presets[i];
            int px = x + i * (pW + gap);
            int curW = (i == presets.length - 1) ? (x + w - px) : pW;
            KitButton pb = new KitButton(this::currentTheme, px, y, curW, 16, Component.literal(p.label), b -> {
                cfg = cfg.withPreset(p);
                syncConfig(false);
                rebuildWidgets();
            }).setSelected(p.matches(cfg));
            pb.setTooltip(Tooltip.create(Component.literal(switch (p) {
                case BUILD_PAD -> "Flat build pad with soft feathered edges";
                case GENTLE_GRADE -> "Softly lowers hills and fills dips";
                case NATURAL -> "World-like rolling hills & organic contours";
                case SMOOTH_ONLY -> "Blurs jagged cliffs without changing height";
                case CRISP_LEVEL -> "Hard, exact flat level with no feathering";
            })));
            addRenderableWidget(pb);
        }
        y += 19;
        divAfterModeY = y;
        y += 5;

        // 3) Recessed sliders
        int maxR = Math.max(8, ServerConfig.flattenWandMaxRadius());
        if (isBrush) {
            KitSlider rSlider = new KitSlider(this::currentTheme, x, y, w, 14, "Radius", 4, maxR,
                    Mth.clamp(cfg.radius(), 4, maxR), " blk", 0xFF56B4E9, v -> {
                cfg = cfg.withRadius(v);
                syncConfig(false);
            });
            rSlider.setTooltip(Tooltip.create(Component.literal("Brush radius (or Shift+Scroll in world)")));
            addRenderableWidget(rSlider);
            y += 16;
        }
        KitSlider flatSlider = new KitSlider(this::currentTheme, x, y, w, 14, "Flatness", 0, 100,
                Math.round(cfg.flatness() * 100), "%", 0xFFF3C669, v -> {
            cfg = cfg.withFlatness(v / 100.0F);
            syncConfig(false);
        });
        flatSlider.setTooltip(Tooltip.create(Component.literal("How strongly terrain pulls toward Target Y")));
        addRenderableWidget(flatSlider);
        y += 16;

        KitSlider smoothSlider = new KitSlider(this::currentTheme, x, y, w, 14, "Smoothness", 0, 100,
                Math.round(cfg.smoothness() * 100), "%", 0xFF66D9A0, v -> {
            cfg = cfg.withSmoothness(v / 100.0F);
            syncConfig(false);
        });
        smoothSlider.setTooltip(Tooltip.create(Component.literal("Gaussian blur that melts sharp cliffs and holes")));
        addRenderableWidget(smoothSlider);
        y += 16;

        KitSlider featherSlider = new KitSlider(this::currentTheme, x, y, w, 14, "Edge Feather", 0, 100,
                Math.round(cfg.feather() * 100), "%", 0xFF7DC4FF, v -> {
            cfg = cfg.withFeather(v / 100.0F);
            syncConfig(false);
        });
        featherSlider.setTooltip(Tooltip.create(Component.literal("Blends edges smoothly into surrounding terrain")));
        addRenderableWidget(featherSlider);
        y += 16;

        int rollW = 36;
        KitSlider noiseSlider = new KitSlider(this::currentTheme, x, y, w - rollW - 3, 14, "Natural Noise", 0, 100,
                Math.round(cfg.naturalNoise() * 100), "%", 0xFFA3E635, v -> {
            cfg = cfg.withNaturalNoise(v / 100.0F);
            if (rollBtn != null)
                rollBtn.active = cfg.naturalNoise() > 0.001F;
            syncConfig(false);
        });
        noiseSlider.setTooltip(Tooltip.create(Component.literal("Adds Minecraft-like rolling hills & organic relief")));
        addRenderableWidget(noiseSlider);

        rollBtn = new KitButton(this::currentTheme, x + w - rollW, y, rollW, 14, Component.literal("Roll"), b -> {
            cfg = cfg.withNoiseSeed(cfg.noiseSeed() + 1);
            if (rollBtn != null)
                rollBtn.setTooltip(Tooltip.create(Component.literal("Roll a new natural hill pattern (seed #" + cfg.noiseSeed() + ")")));
            syncConfig(false);
        });
        rollBtn.active = cfg.naturalNoise() > 0.001F;
        rollBtn.setTooltip(Tooltip.create(Component.literal("Roll a new natural hill pattern (seed #" + cfg.noiseSeed() + ")")));
        addRenderableWidget(rollBtn);
        y += 18;

        // 4) Target Y segmented row (+ stepper when Custom)
        int segW = isCustomY ? 45 : (w - 6) / 3;
        int sx = x;
        for (FlattenWandConfig.TargetYMode tm : FlattenWandConfig.TargetYMode.values()) {
            String lbl = switch (tm) {
                case CLICKED -> "Aimed";
                case AVERAGE -> "Avg Y";
                case CUSTOM -> "Custom";
            };
            int cw = (!isCustomY && tm == FlattenWandConfig.TargetYMode.CUSTOM) ? (x + w - sx) : segW;
            addRenderableWidget(new KitButton(this::currentTheme, sx, y, cw, 16, Component.literal(lbl), b -> {
                cfg = cfg.withTargetYMode(tm);
                if (tm == FlattenWandConfig.TargetYMode.CUSTOM && cfg.pos1().isPresent()) {
                    cfg = cfg.withCustomY(cfg.pos1().get().getY());
                }
                syncConfig(false);
                rebuildWidgets();
            }).setSelected(cfg.targetYMode() == tm));
            sx += cw + 3;
        }
        if (isCustomY) {
            int remX = sx + 1;
            int remW = (x + w) - remX;
            int stepW = 16;
            int valW = Math.max(26, remW - stepW * 2 - 4);
            addRenderableWidget(new KitButton(this::currentTheme, remX, y, stepW, 16, Component.literal("-"), b -> {
                cfg = cfg.withCustomY(Mth.clamp(cfg.customY() - (hasShiftDown() ? 5 : 1), -60, 315));
                syncConfig(false);
                rebuildWidgets();
            }));
            KitButton yValBtn = new KitButton(this::currentTheme, remX + stepW + 2, y, valW, 16,
                    Component.literal("Y=" + cfg.customY()), b -> {
                if (cfg.pos1().isPresent()) {
                    cfg = cfg.withCustomY(cfg.pos1().get().getY());
                    syncConfig(false);
                    rebuildWidgets();
                }
            }).setSelected(true).setOnScroll(dir -> {
                int step = hasShiftDown() ? 5 : 1;
                cfg = cfg.withCustomY(Mth.clamp(cfg.customY() + dir * step, -60, 315));
                syncConfig(false);
                rebuildWidgets();
            });
            yValBtn.setTooltip(Tooltip.create(Component.literal("Click to snap to Pos1 Y · Scroll to nudge (Shift = 5)")));
            addRenderableWidget(yValBtn);
            addRenderableWidget(new KitButton(this::currentTheme, remX + stepW + 2 + valW + 2, y, stepW, 16, Component.literal("+"), b -> {
                cfg = cfg.withCustomY(Mth.clamp(cfg.customY() + (hasShiftDown() ? 5 : 1), -60, 315));
                syncConfig(false);
                rebuildWidgets();
            }));
        }
        y += 19;
        divAfterTargetY = y;
        y += 5;

        // 5) Environment & safety pills (2x2 compact grid)
        int halfW = (w - 4) / 2;
        KitValueButton treesBtn = new KitValueButton(
                this::currentTheme, x, y, halfW, 18,
                Component.literal("Trees"),
                () -> Component.literal(shortTreeLabel(cfg.treeMode())),
                () -> switch (cfg.treeMode()) {
                    case REMOVE -> GuiKitTheme.PILL_AMBER;
                    case KEEP -> GuiKitTheme.PILL_SAPPHIRE;
                    case REPLANT -> GuiKitTheme.PILL_ON;
                },
                b -> {
                    cfg = cfg.withTreeMode(cfg.treeMode().next());
                    syncConfig(false);
                    rebuildWidgets();
                }).setMinPillWidth(44);
        treesBtn.setMessage(Component.literal("Trees: " + shortTreeLabel(cfg.treeMode())));
        addRenderableWidget(treesBtn);

        KitValueButton waterBtn = new KitValueButton(
                this::currentTheme, x + halfW + 4, y, w - halfW - 4, 18,
                Component.literal("Water"),
                () -> Component.literal(shortWaterLabel(cfg.waterMode())),
                () -> switch (cfg.waterMode()) {
                    case FILL -> GuiKitTheme.PILL_AMBER;
                    case KEEP -> GuiKitTheme.PILL_SAPPHIRE;
                    case LEVEL -> GuiKitTheme.PILL_TEAL;
                },
                b -> {
                    cfg = cfg.withWaterMode(cfg.waterMode().next());
                    syncConfig(false);
                    rebuildWidgets();
                }).setMinPillWidth(44);
        waterBtn.setMessage(Component.literal("Water: " + cfg.waterMode().label));
        addRenderableWidget(waterBtn);
        y += 20;

        KitToggleButton natBtn = new KitToggleButton(
                this::currentTheme, x, y, halfW, 18,
                Component.literal("Natural"),
                () -> cfg.naturalOnly(),
                b -> {
                    cfg = cfg.withNaturalOnly(!cfg.naturalOnly());
                    syncConfig(false);
                    rebuildWidgets();
                });
        natBtn.setMessage(Component.literal("Natural: " + (cfg.naturalOnly() ? "ON" : "OFF")));
        addRenderableWidget(natBtn);

        KitToggleButton beBtn = new KitToggleButton(
                this::currentTheme, x + halfW + 4, y, w - halfW - 4, 18,
                Component.literal("Keep chests"),
                () -> cfg.protectBlockEntities(),
                b -> {
                    cfg = cfg.withProtectBlockEntities(!cfg.protectBlockEntities());
                    syncConfig(false);
                    rebuildWidgets();
                }).setWarnWhenOff(true);
        beBtn.setMessage(Component.literal("Keep chests: " + (cfg.protectBlockEntities() ? "ON" : "OFF")));
        addRenderableWidget(beBtn);
        y += 22;

        // Space for recessed live stats bar (14px)
        statsY = y;
        y += 18;

        // 6) Bottom actions: [Flatten/Sculpt Now] [Clear] [Undo]
        int clearW = 44;
        int undoW = 44;
        int applyW = w - clearW - undoW - 6;
        String applyLabel = cfg.naturalNoise() > 0.01F ? "Sculpt Now" : "Flatten Now";
        KitButton applyBtn = new KitButton(this::currentTheme, x, y, applyW, 18, Component.literal(applyLabel), b -> {
            syncConfig(true);
            TerraformPreviewRenderer.invalidateFlattenCache();
            onClose();
        });
        applyBtn.active = cfg.hasSelection();
        addRenderableWidget(applyBtn);

        addRenderableWidget(new KitButton(this::currentTheme, x + applyW + 3, y, clearW, 18, Component.literal("Clear"), b -> {
            cfg = cfg.cleared();
            syncConfig(false);
            TerraformPreviewRenderer.clearCache();
            MapPreviewBridge.clear();
            rebuildWidgets();
        }));

        KitButton undoBtn = new KitButton(this::currentTheme, x + applyW + 3 + clearW + 3, y, undoW, 18, Component.literal("Undo"), b -> {
            TerraformClient.triggerUndo(false);
        });
        undoBtn.setTooltip(Tooltip.create(Component.literal("Undo last edit (in world: Shift+LClick or Ctrl+Z)")));
        addRenderableWidget(undoBtn);

        display = new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, this::currentTheme, this::setThemeMode, SCALE);
        addRenderableWidget(display.trigger(panelX + panelW - pad - 16, panelY + 5, 16));

        panelH = (y + 18 + 9) - panelY;
    }

    private void setThemeMode(GuiKitTheme.Mode mode) {
        FoxKit.PREFS.saveThemeMode(mode);
        theme = FoxKit.PREFS.loadTheme();
    }

    private static String shortTreeLabel(FlattenWandConfig.TreeMode m) {
        return switch (m) {
            case REMOVE -> "Remove";
            case KEEP -> "Keep";
            case REPLANT -> "Replant";
        };
    }

    private static String shortWaterLabel(FlattenWandConfig.WaterMode m) {
        return switch (m) {
            case FILL -> "Fill";
            case KEEP -> "Keep";
            case LEVEL -> "Smooth";
        };
    }

    private void syncConfig(boolean applyNow) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            ItemStack held = mc.player.getItemInHand(hand);
            if (held.getItem() instanceof FlattenWandItem) {
                FlattenWandItem.setConfig(held, cfg);
            }
        }
        PacketDistributor.sendToServer(new TerraformNetwork.UpdateFlattenWandPayload(hand == InteractionHand.MAIN_HAND, cfg, applyNow));
    }

    /** The preview is in the world. */
    @Override
    public boolean blursWorld() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Side-docked AE2-kit panel with no fullscreen dim so the live 3D terrain preview stays crystal clear.
        theme.drawPanel(g, panelX, panelY, panelW, panelH);

        // Header title + compact colour legend left of theme toggle
        g.drawString(font, title, panelX + 10, panelY + 8, theme.text, false);
        int lx = panelX + panelW - 118;
        g.fill(lx, panelY + 10, lx + 4, panelY + 14, 0xFF40F273);
        g.drawString(font, "Fill", lx + 6, panelY + 8, theme.muted, false);
        lx += 27;
        g.fill(lx, panelY + 10, lx + 4, panelY + 14, 0xFFFF7A29);
        g.drawString(font, "Cut", lx + 6, panelY + 8, theme.muted, false);
        lx += 27;
        g.fill(lx, panelY + 10, lx + 4, panelY + 14, 0xFF59CCFF);
        g.drawString(font, "Flat", lx + 6, panelY + 8, theme.muted, false);

        theme.drawDivider(g, panelX + 10, panelY + 23, panelW - 20);
        theme.drawDivider(g, panelX + 10, divAfterModeY, panelW - 20);
        theme.drawDivider(g, panelX + 10, divAfterTargetY, panelW - 20);

        // Recessed live stats bar just above bottom actions
        int sx = panelX + 10;
        int sw = panelW - 20;
        theme.drawInsetFrame(g, sx, statsY, sw, 13, 0xFF151822);
        var stats = TerraformPreviewRenderer.lastFlattenStats();
        if (cfg.hasSelection() && stats != null) {
            String leftText = "Y=" + stats.targetY() + " (" + stats.columns() + " cols)";
            String fill = "+" + stats.fillBlocks();
            String cut = "-" + stats.cutBlocks();
            g.drawString(font, leftText, sx + 4, statsY + 3, 0xFFD0D8E8, false);
            int rx = sx + sw - 4;
            int cutW = font.width(cut);
            rx -= cutW;
            g.drawString(font, cut, rx, statsY + 3, 0xFFFF9054, false);
            rx -= 6;
            int fillW = font.width(fill);
            rx -= fillW;
            g.drawString(font, fill, rx, statsY + 3, 0xFF6EFF92, false);
        } else {
            String hint = cfg.mode() == FlattenWandConfig.Mode.BRUSH
                    ? (cfg.instantStamp() ? "Aim & RClick to stamp · Shift+Scroll r" : "RClick ground to preview brush")
                    : "RClick 2 corners to select box";
            String clipped = font.plainSubstrByWidth(hint, sw - 8);
            g.drawString(font, clipped, sx + (sw - font.width(clipped)) / 2, statsY + 3, 0xFFAAB4C8, false);
        }

        // High-contrast warning pill below panel when safety toggles are off
        if (!cfg.protectBlockEntities()) {
            Component warn = Component.literal("Warning: Chests/machines lose items on Undo!");
            theme.drawPill(g, font, panelX, panelY + panelH + 4, panelW, 13, warn, GuiKitTheme.PILL_OFF);
        } else if (!cfg.naturalOnly()) {
            Component note = Component.literal("Note: Player blocks may be overwritten");
            theme.drawPill(g, font, panelX, panelY + panelH + 4, panelW, 13, note, GuiKitTheme.PILL_AMBER);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_Z && Screen.hasControlDown()) {
            TerraformClient.triggerUndo(false);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
