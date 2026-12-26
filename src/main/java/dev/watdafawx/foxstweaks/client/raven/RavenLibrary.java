package dev.watdafawx.foxstweaks.client.raven;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.inventory.InventoryMenu;

/**
 * The endless library behind the books: a corridor of ordinary blocks, three wide and three high, in the block textures the player
 * has loaded.
 *
 * <p>There is no portal shader and no stencil, because a shader pack would replace the first and Sodium/Iris fight the second. Instead
 * every face of a real corridor that starts at the shelf's back wall is projected, on the CPU, along the line from the camera to
 * where it would be, onto a sheet thinner than that wall ({@link #NEAR}..{@link #FAR}), and cut at the opening's edge. Straight lines stay
 * straight under that projection, so the picture is exactly what a hole in the wall would show, with true parallax, as plain quads
 * that any pack draws. The sheet keeps the corridor's depth order, so the depth buffer still sorts it. Textures do not survive the
 * projection by themselves (the sheet has no perspective of its own), so near faces are drawn in small pieces.
 */
final class RavenLibrary {
    private static final float NEAR = 0.885F;
    private static final float FAR = 0.931F;
    private static final float X0 = 1F / 16F;
    private static final float X1 = 15F / 16F;
    private static final float Y0 = 1F / 16F;
    private static final float Y1 = 15F / 16F;

    /** One block of the corridor: a little over half a real one, so that walls and ceiling show from a few steps away. */
    private static final float B = 0.6F;
    private static final float P = B / 16F;
    private static final float LEFT = 0.5F - 1.5F * B;
    private static final float RIGHT = 0.5F + 1.5F * B;
    private static final float FLOOR = -0.30F;
    private static final float CEILING = FLOOR + 3 * B;
    /** Long enough for the mist to close before the end. */
    private static final int LENGTH = 34;
    /** A frame of logs and a lantern every so many blocks. */
    private static final int BAY = 4;

    private static final int N = 8;
    // one polygon being cut: x, y, 1/depth, r, g, b, u, v per corner
    private final float[][] in = new float[12][N];
    private final float[][] out = new float[12][N];
    private int count;

    private VertexConsumer vc;
    private PoseStack.Pose pose;
    private float cx, cy, cz;
    private float power;
    private int alpha = 255;

    private static TextureAtlasSprite tex(String path) {
        return Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(ResourceLocation.withDefaultNamespace(path));
    }

    void draw(RavenFrame f) {
        cx = (float) f.eye().x;
        cy = (float) f.eye().y;
        cz = (float) f.eye().z;
        // From the side or behind the opening cannot be seen (and the projection would turn inside out).
        if (cz > NEAR - 0.05F)
            return;

        var fx = f.fx();
        int blend = fx.blend();
        power = 1F + 0.35F * RavenDraw.smooth(fx.awake.at(f.pt()));
        vc = f.buffers().getBuffer(RavenDraw.hall());
        pose = f.pose().last();

        TextureAtlasSprite books = tex("block/bookshelf"), chiseled = tex("block/chiseled_bookshelf_occupied"), log = tex("block/dark_oak_log"),
                beam = tex("block/stripped_dark_oak_log"), planks = tex("block/dark_oak_planks"), floor = tex("block/deepslate_tiles"), wool = tex("block/white_wool"),
                lantern = tex("block/lantern"), dark = tex("block/black_concrete");
        int carpet = RavenDraw.mix(RavenDraw.scale(blend, 0.50F), 0x35284C, 0.30F);
        int mist = RavenDraw.mix(0x4A3C86, blend, 0.30F);

        float end = NEAR + LENGTH * B;
        for (int k = LENGTH - 1; k >= 0; k--) {
            float z = NEAR + k * B;
            int cuts = k < 3 ? 4 : k < 7 ? 2 : 1;
            boolean frame = k % BAY == 1;
            for (int row = 0; row < 3; row++) {
                float y = FLOOR + row * B;
                for (int side = 0; side < 2; side++) {
                    var t = frame ? log : RavenDraw.hash(k * 7 + side, row * 5 + 2) < 0.22F ? chiseled : books;
                    side(t, side == 0 ? LEFT : RIGHT, y, z, cuts, 0x999999);
                }
            }
            for (int col = 0; col < 3; col++) {
                flat(floor, LEFT + col * B, FLOOR, z, cuts, 0xFFFFFF);
                flat(frame ? beam : planks, LEFT + col * B, CEILING, z, cuts, 0x8C8C8C);
            }
            flat(wool, LEFT + B, FLOOR + P, z, cuts, carpet);
            if (frame)
                lantern(lantern, dark, z + B / 2);
        }
        books(f, false);
        books(f, true);
        mist(f, mist);
        lights(f, blend, mist, end);
        runes(f, blend);
    }

