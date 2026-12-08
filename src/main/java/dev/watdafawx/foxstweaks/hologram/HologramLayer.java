package dev.watdafawx.foxstweaks.hologram;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One first-class content layer inside a hologram: a block, an entity, or a particle emitter.
 *
 * <p>Every piece of content in a hologram is a {@code HologramLayer} with its own local transform,
 * animation (spin/hover), fullbright, FX list, visibility, and optional {@link HologramGroup}
 * membership ({@code groupId == ""} means independent/ungrouped).
 */
public record HologramLayer(
        Kind kind,
        String id,
        Map<String, String> props,
        CompoundTag data,
        String groupId,
        boolean visible,
        float offsetX,
        float offsetY,
        float offsetZ,
        float yaw,
        float pitch,
        float roll,
        float scale,
        float spin,
        int spinAxis,
        float hover,
        float hoverPeriod,
        boolean fullbright,
        List<HologramEffect> effects,
        float particleRate,
        float particleSpeed,
        String uid,
        /** Per-axis stretch on top of {@code scale} (1 = none): a tall smoke column, a flat wide sign. */
        float stretchX,
        float stretchY,
        float stretchZ,
        /** Copies of this part in a row (see {@link HologramRepeat}); NONE = drawn once. */
        HologramRepeat repeat,
        /** What the player called this part ("" = the automatic {@link #shortName()}). */
        String name,
        /** Locked in the editor: not pickable in the world, not moved by the handles. Saved as {@code lock}, only when set. */
        boolean locked,
        /** Optional local-space crop box (fractions 0..1 per axis). Saved as {@code crop}, only when not default. */
        HologramCrop crop
) {
    public static final int MAX_NAME = 32;

    /** The shape before part crops existed: uncropped. */
    public HologramLayer(Kind kind, String id, Map<String, String> props, CompoundTag data, String groupId,
                         boolean visible, float offsetX, float offsetY, float offsetZ, float yaw, float pitch,
                         float roll, float scale, float spin, int spinAxis, float hover, float hoverPeriod,
                         boolean fullbright, List<HologramEffect> effects, float particleRate, float particleSpeed,
                         String uid, float stretchX, float stretchY, float stretchZ, HologramRepeat repeat, String name,
                         boolean locked) {
        this(kind, id, props, data, groupId, visible, offsetX, offsetY, offsetZ, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, uid,
                stretchX, stretchY, stretchZ, repeat, name, locked, HologramCrop.NONE);
    }

    /** The shape before part locks existed: unlocked. */
    public HologramLayer(Kind kind, String id, Map<String, String> props, CompoundTag data, String groupId,
                         boolean visible, float offsetX, float offsetY, float offsetZ, float yaw, float pitch,
                         float roll, float scale, float spin, int spinAxis, float hover, float hoverPeriod,
                         boolean fullbright, List<HologramEffect> effects, float particleRate, float particleSpeed,
                         String uid, float stretchX, float stretchY, float stretchZ, HologramRepeat repeat, String name) {
        this(kind, id, props, data, groupId, visible, offsetX, offsetY, offsetZ, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, uid,
                stretchX, stretchY, stretchZ, repeat, name, false, HologramCrop.NONE);
    }

    public HologramLayer withCrop(HologramCrop crop) {
        return new HologramLayer(kind, id, props, data, groupId, visible,
                offsetX, offsetY, offsetZ, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, uid,
                stretchX, stretchY, stretchZ, repeat, name, locked, crop);
    }

    public HologramLayer withLocked(boolean locked) {
        return new HologramLayer(kind, id, props, data, groupId, visible,
                offsetX, offsetY, offsetZ, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, uid,
                stretchX, stretchY, stretchZ, repeat, name, locked, crop);
    }

    public enum Kind {
        BLOCK,
        ITEM,
        ENTITY,
        PARTICLE,
        STRUCTURE,
        /** A flat picture or animation from the asset store; {@code id} is the asset hash, settings in {@link HologramImage}. */
        IMAGE,
        /** A 3D model from the asset store; {@code id} is the asset hash, settings in {@link HologramModelSettings}. */
        MODEL,
        /** Generated particles: a pure function of time, drawn as glowing billboards; settings in {@code props} (client/HologramProcedural). */
        FX,
        /** A procedural magic circle: layered, counter-rotating rings, runes and star polygons; settings in {@code props}. */
        CIRCLE,
        /** A baked pixel-art effect (PixelFX, MIT) played as an emissive billboard; {@code id} is the effect name. */
        PIXEL,
        /** Sign / neon / billboard / ticker text; {@code id} is the text ({@code \n} = new line), settings in {@code props} ({@link HologramText}). */
        TEXT,
        /**
         * Invisible light source ({@link HologramLight}): draws nothing but an editor marker; {@code id} is always
         * {@code light}, settings in {@code props}. Must stay before {@link #LENS}: {@link #screenEffect()} is an ordinal test.
         */
        LIGHT,
        /**
         * Screen effect: a gravity lens that bends what is behind it (client/HologramScreenFx). {@code id} is the style
         * (hole, white, glass), settings in {@code props} ({@link HologramLens}). Draws nothing into the world itself.
         */
        LENS,
        /** Screen effect: an expanding shockwave ring that ripples what is behind it; style wave or pulse. */
        RIPPLE,
        /** Screen effect: heat shimmer inside a ball; style heat or mirage. */
        HAZE,
        /** Screen effect: the picture swirls around the centre; style whirlpool or timewarp. */
        VORTEX,
        /** Screen effect: red/blue split; style burst (radial) or tear (torn horizontal bands). */
        CHROMA,
        /** Screen effect: digital glitch; style slices (shifted strips) or blocks (corrupted squares). */
        GLITCH,
        /** Screen effect: radial zoom blur; style warp (steady) or impact (punches in and settles). */
        ZOOM,
        /** Screen effect: frosted glass; style frost (grain + blur) or focus (blurs what lies behind the centre). */
        FROST,
        /** Screen effect: recolours a zone; style mono, invert, thermal or sepia. */
        TINT,
        /** Screen effect: mirrored wedges; style portal (turning tunnel with a rim) or kaleido (still mirror). */
        KALEIDO,
        /** Screen effect: blocky cells; style pixel or crt (cells + scanlines + bulge). */
        PIXELATE,
        /** Screen effect: rising sine-wave heat shimmer (lava, forges); style waves or forge. */
        SHIMMER,
        /** Screen effect: underwater tint with moving caustic light bands; style pool or deep. */
        CAUSTICS,
        /** Screen effect: night-vision or thermal scanner look; style night or thermal. */
        SCANNER,
        /** Screen effect: droplets running down glass that refract the view; style drizzle or downpour. */
        RAIN,
        /** Screen effect: a hex-grid force-field sphere with a glowing rim and contact line; style hex or energy. */
        SHIELD,
        /** Screen effect: a whiteout flash that decays and retriggers; style flash or storm (with bolts). */
        LIGHTNING,
        /** Screen effect: VHS tape glitches or red-cyan anaglyph 3D; style vhs or anaglyph. */
        VHS,
        /** Screen effect: depth-occluded volumetric light shafts (godrays); style rays, beam or holy. */
        GODRAYS,
        /** Screen effect: 3D depth-hugging sonar/radar pulse sweeping across world blocks; style radar or scan. */
        SONAR,
        /** Screen effect: occlusion-aware anamorphic cinema lens flare or starburst; style cinema or star. */
        FLARE,
        /** Screen effect: depth-softened volumetric mist or smoky ember haze; style fog or embers. */
        MIST,
        /** Screen effect: shimmering aurora borealis curtains or plasma ribbons; style curtain or plasma. */
        AURORA,
        /** Screen effect: multi-layer parallax cosmic starfield and nebula window; style nebula or void. */
        STARFIELD,
        /** Screen effect: thin-film iridescent soap bubble or crystal aura sphere; style soap or aura. */
        BUBBLE,
        /** Screen effect: jagged glowing dimensional tear in space-time; style tear or void. */
        RIFT,
        /** Screen effect: orbiting luminous arcane wisps or drifting fairy fireflies; style wisps or fireflies. */
        AETHER,
        /** Screen effect: continuous crackling arcane Tesla lightning arcs; style tesla or tether. */
        ARC,
        /** Screen effect: inward-spiralling mana streams or blooming lotus mandala; style vortex or bloom. */
        ENCHANT,
        /** Screen effect: true 3D tilted rotating gyroscope / armillary rings with depth clipping; style rings or armillary. */
        ORRERY,
        /** Screen effect: true 3D volumetric raymarched plasma orb or crystal sphere; style plasma or crystal. */
        ORB,
        /** Screen effect: true 3D volumetric double helix or arcane tornado funnel; style dna or tornado. */
        HELIX,
        /** Screen effect: true 3D/4D rotating glowing tesseract hypercube or sacred prism; style tesseract or prism. */
        HYPERCUBE,
        /** Screen effect: Doctor Strange fiery sling-ring spark portal or Eldritch tao mandala shield; style portal or mandala. */
        SLINGRING,
        /** Screen effect: crisp discrete ballistic sparks with gravity & velocity tails; style fountain, shower or swirl. */
        SPARKS,
        SKYBOX;

        /** A post-process distortion of the picture behind it rather than geometry. */
        public boolean screenEffect() {
            return this.ordinal() >= LENS.ordinal();
        }
    }

    public static final int MAX_LAYERS = 64;

    /** PIXEL effect names shipped in the jar, in the order the Creator cycles them (PixelFX first, then our MC set). */
    public static final List<String> PIXEL_EFFECTS = List.of("campfire", "fire-ring", "portal", "rune-circle",
            "spell-charge", "lightning-strike", "frost-nova", "soul-fire", "enchant", "redstone", "ender", "bubbles",
            "hearts", "xp", "sculk", "leaves", "snow");

    public HologramLayer {
        id = id == null ? "" : id;
        // Light settings ride in props on every kind; the per-kind normalisers below rebuild the map and would drop them.
        Map<String, String> lightProps = HologramLight.pick(props);
        // Image settings are untrusted strings until normalised; clamping here covers every way a layer is made.
        props = kind == Kind.IMAGE ? Map.copyOf(HologramImage.normalize(props))
                : kind == Kind.MODEL ? Map.copyOf(HologramModelSettings.normalize(props))
                : kind == Kind.TEXT ? Map.copyOf(HologramText.normalize(props))
                : kind.screenEffect() ? Map.copyOf(HologramLens.normalize(props)) : Map.copyOf(props);
        if (kind == Kind.IMAGE || kind == Kind.MODEL || kind == Kind.TEXT || !lightProps.isEmpty()) {
            Map<String, String> merged = new LinkedHashMap<>(props);
            merged.keySet().removeIf(HologramLight::isKey);
            merged.putAll(lightProps);
            props = Map.copyOf(merged);
        }
        if (kind == Kind.LIGHT)
            id = "light";
        if (kind == Kind.TEXT)
            id = HologramText.cleanText(id);
        if (kind.screenEffect())
            id = HologramLens.style(kind, id);
        int maxBytes = Holograms.maxDataBytes(kind);
        data = (data == null || data.sizeInBytes() > maxBytes) ? new CompoundTag() : data.copy();
        groupId = groupId == null ? "" : groupId;
        float offsetLimit = kind == Kind.SKYBOX ? HologramSkybox.MAX_OPENING : 16.0F;
        offsetX = Mth.clamp(offsetX, -offsetLimit, offsetLimit);
        offsetY = Mth.clamp(offsetY, -offsetLimit, offsetLimit);
        offsetZ = Mth.clamp(offsetZ, -offsetLimit, offsetLimit);
        yaw = Mth.wrapDegrees(yaw);
        pitch = Mth.wrapDegrees(pitch);
        roll = Mth.wrapDegrees(roll);
        scale = Mth.clamp(scale, HologramSpec.MIN_LAYER_SCALE, HologramSpec.MAX_SCALE);
        spin = Mth.clamp(spin, -360.0F, 360.0F);
        spinAxis = Mth.clamp(spinAxis, 0, 2);
        hover = Mth.clamp(hover, 0.0F, 4.0F);
        hoverPeriod = Mth.clamp(hoverPeriod, 0.5F, 120.0F);
        effects = effects.size() > HologramSpec.MAX_EFFECTS
                ? List.copyOf(effects.subList(0, HologramSpec.MAX_EFFECTS))
                : List.copyOf(effects);
        particleRate = Mth.clamp(particleRate, 1.0F, 40.0F);
        particleSpeed = Mth.clamp(particleSpeed, -0.5F, 0.5F);
        uid = uid == null || !UID.matcher(uid).matches() ? "" : uid;
        stretchX = stretch(stretchX);
        stretchY = stretch(stretchY);
        stretchZ = stretch(stretchZ);
        repeat = repeat == null ? HologramRepeat.NONE : repeat;
        name = cleanName(name);
        crop = crop == null ? HologramCrop.NONE : crop;
    }

    /** A part name with control characters dropped, trimmed and cut to {@link #MAX_NAME}. */
    public static String cleanName(String name) {
        if (name == null)
            return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < name.length() && out.length() < MAX_NAME; i++)
            if (!Character.isISOControl(name.charAt(i)))
                out.append(name.charAt(i));
        return out.toString().trim();
    }

    /** The shape before part names existed. */
    public HologramLayer(Kind kind, String id, Map<String, String> props, CompoundTag data, String groupId,
                         boolean visible, float offsetX, float offsetY, float offsetZ, float yaw, float pitch,
                         float roll, float scale, float spin, int spinAxis, float hover, float hoverPeriod,
                         boolean fullbright, List<HologramEffect> effects, float particleRate, float particleSpeed,
                         String uid, float stretchX, float stretchY, float stretchZ, HologramRepeat repeat) {
        this(kind, id, props, data, groupId, visible, offsetX, offsetY, offsetZ, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, uid,
                stretchX, stretchY, stretchZ, repeat, "");
    }

    public HologramLayer withName(String name) {
        return new HologramLayer(kind, id, props, data, groupId, visible,
                offsetX, offsetY, offsetZ, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, uid,
                stretchX, stretchY, stretchZ, repeat, name, locked, crop);
    }

    /** The shape before repeats existed: drawn once. */
    public HologramLayer(Kind kind, String id, Map<String, String> props, CompoundTag data, String groupId,
                         boolean visible, float offsetX, float offsetY, float offsetZ, float yaw, float pitch,
                         float roll, float scale, float spin, int spinAxis, float hover, float hoverPeriod,
                         boolean fullbright, List<HologramEffect> effects, float particleRate, float particleSpeed,
                         String uid, float stretchX, float stretchY, float stretchZ) {
        this(kind, id, props, data, groupId, visible, offsetX, offsetY, offsetZ, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, uid,
                stretchX, stretchY, stretchZ, HologramRepeat.NONE);
    }

    public HologramLayer withRepeat(HologramRepeat repeat) {
        return new HologramLayer(kind, id, props, data, groupId, visible,
                offsetX, offsetY, offsetZ, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, uid,
                stretchX, stretchY, stretchZ, repeat, name, locked, crop);
    }

    private static float stretch(float v) {
        return v > 0.0F && Float.isFinite(v) ? Mth.clamp(v, 0.1F, 8.0F) : 1.0F;
    }

    /** The shape before per-axis stretch existed: no stretch. */
    public HologramLayer(Kind kind, String id, Map<String, String> props, CompoundTag data, String groupId,
                         boolean visible, float offsetX, float offsetY, float offsetZ, float yaw, float pitch,
                         float roll, float scale, float spin, int spinAxis, float hover, float hoverPeriod,
                         boolean fullbright, List<HologramEffect> effects, float particleRate, float particleSpeed,
                         String uid) {
        this(kind, id, props, data, groupId, visible, offsetX, offsetY, offsetZ, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, uid, 1.0F, 1.0F, 1.0F);
    }

    public boolean stretched() {
        return this.stretchX != 1.0F || this.stretchY != 1.0F || this.stretchZ != 1.0F;
    }

    public HologramLayer withStretch(float x, float y, float z) {
        return new HologramLayer(kind, id, props, data, groupId, visible,
                offsetX, offsetY, offsetZ, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, uid, x, y, z, repeat, name, locked, crop);
    }

    /** Stable id the timeline addresses a layer by; "" until the owning {@link HologramSpec} assigns one. */
    public static final java.util.regex.Pattern UID = java.util.regex.Pattern.compile("[A-Za-z0-9_-]{1,24}");

    /** The pre-timeline shape: no uid yet, the spec assigns one. */
    public HologramLayer(Kind kind, String id, Map<String, String> props, CompoundTag data, String groupId,
                         boolean visible, float offsetX, float offsetY, float offsetZ, float yaw, float pitch,
                         float roll, float scale, float spin, int spinAxis, float hover, float hoverPeriod,
                         boolean fullbright, List<HologramEffect> effects, float particleRate, float particleSpeed) {
        this(kind, id, props, data, groupId, visible, offsetX, offsetY, offsetZ, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, "");
    }

    public HologramLayer withUid(String uid) {
        return new HologramLayer(kind, id, props, data, groupId, visible,
                offsetX, offsetY, offsetZ, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, uid, stretchX, stretchY, stretchZ, repeat, name, locked, crop);
    }

    public static HologramLayer block(String blockId, Map<String, String> props, CompoundTag data) {
        return new HologramLayer(Kind.BLOCK, blockId, props, data, "", true,
                0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F,
                0.0F, HologramSpec.AXIS_Y, 0.0F, 4.0F, false, List.of(), 10.0F, 0.01F);
    }

    public static HologramLayer block(String blockId, Map<String, String> props, float offsetY) {
        return new HologramLayer(Kind.BLOCK, blockId, props, new CompoundTag(), "", true,
                0.0F, offsetY, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F,
                0.0F, HologramSpec.AXIS_Y, 0.0F, 4.0F, false, List.of(), 10.0F, 0.01F);
    }

    public static HologramLayer item(String itemId, float offsetY) {
        return new HologramLayer(Kind.ITEM, itemId, Map.of(), new CompoundTag(), "", true,
                0.0F, offsetY, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F,
                0.0F, HologramSpec.AXIS_Y, 0.0F, 4.0F, false, List.of(), 10.0F, 0.01F);
    }

    public static HologramLayer entity(String entityId, float offsetY) {
        return new HologramLayer(Kind.ENTITY, entityId, Map.of(), new CompoundTag(), "", true,
                0.0F, offsetY, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F,
                0.0F, HologramSpec.AXIS_Y, 0.0F, 4.0F, false, List.of(), 10.0F, 0.01F);
    }

    public static HologramLayer particle(String particleId, float offsetY) {
        return new HologramLayer(Kind.PARTICLE, particleId, Map.of(), new CompoundTag(), "", true,
                0.0F, offsetY, 0.0F, 0.0F, 0.0F, 0.0F, 0.35F,
                0.0F, HologramSpec.AXIS_Y, 0.0F, 4.0F, false, List.of(), 10.0F, 0.01F);
    }

    /** Generated particles; {@code style} is vortex, fountain, helix, galaxy, burst, rain or orb. */
    public static HologramLayer fx(String style, Map<String, String> props, float offsetY) {
        return new HologramLayer(Kind.FX, style, props, new CompoundTag(), "", true,
                0.0F, offsetY, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F,
                0.0F, HologramSpec.AXIS_Y, 0.0F, 4.0F, true, List.of(), 10.0F, 0.01F);
    }

    /** A baked pixel-art effect; {@code id} is its name under assets/foxstweaks/pixelfx. */
    public static HologramLayer pixel(String id, Map<String, String> props, float offsetY) {
        return new HologramLayer(Kind.PIXEL, id, props, new CompoundTag(), "", true,
                0.0F, offsetY, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F,
                0.0F, HologramSpec.AXIS_Y, 0.0F, 4.0F, true, List.of(), 10.0F, 0.01F);
    }

    /** A magic circle; {@code style} is seal, arcane, sun or clock. */
    public static HologramLayer circle(String style, Map<String, String> props, float offsetY) {
        return new HologramLayer(Kind.CIRCLE, style, props, new CompoundTag(), "", true,
                0.0F, offsetY, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F,
                0.0F, HologramSpec.AXIS_Y, 0.0F, 4.0F, true, List.of(), 10.0F, 0.01F);
    }

    /** A screen effect ({@link Kind#LENS}, {@link Kind#RIPPLE}, {@link Kind#HAZE}); {@code style} per {@link HologramLens}. */
    public static HologramLayer screenFx(Kind kind, String style, Map<String, String> props, float offsetY) {
        return new HologramLayer(kind, style, props, new CompoundTag(), "", true,
                0.0F, offsetY, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F,
                0.0F, HologramSpec.AXIS_Y, 0.0F, 4.0F, true, List.of(), 10.0F, 0.01F);
    }

    /** An invisible light source at {@code offsetY} (settings per {@link HologramLight}; fake light unless told otherwise). */
    public static HologramLayer light(Map<String, String> props, float offsetY) {
        return new HologramLayer(Kind.LIGHT, "light", props, new CompoundTag(), "", true,
                0.0F, offsetY, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F,
                0.0F, HologramSpec.AXIS_Y, 0.0F, 4.0F, false, List.of(), 10.0F, 0.01F);
    }

    /** A text layer ({@code \n} in {@code text} = new line); {@code props} usually come from {@link HologramText#preset}. */
    public static HologramLayer text(String text, Map<String, String> props, float offsetY) {
        return new HologramLayer(Kind.TEXT, text, props, new CompoundTag(), "", true,
                0.0F, offsetY, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F,
                0.0F, HologramSpec.AXIS_Y, 0.0F, 4.0F, "1".equals(props.get("lit")), List.of(), 10.0F, 0.01F);
    }

    public static HologramLayer structure(HologramStructure structure) {
        return new HologramLayer(Kind.STRUCTURE, structure.displayName(), Map.of(), structure.toTag(), "", true,
                0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F,
                0.0F, HologramSpec.AXIS_Y, 0.0F, 4.0F, false, List.of(), 10.0F, 0.01F);
    }

    /** A new image layer: one block wide, keeps the asset's aspect ratio, emissive. */
    public static HologramLayer image(String assetHash, float offsetY) {
        return new HologramLayer(Kind.IMAGE, assetHash, HologramImage.DEFAULT.toProps(), new CompoundTag(), "", true,
                0.0F, offsetY, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F,
                0.0F, HologramSpec.AXIS_Y, 0.0F, 4.0F, false, List.of(), 10.0F, 0.01F);
    }

    /** The image settings of an {@link Kind#IMAGE} layer (defaults for any other kind). */
    public HologramImage image() {
        return this.kind == Kind.IMAGE ? HologramImage.of(this.props) : HologramImage.DEFAULT;
    }

    public HologramLayer withImage(HologramImage image) {
        return withProps(image.toProps());
    }

    /** A new model layer: one block tall, plays no animation until one is picked. */
    public static HologramLayer model(String assetHash, float offsetY) {
        return new HologramLayer(Kind.MODEL, assetHash, HologramModelSettings.DEFAULT.toProps(), new CompoundTag(), "", true,
                0.0F, offsetY, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F,
                0.0F, HologramSpec.AXIS_Y, 0.0F, 4.0F, false, List.of(), 10.0F, 0.01F);
    }

    /** The model settings of a {@link Kind#MODEL} layer (defaults for any other kind). */
    public HologramModelSettings model() {
        return this.kind == Kind.MODEL ? HologramModelSettings.of(this.props) : HologramModelSettings.DEFAULT;
    }

    public HologramLayer withModel(HologramModelSettings settings) {
        return withProps(settings.toProps());
    }

    public HologramLayer withContent(Kind kind, String id, Map<String, String> props, CompoundTag data) {
        float nextScale = (this.kind != kind && kind == Kind.PARTICLE) ? 0.35F
                : (this.kind == Kind.PARTICLE && kind != Kind.PARTICLE ? 1.0F : this.scale);
        return new HologramLayer(kind, id, props, data, groupId, visible,
                offsetX, offsetY, offsetZ, yaw, pitch, roll, nextScale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, uid,
                stretchX, stretchY, stretchZ, repeat, name, locked, crop);
    }

    public HologramLayer withProps(Map<String, String> props) {
        return new HologramLayer(kind, id, props, data, groupId, visible,
                offsetX, offsetY, offsetZ, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, uid, stretchX, stretchY, stretchZ, repeat, name, locked, crop);
    }

    public HologramLayer withData(CompoundTag data) {
        return new HologramLayer(kind, id, props, data, groupId, visible,
                offsetX, offsetY, offsetZ, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, uid, stretchX, stretchY, stretchZ, repeat, name, locked, crop);
    }

    public HologramLayer withGroupId(String groupId) {
        return new HologramLayer(kind, id, props, data, groupId, visible,
                offsetX, offsetY, offsetZ, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, uid, stretchX, stretchY, stretchZ, repeat, name, locked, crop);
    }

    public HologramLayer withVisible(boolean visible) {
        return new HologramLayer(kind, id, props, data, groupId, visible,
                offsetX, offsetY, offsetZ, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, uid, stretchX, stretchY, stretchZ, repeat, name, locked, crop);
    }

    public HologramLayer withOffset(float x, float y, float z) {
        return new HologramLayer(kind, id, props, data, groupId, visible,
                x, y, z, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, uid, stretchX, stretchY, stretchZ, repeat, name, locked, crop);
    }

    public HologramLayer withRotation(float yaw, float pitch, float roll) {
        return new HologramLayer(kind, id, props, data, groupId, visible,
                offsetX, offsetY, offsetZ, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, uid, stretchX, stretchY, stretchZ, repeat, name, locked, crop);
    }

    public HologramLayer withScale(float scale) {
        return new HologramLayer(kind, id, props, data, groupId, visible,
                offsetX, offsetY, offsetZ, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, uid, stretchX, stretchY, stretchZ, repeat, name, locked, crop);
    }

    public HologramLayer withSpin(float spin, int spinAxis) {
        return new HologramLayer(kind, id, props, data, groupId, visible,
                offsetX, offsetY, offsetZ, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, uid, stretchX, stretchY, stretchZ, repeat, name, locked, crop);
    }

    public HologramLayer withHover(float hover, float hoverPeriod) {
        return new HologramLayer(kind, id, props, data, groupId, visible,
                offsetX, offsetY, offsetZ, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, uid, stretchX, stretchY, stretchZ, repeat, name, locked, crop);
    }

    public HologramLayer withFullbright(boolean fullbright) {
        return new HologramLayer(kind, id, props, data, groupId, visible,
                offsetX, offsetY, offsetZ, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, uid, stretchX, stretchY, stretchZ, repeat, name, locked, crop);
    }

    public HologramLayer withEffects(List<HologramEffect> effects) {
        return new HologramLayer(kind, id, props, data, groupId, visible,
                offsetX, offsetY, offsetZ, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, particleRate, particleSpeed, uid, stretchX, stretchY, stretchZ, repeat, name, locked, crop);
    }

    public HologramLayer withParticle(float rate, float speed) {
        return new HologramLayer(kind, id, props, data, groupId, visible,
                offsetX, offsetY, offsetZ, yaw, pitch, roll, scale,
                spin, spinAxis, hover, hoverPeriod, fullbright, effects, rate, speed, uid, stretchX, stretchY, stretchZ, repeat, name, locked, crop);
    }

    /**
     * Copies presentation state (size, stretch, rotation, spin, hover, glow, visibility, effects, repeat, crop, and block
     * stretch edge mode) from {@code src} while keeping this part's own content, identity, name, group and position.
     */
    public HologramLayer withStyleFrom(HologramLayer src) {
        Map<String, String> nextProps = this.props;
        if (this.kind == Kind.BLOCK && src.kind == Kind.BLOCK) {
            String tex = src.props.get("_ft_tex");
            Map<String, String> copy = new java.util.LinkedHashMap<>(this.props);
            if (tex == null || tex.isEmpty())
                copy.remove("_ft_tex");
            else
                copy.put("_ft_tex", tex);
            nextProps = Map.copyOf(copy);
        }
        return new HologramLayer(kind, id, nextProps, data, groupId, src.visible,
                offsetX, offsetY, offsetZ, src.yaw, src.pitch, src.roll, src.scale,
                src.spin, src.spinAxis, src.hover, src.hoverPeriod, src.fullbright,
                List.copyOf(src.effects), particleRate, particleSpeed, uid,
                src.stretchX, src.stretchY, src.stretchZ, src.repeat, name, locked,
                HologramCrop.supports(this.kind) ? src.crop : this.crop);
    }

    /**
     * Structure and image layers carry content the editor's picker cannot make (a grabbed structure, an
     * uploaded asset), so picking a block, entity or particle must never overwrite them.
     */
    public boolean fixedContent() {
        return this.kind == Kind.STRUCTURE || this.kind == Kind.IMAGE || this.kind == Kind.MODEL
                || this.kind == Kind.FX || this.kind == Kind.CIRCLE || this.kind == Kind.PIXEL || this.kind == Kind.TEXT
                || this.kind == Kind.LIGHT || this.kind.screenEffect();
    }

    public boolean resolvable() {
        if (this.kind == Kind.STRUCTURE)
            return HologramStructure.isValidTag(this.data);
        if (this.kind == Kind.FX || this.kind == Kind.CIRCLE || this.kind == Kind.PIXEL || this.kind == Kind.TEXT
                || this.kind == Kind.LIGHT || this.kind.screenEffect())
            return true;
        if (this.kind == Kind.IMAGE || this.kind == Kind.MODEL)
            return dev.watdafawx.foxstweaks.hologram.asset.AssetFrames.validId(this.id);
        ResourceLocation key = ResourceLocation.tryParse(this.id);
        if (key == null)
            return false;
        return switch (this.kind) {
            case BLOCK -> BuiltInRegistries.BLOCK.containsKey(key);
            case ITEM -> BuiltInRegistries.ITEM.containsKey(key);
            case ENTITY -> BuiltInRegistries.ENTITY_TYPE.containsKey(key);
            case PARTICLE -> BuiltInRegistries.PARTICLE_TYPE.containsKey(key);
            case STRUCTURE, IMAGE, MODEL, FX, CIRCLE, PIXEL, TEXT, LIGHT, LENS, RIPPLE, HAZE, VORTEX, CHROMA, GLITCH, ZOOM, FROST, TINT, KALEIDO, PIXELATE, SHIMMER, CAUSTICS, SCANNER, RAIN, SHIELD, LIGHTNING, VHS, GODRAYS, SONAR, FLARE, MIST, AURORA, STARFIELD, BUBBLE, RIFT, AETHER, ARC, ENCHANT, ORRERY, ORB, HELIX, HYPERCUBE, SLINGRING, SPARKS, SKYBOX -> true;
        };
    }

    /**
     * Library name of an uploaded picture or model by its hash, or null when unknown. Set by the client from the library
     * listing; the server never knows it and keeps showing the hash.
     */
    public static volatile java.util.function.Function<String, String> assetNames = hash -> null;

    /** "cat" for a library entry "Pets/cat.png"; null when the name is not known (yet). */
    private String assetName() {
        String n = assetNames.apply(this.id);
        if (n == null || n.isBlank())
            return null;
        int slash = Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\'));
        if (slash >= 0)
            n = n.substring(slash + 1);
        int dot = n.lastIndexOf('.');
        if (dot > 0)
            n = n.substring(0, dot);
        n = n.strip();
        return n.isEmpty() ? null : n.length() > 24 ? n.substring(0, 23) + "…" : n;
    }

    public String shortName() {
        if (!this.name.isEmpty())
            return this.name;
        if (this.kind == Kind.MODEL) {
            String n = assetName();
            return n != null ? n : "Model " + (this.id.length() >= 8 ? this.id.substring(0, 8) : this.id);
        }
        if (this.kind == Kind.FX)
            return "Particles " + this.id;
        if (this.kind == Kind.CIRCLE)
            return "Circle " + this.id;
        if (this.kind == Kind.PIXEL)
            return "Pixel " + this.id;
        if (this.kind == Kind.LIGHT)
            return HologramLight.mode(this) == HologramLight.Mode.NORMAL ? "Light (normal)" : "Light (fake)";
        if (this.kind.screenEffect())
            return HologramLens.title(this.kind) + " " + this.id;
        if (this.kind == Kind.TEXT) {
            // Tags like [c=FF3030] are formatting, not part of the name.
            String t = HologramTextMarkup.strip(this.id).replace("\\n", " ").strip();
            if (t.isEmpty())
                return "Text";
            return t.length() > 18 ? t.substring(0, 17) + "…" : t;
        }
        if (this.kind == Kind.IMAGE) {
            String n = assetName();
            return n != null ? n : "Image " + (this.id.length() >= 8 ? this.id.substring(0, 8) : this.id);
        }
        if (this.kind == Kind.STRUCTURE) {
            if (!this.id.isEmpty())
                return this.id;
            int[] d = HologramStructure.dimensions(this.data);
            return "Structure " + d[0] + "x" + d[1] + "x" + d[2];
        }
        int colon = this.id.indexOf(':');
        return colon >= 0 ? this.id.substring(colon + 1) : this.id;
    }

    public String label() {
        String k = switch (this.kind) {
            case BLOCK -> "B";
            case ITEM -> "It";
            case ENTITY -> "E";
            case PARTICLE -> "P";
            case STRUCTURE -> "S";
            case IMAGE -> "I";
            case MODEL -> "M";
            case FX -> "Fx";
            case CIRCLE -> "C";
            case PIXEL -> "Px";
            case TEXT -> "T";
            case LIGHT -> "Lt";
            case LENS -> "L";
            case RIPPLE -> "Rp";
            case HAZE -> "Hz";
            case VORTEX -> "Vx";
            case CHROMA -> "Ch";
            case GLITCH -> "Gl";
            case ZOOM -> "Zm";
            case FROST -> "Fr";
            case TINT -> "Tn";
            case KALEIDO -> "Ka";
            case PIXELATE -> "Pz";
            case SHIMMER -> "Sh";
            case CAUSTICS -> "Cs";
            case SCANNER -> "Sc";
            case RAIN -> "Rn";
            case SHIELD -> "Sd";
            case LIGHTNING -> "Lg";
            case VHS -> "Vh";
            case GODRAYS -> "Gr";
            case SONAR -> "Sn";
            case FLARE -> "Fl";
            case MIST -> "Ms";
            case AURORA -> "Au";
            case STARFIELD -> "St";
            case BUBBLE -> "Bb";
            case RIFT -> "Rf";
            case AETHER -> "Ae";
            case ARC -> "Ar";
            case ENCHANT -> "En";
            case ORRERY -> "Or";
            case ORB -> "Ob";
            case HELIX -> "Hx";
            case HYPERCUBE -> "Hy";
            case SLINGRING -> "Sr";
            case SPARKS -> "Sp";
            case SKYBOX -> "Sky";
        };
        return "[" + k + "] " + shortName();
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.putString("kind", this.kind.name());
        tag.putString("id", this.id);
        if (!this.props.isEmpty()) {
            CompoundTag p = new CompoundTag();
            this.props.forEach(p::putString);
            tag.put("props", p);
        }
        if (!this.data.isEmpty())
            tag.put(this.kind == Kind.STRUCTURE ? "structure" : "blockEntity", this.data.copy());
        if (!this.groupId.isEmpty())
            tag.putString("groupId", this.groupId);
        if (!this.visible)
            tag.putBoolean("visible", false);
        if (this.offsetX != 0.0F)
            tag.putFloat("dx", this.offsetX);
        if (this.offsetY != 0.0F)
            tag.putFloat("dy", this.offsetY);
        if (this.offsetZ != 0.0F)
            tag.putFloat("dz", this.offsetZ);
        if (this.yaw != 0.0F)
            tag.putFloat("yaw", this.yaw);
        if (this.pitch != 0.0F)
            tag.putFloat("pitch", this.pitch);
        if (this.roll != 0.0F)
            tag.putFloat("roll", this.roll);
        tag.putFloat("scale", this.scale);
        if (this.spin != 0.0F)
            tag.putFloat("spin", this.spin);
        if (this.spinAxis != HologramSpec.AXIS_Y)
            tag.putByte("spinAxis", (byte) this.spinAxis);
        if (this.hover != 0.0F)
            tag.putFloat("hover", this.hover);
        if (this.hoverPeriod != 4.0F)
            tag.putFloat("hoverPeriod", this.hoverPeriod);
        if (this.fullbright)
            tag.putBoolean("fullbright", true);
        if (!this.effects.isEmpty())
            tag.put("effects", HologramEffect.listToTag(this.effects));
        if (!this.uid.isEmpty())
            tag.putString("uid", this.uid);
        if (!this.repeat.isNone())
            tag.put("rep", this.repeat.toTag());
        if (!this.name.isEmpty())
            tag.putString("name", this.name);
        if (this.locked)
            tag.putBoolean("lock", true);
        if (!this.crop.isNone())
            tag.put("crop", this.crop.toTag());
        if (stretched()) {
            tag.putFloat("sx", this.stretchX);
            tag.putFloat("sy", this.stretchY);
            tag.putFloat("sz", this.stretchZ);
        }
        if (this.kind == Kind.PARTICLE) {
            tag.putFloat("rate", this.particleRate);
            tag.putFloat("speed", this.particleSpeed);
        }
        return tag;
    }

    public static ListTag listToTag(List<HologramLayer> layers) {
        ListTag list = new ListTag();
        for (HologramLayer layer : layers)
            list.add(layer.toTag());
        return list;
    }

    public static List<HologramLayer> listFromTag(ListTag list) {
        List<HologramLayer> layers = new ArrayList<>(list.size());
        for (int i = 0; i < list.size() && layers.size() < MAX_LAYERS; i++) {
            CompoundTag tag = list.getCompound(i);
            Kind kind;
            try {
                kind = Kind.valueOf(tag.getString("kind").toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                continue;
            }
            String id = tag.getString("id");
            if (id.isEmpty())
                continue;

            Map<String, String> props = new LinkedHashMap<>();
            if (tag.contains("props", Tag.TAG_COMPOUND)) {
                CompoundTag rawProps = tag.getCompound("props");
                for (String key : rawProps.getAllKeys())
                    props.put(key, rawProps.getString(key));
            }
            CompoundTag data = kind == Kind.STRUCTURE && tag.contains("structure", Tag.TAG_COMPOUND)
                    ? tag.getCompound("structure")
                    : (tag.contains("blockEntity", Tag.TAG_COMPOUND)
                    ? tag.getCompound("blockEntity")
                    : new CompoundTag());
            String groupId = tag.getString("groupId");
            boolean visible = !tag.contains("visible") || tag.getBoolean("visible");
            float scale = tag.contains("scale") ? tag.getFloat("scale")
                    : (kind == Kind.PARTICLE ? 0.35F : 1.0F);
            float hoverPeriod = tag.contains("hoverPeriod") ? tag.getFloat("hoverPeriod") : 4.0F;
            List<HologramEffect> effects = tag.contains("effects")
                    ? HologramEffect.listFromTag(tag.getList("effects", Tag.TAG_COMPOUND))
                    : List.of();
            float rate = tag.contains("rate") ? tag.getFloat("rate") : 10.0F;
            float speed = tag.contains("speed") ? tag.getFloat("speed") : 0.01F;

            layers.add(new HologramLayer(kind, id, props, data, groupId, visible,
                    tag.getFloat("dx"), tag.getFloat("dy"), tag.getFloat("dz"),
                    tag.getFloat("yaw"), tag.getFloat("pitch"), tag.getFloat("roll"),
                    scale, tag.getFloat("spin"), tag.getByte("spinAxis"),
                    tag.getFloat("hover"), hoverPeriod, tag.getBoolean("fullbright"),
                    effects, rate, speed, tag.getString("uid"),
                    tag.contains("sx") ? tag.getFloat("sx") : 1.0F, tag.contains("sy") ? tag.getFloat("sy") : 1.0F,
                    tag.contains("sz") ? tag.getFloat("sz") : 1.0F,
                    tag.contains("rep", Tag.TAG_COMPOUND) ? HologramRepeat.fromTag(tag.getCompound("rep")) : HologramRepeat.NONE,
                    tag.getString("name"), tag.getBoolean("lock"),
                    tag.contains("crop", Tag.TAG_COMPOUND) ? HologramCrop.fromTag(tag.getCompound("crop")) : HologramCrop.NONE));
        }
        return layers;
    }
}
