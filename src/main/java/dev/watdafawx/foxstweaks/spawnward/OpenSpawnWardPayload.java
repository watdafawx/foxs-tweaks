package dev.watdafawx.foxstweaks.spawnward;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Server -> client: open the Spawn Ward screen with the ward's current settings.
 *
 * <p>{@code maxRange} is how far from the block a corner may be; {@code worldMinY}/{@code worldMaxY} bound the Y fields;
 * {@code canEdit} is false for someone who may look but not change it; {@code access} is the ward's {@link SpawnWardAccess}
 * ordinal, {@code canChangeAccess} whether this player may change it (owner or operator) and {@code teamsAvailable} whether
 * FTB Teams is installed (the TEAM mode is only offered then). {@code rain} marks a Rain Shield, which uses the same
 * screen: its {@code mega} is "stop rain and snow" and {@code dread} is "stop lightning".
 */
public record OpenSpawnWardPayload(BlockPos pos, boolean mega, boolean dread,
                                   int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
                                   int maxRange, int worldMinY, int worldMaxY,
                                   boolean canEdit, String ownerName,
                                   int access, boolean canChangeAccess, boolean teamsAvailable,
                                   boolean rain, WardChunks chunks) implements CustomPacketPayload {
    public OpenSpawnWardPayload(BlockPos pos, boolean mega, boolean dread,
                                   int minX, int maxX, int minY, int maxY, int minZ, int maxZ,
                                   int maxRange, int worldMinY, int worldMaxY,
                                   boolean canEdit, String ownerName,
                                   int access, boolean canChangeAccess, boolean teamsAvailable,
                                   boolean rain) {
        this(pos, mega, dread, minX, maxX, minY, maxY, minZ, maxZ, maxRange, worldMinY, worldMaxY, canEdit, ownerName, access, canChangeAccess, teamsAvailable, rain, null);
    }

    public static final Type<OpenSpawnWardPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "open_spawn_ward"));

    public static final StreamCodec<FriendlyByteBuf, OpenSpawnWardPayload> CODEC =
            StreamCodec.of(OpenSpawnWardPayload::encode, OpenSpawnWardPayload::decode);

    private static void encode(FriendlyByteBuf buf, OpenSpawnWardPayload p) {
        buf.writeBlockPos(p.pos);
        buf.writeBoolean(p.mega);
        buf.writeBoolean(p.dread);
        buf.writeInt(p.minX);
        buf.writeInt(p.maxX);
        buf.writeInt(p.minY);
        buf.writeInt(p.maxY);
        buf.writeInt(p.minZ);
        buf.writeInt(p.maxZ);
        buf.writeVarInt(p.maxRange);
        buf.writeInt(p.worldMinY);
        buf.writeInt(p.worldMaxY);
        buf.writeBoolean(p.canEdit);
        buf.writeUtf(p.ownerName, 64);
        buf.writeVarInt(p.access);
        buf.writeBoolean(p.canChangeAccess);
        buf.writeBoolean(p.teamsAvailable);
        buf.writeBoolean(p.rain);
        WardChunks.write(buf, p.chunks);
    }

    private static OpenSpawnWardPayload decode(FriendlyByteBuf buf) {
        return new OpenSpawnWardPayload(buf.readBlockPos(), buf.readBoolean(), buf.readBoolean(),
                buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(),
                buf.readVarInt(), buf.readInt(), buf.readInt(), buf.readBoolean(), buf.readUtf(64),
                buf.readVarInt(), buf.readBoolean(), buf.readBoolean(), buf.readBoolean(), WardChunks.read(buf));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
