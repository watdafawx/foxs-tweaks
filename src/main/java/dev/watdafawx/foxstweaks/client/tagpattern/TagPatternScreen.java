package dev.watdafawx.foxstweaks.client.tagpattern;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

import net.minecraft.ChatFormatting;
import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.crafting.pattern.AECraftingPattern;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.tagpattern.TagPatternExpander;
import dev.watdafawx.foxstweaks.tagpattern.TagPatternRule;
import dev.watdafawx.foxstweaks.tagpattern.TagPatternRule.Mode;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitCheckbox;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import io.github.watdafawx.foxui.KitScrollbar;
import io.github.watdafawx.foxui.KitSprites;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Turns an AE2 pattern, held or fresh in an encoding terminal, into a Tag Pattern: pick the ingredient and its tag, check the list, save. */
public final class TagPatternScreen extends Screen implements KitScaled {
    /** The smallest window; the corner grip makes it wider and the list longer. */
    private static final int MIN_W = 304, MIN_ROWS = 5, ROW = 18, LIST_Y = 80, CHROME_H = 132, GRIP = 10;
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen(FoxKit.PREFS, "tag_pattern", MIN_W + 16, 238);
    /** Tags the tooltip shows at once, around the chosen one. */
    private static final int TIP_TAGS = 11;
    /** What a tag would do, for the list. */
    private record Count(int made, int unmatched) {
    }

    private final Supplier<ItemStack> target;
    private final Consumer<Optional<TagPatternRule>> saver;
    /** A rule to start from when the pattern itself has none: re-encoding in a terminal drops it. */
    private final TagPatternRule fallback;
    private final Set<String> excluded = new HashSet<>();
    private final Map<String, Count> counts = new HashMap<>();
    private GuiKitTheme theme;
    private KitScrollbar bar;
    private int w = MIN_W, h = CHROME_H + MIN_ROWS * ROW, rows = MIN_ROWS;
    /** Where a drag of the grip began: mouse, width and rows. Null when not dragging. */
    private double[] grip;
    private KitButton tagButton;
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

    /** Most an ingredient's tags may take to compare before the best so far is taken: the render thread is waiting. */
    private static final long SCORE_NANOS = 250_000_000;

    private void load() {
        long started = System.nanoTime();
        pick();
        // In the log of a big pack this says whether opening is still the slow part.
        LogUtils.getLogger().info("Tag Pattern editor opened in {} ms ({} pattern, {} tags, {} counted)",
                (System.nanoTime() - started) / 1_000_000, crafting ? "crafting" : "processing", tags.size(), counts.size());
    }

    private void pick() {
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
                .sorted(Comparator.<ResourceLocation>comparingInt(t -> -size(t))
                        .thenComparing(ResourceLocation::toString))
                .map(ResourceLocation::toString).toList();
        excluded.clear();
        counts.clear();
        tag = bestTag();
        // Best first, so the wheel and the tooltip start with what is worth picking. Any not counted yet go last.
        tags = tags.stream().sorted(Comparator.<String>comparingInt(c -> counts.containsKey(c) ? -counts.get(c).made() : 1)
                .thenComparingInt(c -> counts.containsKey(c) ? counts.get(c).unmatched() : 0)).toList();
        refresh();
    }

