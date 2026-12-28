package dev.watdafawx.foxstweaks.wires.me;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import org.jetbrains.annotations.Nullable;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.WireHand;
import dev.watdafawx.foxstweaks.wires.WireManage;
import dev.watdafawx.foxstweaks.wires.WireNet;
import dev.watdafawx.foxstweaks.wires.WireNetwork;
import dev.watdafawx.foxstweaks.wires.WireStore;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Wire Nodes and upgrades that players asked for and the ME network still crafts. An order holds no items: what is crafted lies in the ME
 * storage, and only in the moment it is used it is taken out, by the same code that takes it when it was there from the start. So an order
 * can be dropped at any time, and then the item simply stays in the storage.
 */
public final class WireOrders extends SavedData {
    private static final Factory<WireOrders> FACTORY = new Factory<>(WireOrders::new, WireOrders::load);
    private static final int EVERY = 5, MOST = 64;
    /** In calls. How long a finished item may take to show up, and how long the player's link to come up after they joined. */
    private static final int GRACE = 40;
    /** How long an order waits for a free crafting CPU, and how often it looks. */
    private static final int QUEUE = 20 * 60 * 5, RETRY = 40;

    /**
     * What it is for.
     *
     * @param pos  the block a node goes on; empty for an upgrade
     * @param wire the wire an upgrade goes on, -1: the whole network
     */
    public record Goal(Optional<GlobalPos> pos, Direction face, int wire, Tier tier) {
        static final Codec<Goal> CODEC = RecordCodecBuilder.create(i -> i.group(
                GlobalPos.CODEC.optionalFieldOf("pos").forGetter(Goal::pos),
                Direction.CODEC.optionalFieldOf("face", Direction.UP).forGetter(Goal::face),
                Codec.INT.optionalFieldOf("wire", -1).forGetter(Goal::wire),
                Tier.CODEC.optionalFieldOf("tier", Tier.BASIC).forGetter(Goal::tier))
                .apply(i, Goal::new));

        public static Goal node(GlobalPos pos, Direction face) {
            return new Goal(Optional.of(pos), face, -1, Tier.BASIC);
        }

        public static Goal upgrade(int wire, Tier tier) {
            return new Goal(Optional.empty(), Direction.UP, wire, tier);
        }

        private boolean samePlace(Goal other) {
            return pos.equals(other.pos) && wire == other.wire;
        }
    }

    /** The links a node was ordered for. Forgotten when the player logs out. */
    public record Then(List<Link> links) {
        public static final Then NOTHING = new Then(List.of());

        /**
         * @param other its other end, which may still be waiting for a node too
         * @param sends the ordered node feeds the other one
         */
        public record Link(GlobalPos other, Direction face, boolean sends, Optional<Kind> kind) {
        }

        private Then and(Then more) {
            return new Then(Stream.concat(links.stream(), more.links.stream()).distinct().toList());
        }
    }

    private enum Phase {
        CRAFTING, QUEUED, READY
    }

