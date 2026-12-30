package dev.watdafawx.foxstweaks.client.dev;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.lwjgl.glfw.GLFW;

import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.client.wires.WiresScreen;
import dev.watdafawx.foxstweaks.dev.MeWorkshop;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.WireNet;
import dev.watdafawx.foxstweaks.wires.WireStore;
import dev.watdafawx.foxstweaks.wires.me.MeLink;
import dev.watdafawx.foxstweaks.wires.node.WireNodePlacement;
import dev.watdafawx.foxstweaks.wires.node.WireNodes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Dev-only check of wires with AE2, {@code build.bat runWiresMeShot} (game dir {@code run-wires-me-world/}: AE2, GuideME, Iris, Sodium). A
 * survival player with real clicks links the Wire Tool, gets a Wire Node from the ME storage and one by autocrafting, and sets a wire to
 * keep a chest stocked, which a real pattern provider, assembler and crafting CPU then do. Writes {@code foxstweaks-wires-me-world-check.txt}.
 */
public final class WiresMeShot {
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final List<String> REPORT = new ArrayList<>();
    private static final List<Step> STEPS = new ArrayList<>();
    private static boolean requested, finished;
    private static int next, wait = 40, failures;
    private static BlockPos base, chestA, chestB;
    private static MeWorkshop me;
    private static Vec3 gaze;
    /** What the server last answered, for {@link #until}. */
    private static volatile boolean answer;

    private interface Action {
        void run(Minecraft mc) throws Exception;
    }

    private interface OnServer {
        void run(ServerLevel level, ServerPlayer player, WireNet net) throws Exception;
    }

    private interface Asks {
        boolean of(ServerLevel level, ServerPlayer player, WireNet net) throws Exception;
    }

