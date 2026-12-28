package dev.watdafawx.foxstweaks.client.dev;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.upgrades.IUpgradeableObject;
import appeng.blockentity.grid.AENetworkedPoweredBlockEntity;
import appeng.core.definitions.AEItems;
import appeng.menu.AEBaseMenu;
import appeng.menu.SlotSemantics;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.dev.MeWorkshop;
import dev.watdafawx.foxstweaks.quantum.CrafterStatus;
import dev.watdafawx.foxstweaks.quantum.CrafterStatus.State;
import dev.watdafawx.foxstweaks.quantum.QuantumCrafter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.pedroksl.advanced_ae.common.helpers.AutoCraftingContainer;

/**
 * Dev-only check of what the Quantum Crafter's screen shows with a Crafting Card, on rig: {@code runQuantumCrafterUiCheck}, game dir
 * {@code run-quantum/}. One crafter whose patterns are each in another state, for real; the marks by their pixels, every tooltip, the
 * sixth slot. How it orders is in {@link dev.watdafawx.foxstweaks.dev.QuantumCrafterCheck}. Writes {@code foxstweaks-quantum-crafter-ui-check.txt}.
 */
public final class QuantumCrafterUiCheck {
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final int GREEN = 0x2F9E3F, TEAL = 0x1688A3, RED = 0xC2371C, AMBER = 0xC98A12, GREY = 0x6B6D78;

    /** What a slot must show: its frame (0: none), the picture's name, and the tooltip as a pattern. */
    private record Shown(State state, int frame, String picture, String tooltip) {
    }

    private static final List<Shown> SHOWN = List.of(
            new Shown(State.WAITING, TEAL, "waiting", "Piston\\|Waiting on AE2 to craft:\\|64 Iron Ingot\\|64 Redstone Dust\\|Carries on by itself"),
            new Shown(State.CRAFTING, GREEN, "crafting", "Torch\\|Crafting now"),
            new Shown(State.NO_RECIPE, RED, "no-recipe", "Beacon\\|No recipe for Nether Star\\|None in storage"),
            new Shown(State.NO_CPU, AMBER, "no-cpu", "Block of Quartz\\|No free crafting CPU\\|Tries again in \\d+ s"),
            new Shown(State.LIMIT, GREY, "limit", "Crafting Table\\|Stock limit reached\\|5 of 5"),
            new Shown(State.OFF, 0, "off", "Chest\\|Switched off"),
            new Shown(State.MISSING, RED, "missing", "Block of Emerald\\|No recipe for Dirt\\|Needed for 576 Emerald"),
            new Shown(State.LOOP, RED, "loop", "Block of Gold\\|Gold Ingot can only be made from\\|Block of Gold, which this pattern makes"),
            new Shown(State.NONE, 0, "empty", ""));

    private static final List<String> REPORT = new ArrayList<>();
    private static final List<Step> STEPS = new ArrayList<>();
    private static boolean requested, finished;
    private static int next, wait = 40, failures;
    private static MeWorkshop me;
    private static BlockPos at;
    private static volatile boolean answer;
    private static String tooltip = "";

    private interface Action {
        void run(Minecraft mc) throws Exception;
    }

    private interface OnServer {
        void run(ServerLevel level, ServerPlayer player) throws Exception;
    }

    private record Step(int ticks, Action action) {
    }

    private QuantumCrafterUiCheck() {
    }

