package dev.watdafawx.foxstweaks.magnet;

import java.util.Locale;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * One line of a filter. {@code by} says what is matched: {@code item} itself, the tag or mod named in {@code value}, or
 * any item. The other conditions narrow it: {@code name} (part of the shown name), {@code enchanted}, {@code durability}
 * ({@link #UNUSED}, or "less than N percent left") and {@code data} (exactly these components). {@code amount} is what
 * the list using the rule makes of a count: a limit, or how many to keep; 0 is none. {@code side} and {@code priority}
 * (higher first) are only for an Item Collector's {@link Routing}.
 */
public record Rule(String item, By by, String value, String name, Tri enchanted, int durability,
        Optional<DataComponentPatch> data, int amount,
        Optional<Direction> side, int priority, boolean me) {
    public static final int UNUSED = -1;
    public static final int MAX_AMOUNT = 1_000_000;
    public static final int MAX_PRIORITY = 999;

    public enum By {
        ITEM, TAG, MOD, ANY
    }

    public enum Tri {
        EITHER, YES, NO
    }

    private static <E extends Enum<E>> Codec<E> named(Class<E> type) {
        return Codec.STRING.xmap(s -> Enum.valueOf(type, s.toUpperCase(Locale.ROOT)), e -> e.name().toLowerCase(Locale.ROOT));
    }

    public static final Codec<Rule> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.optionalFieldOf("item", "").forGetter(Rule::item),
            named(By.class).fieldOf("by").forGetter(Rule::by),
            Codec.STRING.optionalFieldOf("value", "").forGetter(Rule::value),
            Codec.STRING.optionalFieldOf("name", "").forGetter(Rule::name),
            named(Tri.class).optionalFieldOf("enchanted", Tri.EITHER).forGetter(Rule::enchanted),
            Codec.INT.optionalFieldOf("durability", 0).forGetter(Rule::durability),
            DataComponentPatch.CODEC.optionalFieldOf("data").forGetter(Rule::data),
            Codec.INT.optionalFieldOf("amount", 0).forGetter(Rule::amount),
            Direction.CODEC.optionalFieldOf("side").forGetter(Rule::side),
            Codec.INT.optionalFieldOf("priority", 0).forGetter(Rule::priority),
            Codec.BOOL.optionalFieldOf("me", false).forGetter(Rule::me)
    ).apply(i, Rule::new));

    public static Rule of(String itemId) {
        return new Rule(itemId, By.ITEM, "", "", Tri.EITHER, 0, Optional.empty(), 0, Optional.empty(), 0, false);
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

        return data.isEmpty() || stack.getComponentsPatch().equals(data.get());
    }

    public Rule matching(By next, String nextValue) {
        return new Rule(item, next, nextValue, name, enchanted, durability, data, amount, side, priority, me);
    }

    public Rule named(String next) {
        return new Rule(item, by, value, next, enchanted, durability, data, amount, side, priority, me);
    }

    public Rule enchanted(Tri next) {
        return new Rule(item, by, value, name, next, durability, data, amount, side, priority, me);
    }

    public Rule worn(int next) {
        return new Rule(item, by, value, name, enchanted, next, data, amount, side, priority, me);
    }

    public Rule exact(Optional<DataComponentPatch> next) {
        return new Rule(item, by, value, name, enchanted, durability, next, amount, side, priority, me);
    }

    public Rule counted(int next) {
        return new Rule(item, by, value, name, enchanted, durability, data, Math.clamp(next, 0, MAX_AMOUNT), side, priority, me);
    }

    public Rule to(Optional<Direction> next) {
        return new Rule(item, by, value, name, enchanted, durability, data, amount, next, priority, false);
    }

    public Rule toMe() {
        return new Rule(item, by, value, name, enchanted, durability, data, amount, Optional.empty(), priority, true);
    }

    public Rule ranked(int next) {
        return new Rule(item, by, value, name, enchanted, durability, data, amount, side,
                Math.clamp(next, -MAX_PRIORITY, MAX_PRIORITY), me);
    }

    /** Server-side bounds for what a client sends; null for a line that is too long to keep. */
    Rule sanitised() {
        if (item.length() > 128 || value.length() > 128)
            return null;

        return new Rule(item, by, value, name.length() > 64 ? name.substring(0, 64) : name, enchanted,
                Math.clamp(durability, UNUSED, 100), data, Math.clamp(amount, 0, MAX_AMOUNT), side,
                Math.clamp(priority, -MAX_PRIORITY, MAX_PRIORITY), me);
    }
}
