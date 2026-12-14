package dev.watdafawx.foxstweaks.hologram.model.jar;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import dev.watdafawx.foxstweaks.hologram.model.ModelData;
import dev.watdafawx.foxstweaks.hologram.model.ModelPose;

/**
 * Imports GeckoLib / Bedrock {@code .geo.json} models (and their matching animations and textures) from a mod jar.
 *
 * <p>Follows GeckoLib's exact Bedrock-to-Minecraft conventions: X is negated for pivots, cube origins, and animation
 * translations; X and Y rotations are negated while Z stays positive; rotation order is ZYX ({@code Rz * Ry * Rx});
 * box and per-face UVs (including {@code uv_rotation} and {@code mirror}) match {@code BakedModelFactory} and
 * {@code GeoQuad}.
 */
public final class GeckoImporter implements JarImporter {
    private static final float UNIT = 1.0F / 16.0F;
    private static final float DEFAULT_MOLANG_LENGTH = 3.6F;
    private static final float MOLANG_STEP = 0.04F;
    private static final int MAX_MOLANG_SAMPLES = 300;
    private static final float MAX_ROT_STEP_DEG = 45.0F;
    private static final String[] TEXTURE_ROOTS = { "textures/entity/", "textures/block/", "textures/armor/", "textures/item/" };

    private enum Face {
        WEST("west"), EAST("east"), NORTH("north"), SOUTH("south"), UP("up"), DOWN("down");

        final String key;

        Face(String key) {
            this.key = key;
        }
    }

    @Override
    public String category() {
        return "GeckoLib";
    }

    @Override
    public List<Entry> list(AssetSource source) throws IOException {
        record RawEntry(String id, String ns, String path, String baseName, List<String> variants) {
        }

        List<RawEntry> raw = new ArrayList<>();
        Map<String, Integer> nameCounts = new HashMap<>();

        for (String ns : source.namespaces()) {
            List<String> geos = listGeoPaths(source, ns);
            if (geos.isEmpty())
                continue;
            List<String> textures = listCandidateTextures(source, ns);
            for (String geoPath : geos) {
                String stem = geoStem(geoPath);
                if (stem.isEmpty())
                    continue;
                List<String> variants = matchTextures(geoPath, stem, textures);
                String name = humanize(stem);
                raw.add(new RawEntry(ns + ":" + geoPath, ns, geoPath, name, variants));
                nameCounts.merge(name.toLowerCase(Locale.ROOT), 1, Integer::sum);
            }
        }

        List<Entry> out = new ArrayList<>(raw.size());
        for (RawEntry r : raw) {
            String name = r.baseName;
            if (nameCounts.getOrDefault(name.toLowerCase(Locale.ROOT), 0) > 1) {
                String disambig = disambiguator(r.ns, r.path);
                if (!disambig.isEmpty())
                    name = name + " (" + disambig + ")";
            }
            out.add(new Entry(r.id, name, r.variants));
        }
        out.sort(Comparator.comparing((Entry e) -> e.name().toLowerCase(Locale.ROOT)).thenComparing(Entry::id));
        return out;
    }

    @Override
    public Result build(AssetSource source, Entry entry, String variant, int tint) throws IOException {
        AssetId id = AssetId.parse(entry.id());
        String ns = id.namespace();
        String geoPath = id.path();
        String stem = geoStem(geoPath);

        String texPath = resolveTexturePath(source, ns, geoPath, stem, entry, variant);
        byte[] png = source.read(ns, texPath);
        if (png == null)
            throw new IOException("Texture not found: " + ns + ":" + texPath);
        byte[] mcmeta = source.read(ns, texPath + ".mcmeta");

        JsonObject root = source.json(ns, geoPath);
        if (root == null)
            throw new IOException("Geometry file not found: " + entry.id());

        ModelBuilder builder = new ModelBuilder();
        builder.blockAnchored(false);
        int textureIndex = builder.texture(ns + ":" + texPath, png, mcmeta);

        GeoDoc geo = parseGeometry(root);
        float texW = geo.texW > 0 ? geo.texW : 64.0F;
        float texH = geo.texH > 0 ? geo.texH : 64.0F;
        if (geo.bones.isEmpty())
            throw new IOException("The GeckoLib model has no bones: " + entry.name());

        List<RawBone> ordered = sortBones(geo.bones);
        if (ordered.size() > ModelData.MAX_NODES)
            throw new IOException("Too many bones (" + ordered.size() + ", max " + ModelData.MAX_NODES + ")");

        Map<String, BuiltBone> builtByName = new LinkedHashMap<>();
        Map<String, BuiltBone> builtByLower = new HashMap<>();
        int[] budgets = { ModelData.MAX_VERTICES, ModelData.MAX_TRIANGLES };

        for (RawBone rb : ordered) {
            BuiltBone parent = rb.parent != null ? builtByName.get(rb.parent) : null;
            int parentIndex = parent != null ? parent.nodeIndex : -1;
            float px = -rb.pivot[0] * UNIT;
            float py = rb.pivot[1] * UNIT;
            float pz = rb.pivot[2] * UNIT;
            float tx = parent != null ? px - parent.geoPivot[0] : px;
            float ty = parent != null ? py - parent.geoPivot[1] : py;
            float tz = parent != null ? pz - parent.geoPivot[2] : pz;
            float rxDeg = -rb.rotation[0];
            float ryDeg = -rb.rotation[1];
            float rzDeg = rb.rotation[2];
            float[] q = ModelPose.eulerZyx(rxDeg, ryDeg, rzDeg);
            int nodeIndex = builder.node(rb.name, parentIndex, tx, ty, tz, q[0], q[1], q[2], q[3]);
            BuiltBone built = new BuiltBone(rb.name, nodeIndex, new float[] { px, py, pz },
                    new float[] { tx, ty, tz }, new float[] { rxDeg, ryDeg, rzDeg });
            builtByName.putIfAbsent(rb.name, built);
            builtByLower.putIfAbsent(rb.name.toLowerCase(Locale.ROOT), built);

            if (!rb.neverRender && rb.cubes != null) {
                for (JsonElement ce : rb.cubes) {
                    if (!ce.isJsonObject())
                        continue;
                    emitCube(builder, built, rb, ce.getAsJsonObject(), textureIndex, texW, texH, budgets);
                }
            }
        }

        loadAnimations(source, ns, geoPath, stem, builtByName, builtByLower, builder);

        ModelData model = builder.build();
        String defaultAnim = pickIdleAnimation(model.animations);
        return new Result(model, defaultAnim, builder.warnings());
    }

