package dev.watdafawx.foxstweaks.client.dev;

import io.github.watdafawx.foxui.KitScale;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.lwjgl.glfw.GLFW;

import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.client.HologramEditorScale;
import dev.watdafawx.foxstweaks.client.tagbus.TagBusEditorPrefs;
import dev.watdafawx.foxstweaks.client.tagbus.TagBusEditorScreen;
import dev.watdafawx.foxstweaks.client.tagbus.TagBusScreenAccess;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * Dev-only end-to-end check of the tag bus editor; {@code build.bat runTagBusCheck} (game dir {@code run-ae/}, with
 * ExtendedAE, AE2, GuideME, Glodium, ae2wtlib and JEI in {@code run-ae/mods}). Builds a flat creative world, puts a
 * Tag Storage Bus and a Tag Export Bus on two chests, and drives everything with real input: GLFW key and char events
 * through {@link KeyboardHandler}, mouse presses through {@link MouseHandler}. Reads the result back from the bus
 * screens' own boxes and from the server-side parts. Report {@code run-ae/foxstweaks-tagbus-check.txt}, screenshots in
 * {@code run-ae/screenshots/}. ExtendedAE / AE2 are reached by reflection only.
 */
public final class TagBusCheck {
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final List<String> REPORT = new ArrayList<>();
    private static final Queue<Step> STEPS = new ArrayDeque<>();
    private static final int MAX_TICKS = 20 * 60 * 6;

    static final String W1 = "c:ingots & !minecraft:gold_ingot | minecraft:logs";
    static final String B1 = "minecraft:birch_log";
    static final String E1 = "c:gems | minecraft:water | minecraft:diamond";

    private static boolean worldRequested;
    private static boolean planned;
    private static boolean finished;
    private static int loadedTicks;
    private static int totalTicks;
    private static int wait;
    private static int stepTicks;
    private static int failures;
    private static BlockPos chestA, chestB;
    private static Step current;
    private static String lastShot;

    /** A step: runs every tick until it returns true (or fails after {@code timeout} ticks), then waits {@code delay}. */
    private record Step(String name, int delay, int timeout, BooleanSupplier run) {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener(TagBusCheck::onTick);
    }

    private static void step(String name, int delay, Runnable r) {
        STEPS.add(new Step(name, delay, 1, () -> {
            r.run();
            return true;
        }));
    }

    private static void until(String name, int timeout, BooleanSupplier cond) {
        STEPS.add(new Step(name, 2, timeout, cond));
    }

    private static void onTick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();

        if (finished)
            return;

        mc.options.pauseOnLostFocus = false;

