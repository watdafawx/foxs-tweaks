package dev.watdafawx.foxstweaks.client.terraform;

import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.terraform.FlattenWandConfig;
import dev.watdafawx.foxstweaks.terraform.FlattenWandItem;
import dev.watdafawx.foxstweaks.terraform.TerraformNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.function.IntConsumer;

/**
 * Compact, dark-themed side-docked settings & confirmation panel for the Terrain Flattener Wand.
 * Includes 1-click shape presets, slim styled sliders (with mouse-wheel nudging), segmented mode
 * pills, live cut/fill stats, and instant-stamp toggle.
 */
public final class FlattenWandScreen extends Screen {
    private static final int BG = 0xDE12161F;
    private static final int BORDER = 0xFF334056;
    private static final int SECTION_LABEL = 0xFF7F90A8;
    private static final int TEXT = 0xFFEAF0F7;
    private static final int MUTED = 0xFF9AA8BC;
    private static final int PILL_BG = 0xFF1B2230;
    private static final int PILL_HOVER = 0xFF263145;
    private static final int PILL_ACTIVE = 0xFF2D4B66;
    private static final int PILL_ACTIVE_BORDER = 0xFF56B4E9;
    private static final int ACCENT_GOLD = 0xFFF3C669;
    private static final int APPLY_BG = 0xFF1F5A42;
    private static final int APPLY_HOVER = 0xFF287354;
    private static final int APPLY_BORDER = 0xFF4ADE80;
    private static final int WARN_BG = 0xFF4C2226;

    private final InteractionHand hand;
    private FlattenWandConfig cfg;

    private int panelX, panelY, panelW = 252, panelH;
    @Nullable
    private PillButton rollBtn;

    public FlattenWandScreen(InteractionHand hand, ItemStack stack) {
        super(Component.translatable("screen.foxstweaks.terrain_flattener.title"));
        this.hand = hand;
        this.cfg = FlattenWandItem.getConfig(stack);
    }

