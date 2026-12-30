package dev.watdafawx.foxstweaks.wires.carry;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.Kind;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.BlockCapability;

/**
 * Everything wires need to know about one {@link Kind}. Classes that touch another mod are only named in {@link #of}, and only
 * reached for a kind that is {@link Kind#available()}.
 */
public interface Carrier {
    BlockCapability<?, Direction> capability();

    /** Around what {@link #capability} gave. */
    Store store(Object handler);

    /** What a filter names and "keep" counts: the item, fluid or chemical. For a kind that is only one thing, the kind. */
    Object type(Object what);

    /** One of that type. */
    Object of(Object type);

    Object copy(Object what);

    /** Whether both would go into the same slot. */
    boolean same(Object a, Object b);

    Tag save(Object what, HolderLookup.Provider registries);

    Optional<?> load(@Nullable Tag tag, HolderLookup.Provider registries);

    /** The types there are, or null for a kind that is only one thing. */
    @Nullable Registry<?> registry();

    Component name(Object type);

    /** What a stack in the hand names as a filter: the item itself, or what is inside. Null: nothing of this kind. */
    @Nullable Object named(ItemStack stack);

    // ---- by id

    default @Nullable Object byId(@Nullable ResourceLocation id) {
        var all = registry();
        return all == null || id == null || !all.containsKey(id) ? null : all.get(id);
    }

    @SuppressWarnings("unchecked")
    default String id(Object type) {
        return ((Registry<Object>) registry()).getKey(type).toString();
    }

    @SuppressWarnings("unchecked")
    default boolean tagged(Object type, ResourceLocation tag) {
        var all = (Registry<Object>) registry();
        return all.wrapAsHolder(type).is(TagKey.create(all.key(), tag));
    }

    @SuppressWarnings("unchecked")
    default Iterable<Holder<Object>> inTag(ResourceLocation tag) {
        var all = (Registry<Object>) registry();
        return all.getTagOrEmpty(TagKey.create(all.key(), tag));
    }

    /** Of a mod, or whatever else has that namespace. */
    default Iterable<Object> inMod(String namespace) {
        return registry().keySet().stream().filter(id -> id.getNamespace().equals(namespace)).sorted().map(this::byId).map(Object.class::cast)::iterator;
    }

    // ---- which there are

    Map<Kind, Carrier> KNOWN = new EnumMap<>(Kind.class);

    /** Only for a kind that is available and {@link Kind#moves() moves}. */
    static Carrier of(Kind kind) {
        // The client and an integrated server both ask.
        synchronized (KNOWN) {
            return KNOWN.computeIfAbsent(kind, k -> switch (k) {
                case ITEM -> new Items();
                case FLUID -> new Fluids();
                case ENERGY -> new Energy();
                case CHEMICAL -> new Chemicals();
                case SOURCE -> new Source();
                case REDSTONE -> throw new IllegalArgumentException("a signal is not carried");
                case SOUL -> throw new IllegalArgumentException("souls are used up, not carried");
            });
        }
    }
}
