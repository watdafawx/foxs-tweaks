package dev.watdafawx.foxstweaks.mixin;

import dev.watdafawx.foxstweaks.relics.client.RelicVisuals;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Drops Relics' {@code S2CSpawnParticle} packets client-side when global relic particle hiding is enabled. */
@Pseudo
@Mixin(targets = "it.hurts.sskirillss.relics.network.packets.S2CSpawnParticle", remap = false)
public abstract class RelicsParticlePacketClientMixin {
    @Inject(method = "handle", at = @At("HEAD"), cancellable = true, require = 0)
    private void foxstweaks$dropClientParticlePacket(IPayloadContext ctx, CallbackInfo ci) {
        if (RelicVisuals.shouldHideRelicParticlePacket()) {
            ci.cancel();
        }
    }
}
