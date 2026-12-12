package dev.watdafawx.foxstweaks.datawb.feature;

/** Server half of the Loot tab: body {@code op} is list, get, save, undo or preview. Only save and undo write. */
final class LootFeature implements WorkbenchFeature {
    @Override
    public void handle(FeatureContext ctx) throws Exception {
        switch (LootTables.text(ctx.body(), "op")) {
            case "list" -> LootTables.list(ctx);
            case "get" -> LootTables.get(ctx);
            case "save" -> {
                if (ctx.checkWrite())
                    LootTables.save(ctx);
            }
            case "undo" -> {
                if (ctx.checkWrite())
                    LootTables.undo(ctx);
            }
            case "preview" -> LootPreview.run(ctx);
            default -> {
            }
        }
    }
}