    // ---------------------------------------------------------------- listing & texture matching

    private static List<String> listGeoPaths(AssetSource source, String ns) {
        Set<String> seen = new HashSet<>();
        List<String> out = new ArrayList<>();
        for (String prefix : new String[] { "geo/", "geckolib/models/" }) {
            for (String path : source.list(ns, prefix, ".geo.json")) {
                if (seen.add(path))
                    out.add(path);
            }
        }
        return out;
    }

    private static List<String> listCandidateTextures(AssetSource source, String ns) {
        List<String> out = new ArrayList<>();
        for (String root : TEXTURE_ROOTS)
            out.addAll(source.list(ns, root, ".png"));
        return out;
    }

    private static List<String> matchTextures(String geoPath, String stem, List<String> textures) {
        String lowerStem = stem.toLowerCase(Locale.ROOT);
        String geoHint = folderHint(geoPath);

        record Candidate(String variant, int matchRank, int folderRank, int extraLen) {
        }

        List<Candidate> hits = new ArrayList<>();
        for (String tex : textures) {
            if (!tex.startsWith("textures/") || !tex.endsWith(".png"))
                continue;
            String fileStem = fileStem(tex).toLowerCase(Locale.ROOT);
            String parentDir = parentDirName(tex).toLowerCase(Locale.ROOT);
            int matchRank;
            if (fileStem.equals(lowerStem)) {
                matchRank = 0;
            } else if (fileStem.startsWith(lowerStem + "_") || fileStem.startsWith(lowerStem + "-")) {
                matchRank = 1;
            } else if (fileStem.startsWith(lowerStem)) {
                matchRank = 2;
            } else if (parentDir.equals(lowerStem)) {
                matchRank = 3;
            } else {
                continue;
            }
            String variant = tex.substring("textures/".length(), tex.length() - ".png".length());
            int folderRank = folderPriority(tex, geoHint);
            hits.add(new Candidate(variant, matchRank, folderRank, Math.max(0, fileStem.length() - lowerStem.length())));
        }
        hits.sort(Comparator.comparingInt(Candidate::matchRank)
                .thenComparingInt(Candidate::folderRank)
                .thenComparingInt(Candidate::extraLen)
                .thenComparing(Candidate::variant));
        List<String> variants = new ArrayList<>(hits.size());
        for (Candidate c : hits)
            variants.add(c.variant);
        return variants;
    }

    private static String resolveTexturePath(AssetSource source, String ns, String geoPath, String stem,
                                             Entry entry, String variant) throws IOException {
        if (variant != null && !variant.isEmpty()) {
            if (variant.startsWith("textures/") && variant.endsWith(".png"))
                return variant;
            return "textures/" + variant + ".png";
        }
        List<String> variants = entry.variants();
        if (variants == null || variants.isEmpty())
            variants = matchTextures(geoPath, stem, listCandidateTextures(source, ns));
        if (variants.isEmpty())
            throw new IOException("No matching texture found for " + entry.name());
        String best = variants.get(0);
        if (best.startsWith("textures/") && best.endsWith(".png"))
            return best;
        return "textures/" + best + ".png";
    }

    private static String folderHint(String geoPath) {
        String lower = geoPath.toLowerCase(Locale.ROOT);
        if (lower.contains("/entity/"))
            return "entity";
        if (lower.contains("/block/"))
            return "block";
        if (lower.contains("/armor/"))
            return "armor";
        if (lower.contains("/item/"))
            return "item";
        return "";
    }

    private static int folderPriority(String texPath, String geoHint) {
        String cat = "";
        if (texPath.startsWith("textures/entity/"))
            cat = "entity";
        else if (texPath.startsWith("textures/block/"))
            cat = "block";
        else if (texPath.startsWith("textures/armor/"))
            cat = "armor";
        else if (texPath.startsWith("textures/item/"))
            cat = "item";
        if (!geoHint.isEmpty() && geoHint.equals(cat))
            return 0;
        return switch (cat) {
            case "entity" -> 1;
            case "block" -> 2;
            case "armor" -> 3;
            case "item" -> 4;
            default -> 5;
        };
    }

    private static String geoStem(String geoPath) {
        int slash = geoPath.lastIndexOf('/');
        String file = slash >= 0 ? geoPath.substring(slash + 1) : geoPath;
        if (file.endsWith(".geo.json"))
            return file.substring(0, file.length() - ".geo.json".length());
        if (file.endsWith(".json"))
            return file.substring(0, file.length() - ".json".length());
        return file;
    }

    private static String fileStem(String path) {
        int slash = path.lastIndexOf('/');
        String file = slash >= 0 ? path.substring(slash + 1) : path;
        int dot = file.lastIndexOf('.');
        return dot >= 0 ? file.substring(0, dot) : file;
    }

    private static String parentDirName(String path) {
        int last = path.lastIndexOf('/');
        if (last <= 0)
            return "";
        int prev = path.lastIndexOf('/', last - 1);
        return prev >= 0 ? path.substring(prev + 1, last) : path.substring(0, last);
    }

    private static String disambiguator(String ns, String path) {
        String sub = path;
        if (sub.startsWith("geo/"))
            sub = sub.substring("geo/".length());
        else if (sub.startsWith("geckolib/models/"))
            sub = sub.substring("geckolib/models/".length());
        int slash = sub.lastIndexOf('/');
        return slash > 0 ? ns + "/" + sub.substring(0, slash) : ns;
    }

    private static String humanize(String stem) {
        StringBuilder sb = new StringBuilder(stem.length());
        boolean cap = true;
        for (int i = 0; i < stem.length(); i++) {
            char c = stem.charAt(i);
            if (c == '_' || c == '-' || c == '/' || c == '.') {
                if (!sb.isEmpty() && sb.charAt(sb.length() - 1) != ' ')
                    sb.append(' ');
                cap = true;
            } else {
                sb.append(cap ? Character.toUpperCase(c) : c);
                cap = false;
            }
        }
        return sb.toString().trim();
    }

