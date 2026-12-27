package dev.watdafawx.foxstweaks.client.infuser;

import java.util.List;

import dev.watdafawx.foxstweaks.client.compat.InfuserApothRecipes;
import dev.watdafawx.foxstweaks.infuser.InfuserApothNetwork;
import dev.watdafawx.foxstweaks.infuser.InfuserSyncState;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.Tags;

/**
 * Collapsible Apothic Infusion side panel docked to the left of Enchanting Infuser's screen ({@value #PANEL_W}x{@value #PANEL_H}).
 * Styled with vanilla container bevels and Apothic Enchanting's own native slider graphics (orb icons, dark-tinted
 * capsule bar tracks, bright filled bars and Raven handles directly on the {@code #C6C6C6} panel surface).
 */
final class InfuserPanel extends AbstractWidget {
    static final int PANEL_W = 196;
    static final int PANEL_H = 148;
    static final int BAR_X = 56;
    static final int BAR_W = 110;
    static final int ROW_Y = 25;
    static final int ROW_H = 14;

    private static final ResourceLocation TEX = ResourceLocation.fromNamespaceAndPath("apothic_enchanting", "textures/gui/enchanting_table.png");
    private static final String[] LABELS = {"gui.apothic_enchanting.enchant.eterna", "gui.apothic_enchanting.enchant.quanta", "gui.apothic_enchanting.enchant.arcana"};
    private static final int[] COLORS = {0x2A8F2A, 0xC83232, 0x8A00A0};
    private static final int[] ICON_V = {74, 84, 94};
    private static final int[] TRACK_V = {75, 85, 95};
    private static final int[] BAR_V = {197, 202, 207};
    private static final int[] HANDLE_V = {197, 204, 211};

    private static final int WELL_X = 7;
    private static final int WELL_W = 182;
    private static final int PREVIEW_WELL_Y = 70;
    private static final int PREVIEW_WELL_H = 44;
    private static final int OUT_SLOT_X = 12;
    private static final int OUT_SLOT_Y = 83;

    private final AbstractContainerScreen<?> screen;
    private final Button close;
    private final Button fit;
    private final Button shelves;
    private final Button infuse;
    private final int[] local = new int[3];
    private int dragging = -1;
    private int lastMouseX;
    private int lastMouseY;
    private String lastFitTipKey = "";

    InfuserPanel(AbstractContainerScreen<?> screen, int x, int y, Button close, Button fit, Button shelves, Button infuse) {
        super(x, y, PANEL_W, PANEL_H, Component.translatable("foxstweaks.infuser.mode.infuse"));
        this.screen = screen;
        this.close = close;
        this.fit = fit;
        this.shelves = shelves;
        this.infuse = infuse;
    }

    private int id() {
        return screen.getMenu().containerId;
    }

    /** Values the sliders show: the drag in progress, else the server's effective stats. */
    private float[] shown() {
        var sync = InfuserSyncState.get(id());
        if (dragging >= 0 || sync == null)
            return new float[] {local[0], local[1], local[2]};

        return new float[] {sync.effectiveEterna(), sync.effectiveQuanta(), sync.effectiveArcana()};
    }

    private int cap(int row) {
        var sync = InfuserSyncState.get(id());
        if (sync == null)
            return 100;

        return Mth.clamp(row == 0 ? sync.capEterna() : row == 1 ? sync.capQuanta() : sync.capArcana(), 0, 100);
    }

    /** Snaps the sliders to the next matching infusion recipe for the current item that fits within the caps. */
    void snapToRecipe() {
        var mc = Minecraft.getInstance();
        var input = screen.getMenu().getSlot(0).getItem();
        var targets = fittableTargets(mc, input);
        if (targets.isEmpty())
            return;

        float[] cur = shown();
        int curE = Math.round(cur[0]);
        int curQ = Math.round(cur[1]);
        int curA = Math.round(cur[2]);
        int pick = 0;
        for (int i = 0; i < targets.size(); i++) {
            var t = targets.get(i);
            if (t.eterna() == curE && t.quanta() == curQ && t.arcana() == curA) {
                pick = (i + 1) % targets.size();
                break;
            }
        }
        var target = targets.get(pick);
        InfuserClient.setStats(id(), true, target.eterna(), target.quanta(), target.arcana(), true);
    }

