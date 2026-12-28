package dev.watdafawx.foxstweaks.magnet;

import java.util.ArrayList;
import java.util.List;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Action;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Dest;
import net.minecraft.world.item.ItemStack;

/**
 * The filter row of a magnet or a Magnetar. The first filter that is not paused and matches decides; {@code rest} is what
 * happens to everything else and never voids. {@code full} is what happens to an item there is no room for. {@code protect}:
 * a named, enchanted or otherwise changed item is never voided. {@code chest} is only for a Magnetar: what was meant for the
 * network goes into the block it is mounted on while the network cannot take it.
 */
public record FilterList(List<MagnetFilter> filters, MagnetFilter rest, Full full, boolean protect, boolean chest) {
    /** Slots in the row. More filters only come from settings made before 1.177.0, which are never thrown away. */
    public static final int SLOTS = 9;
    static final int MAX_FILTERS = 1024, MAX_RULES = 2048;

    public enum Full {
        LEAVE, AE2, VOID
    }

    public static final FilterList MAGNET = new FilterList(List.of(), MagnetFilter.of(Action.TAKE), Full.LEAVE, true, true);
    public static final FilterList MAGNETAR = new FilterList(List.of(), MagnetFilter.of(Action.TAKE).to(Dest.AUTO), Full.LEAVE, true, true);

    public static final Codec<FilterList> CODEC = RecordCodecBuilder.create(i -> i.group(
            MagnetFilter.CODEC.listOf().fieldOf("list").forGetter(FilterList::filters),
            MagnetFilter.CODEC.fieldOf("rest").forGetter(FilterList::rest),
            Rule.named(Full.class).fieldOf("full").forGetter(FilterList::full),
            Codec.BOOL.fieldOf("protect").forGetter(FilterList::protect),
            Codec.BOOL.fieldOf("chest").forGetter(FilterList::chest)
    ).apply(i, FilterList::new));

    /** Whether voiding must spare this item. */
    public boolean spares(ItemStack stack) {
        return protect && !stack.getComponentsPatch().isEmpty();
    }

    /**
     * What to do with the item: the filter that decides, or {@link #rest}. A void filter is passed over for an item it may
     * not destroy, which then goes wherever the filters after it say.
     */
    public MagnetFilter pick(ItemStack stack, boolean mayVoid) {
        for (MagnetFilter filter : filters)
            if (!filter.paused() && (filter.action() != Action.VOID || mayVoid && !spares(stack)) && filter.matches(stack))
                return filter;

        return rest;
    }

    public FilterList withFilters(List<MagnetFilter> next) {
        return new FilterList(List.copyOf(next), rest, full, protect, chest);
    }

    public FilterList with(int index, MagnetFilter next) {
        List<MagnetFilter> list = new ArrayList<>(filters);
        if (index < list.size())
            list.set(index, next);
        else
            list.add(next);
        return withFilters(list);
    }

    public FilterList withRest(MagnetFilter next) {
        return new FilterList(filters, next, full, protect, chest);
    }

    public FilterList withFull(Full next) {
        return new FilterList(filters, rest, next, protect, chest);
    }

    public FilterList withProtect(boolean next) {
        return new FilterList(filters, rest, full, next, chest);
    }

    public FilterList withChest(boolean next) {
        return new FilterList(filters, rest, full, protect, next);
    }

    /** Server-side bounds for whatever a client sends. An empty filter does nothing and is not kept. */
    public FilterList sanitised() {
        List<MagnetFilter> kept = new ArrayList<>();
        int left = MAX_RULES;

        for (MagnetFilter filter : filters) {
            MagnetFilter clean = filter.sanitised(left);
            if (clean.rules().isEmpty() || kept.size() == MAX_FILTERS)
                continue;

            left -= clean.rules().size();
            kept.add(clean);
        }

        // Never "void everything", whatever was sent.
        MagnetFilter other = rest.withRules(List.of()).paused(false).sanitised(0);
        return new FilterList(List.copyOf(kept), other.action() == Action.VOID ? other.act(Action.LEAVE) : other, full, protect, chest);
    }
}