    // ---------------------------------------------------------------- geometry parsing

    private record GeoDoc(float texW, float texH, List<RawBone> bones) {
    }

    private static final class RawBone {
        final String name;
        final String parent;
        final float[] pivot;
        final float[] rotation;
        final float inflate;
        final boolean mirror;
        final boolean neverRender;
        final JsonArray cubes;

        RawBone(String name, String parent, float[] pivot, float[] rotation, float inflate, boolean mirror,
                boolean neverRender, JsonArray cubes) {
            this.name = name;
            this.parent = parent;
            this.pivot = pivot;
            this.rotation = rotation;
            this.inflate = inflate;
            this.mirror = mirror;
            this.neverRender = neverRender;
            this.cubes = cubes;
        }
    }

    private static final class BuiltBone {
        final String name;
        final int nodeIndex;
        final float[] geoPivot;
        final float[] restLocal;
        final float[] restRotDeg;

        BuiltBone(String name, int nodeIndex, float[] geoPivot, float[] restLocal, float[] restRotDeg) {
            this.name = name;
            this.nodeIndex = nodeIndex;
            this.geoPivot = geoPivot;
            this.restLocal = restLocal;
            this.restRotDeg = restRotDeg;
        }
    }

    private static GeoDoc parseGeometry(JsonObject root) throws IOException {
        JsonObject geom = null;
        float texW = 64.0F, texH = 64.0F;

        if (root.has("minecraft:geometry") && root.get("minecraft:geometry").isJsonArray()) {
            JsonArray arr = root.getAsJsonArray("minecraft:geometry");
            for (JsonElement e : arr) {
                if (e.isJsonObject() && e.getAsJsonObject().has("bones")) {
                    geom = e.getAsJsonObject();
                    break;
                }
            }
            if (geom == null && !arr.isEmpty() && arr.get(0).isJsonObject())
                geom = arr.get(0).getAsJsonObject();
            if (geom != null && geom.has("description") && geom.get("description").isJsonObject()) {
                JsonObject desc = geom.getAsJsonObject("description");
                texW = readFloat(desc, "texture_width", 64.0F);
                texH = readFloat(desc, "texture_height", 64.0F);
            }
        } else {
            for (var entry : root.entrySet()) {
                if (entry.getKey().startsWith("geometry.") && entry.getValue().isJsonObject()) {
                    geom = entry.getValue().getAsJsonObject();
                    texW = readFloat(geom, "texturewidth", readFloat(geom, "texture_width", 64.0F));
                    texH = readFloat(geom, "textureheight", readFloat(geom, "texture_height", 64.0F));
                    break;
                }
            }
        }

        if (geom == null)
            throw new IOException("Not a Bedrock geometry file");

        List<RawBone> bones = new ArrayList<>();
        if (geom.has("bones") && geom.get("bones").isJsonArray()) {
            int idx = 0;
            for (JsonElement be : geom.getAsJsonArray("bones")) {
                if (!be.isJsonObject())
                    continue;
                JsonObject bo = be.getAsJsonObject();
                String name = readString(bo, "name", "bone_" + idx++);
                String parent = readString(bo, "parent", null);
                if (parent != null && parent.isEmpty())
                    parent = null;
                float[] pivot = readVec3(bo.get("pivot"), 0.0F);
                float[] rotation = readVec3(bo.get("rotation"), 0.0F);
                float inflate = readFloat(bo, "inflate", 0.0F);
                boolean mirror = readBool(bo, "mirror", false);
                boolean neverRender = readBool(bo, "neverRender", false);
                JsonArray cubes = bo.has("cubes") && bo.get("cubes").isJsonArray() ? bo.getAsJsonArray("cubes") : null;
                bones.add(new RawBone(name, parent, pivot, rotation, inflate, mirror, neverRender, cubes));
            }
        }
        return new GeoDoc(texW, texH, bones);
    }

    /** Parents always come before their children, matching {@link ModelData#validate()}. */
    private static List<RawBone> sortBones(List<RawBone> raw) {
        Map<String, RawBone> byName = new LinkedHashMap<>();
        for (RawBone b : raw)
            byName.putIfAbsent(b.name, b);

        List<RawBone> ordered = new ArrayList<>(raw.size());
        Set<String> emitted = new HashSet<>();
        Set<String> visiting = new HashSet<>();

        for (RawBone b : raw)
            emitTopo(b, byName, emitted, visiting, ordered);
        return ordered;
    }

    private static void emitTopo(RawBone b, Map<String, RawBone> byName, Set<String> emitted,
                                 Set<String> visiting, List<RawBone> ordered) {
        if (emitted.contains(b.name))
            return;
        if (!visiting.add(b.name))
            return;
        if (b.parent != null) {
            RawBone parent = byName.get(b.parent);
            if (parent != null && !emitted.contains(parent.name) && !visiting.contains(parent.name))
                emitTopo(parent, byName, emitted, visiting, ordered);
        }
        visiting.remove(b.name);
        if (emitted.add(b.name))
            ordered.add(b);
    }

    // ---------------------------------------------------------------- cube geometry

