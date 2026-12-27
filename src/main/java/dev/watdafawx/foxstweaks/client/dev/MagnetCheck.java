package dev.watdafawx.foxstweaks.client.dev;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.FoxsTweaksItems;
import dev.watdafawx.foxstweaks.client.MagnetBlockerPicker;
import dev.watdafawx.foxstweaks.client.MagnetBlockerScreen;
import dev.watdafawx.foxstweaks.client.MagnetHud;
import dev.watdafawx.foxstweaks.client.MagnetHudScreen;
import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.client.MagnetScreen;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocker;
import dev.watdafawx.foxstweaks.magnet.MagnetBlockerBlock;
import dev.watdafawx.foxstweaks.magnet.MagnetHeadBlockEntity;
import net.minecraft.util.Mth;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocks;
import dev.watdafawx.foxstweaks.magnet.MagnetHandler;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import dev.watdafawx.foxstweaks.magnet.MagnetSettings;
import dev.watdafawx.foxstweaks.magnet.Routing;
import dev.watdafawx.foxstweaks.magnet.Rule;
import dev.watdafawx.foxstweaks.magnet.MagnetZones;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.Vec3i;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/**
 * Dev-only check of the item magnet ({@code magnet/*}). {@code build.bat runMagnetCheck} on rig, game dir
 * {@code run-magnet/} with curios, and ae2 + guideme for the ME part. Everything is proven on the server: items are
 * dropped around a survival player wearing the magnet in the charm slot. Writes {@code foxstweaks-magnet-check.txt}
 * and screenshots, then quits.
 */
public final class MagnetCheck {
    private static final Logger LOG = LogUtils.getLogger();
    private static final List<String> REPORT = new ArrayList<>();
    /** A step and how many client ticks to wait before it. */
    private static final List<Object[]> STEPS = new ArrayList<>();
    private static int failures, index, wait = 80;
    private static boolean worldRequested;
    private static BlockPos home, wap, post, bin;

    private static void step(int ticks, Consumer<Minecraft> action) {
        STEPS.add(new Object[] {ticks, action});
    }

    /** A step run on the server thread. */
    private static void onServer(int ticks, Consumer<ServerPlayer> action) {
        step(ticks, mc -> {
            var server = mc.getSingleplayerServer();
            server.submit(() -> {
                try {
                    action.accept(server.getPlayerList().getPlayer(mc.player.getUUID()));
                } catch (Throwable t) {
                    LOG.error("Magnet check step", t);
                    check("step without exception", false, t.toString());
                }
            }).join();
        });
    }

    public static void install() {
        onServer(1, p -> {
            p.setGameMode(GameType.SURVIVAL);
            home = p.blockPosition();
            var curios = top.theillusivec4.curios.api.CuriosApi.getCuriosInventory(p);
            curios.ifPresent(inv -> inv.setEquippedCurio("charm", 0, new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get())));
        });

        // runMagnetUiCheck (or MAGNET_PART=gui) looks at the screens only, MAGNET_PART=game skips them: the two can run side by side.
        if ("gui".equals(PART)) {
            guiPart();
            hudSteps();
            tooltipShots();
            step(10, MagnetCheck::finish);
            NeoForge.EVENT_BUS.addListener(MagnetCheck::onTick);
            return;
        }

