package dev.watdafawx.foxstweaks.hologram.model.dev;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.imageio.ImageIO;

import dev.watdafawx.foxstweaks.hologram.model.ModelData;
import dev.watdafawx.foxstweaks.hologram.model.ModelPose;
import dev.watdafawx.foxstweaks.hologram.model.jar.GeckoImporter;
import dev.watdafawx.foxstweaks.hologram.model.jar.JarImporter;
import dev.watdafawx.foxstweaks.hologram.model.jar.JarImporters;
import dev.watdafawx.foxstweaks.hologram.model.jar.JarSource;

/** Headless GeckoLib importer checks for {@code modelSelfTest} using a synthetic mod jar. */
public final class GeckoSelfTest {
    private GeckoSelfTest() {
    }

    public static void run(BiConsumer<String, Boolean> check) throws Exception {
        check.accept("gecko: registered in JarImporters.ALL",
                JarImporters.ALL.stream().anyMatch(i -> i instanceof GeckoImporter && "GeckoLib".equals(i.category())));

        Path jar = Files.createTempFile("foxstweaks-gecko", ".jar");
        try {
            writeSyntheticJar(jar);
            GeckoImporter importer = new GeckoImporter();
            try (JarSource source = new JarSource(jar, null)) {
                List<JarImporter.Entry> entries = importer.list(source);
                check.accept("gecko: lists geo/ and geckolib/models/", entries.size() == 3);

                JarImporter.Entry critter = find(entries, "g:geo/entity/critter.geo.json");
                JarImporter.Entry turret = find(entries, "g:geckolib/models/block/mini_turret.geo.json");
                JarImporter.Entry orphan = find(entries, "g:geo/orphan.geo.json");

                check.accept("gecko: readable names",
                        critter != null && "Critter".equals(critter.name())
                                && turret != null && "Mini Turret".equals(turret.name()));

                // Exact entity texture must outrank prefix entity and block textures.
                check.accept("gecko: best texture variant first",
                        critter != null && critter.variants().size() == 3
                                && "entity/critter".equals(critter.variants().get(0))
                                && "entity/critter_blue".equals(critter.variants().get(1))
                                && "block/critter_plush".equals(critter.variants().get(2)));

                // Missing texture must refuse with a clear message.
                boolean refused = false;
                try {
                    importer.build(source, orphan, "", 0xFFFFFF);
                } catch (IOException e) {
                    refused = e.getMessage() != null && e.getMessage().toLowerCase().contains("texture");
                }
                check.accept("gecko: refuses model with no texture", refused);

                // Build critter with default variant (tests topo sort, axis flips, mirror, inflate, box+face UV, animations).
                JarImporter.Result res = importer.build(source, critter, "", 0xFFFFFF);
                ModelData model = res.model();
                check.accept("gecko: blockAnchored is false", !model.blockAnchored);
                check.accept("gecko: picks idle animation", "animation.critter.idle".equals(res.animation()));
                check.accept("gecko: warns on unsupported Molang", !res.warnings().isEmpty());
                check.accept("gecko: 2 bones ordered parent before child",
                        model.nodes.size() == 2 && "body".equals(model.nodes.get(0).name)
                                && "arm".equals(model.nodes.get(1).name) && model.nodes.get(1).parent == 0);
                check.accept("gecko: all faces point outward", outwardBoxes(model));

                // Round trip through canonical FTM1 encoding.
                ModelData decoded = ModelData.decode(model.encode());
                check.accept("gecko: round trip keeps animations", decoded.animations.size() == 3);

                // Verify Bedrock->GeckoLib X flip: arm cube origin [4, 2, -1] size [2, 4, 2] -> x in [-6/16, -4/16].
                ModelPose pose = new ModelPose(decoded);
                float[] armPos = new float[decoded.nodes.get(1).prims.get(0).pos.length];
                float[] armNrm = new float[armPos.length];
                pose.evaluate(-1, 0.0);
                pose.pose(1, decoded.nodes.get(1).prims.get(0), armPos, armNrm);
                float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
                for (int i = 0; i < armPos.length; i += 3) {
                    minX = Math.min(minX, armPos[i]);
                    maxX = Math.max(maxX, armPos[i]);
                }
                check.accept("gecko: Bedrock +X cube flipped to GeckoLib -X",
                        near(minX, -6.0F / 16.0F) && near(maxX, -4.0F / 16.0F));

                // Verify Molang idle animation: body translates Y by math.sin(query.anim_time * 90) * 4 px = +0.25 blocks at t=1.
                int idleIdx = decoded.animationIndex("animation.critter.idle");
                check.accept("gecko: idle loops", idleIdx >= 0 && decoded.animations.get(idleIdx).loop == ModelData.LOOP_LOOP);
                pose.evaluate(idleIdx, 1.0);
                float[] wBody = pose.worldMatrix(0);
                check.accept("gecko: Molang sin position at t=1", near(wBody[13], 0.25F));

                // Verify hold animation with pre/post + step + scale scalar.
                int poseIdx = decoded.animationIndex("pose");
                check.accept("gecko: hold_on_last_frame loop mode",
                        poseIdx >= 0 && decoded.animations.get(poseIdx).loop == ModelData.LOOP_HOLD);
                pose.evaluate(poseIdx, 0.25);
                float[] wArmPre = pose.worldMatrix(1);
                // Scale at t=0.25 is held at 2.0 (step easing to 3.0 at t=0.5).
                float scalePre = (float) Math.sqrt(wArmPre[0] * wArmPre[0] + wArmPre[1] * wArmPre[1] + wArmPre[2] * wArmPre[2]);
                check.accept("gecko: step easing holds scale 2.0 before t=0.5", near(scalePre, 2.0F));
                pose.evaluate(poseIdx, 0.75);
                float[] wArmPost = pose.worldMatrix(1);
                float scalePost = (float) Math.sqrt(wArmPost[0] * wArmPost[0] + wArmPost[1] * wArmPost[1] + wArmPost[2] * wArmPost[2]);
                check.accept("gecko: step easing jumps to 3.0 after t=0.5", near(scalePost, 3.0F));

                // Verify explicit variant selection works and model without idle returns "".
                JarImporter.Result alt = importer.build(source, critter, "entity/critter_blue", 0xFFFFFF);
                check.accept("gecko: explicit variant loads", alt.model().textures.size() == 1);

                JarImporter.Result turretRes = importer.build(source, turret, "", 0xFFFFFF);
                check.accept("gecko: no idle animation returns empty string", "".equals(turretRes.animation()));
                check.accept("gecko: turret built from geckolib/models/", turretRes.model().triangleCount() == 12);
            }
        } finally {
            Files.deleteIfExists(jar);
        }
    }

