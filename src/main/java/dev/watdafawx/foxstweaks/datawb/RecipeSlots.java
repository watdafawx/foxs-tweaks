package dev.watdafawx.foxstweaks.datawb;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import net.minecraft.resources.ResourceLocation;

/**
 * Finds the item slots of any recipe JSON and edits them in place. Pure JSON (no registries), so the client editor and
 * the server's removal-rule matcher read recipes the same way.
 *
 * <p>A slot is any place the JSON names an item: an ingredient ({@code {"item"}}, {@code {"tag"}}, an array of
 * alternatives, a custom {@code {"type": ...}} ingredient), an item stack ({@code {"id", "count", "components"}}, Create's
 * {@code chance}), a TaCZ-style {@code {"item": <ingredient>, "count"}} material, or a bare id string under a result or
 * ingredient key. Keys under {@code result}/{@code output} are outputs, the rest inputs. Edits only change the keys they
 * own, so unknown keys and item components survive.
 */
public final class RecipeSlots {
    public enum Role { INPUT, OUTPUT }

    /** How the slot's JSON looks, which decides what an edit may write. */
    public enum Form {
        /** {@code {"item": id}} or {@code {"tag": id}}. */
        INGREDIENT,
        /** An array of ingredients, any of which fits. */
        ALTERNATIVES,
        /** {@code {"type": "ns:kind", ...}}: a custom ingredient, replaced as a whole by an edit. */
        CUSTOM,
        /** {@code {"id": id, "count": n}} (or {@code "item"} in an output). */
        STACK,
        /** A bare id string. */
        STRING
    }

    /**
     * @param path      keys (String) and array indices (Integer) from the root to the slot's JSON
     * @param idKey     STACK: the key holding the id ({@code id} or {@code item})
     * @param countPath where the count lives, or null when the slot has none
     * @param listAt    index in {@code path} of the array index when the slot is (inside) one element of a plural
     *                  array (removable, and the array can grow); -1 otherwise
     */
    public record Slot(List<Object> path, Role role, Form form, String idKey, List<Object> countPath, int listAt) {
        public boolean inList() {
            return listAt >= 0;
        }

        /** The nearest key name, for labels ("result", "ingredient", "template"). */
        public String label() {
            for (int i = path.size() - 1; i >= 0; i--)
                if (path.get(i) instanceof String s)
                    return s;

            return "?";
        }

        public List<Object> listPath() {
            return inList() ? path.subList(0, listAt) : null;
        }

        public int listIndex() {
            return inList() ? (Integer) path.get(listAt) : -1;
        }

        public String pathString() {
            StringBuilder b = new StringBuilder();

            for (Object o : path)
                b.append(b.isEmpty() ? "" : "/").append(o);

            return b.toString();
        }
    }

    private static final Set<String> SKIP = Set.of("type", "neoforge:conditions", "conditions", "fabric:load_conditions",
            "bookshelf:load_conditions", "components", "category", "group", "show_notification", "pattern");
    private static final Set<String> STRING_KEYS = Set.of("result", "output", "ingredient", "input", "item", "base", "template", "addition");

    private RecipeSlots() {
    }

    // ---- finding ----

    public static List<Slot> find(JsonObject recipe) {
        List<Slot> out = new ArrayList<>();

        for (var e : recipe.entrySet())
            if (!SKIP.contains(e.getKey()))
                walk(e.getValue(), List.of(e.getKey()), isOut(e.getKey()), e.getKey(), -1, out);

        return out;
    }