    private List<InfuserApothRecipes.FitTarget> fittableTargets(Minecraft mc, ItemStack input) {
        return InfuserApothRecipes.fitTargets(mc.level, input, cap(0), cap(1), cap(2)).stream()
                .filter(InfuserApothRecipes.FitTarget::withinCaps)
                .toList();
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        var mc = Minecraft.getInstance();
        var font = mc.font;
        var sync = InfuserSyncState.get(id());
        int x0 = getX();
        int y0 = getY();
        lastMouseX = mouseX;
        lastMouseY = mouseY;
        // The screen only forwards a release to the widget under the mouse; end a drag released elsewhere here.
        if (dragging >= 0 && !mc.mouseHandler.isLeftPressed()) {
            dragging = -1;
            InfuserClient.flush();
        }

        drawContainerFrame(g, x0, y0, width, height);

        // Header title
        g.drawString(font, Component.translatable("foxstweaks.infuser.mode.infuse"), x0 + 8, y0 + 7, 0x404040, false);

        float[] values = shown();
        var input = screen.getMenu().getSlot(0).getItem();
        var preview = InfuserApothRecipes.preview(mc.level, input, values[0], values[1], values[2]);
        for (int row = 0; row < 3; row++) {
            int ry = y0 + ROW_Y + row * ROW_H;
            int bx = x0 + BAR_X;
            // Apothic's 7x7 coloured "+" orb icon
            g.blit(TEX, x0 + 8, ry + 1, 8, ICON_V[row], 7, 7, 256, 256);
            // Stat label directly on the #C6C6C6 container surface
            g.drawString(font, Component.translatable(LABELS[row]), x0 + 18, ry, COLORS[row], false);
            // Apothic's native 110x5 dark-shaded rounded capsule track
            g.blit(TEX, bx, ry + 2, 59, TRACK_V[row], BAR_W, 5, 256, 256);
            // Bright filled portion (1:1 native pixels, no horizontal stretching)
            int px = Mth.clamp(Math.round(values[row] * BAR_W / 100F), 0, BAR_W);
            if (px > 0)
                g.blit(TEX, bx, ry + 2, 0, BAR_V[row], px, 5, 256, 256);
            // Cap shading when capped below 100 (e.g. SHELVES mode)
            int cap = cap(row);
            if (cap < 100) {
                int capPx = Mth.clamp(Math.round(cap * BAR_W / 100F), 0, BAR_W);
                g.fill(bx + capPx, ry + 2, bx + BAR_W, ry + 7, 0x70281010);
            }
            // Input recipe's valid range line right beneath the bar
            if (preview.min() != null) {
                int lo = Mth.clamp(Math.round(preview.min()[row] * BAR_W / 100F), 0, BAR_W);
                int hi = preview.max()[row] < 0 ? BAR_W : Mth.clamp(Math.round(preview.max()[row] * BAR_W / 100F), lo, BAR_W);
                g.fill(bx + lo, ry + 8, bx + hi + 1, ry + 9, 0xFF000000 | COLORS[row]);
            }
            // Apothic's 4x7 Raven slider handle
            g.blit(TEX, bx + px - 2, ry + 1, 122, HANDLE_V[row], 4, 7, 256, 256);
            // Numeric value in crisp dark grey on the #C6C6C6 surface
            var text = InfuserClient.fmt(values[row]);
            boolean off = preview.output().isEmpty() && InfuserApothRecipes.outside(preview, row, values[row]);
            g.drawString(font, text, x0 + PANEL_W - 8 - font.width(text), ry, off ? 0xC00000 : 0x404040, false);
            if (mouseY >= ry - 2 && mouseY < ry + 10 && mouseX >= bx - 2 && mouseX <= bx + BAR_W + 2 && sync != null)
                screen.setTooltipForNextRenderPass(Component.translatable("foxstweaks.infuser.cap", cap));
        }

        // Update Fit & Shelves button state
        var targets = fittableTargets(mc, input);
        fit.active = !targets.isEmpty();
        updateFitTooltip(targets);
        if (sync != null)
            shelves.active = !sync.auto();

        renderPreview(g, mc, input, preview, sync, values);
    }

    private void updateFitTooltip(List<InfuserApothRecipes.FitTarget> targets) {
        String key;
        Component tip;
        if (targets.isEmpty()) {
            key = "none";
            tip = Component.translatable("foxstweaks.infuser.fit.none");
        } else {
            var first = targets.get(0);
            key = targets.size() + ":" + first.eterna() + "/" + first.quanta() + "/" + first.arcana();
            tip = Component.translatable(targets.size() > 1 ? "foxstweaks.infuser.fit.cycle" : "foxstweaks.infuser.fit.tip",
                    first.eterna(), first.quanta(), first.arcana());
        }
        if (!key.equals(lastFitTipKey)) {
            lastFitTipKey = key;
            fit.setTooltip(Tooltip.create(tip));
        }
    }