    /** After the display's own listeners, to see what they made of a tooltip. */
    public static void install() {
        NeoForge.EVENT_BUS.addListener(QuantumCrafterUiCheck::onTick);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, (RenderTooltipEvent.GatherComponents event) -> tooltip = String.join("|",
                event.getTooltipElements().stream().flatMap(line -> line.left().stream()).map(line -> line.getString()).toList()));
        script();
    }

    private static void step(int ticks, Action action) {
        STEPS.add(new Step(ticks, action));
    }

    private static void script() {
        step(20, mc -> server(mc, (level, player) -> {
            var base = player.blockPosition().offset(-1, 0, -4);
            at = base.west();
            me = new MeWorkshop(level, base);
            me.build();
            level.setBlockAndUpdate(at, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("advanced_ae:quantum_crafter")).defaultBlockState());
        }));
        until("the ME network runs", 200, () -> me.ready() && be().getMainNode().isActive());
        step(5, mc -> server(mc, (level, player) -> stock()));
        step(10, mc -> server(mc, (level, player) -> {
            Item k = Items.OAK_PLANKS, c = Items.COBBLESTONE;
            pattern(0, me.craft("minecraft:piston", k, k, k, c, Items.IRON_INGOT, c, c, Items.REDSTONE, c));
        }));
        // Nothing ever comes back from the chest, so these two jobs last, and nobody else gets a CPU.
        until("both crafting CPUs work for the first pattern", 300, () -> me.busy() == 2);
        step(10, mc -> server(mc, (level, player) -> {
            Item g = Items.GLASS, o = Items.OBSIDIAN, k = Items.OAK_PLANKS, q = Items.QUARTZ;
            pattern(1, me.craft("minecraft:torch", Items.COAL, null, null, Items.STICK, null, null, null, null, null));
            pattern(2, me.craft("minecraft:beacon", g, g, g, g, Items.NETHER_STAR, g, o, o, o));
            pattern(3, me.craft("minecraft:quartz_block", q, q, null, q, q, null, null, null, null));
            pattern(4, me.craft("minecraft:crafting_table", k, k, null, k, k, null, null, null, null));
            ((AutoCraftingContainer) be()).setMaxCrafted(4, 5);
            pattern(5, me.craft("minecraft:chest", k, k, k, k, null, k, k, k, k));
            ((AutoCraftingContainer) be()).toggleEnablePattern(5);
            pattern(6, me.craft("minecraft:emerald_block", nine(Items.EMERALD)));
            pattern(7, me.craft("minecraft:gold_block", nine(Items.GOLD_INGOT)));
        }));
        until("each pattern is in the state it is here for", 600, () -> states().equals(SHOWN.stream().map(Shown::state).toList()));
        step(10, mc -> server(mc, (level, player) -> level.getBlockState(at).useWithoutItem(level, player, new BlockHitResult(Vec3.atCenterOf(at), Direction.SOUTH, at, false))));
        step(20, WiresShot::away);
        step(4, mc -> {
            check("the window is 1920x1080", mc.getWindow().getWidth() == 1920 && mc.getWindow().getHeight() == 1080, mc.getWindow().getWidth() + "x" + mc.getWindow().getHeight());
            check("shaders are on", WiresShot.shaders(), "off");
            check("the crafter's screen is open", mc.screen != null && mc.screen.getClass().getSimpleName().equals("QuantumCrafterScreen"), String.valueOf(mc.screen));
            check("six upgrade slots", menu(mc).getSlots(SlotSemantics.UPGRADE).size() == 6, "" + menu(mc).getSlots(SlotSemantics.UPGRADE).size());
            layout(mc);
            marks(mc);
            shot(mc, "quantum-overview");
        });

        for (var i = 0; i < SHOWN.size(); i++) {
            var slot = i;
            step(8, mc -> {
                tooltip = "";
                WiresShot.at(mc, middle(mc, slot));
            });
            step(3, mc -> {
                var shown = SHOWN.get(slot);
                check("tooltip " + shown.picture, tooltip.matches(shown.tooltip), tooltip);
                shot(mc, "quantum-" + shown.picture);
            });
        }

        // The card itself, and that everything else keeps its own tooltip.
        step(8, mc -> {
            tooltip = "";
            var card = menu(mc).getSlots(SlotSemantics.UPGRADE).get(5);
            var screen = (AbstractContainerScreen<?>) mc.screen;
            WiresShot.at(mc, new double[] { screen.getGuiLeft() + card.x + 8, screen.getGuiTop() + card.y + 8 });
        });
        step(3, mc -> {
            check("the Crafting Card lies in the sixth slot, with its own tooltip", tooltip.startsWith("Crafting Card"), tooltip);
            shot(mc, "quantum-sixth-slot");
        });
        step(1, mc -> server(mc, (level, player) -> ((IUpgradeableObject) be()).getUpgrades().setItemDirect(5, ItemStack.EMPTY)));
        step(20, WiresShot::away);
        step(8, mc -> WiresShot.at(mc, middle(mc, 0)));
        step(8, mc -> {
            check("without the card the pattern has its own tooltip again", !tooltip.contains("Waiting") && tooltip.length() > 20, tooltip);
            var frames = colours(mc);
            check("and no slot is marked", frames.stream().noneMatch(QuantumCrafterUiCheck::ours), hex(frames));
            shot(mc, "quantum-no-card");
        });
    }

    // ---- on the server

    private static AENetworkedPoweredBlockEntity be() {
        return (AENetworkedPoweredBlockEntity) server().getBlockEntity(at);
    }

    private static ServerLevel server() {
        return Minecraft.getInstance().getSingleplayerServer().overworld();
    }

    private static List<State> states() {
        return ((QuantumCrafter) be()).foxstweaks$orders().statuses().stream().map(CrafterStatus::state).toList();
    }

    private static void stock() {
        ((IUpgradeableObject) be()).getUpgrades().setItemDirect(5, AEItems.CRAFTING_CARD.stack());
        me.patterns(MeWorkshop.process(Items.RAW_IRON, 1, Items.IRON_INGOT, 1), MeWorkshop.process(Items.SAND, 1, Items.REDSTONE, 1),
                MeWorkshop.process(Items.COBBLESTONE, 1, Items.QUARTZ, 1), MeWorkshop.process(Items.DIRT, 1, Items.EMERALD, 1),
                MeWorkshop.process(Items.GOLD_BLOCK, 1, Items.GOLD_INGOT, 9));
        var all = Map.ofEntries(Map.entry(Items.RAW_IRON, 500), Map.entry(Items.SAND, 500), Map.entry(Items.COBBLESTONE, 5000), Map.entry(Items.OAK_PLANKS, 5000),
                Map.entry(Items.GOLD_BLOCK, 100), Map.entry(Items.COAL, 20000), Map.entry(Items.STICK, 20000), Map.entry(Items.GLASS, 5000),
                Map.entry(Items.OBSIDIAN, 5000), Map.entry(Items.CRAFTING_TABLE, 5));
        all.forEach((item, count) -> be().getMainNode().getGrid().getStorageService().getInventory().insert(AEItemKey.of(item), count, Actionable.MODULATE, IActionSource.empty()));
    }

    private static void pattern(int slot, ItemStack pattern) {
        ((QuantumCrafter) be()).foxstweaks$patterns().setItemDirect(slot, pattern);

        if (!((AutoCraftingContainer) be()).getEnabledPatternSlots().get(slot))
            ((AutoCraftingContainer) be()).toggleEnablePattern(slot);
    }

    private static Item[] nine(Item item) {
        var all = new Item[9];
        java.util.Arrays.fill(all, item);
        return all;
    }

    // ---- on the screen

    private static AEBaseMenu menu(Minecraft mc) {
        return (AEBaseMenu) mc.player.containerMenu;
    }

    private static Rect2i slot(Minecraft mc, int slot) {
        var screen = (AbstractContainerScreen<?>) mc.screen;
        var place = menu(mc).getSlots(SlotSemantics.MACHINE_INPUT).get(slot);
        return new Rect2i(screen.getGuiLeft() + place.x, screen.getGuiTop() + place.y, 16, 16);
    }

    private static double[] middle(Minecraft mc, int slot) {
        return new double[] { slot(mc, slot).getX() + 8, slot(mc, slot).getY() + 8 };
    }

    /** The frames stay clear of each other and of every button, and all six upgrade slots are on the screen. */
    private static void layout(Minecraft mc) {
        var wrong = new ArrayList<String>();
        var screen = (AbstractContainerScreen<?>) mc.screen;

        for (var i = 0; i < SHOWN.size(); i++) {
            var here = slot(mc, i);

            for (var child : screen.children())
                if (child instanceof AbstractWidget w && w.visible && w.getX() < here.getX() + 17 && w.getX() + w.getWidth() > here.getX() - 1
                        && w.getY() < here.getY() + 17 && w.getY() + w.getHeight() > here.getY() - 1)
                    wrong.add("slot " + i + " under " + w.getClass().getSimpleName() + " at " + w.getX() + "," + w.getY());

            for (var other = i + 1; other < SHOWN.size(); other++)
                if (Math.abs(slot(mc, other).getX() - here.getX()) < 18 && Math.abs(slot(mc, other).getY() - here.getY()) < 18)
                    wrong.add("slots " + i + " and " + other);
        }

        for (var card : menu(mc).getSlots(SlotSemantics.UPGRADE)) {
            int x = screen.getGuiLeft() + card.x, y = screen.getGuiTop() + card.y;

            if (!card.isActive() || x < 0 || y < 0 || x + 16 > screen.width || y + 16 > screen.height)
                wrong.add("upgrade slot at " + x + "," + y);
        }

        check("all on screen, nothing overlaps", wrong.isEmpty(), String.join("; ", wrong));
    }

    /** The upper left corner of each slot's frame, as drawn. */
    private static List<Integer> colours(Minecraft mc) {
        var scale = mc.getWindow().getGuiScale();

        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            var all = new ArrayList<Integer>();

            for (var i = 0; i < SHOWN.size(); i++) {
                var abgr = image.getPixelRGBA((int) ((slot(mc, i).getX() - 0.5) * scale), (int) ((slot(mc, i).getY() - 0.5) * scale));
                all.add((abgr & 0xFF) << 16 | abgr & 0xFF00 | abgr >> 16 & 0xFF);
            }

            return all;
        }
    }

    private static boolean ours(int colour) {
        return List.of(GREEN, TEAL, RED, AMBER, GREY).contains(colour);
    }

    private static void marks(Minecraft mc) {
        var seen = colours(mc);

        for (var i = 0; i < SHOWN.size(); i++)
            check("frame of " + SHOWN.get(i).picture, SHOWN.get(i).frame == 0 ? !ours(seen.get(i)) : seen.get(i) == SHOWN.get(i).frame, hex(seen));
    }

    private static String hex(List<Integer> colours) {
        return colours.stream().map(colour -> String.format("%06X", colour)).toList().toString();
    }

    // ---- running it

    private static void onTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();

        if (finished)
            return;

        mc.options.pauseOnLostFocus = false;
        mc.getToasts().clear();

        if (!requested && mc.getOverlay() == null && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            requested = true;
            mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);
            mc.getWindow().setWindowed(1920, 1080);
            WiresShot.scale(mc, 4);
            var rules = new GameRules();
            rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
            rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
            mc.createWorldOpenFlows().createFreshLevel("quantum_" + System.currentTimeMillis(),
                    new LevelSettings("quantum", GameType.CREATIVE, false, Difficulty.PEACEFUL, true, rules, WorldDataConfiguration.DEFAULT),
                    new WorldOptions(1L, false, false),
                    access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
        }

        if (mc.player == null || mc.level == null || next == 0 && !WiresShot.sized(mc) || --wait > 0)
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
            LOG.error("quantum crafter check failed at step {}", next, t);
            check("no exception at step " + next, false, t.toString());
            finish(mc);
        }
    }

    /** Asks the server every other tick until it is so. */
    private static void until(String name, int most, BooleanSupplier so) {
        var left = new int[] { most };
        step(1, mc -> answer = false);
        step(2, new Action() {
            @Override
            public void run(Minecraft mc) {
                if (answer) {
                    check(name, true, "");
                } else if ((left[0] -= 2) <= 0) {
                    check(name, false, me.busy() + " CPUs busy, " + states());
                } else {
                    server(mc, (level, player) -> answer |= so.getAsBoolean());
                    next--;
                }
            }
        });
    }

    private static void server(Minecraft mc, OnServer task) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> {
            try {
                task.run(server.overworld(), server.getPlayerList().getPlayers().getFirst());
            } catch (Throwable t) {
                LOG.error("quantum crafter check: server task failed", t);
                check("server task", false, t.toString());
            }
        });
    }

    private static void shot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), m -> {
        });
    }

    private static synchronized void check(String name, boolean ok, String detail) {
        if (!ok)
            failures++;

        REPORT.add((ok ? "PASS " : "FAIL ") + name + (ok ? "" : " (" + detail + ")"));
        LOG.info("Quantum crafter check: {}", REPORT.getLast());
    }

    private static void finish(Minecraft mc) {
        finished = true;
        REPORT.add(failures == 0 ? "ALL PASS" : failures + " FAILED");

        try {
            Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-quantum-crafter-ui-check.txt"), REPORT);
        } catch (Exception e) {
            LOG.error("could not write the report", e);
        }

        mc.stop();
    }
}
