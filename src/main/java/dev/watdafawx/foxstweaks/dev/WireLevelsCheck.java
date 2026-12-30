package dev.watdafawx.foxstweaks.dev;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.Split;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.Upgrade;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireEdit;
import dev.watdafawx.foxstweaks.wires.WireHand;
import dev.watdafawx.foxstweaks.wires.WireManage.Op;
import dev.watdafawx.foxstweaks.wires.WireNet;
import dev.watdafawx.foxstweaks.wires.WireNetwork;
import dev.watdafawx.foxstweaks.wires.WireStore;
import dev.watdafawx.foxstweaks.wires.WireWheel;
import dev.watdafawx.foxstweaks.wires.WireView;
import dev.watdafawx.foxstweaks.wires.carry.Carrier;
import dev.watdafawx.foxstweaks.wires.node.WireNodeEntity;
import dev.watdafawx.foxstweaks.wires.node.WireNodePlacement;
import dev.watdafawx.foxstweaks.wires.node.WireNodes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.Clearable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.network.connection.ConnectionType;

/**
 * The part of {@link WiresCheck} about chemicals, Source and levels: real tanks and jars, ME storage for both, what each level moves,
 * where every single upgrade item goes, packets a changed client could send, and what many fast wires cost.
 */
public final class WireLevelsCheck {
    private record Step(int ticks, Runnable action) {
    }

    /** What went into the endless blocks, per block and kind. */
    private static final Map<BlockPos, Map<Kind, Long>> got = new HashMap<>();
    /** They give and take without end: a chest is empty before a fast wire shows its speed. */
    private static final Block GIVES = Blocks.SPONGE, TAKES = Blocks.WET_SPONGE;

    private final List<Step> steps = new ArrayList<>();
    private final List<String> report;
    private final MinecraftServer server;
    private final ServerLevel level;
    private final WireStore store;
    private int next, wait, number = 5000;
    private ScriptedPlayer anna, ben, cara;
    private WireNet net;

    // ---- blocks without end

    private static void add(BlockPos pos, Kind kind, long amount) {
        got.computeIfAbsent(pos, p -> new EnumMap<>(Kind.class)).merge(kind, amount, Long::sum);
    }

    static void register(RegisterCapabilitiesEvent event) {
        for (var takes : new boolean[] { false, true }) {
            var block = takes ? TAKES : GIVES;
            event.registerBlock(Capabilities.ItemHandler.BLOCK, (l, p, s, be, side) -> new Slots(p, takes), block);
            event.registerBlock(Capabilities.FluidHandler.BLOCK, (l, p, s, be, side) -> new Tank(p, takes), block);
            event.registerBlock(Capabilities.EnergyStorage.BLOCK, (l, p, s, be, side) -> new Battery(p, takes), block);

            if (Kind.CHEMICAL.available())
                Mek.register(event, block, takes);

            if (Kind.SOURCE.available())
                Ars.register(event, block, takes);
        }
    }

    private record Slots(BlockPos pos, boolean takes) implements IItemHandler {
        @Override
        public int getSlots() {
            return 4;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return takes || slot != 2 ? ItemStack.EMPTY : new ItemStack(Items.OAK_LOG, 64);
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (!takes)
                return stack;

            if (!simulate)
                add(pos, Kind.ITEM, stack.getCount());

            return ItemStack.EMPTY;
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return getStackInSlot(slot).copyWithCount(Math.min(64, amount));
        }

        @Override
        public int getSlotLimit(int slot) {
            return Integer.MAX_VALUE;
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return takes;
        }
    }

    private record Tank(BlockPos pos, boolean takes) implements IFluidHandler {
        @Override
        public int getTanks() {
            return 1;
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            return takes ? FluidStack.EMPTY : new FluidStack(Fluids.WATER, Integer.MAX_VALUE);
        }

        @Override
        public int getTankCapacity(int tank) {
            return Integer.MAX_VALUE;
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack stack) {
            return takes;
        }

        @Override
        public int fill(FluidStack resource, FluidAction action) {
            if (takes && action.execute())
                add(pos, Kind.FLUID, resource.getAmount());

            return takes ? resource.getAmount() : 0;
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            return takes || !resource.is(Fluids.WATER) ? FluidStack.EMPTY : resource.copy();
        }

        @Override
        public FluidStack drain(int amount, FluidAction action) {
            return takes ? FluidStack.EMPTY : new FluidStack(Fluids.WATER, amount);
        }
    }

    private record Battery(BlockPos pos, boolean takes) implements IEnergyStorage {
        @Override
        public int receiveEnergy(int amount, boolean simulate) {
            if (takes && !simulate)
                add(pos, Kind.ENERGY, amount);

            return takes ? amount : 0;
        }

        @Override
        public int extractEnergy(int amount, boolean simulate) {
            return takes ? 0 : amount;
        }

        @Override
        public int getEnergyStored() {
            return takes ? 0 : Integer.MAX_VALUE;
        }

        @Override
        public int getMaxEnergyStored() {
            return Integer.MAX_VALUE;
        }

        @Override
        public boolean canExtract() {
            return !takes;
        }

        @Override
        public boolean canReceive() {
            return takes;
        }
    }

    WireLevelsCheck(ServerLevel level, List<String> report) {
        this.level = level;
        this.server = level.getServer();
        this.report = report;
        store = WireStore.get(server);
        script();
    }

    /** One tick. False when all is done. */
    boolean tick() {
        if (wait-- > 0)
            return true;

        if (next == steps.size())
            return false;

        var step = steps.get(next++);
        wait = step.ticks;

        try {
            step.action.run();
        } catch (Throwable t) {
            t.printStackTrace();
            report.add("FAIL levels step " + next + ": " + t);
        }

        return true;
    }

    /** Runs that, then waits so many ticks before the next. */
    private void step(int ticks, Runnable action) {
        steps.add(new Step(ticks, action));
    }

    private void check(String name, boolean ok, Object detail) {
        report.add((ok ? "PASS " : "FAIL ") + name + (ok ? "" : " (" + detail + ")"));
    }

    // ---- the world

    private static BlockPos pos(int i) {
        return new BlockPos(1 + i % 7 * 2, 228, 1 + i / 7 * 2);
    }

    private void block(BlockPos pos, Block block) {
        // Spilled items would lie around for five minutes and slow the server down more than any wire.
        Clearable.tryClear(level.getBlockEntity(pos));
        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos, block.defaultBlockState());

