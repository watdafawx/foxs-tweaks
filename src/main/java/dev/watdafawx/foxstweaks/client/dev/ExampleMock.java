package dev.watdafawx.foxstweaks.client.dev;

import java.util.List;
import java.util.function.Consumer;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import io.github.watdafawx.foxui.KitSprites;
import io.github.watdafawx.foxui.KitToggleButton;
import io.github.watdafawx.foxui.KitTrackSlider;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The example of a new design (docs/agents/live-reload.md): an ordinary screen that gets all it shows as a {@link Model} and hands every change
 * to {@code send}. {@link LiveScreens} fills it with {@link #sample} and lets changes go nowhere; shipped, the same constructor gets what the
 * server sent and a packet. Nothing in the layout has to change for that.
 */
final class ExampleMock extends Screen implements KitScaled {
    /** Everything the screen shows. Shipped, this is usually the payload itself. */
    record Model(String owner, boolean on, int range, List<ItemStack> items) {
        Model withOn(boolean on) {
            return new Model(owner, on, range, items);
        }

        Model withRange(int range) {
            return new Model(owner, on, range, items);
        }
    }

    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen(FoxKit.PREFS, "example_mock", 240, 200);
    private static final int W = 200, H = 128, PAD = 10, SLOTS = 9;

    private final Consumer<Model> send;
    private Model model;
    private GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    private int left, top;

    ExampleMock(Model model, Consumer<Model> send) {
        super(Component.literal("Example collector"));
        this.model = model;
        this.send = send;
    }

    /** Made up, but as awkward as the real thing gets: a long name, a full stack, a damaged tool. */
    static Model sample() {
        var pick = new ItemStack(Items.DIAMOND_PICKAXE);
        pick.setDamageValue(900);
        return new Model("AVeryLongName_16", true, 12, List.of(new ItemStack(Items.COBBLESTONE, 64), new ItemStack(Items.TORCH, 7), pick,
                new ItemStack(Items.IRON_INGOT, 33)));
    }

    static Model empty() {
        return new Model("", false, 1, List.of());
    }

    @Override
    public KitScaleBinding scaleBinding() {
        return SCALE;
    }

    @Override
    protected void init() {
        theme = FoxKit.PREFS.loadTheme();
        FoxKit.POPOVERS.forget(this);
        left = (width - W) / 2;
        top = (height - H) / 2;

        addRenderableWidget(new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, () -> theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode);
            rebuildWidgets();
        }, SCALE).trigger(left + W - PAD - 16, top + 7));
        addRenderableWidget(new KitToggleButton(() -> theme, left + PAD, top + 32, W - 2 * PAD, 18, Component.literal("Collecting"), model::on,
                b -> change(model.withOn(!model.on()))));
        addRenderableWidget(new KitTrackSlider(() -> theme, left + PAD, top + 54, W - 2 * PAD, 14, Component.literal("Range"), 40, 1, 32,
                model.range(), " blocks", v -> change(model.withRange(v))));
        addRenderableWidget(new KitButton(() -> theme, left + W - PAD - 60, top + H - PAD - 18, 60, 18, Component.literal("Done"), b -> onClose())
                .setPrimary(true));
    }

    private void change(Model to) {
        boolean relay = to.on() != model.on();
        model = to;
        send.accept(to);
        // The slider is being dragged: it stays the same widget.
        if (relay)
            rebuildWidgets();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        theme.drawPanel(g, left, top, W, H);
        g.drawString(font, title, left + PAD, top + 8, theme.text, false);
        g.drawString(font, model.owner().isEmpty() ? "Nobody's" : "Owned by " + model.owner(), left + PAD, top + 19, theme.muted, false);
        theme.drawDivider(g, left + PAD, top + 29, W - 2 * PAD);

        for (int i = 0; i < SLOTS; i++)
            KitSprites.drawSlot(g, theme, left + PAD + 9 + i * 18, top + 74);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        for (int i = 0; i < Math.min(SLOTS, model.items().size()); i++) {
            var stack = model.items().get(i);
            int x = left + PAD + 10 + i * 18, y = top + 75;
            g.renderItem(stack, x, y);
            g.renderItemDecorations(font, stack, x, y);
            if (mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16)
                g.renderTooltip(font, stack, mouseX, mouseY);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
