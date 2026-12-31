package dev.watdafawx.foxstweaks.client.dev;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;

import appeng.api.upgrades.IUpgradeInventory;
import appeng.menu.AEBaseMenu;
import appeng.menu.SlotSemantics;
import appeng.menu.slot.AppEngSlot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Dev-only GUI check of ae2helpers' card slot below the upgrade column ({@code build.bat runAccelGuiCheck}, on rig):
 * opens pattern providers, installs the card with a real shift-click, checks that no two slots overlap, hovers the
 * card slot for its tooltip and screenshots. Writes {@code foxstweaks-accel-gui-check.txt} and quits.
 */
public final class AccelGuiCheck {
    private static final String CARD = "ae2helpers:result_import_card";
    private static final List<String> REPORT = new ArrayList<>();
    private static final Queue<Runnable> STEPS = new ArrayDeque<>();
    private static int loaded, total, wait, failures;
    private static boolean worldRequested, planned, finished;

    private AccelGuiCheck() {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener(AccelGuiCheck::onTick);
    }

    private static void onTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (finished) {
            return;
        }
        mc.options.pauseOnLostFocus = false;
        if (!worldRequested && mc.getOverlay() == null
                && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            worldRequested = true;
            mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0);
            createWorld(mc);
        }
        if (++total > 20 * 60 * 5) {
            check("finished in time", false);
            finish(mc);
            return;
        }
        if (mc.player == null || mc.level == null || ++loaded < 60) {
            return;
        }
        if (!planned) {
            planned = true;
            mc.getWindow().setWindowed(1600, 900);
            plan(mc);
        }
        if (wait-- > 0) {
            return;
        }
        Runnable next = STEPS.poll();
        if (next == null) {
            finish(mc);
            return;
        }
        try {
            next.run();
        } catch (Throwable t) {
            t.printStackTrace();
            check("step threw " + t, false);
        }
        wait = 20;
    }

    private static void plan(Minecraft mc) {
        BlockPos base = mc.player.blockPosition();
        provider(mc, base.offset(3, 0, 0), "extendedae:ex_pattern_provider", "ex", true);
        provider(mc, base.offset(7, 0, 0), "ae2:pattern_provider", "ae2", true);
        provider(mc, base.offset(11, 0, 0), "neoecoae:large_integrated_working_station_interface", "eco-bus", false);
        provider(mc, base.offset(15, 0, 0), "insaneae:quantum_cpu", "quantum", false);
        station(mc, base.offset(19, 0, 0));
    }

    private static void provider(Minecraft mc, BlockPos pos, String block, String name, boolean wantsCard) {
        STEPS.add(() -> {
            cmd(mc, "setblock " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " " + block);
            cmd(mc, "setblock " + (pos.getX() + 1) + " " + pos.getY() + " " + pos.getZ() + " ae2:creative_energy_cell");
            cmd(mc, "clear @s");
            if (wantsCard) {
                cmd(mc, "item replace entity @s inventory.0 with " + CARD);
            }
            cmd(mc, "tp @s " + (pos.getX() + 0.5) + " " + pos.getY() + " " + (pos.getZ() - 1.5) + " 0 30");
        });
        STEPS.add(() -> {
            mc.player.getInventory().selected = 8;
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, new BlockHitResult(
                    new Vec3(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5), Direction.UP, pos, false));
        });
        STEPS.add(() -> {
            var screen = screen(mc);
            check(name + " screen open", screen != null);
            if (screen == null) {
                return;
            }
            var menu = (AEBaseMenu) screen.getMenu();
            for (Slot slot : menu.slots) {
                if (slot.container instanceof Inventory && !slot.getItem().isEmpty()) {
                    mc.gameMode.handleInventoryMouseClick(menu.containerId, slot.index, 0, ClickType.QUICK_MOVE, mc.player);
                    break;
                }
            }
        });
        STEPS.add(() -> {
            var screen = screen(mc);
            if (screen == null) {
                return;
            }
            var menu = (AEBaseMenu) screen.getMenu();
            if (wantsCard) {
                var server = mc.getSingleplayerServer();
                server.submit(() -> {
                    var remote = (AEBaseMenu) server.getPlayerList().getPlayers().get(0).containerMenu;
                    var stack = new net.minecraft.world.item.ItemStack(
                            BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(CARD)));
                    for (Slot slot : remote.slots) {
                        if (isCardSlot(slot) || remote.getSlotSemantic(slot) == SlotSemantics.UPGRADE) {
                            REPORT.add("INFO server slot " + slot.index + " card=" + isCardSlot(slot) + " semantic="
                                    + remote.getSlotSemantic(slot).id() + " mayPlace=" + slot.mayPlace(stack)
                                    + " item=" + id(slot));
                        }
                    }
                }).join();
            }
            List<Slot> column = menu.getSlots(SlotSemantics.UPGRADE);
            List<Slot> cardSlots = menu.slots.stream().filter(AccelGuiCheck::isCardSlot).toList();
            if (wantsCard) {
                check(name + " card slot is below the upgrade column", cardSlots.size() == 1
                        && !column.contains(cardSlots.get(0))
                        && column.stream().allMatch(s -> s.y < cardSlots.get(0).y));
                check(name + " card installed by shift-click",
                        cardSlots.stream().anyMatch(s -> id(s).equals(CARD)));
            } else {
                check(name + " has no card slot", cardSlots.isEmpty());
            }
            check(name + " no overlapping slots", overlaps(menu) == null);
            if (!cardSlots.isEmpty()) {
                Slot first = cardSlots.get(0);
                TagBusCheck.mouseTo(mc, screen.getGuiLeft() + first.x + 8, screen.getGuiTop() + first.y - 3);
            }
        });
        STEPS.add(() -> {
            mc.getToasts().clear();
            Screenshot.grab(mc.gameDirectory, "accel-" + name + ".png", mc.getMainRenderTarget(), c -> {
            });
        });
        STEPS.add(() -> mc.player.closeContainer());
    }

    /** The ECO station's menu is its own, not an AE2 one: shift-click the card and read the block on the server. */
    private static void station(Minecraft mc, BlockPos pos) {
        STEPS.add(() -> {
            cmd(mc, "setblock " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " neoecoae:integrated_working_station");
            cmd(mc, "clear @s");
            cmd(mc, "item replace entity @s inventory.0 with insaneae:warp_card");
            cmd(mc, "tp @s " + (pos.getX() + 0.5) + " " + pos.getY() + " " + (pos.getZ() - 1.5) + " 0 30");
        });
        STEPS.add(() -> {
            mc.player.getInventory().selected = 8;
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, new BlockHitResult(
                    new Vec3(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5), Direction.UP, pos, false));
        });
        STEPS.add(() -> {
            check("eco-station screen open", mc.screen instanceof AbstractContainerScreen<?>);
            var menu = mc.player.containerMenu;
            for (Slot slot : menu.slots) {
                if (slot.container instanceof Inventory && !slot.getItem().isEmpty()) {
                    mc.gameMode.handleInventoryMouseClick(menu.containerId, slot.index, 0, ClickType.QUICK_MOVE, mc.player);
                    break;
                }
            }
        });
        STEPS.add(() -> {
            var server = mc.getSingleplayerServer();
            boolean installed = server.submit(() -> {
                var be = server.overworld().getBlockEntity(pos);
                var upgrades = ((appeng.api.upgrades.IUpgradeableObject) be).getUpgrades();
                return upgrades.getInstalledUpgrades(
                        BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse("insaneae:warp_card"))) == 1;
            }).join();
            check("eco-station took the warp card by shift-click", installed);
            if (mc.screen instanceof AbstractContainerScreen<?> screen) {
                for (Slot slot : screen.getMenu().slots) {
                    if (!(slot.container instanceof Inventory) && id(slot).equals("insaneae:warp_card")) {
                        TagBusCheck.mouseTo(mc, screen.getGuiLeft() + slot.x + 8, screen.getGuiTop() + slot.y - 3);
                        break;
                    }
                }
            }
        });
        STEPS.add(() -> {
            mc.getToasts().clear();
            Screenshot.grab(mc.gameDirectory, "accel-eco-station.png", mc.getMainRenderTarget(), c -> {
            });
        });
        STEPS.add(() -> mc.player.closeContainer());
    }

    private static AbstractContainerScreen<?> screen(Minecraft mc) {
        return mc.screen instanceof AbstractContainerScreen<?> s && s.getMenu() instanceof AEBaseMenu ? s : null;
    }

    private static boolean isCardSlot(Slot slot) {
        return slot instanceof AppEngSlot ae && ae.getInventory() instanceof IUpgradeInventory inventory
                && BuiltInRegistries.ITEM.getKey(inventory.getUpgradableItem().asItem()).toString().equals(CARD);
    }

    private static String id(Slot slot) {
        return BuiltInRegistries.ITEM.getKey(slot.getItem().getItem()).toString();
    }

    private static String overlaps(AEBaseMenu menu) {
        List<Slot> active = menu.slots.stream().filter(s -> s.isActive() && s.x >= -500 && s.y >= -500).toList();
        for (int i = 0; i < active.size(); i++) {
            for (int j = i + 1; j < active.size(); j++) {
                Slot a = active.get(i);
                Slot b = active.get(j);
                if (Math.abs(a.x - b.x) < 16 && Math.abs(a.y - b.y) < 16) {
                    REPORT.add("INFO overlap " + a.index + "@" + a.x + "," + a.y + " " + b.index + "@" + b.x + "," + b.y);
                    return "overlap";
                }
            }
        }
        return null;
    }

    private static void cmd(Minecraft mc, String command) {
        mc.player.connection.sendCommand(command);
    }

    private static void check(String what, boolean ok) {
        if (!ok) {
            failures++;
        }
        REPORT.add((ok ? "PASS " : "FAIL ") + what);
    }

    private static void finish(Minecraft mc) {
        finished = true;
        REPORT.add(0, failures == 0 ? "ALL PASS" : failures + " FAILURE(S)");
        try {
            Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-accel-gui-check.txt"), REPORT);
        } catch (IOException e) {
            e.printStackTrace();
        }
        mc.stop();
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-accelgui";
        Path dir = mc.gameDirectory.toPath().resolve("saves").resolve(world);
        if (Files.exists(dir)) {
            try (var walk = Files.walk(dir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            } catch (IOException ignored) {
            }
        }
        var settings = new LevelSettings(world, GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(),
                WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(world, settings, new WorldOptions(0L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value()
                        .createWorldDimensions(),
                new TitleScreen());
    }
}
