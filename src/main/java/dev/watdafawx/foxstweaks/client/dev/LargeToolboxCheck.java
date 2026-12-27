package dev.watdafawx.foxstweaks.client.dev;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.client.toolbox.LargeToolboxScreen;
import dev.watdafawx.foxstweaks.toolbox.LargeToolbox;
import dev.watdafawx.foxstweaks.toolbox.LargeToolboxBlockEntity;
import dev.watdafawx.foxstweaks.toolbox.LargeToolboxHandler;
import dev.watdafawx.foxstweaks.toolbox.LargeToolboxInventory;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitDisplayMenu;
import io.github.watdafawx.foxui.KitEditBox;
import io.github.watdafawx.foxui.KitPopover;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Dev-only end-to-end check of the Large Toolbox ({@code build.bat runLargeToolboxCheck}, needs Create in
 * {@code run-create/mods}): fills a box, opens it, drives the real screen (view toggle, page scroll, clicks), checks the lid
 * and drawers animate, that contents survive being picked up and placed, and that equip / top-up / unlink work.
 * Writes {@code foxstweaks-largetoolbox-check.txt} and screenshots in the game dir, then quits.
 */
public final class LargeToolboxCheck {
    private static final Logger LOG = LogUtils.getLogger();

    private record Step(int waitTicks, Runnable run) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static int failures, tick, nextAt, index;
    private static boolean worldRequested;

    private static final BlockPos BOX = new BlockPos(0, -60, 3);
    private static final BlockPos COPY = new BlockPos(4, -60, 3);

