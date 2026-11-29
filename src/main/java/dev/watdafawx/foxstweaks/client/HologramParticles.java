package dev.watdafawx.foxstweaks.client;

import com.mojang.datafixers.util.Pair;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapLike;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.DustColorTransitionOptions;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import org.joml.Vector3f;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Turns any {@link ParticleType} (simple or parameterized — vanilla or modded) into a spawnable
 * {@link ParticleOptions}, respecting an optional layer tint color. Unsupported codecs are cached once
 * so neither the picker nor the per-tick emitter retries them.
 */
public final class HologramParticles {
    private static final Logger LOG = LogUtils.getLogger();
    private static final int DEFAULT_RGB = 0xFFD966;
    private static final Pattern MISSING_KEY = Pattern.compile("No key ([^\\s]+) in ");

    private static final Map<ResourceLocation, ParticleOptions> DEFAULT_CACHE = new ConcurrentHashMap<>();
    private static final Set<ResourceLocation> UNSUPPORTED = ConcurrentHashMap.newKeySet();

    private HologramParticles() {
    }

    public static void markUnsupported(ResourceLocation id) {
        DEFAULT_CACHE.remove(id);
        UNSUPPORTED.add(id);
    }

    public static boolean isSupported(ResourceLocation id, ParticleType<?> type) {
        if (type instanceof SimpleParticleType)
            return true;
        if (UNSUPPORTED.contains(id))
            return false;
        if (DEFAULT_CACHE.containsKey(id))
            return true;
        ParticleOptions opt = build(id, type, -1);
        if (opt != null) {
            DEFAULT_CACHE.put(id, opt);
            return true;
        }
        UNSUPPORTED.add(id);
        return false;
    }

    @Nullable
    public static ParticleOptions resolve(ResourceLocation id, int tintRgb) {
        if (UNSUPPORTED.contains(id))
            return null;
        ParticleType<?> type = BuiltInRegistries.PARTICLE_TYPE.get(id);
        if (type == null)
            return null;
        if (type instanceof SimpleParticleType simple)
            return simple;
        if (tintRgb < 0) {
            ParticleOptions cached = DEFAULT_CACHE.get(id);
            if (cached != null)
                return cached;
        }
        ParticleOptions built = build(id, type, tintRgb);
        if (built == null) {
            if (tintRgb < 0)
                UNSUPPORTED.add(id);
            return null;
        }
        if (tintRgb < 0)
            DEFAULT_CACHE.put(id, built);
        return built;
    }

    @SuppressWarnings("unchecked")
    @Nullable
    private static ParticleOptions build(ResourceLocation id, ParticleType<?> type, int tintRgb) {
        try {
            int rgb = tintRgb >= 0 ? (tintRgb & 0xFFFFFF) : DEFAULT_RGB;
            if (type == ParticleTypes.DUST)
                return new DustParticleOptions(rgbVec(rgb), 1.0F);
            if (type == ParticleTypes.DUST_COLOR_TRANSITION)
                return new DustColorTransitionOptions(rgbVec(rgb), new Vector3f(0.45F, 0.85F, 1.0F), 1.0F);
            if (type == ParticleTypes.ENTITY_EFFECT)
                return ColorParticleOption.create(ParticleTypes.ENTITY_EFFECT, 0xFF000000 | rgb);
            if (type == ParticleTypes.BLOCK || type == ParticleTypes.BLOCK_MARKER
                    || type == ParticleTypes.FALLING_DUST || type == ParticleTypes.DUST_PILLAR) {
                return new BlockParticleOption((ParticleType<BlockParticleOption>) type, Blocks.AMETHYST_BLOCK.defaultBlockState());
            }
            if (type == ParticleTypes.ITEM)
                return new ItemParticleOption(ParticleTypes.ITEM, new ItemStack(Items.NETHER_STAR));

            // Generic Codec decode for modded parameterized particles (Create, Steam 'n' Rails, Relics,
            // Cataclysm, Iron's Spellbooks, Ars, etc.).
            Codec<?> codec = type.codec().codec();
            DynamicOps<Tag> nbtOps = withRegistries(NbtOps.INSTANCE);

            if (tintRgb >= 0) {
                ParticleOptions tinted = tryParse(codec, nbtOps, defaultsTag(rgb));
                if (tinted != null)
                    return tinted;
            }

            ParticleOptions empty = tryParse(codec, nbtOps, new CompoundTag());
            if (empty != null)
                return empty;

            ParticleOptions populated = tryParse(codec, nbtOps, defaultsTag(rgb));
            if (populated != null)
                return populated;

            // Targeted synthesis: discover only the missing required keys from DFU's error messages so
            // optional enum/dispatch fields still keep the mod's own defaults.
            Set<String> discovered = new HashSet<>();
            String lastError = null;
            for (int pass = 0; pass < 8; pass++) {
                DynamicOps<Object> synthOps = withRegistries(new SynthesizingOps(rgb, discovered));
                DataResult<?> res = codec.parse(synthOps, new PolyVal("", "", 0));
                var ok = res.result();
                if (ok.isPresent() && ok.get() instanceof ParticleOptions opt)
                    return opt;
                String err = res.error().map(DataResult.Error::message).orElse("");
                lastError = err;
                boolean added = false;
                Matcher m = MISSING_KEY.matcher(err);
                while (m.find()) {
                    if (discovered.add(m.group(1)))
                        added = true;
                }
                if (!added)
                    break;
            }

            // Unrestricted synthesis fallback for codecs that do not emit standard "No key <x> in" errors.
            DynamicOps<Object> anyOps = withRegistries(new SynthesizingOps(rgb, null));
            DataResult<?> anyRes = codec.parse(anyOps, new PolyVal("", "", 0));
            var anyOk = anyRes.result();
            if (anyOk.isPresent() && anyOk.get() instanceof ParticleOptions opt)
                return opt;
            lastError = anyRes.error().map(DataResult.Error::message).orElse(lastError);
            LOG.debug("Hologram particle {} unsupported: {}", id, lastError);
        } catch (Throwable t) {
            LOG.debug("Hologram particle {} failed to build: {}", id, t.toString());
        }
        return null;
    }

