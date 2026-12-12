package dev.watdafawx.foxstweaks.datawb.feature;

import com.google.gson.*;
import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;

/** Wire/file model, deliberately free of client classes. */
public final class TooltipRules {
    public record Rule(String key, String lines, String hide, boolean replace, boolean underName, boolean shift) {}
    public static Rule read(JsonObject o) {
        String key = text(o, "key").trim();
        var id = ResourceLocation.tryParse(key.startsWith("#") ? key.substring(1) : key);
        if (id == null || (!key.startsWith("#") && !BuiltInRegistries.ITEM.containsKey(id)))
            throw new IllegalArgumentException("Choose an existing item id or #tag.");
        key = (key.startsWith("#") ? "#" : "") + id;
        String lines = text(o, "lines"), hide = text(o, "hide");
        if (lines.length() > 16000 || hide.length() > 4000 || lines.split("\n", -1).length > 100)
            throw new IllegalArgumentException("Rule too large (100 lines, 16000 characters; hide 4000).");
        return new Rule(key, lines, hide, flag(o, "replace"), flag(o, "underName"), flag(o, "shift"));
    }
    public static String text(JsonObject o, String k) { return o.has(k) ? o.get(k).getAsString() : ""; }
    private static boolean flag(JsonObject o, String k) { return o.has(k) && o.get(k).getAsBoolean(); }
    public static JsonObject json(Rule r) {
        JsonObject o = new JsonObject();
        o.addProperty("key", r.key()); o.addProperty("lines", r.lines()); o.addProperty("hide", r.hide());
        o.addProperty("replace", r.replace()); o.addProperty("underName", r.underName()); o.addProperty("shift", r.shift());
        return o;
    }
    public static List<Rule> parse(String json) {
        var out = new ArrayList<Rule>();
        for (var e : JsonParser.parseString(json).getAsJsonArray()) {
            if (out.size() >= 1000) throw new IllegalArgumentException("At most 1000 tooltip rules.");
            Rule r = read(e.getAsJsonObject());
            if (out.stream().anyMatch(old -> old.key().equals(r.key()))) throw new IllegalArgumentException("Duplicate tooltip rule.");
            out.add(r);
        }
        out.sort(Comparator.comparing(Rule::key));
        return List.copyOf(out);
    }
    public static JsonArray json(List<Rule> rules) {
        JsonArray a = new JsonArray(); rules.forEach(r -> a.add(json(r))); return a;
    }
}
