package dev.watdafawx.foxstweaks.wires.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import appeng.api.config.Actionable;
import appeng.api.config.FuzzyMode;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.storage.StorageHelper;
import appeng.blockentity.misc.InterfaceBlockEntity;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.carry.Carrier;
import dev.watdafawx.foxstweaks.wires.me.MeCraft;
import dev.watdafawx.foxstweaks.wires.me.MeJob;
import net.minecraft.server.level.ServerLevel;

/** The storage behind an AE2 interface. Only loaded with AE2. */
final class MePort implements Endpoint.Network {
    /** How long a list of what is stored is good for. Each entry is asked for its real amount anyway. */
    private static final int KEEP = 10;

    private final IGrid grid;
    private final InterfaceBlockEntity machine;
    private final IActionSource source;
    private final Kind kind;
    private final MeKeys keys;
    private final List<AEKey> found = new ArrayList<>();
    private final List<Object> whats = new ArrayList<>();
    private Filter looked;
    private int since;

    private MePort(IGrid grid, InterfaceBlockEntity machine, Kind kind, MeKeys keys) {
        this.grid = grid;
        this.machine = machine;
        source = IActionSource.ofMachine(machine);
        this.kind = kind;
        this.keys = keys;
    }

    static @Nullable Endpoint.Network open(ServerLevel world, NodeRef node, Kind kind, @Nullable Endpoint.Network last) {
        if (!(world.getBlockEntity(node.pos()) instanceof InterfaceBlockEntity be) || !be.getMainNode().isActive())
            return null;

        var grid = be.getMainNode().getGrid();
        var machine = last instanceof MePort old ? old.machine : null;

        if (last != null && last.grid() == grid && machine == be)
            return last;

        var keys = MeKeys.of(kind);
        return keys == null ? null : new MePort(grid, be, kind, keys);
    }

    @Override
    public Object grid() {
        return grid;
    }

    @Override
    public void look(Filter filter, int now) {
        if (looked == filter && !found.isEmpty() && now - since < KEEP)
            return;

        looked = filter;
        since = now;
        found.clear();
        whats.clear();
        var carrier = Carrier.of(kind);
        // Everything there is would be the whole storage: only what a list names. Source is one thing, that needs no list.
        var named = kind.filterable() ? filter.named() : Set.<Object>of(kind);

        if (named == null)
            return;

        var stored = grid.getStorageService().getCachedInventory();

        for (var type : named) {
            var key = keys.key(carrier.of(type));

            if (key == null)
                continue;

            for (var entry : stored.findFuzzy(key, FuzzyMode.IGNORE_ALL)) {
                var what = entry.getLongValue() > 0 ? keys.what(entry.getKey()) : null;

                if (what != null) {
                    found.add(entry.getKey());
                    whats.add(what);
                }
            }
        }
    }

    @Override
    public long stored(Object type) {
        return grid.getStorageService().getInventory().extract(keys.key(Carrier.of(kind).of(type)), Long.MAX_VALUE, Actionable.SIMULATE, source);
    }

    @Override
    public MeCraft craft(Object type, long amount) {
        return job(type, amount, null);
    }

    @Override
    public MeCraft resume(Object type, UUID job) {
        return job(type, 1, job);
    }

    private MeCraft job(Object type, long amount, @Nullable UUID job) {
        var plain = keys.key(Carrier.of(kind).of(type));
        // A pattern may make it with components, which the filter lets through as well.
        var key = grid.getCraftingService().isCraftable(plain) ? plain
                : grid.getCraftingService().getFuzzyCraftable(plain, k -> k.getPrimaryKey() == plain.getPrimaryKey());
        return new MeJob(() -> machine.isRemoved() ? null : machine.getMainNode().getGrid(), machine.getLevel(), key == null ? plain : key, amount, source,
                CalculationStrategy.CRAFT_LESS, job);
    }

    @Override
    public int slots() {
        return found.size();
    }

    @Override
    public Object at(int slot) {
        return whats.get(slot);
    }

    @Override
    public long amount(int slot) {
        return grid.getStorageService().getInventory().extract(found.get(slot), Long.MAX_VALUE, Actionable.SIMULATE, source);
    }

    @Override
    public int take(int slot, Object what, int amount, boolean simulate) {
        return (int) StorageHelper.poweredExtraction(grid.getEnergyService(), grid.getStorageService().getInventory(), found.get(slot), amount, source,
                mode(simulate));
    }

    @Override
    public int put(Object what, int amount, boolean simulate) {
        var key = keys.key(what);
        return key == null ? 0
                : (int) StorageHelper.poweredInsert(grid.getEnergyService(), grid.getStorageService().getInventory(), key, amount, source, mode(simulate));
    }

    private static Actionable mode(boolean simulate) {
        return simulate ? Actionable.SIMULATE : Actionable.MODULATE;
    }
}
