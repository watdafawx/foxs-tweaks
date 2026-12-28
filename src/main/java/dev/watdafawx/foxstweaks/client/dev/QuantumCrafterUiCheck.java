package dev.watdafawx.foxstweaks.client.dev;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import appeng.api.config.Actionable;
import appeng.api.config.RedstoneMode;
import appeng.api.config.Settings;
import appeng.api.config.YesNo;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.upgrades.IUpgradeableObject;
import appeng.api.util.IConfigurableObject;
import appeng.blockentity.grid.AENetworkedPoweredBlockEntity;
import appeng.core.definitions.AEItems;
import appeng.menu.AEBaseMenu;
import appeng.menu.SlotSemantics;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.client.quantum.QuantumCrafterClient;
import dev.watdafawx.foxstweaks.client.quantum.QuantumTooltip;
import dev.watdafawx.foxstweaks.dev.MeWorkshop;
import dev.watdafawx.foxstweaks.quantum.CrafterStatus;
import dev.watdafawx.foxstweaks.quantum.CrafterStatus.State;
import dev.watdafawx.foxstweaks.quantum.QuantumCrafter;
import dev.watdafawx.foxstweaks.quantum.QuantumCrafters;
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
import net.minecraft.network.chat.FormattedText;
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
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.pedroksl.advanced_ae.api.AAESettings;
import net.pedroksl.advanced_ae.common.helpers.AutoCraftingContainer;

/**
 * Dev-only check of what the Quantum Crafter's screen shows with a Crafting Card, on rig: {@code runQuantumCrafterUiCheck}, game dir
 * {@code run-quantum/}. One crafter whose patterns are each in another state, for real; the marks by their pixels, every tooltip, the
 * sixth slot; then the states that need something to go wrong. How it orders is in {@link dev.watdafawx.foxstweaks.dev.QuantumCrafterCheck}. Writes {@code foxstweaks-quantum-crafter-ui-check.txt}.
 */
public final class QuantumCrafterUiCheck {
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    /** The clock's two readings the pictures are taken at. */
    private static final long EARLY = 47, LATE = 60;
    /** The upper left corner of a slot's frame without the rack. */
    private static final String PLAIN = "F2F2F2";

    /**
     * What a slot must show. The colours are read off the approved mock (art/quantum-crafter/rack, {@code mock.html#t=47}), not off our code:
     * the frame's upper left corner and the five lamps, as patterns.
     */
    private record Shown(State state, String frame, String lamps, boolean moves, String picture, String tooltip) {
    }

    private static final String DIM = "A33A3A", BROKEN = "A33A3A A33A3A 2A2838 A33A3A A33A3A", DARK = "4A485E 4A485E 4A485E 4A485E 4A485E";
    /** Lit from the left, as many as the seconds say. */
    private static final String COUNTING = "(FFBD45 ){0,4}(FFBD45|FFF3CC)( 6B4C2A){0,4}";

    private static final List<Shown> SHOWN = List.of(
            new Shown(State.WAITING, "5CDCFF", "265A7C 265A7C 5CDCFF 265A7C 265A7C", true, "waiting",
                    "Piston\\|Waiting on AE2 to craft\\|Iron Ingot 64\\|Redstone Dust 64\\|Carries on by itself"),
            new Shown(State.CRAFTING, "C79BFF", "FFFFFF 6B3FB8 6B3FB8 6B3FB8 6B3FB8", true, "crafting", "Torch\\|Crafting\\|1 Coal\\|1 Stick"),
            new Shown(State.NO_RECIPE, DIM, BROKEN, true, "no-recipe", "Beacon\\|No recipe for an ingredient\\|Nether Star 0 / 1\\|Carries on when there is enough"),
            new Shown(State.NO_CPU, "FFBD45", COUNTING, true, "no-cpu", "Block of Quartz\\|No free crafting CPU\\|Next try in ([1-9]|10) s"),
            new Shown(State.LIMIT, "62DD9F", "62DD9F 62DD9F 62DD9F 62DD9F 62DD9F", false, "limit", "Crafting Table\\|Stock limit reached\\|In stock 5 / 5"),
            new Shown(State.OFF, "5A586E", DARK, false, "off", "Chest\\|Switched off"),
            new Shown(State.MISSING, DIM, BROKEN, true, "missing", "Block of Emerald\\|No recipe for an ingredient\\|Dirt 0 / 576\\|Needed for Emerald"),
            new Shown(State.LOOP, DIM, BROKEN, true, "loop", "Block of Gold\\|Would use up its own output\\|Gold Ingot 3 / 9"),
            new Shown(State.NONE, "6A6980", "363446 363446 363446 363446 363446", false, "empty", ""));

