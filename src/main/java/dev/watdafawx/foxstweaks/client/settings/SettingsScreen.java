package dev.watdafawx.foxstweaks.client.settings;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import dev.watdafawx.foxstweaks.client.ConfigScreenKeys;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.client.settings.Setting.File;
import dev.watdafawx.foxstweaks.client.settings.Setting.Scope;
import dev.watdafawx.foxstweaks.client.settings.Setting.When;
import dev.watdafawx.foxstweaks.client.settings.SettingRows.Place;
import dev.watdafawx.foxstweaks.client.settings.SettingsCatalogue.Feature;
import dev.watdafawx.foxstweaks.client.settings.SettingsCatalogue.Group;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScalePrefs;
import io.github.watdafawx.foxui.KitScaled;
import io.github.watdafawx.foxui.KitSwitch;
import io.github.watdafawx.foxui.layout.Box;
import io.github.watdafawx.foxui.layout.Insets;
import io.github.watdafawx.foxui.layout.LayoutKit;
import io.github.watdafawx.foxui.layout.LayoutView;
import io.github.watdafawx.foxui.layout.Node;
import io.github.watdafawx.foxui.layout.ResizableBox;
import io.github.watdafawx.foxui.layout.Scroll;
import io.github.watdafawx.foxui.layout.Size;
import io.github.watdafawx.foxui.layout.Widget;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.loading.FMLPaths;
import dev.watdafawx.foxstweaks.TextMatch;
import dev.watdafawx.foxstweaks.client.search.SearchWords;
import java.util.Comparator;
import java.util.stream.Stream;

/**
 * Every setting of Fox's Tweaks by feature: kinds of features at the left, the features in the middle, the chosen one's page at the
 * right. What is where comes from {@link SettingsCatalogue}, the values from {@link SettingsSession}. NeoForge's own generated screen
 * stays one press away in the display menu.
 */
public final class SettingsScreen extends Screen implements KitScaled {
    private static final int WIDTH = 610, HEIGHT = 352, BAR = 18, GAP = 5, NARROW = 450;
    private static final String ALL = "all", CHANGED = "changed", MISSING = "missing";
    private static final KitScalePrefs WINDOW = new KitScalePrefs(FMLPaths.CONFIGDIR.get().resolve("foxstweaks-settings-window.properties"),
            "Fox's Tweaks: size of the settings window (0,0 = default)");
    private static final Map<String, List<String>> RAIL = new LinkedHashMap<>();

    static {
        RAIL.put(ALL, List.of("minecraft:chest"));
        RAIL.put("items", List.of("foxstweaks:item_magnet"));
        RAIL.put("ae", List.of("ae2:fluix_crystal", "minecraft:ender_eye"));
        RAIL.put("gear", List.of("minecraft:diamond_sword"));
        RAIL.put("world", List.of("minecraft:grass_block"));
        RAIL.put("holo", List.of("foxstweaks:hologram_wand"));
        RAIL.put("screen", List.of("minecraft:item_frame"));
        RAIL.put("speed", List.of("minecraft:sugar"));
        RAIL.put("tools", List.of("minecraft:smithing_table"));
        RAIL.put(CHANGED, List.of("minecraft:writable_book"));
        RAIL.put(MISSING, List.of("minecraft:cobweb"));
    }

    /** What was looked at last, for the next time. */
    private static String lastCategory = ALL, lastFeature = "magnet";
    private static boolean showMissing;

    private final @Nullable Screen parent;
    private final SettingsSession session = new SettingsSession();
    private final KitScaleBinding scale = KitScaleBinding.forScreen(FoxKit.PREFS, "settings", 560, 330);
    private final LayoutKit kit = new LayoutKit(this::theme, FoxKit.POPOVERS);
    private final SettingRows rows = new SettingRows(this, session, this::theme, kit);
    private final Map<String, AbstractWidget> named = new HashMap<>();
    private GuiKitTheme theme = FoxKit.PREFS.loadTheme();

    final Set<Setting> expanded = new HashSet<>();
    private final Set<String> unfolded = new HashSet<>();
    int tier = 2;
    private String category = lastCategory;
    private Feature feature = SettingsCatalogue.feature(lastFeature);
    private String query = "";

