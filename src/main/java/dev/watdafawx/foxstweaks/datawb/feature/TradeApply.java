package dev.watdafawx.foxstweaks.datawb.feature;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.npc.VillagerTrades;
import net.minecraft.world.entity.npc.VillagerTrades.ItemListing;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.village.VillagerTradesEvent;
import net.neoforged.neoforge.event.village.WandererTradesEvent;

/**
 * Puts {@link TradeStore}'s changes into the game's trade tables. NeoForge rebuilds those tables from scratch on every
 * data load ({@code /reload} included) and posts the two trade events, where we run last; a save in the editor rewrites
 * the one table it changed, so nothing needs a reload. Without the file the tables are only looked at, never touched.
 */
public final class TradeApply {
    private static final Logger LOG = LogUtils.getLogger();
    static final String GENERIC = "wanderer/generic", RARE = "wanderer/rare";

    /** A table as it was without us, and what we left in it. */
    private record State(List<ItemListing> base, List<ItemListing> applied) {
    }

    private static final Map<String, State> STATES = new HashMap<>();

    private TradeApply() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, TradeApply::onVillagerTrades);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, TradeApply::onWandererTrades);
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> STATES.clear());
    }

    private static void onVillagerTrades(VillagerTradesEvent event) {
        ResourceLocation profession = BuiltInRegistries.VILLAGER_PROFESSION.getKey(event.getType());
        TradeStore store = load();

        for (int level = 1; level <= 5; level++) {
            List<ItemListing> list = event.getTrades().get(level);

            if (list != null)
                rewrite(pool(profession, level), list, store, event.getRegistryAccess());
        }
    }

    private static void onWandererTrades(WandererTradesEvent event) {
        TradeStore store = load();
        rewrite(GENERIC, event.getGenericTrades(), store, event.getRegistryAccess());
        rewrite(RARE, event.getRareTrades(), store, event.getRegistryAccess());
    }

    private static TradeStore load() {
        TradeStore store = TradeStore.load();

        if (store.error != null)
            LOG.error("{} cannot be read, trade changes are not applied: {}", TradeStore.file(), store.error);

        return store;
    }

    private static void rewrite(String pool, List<ItemListing> list, TradeStore store, HolderLookup.Provider registries) {
        List<ItemListing> base = new ArrayList<>(list);
        TradeStore.Pool edits = store.pools.get(pool);

        if (edits == null) {
            STATES.put(pool, new State(base, base));
            return;
        }

        List<ItemListing> applied = apply(pool, base, edits, registries);
        list.clear();
        list.addAll(applied);
        STATES.put(pool, new State(base, applied));
    }

    static String pool(ResourceLocation profession, int level) {
        return profession + "/" + level;
    }

    private static List<ItemListing> apply(String pool, List<ItemListing> base, TradeStore.Pool edits, HolderLookup.Provider registries) {
        List<ItemListing> out = new ArrayList<>();
        List<TradeKeys.Key> keys = edits.changes.isEmpty() ? null : TradeKeys.of(base, registries);

        for (int i = 0; i < base.size(); i++) {
            TradeStore.Change change = keys == null ? null : edits.changes.get(keys.get(i).key());

            if (change == null) {
                out.add(base.get(i));
                continue;
            }

            if (change.removed || change.off)
                continue;

            ItemListing own = change.trade == null ? null : listing(pool, change.trade, registries);
            out.add(own == null ? base.get(i) : own);
        }

        for (TradeStore.Added added : edits.added.values()) {
            ItemListing own = added.off ? null : listing(pool, added.trade, registries);

            if (own != null)
                out.add(own);
        }

        // The wandering trader picks one rare offer by index, which fails on an empty table: leave a no-offer entry.
        if (pool.equals(RARE) && out.isEmpty())
            out.add((trader, random) -> null);

        return out;
    }

    private static ItemListing listing(String pool, com.google.gson.JsonObject trade, HolderLookup.Provider registries) {
        try {
            return TradeSpec.read(trade).listing(registries);
        } catch (TradeSpec.Invalid | RuntimeException e) {
            LOG.warn("Trade in {} skipped ({}): {}", pool, e.getMessage(), trade);
            return null;
        }
    }

    /** The game's table for a pool right now; empty for a pool that has none. */
    private static List<ItemListing> current(String pool) {
        ItemListing[] array;

        if (pool.equals(GENERIC) || pool.equals(RARE))
            array = VillagerTrades.WANDERING_TRADER_TRADES.get(pool.equals(GENERIC) ? 1 : 2);
        else {
            var levels = VillagerTrades.TRADES.get(profession(pool));
            array = levels == null ? null : levels.get(level(pool));
        }

        return array == null ? new ArrayList<>() : new ArrayList<>(Arrays.asList(array));
    }

    static VillagerProfession profession(String pool) {
        return BuiltInRegistries.VILLAGER_PROFESSION.get(ResourceLocation.parse(pool.substring(0, pool.lastIndexOf('/'))));
    }

    static int level(String pool) {
        return Integer.parseInt(pool.substring(pool.lastIndexOf('/') + 1));
    }

    /**
     * The listings of a pool without our changes. Trades another mod put into (or took out of) the table after the data
     * load are carried over.
     */
    static List<ItemListing> base(String pool) {
        List<ItemListing> now = current(pool);
        State state = STATES.get(pool);

        if (state == null)
            return now;

        Set<ItemListing> applied = identity(state.applied), present = identity(now);
        List<ItemListing> base = new ArrayList<>(state.base);
        base.removeIf(l -> applied.contains(l) && !present.contains(l));
        Set<ItemListing> kept = identity(base);

        for (ItemListing listing : now)
            if (!applied.contains(listing) && !kept.contains(listing))
                base.add(listing);

        return base;
    }

    private static Set<ItemListing> identity(List<ItemListing> list) {
        Set<ItemListing> set = Collections.newSetFromMap(new IdentityHashMap<>());
        set.addAll(list);
        return set;
    }

    /** Rewrites one pool's table from the saved changes, without a reload. */
    static void refresh(String pool, TradeStore store, HolderLookup.Provider registries) {
        List<ItemListing> base = base(pool);
        TradeStore.Pool edits = store.pools.get(pool);
        List<ItemListing> applied = edits == null ? base : apply(pool, base, edits, registries);
        ItemListing[] array = applied.toArray(new ItemListing[0]);
        STATES.put(pool, new State(base, applied));

        if (pool.equals(GENERIC) || pool.equals(RARE))
            VillagerTrades.WANDERING_TRADER_TRADES.put(pool.equals(GENERIC) ? 1 : 2, array);
        else
            VillagerTrades.TRADES.computeIfAbsent(profession(pool), k -> new Int2ObjectOpenHashMap<>()).put(level(pool), array);
    }
}
