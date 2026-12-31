package dev.watdafawx.foxstweaks.mixin;

import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Ritual autocrafting: Forbidden &amp; Arcanus sends a forge's running ritual to the players near it, who never forget it. When the forge is done, the
 * next update makes their game fail that ritual, which it cannot, and they are disconnected. By hand only somebody who arrives in the middle has it;
 * we put the items in and start in one tick, so everybody would. Nothing on the client reads it.
 */
@Pseudo
@Mixin(targets = "com.stal111.forbidden_arcanus.common.block.entity.forge.HephaestusForgeBlockEntity")
public abstract class HephaestusForgeUpdateMixin {
    @Inject(method = "getUpdateTag", at = @At("RETURN"), require = 0)
    private void foxstweaks$noRitual(CallbackInfoReturnable<CompoundTag> cir) {
        cir.getReturnValue().remove("active_ritual");
    }
}