    private final Box rail = Box.column(Size.fill(), Size.content()).gap(1);
    private final Box shelf = Box.column(Size.fill(), Size.content()).gap(SettingRows.GAP);
    private final Box page = Box.column(Size.fill(), Size.content()).gap(SettingRows.GAP);
    private final Box foot = Box.row(Size.fill(), Size.fixed(BAR)).gap(4).align(Box.Align.START, Box.Align.CENTER);
    private Scroll shelfScroll, pageScroll;
    private int railRoom, shelfRoom, pageRoom;
    private boolean narrow, stale;
    private LayoutView view;
    private KitEditBox search;
    /** The list of what was changed, over everything else, or null. */
    private @Nullable LayoutView review;

    public SettingsScreen(@Nullable Screen parent) {
        super(Component.literal("Fox's Tweaks"));
        this.parent = parent;
        if (feature == null || !visible(feature))
            feature = SettingsCatalogue.all().stream().filter(this::visible).findFirst().orElseThrow();
    }

    private GuiKitTheme theme() {
        return theme;
    }

    private static Component say(String key, Object... args) {
        return Component.translatable("foxstweaks.settings." + key, args);
    }

    @Override
    public KitScaleBinding scaleBinding() {
        return scale;
    }

    // ---- building

    @Override
    protected void init() {
        var menu = new KitDisplayMenu(FoxKit.POPOVERS, FoxKit.PREFS, this, this::theme, mode -> {
            FoxKit.PREFS.saveThemeMode(mode);
            look();
        }, scale);
        KitButton[] missing = new KitButton[1];
        Supplier<Component> missingLabel = () -> say(showMissing ? "missing.hide" : "missing.show");
        missing[0] = menu.addButton(missingLabel.get(), () -> {
            showMissing(!showMissing);
            missing[0].setMessage(missingLabel.get());
        });
        menu.addButton(say("plain_list"), () -> minecraft.setScreen(ConfigScreenKeys.generated(this)));
        var cog = menu.trigger(0, 0, BAR);

        search = new KitEditBox(this::theme, font, 0, 0, 100, BAR - 2, say("search"));
        search.setPlaceholder(say("search"));
        search.setMaxLength(60);
        SearchWords.of(search, () -> SettingsCatalogue.settings().stream()
                .flatMap(s -> Stream.of(s.label(), SettingsCatalogue.home(s).name())).toList());
        search.setValue(query);
        search.setResponder(typed -> {
            query = typed.strip();
            pageScroll.scrollTo(0);
            stale = true;
        });
        search.clearOnRightClick();
        var clear = kit.button(Component.literal("×"), BAR - 2, BAR - 2, () -> {
            search.setValue("");
            view.setFocused(search);
        });
        clear.setTooltip(Tooltip.create(say("search.clear")));

        shelfScroll = kit.scroll(Size.fill(), Size.expand(), shelf).step(27);
        pageScroll = kit.scroll(Size.fill(), Size.expand(), page).step(24);
        var railScroll = kit.scroll(Size.fill(), Size.expand(), rail);

        var window = new ResizableBox(this::theme, ResizableBox.Memory.of(WINDOW, "settings"), WIDTH, HEIGHT, 320, 200).keepClear(4)
                .hint(say("resize"));
        window.padding(Insets.of(5, 6, 7, 7)).surface((g, x, y, w, h) -> theme.drawPanel(g, x, y, w, h));
        window.gap(GAP);
        window.content((box, w, h) -> {
            narrow = w < NARROW;
            int body = h - 2 * BAR - 2 * GAP;
            boolean railScrolls = body - 6 < RAIL.size() * 22 + 6;
            int railW = (narrow ? 26 : 100) + (railScrolls ? 9 : 0), shelfW = Math.round(w * (narrow ? 0.38F : 0.33F));
            int pageW = w - railW - shelfW - 2 * GAP;
            railRoom = body - 6;
            // Inside the well's edge, and always leaving room for a scrollbar so nothing moves when it comes
            shelfRoom = shelfW - 8 - 9;
            pageRoom = pageW - 8 - 9;

            Box head = Box.row(Size.fill(), Size.fixed(BAR)).gap(3).align(Box.Align.START, Box.Align.CENTER);
            head.child(LayoutKit.text(title, () -> theme.text).sizing(Size.expand(), Size.content()).margins(Insets.left(1)));
            head.child(new Widget<>(search, Size.fixed(narrow ? 120 : 170), Size.fixed(BAR - 2)));
            head.child(new Widget<>(clear));
            head.child(new Widget<>(cog));
            box.child(head);
            box.child(Box.row(Size.fill(), Size.expand()).gap(GAP)
                    .child(well(railW, 3, railScroll)).child(well(shelfW, 4, shelfScroll)).child(well(pageW, 4, pageScroll)));
            box.child(foot);
            fill();
        });

        var root = Box.column(Size.fill(), Size.fill()).align(Box.Align.CENTER, Box.Align.CENTER);
        root.child(window);
        view = addWidget(kit.view(this, root));

        if (review != null)
            openReview();
    }

