package dev.watdafawx.foxstweaks.client.infuser;

import dev.watdafawx.foxstweaks.client.compat.InfuserApothRecipes;
import dev.watdafawx.foxstweaks.infuser.InfuserSyncState;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.Tags;

/**
 * Infusion-mode panel drawn over the Infuser's enchantment list area (160x70 at +30,+18). Three sliders in the Raven
 * table's look (its bar and handle sprites from {@code apothic_enchanting:textures/gui/enchanting_table.png}, its
 * Eterna/Quanta/Arcana lang keys and colours), one point per pixel, then a preview line: the result of the matching
 * recipe or why there is none, and what it costs. The server decides; this only shows and asks.
 */
final class InfuserPanel extends AbstractWidget {
    private static final ResourceLocation TEX = ResourceLocation.fromNamespaceAndPath("apothic_enchanting", "textures/gui/enchanting_table.png");
    private static final String[] LABELS = {"gui.apothic_enchanting.enchant.eterna", "gui.apothic_enchanting.enchant.quanta", "gui.apothic_enchanting.enchant.arcana"};
    private static final int[] COLORS = {0x3DB53D, 0xFC5454, 0xA800A8};
    private static final int[] BAR_V = {197, 202, 207};
    private static final int[] HANDLE_V = {197, 204, 211};
    static final int BAR_X = 38;
    static final int ROW_Y = 3;
    static final int ROW_H = 12;

    private final AbstractContainerScreen<?> screen;
    private final Button infuse;
    private final int[] local = new int[3];
    private int dragging = -1;
    private int lastMouseX;
    private int lastMouseY;

    InfuserPanel(AbstractContainerScreen<?> screen, int x, int y, Button infuse) {
        super(x, y, 160, 70, Component.translatable("foxstweaks.infuser.mode.infuse"));
        this.screen = screen;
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
        g.fill(x0, y0, x0 + width, y0 + height, 0xF0181818);
        float[] values = shown();
        var input = screen.getMenu().getSlot(0).getItem();
        var preview = InfuserApothRecipes.preview(mc.level, input, values[0], values[1], values[2]);
        for (int row = 0; row < 3; row++) {
            int ry = y0 + ROW_Y + row * ROW_H;
            int bx = x0 + BAR_X;
            g.drawString(font, Component.translatable(LABELS[row]), x0 + 3, ry, COLORS[row], false);
            g.fill(bx - 1, ry, bx + 101, ry + 7, 0xFF000000);
            int px = Mth.clamp(Math.round(values[row]), 0, 100);
            if (px > 0)
                g.blit(TEX, bx, ry + 1, px, 5, 0, BAR_V[row], px * 110 / 100, 5, 256, 256);
            int cap = cap(row);
            if (cap < 100)
                g.fill(bx + cap, ry, bx + 101, ry + 7, 0xA0402020);
            if (preview.min() != null) {
                // The input's recipe range as a line under the bar, so an out-of-range slider shows where to go.
                int lo = Mth.clamp(Mth.ceil(preview.min()[row]), 0, 100);
                int hi = preview.max()[row] < 0 ? 100 : Mth.clamp(Mth.floor(preview.max()[row]), lo, 100);
                g.fill(bx + lo, ry + 8, bx + hi + 1, ry + 9, 0xFF000000 | COLORS[row]);
            }
            g.blit(TEX, bx + px - 2, ry, 122, HANDLE_V[row], 4, 7);
            var text = InfuserClient.fmt(values[row]);
            g.drawString(font, text, x0 + width - 3 - font.width(text), ry, 0xFFFFFF, false);
            if (mouseY >= ry - 1 && mouseY < ry + 9 && mouseX >= bx - 2 && mouseX <= bx + 102 && sync != null)
                screen.setTooltipForNextRenderPass(Component.translatable("foxstweaks.infuser.cap", cap));
        }
        if (sync != null && sync.auto())
            g.drawString(font, Component.translatable("foxstweaks.infuser.auto.on"), x0 + 3, y0 + ROW_Y + 3 * ROW_H - 1, 0x808080, false);

        renderPreview(g, mc, input, preview, sync != null ? sync.lapisCost() : 3, sync != null ? sync.status() : "");
    }

    private void renderPreview(GuiGraphics g, Minecraft mc, ItemStack input, InfuserApothRecipes.Preview preview, int lapisCost, String status) {
        var font = mc.font;
        var player = mc.player;
        int x0 = getX();
        int ty = getY() + 46;
        int tx = x0 + 22;
        // Up to the Infuse button (InfuserClient puts it at panel x + 118).
        int textW = 94;
        Component line1;
        Component line2 = null;
        boolean ok = false;
        if (input.isEmpty()) {
            line1 = Component.translatable("foxstweaks.infuser.noItem").withStyle(ChatFormatting.GRAY);
        } else if (!preview.anyRecipe()) {
            line1 = Component.translatable("foxstweaks.infuser.noRecipe").withStyle(ChatFormatting.GRAY);
        } else if (preview.output().isEmpty()) {
            line1 = Component.translatable("foxstweaks.infuser.outOfRange").withStyle(ChatFormatting.RED);
            line2 = preview.hint();
        } else {
            g.renderItem(preview.output(), x0 + 3, ty);
            g.renderItemDecorations(font, preview.output(), x0 + 3, ty);
            line1 = preview.output().getHoverName();
            boolean creative = player != null && player.getAbilities().instabuild;
            if (!creative && player != null && player.experienceLevel < preview.level()) {
                line2 = Component.translatable("foxstweaks.infuser.needLevel", preview.level()).withStyle(ChatFormatting.RED);
            } else if (!creative && player != null && lapis(player) < lapisCost) {
                line2 = Component.translatable("foxstweaks.infuser.needLapis", lapisCost).withStyle(ChatFormatting.RED);
            } else {
                line2 = Component.translatable("foxstweaks.infuser.cost", preview.level(), lapisCost).withStyle(ChatFormatting.GREEN);
                ok = true;
            }
        }
        if ("foxstweaks.infuser.noInput".equals(status))
            line2 = Component.translatable(status).withStyle(ChatFormatting.RED);
        infuse.active = ok;
        drawClipped(g, line1, tx, ty, textW);
        if (line2 != null)
            drawClipped(g, line2, tx, ty + 10, textW);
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

    private static int lapis(net.minecraft.world.entity.player.Player player) {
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
            if (mouseY >= ry - 2 && mouseY < ry + 9 && mouseX >= bx - 3 && mouseX <= bx + 103)
                return row;
        }
        return -1;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!active || !visible || button != 0)
            return false;

        int row = rowAt(mouseX, mouseY);
        if (row < 0)
            return false;

        float[] now = shown();
        for (int i = 0; i < 3; i++)
            local[i] = Mth.clamp(Mth.floor(now[i]), 0, cap(i));
        dragging = row;
        drag(mouseX);
        return true;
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
        local[dragging] = Mth.clamp((int) Math.round(mouseX - (getX() + BAR_X)), 0, cap(dragging));
        var sync = InfuserSyncState.get(id());
        InfuserClient.setStats(id(), sync == null || sync.infusion(), local[0], local[1], local[2], false);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
