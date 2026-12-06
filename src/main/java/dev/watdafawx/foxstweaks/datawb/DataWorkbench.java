package dev.watdafawx.foxstweaks.datawb;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

import org.slf4j.Logger;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.datawb.compat.BotanyPotsWorkbench;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;

/**
 * Server half of the Data Workbench: inspects an item (tags, recipes that use or make it, Botany Pots status) and
 * writes/deletes recipe files in one of several datapack locations, then reloads data the way {@code /reload} does.
 *
 * <p>Everything crosses the network as one JSON string (see {@link DataWorkbenchNetwork}), so new sections can be
 * added without a protocol change. Botany Pots types live only in {@link BotanyPotsWorkbench}, reached behind
 * {@code isLoaded("botanypots")}.
 */
public final class DataWorkbench {
    private static final Logger LOG = LogUtils.getLogger();
    static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Gson COMPACT = new GsonBuilder().disableHtmlEscaping().create();
    public static final String PACK_NAME = "foxstweaks-workbench";
    /** Data pack format of 1.21.1. */
    private static final int PACK_FORMAT = 48;
    private static final int LIST_CAP = 40;

    private static boolean reloading;

    private DataWorkbench() {
    }

    /** Where a saved file goes. Every target but {@link #WORLD} applies to every world on this game install. */
    public enum Target {
        KUBEJS("kubejs", "KubeJS", "kubejs/data - every world"),
        OPEN_LOADER("openloader", "Open Loader", "config/openloader/packs - every world"),
        PAXI("paxi", "Paxi", "config/paxi/datapacks - every world"),
        WORLD("world", "World", "this world's datapacks folder");

        public final String id;
        public final String label;
        public final String hint;

        Target(String id, String label, String hint) {
            this.id = id;
            this.label = label;
            this.hint = hint;
        }

        public boolean available() {
            return switch (this) {
                case KUBEJS -> ModList.get().isLoaded("kubejs");
                case OPEN_LOADER -> ModList.get().isLoaded("openloader");
                case PAXI -> ModList.get().isLoaded("paxi");
                case WORLD -> true;
            };
        }

        /** The folder that holds {@code pack.mcmeta}, or null for KubeJS (its {@code data} folder is the pack). */
        Path packRoot(MinecraftServer server) {
            return switch (this) {
                case KUBEJS -> null;
                case OPEN_LOADER -> FMLPaths.CONFIGDIR.get().resolve("openloader").resolve("packs").resolve(PACK_NAME);
                case PAXI -> FMLPaths.CONFIGDIR.get().resolve("paxi").resolve("datapacks").resolve(PACK_NAME);
                case WORLD -> server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(PACK_NAME);
            };
        }

        Path dataRoot(MinecraftServer server) {
            return this == KUBEJS ? FMLPaths.GAMEDIR.get().resolve("kubejs").resolve("data") : packRoot(server).resolve("data");
        }

        public static Target byId(String id) {
            for (Target t : values())
                if (t.id.equalsIgnoreCase(id))
                    return t;
            return null;
        }
    }

    public static Target defaultTarget() {
        Target configured = Target.byId(ServerConfig.dataWorkbenchOutput().trim().toLowerCase(Locale.ROOT));

        if (configured != null && configured.available())
            return configured;

        for (Target t : Target.values())
            if (t.available())
                return t;

        return Target.WORLD;
    }

    public static boolean mayEdit(ServerPlayer player) {
        return player.hasPermissions(ServerConfig.dataWorkbenchPermission());
    }

    /** {@code data/<ns>/recipe/<path>.json} under the target, refusing anything that would leave its data folder. */
    public static Path recipeFile(MinecraftServer server, Target target, ResourceLocation id) {
        Path root = target.dataRoot(server).toAbsolutePath().normalize();
        Path file = root.resolve(id.getNamespace()).resolve("recipe").resolve(id.getPath() + ".json").toAbsolutePath().normalize();

        if (!file.startsWith(root))
            throw new IllegalArgumentException("Path leaves the data folder: " + id);

        return file;
    }

