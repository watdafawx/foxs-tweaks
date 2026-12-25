package dev.watdafawx.foxstweaks.magnet;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A block that stops item magnets in a field set in its screen. All its settings live in {@link MagnetZones}. */
public class MagnetBlockerBlock extends Block {
    public static final MapCodec<MagnetBlockerBlock> CODEC = simpleCodec(p -> new MagnetBlockerBlock());
    public static final BooleanProperty ACTIVE = BlockStateProperties.LIT;

    /** The way the sign faces. */
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    private static final VoxelShape FACING_Z = Shapes.or(Block.box(3, 0, 5, 13, 4, 11), Block.box(2, 4, 6, 14, 16, 10));
    private static final VoxelShape FACING_X = Shapes.or(Block.box(5, 0, 3, 11, 4, 13), Block.box(6, 4, 2, 10, 16, 14));

    public MagnetBlockerBlock() {
        super(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3.0F, 6.0F).sound(SoundType.COPPER)
                .lightLevel(s -> s.getValue(ACTIVE) ? 9 : 0).noOcclusion().requiresCorrectToolForDrops());
        registerDefaultState(stateDefinition.any().setValue(ACTIVE, true).setValue(FACING, Direction.NORTH));
    }

    @Override
    protected @NotNull MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(ACTIVE, FACING);
    }

    @Override
    protected @NotNull VoxelShape getShape(@NotNull BlockState state, @NotNull BlockGetter level, @NotNull BlockPos pos,
            @NotNull CollisionContext context) {
        return state.getValue(FACING).getAxis() == Direction.Axis.Z ? FACING_Z : FACING_X;
    }

    @Override
    public BlockState getStateForPlacement(@NotNull BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    private static GlobalPos at(Level level, BlockPos pos) {
        return GlobalPos.of(level.dimension(), pos.immutable());
    }

    /** The block's settings, created if the block got here without a placement (commands, world edits). */
    public static MagnetBlocker settings(ServerLevel level, BlockPos pos) {
        MagnetZones zones = MagnetZones.get(level.getServer());
        MagnetBlocker found = zones.blocker(at(level, pos));

        if (found == null) {
            found = MagnetBlocker.placed(at(level, pos), level.hasNeighborSignal(pos));
            zones.put(found);
        }

        return found;
    }

    /** Stores new settings and lights or darkens the block to match. */
    public static void apply(ServerLevel level, MagnetBlocker blocker) {
        MagnetZones.get(level.getServer()).put(blocker);
        BlockPos pos = blocker.at().pos();
        BlockState state = level.getBlockState(pos);

        if (state.getBlock() instanceof MagnetBlockerBlock && state.getValue(ACTIVE) != blocker.active())
            level.setBlock(pos, state.setValue(ACTIVE, blocker.active()), Block.UPDATE_CLIENTS);
    }

    @Override
    protected void onPlace(@NotNull BlockState state, @NotNull Level level, @NotNull BlockPos pos, @NotNull BlockState old, boolean moved) {
        if (level instanceof ServerLevel server && !old.is(this))
            apply(server, settings(server, pos));
    }

    @Override
    public void setPlacedBy(@NotNull Level level, @NotNull BlockPos pos, @NotNull BlockState state, @Nullable LivingEntity placer,
            @NotNull ItemStack stack) {
        if (level instanceof ServerLevel server && placer instanceof Player player)
            apply(server, settings(server, pos).owned(player.getUUID(), player.getGameProfile().getName()));
    }

    @Override
    protected void neighborChanged(@NotNull BlockState state, @NotNull Level level, @NotNull BlockPos pos, @NotNull Block block,
            @NotNull BlockPos from, boolean moved) {
        if (level instanceof ServerLevel server)
            apply(server, settings(server, pos).powered(server.hasNeighborSignal(pos)));
    }

    @Override
    protected void onRemove(@NotNull BlockState state, @NotNull Level level, @NotNull BlockPos pos, @NotNull BlockState next, boolean moved) {
        if (level instanceof ServerLevel server && !next.is(this))
            MagnetZones.get(server.getServer()).removeMagnetBlocker(at(level, pos));

        super.onRemove(state, level, pos, next, moved);
    }

    @Override
    protected @NotNull InteractionResult useWithoutItem(@NotNull BlockState state, @NotNull Level level, @NotNull BlockPos pos,
            @NotNull Player player, @NotNull BlockHitResult hit) {
        if (player instanceof ServerPlayer server)
            MagnetNetwork.openMagnetBlocker(server, pos);

        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
