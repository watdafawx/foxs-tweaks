package dev.watdafawx.foxstweaks.datawb.feature;

/** Server half of a plug-in editor of the Data Workbench. Add new ones to {@link WorkbenchFeatures}. */
public interface WorkbenchFeature {
    void handle(FeatureContext ctx) throws Exception;
}
