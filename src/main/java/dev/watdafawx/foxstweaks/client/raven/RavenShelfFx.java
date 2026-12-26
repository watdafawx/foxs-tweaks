package dev.watdafawx.foxstweaks.client.raven;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.raven.RavenShelf;
import dev.watdafawx.foxstweaks.raven.RavenShelfBlock;
import dev.watdafawx.foxstweaks.raven.RavenShelfBlockEntity;
import dev.watdafawx.foxstweaks.raven.RavenShelfSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * What one shelf is doing on this client: where its books are, whether the eye is open, who it is looking at. Advanced once
 * a tick; {@link RavenShelfRenderer} only reads it. Purely decorative and never sent anywhere, so two players may see the
 * same shelf in two states.
 */
final class RavenShelfFx {
    static final int GREEN = 0x3FCB55;
    static final int RED = 0xF0413C;
    static final int PURPLE = 0xA63CF0;
    static final int[] STAT_COLORS = {GREEN, RED, PURPLE};
    private static final int[] PLAIN = {0x3B2C3F, 0x2C2A3C, 0x47352B, 0x33303A, 0x4A3040};
    static final int TITLES = 100;
    /** Titles not shown yet. Shared by all shelves: none comes back before every other one has been. */
    private static final List<Integer> UNSEEN = new ArrayList<>();

    // Dev-only overrides for the video recorder; null = behave normally.
    @Nullable static Boolean devWatched;
    @Nullable static Boolean devAimed;
    @Nullable static RavenMood devMood;
    @Nullable static Boolean devEye;

    /** A number that glides: this tick's and last tick's value. */
    static final class Glide {
        float old;
        float now;

        void toward(float target, float rate) {
            old = now;
            now += (target - now) * rate;
            if (Math.abs(target - now) < 0.0005F)
                now = target;
        }

        void step(float target, float step) {
            old = now;
            now = Mth.approach(now, target, step);
        }

        float at(float pt) {
            return Mth.lerp(pt, old, now);
        }
    }

    /** One book. Its identity (binding, size, temper) is fixed; its place on the shelf is not. */
    static final class Book {
        int index;
        /** Thickness and height in texels (half pixels). */
        int thick;
        int high;
        int design;
        float tone;
        float pick;
        float depth;
        /** Left edge in texels from the cavity's left wall, and shelf 0 (lower) or 1 (upper). */
        float x;
        int row;
        float fromX;
        int fromRow;
        int moveStart = -1000;
        int moveTime = 1;
        float reach;
        int color;
        float glow;
        /** Circles the shelf when orbiting is on, and at which place of the ring. */
        int orbit = -1;

        /** 0 at the old place, 1 at the new one. */
        float moved(float time) {
            return Mth.clamp((time - moveStart) / moveTime, 0F, 1F);
        }
    }

    final RavenShelfBlockEntity shelf;
    final BlockPos pos;
    final Book[] books = new Book[16];
    private final Random random;
    int age;
    boolean near;
    boolean watched = true;
    private boolean occluded;
    private int nextShuffle;
    RavenMood mood = RavenMood.CALM;
    final Glide[] stats = {new Glide(), new Glide(), new Glide()};
    final Glide life = new Glide();

    final Glide eye = new Glide();
    final Glide lids = new Glide();
    final Glide gazeX = new Glide();
    final Glide gazeY = new Glide();
    final Glide pupil = new Glide();
    private int eyeClock;
    private int blinkAt = 40;
    private int blinkLength = 5;
    private float dartX;
    private float dartY;
    private int dartAt;

    final Glide orbit = new Glide();
    /** The orbit's own clock, so a change of speed never makes the books jump. */
    final Glide orbitPhase = new Glide();
    final Glide familiar = new Glide();
    @Nullable BlockPos familiarAt;
    final Glide awake = new Glide();
    int burstAt = -10000;
    /** How much power the last enchantment had, 0-1: how large the burst is. */
    float burstPower = 1;
    private int seenAwakenings;
    private boolean wasAimed;
    final Glide title = new Glide();
    int titleIndex = -1;
    int titleAge;
    final Glide lean = new Glide();
    /** The middle books drawing aside for someone who looks in from close by. */
    final Glide part = new Glide();
    private boolean eyeOpen;
    @Nullable BlockPos reader;
    Vec3 viewer = Vec3.ZERO;

