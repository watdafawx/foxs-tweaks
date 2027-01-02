package dev.watdafawx.foxstweaks.client.dev;

import dev.watdafawx.foxstweaks.wires.Kind;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;

/**
 * The screens tools/live.ps1 can open, each with sample data. Add a line to {@link #all}, save, and {@code live.ps1 -Open <name>} shows it: the
 * list is read anew every time, so it needs no restart. How to go from a new design to a shipped screen: docs/agents/live-reload.md.
 */
final class LiveScreens {
    /**
     * @param needs   mods without which it cannot open
     * @param fixture puts what the screen shows into the world, on the server; runs again whenever the screen is opened by name
     * @param screen  a screen of the client alone, or null
     * @param served  has the server open it, for screens that are opened by a packet or a menu; or null
     */
    record Entry(String name, String about, List<String> needs, @Nullable Consumer<ServerPlayer> fixture, @Nullable Supplier<Screen> screen,
            @Nullable Consumer<ServerPlayer> served) {
        List<String> missing() {
            return needs.stream().filter(mod -> !ModList.get().isLoaded(mod)).toList();
        }
    }

    private LiveScreens() {
    }

    /** Keep types of optional mods inside the lambdas: they are only run when {@code needs} are there. */
    static List<Entry> all() {
        return List.of(
                mock("example", "how a new design starts: a real screen with made-up data", () -> new ExampleMock(ExampleMock.sample(), m -> {
                })),
                mock("example-empty", "the same with nothing in it", () -> new ExampleMock(ExampleMock.empty(), m -> {
                })),
                served("magnet", "the Item Magnet", List.of("curios", "ae2"), MagnetLive::magnet, p -> MagnetNetwork.sendState(p, true, false)),
                served("magnetar", "the Magnetar", List.of("curios", "ae2"), MagnetLive::magnetar, MagnetLive::openMagnetar),
                served("wires", "the wiring chart", List.of(), WiresLive::base, WiresLive::open),
                wire("item", Kind.ITEM), wire("fluid", Kind.FLUID), wire("power", Kind.ENERGY), wire("chemical", Kind.CHEMICAL), wire("source", Kind.SOURCE),
                wire("redstone", Kind.REDSTONE), wire("soul", Kind.SOUL),
                sides("wires-sides", 0, null, false), sides("wires-sides-picked", 0, net.minecraft.core.Direction.UP, false),
                sides("wires-sides-alone", 0, null, true),
                sides("wires-sides-me", 0, null, false),
                served("wires-slots", "the window of an item wire with the slot panel of its target", List.of(), WiresLive::base, WiresLive::slots));
    }

    private static Entry sides(String name, int end, net.minecraft.core.Direction face, boolean alone) {
        var me = name.endsWith("-me");
        return served(name, "the block of an end of a wire, for picking its side", List.of(), WiresLive::base, p -> WiresLive.sides(p, end, face, alone, me));
    }

    private static Entry wire(String name, Kind kind) {
        return served("wires-" + name, "the wiring chart with the panel of a " + name + " wire", List.of(), WiresLive::base, p -> WiresLive.panel(p, kind));
    }

    /** A screen that gets all it shows through its constructor. */
    private static Entry mock(String name, String about, Supplier<Screen> screen) {
        return new Entry(name, about, List.of(), null, screen, null);
    }

    /** A finished screen, opened the way the game does. */
    private static Entry served(String name, String about, List<String> needs, Consumer<ServerPlayer> fixture, Consumer<ServerPlayer> open) {
        return new Entry(name, about, needs, fixture, null, open);
    }
}
