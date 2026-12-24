package dev.watdafawx.foxstweaks.ae2variant;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridNodeListener;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.ticking.IGridTickable;
import appeng.api.networking.ticking.TickRateModulation;
import appeng.api.networking.ticking.TickingRequest;
import appeng.api.ids.AEComponents;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.StorageHelper;
import appeng.blockentity.grid.AENetworkedBlockEntity;
import appeng.helpers.IConfigInvHost;
import appeng.helpers.externalstorage.GenericStackInv;
import appeng.util.ConfigInventory;
import appeng.util.SettingsFrom;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * AE2 BlockEntity that exposes block-variant conversions to the ME crafting network and
 * executes pushed crafting patterns internally without external pattern providers.
 */
public class VariantCrafterBlockEntity extends AENetworkedBlockEntity
        implements ICraftingProvider, IGridTickable, IConfigInvHost {

    /** Key inside the item's custom_data holding the mode and sources (the filter grid uses AE2's own component). */
    private static final String SETTINGS_KEY = "foxstweaks_variant_crafter";

    public static final int FILTER_SLOTS = 63;
    private static final int MAX_PENDING = 256;
    private static final double POWER_PER_CRAFT = 1.0;

    private final IActionSource actionSource = IActionSource.ofMachine(this);
    private final ConfigInventory filterInv = ConfigInventory.configTypes(FILTER_SLOTS)
            .supportedType(AEKeyType.items())
            .changeListener(this::onFilterChanged)
            .build();

    private VariantRegistry.FilterMode filterMode = VariantRegistry.FilterMode.FAMILY_FILTER;
    private int enabledSources = VariantSource.defaultMask();
    /** Bit i set = filter slot i is a "mod slot": it stands for every variant family of its item's mod. */
    private long modSlotMask = 0L;

    private final List<GenericStack> pendingOutputs = new ArrayList<>();
    private List<IPatternDetails> cachedPatterns = null;
    private int lastStockHash = 0;
    /** The last built list, so In-Stock mode can keep a running job's patterns after it has taken the stock. */
    private List<IPatternDetails> lastPatterns = List.of();

    public static final int STATUS_ONLINE = 0;
    public static final int STATUS_NO_POWER = 1;
    public static final int STATUS_NO_CHANNEL = 2;
    public static final int STATUS_STORAGE_FULL = 3;
    private static final int RECENT_CRAFTS = 24;
    /** An output counts as being crafted for this many ticks after its last push. */
    private static final int ACTIVE_TICKS = 20;

    /** Activity shown in the GUI, newest first. Since load only; not saved. */
    private final List<GenericStack> recentCrafts = new ArrayList<>();
    private final Map<AEKey, Long> craftedAt = new HashMap<>();
    private long totalCrafted = 0L;
    private boolean storageFull = false;

    public VariantCrafterBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Override
    protected IManagedGridNode createMainNode() {
        return super.createMainNode()
                .setFlags(GridFlags.REQUIRE_CHANNEL)
                .setIdlePowerUsage(1.0)
                .addService(ICraftingProvider.class, this)
                .addService(IGridTickable.class, this);
    }

    public ConfigInventory getFilterInventory() {
        return filterInv;
    }

    /**
     * Lets AE2 carry the filter grid through memory cards ({@code EXPORTED_CONFIG_INV}) and read it back
     * on placement; AE2's import is mode-independent, but its export only runs for memory cards.
     */
    @Override
    public GenericStackInv getConfig() {
        return filterInv;
    }

    /** Adds what AE2 does not know about: the filter mode and which sources are switched on. */
    @Override
    public void exportSettings(SettingsFrom mode, DataComponentMap.Builder builder, Player player) {
        super.exportSettings(mode, builder, player);
        if (mode == SettingsFrom.DISMANTLE_ITEM) {
            builder.set(AEComponents.EXPORTED_CONFIG_INV, filterInv.toList());
        }
        CompoundTag tag = new CompoundTag();
        tag.putInt("FilterMode", filterMode.id);
        tag.putInt("EnabledSources", enabledSources);
        tag.putLong("ModSlots", modSlotMask);
        CompoundTag root = new CompoundTag();
        root.put(SETTINGS_KEY, tag);
        builder.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
    }

    @Override
    public void importSettings(SettingsFrom mode, DataComponentMap input, Player player) {
        super.importSettings(mode, input, player);
        CustomData custom = input.get(DataComponents.CUSTOM_DATA);
        if (custom == null) return;
        CompoundTag root = custom.copyTag();
        if (!root.contains(SETTINGS_KEY, Tag.TAG_COMPOUND)) return;
        CompoundTag tag = root.getCompound(SETTINGS_KEY);
        if (tag.contains("FilterMode")) {
            filterMode = VariantRegistry.FilterMode.byId(tag.getInt("FilterMode"));
        }
        if (tag.contains("EnabledSources")) {
            enabledSources = tag.getInt("EnabledSources");
        }
        if (tag.contains("ModSlots")) {
            modSlotMask = tag.getLong("ModSlots");
        }
        invalidatePatterns();
        saveChanges();
        wakeTicking();
    }

    public VariantRegistry.FilterMode getFilterMode() {
        return filterMode;
    }

    public void setFilterMode(VariantRegistry.FilterMode mode) {
        if (this.filterMode == mode) return;
        this.filterMode = mode;
        lastPatterns = List.of();
        invalidatePatterns();
        saveChanges();
        wakeTicking();
    }

    public int getEnabledSources() {
        return enabledSources;
    }

    public long getModSlotMask() {
        return modSlotMask;
    }

    /** Turns a filled filter slot into a mod slot (or back). Empty slots are ignored. */
    public void toggleModSlot(int slot) {
        if (slot < 0 || slot >= FILTER_SLOTS || filterInv.getKey(slot) == null) return;
        this.modSlotMask ^= 1L << slot;
        invalidatePatterns();
        saveChanges();
    }

    public void toggleSource(VariantSource source) {
        this.enabledSources ^= source.bit();
        lastPatterns = List.of();
        invalidatePatterns();
        saveChanges();
    }

    public void clearFilters() {
        boolean changed = false;
        for (int i = 0; i < filterInv.size(); i++) {
            if (filterInv.getKey(i) != null) {
                filterInv.setStack(i, null);
                changed = true;
            }
        }
        if (changed) {
            onFilterChanged();
        }
    }

    public int getActivePatternCount() {
        return getAvailablePatterns().size();
    }

    private void onFilterChanged() {
        // A slot that was emptied can no longer be a mod slot.
        for (int i = 0; i < FILTER_SLOTS; i++) {
            if ((modSlotMask & (1L << i)) != 0 && filterInv.getKey(i) == null) {
                modSlotMask &= ~(1L << i);
            }
        }
        invalidatePatterns();
        saveChanges();
    }

    public void invalidatePatterns() {
        this.cachedPatterns = null;
        if (getMainNode().isReady()) {
            ICraftingProvider.requestUpdate(getMainNode());
        }
    }

    private void wakeTicking() {
        IGrid grid = getMainNode().getGrid();
        IGridNode node = getMainNode().getNode();
        if (grid != null && node != null) {
            grid.getTickManager().alertDevice(node);
        }
    }

    @Override
    public void onMainNodeStateChanged(IGridNodeListener.State reason) {
        super.onMainNodeStateChanged(reason);
        invalidatePatterns();
        wakeTicking();
    }

    @Override
    public List<IPatternDetails> getAvailablePatterns() {
        if (!getMainNode().isActive() || level == null) {
            return Collections.emptyList();
        }
        List<IPatternDetails> cached = this.cachedPatterns;
        if (cached != null) {
            return cached;
        }

        Set<Item> filterItems = new HashSet<>();
        Set<String> filterNamespaces = new HashSet<>();
        collectFilter(filterItems, filterNamespaces);
        // Stock is read in every mode: patterns list stocked substitutes as extra inputs, so AE2 can use a
        // variant that is in storage when the canonical base block is not.
        Set<Item> stockItems = collectStockItems();
        lastStockHash = stockItems.hashCode();

        List<VariantRegistry.VariantConversion> conversions =
                VariantRegistry.query(level, enabledSources, filterMode, filterItems, filterNamespaces, stockItems);

        Item defIcon = Ae2VariantIntegration.BLOCK_ITEM.get();
        List<IPatternDetails> patterns = new ArrayList<>(conversions.size());
        for (VariantRegistry.VariantConversion conv : conversions) {
            patterns.add(new VariantPatternDetails(defIcon, conv, stockItems));
        }
        if (filterMode == VariantRegistry.FilterMode.IN_STOCK && isAnyCpuBusy()) {
            var listed = new HashSet<>(patterns);
            for (var old : lastPatterns) {
                if (!listed.contains(old)) patterns.add(old);
            }
        }
        this.lastPatterns = patterns;
        this.cachedPatterns = patterns;
        return patterns;
    }

    private boolean isAnyCpuBusy() {
        IGrid grid = getMainNode().getGrid();
        return grid != null && grid.getCraftingService().getCpus().stream().anyMatch(cpu -> cpu.isBusy());
    }

    public int getStatus() {
        if (!getMainNode().isPowered()) return STATUS_NO_POWER;
        if (!getMainNode().isActive()) return STATUS_NO_CHANNEL;
        return storageFull ? STATUS_STORAGE_FULL : STATUS_ONLINE;
    }

    /** Crafted items still waiting to get into ME storage. */
    public long getWaitingCount() {
        long total = 0;
        for (var stack : pendingOutputs) total += stack.amount();
        return total;
    }

    public long getTotalCrafted() {
        return totalCrafted;
    }

    public List<GenericStack> getRecentCrafts() {
        return recentCrafts;
    }

    public boolean isCrafting(AEKey key) {
        Long at = craftedAt.get(key);
        return at != null && level != null && level.getGameTime() - at < ACTIVE_TICKS;
    }

    private void recordCraft(GenericStack out) {
        if (level != null) craftedAt.put(out.what(), level.getGameTime());
        totalCrafted += out.amount();
        long amount = out.amount();
        for (int i = 0; i < recentCrafts.size(); i++) {
            if (recentCrafts.get(i).what().equals(out.what())) {
                amount += recentCrafts.remove(i).amount();
                break;
            }
        }
        recentCrafts.add(0, new GenericStack(out.what(), amount));
        if (recentCrafts.size() > RECENT_CRAFTS) craftedAt.remove(recentCrafts.remove(RECENT_CRAFTS).what());
    }

    /** Splits the grid: plain slots give items (their families), mod slots give mod ids (all families). */
    private void collectFilter(Set<Item> items, Set<String> namespaces) {
        for (int i = 0; i < filterInv.size(); i++) {
            AEKey key = filterInv.getKey(i);
            if (key instanceof AEItemKey itemKey) {
                if ((modSlotMask & (1L << i)) != 0) {
                    namespaces.add(VariantRegistry.namespaceOf(itemKey.getItem()));
                } else {
                    items.add(itemKey.getItem());
                }
            }
        }
    }

    private Set<Item> collectStockItems() {
        IGrid grid = getMainNode().getGrid();
        if (grid == null) return Collections.emptySet();
        KeyCounter cached = grid.getStorageService().getCachedInventory();
        Set<Item> items = new HashSet<>();
        for (var entry : cached) {
            if (entry.getLongValue() > 0 && entry.getKey() instanceof AEItemKey itemKey) {
                items.add(itemKey.getItem());
            }
        }
        return level == null ? items : VariantRegistry.relevantStock(level, items);
    }

    @Override
    public boolean pushPattern(IPatternDetails patternDetails, KeyCounter[] inputHolder) {
        if (!getMainNode().isActive() || isBusy()) return false;
        if (!(patternDetails instanceof VariantPatternDetails)) return false;

        IGrid grid = getMainNode().getGrid();
        if (grid == null) return false;

        double extracted = grid.getEnergyService().extractAEPower(
                POWER_PER_CRAFT, Actionable.MODULATE, appeng.api.config.PowerMultiplier.CONFIG);
        if (extracted < POWER_PER_CRAFT * 0.5) {
            return false;
        }

        // Queue outputs to be pushed back into the ME network on the next tick (safe from re-entrancy).
        for (GenericStack out : patternDetails.getOutputs()) {
            if (out != null && out.amount() > 0) {
                pendingOutputs.add(out);
                recordCraft(out);
            }
        }
        wakeTicking();
        return true;
    }

    @Override
    public boolean isBusy() {
        return pendingOutputs.size() >= MAX_PENDING;
    }

    @Override
    public TickingRequest getTickingRequest(IGridNode node) {
        return new TickingRequest(1, 40, false);
    }

    @Override
    public TickRateModulation tickingRequest(IGridNode node, int ticksSinceLastCall) {
        IGrid grid = getMainNode().getGrid();
        if (grid == null || !getMainNode().isActive()) {
            return TickRateModulation.SLEEP;
        }

        if (!pendingOutputs.isEmpty()) {
            var storage = grid.getStorageService().getInventory();
            var energy = grid.getEnergyService();
            Iterator<GenericStack> it = pendingOutputs.iterator();
            while (it.hasNext()) {
                GenericStack stack = it.next();
                long inserted = StorageHelper.poweredInsert(
                        energy, storage, stack.what(), stack.amount(), actionSource, Actionable.MODULATE);
                if (inserted >= stack.amount()) {
                    it.remove();
                } else if (inserted > 0) {
                    // Replace with remaining amount if storage filled mid-craft.
                    int idx = pendingOutputs.indexOf(stack);
                    if (idx >= 0) {
                        pendingOutputs.set(idx, new GenericStack(stack.what(), stack.amount() - inserted));
                    }
                    break;
                } else {
                    break;
                }
            }
            storageFull = !pendingOutputs.isEmpty();
            if (storageFull) {
                return TickRateModulation.SLOWER;
            }
        }
        storageFull = false;

        int hash = collectStockItems().hashCode();
        if (hash != lastStockHash) {
            lastStockHash = hash;
            invalidatePatterns();
        }
        return TickRateModulation.SLOWER;
    }

    @Override
    public void saveAdditional(CompoundTag data, HolderLookup.Provider registries) {
        super.saveAdditional(data, registries);
        data.putInt("FilterMode", filterMode.id);
        data.putInt("EnabledSources", enabledSources);
        data.putLong("ModSlots", modSlotMask);
        filterInv.writeToChildTag(data, "FilterInv", registries);

        if (!pendingOutputs.isEmpty()) {
            ListTag pending = new ListTag();
            for (GenericStack stack : pendingOutputs) {
                CompoundTag tag = GenericStack.writeTag(registries, stack);
                if (tag != null) pending.add(tag);
            }
            data.put("PendingOutputs", pending);
        }
    }

    @Override
    public void loadTag(CompoundTag data, HolderLookup.Provider registries) {
        super.loadTag(data, registries);
        if (data.contains("FilterMode")) {
            filterMode = VariantRegistry.FilterMode.byId(data.getInt("FilterMode"));
        }
        if (data.contains("EnabledSources")) {
            enabledSources = data.getInt("EnabledSources");
        }
        filterInv.readFromChildTag(data, "FilterInv", registries);
        modSlotMask = data.contains("ModSlots") ? data.getLong("ModSlots") : 0L;

        pendingOutputs.clear();
        if (data.contains("PendingOutputs", Tag.TAG_LIST)) {
            ListTag pending = data.getList("PendingOutputs", Tag.TAG_COMPOUND);
            for (int i = 0; i < pending.size(); i++) {
                GenericStack stack = GenericStack.readTag(registries, pending.getCompound(i));
                if (stack != null && stack.amount() > 0) {
                    pendingOutputs.add(stack);
                }
            }
        }
        cachedPatterns = null;
    }
}