    /** A hanging lantern, as its block model has it. */
    private void lantern(TextureAtlasSprite t, TextureAtlasSprite chain, float z) {
        float top = CEILING - 5 * P;
        wall(chain, 0.5F - P / 2, 0.5F + P / 2, top, CEILING, z, 0x9A9AB0);
        box(t, 2 * P, top - 2 * P, top, z, 1, 0, 5, 2);
        box(t, 3 * P, top - 9 * P, top - 2 * P, z, 0, 2, 6, 9);
        float y = top - 9 * P, r = 3 * P;
        piece(t, 0.5F - r, y, z - r, 0, 9, 0.5F + r, y, z - r, 6, 9, 0.5F + r, y, z + r, 6, 15, 0.5F - r, y, z + r, 0, 15, 0xFFFFFF, true);
    }

    /** Front and both sides of a square post around the middle of the corridor. */
    private void box(TextureAtlasSprite t, float r, float y0, float y1, float z, float u0, float v0, float u1, float v1) {
        for (int s = -1; s <= 1; s += 2)
            piece(t, 0.5F + s * r, y1, z - r, u0, v0, 0.5F + s * r, y1, z + r, u1, v0, 0.5F + s * r, y0, z + r, u1, v1, 0.5F + s * r, y0, z - r, u0, v1, 0xD8D8D8, true);
        piece(t, 0.5F - r, y1, z - r, u0, v0, 0.5F + r, y1, z - r, u1, v0, 0.5F + r, y0, z - r, u1, v1, 0.5F - r, y0, z - r, u0, v1, 0xFFFFFF, true);
    }

    // ---- the books in it ----

    private static final int COURIERS = 9;
    private static final int SHUFFLERS = 12;
    private static final int[] BINDINGS = {0x7A3038, 0x2F6B4A, 0x4A3690, 0x9A6A2C, 0x2F4F8A, 0x7A3A8A, 0x8A8062};

    /** Real books, as on the shelf itself: couriers cross from one wall to the other, and now and then a stretch of wall is dealt anew. */
    private void books(RavenFrame f, boolean gold) {
        vc = f.buffers().getBuffer(gold ? RavenDraw.veil() : RavenDraw.lit());
        this.gold = gold;
        bias = gold ? 0.00012F : 0;
        for (int i = 0; i < COURIERS; i++) {
            float clock = f.time() / (150 + 60 * RavenDraw.hash(i, 71)) + RavenDraw.hash(i, 72) * 9;
            int turn = Mth.floor(clock);
            int side = (turn + i & 1) == 0 ? -1 : 1;
            var from = slot(i, turn, side);
            var to = slot(i, turn + 1, -side);
            book(f, i, from, to, side, -side, clock - turn, 0);
        }
        // The dealing: a dozen at once out of one wall, tumbling, and back into each other's gaps.
        float clock = f.time() / 210;
        int deal = Mth.floor(clock), side = (deal & 1) == 0 ? 1 : -1;
        float z = NEAR + (1.6F + 2.6F * RavenDraw.hash(deal, 81)) * B;
        for (int i = 0; i < SHUFFLERS; i++) {
            float p = ((clock - deal) * 210 - 40 - 22 * RavenDraw.hash(i, deal + 82)) / 46;
            if (p <= 0 || p >= 1)
                continue;
            int other = (i * 5 + 4) % SHUFFLERS;
            book(f, 20 + i + deal * 3, place(i, side, z), place(other, side, z), side, side, p, 0.30F + 0.35F * RavenDraw.hash(i, 83));
        }
        bias = 0;
    }

