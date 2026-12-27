package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.hologram.HologramAnim;
import dev.watdafawx.foxstweaks.hologram.HologramGroup;
import dev.watdafawx.foxstweaks.hologram.HologramImage;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramLight;
import dev.watdafawx.foxstweaks.hologram.HologramModelSettings;
import dev.watdafawx.foxstweaks.hologram.HologramNetwork;
import dev.watdafawx.foxstweaks.hologram.HologramPick;
import dev.watdafawx.foxstweaks.hologram.HologramRange;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.HologramStates;
import dev.watdafawx.foxstweaks.hologram.HologramSyncPayload;
import dev.watdafawx.foxstweaks.hologram.HologramTimeline;
import dev.watdafawx.foxstweaks.hologram.HologramTimelineEval;
import dev.watdafawx.foxstweaks.hologram.Holograms;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import javax.annotation.Nullable;
import dev.watdafawx.foxstweaks.hologram.HologramEffect;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Client mirror of the server's hologram list for the current dimension, plus editor-local
 * preview overlay and layer/group solo filter.
 */
public final class HologramClient {
    private static final boolean HAS_WATERMEDIA = net.neoforged.fml.ModList.get().isLoaded("watermedia");

    /** Sentinel for a cached null BlockState/ItemStack so missing mod blocks aren't re-resolved every frame. */
    private static final Object NO_VALUE = new Object();

    /**
     * Per-spec client render & tick metadata computed once per immutable {@link HologramSpec} in {@link #rebuild()}.
     * Eliminates per-frame/per-tick box rebuilds, sizeFactor scans, BlockState/Item/prop parsing, and empty passes.
     */
    static final class SpecMeta {
        final HologramSpec spec;
        final float sizeFactor;
        final boolean hasParticles;
        final boolean hasAppearRadius;
        final boolean hasPath;
        final boolean hasSkybox;
        final boolean dynamicBox;
        final boolean hasAutoAspectImg;
        final boolean hasGroupedLayer;
        final Object[] layerResolved;

        @Nullable
        private AABB cachedBox;
        @Nullable
        private AABB cachedCullBox;
        @Nullable
        private AABB cachedFrustumBox;
        private int cachedAspectVersion = Integer.MIN_VALUE;

        SpecMeta(HologramSpec spec) {
            this.spec = spec;
            this.sizeFactor = HologramRange.sizeFactor(spec);
            this.hasAppearRadius = spec.appearRadius() > 0.0F;
            this.hasPath = spec.path() != null && spec.path().active();

            boolean particles = false;
            boolean skybox = false;
            boolean grouped = false;
            boolean autoAspect = false;
            boolean extAutoAspect = false;
            List<HologramLayer> layers = spec.layers();
            int n = layers.size();
            this.layerResolved = new Object[n];
            for (int i = 0; i < n; i++) {
                HologramLayer l = layers.get(i);
                if (!l.groupId().isEmpty())
                    grouped = true;
                switch (l.kind()) {
                    case PARTICLE -> particles = true;
                    case SKYBOX -> skybox |= l.visible();
                    case IMAGE -> {
                        HologramImage img = l.image();
                        this.layerResolved[i] = img;
                        if (img.keepAspect()) {
                            if (HologramNetwork.isExternalUrl(l.id()))
                                extAutoAspect = true;
                            else
                                autoAspect = true;
                        }
                    }
                    case MODEL -> this.layerResolved[i] = l.model();
                    default -> {
                    }
                }
            }
            this.hasParticles = particles;
            this.hasSkybox = skybox;
            this.hasGroupedLayer = grouped;
            this.hasAutoAspectImg = autoAspect;
            this.dynamicBox = spec.attach() != null || spec.contraption() != null || extAutoAspect;
        }

