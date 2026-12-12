package dev.watdafawx.foxstweaks.client.dev;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

import org.slf4j.Logger;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.JsonOps;

import dev.watdafawx.foxstweaks.client.DataWorkbenchPrefs;
import dev.watdafawx.foxstweaks.client.DataWorkbenchScreen;
import dev.watdafawx.foxstweaks.client.datawb.ItemPickerScreen;
import dev.watdafawx.foxstweaks.client.datawb.RecipeStudioScreen;
import dev.watdafawx.foxstweaks.client.datawb.RecipeTemplateScreen;
import dev.watdafawx.foxstweaks.client.datawb.RemovalRulesScreen;
import dev.watdafawx.foxstweaks.client.datawb.StudioScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Dev-only end-to-end check of the Data Workbench's recipe studio ({@code client/datawb/RecipeStudioScreen} and friends,
 * {@code datawb/RecipeRules}, {@code datawb/RecipeSlots}). Run by {@code gradlew runRecipeStudioCheck} on rig (game dir
 * {@code run-studio/}; KubeJS + Rhino + Architectury in mods/, Create and JEI optional).
 *
 * <p>Drives the real screens: visual edit of a shaped fixture (grid cell, result count, undo; unknown key and result
 * components survive) saved through the Recipes tab to KubeJS, a cooking fixture (result + cooking time) to the World
 * output, Create milling (chance, a new result, processing time) when Create is there, a stonecutting recipe from a
 * template, removal rules on KubeJS (output) and World (input, with a file of ours skipped), JEI's layout when JEI is
 * there, and the layout of every screen at GUI 2/3/4. Asserts the files and the live server recipe manager, saves
 * screenshots, writes {@code foxstweaks-studio-check.txt} and quits.
 */
public final class RecipeStudioCheck {
    private static final Logger LOG = LogUtils.getLogger();
    private static final List<String> REPORT = new ArrayList<>();
    private static final List<Step> STEPS = new ArrayList<>();
    private static final String WORLD = "foxstweaks-studio-check";
    private static final String FIXTURES = "kubejs/data/foxstweaks_check/recipe";
    private static final String STORE = "kubejs/config/foxstweaks-workbench-recipes.json";
    private static final String RULES = "kubejs/config/foxstweaks-workbench-removals.json";
    private static final String SCRIPT = "kubejs/server_scripts/foxstweaks_workbench.js";
    private static final ResourceLocation SHAPED = ResourceLocation.parse("foxstweaks_check:studio_shaped");
    private static final ResourceLocation SMELT = ResourceLocation.parse("foxstweaks_check:studio_smelt");
    private static final ResourceLocation MILLING = ResourceLocation.parse("create:milling/wheat");
    private static int failures;
    private static boolean worldRequested;
    private static int index;
    private static int wait = 80;
    private static int waited;
    private static String templateId;
    private static List<String> stickHits = List.of();
    private static String coarseDirt;

    /** {@code where}: the check's source line that added the step, for timeout reports. */
    private record Step(BooleanSupplier ready, Consumer<Minecraft> run, String where) {
    }

    private static String caller() {
        for (StackTraceElement e : new Throwable().getStackTrace())
            if (e.getClassName().equals(RecipeStudioCheck.class.getName()) && !e.getMethodName().matches("caller|step|when|afterRecipe|inStudio|inPicker|rulesIdle"))
                return "line " + e.getLineNumber();

        return "?";
    }

    private static void step(Consumer<Minecraft> run) {
        STEPS.add(new Step(() -> true, run, caller()));
    }

    private static void when(BooleanSupplier ready, Consumer<Minecraft> run) {
        STEPS.add(new Step(ready, run, caller()));
    }

    private static void afterRecipe(Consumer<Minecraft> run) {
        when(() -> Minecraft.getInstance().screen instanceof DataWorkbenchScreen s && s.devRecipe() != null && !s.devWaiting() && s.devRecipeList() != null, run);
    }

    private static void inStudio(Consumer<Minecraft> run) {
        when(() -> Minecraft.getInstance().screen instanceof RecipeStudioScreen, run);
    }

    private static void inPicker(Consumer<Minecraft> run) {
        when(() -> Minecraft.getInstance().screen instanceof ItemPickerScreen, run);
    }

    private static void rulesIdle(Consumer<Minecraft> run) {
        when(() -> Minecraft.getInstance().screen instanceof RemovalRulesScreen r && r.devIdle(), run);
    }

