package dev.watdafawx.foxstweaks.dev;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import dev.watdafawx.foxstweaks.Config;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/**
 * Dev-only (system property {@code foxstweaks.perfCheck}): proves the Scroll Shelf stack cache and the Fauna
 * Engine roost cache really apply to the real jars and give the same answers as the original code. Both
 * mixins use {@code require = 0}, so a changed target would otherwise fail silently. Report:
 * run-server/foxstweaks-perf-check.txt. Needs scrollshelf, Iron's Spells 'n Spellbooks (+ libs) and Fauna
 * Engine in run-server/mods. Touches no parent-mod type at compile time.
 */
@EventBusSubscriber(modid = "foxstweaks")
public final class PerfPatchCheck {
    private PerfPatchCheck() {}

    @SubscribeEvent
    public static void started(ServerStartedEvent event) {
        if (FMLEnvironment.production || !Boolean.getBoolean("foxstweaks.perfCheck"))
            return;
        var out = new ArrayList<String>();
        ServerLevel level = event.getServer().getLevel(Level.OVERWORLD);
        try {
            scrollShelf(level, out);
        } catch (Throwable t) {
            out.add("FAIL scroll shelf exception " + t);
            t.printStackTrace();
        }
        try {
            faunaRoosts(level, out);
        } catch (Throwable t) {
            out.add("FAIL fauna exception " + t);
            t.printStackTrace();
        }
        try {
            mekmmWind(level, out);
        } catch (Throwable t) {
            out.add("FAIL mekmm exception " + t);
            t.printStackTrace();
        }
        try {
            Files.write(Path.of("foxstweaks-perf-check.txt"), out);
        } catch (Exception ignored) {
        }
        event.getServer().halt(false);
    }

    private static boolean same(List<ItemStack> a, List<ItemStack> b) {
        if (a.size() != b.size())
            return false;
        for (int i = 0; i < a.size(); i++) {
            if (!ItemStack.matches(a.get(i), b.get(i)))
                return false;
        }
        return true;
    }

    private static List<ItemStack> readAll(Object handler, Method getSlots, Method getStack) throws Exception {
        int n = (Integer) getSlots.invoke(handler);
        var list = new ArrayList<ItemStack>();
        for (int i = 0; i < n; i++)
            list.add((ItemStack) getStack.invoke(handler, i));
        return list;
    }

    private static void scrollShelf(ServerLevel level, List<String> out) throws Exception {
        ResourceLocation id = ResourceLocation.parse("scrollshelf:scroll_shelf");
        Block block = BuiltInRegistries.BLOCK.get(id);
        BlockPos pos = new BlockPos(3, 120, 3);
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null) {
            out.add("FAIL no block entity at " + pos + " for " + id);
            return;
        }
        Class<?> beClass = be.getClass();
        @SuppressWarnings("unchecked")
        Object2IntMap<Object2IntMap<String>> scrolls = (Object2IntMap<Object2IntMap<String>>) beClass.getField("SCROLLS").get(be);
        String[] spells = { "fireball", "magic_missile", "firebolt", "lightning_bolt", "icicle", "poison_arrow", "heal",
                "blood_slash", "fang_strike", "raise_dead", "teleport", "haste", "evasion", "charge", "ender_beam" };
        for (String s : spells) {
            for (int lvl = 1; lvl <= 3; lvl++) {
                Object2IntMap<String> key = new Object2IntOpenHashMap<>();
                key.put("irons_spellbooks:" + s, lvl);
                scrolls.put(key, 5 + lvl);
            }
        }
        beClass.getMethod("setChanged").invoke(be);
        Object handler = beClass.getMethod("getItemHandler").invoke(be);
        Method getSlots = handler.getClass().getMethod("getSlots");
        Method getStack = handler.getClass().getMethod("getStackInSlot", int.class);
        getSlots.setAccessible(true);
        getStack.setAccessible(true);

        // Baseline from the original code.
        Config.SCROLL_SHELF_CACHE.set(false);
        List<ItemStack> baseline = readAll(handler, getSlots, getStack);
        long t0 = System.nanoTime();
        for (int i = 0; i < 200; i++)
            readAll(handler, getSlots, getStack);
        double offMs = (System.nanoTime() - t0) / 1e6;
        out.add("INFO " + baseline.size() + " slots, " + baseline.stream().filter(s -> !s.isEmpty()).count() + " filled; handler " + handler.getClass().getName());
        out.add((baseline.stream().filter(s -> !s.isEmpty()).count() == spells.length * 3 ? "PASS" : "FAIL") + " original path builds one stack per scroll kind");

        Config.SCROLL_SHELF_CACHE.set(true);
        List<ItemStack> first = readAll(handler, getSlots, getStack);
        List<ItemStack> second = readAll(handler, getSlots, getStack);
        out.add((same(baseline, first) ? "PASS" : "FAIL") + " first cached read equals the original");
        out.add((same(baseline, second) ? "PASS" : "FAIL") + " second (cache hit) read equals the original");

