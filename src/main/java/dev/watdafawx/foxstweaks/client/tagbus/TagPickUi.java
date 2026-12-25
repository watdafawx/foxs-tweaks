package dev.watdafawx.foxstweaks.client.tagbus;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import dev.watdafawx.foxstweaks.tag.TagExpression;
import dev.watdafawx.foxstweaks.tagcard.TagOptions;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.TagsUpdatedEvent;

/** What the Tag Card's filter slots and the tag bus's simple slots share: the cycling icon and the list of choices. */
final class TagPickUi {
    private static final long CYCLE_MS = 900;
    private static final int MAX_ICONS = 256;
    private static final int SHOWN = 9;
    private static final Map<String, List<AEKey>> MATCHES = new HashMap<>();
    private static final Map<AEKey, ItemStack> STACKS = new HashMap<>();

    static {
        NeoForge.EVENT_BUS.addListener((TagsUpdatedEvent e) -> MATCHES.clear());
    }

    private TagPickUi() {
    }

    /** Every item, or every source fluid, the term covers. */
    static List<AEKey> matching(String term, boolean fluid) {
        return MATCHES.computeIfAbsent((fluid ? "fluid " : "item ") + term, k -> {
            var expression = TagExpression.parse(TagExpression.storable(term));
            var keys = fluid ? BuiltInRegistries.FLUID.stream().filter(f -> f.isSource(f.defaultFluidState()))
                    .map(f -> (AEKey) AEFluidKey.of(f))
                    : BuiltInRegistries.ITEM.stream().filter(i -> i != Items.AIR).map(i -> (AEKey) AEItemKey.of(i));
            return keys.filter(key -> expression.eval(TagOptions.inputs(key)) == 1).limit(MAX_ICONS).toList();
        });
    }

    static ItemStack stack(AEKey key) {
        return STACKS.computeIfAbsent(key,
                k -> k instanceof AEItemKey item ? item.toStack() : GenericStack.wrapInItemStack(k, 1));
    }

    /** Everything the term covers, one after the other; {@code fallback} when it covers nothing. */
    static ItemStack cycling(String term, boolean fluid, ItemStack fallback) {
        var key = cycling(term, fluid);
        return key == null ? fallback : stack(key);
    }

    /** The key on show right now for the term, or null when it covers nothing. */
    static AEKey cycling(String term, boolean fluid) {
        var keys = matching(term, fluid);
        return keys.isEmpty() ? null : keys.get((int) (Util.getMillis() / CYCLE_MS % keys.size()));
    }

    /** The choices for a key with the current one marked, windowed round it when there are many. */
    static List<Component> choices(AEKey key, String chosen, boolean excluded) {
        var options = TagOptions.options(key);
        int at = Math.max(0, options.indexOf(chosen));
        int from = Math.max(0, Math.min(at - SHOWN / 2, options.size() - SHOWN));
        var lines = new ArrayList<Component>();

        if (from > 0)
            lines.add(Component.literal("  ...").withStyle(ChatFormatting.DARK_GRAY));

        for (int i = from; i < Math.min(options.size(), from + SHOWN); i++) {
            var term = options.get(i);
            Component name = term.isEmpty() ? Component.translatable("foxstweaks.tagcard.exact")
                    : term.contains("*") ? Component.translatable("foxstweaks.tagcard.allOf", term)
                    : Component.literal("#" + term);
            var mark = i != at ? "  " : excluded ? "✗ " : "▶ ";
            lines.add(Component.literal(mark).append(name)
                    .withStyle(i != at ? ChatFormatting.GRAY : excluded ? ChatFormatting.RED : ChatFormatting.GREEN));
        }

        if (from + SHOWN < options.size())
            lines.add(Component.literal("  ...").withStyle(ChatFormatting.DARK_GRAY));

        return lines;
    }
}
