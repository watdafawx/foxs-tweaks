package dev.watdafawx.foxstweaks.client.settings;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.client.settings.Setting.Kind;
import dev.watdafawx.foxstweaks.client.settings.Setting.When;
import dev.watdafawx.foxstweaks.client.settings.SettingsCatalogue.Group;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitButton;
import io.github.watdafawx.foxui.KitDropdown;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitSegmentedControl;
import io.github.watdafawx.foxui.KitSwitch;
import io.github.watdafawx.foxui.KitTrackSlider;
import io.github.watdafawx.foxui.layout.Box;
import io.github.watdafawx.foxui.layout.Insets;
import io.github.watdafawx.foxui.layout.LayoutKit;
import io.github.watdafawx.foxui.layout.Node;
import io.github.watdafawx.foxui.layout.Size;
import io.github.watdafawx.foxui.layout.Text;
import io.github.watdafawx.foxui.layout.Widget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** Builds the rows of {@link SettingsScreen}: a setting's name, its control, its help and what there is to know about it. */
final class SettingRows {
    static final int GAP = 2;
    /** Rows narrower than this put the control under the name. */
    private static final int STACK = 200;
    private static final int PAD = 5, CARET = 8;
    private static final double GRID = 0.05;

    /** Where a row is shown, which decides what it still has to say. */
    enum Place {
        /** Under its group on the feature's page; the group heading says whom it is for. */
        GROUP,
        /** The same, in a group whose settings differ in that. */
        MIXED,
        /** The feature's own switch, which sits in the page's header. */
        MASTER,
        /** Away from its feature: search results and the list of changes. */
        ELSEWHERE
    }

    private final SettingsScreen screen;
    private final SettingsSession session;
    private final Supplier<GuiKitTheme> theme;
    private final LayoutKit kit;
    /** Run after a change that leaves the rows standing (typing, dragging). */
    private final List<Runnable> live = new ArrayList<>();
    /** How wide the control built last is. */
    private int controlWidth;

    SettingRows(SettingsScreen screen, SettingsSession session, Supplier<GuiKitTheme> theme, LayoutKit kit) {
        this.screen = screen;
        this.session = session;
        this.theme = theme;
        this.kit = kit;
    }

    void clear() {
        live.clear();
    }

    void refresh() {
        live.forEach(Runnable::run);
    }

    // ---- colours on a row

    int text() {
        return theme.get().rowText;
    }

    int muted() {
        return theme.get().rowMuted;
    }

    int amber() {
        GuiKitTheme t = theme.get();
        return GuiKitTheme.ensureContrast(t.accentGold, t.rowBg, 4.5);
    }

    int link() {
        GuiKitTheme t = theme.get();
        return GuiKitTheme.ensureContrast(t.accentBlue, t.rowBg, 4.5);
    }

    private static Component say(String key, Object... args) {
        return Component.translatable("foxstweaks.settings." + key, args);
    }

    /**
     * Something with text at the left, a control at the right. A row measures the height of what fills it as if it had the whole
     * width, so text that wraps next to a control would run into the line below: the left part gets its width here.
     */
    static Box beside(Node left, Node right, int rightWidth, int width) {
        left.sizing(Size.fixed(Math.max(20, width - rightWidth - 5)), Size.content());
        return Box.row(Size.fill(), Size.content()).gap(5).align(Box.Align.START, Box.Align.CENTER).child(left).child(right);
    }

    // ---- the row