    /** Targets (available ones only) that have a file for this recipe id. */
    public static JsonArray filesFor(MinecraftServer server, ResourceLocation id) {
        JsonArray out = new JsonArray();

        for (Target t : Target.values()) {
            if (!t.available())
                continue;

            try {
                Path file = recipeFile(server, t, id);

                if (Files.isRegularFile(file)) {
                    JsonObject f = new JsonObject();
                    f.addProperty("target", t.id);
                    f.addProperty("path", display(server, file));
                    out.add(f);
                }
            } catch (RuntimeException ignored) {
            }
        }

        return out;
    }

    /** A path shown to the player: relative to the game dir when inside it, so no absolute server paths leak. */
    static String display(MinecraftServer server, Path file) {
        Path game = FMLPaths.GAMEDIR.get().toAbsolutePath().normalize();
        Path abs = file.toAbsolutePath().normalize();
        return abs.startsWith(game) ? game.relativize(abs).toString().replace('\\', '/') : abs.getFileName().toString();
    }

    /** {@code data/<ns>/<dir>/<path>.json} under the target (same path safety as {@link #recipeFile}). */
    public static Path dataFile(MinecraftServer server, Target target, String dir, ResourceLocation id) {
        Path root = target.dataRoot(server).toAbsolutePath().normalize();
        Path file = root.resolve(id.getNamespace()).resolve(dir).resolve(id.getPath() + ".json").toAbsolutePath().normalize();

        if (!file.startsWith(root))
            throw new IllegalArgumentException("Path leaves the data folder: " + id);

        return file;
    }

    public static void writeRecipe(MinecraftServer server, Target target, ResourceLocation id, JsonObject recipe) throws IOException {
        writeData(server, target, "recipe", id, recipe);
    }

    /** Writes any data file ({@code recipe}, {@code market_presets}...) and, for a pack folder, its {@code pack.mcmeta}. */
    public static void writeData(MinecraftServer server, Target target, String dir, ResourceLocation id, JsonObject json) throws IOException {
        Path packRoot = target.packRoot(server);

        if (packRoot != null) {
            Files.createDirectories(packRoot);
            Path meta = packRoot.resolve("pack.mcmeta");

            if (!Files.exists(meta))
                Files.writeString(meta, "{\n  \"pack\": {\n    \"pack_format\": " + PACK_FORMAT
                        + ",\n    \"description\": \"Fox's Tweaks Data Workbench\"\n  }\n}\n", StandardCharsets.UTF_8);
        }

        Path file = dataFile(server, target, dir, id);
        Files.createDirectories(file.getParent());
        Files.writeString(file, GSON.toJson(json) + "\n", StandardCharsets.UTF_8);
    }

    public static boolean deleteRecipe(MinecraftServer server, Target target, ResourceLocation id) throws IOException {
        return Files.deleteIfExists(recipeFile(server, target, id));
    }

    public static boolean isReloading() {
        return reloading;
    }

    /**
     * What {@code /reload} does: rescan the pack repository, add newly found packs that are not disabled (a new
     * world datapack folder), reload. The future completes on the server thread.
     */
    public static CompletableFuture<Void> reload(MinecraftServer server) {
        PackRepository repo = server.getPackRepository();
        repo.reload();
        List<String> selected = new ArrayList<>(repo.getSelectedIds());
        Collection<String> disabled = server.getWorldData().getDataConfiguration().dataPacks().getDisabled();

        for (String id : repo.getAvailableIds())
            if (!disabled.contains(id) && !selected.contains(id))
                selected.add(id);

        reloading = true;
        return server.reloadResources(selected).whenComplete((v, e) -> {
            reloading = false;

            if (e != null)
                LOG.error("Data Workbench: reload failed", e);
        });
    }

    /** The full inspection reply for one item. */
    public static JsonObject inspect(ServerPlayer player, ItemStack stack) {
        MinecraftServer server = player.server;
        JsonObject out = new JsonObject();
        out.addProperty("kind", "inspect");
        out.addProperty("permitted", mayEdit(player));
        out.addProperty("enabled", ServerConfig.dataWorkbenchEnabled());
        // The watchdog (server.properties max-tick-time) kills the server when one tick runs too long, and a reload
        // runs inside one. Only a dedicated server has it armed; <= 0 means off.
        if (server instanceof net.minecraft.server.dedicated.DedicatedServer dedicated)
            out.addProperty("maxTickMs", dedicated.getProperties().maxTickTime);
        addTargets(out);

        if (stack.isEmpty())
            return out;

        return inspectItem(player, stack, out);
    }

