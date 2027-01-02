package dev.watdafawx.foxstweaks.client.dev;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.client.FilterPanel;
import dev.watdafawx.foxstweaks.client.MagnetScreen;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.dev.MagnetWorld;
import dev.watdafawx.foxstweaks.magnet.FilterList;
import dev.watdafawx.foxstweaks.magnet.MagnetHandler;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import dev.watdafawx.foxstweaks.magnet.MagnetSettings;
import io.github.watdafawx.foxui.GuiKitTheme;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;

/**
 * Not a check: plays through what the magnet's filters do and takes the pictures {@code tools/magnet-gif.py} makes a GIF of.
 * {@code build.bat runMagnetFilterShow} on rig. Each line of {@code foxstweaks-magnet-show-report.txt} is a picture, how long it stays
 * (ms), where the mouse is in it, whether it was just pressed (1 left, 2 right, 3 held) and the words under it.
 */
final class MagnetShow {
    private static final List<String> LINES = new ArrayList<>();
    private static String words = "";
    private static double mx = 300, my = 190;
    private static int shots;
    private static BlockPos stage;

    private MagnetShow() {
    }

    private static void step(int ticks, Consumer<Minecraft> action) {
        MagnetUi.step(ticks, action);
    }

    private static void say(String next) {
        step(1, mc -> words = next);
    }