    private static void walk(JsonElement el, List<Object> path, boolean output, String key, int inList, List<Slot> out) {
        if (el.isJsonObject()) {
            JsonObject o = el.getAsJsonObject();

            // Fluids ({"fluid"} / {"id", "amount"}) are not items: not a slot, and nothing inside is one.
            if (o.has("fluid") || o.has("amount") && !o.has("count") || o.has("fluidTag"))
                return;

            if (isStack(o, output)) {
                String idKey = str(o, "id") != null ? "id" : "item";
                out.add(new Slot(path, role(output), Form.STACK, idKey, plus(path, "count"), inList));
                return;
            }

            if (isIngredient(o)) {
                out.add(new Slot(path, role(output), Form.INGREDIENT, null, o.has("count") ? plus(path, "count") : null, inList));
                return;
            }

            // TaCZ materials and similar: {"item": <ingredient>, "count": n}.
            for (String k : new String[]{"item", "ingredient"}) {
                JsonElement inner = o.get(k);

                if (inner != null && o.has("count") && (inner.isJsonObject() && isIngredient(inner.getAsJsonObject())
                        || inner.isJsonArray() && allIngredients(inner.getAsJsonArray()))) {
                    out.add(new Slot(plus(path, k), role(output), inner.isJsonArray() ? Form.ALTERNATIVES : Form.INGREDIENT, null, plus(path, "count"), inList));
                    return;
                }
            }

            if (!output && isCustom(o)) {
                out.add(new Slot(path, Role.INPUT, Form.CUSTOM, null, null, inList));
                return;
            }

            for (var e : o.entrySet())
                if (!SKIP.contains(e.getKey()))
                    walk(e.getValue(), plus(path, e.getKey()), output || isOut(e.getKey()), e.getKey(), -1, out);

            return;
        }

        if (el.isJsonArray()) {
            JsonArray a = el.getAsJsonArray();

            if (!a.isEmpty() && !plural(key) && allIngredients(a)) {
                out.add(new Slot(path, role(output), Form.ALTERNATIVES, null, null, inList));
                return;
            }

            for (int i = 0; i < a.size(); i++) {
                JsonElement child = a.get(i);

                // An array inside a plural list is one slot of alternatives.
                if (child.isJsonArray() && !child.getAsJsonArray().isEmpty() && allIngredients(child.getAsJsonArray()))
                    out.add(new Slot(plus(path, i), role(output), Form.ALTERNATIVES, null, null, path.size()));
                else
                    walk(child, plus(path, i), output, key, path.size(), out);
            }

            return;
        }

        if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isString() && key != null && STRING_KEYS.contains(key.toLowerCase(Locale.ROOT))
                && isId(el.getAsString()))
            out.add(new Slot(path, role(output), Form.STRING, null, null, inList));
    }

    private static Role role(boolean output) {
        return output ? Role.OUTPUT : Role.INPUT;
    }

    private static boolean isOut(String key) {
        String k = key.toLowerCase(Locale.ROOT);
        return k.contains("result") || k.contains("output");
    }

    private static boolean plural(String key) {
        return key != null && key.endsWith("s");
    }

    private static boolean isStack(JsonObject o, boolean output) {
        if (isId(str(o, "id")))
            return true;

        return output && isId(str(o, "item"));
    }

    public static boolean isIngredient(JsonObject o) {
        return str(o, "item") != null || str(o, "tag") != null;
    }

    private static boolean allIngredients(JsonArray a) {
        for (JsonElement e : a)
            if (!e.isJsonObject() || !isIngredient(e.getAsJsonObject()))
                return false;

        return true;
    }

    private static boolean isCustom(JsonObject o) {
        return str(o, "type") != null && (o.has("items") || o.has("children") || o.has("ingredient") || o.has("ingredients") || o.has("tag") || o.has("base"));
    }

    private static boolean isId(String s) {
        return s != null && s.indexOf(':') > 0 && ResourceLocation.tryParse(s) != null;
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }

    private static List<Object> plus(List<Object> path, Object key) {
        List<Object> p = new ArrayList<>(path);
        p.add(key);
        return List.copyOf(p);
    }

    /** Top-level numbers other than count/chance (cooking time, experience, processing time...), in file order. */
    public static Map<String, Double> numbers(JsonObject recipe) {
        Map<String, Double> out = new LinkedHashMap<>();

        for (var e : recipe.entrySet())
            if (e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isNumber() && !e.getKey().equals("count") && !e.getKey().equals("chance"))
                out.put(e.getKey(), e.getValue().getAsDouble());

        return out;
    }

    // ---- paths ----

    public static JsonElement get(JsonElement root, List<Object> path) {
        JsonElement cur = root;

        for (Object k : path) {
            if (cur == null)
                return null;

            if (k instanceof Integer i)
                cur = cur.isJsonArray() && i < cur.getAsJsonArray().size() ? cur.getAsJsonArray().get(i) : null;
            else
                cur = cur.isJsonObject() ? cur.getAsJsonObject().get((String) k) : null;
        }

        return cur;
    }

    public static void set(JsonElement root, List<Object> path, JsonElement value) {
        JsonElement parent = get(root, path.subList(0, path.size() - 1));
        Object last = path.get(path.size() - 1);

        if (last instanceof Integer i)
            parent.getAsJsonArray().set(i, value);
        else
            parent.getAsJsonObject().add((String) last, value);
    }

    // ---- reading ----

    /** The item id the slot shows (first alternative for arrays), or null for a tag or a custom ingredient. */
    public static String item(JsonObject root, Slot s) {
        JsonElement el = get(root, s.path());

        if (el == null)
            return null;

        return switch (s.form()) {
            case STRING -> el.getAsString();
            case STACK -> str(el.getAsJsonObject(), s.idKey());
            case INGREDIENT -> str(el.getAsJsonObject(), "item");
            case ALTERNATIVES -> el.getAsJsonArray().isEmpty() ? null : str(el.getAsJsonArray().get(0).getAsJsonObject(), "item");
            case CUSTOM -> null;
        };
    }

    public static String tag(JsonObject root, Slot s) {
        JsonElement el = get(root, s.path());

        if (el == null)
            return null;

        return switch (s.form()) {
            case INGREDIENT -> str(el.getAsJsonObject(), "tag");
            case ALTERNATIVES -> el.getAsJsonArray().isEmpty() ? null : str(el.getAsJsonArray().get(0).getAsJsonObject(), "tag");
            default -> null;
        };
    }

    /** Every item id and tag the slot names (all alternatives; custom ingredients searched for "item"/"items"/"tag"). */
    public static void names(JsonElement el, Set<String> items, Set<String> tags) {
        if (el == null)
            return;

        if (el.isJsonArray()) {
            for (JsonElement e : el.getAsJsonArray())
                names(e, items, tags);
            return;
        }

        if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isString()) {
            if (isId(el.getAsString()))
                items.add(el.getAsString());
            return;
        }

        if (!el.isJsonObject())
            return;

        JsonObject o = el.getAsJsonObject();

        for (String k : new String[]{"item", "id"})
            if (isId(str(o, k)))
                items.add(str(o, k));

        if (isId(str(o, "tag")))
            tags.add(str(o, "tag"));

        for (String k : new String[]{"items", "children", "ingredient", "ingredients", "base"})
            if (o.has(k) && !o.get(k).isJsonPrimitive())
                names(o.get(k), items, tags);
            else if (k.equals("items") && o.has(k))
                names(o.get(k), items, tags);
    }

    public static int count(JsonObject root, Slot s) {
        if (s.countPath() == null)
            return 1;

        JsonElement c = get(root, s.countPath());
        return c != null && c.isJsonPrimitive() && c.getAsJsonPrimitive().isNumber() ? c.getAsInt() : 1;
    }

    /** Create-style output chance, 1 when there is none. */
    public static double chance(JsonObject root, Slot s) {
        JsonElement el = get(root, s.path());

        if (el == null || !el.isJsonObject())
            return 1;

        JsonElement c = el.getAsJsonObject().get("chance");
        return c != null && c.isJsonPrimitive() && c.getAsJsonPrimitive().isNumber() ? c.getAsDouble() : 1;
    }

    /** True when an edit may write a count here. */
    public static boolean countable(Slot s) {
        return s.countPath() != null;
    }

    /**
     * True when an edit may write a chance: an output stack that has one, or sits in a list where another entry has one,
     * or in an output list of a modded recipe type. Vanilla results have no chance (the key would be ignored).
     */
    public static boolean chanceable(JsonObject root, Slot s) {
        if (s.form() != Form.STACK || s.role() != Role.OUTPUT)
            return false;

        JsonElement el = get(root, s.path());

        if (el != null && el.isJsonObject() && el.getAsJsonObject().has("chance"))
            return true;

        if (!s.inList())
            return false;

        JsonElement list = get(root, s.listPath());

        if (list != null && list.isJsonArray())
            for (JsonElement e : list.getAsJsonArray())
                if (e.isJsonObject() && e.getAsJsonObject().has("chance"))
                    return true;

        String type = str(root, "type");
        return type != null && !type.startsWith("minecraft:");
    }

    // ---- editing ----

    /** Puts an item in the slot; returns why not, or null. Keys the slot does not own (components, nbt...) stay. */
    public static String setItem(JsonObject root, Slot s, String id, int count, double chance) {
        JsonElement el = get(root, s.path());

        if (el == null)
            return "That slot is gone; reopen the editor.";

        switch (s.form()) {
            case STRING -> set(root, s.path(), new JsonPrimitive(id));
            case STACK -> {
                JsonObject o = el.getAsJsonObject();
                o.addProperty(s.idKey(), id);

                if (o.has("count") || count != 1)
                    o.addProperty("count", count);

                if (chance < 1)
                    o.addProperty("chance", (float) chance);
                else
                    o.remove("chance");
            }
            case INGREDIENT -> {
                JsonObject o = el.getAsJsonObject();
                o.remove("tag");
                o.addProperty("item", id);
            }
            case ALTERNATIVES, CUSTOM -> {
                JsonObject o = new JsonObject();
                o.addProperty("item", id);
                set(root, s.path(), o);
            }
        }

        writeCount(root, s, count);
        return null;
    }

    public static String setTag(JsonObject root, Slot s, String tag, int count) {
        JsonElement el = get(root, s.path());

        if (el == null)
            return "That slot is gone; reopen the editor.";

        switch (s.form()) {
            case STRING, STACK -> {
                return "This slot takes one item, not a tag.";
            }
            case INGREDIENT -> {
                JsonObject o = el.getAsJsonObject();
                o.remove("item");
                o.addProperty("tag", tag);
            }
            case ALTERNATIVES, CUSTOM -> {
                JsonObject o = new JsonObject();
                o.addProperty("tag", tag);
                set(root, s.path(), o);
            }
        }

        writeCount(root, s, count);
        return null;
    }

    private static void writeCount(JsonObject root, Slot s, int count) {
        if (s.form() == Form.STACK || s.countPath() == null)
            return;

        JsonElement c = get(root, s.countPath());

        if (c != null || count != 1)
            set(root, s.countPath(), new JsonPrimitive(count));
    }

    /** Takes a list element out; a single slot cannot be emptied. */
    public static String clear(JsonObject root, Slot s) {
        if (!s.inList())
            return "This slot is required: pick another item instead.";

        JsonElement list = get(root, s.listPath());
        int i = s.listIndex();

        if (list == null || !list.isJsonArray() || i >= list.getAsJsonArray().size())
            return "That slot is gone; reopen the editor.";

        list.getAsJsonArray().remove(i);
        return null;
    }

    /**
     * Appends a copy of the list's last element (so its shape, extra keys and count key carry over) and returns the
     * new slot, or null when the list is empty or gone.
     */
    public static Slot grow(JsonObject root, Slot like) {
        if (!like.inList())
            return null;

        JsonElement list = get(root, like.listPath());

        if (list == null || !list.isJsonArray() || list.getAsJsonArray().isEmpty())
            return null;

        JsonArray a = list.getAsJsonArray();
        JsonElement copy = a.get(a.size() - 1).deepCopy();

        if (copy.isJsonObject())
            copy.getAsJsonObject().remove("chance");

        a.add(copy);
        List<Object> base = new ArrayList<>(like.listPath());
        base.add(a.size() - 1);
        // The slot may sit inside the element (TaCZ {"item": <ingredient>}): keep the tail of the original path.
        List<Object> path = new ArrayList<>(base);
        path.addAll(like.path().subList(like.listAt() + 1, like.path().size()));
        List<Object> countPath = null;

        if (like.countPath() != null) {
            countPath = new ArrayList<>(base);
            countPath.addAll(like.countPath().subList(like.listAt() + 1, like.countPath().size()));
        }

        return new Slot(List.copyOf(path), like.role(), like.form(), like.idKey(), countPath == null ? null : List.copyOf(countPath), like.listAt());
    }
}
