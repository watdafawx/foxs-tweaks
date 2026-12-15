package dev.watdafawx.foxstweaks.mixin;

import dev.watdafawx.foxstweaks.mem.BakedQuadVertexPool;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.SimpleBakedModel;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Interns {@link BakedQuad} vertex arrays only when quads are committed into a
 * {@link SimpleBakedModel} (finished, immutable model quads).
 *
 * <p>Never intercepts {@code BakedQuad.<init>} directly, so runtime quad cloners like Create's
 * {@code BakedQuadHelper.clone(quad)} (which allocate a fresh {@code int[]} copy and mutate UVs
 * in-place for connected textures) always receive their own unshared array.
 */
@Mixin(SimpleBakedModel.Builder.class)
public abstract class SimpleBakedModelQuadDedupMixin {
    @Inject(method = "addCulledFace", at = @At("HEAD"))
    private void foxstweaks$internCulledQuad(Direction face, BakedQuad quad,
                                             CallbackInfoReturnable<SimpleBakedModel.Builder> cir) {
        BakedQuadVertexPool.internQuad(quad);
    }

    @Inject(method = "addUnculledFace", at = @At("HEAD"))
    private void foxstweaks$internUnculledQuad(BakedQuad quad,
                                               CallbackInfoReturnable<SimpleBakedModel.Builder> cir) {
        BakedQuadVertexPool.internQuad(quad);
    }
}