        t0 = System.nanoTime();
        for (int i = 0; i < 200; i++)
            readAll(handler, getSlots, getStack);
        double onMs = (System.nanoTime() - t0) / 1e6;
        out.add("INFO 200 full reads: original " + String.format("%.1f", offMs) + " ms, cached " + String.format("%.1f", onMs) + " ms");
        out.add((onMs * 2 < offMs ? "PASS" : "FAIL") + " cached reads are at least 2x faster");

        // A caller that changes a returned stack must not change what the next caller sees.
        ItemStack mine = (ItemStack) getStack.invoke(handler, 0);
        mine.setCount(1);
        mine.shrink(1);
        ItemStack again = (ItemStack) getStack.invoke(handler, 0);
        out.add((ItemStack.matches(again, baseline.get(0)) ? "PASS" : "FAIL") + " shrinking a returned stack does not poison the cache");

        // A change must show up straight away.
        Object2IntMap<String> k = new Object2IntOpenHashMap<>();
        k.put("irons_spellbooks:fireball", 1);
        scrolls.put(k, 40);
        beClass.getMethod("setChanged").invoke(be);
        List<ItemStack> afterChange = readAll(handler, getSlots, getStack);
        Config.SCROLL_SHELF_CACHE.set(false);
        List<ItemStack> afterChangeOriginal = readAll(handler, getSlots, getStack);
        Config.SCROLL_SHELF_CACHE.set(true);
        out.add((same(afterChange, afterChangeOriginal) && !same(afterChange, baseline) ? "PASS" : "FAIL") + " a deposit invalidates the cache");

        // Extract through the real handler path (simulate=false) and compare again.
        Method extract = handler.getClass().getMethod("extractItem", int.class, int.class, boolean.class);
        extract.setAccessible(true);
        extract.invoke(handler, 1, 2, false);
        List<ItemStack> afterExtract = readAll(handler, getSlots, getStack);
        Config.SCROLL_SHELF_CACHE.set(false);
        List<ItemStack> afterExtractOriginal = readAll(handler, getSlots, getStack);
        Config.SCROLL_SHELF_CACHE.set(true);
        out.add((same(afterExtract, afterExtractOriginal) ? "PASS" : "FAIL") + " extractItem invalidates the cache");
        level.setBlockAndUpdate(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
    }

    private static void faunaRoosts(ServerLevel level, List<String> out) throws Exception {
        Class<?> roosts = Class.forName("net.magister.liberanimalium.roost.Roosts", true, ServerLevel.class.getClassLoader());
        Method nearest = roosts.getMethod("nearest", ServerLevel.class, BlockPos.class, int.class, int.class);
        Field typesField = roosts.getDeclaredField("TYPES");
        typesField.setAccessible(true);
        @SuppressWarnings("unchecked")
        Set<ResourceKey<PoiType>> types = (Set<ResourceKey<PoiType>>) typesField.get(null);
        ResourceKey<PoiType> key = ResourceKey.create(net.minecraft.core.registries.Registries.POINT_OF_INTEREST_TYPE, ResourceLocation.parse("minecraft:beehive"));
        types.add(key);
        Holder<PoiType> holder = BuiltInRegistries.POINT_OF_INTEREST_TYPE.getHolderOrThrow(key);
        var rng = new java.util.Random(7);
        var placed = new ArrayList<BlockPos>();
        for (int i = 0; i < 40; i++) {
            BlockPos p = new BlockPos(rng.nextInt(200) - 100, 40 + rng.nextInt(120), rng.nextInt(200) - 100);
            level.getPoiManager().add(p, holder);
            placed.add(p);
        }
        out.add("INFO added " + placed.size() + " roost points");

        int bad = 0;
        int checked = 0;
        var origins = new ArrayList<BlockPos>();
        for (int i = 0; i < 60; i++)
            origins.add(new BlockPos(rng.nextInt(120) - 60, rng.nextInt(300) - 50, rng.nextInt(120) - 60));
        int[][] shapes = { { 96, Integer.MAX_VALUE }, { 40, Integer.MAX_VALUE }, { 96, 3 }, { 64, 1 } };
        for (int[] shape : shapes) {
            for (BlockPos origin : origins) {
                Config.FAUNA_ROOST_CACHE.set(false);
                @SuppressWarnings("unchecked")
                List<BlockPos> original = (List<BlockPos>) nearest.invoke(null, level, origin, shape[0], shape[1]);
                Config.FAUNA_ROOST_CACHE.set(true);
                @SuppressWarnings("unchecked")
                List<BlockPos> cached = (List<BlockPos>) nearest.invoke(null, level, origin, shape[0], shape[1]);
                checked++;
                if (!sameRoosts(origin, shape[1], original, cached)) {
                    bad++;
                    if (bad <= 3)
                        out.add("FAIL radius " + shape[0] + " limit " + shape[1] + " from " + origin + ": original " + original + " cached " + cached);
                }
            }
        }
        out.add((bad == 0 ? "PASS" : "FAIL") + " " + (checked - bad) + "/" + checked + " nearest() answers match the original");

        // radius below the cache threshold must stay on the live path
        BlockPos o = origins.get(0);
        Config.FAUNA_ROOST_CACHE.set(true);
        @SuppressWarnings("unchecked")
        List<BlockPos> small = (List<BlockPos>) nearest.invoke(null, level, o, 8, 4);
        Config.FAUNA_ROOST_CACHE.set(false);
        @SuppressWarnings("unchecked")
        List<BlockPos> smallOriginal = (List<BlockPos>) nearest.invoke(null, level, o, 8, 4);
        out.add((small.equals(smallOriginal) ? "PASS" : "FAIL") + " radius 8 lookups are untouched");

        for (boolean on : new boolean[] { false, true }) {
            Config.FAUNA_ROOST_CACHE.set(on);
            long t0 = System.nanoTime();
            for (int i = 0; i < 3000; i++)
                nearest.invoke(null, level, origins.get(i % origins.size()), 96, Integer.MAX_VALUE);
            out.add("INFO 3000 nearest(96) calls with cache " + (on ? "on " : "off") + ": " + String.format("%.1f", (System.nanoTime() - t0) / 1e6) + " ms");
        }
        Config.FAUNA_ROOST_CACHE.set(true);
        for (BlockPos p : placed)
            level.getPoiManager().remove(p);
        types.remove(key);
    }

