package dev.watdafawx.foxstweaks.client.dev;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.client.lnet.LnetClient;
import dev.watdafawx.foxstweaks.client.lnet.LnetMapScreen;
import dev.watdafawx.foxstweaks.lnet.LnetNetwork;
import me.almana.logisticsnetworks.client.screen.NodeEditorScreen;
import me.almana.logisticsnetworks.data.ChannelMode;
import me.almana.logisticsnetworks.data.IoSide;
import me.almana.logisticsnetworks.data.LogisticsNetwork;
import me.almana.logisticsnetworks.data.NetworkRegistry;
import me.almana.logisticsnetworks.entity.LogisticsNodeEntity;
import me.almana.logisticsnetworks.registration.Registration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Dev-only check of Fox's screens for Logistics Networks; {@code build.bat runLnetCheck} (game dir {@code run-lnet/}).
 * Builds a small network, then uses the panel and the map with real mouse input. Writes
 * {@code foxstweaks-lnet-check.txt} and quits.
 */
public final class LnetCheck {
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final List<String> REPORT = new ArrayList<>();
    private static LogisticsNodeEntity smallOre, smallFurnace, bigOre, bigFuel, bigFurnace, bigBarrel;
    private static boolean requested, finished;
    private static int tick, failures;
    private static BlockPos base;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(LnetCheck::onTick);
    }

    private static void onTick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();

        if (finished)
            return;

        mc.options.pauseOnLostFocus = false;

        if (!requested && mc.getOverlay() == null && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            requested = true;
            mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0);
            mc.options.guiScale().set(3);
            mc.resizeDisplay();
            var rules = new GameRules();
            rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
            mc.createWorldOpenFlows().createFreshLevel("lnet_" + System.currentTimeMillis(),
                    new LevelSettings("lnet", GameType.CREATIVE, false, Difficulty.PEACEFUL, true, rules, WorldDataConfiguration.DEFAULT),
                    new WorldOptions(1L, false, false),
                    access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                    mc.screen);
        }

        if (mc.player == null || mc.level == null) {
            if (tick > 0) {
                check("still in the world at tick " + tick, false, String.valueOf(mc.screen));
                finish(mc);
            }

            return;
        }

        try {
            run(mc, tick++);
        } catch (Throwable t) {
            LOG.error("lnet check failed at tick {}", tick, t);
            check("no exception", false, t.toString());
            finish(mc);
        }
    }

    private static LnetMapScreen map(Minecraft mc) {
        return (LnetMapScreen) mc.screen;
    }

    private static void run(Minecraft mc, int t) throws Exception {
        if (t == 60)
            server(mc, (level, player) -> {
                base = player.blockPosition();
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Registration.WRENCH.get()));
                small(level, player);
                big(level, player);
            });
        // ---- the small setup: ore chest + fuel chest -> furnace -> barrel
        else if (t == 270)
            LnetClient.openMap(Optional.of(smallOre.getNetworkId()));
        else if (t == 320) {
            var arrows = map(mc).devArrows();
            check("small: both chests feed the furnace, the furnace feeds the barrel", arrows.size() == 3
                    && arrows.stream().filter("Chest>Furnace"::equals).count() == 2 && arrows.contains("Furnace>Barrel"),
                    String.valueOf(arrows));
            move(mc, 4, 4);
        } else if (t == 330)
            shot(mc, "a3-flow");
        else if (t == 340) {
            mc.screen.onClose();
            PacketDistributor.sendToServer(new LnetNetwork.Open(smallFurnace.getUUID(), 0));
        } else if (t == 400) {
            check("a node opens from the picture", mc.screen instanceof NodeEditorScreen, String.valueOf(mc.screen));
            move(mc, 4, 4);
        } else if (t == 420) {
            // Map button, toggle and channel list.
            fits(mc, "small node screen", 3);
            shot(mc, "a4-node-line");
        }
        else if (t == 425)
            mc.player.closeContainer();
        // ---- scaled up
        else if (t == 610)
            LnetClient.openMap(Optional.of(bigOre.getNetworkId()));
        else if (t == 660) {
            var arrows = map(mc).devArrows();
            check("big: eight furnaces are one box", arrows.contains("Chest>8x Furnace") && arrows.contains("8x Furnace>Barrel"),
                    String.valueOf(arrows));
            check("big: blast furnaces are their own box", arrows.contains("4x Blast Furnace>Barrel"), String.valueOf(arrows));
            move(mc, 4, 4);
        } else if (t == 670)
            shot(mc, "b3-flow");
        else if (t == 672) {
            var places = map(mc).devPlaces();
            check("big: boxes with the same title say where they are", places.stream().allMatch(p -> !p.isEmpty())
                    && places.stream().distinct().count() >= 4, String.valueOf(places));
            var cog = map(mc).devDisplay().devTrigger();
            mc.screen.mouseClicked(cog.getX() + 5, cog.getY() + 5, 0);
            check("big: the cog opens the display menu", map(mc).devDisplay().popover.isOpen(), "closed");
        } else if (t == 676) {
            shot(mc, "b3-flow-display");
            map(mc).devDisplay().popover.close();
        }
        else if (t == 680)
            map(mc).devOpen("8x Furnace");
        else if (t == 700) {
            shot(mc, "b4-flow-box-open");
            mc.screen.onClose();
        } else if (t == 710)
            server(mc, (level, player) -> {
                check("small: the barrel really gets iron", holds(level, at(3, 0, 0), Items.IRON_INGOT), "no ingots");
                check("big: the barrel really gets iron and gold", holds(level, at(10, 0, 43), Items.IRON_INGOT)
                        && holds(level, at(10, 0, 43), Items.GOLD_INGOT), "missing");
            });
        // ---- the same with names, as the player would set them
        else if (t == 720) {
            PacketDistributor.sendToServer(new LnetNetwork.Rename(bigOre.getUUID(), "Iron ore"));
            PacketDistributor.sendToServer(new LnetNetwork.Rename(bigFuel.getUUID(), "Fuel"));
            PacketDistributor.sendToServer(new LnetNetwork.Rename(bigBarrel.getUUID(), "Ingots"));
            server(mc, (level, player) -> {
                var network = NetworkRegistry.get(level).getNetwork(bigOre.getNetworkId());
                network.setChannelName(0, "Ore in");
                network.setChannelName(2, "Fuel in");
                network.setChannelName(1, "Out");
                lookFrom(level, player, at(2.0, 2.0, 42.5), bigFurnace.getAttachedPos());
            });
        }
        else if (t == 810)
            LnetClient.openMap(Optional.of(bigOre.getNetworkId()));
        else if (t == 870) {
            var arrows = map(mc).devArrows();
            check("names show once set", arrows.contains("Iron ore>8x Furnace") && arrows.contains("8x Furnace>Ingots"),
                    String.valueOf(arrows));
            move(mc, 4, 4);
        } else if (t == 880)
            shot(mc, "c2-named-flow");
        else if (t == 890) {
            mc.screen.onClose();
            server(mc, (level, player) -> busy(level, player, bigFurnace));
        } else if (t == 920)
            PacketDistributor.sendToServer(new LnetNetwork.Open(bigFurnace.getUUID(), 1));
        else if (t >= 930 && t < 970
                && (net.neoforged.fml.ModList.get().isLoaded("jei") || net.neoforged.fml.ModList.get().isLoaded("emi"))) {
            if (t % 5 == 0)
                move(mc, mc.getWindow().getGuiScaledWidth() - 140 + (t - 930) / 5 * 18, 60);
            else if (t % 5 == 2)
                key(mc, org.lwjgl.glfw.GLFW.GLFW_KEY_A);
        }
        else if (t == 980)
            move(mc, 4, 4);
        else if (t == 1000) {
            fits(mc, "busy node screen", 3);
            shot(mc, "d1-busy-node");
        }
        // ---- pointing at another tab previews it
        else if (t == 1010) {
            var screen = (AbstractContainerScreen<?>) mc.screen;
            move(mc, screen.getGuiLeft() + 10 + 2 * 26 + 12, screen.getGuiTop() + 30);
        } else if (t == 1030)
            shot(mc, "e1-tab-hover");
        // ---- a row of the list switches to its channel
        else if (t == 1031) {
            var at = LnetClient.devRow(2);
            move(mc, at[0], at[1]);
        } else if (t == 1033)
            button(mc, 0);
        else if (t == 1035) {
            check("a row switches the channel", ((NodeEditorScreen<?>) mc.screen).getSelectedChannel() == 2,
                    String.valueOf(((NodeEditorScreen<?>) mc.screen).getSelectedChannel()));
            shot(mc, "f1-list-row");
        } else if (t == 1036) {
            var at = LnetClient.devRow(1);
            move(mc, at[0], at[1]);
        } else if (t == 1038)
            button(mc, 0);
        // ---- the picture opens on where the player was
        else if (t == 1040) {
            var at = LnetClient.devMapButton(mc.screen);
            move(mc, at[0], at[1]);
        } else if (t == 1045)
            button(mc, 0);
        else if (t == 1050)
            move(mc, 4, 4);
        else if (t == 1090) {
            var lit = mc.screen instanceof LnetMapScreen map ? map.devLit() : null;
            check("the picture lights the channel the player came from",
                    lit != null && lit.equals(java.util.List.of("Smelters>Ingots")), String.valueOf(lit));
            shot(mc, "e2-flow-from-node");
        } else if (t == 1100)
            mc.screen.onClose();
        // ---- the far end of the line is a click away
        else if (t == 1120) {
            var at = LnetClient.devLink();
            move(mc, at[0], at[1]);
        } else if (t == 1140)
            shot(mc, "e3-line-hover");
        else if (t == 1145) {
            // Again: the real mouse of the machine may have moved since.
            var at = LnetClient.devLink();
            move(mc, at[0], at[1]);
            button(mc, 0);
        }
        else if (t == 1200) {
            var menu = mc.player.containerMenu;
            check("clicking the far end opens it", menu instanceof me.almana.logisticsnetworks.menu.NodeMenu node
                    && node.getNode().getUUID().equals(bigBarrel.getUUID()), String.valueOf(menu));
            move(mc, 4, 4);
        } else if (t == 1210)
            shot(mc, "e4-jumped");
        // ---- the computer is left alone
        else if (t == 1220) {
            mc.player.closeContainer();
            server(mc, (level, player) -> {
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                level.setBlockAndUpdate(at(0, 0, -5), Registration.COMPUTER_BLOCK.get().defaultBlockState());
                lookFrom(level, player, at(0, 0, -3), at(0, 0, -5));
            });
        } else if (t == 1260) {
            BlockPos pos = at(0, 0, -5);
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                    new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(pos), Direction.SOUTH, pos, false));
        } else if (t == 1320) {
            check("the computer opens its own screen", mc.screen != null
                    && mc.screen.getClass().getSimpleName().equals("ComputerScreen"), String.valueOf(mc.screen));
            check("with a Flow button beside it", mc.screen instanceof AbstractContainerScreen<?>
                    && LnetClient.devMapButton(mc.screen) != null, String.valueOf(mc.screen));
            move(mc, 4, 4);
        } else if (t == 1330) {
            fits(mc, "computer screen", 2);
            shot(mc, "e5-computer");
        }
        else if (t == 1340)
            finish(mc);
    }

    /** Fox's widgets are all there, inside the screen, and on neither each other nor the mod's window. */
    private static void fits(Minecraft mc, String where, int expected) {
        var screen = (AbstractContainerScreen<?>) mc.screen;
        var areas = LnetClient.covered(screen);
        var window = new Rect2i(screen.getGuiLeft(), screen.getGuiTop(), screen.getXSize(), screen.getYSize());
        List<String> wrong = new ArrayList<>();

        if (areas.size() != expected)
            wrong.add(areas.size() + " widgets, expected " + expected);

        for (int i = 0; i < areas.size(); i++) {
            var a = areas.get(i);

            if (a.getWidth() <= 0 || a.getHeight() <= 0 || a.getX() < 0 || a.getY() < 0
                    || a.getX() + a.getWidth() > screen.width || a.getY() + a.getHeight() > screen.height)
                wrong.add("off screen: " + text(a) + " in " + screen.width + "x" + screen.height);

            if (overlap(a, window))
                wrong.add("on the mod's window: " + text(a) + " over " + text(window));

            for (int j = i + 1; j < areas.size(); j++)
                if (overlap(a, areas.get(j)))
                    wrong.add("overlap: " + text(a) + " and " + text(areas.get(j)));
        }

        check("Fox's widgets fit the " + where, wrong.isEmpty(), String.join("; ", wrong));
    }

    private static boolean overlap(Rect2i a, Rect2i b) {
        return a.getX() < b.getX() + b.getWidth() && b.getX() < a.getX() + a.getWidth()
                && a.getY() < b.getY() + b.getHeight() && b.getY() < a.getY() + a.getHeight();
    }

    private static String text(Rect2i r) {
        return "[" + r.getX() + "," + r.getY() + " " + r.getWidth() + "x" + r.getHeight() + "]";
    }

    private static void busy(ServerLevel level, ServerPlayer player, LogisticsNodeEntity node) {
        node.setNodeLabel("Smelters");
        NetworkRegistry.get(level).getNetwork(node.getNetworkId()).setChannelName(4, "Power");
        var out = node.getChannel(1);
        out.setName("Out");
        var filter = upgrade("medium_filter");
        me.almana.logisticsnetworks.filter.FilterItemData.addItem(filter, new ItemStack(Items.IRON_INGOT));
        me.almana.logisticsnetworks.filter.FilterItemData.addItem(filter, new ItemStack(Items.GOLD_INGOT));
        out.setFilterItem(0, filter);
        out.setPriority(5);
        out.setTickDelay(5);
        node.getChannel(0).setName("Ore in");
        node.getChannel(2).setName("Fuel in");
        var power = node.getChannel(4);
        power.setName("Power");
        power.setEnabled(true);
        power.setMode(ChannelMode.IMPORT);
        power.setTypes(me.almana.logisticsnetworks.data.ChannelType.ENERGY.bit());
        node.setUpgradeItem(0, upgrade("netherite_upgrade"));
        node.setUpgradeItem(1, upgrade("dimensional_upgrade"));
        NetworkRegistry.get(level).invalidateNetwork(node.getNetworkId());
    }

    private static ItemStack upgrade(String name) {
        return new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM
                .get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("logisticsnetworks", name)));
    }

    private static BlockPos at(double x, double y, double z) {
        return base.offset((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
    }

    private static boolean holds(ServerLevel level, BlockPos pos, net.minecraft.world.item.Item item) {
        return level.getBlockEntity(pos) instanceof Container container && container.hasAnyMatching(s -> s.is(item));
    }

    private static void lookFrom(ServerLevel level, ServerPlayer player, BlockPos from, BlockPos target) {
        Vec3 feet = Vec3.atBottomCenterOf(from);
        Vec3 way = Vec3.atCenterOf(target).subtract(feet.add(0, player.getEyeHeight(), 0));
        float yaw = (float) Math.toDegrees(Math.atan2(-way.x, way.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(way.y, Math.hypot(way.x, way.z)));
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        player.teleportTo(level, feet.x, feet.y, feet.z, yaw, pitch);
    }

    private static void small(ServerLevel level, ServerPlayer player) {
        var network = NetworkRegistry.get(level).createNetwork("Smelting", player.getUUID());
        smallOre = chest(level, player, network, at(-3, 0, -1), Items.RAW_IRON, 0);
        chest(level, player, network, at(-3, 0, 1), Items.COAL, 2);
        smallFurnace = furnace(level, player, network, at(0, 0, 0), Blocks.FURNACE, 0);
        node(level, player, network, Blocks.BARREL, at(3, 0, 0), new Wire(1, false, IoSide.ALL));
        NetworkRegistry.get(level).invalidateNetwork(network.getId());
    }

    private static void big(ServerLevel level, ServerPlayer player) {
        var network = NetworkRegistry.get(level).createNetwork("Smeltery", player.getUUID());
        bigOre = chest(level, player, network, at(0, 0, 40), Items.RAW_IRON, 0);
        bigFuel = chest(level, player, network, at(0, 0, 43), Items.COAL, 2);
        chest(level, player, network, at(0, 0, 33), Items.RAW_GOLD, 3);

        for (int i = 0; i < 8; i++) {
            var furnace = furnace(level, player, network, at(5, 0, 36 + i * 2), Blocks.FURNACE, 0);

            if (i == 3)
                bigFurnace = furnace;
        }

        for (int i = 0; i < 4; i++)
            furnace(level, player, network, at(5, 0, 27 + i * 2), Blocks.BLAST_FURNACE, 3);

        bigBarrel = node(level, player, network, Blocks.BARREL, at(10, 0, 43), new Wire(1, false, IoSide.ALL));
        NetworkRegistry.get(level).invalidateNetwork(network.getId());
    }

    private record Wire(int channel, boolean send, IoSide side) {
    }

    private static LogisticsNodeEntity chest(ServerLevel level, ServerPlayer player, LogisticsNetwork network, BlockPos pos,
            net.minecraft.world.item.Item contents, int channel) {
        var node = node(level, player, network, Blocks.CHEST, pos, new Wire(channel, true, IoSide.ALL));
        var chest = (Container) level.getBlockEntity(pos);

        for (int i = 0; i < chest.getContainerSize(); i++)
            chest.setItem(i, new ItemStack(contents, 64));

        return node;
    }

    /** Takes ore on top, fuel on the side and gives ingots from below, as a furnace does. */
    private static LogisticsNodeEntity furnace(ServerLevel level, ServerPlayer player, LogisticsNetwork network, BlockPos pos,
            Block block, int oreChannel) {
        return node(level, player, network, block, pos, new Wire(oreChannel, false, IoSide.UP), new Wire(2, false, IoSide.NORTH),
                new Wire(1, true, IoSide.DOWN));
    }

    private static LogisticsNodeEntity node(ServerLevel level, ServerPlayer player, LogisticsNetwork network, Block block,
            BlockPos pos, Wire... wires) {
        level.setBlockAndUpdate(pos, block.defaultBlockState());
        var node = new LogisticsNodeEntity(Registration.LOGISTICS_NODE.get(), level, pos);
        node.setOwnerUUID(player.getUUID());
        node.setValid(true);
        node.setNetworkId(network.getId());
        node.setNetworkName(network.getName());

        for (Wire wire : wires) {
            var channel = node.getChannel(wire.channel);
            channel.setEnabled(true);
            channel.setMode(wire.send ? ChannelMode.EXPORT : ChannelMode.IMPORT);
            channel.setIoSide(wire.side);
        }

        level.addFreshEntity(node);
        network.addNode(node.getUUID());
        return node;
    }

    private interface OnServer {
        void run(ServerLevel level, ServerPlayer player) throws Exception;
    }

    private static void server(Minecraft mc, OnServer task) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> {
            try {
                task.run(server.overworld(), server.getPlayerList().getPlayers().get(0));
            } catch (Throwable t) {
                LOG.error("lnet check: server task failed", t);
                check("server task", false, t.toString());
            }
        });
    }

    /** Real input, through the handlers GLFW itself calls. */
    private static void move(Minecraft mc, double x, double y) throws Exception {
        var window = mc.getWindow();
        var method = net.minecraft.client.MouseHandler.class.getDeclaredMethod("onMove", long.class, double.class, double.class);
        method.setAccessible(true);
        method.invoke(mc.mouseHandler, window.getWindow(), x * window.getScreenWidth() / window.getGuiScaledWidth(),
                y * window.getScreenHeight() / window.getGuiScaledHeight());
    }

    private static void button(Minecraft mc, int button) throws Exception {
        var method = net.minecraft.client.MouseHandler.class.getDeclaredMethod("onPress", long.class, int.class, int.class, int.class);
        method.setAccessible(true);
        method.invoke(mc.mouseHandler, mc.getWindow().getWindow(), button, 1, 0);
        method.invoke(mc.mouseHandler, mc.getWindow().getWindow(), button, 0, 0);
    }

    private static void key(Minecraft mc, int key) {
        var window = mc.getWindow().getWindow();
        int scan = org.lwjgl.glfw.GLFW.glfwGetKeyScancode(key);
        mc.keyboardHandler.keyPress(window, key, scan, 1, 0);
        mc.keyboardHandler.keyPress(window, key, scan, 0, 0);
    }

    private static void shot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), m -> {
        });
    }

    private static synchronized void check(String name, boolean ok, String detail) {
        if (!ok)
            failures++;

        REPORT.add((ok ? "PASS " : "FAIL ") + name + (ok ? "" : " (" + detail + ")"));
        LOG.info("Lnet check: {}", REPORT.getLast());
    }

    private static void finish(Minecraft mc) {
        finished = true;
        REPORT.add(failures == 0 ? "ALL PASS" : failures + " FAILED");

        try {
            Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-lnet-check.txt"), REPORT);
        } catch (Exception e) {
            LOG.error("could not write the lnet report", e);
        }

        mc.stop();
    }
}