        if (!worldRequested && mc.getOverlay() == null && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            worldRequested = true;
            mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0);
            createWorld(mc);
        }

        if (++totalTicks > MAX_TICKS) {
            REPORT.add("FAIL timed out overall in step " + (current == null ? "-" : current.name));
            failures++;
            finish(mc);
            return;
        }

        if (mc.player == null || mc.level == null || ++loadedTicks < 60)
            return;

        if (!planned) {
            planned = true;
            mc.getWindow().setWindowed(1920, 1080);
            plan(mc);
        }

        if (wait-- > 0)
            return;

        if (current == null) {
            current = STEPS.poll();
            stepTicks = 0;

            if (current == null) {
                finish(mc);
                return;
            }
        }

        boolean done;

        try {
            done = current.run.getAsBoolean();
        } catch (Throwable t) {
            failures++;
            REPORT.add("FAIL step '" + current.name + "' threw " + t);
            LOG.error("tag bus check step {} failed", current.name, t);
            done = true;
        }

        if (!done && ++stepTicks >= current.timeout) {
            failures++;
            REPORT.add("FAIL step '" + current.name + "' did not complete in " + current.timeout + " ticks (screen "
                    + (mc.screen == null ? "none" : mc.screen.getClass().getSimpleName()) + ")");
            done = true;
        }

        if (done) {
            wait = current.delay;
            current = null;
        }
    }

    // ---- the plan ----

    private static void plan(Minecraft mc) {
        BlockPos base = mc.player.blockPosition();
        chestA = base.offset(2, 0, 0);
        chestB = base.offset(2, 0, 3);

        step("setup", 20, () -> {
            cmd(mc, "setblock " + chestA.getX() + " " + chestA.getY() + " " + chestA.getZ() + " minecraft:stone");
            cmd(mc, "setblock " + chestB.getX() + " " + chestB.getY() + " " + chestB.getZ() + " minecraft:stone");
            cmd(mc, "give @s extendedae:tag_storage_bus");
            cmd(mc, "give @s extendedae:tag_export_bus");
            cmd(mc, "give @s minecraft:iron_ingot 3");
            cmd(mc, "give @s minecraft:oak_log 5");
            cmd(mc, "give @s minecraft:water_bucket");
            cmd(mc, "give @s minecraft:emerald 2");
        });
        step("place storage bus", 10, () -> placeOn(mc, 0, chestA));
        step("place export bus", 20, () -> placeOn(mc, 1, chestB));
        step("parts placed", 0, () -> {
            check("storage bus part exists server-side", serverFilter(chestA.above(), true) != null, "no part at " + chestA.above());
            check("export bus part exists server-side", serverFilter(chestB.above(), true) != null, "no part at " + chestB.above());
        });

        // ---- storage bus: whitelist via typing + autocomplete + drop/picker, blacklist via typing ----
        step("open storage bus", 0, () -> openBus(mc, chestA.above()));
        until("storage bus screen", 100, () -> mc.screen instanceof TagBusScreenAccess);
        step("button on storage bus", 5, () -> {
            checkBusButton(mc, "storage");
            shot(mc, "01-storage-bus-screen");
        });
        step("click editor button", 0, () -> clickBusButton(mc));
        until("editor open", 40, () -> ed(mc) != null);
        until("tags read", 400, () -> ed(mc).devUniverseReady());
        step("editor opened", 5, () -> {
            var s = ed(mc);
            check("editor opened on top of the bus screen", s.parent() instanceof TagBusScreenAccess, String.valueOf(s.parent()));
            check("container still open while editing", mc.player.containerMenu != mc.player.inventoryMenu, "containerMenu is the inventory");
            check("editor starts with the bus value (empty)", s.devText().isEmpty(), s.devText());
            shot(mc, "02-editor-empty");
        });
        step("type c:ingo", 5, () -> type(mc, "c:ingo"));
        step("autocomplete shows", 5, () -> {
            var s = ed(mc);
            check("autocomplete popup open after typing", s.devSuggestionsOpen(), "closed");
            check("autocomplete offers c:ingots", s.devSuggestions().contains("c:ingots"), s.devSuggestions().toString());
            shot(mc, "03-autocomplete");
        });
        step("accept c:ingots", 5, () -> choose(mc, "c:ingots"));
        step("after accept", 2, () -> {
            var s = ed(mc);
            check("Tab accepted the suggestion", s.devText().equals("c:ingots"), s.devText());
            type(mc, " ");
        });
        step("operators offered", 5, () -> {
            var s = ed(mc);
            check("operators offered after a finished term", s.devSuggestions().contains("& "), s.devSuggestions().toString());
            key(mc, GLFW.GLFW_KEY_ENTER, 0);
        });
        step("type negated term", 5, () -> {
            var s = ed(mc);
            check("Enter inserted the operator", s.devText().equals("c:ingots & "), s.devText());
            type(mc, "!minecraft:gold_in");
        });
        step("accept gold ingot", 5, () -> choose(mc, "minecraft:gold_ingot"));
        until("preview ready", 200, () -> ed(mc).devPreview()[0] == 1);
        step("chips and preview", 5, () -> {
            var s = ed(mc);
            check("typed expression", s.devText().equals("c:ingots & !minecraft:gold_ingot"), s.devText());
            check("chips show both terms, the second negated", s.devChips().equals(List.of("c:ingots", "!minecraft:gold_ingot")), s.devChips().toString());
            int[] p = s.devPreview();
            check("preview counts items (ingots without gold)", p[1] > 0 && p[2] == 0, "items=" + p[1] + " fluids=" + p[2]);
            check("preview shows icons", p[3] > 0, "icons=" + p[3]);
            check("no problems on a valid expression", s.devProblems().isEmpty(), s.devProblems().toString());
            REPORT.add("INFO preview: " + p[1] + " items, " + p[2] + " fluids");
            shot(mc, "04-chips-preview");
            key(mc, GLFW.GLFW_KEY_Z, GLFW.GLFW_MOD_CONTROL);
        });
        step("undo", 2, () -> {
            var s = ed(mc);
            check("Ctrl+Z undid the accepted suggestion", s.devText().equals("c:ingots & !minecraft:gold_in"), s.devText());
            key(mc, GLFW.GLFW_KEY_Y, GLFW.GLFW_MOD_CONTROL);
        });
        step("redo", 2, () -> {
            var s = ed(mc);
            check("Ctrl+Y redid it", s.devText().equals("c:ingots & !minecraft:gold_ingot"), s.devText());
            type(mc, " &");
        });
        step("error shown", 5, () -> {
            var s = ed(mc);
            check("a dangling operator is an error", s.devProblems().stream().anyMatch(x -> x.startsWith("ERROR missingTerm")), s.devProblems().toString());
            shot(mc, "05-error-underline");
            key(mc, GLFW.GLFW_KEY_BACKSPACE, 0);
            key(mc, GLFW.GLFW_KEY_BACKSPACE, 0);
            type(mc, "#");
        });
        step("error fixed", 2, () -> {
            var s = ed(mc);
            check("Backspace removed it, '#' was refused", s.devText().equals("c:ingots & !minecraft:gold_ingot"), s.devText());
            check("valid again", s.devProblems().isEmpty(), s.devProblems().toString());
            // The drop path every source shares (JEI ghost target, EMI drop handler, inventory and preview clicks).
            s.acceptDrop(new ItemStack(Items.OAK_LOG), null);
        });
        step("picker", 5, () -> {
            var s = ed(mc);
            check("drop opens the tag picker", s.devPickerOpen(), "closed");
            List<String> o = s.devPickerOptions();
            check("picker lists the exact item first", !o.isEmpty() && o.get(0).equals("minecraft:oak_log"), o.toString());
            check("picker lists minecraft:logs", o.contains("minecraft:logs"), o.toString());
            REPORT.add("INFO picker options for oak log: " + o);
            // The footer must not show a status left over from an earlier action (it once read "'#' cannot be
            // stored in a bus filter" from the typing step above).
            check("picker footer shows no stale status", s.devFlash() == null, String.valueOf(s.devFlash()));
            // ExtendedAE's matcher (TagExpParserV2.evaluate) feeds a block item's BLOCK tags to the expression as
            // well, so block tags are real matches for an oak log. Prove each option with the bus's own matcher.
            List<String> kinds = s.devPickerKinds();
            check("picker offers block tags for a block item (the bus matches them)", kinds.contains("blockTag"), kinds.toString());
            List<String> notMatched = new ArrayList<>();
            int matched = 0;

            for (String id : o) {
                Boolean m = busListsItem(id, Items.OAK_LOG);

                if (m == null) {
                    matched = -1;
                    break;
                }

                if (m)
                    matched++;
                else
                    notMatched.add(id);
            }

            if (matched >= 0)
                check("every picker option really matches an oak log in ExtendedAE's TagPriorityList", notMatched.isEmpty(), "not matched: " + notMatched);
            else
                check("ExtendedAE's TagPriorityList reachable for the matcher proof", false, "see INFO line");

            for (int i = 0; i < o.size(); i++)
                if (kinds.get(i).equals("blockTag")) {
                    Boolean m = busListsItem(o.get(i), Items.OAK_LOG);
                    info("block tag " + o.get(i) + " -> real bus matcher lists oak log: " + m);
                    break;
                }

            shot(mc, "06-picker");
            int[] row = s.devPickerRow("minecraft:logs");
            click(mc, row[0], row[1]);
        });
        step("picker add", 5, () -> {
            int[] add = ed(mc).devPickerAddButton();
            click(mc, add[0], add[1]);
        });
        step("picker added", 5, () -> {
            var s = ed(mc);
            check("picker closed after Add", !s.devPickerOpen(), "still open");
            check("picked tag appended with OR", s.devText().equals(W1), s.devText());
            check("chips after the drop", s.devChips().equals(List.of("c:ingots", "!minecraft:gold_ingot", "minecraft:logs")), s.devChips().toString());
            closePopup(mc);
            key(mc, GLFW.GLFW_KEY_TAB, GLFW.GLFW_MOD_CONTROL);
        });
        step("blacklist tab", 2, () -> {
            var s = ed(mc);
            check("Ctrl+Tab switched to the blacklist", s.devList() == 1, "list " + s.devList());
            type(mc, "minecraft:birch_log");
        });
        step("blacklist typed", 5, () -> {
            var s = ed(mc);
            closePopup(mc);
            check("blacklist text", s.devText().equals(B1), s.devText());
            check("whitelist kept while on the other tab", s.devDoc(0).equals(W1), s.devDoc(0));
            check("not saved yet", !s.saved(), "saved");
            shot(mc, "07-blacklist");
        });
        for (int scale : new int[] {2, 3, 4})
            scaleShot(mc, scale);
        step("scale back to auto", 5, () -> {
            TagBusEditorPrefs.setGuiScale(HologramEditorScale.AUTO);
            KitScale.apply();
            ed(mc).devSetList(0);
        });
        step("click Done", 5, () -> clickButton(mc, "Done"));
        step("(a) bus boxes", 5, () -> {
            check("Done returned to the bus screen", mc.screen instanceof TagBusScreenAccess, String.valueOf(mc.screen));

            if (mc.screen instanceof TagBusScreenAccess bus) {
                check("(a) whitelist box holds the edit", W1.equals(bus.foxstweaks$filter(true)), bus.foxstweaks$filter(true));
                check("(e) blacklist box holds the edit", B1.equals(bus.foxstweaks$filter(false)), bus.foxstweaks$filter(false));
            }

            check("container still open after Done", mc.player.containerMenu != mc.player.inventoryMenu, "closed");
            shot(mc, "11-bus-after-done");
            key(mc, GLFW.GLFW_KEY_ESCAPE, 0);
        });
        until("bus closed", 40, () -> mc.screen == null);
        step("(b) server part", 10, () -> {
            check("(b) server part whitelist", W1.equals(serverFilter(chestA.above(), true)), serverFilter(chestA.above(), true));
            check("(e) server part blacklist", B1.equals(serverFilter(chestA.above(), false)), serverFilter(chestA.above(), false));
        });
        step("reopen storage bus", 0, () -> openBus(mc, chestA.above()));
        until("storage bus screen again", 100, () -> mc.screen instanceof TagBusScreenAccess);
        step("(c) reopened boxes", 5, () -> {
            var bus = (TagBusScreenAccess) mc.screen;
            check("(c) reopened bus shows the whitelist", W1.equals(bus.foxstweaks$filter(true)), bus.foxstweaks$filter(true));
            check("(c) reopened bus shows the blacklist", B1.equals(bus.foxstweaks$filter(false)), bus.foxstweaks$filter(false));
            shot(mc, "12-storage-bus-reopened");
            clickBusButton(mc);
        });
        until("editor open again", 40, () -> ed(mc) != null);
        step("(c) editor shows the bus value", 5, () -> {
            var s = ed(mc);
            check("(c) editor reopens with the saved whitelist", s.devDoc(0).equals(W1), s.devDoc(0));
            check("(c) editor reopens with the saved blacklist", s.devDoc(1).equals(B1), s.devDoc(1));
            check("(c) reopened editor reads as saved", s.saved(), "unsaved");
            shot(mc, "13-editor-reopened");
            key(mc, GLFW.GLFW_KEY_ESCAPE, 0);
        });
        step("Esc back to bus", 5, () -> {
            check("Esc returns to the bus screen", mc.screen instanceof TagBusScreenAccess, String.valueOf(mc.screen));
            key(mc, GLFW.GLFW_KEY_ESCAPE, 0);
        });
        until("bus closed again", 40, () -> mc.screen == null);

        // ---- export bus ----
        step("open export bus", 0, () -> openBus(mc, chestB.above()));
        until("export bus screen", 100, () -> mc.screen instanceof TagBusScreenAccess);
        step("button on export bus", 5, () -> {
            var bus = (TagBusScreenAccess) mc.screen;
            check("(d) export screen detected as export", bus.foxstweaks$exportBus(), mc.screen.getClass().getName());
            checkBusButton(mc, "export");
            shot(mc, "14-export-bus-screen");
            clickBusButton(mc);
        });
        until("export editor", 40, () -> ed(mc) != null && ed(mc).devUniverseReady());
        step("export type", 5, () -> type(mc, "c:gems"));
        step("export fluid drop", 5, () -> {
            closePopup(mc);
            ed(mc).acceptDrop(ItemStack.EMPTY, new FluidStack(Fluids.WATER, 1000));
        });
        step("pick water", 5, () -> {
            var s = ed(mc);
            check("fluid drop opens the picker", s.devPickerOpen(), "closed");
            check("fluid picker offers the fluid id", s.devPickerOptions().contains("minecraft:water"), s.devPickerOptions().toString());
            int[] row = s.devPickerRow("minecraft:water");
            click(mc, row[0], row[1]);
            int[] add = s.devPickerAddButton();
            click(mc, add[0], add[1]);
        });
        step("exact item drop", 5, () -> ed(mc).acceptDrop(new ItemStack(Items.DIAMOND), null));
        step("pick exact diamond", 5, () -> {
            var s = ed(mc);
            int[] row = s.devPickerRow("minecraft:diamond");
            click(mc, row[0], row[1]);
            int[] add = s.devPickerAddButton();
            click(mc, add[0], add[1]);
        });
        step("export text", 5, () -> {
            var s = ed(mc);
            check("(d) export expression", s.devText().equals(E1), s.devText());
            shot(mc, "15-export-editor");
        });

        if (ModList.get().isLoaded("jei"))
            JeiDrag.plan(mc);

        if (ModList.get().isLoaded("emi"))
            EmiDrag.plan(mc);

        step("export Done", 5, () -> clickButton(mc, "Done"));
        step("(d) export boxes", 5, () -> {
            check("export: Done returned to the bus", mc.screen instanceof TagBusScreenAccess, String.valueOf(mc.screen));

            if (mc.screen instanceof TagBusScreenAccess bus)
                check("(d) export whitelist box", E1.equals(bus.foxstweaks$filter(true)), bus.foxstweaks$filter(true));

            key(mc, GLFW.GLFW_KEY_ESCAPE, 0);
        });
        until("export bus closed", 40, () -> mc.screen == null);
        step("(d) export server part", 10, () -> {
            check("(d) export server part whitelist", E1.equals(serverFilter(chestB.above(), true)), serverFilter(chestB.above(), true));
            check("(d) export server part blacklist untouched", "".equals(serverFilter(chestB.above(), false)), serverFilter(chestB.above(), false));
        });

        simple(mc);
    }

    /** The slot view: what it shows, what each click and the wheel write, and a real drag from JEI or EMI. */
    private static void simple(Minecraft mc) {
        step("open storage bus again", 0, () -> openBus(mc, chestA.above()));
        until("storage bus again", 100, () -> mc.screen instanceof TagBusScreenAccess);
        step("complex stays text", 10, () -> {
            check("(s) an expression with & and ! keeps the text boxes", boxes(mc, true), "boxes hidden");
            shot(mc, "20-simple-complex");
            key(mc, GLFW.GLFW_KEY_ESCAPE, 0);
        });
        until("storage bus closed", 40, () -> mc.screen == null);
        step("open export bus again", 0, () -> openBus(mc, chestB.above()));
        until("export bus again", 100, () -> mc.screen instanceof TagBusScreenAccess);
        step("slot view", 10, () -> {
            check("(s) a plain list shows as slots", boxes(mc, false), "boxes still shown");
            mouseTo(mc, slotX(mc, 0), slotY(mc, false));
        });
        step("slot tooltip shot", 5, () -> {
            shot(mc, "21-simple-slots");
            mouseMove(mc, 4, 4);
        });
        step("slots without a tooltip", 5, () -> shot(mc, "21b-simple-plain"));
        step("remove all three", 5, () -> {
            // Three terms: click each away from the front.
            for (int i = 0; i < 3; i++)
                click(mc, slotX(mc, 0), slotY(mc, false));
        });
        step("removed", 10, () -> {
            check("(s) clicking removes terms", "".equals(filter(mc, true)), filter(mc, true));
            int[] at = inventory(mc, Items.IRON_INGOT);
            click(mc, at[0], at[1]);
        });
        step("drop from cursor", 5, () -> click(mc, slotX(mc, 0), slotY(mc, false)));
        step("dropped", 10, () -> {
            check("(s) an item from the cursor becomes its id", "minecraft:iron_ingot".equals(filter(mc, true)), filter(mc, true));
            check("(s) and stays on the cursor", mc.player.containerMenu.getCarried().is(Items.IRON_INGOT), "");
            int[] at = inventory(mc, Items.AIR);
            click(mc, at[0], at[1]);
        });
        step("wheel", 10, () -> {
            mouseTo(mc, slotX(mc, 0), slotY(mc, false));
            wheel(mc, -1);
        });
        step("wheeled", 10, () -> {
            var text = filter(mc, true);
            check("(s) the wheel picks a tag", text.startsWith("c:"), text);
            shot(mc, "22-simple-picked");
        });
        step("right click", 5, () -> {
            mouseTo(mc, slotX(mc, 0), slotY(mc, false));
            mouseButton(mc, 1, GLFW.GLFW_PRESS);
            mouseButton(mc, 1, GLFW.GLFW_RELEASE);
        });
        step("excluded", 10, () -> {
            check("(s) right-click moves it to exclude", "".equals(filter(mc, true)) && filter(mc, false).startsWith("c:"),
                    filter(mc, true) + " / " + filter(mc, false));
            click(mc, slotX(mc, 0), slotY(mc, true));
        });
        step("cleared", 10, () -> check("(s) both empty again", "".equals(filter(mc, true)) && "".equals(filter(mc, false)),
                filter(mc, true) + " / " + filter(mc, false)));

        if (RecipeDrag.viewer() != null) {
            step("viewer drag setup", 0, RecipeDrag::reset);
            STEPS.add(new Step("viewer drag", 10, 200, () -> RecipeDrag.tick(mc, slotX(mc, 0), slotY(mc, false))));
            step("viewer drop result", 5, () -> {
                check("(s " + RecipeDrag.viewer() + ") a real drag onto a slot adds the item",
                        RecipeDrag.item != null && RecipeDrag.item.replace('-', '.').equals(filter(mc, true)),
                        RecipeDrag.item + " vs " + filter(mc, true));
                shot(mc, "23-simple-viewer-drop");
            });
        }

        step("text button", 5, () -> clickToggle(mc));
        step("text view", 10, () -> {
            check("(s) Text brings the boxes back", boxes(mc, true), "boxes hidden");
            shot(mc, "24-simple-text");
            clickToggle(mc);
        });
        step("slots view", 10, () -> {
            check("(s) Slots hides them again", boxes(mc, false), "boxes shown");
            key(mc, GLFW.GLFW_KEY_ESCAPE, 0);
        });
        until("closed", 40, () -> mc.screen == null);
        // ExtendedAE writes the part when the screen closes.
        step("server has the slots' value", 10, () -> {
            var expected = RecipeDrag.item == null ? "" : RecipeDrag.item.replace('-', '.');
            check("(s) the server part has what the slots wrote", expected.equals(serverFilter(chestB.above(), true)),
                    serverFilter(chestB.above(), true) + " vs " + expected);
        });
    }

    private static boolean boxes(Minecraft mc, boolean visible) {
        var boxes = mc.screen.children().stream().filter(c -> c.getClass().getSimpleName().equals("MultilineTextFieldWidget"))
                .map(c -> (AbstractWidget) c).toList();
        return !boxes.isEmpty() && boxes.stream().allMatch(b -> b.visible == visible);
    }

    private static String filter(Minecraft mc, boolean white) {
        return ((TagBusScreenAccess) mc.screen).foxstweaks$filter(white);
    }

    private static double slotX(Minecraft mc, int column) {
        return ((AbstractContainerScreen<?>) mc.screen).getGuiLeft() + 16 + column * 18;
    }

    private static double slotY(Minecraft mc, boolean exclude) {
        return ((AbstractContainerScreen<?>) mc.screen).getGuiTop() + (exclude ? 94 : 44);
    }

    private static int[] inventory(Minecraft mc, net.minecraft.world.item.Item item) {
        var screen = (AbstractContainerScreen<?>) mc.screen;

        for (var slot : screen.getMenu().slots)
            if (slot.container == mc.player.getInventory() && (item == Items.AIR ? !slot.hasItem() : slot.getItem().is(item)))
                return new int[] {screen.getGuiLeft() + slot.x + 8, screen.getGuiTop() + slot.y + 8};

        check("inventory has " + item, false, "");
        return new int[] {0, 0};
    }

    private static void clickToggle(Minecraft mc) {
        for (var child : mc.screen.children())
            if (child instanceof AbstractWidget w && w.visible && (w.getMessage().getString().equals(I18n.get("foxstweaks.tagbus.simple.text"))
                    || w.getMessage().getString().equals(I18n.get("foxstweaks.tagbus.simple.slots")))) {
                click(mc, w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0);
                return;
            }

        check("(s) Text/Slots button found", false, "");
    }

    private static void wheel(Minecraft mc, double delta) {
        try {
            Method m = MouseHandler.class.getDeclaredMethod("onScroll", long.class, double.class, double.class);
            m.setAccessible(true);
            m.invoke(mc.mouseHandler, mc.getWindow().getWindow(), 0.0, delta);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static void mouseButton(Minecraft mc, int button, int action) {
        try {
            Method m = MouseHandler.class.getDeclaredMethod("onPress", long.class, int.class, int.class, int.class);
            m.setAccessible(true);
            m.invoke(mc.mouseHandler, mc.getWindow().getWindow(), button, action, 0);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Opens the editor at a fixed GUI scale on a 1920x1080 window, screenshots it and checks no regions overlap. */
    private static void scaleShot(Minecraft mc, int scale) {
        step("scale " + scale, 10, () -> {
            TagBusEditorPrefs.setGuiScale(scale);
            KitScale.apply();
        });
        step("scale " + scale + " check", 5, () -> {
            var s = ed(mc);
            var w = mc.getWindow();
            check("(f) scale " + scale + " applied", w.getGuiScale() == scale, "gui scale " + w.getGuiScale());
            Map<String, int[]> regions = s.devRegions();
            int[] panel = s.devPanel();
            List<String> bad = new ArrayList<>();
            List<String> names = new ArrayList<>(regions.keySet());

            for (int i = 0; i < names.size(); i++) {
                int[] a = regions.get(names.get(i));

                if (a[0] < panel[0] - 1 || a[1] < panel[1] - 1 || a[0] + a[2] > panel[0] + panel[2] + 1 || a[1] + a[3] > panel[1] + panel[3] + 1)
                    bad.add(names.get(i) + " outside the panel " + rect(a) + " vs " + rect(panel));

                for (int j = i + 1; j < names.size(); j++) {
                    int[] b = regions.get(names.get(j));

                    if (a[0] < b[0] + b[2] && b[0] < a[0] + a[2] && a[1] < b[1] + b[3] && b[1] < a[1] + a[3])
                        bad.add(names.get(i) + " " + rect(a) + " overlaps " + names.get(j) + " " + rect(b));
                }
            }

            check("(f) scale " + scale + ": no overlapping regions (" + s.width + "x" + s.height + ")", bad.isEmpty(), bad.toString());
            // The cursor stays at the same pixel across scales; park it on a quiet spot of the panel so the shot shows
            // the layout, not a JEI or button tooltip.
            mouseMove(mc, panel[0] + 4, panel[1] + panel[3] / 2.0);
            shot(mc, String.format("%02d-editor-scale-%d", scale + 6, scale));
        });
    }

    private static String rect(int[] r) {
        return "[" + r[0] + "," + r[1] + " " + r[2] + "x" + r[3] + "]";
    }

    // ---- bus helpers ----

    private static void placeOn(Minecraft mc, int slot, BlockPos chest) {
        mc.player.getInventory().selected = slot;
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(chest).add(0, 0.5, 0), Direction.UP, chest, false));
    }

    private static void openBus(Minecraft mc, BlockPos host) {
        mc.player.getInventory().selected = 8;
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                new BlockHitResult(new Vec3(host.getX() + 0.5, host.getY() + 0.1, host.getZ() + 0.5), Direction.UP, host, false));
    }

    private static AbstractWidget busButton(Screen screen) {
        for (GuiEventListener l : screen.children())
            if (l instanceof AbstractWidget w && w.getClass().getSimpleName().equals("EditorButton"))
                return w;

        return null;
    }

    private static void checkBusButton(Minecraft mc, String which) {
        var screen = (AbstractContainerScreen<?>) mc.screen;
        AbstractWidget b = busButton(screen);
        check(which + " bus screen has the Editor button", b != null, "no EditorButton among " + screen.children().size() + " children");

        if (b == null)
            return;

        int left = screen.getGuiLeft(), topY = screen.getGuiTop();
        REPORT.add("INFO " + which + " button at gui-relative " + (b.getX() - left) + "," + (b.getY() - topY) + " " + b.getWidth() + "x" + b.getHeight());
        List<String> hits = new ArrayList<>();

        for (GuiEventListener l : screen.children())
            if (l != b && l instanceof AbstractWidget w && w.visible
                    && b.getX() < w.getX() + w.getWidth() && w.getX() < b.getX() + b.getWidth()
                    && b.getY() < w.getY() + w.getHeight() && w.getY() < b.getY() + b.getHeight())
                hits.add(w.getClass().getSimpleName() + "[" + (w.getX() - left) + "," + (w.getY() - topY) + " " + w.getWidth() + "x" + w.getHeight() + "]");

        check(which + " button overlaps no other widget", hits.isEmpty(), hits.toString());
        String titleKey = which.equals("export") ? "gui.extendedae.tag_export_bus" : "gui.extendedae.tag_storage_bus";
        int titleEnd = 8 + mc.font.width(I18n.get(titleKey));
        check(which + " button clears the title (" + titleEnd + ")", b.getX() - left >= titleEnd + 2, "title ends at " + titleEnd);
        check(which + " button inside the GUI", b.getX() - left >= 0 && b.getX() - left + b.getWidth() <= 176 && b.getY() - topY >= 0, "");
    }

    private static void clickBusButton(Minecraft mc) {
        AbstractWidget b = busButton(mc.screen);

        if (b != null)
            click(mc, b.getX() + b.getWidth() / 2.0, b.getY() + b.getHeight() / 2.0);
    }

    private static void clickButton(Minecraft mc, String label) {
        for (var e : ed(mc).devRegions().entrySet())
            if (e.getKey().startsWith("button") && e.getKey().endsWith(":" + label)) {
                int[] r = e.getValue();
                click(mc, r[0] + r[2] / 2.0, r[1] + r[3] / 2.0);
                return;
            }

        check("button " + label + " found", false, "no such button");
    }

    private static TagBusEditorScreen ed(Minecraft mc) {
        return mc.screen instanceof TagBusEditorScreen s ? s : null;
    }

    /** Moves the selection to {@code id} with Down presses and accepts it with Tab. */
    private static void choose(Minecraft mc, String id) {
        var s = ed(mc);
        int i = s.devSuggestions().indexOf(id);
        check("suggestion " + id + " offered", i >= 0, s.devSuggestions().toString());

        if (i < 0)
            return;

        int from = s.devSuggestionIndex();
        int n = s.devSuggestions().size();

        for (int k = 0; k < (i - from + n) % n; k++)
            key(mc, GLFW.GLFW_KEY_DOWN, 0);

        key(mc, GLFW.GLFW_KEY_TAB, 0);
    }

    private static void closePopup(Minecraft mc) {
        if (ed(mc) != null && ed(mc).devSuggestionsOpen())
            key(mc, GLFW.GLFW_KEY_ESCAPE, 0);
    }

    /**
     * Asks ExtendedAE's own {@code TagPriorityList} (the matcher a Tag Storage Bus really runs) whether a whitelist
     * {@code term} lists the item. Null when the class cannot be reached.
     */
    private static Boolean busListsItem(String term, net.minecraft.world.level.ItemLike item) {
        try {
            Class<?> list = Class.forName("com.glodblock.github.extendedae.common.me.taglist.TagPriorityList");
            Object inst = list.getConstructor(String.class, String.class).newInstance(term, "");
            Class<?> keyType = Class.forName("appeng.api.stacks.AEItemKey");
            Object key = keyType.getMethod("of", net.minecraft.world.level.ItemLike.class).invoke(null, item);
            return (Boolean) list.getMethod("isListed", Class.forName("appeng.api.stacks.AEKey")).invoke(inst, key);
        } catch (ReflectiveOperationException | LinkageError e) {
            info("bus matcher unreachable: " + e);
            return null;
        }
    }

    /** The part's filter on the integrated server, read on the server thread; null when there is no part. */
    private static String serverFilter(BlockPos host, boolean white) {
        var server = Minecraft.getInstance().getSingleplayerServer();

        try {
            return server.submit(() -> {
                try {
                    var be = server.overworld().getBlockEntity(host);

                    if (be == null)
                        return null;

                    Object part = be.getClass().getMethod("getPart", Direction.class).invoke(be, Direction.DOWN);

                    if (part == null)
                        return null;

                    return (String) part.getClass().getMethod("getTagFilter", boolean.class).invoke(part, white);
                } catch (ReflectiveOperationException e) {
                    return "reflection failed: " + e;
                }
            }).get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            return "server read failed: " + e;
        }
    }

    // ---- real input ----

    private static void cmd(Minecraft mc, String c) {
        mc.player.connection.sendCommand(c);
    }

    static void key(Minecraft mc, int key, int mods) {
        long h = mc.getWindow().getWindow();
        mc.keyboardHandler.keyPress(h, key, GLFW.glfwGetKeyScancode(key), GLFW.GLFW_PRESS, mods);
        mc.keyboardHandler.keyPress(h, key, GLFW.glfwGetKeyScancode(key), GLFW.GLFW_RELEASE, mods);
    }

    static void type(Minecraft mc, String text) {
        try {
            Method m = KeyboardHandler.class.getDeclaredMethod("charTyped", long.class, int.class, int.class);
            m.setAccessible(true);

            for (char c : text.toCharArray())
                m.invoke(mc.keyboardHandler, mc.getWindow().getWindow(), (int) c, 0);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Puts the OS cursor (as Minecraft sees it) at a GUI position. */
    static void mouseTo(Minecraft mc, double gx, double gy) {
        try {
            var w = mc.getWindow();
            double sx = (double) w.getScreenWidth() / w.getGuiScaledWidth(), sy = (double) w.getScreenHeight() / w.getGuiScaledHeight();
            Field fx = MouseHandler.class.getDeclaredField("xpos"), fy = MouseHandler.class.getDeclaredField("ypos");
            fx.setAccessible(true);
            fy.setAccessible(true);
            fx.setDouble(mc.mouseHandler, gx * sx);
            fy.setDouble(mc.mouseHandler, gy * sy);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A move event (drags when a button is held). */
    static void mouseMove(Minecraft mc, double gx, double gy) {
        try {
            var w = mc.getWindow();
            double sx = (double) w.getScreenWidth() / w.getGuiScaledWidth(), sy = (double) w.getScreenHeight() / w.getGuiScaledHeight();
            Method m = MouseHandler.class.getDeclaredMethod("onMove", long.class, double.class, double.class);
            m.setAccessible(true);
            m.invoke(mc.mouseHandler, w.getWindow(), gx * sx, gy * sy);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static void mouseButton(Minecraft mc, int action) {
        try {
            Method m = MouseHandler.class.getDeclaredMethod("onPress", long.class, int.class, int.class, int.class);
            m.setAccessible(true);
            m.invoke(mc.mouseHandler, mc.getWindow().getWindow(), GLFW.GLFW_MOUSE_BUTTON_LEFT, action, 0);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static void click(Minecraft mc, double gx, double gy) {
        mouseTo(mc, gx, gy);
        mouseButton(mc, GLFW.GLFW_PRESS);
        mouseButton(mc, GLFW.GLFW_RELEASE);
    }

    // ---- report ----

    static void shot(Minecraft mc, String name) {
        lastShot = name;
        mc.getToasts().clear();
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), c -> LOG.info("shot {}", name));
    }

    static void check(String name, boolean ok, String detail) {
        if (!ok)
            failures++;

        REPORT.add((ok ? "PASS " : "FAIL ") + name + (ok ? "" : " - " + detail));
    }

    static void info(String s) {
        REPORT.add("INFO " + s);
    }

    private static void finish(Minecraft mc) {
        if (finished)
            return;

        finished = true;
        REPORT.add(0, (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)") + " - tag bus editor check");

        try {
            Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-tagbus-check.txt"), REPORT);
        } catch (IOException e) {
            LOG.error("could not write the tag bus report", e);
        }

        LOG.info("tag bus check done: {} failure(s), last shot {}", failures, lastShot);
        mc.stop();
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-tagbus";
        Path dir = mc.gameDirectory.toPath().resolve("saves").resolve(world);

        if (Files.exists(dir)) {
            try (var walk = Files.walk(dir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            } catch (IOException ignored) {
            }
        }

        var settings = new LevelSettings(world, GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(world, settings, new WorldOptions(0L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                new TitleScreen());
    }

    /**
     * A real drag from JEI's item list onto the editor: finds an item under the cursor in JEI's overlay, presses there,
     * moves across a few ticks and releases over the editor. Only reached when JEI is loaded (JEI types live here).
     */
    private static final class JeiDrag {
        private static double[] from;
        private static int moves;

        static void plan(Minecraft mc) {
            until("JEI list shown", 100, () -> {
                var rt = dev.watdafawx.foxstweaks.client.compat.TagBusJeiPlugin.runtime();
                return rt != null && rt.getIngredientListOverlay().isListDisplayed();
            });
            step("find a JEI item", 2, () -> {
                var s = ed(mc);
                var overlay = dev.watdafawx.foxstweaks.client.compat.TagBusJeiPlugin.runtime().getIngredientListOverlay();
                int[] panel = s.devPanel();

                for (int y = 30; y < s.height - 30 && from == null; y += 9)
                    for (int x = panel[0] + panel[2] + 12; x < s.width - 8 && from == null; x += 9) {
                        mouseTo(mc, x, y);
                        ItemStack under = overlay.getIngredientUnderMouse(mezz.jei.api.constants.VanillaTypes.ITEM_STACK);

                        if (under != null && !under.isEmpty()) {
                            from = new double[] {x, y};
                            info("JEI drag source " + under.getItem() + " at " + x + "," + y);
                        }
                    }

                check("JEI shows an item to drag", from != null, "no ingredient found right of the panel");
            });
            step("JEI press", 2, () -> {
                if (from == null)
                    return;

                mouseTo(mc, from[0], from[1]);
                mouseButton(mc, GLFW.GLFW_PRESS);
            });
            STEPS.add(new Step("JEI drag", 3, 40, () -> {
                if (from == null)
                    return true;

                int[] a = ed(mc).dropArea();
                double tx = a[0] + a[2] / 2.0, ty = a[1] + a[3] / 2.0;
                moves++;
                double t = Math.min(1, moves / 8.0);
                mouseMove(mc, from[0] + (tx - from[0]) * t, from[1] + (ty - from[1]) * t);

                if (moves == 6)
                    shot(mc, "16-jei-drag");

                return t >= 1;
            }));
            step("JEI release", 5, () -> {
                if (from == null)
                    return;

                mouseButton(mc, GLFW.GLFW_RELEASE);
            });
            step("JEI drop result", 5, () -> {
                if (from == null)
                    return;

                var s = ed(mc);
                check("(jei) a real JEI drag onto the editor opens the picker", s != null && s.devPickerOpen(), s == null ? "editor gone: " + mc.screen : "picker closed");

                if (s != null && s.devPickerOpen()) {
                    info("JEI drop picker options: " + s.devPickerOptions());
                    shot(mc, "17-jei-drop-picker");
                    key(mc, GLFW.GLFW_KEY_ESCAPE, 0);
                }
            });
            step("JEI drop left text alone", 2, () -> {
                var s = ed(mc);
                check("(jei) cancelling the picker keeps the text", s != null && s.devText().equals(E1), s == null ? "-" : s.devText());
            });
        }
    }

    /**
     * A real drag from EMI's index onto the editor, same input path as {@link JeiDrag}: press on an index stack,
     * several move events, release over the editor; EMI's own mouse handling (EmiScreenManager.mouseClicked /
     * mouseDragged / mouseReleased, reached through its screen mixins) decides everything. Asserts EMI's
     * {@code draggedStack} is set mid-drag (proof the drag was EMI's), the picker opens with the dragged item's
     * own tags, and cancelling keeps the text. Only reached when EMI is loaded.
     */
    private static final class EmiDrag {
        private static double[] from;
        private static String dragged;
        private static int moves;
        private static boolean emiDragSeen;

        static void plan(Minecraft mc) {
            until("EMI index shown", 300, () -> {
                var s = ed(mc);

                if (s == null)
                    return false;

                if (++diagTicks == 1 || diagTicks % 100 == 0)
                    diag(s);

                return findEmiStack(mc, s) != null;
            });
            step("find an EMI item", 2, () -> {
                var s = ed(mc);
                double[] at = findEmiStack(mc, s);

                if (at != null) {
                    from = at;
                    var st = dev.emi.emi.screen.EmiScreenManager.getHoveredStack((int) at[0], (int) at[1], false).getStack();
                    dragged = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(st.getEmiStacks().get(0).getItemStack().getItem()).toString();
                    info("EMI drag source " + dragged + " at " + at[0] + "," + at[1]);
                }

                check("EMI shows an item to drag", from != null, "no stack found right of the panel");
            });
            step("EMI press", 2, () -> {
                if (from == null)
                    return;

                mc.setWindowActive(true);
                mouseTo(mc, from[0], from[1]);
                mouseButton(mc, GLFW.GLFW_PRESS);
                info("EMI after press: pressedStack=" + pressed() + " hovered=" + dev.emi.emi.screen.EmiScreenManager.getHoveredStack((int) from[0], (int) from[1], false).getStack());
            });
            STEPS.add(new Step("EMI drag", 3, 40, () -> {
                if (from == null)
                    return true;

                int[] a = ed(mc).dropArea();
                double tx = a[0] + a[2] / 2.0, ty = a[1] + a[3] / 2.0;
                moves++;
                double t = Math.min(1, moves / 8.0);
                mouseMove(mc, from[0] + (tx - from[0]) * t, from[1] + (ty - from[1]) * t);
                emiDragSeen |= dev.emi.emi.screen.EmiScreenManager.draggedStack != null && !dev.emi.emi.screen.EmiScreenManager.draggedStack.isEmpty();
                if (moves <= 3)
                    info("EMI move " + moves + ": pressedStack=" + pressed() + " draggedStack=" + dev.emi.emi.screen.EmiScreenManager.draggedStack + " dragEvents=" + dev.watdafawx.foxstweaks.client.compat.TagBusEmiPlugin.devDragEvents + " activeButton=" + field(mc.mouseHandler, "activeButton") + " pressedTime=" + field(mc.mouseHandler, "mousePressedTime") + " screen " + mc.screen.getClass().getSimpleName());


                if (moves == 6)
                    shot(mc, "18-emi-drag");

                return t >= 1;
            }));
            step("EMI release", 5, () -> {
                if (from == null)
                    return;

                check("(emi) EMI's own draggedStack was set during the drag (real EMI drag)", emiDragSeen, "draggedStack stayed empty");

                if (!emiDragSeen) {
                    // Fallback: hand EMI the stack the way its mouseDragged does, then let its real release run.
                    var st = dev.emi.emi.screen.EmiScreenManager.getHoveredStack((int) from[0], (int) from[1], false);
                    info("SIMULATED: EMI drag did not start from synthetic events; setting draggedStack by hand");

                    if (st != null)
                        dev.emi.emi.screen.EmiScreenManager.draggedStack = st.getStack();
                }

                mouseButton(mc, GLFW.GLFW_RELEASE);
            });
            step("EMI drop result", 5, () -> {
                if (from == null)
                    return;

                var s = ed(mc);
                check("(emi) a real EMI drag onto the editor opens the picker", s != null && s.devPickerOpen(), s == null ? "editor gone: " + mc.screen : "picker closed");

                if (s != null && s.devPickerOpen()) {
                    List<String> o = s.devPickerOptions();
                    info("EMI drop picker options: " + o);
                    check("(emi) the picker is for the dragged item", o.contains(dragged), o + " vs " + dragged);
                    check("(emi) no stale footer status under the picker", s.devFlash() == null, String.valueOf(s.devFlash()));
                    shot(mc, "19-emi-drop-picker");
                    key(mc, GLFW.GLFW_KEY_ESCAPE, 0);
                }
            });
            step("EMI drop left text alone", 2, () -> {
                var s = ed(mc);
                check("(emi) cancelling the picker keeps the text", s != null && s.devText().equals(E1) && !s.devPickerOpen(), s == null ? "-" : s.devText());
                check("(emi) EMI dropped its drag state", dev.emi.emi.screen.EmiScreenManager.draggedStack == null || dev.emi.emi.screen.EmiScreenManager.draggedStack.isEmpty(),
                        String.valueOf(dev.emi.emi.screen.EmiScreenManager.draggedStack));
            });
        }

        private static int diagTicks;

        private static Object field(Object o, String name) {
            try {
                Field f = o.getClass().getDeclaredField(name);
                f.setAccessible(true);
                return f.get(o);
            } catch (ReflectiveOperationException e) {
                return "?" + e;
            }
        }

        private static Object pressed() {
            try {
                Field f = dev.emi.emi.screen.EmiScreenManager.class.getDeclaredField("pressedStack");
                f.setAccessible(true);
                return f.get(null);
            } catch (ReflectiveOperationException e) {
                return "?" + e;
            }
        }

        /** Why EMI may not be drawing on the editor: its view of the screen, bounds and sidebar spaces. */
        private static void diag(TagBusEditorScreen s) {
            try {
                var base = dev.emi.emi.screen.EmiScreenBase.of(s);
                Field pf = dev.emi.emi.screen.EmiScreenManager.class.getDeclaredField("panels");
                pf.setAccessible(true);
                List<?> panels = (List<?>) pf.get(null);
                StringBuilder sb = new StringBuilder();

                for (Object p : panels) {
                    var sp = (dev.emi.emi.screen.EmiScreenManager.SidebarPanel) p;
                    sb.append(sp.side).append(":space=").append(sp.space == null ? "null" : sp.space.tx + "," + sp.space.ty + " " + sp.space.tw + "x" + sp.space.th).append(' ');
                }

                Field sf = dev.emi.emi.screen.EmiScreenManager.class.getDeclaredField("search");
                sf.setAccessible(true);
                var sw = (dev.emi.emi.screen.widget.EmiSearchWidget) sf.get(null);
                info("EMI search widget at " + sw.getX() + "," + sw.getY() + " (screen " + s.width + "x" + s.height + ")");
                info("EMI diag: of(screen)="+ (base == null ? "null" : "bounds " + base.bounds()) + " disabled=" + dev.emi.emi.screen.EmiScreenManager.isDisabled()
                        + " panels " + sb + " editor panel " + java.util.Arrays.toString(s.devPanel()) + " screen " + s.width + "x" + s.height);
            } catch (Throwable t) {
                info("EMI diag failed: " + t);
            }
        }

        private static double[] findEmiStack(Minecraft mc, TagBusEditorScreen s) {
            int[] panel = s.devPanel();

            for (int y = 30; y < s.height - 30; y += 9)
                for (int x = panel[0] + panel[2] + 12; x < s.width - 8; x += 9) {
                    var i = dev.emi.emi.screen.EmiScreenManager.getHoveredStack(x, y, false);

                    if (i != null && !i.isEmpty() && !i.getStack().getEmiStacks().isEmpty() && !i.getStack().getEmiStacks().get(0).getItemStack().isEmpty())
                        return new double[] {x, y};
                }

            return null;
        }
    }

    private TagBusCheck() {
    }
}
