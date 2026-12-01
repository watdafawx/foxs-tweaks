package dev.watdafawx.foxstweaks.hologram;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Server -> client, once when a player joins: the looks in the server's own {@code config/foxstweaks/looks} folder.
 * The client validates every one again ({@link HologramLookStore.Look}) and shows them in its look grid as server looks.
 */
public record HologramLooksPayload(List<HologramLookStore.Look> looks) implements CustomPacketPayload {
    public static final Type<HologramLooksPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "hologram_looks"));

    public static final StreamCodec<FriendlyByteBuf, HologramLooksPayload> CODEC =
            StreamCodec.of(HologramLooksPayload::encode, HologramLooksPayload::decode);

    private static void encode(FriendlyByteBuf buf, HologramLooksPayload p) {
        int n = Math.min(p.looks.size(), HologramLookStore.MAX_SYNC_LOOKS);
        buf.writeVarInt(n);
        for (int i = 0; i < n; i++) {
            HologramLookStore.Look l = p.looks.get(i);
            buf.writeUtf(l.name(), 32);
            buf.writeUtf(l.sample(), HologramText.MAX_TEXT + 8);
            buf.writeVarInt(l.props().size());
            for (Map.Entry<String, String> e : l.props().entrySet()) {
                buf.writeUtf(e.getKey(), HologramText.MAX_KEY + 8);
                buf.writeUtf(e.getValue(), HologramText.MAX_VALUE + 8);
            }
        }
    }

    private static HologramLooksPayload decode(FriendlyByteBuf buf) {
        int n = buf.readVarInt();
        if (n < 0 || n > HologramLookStore.MAX_SYNC_LOOKS)
            throw new IllegalArgumentException("too many looks: " + n);
        List<HologramLookStore.Look> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            String name = buf.readUtf(32);
            String sample = buf.readUtf(HologramText.MAX_TEXT + 8);
            int count = buf.readVarInt();
            if (count < 0 || count > HologramText.MAX_PROPS)
                throw new IllegalArgumentException("too many props: " + count);
            Map<String, String> props = new LinkedHashMap<>();
            for (int k = 0; k < count; k++)
                props.put(buf.readUtf(HologramText.MAX_KEY + 8), buf.readUtf(HologramText.MAX_VALUE + 8));
            // Same rules as a file: a name that is not allowed or no props means the look is dropped.
            if (HologramLookStore.NAME.matcher(name).matches()) {
                props.remove("pre");
                Map<String, String> clean = HologramText.normalize(props);
                if (!clean.isEmpty())
                    out.add(new HologramLookStore.Look(name, java.util.Collections.unmodifiableMap(clean),
                            sample.isEmpty() ? "" : HologramText.cleanText(sample), HologramLookStore.Source.SERVER));
            }
        }
        return new HologramLooksPayload(List.copyOf(out));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
