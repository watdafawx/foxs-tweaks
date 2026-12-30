package dev.watdafawx.foxstweaks.crafttime;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Consumer;

import appeng.api.networking.GridServices;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.security.IActionHost;
import appeng.api.stacks.AEKey;
import appeng.menu.AEBaseMenu;
import appeng.menu.me.crafting.CraftConfirmMenu;
import appeng.menu.me.crafting.CraftingCPUMenu;
import appeng.menu.me.crafting.CraftingStatusMenu;
import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.crafttime.Report.Click;
import dev.watdafawx.foxstweaks.crafttime.Report.Line;
import dev.watdafawx.foxstweaks.crafttime.Report.Spots;
import dev.watdafawx.foxstweaks.crafttime.Report.State;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Times, reasons and places for AE2's autocrafting. No mixins: a grid service watches, screen events show. Design and why:
 * docs/agents/crafting-times.md. Only loaded with AE2.
 */
public final class CraftTimes {
    /** Ticks between two reports to an open screen, and between two refreshes of the outlines. */
    private static final int REPORT = 10, REFRESH = 20;
    /** Ticks the outlines stay. */
    private static final int SHOWN = 20 * 60;

    /** AdvancedAE's screen of its own computer, a copy of AE2's status. */
    private static final String QUANTUM = "net.pedroksl.advanced_ae.gui.quantumcomputer.QuantumComputerMenu";

    /** What a player has outlined. Without a CPU it came from a plan. */
    private record Watch(GridTimes grid, @Nullable ICraftingCPU cpu, Click click, int until) {
    }

    /** What an open screen was told last: a plan hardly changes. */
    private static final Map<AbstractContainerMenu, Report> TOLD = new WeakHashMap<>();
    private static final Map<AbstractContainerMenu, Hints.Cpus> TOLD_CPUS = new WeakHashMap<>();
    private static final Map<UUID, Watch> WATCHES = new HashMap<>();
    /** Where a kind of menu keeps its CPU or its network: the addons add their own fields to AE2's menus. */
    private static final Map<Class<?>, Map<Class<?>, List<Field>>> FIELDS = new HashMap<>();
    /** The client's side of the packets it gets. */
    private static Consumer<Report> onReport = r -> {
    };
    private static Consumer<Spots> onSpots = s -> {
    };
    private static Consumer<Hints.Cpus> onCpus = c -> {
    };
    private static Consumer<Hints.Known> onKnown = k -> {
    };

    private CraftTimes() {
    }

