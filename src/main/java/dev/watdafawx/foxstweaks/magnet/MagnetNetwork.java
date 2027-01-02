package dev.watdafawx.foxstweaks.magnet;

import java.util.List;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.ServerConfig;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** The magnet's menu traffic. The server owns the settings and zones; the client only asks. */
public final class MagnetNetwork {
    /** AE2 status shown in the menu. */
    public static final int NO_AE2 = 0, UNLINKED = 1, OFFLINE = 2, ONLINE = 3;

    /** What the HUD icon shows. */
    public static final int HUD_HIDDEN = 0, HUD_ON = 1, HUD_WORKING = 2, HUD_OFF = 3, HUD_BLOCKED = 4, HUD_SNEAK = 5;

    private MagnetNetwork() {
    }

    /** Server to client, only when it changes. */
    public record Hud(int state) implements CustomPacketPayload {
        public static final Type<Hud> TYPE = MagnetNetwork.type("magnet_hud");
        public static final StreamCodec<ByteBuf, Hud> CODEC = ByteBufCodecs.VAR_INT.map(Hud::new, Hud::state);

        @Override
        public Type<Hud> type() {
            return TYPE;
        }
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> type(String path) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, path));
    }

    /** {@code open = false} is the on/off hotkey; {@code true} asks for the menu. */
    public record Key(boolean open) implements CustomPacketPayload {
        public static final Type<Key> TYPE = MagnetNetwork.type("magnet_key");
        public static final StreamCodec<ByteBuf, Key> CODEC = ByteBufCodecs.BOOL.map(Key::new, Key::open);

        @Override
        public Type<Key> type() {
            return TYPE;
        }
    }

    public record Save(boolean held, MagnetSettings settings) implements CustomPacketPayload {
        public static final Type<Save> TYPE = MagnetNetwork.type("magnet_save");
        public static final StreamCodec<RegistryFriendlyByteBuf, Save> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, Save::held, MagnetSettings.STREAM_CODEC, Save::settings, Save::new);

        @Override
        public Type<Save> type() {
            return TYPE;
        }
    }

    public record EditZone(boolean held, boolean remove, MagnetZones.Zone zone) implements CustomPacketPayload {
        public static final Type<EditZone> TYPE = MagnetNetwork.type("magnet_zone");
        public static final StreamCodec<RegistryFriendlyByteBuf, EditZone> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, EditZone::held, ByteBufCodecs.BOOL, EditZone::remove,
                MagnetZones.Zone.STREAM_CODEC, EditZone::zone, EditZone::new);

        @Override
        public Type<EditZone> type() {
            return TYPE;
        }
    }

    /** What the magnet's window shows: with its menu as it opens, and again when a zone changes while it is open. */
    public record State(boolean held, MagnetSettings settings, int ae, int maxRange, List<MagnetZones.Zone> zones)
            implements CustomPacketPayload {
        public static final Type<State> TYPE = MagnetNetwork.type("magnet_state");
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.of((buf, s) -> {
            buf.writeBoolean(s.held);
            MagnetSettings.STREAM_CODEC.encode(buf, s.settings);
            buf.writeVarInt(s.ae);
            buf.writeVarInt(s.maxRange);
            MagnetZones.Zone.STREAM_CODEC.apply(ByteBufCodecs.list()).encode(buf, s.zones);
        }, buf -> new State(buf.readBoolean(), MagnetSettings.STREAM_CODEC.decode(buf), buf.readVarInt(),
                buf.readVarInt(), MagnetZones.Zone.STREAM_CODEC.apply(ByteBufCodecs.list()).decode(buf)));

        @Override
        public Type<State> type() {
            return TYPE;
        }
    }

    /** What the Magnetar's window opens with. */
    public record MagnetBlockerState(MagnetBlocker blocker, boolean canEdit, int maxRange) {
        public static final StreamCodec<RegistryFriendlyByteBuf, MagnetBlockerState> CODEC = StreamCodec.composite(
                MagnetBlocker.STREAM_CODEC, MagnetBlockerState::blocker, ByteBufCodecs.BOOL, MagnetBlockerState::canEdit,
                ByteBufCodecs.VAR_INT, MagnetBlockerState::maxRange, MagnetBlockerState::new);
    }

    /** Asks for a Magnetar's window again, back from shaping its area in the world. */
    public record MagnetarOpen(BlockPos pos) implements CustomPacketPayload {
        public static final Type<MagnetarOpen> TYPE = MagnetNetwork.type("magnetar_open");
        public static final StreamCodec<ByteBuf, MagnetarOpen> CODEC = BlockPos.STREAM_CODEC.map(MagnetarOpen::new, MagnetarOpen::pos);

        @Override
        public Type<MagnetarOpen> type() {
            return TYPE;
        }
    }

    public record MagnetBlockerSave(MagnetBlocker blocker) implements CustomPacketPayload {
        public static final Type<MagnetBlockerSave> TYPE = MagnetNetwork.type("blocker_save");
        public static final StreamCodec<RegistryFriendlyByteBuf, MagnetBlockerSave> CODEC =
                MagnetBlocker.STREAM_CODEC.map(MagnetBlockerSave::new, MagnetBlockerSave::blocker);

        @Override
        public Type<MagnetBlockerSave> type() {
            return TYPE;
        }
    }

    /** A Magnetar's filters, from its screen. Its area travels with {@link MagnetBlockerSave}. */
    public record CollectorFilters(BlockPos pos, FilterList filters) implements CustomPacketPayload {
        public static final Type<CollectorFilters> TYPE = MagnetNetwork.type("collector_filters");
        public static final StreamCodec<RegistryFriendlyByteBuf, CollectorFilters> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, CollectorFilters::pos,
                ByteBufCodecs.fromCodecWithRegistries(FilterList.CODEC), CollectorFilters::filters, CollectorFilters::new);

        @Override
        public Type<CollectorFilters> type() {
            return TYPE;
        }
    }

    public record CollectorXpSave(BlockPos pos, CollectorXp.Settings settings) implements CustomPacketPayload {
        public static final Type<CollectorXpSave> TYPE = MagnetNetwork.type("collector_xp_save");
        public static final StreamCodec<RegistryFriendlyByteBuf, CollectorXpSave> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, CollectorXpSave::pos,
                ByteBufCodecs.fromCodecWithRegistries(CollectorXp.Settings.CODEC), CollectorXpSave::settings, CollectorXpSave::new);

        @Override
        public Type<CollectorXpSave> type() {
            return TYPE;
        }
    }

    /** The sender's own levels into the Magnetar ({@code store}) or back; {@link #ALL} is everything. */
    public record CollectorXpMove(BlockPos pos, boolean store, int levels) implements CustomPacketPayload {
        public static final int ALL = Integer.MAX_VALUE;
        public static final Type<CollectorXpMove> TYPE = MagnetNetwork.type("collector_xp_move");
        public static final StreamCodec<ByteBuf, CollectorXpMove> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, CollectorXpMove::pos, ByteBufCodecs.BOOL, CollectorXpMove::store,
                ByteBufCodecs.VAR_INT, CollectorXpMove::levels, CollectorXpMove::new);

        @Override
        public Type<CollectorXpMove> type() {
            return TYPE;
        }
    }

    /** How much a Magnetar's buffer holds, to those near it. */
    public record CollectorXpState(BlockPos pos, int points, boolean full, boolean stuck) implements CustomPacketPayload {
        public static final Type<CollectorXpState> TYPE = MagnetNetwork.type("collector_xp");
        public static final StreamCodec<ByteBuf, CollectorXpState> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, CollectorXpState::pos, ByteBufCodecs.VAR_INT, CollectorXpState::points,
                ByteBufCodecs.BOOL, CollectorXpState::full, ByteBufCodecs.BOOL, CollectorXpState::stuck, CollectorXpState::new);

        @Override
        public Type<CollectorXpState> type() {
            return TYPE;
        }
    }

    public static void openMagnetBlocker(ServerPlayer player, BlockPos pos) {
        if (!player.connection.hasChannel(State.TYPE))
            return;

        MagnetBlocker d = areaAt(player.serverLevel(), pos);
        if (d == null)
            return;

        // Its buffer first, which may have changed since the chunk was sent.
        if (player.serverLevel().getBlockEntity(pos) instanceof ItemCollectorBlockEntity collector)
            collector.xp().tell(player);

        var state = new MagnetBlockerState(d, canEdit(player, d), ServerConfig.magnetBlockerMaxRange());
        // Its area can be shaped from further away than a hand reaches.
        player.openMenu(new SimpleMenuProvider((id, inventory, p) -> MagnetMenu.magnetar(id, inventory,
                who -> who instanceof ServerPlayer now && inReach(now, pos) && areaAt(now.serverLevel(), pos) != null),
                Component.translatable("block.foxstweaks.item_collector")), buf -> MagnetBlockerState.CODEC.encode(buf, state));
    }

    /** The placer and operators; a block nobody placed is open to everyone. */
    private static boolean canEdit(ServerPlayer player, MagnetBlocker d) {
        return d.owner().equals(MagnetBlocker.NOBODY) || d.owner().equals(player.getUUID()) || player.hasPermissions(2);
    }

    /** The settings of the Magnetar there, or null. */
    private static MagnetBlocker areaAt(ServerLevel level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof ItemCollectorBlockEntity collector ? collector.area() : null;
    }

    private static boolean inReach(ServerPlayer player, BlockPos pos) {
        return player.serverLevel().isLoaded(pos) && pos.closerToCenterThan(player.position(), ServerConfig.magnetBlockerMaxRange() * 3 + 8);
    }

    /** The Magnetar there, if this player may change it; else null. */
    private static ItemCollectorBlockEntity editable(Player sender, BlockPos pos) {
        return sender instanceof ServerPlayer player && inReach(player, pos)
                && player.serverLevel().getBlockEntity(pos) instanceof ItemCollectorBlockEntity collector
                && canEdit(player, collector.area()) ? collector : null;
    }

    private static void saveMagnetBlocker(ServerPlayer player, MagnetBlocker edit) {
        BlockPos pos = edit.at().pos();
        ServerLevel level = player.serverLevel();

        if (!level.dimension().equals(edit.at().dimension()) || !inReach(player, pos))
            return;

        MagnetBlocker current = areaAt(level, pos);

        if (current == null || !canEdit(player, current))
            return;

        MagnetBlocker next = current.edited(edit, ServerConfig.magnetBlockerMaxRange());

        if (level.getBlockEntity(pos) instanceof ItemCollectorBlockEntity collector)
            collector.setArea(next);
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("3").optional();

        registrar.playToServer(Key.TYPE, Key.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player))
                return;

            if (payload.open())
                sendState(player, true, true);
            else
                MagnetHandler.toggle(player, MagnetHandler.findForMenu(player, false));
        }));

        registrar.playToServer(Save.TYPE, Save.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player))
                return;

            ItemStack magnet = MagnetHandler.findForMenu(player, payload.held());
            if (!magnet.isEmpty())
                magnet.set(FoxsTweaksComponents.MAGNET.get(), payload.settings().sanitised(ServerConfig.magnetMaxRange()));
        }));

        registrar.playToServer(EditZone.TYPE, EditZone.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || MagnetHandler.findForMenu(player, payload.held()).isEmpty())
                return;

            MagnetZones zones = MagnetZones.get(player.server);
            MagnetZones.Zone z = payload.zone();

            if (payload.remove())
                zones.remove(z, player.getUUID(), player.hasPermissions(2));
            else if (!zones.add(MagnetZones.Zone.of(player.getUUID(), player.level().dimension(), z.min(), z.max(), z.everyone()).named(z.name()).numbered(z.number())))
                player.displayClientMessage(Component.translatable("foxstweaks.magnet.zones_full"), true);

            sendState(player, false, payload.held());
        }));

        registrar.playToServer(MagnetBlockerSave.TYPE, MagnetBlockerSave.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player)
                saveMagnetBlocker(player, payload.blocker());
        }));

        registrar.playToServer(MagnetarOpen.TYPE, MagnetarOpen.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (editable(context.player(), payload.pos()) != null)
                openMagnetBlocker((ServerPlayer) context.player(), payload.pos());
        }));

        registrar.playToServer(CollectorFilters.TYPE, CollectorFilters.CODEC, (payload, context) -> context.enqueueWork(() -> {
            ItemCollectorBlockEntity collector = editable(context.player(), payload.pos());
            if (collector != null)
                collector.setFilters(payload.filters());
        }));

        registrar.playToServer(CollectorXpSave.TYPE, CollectorXpSave.CODEC, (payload, context) -> context.enqueueWork(() -> {
            ItemCollectorBlockEntity collector = editable(context.player(), payload.pos());
            if (collector != null)
                collector.setXp(payload.settings());
        }));

        registrar.playToServer(CollectorXpMove.TYPE, CollectorXpMove.CODEC, (payload, context) -> context.enqueueWork(() -> {
            ItemCollectorBlockEntity collector = editable(context.player(), payload.pos());
            if (collector != null && payload.levels() > 0 && context.player().isAlive() && !context.player().isSpectator())
                collector.xp().move((ServerPlayer) context.player(), payload.store(), payload.levels());
        }));

        registrar.playToClient(CollectorXpState.TYPE, CollectorXpState.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player().level().getBlockEntity(payload.pos()) instanceof ItemCollectorBlockEntity collector)
                collector.xp().told(payload.points(), payload.full(), payload.stuck());
        }));

        registrar.playToClient(Hud.TYPE, Hud.CODEC, (payload, context) -> context.enqueueWork(() ->
                dev.watdafawx.foxstweaks.client.MagnetHud.receive(payload.state())));

        registrar.playToClient(State.TYPE, State.CODEC, (payload, context) -> context.enqueueWork(() ->
                dev.watdafawx.foxstweaks.client.MagnetClient.receive(payload)));
    }

    /** Opens the magnet's window, or only tells it what is new. {@code preferHeld}: the magnet in hand if there is one. */
    public static void sendState(ServerPlayer player, boolean open, boolean preferHeld) {
        ItemStack magnet = MagnetHandler.findForMenu(player, preferHeld);

        if (magnet.isEmpty()) {
            player.displayClientMessage(Component.translatable("foxstweaks.magnet.none"), true);
            return;
        }

        if (!player.connection.hasChannel(State.TYPE))
            return;

        boolean held = preferHeld && (magnet == player.getMainHandItem() || magnet == player.getOffhandItem());
        int ae = !ModList.get().isLoaded("ae2") ? NO_AE2
                : !MagnetAe2.linked(player, magnet) ? UNLINKED
                : MagnetAe2.online(player, magnet) ? ONLINE : OFFLINE;

        var state = new State(held, MagnetItem.settings(magnet), ae, ServerConfig.magnetMaxRange(),
                MagnetZones.get(player.server).visibleTo(player.getUUID()));
        if (!open) {
            PacketDistributor.sendToPlayer(player, state);
            return;
        }

        int locked = place(player, magnet);
        player.openMenu(new SimpleMenuProvider((id, inventory, p) -> MagnetMenu.magnet(id, inventory, locked,
                who -> who instanceof ServerPlayer now && (locked == MagnetMenu.NONE ? !MagnetHandler.findForMenu(now, held).isEmpty()
                        : now.getInventory().getItem(locked).getItem() instanceof MagnetItem)),
                Component.translatable("foxstweaks.magnet.title")), buf -> {
                    buf.writeByte(locked);
                    State.CODEC.encode(buf, state);
                });
    }

    /** Where in the inventory that very stack is. */
    private static int place(ServerPlayer player, ItemStack magnet) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++)
            if (player.getInventory().getItem(i) == magnet)
                return i;

        return MagnetMenu.NONE;
    }

    /** AE2 needs the item registered as linkable once registries are filled. */
    public static void commonSetup() {
        if (ModList.get().isLoaded("ae2"))
            MagnetAe2.register();
    }
}
