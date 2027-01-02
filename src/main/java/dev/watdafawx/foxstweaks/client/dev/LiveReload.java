package dev.watdafawx.foxstweaks.client.dev;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import com.google.gson.JsonParser;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.GameRules;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.event.ToastAddEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * The game's side of tools/live.ps1. The program on the other PC ({@code tools/live/Live.java}) compiles, swaps the classes in as a debugger and
 * says over a loopback socket what to do next: write files, reload textures and texts, lay the screen out again or open one of
 * {@link LiveScreens}. Each of those ends in a picture. A screen that throws while it is laid out or drawn is replaced by what it threw, and
 * the game goes on. In a flat world, muted, and never paused because another window has the focus.
 */
public final class LiveReload {
    private static final Logger LOG = LogUtils.getLogger();
    /** Between laying out and the picture. Ticks: hover and fades settle. Frames: after a swap the game catches up on ticks before it draws again. */
    private static final int TICKS = 3, FRAMES = 2;
    /** Ticks for what a fixture put into the world to reach the client, for the world to be drawn at the start, and until a screen must be open. */
    private static final int ARRIVES = 10, SETTLES = 60, OPENS = 100;

    private record Request(String command, String argument, Map<String, byte[]> files, CompletableFuture<Reply> reply) {
        void done(boolean ok, String text) {
            reply.complete(new Reply(ok, text, new byte[0]));
        }
    }

    private record Reply(boolean ok, String text, byte[] picture) {
    }

    private static final Queue<Request> REQUESTS = new ConcurrentLinkedQueue<>();
    private static boolean worldRequested;
    private static int settle = SETTLES;
    /** The entry of {@link LiveScreens} that was opened last. */
    private static String current = "";
    /** Whose picture is due, and how long it has been. */
    private static @Nullable Request showing;
    private static int ticks, frames;
    /** Opens the screen once the fixture's work has arrived. */
    private static @Nullable Runnable opener;
    private static int openIn;

