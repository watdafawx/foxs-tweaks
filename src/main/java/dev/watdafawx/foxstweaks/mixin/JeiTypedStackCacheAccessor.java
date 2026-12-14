package dev.watdafawx.foxstweaks.mixin;

import com.google.common.cache.LoadingCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

/** See {@link dev.watdafawx.foxstweaks.client.compat.JeiStackSharing}. Only call it when JEI is loaded. */
@Pseudo
@Mixin(targets = "mezz.jei.common.ingredients.itemStacks.TypedItemStack", remap = false)
public interface JeiTypedStackCacheAccessor {
    @Accessor("CACHE")
    static LoadingCache<?, ?> foxstweaks$cache() {
        throw new AssertionError();
    }
}
