package dev.watdafawx.foxstweaks.client.datawb;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.item.ItemInput;
import net.minecraft.commands.arguments.item.ItemParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The trade editor's item text on the client: {@code /give} syntax to a stack and back, and a typed name ("golden
 * apple") to an id.
 */
final class TradeItems {
    private static final Map<String, ItemStack> PARSED = new HashMap<>();
    private static final Map<String, String> NAMED = new HashMap<>();
    private static Object parsedFor;

    private TradeItems() {
    }

    /** The stack the text stands for, with a count of 1; empty when it is no item. */
    static ItemStack parse(String text) {
        var player = Minecraft.getInstance().player;

        if (player == null || text.isBlank())
            return ItemStack.EMPTY;

        // Components decode against this world's registries; another world gets its own cache.
        if (parsedFor != player.connection || PARSED.size() > 512) {
            PARSED.clear();
            NAMED.clear();
            parsedFor = player.connection;
        }

        return PARSED.computeIfAbsent(text.trim(), t -> {
            try {
                var reader = new StringReader(t);
                var result = new ItemParser(player.registryAccess()).parse(reader);
                return reader.canRead() ? ItemStack.EMPTY : new ItemInput(result.item(), result.components()).createItemStack(1, false);
            } catch (CommandSyntaxException | RuntimeException e) {
                return ItemStack.EMPTY;
            }
        });
    }

    /** The stack with a shown count, for icons. */
    static ItemStack stack(String text, int count) {
        ItemStack one = parse(text);
        return one.isEmpty() ? one : one.copyWithCount(Math.max(1, Math.min(count, 99)));
    }

    static String serialize(ItemStack stack) {
        var player = Minecraft.getInstance().player;
        return new ItemInput(stack.getItemHolder(), stack.getComponentsPatch()).serialize(player.registryAccess());
    }

    /**
     * What to send for a typed text: the text itself when it is an item, else the id of the item with that name or
     * path. Unknown text goes through unchanged for the server to refuse.
     */
    static String resolve(String text) {
        String t = text.trim();

        if (t.isEmpty() || !parse(t).isEmpty())
            return t;

        // Asked every frame while the text is on screen.
        return NAMED.computeIfAbsent(t, TradeItems::named);
    }

    private static String named(String t) {
        String want = t.toLowerCase(Locale.ROOT), path = want.replace(' ', '_');
        Item found = null;

        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR)
                continue;

            var id = BuiltInRegistries.ITEM.getKey(item);

            if (!id.getPath().equals(path) && !item.getDescription().getString().toLowerCase(Locale.ROOT).equals(want))
                continue;

            // Minecraft's own wins over a mod's item of the same name.
            if (found == null || id.getNamespace().equals("minecraft"))
                found = item;
        }

        return found == null ? t : BuiltInRegistries.ITEM.getKey(found).toString();
    }
}
