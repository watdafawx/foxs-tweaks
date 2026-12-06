package dev.watdafawx.foxstweaks.mixin;

import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import dev.watdafawx.foxstweaks.entitymon.EntityMonitor;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.ticks.LevelTicks;

/**
 * Times entity ticks and server level tick phases (random ticks, scheduled block/fluid ticks, chunk source)
 * for the Tick Monitor, only while someone has it open. When closed, every hook costs one volatile boolean read.
 * All hooks are {@code require = 0} and wrap {@code original.call} in {@code try / finally} so thrown exceptions
 * from other mods are never swallowed or altered, and multi-threaded ticking never corrupts shared state.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelEntityTimeMixin {

    @WrapMethod(method = "tickNonPassenger", require = 0)
    private void foxstweaks$timeEntityTick(Entity entity, Operation<Void> original) {
        if (!EntityMonitor.active) {
            original.call(entity);
            return;
        }

        long start = System.nanoTime();
        try {
            original.call(entity);
        } finally {
            EntityMonitor.record((ServerLevel) (Object) this, entity, System.nanoTime() - start);
        }
    }

    @WrapMethod(method = "tickChunk", require = 0)
    private void foxstweaks$timeRandomTick(LevelChunk chunk, int randomTickSpeed, Operation<Void> original) {
        if (!EntityMonitor.active) {
            original.call(chunk, randomTickSpeed);
            return;
        }

        long start = System.nanoTime();
        try {
            original.call(chunk, randomTickSpeed);
        } finally {
            EntityMonitor.recordRandomTick((ServerLevel) (Object) this, System.nanoTime() - start);
        }
    }

    @WrapOperation(
            method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/ticks/LevelTicks;tick(JILjava/util/function/BiConsumer;)V"),
            require = 0)
    private <T> void foxstweaks$timeScheduledTicks(
            LevelTicks<T> ticks, long gameTime, int maxTicks, BiConsumer<BlockPos, T> ticker, Operation<Void> original) {
        if (!EntityMonitor.active) {
            original.call(ticks, gameTime, maxTicks, ticker);
            return;
        }

        long start = System.nanoTime();
        try {
            original.call(ticks, gameTime, maxTicks, ticker);
        } finally {
            EntityMonitor.recordScheduledTick((ServerLevel) (Object) this, System.nanoTime() - start);
        }
    }

    @WrapOperation(
            method = "tick",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerChunkCache;tick(Ljava/util/function/BooleanSupplier;Z)V"),
            require = 0)
    private void foxstweaks$timeChunkSource(
            ServerChunkCache cache, BooleanSupplier hasTimeLeft, boolean tickChunks, Operation<Void> original) {
        if (!EntityMonitor.active) {
            original.call(cache, hasTimeLeft, tickChunks);
            return;
        }

        long start = System.nanoTime();
        try {
            original.call(cache, hasTimeLeft, tickChunks);
        } finally {
            EntityMonitor.recordChunkSource((ServerLevel) (Object) this, System.nanoTime() - start);
        }
    }
}
