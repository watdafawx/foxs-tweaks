package dev.watdafawx.foxstweaks.spawnward;

import java.util.ArrayList;
import java.util.List;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Server -> client: every Rain Shield in the player's dimension. Unlike the outline boxes (sent on request, nearest first)
 * the client needs these all the time: weather is drawn and decided on the client too, and a shield can be far from the player
 * while its box still reaches them.
 */
public record RainShieldSyncPayload(List<SpawnWardBoxesPayload.Box> boxes, boolean first, boolean last) implements CustomPacketPayload {
    public RainShieldSyncPayload(List<SpawnWardBoxesPayload.Box> boxes) { this(boxes, true, true); }

    public static final Type<RainShieldSyncPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "rain_shield_sync"));

    public static final StreamCodec<FriendlyByteBuf, RainShieldSyncPayload> CODEC =
            StreamCodec.of(RainShieldSyncPayload::encode, RainShieldSyncPayload::decode);

    public static final int MAX = 256;

    private static void encode(FriendlyByteBuf buf, RainShieldSyncPayload p) {
        buf.writeBoolean(p.first);
        buf.writeBoolean(p.last);
        buf.writeVarInt(p.boxes.size());
        for (SpawnWardBoxesPayload.Box b : p.boxes)
            SpawnWardBoxesPayload.writeBox(buf, b);
    }

    private static RainShieldSyncPayload decode(FriendlyByteBuf buf) {
        boolean first = buf.readBoolean(), last = buf.readBoolean();
        int n = Math.min(buf.readVarInt(), MAX);
        List<SpawnWardBoxesPayload.Box> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++)
            out.add(SpawnWardBoxesPayload.readBox(buf));
        return new RainShieldSyncPayload(out, first, last);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
