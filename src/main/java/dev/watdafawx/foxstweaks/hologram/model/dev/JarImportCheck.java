package dev.watdafawx.foxstweaks.hologram.model.dev;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

import javax.imageio.ImageIO;

import dev.watdafawx.foxstweaks.hologram.model.ModelData;
import dev.watdafawx.foxstweaks.hologram.model.jar.AssetSource;
import dev.watdafawx.foxstweaks.hologram.model.jar.BlockImporter;
import dev.watdafawx.foxstweaks.hologram.model.jar.ItemImporter;
import dev.watdafawx.foxstweaks.hologram.model.jar.JarImporter;
import dev.watdafawx.foxstweaks.hologram.model.jar.JarImporters;
import dev.watdafawx.foxstweaks.hologram.model.jar.JarSource;

/**
 * The block and item importers' part of {@code modelSelfTest}: rotation and uvlock against vanilla's rules,
 * multipart states, door halves, extruded item sprites, all on tiny in-memory assets.
 *
 * <p>With the environment variable {@code JAR_SURVEY=1} it also bakes every block and item of real jars (vanilla's
 * resources and the mods under {@code JAR_SURVEY_MODS}, default {@code X:\Dev\Minecraft\foxs-tweaks}'s
 * {@code run*\mods}), prints how many bake without warnings, and renders a few to {@code build/jar-import-check}.
 */
public final class JarImportCheck {
    private static final String VANILLA = "X:/Dev/Minecraft/foxs-tweaks/build/moddev/artifacts/"
            + "neoforge-21.1.248-client-extra-aka-minecraft-resources.jar";

    private JarImportCheck() {
    }

    public static void run(BiConsumer<String, Boolean> check) throws Exception {
        synthetic(check);
        if ("1".equals(System.getenv("JAR_SURVEY")))
            survey();
    }

    // ---------------------------------------------------------------- in-memory checks

