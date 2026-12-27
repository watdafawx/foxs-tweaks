package dev.watdafawx.foxstweaks.wires;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * The level put on a wire or a network.
 *
 * @param paid the items it was paid with, by id: exactly these come back. Empty when a player in creative put it on
 */
public record Upgrade(Tier tier, Map<String, Integer> paid) {
    public static final Codec<Upgrade> CODEC = RecordCodecBuilder.create(i -> i.group(
            Tier.CODEC.fieldOf("tier").forGetter(Upgrade::tier),
            Codec.unboundedMap(Codec.STRING, Codec.INT).optionalFieldOf("paid", Map.of()).forGetter(Upgrade::paid))
            .apply(i, Upgrade::new));

    public Upgrade {
        paid = Map.copyOf(paid);
    }

    /** What comes back when it is taken off. An item whose mod is gone comes back as ours of the same level. */
    public List<ItemStack> refund() {
        var back = new ArrayList<ItemStack>();
        paid.forEach((id, count) -> {
            var item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.tryParse(id)).orElseGet(() -> tier.icon().getItem());

            for (var left = count; left > 0; left -= item.getDefaultMaxStackSize())
                back.add(new ItemStack(item, Math.min(left, item.getDefaultMaxStackSize())));
        });
        return back;
    }
}