    public static void install() {
        NeoForge.EVENT_BUS.addListener(LargeToolboxCheck::onTick);

        // Place the box, fill it, stand the player in front of it.
        add(30, () -> {
            var mc = Minecraft.getInstance();
            // 1080p, like every other check; tall enough for the whole 255px screen at GUI scale 2.
            org.lwjgl.glfw.GLFW.glfwSetWindowSize(mc.getWindow().getWindow(), 1920, 1080);
            mc.options.guiScale().set(2);
            var server = mc.getSingleplayerServer();
            server.submit(() -> {
                ServerLevel level = server.overworld();
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.teleportTo(level, 0.5, -60.0, 7.5, 180.0F, 25.0F);
                level.setBlockAndUpdate(BOX, LargeToolbox.BLOCK.get().defaultBlockState()
                        .setValue(HorizontalDirectionalBlock.FACING, Direction.EAST));
                var box = (LargeToolboxBlockEntity) level.getBlockEntity(BOX);
                check("box block entity exists", box != null, "null");
                if (box == null)
                    return;
                var inv = box.inventory();
                fill(inv, new ItemStack(Items.COBBLESTONE, 64), 0);
                fill(inv, new ItemStack(Items.COBBLESTONE, 36), 0);
                fill(inv, new ItemStack(Items.DIRT, 64), 1);
                fill(inv, new ItemStack(Items.IRON_INGOT, 20), 2);
                fill(inv, new ItemStack(Items.DIAMOND_PICKAXE), 3);
                fill(inv, new ItemStack(Items.OAK_LOG, 10), 4);
                fill(inv, new ItemStack(Items.TORCH, 64), 5);
                fill(inv, new ItemStack(Items.APPLE, 5), 6);
                fill(inv, new ItemStack(Items.BREAD, 12), 7);
                fill(inv, new ItemStack(Items.SAND, 30), 12);
                fill(inv, new ItemStack(Items.STICK, 3), 15);
                box.syncNow();
                check("cobblestone fills compartment 0 across stacks", inv.totalCount(0) == 100, "count=" + inv.totalCount(0));
                check("filter set on compartment 0", inv.filter(0).is(Items.COBBLESTONE), String.valueOf(inv.filter(0)));
                check("second-page compartment filled", inv.totalCount(12) == 30, "count=" + inv.totalCount(12));
                check("different item refused by a used compartment",
                        inv.distributeToCompartment(new ItemStack(Items.DIRT, 5), 0, true).getCount() == 5, "accepted");
                try {
                    ClientConfig.LARGE_TOOLBOX_ROWS.set(false);
                } catch (IllegalStateException ignored) {
                }
            }).join();
        });

        // A box nobody has open is closed.
        add(10, () -> {
            var mc = Minecraft.getInstance();
            var box = clientBox();
            check("client sees the box", box != null, "null");
            if (box != null) {
                check("closed: lid shut", box.lid(1f) < 0.01f, "lid=" + box.lid(1f));
                check("closed: drawers in", box.drawers(1f) < 0.01f, "drawers=" + box.drawers(1f));
            }
            shot(mc, "toolbox-0-closed.png");
        });

        // Opened (no screen): the lid and drawers move.
        add(5, () -> {
            var server = Minecraft.getInstance().getSingleplayerServer();
            server.submit(() -> ((LargeToolboxBlockEntity) server.overworld().getBlockEntity(BOX)).openStart()).join();
        });
        add(25, () -> {
            var mc = Minecraft.getInstance();
            var box = clientBox();
            if (box != null) {
                check("opened: lid up", box.lid(1f) > 0.95f, "lid=" + box.lid(1f));
                check("opened: drawers out", box.drawers(1f) > 0.9f, "drawers=" + box.drawers(1f));
            }
            shot(mc, "toolbox-1-open-in-world.png");
            var server = mc.getSingleplayerServer();
            server.submit(() -> ((LargeToolboxBlockEntity) server.overworld().getBlockEntity(BOX)).openStop()).join();
        });
        add(25, () -> {
            var box = clientBox();
            if (box != null)
                check("closed again: lid shut", box.lid(1f) < 0.05f, "lid=" + box.lid(1f));
        });

        // Open the real menu in the circle view.
        add(5, () -> {
            var server = Minecraft.getInstance().getSingleplayerServer();
            server.submit(() -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                var box = (LargeToolboxBlockEntity) server.overworld().getBlockEntity(BOX);
                player.openMenu(box, buf -> buf.writeBlockPos(BOX));
            }).join();
        });
        add(25, () -> {
            var mc = Minecraft.getInstance();
            check("menu screen opened", mc.screen instanceof LargeToolboxScreen, String.valueOf(mc.screen));
            check("circle view by default", !ClientConfig.LARGE_TOOLBOX_ROWS.get(), "rows");
            var box = clientBox();
            if (box != null)
                check("screen open: lid up", box.lid(1f) > 0.95f, "lid=" + box.lid(1f));
            shot(mc, "toolbox-2-circle.png");
            if (ClientConfig.SPEC.isLoaded()) {
                ClientConfig.SPAWN_WARD_THEME.set(ClientConfig.SpawnWardThemeMode.LIGHT);
                ClientConfig.SPAWN_WARD_THEME.save();
            }
            if (mc.screen instanceof LargeToolboxScreen s)
                s.init(mc, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
        });
        add(5, () -> {
            var mc = Minecraft.getInstance();
            shot(mc, "large-toolbox-after-light.png");
            if (ClientConfig.SPEC.isLoaded()) {
                ClientConfig.SPAWN_WARD_THEME.set(ClientConfig.SpawnWardThemeMode.DARK);
                ClientConfig.SPAWN_WARD_THEME.save();
            }
            if (mc.screen instanceof LargeToolboxScreen s)
                s.init(mc, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
        });
        add(5, () -> {
            var mc = Minecraft.getInstance();
            shot(mc, "large-toolbox-after-dark.png");
            if (ClientConfig.SPEC.isLoaded()) {
                ClientConfig.SPAWN_WARD_THEME.set(ClientConfig.SpawnWardThemeMode.AUTO);
                ClientConfig.SPAWN_WARD_THEME.save();
            }
            if (mc.screen instanceof LargeToolboxScreen s)
                s.init(mc, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
        });

        // Next page in circle view, then toggle to rows with the real button.
        add(5, () -> {
            var mc = Minecraft.getInstance();
            if (mc.screen instanceof LargeToolboxScreen screen)
                screen.mouseScrolled(screen.getGuiLeft() + 120, screen.getGuiTop() + 80, 0, -1);
        });
        add(8, () -> shot(Minecraft.getInstance(), "toolbox-3-circle-page2.png"));
        add(5, () -> {
            var mc = Minecraft.getInstance();
            if (mc.screen instanceof LargeToolboxScreen screen)
                click(screen, panelX(screen) + 8 + 9, screen.getGuiTop() + 22 + 9);
        });
        add(10, () -> {
            var mc = Minecraft.getInstance();
            check("toggle switched to rows and saved", ClientConfig.LARGE_TOOLBOX_ROWS.get(), "still circle");
            shot(mc, "toolbox-4-rows.png");
        });

        // Pick up compartment 0, drop it into an empty one (rows: col 1, row 1 = compartment 9).
        add(5, () -> {
            var mc = Minecraft.getInstance();
            if (mc.screen instanceof LargeToolboxScreen screen)
                click(screen, rowX(screen, 0), rowY(screen, 0));
        });
        add(8, () -> {
            var mc = Minecraft.getInstance();
            var server = mc.getSingleplayerServer();
            ItemStack clientCarried = mc.player.containerMenu.getCarried();
            check("client picked up cobblestone", clientCarried.is(Items.COBBLESTONE) && !clientCarried.isEmpty(), String.valueOf(clientCarried));
            ItemStack serverCarried = server.submit(() -> server.getPlayerList().getPlayers().getFirst().containerMenu.getCarried()).join();
            check("server agrees on the carried stack", ItemStack.matches(clientCarried, serverCarried), clientCarried + " vs " + serverCarried);
            shot(mc, "toolbox-5-carrying.png");
        });
        add(5, () -> {
            var mc = Minecraft.getInstance();
            if (mc.screen instanceof LargeToolboxScreen screen)
                click(screen, rowX(screen, 9), rowY(screen, 9));
        });
        add(8, () -> {
            var mc = Minecraft.getInstance();
            var server = mc.getSingleplayerServer();
            server.submit(() -> {
                var box = (LargeToolboxBlockEntity) server.overworld().getBlockEntity(BOX);
                var inv = box.inventory();
                var player = server.getPlayerList().getPlayers().getFirst();
                int total = inv.totalCount(0) + inv.totalCount(9) + player.containerMenu.getCarried().getCount();
                check("cobblestone conserved across the move", total == 100, "total=" + total);
                check("empty compartment took the stack", inv.totalCount(9) > 0 && inv.filter(9).is(Items.COBBLESTONE),
                        "c9=" + inv.totalCount(9));
            }).join();
            shot(mc, "toolbox-6-moved.png");
        });

        // Shift-click an inventory-bound stack out of compartment 1 (dirt) into the player inventory.
        add(5, () -> {
            var mc = Minecraft.getInstance();
            // The screen turns shift+click into QUICK_MOVE on the compartment's first slot; send that directly (GLFW key state
            // cannot be faked from here).
            if (mc.screen instanceof LargeToolboxScreen screen)
                mc.gameMode.handleInventoryMouseClick(screen.getMenu().containerId, 1 * LargeToolboxInventory.STACKS, 0,
                        net.minecraft.world.inventory.ClickType.QUICK_MOVE, mc.player);
        });
        add(8, () -> {
            var mc = Minecraft.getInstance();
            var server = mc.getSingleplayerServer();
            server.submit(() -> {
                var box = (LargeToolboxBlockEntity) server.overworld().getBlockEntity(BOX);
                var player = server.getPlayerList().getPlayers().getFirst();
                int inInv = 0;
                for (ItemStack s : player.getInventory().items)
                    if (s.is(Items.DIRT))
                        inInv += s.getCount();
                check("shift-click moved dirt to the inventory", inInv > 0 && box.inventory().totalCount(1) + inInv == 64,
                        "inv=" + inInv + " box=" + box.inventory().totalCount(1));
            }).join();
        });

        // Close; the carried stack returns to the player, lid shuts.
        // onClose (not setScreen(null)) is what Esc does: it tells the server to close the menu too.
        add(5, () -> Minecraft.getInstance().screen.onClose());
        add(25, () -> {
            var box = clientBox();
            if (box != null)
                check("screen closed: lid shut again", box.lid(1f) < 0.05f, "lid=" + box.lid(1f));
        });

        // Contents survive pick up and placement as an item.
        add(5, () -> {
            var server = Minecraft.getInstance().getSingleplayerServer();
            server.submit(() -> {
                ServerLevel level = server.overworld();
                var box = (LargeToolboxBlockEntity) level.getBlockEntity(BOX);
                ItemStack stack = box.toStack();
                check("item carries contents component", stack.get(LargeToolbox.CONTENTS.get()) != null, "no component");
                level.setBlockAndUpdate(COPY, LargeToolbox.BLOCK.get().defaultBlockState());
                var copy = (LargeToolboxBlockEntity) level.getBlockEntity(COPY);
                copy.applyComponents(stack.getComponents(), DataComponentPatch.EMPTY);
                boolean same = true;
                var sb = new StringBuilder();
                for (int c = 0; c < LargeToolboxInventory.COMPARTMENTS; c++) {
                    if (copy.inventory().totalCount(c) != box.inventory().totalCount(c)
                            || !ItemStack.matches(copy.inventory().filter(c), box.inventory().filter(c))) {
                        same = false;
                        sb.append(" c").append(c);
                    }
                }
                check("placed copy has the same compartments and filters", same, "differs:" + sb);
                level.removeBlock(COPY, false);
            }).join();
        });

        // Equip: hotbar 0 <- compartment 12 (sand), top up, deposit extras.
        add(5, () -> {
            var server = Minecraft.getInstance().getSingleplayerServer();
            server.submit(() -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.getInventory().setItem(0, ItemStack.EMPTY);
                LargeToolboxHandler.equip(player, BOX, 12, 0);
                check("link recorded", player.getData(LargeToolbox.LINKS).forHotbar(0).isPresent(), "no link");
            }).join();
        });
        add(5, () -> {
            var server = Minecraft.getInstance().getSingleplayerServer();
            server.submit(() -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                var box = (LargeToolboxBlockEntity) server.overworld().getBlockEntity(BOX);
                ItemStack filled = player.getInventory().getItem(0);
                // The link fills the slot on the player's next tick.
                check("equip fills the hotbar slot from the box", filled.is(Items.SAND) && filled.getCount() == 30, String.valueOf(filled));
                player.getInventory().setItem(0, new ItemStack(Items.SAND, 4)); // used some
                box.inventory().distributeToCompartment(new ItemStack(Items.SAND, 40), 12, false);
            }).join();
        });
        add(5, () -> {
            var mc = Minecraft.getInstance();
            var server = mc.getSingleplayerServer();
            server.submit(() -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                ItemStack held = player.getInventory().getItem(0);
                check("hotbar slot topped back up to 32", held.is(Items.SAND) && held.getCount() == 32, String.valueOf(held));
            }).join();
            shot(mc, "toolbox-7-hud-marker.png");
        });

