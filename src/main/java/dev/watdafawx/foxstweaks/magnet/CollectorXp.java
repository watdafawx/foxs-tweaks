package dev.watdafawx.foxstweaks.magnet;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.jetbrains.annotations.NotNull;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.ServerConfig;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.BlockCapabilityCache;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The Magnetar's experience: orbs in its area go into a buffer of points, which leaves as whichever XP fluid was picked.
 * It is pushed into one neighbour or the ME network, and pipes may pull it from any side. Mods disagree about how much
 * fluid a point is ({@link #rate}), so points are what is stored and picking another fluid converts nothing.
 */
public final class CollectorXp {
    /** Everything offered as output. Packs may add to it. */
    public static final TagKey<Fluid> FLUIDS = TagKey.create(Registries.FLUID,
            ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "experience"));
    private static final int DEFAULT_RATE = 20;
    /** As much as an int counts, like Just Dire Things' Experience Holder. */
    private static final int CAPACITY = Integer.MAX_VALUE;

    /** {@code side} empty is the block it is mounted on, as in {@link Routing}. */
    public record Settings(boolean collects, boolean voids, Optional<ResourceLocation> fluid, Optional<Direction> side, boolean me) {
        public static final Settings NONE = new Settings(false, true, Optional.empty(), Optional.empty(), false);
        public static final Codec<Settings> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.BOOL.optionalFieldOf("collects", false).forGetter(Settings::collects),
                Codec.BOOL.optionalFieldOf("voids", true).forGetter(Settings::voids),
                ResourceLocation.CODEC.optionalFieldOf("fluid").forGetter(Settings::fluid),
                Direction.CODEC.optionalFieldOf("side").forGetter(Settings::side),
                Codec.BOOL.optionalFieldOf("me", false).forGetter(Settings::me)
        ).apply(i, Settings::new));

        public Settings collecting(boolean on) {
            return new Settings(on, voids, fluid, side, me);
        }

        public Settings voiding(boolean on) {
            return new Settings(collects, on, fluid, side, me);
        }

        public Settings as(Optional<ResourceLocation> next) {
            return new Settings(collects, voids, next, side, me);
        }

        public Settings to(Optional<Direction> next, boolean network) {
            return new Settings(collects, voids, fluid, next, network);
        }
    }

    private final ItemCollectorBlockEntity owner;
    private Settings settings = Settings.NONE;
    private int points;
    /** Fluid already given out of the next point, always less than {@link #rate}. */
    private int drawn;
    /** The last orb did not fit. */
    private boolean full;
    /** There is fluid to send, but nothing at the chosen side takes any. */
    private boolean stuck;
    private int wait;
    /** What players near it were last told. */
    private int toldPoints;
    private boolean toldFull, toldStuck;
    @SuppressWarnings("unchecked")
    private final BlockCapabilityCache<IFluidHandler, Direction>[] targets = new BlockCapabilityCache[6];

    CollectorXp(ItemCollectorBlockEntity owner) {
        this.owner = owner;
    }

    public Settings settings() {
        return settings;
    }

    public int points() {
        return points;
    }

    /** The picked fluid, as much as the buffer can give. */
    public FluidStack available() {
        return tank.getFluidInTank(0);
    }

    public boolean stuck() {
        return stuck;
    }

    public boolean full() {
        return full || points == CAPACITY;
    }

    /** What can be picked, without flowing variants, sorted by id. */
    public static List<Fluid> fluids() {
        return BuiltInRegistries.FLUID.getTag(FLUIDS).stream().flatMap(set -> set.stream()).map(Holder::value)
                .filter(f -> f != Fluids.EMPTY && f.isSource(f.defaultFluidState())).distinct()
                .sorted(Comparator.comparing(BuiltInRegistries.FLUID::getKey)).toList();
    }

    /** Millibuckets per point of experience. */
    public static int rate(Fluid fluid) {
        String id = BuiltInRegistries.FLUID.getKey(fluid) + "=";
        for (String line : ServerConfig.magnetarXpRates())
            if (line.startsWith(id))
                try {
                    return Math.clamp(Integer.parseInt(line.substring(id.length()).trim()), 1, 1000);
                } catch (NumberFormatException e) {
                    break;
                }

        return DEFAULT_RATE;
    }

    private Fluid fluid() {
        Fluid fluid = settings.fluid().map(BuiltInRegistries.FLUID::get).orElse(Fluids.EMPTY);
        return fluid.is(FLUIDS) ? fluid : Fluids.EMPTY;
    }

    void set(Settings next) {
        // A point that was partly given out as the old fluid cannot be finished in another.
        if (drawn > 0 && !next.fluid().equals(settings.fluid())) {
            drawn = 0;
            points--;
        }

        settings = next.fluid().map(BuiltInRegistries.FLUID::get).filter(f -> f.is(FLUIDS)).isPresent() ? next : next.as(Optional.empty());
        wait = 0;
        full = false;
    }

    /** Takes an orb or as much of it as fits; true if nothing of it is left. */
    boolean take(ExperienceOrb orb) {
        long worth = XpOrbs.points(orb);
        if (worth <= 0 || !orb.isAlive() || MagnetHold.foreign(orb))
            return false;

        int room = CAPACITY - points;
        boolean all = worth <= room || settings.voids() && ServerConfig.magnetAllowVoid();
        int taken = all ? (int) Math.min(worth, room) : XpOrbs.split(orb, room);

        full = worth > room;
        if (taken > 0)
            add(taken);
        if (all || taken > 0)
            owner.grabbed(orb.position());

        return all;
    }

    private void add(int change) {
        points += change;
        owner.setChanged();
    }

    void tick(ServerLevel level) {
        if (--wait <= 0 && settings.collects() && owner.running())
            sweep(level);

        if (level.getGameTime() % 10 != 0)
            return;

        if (owner.area().active())
            push(level);
        if (points != toldPoints || full != toldFull || stuck != toldStuck)
            tell(level);
    }

    void sweep(ServerLevel level) {
        full = false;
        for (ExperienceOrb orb : level.getEntitiesOfClass(ExperienceOrb.class, owner.area().bounds()))
            if (owner.area().inside(orb.position()) && take(orb))
                orb.discard();

        wait = full && !settings.voids() ? ItemCollectorBlockEntity.FULL_SWEEP : ItemCollectorBlockEntity.SWEEP;
    }

    private void push(ServerLevel level) {
        FluidStack out = available();
        stuck = false;
        if (out.isEmpty())
            return;

        if (settings.me()) {
            if (owner.ae != null)
                spend(owner.ae.resolve(owner).insert(out.getFluid(), out.getAmount()));
            return;
        }

        Direction side = settings.side().orElse(owner.mounted());
        int i = side.ordinal();
        if (targets[i] == null)
            targets[i] = BlockCapabilityCache.create(Capabilities.FluidHandler.BLOCK, level,
                    owner.getBlockPos().relative(side), side.getOpposite());

        IFluidHandler target = targets[i].getCapability();
        stuck = target == null;
        if (target != null)
            spend(target.fill(out.copy(), IFluidHandler.FluidAction.EXECUTE));
    }

    /** For client/dev/MagnetCheck. */
    public static long devWorth(ExperienceOrb orb) {
        return XpOrbs.points(orb);
    }

    /** Millibuckets the buffer can give as the picked fluid. */
    private int amount() {
        Fluid fluid = fluid();
        return fluid == Fluids.EMPTY ? 0 : (int) Math.min((long) points * rate(fluid) - drawn, Integer.MAX_VALUE);
    }

    private void spend(int amount) {
        if (amount <= 0)
            return;

        int rate = rate(fluid());
        long total = (long) drawn + amount;
        drawn = (int) (total % rate);
        full = false;
        add((int) -(total / rate));
    }

    /** Whole points, for the item of a broken block. */
    int stored() {
        return drawn > 0 ? points - 1 : points;
    }

    void stored(int now) {
        points = now;
        drawn = 0;
    }

    /** The number only goes to players near enough to have the window open, never as a block update. */
    private void tell(ServerLevel level) {
        toldPoints = points;
        toldFull = full;
        toldStuck = stuck;
        for (ServerPlayer player : level.players())
            if (owner.getBlockPos().closerToCenterThan(player.position(), 64))
                tell(player);
    }

    void tell(ServerPlayer player) {
        if (player.connection.hasChannel(MagnetNetwork.CollectorXpState.TYPE))
            PacketDistributor.sendToPlayer(player, new MagnetNetwork.CollectorXpState(owner.getBlockPos(), points, full, stuck));
    }

    /** On the client. */
    void told(int now, boolean refused, boolean nowhere) {
        points = now;
        full = refused;
        stuck = nowhere;
    }

    CompoundTag save() {
        var tag = new CompoundTag();
        Settings.CODEC.encodeStart(NbtOps.INSTANCE, settings).result().ifPresent(v -> tag.put("settings", v));
        tag.putInt("points", points);
        tag.putInt("drawn", drawn);
        return tag;
    }

    void load(CompoundTag tag) {
        settings = Settings.CODEC.parse(NbtOps.INSTANCE, tag.getCompound("settings")).result().orElse(Settings.NONE);
        points = Math.max(0, tag.getInt("points"));
        // Rates may have changed since; and nothing can be owed out of an empty buffer.
        drawn = points == 0 ? 0 : Math.clamp(tag.getInt("drawn"), 0, 999);
    }

    /** What pipes see: a tank of the picked fluid that can only be emptied. */
    final IFluidHandler tank = new IFluidHandler() {
        @Override
        public int getTanks() {
            return 1;
        }

        @Override
        public @NotNull FluidStack getFluidInTank(int slot) {
            int amount = amount();
            return amount <= 0 ? FluidStack.EMPTY : new FluidStack(fluid(), amount);
        }

        @Override
        public int getTankCapacity(int slot) {
            Fluid fluid = fluid();
            return (int) Math.min((long) CAPACITY * (fluid == Fluids.EMPTY ? DEFAULT_RATE : rate(fluid)),
                    Integer.MAX_VALUE);
        }

        @Override
        public boolean isFluidValid(int slot, @NotNull FluidStack stack) {
            return false;
        }

        @Override
        public int fill(@NotNull FluidStack stack, @NotNull FluidAction action) {
            return 0;
        }

        @Override
        public @NotNull FluidStack drain(@NotNull FluidStack wanted, @NotNull FluidAction action) {
            return FluidStack.isSameFluidSameComponents(wanted, getFluidInTank(0)) ? drain(wanted.getAmount(), action) : FluidStack.EMPTY;
        }

        @Override
        public @NotNull FluidStack drain(int most, @NotNull FluidAction action) {
            int amount = Math.min(most, amount());
            if (amount <= 0)
                return FluidStack.EMPTY;

            var out = new FluidStack(fluid(), amount);
            if (action.execute())
                spend(amount);
            return out;
        }
    };
}
