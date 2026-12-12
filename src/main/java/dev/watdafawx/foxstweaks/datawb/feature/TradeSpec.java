package dev.watdafawx.foxstweaks.datawb.feature;

import java.util.Optional;

import com.google.gson.JsonObject;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.arguments.item.ItemInput;
import net.minecraft.commands.arguments.item.ItemParser;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponentPredicate;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.npc.VillagerTrades.ItemListing;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;

/**
 * A trade as the player writes it: items in {@code /give} syntax ({@code id[components]}) with counts, plus the offer's
 * numbers. {@code costB} is null for a one-item price.
 */
record TradeSpec(Side costA, Side costB, Side result, int maxUses, int xp, float multiplier) {
    static final int MAX_TEXT = 32000;
    static final int MAX_USES = 100000;
    static final int MAX_XP = 10000;
    static final float MAX_MULTIPLIER = 10F;

    record Side(String item, int count) {
        JsonObject json() {
            JsonObject o = new JsonObject();
            o.addProperty("item", item);
            o.addProperty("count", count);
            return o;
        }

        static Side of(ItemStack stack, HolderLookup.Provider registries) {
            if (stack.isEmpty())
                return null;

            String text = new ItemInput(stack.getItemHolder(), stack.getComponentsPatch()).serialize(registries);
            return new Side(text, stack.getCount());
        }
    }

    /** Why a trade cannot be used; the message is shown to the player as is. */
    static final class Invalid extends Exception {
        Invalid(String message) {
            super(message);
        }
    }

    JsonObject json() {
        JsonObject o = new JsonObject();
        o.add("costA", costA.json());

        if (costB != null)
            o.add("costB", costB.json());

        o.add("result", result.json());
        o.addProperty("maxUses", maxUses);
        o.addProperty("xp", xp);
        o.addProperty("priceMultiplier", multiplier);
        return o;
    }

    /** Reads the JSON shape only; {@link #listing} checks the items. */
    static TradeSpec read(JsonObject o) throws Invalid {
        Side a = side(o, "costA", "First cost");
        Side b = side(o, "costB", "Second cost");
        Side result = side(o, "result", "Result");

        if (a == null)
            throw new Invalid("First cost: pick an item.");

        if (result == null)
            throw new Invalid("Result: pick an item.");

        int uses = whole(o, "maxUses", "Max uses", 1, MAX_USES);
        int xp = whole(o, "xp", "Villager XP", 0, MAX_XP);
        double mult = number(o, "priceMultiplier", "Price multiplier");

        if (!(mult >= 0 && mult <= MAX_MULTIPLIER))
            throw new Invalid("Price multiplier must be between 0 and " + (int) MAX_MULTIPLIER + ".");

        return new TradeSpec(a, b, result, uses, xp, (float) mult);
    }

    private static Side side(JsonObject o, String key, String name) throws Invalid {
        if (!o.has(key) || !o.get(key).isJsonObject())
            return null;

        JsonObject s = o.getAsJsonObject(key);
        String item = s.has("item") ? s.get("item").getAsString().trim() : "";

        if (item.isEmpty())
            return null;

        if (item.length() > MAX_TEXT)
            throw new Invalid(name + ": the item's data is too long.");

        return new Side(item, whole(s, "count", name + " count", 1, 99));
    }

    private static double number(JsonObject o, String key, String name) throws Invalid {
        try {
            return o.get(key).getAsDouble();
        } catch (RuntimeException e) {
            throw new Invalid(name + " must be a number.");
        }
    }

    private static int whole(JsonObject o, String key, String name, int min, int max) throws Invalid {
        double v = number(o, key, name);

        if (v != Math.rint(v) || v < min || v > max)
            throw new Invalid(name + " must be a whole number from " + min + " to " + max + ".");

        return (int) v;
    }

    private static ItemStack stack(Side side, String name, HolderLookup.Provider registries) throws Invalid {
        ItemStack stack;

        try {
            var reader = new StringReader(side.item);
            var parsed = new ItemParser(registries).parse(reader);

            if (reader.canRead())
                throw new Invalid(name + ": unexpected text after the item: " + reader.getRemaining());

            stack = new ItemInput(parsed.item(), parsed.components()).createItemStack(1, false);
        } catch (CommandSyntaxException e) {
            throw new Invalid(name + ": " + e.getRawMessage().getString());
        }

        if (stack.isEmpty() || stack.is(Items.AIR))
            throw new Invalid(name + ": air cannot be traded.");

        if (side.count > stack.getMaxStackSize())
            throw new Invalid(name + ": " + stack.getHoverName().getString() + " only stacks to " + stack.getMaxStackSize() + ".");

        stack.setCount(side.count);
        return stack;
    }

    private static ItemCost cost(ItemStack stack) {
        var builder = DataComponentPredicate.builder();
        DataComponentPatch patch = stack.getComponentsPatch();

        // A price with data (a named or enchanted item) asks for exactly that data.
        for (var entry : patch.entrySet())
            entry.getValue().ifPresent(v -> expect(builder, entry.getKey(), v));

        return new ItemCost(stack.getItemHolder(), stack.getCount(), builder.build());
    }

    @SuppressWarnings("unchecked")
    private static <T> void expect(DataComponentPredicate.Builder builder, DataComponentType<?> type, Object value) {
        builder.expect((DataComponentType<T>) type, (T) value);
    }

    /** Checks the items against the registries and builds the listing villagers roll from. */
    ItemListing listing(HolderLookup.Provider registries) throws Invalid {
        ItemCost a = cost(stack(costA, "First cost", registries));
        Optional<ItemCost> b = costB == null ? Optional.empty() : Optional.of(cost(stack(costB, "Second cost", registries)));
        ItemStack out = stack(result, "Result", registries);
        return (trader, random) -> new MerchantOffer(a, b, out.copy(), maxUses, xp, multiplier);
    }

    /** "Emerald x3 + Book for Bookshelf", for the file and for trades that are gone. */
    static String label(TradeSpec spec) {
        String cost = spec.costA.count + " " + shortName(spec.costA.item);

        if (spec.costB != null)
            cost += " + " + spec.costB.count + " " + shortName(spec.costB.item);

        return cost + " for " + spec.result.count + " " + shortName(spec.result.item);
    }

    private static String shortName(String item) {
        int data = item.indexOf('[');
        String id = data < 0 ? item : item.substring(0, data);
        var rl = net.minecraft.resources.ResourceLocation.tryParse(id);
        return rl == null || !BuiltInRegistries.ITEM.containsKey(rl) ? id : BuiltInRegistries.ITEM.get(rl).getDescription().getString();
    }
}
