package dev.watdafawx.foxstweaks.client.raven;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import dev.watdafawx.foxstweaks.ClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.minecraft.world.phys.Vec3;

/** Everything the shelf does outside itself: its title, the rune stream, the winged tome, the awakening. */
final class RavenMagic {
    private static final Style RUNE_FONT = Style.EMPTY.withFont(ResourceLocation.withDefaultNamespace("alt"));

    private RavenMagic() {
    }

    // ---- 2: the title ----

    static void title(RavenFrame f) {
        var fx = f.fx();
        float show = fx.title.at(f.pt());
        if (show <= 0.02F || fx.titleIndex < 0)
            return;

        var font = Minecraft.getInstance().font;
        String text = Component.translatable("foxstweaks.raven_shelf.title." + fx.titleIndex).getString();
        int[] points = text.codePoints().toArray();
        float width = font.width(text);
        float time = fx.titleAge + f.pt();
        boolean leaving = fx.title.now < fx.title.old;
        int blend = fx.blend();
        var glow = f.buffers().getBuffer(RavenDraw.glow());
        float cx = 0.5F, cy = 1.80F + 0.02F * Mth.sin(f.time() * 0.07F), cz = 0.5F;
        float scale = 0.0235F;
        float half = width * scale / 2;

        // light behind the words, and a line drawn outwards beneath them
        var right = f.right();
        var up = f.up();
        var veil = f.buffers().getBuffer(RavenDraw.veil());
        for (int i = -2; i <= 2; i++) {
            float x = i * half * 0.42F;
            RavenDraw.halo(veil, f.pose().last(), cx + right.x * x, cy + right.y * x, cz + right.z * x, right, up, 0.5F, RavenDraw.argb(0.55F * show, 0x07030F));
        }
        glow = f.buffers().getBuffer(RavenDraw.glow());
        for (int i = -2; i <= 2; i++) {
            float x = i * half * 0.42F;
            RavenDraw.halo(glow, f.pose().last(), cx + right.x * x, cy + right.y * x, cz + right.z * x, right, up, 0.42F, RavenDraw.argb(0.10F * show, blend));
        }
        float grow = RavenDraw.smooth(time / 26F) * show;
        float ly = cy - 0.155F;
        line(glow, f, cx, ly, cz, -half * 1.08F * grow, 0, 0, 1, blend, show);
        line(glow, f, cx, ly, cz, 0, half * 1.08F * grow, 1, 0, blend, show);
        RavenDraw.star(glow, f.pose().last(), cx, ly, cz, right, up, 0.07F * grow, f.time() * 0.03F, RavenDraw.argb(show, 0xFFE7B0));

        f.pose().pushPose();
        f.pose().translate(cx, cy, cz);
        f.pose().mulPose(facing(right, up));
        f.pose().scale(scale, -scale, scale);
        var matrix = f.pose().last().pose();
        float x = -width / 2;
        for (int i = 0; i < points.length; i++) {
            String letter = new String(Character.toChars(points[i]));
            float w = font.width(letter);
            if (points[i] != ' ') {
                // Letters settle from the middle outwards, each after flicking through runes.
                float order = Math.abs(i - points.length / 2F) / points.length;
                float settle = 14 + order * 52 + 9 * RavenDraw.hash(i, fx.titleIndex);
                float appear = Mth.clamp((time - order * 16) / 8F, 0, 1) * show;
                boolean rune = time < settle || leaving && RavenDraw.hash(i, (int) (time / 2)) > show;
                if (appear > 0.05F) {
                    Component c;
                    int color;
                    float lift = 0;
                    if (rune) {
                        int g = (int) (RavenDraw.hash(i * 31 + fx.titleIndex, (int) ((time + i) / 2.2F)) * 26);
                        c = Component.literal(String.valueOf((char) ('a' + g))).withStyle(RUNE_FONT);
                        color = RavenDraw.mix(blend, 0xFFFFFF, 0.35F);
                        lift = (1 - appear) * -5;
                    } else {
                        c = Component.literal(letter);
                        color = RavenDraw.mix(0xFFFFFF, 0xF4DDA6, Mth.clamp((time - settle) / 9F, 0, 1));
                    }
                    float gx = x + (w - font.width(c)) / 2;
                    font.drawInBatch8xOutline(c.getVisualOrderText(), gx, -4 + lift, RavenDraw.argb(Math.max(0.06F, appear), color),
                            RavenDraw.argb(Math.max(0.06F, appear), 0x1A0F2A), matrix, f.buffers(), LightTexture.FULL_BRIGHT);
                }
            }
            x += w;
        }
        f.pose().popPose();
    }

    private static void line(VertexConsumer glow, RavenFrame f, float cx, float cy, float cz, float from, float to, float a0, float a1, int color, float show) {
        var r = f.right();
        RavenDraw.ribbon(glow, f.pose().last(), new Vec3(cx + r.x * from, cy + r.y * from, cz + r.z * from), new Vec3(cx + r.x * to, cy + r.y * to, cz + r.z * to), f.eye(), 0.014F, 0.014F,
                RavenDraw.argb(a0 == 0 && from < 0 ? 0 : show, color), RavenDraw.argb(to > 0 ? 0 : show, color));
    }

