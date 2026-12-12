package dev.watdafawx.foxstweaks.datawb.feature;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.npc.VillagerTrades.ItemListing;
import net.minecraft.world.flag.FeatureFlags;

/**
 * The trade editor's server half. Actions: {@code sources}, {@code pool} (read, for everyone) and {@code add},
 * {@code save}, {@code remove}, {@code off}, {@code on}, {@code restore} (write). A row's {@code ref} is
 * {@code o:<key>} for a trade that exists without us and {@code n:<id>} for one we added.
 */
final class TradesFeature implements WorkbenchFeature {
    private static final String SAVED_TAIL = " Villagers that already rolled their offers keep them; new ones use this.";

    @Override
    public void handle(FeatureContext ctx) {
        String action = text(ctx.body(), "action");

        switch (action) {
            case "sources" -> sources(ctx);
            case "pool" -> {
                String pool = text(ctx.body(), "pool");

                if (valid(pool))
                    pool(ctx, pool, TradeStore.load(), null, null);
                else
                    ctx.message(false, "Unknown trade list: " + pool);
            }
            case "add", "save", "remove", "off", "on", "restore" -> write(ctx, action);
            default -> ctx.message(false, "Unknown trade request.");
        }
    }

    private static String text(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    private static boolean valid(String pool) {
        if (pool.equals(TradeApply.GENERIC) || pool.equals(TradeApply.RARE))
            return true;

        int slash = pool.lastIndexOf('/');

        if (slash < 0)
            return false;

        var profession = net.minecraft.resources.ResourceLocation.tryParse(pool.substring(0, slash));
        return profession != null && BuiltInRegistries.VILLAGER_PROFESSION.containsKey(profession)
                && pool.substring(slash + 1).matches("[1-5]");
    }

    // ---- reading ----

    private static void sources(FeatureContext ctx) {
        TradeStore store = TradeStore.load();
        JsonArray professions = new JsonArray();

        for (VillagerProfession profession : BuiltInRegistries.VILLAGER_PROFESSION) {
            // These two never trade.
            if (profession == VillagerProfession.NONE || profession == VillagerProfession.NITWIT)
                continue;

            var id = BuiltInRegistries.VILLAGER_PROFESSION.getKey(profession);
            JsonObject p = new JsonObject();
            p.addProperty("id", id.toString());
            JsonArray edits = new JsonArray();

            for (int level = 1; level <= 5; level++)
                edits.add(edits(store, TradeApply.pool(id, level)));

            p.add("edits", edits);
            professions.add(p);
        }

        JsonObject out = new JsonObject();
        out.addProperty("type", "sources");
        out.add("professions", professions);
        JsonArray wanderer = new JsonArray();
        wanderer.add(edits(store, TradeApply.GENERIC));
        wanderer.add(edits(store, TradeApply.RARE));
        out.add("wanderer", wanderer);
        problem(store, out);
        ctx.reply(out);
    }

    private static int edits(TradeStore store, String pool) {
        TradeStore.Pool p = store.pools.get(pool);
        return p == null ? 0 : p.changes.size() + p.added.size();
    }

    private static void problem(TradeStore store, JsonObject out) {
        if (store.error != null)
            out.addProperty("error", "config/foxstweaks-trades.json cannot be read, so no trade changes apply. Fix or delete it.");
    }

    private static void pool(FeatureContext ctx, String pool, TradeStore store, String select, String message) {
        boolean wanderer = pool.equals(TradeApply.GENERIC) || pool.equals(TradeApply.RARE);
        var player = ctx.player();
        var registries = player.server.registryAccess();
        var sampler = new TradeSampler(player, wanderer ? null : TradeApply.profession(pool), wanderer ? 1 : TradeApply.level(pool));
        List<ItemListing> base = TradeApply.base(pool);
        List<TradeKeys.Key> keys = TradeKeys.of(base, registries);
        TradeStore.Pool edits = store.pools.getOrDefault(pool, new TradeStore.Pool());
        JsonArray rows = new JsonArray();
        List<JsonObject> removed = new ArrayList<>();
        List<String> found = new ArrayList<>();
        int active = 0;

        for (int i = 0; i < base.size(); i++) {
            TradeKeys.Key key = keys.get(i);
            TradeStore.Change change = edits.changes.get(key.key());
            JsonObject row = new JsonObject();
            row.addProperty("ref", "o:" + key.key());
            found.add(key.key());

            if (change != null && change.trade != null) {
                row.addProperty("state", change.removed ? "removed" : change.off ? "off" : "changed");
                stored(row, change.trade);
                JsonObject was = new JsonObject();
                sampler.describe(base.get(i), key, was);
                row.add("was", was);
            }
            else {
                // A listing that gives nothing (an empty rare slot, a placeholder) is not a trade of its own.
                if (base.get(i) instanceof net.minecraft.world.entity.npc.VillagerTrades.FailureItemListing)
                    continue;

                sampler.describe(base.get(i), key, row);
                row.addProperty("state", change == null ? "original" : change.removed ? "removed" : change.off ? "off" : "original");
            }

            if (change != null && change.removed)
                removed.add(row);
            else {
                rows.add(row);

                if (change == null || !change.off)
                    active++;
            }
        }

        for (var added : edits.added.entrySet()) {
            JsonObject row = new JsonObject();
            row.addProperty("ref", "n:" + added.getKey());
            row.addProperty("state", added.getValue().off ? "off" : "added");
            row.addProperty("mine", true);
            stored(row, added.getValue().trade);
            rows.add(row);

            if (!added.getValue().off)
                active++;
        }

        removed.forEach(rows::add);

        // Changes whose trade is gone (a mod changed or was removed): kept in the file, applied to nothing.
        for (var change : edits.changes.entrySet()) {
            if (found.contains(change.getKey()))
                continue;

            JsonObject row = new JsonObject();
            row.addProperty("ref", "o:" + change.getKey());
            row.addProperty("state", "orphan");
            row.addProperty("label", change.getValue().label);
            rows.add(row);
        }

        JsonObject out = new JsonObject();
        out.addProperty("type", "pool");
        out.addProperty("pool", pool);
        out.addProperty("picks", pool.equals(TradeApply.GENERIC) ? 5 : pool.equals(TradeApply.RARE) ? 1 : 2);
        out.addProperty("active", active);
        out.add("rows", rows);
        problem(store, out);

        if (player.serverLevel().enabledFeatures().contains(FeatureFlags.TRADE_REBALANCE))
            out.addProperty("warning", "The Trade Rebalance experiment is on: some professions use its own tables, which these edits do not reach.");

        if (select != null)
            out.addProperty("select", select);

        if (message != null) {
            out.addProperty("ok", true);
            out.addProperty("message", message);
            out.addProperty("saved", true);
        }

        ctx.reply(out);
    }

    private static void stored(JsonObject row, JsonObject trade) {
        try {
            TradeSpec spec = TradeSpec.read(trade);
            TradeSampler.put(row, spec);
        } catch (TradeSpec.Invalid e) {
            row.addProperty("problem", e.getMessage());
        }
    }

    // ---- writing ----

    private static void write(FeatureContext ctx, String action) {
        if (!ctx.checkWrite())
            return;

        String pool = text(ctx.body(), "pool"), ref = text(ctx.body(), "ref");

        if (!valid(pool)) {
            ctx.message(false, "Unknown trade list: " + pool);
            return;
        }

        TradeStore store = TradeStore.load();

        if (store.error != null) {
            ctx.message(false, "config/foxstweaks-trades.json cannot be read (" + store.error + "). Fix or delete it first.");
            return;
        }

        var registries = ctx.player().server.registryAccess();
        TradeStore.Pool edits = store.pool(pool);
        TradeSpec spec = null;

        if (action.equals("add") || action.equals("save")) {
            try {
                if (!ctx.body().has("trade") || !ctx.body().get("trade").isJsonObject())
                    throw new TradeSpec.Invalid("No trade sent.");

                spec = TradeSpec.read(ctx.body().getAsJsonObject("trade"));
                spec.listing(registries);
            } catch (TradeSpec.Invalid e) {
                ctx.message(false, e.getMessage());
                return;
            }
        }

        String select = ref;
        String done;

        if (action.equals("add")) {
            var added = new TradeStore.Added();
            added.trade = spec.json();
            String id = UUID.randomUUID().toString().substring(0, 8);
            edits.added.put(id, added);
            select = "n:" + id;
            done = "Added " + TradeSpec.label(spec) + ".";
        }
        else if (ref.startsWith("n:")) {
            TradeStore.Added added = edits.added.get(ref.substring(2));

            if (added == null) {
                ctx.message(false, "That trade is not there any more.");
                return;
            }

            switch (action) {
                case "save" -> added.trade = spec.json();
                case "off" -> added.off = true;
                case "on" -> added.off = false;
                case "remove" -> edits.added.remove(ref.substring(2));
                default -> {
                    ctx.message(false, "A trade you added has no original; remove it instead.");
                    return;
                }
            }

            done = action.equals("remove") ? "Removed your trade." : action.equals("off") ? "Turned off."
                    : action.equals("on") ? "Turned on." : "Saved " + TradeSpec.label(spec) + ".";
        }
        else if (ref.startsWith("o:")) {
            String key = ref.substring(2);
            TradeStore.Change change = edits.changes.get(key);

            if (action.equals("restore")) {
                if (change == null) {
                    ctx.message(false, "That trade is already the original.");
                    return;
                }

                edits.changes.remove(key);
                done = "Restored the original.";
            }
            else {
                List<ItemListing> base = TradeApply.base(pool);
                List<TradeKeys.Key> keys = TradeKeys.of(base, registries);
                int at = 0;

                while (at < keys.size() && !keys.get(at).key().equals(key))
                    at++;

                if (at == keys.size()) {
                    ctx.message(false, "That trade is not there any more (a mod changed it).");
                    return;
                }

                if (action.equals("save") && keys.get(at).structureMap()) {
                    ctx.message(false, "Explorer maps cannot be edited, only turned off or removed.");
                    return;
                }

                if (change == null) {
                    change = new TradeStore.Change();
                    change.label = originalLabel(ctx, pool, base.get(at), keys.get(at));
                    edits.changes.put(key, change);
                }

                switch (action) {
                    case "save" -> {
                        change.trade = spec.json();
                        change.removed = false;
                    }
                    case "off" -> change.off = true;
                    case "on" -> change.off = false;
                    case "remove" -> {
                        change.removed = true;
                        change.off = false;
                        change.trade = null;
                    }
                    default -> {
                    }
                }

                if (change.isEmpty())
                    edits.changes.remove(key);

                done = switch (action) {
                    case "off" -> "Turned off.";
                    case "on" -> "Turned on.";
                    case "remove" -> "Removed. Restore brings it back.";
                    default -> "Saved " + TradeSpec.label(spec) + ".";
                };
            }
        }
        else {
            ctx.message(false, "Pick a trade first.");
            return;
        }

        try {
            store.save();
        } catch (IOException e) {
            ctx.message(false, "Could not write config/foxstweaks-trades.json: " + e.getMessage());
            return;
        }

        TradeApply.refresh(pool, store, registries);
        pool(ctx, pool, store, select, done + SAVED_TAIL);
    }

    /** What a trade offered before the player touched it, for the file and for when it disappears. */
    private static String originalLabel(FeatureContext ctx, String pool, ItemListing listing, TradeKeys.Key key) {
        boolean wanderer = pool.equals(TradeApply.GENERIC) || pool.equals(TradeApply.RARE);
        JsonObject row = new JsonObject();
        new TradeSampler(ctx.player(), wanderer ? null : TradeApply.profession(pool), wanderer ? 1 : TradeApply.level(pool))
                .describe(listing, key, row);

        try {
            if (row.has("form"))
                return TradeSpec.label(TradeSpec.read(row.getAsJsonObject("form")));
        } catch (TradeSpec.Invalid ignored) {
        }

        return TradeKeys.simpleName(listing.getClass());
    }
}
