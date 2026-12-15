package dev.watdafawx.foxstweaks.mixin;

import dev.watdafawx.foxstweaks.mem.BakedQuadVertexPool;
import net.minecraft.client.renderer.block.model.BakedQuad;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(BakedQuad.class)
public abstract class BakedQuadVertexDedupMixin {
    @ModifyVariable(
            method = "<init>([IILnet/minecraft/core/Direction;Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;ZZ)V",
            at = @At("HEAD"),
            argsOnly = true,
            ordinal = 0
    )
    private static int[] foxstweaks$internBakedQuadVertices(int[] vertices) {
        return BakedQuadVertexPool.intern(vertices);
    }
}
