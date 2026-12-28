package dev.watdafawx.foxstweaks.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.watdafawx.foxstweaks.wires.node.WireToolItem;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Shift lets the Wire Tool use a block, but Waystones normally treats it as a request to edit. */
@Pseudo
@Mixin(targets = "net.blay09.mods.waystones.block.WaystoneBlockBase", remap = false)
public abstract class WaystoneWireToolMixin {
    @ModifyExpressionValue(method = "handleEditActions", require = 0,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;isShiftKeyDown()Z"))
    private boolean foxstweaks$travelWithTool(boolean shift, @Local(argsOnly = true) Player player) {
        return shift && !(player.getMainHandItem().getItem() instanceof WireToolItem);
    }
}
