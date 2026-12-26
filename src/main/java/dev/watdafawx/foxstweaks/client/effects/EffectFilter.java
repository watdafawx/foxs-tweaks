package dev.watdafawx.foxstweaks.client.effects;

import java.util.ArrayList;
import java.util.List;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Entry;
import net.neoforged.neoforge.common.ModConfigSpec.BooleanValue;
import net.neoforged.neoforge.common.ModConfigSpec.ConfigValue;

/** What the player left off one surface. The HUD and the inventory panel each have their own. Harmful effects always show. */
public enum EffectFilter {
    HUD,
    PANEL;

    public enum Mode {
        SHOW,
        /** Gone until it is really running out. */
        SNOOZE,
        NEVER
    }

    /** The "show everything" key: for now nothing is filtered, on either surface. */
    public static boolean showAll;

    private ConfigValue<List<? extends String>> snoozed() {
        return this == HUD ? ClientConfig.EFFECTS_HIDDEN : ClientConfig.EFFECTS_PANEL_HIDDEN;
    }

    private ConfigValue<List<? extends String>> never() {
        return this == HUD ? ClientConfig.EFFECTS_HUD_NEVER : ClientConfig.EFFECTS_PANEL_NEVER;
    }

    public BooleanValue infinite() {
        return this == HUD ? ClientConfig.EFFECTS_HUD_INFINITE : ClientConfig.EFFECTS_PANEL_INFINITE;
    }

    public Mode mode(String id) {
        return never().get().contains(id) ? Mode.NEVER : snoozed().get().contains(id) ? Mode.SNOOZE : Mode.SHOW;
    }

    /** Without saving: the caller saves once. */
    public void set(String id, Mode mode) {
        put(snoozed(), id, mode == Mode.SNOOZE);
        put(never(), id, mode == Mode.NEVER);

        if (this == HUD && mode != Mode.SHOW)
            put(ClientConfig.EFFECTS_PINNED, id, false);
    }

    public void cycle(String id) {
        set(id, Mode.values()[(mode(id).ordinal() + 1) % Mode.values().length]);
        ClientConfig.SPEC.save();
    }

    boolean shows(Entry e) {
        if (showAll || e.harmful)
            return true;

        if (e.infinite() && !infinite().get())
            return false;

        return switch (mode(e.id)) {
            case SHOW -> true;
            case SNOOZE -> !EffectTracker.staysHidden(e);
            case NEVER -> false;
        };
    }

    static void put(ConfigValue<List<? extends String>> list, String id, boolean in) {
        List<String> next = new ArrayList<>(list.get());
        next.remove(id);

        if (in)
            next.add(id);

        list.set(next);
    }
}