    private Node well(int width, int padding, Scroll inside) {
        Box well = Box.column(Size.fixed(width), Size.fill());
        well.padding(Insets.of(padding)).surface((g, x, y, w, h) -> theme.drawInsetFrame(g, x + 1, y + 1, w - 2, h - 2, theme.wellBg));
        return well.child(inside);
    }

    /** A widget that keeps the keyboard when the lists are made again. */
    Node named(String name, AbstractWidget widget) {
        named.put(name, widget);
        return new Widget<>(widget);
    }

    private void fill() {
        named.clear();
        rows.clear();
        fillRail();
        fillShelf();
        fillPage();
        fillFoot();
        stale = false;
    }

    private void refill() {
        GuiEventListener focused = view.getFocused();
        String kept = named.entrySet().stream().filter(e -> e.getValue() == focused).map(Map.Entry::getKey).findFirst().orElse(null);
        fill();
        view.layout();
        AbstractWidget again = kept == null ? null : named.get(kept);
        if (again != null && again.active)
            view.setFocused(again);
    }

    private int wellText() {
        return theme.text;
    }

    private int wellMuted() {
        return theme.muted;
    }

    private int heading() {
        return GuiKitTheme.ensureContrast(theme.accentBlue, theme.wellBg, 4.5);
    }

    // ---- the rail

    private void fillRail() {
        rail.clear();
        RAIL.forEach((id, icons) -> {
            if (id.equals(CHANGED))
                rail.child(new Node(Size.fill(), Size.fixed(Math.max(4, railRoom - RAIL.size() * 22 - 2))));
            rail.child(railEntry(id, icons));
        });
    }

    private Node railEntry(String id, List<String> icons) {
        boolean selected = query.isEmpty() && category.equals(id);
        Component name = say("category." + id);
        Box entry = Box.row(Size.fill(), Size.fixed(21)).gap(3).align(narrow ? Box.Align.CENTER : Box.Align.START, Box.Align.CENTER);
        entry.padding(Insets.horizontal(2));
        entry.surface((g, x, y, w, h) -> {
            theme.drawRow(g, x, y, w, h, entry.hovered(), selected);
        });
        entry.child(new ItemIcon(this::theme, ItemIcon.stack(icons), 16, 1, false));
        long count = id.equals(CHANGED) ? changes().size() : id.equals(MISSING) ? SettingsCatalogue.settings().stream().filter(s -> !s.usable()).count() : -1;

        if (narrow)
            entry.tooltip(count < 0 ? name : Component.empty().append(name).append(" (" + count + ")"));
        else {
            entry.child(LayoutKit.text(name, () -> selected ? theme.rowSelText : theme.rowText).sizing(Size.expand(), Size.content()));
            if (count >= 0)
                entry.child(LayoutKit.text(Component.literal(Long.toString(count)), () -> selected ? theme.rowSelText : theme.rowMuted));
        }

        entry.onClick((x, y, button) -> {
            if (button != 0)
                return false;
            LayoutKit.click();
            category(id);
            return true;
        });
        return entry.id("rail." + id);
    }

    void category(String id) {
        category = lastCategory = id;
        shelfScroll.scrollTo(0);
        search.setValue("");
        stale = true;
    }

    // ---- the shelf

    private boolean visible(Feature f) {
        return showMissing || f.usable();
    }

    boolean visible(Setting s) {
        return showMissing || s.usable();
    }

