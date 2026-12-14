package dev.watdafawx.foxstweaks.client;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import javax.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;

import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramStates;
import dev.watdafawx.foxstweaks.hologram.model.ModelData;
import dev.watdafawx.foxstweaks.hologram.model.jar.ModelBuilder;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * "Freeze to model": turns a hologram's block layer into the {@link ModelData} that draws the same picture, so the
 * hologram outlives the mod the block came from.
 *
 * <p>It follows what {@link HologramRenderer} draws for a block layer ({@code renderSingleBlock}), not what the world
 * would: one block colour (tint index 0) for every tinted face, baked vertex colours ignored, no face shading. Block
 * entity renderers and fluids are code and cannot be captured. Render thread only.
 */
final class HologramBlockBaker {
    /** {@code model} is null when nothing can be captured; {@code problem} then says why. */
    record Result(@Nullable ModelData model, @Nullable String problem, List<String> leftOut) {
        static Result refused(String problem) {
            return new Result(null, problem, List.of());
        }
    }

    /** The entity cutout shader drops pixels below this alpha and draws every other one solid. */
    private static final int CUTOUT_ALPHA = 26;

    private HologramBlockBaker() {
    }

    static Result bake(String hologramId, int layerIndex, BlockPos pos, HologramLayer layer) {
        BlockState state = HologramStates.resolve(layer.id(), layer.props());
        if (state == null)
            return Result.refused("That block is not installed, so there is nothing to capture");
        if (net.neoforged.fml.ModList.get().isLoaded("immersive_furniture")
                && dev.watdafawx.foxstweaks.client.compat.ImmersiveFurnitureClientCompat.isFurniture(state))
            return Result.refused("Immersive Furniture pieces are drawn by their own renderer and can't be frozen");

        Minecraft mc = Minecraft.getInstance();
        boolean fluid = !state.getFluidState().isEmpty();
        BlockEntity be = state.getBlock() instanceof EntityBlock
                ? HologramBlockEntities.getForLayer(hologramId, layerIndex, pos, state, layer.data()) : null;
        boolean ber = be != null && HologramBlockEntities.renderer(be) != null;
        if (state.getRenderShape() != RenderShape.MODEL) {
            if (ber || state.getRenderShape() == RenderShape.ENTITYBLOCK_ANIMATED)
                return Result.refused("Drawn only by a custom renderer (like chests, signs, banners): can't be frozen");
            return Result.refused(fluid ? "Fluids can't be frozen" : "This block is invisible: nothing to capture");
        }

        try {
            return bakeModel(mc, state, be, layer, fluid, ber);
        } catch (IOException e) {
            return Result.refused(e.getMessage());
        } catch (RuntimeException e) {
            com.mojang.logging.LogUtils.getLogger().warn("Could not freeze {}", layer.id(), e);
            return Result.refused("This block's model failed to bake (see the log)");
        }
    }

    private static Result bakeModel(Minecraft mc, BlockState state, @Nullable BlockEntity be, HologramLayer layer,
                                    boolean fluid, boolean ber) throws IOException {
        BakedModel model = mc.getBlockRenderer().getBlockModel(state);
        var data = be != null ? be.getModelData() : net.neoforged.neoforge.client.model.data.ModelData.EMPTY;
        if (model.isCustomRenderer())
            return Result.refused("Drawn only by a custom renderer: can't be frozen");

        int tint = mc.getBlockColors().getColor(state, null, null, 0);
        ModelBuilder builder = new ModelBuilder();
        builder.blockAnchored(true);
        Set<String> leftOut = new LinkedHashSet<>();
        // Reading and re-reading a PNG once per face would hitch on a detailed model.
        Map<String, Integer> textures = new HashMap<>();
        int quads = 0;
        RandomSource random = RandomSource.create(42L);
        for (RenderType type : model.getRenderTypes(state, RandomSource.create(42L), data)) {
            boolean translucent = type == RenderType.translucent();
            List<BakedQuad> found = new ArrayList<>();
            for (Direction side : Direction.values()) {
                random.setSeed(42L);
                found.addAll(model.getQuads(state, side, random, data, type));
            }
            random.setSeed(42L);
            found.addAll(model.getQuads(state, null, random, data, type));
            for (BakedQuad quad : found) {
                int argb = quad.isTinted() ? 0xFF000000 | tint : 0xFFFFFFFF;
                if (add(mc, builder, textures, quad, argb, translucent, leftOut))
                    quads++;
            }
        }
        if (quads == 0)
            return Result.refused(ber ? "Drawn only by a custom renderer: can't be frozen"
                    : "This block's model is empty: nothing to capture");

        if (ber)
            leftOut.add("what the block's own renderer draws (moving parts, contents, text)");
        if (fluid)
            leftOut.add("the water/fluid in the block");
        String edges = layer.props().get(HologramBlockStretch.PROP);
        if (HologramBlockStretch.isCustom(edges) && (layer.stretched() || layer.scale() != 1.0F))
            leftOut.add("Frame/Tile texture edges (textures now stretch)");
        if (layer.crop().isActive() && layer.crop().cap())
            leftOut.add("the filled faces of the crop cut");
        leftOut.addAll(builder.warnings());
        return new Result(builder.build(), null, List.copyOf(leftOut));
    }