    private static void frame(Minecraft mc, int ms, int press) {
        String name = String.format("show-%03d", shots++);
        double scale = mc.getWindow().getGuiScale();
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), msg -> {
        });
        LINES.add(name + "|" + ms + "|" + (mc.screen == null ? -1 : Math.round(mx * scale)) + "|" + (mc.screen == null ? -1 : Math.round(my * scale)) + "|"
                + press + "|" + words);
    }

    private static void hold(int ms) {
        step(3, mc -> frame(mc, ms, 0));
    }

    private static FilterPanel panel(Minecraft mc) {
        return ((MagnetScreen) mc.screen).devPanel();
    }

    private static double[] at(Minecraft mc, String key, Object... args) {
        String label = I18n.get("foxstweaks." + key, args);
        var popover = FoxKit.POPOVERS.open(mc.screen);
        for (var c : popover == null ? mc.screen.children() : popover.childWidgets())
            if (c instanceof AbstractWidget w && w.getMessage().getString().equals(label))
                return new double[] {w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0};
        throw new IllegalStateException("no " + label);
    }

    private interface Place {
        double[] of(Minecraft mc);
    }

    /** The mouse goes there; it is drawn on the picture before, so nothing of the tooltips gets in the way. */
    private static void go(Place place) {
        step(2, mc -> {
            double[] to = place.of(mc);
            mx = to[0];
            my = to[1];
            frame(mc, 450, 0);
        });
    }

    private static void press(Place place, int button, int ms) {
        go(place);
        step(1, mc -> {
            frame(mc, 160, button + 1);
            if (button == 0) {
                FoxKit.POPOVERS.click(mc.screen, mx, my);
            } else {
                mc.screen.mouseClicked(mx, my, button);
                mc.screen.mouseReleased(mx, my, button);
            }
        });
        hold(ms);
    }

    private static void press(String key, int ms) {
        press(mc -> at(mc, key), 0, ms);
    }

    /** A button whose label ends with what is chosen, clicked until that is so. */
    private static void turn(String key, String choice, int times, int ms) {
        Place place = mc -> {
            String start = I18n.get("foxstweaks." + key, "");
            for (var c : mc.screen.children())
                if (c instanceof AbstractWidget w && w.getMessage().getString().startsWith(start))
                    return new double[] {w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0};
            throw new IllegalStateException("no " + start);
        };
        for (int i = 0; i < times; i++)
            press(place, 0, i == times - 1 ? ms : 700);
        step(1, mc -> at(mc, key, I18n.get("foxstweaks." + choice)));
    }

    /** With the button held from one place to another. */
    private static void drag(Place from, Place to, int ms) {
        go(from);
        step(1, mc -> {
            frame(mc, 200, 3);
            mc.screen.mouseClicked(mx, my, 0);
        });
        for (int i = 1; i <= 6; i++) {
            int part = i;
            step(1, mc -> {
                double[] a = from.of(mc), b = to.of(mc);
                mx = a[0] + (b[0] - a[0]) * part / 6;
                my = a[1] + (b[1] - a[1]) * part / 6;
                TagBusCheck.mouseTo(mc, mx, my);
            });
            step(2, mc -> frame(mc, 110, 3));
        }
        step(1, mc -> {
            mc.screen.mouseReleased(mx, my, 0);
            TagBusCheck.mouseTo(mc, 1, 1);
        });
        hold(ms);
    }

    private static void open(int filter) {
        MagnetUi.onServer(2, p -> MagnetNetwork.sendState(p, true, false));
        step(8, mc -> {
            TagBusCheck.mouseTo(mc, 1, 1);
            panel(mc).devOpen(-1);
            if (filter >= 0)
                panel(mc).devOpen(filter);
        });
    }

    private static void drop(ServerPlayer p, Item item, int count, double x, double z) {
        ItemEntity e = new ItemEntity(p.level(), stage.getX() + 0.5 + x, stage.getY() + 0.3, stage.getZ() + 0.5 + z, new ItemStack(item, count), 0, 0, 0);
        e.setPickUpDelay(24);
        p.level().addFreshEntity(e);
    }

    /** Out of the menu: the drops lie there for a second, then the magnet does what it was set to. */
    private static void watch(Consumer<ServerPlayer> drops, int frames, int last) {
        step(2, mc -> mc.player.closeContainer());
        MagnetUi.onServer(4, p -> {
            clear(p);
            // Settings are kept off for a moment so that the start can be seen.
            MagnetWorld.set(p, s -> s.withFlags(s.flags().toggled(MagnetSettings.Flags.ENABLED)));
            drops.accept(p);
        });
        step(12, mc -> frame(mc, 1500, 0));
        MagnetUi.onServer(1, p -> MagnetWorld.set(p, s -> s.withFlags(s.flags().toggled(MagnetSettings.Flags.ENABLED))));
        for (int i = 0; i < frames; i++)
            step(2, mc -> frame(mc, 100, 0));
        step(14, mc -> frame(mc, last, 0));
    }

    private static void clear(ServerPlayer p) {
        p.serverLevel().getEntitiesOfClass(ItemEntity.class, new AABB(stage).inflate(30)).forEach(ItemEntity::discard);
    }

    /** The network's contents in AE2's own terminal. */
    private static void terminal(int ms) {
        MagnetUi.onServer(2, p -> {
            var host = appeng.api.parts.PartHelper.getPartHost(p.level(), MagnetWorld.wap.offset(-2, 0, 0));
            appeng.menu.MenuOpener.open(appeng.menu.me.common.MEStorageMenu.TYPE, p,
                    appeng.menu.locator.MenuLocators.forPart((appeng.parts.AEBasePart) host.getPart(Direction.WEST)));
        });
        step(25, mc -> {
            mx = mc.screen == null ? 0 : 330;
            my = 200;
            frame(mc, ms, 0);
        });
        step(2, mc -> {
            if (mc.player.containerMenu != mc.player.inventoryMenu)
                mc.player.closeContainer();
        });
    }

    /** With Jade in the mods folder: what it says about a Magnetar with experience in it and no fluid picked. */
    private static void jade() {
        MagnetUi.onServer(5, p -> {
            BlockPos at = MagnetWorld.home.offset(6, 0, 6);
            p.level().setBlockAndUpdate(at, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState());
            p.level().setBlockAndUpdate(at.above(), dev.watdafawx.foxstweaks.magnet.MagnetBlocks.ITEM_COLLECTOR.get().defaultBlockState());
            ((dev.watdafawx.foxstweaks.magnet.ItemCollectorBlockEntity) p.level().getBlockEntity(at.above())).xp().stored(107_000);
            p.teleportTo(p.serverLevel(), at.getX() + 0.5, at.getY(), at.getZ() + 3.5, 180, 4);
        });
        step(60, mc -> MagnetUi.shot("magnetar-jade"));
    }

    static void steps() {
        if (net.neoforged.fml.ModList.get().isLoaded("jade")) {
            jade();
            return;
        }

        MagnetUi.onServer(5, p -> {
            MagnetWorld.buildNetwork(p);
            var host = appeng.api.parts.PartHelper.placePartHost(p, p.level(), MagnetWorld.wap.offset(-2, 0, 0));
            host.addPart((appeng.api.parts.IPartItem<?>) MagnetWorld.ae("fluix_glass_cable"), null, p);
            host.addPart((appeng.api.parts.IPartItem<?>) MagnetWorld.ae("terminal"), Direction.WEST, p);
            stage = MagnetWorld.home.offset(3, 0, 8);
            p.teleportTo(p.serverLevel(), stage.getX() + 0.5, stage.getY(), stage.getZ() + 0.5, 0, 22);
            p.serverLevel().setDayTime(3000);
            p.serverLevel().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, p.server);
            p.serverLevel().getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_ANNOUNCE_ADVANCEMENTS).set(false, p.server);
            var bag = p.getInventory();
            bag.clearContent();
            bag.setItem(0, new ItemStack(Items.DIAMOND_PICKAXE));
            bag.setItem(1, new ItemStack(Items.COBBLESTONE, 30));
            bag.setItem(2, new ItemStack(Items.TORCH, 40));
            bag.setItem(3, new ItemStack(Items.ROTTEN_FLESH, 3));
            bag.setItem(4, new ItemStack(Items.IRON_INGOT, 5));
            bag.setItem(5, new ItemStack(Items.BREAD, 12));
            MagnetHandler.findEquipped(p).set(FoxsTweaksComponents.MAGNET_LINK.get(), GlobalPos.of(p.level().dimension(), MagnetWorld.wap));
            MagnetWorld.set(p, s -> MagnetSettings.DEFAULT);
        });
        step(3, mc -> {
            FoxKit.PREFS.saveThemeMode(GuiKitTheme.Mode.DARK);
            mc.getWindow().setWindowed(728, 480);
            mc.options.guiScale().set(2);
            mc.options.fov().set(38);
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ToastAddEvent e) -> e.setCanceled(true));
            mc.gui.getChat().clearMessages(true);
            mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        });
        step(10, Minecraft::resizeDisplay);
        step(60, mc -> {
        });

        say("Item Magnet: how the filters work");
        watch(p -> {
            drop(p, Items.COBBLESTONE, 16, -2, 5);
            drop(p, Items.DIAMOND, 2, 0, 6);
            drop(p, Items.IRON_INGOT, 8, 2, 5);
        }, 8, 900);
        MagnetUi.onServer(1, p -> p.getInventory().setItem(1, new ItemStack(Items.COBBLESTONE, 30)));

        open(-1);
        say("Nine slots. Each slot is one filter: some items, and what happens to them.");
        hold(2800);
        say("Click a slot to open it.");
        press(mc -> panel(mc).devFilter(0), 0, 1300);
        say("Shift-click items in your inventory to put them in.");
        step(2, mc -> ((MagnetScreen) mc.screen).devShift(1));
        hold(1300);
        say("Take: it comes to you.");
        press("filter.do.take", 1300);
        say("AE2: it goes to your ME network.");
        press("filter.do.ae2", 1300);
        say("Leave: it stays on the ground.");
        press("filter.do.leave", 1300);
        say("Void: it is deleted.");
        press("filter.do.void", 1300);
        say("Every entry can have a number: with \"Keep\" you keep that many, and only the rest is deleted.");
        press(mc -> panel(mc).devEntry(0), 0, 900);
        step(2, mc -> panel(mc).devNumber("64"));
        hold(1500);
        step(2, mc -> FoxKit.POPOVERS.click(mc.screen, 2, 2));
        hold(900);
        say("You have 30 cobblestone. 96 more drop...");
        watch(p -> {
            for (int i = 0; i < 6; i++)
                drop(p, Items.COBBLESTONE, 16, -2.5 + i, 5 + i % 2);
        }, 10, 300);
        say("...64 stay with you, the rest is gone.");
        hold(2200);

        open(-1);
        say("One filter can mix items, tags and whole mods. Open the next slot...");
        press(mc -> panel(mc).devFilter(1), 0, 900);
        step(2, mc -> ((MagnetScreen) mc.screen).devShift(4));
        hold(1100);
        say("...and click an entry for more choices.");
        press(mc -> panel(mc).devEntry(0), 0, 2200);
        say("All ingots, instead of only iron.");
        press(mc -> at(mc, "filter.all_of", "#c:ingots"), 0, 1800);
        say("Or type a #tag or @mod. This one is for everything from AE2.");
        step(2, mc -> panel(mc).devTyping("@ae2"));
        hold(1300);
        press(mc -> {
            double[] at = at(mc, "filter.add_hint");
            return new double[] {at[0] + 54, at[1]};
        }, 0, 1500);
        say("A right click takes an entry out again.");
        press(mc -> panel(mc).devEntry(1), 1, 1300);
        say("Send all of them to AE2.");
        press("filter.do.ae2", 1500);
        watch(p -> {
            drop(p, Items.IRON_INGOT, 12, -2, 5);
            drop(p, Items.GOLD_INGOT, 7, 0, 6);
            drop(p, Items.COPPER_INGOT, 20, 2, 5);
        }, 10, 500);
        say("There they are, in the network.");
        terminal(2400);

        say("Drag a filter to change the order: the first one that matches decides.");
        open(-1);
        hold(700);
        drag(mc -> panel(mc).devFilter(1), mc -> panel(mc).devFilter(0), 1500);
        say("Right-click a slot to pause it. It keeps its items, but is ignored.");
        press(mc -> panel(mc).devFilter(1), 1, 2200);
        say("Now nothing deletes the cobblestone.");
        watch(p -> {
            for (int i = 0; i < 4; i++)
                drop(p, Items.COBBLESTONE, 16, -1.5 + i, 5 + i % 2);
        }, 10, 2000);

        open(-1);
        say("Others: what happens to everything that is in no filter.");
        hold(2000);
        say("Click it to Leave, and only your filters are picked up.");
        turn("filter.rest", "filter.do.leave", 2, 1600);
        watch(p -> {
            drop(p, Items.DIRT, 16, -2, 5);
            drop(p, Items.IRON_INGOT, 8, 0, 6);
            drop(p, Items.GRAVEL, 9, 2, 5);
        }, 10, 1600);
        MagnetUi.onServer(1, p -> MagnetWorld.set(p, s -> s.withFilters(s.filters().withRest(FilterList.MAGNET.rest()))));

        MagnetUi.onServer(2, p -> {
            clear(p);
            // So that what is left stays where it can be seen, not behind the player.
            MagnetWorld.set(p, s -> s.withFlags(s.flags().toggled(MagnetSettings.Flags.FOLLOW)));
            for (int i = 0; i < 36; i++)
                if (p.getInventory().getItem(i).isEmpty())
                    p.getInventory().setItem(i, new ItemStack(i % 3 == 0 ? Items.STONE_BRICKS : i % 3 == 1 ? Items.OAK_LOG : Items.GLASS, 64));
        });
        open(-1);
        say("No room: what happens when your inventory is full.");
        hold(2000);
        say("Leave it on the ground, or send it to AE2...");
        turn("filter.full", "filter.do.ae2", 1, 1500);
        watch(p -> {
            drop(p, Items.ENDER_PEARL, 5, -2, 5);
            drop(p, Items.EMERALD, 9, 2, 6);
        }, 10, 500);
        say("...so nothing is lost.");
        terminal(2400);
        open(-1);
        say("Or void it. With the sword lit, named and enchanted items are spared.");
        turn("filter.full", "filter.do.void", 1, 2600);
        watch(p -> {
            drop(p, Items.DIRT, 16, -2, 5);
            drop(p, Items.GRAVEL, 16, 0, 6);
            ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
            sword.enchant(p.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                    .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.SHARPNESS), 3);
            ItemEntity e = new ItemEntity(p.level(), stage.getX() + 2.5, stage.getY() + 0.3, stage.getZ() + 5.5, sword, 0, 0, 0);
            e.setPickUpDelay(24);
            p.level().addFreshEntity(e);
        }, 12, 2200);

        MagnetUi.onServer(2, p -> MagnetWorld.info("ends with " + MagnetHandler.findEquipped(p).get(FoxsTweaksComponents.MAGNET.get()).filters()));
        step(5, mc -> {
            try {
                Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-magnet-show-report.txt"), LINES);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
    }
}