    private List<Setting> changes() {
        return SettingsCatalogue.settings().stream().filter(s -> s.usable() && session.custom(s)).toList();
    }

    private void fillShelf() {
        shelf.clear();

        switch (category) {
            case CHANGED -> {
                var list = changes();
                shelf.child(shelfTitle(list.isEmpty() ? say("changed.none") : say(list.size() == 1 ? "changed.title_one" : "changed.title", list.size())));
                list.forEach(s -> shelf.child(rows.row(s, shelfRoom, Place.ELSEWHERE)));
            }
            case MISSING -> {
                long count = SettingsCatalogue.settings().stream().filter(s -> !s.usable()).count();
                shelf.child(shelfTitle(count == 0 ? say("missing.none") : say("missing.title", count)));

                if (count == 0)
                    return;

                Box everywhere = Box.column(Size.fill(), Size.content()).gap(2);
                everywhere.padding(Insets.of(4)).surface((g, x, y, w, h) -> theme.drawRow(g, x, y, w, h, false, false));
                var toggle = new KitSwitch(this::theme, 0, 0, Component.empty(), showMissing, this::showMissing);
                everywhere.child(SettingRows.beside(LayoutKit.text(say("missing.everywhere"), rows::text), named("showMissing", toggle),
                        KitSwitch.W, shelfRoom - 8));
                everywhere.child(LayoutKit.text(say("missing.about"), rows::muted));
                shelf.child(everywhere);
                SettingsCatalogue.all().stream().filter(f -> !f.usable()).forEach(f -> shelf.child(tile(f)));

                var partly = SettingsCatalogue.all().stream().filter(f -> f.usable() && f.settings().stream().anyMatch(s -> !s.usable())).toList();
                if (!partly.isEmpty())
                    shelf.child(shelfTitle(say("missing.partly")));
                for (Feature f : partly) {
                    Box one = Box.column(Size.fill(), Size.content()).gap(1);
                    one.padding(Insets.of(4));
                    kit.row(one, false, () -> open(f));
                    one.child(LayoutKit.text(Component.literal(f.name()), rows::text));
                    one.child(LayoutKit.text(Component.literal(String.join(", ", f.settings().stream().flatMap(s -> s.missing().stream())
                            .map(Setting.Mod::name).distinct().toList())), rows::muted));
                    shelf.child(one);
                }
            }
            default -> {
                for (String c : SettingsCatalogue.CATEGORIES) {
                    if (!category.equals(ALL) && !category.equals(c))
                        continue;
                    var features = SettingsCatalogue.all().stream().filter(f -> f.category.equals(c) && visible(f)).toList();
                    if (features.isEmpty() && category.equals(ALL))
                        continue;
                    shelf.child(shelfTitle(say("category." + c)));
                    if (features.isEmpty())
                        shelf.child(LayoutKit.text(say("category.empty"), this::wellMuted).margins(Insets.of(2)));
                    features.forEach(f -> shelf.child(tile(f)));
                }
            }
        }
    }

    private Node shelfTitle(Component text) {
        return LayoutKit.text(text, this::wellMuted).margins(Insets.of(3, 2, 1, 0));
    }

    private Node tile(Feature f) {
        boolean usable = f.usable(), selected = f == feature && query.isEmpty();
        Setting master = f.master;
        Box tile = Box.row(Size.fill(), Size.content()).gap(4).align(Box.Align.START, Box.Align.CENTER);
        tile.padding(Insets.of(3, 3, 3, 4));
        tile.surface((g, x, y, w, h) -> {
            theme.drawRow(g, x, y, w, h, tile.hovered(), selected);
            if (!usable)
                SettingRows.dashes(g, x, y, w, h, theme.rowMuted);
        });

        var icon = new ItemIcon(this::theme, ItemIcon.stack(f.icons), 20, 1, true);
        icon.faded = () -> !usable || master != null && !session.on(master);
        icon.marked = () -> usable && f.settings().stream().anyMatch(s -> s.usable() && session.custom(s));
        tile.child(icon);

        Box words = Box.column(Size.fixed(shelfRoom - 7 - 20 - 4 - (master != null && usable ? KitSwitch.W + 4 : 0)), Size.content());
        words.child(LayoutKit.text(Component.literal(f.name()), () -> selected ? theme.rowSelText : usable ? theme.rowText : theme.rowMuted));
        if (!usable) {
            // One line only: what it waits for in full is on its page
            String needs = say("needs", f.missingNames()).getString();
            int room = shelfRoom - 36;
            words.child(LayoutKit.text(Component.literal(font.width(needs) <= room ? needs : font.plainSubstrByWidth(needs, room - 6) + "…"),
                    () -> selected ? theme.rowSelText : rows.amber()));
        }
        tile.child(words);

        if (master != null && usable)
            tile.child(rows.toggle("tile." + f.id, master, rows.enabled(master)));

        tile.onClick((x, y, button) -> {
            if (button == 0) {
                LayoutKit.click();
                open(f);
                return true;
            }
            // A right click switches it without opening it
            if (button != 1 || master == null || !rows.enabled(master))
                return false;
            LayoutKit.click();
            change(master, !session.on(master), true);
            return true;
        });
        return tile.id("tile." + f.id);
    }

