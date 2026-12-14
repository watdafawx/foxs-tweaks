package dev.watdafawx.foxstweaks.hologram.model.dev;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BiConsumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;
import com.google.gson.JsonParser;
import dev.watdafawx.foxstweaks.hologram.model.ModelData;
import dev.watdafawx.foxstweaks.hologram.model.jar.*;

/** Synthetic loader regression checks; optional real jars selected with FOXSTWEAKS_MODEL_TEST_JARS. */
public final class LoaderSelfTest {
    private LoaderSelfTest() {}

    public static void run(BiConsumer<String, Boolean> check) throws Exception {
        Path jar = Files.createTempFile("foxstweaks-loaders", ".jar");
        try {
            fixture(jar);
            try (JarSource source = new JarSource(jar, null)) {
                ModelData composite = bake(source, "m:composite");
                check.accept("loaders: composite hidden child and parent textures", composite.triangleCount() == 2 && composite.textures.size() == 1);
                var face = composite.nodes.get(0).prims.get(0);
                check.accept("loaders: composite root and inline transforms compose", near(face.pos[0], 2) && near(face.pos[1], 4));
                check.accept("loaders: separate transforms exports base only", bake(source, "m:separate").triangleCount() == 2);
                check.accept("loaders: forge aliases", bake(source, "m:alias").triangleCount() == 2);
                ModelData obj = bake(source, "m:obj");
                var p = obj.nodes.get(0).prims.get(0);
                check.accept("loaders: OBJ triangle, quad, hidden nested group", obj.triangleCount() == 4 && p.vertexCount() == 8);
                check.accept("loaders: OBJ material variables and Kd colour", obj.textures.size() == 1 && near(p.cr, 127 / 255F) && near(p.cg, 63 / 255F));
                check.accept("loaders: OBJ v down, flip_v and negative indices", near(p.uv[0], .25F) && near(p.uv[1], .75F));
                check.accept("loaders: OBJ triangle normal survives repeated final vertex", near(p.nrm[2], 1) && near(p.nrm[8], 1));
                check.accept("loaders: OBJ root uses centred model-state coordinates", near(p.pos[0], 3) && near(p.pos[1], 3));
                check.accept("loaders: ambient emissive", p.emissive);
                ModelData override = bake(source, "m:override");
                check.accept("loaders: mtl override and emissive_ambient false", near(override.nodes.get(0).prims.get(0).cr, 1)
                        && !override.nodes.get(0).prims.get(0).emissive);
                var inherited = bake(source, "m:inherited").nodes.get(0).prims.get(0);
                check.accept("loaders: child overrides inherited root and visibility", near(inherited.pos[0], 5) && inherited.vertexCount() == 12);
                boolean rejected = false;
                try { bake(source, "m:bad"); } catch (IOException e) { rejected = true; }
                check.accept("loaders: reject invalid OBJ indices", rejected);
                ModelData mirrored = bake(source, "m:mirrored");
                check.accept("loaders: mirrored triangle retains nonzero outward normal", near(mirrored.nodes.get(0).prims.get(0).nrm[2], 1));
                var smooth = bake(source, "m:explicit_normals").nodes.get(0).prims.get(0);
                check.accept("loaders: explicit OBJ normals kept and transformed", near(smooth.nrm[0], 0)
                        && near(smooth.nrm[1], 1) && near(smooth.nrm[2], 0));
                var defaultOrigin = bake(source, "m:default_origin").nodes.get(0).prims.get(0);
                check.accept("loaders: default root origin is opposing corner", near(defaultOrigin.pos[0], -1)
                        && near(defaultOrigin.pos[1], 1) && near(defaultOrigin.pos[2], 1));
                var matrix = bake(source, "m:matrix").nodes.get(0).prims.get(0);
                check.accept("loaders: root matrix row-major translation", near(matrix.pos[0], 2) && near(matrix.pos[1], 4)
                        && near(matrix.pos[2], 5));
                var rotation = bake(source, "m:rotation").nodes.get(0).prims.get(0);
                check.accept("loaders: root axis rotation and right rotation", near(rotation.pos[0], 0)
                        && near(rotation.pos[1], -1) && near(rotation.pos[2], 1));
                ModelData.decode(obj.encode());
            }
        } finally {
            Files.deleteIfExists(jar);
        }
        String jars = System.getenv("FOXSTWEAKS_MODEL_TEST_JARS");
        if (jars != null && !jars.isBlank()) {
            Path vanilla = Path.of(System.getenv("FOXSTWEAKS_MODEL_TEST_VANILLA"));
            try (JarSource fallback = new JarSource(vanilla, null)) {
                for (String path : jars.split(";")) inspect(Path.of(path), fallback, check);
            }
        }
    }

    private static void inspect(Path jar, AssetSource fallback, BiConsumer<String, Boolean> check) throws Exception {
        try (JarSource source = new JarSource(jar, fallback)) {
            int total = 0, baked = 0, warned = 0;
            java.util.Map<String, Integer> byLoader = new java.util.TreeMap<>();
            java.util.Map<String, Integer> reasons = new java.util.TreeMap<>();
            for (String ns : source.namespaces()) {
                for (String path : source.list(ns, "models/", ".json")) {
                    BakeContext context = new BakeContext(source);
                    try {
                        ResolvedModel model = context.resolver().resolve(new AssetId(ns, path.substring(7, path.length() - 5)));
                        if (model.loader() == null || LoaderBakers.find(model.loader()) == null) continue;
                        total++;
                        context.bake(model);
                        ModelData data = context.builder().build();
                        if (data.triangleCount() == 0) throw new IOException("No geometry");
                        baked++;
                        byLoader.merge(model.loader(), 1, Integer::sum);
                        if (!context.builder().warnings().isEmpty()) warned++;
                    } catch (IOException | RuntimeException e) {
                        String message = e.getMessage();
                        reasons.merge(message == null ? e.getClass().getSimpleName() : message, 1, Integer::sum);
                    }
                }
            }
            System.out.println("REAL loaders " + jar.getFileName() + ": " + baked + "/" + total + " baked, " + warned + " with warnings");
            System.out.println("     by loader: " + byLoader);
            reasons.entrySet().stream().limit(15).forEach(e -> System.out.println("     " + e.getValue() + " x " + e.getKey()));
            check.accept("loaders: real jar produces geometry " + jar.getFileName(), baked > 0);
        }
    }

