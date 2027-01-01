package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.attribute.AttributeDial;
import dev.watdafawx.foxstweaks.attribute.AttributeDialNetwork;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitIconButton;
import io.github.watdafawx.foxui.KitScrollbar;
import io.github.watdafawx.foxui.KitSprites;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScaled;
import io.github.watdafawx.foxui.KitToggleButton;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.attributes.Attribute;
import dev.watdafawx.foxstweaks.TextMatch;

/**
 * The attribute dial: pick one of your attributes, drag it down from what gear gives you to its vanilla default (0 when it has none).
 *
 * <p>Left: search box, "hide unchanged" filter and the list. Right: the selected attribute with a slider and presets.
 * The server owns the numbers ({@link AttributeDial}); this screen only asks and shows the table it gets back, with the
 * last change applied locally until that answer arrives so the slider never snaps back.
 */
public class AttributeDialScreen extends Screen implements KitScaled {
    /** Auto keeps the 560 x 286 panel plus margins on screen. */
    private static final KitScaleBinding SCALE = KitScaleBinding.forScreen(FoxKit.PREFS, "attribute_dial", 600, 320);

    private static final int ROW_H = 19;
    /** The star icon is a 16 px cell; it sits STAR_PAD in from the row edge, the name starts at NAME_X. */
    private static final int STAR_PAD = 1;
    private static final int NAME_X = 18;
    private static final double[] PRESETS = {0.0, 0.25, 0.5, 0.75, 1.0};

    private record Row(ResourceLocation id, Component name, String hay, AttributeDial.Entry entry) {
    }

    private final @Nullable Screen parent;
    private final List<Row> rows = new ArrayList<>();
    private final List<Row> shown = new ArrayList<>();
    private final List<KitButton> chips = new ArrayList<>();
    private GuiKitTheme theme = FoxKit.PREFS.loadTheme();

    private KitEditBox search;
    private KitToggleButton filterButton;
    private KitIconButton bookmarkButton;
    private KitButton resetButton;
    private KitDisplayMenu display;

    private @Nullable ResourceLocation selected = AttributeDialPrefs.last();
    /** Scroll the remembered attribute into view once the first table arrives. */
    private boolean revealSelected = selected != null;
    private int scroll;
    private KitScrollbar listBar;
    private int lastVersion = -1;

    private boolean dragging;
    private double dragRatio;
    private @Nullable ResourceLocation pendingId;
    private double pendingRatio;

    private int left, top, panelW, panelH, listX, listW, edX, edW, listTop, listBottom;

    public AttributeDialScreen(@Nullable Screen parent) {
        super(Component.translatable("foxstweaks.dial.title"));
        this.parent = parent;
    }

    private GuiKitTheme currentTheme() {
        return theme;
    }

    // ---- layout ----