    private static void emitCube(ModelBuilder builder, BuiltBone bone, RawBone rawBone, JsonObject cube,
                                 int textureIndex, float texW, float texH, int[] budgets) throws IOException {
        if (!cube.has("origin") || !cube.has("size"))
            return;
        float[] origin = readVec3(cube.get("origin"), 0.0F);
        float[] size = readVec3(cube.get("size"), 0.0F);
        float inflate = (cube.has("inflate") ? readFloat(cube, "inflate", 0.0F) : rawBone.inflate) * UNIT;
        boolean mirror = cube.has("mirror") ? readBool(cube, "mirror", false) : rawBone.mirror;

        float x0 = -(origin[0] + size[0]) * UNIT - inflate;
        float y0 = origin[1] * UNIT - inflate;
        float z0 = origin[2] * UNIT - inflate;
        float x1 = -origin[0] * UNIT + inflate;
        float y1 = (origin[1] + size[1]) * UNIT + inflate;
        float z1 = (origin[2] + size[2]) * UNIT + inflate;

        // VertexSet order matching GeckoLib BakedModelFactory$VertexSet:
        // 0:blb 1:brb 2:tlb 3:trb 4:tlf 5:trf 6:blf 7:brf
        float[][] v = {
                { x0, y0, z0 }, { x0, y0, z1 }, { x0, y1, z0 }, { x0, y1, z1 },
                { x1, y1, z0 }, { x1, y1, z1 }, { x1, y0, z0 }, { x1, y0, z1 }
        };

        float[] cubeRot = readVec3(cube.get("rotation"), 0.0F);
        if (cubeRot[0] != 0.0F || cubeRot[1] != 0.0F || cubeRot[2] != 0.0F) {
            float[] rawPivot = readVec3(cube.get("pivot"), 0.0F);
            float cpx = -rawPivot[0] * UNIT, cpy = rawPivot[1] * UNIT, cpz = rawPivot[2] * UNIT;
            float[] q = ModelPose.eulerZyx(-cubeRot[0], -cubeRot[1], cubeRot[2]);
            float[] mat = new float[16];
            ModelPose.compose(mat, 0, 0, 0, q[0], q[1], q[2], q[3], 1, 1, 1);
            for (float[] p : v) {
                float dx = p[0] - cpx, dy = p[1] - cpy, dz = p[2] - cpz;
                p[0] = mat[0] * dx + mat[4] * dy + mat[8] * dz + cpx;
                p[1] = mat[1] * dx + mat[5] * dy + mat[9] * dz + cpy;
                p[2] = mat[2] * dx + mat[6] * dy + mat[10] * dz + cpz;
            }
        }

        // Express cube vertices in the bone's local space (origin at bone pivot).
        for (float[] p : v) {
            p[0] -= bone.geoPivot[0];
            p[1] -= bone.geoPivot[1];
            p[2] -= bone.geoPivot[2];
        }

        JsonElement uvElem = cube.get("uv");
        if (uvElem == null || uvElem.isJsonNull())
            return;

        if (uvElem.isJsonArray()) {
            float[] boxUv = readVec2(uvElem);
            float fx = (float) Math.floor(size[0]);
            float fy = (float) Math.floor(size[1]);
            float fz = (float) Math.floor(size[2]);
            for (Face face : Face.values()) {
                float[] uv = boxUv(face, boxUv[0], boxUv[1], fx, fy, fz);
                emitQuad(builder, bone.nodeIndex, v, face, true, mirror,
                        uv[0], uv[1], uv[2], uv[3], 0, texW, texH, textureIndex, budgets);
            }
        } else if (uvElem.isJsonObject()) {
            JsonObject uvObj = uvElem.getAsJsonObject();
            for (Face face : Face.values()) {
                JsonElement fe = uvObj.get(face.key);
                if (fe == null || !fe.isJsonObject())
                    continue;
                JsonObject fo = fe.getAsJsonObject();
                if (!fo.has("uv") || !fo.get("uv").isJsonArray())
                    continue;
                float[] uv = readVec2(fo.get("uv"));
                float[] uvSize = fo.has("uv_size") && fo.get("uv_size").isJsonArray()
                        ? readVec2(fo.get("uv_size")) : new float[] { 0.0F, 0.0F };
                int uvRot = Math.floorMod(readInt(fo, "uv_rotation", 0) / 90, 4);
                emitQuad(builder, bone.nodeIndex, v, face, false, mirror,
                        uv[0], uv[1], uvSize[0], uvSize[1], uvRot, texW, texH, textureIndex, budgets);
            }
        }
    }

    /** Returns {u, v, uSize, vSize} in texture pixels, matching GeckoLib's {@code BakedModelFactory.buildQuad}. */
    private static float[] boxUv(Face face, float ou, float ov, float fx, float fy, float fz) {
        return switch (face) {
            case WEST -> new float[] { ou + fz + fx, ov + fz, fz, fy };
            case EAST -> new float[] { ou, ov + fz, fz, fy };
            case NORTH -> new float[] { ou + fz, ov + fz, fx, fy };
            case SOUTH -> new float[] { ou + fz + fx + fz, ov + fz, fx, fy };
            case UP -> new float[] { ou + fz, ov, fx, fz };
            case DOWN -> new float[] { ou + fz + fx, ov + fz, fx, -fz };
        };
    }

    private static void emitQuad(ModelBuilder builder, int nodeIndex, float[][] v, Face face, boolean isBoxUv,
                                 boolean mirror, float u, float tv, float uSize, float vSize, int uvRot,
                                 float texW, float texH, int textureIndex, int[] budgets) throws IOException {
        int[] indices = quadVertexIndices(face, isBoxUv, mirror);
        float[] pos = new float[12];
        for (int i = 0; i < 4; i++) {
            float[] c = v[indices[i]];
            pos[i * 3] = c[0];
            pos[i * 3 + 1] = c[1];
            pos[i * 3 + 2] = c[2];
        }
        if (isDegenerate(pos))
            return;

        if (budgets[0] < 4 || budgets[1] < 2)
            throw new IOException("Model exceeds vertex or triangle limit");
        budgets[0] -= 4;
        budgets[1] -= 2;

        float u0 = u / texW;
        float u1 = (u + uSize) / texW;
        float v0 = tv / texH;
        float v1 = (tv + vSize) / texH;
        if (!mirror) {
            float tmp = u1;
            u1 = u0;
            u0 = tmp;
        }
        float[] uvs = rotateUvs(u0, v0, u1, v1, uvRot);
        builder.quad(nodeIndex, pos, uvs, textureIndex, 0xFFFFFFFF, true, false);
    }

    /** Vertex indices into {blb, brb, tlb, trb, tlf, trf, blf, brf}, matching GeckoLib's VertexSet. */
    private static int[] quadVertexIndices(Face face, boolean isBoxUv, boolean mirror) {
        return switch (face) {
            case WEST -> mirror ? new int[] { 4, 5, 7, 6 } : new int[] { 3, 2, 0, 1 };
            case EAST -> mirror ? new int[] { 3, 2, 0, 1 } : new int[] { 4, 5, 7, 6 };
            case NORTH -> new int[] { 2, 4, 6, 0 };
            case SOUTH -> new int[] { 5, 3, 1, 7 };
            case UP -> (mirror && !isBoxUv) ? new int[] { 0, 6, 7, 1 } : new int[] { 3, 5, 4, 2 };
            case DOWN -> (mirror && !isBoxUv) ? new int[] { 3, 5, 4, 2 } : new int[] { 0, 6, 7, 1 };
        };
    }

