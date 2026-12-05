package dev.watdafawx.foxstweaks.datawb;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;

/**
 * "Replace in recipes" for the Tags tab: after items were unified under a tag, every recipe that names one of them as
 * {@code {"item": "x"}} (also a bare string in an ingredient slot, and inside ingredient arrays) is rewritten to take
 * {@code {"tag": "<tag>"}} instead. Recipes are read from the live {@code RecipeManager} (re-encoded with
 * {@link Recipe#CODEC}, so script-made recipes count too) and written back as an override at the same id through
 * {@link RecipeWorkbench#save}, so Undo per recipe works. A rewrite is only used when it decodes again, and a recipe
 * whose own result is one of the items is left alone (a crate, or a recipe that makes the item).
 */
public final class TagReplace {
    /** At most this many recipes are rewritten in one go. */
    public static final int CAP = 300;
    /** Ingredient slots may be a bare id string here (1.21 style); anywhere else a string is not an ingredient. */
    private static final Set<String> SLOT_KEYS = Set.of("ingredient", "ingredients", "input", "inputs", "base", "addition", "template", "key");

    private TagReplace() {
    }

    /** {@code changed}: recipes that would be rewritten (up to {@link #CAP}); the counts say what else was seen. */
    public record Plan(List<ResourceLocation> ids, List<JsonObject> json, int matched, int failed, int selfResult) {
    }

    public static Plan plan(MinecraftServer server, ResourceLocation tag, Set<ResourceLocation> items) {
        Set<String> names = new java.util.HashSet<>();
        items.forEach(i -> names.add(i.toString()));
        RegistryOps<JsonElement> ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        List<ResourceLocation> ids = new ArrayList<>();
        List<JsonObject> out = new ArrayList<>();
        int matched = 0, failed = 0, self = 0;

        for (RecipeHolder<?> holder : server.getRecipeManager().getRecipes()) {
            Recipe<?> recipe = holder.value();

            if (!uses(recipe, items))
                continue;

            ItemStack result = recipe.getResultItem(server.registryAccess());

            if (!result.isEmpty() && items.contains(BuiltInRegistries.ITEM.getKey(result.getItem()))) {
                self++;
                continue;
            }

            var encoded = Recipe.CODEC.encodeStart(ops, recipe).result();

            if (encoded.isEmpty() || !encoded.get().isJsonObject())
                continue;

            boolean[] changed = {false};
            JsonElement replaced = walk(encoded.get(), names, tag.toString(), false, changed);

            if (!changed[0])
                continue;

            matched++;

            if (!replaced.isJsonObject() || RecipeWorkbench.validate(server, replaced.getAsJsonObject()) != null) {
                failed++;
                continue;
            }

            if (out.size() < CAP) {
                ids.add(holder.id());
                out.add(replaced.getAsJsonObject());
            }
        }

        return new Plan(ids, out, matched, failed, self);
    }

    /** Cheap pre-filter: does any ingredient list one of the items? Recipes without readable ingredients are skipped. */
    private static boolean uses(Recipe<?> recipe, Set<ResourceLocation> items) {
        for (Ingredient ing : recipe.getIngredients())
            for (ItemStack s : ing.getItems())
                if (items.contains(BuiltInRegistries.ITEM.getKey(s.getItem())))
                    return true;

        return false;
    }

    private static boolean resultKey(String key) {
        return key.startsWith("result") || key.startsWith("output");
    }

    private static JsonObject tagObject(String tag) {
        JsonObject o = new JsonObject();
        o.addProperty("tag", tag);
        return o;
    }

    /** A copy of {@code e} with every ingredient naming one of {@code names} swapped for the tag; {@code changed[0]} says whether any was. */
    private static JsonElement walk(JsonElement e, Set<String> names, String tag, boolean slot, boolean[] changed) {
        if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();

            if (o.size() == 1 && o.has("item") && o.get("item").isJsonPrimitive() && names.contains(o.get("item").getAsString())) {
                changed[0] = true;
                return tagObject(tag);
            }

            JsonObject copy = new JsonObject();

            for (Map.Entry<String, JsonElement> en : o.entrySet())
                copy.add(en.getKey(), resultKey(en.getKey()) ? en.getValue() : walk(en.getValue(), names, tag, slot || SLOT_KEYS.contains(en.getKey()), changed));

            return copy;
        }

        if (e.isJsonArray()) {
            JsonArray copy = new JsonArray();

            for (JsonElement el : e.getAsJsonArray())
                copy.add(walk(el, names, tag, slot, changed));

            return copy;
        }

        if (slot && e.isJsonPrimitive() && ((JsonPrimitive) e).isString() && names.contains(e.getAsString())) {
            changed[0] = true;
            return tagObject(tag);
        }

        return e;
    }
}