    public static void init(IEventBus modBus) {
        modBus.addListener((FMLCommonSetupEvent e) -> e.enqueueWork(() -> Guard.run(Guard.Part.LEARN, () -> GridServices.register(GridTimes.class, GridTimes.class))));
        modBus.addListener(CraftTimes::register);
        NeoForge.EVENT_BUS.addListener((PlayerTickEvent.Post e) -> {
            if (e.getEntity() instanceof ServerPlayer player)
                tick(player);
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e) -> WATCHES.remove(e.getEntity().getUUID()));
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> WATCHES.clear());
    }

    public static void client(Consumer<Report> report, Consumer<Spots> spots) {
        onReport = report;
        onSpots = spots;
    }

    public static void clientHints(Consumer<Hints.Cpus> cpus, Consumer<Hints.Known> known) {
        onCpus = cpus;
        onKnown = known;
    }

    private static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();
        registrar.playToClient(Report.TYPE, Report.CODEC, (payload, context) -> onReport.accept(payload));
        registrar.playToClient(Spots.TYPE, Spots.CODEC, (payload, context) -> onSpots.accept(payload));
        registrar.playToClient(Hints.Cpus.TYPE, Hints.Cpus.CODEC, (payload, context) -> onCpus.accept(payload));
        registrar.playToClient(Hints.Known.TYPE, Hints.Known.CODEC, (payload, context) -> onKnown.accept(payload));
        registrar.playToServer(Hints.Ask.TYPE, Hints.Ask.CODEC, (payload, context) -> {
            if (context.player() instanceof ServerPlayer player)
                Guard.run(Guard.Part.HINTS, () -> answer(player, payload));
        });
        registrar.playToServer(Click.TYPE, Click.CODEC, (payload, context) -> {
            if (context.player() instanceof ServerPlayer player)
                Guard.run(Guard.Part.SPOTS, () -> click(player, payload));
        });
    }

    private static void tick(ServerPlayer player) {
        var turn = player.tickCount;
        var menu = player.containerMenu;

        if (turn % REPORT == 0 && (menu instanceof AEBaseMenu || EcoStatus.panel(menu) != null) && Config.CRAFTING_TIMES.get() && player.connection.hasChannel(Report.TYPE))
            Guard.run(Guard.Part.REPORT, () -> {
                var report = report(player, menu);

                if (report != null && !report.equals(TOLD.put(menu, report)))
                    PacketDistributor.sendToPlayer(player, report);
            });

        if (turn % REPORT == 0 && Config.CRAFTING_TIMES.get() && player.connection.hasChannel(Hints.Cpus.TYPE))
            Guard.run(Guard.Part.CPUS, () -> {
                var serials = serials(menu);
                var times = serials.isEmpty() ? null : times(menu);

                if (times == null)
                    return;

                var cpus = new Hints.Cpus(menu.containerId, times.cpus(player.server, serials));
                if (!cpus.equals(TOLD_CPUS.put(menu, cpus)))
                    PacketDistributor.sendToPlayer(player, cpus);
            });

        if (turn % REFRESH == 0 && WATCHES.get(player.getUUID()) instanceof Watch watch)
            Guard.run(Guard.Part.SPOTS, () -> {
                if (player.server.getTickCount() < watch.until && Config.CRAFTING_TIMES.get())
                    show(player, watch, false);
                else
                    hide(player);
            });
    }

    // ---- what is on the player's screen

    private static @Nullable Report report(ServerPlayer player, AbstractContainerMenu menu) {
        if (menu instanceof CraftConfirmMenu confirm) {
            var plan = plan(confirm);
            var times = times(menu);
            return plan == null || times == null ? null : times.report(player.server, menu.containerId, plan, find(confirm, AEKey.class));
        }

        if (!(menu instanceof CraftingCPUMenu) && EcoStatus.panel(menu) == null)
            return null;

        var cpu = cpu(menu);
        var times = times(menu);
        var report = cpu == null || times == null ? null : times.report(player.server, menu.containerId, cpu);
        // Nothing going on is news too: the panel goes.
        return report != null ? report : new Report(menu.containerId, false, false, -1, 0, 0, 0, List.of());
    }

    /** What has to be made for it. AE2 sends the same list to the screen. */
    private static @Nullable Map<AEKey, Long> plan(CraftConfirmMenu menu) {
        if (menu.getPlan() == null)
            return null;

        var made = new LinkedHashMap<AEKey, Long>();
        for (var entry : menu.getPlan().getEntries())
            if (entry.getCraftAmount() > 0)
                made.merge(entry.getWhat(), entry.getCraftAmount(), Long::sum);

        return made;
    }

    private static @Nullable ICraftingCPU cpu(AbstractContainerMenu menu) {
        if (EcoStatus.panel(menu) instanceof Object panel)
            return EcoStatus.cpu(panel);

        return menu instanceof CraftingCPUMenu ae ? find(ae, ICraftingCPU.class) : null;
    }

    /** The CPUs in the list at the left of the status, with the numbers they have there. Empty for a screen without such a list. */
    @SuppressWarnings("unchecked")
    private static Map<ICraftingCPU, Integer> serials(AbstractContainerMenu menu) {
        if (EcoStatus.panel(menu) instanceof Object panel)
            return EcoStatus.cpus(panel);

        return menu instanceof CraftingStatusMenu || menu.getClass().getName().equals(QUANTUM) ? (Map<ICraftingCPU, Integer>) EcoStatus.get(menu, "cpuSerialMap") : Map.of();
    }

    private static void answer(ServerPlayer player, Hints.Ask ask) {
        var menu = player.containerMenu;

        if (!Config.CRAFTING_TIMES.get() || menu.containerId != ask.menu() || !(menu instanceof AEBaseMenu) || !menu.stillValid(player) || !player.connection.hasChannel(Hints.Known.TYPE))
            return;
        if (times(menu) instanceof GridTimes times)
            PacketDistributor.sendToPlayer(player, new Hints.Known(menu.containerId, ask.keys().stream().map(key -> times.known(player.server, key)).toList()));
    }

    private static @Nullable GridTimes times(AbstractContainerMenu any) {
        if (!(any instanceof AEBaseMenu menu)) {
            var grid = EcoStatus.panel(any) instanceof Object panel ? EcoStatus.grid(panel) : null;
            return grid == null ? null : grid.getService(GridTimes.class);
        }

        var grid = menu.getTarget() instanceof IActionHost host && host.getActionableNode() != null ? host.getActionableNode().getGrid() : null;

        if (grid == null)
            grid = find(menu, IGrid.class);

        return grid == null ? null : grid.getService(GridTimes.class);
    }

    /** The first field of that type that has something in it, the menu's own class first. */
    private static <T> @Nullable T find(AEBaseMenu menu, Class<T> type) {
        var fields = FIELDS.computeIfAbsent(menu.getClass(), c -> new HashMap<>()).computeIfAbsent(type, t -> {
            var found = new ArrayList<Field>();

            for (Class<?> c = menu.getClass(); c != null && c != AEBaseMenu.class; c = c.getSuperclass())
                for (var field : c.getDeclaredFields())
                    if (type.isAssignableFrom(field.getType()) && !Modifier.isStatic(field.getModifiers()) && field.trySetAccessible())
                        found.add(field);

            return found;
        });

        try {
            for (var field : fields)
                if (field.get(menu) != null)
                    return type.cast(field.get(menu));
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }

        return null;
    }

    // ---- clicks

    private static void click(ServerPlayer player, Click click) {
        if (click.what() == Click.What.HIDE) {
            hide(player);
            return;
        }

        var menu = player.containerMenu;
        if (!Config.CRAFTING_TIMES.get() || menu.containerId != click.menu() || !menu.stillValid(player)
                || !(menu instanceof CraftConfirmMenu) && !(menu instanceof CraftingCPUMenu) && EcoStatus.panel(menu) == null)
            return;

        var times = times(menu);
        if (times == null)
            return;

        if (click.what() == Click.What.FORGET) {
            click.key().ifPresent(key -> times.forget(player.server, key));
            return;
        }

        var cpu = cpu(menu);
        var watch = new Watch(times, cpu, click, player.server.getTickCount() + SHOWN);
        WATCHES.put(player.getUUID(), watch);
        show(player, watch, true);
    }

    private static void hide(ServerPlayer player) {
        if (WATCHES.remove(player.getUUID()) != null && player.connection.hasChannel(Spots.TYPE))
            PacketDistributor.sendToPlayer(player, new Spots(false, List.of()));
    }

    private static void show(ServerPlayer player, Watch watch, boolean fresh) {
        var report = watch.cpu == null ? null : watch.grid.report(player.server, 0, watch.cpu);
        var lines = report == null ? List.<Line>of() : report.lines();
        var key = watch.click.key().orElse(null);

        // The providers of one item stay shown after it is done, as those of a plan do.
        if (key != null && lines.stream().noneMatch(l -> l.what().equals(key)))
            lines = List.of(new Line(key, 0, -1, State.PLANNED, Optional.empty(), 0, 0, 0));

        var spots = watch.grid.spots(lines, line -> switch (watch.click.what()) {
            case SHOW -> line.what().equals(key);
            case SHOW_WORKING -> line.state() == State.WORKING || line.state() == State.SLOW;
            case SHOW_STUCK -> line.state().stuck() || line.state() == State.BUSY;
            default -> false;
        });

        if (player.connection.hasChannel(Spots.TYPE))
            PacketDistributor.sendToPlayer(player, new Spots(fresh, spots));
        // All done: nothing left to show.
        if (spots.isEmpty())
            WATCHES.remove(player.getUUID());
    }
}