    /** The turn that lays +x along the camera's right and +y along its up. */
    private static Quaternionf facing(Vector3f right, Vector3f up) {
        return new Quaternionf().setFromNormalized(new org.joml.Matrix3f(new Vector3f(right).normalize(), new Vector3f(up).normalize(), new Vector3f(right).cross(up).normalize()));
    }

    // ---- 4: runes to the table ----

    static void runes(RavenFrame f) {
        var fx = f.fx();
        float life = fx.life.at(f.pt());
        if (!ClientConfig.RAVEN_RUNES.get() || life < 0.02F)
            return;

        var pose = f.pose().last();
        boolean table = fx.reader != null;
        Vec3 from = new Vec3(0.5, 0.55, -0.02), to, mid;
        if (table) {
            boolean book = fx.shelf.getLevel().getBlockState(fx.reader).getBlock() instanceof EnchantingTableBlock;
            to = fx.toLocal(fx.reader.getCenter().add(0, book ? 0.55 : 0.1, 0));
            mid = from.add(to).scale(0.5).add(0, 0.38, -0.1);
        } else {
            from = new Vec3(0.5, 0.95, 0.5);
            to = from.add(0, 1.5, 0);
            mid = from.add(0, 0.75, 0);
        }
        var along = to.subtract(from).normalize();
        var side = along.cross(new Vec3(0, table ? 1 : 0, table ? 0 : 1)).normalize();
        var over = side.cross(along).normalize();

        // Two strands a stat, wound around each other. The whole stream has one budget: more colours share it instead of piling up.
        float total = fx.stats[0].at(f.pt()) + fx.stats[1].at(f.pt()) + fx.stats[2].at(f.pt());
        float share = 1 / Math.max(1, total * 0.85F), second = Mth.clamp(1.7F - total, 0, 1);
        for (int k = 0; k < 6; k++) {
            int s = k;
            float stat = fx.stats[k % 3].at(f.pt()), weight = k < 3 ? 1 : second;
            if (stat < 0.01F || weight < 0.02F)
                continue;
            float ribbon = stat * life * weight * (0.35F + 0.35F * share);
            int color = RavenShelfFx.STAT_COLORS[s % 3];
            int bright = RavenDraw.mix(color, 0xFFFFFF, 0.22F);
            var glow = f.buffers().getBuffer(RavenDraw.glow());
            int parts = 26;
            Vec3 last = null;
            for (int i = 0; i <= parts; i++) {
                float u = i / (float) parts;
                var p = strand(f, from, mid, to, side, over, s, u, table);
                if (last != null)
                    RavenDraw.ribbon(glow, pose, last, p, f.eye(), 0.03F, 0.03F, RavenDraw.argb(strandLight(u - 1F / parts, f, s) * ribbon, color),
                            RavenDraw.argb(strandLight(u, f, s) * ribbon, color));
                last = p;
            }
            int n = 2 + Math.round(4 * stat * share + stat);
            for (int j = 0; j < n; j++) {
                float u = Mth.frac((float) j / n + f.time() * 0.0125F + s * 0.11F);
                var p = strand(f, from, mid, to, side, over, s, u, table);
                float fade = Mth.clamp(Math.min(u * 6, (1 - u) * 5), 0, 1) * life * weight * clear(f, p);
                RavenDraw.halo(f.buffers().getBuffer(RavenDraw.glow()), pose, (float) p.x, (float) p.y, (float) p.z, f.right(), f.up(), 0.15F, RavenDraw.argb((0.12F + 0.14F * share) * fade, color));
            }
            var runes = f.buffers().getBuffer(RavenDraw.runes());
            for (int j = 0; j < n; j++) {
                float u = Mth.frac((float) j / n + f.time() * 0.0125F + s * 0.11F);
                var p = strand(f, from, mid, to, side, over, s, u, table);
                float fade = Mth.clamp(Math.min(u * 6, (1 - u) * 5), 0, 1) * life * weight * clear(f, p);
                int glyph = (int) (RavenDraw.hash(j * 7 + s, (int) (f.time() / 16 + j * 0.37F)) * 26);
                float size = 0.082F * (0.75F + 0.35F * Mth.sin(u * Mth.PI));
                RavenDraw.letter(runes, pose, glyph, (float) p.x, (float) p.y, (float) p.z, f.right(), f.up(), size, 0.3F * Mth.sin(f.time() * 0.05F + j), RavenDraw.argb(fade, bright));
                RavenDraw.letter(runes, pose, glyph, (float) p.x, (float) p.y, (float) p.z, f.right(), f.up(), size, 0.3F * Mth.sin(f.time() * 0.05F + j), RavenDraw.argb(fade * 0.35F * share, bright));
            }
        }
        if (table) {
            var glow = f.buffers().getBuffer(RavenDraw.glow());
            float beat = 0.7F + 0.3F * Mth.sin(f.time() * 0.2F);
            RavenDraw.halo(glow, pose, (float) to.x, (float) to.y, (float) to.z, f.right(), f.up(), 0.34F, RavenDraw.argb(0.24F * beat * life, fx.blend()));
        }
    }

