package dev.watdafawx.foxstweaks.client.dev;

import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.client.wires.WiresClient;
import dev.watdafawx.foxstweaks.client.wires.WiresScreen;
import dev.watdafawx.foxstweaks.wires.WireNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The friend in {@link WiresShot}: a second game client that joins the first one's world over the network, as its own player, is
 * invited to a network, wires something, and is taken off again. Both sides tell each other how far they are with files in
 * {@code run-wires-gui/guest}, the second one's game folder.
 */
public final class WiresGuest {
    private static final int PORT = 25733;
    private static final List<String> report = new ArrayList<>();
    private static final List<Predicate<Minecraft>> script = new ArrayList<>();
    private static int next, waited, pause;
    private static boolean asked;

    // ---- the first client

    private static Path folder(Minecraft mc) {
        return mc.gameDirectory.toPath().toAbsolutePath().normalize().resolve("guest");
    }

    /** Starts the second client with what started this one. */
    static void launch(Minecraft mc) throws IOException {
        var folder = folder(mc);
        var mods = Files.createDirectories(folder.resolve("mods"));

        for (var old : List.of("go", "1", "2", "3", "report.txt"))
            Files.deleteIfExists(folder.resolve(old));

        try (var all = Files.list(mc.gameDirectory.toPath().resolve("mods"))) {
            // Shaders are for the pictures of the first one.
            for (var mod : all.filter(p -> !p.getFileName().toString().matches("(iris|sodium).*")).toList())
                if (!Files.exists(mods.resolve(mod.getFileName())))
                    Files.copy(mod, mods.resolve(mod.getFileName()));
        }

        Files.write(folder.resolve("options.txt"), List.of("soundCategory_master:0.0", "pauseOnLostFocus:false", "onboardAccessibility:false", "renderDistance:4",
                "guiScale:2", "tutorialStep:none"));
        List<String> args = new ArrayList<>();
        ManagementFactory.getRuntimeMXBean().getInputArguments().stream().filter(a -> !a.contains("foxstweaks.wiresShot") && !a.startsWith("-Xm")).forEach(args::add);
        args.addAll(List.of("-Xmx3G", "-Dfoxstweaks.wiresGuest=true", "-cp", System.getProperty("java.class.path")));
        var program = mc.gameDirectory.toPath().toAbsolutePath().normalize().getParent().resolve("build/moddev/wiresShotRunProgramArgs.txt");
        var file = folder.resolve("args.txt");
        Files.write(file, args.stream().map(a -> '"' + a.replace("\\", "\\\\").replace("\"", "\\\"") + '"').toList());
        var java = Path.of(System.getProperty("java.home"), "bin", "java.exe");
        var process = new ProcessBuilder(java.toString(), "@" + file, "@" + program, "--username", "Friend").directory(folder.toFile())
                .redirectErrorStream(true).redirectOutput(new File(folder.toFile(), "output.txt")).start();
        Runtime.getRuntime().addShutdownHook(new Thread(process::destroyForcibly));
    }

    /** Opens the world for it. */
    static void letIn(Minecraft mc) throws IOException {
        var server = mc.getSingleplayerServer();
        // The check has no account to prove who plays.
        server.setUsesAuthentication(false);
        server.publishServer(GameType.CREATIVE, false, PORT);
        Files.createFile(folder(mc).resolve("go"));
    }

    static boolean reached(Minecraft mc, int point) {
        return Files.exists(folder(mc).resolve("" + point));
    }

    /** What it found, and its pictures put with the others. */
    static List<String> report(Minecraft mc) throws IOException {
        var shots = folder(mc).resolve("screenshots");

        if (Files.isDirectory(shots))
            try (var all = Files.list(shots)) {
                for (var shot : all.toList())
                    Files.copy(shot, mc.gameDirectory.toPath().resolve("screenshots").resolve(shot.getFileName()), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }

        return Files.readAllLines(folder(mc).resolve("report.txt"));
    }

    // ---- the second one

    public static void install() {
        NeoForge.EVENT_BUS.addListener(WiresGuest::tick);
        script();
    }

    private static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        mc.options.pauseOnLostFocus = false;

        if (!asked && mc.getOverlay() == null && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen) && Files.exists(Path.of("go"))) {
            asked = true;
            var address = "localhost:" + PORT;
            ConnectScreen.startConnecting(new TitleScreen(), mc, ServerAddress.parseString(address), new ServerData("check", address, ServerData.Type.OTHER), false, null);
        }

