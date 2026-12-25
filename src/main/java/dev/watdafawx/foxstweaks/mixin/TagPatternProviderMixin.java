package dev.watdafawx.foxstweaks.mixin;

import java.util.Iterator;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.watdafawx.foxstweaks.tagpattern.TagPatternExpander;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/**
 * Tag Patterns: everything that offers patterns to AE2 reads its slots through this one iterator, so swapping a Tag
 * Pattern for the real patterns here leaves all the bookkeeping to the provider itself.
 */
@Pseudo
@Mixin(targets = {
        "appeng.helpers.patternprovider.PatternProviderLogic",
        "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic",
        "com.glodblock.github.extendedae.common.tileentities.matrix.TileAssemblerMatrixPattern"
}, remap = false)
public abstract class TagPatternProviderMixin {
    @SuppressWarnings("unchecked")
    @WrapOperation(method = "updatePatterns",
            at = @At(value = "INVOKE", target = "Lappeng/util/inv/AppEngInternalInventory;iterator()Ljava/util/Iterator;"),
            require = 0)
    private Iterator<ItemStack> foxstweaks$tagPatterns(@Coerce Object inventory, Operation<Iterator<ItemStack>> original) {
        return TagPatternExpander.expanding(original.call(inventory));
    }
}
