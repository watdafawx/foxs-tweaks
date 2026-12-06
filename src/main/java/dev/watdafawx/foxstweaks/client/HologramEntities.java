package dev.watdafawx.foxstweaks.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.watdafawx.foxstweaks.hologram.HologramEffect;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.neoforged.fml.ModList;

import javax.annotation.Nullable;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Entity parts: a real entity instance that is never added to the level.
 *
 * <p>Bounded per-owner/layer cache keeps renderer and animation controller state isolated.
 */
public final class HologramEntities {
    private static final CompoundTag EMPTY_DATA = new CompoundTag();

    private static final class Entry {
        final String id;
        final CompoundTag data;
        final Map<String, String> props;
        @Nullable
        final Entity entity;
        CompoundTag sourceData;
        Map<String, String> sourceProps;

        Entry(String id, CompoundTag data, Map<String, String> props, @Nullable Entity entity,
              CompoundTag sourceData, Map<String, String> sourceProps) {
            this.id = id;
            this.data = data;
            this.props = props;
            this.entity = entity;
            this.sourceData = sourceData;
            this.sourceProps = sourceProps;
        }
    }

    /** Two-part key for world entity layers so cache hits allocate no concatenated String. */
    private static final class OwnerKey {
        String owner;
        String uid;

        OwnerKey(String owner, String uid) {
            this.owner = owner;
            this.uid = uid;
        }

        @Override
        public int hashCode() {
            return 31 * this.owner.hashCode() + this.uid.hashCode();
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof OwnerKey k && this.owner.equals(k.owner) && this.uid.equals(k.uid);
        }
    }

    private static final OwnerKey LOOKUP_KEY = new OwnerKey("", "");
    private static final Map<Object, Entry> CACHE = new java.util.LinkedHashMap<>(256, 0.75F, true);
    private static final Set<Entity> FAILED_INSTANCES = Collections.newSetFromMap(new IdentityHashMap<>());

    @Nullable
    public static Entity get(HologramLayer layer, double x, double y, double z, float yawDegrees, float seconds) {
        return get(layer, layer.id(), layer.data(), layer.props(), x, y, z, yawDegrees, seconds);
    }

    /** World layers use owner + layer uid, so duplicated holograms never share animation controllers. */
    @Nullable
    public static Entity get(String owner, HologramLayer layer, double x, double y, double z, float yawDegrees, float seconds) {
        LOOKUP_KEY.owner = owner;
        LOOKUP_KEY.uid = layer.uid();
        return get(LOOKUP_KEY, layer.id(), layer.data(), layer.props(), x, y, z, yawDegrees, seconds);
    }

    @Nullable
    public static Entity getById(String id, double x, double y, double z, float yawDegrees, float seconds) {
        return get(id, id, EMPTY_DATA, Map.of(), x, y, z, yawDegrees, seconds);
    }

    @Nullable
    public static Entity getWithEffect(String entityId, String effectId, double x, double y, double z, float yawDegrees, float seconds) {
        return get("fx:" + entityId + ":" + effectId, entityId, EMPTY_DATA, Map.of("effect", effectId), x, y, z, yawDegrees, seconds);
    }

    @Nullable
    private static Entity get(Object key, String id, CompoundTag data, Map<String, String> props,
                              double x, double y, double z, float yaw, float seconds) {
        Entry entry = CACHE.get(key);
        boolean hit = entry != null && entry.id.equals(id)
                && (entry.sourceData == data || entry.data.equals(data))
                && (entry.sourceProps == props || entry.props.equals(props));
        if (hit) {
            entry.sourceData = data;
            entry.sourceProps = props;
        } else {
            if (entry != null)
                FAILED_INSTANCES.remove(entry.entity);

            Entity entity = createEntity(id);
            if (entity != null && !data.isEmpty())
                applyCapturedData(entity, data);
            if (entity != null)
                ensureModdedEntityVisuals(entity);
            if (entity != null && !props.isEmpty())
                applyEntityProps(entity, props);

            if (CACHE.size() >= 256) {
                Object oldest = CACHE.keySet().iterator().next();
                FAILED_INSTANCES.remove(CACHE.remove(oldest).entity);
            }
            Object storedKey = key == LOOKUP_KEY ? new OwnerKey(LOOKUP_KEY.owner, LOOKUP_KEY.uid) : key;
            entry = new Entry(id, data.copy(), Map.copyOf(props), entity, data, props);
            CACHE.put(storedKey, entry);
        }
        if (entry.entity == null || FAILED_INSTANCES.contains(entry.entity))
            return null;

        return prepareFrame(entry.entity, x, y, z, yaw, seconds);
    }