    /** A gap in the wall for a courier: which block, which shelf of it. */
    private static Vector3f slot(int i, int turn, int side) {
        float z = NEAR + (1.2F + i * 0.95F + 2.4F * (RavenDraw.hash(i * 13 + turn, 73) - 0.3F)) * B;
        int shelf = 1 + (int) (RavenDraw.hash(i * 17 + turn, 74) * 4);
        return new Vector3f(side < 0 ? LEFT : RIGHT, FLOOR + shelf * B / 2 + P, z);
    }

    private static Vector3f place(int i, int side, float z) {
        return new Vector3f(side < 0 ? LEFT : RIGHT, FLOOR + (1 + i / 4) * B / 2 + P, z + (i % 4 + 0.5F) * 0.5F * B);
    }

    /** One book on its way. {@code reach} 0: across the hall with open wings; else that far out of the wall and back. */
    private void book(RavenFrame f, int id, Vector3f from, Vector3f to, int sideFrom, int sideTo, float p, float reach) {
        float t = f.time() + id * 13;
        boolean courier = reach == 0;
        // Couriers wait in the wall, slip out, cross, slip in.
        float go = courier ? Mth.clamp((p - 0.12F) / 0.76F, 0, 1) : p;
        if (go <= 0 || go >= 1)
            return;

        float e = RavenDraw.smooth(go), air = Mth.sin(go * Mth.PI), out = Math.min(1, air * 2.2F);
        float x = Mth.lerp(e, from.x + sideFrom * 0.22F, to.x + sideTo * 0.22F), y = Mth.lerp(e, from.y, to.y), z = Mth.lerp(e, from.z, to.z);
        if (courier) {
            y += air * 0.22F + 0.03F * Mth.sin(t * 0.13F);
            z += air * 0.5F * (RavenDraw.hash(id, 75) - 0.5F);
        } else {
            x -= sideFrom * (air * reach + Math.min(1, air * 2.5F) * 0.30F);
            y += air * 0.08F * (id % 2 == 0 ? 1 : -1);
        }
        // In the wall the spine looks into the hall. In between it turns to show itself.
        float yaw = Mth.lerp(e, sideFrom, sideTo) * Mth.HALF_PI;
        var local = new PoseStack();
        local.translate(x, y, z);
        local.mulPose(new Quaternionf().rotateY(yaw + (courier ? 0 : air * 1.3F * (id % 3 - 1))).rotateZ(air * (courier ? 0.25F * Mth.sin(t * 0.09F) : 0.8F * (id % 2 == 0 ? 1 : -1)))
                .rotateX(courier ? -0.5F * out : 0));
        float scale = 0.80F;
        local.scale(scale, scale, scale);
        var size = new RavenTome.Size((3 + id % 2) * RavenTome.TX, (9 + id % 3) * RavenTome.TX, 8 * RavenTome.TX);
        float open = courier ? out * Mth.clamp(0.62F + 0.40F * Mth.sin(t * 0.55F), 0.05F, 1.1F) : 0;
        light = Math.min(1F, light(x, y, z) * power * 1.15F) * fade(z);
        RavenTome.draw(local.last(), into, size, open, courier && out > 0.5F ? new float[] {t * 0.05F % 1.3F} : NO_PAGES, Math.floorMod(id * 5, 8), BINDINGS[Math.floorMod(id, BINDINGS.length)],
                LightTexture.FULL_BRIGHT);
    }

    private static final float[] NO_PAGES = {};
    /** Drawing the gold on the bindings: it has holes, which only a blended buffer respects, and lies a hair above them. */
    private boolean gold;
    private float bias;
    private float light;