    public static void install() {
        // These checks drive the game's GUI scale; the workbench's own default is Auto.
        dev.watdafawx.foxstweaks.client.DataWorkbenchPrefs.setGuiScale(0);
        Minecraft mc = Minecraft.getInstance();
        cleanFiles(mc);
        writeFixtures(mc);
        DataWorkbenchPrefs.setGuiScale(0);
        RecipeTemplateScreen.devResetFilters();
        RecipeStudioScreen.devResetJei();
        mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
        boolean kubejs = ModList.get().isLoaded("kubejs");
        boolean create = ModList.get().isLoaded("create");
        boolean jei = ModList.get().isLoaded("jei");

        step(m -> {
            log("mods: kubejs " + kubejs + ", create " + create + ", jei " + jei);
            check("KubeJS is loaded (the default output)", kubejs, "put kubejs, rhino, architectury in run-studio/mods");
            // The layout steps are about a 1920x1080 window (rig's default window is smaller).
            try {
                m.getWindow().setWindowed(1920, 1080);
            } catch (Throwable ignored) {
            }

            m.options.guiScale().set(3);
            m.resizeDisplay();
            DataWorkbenchScreen.open(new ItemStack(Items.OAK_SIGN), null);
        });
        when(() -> Minecraft.getInstance().screen instanceof DataWorkbenchScreen s && !s.devWaiting(), m -> {
            wb(m).devTab(2);
            wb(m).devSelectRecipe(SHAPED.toString());
        });

        shapedSteps();
        cookingSteps();
        rulesDatapackSteps();

        if (create)
            millingSteps();
        else
            step(m -> log("SKIP Create milling: create is not in run-studio/mods"));

        templateSteps();
        rulesKubeSteps();

        if (jei)
            jeiSteps();
        else
            step(m -> log("SKIP JEI layout: jei is not in run-studio/mods"));

        for (int scale = 2; scale <= 4; scale++)
            layoutSteps(scale, create);

        step(RecipeStudioCheck::finish);
        NeoForge.EVENT_BUS.addListener(RecipeStudioCheck::onTick);
    }

    // ---- shaped ----

    private static void shapedSteps() {
        afterRecipe(m -> {
            var s = wb(m);
            check("shaped fixture is a file recipe", "file".equals(str(s.devRecipe(), "origin")), String.valueOf(s.devRecipe().get("origin")));
            s.devOpenStudio();
        });
        inStudio(m -> {
            var st = studio(m);
            JsonObject j = st.devJson();
            check("shaped: crafting grid layout", "SHAPED".equals(st.devKind()), st.devKind());
            check("shaped: editor starts from the file (unknown key there)", "keep me".equals(str(j, "foxcheck_note")), j.toString());
            check("shaped: 9 grid cells + result", st.devCells() == 10, String.valueOf(st.devCells()));
            check("shaped: fixture decodes", st.devProblem() == null, st.devProblem());
            check("shaped: layout fits", st.devLayoutProblems().isEmpty(), st.devLayoutProblems().toString());
            shot("studio-1-shaped");
            // Pattern "AB" / "BA": grid 3 is a plank tag cell.
            check("shaped: click grid cell opens the picker", st.devClickCell(st.devCell("grid3"), 0), "click not taken");
        });
        inPicker(m -> {
            var p = picker(m);
            shot("studio-2-picker");
            check("picker: layout fits", p.devLayoutProblems().isEmpty(), p.devLayoutProblems().toString());
            check("picker: a tag cell opens on Tags with the tag picked", p.devTagMode() && "minecraft:planks".equals(p.devSelectedTag()), p.devTagMode() + " " + p.devSelectedTag());
            check("picker: empty tags are not offered", p.devShown().stream().noneMatch(t -> t.contains("creative_tab")), p.devShown().toString());
            p.devTags(false);
            p.devSearch("cobblestone");
            check("picker: search finds cobblestone", p.devShown().contains("minecraft:cobblestone"), p.devShown().toString());
            check("picker: pick cobblestone", p.devPick("minecraft:cobblestone", 1, 100), "not shown");
        });
        inStudio(m -> {
            var st = studio(m);
            JsonObject j = st.devJson();
            check("shaped: cell edit rewrote pattern + key", j.toString().contains("minecraft:cobblestone") && j.getAsJsonArray("pattern").get(1).getAsString().charAt(0) != 'B',
                    j.toString());
            check("shaped: other plank cell keeps its tag", j.getAsJsonObject("key").toString().contains("minecraft:planks"), j.toString());
            check("shaped: one undo step", st.devUndoDepth() == 1, String.valueOf(st.devUndoDepth()));
            st.devUndo();
            check("shaped: undo restores the pattern", "BA".equals(st.devJson().getAsJsonArray("pattern").get(1).getAsString())
                    && !st.devJson().toString().contains("cobblestone"), st.devJson().toString());
            st.devClickCell(st.devCell("grid3"), 0);
        });
        inPicker(m -> check("shaped: pick cobblestone again", pick(m, "minecraft:cobblestone", 1, 100), "not shown"));
        inStudio(m -> {
            var st = studio(m);
            check("shaped: click the result opens the picker", st.devClickCell(st.devCell("result"), 0), "click not taken");
        });
        inPicker(m -> {
            var p = picker(m);
            check("picker: a vanilla result offers count but no chance", p.devCount() && !p.devChance(), "count " + p.devCount() + " chance " + p.devChance());
            p.devSearch("oak_sign");
            check("picker: result count", p.devPick("minecraft:oak_sign", 3, 100), "not shown");
        });
        inStudio(m -> {
            var st = studio(m);
            JsonObject r = st.devJson().getAsJsonObject("result");
            check("shaped: result count 3", r.get("count").getAsInt() == 3, r.toString());
            check("shaped: result components survive", r.has("components") && r.toString().contains("Fox sign"), r.toString());
            check("shaped: unknown key survives the edits", "keep me".equals(str(st.devJson(), "foxcheck_note")), st.devJson().toString());
            check("shaped: still decodes", st.devProblem() == null, st.devProblem());
            shot("studio-3-shaped-edited");
            st.devSave();
        });
        afterRecipe(m -> {
            var s = wb(m);
            check("shaped: saved through the Recipes tab and reloaded", s.devStatus().startsWith("Saved") && s.devStatus().contains("reloaded"), s.devStatus());
            JsonObject store = read(m, STORE);
            JsonObject entry = store == null || !store.has(SHAPED.toString()) ? null : store.getAsJsonObject(SHAPED.toString()).getAsJsonObject("recipe");
            check("shaped: KubeJS store holds the edit with the unknown key", entry != null && "keep me".equals(str(entry, "foxcheck_note"))
                    && entry.toString().contains("cobblestone"), String.valueOf(store));
            check("shaped: live recipe takes cobblestone", serverJson(m, SHAPED).contains("minecraft:cobblestone"), serverJson(m, SHAPED));
            check("shaped: live result has count 3 and its custom name", server(m, srv -> srv.getRecipeManager().byKey(SHAPED).map(h -> {
                ItemStack r = h.value().getResultItem(srv.registryAccess());
                return r.getCount() == 3 && r.getHoverName().getString().equals("Fox sign");
            }).orElse(false)), serverJson(m, SHAPED));
            s.devRecipeUndo();
        });
        afterRecipe(m -> {
            check("shaped: Undo brings the file back", wb(m).devStatus().startsWith("Undid") && live(m, SHAPED) && !serverJson(m, SHAPED).contains("cobblestone"), wb(m).devStatus());
            check("shaped: Undo leaves the pack's own kubejs/data file alone", Files.exists(m.gameDirectory.toPath().resolve(FIXTURES).resolve("studio_shaped.json")), "deleted");
            check("shaped: store entry gone", read(m, STORE) == null || !read(m, STORE).has(SHAPED.toString()), String.valueOf(read(m, STORE)));
        });
    }

