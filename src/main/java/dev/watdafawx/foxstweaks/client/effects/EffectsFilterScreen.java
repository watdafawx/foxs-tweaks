package dev.watdafawx.foxstweaks.client.effects;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.client.search.SearchWords;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import dev.watdafawx.foxstweaks.TextMatch;
import java.util.ArrayList;

/**
 * What the HUD and the inventory panel leave out, chosen apart. Lists what is filtered or active now; typing searches
 * every effect, so one can be filtered before it ever shows up.
 */
public class EffectsFilterScreen extends Screen {
    private static final int W = 270, H = 232, ROWS = 6, ROW = 20, MODE = 112;
    /** Which of the two was open last. */
    private static EffectFilter side = EffectFilter.HUD;

    private final Screen back;
    private final GuiKitTheme theme = FoxKit.PREFS.loadTheme();
    private final List<KitButton> modes = new java.util.ArrayList<>();
    private List<Row> rows = List.of();
    private String search = "";
    private int left, top, scroll;

    private record Row(String id, MobEffect effect) {
    }

    public EffectsFilterScreen(Screen back) {
        super(text("title"));
        this.back = back;
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("foxstweaks.effects.filters." + key, args);
    }

    private static Component mode(EffectFilter.Mode mode) {
        return Component.translatable("foxstweaks.effects.mode." + mode.name().toLowerCase(Locale.ROOT));
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        int x = left + 8, w = W - 16, half = (w - 4) / 2;

        tab(x, half, EffectFilter.HUD, "hud");
        tab(x + half + 4, half, EffectFilter.PANEL, "panel");

        var infinite = new KitButton(() -> theme, x, top + 44, w, 18, text(side.infinite().get() ? "infinite.shown" : "infinite.hidden"), b -> {
            side.infinite().set(!side.infinite().get());
            ClientConfig.SPEC.save();
            rebuildWidgets();
        });
        infinite.setTooltip(Tooltip.create(text("infinite.tip")));
        addRenderableWidget(infinite);

        var box = new EditBox(font, x + 1, top + 66, w - 2, 16, text("search"));
        box.setHint(text("search"));
        SearchWords.of(box, () -> BuiltInRegistries.MOB_EFFECT.stream().filter(e -> e.getCategory() != MobEffectCategory.HARMFUL)
                .map(e -> e.getDisplayName().getString()).toList());
        box.setValue(search);
        box.setResponder(typed -> {
            search = typed;
            scroll = 0;
            refresh();
        });
        addRenderableWidget(box);

        modes.clear();

        for (int i = 0; i < ROWS; i++) {
            int index = i;
            var button = new KitButton(() -> theme, x + w - MODE, top + 86 + i * ROW, MODE, 18, Component.empty(), b -> {
                side.cycle(rows.get(scroll + index).id);
                label();
            });
            button.setTooltip(Tooltip.create(text("mode.tip")));
            modes.add(addRenderableWidget(button));
        }

        addRenderableWidget(new KitButton(() -> theme, x, top + H - 22, w, 16, text("done"), b -> onClose()));
        refresh();
    }

    private void tab(int x, int w, EffectFilter of, String key) {
        addRenderableWidget(new KitButton(() -> theme, x, top + 23, w, 18, text(key), b -> {
            side = of;
            scroll = 0;
            rebuildWidgets();
        }).setSelected(side == of));
    }

    /** The list is made once per search, so a row does not jump away from under the mouse when its mode changes. */
    private void refresh() {
        String[] words = TextMatch.words(search);
        var active = EffectsClient.tracker();

        var found = new ArrayList<>(BuiltInRegistries.MOB_EFFECT.holders()
                .filter(h -> h.value().getCategory() != MobEffectCategory.HARMFUL)
                .map(h -> new Row(h.key().location().toString(), h.value()))
                .filter(r -> words.length == 0 ? side.mode(r.id) != EffectFilter.Mode.SHOW || active.get(r.id) != null
                        // The name without spaces too, so "nightvision" finds Night Vision.
                        : TextMatch.matches(words, r.id, r.effect.getDisplayName().getString(), r.effect.getDisplayName().getString().replace(" ", "")))
                .sorted(Comparator.<Row>comparingInt(r -> side.mode(r.id) != EffectFilter.Mode.SHOW ? 0 : 1)
                        .thenComparing(r -> r.effect.getDisplayName().getString()))
                .toList());
        TextMatch.sort(found, words, r -> r.effect.getDisplayName().getString());
        rows = found;
        label();
    }

    private void label() {
        scroll = Mth.clamp(scroll, 0, Math.max(0, rows.size() - ROWS));

        for (int i = 0; i < modes.size(); i++) {
            var button = modes.get(i);
            button.visible = scroll + i < rows.size();

            if (button.visible)
                button.setMessage(mode(side.mode(rows.get(scroll + i).id)));
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll -= (int) Math.signum(scrollY);
        label();
        return true;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        FoxKit.frost(g, partialTick);
        super.renderBackground(g, mouseX, mouseY, partialTick);
        theme.drawPanel(g, left, top, W, H);
        g.drawString(font, title, left + 10, top + 9, theme.text, false);
        var icons = minecraft.getMobEffectTextures();

        for (int i = 0; i < ROWS && scroll + i < rows.size(); i++) {
            var row = rows.get(scroll + i);
            int y = top + 86 + i * ROW;
            g.blit(left + 8, y, 0, 18, 18, icons.get(BuiltInRegistries.MOB_EFFECT.wrapAsHolder(row.effect)));
            g.drawString(font, font.plainSubstrByWidth(row.effect.getDisplayName().getString(), W - 16 - MODE - 26), left + 30, y + 5,
                    theme.text, false);
        }

        if (rows.isEmpty())
            g.drawString(font, text(search.isBlank() ? "empty" : "none"), left + 10, top + 90, theme.muted, false);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(back);
    }

    @Override
    public boolean isPauseScreen() {
        return back != null && back.isPauseScreen();
    }
}
