package dev.watdafawx.foxstweaks.datawb.feature;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

/**
 * Rolls a table many times on the server and reports, per item, how often a roll gives it and how many on average.
 * Only the table itself is rolled: global loot modifiers are skipped, and map functions are cut out first (they search
 * the world for structures and save a new map for every roll).
 */
final class LootPreview {
    private static final int MAX_ROLLS = 10_000;
    /** A pool that rolls more than this would hang the server inside a single roll of the table. */
    private static final int MAX_POOL_ROLLS = 1000;
    private static final long BUDGET_NANOS = 1_500_000_000L;
    private static final long GAP_MS = 300;
    private static final int ROWS = 100;
    private static final Map<UUID, Long> LAST = new HashMap<>();

    private LootPreview() {
    }

    static void run(FeatureContext ctx) {
        ServerPlayer player = ctx.player();
        var server = player.server;
        JsonObject body = ctx.body();
        ResourceLocation id = ResourceLocation.tryParse(LootTables.text(body, "id"));
        long now = System.currentTimeMillis();
        Long last = LAST.put(player.getUUID(), now);

        if (id == null || last != null && now - last < GAP_MS)
            return;

        JsonObject table = null;

        // Rolling typed JSON runs whatever it says on the server, so only people who may save it get that.
        if (body.has("table") && body.get("table").isJsonObject() && dev.watdafawx.foxstweaks.datawb.DataWorkbench.mayEdit(player))
            table = body.getAsJsonObject("table").deepCopy();
        else {
            LootTable live = LootTables.live(server, id);

            if (live != null)
                table = LootTables.encode(server, live);
        }

        if (table == null) {
            ctx.message(false, "Nothing to roll for " + id + ".");
            return;
        }

        boolean maps = stripMaps(table);

        if (tooManyRolls(table)) {
            ctx.message(false, "Not rolled: a pool rolls more than " + MAX_POOL_ROLLS + " times.");
            return;
        }

        LootTables.Checked checked = LootTables.check(server, table);

        if (checked.error() != null) {
            ctx.message(false, "Cannot roll, the table does not load: " + checked.error());
            return;
        }

        int wanted = Math.max(1, Math.min(MAX_ROLLS, LootTables.number(body, "rolls", 1000)));
        roll(ctx, id, checked.table(), wanted, maps);
    }

    private static boolean stripMaps(JsonElement element) {
        boolean found = false;

        if (element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();

            for (int i = array.size() - 1; i >= 0; i--) {
                JsonElement e = array.get(i);

                if (e.isJsonObject() && LootTables.text(e.getAsJsonObject(), "function").endsWith("exploration_map")) {
                    array.remove(i);
                    found = true;
                }
                else
                    found |= stripMaps(e);
            }
        }
        else if (element.isJsonObject())
            for (var e : element.getAsJsonObject().entrySet())
                found |= stripMaps(e.getValue());

        return found;
    }

    private static boolean tooManyRolls(JsonElement element) {
        if (element.isJsonArray()) {
            for (JsonElement e : element.getAsJsonArray())
                if (tooManyRolls(e))
                    return true;

            return false;
        }

        if (!element.isJsonObject())
            return false;

        JsonObject o = element.getAsJsonObject();

        for (var e : o.entrySet()) {
            if (e.getKey().equals("rolls") && maxNumber(e.getValue()) > MAX_POOL_ROLLS)
                return true;

            if (tooManyRolls(e.getValue()))
                return true;
        }

        return false;
    }

    /** The largest literal in a number provider. */
    private static double maxNumber(JsonElement e) {
        if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber())
            return e.getAsDouble();

        double max = 0;

        if (e.isJsonObject())
            for (var child : e.getAsJsonObject().entrySet())
                max = Math.max(max, maxNumber(child.getValue()));

