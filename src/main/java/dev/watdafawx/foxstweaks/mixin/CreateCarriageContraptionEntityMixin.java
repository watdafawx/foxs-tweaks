package dev.watdafawx.foxstweaks.mixin;

import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import dev.watdafawx.foxstweaks.compat.CreateHologramCompat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Upgrades train-captured holograms with {@code (trainId, carriageIndex)} once Create binds the
 * carriage to its entity, and keeps the entity UUID fresh across chunk reloads and portals.
 */
@Mixin(targets = "com.simibubi.create.content.trains.entity.CarriageContraptionEntity", remap = false)
public abstract class CreateCarriageContraptionEntityMixin {
    @Inject(method = "setCarriage", at = @At("TAIL"))
    private void foxstweaks$syncTrainHolograms(Carriage carriage, CallbackInfo ci) {
        CreateHologramCompat.onSetCarriage((CarriageContraptionEntity) (Object) this);
    }
}
