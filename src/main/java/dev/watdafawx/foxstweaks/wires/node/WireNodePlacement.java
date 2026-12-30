package dev.watdafawx.foxstweaks.wires.node;

import java.util.EnumSet;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.NodeRef;
import dev.watdafawx.foxstweaks.wires.WireAccess;
import dev.watdafawx.foxstweaks.wires.WireNet;
import dev.watdafawx.foxstweaks.wires.WireStore;
import dev.watdafawx.foxstweaks.wires.carry.Carrier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

/** Placement validation, capability checks and node lookup helpers. */
public final class WireNodePlacement {
    private static final ResourceLocation AE2_INTERFACE = ResourceLocation.fromNamespaceAndPath("ae2", "interface");
    private static final Direction[] SIDES = {
            null, Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST
    };

    public enum Result {
        OK,
        AIR,
        NO_CAPABILITY,
        ALREADY_EXISTS,
        LIMIT_REACHED,
        FAILED
    }

    public static boolean isAe2Interface(ResourceLocation blockId) {
        return AE2_INTERFACE.equals(blockId);
    }

    /** Whether the block there stores something a wire could move. Also right on a client, as far as the block shows it there. */
    public static boolean hasCapability(Level level, BlockPos pos) {
        if (level.isEmptyBlock(pos))
            return false;

        var blockId = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());

        if (isAe2Interface(blockId))
            return true;

        for (var kind : Kind.moving())
            for (var side : SIDES)
                if (level.getCapability(Carrier.of(kind).capability(), pos, side) != null)
                    return true;

