package dev.watdafawx.foxstweaks.spawnward;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client -> server: "send me the Spawn Ward boxes near me" (for the in-world outline). */
public record RequestSpawnWardBoxesPayload() implements CustomPacketPayload {
    public static final Type<RequestSpawnWardBoxesPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "request_spawn_ward_boxes"));

    public static final StreamCodec<FriendlyByteBuf, RequestSpawnWardBoxesPayload> CODEC =
            StreamCodec.unit(new RequestSpawnWardBoxesPayload());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