    /** Takes a book's quads in the hall's own space and sends them through the same projection as the walls. */
    private final VertexConsumer into = new VertexConsumer() {
        private int at;

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            place(in[at], x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            in[at][3] = r;
            in[at][4] = g;
            in[at][5] = b;
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            in[at][6] = u;
            in[at][7] = v;
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        /** The last thing a vertex gets. Faces are shaded as the game shades a block's. */
        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            float s = light * (0.62F + 0.38F * Math.max(0, y) + 0.20F * Math.abs(z));
            for (int c = 3; c < 6; c++)
                in[at][c] *= Math.min(1, s);
            if (++at == 4) {
                at = 0;
                count = 4;
                float u = in[0][6] * RavenDraw.TEX, v = in[0][7] * RavenDraw.TEX;
                if (gold == (v > 29 && v < 43 || v < 1 && u > 35.5F && u < 47))
                    emit();
            }
            return this;
        }
    };

    /**
     * The mist that makes the end impossible to find: a thin veil across the corridor at every block, so whatever lies deeper is
     * behind more of them. They stand where blocks meet, which hides their edges.
     */
    private void mist(RavenFrame f, int color) {
        vc = f.buffers().getBuffer(RavenDraw.veil());
        for (int k = LENGTH; k >= 2; k--) {
            float breath = 0.85F + 0.15F * Mth.sin(f.time() * 0.02F - k * 0.7F);
            float a = k == LENGTH ? 1 : Math.min(0.26F, 0.016F * k) * breath;
            float z = NEAR + k * B - 0.004F;
            int c = RavenDraw.scale(color, 0.70F + 0.012F * k);
            float[][] at = {{LEFT, CEILING}, {RIGHT, CEILING}, {RIGHT, FLOOR}, {LEFT, FLOOR}};
            for (int i = 0; i < 4; i++) {
                place(in[i], at[i][0], at[i][1], z);
                in[i][3] = c >> 16 & 255;
                in[i][4] = c >> 8 & 255;
                in[i][5] = c & 255;
                in[i][6] = in[i][7] = 3 / RavenDraw.TEX;
            }
            count = 4;
            alpha = (int) (a * 255);
            emit();
        }
        alpha = 255;
    }

    private void lights(RavenFrame f, int blend, int mist, float end) {
        var glow = f.buffers().getBuffer(RavenDraw.glow());
        for (int k = LENGTH - 1; k >= 0; k--)
            if (k % BAY == 1) {
                float z = NEAR + (k + 0.5F) * B, fade = fade(z);
                sprite(glow, 0.5F, CEILING - 10 * P, z, 0.55F, RavenDraw.argb(0.22F * fade * power, 0xFFA040));
            }
        sprite(glow, 0.5F, FLOOR + 1.3F * B, end, 3.2F, RavenDraw.argb(0.40F * power, RavenDraw.mix(mist, blend, 0.5F)));
        // Banks of it creep along the floor towards you.
        for (int i = 0; i < 14; i++) {
            float run = 11, u = Mth.frac(RavenDraw.hash(i, 51) - f.time() * 0.0009F * (0.7F + RavenDraw.hash(i, 52)));
            float x = 0.5F + (RavenDraw.hash(i, 53) - 0.5F) * 1.5F + 0.15F * Mth.sin(f.time() * 0.011F + i * 2.3F), y = FLOOR + 0.12F + 0.55F * RavenDraw.hash(i, 54) * u;
            sprite(glow, x, y, NEAR + 0.5F + u * run, 0.55F + 0.5F * RavenDraw.hash(i, 55), RavenDraw.argb(0.27F * Mth.sin(u * Mth.PI) * (0.7F + 0.3F * Mth.sin(f.time() * 0.03F + i)), mist));
        }
    }