    void open(Feature f) {
        feature = f;
        lastFeature = f.id;
        pageScroll.scrollTo(0);
        search.setValue("");
        stale = true;
    }

    // ---- the page

    private void fillPage() {
        page.clear();

        if (query.isEmpty())
            fillFeature(feature);
        else
            fillSearch();
    }

    private void fillFeature(Feature f) {
        Setting master = f.master;
        boolean usable = f.usable();
        Box head = Box.row(Size.fill(), Size.content()).gap(6).align(Box.Align.START, Box.Align.CENTER);
        head.margins(Insets.bottom(3));
        var icon = new ItemIcon(this::theme, ItemIcon.stack(f.icons), 36, 2, true);
        icon.faded = () -> !usable || master != null && !session.on(master);
        head.child(icon);
        head.child(Box.column(Size.fixed(pageRoom - 36 - 6 - (master != null ? KitSwitch.W + 6 : 0)), Size.content()).gap(1)
                .child(LayoutKit.text(Component.literal(f.name()), this::wellText))
                .child(LayoutKit.text(Component.literal(f.about()), this::wellMuted)));
        if (master != null)
            head.child(rows.toggle("page.master", master, rows.enabled(master)));
        page.child(head);

        var all = f.settings();
        if (!usable)
            note(say("note.needs", f.missingNames()));

        if (all.stream().allMatch(session::locked))
            note(minecraft.level == null ? say("note.no_world") : Component.literal(SettingsSession.lockReason()));
        else if (all.stream().anyMatch(session::locked))
            note(say(minecraft.level == null ? "note.some_no_world" : "note.some_server"));
        else if (SettingsSession.onServer() && all.stream().anyMatch(s -> s.file == File.COMMON && s.scope == Scope.WORLD))
            note(say("note.own_file"));

        if (!f.links.isEmpty() && usable) {
            Box links = Box.wrap(Size.fill(), Size.content()).gap(3);
            for (String link : f.links) {
                var button = kit.button(say("link." + link), 16, () -> follow(link));
                button.active = minecraft.level != null;
                if (!button.active)
                    button.setTooltip(Tooltip.create(say("link.no_world")));
                links.child(named("link." + link, button));
            }
            page.child(links.margins(Insets.bottom(2)));
        }

        if (master != null)
            page.child(rows.row(master, pageRoom, Place.MASTER));

        var groups = f.groups.stream().filter(g -> g.settings().stream().anyMatch(this::visible)).toList();
        if (master != null && !session.on(master) && !groups.isEmpty())
            page.child(LayoutKit.text(say("note.off"), this::wellMuted).margins(Insets.of(3, 1, 2, 0)));

        groups.forEach(g -> group(f, g));

        long hidden = all.stream().filter(s -> !s.usable()).count();
        if (hidden > 0 && !showMissing && usable)
            more(hidden);
    }