    RavenShelfFx(RavenShelfBlockEntity shelf) {
        this.shelf = shelf;
        this.pos = shelf.getBlockPos();
        this.random = new Random(pos.asLong() * 31 + 7);
        List<Integer> sizes = new ArrayList<>(List.of(3, 3, 3, 3, 4, 4, 4, 4, 3, 3, 3, 3, 4, 4, 4, 4));
        int[] ring = {1, 5, 8, 12, 3, 14};
        for (int i = 0; i < 16; i++) {
            var b = books[i] = new Book();
            b.index = i;
            b.thick = sizes.get(i);
            b.high = 9 + random.nextInt(4);
            b.design = random.nextInt(8);
            b.tone = 0.82F + random.nextFloat() * 0.36F;
            b.pick = (i * 0.618034F + 0.13F) % 1F;
            b.depth = random.nextFloat();
            b.color = PLAIN[i % PLAIN.length];
        }
        for (int i = 0; i < ring.length; i++)
            books[ring[i]].orbit = i;
        arrange(false);
        seenAwakenings = shelf.awakenings;
        for (int i = 0; i < 3; i++)
            stats[i].old = stats[i].now = shelf.settings().stat(i) / 100F;
        lids.now = lids.old = 0;
        nextShuffle = 20;
    }

    static RavenShelfFx of(RavenShelfBlockEntity shelf) {
        if (shelf.fx instanceof RavenShelfFx fx)
            return fx;

        var made = new RavenShelfFx(shelf);
        shelf.fx = made;
        return made;
    }

    // ---- space: the shelf's own frame has its front at z=0 looking to -z ----

    Direction facing() {
        return shelf.getBlockState().getValue(RavenShelfBlock.FACING);
    }

    float yaw() {
        return 180F - facing().toYRot();
    }

    Vec3 toLocal(Vec3 world) {
        return rotate(world.subtract(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5), -yaw()).add(0.5, 0.5, 0.5);
    }

    static Vec3 rotate(Vec3 v, float degrees) {
        double a = Math.toRadians(degrees), c = Math.cos(a), s = Math.sin(a);
        return new Vec3(v.x * c + v.z * s, v.y, -v.x * s + v.z * c);
    }

    // ---- books ----

    /** Deals the books onto the two shelves anew. Each shelf always gets four thin and four thick ones, which fill it exactly. */
    private void arrange(boolean animate) {
        List<Book> thin = new ArrayList<>(), thick = new ArrayList<>();
        for (var b : books)
            (b.thick == 3 ? thin : thick).add(b);
        Collections.shuffle(thin, random);
        Collections.shuffle(thick, random);
        for (int row = 0; row < 2; row++) {
            List<Book> line = new ArrayList<>(thin.subList(row * 4, row * 4 + 4));
            line.addAll(thick.subList(row * 4, row * 4 + 4));
            Collections.shuffle(line, random);
            layout(line, row, animate);
        }
    }

    private void layout(List<Book> line, int row, boolean animate) {
        float x = 0;
        for (var b : line) {
            if (animate && (b.x != x || b.row != row)) {
                b.fromX = b.x;
                b.fromRow = b.row;
                b.moveStart = age + random.nextInt(14);
                b.moveTime = 16 + random.nextInt(12);
                b.reach = 0.32F + random.nextFloat() * 0.45F;
            }
            b.x = x;
            b.row = row;
            x += b.thick;
        }
    }

    private boolean moving() {
        for (var b : books)
            if (b.moveStart > -1000 && b.moved(age) < 1)
                return true;
        return false;
    }

    private void tickBooks(RavenShelfSettings s) {
        for (int i = 0; i < 3; i++)
            stats[i].toward(s.stat(i) / 100F, 0.25F);
        float e = stats[0].now, q = stats[1].now, a = stats[2].now, total = e + q + a;
        float coloured = total < 0.01F ? 0 : Math.min(1F, 0.3F + total * 0.55F);
        for (var b : books) {
            int want;
            float glow = 0;
            if (b.pick >= coloured) {
                want = PLAIN[b.index % PLAIN.length];
            } else {
                float at = b.pick / coloured * total;
                int stat = at < e ? 0 : at < e + q ? 1 : 2;
                float strength = stats[stat].now;
                want = RavenDraw.mix(0x2A2230, STAT_COLORS[stat], 0.42F + 0.5F * strength);
                glow = 0.15F + 0.85F * strength;
            }
            b.color = RavenDraw.mix(b.color, RavenDraw.scale(want, b.tone), 0.2F);
            b.glow += (glow - b.glow) * 0.2F;
        }

        if (!ClientConfig.RAVEN_SHUFFLE.get())
            return;

        // In plain sight: it is the best thing they do. Never while the eye is out or someone looks into the hall between them.
        if (near && eye.now <= 0 && part.now <= 0 && !moving() && --nextShuffle <= 0) {
            arrange(true);
            nextShuffle = 25 + mood.shuffle / 2 + random.nextInt(mood.shuffle);
            sound(SoundEvents.BOOK_PAGE_TURN, 0.35F, 0.7F + random.nextFloat() * 0.4F);
        }
    }