    // ---- cooking (World output) ----

    private static void cookingSteps() {
        step(m -> {
            check("World output can be picked", wb(m).devSetRecipeTarget("world"), "no world target");
            wb(m).devSelectRecipe(SMELT.toString());
        });
        afterRecipe(m -> wb(m).devOpenStudio());
        inStudio(m -> {
            var st = studio(m);
            check("cooking: row layout", "ROW".equals(st.devKind()), st.devKind());
            check("cooking: ingredient + result slots", st.devCell("ingredient") >= 0 && st.devCell("result") >= 0, String.valueOf(st.devCells()));
            check("cooking: layout fits", st.devLayoutProblems().isEmpty(), st.devLayoutProblems().toString());
            check("cooking: cooking time field", st.devSetNumber("cookingtime", "50"), "no field");
            shot("studio-4-cooking");
            st.devClickCell(st.devCell("result"), 0);
        });
        inPicker(m -> {
            var p = picker(m);
            p.devSearch("iron_nugget");
            check("cooking: pick result", p.devPick("minecraft:iron_nugget", 2, 100), "not shown");
        });
        inStudio(m -> {
            var st = studio(m);
            JsonObject j = st.devJson();
            check("cooking: JSON has the new result and time", j.get("cookingtime").getAsInt() == 50 && j.getAsJsonObject("result").get("count").getAsInt() == 2
                    && j.toString().contains("iron_nugget"), j.toString());
            st.devSave();
        });
        afterRecipe(m -> {
            var s = wb(m);
            check("cooking: saved to World", s.devStatus().startsWith("Saved") && s.devStatus().contains("World"), s.devStatus());
            JsonObject f = readAbs(worldRecipe(m, SMELT));
            check("cooking: datapack file written", f != null && f.get("cookingtime").getAsInt() == 50, String.valueOf(f));
            check("cooking: live recipe has the time and result", server(m, srv -> srv.getRecipeManager().byKey(SMELT).map(h ->
                    h.value() instanceof net.minecraft.world.item.crafting.AbstractCookingRecipe c && c.getCookingTime() == 50
                            && c.getResultItem(srv.registryAccess()).is(Items.IRON_NUGGET) && c.getResultItem(srv.registryAccess()).getCount() == 2).orElse(false)),
                    serverJson(m, SMELT));
            // The World override stays for the datapack rule steps (a file of ours a rule must skip).
        });
    }

    // ---- removal rule, World output ----

