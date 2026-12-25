package dev.watdafawx.foxstweaks.client.tagpattern;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.crafting.pattern.AECraftingPattern;
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.tagpattern.TagPatternExpander;
import dev.watdafawx.foxstweaks.tagpattern.TagPatternRule;
import dev.watdafawx.foxstweaks.tagpattern.TagPatternRule.Mode;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Turns an AE2 pattern, held or fresh in an encoding terminal, into a Tag Pattern: pick the ingredient and its tag, check the list, save. */
public final class TagPatternScreen extends Screen {
    private static final int W = 304, H = 222, ROWS = 5, ROW = 18, LIST_Y = 80;
    private static final int TEXT = 0xFFDFE3EE, DIM = 0xFF9AA1B4, TAG = 0xFF7FD4FF;

    private final Supplier<ItemStack> target;
    private final Consumer<Optional<TagPatternRule>> saver;
    /** A rule to start from when the pattern itself has none: re-encoding in a terminal drops it. */
    private final TagPatternRule fallback;
    private final Set<String> excluded = new HashSet<>();
    private List<Item> inputs = List.of();
    private List<String> tags = List.of();
    private Item input;
    private String tag = "";
    private Mode mode = Mode.AUTO;
    private TagPatternExpander.Result result;
    private ItemStack example = ItemStack.EMPTY;
    private ItemStack output = ItemStack.EMPTY;
    private boolean crafting, ready;
    private int left, top, scroll;

    public TagPatternScreen(Supplier<ItemStack> target, Consumer<Optional<TagPatternRule>> saver, TagPatternRule fallback) {
        super(Component.translatable("foxstweaks.tagpattern.title"));
        this.target = target;
        this.saver = saver;
        this.fallback = fallback;
    }

    private void load() {
        ready = true;
        example = target.get().copy();
        var rule = example.has(FoxsTweaksComponents.TAG_PATTERN) ? example.get(FoxsTweaksComponents.TAG_PATTERN) : fallback;
        example.remove(FoxsTweaksComponents.TAG_PATTERN);
        IPatternDetails details = PatternDetailsHelper.decodePattern(example, minecraft.level);
        crafting = details instanceof AECraftingPattern;
        inputs = TagPatternExpander.variableInputs(details);
        output = details.getOutputs().getFirst().what().wrapForDisplayOrFilter();

        if (rule != null) {
            var saved = BuiltInRegistries.ITEM.get(ResourceLocation.parse(rule.item()));

            if (inputs.contains(saved)) {
                pickInput(saved);
                tag = rule.tag();
                mode = rule.mode();
                excluded.addAll(rule.excluded());
                refresh();
                return;
            }
        }

        // Start on the ingredient that changes the most: in "cables + dye" that is the dye, not the cable.
        Item best = inputs.getFirst();
        long most = -1;

        for (var candidate : inputs) {
            pickInput(candidate);
            long made = outputs(result);

            if (made > most) {
                best = candidate;
                most = made;
            }
        }

        pickInput(best);
    }

    private static long outputs(TagPatternExpander.Result result) {
        return result.entries().stream().map(e -> e.output().getItem()).distinct().count();
    }

    private void pickInput(Item item) {
        input = item;
        // Broadest first: "#logs" is wanted far more often than "#mangrove_logs".
        tags = item.getDefaultInstance().getTags().map(t -> t.location())
                .sorted(Comparator.<ResourceLocation>comparingInt(t -> -TagPatternExpander.members(t).size())
                        .thenComparing(ResourceLocation::toString))
                .map(ResourceLocation::toString).toList();
        excluded.clear();
        tag = bestTag();
        refresh();
    }

    /**
     * The tag that makes the most different things, then the most patterns, then the narrowest: big grab-bag tags add
     * only misses.
     */
    private String bestTag() {
        var best = "";
        long most = -1;
        int size = 0;

        for (var candidate : tags) {
            tag = candidate;
            var tried = TagPatternExpander.expand(example, rule(), minecraft.level);
            // Outputs outrank patterns: the cap on patterns is below 10,000.
            long count = outputs(tried) * 10_000 + tried.count();
            int members = TagPatternExpander.members(ResourceLocation.parse(candidate)).size();

            if (count > most || count == most && members < size) {
                best = candidate;
                most = count;
                size = members;
            }
        }

        return best;
    }

