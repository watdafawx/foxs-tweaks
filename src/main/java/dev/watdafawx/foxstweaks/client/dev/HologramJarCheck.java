package dev.watdafawx.foxstweaks.client.dev;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.HologramAssetScreen;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.client.HologramScreen;
import dev.watdafawx.foxstweaks.client.asset.HologramAssets;
import dev.watdafawx.foxstweaks.client.asset.HologramJarImport;
import dev.watdafawx.foxstweaks.hologram.HologramCrop;
import dev.watdafawx.foxstweaks.hologram.HologramImage;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramModelSettings;
import dev.watdafawx.foxstweaks.hologram.HologramNetwork;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.HologramStates;
import dev.watdafawx.foxstweaks.hologram.Holograms;
import dev.watdafawx.foxstweaks.hologram.asset.AssetFrames;
import dev.watdafawx.foxstweaks.hologram.asset.AssetPayload;
import dev.watdafawx.foxstweaks.hologram.model.ModelData;
import dev.watdafawx.foxstweaks.hologram.model.dev.ModelSelfTest;
import dev.watdafawx.foxstweaks.hologram.model.jar.JarImporter;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Dev-only check of the jar browser, "Freeze to model" and model format 3. The reference is the game's own drawing of a
 * block layer: the same block imported from a jar (and frozen) must draw the same pixels from the same camera. Real mod
 * jars are read from {@code run-jarcheck/jars/} (never installed). Run with {@code build.bat runHologramJarCheck} on
 * rig. Report: {@code run-jarcheck/foxstweaks-hologram-jar-check.txt}, screenshots in {@code run-jarcheck/screenshots}.
 *
 * <p>A driver thread runs the script top to bottom and hops to the client or server thread for each action.
 * {@code -Dfoxstweaks.jarCheckPart=parity,freeze,real} limits what runs.
 */
public final class HologramJarCheck {
    private static final Logger LOG = LogUtils.getLogger();
    private static final BlockPos POS = new BlockPos(0, -60, 0);
    private static final List<String> REPORT = new ArrayList<>();
    private static volatile int ticks;
    private static boolean started;
    private static int failures;
    private static String hologramId = "";

    public static void install() {
        NeoForge.EVENT_BUS.addListener(HologramJarCheck::onTick);
    }

