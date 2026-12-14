package dev.watdafawx.foxstweaks.client;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.platform.NativeImage;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.client.asset.HologramAssets;
import dev.watdafawx.foxstweaks.hologram.HologramCrop;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramModelSettings;
import dev.watdafawx.foxstweaks.hologram.model.ModelData;
import dev.watdafawx.foxstweaks.hologram.model.ModelPose;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

import javax.annotation.Nullable;

/**
 * Draws 3D model layers. One {@link Runtime} per asset hash holds the decoded {@link ModelData}, its textures (as
 * dynamic textures) and scratch arrays, so a frame allocates nothing: every mesh is posed on the CPU
 * ({@link ModelPose}) and emitted as triangles through the layer's own buffer, which keeps tint, glow and shader
 * packs working like any other hologram content. A hologram holds a few models at most (the server caps it), so
 * the CPU cost is what the vertex caps in {@link ModelData} bound.
 */
public final class HologramModels {
    /**
     * Enough for a scene built out of many imported blocks. With fewer than are on screen, every draw would evict
     * another model and decode its textures again each frame. Bounded by pixels too, for big glb textures.
     */
    private static final int MAX_RUNTIMES = 64;
    private static final long MAX_TEXTURE_PIXELS = 64L * 1024 * 1024;
    private static final int FULL_BRIGHT = 0xF000F0;
    private static final Map<String, Runtime> RUNTIMES = new LinkedHashMap<>(16, 0.75F, true);
    private static final HologramCropClipper CROP_CLIPPER = new HologramCropClipper();
    private static final org.joml.Vector3f TMP_POS = new org.joml.Vector3f();
    private static final org.joml.Vector3f TMP_NRM = new org.joml.Vector3f();
    private static final Matrix4f TMP_MV = new Matrix4f();
    private static ResourceLocation white;
    private static int counter;

    /** Dev check only: triangles emitted by the last model drawn, and its posed bounds' height. */
    public static volatile int lastTriangles;
    public static volatile int lastLayerTexture = -1;

    private HologramModels() {
    }

    private record CompiledVbo(RenderType type, VertexBuffer vbo) {
    }

    private static final class Runtime {
        final ModelData model;
        final ModelPose pose;
        final List<DynamicTexture> textures = new ArrayList<>();
        final List<ResourceLocation> locations = new ArrayList<>();
        /** Per texture: has any pixel that is not (nearly) opaque. */
        final List<Boolean> hasAlpha = new ArrayList<>();
        /** Per texture: the whole frame strip when animated (the GPU texture holds one frame), else null. */
        final List<NativeImage> strips = new ArrayList<>();
        final int[] shownFrame;
        long pixels;
        /** Scratch per mesh (identity: a prim is one object). */
        final Map<ModelData.Prim, float[][]> scratch = new IdentityHashMap<>();
        /** Cached RenderType per prim (avoids memoize lookup every frame for animated models). */
        final Map<ModelData.Prim, RenderType> primTypes = new IdentityHashMap<>();
        /** Rest-pose bounds {minX, minY, minZ, maxX, maxY, maxZ}. */
        final float[] bounds;
        /**
         * A block-sized model is emitted every frame like the block it stands for: the compiled buffers below keep
         * normals in model space, so a turned block would be shaded differently from the block layer it replaced.
         */
        final boolean alwaysImmediate;
        int lastAnim = Integer.MIN_VALUE;
        double lastTime = Double.NaN;
        /** Compiled GPU VBOs for static / rest-pose / paused draws (one draw call per RenderType). */
        final List<CompiledVbo> vbos = new ArrayList<>();
        int vboLight = Integer.MIN_VALUE;
        int vboAnim = Integer.MIN_VALUE;
        double vboTime = Double.NaN;
        int vboTriangles;

