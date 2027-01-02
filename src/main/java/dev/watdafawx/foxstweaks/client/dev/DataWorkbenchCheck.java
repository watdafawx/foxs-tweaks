package dev.watdafawx.foxstweaks.client.dev;

import io.github.watdafawx.foxui.KitScale;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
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

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.client.DataWorkbenchPrefs;
import dev.watdafawx.foxstweaks.client.DataWorkbenchScreen;
import dev.watdafawx.foxstweaks.client.HologramEditorScale;
import dev.watdafawx.foxstweaks.client.FoxsTweaksKeys;
import dev.watdafawx.foxstweaks.datawb.MarketWorkbench;
import dev.watdafawx.foxstweaks.datawb.compat.BotanyPotsMissing;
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

    private static boolean market;
    private static String marketA = "";
    private static String marketB = "";

    private static net.minecraft.world.item.Item item(String id) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
    }

    /** The Market list is in and nothing is pending. */
    private static void afterMarket(Consumer<Minecraft> run) {
        STEPS.add(new Step(() -> Minecraft.getInstance().screen instanceof DataWorkbenchScreen s && s.devMarket() != null && !s.devWaiting(), run));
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
        market = ModList.get().isLoaded("farmingforblockheads");
        defaultTarget = kubejs ? "kubejs" : ModList.get().isLoaded("openloader") ? "openloader" : ModList.get().isLoaded("paxi") ? "paxi" : "world";
        // The plain Tags flow is checked with the smart target off (it would fill the box and check rows by itself); smartSteps turns it on.
        DataWorkbenchScreen.devTagAuto(false);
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

        // Pack mode: with the TNP pack's coffee mods in run-datawb/mods, Croptopia's many seeds make c:seeds too big for the
        // vanilla suggestion steps, so only the real-pack steps run (copy the jars in for that run, take them out again after).
        if (focusOnly(Minecraft.getInstance())) {
            afterReply(mc -> check("focus mode: workbench opened", wb(mc).devData() != null, "no data"));
            focusSteps();
            step(DataWorkbenchCheck::finish);
            NeoForge.EVENT_BUS.addListener(DataWorkbenchCheck::onTick);
            return;
        }

        if (packMode()) {
            afterReply(mc -> check("pack mode: workbench opened", wb(mc).devData() != null, "no data"));
            packSteps();
            step(DataWorkbenchCheck::finish);
            NeoForge.EVENT_BUS.addListener(DataWorkbenchCheck::onTick);
            return;
        }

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
            // Marked rows: cornflower is taken only with stack data by the fixture crop; azure bluet is a plain missing flower.
            check("cornflower is marked own data", "data".equals(s.devMissingOwn("minecraft:cornflower")), String.valueOf(s.devMissingOwn("minecraft:cornflower")));
            check("azure bluet is listed and not marked", "".equals(s.devMissingOwn("minecraft:azure_bluet")), String.valueOf(s.devMissingOwn("minecraft:azure_bluet")));
            check("poppy is not marked", "".equals(s.devMissingOwn("minecraft:poppy")), String.valueOf(s.devMissingOwn("minecraft:poppy")));
            check("hook rule: everything_crop yes, wheat_seeds no", BotanyPotsMissing.isOwnHookPath("everything_crop") && !BotanyPotsMissing.isOwnHookPath("wheat_seeds"), "rule");
            check("Fix all counts only fixable rows", ("Fix all (" + (ids.size() - 1) + ")").equals(s.devFixAllLabel()), s.devFixAllLabel() + " of " + ids.size());
            check("fixable count excludes the marked row", s.devFixableCount() == ids.size() - 1, s.devFixableCount() + " of " + ids.size());
            check("Fix on cornflower is refused in the UI", s.devMissingClick("minecraft:cornflower", true) && !s.devWaiting()
                    && s.devStatus().contains("Own data"), s.devStatus());
            check("Fix box hover on cornflower", s.devHoverMissingFix("minecraft:cornflower"), "row not found");
        });
        step(mc -> { });
        step(mc -> {
            shot("datawb-missing-own-fixhover");
            check("name hover on cornflower", wb(mc).devHoverMissing("minecraft:cornflower"), "row not found");
        });
        step(mc -> { });
        step(mc -> {
            shot("datawb-missing-own-hover");
            DataWorkbenchScreen.devHover(-1, -1);
            wb(mc).devMissingForceFix("minecraft:cornflower");
        });
        // The server refuses a marked item even when the client sends it, and writes nothing.
        afterMissing(mc -> {
            var s = wb(mc);
            check("server refuses the forced cornflower fix", s.devStatus().contains("needs per-stack data"), s.devStatus());
            check("no cornflower crop file written", !Files.isRegularFile(file(mc, defaultTarget, ResourceLocation.parse("foxstweaks:workbench/crop/minecraft/cornflower"))), "file exists");
            check("cornflower still listed and marked", "data".equals(s.devMissingOwn("minecraft:cornflower")), String.valueOf(s.devMissingOwn("minecraft:cornflower")));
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
        // ---- market (only with Farming for Blockheads in run-datawb/mods) ----
        if (market) {
            step(mc -> wb(mc).devTab(5));
            afterMarket(mc -> {
                var s = wb(mc);
                check("market list has no error", !s.devMarket().has("error"), String.valueOf(s.devMarket()));
                check("market lists unsold plants", s.devMarketIds().size() >= 2, s.devMarketIds().toString());
                check("market knows FFB's categories", s.devMarket().getAsJsonArray("categories").size() >= 4, String.valueOf(s.devMarket().get("categories")));

                if (s.devMarketIds().size() < 2)
                    return;

                marketA = s.devMarketIds().get(0);
                marketB = s.devMarketIds().get(1);
                serverCheck(mc, "unsold item has no market entry yet", p -> p.server.getRecipeManager().byKey(MarketWorkbench.recipeId(item(marketA))).isEmpty());
                shot("datawb-market-1-unsold");
                check("row Add clicks", s.devMarketClick(marketA), "row not found");
                check("Add waits for the server", s.devWaiting(), "not waiting");
            });
            afterMarket(mc -> {
                var s = wb(mc);
                ResourceLocation id = MarketWorkbench.recipeId(item(marketA));
                check("Add reports and reloads", s.devStatus().startsWith("Added 1 item") && s.devStatus().contains("reloaded"), s.devStatus());
                String json = String.valueOf(readText(file(mc, "kubejs", id)));
                check("recipe file is a market recipe", json.contains("farmingforblockheads:market") && json.contains("foxstweaks:workbench")
                        && json.contains("neoforge:item_exists") && json.contains("minecraft:emerald"), json);
                check("preset file written", Files.isRegularFile(mc.gameDirectory.toPath().resolve("kubejs/data/foxstweaks/market_presets/workbench.json")), "missing");
                serverCheck(mc, "server loads the market recipe", p -> p.server.getRecipeManager().byKey(id)
                        .map(h -> "farmingforblockheads:market".equals(String.valueOf(BuiltInRegistries.RECIPE_TYPE.getKey(h.value().getType())))).orElse(false));
                check("added item left the unsold list", !s.devMarketIds().contains(marketA), s.devMarketIds().toString());
                shot("datawb-market-2-added");
                // Add all: first press arms, second sends (search narrows it to marketB).
                s.devMarketSearch(marketB);
            });
            afterMarket(mc -> {
                var s = wb(mc);
                check("search narrows the list", s.devMarketIds().contains(marketB) && s.devMarketIds().size() <= 3, s.devMarketIds().toString());
                s.devMarketAddAll();
                check("first Add all press only arms", !s.devWaiting() && String.valueOf(s.devMarketAddAllLabel()).startsWith("Confirm"), s.devMarketAddAllLabel());
                s.devMarketAddAll();
                check("second press sends", s.devWaiting(), "not waiting");
            });
            afterMarket(mc -> {
                var s = wb(mc);
                check("Add all reports and reloads", s.devStatus().startsWith("Added ") && s.devStatus().contains("reloaded"), s.devStatus());
                serverCheck(mc, "Add all entry is live", p -> p.server.getRecipeManager().byKey(MarketWorkbench.recipeId(item(marketB))).isPresent());
                s.devMarketSearch("");
                s.devMarketMode("sold");
            });
            afterMarket(mc -> {
                var s = wb(mc);
                check("Sold list shows what we added", s.devMarketIds().contains(marketA) && s.devMarketIds().contains(marketB), "sold list lacks our entries");
                s.devMarketScrollTo(marketA);
                shot("datawb-market-3-sold");
                check("row Remove clicks", s.devMarketClick(marketA), "row not found");
            });
            afterMarket(mc -> {
                var s = wb(mc);
                ResourceLocation id = MarketWorkbench.recipeId(item(marketA));
                check("Remove reports and reloads", s.devStatus().startsWith("Removed 1 item") && s.devStatus().contains("reloaded"), s.devStatus());
                check("our file deleted", !Files.exists(file(mc, "kubejs", id)), "still there");
                serverCheck(mc, "entry gone from the server", p -> p.server.getRecipeManager().byKey(id).isEmpty());
                check("Sold list dropped it", !s.devMarketIds().contains(marketA), "still listed");
                // Remove marketB the same way, then back to Unsold: both are candidates again.
                s.devMarketScrollTo(marketB);
                check("second Remove clicks", s.devMarketClick(marketB), "row not found");
            });
            afterMarket(mc -> {
                var s = wb(mc);
                serverCheck(mc, "second entry gone from the server", p -> p.server.getRecipeManager().byKey(MarketWorkbench.recipeId(item(marketB))).isEmpty());
                s.devMarketMode("unsold");
            });
            afterMarket(mc -> {
                var s = wb(mc);
                check("removed items are unsold again", s.devMarketIds().contains(marketA) && s.devMarketIds().contains(marketB), "not back in the list");
                s.devTab(2);
            });
            afterRecipe(mc -> { });
            marketAnySteps();
        }

        tagSteps();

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
                secondView(s, gui, "All details", "Back", "inspect-all");
                s.devTab(1);
                s.devSetDrops("minecraft:melon_slice", 3, 1);
                check("GUI " + gui + " crop layout fits (item list)", s.devLayoutProblems().isEmpty(), s.devLayoutProblems().toString());
            });
            step(mc -> {
                shot("datawb-gui" + gui + "-crop");
                var s = wb(mc);
                secondView(s, gui, "Light & yield >", "< Back", "crop-growth");
                secondView(s, gui, "Files & reset...", "< Back", "crop-files");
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
                secondView(s, gui, "Code & files", "< Back", "recipes-code");
                s.devTab(3);
                check("GUI " + gui + " missing layout fits", s.devLayoutProblems().isEmpty(), s.devLayoutProblems().toString());
            });
            step(mc -> {
                shot("datawb-gui" + gui + "-missing");
                if (gui == 2) {
                    wb(mc).devMissingSaplings(true);
                    wb(mc).devHoverMissing("minecraft:cornflower");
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

            if (market) {
                step(mc -> wb(mc).devTab(5));
                afterMarket(mc -> check("GUI " + gui + " market layout fits", wb(mc).devLayoutProblems().isEmpty(), wb(mc).devLayoutProblems().toString()));
                step(mc -> shot("datawb-gui" + gui + "-market"));
                // Any item scope: a search with a mix of results, All view (sold ones marked).
                step(mc -> {
                    wb(mc).devMarketScope("any");
                    wb(mc).devMarketSearch("iron");
                });
                afterMarket(mc -> check("GUI " + gui + " market (any item) layout fits", wb(mc).devLayoutProblems().isEmpty(), wb(mc).devLayoutProblems().toString()));
                step(mc -> shot("datawb-gui" + gui + "-market-any"));
                step(mc -> wb(mc).devMarketScope("plants"));
                afterMarket(mc -> { });
            }

            step(mc -> {
                wb(mc).devTab(6);
                wb(mc).devTagItem("minecraft:wheat_seeds", "foxstweaks_check:seeds_all");
            });
            afterTags(mc -> {
                var s = wb(mc);
                check("GUI " + gui + " tags (suggest) layout fits", s.devLayoutProblems().isEmpty(), s.devLayoutProblems().toString());
                shot("datawb-gui" + gui + "-tags");
                secondView(s, gui, "< Back", null, "tags-main");
                secondView(s, gui, "Names & IDs", "Done", "tags-naming");
                s.devTagView(true);
                s.devTagView(false);
                check("GUI " + gui + " tags (members) layout fits", s.devLayoutProblems().isEmpty(), s.devLayoutProblems().toString());
                if (gui == 2)
                    s.devHoverTags(true);
            });
            step(mc -> { });
            step(mc -> {
                if (gui == 2)
                    shot("datawb-gui" + gui + "-tags-hover");
                DataWorkbenchScreen.devHover(-1, -1);
                wb(mc).devTagOpen("minecraft:fishes");
            });
            afterTags(mc -> {
                var s = wb(mc);
                check("GUI " + gui + " tags (by tag) layout fits", s.devLayoutProblems().isEmpty(), s.devLayoutProblems().toString());
                shot("datawb-gui" + gui + "-tags-bytag");
                DataWorkbenchScreen.devTagAuto(true);
                s.devTagSmartItem("minecraft:painting");
            });
            afterTags(mc -> { });
            step(mc -> { });
            afterTags(mc -> {
                var s = wb(mc);
                check("GUI " + gui + " smart tags layout fits", s.devLayoutProblems().isEmpty() && s.devTagSmartProblems().isEmpty(), s.devLayoutProblems() + " " + s.devTagSmartProblems());
                shot("datawb-gui" + gui + "-tags-smart");
                if (gui == 2)
                    s.devHoverChip();
            });
            step(mc -> { });
            step(mc -> {
                if (gui == 2)
                    shot("datawb-gui" + gui + "-tags-smart-hover");
                DataWorkbenchScreen.devHover(-1, -1);
                DataWorkbenchScreen.devTagAuto(false);
            });
        }
        // Own GUI scale: the game stays at 4, the workbench picks its own through the settings panel.
        step(mc -> {
            var s = wb(mc);
            s.devTab(0);
            s.devClickGear();
            check("gear opens the settings panel", s.devSettingsOpen(), "closed");
            check("slider starts on Game", "Game".equals(s.devScaleLabel()), s.devScaleLabel());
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
            check("slider label 2x", "2x".equals(s.devScaleLabel()), s.devScaleLabel());
            check("scale 2 layout fits", s.devLayoutProblems().isEmpty(), s.devLayoutProblems().toString());
        });
        step(mc -> {
            shot("datawb-settings-scale2");
            var s = wb(mc);
            FoxKit.POPOVERS.keyPressed(s, GLFW.GLFW_KEY_ESCAPE, 0, 0);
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
            check("Auto label", "Auto".equals(s.devScaleLabel()), s.devScaleLabel());
            check("auto layout fits", s.devLayoutProblems().isEmpty(), s.devLayoutProblems().toString());
            s.devSettings(false);
            DataWorkbenchPrefs.setGuiScale(2);
            KitScale.apply();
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
            KitScale.apply();
        });
        step(mc -> check("Game again follows 4", (int) mc.getWindow().getGuiScale() == 4, "scale " + mc.getWindow().getGuiScale()));
        frameSteps();
        step(DataWorkbenchCheck::finish);
        NeoForge.EVENT_BUS.addListener(DataWorkbenchCheck::onTick);
    }

    private static void theme(io.github.watdafawx.foxui.GuiKitTheme.Mode mode) {
        dev.watdafawx.foxstweaks.client.kit.FoxKit.PREFS.saveThemeMode(mode);
        dev.watdafawx.foxstweaks.client.WorkbenchLook.refreshTheme();
    }

    /** The frame in every look (at the Auto scale), the plug-in tabs, and the item page of a small window. */
    private static void frameSteps() {
        for (var look : dev.watdafawx.foxstweaks.client.WorkbenchLook.values()) {
            step(mc -> {
                mc.setScreen(null);
                DataWorkbenchPrefs.setLook(look.id());
                DataWorkbenchPrefs.setGuiScale(HologramEditorScale.AUTO);
                DataWorkbenchScreen.open(new ItemStack(Items.WHEAT_SEEDS), null);
            });
            step(mc -> wb(mc).devTab(2));
            step(mc -> wb(mc).devSelectRecipe("minecraft:bread"));
            step(mc -> {
                check(look.label + " frame layout fits", wb(mc).devLayoutProblems().isEmpty(), wb(mc).devLayoutProblems().toString());
                shot("datawb-look-" + look.id());
            });
        }

        step(mc -> {
            DataWorkbenchPrefs.setLook("vanilla");
            wb(mc).devTab(0);
        });
        step(mc -> shot("datawb-frame-inspect"));

        for (int i = 0; i < 3; i++) {
            int t = 7 + i;
            step(mc -> wb(mc).devTab(t));
            step(mc -> {
                check("panel tab " + t + " layout fits", wb(mc).devLayoutProblems().isEmpty(), wb(mc).devLayoutProblems().toString());
                shot("datawb-frame-panel" + t);
            });
        }

        step(mc -> theme(io.github.watdafawx.foxui.GuiKitTheme.Mode.LIGHT));

        for (int i = 0; i < 10; i++) {
            int t = i;
            step(mc -> wb(mc).devTab(t));
            step(mc -> {
                if (t == 2)
                    wb(mc).devSelectRecipe("minecraft:bread");
            });
            step(mc -> {
            });
            step(mc -> shot("datawb-light-" + t));
        }

        // Every view of the simplified pages: GUI 3 as the mocks are drawn, light, and the smallest and a large window.
        tour(3, true);
        tour(3, false);
        tour(4, false);
        tour(2, false);
        step(mc -> {
            mc.options.guiScale().set(4);
            mc.resizeDisplay();
        });

        step(mc -> {
            theme(io.github.watdafawx.foxui.GuiKitTheme.Mode.AUTO);
            mc.setScreen(null);
            DataWorkbenchPrefs.setGuiScale(0);
        });
        step(mc -> DataWorkbenchScreen.open(new ItemStack(Items.WHEAT_SEEDS), null));
        step(mc -> wb(mc).devTab(2));
        step(mc -> {
            check("small window: layout fits", wb(mc).devLayoutProblems().isEmpty(), wb(mc).devLayoutProblems().toString());
            shot("datawb-frame-small");
            wb(mc).devPickItem();
        });
        step(mc -> {
            check("item page layout fits", wb(mc).devLayoutProblems().isEmpty(), wb(mc).devLayoutProblems().toString());
            shot("datawb-frame-small-items");
            mc.setScreen(null);
        });
    }

    /** Lays out and photographs each view of the six simplified pages at one GUI scale and theme. */
    private static void tour(int gui, boolean light) {
        String tag = "tour-gui" + gui + (light ? "-light-" : "-dark-");
        step(mc -> {
            theme(light ? io.github.watdafawx.foxui.GuiKitTheme.Mode.LIGHT : io.github.watdafawx.foxui.GuiKitTheme.Mode.AUTO);
            mc.setScreen(null);
            // The workbench's own scale would override the game's.
            DataWorkbenchPrefs.setGuiScale(0);
            mc.options.guiScale().set(gui);
            mc.resizeDisplay();
        });
        step(mc -> DataWorkbenchScreen.open(new ItemStack(Items.WHEAT_SEEDS), null));
        step(mc -> { });
        step(mc -> check(tag + "scale applied", (int) mc.getWindow().getGuiScale() == gui, "scale " + mc.getWindow().getGuiScale()));
        view(tag + "inspect", mc -> wb(mc).devTab(0), null);
        view(tag + "inspect-all", mc -> wb(mc).devPress("All details"), null);
        view(tag + "crop", mc -> wb(mc).devTab(1), s -> s.devSetDrops("minecraft:wheat", 1, 1));
        view(tag + "crop-soil-menu", mc -> wb(mc).devPress("Dirt (default)"), null);
        view(tag + "crop-growth", mc -> {
            wb(mc).devTab(0);
            wb(mc).devTab(1);
            wb(mc).devPress("Light & yield >");
        }, null);
        view(tag + "crop-files", mc -> {
            wb(mc).devPress("< Back");
            wb(mc).devPress("Files & reset...");
        }, null);
        view(tag + "crop-preview", mc -> {
            wb(mc).devPress("< Back");
            wb(mc).devPress("Preview drops");
        }, null);
        view(tag + "recipes", mc -> {
            wb(mc).devTab(2);
            wb(mc).devRecipeMode("item", "");
        }, s -> s.devSelectRecipe("minecraft:bread"));
        view(tag + "recipes-code", mc -> wb(mc).devPress("Code & files"), null);
        view(tag + "tags", mc -> {
            wb(mc).devTab(6);
            wb(mc).devTagItem("minecraft:wheat_seeds", "c:seeds/wheat");
            wb(mc).devTagView(false);
        }, null);
        view(tag + "tags-review", mc -> wb(mc).devPress("Review & add..."), null);
        view(tag + "tags-naming", mc -> wb(mc).devPress("Names & IDs"), null);

        if (market)
            view(tag + "market", mc -> wb(mc).devTab(5), null);

        view(tag + "broken", mc -> wb(mc).devTab(4), null);
        view(tag + "pick-item", mc -> {
            wb(mc).devTab(0);
            wb(mc).devPickItem();
        }, null);
        step(mc -> wb(mc).devPickItem());
    }

    private static void view(String name, java.util.function.Consumer<Minecraft> open, java.util.function.Consumer<DataWorkbenchScreen> then) {
        step(open::accept);
        step(mc -> { });
        step(mc -> {
            if (then != null)
                then.accept(wb(mc));
        });
        step(mc -> { });
        step(mc -> DataWorkbenchScreen.devHover(1, 1));
        step(mc -> {
            var s = wb(mc);
            check(name + " layout fits", s.devLayoutProblems().isEmpty(), s.devLayoutProblems().toString());
            shot("datawb-" + name);
            DataWorkbenchScreen.devHover(-1, -1);
        });
    }

    // ---- helpers ----

    /** Presses into a page's second view, checks its layout and takes it to the screenshots, then presses out again. */
    private static void secondView(DataWorkbenchScreen s, int gui, String open, String close, String name) {
        check("GUI " + gui + " " + name + " opens", s.devPress(open), "no button " + open);
        check("GUI " + gui + " " + name + " layout fits", s.devLayoutProblems().isEmpty(), s.devLayoutProblems().toString());

        if (close != null)
            check("GUI " + gui + " " + name + " goes back", s.devPress(close), "no button " + close);
    }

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

    /** Writes {@code <dir>/<name>.json} as a plain tag file holding these ids. */
    private static void tag(Path dir, String name, String... ids) throws IOException {
        Files.createDirectories(dir);
        JsonArray values = new JsonArray();

        for (String id : ids)
            values.add(id);

        JsonObject json = new JsonObject();
        json.addProperty("replace", false);
        json.add("values", values);
        Files.writeString(dir.resolve(name + ".json"), json.toString(), StandardCharsets.UTF_8);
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
                      event.remove({ id: 'botanypots:minecraft/crop/azure_bluet' })
                      event.remove({ id: 'botanypots:minecraft/crop/cornflower' })
                    })
                    """, StandardCharsets.UTF_8);
            Path dir = mc.gameDirectory.toPath().resolve(BROKEN_DIR).resolve("recipe");
            Files.createDirectories(dir);
            // A crop that takes cornflower only with per-stack data: the default cornflower still counts as missing, and Missing marks it.
            Files.writeString(dir.resolve("own_data.json"), """
                    {"type":"botanypots:block_derived_crop","block":"minecraft:cornflower",
                     "input":{"type":"neoforge:components","items":"minecraft:cornflower","components":{"minecraft:custom_name":"\\"Fox cornflower\\""}}}
                    """, StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("old_result.json"), """
                    {"type":"minecraft:crafting_shapeless","ingredients":[{"item":"minecraft:gravel"},{"item":"minecraft:gravel"}],
                     "result":{"item":"minecraft:flint","count":3}}
                    """, StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("no_mod.json"), """
                    {"type":"minecraft:crafting_shapeless","ingredients":[{"item":"nosuchmod:thing"}],"result":{"id":"minecraft:stick"}}
                    """, StandardCharsets.UTF_8);
            // Replace in recipes: a recipe naming a seed, one with it inside an alternatives array, one that makes a seed (left alone).
            Files.writeString(dir.resolve("rep_a.json"), """
                    {"type":"minecraft:crafting_shapeless","ingredients":[{"item":"minecraft:beetroot_seeds"},{"item":"minecraft:stone"}],
                     "result":{"id":"minecraft:cobblestone","count":1}}
                    """, StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("rep_b.json"), """
                    {"type":"minecraft:crafting_shapeless","ingredients":[[{"item":"minecraft:melon_seeds"},{"item":"minecraft:pumpkin_seeds"}],{"item":"minecraft:dirt"}],
                     "result":{"id":"minecraft:gravel","count":1}}
                    """, StandardCharsets.UTF_8);
            Files.writeString(dir.resolve("rep_self.json"), """
                    {"type":"minecraft:crafting_shapeless","ingredients":[{"item":"minecraft:wheat_seeds"},{"item":"minecraft:stone"}],
                     "result":{"id":"minecraft:wheat_seeds","count":2}}
                    """, StandardCharsets.UTF_8);
            // A tag of ours with entries that are not plain ids: a tag reference and an optional entry.
            Path tags = mc.gameDirectory.toPath().resolve(BROKEN_DIR).resolve("tags/item");
            Files.createDirectories(tags);
            Files.writeString(tags.resolve("compound.json"), """
                    {"foxstweaks_workbench":true,"replace":false,
                     "values":["minecraft:torchflower_seeds","#minecraft:fishes",{"id":"minecraft:pitcher_pod","required":false}]}
                    """, StandardCharsets.UTF_8);
            // Smart target fixtures (foreign tag files, no marker). pack_a has the inspected item, pack_b only its siblings;
            // mixed holds a food next to a door; crops/kelps is the plural of the inspected item's name; c:foxcheck is a tiny
            // folder (three children) the inspected item's own tag lives in.
            tag(tags, "pack_a", "minecraft:painting", "minecraft:lead", "minecraft:saddle", "minecraft:name_tag");
            tag(tags, "pack_b", "minecraft:lead", "minecraft:saddle", "minecraft:name_tag");
            tag(tags, "pack_c", "minecraft:spyglass", "minecraft:clock", "minecraft:compass", "minecraft:shears");
            tag(tags, "mixed","minecraft:apple", "minecraft:golden_apple", "minecraft:oak_door");
            tag(tags.resolve("crops"), "kelps", "minecraft:dried_kelp");
            Path c = mc.gameDirectory.toPath().resolve("kubejs/data/c/tags/item");
            tag(c, "foxcheck", "minecraft:spyglass");
            tag(c.resolve("foxcheck"), "a", "minecraft:clock");
            tag(c.resolve("foxcheck"), "b", "minecraft:compass");
            tag(c.resolve("foxcheck"), "c", "minecraft:shears");
            Files.writeString(dir.resolve("typo.json"), """
                    {"type":"minecraft:crafting_shapeless","ingredients":[{"item":"minecraft:diamnod"},{"item":"minecraft:dirt"}],
                     "result":{"id":"minecraft:emerald"}}
                    """, StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.error("Data workbench check fixture", e);
        }
    }

    private static final String SEEDS_TAG = "foxstweaks_check:seeds_all";
    private static final String FISH_TAG = "kubejs/data/minecraft/tags/item/fishes.json";

    /** The Tags tab's detail has arrived and nothing is pending. */
    private static void afterTags(Consumer<Minecraft> run) {
        STEPS.add(new Step(() -> Minecraft.getInstance().screen instanceof DataWorkbenchScreen s && s.devTagDetail() != null && !s.devWaiting(), run));
    }

    private static Path tagFile(Minecraft mc, String tag) {
        return tagFile(mc, tag, "item");
    }

    private static Path tagFile(Minecraft mc, String tag, String registry) {
        ResourceLocation id = ResourceLocation.parse(tag);
        return mc.gameDirectory.toPath().resolve("kubejs/data").resolve(id.getNamespace()).resolve("tags/" + registry).resolve(id.getPath() + ".json");
    }

    /** Whether the live server tag holds the item (false when the tag does not exist). */
    private static boolean live(ServerPlayer p, String tag, String itemId) {
        return item(itemId).builtInRegistryHolder().is(net.minecraft.tags.TagKey.create(Registries.ITEM, ResourceLocation.parse(tag)));
    }

    private static boolean liveBlock(String tag, String blockId) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(blockId)).builtInRegistryHolder()
                .is(net.minecraft.tags.TagKey.create(Registries.BLOCK, ResourceLocation.parse(tag)));
    }

    private static final String COMPOUND_TAG = "foxstweaks_check:compound";
    private static final String LOGS_TAG = "foxstweaks_check:logs_all";
    private static final String COFFEE_TAG = "c:crops/coffee";
    private static final ResourceLocation REP_A = ResourceLocation.parse("foxstweaks_check:rep_a");
    private static final ResourceLocation REP_B = ResourceLocation.parse("foxstweaks_check:rep_b");
    private static final ResourceLocation REP_SELF = ResourceLocation.parse("foxstweaks_check:rep_self");

    /** True when the live recipe's first ingredient accepts the item. */
    private static boolean takes(ServerPlayer p, ResourceLocation recipe, int ingredient, String itemId) {
        return p.server.getRecipeManager().byKey(recipe).map(h -> h.value().getIngredients().get(ingredient).test(new ItemStack(item(itemId)))).orElse(false);
    }

    /** Tags tab: unify three seeds, remove a foreign member, undo both. */
    private static void tagSteps() {
        step(mc -> wb(mc).devTab(6));
        step(mc -> wb(mc).devTagItem("minecraft:wheat_seeds", SEEDS_TAG));
        afterTags(mc -> {
            var s = wb(mc);
            check("tag item reply has no error", !s.devTagDetail().has("error"), String.valueOf(s.devTagDetail()));
            check("item mode is on", s.devTagItemMode(), "by tag");
            var sug = s.devTagSuggestions();
            check("suggestions list the other seeds", sug.contains("minecraft:beetroot_seeds") && sug.contains("minecraft:melon_seeds"), sug.toString());
            check("suggestions are capped at 30", sug.size() <= 30, String.valueOf(sug.size()));
            check("suggestion reasons are present", s.devTagDetail().getAsJsonArray("suggestions").get(1).getAsJsonObject().has("reason"), "no reason");
            check("item shows its own tags", !s.devTagItemTags().isEmpty(), s.devTagItemTags().toString());
            check("name suggestions offered", !s.devTagNames().isEmpty(), s.devTagNames().toString());
            check("the typed target is kept", SEEDS_TAG.equals(s.devTagText()), s.devTagText());
            check("target tag does not exist yet", s.devTagMembers().isEmpty(), s.devTagMembers().toString());
            check("self is pre-checked", s.devTagChecked("minecraft:wheat_seeds"), "not checked");
            check("check beetroot", s.devTagCheck("minecraft:beetroot_seeds"), "row not found");
            check("check melon", s.devTagCheck("minecraft:melon_seeds"), "row not found");
            check("three items checked", s.devTagCheckedCount() == 3, String.valueOf(s.devTagCheckedCount()));
            check("Add label counts them", String.valueOf(s.devTagAddLabel()).contains("3"), s.devTagAddLabel());
            shot("datawb-tags-1-suggest");
            s.devTagAdd();
            check("Add waits for the server", s.devWaiting(), "not waiting");
        });
        afterTags(mc -> {
            var s = wb(mc);
            check("Add reports", s.devStatus().contains("added 3"), s.devStatus());
            String json = String.valueOf(readText(tagFile(mc, SEEDS_TAG)));
            check("tag file has the marker and all three values", json.contains("foxstweaks_workbench") && json.contains("minecraft:wheat_seeds")
                    && json.contains("minecraft:beetroot_seeds") && json.contains("minecraft:melon_seeds"), json);
            serverCheck(mc, "server tag has wheat seeds", p -> live(p, SEEDS_TAG, "minecraft:wheat_seeds"));
            serverCheck(mc, "server tag has beetroot seeds", p -> live(p, SEEDS_TAG, "minecraft:beetroot_seeds"));
            serverCheck(mc, "server tag has melon seeds", p -> live(p, SEEDS_TAG, "minecraft:melon_seeds"));
            serverCheck(mc, "server tag lacks pumpkin seeds", p -> !live(p, SEEDS_TAG, "minecraft:pumpkin_seeds"));
            s.devTagView(false);
            var m = s.devTagMembers();
            check("members view lists the three", m.size() == 3 && m.contains("minecraft:melon_seeds"), m.toString());
            shot("datawb-tags-2-members");
            // Remove one of our members with its own button.
            check("member Remove clicks", s.devTagRowButton("minecraft:melon_seeds"), "row not found");
        });
        afterTags(mc -> {
            var s = wb(mc);
            String json = String.valueOf(readText(tagFile(mc, SEEDS_TAG)));
            check("our member removal rewrites the file", !json.contains("melon_seeds") && json.contains("beetroot_seeds"), json);
            serverCheck(mc, "melon seeds left the server tag", p -> !live(p, SEEDS_TAG, "minecraft:melon_seeds"));
            check("members view dropped it", !s.devTagMembers().contains("minecraft:melon_seeds"), s.devTagMembers().toString());
            // By tag: remove a foreign (vanilla) member through the file's remove array.
            s.devTagOpen("minecraft:fishes");
        });
        afterTags(mc -> {
            var s = wb(mc);
            check("by tag lists vanilla members", s.devTagMembers().contains("minecraft:cod"), s.devTagMembers().toString());
            serverCheck(mc, "cod is in fishes before", p -> live(p, "minecraft:fishes", "minecraft:cod"));
            shot("datawb-tags-3-bytag");
            check("foreign Remove clicks", s.devTagRowButton("minecraft:cod"), "row not found");
        });
        afterTags(mc -> {
            var s = wb(mc);
            String json = String.valueOf(readText(mc.gameDirectory.toPath().resolve(FISH_TAG)));
            check("file has cod in remove, not values", json.contains("\"remove\"") && json.contains("minecraft:cod"), json);
            serverCheck(mc, "cod left the live fishes tag", p -> !live(p, "minecraft:fishes", "minecraft:cod"));
            serverCheck(mc, "salmon stays in fishes", p -> live(p, "minecraft:fishes", "minecraft:salmon"));
            check("Undo clicks", s.devTagUndo(), "no active Undo");
        });
        afterTags(mc -> {
            check("Undo deleted the fishes file", !Files.exists(mc.gameDirectory.toPath().resolve(FISH_TAG)), "still there");
            serverCheck(mc, "cod is back in fishes", p -> live(p, "minecraft:fishes", "minecraft:cod"));
            wb(mc).devTagOpen(SEEDS_TAG);
        });
        afterTags(mc -> {
            var s = wb(mc);
            check("our tag opens with its members", s.devTagMembers().contains("minecraft:beetroot_seeds"), s.devTagMembers().toString());
            check("Undo on our tag clicks", s.devTagUndo(), "no active Undo");
        });
        afterTags(mc -> {
            var s = wb(mc);
            // A tag we created is not deleted (vanilla would keep its old members until restart): it becomes an empty replacing marker.
            String json = String.valueOf(readText(tagFile(mc, SEEDS_TAG)));
            check("Undo left an empty replacing marker for our tag", json.contains("foxstweaks_workbench") && json.contains("\"replace\": true")
                    && json.contains("\"values\": []") && !json.contains("beetroot"), json);
            serverCheck(mc, "reload rebound the tag empty: wheat seeds left it", p -> !live(p, SEEDS_TAG, "minecraft:wheat_seeds"));
            serverCheck(mc, "reload rebound the tag empty: beetroot seeds left it", p -> !live(p, SEEDS_TAG, "minecraft:beetroot_seeds"));
            check("members view empty", s.devTagMembers().isEmpty(), s.devTagMembers().toString());
            check("Undo is off on an empty marker", !s.devTagUndoActive(), "active");
            s.devTagQuery("seeds_all");
        });
        step(mc -> { });
        step(mc -> { });
        STEPS.add(new Step(() -> Minecraft.getInstance().screen instanceof DataWorkbenchScreen s && s.devTags() != null, mc -> {
            var s = wb(mc);
            check("tag list answered", s.devTags() != null, "no list");
            check("tag search finds our emptied tag", s.devTagIds().contains(SEEDS_TAG), s.devTagIds().toString());
            boolean emptied = false;
            for (JsonElement e : s.devTags().getAsJsonArray("rows"))
                if (SEEDS_TAG.equals(str(e.getAsJsonObject(), "tag")))
                    emptied = e.getAsJsonObject().has("emptied") && e.getAsJsonObject().get("count").getAsInt() == 0;
            check("list shows it as empty", emptied, s.devTags().toString());
            s.devTagQuery("");
        }));
        compoundSteps();
        replaceSteps();
        blockSteps();
        smartSteps();
    }

    private static final String PACK_B = "foxstweaks_check:pack_b";

    /** Smart target: the pick, the chips, the auto-checks, the Pick button. Runs with the smart flow on, then off again. */
    private static void smartSteps() {
        step(mc -> {
            DataWorkbenchScreen.devTagAuto(true);
            wb(mc).devTab(6);
            wb(mc).devTagSmartItem("minecraft:painting");
        });
        afterTags(mc -> { });
        step(mc -> { });
        afterTags(mc -> {
            var s = wb(mc);
            LOG.info("smart painting: pick={} box='{}' candidates={} checked={} live='{}'", s.devTagPick(), s.devTagText(), s.devTagCandidates(), s.devTagCheckedIds(), s.devTagLive());
            check("siblings sharing a tag: that tag is picked", PACK_B.equals(s.devTagPick()) || "foxstweaks_check:pack_a".equals(s.devTagPick()), "pick=" + s.devTagPick());
            check("the pick fills the empty box", s.devTagPick().equals(s.devTagText()), "box='" + s.devTagText() + "'");
            check("candidates are capped at 5", !s.devTagCandidates().isEmpty() && s.devTagCandidates().size() <= 5, s.devTagCandidates().toString());
            var cand = s.devTagCandidate(s.devTagPick());
            check("the pick is a candidate with count and reason", cand != null && cand.has("reason") && cand.has("count") && !cand.get("reason").getAsString().isEmpty(), String.valueOf(cand));
            check("live line says the tag exists", s.devTagLive() != null && s.devTagLive().toLowerCase().contains("exists"), String.valueOf(s.devTagLive()));
            check("the inspected item is checked", s.devTagChecked("minecraft:painting"), "not checked");
            check("siblings already in the tag are not re-checked", !s.devTagChecked("minecraft:lead") && s.devTagAutoChecked() == 0, s.devTagCheckedIds().toString());
            check("nothing written to disk by picking", !Files.exists(tagFile(mc, "foxstweaks_check:painting")) && !String.valueOf(readText(tagFile(mc, PACK_B))).contains("painting"), "file written");
            shot("datawb-tags-smart-painting");
        });
        // Plural/singular reuse: kelp -> the existing crops/kelps, no near-duplicate.
        step(mc -> wb(mc).devTagSmartItem("minecraft:kelp"));
        afterTags(mc -> { });
        step(mc -> { });
        afterTags(mc -> {
            var s = wb(mc);
            LOG.info("smart kelp: pick={} candidates={} live='{}'", s.devTagPick(), s.devTagCandidates(), s.devTagLive());
            var cand = s.devTagCandidate("foxstweaks_check:crops/kelps");
            check("existing plural tag is offered", cand != null && !cand.get("isNew").getAsBoolean(), String.valueOf(s.devTagCandidates()));
            check("no new near-duplicate chip for kelp", !s.devTagCandidates().contains("c:crops/kelp") && !s.devTagCandidates().contains("foxstweaks_check:crops/kelp"), s.devTagCandidates().toString());
            // Typing the singular names the plural.
            s.devTagType("foxstweaks_check:crops/kelp");
        });
        afterTags(mc -> {
            var s = wb(mc);
            var typed = s.devTagTyped();
            LOG.info("smart kelp typed: {} live='{}'", typed, s.devTagLive());
            check("typed near-duplicate names the existing tag", typed != null && typed.has("near") && String.valueOf(typed.get("near")).contains("kelps"), String.valueOf(typed));
            check("live line says new tag", s.devTagLive() != null && s.devTagLive().toLowerCase().contains("new"), String.valueOf(s.devTagLive()));
            check("near-duplicate hint clicks", s.devTagNearClick(), "no hint");
        });
        afterTags(mc -> {
            var s = wb(mc);
            check("clicking the hint uses the existing tag", s.devTagText().endsWith("kelps"), s.devTagText());
        });
        // Different kind: a door beside food is dimmed and not auto-checked; fruit beside fruit is.
        step(mc -> wb(mc).devTagSmartItem("minecraft:apple"));
        afterTags(mc -> { });
        step(mc -> { });
        afterTags(mc -> {
            var s = wb(mc);
            LOG.info("smart apple: pick={} fits door={} why='{}' golden={} checked={}", s.devTagPick(), s.devTagFit("minecraft:oak_door"), s.devTagFitWhy("minecraft:oak_door"), s.devTagFit("minecraft:golden_apple"), s.devTagCheckedIds());
            String door = s.devTagFit("minecraft:oak_door");
            check("a door beside food is marked other kind (when suggested)", door == null || "no".equals(door), String.valueOf(door));
            check("unrelated foods are not auto-checked for an apple", !s.devTagChecked("minecraft:beef") && !s.devTagChecked("minecraft:cod") && s.devTagAutoChecked() <= 8, s.devTagCheckedIds().toString());
            check("the door is not checked",!s.devTagChecked("minecraft:oak_door"), "checked");
            check("the door has a reason", door == null || !s.devTagFitWhy("minecraft:oak_door").isEmpty(), "no reason");
            check("the other food is not dimmed", !"no".equals(s.devTagFit("minecraft:golden_apple")), String.valueOf(s.devTagFit("minecraft:golden_apple")));
            shot("datawb-tags-smart-apple");
        });
        // No signal: nothing filled.
        step(mc -> wb(mc).devTagSmartItem("minecraft:debug_stick"));
        afterTags(mc -> { });
        step(mc -> { });
        afterTags(mc -> {
            var s = wb(mc);
            LOG.info("smart debug_stick: pick='{}' box='{}' candidates={}", s.devTagPick(), s.devTagText(), s.devTagCandidates());
            check("no signal: the box stays empty", s.devTagText().isEmpty() && s.devTagPick().isEmpty(), "box='" + s.devTagText() + "' pick='" + s.devTagPick() + "'");
            check("no signal: no auto-checks", s.devTagAutoChecked() == 0, String.valueOf(s.devTagAutoChecked()));
        });
        // Folder convention: spyglass sits in c:foxcheck, a folder with three children; chips come from it.
        step(mc -> wb(mc).devTagSmartItem("minecraft:spyglass"));
        afterTags(mc -> { });
        step(mc -> { });
        afterTags(mc -> {
            var s = wb(mc);
            LOG.info("smart spyglass: pick='{}' candidates={}", s.devTagPick(), s.devTagCandidates());
            check("a candidate list is offered for a known item", s.devTagCandidates().size() <= 5, s.devTagCandidates().toString());
            // A new tag in the c:foxcheck folder: its siblings already in c:foxcheck/a|b|c are checked for the user, one click undoes them.
            s.devTagType("c:foxcheck/spyglass");
        });
        afterTags(mc -> { });
        step(mc -> { });
        afterTags(mc -> {
            var s = wb(mc);
            LOG.info("smart spyglass typed: checked={} auto={} fit(clock)={}", s.devTagCheckedIds(), s.devTagAutoChecked(), s.devTagFit("minecraft:clock"));
            check("siblings in sibling tags are auto-checked", s.devTagChecked("minecraft:clock") && s.devTagChecked("minecraft:compass") && s.devTagChecked("minecraft:shears"), s.devTagCheckedIds().toString());
            check("auto count is three", s.devTagAutoChecked() == 3, String.valueOf(s.devTagAutoChecked()));
            check("auto-check has a reason", !s.devTagFitWhy("minecraft:clock").isEmpty(), "no reason");
            check("Add stays unclicked: nothing written", !Files.exists(tagFile(mc, "c:foxcheck/spyglass")), "file exists");
            check("Add label counts the auto rows", s.devTagAddLabel().contains("4"), s.devTagAddLabel());
            shot("datawb-tags-smart-auto");
            int before = s.devTagCheckedCount();
            check("Uncheck auto clicks", s.devTagUndoAuto(), "no link");
            check("Uncheck auto drops them", s.devTagCheckedCount() == before - 3 && s.devTagAutoChecked() == 0, before + " -> " + s.devTagCheckedIds());
            check("the inspected item stays checked", s.devTagChecked("minecraft:spyglass"), "unchecked");
            // The user can re-check one by hand and it survives a refresh.
            check("manual re-check", s.devTagCheck("minecraft:clock"), "row not found");
            s.devTagType("c:foxcheck/spyglass");
        });
        afterTags(mc -> { });
        step(mc -> { });
        afterTags(mc -> {
            var s = wb(mc);
            check("a manual check survives, undone auto stays undone", s.devTagChecked("minecraft:clock") && !s.devTagChecked("minecraft:compass"), s.devTagCheckedIds().toString());
            s.devTagType("");
            // Pick for me refills a cleared box; a chip click sets the box.
            s.devTagType("");
        });
        afterTags(mc -> {
            var s = wb(mc);
            check("Pick for me clicks", s.devTagPickClick(), "no button");
        });
        afterTags(mc -> {
            var s = wb(mc);
            check("Pick for me fills the box when there is a pick", s.devTagPick().isEmpty() || s.devTagPick().equals(s.devTagText()), "pick='" + s.devTagPick() + "' box='" + s.devTagText() + "'");
            check("Pick for me status names the tag", s.devTagText().isEmpty() || s.devStatus().contains(s.devTagText()), "status='" + s.devStatus() + "' box='" + s.devTagText() + "'");
            var cands = s.devTagCandidates();

            if (!cands.isEmpty()) {
                String last = cands.get(cands.size() - 1);
                check("chip click fills the box", s.devTagChipClick(last) && s.devTagText().equals(last), "box='" + s.devTagText() + "' want " + last);
            }
        });
        afterTags(mc -> {
            var s = wb(mc);
            check("smart layout fits", s.devTagSmartProblems().isEmpty() && s.devLayoutProblems().isEmpty(), s.devTagSmartProblems() + " " + s.devLayoutProblems());
            // By tag (tag-first view) with the smart flow on: the reply is clean and the screen still lays out.
            s.devTagOpen(PACK_B);
        });
        afterTags(mc -> {
            var s = wb(mc);
            check("by tag with smart on: no error", !s.devTagDetail().has("error"), String.valueOf(s.devTagDetail()));
            check("by tag with smart on: members listed", s.devTagMembers().contains("minecraft:lead"), s.devTagMembers().toString());
            check("by tag with smart on: layout fits", s.devLayoutProblems().isEmpty() && s.devTagSmartProblems().isEmpty(), s.devLayoutProblems() + " " + s.devTagSmartProblems());
            // Blocks with the smart flow on: the block registry answers without error.
            s.devTagToggleRegistry();
            s.devTagSmartItem("minecraft:oak_log");
        });
        afterTags(mc -> { });
        step(mc -> { });
        afterTags(mc -> {
            var s = wb(mc);
            LOG.info("smart block oak_log: pick='{}' candidates={}", s.devTagPick(), s.devTagCandidates());
            check("block smart: no error", !s.devTagDetail().has("error"), String.valueOf(s.devTagDetail()));
            check("block smart: block registry", "block".equals(str(s.devTagDetail(), "registry")), String.valueOf(s.devTagDetail().get("registry")));
            check("block smart: candidates capped", s.devTagCandidates().size() <= 5, s.devTagCandidates().toString());
            s.devTagToggleRegistry();
            DataWorkbenchScreen.devTagAuto(false);
        });
    }

    // ---- text box focus across widget rebuilds ----

    /** A file {@code focus-only.flag} in the game dir runs just the focus cases (no Botany Pots work). */
    private static boolean focusOnly(Minecraft mc) {
        return Files.exists(mc.gameDirectory.toPath().resolve("focus-only.flag"));
    }

    private static Object capBox;

    /** Real click on a widget, as the mouse would do it: focus follows through the screen. */
    private static void clickBox(DataWorkbenchScreen s, net.minecraft.client.gui.components.AbstractWidget w) {
        double x = w.getX() + 4;
        double y = w.getY() + 4;
        s.mouseClicked(x, y, 0);
        s.mouseReleased(x, y, 0);
    }

    private static void typeChars(DataWorkbenchScreen s, String text) {
        for (char c : text.toCharArray())
            s.charTyped(c, 0);
    }

    private static void pressKey(DataWorkbenchScreen s, int key, int times) {
        for (int i = 0; i < times; i++) {
            s.keyPressed(key, 0, 0);
            s.keyReleased(key, 0, 0);
        }
    }

    private static boolean focusedIs(DataWorkbenchScreen s, Object w) {
        return w != null && s.devFocused() == w && ((net.minecraft.client.gui.components.events.GuiEventListener) w).isFocused();
    }

    /** The box's text, cursor and focus are right, and it is (not) the box we held before the rebuild. */
    private static void boxState(String name, DataWorkbenchScreen s, net.minecraft.client.gui.components.EditBox box, Object old, String text, int cursor) {
        check(name + ": rebuild replaced the box", box != null && box != old, "same or missing box");
        check(name + ": replacement is focused", focusedIs(s, box), "focused=" + s.devFocused());
        check(name + ": text kept '" + text + "'", box != null && text.equals(box.getValue()), box == null ? "null" : "'" + box.getValue() + "'");
        check(name + ": cursor kept at " + cursor, box != null && box.getCursorPosition() == cursor, box == null ? "null" : "cursor " + box.getCursorPosition());
    }

    private static void focusSteps() {
        // 1. Item id box on the main tab, forced rebuilds mid-word, then an arrow key and an insert mid-text.
        step(mc -> {
            var s = wb(mc);
            var b = s.devBox("Item id");
            b.setValue("");
            clickBox(s, b);
            check("1 click focuses the item id box", focusedIs(s, b), "focused=" + s.devFocused());
            typeChars(s, "minecraft:w");
            s.devRebuild();
            var nb = s.devBox("Item id");
            boxState("1 item id after rebuild", s, nb, b, "minecraft:w", 11);
            typeChars(s, "heat_seeds");
            check("1 typed text continues in order", "minecraft:wheat_seeds".equals(nb.getValue()), nb.getValue());
            pressKey(s, GLFW.GLFW_KEY_LEFT, 5);
            s.devRebuild();
            var nb2 = s.devBox("Item id");
            boxState("1 item id mid-text after rebuild", s, nb2, nb, "minecraft:wheat_seeds", 16);
            typeChars(s, "X");
            check("1 insert lands at the kept cursor", "minecraft:wheat_Xseeds".equals(nb2.getValue()), nb2.getValue());
            shot("datawb-focus-1-item");
        });

        // 2. Tab switch: the item id box exists on every tab, so it keeps focus through the switch.
        step(mc -> {
            var s = wb(mc);
            var b = s.devBox("Item id");
            b.setValue("");
            clickBox(s, b);
            typeChars(s, "min");
            s.devTab(1);
            var nb = s.devBox("Item id");
            boxState("2 item id after tab 1", s, nb, b, "min", 3);
            typeChars(s, "ecraft");
            check("2 typing after the switch continues", "minecraft".equals(nb.getValue()), nb.getValue());
            s.devTab(2);
            var n2 = s.devBox("Item id");
            boxState("2 item id after tab 2", s, n2, nb, "minecraft", 9);
            s.devTab(0);
            var n3 = s.devBox("Item id");
            boxState("2 item id back on tab 0", s, n3, n2, "minecraft", 9);
            typeChars(s, ":x");
            check("2 text after three switches", "minecraft:x".equals(n3.getValue()), n3.getValue());
            shot("datawb-focus-2-tabs");
        });

        // 3. A real server reply lands while the item id box is being typed in.
        step(mc -> {
            var s = wb(mc);
            var b = s.devBox("Item id");
            b.setValue("");
            clickBox(s, b);
            typeChars(s, "min");
            s.devRecipeMode("search", "zzz");
            capBox = s.devBox("Item id");
            check("3 focus survives devRecipeMode's own rebuild", focusedIs(s, capBox), "focused=" + s.devFocused());
            typeChars(s, "ec");
        });
        STEPS.add(new Step(() -> Minecraft.getInstance().screen instanceof DataWorkbenchScreen s && s.devRecipeList() != null && s.devBox("Item id") != capBox, mc -> {
            var s = wb(mc);
            var nb = s.devBox("Item id");
            boxState("3 item id after a real reply", s, nb, capBox, "minec", 5);
            typeChars(s, "raft");
            check("3 typing after the reply continues", "minecraft".equals(nb.getValue()), nb.getValue());
            shot("datawb-focus-3-reply");
            nb.setValue("");
            s.devRecipeMode("item", "");
        }));

        searchCase("4 Recipes search", 2, "Search", "wh", "ea");
        if (market)
            searchCase("5 Market search", 5, "Search", "wh", "ea");
        searchCase("6 Tags search", 6, "Search tags", "wh", "ea");
        searchCase("7 Broken search", 4, "Search", "wh", "ea");

        // 8. A "Search" box on one tab must not steal focus on another tab that has a box with the same label.
        step(mc -> {
            var s = wb(mc);
            s.devTab(2);
            var b = s.devBox("Search");
            clickBox(s, b);
            check("8 recipes search focused", focusedIs(s, b), "focused=" + s.devFocused());
            s.devTab(3);
            var other = s.devBox("Search");
            check("8 Missing tab's Search box is not focused by the switch", other != null && !focusedIs(s, other), "focused=" + s.devFocused());
        });

        // 9. The multi-line recipe editor (not an EditBox).
        step(mc -> {
            var s = wb(mc);
            s.devTab(2);
            check("9 Code & files opens", s.devPress("Code & files"), "no button");
            var mb = s.devRecipeBox();
            check("9 recipe editor exists", mb != null, "null");
            clickBox(s, mb);
            check("9 click focuses the recipe editor", focusedIs(s, mb), "focused=" + s.devFocused());
            typeChars(s, "{\"a\":1}");
            check("9 recipe text typed", "{\"a\":1}".equals(s.devRecipeText()), s.devRecipeText());
            s.devRebuild();
            var nm = s.devRecipeBox();
            check("9 rebuild replaced the recipe editor", nm != null && nm != mb, "same or missing");
            check("9 replacement recipe editor is focused", focusedIs(s, nm), "focused=" + s.devFocused());
            check("9 recipe editor cursor kept at 7", nm != null && nm.textField.cursor() == 7, nm == null ? "null" : "cursor " + nm.textField.cursor());
            typeChars(s, "2");
            check("9 typing continues", "{\"a\":1}2".equals(nm.getValue()), nm.getValue());
            pressKey(s, GLFW.GLFW_KEY_LEFT, 3);
            s.devRebuild();
            var nm2 = s.devRecipeBox();
            check("9 mid-text cursor kept at 5", nm2 != null && nm2.textField.cursor() == 5 && focusedIs(s, nm2), nm2 == null ? "null" : "cursor " + nm2.textField.cursor() + " focused=" + s.devFocused());
            typeChars(s, "Z");
            check("9 insert lands at the kept cursor", "{\"a\":Z1}2".equals(nm2.getValue()), nm2.getValue());
            shot("datawb-focus-9-recipe-editor");
        });
    }

    /** Types into a tab's search box; its debounce asks the server and the reply rebuilds the widgets; then keeps typing. */
    private static void searchCase(String name, int tab, String label, String first, String second) {
        step(mc -> wb(mc).devTab(tab));
        STEPS.add(new Step(() -> Minecraft.getInstance().screen instanceof DataWorkbenchScreen s && s.devBox(label) != null && !s.devWaiting(), mc -> {
            var s = wb(mc);
            var b = s.devBox(label);
            clickBox(s, b);
            check(name + ": click focuses the search box", focusedIs(s, b), "focused=" + s.devFocused());
            typeChars(s, first);
            capBox = b;
        }));
        STEPS.add(new Step(() -> Minecraft.getInstance().screen instanceof DataWorkbenchScreen s && s.devBox(label) != null && s.devBox(label) != capBox && !s.devWaiting(), mc -> {
            var s = wb(mc);
            var nb = s.devBox(label);
            boxState(name + " after the reply rebuild", s, nb, capBox, first, first.length());
            typeChars(s, second);
            check(name + ": typing after the rebuild continues", (first + second).equals(nb.getValue()) && nb.getCursorPosition() == (first + second).length(),
                    "'" + nb.getValue() + "' cursor " + nb.getCursorPosition());
            shot("datawb-focus-" + name.charAt(0));
        }));
    }

    private static boolean packMode() {
        return ModList.get().isLoaded("actuallyadditions") && ModList.get().isLoaded("croptopia") && ModList.get().isLoaded("tropicraft");
    }

    /** A file with a #tag reference and an {id, required} entry: both survive saves, the reference is a removable row. */
    private static void compoundSteps() {
        step(mc -> wb(mc).devTagOpen(COMPOUND_TAG));
        afterTags(mc -> {
            var s = wb(mc);
            var m = s.devTagMembers();
            check("tag reference is a #ns:tag row first", !m.isEmpty() && m.get(0).equals("#minecraft:fishes"), m.toString());
            check("members include the referenced tag's items and both plain entries", m.contains("minecraft:cod") && m.contains("minecraft:torchflower_seeds") && m.contains("minecraft:pitcher_pod"), m.toString());
            s.devTagView(false);
            shot("datawb-tags-4-compound");
            s.devTagItem("minecraft:melon_seeds", COMPOUND_TAG);
        });
        afterTags(mc -> {
            var s = wb(mc);
            check("melon seeds pre-checked", s.devTagChecked("minecraft:melon_seeds"), "not checked");
            s.devTagAdd();
        });
        afterTags(mc -> {
            String json = String.valueOf(readText(tagFile(mc, COMPOUND_TAG)));
            check("save kept the tag reference and the optional entry", json.contains("#minecraft:fishes") && json.contains("\"required\": false")
                    && json.contains("melon_seeds"), json);
            wb(mc).devTagOpen(COMPOUND_TAG);
        });
        afterTags(mc -> {
            var s = wb(mc);
            check("reference row Remove clicks", s.devTagRowButton("#minecraft:fishes"), "row not found");
        });
        afterTags(mc -> {
            var s = wb(mc);
            String json = String.valueOf(readText(tagFile(mc, COMPOUND_TAG)));
            check("removing the reference keeps the rest", !json.contains("#minecraft:fishes") && json.contains("\"required\": false") && json.contains("melon_seeds"), json);
            check("reference row gone", !s.devTagMembers().contains("#minecraft:fishes"), s.devTagMembers().toString());
            check("Undo on the compound tag clicks", s.devTagUndo(), "no active Undo");
        });
        afterTags(mc -> {
            String json = String.valueOf(readText(tagFile(mc, COMPOUND_TAG)));
            check("Undo of a pre-existing tag of ours leaves an empty marker", json.contains("\"replace\": true") && !json.contains("melon"), json);
        });
    }

    /** Unify three seeds, then rewrite the recipes that name them to take the tag. */
    private static void replaceSteps() {
        step(mc -> wb(mc).devTagItem("minecraft:wheat_seeds", SEEDS_TAG));
        afterTags(mc -> {
            var s = wb(mc);
            check("check beetroot for the replace run", s.devTagCheck("minecraft:beetroot_seeds"), "row not found");
            check("check melon for the replace run", s.devTagCheck("minecraft:melon_seeds"), "row not found");
            s.devTagAdd();
        });
        afterTags(mc -> {
            var s = wb(mc);
            String json = String.valueOf(readText(tagFile(mc, SEEDS_TAG)));
            check("a later Save merges into the marker (replace stays on)", json.contains("\"replace\": true") && json.contains("wheat_seeds") && json.contains("melon_seeds"), json);
            serverCheck(mc, "seeds are live in the tag again", p -> live(p, SEEDS_TAG, "minecraft:melon_seeds"));
            serverCheck(mc, "rep_a takes only beetroot seeds before", p -> takes(p, REP_A, 0, "minecraft:beetroot_seeds") && !takes(p, REP_A, 0, "minecraft:melon_seeds"));
            s.devTagView(false);
            check("Replace in recipes is on", s.devTagReplaceEnabled(), "disabled");
            shot("datawb-tags-5-replace");
            s.devTagReplace();
        });
        afterTags(mc -> {
            var s = wb(mc);
            // The pack's own mods may have more recipes that name these seeds: the two fixtures are the minimum, the one that makes a seed is left out.
            check("preview counts at least the two fixture recipes", s.devTagRepCount() >= 2, s.devStatus() + " / " + s.devTagRepCount());
            check("preview says so and leaves the seed-making recipe out", s.devStatus().contains(" recipes will change") && s.devStatus().contains("make one of the items"), s.devStatus());
            check("button asks to confirm", String.valueOf(s.devTagReplaceLabel()).startsWith("Confirm (" + s.devTagRepCount()), s.devTagReplaceLabel());
            serverCheck(mc, "preview wrote nothing", p -> takes(p, REP_A, 0, "minecraft:beetroot_seeds") && !takes(p, REP_A, 0, "minecraft:melon_seeds"));
            s.devTagReplace();
            check("second click waits for the server", s.devWaiting(), "not waiting");
        });
        afterTags(mc -> {
            var s = wb(mc);
            check("replace reports and reloads", s.devStatus().startsWith("Replaced the items with #") && s.devStatus().contains("reloaded"), s.devStatus());
            String store = String.valueOf(readText(mc.gameDirectory.toPath().resolve(STORE)));
            check("store holds both overrides with the tag", store.contains("foxstweaks_check:rep_a") && store.contains("foxstweaks_check:rep_b")
                    && store.contains("\"tag\": \"" + SEEDS_TAG + "\"") && !store.contains("rep_self"), store);
            serverCheck(mc, "rep_a now takes melon seeds (any member)", p -> takes(p, REP_A, 0, "minecraft:melon_seeds") && takes(p, REP_A, 0, "minecraft:wheat_seeds"));
            serverCheck(mc, "rep_b alternatives array rewritten", p -> takes(p, REP_B, 0, "minecraft:beetroot_seeds") && takes(p, REP_B, 0, "minecraft:pumpkin_seeds"));
            serverCheck(mc, "the recipe that makes a seed is untouched", p -> !takes(p, REP_SELF, 0, "minecraft:melon_seeds") && takes(p, REP_SELF, 0, "minecraft:wheat_seeds"));
            serverCheck(mc, "stone ingredient untouched", p -> takes(p, REP_A, 1, "minecraft:stone") && !takes(p, REP_A, 1, "minecraft:melon_seeds"));
            // Undo per recipe, through the recipe save path's own undo.
            serverCheck(mc, "per-recipe undo works", p -> {
                try {
                    boolean all = true;

                    for (String id : new java.util.ArrayList<>(dev.watdafawx.foxstweaks.datawb.RecipeWorkbench.ownEdits(p.server).keySet()))
                        all &= dev.watdafawx.foxstweaks.datawb.RecipeWorkbench.undo(p.server, dev.watdafawx.foxstweaks.datawb.DataWorkbench.Target.KUBEJS, ResourceLocation.parse(id));

                    return all;
                } catch (IOException e) {
                    return false;
                }
            });
            check("undo emptied the store", !String.valueOf(readText(mc.gameDirectory.toPath().resolve(STORE))).contains("foxstweaks_check:rep_"), "still listed");
            check("Undo the seeds tag", s.devTagUndo(), "no active Undo");
        });
        afterTags(mc -> { });
    }

    /** Block tags: switch the registry, unify two log blocks, undo, browse a vanilla block tag. */
    private static void blockSteps() {
        step(mc -> {
            var s = wb(mc);
            check("registry switch starts on Items", "Items".equals(s.devTagRegistryLabel()), s.devTagRegistryLabel());
            s.devTagToggleRegistry();
            check("registry switch now says Blocks", "Blocks".equals(s.devTagRegistryLabel()), s.devTagRegistryLabel());
            s.devTagItem("minecraft:oak_log", LOGS_TAG);
        });
        afterTags(mc -> {
            var s = wb(mc);
            check("block reply has no error", !s.devTagDetail().has("error"), String.valueOf(s.devTagDetail()));
            check("block reply is for the block registry", "block".equals(str(s.devTagDetail(), "registry")), String.valueOf(s.devTagDetail().get("registry")));
            var sug = s.devTagSuggestions();
            check("block suggestions share name words", sug.contains("minecraft:stripped_oak_log"), sug.toString());
            check("block suggestions list blocks with their tags", s.devTagItemTags().contains("minecraft:logs") || s.devTagItemTags().contains("minecraft:oak_logs"), s.devTagItemTags().toString());
            check("block self is pre-checked", s.devTagChecked("minecraft:oak_log"), "not checked");
            check("check stripped oak log", s.devTagCheck("minecraft:stripped_oak_log"), "row not found");
            check("Replace in recipes is off for blocks", !s.devTagReplaceEnabled(), "enabled");
            shot("datawb-tags-6-blocks");
            s.devTagAdd();
        });
        afterTags(mc -> {
            var s = wb(mc);
            String json = String.valueOf(readText(tagFile(mc, LOGS_TAG, "block")));
            check("block tag file is under tags/block", json.contains("foxstweaks_workbench") && json.contains("minecraft:oak_log") && json.contains("minecraft:stripped_oak_log"), json);
            check("no item tag file was written", !Files.exists(tagFile(mc, LOGS_TAG, "item")), "item file exists");
            serverCheck(mc, "server block tag has oak log", p -> liveBlock(LOGS_TAG, "minecraft:oak_log"));
            serverCheck(mc, "server block tag has stripped oak log", p -> liveBlock(LOGS_TAG, "minecraft:stripped_oak_log"));
            s.devTagView(false);
            check("block members listed", s.devTagMembers().size() == 2, s.devTagMembers().toString());
            check("block member Remove clicks", s.devTagRowButton("minecraft:stripped_oak_log"), "row not found");
        });
        afterTags(mc -> {
            var s = wb(mc);
            serverCheck(mc, "removed block left the server tag", p -> !liveBlock(LOGS_TAG, "minecraft:stripped_oak_log") && liveBlock(LOGS_TAG, "minecraft:oak_log"));
            check("Undo the block tag", s.devTagUndo(), "no active Undo");
        });
        afterTags(mc -> {
            String json = String.valueOf(readText(tagFile(mc, LOGS_TAG, "block")));
            check("block Undo leaves an empty marker", json.contains("\"replace\": true") && json.contains("\"values\": []"), json);
            serverCheck(mc, "block tag is empty after the reload", p -> !liveBlock(LOGS_TAG, "minecraft:oak_log"));
            wb(mc).devTagOpen("minecraft:logs");
        });
        afterTags(mc -> {
            var s = wb(mc);
            check("By tag lists a vanilla block tag's blocks", s.devTagMembers().contains("minecraft:oak_log"), s.devTagMembers().toString());
            shot("datawb-tags-7-blocks-bytag");
            s.devTagToggleRegistry();
            check("registry switch back to Items", "Items".equals(s.devTagRegistryLabel()), s.devTagRegistryLabel());
        });
        step(mc -> { });
    }

    /** Real mods from the pack (only with their jars in run-datawb/mods): coffee beans from three mods. */
    private static void packSteps() {
        step(mc -> wb(mc).devTab(6));
        step(mc -> wb(mc).devTagItem("actuallyadditions:coffee_beans", COFFEE_TAG));
        afterTags(mc -> {
            var s = wb(mc);
            var sug = s.devTagSuggestions();
            check("pack: Croptopia's coffee beans suggested for AA's", sug.contains("croptopia:coffee_beans"), sug.toString());
            check("pack: Tropicraft's raw coffee bean suggested", sug.contains("tropicraft:raw_coffee_bean"), sug.toString());
            check("pack: names offer a coffee tag", s.devTagNames().stream().anyMatch(n -> n.contains("coffee")), s.devTagNames().toString());
            s.devTagCheck("croptopia:coffee_beans");
            s.devTagCheck("tropicraft:raw_coffee_bean");
            shot("datawb-tags-8-pack-coffee");
            s.devTagAdd();
        });
        afterTags(mc -> {
            serverCheck(mc, "pack: AA beans under c:crops/coffee", p -> live(p, COFFEE_TAG, "actuallyadditions:coffee_beans"));
            serverCheck(mc, "pack: Croptopia beans under c:crops/coffee", p -> live(p, COFFEE_TAG, "croptopia:coffee_beans"));
            serverCheck(mc, "pack: Tropicraft beans under c:crops/coffee", p -> live(p, COFFEE_TAG, "tropicraft:raw_coffee_bean"));
            check("pack: Undo the coffee tag", wb(mc).devTagUndo(), "no active Undo");
        });
        afterTags(mc -> serverCheck(mc, "pack: coffee tag empty after Undo", p -> !live(p, COFFEE_TAG, "croptopia:coffee_beans")));

        if (!market)
            return;

        step(mc -> {
            wb(mc).devTab(5);
            wb(mc).devMarketSearch("coffee");
        });
        afterMarket(mc -> {
            var s = wb(mc);
            check("pack market: AA coffee beans are unsold", s.devMarketIds().contains("actuallyadditions:coffee_beans"), s.devMarketIds().toString());
            serverCheck(mc, "pack market: no recipe for them yet", p -> p.server.getRecipeManager().byKey(MarketWorkbench.recipeId(item("actuallyadditions:coffee_beans"))).isEmpty());
            check("pack market: row Add clicks", s.devMarketClick("actuallyadditions:coffee_beans"), "row not found");
        });
        afterMarket(mc -> {
            var s = wb(mc);
            ResourceLocation id = MarketWorkbench.recipeId(item("actuallyadditions:coffee_beans"));
            serverCheck(mc, "pack market: server RecipeManager has the farmingforblockheads:market recipe", p -> p.server.getRecipeManager().byKey(id)
                    .map(h -> "farmingforblockheads:market".equals(String.valueOf(BuiltInRegistries.RECIPE_TYPE.getKey(h.value().getType())))).orElse(false));
            check("pack market: left the unsold list", !s.devMarketIds().contains("actuallyadditions:coffee_beans"), s.devMarketIds().toString());
            s.devMarketSearch("");
            s.devMarketMode("sold");
            s.devMarketSearch("coffee");
        });
        afterMarket(mc -> {
            var s = wb(mc);
            check("pack market: Sold list has it", s.devMarketIds().contains("actuallyadditions:coffee_beans"), s.devMarketIds().toString());
            check("pack market: Remove clicks", s.devMarketClick("actuallyadditions:coffee_beans"), "row not found");
        });
        afterMarket(mc -> {
            var s = wb(mc);
            serverCheck(mc, "pack market: recipe gone after Remove", p -> p.server.getRecipeManager().byKey(MarketWorkbench.recipeId(item("actuallyadditions:coffee_beans"))).isEmpty());
            s.devMarketSearch("");
            s.devMarketMode("unsold");
        });
        afterMarket(mc -> wb(mc).devTab(6));
    }

    private static final String PICK = "minecraft:iron_pickaxe";
    private static final String BUCKET = "minecraft:bucket";

    private static boolean marketLive(Minecraft mc, ResourceLocation id) {
        var server = mc.getSingleplayerServer();
        try {
            return server.submit(() -> server.getRecipeManager().byKey(id)
                    .map(h -> "farmingforblockheads:market".equals(String.valueOf(BuiltInRegistries.RECIPE_TYPE.getKey(h.value().getType())))).orElse(false)).get();
        } catch (Exception e) {
            return false;
        }
    }

    /** Market tab, Any item scope: search the whole registry, add and remove non-plants, paging, Held, inspected prefill. */
    private static void marketAnySteps() {
        step(mc -> {
            wb(mc).devTab(5);
            wb(mc).devMarketScope("any");
        });
        afterMarket(mc -> {
            var s = wb(mc);
            JsonObject m = s.devMarket();
            check("any: reply is the Any scope", "any".equals(str(m, "scope")), String.valueOf(m.get("scope")));
            check("any: empty search is capped to one page of 100", s.devMarketIds().size() == 100, String.valueOf(s.devMarketIds().size()));
            check("any: total counts the whole registry", m.get("total").getAsInt() > 500, String.valueOf(m.get("total")));
            shot("datawb-market-any-1-empty");
            s.devMarketScrollEnd();
        });
        // Scrolling to the end of the page asks the server for the next one.
        STEPS.add(new Step(() -> Minecraft.getInstance().screen instanceof DataWorkbenchScreen s && s.devMarket() != null && !s.devWaiting()
                && s.devMarketIds().size() > 100, mc -> {
            var s = wb(mc);
            check("any: scrolling to the end loads the next page", s.devMarketIds().size() == 200, String.valueOf(s.devMarketIds().size()));
            s.devMarketSearch("iron_pickaxe");
        }));
        afterMarket(mc -> {
            var s = wb(mc);
            check("any: search finds a non-plant by id and ranks it first", !s.devMarketIds().isEmpty() && PICK.equals(s.devMarketIds().get(0)), s.devMarketIds().toString());
            serverCheck(mc, "any: iron pickaxe has no market entry yet", p -> p.server.getRecipeManager().byKey(MarketWorkbench.recipeId(item(PICK))).isEmpty());
            s.devMarketSearch("Iron Pickaxe");
        });
        afterMarket(mc -> {
            var s = wb(mc);
            check("any: search by display name finds it too", s.devMarketIds().contains(PICK), s.devMarketIds().toString());
            s.devMarketSearch("iron_pickaxe");
        });
        afterMarket(mc -> {
            var s = wb(mc);
            shot("datawb-market-any-2-pickaxe");
            check("any: Add (Auto category) clicks", s.devMarketClick(PICK), "row not found");
            check("any: Add waits for the server", s.devWaiting(), "not waiting");
        });
        afterMarket(mc -> {
            var s = wb(mc);
            ResourceLocation id = MarketWorkbench.recipeId(item(PICK));
            check("any: Add reports and reloads", s.devStatus().startsWith("Added 1 item") && s.devStatus().contains("reloaded"), s.devStatus());
            String json = String.valueOf(readText(file(mc, "kubejs", id)));
            check("any: recipe file is a market recipe in the Other category", json.contains("farmingforblockheads:market") && json.contains("farmingforblockheads:other")
                    && json.contains(PICK) && json.contains("foxstweaks:workbench"), json);
            check("any: server RecipeManager knows the market recipe", marketLive(mc, id), "not live");
            check("any: Unsold-only list dropped it", !s.devMarketIds().contains(PICK), s.devMarketIds().toString());
            s.devMarketSearch("iron");
            s.devMarketMode("all");
        });
        afterMarket(mc -> {
            var s = wb(mc);
            List<String> ids = s.devMarketIds();
            int sold = ids.indexOf(PICK);
            check("any: All view lists the sold item", sold >= 0, ids.toString());
            check("any: sold items come after unsold ones", sold == ids.size() - 1 || sold > 0 && !ids.get(0).equals(PICK), ids.toString());
            s.devMarketScrollTo(PICK);
            check("any: Remove clicks on the sold row", s.devMarketClick(PICK), "row not found");
        });
        afterMarket(mc -> {
            var s = wb(mc);
            ResourceLocation id = MarketWorkbench.recipeId(item(PICK));
            check("any: Remove reports and reloads", s.devStatus().startsWith("Removed 1 item") && s.devStatus().contains("reloaded"), s.devStatus());
            check("any: our file deleted", !Files.exists(file(mc, "kubejs", id)), "still there");
            check("any: recipe gone from the server", !marketLive(mc, id), "still live");
            s.devMarketMode("unsold");
            s.devMarketSearch("minecraft:bucket");
        });
        // Add all (two clicks) for a second non-plant, then Remove through the All view.
        afterMarket(mc -> {
            var s = wb(mc);
            check("any: bucket search is narrow and lists it", s.devMarketIds().contains(BUCKET) && s.devMarketIds().size() <= 3, s.devMarketIds().toString());
            s.devMarketAddAll();
            check("any: first Add all press only arms", !s.devWaiting() && String.valueOf(s.devMarketAddAllLabel()).startsWith("Confirm"), s.devMarketAddAllLabel());
            s.devMarketAddAll();
            check("any: second press sends", s.devWaiting(), "not waiting");
        });
        afterMarket(mc -> {
            var s = wb(mc);
            ResourceLocation id = MarketWorkbench.recipeId(item(BUCKET));
            check("any: Add all reports and reloads", s.devStatus().startsWith("Added ") && s.devStatus().contains("reloaded"), s.devStatus());
            check("any: bucket is live", marketLive(mc, id), "not live");
            s.devMarketMode("all");
        });
        afterMarket(mc -> {
            var s = wb(mc);
            check("any: bucket Remove clicks", s.devMarketClick(BUCKET), "row not found");
        });
        afterMarket(mc -> {
            ResourceLocation id = MarketWorkbench.recipeId(item(BUCKET));
            check("any: bucket gone after Remove", !marketLive(mc, id) && !Files.exists(file(mc, "kubejs", id)), "still there");
            // Held: put a compass in the main hand, wait a few ticks for the client to see it.
            serverCheck(mc, "any: give a held item", p -> {
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COMPASS));
                return true;
            });
        });
        for (int i = 0; i < 6; i++)
            step(mc -> { });
        step(mc -> {
            var s = wb(mc);
            s.devMarketScope("plants");
            check("held: Held button works", s.devMarketHeld(), "button off");
        });
        afterMarket(mc -> {
            var s = wb(mc);
            check("held: switches to the Any scope with the item's name", "any".equals(str(s.devMarket(), "scope")) && "Compass".equals(s.devMarketQuery()), s.devMarketQuery());
            check("held: the held item is listed first", !s.devMarketIds().isEmpty() && "minecraft:compass".equals(s.devMarketIds().get(0)), s.devMarketIds().toString());
            serverCheck(mc, "held: clear the hand", p -> {
                p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                return true;
            });
            // Inspected prefill: inspect a clock, leave the tab and come back with an empty search.
            s.devTab(2);
            s.devMarketSearch("");
            s.devInspect("minecraft:clock");
            s.devTab(5);
        });
        afterMarket(mc -> {
            var s = wb(mc);
            check("inspected: Market search defaults to the inspected item's name", "Clock".equals(s.devMarketQuery()), s.devMarketQuery());
            check("inspected: it is listed first in the Any scope", !s.devMarketIds().isEmpty() && "minecraft:clock".equals(s.devMarketIds().get(0)), s.devMarketIds().toString());
            s.devMarketScope("plants");
        });
        afterMarket(mc -> {
            var s = wb(mc);
            check("plants scope is back and unchanged", "plants".equals(str(s.devMarket(), "scope")) && "unsold".equals(str(s.devMarket(), "mode")), String.valueOf(s.devMarket().get("scope")));
            check("plants scope lists plants, not the whole registry", s.devMarket().get("total").getAsInt() < 3000 && !s.devMarketIds().contains(PICK), s.devMarketIds().toString());
            s.devTab(2);
        });
        afterRecipe(mc -> { });
    }

    private static void cleanFiles(Minecraft mc) {
        Path game = mc.gameDirectory.toPath();
        for (String rel : List.of(STORE, SCRIPT, FIXTURE, BROKEN_DIR, "kubejs/data/foxstweaks/recipe/workbench", "kubejs/data/foxstweaks/market_presets",FISH_TAG,"kubejs/data/botanypots/recipe/minecraft/crop/wheat.json",
                "kubejs/data/c/tags/item/foxcheck.json", "kubejs/data/c/tags/item/foxcheck",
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
