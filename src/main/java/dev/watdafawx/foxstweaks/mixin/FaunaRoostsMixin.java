package dev.watdafawx.foxstweaks.mixin;

import dev.watdafawx.foxstweaks.compat.FaunaRoostCache;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Set;

/**
 * Fauna Engine's {@code Roosts.nearest} scans the point-of-interest area around a position on every
 * call, and {@code SpawnCondition.NearRoost} calls it per spawn rule and special (radius 96 by default).
 * In a spark profile of slow ticks that was 5% of server time. See {@link FaunaRoostCache}.
 */
@Pseudo
@Mixin(targets = "net.magister.liberanimalium.roost.Roosts", remap = false)
public class FaunaRoostsMixin {
    @Shadow(remap = false)
    private static Set<ResourceKey<PoiType>> TYPES;

    @Inject(method = "nearest", at = @At("HEAD"), cancellable = true, require = 0)
    private static void foxstweaks$cachedNearest(ServerLevel level, BlockPos origin, int radius, int limit,
            CallbackInfoReturnable<List<BlockPos>> cir) {
        if (!FaunaRoostCache.enabled() || TYPES.isEmpty()) {
            return;
        }
        List<BlockPos> cached = FaunaRoostCache.nearest(level, origin, radius, limit,
                (Holder<PoiType> type) -> type.unwrapKey().map(TYPES::contains).orElse(false));
        if (cached != null) {
            cir.setReturnValue(cached);
        }
    }
}