        Runtime(String hash, ModelData model) {
            this.model = model;
            this.pose = new ModelPose(model);
            this.bounds = this.pose.bounds(-1, 0.0);
            this.alwaysImmediate = model.blockAnchored && model.triangleCount() <= 2048;
            int n = ++counter;
            this.shownFrame = new int[model.textures.size()];
            for (int i = 0; i < model.textures.size(); i++) {
                ModelData.Texture source = model.textures.get(i);
                NativeImage image = null;
                NativeImage strip = null;
                try {
                    image = NativeImage.read(new ByteArrayInputStream(source.png));
                    boolean translucent = false;
                    scan:
                    for (int y = 0; y < image.getHeight(); y++)
                        for (int x = 0; x < image.getWidth(); x++)
                            if ((image.getPixelRGBA(x, y) >>> 24) < 250) {
                                translucent = true;
                                break scan;
                            }
                    DynamicTexture tex;
                    if (source.frames > 1) {
                        tex = new DynamicTexture(image.getWidth(), source.frameHeight(), false);
                        strip = image;
                        showFrame(tex, strip, source.frameHeight(), 0);
                    } else {
                        tex = new DynamicTexture(image);
                    }
                    this.pixels += (long) image.getWidth() * image.getHeight();
                    this.hasAlpha.add(translucent);
                    ResourceLocation loc = ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "model/" + n + "/" + i);
                    Minecraft.getInstance().getTextureManager().register(loc, tex);
                    this.textures.add(tex);
                    this.locations.add(loc);
                    this.strips.add(strip);
                    // The texture (still) or the strip list (animated) owns the pixels now.
                    image = null;
                } catch (IOException | RuntimeException e) {
                    if (image != null)
                        image.close();
                    this.strips.add(null);
                    this.hasAlpha.add(false);
                    this.textures.add(null);
                    this.locations.add(null);
                }
            }
            for (ModelData.Node node : model.nodes) {
                for (ModelData.Prim p : node.prims) {
                    this.scratch.put(p, new float[][] { new float[p.pos.length], new float[p.nrm.length] });
                    ResourceLocation tex = p.texture >= 0 && p.texture < this.locations.size() ? this.locations.get(p.texture) : null;
                    if (tex == null)
                        tex = white();
                    this.primTypes.put(p, renderType(this, p, tex));
                }
            }
        }

        /**
         * Puts the current frame of every animated texture on the GPU. The clock is the world's, not the layer's:
         * layers sharing a model share the texture, and vanilla animates block textures the same way.
         */
        void animate(long tick) {
            for (int i = 0; i < this.strips.size(); i++) {
                NativeImage strip = this.strips.get(i);
                if (strip == null)
                    continue;
                ModelData.Texture source = this.model.textures.get(i);
                int frame = source.frameAt(tick);
                if (frame == this.shownFrame[i])
                    continue;
                showFrame(this.textures.get(i), strip, source.frameHeight(), frame);
                this.shownFrame[i] = frame;
            }
        }

        void closeVbos() {
            for (CompiledVbo cb : this.vbos) {
                try {
                    cb.vbo.close();
                } catch (Throwable ignored) {
                }
            }
            this.vbos.clear();
            this.vboLight = Integer.MIN_VALUE;
        }

        void rebuildVbos(int light) {
            closeVbos();
            Map<RenderType, List<ModelData.Prim>> byType = new LinkedHashMap<>();
            for (int n = 0; n < this.model.nodes.size(); n++) {
                for (ModelData.Prim p : this.model.nodes.get(n).prims) {
                    ResourceLocation tex = p.texture >= 0 && p.texture < this.locations.size()
                            ? this.locations.get(p.texture) : null;
                    if (tex == null)
                        tex = white();
                    RenderType type = renderType(this, p, tex);
                    byType.computeIfAbsent(type, k -> new ArrayList<>()).add(p);
                }
            }
            int triangles = 0;
            for (var entry : byType.entrySet()) {
                RenderType type = entry.getKey();
                List<ModelData.Prim> prims = entry.getValue();
                int estVerts = 0;
                for (ModelData.Prim p : prims)
                    estVerts += (p.idx.length / 3) * 4;
                int cap = Math.max(256, estVerts * type.format().getVertexSize());
                try (ByteBufferBuilder bb = new ByteBufferBuilder(cap)) {
                    BufferBuilder buf = new BufferBuilder(bb, type.mode(), type.format());
                    for (ModelData.Prim p : prims) {
                        float[][] s = this.scratch.get(p);
                        float[] pos = s[0], nrm = s[1];
                        int cr = to255(p.cr), cg = to255(p.cg), cb = to255(p.cb), ca = to255(p.ca);
                        int lit = p.emissive ? FULL_BRIGHT : light;
                        for (int t = 0; t + 2 < p.idx.length; t += 3) {
                            int a = p.idx[t], b = p.idx[t + 1], c = p.idx[t + 2];
                            emitLocal(buf, pos, nrm, p.uv, a, cr, cg, cb, ca, lit);
                            emitLocal(buf, pos, nrm, p.uv, b, cr, cg, cb, ca, lit);
                            emitLocal(buf, pos, nrm, p.uv, c, cr, cg, cb, ca, lit);
                            emitLocal(buf, pos, nrm, p.uv, c, cr, cg, cb, ca, lit);
                            triangles++;
                        }
                    }
                    MeshData mesh = buf.build();
                    if (mesh != null) {
                        VertexBuffer vbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
                        vbo.bind();
                        vbo.upload(mesh);
                        VertexBuffer.unbind();
                        this.vbos.add(new CompiledVbo(type, vbo));
                    }
                }
            }
            this.vboLight = light;
            this.vboAnim = this.lastAnim;
            this.vboTime = this.lastTime;
            this.vboTriangles = triangles;
        }