    private static void rulesDatapackSteps() {
        step(m -> press(m, "Rules"));
        rulesIdle(m -> {
            var r = rules(m);
            check("rules: layout fits", r.devLayoutProblems().isEmpty(), r.devLayoutProblems().toString());
            r.devRule("input", "minecraft:gravel");
            r.devPreview();
        });
        when(() -> Minecraft.getInstance().screen instanceof RemovalRulesScreen r && r.devImpact() != null, m -> {
            var r = rules(m);
            JsonObject imp = r.devImpact();
            List<String> ids = r.devImpactIds();
            check("dp rule: impact lists the coarse dirt recipe", ids.contains("minecraft:coarse_dirt"), ids.toString());
            check("dp rule: our own override (smelt) is in the list but skipped", ids.contains(SMELT.toString()) && imp.get("taken").getAsInt() >= 1, imp.toString());
            check("dp rule: impact count matches the list", imp.get("count").getAsInt() == ids.size(), imp.get("count") + " vs " + ids.size());
            coarseDirt = readText(worldRecipe(m, ResourceLocation.parse("minecraft:coarse_dirt")));
            check("dp rule: nothing written by a preview", coarseDirt == null, coarseDirt);
            shot("studio-5-rule-impact");
            check("dp rule: Save rule is enabled", r.devSave(), "greyed out");
        });
        rulesIdle(m -> {
            var r = rules(m);
            check("dp rule: saved and reloaded", r.devStatus().contains("saved") && r.devStatus().contains("reloaded"), r.devStatus());
            check("dp rule: listed", r.devRules().stream().anyMatch(o -> "input".equals(str(o, "kind")) && "world".equals(str(o, "target"))), r.devRules().toString());
            JsonObject dis = readAbs(worldRecipe(m, ResourceLocation.parse("minecraft:coarse_dirt")));
            check("dp rule: coarse dirt has a disabled file", dis != null && dis.toString().contains("neoforge:false"), String.valueOf(dis));
            check("dp rule: coarse dirt recipe is gone", !live(m, ResourceLocation.parse("minecraft:coarse_dirt")), "still live");
            JsonObject smelt = readAbs(worldRecipe(m, SMELT));
            check("dp rule: our smelt override untouched", smelt != null && smelt.has("cookingtime") && live(m, SMELT), String.valueOf(smelt));
            JsonArray packRules = readArray(m.getSingleplayerServer().getWorldPath(LevelResource.DATAPACK_DIR).resolve("foxstweaks-workbench/foxstweaks-removal-rules.json"));
            check("dp rule: rule file lists its files, not the skipped one", packRules != null && packRules.toString().contains("minecraft:coarse_dirt")
                    && !packRules.toString().contains(SMELT.toString()), String.valueOf(packRules));
            shot("studio-6-rule-saved");
            check("dp rule: delete clicks", r.devDelete("input", "minecraft:gravel"), "not listed");
        });
        rulesIdle(m -> {
            var r = rules(m);
            check("dp rule: deleted and reloaded", r.devStatus().startsWith("Deleted") && r.devStatus().contains("reloaded"), r.devStatus());
            check("dp rule: disabled file gone", readText(worldRecipe(m, ResourceLocation.parse("minecraft:coarse_dirt"))) == null, "still there");
            check("dp rule: coarse dirt recipe back", live(m, ResourceLocation.parse("minecraft:coarse_dirt")), "not live");
            check("dp rule: smelt override still there", readAbs(worldRecipe(m, SMELT)) != null, "deleted");
            r.onClose();
        });
        // Back on the workbench: undo the World smelt override, then KubeJS again.
        step(m -> wb(m).devSelectRecipe(SMELT.toString()));
        afterRecipe(m -> wb(m).devRecipeUndo());
        afterRecipe(m -> {
            check("cooking: Undo (World) deletes the override", readAbs(worldRecipe(m, SMELT)) == null && serverJson(m, SMELT).contains("minecraft:flint"), serverJson(m, SMELT));
            wb(m).devSetRecipeTarget("kubejs");
        });
    }

    // ---- Create milling ----

