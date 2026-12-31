package dev.watdafawx.foxstweaks.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.KeyCounter;
import dev.watdafawx.foxstweaks.compat.Ae2HelpersImports;
import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * InsaneAE's bulk push (Quantum CPU) skips {@code pushPattern}, which is where ae2helpers notes what its import card
 * should fetch, so "results only" never imported those results.
 */
@Pseudo
@Mixin(targets = "jp.main.taikun.insaneae.provider.InsanePatternProviderLogic", priority = 1600, remap = false)
public abstract class InsaneAeBulkImportMixin {
    @Unique
    private Map<?, ?> foxstweaks$expectedBefore = Map.of();

    @Inject(method = "pushPatternBulk", at = @At("HEAD"), require = 0)
    private void foxstweaks$beforePush(IPatternDetails details, KeyCounter[] inputs, long times,
            CallbackInfoReturnable<Long> cir) {
        foxstweaks$expectedBefore = Ae2HelpersImports.snapshot(this);
    }

    @Inject(method = "pushPatternBulk", at = @At("RETURN"), require = 0)
    private void foxstweaks$expectResults(IPatternDetails details, KeyCounter[] inputs, long times,
            CallbackInfoReturnable<Long> cir) {
        Ae2HelpersImports.expect(this, details, cir.getReturnValueJ(), foxstweaks$expectedBefore);
    }
}
