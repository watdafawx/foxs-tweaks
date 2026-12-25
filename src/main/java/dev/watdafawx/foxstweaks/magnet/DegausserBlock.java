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
public class DegausserBlock extends Block {
    public static final MapCodec<DegausserBlock> CODEC = simpleCodec(p -> new DegausserBlock());
    public static final BooleanProperty ACTIVE = BlockStateProperties.LIT;

    private static final VoxelShape SHAPE = Shapes.or(Block.box(1, 0, 1, 15, 4, 15), Block.box(2, 4, 2, 14, 14, 14));

    public DegausserBlock() {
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

    private static GlobalPos at(Level level, BlockPos pos) {
        return GlobalPos.of(level.dimension(), pos.immutable());
    }

    /** The block's settings, created if the block got here without a placement (commands, world edits). */
    public static Degausser settings(ServerLevel level, BlockPos pos) {
        MagnetZones zones = MagnetZones.get(level.getServer());
        Degausser found = zones.degausser(at(level, pos));

        if (found == null) {
            found = Degausser.placed(at(level, pos), level.hasNeighborSignal(pos));
            zones.put(found);
        }

        return found;
    }

    /** Stores new settings and lights or darkens the block to match. */
    public static void apply(ServerLevel level, Degausser degausser) {
        MagnetZones.get(level.getServer()).put(degausser);
        BlockPos pos = degausser.at().pos();
        BlockState state = level.getBlockState(pos);

        if (state.getBlock() instanceof DegausserBlock && state.getValue(ACTIVE) != degausser.active())
            level.setBlock(pos, state.setValue(ACTIVE, degausser.active()), Block.UPDATE_CLIENTS);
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
            MagnetZones.get(server.getServer()).removeDegausser(at(level, pos));

        super.onRemove(state, level, pos, next, moved);
    }

    @Override
    protected @NotNull InteractionResult useWithoutItem(@NotNull BlockState state, @NotNull Level level, @NotNull BlockPos pos,
            @NotNull Player player, @NotNull BlockHitResult hit) {
        if (player instanceof ServerPlayer server)
            MagnetNetwork.openDegausser(server, pos);

        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