    private static void synthetic(BiConsumer<String, Boolean> check) throws Exception {
        MapSource s = new MapSource();
        s.put("m", "textures/block/t.png", png(4, 4, (x, y) -> 0xFF808080));
        String allFaces = faces("#t");
        s.put("m", "models/block/half.json", "{\"textures\":{\"t\":\"m:block/t\"},\"elements\":[{\"from\":[0,0,0],"
                + "\"to\":[16,8,8],\"faces\":" + allFaces + "}]}");
        s.put("m", "models/block/north.json", "{\"textures\":{\"t\":\"m:block/t\"},\"elements\":[{\"from\":[0,0,0],"
                + "\"to\":[16,16,16],\"faces\":{\"north\":{\"texture\":\"#t\"}}}]}");
        s.put("m", "blockstates/half.json", "{\"variants\":{"
                + "\"facing=east\":{\"model\":\"m:block/half\",\"y\":90,\"uvlock\":true},"
                + "\"facing=north\":{\"model\":\"m:block/half\"},"
                + "\"facing=south\":{\"model\":\"m:block/half\",\"y\":180,\"uvlock\":true},"
                + "\"facing=west\":{\"model\":\"m:block/half\",\"y\":270,\"uvlock\":true},"
                + "\"flip\":{\"model\":\"m:block/half\",\"x\":180,\"y\":90,\"uvlock\":true}}}");
        s.put("m", "blockstates/north.json", "{\"variants\":{\"\":{\"model\":\"m:block/north\",\"y\":90}}}");
        s.put("m", "blockstates/fence.json", "{\"multipart\":[{\"apply\":{\"model\":\"m:block/post\"}},"
                + "{\"when\":{\"north\":\"true\"},\"apply\":{\"model\":\"m:block/side\",\"uvlock\":true}},"
                + "{\"when\":{\"east\":\"true\"},\"apply\":{\"model\":\"m:block/side\",\"y\":90,\"uvlock\":true}},"
                + "{\"when\":{\"OR\":[{\"north\":\"true\"},{\"east\":\"true\"}]},\"apply\":{\"model\":\"m:block/side\",\"x\":180}}]}");
        s.put("m", "models/block/post.json", "{\"textures\":{\"t\":\"m:block/t\"},\"elements\":[{\"from\":[6,0,6],"
                + "\"to\":[10,16,10],\"faces\":" + allFaces + "}]}");
        s.put("m", "models/block/side.json", "{\"textures\":{\"t\":\"m:block/t\"},\"elements\":[{\"from\":[7,12,0],"
                + "\"to\":[9,15,9],\"faces\":" + allFaces + "}]}");
        s.put("m", "blockstates/door.json", "{\"variants\":{"
                + "\"facing=north,half=upper\":{\"model\":\"m:block/post\"},"
                + "\"facing=north,half=lower\":{\"model\":\"m:block/post\"}}}");
        s.put("m", "blockstates/chest.json", "{\"variants\":{\"\":{\"model\":\"m:block/chest\"}}}");
        s.put("m", "models/block/chest.json", "{\"textures\":{\"particle\":\"m:block/t\"}}");
        // A plus sign: 5 opaque pixels of 9.
        s.put("m", "textures/item/plus.png", png(3, 3, (x, y) -> x == 1 || y == 1 ? 0xFFFF0000 : 0));
        s.put("m", "models/item/plus.json", "{\"parent\":\"m:item/generated\",\"textures\":{\"layer0\":\"m:item/plus\"}}");
        s.put("m", "models/item/generated.json", "{\"parent\":\"builtin/generated\"}");
        s.put("m", "models/item/chest.json", "{\"parent\":\"builtin/entity\"}");
        s.put("m", "lang/en_us.json", "{\"block.m.half\":\"Half Slab\"}");

        BlockImporter blocks = new BlockImporter();
        List<JarImporter.Entry> list = blocks.list(s);
        JarImporter.Entry half = find(list, "m:half");
        check.accept("import: block names from lang, made-up otherwise", half != null && half.name().equals("Half Slab")
                && find(list, "m:fence").name().equals("Fence"));
        check.accept("import: resting variant first", half.variants().get(0).equals("facing=north"));

        // y=90 turns a north face to the east, as vanilla's BlockModelRotation does.
        ModelData north = blocks.build(s, find(list, "m:north"), "", 0xFFFFFF).model();
        float[] n = north.nodes.get(0).prims.get(0).nrm;
        check.accept("import: y=90 turns north to east", near(n[0], 1) && near(n[1], 0) && near(n[2], 0));

        // uvlock: whatever the turn, the top face's UV at a world point is that point's (x, z), as unrotated.
        boolean locked = true;
        for (String v : List.of("facing=north", "facing=east", "facing=south", "facing=west"))
            locked &= topUvIsWorld(blocks.build(s, half, v, 0xFFFFFF).model());
        check.accept("import: uvlock keeps the top texture in place", locked);
        boolean sides = true;
        for (String v : List.of("facing=east", "facing=south", "facing=west"))
            sides &= sideUvIsWorld(blocks.build(s, half, v, 0xFFFFFF).model());
        check.accept("import: uvlock keeps side textures in place", sides);
        check.accept("import: uvlock under x=180 keeps the bottom in place",
                bottomUvIsWorld(blocks.build(s, half, "flip", 0xFFFFFF).model()));

        JarImporter.Entry fence = find(list, "m:fence");
        check.accept("import: multipart states pieced together", fence.variants().size() >= 3
                && fence.variants().get(0).equals("east=false,north=false")
                && fence.variants().contains("east=true,north=true"));
        int post = blocks.build(s, fence, "", 0xFFFFFF).model().triangleCount();
        int all = blocks.build(s, fence, "east=true,north=true", 0xFFFFFF).model().triangleCount();
        int one = blocks.build(s, fence, "east=false,north=true", 0xFFFFFF).model().triangleCount();
        check.accept("import: multipart applies parts by state (post " + post + ", one " + one + ", all " + all + ")",
                post == 12 && one == 36 && all == 48);

        ModelData door = blocks.build(s, find(list, "m:door"), "", 0xFFFFFF).model();
        check.accept("import: a lower half brings its upper half", near(maxY(door), 2));
        check.accept("import: a code-drawn block is refused with a reason", refused(blocks, s, find(list, "m:chest")));

        ItemImporter items = new ItemImporter();
        List<JarImporter.Entry> itemList = items.list(s);
        ModelData plus = items.build(s, find(itemList, "m:plus"), "", 0xFFFFFF).model();
        // Front + back (4 triangles) and 8 edge spans: two per direction, a row's or column's edges merged into one.
        check.accept("import: generated item extruded (" + plus.triangleCount() + " triangles)",
                plus.triangleCount() == 4 + 2 * 8 && plus.blockAnchored);
        check.accept("import: generated item is one pixel thick", near(minZ(plus), 7.5F / 16) && near(maxZ(plus), 8.5F / 16));
        check.accept("import: builtin/entity item refused", refused(items, s, find(itemList, "m:chest")));
    }