    @Nullable
    private static <T> ParticleOptions tryParse(Codec<?> codec, DynamicOps<T> ops, T input) {
        var res = codec.parse(ops, input).result();
        if (res.isPresent() && res.get() instanceof ParticleOptions opt)
            return opt;
        return null;
    }

    private static <T> DynamicOps<T> withRegistries(DynamicOps<T> base) {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.level != null)
                return RegistryOps.create(base, mc.level.registryAccess());
        } catch (Throwable ignored) {
        }
        return base;
    }

    private static Vector3f rgbVec(int rgb) {
        return new Vector3f(
                ((rgb >> 16) & 0xFF) / 255.0F,
                ((rgb >> 8) & 0xFF) / 255.0F,
                (rgb & 0xFF) / 255.0F);
    }

    private static CompoundTag defaultsTag(int rgb) {
        float r = ((rgb >> 16) & 0xFF) / 255.0F;
        float g = ((rgb >> 8) & 0xFF) / 255.0F;
        float b = (rgb & 0xFF) / 255.0F;
        CompoundTag t = new CompoundTag();
        t.putInt("color", rgb);
        t.putFloat("r", r);
        t.putFloat("g", g);
        t.putFloat("b", b);
        t.putFloat("a", 1.0F);
        t.putFloat("red", r);
        t.putFloat("green", g);
        t.putFloat("blue", b);
        t.putFloat("alpha", 1.0F);
        t.putFloat("scale", 1.0F);
        t.putFloat("size", 1.0F);
        t.putFloat("diameter", 0.25F);
        t.putInt("lifetime", 20);
        t.putInt("duration", 20);
        t.putInt("age", 20);
        t.putInt("maxAge", 20);
        t.putInt("max_age", 20);
        t.putFloat("gravity", 0.0F);
        t.putFloat("speed", 0.0F);
        t.putFloat("roll", 0.0F);
        t.putInt("delay", 0);
        t.putBoolean("resize", false);
        t.putBoolean("physical", false);
        ListTag vec = new ListTag();
        vec.add(FloatTag.valueOf(r));
        vec.add(FloatTag.valueOf(g));
        vec.add(FloatTag.valueOf(b));
        t.put("from_color", vec.copy());
        t.put("to_color", vec);
        return t;
    }

    private record PolyVal(String key, String parentKey, int depth) {
    }

    /**
     * DynamicOps that synthesizes sensible defaults on demand for any field a modded particle's
     * {@link Codec} requests, allowing arbitrary parameterized particles (booleans, vectors, nested
     * records, fluids, blocks, axes, etc.) to decode without hardcoding every mod's schema.
     */
    private static final class SynthesizingOps implements DynamicOps<Object> {
        private static final Object EMPTY = new Object();
        private static final int MAX_DEPTH = 8;

        private final int rgb;
        @Nullable
        private final Set<String> allowedTopKeys;

        private SynthesizingOps(int rgb, @Nullable Set<String> allowedTopKeys) {
            this.rgb = rgb;
            this.allowedTopKeys = allowedTopKeys;
        }

        @Override
        public Object empty() {
            return EMPTY;
        }

        @Override
        public <U> U convertTo(DynamicOps<U> outOps, Object input) {
            if (input == null || input == EMPTY)
                return outOps.empty();
            if (input instanceof Boolean b)
                return outOps.createBoolean(b);
            if (input instanceof Number n)
                return outOps.createNumeric(n);
            if (input instanceof String s)
                return outOps.createString(s);
            if (input instanceof List<?> list)
                return outOps.createList(list.stream().map(e -> convertTo(outOps, e)));
            if (input instanceof Map<?, ?> map) {
                return outOps.createMap(map.entrySet().stream()
                        .map(e -> Pair.of(convertTo(outOps, e.getKey()), convertTo(outOps, e.getValue()))));
            }
            return outOps.empty();
        }

        @Override
        public DataResult<Number> getNumberValue(Object input) {
            if (input instanceof Number n)
                return DataResult.success(n);
            if (input instanceof PolyVal pv)
                return DataResult.success(numberFor(pv.key(), rgb));
            return DataResult.error(() -> "Not a number: " + input);
        }

        @Override
        public Object createNumeric(Number i) {
            return i;
        }

        @Override
        public DataResult<Boolean> getBooleanValue(Object input) {
            if (input instanceof Boolean b)
                return DataResult.success(b);
            if (input instanceof PolyVal)
                return DataResult.success(Boolean.FALSE);
            return DataResult.error(() -> "Not a boolean: " + input);
        }

        @Override
        public Object createBoolean(boolean value) {
            return value;
        }

        @Override
        public DataResult<String> getStringValue(Object input) {
            if (input instanceof String s)
                return DataResult.success(s);
            if (input instanceof PolyVal pv)
                return DataResult.success(stringFor(pv.key(), pv.parentKey(), rgb));
            return DataResult.error(() -> "Not a string: " + input);
        }

        @Override
        public Object createString(String value) {
            return value;
        }

        @Override
        public DataResult<Object> mergeToList(Object list, Object value) {
            List<Object> out = new ArrayList<>();
            if (list instanceof List<?> existing)
                out.addAll(existing);
            else if (list != EMPTY)
                return DataResult.error(() -> "Not a list: " + list);
            out.add(value);
            return DataResult.success(out);
        }

        @Override
        public DataResult<Object> mergeToMap(Object map, Object key, Object value) {
            Map<Object, Object> out = new HashMap<>();
            if (map instanceof Map<?, ?> existing)
                out.putAll(existing);
            else if (map != EMPTY)
                return DataResult.error(() -> "Not a map: " + map);
            out.put(key, value);
            return DataResult.success(out);
        }

        @Override
        public DataResult<Stream<Pair<Object, Object>>> getMapValues(Object input) {
            if (input instanceof Map<?, ?> map) {
                return DataResult.success(map.entrySet().stream()
                        .map(e -> Pair.of((Object) e.getKey(), (Object) e.getValue())));
            }
            if (input instanceof PolyVal pv) {
                if (pv.depth() > MAX_DEPTH)
                    return DataResult.error(() -> "Max synthesis depth exceeded");
                return DataResult.success(Stream.empty());
            }
            return DataResult.error(() -> "Not a map: " + input);
        }

        @Override
        public DataResult<MapLike<Object>> getMap(Object input) {
            if (input instanceof Map<?, ?> map) {
                return DataResult.success(new MapLike<>() {
                    @Nullable
                    @Override
                    public Object get(Object key) {
                        return map.get(key);
                    }

                    @Nullable
                    @Override
                    public Object get(String key) {
                        return map.get(key);
                    }

                    @Override
                    public Stream<Pair<Object, Object>> entries() {
                        return map.entrySet().stream()
                                .map(e -> Pair.of((Object) e.getKey(), (Object) e.getValue()));
                    }
                });
            }
            if (input instanceof PolyVal pv) {
                if (pv.depth() > MAX_DEPTH)
                    return DataResult.error(() -> "Max synthesis depth exceeded");
                return DataResult.success(new MapLike<>() {
                    @Nullable
                    @Override
                    public Object get(Object key) {
                        return key instanceof String s ? get(s) : null;
                    }

                    @Nullable
                    @Override
                    public Object get(String key) {
                        if (pv.depth() == 0 && allowedTopKeys != null && !allowedTopKeys.contains(key))
                            return null;
                        return new PolyVal(key, pv.key(), pv.depth() + 1);
                    }

                    @Override
                    public Stream<Pair<Object, Object>> entries() {
                        return Stream.empty();
                    }
                });
            }
            return DataResult.error(() -> "Not a map: " + input);
        }

        @Override
        public Object createMap(Stream<Pair<Object, Object>> map) {
            Map<Object, Object> out = new HashMap<>();
            map.forEach(p -> out.put(p.getFirst(), p.getSecond()));
            return out;
        }

        @Override
        public DataResult<Stream<Object>> getStream(Object input) {
            if (input instanceof List<?> list)
                return DataResult.success(list.stream().map(e -> (Object) e));
            if (input instanceof PolyVal pv) {
                if (pv.depth() > MAX_DEPTH)
                    return DataResult.error(() -> "Max synthesis depth exceeded");
                String k = pv.key().toLowerCase(Locale.ROOT);
                if (k.contains("color") || k.contains("colour") || k.contains("rgb")) {
                    float r = ((rgb >> 16) & 0xFF) / 255.0F;
                    float g = ((rgb >> 8) & 0xFF) / 255.0F;
                    float b = (rgb & 0xFF) / 255.0F;
                    return DataResult.success(Stream.of(r, g, b));
                }
                if (k.contains("pos") || k.contains("vec") || k.contains("offset")
                        || k.contains("dir") || k.contains("vel") || k.contains("motion")
                        || k.equals("from") || k.equals("to")) {
                    return DataResult.success(Stream.of(0.0F, 0.0F, 0.0F));
                }
                return DataResult.success(Stream.empty());
            }
            return DataResult.error(() -> "Not a list: " + input);
        }

        @Override
        public DataResult<IntStream> getIntStream(Object input) {
            if (input instanceof PolyVal)
                return DataResult.success(IntStream.of(0, 0, 0));
            return DynamicOps.super.getIntStream(input);
        }

        @Override
        public Object createList(Stream<Object> input) {
            return input.toList();
        }

        @Override
        public Object remove(Object input, String key) {
            if (input instanceof Map<?, ?> map) {
                Map<Object, Object> copy = new HashMap<>(map);
                copy.remove(key);
                return copy;
            }
            return input;
        }

        private static Number numberFor(String rawKey, int rgb) {
            String k = rawKey.toLowerCase(Locale.ROOT);
            return switch (k) {
                case "r", "red", "from_r", "to_r" -> ((rgb >> 16) & 0xFF) / 255.0F;
                case "g", "green", "from_g", "to_g" -> ((rgb >> 8) & 0xFF) / 255.0F;
                case "b", "blue", "from_b", "to_b" -> (rgb & 0xFF) / 255.0F;
                case "a", "alpha" -> 1.0F;
                case "color", "colour", "rgb", "tint" -> rgb;
                case "argb" -> 0xFF000000 | rgb;
                case "lifetime", "duration", "age", "maxage", "max_age",
                        "lifespan", "life_span", "avgage", "avg_age", "ticks", "arrival_in_ticks" -> 20;
                case "diameter" -> 0.25F;
                case "delay", "gravity", "roll", "pitch", "yaw",
                        "x", "y", "z", "dx", "dy", "dz", "vx", "vy", "vz",
                        "posx", "posy", "posz", "pos_x", "pos_y", "pos_z",
                        "speed", "drag", "motion" -> 0;
                default -> 1;
            };
        }

        private static String stringFor(String rawKey, String rawParent, int rgb) {
            String k = rawKey.toLowerCase(Locale.ROOT);
            String p = rawParent.toLowerCase(Locale.ROOT);
            if (k.equals("axis"))
                return "y";
            if (k.equals("facing") || k.equals("direction") || k.equals("side"))
                return "up";
            if (k.equals("type") && p.contains("destination"))
                return "minecraft:block";
            if (k.contains("fluid") || (k.equals("id") && p.contains("fluid")))
                return "minecraft:water";
            if (k.contains("block") || (k.equals("name") && (p.contains("block") || p.contains("state"))))
                return "minecraft:amethyst_block";
            if (k.contains("item") || (k.equals("id") && p.contains("item")))
                return "minecraft:nether_star";
            if (k.contains("color") || k.contains("colour") || k.contains("hex"))
                return String.format("#%06X", rgb);
            return "minecraft:stone";
        }
    }
}