    private static boolean add(Minecraft mc, ModelBuilder builder, Map<String, Integer> textures, BakedQuad quad,
                               int argb, boolean translucent, Set<String> leftOut) throws IOException {
        int[] vertices = quad.getVertices();
        int stride = vertices.length / 4;
        if (stride < 8)
            return false;
        float[] pos = new float[12];
        float[] uv = new float[8];
        boolean emissive = true;
        for (int i = 0; i < 4; i++) {
            int at = i * stride;
            for (int k = 0; k < 3; k++)
                pos[i * 3 + k] = Float.intBitsToFloat(vertices[at + k]);
            uv[i * 2] = Float.intBitsToFloat(vertices[at + 4]);
            uv[i * 2 + 1] = Float.intBitsToFloat(vertices[at + 5]);
            // Baked block light, 0..240: a face the model lights itself (a lamp, a screen).
            emissive &= (vertices[at + 6] & 0xFFFF) >= 128;
        }

        TextureAtlasSprite sprite = spriteOf(mc, quad.getSprite(), uv);
        if (sprite == null) {
            leftOut.add("faces whose texture could not be found");
            return false;
        }
        for (int i = 0; i < 4; i++) {
            uv[i * 2] = (uv[i * 2] - sprite.getU0()) / (sprite.getU1() - sprite.getU0());
            uv[i * 2 + 1] = (uv[i * 2 + 1] - sprite.getV0()) / (sprite.getV1() - sprite.getV0());
        }
        if (MissingTextureAtlasSprite.getLocation().equals(sprite.contents().name()))
            leftOut.add("a texture that is already missing");

        float[] normal;
        int packed = vertices[7];
        if ((packed & 0xFFFFFF) != 0) {
            normal = new float[] { (byte) packed / 127.0F, (byte) (packed >> 8) / 127.0F, (byte) (packed >> 16) / 127.0F };
        } else {
            var direction = quad.getDirection().getNormal();
            normal = new float[] { direction.getX(), direction.getY(), direction.getZ() };
        }
        String key = sprite.contents().name() + (translucent ? "#t" : "");
        Integer index = textures.get(key);
        if (index == null) {
            index = texture(mc, builder, sprite, key, translucent);
            textures.put(key, index);
        }
        builder.quad(builder.root(), pos, uv, index, argb, false, emissive, normal);
        return true;
    }

    /**
     * The sprite a quad's atlas coordinates really lie in. Usually the quad's own; dynamic models (connected textures,
     * camouflage) sometimes name one sprite and point at another.
     */
    @Nullable
    private static TextureAtlasSprite spriteOf(Minecraft mc, TextureAtlasSprite claimed, float[] uv) {
        float u = (uv[0] + uv[2] + uv[4] + uv[6]) * 0.25F;
        float v = (uv[1] + uv[3] + uv[5] + uv[7]) * 0.25F;
        if (claimed != null && contains(claimed, u, v))
            return claimed;
        ResourceLocation atlas = claimed != null ? claimed.atlasLocation()
                : net.minecraft.world.inventory.InventoryMenu.BLOCK_ATLAS;
        if (mc.getTextureManager().getTexture(atlas) instanceof TextureAtlas sheet)
            for (TextureAtlasSprite sprite : sheet.getTextures().values())
                if (contains(sprite, u, v))
                    return sprite;
        return null;
    }