    private static void millingSteps() {
        step(m -> wb(m).devSelectRecipe(MILLING.toString()));
        afterRecipe(m -> wb(m).devOpenStudio());
        inStudio(m -> {
            var st = studio(m);
            check("milling: generic row layout", "ROW".equals(st.devKind()), st.devKind());
            check("milling: three result slots + add cells", st.devCell("results/2") >= 0 && st.devCell("+results") >= 0 && st.devCell("+ingredients") >= 0,
                    String.valueOf(st.devCells()));
            check("milling: layout fits", st.devLayoutProblems().isEmpty(), st.devLayoutProblems().toString());
            shot("studio-7-milling");
            st.devClickCell(st.devCell("results/2"), 0);
        });
        inPicker(m -> {
            var p = picker(m);
            check("milling: picker offers a chance for Create results", p.devChance(), "no chance field");
            p.devSearch("melon_seeds");
            check("milling: picker offers a chance", p.devPick("minecraft:melon_seeds", 1, 50), "not shown");
        });
        inStudio(m -> studio(m).devClickCell(studio(m).devCell("+results"), 0));
        inPicker(m -> {
            var p = picker(m);
            p.devSearch("bone_meal");
            p.devPick("minecraft:bone_meal", 2, 10);
        });
        inStudio(m -> {
            var st = studio(m);
            check("milling: processing time field", st.devSetNumber("processing_time", "99"), "no field");
            JsonArray res = st.devJson().getAsJsonArray("results");
            check("milling: 4 results", res.size() == 4, res.toString());
            check("milling: chance 50% on the edited result", res.get(2).getAsJsonObject().get("chance").getAsDouble() == 0.5
                    && res.get(2).toString().contains("melon_seeds"), res.toString());
            check("milling: new result with count 2 and 10%", res.get(3).toString().contains("bone_meal") && res.get(3).getAsJsonObject().get("count").getAsInt() == 2
                    && Math.abs(res.get(3).getAsJsonObject().get("chance").getAsDouble() - 0.1) < 1e-6, res.toString());
            check("milling: decodes", st.devProblem() == null, st.devProblem());
            shot("studio-8-milling-edited");
            st.devSave();
        });
        afterRecipe(m -> {
            check("milling: saved and reloaded", wb(m).devStatus().startsWith("Saved") && wb(m).devStatus().contains("reloaded"), wb(m).devStatus());
            String live = serverJson(m, MILLING);
            check("milling: live recipe has bone meal, melon seeds and time 99", live.contains("minecraft:bone_meal") && live.contains("minecraft:melon_seeds")
                    && live.contains("\"processing_time\":99"), live);
            wb(m).devRecipeUndo();
        });
        afterRecipe(m -> check("milling: Undo restores Create's recipe", live(m, MILLING) && !serverJson(m, MILLING).contains("bone_meal"), serverJson(m, MILLING)));
    }

    // ---- template ----

    private static void templateSteps() {
        step(m -> press(m, "+ New"));
        when(() -> Minecraft.getInstance().screen instanceof RecipeTemplateScreen t && t.devReady(), m -> {
            var t = templ(m);
            check("template: every serializer listed", t.devTypes().size() >= 10 && t.devTypes().contains("minecraft:stonecutting"), t.devTypes().toString());
            check("template: layout fits", t.devLayoutProblems().isEmpty(), t.devLayoutProblems().toString());
            t.devSearch("stone");
            check("template: pick stonecutting", t.devPickType("minecraft:stonecutting"), t.devTypes().toString());
        });
        when(() -> Minecraft.getInstance().screen instanceof RecipeTemplateScreen t && t.devTemplate() != null, m -> {
            var t = templ(m);
            JsonObject tp = t.devTemplate();
            JsonArray samples = tp.getAsJsonArray("samples");
            check("template: samples and a recipe", samples.size() > 1 && tp.has("recipe") && str(tp, "newId").startsWith("kubejs:workbench/"), tp.toString());
            check("template: pick another sample", t.devPickSample(samples.get(1).getAsString()), samples.toString());
        });
        when(() -> Minecraft.getInstance().screen instanceof RecipeTemplateScreen t && t.devTemplate() != null && t.devTemplate().has("from")
                && t.devTemplate().getAsJsonArray("samples").size() > 1
                && str(t.devTemplate(), "from").equals(t.devTemplate().getAsJsonArray("samples").get(1).getAsString()), m -> {
            var t = templ(m);
            JsonObject tp = t.devTemplate();
            check("template: the picked sample is copied", str(tp, "from").equals(tp.getAsJsonArray("samples").get(1).getAsString()), tp.toString());
            templateId = str(tp, "newId");
            check("template: new id is free", !live(m, ResourceLocation.parse(templateId)), templateId);
            shot("studio-9-template");
            t.devCopy();
        });
        inStudio(m -> {
            var st = studio(m);
            check("template: copy opens in the editor", "minecraft:stonecutting".equals(str(st.devJson(), "type")), st.devJson().toString());
            st.devClickCell(st.devCell("ingredient"), 0);
        });
        inPicker(m -> {
            check("template: pick dirt", pick(m, "minecraft:dirt", 1, 100), "not shown");
        });
        inStudio(m -> studio(m).devClickCell(studio(m).devCell("result"), 0));
        inPicker(m -> {
            check("template: pick 4 coarse dirt", pick(m, "minecraft:coarse_dirt", 4, 100), "not shown");
        });
        inStudio(m -> {
            check("template: edited copy decodes", studio(m).devProblem() == null, studio(m).devProblem());
            studio(m).devSave();
        });
        afterRecipe(m -> {
            ResourceLocation id = ResourceLocation.parse(templateId);
            check("template: new recipe saved and live", wb(m).devStatus().startsWith("Saved") && live(m, id), wb(m).devStatus());
            check("template: dirt -> 4 coarse dirt", server(m, srv -> srv.getRecipeManager().byKey(id).map(h -> h.value().getResultItem(srv.registryAccess()).is(Items.COARSE_DIRT)
                    && h.value().getResultItem(srv.registryAccess()).getCount() == 4 && h.value().getIngredients().get(0).test(new ItemStack(Items.DIRT))).orElse(false)),
                    serverJson(m, id));
            wb(m).devRecipeUndo();
        });
        afterRecipe(m -> check("template: Undo removes the new recipe", !live(m, ResourceLocation.parse(templateId)), "still live"));
    }