    private TagPatternRule rule() {
        return new TagPatternRule(BuiltInRegistries.ITEM.getKey(input).toString(), tag, mode,
                excluded.stream().sorted().toList());
    }

    private void refresh() {
        result = TagPatternExpander.expand(example, rule(), minecraft.level);
        scroll = Math.clamp(scroll, 0, Math.max(0, result.entries().size() - ROWS));
    }

    private void cycleTag(int step) {
        if (tags.isEmpty())
            return;

        tag = tags.get(Math.floorMod(tags.indexOf(tag) + step, tags.size()));
        excluded.clear();
        scroll = 0;
        refresh();
        rebuildWidgets();
    }

    private void cycleMode() {
        mode = Mode.values()[(mode.ordinal() + 1) % Mode.values().length];
        refresh();
        rebuildWidgets();
    }

    private static Component modeName(Mode mode) {
        return Component.translatable("foxstweaks.tagpattern.mode." + (mode == null ? "none" : mode.name().toLowerCase()));
    }

    @Override
    protected void init() {
        if (!ready)
            load();

        left = (width - W) / 2;
        top = (height - H) / 2;

        var tagLabel = tags.isEmpty() ? Component.translatable("foxstweaks.tagpattern.notags") : Component.literal("#" + tag);
        addRenderableWidget(new Flat(left + 52, top + 41, W - 60, tagLabel, TAG, () -> cycleTag(hasShiftDown() ? -1 : 1)));

        var modeLabel = crafting ? modeName(Mode.RECIPE)
                : mode == Mode.AUTO ? Component.translatable("foxstweaks.tagpattern.mode.auto", modeName(result.used()))
                : modeName(mode);
        var modeButton = new Flat(left + 52, top + 59, W - 60, modeLabel, TEXT, this::cycleMode);
        modeButton.active = !crafting;
        addRenderableWidget(modeButton);

        int by = top + H - 22;
        var clear = new Flat(left + 8, by, 86, Component.translatable("foxstweaks.tagpattern.clear"), TEXT,
                () -> send(Optional.empty()));
        clear.active = target.get().has(FoxsTweaksComponents.TAG_PATTERN);
        addRenderableWidget(clear);
        addRenderableWidget(new Flat(left + W - 112, by, 50, Component.translatable("gui.cancel"), TEXT, this::onClose));
        var save = new Flat(left + W - 58, by, 50, Component.translatable("foxstweaks.tagpattern.save"), TEXT,
                () -> send(Optional.of(rule())));
        save.active = result.count() > 0;
        addRenderableWidget(save);
    }

    private void send(Optional<TagPatternRule> rule) {
        saver.accept(rule);
        onClose();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.renderBackground(g, mouseX, mouseY, partial);
        bevel(g, left, top, W, H, 0xFF3B3F4A, 0xFF6A7080, 0xFF262A33);
        g.drawString(font, title, left + 8, top + 7, TEXT, false);

        for (int i = 0; i < inputs.size(); i++) {
            int x = left + 8 + i * 19;
            slot(g, x, top + 19);
            g.renderItem(inputs.get(i).getDefaultInstance(), x + 1, top + 20);

            if (inputs.get(i) == input && inputs.size() > 1)
                g.renderOutline(x, top + 19, 18, 18, TAG);
        }

        int after = left + 12 + inputs.size() * 19;
        g.drawString(font, "→", after, top + 24, DIM, false);
        slot(g, after + 10, top + 19);
        g.renderItem(output, after + 11, top + 20);

        g.drawString(font, Component.translatable("foxstweaks.tagpattern.input"), left + 8, top + 45, TEXT, false);
        g.drawString(font, Component.translatable("foxstweaks.tagpattern.output"), left + 8, top + 63, TEXT, false);

        bevel(g, left + 8, top + LIST_Y - 2, W - 16, ROWS * ROW + 4, 0xFF2A2D36, 0xFF15171C, 0xFF6A7080);

        if (result.entries().isEmpty())
            g.drawString(font, Component.translatable("foxstweaks.tagpattern.nothing"), left + 14, top + LIST_Y + 5, DIM, false);

        for (int row = 0; row < ROWS && scroll + row < result.entries().size(); row++) {
            var entry = result.entries().get(scroll + row);
            int y = top + LIST_Y + row * ROW;
            int color = entry.excluded() ? 0xFF5C6273 : TEXT;
            g.renderOutline(left + 12, y + 4, 10, 10, 0xFF8B92A4);

            if (!entry.excluded())
                g.drawString(font, "✔", left + 14, y + 5, TEXT, false);

            var in = entry.input().getDefaultInstance();
            g.renderItem(in, left + 26, y + 1);
            text(g, in.getHoverName(), left + 45, y + 5, 101, color);
            g.drawString(font, "→", left + 150, y + 5, DIM, false);
            g.renderItem(entry.output(), left + 162, y + 1);
            g.renderItemDecorations(font, entry.output(), left + 162, y + 1);
            text(g, entry.output().getHoverName(), left + 181, y + 5, W - 194, color);
        }

        if (result.entries().size() > ROWS) {
            int track = ROWS * ROW, size = Math.max(8, track * ROWS / result.entries().size());
            int y = top + LIST_Y + (track - size) * scroll / (result.entries().size() - ROWS);
            g.fill(left + W - 11, y, left + W - 9, y + size, 0xFF8B92A4);
        }

        int skipped = result.entries().size() - result.count();
        g.drawString(font, Component.translatable("foxstweaks.tagpattern.count", result.count(), skipped, result.unmatched()),
                left + 8, top + LIST_Y + ROWS * ROW + 8, DIM, false);
    }