    Node row(Setting s, int width, Place place) {
        boolean open = screen.expanded.contains(s), enabled = enabled(s);
        int inner = width - 2 * PAD;
        Box row = Box.column(Size.fill(), Size.content());
        row.padding(Insets.of(4, 4, PAD, PAD)).surface((g, x, y, w, h) -> {
            theme.get().drawRow(g, x, y, w, h, false, false);
            if (!s.usable())
                dashes(g, x, y, w, h, theme.get().rowMuted);
        }).id("row." + s.key);

        Box name = Box.row(Size.expand(), Size.content()).align(Box.Align.START, Box.Align.START);
        name.child(new Caret(open));
        Text label = new Text(Component.literal(s.label()), () -> s.usable() ? text() : muted());
        name.child(label.sizing(Size.fixed(inner - CARET), Size.content()));
        name.onClick((x, y, button) -> {
            if (button != 0)
                return false;
            LayoutKit.click();
            screen.expand(s);
            return true;
        });

        if (s.kind == Kind.LIST || s.kind == Kind.TEXT && place != Place.MASTER) {
            row.child(name.sizing(Size.fill(), Size.content()));
        } else {
            Node control;
            if (place == Place.MASTER) {
                String state = s.show(session.get(s));
                control = new Text(Component.literal(state), this::muted);
                controlWidth = Minecraft.getInstance().font.width(state);
            } else
                control = control(s, enabled, inner - CARET, place.name());
            boolean stacked = inner < STACK && s.kind != Kind.SWITCH && place != Place.MASTER;

            if (stacked) {
                row.child(name.sizing(Size.fill(), Size.content()));
                row.child(control.margins(Insets.of(3, 0, CARET, 0)));
            } else {
                label.sizing(Size.fixed(Math.max(20, inner - controlWidth - 5 - CARET)), Size.content());
                row.child(beside(name, control, controlWidth, inner));
            }
        }

        if (s.kind == Kind.TEXT)
            row.child(control(s, enabled, inner - CARET, place.name()).margins(Insets.of(3, 1, CARET, 0)));

        if (HudSpotPicker.KEYS.contains(s.key) && place != Place.ELSEWHERE)
            row.child(Box.row(Size.fill(), Size.content()).align(Box.Align.CENTER, Box.Align.START)
                    .child(new HudSpotPicker(s, session, theme, ItemIcon.stack(SettingsCatalogue.home(s).icons), Math.min(184, inner), enabled,
                            v -> screen.change(s, v, true)).margins(Insets.of(4, 3, 0, 0))));

        if (s.kind == Kind.LIST)
            row.child(chips(s, enabled, inner - CARET).margins(Insets.of(3, 1, CARET, 0)));

        // The list of changes is narrow: there the name has to do
        String help = open ? s.help() : place == Place.ELSEWHERE && inner < STACK ? "" : s.summary();

        if (!help.isEmpty())
            row.child(LayoutKit.text(Component.literal(help), this::muted).margins(Insets.of(2, 0, CARET, 0)));

        if (open) {
            row.child(LayoutKit.text(defaults(s), this::text).margins(Insets.of(4, 0, CARET, 0)));
            row.child(LayoutKit.text(Component.literal(s.file.fileName() + ": " + s.path()), this::muted).margins(Insets.of(1, 0, CARET, 0)));
        }

        Box about = Box.wrap(Size.fill(), Size.content());
        about.margins(Insets.left(CARET));
        about(about, s, place, inner - CARET);
        live.add(() -> about(about, s, place, inner - CARET));
        return row.child(about);
    }

    private Component defaults(Setting s) {
        String fallback = s.fallback() instanceof List<?> list && !list.isEmpty() ? String.join(", ", list.stream().map(Object::toString).toList())
                : s.show(s.fallback());
        return s.ranged() ? say("default_range", fallback, s.show(s.min()), s.show(s.max())) : say("default", fallback);
    }

    /** The small line under a row: what is in the way, when a change works, whom it is for, and the way back to the default. */
    private void about(Box line, Setting s, Place place, int room) {
        line.clear();
        var parts = new ArrayList<Node>();
        boolean locked = session.locked(s);

        if (place == Place.ELSEWHERE) {
            var home = SettingsCatalogue.home(s);
            parts.add(link("home." + s.key, Component.literal(home.name()), room, () -> screen.open(home)));
        }

        if (!s.usable())
            parts.add(LayoutKit.text(say("needs", s.missingNames()), this::amber));
        else if (s.when != When.NOW)
            parts.add(LayoutKit.text(say("works." + s.when.name().toLowerCase()), () -> session.changed(s) ? amber() : muted()));

        if (locked) {
            if (place == Place.MIXED || place == Place.ELSEWHERE)
                parts.add(LayoutKit.text(Component.literal(SettingsSession.lockReason()), this::muted));
        } else if (s.usable()) {
            if (place != Place.GROUP)
                parts.add(LayoutKit.text(scope(s), this::muted));

            if (session.custom(s))
                parts.add(link("reset." + s.key, s.kind == Kind.LIST ? say("reset_list") : say("reset", s.show(s.fallback())), room, () -> screen.change(s, s.fallback(), true)));
        }

        // The space above belongs to the parts, so that a line without any takes no room
        parts.forEach(p -> line.child(p.margins(Insets.of(3, 0, 0, 8))));
    }

