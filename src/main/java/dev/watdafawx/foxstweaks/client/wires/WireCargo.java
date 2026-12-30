package dev.watdafawx.foxstweaks.client.wires;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;

import dev.watdafawx.foxstweaks.wires.Kind;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.FastColor;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;

/**
 * What a link carries as a flat picture that can be drawn in the world: an item as it looks in the inventory, a fluid or chemical as its
 * texture. Kept as plain corners in one texture, so that dozens of them are one draw and shader packs do not light them like a held item.
 */
final class WireCargo {
    /** A model with more faces than that is too much for something this small. */
    private static final int MOST = 400;

    /** Four corners each: x, y (from -0.5 to 0.5), u, v. One colour per face. */
    record Picture(float[] corners, int[] colors) {
    }

    private static final Map<Object, Picture> known = new IdentityHashMap<>();
    /** What each entry of a filter stands for, so that no text is read in every frame. A tag shows its members in turn. */
    private static final Map<Kind, Map<String, Shown>> entries = new EnumMap<>(Kind.class);
    /** Another one after resources were loaded anew: then the pictures are out of date. */
    private static @Nullable BakedModel era;

    private record Shown(@Nullable Picture picture, long until) {
    }

    /** @param entry an id or a tag, as in a filter. Null when it has no picture */
    static @Nullable Picture of(Kind kind, String entry) {
        if (entry.isEmpty() || !kind.filterable())
            return null;

        var now = Minecraft.getInstance().getModelManager().getMissingModel();

        if (now != era) {
            known.clear();
            entries.clear();
            era = now;
        }

        var all = entries.computeIfAbsent(kind, k -> new HashMap<>());
        var shown = all.get(entry);

        if (shown == null || shown.until < Util.getMillis()) {
            var type = WireLook.entryType(kind, entry);
            var picture = type == null ? null : known.computeIfAbsent(type, t -> kind == Kind.CHEMICAL ? ChemicalIcon.picture(t) : t instanceof Fluid fluid ? fluid(fluid) : item((Item) t));
            shown = new Shown(picture, entry.startsWith("#") || entry.startsWith("@") ? (Util.getMillis() / 1000 + 1) * 1000 - 1 : Long.MAX_VALUE);
            all.put(entry, shown);
        }

        return shown.picture;
    }

    private static Picture fluid(Fluid fluid) {
        var look = IClientFluidTypeExtensions.of(fluid);
        return flat(sprite(look.getStillTexture()), look.getTintColor() | 0xFF000000);
    }

    static TextureAtlasSprite sprite(net.minecraft.resources.ResourceLocation id) {
        return Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS).apply(id);
    }

    static Picture flat(TextureAtlasSprite sprite, int color) {
        return new Picture(new float[] { -0.42F, 0.42F, sprite.getU0(), sprite.getV0(), -0.42F, -0.42F, sprite.getU0(), sprite.getV1(),
                0.42F, -0.42F, sprite.getU1(), sprite.getV1(), 0.42F, 0.42F, sprite.getU1(), sprite.getV0() }, new int[] { color });
    }

    private record Face(float[] corners, int color, float depth) {
    }

    private static Picture item(Item item) {
        var mc = Minecraft.getInstance();
        var stack = new ItemStack(item);
        var pose = new PoseStack();
        var model = mc.getItemRenderer().getModel(stack, null, null, 0).applyTransform(ItemDisplayContext.GUI, pose, false);
        pose.translate(-0.5F, -0.5F, -0.5F);
        var faces = new ArrayList<Face>();

        if (!model.isCustomRenderer())
            for (var side = 0; side <= 6; side++)
                for (var quad : model.getQuads(null, side == 6 ? null : Direction.from3DDataValue(side), RandomSource.create(42)))
                    face(mc, stack, model, pose, quad, faces);

        if (faces.isEmpty() || faces.size() > MOST)
            return flat(model.getParticleIcon(net.neoforged.neoforge.client.model.data.ModelData.EMPTY), -1);

        // There is no depth among them: the far ones first.
        faces.sort(Comparator.comparingDouble(Face::depth));
        var corners = new float[faces.size() * 16];
        var colors = new int[faces.size()];

        for (var i = 0; i < colors.length; i++) {
            System.arraycopy(faces.get(i).corners, 0, corners, i * 16, 16);
            colors[i] = faces.get(i).color;
        }

        return new Picture(corners, colors);
    }

    private static void face(Minecraft mc, ItemStack stack, BakedModel model, PoseStack pose, BakedQuad quad, List<Face> into) {
        var data = quad.getVertices();
        var size = data.length / 4;
        var corners = new float[16];
        var at = new Vector3f[4];
        var depth = 0F;

        for (var i = 0; i < 4; i++) {
            at[i] = pose.last().pose().transformPosition(Float.intBitsToFloat(data[i * size]), Float.intBitsToFloat(data[i * size + 1]), Float.intBitsToFloat(data[i * size + 2]), new Vector3f());
            corners[i * 4] = at[i].x;
            corners[i * 4 + 1] = at[i].y;
            corners[i * 4 + 2] = Float.intBitsToFloat(data[i * size + 4]);
            corners[i * 4 + 3] = Float.intBitsToFloat(data[i * size + 5]);
            depth += at[i].z / 4;
        }

        // Only what faces the viewer, as seen in the inventory.
        if (new Vector3f(at[1]).sub(at[0]).cross(new Vector3f(at[2]).sub(at[1])).z <= 1e-5F)
            return;

        var tint = quad.isTinted() ? mc.getItemColors().getColor(stack, quad.getTintIndex()) : -1;
        var shade = !model.usesBlockLight() ? 1 : switch (quad.getDirection()) {
            case UP -> 1F;
            case DOWN -> 0.5F;
            case NORTH, SOUTH -> 0.8F;
            default -> 0.6F;
        };
        into.add(new Face(corners, FastColor.ARGB32.color(255, (int) (FastColor.ARGB32.red(tint) * shade), (int) (FastColor.ARGB32.green(tint) * shade), (int) (FastColor.ARGB32.blue(tint) * shade)), depth));
    }

    private WireCargo() {
    }
}