        // Equip wheel screen (constructor is package-private: reflection is fine in a dev check).
        add(5, () -> {
            var mc = Minecraft.getInstance();
            try {
                Class<?> wheel = Class.forName("dev.watdafawx.foxstweaks.client.toolbox.LargeToolboxWheel");
                Constructor<?> ctor = wheel.getDeclaredConstructor(LargeToolboxBlockEntity.class);
                ctor.setAccessible(true);
                mc.setScreen((Screen) ctor.newInstance(clientBox()));
            } catch (ReflectiveOperationException e) {
                check("wheel opens", false, e.toString());
            }
        });
        add(10, () -> {
            var mc = Minecraft.getInstance();
            shot(mc, "toolbox-8-wheel.png");
            mc.setScreen(null);
        });

        // Unlink + deposit when the box goes.
        add(5, () -> {
            var server = Minecraft.getInstance().getSingleplayerServer();
            server.submit(() -> {
                ServerLevel level = server.overworld();
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                LargeToolboxHandler.unlinkBox(level, BOX, true);
                check("unlink drops the link", player.getData(LargeToolbox.LINKS).forHotbar(0).isEmpty(), "still linked");
                check("unlink returns the linked stack", player.getInventory().getItem(0).isEmpty(),
                        String.valueOf(player.getInventory().getItem(0)));
                var box = (LargeToolboxBlockEntity) level.getBlockEntity(BOX);
                check("sand back in the box", box.inventory().totalCount(12) == 44,
                        "count=" + box.inventory().totalCount(12));
            }).join();
        });

