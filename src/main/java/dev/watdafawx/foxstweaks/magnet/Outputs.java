package dev.watdafawx.foxstweaks.magnet;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Action;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Dest;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;

/**
 * Where a Magnetar puts things, as its Outputs panel shows it: each filter, the rest (Others) and the XP is on one face of
 * the block, on AE2, or nowhere. Without a face items go to the block it is mounted on and XP stays stored. A face is one of
 * {@link Dest}'s sides or {@link Dest#ME}.
 *
 * @param mounted the side it is mounted on
 * @param linked  whether it is linked to an AE2 network, which is what {@link Dest#AUTO} depends on
 */
public record Outputs(FilterList filters, CollectorXp.Settings xp, Direction mounted, boolean linked) {
    /** What a face is asked to take; {@code FILTER} is the selected one. */
    public enum Kind {
        FILTER, OTHERS, XP
    }

    /** The face of a filter, or of Others; null while it has none, also because nothing of it is stored. */
    public @Nullable Dest face(MagnetFilter filter) {
        if (!stores(filter))
            return null;
        if (filter.action() == Action.AE2)
            return Dest.ME;
        return filter.to() == Dest.AUTO ? linked ? Dest.ME : null : filter.to() == Dest.MOUNTED ? null : filter.to();
    }

    /** Whether any of what it matches ends up somewhere. */
    public static boolean stores(MagnetFilter filter) {
        return filter.action() != Action.LEAVE && (filter.action() != Action.VOID || filter.amount() > 0);
    }

    public @Nullable Dest xpFace() {
        return xp.to().map(d -> d == Dest.MOUNTED ? Dest.of(mounted) : d).orElse(null);
    }

    /** The numbers of the filters on that face, from 0. */
    public List<Integer> filtersOn(Dest face) {
        List<Integer> on = new ArrayList<>();
        for (int i = 0; i < filters.filters().size(); i++)
            if (face(filters.filters().get(i)) == face)
                on.add(i);
        return on;
    }

    private @Nullable MagnetFilter selected(int index) {
        return index >= 0 && index < filters.filters().size() && !filters.filters().get(index).rules().isEmpty() ? filters.filters().get(index) : null;
    }

    /** What can be put on that face, in the order a click goes through it. */
    public List<Kind> choices(Dest face, int index, boolean fluids) {
        List<Kind> all = new ArrayList<>();
        MagnetFilter filter = selected(index);
        if (filter != null && stores(filter))
            all.add(Kind.FILTER);
        if (stores(filters.rest()))
            all.add(Kind.OTHERS);
        if (face != Dest.ME && fluids)
            all.add(Kind.XP);
        return all;
    }

    /** Which of the {@link #choices} are on that face now. */
    public List<Kind> on(Dest face, int index, List<Kind> choices) {
        return choices.stream().filter(k -> face == switch (k) {
            case FILTER -> face(filters.filters().get(index));
            case OTHERS -> face(filters.rest());
            case XP -> xpFace();
        }).toList();
    }

    /**
     * What a click on the face changes: nothing on it, the selected filter, Others, XP, all of them, nothing again.
     *
     * @param before the outputs when this face was first clicked: what a click puts elsewhere comes from there, so going
     *               through a face does not take from the others for good
     * @param fluid  what XP is sent as if nothing is picked yet
     */
    public Outputs clicked(Dest face, int index, Outputs before, @Nullable ResourceLocation fluid) {
        List<Kind> choices = choices(face, index, fluid != null || xp.fluid().isPresent()), now = on(face, index, choices);
        List<Kind> next = choices.isEmpty() || now.size() == choices.size() ? List.of()
                : now.isEmpty() ? choices.subList(0, 1)
                : now.size() > 1 || now.getFirst() == choices.getLast() ? choices
                : List.of(choices.get(choices.indexOf(now.getFirst()) + 1));

        FilterList list = filters;
        CollectorXp.Settings experience = xp;
        for (Kind kind : choices) {
            boolean here = next.contains(kind);
            if (kind == Kind.XP) {
                experience = before.xp;
                if (here)
                    experience = experience.to(Optional.of(face)).as(experience.fluid().isPresent() ? experience.fluid() : Optional.ofNullable(fluid));
                else if (before.xpFace() == face)
                    experience = experience.to(Optional.empty());
                continue;
            }

            MagnetFilter was = kind == Kind.OTHERS ? before.filters.rest() : before.selected(index);
            if (was == null)
                was = kind == Kind.OTHERS ? filters.rest() : filters.filters().get(index);
            MagnetFilter moved = here ? put(was, face) : before.face(was) == face ? put(was, Dest.MOUNTED) : was;
            list = kind == Kind.OTHERS ? list.withRest(moved) : list.with(index, moved);
        }

        return new Outputs(list, experience, mounted, linked);
    }

    /** The filter with another place, {@link Dest#MOUNTED} for no face. Between AE2 and a side it changes what it does. */
    public static MagnetFilter put(MagnetFilter filter, Dest face) {
        if (filter.action() == Action.VOID)
            return filter.to(face);

        return face == Dest.ME ? filter.act(Action.AE2).counted(filter.amount())
                : filter.act(Action.TAKE).counted(filter.amount()).to(face);
    }
}