    // ---- removal rule, KubeJS ----

    private static void rulesKubeSteps() {
        step(m -> press(m, "Rules"));
        rulesIdle(m -> {
            rules(m).devRule("output", "minecraft:stick");
            rules(m).devPreview();
        });
        when(() -> Minecraft.getInstance().screen instanceof RemovalRulesScreen r && r.devImpact() != null, m -> {
            var r = rules(m);
            stickHits = r.devImpactIds();
            // Oracle: every live recipe whose own result is a stick (the rule also sees secondary outputs).
            List<String> oracle = server(m, srv -> srv.getRecipeManager().getRecipes().stream().filter(h -> {
                try {
                    return h.value().getResultItem(srv.registryAccess()).is(Items.STICK);
                } catch (RuntimeException e) {
                    return false;
                }
            }).map(h -> h.id().toString()).toList());
            check("kube rule: impact has the vanilla stick recipes", stickHits.contains("minecraft:stick") && stickHits.contains("minecraft:stick_from_bamboo_item"), stickHits.toString());
            check("kube rule: impact covers every recipe making sticks", stickHits.containsAll(oracle), oracle + " vs " + stickHits);
            check("kube rule: Save rule", r.devSave(), "greyed out");
        });
        rulesIdle(m -> {
            var r = rules(m);
            check("kube rule: saved and reloaded", r.devStatus().contains("saved") && r.devStatus().contains("reloaded"), r.devStatus());
            String script = readText(m.gameDirectory.toPath().resolve(SCRIPT));
            check("kube rule: script has the event.remove filter", script != null && script.contains("event.remove({ output: \"minecraft:stick\" })"), String.valueOf(script));
            JsonArray file = readArray(m.gameDirectory.toPath().resolve(RULES));
            check("kube rule: rules file holds it", file != null && file.toString().contains("minecraft:stick"), String.valueOf(file));
            List<String> stillLive = stickHits.stream().filter(id -> live(m, ResourceLocation.parse(id))).toList();
            check("kube rule: every listed recipe is gone from the server", stillLive.isEmpty(), stillLive.toString());
            r.devDelete("output", "minecraft:stick");
        });
        rulesIdle(m -> {
            var r = rules(m);
            check("kube rule: delete reloads", r.devStatus().startsWith("Deleted") && r.devStatus().contains("reloaded"), r.devStatus());
            check("kube rule: stick recipe back", live(m, ResourceLocation.parse("minecraft:stick")), "not live");
            check("kube rule: script deleted (no edits, no rules)", readText(m.gameDirectory.toPath().resolve(SCRIPT)) == null, "still there");
            r.onClose();
        });
    }

    // ---- JEI ----

    private static void jeiSteps() {
        step(m -> wb(m).devSelectRecipe(SHAPED.toString()));
        afterRecipe(m -> {
            check("jei: shaped recipe text loaded", wb(m).devRecipeText().trim().startsWith("{"), wb(m).devRecipeState() + ", reply keys " + wb(m).devRecipe().keySet()
                    + ", live on server " + live(m, SHAPED) + ", fixture file " + Files.exists(m.gameDirectory.toPath().resolve(FIXTURES).resolve("studio_shaped.json")));
            wb(m).devOpenStudio();
        });
        inStudio(m -> {
            var st = studio(m);
            check("jei: a JEI category shows the shaped recipe", st.devJeiAvailable(), "not available");
            st.devJei(true);
        });
        // One frame for JEI to place its layout.
        step(m -> {
            var st = studio(m);
            check("jei: JEI layout shown", st.devJeiShown(), "not shown");
            check("jei: layout fits", st.devLayoutProblems().isEmpty(), st.devLayoutProblems().toString());
            shot("studio-10-jei");
            check("jei: clicking JEI's first input slot opens the picker", st.devJeiClick(false, 0), "no slot");
        });
        inPicker(m -> {
            var p = picker(m);
            check("jei: first JEI slot is grid cell 1 (the stick)", p.getTitle().getString().equals("Crafting grid slot 1"), p.getTitle().getString());
            check("jei: pick diamond", pick(m, "minecraft:diamond", 1, 100), "not shown");
        });
        inStudio(m -> {
            var st = studio(m);
            check("jei: edit lands in the JSON", st.devJson().getAsJsonObject("key").toString().contains("minecraft:diamond"), st.devJson().toString());
            check("jei: JEI layout redrawn with the edit", st.devJeiShown(), "not shown");
            shot("studio-11-jei-edited");
            st.devJei(false);
            st.onClose();
        });
    }

