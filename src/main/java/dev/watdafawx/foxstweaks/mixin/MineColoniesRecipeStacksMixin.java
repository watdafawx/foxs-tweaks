package dev.watdafawx.foxstweaks.mixin;

import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.client.compat.JeiStackSharing;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Shares the stacks of MineColonies' recipe views, which are only read once built. The integrated server builds them
 * too and is left alone. See {@link JeiStackSharing}.
 */
@Pseudo
@Mixin(targets = "com.minecolonies.api.crafting.GenericRecipe", remap = false)
public abstract class MineColoniesRecipeStacksMixin {
    @Shadow
    @Final
    @Mutable
    private List<ItemStack> mainOutputs;
    @Shadow
    @Final
    @Mutable
    private List<ItemStack> additionalOutputs;
    @Shadow
    @Final
    @Mutable
    private List<List<ItemStack>> inputs;

    @Inject(method = "<init>", at = @At("RETURN"), require = 0)
    private void foxstweaks$shareStacks(CallbackInfo ci) {
        if (!Minecraft.getInstance().isSameThread() || !Config.JEI_MEMORY_FIX.get())
            return;

        mainOutputs = JeiStackSharing.share(mainOutputs);
        additionalOutputs = JeiStackSharing.share(additionalOutputs);
        inputs = JeiStackSharing.shareAll(inputs);
    }
}
