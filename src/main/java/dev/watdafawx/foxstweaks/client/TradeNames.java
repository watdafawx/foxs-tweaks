package dev.watdafawx.foxstweaks.client;

import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.ResourceLocation;

/** The words the trade editor (in {@code client.datawb}) shows for ids, on top of {@link DataWorkbenchNames}. */
public final class TradeNames {
    private TradeNames() {
    }

    /** A villager profession's own name, with the same translation key the game titles its trade screen with. */
    public static String profession(String id) {
        var rl = ResourceLocation.parse(id);
        String key = "entity.minecraft.villager." + (rl.getNamespace().equals("minecraft") ? "" : rl.getNamespace() + ".") + rl.getPath();
        return I18n.exists(key) ? I18n.get(key) : DataWorkbenchNames.words(rl.getPath());
    }

    public static String mod(String id) {
        return DataWorkbenchNames.mod(DataWorkbenchNames.namespace(id));
    }
}