    private void group(Feature f, Group group) {
        var shown = group.settings().stream().filter(this::visible).toList();
        boolean folded = group.remembered() && !unfolded.contains(f.id);
        boolean same = shown.stream().map(s -> s.scope).distinct().count() == 1;
        Component title = say("group." + group.title());

        Box line = Box.row(Size.fill(), Size.content()).gap(6).align(Box.Align.START, Box.Align.END);
        line.margins(Insets.of(7, 0, 1, 1));
        if (group.remembered()) {
            var fold = new LinkText(Component.literal(title.getString() + " (" + shown.size() + ")"), this::heading, () -> {
                if (!unfolded.remove(f.id))
                    unfolded.add(f.id);
                stale = true;
            });
            line.child(rows.new Caret(!folded)).child(named("fold", fold)).child(LayoutKit.space());
        } else
            line.child(LayoutKit.text(title, this::heading).sizing(Size.expand(), Size.content()));
        if (same)
            line.child(LayoutKit.text(SettingRows.scope(shown.getFirst()), this::wellMuted));
        page.child(line);
        page.child(new Node(Size.fill(), Size.fixed(2)).surface((g, x, y, w, h) -> theme.drawDivider(g, x, y, w)));

        if (folded)
            return;

        if (group.tiers())
            page.child(rows.tiers(group, pageRoom));
        else
            shown.forEach(s -> page.child(rows.row(s, pageRoom, same ? Place.GROUP : Place.MIXED)));
    }

    private void note(Component text) {
        Box note = Box.column(Size.fill(), Size.content());
        note.padding(Insets.of(4, 3, 7, 4)).surface((g, x, y, w, h) -> {
            g.fill(x, y, x + w, y + h, theme.rowFill);
            g.fill(x, y, x + 2, y + h, rows.amber());
        });
        page.child(note.child(LayoutKit.text(text, rows::text)));
    }

    /** "3 more for mods you do not have. Show" */
    private void more(long hidden) {
        Box line = Box.wrap(Size.fill(), Size.content()).gap(5);
        line.margins(Insets.of(5, 3, 2, 0));
        line.child(LayoutKit.text(say("more_missing", hidden), this::wellMuted));
        line.child(named("more", new LinkText(say("show"), this::heading, () -> showMissing(true))));
        page.child(line);
    }

    // ---- search

    private record Hit(Setting setting, int score) {
    }

    /** Every word has to be somewhere; the name counts most, then the feature and the mods, then the help text. */
    private static int score(Setting s, String[] words) {
        String name = TextMatch.fold(s.label() + " " + s.key);
        String around = TextMatch.fold(SettingsCatalogue.home(s).name() + " " + String.join(" ", s.mods.stream().map(Setting.Mod::name).toList()));
        String help = TextMatch.fold(s.help());
        int score = 0;
        for (String word : words) {
            int found = name.contains(word) ? 9 : around.contains(word) ? 4 : help.contains(word) ? 1 : 0;
            if (found == 0)
                return 0;
            score += found;
        }
        return score;
    }

    private void fillSearch() {
        String[] words = TextMatch.words(query);
        var hits = SettingsCatalogue.settings().stream().map(s -> new Hit(s, score(s, words))).filter(h -> h.score > 0)
                .sorted(Comparator.<Hit>comparingInt(h -> words.length == 0 ? 0 : TextMatch.rank(words, h.setting.label()))
                        .thenComparing((a, b) -> b.score - a.score))
                .map(Hit::setting).toList();
        var shown = hits.stream().filter(this::visible).toList();

        page.child(LayoutKit.text(shown.isEmpty() ? say("search.none", query)
                : say(shown.size() == 1 ? "search.one" : "search.many", shown.size(), query), this::wellText).margins(Insets.of(3, 3, 2, 0)));
        if (hits.size() > shown.size())
            more(hits.size() - shown.size());
        shown.stream().limit(40).forEach(s -> page.child(rows.row(s, pageRoom, Place.ELSEWHERE)));
        if (shown.size() > 40)
            page.child(LayoutKit.text(say("search.more"), this::wellMuted).margins(Insets.of(4)));
    }

    // ---- the foot

    private List<Setting> changedNow() {
        return SettingsCatalogue.settings().stream().filter(session::changed).toList();
    }