    private static Vec3 strand(RavenFrame f, Vec3 from, Vec3 mid, Vec3 to, Vec3 side, Vec3 over, int s, float u, boolean table) {
        var p = RavenBooks.bezier(from, mid, to, u);
        float a = u * 7.5F - f.time() * 0.045F + (s % 3) * Mth.TWO_PI / 3 + (s / 3) * Mth.PI;
        // A funnel: as wide as the frame where it leaves, so the opening stays clear, and a thread at the book.
        float r = table ? 0.03F + 0.62F * (1 - u) * (1 - 0.45F * u) : 0.62F - 0.25F * u;
        return p.add(side.scale(Mth.cos(a) * r)).add(over.scale(Mth.sin(a) * r));
    }

    /** Nothing in your face: runes fade out before the camera. */
    private static float clear(RavenFrame f, Vec3 p) {
        return RavenDraw.smooth(((float) p.distanceTo(f.eye()) - 0.9F) / 1.3F);
    }

    /** Pulses of light run along the strand. */
    private static float strandLight(float u, RavenFrame f, int s) {
        float ends = Mth.clamp(Math.min(u * 5, (1 - u) * 5), 0, 1);
        float wave = Mth.sin((u * 2.2F - f.time() * 0.03F + s * 0.3F) * Mth.TWO_PI) * 0.5F + 0.5F;
        return ends * (0.16F + 0.42F * wave * wave);
    }

    // ---- 5: the familiar ----

    static void familiar(RavenFrame f, boolean shadow) {
        var fx = f.fx();
        float p = fx.familiar.at(f.pt());
        if (p <= 0 || fx.familiarAt == null)
            return;

        boolean table = fx.shelf.getLevel().getBlockState(fx.familiarAt).getBlock() instanceof EnchantingTableBlock;
        var target = fx.toLocal(fx.familiarAt.getCenter()).add(0, table ? 1.22 : 1.0, 0);
        // A pipe or tank on top of the machine: circle around it, not through it.
        float wide = fx.shelf.getLevel().getBlockState(fx.familiarAt.above()).isAir() ? 0.42F : 1.05F;
        float t = f.time();
        float there = RavenDraw.smooth((p - 0.8F) / 0.2F);
        var at = familiarAt(f, target, wide, p, there, t);
        var next = familiarAt(f, target, wide, Math.min(1, p + 0.02F), there, t + 1.5F);
        if (fx.familiar.now < fx.familiar.old)
            next = familiarAt(f, target, wide, Math.max(0, p - 0.02F), there, t + 1.5F);
        var ahead = next.subtract(at);
        if (ahead.lengthSqr() < 1.0E-7)
            ahead = new Vec3(0, 0, -1);

        // In flight the spine is the belly and points along the way; reading, it hangs open towards you.
        var fly = RavenBooks.basis(RavenDraw.v(ahead.normalize()), new Vector3f(0, 1, 0.02F));
        fly = orient(ahead.normalize());
        var see = f.eye().subtract(at);
        var flat = new Vec3(see.x, 0, see.z).normalize();
        var read = RavenBooks.basis(new Vector3f(0, 1, 0), RavenDraw.v(flat.add(0, 0.55, 0).normalize()));
        var turn = fly.slerp(read, there * 0.92F);
        turn.rotateZ(0.07F * Mth.sin(t * 0.08F));

        float beat = Mth.sin(t * Mth.lerp(there, 0.95F, 0.22F));
        float open = Mth.clamp(Mth.lerp(there, 0.62F + 0.42F * beat, 0.86F + 0.05F * beat), 0.05F, 1.15F);
        float grow = 1.45F * RavenDraw.smooth(p * 6);
        var size = new RavenTome.Size(4 * RavenTome.TX, 11 * RavenTome.TX, 9 * RavenTome.TX);
        float[] flips = there > 0.3F
                ? new float[] {t * 0.075F % 1.15F, (t * 0.075F + 0.36F) % 1.15F, (t * 0.075F + 0.74F) % 1.15F}
                : new float[] {t * 0.05F % 1.3F};
        int light = LightTexture.pack(Math.max(12, LightTexture.block(f.light())), LightTexture.sky(f.light()));

        f.pose().pushPose();
        f.pose().translate(at.x, at.y, at.z);
        f.pose().mulPose(turn);
        f.pose().scale(grow, grow, grow);
        f.pose().translate(0, -size.high() / 2, 0);
        var solid = f.buffers().getBuffer(RavenDraw.SOLID);
        RavenTome.draw(f.pose().last(), solid, size, open, flips, 3, 0x2A2440, light);
        plumage(f, solid, size, open, beat, light);
        f.pose().popPose();
        if (shadow)
            return;

        var pose = f.pose().last();
        var glow = f.buffers().getBuffer(RavenDraw.glow());
        int blend = fx.blend();
        RavenDraw.halo(glow, pose, (float) at.x, (float) at.y, (float) at.z, f.right(), f.up(), 0.55F, RavenDraw.argb(0.22F, blend));
        // the wake
        Vec3 last = null;
        for (int i = 0; i <= 18; i++) {
            float back = i * 0.9F;
            float q = fx.familiar.now >= fx.familiar.old ? Math.max(0, p - back * 0.021F * (1 - there)) : Math.min(1, p + back * 0.021F);
            var w = familiarAt(f, target, wide, q, RavenDraw.smooth((q - 0.8F) / 0.2F), t - back);
            if (last != null) {
                float a = 1 - i / 18F;
                RavenDraw.ribbon(glow, pose, last, w, f.eye(), 0.07F * a, 0.07F * a, RavenDraw.argb(0.5F * a * a, blend), RavenDraw.argb(0.5F * a * a, blend));
            }
            last = w;
        }
        // Loose feathers, and runes that drop from the pages into the work.
        var solidAgain = f.buffers().getBuffer(RavenDraw.SOLID);
        for (int i = 0; i < 7; i++) {
            float age = Mth.positiveModulo(t + i * 11, 77);
            float born = t - age;
            float q = Mth.clamp(p - age * 0.021F * (1 - there), 0, 1);
            if (q <= 0.03F)
                continue;
            var w = familiarAt(f, target, wide, q, RavenDraw.smooth((q - 0.8F) / 0.2F), born)
                    .add(0.10 * Mth.sin(age * 0.13F + i), -0.0125 * age, 0.10 * Mth.cos(age * 0.11F + i));
            float s = 0.075F * Mth.clamp(Math.min(age / 6F, (77 - age) / 14F), 0, 1);
            RavenDraw.sprite(solidAgain, pose, (float) w.x, (float) w.y, (float) w.z, f.right(), f.up(), s * 0.42F, s, Mth.sin(age * 0.12F + i) * 1.1F, 48, 64, 55, 80, RavenDraw.TEX, 0xFFFFFFFF);
        }
        if (there > 0.05F) {
            var runes = f.buffers().getBuffer(RavenDraw.runes());
            var work = target.add(0, table ? -0.65 : -0.3, 0);
            for (int i = 0; i < 16; i++) {
                float u = Mth.frac(t * 0.022F + i / 16F);
                var q = RavenBooks.bezier(at, at.add(0, 0.28, 0).add(new Vec3(Mth.sin(i * 2.4F), 0, Mth.cos(i * 2.4F)).scale(0.45)), work, u);
                int c = RavenShelfFx.STAT_COLORS[i % 3];
                RavenDraw.letter(runes, pose, i * 7 + (int) (t / 20), (float) q.x, (float) q.y, (float) q.z, f.right(), f.up(), 0.05F, 0, RavenDraw.argb(there * Mth.sin(u * Mth.PI), RavenDraw.mix(c, 0xFFFFFF, 0.5F)));
                RavenDraw.letter(runes, pose, i * 7 + (int) (t / 20), (float) q.x, (float) q.y, (float) q.z, f.right(), f.up(), 0.05F, 0, RavenDraw.argb(there * Mth.sin(u * Mth.PI), c));
            }
        }
    }