    /** Text cut to fit, with an ellipsis. */
    private void text(GuiGraphics g, Component text, int x, int y, int w, int color) {
        var s = text.getString();

        if (font.width(s) > w)
            s = font.plainSubstrByWidth(s, w - font.width("…")) + "…";

        g.drawString(font, s, x, y, color, false);
    }

    private static void bevel(GuiGraphics g, int x, int y, int w, int h, int fill, int light, int dark) {
        g.fill(x, y, x + w, y + h, 0xFF14161B);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, light);
        g.fill(x + 2, y + 2, x + w - 1, y + h - 1, dark);
        g.fill(x + 2, y + 2, x + w - 2, y + h - 2, fill);
    }

    private static void slot(GuiGraphics g, int x, int y) {
        bevel(g, x, y, 18, 18, 0xFF23262E, 0xFF15171C, 0xFF6A7080);
    }

    /** The entry row under the mouse, or -1. */
    private int rowAt(double x, double y) {
        if (x < left + 8 || x >= left + W - 8 || y < top + LIST_Y || y >= top + LIST_Y + ROWS * ROW)
            return -1;

        int row = scroll + (int) (y - top - LIST_Y) / ROW;
        return row < result.entries().size() ? row : -1;
    }

    private boolean overInputs(double x, double y) {
        return y >= top + 19 && y < top + 37 && x >= left + 8 && x < left + 8 + inputs.size() * 19;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (overInputs(x, y)) {
            var picked = inputs.get(Math.min(inputs.size() - 1, (int) (x - left - 8) / 19));

            if (picked != input) {
                pickInput(picked);
                rebuildWidgets();
            }

            return true;
        }

        int row = rowAt(x, y);

        if (row >= 0) {
            var id = BuiltInRegistries.ITEM.getKey(result.entries().get(row).input()).toString();

            if (!excluded.remove(id))
                excluded.add(id);

            refresh();
            rebuildWidgets();
            return true;
        }

        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        // Over the ingredient or its tag the wheel picks the tag, as on the Tag Card's filter slots.
        if (overInputs(x, y) || y >= top + 41 && y < top + 55 && x >= left && x < left + W) {
            cycleTag(dy > 0 ? -1 : 1);
            return true;
        }

        scroll = Math.clamp(scroll - (int) Math.signum(dy), 0, Math.max(0, result.entries().size() - ROWS));
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private final class Flat extends AbstractButton {
        private final int color;
        private final Runnable press;

        Flat(int x, int y, int w, Component label, int color, Runnable press) {
            super(x, y, w, 15, label);
            this.color = color;
            this.press = press;
        }

        @Override
        public void onPress() {
            press.run();
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
            bevel(g, getX(), getY(), getWidth(), getHeight(), isHoveredOrFocused() && active ? 0xFF6B7284 : 0xFF575D6C,
                    0xFF8B92A4, 0xFF23262E);
            TagPatternScreen.this.text(g, getMessage(), getX() + 5, getY() + 4, getWidth() - 10, active ? color : DIM);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }
}