        // All 16 colours in a row, and the dyeing recipe.
        add(5, () -> {
            var server = Minecraft.getInstance().getSingleplayerServer();
            server.submit(() -> {
                ServerLevel level = server.overworld();
                int x = -8;
                for (var color : net.minecraft.world.item.DyeColor.values()) {
                    var pos = new BlockPos(x++, -60, 0);
                    level.setBlockAndUpdate(pos, LargeToolbox.block(color).defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.SOUTH));
                    check("colour " + color.getName() + " places a box", level.getBlockEntity(pos) instanceof LargeToolboxBlockEntity be
                            && be.getBlockState().getBlock() == LargeToolbox.block(color)
                            && be.toStack().is(LargeToolbox.item(color)), String.valueOf(level.getBlockState(pos)));
                }
                dyeing(level);
            }).join();
        });
        add(30, () -> shot(Minecraft.getInstance(), "toolbox-8b-colours.png"));

        // Create's own toolbox GUI for a side-by-side comparison of the two screens.
        add(5, () -> {
            var server = Minecraft.getInstance().getSingleplayerServer();
            server.submit(() -> {
                ServerLevel level = server.overworld();
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                BlockPos pos = new BlockPos(2, -60, 3);
                var create = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse("create:brown_toolbox"));
                level.setBlockAndUpdate(pos, create.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.SOUTH));
                upgradeRecipe(level, pos);
                level.getBlockState(pos).useWithoutItem(level, player, new net.minecraft.world.phys.BlockHitResult(
                        net.minecraft.world.phys.Vec3.atCenterOf(pos), Direction.UP, pos, false));
            }).join();
        });
        add(30, () -> shot(Minecraft.getInstance(), "toolbox-9-create-original.png"));

        // The item in the hotbar and in the survival inventory screen.
        add(5, () -> {
            var server = Minecraft.getInstance().getSingleplayerServer();
            server.submit(() -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.getInventory().setItem(4, new ItemStack(LargeToolbox.ITEM.get()));
                player.getInventory().setItem(5, new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(
                        net.minecraft.resources.ResourceLocation.parse("create:brown_toolbox"))));
            }).join();
        });
        add(10, () -> {
            var mc = Minecraft.getInstance();
            mc.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
        });
        add(10, () -> {
            var mc = Minecraft.getInstance();
            shot(mc, "toolbox-10-inventory.png");
            mc.screen.onClose();
        });
        popovers();

        add(10, LargeToolboxCheck::finish);
    }

    /** The crafting recipe: a Create toolbox with items in it goes in, a Large Toolbox with the same items comes out. */
    private static double sharpness;

    /** The mean step between neighbouring pixels in the left quarter of the window, where only the world shows. */
    private static double sharpness(Minecraft mc) {
        try (var image = net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            long sum = 0;
            int w = image.getWidth() / 4, h = image.getHeight();
            for (int y = 0; y < h; y++)
                for (int x = 1; x < w; x++)
                    sum += Math.abs((image.getPixelRGBA(x, y) >> 8 & 0xFF) - (image.getPixelRGBA(x - 1, y) >> 8 & 0xFF));
            return sum / (double) (w * h);
        }
    }

    /** Popovers over a container, driven by real input: E in a text field, theme, glass, scale, and an outside click with an item on the cursor. */
    private static void popovers() {
        add(10, () -> {
            ClientConfig.LARGE_TOOLBOX_ROWS.set(true);
            var server = Minecraft.getInstance().getSingleplayerServer();
            server.submit(() -> server.getPlayerList().getPlayers().getFirst()
                    .openMenu((LargeToolboxBlockEntity) server.overworld().getBlockEntity(BOX), buf -> buf.writeBlockPos(BOX))).join();
        });
        add(15, () -> {
            var mc = Minecraft.getInstance();
            var screen = (LargeToolboxScreen) mc.screen;
            var pop = new KitPopover(FoxKit.PREFS::loadTheme, 120, 20).title(Component.literal("Typing")).attach(FoxKit.POPOVERS, screen);
            var field = pop.add(new KitEditBox(FoxKit.PREFS::loadTheme, mc.font, 0, 0, 120, 16, Component.literal("Name")), 0, 0);
            pop.open(FoxKit.POPOVERS.menu(screen).devTrigger(), KitPopover.Side.BELOW, screen.width, screen.height);
            RealInput.click(field);
            RealInput.type("eel");
            check("E typed in a popover field stays there", mc.screen == screen && "eel".equals(field.getValue()), "screen=" + mc.screen + " text=" + field.getValue());
        });
        add(3, () -> {
            var mc = Minecraft.getInstance();
            shot(mc, "toolbox-popover-typing.png");
            RealInput.key(256);
            check("Esc closes the popover, not the container", !FoxKit.POPOVERS.anyOpen() && mc.screen instanceof LargeToolboxScreen, String.valueOf(mc.screen));
            var screen = (LargeToolboxScreen) mc.screen;
            RealInput.click(rowX(screen, 5), rowY(screen, 5));
        });
        add(8, () -> {
            var mc = Minecraft.getInstance();
            check("carrying torches", mc.player.containerMenu.getCarried().is(Items.TORCH), String.valueOf(mc.player.containerMenu.getCarried()));
            var menu = FoxKit.POPOVERS.menu(mc.screen);
            RealInput.click(menu.devTrigger());
            check("cog opens over a container with an item on the cursor", menu.popover.isOpen(), "closed");
            RealInput.click(menu.devThemeButtons().get(0));
            check("Light saved from a container", ClientConfig.SPAWN_WARD_THEME.get() == ClientConfig.SpawnWardThemeMode.LIGHT, String.valueOf(ClientConfig.SPAWN_WARD_THEME.get()));
            RealInput.click(menu.devGlass());
            check("glass saved from a container", ClientConfig.GUI_GLASS.get(), "off");
            check("the cog menu has a live Blur slider", menu.devBlurSlider() != null, "none");
            FoxKit.PREFS.saveGlassBlur(0);
            menu.devSetScaleStep(KitDisplayMenu.stepOf(3));
        });
        add(5, () -> {
            var mc = Minecraft.getInstance();
            var menu = FoxKit.POPOVERS.menu(mc.screen);
            check("container at its own scale 3, popover reopened", (int) mc.getWindow().getGuiScale() == 3 && menu.popover.isOpen(),
                    "scale=" + mc.getWindow().getGuiScale() + " open=" + menu.popover.isOpen());
            check("the Blur slider is usable on glass", menu.devBlurSlider().active, "inactive");
            shot(mc, "toolbox-blur-0.png");
            sharpness = sharpness(mc);
            var blur = FoxKit.POPOVERS.menu(mc.screen).devBlurSlider();
            RealInput.click(blur.getX() + blur.getWidth() - 34, blur.getY() + blur.getHeight() / 2.0);
            check("clicking far right on the Blur slider saves a strong blur", ClientConfig.GUI_GLASS_BLUR.get() >= 90,
                    ClientConfig.GUI_GLASS_BLUR.get() + "%");
        });
        add(5, () -> {
            var mc = Minecraft.getInstance();
            double blurred = sharpness(mc);
            check("full blur softens the world behind the glass", blurred < sharpness * .7, sharpness + " -> " + blurred);
            shot(mc, "toolbox-blur-100.png");
            FoxKit.PREFS.saveGlassBlur(50);
        });
        add(5, () -> {
            var mc = Minecraft.getInstance();
            var menu = FoxKit.POPOVERS.menu(mc.screen);
            shot(mc, "toolbox-popover-light-glass-scale3.png");
            // The held stack over the popover: the blank end of the "Theme" line, above the Dark button, where no tooltip opens.
            var by = menu.devThemeButtons().get(1);
            RealInput.move(by.getX() + by.getWidth() / 2.0, by.getY() - 8);
        });
        add(5, () -> {
            var mc = Minecraft.getInstance();
            var menu = FoxKit.POPOVERS.menu(mc.screen);
            check("popover still open with the held stack over it",
                    menu.popover.isOpen() && mc.player.containerMenu.getCarried().is(Items.TORCH),
                    "open=" + menu.popover.isOpen() + " carried=" + mc.player.containerMenu.getCarried());
            shot(mc, "toolbox-popover-held-stack.png");
            RealInput.press(3, 3);
        });
        // The release comes in a later tick, as a hand does it; the popover is closed by then.
        add(2, () -> {
            check("outside press closed the popover", !FoxKit.POPOVERS.anyOpen(), "open");
            RealInput.release(3, 3);
        });
        add(8, () -> {
            var mc = Minecraft.getInstance();
            var server = mc.getSingleplayerServer();
            ItemStack onServer = server.submit(() -> server.getPlayerList().getPlayers().getFirst().containerMenu.getCarried().copy()).join();
            check("outside click kept the carried item", mc.player.containerMenu.getCarried().is(Items.TORCH) && onServer.is(Items.TORCH),
                    mc.player.containerMenu.getCarried() + " vs " + onServer);
            shot(mc, "toolbox-popover-closed-still-carrying.png");
            // Control: the same click with no popover does drop it, so the check above means something.
            RealInput.click(3, 3);
        });
        add(8, () -> {
            var mc = Minecraft.getInstance();
            check("control: without a popover that click drops it", mc.player.containerMenu.getCarried().isEmpty(), String.valueOf(mc.player.containerMenu.getCarried()));
            FoxKit.POPOVERS.menu(mc.screen).devSetScaleStep(0);
            FoxKit.PREFS.saveGlass(false);
            FoxKit.PREFS.saveThemeMode(GuiKitTheme.Mode.AUTO);
        });
        add(5, () -> {
            var mc = Minecraft.getInstance();
            check("container back at the game scale", (int) mc.getWindow().getGuiScale() == 2, "scale=" + mc.getWindow().getGuiScale());
            RealInput.key(69);
            check("E closes the container without a popover", mc.screen == null, String.valueOf(mc.screen));
        });
    }

    private static void upgradeRecipe(ServerLevel level, BlockPos pos) {
        var handler = level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK, pos, null);
        check("create toolbox exposes an item handler", handler != null, "null");
        if (handler == null)
            return;
        handler.insertItem(0, new ItemStack(Items.COBBLESTONE, 64), false);
        handler.insertItem(1, new ItemStack(Items.COBBLESTONE, 36), false);
        handler.insertItem(4, new ItemStack(Items.DIRT, 10), false);
        handler.insertItem(28, new ItemStack(Items.STICK, 3), false);

        var be = level.getBlockEntity(pos);
        ItemStack old = new ItemStack(level.getBlockState(pos).getBlock().asItem());
        old.applyComponents(be.collectComponents());

        var item = (java.util.function.Function<String, ItemStack>) id -> new ItemStack(
                net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(id)));
        ItemStack b = item.apply("create:brass_ingot"), c = item.apply("create:brass_casing");
        var input = net.minecraft.world.item.crafting.CraftingInput.of(3, 3, java.util.List.of(b, c, b, c, old, c, b, c, b));
        var found = level.getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, input, level);
        check("upgrade recipe matches brass + casing + Create toolbox", found.isPresent(), "no recipe");
        if (found.isEmpty())
            return;
        check("it is the carry-over recipe type", found.get().value().getSerializer() == LargeToolbox.UPGRADE_SERIALIZER.get(),
                String.valueOf(found.get().value().getSerializer()));
        ItemStack result = found.get().value().assemble(input, level.registryAccess());
        check("recipe result is the Large Toolbox in the old colour", result.is(LargeToolbox.item(net.minecraft.world.item.DyeColor.BROWN)), String.valueOf(result));
        var contents = result.get(LargeToolbox.CONTENTS.get());
        check("result carries the old contents", contents != null, "none");
        if (contents == null)
            return;
        var inv = new LargeToolboxInventory(null);
        contents.applyTo(inv);
        check("carry-over: cobblestone compartment", inv.totalCount(0) == 100 && inv.filter(0).is(Items.COBBLESTONE), "c0=" + inv.totalCount(0));
        check("carry-over: dirt compartment", inv.totalCount(1) == 10 && inv.filter(1).is(Items.DIRT), "c1=" + inv.totalCount(1));
        check("carry-over: last old compartment", inv.totalCount(7) == 3 && inv.filter(7).is(Items.STICK), "c7=" + inv.totalCount(7));
        check("carry-over: new compartments empty", inv.totalCount(8) == 0 && inv.filter(8).isEmpty(), "c8=" + inv.totalCount(8));
    }

    /** A box plus a dye comes back recoloured with its contents; the same colour, or a second dye, does not match. */
    private static void dyeing(ServerLevel level) {
        var box = (LargeToolboxBlockEntity) level.getBlockEntity(BOX);
        ItemStack stack = box.toStack();
        ItemStack red = new ItemStack(Items.RED_DYE);
        var input = net.minecraft.world.item.crafting.CraftingInput.of(2, 1, java.util.List.of(stack, red));
        var found = level.getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, input, level);
        check("dyeing recipe matches box + dye", found.isPresent() && found.get().value().getSerializer() == LargeToolbox.DYEING_SERIALIZER.get(), "no recipe");
        if (found.isEmpty())
            return;
        ItemStack result = found.get().value().assemble(input, level.registryAccess());
        check("dyed box is red", result.is(LargeToolbox.item(net.minecraft.world.item.DyeColor.RED)), String.valueOf(result));
        var contents = result.get(LargeToolbox.CONTENTS.get());
        check("dyed box keeps the contents", contents != null && contents.equals(stack.get(LargeToolbox.CONTENTS.get())), String.valueOf(contents));
        var same = net.minecraft.world.item.crafting.CraftingInput.of(2, 1, java.util.List.of(stack, new ItemStack(Items.BLACK_DYE)));
        check("same colour does not match", level.getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, same, level).isEmpty(), "matched");
    }

    /** Like a player dropping the stack into an empty compartment: the first insert sets the filter, the rest follows. */
    private static void fill(LargeToolboxInventory inv, ItemStack stack, int compartment) {
        for (int i = LargeToolboxInventory.STACKS - 1; i >= 0 && !stack.isEmpty(); i--)
            stack = inv.insertItem(compartment * LargeToolboxInventory.STACKS + i, stack, false);
    }

    private static LargeToolboxBlockEntity clientBox() {
        var mc = Minecraft.getInstance();
        return mc.level != null && mc.level.getBlockEntity(BOX) instanceof LargeToolboxBlockEntity b ? b : null;
    }

    private static int panelX(LargeToolboxScreen screen) {
        return screen.getGuiLeft() + 30;
    }

    /** Centre of compartment {@code c}'s square in the rows view. */
    private static int rowX(LargeToolboxScreen screen, int c) {
        return panelX(screen) + 6 + (c % 8) * 21 + 10;
    }

    private static int rowY(LargeToolboxScreen screen, int c) {
        return screen.getGuiTop() + 42 + (c / 8) * 25 + 10;
    }

    private static void click(LargeToolboxScreen screen, int x, int y) {
        screen.mouseClicked(x, y, 0);
        screen.mouseReleased(x, y, 0);
    }

    private static void shot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), m -> {
        });
    }

    private static void add(int waitTicks, Runnable run) {
        STEPS.add(new Step(waitTicks, run));
    }

    private static void check(String name, boolean ok, String detail) {
        if (ok) {
            REPORT.add("PASS  " + name);
            LOG.info("LargeToolboxCheck PASS: {}", name);
        } else {
            failures++;
            REPORT.add("FAIL  " + name + " - " + detail);
            LOG.error("LargeToolboxCheck FAIL: {} - {}", name, detail);
        }
    }

    private static void finish() {
        var mc = Minecraft.getInstance();
        REPORT.add(0, failures == 0 ? "RESULT: PASS" : "RESULT: FAIL (" + failures + " failed)");
        Path out = mc.gameDirectory.toPath().resolve("foxstweaks-largetoolbox-check.txt");
        try {
            Files.write(out, REPORT);
        } catch (IOException e) {
            LOG.error("Failed writing report", e);
        }
        mc.stop();
    }

    private static void onTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        mc.options.pauseOnLostFocus = false;
        mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);

        if (!worldRequested && mc.getOverlay() == null
                && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            worldRequested = true;
            createWorld(mc);
        }

        if (mc.player == null || mc.getSingleplayerServer() == null || index >= STEPS.size())
            return;

        tick++;
        if (nextAt == 0)
            nextAt = tick + STEPS.get(0).waitTicks;
        if (tick < nextAt)
            return;

        var step = STEPS.get(index++);
        try {
            step.run.run();
        } catch (Throwable t) {
            LOG.error("LargeToolboxCheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-largetoolboxcheck";
        Path dir = mc.gameDirectory.toPath().resolve("saves").resolve(world);
        if (Files.exists(dir)) {
            try (var walk = Files.walk(dir)) {
                walk.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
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

    private LargeToolboxCheck() {
    }
}