    /** Enchanting runes that come winding out of the mist, as they fly from a shelf to a table, and go out before they reach you. */
    private void runes(RavenFrame f, int blend) {
        var letters = f.buffers().getBuffer(RavenDraw.runes());
        int n = 54;
        float run = 9.5F;
        for (int i = 0; i < n; i++) {
            float u = Mth.frac(RavenDraw.hash(i, 61) - f.time() * 0.0022F * (0.6F + 0.8F * RavenDraw.hash(i, 62)));
            float a = i * 2.4F + u * 7F + f.time() * 0.006F, r = 0.22F + 0.50F * RavenDraw.hash(i, 63);
            float x = 0.5F + Mth.cos(a) * r, y = FLOOR + 1.45F * B + Mth.sin(a) * r * 0.85F + 0.04F * Mth.sin(f.time() * 0.07F + i);
            float in = Mth.clamp(Math.min(u * 7, (1 - u) * 3), 0, 1), twinkle = 0.75F + 0.25F * Mth.sin(f.time() * 0.11F + i * 1.7F);
            int color = RavenDraw.mix(i % 4 == 0 ? RavenShelfFx.STAT_COLORS[i / 4 % 3] : blend, 0xFFFFFF, 0.30F);
            int c = 'a' + (int) (RavenDraw.hash(i * 7, (int) (f.time() / 45 + i * 0.37F)) * 26);
            sprite(letters, x, y, NEAR + 0.25F + u * run, 0.058F, c % 16 * 8, c / 16 * 8, 8, RavenDraw.argb(0.95F * in * twinkle, color));
        }
    }

    // ---- faces of blocks ----

    /** The inner face of a wall block. */
    private void side(TextureAtlasSprite t, float x, float y, float z, int cuts, int tint) {
        float s = B / cuts, w = 16F / cuts;
        for (int i = 0; i < cuts; i++)
            for (int j = 0; j < cuts; j++) {
                float z0 = z + i * s, y1 = y + B - j * s;
                piece(t, x, y1, z0, i * w, j * w, x, y1, z0 + s, (i + 1) * w, j * w, x, y1 - s, z0 + s, (i + 1) * w, (j + 1) * w, x, y1 - s, z0, i * w, (j + 1) * w, tint, false);
            }
    }

    /** The upper or lower face of a floor or ceiling block. */
    private void flat(TextureAtlasSprite t, float x, float y, float z, int cuts, int tint) {
        float s = B / cuts, w = 16F / cuts;
        for (int i = 0; i < cuts; i++)
            for (int j = 0; j < cuts; j++) {
                float z0 = z + i * s, x0 = x + j * s;
                piece(t, x0, y, z0, j * w, i * w, x0 + s, y, z0, (j + 1) * w, i * w, x0 + s, y, z0 + s, (j + 1) * w, (i + 1) * w, x0, y, z0 + s, j * w, (i + 1) * w, tint, false);
            }
    }

    private void wall(TextureAtlasSprite t, float x0, float x1, float y0, float y1, float z, int tint) {
        piece(t, x0, y1, z, 0, 0, x1, y1, z, 16, 0, x1, y0, z, 16, 16, x0, y0, z, 0, 16, tint, false);
    }

    private void piece(TextureAtlasSprite t, float x0, float y0, float z0, float u0, float v0, float x1, float y1, float z1, float u1, float v1,
                       float x2, float y2, float z2, float u2, float v2, float x3, float y3, float z3, float u3, float v3, int tint, boolean lit) {
        corner(0, t, x0, y0, z0, u0, v0, tint, lit);
        corner(1, t, x1, y1, z1, u1, v1, tint, lit);
        corner(2, t, x2, y2, z2, u2, v2, tint, lit);
        corner(3, t, x3, y3, z3, u3, v3, tint, lit);
        count = 4;
        emit();
    }

    // ---- light and projection ----

    private static float fade(float z) {
        return (float) Math.exp(-(z - NEAR) * 0.09F);
    }

    /** Block light from the nearest lantern, falling off a level per block as the game's does. */
    private static float light(float x, float y, float z) {
        float block = (z - NEAR) / B, bay = Mth.positiveModulo(block - 1.5F, BAY);
        float dz = Math.min(bay, BAY - bay), dx = Math.abs(x - 0.5F) / B, dy = Math.abs(CEILING - 9 * P - y) / B;
        float level = Math.max(0, 1 - (dx + dy + dz) / 9F);
        return 0.16F + 0.95F * level / (4 - 3 * level) * 1.9F;
    }

    private void place(float[] c, float x, float y, float z) {
        float w = 1F / (z - cz);
        float t = (NEAR - cz) * w;
        c[0] = cx + (x - cx) * t;
        c[1] = cy + (y - cy) * t;
        c[2] = w;
    }

