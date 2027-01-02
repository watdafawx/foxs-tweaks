package dev.watdafawx.foxstweaks.wires.engine;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireFilter;
import dev.watdafawx.foxstweaks.wires.carry.Carrier;
import net.minecraft.resources.ResourceLocation;

/**
 * A wire's filters, read once: a fast wire asks them for every slot every tick. Made anew when tags change, with the plan.
 *
 * <p>Which entry a thing goes by: the one that names it itself, wherever that is; else the first tag or mod that covers it.
 */
final class Filter {
    /**
     * What a wire does with one item, fluid or chemical.
     *
     * @param keep  how many stay in the source, 0 for none
     * @param stock how many the target gets at most, 0 for no limit
     */
    record Rule(boolean allowed, long keep, long stock) {
        private static final Rule NO = new Rule(false, 0, 0);
    }

    private record Group(Predicate<Object> covers, Rule rule) {
    }

    /** Whether it keeps, or stocks, any of what it moves: if not, nothing has to be counted. */
    final boolean keeps, stocks;
    private final Carrier carrier;
    private final boolean all;
    private final Rule rest;
    private final Map<Object, Rule> types = new LinkedHashMap<>();
    private final List<Group> groups = new ArrayList<>();
    private final List<String> tags = new ArrayList<>(), mods = new ArrayList<>();
    private Set<Object> named;
    /** What to look for in a storage when the wire itself names nothing: what the chosen slots of its targets take. */
    @Nullable Set<Object> asked;
    private final Map<Object, Rule> known = new IdentityHashMap<>();
    private final boolean deny;

    Filter(Wire wire, Carrier carrier) {
        this.carrier = carrier;
        all = wire.filters().isEmpty() || !wire.kind().filterable();
        deny = wire.deny();
        // Also of a power wire, and of what a blacklist lets through.
        rest = all || deny ? new Rule(true, wire.keep(), 0) : Rule.NO;
        boolean keeps = wire.keep() > 0 && (all || deny), stocks = false;

        for (var slot : all ? List.<List<WireFilter.Entry>>of() : wire.filters().slots())
            for (var entry : slot) {
                var rule = deny ? Rule.NO : new Rule(true, wire.keep(entry), wire.stock(entry));
                keeps |= rule.keep > 0;
                stocks |= rule.stock > 0;
                add(entry, rule);
            }

        this.keeps = keeps;
        this.stocks = stocks;
    }

    private void add(WireFilter.Entry entry, Rule rule) {
        var id = entry.id();

        if (id.startsWith("@")) {
            mods.add(id.substring(1));
            groups.add(new Group(type -> namespace(type).equals(id.substring(1)), rule));
        } else if (id.startsWith("#")) {
            if (ResourceLocation.tryParse(id.substring(1)) instanceof ResourceLocation tag) {
                tags.add(id.substring(1));
                groups.add(new Group(type -> carrier.tagged(type, tag), rule));
            }
        } else if (carrier.byId(ResourceLocation.tryParse(id)) instanceof Object type) {
            types.putIfAbsent(type, rule);
        }
    }

    private String namespace(Object type) {
        var id = carrier.id(type);
        return id.substring(0, id.indexOf(':'));
    }

    Rule rule(Object type) {
        return all ? rest : known.computeIfAbsent(type, this::find);
    }

    boolean allows(Object type) {
        return all || rule(type).allowed;
    }

    private Rule find(Object type) {
        var own = types.get(type);

        if (own != null)
            return own;

        for (var group : groups)
            if (group.covers.test(type))
                return group.rule;

        return rest;
    }

    /** What it names, all of its tags and mods included. Null when it only says what not to move, or nothing. */
    @Nullable Set<Object> named() {
        if (all || deny)
            return asked;

        if (named == null) {
            named = new LinkedHashSet<>(types.keySet());
            tags.forEach(tag -> carrier.inTag(ResourceLocation.parse(tag)).forEach(holder -> named.add(holder.value())));
            mods.forEach(mod -> carrier.inMod(mod).forEach(named::add));
        }

        return named;
    }

    /** What it names by its own id and keeps a stock of. */
    Set<Object> stocked() {
        var stocked = new LinkedHashSet<>();
        types.forEach((type, rule) -> {
            if (rule.stock > 0)
                stocked.add(type);
        });
        return stocked;
    }
}