    @Override
    protected void init() {
        boolean isBrush = cfg.mode() == FlattenWandConfig.Mode.BRUSH;
        boolean isCustomY = cfg.targetYMode() == FlattenWandConfig.TargetYMode.CUSTOM;

        int pad = 10;
        int w = panelW - pad * 2;
        panelX = 10;
        panelY = 10;
        int x = panelX + pad;
        int y = panelY + 24;

        // 1) Mode segmented bar: [Brush] [Box] (+ [Stamp: ON] in Brush mode)
        if (isBrush) {
            int mW = 54;
            int stampW = w - (mW * 2) - 6;
            addRenderableWidget(new PillButton(x, y, mW, 15, "Brush", true, () -> {}));
            addRenderableWidget(new PillButton(x + mW + 2, y, mW, 15, "Box", false, () -> {
                cfg = cfg.withMode(FlattenWandConfig.Mode.BOX);
                syncConfig(false);
                rebuildWidgets();
            }));
            PillButton stampBtn = new PillButton(x + mW * 2 + 6, y, stampW, 15,
                    cfg.instantStamp() ? "Stamp: ON" : "Preview Only", cfg.instantStamp(), () -> {
                cfg = cfg.withInstantStamp(!cfg.instantStamp());
                syncConfig(false);
                rebuildWidgets();
            });
            stampBtn.tooltip = cfg.instantStamp()
                    ? "Right-click ground to stamp immediately"
                    : "Right-click ground to pin preview, then right-click air to apply";
            addRenderableWidget(stampBtn);
        } else {
            int half = (w - 3) / 2;
            addRenderableWidget(new PillButton(x, y, half, 15, "Brush", false, () -> {
                cfg = cfg.withMode(FlattenWandConfig.Mode.BRUSH);
                syncConfig(false);
                rebuildWidgets();
            }));
            addRenderableWidget(new PillButton(x + half + 3, y, w - half - 3, 15, "Box", true, () -> {}));
        }
        y += 20;

        // 2) 1-click shape presets row
        FlattenWandConfig.Preset[] presets = FlattenWandConfig.Preset.values();
        int gap = 3;
        int pW = (w - gap * (presets.length - 1)) / presets.length;
        for (int i = 0; i < presets.length; i++) {
            FlattenWandConfig.Preset p = presets[i];
            int px = x + i * (pW + gap);
            int curW = (i == presets.length - 1) ? (x + w - px) : pW;
            PillButton pb = new PillButton(px, y, curW, 14, p.label, p.matches(cfg), () -> {
                cfg = cfg.withPreset(p);
                syncConfig(false);
                rebuildWidgets();
            });
            pb.tooltip = switch (p) {
                case BUILD_PAD -> "Flat build pad with soft feathered edges";
                case GENTLE_GRADE -> "Softly lowers hills and fills dips";
                case NATURAL -> "World-like rolling hills & organic contours";
                case SMOOTH_ONLY -> "Blurs jagged cliffs without changing height";
                case CRISP_LEVEL -> "Hard, exact flat level with no feathering";
            };
            addRenderableWidget(pb);
        }
        y += 19;

        // 3) Slim sliders
        int maxR = Math.max(8, ServerConfig.flattenWandMaxRadius());
        if (isBrush) {
            SlimSlider rSlider = new SlimSlider(x, y, w, 14, "Radius", 4, maxR, Mth.clamp(cfg.radius(), 4, maxR),
                    " blk", 0xFF56B4E9, v -> {
                cfg = cfg.withRadius(v);
                syncConfig(false);
            });
            rSlider.tooltip = "Brush radius (or Shift+Scroll in world)";
            addRenderableWidget(rSlider);
            y += 17;
        }
        SlimSlider flatSlider = new SlimSlider(x, y, w, 14, "Flatness", 0, 100, Math.round(cfg.flatness() * 100),
                "%", 0xFFF3C669, v -> {
            cfg = cfg.withFlatness(v / 100.0F);
            syncConfig(false);
        });
        flatSlider.tooltip = "How strongly terrain pulls toward Target Y";
        addRenderableWidget(flatSlider);
        y += 17;
        SlimSlider smoothSlider = new SlimSlider(x, y, w, 14, "Smoothness", 0, 100, Math.round(cfg.smoothness() * 100),
                "%", 0xFF66D9A0, v -> {
            cfg = cfg.withSmoothness(v / 100.0F);
            syncConfig(false);
        });
        smoothSlider.tooltip = "Gaussian blur that melts sharp cliffs and holes";
        addRenderableWidget(smoothSlider);
        y += 17;
        SlimSlider featherSlider = new SlimSlider(x, y, w, 14, "Edge Feather", 0, 100, Math.round(cfg.feather() * 100),
                "%", 0xFF7DC4FF, v -> {
            cfg = cfg.withFeather(v / 100.0F);
            syncConfig(false);
        });
        featherSlider.tooltip = "Blends edges smoothly into surrounding terrain";
        addRenderableWidget(featherSlider);
        y += 17;

        int rollW = 34;
        SlimSlider noiseSlider = new SlimSlider(x, y, w - rollW - 3, 14, "Natural Noise", 0, 100,
                Math.round(cfg.naturalNoise() * 100), "%", 0xFFA3E635, v -> {
            cfg = cfg.withNaturalNoise(v / 100.0F);
            if (rollBtn != null) rollBtn.active = cfg.naturalNoise() > 0.001F;
            syncConfig(false);
        });
        noiseSlider.tooltip = "Adds Minecraft-like rolling hills & organic relief";
        addRenderableWidget(noiseSlider);

        rollBtn = new PillButton(x + w - rollW, y, rollW, 14, "Roll", false, () -> {
            cfg = cfg.withNoiseSeed(cfg.noiseSeed() + 1);
            if (rollBtn != null) rollBtn.tooltip = "Roll a new natural hill pattern (seed #" + cfg.noiseSeed() + ")";
            syncConfig(false);
        });
        rollBtn.active = cfg.naturalNoise() > 0.001F;
        rollBtn.tooltip = "Roll a new natural hill pattern (seed #" + cfg.noiseSeed() + ")";
        addRenderableWidget(rollBtn);
        y += 20;

        // 4) Target Y segmented row (+ stepper when Custom)
        int segW = isCustomY ? 44 : (w - 6) / 3;
        int sx = x;
        for (FlattenWandConfig.TargetYMode tm : FlattenWandConfig.TargetYMode.values()) {
            String lbl = switch (tm) {
                case CLICKED -> "Aimed";
                case AVERAGE -> "Avg Y";
                case CUSTOM -> "Custom";
            };
            int cw = (!isCustomY && tm == FlattenWandConfig.TargetYMode.CUSTOM) ? (x + w - sx) : segW;
            addRenderableWidget(new PillButton(sx, y, cw, 14, lbl, cfg.targetYMode() == tm, () -> {
                cfg = cfg.withTargetYMode(tm);
                if (tm == FlattenWandConfig.TargetYMode.CUSTOM && cfg.pos1().isPresent()) {
                    cfg = cfg.withCustomY(cfg.pos1().get().getY());
                }
                syncConfig(false);
                rebuildWidgets();
            }));
            sx += cw + 3;
        }
        if (isCustomY) {
            int remX = sx + 2;
            int remW = (x + w) - remX;
            int stepW = 15;
            int valW = Math.max(24, remW - stepW * 2 - 4);
            addRenderableWidget(new PillButton(remX, y, stepW, 14, "-", false, () -> {
                cfg = cfg.withCustomY(Mth.clamp(cfg.customY() - (hasShiftDown() ? 5 : 1), -60, 315));
                syncConfig(false);
                rebuildWidgets();
            }));
            PillButton yValBtn = new PillButton(remX + stepW + 2, y, valW, 14, "Y=" + cfg.customY(), true, () -> {
                if (cfg.pos1().isPresent()) {
                    cfg = cfg.withCustomY(cfg.pos1().get().getY());
                    syncConfig(false);
                    rebuildWidgets();
                }
            });
            yValBtn.tooltip = "Click to snap to Pos1 Y · Scroll to nudge (Shift = 5)";
            yValBtn.onScroll = dir -> {
                int step = hasShiftDown() ? 5 : 1;
                cfg = cfg.withCustomY(Mth.clamp(cfg.customY() + dir * step, -60, 315));
                syncConfig(false);
                rebuildWidgets();
            };
            addRenderableWidget(yValBtn);
            addRenderableWidget(new PillButton(remX + stepW + 2 + valW + 2, y, stepW, 14, "+", false, () -> {
                cfg = cfg.withCustomY(Mth.clamp(cfg.customY() + (hasShiftDown() ? 5 : 1), -60, 315));
                syncConfig(false);
                rebuildWidgets();
            }));
        }
        y += 19;

        // 5) Environment & safety pills (2x2 compact grid)
        int halfW = (w - 4) / 2;
        addRenderableWidget(new PillButton(x, y, halfW, 14, "Trees: " + shortTreeLabel(cfg.treeMode()), false, () -> {
            cfg = cfg.withTreeMode(cfg.treeMode().next());
            syncConfig(false);
            rebuildWidgets();
        }));
        addRenderableWidget(new PillButton(x + halfW + 4, y, w - halfW - 4, 14, "Water: " + cfg.waterMode().label, false, () -> {
            cfg = cfg.withWaterMode(cfg.waterMode().next());
            syncConfig(false);
            rebuildWidgets();
        }));
        y += 17;

        addRenderableWidget(new PillButton(x, y, halfW, 14, "Natural: " + (cfg.naturalOnly() ? "ON" : "OFF"),
                cfg.naturalOnly(), () -> {
            cfg = cfg.withNaturalOnly(!cfg.naturalOnly());
            syncConfig(false);
            rebuildWidgets();
        }));
        PillButton beBtn = new PillButton(x + halfW + 4, y, w - halfW - 4, 14,
                "Protect BEs: " + (cfg.protectBlockEntities() ? "ON" : "OFF"), cfg.protectBlockEntities(), () -> {
            cfg = cfg.withProtectBlockEntities(!cfg.protectBlockEntities());
            syncConfig(false);
            rebuildWidgets();
        });
        beBtn.warnWhenOff = true;
        addRenderableWidget(beBtn);
        y += 20;

        // Space for live stats bar (12px)
        y += 14;

        // 6) Bottom actions: [Flatten/Sculpt Now] [Clear] [Undo]
        int clearW = 42;
        int undoW = 42;
        int applyW = w - clearW - undoW - 6;
        String applyLabel = cfg.naturalNoise() > 0.01F ? "Sculpt Now" : "Flatten Now";
        PillButton applyBtn = new PillButton(x, y, applyW, 17, applyLabel, cfg.hasSelection(), () -> {
            syncConfig(true);
            TerraformPreviewRenderer.invalidateFlattenCache();
            onClose();
        });
        applyBtn.primary = true;
        applyBtn.active = cfg.hasSelection();
        addRenderableWidget(applyBtn);

        addRenderableWidget(new PillButton(x + applyW + 3, y, clearW, 17, "Clear", false, () -> {
            cfg = cfg.cleared();
            syncConfig(false);
            TerraformPreviewRenderer.clearCache();
            MapPreviewBridge.clear();
            rebuildWidgets();
        }));

        PillButton undoBtn = new PillButton(x + applyW + 3 + clearW + 3, y, undoW, 17, "Undo", false, () -> {
            TerraformClient.triggerUndo(false);
        });
        undoBtn.tooltip = "Undo last edit (in world: Shift+LClick or Ctrl+Z)";
        addRenderableWidget(undoBtn);

        panelH = (y + 17 + 9) - panelY;
    }

