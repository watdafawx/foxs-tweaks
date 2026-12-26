package dev.watdafawx.foxstweaks.client.effects;

import java.util.List;

import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Entry;
import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Look;
import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Seen;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;

/** Made-up effects for the editor and the look picker: some lasting, and countdowns that start over at their end. */
final class EffectsSample {
    private final List<Entry> kept = java.util.stream.Stream.of(MobEffects.NIGHT_VISION, MobEffects.REGENERATION, MobEffects.FIRE_RESISTANCE,
            MobEffects.LUCK, MobEffects.DAMAGE_BOOST, MobEffects.JUMP, MobEffects.DIG_SPEED).map(e -> entry(e, 400, 0, false)).toList();
    private final List<Entry> timed = List.of(entry(MobEffects.POISON, 440, 0, true), entry(MobEffects.MOVEMENT_SPEED, 1800, 1, false));

    EffectsSample() {
        kept.forEach(e -> {
            e.look = Look.KEPT;
            e.steady = true;
        });
        timed.forEach(e -> e.look = Look.COUNTDOWN);
        timed.get(1).left = 1240;
        tick();
    }

    private static Entry entry(Holder<MobEffect> effect, int ticks, int amplifier, boolean harmful) {
        String id = effect.unwrapKey().orElseThrow().location().toString();
        var tracker = new EffectTracker();
        tracker.observe(List.of(new Seen(id, new MobEffectInstance(effect, ticks, amplifier), ticks, amplifier, harmful)), false);
        return tracker.get(id);
    }

    void tick() {
        for (Entry e : timed) {
            e.left = e.left <= 1 ? e.full : e.left - 1;
            e.shownFor = e.full - e.left;
        }
    }

    List<Entry> kept() {
        return kept;
    }

    List<Entry> countdowns() {
        return timed;
    }
}