    private static float[] rotateUvs(float u0, float v0, float u1, float v1, int turns) {
        return switch (turns) {
            case 1 -> new float[] { u1, v0, u1, v1, u0, v1, u0, v0 };
            case 2 -> new float[] { u1, v1, u0, v1, u0, v0, u1, v0 };
            case 3 -> new float[] { u0, v1, u0, v0, u1, v0, u1, v1 };
            default -> new float[] { u0, v0, u1, v0, u1, v1, u0, v1 };
        };
    }

    private static boolean isDegenerate(float[] p) {
        float ux = p[3] - p[0], uy = p[4] - p[1], uz = p[5] - p[2];
        float vx = p[6] - p[0], vy = p[7] - p[1], vz = p[8] - p[2];
        float cx = uy * vz - uz * vy, cy = uz * vx - ux * vz, cz = ux * vy - uy * vx;
        if (cx * cx + cy * cy + cz * cz >= 1.0E-18F)
            return false;
        vx = p[9] - p[0];
        vy = p[10] - p[1];
        vz = p[11] - p[2];
        cx = uy * vz - uz * vy;
        cy = uz * vx - ux * vz;
        cz = ux * vy - uy * vx;
        return cx * cx + cy * cy + cz * cz < 1.0E-18F;
    }

    // ---------------------------------------------------------------- animations

    private record KeySample(float time, MolangExpr x, MolangExpr y, MolangExpr z, boolean stepIn, boolean stepOut) {
        boolean usesTime() {
            return this.x.usesTime() || this.y.usesTime() || this.z.usesTime();
        }
    }

    private record ParsedChannel(BuiltBone bone, int path, List<KeySample> keys, boolean usesTime) {
    }

    private static void loadAnimations(AssetSource source, String ns, String geoPath, String stem,
                                       Map<String, BuiltBone> builtByName, Map<String, BuiltBone> builtByLower,
                                       ModelBuilder builder) throws IOException {
        JsonObject animFile = findAnimationJson(source, ns, stem, builtByName, builtByLower);
        if (animFile == null || !animFile.has("animations") || !animFile.get("animations").isJsonObject())
            return;

        JsonObject animations = animFile.getAsJsonObject("animations");
        int[] keyBudget = { ModelData.MAX_KEYS };

        for (var animEntry : animations.entrySet()) {
            if (builder.animations().size() >= ModelData.MAX_ANIMATIONS) {
                builder.warn("Skipped extra animations past the " + ModelData.MAX_ANIMATIONS + " animation cap");
                break;
            }
            if (!animEntry.getValue().isJsonObject())
                continue;
            String animName = animEntry.getKey();
            JsonObject ao = animEntry.getValue().getAsJsonObject();
            ModelData.Animation anim = parseAnimation(animName, ao, builtByName, builtByLower, builder, keyBudget);
            if (anim != null && !anim.channels.isEmpty())
                builder.animations().add(anim);
        }
    }

    private static JsonObject findAnimationJson(AssetSource source, String ns, String stem,
                                                Map<String, BuiltBone> builtByName,
                                                Map<String, BuiltBone> builtByLower) throws IOException {
        List<String> allAnims = new ArrayList<>();
        allAnims.addAll(source.list(ns, "animations/", ".json"));
        allAnims.addAll(source.list(ns, "geckolib/animations/", ".json"));
        if (allAnims.isEmpty())
            return null;

        String lower = stem.toLowerCase(Locale.ROOT);
        String[] exactSuffixes = {
                lower + ".animation.json",
                lower + "_animations.json",
                lower + "_animation.json",
                lower + ".json"
        };
        for (String suffix : exactSuffixes) {
            for (String path : allAnims) {
                String file = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
                if (file.equals(suffix)) {
                    JsonObject obj = readJsonQuietly(source, ns, path);
                    if (obj != null)
                        return obj;
                }
            }
        }

        // Suffix fallback for variant geos sharing an animation file (e.g. blazing_weald_walker -> weald_walker_animations.json).
        for (String path : allAnims) {
            String base = animationBaseName(path);
            if (base.length() < 5 || !lower.endsWith("_" + base))
                continue;
            JsonObject obj = readJsonQuietly(source, ns, path);
            if (obj != null && matchesAnyBone(obj, builtByName, builtByLower))
                return obj;
        }
        return null;
    }

    private static String animationBaseName(String path) {
        String file = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        for (String suffix : new String[] { ".animation.json", "_animations.json", "_animation.json", ".json" }) {
            if (file.endsWith(suffix))
                return file.substring(0, file.length() - suffix.length());
        }
        return file;
    }

    private static boolean matchesAnyBone(JsonObject animFile, Map<String, BuiltBone> byName,
                                          Map<String, BuiltBone> byLower) {
        if (!animFile.has("animations") || !animFile.get("animations").isJsonObject())
            return false;
        for (var ae : animFile.getAsJsonObject("animations").entrySet()) {
            if (!ae.getValue().isJsonObject())
                continue;
            JsonObject ao = ae.getValue().getAsJsonObject();
            if (!ao.has("bones") || !ao.get("bones").isJsonObject())
                continue;
            for (String bone : ao.getAsJsonObject("bones").keySet()) {
                if (byName.containsKey(bone) || byLower.containsKey(bone.toLowerCase(Locale.ROOT)))
                    return true;
            }
        }
        return false;
    }

    private static JsonObject readJsonQuietly(AssetSource source, String ns, String path) {
        try {
            return source.json(ns, path);
        } catch (IOException e) {
            return null;
        }
    }