    private static boolean refused(JarImporter importer, AssetSource s, JarImporter.Entry e) {
        try {
            importer.build(s, e, "", 0xFFFFFF);
            return false;
        } catch (IOException ex) {
            return ex.getMessage() != null && ex.getMessage().contains("code");
        }
    }

    private static boolean topUvIsWorld(ModelData m) {
        return faceUv(m, 1, (p, uv) -> near(uv[0] * 16, p[0] * 16) && near(uv[1] * 16, p[2] * 16));
    }

    /** Default UVs of a side: v runs down from the top; on the north/south faces u follows x, on east/west z. */
    private static boolean sideUvIsWorld(ModelData m) {
        boolean ok = true;
        for (int axis : new int[] { 0, 2 })
            for (int sign : new int[] { -1, 1 })
                ok &= faceUvMatches(m, axis, sign, (p, uv) -> {
                    float u = axis == 2 ? (sign > 0 ? p[0] : 1 - p[0]) : (sign > 0 ? 1 - p[2] : p[2]);
                    return near(uv[0], u) && near(uv[1], 1 - p[1]);
                });
        return ok;
    }

    private static boolean bottomUvIsWorld(ModelData m) {
        return faceUvMatches(m, 1, -1, (p, uv) -> near(uv[0], p[0]) && near(uv[1], 1 - p[2]));
    }

    private interface UvTest {
        boolean test(float[] pos, float[] uv);
    }

    private static boolean faceUv(ModelData m, int axis, UvTest test) {
        return faceUvMatches(m, axis, 1, test);
    }

    /** Every vertex of faces whose normal is {@code sign} along {@code axis} passes; and there is at least one. */
    private static boolean faceUvMatches(ModelData m, int axis, int sign, UvTest test) {
        int seen = 0;
        for (ModelData.Node node : m.nodes)
            for (ModelData.Prim p : node.prims)
                for (int v = 0; v < p.vertexCount(); v++) {
                    if (!near(p.nrm[v * 3 + axis], sign))
                        continue;
                    seen++;
                    float[] pos = { p.pos[v * 3], p.pos[v * 3 + 1], p.pos[v * 3 + 2] };
                    if (!test.test(pos, new float[] { p.uv[v * 2], p.uv[v * 2 + 1] })) {
                        System.out.println("     uv mismatch at " + java.util.Arrays.toString(pos) + " uv "
                                + p.uv[v * 2] + "," + p.uv[v * 2 + 1]);
                        return false;
                    }
                }
        return seen > 0;
    }

    private static float maxY(ModelData m) {
        return extreme(m, 1, true);
    }

    private static float minZ(ModelData m) {
        return extreme(m, 2, false);
    }

    private static float maxZ(ModelData m) {
        return extreme(m, 2, true);
    }

    private static float extreme(ModelData m, int axis, boolean max) {
        float out = max ? Float.NEGATIVE_INFINITY : Float.POSITIVE_INFINITY;
        for (ModelData.Node node : m.nodes)
            for (ModelData.Prim p : node.prims)
                for (int i = axis; i < p.pos.length; i += 3)
                    out = max ? Math.max(out, p.pos[i]) : Math.min(out, p.pos[i]);
        return out;
    }

    private static boolean near(float a, float b) {
        return Math.abs(a - b) < 1.0E-3F;
    }

    private static JarImporter.Entry find(List<JarImporter.Entry> list, String id) {
        for (JarImporter.Entry e : list)
            if (e.id().equals(id))
                return e;
        return null;
    }

    private static String faces(String texture) {
        StringBuilder out = new StringBuilder("{");
        for (String f : new String[] { "down", "up", "north", "south", "west", "east" })
            out.append(out.length() > 1 ? "," : "").append('"').append(f).append("\":{\"texture\":\"").append(texture)
                    .append("\"}");
        return out.append('}').toString();
    }

