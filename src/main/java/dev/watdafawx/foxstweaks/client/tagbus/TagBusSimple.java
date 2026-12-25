package dev.watdafawx.foxstweaks.client.tagbus;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import appeng.api.client.AEKeyRendering;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.tag.TagExpression;
import dev.watdafawx.foxstweaks.tagcard.TagOptions;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.client.event.ContainerScreenEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * The simple view of ExtendedAE's tag bus screens: filter slots in place of the two text boxes. Drop an item, scroll to
 * pick what it stands for. The bus still only holds the two expressions, so the slots are read from and written to them:
 * a list of terms joined with {@code |}. Anything cleverer stays in the text boxes or the Editor.
 */
public final class TagBusSimple {
    private static final int LEFT = 7, COLUMNS = 9, CELL = 18;
    private static final int PANEL_TOP = 24, PANEL_BOTTOM = 115, INCLUDE_Y = 35, EXCLUDE_Y = 85;
    private static final int INCLUDE_SLOTS = COLUMNS * 2, EXCLUDE_SLOTS = COLUMNS;
    // Right of the "Inventory" label: the title row is full with the title and the Editor button.
    private static final int TOGGLE_X = 134, TOGGLE_Y = 115, TOGGLE_W = 36, TOGGLE_H = 11;
    /** The item each term was made from, so scrolling keeps offering that item's tags. */
    private static final Map<String, AEKey> SOURCES = new HashMap<>();
    private static boolean preferText;

    /** One place to drop onto, in screen coordinates. */
    public record Target(boolean exclude, Rect2i area) {
    }

    private record Hit(boolean exclude, int index) {
    }

    private TagBusSimple() {
    }

    static void init() {
        NeoForge.EVENT_BUS.addListener(TagBusSimple::onInit);
        NeoForge.EVENT_BUS.addListener(TagBusSimple::onDraw);
        NeoForge.EVENT_BUS.addListener(TagBusSimple::onTooltip);
        NeoForge.EVENT_BUS.addListener(TagBusSimple::onScroll);
        NeoForge.EVENT_BUS.addListener(TagBusSimple::onClick);
    }

    /** The terms of a plain "a | b | c" expression, or null when it is anything more. */
    private static List<String> terms(String text) {
        var expression = TagExpression.parse(text);

        if (expression.blank())
            return new ArrayList<>();

        if (!expression.valid() || !expression.problems().isEmpty())
            return null;

        var out = new ArrayList<String>();

        for (var token : expression.tokens()) {
            if (token.kind() == TagExpression.Kind.TAG)
                out.add(token.text());
            else if (token.kind() != TagExpression.Kind.OR)
                return null;
        }

        return out;
    }

    private static List<String> list(TagBusScreenAccess bus, boolean exclude) {
        return terms(bus.foxstweaks$filter(!exclude));
    }

    private static boolean representable(TagBusScreenAccess bus) {
        var in = list(bus, false);
        var out = list(bus, true);
        return in != null && out != null && in.size() <= INCLUDE_SLOTS && out.size() <= EXCLUDE_SLOTS;
    }

    private static boolean shown(Screen screen) {
        return screen instanceof AbstractContainerScreen<?> && screen instanceof TagBusScreenAccess bus && !preferText
                && Config.enabled(Config.TAG_BUS_EDITOR) && representable(bus);
    }

    private static void save(TagBusScreenAccess bus, boolean exclude, List<String> terms) {
        bus.foxstweaks$setFilter(!exclude, String.join(" | ", terms));
    }

    // The viewer plugins call these two: they load without AE2, so no AE2 type may show in their code.
    public static void drop(AbstractContainerScreen<?> screen, boolean exclude, ItemStack stack) {
        add(screen, exclude, AEItemKey.of(stack));
    }

    public static void drop(AbstractContainerScreen<?> screen, boolean exclude, Fluid fluid) {
        add(screen, exclude, AEFluidKey.of(fluid));
    }

    /** Adds the item to a list, as the exact item; scrolling widens it from there. */
    private static void add(AbstractContainerScreen<?> screen, boolean exclude, AEKey key) {
        if (key == null || !(screen instanceof TagBusScreenAccess bus))
            return;

        var terms = list(bus, exclude);

        if (terms == null || terms.size() >= (exclude ? EXCLUDE_SLOTS : INCLUDE_SLOTS))
            return;

        var term = TagExpression.storable(key.getId().toString());
        SOURCES.put(term, key);

        if (!terms.contains(term)) {
            terms.add(term);
            save(bus, exclude, terms);
        }
    }

    public static List<Target> targets(AbstractContainerScreen<?> screen) {
        var out = new ArrayList<Target>();

        if (!shown(screen))
            return out;

        for (boolean exclude : new boolean[] {false, true})
            for (int i = 0; i < (exclude ? EXCLUDE_SLOTS : INCLUDE_SLOTS); i++)
                out.add(new Target(exclude, new Rect2i(screen.getGuiLeft() + slotX(i), screen.getGuiTop() + slotY(exclude, i),
                        CELL, CELL)));

        return out;
    }

