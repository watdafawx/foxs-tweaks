package dev.watdafawx.foxstweaks.datawb.feature;

import java.util.Map;

/** Feature id to server handler. Ids match the client panels in {@code client/datawb/WorkbenchPanels}. */
public final class WorkbenchFeatures {
    private static final Map<String, WorkbenchFeature> ALL = Map.of(
            "loot", new LootFeature(),
            "trades", new TradesFeature(),
            "tooltips", new TooltipFeature(),
            RecipeStudioFeature.ID, new RecipeStudioFeature());

    private WorkbenchFeatures() {
    }

    public static WorkbenchFeature get(String id) {
        return ALL.get(id);
    }
}
