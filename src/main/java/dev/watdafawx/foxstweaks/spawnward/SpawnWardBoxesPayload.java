package dev.watdafawx.foxstweaks.spawnward;

import java.util.ArrayList;
import java.util.List;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server -> client: the Spawn Ward boxes in the player's dimension near them, to draw in the world. */
public record SpawnWardBoxesPayload(List<Box> boxes) implements CustomPacketPayload {
    /** One ward's box (inclusive block coordinates) and which halves are on. */
    public record Box(BlockPos pos, boolean mega, boolean dread, int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
    }

    public static final Type<SpawnWardBoxesPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "spawn_ward_boxes"));

    public static final StreamCodec<FriendlyByteBuf, SpawnWardBoxesPayload> CODEC =
            StreamCodec.of(SpawnWardBoxesPayload::encode, SpawnWardBoxesPayload::decode);

    private static void encode(FriendlyByteBuf buf, SpawnWardBoxesPayload p) {
        buf.writeVarInt(p.boxes.size());
        for (Box b : p.boxes) {
            buf.writeBlockPos(b.pos);
            buf.writeBoolean(b.mega);
            buf.writeBoolean(b.dread);
            buf.writeInt(b.minX);
            buf.writeInt(b.maxX);
            buf.writeInt(b.minY);
            buf.writeInt(b.maxY);
            buf.writeInt(b.minZ);
            buf.writeInt(b.maxZ);
        }
    }

    private static SpawnWardBoxesPayload decode(FriendlyByteBuf buf) {
        int n = Math.min(buf.readVarInt(), 256);
        List<Box> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++)
            out.add(new Box(buf.readBlockPos(), buf.readBoolean(), buf.readBoolean(),
                    buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt()));
        return new SpawnWardBoxesPayload(out);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