        // As when a player places it: Mekanism keeps the open sides of a new tank on its item.
        if (level.getBlockEntity(pos) != null)
            level.getBlockEntity(pos).applyComponentsFromItemStack(new ItemStack(block));
    }

    private int node(BlockPos pos, boolean me) {
        var id = UUID.randomUUID();
        net.graph.addNode(new NodeRef(id, level.dimension().location(), pos, Direction.UP, BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()), me));
        return net.graph.boxOf(id).id();
    }

    private int place(int i, Block block) {
        block(pos(i), block);
        return node(pos(i), false);
    }

    private void fresh() {
        if (net != null)
            store.delete(net);

        net = store.create(anna.id(), "Anna", "Levels");
        got.clear();
    }

    private Wire wire(int from, int to, Kind kind, Tier tier) {
        var made = net.graph.addWire(from, to, kind);
        net.graph.upgrade(made.id(), tier == Tier.BASIC ? Optional.empty() : Optional.of(new Upgrade(tier, Map.of())));
        return net.graph.wires().get(made.id());
    }

    private void filter(Wire w, List<String> filter, boolean deny, long keep) {
        net.graph.updateWire(new Wire(w.id(), w.from(), w.to(), w.kind(), filter, deny, keep, 0, w.split(), true, w.fromSide(), w.toSide()));
    }

    private Status status(Wire wire) {
        return store.status(net.id).get(wire.id());
    }

    private void script() {
        step(2, () -> {
            WiresCheck.rates(false);
            List.copyOf(store.nets()).forEach(store::delete);
            anna = new ScriptedPlayer(server, "Anna");
            ben = new ScriptedPlayer(server, "Ben");
            cara = new ScriptedPlayer(server, "Cara");

            for (var who : List.of(anna, ben, cara)) {
                who.player.getInventory().clearContent();
                who.player.setGameMode(GameType.SURVIVAL);
                who.player.setNoGravity(true);
                who.player.setPos(8, 232, 8);
            }
        });
        items();
        step(1, () -> List.of(anna, ben, cara).forEach(ScriptedPlayer::leave));
        step(1, () -> {
            check("the defaults are those of Logistics Networks", Tier.GOLD.ticks(Kind.ITEM) == 5 && Tier.GOLD.amount(Kind.ITEM) == 64 && Tier.IRON.amount(Kind.FLUID) == 10000
                    && Tier.NETHERITE.amount(Kind.FLUID) == 2100000000 && Tier.DIAMOND.amount(Kind.CHEMICAL) == 20000 && ServerConfig.WIRES_NETWORK_UPGRADE_COST.getDefault() == 1, "");
        });
        rates();

        if (Kind.CHEMICAL.available())
            chemicals();
        else
            step(0, () -> report.add("note: no Mekanism, chemicals not checked"));

        if (Kind.SOURCE.available())
            source();
        else
            step(0, () -> report.add("note: no Ars Nouveau, Source not checked"));

        step(1, this::slots);
        load();
        step(1, () -> {
            List.copyOf(store.nets()).forEach(store::delete);
            store.owedTo(anna.id());
        });
    }

    /** The store of an inventory remembers which slots are done with. It has to put everything where NeoForge's own way would. */
    private void slots() {
        var random = new java.util.Random(1);
        var carrier = Carrier.of(Kind.ITEM);
        var named = new ItemStack(Items.DIRT);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("other"));
        var kinds = List.of(new ItemStack(Items.DIRT), named, new ItemStack(Items.STONE), new ItemStack(Items.ENDER_PEARL), new ItemStack(Items.IRON_SWORD),
                new ItemStack(Items.OAK_LOG));
        String wrong = null;

        for (var round = 0; round < 3000 && wrong == null; round++) {
            var size = random.nextInt(12);
            var limits = random.ints(size, 1, 100).toArray();
            var takes = random.ints(size, 0, 1 << kinds.size()).map(bits -> random.nextInt(3) == 0 ? bits : -1).toArray();
            var ours = new Picky(size, limits, takes, kinds);
            var theirs = new Picky(size, limits, takes, kinds);

            for (var i = 0; i < size; i++)
                if (random.nextBoolean()) {
                    var kind = kinds.get(random.nextInt(kinds.size()));
                    var stack = kind.copyWithCount(1 + random.nextInt(kind.getMaxStackSize()));
                    ours.setStackInSlot(i, stack.copy());
                    theirs.setStackInSlot(i, stack.copy());
                }

            var slots = carrier.store(ours);

            for (var i = 0; i < 40 && wrong == null; i++) {
                // Between two operations others take things out.
                if (i % 10 == 0) {
                    slots.begin();

                    if (size > 0) {
                        var slot = random.nextInt(size);
                        ours.setStackInSlot(slot, ItemStack.EMPTY);
                        theirs.setStackInSlot(slot, ItemStack.EMPTY);
                    }
                }

                var kind = kinds.get(random.nextInt(kinds.size()));
                var amount = 1 + random.nextInt(kind.getMaxStackSize());
                var simulate = random.nextBoolean();
                var put = slots.put(kind, amount, simulate);
                var expected = amount - ItemHandlerHelper.insertItemStacked(theirs, kind.copyWithCount(amount), simulate).getCount();
                var same = put == expected;

                for (var s = 0; s < size; s++)
                    same &= ItemStack.matches(ours.getStackInSlot(s), theirs.getStackInSlot(s));

                if (!same)
                    wrong = "round " + round + ", put " + i + ": " + put + " instead of " + expected + " of " + amount + " " + kind;
            }
        }

        check("items go into the same slots as with NeoForge's own way", wrong == null, wrong);
    }

    /** Each slot with a limit of its own and items it does not take. */
    private static final class Picky extends ItemStackHandler {
        private final int[] limits, takes;
        private final List<ItemStack> kinds;

        Picky(int size, int[] limits, int[] takes, List<ItemStack> kinds) {
            super(size);
            this.limits = limits;
            this.takes = takes;
            this.kinds = kinds;
        }

        @Override
        public int getSlotLimit(int slot) {
            return limits[slot];
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            for (var i = 0; i < kinds.size(); i++)
                if (ItemStack.isSameItemSameComponents(kinds.get(i), stack))
                    return (takes[slot] >> i & 1) != 0;

            return false;
        }
    }

    // ---- what each level moves

    private void rates() {
        var boxes = new int[Tier.values().length + 2][];
        step(45, () -> {
            fresh();

            for (var tier : Tier.values()) {
                var i = tier.ordinal();
                boxes[i] = new int[] { place(i, GIVES), place(7 + i, TAKES) };

                for (var kind : Kind.moving())
                    wire(boxes[i][0], boxes[i][1], kind, tier);
            }
        });
        // The longest interval is 20 ticks, so 40 hold the same number of operations wherever they begin.
        step(39, got::clear);
        step(0, () -> {
            for (var tier : Tier.values())
                for (var kind : Kind.moving()) {
                    var expected = 40L / tier.ticks(kind) * tier.amount(kind);
                    var moved = got.getOrDefault(pos(7 + tier.ordinal()), Map.of()).getOrDefault(kind, 0L);
                    check(tier.lower() + " " + kind.name().toLowerCase() + ": " + expected + " in 40 ticks", moved == expected, moved);
                }
        });
        step(45, () -> {
            fresh();
            NET.upgrade(net, new Upgrade(Tier.GOLD, Map.of()));
            boxes[5] = new int[] { place(0, GIVES), place(7, TAKES), place(1, GIVES), place(8, TAKES) };
            wire(boxes[5][0], boxes[5][1], Kind.ITEM, Tier.IRON);
            wire(boxes[5][2], boxes[5][3], Kind.ITEM, Tier.DIAMOND);
        });
        step(39, got::clear);
        step(0, () -> {
            check("a network's level lifts slower wires", got.get(pos(7)).get(Kind.ITEM) == 8 * 64, got);
            check("and leaves faster ones", got.get(pos(8)).get(Kind.ITEM) == 40 * 256, got);
        });
        // Across a link: the wire's own network counts, not the one the box is from.
        step(45, () -> {
            var here = net;
            net = store.create(anna.id(), "Anna", "Other");
            NET.upgrade(net, new Upgrade(Tier.DIAMOND, Map.of()));
            var there = place(2, TAKES);
            var other = net;
            net = here;
            net.graph.wires().keySet().stream().toList().forEach(net.graph::removeWire);
            net.links.put(other.id, new WireNet.Link(anna.id(), "Anna", "Other"));
            net.graph.addLinked(other.id, other.graph.boxes().get(there));
            var linked = net.graph.boxes().values().stream().filter(b -> b.remote().isPresent()).findFirst().orElseThrow();
            wire(boxes[5][0], linked.id(), Kind.ITEM, Tier.BASIC);
        });
        step(39, got::clear);
        step(0, () -> {
            check("across a link the level of the wire's own network applies", got.get(pos(2)).get(Kind.ITEM) == 8 * 64, got);
            List.copyOf(store.nets()).forEach(store::delete);
            net = null;
        });
    }

    /** The level of a network is only set by {@code WireManage}; here it is not about who pays. */
    private static final class NET {
        static void upgrade(WireNet net, Upgrade upgrade) {
            try {
                var set = WireNet.class.getDeclaredMethod("upgrade", Optional.class);
                set.setAccessible(true);
                set.invoke(net, Optional.of(upgrade));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    // ---- Mekanism

    private void chemicals() {
        var w = new Wire[4];
        var b = new int[4];
        // Five operations of ten ticks, and the tick they start in is not known.
        step(60, () -> {
            fresh();

            for (var i = 0; i < 4; i++)
                b[i] = place(i, Mek.tank());

            Mek.fill(level, pos(0), "hydrogen", 5000);
            w[0] = wire(b[0], b[1], Kind.CHEMICAL, Tier.IRON);
        });
        step(0, () -> check("tank to tank, all of it", Mek.amount(level, pos(0)) == 0 && Mek.amount(level, pos(1)) == 5000 && Mek.is(level, pos(1), "hydrogen"),
                Mek.amount(level, pos(0)) + " + " + Mek.amount(level, pos(1)) + " " + status(w[0])));
        step(45, () -> {
            Mek.fill(level, pos(0), "hydrogen", 5000);
            filter(w[0], List.of("mekanism:oxygen"), false, 0);
        });
        step(0, () -> check("a filter for another chemical holds it", Mek.amount(level, pos(0)) == 5000 && status(w[0]) == Status.NOTHING_TO_MOVE, Mek.amount(level, pos(0))));
        step(45, () -> filter(w[0], List.of("mekanism:hydrogen"), true, 0));
        step(0, () -> check("deny holds it too", Mek.amount(level, pos(0)) == 5000, Mek.amount(level, pos(0))));
        step(45, () -> filter(w[0], List.of("mekanism:hydrogen"), false, 3000));
        step(0, () -> check("keep leaves that many mB", Mek.amount(level, pos(0)) == 3000 && Mek.amount(level, pos(1)) == 7000, Mek.amount(level, pos(0)) + " + " + Mek.amount(level, pos(1))));
        step(45, () -> {
            Mek.fill(level, pos(2), "oxygen", 1000);
            net.graph.removeWire(w[0].id());
            w[1] = wire(b[0], b[2], Kind.CHEMICAL, Tier.GOLD);
        });
        step(0, () -> check("a tank with another chemical refuses it, nothing is lost", Mek.amount(level, pos(0)) == 3000 && Mek.amount(level, pos(2)) == 1000 && Mek.is(level, pos(2), "oxygen")
                && status(w[1]) == Status.FULL, Mek.amount(level, pos(0)) + " " + status(w[1])));
        step(45, () -> {
            net.graph.removeWire(w[1].id());
            Mek.empty(level, pos(1));
            Mek.empty(level, pos(2));
            var both = net.graph.group(List.of(b[1], b[2]), "Tanks");
            var shared = wire(b[0], both.id(), Kind.CHEMICAL, Tier.IRON);
            net.graph.updateWire(new Wire(shared.id(), shared.from(), shared.to(), shared.kind(), List.of(), false, 0, 0, Split.EVEN, true, Optional.empty(), Optional.empty()));
        });
        step(0, () -> check("shared evenly between two", Mek.amount(level, pos(1)) == 1500 && Mek.amount(level, pos(2)) == 1500, Mek.amount(level, pos(1)) + " + " + Mek.amount(level, pos(2))));
        step(1, () -> {
            check("a tank is for chemicals only", WireNodePlacement.kinds(level, pos(3)).contains(Kind.CHEMICAL), WireNodePlacement.kinds(level, pos(3)));
            pulls(20, Mek.tank(), Kind.CHEMICAL);
        });

        if (ModList.get().isLoaded("appmek"))
            me("chemicals", Kind.CHEMICAL, Mek.tank(), List.of("mekanism:hydrogen"), i -> Mek.amount(level, pos(i)), (i, n) -> Mek.fill(level, pos(i), "hydrogen", n), () -> Mek.cell(), () -> Mek.stored(level, ME));
        else
            step(0, () -> report.add("note: no Applied Mekanistics, ME chemicals not checked"));
    }

    /** Only loads with the mod. */
    private static final class Mek {
        static Block tank() {
            return mekanism.common.registries.MekanismBlocks.ELITE_CHEMICAL_TANK.value();
        }

        private static mekanism.api.chemical.ChemicalStack stack(String name, long amount) {
            var chemical = mekanism.api.MekanismAPI.CHEMICAL_REGISTRY.get(ResourceLocation.fromNamespaceAndPath("mekanism", name));
            return new mekanism.api.chemical.ChemicalStack(mekanism.api.MekanismAPI.CHEMICAL_REGISTRY.wrapAsHolder(chemical), amount);
        }

        private static mekanism.api.chemical.IChemicalTank inside(ServerLevel level, BlockPos pos) {
            return ((mekanism.common.tile.TileEntityChemicalTank) level.getBlockEntity(pos)).getChemicalTanks(null).getFirst();
        }

        static void fill(ServerLevel level, BlockPos pos, String name, long amount) {
            inside(level, pos).setStack(stack(name, amount));
        }

        static void empty(ServerLevel level, BlockPos pos) {
            inside(level, pos).setEmpty();
        }

        static long amount(ServerLevel level, BlockPos pos) {
            return inside(level, pos).getStored();
        }

        static boolean is(ServerLevel level, BlockPos pos, String name) {
            return mekanism.api.chemical.ChemicalStack.isSameChemical(inside(level, pos).getStack(), stack(name, 1));
        }

        /** A tank item with some of it inside. */
        static ItemStack held(String name) {
            var item = new ItemStack(tank());
            item.getCapability(mekanism.common.capabilities.Capabilities.CHEMICAL.item()).insertChemical(stack(name, 1000), mekanism.api.Action.EXECUTE);
            return item;
        }

        static ItemStack cell() {
            return new ItemStack(me.ramidzkh.mekae2.AMItems.CHEMICAL_CELL_64K.get());
        }

        static long stored(ServerLevel level, BlockPos pos) {
            return Me.stored(level, pos, me.ramidzkh.mekae2.ae2.MekanismKey.of(stack("hydrogen", 1)));
        }

        static void register(RegisterCapabilitiesEvent event, Block block, boolean takes) {
            event.registerBlock(mekanism.common.capabilities.Capabilities.CHEMICAL.block(), (l, p, s, be, side) -> new Endless(p, takes), block);
        }

        private record Endless(BlockPos pos, boolean takes) implements mekanism.api.chemical.IChemicalHandler {
            @Override
            public int getChemicalTanks() {
                return 1;
            }

            @Override
            public mekanism.api.chemical.ChemicalStack getChemicalInTank(int tank) {
                return takes ? mekanism.api.chemical.ChemicalStack.EMPTY : stack("hydrogen", Long.MAX_VALUE);
            }

            @Override
            public void setChemicalInTank(int tank, mekanism.api.chemical.ChemicalStack stack) {
            }

            @Override
            public long getChemicalTankCapacity(int tank) {
                return Long.MAX_VALUE;
            }

            @Override
            public boolean isValid(int tank, mekanism.api.chemical.ChemicalStack stack) {
                return takes;
            }

            @Override
            public mekanism.api.chemical.ChemicalStack insertChemical(int tank, mekanism.api.chemical.ChemicalStack stack, mekanism.api.Action action) {
                if (takes && action.execute())
                    add(pos, Kind.CHEMICAL, stack.getAmount());

                return takes ? mekanism.api.chemical.ChemicalStack.EMPTY : stack;
            }

            @Override
            public mekanism.api.chemical.ChemicalStack extractChemical(int tank, long amount, mekanism.api.Action action) {
                return takes ? mekanism.api.chemical.ChemicalStack.EMPTY : stack("hydrogen", amount);
            }
        }
    }

    // ---- Ars Nouveau

    private void source() {
        var w = new Wire[1];
        var b = new int[2];
        step(65, () -> {
            fresh();
            b[0] = place(0, Ars.jar());
            b[1] = place(1, Ars.jar());
            Ars.fill(level, pos(0), 6000);
            w[0] = wire(b[0], b[1], Kind.SOURCE, Tier.IRON);
        });
        step(0, () -> check("jar to jar, all of it", Ars.amount(level, pos(0)) == 0 && Ars.amount(level, pos(1)) == 6000,
                Ars.amount(level, pos(0)) + " + " + Ars.amount(level, pos(1)) + " " + status(w[0])));
        step(45, () -> {
            Ars.fill(level, pos(0), 6000);
            Ars.fill(level, pos(1), 0);
            // An allow list in a forged or edited save means nothing to Source.
            filter(w[0], List.of(), false, 2500);
        });
        step(0, () -> check("keep leaves that much Source", Ars.amount(level, pos(0)) == 2500 && Ars.amount(level, pos(1)) == 3500, Ars.amount(level, pos(0)) + " + " + Ars.amount(level, pos(1))));
        step(45, () -> {
            Ars.fill(level, pos(0), 9000);
            Ars.fill(level, pos(1), 8000);
            filter(w[0], List.of(), false, 0);
        });
        step(1, () -> {
            check("a full jar stops it, nothing is lost", Ars.amount(level, pos(0)) == 7000 && Ars.amount(level, pos(1)) == 10000 && status(w[0]) == Status.FULL,
                    Ars.amount(level, pos(0)) + " + " + Ars.amount(level, pos(1)) + " " + status(w[0]));
            pulls(20, Ars.jar(), Kind.SOURCE);
        });

        if (ModList.get().isLoaded("arseng"))
            me("Source", Kind.SOURCE, Ars.jar(), List.of(), i -> Ars.amount(level, pos(i)), (i, n) -> Ars.fill(level, pos(i), n), Ars::cell, () -> Ars.stored(level, ME));
        else
            step(0, () -> report.add("note: no Ars Energistique, ME Source not checked"));
    }

    /** Only loads with the mod. */
    private static final class Ars {
        static Block jar() {
            return com.hollingsworth.arsnouveau.setup.registry.BlockRegistry.SOURCE_JAR.get();
        }

        private static com.hollingsworth.arsnouveau.api.source.ISourceCap inside(ServerLevel level, BlockPos pos) {
            return level.getCapability(com.hollingsworth.arsnouveau.setup.registry.CapabilityRegistry.SOURCE_CAPABILITY, pos, null);
        }

        static void fill(ServerLevel level, BlockPos pos, int amount) {
            inside(level, pos).setSource(amount);
        }

        static long amount(ServerLevel level, BlockPos pos) {
            return inside(level, pos).getSource();
        }

        static ItemStack cell() {
            return gripe._90.arseng.definition.ArsEngItems.SOURCE_CELL_64K.stack();
        }

        static long stored(ServerLevel level, BlockPos pos) {
            return Me.stored(level, pos, gripe._90.arseng.me.key.SourceKey.KEY);
        }

        static void register(RegisterCapabilitiesEvent event, Block block, boolean takes) {
            event.registerBlock(com.hollingsworth.arsnouveau.setup.registry.CapabilityRegistry.SOURCE_CAPABILITY, (l, p, s, be, side) -> new Endless(p, takes), block);
        }

        private record Endless(BlockPos pos, boolean takes) implements com.hollingsworth.arsnouveau.api.source.ISourceCap {
            @Override
            public boolean canAcceptSource(int amount) {
                return takes;
            }

            @Override
            public boolean canProvideSource(int amount) {
                return !takes;
            }

            @Override
            public boolean canExtract() {
                return !takes;
            }

            @Override
            public boolean canReceive() {
                return takes;
            }

            @Override
            public int getMaxExtract() {
                return Integer.MAX_VALUE;
            }

            @Override
            public int getMaxReceive() {
                return Integer.MAX_VALUE;
            }

            @Override
            public int getSource() {
                return takes ? 0 : Integer.MAX_VALUE;
            }

            @Override
            public int getSourceCapacity() {
                return Integer.MAX_VALUE;
            }

            @Override
            public void setSource(int amount) {
            }

            @Override
            public void setMaxSource(int amount) {
            }

            @Override
            public int receiveSource(int amount, boolean simulate) {
                if (takes && !simulate)
                    add(pos, Kind.SOURCE, amount);

                return takes ? amount : 0;
            }

            @Override
            public int extractSource(int amount, boolean simulate) {
                return takes ? 0 : amount;
            }
        }
    }

    // ---- ME storage

    private static final BlockPos ME = new BlockPos(2, 225, 13);

    private interface Amount {
        long of(int i);
    }

    private interface Fill {
        void with(int i, int amount);
    }

    private void me(String what, Kind kind, Block block, List<String> named, Amount amount, Fill fill, java.util.function.Supplier<ItemStack> cell, java.util.function.LongSupplier stored) {
        var w = new Wire[1];
        var b = new int[3];
        step(40, () -> Me.setup(level, ME, cell.get()));
        step(45, () -> {
            fresh();
            b[0] = place(0, block);
            b[1] = place(1, block);
            b[2] = node(ME, true);
            fill.with(0, 4000);
            w[0] = wire(b[0], b[2], kind, Tier.IRON);
        });
        step(45, () -> {
            check(what + " into ME storage", amount.of(0) == 0 && stored.getAsLong() == 4000, amount.of(0) + " + " + stored.getAsLong() + " " + status(w[0]));
            net.graph.removeWire(w[0].id());
            w[0] = wire(b[2], b[1], kind, Tier.IRON);
            filter(w[0], named, false, 1000);
        });
        step(1, () -> check(what + " out of it, keeping some", amount.of(1) == 3000 && stored.getAsLong() == 1000, amount.of(1) + " + " + stored.getAsLong() + " " + status(w[0])));

        if (named.isEmpty())
            return;

        step(45, () -> filter(w[0], List.of(), false, 0));
        step(1, () -> check(what + ": nothing leaves without a filter", amount.of(1) == 3000 && stored.getAsLong() == 1000 && status(w[0]) == Status.NOTHING_TO_MOVE, stored.getAsLong()));
    }

    /** Only loads with the mod. */
    private static final class Me {
        static void setup(ServerLevel level, BlockPos pos, ItemStack cell) {
            for (var i = 0; i < 3; i++)
                level.setBlockAndUpdate(pos.east(i), Blocks.AIR.defaultBlockState());

            level.setBlockAndUpdate(pos, appeng.core.definitions.AEBlocks.INTERFACE.block().defaultBlockState());
            level.setBlockAndUpdate(pos.east(), appeng.core.definitions.AEBlocks.DRIVE.block().defaultBlockState());
            level.setBlockAndUpdate(pos.east(2), appeng.core.definitions.AEBlocks.CREATIVE_ENERGY_CELL.block().defaultBlockState());
            ((appeng.blockentity.storage.DriveBlockEntity) level.getBlockEntity(pos.east())).getInternalInventory().addItems(cell);
        }

        static long stored(ServerLevel level, BlockPos pos, appeng.api.stacks.AEKey key) {
            return ((appeng.blockentity.misc.InterfaceBlockEntity) level.getBlockEntity(pos)).getMainNode().getGrid().getStorageService().getInventory()
                    .extract(key, Long.MAX_VALUE, appeng.api.config.Actionable.SIMULATE, appeng.api.networking.security.IActionSource.empty());
        }
    }

    // ---- the Wire Tool

    private String said(ScriptedPlayer who) {
        var all = who.take(net.minecraft.network.protocol.game.ClientboundSystemChatPacket.class);
        var text = new StringBuilder();

        if (!all.isEmpty())
            keys(all.getLast().content(), text);

        return text.toString();
    }

    private static void keys(Component text, StringBuilder into) {
        if (text.getContents() instanceof TranslatableContents t) {
            into.append(t.getKey()).append(' ');

            for (var arg : t.getArgs())
                if (arg instanceof Component c)
                    keys(c, into);
        }

        text.getSiblings().forEach(s -> keys(s, into));
    }

    private String pull(ScriptedPlayer who, BlockPos from, BlockPos to) {
        who.player.setPos(Vec3.atCenterOf(from).add(0, 1, 0));
        who.forget();
        WireHand.handle(who.player, new WireWheel.Pull(List.of(new WireWheel.Spot(from, Direction.UP)), new WireWheel.Spot(to, Direction.UP), false, Optional.empty()));
        return said(who);
    }

    private String faster(ScriptedPlayer who, Wire wire, Tier tier) {
        who.forget();
        WireHand.handle(who.player, new WireWheel.Act(new WireWheel.Target.Link(net.id, wire.id()), WireWheel.Action.FASTER, tier.name()));
        return said(who);
    }

    /** Links two of that block with one pull, which must find the kind itself. */
    private void pulls(int i, Block block, Kind kind) {
        anna = new ScriptedPlayer(server, "Anna");
        anna.player.setGameMode(GameType.SURVIVAL);
        anna.player.setNoGravity(true);
        fresh();
        store.use(anna.player, net);
        block(pos(i), block);
        block(pos(i + 1), block);
        level.getEntitiesOfClass(WireNodeEntity.class, new AABB(pos(i)).inflate(3)).forEach(n -> n.discard());
        anna.player.getInventory().clearContent();
        anna.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(WireNodes.WIRE_TOOL_ITEM.get()));
        anna.player.getInventory().setItem(20, new ItemStack(WireNodes.WIRE_NODE_ITEM.get(), 4));
        var said = pull(anna, pos(i), pos(i + 1));
        var made = net.graph.wires().values().stream().findFirst().orElse(null);
        check("the tool links " + kind + " by itself", made != null && made.kind() == kind, said + made);
        anna.player.getInventory().clearContent();
        anna.leave();
        level.getEntitiesOfClass(WireNodeEntity.class, new AABB(pos(i)).inflate(3)).forEach(n -> n.discard());
    }

    // ---- for the picture checks

    /** A tank as a player would place it, with some hydrogen. Only with Mekanism. */
    public static void tank(ServerLevel level, BlockPos pos, long amount) {
        var block = Mek.tank();
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        level.getBlockEntity(pos).applyComponentsFromItemStack(new ItemStack(block));

        if (amount > 0)
            Mek.fill(level, pos, "hydrogen", amount);
    }

    public static long tankHolds(ServerLevel level, BlockPos pos) {
        return Mek.amount(level, pos);
    }

    /** Only with Ars Nouveau. */
    public static void jar(ServerLevel level, BlockPos pos, int amount) {
        level.setBlockAndUpdate(pos, Ars.jar().defaultBlockState());
        Ars.fill(level, pos, amount);
    }

    public static long jarHolds(ServerLevel level, BlockPos pos) {
        return Ars.amount(level, pos);
    }

    // ---- where the items go

    private static Item item(Tier tier) {
        return tier.icon().getItem();
    }

    private static int has(ScriptedPlayer who, Tier tier) {
        return who.player.getInventory().countItem(item(tier));
    }

    private void give(ScriptedPlayer who, Tier tier, int count) {
        who.player.getInventory().add(new ItemStack(item(tier), count));
    }

    private int lying(Tier tier) {
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(-20, 215, -20, 40, 260, 40)).stream().filter(e -> e.getItem().is(item(tier))).mapToInt(e -> e.getItem().getCount()).sum();
    }

    /** All there are of a level: carried, lying around, in wires and networks, and owed. */
    private int total(Tier tier) {
        var id = BuiltInRegistries.ITEM.getKey(item(tier)).toString();
        var all = List.of(anna, ben, cara).stream().mapToInt(p -> has(p, tier)).sum() + lying(tier);

        for (var n : store.nets()) {
            all += n.upgrade().map(u -> u.paid().getOrDefault(id, 0)).orElse(0);
            all += n.graph.wires().values().stream().mapToInt(w -> w.upgrade().map(u -> u.paid().getOrDefault(id, 0)).orElse(0)).sum();
        }

        for (var who : List.of(anna, ben, cara))
            all += store.owedTo(who.id()).stream().mapToInt(u -> u.paid().getOrDefault(id, 0)).sum();

        return all;
    }

    private void edit(ScriptedPlayer who, WireNet on, WireEdit edit) {
        WireNetwork.handle(who.player, ScriptedPlayer.sent(WireNetwork.Edit.CODEC, new WireNetwork.Edit(on.id, ++number, edit)));
    }

    private void manage(ScriptedPlayer who, WireNet on, Op op, String text, UUID other) {
        WireNetwork.handle(who.player, ScriptedPlayer.sent(WireNetwork.Manage.CODEC, new WireNetwork.Manage(on.id, ++number, op, text, Optional.ofNullable(other), false)));
    }

    private static List<String> notices(ScriptedPlayer who) {
        return who.take(WireNetwork.Notice.class).stream().map(n -> n.text().getContents() instanceof TranslatableContents t ? t.getKey().replace("foxstweaks.wires.", "") : "").toList();
    }

    private String saved() {
        return store.save(new CompoundTag(), server.registryAccess()).toString();
    }

    /** Nothing about any network changed, and nobody's upgrades did. */
    private boolean harmless(Runnable action) {
        var before = saved() + anna.player.getInventory().items + ben.player.getInventory().items + cara.player.getInventory().items;
        action.run();
        return before.equals(saved() + anna.player.getInventory().items + ben.player.getInventory().items + cara.player.getInventory().items);
    }

    private Tier tier(int wire) {
        return net.graph.wires().get(wire).tier();
    }

    private void items() {
        var b = new int[5];
        var w = new int[3];
        step(1, () -> {
            level.getEntitiesOfClass(ItemEntity.class, new AABB(-20, 215, -20, 40, 260, 40)).forEach(e -> e.discard());
            fresh();
            net.members.put(ben.id(), "Ben");

            for (var i = 0; i < 5; i++)
                b[i] = place(i, Blocks.BARREL);

            w[0] = net.graph.addWire(b[0], b[1], Kind.ITEM).id();
            w[1] = net.graph.addWire(b[0], b[2], Kind.ITEM).id();

            for (var tier : Tier.UPGRADES)
                give(anna, tier, 10);

            give(ben, Tier.IRON, 2);
            give(cara, Tier.NETHERITE, 10);
            // Whoever sends anything gets a network of their own to look at.
            List.of(anna, ben, cara).forEach(p -> WireNetwork.handle(p.player, new WireNetwork.Request(WireNetwork.Look.OPEN, Optional.empty(), ++number)));
            List.of(anna, ben, cara).forEach(ScriptedPlayer::forget);

            // ---- on, better, worse, off
            edit(anna, net, WireEdit.upgrade(w[0], Tier.IRON));
            check("an upgrade is paid with one item", tier(w[0]) == Tier.IRON && has(anna, Tier.IRON) == 9, has(anna, Tier.IRON));
            edit(anna, net, WireEdit.upgrade(w[0], Tier.IRON));
            check("the same again costs nothing", has(anna, Tier.IRON) == 9, has(anna, Tier.IRON));
            edit(anna, net, WireEdit.upgrade(w[0], Tier.GOLD));
            check("a better one gives the old back", tier(w[0]) == Tier.GOLD && has(anna, Tier.IRON) == 10 && has(anna, Tier.GOLD) == 9, "");
            edit(anna, net, WireEdit.upgrade(w[0], Tier.BASIC));
            check("taken off it comes back", tier(w[0]) == Tier.BASIC && has(anna, Tier.GOLD) == 10, has(anna, Tier.GOLD));

            // ---- packets of a changed client
            var old = net.graph.wires().get(w[0]);
            var rich = Optional.of(new Upgrade(Tier.NETHERITE, Map.of("minecraft:netherite_block", 64)));
            check("a wire that says it is upgraded is not", harmless(() -> edit(ben, net, WireEdit.update(new Wire(old.id(), old.from(), old.to(), old.kind(), old.filter(), old.deny(),
                    old.keep(), old.priority(), old.split(), old.enabled(), old.fromSide(), old.toSide(), rich, old.craft(), old.boost())))), net.graph.wires().get(w[0]));
            check("no item, no upgrade", harmless(() -> edit(ben, net, WireEdit.upgrade(w[0], Tier.DIAMOND))) && notices(ben).contains("needs_upgrade"), net.graph.wires().get(w[0]));
            check("a stranger cannot, nor take one off", harmless(() -> {
                edit(cara, net, WireEdit.upgrade(w[0], Tier.NETHERITE));
                edit(cara, net, WireEdit.upgrade(w[0], Tier.BASIC));
                manage(cara, net, Op.UPGRADE, "NETHERITE", null);
            }) && notices(cara).contains("no_access"), "changed");
            check("wrong ids and levels do nothing", harmless(() -> {
                edit(anna, net, WireEdit.upgrade(99999, Tier.GOLD));
                edit(anna, net, WireEdit.upgrade(-1, Tier.BASIC));

                for (var name : List.of("", "gold", "OBSIDIAN", "NETHERITE\0"))
                    edit(anna, net, new WireEdit(WireEdit.Op.UPGRADE, w[0], 0, List.of(), name, Optional.empty(), Optional.empty(), 1));

                manage(anna, net, Op.UPGRADE, "OBSIDIAN", null);
            }), "changed");
            WireNetwork.handle(anna.player, new WireNetwork.Edit(UUID.randomUUID(), 1, WireEdit.upgrade(w[0], Tier.GOLD)));
            check("nor does an unknown network", tier(w[0]) == Tier.BASIC && has(anna, Tier.GOLD) == 10, has(anna, Tier.GOLD));

            // ---- the network
            manage(anna, net, Op.ADD_MEMBER, "", null);
            notices(ben);
            check("a member cannot upgrade the network", harmless(() -> manage(ben, net, Op.UPGRADE, "IRON", null)) && notices(ben).contains("owner_only"), net.tier());
            manage(anna, net, Op.UPGRADE, "DIAMOND", null);
            check("a network costs one upgrade", net.tier() == Tier.DIAMOND && has(anna, Tier.DIAMOND) == 9, has(anna, Tier.DIAMOND));
            check("nor can a member take it off", harmless(() -> manage(ben, net, Op.UPGRADE, "BASIC", null)), net.tier());
            ServerConfig.WIRES_NETWORK_UPGRADE_COST.set(8);
            manage(anna, net, Op.UPGRADE, "GOLD", null);
            check("a server can ask for more, and exactly what was paid comes back", net.tier() == Tier.GOLD && has(anna, Tier.GOLD) == 2 && has(anna, Tier.DIAMOND) == 10, "");
            notices(anna);
            anna.player.getInventory().clearOrCountMatchingItems(s -> s.is(item(Tier.IRON)), 5, anna.player.inventoryMenu.getCraftSlots());
            check("too few: refused, none are taken", harmless(() -> manage(anna, net, Op.UPGRADE, "IRON", null)) && notices(anna).contains("needs_upgrades"), has(anna, Tier.IRON));
            give(anna, Tier.IRON, 5);
            ServerConfig.WIRES_NETWORK_UPGRADE_COST.set(1);
            manage(anna, net, Op.UPGRADE, "BASIC", null);
            check("after the price changed still all of them", net.tier() == Tier.BASIC && has(anna, Tier.GOLD) == 10, has(anna, Tier.GOLD));

            // ---- wires that go
            edit(ben, net, WireEdit.upgrade(w[0], Tier.IRON));
            edit(anna, net, WireEdit.upgrade(w[1], Tier.GOLD));
            edit(anna, net, WireEdit.group(List.of(b[1], b[2]), "Both"));
            check("grouping keeps the better one and returns the other", net.graph.wires().size() == 1 && net.graph.wires().values().iterator().next().tier() == Tier.GOLD
                    && total(Tier.IRON) == 12 && has(anna, Tier.IRON) == 11, net.graph.wires().values() + " " + total(Tier.IRON));
            edit(anna, net, WireEdit.ungroup(net.graph.wires().values().iterator().next().to()));
            var golden = net.graph.wires().values().stream().filter(x -> x.tier() == Tier.GOLD).toList();
            check("ungrouping doubles the wire, not the upgrade", net.graph.wires().size() == 2 && golden.size() == 1 && total(Tier.GOLD) == 10, net.graph.wires().values());
            edit(ben, net, WireEdit.disconnect(golden.getFirst().id()));
            check("a deleted wire gives it to whoever deleted it", has(ben, Tier.GOLD) == 1 && total(Tier.GOLD) == 10, total(Tier.GOLD));
            edit(ben, net, WireEdit.disconnect(golden.getFirst().id()));
            check("once", has(ben, Tier.GOLD) == 1, has(ben, Tier.GOLD));
            w[2] = net.graph.wires().keySet().iterator().next();
            edit(anna, net, WireEdit.upgrade(w[2], Tier.DIAMOND));
            edit(anna, net, WireEdit.group(List.of(b[0], net.graph.wires().get(w[2]).to()), "Inside"));
            check("a wire inside a group goes, its upgrade comes back", net.graph.wires().isEmpty() && has(anna, Tier.DIAMOND) == 10, has(anna, Tier.DIAMOND));

            // ---- a full inventory
            w[0] = net.graph.addWire(b[3], b[4], Kind.ITEM).id();
            edit(anna, net, WireEdit.upgrade(w[0], Tier.NETHERITE));

            for (var i = 0; i < 36; i++)
                if (ben.player.getInventory().getItem(i).isEmpty())
                    ben.player.getInventory().setItem(i, new ItemStack(Items.DIRT, 64));

            edit(ben, net, WireEdit.disconnect(w[0]));
            check("with a full inventory it lies on the ground", lying(Tier.NETHERITE) == 1 && total(Tier.NETHERITE) == 20, total(Tier.NETHERITE));

            // ---- creative
            w[0] = net.graph.addWire(b[3], b[4], Kind.ITEM).id();
            anna.player.setGameMode(GameType.CREATIVE);
            edit(anna, net, WireEdit.upgrade(w[0], Tier.GOLD));
            check("creative pays nothing", tier(w[0]) == Tier.GOLD && total(Tier.GOLD) == 10, total(Tier.GOLD));
            anna.player.setGameMode(GameType.SURVIVAL);
            edit(anna, net, WireEdit.upgrade(w[0], Tier.BASIC));
            check("and nothing comes back for it", total(Tier.GOLD) == 10, total(Tier.GOLD));
            edit(anna, net, WireEdit.upgrade(w[0], Tier.GOLD));
            anna.player.setGameMode(GameType.CREATIVE);
            edit(anna, net, WireEdit.upgrade(w[0], Tier.IRON));
            anna.player.setGameMode(GameType.SURVIVAL);
            check("what was paid in survival comes back in creative too", total(Tier.GOLD) == 10 && tier(w[0]) == Tier.IRON, total(Tier.GOLD));
            edit(anna, net, WireEdit.upgrade(w[0], Tier.BASIC));
        });

        if (ModList.get().isLoaded("logisticsnetworks"))
            step(1, () -> {
                var theirs = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("logisticsnetworks", "netherite_upgrade"));
                ben.player.getInventory().clearContent();
                ben.player.getInventory().setItem(0, new ItemStack(theirs, 3));
                edit(ben, net, WireEdit.upgrade(w[0], Tier.NETHERITE));
                check("upgrades of Logistics Networks count", tier(w[0]) == Tier.NETHERITE && ben.player.getInventory().countItem(theirs) == 2, ben.player.getInventory().items);
                edit(ben, net, WireEdit.disconnect(w[0]));
                check("and come back as they were", ben.player.getInventory().countItem(theirs) == 3 && has(ben, Tier.NETHERITE) == 0, ben.player.getInventory().items);
                w[0] = net.graph.addWire(b[3], b[4], Kind.ITEM).id();
            });
        else
            step(0, () -> report.add("note: no Logistics Networks, its upgrades not checked"));

        // ---- with the tool
        step(1, () -> {
            for (var i = 21; i < 23; i++)
                block(pos(i), Blocks.BARREL);

            store.use(anna.player, net);
            anna.player.getInventory().clearContent();
            give(anna, Tier.IRON, 10);
            give(anna, Tier.GOLD, 10);
            anna.player.getInventory().selected = 8;
            anna.player.getInventory().setItem(8, new ItemStack(WireNodes.WIRE_TOOL_ITEM.get()));
            anna.player.getInventory().setItem(20, new ItemStack(WireNodes.WIRE_NODE_ITEM.get(), 4));
            pull(anna, pos(21), pos(22));
            var made = net.graph.wires().values().stream().reduce((x, y) -> y).orElseThrow();
            var said = faster(anna, made, Tier.GOLD);
            check("Faster in the menu upgrades a link", tier(made.id()) == Tier.GOLD && has(anna, Tier.GOLD) == 9 && said.contains("hand.tier.now"), said + has(anna, Tier.GOLD));
            faster(anna, made, Tier.GOLD);
            check("the same again is not wasted", has(anna, Tier.GOLD) == 9 && tier(made.id()) == Tier.GOLD, has(anna, Tier.GOLD));
            give(anna, Tier.DIAMOND, 1);
            said = faster(anna, made, Tier.DIAMOND);
            check("a better one replaces it, the old comes back", tier(made.id()) == Tier.DIAMOND && has(anna, Tier.GOLD) == 10 && has(anna, Tier.DIAMOND) == 0, said + has(anna, Tier.GOLD));
            anna.player.gameMode.handleBlockBreakAction(pos(22), Action.START_DESTROY_BLOCK, Direction.UP, 320, 0);
            check("taking the node off returns the upgrade of its wire", !net.graph.wires().containsKey(made.id()) && anna.player.getInventory().countItem(item(Tier.DIAMOND)) == 1,
                    anna.player.getInventory().countItem(item(Tier.DIAMOND)));
            level.getEntitiesOfClass(WireNodeEntity.class, new AABB(pos(21)).inflate(4)).forEach(n -> n.discard());
        });

        // ---- the network goes, its owner is away
        step(1, () -> {
            for (var tier : Tier.UPGRADES)
                for (var who : List.of(anna, ben, cara))
                    who.player.getInventory().clearContent();

            level.getEntitiesOfClass(ItemEntity.class, new AABB(-20, 215, -20, 40, 260, 40)).forEach(e -> e.discard());
            give(anna, Tier.DIAMOND, 2);
            edit(anna, net, WireEdit.upgrade(w[0], Tier.DIAMOND));
            manage(anna, net, Op.UPGRADE, "DIAMOND", null);
            check("both are on", has(anna, Tier.DIAMOND) == 0 && net.tier() == Tier.DIAMOND && tier(w[0]) == Tier.DIAMOND, total(Tier.DIAMOND));
            anna.leave();
        });
        step(25, () -> {
            store.delete(net);
            net = null;
            check("a deleted network owes its owner all upgrades", store.owedTo(anna.id()).size() == 2, store.owedTo(anna.id()));

            try {
                var load = WireStore.class.getDeclaredMethod("load", CompoundTag.class, HolderLookup.Provider.class);
                load.setAccessible(true);
                var again = (WireStore) load.invoke(null, store.save(new CompoundTag(), server.registryAccess()), server.registryAccess());
                check("also after a restart", again.owedTo(anna.id()).equals(store.owedTo(anna.id())), again.owedTo(anna.id()));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
        step(25, () -> {
            check("and waits for them", store.owedTo(anna.id()).size() == 2, store.owedTo(anna.id()));
            anna = new ScriptedPlayer(server, "Anna");
            anna.player.getInventory().clearContent();
        });
        step(1, () -> check("who gets them when back", has(anna, Tier.DIAMOND) == 2 && store.owedTo(anna.id()).isEmpty(), has(anna, Tier.DIAMOND)));
    }

    // ---- what it costs

    private final long[] cost = new long[3];
    private final List<Long> took = new ArrayList<>();
    private long began;

    /** The wires work at the end of a tick, and next to nothing else does. */
    private void timer() {
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, (ServerTickEvent.Post event) -> began = System.nanoTime());
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, (ServerTickEvent.Post event) -> took.add(System.nanoTime() - began));
    }

    /** The median: whatever else this computer does shows in single ticks. */
    private void measure(int slot) {
        took.sort(null);
        cost[slot] = took.get(took.size() / 2);
        took.clear();
    }

    private void load() {
        var boxes = new ArrayList<Integer>();
        step(100, () -> {
            timer();
            List.copyOf(store.nets()).forEach(store::delete);
            net = null;

            for (var i = 0; i < 196; i++) {
                var pos = new BlockPos(1 + i % 14, 221, 1 + i / 14);
                block(pos, Blocks.BARREL);
                var barrel = (Container) level.getBlockEntity(pos);

                // Half full, each stack another one: the most a search can meet.
                for (var s = 0; s < 27; s++)
                    barrel.setItem(s, new ItemStack(s % 3 == 0 ? Items.OAK_LOG : s % 3 == 1 ? Items.STONE : Items.DIRT, 64));
            }
        });
        step(100, () -> {
            measure(0);
            fresh();

            for (var i = 0; i < 196; i++)
                boxes.add(node(new BlockPos(1 + i % 14, 221, 1 + i / 14), false));

            for (var i = 0; i < 196; i++)
                for (var k = 1; k <= 2; k++)
                    wire(boxes.get(i), boxes.get((i + k) % 196), Kind.ITEM, Tier.NETHERITE);
        });
        step(100, () -> {
            measure(1);

            // Every other one empty: from now on whole barrels move on in every tick.
            for (var i = 0; i < 196; i += 2)
                ((Container) level.getBlockEntity(new BlockPos(1 + i % 14, 221, 1 + i / 14))).clearContent();
        });
        step(1, () -> {
            measure(2);
            var items = 0;

            for (var i = 0; i < 196; i++) {
                var barrel = (Container) level.getBlockEntity(new BlockPos(1 + i % 14, 221, 1 + i / 14));
                items += barrel.countItem(Items.OAK_LOG) + barrel.countItem(Items.STONE) + barrel.countItem(Items.DIRT);
            }

            report.add(String.format("note: ms per tick for the wires: none %.3f, 392 blocked netherite ones %.3f, 392 busy ones %.3f (%d moving at the end)", cost[0] / 1e6, cost[1] / 1e6, cost[2] / 1e6,
                    store.status(net.id).values().stream().filter(s -> s == Status.MOVING).count()));
            check("392 blocked netherite wires cost next to nothing", cost[1] - cost[0] < 2_000_000, cost[1] - cost[0]);
            check("392 busy ones fit into a tick", cost[2] - cost[0] < 30_000_000, cost[2] - cost[0]);
            check("and lose or double nothing", items == 98 * 27 * 64, items + " of " + 98 * 27 * 64);

            // ---- a player who looks at a thousand
            fresh();
            anna = new ScriptedPlayer(server, "Anna");
            anna.player.setNoGravity(true);
            anna.player.setPos(8, 232, 8);
            store.use(anna.player, net);
            boxes.clear();

            for (var i = 0; i < 196; i++)
                boxes.add(node(new BlockPos(1 + i % 14, 221, 1 + i / 14), false));

            for (var i = 0; i < 1000; i++)
                wire(boxes.get(i % 196), boxes.get((i + 1 + i / 196) % 196), Kind.ITEM, Tier.BASIC);

            anna.player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            took.clear();
        });

        for (var i = 0; i < 6; i++) {
            var tool = i % 2 == 1;
            step(20, () -> anna.player.setItemInHand(InteractionHand.MAIN_HAND, tool ? new ItemStack(WireNodes.WIRE_TOOL_ITEM.get()) : ItemStack.EMPTY));
            step(100, () -> {
                took.clear();
                anna.stay();
                anna.forget();
            });
            step(1, () -> {
                // Not the median here: the work is not the same in every tick.
                took.sort(null);
                seen[tool ? 1 : 0] += took.stream().limit(took.size() * 9L / 10).mapToLong(t -> t).sum() / (took.size() * 9L / 10) / 3;
                anna.stay();
                var states = anna.take(WireView.States.class);

                for (var packet : states)
                    seen[2] += bytes(packet);

                seen[3] += states.size();

                if (!tool)
                    check("without the tool nothing of a thousand wires is sent", states.isEmpty(), states.size());
            });
        }

        step(1, () -> {
            anna.leave();
            report.add(String.format("note: 1000 wires, ms per tick: nobody looks %.3f, one player with the Wire Tool %.3f; in 15 seconds %d packets of %d bytes on average", seen[0] / 1e6, seen[1] / 1e6, seen[3],
                    seen[2] / Math.max(1, seen[3])));
            check("looking at a thousand wires costs the server next to nothing", seen[1] - seen[0] < 500_000, seen[1] - seen[0]);

            for (var i = 0; i < 196; i++)
                level.setBlockAndUpdate(new BlockPos(1 + i % 14, 221, 1 + i / 14), Blocks.AIR.defaultBlockState());
        });
    }

    private final long[] seen = new long[4];

    private int bytes(WireView.States packet) {
        var buffer = new RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), level.registryAccess(), ConnectionType.NEOFORGE);
        WireView.States.CODEC.encode(buffer, packet);
        return buffer.readableBytes();
    }
}
