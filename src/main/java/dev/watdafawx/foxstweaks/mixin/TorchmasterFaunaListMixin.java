package dev.watdafawx.foxstweaks.mixin;

import dev.watdafawx.foxstweaks.compat.FaunaSpawnCheck;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** See {@link FaunaSpawnCheck#addToMegaTorch}. TorchMaster rebuilds the list on every level load. */
@Pseudo
@Mixin(targets = "net.xalcon.torchmaster.compat.VanillaCompat", remap = false)
public class TorchmasterFaunaListMixin {
    @Inject(method = "registerTorchEntities", at = @At("TAIL"), require = 0)
    private static void foxstweaks$addFauna(@Coerce Object registry, CallbackInfo ci) {
        FaunaSpawnCheck.addToMegaTorch(registry);
    }
}