    private static ModelData.Animation parseAnimation(String animName, JsonObject ao,
                                                      Map<String, BuiltBone> byName, Map<String, BuiltBone> byLower,
                                                      ModelBuilder builder, int[] keyBudget) {
        if (!ao.has("bones") || !ao.get("bones").isJsonObject())
            return null;

        float declaredLength = readFloat(ao, "animation_length", 0.0F);
        if (!Float.isFinite(declaredLength) || declaredLength < 0.0F)
            declaredLength = 0.0F;

        List<ParsedChannel> parsed = new ArrayList<>();
        float maxTime = declaredLength;
        boolean anyUsesTime = false;

        JsonObject bones = ao.getAsJsonObject("bones");
        for (var boneEntry : bones.entrySet()) {
            if (!boneEntry.getValue().isJsonObject())
                continue;
            String boneName = boneEntry.getKey();
            BuiltBone bone = byName.get(boneName);
            if (bone == null)
                bone = byLower.get(boneName.toLowerCase(Locale.ROOT));
            if (bone == null)
                continue;

            JsonObject bo = boneEntry.getValue().getAsJsonObject();
            for (int path = 0; path < 3; path++) {
                String key = path == ModelData.PATH_TRANSLATION ? "position"
                        : path == ModelData.PATH_ROTATION ? "rotation" : "scale";
                if (!bo.has(key))
                    continue;
                double defVal = path == ModelData.PATH_SCALE ? 1.0 : 0.0;
                try {
                    List<KeySample> samples = parseKeyframes(bo.get(key), defVal);
                    if (samples.isEmpty())
                        continue;
                    boolean usesTime = false;
                    for (KeySample ks : samples) {
                        maxTime = Math.max(maxTime, ks.time);
                        usesTime |= ks.usesTime();
                    }
                    anyUsesTime |= usesTime;
                    parsed.add(new ParsedChannel(bone, path, samples, usesTime));
                } catch (IllegalArgumentException e) {
                    builder.warn("Skipped " + animName + " (" + boneName + "." + key + "): " + e.getMessage());
                }
            }
        }

        if (parsed.isEmpty())
            return null;

        float length = maxTime;
        if (length <= 0.0F && anyUsesTime)
            length = DEFAULT_MOLANG_LENGTH;
        length = Math.min(length, ModelData.MAX_SECONDS);

        ModelData.Animation anim = new ModelData.Animation();
        anim.name = animName.length() > ModelData.MAX_NAME ? animName.substring(0, ModelData.MAX_NAME) : animName;
        anim.loop = parseLoop(ao.get("loop"));
        anim.length = length;

        for (ParsedChannel pc : parsed) {
            if (anim.channels.size() >= ModelData.MAX_CHANNELS) {
                builder.warn("Skipped extra channels in animation " + anim.name);
                break;
            }
            ModelData.Channel ch = bakeChannel(pc, length, keyBudget);
            if (ch != null)
                anim.channels.add(ch);
            else
                builder.warn("Skipped animation channel due to keyframe cap in " + anim.name);
        }

        for (ModelData.Channel c : anim.channels)
            if (c.times.length > 0)
                anim.length = Math.min(ModelData.MAX_SECONDS, Math.max(anim.length, c.times[c.times.length - 1]));
        return anim;
    }

    private static int parseLoop(JsonElement elem) {
        if (elem == null || elem.isJsonNull())
            return ModelData.LOOP_ONCE;
        if (elem.isJsonPrimitive()) {
            JsonPrimitive p = elem.getAsJsonPrimitive();
            if (p.isBoolean())
                return p.getAsBoolean() ? ModelData.LOOP_LOOP : ModelData.LOOP_ONCE;
            String s = p.getAsString().trim().toLowerCase(Locale.ROOT);
            if (s.equals("true") || s.equals("loop"))
                return ModelData.LOOP_LOOP;
            if (s.equals("hold_on_last_frame") || s.equals("hold"))
                return ModelData.LOOP_HOLD;
        }
        return ModelData.LOOP_ONCE;
    }

