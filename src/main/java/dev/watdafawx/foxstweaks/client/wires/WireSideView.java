package dev.watdafawx.foxstweaks.client.wires;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import dev.watdafawx.foxstweaks.ClientConfig;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;

/**
 * The block of one end of a wire, turned about in 3D: click a face to take from it or put into it. Indicators lie on the faces themselves.
 * The turning and fading live in {@link Motion}, which the screen keeps, as the widget is made anew with every change of the wire.
 */
public final class WireSideView extends AbstractWidget {
    /** Which way a face is used, as bits: out of the block, into it. */
    public static final int OUT = 1, IN = 2;
    private static final int OUT_COLOR = 0xFF9A3C, IN_COLOR = 0x3CC8FF, BOTH_COLOR = 0xB57BFF;

    /**
     * What is shown: its block and the six around it, the side picked (empty = Auto), which way this wire goes, how the block's wires use
     * each face, which faces another wire like this one has, and whether it is a whole storage network, where faces mean nothing.
     */
    public record End(BlockState state, @Nullable BlockPos pos, Map<Direction, BlockState> around, Optional<Direction> side, boolean out,
            Map<Direction, Integer> flow, Predicate<Direction> taken, @Nullable Direction node, boolean whole) {
    }

    private static int color(int flow) {
        return flow == OUT ? OUT_COLOR : flow == IN ? IN_COLOR : BOTH_COLOR;
    }

    /** What moves. Angles follow their goal, faster the further off they are. */
    public static final class Motion {
        private float yaw = 325, pitch = 28, goalYaw = 325, goalPitch = 28;
        private final Map<Direction, Float> glow = new EnumMap<>(Direction.class);
        private long last, shown = Util.getMillis();
        private @Nullable Direction hover, preview;
        private float size;
        private boolean dragging;
        private float dragged;

        /** Turns so that the face is in view, at an angle that shows two more. */
        void look(@Nullable Direction face) {
            if (face == null)
                return;

            if (face.getAxis().isVertical()) {
                goalPitch = face == Direction.UP ? 55 : -55;
            } else {
                goalPitch = 24;
                goalYaw = face.toYRot() - 30;
            }
        }

        /** Turns to see the block from where that offset from its middle is: what is in front on screen is what is in front of the player. */
        void lookFrom(double x, double z) {
            goalYaw = (float) Math.toDegrees(Math.atan2(-x, z)) - 30;
            goalPitch = 28;
        }

        /** Another block: it grows in again. */
        void appear() {
            shown = Util.getMillis();
            glow.clear();
            hover = preview = null;
        }

        /** A face pointed at elsewhere, by its key below the view. */
        void preview(@Nullable Direction face) {
            if (face != preview)
                look(face);

            preview = face;
        }

        private float step() {
            var now = Util.getMillis();
            var seconds = last == 0 ? 0 : Math.min(0.1f, (now - last) / 1000f);
            last = now;
            var part = 1 - (float) Math.exp(-seconds * 11);
            yaw += Mth.wrapDegrees(goalYaw - yaw) * part;
            pitch += (goalPitch - pitch) * part;
            var goalSize = ClientConfig.WIRES_SIDE_NEIGHBOURS.get() ? AMONG : ALONE;
            size = size == 0 ? goalSize : size + (goalSize - size) * part;
            return seconds;
        }
    }

    /** A face's size on screen: the block alone is shown larger than among its neighbours, which need the room. */
    private static final float ALONE = 45, AMONG = 36;
    private final Supplier<End> end;
    private final Motion motion;
    private final Consumer<Direction> pick;
    private final Matrix4f pose = new Matrix4f();

    WireSideView(int w, int h, Supplier<End> end, Motion motion, Consumer<Direction> pick) {
        super(0, 0, w, h, Component.empty());
        this.end = end;
        this.motion = motion;
        this.pick = pick;
    }