    private record Step(int ticks, Action action) {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener(WiresMeShot::onTick);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.RenderFrameEvent.Post event) -> WiresShot.frames++);
        script();
    }

    private static void step(int ticks, Action action) {
        STEPS.add(new Step(ticks, action));
    }

    private static void onTick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();

        if (finished)
            return;

        mc.options.pauseOnLostFocus = false;
        mc.getToasts().clear();

        if (!requested && mc.getOverlay() == null && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            requested = true;
            mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);
            mc.getWindow().setWindowed(1920, 1080);
            WiresShot.scale(mc, 3);
            var rules = new GameRules();
            rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
            rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
            mc.createWorldOpenFlows().createFreshLevel("wires_me_" + System.currentTimeMillis(),
                    new LevelSettings("wires", GameType.SURVIVAL, false, Difficulty.PEACEFUL, false, rules, WorldDataConfiguration.DEFAULT),
                    new WorldOptions(1L, false, false),
                    access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
        }

        if (mc.player == null || mc.level == null || next == 0 && !WiresShot.sized(mc))
            return;

        if (gaze != null) {
            var way = gaze.subtract(mc.player.getEyePosition());
            mc.player.setYRot((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
            mc.player.setXRot((float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())));
        }

        if (--wait > 0)
            return;

        try {
            if (next == STEPS.size()) {
                finish(mc);
                return;
            }

            var step = STEPS.get(next++);
            wait = step.ticks;
            step.action.run(mc);
        } catch (Throwable t) {
            LOG.error("wires and AE2 check failed at step {}", next, t);
            check("no exception at step " + next, false, t.toString());
            finish(mc);
        }
    }

    // ---- the script

    private static void script() {
        step(20, mc -> server(mc, WiresMeShot::build));
        until("the ME network runs", 200, (level, player, net) -> me.ready());
        step(10, mc -> server(mc, WiresMeShot::stock));
        until("and knows its patterns", 100, (level, player, net) -> me.knows(WireNodes.WIRE_NODE_ITEM.get()) && me.knows(Items.OAK_PLANKS));

        step(1, mc -> check("the window is 1920x1080", mc.getWindow().getWidth() == 1920 && mc.getWindow().getHeight() == 1080, mc.getWindow().getWidth() + "x" + mc.getWindow().getHeight()));

        // ---- the link
        walk(() -> me.point);
        step(1, mc -> check("shaders are on", WiresShot.shaders(), "off"));
        step(6, WiresShot::use);
        message("a click on an access point links the tool", "Linked. Missing Wire Nodes and upgrades now come from this ME storage.");
        shot("m01-linked");
        step(8, mc -> WiresShot.key(mc, GLFW.GLFW_KEY_E));
        step(4, mc -> {
            check("the client knows it", mc.screen instanceof InventoryScreen && MeLink.linked(mc.player), String.valueOf(mc.screen));
            var screen = (InventoryScreen) mc.screen;
            WiresShot.at(mc, new double[] { screen.getGuiLeft() + 16, screen.getGuiTop() + 150 });
        });
        shot("m02-tooltip");
        step(6, mc -> WiresShot.key(mc, GLFW.GLFW_KEY_ESCAPE));

        // ---- a node out of the storage, and one by crafting
        walk(() -> chestA);
        step(1, WiresShot::use);
        client("the menu opens", 100, mc -> mc.screen instanceof dev.watdafawx.foxstweaks.client.wires.WireWheelScreen);
        step(10, mc -> WiresShot.pick(mc, "Collect"));
        step(1, mc -> server(mc, (level, player, net) -> check("a Wire Node out of the ME storage", WireNodePlacement.findAt(level, chestA) != null
                && me.count(WireNodes.WIRE_NODE_ITEM.get()) == 0 && player.getInventory().countItem(WireNodes.WIRE_NODE_ITEM.get()) == 0, "" + me.count(WireNodes.WIRE_NODE_ITEM.get()))));
        shot("m03-node-from-me");
        sky();
        step(6, WiresShot::use);
        walk(() -> chestB);
        step(1, WiresShot::use);
        client("the menu opens", 100, mc -> mc.screen instanceof dev.watdafawx.foxstweaks.client.wires.WireWheelScreen);
        step(4, mc -> WiresShot.pick(mc, "Collect"));
        message("none left: it is crafted", "Crafting: Wire Node. It is put on when done. Then choose it again.");
        shot("m04-crafting-a-node");
        until("and put on when done", 400, (level, player, net) -> WireNodePlacement.findAt(level, chestB) != null);
        step(4, mc -> {
        });
        message("which is said", "Crafted and placed on Chest, in ");
        shot("m05-node-crafted");
        step(1, mc -> server(mc, (level, player, net) -> check("the other three of that craft are in the storage", me.count(WireNodes.WIRE_NODE_ITEM.get()) == 3,
                "" + me.count(WireNodes.WIRE_NODE_ITEM.get()))));

        // ---- the storage into the chest, by clicks
        walk(() -> me.face);
        step(1, WiresShot::use);
        client("the menu opens", 100, mc -> mc.screen instanceof dev.watdafawx.foxstweaks.client.wires.WireWheelScreen);
        step(8, mc -> WiresShot.pick(mc, "Send to"));
        walk(() -> chestB);
        step(6, WiresShot::use);
        message("the ME network sends to the chest", "ME Interface sends items to Chest.");
        shot("m06-linked-to-the-chest");
        sky();
        step(6, WiresShot::use);
        message("a click into the air ends it", "No longer sending from ME Interface.");
        step(1, WiresShot::use);
        client("the menu opens", 100, mc -> mc.screen instanceof dev.watdafawx.foxstweaks.client.wires.WireWheelScreen);
        step(6, mc -> WiresShot.pick(mc, "ME link"));
        shot("m06b-me-link");
        step(6, mc -> WiresShot.key(mc, GLFW.GLFW_KEY_BACKSPACE));
        step(10, mc -> WiresShot.pick(mc, "Chart"));
        step(4, mc -> {
            check("the chart opens", mc.screen instanceof WiresScreen, String.valueOf(mc.screen));
            var wire = WiresShot.screen(mc).devData().graph().wires().values().iterator().next();
            WiresShot.click(mc, WiresShot.screen(mc).devLine(wire.from(), wire.to()));
        });

        // ---- craft when out
        step(3, mc -> WiresShot.click(mc, WiresShot.window(mc).devFilter(0)));
        step(3, mc -> WiresShot.click(mc, WiresShot.part(mc, "typed")));
        step(2, mc -> WiresShot.type(mc, "minecraft:oak_planks"));
        step(6, mc -> WiresShot.key(mc, GLFW.GLFW_KEY_ENTER));
        step(3, mc -> WiresShot.away(mc));
        fits("m07-filter");
        shot("m07-filter");
        step(3, mc -> WiresShot.key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(3, mc -> WiresShot.at(mc, WiresShot.part(mc, "stock")));
        step(20, mc -> {
        });
        shot("m08-stock-tooltip");
        step(6, mc -> WiresShot.click(mc, WiresShot.part(mc, "stock")));
        step(2, mc -> WiresShot.type(mc, "64"));
        step(6, mc -> WiresShot.key(mc, GLFW.GLFW_KEY_ENTER));
        step(1, mc -> server(mc, (level, player, net) -> check("a stock of a stack", net.graph.wires().values().iterator().next().craft() == 64, "" + net.graph.wires().values())));
        step(3, mc -> WiresShot.away(mc));
        client("the chart says it is crafting", 200, mc -> status(mc) == Status.CRAFTING);
        fits("m09-crafting");
        shot("m09-crafting");
        until("the chest gets its 64 planks", 1500, (level, player, net) -> planks(level) == 64);
        client("and the chart says it has enough", 60, mc -> status(mc) == Status.STOCKED);
        shot("m10-stocked");
        step(2, mc -> server(mc, (level, player, net) -> {
            check("sixteen logs were used", me.count(Items.OAK_LOG) == 16 && me.count(Items.OAK_PLANKS) == 0, me.count(Items.OAK_LOG) + " " + me.count(Items.OAK_PLANKS));
            ((Container) level.getBlockEntity(chestB)).removeItem(0, 20);
        }));
        until("what is taken out is made again", 600, (level, player, net) -> planks(level) == 64 && me.busy() == 0);

        // ---- another amount, and nothing to make it from
        step(2, mc -> server(mc, (level, player, net) -> me.hold(Items.OAK_LOG, 0)));
        step(3, mc -> WiresShot.click(mc, WiresShot.part(mc, "stock")));
        step(2, mc -> ((io.github.watdafawx.foxui.KitEditBox) WiresShot.window(mc).dev("stock")).setValue(""));
        step(2, mc -> WiresShot.type(mc, "128"));
        step(6, mc -> WiresShot.key(mc, GLFW.GLFW_KEY_ENTER));
        step(3, mc -> WiresShot.away(mc));
        client("the chart says what is missing", 100, mc -> status(mc) == Status.MISSING);
        step(1, mc -> check("by name", WiresShot.screen(mc).devData().missing().values().stream().anyMatch(c -> c.getString().equals("Oak Log")), "" + WiresShot.screen(mc).devData().missing()));
        fits("m11-missing");
        shot("m11-missing");
        step(10, mc -> WiresShot.scale(mc, 4));
        fits("m12-scale-4");
        shot("m12-scale-4");
        step(10, mc -> WiresShot.scale(mc, 3));

        // ---- an upgrade that is crafted
        step(3, mc -> WiresShot.click(mc, WiresShot.part(mc, "upgrade")));
        client("the list says it can be crafted", 60, mc -> WiresShot.window(mc).devUpgrades() != null && WiresShot.window(mc).devUpgrades().isOpen()
                && WiresShot.upgrade(mc, Tier.IRON).active && !WiresShot.upgrade(mc, Tier.GOLD).active);
        step(16, mc -> WiresShot.at(mc, WiresShot.centre(WiresShot.upgrade(mc, Tier.IRON))));
        shot("m13-upgrade-list");
        step(6, mc -> WiresShot.click(mc, WiresShot.centre(WiresShot.upgrade(mc, Tier.IRON))));
        shot("m14-crafting-an-upgrade");
        until("an upgrade picked in the chart is crafted and put on", 400, (level, player, net) -> net.graph.wires().values().iterator().next().tier() == Tier.IRON);
        client("a faster wire still says what is missing", 100, mc -> status(mc) == Status.MISSING);
        step(6, mc -> WiresShot.away(mc));
        shot("m15-upgraded");
        step(3, mc -> WiresShot.key(mc, GLFW.GLFW_KEY_ESCAPE));
        step(3, mc -> WiresShot.key(mc, GLFW.GLFW_KEY_ESCAPE));
        fits("m16-overview");
        shot("m16-overview");
        step(6, mc -> mc.screen.onClose());

        // ---- off again
        walk(() -> me.point);
        shift(true);
        settle();
        step(1, WiresShot::use);
        settle();
        step(4, mc -> {
        });
        shift(false);
        message("Shift+click takes the link off", "No longer linked to an ME storage.");
        shot("m17-unlinked");
    }

    private static Status status(Minecraft mc) {
        return mc.screen instanceof WiresScreen || mc.screen instanceof dev.watdafawx.foxstweaks.client.wires.WireSettingsScreen
                ? WiresShot.screen(mc).devData().status().values().stream().findFirst().orElse(null) : null;
    }

    private static int planks(ServerLevel level) {
        return ((Container) level.getBlockEntity(chestB)).countItem(Items.OAK_PLANKS);
    }

    // ---- the world: the workshop with its access point to the south, where the player stands

    private static void build(ServerLevel level, ServerPlayer player, WireNet none) {
        level.setDayTime(5000);
        base = player.blockPosition();
        me = new MeWorkshop(level, base.offset(-3, 0, 3));
        me.build();
        chestA = base.offset(-5, 0, 5);
        chestB = base.offset(3, 0, 5);
        level.setBlockAndUpdate(chestA, Blocks.CHEST.defaultBlockState());
        level.setBlockAndUpdate(chestB, Blocks.CHEST.defaultBlockState());
        player.getInventory().setItem(0, new ItemStack(WireNodes.WIRE_TOOL_ITEM.get()));
        player.getInventory().selected = 0;
    }

    private static void stock(ServerLevel level, ServerPlayer player, WireNet none) {
        Item c = Items.COPPER_INGOT, r = Items.REDSTONE, i = Items.IRON_INGOT;
        me.patterns(me.craft("foxstweaks:wire_node", null, c, null, c, r, c, null, c, null),
                me.craft("foxstweaks:wire_upgrade_iron", c, i, c, i, r, i, c, i, c),
                me.craft("minecraft:oak_planks", Items.OAK_LOG, null, null, null, null, null, null, null, null));
        me.hold(WireNodes.WIRE_NODE_ITEM.get(), 1);
        me.hold(c, 64);
        me.hold(r, 64);
        me.hold(i, 64);
        me.hold(Items.OAK_LOG, 32);
    }

    // ---- steps

    /** South of a block, looking at it. The server moves the player: it refuses a client's jump past the other blocks. */
    private static void walk(Supplier<BlockPos> to) {
        step(10, mc -> {
            var at = to.get();
            gaze = Vec3.atCenterOf(at);
            server(mc, (level, player, net) -> player.connection.teleport(at.getX() + 0.5, at.getY(), at.getZ() + 3.3, player.getYRot(), player.getXRot()));
        });
    }

    private static void sky() {
        step(6, mc -> gaze = mc.player.getEyePosition().add(0, 4, -3));
    }

    /** Until some frames were drawn: the frame acts on the button, and Shift has to be down then. */
    private static void settle() {
        var until = new long[1];
        step(2, mc -> until[0] = 0);
        step(1, mc -> {
            if (until[0] == 0)
                until[0] = WiresShot.frames + 4;

            if (WiresShot.frames < until[0])
                next--;
        });
    }

    private static void shift(boolean down) {
        step(3, mc -> mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.glfwGetKeyScancode(GLFW.GLFW_KEY_LEFT_SHIFT), down ? 1 : 0, 0));
    }

    private static void until(String name, int ticks, Asks done) {
        step(1, mc -> answer = false);
        client(name, ticks, mc -> {
            server(mc, (level, player, net) -> answer |= done.of(level, player, net));
            return answer;
        });
    }

    private static void client(String name, int ticks, Predicate<Minecraft> done) {
        var left = new int[] { ticks };
        step(1, mc -> {
            var ok = done.test(mc);

            if (ok || left[0]-- <= 0)
                check(name, ok, "not after " + ticks + " ticks");
            else
                next--;
        });
    }

    private static void server(Minecraft mc, OnServer task) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> {
            try {
                var player = server.getPlayerList().getPlayers().getFirst();
                task.run(player.serverLevel(), player, WireStore.get(server).currentOf(player));
            } catch (Throwable t) {
                LOG.error("wires and AE2 check: server task failed", t);
                check("server task", false, t.toString());
            }
        });
    }

    private static void message(String name, String start) {
        step(1, mc -> {
            var field = Gui.class.getDeclaredField("overlayMessageString");
            field.setAccessible(true);
            var text = field.get(mc.gui) instanceof Component c ? c.getString() : "nothing";
            check(name, text.startsWith(start), text);
        });
    }

    private static void fits(String where) {
        step(1, mc -> {
            var wrong = WiresShot.wrong(mc);
            check(where + ": all on screen, nothing overlaps", wrong.isEmpty(), String.join("; ", wrong));
        });
    }

    private static void shot(String name) {
        step(4, mc -> Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), m -> {
        }));
    }

    private static synchronized void check(String name, boolean ok, String detail) {
        if (!ok)
            failures++;

        REPORT.add((ok ? "PASS " : "FAIL ") + name + (ok ? "" : " (" + detail + ")"));
        LOG.info("Wires and AE2 check: {}", REPORT.getLast());
    }

    private static void finish(Minecraft mc) {
        finished = true;
        REPORT.add(failures == 0 ? "ALL PASS" : failures + " FAILED");

        try {
            Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-wires-me-world-check.txt"), REPORT);
        } catch (Exception e) {
            LOG.error("could not write the report", e);
        }

        mc.stop();
    }

    private WiresMeShot() {
    }
}