    private static boolean near(float a, float b) { return Math.abs(a - b) < .001F; }

    private static ModelData bake(AssetSource source, String id) throws Exception {
        BakeContext context = new BakeContext(source);
        context.bake(context.resolver().resolve(AssetId.parse(id)));
        return context.builder().build();
    }

    private static void fixture(Path jar) throws Exception {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB), "png", png);
        String face = "{\"elements\":[{\"from\":[0,0,0],\"to\":[16,16,16],\"faces\":{\"south\":{\"texture\":\"#all\"}}}]}";
        String obj = "mtllib mesh.mtl\nv 0 0 0\nv 1 0 0\nv 1 1 0\nv 0 1 0\nvt .25 .25\nvt .75 .25\nvt .75 .75\nvt .25 .75\nusemtl painted\no shown\nf 1/1 2/2 3/3\nf -4/1 -3/2 -2/3 -1/4\ng hidden\nf 1/1 2/2 3/3\n";
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            entry(zip, "textures/a.png", png.toByteArray());
            entry(zip, "models/face.json", face);
            entry(zip, "models/composite.json", """
                    {"loader":"neoforge:composite","textures":{"all":"m:a"},"transform":{"translation":[2,0,0]},"visibility":{"hidden":false},
                    "children":{"shown":{"parent":"m:face","transform":{"translation":[0,3,0]}},"hidden":{"parent":"m:face"}}}
                    """);
            entry(zip, "models/separate.json", """
                    {"loader":"neoforge:separate_transforms","textures":{"all":"m:a"},"base":{"parent":"m:face"},"perspectives":{"gui":{"parent":"m:composite"}}}
                    """);
            entry(zip, "models/alias.json", """
                    {"loader":"forge:composite","textures":{"all":"m:a"},"children":{"a":{"parent":"m:face"}}}
                    """);
            String json = """
                    {"loader":"neoforge:obj","model":"m:models/mesh.obj","flip_v":true,"textures":{"skin":"m:a"},"visibility":{"shown/hidden":false},"transform":{"scale":2,"origin":"corner","translation":[3.5,3.5,0.5]}}
                    """;
            entry(zip, "models/obj.json", json);
            var override = JsonParser.parseString(json).getAsJsonObject();
            override.addProperty("mtl_override", "override.mtl");
            override.addProperty("emissive_ambient", false);
            entry(zip, "models/override.json", override.toString());
            entry(zip, "models/inherited.json", "{\"parent\":\"m:obj\",\"transform\":{\"translation\":[5,0,0]},\"visibility\":{\"shown/hidden\":true}}");
            entry(zip, "models/mesh.obj", obj);
            entry(zip, "models/mesh.mtl", "newmtl painted\nmap_Kd #skin\nKd .5 .25 1\nKa 1 1 1\n");
            entry(zip, "models/override.mtl", "newmtl painted\nmap_Kd #skin\nKd 1 1 1\nKa 1 1 1\n");
            entry(zip, "models/bad.obj", obj.replace("f 1/1 2/2 3/3", "f 999/1 2/2 3/3"));
            entry(zip, "models/bad.json", json.replace("mesh.obj", "bad.obj"));
            entry(zip, "models/mirrored.json", json.replace("\"scale\":2", "\"scale\":[-1,1,1]"));
            entry(zip, "models/smooth.obj", obj.replace("usemtl painted", "vn 1 0 0\nusemtl painted")
                    .replace("/1", "/1/1").replace("/2", "/2/1").replace("/3", "/3/1").replace("/4", "/4/1"));
            var smooth = JsonParser.parseString(json).getAsJsonObject();
            smooth.addProperty("model", "m:models/smooth.obj");
            smooth.add("transform", JsonParser.parseString("{\"rotation\":{\"z\":90},\"origin\":\"corner\"}"));
            // A separate JSON, since custom loader configuration comes from the geometry owner.
            entry(zip, "models/explicit_normals.json", smooth.toString());
            entry(zip, "models/default_origin.json", "{\"parent\":\"m:face\",\"textures\":{\"all\":\"m:a\"},\"transform\":{\"scale\":2}}");
            entry(zip, "models/matrix.json", "{\"parent\":\"m:face\",\"textures\":{\"all\":\"m:a\"},\"transform\":[[1,0,0,2],[0,1,0,3],[0,0,1,4]]}");
            entry(zip, "models/rotation.json", "{\"parent\":\"m:face\",\"textures\":{\"all\":\"m:a\"},\"transform\":{\"origin\":\"corner\",\"rotation\":[{\"z\":90}],\"right_rotation\":[0,0,90]}}");
        }
    }

    private static void entry(ZipOutputStream zip, String path, String text) throws Exception {
        entry(zip, path, text.getBytes(StandardCharsets.UTF_8));
    }

    private static void entry(ZipOutputStream zip, String path, byte[] bytes) throws Exception {
        zip.putNextEntry(new ZipEntry("assets/m/" + path));
        zip.write(bytes);
        zip.closeEntry();
    }
}


