package dev.watdafawx.foxstweaks.raven;

import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.MapCodec;

import dev.shadowsoffire.apothic_enchanting.api.EnchantmentStatBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * One bookshelf that stands in for a whole shelf setup: its three Apothic stats and three extras come from the block
 * entity. Everything that reads shelves the Apothic way ({@code EnchantmentTableStats.gatherStats}) picks it up.
 *
 * <p>Imports an Apothic Enchanting type, so it may only load when that mod is present (see {@link RavenShelf}).
 */
public class RavenShelfBlock extends BaseEntityBlock implements EnchantmentStatBlock {
    public static final MapCodec<RavenShelfBlock> CODEC = simpleCodec(RavenShelfBlock::new);
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;

    /** What a table has with no shelves at all; the slider is the total, so the shelf gives the difference. */
    private static final float BASE_QUANTA = 15F;
    /** More clues than an item can ever roll. */
    private static final int ALL_CLUES = 64;

    public RavenShelfBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, net.minecraft.core.Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.block();
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new RavenShelfBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return createTickerHelper(type, RavenShelf.BLOCK_ENTITY.get(), level.isClientSide
                ? (l, p, s, be) -> {
                    if (RavenShelf.client != null)
                        RavenShelf.client.tick(be);
                }
                : (l, p, s, be) -> be.serverTick());
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide && RavenShelf.client != null)
            RavenShelf.client.openScreen(pos);

        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    // ---- stats ----

    @Nullable
    private static RavenShelfSettings settings(LevelReader level, BlockPos pos) {
        // Item tooltips and recipe viewers ask with a level but no block there.
        return level != null && pos != null && level.getBlockEntity(pos) instanceof RavenShelfBlockEntity shelf ? shelf.settings().capped() : null;
    }

    @Override
    public float getEnchantPowerBonus(BlockState state, LevelReader level, BlockPos pos) {
        var s = settings(level, pos);
        return s == null ? 0 : s.eterna();
    }

    /** The slider itself: weaker shelves around the table never push past it, and two of these do not add up. */
    @Override
    public float getMaxEnchantingPower(BlockState state, LevelReader level, BlockPos pos) {
        var s = settings(level, pos);
        return s == null ? 0 : s.eterna();
    }

    @Override
    public float getQuantaBonus(BlockState state, LevelReader level, BlockPos pos) {
        var s = settings(level, pos);
        return s == null ? 0 : s.quanta() - BASE_QUANTA;
    }

    @Override
    public float getArcanaBonus(BlockState state, LevelReader level, BlockPos pos) {
        var s = settings(level, pos);
        return s == null ? 0 : s.arcana();
    }

    @Override
    public int getBonusClues(BlockState state, LevelReader level, BlockPos pos) {
        var s = settings(level, pos);
        return s != null && s.clues() ? ALL_CLUES : 0;
    }

    @Override
    public boolean allowsTreasure(BlockState state, LevelReader level, BlockPos pos) {
        var s = settings(level, pos);
        return s != null && s.treasure();
    }

    @Override
    public boolean providesStability(BlockState state, LevelReader level, BlockPos pos) {
        var s = settings(level, pos);
        return s != null && s.stable();
    }

    // ---- particles towards the table (client) ----

    @Override
    public ParticleOptions getTableParticle(BlockState state) {
        return ParticleTypes.ENCHANT;
    }

    @Override
    public void spawnTableParticle(BlockState state, Level level, RandomSource random, BlockPos table, BlockPos offset) {
        if (RavenShelf.client != null)
            RavenShelf.client.tableParticle(level, random, table, offset);
    }
}
