package dev.watdafawx.foxstweaks.dev;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import appeng.api.networking.GridHelper;
import appeng.api.networking.IGridNode;
import appeng.blockentity.grid.AENetworkedBlockEntity;

/**
 * Dev-only: NeoECO's smallest computation system, the crafting CPU it has in place of AE2's, set up by NeoECO's own builder. By name, as we do
 * not compile against it.
 */
public final class NeoEcoCpu {
    private static final String ROOT = "cn.dancingsnow.neoecoae.";

    private NeoEcoCpu() {
    }

    /** Needs 5 x 3 x 2 blocks of air: three to the west and one to the east of the controller, and one behind it to the south. */
    public static void build(ServerLevel level, BlockPos controller, ServerPlayer player) {
        try {
            place(level, controller, player);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void place(ServerLevel level, BlockPos controller, ServerPlayer player) throws ReflectiveOperationException {
        var state = BuiltInRegistries.BLOCK.get(id("computation_system_l4")).defaultBlockState();
        level.setBlockAndUpdate(controller, state);
        var definition = Class.forName(ROOT + "all.NEMultiBlocks").getField("COMPUTATION_SYSTEM_L4").get(null);
        var service = Class.forName(ROOT + "multiblock.placement.MultiBlockPlacementService");
        var plan = service.getMethod("preview", Level.class, BlockPos.class, BlockState.class, definition.getClass(), int.class, boolean.class)
                .invoke(null, level, controller, state, definition, 1, false);
        if (!((List<?>) plan.getClass().getMethod("getConflictPositions").invoke(plan)).isEmpty())
            throw new IllegalStateException("No room for NeoECO's CPU at " + controller);

        var mode = player.gameMode.getGameModeForPlayer();
        player.setGameMode(GameType.CREATIVE);
        var built = (boolean) service.getMethod("buildInstant", ServerLevel.class, plan.getClass(), ServerPlayer.class).invoke(null, level, plan, player);
        player.setGameMode(mode);

        if (!built)
            throw new IllegalStateException("NeoECO did not build it");

        // Its memory.
        for (var pos : BlockPos.betweenClosed(controller.offset(-3, -1, 0), controller.offset(1, 1, 1)))
            if (level.getBlockState(pos).is(BuiltInRegistries.BLOCK.get(id("computation_drive")))) {
                var drive = level.getBlockEntity(pos);
                drive.getClass().getMethod("setCellStack", ItemStack.class).invoke(drive, new ItemStack(BuiltInRegistries.ITEM.get(id("eco_computation_cell_l4"))));
            }
    }

    /** Joins it to a network, once it stands. Without a cable. */
    public static void connect(ServerLevel level, BlockPos controller, IGridNode to) {
        GridHelper.createConnection(((AENetworkedBlockEntity) level.getBlockEntity(controller.offset(1, 0, 1))).getMainNode().getNode(), to);
    }

    public static boolean is(Object cpu) {
        return cpu.getClass().getName().startsWith(ROOT);
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("neoecoae", path);
    }
}
