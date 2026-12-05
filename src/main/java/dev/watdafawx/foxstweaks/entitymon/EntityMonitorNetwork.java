package dev.watdafawx.foxstweaks.entitymon;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.ServerConfig;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Entity Monitor channel (registrar "1", optional): a request with an action code and a JSON body, a reply carrying
 * JSON. Same shape as the Data Workbench's, so the screen reads both the same way. The client handler is named only
 * inside the lambda, so a dedicated server never loads the screen class.
 */
public final class EntityMonitorNetwork {
    private static final Logger LOG = LogUtils.getLogger();
    public static final int SNAPSHOT = 0;
    public static final int KILL = 1;
    public static final int TELEPORT = 2;
    private static final int MAX_TARGETS = 400;

    private EntityMonitorNetwork() {
    }

    public record Request(int action, String json) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "entity_monitor_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Request::action,
                ByteBufCodecs.stringUtf8(32768), Request::json,
                Request::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record Reply(String json) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "entity_monitor_reply"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Reply> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 20), Reply::json,
                Reply::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();
        registrar.playToServer(Request.TYPE, Request.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                try {
                    handle(player, payload);
                } catch (Throwable t) {
                    LOG.error("Entity Monitor: request {} crashed", payload.action(), t);
                }
            }
        }));
        registrar.playToClient(Reply.TYPE, Reply.CODEC, (payload, context) -> context.enqueueWork(() -> {
            try {
                dev.watdafawx.foxstweaks.client.EntityMonitorScreen.receive(payload.json());
            } catch (Throwable t) {
                LOG.error("Entity Monitor: reply failed on the client", t);
            }
        }));
    }

    private static boolean permitted(ServerPlayer player) {
        return player.hasPermissions(ServerConfig.entityMonitorPermission());
    }

    private static void handle(ServerPlayer player, Request request) {
        JsonObject out = new JsonObject();
        out.addProperty("enabled", ServerConfig.entityMonitorEnabled());
        out.addProperty("permitted", permitted(player));
        out.addProperty("level", ServerConfig.entityMonitorPermission());

        if (!ServerConfig.entityMonitorEnabled() || !permitted(player)) {
            send(player, out);
            return;
        }

        JsonObject body = request.json().isEmpty() ? new JsonObject() : JsonParser.parseString(request.json()).getAsJsonObject();

        switch (request.action()) {
            case KILL -> {
                List<EntityMonitor.Target> targets = new ArrayList<>();

                if (body.has("targets"))
                    for (JsonElement e : body.getAsJsonArray("targets")) {
                        if (targets.size() >= MAX_TARGETS)
                            break;

                        JsonObject t = e.getAsJsonObject();
                        ResourceLocation dim = ResourceLocation.tryParse(str(t, "dim"));
                        ResourceLocation type = t.has("type") ? ResourceLocation.tryParse(str(t, "type")) : null;

                        if (dim != null && (type != null || t.has("cx")))
                            targets.add(new EntityMonitor.Target(dim, type, t.has("cx") ? t.get("cx").getAsInt() : null, t.has("cz") ? t.get("cz").getAsInt() : null));
                    }

                boolean keep = !body.has("keepNamed") || body.get("keepNamed").getAsBoolean();
                int killed = EntityMonitor.kill(player.server, targets, keep);
                LOG.info("Entity Monitor: {} removed {} entities", player.getGameProfile().getName(), killed);
                out.addProperty("killed", killed);
                out.addProperty("message", killed == 0 ? "Nothing to remove (already gone, or kept: named, tamed or leashed)."
                        : "Removed " + killed + (killed == 1 ? " entity." : " entities."));
            }
            case TELEPORT -> {
                ResourceLocation dim = ResourceLocation.tryParse(str(body, "dim"));
                ServerLevel level = dim == null ? null : player.server.getLevel(ResourceKey.create(Registries.DIMENSION, dim));

                if (level == null || !body.has("cx") || !body.has("cz")) {
                    out.addProperty("message", "Unknown dimension.");
                    out.addProperty("error", true);
                    break;
                }

                double x = body.get("cx").getAsInt() * 16 + 8.5, z = body.get("cz").getAsInt() * 16 + 8.5;
                // The chunk holds entities, so it is loaded and the height is known without generating anything.
                double y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) x, (int) z) + 1;
                player.teleportTo(level, x, y, z, player.getYRot(), player.getXRot());
                out.addProperty("teleported", true);
            }
            default -> {
            }
        }

        out.add("snapshot", EntityMonitor.touch(player.server));
        send(player, out);
    }

    private static String str(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    private static void send(ServerPlayer player, JsonObject json) {
        PacketDistributor.sendToPlayer(player, new Reply(json.toString()));
    }
}