    /** Model +y (the spine's top) flies first, model +z (the pages) looks up. */
    private static Quaternionf orient(Vec3 ahead) {
        var y = RavenDraw.v(ahead);
        var x = new Vector3f(y).cross(0, 1, 0);
        if (x.lengthSquared() < 1.0E-5F)
            x.set(1, 0, 0);
        x.normalize();
        var z = new Vector3f(x).cross(y).normalize();
        return new Quaternionf().setFromNormalized(new org.joml.Matrix3f(x, y, z));
    }

    private static Vec3 familiarAt(RavenFrame f, Vec3 target, float wide, float p, float there, float t) {
        var home = new Vec3(0.5, 0.62, 0.05);
        float a = t * 0.035F;
        var hover = target.add(Mth.cos(a) * wide * there, 0.05 * Mth.sin(t * 0.09F), Mth.sin(a) * wide * there);
        float e = RavenDraw.smooth(p);
        var gate = new Vec3(0.5, 1.7, -0.9).add(target.subtract(home).scale(0.25));
        return RavenBooks.bezier(home, gate, hover, e).add(0.10 * Mth.sin(p * 9) * (1 - there), 0, 0);
    }

    /** Head, beak, tail and the long feathers beyond the covers that make the tome a raven. */
    private static void plumage(RavenFrame f, VertexConsumer vc, RavenTome.Size size, float open, float beat, int light) {
        var pose = f.pose().last();
        float h = size.high(), d = size.deep();
        for (int s = -1; s <= 1; s += 2) {
            float angle = open * Mth.HALF_PI, lag = angle + 0.32F * beat + 0.12F;
            float ox = s * size.thick() / 2;
            var base = new Vector3f(ox + s * Mth.sin(angle) * d * 0.96F, 0, Mth.cos(angle) * d * 0.96F);
            for (int i = 0; i < 5; i++) {
                // Five primaries fanned from the wing's edge, the front ones longest.
                float y1 = h * (1.0F - i * 0.19F), y0 = y1 - h * 0.24F, len = d * (0.92F - i * 0.11F), sweep = h * (0.12F + i * 0.10F);
                var tip = new Vector3f(base.x + s * Mth.sin(lag) * len, 0, base.z + Mth.cos(lag) * len);
                float lift = 0.0015F * i;
                RavenDraw.quad(vc, pose, new Vector3f(base.x, y1, base.z + lift), new Vector3f(tip.x, y1 - sweep, tip.z + lift), new Vector3f(tip.x, y0 - sweep + h * 0.07F, tip.z + lift),
                        new Vector3f(base.x, y0, base.z + lift), 84 + i * 2, 64, 90 + i * 2, 80, RavenDraw.TEX, 0xFFFFFFFF, light);
            }
        }
        // tail
        for (int i = -2; i <= 2; i++) {
            float x = i * 0.022F;
            RavenDraw.quad(vc, pose, RavenDraw.v(x - 0.022F, 0.02F, 0.01F), RavenDraw.v(x + 0.022F, 0.02F, 0.01F), RavenDraw.v(x * 3.1F + 0.024F, -0.17F + Math.abs(i) * 0.02F, 0.03F),
                    RavenDraw.v(x * 3.1F - 0.024F, -0.17F + Math.abs(i) * 0.02F, 0.03F), 84, 64, 90, 80, RavenDraw.TEX, 0xFFFFFFFF, light);
        }
        // head and beak
        box(vc, pose, -0.040F, h - 0.02F, -0.030F, 0.040F, h + 0.075F, 0.055F, 85, 65, 0xFFFFFFFF, light);
        box(vc, pose, -0.018F, h + 0.070F, -0.018F, 0.018F, h + 0.135F, 0.022F, 38, 30, 0xFF4A4552, light);
        var glow = f.buffers().getBuffer(RavenDraw.lit());
        for (int s = -1; s <= 1; s += 2)
            box(glow, pose, s * 0.041F - 0.004F, h + 0.030F, 0.018F, s * 0.041F + 0.004F, h + 0.050F, 0.038F, 2, 2, 0xFF000000 | RavenDraw.mix(f.fx().blend(), 0xFFFFFF, 0.5F), LightTexture.FULL_BRIGHT);
    }