    @Override
    protected void init() {
        theme = FoxKit.PREFS.loadTheme();
        panelW = Math.min(width - 16, 560);
        panelH = Math.min(height - 16, 286);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;

        listX = left + 10;
        listW = (panelW - 30) * 44 / 100;
        edX = listX + listW + 12;
        edW = left + panelW - 10 - edX;
        listTop = top + 73;
        listBottom = top + panelH - 32;

        String old = search == null ? "" : search.getValue();
        search = new KitEditBox(this::currentTheme, font, listX, top + 30, listW, 16, Component.translatable("foxstweaks.dial.search"))
                .setPlaceholder(Component.translatable("foxstweaks.dial.search"));
        search.setMaxLength(48);
        search.setValue(old);
        search.setResponder(text -> applyFilter());
        addRenderableWidget(search);
        setInitialFocus(search);

        // Draggable AE2 scroller on the list's right edge; drawn from renderList (after the rows), so input-only here.
        listBar = addWidget(new KitScrollbar(this::currentTheme, listX + listW - KitScrollbar.SMALL_W, listTop + 1, listBottom - listTop - 2,
                true, v -> scroll = v));

        int starSize = 18;
        int filterW = listW - starSize - 4;
        filterButton = addRenderableWidget(new KitToggleButton(
                this::currentTheme,
                listX, top + 50, filterW, 18,
                Component.translatable("foxstweaks.dial.hide_unchanged_short"),
                AttributeDialPrefs::hideUnchanged,
                b -> {
                    AttributeDialPrefs.setHideUnchanged(!AttributeDialPrefs.hideUnchanged());
                    applyFilter();
                }));
        bookmarkButton = addRenderableWidget(new KitIconButton(
                this::currentTheme,
                listX + filterW + 4, top + 50, starSize, KitSprites.Icon.STAR,
                Component.translatable("foxstweaks.dial.bookmarked"),
                b -> {
                    AttributeDialPrefs.setBookmarkedOnly(!AttributeDialPrefs.bookmarkedOnly());
                    applyFilter();
                }));

        resetButton = addRenderableWidget(new KitButton(
                this::currentTheme,
                listX, top + panelH - 26, listW, 18,
                Component.translatable("foxstweaks.dial.reset_all"),
                b -> {
                    AttributeDialClient.send(new AttributeDialNetwork.ResetAll());
                    pendingId = null;
                }));

        chips.clear();
        int gap = 4;
        int chipW = (edW - gap * (PRESETS.length - 1)) / PRESETS.length;
        for (int i = 0; i < PRESETS.length; i++) {
            double ratio = PRESETS[i];
            int cx = edX + i * (chipW + gap);
            int w = (i == PRESETS.length - 1) ? (edX + edW - cx) : chipW;
            Component label = ratio == 0.0 ? Component.translatable("foxstweaks.dial.off")
                    : ratio == 1.0 ? Component.translatable("foxstweaks.dial.full")
                    : Component.literal(Math.round(ratio * 100) + "%");
            chips.add(addRenderableWidget(new KitButton(
                    this::currentTheme, cx, top + 128, w, 18, label, b -> commitSelected(ratio))));
        }

        display = new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, this::currentTheme, this::setThemeMode, SCALE);
        addRenderableWidget(display.trigger(left + panelW - 10 - 16, top + 6));

