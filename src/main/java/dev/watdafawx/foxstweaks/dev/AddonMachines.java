package dev.watdafawx.foxstweaks.dev;

import java.util.function.Supplier;

import appeng.api.networking.GridHelper;
import appeng.api.networking.IGridNode;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.blockentity.grid.AENetworkedBlockEntity;
import dev.watdafawx.foxstweaks.crafttime.EcoStatus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** For checks: machines of AE2 addons, by name. {@link NeoEcoCpu} has the one that is more work. */
public final class AddonMachines {
    private AddonMachines() {
    }

    /** AdvancedAE's smallest quantum computer: a core in a shell of 3 x 3 x 3. */
    public static void quantum(ServerLevel level, BlockPos core, boolean there) {
        for (var pos : BlockPos.betweenClosed(core.offset(-1, -1, -1), core.offset(1, 1, 1)))
            level.setBlockAndUpdate(pos, there ? block("advanced_ae:quantum_" + (pos.equals(core) ? "core" : "structure")).defaultBlockState() : Blocks.AIR.defaultBlockState());
    }

    public static MenuType<?> quantumMenu() {
        return menu("net.pedroksl.advanced_ae.common.definitions.AAEMenus", "QUANTUM_COMPUTER");
    }

    /** ME Requester's block. It has a node a moment later. */
    public static void requester(ServerLevel level, BlockPos pos) {
        level.setBlockAndUpdate(pos, block("merequester:requester").defaultBlockState());
    }

    public static boolean joined(ServerLevel level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof AENetworkedBlockEntity be && be.getMainNode().isReady();
    }

    /** To a network, without a cable. */
    public static void join(ServerLevel level, BlockPos pos, IGridNode to) {
        GridHelper.createConnection(((AENetworkedBlockEntity) level.getBlockEntity(pos)).getMainNode().getNode(), to);
    }

    /** What it is to keep in stock, and how many it orders at a time. */
    public static void request(ServerLevel level, BlockPos pos, int row, AEKey what, long keep, long batch) {
        var request = EcoStatus.call(EcoStatus.call(level.getBlockEntity(pos), "getRequestManager"), "get", row);
        EcoStatus.call(request, "updateKey", new GenericStack(what, keep));
        EcoStatus.call(request, "updateBatch", batch);
    }

    public static MenuType<?> requesterMenu() {
        return menu("com.almostreliable.merequester.core.Registration", "REQUESTER_MENU");
    }

    private static Block block(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
    }

    private static MenuType<?> menu(String type, String field) {
        try {
            return (MenuType<?>) ((Supplier<?>) Class.forName(type).getField(field).get(null)).get();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