    private Matrix4f pose() {
        var in = Math.min(1, (Util.getMillis() - motion.shown) / 260f);
        var size = motion.size * (1 - 0.35f * (1 - in) * (1 - in));
        return pose.identity().translate(getX() + width / 2f, getY() + height / 2f - 4, 150).scale(size, -size, size)
                .rotate(Axis.XP.rotationDegrees(motion.pitch)).rotate(Axis.YP.rotationDegrees(motion.yaw)).translate(-0.5f, -0.5f, -0.5f);
    }

    /** The four corners of a face on screen, pushed out by so much and pulled in by so much. */
    private static Vector3f[] corners(Matrix4f pose, Direction face, float out, float inset) {
        var n = face.step();
        var u = face.getAxis() == Direction.Axis.X ? new Vector3f(0, 0, 1) : new Vector3f(1, 0, 0);
        var v = new Vector3f(n).cross(u);
        var middle = new Vector3f(0.5f, 0.5f, 0.5f).add(new Vector3f(n).mul(0.5f + out));
        var half = 0.5f - inset;
        var corners = new Vector3f[4];
        var signs = new int[][] { { -1, -1 }, { 1, -1 }, { 1, 1 }, { -1, 1 } };

        for (var i = 0; i < 4; i++)
            corners[i] = pose.transformPosition(new Vector3f(middle).add(new Vector3f(u).mul(signs[i][0] * half)).add(new Vector3f(v).mul(signs[i][1] * half)));

        return corners;
    }

    private static boolean front(Matrix4f pose, Direction face) {
        return pose.transformDirection(face.step()).normalize().z > 0.08f;
    }

    private static boolean inside(Vector3f[] quad, double x, double y) {
        var sign = 0;

        for (var i = 0; i < 4; i++) {
            var a = quad[i];
            var b = quad[(i + 1) % 4];
            var side = (b.x - a.x) * (y - a.y) - (b.y - a.y) * (x - a.x) > 0 ? 1 : -1;

            if (sign != 0 && side != sign)
                return false;

            sign = side;
        }

        return true;
    }

    /** The screen's button for the neighbours lies in the top right corner: the mouse there is its, not ours. */
    private boolean onKey(double x, double y) {
        return x >= getX() + width - 16 && x < getX() + width - 2 && y >= getY() + 2 && y < getY() + 15;
    }

    @Override
    protected boolean clicked(double x, double y) {
        return super.clicked(x, y) && !onKey(x, y);
    }

    public @Nullable Direction faceAt(double x, double y) {
        var pose = pose();

        if (end.get().whole())
            return null;

        for (var face : Direction.values())
            if (front(pose, face) && inside(corners(pose, face, 0, 0), x, y))
                return face;

        return null;
    }

