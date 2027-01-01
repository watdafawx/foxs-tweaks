package dev.watdafawx.foxstweaks.client.search;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.Config;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import java.util.Collections;
import java.util.WeakHashMap;

/**
 * Decides which text boxes are search boxes, for {@code EditBoxSearchAssistMixin}. No mod is named anywhere:
 * a box is a search box when its label, hint or class says so, which covers EMI, JEI, AE2, Refined Storage,
 * the creative inventory and most others. Names that fail can be added in {@code searchAssistExtraBoxes}.
 */
public final class SearchAssist {
    private static final Logger LOG = LogUtils.getLogger();
    /** Box classes whose responder threw when handed a length-changed autocorrected query. */
    private static final Set<Class<?>> AUTOCORRECT_BLOCKED = ConcurrentHashMap.newKeySet();

    /** Our own boxes that take a value to save, though their text keys say "filter". */
    private static final Set<EditBox> ENTRY_BOXES = Collections.newSetFromMap(new WeakHashMap<>());

    private SearchAssist() {
    }

    /** Never complete, correct or clear this box. */
    public static <T extends EditBox> T entryBox(T box) {
        ENTRY_BOXES.add(box);
        return box;
    }

    public static boolean enabled() {
        return Config.enabled(Config.SEARCH_ASSIST);
    }

    public static boolean canAutocorrect(EditBox box) {
        return !AUTOCORRECT_BLOCKED.contains(box.getClass());
    }

    public static void blockAutocorrect(EditBox box, Throwable cause) {
        if (AUTOCORRECT_BLOCKED.add(box.getClass())) {
            LOG.warn("Search Assist disabled silent autocorrect for {} after listener rejected rewritten query: {}",
                    box.getClass().getName(), cause.toString());
        }
    }

    public static boolean isSearchBox(EditBox box, Component hint) {
        if (!enabled() || !box.isActive() || ENTRY_BOXES.contains(box)) {
            return false;
        }
        String boxClass = boxChain(box.getClass());
        // Searchables' AutoCompletingEditBox (Controlling, etc.) has its own autocomplete and indexes
        // the responder string with the EditBox's raw cursor range.
        if (boxClass.contains("com.blamejared.searchables.")) {
            return false;
        }
        Screen screen = Minecraft.getInstance().screen;
        String screenClass = screen == null ? "" : classChain(screen.getClass());
        if (matchesAny(Config.SEARCH_ASSIST_SKIP_BOXES.get(), boxClass, screenClass)) {
            return false;
        }
        if (matchesAny(Config.SEARCH_ASSIST_EXTRA_BOXES.get(), boxClass, screenClass)) {
            return true;
        }
        return looksLikeSearch(label(box.getMessage())) || looksLikeSearch(label(hint)) || looksLikeSearch(boxClass);
    }

    /**
     * Right click empties a search box (as in JEI). Only a plain vanilla EditBox qualifies: any subclass is a mod's
     * own box that may use right click itself (JEI, EMI, Searchables, terminals), so we leave those alone. The
     * search-assist skip list still applies. Never throws.
     */
    public static boolean clearsOnRightClick(EditBox box, Component hint) {
        try {
            if (box.getClass() != EditBox.class || ENTRY_BOXES.contains(box)) {
                return false;
            }
            Screen screen = Minecraft.getInstance().screen;
            String screenClass = screen == null ? "" : classChain(screen.getClass());
            if (matchesAny(Config.SEARCH_ASSIST_SKIP_BOXES.get(), boxChain(box.getClass()), screenClass)) {
                return false;
            }
            return looksLikeSearch(label(box.getMessage())) || looksLikeSearch(label(hint));
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The "Did you mean" line of a focused box; nothing without a correction. */
    public static void drawDidYouMean(GuiGraphics g, EditBox box, @Nullable String correction) {
        if (correction == null || !box.isFocused()) {
            return;
        }
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        var font = Minecraft.getInstance().font;
        // In the free end of the box itself where it fits, so it hides nothing; under it otherwise.
        var line = Component.translatable("foxstweaks.search_assist.did_you_mean.short", correction);
        int x = box.getX() + box.getWidth() - font.width(line) - 4, y = box.getY() + (box.getHeight() - font.lineHeight) / 2 + (box.isBordered() ? 1 : 0);
        if (x < box.getX() + font.width(box.getValue()) + 14 || box.getHeight() < font.lineHeight) {
            line = Component.translatable("foxstweaks.search_assist.did_you_mean", correction);
            x = box.getX();
            y = box.getY() + box.getHeight() + 3;
        }
        // Backing plate: the box may be light, and so may whatever is below it.
        g.fill(x - 2, y - 2, x + font.width(line) + 2, y + font.lineHeight + 1, 0xE0101018);
        g.drawString(font, line, x, y, 0xFFE0C060);
        g.pose().popPose();
    }

    /** The EditBox's class and parents up to EditBox, so subclasses of skipped boxes match too. */
    private static String boxChain(Class<?> c) {
        StringBuilder sb = new StringBuilder();
        for (; c != null && c != EditBox.class && c != Object.class; c = c.getSuperclass()) {
            sb.append(c.getName().toLowerCase(Locale.ROOT)).append(' ');
        }
        if (sb.isEmpty()) {
            sb.append(EditBox.class.getName().toLowerCase(Locale.ROOT));
        }
        return sb.toString();
    }

    /** The screen's class and every parent up to Screen, so a terminal subclass still matches its base's name. */
    private static String classChain(Class<?> c) {
        StringBuilder sb = new StringBuilder();
        for (; c != null && c != Screen.class && c != Object.class; c = c.getSuperclass()) {
            sb.append(c.getName().toLowerCase(Locale.ROOT)).append(' ');
        }
        return sb.toString();
    }
    private static boolean matchesAny(List<? extends String> needles, String boxClass, String screenClass) {
        for (String needle : needles) {
            String n = needle.toLowerCase(Locale.ROOT);
            if (!n.isEmpty() && (boxClass.contains(n) || screenClass.contains(n))) {
                return true;
            }
        }
        return false;
    }

    /** Visible text plus the translation key, since a key like {@code gui.foo.search} names the purpose too. */
    private static String label(Component c) {
        if (c == null) {
            return "";
        }
        String key = c.getContents() instanceof TranslatableContents t ? t.getKey() : "";
        return (c.getString() + " " + key).toLowerCase(Locale.ROOT);
    }

    private static boolean looksLikeSearch(String s) {
        return s.contains("search") || s.contains("filter") || s.contains("find");
    }
}