        void release() {
            closeVbos();
            for (NativeImage strip : this.strips)
                if (strip != null)
                    strip.close();
            this.strips.clear();
            var manager = Minecraft.getInstance().getTextureManager();
            for (ResourceLocation loc : this.locations)
                if (loc != null)
                    manager.release(loc);
        }
    }

    /** The model's rest-pose height in blocks, 1 while it loads. Used for gradients and reach hints. */
    public static float nativeHeight(String hash) {
        Runtime r = RUNTIMES.get(hash);
        return r == null ? 1.0F : Math.max(0.001F, r.bounds[4] - r.bounds[1]);
    }

    /** Whether the loaded model of {@code hash} sits in block space (a frozen or imported block). */
    static boolean isBlockModel(String hash) {
        Runtime r = RUNTIMES.get(hash);
        return r != null && r.model.blockAnchored;
    }

    /** Scaled local bounds {minX, minY, minZ, maxX, maxY, maxZ} of a MODEL layer in layer space, or null while loading. */
    @Nullable
    static float[] scaledBounds(HologramLayer layer) {
        Runtime r = RUNTIMES.get(layer.id());
        if (r == null)
            return null;
        float[] b = r.bounds;
        float h = layer.model().height();
        float k = scale(r, h);
        if (r.model.blockAnchored)
            return new float[] { (b[0] - 0.5F) * k, b[1] * k, (b[2] - 0.5F) * k,
                    (b[3] - 0.5F) * k, b[4] * k, (b[5] - 0.5F) * k };
        float hw = Math.max(0.05F, (b[3] - b[0]) * 0.5F * k);
        float hh = Math.max(0.05F, (b[4] - b[1]) * k);
        float hd = Math.max(0.05F, (b[5] - b[2]) * 0.5F * k);
        return new float[] { -hw, 0.0F, -hd, hw, hh, hd };
    }

    /** How much a layer asking for {@code height} blocks (0 = own size) enlarges the model. */
    private static float scale(Runtime r, float height) {
        if (height <= 0.0F)
            return 1.0F;
        // A block's height setting counts blocks, so that a slab stays half as tall as a cube.
        return r.model.blockAnchored ? height : height / Math.max(0.001F, r.bounds[4] - r.bounds[1]);
    }

    private static ModelData lookup(String hash) {
        if (dev.watdafawx.foxstweaks.hologram.HologramNetwork.isExternalUrl(hash))
            return dev.watdafawx.foxstweaks.client.asset.HologramUrlModels.model(hash);
        return HologramAssets.model(hash);
    }

    /** Names of the animations of a loaded model, empty while it loads. */
    public static List<String> animations(String hash) {
        ModelData m = lookup(hash);
        List<String> out = new ArrayList<>();
        if (m != null)
            for (ModelData.Animation a : m.animations)
                out.add(a.name);
        return out;
    }

    /** Length in seconds of the named animation of {@code hash}, 0 when unknown. */
    public static float animationLength(String hash, String name) {
        ModelData m = lookup(hash);
        if (m == null)
            return 0.0F;
        int i = m.animationIndex(name);
        return i < 0 ? 0.0F : m.animations.get(i).length;
    }

    public static void clear() {
        for (Runtime r : RUNTIMES.values())
            r.release();
        RUNTIMES.clear();
        HologramModelThumbs.clear();
        dev.watdafawx.foxstweaks.client.asset.HologramUrlModels.clear();
        if (white != null) {
            Minecraft.getInstance().getTextureManager().release(white);
            white = null;
        }
    }

    /**
     * Draws {@code hash} at rest pose, centered at origin and normalized so its largest dimension is ~1.1 units.
     * Used by {@link HologramModelThumbs} to bake 96x96 offscreen thumbnails for the Asset Library.
     */
    static boolean drawForThumbnail(PoseStack pose, MultiBufferSource out, String hash) {
        Runtime r = runtime(hash);
        if (r == null)
            return false;
        if (r.lastAnim != -1 || r.lastTime != 0.0) {
            r.pose.evaluate(-1, 0.0);
            for (int n = 0; n < r.model.nodes.size(); n++) {
                for (ModelData.Prim p : r.model.nodes.get(n).prims) {
                    float[][] s = r.scratch.get(p);
                    r.pose.pose(n, p, s[0], s[1]);
                }
            }
            r.lastAnim = -1;
            r.lastTime = 0.0;
        }
        float[] b = r.bounds;
        float extX = Math.max(0.001F, b[3] - b[0]);
        float extY = Math.max(0.001F, b[4] - b[1]);
        float extZ = Math.max(0.001F, b[5] - b[2]);
        float maxExt = Math.max(extX, Math.max(extY, extZ));
        float k = 1.1F / maxExt;

        pose.pushPose();
        pose.scale(k, k, k);
        pose.translate(-(b[0] + b[3]) * 0.5F, -(b[1] + b[4]) * 0.5F, -(b[2] + b[5]) * 0.5F);
        PoseStack.Pose last = pose.last();
        int light = FULL_BRIGHT;
        for (int n = 0; n < r.model.nodes.size(); n++) {
            for (ModelData.Prim p : r.model.nodes.get(n).prims) {
                float[][] s = r.scratch.get(p);
                RenderType type = r.primTypes.get(p);
                if (type == null) {
                    ResourceLocation tex = p.texture >= 0 && p.texture < r.locations.size() ? r.locations.get(p.texture) : null;
                    type = renderType(r, p, tex == null ? white() : tex);
                    r.primTypes.put(p, type);
                }
                VertexConsumer vc = out.getBuffer(type);
                int cr = to255(p.cr), cg = to255(p.cg), cb = to255(p.cb), ca = to255(p.ca);
                float[] pos = s[0], nrm = s[1];
                for (int t = 0; t + 2 < p.idx.length; t += 3) {
                    int a = p.idx[t], bb = p.idx[t + 1], c = p.idx[t + 2];
                    vertex(vc, last, pos, nrm, p.uv, a, cr, cg, cb, ca, light);
                    vertex(vc, last, pos, nrm, p.uv, bb, cr, cg, cb, ca, light);
                    vertex(vc, last, pos, nrm, p.uv, c, cr, cg, cb, ca, light);
                    vertex(vc, last, pos, nrm, p.uv, c, cr, cg, cb, ca, light);
                }
            }
        }
        pose.popPose();
        return true;
    }

    private static Runtime runtime(String hash) {
        Runtime r = RUNTIMES.get(hash);
        if (r == null) {
            ModelData m = lookup(hash);
            if (m == null)
                return null;
            r = new Runtime(hash, m);
            trim(r.pixels);
            RUNTIMES.put(hash, r);
        }
        var level = Minecraft.getInstance().level;
        r.animate(level == null ? System.currentTimeMillis() / 50L : level.getGameTime());
        return r;
    }

    /** Frees the least recently drawn models until one holding {@code incoming} texture pixels fits. */
    private static void trim(long incoming) {
        long pixels = incoming;
        for (Runtime r : RUNTIMES.values())
            pixels += r.pixels;
        var it = RUNTIMES.values().iterator();
        while (it.hasNext() && (RUNTIMES.size() >= MAX_RUNTIMES || pixels > MAX_TEXTURE_PIXELS)) {
            Runtime eldest = it.next();
            pixels -= eldest.pixels;
            eldest.release();
            it.remove();
        }
    }

    private static void showFrame(DynamicTexture texture, NativeImage strip, int height, int frame) {
        NativeImage target = texture.getPixels();
        if (target == null)
            return;
        strip.copyRect(target, 0, frame * height, 0, 0, target.getWidth(), height, false, false);
        texture.upload();
    }

    private static ResourceLocation white() {
        if (white == null) {
            NativeImage image = new NativeImage(1, 1, false);
            image.setPixelRGBA(0, 0, 0xFFFFFFFF);
            white = ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "model/white");
            Minecraft.getInstance().getTextureManager().register(white, new DynamicTexture(image));
        }
        return white;
    }

    /**
     * Draws the layer's model at the current pose, bottom-centred on the origin and scaled so its rest-pose height
     * is the layer's {@code height} setting (0 keeps its own size). While the asset loads, a faint box marks the spot.
     */
    public static void draw(PoseStack pose, MultiBufferSource out, HologramLayer layer, int light, double clock) {
        draw(pose, out, layer, light, clock, false);
    }

    /**
     * Same as {@link #draw(PoseStack, MultiBufferSource, HologramLayer, int, double)}, optionally auto-selecting a
     * walk/run/move animation when {@code autoWalk} is true and no explicit animation is chosen on the layer.
     */
    public static void draw(PoseStack pose, MultiBufferSource out, HologramLayer layer, int light, double clock,
                            boolean autoWalk) {
        draw(pose, out, layer, light, clock, autoWalk, null, null, 1.0F, 1.0F, 1.0F);
    }

    /**
     * Draws the layer's model; when {@code view} and {@code projection} are provided and the pose is static or
     * unchanged (e.g. rest-pose / paused high-poly models), renders via compiled GPU {@link VertexBuffer}s in one
     * draw call per render type instead of submitting every triangle on the CPU each frame.
     */
    public static void draw(PoseStack pose, MultiBufferSource out, HologramLayer layer, int light, double clock,
                            boolean autoWalk, @Nullable Matrix4f view, @Nullable Matrix4f projection,
                            float tintR, float tintG, float tintB) {
        draw(pose, out, layer, layer.model(), light, clock, autoWalk, view, projection, tintR, tintG, tintB);
    }

    static void draw(PoseStack pose, MultiBufferSource out, HologramLayer layer, HologramModelSettings settings,
                     int light, double clock, boolean autoWalk, @Nullable Matrix4f view, @Nullable Matrix4f projection,
                     float tintR, float tintG, float tintB) {
        Runtime r = runtime(layer.id());
        if (r == null) {
            float h = settings.height() > 0.0F ? settings.height() : 1.0F;
            LevelRenderer.renderLineBox(pose, out.getBuffer(RenderType.lines()),
                    -h * 0.3, 0.0, -h * 0.3, h * 0.3, h, h * 0.3, 0.55F, 0.85F, 1.0F, 0.6F);
            lastTriangles = 0;
            return;
        }

        int anim = r.model.animationIndex(settings.animation());
        if (anim < 0 && autoWalk && !r.model.animations.isEmpty())
            anim = findWalkAnimation(r.model);
        double time = 0.0;
        if (anim >= 0)
            time = settings.time(clock, r.model.animations.get(anim).length);
        boolean dirtyPose = anim != r.lastAnim || time != r.lastTime;
        if (dirtyPose) {
            r.pose.evaluate(anim, time);
            for (int n = 0; n < r.model.nodes.size(); n++) {
                for (ModelData.Prim p : r.model.nodes.get(n).prims) {
                    float[][] s = r.scratch.get(p);
                    r.pose.pose(n, p, s[0], s[1]);
                }
            }
            r.lastAnim = anim;
            r.lastTime = time;
        }

        HologramCrop crop = layer.crop();
        boolean cropped = crop.isActive();
        if (cropped && crop.isEmpty()) {
            lastTriangles = 0;
            return;
        }

        float[] b = r.bounds;
        float k = scale(r, settings.height());
        pose.pushPose();
        pose.scale(k, k, k);
        if (r.model.blockAnchored)
            pose.translate(-0.5F, 0.0F, -0.5F);
        else
            pose.translate(-(b[0] + b[3]) * 0.5F, -b[1], -(b[2] + b[5]) * 0.5F);

        if (!cropped && !r.alwaysImmediate && view != null && projection != null && (anim < 0 || !dirtyPose)) {
            if (r.vbos.isEmpty() || r.vboLight != light || r.vboAnim != r.lastAnim || r.vboTime != r.lastTime)
                r.rebuildVbos(light);
            Matrix4f mv = TMP_MV.set(view).mul(pose.last().pose());
            for (int i = 0; i < r.vbos.size(); i++) {
                CompiledVbo cb = r.vbos.get(i);
                if (HologramSplit.active() && !HologramSplit.isEarly(cb.type)) {
                    HologramSplit.queue(cb.vbo, cb.type, mv, tintR, tintG, tintB, false);
                    continue;
                }
                cb.type.setupRenderState();
                ShaderInstance shader = RenderSystem.getShader();
                try {
                    if (shader != null) {
                        RenderSystem.setShaderColor(tintR, tintG, tintB, 1.0F);
                        cb.vbo.bind();
                        cb.vbo.drawWithShader(mv, projection, shader);
                        VertexBuffer.unbind();
                    }
                } finally {
                    RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
                    cb.type.clearRenderState();
                }
            }
            lastTriangles = r.vboTriangles;
            pose.popPose();
            return;
        }

        PoseStack.Pose last = pose.last();
        if (cropped) {
            // A block model is cropped against its block, as a block layer is, not against a slab's own half height.
            if (r.model.blockAnchored)
                CROP_CLIPPER.configure(crop, Math.min(0.0F, b[0]), Math.min(0.0F, b[1]), Math.min(0.0F, b[2]),
                        Math.max(1.0F, b[3]), Math.max(1.0F, b[4]), Math.max(1.0F, b[5]), false);
            else
                CROP_CLIPPER.configure(crop, b[0], b[1], b[2], b[3], b[4], b[5], false);
        }

        int triangles = 0;
        for (int n = 0; n < r.model.nodes.size(); n++) {
            for (ModelData.Prim p : r.model.nodes.get(n).prims) {
                float[][] s = r.scratch.get(p);
                RenderType type = r.primTypes.get(p);
                if (type == null) {
                    ResourceLocation tex = p.texture >= 0 && p.texture < r.locations.size() ? r.locations.get(p.texture) : null;
                    type = renderType(r, p, tex == null ? white() : tex);
                    r.primTypes.put(p, type);
                }
                VertexConsumer vc = out.getBuffer(type);
                int cr = to255(p.cr), cg = to255(p.cg), cb = to255(p.cb), ca = to255(p.ca);
                float[] pos = s[0], nrm = s[1];
                int lit = p.emissive ? FULL_BRIGHT : light;
                if (!cropped) {
                    for (int t = 0; t + 2 < p.idx.length; t += 3) {
                        int a = p.idx[t], bb = p.idx[t + 1], c = p.idx[t + 2];
                        vertex(vc, last, pos, nrm, p.uv, a, cr, cg, cb, ca, lit);
                        vertex(vc, last, pos, nrm, p.uv, bb, cr, cg, cb, ca, lit);
                        vertex(vc, last, pos, nrm, p.uv, c, cr, cg, cb, ca, lit);
                        vertex(vc, last, pos, nrm, p.uv, c, cr, cg, cb, ca, lit); // triangles go out as degenerate quads
                        triangles++;
                    }
                } else {
                    int lu = lit & 0xFFFF, lv = (lit >>> 16) & 0xFFFF;
                    HologramCropClipper.Poly in = CROP_CLIPPER.inputBuffer();
                    for (int t = 0; t + 2 < p.idx.length; t += 3) {
                        int a = p.idx[t], bb = p.idx[t + 1], c = p.idx[t + 2];
                        setTriVert(in, 0, pos, nrm, p.uv, a, cr, cg, cb, ca, lu, lv);
                        setTriVert(in, 1, pos, nrm, p.uv, bb, cr, cg, cb, ca, lu, lv);
                        setTriVert(in, 2, pos, nrm, p.uv, c, cr, cg, cb, ca, lu, lv);
                        HologramCropClipper.Poly clipped = CROP_CLIPPER.clip(3);
                        if (clipped.count >= 3) {
                            emitClippedModel(vc, last, clipped, lit);
                            triangles += clipped.count - 2;
                        }
                    }
                }
            }
        }
        lastTriangles = triangles;
        pose.popPose();
    }

    private static void setTriVert(HologramCropClipper.Poly in, int slot, float[] pos, float[] nrm, float[] uv, int i,
                                   int cr, int cg, int cb, int ca, int lu, int lv) {
        float x = pos[i * 3], y = pos[i * 3 + 1], z = pos[i * 3 + 2];
        in.set(slot, x, y, z, x, y, z, cr, cg, cb, ca, uv[i * 2], uv[i * 2 + 1], 0, 10, lu, lv,
                nrm[i * 3], nrm[i * 3 + 1], nrm[i * 3 + 2]);
    }

    private static void emitClippedModel(VertexConsumer vc, PoseStack.Pose pose, HologramCropClipper.Poly p, int light) {
        int n = p.count;
        if (n == 3) {
            emitClippedVert(vc, pose, p, 0, light);
            emitClippedVert(vc, pose, p, 1, light);
            emitClippedVert(vc, pose, p, 2, light);
            emitClippedVert(vc, pose, p, 2, light);
            return;
        }
        int i = 1;
        while (i + 2 < n) {
            emitClippedVert(vc, pose, p, 0, light);
            emitClippedVert(vc, pose, p, i, light);
            emitClippedVert(vc, pose, p, i + 1, light);
            emitClippedVert(vc, pose, p, i + 2, light);
            i += 2;
        }
        if (i + 1 < n) {
            emitClippedVert(vc, pose, p, 0, light);
            emitClippedVert(vc, pose, p, i, light);
            emitClippedVert(vc, pose, p, i + 1, light);
            emitClippedVert(vc, pose, p, i + 1, light);
        }
    }

    private static void emitClippedVert(VertexConsumer vc, PoseStack.Pose pose, HologramCropClipper.Poly p, int i, int light) {
        pose.pose().transformPosition(p.ox[i], p.oy[i], p.oz[i], TMP_POS);
        pose.normal().transform(p.nx[i], p.ny[i], p.nz[i], TMP_NRM);
        vc.addVertex(TMP_POS.x, TMP_POS.y, TMP_POS.z)
                .setColor(Math.round(p.r[i]), Math.round(p.g[i]), Math.round(p.b[i]), Math.round(p.a[i]))
                .setUv(p.u[i], p.v[i])
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(TMP_NRM.x, TMP_NRM.y, TMP_NRM.z);
    }

    private static void emitLocal(VertexConsumer vc, float[] pos, float[] nrm, float[] uv, int i,
                                  int r, int g, int b, int a, int light) {
        vc.addVertex(pos[i * 3], pos[i * 3 + 1], pos[i * 3 + 2])
                .setColor(r, g, b, a)
                .setUv(uv[i * 2], uv[i * 2 + 1])
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(nrm[i * 3], nrm[i * 3 + 1], nrm[i * 3 + 2]);
    }

    private static int findWalkAnimation(ModelData model) {
        String[] prefs = { "walk", "run", "move", "swim", "fly" };
        for (String key : prefs) {
            for (int i = 0; i < model.animations.size(); i++) {
                String name = model.animations.get(i).name;
                if (name != null && name.toLowerCase(java.util.Locale.ROOT).contains(key))
                    return i;
            }
        }
        return 0;
    }

    /**
     * glTF exporters often mark a whole material BLEND although its texture is fully opaque. entityTranslucent is drawn
     * by shader packs in their translucent/water pass (see-through, dithered, no depth), so only use it when the
     * texture or the vertex colour really has alpha; everything else goes through the cutout path.
     */
    private static RenderType renderType(Runtime r, ModelData.Prim p, ResourceLocation tex) {
        boolean blend = p.alphaMode == ModelData.ALPHA_BLEND
                && (p.ca < 0.99F || (p.texture >= 0 && p.texture < r.hasAlpha.size() && r.hasAlpha.get(p.texture)));
        // Block models cull their back faces in the game, translucent ones too: glass must not show its far side.
        if (blend && r.model.blockAnchored && !p.doubleSided)
            return RenderType.entityTranslucentCull(tex);
        return blend ? RenderType.entityTranslucent(tex)
                : p.doubleSided ? RenderType.entityCutoutNoCull(tex) : RenderType.entityCutout(tex);
    }

    private static int to255(float f) {
        return Math.max(0, Math.min(255, Math.round(f * 255.0F)));
    }

    private static void vertex(VertexConsumer vc, PoseStack.Pose pose, float[] pos, float[] nrm, float[] uv, int i,
                               int r, int g, int b, int a, int light) {
        vc.addVertex(pose, pos[i * 3], pos[i * 3 + 1], pos[i * 3 + 2])
                .setColor(r, g, b, a)
                .setUv(uv[i * 2], uv[i * 2 + 1])
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(pose, nrm[i * 3], nrm[i * 3 + 1], nrm[i * 3 + 2]);
    }
}
