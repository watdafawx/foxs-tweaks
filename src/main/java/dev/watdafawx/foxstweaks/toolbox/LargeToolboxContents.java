package dev.watdafawx.foxstweaks.toolbox;

import java.util.ArrayList;
import java.util.List;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;

/**
 * What a Large Toolbox holds, as an item data component: this is how contents survive being picked up and placed again.
 * Sparse (only occupied slots are written), so an empty box costs a few bytes on the item.
 */
public record LargeToolboxContents(List<Slotted> items, List<ItemStack> filters) {
    public record Slotted(int slot, ItemStack stack) {
        public static final Codec<Slotted> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.fieldOf("slot").forGetter(Slotted::slot),
                ItemStack.CODEC.fieldOf("stack").forGetter(Slotted::stack)
        ).apply(i, Slotted::new));

        public static final StreamCodec<RegistryFriendlyByteBuf, Slotted> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Slotted::slot,
                ItemStack.STREAM_CODEC, Slotted::stack,
                Slotted::new);
    }

    public static final LargeToolboxContents EMPTY = new LargeToolboxContents(List.of(), List.of());

    public static final Codec<LargeToolboxContents> CODEC = RecordCodecBuilder.create(i -> i.group(
            Slotted.CODEC.listOf().fieldOf("items").forGetter(LargeToolboxContents::items),
            ItemStack.OPTIONAL_CODEC.listOf().fieldOf("filters").forGetter(LargeToolboxContents::filters)
    ).apply(i, LargeToolboxContents::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, LargeToolboxContents> STREAM_CODEC = StreamCodec.composite(
            Slotted.STREAM_CODEC.apply(ByteBufCodecs.list()), LargeToolboxContents::items,
            ItemStack.OPTIONAL_LIST_STREAM_CODEC, LargeToolboxContents::filters,
            LargeToolboxContents::new);

    public static LargeToolboxContents of(LargeToolboxInventory inventory) {
        var items = new ArrayList<Slotted>();
        for (int i = 0; i < inventory.getSlots(); i++) {
            ItemStack stack = inventory.getStackInSlot(i);
            if (!stack.isEmpty())
                items.add(new Slotted(i, stack.copy()));
        }
        var filters = new ArrayList<ItemStack>();
        for (ItemStack filter : inventory.filters())
            filters.add(filter.copy());
        return new LargeToolboxContents(items, filters);
    }

    /** Overwrites {@code inventory} with this content. */
    public void applyTo(LargeToolboxInventory inventory) {
        for (int i = 0; i < inventory.getSlots(); i++)
            inventory.setStackInSlot(i, ItemStack.EMPTY);
        inventory.setFilters(filters);
        for (Slotted s : items)
            if (s.slot() >= 0 && s.slot() < inventory.getSlots())
                inventory.setStackInSlot(s.slot(), s.stack().copy());
    }

    public boolean isEmpty() {
        return items.isEmpty();
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof LargeToolboxContents that))
            return false;
        if (items.size() != that.items.size() || !ItemStack.listMatches(filters, that.filters))
            return false;
        for (int i = 0; i < items.size(); i++)
            if (items.get(i).slot() != that.items.get(i).slot() || !ItemStack.matches(items.get(i).stack(), that.items.get(i).stack()))
                return false;
        return true;
    }

    @Override
    public int hashCode() {
        int h = ItemStack.hashStackList(filters);
        for (Slotted s : items)
            h = h * 31 + s.slot() * 17 + ItemStack.hashItemAndComponents(s.stack());
        return h;
    }
}
