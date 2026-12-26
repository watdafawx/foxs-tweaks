package dev.watdafawx.foxstweaks.magnet;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A block that stops item magnets in a field set in its screen. All its settings live in {@link MagnetZones}. */
public class MagnetBlockerBlock extends Block implements EntityBlock {
    public static final MapCodec<MagnetBlockerBlock> CODEC = simpleCodec(p -> new MagnetBlockerBlock());
    public static final BooleanProperty ACTIVE = BlockStateProperties.LIT;

    private static final VoxelShape SHAPE = Shapes.or(Block.box(3.5, 0, 3.5, 12.5, 2.4, 12.5), Block.box(5, 2.4, 5, 11, 9, 11));

    public MagnetBlockerBlock() {
        super(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3.0F, 6.0F).sound(SoundType.COPPER)
                .lightLevel(s -> s.getValue(ACTIVE) ? 9 : 0).noOcclusion().requiresCorrectToolForDrops());
        registerDefaultState(stateDefinition.any().setValue(ACTIVE, true));
    }

    @Override
    protected @NotNull MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(ACTIVE);
    }

    @Override
    protected @NotNull VoxelShape getShape(@NotNull BlockState state, @NotNull BlockGetter level, @NotNull BlockPos pos,
            @NotNull CollisionContext context) {
        return SHAPE;
    }

    @Override
    public BlockEntity newBlockEntity(@NotNull BlockPos pos, @NotNull BlockState state) {
        return new MagnetHeadBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(@NotNull Level level, @NotNull BlockState state,
            @NotNull BlockEntityType<T> type) {
        return level.isClientSide && type == MagnetBlocks.HEAD.get()
                ? (l, p, st, be) -> MagnetHeadBlockEntity.clientTick(l, p, st, (MagnetHeadBlockEntity) be) : null;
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
        MagnetZones.get(level.getServer()).put(blocker.modes(true, false));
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
        if (level instanceof ServerLevel server) {
            MagnetBlocker was = settings(server, pos);
            boolean signal = server.hasNeighborSignal(pos);
            MagnetBlocker now = was.powered(signal);

            if (was.redstone() == MagnetBlocker.Redstone.PULSE && signal && !was.powered())
                now = now.switches(!now.enabled(), now.redstone(), now.ownerPasses());

            apply(server, now);
        }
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
