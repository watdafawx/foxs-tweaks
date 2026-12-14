package dev.watdafawx.foxstweaks.hologram.model.jar;

import java.io.IOException;

import org.joml.Matrix4f;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * One model being assembled from JSON models: the current transform, tint and the builder everything goes into.
 * Loader bakers call back into {@link #bake} for their child models.
 */
public final class BakeContext {
    private static final int MAX_DEPTH = 8;

    private final AssetSource source;
    private final ModelResolver resolver;
    private final ModelBuilder builder = new ModelBuilder();
    private Matrix4f transform = new Matrix4f();
    private int tint = 0xFFFFFF;
    /** The blockstate variant's rotation while it is uv-locked, else null. See {@link ElementBaker}. */
    private Quaternionf uvLock;
    private int depth;

    public BakeContext(AssetSource source) {
        this.source = source;
        this.resolver = new ModelResolver(source);
        // JSON models are authored inside their block.
        this.builder.blockAnchored(true);
    }

    public AssetSource source() {
        return this.source;
    }

    public ModelResolver resolver() {
        return this.resolver;
    }

    public ModelBuilder builder() {
        return this.builder;
    }

    /** RGB applied to faces with a tint index (grass, leaves): the colour is code in the game, so it is chosen. */
    public int tint() {
        return this.tint;
    }

    public void tint(int rgb) {
        this.tint = rgb & 0xFFFFFF;
    }

    /** Adds the model's geometry under the current transform. */
    public void bake(ResolvedModel model) throws IOException {
        if (this.depth >= MAX_DEPTH)
            throw new IOException("Models are nested too deeply: " + model.name());
        this.depth++;
        Matrix4f outer = this.transform;
        try {
            String loader = model.loader();
            if (model.geometry() != null && model.geometry().has("transform")
                    && !"neoforge:separate_transforms".equals(loader) && !"forge:separate_transforms".equals(loader)) {
                Matrix4f root = RootTransform.parse(model.geometry().get("transform"));
                // ObjModel applies its root in model-state (block-centred) coordinates.
                if ("neoforge:obj".equals(loader) || "forge:obj".equals(loader))
                    root = new Matrix4f().translate(.5F, .5F, .5F).mul(root).translate(-.5F, -.5F, -.5F);
                this.transform = new Matrix4f(outer).mul(root);
            }
            if (loader != null) {
                LoaderBaker baker = LoaderBakers.find(loader);
                if (baker != null)
                    baker.bake(model, this);
                else
                    this.builder.warn("Unsupported model loader " + loader);
            } else if (model.elements() != null) {
                ElementBaker.bake(model, this);
            }
        } finally {
            this.transform = outer;
            this.depth--;
        }
    }

    /** {@link #bake(ResolvedModel)} with {@code local} applied inside the current transform (block units). */
    public void bake(ResolvedModel model, Matrix4f local) throws IOException {
        Matrix4f outer = this.transform;
        this.transform = new Matrix4f(outer).mul(local);
        try {
            bake(model);
        } finally {
            this.transform = outer;
        }
    }

    /**
     * A blockstate variant: {@code x} then {@code y} degrees (multiples of 90) about the block's centre, as vanilla's
     * {@code BlockModelRotation} ({@code rotateYXZ(-y, -x, 0)}). With {@code uvlock} the textures stay put in the
     * world while the shape turns.
     */
    public void bakeVariant(ResolvedModel model, int x, int y, boolean uvlock) throws IOException {
        bakeVariant(model, x, y, uvlock, null);
    }

    /** {@link #bakeVariant(ResolvedModel, int, int, boolean)} moved by {@code placement} (block units), or not if null. */
    public void bakeVariant(ResolvedModel model, int x, int y, boolean uvlock, Matrix4f placement) throws IOException {
        boolean turned = x % 360 != 0 || y % 360 != 0;
        Quaternionf rotation = new Quaternionf().rotateYXZ((float) Math.toRadians(-y), (float) Math.toRadians(-x), 0.0F);
        Matrix4f local = placement == null ? new Matrix4f() : new Matrix4f(placement);
        if (turned)
            local.translate(0.5F, 0.5F, 0.5F).rotate(rotation).translate(-0.5F, -0.5F, -0.5F);
        Quaternionf outer = this.uvLock;
        this.uvLock = uvlock && turned ? rotation : null;
        try {
            bake(model, local);
        } finally {
            this.uvLock = outer;
        }
    }

    /** The rotation faces lock their UVs against, or null. */
    public Quaternionf uvLock() {
        return this.uvLock;
    }

    /**
     * The builder index of the texture a face refers to ({@code #side} or an id), or -1 with a warning when it
     * cannot be found.
     */
    public int texture(ResolvedModel model, String reference) throws IOException {
        AssetId id = model.texture(reference);
        if (id == null) {
            this.builder.warn("Unset texture " + reference + " in " + model.name());
            return -1;
        }
        return texture(id);
    }

    /** The builder index of {@code textures/<id>.png}, or -1 with a warning when it is missing. */
    public int texture(AssetId id) throws IOException {
        String path = "textures/" + id.path() + ".png";
        byte[] png = this.source.read(id.namespace(), path);
        if (png == null) {
            this.builder.warn("Missing texture " + id + " (does it belong to another mod?)");
            return -1;
        }
        return this.builder.texture(id.toString(), png, this.source.read(id.namespace(), path + ".mcmeta"));
    }

    /**
     * Adds a quad in block space (0..1 is the block), counter-clockwise from the front, under the current
     * transform. See {@link ModelBuilder#quad}.
     */
    public void quad(float[] pos, float[] uv, int texture, int argb, boolean doubleSided, boolean emissive) {
        quad(pos, uv, texture, argb, doubleSided, emissive, null);
    }

    /** OBJ may supply a separate normal for each corner. */
    public void quad(float[] pos, float[] uv, int texture, int argb, boolean doubleSided, boolean emissive,
                     float[] normals) {
        float[] p = new float[12];
        float[] t = new float[8];
        float[] n = normals == null ? null : new float[12];
        Matrix3f normalTransform = normals == null ? null : this.transform.normal(new Matrix3f());
        // A mirroring transform turns the quad inside out; walk the corners the other way round.
        boolean mirrored = this.transform.determinant3x3() < 0.0F;
        Vector3f v = new Vector3f();
        for (int i = 0; i < 4; i++) {
            int from = mirrored ? (4 - i) % 4 : i;
            this.transform.transformPosition(v.set(pos[from * 3], pos[from * 3 + 1], pos[from * 3 + 2]));
            p[i * 3] = v.x;
            p[i * 3 + 1] = v.y;
            p[i * 3 + 2] = v.z;
            t[i * 2] = uv[from * 2];
            t[i * 2 + 1] = uv[from * 2 + 1];
            if (n != null) {
                normalTransform.transform(v.set(normals[from * 3], normals[from * 3 + 1], normals[from * 3 + 2])).normalize();
                n[i * 3] = v.x;
                n[i * 3 + 1] = v.y;
                n[i * 3 + 2] = v.z;
            }
        }
        this.builder.quad(this.builder.root(), p, t, texture, argb, doubleSided, emissive, n);
    }
}