    // ---- the whole shelf ----

    /** The mixed colour of the three sliders. */
    int blend() {
        float e = stats[0].now, q = stats[1].now, a = stats[2].now, t = e + q + a;
        if (t < 0.02F)
            return 0x8A7FB0;

        float r = 0, g = 0, b = 0;
        for (int i = 0; i < 3; i++) {
            float w = stats[i].now * stats[i].now / (e * e + q * q + a * a);
            r += (STAT_COLORS[i] >> 16 & 255) * w;
            g += (STAT_COLORS[i] >> 8 & 255) * w;
            b += (STAT_COLORS[i] & 255) * w;
        }
        // Mixing pulls towards grey: take most of the grey out and push the strongest channel back up. All three alike make gold.
        float grey = 0.6F * Math.min(r, Math.min(g, b));
        r -= grey;
        g -= grey;
        b -= grey;
        float up = 240F / Math.max(1F, Math.max(r, Math.max(g, b)));
        float alike = Math.min(e, Math.min(q, a)) / Math.max(e, Math.max(q, a));
        return RavenDraw.mix(Mth.clamp((int) (r * up), 0, 255) << 16 | Mth.clamp((int) (g * up), 0, 255) << 8 | Mth.clamp((int) (b * up), 0, 255), 0xFFB23E, alike * alike * 0.9F);
    }

    void tick() {
        var mc = Minecraft.getInstance();
        var level = shelf.getLevel();
        if (level == null || mc.player == null)
            return;

        age++;
        var camera = mc.gameRenderer.getMainCamera();
        viewer = camera.getPosition();
        var centre = pos.getCenter();
        double distance = viewer.distanceTo(centre);
        near = distance < ClientConfig.RAVEN_DISTANCE.get();
        life.step(near ? 1 : 0, 0.08F);
        mood = devMood != null ? devMood : ClientConfig.RAVEN_MOODS.get() ? RavenMood.today(level, pos) : RavenMood.CALM;
        var settings = shelf.settings().capped();

        if (near && age % 4 == 0) {
            var hit = level.clip(new ClipContext(viewer, centre, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player));
            occluded = hit.getType() == HitResult.Type.BLOCK && !hit.getBlockPos().equals(pos);
        }
        var look = new Vec3(camera.getLookVector());
        double angle = Math.toDegrees(Math.acos(Mth.clamp(look.dot(centre.subtract(viewer).normalize()), -1, 1)));
        watched = devWatched != null ? devWatched : angle < 62 && !occluded;
        boolean aimed = devAimed != null ? devAimed : near && !occluded
                && (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos) || angle < 7 && distance < 9);

        if (age % 20 == 1)
            reader = findReader();

        // They stir when you turn to them, if they have rested a while.
        if (aimed && !wasAimed && nextShuffle > 12)
            nextShuffle = Math.min(nextShuffle, 12);
        wasAimed = aimed;
        tickBooks(settings);
        tickEye();
        tickTitle(aimed);
        lean.toward(aimed ? 1 : 0, 0.15F);
        boolean peek = aimed && distance < 3.6 && !eyeOpen && ClientConfig.RAVEN_ENDLESS.get();
        part.step(peek ? 1 : 0, peek ? 0.035F : 0.07F);

        orbit.step(near && ClientConfig.RAVEN_ORBIT.get() ? 1 : 0, 0.018F);
        orbitPhase.old = orbitPhase.now;
        orbitPhase.now += 0.026F * mood.orbit * (1 + stats[1].now * 0.7F);

        var busy = ClientConfig.RAVEN_FAMILIAR.get() ? shelf.busy() : null;
        if (busy != null) {
            if (familiar.now <= 0)
                sound(SoundEvents.PARROT_FLY, 0.8F, 0.7F);
            familiarAt = busy;
        }
        familiar.step(near && busy != null ? 1 : 0, 0.021F);

