package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.HologramBlockEntities;
import dev.watdafawx.foxstweaks.client.HologramClient;
import dev.watdafawx.foxstweaks.client.HologramRenderer;
import dev.watdafawx.foxstweaks.client.compat.ImmersiveFurnitureClientCompat;
import dev.watdafawx.foxstweaks.compat.ImmersiveFurnitureCompat;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.HologramStates;
import dev.watdafawx.foxstweaks.hologram.Holograms;
import net.conczin.immersive_furniture.block.BaseFurnitureBlock;
import net.conczin.immersive_furniture.block.Blocks;
import net.conczin.immersive_furniture.block.FurnitureProxyBlock;
import net.conczin.immersive_furniture.block.entity.FurnitureBlockEntity;
import net.conczin.immersive_furniture.data.FurnitureData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Vector3f;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Dev-only check for Immersive Furniture hologram integration.
 * Needs {@code immersive_furniture-*.jar} in {@code run-hologram-furniture/mods/}.
 *
 * <p>Run with {@code build.bat runHologramFurnitureCheck} on rig. Report:
 * {@code run-hologram-furniture/foxstweaks-hologram-furniture-check.txt}.
 */
public final class HologramFurnitureCheck {
    private static final Logger LOG = LogUtils.getLogger();

    private record Step(int waitTicks, Runnable run) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static int failures;
    private static boolean worldRequested;
    private static int tick;
    private static int nextAt;
    private static int index;
    private static String holoId;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(HologramFurnitureCheck::onTick);
    }

    private static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);
        if (mc.screen instanceof AccessibilityOnboardingScreen) {
            mc.setScreen(new TitleScreen());
            return;
        }
        if (mc.level == null) {
            if (!worldRequested && mc.screen instanceof TitleScreen) {
                worldRequested = true;
                createWorld(mc);
            }
            return;
        }
        if (STEPS.isEmpty()) {
            buildSteps();
            nextAt = tick + 40;
            return;
        }
        if (tick++ < nextAt || index >= STEPS.size())
            return;
        Step step = STEPS.get(index++);
        try {
            step.run().run();
        } catch (Throwable t) {
            LOG.error("HologramFurnitureCheck crashed", t);
            fail("step " + index + " threw " + t);
            finish();
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks();
    }

    private static void buildSteps() {
        add(0, () -> {
            check("immersive_furniture mod loaded", ModList.get().isLoaded("immersive_furniture"), "not loaded");
            onServer(player -> {
                var level = player.serverLevel();
                BlockPos basePos = new BlockPos(0, -60, 0);
                BlockPos proxyPos = new BlockPos(0, -59, 0);
                BlockPos holoPos = new BlockPos(2, -60, 0);

                // Place a real EntityFurnitureBlock with a custom multi-element chair/table model.
                BlockState baseState = Blocks.FURNITURE_ENTITY.defaultBlockState()
                        .setValue(BaseFurnitureBlock.FACING, Direction.SOUTH);
                level.setBlock(basePos, baseState, 3);
                if (level.getBlockEntity(basePos) instanceof FurnitureBlockEntity fbe) {
                    FurnitureData data = new FurnitureData();
                    data.name = "Test Table";
                    var top = new FurnitureData.Element();
                    top.from = new Vector3f(1, 12, 1);
                    top.to = new Vector3f(15, 15, 15);
                    top.type = FurnitureData.ElementType.ELEMENT;
                    top.color = 0xCC8844;
                    data.elements.add(top);

                    var leg = new FurnitureData.Element();
                    leg.from = new Vector3f(6, 0, 6);
                    leg.to = new Vector3f(10, 12, 10);
                    leg.type = FurnitureData.ElementType.ELEMENT;
                    leg.color = 0x664422;
                    data.elements.add(leg);

                    data.dirty();
                    fbe.setData(data);
                    fbe.setChanged();
                }

                // Place a FurnitureProxyBlock above it pointing down to basePos (offset y=1 -> base = pos - (0,1,0)).
                BlockState proxyState = Blocks.FURNITURE_PROXY.defaultBlockState()
                        .setValue(FurnitureProxyBlock.OFFSET_X, 0)
                        .setValue(FurnitureProxyBlock.OFFSET_Y, 1)
                        .setValue(FurnitureProxyBlock.OFFSET_Z, 0)
                        .setValue(FurnitureProxyBlock.FACING, Direction.SOUTH);
                level.setBlock(proxyPos, proxyState, 3);

                // Verify proxy resolves to basePos.
                BlockPos resolved = ImmersiveFurnitureCompat.resolveBasePos(level, proxyPos, proxyState);
                check("proxy resolves to base furniture block", resolved.equals(basePos),
                        "resolved=" + resolved + " expected=" + basePos);

                // Create hologram from resolved base block (exact wand flow).
                BlockState shown = level.getBlockState(resolved);
                HologramSpec created = Holograms.create(level, holoPos, shown, resolved, player);
                holoId = created.id();

                // Also place a 3x1x1 stretched glass hologram in Frame (9-slice) mode above to visually verify crisp edges.
                HologramSpec glass = Holograms.create(level, new BlockPos(1, -58, 0),
                        net.minecraft.world.level.block.Blocks.GLASS.defaultBlockState(), null, player);
                HologramLayer gl = glass.primaryLayer();
                if (gl != null) {
                    var props = new java.util.LinkedHashMap<>(gl.props());
                    props.put(dev.watdafawx.foxstweaks.client.HologramBlockStretch.PROP,
                            dev.watdafawx.foxstweaks.client.HologramBlockStretch.MODE_SLICE);
                    Holograms.save(level, glass.withLayer(0, gl.withProps(props).withStretch(3.0F, 1.0F, 1.0F)));
                }

                // Position player facing both the real furniture, its hologram, and the 9-slice glass case.
                player.teleportTo(level, 1.5, -60.0, 4.5, 180.0F, 0.0F);
                return null;
            });
        });
        add(30, () -> {
            HologramSpec synced = HologramClient.specs().stream()
                    .filter(s -> s.id().equals(holoId)).findFirst().orElse(null);
            check("furniture hologram synced to client", synced != null, "null");
            if (synced != null) {
                HologramLayer layer = synced.primaryLayer();
                BlockState st = layer == null ? null : HologramStates.resolve(layer.id(), layer.props());
                check("hologram block recognized as Immersive Furniture",
                        st != null && ImmersiveFurnitureClientCompat.isFurniture(st), String.valueOf(st));
                var be = HologramBlockEntities.get(synced);
                check("hologram cached FurnitureBlockEntity with data",
                        be instanceof FurnitureBlockEntity fbe && fbe.getData() != null
                                && !fbe.getData().elements.isEmpty(),
                        "be=" + be);
            }
            check("furniture hologram rendered in world",
                    HologramRenderer.lastDrawnBlockEntityCount() > 0,
                    "drawnBEs=" + HologramRenderer.lastDrawnBlockEntityCount());
            var listed = ImmersiveFurnitureClientCompat.listFurniture();
            var found = listed.stream().filter(f -> "Test Table".equals(f.name())).findFirst().orElse(null);
            check("furniture picker catalog finds Test Table with FurnitureHash",
                    found != null && found.beData().contains(FurnitureBlockEntity.FURNITURE_HASH),
                    "count=" + listed.size());
            shot("furniture-hologram.png");
        });
        add(5, HologramFurnitureCheck::finish);
    }

    private static void createWorld(Minecraft mc) {
        String folder = "foxstweaks-furniturecheck";
        Path saves = mc.gameDirectory.toPath().resolve("saves").resolve(folder);
        try {
            if (Files.exists(saves)) {
                try (var walk = Files.walk(saves)) {
                    walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                        try { Files.deleteIfExists(p); } catch (IOException ignored) {}
                    });
                }
            }
        } catch (IOException ignored) {
        }
        LevelSettings settings = new LevelSettings(folder, GameType.CREATIVE, false, Difficulty.PEACEFUL,
                true, new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(folder, settings, new WorldOptions(1L, false, false),
                reg -> reg.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                mc.screen);
    }

    private static <T> T onServer(Function<ServerPlayer, T> fn) {
        Minecraft mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (server == null)
            throw new IllegalStateException("no integrated server");
        return server.submit(() -> {
            ServerPlayer p = server.getPlayerList().getPlayers().get(0);
            return fn.apply(p);
        }).join();
    }

    private static void shot(String name) {
        Minecraft mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), msg -> {});
    }

    private static void add(int waitTicks, Runnable run) {
        STEPS.add(new Step(waitTicks, run));
    }

    private static void check(String name, boolean ok, String detail) {
        String line = (ok ? "PASS " : "FAIL ") + name + (ok ? "" : " (" + detail + ")");
        REPORT.add(line);
        LOG.info("HologramFurnitureCheck {}", line);
        if (!ok)
            failures++;
    }

    private static void fail(String msg) {
        check(msg, false, msg);
    }

    private static void finish() {
        String verdict = failures == 0 ? "RESULT PASS" : "RESULT FAIL (" + failures + ")";
        REPORT.add(verdict);
        LOG.info("HologramFurnitureCheck {}", verdict);
        Path out = Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-hologram-furniture-check.txt");
        try {
            Files.write(out, REPORT);
        } catch (IOException e) {
            LOG.error("Failed writing report", e);
        }
        Minecraft.getInstance().stop();
    }

    private HologramFurnitureCheck() {
    }
}
