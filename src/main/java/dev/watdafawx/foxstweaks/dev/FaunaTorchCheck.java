package dev.watdafawx.foxstweaks.dev;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import dev.watdafawx.foxstweaks.Config;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/**
 * Dev-only (system property {@code foxstweaks.faunaTorchCheck}): proves TorchMaster stops Fauna Engine's own
 * spawner, by running it for every Book of Dragons spawn rule near and far from a mega torch and a dread lamp.
 * Both mixins use {@code require = 0}, so a changed target would otherwise fail silently. Needs Book of
 * Dragons, Fauna Engine and TorchMaster in run-torch/mods, and {@code "-bookofdragons:terrible_terror"} in
 * run-torch/config/torchmaster.toml's megaTorchEntityBlockListOverrides. Report:
 * run-torch/foxstweaks-faunatorch-check.txt. Touches no parent-mod type at compile time.
 */
@EventBusSubscriber(modid = "foxstweaks")
public final class FaunaTorchCheck {
    private FaunaTorchCheck() {}

    private static final String EXEMPT = "bookofdragons:terrible_terror";
    private static final BlockPos NEAR = new BlockPos(0, 120, 0);
    private static final BlockPos FAR = new BlockPos(1000, 120, 0);

    private static int joined;

    @SubscribeEvent
    public static void started(ServerStartedEvent event) {
        if (FMLEnvironment.production || !Boolean.getBoolean("foxstweaks.faunaTorchCheck"))
            return;
        var out = new ArrayList<String>();
        try {
            run(event.getServer().getLevel(Level.OVERWORLD), out);
        } catch (Throwable t) {
            out.add("FAIL exception " + t);
            t.printStackTrace();
        }
        out.add(out.stream().anyMatch(l -> l.startsWith("FAIL")) ? "done: FAILURES" : "done: ALL PASS");
        try {
            Files.write(Path.of("foxstweaks-faunatorch-check.txt"), out);
        } catch (Exception ignored) {
        }
        event.getServer().halt(false);
    }

    private static void run(ServerLevel level, List<String> out) throws Exception {
        Class<?> spawner = Class.forName("net.magister.liberanimalium.spawn.FaunaSpawner");
        Class<?> ruleClass = Class.forName("net.magister.liberanimalium.spawn.SpawnRule");
        Class<?> census = Class.forName("net.magister.liberanimalium.spawn.Census");
        Method spawnGroup = spawner.getMethod("spawnGroup", ServerLevel.class, ruleClass, BlockPos.class, census,
                boolean.class);
        Method censusOf = census.getMethod("of", ServerLevel.class);
        var rules = (List<?>) Class.forName("net.magister.liberanimalium.spawn.SpawnRules")
                .getMethod("of", String.class).invoke(null, "bookofdragons");

        for (BlockPos at : new BlockPos[] {NEAR, FAR}) {
            level.setChunkForced(at.getX() >> 4, at.getZ() >> 4, true);
            level.getChunk(at);
        }
        NeoForge.EVENT_BUS.addListener((EntityJoinLevelEvent e) -> {
            if (BuiltInRegistries.ENTITY_TYPE.getKey(e.getEntity().getType()).getNamespace().equals("bookofdragons"))
                joined++;
        });

        var species = new TreeSet<String>();
        for (Object rule : rules)
            species.add(id(ruleClass, rule));
        out.add("rules " + rules.size() + ", species " + species);
        check(out, "rules loaded", species.size() >= 10 && species.contains(EXEMPT));

        Spawn spawn = (rule, at) -> (Integer) spawnGroup.invoke(null, level, rule, at, censusOf.invoke(null, level),
                false);
        BlockPos torch = NEAR.below(2);

        expect(out, "no torch", spawn, rules, ruleClass, NEAR, id -> true);

        place(level, torch, "torchmaster:megatorch");
        expect(out, "mega torch, near", spawn, rules, ruleClass, NEAR, id -> id.equals(EXEMPT));
        expect(out, "mega torch, 1000 blocks away", spawn, rules, ruleClass, FAR, id -> true);

        Config.FAUNA_SPAWN_CHECKS.set(false);
        expect(out, "mega torch, faunaSpawnChecks off", spawn, rules, ruleClass, NEAR, id -> true);
        Config.FAUNA_SPAWN_CHECKS.set(true);

        level.setBlockAndUpdate(torch, Blocks.AIR.defaultBlockState());
        expect(out, "mega torch broken", spawn, rules, ruleClass, NEAR, id -> true);

        place(level, torch, "torchmaster:dreadlamp");
        // The override above is the mega torch's list; the dread lamp has its own, which has every species.
        expect(out, "dread lamp, near", spawn, rules, ruleClass, NEAR, id -> false);
        // Cost of a refusal: Fauna builds the creature before we can ask about it.
        long start = System.nanoTime();
        for (int i = 0; i < 200; i++)
            spawn.at(rules.get(i % rules.size()), NEAR);
        out.add(String.format("info 200 refused spawns: %.1f ms", (System.nanoTime() - start) / 1e6));
        expect(out, "dread lamp, 1000 blocks away", spawn, rules, ruleClass, FAR, id -> true);
        level.setBlockAndUpdate(torch, Blocks.AIR.defaultBlockState());
        expect(out, "dread lamp broken", spawn, rules, ruleClass, NEAR, id -> true);
    }

    private interface Spawn {
        int at(Object rule, BlockPos pos) throws Exception;
    }

    private static String id(Class<?> ruleClass, Object rule) throws Exception {
        return EntityType.getKey((EntityType<?>) ruleClass.getMethod("type").invoke(rule)).toString();
    }

    private static void place(ServerLevel level, BlockPos pos, String block) {
        Block b = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(block));
        level.setBlockAndUpdate(pos, b.defaultBlockState());
    }

    /** Runs every rule once and checks which ones put a creature into the world. */
    private static void expect(List<String> out, String name, Spawn spawn, List<?> rules, Class<?> ruleClass,
            BlockPos at, java.util.function.Predicate<String> spawns) throws Exception {
        var wrong = new TreeSet<String>();
        int total = 0;
        for (Object rule : rules) {
            String id = id(ruleClass, rule);
            int before = joined;
            int reported = spawn.at(rule, at);
            int added = joined - before;
            total += added;
            boolean want = spawns.test(id);
            if (want != (added > 0) || reported != added)
                wrong.add(id + " added " + added + " reported " + reported);
        }
        check(out, name + " (" + total + " creatures)" + (wrong.isEmpty() ? "" : " " + wrong), wrong.isEmpty());
    }

    private static void check(List<String> out, String name, boolean ok) {
        out.add((ok ? "PASS " : "FAIL ") + name);
    }
}
