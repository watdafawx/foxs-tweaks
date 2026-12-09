package dev.watdafawx.foxstweaks.toolbox;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Channel of the Large Toolbox. Optional on both sides, like every channel of this mod: the box itself is a registry
 * entry, so a client without the mod cannot join a server that has it anyway, but the optional flag keeps the mod's
 * other channels working next to it.
 *
 * <ul>
 *   <li>{@link Equip}: tie a hotbar slot to a compartment ({@code compartment < 0}: untie it).</li>
 *   <li>{@link Dispose}: put everything in the inventory that has a compartment into the box.</li>
 * </ul>
 * Both only ask; {@link LargeToolboxHandler} checks reach, bounds and that the box is really there.
 */
public final class LargeToolboxNetwork {
    private LargeToolboxNetwork() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, path);
    }

    public record Equip(BlockPos pos, int compartment, int hotbar) implements CustomPacketPayload {
        public static final Type<Equip> TYPE = new Type<>(id("toolbox_equip"));
        public static final StreamCodec<ByteBuf, Equip> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, Equip::pos,
                ByteBufCodecs.VAR_INT, Equip::compartment,
                ByteBufCodecs.VAR_INT, Equip::hotbar,
                Equip::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record Dispose(BlockPos pos) implements CustomPacketPayload {
        public static final Type<Dispose> TYPE = new Type<>(id("toolbox_dispose"));
        public static final StreamCodec<ByteBuf, Dispose> CODEC = BlockPos.STREAM_CODEC.map(Dispose::new, Dispose::pos);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();

        registrar.playToServer(Equip.TYPE, Equip.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || player.isSpectator())
                return;
            if (payload.compartment() < 0)
                LargeToolboxHandler.unequip(player, payload.hotbar(), false);
            else
                LargeToolboxHandler.equip(player, payload.pos(), payload.compartment(), payload.hotbar());
        }));

        registrar.playToServer(Dispose.TYPE, Dispose.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player && !player.isSpectator())
                LargeToolboxHandler.disposeAll(player, payload.pos());
        }));
    }
}
