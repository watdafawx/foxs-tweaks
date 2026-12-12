package dev.watdafawx.foxstweaks.client.datawb;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import dev.watdafawx.foxstweaks.client.LootNames;

/**
 * Reads and writes the parts of a loot table's JSON that the form shows. Everything it cannot show (conditions, other
 * functions, odd number providers, unknown entry types) is reported as such and never touched.
 */
final class LootModel {
    private LootModel() {
    }

    static String bare(String id) {
        return id.startsWith("minecraft:") ? id.substring(10) : id;
    }

    /** A typed id with its namespace: "diamond" means {@code minecraft:diamond}. */
    static String full(String typed) {
        String id = typed.trim();
        return id.isEmpty() || id.indexOf(':') >= 0 ? id : "minecraft:" + id;
    }

    static String string(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    /** A boolean key; false when it is missing or something else (the JSON may be typed by hand). */
    static boolean flag(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() && o.get(key).getAsBoolean();
    }

    /** "item", "tag", "loot_table", "empty", "alternatives"... without the vanilla namespace. */
    static String type(JsonObject entry) {
        return bare(string(entry, "type"));
    }

    static boolean composite(JsonObject entry) {
        String t = type(entry);
        return t.equals("alternatives") || t.equals("group") || t.equals("sequence");
    }

    /** The array under {@code key}, or an empty one that is not attached (read only). */
    static JsonArray array(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonArray() ? o.getAsJsonArray(key) : new JsonArray();
    }

    static JsonArray attach(JsonObject o, String key) {
        if (!o.has(key) || !o.get(key).isJsonArray())
            o.add(key, new JsonArray());

        return o.getAsJsonArray(key);
    }

    private static Double numberOf(JsonElement e) {
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber())
            return null;

        return e.getAsDouble();
    }

    static String fmt(double d) {
        return BigDecimal.valueOf(d).stripTrailingZeros().toPlainString();
    }

    /** "3" or "1-3" for a plain number provider, "" for none, null for one the form cannot show. */
    static String range(JsonElement provider) {
        if (provider == null)
            return "";

        Double n = numberOf(provider);

        if (n != null)
            return fmt(n);

        if (!provider.isJsonObject())
            return null;

        JsonObject o = provider.getAsJsonObject();
        String type = bare(string(o, "type"));

        if (type.equals("constant")) {
            Double v = numberOf(o.get("value"));
            return v == null || o.size() != 2 ? null : fmt(v);
        }

        Double min = numberOf(o.get("min")), max = numberOf(o.get("max"));

        if (min == null || max == null || !(type.isEmpty() && o.size() == 2 || type.equals("uniform") && o.size() == 3))
            return null;

        return fmt(min) + "-" + fmt(max);
    }

    private static JsonPrimitive number(double d) {
        return d == Math.rint(d) && Math.abs(d) < 1e9 ? new JsonPrimitive((long) d) : new JsonPrimitive(d);
    }

    private static Double parse(String s) {
        try {
            double d = Double.parseDouble(s.trim().replace(',', '.'));
            return Double.isFinite(d) ? d : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** A provider for "n" or "a-b", or null when the text is neither. */
    static JsonElement provider(String text) {
        String s = text.trim();
        int dash = s.indexOf('-', 1);

        if (dash < 0) {
            Double n = parse(s);
            return n == null ? null : number(n);
        }

        Double min = parse(s.substring(0, dash)), max = parse(s.substring(dash + 1));

        if (min == null || max == null || min > max)
            return null;

        return uniform(min, max);
    }

    private static JsonObject uniform(double min, double max) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "minecraft:uniform");
        o.add("min", number(min));
        o.add("max", number(max));
        return o;
    }