    private static String shortTreeLabel(FlattenWandConfig.TreeMode m) {
        return switch (m) {
            case REMOVE -> "Remove";
            case KEEP -> "Keep";
            case REPLANT -> "Replant";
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

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Side-docked panel with no fullscreen dim so the live 3D terrain preview stays crystal clear.
        g.fill(panelX, panelY, panelX + panelW, panelY + panelH, BG);
        g.renderOutline(panelX, panelY, panelW, panelH, BORDER);
        g.fill(panelX + 1, panelY + 1, panelX + panelW - 1, panelY + 20, 0xFF181E2B);
        g.fill(panelX + 1, panelY + 20, panelX + panelW - 1, panelY + 21, 0xFF283347);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);

        // Header title + color legend dots
        g.drawString(font, "Terrain Flattener", panelX + 10, panelY + 6, ACCENT_GOLD, false);
        int lx = panelX + panelW - 92;
        g.fill(lx, panelY + 8, lx + 5, panelY + 13, 0xFF40F273);
        g.drawString(font, "Fill", lx + 7, panelY + 6, MUTED, false);
        lx += 28;
        g.fill(lx, panelY + 8, lx + 5, panelY + 13, 0xFFFF7A29);
        g.drawString(font, "Cut", lx + 7, panelY + 6, MUTED, false);
        lx += 28;
        g.fill(lx, panelY + 8, lx + 5, panelY + 13, 0xFF59CCFF);
        g.drawString(font, "Flat", lx + 7, panelY + 6, MUTED, false);

        // Live stats bar just above action buttons
        int statsY = panelY + panelH - 39;
        int sx = panelX + 10;
        int sw = panelW - 20;
        g.fill(sx, statsY, sx + sw, statsY + 11, 0xFF161C27);
        var stats = TerraformPreviewRenderer.lastFlattenStats();
        if (cfg.hasSelection() && stats != null) {
            String left = "Y=" + stats.targetY() + " (" + stats.columns() + " cols)";
            String fill = "+" + stats.fillBlocks();
            String cut = "-" + stats.cutBlocks();
            g.drawString(font, left, sx + 4, statsY + 2, MUTED, false);
            int rx = sx + sw - 4;
            int cutW = font.width(cut);
            rx -= cutW;
            g.drawString(font, cut, rx, statsY + 2, 0xFFFF8844, false);
            rx -= 6;
            int fillW = font.width(fill);
            rx -= fillW;
            g.drawString(font, fill, rx, statsY + 2, 0xFF55EE88, false);
        } else {
            String hint = cfg.mode() == FlattenWandConfig.Mode.BRUSH
                    ? (cfg.instantStamp() ? "Aim & RClick to stamp · Shift+Scroll r" : "RClick ground to preview brush")
                    : "RClick 2 corners to select box";
            g.drawCenteredString(font, hint, panelX + panelW / 2, statsY + 2, SECTION_LABEL);
        }

        if (!cfg.protectBlockEntities()) {
            g.drawString(font, "Warning: Chests/machines lose items on Undo!", panelX + 6, panelY + panelH + 4, 0xFFFF6655);
        } else if (!cfg.naturalOnly()) {
            g.drawString(font, "Note: Player blocks may be overwritten", panelX + 6, panelY + panelH + 4, 0xFFFFCC55);
        }

        // Hover tooltip for active widget
        for (var child : children()) {
            if (child instanceof PillButton pb && pb.isHovered() && pb.tooltip != null) {
                g.renderTooltip(font, Component.literal(pb.tooltip), mouseX, mouseY);
                break;
            }
            if (child instanceof SlimSlider sl && sl.isHovered() && sl.tooltip != null) {
                g.renderTooltip(font, Component.literal(sl.tooltip), mouseX, mouseY);
                break;
            }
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

    private static final class PillButton extends AbstractWidget {
        private final boolean selected;
        private final Runnable onPress;
        boolean primary;
        boolean warnWhenOff;
        @Nullable
        String tooltip;
        @Nullable
        IntConsumer onScroll;

        PillButton(int x, int y, int w, int h, String label, boolean selected, Runnable onPress) {
            super(x, y, w, h, Component.literal(label));
            this.selected = selected;
            this.onPress = onPress;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int bg;
            int border;
            int textCol;
            if (!active) {
                bg = 0xFF171C26;
                border = 0xFF252D3D;
                textCol = 0xFF5C687C;
            } else if (primary) {
                bg = isHovered ? APPLY_HOVER : APPLY_BG;
                border = APPLY_BORDER;
                textCol = 0xFFFFFFFF;
            } else if (warnWhenOff && !selected) {
                bg = isHovered ? 0xFF662D33 : WARN_BG;
                border = 0xFFFF6655;
                textCol = 0xFFFFB0A8;
            } else if (selected) {
                bg = isHovered ? 0xFF35597A : PILL_ACTIVE;
                border = PILL_ACTIVE_BORDER;
                textCol = 0xFFFFFFFF;
            } else {
                bg = isHovered ? PILL_HOVER : PILL_BG;
                border = 0xFF2D384C;
                textCol = TEXT;
            }
            g.fill(getX(), getY(), getX() + width, getY() + height, bg);
            g.renderOutline(getX(), getY(), width, height, border);
            Font f = Minecraft.getInstance().font;
            g.drawCenteredString(f, getMessage(), getX() + width / 2, getY() + (height - 8) / 2, textCol);
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            if (active) onPress.run();
        }

        @Override
        public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
            if (!isHovered || onScroll == null) return false;
            int dir = scrollY > 0 ? 1 : (scrollY < 0 ? -1 : 0);
            if (dir == 0) return false;
            onScroll.accept(dir);
            return true;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    private static final class SlimSlider extends AbstractWidget {
        private final String label;
        private final int min, max;
        private final String suffix;
        private final int accent;
        private final IntConsumer onChange;
        private int current;
        private boolean dragging;
        @Nullable
        String tooltip;

        SlimSlider(int x, int y, int w, int h, String label, int min, int max, int cur,
                   String suffix, int accent, IntConsumer onChange) {
            super(x, y, w, h, Component.empty());
            this.label = label;
            this.min = min;
            this.max = max;
            this.current = Mth.clamp(cur, min, max);
            this.suffix = suffix;
            this.accent = accent;
            this.onChange = onChange;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            float frac = (float) (current - min) / Math.max(1, max - min);
            int fillW = Math.round((width - 2) * frac);

            g.fill(getX(), getY(), getX() + width, getY() + height, 0xFF151B26);
            if (fillW > 0) {
                int fillCol = (0x44 << 24) | (accent & 0x00FFFFFF);
                g.fill(getX() + 1, getY() + 1, getX() + 1 + fillW, getY() + height - 1, fillCol);
                g.fill(getX() + 1 + Math.max(0, fillW - 2), getY() + 1, getX() + 1 + fillW, getY() + height - 1, accent);
            }
            g.renderOutline(getX(), getY(), width, height, isHovered || dragging ? 0xFF4F6482 : 0xFF2B3548);

            Font f = Minecraft.getInstance().font;
            int ty = getY() + (height - 8) / 2;
            g.drawString(f, label, getX() + 5, ty, TEXT, false);
            String val = current + suffix;
            g.drawString(f, val, getX() + width - 5 - f.width(val), ty, accent, false);
        }

        private void setFromMouse(double mouseX) {
            double frac = Mth.clamp((mouseX - (getX() + 2)) / Math.max(1.0, width - 4), 0.0, 1.0);
            int next = Mth.clamp((int) Math.round(min + frac * (max - min)), min, max);
            if (next != current) {
                current = next;
                onChange.accept(current);
            }
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            dragging = true;
            setFromMouse(mouseX);
        }

        @Override
        protected void onDrag(double mouseX, double mouseY, double dragX, double dragY) {
            if (dragging) setFromMouse(mouseX);
        }

        @Override
        public void onRelease(double mouseX, double mouseY) {
            dragging = false;
        }

        @Override
        public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
            if (!isHovered) return false;
            int step = Screen.hasShiftDown() ? 5 : 1;
            int dir = scrollY > 0 ? 1 : (scrollY < 0 ? -1 : 0);
            if (dir == 0) return false;
            int next = Mth.clamp(current + dir * step, min, max);
            if (next != current) {
                current = next;
                onChange.accept(current);
            }
            return true;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }
}