    private static void box(VertexConsumer vc, PoseStack.Pose p, float x0, float y0, float z0, float x1, float y1, float z1, float u, float v, int color, int light) {
        if (u == 38) {
            u = 2;
            v = 2;
        }
        float w = u == 2 ? 3 : 5;
        Vector3f a = RavenDraw.v(x0, y0, z0), b = RavenDraw.v(x1, y0, z0), c = RavenDraw.v(x1, y1, z0), d = RavenDraw.v(x0, y1, z0);
        Vector3f e = RavenDraw.v(x0, y0, z1), g = RavenDraw.v(x1, y0, z1), h = RavenDraw.v(x1, y1, z1), i = RavenDraw.v(x0, y1, z1);
        RavenDraw.quad(vc, p, a, b, c, d, u, v, u + w, v + w, RavenDraw.TEX, color, light);
        RavenDraw.quad(vc, p, e, g, h, i, u, v, u + w, v + w, RavenDraw.TEX, color, light);
        RavenDraw.quad(vc, p, a, b, g, e, u, v, u + w, v + w, RavenDraw.TEX, color, light);
        RavenDraw.quad(vc, p, d, c, h, i, u, v, u + w, v + w, RavenDraw.TEX, color, light);
        RavenDraw.quad(vc, p, a, d, i, e, u, v, u + w, v + w, RavenDraw.TEX, color, light);
        RavenDraw.quad(vc, p, b, c, h, g, u, v, u + w, v + w, RavenDraw.TEX, color, light);
    }

    // ---- 6: the awakening ----

    /** A raven in flight: x across the wings (mirrored), y up, z ahead. The first eight stars are the body. */
    private static final float[][] BODY = {{0, .06F, .66F}, {0, .12F, .44F}, {0, .05F, .20F}, {0, 0, -.12F}, {0, -.03F, -.42F}, {-.19F, -.06F, -.84F}, {.19F, -.06F, -.84F}, {0, -.06F, -.92F}};
    private static final int[][] BODY_LINES = {{0, 1}, {1, 2}, {2, 3}, {3, 4}, {4, 5}, {4, 6}, {4, 7}, {5, 7}, {7, 6}};
    /** Along the wing from the shoulder; the number is how much of the flap it takes. */
    private static final float[][] WING = {{.17F, .04F, .14F, .2F}, {.55F, .08F, .30F, .6F}, {.92F, .06F, .16F, 1F}, {1.32F, 0, -.16F, 1.5F}, {1.0F, 0, -.34F, 1.2F}, {.62F, 0, -.36F, .7F}, {.22F, 0, -.18F, .25F}};
    private static final int[][] WING_LINES = {{0, 1}, {1, 2}, {2, 3}, {3, 4}, {4, 5}, {5, 6}, {2, 4}, {1, 5}};

