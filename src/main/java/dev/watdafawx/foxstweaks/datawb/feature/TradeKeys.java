package dev.watdafawx.foxstweaks.datawb.feature;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.npc.VillagerTrades.ItemListing;
import net.minecraft.world.entity.npc.VillagerType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.block.Block;

/**
 * Names an opaque {@link ItemListing} by what it is made of: its class plus the values of its fields. A saved change
 * then finds its trade again after other mods add, remove or reorder listings, and finds nothing (never a neighbour)
 * when the trade itself changed.
 */
final class TradeKeys {
    private static final int MAX_DEPTH = 6;

    /** A listing's key, and whether it holds a structure tag (a treasure map: generating its offer searches the world). */
    record Key(String key, boolean structureMap) {
    }

    private TradeKeys() {
    }

    /** One key per listing, in order; equal listings get "#2", "#3"... */
    static List<Key> of(List<ItemListing> listings, HolderLookup.Provider registries) {
        List<Key> out = new ArrayList<>(listings.size());
        Map<String, Integer> seen = new java.util.HashMap<>();

        for (ItemListing listing : listings) {
            var dump = new Dump(registries);
            dump.value(listing, 0);

            // Nothing in the object tells two such listings apart (a lambda with the offer written into its code).
            if (!dump.hasData)
                dump.offer(listing);

            String key = simpleName(listing.getClass()) + ":" + hash(dump.out.toString());
            int n = seen.merge(key, 1, Integer::sum);
            out.add(new Key(n == 1 ? key : key + "#" + n, dump.structureMap));
        }

        return out;
    }

    /** Class name without the package; a lambda's generated suffix differs between launches, so it is cut. */
    static String simpleName(Class<?> type) {
        String name = type.getName();
        int lambda = name.indexOf("$$");

        if (lambda >= 0)
            name = name.substring(0, lambda) + "$lambda";

        return name.substring(name.lastIndexOf('.') + 1);
    }

    private static String hash(String s) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static final class Dump {
        final StringBuilder out = new StringBuilder();
        boolean structureMap;
        boolean hasData;
        private final HolderLookup.Provider registries;
        private final Map<Object, Boolean> open = new IdentityHashMap<>();

        Dump(HolderLookup.Provider registries) {
            this.registries = registries;
        }

        /** What it offers without a villager; one that needs a villager stays nameless and keeps its place. */
        void offer(ItemListing listing) {
            try {
                MerchantOffer offer = listing.getOffer(null, RandomSource.create(1L));

                if (offer == null)
                    return;

                value(offer.getBaseCostA(), 0);
                value(offer.getCostB(), 0);
                value(offer.getResult(), 0);
                out.append(offer.getMaxUses()).append(',').append(offer.getXp()).append(',').append(offer.getPriceMultiplier());
            } catch (Exception | LinkageError ignored) {
            }
        }

        void value(Object o, int depth) {
            if (o == null) {
                out.append("null");
                return;
            }

            if (o instanceof String || o instanceof Number || o instanceof Boolean || o instanceof Character || o instanceof ResourceLocation) {
                out.append(o);
                return;
            }

            if (o instanceof Enum<?> e) {
                out.append(e.name());
                return;
            }

            if (o instanceof ItemStack stack) {
                if (stack.isEmpty())
                    out.append("empty");
                else {
                    Tag tag = stack.save(registries);
                    out.append(tag);
                }

                return;
            }

            if (o instanceof Item item) {
                out.append(BuiltInRegistries.ITEM.getKey(item));
                return;
            }

            if (o instanceof Block block) {
                out.append(BuiltInRegistries.BLOCK.getKey(block));
                return;
            }

            if (o instanceof EntityType<?> type) {
                out.append(BuiltInRegistries.ENTITY_TYPE.getKey(type));
                return;
            }

            if (o instanceof VillagerType type) {
                out.append(BuiltInRegistries.VILLAGER_TYPE.getKey(type));
                return;
            }

            if (o instanceof VillagerProfession profession) {
                out.append(BuiltInRegistries.VILLAGER_PROFESSION.getKey(profession));
                return;
            }

            if (o instanceof TagKey<?> tag) {
                if (tag.registry().equals(Registries.STRUCTURE))
                    structureMap = true;

                out.append('#').append(tag.location());
                return;
            }

            if (o instanceof ResourceKey<?> key) {
                out.append(key.location());
                return;
            }

            if (depth >= MAX_DEPTH || open.containsKey(o)) {
                out.append(simpleName(o.getClass()));
                return;
            }

            open.put(o, true);

            if (o instanceof Holder<?> holder) {
                Optional<? extends ResourceKey<?>> key = holder.unwrapKey();

                if (key.isPresent())
                    out.append(key.get().location());
                else
                    value(holder.value(), depth + 1);
            }
            else if (o instanceof Optional<?> optional)
                value(optional.orElse(null), depth + 1);
            else if (o instanceof Map<?, ?> map) {
                // Hash maps iterate in no fixed order: sort the written entries.
                List<String> entries = new ArrayList<>();
                map.forEach((k, v) -> entries.add(part(k, depth) + "=" + part(v, depth)));
                Collections.sort(entries);
                out.append(entries);
            }
            else if (o instanceof Collection<?> collection) {
                List<String> entries = new ArrayList<>();
                collection.forEach(v -> entries.add(part(v, depth)));

                if (!(o instanceof List<?>))
                    Collections.sort(entries);

                out.append(entries);
            }
            else if (o instanceof Object[] array) {
                for (Object v : array) {
                    value(v, depth + 1);
                    out.append(',');
                }
            }
            else if (o instanceof int[] ints)
                out.append(java.util.Arrays.toString(ints));
            else if (o.getClass().getName().startsWith("java."))
                out.append(simpleName(o.getClass()));
            else
                fields(o, depth);

            open.remove(o);
        }

        private String part(Object o, int depth) {
            int from = out.length();
            value(o, depth + 1);
            String written = out.substring(from);
            out.setLength(from);
            return written;
        }

        private void fields(Object o, int depth) {
            out.append(simpleName(o.getClass())).append('{');

            for (Class<?> c = o.getClass(); c != null && c != Object.class && c != Record.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers()) || Modifier.isTransient(f.getModifiers()))
                        continue;

                    try {
                        if (!f.trySetAccessible())
                            continue;

                        hasData = true;
                        out.append(f.getName()).append('=');
                        value(f.get(o), depth + 1);
                        out.append(';');
                    } catch (Exception e) {
                        out.append('?');
                    }
                }
            }

            out.append('}');
        }
    }
}