        if (mc.player == null || mc.level == null || next >= script.size() || pause-- > 0)
            return;

        try {
            if (script.get(next).test(mc)) {
                next++;
                waited = 0;
            } else if (++waited > 1000) {
                check("step " + next + " came to an end", false);
                done(mc);
            }
        } catch (Exception e) {
            LogUtils.getLogger().error("wires guest failed", e);
            check("no exception at step " + next + ": " + e, false);
            done(mc);
        }
    }

    private interface Action {
        void run(Minecraft mc) throws Exception;
    }

    private static void step(int ticks, Action action) {
        script.add(mc -> {
            try {
                action.run(mc);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }

            pause = ticks;
            return true;
        });
    }

    private static void check(String name, boolean ok) {
        report.add((ok ? "PASS " : "FAIL ") + name);
    }

    private static void tell(int point) throws IOException {
        Files.createFile(Path.of("" + point));
    }

    private static void done(Minecraft mc) {
        next = script.size();

        try {
            Files.write(Path.of("report.txt"), report);

            for (var point = 1; point <= 3; point++)
                if (!Files.exists(Path.of("" + point)))
                    tell(point);
        } catch (IOException e) {
            LogUtils.getLogger().error("wires guest could not report", e);
        }

        mc.stop();
    }

    private static WiresScreen screen(Minecraft mc) {
        return (WiresScreen) mc.screen;
    }

    private static void shot(String name) {
        step(4, mc -> Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), m -> {
        }));
    }

    private static void script() {
        step(60, mc -> {
        });
        step(1, mc -> {
            check("is told of no node and no network of others", WiresShot.nodes(mc).isEmpty() && WiresClient.networks().isEmpty());
            tell(1);
        });
        script.add(mc -> WiresClient.networks().stream().anyMatch(n -> n.name().equals("Factory")));
        step(20, mc -> check("knows the network once invited", WiresClient.networks().size() == 1 && !WiresClient.networks().getFirst().operator()));
        step(1, mc -> {
            check("and now has its two nodes, not the third", WiresShot.nodes(mc).size() == 2);
            PacketDistributor.sendToServer(new WireNetwork.Request(WireNetwork.Look.OPEN, Optional.empty(), 0));
        });
        script.add(mc -> mc.screen instanceof WiresScreen);
        step(10, mc -> check("the wire tool opens the network they were invited to", screen(mc).devData().info().name().equals("Factory")));
        step(3, mc -> {
            WiresShot.at(mc, screen(mc).devBox(ends(mc)[0], true));
            WiresShot.press(mc, 0, true);
        });
        step(3, mc -> WiresShot.at(mc, screen(mc).devBox(ends(mc)[1], false)));
        step(20, mc -> WiresShot.press(mc, 0, false));
        step(1, mc -> {
            check("wires two boxes", screen(mc).devData().graph().wires().size() == 2);
            WiresShot.away(mc);
        });
        shot("q4-friends-screen");
        script.add(mc -> screen(mc).devData().info().name().equals("Factory two"));
        step(1, mc -> {
            check("sees the new name at once", true);
            tell(2);
        });
        script.add(mc -> !screen(mc).devData().info().name().startsWith("Factory"));
        step(20, mc -> {
            check("is moved to a network of their own when taken off, and told why", screen(mc).devData().info().manage() && screen(mc).devNote().getString().contains("Factory two"));
        });
        shot("q5-friend-taken-off");
        step(1, mc -> {
            check("and the nodes are gone from their game", WiresShot.nodes(mc).isEmpty());
            done(mc);
        });
    }

    /** The two boxes of the network itself, the one called Miner first. */
    private static int[] ends(Minecraft mc) {
        return screen(mc).devData().graph().boxes().values().stream().filter(b -> b.remote().isEmpty())
                .sorted(java.util.Comparator.comparing(b -> !b.name().equals("Miner"))).mapToInt(b -> b.id()).toArray();
    }

    private WiresGuest() {
    }
}