    // ---- layout ----

    private static void layoutSteps(int gui, boolean create) {
        step(m -> {
            if (!(m.screen instanceof DataWorkbenchScreen))
                m.screen.onClose();
            m.options.guiScale().set(gui);
            m.resizeDisplay();
        });
        step(m -> {
            var s = wb(m);
            check("GUI " + gui + " applied", (int) m.getWindow().getGuiScale() == gui, "scale " + m.getWindow().getGuiScale());
            s.devTab(2);
            check("GUI " + gui + " Recipes tab fits (Rules, + New, Visual)", s.devLayoutProblems().isEmpty(), s.devLayoutProblems().toString());
            s.devSelectRecipe(create ? MILLING.toString() : SMELT.toString());
        });
        afterRecipe(m -> {
            shot("studio-gui" + gui + "-recipes");
            wb(m).devOpenStudio();
        });
        inStudio(m -> {
            check("GUI " + gui + " editor (row) fits", studio(m).devLayoutProblems().isEmpty(), studio(m).devLayoutProblems().toString());
            shot("studio-gui" + gui + "-row");
            studio(m).devClickCell(studio(m).devCell(create ? "results/1" : "result"), 0);
        });
        inPicker(m -> {
            check("GUI " + gui + " picker fits", picker(m).devLayoutProblems().isEmpty(), picker(m).devLayoutProblems().toString());
            picker(m).devTags(true);
            picker(m).devSearch("planks");
        });
        step(m -> {
            shot("studio-gui" + gui + "-picker");
            picker(m).onClose();
        });
        inStudio(m -> studio(m).onClose());
        step(m -> wb(m).devSelectRecipe(SHAPED.toString()));
        afterRecipe(m -> wb(m).devOpenStudio());
        inStudio(m -> check("GUI " + gui + " editor (grid) fits", studio(m).devLayoutProblems().isEmpty(), studio(m).devLayoutProblems().toString()));
        step(m -> {
            shot("studio-gui" + gui + "-grid");
            studio(m).onClose();
        });
        step(m -> press(m, "+ New"));
        when(() -> Minecraft.getInstance().screen instanceof RecipeTemplateScreen t && t.devReady(), m -> {
            templ(m).devSearch("");
            templ(m).devPickType("minecraft:smelting");
        });
        when(() -> Minecraft.getInstance().screen instanceof RecipeTemplateScreen t && t.devTemplate() != null, m -> {
            check("GUI " + gui + " template screen fits", templ(m).devLayoutProblems().isEmpty(), templ(m).devLayoutProblems().toString());
            shot("studio-gui" + gui + "-template");
            templ(m).onClose();
        });
        step(m -> press(m, "Rules"));
        rulesIdle(m -> {
            rules(m).devRule("output", "minecraft:stick");
            rules(m).devPreview();
        });
        when(() -> Minecraft.getInstance().screen instanceof RemovalRulesScreen r && r.devImpact() != null, m -> {
            check("GUI " + gui + " rules screen fits", rules(m).devLayoutProblems().isEmpty(), rules(m).devLayoutProblems().toString());
            shot("studio-gui" + gui + "-rules");
            rules(m).onClose();
        });
    }

    // ---- helpers ----

    /** Item mode, search the id's path, click it, set count/chance, OK. */
    private static boolean pick(Minecraft m, String id, int count, double chancePercent) {
        var p = picker(m);

        if (p.devTagMode())
            p.devTags(false);

        p.devSearch(id.substring(id.indexOf(':') + 1));
        return p.devPick(id, count, chancePercent);
    }

    /** Presses the workbench button with that label (the real widget). */
    private static void press(Minecraft m, String label) {
        for (var c : wb(m).children())
            if (c instanceof Button b && b.getMessage().getString().equals(label)) {
                b.onPress();
                return;
            }

        check("button " + label + " on the Recipes tab", false, "not found");
    }

    private static DataWorkbenchScreen wb(Minecraft mc) {
        if (!(mc.screen instanceof DataWorkbenchScreen s))
            throw new IllegalStateException("workbench not open: " + mc.screen);
        return s;
    }

    private static RecipeStudioScreen studio(Minecraft mc) {
        return (RecipeStudioScreen) mc.screen;
    }

    private static ItemPickerScreen picker(Minecraft mc) {
        return (ItemPickerScreen) mc.screen;
    }

    private static RecipeTemplateScreen templ(Minecraft mc) {
        return (RecipeTemplateScreen) mc.screen;
    }

    private static RemovalRulesScreen rules(Minecraft mc) {
        return (RemovalRulesScreen) mc.screen;
    }

