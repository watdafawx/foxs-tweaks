package dev.watdafawx.foxstweaks.magnet;

import java.util.Locale;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * One entry of a {@link MagnetFilter}. {@code by} says what is matched: {@code item} itself, the tag or mod named in
 * {@code value}, or any item. The other conditions narrow it: {@code name} (part of the shown name), {@code enchanted},
 * {@code durability} ({@link #UNUSED}, or "less than N percent left") and {@code data} (exactly these components).
 * {@code also} is a second rule the item has to match as well: only settings from before 1.177.0 make one, where two
 * lists together decided ({@link OldFilters}).
 *
 * <p>{@code amount} is counted for each kind of item and depends on what the filter does, 0 is none.
 * {@link MagnetFilter.Action#TAKE}: stop once that many are there. {@link MagnetFilter.Action#VOID}: how many to keep.
 * {@link MagnetFilter.Action#AE2}: on a magnet how many stay in the inventory, on a Magnetar where to stop. {@code limit} stops a
 * magnet pulling an AE2 or void item while that many are carried; like {@code also} it only comes from settings made before
 * 1.177.0, and setting an amount clears it.
 */
public record Rule(String item, By by, String value, String name, Tri enchanted, int durability,
        Optional<DataComponentPatch> data, Optional<Rule> also, int amount, int limit) {
    public static final int UNUSED = -1, MAX_AMOUNT = 1_000_000;

    public enum By {
        ITEM, TAG, MOD, ANY
    }

    public enum Tri {
        EITHER, YES, NO
    }

    static <E extends Enum<E>> Codec<E> named(Class<E> type) {
        return Codec.STRING.comapFlatMap(s -> {
            for (E e : type.getEnumConstants())
                if (e.name().equalsIgnoreCase(s))
                    return DataResult.success(e);

            return DataResult.error(() -> "Not a " + type.getSimpleName() + ": " + s);
        }, e -> e.name().toLowerCase(Locale.ROOT));
    }

    static final MapCodec<Rule> MAP_CODEC = MapCodec.recursive("rule", self -> RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.STRING.optionalFieldOf("item", "").forGetter(Rule::item),
            named(By.class).fieldOf("by").forGetter(Rule::by),
            Codec.STRING.optionalFieldOf("value", "").forGetter(Rule::value),
            Codec.STRING.optionalFieldOf("name", "").forGetter(Rule::name),
            named(Tri.class).optionalFieldOf("enchanted", Tri.EITHER).forGetter(Rule::enchanted),
            Codec.INT.optionalFieldOf("durability", 0).forGetter(Rule::durability),
            DataComponentPatch.CODEC.optionalFieldOf("data").forGetter(Rule::data),
            self.optionalFieldOf("also").forGetter(Rule::also),
            Codec.INT.optionalFieldOf("amount", 0).forGetter(Rule::amount),
            Codec.INT.optionalFieldOf("limit", 0).forGetter(Rule::limit)
    ).apply(i, Rule::new)));
    public static final Codec<Rule> CODEC = MAP_CODEC.codec();

    public static Rule of(String itemId) {
        return new Rule(itemId, By.ITEM, "", "", Tri.EITHER, 0, Optional.empty(), Optional.empty(), 0, 0);
    }

    /** A typed line: {@code mod:item}, {@code #tag}, {@code @mod} or {@code *} (any item). Null if it is none of these. */
    public static Rule parse(String typed) {
        String text = typed.trim().toLowerCase(Locale.ROOT);

        if (text.isEmpty() || text.length() > 128)
            return null;

        if (text.equals("*"))
            return of("").matching(By.ANY, "");

        if (text.startsWith("@")) {
            String mod = text.substring(1);
            return !mod.isEmpty() && ResourceLocation.isValidNamespace(mod) ? of("").matching(By.MOD, mod) : null;
        }

        boolean tag = text.startsWith("#");
        ResourceLocation id = ResourceLocation.tryParse(tag ? text.substring(1) : text);

        if (id == null || id.getPath().isEmpty())
            return null;

        if (tag)
            return of("").matching(By.TAG, id.toString());

        return BuiltInRegistries.ITEM.containsKey(id) ? of(id.toString()) : null;
    }

    public boolean matches(ItemStack stack) {
        boolean kind = switch (by) {
            case ITEM -> BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(item);
            case TAG -> stack.getTags().anyMatch(t -> t.location().toString().equals(value));
            case MOD -> BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace().equals(value);
            case ANY -> true;
        };

        if (!kind)
            return false;

        if (!name.isEmpty() && !stack.getHoverName().getString().toLowerCase(Locale.ROOT).contains(name.toLowerCase(Locale.ROOT)))
            return false;

        if (enchanted != Tri.EITHER && (stack.isEnchanted() || stack.has(DataComponents.STORED_ENCHANTMENTS)
                && !stack.get(DataComponents.STORED_ENCHANTMENTS).isEmpty()) != (enchanted == Tri.YES))
            return false;

        if (durability == UNUSED && stack.isDamaged())
            return false;

        if (durability > 0 && (!stack.isDamageableItem()
                || (stack.getMaxDamage() - stack.getDamageValue()) * 100L >= (long) durability * stack.getMaxDamage()))
            return false;

        return (data.isEmpty() || stack.getComponentsPatch().equals(data.get())) && (also.isEmpty() || also.get().matches(stack));
    }

    public Rule matching(By next, String nextValue) {
        return new Rule(item, next, nextValue, name, enchanted, durability, data, also, amount, limit);
    }

    public Rule named(String next) {
        return new Rule(item, by, value, next, enchanted, durability, data, also, amount, limit);
    }

    public Rule enchanted(Tri next) {
        return new Rule(item, by, value, name, next, durability, data, also, amount, limit);
    }

    public Rule worn(int next) {
        return new Rule(item, by, value, name, enchanted, next, data, also, amount, limit);
    }

    public Rule exact(Optional<DataComponentPatch> next) {
        return new Rule(item, by, value, name, enchanted, durability, next, also, amount, limit);
    }

    Rule also(Optional<Rule> next) {
        return new Rule(item, by, value, name, enchanted, durability, data, next, amount, limit);
    }

    public Rule counted(int next) {
        return new Rule(item, by, value, name, enchanted, durability, data, also, Math.clamp(next, 0, MAX_AMOUNT), 0);
    }

    Rule limited(int next) {
        return new Rule(item, by, value, name, enchanted, durability, data, also, amount, next);
    }

    /** Whether it has conditions beyond which item it is. */
    public boolean narrowed() {
        return !name.isEmpty() || enchanted != Tri.EITHER || durability != 0 || data.isPresent() || also.isPresent();
    }

    /** Of a filter's entries that match an item the one with the least sets the number: an item before its tag, a tag before a mod. */
    int breadth() {
        return by.ordinal() * 2 + (narrowed() ? 0 : 1);
    }

    /** What it matches, whatever item stands for it in the list and whatever its number. */
    public boolean same(Rule other) {
        return by == other.by && (by == By.ITEM ? item.equals(other.item) : value.equals(other.value)) && name.equals(other.name)
                && enchanted == other.enchanted && durability == other.durability && data.equals(other.data)
                && (also.isEmpty() ? other.also.isEmpty() : other.also.isPresent() && also.get().same(other.also.get()));
    }

    /** Server-side bounds for what a client sends; null for an entry that is too long to keep. */
    Rule sanitised() {
        return sanitised(8);
    }

    private Rule sanitised(int depth) {
        if (item.length() > 128 || value.length() > 128)
            return null;

        Rule more = also.isEmpty() ? null : depth == 0 ? null : also.get().sanitised(depth - 1);

        // Without its second half it would match more than it did.
        if (also.isPresent() && more == null)
            return null;

        return new Rule(item, by, value, name.length() > 64 ? name.substring(0, 64) : name, enchanted,
                Math.clamp(durability, UNUSED, 100), data, Optional.ofNullable(more),
                Math.clamp(amount, 0, MAX_AMOUNT), Math.clamp(limit, 0, MAX_AMOUNT));
    }
}
