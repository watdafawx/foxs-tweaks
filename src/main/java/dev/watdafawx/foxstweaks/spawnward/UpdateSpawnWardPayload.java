package dev.watdafawx.foxstweaks.spawnward;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Client -> server: new settings for the Spawn Ward at {@code pos}. The server re-checks all of it. */
public record UpdateSpawnWardPayload(BlockPos pos, boolean mega, boolean dread,
                                     int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
                                     int access) implements CustomPacketPayload {
    public static final Type<UpdateSpawnWardPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "update_spawn_ward"));

    public static final StreamCodec<FriendlyByteBuf, UpdateSpawnWardPayload> CODEC =
            StreamCodec.of(UpdateSpawnWardPayload::encode, UpdateSpawnWardPayload::decode);

    private static void encode(FriendlyByteBuf buf, UpdateSpawnWardPayload p) {
        buf.writeBlockPos(p.pos);
        buf.writeBoolean(p.mega);
        buf.writeBoolean(p.dread);
        buf.writeInt(p.minX);
        buf.writeInt(p.maxX);
        buf.writeInt(p.minY);
        buf.writeInt(p.maxY);
        buf.writeInt(p.minZ);
        buf.writeInt(p.maxZ);
        buf.writeVarInt(p.access);
    }

    private static UpdateSpawnWardPayload decode(FriendlyByteBuf buf) {
        return new UpdateSpawnWardPayload(buf.readBlockPos(), buf.readBoolean(), buf.readBoolean(),
                buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(),
                buf.readVarInt());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
