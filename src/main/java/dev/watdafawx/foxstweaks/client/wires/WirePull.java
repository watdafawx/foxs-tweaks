package dev.watdafawx.foxstweaks.client.wires;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.WireWheel;
import dev.watdafawx.foxstweaks.wires.node.WireNodePlacement;
import dev.watdafawx.foxstweaks.wires.node.WireToolItem;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The right button with the Wire Tool in hand, from the press until it is let go. The game repeats a held button and tells nobody when it
 * is let go, so all of it is watched here, every frame. On the same block it was a click, which then goes out as the game's own; on
 * another one it was a pull.
 */
final class WirePull {
    /** A hand shakes: that short and that little (in degrees) is a click, even when it ends on the next block. */
    private static final int SHORT = 150;
    private static final double STILL = 4;
    /** Between two looks along the way of the crosshair, in degrees. A block at arm's length is wider than that by far. */
    private static final double STEP = 1.5;
    private static final int MOST_STEPS = 120;

    private static @Nullable WirePull now;

    private final InteractionHand hand;
    private final long since = Util.getMillis();
    /** Null for the air. */
    private final @Nullable BlockHitResult start;
    private final @Nullable Block sort;
    private final @Nullable WireWheel.Target.Link line;
    /** The blocks it starts from, the first one included, with the side that was seen. */
    private final Map<BlockPos, Direction> marks = new LinkedHashMap<>();
    private @Nullable BlockHitResult over;
    private Vec3 eye;
    private float yaw, pitch;
    private double turned;
    private boolean flipped;
    private @Nullable Kind kind;

    private WirePull(Minecraft mc, InteractionHand hand) {
        this.hand = hand;
        start = WireHandClient.aimed();
        over = start;
        line = start != null && mc.player.isShiftKeyDown() ? null : WireLines.aimed();
        sort = start == null ? null : mc.level.getBlockState(start.getBlockPos()).getBlock();
        eye = mc.player.getEyePosition();
        yaw = mc.player.getYRot();
        pitch = mc.player.getXRot();

        if (start != null)
            marks.put(start.getBlockPos().immutable(), start.getDirection());
    }

    static void press(InteractionHand hand) {
        now = new WirePull(Minecraft.getInstance(), hand);
    }

    static void cancel() {
        now = null;
    }

    /** The button is down, also while it may still become a click. */
    static boolean holding() {
        return now != null;
    }

    /** The one going on, once it has left the first block. */
    static @Nullable WirePull going() {
        return now != null && now.start != null && now.counts(now.start.getBlockPos()) && !now.click() ? now : null;
    }

    static void turnRound() {
        if (now != null)
            now.flipped ^= true;
    }

    static @Nullable Kind kind() {
        return now == null ? null : now.kind;
    }

    static void kind(@Nullable Kind value) {
        if (now != null)
            now.kind = value;
    }

    /** Every frame, after the mouse has turned the player. */
    static void frame(float partial) {
        var mc = Minecraft.getInstance();

        if (now == null)
            return;

        if (mc.player == null || mc.level == null || mc.screen != null || !mc.player.isAlive() || !(mc.player.getItemInHand(now.hand).getItem() instanceof WireToolItem)) {
            now = null;
            return;
        }

        now.follow(mc, partial);

        if (mc.options.keyUse.isDown())
            return;

        var done = now;
        now = null;
        done.letGo(mc);
    }

    /** Looks along the whole way since the last frame: a fast turn covers several blocks in one. */
    private void follow(Minecraft mc, float partial) {
        var player = mc.player;
        var toEye = player.getEyePosition(partial);
        var toYaw = player.getViewYRot(partial);
        var toPitch = player.getViewXRot(partial);
        double yaws = Mth.wrapDegrees(toYaw - yaw), pitches = toPitch - pitch;
        var way = Math.hypot(yaws, pitches);
        var steps = Mth.clamp(Mth.ceil(way / STEP), 1, MOST_STEPS);
        turned += way;

        for (var i = 1; i <= steps; i++) {
            var t = i / (double) steps;
            var from = eye.lerp(toEye, t);
            var look = Vec3.directionFromRotation((float) (pitch + pitches * t), (float) (yaw + yaws * t));
            var hit = mc.level.clip(new ClipContext(from, from.add(look.scale(player.blockInteractionRange())), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
            over = hit.getType() == HitResult.Type.BLOCK ? hit : null;

            // The same sort joins by being looked at. With Shift everything does, and what comes last is still the other end.
            if (over != null && start != null && marks.size() < WireWheel.MOST && counts(over.getBlockPos())
                    && (mc.level.getBlockState(over.getBlockPos()).is(sort) || mc.options.keyShift.isDown()))
                marks.putIfAbsent(over.getBlockPos().immutable(), over.getDirection());
        }

        eye = toEye;
        yaw = toYaw;
        pitch = toPitch;
    }

    /** Whether it can be an end. The rest is floor, unless the player insists on powering just that block. */
    private boolean counts(BlockPos pos) {
        var mc = Minecraft.getInstance();
        return WireLines.boxAt(pos) != null || WireNodePlacement.suits(mc.level, pos) || kind == Kind.REDSTONE && mc.options.keyShift.isDown() && !mc.level.isEmptyBlock(pos);
    }

    private boolean click() {
        if (Util.getMillis() - since < SHORT && turned < STILL)
            return true;

        return start == null || over == null ? start == over : start.getBlockPos().equals(over.getBlockPos()) && marks.size() < 2;
    }

    private void letGo(Minecraft mc) {
        if (click()) {
            if (line != null)
                PacketDistributor.sendToServer(new WireWheel.Act(line, WireWheel.Action.OPEN, ""));
            else if (start != null)
                mc.gameMode.useItemOn(mc.player, hand, start);
            else
                mc.gameMode.useItem(mc.player, hand);

            return;
        }

        var to = target();

        if (to == null || !counts(start.getBlockPos()) || from().isEmpty())
            return;

        PacketDistributor.sendToServer(new WireWheel.Pull(from(), new WireWheel.Spot(to.getBlockPos(), to.getDirection()), flipped, Optional.ofNullable(kind)));
        mc.player.swing(hand);
    }

    // ---- what the lines and the text show

    /** The block it would end on if the button were let go now, or null. */
    @Nullable BlockHitResult target() {
        return start != null && over != null && counts(over.getBlockPos()) ? over : null;
    }

    List<WireWheel.Spot> from() {
        return marks.entrySet().stream().filter(e -> over == null || !e.getKey().equals(over.getBlockPos())).map(e -> new WireWheel.Spot(e.getKey(), e.getValue())).toList();
    }

    boolean flipped() {
        return flipped;
    }

    @Nullable Kind carries() {
        return kind;
    }

    /** Where the loose end is. */
    Vec3 tip() {
        var player = Minecraft.getInstance().player;
        return over != null ? over.getLocation() : eye.add(Vec3.directionFromRotation(pitch, yaw).scale(player.blockInteractionRange() * 0.8));
    }
}