    private void fillFoot() {
        foot.clear();
        var changed = changedNow();
        long waiting = changed.stream().filter(s -> s.when != When.NOW).count();
        Box words = Box.row(Size.expand(), Size.content()).gap(5);

        words.child(LayoutKit.text(changed.isEmpty() ? say(narrow ? "foot.none_short" : "foot.none")
                : say("foot.changed", changed.size()), changed.isEmpty() ? this::wellMuted : this::wellText));
        if (waiting > 0)
            words.child(LayoutKit.text(say(waiting == 1 ? "foot.waits" : "foot.wait", waiting),
                    () -> GuiKitTheme.ensureContrast(theme.accentGold, theme.panelBg, 4.5)));
        foot.child(words);

        if (!changed.isEmpty())
            foot.child(named("review", kit.button(say("review"), 17, this::openReview)));
        foot.child(named("done", kit.button(say("done"), 40, 17, this::onClose).setPrimary(true)));
    }

    // ---- what was changed

    private void openReview() {
        var changed = changedNow();
        if (changed.isEmpty()) {
            review = null;
            return;
        }

        int w = Math.min(300, width - 40);
        Box list = Box.column(Size.fill(), Size.content()).gap(SettingRows.GAP);
        for (When when : When.values()) {
            var those = changed.stream().filter(s -> s.when == when).toList();
            if (those.isEmpty())
                continue;
            list.child(LayoutKit.text(say("works." + when.name().toLowerCase(Locale.ROOT)), when == When.NOW ? this::wellMuted
                    : () -> GuiKitTheme.ensureContrast(theme.accentGold, theme.wellBg, 4.5)).margins(Insets.of(4, 1, 2, 0)));
            for (Setting s : those) {
                Box row = Box.row(Size.fill(), Size.content()).gap(4).align(Box.Align.START, Box.Align.CENTER);
                row.padding(Insets.of(4)).surface((g, x, y, rw, rh) -> theme.drawRow(g, x, y, rw, rh, false, false));
                var undo = kit.button(say("undo"), 15, () -> undo(List.of(s)));
                row.child(Box.column(Size.fixed(w - 16 - 6 - 9 - 8 - undo.getWidth() - 4), Size.content()).gap(1)
                        .child(LayoutKit.text(Component.literal(s.label()), rows::text))
                        .child(LayoutKit.text(whatChanged(s), rows::muted)));
                row.child(new Widget<>(undo));
                list.child(row);
            }
        }

        int most = Math.min(290, height - 40);
        int tall = Math.min(most, 62 + changed.size() * 30 + 14 * (int) changed.stream().map(s -> s.when).distinct().count());
        Box window = Box.column(Size.fixed(w), Size.fixed(tall)).gap(5);
        window.padding(Insets.of(7, 7, 8, 8)).surface((g, x, y, bw, bh) -> theme.drawPopover(g, x, y, bw, bh));
        window.child(LayoutKit.text(say("review.title"), this::wellText));
        window.child(Box.column(Size.fill(), Size.expand()).child(kit.scroll(Size.fill(), Size.expand(), list))
                .padding(Insets.of(3)).surface((g, x, y, bw, bh) -> theme.drawInsetFrame(g, x + 1, y + 1, bw - 2, bh - 2, theme.wellBg)));
        window.child(Box.row(Size.fill(), Size.fixed(17))
                .child(new Widget<>(kit.button(say("undo_all"), 17, () -> undo(changed))))
                .child(LayoutKit.space())
                .child(new Widget<>(kit.button(say("back"), 50, 17, () -> review = null).setPrimary(true))));

        var root = Box.column(Size.fill(), Size.fill()).align(Box.Align.CENTER, Box.Align.CENTER);
        root.child(window);
        root.onClick((x, y, button) -> {
            if (!window.contains(x, y))
                review = null;
            return true;
        });
        review = kit.view(this, root);
    }

    /** "Old to new", or for a list what came and what went. */
    private Component whatChanged(Setting s) {
        String home = SettingsCatalogue.home(s).name();

        if (session.before(s) instanceof List<?> old && session.get(s) instanceof List<?> now) {
            var parts = new ArrayList<String>();
            now.stream().filter(o -> !old.contains(o)).forEach(o -> parts.add("+ " + o));
            old.stream().filter(o -> !now.contains(o)).forEach(o -> parts.add("- " + o));
            return say("review.list", String.join(", ", parts), home);
        }

        return say("review.from_to", s.show(session.before(s)), s.show(session.get(s)), home);
    }

    private void undo(List<Setting> settings) {
        settings.forEach(s -> change(s, session.before(s), true));
        openReview();
    }