    /** The outputs available here plus the default one ({@code targets}, {@code defaultTarget}). */
    public static void addTargets(JsonObject out) {
        JsonArray targets = new JsonArray();

        for (Target t : Target.values()) {
            if (!t.available())
                continue;

            JsonObject o = new JsonObject();
            o.addProperty("id", t.id);
            o.addProperty("label", t.label);
            o.addProperty("hint", t.hint);
            targets.add(o);
        }

        out.add("targets", targets);
        out.addProperty("defaultTarget", defaultTarget().id);
    }

    private static JsonObject inspectItem(ServerPlayer player, ItemStack stack, JsonObject out) {
        MinecraftServer server = player.server;

        ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        out.addProperty("item", itemId.toString());
        out.addProperty("name", stack.getHoverName().getString());

        JsonArray tags = new JsonArray();
        stack.getTags().map(t -> t.location().toString()).sorted().forEach(tags::add);
        out.add("tags", tags);

        if (stack.getItem() instanceof BlockItem blockItem) {
            out.addProperty("block", BuiltInRegistries.BLOCK.getKey(blockItem.getBlock()).toString());
            JsonArray blockTags = new JsonArray();
            blockItem.getBlock().builtInRegistryHolder().tags().map(t -> t.location().toString()).sorted().forEach(blockTags::add);
            out.add("blockTags", blockTags);
        }

        recipes(server, stack, out);

        if (MarketWorkbench.available()) {
            try {
                out.add("market", MarketWorkbench.inspect(server, stack.getItem()));
            } catch (RuntimeException t) {
                LOG.error("Data Workbench: market inspection failed", t);
            }
        }

        if (ModList.get().isLoaded("botanypots")) {
            try {
                out.add("botany", BotanyPotsWorkbench.inspect(player.serverLevel(), stack));
            } catch (Throwable t) {
                LOG.error("Data Workbench: Botany Pots inspection failed", t);
                JsonObject err = new JsonObject();
                err.addProperty("error", String.valueOf(t));
                out.add("botany", err);
            }
        }

        return out;
    }

    private static void recipes(MinecraftServer server, ItemStack stack, JsonObject out) {
        List<RecipeHolder<?>> using = new ArrayList<>();
        List<RecipeHolder<?>> making = new ArrayList<>();
        var access = server.registryAccess();

        for (RecipeHolder<?> holder : server.getRecipeManager().getRecipes()) {
            try {
                for (Ingredient ing : holder.value().getIngredients()) {
                    if (!ing.isEmpty() && ing.test(stack)) {
                        using.add(holder);
                        break;
                    }
                }

                ItemStack result = holder.value().getResultItem(access);

                if (result != null && result.is(stack.getItem()))
                    making.add(holder);
            } catch (RuntimeException ignored) {
                // Some modded recipes throw from getIngredients/getResultItem without a context.
            }
        }

        out.add("recipesUsing", recipeList(using));
        out.addProperty("recipesUsingCount", using.size());
        out.add("recipesMaking", recipeList(making));
        out.addProperty("recipesMakingCount", making.size());
    }

    private static JsonArray recipeList(List<RecipeHolder<?>> holders) {
        JsonArray arr = new JsonArray();
        holders.stream().sorted(Comparator.comparing(h -> h.id().toString())).limit(LIST_CAP).forEach(h -> {
            JsonObject o = new JsonObject();
            o.addProperty("id", h.id().toString());
            ResourceLocation type = BuiltInRegistries.RECIPE_TYPE.getKey(h.value().getType());
            o.addProperty("type", type == null ? "?" : type.toString());
            arr.add(o);
        });
        return arr;
    }

    static String compact(JsonObject o) {
        return COMPACT.toJson(o);
    }
}
