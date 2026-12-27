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
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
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

/**
 * The Magnetar (registered as {@code item_collector}, which it grew out of): keeps magnets out of its area, collects what
 * drops there into the inventory it is mounted on ({@code facing} points at it), or both. See
 * {@link ItemCollectorBlockEntity}.
 */
public class ItemCollectorBlock extends Block implements EntityBlock {
    public static final MapCodec<ItemCollectorBlock> CODEC = simpleCodec(p -> new ItemCollectorBlock());
    public static final BooleanProperty ACTIVE = BlockStateProperties.LIT;
    public static final DirectionProperty FACING = BlockStateProperties.FACING;

    private static final VoxelShape[] SHAPES = new VoxelShape[6];

    static {
        for (Direction d : Direction.values())
            SHAPES[d.ordinal()] = Shapes.or(slab(d, 3.5, 0, 2.4), slab(d, 5, 2.4, 9));
    }

    /** A box {@code inset} from the sides, from depth {@code from} to {@code to} out of the face it is mounted on. */
    private static VoxelShape slab(Direction mounted, double inset, double from, double to) {
        boolean high = mounted.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        double a = high ? 16 - to : from, b = high ? 16 - from : to, c = 16 - inset;

        return switch (mounted.getAxis()) {
            case X -> Block.box(a, inset, inset, b, c, c);
            case Y -> Block.box(inset, a, inset, c, b, c);
            case Z -> Block.box(inset, inset, a, c, c, b);
        };
    }

    public ItemCollectorBlock() {
        super(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3.0F, 6.0F).sound(SoundType.COPPER)
                .lightLevel(s -> s.getValue(ACTIVE) ? 7 : 0).noOcclusion().requiresCorrectToolForDrops());
        registerDefaultState(stateDefinition.any().setValue(ACTIVE, true).setValue(FACING, Direction.DOWN));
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
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getClickedFace().getOpposite());
    }

    @Override
    protected @NotNull VoxelShape getShape(@NotNull BlockState state, @NotNull BlockGetter level, @NotNull BlockPos pos,
            @NotNull CollisionContext context) {
        return SHAPES[state.getValue(FACING).ordinal()];
    }

    @Override
    public BlockEntity newBlockEntity(@NotNull BlockPos pos, @NotNull BlockState state) {
        return new ItemCollectorBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(@NotNull Level level, @NotNull BlockState state,
            @NotNull BlockEntityType<T> type) {
        if (type != MagnetBlocks.COLLECTOR.get())
            return null;

        return level.isClientSide
                ? (l, p, st, be) -> MagnetHeadBlockEntity.clientTick(l, p, st, (MagnetHeadBlockEntity) be)
                : (l, p, st, be) -> ItemCollectorBlockEntity.serverTick(l, p, st, (ItemCollectorBlockEntity) be);
    }

    @Override
    protected boolean triggerEvent(@NotNull BlockState state, @NotNull Level level, @NotNull BlockPos pos, int id, int param) {
        BlockEntity entity = level.getBlockEntity(pos);
        return entity != null && entity.triggerEvent(id, param);
    }

    @Override
    public void setPlacedBy(@NotNull Level level, @NotNull BlockPos pos, @NotNull BlockState state, @Nullable LivingEntity placer,
            @NotNull ItemStack stack) {
        if (level instanceof ServerLevel server && placer instanceof Player player
                && server.getBlockEntity(pos) instanceof ItemCollectorBlockEntity collector)
            collector.setArea(collector.area().owned(player.getUUID(), player.getGameProfile().getName())
                    .powered(server.hasNeighborSignal(pos)));
    }

    @Override
    protected void onRemove(@NotNull BlockState state, @NotNull Level level, @NotNull BlockPos pos, @NotNull BlockState next,
            boolean moved) {
        if (level instanceof ServerLevel server && !next.is(this))
            MagnetZones.get(server.getServer()).removeMagnetBlocker(GlobalPos.of(server.dimension(), pos.immutable()));

        super.onRemove(state, level, pos, next, moved);
    }

    @Override
    protected void neighborChanged(@NotNull BlockState state, @NotNull Level level, @NotNull BlockPos pos, @NotNull Block block,
            @NotNull BlockPos from, boolean moved) {
        if (!(level instanceof ServerLevel server) || !(server.getBlockEntity(pos) instanceof ItemCollectorBlockEntity collector))
            return;

        MagnetBlocker was = collector.area();
        boolean signal = server.hasNeighborSignal(pos);

        if (signal == was.powered())
            return;

        MagnetBlocker now = was.powered(signal);
        boolean pulse = signal && was.redstone() == MagnetBlocker.Redstone.PULSE;

        // A pulse collects once; with nothing to collect it switches the blocking over, as on a Magnet Blocker.
        if (pulse && !collector.takes())
            now = now.switches(!now.enabled(), now.redstone(), now.ownerPasses());

        collector.setArea(now);

        if (pulse && was.enabled())
            collector.pulse();
    }

    @Override
    protected @NotNull InteractionResult useWithoutItem(@NotNull BlockState state, @NotNull Level level, @NotNull BlockPos pos,
            @NotNull Player player, @NotNull BlockHitResult hit) {
        if (player instanceof ServerPlayer server)
            MagnetNetwork.openMagnetBlocker(server, pos);

        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
