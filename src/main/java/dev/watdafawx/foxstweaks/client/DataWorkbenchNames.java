package dev.watdafawx.foxstweaks.client;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/**
 * Turns the Data Workbench's ids, pack ids and decode errors into words a player can read: mod display names, item
 * names, "Stonecutter" for {@code minecraft:stonecutting}, "Needs Bottle Yeast from Bakeries (not installed)" for
 * {@code Unknown item: bakeries:bottle_yeast}. Display only: anything that is acted on keeps the raw id, and the raw
 * text stays one hover or click away.
 */
public final class DataWorkbenchNames {
    private static final Pattern UNKNOWN = Pattern.compile("Unknown ([a-z_/]+): ([a-z0-9_.\\-]+):([a-z0-9_./\\-]+)");
    private static final Pattern NO_KEY = Pattern.compile("No key ([A-Za-z_]+) in MapLike");

    private DataWorkbenchNames() {
    }

    /** "corn_delight" -> "Corn Delight"; "pot/add/popcorn" -> "Pot Add Popcorn". */
    public static String words(String s) {
        StringBuilder sb = new StringBuilder();

        for (String w : s.split("[_./\\-]+")) {
            if (w.isEmpty())
                continue;

            if (!sb.isEmpty())
                sb.append(' ');

            sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }

        return sb.isEmpty() ? s : sb.toString();
    }

    static boolean loaded(String ns) {
        return ns.equals("minecraft") || ModList.get().isLoaded(ns);
    }

    /** The mod's display name, or its id in words when it is not installed. */
    public static String mod(String ns) {
        if (ns.equals("minecraft") || ns.equals("vanilla"))
            return "Minecraft";

        if (ns.equals("c"))
            return "Common tags";

        return ModList.get().getModContainerById(ns).map(c -> c.getModInfo().getDisplayName()).orElseGet(() -> words(ns));
    }

    static String namespace(String id) {
        int i = id.indexOf(':');
        return i < 0 ? "minecraft" : id.substring(0, i);
    }

    static String path(String id) {
        int i = id.indexOf(':');
        return i < 0 ? id : id.substring(i + 1);
    }

    static ItemStack item(String id) {
        ResourceLocation rl = id == null || id.isEmpty() ? null : ResourceLocation.tryParse(id);
        return rl == null || !BuiltInRegistries.ITEM.containsKey(rl) ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(rl));
    }

    /** The item's own name, else the id's last segment in words. */
    public static String itemName(String id) {
        ItemStack s = item(id);

        if (!s.isEmpty())
            return s.getHoverName().getString();

        String p = path(id);
        return words(p.substring(p.lastIndexOf('/') + 1));
    }

    /** A recipe's name from its id: the last path segment in words ("pot/add/popcorn" -> "Popcorn"). */
    public static String recipeName(String id) {
        String p = path(id);
        return words(p.substring(p.lastIndexOf('/') + 1));
    }

    /** The folders of a recipe id in words, or empty ("pot/add/popcorn" -> "Pot › Add"). */
    static String recipeFolder(String id) {
        String p = path(id);
        int i = p.lastIndexOf('/');
        return i < 0 ? "" : String.join(" › ", java.util.Arrays.stream(p.substring(0, i).split("/")).map(DataWorkbenchNames::words).toList());
    }

    public static String recipeType(String type) {
        if (type == null || type.isEmpty() || type.equals("?"))
            return "Unknown type";

        String ns = namespace(type);
        String p = path(type);

        if (ns.equals("minecraft"))
            return switch (p) {
                case "crafting_shaped" -> "Crafting";
                case "crafting_shapeless" -> "Crafting (shapeless)";
                case "smelting" -> "Furnace";
                case "blasting" -> "Blast Furnace";
                case "smoking" -> "Smoker";
                case "campfire_cooking" -> "Campfire";
                case "stonecutting" -> "Stonecutter";
                case "smithing_transform" -> "Smithing";
                case "smithing_trim" -> "Smithing (trim)";
                default -> p.startsWith("crafting_special_") ? "Crafting (special)" : words(p);
            };

        return words(p.substring(p.lastIndexOf('/') + 1)) + " (" + mod(ns) + ")";
    }

    /**
     * A pack id in words: {@code mod/create} -> "Create", {@code mod/kaleidoscope_compat:packs/always} -> "Kaleidoscope
     * Compat, built-in pack", {@code file/my_pack.zip} -> "Datapack my_pack".
     */
    static String source(String source) {
        if (source == null || source.isEmpty())
            return "unknown pack";

        if (source.equals("vanilla"))
            return "Minecraft";

        if (source.startsWith("mod/")) {
            String rest = source.substring(4);
            int colon = rest.indexOf(':');
            return colon < 0 ? mod(rest) : mod(rest.substring(0, colon)) + ", built-in pack";
        }

        if (source.startsWith("file/"))
            return "Datapack " + source.substring(5).replaceAll("\\.zip$", "");

        if (source.toLowerCase(Locale.ROOT).contains("kubejs"))
            return "KubeJS";

        return source;
    }

    /** One sentence for a (short) decode error, or the error itself when it is not one we know. */
    static String problem(String error) {
        if (error == null || error.isEmpty())
            return "";

        Matcher m = UNKNOWN.matcher(error);

        if (m.find()) {
            String reg = m.group(1), ns = m.group(2), p = m.group(3);
            String thing = switch (reg) {
                case "item" -> "item";
                case "block" -> "block";
                case "fluid" -> "fluid";
                case "recipe_serializer", "recipe_type" -> "recipe type";
                case "entity_type" -> "mob";
                case "enchantment" -> "enchantment";
                case "mob_effect" -> "effect";
                default -> words(reg).toLowerCase(Locale.ROOT);
            };
            String name = reg.equals("item") ? itemName(ns + ":" + p) : words(p.substring(p.lastIndexOf('/') + 1));

            if (!loaded(ns))
                return "Needs " + mod(ns) + ", which is not installed (" + thing + " " + name + ")";

            return mod(ns) + " has no " + thing + " \"" + p + "\" (renamed or removed)";
        }

        m = NO_KEY.matcher(error);

        if (m.find())
            return "Old 1.20 format: an entry has no \"" + m.group(1) + "\" field";

        if (error.startsWith("Not valid JSON"))
            return "The file is not valid JSON";

        if (error.startsWith("Not a JSON object"))
            return "The file is not a JSON object";

        return error;
    }

    static String fixName(String kind) {
        return switch (kind) {
            case "repair" -> "Repair";
            case "mod" -> "Mod check";
            case "disable" -> "Turn off";
            default -> "";
        };
    }

    static int fixColor(String kind) {
        return switch (kind) {
            case "repair" -> 0x7FD67F;
            case "mod" -> 0x7FB8FF;
            default -> 0xB0B0B0;
        };
    }

    static String fixHelp(String kind) {
        return switch (kind) {
            case "repair" -> "Rewrites the file so it loads: 1.21 field names, and the closest real id for a misspelt or moved one.";
            case "mod" -> "Adds a mod check, so the recipe is skipped quietly while the mod it needs is not installed.";
            case "disable" -> "Turns the recipe off.";
            default -> "No safe fix found. Open it to see the error, or turn it off.";
        };
    }

    static String originName(String origin) {
        return switch (origin) {
            case "changed" -> "Changed";
            case "added" -> "Added";
            case "removed" -> "Removed";
            case "disabled" -> "Off";
            default -> "";
        };
    }
}