        private void ensureStaticBoxes() {
            int ver = this.hasAutoAspectImg ? HologramImage.aspectVersion : 0;
            if (this.cachedBox != null && this.cachedAspectVersion == ver)
                return;
            AABB raw = this.spec.box();
            AABB cull = this.spec.bounds().apply(raw);
            float glow = HologramLight.cullPad(this.spec);
            if (glow > 0.0F)
                cull = cull.inflate(glow);
            if (this.hasPath)
                cull = this.spec.path().expand(cull);
            AABB frustum = cull;
            HologramTimeline tl = this.spec.timeline();
            if (tl != null) {
                float pad = HologramTimelineEval.cullPad(tl) * Math.max(1.0F, this.spec.scale());
                float ks = HologramTimelineEval.maxKeyedScale(tl);
                if (ks > 1.0F)
                    pad += (float) Math.max(cull.getXsize(), Math.max(cull.getYsize(), cull.getZsize())) * (ks - 1.0F);
                if (pad > 0.0F)
                    frustum = cull.inflate(pad);
            }
            this.cachedBox = raw;
            this.cachedCullBox = cull;
            this.cachedFrustumBox = frustum;
            this.cachedAspectVersion = ver;
        }

        @Nullable
        AABB staticBox() {
            ensureStaticBoxes();
            return this.cachedBox;
        }

        AABB staticCullBox() {
            ensureStaticBoxes();
            return this.cachedCullBox;
        }

        AABB staticFrustumBox() {
            ensureStaticBoxes();
            return this.cachedFrustumBox;
        }

        @Nullable
        BlockState blockState(int layerIndex, HologramLayer layer) {
            Object cached = this.layerResolved[layerIndex];
            if (cached != null)
                return cached == NO_VALUE ? null : (BlockState) cached;
            BlockState state = HologramStates.resolve(layer.id(), layer.props());
            this.layerResolved[layerIndex] = state == null ? NO_VALUE : state;
            return state;
        }

        @Nullable
        ItemStack itemStack(int layerIndex, HologramLayer layer) {
            Object cached = this.layerResolved[layerIndex];
            if (cached != null)
                return cached == NO_VALUE ? null : (ItemStack) cached;
            ResourceLocation key = ResourceLocation.tryParse(layer.id());
            Item item = key == null ? null : BuiltInRegistries.ITEM.getOptional(key).orElse(null);
            if (item == null || item == Items.AIR) {
                this.layerResolved[layerIndex] = NO_VALUE;
                return null;
            }
            ItemStack stack = new ItemStack(item);
            this.layerResolved[layerIndex] = stack;
            return stack;
        }

        HologramImage image(int layerIndex, HologramLayer layer) {
            Object cached = this.layerResolved[layerIndex];
            if (cached instanceof HologramImage img)
                return img;
            HologramImage img = layer.image();
            this.layerResolved[layerIndex] = img;
            return img;
        }

        HologramModelSettings model(int layerIndex, HologramLayer layer) {
            Object cached = this.layerResolved[layerIndex];
            if (cached instanceof HologramModelSettings ms)
                return ms;
            HologramModelSettings ms = layer.model();
            this.layerResolved[layerIndex] = ms;
            return ms;
        }
    }

    private static List<HologramSpec> cached = List.of();
    private static List<HologramSpec> visible = List.of();
    private static SpecMeta[] visibleMeta = new SpecMeta[0];
    private static boolean anyParticles;
    private static boolean anyAppearDynamic;
    private static final Vector3f PARTICLE_POS = new Vector3f();
    private static final Matrix4f PARTICLE_MAT = new Matrix4f();
    private static ResourceLocation dimension;
    private static HologramSpec preview;
    private static HologramSpec hovered;
    private static boolean previewAnchored;

    static SpecMeta[] visibleMeta() {
        return visibleMeta;
    }

    // Editor-local solo filter (never hides layers for other players).
    @Nullable
    private static String soloHologramId;
    private static int soloLayerIndex = -1;
    @Nullable
    private static String soloGroupId;

    private static final Map<String, Float> appear = new HashMap<>();
    private static long lastAppearNanos;