    private static int slotX(int index) {
        return LEFT + index % COLUMNS * CELL;
    }

    private static int slotY(boolean exclude, int index) {
        return (exclude ? EXCLUDE_Y : INCLUDE_Y) + index / COLUMNS * CELL;
    }

    private static Hit hit(AbstractContainerScreen<?> screen, double mouseX, double mouseY) {
        for (boolean exclude : new boolean[] {false, true})
            for (int i = 0; i < (exclude ? EXCLUDE_SLOTS : INCLUDE_SLOTS); i++) {
                double x = mouseX - screen.getGuiLeft() - slotX(i), y = mouseY - screen.getGuiTop() - slotY(exclude, i);

                if (x >= 0 && x < CELL && y >= 0 && y < CELL)
                    return new Hit(exclude, i);
            }

        return null;
    }

    private static boolean inPanel(AbstractContainerScreen<?> screen, double mouseX, double mouseY) {
        double x = mouseX - screen.getGuiLeft(), y = mouseY - screen.getGuiTop();
        return x >= 6 && x < 170 && y >= PANEL_TOP && y < PANEL_BOTTOM;
    }

    /** The item a slot stands for: the one it was made from, or the first thing its term covers. */
    private static AEKey source(String term) {
        var known = SOURCES.get(term);

        if (known != null)
            return known;

        var items = TagPickUi.matching(term, false);
        var key = !items.isEmpty() ? items.get(0) : TagPickUi.matching(term, true).stream().findFirst().orElse(null);

        if (key != null)
            SOURCES.put(term, key);

        return key;
    }

    /** How a term reads among its source's choices: "" for the exact item. */
    private static String chosen(String term, AEKey source) {
        return term.equals(TagExpression.storable(source.getId().toString())) ? "" : term;
    }