    /** The middle of a face on screen, or null when it is turned away. For the checks. */
    public double @Nullable [] devFace(Direction face) {
        var pose = pose();

        if (!front(pose, face))
            return null;

        var middle = pose.transformPosition(new Vector3f(0.5f, 0.5f, 0.5f).add(face.step().mul(0.5f)));
        return new double[] { middle.x, middle.y };
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        var end = this.end.get();
        var seconds = motion.step();
        var time = (Util.getMillis() % 3_600_000) / 1000f;
        g.enableScissor(getX(), getY(), getX() + width, getY() + height);
        space(g, time);
        g.flush();
        motion.hover = isHovered && !motion.dragging && !onKey(mouseX, mouseY) ? faceAt(mouseX, mouseY) : null;
        var pose = pose();
        floor(g, end, pose);
        renderBlock(g, end.state(), end.pos(), pose);

        if (ClientConfig.WIRES_SIDE_NEIGHBOURS.get())
            renderAround(g, end, pose);

        for (var face : Direction.values()) {
            var lit = face == motion.hover || face == motion.preview ? 1f : 0f;
            var glow = Mth.approach(motion.glow.getOrDefault(face, 0f), lit, seconds * 7);
            motion.glow.put(face, glow);

            if (end.whole() || !front(pose, face))
                continue;

            var picked = end.side().filter(face::equals).isPresent();
            var flow = end.flow().getOrDefault(face, 0);

            // All of it stands still: corner ticks in the colour of the face's use, white brackets round the one picked.
            if (picked) {
                fill(g, corners(pose, face, 0.005f, 0.02f), argb(0.22f, color(flow)));
                ticks(g, pose, face, 0.012f, 0.05f, 0.25f, argb(1, color(flow)));
                ticks(g, pose, face, 0.016f, -0.03f, 0.26f, 0xF5F4F7FF);
            } else if (flow != 0) {
                fill(g, corners(pose, face, 0.005f, 0.02f), argb(0.08f, color(flow)));
                ticks(g, pose, face, 0.012f, 0.03f, 0.24f, argb(0.9f, color(flow)));
            } else if (end.side().isEmpty()) {
                // Auto: any of them.
                ticks(g, pose, face, 0.008f, 0.08f, 0.18f, argb(0.45f, color(end.out() ? OUT : IN)));
            }

            if (end.taken().test(face)) {
                var quad = corners(pose, face, 0.01f, 0.16f);
                line(g, quad[0], quad[2], 2, 0xE0E0573A);
                line(g, quad[1], quad[3], 2, 0xE0E0573A);
            }

            if (glow > 0) {
                fill(g, corners(pose, face, 0.009f, 0), argb(0.18f * glow, 0xFFFFFF));
                ticks(g, pose, face, 0.018f, 0.03f, 0.24f, argb(glow, 0xFFFFFF));
            }
        }

        for (var face : Direction.values()) {
            var flow = end.flow().getOrDefault(face, 0);

            if (flow != 0 && !end.whole())
                chevrons(g, pose, face, flow, end.side().filter(face::equals).isPresent() ? 0.98f : 0.76f, time);
        }

        labels(g, end, pose);
        legend(g);
        g.flush();
        g.disableScissor();
        // Sunk into the panel: shadow from above, light on the lower edge.
        g.fill(getX() - 1, getY() - 1, getX() + width + 1, getY(), 0xC0000000);
        g.fill(getX() - 1, getY(), getX(), getY() + height, 0xC0000000);
        g.fill(getX() + width, getY(), getX() + width + 1, getY() + height + 1, 0x50FFFFFF);
        g.fill(getX() - 1, getY() + height, getX() + width, getY() + height + 1, 0x50FFFFFF);
    }

    /** A night sky that turns with the block, so turning it feels like going round it. */
    private void space(GuiGraphics g, float time) {
        g.fillGradient(getX(), getY(), getX() + width, getY() + height, 0xFF05060F, 0xFF171233);

        for (var i = 0; i < 90; i++) {
            var seed = Mth.murmurHash3Mixer(i * 7919 + 17);
            var depth = 1 + (seed >>> 28 & 3);
            var x = Math.floorMod((seed & 0x3FF) - Math.round(motion.yaw * depth * 0.45f), width);
            var y = Math.floorMod((seed >>> 10 & 0x3FF) + Math.round(motion.pitch * depth * 0.45f), height);
            var twinkle = 0.5f + 0.5f * Mth.sin(time * (0.8f + (seed >>> 20 & 7) * 0.25f) + i);
            var size = depth == 4 ? 2 : 1;
            var tint = i % 11 == 0 ? 0xFFD9A8 : i % 7 == 0 ? 0xA8C8FF : 0xFFFFFF;
            g.fill(getX() + x, getY() + y, getX() + x + size, getY() + y + size, argb((0.18f + 0.17f * depth) * (0.45f + 0.55f * twinkle), tint));
        }
    }

    private static void renderBlock(GuiGraphics g, BlockState state, @Nullable BlockPos pos, Matrix4f pose) {
        var mc = Minecraft.getInstance();

        if (state.getRenderShape() == RenderShape.INVISIBLE) {
            var item = state.getBlock().asItem().getDefaultInstance();
            var middle = pose.transformPosition(new Vector3f(0.5f, 0.5f, 0.5f));
            g.pose().pushPose();
            g.pose().translate(middle.x, middle.y, 0);
            g.pose().scale(2, 2, 1);
            g.renderItem(item, -8, -8);
            g.pose().popPose();
            return;
        }

        g.pose().pushPose();
        g.pose().mulPose(pose);
        Lighting.setupFor3DItems();
        mc.getBlockRenderer().renderSingleBlock(state, g.pose(), g.bufferSource(), LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, data(pos), null);
        g.flush();
        g.pose().popPose();
    }

