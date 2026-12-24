package dev.watdafawx.foxstweaks.ae2variant;

import appeng.menu.AEBaseMenu;
import appeng.menu.SlotSemantics;
import appeng.menu.guisync.GuiSync;
import appeng.menu.slot.FakeSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.Level;

import java.util.stream.Collectors;

/**
 * AE2 menu for the ME Variant Crafter. Exposes 63 fake config slots (matching AE2's Storage Bus
 * layout), live synced mode/source/pattern counters, and client-to-server button actions.
 */
public class VariantCrafterMenu extends AEBaseMenu {
    private static final String ACTION_CYCLE_MODE = "cycleMode";
    private static final String ACTION_TOGGLE_SOURCE = "toggleSource";
    private static final String ACTION_CLEAR = "clearFilters";
    private static final String ACTION_TOGGLE_MOD_SLOT = "toggleModSlot";

    private final VariantCrafterBlockEntity host;

    @GuiSync(0)
    public int filterModeId = 0;
    @GuiSync(1)
    public int enabledSources = VariantSource.defaultMask();
    @GuiSync(2)
    public int activePatternCount = 0;
    @GuiSync(3)
    public int chippedCount = 0;
    @GuiSync(4)
    public int rechiseledCount = 0;
    @GuiSync(5)
    public int chiselCount = 0;
    @GuiSync(6)
    public int factoryCount = 0;
    @GuiSync(7)
    public int stonecutterCount = 0;
    @GuiSync(8)
    public int betterBlockzCount = 0;
    @GuiSync(9)
    public long modSlotMask = 0L;
    @GuiSync(10)
    public int status = VariantCrafterBlockEntity.STATUS_ONLINE;
    @GuiSync(11)
    public long waitingCount = 0L;
    @GuiSync(12)
    public long totalCrafted = 0L;
    /** "item id*count*crafting(0/1)" entries joined by ';', newest first. */
    @GuiSync(13)
    public String recentCrafts = "";

    public VariantCrafterMenu(int id, Inventory playerInventory, VariantCrafterBlockEntity host) {
        super(Ae2VariantIntegration.MENU_TYPE.get(), id, playerInventory, host);
        this.host = host;

        var configWrapper = host.getFilterInventory().createMenuWrapper();
        for (int i = 0; i < VariantCrafterBlockEntity.FILTER_SLOTS; i++) {
            addSlot(new FakeSlot(configWrapper, i), SlotSemantics.CONFIG);
        }
        createPlayerInventorySlots(playerInventory);

        registerClientAction(ACTION_CYCLE_MODE, this::cycleMode);
        registerClientAction(ACTION_TOGGLE_SOURCE, Integer.class, this::toggleSource);
        registerClientAction(ACTION_CLEAR, this::clearFilters);
        registerClientAction(ACTION_TOGGLE_MOD_SLOT, Integer.class, this::toggleModSlot);
    }

    @Override
    public void broadcastChanges() {
        if (isServerSide()) {
            filterModeId = host.getFilterMode().id;
            enabledSources = host.getEnabledSources();
            modSlotMask = host.getModSlotMask();
            activePatternCount = host.getActivePatternCount();
            status = host.getStatus();
            waitingCount = host.getWaitingCount();
            totalCrafted = host.getTotalCrafted();
            recentCrafts = host.getRecentCrafts().stream()
                    .map(stack -> stack.what().getId() + "*" + stack.amount() + "*" + (host.isCrafting(stack.what()) ? 1 : 0))
                    .collect(Collectors.joining(";"));
            Level lvl = host.getLevel();
            if (lvl != null) {
                chippedCount = VariantRegistry.getSourceCount(lvl, VariantSource.CHIPPED);
                rechiseledCount = VariantRegistry.getSourceCount(lvl, VariantSource.RECHISELED);
                chiselCount = VariantRegistry.getSourceCount(lvl, VariantSource.CHISEL);
                factoryCount = VariantRegistry.getSourceCount(lvl, VariantSource.FACTORY_BLOCKS);
                stonecutterCount = VariantRegistry.getSourceCount(lvl, VariantSource.STONECUTTER);
                betterBlockzCount = VariantRegistry.getSourceCount(lvl, VariantSource.BETTERBLOCKZ);
            }
        }
        super.broadcastChanges();
    }

    public VariantRegistry.FilterMode getFilterMode() {
        return VariantRegistry.FilterMode.byId(filterModeId);
    }

    public boolean isSourceEnabled(VariantSource source) {
        return source.isEnabled(enabledSources);
    }

    public int getSourceCount(VariantSource source) {
        return switch (source) {
            case CHIPPED -> chippedCount;
            case RECHISELED -> rechiseledCount;
            case CHISEL -> chiselCount;
            case FACTORY_BLOCKS -> factoryCount;
            case STONECUTTER -> stonecutterCount;
            case BETTERBLOCKZ -> betterBlockzCount;
            case CUSTOM_TAGS -> 0;
        };
    }

    public void cycleMode() {
        if (isClientSide()) {
            sendClientAction(ACTION_CYCLE_MODE);
            return;
        }
        host.setFilterMode(host.getFilterMode().next());
    }

    public void toggleSource(int sourceIndex) {
        if (isClientSide()) {
            sendClientAction(ACTION_TOGGLE_SOURCE, sourceIndex);
            return;
        }
        host.toggleSource(VariantSource.byIndex(sourceIndex));
    }

    public boolean isModSlot(int filterSlot) {
        return filterSlot >= 0 && filterSlot < 64 && (modSlotMask & (1L << filterSlot)) != 0;
    }

    public void toggleModSlot(int filterSlot) {
        if (isClientSide()) {
            sendClientAction(ACTION_TOGGLE_MOD_SLOT, filterSlot);
            return;
        }
        host.toggleModSlot(filterSlot);
    }

    public void clearFilters() {
        if (isClientSide()) {
            sendClientAction(ACTION_CLEAR);
            return;
        }
        host.clearFilters();
    }
}
