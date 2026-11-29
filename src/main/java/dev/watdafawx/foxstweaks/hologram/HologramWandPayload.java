package dev.watdafawx.foxstweaks.hologram;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client -> server: "I used the wand on the hologram I'm looking at". Carries nothing; the server picks for itself. */
public record HologramWandPayload() implements CustomPacketPayload {
    public static final HologramWandPayload INSTANCE = new HologramWandPayload();

    public static final Type<HologramWandPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "hologram_wand"));

    public static final StreamCodec<FriendlyByteBuf, HologramWandPayload> CODEC =
            StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