        return max;
    }

    private static EntityType<?> entityOf(ResourceLocation id) {
        for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE)
            if (type.getDefaultLootTable().location().equals(id))
                return type;

        // Variant tables such as entities/sheep/white.
        String path = id.getPath();

        if (!path.startsWith("entities/"))
            return null;

        String name = path.substring("entities/".length());
        int slash = name.indexOf('/');
        var type = ResourceLocation.tryBuild(id.getNamespace(), slash < 0 ? name : name.substring(0, slash));
        return type == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(type).orElse(null);
    }

    private static Block blockOf(ResourceLocation id) {
        for (Block block : BuiltInRegistries.BLOCK)
            if (block.getLootTable().location().equals(id))
                return block;

        return Blocks.STONE;
    }

    private static void roll(FeatureContext ctx, ResourceLocation id, LootTable table, int wanted, boolean maps) {
        ServerPlayer player = ctx.player();
        var level = player.serverLevel();
        JsonObject body = ctx.body();
        boolean killer = LootTables.flag(body, "killer");
        var set = table.getParamSet();
        ItemStack tool = LootTables.flag(body, "tool") ? player.getMainHandItem().copy() : ItemStack.EMPTY;
        var fake = FakePlayerFactory.getMinecraft(level);
        ItemStack before = fake.getMainHandItem();
        fake.setItemInHand(InteractionHand.MAIN_HAND, tool);
        fake.setPos(player.position());

        try {
            Entity subject = player;
            EntityType<?> type = set == LootContextParamSets.ENTITY || id.getPath().startsWith("entities/") ? entityOf(id) : null;

            if (type != null) {
                Entity made = type.create(level);

                if (made != null) {
                    made.setPos(player.position());
                    subject = made;
                }
            }
            else if (set == LootContextParamSets.BLOCK || set == LootContextParamSets.CHEST)
                subject = fake;

            var params = new LootParams.Builder(level)
                    .withParameter(LootContextParams.ORIGIN, player.position())
                    .withParameter(LootContextParams.THIS_ENTITY, subject)
                    .withParameter(LootContextParams.BLOCK_STATE, blockOf(id).defaultBlockState())
                    .withParameter(LootContextParams.TOOL, tool)
                    .withParameter(LootContextParams.ENCHANTMENT_LEVEL, 1)
                    .withParameter(LootContextParams.ENCHANTMENT_ACTIVE, true)
                    .withParameter(LootContextParams.DAMAGE_SOURCE,
                            killer ? level.damageSources().playerAttack(fake) : level.damageSources().generic());

            if (killer) {
                params.withParameter(LootContextParams.LAST_DAMAGE_PLAYER, fake);
                params.withParameter(LootContextParams.ATTACKING_ENTITY, fake);
                params.withParameter(LootContextParams.DIRECT_ATTACKING_ENTITY, fake);
            }

            // The empty set requires nothing and NeoForge lets extra parameters through. An explicit random source keeps
            // the table's saved random sequence untouched.
            LootContext context = new LootContext.Builder(params.create(LootContextParamSets.EMPTY))
                    .withOptionalRandomSource(RandomSource.create())
                    .create(Optional.empty());

            Map<String, Integer> hits = new HashMap<>();
            Map<String, Long> counts = new HashMap<>();
            Set<String> inRoll = new HashSet<>();
            long end = System.nanoTime() + BUDGET_NANOS;
            int done = 0;
            int empty = 0;
            String failure = null;

            while (done < wanted && System.nanoTime() < end) {
                inRoll.clear();

                try {
                    drop(table, context, stack -> {
                        if (stack.isEmpty())
                            return;

                        String key = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
                        counts.merge(key, (long) stack.getCount(), Long::sum);
                        inRoll.add(key);
                    });
                } catch (RuntimeException e) {
                    failure = String.valueOf(e.getMessage());
                    break;
                }

                inRoll.forEach(k -> hits.merge(k, 1, Integer::sum));

                if (inRoll.isEmpty())
                    empty++;

                done++;
            }

            List<String> items = new ArrayList<>(counts.keySet());
            items.sort(Comparator.<String>comparingInt(k -> -hits.getOrDefault(k, 0)).thenComparing(k -> k));
            JsonArray rows = new JsonArray();
            int rolled = Math.max(1, done);

            for (String key : items.subList(0, Math.min(ROWS, items.size()))) {
                JsonObject row = new JsonObject();
                row.addProperty("item", key);
                row.addProperty("chance", (double) hits.getOrDefault(key, 0) / rolled);
                row.addProperty("avg", (double) counts.get(key) / rolled);
                rows.add(row);
            }

            JsonObject out = new JsonObject();
            out.addProperty("op", "preview");
            out.addProperty("id", id.toString());
            out.addProperty("rolls", done);
            out.addProperty("empty", (double) empty / rolled);
            out.addProperty("kinds", items.size());
            out.add("items", rows);
            List<String> notes = new ArrayList<>();

            if (failure != null)
                notes.add("Stopped by an error: " + failure);
            else if (done < wanted)
                notes.add("Stopped early (this table is slow to roll).");

            if (maps)
                notes.add("Maps are not made here.");

            if (tool.isEmpty() && LootTables.flag(body, "tool"))
                notes.add("Your hand is empty.");

            out.addProperty("note", String.join(" ", notes));
            ctx.reply(out);
        } finally {
            fake.setItemInHand(InteractionHand.MAIN_HAND, before);
        }
    }

    /** The table alone: {@code getRandomItems} would also run global loot modifiers. */
    @SuppressWarnings("deprecation")
    private static void drop(LootTable table, LootContext context, java.util.function.Consumer<ItemStack> out) {
        table.getRandomItemsRaw(context, out);
    }
}