    private static JarImporter.Entry find(List<JarImporter.Entry> list, String id) {
        for (JarImporter.Entry e : list)
            if (e.id().equals(id))
                return e;
        return null;
    }

    private static boolean near(float a, float b) {
        return Math.abs(a - b) < 2.0E-2F;
    }

    /** Checks each single-box bone's triangles wind outward from that bone's bounding-box centre. */
    private static boolean outwardBoxes(ModelData model) {
        for (ModelData.Node node : model.nodes) {
            for (ModelData.Prim p : node.prims) {
                float cx = 0, cy = 0, cz = 0;
                int vc = p.vertexCount();
                if (vc == 0)
                    continue;
                for (int i = 0; i < vc; i++) {
                    cx += p.pos[i * 3];
                    cy += p.pos[i * 3 + 1];
                    cz += p.pos[i * 3 + 2];
                }
                cx /= vc;
                cy /= vc;
                cz /= vc;
                for (int i = 0; i < p.idx.length; i += 3) {
                    int a = p.idx[i] * 3, b = p.idx[i + 1] * 3, c = p.idx[i + 2] * 3;
                    float ux = p.pos[b] - p.pos[a], uy = p.pos[b + 1] - p.pos[a + 1], uz = p.pos[b + 2] - p.pos[a + 2];
                    float vx = p.pos[c] - p.pos[a], vy = p.pos[c + 1] - p.pos[a + 1], vz = p.pos[c + 2] - p.pos[a + 2];
                    float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
                    float dot = nx * (p.pos[a] - cx) + ny * (p.pos[a + 1] - cy) + nz * (p.pos[a + 2] - cz);
                    if (dot <= 0.0F)
                        return false;
                }
            }
        }
        return true;
    }