        return false;
    }

    /** What blocks that do something with a redstone signal call the states it changes. Nothing else tells them from a plain block. */
    private static final Set<String> SIGNAL_STATES = Set.of("powered", "power", "lit", "triggered", "enabled", "extended", "unstable", "open", "crafting");

    /** Whether the block there looks as if it gives or follows a redstone signal. */
    public static boolean signals(Level level, BlockPos pos) {
        var state = level.getBlockState(pos);
        return state.isSignalSource() || state.getProperties().stream().anyMatch(p -> SIGNAL_STATES.contains(p.getName()));
    }

    /** Whether anyone would want a node there. Everything else is the floor: a click on it is one on nothing. */
    public static boolean suits(Level level, BlockPos pos) {
        return hasCapability(level, pos) || signals(level, pos) || !level.isEmptyBlock(pos) && level.getBlockEntity(pos) != null;
    }

    /** What a wire could move into or out of the block there. The engine only works through the six sides. */
    public static Set<Kind> kinds(ServerLevel level, BlockPos pos) {
        var kinds = EnumSet.noneOf(Kind.class);

        if (isAe2Interface(BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock())))
            kinds.addAll(stored());

        for (var kind : Kind.moving())
            for (var side : Direction.values())
                if (level.getCapability(Carrier.of(kind).capability(), pos, side) != null)
                    kinds.add(kind);

        // Not moved and not a signal: only what has souls can start such a wire.
        if (givesSouls(level, pos))
            kinds.add(Kind.SOUL);

        return kinds;
    }

    /** A Soul Laser Base, or with Soulplied Energistics the storage behind an ME Interface. Also right on a client. */
    public static boolean givesSouls(Level level, BlockPos pos) {
        if (!Kind.SOUL.available())
            return false;

        var id = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());
        return id.toString().equals("industrialforegoingsouls:soul_laser_base") || isAe2Interface(id) && ModList.get().isLoaded("soulplied_energistics");
    }

    /**
     * What the block there is for, as far as it shows: a tank or a battery has a slot or two to fill a bucket from, but nobody wires it
     * for those.
     */
    public static Set<Kind> purpose(ServerLevel level, BlockPos pos) {
        var kinds = kinds(level, pos);

        if (kinds.size() > 1 && kinds.contains(Kind.ITEM)) {
            var most = 0;

            for (var side : Direction.values())
                if (level.getCapability(Capabilities.ItemHandler.BLOCK, pos, side) instanceof IItemHandler handler)
                    most = Math.max(most, handler.getSlots());

            if (most > 0 && most <= 2)
                kinds.remove(Kind.ITEM);
        }

        return kinds;
    }

    /** What ME storage can hold with the installed addons. */
    private static Set<Kind> stored() {
        var kinds = EnumSet.of(Kind.ITEM, Kind.FLUID);

        if (Kind.CHEMICAL.available() && ModList.get().isLoaded("appmek"))
            kinds.add(Kind.CHEMICAL);

        if (Kind.SOURCE.available() && ModList.get().isLoaded("arseng"))
            kinds.add(Kind.SOURCE);

        if (ModList.get().isLoaded("appflux"))
            kinds.add(Kind.ENERGY);

        return kinds;
    }

    @Nullable
    public static WireNodeEntity findAt(Level level, BlockPos pos) {
        for (var node : level.getEntitiesOfClass(WireNodeEntity.class, new AABB(pos).inflate(0.1))) {
            if (node.isAlive() && node.attachedPos().equals(pos))
                return node;
        }

        return null;
    }

    /**
     * Whether a player may put a node there: spawn protection, adventure mode and locked containers. Claims cancel the click itself,
     * see {@link WireNodeEvents}.
     */
    public static boolean mayUse(ServerLevel level, Player player, BlockPos pos, Direction face, ItemStack stack) {
        return level.mayInteract(player, pos) && player.mayUseItemAt(pos, face, stack)
                && (!(level.getBlockEntity(pos) instanceof BaseContainerBlockEntity container) || container.canOpen(player));
    }

    public static Result validate(ServerLevel level, BlockPos pos) {
        return validate(level, pos, false);
    }

    /** @param signal for a redstone wire: any block will do, some machines show in no way that they listen */
    public static Result validate(ServerLevel level, BlockPos pos, boolean signal) {
        if (level.isEmptyBlock(pos))
            return Result.AIR;

        if (findAt(level, pos) != null)
            return Result.ALREADY_EXISTS;

        if (!signal && !hasCapability(level, pos) && !signals(level, pos))
            return Result.NO_CAPABILITY;

        return Result.OK;
    }

    /**
     * Why that player cannot put a node there, or null when they can.
     *
     * @param with  what they click with
     * @param nodes the Wire Nodes it is paid with
     * @param signal see {@link #validate(ServerLevel, BlockPos, boolean)}
     */
    public static @Nullable Component refusal(ServerPlayer player, BlockPos pos, Direction face, ItemStack with, ItemStack nodes, boolean signal) {
        if (!mayUse(player.serverLevel(), player, pos, face, with))
            return Component.translatable("foxstweaks.wires.hand.not_allowed");

        var refused = says(validate(player.serverLevel(), pos, signal));
        return refused != null || player.hasInfiniteMaterials() || !nodes.isEmpty() ? refused : Component.translatable("foxstweaks.wires.no_node_item");
    }

    private static @Nullable Component says(Result result) {
        return switch (result) {
            case OK -> null;
            case AIR, NO_CAPABILITY -> Component.translatable("foxstweaks.wires.no_capability");
            case ALREADY_EXISTS -> Component.translatable("foxstweaks.wires.already_exists");
            case LIMIT_REACHED -> Component.translatable("foxstweaks.wires.limit_reached");
            case FAILED -> Component.translatable("foxstweaks.wires.hand.not_allowed");
        };
    }

    /**
     * A player puts a node there and pays for it, with the Wire Node item or the Wire Tool.
     *
     * @param into the network it joins; null: the one they used last
     * @return why not, or null when it is done
     */
    public static @Nullable Component put(ServerPlayer player, BlockPos pos, Direction face, ItemStack with, ItemStack nodes, @Nullable WireNet into) {
        return put(player, pos, face, with, nodes, into, false);
    }

    public static @Nullable Component put(ServerPlayer player, BlockPos pos, Direction face, ItemStack with, ItemStack nodes, @Nullable WireNet into, boolean signal) {
        // Asked first, so that a failed try does not make a player their first network.
        var refused = refusal(player, pos, face, with, nodes, signal);

        if (refused != null)
            return refused;

        var level = player.serverLevel();
        var net = into != null ? into : WireStore.get(level.getServer()).current(player);

        if (!WireAccess.canEdit(net, player))
            return Component.translatable("foxstweaks.wires.no_access", net.name());

        refused = says(place(level, pos, face, net, signal));

        if (refused != null)
            return refused;

        if (!player.hasInfiniteMaterials())
            nodes.shrink(1);

        level.playSound(null, pos, SoundEvents.COPPER_PLACE, SoundSource.BLOCKS, 0.9F, 1.15F);
        return null;
    }

    /**
     * Validates and places a wire node on {@code pos}, recording its {@link NodeRef} in that network. Whether a player may use the
     * block is asked in {@link #mayUse}.
     * Returns {@link Result#OK} on success.
     */
    public static Result place(ServerLevel level, BlockPos pos, Direction face, WireNet net) {
        return place(level, pos, face, net, false);
    }

    private static Result place(ServerLevel level, BlockPos pos, Direction face, WireNet net, boolean signal) {
        var check = validate(level, pos, signal);

        if (check != Result.OK)
            return check;

        var entity = WireNodes.WIRE_NODE_ENTITY.get().create(level);

        if (entity == null)
            return Result.FAILED;

        entity.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        entity.setAttachedPos(pos);
        entity.setNetwork(net.id);
        entity.setFace(face);

        var blockId = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());
        var ref = new NodeRef(
                entity.getUUID(),
                level.dimension().location(),
                pos.immutable(),
                face,
                blockId,
                isAe2Interface(blockId));

        var store = WireStore.get(level.getServer());
        var graph = net.graph;

        if (!graph.addNode(ref))
            return Result.LIMIT_REACHED;

        if (!level.addFreshEntity(entity)) {
            graph.removeNode(ref.id());
            return Result.FAILED;
        }

        store.setDirty();
        return Result.OK;
    }

    private WireNodePlacement() {
    }
}