    private static <T> T server(Minecraft mc, Function<MinecraftServer, T> f) {
        var srv = mc.getSingleplayerServer();
        try {
            return srv.submit(() -> f.apply(srv)).get();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean live(Minecraft mc, ResourceLocation id) {
        return server(mc, srv -> srv.getRecipeManager().byKey(id).isPresent());
    }

    /** The live recipe as JSON on the server ("" when there is none). */
    private static String serverJson(Minecraft mc, ResourceLocation id) {
        return server(mc, srv -> srv.getRecipeManager().byKey(id).flatMap(h -> Recipe.CODEC.encodeStart(srv.registryAccess().createSerializationContext(JsonOps.INSTANCE),
                h.value()).result()).map(JsonElement::toString).orElse(""));
    }

    private static Path worldRecipe(Minecraft mc, ResourceLocation id) {
        return mc.getSingleplayerServer().getWorldPath(LevelResource.DATAPACK_DIR).resolve("foxstweaks-workbench").resolve("data")
                .resolve(id.getNamespace()).resolve("recipe").resolve(id.getPath() + ".json");
    }

    private static void writeFixtures(Minecraft mc) {
        Path dir = mc.gameDirectory.toPath().resolve(FIXTURES);
        try {
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("studio_shaped.json"), """
                    {"type":"minecraft:crafting_shaped","category":"misc","foxcheck_note":"keep me","pattern":["AB","BA"],
                     "key":{"A":{"item":"minecraft:stick"},"B":{"tag":"minecraft:planks"}},
                     "result":{"id":"minecraft:oak_sign","count":1,"components":{"minecraft:custom_name":"\\"Fox sign\\""}}}
                    """, StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("studio_smelt.json"), """
                    {"type":"minecraft:smelting","category":"misc","ingredient":{"item":"minecraft:gravel"},"result":{"id":"minecraft:flint"},
                     "experience":0.1,"cookingtime":200}
                    """, StandardCharsets.UTF_8);
        } catch (IOException e) {
            check("fixtures written", false, e.toString());
        }
    }

    private static void cleanFiles(Minecraft mc) {
        Path game = mc.gameDirectory.toPath();
        for (String rel : List.of(STORE, RULES, SCRIPT, "kubejs/data/foxstweaks_check"))
            delete(game.resolve(rel));
    }

    private static void delete(Path p) {
        if (!Files.exists(p))
            return;
        try (var walk = Files.walk(p)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
        } catch (IOException ignored) {
        }
    }

    private static String readText(Path p) {
        try {
            return Files.readString(p, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private static JsonObject readAbs(Path p) {
        try {
            return JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception e) {
            return null;
        }
    }

    private static JsonObject read(Minecraft mc, String rel) {
        return readAbs(mc.gameDirectory.toPath().resolve(rel));
    }

    private static JsonArray readArray(Path p) {
        try {
            return JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonArray();
        } catch (Exception e) {
            return null;
        }
    }

    private static String str(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : null;
    }

    private static void shot(String name) {
        var mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), msg -> {
        });
    }

    private static void finish(Minecraft mc) {
        log("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));
        cleanFiles(mc);
        DataWorkbenchPrefs.setGuiScale(0);
        try {
            Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-studio-check.txt"), REPORT);
        } catch (IOException ex) {
            LOG.error("Recipe studio check report", ex);
        }
        mc.stop();
    }

    private static void onTick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();
        mc.options.pauseOnLostFocus = false;
        mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0);
        if (!worldRequested && mc.getOverlay() == null && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            worldRequested = true;
            createWorld(mc);
        }
        if (mc.player == null || mc.getSingleplayerServer() == null || index >= STEPS.size() || --wait > 0)
            return;
        Step step = STEPS.get(index);
        if (!step.ready().getAsBoolean() && ++waited < 600)
            return;
        boolean timedOut = waited >= 600;
        if (timedOut)
            check("step " + (index + 1) + " (" + step.where() + ") became ready within 30 s", false, "timed out, screen " + mc.screen
                    + (mc.screen instanceof StudioScreen s ? ", status '" + s.devStatus() + "'" : mc.screen instanceof DataWorkbenchScreen w ? ", status '" + w.devStatus() + "' waiting " + w.devWaiting() + ", " + w.devRecipeState() : ""));
        waited = 0;
        wait = 15;
        index++;
        if (timedOut)
            return;
        try {
            step.run().accept(mc);
        } catch (Throwable t) {
            check("step " + index + " no exception", false, t.toString());
            LOG.error("Recipe studio check crashed", t);
            index = STEPS.size();
            finish(mc);
        }
    }

    private static void check(String name, boolean ok, String why) {
        if (!ok)
            failures++;
        log((ok ? "PASS " : "FAIL ") + name + (ok ? "" : ": " + why));
    }

    private static void log(String s) {
        REPORT.add(s);
        LOG.info("Recipe studio check: {}", s);
    }

    private static void createWorld(Minecraft mc) {
        delete(mc.gameDirectory.toPath().resolve("saves").resolve(WORLD));
        var settings = new LevelSettings(WORLD, GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(WORLD, settings, new WorldOptions(0L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                new TitleScreen());
    }

    private RecipeStudioCheck() {
    }
}
