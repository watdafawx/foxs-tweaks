package dev.watdafawx.foxstweaks.mixin;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.Config;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Field;
import java.util.List;

/**
 * After a {@link TextureAtlas} finishes uploading to the GPU, closes CPU-side mipmap images
 * strictly above level 0 for non-animated (static) sprites and shrinks {@code byMipLevel} to
 * {@code [mips[0]]}.
 *
 * <p>Mip level 0 ({@code originalImage}) is never touched or closed so Distant Horizons, shaders,
 * and transparency queries continue reading pixels safely.
 */
@Mixin(TextureAtlas.class)
public abstract class StaticSpriteMipReleaseMixin {
    @Unique
    private static final Logger FOXSTWEAKS_LOGGER = LogUtils.getLogger();

    @Unique
    private static final Field FOXSTWEAKS_ANIMATED_FIELD = foxstweaks$findAnimatedField();

    @Shadow
    private List<SpriteContents> sprites;

    @Shadow
    @Final
    private ResourceLocation location;

    @Unique
    private static Field foxstweaks$findAnimatedField() {
        try {
            Field f = SpriteContents.class.getDeclaredField("animatedTexture");
            f.setAccessible(true);
            return f;
        } catch (Throwable t) {
            FOXSTWEAKS_LOGGER.warn("[Fox's Tweaks] Could not locate SpriteContents.animatedTexture", t);
            return null;
        }
    }

    @Inject(method = "upload", at = @At("TAIL"))
    private void foxstweaks$releaseStaticSpriteMips(SpriteLoader.Preparations preparations, CallbackInfo ci) {
        if (FOXSTWEAKS_ANIMATED_FIELD == null || this.sprites == null || this.sprites.isEmpty())
            return;
        if (!Config.enabledOrDefaultTrue(Config.STATIC_SPRITE_MIP_RELEASE))
            return;

        int released = 0;
        for (SpriteContents sprite : this.sprites) {
            if (sprite == null)
                continue;
            try {
                if (FOXSTWEAKS_ANIMATED_FIELD.get(sprite) != null)
                    continue;
            } catch (Throwable t) {
                continue;
            }

            NativeImage[] mips = sprite.byMipLevel;
            if (mips == null || mips.length <= 1)
                continue;

            NativeImage mip0 = mips[0];
            for (int level = 1; level < mips.length; level++) {
                NativeImage img = mips[level];
                if (img != null && img != mip0) {
                    img.close();
                    released++;
                }
            }
            sprite.byMipLevel = new NativeImage[]{mip0};
        }

        if (released > 0) {
            FOXSTWEAKS_LOGGER.info("[Fox's Tweaks] Released {} static sprite CPU mipmaps (>0) for atlas {}",
                    released, this.location);
        }
    }
}