    private interface Pixels {
        int argb(int x, int y);
    }

    private static byte[] png(int w, int h, Pixels pixels) throws IOException {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                image.setRGB(x, y, pixels.argb(x, y));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    /** Assets held in memory, for checks. */
    private static final class MapSource implements AssetSource {
        private final TreeMap<String, byte[]> files = new TreeMap<>();

        void put(String ns, String path, byte[] bytes) {
            this.files.put(ns + "/" + path, bytes);
        }

        void put(String ns, String path, String text) {
            put(ns, path, text.getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public byte[] read(String namespace, String path) {
            return this.files.get(namespace + "/" + path);
        }

        @Override
        public List<String> list(String namespace, String prefix, String suffix) {
            List<String> out = new ArrayList<>();
            String root = namespace + "/";
            for (String key : this.files.keySet())
                if (key.startsWith(root + prefix) && key.endsWith(suffix))
                    out.add(key.substring(root.length()));
            return out;
        }

        @Override
        public Set<String> namespaces() {
            Set<String> out = new TreeSet<>();
            for (String key : this.files.keySet())
                out.add(key.substring(0, key.indexOf('/')));
            return out;
        }

        @Override
        public void close() {
        }
    }

    // ---------------------------------------------------------------- real jars

    private static void survey() throws Exception {
        Path vanilla = Path.of(System.getenv().getOrDefault("JAR_SURVEY_VANILLA", VANILLA));
        if (!Files.isRegularFile(vanilla)) {
            System.out.println("SKIP survey: no " + vanilla);
            return;
        }
        Path renders = Path.of("build", "jar-import-check");
        try (JarSource mc = new JarSource(vanilla, null)) {
            surveyOne("minecraft", mc);
            render(mc, "Blocks", "minecraft:oak_stairs", "", renders.resolve("oak_stairs.png"));
            render(mc, "Blocks", "minecraft:oak_stairs", "facing=south,half=top,shape=outer_left",
                    renders.resolve("oak_stairs_south_top_outer.png"));
            render(mc, "Blocks", "minecraft:oak_log", "axis=x", renders.resolve("oak_log_x.png"));
            render(mc, "Blocks", "minecraft:oak_fence", "east=true,north=true,south=true,west=true",
                    renders.resolve("oak_fence_all.png"));
            render(mc, "Blocks", "minecraft:oak_fence", "east=false,north=true,south=false,west=false",
                    renders.resolve("oak_fence_north.png"));
            render(mc, "Blocks", "minecraft:iron_door", "", renders.resolve("iron_door.png"));
            render(mc, "Blocks", "minecraft:grass_block", "", renders.resolve("grass_block.png"), 0x91BD59);
            render(mc, "Blocks", "minecraft:redstone_wire", "", renders.resolve("redstone_wire.png"), 0xFF0000);
            render(mc, "Items", "minecraft:diamond_sword", "", renders.resolve("diamond_sword.png"));
            render(mc, "Items", "minecraft:oak_stairs", "", renders.resolve("item_oak_stairs.png"));
            render(mc, "Items", "minecraft:leather_chestplate", "", renders.resolve("leather_chestplate.png"), 0xA06540);

            String root = System.getenv().getOrDefault("JAR_SURVEY_MODS", "X:/Dev/Minecraft/foxs-tweaks");
            Map<String, Path> jars = new TreeMap<>();
            try (Stream<Path> dirs = Files.list(Path.of(root))) {
                for (Path dir : dirs.filter(d -> d.getFileName().toString().startsWith("run")).toList()) {
                    Path mods = dir.resolve("mods");
                    if (!Files.isDirectory(mods))
                        continue;
                    try (Stream<Path> files = Files.list(mods)) {
                        files.filter(f -> f.toString().endsWith(".jar"))
                                .forEach(f -> jars.putIfAbsent(f.getFileName().toString(), f));
                    }
                }
            }
            for (String want : List.of("create-1.21.1", "Mekanism-", "appliedenergistics2-19.2.20", "functionalstorage",
                    "ars_nouveau", "farmingforblockheads", "justdirethings", "ExtendedAE")) {
                Path jar = jars.entrySet().stream().filter(e -> e.getKey().startsWith(want)).map(Map.Entry::getValue)
                        .findFirst().orElse(null);
                if (jar == null) {
                    System.out.println("SKIP " + want + ": not found");
                    continue;
                }
                try (JarSource mod = new JarSource(jar, mc)) {
                    surveyOne(jar.getFileName().toString(), mod);
                    if (want.startsWith("create"))
                        render(mod, "Blocks", "create:andesite_casing", "", renders.resolve("create_andesite_casing.png"));
                    if (want.startsWith("create"))
                        render(mod, "Items", "create:wrench", "", renders.resolve("create_wrench.png"));
                    if (want.startsWith("Mekanism"))
                        render(mod, "Blocks", "mekanism:steel_casing", "", renders.resolve("mekanism_steel_casing.png"));
                }
            }
        }
    }

    private static void surveyOne(String label, JarSource source) {
        for (JarImporter importer : JarImporters.ALL) {
            if (!importer.category().equals("Blocks") && !importer.category().equals("Items"))
                continue;
            long start = System.nanoTime();
            List<JarImporter.Entry> entries;
            try {
                entries = importer.list(source);
            } catch (IOException e) {
                System.out.println("INFO " + label + " " + importer.category() + ": list failed " + e.getMessage());
                continue;
            }
            int clean = 0, warned = 0, failed = 0;
            Map<String, Integer> reasons = new TreeMap<>();
            Map<String, String> examples = new TreeMap<>();
            for (JarImporter.Entry e : entries) {
                try {
                    JarImporter.Result r = importer.build(source, e, "", 0xFFFFFF);
                    r.model().encode();
                    if (r.warnings().isEmpty())
                        clean++;
                    else {
                        warned++;
                        reasons.merge(reason(r.warnings().get(0)), 1, Integer::sum);
                        examples.putIfAbsent(reason(r.warnings().get(0)), e.id() + ": " + r.warnings().get(0));
                    }
                } catch (Exception ex) {
                    failed++;
                    reasons.merge("FAIL " + reason(String.valueOf(ex.getMessage())), 1, Integer::sum);
                    examples.putIfAbsent("FAIL " + reason(String.valueOf(ex.getMessage())), e.id() + ": " + ex.getMessage());
                }
            }
            System.out.printf("INFO %s %s: %d entries, %d clean, %d with warnings, %d refused (%d ms)%n", label,
                    importer.category(), entries.size(), clean, warned, failed, (System.nanoTime() - start) / 1_000_000);
            reasons.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(6)
                    .forEach(r -> System.out.println("     " + r.getValue() + "x " + r.getKey() + "  (e.g. "
                            + examples.get(r.getKey()) + ")"));
        }
    }

    /** A warning without its ids, so the same cause counts once. */
    private static String reason(String warning) {
        String w = warning.replaceAll("[a-z0-9_.\\-]+:[a-z0-9_./\\-]+", "<id>").replaceAll("#[a-z0-9_]+", "#var");
        int colon = w.indexOf(": ");
        if (w.startsWith("Nothing to draw") && colon > 0)
            return "Nothing to draw: " + w.substring(colon + 2);
        return w.length() > 100 ? w.substring(0, 100) : w;
    }

    private static void render(AssetSource source, String category, String id, String variant, Path png) {
        render(source, category, id, variant, png, 0xFFFFFF);
    }

    private static void render(AssetSource source, String category, String id, String variant, Path png, int tint) {
        try {
            JarImporter importer = JarImporters.ALL.stream().filter(i -> i.category().equals(category)).findFirst()
                    .orElseThrow();
            JarImporter.Entry entry = find(importer.list(source), id);
            if (entry == null) {
                System.out.println("SKIP render " + id + ": not in the list");
                return;
            }
            JarImporter.Result r = importer.build(source, entry, variant, tint);
            ModelRaster.write(r.model(), png, 256);
            System.out.println("INFO rendered " + png + " (" + r.model().triangleCount() + " triangles"
                    + (r.warnings().isEmpty() ? "" : ", warnings " + r.warnings()) + ")");
        } catch (Exception e) {
            System.out.println("INFO render " + id + " failed: " + e);
        }
    }
}
