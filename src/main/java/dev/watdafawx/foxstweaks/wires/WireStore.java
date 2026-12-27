package dev.watdafawx.foxstweaks.wires;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.jetbrains.annotations.Nullable;

import com.mojang.logging.LogUtils;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.saveddata.SavedData;

/** Every {@link WireNet} of the server, saved with the overworld. Call {@link #setDirty()} after changing one. */
public final class WireStore extends SavedData {
    private static final String NAME = "foxstweaks_wires";
    private static final Factory<WireStore> FACTORY = new Factory<>(WireStore::new, WireStore::load);
    /** Colours for new networks, the ones that are easy to tell apart first. */
    private static final List<DyeColor> COLORS = List.of(DyeColor.LIGHT_BLUE, DyeColor.ORANGE, DyeColor.LIME, DyeColor.MAGENTA, DyeColor.YELLOW, DyeColor.RED,
            DyeColor.CYAN, DyeColor.PINK, DyeColor.PURPLE, DyeColor.GREEN, DyeColor.BLUE, DyeColor.WHITE);

    private final Map<UUID, WireNet> nets = new LinkedHashMap<>();
    /** The network each player used last: the one their wire items put nodes into. */
    private final Map<UUID, UUID> current = new HashMap<>();
    private final Map<UUID, Map<Integer, Status>> status = new HashMap<>();
    /** Data that could not be read. Written back as it was, so nothing is lost for good. */
    private final List<Tag> unread = new java.util.ArrayList<>();

    public static WireStore get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    public Collection<WireNet> nets() {
        return nets.values();
    }

    public @Nullable WireNet net(@Nullable UUID id) {
        return id == null ? null : nets.get(id);
    }

    /** False while saved networks could not be read: a node without a network may belong to one of those. */
    public boolean complete() {
        return unread.isEmpty();
    }

    public List<WireNet> ownedBy(UUID player) {
        return nets.values().stream().filter(n -> n.owner.equals(player)).toList();
    }

    /** The networks that have a link to that one. */
    public List<WireNet> usersOf(UUID network) {
        return nets.values().stream().filter(n -> n.links.containsKey(network)).toList();
    }

    /** A new network. An empty name becomes "Network" and a number. */
    public WireNet create(UUID owner, String ownerName, String name) {
        var taken = nets.values().stream().map(WireNet::name).collect(Collectors.toSet());
        var typed = WireNet.clean(name, WireNet.NAME_LENGTH);

        for (var i = 2; typed.isEmpty(); i++) {
            var next = Component.translatable("foxstweaks.wires.network.numbered", i).getString();
            typed = taken.contains(next) ? "" : next;
        }

        var uses = nets.values().stream().collect(Collectors.groupingBy(WireNet::color, Collectors.counting()));
        var color = COLORS.stream().min(Comparator.comparingLong(c -> uses.getOrDefault(c, 0L))).orElseThrow();
        var net = new WireNet(UUID.randomUUID(), typed, color, owner, ownerName);
        nets.put(net.id, net);
        setDirty();
        return net;
    }

    /** Forgets a network. Its nodes notice by themselves, also those that are not loaded now. */
    public void delete(WireNet net) {
        nets.remove(net.id);
        status.remove(net.id);
        current.values().removeIf(net.id::equals);
        setDirty();
    }

    /** The network that player used last, or the one that is most likely theirs. Null when they have none. */
    public @Nullable WireNet currentOf(ServerPlayer player) {
        var last = net(current.get(player.getUUID()));

        if (last != null && WireAccess.canEdit(last, player))
            return last;

        return nets.values().stream().filter(n -> n.owner.equals(player.getUUID())).findFirst()
                // Invited before they ever used a wire item: that is where they are meant to build.
                .or(() -> nets.values().stream().filter(n -> n.members.containsKey(player.getUUID())).reduce((a, b) -> b)).orElse(null);
    }

    /** The same, and a first network for a player who has none. */
    public WireNet current(ServerPlayer player) {
        var net = currentOf(player);

        if (net == null) {
            var name = player.getGameProfile().getName();
            net = create(player.getUUID(), name, Component.translatable("foxstweaks.wires.network.first", name).getString());
        }

        use(player, net);
        return net;
    }

    /** From now on that player's wire items work with this network. */
    public void use(ServerPlayer player, WireNet net) {
        if (net.id.equals(current.put(player.getUUID(), net.id)))
            return;

        setDirty();
        WireHub.refresh();
    }

    /** Changes a network's graph, and what other networks show of it. */
    public void apply(WireNet net, WireEdit edit) {
        edit.apply(net.graph);
        var changes = net.graph.takeReplaced();

        if (!changes.isEmpty())
            nets.values().stream().filter(n -> n != net).forEach(n -> n.graph.relink(net.id, changes));

        setDirty();
    }

    /** What the engine last saw, per wire id. Written by the engine, read for the chart. */
    public Map<Integer, Status> status(UUID network) {
        return status.computeIfAbsent(network, id -> new HashMap<>());
    }

    private static WireStore load(CompoundTag tag, HolderLookup.Provider registries) {
        var store = new WireStore();

        for (var saved : tag.getList("networks", Tag.TAG_COMPOUND))
            WireNet.CODEC.parse(NbtOps.INSTANCE, saved).ifSuccess(net -> store.nets.put(net.id, net)).ifError(error -> {
                LogUtils.getLogger().error("Wires: a network could not be read: {}", error.message());
                store.unread.add(saved);
            });

        var last = tag.getCompound("current");

        for (var player : last.getAllKeys())
            store.current.put(UUID.fromString(player), last.getUUID(player));

        return store;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var list = new ListTag();
        nets.values().forEach(net -> list.add(WireNet.CODEC.encodeStart(NbtOps.INSTANCE, net).getOrThrow()));
        list.addAll(unread);
        tag.put("networks", list);
        var last = new CompoundTag();
        current.forEach((player, net) -> last.putUUID(player.toString(), net));
        tag.put("current", last);
        return tag;
    }
}
