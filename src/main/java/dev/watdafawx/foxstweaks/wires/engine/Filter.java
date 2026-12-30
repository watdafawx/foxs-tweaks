package dev.watdafawx.foxstweaks.wires.engine;

import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.carry.Carrier;
import net.minecraft.resources.ResourceLocation;

/** A wire's filter, read once: a fast wire asks it for every slot every tick. Made anew when tags change, with the plan. */
final class Filter {
    private final Carrier carrier;
    private final boolean all, deny;
    private final Set<Object> types = new LinkedHashSet<>();
    private final Set<ResourceLocation> tags = new HashSet<>();
    private Set<Object> named;
    private final Map<Object, Boolean> known = new IdentityHashMap<>();

    Filter(Wire wire, Carrier carrier) {
        this.carrier = carrier;
        all = wire.filter().isEmpty() || !wire.kind().filterable();
        deny = wire.deny();

        for (var entry : wire.filter()) {
            var tag = entry.startsWith("#");
            var id = ResourceLocation.tryParse(tag ? entry.substring(1) : entry);

            if (all || id == null)
                continue;

            if (tag)
                tags.add(id);
            else if (carrier.byId(id) != null)
                types.add(carrier.byId(id));
        }
    }

    boolean allows(Object type) {
        return all || known.computeIfAbsent(type, t -> (types.contains(t) || tags.stream().anyMatch(tag -> carrier.tagged(t, tag))) != deny);
    }

    /** What it names, tags included. Null when it only says what not to move, or nothing. */
    Set<Object> named() {
        if (all || deny)
            return null;

        if (named == null) {
            named = new LinkedHashSet<>(types);
            tags.forEach(tag -> carrier.inTag(tag).forEach(holder -> named.add(holder.value())));
        }

        return named;
    }
}
