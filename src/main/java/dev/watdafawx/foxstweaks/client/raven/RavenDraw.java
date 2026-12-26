package dev.watdafawx.foxstweaks.client.raven;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Quads and render types of the Bookshelf of the Raven.
 *
 * <p>Everything that shines uses vanilla's {@code eyes} shader, never a shader of our own: Iris hands that one to the pack's
 * {@code gbuffers_spidereyes}, which writes the colour as it is (no sun, no torch tint). {@code entityTranslucentEmissive} is not
 * an option: packs wash it out to white (see hologram-text.md).
 */
final class RavenDraw {
    static final ResourceLocation SHEET = ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "textures/entity/raven_shelf.png");
    static final ResourceLocation RUNES = ResourceLocation.withDefaultNamespace("textures/font/ascii_sga.png");
    static final ResourceLocation LETTERS = ResourceLocation.withDefaultNamespace("textures/font/ascii.png");
    static final float TEX = 128F;

    /** Lit by the world, like any block. */
    static final RenderType SOLID = RenderType.entityCutoutNoCull(SHEET);

    private RavenDraw() {
    }

    /** {@code RenderStateShard}'s fields are protected; a subclass may read them. */
    private static final class Types extends RenderStateShard {
        private Types() {
            super("", () -> {
            }, () -> {
            });
        }

        static RenderType make(String name, ResourceLocation texture, TransparencyStateShard blend, boolean depthWrite, boolean sort) {
            return RenderType.create("foxstweaks_raven_" + name, DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 65536, false, sort,
                    RenderType.CompositeState.builder()
                            .setShaderState(RENDERTYPE_EYES_SHADER)
                            .setTextureState(new TextureStateShard(texture, false, false))
                            .setTransparencyState(blend)
                            .setCullState(NO_CULL)
                            .setWriteMaskState(depthWrite ? COLOR_DEPTH_WRITE : COLOR_WRITE)
                            .createCompositeState(false));
        }

        static final RenderType GLOW = make("glow", SHEET, LIGHTNING_TRANSPARENCY, false, false);
        static final RenderType RUNE = make("rune", RUNES, LIGHTNING_TRANSPARENCY, false, false);
        static final RenderType LETTER = make("letter", LETTERS, LIGHTNING_TRANSPARENCY, false, false);
        static final RenderType LIT = make("lit", SHEET, NO_TRANSPARENCY, true, false);
        static final RenderType HALL = make("hall", net.minecraft.world.inventory.InventoryMenu.BLOCK_ATLAS, NO_TRANSPARENCY, true, false);
        static final RenderType VEIL = make("veil", SHEET, TRANSLUCENT_TRANSPARENCY, false, false);
    }

    /** Adds light: glows, trails, stars. */
    static RenderType glow() {
        return Types.GLOW;
    }

    static RenderType runes() {
        return Types.RUNE;
    }

    static RenderType letters() {
        return Types.LETTER;
    }

    /** Opaque and self-lit: the eye, which must look the same at noon and at midnight. */
    static RenderType lit() {
        return Types.LIT;
    }

    /** Blocks of the library, from the game's own atlas. */
    static RenderType hall() {
        return Types.HALL;
    }

    /** Self-lit and see-through. */
    static RenderType veil() {
        return Types.VEIL;
    }

    static int argb(float a, int rgb) {
        return Mth.clamp((int) (a * 255F), 0, 255) << 24 | rgb & 0xFFFFFF;
    }

    static int scale(int rgb, float f) {
        int r = Mth.clamp((int) ((rgb >> 16 & 255) * f), 0, 255);
        int g = Mth.clamp((int) ((rgb >> 8 & 255) * f), 0, 255);
        int b = Mth.clamp((int) ((rgb & 255) * f), 0, 255);
        return r << 16 | g << 8 | b;
    }

    static int mix(int a, int b, float t) {
        t = Mth.clamp(t, 0F, 1F);
        int r = (int) Mth.lerp(t, a >> 16 & 255, b >> 16 & 255);
        int g = (int) Mth.lerp(t, a >> 8 & 255, b >> 8 & 255);
        int bl = (int) Mth.lerp(t, a & 255, b & 255);
        return r << 16 | g << 8 | bl;
    }

    /** A repeatable random number in [0,1) for two integers. */
    static float hash(int a, int b) {
        int h = a * 0x27d4eb2d + b * 0x165667b1;
        h ^= h >>> 15;
        h *= 0x85ebca6b;
        h ^= h >>> 13;
        h *= 0xc2b2ae35;
        h ^= h >>> 16;
        return (h & 0xFFFFFF) / (float) 0x1000000;
    }

    static float smooth(float t) {
        t = Mth.clamp(t, 0F, 1F);
        return t * t * (3 - 2 * t);
    }

    static void vertex(VertexConsumer vc, PoseStack.Pose pose, float x, float y, float z, float u, float v, int color, int light, float nx, float ny, float nz) {
        vc.addVertex(pose, x, y, z).setColor(color).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
    }

    /** A flat quad of four corners with texel coordinates (u0,v0)-(u1,v1) of the sheet. */
    static void quad(VertexConsumer vc, PoseStack.Pose pose, Vector3f a, Vector3f b, Vector3f c, Vector3f d, float u0, float v0, float u1, float v1,
                     float tex, int color, int light) {
        float ax = b.x - a.x, ay = b.y - a.y, az = b.z - a.z, bx = d.x - a.x, by = d.y - a.y, bz = d.z - a.z;
        float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
        float len = Mth.sqrt(nx * nx + ny * ny + nz * nz);
        if (len > 1.0E-9F) {
            nx /= len;
            ny /= len;
            nz /= len;
        } else {
            ny = 1;
        }
        vertex(vc, pose, a.x, a.y, a.z, u0 / tex, v0 / tex, color, light, nx, ny, nz);
        vertex(vc, pose, b.x, b.y, b.z, u1 / tex, v0 / tex, color, light, nx, ny, nz);
        vertex(vc, pose, c.x, c.y, c.z, u1 / tex, v1 / tex, color, light, nx, ny, nz);
        vertex(vc, pose, d.x, d.y, d.z, u0 / tex, v1 / tex, color, light, nx, ny, nz);
    }

    /** Plain colour: the sheet's white corner. */
    static void flat(VertexConsumer vc, PoseStack.Pose pose, Vector3f a, Vector3f b, Vector3f c, Vector3f d, int color, int light) {
        quad(vc, pose, a, b, c, d, 2, 2, 5, 5, TEX, color, light);
    }

    /** A camera-facing quad. {@code right}/{@code up} are the camera's axes in the pose's space. */
    static void sprite(VertexConsumer vc, PoseStack.Pose pose, float x, float y, float z, Vector3f right, Vector3f up, float w, float h, float roll,
                       float u0, float v0, float u1, float v1, float tex, int color) {
        float cos = Mth.cos(roll), sin = Mth.sin(roll);
        float rx = (right.x * cos + up.x * sin) * w, ry = (right.y * cos + up.y * sin) * w, rz = (right.z * cos + up.z * sin) * w;
        float ux = (up.x * cos - right.x * sin) * h, uy = (up.y * cos - right.y * sin) * h, uz = (up.z * cos - right.z * sin) * h;
        int light = LightTexture.FULL_BRIGHT;
        vertex(vc, pose, x - rx + ux, y - ry + uy, z - rz + uz, u0 / tex, v0 / tex, color, light, 0, 1, 0);
        vertex(vc, pose, x + rx + ux, y + ry + uy, z + rz + uz, u1 / tex, v0 / tex, color, light, 0, 1, 0);
        vertex(vc, pose, x + rx - ux, y + ry - uy, z + rz - uz, u1 / tex, v1 / tex, color, light, 0, 1, 0);
        vertex(vc, pose, x - rx - ux, y - ry - uy, z - rz - uz, u0 / tex, v1 / tex, color, light, 0, 1, 0);
    }

    /** The soft round light of the sheet. */
    static void halo(VertexConsumer glow, PoseStack.Pose pose, float x, float y, float z, Vector3f right, Vector3f up, float size, int color) {
        sprite(glow, pose, x, y, z, right, up, size, size, 0, 0, 64, 32, 96, TEX, color);
    }

    static void star(VertexConsumer glow, PoseStack.Pose pose, float x, float y, float z, Vector3f right, Vector3f up, float size, float roll, int color) {
        sprite(glow, pose, x, y, z, right, up, size, size, roll, 64, 64, 80, 80, TEX, color);
    }

    /** A lower-case letter a-z (0-25) from one of the two vanilla ASCII font sheets, 8x8 texels in 128. */
    static void letter(VertexConsumer vc, PoseStack.Pose pose, int index, float x, float y, float z, Vector3f right, Vector3f up, float size, float roll, int color) {
        int c = 'a' + Math.floorMod(index, 26);
        float u = c % 16 * 8, v = c / 16 * 8;
        sprite(vc, pose, x, y, z, right, up, size, size, roll, u, v, u + 8, v + 8, TEX, color);
    }

    /** A soft-edged ribbon segment from a to b that faces the camera. */
    static void ribbon(VertexConsumer glow, PoseStack.Pose pose, Vec3 a, Vec3 b, Vec3 camera, float wa, float wb, int ca, int cb) {
        var dir = b.subtract(a);
        var side = dir.cross(a.subtract(camera));
        double len = side.length();
        if (len < 1.0E-6)
            return;

        side = side.scale(1 / len);
        float sx = (float) side.x, sy = (float) side.y, sz = (float) side.z;
        float ax = (float) a.x, ay = (float) a.y, az = (float) a.z, bx = (float) b.x, by = (float) b.y, bz = (float) b.z;
        int light = LightTexture.FULL_BRIGHT;
        float u0 = 32 / TEX, u1 = 40 / TEX, v = 80 / TEX;
        vertex(glow, pose, ax - sx * wa, ay - sy * wa, az - sz * wa, u0, v, ca, light, 0, 1, 0);
        vertex(glow, pose, ax + sx * wa, ay + sy * wa, az + sz * wa, u1, v, ca, light, 0, 1, 0);
        vertex(glow, pose, bx + sx * wb, by + sy * wb, bz + sz * wb, u1, v, cb, light, 0, 1, 0);
        vertex(glow, pose, bx - sx * wb, by - sy * wb, bz - sz * wb, u0, v, cb, light, 0, 1, 0);
    }

    static Vector3f v(double x, double y, double z) {
        return new Vector3f((float) x, (float) y, (float) z);
    }

    static Vector3f v(Vec3 p) {
        return new Vector3f((float) p.x, (float) p.y, (float) p.z);
    }

    /** Applies the inverse of the pose's rotation so camera axes can be used inside it. */
    static Vector3f into(Matrix4f inverse, Vector3f world) {
        return inverse.transformDirection(new Vector3f(world));
    }
}
