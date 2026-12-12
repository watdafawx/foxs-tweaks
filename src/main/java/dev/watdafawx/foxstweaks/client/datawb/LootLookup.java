package dev.watdafawx.foxstweaks.client.datawb;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import dev.watdafawx.foxstweaks.client.LootNames;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.block.Block;

/** Names, icons and id suggestions for the Loot panel; all from the client's synced registries. */
final class LootLookup {
    private record Named(String name, ItemStack icon) {
    }

    /** A dropdown line: the id to put in the box and what to show. */
    record Hint(String id, String label, ItemStack icon) {
    }

    private static Map<String, Named> byTable;
    private static List<Hint> items;

    private LootLookup() {
    }

    /** Loot table id of every block and entity type. */
    private static Map<String, Named> byTable() {
        if (byTable != null)
            return byTable;

        Map<String, Named> out = new HashMap<>();

        for (Block block : BuiltInRegistries.BLOCK) {
            String id = block.getLootTable().location().toString();

            if (!id.equals("minecraft:empty"))
                out.putIfAbsent(id, new Named(block.getName().getString(), new ItemStack(block)));
        }

        for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
            String id = type.getDefaultLootTable().location().toString();

            if (!id.equals("minecraft:empty"))
                out.put(id, new Named(type.getDescription().getString(), egg(type)));
        }

        byTable = out;
        return out;
    }

    private static ItemStack egg(EntityType<?> type) {
        var egg = SpawnEggItem.byId(type);
        return new ItemStack(egg == null ? Items.BONE : egg);
    }

    /** The entity whose variant table this is ({@code entities/sheep/white}), or null. */
    private static Named variant(String id) {
        int colon = id.indexOf(':');
        String path = id.substring(colon + 1);
        int slash = path.indexOf('/', "entities/".length());

        if (!path.startsWith("entities/") || slash < 0)
            return null;

        Named base = byTable().get(id.substring(0, colon + 1) + path.substring(0, slash));
        return base == null ? null : new Named(base.name() + ": " + LootNames.words(path.substring(slash + 1)), base.icon());
    }

    private static Named named(String id) {
        Named n = byTable().get(id);
        return n != null ? n : variant(id);
    }

    static String title(String id) {
        Named n = named(id);
        String path = id.substring(id.indexOf(':') + 1);
        return n != null ? n.name() : LootNames.words(path.substring(path.lastIndexOf('/') + 1));
    }

    /** "Minecraft · Chests / Village". */
    static String subtitle(String id) {
        String path = id.substring(id.indexOf(':') + 1);
        int slash = path.lastIndexOf('/');
        String folder = slash < 0 ? "" : " · " + String.join(" / ",
                java.util.Arrays.stream(path.substring(0, slash).split("/")).map(LootNames::words).toList());
        return LootNames.mod(id.substring(0, id.indexOf(':'))) + folder;
    }

    static ItemStack icon(String id, String cat) {
        Named n = named(id);

        if (n != null && !n.icon().isEmpty())
            return n.icon();

        return new ItemStack(cat.equals("chests") ? Items.CHEST : cat.equals("entities") ? Items.BONE : Items.PAPER);
    }

    /** Table ids whose translated block or entity name has every word; the server only knows ids. */
    static List<String> tablesNamed(String query) {
        String[] words = query.trim().toLowerCase(Locale.ROOT).split("\\s+");

        if (words[0].isEmpty())
            return List.of();

        return byTable().entrySet().stream()
                .filter(e -> has(e.getValue().name().toLowerCase(Locale.ROOT), words))
                .map(Map.Entry::getKey)
                .sorted(Comparator.comparingInt((String id) -> byTable().get(id).name().length()).thenComparing(id -> id))
                .limit(200)
                .toList();
    }

    private static boolean has(String text, String[] words) {
        for (String w : words)
            if (!text.contains(w))
                return false;

        return true;
    }

    private static List<Hint> items() {
        if (items == null) {
            items = new ArrayList<>();

            for (var item : BuiltInRegistries.ITEM) {
                if (item == Items.AIR)
                    continue;

                String id = BuiltInRegistries.ITEM.getKey(item).toString();
                items.add(new Hint(id, new ItemStack(item).getHoverName().getString(), new ItemStack(item)));
            }
        }

        return items;
    }

    static List<Hint> suggestItems(String typed, int max) {
        return rank(items(), typed, max);
    }

    static List<Hint> suggestTags(String typed, int max) {
        List<Hint> tags = BuiltInRegistries.ITEM.getTagNames()
                .map(t -> new Hint(t.location().toString(), "#" + t.location(), ItemStack.EMPTY)).toList();
        return rank(tags, typed.startsWith("#") ? typed.substring(1) : typed, max);
    }

    /** Exact and prefix matches of the path first, then shorter ids. */
    private static List<Hint> rank(List<Hint> all, String typed, int max) {
        String q = typed.trim().toLowerCase(Locale.ROOT);
        String[] words = q.split("\\s+");
        String under = q.replace(' ', '_');
        Comparator<Hint> order = Comparator.comparingInt((Hint h) -> {
            String path = h.id().substring(h.id().indexOf(':') + 1);

            if (h.id().equals(under) || path.equals(under))
                return 0;

            return path.startsWith(under) || h.id().startsWith(under) ? 1 : 2;
        }).thenComparingInt(h -> h.id().length()).thenComparing(Hint::id);

        return all.stream().filter(h -> has(h.id() + " " + h.label().toLowerCase(Locale.ROOT), words))
                .sorted(order).limit(max).toList();
    }

    /** Drops the cached names, which follow the loaded data and language. */
    static void clear() {
        byTable = null;
        items = null;
    }
}
