package dev.watdafawx.foxstweaks.client.dev;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import org.lwjgl.glfw.GLFW;

import com.mojang.logging.LogUtils;

import appeng.api.config.Actionable;
import appeng.api.config.Settings;
import appeng.api.config.YesNo;
import appeng.api.inventories.InternalInventory;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.GenericStack;
import appeng.api.upgrades.IUpgradeableObject;
import appeng.api.upgrades.Upgrades;
import appeng.api.util.IConfigurableObject;
import appeng.helpers.externalstorage.GenericStackInv;
import appeng.menu.AEBaseMenu;
import appeng.menu.SlotSemantics;
import dev.watdafawx.foxstweaks.Config;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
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
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Dev-only check of {@code compat/SuperMachineCards} + {@code mixin/InsaneAeTickBoostMixin} in a real client;
 * {@code build.bat runSuperMachineCheck} (game dir {@code run-smc/}). Mods: AE2, GuideME, ExtendedAE, Glodium,
 * ExtendedAE Plus, and for the full run InsaneAE + MEGA Cells + AE2 Overclocked. Without InsaneAE it only checks the
 * screens and tooltips; without ExtendedAE Plus it only loads a world. Flat creative world:
 * <ol>
 * <li>Compatible Upgrades tooltip of the Super Crystal Assembler / Super Circuit Cutter vs the ExtendedAE machines
 * (the screen's own tooltip supplier, plus a hover screenshot).</li>
 * <li>Card insertion with real mouse clicks and shift-clicks, skipped cards refused, cards kept after reopening.</li>
 * <li>Auto-export into a chest with a Warp card: per-tick output and conservation of inputs vs outputs.</li>
 * <li>Capacity card: more than 64 in a slot, then card removed, then the machine broken in survival.</li>
 * </ol>
 * Report {@code run-smc/foxstweaks-supermachine-check.txt}, screenshots {@code run-smc/screenshots/smc-*.png}.
 */
public final class SuperMachineCheck {
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final List<String> REPORT = new ArrayList<>();
    private static final Queue<Step> STEPS = new ArrayDeque<>();
    private static final int MAX_TICKS = 20 * 60 * 8;

    static final String SCA = "extendedae_plus:crystal_assembler_plus";
    static final String SCS = "extendedae_plus:circuit_cutter_plus";
    static final String EAE_CA = "extendedae:crystal_assembler";
    static final String EAE_CC = "extendedae:circuit_cutter";

    private static boolean worldRequested, planned, finished;
    private static int loadedTicks, totalTicks, wait, stepTicks, failures;
    private static Step current;

    // machine positions, relative to the spawn point
    private static BlockPos base;
    private static BlockPos scaUi, scsUi, caUi, ccUi;
    private static BlockPos scaExp0, scaExpW, scsExp0, scsExpW;

    private record Step(String name, int delay, int timeout, BooleanSupplier run) {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener(SuperMachineCheck::onTick);
        NeoForge.EVENT_BUS.addListener(SuperMachineCheck::onServerTick);
    }

    private static boolean full() {
        return ModList.get().isLoaded("extendedae_plus") && ModList.get().isLoaded("insaneae") && ModList.get().isLoaded("ae2_overclocked");
    }

    private static void step(String name, int delay, Runnable r) {
        STEPS.add(new Step(name, delay, 1, () -> {
            r.run();
            return true;
        }));
    }

    private static void until(String name, int timeout, BooleanSupplier cond) {
        STEPS.add(new Step(name, 2, timeout, cond));
    }

    private static void onTick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();

        if (finished)
            return;

        mc.options.pauseOnLostFocus = false;

        if (!worldRequested && mc.getOverlay() == null && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            worldRequested = true;
            mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0);
            createWorld(mc);
        }

        if (++totalTicks > MAX_TICKS) {
            REPORT.add("FAIL timed out overall in step " + (current == null ? "-" : current.name));
            failures++;
            finish(mc);
            return;
        }

        if (mc.player == null || mc.level == null || ++loadedTicks < 60)
            return;

        if (!planned) {
            planned = true;
            mc.getWindow().setWindowed(1920, 1080);
            plan(mc);
        }

        if (wait-- > 0)
            return;

        if (current == null) {
            current = STEPS.poll();
            stepTicks = 0;

            if (current == null) {
                finish(mc);
                return;
            }
        }

        boolean done;

        try {
            done = current.run.getAsBoolean();
        } catch (Throwable t) {
            failures++;
            REPORT.add("FAIL step '" + current.name + "' threw " + t);
            LOG.error("super machine check step {} failed", current.name, t);
            done = true;
        }

        if (!done && ++stepTicks >= current.timeout) {
            failures++;
            REPORT.add("FAIL step '" + current.name + "' did not complete in " + current.timeout + " ticks (screen "
                    + (mc.screen == null ? "none" : mc.screen.getClass().getSimpleName()) + ")");
            done = true;
        }

        if (done) {
            wait = current.delay;
            current = null;
        }
    }

    // ---- the plan ----

    private static void plan(Minecraft mc) {
        base = mc.player.blockPosition();
        info("mods: insaneae=" + ModList.get().isLoaded("insaneae") + " ae2_overclocked=" + ModList.get().isLoaded("ae2_overclocked")
                + " extendedae_plus=" + ModList.get().isLoaded("extendedae_plus") + " megacells=" + ModList.get().isLoaded("megacells"));

        if (!ModList.get().isLoaded("extendedae_plus")) {
            step("no EAE+: world loaded", 20, () -> {
                check("world loaded without ExtendedAE Plus", mc.player != null, "");
                shot(mc, "smc-00-no-eaeplus-world");
            });
            return;
        }

        scaUi = base.offset(3, 0, 0);
        scsUi = base.offset(7, 0, 0);
        caUi = base.offset(11, 0, 0);
        ccUi = base.offset(15, 0, 0);
        scaExp0 = base.offset(3, 0, 6);
        scaExpW = base.offset(7, 0, 6);
        scsExp0 = base.offset(11, 0, 6);
        scsExpW = base.offset(15, 0, 6);

        step("setup", 20, () -> {
            cmd(mc, "gamerule doDaylightCycle false");
            cmd(mc, "time set noon");
            place(mc, scaUi, SCA);
            place(mc, scsUi, SCS);
            place(mc, caUi, EAE_CA);
            place(mc, ccUi, EAE_CC);
            if (full()) {
                for (BlockPos p : List.of(scaExp0, scaExpW))
                    place(mc, p, SCA);
                for (BlockPos p : List.of(scsExp0, scsExpW))
                    place(mc, p, SCS);
                for (BlockPos p : List.of(scaExp0, scaExpW, scsExp0, scsExpW))
                    setblock(mc, p.above(), "minecraft:chest");
            }
            cmd(mc, "clear @s");
        });
        step("machines placed", 0, () -> {
            for (var e : Map.of(scaUi, SCA, scsUi, SCS, caUi, EAE_CA, ccUi, EAE_CC).entrySet())
                check("block " + e.getValue() + " placed", blockId(e.getKey()).equals(e.getValue()), blockId(e.getKey()));
        });

        // ---- 1: compatible upgrades ----
        step("registry", 0, SuperMachineCheck::registryCheck);
        screenTooltip(mc, scaUi, SCA, "smc-01-sca-compatible");
        screenTooltip(mc, caUi, EAE_CA, "smc-02-eae-assembler-compatible");
        screenTooltip(mc, scsUi, SCS, "smc-03-scs-compatible");
        screenTooltip(mc, ccUi, EAE_CC, "smc-04-eae-cutter-compatible");

        if (!full())
            return;

        // ---- 2: real insertion ----
        step("give cards", 10, () -> {
            cmd(mc, "clear @s");
            // One per slot: a shift-click moves a whole stack, and what the upgrade slots refuse goes to the machine's inputs.
            String[] cards = {"insaneae:turbo_card", "insaneae:warp_card", "ae2_overclocked:capacity_card", "ae2_overclocked:capacity_card",
                    "ae2_overclocked:super_energy_card", "ae2_overclocked:overclock_card", "ae2_overclocked:overclock_card",
                    "ae2_overclocked:parallel_card", "insaneae:hypersonic_card", "insaneae:overclock_card", "ae2:speed_card"};
            for (int i = 0; i < cards.length; i++) {
                String[] p = cards[i].split(" ");
                cmd(mc, "item replace entity @s inventory." + i + " with " + p[0] + (p.length > 1 ? " " + p[1] : ""));
            }
        });
        insertion(mc, scaUi, SCA, "sca", List.of(
                new Ins("insaneae:turbo_card", Mode.CLICK, true),
                new Ins("ae2_overclocked:overclock_card", Mode.SHIFT, false),
                new Ins("ae2_overclocked:parallel_card", Mode.SHIFT, false),
                new Ins("insaneae:warp_card", Mode.SHIFT, true),
                new Ins("ae2_overclocked:capacity_card", Mode.SHIFT, true),
                new Ins("ae2_overclocked:super_energy_card", Mode.CLICK, true)));
        insertion(mc, scsUi, SCS, "scs", List.of(
                new Ins("insaneae:hypersonic_card", Mode.CLICK, true),
                new Ins("ae2_overclocked:overclock_card", Mode.CLICK, false),
                new Ins("insaneae:overclock_card", Mode.SHIFT, true),
                new Ins("ae2:speed_card", Mode.SHIFT, true),
                new Ins("ae2_overclocked:capacity_card", Mode.SHIFT, true)));

        // ---- 3: auto-export throughput and conservation ----
        exportRun(mc, scaExp0, "sca-nocard", null, true);
        exportRun(mc, scaExpW, "sca-warp", "insaneae:warp_card", true);
        exportRun(mc, scsExp0, "scs-nocard", null, false);
        exportRun(mc, scsExpW, "scs-warp", "insaneae:warp_card", false);
        step("export screenshot", 10, () -> {
            tp(mc, scaExpW);
            mc.player.setXRot(30);
        });
        step("export shot", 5, () -> shot(mc, "smc-30-export-rigs"));

        // ---- 4: capacity card ----
        capacity(mc, scaUi, SCA, "sca", true);
        capacity(mc, scsUi, SCS, "scs", false);
    }

    // ---- 1 ----

    private static void registryCheck() {
        Item sca = item(SCA), scs = item(SCS), ca = item(EAE_CA), cc = item(EAE_CC);
        Set<String> skip = Set.copyOf(Config.SPEC.isLoaded() ? Config.SUPER_MACHINE_CARDS_SKIP.get() : Config.SUPER_MACHINE_CARDS_SKIP.getDefault());
        info("skip list: " + skip);

        for (Item[] pair : new Item[][] {{ca, sca}, {cc, scs}}) {
            List<String> wrong = new ArrayList<>();
            List<String> took = new ArrayList<>();

            for (Item card : BuiltInRegistries.ITEM) {
                int src = Upgrades.getMaxInstallable(card, pair[0]);
                int dst = Upgrades.getMaxInstallable(card, pair[1]);
                String id = BuiltInRegistries.ITEM.getKey(card).toString();

                if (src <= 0 && dst <= 0)
                    continue;

                took.add(id + " " + src + "->" + dst);
                int expected = skip.contains(id) ? 0 : src;

                if (dst != expected)
                    wrong.add(id + " expected " + expected + " got " + dst);
            }

            String name = BuiltInRegistries.ITEM.getKey(pair[1]).toString();
            info(name + " cards (eae max -> super max): " + took);
            check(name + " takes every ExtendedAE card with the same max, minus the skip list", wrong.isEmpty(), wrong.toString());

            List<String> lines = Upgrades.getTooltipLinesForMachine(pair[1]).stream().map(Component::getString).toList();
            check(name + " tooltip lines have no duplicates", lines.size() == Set.copyOf(lines).size(), lines.toString());
        }

        for (String card : List.of("insaneae:turbo_card", "insaneae:warp_card", "ae2_overclocked:capacity_card")) {
            if (item(card) == Items.AIR)
                continue;

            List<String> lines = Upgrades.getTooltipLinesForCard(item(card)).stream().map(Component::getString).toList();
            String scaName = new ItemStack(sca).getHoverName().getString();
            info(card + " card tooltip: " + lines);
            check(card + " card tooltip names the Super Crystal Assembler", lines.stream().anyMatch(l -> l.contains(scaName)), lines.toString());
            check(card + " card tooltip lists it once", lines.stream().filter(l -> l.contains(scaName)).count() == 1, lines.toString());
        }
    }

    @SuppressWarnings("unchecked")
    private static void screenTooltip(Minecraft mc, BlockPos pos, String id, String shotName) {
        openSteps(mc, pos, "open " + id);
        until(id + " screen", 100, () -> aeScreen(mc) != null);
        step(id + " hover panel", 5, () -> {
            var s = aeScreen(mc);
            List<Slot> up = ((AEBaseMenu) s.getMenu()).getSlots(SlotSemantics.UPGRADE);
            check(id + " screen has upgrade slots", !up.isEmpty(), "none");
            info(id + " screen " + s.getClass().getName() + ", " + up.size() + " upgrade slots");

            if (up.isEmpty())
                return;

            Slot first = up.get(0);
            // The panel's top padding (5 px above the first slot): inside the panel, over no slot.
            TagBusCheck.mouseTo(mc, s.getGuiLeft() + first.x + 8, s.getGuiTop() + first.y - 3);

            try {
                Method m = appeng.client.gui.implementations.UpgradeableScreen.class.getDeclaredMethod("getCompatibleUpgrades");
                m.setAccessible(true);
                List<String> lines = ((List<Component>) m.invoke(s)).stream().map(Component::getString).toList();
                info(id + " Compatible Upgrades tooltip: " + lines);
                TOOLTIPS.put(id, lines);
            } catch (ReflectiveOperationException e) {
                check(id + " tooltip supplier reachable", false, e.toString());
            }
        });
        step(id + " shot", 2, () -> shot(mc, shotName));
        step(id + " compare", 0, () -> {
            if (!id.equals(EAE_CC))
                return;

            compareTooltips(SCA, EAE_CA);
            compareTooltips(SCS, EAE_CC);
        });
        step("close " + id, 5, () -> mc.player.closeContainer());
    }

    private static final Map<String, List<String>> TOOLTIPS = new LinkedHashMap<>();

    private static void compareTooltips(String superId, String eaeId) {
        List<String> sup = TOOLTIPS.get(superId), eae = TOOLTIPS.get(eaeId);

        if (sup == null || eae == null) {
            check("tooltips captured for " + superId + " and " + eaeId, false, TOOLTIPS.keySet().toString());
            return;
        }

        Set<String> skipNames = new java.util.HashSet<>();

        for (String id : Config.SUPER_MACHINE_CARDS_SKIP.getDefault())
            if (item(id) != Items.AIR)
                skipNames.add(new ItemStack(item(id)).getHoverName().getString());

        List<String> missing = new ArrayList<>();

        for (String line : eae)
            if (!sup.contains(line) && skipNames.stream().noneMatch(line::contains))
                missing.add(line);

        List<String> skippedShown = sup.stream().filter(l -> skipNames.stream().anyMatch(l::contains)).toList();
        check(superId + " screen lists every card the " + eaeId + " screen lists (minus skipped)", missing.isEmpty(), "missing " + missing);
        check(superId + " screen lists none of the skipped cards", skippedShown.isEmpty(), skippedShown.toString());
        check(superId + " screen tooltip has no duplicate lines", sup.size() == Set.copyOf(sup).size(), sup.toString());

        if (ModList.get().isLoaded("insaneae"))
            for (String c : List.of("insaneae:turbo_card", "insaneae:overclock_card", "insaneae:hypersonic_card", "insaneae:warp_card",
                    "ae2_overclocked:capacity_card", "ae2_overclocked:super_energy_card", "ae2:speed_card")) {
                if (item(c) == Items.AIR)
                    continue;
                String n = new ItemStack(item(c)).getHoverName().getString();
                check(superId + " screen lists " + c, sup.stream().anyMatch(l -> l.contains(n)), sup.toString());
            }
    }

    // ---- 2 ----

    private enum Mode {CLICK, SHIFT}

    private record Ins(String card, Mode mode, boolean accepted) {
    }

    private static void insertion(Minecraft mc, BlockPos pos, String id, String tag, List<Ins> list) {
        openSteps(mc, pos, "open " + tag);
        until(tag + " screen", 100, () -> aeScreen(mc) != null);

        for (Ins ins : list) {
            step(tag + " take " + ins.card, 3, () -> {
                Slot inv = invSlotWith(mc, ins.card);
                check(tag + ": " + ins.card + " in the player inventory", inv != null, "not found");

                if (inv == null)
                    return;

                var s = aeScreen(mc);

                if (ins.mode == Mode.SHIFT) {
                    mc.gameMode.handleInventoryMouseClick(s.getMenu().containerId, inv.index, 0, ClickType.QUICK_MOVE, mc.player);
                } else {
                    TagBusCheck.click(mc, s.getGuiLeft() + inv.x + 8, s.getGuiTop() + inv.y + 8);
                }
            });

            if (ins.mode == Mode.CLICK)
                step(tag + " drop " + ins.card, 3, () -> {
                    var s = aeScreen(mc);
                    check(tag + ": " + ins.card + " picked up by a real click", itemId(s.getMenu().getCarried()).equals(ins.card), itemId(s.getMenu().getCarried()));
                    Slot target = firstEmptyUpgrade(s);

                    if (target == null) {
                        check(tag + ": free upgrade slot for " + ins.card, false, "all full");
                        return;
                    }

                    TagBusCheck.click(mc, s.getGuiLeft() + target.x + 8, s.getGuiTop() + target.y + 8);
                });

            step(tag + " after " + ins.card, 2, () -> {
                var s = aeScreen(mc);
                List<String> server = serverUpgrades(pos);
                List<String> client = clientUpgrades(s);
                boolean in = server.contains(ins.card);
                check(tag + ": " + ins.card + " (" + ins.mode + ") " + (ins.accepted ? "installed" : "refused"), in == ins.accepted, "server upgrades " + server);
                check(tag + ": client upgrade slots match the server after " + ins.card, client.equals(server), "client " + client + " server " + server);

                if (!ins.accepted && !s.getMenu().getCarried().isEmpty()) {
                    // A refused clicked card is still on the cursor: put it back where it came from.
                    Slot back = emptyInvSlot(mc);
                    TagBusCheck.click(mc, s.getGuiLeft() + back.x + 8, s.getGuiTop() + back.y + 8);
                }
            });
        }

        step(tag + " hover card", 3, () -> {
            var s = aeScreen(mc);
            Slot up = ((AEBaseMenu) s.getMenu()).getSlots(SlotSemantics.UPGRADE).get(0);
            TagBusCheck.mouseTo(mc, s.getGuiLeft() + up.x + 8, s.getGuiTop() + up.y + 8);
        });
        step(tag + " shot installed", 2, () -> shot(mc, "smc-1" + (tag.equals("sca") ? "1" : "3") + "-" + tag + "-cards-installed"));
        List<String> before = new ArrayList<>();
        step(tag + " close", 10, () -> {
            before.addAll(serverUpgrades(pos));
            TagBusCheck.key(mc, GLFW.GLFW_KEY_ESCAPE, 0);
        });
        step(tag + " closed", 5, () -> check(tag + ": Escape closed the screen", mc.screen == null, String.valueOf(mc.screen)));
        openSteps(mc, pos, "reopen " + tag);
        until(tag + " screen again", 100, () -> aeScreen(mc) != null);
        step(tag + " reopened", 5, () -> {
            var s = aeScreen(mc);
            check(tag + ": cards still installed after reopening (server)", serverUpgrades(pos).equals(before), serverUpgrades(pos) + " vs " + before);
            check(tag + ": cards shown after reopening (client)", clientUpgrades(s).equals(before), clientUpgrades(s) + " vs " + before);
            info(tag + " installed: " + before);
            Slot up = ((AEBaseMenu) s.getMenu()).getSlots(SlotSemantics.UPGRADE).get(1);
            TagBusCheck.mouseTo(mc, s.getGuiLeft() + up.x + 8, s.getGuiTop() + up.y + 8);
        });
        step(tag + " shot reopened", 2, () -> shot(mc, "smc-1" + (tag.equals("sca") ? "2" : "4") + "-" + tag + "-reopened"));
        step(tag + " close 2", 5, () -> mc.player.closeContainer());
        step(tag + " inputs after insertion", 0, () -> {
            // A shift-clicked card the upgrade slots refuse is not lost: AE2's quick move puts it into the machine's
            // input slots. Record that, then empty the inputs for the capacity test.
            List<String> left = onServer(() -> {
                List<String> l = new ArrayList<>();
                InternalInventory in = (InternalInventory) call(level().getBlockEntity(pos), "getInput");
                for (int i = 0; i < in.size(); i++) {
                    if (!in.getStackInSlot(i).isEmpty())
                        l.add(i + ":" + itemId(in.getStackInSlot(i)) + "x" + in.getStackInSlot(i).getCount());
                    in.setItemDirect(i, ItemStack.EMPTY);
                }
                return l;
            });
            info(tag + ": machine input slots after the insertion test (then cleared): " + left);
        });
    }

    // ---- 3 ----

    private static final List<int[]> SAMPLES = new ArrayList<>();
    private static volatile BlockPos sampling;
    private static boolean samplingSca;
    private static int sampleTicks;
    private static final int SAMPLE_TICKS = 240;

    private static void exportRun(Minecraft mc, BlockPos pos, String tag, String card, boolean sca) {
        Map<String, Integer> start = new LinkedHashMap<>();
        step(tag + " fill", 0, () -> {
            String err = onServer(() -> {
                Object be = level().getBlockEntity(pos);

                if (card != null) {
                    ItemStack rest = ((IUpgradeableObject) be).getUpgrades().addItems(new ItemStack(item(card)));
                    if (!rest.isEmpty())
                        return "card refused";
                }

                ((IConfigurableObject) be).getConfigManager().putSetting(Settings.AUTO_EXPORT, YesNo.YES);
                @SuppressWarnings("unchecked")
                Set<Direction> sides = (Set<Direction>) call(be, "getOutputSides");
                sides.addAll(List.of(Direction.values()));
                InternalInventory in = (InternalInventory) call(be, "getInput");

                if (sca) {
                    // fluix_transformation: 4 charged certus + 4 redstone + 4 quartz + 100 mB water -> 8 fluix crystals
                    String[] ids = {"ae2:charged_certus_quartz_crystal", "minecraft:redstone", "minecraft:quartz"};
                    for (int i = 0; i < 9; i++)
                        in.insertItem(i, new ItemStack(item(ids[i / 3]), 64), false);
                    ((GenericStackInv) call(be, "getTank")).insert(0, AEFluidKey.of(Fluids.WATER), 16000, Actionable.MODULATE);
                } else {
                    // calculation_processor: 1 quartz block -> 4 printed calculation processors
                    in.insertItem(0, new ItemStack(item("ae2:quartz_block"), 64), false);
                }
                return null;
            });
            check(tag + " machine filled", err == null, String.valueOf(err));
            start.putAll(machineState(pos, sca));
            SAMPLES.clear();
            sampleTicks = 0;
            samplingSca = sca;
            sampling = pos;
        });
        until(tag + " sampled", SAMPLE_TICKS + 100, () -> sampling == null);
        step(tag + " result", 0, () -> {
            Map<String, Integer> end = machineState(pos, sca);
            String product = sca ? "ae2:fluix_crystal" : "ae2:printed_calculation_processor";
            int perOp = sca ? 8 : 4;
            int produced = end.getOrDefault("out:" + product, 0) + end.getOrDefault("chest:" + product, 0);
            int ops = produced / perOp;
            List<String> bad = new ArrayList<>();

            if (produced % perOp != 0)
                bad.add("produced " + produced + " not a multiple of " + perOp);

            if (sca) {
                for (String in : List.of("ae2:charged_certus_quartz_crystal", "minecraft:redstone", "minecraft:quartz")) {
                    int used = start.getOrDefault("in:" + in, 0) - end.getOrDefault("in:" + in, 0);
                    if (used != ops * 4)
                        bad.add(in + " used " + used + " expected " + ops * 4);
                }
                int water = start.getOrDefault("water", 0) - end.getOrDefault("water", 0);
                if (water != ops * 100)
                    bad.add("water used " + water + " expected " + ops * 100);
            } else {
                int used = start.getOrDefault("in:ae2:quartz_block", 0) - end.getOrDefault("in:ae2:quartz_block", 0);
                if (used != ops)
                    bad.add("quartz blocks used " + used + " expected " + ops);
            }

            int maxPerTick = 0, ticksWithOutput = 0, firstTick = -1, lastTick = -1;
            for (int i = 1; i < SAMPLES.size(); i++) {
                int d = SAMPLES.get(i)[0] - SAMPLES.get(i - 1)[0];
                if (d > 0) {
                    ticksWithOutput++;
                    if (firstTick < 0)
                        firstTick = i;
                    lastTick = i;
                }
                maxPerTick = Math.max(maxPerTick, d);
            }

            info(tag + ": start " + start + " end " + end);
            info(tag + ": " + produced + " " + product + " (" + ops + " ops) in " + SAMPLES.size() + " ticks; most in one tick "
                    + maxPerTick + " (" + maxPerTick / perOp + " ops = " + (maxPerTick / perOp + 7) / 8 + "+ crafts of up to 8); ticks with output "
                    + ticksWithOutput + ", first " + firstTick + ", last " + lastTick);
            check(tag + ": inputs consumed exactly match outputs (no dupes, no loss)", bad.isEmpty(), bad.toString());
            check(tag + ": produced something", produced > 0, "0");
            RESULTS.put(tag, new int[] {produced, maxPerTick});

            if (tag.endsWith("-warp")) {
                int[] base = RESULTS.get(tag.replace("-warp", "-nocard"));
                if (base != null)
                    check(tag + ": warp card faster than no card with auto-export", produced > base[0], produced + " vs " + base[0]);
            }
        });
    }

    private static final Map<String, int[]> RESULTS = new LinkedHashMap<>();

    private static void onServerTick(ServerTickEvent.Post e) {
        BlockPos pos = sampling;

        if (pos == null)
            return;

        Map<String, Integer> st = machineStateHere(pos, samplingSca);
        String product = samplingSca ? "ae2:fluix_crystal" : "ae2:printed_calculation_processor";
        SAMPLES.add(new int[] {st.getOrDefault("out:" + product, 0) + st.getOrDefault("chest:" + product, 0)});

        if (++sampleTicks >= SAMPLE_TICKS)
            sampling = null;
    }

    /** Input items, output slot, chest above and tank, read on the server thread. */
    private static Map<String, Integer> machineState(BlockPos pos, boolean sca) {
        return onServer(() -> machineStateHere(pos, sca));
    }

    private static Map<String, Integer> machineStateHere(BlockPos pos, boolean sca) {
        Map<String, Integer> m = new LinkedHashMap<>();
        Object be = level().getBlockEntity(pos);

        if (be == null)
            return m;

        InternalInventory in = (InternalInventory) call(be, "getInput");
        InternalInventory out = (InternalInventory) call(be, "getOutput");

        for (int i = 0; i < in.size(); i++)
            add(m, "in:", in.getStackInSlot(i));

        add(m, "out:", out.getStackInSlot(0));
        var chest = level().getCapability(Capabilities.ItemHandler.BLOCK, pos.above(), Direction.DOWN);

        if (chest != null)
            for (int i = 0; i < chest.getSlots(); i++)
                add(m, "chest:", chest.getStackInSlot(i));

        if (sca) {
            GenericStack f = ((GenericStackInv) call(be, "getTank")).getStack(0);
            m.put("water", f == null ? 0 : (int) f.amount());
        }

        return m;
    }

    private static void add(Map<String, Integer> m, String prefix, ItemStack s) {
        if (!s.isEmpty())
            m.merge(prefix + itemId(s), s.getCount(), Integer::sum);
    }

    // ---- 4 ----

    private static void capacity(Minecraft mc, BlockPos pos, String id, String tag, boolean removeCard) {
        String filler = "minecraft:cobblestone";
        step(tag + " overfill", 5, () -> {
            String r = onServer(() -> {
                var h = level().getCapability(Capabilities.ItemHandler.BLOCK, pos, Direction.NORTH);
                if (h == null)
                    return "no item handler";
                int put = 0;
                for (int k = 0; k < 3; k++) {
                    ItemStack rest = h.insertItem(0, new ItemStack(item(filler), 64), false);
                    put += 64 - rest.getCount();
                }
                return "inserted " + put + " through the side item handler (like a hopper/ME); slot 0 now "
                        + ((InternalInventory) call(level().getBlockEntity(pos), "getInput")).getStackInSlot(0).getCount();
            });
            info(tag + " capacity: " + r);
            check(tag + ": capacity card lets a slot hold more than 64", inputCount(pos) > 64, r);
        });
        openSteps(mc, pos, "open " + tag + " capacity");
        until(tag + " capacity screen", 100, () -> aeScreen(mc) != null);
        step(tag + " capacity hover", 3, () -> {
            var s = aeScreen(mc);
            Slot in = ((AEBaseMenu) s.getMenu()).getSlots(SlotSemantics.MACHINE_INPUT).get(0);
            check(tag + ": client input slot shows the over-64 count", in.getItem().getCount() == inputCount(pos),
                    in.getItem().getCount() + " vs server " + inputCount(pos));
            TagBusCheck.mouseTo(mc, s.getGuiLeft() + in.x + 8, s.getGuiTop() + in.y + 8);
        });
        step(tag + " capacity shot", 2, () -> shot(mc, "smc-4" + (removeCard ? "0" : "2") + "-" + tag + "-over64"));

        if (removeCard) {
            step(tag + " pick capacity card", 3, () -> {
                var s = aeScreen(mc);
                Slot card = null;
                for (Slot u : ((AEBaseMenu) s.getMenu()).getSlots(SlotSemantics.UPGRADE))
                    if (itemId(u.getItem()).equals("ae2_overclocked:capacity_card"))
                        card = u;
                check(tag + ": capacity card in an upgrade slot", card != null, clientUpgrades(s).toString());
                if (card != null)
                    TagBusCheck.click(mc, s.getGuiLeft() + card.x + 8, s.getGuiTop() + card.y + 8);
            });
            step(tag + " drop capacity card", 3, () -> {
                var s = aeScreen(mc);
                String carried = itemId(s.getMenu().getCarried());
                info(tag + ": after clicking the capacity card the cursor holds " + carried + " x" + s.getMenu().getCarried().getCount());
                if (!s.getMenu().getCarried().isEmpty()) {
                    Slot back = emptyInvSlot(mc);
                    TagBusCheck.click(mc, s.getGuiLeft() + back.x + 8, s.getGuiTop() + back.y + 8);
                }
            });
            step(tag + " card removed", 3, () -> {
                var s = aeScreen(mc);
                List<String> up = serverUpgrades(pos);
                info(tag + ": upgrades after removal " + up + "; input slot 0 holds " + inputCount(pos) + " (client "
                        + ((AEBaseMenu) s.getMenu()).getSlots(SlotSemantics.MACHINE_INPUT).get(0).getItem().getCount() + ")");
                check(tag + ": capacity card could be removed", !up.contains("ae2_overclocked:capacity_card"), up.toString());
                check(tag + ": items kept in the slot after removing the card (none lost)", inputCount(pos) == 192, "slot holds " + inputCount(pos));
                Slot in = ((AEBaseMenu) s.getMenu()).getSlots(SlotSemantics.MACHINE_INPUT).get(0);
                TagBusCheck.mouseTo(mc, s.getGuiLeft() + in.x + 8, s.getGuiTop() + in.y + 8);
            });
            step(tag + " card removed shot", 2, () -> shot(mc, "smc-41-" + tag + "-card-removed"));
            step(tag + " take stack", 3, () -> {
                // Shift-click the over-full slot: how much reaches the player, how much stays.
                var s = aeScreen(mc);
                Slot in = ((AEBaseMenu) s.getMenu()).getSlots(SlotSemantics.MACHINE_INPUT).get(0);
                int invBefore = playerCount(filler);
                mc.gameMode.handleInventoryMouseClick(s.getMenu().containerId, in.index, 0, ClickType.QUICK_MOVE, mc.player);
                TAKE.put(tag, invBefore);
            });
            step(tag + " took stack", 3, () -> {
                int got = playerCount(filler) - TAKE.get(tag);
                info(tag + ": shift-click on the slot moved " + got + " to the player; slot now " + inputCount(pos));
                check(tag + ": shift-click out of the over-full slot conserves items", got + inputCount(pos) == 192, got + " + " + inputCount(pos));
            });
        }

        step(tag + " close capacity", 5, () -> mc.player.closeContainer());
        step(tag + " break", 10, () -> {
            int left = inputCount(pos);
            BREAK.put(tag, left);
            String r = onServer(() -> {
                var sp = Minecraft.getInstance().getSingleplayerServer().getPlayerList().getPlayers().get(0);
                level().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(4)).forEach(ItemEntity::discard);
                // Out of pickup range, so the drops stay on the ground to be counted.
                sp.teleportTo(pos.getX() + 0.5, pos.getY(), pos.getZ() - 12.5);
                // A real survival break with the right tool, like a player would.
                sp.setGameMode(GameType.SURVIVAL);
                ItemStack held = sp.getMainHandItem().copy();
                sp.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_PICKAXE));
                boolean ok = sp.gameMode.destroyBlock(pos);
                sp.setItemInHand(InteractionHand.MAIN_HAND, held);
                sp.setGameMode(GameType.CREATIVE);
                return "destroyBlock=" + ok;
            });
            info(tag + ": broke the machine in survival (" + r + ") holding " + left + " " + filler);
        });
        step(tag + " drops", 0, () -> {
            Map<String, Integer> drops = onServer(() -> {
                Map<String, Integer> m = new LinkedHashMap<>();
                List<String> stacks = new ArrayList<>();
                for (ItemEntity ie : level().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(4))) {
                    add(m, "", ie.getItem());
                    stacks.add(itemId(ie.getItem()) + "x" + ie.getItem().getCount());
                }
                info(tag + ": dropped entities " + stacks);
                return m;
            });
            int left = BREAK.get(tag);
            int dropped = drops.getOrDefault(filler, 0);
            info(tag + ": drops " + drops);
            check(tag + ": breaking drops every item the slot held (" + left + ")", dropped == left, "dropped " + dropped + " of " + left);
            check(tag + ": breaking drops the machine", drops.containsKey(id), drops.toString());
        });
        step(tag + " drops shot", 0, () -> tp(mc, pos));
        step(tag + " drops shot 2", 5, () -> {
            mc.player.setXRot(60);
        });
        step(tag + " drops shot 3", 3, () -> shot(mc, "smc-4" + (removeCard ? "3" : "4") + "-" + tag + "-broken-drops"));
    }

    private static final Map<String, Integer> TAKE = new LinkedHashMap<>();
    private static final Map<String, Integer> BREAK = new LinkedHashMap<>();

    private static int inputCount(BlockPos pos) {
        return onServer(() -> {
            Object be = level().getBlockEntity(pos);
            return be == null ? -1 : ((InternalInventory) call(be, "getInput")).getStackInSlot(0).getCount();
        });
    }

    private static int playerCount(String id) {
        return onServer(() -> {
            var sp = Minecraft.getInstance().getSingleplayerServer().getPlayerList().getPlayers().get(0);
            int n = 0;
            for (ItemStack s : sp.getInventory().items)
                if (itemId(s).equals(id))
                    n += s.getCount();
            return n;
        });
    }

    // ---- helpers ----

    private static AbstractContainerScreen<?> aeScreen(Minecraft mc) {
        return mc.screen instanceof AbstractContainerScreen<?> s && s.getMenu() instanceof AEBaseMenu ? s : null;
    }

    private static Slot invSlotWith(Minecraft mc, String id) {
        var s = aeScreen(mc);
        for (Slot slot : s.getMenu().slots)
            if (slot.container instanceof Inventory && itemId(slot.getItem()).equals(id))
                return slot;
        return null;
    }

    private static Slot emptyInvSlot(Minecraft mc) {
        var s = aeScreen(mc);
        for (Slot slot : s.getMenu().slots)
            if (slot.container instanceof Inventory && slot.getContainerSlot() >= 9 && slot.getItem().isEmpty())
                return slot;
        return null;
    }

    private static Slot firstEmptyUpgrade(AbstractContainerScreen<?> s) {
        for (Slot u : ((AEBaseMenu) s.getMenu()).getSlots(SlotSemantics.UPGRADE))
            if (u.getItem().isEmpty() && u.isActive())
                return u;
        return null;
    }

    private static List<String> clientUpgrades(AbstractContainerScreen<?> s) {
        List<String> l = new ArrayList<>();
        for (Slot u : ((AEBaseMenu) s.getMenu()).getSlots(SlotSemantics.UPGRADE))
            if (!u.getItem().isEmpty())
                l.add(itemId(u.getItem()));
        return l;
    }

    private static List<String> serverUpgrades(BlockPos pos) {
        return onServer(() -> {
            List<String> l = new ArrayList<>();
            Object be = level().getBlockEntity(pos);
            for (ItemStack s : ((IUpgradeableObject) be).getUpgrades())
                if (!s.isEmpty())
                    l.add(itemId(s));
            return l;
        });
    }

    /** Teleport first and let the server settle, then a real empty-hand right click on the top face. */
    private static void openSteps(Minecraft mc, BlockPos pos, String name) {
        step(name + " tp", 10, () -> tp(mc, pos));
        step(name, 0, () -> open(mc, pos));
    }

    private static void open(Minecraft mc, BlockPos pos) {
        mc.player.getInventory().selected = 8;
        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                new BlockHitResult(new Vec3(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5), Direction.UP, pos, false));
    }

    private static void tp(Minecraft mc, BlockPos pos) {
        mc.player.connection.sendCommand(String.format(java.util.Locale.ROOT, "tp @s %.1f %d %.1f 0 30", pos.getX() + 0.5, pos.getY(), pos.getZ() - 1.5));
    }

    private static void place(Minecraft mc, BlockPos p, String block) {
        setblock(mc, p, block);
        // Power from a creative energy cell beside it (a grid of its own).
        setblock(mc, p.offset(1, 0, 0), "ae2:creative_energy_cell");
    }

    private static void setblock(Minecraft mc, BlockPos p, String block) {
        cmd(mc, "setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " " + block);
    }

    private static String blockId(BlockPos p) {
        return onServer(() -> BuiltInRegistries.BLOCK.getKey(level().getBlockState(p).getBlock()).toString());
    }

    private static Item item(String id) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
    }

    private static String itemId(ItemStack s) {
        return s.isEmpty() ? "empty" : BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
    }

    private static Object call(Object o, String method) {
        try {
            return o.getClass().getMethod(method).invoke(o);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(method + " on " + o.getClass().getName(), e);
        }
    }

    private static ServerLevel level() {
        return Minecraft.getInstance().getSingleplayerServer().overworld();
    }

    private static <T> T onServer(Supplier<T> s) {
        var server = Minecraft.getInstance().getSingleplayerServer();
        if (server.isSameThread())
            return s.get();
        try {
            return server.submit(s).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException("server read failed", e);
        }
    }

    private static void cmd(Minecraft mc, String c) {
        mc.player.connection.sendCommand(c);
    }

    private static void shot(Minecraft mc, String name) {
        mc.getToasts().clear();
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), c -> LOG.info("shot {}", name));
    }

    private static void check(String name, boolean ok, String detail) {
        if (!ok)
            failures++;

        REPORT.add((ok ? "PASS " : "FAIL ") + name + (ok ? "" : " - " + detail));
    }

    private static void info(String s) {
        REPORT.add("INFO " + s);
    }

    private static void finish(Minecraft mc) {
        if (finished)
            return;

        finished = true;
        REPORT.add(0, (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)") + " - super machine check");

        try {
            Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-supermachine-check.txt"), REPORT);
        } catch (IOException e) {
            LOG.error("could not write the super machine report", e);
        }

        LOG.info("super machine check done: {} failure(s)", failures);
        mc.stop();
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-supermachine";
        Path dir = mc.gameDirectory.toPath().resolve("saves").resolve(world);

        if (Files.exists(dir)) {
            try (var walk = Files.walk(dir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            } catch (IOException ignored) {
            }
        }

        var settings = new LevelSettings(world, GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(world, settings, new WorldOptions(0L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                new TitleScreen());
    }
}