    static void awakening(RavenFrame f) {
        var fx = f.fx();
        float burst = f.time() - fx.burstAt;
        if (burst >= 0 && burst < 130)
            burst(f, burst);

        float awake = fx.awake.at(f.pt());
        if (awake <= 0.01F)
            return;

        var pose = f.pose().last();
        var glow = f.buffers().getBuffer(RavenDraw.glow());
        int blend = fx.blend();
        float t = f.time();

        // A dome of small stars, then the bird, drawn line by line.
        for (int i = 0; i < 64; i++) {
            float a = RavenDraw.hash(i, 21) * Mth.TWO_PI + t * 0.0015F, r = 0.35F + 1.75F * Mth.sqrt(RavenDraw.hash(i, 22));
            float y = 2.55F + 0.85F * (RavenDraw.hash(i, 23) - 0.35F) - 0.12F * r * r;
            float twinkle = 0.35F + 0.65F * Mth.square(Mth.sin(t * (0.03F + 0.05F * RavenDraw.hash(i, 24)) + i));
            float in = RavenDraw.smooth(awake * 3 - RavenDraw.hash(i, 25) * 1.5F);
            RavenDraw.star(glow, pose, 0.5F + Mth.cos(a) * r, y, 0.5F + Mth.sin(a) * r, f.right(), f.up(), 0.035F + 0.05F * RavenDraw.hash(i, 26), i, RavenDraw.argb(0.85F * twinkle * in, i % 3 == 0 ? RavenDraw.mix(blend, 0xFFFFFF, 0.4F) : 0xDDE4FF));
        }

        float course = t * 0.012F;
        var at = new Vec3(0.5 + 0.34 * Mth.cos(course), 2.42 + 0.06 * Mth.sin(t * 0.05F), 0.5 + 0.34 * Mth.sin(course));
        var turn = Axis.YP.rotation(-course).mul(Axis.ZP.rotation(0.20F)).mul(Axis.XP.rotation(-0.16F));
        float flap = Mth.sin(t * 0.085F);
        Vec3[] stars = new Vec3[BODY.length + WING.length * 2];
        for (int i = 0; i < BODY.length; i++)
            stars[i] = spot(turn, at, BODY[i][0], BODY[i][1], BODY[i][2]);
        for (int side = 0; side < 2; side++)
            for (int i = 0; i < WING.length; i++) {
                var w = WING[i];
                float s = side == 0 ? -1 : 1, lift = w[3] * w[0] * (0.42F * Mth.sin(t * 0.085F - w[0] * 0.8F) + 0.10F);
                stars[BODY.length + side * WING.length + i] = spot(turn, at, s * w[0], w[1] + lift, w[2]);
            }
        float drawn = RavenDraw.smooth(awake * 1.25F - 0.2F) * 26;
        int n = 0;
        for (var l : BODY_LINES)
            starLine(f, glow, stars[l[0]], stars[l[1]], drawn - n++, blend);
        for (int i = 0; i < WING_LINES.length; i++)
            for (int side = 0; side < 2; side++) {
                int o = BODY.length + side * WING.length;
                starLine(f, glow, stars[o + WING_LINES[i][0]], stars[o + WING_LINES[i][1]], drawn - n - i, blend);
            }
        for (int side = 0; side < 2; side++) {
            int o = BODY.length + side * WING.length;
            starLine(f, glow, stars[2], stars[o], drawn - 4, blend);
            starLine(f, glow, stars[o + 6], stars[3], drawn - 14, blend);
        }
        for (int i = 0; i < stars.length; i++) {
            float in = RavenDraw.smooth(awake * 2.5F - i * 0.05F);
            boolean big = i == 1 || i == 3 || i == BODY.length + 3 || i == BODY.length + WING.length + 3 || i == BODY.length + 2 || i == BODY.length + WING.length + 2;
            float size = (big ? 0.17F : 0.11F) * (0.85F + 0.25F * Mth.sin(t * 0.13F + i * 2));
            var s = stars[i];
            RavenDraw.halo(glow, pose, (float) s.x, (float) s.y, (float) s.z, f.right(), f.up(), size * 1.5F, RavenDraw.argb(0.45F * in, blend));
            RavenDraw.star(glow, pose, (float) s.x, (float) s.y, (float) s.z, f.right(), f.up(), size, 0, RavenDraw.argb(in, i == 1 ? 0xFFD27A : 0xFFFFFF));
        }

        // The circle of runes that carries it, turning around the shelf's top.
        for (int ring = 0; ring < 2; ring++) {
            int count = ring == 0 ? 30 : 18;
            float r = ring == 0 ? 1.12F : 0.80F, y = 1.10F + ring * 0.05F, spin = t * (ring == 0 ? 0.008F : -0.012F);
            var runes = f.buffers().getBuffer(RavenDraw.runes());
            for (int i = 0; i < count; i++) {
                float a = spin + i * Mth.TWO_PI / count;
                float in = RavenDraw.smooth(awake * 2 - (float) i / count);
                var out = new Vector3f(Mth.cos(a), 0.25F, Mth.sin(a)).normalize();
                var tangent = new Vector3f(-Mth.sin(a), 0, Mth.cos(a));
                int c = RavenDraw.mix(RavenShelfFx.STAT_COLORS[i % 3], 0xFFFFFF, 0.35F);
                for (int twice = 0; twice < 2; twice++)
                    RavenDraw.letter(runes, pose, i * 5 + ring * 3, 0.5F + Mth.cos(a) * r, y, 0.5F + Mth.sin(a) * r, tangent, out, 0.085F - ring * 0.02F, 0, RavenDraw.argb(in, c));
            }
            var g = f.buffers().getBuffer(RavenDraw.glow());
            for (int i = 0; i < 48; i++) {
                float a = i * Mth.TWO_PI / 48, b = (i + 1) * Mth.TWO_PI / 48;
                for (float rr : new float[] {r - 0.13F + ring * 0.04F, r + 0.13F - ring * 0.04F})
                    RavenDraw.ribbon(g, pose, new Vec3(0.5 + Mth.cos(a) * rr, y, 0.5 + Mth.sin(a) * rr), new Vec3(0.5 + Mth.cos(b) * rr, y, 0.5 + Mth.sin(b) * rr), f.eye(), 0.014F, 0.014F,
                            RavenDraw.argb(0.8F * awake, blend), RavenDraw.argb(0.8F * awake, blend));
            }
        }
    }