    /** Large Wind Generator: block entity scan vs mekmm's own block scan (toggle off), over near, far and removed cases. */
    private static void mekmmWind(ServerLevel level, List<String> out) throws Exception {
        Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("mekmm:large_wind_generator"));
        if (block == net.minecraft.world.level.block.Blocks.AIR) {
            out.add("INFO mekmm not loaded, skipped");
            return;
        }
        out.add("INFO mekmm version gate: " + dev.watdafawx.foxstweaks.compat.MekmmWindCheck.isOldVersion());
        // chunk x of the base is 12; neighbours at 14 (2 chunks away, counts) and 15 (3 away, does not)
        BlockPos base = new BlockPos(200, 100, 200);
        BlockPos near = new BlockPos(232, 100, 200);
        BlockPos far = new BlockPos(248, 100, 200);
        for (BlockPos p : new BlockPos[] { base, near, far })
            level.getChunk(p.getX() >> 4, p.getZ() >> 4);
        level.setBlockAndUpdate(base, block.defaultBlockState());
        BlockEntity be = level.getBlockEntity(base);
        if (be == null) {
            out.add("FAIL no block entity for mekmm:large_wind_generator");
            return;
        }
        Method check = be.getClass().getDeclaredMethod("checkSameBlockNearby");
        check.setAccessible(true);
        int bad = 0;
        String[] steps = { "alone", "with a generator 2 chunks away", "with the neighbour removed", "with one 3 chunks away" };
        for (int step = 0; step < steps.length; step++) {
            if (step == 1)
                level.setBlockAndUpdate(near, block.defaultBlockState());
            if (step == 2)
                level.setBlockAndUpdate(near, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            if (step == 3)
                level.setBlockAndUpdate(far, block.defaultBlockState());
            Config.MEKMM_WIND_CHECK.set(false);
            long t0 = System.nanoTime();
            boolean original = (Boolean) check.invoke(be);
            long slow = System.nanoTime() - t0;
            Config.MEKMM_WIND_CHECK.set(true);
            t0 = System.nanoTime();
            boolean patched = (Boolean) check.invoke(be);
            long fast = System.nanoTime() - t0;
            boolean want = step == 1;
            boolean ok = original == patched && patched == want;
            if (!ok)
                bad++;
            out.add((ok ? "PASS " : "FAIL ") + steps[step] + ": original " + original + ", patched " + patched
                    + ", expected " + want + " (" + String.format("%.1f", slow / 1e6) + " ms -> "
                    + String.format("%.2f", fast / 1e6) + " ms)");
        }
        out.add((bad == 0 ? "PASS" : "FAIL") + " wind generator check matches the original");
        level.setBlockAndUpdate(base, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(far, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
    }

    private static boolean sameRoosts(BlockPos origin, int limit, List<BlockPos> a, List<BlockPos> b) {
        if (a.size() != b.size())
            return false;
        // Equal distances may come out in either order, so compare per-position distance, then as sets when no limit cut it.
        Comparator<BlockPos> byDist = Comparator.comparingDouble(p -> p.distSqr(origin));
        for (int i = 0; i < a.size(); i++) {
            if (byDist.compare(a.get(i), b.get(i)) != 0)
                return false;
        }
        return limit != Integer.MAX_VALUE || new java.util.HashSet<>(a).equals(new java.util.HashSet<>(b));
    }
}