    /** Without listing and sorting the members, which a sort would do over and over. */
    private static int size(ResourceLocation tag) {
        return BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, tag)).map(set -> set.size()).orElse(0);
    }

    /**
     * The tag that makes the most different things, then the most patterns, then the narrowest: big grab-bag tags add
     * only misses.
     */
    private String bestTag() {
        var best = "";
        long most = -1;
        int size = 0;

        long deadline = System.nanoTime() + SCORE_NANOS;

        // Narrowest first: those are quick, and if time runs out it is the grab-bag tags that are left out.
        for (var candidate : tags.reversed()) {
            if (most >= 0 && System.nanoTime() > deadline)
                break;

            tag = candidate;
            var tried = TagPatternExpander.preview(example, rule(), minecraft.level);
            counts.put(candidate, new Count(tried.count(), tried.unmatched()));
            // Outputs outrank patterns: the cap on patterns is below 10,000.
            long count = outputs(tried) * 10_000 + tried.count();
            int members = size(ResourceLocation.parse(candidate));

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
        result = TagPatternExpander.preview(example, rule(), minecraft.level);
        scrollTo(scroll);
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

    /** What a tag would do under the current mode. */
    private Count count(String candidate) {
        return counts.computeIfAbsent(candidate, c -> {
            var tried = TagPatternExpander.preview(example, new TagPatternRule(rule().item(), c, mode, List.of()), minecraft.level);
            return new Count(tried.count(), tried.unmatched());
        });
    }

    /** Rows of the list: what makes something, then what does not. */
    private int listed() {
        return result.entries().size() + result.misses().size();
    }

    private void scrollTo(int row) {
        scroll = Math.clamp(row, 0, Math.max(0, listed() - rows));
    }

    /** As on Create's scroll inputs: every choice in the tooltip, the chosen one marked, the wheel moves it. */
    private List<FormattedCharSequence> tagTooltip() {
        var lines = new ArrayList<Component>();
        lines.add(Component.translatable("foxstweaks.tagpattern.tags.title").withStyle(ChatFormatting.AQUA));
        int chosen = Math.max(0, tags.indexOf(tag));
        int first = Math.clamp(chosen - TIP_TAGS / 2, 0, Math.max(0, tags.size() - TIP_TAGS));

        if (first > 0)
            lines.add(Component.translatable("foxstweaks.tagpattern.tags.more", first).withStyle(ChatFormatting.DARK_GRAY));

        int last = Math.min(tags.size(), first + TIP_TAGS);

        for (int i = first; i < last; i++) {
            var count = count(tags.get(i));
            lines.add(Component.literal((i == chosen ? "-> #" : "> #") + tags.get(i))
                    .withStyle(i == chosen ? ChatFormatting.WHITE : ChatFormatting.GRAY)
                    .append(Component.literal("  " + count.made()).withStyle(i == chosen ? ChatFormatting.AQUA : ChatFormatting.DARK_GRAY)));
        }

        if (last < tags.size())
            lines.add(Component.translatable("foxstweaks.tagpattern.tags.more", tags.size() - last).withStyle(ChatFormatting.DARK_GRAY));

        lines.add(Component.translatable("foxstweaks.tagpattern.tags.scroll").withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
        return lines.stream().map(Component::getVisualOrderText).toList();
    }

    private void cycleMode() {
        counts.clear();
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

        theme = FoxKit.PREFS.loadTheme();
        layout();

        tagButton = addRenderableWidget(new KitButton(() -> theme, left + 52, top + 40, w - 60, 18,
                cut(tags.isEmpty() ? Component.translatable("foxstweaks.tagpattern.notags") : Component.literal("#" + tag), w - 72),
                b -> cycleTag(hasShiftDown() ? -1 : 1)));
        tagButton.active = !tags.isEmpty();

        var modeLabel = crafting ? modeName(Mode.RECIPE)
                : mode == Mode.AUTO ? Component.translatable("foxstweaks.tagpattern.mode.auto", modeName(result.used()))
                : modeName(mode);
        var modeButton = new KitButton(() -> theme, left + 52, top + 59, w - 60, 18, modeLabel, b -> cycleMode());
        modeButton.active = !crafting;
        addRenderableWidget(modeButton);

        bar = addRenderableWidget(new KitScrollbar(() -> theme, left + w - 16, top + LIST_Y, rows * ROW, true,
                value -> scroll = value));
        var display = new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, () -> theme, picked -> {
            FoxKit.PREFS.saveThemeMode(picked);
            rebuildWidgets();
        }, SCALE);
        addRenderableWidget(display.trigger(left + w - 24, top + 4));

        int by = top + h - 24;
        var clear = new KitButton(() -> theme, left + 8, by, 90, 18,
                Component.translatable("foxstweaks.tagpattern.clear"), b -> send(Optional.empty()));
        clear.active = target.get().has(FoxsTweaksComponents.TAG_PATTERN);
        addRenderableWidget(clear);
        addRenderableWidget(new KitButton(() -> theme, left + w - 116, by, 52, 18, Component.translatable("gui.cancel"),
                b -> onClose()));
        var save = new KitButton(() -> theme, left + w - 60, by, 52, 18,
                Component.translatable("foxstweaks.tagpattern.save"), b -> send(Optional.of(rule())));
        save.active = result.count() > 0;
        addRenderableWidget(save);
    }

    /** The saved size, as far as this screen has room for it. */
    private void layout() {
        w = Math.clamp(ClientConfig.TAG_PATTERN_WIDTH.get(), MIN_W, Math.max(MIN_W, width - 8));
        rows = Math.clamp(ClientConfig.TAG_PATTERN_ROWS.get(), MIN_ROWS, Math.max(MIN_ROWS, (height - 8 - CHROME_H) / ROW));
        h = CHROME_H + rows * ROW;
        left = (width - w) / 2;
        top = (height - h) / 2;
        scrollTo(scroll);
    }

    private boolean overGrip(double x, double y) {
        return x >= left + w - GRIP && x < left + w + 2 && y >= top + h - GRIP && y < top + h + 2;
    }

    private void send(Optional<TagPatternRule> rule) {
        saver.accept(rule);
        onClose();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.renderBackground(g, mouseX, mouseY, partial);
        theme.drawPanel(g, left, top, w, h);
        g.drawString(font, title, left + 8, top + 7, theme.text, false);

        for (int i = 0; i < inputs.size(); i++) {
            int x = left + 8 + i * 19;
            KitSprites.drawSlot(g, theme, x, top + 19);
            g.renderItem(inputs.get(i).getDefaultInstance(), x + 1, top + 20);

            if (inputs.get(i) == input && inputs.size() > 1)
                g.renderOutline(x, top + 19, 18, 18, theme.focusRing);
        }

        int after = left + 12 + inputs.size() * 19;
        g.drawString(font, "\u2192", after, top + 24, theme.muted, false);
        KitSprites.drawSlot(g, theme, after + 10, top + 19);
        g.renderItem(output, after + 11, top + 20);

        g.drawString(font, Component.translatable("foxstweaks.tagpattern.input"), left + 8, top + 45, theme.text, false);
        g.drawString(font, Component.translatable("foxstweaks.tagpattern.output"), left + 8, top + 64, theme.text, false);

        theme.drawInsetFrame(g, left + 8, top + LIST_Y - 2, w - 24, rows * ROW + 4, theme.fieldBg);
        bar.setRange(0, Math.max(0, listed() - rows), 1);
        bar.setValue(scroll);
        drawEntries(g, mouseX, mouseY);

        // Three short diagonals: drag to resize.
        for (int i = 2; i <= 6; i += 2)
            for (int j = 0; j <= i; j++)
                g.fill(left + w - 3 - j, top + h - 3 - i + j, left + w - 2 - j, top + h - 2 - i + j, theme.muted);

        if (overMisses(mouseX, mouseY))
            setTooltipForNextRenderPass(Component.translatable("foxstweaks.tagpattern.misses.tip"));

        if (!tags.isEmpty() && (tagButton.isMouseOver(mouseX, mouseY) || overInputs(mouseX, mouseY)))
            setTooltipForNextRenderPass(tagTooltip());
    }

    private void drawEntries(GuiGraphics g, int mouseX, int mouseY) {
        if (listed() == 0)
            g.drawString(font, Component.translatable("foxstweaks.tagpattern.nothing"), left + 14, top + LIST_Y + 5,
                    theme.fieldHint, false);

        int middle = w / 2 - 4;

        for (int row = 0; row < rows && scroll + row < listed(); row++) {
            int y = top + LIST_Y + row * ROW;
            int miss = scroll + row - result.entries().size();

            // No tick box: there is nothing to choose. These items are not in the pattern.
            if (miss >= 0) {
                var item = result.misses().get(miss).getDefaultInstance();
                g.renderItem(item, left + 28, y + 1);
                text(g, item.getHoverName(), left + 47, y + 5, middle - 50, theme.rowMuted);
                g.drawString(font, "\u2192", left + middle, y + 5, theme.rowMuted, false);
                g.drawString(font, Component.translatable("foxstweaks.tagpattern.miss"), left + middle + 14, y + 5, theme.rowMuted, false);
                continue;
            }

            var entry = result.entries().get(scroll + row);
            int color = entry.excluded() ? theme.rowMuted : theme.fieldText;
            KitCheckbox.paint(g, theme, left + 11, y + 2, !entry.excluded(), false, true);

            var in = entry.input().getDefaultInstance();
            g.renderItem(in, left + 28, y + 1);
            text(g, in.getHoverName(), left + 47, y + 5, middle - 50, color);
            g.drawString(font, "\u2192", left + middle, y + 5, theme.muted, false);
            g.renderItem(entry.output(), left + middle + 11, y + 1);
            g.renderItemDecorations(font, entry.output(), left + middle + 11, y + 1);
            text(g, entry.output().getHoverName(), left + middle + 30, y + 5, w - middle - 50, color);
        }

        int y = top + LIST_Y + rows * ROW + 7;

        if (result.entries().isEmpty() && result.unmatched() > 0) {
            g.drawString(font, Component.translatable("foxstweaks.tagpattern.nothing"), left + 8, y, theme.error, false);
            return;
        }

        g.drawString(font, countText(), left + 8, y, theme.muted, false);

        if (result.unmatched() > 0)
            g.drawString(font, missText().withStyle(style -> style.withUnderlined(overMisses(mouseX, mouseY))),
                    left + 8 + font.width(countText()), y, theme.text, false);
    }

    private Component countText() {
        int skipped = result.entries().size() - result.count();
        var text = Component.translatable("foxstweaks.tagpattern.count", result.count(), skipped);
        return result.unmatched() > 0 ? text.append(", ") : text;
    }

    private MutableComponent missText() {
        return Component.translatable("foxstweaks.tagpattern.misses", result.unmatched());
    }

    /** Over "20 without a match", which jumps to those rows. */
    private boolean overMisses(double x, double y) {
        if (result.unmatched() == 0 || result.entries().isEmpty())
            return false;

        int from = left + 8 + font.width(countText()), line = top + LIST_Y + rows * ROW + 7;
        return x >= from && x < from + font.width(missText()) && y >= line - 2 && y < line + 11;
    }

    private Component cut(Component text, int w) {
        var s = text.getString();
        return font.width(s) <= w ? text : Component.literal(font.plainSubstrByWidth(s, w - font.width("\u2026")) + "\u2026");
    }

    /** Text cut to fit, with an ellipsis. */
    private void text(GuiGraphics g, Component text, int x, int y, int w, int color) {
        g.drawString(font, cut(text, w), x, y, color, false);
    }

    /** The list row under the mouse, or -1. */
    private int rowAt(double x, double y) {
        if (x < left + 8 || x >= left + w - 16 || y < top + LIST_Y || y >= top + LIST_Y + rows * ROW)
            return -1;

        int row = scroll + (int) (y - top - LIST_Y) / ROW;
        return row < result.entries().size() ? row : -1;
    }

    /** For the dev check: a point on "20 without a match". */
    public int[] devMissSpot() {
        return new int[] {left + 8 + font.width(countText()) + font.width(missText()) / 2, top + LIST_Y + rows * ROW + 11};
    }

    /** For the dev check: which item without a match the first row shows, negative while it shows one that has. */
    public int devFirstMiss() {
        return scroll - result.entries().size();
    }

    private boolean overInputs(double x, double y) {
        return y >= top + 19 && y < top + 37 && x >= left + 8 && x < left + 8 + inputs.size() * 19;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (button == 0 && overGrip(x, y)) {
            grip = new double[] {x, y, w, rows};
            return true;
        }

        if (overInputs(x, y)) {
            var picked = inputs.get(Math.min(inputs.size() - 1, (int) (x - left - 8) / 19));

            if (picked != input) {
                scroll = 0;
                pickInput(picked);
                rebuildWidgets();
            }

            return true;
        }

        if (overMisses(x, y)) {
            scrollTo(result.entries().size());
            return true;
        }

        int row = rowAt(x, y);

        if (row < 0)
            return super.mouseClicked(x, y, button);

        var id = BuiltInRegistries.ITEM.getKey(result.entries().get(row).input()).toString();

        if (!excluded.remove(id))
            excluded.add(id);

        refresh();
        rebuildWidgets();
        return true;
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (grip == null)
            return super.mouseDragged(x, y, button, dx, dy);

        // The window stays centred, so an edge moves half as far as the size changes.
        int wide = Math.clamp((int) (grip[2] + 2 * (x - grip[0])), MIN_W, Math.min(640, Math.max(MIN_W, width - 8)));
        int tall = Math.clamp((int) Math.round(grip[3] + 2 * (y - grip[1]) / ROW), MIN_ROWS, 16);

        if (wide != w || tall != rows) {
            ClientConfig.TAG_PATTERN_WIDTH.set(wide);
            ClientConfig.TAG_PATTERN_ROWS.set(tall);
            rebuildWidgets();
        }

        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (grip == null)
            return super.mouseReleased(x, y, button);

        grip = null;
        ClientConfig.TAG_PATTERN_WIDTH.save();
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        // Over the ingredient or its tag the wheel picks the tag, as on the Tag Card's filter slots.
        if (overInputs(x, y) || tagButton.isMouseOver(x, y)) {
            cycleTag(dy > 0 ? -1 : 1);
            return true;
        }

        scrollTo(scroll - (int) Math.signum(dy));
        return true;
    }

    @Override
    public KitScaleBinding scaleBinding() {
        return SCALE;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