    private static Vec3 spot(Quaternionf turn, Vec3 at, float x, float y, float z) {
        var v = turn.transform(new Vector3f(x, y, z).mul(0.98F));
        return at.add(v.x, v.y, v.z);
    }

    private static void starLine(RavenFrame f, VertexConsumer glow, Vec3 a, Vec3 b, float progress, int color) {
        float p = Mth.clamp(progress, 0, 1);
        if (p <= 0)
            return;

        var end = a.lerp(b, p);
        RavenDraw.ribbon(glow, f.pose().last(), a, end, f.eye(), 0.045F, 0.045F, RavenDraw.argb(0.55F, color), RavenDraw.argb(0.55F, color));
        RavenDraw.ribbon(glow, f.pose().last(), a, end, f.eye(), 0.011F, 0.011F, RavenDraw.argb(0.95F, 0xFFFFFF), RavenDraw.argb(0.95F, 0xFFFFFF));
    }

    /** Pages thrown out of the shelf, a shock ring and a pillar of light. */
    private static void burst(RavenFrame f, float t) {
        var pose = f.pose().last();
        int blend = f.fx().blend();
        var solid = f.buffers().getBuffer(RavenDraw.SOLID);
        int bright = LightTexture.pack(14, 15);
        int pages = 25 + Math.round(60 * f.fx().burstPower);
        for (int i = 0; i < pages; i++) {
            float delay = RavenDraw.hash(i, 31) * 9;
            float age = t - delay, span = 60 + 60 * RavenDraw.hash(i, 32);
            if (age <= 0 || age >= span)
                continue;
            float a = (RavenDraw.hash(i, 33) - 0.5F) * 2.9F, speed = 0.09F + 0.17F * RavenDraw.hash(i, 34), rise = 0.05F + 0.13F * RavenDraw.hash(i, 35);
            // Thrown hard, stopped by the air, then sinking in slow swings.
            float flown = (1 - (float) Math.exp(-age * 0.085F)) / 0.085F;
            float sway = Math.min(1, age / 25F);
            float x = 0.5F + (RavenDraw.hash(i, 36) - 0.5F) * 0.7F + Mth.sin(a) * speed * flown + 0.16F * sway * Mth.sin(age * 0.12F + i);
            float y = 0.3F + 0.5F * RavenDraw.hash(i, 37) + rise * flown - 0.0125F * Math.max(0, age - 8);
            float z = 0.05F - Mth.cos(a) * speed * flown + 0.16F * sway * Mth.cos(age * 0.1F + i);
            float s = 0.085F * Mth.clamp(Math.min(age / 3F, (span - age) / 16F), 0, 1);
            var q = new Quaternionf().rotationYXZ(age * 0.09F * (i % 2 == 0 ? 1 : -1) + i, 0.9F * Mth.sin(age * 0.14F + i) + age * 0.25F * (1 - sway), age * 0.07F);
            var r = q.transform(new Vector3f(1, 0, 0));
            var u = q.transform(new Vector3f(0, 1, 0));
            RavenDraw.quad(solid, pose, page(x, y, z, r, u, -s, s * 1.4F), page(x, y, z, r, u, s, s * 1.4F), page(x, y, z, r, u, s, -s * 1.4F), page(x, y, z, r, u, -s, -s * 1.4F),
                    16, 0, 24, 12, RavenDraw.TEX, 0xFFFFFFFF, bright);
        }

        var glow = f.buffers().getBuffer(RavenDraw.glow());
        if (t < 34) {
            float p = t / 34, r = 0.4F + 3.4F * (1 - (1 - p) * (1 - p)), fade = (1 - p) * (1 - p);
            for (int i = 0; i < 64; i++) {
                float a = i * Mth.TWO_PI / 64, b = (i + 1) * Mth.TWO_PI / 64;
                var from = new Vec3(0.5 + Mth.cos(a) * r, 0.5, 0.5 + Mth.sin(a) * r);
                var to = new Vec3(0.5 + Mth.cos(b) * r, 0.5, 0.5 + Mth.sin(b) * r);
                RavenDraw.ribbon(glow, pose, from, to, f.eye(), 0.30F * fade + 0.03F, 0.30F * fade + 0.03F, RavenDraw.argb(fade, blend), RavenDraw.argb(fade, blend));
                RavenDraw.ribbon(glow, pose, from, to, f.eye(), 0.06F, 0.06F, RavenDraw.argb(fade, 0xFFFFFF), RavenDraw.argb(fade, 0xFFFFFF));
            }
            float flash = (float) Math.exp(-t * 0.16F);
            RavenDraw.halo(glow, pose, 0.5F, 0.5F, -0.15F, f.right(), f.up(), 2.1F, RavenDraw.argb(0.9F * flash, RavenDraw.mix(blend, 0xFFFFFF, 0.5F)));
        }
        if (t < 60) {
            float up = RavenDraw.smooth(t / 10), fade = 1 - RavenDraw.smooth((t - 20) / 40);
            var foot = new Vec3(0.5, 0.95, 0.5);
            var top = new Vec3(0.5, 0.95 + 9 * up, 0.5);
            RavenDraw.ribbon(glow, pose, foot, top, f.eye(), 0.62F, 0.35F, RavenDraw.argb(0.55F * fade, blend), RavenDraw.argb(0, blend));
            RavenDraw.ribbon(glow, pose, foot, top, f.eye(), 0.18F, 0.08F, RavenDraw.argb(0.8F * fade, 0xFFFFFF), RavenDraw.argb(0, 0xFFFFFF));
        }
        if (t < 46) {
            // Runes shot out with the pages.
            var runes = f.buffers().getBuffer(RavenDraw.runes());
            for (int i = 0; i < 60; i++) {
                float a = RavenDraw.hash(i, 41) * Mth.TWO_PI, v = 0.05F + 0.13F * RavenDraw.hash(i, 42), flown = (1 - (float) Math.exp(-t * 0.07F)) / 0.07F;
                float y = 0.5F + (RavenDraw.hash(i, 43) * 0.13F - 0.02F) * flown;
                int c = RavenDraw.mix(RavenShelfFx.STAT_COLORS[i % 3], 0xFFFFFF, 0.3F);
                RavenDraw.letter(runes, pose, i, 0.5F + Mth.cos(a) * v * flown, y, 0.5F + Mth.sin(a) * v * flown, f.right(), f.up(), 0.08F, 0, RavenDraw.argb(1 - t / 46, c));
            }
        }
    }