    private static Integer integer(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Sets or (blank) removes an integer key; false when the text is not an integer of at least {@code least}. */
    static boolean setInt(JsonObject entry, String key, String text, int least) {
        if (text.isBlank()) {
            entry.remove(key);
            return true;
        }

        Integer n = integer(text);

        if (n == null || n < least)
            return false;

        entry.addProperty(key, n);
        return true;
    }

    // ---- stack size ----

    private static List<JsonObject> setCounts(JsonObject entry) {
        List<JsonObject> out = new ArrayList<>();

        for (JsonElement e : array(entry, "functions"))
            if (e.isJsonObject() && bare(string(e.getAsJsonObject(), "function")).equals("set_count"))
                out.add(e.getAsJsonObject());

        return out;
    }

    /** The function the Min / Max boxes edit, or null when there is none. */
    private static JsonObject plainSetCount(JsonObject entry) {
        List<JsonObject> all = setCounts(entry);

        if (all.size() != 1)
            return null;

        JsonObject f = all.get(0);
        boolean plain = !f.has("conditions") && !flag(f, "add") && wholeRange(f.get("count")) != null;
        return plain ? f : null;
    }

    private static String[] wholeRange(JsonElement count) {
        String r = count == null ? null : range(count);

        if (r == null || r.isEmpty())
            return null;

        int dash = r.indexOf('-', 1);
        String[] out = dash < 0 ? new String[] {r, r} : new String[] {r.substring(0, dash), r.substring(dash + 1)};
        return integer(out[0]) == null || integer(out[1]) == null ? null : out;
    }

    /** {min, max} as shown ("" "" = one item), or null when the stack size is set some other way. */
    static String[] count(JsonObject entry) {
        if (setCounts(entry).isEmpty())
            return new String[] {"", ""};

        JsonObject f = plainSetCount(entry);
        return f == null ? null : wholeRange(f.get("count"));
    }

    /** Writes Min / Max as a set_count function (both blank removes it); false when the text is not a valid range. */
    static boolean setCount(JsonObject entry, String min, String max) {
        JsonObject f = plainSetCount(entry);

        if (min.isBlank() && max.isBlank()) {
            if (f != null) {
                JsonArray functions = attach(entry, "functions");
                functions.remove(f);

                if (functions.isEmpty())
                    entry.remove("functions");
            }

            return true;
        }

        Integer a = integer(min.isBlank() ? max : min), b = integer(max.isBlank() ? min : max);

        if (a == null || b == null || a < 0 || b < a)
            return false;

        if (f == null) {
            f = new JsonObject();
            f.addProperty("function", "minecraft:set_count");
            f.addProperty("add", false);
            // First, so looting and limit functions act on the new size.
            JsonArray functions = new JsonArray();
            functions.add(f);
            array(entry, "functions").forEach(functions::add);
            entry.add("functions", functions);
        }

        f.add("count", a.equals(b) ? new JsonPrimitive(a) : uniform(a, b));
        return true;
    }

    // ---- what the form leaves alone ----

    /** One line per condition and function of a pool or entry that the form does not edit. */
    static List<String> kept(JsonObject o) {
        List<String> out = new ArrayList<>();

        for (JsonElement e : array(o, "conditions"))
            out.add("Condition: " + name(e, "condition"));

        JsonObject shown = plainSetCount(o);

        for (JsonElement e : array(o, "functions"))
            if (e != shown)
                out.add("Function: " + name(e, "function"));

        if (o.has("neoforge:conditions"))
            out.add("Load conditions");

        return out;
    }

    private static String name(JsonElement e, String key) {
        if (!e.isJsonObject())
            return "?";

        String id = string(e.getAsJsonObject(), key);
        return LootNames.words(id.substring(id.indexOf(':') + 1));
    }

    // ---- new things ----

    static JsonObject itemEntry() {
        JsonObject o = new JsonObject();
        o.addProperty("type", "minecraft:item");
        o.addProperty("name", "");
        return o;
    }

    static JsonObject pool() {
        JsonObject o = new JsonObject();
        o.addProperty("rolls", 1);
        attach(o, "entries").add(itemEntry());
        return o;
    }
}