    private static void writeSyntheticJar(Path jar) throws Exception {
        byte[] redPng = solidPng(32, 32, 0xFFFF4444);
        byte[] bluePng = solidPng(32, 32, 0xFF4444FF);

        // Child bone "arm" intentionally listed BEFORE parent "body" to exercise topological sorting.
        String critterGeo = """
                {
                  "format_version": "1.12.0",
                  "minecraft:geometry": [{
                    "description": { "identifier": "geometry.critter", "texture_width": 32, "texture_height": 32 },
                    "bones": [
                      {
                        "name": "arm",
                        "parent": "body",
                        "pivot": [4, 4, 0],
                        "cubes": [{
                          "origin": [4, 2, -1],
                          "size": [2, 4, 2],
                          "mirror": true,
                          "uv": [0, 0]
                        }]
                      },
                      {
                        "name": "body",
                        "pivot": [0, 0, 0],
                        "cubes": [{
                          "origin": [-4, 0, -4],
                          "size": [8, 8, 8],
                          "inflate": 0.25,
                          "pivot": [0, 4, 0],
                          "rotation": [0, 0, 0],
                          "uv": {
                            "north": {"uv": [0, 0], "uv_size": [8, 8]},
                            "south": {"uv": [8, 0], "uv_size": [8, 8]},
                            "east":  {"uv": [16, 0], "uv_size": [8, 8]},
                            "west":  {"uv": [0, 8], "uv_size": [8, 8]},
                            "up":    {"uv": [8, 8], "uv_size": [8, 8], "uv_rotation": 90},
                            "down":  {"uv": [16, 16], "uv_size": [8, -8]}
                          }
                        }]
                      }
                    ]
                  }]
                }
                """;

        String critterAnim = """
                {
                  "format_version": "1.8.0",
                  "animations": {
                    "animation.critter.idle": {
                      "loop": true,
                      "animation_length": 4.0,
                      "bones": {
                        "body": {
                          "position": { "vector": [0, "math.sin(query.anim_time * 90) * 4", 0] }
                        },
                        "arm": {
                          "rotation": { "vector": ["query.limb_swing * 10", 0, 0] }
                        }
                      }
                    },
                    "pose": {
                      "loop": "hold_on_last_frame",
                      "animation_length": 1.0,
                      "bones": {
                        "arm": {
                          "scale": {
                            "0.0": { "vector": 2.0 },
                            "0.5": { "vector": 3.0, "easing": "step" }
                          },
                          "rotation": {
                            "0.0": { "post": [0, 0, 0] },
                            "1.0": { "pre": [0, "90", 0], "post": [0, "180", 0] }
                          }
                        }
                      }
                    },
                    "once_move": {
                      "loop": false,
                      "animation_length": 1.0,
                      "bones": {
                        "body": {
                          "position": { "0.0": [0, 0, 0], "1.0": [4, 0, 0] }
                        }
                      }
                    }
                  }
                }
                """;

        String turretGeo = """
                {
                  "format_version": "1.12.0",
                  "minecraft:geometry": [{
                    "description": { "identifier": "geometry.mini_turret", "texture_width": 16, "texture_height": 16 },
                    "bones": [{
                      "name": "base",
                      "pivot": [0, 0, 0],
                      "cubes": [{ "origin": [-4, 0, -4], "size": [8, 8, 8], "uv": [0, 0] }]
                    }]
                  }]
                }
                """;

        try (OutputStream out = Files.newOutputStream(jar); ZipOutputStream zip = new ZipOutputStream(out)) {
            entry(zip, "assets/g/geo/entity/critter.geo.json", critterGeo.getBytes(StandardCharsets.UTF_8));
            entry(zip, "assets/g/animations/critter.animation.json", critterAnim.getBytes(StandardCharsets.UTF_8));
            entry(zip, "assets/g/textures/entity/critter.png", redPng);
            entry(zip, "assets/g/textures/entity/critter_blue.png", bluePng);
            entry(zip, "assets/g/textures/block/critter_plush.png", bluePng);

            entry(zip, "assets/g/geckolib/models/block/mini_turret.geo.json", turretGeo.getBytes(StandardCharsets.UTF_8));
            entry(zip, "assets/g/textures/block/mini_turret.png", redPng);

            entry(zip, "assets/g/geo/orphan.geo.json", turretGeo.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static byte[] solidPng(int w, int h, int argb) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                img.setRGB(x, y, argb);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private static void entry(ZipOutputStream zip, String name, byte[] bytes) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }
}
