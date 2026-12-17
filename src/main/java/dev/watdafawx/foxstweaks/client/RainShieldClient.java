package dev.watdafawx.foxstweaks.client;

import java.util.List;

import dev.watdafawx.foxstweaks.spawnward.RainShields;
import dev.watdafawx.foxstweaks.spawnward.SpawnWardBoxesPayload.Box;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Client half of the Rain Shield: forgets the synced boxes on disconnect and answers the weather mixins. */
public final class RainShieldClient {
    private RainShieldClient() {
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> RainShields.client = List.of());
    }

    /** True while the camera is inside a box that stops rain: the sky, fog and sound then see no weather at all. */
    public static boolean cameraInside() {
        List<Box> boxes = RainShields.client;
        if (boxes.isEmpty())
            return false;
        Minecraft mc = Minecraft.getInstance();
        Vec3 at = mc.gameRenderer.getMainCamera().isInitialized() ? mc.gameRenderer.getMainCamera().getPosition()
                : mc.player != null ? mc.player.getEyePosition() : null;
        if (at == null)
            return false;
        for (Box b : boxes)
            if (b.mega() && b.contains(at.x, at.y, at.z))
                return true;
        return false;
    }

    /**
     * True when the rain column at {@code pos} (its x/z, and its y as vanilla passes it: the top of the surface or the lowest
     * drawn block) is inside a box that stops rain. The top of the box counts, so rain does not show one block above a roof.
     */
    public static boolean columnBlocked(BlockPos pos) {
        List<Box> boxes = RainShields.client;
        if (boxes.isEmpty())
            return false;
        int x = pos.getX();
        int y = pos.getY();
        int z = pos.getZ();
        for (Box b : boxes)
            if (b.mega() && x >= b.minX() && x <= b.maxX() && z >= b.minZ() && z <= b.maxZ() && y >= b.minY() && y <= b.maxY() + 1)
                return true;
        return false;
    }
}
