package dev.watdafawx.foxstweaks.client.toolbox;

import dev.watdafawx.foxstweaks.client.kit.KitPreferences;
import static dev.watdafawx.foxstweaks.toolbox.LargeToolboxInventory.PAGES;
import static dev.watdafawx.foxstweaks.toolbox.LargeToolboxInventory.PER_PAGE;

import com.mojang.blaze3d.platform.InputConstants;

import io.github.watdafawx.foxui.GuiKitTheme;
import dev.watdafawx.foxstweaks.toolbox.LargeToolbox;
import dev.watdafawx.foxstweaks.toolbox.LargeToolboxBlockEntity;
import dev.watdafawx.foxstweaks.toolbox.LargeToolboxHandler;
import dev.watdafawx.foxstweaks.toolbox.LargeToolboxNetwork;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * The equip wheel: a ring of the box's compartments (one page of eight at a time) around the screen centre. Hold the
 * wheel key, point at a compartment and let go - or click - to tie the selected hotbar slot to it; the middle unties it.
 * Scroll turns the page, the number keys change the hotbar slot.
 *
 * <p>This is the Large Toolbox's own wheel: Create's cannot show more than its eight compartments and its server side
 * rejects any compartment above 7, so the two never mix.
 */
final class LargeToolboxWheel extends Screen {
    private static final int RADIUS = 66;
    private static final int SQUARE = 26;
    private static final int CENTER_RADIUS = 24;

    private final LargeToolboxBlockEntity box;
    private int page;
    private int hovered = -1;
    private boolean overCenter;

    LargeToolboxWheel(LargeToolboxBlockEntity box) {
        super(box.getDisplayName());
        this.box = box;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int hotbar() {
        return minecraft.player.getInventory().selected;
    }

    private int[] centerOf(int i) {
        double angle = -Math.PI / 2 + i * (Math.PI * 2 / PER_PAGE);
        return new int[] {width / 2 + (int) Math.round(Math.cos(angle) * RADIUS), height / 2 + (int) Math.round(Math.sin(angle) * RADIUS)};
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fillGradient(0, 0, width, height, 0x70000000, 0x90000000);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);

        int cx = width / 2;
        int cy = height / 2;
        var linked = minecraft.player.getData(LargeToolbox.LINKS).forHotbar(hotbar());

        overCenter = Math.hypot(mouseX - cx, mouseY - cy) < CENTER_RADIUS;
        hovered = -1;

        for (int i = 0; i < PER_PAGE; i++) {
            int c = page * PER_PAGE + i;
            int[] p = centerOf(i);
            int x = p[0] - SQUARE / 2;
            int y = p[1] - SQUARE / 2;
            boolean over = !overCenter && ToolboxGui.inside(mouseX, mouseY, x, y, SQUARE, SQUARE);
            if (over)
                hovered = c;

            ToolboxGui.slotSquare(g, x, y, SQUARE);
            boolean equipped = linked.isPresent() && linked.get().pos().equals(box.getBlockPos()) && linked.get().compartment() == c;
            if (equipped)
                g.renderOutline(x - 1, y - 1, SQUARE + 2, SQUARE + 2, 0xFFE4B763);

            ItemStack stack = box.inventory().getStackInSlot(c * dev.watdafawx.foxstweaks.toolbox.LargeToolboxInventory.STACKS);
            if (stack.isEmpty())
                stack = box.inventory().filter(c);
            if (!stack.isEmpty()) {
                g.renderItem(stack, x + 5, y + 5);
                g.renderItemDecorations(font, stack, x + 5, y + 5, String.valueOf(box.inventory().totalCount(c)));
            }
            if (over)
                g.fillGradient(x + 1, y + 1, x + SQUARE - 1, y + SQUARE - 1, 0x60FFFFFF, 0x60FFFFFF);
        }

        // Centre: name, page, and what a click there does, in a contrast-safe AE2 overlay badge.
        GuiKitTheme theme = KitPreferences.load();
        Component pageComp = Component.translatable("foxstweaks.toolbox.wheel_page", page + 1, PAGES);
        Component slotComp = Component.translatable("foxstweaks.toolbox.wheel_slot", hotbar() + 1);
        Component unlinkComp = linked.isPresent() ? Component.translatable("foxstweaks.toolbox.wheel_unlink") : null;
        int bw = Math.max(font.width(title), Math.max(font.width(pageComp), font.width(slotComp)));
        if (unlinkComp != null)
            bw = Math.max(bw, font.width(unlinkComp));
        bw = Math.min(96, bw + 12);
        int bh = unlinkComp != null ? 50 : 38;
        int bx = cx - bw / 2;
        int by = cy - 24;
        theme.drawOverlayBox(g, bx, by, bw, bh);
        g.drawString(font, title, cx - font.width(title) / 2, cy - 20, theme.overlayAccent, false);
        g.drawString(font, pageComp, cx - font.width(pageComp) / 2, cy - 8, theme.overlayText, false);
        g.drawString(font, slotComp, cx - font.width(slotComp) / 2, cy + 4, theme.overlayMuted, false);
        if (unlinkComp != null)
            g.drawString(font, unlinkComp, cx - font.width(unlinkComp) / 2, cy + 16,
                    overCenter ? theme.overlayAccent : theme.overlayMuted, false);

        if (hovered >= 0) {
            ItemStack filter = box.inventory().filter(hovered);
            if (!filter.isEmpty())
                g.renderComponentTooltip(font, java.util.List.of(filter.getHoverName(),
                        Component.translatable("foxstweaks.toolbox.wheel_count", box.inventory().totalCount(hovered)).withStyle(net.minecraft.ChatFormatting.GRAY)),
                        mouseX, mouseY);
        }
    }

    @Override
    public void tick() {
        // Hold-to-open: letting go of the key picks what is under the pointer (nothing under it just closes).
        if (!LargeToolboxClient.WHEEL.isUnbound() && !keyHeld()) {
            choose();
            return;
        }
        if (box.isRemoved() || !LargeToolboxHandler.inRange(minecraft.player, box.getBlockPos()))
            onClose();
    }

    private boolean keyHeld() {
        InputConstants.Key key = LargeToolboxClient.WHEEL.getKey();
        long window = minecraft.getWindow().getWindow();
        return switch (key.getType()) {
            case KEYSYM, SCANCODE -> InputConstants.isKeyDown(window, key.getValue());
            case MOUSE -> GLFW.glfwGetMouseButton(window, key.getValue()) == GLFW.GLFW_PRESS;
        };
    }

    private void choose() {
        if (overCenter)
            PacketDistributor.sendToServer(new LargeToolboxNetwork.Equip(box.getBlockPos(), -1, hotbar()));
        else if (hovered >= 0 && !box.inventory().filter(hovered).isEmpty())
            PacketDistributor.sendToServer(new LargeToolboxNetwork.Equip(box.getBlockPos(), hovered, hotbar()));
        onClose();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0) {
            choose();
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (scrollY != 0) {
            page = Math.floorMod(page + (scrollY < 0 ? 1 : -1), PAGES);
            return true;
        }
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // 1-9 pick the hotbar slot the choice goes to, the way they do in the game.
        if (keyCode >= GLFW.GLFW_KEY_1 && keyCode <= GLFW.GLFW_KEY_9) {
            minecraft.player.getInventory().selected = keyCode - GLFW.GLFW_KEY_1;
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