    private void renderPreview(GuiGraphics g, Minecraft mc, ItemStack input, InfuserApothRecipes.Preview preview,
                               InfuserApothNetwork.Sync sync, float[] values) {
        var font = mc.font;
        var player = mc.player;
        int x0 = getX();
        int y0 = getY();
        int lapisCost = sync != null ? sync.lapisCost() : 0;
        String status = sync != null ? sync.status() : "";

        drawInsetWell(g, x0 + WELL_X, y0 + PREVIEW_WELL_Y, WELL_W, PREVIEW_WELL_H, 0xFF202020);
        // Output slot frame (18x18 vanilla recess)
        int sx = x0 + OUT_SLOT_X;
        int sy = y0 + OUT_SLOT_Y;
        drawInsetWell(g, sx, sy, 18, 18, 0xFF8B8B8B);

        int tx = x0 + 35;
        int textW = x0 + WELL_X + WELL_W - 4 - tx;
        Component line1;
        Component line2 = null;
        Component line3 = null;
        ItemStack shownStack = ItemStack.EMPTY;
        boolean ok = false;

        if (input.isEmpty()) {
            line1 = Component.translatable("foxstweaks.infuser.noItem").withStyle(ChatFormatting.GRAY);
            if (sync != null && sync.auto())
                line2 = Component.translatable("foxstweaks.infuser.auto.on").withStyle(ChatFormatting.DARK_GRAY);
        } else if (!preview.anyRecipe()) {
            line1 = Component.translatable("foxstweaks.infuser.noRecipe").withStyle(ChatFormatting.GRAY);
            if (sync != null && sync.auto())
                line2 = Component.translatable("foxstweaks.infuser.auto.on").withStyle(ChatFormatting.DARK_GRAY);
        } else if (preview.output().isEmpty()) {
            shownStack = preview.candidate();
            if (!shownStack.isEmpty()) {
                g.renderItem(shownStack, sx + 1, sy + 1);
                g.renderItemDecorations(font, shownStack, sx + 1, sy + 1);
                g.fill(sx + 1, sy + 1, sx + 17, sy + 17, 0x55AA2020);
            }
            line1 = shownStack.isEmpty()
                    ? Component.translatable("foxstweaks.infuser.outOfRange").withStyle(ChatFormatting.RED)
                    : shownStack.getHoverName().copy().withStyle(ChatFormatting.GOLD);
            // Up to two lines name what is off; with all three off the ranges say it shorter.
            var off = new java.util.ArrayList<Component>();
            for (int row = 0; row < 3; row++)
                if (InfuserApothRecipes.outside(preview, row, values[row]))
                    off.add(Component.translatable("foxstweaks.infuser.statOff", Component.translatable(LABELS[row]),
                            InfuserClient.fmt(values[row]), InfuserApothRecipes.range(preview, row)).withStyle(ChatFormatting.RED));
            boolean named = off.size() == 1 || off.size() == 2;
            line2 = named ? off.get(0) : Component.translatable("foxstweaks.infuser.outOfRange").withStyle(ChatFormatting.RED);
            line3 = off.size() == 2 ? off.get(1) : preview.hint();
        } else {
            shownStack = preview.output();
            g.renderItem(shownStack, sx + 1, sy + 1);
            g.renderItemDecorations(font, shownStack, sx + 1, sy + 1);
            line1 = shownStack.getHoverName();
            boolean creative = player != null && player.getAbilities().instabuild;
            if (!creative && player != null && player.experienceLevel < preview.level()) {
                line2 = Component.translatable("foxstweaks.infuser.needLevel", preview.level()).withStyle(ChatFormatting.RED);
            } else if (!creative && player != null && lapisCost > 0 && lapis(player) < lapisCost) {
                line2 = Component.translatable("foxstweaks.infuser.needLapis", lapisCost).withStyle(ChatFormatting.RED);
            } else {
                line2 = costComponent(preview.level(), lapisCost).withStyle(ChatFormatting.GREEN);
                ok = true;
            }
            if (sync != null && sync.auto())
                line3 = Component.translatable("foxstweaks.infuser.auto.on").withStyle(ChatFormatting.GRAY);
        }

        if ("foxstweaks.infuser.noInput".equals(status))
            line3 = Component.translatable(status).withStyle(ChatFormatting.RED);

        infuse.active = ok;

        int ty = y0 + PREVIEW_WELL_Y + 5;
        drawClipped(g, line1, tx, ty, textW);
        if (line2 != null)
            drawClipped(g, line2, tx, ty + 11, textW);
        if (line3 != null)
            drawClipped(g, line3, tx, ty + 22, textW);

        if (!shownStack.isEmpty() && lastMouseX >= sx && lastMouseX < sx + 18 && lastMouseY >= sy && lastMouseY < sy + 18) {
            var lines = Screen.getTooltipFromItem(mc, shownStack).stream().map(Component::getVisualOrderText).toList();
            screen.setTooltipForNextRenderPass(lines);
        }
    }

