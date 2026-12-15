package dev.watdafawx.foxstweaks.mixin;

import com.bawnorton.mixinsquared.TargetHandler;
import dev.watdafawx.foxstweaks.mem.OwoDerivedGuard;
import net.minecraft.core.component.PatchedDataComponentMap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Cancels owo-lib's {@code ItemStackMixin#injectDerivedComponentMap} when the item subclass does
 * not override {@code deriveStackComponents}. Dormant when owo-lib is not installed ({@code require = 0}).
 */
@Mixin(value = ItemStack.class, priority = 1500)
public abstract class OwoDerivedComponentMixin {
    @TargetHandler(
            mixin = "io.wispforest.owo.mixin.ext.ItemStackMixin",
            name = "injectDerivedComponentMap"
    )
    @Inject(method = "@MixinSquared:Handler", at = @At("HEAD"), cancellable = true, require = 0)
    private void foxstweaks$skipUnusedOwoDerivedMap(ItemLike itemLike, int count,
                                                    PatchedDataComponentMap components,
                                                    CallbackInfo originalCi, CallbackInfo ci) {
        if (OwoDerivedGuard.shouldSkip(itemLike)) {
            ci.cancel();
        }
    }
}