    private static Vector3f page(float x, float y, float z, Vector3f r, Vector3f u, float a, float b) {
        return new Vector3f(x + r.x * a + u.x * b, y + r.y * a + u.y * b, z + r.z * a + u.z * b);
    }

    // ---- 8: a little extra for the day's temper ----

    static void mood(RavenFrame f) {
        var fx = f.fx();
        var pose = f.pose().last();
        float life = fx.life.at(f.pt());
        if (fx.mood == RavenMood.SLEEPY) {
            var letters = f.buffers().getBuffer(RavenDraw.letters());
            for (int i = 0; i < 3; i++) {
                float u = Mth.frac(f.time() / 90F + i / 3F);
                float x = 0.72F + 0.22F * u + 0.05F * Mth.sin(u * 9 + i), y = 0.95F + 0.75F * u, s = 0.05F + 0.07F * u;
                for (int twice = 0; twice < 2; twice++)
                    RavenDraw.letter(letters, pose, 25, x, y, -0.1F - 0.1F * u, f.right(), f.up(), s, 0.25F * Mth.sin(u * 6), RavenDraw.argb(Mth.sin(u * Mth.PI) * life, 0xC9B8FF));
            }
        } else if (fx.mood == RavenMood.PROUD) {
            var glow = f.buffers().getBuffer(RavenDraw.glow());
            float sweep = f.time() * 0.018F % 2.2F - 0.5F;
            if (sweep > 0.02F && sweep < 0.98F) {
                float fade = Mth.sin(sweep * Mth.PI) * life;
                for (int i = 0; i < 2; i++)
                    RavenDraw.star(glow, pose, sweep, i == 0 ? 0.80F : 0.34F, -0.08F, f.right(), f.up(), 0.16F * fade, f.time() * 0.04F, RavenDraw.argb(fade, 0xFFD98A));
                RavenDraw.halo(glow, pose, sweep, 0.55F, -0.06F, f.right(), f.up(), 0.5F, RavenDraw.argb(0.3F * fade, 0xFFC45A));
            }
        }
    }
}
