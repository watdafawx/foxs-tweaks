package dev.watdafawx.foxstweaks.spawnward;

import org.jetbrains.annotations.NotNull;

import com.mojang.serialization.MapCodec;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;

/** The Rain Shield block: a {@link SpawnWardBlock} whose data is {@link SpawnWardData#getRain}. */
public class RainShieldBlock extends SpawnWardBlock {
    public static final MapCodec<RainShieldBlock> CODEC = simpleCodec(p -> new RainShieldBlock());

    public RainShieldBlock() {
        super(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_LIGHT_BLUE).strength(3.0F, 6.0F)
                .sound(SoundType.COPPER).lightLevel(s -> 8).noOcclusion().requiresCorrectToolForDrops(), true);
    }

    @Override
    protected @NotNull MapCodec<? extends Block> codec() {
        return CODEC;
    }
}