    /** Vanilla Minecraft container panel bevel: black 1px notched outer border, white highlight, dark shadow, #C6C6C6 fill. */
    static void drawContainerFrame(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x + 1, y, x + w - 1, y + 1, 0xFF000000);
        g.fill(x + 1, y + h - 1, x + w - 1, y + h, 0xFF000000);
        g.fill(x, y + 1, x + 1, y + h - 1, 0xFF000000);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, 0xFF000000);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFFC6C6C6);
        g.fill(x + 1, y + 1, x + w - 2, y + 3, 0xFFFFFFFF);
        g.fill(x + 1, y + 1, x + 3, y + h - 2, 0xFFFFFFFF);
        g.fill(x + 2, y + h - 3, x + w - 1, y + h - 1, 0xFF555555);
        g.fill(x + w - 3, y + 2, x + w - 1, y + h - 1, 0xFF555555);
        g.fill(x + w - 3, y + 1, x + w - 1, y + 3, 0xFFC6C6C6);
        g.fill(x + 1, y + h - 3, x + 3, y + h - 1, 0xFFC6C6C6);
    }

    /** Vanilla recessed dark well / slot border. */
    private static void drawInsetWell(GuiGraphics g, int x, int y, int w, int h, int fill) {
        g.fill(x, y, x + w - 1, y + 1, 0xFF373737);
        g.fill(x, y, x + 1, y + h - 1, 0xFF373737);
        g.fill(x + 1, y + h - 1, x + w, y + h, 0xFFFFFFFF);
        g.fill(x + w - 1, y + 1, x + w, y + h, 0xFFFFFFFF);
        g.fill(x + w - 1, y, x + w, y + 1, 0xFF8B8B8B);
        g.fill(x, y + h - 1, x + 1, y + h, 0xFF8B8B8B);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
    }

    private void drawClipped(GuiGraphics g, Component text, int x, int y, int maxWidth) {
        var font = Minecraft.getInstance().font;
        if (font.width(text) <= maxWidth) {
            g.drawString(font, text, x, y, 0xFFFFFF, false);
            return;
        }

        g.drawString(font, font.substrByWidth(text, maxWidth - font.width("...")).getString() + "...", x, y,
                text.getStyle().getColor() != null ? text.getStyle().getColor().getValue() : 0xFFFFFF, false);
        if (lastMouseX >= x && lastMouseX < x + maxWidth && lastMouseY >= y - 1 && lastMouseY < y + 9)
            screen.setTooltipForNextRenderPass(text);
    }

    static net.minecraft.network.chat.MutableComponent costComponent(int level, int lapisCost) {
        return lapisCost > 0
                ? Component.translatable("foxstweaks.infuser.cost", level, lapisCost)
                : Component.translatable("foxstweaks.infuser.costLevel", level);
    }

    static int lapis(net.minecraft.world.entity.player.Player player) {
        int n = 0;
        for (ItemStack stack : player.getInventory().items)
            if (stack.is(Tags.Items.ENCHANTING_FUELS))
                n += stack.getCount();
        return n;
    }

    private int rowAt(double mouseX, double mouseY) {
        int bx = getX() + BAR_X;
        for (int row = 0; row < 3; row++) {
            int ry = getY() + ROW_Y + row * ROW_H;
            if (mouseY >= ry - 2 && mouseY < ry + 10 && mouseX >= bx - 3 && mouseX <= bx + BAR_W + 3)
                return row;
        }
        return -1;
    }

    private boolean overButton(double mouseX, double mouseY) {
        return close.isMouseOver(mouseX, mouseY) || fit.isMouseOver(mouseX, mouseY)
                || shelves.isMouseOver(mouseX, mouseY) || infuse.isMouseOver(mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!active || !visible || button != 0)
            return false;

        int row = rowAt(mouseX, mouseY);
        if (row >= 0) {
            float[] now = shown();
            for (int i = 0; i < 3; i++)
                local[i] = Mth.clamp(Mth.floor(now[i]), 0, cap(i));
            dragging = row;
            drag(mouseX);
            return true;
        }
        // Let clicks on the overlaid buttons pass through; swallow clicks on empty panel background so Minecraft
        // does not treat them as outside-GUI drops.
        if (isMouseOver(mouseX, mouseY) && !overButton(mouseX, mouseY))
            return true;

        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (dragging < 0)
            return false;

        drag(mouseX);
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (dragging < 0)
            return false;

        drag(mouseX);
        dragging = -1;
        InfuserClient.flush();
        return true;
    }

    /** Sets the dragged slider from the mouse; queues one packet per tick at most. */
    void drag(double mouseX) {
        int stat = Mth.clamp((int) Math.round((mouseX - (getX() + BAR_X)) * 100.0 / BAR_W), 0, cap(dragging));
        local[dragging] = stat;
        var sync = InfuserSyncState.get(id());
        InfuserClient.setStats(id(), sync == null || sync.infusion(), local[0], local[1], local[2], false);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
