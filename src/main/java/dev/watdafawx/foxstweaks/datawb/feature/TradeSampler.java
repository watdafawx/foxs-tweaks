package dev.watdafawx.foxstweaks.datawb.feature;

import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerData;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.npc.VillagerTrades.ItemListing;
import net.minecraft.world.entity.npc.VillagerType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffer;

/**
 * Shows what an opaque listing offers by asking it for a few offers with fixed seeds, as a villager standing where the
 * player stands would. Offers that differ between seeds are flagged random.
 */
final class TradeSampler {
    private static final Logger LOG = LogUtils.getLogger();
    private static final int SEEDS = 8;

    private final ServerPlayer player;
    private final Entity trader;

    TradeSampler(ServerPlayer player, VillagerProfession profession, int level) {
        this.player = player;
        var world = player.serverLevel();

        if (profession == null)
            trader = EntityType.WANDERING_TRADER.create(world);
        else {
            Villager villager = EntityType.VILLAGER.create(world);
            villager.setVillagerData(new VillagerData(VillagerType.byBiome(world.getBiome(player.blockPosition())), profession, level));
            trader = villager;
        }

        // Never added to the world: listings only read the level, position and biome type from it.
        trader.moveTo(player.position());
    }

    /**
     * Fills {@code a}, {@code b}, {@code out}, {@code random}, ranges, examples and the editable {@code form} of a row.
     */
    void describe(ItemListing listing, TradeKeys.Key key, JsonObject row) {
        String type = TradeKeys.simpleName(listing.getClass());

        if (key.structureMap()) {
            structureMap(listing, row);
            return;
        }

        var registries = player.server.registryAccess();
        MerchantOffer first = null;
        Map<String, JsonObject> examples = new LinkedHashMap<>();
        int[] a = {Integer.MAX_VALUE, 0}, b = {Integer.MAX_VALUE, 0}, out = {Integer.MAX_VALUE, 0};

        for (int seed = 1; seed <= SEEDS; seed++) {
            MerchantOffer offer = offer(listing, seed);

            if (offer == null)
                continue;

            if (first == null)
                first = offer;

            range(a, offer.getBaseCostA());
            range(b, offer.getCostB());
            range(out, offer.getResult());
            TradeSpec.Side result = TradeSpec.Side.of(offer.getResult(), registries);
            var costA = TradeSpec.Side.of(offer.getBaseCostA(), registries);
            var costB = TradeSpec.Side.of(offer.getCostB(), registries);
            // Counts are shown as a range; only different items make another example.
            String signature = (result == null ? "" : result.item()) + "|" + (costA == null ? "" : costA.item()) + "|"
                    + (costB == null ? "" : costB.item());

            if (result != null)
                examples.putIfAbsent(signature, result.json());
        }

        if (first == null) {
            row.addProperty("note", "No offer right now (the listing gave none here), so it cannot be edited.");
            return;
        }

        var costA = TradeSpec.Side.of(first.getBaseCostA(), registries);
        var costB = TradeSpec.Side.of(first.getCostB(), registries);
        var result = TradeSpec.Side.of(first.getResult(), registries);

        if (costA == null || result == null) {
            row.addProperty("note", "The listing gives an empty offer, so it cannot be edited.");
            return;
        }

        var spec = new TradeSpec(costA, costB, result, first.getMaxUses(), first.getXp(), first.getPriceMultiplier());
        put(row, spec);
        boolean items = examples.size() > 1;
        boolean counts = varies(a) || varies(b) || varies(out);
        row.addProperty("random", items || counts);
        ranges(row, "aRange", a);
        ranges(row, "bRange", b);
        ranges(row, "outRange", out);

        if (items) {
            JsonArray list = new JsonArray();
            examples.values().stream().limit(4).forEach(list::add);
            row.add("examples", list);
        }

        if (type.contains("VillagerTypeItem") || type.contains("TypeSpecificTrade"))
            row.addProperty("note", "Depends on the villager's biome; shown for the biome you are in.");
    }

    /** The summary of a fixed trade. */
    static void put(JsonObject row, TradeSpec spec) {
        row.add("a", spec.costA().json());

        if (spec.costB() != null)
            row.add("b", spec.costB().json());

        row.add("out", spec.result().json());
        row.add("form", spec.json());
    }

    private MerchantOffer offer(ItemListing listing, long seed) {
        try {
            MerchantOffer offer = listing.getOffer(trader, RandomSource.create(seed));

            // A listing for some biomes only: show it for one of those.
            if (offer == null && trader instanceof Villager villager) {
                VillagerData was = villager.getVillagerData();

                for (VillagerType type : BuiltInRegistries.VILLAGER_TYPE) {
                    villager.setVillagerData(was.setType(type));
                    offer = listing.getOffer(trader, RandomSource.create(seed));

                    if (offer != null)
                        break;
                }

                villager.setVillagerData(was);
            }

            return offer;
        } catch (Exception | LinkageError e) {
            LOG.debug("Trade listing {} gave no sample: {}", listing.getClass().getName(), e.toString());
            return null;
        }
    }

    private static void range(int[] r, ItemStack stack) {
        if (stack.isEmpty())
            return;

        r[0] = Math.min(r[0], stack.getCount());
        r[1] = Math.max(r[1], stack.getCount());
    }

    private static boolean varies(int[] r) {
        return r[1] > 0 && r[0] != r[1];
    }

    private static void ranges(JsonObject row, String key, int[] r) {
        if (!varies(r))
            return;

        JsonArray a = new JsonArray();
        a.add(r[0]);
        a.add(r[1]);
        row.add(key, a);
    }

    /** Vanilla's explorer maps search the world when rolled, so they are described from their fields instead. */
    private void structureMap(ItemListing listing, JsonObject row) {
        row.addProperty("map", true);
        row.addProperty("note", "An explorer map, made when a villager rolls it. It can be turned off or removed, not edited.");
        Object cost = field(listing, "emeraldCost");
        Object name = field(listing, "displayName");

        if (cost instanceof Integer emeralds) {
            row.add("a", new TradeSpec.Side("minecraft:emerald", emeralds).json());
            row.add("b", new TradeSpec.Side("minecraft:compass", 1).json());
        }

        ItemStack map = new ItemStack(Items.FILLED_MAP);

        if (name instanceof String text)
            map.set(DataComponents.ITEM_NAME, Component.translatable(text));

        row.add("out", TradeSpec.Side.of(map, player.server.registryAccess()).json());
    }

    private static Object field(Object o, String name) {
        try {
            Field f = o.getClass().getDeclaredField(name);
            return f.trySetAccessible() ? f.get(o) : null;
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }
}
