package dev.watdafawx.foxstweaks.client.dev;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import dev.watdafawx.foxstweaks.TextMatch;
import dev.watdafawx.foxstweaks.client.search.SearchAssist;
import dev.watdafawx.foxstweaks.client.search.SearchWords;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.PlainEditBox;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Dev-only check for the search box assist ({@code EditBoxSearchAssistMixin}). Run by
 * {@code build.bat runSearchAssistCheck} (game dir {@code run-search/}, no extra mods). Needs no world: it builds
 * real {@code EditBox}es on the title screen, types into them and reads what the mixin did. Writes
 * {@code run-search/foxstweaks-search-check.txt} and quits. Never installed in a shipped jar.
 */
public final class SearchAssistCheck {
    private static final List<String> REPORT = new ArrayList<>();
    private static int failures;
    private static boolean done;
    private static int ticks;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(SearchAssistCheck::onTick);
    }

    private static void onTick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();
        if (done || mc.getOverlay() != null || !(mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)
                || ++ticks < 40) {
            return;
        }
        done = true;
        try {
            run(mc);
        } catch (Throwable t) {
            failed(t);
        }
        mc.setScreen(new Boxes());
    }

    private static void failed(Throwable t) {
        failures++;
        REPORT.add("FAIL exception: " + t);
        t.printStackTrace();
    }

    private static void finish(Minecraft mc) {
        REPORT.add(failures == 0 ? "ALL PASS" : failures + " FAILED");
        try {
            Files.write(Path.of(mc.gameDirectory.getPath(), "foxstweaks-search-check.txt"), REPORT);
        } catch (Exception ignored) {
        }
        mc.stop();
    }

    private static void run(Minecraft mc) throws Exception {
        List<String> heard = new ArrayList<>();
        EditBox search = box(mc, "Search items", heard);

        search.setValue("ingto");
        check("misspelling reaches listener corrected", "ingot".equals(last(heard)), "listener got " + last(heard));
        check("box keeps what was typed", "ingto".equals(search.getValue()), search.getValue());
        check("did-you-mean set", "ingot".equals(field(search, "foxstweaks$didYouMean")), "" + field(search, "foxstweaks$didYouMean"));

        search.setValue("iron ing");
        check("completion suggested", "ot".equals(field(search, "suggestion")), "suggestion " + field(search, "suggestion"));
        check("real word needs no correction", field(search, "foxstweaks$didYouMean") == null, "" + field(search, "foxstweaks$didYouMean"));
        check("prefix not corrected for listener", "iron ing".equals(last(heard)), "listener got " + last(heard));
        search.setFocused(true);
        boolean tab = search.keyPressed(258, 0, 0);
        check("Tab takes completion", tab && "iron ingot".equals(search.getValue()), "handled=" + tab + " value=" + search.getValue());

        search.setValue("diamnod pickaxe");
        check("transposed word fixed", "diamond pickaxe".equals(field(search, "foxstweaks$didYouMean")), "" + field(search, "foxstweaks$didYouMean"));
        tab = search.keyPressed(258, 0, 0);
        check("Tab takes correction", tab && "diamond pickaxe".equals(search.getValue()), "handled=" + tab + " value=" + search.getValue());

        search.setValue("@create ingto");
        check("search syntax untouched", "@create ingto".equals(last(heard)), "listener got " + last(heard));
        search.setValue("dia");
        check("word being typed untouched", "dia".equals(last(heard)), "listener got " + last(heard));

        search.setValue("iron @foxst");
        check("@mod completes to the mod id", "weaks".equals(field(search, "suggestion")), "suggestion " + field(search, "suggestion"));
        tab = search.keyPressed(258, 0, 0);
        check("Tab takes @mod completion", tab && "iron @foxstweaks".equals(search.getValue()), "value=" + search.getValue());
        search.setValue("@foxstweks");
        check("misspelled @mod corrected", "@foxstweaks".equals(last(heard)), "listener got " + last(heard));
        search.setValue("@foxstweaks");
        check("known @mod left alone", "@foxstweaks".equals(last(heard)) && field(search, "foxstweaks$didYouMean") == null, "listener got " + last(heard));
        search.setValue("$dia");
        check("$ completes a tooltip word", field(search, "suggestion") != null && "$dia".equals(last(heard)), "suggestion " + field(search, "suggestion") + " listener " + last(heard));
        search.setValue("#ingo");
        check("# search not corrected", "#ingo".equals(last(heard)) && field(search, "foxstweaks$didYouMean") == null, "listener got " + last(heard));
        search.setValue("");
        check("empty clears hints", field(search, "foxstweaks$didYouMean") == null && field(search, "suggestion") == null, "");

        heard.clear();
        EditBox name = box(mc, "World name", heard);
        name.setValue("ingto");
        check("non-search box untouched", "ingto".equals(last(heard)) && field(name, "foxstweaks$didYouMean") == null && field(name, "suggestion") == null,
                "listener got " + last(heard));

        heard.clear();
        EditBox entry = SearchAssist.entryBox(box(mc, "Filter", heard));
        entry.setValue("netherbrick");
        check("an entry box is never corrected", "netherbrick".equals(last(heard)) && field(entry, "foxstweaks$didYouMean") == null, "listener got " + last(heard));

        check("words in any order", TextMatch.matches(TextMatch.words("sword iron"), "Iron Sword"), "");
        check("underscore is a space", TextMatch.matches(TextMatch.words("oak_stairs"), "Oak Stairs"), "");
        check("namespace and path part", TextMatch.matches(TextMatch.words("c:iron"), "c:ingots/iron"), "");
        check("every word needed", !TextMatch.matches(TextMatch.words("iron axe"), "Iron Sword"), "");
        var names = new ArrayList<>(List.of("Dark Oak Stairs", "Oak Stairs Frame", "Oak Stairs"));
        TextMatch.sort(names, TextMatch.words("oak stairs"), n -> n);
        check("closest name first", names.equals(List.of("Oak Stairs", "Oak Stairs Frame", "Dark Oak Stairs")), names.toString());

        heard.clear();
        EditBox filter = box(mc, "Filter", heard);
        filter.setValue("ingto");
        check("'filter' label counts as search", "ingot".equals(last(heard)), "listener got " + last(heard));
        List<String> jobs = List.of("Stonemason", "Tool Smith", "minecraft:weapon_smith", "Wandering Trader");
        heard.clear();
        EditBox own = SearchWords.of(box(mc, "Search jobs", heard), () -> jobs);
        own.setValue("sto");
        check("own list completes from itself", "nemason".equals(field(own, "suggestion")), "suggestion " + field(own, "suggestion"));
        own.setValue("tool sm");
        check("own list completes a whole name", "ith".equals(field(own, "suggestion")), "suggestion " + field(own, "suggestion"));
        own.setValue("weap");
        check("own list completes a word of an id", "on".equals(field(own, "suggestion")), "suggestion " + field(own, "suggestion"));
        own.setValue("diam");
        check("own list suggests nothing it does not hold", field(own, "suggestion") == null, "suggestion " + field(own, "suggestion"));
        own.setValue("diamnod");
        check("own list corrects to nothing it does not hold", "diamnod".equals(last(heard)) && field(own, "foxstweaks$didYouMean") == null, "listener got " + last(heard));
        own.setValue("tradre");
        check("own list corrects from itself", "trader".equals(last(heard)), "listener got " + last(heard));

        heard.clear();
        EditBox paged = SearchWords.paged(box(mc, "Search pages", heard), "check", () -> jobs);
        paged.setValue("tradre");
        check("paged list only offers the correction", "tradre".equals(last(heard)) && "trader".equals(field(paged, "foxstweaks$didYouMean")),
                "listener got " + last(heard) + ", offered " + field(paged, "foxstweaks$didYouMean"));
        paged.setValue("diamond");
        check("paged list leaves a real word alone", field(paged, "foxstweaks$didYouMean") == null, "" + field(paged, "foxstweaks$didYouMean"));

    }

    /** One search box of each kind on a real screen, driven by real input: which of them show the "Did you mean" line, and how often. */
    private static final class Boxes extends Screen {
        private final List<EditBox> boxes = new ArrayList<>();
        private int ticks;

        Boxes() {
            super(Component.literal("Search assist boxes"));
        }

        @Override
        protected void init() {
            boxes.clear();
            var theme = GuiKitTheme.load(GuiKitTheme.Mode.DARK);
            boxes.add(new EditBox(font, 40, 40, 200, 16, Component.literal("Search vanilla")));
            boxes.add(new PlainEditBox(font, 40, 80, 200, 16, Component.literal("Search plain")));
            boxes.add(new PlainEditBox(font, 40, 120, 200, 16, Component.literal("Search shadowless")).setShadowless(true));
            boxes.add(new KitEditBox(() -> theme, font, 40, 160, 200, 16, Component.literal("Search kit")));
            boxes.forEach(this::addRenderableWidget);
        }

        @Override
        public void tick() {
            // Per box: click and type, a screenshot a little later, then Tab.
            int at = ticks / 10;
            int phase = ticks++ % 10;
            try {
                if (at < boxes.size())
                    step(boxes.get(at), phase);
                else
                    finish(minecraft);
            } catch (Throwable t) {
                failed(t);
                finish(minecraft);
            }
        }

        private void step(EditBox box, int phase) {
            String name = box.getMessage().getString();
            if (phase == 0) {
                RealInput.click(box);
                RealInput.type("diamnod");
                check(name + ": typed", "diamnod".equals(box.getValue()), box.getValue());
                check(name + ": line drawn once", lines(box) == 1, "drawn " + lines(box) + " times");
            } else if (phase == 5) {
                Screenshot.grab(minecraft.gameDirectory, "did-you-mean-" + name.substring(7) + ".png", minecraft.getMainRenderTarget(), m -> {
                });
            } else if (phase == 7) {
                RealInput.key(258);
                check(name + ": Tab takes the correction", "diamond".equals(box.getValue()), box.getValue());
                check(name + ": line gone after Tab", lines(box) == 0, "drawn " + lines(box) + " times");
            }
        }

        private int lines(EditBox box) {
            int[] n = {0};
            var g = new GuiGraphics(minecraft, minecraft.renderBuffers().bufferSource()) {
                @Override
                public int drawString(Font font, Component text, int x, int y, int color) {
                    if (text.getContents() instanceof TranslatableContents t && t.getKey().startsWith("foxstweaks.search_assist.did_you_mean"))
                        n[0]++;
                    return 0;
                }
            };
            box.render(g, 0, 0, 0);
            return n[0];
        }
    }

    private static EditBox box(Minecraft mc, String label, List<String> heard) {
        EditBox b = new EditBox(mc.font, 0, 0, 200, 16, Component.literal(label));
        b.setResponder(heard::add);
        return b;
    }

    private static String last(List<String> l) {
        return l.isEmpty() ? null : l.get(l.size() - 1);
    }

    private static Object field(EditBox box, String name) throws Exception {
        Field f = EditBox.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(box);
    }

    private static void check(String name, boolean ok, String detail) {
        if (!ok) {
            failures++;
        }
        REPORT.add((ok ? "PASS " : "FAIL ") + name + (ok ? "" : " - " + detail));
    }

    private SearchAssistCheck() {
    }
}
