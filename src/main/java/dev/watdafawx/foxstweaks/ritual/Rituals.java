package dev.watdafawx.foxstweaks.ritual;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;

import appeng.api.AECapabilities;
import appeng.api.crafting.IPatternDetails;
import appeng.api.implementations.blockentities.ICraftingMachine;
import appeng.api.implementations.blockentities.PatternContainerGroup;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.KeyCounter;
import dev.watdafawx.foxstweaks.Config;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Ritual machines as AE2 crafting machines: a pattern provider that touches one hands it a whole processing pattern, in any order.
 * Only loaded with AE2, and it stands aside for the Magic/Ritual Automation mod, which does the same.
 */
public final class Rituals {
    /** How far from the machine a player sees what it lacks. */
    private static final double NEAR = 16;
    /** AE2 offers a refused pattern again every tick; a player hears of it when it goes on this long, and then again as often. */
    private static final int TELL = 40;

    /** Why a machine does not take its pattern, since when and until when. Not worth saving. */
    private record Refusal(Component why, long since, long last, long told) {
    }

    private static final Map<BlockEntityType<?>, Ritual> KNOWN = new HashMap<>();
    private static final Map<GlobalPos, Refusal> REFUSED = new HashMap<>();

    private Rituals() {
    }

    public static void init(IEventBus modBus) {
        if (ModList.get().isLoaded("ritual_automation"))
            return;

        modBus.addListener(Rituals::capabilities);
        modBus.addListener(RitualShow::register);
        NeoForge.EVENT_BUS.addListener((LevelTickEvent.Post event) -> {
            if (event.getLevel() instanceof ServerLevel level && level.getGameTime() % RitualJobs.EVERY == 0)
                RitualJobs.tick(level);
        });
        NeoForge.EVENT_BUS.addListener((EntityJoinLevelEvent event) -> {
            if (event.getEntity() instanceof ItemEntity item && !event.loadedFromDisk() && event.getLevel() instanceof ServerLevel level
                    && RitualJobs.caught(level, item))
                event.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> REFUSED.clear());
    }

    /** Each mod's machines are in a class of their own, which only this loads. No method references: making one loads the class, mod or no mod. */
    private static void capabilities(RegisterCapabilitiesEvent event) {
        with("mysticalagriculture", () -> MysticalRituals.register(event));
        with("ars_nouveau", () -> ArsRituals.register(event));
        with("actuallyadditions", () -> ActuallyRituals.register(event));
        with("powah", () -> PowahRituals.register(event));
        with("naturesaura", () -> NatureRituals.register(event));
        with("neovitae", () -> NeoVitaeRituals.register(event));
        with("occultism", () -> OccultismRituals.register(event));
        with("forbidden_arcanus", () -> ArcanusRituals.register(event));
        with("rootsclassic", () -> RootsRituals.register(event));
        with("evilcraft", () -> EvilCraftRituals.register(event));
        with("reliquary", () -> ReliquaryRituals.register(event));
        with("draconicevolution", () -> DraconicRituals.register(event));
        with("astralsorcery", () -> AstralRituals.register(event));
        with("theurgy", () -> TheurgyRituals.register(event));
    }

    private static void with(String mod, Runnable register) {
        if (ModList.get().isLoaded(mod))
            register.run();
    }

    static void register(RegisterCapabilitiesEvent event, BlockEntityType<?> type, Ritual ritual) {
        KNOWN.put(type, ritual);
        event.registerBlockEntity(AECapabilities.CRAFTING_MACHINE, type, (block, side) -> machine(block, ritual));
    }

    public static @Nullable Ritual of(@Nullable BlockEntity block) {
        return block == null ? null : KNOWN.get(block.getType());
    }

    static Collection<Ritual> all() {
        return KNOWN.values();
    }

    /** Over the hotbar of everyone near. */
    static void tell(ServerLevel level, BlockPos pos, Component what) {
        var line = Component.translatable("foxstweaks.ritual.at", level.getBlockState(pos).getBlock().getName(), what).withStyle(ChatFormatting.YELLOW);

        for (var player : level.players())
            if (player.distanceToSqr(pos.getCenter()) < NEAR * NEAR)
                player.displayClientMessage(line, true);
    }

    private static void refused(ServerLevel level, BlockPos pos, Component why) {
        var now = level.getGameTime();
        var before = REFUSED.get(GlobalPos.of(level.dimension(), pos));
        // Several crafting CPUs may offer in one tick, and one that has other patterns too not in each.
        var fresh = before == null || now - before.last() > 20;
        var since = fresh ? now : before.since();
        var told = fresh ? now : before.told();

        if (now - told >= TELL) {
            tell(level, pos, why);
            told = now;
        }

        REFUSED.put(GlobalPos.of(level.dimension(), pos.immutable()), new Refusal(why, since, now, told));
    }

    /** What stops the machine at that place, or null. */
    private static @Nullable Component stopped(ServerLevel level, BlockPos pos) {
        var job = RitualJobs.at(level, pos);

        if (job != null)
            return job.waiting;

        var refusal = REFUSED.get(GlobalPos.of(level.dimension(), pos));
        return refusal != null && refusal.last() - refusal.since() >= TELL && level.getGameTime() - refusal.last() <= 20 ? refusal.why() : null;
    }

    private static @Nullable ICraftingMachine machine(BlockEntity block, Ritual ritual) {
        if (!(block.getLevel() instanceof ServerLevel level) || !Config.RITUAL_AUTOCRAFTING.get())
            return null;

        return new ICraftingMachine() {
            /** The Pattern Access Terminal shows this, from anywhere. */
            @Override
            public PatternContainerGroup getCraftingMachineInfo() {
                var state = block.getBlockState();
                var why = stopped(level, block.getBlockPos());
                return new PatternContainerGroup(AEItemKey.of(state.getBlock().asItem()), state.getBlock().getName(), why == null ? List.of() : List.of(why));
            }

            @Override
            public boolean acceptsPlans() {
                return true;
            }

            /** {@code side} is the side of the machine the provider is on. */
            @Override
            public boolean pushPattern(IPatternDetails pattern, KeyCounter[] offered, Direction side) {
                var pos = block.getBlockPos();
                var first = pattern.getOutputs().getFirst();

                if (RitualJobs.at(level, pos) != null || !(first.what() instanceof AEItemKey item))
                    return false;

                List<ItemStack> inputs = new ArrayList<>();

                for (var counter : offered)
                    for (var entry : counter) {
                        if (!(entry.getKey() instanceof AEItemKey key) || entry.getLongValue() > 1024) {
                            refused(level, pos, Ritual.text("only_items"));
                            return false;
                        }

                        merge(inputs, key.toStack((int) entry.getLongValue()));
                    }

                var wanted = item.toStack((int) Math.min(first.amount(), 1024));
                var plan = ritual.plan(level, pos, inputs, wanted);

                if (plan.no() != null) {
                    refused(level, pos, plan.no());
                    return false;
                }

                REFUSED.remove(GlobalPos.of(level.dimension(), pos));
                RitualJobs.begin(level, pos, side, ritual, plan, wanted);
                return true;
            }
        };
    }

    private static void merge(List<ItemStack> into, ItemStack stack) {
        for (var there : into)
            if (ItemStack.isSameItemSameComponents(there, stack)) {
                there.grow(stack.getCount());
                return;
            }

        into.add(stack);
    }
}
