package dev.watdafawx.foxstweaks.dev;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.spawnward.SpawnWard;
import dev.watdafawx.foxstweaks.spawnward.SpawnWardAccess;
import dev.watdafawx.foxstweaks.spawnward.SpawnWardData;
import dev.watdafawx.foxstweaks.spawnward.SpawnWardNetwork;
import dev.watdafawx.foxstweaks.spawnward.UpdateSpawnWardPayload;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.MobSpawnType;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;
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

        wardChecks(level, out, spawn, rules, ruleClass);
    }

    /** The Spawn Ward block: its two switches, its box, saving, removal and the screen's update path. */
    private static void wardChecks(ServerLevel level, List<String> out, Spawn spawn, List<?> rules, Class<?> ruleClass)
            throws Exception {
        BlockPos at = NEAR.below(2);
        level.setBlockAndUpdate(at, SpawnWard.BLOCK.get().defaultBlockState());
        var data = SpawnWardData.get(level);
        var ward = data.get(at);
        check(out, "ward: placing the block makes a default 64-block cube", ward != null && ward.mega && ward.dread
                && ward.minX == -64 && ward.maxX == 64 && ward.minZ == -64 && ward.maxZ == 64);

        expect(out, "ward both halves, near", spawn, rules, ruleClass, NEAR, id -> false);
        ward.dread = false;
        expect(out, "ward mega only, near (terrible_terror is exempt from the mega list)", spawn, rules, ruleClass, NEAR,
                id -> id.equals(EXEMPT));
        ward.mega = false;
        ward.dread = true;
        expect(out, "ward dread only, near", spawn, rules, ruleClass, NEAR, id -> false);
        ward.dread = false;
        expect(out, "ward both halves off, near", spawn, rules, ruleClass, NEAR, id -> true);
        ward.mega = true;
        ward.dread = true;

        expect(out, "ward, 1000 blocks away", spawn, rules, ruleClass, FAR, id -> true);

        // Corners given the wrong way round still make a box.
        ward.minX = 20; ward.maxX = -20; ward.minZ = 20; ward.maxZ = -20; ward.minY = 200; ward.maxY = 0;
        ward.normalise();
        check(out, "ward: swapped corners are put in order", ward.minX == -20 && ward.maxX == 20 && ward.minY == 0
                && ward.maxY == 200);
        expect(out, "ward, 40x40 box holds near", spawn, rules, ruleClass, NEAR, id -> false);
        ward.minX = 500; ward.maxX = 600;
        expect(out, "ward, box moved 500 blocks east", spawn, rules, ruleClass, NEAR, id -> true);
        ward.minX = -20; ward.maxX = 20; ward.minY = 0; ward.maxY = 100;
        expect(out, "ward, box ends below the spawn height", spawn, rules, ruleClass, NEAR, id -> true);
        ward.minY = 0; ward.maxY = 200;

        // Plain position checks, which every vanilla spawn goes through.
        var creeper = EntityType.CREEPER.create(level);
        var cow = EntityType.COW.create(level);
        check(out, "ward position check: creeper inside, mega on", verdict(level, creeper, NEAR, MobSpawnType.NATURAL)
                == MobSpawnEvent.PositionCheck.Result.FAIL);
        check(out, "ward position check: cow inside, dread on", verdict(level, cow, NEAR, MobSpawnType.NATURAL)
                == MobSpawnEvent.PositionCheck.Result.FAIL);
        check(out, "ward position check: spawn egg is never blocked", verdict(level, creeper, NEAR, MobSpawnType.SPAWN_EGG)
                != MobSpawnEvent.PositionCheck.Result.FAIL);
        check(out, "ward position check: outside the box", verdict(level, creeper, new BlockPos(300, 120, 0), MobSpawnType.NATURAL)
                != MobSpawnEvent.PositionCheck.Result.FAIL);
        ward.dread = false;
        check(out, "ward position check: cow with dread off", verdict(level, cow, NEAR, MobSpawnType.NATURAL)
                != MobSpawnEvent.PositionCheck.Result.FAIL);
        check(out, "ward position check: creeper with dread off, mega on", verdict(level, creeper, NEAR, MobSpawnType.NATURAL)
                == MobSpawnEvent.PositionCheck.Result.FAIL);
        ward.dread = true;

        // Saved and loaded again.
        var tag = data.save(new CompoundTag(), level.registryAccess());
        var back = SpawnWardData.FACTORY.deserializer().apply(tag, level.registryAccess());
        var w2 = back.get(at);
        check(out, "ward: survives saving and loading", w2 != null && w2.mega && w2.dread && w2.minX == ward.minX
                && w2.maxX == ward.maxX && w2.minY == ward.minY && w2.maxY == ward.maxY && w2.minZ == ward.minZ
                && w2.maxZ == ward.maxZ);

        // What the screen sends: clamped to the configured range, refused for someone else's ward.
        var player = FakePlayerFactory.getMinecraft(level);
        player.setPos(0.5, 120, 0.5);
        var applied = SpawnWardNetwork.apply(player, new UpdateSpawnWardPayload(at, true, false,
                -100000, 100000, -500, 9999, -30, 40, 0));
        int range = ServerConfig.spawnWardMaxRange();
        check(out, "ward update: corners clamped to " + range + " blocks, Y to the world, switches kept",
                applied != null && applied.minX == -range && applied.maxX == range && applied.minZ == -30
                        && applied.maxZ == 40 && applied.minY == level.getMinBuildHeight()
                        && applied.maxY == level.getMaxBuildHeight() - 1 && applied.mega && !applied.dread);
        var theirs = data.get(at);
        theirs.owner = java.util.UUID.randomUUID();
        var refused = SpawnWardNetwork.apply(player, new UpdateSpawnWardPayload(at, false, false, 0, 1, 0, 1, 0, 1, 2));
        check(out, "ward update: refused for a player who does not own it", refused == null && theirs.mega);

        // Who may edit: a PUBLIC ward by anyone (but its access stays the owner's to change), a TEAM ward only by the
        // owner's FTB team (a stranger is refused; this also runs FTB Teams' own check when it is installed).
        theirs.access = SpawnWardAccess.PUBLIC;
        player.setPos(0.5, 120, 0.5);
        var open = SpawnWardNetwork.apply(player, new UpdateSpawnWardPayload(at, false, false, 0, 1, 0, 1, 0, 1, 0));
        check(out, "ward access: a public ward is editable by a non-owner, who cannot change its access",
                open != null && !theirs.mega && theirs.access == SpawnWardAccess.PUBLIC);
        theirs.mega = true;
        theirs.access = SpawnWardAccess.TEAM;
        check(out, "ward access: a team ward is refused to someone outside the owner's team"
                + (SpawnWardNetwork.teamsInstalled() ? " (FTB Teams answered)" : " (no FTB Teams)"),
                !SpawnWardNetwork.canEdit(player, theirs));
        theirs.owner = player.getUUID();
        var mine = SpawnWardNetwork.apply(player, new UpdateSpawnWardPayload(at, true, true, 0, 1, 0, 1, 0, 1, 1));
        check(out, "ward access: the owner can ask for team access (kept only when FTB Teams is installed)",
                mine != null && mine.access == (SpawnWardNetwork.teamsInstalled() ? SpawnWardAccess.TEAM : SpawnWardAccess.PRIVATE));
        mine.access = SpawnWardAccess.PRIVATE;
        mine.minX = -20; mine.maxX = 20; mine.minZ = -20; mine.maxZ = 20; mine.minY = 0; mine.maxY = 200;
        theirs.mega = true;
        theirs.dread = true;
        theirs.owner = null;
        player.setPos(900, 120, 0);
        check(out, "ward update: refused from across the world", SpawnWardNetwork.apply(player,
                new UpdateSpawnWardPayload(at, false, false, 0, 1, 0, 1, 0, 1, 2)) == null);

        level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
        check(out, "ward: breaking the block removes it", data.get(at) == null);
        expect(out, "ward broken, near", spawn, rules, ruleClass, NEAR, id -> true);
    }

    private static MobSpawnEvent.PositionCheck.Result verdict(ServerLevel level, net.minecraft.world.entity.Mob mob,
            BlockPos at, MobSpawnType type) {
        mob.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        var event = new MobSpawnEvent.PositionCheck(mob, level, type, null);
        NeoForge.EVENT_BUS.post(event);
        return event.getResult();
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
