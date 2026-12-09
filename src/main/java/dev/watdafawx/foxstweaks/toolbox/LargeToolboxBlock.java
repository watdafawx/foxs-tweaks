package dev.watdafawx.foxstweaks.toolbox;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * The Large Toolbox: Create's toolbox with {@link LargeToolboxInventory#COMPARTMENTS} compartments and two layouts.
 *
 * <p>Behaves like Create's: right-click opens it, punching it picks it up with its contents, and it can be linked to
 * hotbar slots ({@link LargeToolboxHandler}). The look is Create's own toolbox model (see the blockstate), so the block
 * needs Create's assets but none of its classes.
 */
public class LargeToolboxBlock extends BaseEntityBlock implements SimpleWaterloggedBlock {
    public static final MapCodec<LargeToolboxBlock> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            DyeColor.CODEC.fieldOf("color").forGetter(LargeToolboxBlock::color),
            propertiesCodec()).apply(i, LargeToolboxBlock::new));

    // The assembled model spans x 1..15, y 0..11, z 3..12 facing north; the others are that turned about the block centre.
    private static final VoxelShape NORTH = Block.box(1, 0, 3, 15, 11, 12);
    private static final VoxelShape SOUTH = Block.box(1, 0, 4, 15, 11, 13);
    private static final VoxelShape EAST = Block.box(4, 0, 1, 13, 11, 15);
    private static final VoxelShape WEST = Block.box(3, 0, 1, 12, 11, 15);

    private final DyeColor color;

    public LargeToolboxBlock(DyeColor color, Properties properties) {
        super(properties);
        this.color = color;
        registerDefaultState(stateDefinition.any()
                .setValue(HorizontalDirectionalBlock.FACING, Direction.NORTH)
                .setValue(BlockStateProperties.WATERLOGGED, false));
    }

    public DyeColor color() {
        return color;
    }

    @Override
    protected @NotNull MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(HorizontalDirectionalBlock.FACING, BlockStateProperties.WATERLOGGED);
    }

    @Override
    public @NotNull RenderShape getRenderShape(@NotNull BlockState state) {
        // The body is a normal model; the lid and drawers are drawn by LargeToolboxRenderer so they can move.
        return RenderShape.MODEL;
    }

    @Override
    protected @NotNull VoxelShape getShape(@NotNull BlockState state, @NotNull BlockGetter level, @NotNull BlockPos pos, @NotNull CollisionContext context) {
        return switch (state.getValue(HorizontalDirectionalBlock.FACING)) {
            case SOUTH -> SOUTH;
            case EAST -> EAST;
            case WEST -> WEST;
            default -> NORTH;
        };
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext context) {
        FluidState fluid = context.getLevel().getFluidState(context.getClickedPos());
        return defaultBlockState()
                .setValue(HorizontalDirectionalBlock.FACING, context.getHorizontalDirection().getOpposite())
                .setValue(BlockStateProperties.WATERLOGGED, fluid.getType() == Fluids.WATER);
    }

    @Override
    protected @NotNull FluidState getFluidState(BlockState state) {
        return state.getValue(BlockStateProperties.WATERLOGGED) ? Fluids.WATER.getSource(false) : Fluids.EMPTY.defaultFluidState();
    }

    @Override
    protected @NotNull BlockState updateShape(BlockState state, @NotNull Direction direction, @NotNull BlockState neighbour,
                                              @NotNull LevelAccessor level, @NotNull BlockPos pos, @NotNull BlockPos neighbourPos) {
        if (state.getValue(BlockStateProperties.WATERLOGGED))
            level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        return state;
    }

    @Override
    protected @NotNull InteractionResult useWithoutItem(@NotNull BlockState state, Level level, @NotNull BlockPos pos, @NotNull Player player, @NotNull BlockHitResult hit) {
        if (player instanceof FakePlayer)
            return InteractionResult.PASS;
        if (level.isClientSide)
            return InteractionResult.SUCCESS;
        if (level.getBlockEntity(pos) instanceof LargeToolboxBlockEntity be)
            player.openMenu(be, buf -> buf.writeBlockPos(pos));
        return InteractionResult.CONSUME;
    }

    /** Punching a toolbox picks it up with everything in it, like Create's does. */
    @Override
    public void attack(@NotNull BlockState state, Level level, @NotNull BlockPos pos, @NotNull Player player) {
        if (player instanceof FakePlayer || level.isClientSide)
            return;
        if (level.getBlockEntity(pos) instanceof LargeToolboxBlockEntity be) {
            // Linked hotbar slots put their items back first, so they travel with the box.
            LargeToolboxHandler.unlinkBox(level, pos, true);
            var stack = be.toStack();
            level.destroyBlock(pos, false);
            if (!level.getBlockState(pos).is(this))
                player.getInventory().placeItemBackInInventory(stack);
        }
    }

    @Override
    protected void onRemove(BlockState state, @NotNull Level level, @NotNull BlockPos pos, BlockState newState, boolean moving) {
        if (!state.is(newState.getBlock()))
            LargeToolboxHandler.unlinkBox(level, pos, false);
        super.onRemove(state, level, pos, newState, moving);
    }

    @Override
    protected boolean hasAnalogOutputSignal(@NotNull BlockState state) {
        return true;
    }

    @Override
    protected int getAnalogOutputSignal(@NotNull BlockState state, Level level, @NotNull BlockPos pos) {
        return level.getBlockEntity(pos) instanceof LargeToolboxBlockEntity be ? be.comparatorSignal() : 0;
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(@NotNull BlockPos pos, @NotNull BlockState state) {
        return new LargeToolboxBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, @NotNull BlockState state, @NotNull BlockEntityType<T> type) {
        if (type != LargeToolbox.BLOCK_ENTITY.get())
            return null;
        if (level.isClientSide)
            return (lvl, pos, st, be) -> LargeToolboxBlockEntity.clientTick(lvl, pos, st, (LargeToolboxBlockEntity) be);
        return (lvl, pos, st, be) -> LargeToolboxBlockEntity.serverTick(lvl, pos, st, (LargeToolboxBlockEntity) be);
    }
}