    public static void init() {
        NeoForge.EVENT_BUS.addListener(HologramRenderer::onRenderLevel);
        NeoForge.EVENT_BUS.addListener(HologramScreenFx::onRenderLevel);
        NeoForge.EVENT_BUS.addListener(HologramLightFx::onRenderLevel);
        NeoForge.EVENT_BUS.addListener(HologramClient::onClientTick);
        // Before Create's own use-key handler (normal priority): it cancels the click whenever the look ray
        // touches a contraption block, which is exactly where a train's hologram is.
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGHEST,
                HologramClient::onUseKey);
        NeoForge.EVENT_BUS.addListener(HologramClient::onRenderGui);
        // The Creator's panels lie where the hotbar, the crosshair and the HUD overlays are.
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.RenderGuiEvent.Pre e) -> {
            if (Minecraft.getInstance().screen instanceof HologramCreatorScreen)
                e.setCanceled(true);
        });
        dev.watdafawx.foxstweaks.client.kit.FoxKit.init();
        NeoForge.EVENT_BUS.addListener(HologramClient::onLevelUnload);
        HologramTriggers.install();
        dev.watdafawx.foxstweaks.client.audio.AudioHub.install();
        HologramGrab.init();
        HologramPlayerPose.install();
    }

    private static void onRenderGui(net.neoforged.neoforge.client.event.RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.player == null || mc.level == null || HologramGrab.isActive() || HologramSkyWand.isActive())
            return;
        boolean holdingWand = mc.player.getMainHandItem().getItem() instanceof dev.watdafawx.foxstweaks.hologram.HologramItem
                || mc.player.getOffhandItem().getItem() instanceof dev.watdafawx.foxstweaks.hologram.HologramItem;
        if (!holdingWand)
            return;

        String line = null;
        int accent = 0xFF4CC9F0;
        if (hovered != null) {
            line = "Hologram: " + hovered.id() + "  ·  RClick edit  ·  Shift+RClick delete";
        } else if (HologramClipboard.has()) {
            line = "Clipboard: " + HologramClipboard.label() + "  ·  Shift+RClick block to paste";
            accent = 0xFFE0B860;
        }
        if (line == null)
            return;

        var g = event.getGuiGraphics();
        var font = mc.font;
        int tw = font.width(line);
        int x = (g.guiWidth() - tw) / 2;
        // Under the crosshair, not above the hotbar: packs stack extra heart/armour/mana rows there and a fixed
        // offset from the bottom ran into them.
        int y = g.guiHeight() / 2 + 16;
        g.fill(x - 6, y - 3, x + tw + 6, y + 11, 0xCC0D1117);
        g.renderOutline(x - 6, y - 3, tw + 12, 14, (accent & 0x00FFFFFF) | 0x66000000);
        g.drawString(font, line, x, y, accent, false);
    }

    public static void acceptSync(HologramSyncPayload payload) {
        HologramClient.dimension = payload.dimension();
        HologramClient.cached = List.copyOf(payload.specs());
        rebuild();
    }

    public static List<HologramSpec> specs() {
        return HologramClient.visible;
    }

    @Nullable
    public static HologramSpec hovered() {
        return HologramClient.hovered;
    }

    @Nullable
    public static ResourceLocation dimension() {
        return HologramClient.dimension;
    }

    public static void setPreview(HologramSpec spec) {
        HologramClient.preview = spec;
        rebuild();
    }

    public static void clearPreview() {
        HologramClient.preview = null;
        HologramClient.hovered = null;
        clearSolo();
        rebuild();
    }

    public static void setSoloLayer(@Nullable String hologramId, int layerIndex) {
        HologramClient.soloHologramId = hologramId;
        HologramClient.soloLayerIndex = layerIndex;
        HologramClient.soloGroupId = null;
    }

    public static void setSoloGroup(@Nullable String hologramId, @Nullable String groupId) {
        HologramClient.soloHologramId = hologramId;
        HologramClient.soloLayerIndex = -1;
        HologramClient.soloGroupId = groupId;
    }

    public static void clearSolo() {
        HologramClient.soloHologramId = null;
        HologramClient.soloLayerIndex = -1;
        HologramClient.soloGroupId = null;
    }

    /** True if this layer passes the editor-local solo filter (or solo is off for this hologram). */
    public static boolean passesSolo(String hologramId, int layerIndex, HologramLayer layer) {
        if (soloHologramId == null || !soloHologramId.equals(hologramId))
            return true;
        if (soloLayerIndex >= 0)
            return layerIndex == soloLayerIndex;
        if (soloGroupId != null)
            return soloGroupId.equals(layer.groupId());
        return true;
    }

    @Nullable
    public static HologramSpec previewSpec() {
        return HologramClient.preview;
    }

    public static boolean previewAnchored() {
        return HologramClient.previewAnchored;
    }

    public static void setPreviewAnchored(boolean anchored) {
        HologramClient.previewAnchored = anchored;
    }

    private static void rebuild() {
        HologramSpec preview = HologramClient.preview;
        if (preview == null) {
            HologramClient.visible = HologramClient.cached;
        } else {
            List<HologramSpec> merged = new ArrayList<>(HologramClient.cached.size() + 1);
            boolean replaced = false;
            for (HologramSpec spec : HologramClient.cached) {
                if (spec.id().equals(preview.id())) {
                    merged.add(preview);
                    replaced = true;
                } else {
                    merged.add(spec);
                }
            }
            if (!replaced)
                merged.add(preview);
            HologramClient.visible = List.copyOf(merged);
        }

        Map<HologramSpec, SpecMeta> prevByIdentity = null;
        if (HologramClient.visibleMeta.length > 0) {
            prevByIdentity = new IdentityHashMap<>(HologramClient.visibleMeta.length * 2);
            for (SpecMeta m : HologramClient.visibleMeta)
                prevByIdentity.put(m.spec, m);
        }

        int n = HologramClient.visible.size();
        SpecMeta[] nextMeta = new SpecMeta[n];
        Set<String> activeIds = new HashSet<>(n * 2);
        boolean particles = false;
        boolean appearDyn = false;
        for (int i = 0; i < n; i++) {
            HologramSpec spec = HologramClient.visible.get(i);
            String id = spec.id();
            activeIds.add(id);
            SpecMeta meta = prevByIdentity != null ? prevByIdentity.get(spec) : null;
            if (meta == null)
                meta = new SpecMeta(spec);
            nextMeta[i] = meta;
            if (meta.hasParticles)
                particles = true;
            if (meta.hasAppearRadius) {
                appearDyn = true;
            } else {
                Float cur = HologramClient.appear.get(id);
                if (cur == null)
                    HologramClient.appear.put(id, 1.0F);
                else if (cur < 0.9999F)
                    appearDyn = true;
            }
        }
        HologramClient.visibleMeta = nextMeta;
        HologramClient.anyParticles = particles;
        HologramClient.anyAppearDynamic = appearDyn;
        if (!HologramClient.appear.isEmpty())
            HologramClient.appear.keySet().retainAll(activeIds);

        HologramBlockEntities.prune(activeIds);
        HologramStructureMesh.prune(HologramClient.visible);
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            HologramClient.hovered = null;
            return;
        }
        updateAppear(mc);
        HologramBlockEntities.tick(mc);
        emitParticles(mc);
        if (HAS_WATERMEDIA)
            dev.watdafawx.foxstweaks.client.compat.WaterMediaBridge.tick();
        while (FoxsTweaksKeys.OPEN_HOLOGRAMS.consumeClick()) {
            if (mc.screen == null)
                mc.setScreen(new HologramNearbyScreen());
        }
        if (!holdingWand(mc)) {
            HologramClient.hovered = null;
            return;
        }
        HologramClient.hovered = HologramPick.pick(mc.level, mc.player.getEyePosition(), mc.player.getViewVector(1.0F),
                Holograms.REACH, HologramClient.visible);
    }

    private static void updateAppear(Minecraft mc) {
        long now = System.nanoTime();
        double delta = lastAppearNanos == 0L ? 0.05 : Math.min(0.25, (now - lastAppearNanos) / 1.0E9);
        lastAppearNanos = now;

        if (!HologramClient.anyAppearDynamic)
            return;

        var players = mc.level.players();
        boolean stillDynamic = false;
        SpecMeta[] metas = HologramClient.visibleMeta;
        for (int i = 0; i < metas.length; i++) {
            SpecMeta meta = metas[i];
            HologramSpec spec = meta.spec;
            String id = spec.id();

            float target = 1.0F;
            if (meta.hasAppearRadius) {
                stillDynamic = true;
                AABB box = meta.dynamicBox ? spec.box(mc.level, 1.0F) : meta.staticBox();
                if (box == null) {
                    target = 0.0F;
                } else {
                    double cx = (box.minX + box.maxX) * 0.5;
                    double cy = (box.minY + box.maxY) * 0.5;
                    double cz = (box.minZ + box.maxZ) * 0.5;
                    double nearest = Double.MAX_VALUE;
                    for (int p = 0, pn = players.size(); p < pn; p++)
                        nearest = Math.min(nearest, players.get(p).distanceToSqr(cx, cy, cz));
                    target = HologramAnim.appearTarget(nearest, spec.appearRadius());
                }
            }

            Float curObj = HologramClient.appear.get(id);
            float current = curObj == null ? target : curObj;
            float next = HologramAnim.approach(current, target, spec.appearSeconds(), delta);
            if (curObj == null || next != current)
                HologramClient.appear.put(id, next);
            if (!meta.hasAppearRadius && next < 0.9999F)
                stillDynamic = true;
        }
        HologramClient.anyAppearDynamic = stillDynamic;
    }

    public static float appearProgress(String id) {
        Float value = HologramClient.appear.get(id);
        return value == null ? 1.0F : value;
    }

    /**
     * Emits particles from exact transformed layer world positions (root -> group -> layer + hover),
     * respecting per-layer rate, spread, rise speed, visibility, solo, and group/layer flicker.
     */
    private static void emitParticles(Minecraft mc) {
        if (!HologramClient.anyParticles)
            return;

        double seconds = HologramRenderer.animSeconds();
        Vector3f posBuf = PARTICLE_POS;
        int globalCap = dev.watdafawx.foxstweaks.Config.hologramRenderCap();
        float growth = dev.watdafawx.foxstweaks.Config.hologramsRenderDistanceScale();
        SpecMeta[] metas = HologramClient.visibleMeta;

        for (int mi = 0; mi < metas.length; mi++) {
            SpecMeta meta = metas[mi];
            if (!meta.hasParticles)
                continue;
            HologramSpec spec = meta.spec;
            if (!spec.enabled() || spec.layers().isEmpty() || appearProgress(spec.id()) <= 0.01F)
                continue;
            if (spec.attach() != null && spec.attach().hideFirstPerson()
                    && spec.attach().playerUuid().equals(mc.player.getUUID())
                    && mc.options.getCameraType().isFirstPerson() && !HologramCamera.isActive())
                continue;

            AABB box;
            if (meta.dynamicBox) {
                box = spec.box(mc.level, 1.0F);
                if (box == null)
                    continue;
                if (meta.hasPath)
                    box = spec.path().expand(box);
            } else {
                box = meta.staticBox();
                if (box == null)
                    continue;
                if (meta.hasPath)
                    box = spec.path().expand(box);
            }
            // Same rule as the renderer (hologram/HologramRange): nearest point of the size-grown box.
            float size = meta.sizeFactor;
            double range = HologramRange.allowed(spec.renderDistance(), size, globalCap, growth);
            if (HologramRange.distSq(mc.player.position(), box, size) > range * range)
                continue;

            Matrix4f rootMat = null;
            List<HologramLayer> layers = spec.layers();
            for (int i = 0; i < layers.size(); i++) {
                HologramLayer layer = layers.get(i);
                if (layer.kind() != HologramLayer.Kind.PARTICLE || !layer.visible())
                    continue;
                if (!passesSolo(spec.id(), i, layer))
                    continue;

                HologramGroup group = spec.groupById(layer.groupId());
                List<HologramEffect> gFx = group == null ? List.of()
                        : HologramTriggers.resolve(group.effects(), spec, seconds);
                List<HologramEffect> lFx = HologramTriggers.resolve(layer.effects(), spec, seconds);
                if (group != null) {
                    if (!group.visible() || HologramAnim.flickerHidden(gFx, seconds))
                        continue;
                }
                if (HologramAnim.flickerHidden(lFx, seconds))
                    continue;

                var key = ResourceLocation.tryParse(layer.id());
                if (key == null)
                    continue;
                int tintRgb = -1;
                for (HologramEffect fx : lFx) {
                    if (fx.type() == HologramEffect.Type.TINT || fx.type() == HologramEffect.Type.GRADIENT) {
                        tintRgb = fx.color();
                        break;
                    }
                }
                var particleOpt = HologramParticles.resolve(key, tintRgb);
                if (particleOpt == null)
                    continue;

                // Expected particles this tick = rate / 20.0
                float perTick = layer.particleRate() / 20.0F;
                int count = (int) perTick;
                if (mc.level.random.nextFloat() < (perTick - count))
                    count++;
                if (count <= 0)
                    continue;

                if (rootMat == null) {
                    rootMat = spec.rootMatrix(mc.level, 1.0F);
                    if (rootMat == null)
                        break;
                    if (meta.hasPath) {
                        var ps = spec.path().sample(seconds);
                        rootMat = new Matrix4f().translate(ps.x(), ps.y(), ps.z()).mul(rootMat);
                    }
                }

                Matrix4f m = PARTICLE_MAT.set(rootMat);
                if (group != null) {
                    float gHover = HologramRenderer.hoverOffset(group.hover(), group.hoverPeriod(), seconds);
                    float gSpin = HologramRenderer.spinAngle(group.spin(), seconds);
                    float gJump = HologramAnim.jumpOffset(gFx, seconds);
                    HologramAnim.Motion gm = HologramAnim.motion(gFx, seconds);
                    m.translate(group.offsetX() + gm.dx(), group.offsetY() + gHover + gJump + gm.dy(), group.offsetZ() + gm.dz())
                            .rotateY((float) Math.toRadians(group.yaw() + gm.ry() + (group.spinAxis() == HologramSpec.AXIS_Y ? gSpin : 0.0F)))
                            .rotateX((float) Math.toRadians(group.pitch() + gm.rx() + (group.spinAxis() == HologramSpec.AXIS_X ? gSpin : 0.0F)))
                            .rotateZ((float) Math.toRadians(group.roll() + gm.rz() + (group.spinAxis() == HologramSpec.AXIS_Z ? gSpin : 0.0F)))
                            .scale(group.scale() * group.stretchX() * gm.scale(), group.scale() * group.stretchY() * gm.scale(),
                                    group.scale() * group.stretchZ() * gm.scale());
                }

                float lHover = HologramRenderer.hoverOffset(layer.hover(), layer.hoverPeriod(), seconds);
                float lJump = HologramAnim.jumpOffset(lFx, seconds);
                HologramAnim.Motion lm = HologramAnim.motion(lFx, seconds);
                posBuf.set(layer.offsetX() + lm.dx(), layer.offsetY() + lHover + lJump + lm.dy(), layer.offsetZ() + lm.dz());
                m.transformPosition(posBuf);

                double spread = layer.scale() * spec.scale() * (group != null ? group.scale() : 1.0F);
                double vy = layer.particleSpeed();
                // Stretch shapes the emission box per axis (a tall thin column for chimney smoke).
                double sx = spread * layer.stretchX(), sy = spread * layer.stretchY(), sz = spread * layer.stretchZ();

                for (int p = 0; p < count; p++) {
                    try {
                        mc.level.addParticle(particleOpt,
                                posBuf.x + (mc.level.random.nextDouble() - 0.5) * 2.0 * sx,
                                posBuf.y + (mc.level.random.nextDouble() - 0.5) * 2.0 * sy,
                                posBuf.z + (mc.level.random.nextDouble() - 0.5) * 2.0 * sz,
                                0.0, vy, 0.0);
                    } catch (Throwable ignored) {
                        HologramParticles.markUnsupported(key);
                        break;
                    }
                }
            }
        }
    }

    public static int appearTracked() {
        return HologramClient.appear.size();
    }

    private static boolean holdingWand(Minecraft mc) {
        return mc.player != null
                && (mc.player.getMainHandItem().getItem() instanceof dev.watdafawx.foxstweaks.hologram.HologramItem
                || mc.player.getOffhandItem().getItem() instanceof dev.watdafawx.foxstweaks.hologram.HologramItem);
    }

    private static void onUseKey(net.neoforged.neoforge.client.event.InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (!event.isUseItem() || mc.screen != null || mc.player == null || HologramSkyWand.isActive() || !holdingWand(mc))
            return;
        HologramSpec hit = HologramClient.hovered;
        // Only a hologram riding a contraption needs this; every other click already reaches the wand.
        if (hit == null || hit.contraption() == null)
            return;
        var connection = mc.getConnection();
        if (connection == null || !connection.hasChannel(dev.watdafawx.foxstweaks.hologram.HologramWandPayload.TYPE))
            return;
        event.setCanceled(true);
        event.setSwingHand(true);
        HologramNetwork.sendWandClick();
    }

    public static void onWandUseAir() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || HologramClient.hovered != null)
            return;
        mc.setScreen(new HologramNearbyScreen());
    }

    public static void onWandUseOn(net.minecraft.world.item.context.UseOnContext context) {
        var player = context.getPlayer();
        if (player == null || !player.isShiftKeyDown())
            return;

        HologramSpec clip = HologramClipboard.peek();
        if (clip == null) {
            player.displayClientMessage(net.minecraft.network.chat.Component
                    .literal("Clipboard is empty - copy a hologram in its editor first.")
                    .withStyle(net.minecraft.ChatFormatting.GRAY), true);
            return;
        }
        if (HologramClient.hovered != null)
            return;

        BlockPos base = context.getClickedPos().relative(context.getClickedFace());
        int count = HologramClipboard.repeat();
        if (count <= 1) {
            HologramNetwork.sendCreate(base, clip);
            return;
        }
        // A row: one copy per footprint along the way the player faces, so a long stretch is one click.
        Direction dir = player.getXRot() > 60.0F ? Direction.DOWN : player.getXRot() < -60.0F ? Direction.UP
                : player.getDirection();
        AABB box = clip.box();
        double size = dir.getAxis() == Direction.Axis.X ? box.getXsize()
                : dir.getAxis() == Direction.Axis.Y ? box.getYsize() : box.getZsize();
        int step = Math.max(1, (int) Math.ceil(size - 0.01));
        for (int i = 0; i < count; i++)
            HologramNetwork.sendCreateQuiet(base.relative(dir, i * step), clip);
        player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                "Pasted " + count + " in a row, " + step + " block" + (step == 1 ? "" : "s") + " apart (" + dir.getName() + ").")
                .withStyle(net.minecraft.ChatFormatting.AQUA), true);
    }

    private static void onLevelUnload(LevelEvent.Unload event) {
        if (!event.getLevel().isClientSide())
            return;
        HologramClient.cached = List.of();
        HologramClient.visible = List.of();
        HologramClient.visibleMeta = new SpecMeta[0];
        HologramClient.anyParticles = false;
        HologramClient.anyAppearDynamic = false;
        HologramClient.preview = null;
        HologramClient.hovered = null;
        HologramClient.dimension = null;
        HologramCamera.end();
        HologramGrab.clear();
        clearSolo();
        HologramClient.appear.clear();
        HologramEntities.clear();
        HologramBlockEntities.clear();
        HologramStructureMesh.clear();
        HologramModels.clear();
        HologramTextRenderer.clear();
        HologramProcedural.clearLayerCache();
        HologramPixel.clearLayerCache();
        HologramScreenFx.clearLayerCache();
        HologramUiFont.clear();
        HologramPlayerPose.clear();
        if (HAS_WATERMEDIA)
            dev.watdafawx.foxstweaks.client.compat.WaterMediaBridge.clear();
        HologramPickerPreview.clear();
        HologramTimelinePlayer.clear();
        HologramClient.lastAppearNanos = 0L;
    }

    private HologramClient() {
    }
}