    // ---- doing

    /** Sets a value. {@code rebuild} makes the lists again; without it only what is said about the values is brought up to date. */
    boolean change(Setting s, Object v, boolean rebuild) {
        if (!session.set(s, v))
            return false;

        if (s.key.equals("spawnWardTheme") || s.key.startsWith("guiGlass"))
            theme = FoxKit.PREFS.loadTheme();

        if (rebuild)
            stale = true;
        else {
            rows.refresh();
            fillRail();
            fillFoot();
        }
        return true;
    }

    /** The display menu changed the theme or the glass, and saved it. */
    private void look() {
        session.forget(List.of(SettingsCatalogue.setting("spawnWardTheme"), SettingsCatalogue.setting("guiGlass"),
                SettingsCatalogue.setting("guiGlassBlur")));
        theme = FoxKit.PREFS.loadTheme();
        stale = true;
    }

    void expand(Setting s) {
        if (!expanded.remove(s))
            expanded.add(s);
        stale = true;
    }

    void tier(int index) {
        tier = index;
        stale = true;
    }

    private void showMissing(boolean show) {
        showMissing = show;
        if (!visible(feature))
            feature = SettingsCatalogue.all().stream().filter(this::visible).findFirst().orElse(feature);
        stale = true;
    }

    private void follow(String link) {
        SettingsLinks.open(link, this);
    }

    @Override
    public void tick() {
        super.tick();
        // Its world was left or opened to others while the screen stood there
        boolean locked = !SettingsSession.ownsWorld();
        if (locked != wasLocked) {
            wasLocked = locked;
            stale = true;
        }
    }

    private boolean wasLocked = !SettingsSession.ownsWorld();

    // ---- drawing and input

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (stale)
            refill();

        super.render(g, mouseX, mouseY, partialTick);
        boolean under = review != null;
        view.render(g, under ? -1 : mouseX, under ? -1 : mouseY, partialTick);

        if (under) {
            g.pose().pushPose();
            // Items are drawn up to z 232
            g.pose().translate(0, 0, 300);
            g.fill(0, 0, width, height, 0xA0000000);
            review.render(g, mouseX, mouseY, partialTick);
            g.pose().popPose();
        }
    }

    @Override
    public List<? extends GuiEventListener> children() {
        return review != null ? List.of(review) : super.children();
    }

    /** The wheel scrolls the lists. Sliders and buttons under the mouse would take it, and change a setting nobody meant to change. */
    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        var under = (review != null ? review : view).nodesAt(mouseX, mouseY);
        for (int i = under.size() - 1; i >= 0; i--)
            if (under.get(i) instanceof Scroll scroll)
                return scroll.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        return false;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // A click elsewhere ends typing
        var target = review != null ? review : view;
        if (target.getFocused() instanceof EditBox box && !box.isMouseOver(mouseX, mouseY))
            target.setFocused(null);
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && (review != null || !query.isEmpty())) {
            if (review != null)
                review = null;
            else
                search.setValue("");
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_F && hasControlDown() && review == null) {
            setFocused(view);
            view.setFocused(search);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /** Also when another screen opens over this one: that one may write the same files. */
    @Override
    public void removed() {
        session.save();
        super.removed();
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return parent == null || parent.isPauseScreen();
    }

    // ---- for client/dev/SettingsShot

    /** Puts the screen into a state worth a picture, as clicks would. */
    public void devShow(String categoryId, String featureId, String typed, boolean missing) {
        showMissing(missing);
        category(categoryId);
        open(SettingsCatalogue.feature(featureId));
        search.setValue(typed);
        refill();
    }

    public void devExpand(String... keys) {
        expanded.clear();
        Arrays.stream(keys).map(SettingsCatalogue::setting).forEach(expanded::add);
        stale = true;
    }

    public void devReview() {
        openReview();
    }

    public void devScroll(int pixels) {
        pageScroll.scrollTo(pixels);
    }

    public boolean devChange(String key, Object value) {
        return change(SettingsCatalogue.setting(key), value, true);
    }

    public @Nullable AbstractWidget devWidget(String name) {
        return named.get(name);
    }

    public LayoutView devView() {
        return view;
    }
}