    private static void applyEntityProps(Entity entity, Map<String, String> props) {
        HologramEntityStates.applyProps(entity, props);
        // Keep hologram safety invariants after any NBT-backed state patch.
        entity.setNoGravity(true);
        entity.setSilent(true);
        entity.setInvulnerable(true);
        entity.setDeltaMovement(0.0, 0.0, 0.0);
        if (entity instanceof Mob mob)
            mob.setNoAi(true);
    }

    @Nullable
    private static Entity createEntity(String id) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null)
            return null;
        ResourceLocation key = ResourceLocation.tryParse(id);
        if (key == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(key))
            return null;
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(key);
        if (type == null)
            return null;
        Entity entity;
        try {
            entity = type.create(mc.level);
        } catch (Throwable t) {
            return null;
        }
        if (entity == null)
            return null;
        applyHologramDefaults(entity);
        return entity;
    }

    private static void applyCapturedData(Entity entity, CompoundTag data) {
        try {
            entity.load(data.copy());
        } catch (Throwable ignored) {
            // Keep partially loaded / default entity rather than crashing the frame.
        }
        if (entity instanceof AgeableMob ageable && data.contains("Age") && data.getInt("Age") < 0)
            ageable.setBaby(true);
        applyHologramDefaults(entity);
    }

    private static void applyHologramDefaults(Entity entity) {
        // Not in the level: no AI, no gravity, no collisions, no despawn, full health.
        entity.setNoGravity(true);
        entity.setSilent(true);
        entity.setInvulnerable(true);
        entity.setDeltaMovement(0.0, 0.0, 0.0);
        if (entity instanceof Mob mob)
            mob.setNoAi(true);
        if (entity instanceof LivingEntity living) {
            living.setHealth(living.getMaxHealth());
            living.hurtTime = 0;
            living.deathTime = 0;
        }
    }

    private static Entity prepareFrame(Entity entity, double x, double y, double z, float yawDegrees, float seconds) {
        entity.setPos(x, y, z);
        entity.setYRot(yawDegrees);
        entity.yRotO = yawDegrees;
        entity.setYHeadRot(yawDegrees);
        entity.setXRot(0.0F);
        entity.xRotO = 0.0F;
        if (entity instanceof LivingEntity living) {
            living.yBodyRot = yawDegrees;
            living.yBodyRotO = yawDegrees;
            living.yHeadRot = yawDegrees;
            living.yHeadRotO = yawDegrees;
        }
        entity.tickCount = (int) (seconds * 20.0F);
        return entity;
    }

    /** Pure clock sampling: no entity tick, AI, movement, sounds or particle events. */
    public static void applyAnimations(Entity entity, List<HologramEffect> layerEffects,
                                       List<HologramEffect> groupEffects, double seconds) {
        applyAnimations(entity, layerEffects, groupEffects, Map.of(), false, seconds);
    }

    /** Pure clock sampling with entity state props and path movement. */
    public static void applyAnimations(Entity entity, List<HologramEffect> layerEffects,
                                       List<HologramEffect> groupEffects, Map<String, String> props,
                                       boolean movingOnPath, double seconds) {
        String clip = props == null ? "" : props.getOrDefault(HologramEntityStates.ANIM_KEY, "");
        float clipSpeed = props == null ? 1.0F : HologramEntityStates.animSpeed(props);

        if (!(entity instanceof LivingEntity living)) {
            HologramEntityLife.applyNonLiving(entity, clip, clipSpeed, seconds);
            return;
        }

        float walk = -1.0F;
        float attackHz = 0.0F;
        float hurtHz = 0.0F;
        float deathHz = 0.0F;
        float attackPhase = 0.0F;
        float hurtPhase = 0.0F;
        float deathPhase = 0.0F;
        boolean sneak = false;
        HologramEffect locomotion = null;
        HologramEffect special = null;
        for (int pass = 0; pass < 2; pass++) {
            for (HologramEffect effect : pass == 0 ? groupEffects : layerEffects) {
                switch (effect.type()) {
                    case WALK, RUN, FLY, SWIM -> {
                        locomotion = effect;
                        walk = effect.strength();
                    }
                    case REST, ROAR, SNIFF, CROAK, ROLL -> special = effect;
                    case ATTACK -> {
                        attackHz = effect.speed();
                        attackPhase = effect.phase();
                    }
                    case HURT -> {
                        hurtHz = effect.speed();
                        hurtPhase = effect.phase();
                    }
                    case DEATH -> {
                        deathHz = effect.speed();
                        deathPhase = effect.phase();
                    }
                    case SNEAK -> sneak = true;
                    default -> {
                    }
                }
            }
        }

        // Clip-driven basic animations (from the Shape -> Anim selector).
        if (!clip.isEmpty()) {
            switch (clip) {
                case "walk", "fly", "swim" -> {
                    if (walk < 0.0F)
                        walk = 0.7F;
                }
                case "run" -> {
                    if (walk < 0.0F)
                        walk = 1.0F;
                }
                case "swing" -> {
                    if (attackHz <= 0.0F)
                        attackHz = 1.5F * clipSpeed;
                }
                case "hurt" -> {
                    if (hurtHz <= 0.0F)
                        hurtHz = 1.2F * clipSpeed;
                }
                case "die" -> {
                    if (deathHz <= 0.0F)
                        deathHz = 0.5F * clipSpeed;
                }
                case "sneak" -> sneak = true;
                default -> {
                }
            }
        }

        // Entities following a HologramPath auto-walk when no explicit locomotion or clip is set.
        if (movingOnPath && walk < 0.0F && clip.isEmpty())
            walk = 0.75F;

        float stride = Math.max(0, Math.min(1, walk));
        double animationSeconds = locomotion != null
                ? seconds * locomotion.speed() + locomotion.phase()
                : seconds * clipSpeed;
        if ((locomotion != null && locomotion.type() == HologramEffect.Type.RUN) || "run".equals(clip))
            animationSeconds *= 1.8;

        // Vanilla interpolates position - speed * (1-partial). Set both endpoints, including on seeks.
        living.walkAnimation.speedOld = stride;
        living.walkAnimation.setSpeed(stride);
        living.walkAnimation.position = (float) ((animationSeconds * 20 - (seconds * 20 - Math.floor(seconds * 20)) + 1) * stride);
        HologramEntityLife.apply(living, locomotion, special, clip, clipSpeed, props, animationSeconds, seconds);

        float swing = 0.0F;
        if (attackHz > 0.0F) {
            double c = seconds * attackHz + attackPhase;
            c -= Math.floor(c);
            swing = c < 0.5 ? (float) (c / 0.5) : 0.0F;
        }
        living.swingingArm = InteractionHand.MAIN_HAND;
        living.attackAnim = swing;
        living.oAttackAnim = swing;
        living.swinging = swing > 0;
        living.swingTime = (int) (swing * 6);

        int hurt = 0;
        if (hurtHz > 0.0F) {
            double c = seconds * hurtHz + hurtPhase;
            c -= Math.floor(c);
            hurt = c < 0.3 ? 10 : 0;
        }
        living.hurtDuration = 10;
        living.hurtTime = hurt;

        int death = 0;
        if (deathHz > 0.0F) {
            double c = seconds * deathHz + deathPhase;
            c -= Math.floor(c);
            // Topple over for the first half of the cycle, lie there, then pop back up.
            death = c < 0.85 ? 1 + (int) (Math.min(1.0, c / 0.5) * 20.0) : 0;
        }
        living.deathTime = death;
        if (death > 0) {
            living.setHealth(0);
        } else if (props == null || !props.containsKey("cracks")) {
            living.setHealth(living.getMaxHealth());
        }

        Pose configured = props == null ? null : HologramEntityStates.configuredPose(props);
        if (sneak)
            living.setPose(Pose.CROUCHING);
        else if (configured != null)
            living.setPose(configured);
        else if (living.getPose() == Pose.CROUCHING)
            living.setPose(Pose.STANDING);
    }

    static void markFailed(String id) {
        Entry entry = CACHE.get(id);
        if (entry != null) {
            FAILED_INSTANCES.remove(entry.entity);
            CACHE.put(id, new Entry(id, entry.data, entry.props, null, entry.sourceData, entry.sourceProps));
        }
    }

    public static void render(PoseStack pose, MultiBufferSource buffer, Entity entity, float partialTick,
                              int light, double x, double y, double z, float yawDegrees) {
        try {
            EntityRenderDispatcher dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
            dispatcher.render(entity, x, y, z, yawDegrees, partialTick, pose, buffer, light);
        } catch (Throwable ignored) {
            // Exotic modded entities whose renderer expects world/owner state must not crash the frame.
            FAILED_INSTANCES.add(entity);
        }
    }

    /** Drops the cached instances (dimension change, or the level's renderers were rebuilt). */
    public static void clear() {
        CACHE.clear();
        FAILED_INSTANCES.clear();
        HologramEntityStates.clear();
    }

    // ---- Fauna Engine (Book of Dragons etc.): client-created entities skip finalizeSpawn(), so their
    // genotype is unset and FaunaRenderer falls back to a non-existent static texture (purple/black).
    private static boolean faunaProbed;
    @Nullable
    private static Class<?> faunaBaseClass;
    @Nullable
    private static Method faunaHasGenotype;
    @Nullable
    private static Method faunaSpeciesId;
    @Nullable
    private static Method faunaSetGenotypeAndDraws;
    @Nullable
    private static Method faunaGetConfig;
    @Nullable
    private static Constructor<?> faunaSpawnerCtor;
    @Nullable
    private static Method faunaGenerateWild;
    @Nullable
    private static Field faunaResultGenotype;
    @Nullable
    private static Field faunaResultPaletteDraws;

    private static void ensureModdedEntityVisuals(Entity entity) {
        if (!ModList.get().isLoaded("faunaengine"))
            return;
        if (!faunaProbed) {
            faunaProbed = true;
            try {
                Class<?> base = Class.forName("net.magister.liberanimalium.chassis.FaunaBase");
                Class<?> cfgReg = Class.forName("net.magister.liberanimalium.genetics.config.SpeciesGeneticsConfigRegistry");
                Class<?> cfgClass = Class.forName("net.magister.liberanimalium.genetics.config.SpeciesGeneticsConfig");
                Class<?> spawner = Class.forName("net.magister.liberanimalium.genetics.GeneticsSpawner");
                Class<?> result = Class.forName("net.magister.liberanimalium.genetics.GeneticsSpawner$SpawnResult");
                Class<?> genotype = Class.forName("net.magister.liberanimalium.genetics.Genotype");
                Class<?> palette = Class.forName("net.magister.liberanimalium.genetics.PaletteDraws");

                faunaBaseClass = base;
                faunaHasGenotype = base.getMethod("hasGenotype");
                faunaSpeciesId = base.getMethod("speciesId");
                faunaSetGenotypeAndDraws = base.getMethod("setGenotypeAndDraws", genotype, palette);
                faunaGetConfig = cfgReg.getMethod("getConfig", String.class);
                faunaSpawnerCtor = spawner.getConstructor(RandomSource.class);
                faunaGenerateWild = spawner.getMethod("generateWildGenotype", cfgClass, String.class);
                faunaResultGenotype = result.getField("genotype");
                faunaResultPaletteDraws = result.getField("paletteDraws");
            } catch (Throwable ignored) {
                faunaBaseClass = null;
            }
        }
        if (faunaBaseClass == null || !faunaBaseClass.isInstance(entity))
            return;
        try {
            if (Boolean.TRUE.equals(faunaHasGenotype.invoke(entity)))
                return;
            String speciesId = (String) faunaSpeciesId.invoke(entity);
            if (speciesId == null || speciesId.isEmpty())
                return;
            Object cfg = faunaGetConfig.invoke(null, speciesId);
            if (cfg == null)
                return;
            Object spawner = faunaSpawnerCtor.newInstance(RandomSource.create(speciesId.hashCode() * 31L + 17L));
            Object res = faunaGenerateWild.invoke(spawner, cfg, speciesId);
            if (res == null)
                return;
            Object genotype = faunaResultGenotype.get(res);
            Object paletteDraws = faunaResultPaletteDraws.get(res);
            if (genotype != null)
                faunaSetGenotypeAndDraws.invoke(entity, genotype, paletteDraws);
        } catch (Throwable ignored) {
            // Keep entity renderable if Fauna Engine changes internals.
        }
    }

    private HologramEntities() {
    }
}