    static Component scope(Setting s) {
        return say("scope." + s.scope.name().toLowerCase());
    }

    private Node link(String key, Component text, int room, Runnable action) {
        var link = new LinkText(text, this::link, action);
        link.setWidth(Math.min(link.getWidth(), room - 8));
        return screen.named(key, link);
    }

    boolean enabled(Setting s) {
        return s.usable() && !session.locked(s);
    }

    // ---- controls

    private Node control(Setting s, boolean enabled, int most, String where) {
        int room = Math.min(most, 118);
        String key = where + "." + s.key;
        Component label = Component.literal(s.label());

        return switch (s.kind) {
            case SWITCH -> toggle(key, s, enabled);
            case CHOICE -> choice(key, s, enabled, Math.min(most, 165));
            case TEXT -> text(key, s, enabled, most);
            case LIST -> LayoutKit.text(Component.literal(s.show(session.get(s))), this::muted);
            default -> slides(s) ? slider(key, s, enabled, room, label) : number(key, s, enabled, room);
        };
    }

    Node toggle(String key, Setting s, boolean enabled) {
        var button = new KitSwitch(theme, 0, 0, Component.empty(), session.on(s), on -> screen.change(s, on, true));
        button.setMessage(Component.literal(s.label()));
        button.active = enabled;
        controlWidth = KitSwitch.W;
        return screen.named(key, button);
    }

    private Node choice(String key, Setting s, boolean enabled, int room) {
        var options = s.choices();
        var names = options.stream().map(o -> (Component) Component.literal(s.show(o))).toList();
        var font = Minecraft.getInstance().font;
        AbstractWidget widget;
        int strip = KitSegmentedControl.preferredWidth(font, names, null);

        if (options.size() <= 3 && strip <= Math.min(room, 130))
            widget = new KitSegmentedControl(theme, 0, 0, strip, 15, names, options.indexOf(session.get(s)), i -> screen.change(s, options.get(i), true));
        else {
            int widest = names.stream().mapToInt(font::width).max().orElse(0) + 24;
            widget = new KitDropdown<>(theme, FoxKit.POPOVERS, Math.min(room, widest), 16, options, session.get(s),
                    o -> Component.literal(s.show(o)), o -> screen.change(s, o, true));
        }

        widget.active = enabled;
        controlWidth = widget.getWidth();
        return screen.named(key, widget);
    }

    /** Short ranges get a slider, as long as it can stand on the value there is now. */
    private boolean slides(Setting s) {
        if (!s.ranged())
            return false;

        double min = s.min().doubleValue(), max = s.max().doubleValue();

        if (s.kind == Kind.WHOLE)
            return max - min <= 128;

        double step = (session.number(s) - min) / GRID;
        return max <= 4 && Math.abs(step - Math.round(step)) < 1e-6;
    }

    private Node slider(String key, Setting s, boolean enabled, int room, Component label) {
        double min = s.min().doubleValue(), step = s.kind == Kind.WHOLE ? 1 : GRID;
        int steps = (int) Math.round((s.max().doubleValue() - min) / step);
        var slider = new KitTrackSlider(theme, 0, 0, room, 14, label, 0, 0, steps, (int) Math.round((session.number(s) - min) / step), "",
                v -> screen.change(s, s.number(min + v * step), false)).formatter(v -> s.show(s.number(min + v * step)));
        slider.active = enabled;
        controlWidth = room;
        return screen.named(key, slider);
    }

    private static String plain(Object v) {
        return v instanceof Double d ? Setting.decimal(d) : v.toString();
    }