    private static List<KeySample> parseKeyframes(JsonElement elem, double defaultVal) {
        if (elem == null || elem.isJsonNull())
            return List.of();
        if (elem.isJsonPrimitive() || elem.isJsonArray()) {
            MolangExpr[] v = parseVec3Expr(elem, defaultVal);
            return List.of(new KeySample(0.0F, v[0], v[1], v[2], false, false));
        }
        if (!elem.isJsonObject())
            throw new IllegalArgumentException("Malformed keyframe container");
        JsonObject obj = elem.getAsJsonObject();
        if (obj.has("vector") || obj.has("pre") || obj.has("post")) {
            List<KeySample> single = new ArrayList<>();
            addKeyframeObject(0.0F, obj, defaultVal, single);
            return single;
        }

        List<KeySample> out = new ArrayList<>();
        for (var entry : obj.entrySet()) {
            float t;
            try {
                t = Float.parseFloat(entry.getKey().trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Invalid keyframe time '" + entry.getKey() + "'");
            }
            if (!Float.isFinite(t) || t < 0.0F)
                t = 0.0F;
            t = Math.min(t, ModelData.MAX_SECONDS);
            JsonElement val = entry.getValue();
            if (val.isJsonPrimitive() || val.isJsonArray()) {
                MolangExpr[] v = parseVec3Expr(val, defaultVal);
                out.add(new KeySample(t, v[0], v[1], v[2], false, false));
            } else if (val.isJsonObject()) {
                addKeyframeObject(t, val.getAsJsonObject(), defaultVal, out);
            } else {
                throw new IllegalArgumentException("Unsupported keyframe value at t=" + t);
            }
        }
        out.sort(Comparator.comparingDouble(k -> k.time));
        return out;
    }

    private static void addKeyframeObject(float t, JsonObject obj, double defaultVal, List<KeySample> out) {
        String easing = readString(obj, "easing", "");
        String lerpMode = readString(obj, "lerp_mode", "");
        boolean stepIn = easing.equalsIgnoreCase("step");
        boolean stepOut = lerpMode.equalsIgnoreCase("step");

        if (obj.has("vector")) {
            MolangExpr[] v = parseVec3Expr(obj.get("vector"), defaultVal);
            out.add(new KeySample(t, v[0], v[1], v[2], stepIn, stepOut));
            return;
        }
        boolean hasPre = obj.has("pre");
        boolean hasPost = obj.has("post");
        if (hasPre) {
            MolangExpr[] pre = parseVec3Expr(unwrapVec(obj.get("pre")), defaultVal);
            float preT = (hasPost && t > 0.0F) ? Math.max(0.0F, t - 0.001F) : t;
            out.add(new KeySample(preT, pre[0], pre[1], pre[2], stepIn, false));
        }
        if (hasPost) {
            MolangExpr[] post = parseVec3Expr(unwrapVec(obj.get("post")), defaultVal);
            out.add(new KeySample(t, post[0], post[1], post[2], false, stepOut));
        }
        if (!hasPre && !hasPost)
            throw new IllegalArgumentException("Keyframe object missing vector/pre/post");
    }

    private static JsonElement unwrapVec(JsonElement e) {
        if (e != null && e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            if (o.has("vector"))
                return o.get("vector");
        }
        return e;
    }

    private static MolangExpr[] parseVec3Expr(JsonElement elem, double defaultVal) {
        if (elem == null || elem.isJsonNull()) {
            MolangExpr c = MolangExpr.constant(defaultVal);
            return new MolangExpr[] { c, c, c };
        }
        if (elem.isJsonPrimitive()) {
            MolangExpr s = parseScalarExpr(elem);
            return new MolangExpr[] { s, s, s };
        }
        if (elem.isJsonArray()) {
            JsonArray arr = elem.getAsJsonArray();
            if (arr.isEmpty()) {
                MolangExpr c = MolangExpr.constant(defaultVal);
                return new MolangExpr[] { c, c, c };
            }
            if (arr.size() == 1) {
                MolangExpr s = parseScalarExpr(arr.get(0));
                return new MolangExpr[] { s, s, s };
            }
            MolangExpr x = parseScalarExpr(arr.get(0));
            MolangExpr y = arr.size() > 1 ? parseScalarExpr(arr.get(1)) : MolangExpr.constant(defaultVal);
            MolangExpr z = arr.size() > 2 ? parseScalarExpr(arr.get(2)) : MolangExpr.constant(defaultVal);
            return new MolangExpr[] { x, y, z };
        }
        throw new IllegalArgumentException("Expected number, string, or [x,y,z]");
    }

    private static MolangExpr parseScalarExpr(JsonElement elem) {
        if (elem == null || !elem.isJsonPrimitive())
            throw new IllegalArgumentException("Expected scalar value");
        JsonPrimitive p = elem.getAsJsonPrimitive();
        if (p.isNumber()) {
            double v = p.getAsDouble();
            if (!Double.isFinite(v))
                throw new IllegalArgumentException("Non-finite number");
            return MolangExpr.constant(v);
        }
        if (p.isString())
            return MolangExpr.parse(p.getAsString());
        throw new IllegalArgumentException("Unsupported primitive in keyframe");
    }

    private static ModelData.Channel bakeChannel(ParsedChannel pc, float length, int[] keyBudget) {
        List<Float> times = new ArrayList<>();
        List<float[]> values = new ArrayList<>();
        boolean allStep = true;

        if (pc.usesTime) {
            allStep = false;
            float step = Math.max(MOLANG_STEP, length / MAX_MOLANG_SAMPLES);
            List<Float> sampleTimes = buildSampleTimes(pc.keys, length, step);
            for (float t : sampleTimes) {
                float[] v = evalAt(pc.keys, t);
                appendSample(pc, t, v, false, times, values);
            }
        } else {
            List<KeySample> keys = pc.keys;
            int n = keys.size();
            boolean anyStep = false;
            boolean anyLinear = false;
            for (int i = 0; i + 1 < n; i++) {
                boolean segStep = keys.get(i).stepOut || keys.get(i + 1).stepIn;
                anyStep |= segStep;
                anyLinear |= !segStep;
            }
            allStep = anyStep && !anyLinear;

            for (int i = 0; i < n; i++) {
                KeySample ks = keys.get(i);
                float[] v = { (float) ks.x.eval(ks.time), (float) ks.y.eval(ks.time), (float) ks.z.eval(ks.time) };
                if (i > 0 && !allStep) {
                    KeySample prev = keys.get(i - 1);
                    boolean segStep = prev.stepOut || ks.stepIn;
                    if (segStep && ks.time > prev.time + 1.0E-4F) {
                        float holdT = Math.max(prev.time, ks.time - 1.0E-4F);
                        float[] pv = { (float) prev.x.eval(prev.time), (float) prev.y.eval(prev.time),
                                (float) prev.z.eval(prev.time) };
                        appendSample(pc, holdT, pv, true, times, values);
                    }
                    appendSample(pc, ks.time, v, segStep, times, values);
                } else {
                    appendSample(pc, ks.time, v, true, times, values);
                }
            }
        }

        if (times.isEmpty() || times.size() > keyBudget[0])
            return null;
        keyBudget[0] -= times.size();

        ModelData.Channel ch = new ModelData.Channel();
        ch.node = pc.bone.nodeIndex;
        ch.path = pc.path;
        ch.interp = allStep ? ModelData.INTERP_STEP : ModelData.INTERP_LINEAR;
        ch.times = new float[times.size()];
        int width = pc.path == ModelData.PATH_ROTATION ? 4 : 3;
        ch.values = new float[times.size() * width];

        for (int i = 0; i < times.size(); i++) {
            ch.times[i] = times.get(i);
            float[] v = values.get(i);
            if (pc.path == ModelData.PATH_ROTATION) {
                float[] q = ModelPose.eulerZyx(v[0], v[1], v[2]);
                System.arraycopy(q, 0, ch.values, i * 4, 4);
            } else {
                System.arraycopy(v, 0, ch.values, i * 3, 3);
            }
        }
        return ch;
    }

    private static List<Float> buildSampleTimes(List<KeySample> keys, float length, float step) {
        List<Float> out = new ArrayList<>();
        if (length <= 0.0F) {
            out.add(0.0F);
            return out;
        }
        int steps = Math.max(1, (int) Math.ceil(length / step));
        steps = Math.min(steps, MAX_MOLANG_SAMPLES);
        for (int i = 0; i <= steps; i++)
            out.add(i == steps ? length : (length * i) / steps);
        for (KeySample ks : keys) {
            if (ks.time > 0.0F && ks.time < length)
                out.add(ks.time);
        }
        out.sort(Float::compare);
        List<Float> dedup = new ArrayList<>(out.size());
        for (float t : out) {
            if (dedup.isEmpty() || t - dedup.get(dedup.size() - 1) > 1.0E-5F)
                dedup.add(t);
        }
        return dedup;
    }

    private static float[] evalAt(List<KeySample> keys, float t) {
        int n = keys.size();
        if (n == 1 || t <= keys.get(0).time) {
            KeySample k = keys.get(0);
            return new float[] { (float) k.x.eval(t), (float) k.y.eval(t), (float) k.z.eval(t) };
        }
        if (t >= keys.get(n - 1).time) {
            KeySample k = keys.get(n - 1);
            return new float[] { (float) k.x.eval(t), (float) k.y.eval(t), (float) k.z.eval(t) };
        }
        int idx = 0;
        for (int i = 0; i + 1 < n; i++) {
            if (keys.get(i).time <= t)
                idx = i;
            else
                break;
        }
        KeySample a = keys.get(idx);
        KeySample b = keys.get(idx + 1);
        float ax = (float) a.x.eval(t), ay = (float) a.y.eval(t), az = (float) a.z.eval(t);
        if (a.stepOut || b.stepIn)
            return new float[] { ax, ay, az };
        float span = b.time - a.time;
        float f = span > 1.0E-6F ? Math.max(0.0F, Math.min(1.0F, (t - a.time) / span)) : 0.0F;
        float bx = (float) b.x.eval(t), by = (float) b.y.eval(t), bz = (float) b.z.eval(t);
        return new float[] { ax + (bx - ax) * f, ay + (by - ay) * f, az + (bz - az) * f };
    }

    private static void appendSample(ParsedChannel pc, float t, float[] raw, boolean noSubdivide,
                                     List<Float> times, List<float[]> values) {
        float clampedT = Math.min(ModelData.MAX_SECONDS, Math.max(0.0F, t));
        if (!times.isEmpty() && clampedT < times.get(times.size() - 1))
            clampedT = times.get(times.size() - 1);

        float[] converted;
        if (pc.path == ModelData.PATH_TRANSLATION) {
            converted = new float[] {
                    pc.bone.restLocal[0] - raw[0] * UNIT,
                    pc.bone.restLocal[1] + raw[1] * UNIT,
                    pc.bone.restLocal[2] + raw[2] * UNIT
            };
        } else if (pc.path == ModelData.PATH_ROTATION) {
            converted = new float[] {
                    pc.bone.restRotDeg[0] - raw[0],
                    pc.bone.restRotDeg[1] - raw[1],
                    pc.bone.restRotDeg[2] + raw[2]
            };
            if (!noSubdivide && !times.isEmpty()) {
                float prevT = times.get(times.size() - 1);
                float[] prev = values.get(values.size() - 1);
                float delta = Math.max(Math.abs(converted[0] - prev[0]),
                        Math.max(Math.abs(converted[1] - prev[1]), Math.abs(converted[2] - prev[2])));
                int extra = Math.min(256, (int) Math.floor(delta / MAX_ROT_STEP_DEG));
                for (int s = 1; s <= extra; s++) {
                    float f = (float) s / (extra + 1);
                    times.add(prevT + (clampedT - prevT) * f);
                    values.add(new float[] {
                            prev[0] + (converted[0] - prev[0]) * f,
                            prev[1] + (converted[1] - prev[1]) * f,
                            prev[2] + (converted[2] - prev[2]) * f
                    });
                }
            }
        } else {
            converted = new float[] { raw[0], raw[1], raw[2] };
        }
        times.add(clampedT);
        values.add(converted);
    }

    private static String pickIdleAnimation(List<ModelData.Animation> animations) {
        String best = "";
        int bestScore = Integer.MAX_VALUE;
        for (ModelData.Animation a : animations) {
            String lower = a.name.toLowerCase(Locale.ROOT);
            int score;
            if (lower.equals("idle"))
                score = 0;
            else if (lower.endsWith(".idle") || lower.endsWith("_idle"))
                score = 1;
            else if (lower.contains("idle"))
                score = 2;
            else
                continue;
            if (score < bestScore) {
                bestScore = score;
                best = a.name;
            }
        }
        return best;
    }

    // ---------------------------------------------------------------- json helpers

    private static String readString(JsonObject obj, String key, String fallback) {
        JsonElement e = obj.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : fallback;
    }

    private static float readFloat(JsonObject obj, String key, float fallback) {
        JsonElement e = obj.get(key);
        if (e == null || !e.isJsonPrimitive())
            return fallback;
        try {
            float v = e.getAsFloat();
            return Float.isFinite(v) ? v : fallback;
        } catch (RuntimeException ex) {
            return fallback;
        }
    }

    private static int readInt(JsonObject obj, String key, int fallback) {
        JsonElement e = obj.get(key);
        if (e == null || !e.isJsonPrimitive())
            return fallback;
        try {
            return e.getAsInt();
        } catch (RuntimeException ex) {
            return fallback;
        }
    }

    private static boolean readBool(JsonObject obj, String key, boolean fallback) {
        JsonElement e = obj.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsBoolean() : fallback;
    }

    private static float[] readVec3(JsonElement elem, float fallback) {
        float[] v = { fallback, fallback, fallback };
        if (elem != null && elem.isJsonArray()) {
            JsonArray arr = elem.getAsJsonArray();
            for (int i = 0; i < 3 && i < arr.size(); i++) {
                try {
                    float f = arr.get(i).getAsFloat();
                    if (Float.isFinite(f))
                        v[i] = f;
                } catch (RuntimeException ignored) {
                }
            }
        }
        return v;
    }

    private static float[] readVec2(JsonElement elem) {
        float[] v = { 0.0F, 0.0F };
        if (elem != null && elem.isJsonArray()) {
            JsonArray arr = elem.getAsJsonArray();
            for (int i = 0; i < 2 && i < arr.size(); i++) {
                try {
                    float f = arr.get(i).getAsFloat();
                    if (Float.isFinite(f))
                        v[i] = f;
                } catch (RuntimeException ignored) {
                }
            }
        }
        return v;
    }
}
