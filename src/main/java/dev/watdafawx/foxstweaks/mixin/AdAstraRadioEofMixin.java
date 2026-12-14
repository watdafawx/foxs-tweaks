package dev.watdafawx.foxstweaks.mixin;

import org.apache.commons.io.IOUtils;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.ReadableByteChannel;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Ends Ad Astra's radio download at the end of the stream. Its loop never looks for it: a dead station then allocates
 * empty buffers forever on one core, and if it ends before the pre-buffer fills, the constructor never returns.
 *
 * <p>Marking the stream closed lets the loop's own check break out and releases the constructor. Throwing instead
 * would fail the future that {@code close()} joins on the sound thread.
 */
@Pseudo
@Mixin(targets = "earth.terrarium.adastra.client.radio.audio.RadioStream", remap = false)
public abstract class AdAstraRadioEofMixin {
    @Shadow
    @Final
    private AtomicBoolean closed;

    @Redirect(method = "lambda$new$0", require = 0, at = @At(value = "INVOKE",
            target = "Lorg/apache/commons/io/IOUtils;read(Ljava/nio/channels/ReadableByteChannel;Ljava/nio/ByteBuffer;)I"))
    private int foxstweaks$stopAtEndOfStream(ReadableByteChannel channel, ByteBuffer buffer) throws IOException {
        // Blocks until the buffer is full, so nothing read means there is nothing left.
        int read = IOUtils.read(channel, buffer);
        if (read == 0)
            closed.set(true);

        return read;
    }
}
