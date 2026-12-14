package dev.watdafawx.foxstweaks.hologram.model.dev;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BiConsumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.imageio.ImageIO;

import dev.watdafawx.foxstweaks.hologram.model.ModelData;
import dev.watdafawx.foxstweaks.hologram.model.jar.AssetId;
import dev.watdafawx.foxstweaks.hologram.model.jar.BakeContext;
import dev.watdafawx.foxstweaks.hologram.model.jar.JarSource;
import dev.watdafawx.foxstweaks.hologram.model.jar.ModelBuilder;

/** The jar reader's part of {@code modelSelfTest}: a tiny mod jar built on the spot. */
public final class JarSelfTest {
    private JarSelfTest() {
    }

    public static void run(BiConsumer<String, Boolean> check) throws Exception {
        Path jar = Files.createTempFile("foxstweaks-jar", ".jar");
        try {
            write(jar);
            try (JarSource source = new JarSource(jar, null)) {
                check.accept("jar: namespace and listing", source.namespaces().contains("m")
                        && source.list("m", "models/", ".json").size() == 2);
                BakeContext context = new BakeContext(source);
                context.bake(context.resolver().resolve(AssetId.parse("m:block/lamp")));
                ModelData model = context.builder().build();
                check.accept("jar: cube through a parent, 12 triangles", model.triangleCount() == 12);
                check.accept("jar: faces point outward", outward(model));
                check.accept("jar: animated strip kept", model.textures.size() == 1 && model.textures.get(0).frames == 2
                        && model.textures.get(0).frameAt(0) == 0 && model.textures.get(0).frameAt(3) == 1);

                ModelData decoded = ModelData.decode(model.encode());
                ModelData.Texture t = decoded.textures.get(0);
                check.accept("jar: block models stay in block space", decoded.blockAnchored);
                check.accept("jar: v3 round trip keeps animation",
                        t.frames == 2 && t.order.length == 2 && t.ticks[0] == 3);

                t.width = 8;
                boolean threw = false;
                try {
                    decoded.encode();
                } catch (java.io.IOException e) {
                    threw = true;
                }
                check.accept("jar: reject a texture that lies about its size", threw);
            }
        } finally {
            Files.deleteIfExists(jar);
        }

        // A baked game quad brings its own normal (a cross model's slanted plane is lit as if it faced an axis).
        ModelBuilder lit = new ModelBuilder();
        lit.quad(lit.root(), new float[] { 0, 1, 0, 0, 0, 0, 1, 0, 1, 1, 1, 1 }, new float[8], -1, 0xFFFFFFFF, false,
                false, new float[] { 0, 0, -1 });
        float[] nrm = lit.build().nodes.get(0).prims.get(0).nrm;
        check.accept("jar: a quad's given normal is kept", nrm[0] == 0 && nrm[2] == -1 && nrm[11] == -1);
    }

    /** Every triangle of a lone cube winds so its normal leads away from the cube's centre. */
    private static boolean outward(ModelData model) {
        for (ModelData.Node node : model.nodes)
            for (ModelData.Prim p : node.prims)
                for (int i = 0; i < p.idx.length; i += 3) {
                    float[] a = point(p, p.idx[i]), b = point(p, p.idx[i + 1]), c = point(p, p.idx[i + 2]);
                    float ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2];
                    float vx = c[0] - a[0], vy = c[1] - a[1], vz = c[2] - a[2];
                    float dot = (uy * vz - uz * vy) * (a[0] - 0.5F) + (uz * vx - ux * vz) * (a[1] - 0.5F)
                            + (ux * vy - uy * vx) * (a[2] - 0.5F);
                    if (dot <= 0)
                        return false;
                }
        return true;
    }

    private static float[] point(ModelData.Prim p, int i) {
        return new float[] { p.pos[i * 3], p.pos[i * 3 + 1], p.pos[i * 3 + 2] };
    }

    private static void write(Path jar) throws Exception {
        BufferedImage strip = new BufferedImage(16, 32, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 32; y++)
            for (int x = 0; x < 16; x++)
                strip.setRGB(x, y, y < 16 ? 0xFFFF0000 : 0xFF00FF00);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(strip, "png", png);

        String face = "{\"texture\":\"#all\"}";
        String parent = "{\"elements\":[{\"from\":[0,0,0],\"to\":[16,16,16],\"faces\":{\"down\":" + face + ",\"up\":" + face
                + ",\"north\":" + face + ",\"south\":" + face + ",\"west\":" + face + ",\"east\":" + face + "}}]}";
        try (OutputStream out = Files.newOutputStream(jar); ZipOutputStream zip = new ZipOutputStream(out)) {
            entry(zip, "assets/m/models/block/cube.json", parent.getBytes(StandardCharsets.UTF_8));
            entry(zip, "assets/m/models/block/lamp.json",
                    "{\"parent\":\"m:block/cube\",\"textures\":{\"all\":\"m:block/lamp\"}}".getBytes(StandardCharsets.UTF_8));
            entry(zip, "assets/m/textures/block/lamp.png", png.toByteArray());
            entry(zip, "assets/m/textures/block/lamp.png.mcmeta",
                    "{\"animation\":{\"frametime\":3}}".getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void entry(ZipOutputStream zip, String name, byte[] bytes) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }
}
