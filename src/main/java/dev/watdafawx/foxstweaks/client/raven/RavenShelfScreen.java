package dev.watdafawx.foxstweaks.client.raven;

import com.mojang.blaze3d.systems.RenderSystem;

import dev.watdafawx.foxstweaks.raven.RavenShelf;
import dev.watdafawx.foxstweaks.raven.RavenShelfBlockEntity;
import dev.watdafawx.foxstweaks.raven.RavenShelfNetwork;
import dev.watdafawx.foxstweaks.raven.RavenShelfSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The shelf's screen: the Raven table's three sliders (Apothic's own sprites) and three switches. The world stays clear behind it
 * and the panel stands beside the crosshair, so the shelf answers in view. Changes go out as you make them, once a tick at most.
 */
public final class RavenShelfScreen extends Screen {
    static final int W = 196;
    static final int H = 138;
    static final int BAR_X = 56;
    static final int BAR_W = 110;
    static final int ROW_Y = 25;
    static final int ROW_H = 14;
    private static final int SWITCH_Y = 71;
    private static final int SWITCH_H = 36;

    private static final ResourceLocation TEX = ResourceLocation.fromNamespaceAndPath("apothic_enchanting", "textures/gui/enchanting_table.png");
    private static final String[] LABELS = {"gui.apothic_enchanting.enchant.eterna", "gui.apothic_enchanting.enchant.quanta", "gui.apothic_enchanting.enchant.arcana"};
    private static final int[] COLORS = {0x2A8F2A, 0xC83232, 0x8A00A0};
    private static final int[] ICON_V = {74, 84, 94};
    private static final int[] TRACK_V = {75, 85, 95};
    private static final int[] BAR_V = {197, 202, 207};
    private static final int[] HANDLE_V = {197, 204, 211};
    static final String[] SWITCHES = {"treasure", "stable", "clues"};

    private final RavenShelfBlockEntity shelf;
    private RavenShelfSettings draft;
    private boolean dirty;
    int left;
    int top;

    public RavenShelfScreen(RavenShelfBlockEntity shelf) {
        super(Component.translatable("block.foxstweaks.raven_bookshelf"));
        this.shelf = shelf;
        this.draft = shelf.settings().capped();
    }

    @Override
    protected void init() {
        // Right of the crosshair when there is room, so the shelf you clicked stays in sight.
        left = Math.min(width / 2 + 24, width - W - 6);
        if (left < width / 2)
            left = Math.max(2, (width - W) / 2);
        top = Math.max(2, (height - H) / 2);

        for (int row = 0; row < 3; row++)
            addRenderableWidget(new StatSlider(row));
        var icons = new ItemStack[] {new ItemStack(Items.GOLD_INGOT), new ItemStack(Items.ANVIL), new ItemStack(Items.SPYGLASS)};
        for (int i = 0; i < 3; i++)
            addRenderableWidget(new Switch(i, icons[i]));

        int y = top + H - 25;
        addRenderableWidget(Button.builder(Component.translatable("foxstweaks.raven_shelf.clear"), b -> all(0)).bounds(left + 8, y, 56, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("foxstweaks.raven_shelf.max"), b -> all(100)).bounds(left + 70, y, 56, 18).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).bounds(left + 132, y, 56, 18).build());
    }

    private void all(int value) {
        change(new RavenShelfSettings(value, value, value, draft.treasure(), draft.stable(), draft.clues()));
    }

    private void change(RavenShelfSettings next) {
        next = next.capped();
        if (next.equals(draft))
            return;

        draft = next;
        dirty = true;
        shelf.preview(next);
    }

    private void flush() {
        if (!dirty)
            return;

        dirty = false;
        PacketDistributor.sendToServer(new RavenShelfNetwork.SetShelf(shelf.getBlockPos(), draft));
    }

    @Override
    public void tick() {
        var player = Minecraft.getInstance().player;
        if (shelf.isRemoved() || player == null || !player.canInteractWithBlock(shelf.getBlockPos(), 4.0)) {
            onClose();
            return;
        }
        flush();
    }

    @Override
    public void removed() {
        flush();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (super.keyPressed(key, scan, modifiers))
            return true;
        if (minecraft.options.keyInventory.matches(key, scan)) {
            onClose();
            return true;
        }
        return false;
    }

    /** No blur and no dimming: the shelf is the preview. */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        frame(g, left, top, W, H);
        g.drawString(font, title, left + 8, top + 8, 0x404040, false);
        var mood = RavenShelfFx.of(shelf).mood;
        if (mood != RavenMood.CALM) {
            var text = mood.label();
            g.drawString(font, text, left + W - 8 - font.width(text), top + 8, 0x7A5AA0, false);
        }
        g.fill(left + 8, top + 19, left + W - 8, top + 20, 0xFF8B8B8B);
        g.fill(left + 8, top + 20, left + W - 8, top + 21, 0xFFFFFFFF);
    }

    /** The vanilla container panel. */
    private static void frame(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x + 1, y, x + w - 1, y + h, 0xFF000000);
        g.fill(x, y + 1, x + w, y + h - 1, 0xFF000000);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFFC6C6C6);
        g.fill(x + 1, y + 1, x + w - 3, y + 3, 0xFFFFFFFF);
        g.fill(x + 1, y + 1, x + 3, y + h - 3, 0xFFFFFFFF);
        g.fill(x + 3, y + h - 3, x + w - 1, y + h - 1, 0xFF555555);
        g.fill(x + w - 3, y + 3, x + w - 1, y + h - 1, 0xFF555555);
    }

    /** For the dev check. */
    RavenShelfSettings draft() {
        return draft;
    }

    /** One of the Raven table's sliders: 110 px for 100 points. Drag, wheel or arrow keys. */
    final class StatSlider extends AbstractWidget {
        final int row;

        StatSlider(int row) {
            super(left + 8, top + ROW_Y + row * ROW_H, W - 16, 11, Component.translatable(LABELS[row]));
            this.row = row;
            if (RavenShelf.cap(row) < 100) {
                setTooltip(Tooltip.create(Component.translatable("foxstweaks.raven_shelf.cap", RavenShelf.cap(row))));
                setTooltipDelay(java.time.Duration.ofMillis(700));
            }
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int y = getY() + 1, bx = left + BAR_X, value = draft.stat(row), cap = RavenShelf.cap(row);
            RenderSystem.enableBlend();
            g.blit(TEX, left + 8, y + 1, 8, ICON_V[row], 7, 7, 256, 256);
            g.drawString(font, getMessage(), left + 18, y, COLORS[row], false);
            g.blit(TEX, bx, y + 2, 59, TRACK_V[row], BAR_W, 5, 256, 256);
            int px = Math.round(value * BAR_W / 100F);
            if (px > 0)
                g.blit(TEX, bx, y + 2, 0, BAR_V[row], px, 5, 256, 256);
            if (cap < 100)
                g.fill(bx + Math.round(cap * BAR_W / 100F), y + 2, bx + BAR_W, y + 7, 0x70281010);
            g.blit(TEX, bx + px - 2, y + 1, 122, HANDLE_V[row], 4, 7, 256, 256);
            if (isFocused() && Minecraft.getInstance().getLastInputType().isKeyboard())
                g.renderOutline(getX() - 2, getY() - 1, getWidth() + 4, getHeight() + 1, 0xFF404040);
            var text = String.valueOf(value);
            g.drawString(font, text, left + W - 8 - font.width(text), y, 0x404040, false);
        }

        private void set(double mouseX) {
            change(draft.withStat(row, Mth.clamp((int) Math.round((mouseX - left - BAR_X) * 100.0 / BAR_W), 0, RavenShelf.cap(row))));
        }

        @Override
        protected boolean clicked(double mouseX, double mouseY) {
            return super.clicked(mouseX, mouseY) && mouseX >= left + BAR_X - 3 && mouseX <= left + BAR_X + BAR_W + 3;
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            set(mouseX);
        }

        @Override
        protected void onDrag(double mouseX, double mouseY, double dragX, double dragY) {
            set(mouseX);
        }

        @Override
        public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
            change(draft.withStat(row, draft.stat(row) + (int) Math.signum(scrollY) * (hasShiftDown() ? 5 : 1)));
            return true;
        }

        @Override
        public boolean keyPressed(int key, int scan, int modifiers) {
            int step = key == org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT ? -1 : key == org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT ? 1 : 0;
            if (step == 0)
                return false;

            change(draft.withStat(row, draft.stat(row) + step * (hasShiftDown() ? 5 : 1)));
            return true;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    /** An on/off plate with an item for its picture: sunken and dim when off, lit with a violet rim when on. */
    final class Switch extends AbstractWidget {
        final int index;
        private final ItemStack icon;

        Switch(int index, ItemStack icon) {
            super(left + 8 + index * 62, top + SWITCH_Y, 56, SWITCH_H, Component.translatable("foxstweaks.raven_shelf." + SWITCHES[index]));
            this.index = index;
            this.icon = icon;
            active = RavenShelf.allowed(index);
            setTooltip(Tooltip.create(Component.translatable(active ? "foxstweaks.raven_shelf." + SWITCHES[index] + ".tip" : "foxstweaks.raven_shelf.disabled")));
            setTooltipDelay(java.time.Duration.ofMillis(500));
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            boolean on = draft.flag(index);
            int x = getX(), y = getY(), x1 = x + width, y1 = y + height;
            g.fill(x, y, x1, y1, on ? 0xFFB98CFF : 0xFF373737);
            g.fill(x + 1, y + 1, x1, y1, on ? 0xFF8A55D8 : 0xFFFFFFFF);
            g.fill(x + 1, y + 1, x1 - 1, y1 - 1, on ? 0xFF3A2557 : isHovered() && active ? 0xFF9C9C9C : 0xFF8B8B8B);
            g.renderItem(icon, x + width / 2 - 8, y + 4);
            if (!on)
                g.fill(net.minecraft.client.renderer.RenderType.guiOverlay(), x + width / 2 - 8, y + 4, x + width / 2 + 8, y + 20, 0x808B8B8B);
            if (isFocused() && Minecraft.getInstance().getLastInputType().isKeyboard())
                g.renderOutline(x - 1, y - 1, width + 2, height + 2, 0xFF404040);
            var text = getMessage();
            g.drawString(font, text, x + (width - font.width(text)) / 2, y + 24, !active ? 0x606060 : on ? 0xF0E4FF : 0x2C2C2C, false);
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            change(draft.withFlag(index, !draft.flag(index)));
        }

        @Override
        public boolean keyPressed(int key, int scan, int modifiers) {
            if (!active || !net.minecraft.client.gui.navigation.CommonInputs.selected(key))
                return false;

            playDownSound(Minecraft.getInstance().getSoundManager());
            change(draft.withFlag(index, !draft.flag(index)));
            return true;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }
}