    private static ModelData data(@Nullable BlockPos pos) {
        var level = Minecraft.getInstance().level;
        var entity = level == null || pos == null ? null : level.getBlockEntity(pos);
        return entity == null ? ModelData.EMPTY : entity.getModelData();
    }

    /** The neighbours, faint, and fainter the more they are in front of the block in the middle. */
    private static void renderAround(GuiGraphics g, End end, Matrix4f pose) {
        for (var face : Direction.values()) {
            var state = end.around().get(face);

            if (state == null || state.isAir() || state.getRenderShape() == RenderShape.INVISIBLE)
                continue;

            var towards = pose.transformDirection(face.step()).normalize().z;
            var alpha = Mth.clampedLerp(0.6f, 0.22f, (towards + 0.2f) / 0.9f);
            g.pose().pushPose();
            g.pose().mulPose(pose);
            g.pose().translate(face.getStepX(), face.getStepY(), face.getStepZ());
            Lighting.setupFor3DItems();
            Minecraft.getInstance().getBlockRenderer().renderSingleBlock(state, g.pose(), faint(g.bufferSource(), alpha), LightTexture.FULL_BRIGHT,
                    OverlayTexture.NO_OVERLAY, data(end.pos() == null ? null : end.pos().relative(face)), null);
            g.flush();
            g.pose().popPose();
        }
    }

    /** The same buffers, see-through: the solid block sheets have no alpha, so their faces go to the one that has. */
    private static MultiBufferSource faint(MultiBufferSource to, float alpha) {
        return type -> {
            var target = type == Sheets.solidBlockSheet() || type == Sheets.cutoutBlockSheet() ? Sheets.translucentCullBlockSheet()
                    : type == Sheets.chestSheet() ? RenderType.entityTranslucentCull(Sheets.CHEST_SHEET) : type;
            return new Faint(to.getBuffer(target), alpha);
        };
    }