    private static final List<String> REPORT = new ArrayList<>();
    private static final List<Step> STEPS = new ArrayList<>();
    private static boolean requested, finished;
    private static int next, wait = 40, failures;
    private static MeWorkshop me;
    private static BlockPos at;
    private static volatile boolean answer;
    private static volatile String instead = "";
    private static String tooltip = "";
    private static List<List<Integer>> before;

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
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, (RenderTooltipEvent.GatherComponents event) -> tooltip = said(event));
        script();
    }

    private static String said(RenderTooltipEvent.GatherComponents event) {
        for (var element : event.getTooltipElements())
            if (element.right().orElse(null) instanceof QuantumTooltip.Content ours)
                return event.getTooltipElements().size() == 2 ? ours.describe() : "more than ours: " + ours.describe();

        return String.join("|", event.getTooltipElements().stream().flatMap(line -> line.left().stream()).map(FormattedText::getString).toList());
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
            before = bays(mc);
        });
        step(7, mc -> check("it moves by itself", !bays(mc).get(1).equals(before.get(1)), "the crafting slot stands still"));
        step(1, mc -> QuantumCrafterClient.clock = () -> EARLY);
        step(3, mc -> {
            marks(mc);
            before = bays(mc);
            shot(mc, "quantum-overview-t47");
        });
        step(1, mc -> QuantumCrafterClient.clock = () -> LATE);
        step(3, mc -> {
            var now = bays(mc);

            for (var i = 0; i < SHOWN.size(); i++)
                check(SHOWN.get(i).picture + (SHOWN.get(i).moves ? " moves" : " is still"), SHOWN.get(i).moves != now.get(i).equals(before.get(i)), "it does not");

            shot(mc, "quantum-overview");
        });

        for (var i = 0; i < SHOWN.size(); i++)
            point(i, SHOWN.get(i).tooltip, SHOWN.get(i).picture);

        // Shift shows the pattern's own.
        step(1, mc -> QuantumCrafterClient.shift = () -> true);
        point(0, "(?!.*Waiting on AE2).{20,}", "shift");
        step(1, mc -> QuantumCrafterClient.shift = () -> false);

        rarer();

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
        step(8, mc -> {
            check("without the card the slots are AdvancedAE's", colours(mc).stream().allMatch(PLAIN::equals), "" + colours(mc));
            WiresShot.at(mc, middle(mc, 0));
        });
        step(8, mc -> {
            check("without the card the pattern has its own tooltip again", !tooltip.contains("offline") && tooltip.length() > 20, tooltip);
            shot(mc, "quantum-no-card");
        });
    }

    /** The states that need something to go wrong first, one after another in the open screen. */
    private static void rarer() {
        step(1, mc -> server(mc, (level, player) -> {
            ((QuantumCrafter) be()).foxstweaks$patterns().setItemDirect(8, me.craft("minecraft:book", Items.PAPER, Items.PAPER, Items.PAPER, Items.LEATHER,
                    null, null, null, null, null));
            ((AutoCraftingContainer) be()).setMaxCrafted(8, 10);
            var inputs = new ArrayList<>(((AutoCraftingContainer) be()).getPatternConfigInputs(8).keySet());
            ((AutoCraftingContainer) be()).setStockAmount(8, inputs.indexOf(AEItemKey.of(Items.LEATHER)), 64);
        }));
        step(5, mc -> {
        });
        // Its button, plugged into the rail.
        step(1, mc -> WiresShot.click(mc, new double[] { middle(mc, 8)[0], middle(mc, 8)[1] + 18 }));
        until("a click switches the new pattern on, and making paper would take leather below its minimum", 200, () -> states().get(8) == State.MINIMUM);
        step(1, mc -> server(mc, (level, player) -> me.cancelJobs()));
        until("its cancelled jobs stop the first pattern", 100, () -> states().get(0) == State.STOPPED);
        step(8, WiresShot::away);
        step(3, mc -> shot(mc, "quantum-overview-stopped-minimum"));
        point(0, "Piston\\|AE2 stopped the crafting job\\|Next try in ([1-9]|10) s", "stopped");
        point(8, "Book\\|Would go below the minimum you keep\\|Paper 0 / 3\\|Leather keep 64", "minimum");

        step(1, mc -> server(mc, (level, player) -> {
            ((IUpgradeableObject) be()).getUpgrades().setItemDirect(0, AEItems.REDSTONE_CARD.stack());
            ((IConfigurableObject) be()).getConfigManager().putSetting(Settings.REDSTONE_CONTROLLED, RedstoneMode.HIGH_SIGNAL);
        }));
        dark(State.REDSTONE, "Stopped by redstone", "redstone");
        step(1, mc -> server(mc, (level, player) -> {
            ((IUpgradeableObject) be()).getUpgrades().setItemDirect(0, ItemStack.EMPTY);
            // Otherwise it puts everything into the network and never looks at its own slots.
            ((IConfigurableObject) be()).getConfigManager().putSetting(AAESettings.ME_EXPORT, YesNo.NO);
            var output = ((QuantumCrafter) be()).foxstweaks$output();

            for (var i = 0; i < output.size(); i++)
                output.setItemDirect(i, new ItemStack(Items.DIRT, 64));
        }));
        dark(State.FULL, "No room for the result", "full");
        step(1, mc -> server(mc, (level, player) -> me.power(false)));
        dark(State.OFFLINE, "The network is offline", "offline");

        // Nothing changes on the server now, so what the client is told here stays: what this network cannot come to (locked recipes need
        // Omnisequence), and more ingredients than any vanilla recipe has.
        step(1, mc -> {
            var many = Stream.of(Items.IRON_INGOT, Items.REDSTONE, Items.OAK_PLANKS, Items.COBBLESTONE, Items.WAXED_WEATHERED_CUT_COPPER_STAIRS, Items.DIAMOND, Items.STICK)
                    .map(item -> new CrafterStatus.Item(AEItemKey.of(item), 64, 0)).toList();
            var uses = Stream.concat(Stream.of(new CrafterStatus.Item(AEFluidKey.of(Fluids.LAVA), 2000, 0), new CrafterStatus.Item(AEItemKey.of(Items.DIRT), 1296, 0)),
                    Stream.of(Items.IRON_INGOT, Items.REDSTONE, Items.OAK_PLANKS, Items.COBBLESTONE, Items.CHEST, Items.DIAMOND, Items.STICK, Items.EGG, Items.PAPER)
                            .map(item -> new CrafterStatus.Item(AEItemKey.of(item), item == Items.EGG ? 1 : 9, 0))).toList();
            var none = List.<CrafterStatus.Item>of();
            QuantumCrafters.client.accept(new QuantumCrafters.Statuses(mc.player.containerMenu.containerId, List.of(
                    new CrafterStatus(State.LOCKED, none, 0, 0), new CrafterStatus(State.WAITING, many, 0, 0), new CrafterStatus(State.CRAFTING, uses, 0, 0),
                    new CrafterStatus(State.NO_CPU, none, 7, 10), new CrafterStatus(State.NO_CPU, none, 1, 10), new CrafterStatus(State.NO_CPU, none, 10, 10),
                    new CrafterStatus(State.INVALID, none, 0, 0), new CrafterStatus(State.FULL, none, 0, 0), new CrafterStatus(State.STOPPED, none, 4, 10))));
        });
        step(6, WiresShot::away);
        step(3, mc -> {
            var lamps = lamps(mc);
            check("four of five lamps with 7 of 10 seconds to go, one with 1, all with 10", IntStream.of(3, 4, 5).mapToObj(i -> 5 - lamps.get(i).split("6B4C2A", -1).length + 1)
                    .toList().equals(List.of(4, 1, 5)), "" + lamps);
            shot(mc, "quantum-overview-made-up");
        });
        point(0, "Piston\\|This recipe is locked", "locked");
        point(1, "Torch\\|Waiting on AE2 to craft(\\|[^|]+ 64){5}\\|and 2 more\\|Carries on by itself", "many");
        point(2, "Beacon\\|Crafting(\\|[^|]+){11}", "many-uses");
        point(6, "(?!Block of Emerald\\|(Crafting|No recipe)).+", "invalid");
    }

    /** All that is switched on is in this dark state. */
    private static void dark(State state, String says, String picture) {
        until("the first pattern is " + state, 200, () -> states().get(0) == state);
        step(8, WiresShot::away);
        step(3, mc -> {
            check(picture + " is dark", colours(mc).getFirst().equals("5A586E") && lamps(mc).getFirst().equals(DARK), colours(mc) + " " + lamps(mc));
            shot(mc, "quantum-overview-" + picture);
        });
        point(0, "Piston\\|" + says, picture);
    }

    /** Points at a slot, reads its tooltip and takes a picture. */
    private static void point(int slot, String says, String picture) {
        step(8, mc -> {
            tooltip = "";
            WiresShot.at(mc, middle(mc, slot));
        });
        step(3, mc -> {
            check("tooltip " + picture, tooltip.matches(says), tooltip);
            shot(mc, "quantum-" + picture);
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
                MeWorkshop.process(Items.GOLD_BLOCK, 1, Items.GOLD_INGOT, 9),
                MeWorkshop.process(Items.LEATHER, 1, Items.PAPER, 1));
        var all = Map.ofEntries(Map.entry(Items.RAW_IRON, 500), Map.entry(Items.SAND, 500), Map.entry(Items.COBBLESTONE, 5000), Map.entry(Items.OAK_PLANKS, 5000),
                Map.entry(Items.GOLD_BLOCK, 100), Map.entry(Items.GOLD_INGOT, 3), Map.entry(Items.LEATHER, 70), Map.entry(Items.COAL, 20000), Map.entry(Items.STICK, 20000), Map.entry(Items.GLASS, 5000),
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

    /** The frames stay clear of each other, the rail down to its lower edge clear of every button (a switch draws below its top), and all six upgrade slots are on the screen. */
    private static void layout(Minecraft mc) {
        var wrong = new ArrayList<String>();
        var screen = (AbstractContainerScreen<?>) mc.screen;

        for (var i = 0; i < SHOWN.size(); i++) {
            var here = slot(mc, i);

            for (var child : screen.children())
                if (child instanceof AbstractWidget w && w.visible && w.getX() < here.getX() + 17 && w.getX() + w.getWidth() > here.getX() - 1
                        && w.getY() < here.getY() + 20 && w.getY() + w.getHeight() > here.getY() - 1)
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

    /** Pixels of a slot and what is below it, one per GUI pixel, by their place from its frame's upper left corner. */
    private static List<Integer> pixels(Minecraft mc, NativeImage image, int slot, int x, int y, int width, int height) {
        var scale = mc.getWindow().getGuiScale();
        var all = new ArrayList<Integer>();

        for (var dy = y; dy < y + height; dy++)
            for (var dx = x; dx < x + width; dx++) {
                var abgr = image.getPixelRGBA((int) ((slot(mc, slot).getX() - 0.5 + dx) * scale), (int) ((slot(mc, slot).getY() - 0.5 + dy) * scale));
                all.add((abgr & 0xFF) << 16 | abgr & 0xFF00 | abgr >> 16 & 0xFF);
            }

        return all;
    }

    private static <T> List<T> each(Minecraft mc, BiFunction<NativeImage, Integer, T> read) {
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            return IntStream.range(0, SHOWN.size()).mapToObj(i -> read.apply(image, i)).toList();
        }
    }

    /** All of every slot, down to its lamps. */
    private static List<List<Integer>> bays(Minecraft mc) {
        return each(mc, (image, i) -> pixels(mc, image, i, 0, 0, 18, 20));
    }

    private static List<String> colours(Minecraft mc) {
        return each(mc, (image, i) -> String.format("%06X", pixels(mc, image, i, 0, 0, 1, 1).getFirst()));
    }

    private static List<String> lamps(Minecraft mc) {
        return each(mc, (image, i) -> IntStream.range(0, 5).mapToObj(lamp -> String.format("%06X", pixels(mc, image, i, 2 + 3 * lamp, 19, 1, 1).getFirst()))
                .collect(Collectors.joining(" ")));
    }

    private static void marks(Minecraft mc) {
        var frames = colours(mc);
        var lamps = lamps(mc);

        for (var i = 0; i < SHOWN.size(); i++) {
            check("frame of " + SHOWN.get(i).picture, frames.get(i).equals(SHOWN.get(i).frame), "" + frames);
            check("lamps of " + SHOWN.get(i).picture, lamps.get(i).matches(SHOWN.get(i).lamps), "" + lamps);
        }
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
                    check(name, false, instead);
                } else {
                    server(mc, (level, player) -> {
                        answer |= so.getAsBoolean();
                        instead = me.ready() ? me.busy() + " CPUs busy, " + states() : "network not ready";
                    });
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