    private LiveReload() {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> tick(Minecraft.getInstance()));
        NeoForge.EVENT_BUS.addListener((RenderFrameEvent.Pre e) -> next(Minecraft.getInstance()));
        NeoForge.EVENT_BUS.addListener((RenderFrameEvent.Post e) -> frame(Minecraft.getInstance()));
        NeoForge.EVENT_BUS.addListener((ToastAddEvent e) -> e.setCanceled(true));
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, LiveReload::draw);
        LiveMixins.install();
    }

    // ---- the socket ----

    private static void listen() {
        int port = Integer.getInteger("foxstweaks.live");
        Thread.ofPlatform().daemon().name("Live reload").start(() -> {
            // By number: "loopback" is the IPv6 one here, and the tunnel ends at this.
            try (var server = new ServerSocket(port, 1, InetAddress.getByName("127.0.0.1"))) {
                LOG.info("Live reload: ready");
                while (true)
                    try (var socket = server.accept()) {
                        socket.setTcpNoDelay(true);
                        talk(new DataInputStream(new java.io.BufferedInputStream(socket.getInputStream())),
                                new DataOutputStream(new java.io.BufferedOutputStream(socket.getOutputStream(), 1 << 16)));
                    } catch (IOException e) {
                        LOG.info("Live reload: connection closed ({})", e.toString());
                    }
            } catch (IOException e) {
                LOG.error("Live reload", e);
            }
        });
    }

    private static void talk(DataInputStream in, DataOutputStream out) throws IOException {
        while (true) {
            String command = in.readUTF(), argument = in.readUTF();
            Map<String, byte[]> files = new LinkedHashMap<>();
            for (int n = in.readInt(); n > 0; n--) {
                String path = in.readUTF();
                int length = in.readInt();
                files.put(path, length < 0 ? null : in.readNBytes(length));
            }
            var request = new Request(command, argument, files, new CompletableFuture<>());
            REQUESTS.add(request);
            Reply reply = request.reply().join();
            byte[] text = reply.text().getBytes(StandardCharsets.UTF_8);
            out.writeBoolean(reply.ok());
            out.writeInt(text.length);
            out.write(text);
            out.writeInt(reply.picture().length);
            out.write(reply.picture());
            out.flush();
        }
    }

    // ---- on the client's thread ----

    private static void tick(Minecraft mc) {
        mc.options.pauseOnLostFocus = false;
        mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);

        if (!worldRequested && mc.getOverlay() == null && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            worldRequested = true;
            mc.getWindow().setWindowed(1920, 1080);
            // A swap goes through the whole heap: the less world, the sooner.
            mc.options.renderDistance().set(6);
            DevWorld.create(mc, "foxstweaks-live");
        }

        var server = mc.getSingleplayerServer();
        if (mc.player == null || server == null || mc.getOverlay() != null)
            return;

        if (settle > 0) {
            if (--settle == 0) {
                // The same light in every picture, and no chat.
                server.execute(() -> {
                    server.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
                    server.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
                    server.getGameRules().getRule(GameRules.RULE_ANNOUNCE_ADVANCEMENTS).set(false, server);
                });
                listen();
            }
            return;
        }

        ticks++;
        if (opener != null && --openIn <= 0) {
            var open = opener;
            opener = null;
            guard("opened", open);
        }
        if (showing != null) {
            if (ticks > OPENS && opener == null && nothing(mc)) {
                showing.done(false, "nothing opened within " + OPENS / 20 + " s of \"" + current + "\"");
                showing = null;
            }
        }
    }

    /** Every frame, not every tick: half a tick less to wait. */
    private static void next(Minecraft mc) {
        if (settle > 0 || showing != null || mc.player == null || mc.getSingleplayerServer() == null || mc.getOverlay() != null)
            return;

        Request request = REQUESTS.poll();
        if (request == null)
            return;

        try {
            handle(mc, request);
        } catch (Exception | LinkageError e) {
            LOG.error("Live reload: {}", request.command(), e);
            request.done(false, said(e));
        }
    }

    private static void handle(Minecraft mc, Request request) throws IOException {
        String[] words = request.command().split(" ");
        switch (words[0]) {
            case "hello" -> request.done(true, current);
            case "list" -> request.done(true, LiveScreens.all().stream().map(e -> "%-16s %s%s".formatted(e.name(), e.about(),
                    e.missing().isEmpty() ? "" : " (not here: needs " + String.join(", ", e.missing()) + ")")).collect(Collectors.joining("\n")));
            // Nothing of the old screen may run once its class has fields that it never filled.
            case "classes" -> {
                write(mc, request.files());
                if (request.argument().equals("blank"))
                    blank(mc, "");
                request.done(true, "");
            }
            // What the class itself does only once: see LiveAgain.
            case "values", "listeners", "subscribe" -> request.done(true, LiveAgain.run(words, request.argument()));
            case "mixin" -> {
                String did = LiveMixins.apply(request.argument(), request.files().values().iterator().next());
                if (!did.startsWith("restart "))
                    write(mc, request.files());
                request.done(true, did);
            }
            case "assets" -> assets(mc, request);
            case "layout" -> {
                showing = request;
                ticks = frames = 0;
                if (nothing(mc))
                    open(mc, current, false);
                else
                    guard("laid out", () -> mc.screen.resize(mc, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight()));
            }
            // A new screen object; "open" also puts the sample data into the world again.
            case "reopen", "open" -> {
                showing = request;
                ticks = frames = 0;
                open(mc, request.argument().isEmpty() ? current : request.argument(), request.command().equals("open"));
            }
            default -> request.done(false, "unknown: " + request.command());
        }
    }

    private static void open(Minecraft mc, String name, boolean furnish) {
        var entry = LiveScreens.all().stream().filter(e -> e.name().equals(name)).findFirst().orElse(null);
        String wrong = entry == null ? "no screen named \"" + name + "\" in LiveScreens, there are: "
                + LiveScreens.all().stream().map(LiveScreens.Entry::name).collect(Collectors.joining(", "))
                : entry.missing().isEmpty() ? null : "\"" + name + "\" needs these mods, which this run folder does not have: " + String.join(", ", entry.missing());
        if (wrong != null) {
            showing.done(false, wrong);
            showing = null;
            return;
        }

        current = name;
        blank(mc, "");
        var server = mc.getSingleplayerServer();
        boolean fixture = furnish && entry.fixture() != null;
        if (fixture)
            serve(mc, entry.fixture(), "sample data");
        openIn = fixture ? ARRIVES : 0;
        opener = () -> {
            // Under the pointer things would light up and explain themselves.
            TagBusCheck.mouseTo(mc, 1, 1);
            if (entry.screen() != null)
                mc.setScreen(entry.screen().get());
            else
                serve(mc, entry.served(), "opening");
        };
        if (!fixture) {
            var open = opener;
            opener = null;
            guard("opened", open);
        }
    }

    /** On the server's thread. */
    private static void serve(Minecraft mc, java.util.function.Consumer<ServerPlayer> what, String name) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> {
            try {
                what.accept(server.getPlayerList().getPlayer(mc.player.getUUID()));
            } catch (Throwable t) {
                mc.execute(() -> failed(name, t));
            }
        });
    }

    private static boolean nothing(Minecraft mc) {
        return mc.screen == null || mc.screen instanceof Blank;
    }

    private static void blank(Minecraft mc, String text) {
        if (mc.player.containerMenu != mc.player.inventoryMenu)
            mc.player.closeContainer();
        mc.setScreen(new Blank(text));
    }

    private static void guard(String what, Runnable run) {
        try {
            run.run();
        } catch (Throwable t) {
            failed(what, t);
        }
    }

    /** Draws the screen in the game's place, so that what it throws does not end the game. */
    private static void draw(ScreenEvent.Render.Pre e) {
        e.setCanceled(true);
        try {
            e.getScreen().renderWithTooltip(e.getGuiGraphics(), e.getMouseX(), e.getMouseY(), e.getPartialTick());
        } catch (Throwable t) {
            RenderSystem.disableScissor();
            try {
                e.getGuiGraphics().flush();
            } catch (RuntimeException ignored) {
                // Half a shape was in there.
            }
            failed("drawn", t);
        }
    }

    private static void failed(String what, Throwable t) {
        LOG.error("Live reload: \"{}\" failed while being {}", current, what, t);
        String text = "\"" + current + "\" failed (" + what + "): " + said(t);
        opener = null;
        blank(Minecraft.getInstance(), text);
        if (showing != null)
            showing.done(false, text);
        showing = null;
    }

    /** What was thrown, and where in our code. */
    private static String said(Throwable t) {
        while (t.getCause() != null)
            t = t.getCause();
        return Stream.concat(Stream.of(t.toString()), Stream.of(t.getStackTrace()).filter(f -> f.getClassName().contains("watdafawx")
                && !f.getClassName().equals(LiveReload.class.getName())).limit(5).map(f -> "  at " + f.getFileName() + ":" + f.getLineNumber() + " "
                + f.getMethodName())).collect(Collectors.joining("\n"));
    }

    private static void frame(Minecraft mc) {
        if (showing == null || opener != null || nothing(mc) || mc.getOverlay() != null || ++frames < FRAMES || ticks < TICKS || WiresLive.waiting())
            return;

        var request = showing;
        showing = null;
        var image = Screenshot.takeScreenshot(mc.getMainRenderTarget());
        Util.ioPool().execute(() -> {
            try (image) {
                request.reply().complete(new Reply(true, current, png(image.getPixelsRGBA(), image.getWidth(), image.getHeight())));
            } catch (Throwable t) {
                request.done(false, "no picture: " + t);
            }
        });
    }

    /** The game's own way takes a third of a second for this, because it compresses well. Colours only, from ABGR. */
    private static byte[] png(int[] pixels, int w, int h) throws IOException {
        byte[] raw = new byte[(w * 3 + 1) * h];
        for (int y = 0, to = 0; y < h; y++) {
            // Each row as the difference to the one above.
            raw[to++] = (byte) (y == 0 ? 0 : 2);
            for (int x = 0; x < w; x++) {
                int at = pixels[y * w + x], above = y == 0 ? 0 : pixels[(y - 1) * w + x];
                raw[to++] = (byte) (at - above);
                raw[to++] = (byte) ((at >> 8 & 255) - (above >> 8 & 255));
                raw[to++] = (byte) ((at >> 16 & 255) - (above >> 16 & 255));
            }
        }
        var data = new ByteArrayOutputStream(1 << 21);
        try (var packed = new DeflaterOutputStream(data, new Deflater(Deflater.BEST_SPEED), 1 << 16)) {
            packed.write(raw);
        }
        var out = new ByteArrayOutputStream(data.size() + 64);
        out.writeBytes(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});
        chunk(out, "IHDR", ByteBuffer.allocate(13).putInt(w).putInt(h).put((byte) 8).put((byte) 2).array());
        chunk(out, "IDAT", data.toByteArray());
        chunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    private static void chunk(ByteArrayOutputStream out, String type, byte[] data) {
        byte[] body = ByteBuffer.allocate(4 + data.length).put(type.getBytes(StandardCharsets.US_ASCII)).put(data).array();
        var sum = new CRC32();
        sum.update(body);
        out.writeBytes(ByteBuffer.allocate(4).putInt(data.length).array());
        out.writeBytes(body);
        out.writeBytes(ByteBuffer.allocate(4).putInt((int) sum.getValue()).array());
    }

    // ---- files ----

    /** Paths are relative to the project's {@code build} folder on this PC, which the game runs from. No bytes: gone. */
    private static void write(Minecraft mc, Map<String, byte[]> files) throws IOException {
        Path build = mc.gameDirectory.getCanonicalFile().toPath().getParent().resolve("build").normalize();
        for (var file : files.entrySet()) {
            Path to = build.resolve(file.getKey()).normalize();
            if (!to.startsWith(build))
                throw new IOException("outside build: " + file.getKey());

            if (file.getValue() == null) {
                Files.deleteIfExists(to);
                continue;
            }
            Files.createDirectories(to.getParent());
            Files.write(to, file.getValue());
        }
    }

    /** Texts and textures drawn as they are take a moment; anything that goes into an atlas or a model needs what F3+T does. */
    private static void assets(Minecraft mc, Request request) throws IOException {
        boolean texts = false, all = false;
        var textures = new java.util.ArrayList<ResourceLocation>();
        for (var file : request.files().entrySet()) {
            // resources/main/assets/<namespace>/<path>
            String[] at = file.getKey().split("/", 5);
            String path = at[4];
            if ((path.endsWith(".json") || path.endsWith(".mcmeta")) && file.getValue() != null)
                try {
                    JsonParser.parseString(new String(file.getValue(), StandardCharsets.UTF_8)).getAsJsonObject();
                } catch (RuntimeException e) {
                    request.done(false, path + " is no JSON object: " + e.getMessage());
                    return;
                }

            if (path.startsWith("lang/"))
                texts = true;
            else if (path.startsWith("textures/gui/") && !path.startsWith("textures/gui/sprites/"))
                textures.add(ResourceLocation.fromNamespaceAndPath(at[3], path.replaceAll("\\.mcmeta$", "")));
            else
                all = true;
        }
        write(mc, request.files());

        if (all) {
            mc.reloadResourcePacks().whenComplete((done, t) -> mc.execute(() -> {
                // It would fade out for another second.
                mc.setOverlay(null);
                request.done(t == null, t == null ? "all resources" : said(t));
            }));
            return;
        }
        if (texts)
            mc.getLanguageManager().onResourceManagerReload(mc.getResourceManager());
        textures.forEach(mc.getTextureManager()::release);
        request.done(true, Stream.of(texts ? "texts" : "", textures.isEmpty() ? "" : "textures").filter(s -> !s.isEmpty()).collect(Collectors.joining(", ")));
    }

    /** Between two screens, and in place of one that failed. */
    private static final class Blank extends Screen {
        private final String text;

        Blank(String text) {
            super(Component.empty());
            this.text = text;
        }

        @Override
        public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            if (text.isEmpty())
                return;

            g.fill(0, 0, width, height, 0xE0101018);
            int y = 10;
            for (var line : font.split(Component.literal(text.replace("\t", "  ")), width - 20)) {
                g.drawString(font, line, 10, y, 0xFFFF9A9A, false);
                y += 11;
            }
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }

        @Override
        public boolean shouldCloseOnEsc() {
            return false;
        }
    }
}
