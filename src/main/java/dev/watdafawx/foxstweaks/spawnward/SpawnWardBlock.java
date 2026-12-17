package dev.watdafawx.foxstweaks.spawnward;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.MapCodec;

import dev.watdafawx.foxstweaks.ServerConfig;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The Spawn Ward block. It has no block entity: its settings are a {@link SpawnWardData.Ward} in the dimension's saved
 * data, so they keep working while its own chunk is unloaded.
 */
public class SpawnWardBlock extends Block {
    public static final MapCodec<SpawnWardBlock> CODEC = simpleCodec(p -> new SpawnWardBlock());

    private static final VoxelShape SHAPE = Block.box(3, 0, 3, 13, 16, 13);

    private final boolean rain;

    public SpawnWardBlock() {
        this(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_YELLOW).strength(3.0F, 6.0F)
                .sound(SoundType.LANTERN).lightLevel(s -> 12).noOcclusion().requiresCorrectToolForDrops(), false);
    }

    /** {@code rain} makes this a Rain Shield, which shares all of this class (see {@link RainShieldBlock}). */
    protected SpawnWardBlock(BlockBehaviour.Properties properties, boolean rain) {
        super(properties);
        this.rain = rain;
    }

    public boolean isRain() {
        return rain;
    }

    private SpawnWardData data(ServerLevel level) {
        return SpawnWardData.of(level, rain);
    }

    @Override
    protected @NotNull MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected @NotNull VoxelShape getShape(@NotNull BlockState state, @NotNull BlockGetter level, @NotNull BlockPos pos,
                                           @NotNull CollisionContext context) {
        return SHAPE;
    }

    @Override
    public void setPlacedBy(@NotNull Level level, @NotNull BlockPos pos, @NotNull BlockState state, @Nullable LivingEntity placer,
                            @NotNull ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level instanceof ServerLevel server && placer instanceof Player player) {
            SpawnWardData.Ward ward = data(server).getOrCreate(server, pos);
            ward.owner = player.getUUID();
            ward.ownerName = player.getGameProfile().getName();
            data(server).setDirty();
        }
    }

    @Override
    protected void onPlace(@NotNull BlockState state, @NotNull Level level, @NotNull BlockPos pos, @NotNull BlockState oldState,
                           boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (level instanceof ServerLevel server && !oldState.is(this)) {
            data(server).getOrCreate(server, pos);
            if (rain)
                RainShieldSync.broadcast(server);
        }
    }

    @Override
    protected void onRemove(@NotNull BlockState state, @NotNull Level level, @NotNull BlockPos pos, @NotNull BlockState newState,
                            boolean movedByPiston) {
        if (level instanceof ServerLevel server && !newState.is(this)) {
            data(server).remove(pos);
            if (rain)
                RainShieldSync.broadcast(server);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    protected @NotNull InteractionResult useWithoutItem(@NotNull BlockState state, @NotNull Level level, @NotNull BlockPos pos,
                                                        @NotNull Player player, @NotNull BlockHitResult hit) {
        if (level.isClientSide)
            return InteractionResult.SUCCESS;
        if (level instanceof ServerLevel server && player instanceof ServerPlayer sp
                && sp.connection.hasChannel(OpenSpawnWardPayload.TYPE)) {
            SpawnWardData.Ward ward = data(server).getOrCreate(server, pos);
            PacketDistributor.sendToPlayer(sp, new OpenSpawnWardPayload(pos, ward.mega, ward.dread,
                    ward.minX, ward.maxX, ward.minY, ward.maxY, ward.minZ, ward.maxZ,
                    rain ? ServerConfig.rainShieldMaxRange() : ServerConfig.spawnWardMaxRange(), server.getMinBuildHeight(), server.getMaxBuildHeight() - 1,
                    SpawnWardNetwork.canEdit(sp, ward), ward.ownerName,
                    ward.access.ordinal(), SpawnWardNetwork.canChangeAccess(sp, ward), SpawnWardNetwork.teamsInstalled(), rain, ward.chunks));
        }
        return InteractionResult.CONSUME;
    }
}
