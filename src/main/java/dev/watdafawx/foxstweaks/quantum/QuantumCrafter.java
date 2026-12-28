package dev.watdafawx.foxstweaks.quantum;

import java.util.List;

import appeng.api.inventories.InternalInventory;
import net.pedroksl.advanced_ae.common.entities.QuantumCrafterEntity.CraftingJob;

/** What {@link QuantumOrders} needs of AdvancedAE's Quantum Crafter; {@code mixin/QuantumCrafterMixin} puts it on the block entity. */
public interface QuantumCrafter {
    QuantumOrders foxstweaks$orders();

    InternalInventory foxstweaks$patterns();

    InternalInventory foxstweaks$output();

    /** One per pattern slot, null without a pattern. */
    List<CraftingJob> foxstweaks$jobs();

    /** The slot holds a pattern it can craft, whether switched on or not. */
    boolean foxstweaks$valid(int slot);

    boolean foxstweaks$enabled(int slot);

    /** Not stopped by redstone. */
    boolean foxstweaks$running();

    boolean foxstweaks$hasCard();

    boolean foxstweaks$hasRoom(CraftingJob job);

    int foxstweaks$most(CraftingJob job);
}
