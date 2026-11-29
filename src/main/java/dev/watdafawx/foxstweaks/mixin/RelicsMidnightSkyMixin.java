package dev.watdafawx.foxstweaks.mixin;

import dev.watdafawx.foxstweaks.relics.client.RelicVisuals;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Suppresses Relics' Midnight Mantle sky constellation overlay when hidden globally or per-relic. */
@Pseudo
@Mixin(targets = "it.hurts.sskirillss.relics.client.renderer.sky.MidnightMantleSkyRenderer", remap = false)
public abstract class RelicsMidnightSkyMixin {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true, require = 0)
    private void foxstweaks$hideMidnightSky(RenderLevelStageEvent event, List<ItemStack> stacks, CallbackInfo ci) {
        if (RelicVisuals.shouldHideMidnightSky(stacks)) {
            ci.cancel();
        }
    }
}