    private record Faint(VertexConsumer to, float alpha) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            to.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            to.setColor(r, g, b, Math.round(a * alpha));
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            to.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            to.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            to.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            to.setNormal(x, y, z);
            return this;
        }
    }

    /** The block's own front, for those that have one. */
    private static @Nullable Direction facing(BlockState state) {
        return state.hasProperty(BlockStateProperties.HORIZONTAL_FACING) ? state.getValue(BlockStateProperties.HORIZONTAL_FACING)
                : state.hasProperty(BlockStateProperties.FACING) ? state.getValue(BlockStateProperties.FACING) : null;
    }

    /** From the middle of the block to the player, null when it is not loaded here. */
    static @Nullable Vec3 toPlayer(@Nullable BlockPos pos) {
        var player = Minecraft.getInstance().player;
        return pos == null || player == null ? null : player.getEyePosition().subtract(Vec3.atCenterOf(pos));
    }

    private static @Nullable Direction playerSide(@Nullable BlockPos pos) {
        var to = toPlayer(pos);
        return to == null ? null : Direction.getNearest(to.x, 0, to.z);
    }

    /** A tile under a block that has nothing below, so that up and down stay plain. */
    private static void floor(GuiGraphics g, End end, Matrix4f pose) {
        var below = end.around().get(Direction.DOWN);

        if (below == null || below.isAir()) {
            var tile = new Vector3f[] { at(pose, -0.12f, -0.03f, -0.12f), at(pose, 1.12f, -0.03f, -0.12f), at(pose, 1.12f, -0.03f, 1.12f), at(pose, -0.12f, -0.03f, 1.12f) };
            flat(g, tile, 0x30A8B8FF);

            for (var i = 0; i < 4; i++)
                segment(g, tile[i], tile[(i + 1) % 4], 1, 0x90A8B8FF);
        }
    }

    private static Vector3f at(Matrix4f pose, float x, float y, float z) {
        return pose.transformPosition(new Vector3f(x, y, z));
    }

    /**
     * What each face in view is, written on it: its direction, and whether it is the block's front or back.
     * The text lies in the face's plane and turns with it.
     */
    private static void labels(GuiGraphics g, End end, Matrix4f pose) {
        var front = facing(end.state());

        for (var face : Direction.values()) {
            var alpha = Mth.clamp((pose.transformDirection(face.step()).normalize().z - 0.12f) * 4, 0, 1);

            if (alpha < 0.1f)
                continue;

            List<Component> lines = new ArrayList<>();
            List<Integer> colors = new ArrayList<>();
            lines.add(WireLook.text("side." + WireLook.lower(face)));
            colors.add(0xF4F7FF);

            if (front != null && face.getAxis() == front.getAxis()) {
                lines.add(WireLook.text(face == front ? "side.front" : "side.back"));
                colors.add(face == front ? 0xFFE27A : 0xB4BCD8);
            }

            write(g, pose, face, lines, colors, alpha);
        }
    }

    private static void write(GuiGraphics g, Matrix4f pose, Direction face, List<Component> lines, List<Integer> colors, float alpha) {
        var n = face.step();
        var down = new Vector3f(0, -1, 0);

        // Top and bottom read from whichever of the four sides is lowest on screen.
        if (face.getAxis().isVertical()) {
            var lowest = -Float.MAX_VALUE;

            for (var side : Direction.Plane.HORIZONTAL) {
                var y = pose.transformDirection(side.step()).y;

                if (y > lowest) {
                    lowest = y;
                    down = side.step();
                }
            }
        }

        var right = new Vector3f(n).cross(down);
        var middle = new Vector3f(0.5f, 0.5f, 0.5f).add(new Vector3f(n).mul(0.51f));
        var scale = 0.023f;
        var plane = new Matrix4f().set(right.x * scale, right.y * scale, right.z * scale, 0, down.x * scale, down.y * scale, down.z * scale, 0,
                n.x * scale, n.y * scale, n.z * scale, 0, middle.x, middle.y, middle.z, 1);
        var font = Minecraft.getInstance().font;
        g.pose().pushPose();
        // Above the tints laid on the faces.
        g.pose().translate(0, 0, 140);
        g.pose().mulPose(pose);
        g.pose().mulPose(plane);

        for (var i = 0; i < lines.size(); i++) {
            var width = font.width(lines.get(i));
            var y = i * 10 - lines.size() * 5;
            g.fill(-width / 2 - 2, y, -width / 2 + width + 2, y + 10, argb(0.85f * alpha, 0x101114));
            g.pose().pushPose();
            g.pose().translate(0, 0, 0.5f);
            g.drawString(font, lines.get(i), -width / 2, y + 1, argb(alpha, colors.get(i)), false);
            g.pose().popPose();
        }

        g.pose().popPose();
    }

    /** The face pointed at, else the one picked, in words: its name, whether it is the block's front and whether the player sees it. */
    Component caption() {
        var end = this.end.get();
        var face = motion.hover != null ? motion.hover : motion.preview != null ? motion.preview : end.side().orElse(null);

        if (end.whole())
            return WireLook.text("side.whole.note");

        if (face == null)
            return WireLook.text("side.any");

        var text = WireLook.text("side." + WireLook.lower(face));

        if (face == facing(end.state()))
            text.append(" \u00b7 ").append(WireLook.text("side.front"));
        else if (facing(end.state()) != null && face == facing(end.state()).getOpposite())
            text.append(" \u00b7 ").append(WireLook.text("side.back"));

        if (face == playerSide(end.pos()))
            text.append(" \u00b7 ").append(WireLook.text("side.facing_you"));

        return text;
    }

    private void legend(GuiGraphics g) {
        var font = Minecraft.getInstance().font;
        String[] keys = { "flow.in", "flow.out", "flow.both" };
        int[] colors = { IN_COLOR, OUT_COLOR, BOTH_COLOR };
        var x = getX() + 4;
        g.pose().pushPose();
        g.pose().translate(0, 0, 270);

        for (var i = 0; i < keys.length; i++) {
            var name = WireLook.text(keys[i]).getString();
            g.fill(x, getY() + height - 9, x + 5, getY() + height - 4, argb(1, colors[i]));
            g.drawString(font, name, x + 8, getY() + height - 10, 0xFFC9D2F0, false);
            x += font.width(name) + 16;
        }

        g.pose().popPose();
    }

    /** An L in each corner of a face. */
    private static void ticks(GuiGraphics g, Matrix4f pose, Direction face, float out, float inset, float arm, int color) {
        var quad = corners(pose, face, out, inset);

        for (var i = 0; i < 4; i++)
            for (var next : new int[] { 1, 3 }) {
                var to = new Vector3f(quad[(i + next) % 4]).sub(quad[i]).mul(arm).add(quad[i]);
                line(g, quad[i], to, 1.2f, color);
            }
    }

    /** Chevrons gliding slowly along the face's way out: away for what is taken, back for what is put in. Both ways run side by side. */
    private static void chevrons(GuiGraphics g, Matrix4f pose, Direction side, int flow, float strength, float time) {
        var from = pose.transformPosition(new Vector3f(0.5f, 0.5f, 0.5f).add(side.step().mul(0.56f)));
        var to = pose.transformPosition(new Vector3f(0.5f, 0.5f, 0.5f).add(side.step().mul(1.24f)));
        float dx = to.x - from.x, dy = to.y - from.y, length = Mth.sqrt(dx * dx + dy * dy);

        // It looks straight at us, or away: the ticks' colour says it alone.
        if (length < 8 || !front(pose, side) && to.z < from.z - 30)
            return;

        float ux = dx / length, uy = dy / length;

        for (var way : new int[] { OUT, IN }) {
            if ((flow & way) == 0)
                continue;

            var lane = flow == (OUT | IN) ? way == OUT ? 4.2f : -4.2f : 0;
            var sign = way == OUT ? 1 : -1;

            for (var i = 0; i < 2; i++) {
                var phase = (time * 0.4f + i * 0.5f + (way == IN ? 0.25f : 0)) % 1;
                var along = way == OUT ? phase : 1 - phase;
                var alpha = strength * Math.min(1, Mth.sin(phase * Mth.PI) * 1.45f);
                float x = from.x + dx * along - uy * lane, y = from.y + dy * along + ux * lane;
                chevron(g, x, y + 1, ux * sign, uy * sign, argb(alpha * 0.75f, 0x0C0E18));
                chevron(g, x, y, ux * sign, uy * sign, argb(alpha, color(way)));
            }
        }
    }

    private static void chevron(GuiGraphics g, float x, float y, float ux, float uy, int color) {
        float size = 3.2f, tipX = x + ux * 1.5f, tipY = y + uy * 1.5f;
        var tip = new Vector3f(tipX, tipY, 250);

        for (var side : new int[] { -1, 1 })
            line(g, new Vector3f(tipX - ux * size - uy * size * side, tipY - uy * size + ux * size * side, 250), tip, 1.1f, color);
    }

    private static int argb(float alpha, int rgb) {
        return Mth.clamp((int) (alpha * 255), 0, 255) << 24 | rgb & 0xFFFFFF;
    }

    private static void line(GuiGraphics g, Vector3f a, Vector3f b, float thick, int color) {
        float dx = b.x - a.x, dy = b.y - a.y, length = Mth.sqrt(dx * dx + dy * dy);

        if (length < 0.01f)
            return;

        float x = -dy / length * thick / 2, y = dx / length * thick / 2;
        fill(g, new Vector3f[] { new Vector3f(a.x + x, a.y + y, a.z + 0.5f), new Vector3f(b.x + x, b.y + y, b.z + 0.5f),
                new Vector3f(b.x - x, b.y - y, b.z + 0.5f), new Vector3f(a.x - x, a.y - y, a.z + 0.5f) }, color);
    }

    /** A line at its own depth: what stands in front covers it. */
    private static void segment(GuiGraphics g, Vector3f a, Vector3f b, float thick, int color) {
        float dx = b.x - a.x, dy = b.y - a.y, length = Mth.sqrt(dx * dx + dy * dy);

        if (length < 0.01f)
            return;

        float x = -dy / length * thick / 2, y = dx / length * thick / 2;
        flat(g, new Vector3f[] { new Vector3f(a.x + x, a.y + y, a.z), new Vector3f(b.x + x, b.y + y, b.z), new Vector3f(b.x - x, b.y - y, b.z),
                new Vector3f(a.x - x, a.y - y, a.z) }, color);
    }

    private static void flat(GuiGraphics g, Vector3f[] quad, int color) {
        var area = 0f;

        for (var i = 0; i < 4; i++)
            area += quad[i].x * quad[(i + 1) % 4].y - quad[(i + 1) % 4].x * quad[i].y;

        var buffer = g.bufferSource().getBuffer(RenderType.gui());
        var last = g.pose().last().pose();

        for (var i = 0; i < 4; i++) {
            var corner = quad[area < 0 ? i : 3 - i];
            buffer.addVertex(last, corner.x, corner.y, corner.z).setColor(color);
        }
    }

    /** Any four corners in order; the gui's quads are only seen when wound one way. */
    private static void fill(GuiGraphics g, Vector3f[] quad, int color) {
        var area = 0f;

        for (var i = 0; i < 4; i++)
            area += quad[i].x * quad[(i + 1) % 4].y - quad[(i + 1) % 4].x * quad[i].y;

        var buffer = g.bufferSource().getBuffer(RenderType.gui());
        var last = g.pose().last().pose();

        for (var i = 0; i < 4; i++) {
            var corner = quad[area < 0 ? i : 3 - i];
            // In front of the block it lies on.
            buffer.addVertex(last, corner.x, corner.y, Math.max(corner.z, 245)).setColor(color);
        }
    }

    @Override
    public void onClick(double x, double y) {
        motion.dragging = true;
        motion.dragged = 0;
    }

    @Override
    protected void onDrag(double x, double y, double dx, double dy) {
        motion.dragged += (float) (Math.abs(dx) + Math.abs(dy));

        if (motion.dragged < 3)
            return;

        motion.yaw = motion.goalYaw = motion.yaw + (float) dx * 1.6f;
        motion.pitch = motion.goalPitch = Mth.clamp(motion.pitch + (float) dy * 1.6f, -80, 80);
    }

    /** A click without a drag picks. */
    @Override
    public void onRelease(double x, double y) {
        if (!motion.dragging)
            return;

        motion.dragging = false;
        var face = motion.dragged < 3 ? faceAt(x, y) : null;

        if (face == null)
            return;

        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.3f));
        pick.accept(face);
    }

    @Override
    public void playDownSound(net.minecraft.client.sounds.SoundManager sounds) {
    }

    /** What the face under the mouse is, for the tooltip. */
    List<Component> tip(double x, double y) {
        var face = motion.dragging || onKey(x, y) ? null : faceAt(x, y);

        if (face == null)
            return List.of();

        var end = this.end.get();
        List<Component> lines = new ArrayList<>();
        lines.add(WireLook.text("side." + WireLook.lower(face)));

        if (end.taken().test(face))
            lines.add(WireLook.text("side.taken"));

        var flow = end.flow().getOrDefault(face, 0);

        if (flow != 0)
            lines.add(WireLook.text("side.flow." + (flow == OUT ? "out" : flow == IN ? "in" : "both")).withColor(color(flow)));

        var next = end.around().get(face);

        if (next != null && !next.isAir())
            lines.add(WireLook.text("side.next", next.getBlock().getName()).withStyle(net.minecraft.ChatFormatting.GRAY));

        if (face == end.node())
            lines.add(WireLook.text("side.node"));

        return lines;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput out) {
    }
}
