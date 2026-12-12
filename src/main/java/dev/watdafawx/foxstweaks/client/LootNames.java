package dev.watdafawx.foxstweaks.client;

import net.minecraft.world.item.ItemStack;

/** The Data Workbench's id-to-words helpers ({@link DataWorkbenchNames}) for the Loot panel's package. */
public final class LootNames {
    private LootNames() {
    }

    public static String words(String s) {
        return DataWorkbenchNames.words(s);
    }

    public static String mod(String namespace) {
        return DataWorkbenchNames.mod(namespace);
    }

    public static String itemName(String id) {
        return DataWorkbenchNames.itemName(id);
    }

    public static ItemStack item(String id) {
        return DataWorkbenchNames.item(id);
    }

    public static String source(String packId) {
        return DataWorkbenchNames.source(packId);
    }
}