    private static void onInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen) || !(screen instanceof TagBusScreenAccess bus)
                || !Config.enabled(Config.TAG_BUS_EDITOR))
            return;

        var toggle = Button.builder(Component.empty(), b -> {
            preferText = !preferText;
            apply(screen);
            label(b, bus);
        }).bounds(screen.getGuiLeft() + TOGGLE_X, screen.getGuiTop() + TOGGLE_Y, TOGGLE_W, TOGGLE_H).build();
        label(toggle, bus);
        event.addListener(toggle);
        apply(screen);
    }

    private static void label(Button button, TagBusScreenAccess bus) {
        var which = !preferText && representable(bus) ? "text" : "slots";
        button.setMessage(Component.translatable("foxstweaks.tagbus.simple." + which));
        button.setTooltip(Tooltip.create(Component.translatable(!representable(bus) ? "foxstweaks.tagbus.simple.complex"
                : "foxstweaks.tagbus.simple." + which + ".tip")));
        button.active = representable(bus);
    }

    /** ExtendedAE's boxes hide under the slots, and must not keep the keyboard while they do. */
    private static void apply(AbstractContainerScreen<?> screen) {
        boolean simple = shown(screen);

        for (var child : screen.children())
            if (child instanceof AbstractWidget box && box.getClass().getSimpleName().equals("MultilineTextFieldWidget")) {
                box.visible = !simple;
                box.active = !simple;

                if (simple) {
                    box.setFocused(false);

                    if (screen.getFocused() == box)
                        screen.setFocused(null);
                }
            }
    }

    private static void onDraw(ContainerScreenEvent.Render.Foreground event) {
        var screen = event.getContainerScreen();

        if (!(screen instanceof TagBusScreenAccess bus))
            return;

        // Every frame: the editor, or the server's sync, may have changed what the boxes hold.
        apply(screen);

        if (!shown(screen))
            return;

        GuiGraphics g = event.getGuiGraphics();
        var font = Minecraft.getInstance().font;
        g.pose().pushPose();
        g.pose().translate(0, 0, 10);
        g.fill(6, PANEL_TOP, 170, PANEL_BOTTOM, 0xFFCBCCD4);
        g.drawString(font, Component.translatable("foxstweaks.tagbus.simple.include"), LEFT, PANEL_TOP + 2, 0xFF3F4050, false);
        g.drawString(font, Component.translatable("foxstweaks.tagbus.simple.exclude"), LEFT, EXCLUDE_Y - 9, 0xFF3F4050, false);

        for (boolean exclude : new boolean[] {false, true}) {
            var terms = list(bus, exclude);

            for (int i = 0; i < (exclude ? EXCLUDE_SLOTS : INCLUDE_SLOTS); i++) {
                int x = slotX(i), y = slotY(exclude, i);
                g.fill(x, y, x + CELL - 1, y + CELL - 1, 0xFFADB0C4);
                g.renderOutline(x, y, CELL, CELL, 0xFF8B8DA0);

                if (i >= terms.size())
                    continue;

                var term = terms.get(i);
                var source = source(term);

                if (source == null) {
                    g.drawString(font, "?", x + 6, y + 5, 0xFFB03030, false);
                    continue;
                }

                boolean exact = chosen(term, source).isEmpty();
                var shownKey = exact ? null : TagPickUi.cycling(term, source instanceof AEFluidKey);
                // AE2's own key renderer: a fluid shows as the fluid, with no amount on it.
                AEKeyRendering.drawInGui(Minecraft.getInstance(), g, x + 1, y + 1, shownKey == null ? source : shownKey);
                var mark = (exclude ? "!" : "") + (exact ? "" : "#");

                if (!mark.isEmpty()) {
                    g.pose().pushPose();
                    g.pose().translate(0, 0, 250);
                    g.drawString(font, mark, x + CELL - font.width(mark), y + 10, exclude ? 0xFFFF6060 : 0xFFFFFFFF);
                    g.pose().popPose();
                }
            }
        }

        // Half size: the line has to fit under the exclude row.
        g.pose().translate(LEFT, EXCLUDE_Y + CELL + 3, 0);
        g.pose().scale(0.75F, 0.75F, 1);
        g.drawString(font, Component.translatable("foxstweaks.tagbus.simple.hint"), 0, 0, 0xFF555668, false);
        g.pose().popPose();
    }

    private static void onTooltip(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen) || !shown(screen)
                || !screen.getMenu().getCarried().isEmpty())
            return;

        var hit = hit(screen, event.getMouseX(), event.getMouseY());

        if (hit == null)
            return;

        var terms = list((TagBusScreenAccess) screen, hit.exclude());
        var lines = new ArrayList<Component>();
        var source = hit.index() < terms.size() ? source(terms.get(hit.index())) : null;

        if (hit.index() >= terms.size())
            lines.add(Component.translatable("foxstweaks.tagbus.simple.drop"));
        else if (source == null)
            lines.add(Component.literal("#" + terms.get(hit.index())));
        else {
            lines.add(source.getDisplayName());
            lines.addAll(TagPickUi.choices(source, chosen(terms.get(hit.index()), source), hit.exclude()));
            lines.add(Component.translatable("foxstweaks.tagbus.simple.wheel").withStyle(ChatFormatting.DARK_GRAY));
        }

        event.getGuiGraphics().renderComponentTooltip(Minecraft.getInstance().font, lines, event.getMouseX(), event.getMouseY());
    }

    private static void onScroll(ScreenEvent.MouseScrolled.Pre event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen) || !shown(screen) || event.getScrollDeltaY() == 0)
            return;

        if (!inPanel(screen, event.getMouseX(), event.getMouseY()))
            return;

        event.setCanceled(true);
        var hit = hit(screen, event.getMouseX(), event.getMouseY());

        if (hit == null)
            return;

        var bus = (TagBusScreenAccess) screen;
        var terms = list(bus, hit.exclude());
        var source = hit.index() < terms.size() ? source(terms.get(hit.index())) : null;

        if (source == null)
            return;

        var options = TagOptions.options(source);
        int step = event.getScrollDeltaY() < 0 ? 1 : -1;
        int at = Math.max(0, options.indexOf(chosen(terms.get(hit.index()), source)));

        // Skip choices another slot already has: two the same would collapse into one.
        for (int tries = 0; tries < options.size(); tries++) {
            at = Math.floorMod(at + step, options.size());
            var option = options.get(at);
            var term = TagExpression.storable(option.isEmpty() ? source.getId().toString() : option);

            if (!terms.contains(term)) {
                SOURCES.put(term, source);
                terms.set(hit.index(), term);
                save(bus, hit.exclude(), terms);
                return;
            }
        }
    }

    private static void onClick(ScreenEvent.MouseButtonPressed.Pre event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen) || !shown(screen))
            return;

        if (!inPanel(screen, event.getMouseX(), event.getMouseY()))
            return;

        // Nothing under the panel (hidden boxes, the screen's own clear-on-right-click) may see this.
        event.setCanceled(true);
        var hit = hit(screen, event.getMouseX(), event.getMouseY());

        if (hit == null)
            return;

        var bus = (TagBusScreenAccess) screen;
        var carried = screen.getMenu().getCarried();

        if (!carried.isEmpty()) {
            add(screen, hit.exclude(), AEItemKey.of(carried));
            return;
        }

        var terms = list(bus, hit.exclude());

        if (hit.index() >= terms.size())
            return;

        var term = terms.get(hit.index());

        if (event.getButton() == 1) {
            var other = list(bus, !hit.exclude());

            if (other.size() >= (hit.exclude() ? INCLUDE_SLOTS : EXCLUDE_SLOTS))
                return;

            if (!other.contains(term)) {
                other.add(term);
                save(bus, !hit.exclude(), other);
            }
        }

        terms.remove(hit.index());
        save(bus, hit.exclude(), terms);
    }
}