    private Node number(String key, Setting s, boolean enabled, int room) {
        int side = 15, field = Math.min(room, s.ranged() && s.max().doubleValue() > 99999 ? 118 : 88) - 2 * side - 2;
        var box = new KitEditBox(theme, Minecraft.getInstance().font, 0, 0, field, side, Component.literal(s.label())) {
            @Override
            public void setFocused(boolean focused) {
                boolean left = isFocused() && !focused;
                super.setFocused(focused);
                // What cannot be used does not stay in the field
                if (left && isInvalid())
                    setValue(plain(session.get(s)));
            }
        };
        box.setMaxLength(24);
        box.setValue(plain(session.get(s)));
        box.setCursorPosition(0);
        box.setHighlightPos(0);
        box.setFilter(t -> t.matches("[-0-9., ]*"));
        box.setResponder(typed -> {
            Object v = s.parse(typed);
            box.setInvalid(v == null);
            if (v != null && !v.equals(session.get(s)))
                screen.change(s, v, false);
        });
        box.setEditable(enabled);
        box.active = enabled;
        if (s.ranged())
            box.setTooltip(net.minecraft.client.gui.components.Tooltip.create(say("range", s.show(s.min()), s.show(s.max()))));

        IntConsumer step = way -> {
            double by = step(s) * (Screen.hasShiftDown() ? 10 : 1), now = session.number(s);
            box.setValue(plain(s.number(now + way * by)));
        };
        KitButton less = kit.button(Component.literal("-"), side, side, () -> step.accept(-1));
        KitButton more = kit.button(Component.literal("+"), side, side, () -> step.accept(1));
        less.active = more.active = enabled;
        controlWidth = field + 2 * side + 2;
        return Box.row(Size.content(), Size.content()).gap(1)
                .child(screen.named(key + ".less", less)).child(screen.named(key, box)).child(screen.named(key + ".more", more));
    }

    /** One click of - or +: ones, tens for wide ranges, and the size of the number itself for the huge ones. */
    private double step(Setting s) {
        if (!s.ranged())
            return 1;

        double max = s.max().doubleValue(), span = max - s.min().doubleValue();

        if (max > 99999)
            return Math.max(1, Math.pow(10, Long.toString(Math.abs((long) session.number(s))).length() - 1));

        // HUD offsets are moved by single pixels
        return span > 1500 && s.file != Setting.File.CLIENT ? 10 : 1;
    }

    private Node text(String key, Setting s, boolean enabled, int room) {
        var box = new KitEditBox(theme, Minecraft.getInstance().font, 0, 0, room, 15, Component.literal(s.label()));
        box.setMaxLength(1024);
        box.setValue(session.get(s).toString());
        box.setCursorPosition(0);
        box.setHighlightPos(0);
        box.setPlaceholder(say("empty"));
        box.setResponder(typed -> box.setInvalid(!typed.equals(session.get(s)) && !screen.change(s, typed, false)));
        box.setEditable(enabled);
        box.active = enabled;
        return screen.named(key, box);
    }

    // ---- lists

