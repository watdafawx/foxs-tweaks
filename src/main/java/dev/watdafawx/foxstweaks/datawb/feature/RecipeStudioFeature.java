package dev.watdafawx.foxstweaks.datawb.feature;

import com.google.gson.JsonObject;

import dev.watdafawx.foxstweaks.datawb.RecipeRules;

/**
 * Server half of the recipe studio (client {@code client/datawb/RecipeStudioScreen} and friends). Body {@code op}:
 * {@code types}, {@code template} ({@code type}, {@code from}), {@code rules}, {@code impact} / {@code addRule} /
 * {@code deleteRule} ({@code kind}, {@code value}, {@code target}). Visual recipe edits are saved through the Recipes
 * tab's own save path, not here. Every reply echoes {@code op}.
 */
final class RecipeStudioFeature implements WorkbenchFeature {
    static final String ID = "recipestudio";

    @Override
    public void handle(FeatureContext ctx) throws Exception {
        JsonObject body = ctx.body();
        String op = text(body, "op");
        var server = ctx.player().server;

        switch (op) {
            case "types" -> ctx.reply(RecipeRules.types(server));
            case "template" -> ctx.reply(RecipeRules.template(server, text(body, "type"), text(body, "from")));
            case "rules" -> ctx.reply(rules(ctx, null, true));
            case "impact" -> ctx.reply(RecipeRules.impact(server, ctx.target(), text(body, "kind"), text(body, "value").trim()));
            case "addRule", "deleteRule" -> {
                if (!ctx.checkWrite())
                    return;

                String kind = text(body, "kind");
                String value = text(body, "value").trim();
                String what;

                try {
                    if (op.equals("addRule"))
                        what = RecipeRules.add(server, ctx.target(), kind, value);
                    else if (RecipeRules.delete(server, ctx.target(), kind, value))
                        what = "Deleted the removal rule " + kind + " " + value + " (" + ctx.target().label + ")";
                    else {
                        ctx.reply(rules(ctx, "No such rule in " + ctx.target().label + ".", false));
                        return;
                    }
                } catch (IllegalArgumentException e) {
                    ctx.reply(rules(ctx, e.getMessage(), false));
                    return;
                }

                ctx.afterWrite((ok, tail) -> {
                    JsonObject out = rules(ctx, what + tail + ".", ok);
                    out.addProperty("written", op);
                    ctx.reply(out);
                });
            }
            default -> ctx.message(false, "Unknown recipe studio request: " + op);
        }
    }

    private static JsonObject rules(FeatureContext ctx, String message, boolean ok) {
        JsonObject out = new JsonObject();
        out.addProperty("op", "rules");
        out.add("rules", RecipeRules.list(ctx.player().server));

        if (message != null) {
            out.addProperty("ok", ok);
            out.addProperty("message", message);
        }

        dev.watdafawx.foxstweaks.datawb.DataWorkbench.addTargets(out);
        return out;
    }

    private static String text(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }
}