        onServer(20, p -> {
            check("magnet found in the charm slot", !MagnetHandler.findEquipped(p).isEmpty(), "none");
            drop(p, Items.COBBLESTONE, 5, 6);
        });
        onServer(40, p -> {
            check("pulls a block drop from 6 blocks", count(p, Items.COBBLESTONE) == 5, "has " + count(p, Items.COBBLESTONE));
            set(p, s -> s.withFlags(s.flags().toggled(0)));
            reset(p);
            drop(p, Items.DIRT, 1, 5);
        });
        onServer(40, p -> {
            check("switched off: item stays", count(p, Items.DIRT) == 0 && onGround(p, Items.DIRT) == 1, "has " + count(p, Items.DIRT));
            set(p, s -> s.withFlags(s.flags().toggled(0)).withRange(3));
        });
        onServer(30, p -> {
            check("outside range 3: item stays", onGround(p, Items.DIRT) == 1, "ground " + onGround(p, Items.DIRT));
            set(p, s -> s.withRange(12).withFlags(s.flags().toggled(1)));
            reset(p);
            drop(p, Items.GRAVEL, 3, 10);
        });
        onServer(3, p -> {
            check("instant pickup within 3 ticks from 10 blocks", count(p, Items.GRAVEL) == 3, "has " + count(p, Items.GRAVEL));
            // Own throws are ignored by default (bit 5); with that off, instant alone still respects their delay.
            set(p, s -> s.withFlags(s.flags().toggled(5)));
            reset(p);
            thrown(p, Items.FLINT, 2, 5);
        });
        onServer(5, p -> {
            check("instant pickup leaves a throw's delay", count(p, Items.FLINT) == 0, "has " + count(p, Items.FLINT));
            set(p, s -> s.withFlags(s.flags().toggled(10)));
        });
        onServer(8, p -> {
            check("no pickup delay takes a fresh throw at once", count(p, Items.FLINT) == 2, "has " + count(p, Items.FLINT));
            set(p, s -> s.withFlags(s.flags().toggled(5).toggled(10)));
            set(p, s -> s.withFlags(s.flags().toggled(1))
                    .withPickup(new MagnetSettings.Filter(true, List.of(Rule.of("minecraft:iron_ingot")))));
            reset(p);
            drop(p, Items.IRON_INGOT, 2, 5);
            drop(p, Items.SAND, 2, 5);
        });
        onServer(50, p -> {
            check("whitelist pulls the listed item", count(p, Items.IRON_INGOT) == 2, "has " + count(p, Items.IRON_INGOT));
            check("whitelist leaves the rest", count(p, Items.SAND) == 0 && onGround(p, Items.SAND) == 2, "ground " + onGround(p, Items.SAND));
            set(p, s -> s.withPickup(new MagnetSettings.Filter(false, List.of())));
            reset(p);
            MagnetZones.get(p.server).add(MagnetZones.Zone.of(p.getUUID(), p.level().dimension(),
                    home.offset(4, -2, -2), home.offset(8, 3, 2), false));
            drop(p, Items.CLAY_BALL, 1, 6);
        });
        onServer(40, p -> {
            check("no-go zone: item stays", onGround(p, Items.CLAY_BALL) == 1, "ground " + onGround(p, Items.CLAY_BALL));
            var zones = MagnetZones.get(p.server);
            zones.visibleTo(p.getUUID()).forEach(z -> zones.remove(z, p.getUUID(), false));
        });
        onServer(40, p -> {
            check("zone removed: item comes", count(p, Items.CLAY_BALL) == 1, "has " + count(p, Items.CLAY_BALL));
            reset(p);
            set(p, s -> s.withFlags(s.flags().toggled(8))
                    .withVoids(List.of(Rule.of("minecraft:cobblestone").counted(64))));
            p.getInventory().add(new ItemStack(Items.COBBLESTONE, 60));
            drop(p, Items.COBBLESTONE, 32, 5);
        });
        onServer(40, p -> {
            check("void keeps 64", count(p, Items.COBBLESTONE) == 64, "has " + count(p, Items.COBBLESTONE));
            check("void removes the rest", onGround(p, Items.COBBLESTONE) == 0, "ground " + onGround(p, Items.COBBLESTONE));
            reset(p);
            fill(p);
            set(p, s -> s.withVoids(List.of(Rule.of("minecraft:cobblestone").counted(0))));
            drop(p, Items.COBBLESTONE, 16, 5);
            drop(p, Items.EMERALD, 1, 8);
        });
        onServer(40, p -> {
            check("full inventory: voided item still consumed", onGround(p, Items.COBBLESTONE) == 0, "ground " + onGround(p, Items.COBBLESTONE));
            var near = entities(p, Items.EMERALD);
            check("full inventory: item follows the player", near.size() == 1 && near.getFirst().distanceTo(p) < 2.5,
                    near.size() + " at " + (near.isEmpty() ? -1 : near.getFirst().distanceTo(p)));
            reset(p);
            set(p, s -> s.withFlags(s.flags().toggled(8)).withVoids(List.of()));
        });
        onServer(5, p -> {
            p.giveExperiencePoints(-p.totalExperience);
            p.level().addFreshEntity(new net.minecraft.world.entity.ExperienceOrb(p.level(), home.getX() + 6.5, home.getY() + 0.5,
                    home.getZ() + 0.5, 5));
        });
        onServer(40, p -> check("pulls XP orbs", p.totalExperience == 5, "xp " + p.totalExperience));
        instantSteps();
        onServer(5, MagnetCheck::buildNetwork);
        onServer(80, p -> {
            ItemStack magnet = MagnetHandler.findEquipped(p);
            magnet.set(FoxsTweaksComponents.MAGNET_LINK.get(), GlobalPos.of(p.level().dimension(), wap));
            set(p, s -> s.withFlags(s.flags().toggled(6))
                    .withAe(new MagnetSettings.Filter(true, List.of(Rule.of("minecraft:diamond")))));
            drop(p, Items.DIAMOND, 7, 5);
            drop(p, Items.GOLD_INGOT, 4, 5);
        });
        onServer(50, p -> {
            check("AE2: listed item goes to the network", inNetwork(p, Items.DIAMOND) == 7 && count(p, Items.DIAMOND) == 0,
                    "network " + inNetwork(p, Items.DIAMOND) + " inventory " + count(p, Items.DIAMOND));
            check("AE2: unlisted item goes to the inventory", count(p, Items.GOLD_INGOT) == 4, "has " + count(p, Items.GOLD_INGOT));
            reset(p);
            fill(p);
            // Send to AE2 off, Overflow on: overflow has to work by itself.
            set(p, s -> s.withFlags(s.flags().toggled(6).toggled(7)));
            drop(p, Items.QUARTZ, 9, 5);
        });
        onServer(50, p -> {
            check("AE2: overflow works with Send to AE2 off", inNetwork(p, Items.QUARTZ) == 9, "network " + inNetwork(p, Items.QUARTZ));
            reset(p);
            set(p, s -> s.withFlags(s.flags().toggled(6)));
            p.getInventory().add(new ItemStack(Items.COBBLESTONE, 12));
            p.getInventory().add(new ItemStack(Items.DIAMOND, 3));
        });
        onServer(5, p -> {
            reset(p);
            MagnetHandler.findEquipped(p).remove(FoxsTweaksComponents.MAGNET_LINK.get());
            ItemStack terminal = new ItemStack(ae("wireless_terminal"));
            terminal.set(appeng.api.ids.AEComponents.WIRELESS_LINK_TARGET, GlobalPos.of(p.level().dimension(), wap));
            p.getInventory().setItem(8, terminal);
        });
        // The terminal lookup is cached for two seconds.
        onServer(50, p -> drop(p, Items.DIAMOND, 2, 5));
        onServer(50, p -> {
            check("AE2: a carried linked terminal works too", inNetwork(p, Items.DIAMOND) == 9 && count(p, Items.DIAMOND) == 0,
                    "network " + inNetwork(p, Items.DIAMOND) + " inventory " + count(p, Items.DIAMOND));
            reset(p);
        });
        if (net.neoforged.fml.ModList.get().isLoaded("aeinfinitybooster"))
            boosterSteps();
        onServer(5, p -> p.getInventory().add(new ItemStack(Items.COBBLESTONE, 12)));
        step(10, mc -> PacketDistributor.sendToServer(new MagnetNetwork.Key(true)));
        step(15, mc -> {
            check("Shift + key opens the menu", mc.screen instanceof MagnetScreen, "screen " + mc.screen);
            shot("magnet-1-general");
            menu(mc).show(MagnetScreen.Tab.PICKUP);
        });
        step(5, mc -> menu(mc).devClickInventory(0));
        step(10, mc -> shot("magnet-2-pickup"));
        viewerDrag("magnet-2b-viewer", p -> MagnetHandler.findEquipped(p).get(FoxsTweaksComponents.MAGNET.get()).pickup().rules());
        onServer(2, p -> check("clicking an inventory item adds it to the filter",
                MagnetHandler.findEquipped(p).get(FoxsTweaksComponents.MAGNET.get()).pickup().rules().contains(Rule.of("minecraft:cobblestone")),
                "not in the server's list"));
        inventorySteps();
        if (PART == null)
            layoutSteps();
        step(2, mc -> menu(mc).show(MagnetScreen.Tab.AE2));
        step(10, mc -> shot("magnet-3-ae2"));
        step(2, mc -> {
            menu(mc).show(MagnetScreen.Tab.VOID);
            menu(mc).devClickInventory(0);
        });
        step(10, mc -> {
            shot("magnet-4-void");
            menu(mc).show(MagnetScreen.Tab.ZONES);
        });
        onServer(2, p -> MagnetZones.get(p.server).add(MagnetZones.Zone.of(p.getUUID(), p.level().dimension(),
                home.offset(3, 0, 3), home.offset(6, 2, 6), true)));
        step(2, mc -> PacketDistributor.sendToServer(new MagnetNetwork.EditZone(false, false,
                new MagnetZones.Zone(mc.player.getUUID(), mc.level.dimension(), mc.player.blockPosition().offset(10, 0, 0),
                        mc.player.blockPosition().offset(14, 2, 4), false, ""))));
        step(10, mc -> shot("magnet-5-zones"));
        step(5, mc -> {
            mc.setScreen(null);
            dev.watdafawx.foxstweaks.client.MagnetClient.devShowOutlines(true);
            mc.player.setYRot(-45);
            mc.player.setXRot(25);
        });
        step(20, mc -> shot("magnet-7-outlines"));
        onServer(5, p -> {
            p.getInventory().setItem(1, new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get()));
            ItemStack off = new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get());
            off.set(FoxsTweaksComponents.MAGNET.get(), MagnetSettings.DEFAULT.withFlags(MagnetSettings.DEFAULT.flags().toggled(0)));
            p.getInventory().setItem(2, off);
        });
        step(5, mc -> mc.setScreen(new InventoryScreen(mc.player)));
        step(10, mc -> shot("magnet-6-inventory"));
        step(5, mc -> {
            mc.setScreen(null);
            dev.watdafawx.foxstweaks.client.MagnetClient.devShowOutlines(false);
        });
        onServer(5, p -> {
            var zones = MagnetZones.get(p.server);
            zones.visibleTo(p.getUUID()).forEach(z -> zones.remove(z, p.getUUID(), false));
            reset(p);
            p.teleportTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5);
            p.getInventory().clearContent();
            var curios = top.theillusivec4.curios.api.CuriosApi.getCuriosInventory(p);
            curios.ifPresent(inv -> inv.setEquippedCurio("charm", 0, new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get())));
            post = home.offset(6, 0, 0);
            p.level().setBlockAndUpdate(post, MagnetBlocks.MAGNET_BLOCKER.get().defaultBlockState());
            field(p, d -> new MagnetBlocker(d.at(), p.getUUID(), "Dev", new Vec3i(7, 5, 7), Vec3i.ZERO, MagnetBlocker.Shape.BOX, true, MagnetBlocker.Redstone.LOW, false, false, true,
                    false));
        });
        onServer(5, p -> drop(p, Items.APPLE, 3, 8));
        onServer(40, p -> check("blocker: item in the field stays", onGround(p, Items.APPLE) == 3, "ground " + onGround(p, Items.APPLE)));
        onServer(2, p -> p.level().setBlockAndUpdate(post.south(), Blocks.REDSTONE_BLOCK.defaultBlockState()));
        onServer(40, p -> {
            check("blocker: redstone switches it off", count(p, Items.APPLE) == 3, "has " + count(p, Items.APPLE));
            check("blocker: block goes dark", !p.level().getBlockState(post).getValue(MagnetBlockerBlock.ACTIVE), "still lit");
            p.level().setBlockAndUpdate(post.south(), Blocks.AIR.defaultBlockState());
            reset(p);
            field(p, d -> d.switches(true, MagnetBlocker.Redstone.LOW, true));
            drop(p, Items.APPLE, 2, 8);
        });
        onServer(40, p -> {
            check("blocker: the owner's magnet may pass", count(p, Items.APPLE) == 2, "has " + count(p, Items.APPLE));
            reset(p);
            field(p, d -> d.shaped(MagnetBlocker.Shape.SPHERE).switches(true, MagnetBlocker.Redstone.LOW, false));
            drop(p, Items.APPLE, 1, 8);
            drop(p, Items.BONE, 1, 2);
        });
        onServer(30, p -> {
            check("blocker: sphere covers inside, not beyond", onGround(p, Items.APPLE) == 1 && count(p, Items.BONE) == 1,
                    "apple ground " + onGround(p, Items.APPLE) + " bones " + count(p, Items.BONE));
            reset(p);
            field(p, d -> d.shaped(MagnetBlocker.Shape.BOX).area(new Vec3i(3, 5, 7), new Vec3i(4, 0, 0)));
            drop(p, Items.APPLE, 1, 9);
            drop(p, Items.BONE, 1, 6);
        });
        step(5, mc -> {
            mc.player.setYRot(-70);
            mc.player.setXRot(25);
        });
        // The block's real right-click, then the screen's own Box/Cylinder/Sphere button.
        onServer(30, p -> {
            check("blocker: offset moves the field", onGround(p, Items.APPLE) == 1 && count(p, Items.BONE) == 1,
                    "apple ground " + onGround(p, Items.APPLE) + " bones " + count(p, Items.BONE));
            MagnetNetwork.openMagnetBlocker(p, post);
        });
        step(20, mc -> {
            check("blocker screen opens", mc.screen instanceof MagnetBlockerScreen, "screen " + mc.screen);
            shot("magnet-8-blocker");
        });
        step(5, mc -> {
            shot("magnet-8a-blocker-simple");
            press(mc, "More options...");
        });
        step(5, mc -> mc.screen.children().stream()
                .filter(c -> c instanceof Button b && b.getMessage().getString().strip().equals("Cylinder")).map(c -> (Button) c)
                .findFirst().ifPresent(Button::onPress));
        onServer(20, p -> check("blocker: screen change reaches the server",
                MagnetBlockerBlock.settings(p.serverLevel(), post).shape() == MagnetBlocker.Shape.CYLINDER,
                MagnetBlockerBlock.settings(p.serverLevel(), post).shape().name()));
        step(5, mc -> {
            var screen = (MagnetBlockerScreen) mc.screen;
            screen.devSteppers();
        });
        onServer(20, p -> {
            MagnetBlocker d = MagnetBlockerBlock.settings(p.serverLevel(), post);
            check("blocker: fine controls step, type and clamp",
                    d.size().equals(new Vec3i(4, 11, 129)) && d.offset().equals(new Vec3i(4, -2, 0)), d.size() + " " + d.offset());
        });
        step(10, mc -> shot("magnet-8b-blocker-fine"));
        // Marking two corners from the simple screen.
        step(2, mc -> ((MagnetBlockerScreen) mc.screen).devSimple());
        // The redstone button cycles low, high, ignored; high without a signal holds the field off.
        step(3, mc -> ((MagnetBlockerScreen) mc.screen).devRedstone());
        onServer(10, p -> {
            MagnetBlocker d = MagnetBlockerBlock.settings(p.serverLevel(), post);
            check("blocker: redstone high needs a signal", d.redstone() == MagnetBlocker.Redstone.HIGH && !d.active(),
                    d.redstone() + " active " + d.active());
        });
        step(5, mc -> {
            shot("magnet-8e-blocker-high");
            ((MagnetBlockerScreen) mc.screen).devRedstone();
        });
        // Past pulse to ignored.
        step(3, mc -> ((MagnetBlockerScreen) mc.screen).devRedstone());
        onServer(10, p -> {
            MagnetBlocker d = MagnetBlockerBlock.settings(p.serverLevel(), post);
            check("blocker: redstone ignored is always on", d.redstone() == MagnetBlocker.Redstone.IGNORED && d.active(),
                    d.redstone() + " active " + d.active());
        });
        // Dragged by an empty spot of its title, then put back with a right click.
        step(3, mc -> {
            var screen = (MagnetBlockerScreen) mc.screen;
            int home = screen.devLeft();
            double y = (screen.height - 202) / 2.0 + 10;
            screen.mouseClicked(home + 100, y, 1);
            screen.mouseClicked(home + 100, y, 0);
            screen.mouseDragged(home + 160, y + 6, 0, 60, 6);
            screen.mouseReleased(home + 160, y + 6, 0);
            check("blocker: the panel drags", screen.devLeft() == home + 60, "left " + screen.devLeft() + " from " + home);
            screen.mouseClicked(screen.devLeft() + 100, y + 6, 1);
            check("blocker: right click puts it back", screen.devLeft() == 8, "left " + screen.devLeft());
        });
        step(3, mc -> press(mc, "Mark it in the world"));
        step(5, mc -> {
            check("blocker: marking closes the screen", mc.screen == null, "screen " + mc.screen);
            MagnetBlockerPicker.corner(post.offset(-3, -1, -2));
            shot("magnet-8d-blocker-marking");
            MagnetBlockerPicker.corner(post.offset(5, -1, 4));
        });
        onServer(10, p -> {
            MagnetBlocker d = MagnetBlockerBlock.settings(p.serverLevel(), post);
            var box = d.bounds();
            check("blocker: two corners set the area",
                    box.minX == post.getX() - 3 && box.maxX == post.getX() + 6 && box.minZ == post.getZ() - 2
                            && box.maxZ == post.getZ() + 5 && box.minY == post.getY() - 1 && d.size().getY() == 11,
                    box + " " + d.size());
        });
        // Pictures with a field worth looking at: a box standing on the floor, then a dome.
        step(2, mc -> mc.setScreen(null));
        onServer(5, p -> {
            reset(p);
            p.getInventory().clearContent();
            field(p, d -> d.shaped(MagnetBlocker.Shape.BOX).area(new Vec3i(11, 5, 9), new Vec3i(1, 2, 0)));
            drop(p, Items.DIAMOND, 1, 8);
            drop(p, Items.APPLE, 1, 9);
            MagnetNetwork.openMagnetBlocker(p, post);
        });
        step(30, mc -> shot("magnet-8c-blocker-box"));
        step(5, mc -> {
            dev.watdafawx.foxstweaks.client.MagnetClient.devPin(((MagnetBlockerScreen) mc.screen).settings());
            mc.setScreen(null);
            mc.options.hideGui = true;
        });
        onServer(5, p -> {
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            p.teleportTo(p.serverLevel(), home.getX() - 4.0, home.getY() + 4.0, home.getZ() + 11.0, -132, 20);
        });
        step(30, mc -> shot("magnet-9-field"));
        onServer(5, p -> p.teleportTo(p.serverLevel(), home.getX() + 4.2, home.getY() + 0.6, home.getZ() + 2.4, -131, 34));
        step(30, mc -> shot("magnet-9b-block"));
        // The sign straight on (it faces north as placed here).
        onServer(5, p -> p.teleportTo(p.serverLevel(), post.getX() + 0.5, post.getY() + 0.0, post.getZ() - 1.6, 0, 26));
        step(30, mc -> shot("magnet-9d-front"));
        step(10, mc -> {
            var head = (MagnetHeadBlockEntity) mc.level.getBlockEntity(post);
            float off = head == null ? 999 : Math.abs(Mth.wrapDegrees(head.yaw - head.yawTowards(mc.player.getEyePosition())));
            check("blocker: the magnet turns to the player", off < 8, "off by " + off);
        });
        onServer(5, p -> p.teleportTo(p.serverLevel(), post.getX() + 2.4, post.getY() + 0.0, post.getZ() - 1.4, 60, 28));
        step(40, mc -> shot("magnet-9e-turned"));
        // A pulse flips it.
        onServer(2, p -> field(p, d -> d.switches(true, MagnetBlocker.Redstone.PULSE, false)));
        onServer(3, p -> p.level().setBlockAndUpdate(post.south(), Blocks.REDSTONE_BLOCK.defaultBlockState()));
        onServer(5, p -> {
            check("blocker: a pulse switches it off", !MagnetBlockerBlock.settings(p.serverLevel(), post).enabled(), "still on");
            p.level().setBlockAndUpdate(post.south(), Blocks.AIR.defaultBlockState());
        });
        onServer(3, p -> p.level().setBlockAndUpdate(post.south(), Blocks.REDSTONE_BLOCK.defaultBlockState()));
        onServer(5, p -> {
            check("blocker: the next pulse switches it on", MagnetBlockerBlock.settings(p.serverLevel(), post).enabled(), "off");
            p.level().setBlockAndUpdate(post.south(), Blocks.AIR.defaultBlockState());
        });
        onServer(5, p -> {
            field(p, d -> d.shaped(MagnetBlocker.Shape.SPHERE).area(new Vec3i(11, 11, 11), Vec3i.ZERO));
            p.teleportTo(p.serverLevel(), home.getX() - 6.0, home.getY() + 6.0, home.getZ() + 12.0, -131, 22);
        });
        step(5, mc -> dev.watdafawx.foxstweaks.client.MagnetClient.devPin(
                MagnetBlockerBlock.settings(mc.getSingleplayerServer().getLevel(mc.level.dimension()), post)));
        step(30, mc -> {
            shot("magnet-9c-sphere");
            mc.options.hideGui = false;
        });
        onServer(2, p -> {
            p.level().setBlockAndUpdate(post, Blocks.AIR.defaultBlockState());
            check("blocker: breaking it removes the field", !MagnetZones.get(p.server).blocked(p.level(),
                    post.offset(2, 0, 0).getCenter(), p.getUUID()), "still blocked");
        });
        collectorSteps();
        magnetarSteps();
        xpSteps();
        hudSteps();
        otherMagnetSteps();
        tooltipShots();
        step(10, MagnetCheck::finish);
        NeoForge.EVENT_BUS.addListener(MagnetCheck::onTick);
    }

    /**
     * Other mods' magnets against a blocker: something in its field stays, something outside is still taken. Each needs
     * its mod in run-magnet/mods. The player stands at home, the field covers 3 to 9 blocks east.
     */
    /** Server ticks timed since {@code timed} was set to 0, for the first ten of them. */
    private static int timed = 10;
    private static long tickStart, spent;
    private static final long[][] TIMES = new long[4][5];

    /** Instant: a drop is caught before it is in the world, and what may not be taken still enters it. */
    private static void instantSteps() {
        onServer(5, p -> {
            reset(p);
            p.giveExperiencePoints(-p.totalExperience);
            set(p, s -> s.withFlags(s.flags().toggled(1)));
        });
        // Broken and killed for real, so the drops come the way they do in play.
        onServer(5, p -> {
            BlockPos at = home.offset(8, 0, 0);
            var before = p.level().getBlockState(at);
            p.level().setBlockAndUpdate(at, net.minecraft.world.level.block.Blocks.DIAMOND_BLOCK.defaultBlockState());
            p.level().destroyBlock(at, true, p);
            check("instant: a block's drop never enters the world", onGround(p, Items.DIAMOND_BLOCK) == 0, "ground " + onGround(p, Items.DIAMOND_BLOCK));
            p.level().setBlockAndUpdate(at, before);
            tickOf = p.server.getTickCount();
        });
        onServer(1, p -> check("instant: and is in the inventory a tick later", count(p, Items.DIAMOND_BLOCK) == 1,
                "has " + count(p, Items.DIAMOND_BLOCK) + " after " + (p.server.getTickCount() - tickOf)));
        onServer(5, p -> {
            var orb = new net.minecraft.world.entity.ExperienceOrb(p.level(), home.getX() + 8.5, home.getY() + 0.5, home.getZ() + 0.5, 7);
            orb.count = 3;
            check("instant: an orb never enters the world", !p.level().addFreshEntity(orb), "added");
        });
        onServer(2, p -> check("instant: a stacked orb gives all it holds", p.totalExperience >= 21, "xp " + p.totalExperience));
        onServer(5, p -> {
            var golem = net.minecraft.world.entity.EntityType.IRON_GOLEM.create(p.serverLevel());
            golem.moveTo(home.getX() + 5.5, home.getY(), home.getZ() + 0.5);
            p.level().addFreshEntity(golem);
            golem.hurt(p.damageSources().playerAttack(p), 1000);
            check("instant: a mob's drops never enter the world", !golem.isAlive() && onGround(p, Items.IRON_INGOT) == 0, "ground " + onGround(p, Items.IRON_INGOT));
        });
        onServer(2, p -> check("instant: and are in the inventory", count(p, Items.IRON_INGOT) >= 3, "has " + count(p, Items.IRON_INGOT)));
        onServer(5, p -> {
            // A hand emptied by the item in use, with the drop spawned before the game writes that slot.
            reset(p);
            for (int i = 0; i < 35; i++)
                p.getInventory().items.set(i == p.getInventory().selected ? 35 : i, new ItemStack(Items.BEDROCK, 64));
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            drop(p, Items.EMERALD, 4, 5);
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.GLASS_BOTTLE));
        });
        onServer(5, p -> {
            check("instant: a drop is not lost to a hand being swapped", count(p, Items.EMERALD) + onGround(p, Items.EMERALD) == 4,
                    "has " + count(p, Items.EMERALD) + " ground " + onGround(p, Items.EMERALD));
            check("instant: with no room it lies in the world", onGround(p, Items.EMERALD) == 4, "ground " + onGround(p, Items.EMERALD));
            reset(p);
            // Room for part of a stack.
            fill(p);
            p.getInventory().items.set(20, new ItemStack(Items.EMERALD, 60));
            drop(p, Items.EMERALD, 10, 5);
        });
        onServer(5, p -> {
            check("instant: a part that fits is taken, the rest lies there", count(p, Items.EMERALD) == 64 && onGround(p, Items.EMERALD) == 6,
                    "has " + count(p, Items.EMERALD) + " ground " + onGround(p, Items.EMERALD));
            reset(p);
            set(p, s -> s.withPickup(new MagnetSettings.Filter(false, List.of(Rule.of("minecraft:sand")))));
        });
        onServer(5, p -> {
            drop(p, Items.SAND, 2, 5);
            check("instant: a filtered drop enters the world at once", onGround(p, Items.SAND) == 2, "ground " + onGround(p, Items.SAND));
            set(p, s -> s.withPickup(new MagnetSettings.Filter(false, List.of()))
                    .withFlags(s.flags().toggled(8)).withVoids(List.of(Rule.of("minecraft:cobblestone").counted(5))));
        });
        onServer(5, p -> {
            reset(p);
            drop(p, Items.COBBLESTONE, 32, 5);
            drop(p, Items.COBBLESTONE, 32, 5);
        });
        onServer(5, p -> {
            check("instant: void keeps what it should", count(p, Items.COBBLESTONE) == 5 && onGround(p, Items.COBBLESTONE) == 0,
                    "has " + count(p, Items.COBBLESTONE) + " ground " + onGround(p, Items.COBBLESTONE));
            reset(p);
            set(p, s -> s.withFlags(s.flags().toggled(8)).withVoids(List.of()));
            MagnetZones.get(p.server).add(MagnetZones.Zone.of(p.getUUID(), p.level().dimension(),
                    home.offset(4, -2, -2), home.offset(8, 3, 2), false));
            drop(p, Items.CLAY_BALL, 1, 6);
            check("instant: a drop in a no-go zone enters the world", onGround(p, Items.CLAY_BALL) == 1, "ground " + onGround(p, Items.CLAY_BALL));
            var zones = MagnetZones.get(p.server);
            zones.visibleTo(p.getUUID()).forEach(z -> zones.remove(z, p.getUUID(), false));
            reset(p);
            // What the spawner changes right after adding the drop still counts.
            ItemEntity marked = new ItemEntity(p.level(), home.getX() + 5.5, home.getY() + 0.3, home.getZ() + 0.5, new ItemStack(Items.FLINT), 0, 0, 0);
            marked.setDefaultPickUpDelay();
            p.level().addFreshEntity(marked);
            marked.getPersistentData().putBoolean("PreventRemoteMovement", true);
        });
        onServer(5, p -> {
            check("instant: another mod's mark set after the spawn is respected", count(p, Items.FLINT) == 0 && onGround(p, Items.FLINT) == 1,
                    "has " + count(p, Items.FLINT) + " ground " + onGround(p, Items.FLINT));
            reset(p);
            NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.tick.ServerTickEvent.Pre e) -> tickStart = System.nanoTime());
            NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.tick.ServerTickEvent.Post e) -> {
                if (timed++ < 10)
                    spent += System.nanoTime() - tickStart;
            });
        });

        // The two ways in turn, after a round of each that is not counted: 2000 drops with room, then with none.
        for (int round = -1; round < 5; round++)
            for (int way = 0; way < 4; way++)
                bulk(round, way);

        onServer(2, p -> {
            MagnetHandler.devCatch = true;
            double[] ms = new double[4];
            for (int way = 0; way < 4; way++) {
                java.util.Arrays.sort(TIMES[way]);
                ms[way] = TIMES[way][2] / 1e6;
                REPORT.add("INFO instant, 2000 drops, " + (way < 2 ? "room for all" : "full inventory") + ", "
                        + (way % 2 == 0 ? "from the world" : "caught at spawn") + ": "
                        + java.util.Arrays.stream(TIMES[way]).mapToObj(n -> String.format(java.util.Locale.ROOT, "%.1f", n / 1e6)).toList()
                        + " ms in ten ticks");
            }
            check("instant: catching 2000 drops costs less than fetching them", ms[1] < ms[0], ms[1] + " against " + ms[0] + " ms");
            check("instant: with no room it costs about the same", ms[3] < ms[2] * 1.25, ms[3] + " against " + ms[2] + " ms");
            reset(p);
            set(p, s -> s.withFlags(s.flags().toggled(1)));
        });
    }

    private static int tickOf;

    private static void bulk(int round, int way) {
        onServer(20, p -> {
            reset(p);
            if (way >= 2)
                fill(p);
            MagnetHandler.devCatch = way % 2 == 1;
        });
        onServer(5, p -> {
            long start = System.nanoTime();
            // Spread over a 16 x 8 field, so that lying drops do not all merge at once.
            for (int i = 0; i < 2000; i++) {
                ItemEntity e = new ItemEntity(p.level(), home.getX() - 7.5 + i % 16, home.getY() + 0.3, home.getZ() - 3.5 + i / 16 % 8,
                        new ItemStack(Items.COBBLESTONE), 0, 0, 0);
                e.setDefaultPickUpDelay();
                p.level().addFreshEntity(e);
            }
            spent = System.nanoTime() - start;
            timed = 0;
        });
        onServer(20, p -> {
            if (round >= 0)
                TIMES[way][round] = spent;
            if (round == 0 && way < 2)
                check("instant: 2000 drops, all of them arrive (" + (way == 0 ? "from the world" : "caught") + ")",
                        count(p, Items.COBBLESTONE) == 2000, "has " + count(p, Items.COBBLESTONE));
        });
    }

    private static void otherMagnetSteps() {
        onServer(5, p -> {
            reset(p);
            // Away from the collectors placed earlier, or they take the control items first.
            home = home.offset(0, 0, 80);
            p.teleportTo(p.serverLevel(), home.getX() + 0.5, home.getY(), home.getZ() + 0.5, -90, 30);
            top.theillusivec4.curios.api.CuriosApi.getCuriosInventory(p)
                    .ifPresent(inv -> inv.setEquippedCurio("charm", 0, ItemStack.EMPTY));
            post = home.offset(6, 0, 0);
            p.level().setBlockAndUpdate(post, MagnetBlocks.MAGNET_BLOCKER.get().defaultBlockState());
            field(p, d -> new MagnetBlocker(d.at(), p.getUUID(), "Dev", new Vec3i(7, 5, 7), Vec3i.ZERO,
                    MagnetBlocker.Shape.BOX, true, MagnetBlocker.Redstone.IGNORED, true, false, true, false));
        });
        other("Simple Magnets", "simplemagnets", p -> p.getInventory()
                .setItem(0, new ItemStack(item("simplemagnets:basicmagnet"))));
        other("Draconic magnet", "draconicevolution", p -> p.getInventory()
                .setItem(0, new ItemStack(item("draconicevolution:magnet"))));
        other("Artifacts magnetism", "artifacts", p -> p.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                BuiltInRegistries.MOB_EFFECT.getHolder(ResourceLocation.parse("artifacts:magnetism")).orElseThrow(), 2000, 4)));
        onServer(2, p -> {
            p.level().setBlockAndUpdate(post, Blocks.AIR.defaultBlockState());
            p.removeAllEffects();
            reset(p);
            home = home.offset(0, 0, -80);
            p.teleportTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5);
        });
    }

    /** 60 blocks from the access point, far past its own range: only a booster card in it reaches. */
    private static void boosterSteps() {
        onServer(5, p -> {
            MagnetHandler.findEquipped(p).set(FoxsTweaksComponents.MAGNET_LINK.get(), GlobalPos.of(p.level().dimension(), wap));
            home = home.offset(60, 0, 0);
            p.teleportTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5);
        });
        onServer(40, p -> drop(p, Items.IRON_INGOT, 1, 0));
        // AE2 is switched on by the earlier steps and lists only diamonds, so the card test drops diamonds too.
        onServer(5, p -> drop(p, Items.DIAMOND, 3, 3));
        onServer(50, p -> {
            check("AE2: out of range without a card", inNetwork(p, Items.DIAMOND) == 9 && count(p, Items.DIAMOND) == 3,
                    "network " + inNetwork(p, Items.DIAMOND) + " inventory " + count(p, Items.DIAMOND));
            reset(p);
        });
        for (String card : new String[] { "infinity_card", "dimension_card" }) {
            long[] before = new long[1];
            onServer(10, p -> {
                ((appeng.blockentity.networking.WirelessAccessPointBlockEntity) p.level().getBlockEntity(wap))
                        .getInternalInventory().setItemDirect(0, new ItemStack(item("aeinfinitybooster:" + card)));
                before[0] = inNetwork(p, Items.DIAMOND);
                drop(p, Items.DIAMOND, 3, 3);
            });
            onServer(50, p -> {
                check("AE2: " + card + " reaches from 60 blocks", inNetwork(p, Items.DIAMOND) == before[0] + 3
                        && count(p, Items.DIAMOND) == 0, "network " + inNetwork(p, Items.DIAMOND) + " inventory " + count(p, Items.DIAMOND));
                reset(p);
            });
        }
        // The way most players have it: no link on the magnet, a charged terminal that reaches because of the card.
        long[] had = new long[1];
        onServer(5, p -> {
            MagnetHandler.findEquipped(p).remove(FoxsTweaksComponents.MAGNET_LINK.get());
            ItemStack terminal = new ItemStack(ae("wireless_terminal"));
            terminal.set(appeng.api.ids.AEComponents.WIRELESS_LINK_TARGET, GlobalPos.of(p.level().dimension(), wap));
            ((appeng.items.tools.powered.WirelessTerminalItem) terminal.getItem())
                    .injectAEPower(terminal, 10000, appeng.api.config.Actionable.MODULATE);
            p.getInventory().setItem(8, terminal);
        });
        onServer(50, p -> {
            had[0] = inNetwork(p, Items.DIAMOND);
            drop(p, Items.DIAMOND, 3, 3);
        });
        onServer(50, p -> {
            check("AE2: a charged terminal with a booster card reaches", inNetwork(p, Items.DIAMOND) == had[0] + 3
                    && count(p, Items.DIAMOND) == 0, "network " + inNetwork(p, Items.DIAMOND) + " inventory " + count(p, Items.DIAMOND));
            reset(p);
        });
        onServer(5, p -> {
            home = home.offset(-60, 0, 0);
            p.teleportTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5);
        });
    }

    private static Item item(String id) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
    }

    private static void other(String name, String mod, Consumer<ServerPlayer> give) {
        if (!net.neoforged.fml.ModList.get().isLoaded(mod))
            return;

        onServer(5, p -> {
            p.removeAllEffects();
            reset(p);
            give.accept(p);
            drop(p, Items.APPLE, 1, 4);
            drop(p, Items.BONE, 1, -4);
        });
        // A magnet that starts switched off is switched on the way its key would.
        onServer(30, p -> {
            if (count(p, Items.BONE) == 0)
                switchOn(p, p.getInventory().getItem(0));
        });
        onServer(60, p -> {
            check(name + ": pulls outside the field", count(p, Items.BONE) == 1, "bones " + count(p, Items.BONE));
            check(name + ": leaves what the blocker covers", onGround(p, Items.APPLE) == 1 && count(p, Items.APPLE) == 0,
                    "ground " + onGround(p, Items.APPLE) + " held " + count(p, Items.APPLE));
            field(p, d -> d.switches(false, d.redstone(), true));
        });
        onServer(60, p -> {
            check(name + ": takes it once the blocker is off", count(p, Items.APPLE) == 1, "apples " + count(p, Items.APPLE));
            field(p, d -> d.switches(true, d.redstone(), true));
            // Standing just inside the field, with an item outside it and in the magnet's reach.
            p.teleportTo(home.getX() + 3.5, home.getY(), home.getZ() + 0.5);
            drop(p, Items.COAL, 1, 0);
        });
        onServer(60, p -> {
            check(name + ": pulls nothing in while its owner stands in the field", onGround(p, Items.COAL) == 1
                    && count(p, Items.COAL) == 0, "ground " + onGround(p, Items.COAL) + " held " + count(p, Items.COAL));
            p.teleportTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5);
        });
    }

    private static void switchOn(ServerPlayer p, ItemStack magnet) {
        try {
            var type = magnet.getItem().getClass();

            for (Class<?> c = type; c != null; c = c.getSuperclass())
                for (var method : c.getDeclaredMethods())
                    if (method.getName().equals("toggleMagnet"))
                        method.invoke(null, p, magnet);
                    else if (method.getName().equals("toggleEnabled"))
                        method.invoke(null, magnet, p);
        } catch (ReflectiveOperationException e) {
            check("switching " + magnet + " on", false, e.toString());
        }
    }

    /** Every button on a magnet screen explains itself. Buttons with no label (the theme menu) are left out. */
    private static void tooltips(String name) {
        var screen = Minecraft.getInstance().screen;

        if (screen == null || !(screen.getClass().getSimpleName().contains("Magnet")
                || screen.getClass().getSimpleName().contains("Collector")))
            return;

        try {
            var field = net.minecraft.client.gui.components.AbstractWidget.class.getDeclaredField("tooltip");
            field.setAccessible(true);
            var missing = new ArrayList<String>();

            for (var child : screen.children())
                if (child instanceof io.github.watdafawx.foxui.KitButton button && !button.getMessage().getString().isBlank()
                        && ((net.minecraft.client.gui.components.WidgetTooltipHolder) field.get(button)).get() == null)
                    missing.add(button.getMessage().getString().strip());

            REPORT.add("INFO " + name + " buttons without a tooltip: " + missing);
        } catch (ReflectiveOperationException e) {
            check("tooltips readable", false, e.toString());
        }
    }

    /** Screenshots of tooltips as a player sees them, with the cursor resting on the button. */
    private static void tooltipShots() {
        step(5, mc -> {
            mc.setScreen(null);
            dev.watdafawx.foxstweaks.client.kit.FoxKit.PREFS.saveThemeMode(io.github.watdafawx.foxui.GuiKitTheme.Mode.LIGHT);
        });
        onServer(5, p -> {
            reset(p);
            top.theillusivec4.curios.api.CuriosApi.getCuriosInventory(p).ifPresent(
                    inv -> inv.setEquippedCurio("charm", 0, new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get())));
            post = home.offset(3, 0, 80);
            p.teleportTo(home.getX() + 0.5, home.getY(), home.getZ() + 80.5);
            p.level().setBlockAndUpdate(post, MagnetBlocks.MAGNET_BLOCKER.get().defaultBlockState());
            field(p, d -> d.owned(p.getUUID(), "Dev"));
        });
        onServer(10, p -> MagnetNetwork.sendState(p, true, false));
        step(15, mc -> menu(mc).show(MagnetScreen.Tab.GENERAL));
        hover("tip-1-follow", "foxstweaks.magnet.follow", 0);
        step(3, mc -> clickNoDelay(mc));
        step(10, mc -> shot("tip-1b-no-delay-on"));
        onServer(2, p -> check("the clock button switches no pickup delay on",
                MagnetHandler.findEquipped(p).get(FoxsTweaksComponents.MAGNET.get()).flags().noDelay(), "still off"));
        step(3, mc -> clickNoDelay(mc));
        step(3, mc -> menu(mc).show(MagnetScreen.Tab.PICKUP));
        hover("tip-2-pickup-mode", "foxstweaks.magnet.pickup.black", 0);
        step(3, mc -> mc.screen.mouseClicked(mouse(mc)[0], mouse(mc)[1], 0));
        onServer(5, p -> check("a click on the black list makes it a white list",
                MagnetHandler.findEquipped(p).get(FoxsTweaksComponents.MAGNET.get()).pickup().whitelist(), "still black"));
        hover("tip-2b-pickup-whitelist", "foxstweaks.magnet.pickup.white", 0);
        step(3, mc -> menu(mc).show(MagnetScreen.Tab.AE2));
        hover("tip-2c-ae-switch", "foxstweaks.magnet.ae_on", 0);
        step(3, mc -> mc.setScreen(null));
        onServer(5, p -> MagnetNetwork.openMagnetBlocker(p, post));
        step(15, mc -> {
            if (mc.screen instanceof MagnetBlockerScreen screen)
                screen.devSimple();
        });
        hover("tip-3-own-magnet", null, 2);
        hover("tip-4-mark", "foxstweaks.magnet_blocker.mark", 0);
        for (int i = 1; i <= 4; i++) {
            int press = i;
            step(3, mc -> ((MagnetBlockerScreen) mc.screen).devRedstone());
            step(6, mc -> shot("blocker-redstone-" + press));
        }
    }

    /** Clicks the no-pickup-delay switch, leaving the mouse on it. */
    private static void clickNoDelay(net.minecraft.client.Minecraft mc) {
        var tip = mc.screen.children().stream()
                .filter(c -> c instanceof io.github.watdafawx.foxui.KitButton b && b.getMessage().getString()
                        .equals(net.minecraft.client.resources.language.I18n.get("foxstweaks.magnet.no_delay")) && b.getTooltip() != null)
                .map(c -> (io.github.watdafawx.foxui.KitButton) c).findFirst();
        check("clock button found", tip.isPresent(), "none");
        tip.ifPresent(b -> {
            TagBusCheck.mouseTo(mc, b.getX() + 9, b.getY() + 9);
            mc.screen.mouseClicked(b.getX() + 9, b.getY() + 9, 0);
        });
    }

    /** Rests the cursor on the button with that label, or on the n-th button that has only an icon, then takes a shot. */
    private static void hover(String shot, String labelKey, int icon) {
        step(5, mc -> {
            var buttons = mc.screen.children().stream()
                    .filter(c -> c instanceof io.github.watdafawx.foxui.KitButton)
                    .map(c -> (io.github.watdafawx.foxui.KitButton) c).toList();
            var found = labelKey == null
                    ? buttons.stream().filter(b -> b.getMessage().getString().isEmpty()).skip(icon).findFirst()
                    : buttons.stream().filter(b -> b.getMessage().getString().strip()
                            .equals(net.minecraft.client.resources.language.I18n.get(labelKey))).findFirst();
            check(shot + ": button found", found.isPresent(), "none");
            found.ifPresent(b -> TagBusCheck.mouseTo(mc, b.getX() + b.getWidth() * 0.6, b.getY() + b.getHeight() * 0.6));
        });
        step(10, mc -> shot(shot));
    }

    private static double[] mouse(Minecraft mc) {
        double scale = mc.getWindow().getGuiScale();
        return new double[] {mc.mouseHandler.xpos() / scale, mc.mouseHandler.ypos() / scale};
    }

    private static void hudSteps() {
        onServer(5, p -> {
            reset(p);
            p.teleportTo(p.serverLevel(), home.getX() + 0.5, home.getY(), home.getZ() - 19.5, -90, 10);
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            var curios = top.theillusivec4.curios.api.CuriosApi.getCuriosInventory(p);
            curios.ifPresent(inv -> inv.setEquippedCurio("charm", 0, new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get())));
        });
        hud(30, "on", MagnetNetwork.HUD_ON);
        frames("hud-idle", false);
        frames("hud-pull", true);
        hud(40, "on again", MagnetNetwork.HUD_ON);
        onServer(2, p -> set(p, s -> s.withFlags(s.flags().toggled(0))));
        hud(10, "off", MagnetNetwork.HUD_OFF);
        onServer(2, p -> set(p, s -> s.withFlags(s.flags().toggled(0).toggled(4))));
        step(2, mc -> mc.options.keyShift.setDown(true));
        hud(10, "sneak", MagnetNetwork.HUD_SNEAK);
        step(2, mc -> mc.options.keyShift.setDown(false));
        onServer(10, p -> MagnetZones.get(p.server).add(MagnetZones.Zone.of(p.getUUID(), p.level().dimension(),
                p.blockPosition().offset(-3, -3, -3), p.blockPosition().offset(3, 3, 3), false)));
        hud(10, "blocked", MagnetNetwork.HUD_BLOCKED);
        onServer(2, p -> {
            var zones = MagnetZones.get(p.server);
            zones.visibleTo(p.getUUID()).forEach(z -> zones.remove(z, p.getUUID(), false));
            var curios = top.theillusivec4.curios.api.CuriosApi.getCuriosInventory(p);
            curios.ifPresent(inv -> inv.setEquippedCurio("charm", 0, ItemStack.EMPTY));
        });
        hud(10, "hidden", MagnetNetwork.HUD_HIDDEN);
        onServer(2, p -> {
            var curios = top.theillusivec4.curios.api.CuriosApi.getCuriosInventory(p);
            curios.ifPresent(inv -> inv.setEquippedCurio("charm", 0, new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get())));
            MagnetNetwork.sendState(p, true, false);
        });
        step(15, mc -> {
            menu(mc).show(MagnetScreen.Tab.GENERAL);
            shot("hud-menu-button");
            press(mc, "HUD icon");
        });
        step(10, mc -> {
            check("hud: the editor opens", mc.screen instanceof MagnetHudScreen, "screen " + mc.screen);
            shot("hud-editor");
            if (!(mc.screen instanceof MagnetHudScreen screen))
                return;
            int size = Math.round(MagnetHud.SIZE * MagnetHud.scale());
            double x = screen.width / 2.0 - 91 - 4 - size / 2.0, y = screen.height - size / 2.0 - 1;
            screen.mouseClicked(x, y, 0);
            screen.mouseDragged(x - 40, y - 60, 0, -40, -60);
            screen.mouseReleased(x - 40, y - 60, 0);
        });
        step(10, mc -> {
            shot("hud-editor-dragged");
            if (mc.screen != null)
                mc.screen.onClose();
            check("hud: a drag is saved", ClientConfig.MAGNET_HUD_X.get() != 0 || ClientConfig.MAGNET_HUD_Y.get() != 0,
                    ClientConfig.MAGNET_HUD_SPOT.get() + " " + ClientConfig.MAGNET_HUD_X.get() + " " + ClientConfig.MAGNET_HUD_Y.get());
        });
        step(5, mc -> mc.setScreen(null));
        step(10, mc -> {
            shot("hud-moved");
            ClientConfig.MAGNET_HUD_SPOT.set(ClientConfig.MagnetHudSpot.LEFT_OF_HOTBAR);
            ClientConfig.MAGNET_HUD_X.set(0);
            ClientConfig.MAGNET_HUD_Y.set(0);
            ClientConfig.SPEC.save();
        });
    }

    private static void hud(int ticks, String name, int state) {
        step(ticks, mc -> {
            check("hud: " + name, MagnetHud.devState() == state, "state " + MagnetHud.devState());
            shot("hud-state-" + name.replace(' ', '-'));
        });
    }

    /** Forty frames two ticks apart, for a GIF of the icon; {@code pulling} keeps drops coming. */
    private static void frames(String name, boolean pulling) {
        for (int i = 0; i < 40; i++) {
            int frame = i;
            step(1, mc -> {
                if (pulling && frame % 4 == 0)
                    mc.getSingleplayerServer().execute(() -> {
                        var p = mc.getSingleplayerServer().getPlayerList().getPlayer(mc.player.getUUID());
                        ItemEntity item = new ItemEntity(p.level(), p.getX() + 7, p.getY() + 0.3, p.getZ(),
                                new ItemStack(Items.IRON_NUGGET), 0, 0, 0);
                        item.setDefaultPickUpDelay();
                        p.level().addFreshEntity(item);
                    });
                if (pulling && frame == 20)
                    check("hud: pulling", MagnetHud.devState() == MagnetNetwork.HUD_WORKING, "state " + MagnetHud.devState());
            });
            step(1, mc -> shot(name + "-" + String.format("%02d", frame)));
        }
    }

    private static void collectorSteps() {
        onServer(5, p -> {
            reset(p);
            set(p, s -> s.withFlags(s.flags().toggled(0)).withPickup(new MagnetSettings.Filter(false, List.of())));
            p.teleportTo(home.getX() + 0.5, home.getY(), home.getZ() + 20.5);
            bin = home.offset(-7, 0, 0);
            var cable = appeng.api.parts.PartHelper.placePartHost(p, p.level(), bin.above().east());
            check("Magnetar: glass cable placed", cable != null && cable.addPart(
                    (appeng.api.parts.IPartItem<?>) ae("fluix_glass_cable"), null, p) != null, "no cable");
            p.level().setBlockAndUpdate(bin, Blocks.CHEST.defaultBlockState());
            p.level().setBlockAndUpdate(bin.above(), MagnetBlocks.ITEM_COLLECTOR.get().defaultBlockState());
        });
        onServer(80, p -> {
            drop(p, Items.AMETHYST_SHARD, 7, -3);
            check("Magnetar: wired ME default", collector(p).status().equals("cable")
                    && inNetwork(p, Items.AMETHYST_SHARD) == 7 && stored(p, Items.AMETHYST_SHARD) == 0
                    && onGround(p, Items.AMETHYST_SHARD) == 0, collector(p).status());
            p.level().removeBlock(bin.above().east(), false);
            var stack = new ItemStack(MagnetBlocks.ITEM_COLLECTOR_ITEM.get());
            appeng.api.features.GridLinkables.get(stack.getItem()).link(stack, GlobalPos.of(p.level().dimension(), wap));
            collector(p).applyComponentsFromItemStack(stack);
        });
        onServer(80, p -> {
            drop(p, Items.AMETHYST_SHARD, 4, -3);
            check("Magnetar: wireless ME default", collector(p).status().equals("wireless")
                    && inNetwork(p, Items.AMETHYST_SHARD) == 11 && stored(p, Items.AMETHYST_SHARD) == 0
                    && onGround(p, Items.AMETHYST_SHARD) == 0, collector(p).status());
            var all = new MagnetSettings.Filter(false, List.of());
            collector(p).setFilters(all, List.of(), true, new Routing(List.of(Rule.of("minecraft:amethyst_shard").toMe(),
                    Rule.of("minecraft:brick").to(Optional.of(net.minecraft.core.Direction.DOWN))), Optional.empty()));
            drop(p, Items.AMETHYST_SHARD, 2, -3);
            drop(p, Items.BRICK, 6, -3);
            check("Magnetar: ME and side rules", inNetwork(p, Items.AMETHYST_SHARD) == 13
                    && stored(p, Items.AMETHYST_SHARD) == 0 && stored(p, Items.BRICK) == 6 && inNetwork(p, Items.BRICK) == 0
                    && onGround(p, Items.BRICK) + onGround(p, Items.AMETHYST_SHARD) == 0, collector(p).routing().toString());
            var drops = net.minecraft.world.level.block.Block.getDrops(collector(p).getBlockState(), p.serverLevel(),
                    bin.above(), collector(p));
            check("Magnetar: drop retains link", drops.size() == 1 && GlobalPos.of(p.level().dimension(), wap)
                    .equals(drops.getFirst().get(FoxsTweaksComponents.MAGNET_LINK.get())), drops.toString());
            var drive = p.serverLevel().getCapability(Capabilities.ItemHandler.BLOCK, wap.below(2), null);
            check("Magnetar: remove storage cell", !drive.extractItem(0, 1, false).isEmpty(), "empty drive");
        });
        onServer(20, p -> {
            var all = new MagnetSettings.Filter(false, List.of());
            collector(p).setFilters(all, List.of(), true, new Routing(List.of(), Optional.empty(), true, true, false));
            drop(p, Items.BRICK, 5, -3);
            check("Magnetar: storage refused to mount", stored(p, Items.BRICK) == 11 && onGround(p, Items.BRICK) == 0
                    && inNetwork(p, Items.BRICK) == 0, "mounted " + stored(p, Items.BRICK));
            collector(p).setFilters(all, List.of(), true, new Routing(List.of(), Optional.empty(), true, false, false));
            drop(p, Items.BRICK, 3, -3);
            check("Magnetar: storage refused to ground", stored(p, Items.BRICK) == 11 && onGround(p, Items.BRICK) == 3
                    && inNetwork(p, Items.BRICK) == 0, "ground " + onGround(p, Items.BRICK));
            reset(p);
            p.level().removeBlock(bin.above(), false);
            p.level().setBlockAndUpdate(bin.above(), MagnetBlocks.ITEM_COLLECTOR.get().defaultBlockState());
        });
        onServer(10, p -> {
            drop(p, Items.IRON_INGOT, 5, -3);
            check("collector: a block drop goes in without ever being on the ground",
                    stored(p, Items.IRON_INGOT) == 5 && entities(p, Items.IRON_INGOT).isEmpty(), "chest " + stored(p, Items.IRON_INGOT));
            throwStack(p, new ItemStack(Items.COAL, 2));
        });
        onServer(3, p -> {
            check("collector: any other new item is in the chest within 3 ticks", stored(p, Items.COAL) == 2, "chest " + stored(p, Items.COAL));
            p.teleportTo(bin.getX() + 0.5, bin.getY(), bin.getZ() + 4.5);
            p.server.getCommands().performPrefixedCommand(p.createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                    "give @s minecraft:stick");
        });
        onServer(20, p -> {
            check("collector: /give is not duplicated", stored(p, Items.STICK) == 0 && count(p, Items.STICK) == 1,
                    "chest " + stored(p, Items.STICK) + " inventory " + count(p, Items.STICK));
            p.teleportTo(home.getX() + 0.5, home.getY(), home.getZ() + 20.5);
            reset(p);
            var lucky = Rule.parse("*").named("lucky");
            var enchanted = Rule.parse("*").enchanted(Rule.Tri.YES);
            collector(p).setFilters(new MagnetSettings.Filter(true, List.of(lucky, enchanted, Rule.parse("#c:ingots/gold"),
                    Rule.of("minecraft:emerald").counted(3))), List.of(Rule.of("minecraft:cobblestone").counted(10)), true, Routing.NONE);
            ItemStack named = new ItemStack(Items.BONE);
            named.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("Lucky bone"));
            throwStack(p, named);
            ItemStack sword = new ItemStack(Items.IRON_SWORD);
            sword.enchant(p.serverLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                    .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.SHARPNESS), 1);
            throwStack(p, sword);
            throwStack(p, new ItemStack(Items.WOODEN_SWORD));
            drop(p, Items.GOLD_INGOT, 2, -3);
            drop(p, Items.SAND, 2, -3);
            drop(p, Items.EMERALD, 8, -3);
            drop(p, Items.COBBLESTONE, 25, -3);
        });
        onServer(20, p -> {
            check("collector: name rule", stored(p, Items.BONE) == 1, "chest " + stored(p, Items.BONE));
            check("collector: enchanted rule", stored(p, Items.IRON_SWORD) == 1 && stored(p, Items.WOODEN_SWORD) == 0, "swords wrong");
            check("collector: tag rule", stored(p, Items.GOLD_INGOT) == 2, "chest " + stored(p, Items.GOLD_INGOT));
            check("collector: unlisted stays", onGround(p, Items.SAND) == 2, "ground " + onGround(p, Items.SAND));
            check("collector: limit stops at 3", stored(p, Items.EMERALD) == 3 && onGround(p, Items.EMERALD) == 5,
                    "chest " + stored(p, Items.EMERALD) + " ground " + onGround(p, Items.EMERALD));
            check("collector: destroys beyond the kept 10", stored(p, Items.COBBLESTONE) == 10 && onGround(p, Items.COBBLESTONE) == 0,
                    "chest " + stored(p, Items.COBBLESTONE) + " ground " + onGround(p, Items.COBBLESTONE));
            reset(p);
            collector(p).setFilters(new MagnetSettings.Filter(false, List.of()), List.of(Rule.of("minecraft:flint")), true, Routing.NONE);
            ItemStack keepsake = new ItemStack(Items.FLINT);
            keepsake.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("Keepsake"));
            throwStack(p, keepsake);
            drop(p, Items.FLINT, 2, -3);
        });
        onServer(10, p -> {
            check("collector: never destroys a named item", stored(p, Items.FLINT) == 1 && onGround(p, Items.FLINT) == 0,
                    "chest " + stored(p, Items.FLINT) + " ground " + onGround(p, Items.FLINT));
            var chest = (net.minecraft.world.Container) p.level().getBlockEntity(bin);
            for (int i = 0; i < chest.getContainerSize(); i++)
                chest.setItem(i, new ItemStack(Items.BEDROCK, 64));
            drop(p, Items.CLAY_BALL, 4, -3);
        });
        onServer(30, p -> {
            check("collector: full chest, item stays", onGround(p, Items.CLAY_BALL) == 4, "ground " + onGround(p, Items.CLAY_BALL));
            ((net.minecraft.world.Container) p.level().getBlockEntity(bin)).clearContent();
        });
        onServer(30, p -> {
            check("collector: takes it once there is room", stored(p, Items.CLAY_BALL) == 4, "chest " + stored(p, Items.CLAY_BALL));
            var was = collector(p).area();
            collector(p).setArea(was.switches(true, MagnetBlocker.Redstone.PULSE, false));
            drop(p, Items.APPLE, 2, -3);
        });
        onServer(30, p -> {
            check("collector: pulse mode waits for a pulse", stored(p, Items.APPLE) == 0, "chest " + stored(p, Items.APPLE));
            p.level().setBlockAndUpdate(bin.above().south(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        });
        onServer(3, p -> {
            check("collector: a pulse collects once", stored(p, Items.APPLE) == 2, "chest " + stored(p, Items.APPLE));
            p.level().setBlockAndUpdate(bin.above().south(), Blocks.AIR.defaultBlockState());
            collector(p).setArea(collector(p).area().switches(true, MagnetBlocker.Redstone.IGNORED, false));
            reset(p);
            p.level().setBlockAndUpdate(bin.above().east(), Blocks.BARREL.defaultBlockState());
            collector(p).setFilters(new MagnetSettings.Filter(false, List.of()), List.of(), true, new Routing(List.of(
                    Rule.of("minecraft:stick").to(Optional.of(net.minecraft.core.Direction.EAST)),
                    Rule.of("minecraft:feather").to(Optional.of(net.minecraft.core.Direction.NORTH))), Optional.empty()));
            drop(p, Items.STICK, 3, -3);
            drop(p, Items.BONE, 2, -3);
            drop(p, Items.FEATHER, 1, -3);
        });
        onServer(10, p -> {
            var barrel = (net.minecraft.world.Container) p.level().getBlockEntity(bin.above().east());
            check("collector: a routed item goes to its side", barrel.countItem(Items.STICK) == 3 && stored(p, Items.STICK) == 0,
                    "barrel " + barrel.countItem(Items.STICK) + " chest " + stored(p, Items.STICK));
            check("collector: the rest goes to the mounted block", stored(p, Items.BONE) == 2 && barrel.countItem(Items.BONE) == 0,
                    "chest " + stored(p, Items.BONE));
            check("collector: nothing on that side, item stays", onGround(p, Items.FEATHER) == 1 && stored(p, Items.FEATHER) == 0,
                    "ground " + onGround(p, Items.FEATHER));
            reset(p);
            // Barrel first with room for one stick, the mounted chest after it.
            for (int i = 0; i < barrel.getContainerSize(); i++)
                barrel.setItem(i, new ItemStack(Items.BEDROCK, 64));
            barrel.setItem(0, new ItemStack(Items.STRING, 63));
            var any = Rule.parse("*");
            collector(p).setFilters(new MagnetSettings.Filter(false, List.of()), List.of(), true, new Routing(List.of(
                    any.to(Optional.of(net.minecraft.core.Direction.DOWN)).ranked(-1),
                    any.to(Optional.of(net.minecraft.core.Direction.EAST)).ranked(5)), Optional.empty()));
            drop(p, Items.STRING, 4, -3);
        });
        onServer(10, p -> {
            var barrel = (net.minecraft.world.Container) p.level().getBlockEntity(bin.above().east());
            check("collector: higher priority first, overflow to the next", barrel.countItem(Items.STRING) == 64
                    && stored(p, Items.STRING) == 3, "barrel " + barrel.countItem(Items.STRING) + " chest " + stored(p, Items.STRING));
            barrel.clearContent();
            reset(p);
            p.getInventory().setItem(0, new ItemStack(Items.DIAMOND_PICKAXE));
            p.teleportTo(p.serverLevel(), bin.getX() + 0.5, bin.getY() + 1, bin.getZ() + 4.5, 180, 25);
        });
        onServer(20, p -> MagnetNetwork.openMagnetBlocker(p, bin.above()));
        step(15, mc -> {
            check("collector: its screen opens", mc.screen instanceof dev.watdafawx.foxstweaks.client.MagnetarScreen, "screen " + mc.screen);
            shot("magnet-10-collector");
            dev.watdafawx.foxstweaks.client.kit.FoxKit.PREFS.saveThemeMode(io.github.watdafawx.foxui.GuiKitTheme.Mode.DARK);
            if (mc.screen instanceof dev.watdafawx.foxstweaks.client.MagnetarScreen screen)
                screen.devArea();
        });
        step(10, mc -> {
            shot("magnet-10b-collector-dark");
            dev.watdafawx.foxstweaks.client.kit.FoxKit.PREFS.saveThemeMode(io.github.watdafawx.foxui.GuiKitTheme.Mode.LIGHT);
            if (mc.screen instanceof dev.watdafawx.foxstweaks.client.MagnetarScreen screen) {
                screen.devCollect();
            }
        });
        step(5, mc -> {
            if (mc.screen instanceof dev.watdafawx.foxstweaks.client.MagnetarScreen screen)
                screen.devClickInventory(0);
        });
        viewerDrag("magnet-10b-viewer", p -> collector(p).filter().rules());
        step(10, mc -> {
            shot("magnet-11-collector-filters");
            if (mc.screen instanceof dev.watdafawx.foxstweaks.client.MagnetarScreen screen)
                screen.devDestroyTab();
        });
        step(10, mc -> {
            shot("magnet-11b-collector-destroy");
            if (mc.screen instanceof dev.watdafawx.foxstweaks.client.MagnetarScreen screen)
                screen.devOutputTab(0, net.minecraft.core.Direction.EAST);
        });
        step(10, mc -> {
            shot("magnet-11c-collector-output");
            if (mc.screen instanceof dev.watdafawx.foxstweaks.client.MagnetarScreen screen)
                screen.devAddOutput("@minecraft", net.minecraft.core.Direction.DOWN);
        });
        step(10, mc -> {
            shot("magnet-11d-output-mod-down");
            if (mc.screen instanceof dev.watdafawx.foxstweaks.client.MagnetarScreen screen)
                screen.devOutputList();
        });
        step(10, mc -> {
            shot("magnet-11e-output-list");
            if (mc.screen instanceof dev.watdafawx.foxstweaks.client.MagnetarScreen screen)
                screen.devOutputTab(-1, null);
        });
        step(10, mc -> shot("magnet-11f-output-me"));
        onServer(2, p -> check("collector: the output tab saves", collector(p).routing().rules().getFirst().side()
                .equals(Optional.of(net.minecraft.core.Direction.EAST)), collector(p).routing().toString()));
        onServer(2, p -> check("collector: the filter screen saves",
                collector(p).filter().rules().contains(Rule.of("minecraft:diamond_pickaxe")), collector(p).filter().toString()));
        if (PART == null)
            collectorLayoutSteps();
        // The conditions of one entry, in the magnet's menu.
        step(2, mc -> mc.setScreen(null));
        onServer(5, p -> {
            set(p, s -> s.withPickup(new MagnetSettings.Filter(true, List.of(Rule.of("minecraft:diamond_pickaxe")))));
            MagnetNetwork.sendState(p, true, false);
        });
        step(15, mc -> menu(mc).show(MagnetScreen.Tab.PICKUP));
        step(3, mc -> menu(mc).devEditRule(0));
        step(10, mc -> shot("magnet-12-rule"));
        step(2, mc -> mc.setScreen(null));
        onServer(2, p -> {
            BlockPos side = bin.offset(0, 0, -2);
            p.level().setBlockAndUpdate(side, Blocks.CHEST.defaultBlockState());
            p.level().setBlockAndUpdate(side.east(), MagnetBlocks.ITEM_COLLECTOR.get().defaultBlockState()
                    .setValue(dev.watdafawx.foxstweaks.magnet.ItemCollectorBlock.FACING, net.minecraft.core.Direction.WEST));
            p.getInventory().clearContent();
            p.teleportTo(p.serverLevel(), bin.getX() - 1.5, bin.getY() + 1.0, bin.getZ() + 2.0, -135, 30);
        });
        step(5, mc -> mc.options.hideGui = true);
        step(40, mc -> {
            shot("magnet-13-collector-block");
            mc.options.hideGui = false;
        });
    }

    /**
     * The Magnetar's two modes, on the chest used above: what its filter lists is collected, the rest stays on the
     * ground where no magnet can take it, as for a recipe that is made by dropping things.
     */
    private static boolean dragged;
    private static String favorite;
    private static final java.util.Set<String> listed = new java.util.HashSet<>();
    private static net.minecraft.client.gui.screens.Screen typingOn;

    /** With JEI or EMI in run-magnet/mods: a real drag from its list onto the open screen's filter adds an entry. */
    private static void viewerDrag(String name, java.util.function.Function<ServerPlayer, List<Rule>> rules) {
        if (RecipeDrag.viewer() == null)
            return;

        step(20, mc -> {
            RecipeDrag.reset();
            dragged = false;
        });

        for (int i = 0; i < 40; i++)
            step(2, mc -> {
                if (!dragged && mc.screen instanceof dev.watdafawx.foxstweaks.client.GhostFilters screen) {
                    int[] a = screen.ghostPanel().dropArea();
                    dragged = RecipeDrag.tick(mc, a[0] + a[2] / 2.0, a[1] + a[3] / 2.0);
                }
            });

        step(10, mc -> shot(name));
        onServer(5, p -> check(name + ": a drag from " + RecipeDrag.viewer() + "'s list adds a filter entry",
                RecipeDrag.item != null && rules.apply(p).contains(Rule.of(RecipeDrag.item)),
                "dragged " + RecipeDrag.item + " (released " + dragged + "), list " + rules.apply(p)));

        step(5, mc -> {
            boolean emi = RecipeDrag.viewer().equals("emi");
            var s = mc.screen;
            typingOn = s;

            if (emi) {
                var box = dev.emi.emi.screen.EmiScreenManager.search;
                TagBusCheck.click(mc, box.getX() + 10, box.getY() + box.getHeight() / 2.0);
            } else {
                // JEI's search field sits at the bottom of its right-hand list.
                TagBusCheck.click(mc, s.width * 0.875, s.height * 0.955);
            }
        });
        step(5, mc -> {
            TagBusCheck.key(mc, org.lwjgl.glfw.GLFW.GLFW_KEY_E, 0);
            TagBusCheck.type(mc, "e");
        });
        step(5, mc -> {
            boolean emi = RecipeDrag.viewer().equals("emi");
            var jei = emi ? null : dev.watdafawx.foxstweaks.client.compat.TagBusJeiPlugin.runtime().getIngredientFilter();
            String typed = emi ? dev.emi.emi.screen.EmiScreenManager.search.getValue() : jei.getFilterText();
            check(name + ": E typed into " + RecipeDrag.viewer() + "'s search stays there",
                    mc.screen == typingOn && typed.equals("e"), "typed '" + typed + "', screen " + mc.screen);

            if (emi) {
                dev.emi.emi.screen.EmiScreenManager.search.setValue("");
                dev.emi.emi.screen.EmiScreenManager.search.setFocused(false);
            } else {
                jei.setFilterText("");
                // A click elsewhere takes the focus off JEI's field.
                TagBusCheck.click(mc, 4, 4);
            }
        });

        // The same from the favourites: favourite an item the filter does not hold yet, then drag it from the left.
        onServer(5, p -> {
            rules.apply(p).forEach(r -> listed.add(r.item()));
        });
        step(10, mc -> {
            favorite = RecipeDrag.favorite(mc, listed);
            // Pressing the key on a favourite again would remove it.
            listed.add(favorite);
        });
        step(5, mc -> TagBusCheck.key(mc, org.lwjgl.glfw.GLFW.GLFW_KEY_A, 0));
        step(20, mc -> {
            RecipeDrag.reset();
            RecipeDrag.favorites = true;
            RecipeDrag.wanted = favorite;
            dragged = false;
        });

        for (int i = 0; i < 40; i++)
            step(2, mc -> {
                if (!dragged && mc.screen instanceof dev.watdafawx.foxstweaks.client.GhostFilters screen) {
                    int[] a = screen.ghostPanel().dropArea();
                    dragged = RecipeDrag.tick(mc, a[0] + a[2] / 2.0, a[1] + a[3] / 2.0);
                }
            });

        step(10, mc -> shot(name + "-favorite"));
        onServer(5, p -> check(name + ": a drag from " + RecipeDrag.viewer() + "'s favourites adds a filter entry",
                favorite != null && favorite.equals(RecipeDrag.item) && rules.apply(p).contains(Rule.of(favorite)),
                "favourited " + favorite + ", dragged " + RecipeDrag.item + ", list " + rules.apply(p)));
    }

    private static final java.util.function.Function<ServerPlayer, dev.watdafawx.foxstweaks.magnet.CollectorXp> XP = p -> collector(p).xp();

    private static void orb(ServerPlayer p, int value) {
        var at = bin.above().getCenter();
        p.level().addFreshEntity(new net.minecraft.world.entity.ExperienceOrb(p.level(), at.x + 2, at.y, at.z, value));
    }

    private static List<net.minecraft.world.entity.ExperienceOrb> orbs(ServerPlayer p) {
        return p.level().getEntitiesOfClass(net.minecraft.world.entity.ExperienceOrb.class,
                new net.minecraft.world.phys.AABB(bin).inflate(16));
    }

    private static int tank(ServerPlayer p, net.minecraft.core.Direction side) {
        var tank = p.serverLevel().getCapability(Capabilities.FluidHandler.BLOCK, bin.above().relative(side), side.getOpposite());
        return tank == null ? -1 : tank.getFluidInTank(0).getAmount();
    }

    /** Collecting XP, the buffer, its overflow, and leaving as a fluid. With sophisticatedcore's fluid and pneumaticcraft's tank. */
    private static void xpSteps() {
        var liquid = Optional.of(ResourceLocation.parse("sophisticatedcore:xp_still"));
        var east = net.minecraft.core.Direction.EAST;
        onServer(5, p -> {
            p.teleportTo(home.getX() + 0.5, home.getY(), home.getZ() + 25.5);
            orbs(p).forEach(net.minecraft.world.entity.Entity::discard);
            p.level().setBlockAndUpdate(bin.above(), Blocks.AIR.defaultBlockState());
            p.level().setBlockAndUpdate(bin.above(), MagnetBlocks.ITEM_COLLECTOR.get().defaultBlockState());
            REPORT.add("INFO clumps: " + net.neoforged.fml.ModList.get().isLoaded("clumps"));
            check("xp: overflow is destroyed by default", XP.apply(p).settings().voids(), "off");
            orb(p, 7);
        });
        onServer(30, p -> {
            check("xp: off until switched on", orbs(p).size() == 1 && XP.apply(p).points() == 0, "points " + XP.apply(p).points());
            // Three equal orbs stacked in one, as vanilla merges them; with Clumps all of them merge by themselves.
            boolean clumps = net.neoforged.fml.ModList.get().isLoaded("clumps");
            if (!clumps)
                orbs(p).getFirst().count = 3;
            for (int value : clumps ? new int[] {7, 7, 11} : new int[] {11})
                orb(p, value);
        });
        onServer(60, p -> {
            REPORT.add("INFO xp: 4 orbs lie as " + orbs(p).size() + " entities");
            collector(p).setXp(XP.apply(p).settings().collecting(true));
        });
        onServer(30, p -> {
            check("xp: takes what lies there, merged orbs in full", XP.apply(p).points() == 32 && orbs(p).isEmpty(),
                    "points " + XP.apply(p).points() + ", orbs " + orbs(p).size());
            orb(p, 100);
            check("xp: a new orb never enters the world", XP.apply(p).points() == 132 && orbs(p).isEmpty(), "points " + XP.apply(p).points());
            check("xp: no fluid picked, nothing to pull", XP.apply(p).available().isEmpty(), XP.apply(p).available().toString());

            // 20 mB a point; a part of a point stays owed.
            collector(p).setXp(XP.apply(p).settings().as(liquid));
            var pipe = p.serverLevel().getCapability(Capabilities.FluidHandler.BLOCK, bin.above(), east);
            check("xp: pipes see the picked fluid", pipe != null && pipe.getFluidInTank(0).getAmount() == 2640, String.valueOf(pipe));
            pipe.drain(30, net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.SIMULATE);
            check("xp: a simulated pull takes nothing", XP.apply(p).points() == 132, "points " + XP.apply(p).points());
            int got = 0;
            for (int i = 0; i < 8; i++)
                got += pipe.drain(5, net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE).getAmount();
            check("xp: 8 pulls of 5 mB cost 2 points", got == 40 && XP.apply(p).points() == 130
                    && pipe.getFluidInTank(0).getAmount() == 2600, got + " mB, points " + XP.apply(p).points());
            check("xp: nothing can be put in", pipe.fill(new net.neoforged.neoforge.fluids.FluidStack(
                    BuiltInRegistries.FLUID.get(liquid.get()), 1000), net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE) == 0, "filled");

            // Changing fluid with a part of a point given out must not hand that part out twice.
            pipe.drain(5, net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE);
            collector(p).setXp(XP.apply(p).settings().as(Optional.empty()));
            check("xp: a started point is gone when the fluid changes", XP.apply(p).points() == 129, "points " + XP.apply(p).points());
            collector(p).setXp(XP.apply(p).settings().as(Optional.of(ResourceLocation.withDefaultNamespace("water"))));
            check("xp: a fluid outside the tag is refused", XP.apply(p).settings().fluid().isEmpty(), XP.apply(p).settings().toString());

            collector(p).setXp(XP.apply(p).settings().as(liquid));
            var saved = collector(p).saveCustomOnly(p.registryAccess());
            collector(p).loadCustomOnly(saved, p.registryAccess());
            check("xp: survives a reload", XP.apply(p).points() == 129 && XP.apply(p).settings().fluid().equals(liquid)
                    && XP.apply(p).settings().collects(), saved.toString());

            p.level().setBlockAndUpdate(bin.above().east(),
                    BuiltInRegistries.BLOCK.get(ResourceLocation.parse("pneumaticcraft:small_tank")).defaultBlockState());
            collector(p).setXp(XP.apply(p).settings().to(Optional.of(east), false));
        });
        onServer(30, p -> {
            check("xp: pushed into the chosen side", tank(p, east) == 2580 && XP.apply(p).points() == 0,
                    tank(p, east) + " mB, points " + XP.apply(p).points());

            check("xp: a tank is not called missing", !XP.apply(p).stuck(), "stuck");
            // ME: a fluid cell in the drive of the test network.
            var drive = p.serverLevel().getCapability(Capabilities.ItemHandler.BLOCK, wap.below(2), null);
            var left = drive.insertItem(1, new ItemStack(ae("fluid_storage_cell_1k")), false);
            var stack = new ItemStack(MagnetBlocks.ITEM_COLLECTOR_ITEM.get());
            appeng.api.features.GridLinkables.get(stack.getItem()).link(stack, GlobalPos.of(p.level().dimension(), wap));
            collector(p).applyComponentsFromItemStack(stack);
            check("xp: fluid cell in the drive", left.isEmpty(), left.toString());
            collector(p).setXp(XP.apply(p).settings().to(Optional.empty(), true));
            orb(p, 50);
        });
        onServer(40, p -> {
            var point = (appeng.api.implementations.blockentities.IWirelessAccessPoint) p.level().getBlockEntity(wap);
            long held = point.getGrid().getStorageService().getInventory().getAvailableStacks()
                    .get(appeng.api.stacks.AEFluidKey.of(BuiltInRegistries.FLUID.get(liquid.get())));
            check("xp: sent to the ME network", held == 1000 && XP.apply(p).points() == 0, held + " mB, points " + XP.apply(p).points());

            // Almost full, as a broken one that is placed again.
            var kept = new ItemStack(MagnetBlocks.ITEM_COLLECTOR_ITEM.get());
            kept.set(FoxsTweaksComponents.STORED_XP.get(), Integer.MAX_VALUE - 10);
            collector(p).applyComponentsFromItemStack(kept);
            collector(p).setXp(XP.apply(p).settings().as(liquid).to(Optional.of(net.minecraft.core.Direction.UP), false).voiding(false));
            check("xp: the item's points come back, and the fluid amount does not overflow", XP.apply(p).points() == Integer.MAX_VALUE - 10
                    && XP.apply(p).available().getAmount() == Integer.MAX_VALUE, "points " + XP.apply(p).points());
            orb(p, 25);
        });
        onServer(30, p -> {
            long lies = orbs(p).stream().mapToLong(o -> dev.watdafawx.foxstweaks.magnet.CollectorXp.devWorth(o)).sum();
            check("xp: says that nothing takes the fluid", XP.apply(p).stuck(), "not stuck");
            check("xp: what does not fit stays, none lost", XP.apply(p).full() && lies > 0
                    && XP.apply(p).points() + lies == Integer.MAX_VALUE + 15L, "points " + XP.apply(p).points() + " + " + lies);
            collector(p).setXp(XP.apply(p).settings().voiding(true));
        });
        onServer(30, p -> {
            check("xp: overflow is destroyed when asked", orbs(p).isEmpty() && XP.apply(p).points() == Integer.MAX_VALUE,
                    "points " + XP.apply(p).points());
            // Three points and a bit left out: whole points only go into the item.
            var pipe = p.serverLevel().getCapability(Capabilities.FluidHandler.BLOCK, bin.above(), east);
            pipe.drain(65, net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE);
            var drops = net.minecraft.world.level.block.Block.getDrops(collector(p).getBlockState(), p.serverLevel(), bin.above(), collector(p));
            check("xp: the broken block keeps it", drops.size() == 1 && Integer.valueOf(Integer.MAX_VALUE - 4)
                    .equals(drops.getFirst().get(FoxsTweaksComponents.STORED_XP.get())), drops.toString());
            collector(p).applyComponentsFromItemStack(new ItemStack(MagnetBlocks.ITEM_COLLECTOR_ITEM.get()));
            check("xp: an empty one carries nothing", net.minecraft.world.level.block.Block.getDrops(collector(p).getBlockState(), p.serverLevel(),
                    bin.above(), collector(p)).getFirst().get(FoxsTweaksComponents.STORED_XP.get()) == null, "component present");
            p.level().setBlockAndUpdate(bin.above(), Blocks.AIR.defaultBlockState());
            check("xp: no orbs from the broken block", orbs(p).isEmpty(), "orbs " + orbs(p).size());
            p.level().setBlockAndUpdate(bin.above().east(), Blocks.AIR.defaultBlockState());
            p.teleportTo(p.serverLevel(), bin.getX() + 0.5, bin.getY() + 1, bin.getZ() + 4.5, 180, 25);
        });
    }

    private static void magnetarSteps() {
        onServer(5, p -> {
            reset(p);
            // The one the last screenshot placed: its area would take these drops.
            p.level().setBlockAndUpdate(bin.offset(1, 0, -2), Blocks.AIR.defaultBlockState());
            p.level().setBlockAndUpdate(bin.above(), Blocks.AIR.defaultBlockState());
            p.level().setBlockAndUpdate(bin, Blocks.AIR.defaultBlockState());
            p.level().setBlockAndUpdate(bin, Blocks.CHEST.defaultBlockState());
            p.level().setBlockAndUpdate(bin.above(), MagnetBlocks.ITEM_COLLECTOR.get().defaultBlockState());
            p.teleportTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5);
        });
        onServer(5, p -> {
            var zones = MagnetZones.get(p.server);
            check("magnetar: a new one blocks and collects", collector(p).area().magnets() && collector(p).area().collects()
                    && zones.blocked(p.level(), bin.above().getCenter(), p.getUUID()), collector(p).area().toString());
            collector(p).setFilters(new MagnetSettings.Filter(true, List.of(Rule.of("minecraft:gold_ingot"))), List.of(), true,
                    Routing.NONE);
            drop(p, Items.GOLD_INGOT, 3, -5);
            drop(p, Items.REDSTONE, 4, -5);
        });
        onServer(30, p -> {
            check("magnetar: collects what is listed", stored(p, Items.GOLD_INGOT) == 3, "chest " + stored(p, Items.GOLD_INGOT));
            var held = entities(p, Items.REDSTONE);
            check("magnetar: the rest stays, held against magnets", onGround(p, Items.REDSTONE) == 4
                    && !held.isEmpty() && dev.watdafawx.foxstweaks.magnet.MagnetHold.held(held.getFirst()),
                    "ground " + onGround(p, Items.REDSTONE));
            collector(p).setArea(collector(p).area().modes(false, true));
        });
        onServer(10, p -> {
            check("magnetar: without blocking there is no field",
                    !MagnetZones.get(p.server).blocked(p.level(), bin.above().getCenter(), p.getUUID()), "still blocked");
            collector(p).setArea(collector(p).area().modes(true, false));
            drop(p, Items.GOLD_INGOT, 2, -5);
        });
        onServer(30, p -> {
            check("magnetar: without collecting the chest gets nothing", stored(p, Items.GOLD_INGOT) == 3
                    && onGround(p, Items.GOLD_INGOT) == 2, "chest " + stored(p, Items.GOLD_INGOT));

            // What an Item Collector saved before there was a mode: no "magnets" in its area.
            var saved = collector(p).saveCustomOnly(p.registryAccess());
            saved.getCompound("area").remove("magnets");
            saved.getCompound("area").remove("collects");
            collector(p).loadCustomOnly(saved, p.registryAccess());
            check("magnetar: an old collector only collects", !collector(p).area().magnets() && collector(p).area().collects(),
                    collector(p).area().toString());
            collector(p).setArea(collector(p).area().modes(true, true));
            var tip = new ItemStack(MagnetBlocks.ITEM_COLLECTOR_ITEM.get())
                    .getTooltipLines(net.minecraft.world.item.Item.TooltipContext.of(p.level()), p,
                            net.minecraft.world.item.TooltipFlag.NORMAL)
                    .stream().map(c -> c.getString()).toList().toString();
            check("magnetar: the tooltip names both old blocks", tip.contains("Item Collector") && tip.contains("Magnet Blocker")
                    && tip.contains("demagnetizer"), tip);
            p.teleportTo(p.serverLevel(), bin.getX() + 0.5, bin.getY() + 1, bin.getZ() + 4.5, 180, 25);
        });
        onServer(10, p -> MagnetNetwork.openMagnetBlocker(p, bin.above()));
        step(15, mc -> {
            if (mc.screen instanceof dev.watdafawx.foxstweaks.client.MagnetarScreen screen)
                screen.devArea();
        });
        step(10, mc -> {
            shot("magnet-14-magnetar");
            if (mc.screen instanceof dev.watdafawx.foxstweaks.client.MagnetarScreen screen)
                screen.devModes(true, false);
        });
        step(10, mc -> {
            shot("magnet-14b-magnetar-blocking");
            if (mc.screen instanceof dev.watdafawx.foxstweaks.client.MagnetarScreen screen) {
                screen.devModes(true, true);
            }
        });
        step(10, mc -> {
            shot("magnet-14c-magnetar-more");
            if (mc.screen instanceof dev.watdafawx.foxstweaks.client.MagnetarScreen screen)
                screen.devArea();
            mc.setScreen(null);
        });
        onServer(5, p -> {
            p.level().setBlockAndUpdate(bin.above(), Blocks.AIR.defaultBlockState());
            check("magnetar: breaking it removes the field",
                    !MagnetZones.get(p.server).blocked(p.level(), bin.above().getCenter(), p.getUUID()), "still blocked");
        });
    }

    private static dev.watdafawx.foxstweaks.magnet.ItemCollectorBlockEntity collector(ServerPlayer p) {
        return (dev.watdafawx.foxstweaks.magnet.ItemCollectorBlockEntity) p.level().getBlockEntity(bin.above());
    }

    private static int stored(ServerPlayer p, Item item) {
        var inventory = p.serverLevel().getCapability(Capabilities.ItemHandler.BLOCK, bin, null);
        int count = 0;
        for (int i = 0; i < inventory.getSlots(); i++)
            if (inventory.getStackInSlot(i).is(item))
                count += inventory.getStackInSlot(i).getCount();
        return count;
    }

    private static void throwStack(ServerPlayer p, ItemStack stack) {
        ItemEntity entity = new ItemEntity(p.level(), home.getX() - 2.5, home.getY() + 0.3, home.getZ() + 0.5, stack, 0, 0, 0);
        p.level().addFreshEntity(entity);
    }

    // ---- helpers ----

    private static void press(Minecraft mc, String label) {
        mc.screen.children().stream().filter(c -> c instanceof Button b && b.getMessage().getString().strip().equals(label))
                .map(c -> (Button) c).findFirst().ifPresent(Button::onPress);
    }

    private static void field(ServerPlayer p, Function<MagnetBlocker, MagnetBlocker> change) {
        MagnetBlockerBlock.apply(p.serverLevel(), change.apply(MagnetBlockerBlock.settings(p.serverLevel(), post)));
    }

    /** The filter screen's inventory, driven by the mouse as a player would. */
    private static void inventorySteps() {
        onServer(2, p -> p.getInventory().setItem(1, new ItemStack(Items.BONE, 5)));
        step(10, mc -> drag(mc, 1, -1));
        onServer(10, p -> check("inventory: dragging onto the filter adds it and keeps the item",
                MagnetHandler.findEquipped(p).get(FoxsTweaksComponents.MAGNET.get()).pickup().rules().contains(Rule.of("minecraft:bone"))
                        && p.getInventory().getItem(1).getCount() == 5 && p.inventoryMenu.getCarried().isEmpty(),
                "slot " + p.getInventory().getItem(1) + " carried " + p.inventoryMenu.getCarried()));
        step(2, mc -> drag(mc, 1, 2));
        onServer(10, p -> check("inventory: dragging to another slot moves it",
                p.getInventory().getItem(1).isEmpty() && p.getInventory().getItem(2).getCount() == 5,
                p.getInventory().getItem(1) + " / " + p.getInventory().getItem(2)));
        step(2, mc -> {
            double[] at = menu(mc).devPanel().devSlot(2);
            menu(mc).mouseClicked(at[0], at[1], 0);
            menu(mc).show(MagnetScreen.Tab.GENERAL);
            menu(mc).show(MagnetScreen.Tab.PICKUP);
        });
        onServer(10, p -> check("inventory: leaving the tab puts the held item back",
                p.getInventory().getItem(2).getCount() == 5 && p.inventoryMenu.getCarried().isEmpty(),
                p.getInventory().getItem(2) + " carried " + p.inventoryMenu.getCarried()));
        step(2, mc -> {
            double[] at = menu(mc).devPanel().devSlot(2);
            menu(mc).mouseClicked(at[0], at[1], 0);
            menu(mc).mouseReleased(2, 2, 0);
        });
        onServer(10, p -> check("inventory: dragging outside the window throws it", count(p, Items.BONE) == 0, "has " + count(p, Items.BONE)));
    }

    /** Press on an inventory slot and let go on another, or on the filter's entries for -1. */
    private static void drag(Minecraft mc, int from, int to) {
        double[] start = menu(mc).devPanel().devSlot(from);
        double[] end = to < 0 ? menu(mc).devPanel().devEntries() : menu(mc).devPanel().devSlot(to);
        menu(mc).mouseClicked(start[0], start[1], 0);
        menu(mc).mouseReleased(end[0], end[1], 0);
    }

    private static final String PART = System.getProperty("foxstweaks.magnetPart", System.getenv("MAGNET_PART"));

    private static void guiPart() {
        onServer(20, p -> {
            var bag = p.getInventory();
            var items = List.of(Items.DIAMOND_PICKAXE, Items.COBBLESTONE, Items.TORCH, Items.CHEST, Items.IRON_INGOT, Items.BREAD);
            for (int i = 0; i < 24; i++)
                bag.setItem(i * 3 % 36, new ItemStack(items.get(i % items.size()), i % 6 == 0 ? 1 : 5 + i));
            bin = home.offset(-7, 0, 0);
            p.level().setBlockAndUpdate(bin, Blocks.CHEST.defaultBlockState());
            p.level().setBlockAndUpdate(bin.above().east(), Blocks.BARREL.defaultBlockState());
            p.level().setBlockAndUpdate(bin.above(), MagnetBlocks.ITEM_COLLECTOR.get().defaultBlockState());
            for (int i = 0; i < 7; i++)
                MagnetZones.get(p.server).add(MagnetZones.Zone.of(p.getUUID(), p.level().dimension(),
                        home.offset(30 + i * 1000, 0, -30000), home.offset(36 + i * 1000, 2, -29990), i % 2 == 0));
        });
        layoutSteps();
        step(2, mc -> mc.setScreen(null));
        onServer(5, p -> p.teleportTo(p.serverLevel(), bin.getX() + 0.5, bin.getY() + 1, bin.getZ() + 4.5, 180, 25));
        onServer(20, p -> {
            var held = new ItemStack(MagnetBlocks.ITEM_COLLECTOR_ITEM.get());
            held.set(FoxsTweaksComponents.STORED_XP.get(), 1_234_567);
            collector(p).applyComponentsFromItemStack(held);
            collector(p).setXp(collector(p).xp().settings().collecting(true)
                    .as(Optional.of(ResourceLocation.parse("sophisticatedcore:xp_still"))));
        });
        onServer(20, p -> MagnetNetwork.openMagnetBlocker(p, bin.above()));
        collectorLayoutSteps();
    }

    /** How the filter screens are looked at: a name for the shots, the window, the GUI scale and AE2's dark pack or not. */
    private record Look(String name, int w, int h, int scale, boolean dark) {
    }

    private static final String DARK_PACK = "file/AE2-darkmode-1.4.zip";
    private static final List<Look> LOOKS = List.of(new Look("light", 1920, 1080, 3, false), new Look("dark", 1920, 1080, 3, true),
            // 1080p at scale 4, and the smallest screen the game lays itself out for (320 x 240).
            new Look("scale4", 1920, 1080, 4, true), new Look("small", 1280, 960, 4, false));
    private static MagnetSettings before;

    private static void look(Look look) {
        step(3, mc -> {
            dev.watdafawx.foxstweaks.client.kit.FoxKit.PREFS.saveThemeMode(io.github.watdafawx.foxui.GuiKitTheme.Mode.AUTO);
            mc.getWindow().setWindowed(look.w(), look.h());
            mc.options.guiScale().set(look.scale());
            var packs = mc.getResourcePackRepository();
            packs.reload();
            var ids = new java.util.LinkedHashSet<>(packs.getSelectedIds());
            if (look.dark() ? packs.getAvailableIds().contains(DARK_PACK) && ids.add(DARK_PACK) : ids.remove(DARK_PACK)) {
                packs.setSelected(ids);
                mc.reloadResourcePacks();
            }
        });
        step(10, mc -> {
            mc.resizeDisplay();
            TagBusCheck.mouseTo(mc, 1, 1);
            REPORT.add("INFO look " + look.name() + ": " + mc.screen.width + "x" + mc.screen.height);
        });
    }

    private static List<Rule> full() {
        return BuiltInRegistries.ITEM.stream().filter(i -> i != Items.AIR).limit(MagnetSettings.MAX_ENTRIES)
                .map(i -> Rule.of(BuiltInRegistries.ITEM.getKey(i).toString())).toList();
    }

    /** Every tab of the magnet's menu, folded, unfolded and with an entry open, in every look. */
    private static void layoutSteps() {
        onServer(2, p -> {
            before = MagnetHandler.findEquipped(p).get(FoxsTweaksComponents.MAGNET.get());
            set(p, s -> s.withPickup(new MagnetSettings.Filter(true, full())));
            MagnetNetwork.sendState(p, true, false);
        });

        for (Look look : LOOKS) {
            look(look);
            for (MagnetScreen.Tab tab : MagnetScreen.Tab.values()) {
                step(2, mc -> menu(mc).show(tab));
                step(4, mc -> fits("gui-" + look.name() + "-" + tab.name().toLowerCase(java.util.Locale.ROOT)));
            }
            step(2, mc -> {
                menu(mc).show(MagnetScreen.Tab.GENERAL);
                check(look.name() + ": the short names fit", menu(mc).devCut().isEmpty(), menu(mc).devCut().toString());
                menu(mc).show(MagnetScreen.Tab.ZONES);
                menu(mc).devOpenZone(0);
            });
            step(4, mc -> fits("gui-" + look.name() + "-zone-selected"));
            step(2, mc -> {
                menu(mc).show(MagnetScreen.Tab.PICKUP);
                menu(mc).devEditRule(0);
            });
            step(4, mc -> fits("gui-" + look.name() + "-entry"));
            step(2, mc -> {
                menu(mc).show(MagnetScreen.Tab.PICKUP);
                fold(mc);
            });
            step(4, mc -> {
                fits("gui-" + look.name() + "-unfolded");
                reachLast(mc, look.name(), menu(mc).devPanel());
            });
            step(2, MagnetCheck::fold);
            step(2, mc -> {
                check(look.name() + ": the header folds the list again", !menu(mc).devPanel().devUnfolded(), "still unfolded");
                reachLast(mc, look.name() + " folded", menu(mc).devPanel());
            });
        }

        listSteps();
        zoneSteps();
        step(2, mc -> menu(mc).show(MagnetScreen.Tab.PICKUP));
        step(2, mc -> {
            reachLast(mc, "last entry", menu(mc).devPanel());
            double[] at = menu(mc).devPanel().devEntry(MagnetSettings.MAX_ENTRIES - 1);
            menu(mc).mouseClicked(at[0], at[1], 1);
        });
        onServer(10, p -> check("a right click on the last entry removes that one",
                MagnetHandler.findEquipped(p).get(FoxsTweaksComponents.MAGNET.get()).pickup().rules()
                        .equals(full().subList(0, MagnetSettings.MAX_ENTRIES - 1)), "list differs"));
        look(LOOKS.getFirst());
        onServer(2, p -> {
            set(p, s -> before);
            MagnetNetwork.sendState(p, true, false);
        });
        step(10, mc -> menu(mc).show(MagnetScreen.Tab.PICKUP));
    }

    /** On a full list: the wheel, what is said about a refused line, the header and a typed number. */
    private static void listSteps() {
        step(2, mc -> menu(mc).show(MagnetScreen.Tab.AE2));
        step(2, mc -> {
            check("list: AE2's says that it is off", menu(mc).devPanel().devHeadline().startsWith(say("filter.off")), menu(mc).devPanel().devHeadline());
            menu(mc).show(MagnetScreen.Tab.PICKUP);
        });
        step(2, mc -> {
            var panel = menu(mc).devPanel();
            check("list: the header names the mode", panel.devHeadline().startsWith(say("filter.mode.white")), panel.devHeadline());
            for (int i = 0; i < 6; i++)
                menu(mc).mouseScrolled(panel.devEntries()[0], panel.devEntries()[1], 0, 1);
            double[] at = panel.devEntry(0);
            check("list: the wheel over an entry moves up to the first row", at != null, "row out of sight");
            menu(mc).mouseScrolled(panel.devEntries()[0], panel.devEntries()[1], 0, -1);
            check("list: and down again", panel.devEntry(0) == null, "row still there");
            check("list: a line already listed stays typed, with the reason", panel.devType("stone").equals("stone") && panel.devRefused(), "taken");
            check("list: the listed entry comes into sight", panel.devEntry(0) != null, "out of sight");
        });
        step(3, mc -> shot("list-refused"));
        step(2, mc -> {
            var panel = menu(mc).devPanel();
            check("list: an unknown item stays typed", panel.devType("no_such_thing").equals("no_such_thing") && panel.devRefused(), "taken");
            check("list: a full list says so", panel.devType("#minecraft:logs").equals("#minecraft:logs") && panel.devRefused(), "taken");
        });
        onServer(5, p -> check("list: neither wheel nor refused lines changed it", MagnetHandler.findEquipped(p)
                .get(FoxsTweaksComponents.MAGNET.get()).pickup().rules().equals(full()), "list differs"));
        step(2, mc -> menu(mc).devEditRule(0));
        step(2, mc -> {
            menu(mc).devPanel().devNumber("77");
            menu(mc).devEditRule(0);
        });
        step(4, mc -> shot("list-number"));
        onServer(5, p -> check("list: a typed number is kept when the page is left", MagnetHandler.findEquipped(p)
                .get(FoxsTweaksComponents.MAGNET.get()).pickup().rules().getFirst().amount() == 77, "amount differs"));
        step(2, mc -> menu(mc).devPanel().devNumber("0"));
    }

    private static MagnetSettings.Filter filter;
    private static List<Rule> voids;
    private static Routing routing;

    /** The same for the Magnetar's three tabs. */
    private static void collectorLayoutSteps() {
        onServer(2, p -> {
            filter = collector(p).filter();
            voids = collector(p).voids();
            routing = collector(p).routing();
        });

        for (Look look : LOOKS) {
            look(look);
            step(2, mc -> filters(mc).devArea());
            step(4, mc -> {
                fits("collector-" + look.name() + "-area");
                filters(mc).devPopover();
            });
            step(4, mc -> popoverFits("collector-" + look.name() + "-area-popover"));
            step(2, mc -> filters(mc).devXp());
            step(4, mc -> {
                fits("collector-" + look.name() + "-xp");
                filters(mc).devPopover();
            });
            step(4, mc -> {
                popoverFits("collector-" + look.name() + "-xp-sides");
                var open = dev.watdafawx.foxstweaks.client.kit.FoxKit.POPOVERS.open(mc.screen).childWidgets().stream()
                        .filter(w -> w.active && w.getMessage().getString().contains(": ")).map(w -> w.getMessage().getString()).toList();
                check("collector-" + look.name() + ": no chest is offered as a tank", open.isEmpty(), open.toString());
            });
            for (int tab = 0; tab < 3; tab++) {
                int t = tab;
                String name = "collector-" + look.name() + "-" + List.of("collect", "destroy", "output").get(tab);
                step(2, mc -> filters(mc).devShow(t, full()));
                step(4, mc -> fits(name));
                step(2, MagnetCheck::fold);
                step(4, mc -> {
                    fits(name + "-unfolded");
                    reachLast(mc, name, filters(mc).ghostPanel());
                });
                step(2, mc -> {
                    fold(mc);
                    filters(mc).ghostPanel().open(0);
                });
                step(4, mc -> fits(name + "-entry"));
                if (t < 2)
                    continue;

                step(2, mc -> filters(mc).devPopover());
                step(4, mc -> popoverFits(name + "-entry-sides"));
                step(2, mc -> {
                    filters(mc).devOutputList();
                    filters(mc).devPopover();
                });
                step(4, mc -> popoverFits(name + "-sides"));
            }
        }

        look(LOOKS.getFirst());
        onServer(5, p -> {
            collector(p).setFilters(filter, voids, true, routing);
            var brim = new ItemStack(MagnetBlocks.ITEM_COLLECTOR_ITEM.get());
            brim.set(FoxsTweaksComponents.STORED_XP.get(), Integer.MAX_VALUE);
            collector(p).applyComponentsFromItemStack(brim);
        });
        step(2, mc -> filters(mc).devXp());
        step(20, mc -> {
            shot("collector-xp-full");
            check("magnetar: a full buffer says that XP is destroyed, tank or not", filters(mc).devXpState.equals("voiding"), filters(mc).devXpState);
        });
        areaSteps();
    }

    private static List<MagnetZones.Zone> near(ServerPlayer p) {
        return MagnetZones.get(p.server).visibleTo(p.getUUID()).stream()
                .filter(z -> z.min().closerThan(p.blockPosition(), 200)).toList();
    }

    /** Zones: made around the player, named, resized, shaped in the world, for everyone, marked by corners, removed. */
    private static void zoneSteps() {
        step(2, mc -> {
            menu(mc).show(MagnetScreen.Tab.ZONES);
            mc.player.setYRot(0);
            mc.player.setXRot(0);
            click(mc, "foxstweaks.magnet.zone.around");
        });
        step(5, mc -> {
            popoverFits("zone-around-popover");
            check("zones: the box shows while its reach is set", menu(mc).devPicked() != null, "nothing");
            clickIn(mc, say("magnet.zone.add"));
        });
        onServer(5, p -> check("zones: around me", near(p).size() == 1 && near(p).getFirst().size().equals("17x17x17"), near(p).toString()));
        step(3, mc -> {
            check("zones: its page opens", menu(mc).devZone() != null, "list");
            shot("zone-page");
            menu(mc).devNameZone("Mob farm");
        });
        onServer(5, p -> check("zones: a name is kept", near(p).size() == 1 && near(p).getFirst().name().equals("Mob farm"), near(p).toString()));
        step(5, mc -> shot("zone-list"));
        step(2, mc -> menu(mc).devOpenZone(0));
        step(3, mc -> click(mc, "foxstweaks.magnet.zone.adjust"));
        step(3, mc -> {
            check("zones: shaping closes the menu", mc.screen == null, "screen " + mc.screen);
            // Standing in it and looking south: that side goes out by 5, then the whole zone by 2.
            dev.watdafawx.foxstweaks.client.ZoneAdjuster.pull(5, false);
        });
        step(5, mc -> {
            shot("zone-adjust-inside");
            dev.watdafawx.foxstweaks.client.ZoneAdjuster.pull(2, true);
            dev.watdafawx.foxstweaks.client.ZoneAdjuster.finish(true);
        });
        step(3, mc -> check("zones: the menu comes back to the page", mc.screen instanceof MagnetScreen m && m.devZone() != null,
                "screen " + mc.screen));
        onServer(5, p -> {
            var z = near(p).isEmpty() ? null : near(p).getFirst();
            check("zones: the side looked at was pulled, then all of it moved", near(p).size() == 1 && z.size().equals("17x17x22")
                    && z.min().getZ() == p.getBlockZ() - 6 && z.name().equals("Mob farm"), near(p).toString());
        });
        step(3, mc -> click(mc, "foxstweaks.magnet.zone.everyone"));
        onServer(5, p -> check("zones: the head makes it stop everyone", near(p).size() == 1 && near(p).getFirst().everyone(), near(p).toString()));
        step(3, mc -> click(mc, "foxstweaks.magnet.zone.remove"));
        onServer(5, p -> check("zones: the bin removes it", near(p).isEmpty(), near(p).toString()));
        step(3, mc -> click(mc, "foxstweaks.magnet.zone.mark"));
        step(5, mc -> {
            check("zones: marking closes the menu", mc.screen == null, "screen " + mc.screen);
            MagnetBlockerPicker.corner(mc.player.blockPosition().offset(-3, -1, 6));
            MagnetBlockerPicker.corner(mc.player.blockPosition().offset(3, -1, 11));
        });
        step(5, mc -> {
            check("zones: the menu comes back with the marked zone open", mc.screen instanceof MagnetScreen m && m.devZone() != null,
                    "screen " + mc.screen);
            click(mc, "foxstweaks.magnet.zone.adjust");
        });
        step(5, mc -> shot("zone-adjust-outside"));
        step(2, mc -> {
            dev.watdafawx.foxstweaks.client.ZoneAdjuster.pull(3, false);
            dev.watdafawx.foxstweaks.client.ZoneAdjuster.finish(false);
        });
        onServer(5, p -> {
            check("zones: two corners make one, five high, and a cancelled change is dropped", near(p).size() == 1
                    && near(p).getFirst().size().equals("7x5x6"), near(p).toString());
            var zones = MagnetZones.get(p.server);
            near(p).forEach(z -> zones.remove(z, p.getUUID(), true));
        });
    }

    /** The Magnetar's Area tab does what the old blocker's two screens do: buttons, numbers, pictures, moving the window. */
    private static void areaSteps() {
        step(3, mc -> filters(mc).devArea());
        for (String key : List.of("magnetar.more", "magnetar.own", "magnet_blocker.preset.small", "magnet_blocker.shape.sphere"))
            step(3, mc -> {
                if (key.equals("magnetar.more"))
                    click(mc, "foxstweaks." + key);
                else
                    clickIn(mc, say(key));
            });
        onServer(5, p -> check("magnetar: the popover sets shape, size and the owner's magnet", collector(p).area().ownerPasses() && collector(p).area().shape() == MagnetBlocker.Shape.SPHERE
                && collector(p).area().size().equals(new Vec3i(7, 5, 7)), String.valueOf(collector(p).area())));
        step(3, mc -> clickIn(mc, say("magnet_blocker.shape.box")));
        // A click beside it only closes it.
        step(3, mc -> {
            dev.watdafawx.foxstweaks.client.kit.FoxKit.POPOVERS.click(mc.screen, 2, 2);
            check("magnetar: a click beside the popover closes it", dev.watdafawx.foxstweaks.client.kit.FoxKit.POPOVERS.open(mc.screen) == null, "open");
        });
        for (String key : List.of("magnetar.magnets", "item_collector.enabled.on"))
            step(3, mc -> click(mc, "foxstweaks." + key));
        onServer(5, p -> {
            MagnetBlocker d = collector(p).area();
            check("magnetar: size, mode and power buttons reach the server", d != null && d.size().equals(new Vec3i(7, 5, 7)) && !d.enabled()
                    && !d.magnets() && d.ownerPasses(),
                    String.valueOf(d));
        });
        step(3, mc -> click(mc, "foxstweaks.item_collector.enabled.off"));
        step(3, mc -> filters(mc).devSteppers());
        onServer(5, p -> {
            MagnetBlocker d = collector(p).area();
            check("magnetar: numbers step, type and clamp", d.enabled() && d.size().getX() == 8 && d.size().getY() == 11
                    && d.offset().getY() == 0, d.toString());
        });
        // Once through the redstone modes and back, a picture of each.
        for (int i = 0; i < 4; i++) {
            step(3, mc -> filters(mc).devRedstone());
            step(6, mc -> shot("magnetar-redstone-" + filters(mc).devRedstoneMode()));
        }
        step(3, mc -> click(mc, "foxstweaks.magnetar.more"));
        step(3, mc -> clickIn(mc, say("magnet_blocker.preset.small")));
        step(3, mc -> dev.watdafawx.foxstweaks.client.kit.FoxKit.POPOVERS.click(mc.screen, 2, 2));
        step(5, mc -> {
            int[] w = filters(mc).panelBounds();
            filters(mc).mouseClicked(w[0] + 100, w[1] + 4, 0);
            filters(mc).mouseDragged(w[0] + 160, w[1] + 10, 0, 60, 6);
            filters(mc).mouseReleased(w[0] + 160, w[1] + 10, 0);
            check("magnetar: the window drags", filters(mc).panelBounds()[0] == w[0] + 60, filters(mc).panelBounds()[0] + " from " + w[0]);
            filters(mc).mouseClicked(w[0] + 160, w[1] + 10, 1);
            check("magnetar: right click puts it back", filters(mc).panelBounds()[0] == w[0], filters(mc).panelBounds()[0] + "");
        });
        step(10, mc -> shot("magnetar-area-end"));
        step(3, mc -> click(mc, "foxstweaks.magnet.zone.adjust"));
        step(5, mc -> {
            check("magnetar: shaping closes the window", mc.screen == null, "screen " + mc.screen);
            mc.player.setYRot(180);
            mc.player.setXRot(0);
        });
        step(5, mc -> {
            shot("magnetar-shape");
            dev.watdafawx.foxstweaks.client.ZoneAdjuster.pull(3, false);
            dev.watdafawx.foxstweaks.client.ZoneAdjuster.finish(true);
        });
        onServer(5, p -> {
            MagnetBlocker d = collector(p).area();
            check("magnetar: the side looked at was pulled", d.size().equals(new Vec3i(7, 5, 10)), d.size() + " " + d.offset());
        });
        step(3, mc -> check("magnetar: its window comes back after shaping",
                mc.screen instanceof dev.watdafawx.foxstweaks.client.MagnetarScreen, "screen " + mc.screen));
        step(3, mc -> click(mc, "foxstweaks.magnet_blocker.mark"));
        step(5, mc -> {
            check("magnetar: marking closes the window", mc.screen == null, "screen " + mc.screen);
            MagnetBlockerPicker.corner(bin.above().offset(-3, -1, -2));
            MagnetBlockerPicker.corner(bin.above().offset(5, -1, 4));
        });
        step(5, mc -> check("magnetar: the window comes back after marking",
                mc.screen instanceof dev.watdafawx.foxstweaks.client.MagnetarScreen, "screen " + mc.screen));
        sideSteps();
        if (PART != null) {
            step(2, mc -> filters(mc).devCollect());
            viewerDrag("magnetar-viewer", p -> collector(p).filter().rules());
        }
        step(2, mc -> mc.setScreen(null));
    }

    /** The unfolded block: the middle faces the player, a side is picked by a click, for the rest and for one entry. */
    private static void sideSteps() {
        onServer(5, p -> collector(p).setFilters(filter, voids, true, new Routing(List.of(Rule.of("minecraft:stone")), Optional.empty())));
        step(2, mc -> mc.player.setYRot(180));
        step(3, mc -> {
            filters(mc).devShow(2, List.of(Rule.of("minecraft:stone")));
            click(mc, "foxstweaks.sides.open");
        });
        step(5, mc -> {
            var pop = dev.watdafawx.foxstweaks.client.kit.FoxKit.POPOVERS.open(mc.screen);
            var front = pop.childWidgets().getFirst();
            check("sides: facing north, the middle is the south side", front.getMessage().getString()
                    .startsWith(say("sides.front", say("item_collector.side.south"))), front.getMessage().getString());
            var east = pop.childWidgets().get(1);
            check("sides: east is on the right", east.getX() > front.getX() && east.getMessage().getString()
                    .startsWith(say("sides.right", say("item_collector.side.east"))), east.getMessage().getString());
            TagBusCheck.mouseTo(mc, east.getX() + 11, east.getY() + 11);
        });
        step(10, mc -> {
            shot("sides-hover");
            clickIn(mc, say("sides.right", say("item_collector.side.east")));
            check("sides: a pick closes the popover", dev.watdafawx.foxstweaks.client.kit.FoxKit.POPOVERS.open(mc.screen) == null, "open");
        });
        onServer(5, p -> check("sides: the rest goes east", collector(p).routing().rest().equals(Optional.of(net.minecraft.core.Direction.EAST))
                && collector(p).routing().rules().getFirst().side().isEmpty(), collector(p).routing().toString()));
        step(3, mc -> {
            filters(mc).ghostPanel().open(0);
            click(mc, "foxstweaks.sides.open");
        });
        step(3, mc -> clickIn(mc, say("item_collector.me.network")));
        onServer(5, p -> check("sides: one entry goes to ME, the rest still east", collector(p).routing().rules().getFirst().me()
                && collector(p).routing().rest().equals(Optional.of(net.minecraft.core.Direction.EAST)), collector(p).routing().toString()));
        step(3, mc -> click(mc, "foxstweaks.sides.open"));
        step(3, mc -> clickIn(mc, say("item_collector.me.full")));
        onServer(5, p -> check("sides: what ME refuses stays on the ground", !collector(p).routing().fallback(), collector(p).routing().toString()));
        // Another side that takes nothing cannot be picked.
        step(3, mc -> clickIn(mc, say("sides.front", say("item_collector.side.south"))));
        onServer(5, p -> check("sides: a side without an inventory is not taken", collector(p).routing().rules().getFirst().me(),
                collector(p).routing().toString()));
        step(5, mc -> shot("sides-me"));
        onServer(5, p -> collector(p).setFilters(filter, voids, true, routing));
    }

    private static void click(Minecraft mc, String key) {
        String label = net.minecraft.client.resources.language.I18n.get(key);
        var found = mc.screen.children().stream().filter(c -> c instanceof io.github.watdafawx.foxui.KitButton b
                && b.getMessage().getString().equals(label)).map(c -> (io.github.watdafawx.foxui.KitButton) c).findFirst();
        check("button \"" + label + "\" is there", found.isPresent(), "none");
        found.ifPresent(b -> dev.watdafawx.foxstweaks.client.kit.FoxKit.POPOVERS.click(mc.screen, b.getX() + 9, b.getY() + 9));
    }

    /** Clicks a widget of the open popover whose name starts with that text, the way a player's click arrives. */
    private static void clickIn(Minecraft mc, String name) {
        var pop = dev.watdafawx.foxstweaks.client.kit.FoxKit.POPOVERS.open(mc.screen);
        var found = pop == null ? Optional.<net.minecraft.client.gui.components.AbstractWidget>empty()
                : pop.childWidgets().stream().filter(w -> w.getMessage().getString().startsWith(name)).findFirst();
        check("popover: \"" + name + "\" is there", found.isPresent(), pop == null ? "no popover" : "none");
        found.ifPresent(w -> dev.watdafawx.foxstweaks.client.kit.FoxKit.POPOVERS.click(mc.screen, w.getX() + 9, w.getY() + 9));
    }

    private static String say(String key, Object... args) {
        return net.minecraft.client.resources.language.I18n.get("foxstweaks." + key, args);
    }

    /** A shot of the open popover, and: it is on the screen, nothing in it overlaps or sticks out, all but plain text buttons explain themselves. */
    private static void popoverFits(String name) {
        var mc = Minecraft.getInstance();
        shot(name);
        var pop = dev.watdafawx.foxstweaks.client.kit.FoxKit.POPOVERS.open(mc.screen);
        if (pop == null) {
            check(name + ": the popover is open", false, "closed");
            return;
        }

        var wrong = new ArrayList<String>();
        if (pop.getX() < 0 || pop.getY() < 0 || pop.getX() + pop.getWidth() > mc.screen.width || pop.getY() + pop.getHeight() > mc.screen.height
                || pop.maxScrollOffset() > 0)
            wrong.add("leaves the screen or scrolls");
        var kids = pop.childWidgets();
        for (int i = 0; i < kids.size(); i++) {
            var a = kids.get(i);
            if (a.getX() < pop.getX() + 4 || a.getY() < pop.getY() + 4 || a.getX() + a.getWidth() > pop.getX() + pop.getWidth() - 4
                    || a.getY() + a.getHeight() > pop.getY() + pop.getHeight() - 4)
                wrong.add("sticks out: " + a.getMessage().getString());
            if (a.getTooltip() == null && a.getClass() != io.github.watdafawx.foxui.KitButton.class)
                wrong.add("no tooltip: " + a.getMessage().getString());
            for (var b : kids.subList(i + 1, kids.size()))
                if (a.getX() < b.getX() + b.getWidth() && b.getX() < a.getX() + a.getWidth() && a.getY() < b.getY() + b.getHeight()
                        && b.getY() < a.getY() + a.getHeight())
                    wrong.add("overlap: " + a.getMessage().getString() + " and " + b.getMessage().getString());
        }
        check(name + ": the popover fits", wrong.isEmpty(), String.join("; ", wrong));
    }

    private static dev.watdafawx.foxstweaks.client.MagnetarScreen filters(Minecraft mc) {
        return (dev.watdafawx.foxstweaks.client.MagnetarScreen) mc.screen;
    }

    /** Clicks the list's header, as a player would. */
    private static void fold(Minecraft mc) {
        mc.screen.children().stream().filter(c -> c instanceof io.github.watdafawx.foxui.KitCollapsibleHeader)
                .map(c -> (net.minecraft.client.gui.components.AbstractWidget) c).findFirst()
                .ifPresent(h -> mc.screen.mouseClicked(h.getX() + 5, h.getY() + 5, 0));
    }

    /** The last slot a list can have is in sight, or the arrow down brings it there. */
    private static void reachLast(Minecraft mc, String name, dev.watdafawx.foxstweaks.client.FilterPanel panel) {
        int last = MagnetSettings.MAX_ENTRIES - 1, clicks = 0;
        for (; clicks < 6 && panel.devEntry(last) == null; clicks++) {
            panel.drawSlots(new net.minecraft.client.gui.GuiGraphics(mc, mc.renderBuffers().bufferSource()));
            mc.screen.children().stream().filter(c -> c instanceof io.github.watdafawx.foxui.KitIconButton b && b.visible
                    && b.getMessage().getString().equals(net.minecraft.client.resources.language.I18n.get("foxstweaks.filter.down")))
                    .map(c -> (io.github.watdafawx.foxui.KitIconButton) c).findFirst()
                    .ifPresent(b -> mc.screen.mouseClicked(b.getX() + 7, b.getY() + 7, 0));
        }
        check(name + ": entry " + (last + 1) + " can be reached (arrow clicks: " + clicks + ")", panel.devEntry(last) != null, "out of sight");
    }

    /** A shot, and: every widget and slot area is inside the window, on nothing else, and wide enough for its label. */
    private static void fits(String name) {
        var mc = Minecraft.getInstance();
        shot(name);
        var screen = mc.screen;
        var ghost = (dev.watdafawx.foxstweaks.client.GhostFilters) screen;
        int[] w = ghost.panelBounds();
        var wrong = new ArrayList<String>();
        var areas = new ArrayList<int[]>();
        var names = new ArrayList<String>();

        if (w[2] != 176)
            wrong.add("window " + w[2] + " wide");
        if (w[0] < 0 || w[1] < 0 || w[0] + w[2] > screen.width || w[1] + w[3] > screen.height)
            wrong.add("window " + java.util.Arrays.toString(w) + " leaves the " + screen.width + "x" + screen.height + " screen");

        for (var child : screen.children())
            if (child instanceof net.minecraft.client.gui.components.AbstractWidget a && a.visible) {
                areas.add(new int[] {a.getX(), a.getY(), a.getWidth(), a.getHeight()});
                String label = a.getMessage().getString();
                names.add(label.strip());
                if (a instanceof io.github.watdafawx.foxui.KitButton && a.getTooltip() == null)
                    wrong.add("no tooltip: " + label);
                String kind = a.getClass().getSimpleName();
                int room = switch (kind) {
                    case "KitButton" -> a.getWidth() - 6;
                    case "KitToggleButton" -> a.getWidth() - 40;
                    case "KitCollapsibleHeader" -> a.getWidth() - 18;
                    default -> Integer.MAX_VALUE;
                };
                // A tag's own name may be cut: its tooltip has it in full.
                if (mc.font.width(label) > room && !label.startsWith("#"))
                    wrong.add("label cut: " + label.strip() + " " + mc.font.width(label) + " in " + room);
            }

        if (ghost.ghostPanel() != null)
            for (int[] area : ghost.ghostPanel().devAreas()) {
                areas.add(area);
                names.add("slots");
            }

        for (int i = 0; i < areas.size(); i++) {
            int[] a = areas.get(i);
            if (a[0] < w[0] + 5 || a[1] < w[1] + 3 || a[0] + a[2] > w[0] + w[2] - 5 || a[1] + a[3] > w[1] + w[3] - 5)
                wrong.add("leaves the window: " + names.get(i) + " " + java.util.Arrays.toString(a));
            for (int j = i + 1; j < areas.size(); j++) {
                int[] b = areas.get(j);
                if (a[0] < b[0] + b[2] && b[0] < a[0] + a[2] && a[1] < b[1] + b[3] && b[1] < a[1] + a[3])
                    wrong.add("overlap: " + names.get(i) + " and " + names.get(j));
            }
        }

        check(name + ": everything fits the window (" + w[2] + "x" + w[3] + ")", wrong.isEmpty(), String.join("; ", wrong) + " window "
                + java.util.Arrays.toString(w));
    }

    private static MagnetScreen menu(Minecraft mc) {
        if (!(mc.screen instanceof MagnetScreen s))
            throw new IllegalStateException("magnet menu not open: " + mc.screen);
        return s;
    }

    private static void set(ServerPlayer p, Function<MagnetSettings, MagnetSettings> change) {
        ItemStack magnet = MagnetHandler.findEquipped(p);
        magnet.set(FoxsTweaksComponents.MAGNET.get(),
                change.apply(magnet.getOrDefault(FoxsTweaksComponents.MAGNET.get(), MagnetSettings.DEFAULT)));
    }

    private static void reset(ServerPlayer p) {
        p.getInventory().clearContent();
        p.serverLevel().getEntitiesOfClass(ItemEntity.class, new AABB(home).inflate(40)).forEach(ItemEntity::discard);
    }

    private static void fill(ServerPlayer p) {
        for (int i = 0; i < 36; i++)
            p.getInventory().items.set(i, new ItemStack(Items.BEDROCK, 64));
        p.getInventory().offhand.set(0, new ItemStack(Items.BEDROCK, 64));
    }

    /** A drop {@code distance} blocks east of the start, with the usual half-second delay. */
    private static void drop(ServerPlayer p, Item item, int count, int distance) {
        ItemEntity entity = new ItemEntity(p.level(), home.getX() + 0.5 + distance, home.getY() + 0.3, home.getZ() + 0.5,
                new ItemStack(item, count), 0, 0, 0);
        entity.setDefaultPickUpDelay();
        p.level().addFreshEntity(entity);
    }

    /** Like {@link #drop}, but thrown by the player a moment ago. */
    private static void thrown(ServerPlayer p, Item item, int count, int distance) {
        ItemEntity entity = new ItemEntity(p.level(), home.getX() + 0.5 + distance, home.getY() + 0.3, home.getZ() + 0.5,
                new ItemStack(item, count), 0, 0, 0);
        entity.setThrower(p);
        entity.setPickUpDelay(40);
        p.level().addFreshEntity(entity);
    }

    private static List<ItemEntity> entities(ServerPlayer p, Item item) {
        return p.serverLevel().getEntitiesOfClass(ItemEntity.class, new AABB(home).inflate(40), e -> e.getItem().is(item));
    }

    private static int onGround(ServerPlayer p, Item item) {
        return entities(p, item).stream().mapToInt(e -> e.getItem().getCount()).sum();
    }

    private static int count(ServerPlayer p, Item item) {
        return p.getInventory().countItem(item);
    }

    private static Item ae(String path) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("ae2", path));
    }

    /** Creative cell, a drive with an item cell and a wireless access point: the smallest network there is. */
    private static void buildNetwork(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        wap = home.offset(-4, 1, 0);
        var cell = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("ae2:creative_energy_cell")).defaultBlockState();
        level.setBlockAndUpdate(wap, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("ae2:wireless_access_point")).defaultBlockState());
        // A whole shell, so whichever side is the access point's back, everything is one network.
        for (BlockPos at : BlockPos.betweenClosed(wap.offset(-1, -1, -1), wap.offset(1, 1, 1)))
            if (!at.equals(wap))
                level.setBlockAndUpdate(at, cell);
        BlockPos drive = wap.below(2);
        level.setBlockAndUpdate(drive, BuiltInRegistries.BLOCK.get(ResourceLocation.parse("ae2:drive")).defaultBlockState());
        var slots = level.getCapability(Capabilities.ItemHandler.BLOCK, drive, null);
        check("AE2 drive took a storage cell", slots != null
                && ItemHandlerHelper.insertItem(slots, new ItemStack(ae("item_storage_cell_64k")), false).isEmpty(), "no cell");
    }

    private static long inNetwork(ServerPlayer p, Item item) {
        var grid = ((appeng.api.implementations.blockentities.IWirelessAccessPoint) p.level().getBlockEntity(wap)).getGrid();
        return grid.getStorageService().getInventory().getAvailableStacks().get(appeng.api.stacks.AEItemKey.of(item));
    }

    private static void shot(String name) {
        var mc = Minecraft.getInstance();
        tooltips(name);
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), msg -> {
        });
    }

    private static void check(String name, boolean ok, String why) {
        if (!ok)
            failures++;
        String line = (ok ? "PASS " : "FAIL ") + name + (ok ? "" : ": " + why);
        REPORT.add(line);
        LOG.info("Magnet check: {}", line);
    }

    private static void finish(Minecraft mc) {
        REPORT.add(failures == 0 ? "ALL PASS" : failures + " FAILURE(S)");
        try {
            Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-magnet-check.txt"), REPORT);
        } catch (IOException ex) {
            LOG.error("Magnet check report", ex);
        }
        mc.stop();
    }

    private static void onTick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();
        mc.options.pauseOnLostFocus = false;
        mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0);

        if (!worldRequested && mc.getOverlay() == null
                && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            worldRequested = true;
            createWorld(mc);
        }

        if (mc.player == null || mc.getSingleplayerServer() == null || index >= STEPS.size() || mc.getOverlay() != null || --wait > 0)
            return;

        @SuppressWarnings("unchecked")
        Consumer<Minecraft> action = (Consumer<Minecraft>) STEPS.get(index++)[1];
        try {
            action.accept(mc);
        } catch (Throwable t) {
            check("step " + index + " no exception", false, t.toString());
            LOG.error("Magnet check crashed", t);
            finish(mc);
            index = STEPS.size();
        }

        if (index < STEPS.size())
            wait = (int) STEPS.get(index)[0];
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-magnet-check";
        Path dir = mc.gameDirectory.toPath().resolve("saves").resolve(world);
        if (Files.exists(dir)) {
            try (var walk = Files.walk(dir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            } catch (IOException ignored) {
            }
        }
        var rules = new GameRules();
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
        var settings = new LevelSettings(world, GameType.CREATIVE, false, Difficulty.PEACEFUL, true, rules, WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(world, settings, new WorldOptions(0L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                new TitleScreen());
    }

    private MagnetCheck() {
    }
}