    private static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        mc.options.pauseOnLostFocus = false;
        mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);
        ticks++;
        if (!started && mc.getOverlay() == null
                && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            started = true;
            Thread driver = new Thread(HologramJarCheck::drive, "HologramJarCheck");
            driver.setDaemon(true);
            driver.start();
        }
    }

    private static void drive() {
        try {
            setup();
            String parts = System.getProperty("foxstweaks.jarCheckPart", "parity,freeze,v3,real");
            if (parts.contains("parity"))
                section("parity", HologramJarCheck::parity);
            if (parts.contains("freeze"))
                section("freeze extras", HologramJarCheck::freezeExtras);
            if (parts.contains("freeze"))
                section("freeze with a transform", HologramJarCheck::freezeTransforms);
            if (parts.contains("freeze"))
                section("freeze several", HologramJarCheck::freezeSeveral);
            if (parts.contains("freeze"))
                section("depth stretch", HologramJarCheck::depthStretch);
            if (parts.contains("v3"))
                section("emissive faces and warnings", HologramJarCheck::glowAndWarnings);
            if (parts.contains("real"))
                section("real jars", HologramJarCheck::realJars);
        } catch (Throwable t) {
            LOG.error("HologramJarCheck crashed", t);
            check("no crash", false, t.toString());
        }
        log(failures == 0 ? "ALL PASS" : failures + " FAILED");
        client(() -> {
            Minecraft.getInstance().stop();
            return null;
        });
    }

    private interface Section {
        void run() throws Exception;
    }

    private static void section(String name, Section body) {
        log("== " + name);
        try {
            body.run();
        } catch (Throwable t) {
            LOG.error("HologramJarCheck section {} crashed", name, t);
            check(name + " ran to the end", false, t.toString() + " at "
                    + (t.getStackTrace().length > 0 ? t.getStackTrace()[0] : ""));
            client(() -> {
                Minecraft.getInstance().setScreen(null);
                return null;
            });
        }
    }

    // ---------------------------------------------------------------- setup

    private static void setup() {
        Minecraft mc = Minecraft.getInstance();
        client(() -> {
            createWorld(mc);
            return null;
        });
        waitFor(() -> mc.player != null && mc.getSingleplayerServer() != null && mc.screen == null, 1200);
        client(() -> {
            mc.getWindow().setWindowed(1920, 1080);
            mc.options.cloudStatus().set(CloudStatus.OFF);
            mc.options.particles().set(ParticleStatus.MINIMAL);
            mc.options.bobView().set(false);
            mc.options.entityShadows().set(false);
            mc.options.fov().set(60);
            mc.options.renderDistance().set(6);
            mc.options.guiScale().set(2);
            mc.resizeDisplay();
            return null;
        });
        onServer(player -> {
            var level = player.serverLevel();
            level.setDayTime(6000);
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, player.server);
            level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false, player.server);
            level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, player.server);
            level.setWeatherParameters(100000, 0, false, false);
            look(player, VIEW_A);
            HologramSpec spec = Holograms.create(level, POS, Blocks.AMETHYST_BLOCK.defaultBlockState(), player);
            hologramId = spec.id();
            return null;
        });
        client(() -> {
            mc.gui.getChat().clearMessages(true);
            return null;
        });
        waitTicks(100);
        check("asset channel available", client(HologramAssets::available), "no channel");
    }

    // ---------------------------------------------------------------- views and pictures

    /** Camera eye position and the point it looks at, relative to the hologram's block, and the part's height. */
    private record View(String name, double ex, double ey, double ez, double ty, float raise) {
    }

    private static final View VIEW_A = new View("a", 1.45, 1.75, 1.75, 0.65, 0.2F);
    private static final View VIEW_B = new View("b", -1.45, 1.75, -1.75, 0.65, 0.2F);
    /** From below, so the bottom face is checked too. */
    private static final View VIEW_C = new View("c", 0.9, 1.62, -1.1, 3.5, 3.0F);
    private static final View[] VIEWS = { VIEW_A, VIEW_B, VIEW_C };

    private static void look(ServerPlayer player, View view) {
        double x = POS.getX() + 0.5 + view.ex, z = POS.getZ() + 0.5 + view.ez;
        double eye = POS.getY() + view.ey;
        double dx = POS.getX() + 0.5 - x, dz = POS.getZ() + 0.5 - z, dy = POS.getY() + view.ty - eye;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
        player.getAbilities().mayfly = true;
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        player.setNoGravity(true);
        player.teleportTo(player.serverLevel(), x, eye - player.getEyeHeight(), z, yaw, pitch);
    }

    private static void view(View view) {
        onServer(player -> {
            look(player, view);
            return null;
        });
        client(() -> {
            var player = Minecraft.getInstance().player;
            player.getAbilities().flying = true;
            player.setDeltaMovement(0, 0, 0);
            return null;
        });
        waitTicks(8);
    }

    /** Grabs the world (no HUD), writes it to screenshots/ and returns the pixels. */
    private static int[] picture(String name, int[] size) {
        Minecraft mc = Minecraft.getInstance();
        client(() -> {
            mc.options.hideGui = true;
            return null;
        });
        waitTicks(3);
        return client(() -> {
            try (NativeImage image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                if (name != null)
                    save(image, name);
                size[0] = image.getWidth();
                size[1] = image.getHeight();
                int[] out = new int[size[0] * size[1]];
                for (int y = 0; y < size[1]; y++)
                    for (int x = 0; x < size[0]; x++)
                        out[y * size[0] + x] = image.getPixelRGBA(x, y);
                return out;
            }
        });
    }

    private static void save(NativeImage image, String name) {
        try {
            Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots");
            Files.createDirectories(dir);
            image.writeToFile(dir.resolve(name));
        } catch (IOException e) {
            log("info could not write " + name + ": " + e);
        }
    }

    /** A screenshot of whatever is on screen, GUI included. */
    private static void screen(String name) {
        Minecraft mc = Minecraft.getInstance();
        client(() -> {
            mc.options.hideGui = false;
            return null;
        });
        waitTicks(6);
        client(() -> {
            try (NativeImage image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                save(image, name);
            }
            return null;
        });
    }

    private static int distance(int a, int b) {
        return Math.max(Math.abs((a & 255) - (b & 255)),
                Math.max(Math.abs((a >> 8 & 255) - (b >> 8 & 255)), Math.abs((a >> 16 & 255) - (b >> 16 & 255))));
    }

    /** Pixels either picture changes against the empty scene, and how many of those the two disagree on. */
    private record Diff(int mask, int wrong, int shape) {
        double fraction() {
            return this.mask == 0 ? 1.0 : (double) this.wrong / this.mask;
        }

        @Override
        public String toString() {
            return String.format("%.2f%% of %d px differ (%d px of silhouette)", 100.0 * fraction(), this.mask, this.shape);
        }
    }

    private static Diff compare(int[] empty, int[] a, int[] b) {
        int mask = 0, wrong = 0, shape = 0;
        for (int i = 0; i < a.length; i++) {
            boolean inA = distance(a[i], empty[i]) > 8, inB = distance(b[i], empty[i]) > 8;
            if (!inA && !inB)
                continue;
            mask++;
            if (inA != inB)
                shape++;
            if (distance(a[i], b[i]) > 24)
                wrong++;
        }
        return new Diff(mask, wrong, shape);
    }

    /** reference | candidate | candidate with the disagreeing pixels painted magenta, cropped to the object. */
    private static void sideBySide(String name, int[] empty, int[] a, int[] b, int[] size) {
        int w = size[0], h = size[1], x0 = w, y0 = h, x1 = 0, y1 = 0;
        for (int i = 0; i < a.length; i++) {
            if (distance(a[i], empty[i]) <= 8 && distance(b[i], empty[i]) <= 8)
                continue;
            x0 = Math.min(x0, i % w);
            x1 = Math.max(x1, i % w);
            y0 = Math.min(y0, i / w);
            y1 = Math.max(y1, i / w);
        }
        if (x1 <= x0) {
            x0 = y0 = 0;
            x1 = w - 1;
            y1 = h - 1;
        }
        x0 = Math.max(0, x0 - 10);
        y0 = Math.max(0, y0 - 10);
        x1 = Math.min(w - 1, x1 + 10);
        y1 = Math.min(h - 1, y1 + 10);
        int cw = x1 - x0 + 1, ch = y1 - y0 + 1;
        int left = x0, top = y0;
        client(() -> {
            try (NativeImage out = new NativeImage(cw * 3 + 8, ch, false)) {
                out.fillRect(0, 0, out.getWidth(), out.getHeight(), 0xFF000000);
                for (int y = 0; y < ch; y++)
                    for (int x = 0; x < cw; x++) {
                        int i = (top + y) * w + left + x;
                        out.setPixelRGBA(x, y, a[i] | 0xFF000000);
                        out.setPixelRGBA(cw + 4 + x, y, b[i] | 0xFF000000);
                        out.setPixelRGBA(cw * 2 + 8 + x, y, distance(a[i], b[i]) > 24 ? 0xFFFF00FF : b[i] | 0xFF000000);
                    }
                save(out, name);
            }
            return null;
        });
    }

    // ---------------------------------------------------------------- hologram helpers

    private static void show(HologramLayer layer) {
        onServer(player -> {
            HologramSpec spec = Holograms.get(player.serverLevel(), hologramId);
            Holograms.save(player.serverLevel(), spec.withLayers(List.of(layer)));
            Holograms.sync(player.serverLevel());
            return null;
        });
        waitTicks(4);
        if (layer.kind() == HologramLayer.Kind.MODEL) {
            check("client loads model " + layer.id().substring(0, 8),
                    waitFor(() -> HologramAssets.model(layer.id()) != null, 300), "timed out");
            waitTicks(6);
        }
    }

    private static List<HologramLayer> serverLayers() {
        return onServer(player -> Holograms.get(player.serverLevel(), hologramId).layers());
    }

    private static HologramLayer emptyLayer() {
        return HologramLayer.block("minecraft:structure_void", Map.of(), new CompoundTag());
    }

    private static HologramLayer modelLayer(String hash, String animation) {
        return HologramLayer.model(hash, 0.0F)
                .withModel(new HologramModelSettings(1.0F, animation, HologramImage.Playback.LOOP, 1.0F, 0.0F));
    }

    private static HologramLayer raised(HologramLayer layer, View view) {
        return layer.withOffset(0.0F, view.raise, 0.0F);
    }

    private static HologramScreen openEditor() {
        onServer(player -> {
            HologramNetwork.openEditor(player, Holograms.get(player.serverLevel(), hologramId));
            return null;
        });
        Minecraft mc = Minecraft.getInstance();
        client(() -> {
            HologramCreatorScreen.devDrawer(true);
            return null;
        });
        if (!waitFor(() -> mc.screen instanceof HologramCreatorScreen, 200))
            throw new IllegalStateException("the editor did not open: " + mc.screen);
        waitTicks(6);
        return client(() -> HologramScreen.devEditorOn(mc.screen));
    }

    private static void closeEditor(HologramScreen editor, boolean keep) {
        client(() -> {
            if (keep)
                editor.saveAndClose();
            else
                editor.cancelAndClose();
            Minecraft.getInstance().setScreen(null);
            return null;
        });
        waitTicks(10);
    }

    @SuppressWarnings("unchecked")
    private static List<HologramLayer> editorLayers(HologramScreen editor) {
        return client(() -> new ArrayList<>((List<HologramLayer>) call(editor, "creatorLayers")));
    }

    /** Client thread only. */
    private static boolean freezing(HologramScreen editor) {
        try {
            Method m = Class.forName("dev.watdafawx.foxstweaks.client.HologramFreeze")
                    .getDeclaredMethod("running", HologramScreen.class);
            m.setAccessible(true);
            return (Boolean) m.invoke(null, editor);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Freezes the only part of the hologram through the editor's button and saves. Returns the saved part (still a
     * BLOCK when freezing was refused).
     */
    private static HologramLayer freeze(String what) {
        final HologramScreen editor = openEditor();
        client(() -> {
            editor.devSelectLayer(0);
            return null;
        });
        waitTicks(6);
        boolean clicked = client(() -> editor.devClick("Freeze to model: store"));
        check("Freeze to model button is clickable for " + what, clicked, "not found in the editor");
        waitTicks(5);
        waitFor(() -> !freezing(editor), 400);
        waitTicks(10);
        closeEditor(editor, true);
        return serverLayers().get(0);
    }

    // ---------------------------------------------------------------- jars

    private static String upload(String name, byte[] bytes) {
        CompletableFuture<String> result = new CompletableFuture<>();
        waitTicks(24); // the server allows one upload a second
        client(() -> {
            try {
                HologramAssets.uploadBytes(name, bytes, AssetPayload.MODE_MODEL, new HologramAssets.UploadListener() {
                    @Override
                    public void progress(int percent, String stage) {
                    }

                    @Override
                    public void done(boolean ok, String message) {
                        result.complete(ok ? message : "refused: " + message);
                    }
                });
            } catch (IOException e) {
                result.complete("refused: " + e);
            }
            return null;
        });
        return get(result);
    }

    private static HologramJarImport openJar(Path jar) {
        CompletableFuture<HologramJarImport> result = new CompletableFuture<>();
        client(() -> HologramJarImport.open(jar, result::complete,
                error -> result.completeExceptionally(new IOException(error))));
        return get(result);
    }

    private static HologramJarImport.Built build(HologramJarImport jar, String category, String id, String variant,
                                                 int tint) throws Exception {
        for (HologramJarImport.Category c : jar.categories()) {
            if (!c.label().equals(category))
                continue;
            for (JarImporter.Entry e : c.entries()) {
                if (!e.id().equals(id))
                    continue;
                CompletableFuture<HologramJarImport.Built> result = new CompletableFuture<>();
                client(() -> {
                    jar.build(c, e, variant, tint, result::complete,
                            error -> result.completeExceptionally(new IOException(error)));
                    return null;
                });
                return get(result);
            }
        }
        throw new IOException("the jar does not list " + category + " " + id);
    }

    // ---------------------------------------------------------------- parity: vanilla block vs import vs freeze

    private record Case(String name, String block, Map<String, String> props, boolean animated, boolean freeze) {
    }

    private static Case c(String name, String block, String state, String... flags) {
        Map<String, String> props = new LinkedHashMap<>();
        for (String pair : state.split(","))
            if (!pair.isEmpty())
                props.put(pair.substring(0, pair.indexOf('=')), pair.substring(pair.indexOf('=') + 1));
        List<String> f = List.of(flags);
        return new Case(name, "minecraft:" + block, props, f.contains("animated"), !f.contains("nofreeze"));
    }

    private static final List<Case> CASES = List.of(
            c("stairs_east", "oak_stairs", "facing=east,half=bottom,shape=straight"),
            c("stairs_top_south", "oak_stairs", "facing=south,half=top,shape=straight"),
            c("stairs_inner_west", "oak_stairs", "facing=west,half=bottom,shape=inner_left"),
            c("stairs_outer_top", "oak_stairs", "facing=north,half=top,shape=outer_right"),
            c("log_x", "oak_log", "axis=x"),
            c("log_z", "oak_log", "axis=z"),
            c("grass", "grass_block", "snowy=false"),
            c("fern", "fern", ""),
            c("poppy", "poppy", ""),
            c("stained_glass", "red_stained_glass", ""),
            c("top_slab", "oak_slab", "type=top,waterlogged=false"),
            c("observer_down", "observer", "facing=down,powered=false"),
            c("observer_east", "observer", "facing=east,powered=false"),
            c("furnace_west", "furnace", "facing=west,lit=false"),
            c("terracotta_east", "white_glazed_terracotta", "facing=east"),
            c("lantern", "lantern", "hanging=false,waterlogged=false"),
            c("wall_torch", "wall_torch", "facing=east"),
            c("sea_lantern", "sea_lantern", "", "animated"));

    private static BlockState state(Case c) {
        return HologramStates.resolve(c.block, c.props);
    }

    /** The blockstate entry the game picks for this state when it draws a block layer. */
    private static JsonObject vanillaEntry(Case c) throws IOException {
        BlockState state = state(c);
        ResourceLocation id = ResourceLocation.parse(c.block);
        ResourceLocation file = id.withPath("blockstates/" + id.getPath() + ".json");
        JsonObject json;
        try (InputStream in = Minecraft.getInstance().getResourceManager().getResourceOrThrow(file).open()) {
            json = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
        for (var variant : json.getAsJsonObject("variants").entrySet()) {
            boolean match = true;
            for (String pair : variant.getKey().split(",")) {
                if (pair.isEmpty())
                    continue;
                String key = pair.substring(0, pair.indexOf('=')), value = pair.substring(pair.indexOf('=') + 1);
                Property<?> property = HologramStates.property(state, key);
                if (property == null || !valueName(state, property).equals(value))
                    match = false;
            }
            if (!match)
                continue;
            JsonElement entry = variant.getValue();
            if (entry.isJsonArray()) {
                // WeightedBakedModel with the seed renderSingleBlock uses (every weight here is 1).
                JsonArray list = entry.getAsJsonArray();
                int pick = Math.abs((int) RandomSource.create(42L).nextLong()) % list.size();
                entry = list.get(pick);
            }
            return entry.getAsJsonObject();
        }
        throw new IOException("no vanilla variant for " + c.name);
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static String valueName(BlockState state, Property property) {
        return property.getName(state.getValue(property));
    }

    private static Path writeTestJar() throws IOException {
        Path jar = Minecraft.getInstance().gameDirectory.toPath().resolve("fht_parity.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            for (Case c : CASES) {
                JsonObject variants = new JsonObject();
                variants.add("", vanillaEntry(c));
                JsonObject root = new JsonObject();
                root.add("variants", variants);
                zip.putNextEntry(new ZipEntry("assets/jartest/blockstates/" + c.name + ".json"));
                zip.write(root.toString().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return jar;
    }

    private static void parity() throws Exception {
        Minecraft mc = Minecraft.getInstance();
        Path testJar = writeTestJar();
        HologramJarImport jar = openJar(testJar);
        String only = System.getProperty("foxstweaks.jarCheckCase", "");

        // The empty scene from every camera, and proof that it holds still.
        Map<View, int[]> empty = new LinkedHashMap<>();
        int[] size = new int[2];
        for (View v : VIEWS) {
            view(v);
            show(raised(emptyLayer(), v));
            empty.put(v, picture("empty-" + v.name + ".png", size));
            waitTicks(20);
            int[] again = picture(null, size);
            int moved = 0;
            for (int i = 0; i < again.length; i++)
                if (distance(again[i], empty.get(v)[i]) > 8)
                    moved++;
            check("empty scene is still (view " + v.name + ")", moved < 50, moved + " px changed by themselves");
        }

        for (Case c : CASES) {
            if (!only.isEmpty() && !only.contains(c.name))
                continue;
            BlockState state = state(c);
            int tint = client(() -> mc.getBlockColors().getColor(state, null, null, 0)) & 0xFFFFFF;
            Map<String, String> props = new LinkedHashMap<>(c.props);
            HologramLayer block = HologramLayer.block(c.block, props, new CompoundTag());

            String imported = "";
            try {
                HologramJarImport.Built built = build(jar, "Blocks", "jartest:" + c.name, "", tint);
                if (!built.warnings().isEmpty())
                    log("info " + c.name + " import warnings: " + built.warnings());
                imported = upload("parity/" + c.name, built.bytes());
            } catch (Exception e) {
                check("import builds " + c.name, false, e.toString());
            }
            if (!imported.isEmpty())
                check("import uploads " + c.name, AssetFrames.validId(imported), imported);

            String frozen = "";
            if (c.freeze) {
                view(VIEW_A);
                show(raised(block, VIEW_A));
                waitTicks(24);
                HologramLayer saved = freeze(c.name);
                if (saved.kind() == HologramLayer.Kind.MODEL)
                    frozen = saved.id();
                check("freeze turns " + c.name + " into a model", !frozen.isEmpty(), saved.kind() + " " + saved.id());
            }

            for (View v : VIEWS) {
                view(v);
                show(raised(block, v));
                List<int[]> reference = shots("parity-" + c.name + "-" + v.name + "-block", c.animated, size);
                compareModel("import", c, v, imported, empty.get(v), reference, size);
                compareModel("freeze", c, v, frozen, empty.get(v), reference, size);
            }
        }
        client(() -> {
            jar.close();
            return null;
        });
    }

    /** One picture, or several across a texture animation (the atlas and the model keep their own clocks). */
    private static List<int[]> shots(String name, boolean animated, int[] size) {
        List<int[]> out = new ArrayList<>();
        out.add(picture(null, size));
        for (int i = 1; animated && i < 8; i++) {
            waitTicks(2);
            out.add(picture(null, size));
        }
        return out;
    }

    private static void compareModel(String kind, Case c, View v, String hash, int[] empty, List<int[]> reference,
                                     int[] size) {
        if (!AssetFrames.validId(hash))
            return;
        show(raised(modelLayer(hash, ""), v));
        List<int[]> candidates = shots(null, c.animated, size);
        Diff best = null;
        int[] bestA = null, bestB = null;
        for (int[] a : reference)
            for (int[] b : candidates) {
                Diff d = compare(empty, a, b);
                if (best == null || d.fraction() < best.fraction()) {
                    best = d;
                    bestA = a;
                    bestB = b;
                }
            }
        String name = kind + " " + c.name + " view " + v.name;
        boolean ok = best.mask > 500 && best.fraction() < 0.02;
        check(name + " matches the block", ok, best.toString());
        if (ok)
            log("info " + name + ": " + best);
        sideBySide("parity-" + c.name + "-" + v.name + "-" + kind + (ok ? "" : "-FAIL") + ".png", empty, bestA, bestB,
                size);
    }

    // ---------------------------------------------------------------- freeze: chest, undo, message

    private static void freezeExtras() {
        view(VIEW_A);
        show(raised(HologramLayer.block("minecraft:chest", Map.of("facing", "south"), new CompoundTag()), VIEW_A));
        waitTicks(20);
        final HologramScreen editor = openEditor();
        client(() -> {
            editor.devSelectLayer(0);
            return null;
        });
        waitTicks(6);
        client(() -> editor.devClick("Freeze to model: store"));
        waitTicks(10);
        String toast = client(() -> String.valueOf(field(Minecraft.getInstance().screen, "toast")));
        screen("freeze-chest-refused.png");
        check("a chest is refused and stays a block", editorLayers(editor).get(0).kind() == HologramLayer.Kind.BLOCK,
                editorLayers(editor).get(0).kind().name());
        check("the refusal says why", toast.contains("can't be frozen"), toast);
        closeEditor(editor, false);

        HologramLayer stairs = HologramLayer.block("minecraft:oak_stairs",
                Map.of("facing", "west", "half", "top"), new CompoundTag());
        show(raised(stairs, VIEW_A));
        waitTicks(24);
        HologramScreen open = openEditor();
        int depth = client(() -> (Integer) call(open, "creatorUndoDepth"));
        client(() -> {
            open.devSelectLayer(0);
            return null;
        });
        waitTicks(6);
        client(() -> open.devClick("Freeze to model: store"));
        waitTicks(5);
        waitFor(() -> !freezing(open), 400);
        waitTicks(10);
        HologramLayer after = editorLayers(open).get(0);
        check("undo test froze the stairs", after.kind() == HologramLayer.Kind.MODEL, after.kind().name());
        screen("freeze-editor-after.png");
        int frozenDepth = client(() -> (Integer) call(open, "creatorUndoDepth"));
        check("freezing is one undo step", frozenDepth == depth + 1, depth + " -> " + frozenDepth);
        // Ctrl+Z asks the real keyboard for Ctrl, so call what it calls.
        client(() -> {
            open.undo();
            return null;
        });
        waitTicks(10);
        HologramLayer undone = editorLayers(open).get(0);
        screen("freeze-editor-undone.png");
        check("undo restores the block", undone.kind() == HologramLayer.Kind.BLOCK
                        && undone.id().equals("minecraft:oak_stairs") && "west".equals(undone.props().get("facing"))
                        && "top".equals(undone.props().get("half")),
                undone.kind() + " " + undone.id() + " " + undone.props());
        closeEditor(open, false);
    }

    /** Five blocks at once: equal ones share an upload, the fifth is over the model limit, and one undo brings all back. */
    private static void freezeSeveral() {
        List<HologramLayer> blocks = new ArrayList<>();
        int at = 0;
        for (String id : new String[] { "oak_stairs", "oak_stairs", "oak_log", "oak_planks", "stone" })
            blocks.add(HologramLayer.block("minecraft:" + id, Map.of(), new CompoundTag())
                    .withOffset(at++ * 1.1F - 2.2F, 0.2F, 0.0F));
        onServer(player -> {
            HologramSpec spec = Holograms.get(player.serverLevel(), hologramId);
            Holograms.save(player.serverLevel(), spec.withLayers(blocks));
            Holograms.sync(player.serverLevel());
            return null;
        });
        view(VIEW_A);
        waitTicks(30);
        HologramScreen editor = openEditor();
        client(() -> {
            editor.devSelectLayer(0);
            return null;
        });
        int depth = client(() -> (Integer) call(editor, "creatorUndoDepth"));
        List<String> uids = editorLayers(editor).stream().map(HologramLayer::uid).toList();
        client(() -> {
            try {
                Method start = Class.forName("dev.watdafawx.foxstweaks.client.HologramFreeze")
                        .getDeclaredMethod("start", HologramScreen.class, List.class, java.util.function.Consumer.class);
                start.setAccessible(true);
                start.invoke(null, editor, uids, (java.util.function.Consumer<String>) text -> log("info toast: " + text));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
            return null;
        });
        waitTicks(5);
        check("a long freeze finishes", waitFor(() -> !freezing(editor), 600), "still running");
        waitTicks(10);
        List<HologramLayer> after = editorLayers(editor);
        screen("freeze-several.png");
        check("four of five blocks become models", after.stream().filter(l -> l.kind() == HologramLayer.Kind.MODEL)
                .count() == 4 && after.get(4).kind() == HologramLayer.Kind.BLOCK,
                after.stream().map(l -> l.kind().name()).toList().toString());
        check("equal blocks share one model", after.get(0).id().equals(after.get(1).id())
                && !after.get(0).id().equals(after.get(2).id()), after.stream().map(HologramLayer::id).toList().toString());
        check("freezing several is one undo step", client(() -> (Integer) call(editor, "creatorUndoDepth")) == depth + 1,
                "depth " + depth);
        client(() -> {
            editor.undo();
            return null;
        });
        waitTicks(5);
        check("one undo restores all five", editorLayers(editor).stream()
                .allMatch(l -> l.kind() == HologramLayer.Kind.BLOCK), "not all blocks");
        closeEditor(editor, false);
    }

    /** Freezing keeps the part's size, turn, stretch and crop: the same picture before and after. */
    private static void freezeTransforms() {
        HologramLayer stairs = HologramLayer.block("minecraft:oak_stairs", Map.of("facing", "west"), new CompoundTag());
        HologramLayer log = HologramLayer.block("minecraft:oak_log", Map.of("axis", "y"), new CompoundTag());
        Map<String, HologramLayer> cases = new LinkedHashMap<>();
        cases.put("stretched", stairs.withStretch(1.3F, 0.8F, 1.7F).withRotation(35.0F, 0.0F, 0.0F));
        cases.put("tilted", stairs.withScale(1.4F).withRotation(40.0F, 25.0F, 15.0F));
        cases.put("cropped", log.withCrop(new HologramCrop(true, 0.0F, 0.6F, 0.0F, 0.8F, 0.2F, 1.0F, false)));
        int[] size = new int[2];
        for (var entry : cases.entrySet()) {
            view(VIEW_A);
            show(raised(emptyLayer(), VIEW_A));
            int[] empty = picture(null, size);
            show(raised(entry.getValue(), VIEW_A));
            waitTicks(24);
            int[] before = picture(null, size);
            HologramLayer saved = freeze(entry.getKey());
            check("freeze turns the " + entry.getKey() + " part into a model", saved.kind() == HologramLayer.Kind.MODEL,
                    saved.kind().name());
            if (saved.kind() != HologramLayer.Kind.MODEL)
                continue;
            view(VIEW_A);
            waitFor(() -> HologramAssets.model(saved.id()) != null, 300);
            waitTicks(10);
            int[] after = picture(null, size);
            Diff d = compare(empty, before, after);
            check("frozen " + entry.getKey() + " part matches the block", d.mask > 500 && d.fraction() < 0.02,
                    d.toString());
            log("info frozen " + entry.getKey() + ": " + d);
            sideBySide("freeze-" + entry.getKey() + ".png", empty, before, after, size);
        }
    }

    /** Stretch D: a block follows it; a model that is not a block keeps depth tied to width, as saved holograms have it. */
    private static void depthStretch() {
        int[] size = new int[2];
        view(VIEW_A);
        show(raised(emptyLayer(), VIEW_A));
        int[] empty = picture(null, size);
        String cube = upload("v3/plain-cube.bbmodel", ModelSelfTest.bbmodelBytes());
        HologramLayer block = HologramLayer.block("minecraft:oak_planks", Map.of(), new CompoundTag());
        for (HologramLayer layer : List.of(block, modelLayer(cube, ""))) {
            boolean isBlock = layer.kind() == HologramLayer.Kind.BLOCK;
            show(raised(layer, VIEW_A));
            waitTicks(20);
            int[] plain = picture(null, size);
            show(raised(layer.withStretch(1.0F, 1.0F, 2.0F), VIEW_A));
            waitTicks(20);
            int[] deep = picture("stretch-depth-" + (isBlock ? "block" : "model") + ".png", size);
            Diff d = compare(empty, plain, deep);
            if (isBlock)
                check("Stretch D deepens a block", d.shape > 2000, d.toString());
            else
                check("Stretch D leaves a non-block model as it was", d.mask > 500 && d.fraction() < 0.02, d.toString());
        }
    }

    // ---------------------------------------------------------------- emissive faces, warnings and Place

    private static String cube(String texture, String extra, String northTexture) {
        StringBuilder faces = new StringBuilder();
        for (String face : new String[] { "down", "up", "north", "south", "west", "east" })
            faces.append(faces.isEmpty() ? "" : ",").append('"').append(face).append("\":{\"texture\":\"")
                    .append(face.equals("north") ? northTexture : texture).append("\"}");
        return "{\"elements\":[{\"from\":[0,0,0],\"to\":[16,16,16]" + extra + ",\"faces\":{" + faces + "}}]}";
    }

    private static Path writeV3Jar() throws IOException {
        Path jar = Minecraft.getInstance().gameDirectory.toPath().resolve("fht_v3.jar");
        String stone = "minecraft:block/white_concrete";
        Map<String, String> models = new LinkedHashMap<>();
        models.put("dull", cube(stone, "", stone));
        models.put("glow", cube(stone, ",\"neoforge_data\":{\"block_light\":15,\"sky_light\":15}", stone));
        models.put("holey", cube(stone, "", "jartest:block/not_there"));
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            for (var model : models.entrySet()) {
                zip.putNextEntry(new ZipEntry("assets/jartest/models/block/" + model.getKey() + ".json"));
                zip.write(model.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
                zip.putNextEntry(new ZipEntry("assets/jartest/blockstates/" + model.getKey() + ".json"));
                zip.write(("{\"variants\":{\"\":{\"model\":\"jartest:block/" + model.getKey() + "\"}}}")
                        .getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return jar;
    }

    private static double brightness(int[] empty, int[] picture) {
        long sum = 0;
        int count = 0;
        for (int i = 0; i < picture.length; i++) {
            if (distance(picture[i], empty[i]) <= 8)
                continue;
            int p = picture[i];
            sum += (p & 255) + (p >> 8 & 255) + (p >> 16 & 255);
            count++;
        }
        return count == 0 ? 0 : sum / (3.0 * count);
    }

    private static void night(boolean night) {
        onServer(player -> {
            player.serverLevel().setDayTime(night ? 18000 : 6000);
            return null;
        });
        waitTicks(40);
    }

    private static void glowAndWarnings() throws Exception {
        Path testJar = writeV3Jar();
        HologramJarImport jar = openJar(testJar);
        String dull = upload("v3/dull", build(jar, "Blocks", "jartest:dull", "", 0xFFFFFF).bytes());
        String glow = upload("v3/glow", build(jar, "Blocks", "jartest:glow", "", 0xFFFFFF).bytes());
        client(() -> {
            jar.close();
            return null;
        });
        int[] size = new int[2];
        night(true);
        view(VIEW_A);
        show(raised(emptyLayer(), VIEW_A));
        int[] empty = picture(null, size);
        show(raised(modelLayer(dull, ""), VIEW_A));
        double dark = brightness(empty, picture("v3-night-dull.png", size));
        show(raised(modelLayer(glow, ""), VIEW_A));
        double lit = brightness(empty, picture("v3-night-emissive.png", size));
        check("emissive faces stay bright at night", lit > dark * 2 && lit > 120, "dull " + dark + ", emissive " + lit);
        log("info brightness at night: dull " + Math.round(dark) + ", emissive " + Math.round(lit));
        night(false);

        // Through the browser: a face with a missing texture warns and waits for Place; a double click imports.
        Minecraft mc = Minecraft.getInstance();
        show(raised(emptyLayer(), VIEW_A));
        HologramScreen editor = openEditor();
        HologramAssetScreen screen = dropJar(testJar);
        check("the holey block can be picked", pick(screen, "Blocks", "jartest:holey"), "not listed");
        client(() -> {
            int x = (int) field(screen, "px0") + 30, y = (int) field(screen, "gridTop") + 6;
            screen.mouseClicked(x, y, 0);
            screen.mouseReleased(x, y, 0);
            screen.mouseClicked(x, y, 0);
            screen.mouseReleased(x, y, 0);
            return null;
        });
        check("a double click imports, and warnings hold it for Place",
                waitFor(() -> mc.screen == screen && field(screen, "jarPlaceHash") != null, 300),
                client(screen::devStatus));
        waitTicks(5);
        screen("v3-warning-footer.png");
        log("info warning status: " + client(screen::devStatus));
        overlaps(screen, "a real warning");
        check("Place is offered", client(() -> screen.devClick("Use the imported model")), "no Place button");
        waitTicks(10);
        List<HologramLayer> layers = editorLayers(editor);
        check("Place adds the model part", layers.get(layers.size() - 1).kind() == HologramLayer.Kind.MODEL,
                layers.get(layers.size() - 1).kind().name());
        closeEditor(editor, false);
    }

    // ---------------------------------------------------------------- real mod jars through the browser

    private static void realJars() throws Exception {
        Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve("jars");
        List<Path> jars = new ArrayList<>();
        try (var s = Files.list(dir)) {
            s.filter(p -> p.toString().endsWith(".jar")).sorted().forEach(jars::add);
        }
        check("real jars are present", jars.size() >= 3, jars.toString());
        client(() -> {
            HologramCreatorScreen.devDrawer(false);
            return null;
        });
        for (Path jar : jars) {
            String name = jar.getFileName().toString();
            String mod = name.substring(0, name.indexOf('-'));
            check(mod + " is not installed", !net.neoforged.fml.ModList.get().isLoaded(mod.toLowerCase()), "it is");
            if (name.startsWith("create")) {
                browse(jar, "Blocks", "create:flywheel", "create-obj", false);
                browse(jar, "Blocks", "create:nixie_tube", "create-composite", false);
                browse(jar, "Items", "create:andesite_alloy", "create-item", false);
            } else if (name.startsWith("Mekanism")) {
                browse(jar, "Blocks", "mekanism:chemical_crystallizer", "mekanism-composite", false);
            } else if (name.startsWith("ars_nouveau")) {
                browse(jar, "Blocks", "ars_nouveau:red_archwood_log", "ars-animated-texture", true);
                browse(jar, "GeckoLib", "ars_nouveau:geo/wixie.geo.json", "ars-gecko", true);
            }
        }
        browserScreens(jars);
    }

    /** The library as a player reaches it: editor open, jar dropped on it. */
    private static HologramAssetScreen dropJar(Path jar) {
        Minecraft mc = Minecraft.getInstance();
        client(() -> {
            mc.screen.onFilesDrop(List.of(jar));
            return null;
        });
        if (!waitFor(() -> mc.screen instanceof HologramAssetScreen s && field(s, "jar") != null, 600))
            throw new IllegalStateException("the jar browser did not open for " + jar.getFileName() + ": "
                    + client(() -> mc.screen instanceof HologramAssetScreen s ? s.devStatus() : String.valueOf(mc.screen)));
        return client(() -> (HologramAssetScreen) mc.screen);
    }

    /** Picks the category chip and the entry's row by clicking them. */
    @SuppressWarnings("unchecked")
    private static boolean pick(HologramAssetScreen screen, String category, String id) {
        HologramJarImport jar = client(() -> (HologramJarImport) field(screen, "jar"));
        for (HologramJarImport.Category c : jar.categories())
            if (c.label().equals(category))
                client(() -> screen.devClick(c.entries().size() + " " + category.toLowerCase(java.util.Locale.ROOT)));
        waitTicks(3);
        client(() -> {
            screen.devSearch(id);
            return null;
        });
        waitTicks(3);
        return client(() -> {
            List<JarImporter.Entry> entries = (List<JarImporter.Entry>) call(screen, "jarEntries");
            for (int i = 0; i < entries.size(); i++) {
                if (!entries.get(i).id().equals(id))
                    continue;
                int x = (int) field(screen, "px0") + 30, y = (int) field(screen, "gridTop") + i * 12 + 6;
                screen.mouseClicked(x, y, 0);
                screen.mouseReleased(x, y, 0);
                return field(screen, "jarSelected") == entries.get(i);
            }
            return false;
        });
    }

    private static void browse(Path jar, String category, String id, String tag, boolean moves) {
        Minecraft mc = Minecraft.getInstance();
        try {
            view(VIEW_A);
            show(raised(emptyLayer(), VIEW_A));
            final HologramScreen editor = openEditor();
            HologramAssetScreen screen = dropJar(jar);
            boolean picked = pick(screen, category, id);
            check(tag + ": " + id + " is listed and can be picked", picked, "not found");
            if (!picked) {
                screen("real-" + tag + "-browser-FAIL.png");
                closeEditor(editor, false);
                return;
            }
            waitTicks(20);
            screen("real-" + tag + "-browser.png");
            client(() -> screen.devClick("Upload this as a 3D model"));
            boolean placed = waitFor(() -> mc.screen != screen || field(screen, "jarPlaceHash") != null
                    || !(Boolean) field(screen, "jarBusy"), 600);
            waitTicks(5);
            if (mc.screen == screen) {
                log("info " + tag + " status: " + client(screen::devStatus) + " warnings="
                        + client(() -> String.valueOf(field(screen, "jarWarnings"))));
                screen("real-" + tag + "-footer.png");
                client(() -> screen.devClick("Use the imported model"));
                waitTicks(10);
            }
            List<HologramLayer> layers = editorLayers(editor);
            HologramLayer added = layers.get(layers.size() - 1);
            check(tag + ": the import was placed", placed && added.kind() == HologramLayer.Kind.MODEL,
                    added.kind() + " / " + client(screen::devStatus));
            check(tag + ": leaving the library closed the jar", field(screen, "jar") == null, "still open");
            closeEditor(editor, false);
            if (added.kind() != HologramLayer.Kind.MODEL)
                return;

            int[] size = new int[2];
            view(VIEW_A);
            show(raised(emptyLayer(), VIEW_A));
            int[] empty = picture(null, size);
            show(raised(added.withOffset(0, 0, 0), VIEW_A));
            waitTicks(10);
            int[] first = picture("real-" + tag + "-world.png", size);
            ModelData model = client(() -> HologramAssets.model(added.id()));
            Diff drawn = compare(empty, empty, first);
            log("info " + tag + " triangles=" + model.triangleCount() + " animation='" + added.model().animation()
                    + "' animations=" + model.animations.size() + " frames="
                    + model.textures.stream().map(t -> String.valueOf(t.frames)).toList() + " pixels=" + drawn.mask);
            check(tag + ": it is visible", drawn.mask > 1000, drawn.mask + " px");
            if (moves) {
                if (tag.contains("gecko"))
                    check(tag + ": starts on an animation", !added.model().animation().isEmpty(), "none chosen");
                int most = 0;
                for (int i = 0; i < 4; i++) {
                    waitTicks(7);
                    int[] later = picture("real-" + tag + "-world-" + (i + 2) + ".png", size);
                    int changed = 0;
                    for (int k = 0; k < later.length; k++)
                        if (distance(first[k], later[k]) > 16)
                            changed++;
                    most = Math.max(most, changed);
                }
                check(tag + ": it animates", most > 200, most + " px changed at most");
            }
            view(VIEW_B);
            waitTicks(6);
            picture("real-" + tag + "-world-back.png", size);
        } catch (Throwable t) {
            LOG.error("HologramJarCheck {} crashed", tag, t);
            check(tag + " ran to the end", false, t.toString());
            client(() -> {
                mc.setScreen(null);
                return null;
            });
        }
    }

    /** List, variant picker and footer at GUI scales 2 and 4, the hit boxes, and that every way out closes the jar. */
    private static void browserScreens(List<Path> jars) throws Exception {
        Minecraft mc = Minecraft.getInstance();
        Path create = jars.stream().filter(p -> p.getFileName().toString().startsWith("create")).findFirst().orElseThrow();
        view(VIEW_A);
        show(raised(emptyLayer(), VIEW_A));
        final HologramScreen editor = openEditor();
        for (int scale : new int[] { 2, 4 }) {
            client(() -> {
                mc.options.guiScale().set(scale);
                mc.resizeDisplay();
                return null;
            });
            waitTicks(6);
            HologramAssetScreen screen = dropJar(create);
            waitTicks(10);
            check("GUI scale " + scale + " is in effect", client(() -> (int) mc.getWindow().getGuiScale()) == scale,
                    client(() -> mc.getWindow().getGuiScale() + " at " + mc.getWindow().getWidth() + "x"
                            + mc.getWindow().getHeight()));
            screen("browser-gui" + scale + "-list.png");
            overlaps(screen, "scale " + scale + " list");
            check("scale " + scale + ": an entry with several looks can be picked",
                    pick(screen, "Blocks", "create:nixie_tube"), "not listed");
            client(() -> screen.devClick("Next look"));
            waitTicks(6);
            check("scale " + scale + ": the variant picker moves", client(() -> (int) field(screen, "jarVariant")) == 1,
                    client(() -> String.valueOf(field(screen, "jarVariant"))));
            screen("browser-gui" + scale + "-variant.png");
            overlaps(screen, "scale " + scale + " variant");
            // A footer with a long warning.
            client(() -> {
                set(screen, "jarPlaceHash", "0".repeat(64));
                set(screen, "jarWarnings", List.of(
                        "Missing texture othermod:block/a_very_long_texture_name (does it belong to another mod?)",
                        "Unsupported model loader example:loader"));
                return null;
            });
            screen("browser-gui" + scale + "-footer.png");
            overlaps(screen, "scale " + scale + " footer");

            // Esc leaves the jar, not the library.
            client(() -> screen.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0));
            waitTicks(6);
            check("scale " + scale + ": Esc leaves the jar", client(() -> field(screen, "jar") == null
                    && mc.screen == screen), String.valueOf(mc.screen));
            released(create, "Esc");
            screen("browser-gui" + scale + "-after-esc.png");
            check("scale " + scale + ": the library is not left filtered by the jar's search",
                    client(screen::devVisibleCount) > 0, "nothing shown");
            // Three category chips (with GeckoLib) are the widest header there is.
            Path ars = jars.stream().filter(p -> p.getFileName().toString().startsWith("ars")).findFirst().orElseThrow();
            dropJar(ars);
            check("scale " + scale + ": the GeckoLib chip is shown",
                    pick(screen, "GeckoLib", "ars_nouveau:geo/wixie.geo.json"), "not reachable");
            waitTicks(6);
            screen("browser-gui" + scale + "-gecko.png");
            overlaps(screen, "scale " + scale + " three chips");
            client(() -> screen.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0));
            waitTicks(6);
            released(ars, "Esc (GeckoLib jar)");

            // Drop on the library itself, then close the library.
            dropJar(create);
            client(() -> {
                screen.onClose();
                return null;
            });
            waitTicks(6);
            released(create, "closing the library");
            // Another screen replaces the library.
            HologramAssetScreen again = dropJar(create);
            client(() -> {
                mc.setScreen((Screen) field(again, "returnTo"));
                return null;
            });
            waitTicks(6);
            released(create, "another screen taking over");
        }
        client(() -> {
            mc.options.guiScale().set(2);
            mc.resizeDisplay();
            return null;
        });
        closeEditor(editor, false);
    }

    /** The jar can be renamed, which Windows refuses while the zip is open. */
    private static void released(Path jar, String after) {
        Path moved = jar.resolveSibling(jar.getFileName() + ".moved");
        String[] why = { "" };
        boolean free = waitFor(() -> {
            try {
                Files.move(jar, moved, StandardCopyOption.ATOMIC_MOVE);
                Files.move(moved, jar, StandardCopyOption.ATOMIC_MOVE);
                return true;
            } catch (IOException e) {
                why[0] = e.toString();
                return false;
            }
        }, 100);
        check("the jar file is released after " + after, free, why[0]);
    }

    private static void overlaps(HologramAssetScreen screen, String what) {
        List<String> bad = client(() -> {
            List<String> out = new ArrayList<>();
            int px0 = (int) field(screen, "px0"), py0 = (int) field(screen, "py0");
            int px1 = (int) field(screen, "px1"), py1 = (int) field(screen, "py1");
            List<int[]> boxes = new ArrayList<>();
            for (Object hit : (List<?>) field(screen, "hits"))
                boxes.add(new int[] { (int) field(hit, "x"), (int) field(hit, "y"), (int) field(hit, "w"),
                        (int) field(hit, "h") });
            for (var child : screen.children())
                if (child instanceof net.minecraft.client.gui.components.AbstractWidget w && w.visible)
                    boxes.add(new int[] { w.getX(), w.getY(), w.getWidth(), w.getHeight() });
            for (int i = 0; i < boxes.size(); i++) {
                int[] a = boxes.get(i);
                if (a[0] < px0 || a[1] < py0 || a[0] + a[2] > px1 || a[1] + a[3] > py1)
                    out.add("outside the panel: " + java.util.Arrays.toString(a));
                for (int j = i + 1; j < boxes.size(); j++) {
                    int[] b = boxes.get(j);
                    if (java.util.Arrays.equals(a, b))
                        continue;
                    if (a[0] < b[0] + b[2] && b[0] < a[0] + a[2] && a[1] < b[1] + b[3] && b[1] < a[1] + a[3])
                        out.add(java.util.Arrays.toString(a) + " over " + java.util.Arrays.toString(b));
                }
            }
            return out;
        });
        check("no control overlaps (" + what + ")", bad.isEmpty(), bad.toString());
    }

    // ---------------------------------------------------------------- plumbing

    private static <T> T client(Supplier<T> action) {
        return get(Minecraft.getInstance().submit(action));
    }

    private static <T> T onServer(Function<ServerPlayer, T> action) {
        Minecraft mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        return get(server.submit(() -> action.apply(server.getPlayerList().getPlayer(mc.player.getUUID()))));
    }

    private static <T> T get(CompletableFuture<T> future) {
        try {
            return future.get(90, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void waitTicks(int count) {
        int until = ticks + count;
        long deadline = System.currentTimeMillis() + 60_000;
        while (ticks < until) {
            if (System.currentTimeMillis() > deadline)
                throw new IllegalStateException("the client stopped ticking");
            pause();
        }
    }

    private static boolean waitFor(BooleanSupplier ready, int timeoutTicks) {
        int until = ticks + timeoutTicks;
        while (ticks < until) {
            if (client(ready::getAsBoolean))
                return true;
            waitTicks(1);
        }
        return false;
    }

    private static void pause() {
        try {
            Thread.sleep(5); // the driver thread only waits for the client's next tick
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    @Nullable
    private static Object field(Object target, String name) {
        try {
            return find(target.getClass(), name).get(target);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void set(Object target, String name, Object value) {
        try {
            find(target.getClass(), name).set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Field find(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                // look higher
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static Object call(Object target, String name) {
        try {
            for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass())
                for (Method m : c.getDeclaredMethods())
                    if (m.getName().equals(name) && m.getParameterCount() == 0) {
                        m.setAccessible(true);
                        return m.invoke(target);
                    }
            throw new NoSuchMethodException(name);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static synchronized void log(String line) {
        LOG.info("HologramJarCheck {}", line);
        REPORT.add(line);
        try {
            Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-jar-check.txt"),
                    REPORT, StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.error("report write failed", e);
        }
    }

    private static void check(String name, boolean ok, String detail) {
        if (!ok)
            failures++;
        log((ok ? "PASS " : "FAIL ") + name + (ok ? "" : "  -> " + detail));
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-jarcheck";
        Path dir = mc.gameDirectory.toPath().resolve("saves").resolve(world);
        if (Files.exists(dir)) {
            try (var walk = Files.walk(dir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
            } catch (IOException ignored) {
            }
        }
        var settings = new LevelSettings(world, GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(world, settings, new WorldOptions(0L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                        .value().createWorldDimensions(),
                new TitleScreen());
    }

    private HologramJarCheck() {
    }
}