        lastVersion = -1;
        AttributeDialClient.send(new AttributeDialNetwork.Open());
        rebuild();
    }

    private void setThemeMode(GuiKitTheme.Mode mode) {
        FoxKit.PREFS.saveThemeMode(mode);
        theme = FoxKit.PREFS.loadTheme();
        if (search != null)
            search.applyTheme(theme);
    }

    @Override
    public KitScaleBinding scaleBinding() {
        return SCALE;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    /** Every way out of the screen (Esc, inventory key, a parent replacing it) ends here, so the state is saved once. */
    @Override
    public void removed() {
        AttributeDialPrefs.setLast(selected);
        AttributeDialPrefs.save();
        super.removed();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- data ----

    private void rebuild() {
        rows.clear();

        for (AttributeDial.Entry e : AttributeDialClient.entries()) {
            Attribute attribute = BuiltInRegistries.ATTRIBUTE.get(e.id());
            Component name = attribute == null ? Component.literal(e.id().getPath()) : Component.translatable(attribute.getDescriptionId());
            rows.add(new Row(e.id(), name, (name.getString() + " " + e.id()).toLowerCase(Locale.ROOT), e));
        }

        rows.sort(Comparator.comparing(r -> r.name().getString().toLowerCase(Locale.ROOT)));
        applyFilter();
        labelChips();
    }

    private void applyFilter() {
        shown.clear();
        String[] words = TextMatch.words(search == null ? "" : search.getValue());

        List<Row> listed = new ArrayList<>();

        for (Row row : rows) {
            if (AttributeDialPrefs.bookmarkedOnly() && !AttributeDialPrefs.isBookmarked(row.id()))
                continue;

            if (AttributeDialPrefs.hideUnchanged() && row.entry().ratio() >= 1.0 && Math.abs(row.entry().gear() - row.entry().base()) < 1e-9)
                continue;

            listed.add(row);
        }

        for (Row row : listed)
            if (TextMatch.matches(words, row.hay()))
                shown.add(row);

        TextMatch.sort(shown, words, r -> r.name().getString());

        // Letters in order only when nothing holds the words as typed: over the long ids it would match almost anything.
        if (shown.isEmpty())
            for (Row row : listed) {
                String name = row.name().getString().toLowerCase(Locale.ROOT);
                if (Arrays.stream(words).allMatch(word -> inOrder(word, name)))
                    shown.add(row);
            }

        scroll = Mth.clamp(scroll, 0, maxScroll());

        // The remembered attribute may belong to a mod that is gone: once the table is here, fall back to the first row.
        if (!rows.isEmpty() && current() == null)
            selected = null;

        // The right side always shows a row of the list, so what you turn is what you searched for.
        if (!rows.isEmpty() && shown.stream().noneMatch(r -> r.id().equals(selected)))
            selected = shown.isEmpty() ? null : shown.get(0).id();

        if (revealSelected && !rows.isEmpty()) {
            revealSelected = false;
            if (selected != null)
                devScrollTo(selected);
        }
    }

    /** The letters in order, gaps allowed ("blkrng" finds "block interaction range"). */
    private static boolean inOrder(String word, String hay) {
        int at = 0;
        for (int i = 0; i < word.length(); i++) {
            at = hay.indexOf(word.charAt(i), at);
            if (at < 0)
                return false;
            at++;
        }
        return true;
    }

    private @Nullable Row current() {
        if (selected == null)
            return null;

        for (Row row : rows)
            if (row.id().equals(selected))
                return row;

        return null;
    }

    /** Gear adds nothing, so there is nothing to turn down. */
    private boolean flat(Row row) {
        return ratioOf(row) >= 1.0 && row.entry().gear() - row.entry().floor() < 1e-9;
    }

    private double ratioOf(Row row) {
        if (dragging && row.id().equals(selected))
            return dragRatio;
        if (row.id().equals(pendingId))
            return pendingRatio;
        return row.entry().ratio();
    }

    private double valueOf(Row row) {
        double ratio = ratioOf(row);
        return ratio == row.entry().ratio() ? row.entry().value() : row.entry().at(ratio);
    }

    private void commitSelected(double ratio) {
        Row row = current();

        if (row == null || flat(row) && !dragging)
            return;

        ratio = Math.round(Mth.clamp(ratio, 0.0, 1.0) * 100.0) / 100.0;
        pendingId = row.id();
        pendingRatio = ratio;
        AttributeDialClient.send(new AttributeDialNetwork.Set(row.id(), ratio));
    }

    @Override
    public void tick() {
        if (AttributeDialClient.version() != lastVersion) {
            lastVersion = AttributeDialClient.version();
            if (!dragging)
                pendingId = null;
            rebuild();
        }
    }

    // ---- drawing ----

    private static String fmt(double v) {
        if (Math.abs(v - Math.rint(v)) < 1e-9)
            return Long.toString((long) Math.rint(v));
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private int maxScroll() {
        int visible = Math.max(1, (listBottom - listTop) / ROW_H);
        return Math.max(0, shown.size() - visible);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0x68000000);
        theme.drawPanel(g, left, top, panelW, panelH);

        // Header + etched dividers
        g.drawString(font, title, left + 10, top + 9, theme.text, false);
        theme.drawDivider(g, left + 10, top + 24, panelW - 20);
        theme.drawVerticalDivider(g, listX + listW + 5, top + 29, panelH - 38);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        bookmarkButton.setSelected(AttributeDialPrefs.bookmarkedOnly());
        Row cur = current();
        double curRatio = cur != null ? ratioOf(cur) : -1.0;
        for (int i = 0; i < chips.size(); i++) {
            KitButton chip = chips.get(i);
            chip.active = cur != null && !flat(cur);
            chip.setSelected(chip.active && Math.abs(curRatio - PRESETS[i]) < 0.005);
        }

        super.render(g, mouseX, mouseY, partialTick);

        renderList(g, mouseX, mouseY);
        renderEditor(g);

        int hovered = rowAt(mouseX, mouseY);
        if (hovered >= 0 && !dragging && mouseX < listX + 2 + NAME_X - 2) {
            Component tip = Component.translatable(AttributeDialPrefs.isBookmarked(shown.get(hovered).id())
                    ? "foxstweaks.dial.star_remove" : "foxstweaks.dial.star_add");
            g.renderTooltip(font, tip, mouseX, mouseY);
        } else if (hovered >= 0 && !dragging) {
            Row row = shown.get(hovered);
            boolean rendered = false;
            if (minecraft != null && minecraft.player != null
                    && net.neoforged.fml.ModList.get().isLoaded("apothic_attributes")) {
                rendered = dev.watdafawx.foxstweaks.client.compat.ApothicDialTooltip.renderTooltip(
                        g, font, minecraft.player, row.entry(), row.name(),
                        valueOf(row), ratioOf(row), mouseX, mouseY, width);
            }
            if (!rendered)
                g.renderComponentTooltip(font, tooltipFor(row), mouseX, mouseY);
        }
    }

    private String formatVal(ResourceLocation id, double v) {
        String plain = fmt(v);
        if (net.neoforged.fml.ModList.get().isLoaded("apothic_attributes"))
            return dev.watdafawx.foxstweaks.client.compat.ApothicDialTooltip.formatValue(id, v, plain);
        return plain;
    }

    /** What Apothic's own panel shows on hover: current value, base, limits and every modifier, plus our dial's share. */
    List<Component> tooltipFor(Row row) {
        List<Component> lines = new ArrayList<>();
        AttributeDial.Entry e = row.entry();
        lines.add(row.name().copy().withStyle(ChatFormatting.GOLD, ChatFormatting.UNDERLINE));

        var holder = BuiltInRegistries.ATTRIBUTE.getHolder(e.id()).orElse(null);
        if (holder != null) {
            String descKey = holder.value().getDescriptionId() + ".desc";
            if (net.minecraft.client.resources.language.I18n.exists(descKey))
                lines.add(Component.translatable(descKey).withStyle(ChatFormatting.YELLOW, ChatFormatting.ITALIC));
        }

        lines.add(Component.translatable("foxstweaks.dial.tip.current", formatVal(e.id(), valueOf(row))).withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("foxstweaks.dial.tip.base", formatVal(e.id(), e.base())).withStyle(ChatFormatting.GRAY));

        if (holder != null && holder.value() instanceof net.minecraft.world.entity.ai.attributes.RangedAttribute ranged)
            lines.add(Component.translatable("foxstweaks.dial.tip.limits", formatVal(e.id(), ranged.getMinValue()), formatVal(e.id(), ranged.getMaxValue())).withStyle(ChatFormatting.GRAY));

        var inst = holder == null || minecraft == null || minecraft.player == null ? null : minecraft.player.getAttribute(holder);
        if (inst != null) {
            ResourceLocation dial = AttributeDial.modifierId(e.id());
            List<net.minecraft.world.entity.ai.attributes.AttributeModifier> mods = new ArrayList<>(inst.getModifiers());
            mods.removeIf(m -> m.id().equals(dial) || m.amount() == 0.0);
            mods.sort(Comparator.comparingInt((net.minecraft.world.entity.ai.attributes.AttributeModifier m) -> m.operation().ordinal())
                    .thenComparing(m -> m.id().toString()));

            if (!mods.isEmpty())
                lines.add(Component.translatable("foxstweaks.dial.tip.modifiers").withStyle(ChatFormatting.GOLD));

            int shownMods = 0;
            for (var m : mods) {
                if (shownMods++ == 12) {
                    lines.add(Component.translatable("foxstweaks.dial.tip.more", mods.size() - 12).withStyle(ChatFormatting.DARK_GRAY));
                    break;
                }

                Component comp = holder.value().toComponent(m, net.minecraft.world.item.TooltipFlag.NORMAL);
                lines.add(comp);
            }
        }

        if (ratioOf(row) < 1.0)
            lines.add(Component.translatable("foxstweaks.dial.tip.dial", Math.round(ratioOf(row) * 100), formatVal(e.id(), e.floor()), formatVal(e.id(), e.gear())).withStyle(ChatFormatting.GOLD));

        return lines;
    }

    private void renderList(GuiGraphics g, int mouseX, int mouseY) {
        int wellH = listBottom - listTop;
        theme.drawInsetFrame(g, listX, listTop, listW, wellH, theme.wellBg);

        boolean hasScroll = maxScroll() > 0;
        int rowX = listX + 2;
        int rowW = listW - (hasScroll ? 9 : 4);
        g.enableScissor(listX + 1, listTop + 1, listX + listW - 1, listBottom - 1);

        int visible = Math.max(1, (wellH - 2) / ROW_H);
        for (int i = 0; i < visible && scroll + i < shown.size(); i++) {
            Row row = shown.get(scroll + i);
            int y = listTop + 2 + i * ROW_H;
            boolean sel = row.id().equals(selected);
            boolean hot = mouseX >= rowX && mouseX < rowX + rowW && mouseY >= y && mouseY < y + ROW_H - 2;

            int bg = sel ? theme.rowSelBg : (hot ? theme.rowHoverBg : theme.rowBg);
            g.fill(rowX, y, rowX + rowW, y + ROW_H - 2, bg);
            if (sel)
                g.renderOutline(rowX, y, rowW, ROW_H - 2, theme.rowSelBorder);

            double ratio = ratioOf(row);
            boolean edited = ratio < 1.0;
            Component value = Component.literal(formatVal(row.id(), valueOf(row)));
            int valueColor = edited
                    ? GuiKitTheme.ensureContrast(theme.rowAccentGold, bg, 4.7)
                    : Math.abs(row.entry().gear() - row.entry().base()) < 1e-9
                            ? GuiKitTheme.ensureContrast(theme.rowMuted, bg, 4.7)
                            : GuiKitTheme.ensureContrast(theme.rowAccentGreen, bg, 4.7);
            int valueW = font.width(value);
            int right = rowX + rowW - 4;

            g.drawString(font, value, right - valueW, y + 5, valueColor, false);

            int reserved = valueW + 8;
            Component gear = Component.literal(formatVal(row.id(), row.entry().gear())).withStyle(ChatFormatting.STRIKETHROUGH);
            // The old value gives way when the name needs the room; the right side and the tooltip have it too.
            if (edited && font.width(row.name()) + reserved + font.width(gear) + 4 <= rowW - NAME_X - 4) {
                int gearCol = GuiKitTheme.ensureContrast(theme.rowMuted, bg, 4.5);
                g.drawString(font, gear, right - valueW - 4 - font.width(gear), y + 5, gearCol, false);
                reserved += font.width(gear) + 4;
            }

            boolean starred = AttributeDialPrefs.isBookmarked(row.id());
            int starCol = starred
                    ? GuiKitTheme.ensureContrast(theme.rowAccentGold, bg, 3.0)
                    : GuiKitTheme.ensureContrast(theme.rowMuted, bg, hot ? 3.0 : 1.6);
            KitSprites.drawIcon(g, theme, starred ? KitSprites.Icon.STAR : KitSprites.Icon.STAR_OUTLINE,
                    rowX + STAR_PAD, y + (ROW_H - 2 - 16) / 2, starCol);

            int nameCol = GuiKitTheme.ensureContrast(theme.rowText, bg, 5.5);
            String name = row.name().getString();
            int room = Math.max(12, rowW - NAME_X - 4 - reserved);
            if (font.width(name) > room)
                name = font.plainSubstrByWidth(name, room - font.width("\u2026")) + "\u2026";
            g.drawString(font, name, rowX + NAME_X, y + 5, nameCol, false);
        }

        g.disableScissor();

        if (shown.isEmpty()) {
            Component none = Component.translatable(AttributeDialClient.entries().isEmpty() ? "foxstweaks.dial.waiting"
                    : AttributeDialPrefs.bookmarkedOnly() && !AttributeDialPrefs.hasBookmarks() ? "foxstweaks.dial.no_bookmarks"
                    : "foxstweaks.dial.none");
            int msgCol = GuiKitTheme.ensureContrast(theme.rowMuted, theme.wellBg, 4.7);
            g.drawWordWrap(font, none, listX + 6, listTop + 8, listW - 12, msgCol);
        }

        listBar.visible = hasScroll;
        if (hasScroll) {
            listBar.setRange(0, maxScroll(), 1);
            listBar.setValue(scroll);
            listBar.render(g, mouseX, mouseY, 0f);
        }
    }

    /** First chip is "Off" for an attribute vanilla starts at 0, "Base" when vanilla gives it something. */
    private void labelChips() {
        Row row = current();

        if (row != null && !chips.isEmpty())
            chips.get(0).setMessage(Component.translatable(row.entry().floor() == 0.0 ? "foxstweaks.dial.off" : "foxstweaks.dial.base"));
    }

    private int sliderX() {
        return edX;
    }

    private int sliderW() {
        return edW;
    }

    private int sliderY() {
        return top + 100;
    }

    private void renderEditor(GuiGraphics g) {
        Row row = current();
        for (KitButton chip : chips)
            chip.visible = row != null;

        if (row == null)
            return;

        labelChips();

        boolean flat = flat(row);
        double ratio = flat ? 0.0 : ratioOf(row);
        double gear = row.entry().gear();
        double value = valueOf(row);
        int x = edX;

        g.drawString(font, font.plainSubstrByWidth(row.name().getString(), edW), x, top + 31, theme.text, false);
        String subtitle = subtitleFor(row);
        g.drawString(font, font.plainSubstrByWidth(subtitle, edW), x, top + 43, theme.muted, false);

        Component big = Component.literal(formatVal(row.id(), value));
        int bigCol = !flat && ratio < 1.0 ? theme.accentGold : theme.text;
        g.pose().pushPose();
        g.pose().scale(2.0F, 2.0F, 1.0F);
        g.drawString(font, big, x / 2, (top + 58) / 2, bigCol, false);
        g.pose().popPose();
        g.drawString(font, Component.translatable("foxstweaks.dial.of_gear", formatVal(row.id(), gear)),
                x + font.width(big) * 2 + 8, top + 67, theme.muted, false);

        // Recessed fill bar gauge (ME monitor style)
        int by = top + 82;
        theme.drawInsetFrame(g, x, by, sliderW(), 7, 0xFF151822);
        int fillW = (int) Math.round(sliderW() * ratio);
        if (fillW > 0) {
            g.fill(x, by, x + fillW, by + 7, 0xFFE6A82E);
            g.fill(x + Math.max(0, fillW - 2), by, x + fillW, by + 7, 0xFFFFDF78);
        }

        // Recessed slider track + beveled thumb
        int sy = sliderY();
        theme.drawInsetFrame(g, x, sy, sliderW(), 5, 0xFF151822);
        int kx = Mth.clamp(x + (int) Math.round(sliderW() * ratio), x + 3, x + sliderW() - 3);
        int knobFill = dragging ? (theme.dark ? 0xFF98D2FF : 0xFF56B4E9) : 0xFFF2B632;
        int knobOuter = theme.dark ? 0xFF0E1016 : 0xFF3C3E50;
        if (!flat) {
            g.fill(kx - 3, sy - 4, kx + 4, sy + 9, knobOuter);
            g.fill(kx - 2, sy - 3, kx + 3, sy + 8, knobFill);
            g.fill(kx - 2, sy - 3, kx + 3, sy - 2, 0x80FFFFFF);
        }

        if (flat) {
            theme.drawDivider(g, x, top + 154, edW);
            g.drawWordWrap(font, Component.translatable("foxstweaks.dial.flat"), x, top + 162, edW, theme.muted);
            return;
        }

        String low = row.entry().floor() == 0.0 ? Component.translatable("foxstweaks.dial.off").getString() : formatVal(row.id(), row.entry().floor());
        g.drawString(font, low, x, sy + 13, theme.muted, false);
        String pct = Math.round(ratio * 100) + "%";
        g.drawString(font, pct, x + sliderW() / 2 - font.width(pct) / 2, sy + 13, theme.text, false);
        String full = formatVal(row.id(), gear);
        g.drawString(font, full, x + sliderW() - font.width(full), sy + 13, theme.muted, false);

        theme.drawDivider(g, x, top + 154, edW);

        int iy = top + 162;
        Component vanilla = Component.translatable("foxstweaks.dial.vanilla", formatVal(row.id(), row.entry().floor()));
        int used = font.split(vanilla, edW).size() * 9;
        g.drawWordWrap(font, vanilla, x, iy, edW, theme.muted);
        g.drawWordWrap(font, Component.translatable("foxstweaks.dial.stored"),
                x, iy + used + 6, edW, theme.muted);
    }

    private String subtitleFor(Row row) {
        if (minecraft != null && minecraft.options.advancedItemTooltips)
            return row.id().toString();
        Attribute attr = BuiltInRegistries.ATTRIBUTE.get(row.id());
        if (attr != null) {
            String descKey = attr.getDescriptionId() + ".desc";
            if (net.minecraft.client.resources.language.I18n.exists(descKey))
                return Component.translatable(descKey).getString();
        }
        String ns = row.id().getNamespace();
        return net.neoforged.fml.ModList.get().getModContainerById(ns)
                .map(c -> c.getModInfo().getDisplayName())
                .orElse(ns);
    }

    // ---- input ----

    private int rowAt(double mouseX, double mouseY) {
        int rightEdge = listX + listW - (maxScroll() > 0 ? 7 : 2);
        if (mouseX < listX + 2 || mouseX >= rightEdge || mouseY < listTop + 2 || mouseY >= listBottom - 1)
            return -1;

        int index = scroll + (int) ((mouseY - (listTop + 2)) / ROW_H);
        return index < shown.size() ? index : -1;
    }

    private boolean onSlider(double mouseX, double mouseY) {
        return current() != null && !flat(current()) && mouseX >= sliderX() - 6 && mouseX <= sliderX() + sliderW() + 6
                && mouseY >= sliderY() - 8 && mouseY <= sliderY() + 12;
    }

    private double ratioAtMouse(double mouseX) {
        return Mth.clamp((mouseX - sliderX()) / sliderW(), 0.0, 1.0);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button))
            return true;

        if (button != 0)
            return false;

        int index = rowAt(mouseX, mouseY);
        if (index >= 0) {
            if (mouseX < listX + 2 + NAME_X - 2) {
                AttributeDialPrefs.toggleBookmark(shown.get(index).id());
                applyFilter();
                return true;
            }

            selected = shown.get(index).id();
            pendingId = null;
            labelChips();
            return true;
        }

        if (onSlider(mouseX, mouseY)) {
            dragging = true;
            dragRatio = ratioAtMouse(mouseX);
            return true;
        }

        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (dragging) {
            dragRatio = ratioAtMouse(mouseX);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (dragging && button == 0) {
            dragging = false;
            commitSelected(ratioAtMouse(mouseX));
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (mouseX < edX - 4) {
            scroll = Mth.clamp(scroll - (int) Math.signum(scrollY), 0, maxScroll());
            return true;
        }

        Row row = current();
        if (row != null && scrollY != 0) {
            commitSelected(ratioOf(row) + Math.signum(scrollY) * 0.05);
            return true;
        }

        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode != 256 && !(getFocused() instanceof EditBox) && (FoxsTweaksKeys.OPEN_ATTRIBUTE_DIAL.matches(keyCode, scanCode)
                || minecraft.options.keyInventory.matches(keyCode, scanCode))) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    // ---- hooks for client/dev/AttributeDialCheck: positions of real controls, so a check clicks through the real handlers ----

    public List<ResourceLocation> devShown() {
        return shown.stream().map(Row::id).toList();
    }

    public @Nullable ResourceLocation devSelected() {
        return selected;
    }

    public void devSearch(String text) {
        search.setValue(text);
    }

    public Button devFilterButton() {
        return filterButton;
    }

    public Button devBookmarkButton() {
        return bookmarkButton;
    }

    /** Centre of a row's star, if the row is on screen. */
    public double @Nullable [] devStarPoint(ResourceLocation id) {
        double[] p = devRowPoint(id);
        return p == null ? null : new double[] {listX + 2 + STAR_PAD + 8, p[1]};
    }

    public KitDisplayMenu devDisplay() {
        return display;
    }

    public Button devResetButton() {
        return resetButton;
    }

    public List<Button> devChips() {
        return List.copyOf(chips);
    }

    public boolean devDragging() {
        return dragging;
    }

    public double[] devSliderPoint(double ratio) {
        return new double[] {sliderX() + sliderW() * ratio, sliderY() + 2};
    }

    /** Centre of a row if it is on screen, else null. */
    public double @Nullable [] devRowPoint(ResourceLocation id) {
        int index = shown.stream().map(Row::id).toList().indexOf(id);
        int visible = Math.max(1, (listBottom - listTop - 2) / ROW_H);

        if (index < 0 || index < scroll || index >= scroll + visible)
            return null;

        return new double[] {listX + 20, listTop + 2 + (index - scroll) * ROW_H + ROW_H / 2.0 - 1};
    }

    public List<String> devTooltip(ResourceLocation id) {
        for (Row row : rows)
            if (row.id().equals(id))
                return tooltipFor(row).stream().map(Component::getString).toList();
        return List.of();
    }

    public void devScrollTo(ResourceLocation id) {
        int index = shown.stream().map(Row::id).toList().indexOf(id);
        int visible = Math.max(1, (listBottom - listTop - 2) / ROW_H);

        if (index >= 0)
            scroll = Mth.clamp(index - visible / 2, 0, maxScroll());
    }
}
