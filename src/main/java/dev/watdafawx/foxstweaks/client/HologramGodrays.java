package dev.watdafawx.foxstweaks.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.Tags;
import org.joml.Vector3f;

import java.lang.ref.WeakReference;
import java.util.Arrays;

/** Local light-space depth maps. Camera movement does not invalidate the maps. */
final class HologramGodrays {
    private static final int SIZE = 48;
    private static final MapState[] MAPS = new MapState[4];
    private static DynamicTexture atlas;
    private static WeakReference<ClientLevel> previousLevel = new WeakReference<>(null);

    private record MapState(Vec3 origin, Vec3 axis, Vec3 right, float width, float reach, boolean cone, long tick) {
        boolean matches(MapState next) {
            return origin.distanceToSqr(next.origin) < 0.0025 && axis.distanceToSqr(next.axis) < 0.0001
                    && right.distanceToSqr(next.right) < 0.0001 && width == next.width && reach == next.reach
                    && cone == next.cone;
        }
    }

    static int shadowMap(int slot, Vector3f centre, Vector3f axis, Vector3f right, float width, float reach, boolean cone) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level != previousLevel.get()) {
            Arrays.fill(MAPS, null);
            previousLevel = new WeakReference<>(level);
        }
        if (atlas == null)
            atlas = new DynamicTexture(SIZE, SIZE * MAPS.length, false);
        Vec3 origin = mc.gameRenderer.getMainCamera().getPosition().add(centre.x, centre.y, centre.z);
        MapState next = new MapState(origin, vector(axis), vector(right), width, reach, cone, level.getGameTime());
        MapState old = MAPS[slot];
        if (old != null && old.matches(next) && next.tick - old.tick < 10)
            return atlas.getId();

        Vec3 up = next.axis.cross(next.right);
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                Vec3 lateral = next.right.scale((2.0 * (x + 0.5) / SIZE - 1.0) * width)
                        .add(up.scale((2.0 * (y + 0.5) / SIZE - 1.0) * width));
                Vec3 start = cone ? origin : origin.add(lateral);
                Vec3 end = origin.add(next.axis.scale(reach)).add(lateral);
                int depth = Math.clamp((int) (65535 * trace(level, start, end) / start.distanceTo(end)), 0, 65535);
                atlas.getPixels().setPixelRGBA(x, slot * SIZE + y, 0xFF000000 | (depth & 255) << 8 | depth >> 8);
            }
        }
        MAPS[slot] = next;
        atlas.upload();
        return atlas.getId();
    }

    private static Vec3 vector(Vector3f v) {
        return new Vec3(v.x, v.y, v.z);
    }

    private static double trace(ClientLevel level, Vec3 start, Vec3 end) {
        return BlockGetter.traverseBlocks(start, end, level, (world, pos) -> {
            if (!world.hasChunk(pos.getX() >> 4, pos.getZ() >> 4))
                return 0.0;
            var state = world.getBlockState(pos);
            if (state.isAir() || state.is(Tags.Blocks.GLASS_PANES)
                    || state.is(Tags.Blocks.GLASS_BLOCKS) && !state.is(Tags.Blocks.GLASS_BLOCKS_TINTED))
                return null;
            var hit = state.getShape(world, pos).clip(start, end, pos);
            if (hit == null)
                return null;
            if (state.is(BlockTags.LEAVES)) {
                SpriteContents sprite = Minecraft.getInstance().getBlockRenderer().getBlockModel(state).getParticleIcon().contents();
                Vec3 uv = hit.getLocation().subtract(Vec3.atLowerCornerOf(pos));
                Direction.Axis face = hit.getDirection().getAxis();
                double u = face == Direction.Axis.X ? uv.z : uv.x;
                double v = face == Direction.Axis.Y ? uv.z : 1.0 - uv.y;
                int x = Math.clamp((int) (u * sprite.width()), 0, sprite.width() - 1);
                int y = Math.clamp((int) (v * sprite.height()), 0, sprite.height() - 1);
                if (sprite.isTransparent(0, x, y))
                    return null;
            }
            return start.distanceTo(hit.getLocation());
        }, world -> start.distanceTo(end));
    }

    private HologramGodrays() {
    }
}
