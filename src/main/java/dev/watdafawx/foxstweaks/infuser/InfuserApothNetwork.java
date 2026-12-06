package dev.watdafawx.foxstweaks.infuser;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.ServerConfig;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Channel of the Enchanting Infuser x Apothic Enchanting integration. Optional on both sides (a vanilla client can join,
 * and our client simply never sees a {@link Sync} on a server without the mod, so it shows no extra UI).
 *
 * <ul>
 *   <li>{@link Set}: mode and slider values; any negative stat means "follow the shelves". The server clamps.</li>
 *   <li>{@link Infuse}: run the infusion recipe that matches the item and the effective stats.</li>
 *   <li>{@link Fill}: recipe viewer "+": set the sliders to a recipe's minimums and move its input into the slot.</li>
 *   <li>{@link Sync}: everything the screen draws, to the client, sent whenever the infuser's slot changes or a value
 *       is set.</li>
 * </ul>
 * Every handler re-checks that the player's open menu is the infuser the packet names and that it is still valid.
 * All Apothic Enchanting types stay in {@code compat/InfuserApothServer}, reached only after {@link #active()}.
 */
public final class InfuserApothNetwork {
    private InfuserApothNetwork() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, path);
    }

    public record Set(int containerId, boolean infusion, int eterna, int quanta, int arcana) implements CustomPacketPayload {
        public static final Type<Set> TYPE = new Type<>(id("infuser_set"));
        public static final StreamCodec<ByteBuf, Set> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Set::containerId,
                ByteBufCodecs.BOOL, Set::infusion,
                ByteBufCodecs.VAR_INT, Set::eterna,
                ByteBufCodecs.VAR_INT, Set::quanta,
                ByteBufCodecs.VAR_INT, Set::arcana,
                Set::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record Infuse(int containerId, boolean bulk) implements CustomPacketPayload {
        public static final Type<Infuse> TYPE = new Type<>(id("infuser_infuse"));
        public static final StreamCodec<ByteBuf, Infuse> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Infuse::containerId,
                ByteBufCodecs.BOOL, Infuse::bulk,
                Infuse::new);

        public Infuse(int containerId) {
            this(containerId, false);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record Fill(int containerId, ResourceLocation recipe) implements CustomPacketPayload {
        public static final Type<Fill> TYPE = new Type<>(id("infuser_fill"));
        public static final StreamCodec<ByteBuf, Fill> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Fill::containerId,
                ResourceLocation.STREAM_CODEC, Fill::recipe,
                Fill::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * The infuser's state for the screen. {@code stored*} are the slider values (-1 = follow the shelves), {@code shelf*}
     * what the shelves give (eterna already capped by the player's Max Eterna), {@code cap*} the highest value a slider
     * may take. {@code status} is the server's answer to the last Infuse/Fill (empty = none), a lang key.
     */
    public record Sync(int containerId, boolean infusion, int storedEterna, int storedQuanta, int storedArcana,
                       float shelfEterna, float shelfQuanta, float shelfArcana, int capEterna, int capQuanta,
                       int capArcana, int lapisCost, boolean treasure, boolean extras, boolean curses, String status)
            implements CustomPacketPayload {
        public static final Type<Sync> TYPE = new Type<>(id("infuser_sync"));
        public static final StreamCodec<ByteBuf, Sync> CODEC = StreamCodec.of((buf, s) -> {
            ByteBufCodecs.VAR_INT.encode(buf, s.containerId);
            ByteBufCodecs.BOOL.encode(buf, s.infusion);
            ByteBufCodecs.VAR_INT.encode(buf, s.storedEterna);
            ByteBufCodecs.VAR_INT.encode(buf, s.storedQuanta);
            ByteBufCodecs.VAR_INT.encode(buf, s.storedArcana);
            ByteBufCodecs.FLOAT.encode(buf, s.shelfEterna);
            ByteBufCodecs.FLOAT.encode(buf, s.shelfQuanta);
            ByteBufCodecs.FLOAT.encode(buf, s.shelfArcana);
            ByteBufCodecs.VAR_INT.encode(buf, s.capEterna);
            ByteBufCodecs.VAR_INT.encode(buf, s.capQuanta);
            ByteBufCodecs.VAR_INT.encode(buf, s.capArcana);
            ByteBufCodecs.VAR_INT.encode(buf, s.lapisCost);
            ByteBufCodecs.BOOL.encode(buf, s.treasure);
            ByteBufCodecs.BOOL.encode(buf, s.extras);
            ByteBufCodecs.BOOL.encode(buf, s.curses);
            ByteBufCodecs.STRING_UTF8.encode(buf, s.status);
        }, buf -> new Sync(
                ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.BOOL.decode(buf),
                ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf),
                ByteBufCodecs.FLOAT.decode(buf), ByteBufCodecs.FLOAT.decode(buf), ByteBufCodecs.FLOAT.decode(buf),
                ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf),
                ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.BOOL.decode(buf), ByteBufCodecs.BOOL.decode(buf),
                ByteBufCodecs.BOOL.decode(buf), ByteBufCodecs.STRING_UTF8.decode(buf)));

        public boolean auto() {
            return storedEterna < 0 || storedQuanta < 0 || storedArcana < 0;
        }

        /** The stats the server will use: the shelves when auto, else the stored values clamped to the caps. */
        public float effectiveEterna() {
            return auto() ? shelfEterna : Math.min(storedEterna, capEterna);
        }

        public float effectiveQuanta() {
            return auto() ? shelfQuanta : Math.min(storedQuanta, capQuanta);
        }

        public float effectiveArcana() {
            return auto() ? shelfArcana : Math.min(storedArcana, capArcana);
        }

        public Sync withStored(boolean mode, int e, int q, int a) {
            return new Sync(containerId, mode, e, q, a, shelfEterna, shelfQuanta, shelfArcana, capEterna, capQuanta,
                    capArcana, lapisCost, treasure, extras, curses, status);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Server side: the integration may run (Apothic Enchanting present and the server config allows it). */
    public static boolean active() {
        return ModList.get().isLoaded("apothic_enchanting") && ServerConfig.loaded() && ServerConfig.INFUSER_APOTHIC.get();
    }

    @Nullable
    private static InfuserMenuAccess menu(ServerPlayer player, int containerId) {
        var menu = player.containerMenu;
        if (menu == null || menu.containerId != containerId || !(menu instanceof InfuserMenuAccess access) || !menu.stillValid(player))
            return null;

        return access;
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("2").optional();

        registrar.playToServer(Set.TYPE, Set.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player && !player.isSpectator() && active()) {
                var menu = menu(player, payload.containerId());
                if (menu != null)
                    dev.watdafawx.foxstweaks.compat.InfuserApothServer.set(player, menu, payload);
            }
        }));

        registrar.playToServer(Infuse.TYPE, Infuse.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player && !player.isSpectator() && active()) {
                var menu = menu(player, payload.containerId());
                if (menu != null)
                    dev.watdafawx.foxstweaks.compat.InfuserApothServer.infuse(player, menu, payload.bulk());
            }
        }));

        registrar.playToServer(Fill.TYPE, Fill.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player && !player.isSpectator() && active()) {
                var menu = menu(player, payload.containerId());
                if (menu != null)
                    dev.watdafawx.foxstweaks.compat.InfuserApothServer.fill(player, menu, payload.recipe());
            }
        }));

        registrar.playToClient(Sync.TYPE, Sync.CODEC, (payload, context) -> context.enqueueWork(() -> InfuserSyncState.accept(payload)));
    }

    public static void send(ServerPlayer player, Sync sync) {
        PacketDistributor.sendToPlayer(player, sync);
    }
}
