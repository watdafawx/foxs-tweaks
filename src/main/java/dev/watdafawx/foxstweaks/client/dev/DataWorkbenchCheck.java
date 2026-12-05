package dev.watdafawx.foxstweaks.client.dev;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.client.DataWorkbenchPrefs;
import dev.watdafawx.foxstweaks.client.DataWorkbenchScreen;
import dev.watdafawx.foxstweaks.client.HologramEditorScale;
import dev.watdafawx.foxstweaks.client.FoxsTweaksKeys;
import net.darkhax.botanypots.common.impl.block.entity.AbstractBotanyPotBlockEntity;
import net.darkhax.botanypots.common.impl.block.entity.BotanyPotBlockEntity;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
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
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Dev-only end-to-end check of the Data Workbench ({@code datawb/*}, {@code client/DataWorkbenchScreen}). Run by
 * {@code build.bat runDataWorkbenchCheck} on rig (game dir {@code run-datawb/}; Botany Pots, Bookshelf and Prickle in its
 * mods/, KubeJS + Rhino + Architectury to cover the default output).
 *
 * <p>Flat creative world, a Botany Pots pot. Cobweb has no crop: the check opens the workbench with the real key, adds a
 * crop through the editor (grow time, item drops), proves the file on disk, the server and client recipe managers and a
 * real pot that now grows it to harvest. Then a bad block is refused, the file is deleted (pot loses the crop), saved to
 * the world target instead, the bundled wheat crop is overridden and restored, the key works over an inventory, the
 * client command opens it, and the layout fits at GUI 2/3/4 on 1920x1080. Writes
 * {@code foxstweaks-datawb-check.txt} and screenshots, then quits.
 */
public final class DataWorkbenchCheck {
    private static final Logger LOG = LogUtils.getLogger();
    private static final ResourceLocation COBWEB_CROP = ResourceLocation.parse("foxstweaks:workbench/crop/minecraft/cobweb");
    private static final ResourceLocation POPPY_CROP = ResourceLocation.parse("foxstweaks:workbench/crop/minecraft/poppy");
    private static final ResourceLocation DANDELION_CROP = ResourceLocation.parse("foxstweaks:workbench/crop/minecraft/dandelion");
    private static final ResourceLocation WHEAT_CROP = ResourceLocation.parse("botanypots:minecraft/crop/wheat");
    private static final List<String> REPORT = new ArrayList<>();
    private static final List<Step> STEPS = new ArrayList<>();
    private static final String WORLD = "foxstweaks-datawb-check";
    private static int failures;
    private static boolean worldRequested;
    private static int index;
    private static int wait = 80;
    private static int waited;
    private static BlockPos pot;
    private static String defaultTarget;
    private static String torchOriginal;
    private static final ResourceLocation TORCH = ResourceLocation.parse("minecraft:torch");
    private static final ResourceLocation NEW_RECIPE = ResourceLocation.parse("kubejs:workbench_check_flint");
    private static final ResourceLocation DP_RECIPE = ResourceLocation.parse("foxstweaks:workbench_check_flint");
    private static final String STORE = "kubejs/config/foxstweaks-workbench-recipes.json";
    private static final String SCRIPT = "kubejs/server_scripts/foxstweaks_workbench.js";
    private static final String FIXTURE = "kubejs/server_scripts/foxstweaks_check_fixture.js";
    /** Broken recipe fixtures: a 1.20 result, an item from a mod that is not there, a typo. */
    private static final String BROKEN_DIR = "kubejs/data/foxstweaks_check";
    private static final ResourceLocation B_OLD = ResourceLocation.parse("foxstweaks_check:old_result");
    private static final ResourceLocation B_MOD = ResourceLocation.parse("foxstweaks_check:no_mod");
    private static final ResourceLocation B_TYPO = ResourceLocation.parse("foxstweaks_check:typo");
    private static final String GRAVEL_FLINT = """
            {"type":"minecraft:crafting_shapeless","category":"misc","ingredients":[{"item":"minecraft:gravel"},{"item":"minecraft:gravel"}],"result":{"id":"minecraft:flint","count":COUNT}}""";

    private record Step(BooleanSupplier ready, Consumer<Minecraft> run) {
    }

    private static void step(Consumer<Minecraft> run) {
        STEPS.add(new Step(() -> true, run));
    }

    /** Runs once the workbench has answered (not waiting for a reply). */
    private static void afterList(Consumer<Minecraft> run) {
        STEPS.add(new Step(() -> Minecraft.getInstance().screen instanceof DataWorkbenchScreen s && s.devRecipeList() != null, run));
    }

    /** The selected recipe's detail has arrived, nothing is pending, and the list (refreshed after a save) is back. */
    private static void afterRecipe(Consumer<Minecraft> run) {
        STEPS.add(new Step(() -> Minecraft.getInstance().screen instanceof DataWorkbenchScreen s && s.devRecipe() != null && !s.devWaiting()
                && s.devRecipeList() != null, run));
    }

    private static java.util.Map<String, String> rows(DataWorkbenchScreen s) {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>();
        for (JsonElement e : s.devRecipeList().getAsJsonArray("rows"))
            out.put(str(e.getAsJsonObject(), "id"), str(e.getAsJsonObject(), "origin"));
        return out;
    }

    private static String readText(Path p) {
        try {
            return Files.readString(p, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    /** The Missing list is in and no fix is pending. */
    private static void afterMissing(Consumer<Minecraft> run) {
        STEPS.add(new Step(() -> Minecraft.getInstance().screen instanceof DataWorkbenchScreen s && s.devMissing() != null && !s.devWaiting(), run));
    }

    /** The Broken list is in and nothing is pending. */
    private static void afterBroken(Consumer<Minecraft> run) {
        STEPS.add(new Step(() -> Minecraft.getInstance().screen instanceof DataWorkbenchScreen s && s.devBroken() != null && !s.devWaiting(), run));
    }

    /** The Broken detail pane is in (and drawn once, see the 15-tick step gap). */
    private static void afterBrokenDetail(Consumer<Minecraft> run) {
        STEPS.add(new Step(() -> Minecraft.getInstance().screen instanceof DataWorkbenchScreen s && s.devBroken() != null && s.devBrokenDetail() != null
                && !s.devWaiting(), run));
    }

    private static boolean hasFix(JsonObject detail, String kind) {
        if (detail == null || !detail.has("fixes"))
            return false;
        for (JsonElement e : detail.getAsJsonArray("fixes"))
            if (kind.equals(str(e.getAsJsonObject(), "kind")))
                return true;
        return false;
    }

    private static String row(DataWorkbenchScreen s, ResourceLocation id, String key) {
        for (JsonElement e : s.devBroken().getAsJsonArray("rows"))
            if (id.toString().equals(str(e.getAsJsonObject(), "id")))
                return str(e.getAsJsonObject(), key);
        return null;
    }

    private static void afterReply(Consumer<Minecraft> run) {
        STEPS.add(new Step(() -> Minecraft.getInstance().screen instanceof DataWorkbenchScreen s && s.devData() != null && !s.devWaiting(), run));
    }

    public static void install() {
        boolean kubejs = ModList.get().isLoaded("kubejs");
        defaultTarget = kubejs ? "kubejs" : ModList.get().isLoaded("openloader") ? "openloader" : ModList.get().isLoaded("paxi") ? "paxi" : "world";
        cleanFiles(Minecraft.getInstance());
        writeFixture(Minecraft.getInstance());
        // The workbench's own scale is a client file that outlives a run: start (and end) on "follow the game".
        DataWorkbenchPrefs.setGuiScale(0);
        // The movement tutorial toast sits over the top-right corner, where the Scale button is.
        Minecraft.getInstance().getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);

        step(mc -> {
            server(mc, p -> {
                p.setGameMode(GameType.CREATIVE);
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COBWEB));
                pot = p.blockPosition().offset(2, 0, 0);
                p.serverLevel().setBlockAndUpdate(pot, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("botanypots:terracotta_botany_pot")).defaultBlockState());
            });
        });
        // The held item reaches the client a tick or two later, so the key is pressed in its own step.
        step(mc -> press(FoxsTweaksKeys.OPEN_DATA_WORKBENCH));
        afterReply(mc -> {
            var s = wb(mc);
            var d = s.devData();
            check("key opens the workbench with the held item", "minecraft:cobweb".equals(str(d, "item")), String.valueOf(d.get("item")));
            check("player may edit (op in single player)", d.get("permitted").getAsBoolean(), d.toString());
            check("default output is " + defaultTarget, defaultTarget.equals(str(d, "defaultTarget")) && defaultTarget.equals(s.devTarget()),
                    str(d, "defaultTarget") + " / " + s.devTarget());
            check("targets list World", d.getAsJsonArray("targets").toString().contains("\"world\""), d.getAsJsonArray("targets").toString());
            check("item tags listed", d.getAsJsonArray("tags").size() > 0 || d.has("tags"), "no tags key");
            check("block tags listed (cobweb is a block item)", d.has("blockTags"), "no blockTags");
            check("recipes making/using counted", d.has("recipesUsingCount") && d.has("recipesMakingCount"), "missing counts");
            var b = d.getAsJsonObject("botany");
            check("botany section present", b != null && !b.has("error"), String.valueOf(b));
            check("cobweb has no crop yet", b != null && b.getAsJsonArray("crops").isEmpty(), String.valueOf(b));
            check("suggestion uses the cobweb block", b != null && b.has("suggestion") && "minecraft:cobweb".equals(str(b.getAsJsonObject("suggestion"), "block")),
                    String.valueOf(b == null ? null : b.get("suggestion")));
            check("soil tags offered", b != null && b.getAsJsonArray("soilTags").toString().contains("botanypots:soil/dirt"), String.valueOf(b == null ? null : b.get("soilTags")));
            check("new crop id is ours", COBWEB_CROP.toString().equals(s.devWriteId()), s.devWriteId());
            shot("datawb-1-inspect");
            s.devTab(1);
        });
        step(mc -> {
            var s = wb(mc);
            shot("datawb-2-crop");
            s.devSetGrow("5");
            s.devSetDrops("minecraft:string", 2, 0.5);
            JsonObject recipe = s.devBuildRecipe();
            check("editor builds block_derived_crop", recipe != null && "botanypots:block_derived_crop".equals(str(recipe, "type")), String.valueOf(recipe));
            check("grow 5 s = 100 ticks", recipe != null && recipe.get("grow_time").getAsInt() == 100, String.valueOf(recipe));
            check("drops list written", recipe != null && recipe.toString().contains("minecraft:string") && recipe.toString().contains("botanypots:items"), String.valueOf(recipe));
            check("input is the seed item", recipe != null && recipe.toString().contains("\"item\":\"minecraft:cobweb\""), String.valueOf(recipe));
            shot("datawb-3-edited");
            s.devSave();
        });
        afterReply(mc -> {
            var s = wb(mc);
            check("save reports success", s.devStatus().contains("and reloaded"), s.devStatus());
            check("crop now listed by the server", cropIds(s).contains(COBWEB_CROP.toString()), cropIds(s).toString());
            Path file = file(mc, defaultTarget, COBWEB_CROP);
            check("file written to the " + defaultTarget + " output", Files.isRegularFile(file), file.toString());
            JsonObject onDisk = read(file);
            check("file has grow_time 100", onDisk != null && onDisk.get("grow_time").getAsInt() == 100, String.valueOf(onDisk));
            if (!"kubejs".equals(defaultTarget))
                check("pack.mcmeta created", Files.isRegularFile(file(mc, defaultTarget, null)), file(mc, defaultTarget, null).toString());
            check("client got the recipe on reload", mc.getConnection().getRecipeManager().byKey(COBWEB_CROP).isPresent(), "client recipe manager lacks it");
            shot("datawb-4-saved");
            server(mc, p -> {
                if (p.serverLevel().getBlockEntity(pot) instanceof AbstractBotanyPotBlockEntity be) {
                    be.setSoilItem(new ItemStack(Items.DIRT));
                    be.setSeed(new ItemStack(Items.COBWEB));
                }
            });
        });
        step(mc -> serverCheck(mc, "pot accepts the cobweb crop", p -> potCrop(p) != null));
        for (int i = 0; i < 10; i++)
            step(mc -> { });
        step(mc -> {
            serverCheck(mc, "pot grew the cobweb to harvest (5 s crop)", p ->
                    p.serverLevel().getBlockEntity(pot) instanceof BotanyPotBlockEntity be && be.canHarvest());
            var s = wb(mc);
            s.devSetBlock("minecraft:not_a_block");
            s.devSave();
        });
        afterReply(mc -> {
            var s = wb(mc);
            check("bad block refused", s.devStatus().startsWith("Not saved"), s.devStatus());
            JsonObject onDisk = read(file(mc, defaultTarget, COBWEB_CROP));
            check("refused save left the file alone", onDisk != null && "minecraft:cobweb".equals(str(onDisk, "block")), String.valueOf(onDisk));
            s.devSetBlock("minecraft:cobweb");
            s.devDelete();
        });
        afterReply(mc -> {
            var s = wb(mc);
            check("delete reports success", s.devStatus().startsWith("Deleted"), s.devStatus());
            check("file gone", !Files.exists(file(mc, defaultTarget, COBWEB_CROP)), "still there");
            check("crop gone from the server", !cropIds(s).contains(COBWEB_CROP.toString()), cropIds(s).toString());
            serverCheck(mc, "pot lost the crop after reload", p -> potCrop(p) == null);
            check("World output selectable", s.devSetTarget("world"), "no world target");
            s.devSave();
        });
        afterReply(mc -> {
            var s = wb(mc);
            check("world save reports success", s.devStatus().contains("and reloaded"), s.devStatus());
            check("world datapack file written", Files.isRegularFile(file(mc, "world", COBWEB_CROP)), file(mc, "world", COBWEB_CROP).toString());
            check("world pack.mcmeta written", Files.isRegularFile(file(mc, "world", null)), file(mc, "world", null).toString());
            check("new world pack got enabled by the reload", mc.getSingleplayerServer().getPackRepository().getSelectedIds().contains("file/foxstweaks-workbench"),
                    mc.getSingleplayerServer().getPackRepository().getSelectedIds().toString());
            check("crop back from the world pack", cropIds(s).contains(COBWEB_CROP.toString()), cropIds(s).toString());
            s.devDelete();
        });
        afterReply(mc -> {
            var s = wb(mc);
            check("world file deleted", !Files.exists(file(mc, "world", COBWEB_CROP)), "still there");
            s.devSetTarget(defaultTarget);
            s.devInspect("minecraft:wheat_seeds");
        });
        afterReply(mc -> {
            var s = wb(mc);
            check("typed item inspected", "minecraft:wheat_seeds".equals(str(s.devData(), "item")), str(s.devData(), "item"));
            check("bundled wheat crop found", cropIds(s).contains(WHEAT_CROP.toString()), cropIds(s).toString());
            check("editing the existing crop id (override)", WHEAT_CROP.toString().equals(s.devWriteId()), s.devWriteId());
            // Wheat drops are a botanypots:block_state loot provider, not a plain list: the editor keeps them as they are.
            check("existing loot drops kept", s.devBuildRecipe() != null && s.devBuildRecipe().has("drops"), String.valueOf(s.devBuildRecipe()));
            s.devSetGrow("10");
            s.devSave();
        });
        afterReply(mc -> {
            var s = wb(mc);
            check("override saved", s.devStatus().contains("and reloaded"), s.devStatus());
            check("override file at the mod's recipe path", Files.isRegularFile(file(mc, defaultTarget, WHEAT_CROP)), file(mc, defaultTarget, WHEAT_CROP).toString());
            check("server wheat crop now 200 ticks", growTime(s, WHEAT_CROP) == 200, "grow " + growTime(s, WHEAT_CROP));
            shot("datawb-5-override");
            s.devDelete();
        });
        afterReply(mc -> {
            var s = wb(mc);
            check("override deleted -> bundled wheat back (default 1200)", growTime(s, WHEAT_CROP) == 1200, "grow " + growTime(s, WHEAT_CROP));
            s.devTab(0);
            s.onClose();
            // Creative swaps InventoryScreen for its own screen, so the survival inventory needs survival mode.
            server(mc, p -> {
                p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                p.setGameMode(GameType.SURVIVAL);
            });
        });
        // Wait for the game mode packet before opening the survival inventory.
        STEPS.add(new Step(() -> Minecraft.getInstance().gameMode != null && Minecraft.getInstance().gameMode.getPlayerMode() == GameType.SURVIVAL,
                mc -> mc.setScreen(new InventoryScreen(mc.player))));
        step(mc -> {
            check("inventory open", mc.screen instanceof InventoryScreen, String.valueOf(mc.screen));
            if (!(mc.screen instanceof InventoryScreen inv))
                return;
            var slot = inv.getMenu().slots.get(36); // hotbar 0
            mc.player.getInventory().setItem(0, new ItemStack(Items.WHEAT_SEEDS));
            inv.hoveredSlot = slot;
            var key = FoxsTweaksKeys.OPEN_DATA_WORKBENCH.getKey().getValue();
            NeoForge.EVENT_BUS.post(new ScreenEvent.KeyPressed.Pre(inv, key, 0, 0));
        });
        afterReply(mc -> {
            var s = wb(mc);
            check("key over an inventory opens the hovered item", "minecraft:wheat_seeds".equals(str(s.devData(), "item")), str(s.devData(), "item"));
            s.onClose();
            check("closing returns to the inventory", mc.screen instanceof InventoryScreen, String.valueOf(mc.screen));
            mc.setScreen(null);
            server(mc, p -> p.setGameMode(GameType.CREATIVE));
        });
        step(mc -> mc.player.connection.sendCommand("foxstweaks workbench minecraft:melon_seeds"));
        afterReply(mc -> {
            var s = wb(mc);
            check("client command opens the typed item", "minecraft:melon_seeds".equals(str(s.devData(), "item")), str(s.devData(), "item"));
            try {
                mc.getWindow().setWindowed(1920, 1080);
            } catch (Throwable ignored) {
            }
        });
        // ---- recipes (a fixture script changes torch, removes ladder, adds kubejs:dirt_diamond) ----
        step(mc -> {
            var s = wb(mc);
            s.devTab(2);
            s.devRecipeMode("changed", "");
        });
        afterList(mc -> {
            var rows = rows(wb(mc));
            check("Changed lists the torch the script edited", "changed".equals(rows.get("minecraft:torch")), String.valueOf(rows.get("minecraft:torch")));
            check("Changed does not list an untouched recipe", !rows.containsKey("minecraft:stick"), "stick listed");
            wb(mc).devRecipeMode("added", "dirt_diamond");
        });
        afterList(mc -> {
            var rows = rows(wb(mc));
            check("Added lists the script's new recipe", "added".equals(rows.get("kubejs:dirt_diamond")), rows.toString());
            wb(mc).devRecipeMode("removed", "ladder");
        });
        afterList(mc -> {
            var rows = rows(wb(mc));
            check("Removed lists the ladder the script removed", "removed".equals(rows.get("minecraft:ladder")), rows.toString());
            wb(mc).devRecipeMode("item", "");
        });
        afterList(mc -> {
            var list = wb(mc).devRecipeList();
            boolean makes = false;
            for (JsonElement e : list.getAsJsonArray("rows"))
                makes |= "makes".equals(str(e.getAsJsonObject(), "role"));
            check("Item mode lists recipes making melon seeds", makes, list.toString());
            wb(mc).devSelectRecipe("minecraft:torch");
        });
        afterRecipe(mc -> {
            var s = wb(mc);
            var d = s.devRecipe();
            check("torch detail says changed", "changed".equals(str(d, "origin")), str(d, "origin"));
            check("torch live JSON has the script's blaze rod", str(d, "live") != null && str(d, "live").contains("minecraft:blaze_rod"), str(d, "live"));
            // NeoForge ships the torch with the c:rods/wooden tag, which KubeJS replaceInput matches through minecraft:stick.
            check("torch file JSON still has the wooden rod tag", str(d, "original") != null && str(d, "original").contains("c:rods/wooden"), str(d, "original"));
            check("script hit points at the fixture line", d.getAsJsonArray("scripts").toString().contains(FIXTURE + "\",\"line\":2"), d.getAsJsonArray("scripts").toString());
            check("editor starts on the live JSON", s.devRecipeText().contains("minecraft:blaze_rod"), s.devRecipeText());
            torchOriginal = str(d, "original");
            check("recipe output defaults to " + defaultTarget, s.devSetRecipeTarget(defaultTarget), "no target");
            s.devSetRecipeId(NEW_RECIPE.toString());
            s.devSetRecipeText(GRAVEL_FLINT.replace("COUNT", "3"));
            s.devRecipeSave();
        });
        afterRecipe(mc -> {
            var s = wb(mc);
            check("new recipe saved", s.devStatus().startsWith("Saved"), s.devStatus());
            var store = read(mc.gameDirectory.toPath().resolve(STORE));
            check("KubeJS store holds the new recipe", store != null && store.has(NEW_RECIPE.toString()), String.valueOf(store));
            String js = readText(mc.gameDirectory.toPath().resolve(SCRIPT));
            check("generated script runs last and adds it", js != null && js.startsWith("// priority: -1000") && js.contains("event.custom(") && js.contains(NEW_RECIPE.toString()), String.valueOf(js));
            serverCheck(mc, "server has the new recipe (3 flint)", p -> p.server.getRecipeManager().byKey(NEW_RECIPE)
                    .map(h -> h.value().getResultItem(p.registryAccess()).getCount() == 3).orElse(false));
            check("client has the new recipe", mc.getConnection().getRecipeManager().byKey(NEW_RECIPE).isPresent(), "missing");
            s.devSetRecipeId("minecraft:torch");
            s.devSetRecipeText(torchOriginal);
            s.devRecipeSave();
        });
        afterRecipe(mc -> {
            var d = wb(mc).devRecipe();
            check("torch override beats the pack's script (rod tag again)", str(d, "live") != null && str(d, "live").contains("c:rods/wooden")
                    && !str(d, "live").contains("blaze_rod"), str(d, "live"));
            check("torch now matches its file", "file".equals(str(d, "origin")), str(d, "origin"));
            check("torch detail lists the KubeJS edit", d.getAsJsonArray("edits").toString().contains("kubejs"), d.getAsJsonArray("edits").toString());
            wb(mc).devRecipeRemove();
        });
        afterRecipe(mc -> {
            serverCheck(mc, "Remove takes the torch out of the game", p -> p.server.getRecipeManager().byKey(TORCH).isEmpty());
            var store = read(mc.gameDirectory.toPath().resolve(STORE));
            check("store marks the torch removed", store != null && store.has("minecraft:torch") && store.getAsJsonObject("minecraft:torch").has("remove"), String.valueOf(store));
            wb(mc).devRecipeUndo();
        });
        afterRecipe(mc -> {
            var d = wb(mc).devRecipe();
            serverCheck(mc, "Undo brings the torch back", p -> p.server.getRecipeManager().byKey(TORCH).isPresent());
            check("after Undo the pack's script applies again", str(d, "live") != null && str(d, "live").contains("blaze_rod"), str(d, "live"));
            var store = read(mc.gameDirectory.toPath().resolve(STORE));
            check("store no longer holds the torch", store != null && !store.has("minecraft:torch"), String.valueOf(store));
            var s = wb(mc);
            check("World output offered for recipes", s.devSetRecipeTarget("world"), "no world target");
            s.devSetRecipeId(DP_RECIPE.toString());
            s.devSetRecipeText(GRAVEL_FLINT.replace("COUNT", "2"));
            s.devRecipeSave();
        });
        afterRecipe(mc -> {
            check("datapack recipe file written", Files.isRegularFile(file(mc, "world", DP_RECIPE)), file(mc, "world", DP_RECIPE).toString());
            serverCheck(mc, "server has the datapack recipe", p -> p.server.getRecipeManager().byKey(DP_RECIPE).isPresent());
            wb(mc).devRecipeRemove();
        });
        afterRecipe(mc -> {
            var f = read(file(mc, "world", DP_RECIPE));
            check("datapack removal is a false-condition file", f != null && f.has("neoforge:conditions") && !f.has("type"), String.valueOf(f));
            serverCheck(mc, "datapack removal takes it out", p -> p.server.getRecipeManager().byKey(DP_RECIPE).isEmpty());
            check("detail calls it disabled", "disabled".equals(str(wb(mc).devRecipe(), "origin")), str(wb(mc).devRecipe(), "origin"));
            wb(mc).devRecipeUndo();
        });
        afterRecipe(mc -> {
            check("datapack Undo deletes the file", !Files.exists(file(mc, "world", DP_RECIPE)), "still there");
            var s = wb(mc);
            s.devSetRecipeTarget(defaultTarget);
            s.devSetRecipeId("kubejs:workbench_bad");
            s.devSetRecipeText("{\"type\":\"minecraft:crafting_shapeless\",\"ingredients\":[],\"result\":{\"id\":\"minecraft:stone\"}}");
            s.devRecipeSave();
        });
        afterRecipe(mc -> {
            var s = wb(mc);
            check("an invalid recipe is refused", s.devStatus().startsWith("Not saved"), s.devStatus());
            var store = read(mc.gameDirectory.toPath().resolve(STORE));
            check("refused recipe not stored", store == null || !store.has("kubejs:workbench_bad"), String.valueOf(store));
            check("refused text kept in the editor", s.devRecipeText().contains("\"ingredients\":[]"), s.devRecipeText());
            s.devSetRecipeText("{ not json");
            s.devRecipeSave();
            check("text that is not JSON is caught before sending", s.devStatus().startsWith("Not JSON") && !s.devWaiting(), s.devStatus());
            s.devSetRecipeId(NEW_RECIPE.toString());
            s.devRecipeUndo();
        });
        afterRecipe(mc -> {
            serverCheck(mc, "Undo removes the new recipe", p -> p.server.getRecipeManager().byKey(NEW_RECIPE).isEmpty());
            check("empty store deletes the generated script", !Files.exists(mc.gameDirectory.toPath().resolve(SCRIPT)), "script still there");
            wb(mc).devSelectRecipe("minecraft:torch");
        });
        afterRecipe(mc -> {
            var s = wb(mc);
            s.devNewRecipe();
            check("+ New starts a template making the item", s.devRecipeText().contains("minecraft:melon_seeds"), s.devRecipeText());
            s.devSelectRecipe("minecraft:torch");
        });
        afterRecipe(mc -> wb(mc).devTab(3));
        // Missing tab: the fixture script removed Botany Pots' own poppy and dandelion crops.
        afterMissing(mc -> {
            var s = wb(mc);
            var ids = s.devMissingIds();
            check("missing list has poppy and dandelion", ids.contains("minecraft:poppy") && ids.contains("minecraft:dandelion"), ids.toString());
            check("wheat seeds are not missing", !ids.contains("minecraft:wheat_seeds"), ids.toString());
            check("saplings hidden by default", ids.stream().noneMatch(i -> i.endsWith("_sapling")), ids.toString());
            s.devMissingSaplings(true);
            check("Saplings: on shows at least as many", s.devMissingIds().size() >= ids.size(), s.devMissingIds().size() + " < " + ids.size());
            s.devMissingSaplings(false);
            check("missing reply carries total and permission", s.devMissing().get("total").getAsInt() >= ids.size() && s.devMissing().get("permitted").getAsBoolean(),
                    s.devMissing().toString().substring(0, Math.min(300, s.devMissing().toString().length())));
            check("Fix all counts the list", ("Fix all (" + ids.size() + ")").equals(s.devFixAllLabel()), s.devFixAllLabel());
            shot("datawb-missing-1");
            check("Edit on poppy clicks", s.devMissingClick("minecraft:poppy", false), "row not found");
        });
        afterReply(mc -> {
            var s = wb(mc);
            var d = s.devData();
            check("Edit opens poppy", "minecraft:poppy".equals(str(d, "item")), String.valueOf(d.get("item")));
            var b = d.getAsJsonObject("botany");
            check("poppy has no crop now", b != null && b.getAsJsonArray("crops").isEmpty(), String.valueOf(b));
            check("poppy suggestion is Botany Pots' generator (block poppy)", b != null && b.has("suggestion")
                    && "minecraft:poppy".equals(str(b.getAsJsonObject("suggestion"), "block")), String.valueOf(b == null ? null : b.get("suggestion")));
            check("Edit lands on the crop tab with our id", POPPY_CROP.toString().equals(s.devWriteId()), s.devWriteId());
            shot("datawb-missing-2-edit");
            s.devTab(3);
            check("Fix on poppy clicks", s.devMissingClick("minecraft:poppy", true), "row not found");
            check("Fix waits for the server", s.devWaiting(), "not waiting");
        });
        afterMissing(mc -> {
            var s = wb(mc);
            check("Fix reports one crop added", s.devStatus().startsWith("Added 1 crop"), s.devStatus());
            serverCheck(mc, "server has the poppy crop", p -> p.server.getRecipeManager().byKey(POPPY_CROP).isPresent());
            check("poppy crop file in " + defaultTarget, Files.isRegularFile(file(mc, defaultTarget, POPPY_CROP)), file(mc, defaultTarget, POPPY_CROP).toString());
            var ids = s.devMissingIds();
            check("poppy gone from the list", !ids.contains("minecraft:poppy"), ids.toString());
            check("dandelion still listed", ids.contains("minecraft:dandelion"), ids.toString());
            s.devMissingQuery("dandelion");
            check("search narrows to dandelion", s.devMissingIds().equals(List.of("minecraft:dandelion")), s.devMissingIds().toString());
            s.devMissingFixAll();
            check("first Fix all press only arms", !s.devWaiting() && String.valueOf(s.devFixAllLabel()).startsWith("Confirm"), s.devFixAllLabel());
            shot("datawb-missing-3-confirm");
            s.devMissingFixAll();
            check("second press sends", s.devWaiting(), "not waiting");
        });
        afterMissing(mc -> {
            var s = wb(mc);
            check("Fix all reports one crop added", s.devStatus().startsWith("Added 1 crop"), s.devStatus());
            serverCheck(mc, "server has the dandelion crop", p -> p.server.getRecipeManager().byKey(DANDELION_CROP).isPresent());
            check("dandelion gone (search still applied)", s.devMissingIds().isEmpty(), s.devMissingIds().toString());
            s.devMissingQuery("");
            check("no poppy or dandelion left", !s.devMissingIds().contains("minecraft:poppy") && !s.devMissingIds().contains("minecraft:dandelion"),
                    s.devMissingIds().toString());
            shot("datawb-missing-4-fixed");
            s.devTab(4);
        });
        // Broken tab: three fixture files that fail to load.
        afterBroken(mc -> {
            var s = wb(mc);
            var ids = s.devBrokenIds();
            check("broken list has the three fixtures", ids.containsAll(List.of(B_OLD.toString(), B_MOD.toString(), B_TYPO.toString())), ids.toString());
            check("Bookshelf-gated compat crops are not listed", ids.stream().noneMatch(i -> i.startsWith("botanypots:biomeswevegone/")), ids.toString());
            check("list sorted by full id", ids.equals(ids.stream().sorted().toList()), ids.toString());
            check("1.20 result row says No key id", String.valueOf(row(s, B_OLD, "error")).contains("No key id"), row(s, B_OLD, "error"));
            check("1.20 result best fix is repair", "repair".equals(row(s, B_OLD, "fix")), row(s, B_OLD, "fix"));
            check("unknown mod best fix is the mod guard", "mod".equals(row(s, B_MOD, "fix")), row(s, B_MOD, "fix"));
            check("typo best fix is repair", "repair".equals(row(s, B_TYPO, "fix")), row(s, B_TYPO, "fix"));
            check("row has a source", row(s, B_OLD, "source") != null && !row(s, B_OLD, "source").isEmpty(),
                    row(s, B_OLD, "source"));
            s.devBrokenQuery("foxstweaks_check");
            check("search narrows to the fixtures", s.devBrokenIds().size() == 3, s.devBrokenIds().toString());
            check("Fix all counts the list", "Fix all (3)".equals(s.devBrokenFixAllLabel()), s.devBrokenFixAllLabel());
            check("hover typo row", s.devHoverBroken(B_TYPO.toString()), "row not found");
        });
        step(mc -> { });
        step(mc -> {
            shot("datawb-broken-1-hover");
            DataWorkbenchScreen.devHover(-1, -1);
            check("select typo row", wb(mc).devBrokenSelect(B_TYPO.toString()), "row not found");
        });
        afterBrokenDetail(mc -> {
            var s = wb(mc);
            var d = s.devBrokenDetail();
            check("detail is the typo", B_TYPO.toString().equals(str(d, "id")), String.valueOf(d.get("id")));
            check("typo offers repair and disable", hasFix(d, "repair") && hasFix(d, "disable"), String.valueOf(d.get("fixes")));
            String repair = "";
            for (JsonElement e : d.getAsJsonArray("fixes"))
                if ("repair".equals(str(e.getAsJsonObject(), "kind")))
                    repair = e.getAsJsonObject().get("json").isJsonPrimitive() ? e.getAsJsonObject().get("json").getAsString()
                            : e.getAsJsonObject().get("json").toString();
            check("repair swaps diamnod for diamond", repair.contains("\"minecraft:diamond\"") && !repair.contains("diamnod"), repair);
            shot("datawb-broken-2-detail");
            check("Apply repair clicks", s.devBrokenApply("repair"), "box not found");
            check("Apply waits for the server", s.devWaiting(), "not waiting");
        });
        afterBroken(mc -> {
            var s = wb(mc);
            check("Apply reports the fix and the reload", s.devStatus().startsWith("Fixed ") && s.devStatus().contains("reloaded"), s.devStatus());
            serverCheck(mc, "server loads the repaired typo recipe", p -> p.server.getRecipeManager().byKey(B_TYPO).isPresent());
            check("typo gone from the list", !s.devBrokenIds().contains(B_TYPO.toString()), s.devBrokenIds().toString());
            check("fix written over the broken file", String.valueOf(readText(file(mc, "kubejs", B_TYPO))).contains("minecraft:diamond\""),
                    String.valueOf(readText(file(mc, "kubejs", B_TYPO))));
            check("original kept as .bak", Files.isRegularFile(file(mc, "kubejs", B_TYPO).resolveSibling("typo.json.bak")), "no .bak");
            // Auto reload off: the next fix is written but not applied.
            s.devAutoReload(false);
            check("row Fix on old result clicks", s.devBrokenRowFix(B_OLD.toString()), "row not found");
        });
        afterBroken(mc -> {
            var s = wb(mc);
            check("no-reload fix says run /reload", s.devStatus().contains("not reloaded yet"), s.devStatus());
            check("unreloaded flag set", s.devUnreloaded(), "false");
            check("Reload button marked", "Reload*".equals(s.devReloadLabel()), s.devReloadLabel());
            serverCheck(mc, "old result not live before the reload", p -> p.server.getRecipeManager().byKey(B_OLD).isEmpty());
            check("old result fix written as id format", String.valueOf(readText(file(mc, "kubejs", B_OLD))).contains("\"id\""),
                    String.valueOf(readText(file(mc, "kubejs", B_OLD))));
            shot("datawb-broken-3-unreloaded");
            s.devReloadNow();
            check("Reload now waits", s.devWaiting(), "not waiting");
        });
        step(mc -> { });
        afterBroken(mc -> {
            var s = wb(mc);
            check("after Reload the flag clears", !s.devUnreloaded(), "still unreloaded");
            check("Reload label back to plain", "Reload".equals(s.devReloadLabel()), s.devReloadLabel());
            serverCheck(mc, "old result live after Reload (3 flint)", p -> p.server.getRecipeManager().byKey(B_OLD)
                    .map(h -> h.value().getResultItem(p.server.registryAccess()).getCount() == 3).orElse(false));
            check("old result gone from the list", !s.devBrokenIds().contains(B_OLD.toString()), s.devBrokenIds().toString());
            s.devAutoReload(true);
            s.devBrokenFixAll();
            check("first Fix all press only arms", !s.devWaiting() && String.valueOf(s.devBrokenFixAllLabel()).startsWith("Confirm"), s.devBrokenFixAllLabel());
            s.devBrokenFixAll();
            check("second press sends", s.devWaiting(), "not waiting");
        });
        afterBroken(mc -> {
            var s = wb(mc);
            check("Fix all fixed the last one", s.devStatus().startsWith("Fixed ") && s.devStatus().contains("reloaded"), s.devStatus());
            check("no fixtures left", s.devBrokenIds().isEmpty(), s.devBrokenIds().toString());
            String guarded = String.valueOf(readText(file(mc, "kubejs", B_MOD)));
            check("unknown mod file now guarded by mod_loaded nosuchmod", guarded.contains("neoforge:mod_loaded") && guarded.contains("nosuchmod"), guarded);
            serverCheck(mc, "guarded recipe stays off", p -> p.server.getRecipeManager().byKey(B_MOD).isEmpty());
            s.devBrokenQuery("");
            shot("datawb-broken-4-fixed");
            s.devTab(2);
        });
        afterRecipe(mc -> { });
        for (int scale = 2; scale <= 4; scale++) {
            final int gui = scale;
            step(mc -> {
                mc.options.guiScale().set(gui);
                mc.resizeDisplay();
            });
            step(mc -> {
                var s = wb(mc);
                check("GUI " + gui + " applied", (int) mc.getWindow().getGuiScale() == gui, "scale " + mc.getWindow().getGuiScale());
                s.devTab(0);
                check("GUI " + gui + " inspect layout fits", s.devLayoutProblems().isEmpty(), s.devLayoutProblems().toString());
                shot("datawb-gui" + gui + "-inspect");
                s.devTab(1);
                s.devSetDrops("minecraft:melon_slice", 3, 1);
                check("GUI " + gui + " crop layout fits (item list)", s.devLayoutProblems().isEmpty(), s.devLayoutProblems().toString());
            });
            step(mc -> {
                shot("datawb-gui" + gui + "-crop");
                var s = wb(mc);
                s.devTab(2);
                check("GUI " + gui + " recipes layout fits", s.devLayoutProblems().isEmpty(), s.devLayoutProblems().toString());
            });
            step(mc -> {
                shot("datawb-gui" + gui + "-recipes");
                if (gui == 2)
                    wb(mc).devRecipeMode("all", "minecraft:oak");
            });
            afterList(mc -> {
                if (gui == 2)
                    wb(mc).devHoverRecipe();
            });
            step(mc -> { });
            step(mc -> {
                if (gui == 2)
                    shot("datawb-gui" + gui + "-recipes-hover");
                DataWorkbenchScreen.devHover(-1, -1);
                var s = wb(mc);
                s.devTab(3);
                check("GUI " + gui + " missing layout fits", s.devLayoutProblems().isEmpty(), s.devLayoutProblems().toString());
            });
            step(mc -> {
                shot("datawb-gui" + gui + "-missing");
                if (gui == 2) {
                    wb(mc).devMissingSaplings(true);
                    wb(mc).devHoverMissing();
                }
            });
            step(mc -> { });
            step(mc -> {
                if (gui == 2)
                    shot("datawb-gui" + gui + "-missing-hover");
                DataWorkbenchScreen.devHover(-1, -1);
                wb(mc).devMissingSaplings(false);
                wb(mc).devTab(4);
            });
            afterBroken(mc -> {
                var s = wb(mc);
                check("GUI " + gui + " broken layout fits", s.devLayoutProblems().isEmpty(), s.devLayoutProblems().toString());
            });
            step(mc -> shot("datawb-gui" + gui + "-broken"));
        }
        // Own GUI scale: the game stays at 4, the workbench picks its own through the settings panel.
        step(mc -> {
            var s = wb(mc);
            s.devTab(0);
            s.devClickGear();
            check("gear opens the settings panel", s.devSettingsOpen(), "closed");
            check("slider starts on Game (4)", "GUI scale: Game (4)".equals(s.devScaleLabel()), s.devScaleLabel());
        });
        step(mc -> {
            shot("datawb-settings-game4");
            var s = wb(mc);
            check("slider takes scale 2", s.devScaleSlider(2), "not offered");
        });
        step(mc -> {
            var s = wb(mc);
            check("workbench at its own scale 2", (int) mc.getWindow().getGuiScale() == 2, "scale " + mc.getWindow().getGuiScale());
            check("game option untouched (4)", mc.options.guiScale().get() == 4, "option " + mc.options.guiScale().get());
            check("pref saved as 2", DataWorkbenchPrefs.guiScale() == 2, "pref " + DataWorkbenchPrefs.guiScale());
            check("panel stays open across the resize", s.devSettingsOpen(), "closed");
            check("slider label 2", "GUI scale: 2".equals(s.devScaleLabel()), s.devScaleLabel());
            check("scale 2 layout fits", s.devLayoutProblems().isEmpty(), s.devLayoutProblems().toString());
        });
        step(mc -> {
            shot("datawb-settings-scale2");
            var s = wb(mc);
            s.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0);
            check("Esc closes the panel, not the screen", !s.devSettingsOpen() && mc.screen == s, "open " + s.devSettingsOpen() + " screen " + mc.screen);
        });
        step(mc -> {
            shot("datawb-scale2-inspect");
            var s = wb(mc);
            s.devSettings(true);
            check("slider takes Auto", s.devScaleSlider(HologramEditorScale.AUTO), "not offered");
        });
        step(mc -> {
            var s = wb(mc);
            int auto = HologramEditorScale.workbenchAuto();
            check("Auto picks the fit scale (" + auto + ")", (int) mc.getWindow().getGuiScale() == auto, "scale " + mc.getWindow().getGuiScale());
            check("Auto label", ("GUI scale: Auto (" + auto + ")").equals(s.devScaleLabel()), s.devScaleLabel());
            check("auto layout fits", s.devLayoutProblems().isEmpty(), s.devLayoutProblems().toString());
            s.devSettings(false);
            DataWorkbenchPrefs.setGuiScale(2);
            HologramEditorScale.apply();
            mc.setScreen(null);
        });
        step(mc -> check("game scale back after closing", (int) mc.getWindow().getGuiScale() == 4, "scale " + mc.getWindow().getGuiScale()));
        step(mc -> {
            DataWorkbenchScreen.open(ItemStack.EMPTY, null);
        });
        step(mc -> {
            check("reopened at its own scale 2", (int) mc.getWindow().getGuiScale() == 2, "scale " + mc.getWindow().getGuiScale());
            check("panel closed on reopen", !wb(mc).devSettingsOpen(), "open");
            DataWorkbenchPrefs.setGuiScale(0);
            HologramEditorScale.apply();
        });
        step(mc -> check("Game again follows 4", (int) mc.getWindow().getGuiScale() == 4, "scale " + mc.getWindow().getGuiScale()));
        step(DataWorkbenchCheck::finish);
        NeoForge.EVENT_BUS.addListener(DataWorkbenchCheck::onTick);
    }

    // ---- helpers ----

    private static Object potCrop(ServerPlayer p) {
        return p.serverLevel().getBlockEntity(pot) instanceof BotanyPotBlockEntity be ? be.getOrInvalidateCrop() : null;
    }

    private static List<String> cropIds(DataWorkbenchScreen s) {
        List<String> out = new ArrayList<>();
        var b = s.devData().getAsJsonObject("botany");
        if (b != null && b.has("crops"))
            for (JsonElement e : b.getAsJsonArray("crops"))
                out.add(str(e.getAsJsonObject(), "id"));
        return out;
    }

    private static int growTime(DataWorkbenchScreen s, ResourceLocation id) {
        var b = s.devData().getAsJsonObject("botany");
        if (b != null)
            for (JsonElement e : b.getAsJsonArray("crops")) {
                var c = e.getAsJsonObject();
                if (id.toString().equals(str(c, "id")) && c.has("json")) {
                    var json = c.getAsJsonObject("json");
                    return json.has("grow_time") ? json.get("grow_time").getAsInt() : 1200;
                }
            }
        return -1;
    }

    /** The recipe file in a target, or its pack.mcmeta when {@code id} is null. Mirrors DataWorkbench.Target. */
    private static Path file(Minecraft mc, String target, ResourceLocation id) {
        Path game = mc.gameDirectory.toPath();
        Path pack = switch (target) {
            case "kubejs" -> game.resolve("kubejs");
            case "openloader" -> game.resolve("config/openloader/packs/foxstweaks-workbench");
            case "paxi" -> game.resolve("config/paxi/datapacks/foxstweaks-workbench");
            default -> mc.getSingleplayerServer().getWorldPath(LevelResource.DATAPACK_DIR).resolve("foxstweaks-workbench");
        };
        if (id == null)
            return pack.resolve("pack.mcmeta");
        return pack.resolve("data").resolve(id.getNamespace()).resolve("recipe").resolve(id.getPath() + ".json");
    }

    /** A pack script that changes, removes and adds one recipe each, like a real pack's KubeJS would. */
    private static void writeFixture(Minecraft mc) {
        try {
            Path f = mc.gameDirectory.toPath().resolve(FIXTURE);
            Files.createDirectories(f.getParent());
            Files.writeString(f, """
                    ServerEvents.recipes(event => {
                      event.replaceInput({ id: 'minecraft:torch' }, 'minecraft:stick', 'minecraft:blaze_rod')
                      event.remove({ id: 'minecraft:ladder' })
                      event.shapeless('minecraft:diamond', ['minecraft:dirt', 'minecraft:dirt']).id('kubejs:dirt_diamond')
                      event.remove({ id: 'botanypots:minecraft/crop/poppy' })
                      event.remove({ id: 'botanypots:minecraft/crop/dandelion' })
                    })
                    """, StandardCharsets.UTF_8);
            Path dir = mc.gameDirectory.toPath().resolve(BROKEN_DIR).resolve("recipe");
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("old_result.json"), """
                    {"type":"minecraft:crafting_shapeless","ingredients":[{"item":"minecraft:gravel"},{"item":"minecraft:gravel"}],
                     "result":{"item":"minecraft:flint","count":3}}
                    """, StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("no_mod.json"), """
                    {"type":"minecraft:crafting_shapeless","ingredients":[{"item":"nosuchmod:thing"}],"result":{"id":"minecraft:stick"}}
                    """, StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("typo.json"), """
                    {"type":"minecraft:crafting_shapeless","ingredients":[{"item":"minecraft:diamnod"},{"item":"minecraft:dirt"}],
                     "result":{"id":"minecraft:emerald"}}
                    """, StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.error("Data workbench check fixture", e);
        }
    }

    private static void cleanFiles(Minecraft mc) {
        Path game = mc.gameDirectory.toPath();
        for (String rel : List.of(STORE, SCRIPT, FIXTURE, BROKEN_DIR, "kubejs/data/foxstweaks/recipe/workbench", "kubejs/data/botanypots/recipe/minecraft/crop/wheat.json",
                "config/openloader/packs/foxstweaks-workbench", "config/paxi/datapacks/foxstweaks-workbench"))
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

    private static JsonObject read(Path p) {
        try {
            return JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception e) {
            return null;
        }
    }

    private static String str(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : null;
    }

    private static DataWorkbenchScreen wb(Minecraft mc) {
        if (!(mc.screen instanceof DataWorkbenchScreen s))
            throw new IllegalStateException("workbench not open: " + mc.screen);
        return s;
    }

    private static void server(Minecraft mc, Consumer<ServerPlayer> action) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> action.accept(server.getPlayerList().getPlayer(mc.player.getUUID())));
    }

    private static void serverCheck(Minecraft mc, String name, java.util.function.Predicate<ServerPlayer> test) {
        var server = mc.getSingleplayerServer();
        boolean ok;
        try {
            ok = server.submit(() -> test.test(server.getPlayerList().getPlayer(mc.player.getUUID()))).get();
        } catch (Exception e) {
            check(name, false, e.toString());
            return;
        }
        check(name, ok, "false on the server");
    }

    private static void press(KeyMapping key) {
        var mc = Minecraft.getInstance();
        if (mc.screen != null)
            mc.setScreen(null);
        InputConstants.Key k = InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_F9);
        for (KeyMapping other : mc.options.keyMappings)
            if (other != key && other.getKey().equals(k))
                other.setKey(InputConstants.UNKNOWN);
        key.setKey(k);
        KeyMapping.resetMapping();
        KeyMapping.click(k);
    }

    private static void shot(String name) {
        var mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), msg -> {
        });
    }

    private static void finish(Minecraft mc) {
        log("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));
        cleanFiles(mc);
        try {
            Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-datawb-check.txt"), REPORT);
        } catch (IOException ex) {
            LOG.error("Data workbench check report", ex);
        }
        mc.stop();
    }

    private static void onTick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();
        mc.options.pauseOnLostFocus = false;
        mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0);
        if (!worldRequested && mc.getOverlay() == null
                && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            worldRequested = true;
            createWorld(mc);
        }
        if (mc.player == null || mc.getSingleplayerServer() == null || index >= STEPS.size() || --wait > 0)
            return;
        Step step = STEPS.get(index);
        if (!step.ready().getAsBoolean() && ++waited < 600)
            return;
        if (waited >= 600)
            check("step " + (index + 1) + " got its reply within 30 s", false, "timed out, screen " + mc.screen + (mc.screen instanceof DataWorkbenchScreen w ? ", status '" + w.devStatus() + "' waiting " + w.devWaiting() : ""));
        boolean timedOut = waited >= 600;
        waited = 0;
        wait = 15;
        index++;
        if (timedOut)
            return;
        try {
            step.run().accept(mc);
        } catch (Throwable t) {
            check("step " + index + " no exception", false, t.toString());
            LOG.error("Data workbench check crashed", t);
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
        LOG.info("Data workbench check: {}", s);
    }

    private static void createWorld(Minecraft mc) {
        delete(mc.gameDirectory.toPath().resolve("saves").resolve(WORLD));
        var settings = new LevelSettings(WORLD, GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(WORLD, settings, new WorldOptions(0L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                new TitleScreen());
    }

    private DataWorkbenchCheck() {
    }
}
