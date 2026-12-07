package dev.watdafawx.foxstweaks.client.compat;

import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.client.HologramRenderer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Client-side frustum and conservative backface culling for Functional Storage drawer displays.
 *
 * <p>Sodium's {@code SodiumWorldRenderer#renderBlockEntities} iterates block entities per visible 16x16x16
 * chunk section without NeoForge's per-block-entity frustum check ({@code ClientHooks#isBlockEntityRendererVisible}),
 * so drawers behind the camera in the player's own or a grazing section still run full item/upgrade rendering.
 * Drawers whose single display face points away from the active camera also draw behind their own block.
 *
 * <p>Zero Functional Storage compile dependency: facing properties and fallback getter are resolved once
 * reflectively. Everything fails open (returns {@code false}) on missing/unknown state, non-world renders
 * (GUI/Ponder/contraptions/holograms), or Iris' shadow pass.
 */
public final class DrawerDisplayCulling {
    /** Padding around the 1x1x1 drawer cube to cover front-face item/upgrade protrusion (-0.03125 + thin 3D items). */
    static final double FRUSTUM_PAD = 0.125;

    /**
     * Conservative margin behind the block's center plane (0.625 blocks behind the front face plane).
     * Camera must be strictly past this plane along {@code -facing} before backface culling skips the display,
     * keeping grazing angles and thick 3D drawer items visible while culling back-to-back walls and drawers
     * behind walls/floors/ceilings.
     */
    static final double BACKFACE_CENTER_MARGIN = 0.125;

    private static boolean facingResolved;
    @Nullable
    private static DirectionProperty customFacingProp;
    @Nullable
    private static DirectionProperty horizontalFacingProp;
    @Nullable
    private static Class<?> controllableTileClass;
    @Nullable
    private static MethodHandle getFacingHandle;

    /** Dev-check counters (zero cost when {@code devCounting} is false). */
    public static volatile boolean devCounting;
    public static int devRendered;
    public static int devSkippedFrustum;
    public static int devSkippedBackface;

    public static void devResetCounters() {
        devRendered = 0;
        devSkippedFrustum = 0;
        devSkippedBackface = 0;
    }

    @Nullable
    public static Direction devFacingOf(BlockEntity tile) {
        return facingOf(tile);
    }

    private DrawerDisplayCulling() {
    }

    /** Returns true when this drawer's front display is safely outside the active camera view or facing away. */
    public static boolean shouldSkip(@Nullable BlockEntity tile) {
        if (tile == null || !Config.enabled(Config.DRAWER_DISPLAY_CULLING)) {
            if (devCounting)
                devRendered++;
            return false;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || tile.getLevel() != mc.level)
            return false;
        if (HologramRenderer.isRenderingBlockEntity() || IrisShadowPass.active())
            return false;

        BlockPos pos = tile.getBlockPos();
        LevelRenderer levelRenderer = mc.levelRenderer;
        Frustum frustum = levelRenderer != null ? levelRenderer.getFrustum() : null;
        if (frustum != null && !frustum.isVisible(frustumBox(pos))) {
            if (devCounting)
                devSkippedFrustum++;
            return true;
        }

        Camera camera = mc.gameRenderer != null ? mc.gameRenderer.getMainCamera() : null;
        if (camera == null) {
            if (devCounting)
                devRendered++;
            return false;
        }

        Direction facing = facingOf(tile);
        if (facing == null) {
            if (devCounting)
                devRendered++;
            return false;
        }

        Vec3 camPos = camera.getPosition();
        if (isFacingAway(pos, facing, camPos.x, camPos.y, camPos.z)) {
            if (devCounting)
                devSkippedBackface++;
            return true;
        }
        if (devCounting)
            devRendered++;
        return false;
    }

    /** Padded world-space AABB for frustum testing a 1x1x1 drawer and its front display. */
    public static AABB frustumBox(BlockPos pos) {
        return new AABB(
                pos.getX() - FRUSTUM_PAD,
                pos.getY() - FRUSTUM_PAD,
                pos.getZ() - FRUSTUM_PAD,
                pos.getX() + 1.0 + FRUSTUM_PAD,
                pos.getY() + 1.0 + FRUSTUM_PAD,
                pos.getZ() + 1.0 + FRUSTUM_PAD
        );
    }

    /**
     * Conservative backface test against the active camera position.
     *
     * <p>True only when the camera lies at least {@link #BACKFACE_CENTER_MARGIN} behind the block's center plane
     * (i.e. {@code 0.5 + BACKFACE_CENTER_MARGIN} blocks behind the display face plane) along {@code -facing}.
     * Works for all 6 directions (horizontal + custom UP/DOWN facings) and any camera position (1st/3rd person,
     * Freecam, camera mods).
     */
    public static boolean isFacingAway(BlockPos pos, Direction facing, double camX, double camY, double camZ) {
        double dx = camX - (pos.getX() + 0.5);
        double dy = camY - (pos.getY() + 0.5);
        double dz = camZ - (pos.getZ() + 0.5);
        double dot = dx * facing.getStepX() + dy * facing.getStepY() + dz * facing.getStepZ();
        return dot < -BACKFACE_CENTER_MARGIN;
    }

    /**
     * Resolves the drawer's outward display normal without a compile dependency on Functional Storage.
     * Matches {@code ControllableDrawerTile#getFacingDirection()} priority while reading the cached
     * {@link BlockState} on the block entity instead of re-querying {@code Level#getBlockState}.
     * Returns {@code null} (fail open) if the facing cannot be determined safely.
     */
    @Nullable
    static Direction facingOf(BlockEntity tile) {
        if (!facingResolved)
            resolveFacingAccessors();

        BlockState state = tile.getBlockState();
        if (state != null) {
            if (customFacingProp != null && state.hasProperty(customFacingProp))
                return state.getValue(customFacingProp);
            if (horizontalFacingProp != null && state.hasProperty(horizontalFacingProp))
                return state.getValue(horizontalFacingProp);
        }

        if (getFacingHandle != null && controllableTileClass != null && controllableTileClass.isInstance(tile)) {
            try {
                return (Direction) getFacingHandle.invoke(tile);
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    private static void resolveFacingAccessors() {
        facingResolved = true;
        try {
            Class<?> drawerCls = Class.forName("com.buuz135.functionalstorage.block.Drawer");
            if (drawerCls.getField("FACING_HORIZONTAL_CUSTOM").get(null) instanceof DirectionProperty prop)
                customFacingProp = prop;
        } catch (Throwable ignored) {
        }
        try {
            Class<?> rotCls = Class.forName("com.hrznstudio.titanium.block.RotatableBlock");
            if (rotCls.getField("FACING_HORIZONTAL").get(null) instanceof DirectionProperty prop)
                horizontalFacingProp = prop;
        } catch (Throwable ignored) {
        }
        try {
            Class<?> tileCls = Class.forName("com.buuz135.functionalstorage.block.tile.ControllableDrawerTile");
            controllableTileClass = tileCls;
            getFacingHandle = MethodHandles.publicLookup().findVirtual(
                    tileCls, "getFacingDirection", MethodType.methodType(Direction.class));
        } catch (Throwable ignored) {
        }
    }
}