        if (shelf.awakenings != seenAwakenings) {
            seenAwakenings = shelf.awakenings;
            if (near)
                burst(shelf.awakenPower);
        }
        // Drawn while the pages fly, there for a while, then it fades.
        boolean lit = near && age - burstAt < 340 && ClientConfig.RAVEN_AWAKENING.get();
        awake.step(lit ? 1 : 0, lit ? 0.012F : 0.02F);
    }

    /** An enchantment has just been finished beside this shelf. */
    private void burst(float power) {
        if (!ClientConfig.RAVEN_AWAKENING.get())
            return;

        burstAt = age;
        burstPower = power;
        sound(SoundEvents.ILLUSIONER_PREPARE_MIRROR, 0.4F + 0.6F * power, 0.6F);
        sound(SoundEvents.ENCHANTMENT_TABLE_USE, 1.0F, 0.6F);
    }

    private void tickEye() {
        eyeClock++;
        int cycle = mood.open + mood.shut;
        boolean open = near && watched && ClientConfig.RAVEN_EYE.get() && viewer.distanceTo(pos.getCenter()) < 11 && eyeClock % cycle < mood.open;
        if (devEye != null)
            open = devEye && ClientConfig.RAVEN_EYE.get();
        // It waits until no book is in its way.
        open &= eyeOpen || !moving();
        eyeOpen = open;
        eye.step(open ? 1 : 0, open ? 0.055F : 0.075F);

        if (age >= blinkAt + blinkLength) {
            // Now and then two in a row, as birds do.
            blinkAt = age + (random.nextInt(5) == 0 ? 3 : mood.blink / 2 + random.nextInt(mood.blink));
            blinkLength = mood == RavenMood.SLEEPY ? 16 : 5;
        }
        float blink = 1;
        if (age >= blinkAt)
            blink = Math.abs((age - blinkAt) / (float) blinkLength * 2 - 1);
        float drowse = mood == RavenMood.SLEEPY ? 0.75F + 0.25F * Mth.sin(age * 0.06F) : 1F;
        lids.toward(eye.now > 0.55F ? mood.lids * blink * drowse : 0, 0.55F);

        var v = toLocal(viewer);
        double dz = Math.max(0.35, -v.z);
        float tx = (float) Mth.clamp((v.x - 0.5) / dz * 0.62, -1, 1), ty = (float) Mth.clamp((v.y - 0.5) / dz * 0.7, -1, 1);
        if (age >= dartAt) {
            dartAt = age + (mood == RavenMood.RESTLESS ? 5 + random.nextInt(9) : 25 + random.nextInt(50));
            dartX = (random.nextFloat() * 2 - 1) * mood.dart;
            dartY = (random.nextFloat() * 2 - 1) * mood.dart * 0.7F;
        }
        // Mischief looks away just while you look straight at it.
        if (mood == RavenMood.MISCHIEVOUS && lean.now > 0.6F && age % 120 < 70)
            tx = tx > 0 ? -0.8F : 0.8F;
        if (mood == RavenMood.PROUD)
            ty -= 0.18F;
        gazeX.toward(Mth.clamp(tx + dartX, -1, 1), mood.follow);
        gazeY.toward(Mth.clamp(ty + dartY, -1, 1), mood.follow);
        pupil.toward(mood == RavenMood.CURIOUS ? 0.75F : mood == RavenMood.RESTLESS ? 0.12F + 0.25F * random.nextFloat() : mood == RavenMood.SLEEPY ? 0.5F : 0.28F, 0.12F);
    }

    static int nextTitle(int last) {
        if (UNSEEN.isEmpty()) {
            for (int i = 0; i < TITLES; i++)
                if (i != last)
                    UNSEEN.add(i);
            Collections.shuffle(UNSEEN);
        }
        return UNSEEN.remove(UNSEEN.size() - 1);
    }

    private void tickTitle(boolean aimed) {
        boolean show = aimed && ClientConfig.RAVEN_TITLES.get();
        if (show && title.now <= 0.02F) {
            titleIndex = nextTitle(titleIndex);
            titleAge = 0;
        }
        titleAge++;
        title.step(show ? 1 : 0, show ? 0.14F : 0.06F);
    }

    @Nullable
    private BlockPos findReader() {
        BlockPos best = null;
        for (var p : BlockPos.betweenClosed(pos.offset(-2, -1, -2), pos.offset(2, 2, 2)))
            if (RavenShelf.isReader(shelf.getLevel().getBlockState(p)) && (best == null || p.distSqr(pos) < best.distSqr(pos)))
                best = p.immutable();
        return best;
    }

    private void sound(SoundEvent event, float volume, float pitch) {
        if (ClientConfig.RAVEN_SOUNDS.get() && shelf.getLevel() != null)
            shelf.getLevel().playLocalSound(pos, event, SoundSource.BLOCKS, volume, pitch, false);
    }
}