    private void corner(int i, TextureAtlasSprite tex, float x, float y, float z, float u, float v, int tint, boolean lit) {
        var c = in[i];
        place(c, x, y, z);
        float s = (lit ? 1F : Math.min(1F, light(x, y, z) * power)) * fade(z);
        // Lantern light is a little warm, the depth a little violet.
        c[3] = (tint >> 16 & 255) * s;
        c[4] = (tint >> 8 & 255) * s * 0.93F;
        c[5] = (tint & 255) * s * (0.80F + 0.2F * (1 - fade(z)));
        c[6] = tex.getU(u / 16F);
        c[7] = tex.getV(v / 16F);
    }

    private void emit() {
        cut(0, X0, true);
        cut(0, X1, false);
        cut(1, Y0, true);
        cut(1, Y1, false);
        if (count < 3)
            return;

        for (int i = 1; i + 1 < count; i += 2) {
            put(in[0]);
            put(in[i]);
            put(in[i + 1]);
            put(in[Math.min(i + 2, count - 1)]);
        }
    }

    private void put(float[] c) {
        float depth = cz + 1F / c[2] - NEAR;
        float z = NEAR + (FAR - NEAR) * depth / (depth + 4F);
        z -= bias;
        float t = (z - cz) / (NEAR - cz);
        RavenDraw.vertex(vc, pose, cx + (c[0] - cx) * t, cy + (c[1] - cy) * t, z, c[6], c[7],
                alpha << 24 | (int) c[3] << 16 | (int) c[4] << 8 | (int) c[5], LightTexture.FULL_BRIGHT, 0, 0, -1);
    }

    /** Sutherland-Hodgman against one edge of the opening. */
    private void cut(int axis, float at, boolean keepAbove) {
        int n = 0;
        for (int i = 0; i < count; i++) {
            float[] a = in[i], b = in[(i + 1) % count];
            float da = keepAbove ? a[axis] - at : at - a[axis], db = keepAbove ? b[axis] - at : at - b[axis];
            if (da >= 0)
                System.arraycopy(a, 0, out[n++], 0, N);
            if (da >= 0 != db >= 0) {
                float t = da / (da - db);
                for (int j = 0; j < N; j++)
                    out[n][j] = a[j] + (b[j] - a[j]) * t;
                n++;
            }
        }
        count = n;
        for (int i = 0; i < n; i++)
            System.arraycopy(out[i], 0, in[i], 0, N);
    }

    /** A soft light at a point of the corridor, cut at the opening like everything else. */
    private void sprite(VertexConsumer glowBuffer, float x, float y, float z, float size, int color) {
        sprite(glowBuffer, x, y, z, size, 0, 64, 32, color);
    }

    /** The same with the square of texels at (u,v) in a 128 texture. */
    private void sprite(VertexConsumer glowBuffer, float x, float y, float z, float size, float u, float v, float side, int color) {
        float t = (NEAR - cz) / (z - cz);
        float px = cx + (x - cx) * t, py = cy + (y - cy) * t, r = size * t;
        float x0 = Math.max(X0, px - r), x1 = Math.min(X1, px + r), y0 = Math.max(Y0, py - r), y1 = Math.min(Y1, py + r);
        if (x1 <= x0 || y1 <= y0)
            return;

        // In the shelf's frame x runs to the viewer's left or right with the block; the glyphs must not come out mirrored.
        float u0 = u + (x0 - px + r) / (2 * r) * side, u1 = u + (x1 - px + r) / (2 * r) * side;
        float v0 = v + (py + r - y0) / (2 * r) * side, v1 = v + (py + r - y1) / (2 * r) * side;
        float at = NEAR - 0.003F;
        RavenDraw.quad(glowBuffer, pose, RavenDraw.v(x0, y0, at), RavenDraw.v(x1, y0, at), RavenDraw.v(x1, y1, at), RavenDraw.v(x0, y1, at),
                u0, v0, u1, v1, RavenDraw.TEX, color, LightTexture.FULL_BRIGHT);
    }
}