    private static boolean contains(TextureAtlasSprite sprite, float u, float v) {
        return u >= sprite.getU0() && u <= sprite.getU1() && v >= sprite.getV0() && v <= sprite.getV1();
    }

    /**
     * Registers the sprite's image with the builder: the resource pack's PNG and {@code .mcmeta} when they are what the
     * atlas holds, else (generated sprites) the atlas' own copy.
     */
    private static int texture(Minecraft mc, ModelBuilder builder, TextureAtlasSprite sprite, String key,
                               boolean translucent) throws IOException {
        var contents = sprite.contents();
        ResourceLocation name = contents.name();
        boolean animated = contents.getUniqueFrames().count() > 1;
        ResourceLocation file = name.withPath("textures/" + name.getPath() + ".png");

        byte[] png = read(mc, file);
        byte[] mcmeta = null;
        if (png != null && !fits(ModelData.pngSize(png), contents.width(), contents.height(), animated))
            png = null;
        if (png != null && animated)
            mcmeta = read(mc, file.withPath(file.getPath() + ".mcmeta"));
        if (png == null)
            png = contents.getOriginalImage().asByteArray();
        if (animated && mcmeta == null)
            mcmeta = mcmeta(sprite);
        if (!translucent)
            png = cutout(png);
        return builder.texture(key, png, mcmeta);
    }

    private static boolean fits(@Nullable int[] size, int frameWidth, int frameHeight, boolean animated) {
        if (size == null)
            return false;
        if (!animated)
            return size[0] == frameWidth && size[1] == frameHeight;
        return size[0] % frameWidth == 0 && size[1] % frameHeight == 0
                && (size[0] > frameWidth || size[1] > frameHeight);
    }

    @Nullable
    private static byte[] read(Minecraft mc, ResourceLocation location) throws IOException {
        Optional<Resource> resource = mc.getResourceManager().getResource(location);
        if (resource.isEmpty())
            return null;
        try (InputStream in = resource.get().open()) {
            return in.readAllBytes();
        }
    }

    /** The animation section as the game loaded it, for a sprite that has no readable {@code .mcmeta} file. */
    @Nullable
    private static byte[] mcmeta(TextureAtlasSprite sprite) throws IOException {
        var contents = sprite.contents();
        var section = contents.metadata().getSection(AnimationMetadataSection.SERIALIZER);
        if (section.isEmpty())
            return null;
        JsonObject animation = new JsonObject();
        animation.addProperty("width", contents.width());
        animation.addProperty("height", contents.height());
        animation.addProperty("frametime", section.get().getDefaultFrameTime());
        JsonArray frames = new JsonArray();
        section.get().forEachFrame((index, time) -> {
            JsonObject frame = new JsonObject();
            frame.addProperty("index", index);
            frame.addProperty("time", time);
            frames.add(frame);
        });
        if (!frames.isEmpty())
            animation.add("frames", frames);
        JsonObject root = new JsonObject();
        root.add("animation", animation);
        return root.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    /**
     * A block in the solid or cutout layer never blends: without this a half-transparent texel would make the model
     * translucent. The bytes are returned as they are when no texel needs changing.
     */
    private static byte[] cutout(byte[] png) throws IOException {
        try (NativeImage image = NativeImage.read(new ByteArrayInputStream(png))) {
            boolean changed = false;
            for (int y = 0; y < image.getHeight(); y++)
                for (int x = 0; x < image.getWidth(); x++) {
                    int pixel = image.getPixelRGBA(x, y);
                    int alpha = pixel >>> 24;
                    if (alpha == 0 || alpha == 255)
                        continue;
                    image.setPixelRGBA(x, y, pixel & 0xFFFFFF | (alpha < CUTOUT_ALPHA ? 0 : 0xFF000000));
                    changed = true;
                }
            return changed ? image.asByteArray() : png;
        }
    }
}