    private static final class Order {
        static final Codec<Order> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.STRING_CODEC.fieldOf("player").forGetter(o -> o.player),
                GlobalPos.CODEC.fieldOf("link").forGetter(o -> o.link),
                BuiltInRegistries.ITEM.byNameCodec().fieldOf("item").forGetter(o -> o.item),
                Codec.INT.fieldOf("count").forGetter(o -> o.count),
                UUIDUtil.STRING_CODEC.fieldOf("network").forGetter(o -> o.net),
                Goal.CODEC.fieldOf("goal").forGetter(o -> o.goal),
                UUIDUtil.STRING_CODEC.optionalFieldOf("job").forGetter(o -> Optional.ofNullable(o.job)))
                .apply(i, (player, link, item, count, net, goal, job) -> new Order(player, link, item, count, net, goal, Then.NOTHING, job.orElse(null))));

        final UUID player, net;
        final GlobalPos link;
        final Item item;
        final int count;
        final Goal goal;
        Then then;
        @Nullable UUID job;
        Phase phase = Phase.CRAFTING;
        @Nullable MeCraft craft;
        int since, waited;
        boolean started;

        Order(UUID player, GlobalPos link, Item item, int count, UUID net, Goal goal, Then then, @Nullable UUID job) {
            this.player = player;
            this.link = link;
            this.item = item;
            this.count = count;
            this.net = net;
            this.goal = goal;
            this.then = then;
            this.job = job;
            started = job != null;
        }

        Component name() {
            return new ItemStack(item).getHoverName();
        }
    }

    private final List<Order> orders = new ArrayList<>();

    /** Only with AE2: without it the saved orders are not even read, and are there when it is back. */
    static WireOrders get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, "foxstweaks_wire_orders");
    }

    public static void init() {
        if (!MeLink.AE2)
            return;

        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> {
            if (event.getServer().getTickCount() % EVERY == 0)
                get(event.getServer()).tick(event.getServer());
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player)
                get(player.server).left(player.getUUID());
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> get(event.getServer()).orders.forEach(WireOrders::drop));
    }

    // ---- asking

    /**
     * Orders what a player lacks for something they may do. Everything else about it was asked before.
     *
     * @param items which would do, best first
     * @param lacks what to say when nothing of it can be crafted
     * @return what to tell the player: that it is being crafted, or why not
     */
    public static Component ask(ServerPlayer player, List<Item> items, int count, WireNet net, Goal goal, Then then, Component lacks) {
        var link = MeLink.find(player);

        if (link == null)
            return lacks;

        if (link.store() == null)
            return Component.empty().append(lacks).append(" ").append(link.why());

        if (!ServerConfig.WIRES_AUTOCRAFT.get())
            return lacks;

        var item = items.stream().filter(link.store()::craftable).findFirst().orElse(null);

        if (item == null)
            return Component.empty().append(lacks).append(" ").append(MeLink.text("no_pattern"));

        var all = get(player.server);
        var mine = all.orders.stream().filter(o -> o.player.equals(player.getUUID())).toList();
        var same = mine.stream().filter(o -> o.net.equals(net.id) && o.goal.samePlace(goal)).findFirst().orElse(null);

        // One node serves every link that was meant to end there.
        if (same != null && same.goal.tier() == goal.tier()) {
            same.then = same.then.and(then);
            return MeLink.text("already", same.name());
        }

        if (same == null && mine.size() >= MOST)
            return MeLink.text("too_many");

        var order = new Order(player.getUUID(), MeLink.link(player), item, count, net.id, goal, then, null);
        order.craft = link.store().craft(item, count);
        var state = order.craft.tick();

        if (state.failed() && state != MeCraft.State.CPU_BUSY)
            return fails(order, state);

        if (same != null)
            all.remove(same);

        all.orders.add(order);

        if (state == MeCraft.State.CPU_BUSY) {
            all.queue(order, player.server.getTickCount());
            return MeLink.text("queued", order.name());
        }

        return MeLink.text(count == 1 ? "crafting" : "crafting_some", order.name(), count);
    }

    /** The player no longer wants it. A running job goes on and ends in the storage. Returns what was ordered, or null. */
    public static @Nullable Component cancel(ServerPlayer player, UUID net, Goal goal) {
        if (!MeLink.AE2)
            return null;

        var all = get(player.server);
        var same = all.orders.stream().filter(o -> o.player.equals(player.getUUID()) && (net == null || o.net.equals(net)) && o.goal.samePlace(goal)).findFirst().orElse(null);

        if (same == null)
            return null;

        all.remove(same);
        return same.name();
    }

    /** How many orders a player has, for the dev checks. */
    public static int count(ServerPlayer player) {
        return (int) get(player.server).orders.stream().filter(o -> o.player.equals(player.getUUID())).count();
    }

    // ---- each step

    private static void drop(Order order) {
        if (order.craft != null)
            order.craft.drop();
    }

    private void remove(Order order) {
        drop(order);
        orders.remove(order);
        setDirty();
    }

    /** What was not started yet is off: nobody is there to be told. The rest is placed when they are back. */
    private void left(UUID player) {
        for (var order : List.copyOf(orders))
            if (order.player.equals(player)) {
                if (order.started)
                    order.then = Then.NOTHING;
                else
                    remove(order);
            }
    }

    private void tick(MinecraftServer server) {
        for (var order : List.copyOf(orders)) {
            var player = server.getPlayerList().getPlayer(order.player);

            // AE2 needs nobody for its job, and what is done with the item is up to the player.
            if (player == null || !player.isAlive() || player.tickCount < 40)
                continue;

            try {
                step(order, player, server.getTickCount());
            } catch (RuntimeException e) {
                LogUtils.getLogger().error("Wires: an order for {} failed, what was crafted is in the ME storage", order.name().getString(), e);
                remove(order);
            }
        }
    }

    private void step(Order order, ServerPlayer player, int now) {
        switch (order.phase) {
            case CRAFTING -> {
                if (order.craft == null)
                    order.craft = MeLink.resume(player.server, order.link, order.item, order.count, order.job);

                var state = order.craft.tick();

                if (state == MeCraft.State.RUNNING && !order.started) {
                    order.started = true;
                    order.job = order.craft.job();
                    setDirty();
                } else if (state == MeCraft.State.DONE) {
                    order.phase = Phase.READY;
                    order.waited = 0;
                    step(order, player, now);
                } else if (state == MeCraft.State.CPU_BUSY) {
                    if (order.since == 0)
                        WireNetwork.tell(player, MeLink.text("queued", order.name()));

                    queue(order, now);
                } else if (state.failed()) {
                    end(order, player, fails(order, state));
                }
            }
            case QUEUED -> {
                if (now - order.since > QUEUE) {
                    end(order, player, MeLink.text("queue_over", order.name()));
                } else if ((now - order.since) % RETRY < EVERY) {
                    var store = MeLink.at(player, order.link).store();

                    if (store == null)
                        return;

                    // Someone else's may have come out with some to spare: a pattern often makes several.
                    var result = deliver(order, player);

                    if (result.retry) {
                        order.craft = store.craft(order.item, order.count);
                        order.phase = Phase.CRAFTING;
                    } else {
                        end(order, player, result.refused);
                    }
                }
            }
            case READY -> {
                var result = deliver(order, player);

                // The storage may not show it yet, or the network is only just loading.
                if (result.retry && ++order.waited <= GRACE)
                    return;

                if (result.refused == null)
                    end(order, player, null);
                else
                    end(order, player, Component.empty().append(result.refused).append(" ").append(MeLink.text("in_storage", order.name())));
            }
        }
    }

    /**
     * How using a crafted item went.
     *
     * @param refused why not, or null when it is done and the player was told
     * @param retry   the item or the network was not there: that may change
     */
    public record Result(@Nullable Component refused, boolean retry) {
        public static final Result DONE = new Result(null, false);

        public static Result no(Component why) {
            return new Result(why, false);
        }

        public static Result notThere() {
            return new Result(MeLink.text("not_there"), true);
        }
    }

    private static Result deliver(Order order, ServerPlayer player) {
        var net = WireStore.get(player.server).net(order.net);

        if (net == null)
            return Result.no(Component.translatable("foxstweaks.wires.gone"));

        var found = MeLink.at(player, order.link);

        if (found.store() == null)
            return new Result(found.why(), true);

        return order.goal.pos().isPresent() ? WireHand.deliver(player, found.store(), order.goal.pos().get(), order.goal.face(), net, order.then)
                : WireManage.deliver(player, net, order.goal);
    }

    private void queue(Order order, int now) {
        drop(order);
        order.craft = null;
        order.phase = Phase.QUEUED;

        if (order.since == 0)
            order.since = Math.max(1, now);
    }

    private void end(Order order, ServerPlayer player, @Nullable Component text) {
        remove(order);

        if (text != null)
            WireNetwork.tell(player, text);
    }

    private static Component fails(Order order, MeCraft.State state) {
        var name = order.name();
        return switch (state) {
            case NO_PATTERN -> MeLink.text("fail.no_pattern", name);
            case MISSING -> order.craft.missing() == null ? MeLink.text("fail.missing", name) : MeLink.text("fail.missing_what", name, order.craft.missing());
            case NO_CPU -> MeLink.text("fail.no_cpu", name);
            case OFFLINE -> MeLink.text("fail.offline", name);
            default -> MeLink.text("fail.cancelled", name);
        };
    }

    // ---- saved: only what AE2 is crafting now

    private static WireOrders load(CompoundTag tag, HolderLookup.Provider registries) {
        var all = new WireOrders();

        for (var row : tag.getList("orders", Tag.TAG_COMPOUND))
            Order.CODEC.parse(NbtOps.INSTANCE, row).ifSuccess(all.orders::add)
                    .ifError(e -> LogUtils.getLogger().warn("Wires: an order could not be read, what was crafted is in the ME storage: {}", e.message()));

        return all;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.put("orders", Order.CODEC.listOf().encodeStart(NbtOps.INSTANCE, orders.stream().filter(o -> o.job != null).toList()).getOrThrow());
        return tag;
    }
}
