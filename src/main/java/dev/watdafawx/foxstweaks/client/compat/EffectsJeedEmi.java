package dev.watdafawx.foxstweaks.client.compat;

import dev.emi.emi.api.EmiApi;
import net.mehvahdjukaar.jeed.plugin.emi.ingredient.EffectInstanceStack;
import net.minecraft.world.effect.MobEffectInstance;

/** Jeed's page of an effect in EMI. Only loaded with both. */
final class EffectsJeedEmi {
    private EffectsJeedEmi() {
    }

    static void open(MobEffectInstance effect) {
        EmiApi.displayRecipes(new EffectInstanceStack(effect));
    }
}
