package dev.watdafawx.foxstweaks.dev;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import appeng.api.AECapabilities;
import dev.watdafawx.foxstweaks.dev.ritual.ArsRigs;
import dev.watdafawx.foxstweaks.dev.ritual.AstralRigs;
import dev.watdafawx.foxstweaks.dev.ritual.BloodRigs;
import dev.watdafawx.foxstweaks.dev.ritual.MalumRigs;
import dev.watdafawx.foxstweaks.dev.ritual.MysticalPlusRigs;
import dev.watdafawx.foxstweaks.dev.ritual.MysticalRigs;
import dev.watdafawx.foxstweaks.dev.ritual.NatureRigs;
import dev.watdafawx.foxstweaks.dev.ritual.OccultRigs;
import dev.watdafawx.foxstweaks.dev.ritual.PotionRigs;
import dev.watdafawx.foxstweaks.dev.ritual.RitualLane;
import dev.watdafawx.foxstweaks.dev.ritual.RitualRig;
import dev.watdafawx.foxstweaks.dev.ritual.TechRigs;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;

/**
 * Dev-only headless check of pattern providers on ritual machines: real networks ({@link RitualLane}), real machines of every mod that is
 * there ({@link RitualRig}), real jobs, and a count of every item. {@code runRitualCheck} with all of the mods, {@code runRitualNoneCheck}
 * with none of them. Writes {@code foxstweaks-ritual-check.txt}. {@code -PritualOnly=mod+mod}: only these.
 */
public final class RitualCheck {
    private static final int CHUNK = 40, APART = 4;
    private static final String NIGHT = "astralsorcery";

    private final CheckReport report = new CheckReport("Ritual check");
    private final ServerSteps s = new ServerSteps(report, "foxstweaks-ritual-check.txt");
    private final List<RitualLane> lanes = new ArrayList<>();

    public static void install() {
        NeoForge.EVENT_BUS.addListener((ServerAboutToStartEvent event) -> new RitualCheck().plan());
    }

    /** By mod, so that none of these classes loads without its mod. */
    public static Map<String, Supplier<List<RitualRig>>> rigs() {
        var all = new LinkedHashMap<String, Supplier<List<RitualRig>>>();
        all.put("mysticalagriculture", () -> MysticalRigs.all());
        all.put("mysticalagricultureplus", () -> MysticalPlusRigs.all());
        all.put("ars_nouveau", () -> ArsRigs.all());
        all.put("actuallyadditions", () -> List.of(new TechRigs.Empowerer()));
        all.put("powah", () -> List.of(new TechRigs.EnergizingOrb()));
        all.put("draconicevolution", () -> List.of(new TechRigs.Fusion()));
        all.put("naturesaura", () -> NatureRigs.all());
        all.put("neovitae", () -> BloodRigs.NeoVitae.all());
        all.put("evilcraft", () -> BloodRigs.EvilCraft.all());
        all.put("occultism", () -> List.of(new OccultRigs.Bowl()));
        all.put("theurgy", () -> List.of(new OccultRigs.Reformation()));
        all.put("forbidden_arcanus", () -> List.of(new OccultRigs.HephaestusForge()));
        all.put("rootsclassic", () -> PotionRigs.Roots.all());
        all.put("reliquary", () -> PotionRigs.Reliquary.all());
        all.put("malum", () -> MalumRigs.all());
        all.put(NIGHT, () -> AstralRigs.all());
        return all;
    }

    private static BlockPos base(int lane) {
        return new BlockPos(CHUNK * 16 + 6, 100, (CHUNK + lane * APART) * 16 + 6);
    }

    private void plan() {
        var only = System.getProperty("foxstweaks.ritualCheck.only", "");
        var here = rigs().entrySet().stream().filter(one -> ModList.get().isLoaded(one.getKey()) && (only.isEmpty() || List.of(only.split("\\+")).contains(one.getKey()))).toList();

        s.then(20, p -> {
            var level = p.serverLevel();
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, p.server);
            level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false, p.server);

            for (var lane = 0; lane < here.size(); lane++)
                for (var x = -1; x <= 1; x++)
                    for (var z = -1; z <= 1; z++)
                        level.setChunkForced(CHUNK + x, CHUNK + lane * APART + z, true);
        });

        if (here.isEmpty())
            none();

        for (var i = 0; i < here.size(); i++) {
            var lane = i;
            s.until(null, 20000, () -> at(base(lane)), () -> "the chunk does not tick");
            s.then(1, p -> {
                var one = new RitualLane(report, p.serverLevel(), base(lane), here.get(lane).getKey());
                var all = here.get(lane).getValue().get();
                all.forEach(one::add);

                if (here.get(lane).getKey().equals("mysticalagriculture"))
                    one.addPart(all.getFirst());

                lanes.add(one);
            });
        }

        // Reliquary's altar works by day, Astral Sorcery at night.
        for (var night : List.of(false, true))
            s.until(night ? "all rituals of the night were gone through" : "all rituals of the day were gone through", 120000, () -> {
                level().setDayTime(night ? 18000 : 6000);
                var now = lanes.stream().filter(lane -> lane.title.equals(NIGHT) == night).toList();
                now.forEach(RitualLane::tick);
                return now.stream().allMatch(RitualLane::done);
            }, () -> lanes.stream().filter(lane -> !lane.done()).map(lane -> lane.title).toList() + " are not done");

        s.start();
    }

    private static boolean at(BlockPos pos) {
        // The last is only so later, and until then no block there ticks.
        return level().isPositionEntityTicking(pos) && level().getChunkAt(pos).getFullStatus().isOrAfter(FullChunkStatus.ENTITY_TICKING)
                && level().areEntitiesLoaded(ChunkPos.asLong(pos));
    }

    private static ServerLevel level() {
        return net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer().overworld();
    }

    /** That it gets here at all is the point: nothing of a mod that is missing was loaded. */
    private void none() {
        s.then(1, p -> {
            var ours = net.minecraft.core.registries.BuiltInRegistries.BLOCK_ENTITY_TYPE.keySet().stream().filter(id -> !id.getNamespace().equals("minecraft") && !id.getNamespace().equals("ae2")
                    && !id.getNamespace().equals("foxstweaks")).toList();
            report.check("the server starts with AE2 and no ritual mod", ModList.get().isLoaded("ae2") && rigs().keySet().stream().noneMatch(ModList.get()::isLoaded), "" + ours);
            report.check("and the crafting machine capability is still AE2's alone", AECapabilities.CRAFTING_MACHINE.getCapability(p.serverLevel(), base(0), p.serverLevel().getBlockState(base(0)), null,
                    net.minecraft.core.Direction.UP) == null, "something answers for air");
        });
    }
}