    private Node chips(Setting s, boolean enabled, int room) {
        Box all = Box.column(Size.fill(), Size.content()).gap(3);
        List<?> entries = (List<?>) session.get(s);
        var font = Minecraft.getInstance().font;

        if (entries.isEmpty())
            all.child(LayoutKit.text(say("nothing_listed"), this::muted));
        else {
            Box wrap = Box.wrap(Size.fill(), Size.content()).gap(3);
            for (int i = 0; i < entries.size(); i++) {
                int index = i;
                String entry = entries.get(i).toString();
                int most = room - 24, wide = Math.min(most, font.width(entry));
                // Of a name too long for the row the end is what tells it apart
                String shown = font.width(entry) <= most ? entry
                        : "…" + font.plainSubstrByWidth(entry, most - font.width("…"), true);
                Box chip = Box.row(Size.content(), Size.fixed(13)).gap(3).align(Box.Align.START, Box.Align.CENTER);
                chip.padding(Insets.of(1, 0, 4, 3)).surface((g, x, y, w, h) -> {
                    g.fill(x, y, x + w, y + h, 0xFF000000 | theme.get().wellBg & 0xFFFFFF);
                    g.renderOutline(x, y, w, h, 0xFF000000 | theme.get().edge & 0xFFFFFF);
                });
                chip.child(LayoutKit.text(Component.literal(shown), () -> enabled ? theme.get().text : theme.get().muted)
                        .sizing(Size.fixed(wide), Size.content()));
                if (wide < font.width(entry))
                    chip.tooltip(Component.literal(entry), 260);
                if (enabled) {
                    var remove = new LinkText(Component.literal("×"), () -> theme.get().text, () -> {
                        var next = new ArrayList<Object>(entries);
                        next.remove(index);
                        screen.change(s, next, true);
                    });
                    remove.setTooltip(net.minecraft.client.gui.components.Tooltip.create(say("remove", entry)));
                    chip.child(screen.named("remove." + s.key + "." + i, remove));
                }
                wrap.child(chip);
            }
            all.child(wrap);
        }

        if (!enabled)
            return all;

        KitButton[] add = new KitButton[1];
        var box = new KitEditBox(theme, font, 0, 0, 60, 15, say("add_to", s.label())) {
            @Override
            public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
                if (isFocused() && (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)) {
                    add[0].onPress();
                    return true;
                }
                return super.keyPressed(keyCode, scanCode, modifiers);
            }
        };
        box.setMaxLength(256);
        box.setPlaceholder(say("add_hint"));
        box.setResponder(typed -> box.setInvalid(false));
        add[0] = kit.button(say("add"), 15, () -> {
            String typed = box.getValue().strip();
            if (typed.isEmpty())
                return;
            var next = new ArrayList<Object>(entries);
            if (!next.contains(typed))
                next.add(typed);
            // A list only takes what its config says is an entry
            if (screen.change(s, next, true))
                box.setValue("");
            else
                box.setInvalid(true);
        });
        return all.child(Box.row(Size.fill(), Size.content()).gap(2)
                .child(screen.named("add." + s.key, box).sizing(Size.expand(), Size.fixed(15)))
                .child(screen.named("addButton." + s.key, add[0])));
    }

    // ---- the wire levels

    /** The thirty wire speeds as one level at a time. */
    Node tiers(Group group, int width) {
        int inner = width - 2 * PAD;
        Box row = Box.column(Size.fill(), Size.content()).gap(3);
        row.padding(Insets.of(5, 5, PAD, PAD)).surface((g, x, y, w, h) -> theme.get().drawRow(g, x, y, w, h, false, false));
        // Not a segmented strip: its parts are all as wide as the longest name, which is too wide here
        Box levels = Box.wrap(Size.fill(), Size.content()).gap(2);
        for (int i = 0; i < SettingsCatalogue.TIERS.size(); i++) {
            int index = i;
            Component name = say("tier." + SettingsCatalogue.TIERS.get(i).toLowerCase());
            levels.child(screen.named("tier." + i, kit.button(name, 15, () -> screen.tier(index)).setSelected(i == screen.tier)));
        }
        row.child(levels);

        String tier = "wires" + SettingsCatalogue.TIERS.get(screen.tier) + ".";
        for (Setting s : group.settings()) {
            if (!s.key.startsWith(tier) || !screen.visible(s))
                continue;
            Box name = Box.column(Size.expand(), Size.content());
            name.child(LayoutKit.text(Component.literal(s.label()), () -> s.usable() ? text() : muted()));
            if (!s.usable())
                name.child(LayoutKit.text(say("needs", s.missingNames()), this::amber));
            else if (session.custom(s) && enabled(s))
                name.child(link("reset." + s.key, say("reset", s.show(s.fallback())), inner - 90, () -> screen.change(s, s.fallback(), true)));
            name.tooltip(Component.literal(s.help()), 220);
            Node amount = number("tier." + s.key, s, enabled(s), Math.min(118, inner / 2));
            row.child(beside(name, amount, controlWidth, inner));
        }

        return row.child(LayoutKit.text(say("tiers.note"), this::muted).margins(Insets.top(2)));
    }

    // ---- small drawings

    static void dashes(GuiGraphics g, int x, int y, int w, int h, int color) {
        for (int i = 0; i < w; i += 6) {
            g.fill(x + i, y, x + Math.min(w, i + 3), y + 1, color);
            g.fill(x + i, y + h - 1, x + Math.min(w, i + 3), y + h, color);
        }
        for (int i = 0; i < h; i += 6) {
            g.fill(x, y + i, x + 1, y + Math.min(h, i + 3), color);
            g.fill(x + w - 1, y + i, x + w, y + Math.min(h, i + 3), color);
        }
    }

    /** The little triangle in front of a name: right when closed, down when open. */
    final class Caret extends Node {
        private final boolean open;

        Caret(boolean open) {
            super(Size.fixed(CARET), Size.fixed(9));
            this.open = open;
        }

        @Override
        protected void draw(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            for (int i = 0; i < 3; i++)
                if (open)
                    g.fill(x() + i, y() + 3 + i, x() + 5 - i, y() + 4 + i, muted());
                else
                    g.fill(x() + 1 + i, y() + 1 + i, x() + 2 + i, y() + 6 - i, muted());
        }
    }
}
