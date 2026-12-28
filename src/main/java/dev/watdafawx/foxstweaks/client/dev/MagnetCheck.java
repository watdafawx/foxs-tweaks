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
import dev.watdafawx.foxstweaks.client.FilterPanel;
import dev.watdafawx.foxstweaks.client.MagnetBlockerPicker;
import dev.watdafawx.foxstweaks.client.MagnetHud;
import dev.watdafawx.foxstweaks.client.MagnetHudScreen;
import dev.watdafawx.foxstweaks.client.MagnetWindow;
import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.client.MagnetScreen;
import dev.watdafawx.foxstweaks.client.MagnetarScreen;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.magnet.FilterList;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocker;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Action;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Dest;
import dev.watdafawx.foxstweaks.magnet.ItemCollectorBlockEntity;
import dev.watdafawx.foxstweaks.magnet.MagnetHeadBlockEntity;
import net.minecraft.util.Mth;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocks;
import dev.watdafawx.foxstweaks.magnet.MagnetHandler;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import dev.watdafawx.foxstweaks.magnet.MagnetSettings;
import dev.watdafawx.foxstweaks.magnet.Rule;
import dev.watdafawx.foxstweaks.magnet.MagnetZones;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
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
    static BlockPos home, wap;
    private static BlockPos post, bin;

    static void step(int ticks, Consumer<Minecraft> action) {
        STEPS.add(new Object[] {ticks, action});
    }

    /** A step run on the server thread. */
    static void onServer(int ticks, Consumer<ServerPlayer> action) {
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

        if ("rules".equals(PART)) {
            onServer(5, MagnetCheck::buildNetwork);
            onServer(80, p -> {
            });
            MagnetRulesCheck.steps();
            step(10, MagnetCheck::finish);
            NeoForge.EVENT_BUS.addListener(MagnetCheck::onTick);
            return;
        }

        if ("show".equals(PART)) {
            MagnetShow.steps();
            step(10, MagnetCheck::finish);
            NeoForge.EVENT_BUS.addListener(MagnetCheck::onTick);
            return;
        }

        // runMagnetUiCheck (or MAGNET_PART=gui) looks at the magnet's screens only, runMagnetarUiCheck (star) at the Magnetar's, and
        // MAGNET_PART=game skips them: they can run side by side.
        if (GUI) {
            NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ToastAddEvent e) -> e.setCanceled(true));
            guiPart();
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
                    .withFilters(only("minecraft:iron_ingot")));
            reset(p);
            drop(p, Items.IRON_INGOT, 2, 5);
            drop(p, Items.SAND, 2, 5);
        });
        onServer(50, p -> {
            check("whitelist pulls the listed item", count(p, Items.IRON_INGOT) == 2, "has " + count(p, Items.IRON_INGOT));
            check("whitelist leaves the rest", count(p, Items.SAND) == 0 && onGround(p, Items.SAND) == 2, "ground " + onGround(p, Items.SAND));
            set(p, s -> s.withFilters(FilterList.MAGNET));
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
            set(p, s -> s.withFilters(row(of(Action.VOID, 64, "minecraft:cobblestone"))));
            p.getInventory().add(new ItemStack(Items.COBBLESTONE, 60));
            drop(p, Items.COBBLESTONE, 32, 5);
        });
        onServer(40, p -> {
            check("void keeps 64", count(p, Items.COBBLESTONE) == 64, "has " + count(p, Items.COBBLESTONE));
            check("void removes the rest", onGround(p, Items.COBBLESTONE) == 0, "ground " + onGround(p, Items.COBBLESTONE));
            reset(p);
            fill(p);
            set(p, s -> s.withFilters(row(of(Action.VOID, 0, "minecraft:cobblestone"))));
            drop(p, Items.COBBLESTONE, 16, 5);
            drop(p, Items.EMERALD, 1, 8);
        });
        onServer(40, p -> {
            check("full inventory: voided item still consumed", onGround(p, Items.COBBLESTONE) == 0, "ground " + onGround(p, Items.COBBLESTONE));
            var near = entities(p, Items.EMERALD);
            check("full inventory: item follows the player", near.size() == 1 && near.getFirst().distanceTo(p) < 2.5,
                    near.size() + " at " + (near.isEmpty() ? -1 : near.getFirst().distanceTo(p)));
            reset(p);
            set(p, s -> s.withFilters(FilterList.MAGNET));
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
            set(p, s -> s.withFilters(row(of(Action.AE2, 0, "minecraft:diamond"))));
            drop(p, Items.DIAMOND, 7, 5);
            drop(p, Items.GOLD_INGOT, 4, 5);
        });
        onServer(50, p -> {
            check("AE2: listed item goes to the network", inNetwork(p, Items.DIAMOND) == 7 && count(p, Items.DIAMOND) == 0,
                    "network " + inNetwork(p, Items.DIAMOND) + " inventory " + count(p, Items.DIAMOND));
            check("AE2: unlisted item goes to the inventory", count(p, Items.GOLD_INGOT) == 4, "has " + count(p, Items.GOLD_INGOT));
            reset(p);
            fill(p);
            // No filter for it, only the choice for a full inventory.
            set(p, s -> s.withFilters(FilterList.MAGNET.withFull(FilterList.Full.AE2)));
            drop(p, Items.QUARTZ, 9, 5);
        });
        onServer(50, p -> {
            check("AE2: Full set to AE2 works without a filter", inNetwork(p, Items.QUARTZ) == 9, "network " + inNetwork(p, Items.QUARTZ));
            reset(p);
            set(p, s -> s.withFilters(row(of(Action.AE2, 0, "minecraft:diamond"))));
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
            shot("magnet-1-filters");
            // One filter for diamonds is there from the steps before.
            menu(mc).devPanel().devOpen(1);
        });
        step(5, mc -> menu(mc).devPanel().clickInventory(0, false));
        step(10, mc -> shot("magnet-2-added"));
        onServer(2, p -> check("clicking an inventory item puts it in the open filter, to be taken", server(p).filters().size() == 2
                && server(p).filters().get(1).equals(of(Action.TAKE, 0, "minecraft:cobblestone")), server(p).toString()));
        viewerDrag("magnet-2b-viewer", p -> server(p).filters().get(1).rules());
        step(2, mc -> menu(mc).devSide(true));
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
            p.level().setBlockAndUpdate(post, MagnetBlocks.ITEM_COLLECTOR.get().defaultBlockState());
            field(p, d -> new MagnetBlocker(d.at(), p.getUUID(), "Dev", new Vec3i(7, 5, 7), Vec3i.ZERO, MagnetBlocker.Shape.BOX, true, MagnetBlocker.Redstone.LOW, false, false, true,
                    false));
        });
        onServer(5, p -> drop(p, Items.APPLE, 3, 8));
        onServer(40, p -> check("blocking: item in the field stays", onGround(p, Items.APPLE) == 3, "ground " + onGround(p, Items.APPLE)));
        onServer(2, p -> p.level().setBlockAndUpdate(post.south(), Blocks.REDSTONE_BLOCK.defaultBlockState()));
        onServer(40, p -> {
            check("blocking: redstone switches it off", count(p, Items.APPLE) == 3, "has " + count(p, Items.APPLE));
            check("blocking: block goes dark", !p.level().getBlockState(post).getValue(dev.watdafawx.foxstweaks.magnet.ItemCollectorBlock.ACTIVE), "still lit");
            p.level().setBlockAndUpdate(post.south(), Blocks.AIR.defaultBlockState());
            reset(p);
            field(p, d -> d.switches(true, MagnetBlocker.Redstone.LOW, true));
            drop(p, Items.APPLE, 2, 8);
        });
        onServer(40, p -> {
            check("blocking: the owner's magnet may pass", count(p, Items.APPLE) == 2, "has " + count(p, Items.APPLE));
            reset(p);
            field(p, d -> d.shaped(MagnetBlocker.Shape.SPHERE).switches(true, MagnetBlocker.Redstone.LOW, false));
            drop(p, Items.APPLE, 1, 8);
            drop(p, Items.BONE, 1, 2);
        });
        onServer(30, p -> {
            check("blocking: sphere covers inside, not beyond", onGround(p, Items.APPLE) == 1 && count(p, Items.BONE) == 1,
                    "apple ground " + onGround(p, Items.APPLE) + " bones " + count(p, Items.BONE));
            reset(p);
            field(p, d -> d.shaped(MagnetBlocker.Shape.BOX).area(new Vec3i(3, 5, 7), new Vec3i(4, 0, 0)));
            drop(p, Items.APPLE, 1, 9);
            drop(p, Items.BONE, 1, 6);
        });
        onServer(30, p -> {
            check("blocking: offset moves the field", onGround(p, Items.APPLE) == 1 && count(p, Items.BONE) == 1,
                    "apple ground " + onGround(p, Items.APPLE) + " bones " + count(p, Items.BONE));
        });
        // Pictures with a field worth looking at: a box standing on the floor, then a dome.
        onServer(5, p -> {
            reset(p);
            p.getInventory().clearContent();
            field(p, d -> d.shaped(MagnetBlocker.Shape.BOX).area(new Vec3i(11, 5, 9), new Vec3i(1, 2, 0)));
            drop(p, Items.DIAMOND, 1, 8);
            drop(p, Items.APPLE, 1, 9);
        });
        step(5, mc -> {
            dev.watdafawx.foxstweaks.client.MagnetClient.devPin(serverArea(mc));
            mc.options.hideGui = true;
        });
        onServer(5, p -> {
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            p.teleportTo(p.serverLevel(), home.getX() - 4.0, home.getY() + 4.0, home.getZ() + 11.0, -132, 20);
        });
        step(30, mc -> shot("magnet-9-field"));
        onServer(5, p -> p.teleportTo(p.serverLevel(), post.getX() + 0.5, post.getY() + 0.0, post.getZ() - 1.6, 0, 26));
        step(40, mc -> {
            var head = (MagnetHeadBlockEntity) mc.level.getBlockEntity(post);
            float off = head == null ? 999 : Math.abs(Mth.wrapDegrees(head.yaw - head.yawTowards(mc.player.getEyePosition())));
            check("blocking: the magnet turns to the player", off < 8, "off by " + off);
        });
        // A pulse flips it.
        onServer(2, p -> field(p, d -> d.switches(true, MagnetBlocker.Redstone.PULSE, false)));
        onServer(3, p -> p.level().setBlockAndUpdate(post.south(), Blocks.REDSTONE_BLOCK.defaultBlockState()));
        onServer(5, p -> {
            check("blocking: a pulse switches it off", !blocking(p).area().enabled(), "still on");
            p.level().setBlockAndUpdate(post.south(), Blocks.AIR.defaultBlockState());
        });
        onServer(3, p -> p.level().setBlockAndUpdate(post.south(), Blocks.REDSTONE_BLOCK.defaultBlockState()));
        onServer(5, p -> {
            check("blocking: the next pulse switches it on", blocking(p).area().enabled(), "off");
            p.level().setBlockAndUpdate(post.south(), Blocks.AIR.defaultBlockState());
        });
        onServer(5, p -> {
            field(p, d -> d.shaped(MagnetBlocker.Shape.SPHERE).area(new Vec3i(11, 11, 11), Vec3i.ZERO));
            p.teleportTo(p.serverLevel(), home.getX() - 6.0, home.getY() + 6.0, home.getZ() + 12.0, -131, 22);
        });
        step(5, mc -> dev.watdafawx.foxstweaks.client.MagnetClient.devPin(serverArea(mc)));
        step(30, mc -> {
            shot("magnet-9c-sphere");
            mc.options.hideGui = false;
        });
        onServer(2, p -> {
            p.level().setBlockAndUpdate(post, Blocks.AIR.defaultBlockState());
            check("blocking: breaking it removes the field", !MagnetZones.get(p.server).blocked(p.level(),
                    post.offset(2, 0, 0).getCenter(), p.getUUID()), "still blocked");
        });
        oldBlockerSteps();
        collectorSteps();
        magnetarSteps();
        xpSteps();
        hudSteps();
        otherMagnetSteps();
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
            set(p, s -> s.withFilters(row(of(Action.LEAVE, 0, "minecraft:sand"))));
        });
        onServer(5, p -> {
            drop(p, Items.SAND, 2, 5);
            check("instant: a filtered drop enters the world at once", onGround(p, Items.SAND) == 2, "ground " + onGround(p, Items.SAND));
            set(p, s -> s.withFilters(row(of(Action.VOID, 5, "minecraft:cobblestone"))));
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
            set(p, s -> s.withFilters(FilterList.MAGNET));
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
            p.level().setBlockAndUpdate(post, MagnetBlocks.ITEM_COLLECTOR.get().defaultBlockState());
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
            FoxKit.PREFS.saveThemeMode(io.github.watdafawx.foxui.GuiKitTheme.Mode.LIGHT);
        });
        onServer(5, p -> {
            reset(p);
            top.theillusivec4.curios.api.CuriosApi.getCuriosInventory(p).ifPresent(
                    inv -> inv.setEquippedCurio("charm", 0, new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get())));
            p.teleportTo(home.getX() + 0.5, home.getY(), home.getZ() + 80.5);
        });
        onServer(10, p -> MagnetNetwork.sendState(p, true, false));
        step(15, mc -> menu(mc).devPanel().devOpen(-1));
        hover("tip-1-instant", "magnet.instant");
        step(3, mc -> click(mc, "foxstweaks.magnet.no_delay"));
        onServer(2, p -> check("the no waiting tick reaches the server", MagnetHandler.findEquipped(p).get(FoxsTweaksComponents.MAGNET.get())
                .flags().noDelay(), "still off"));
        step(3, mc -> click(mc, "foxstweaks.magnet.no_delay"));
        onServer(2, p -> {
            set(p, s -> s.withFilters(row(of(Action.TAKE, 64, "minecraft:cobblestone"), of(Action.AE2, 0, "#c:ingots"))));
            MagnetNetwork.sendState(p, true, false);
        });
        step(10, mc -> menu(mc).devPanel().devOpen(0));
        hover("tip-2-take", "filter.do.take");
        hover("tip-3-void", "filter.do.void");
        step(3, mc -> {
            double[] at = menu(mc).devPanel().devEntry(0);
            TagBusCheck.mouseTo(mc, at[0], at[1]);
        });
        step(10, mc -> shot("tip-3b-entry"));
        step(3, mc -> menu(mc).devPanel().devOpen(-1));
        // Their label ends with what is chosen, which "" leaves out.
        hover("tip-4-rest", "filter.rest", "");
        hover("tip-5-full", "filter.full", "");
        hover("tip-7-zones", "magnet.zones");
        hover("tip-8-power", "magnet.power");
        step(3, mc -> {
            double[] at = menu(mc).devPanel().devFilter(0);
            TagBusCheck.mouseTo(mc, at[0], at[1]);
        });
        step(10, mc -> shot("tip-6-filter"));
        step(3, mc -> mc.setScreen(null));
    }

    /** Rests the cursor on the widget with that label, then takes a shot. */
    private static void hover(String shot, String labelKey, Object... args) {
        step(5, mc -> {
            var found = widget(mc, say(labelKey, args), args.length > 0);
            check(shot + ": button found", found.isPresent(), "none");
            found.ifPresent(b -> TagBusCheck.mouseTo(mc, b.getX() + Math.min(40, b.getWidth() * 0.6), b.getY() + b.getHeight() * 0.6));
        });
        step(10, mc -> shot(shot));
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
            shot("hud-menu-button");
            click(mc, "foxstweaks.magnet.hud.edit");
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
            set(p, s -> s.withFlags(s.flags().toggled(0)).withFilters(FilterList.MAGNET));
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
            collector(p).setFilters(star(of(Action.AE2, 0, "minecraft:amethyst_shard"), of(Action.TAKE, 0, "minecraft:brick").to(Dest.DOWN)));
            drop(p, Items.AMETHYST_SHARD, 2, -3);
            drop(p, Items.BRICK, 6, -3);
            check("Magnetar: ME and side rules", inNetwork(p, Items.AMETHYST_SHARD) == 13
                    && stored(p, Items.AMETHYST_SHARD) == 0 && stored(p, Items.BRICK) == 6 && inNetwork(p, Items.BRICK) == 0
                    && onGround(p, Items.BRICK) + onGround(p, Items.AMETHYST_SHARD) == 0, collector(p).filters().toString());
            var drops = net.minecraft.world.level.block.Block.getDrops(collector(p).getBlockState(), p.serverLevel(),
                    bin.above(), collector(p));
            check("Magnetar: drop retains link", drops.size() == 1 && GlobalPos.of(p.level().dimension(), wap)
                    .equals(drops.getFirst().get(FoxsTweaksComponents.MAGNET_LINK.get())), drops.toString());
            var drive = p.serverLevel().getCapability(Capabilities.ItemHandler.BLOCK, wap.below(2), null);
            check("Magnetar: remove storage cell", !drive.extractItem(0, 1, false).isEmpty(), "empty drive");
        });
        onServer(20, p -> {
            var toMe = FilterList.MAGNETAR.withRest(MagnetFilter.of(Action.AE2));
            collector(p).setFilters(toMe);
            drop(p, Items.BRICK, 5, -3);
            check("Magnetar: storage refused to mount", stored(p, Items.BRICK) == 11 && onGround(p, Items.BRICK) == 0
                    && inNetwork(p, Items.BRICK) == 0, "mounted " + stored(p, Items.BRICK));
            collector(p).setFilters(toMe.withChest(false));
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
            collector(p).setFilters(star(of(Action.VOID, 10, "minecraft:cobblestone"), of(Action.TAKE, 3, "minecraft:emerald"),
                    MagnetFilter.of(Action.TAKE, lucky), MagnetFilter.of(Action.TAKE, enchanted), of(Action.TAKE, 0, "#c:ingots/gold"))
                    .withRest(MagnetFilter.of(Action.LEAVE)));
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
            collector(p).setFilters(star(of(Action.VOID, 0, "minecraft:flint")));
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
            collector(p).setFilters(star(of(Action.TAKE, 0, "minecraft:stick").to(Dest.EAST), of(Action.TAKE, 0, "minecraft:feather").to(Dest.NORTH)));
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
            // As two entries for the same item became one filter with a second place to go.
            collector(p).setFilters(star(of(Action.TAKE, 0, "*").to(Dest.EAST).spilling(List.of(Dest.MOUNTED))));
            drop(p, Items.STRING, 4, -3);
        });
        onServer(10, p -> {
            var barrel = (net.minecraft.world.Container) p.level().getBlockEntity(bin.above().east());
            check("collector: what the first place cannot hold goes to the next", barrel.countItem(Items.STRING) == 64
                    && stored(p, Items.STRING) == 3, "barrel " + barrel.countItem(Items.STRING) + " chest " + stored(p, Items.STRING));
            barrel.clearContent();
            reset(p);
            p.getInventory().setItem(0, new ItemStack(Items.DIAMOND_PICKAXE));
            p.teleportTo(p.serverLevel(), bin.getX() + 0.5, bin.getY() + 1, bin.getZ() + 4.5, 180, 25);
        });
        onServer(20, p -> MagnetNetwork.openMagnetBlocker(p, bin.above()));
        step(15, mc -> {
            check("collector: its screen opens", mc.screen instanceof MagnetarScreen, "screen " + mc.screen);
            shot("magnet-10-collector");
            FoxKit.PREFS.saveThemeMode(io.github.watdafawx.foxui.GuiKitTheme.Mode.DARK);
        });
        step(10, mc -> {
            shot("magnet-10b-collector-dark");
            FoxKit.PREFS.saveThemeMode(io.github.watdafawx.foxui.GuiKitTheme.Mode.LIGHT);
        });
        step(5, mc -> {
            filters(mc).devPanel().devOpen(1);
            filters(mc).devPanel().clickInventory(0, false);
        });
        viewerDrag("magnet-10b-viewer", p -> collector(p).filters().filters().get(1).rules());
        step(10, mc -> shot("magnet-11-collector-filters"));
        onServer(2, p -> check("collector: a click in the inventory makes a filter that stores it", collector(p).filters().filters().size() == 2
                && collector(p).filters().filters().get(1).matches(new ItemStack(Items.DIAMOND_PICKAXE))
                && collector(p).filters().filters().get(1).action() == Action.TAKE, collector(p).filters().toString()));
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
                    int[] a = screen.ghostPanel().dropAreas().getLast();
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
                    int[] a = screen.ghostPanel().dropAreas().getLast();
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
            check("xp: a started point stays started when the fluid changes", XP.apply(p).points() == 130 && XP.apply(p).stored() == 129,
                    "points " + XP.apply(p).points() + ", whole " + XP.apply(p).stored());
            collector(p).setXp(XP.apply(p).settings().as(Optional.of(ResourceLocation.withDefaultNamespace("water"))));
            check("xp: a fluid outside the tag is refused", XP.apply(p).settings().fluid().isEmpty(), XP.apply(p).settings().toString());

            collector(p).setXp(XP.apply(p).settings().as(liquid));
            var saved = collector(p).saveCustomOnly(p.registryAccess());
            collector(p).loadCustomOnly(saved, p.registryAccess());
            check("xp: survives a reload", XP.apply(p).points() == 130 && XP.apply(p).stored() == 129 && XP.apply(p).settings().fluid().equals(liquid)
                    && XP.apply(p).settings().collects(), saved.toString());

            p.level().setBlockAndUpdate(bin.above().east(),
                    BuiltInRegistries.BLOCK.get(ResourceLocation.parse("pneumaticcraft:small_tank")).defaultBlockState());
            collector(p).setXp(XP.apply(p).settings().to(Optional.of(Dest.of(east))));
        });
        onServer(30, p -> {
            check("xp: pushed into the chosen side", tank(p, east) == 2595 && XP.apply(p).points() == 0,
                    tank(p, east) + " mB, points " + XP.apply(p).points());

            check("xp: a tank is not called missing", !XP.apply(p).stuck(), "stuck");
            // ME: a fluid cell in the drive of the test network.
            var drive = p.serverLevel().getCapability(Capabilities.ItemHandler.BLOCK, wap.below(2), null);
            var left = drive.insertItem(1, new ItemStack(ae("fluid_storage_cell_1k")), false);
            var stack = new ItemStack(MagnetBlocks.ITEM_COLLECTOR_ITEM.get());
            appeng.api.features.GridLinkables.get(stack.getItem()).link(stack, GlobalPos.of(p.level().dimension(), wap));
            collector(p).applyComponentsFromItemStack(stack);
            check("xp: fluid cell in the drive", left.isEmpty(), left.toString());
            collector(p).setXp(XP.apply(p).settings().to(Optional.of(Dest.ME)));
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
            collector(p).setXp(XP.apply(p).settings().as(liquid).to(Optional.of(Dest.UP)).voiding(false));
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
            collector(p).setFilters(star(of(Action.TAKE, 0, "minecraft:gold_ingot")).withRest(MagnetFilter.of(Action.LEAVE)));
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
            check("magnetar: the tooltip has the words people search for", tip.contains("Item collector") && tip.contains("demagnetizer"), tip);
            p.teleportTo(p.serverLevel(), bin.getX() + 0.5, bin.getY() + 1, bin.getZ() + 4.5, 180, 25);
        });
        onServer(10, p -> MagnetNetwork.openMagnetBlocker(p, bin.above()));
        step(25, mc -> {
            shot("magnet-14-magnetar");
            if (mc.screen instanceof MagnetarScreen screen)
                screen.devModes(true, false);
        });
        step(10, mc -> {
            shot("magnet-14b-magnetar-blocking");
            if (mc.screen instanceof MagnetarScreen screen) {
                screen.devModes(true, true);
            }
        });
        step(10, mc -> {
            shot("magnet-14c-magnetar-both");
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

    private static void field(ServerPlayer p, Function<MagnetBlocker, MagnetBlocker> change) {
        blocking(p).setArea(change.apply(blocking(p).area()));
    }

    /** The Magnetar at {@code post}, which only blocks. */
    private static ItemCollectorBlockEntity blocking(ServerPlayer p) {
        return (ItemCollectorBlockEntity) p.level().getBlockEntity(post);
    }

    private static MagnetBlocker serverArea(Minecraft mc) {
        return MagnetZones.get(mc.getSingleplayerServer()).blocker(GlobalPos.of(mc.level.dimension(), post));
    }

    /** What a world with a Magnet Blocker (removed in 1.173.0) holds: its id in the chunk and in items, its settings in the zones. */
    private static void oldBlockerSteps() {
        onServer(5, p -> {
            var ops = p.registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
            var saved = new net.minecraft.nbt.CompoundTag();
            saved.putString("Name", "foxstweaks:magnet_blocker");
            var lit = new net.minecraft.nbt.CompoundTag();
            lit.putString("lit", "true");
            saved.put("Properties", lit);
            var state = net.minecraft.world.level.block.state.BlockState.CODEC.parse(ops, saved).getOrThrow();
            check("old blocker: the block loads as a Magnetar", state.is(MagnetBlocks.ITEM_COLLECTOR.get()), state.toString());

            var item = new net.minecraft.nbt.CompoundTag();
            item.putString("id", "foxstweaks:magnet_blocker");
            item.putInt("count", 3);
            ItemStack stack = ItemStack.parseOptional(p.registryAccess(), item);
            check("old blocker: the item loads as a Magnetar", stack.is(MagnetBlocks.ITEM_COLLECTOR_ITEM.get()) && stack.getCount() == 3,
                    stack.toString());

            var entity = new net.minecraft.nbt.CompoundTag();
            entity.putString("id", "foxstweaks:magnet_blocker");
            var loaded = net.minecraft.world.level.block.entity.BlockEntity.loadStatic(post, state, entity, p.registryAccess());
            check("old blocker: its block entity loads", loaded instanceof ItemCollectorBlockEntity, String.valueOf(loaded));

            MagnetZones.get(p.server).put(MagnetBlocker.placed(GlobalPos.of(p.level().dimension(), post), false).owned(p.getUUID(), "Dev")
                    .area(new Vec3i(5, 3, 7), new Vec3i(1, 0, 0)));
            p.level().setBlock(post, state, 3);
        });
        onServer(5, p -> {
            MagnetBlocker area = blocking(p).area();
            check("old blocker: keeps its area and owner, and only blocks", area.size().equals(new Vec3i(5, 3, 7)) && area.magnets()
                    && !area.collects() && area.owner().equals(p.getUUID()) && !blocking(p).xp().settings().collects(), area.toString());
            p.level().setBlockAndUpdate(post, Blocks.AIR.defaultBlockState());
        });
    }

    static FilterList row(MagnetFilter... filters) {
        return MagnetRulesCheck.row(filters);
    }

    private static FilterList star(MagnetFilter... filters) {
        return FilterList.MAGNETAR.withFilters(List.of(filters));
    }

    static MagnetFilter of(Action action, int amount, String... typed) {
        return MagnetRulesCheck.of(action, amount, typed);
    }

    /** Take this and nothing else. */
    private static FilterList only(String... typed) {
        return row(of(Action.TAKE, 0, typed)).withRest(MagnetFilter.of(Action.LEAVE));
    }

    private static FilterList server(ServerPlayer p) {
        return MagnetHandler.findEquipped(p).get(FoxsTweaksComponents.MAGNET.get()).filters();
    }

    /** The filters with the mouse, as a player would: a slot opens, items go in and out, entries become tags, slots change places. */
    private static void inventorySteps() {
        onServer(2, p -> {
            p.getInventory().setItem(1, new ItemStack(Items.BONE, 5));
            set(p, s -> s.withFilters(FilterList.MAGNET));
            MagnetNetwork.sendState(p, true, false);
        });
        step(10, mc -> mouse(mc, menu(mc).devPanel().devFilter(3), menu(mc).devPanel().devFilter(3), 0));
        step(3, mc -> {
            check("filters: a click opens a slot, an empty one as the next filter", menu(mc).devPanel().devOpened() == 0, "opened " + menu(mc).devPanel().devOpened());
            shot("filters-new");
            mouse(mc, menu(mc).devPanel().devSlot(1), menu(mc).devPanel().devSlot(1), 0);
        });
        onServer(5, p -> check("filters: a click puts an item in, and it stays where it was", server(p).equals(row(of(Action.TAKE, 0, "minecraft:bone")))
                && p.getInventory().getItem(1).getCount() == 5 && p.inventoryMenu.getCarried().isEmpty(), server(p).toString()));
        step(2, mc -> {
            mouse(mc, menu(mc).devPanel().devFilter(0), menu(mc).devPanel().devFilter(0), 0);
            check("filters: a click on the open slot puts its panel away", menu(mc).devPanel().devOpened() < 0, "still open");
        });
        step(2, mc -> mouse(mc, menu(mc).devPanel().devFilter(1), menu(mc).devPanel().devFilter(1), 0));
        step(2, mc -> click(mc, "foxstweaks.filter.do.void"));
        step(2, mc -> mouse(mc, menu(mc).devPanel().devSlot(0), menu(mc).devPanel().devEntry(20), 0));
        onServer(5, p -> check("filters: an action chosen before the first entry is kept, and an item can be dragged onto the grid", server(p).equals(
                row(of(Action.TAKE, 0, "minecraft:bone"), of(Action.VOID, 0, "minecraft:cobblestone")))
                && p.getInventory().getItem(0).getCount() == 12, server(p).toString()));
        step(2, mc -> mouse(mc, menu(mc).devPanel().devEntry(0), menu(mc).devPanel().devEntry(0), 0));
        step(2, mc -> {
            menu(mc).devPanel().devNumber("64");
            shot("filters-void-keep");
            FoxKit.POPOVERS.click(mc.screen, 2, 2);
        });
        onServer(5, p -> check("filters: its action and amount", server(p).filters().get(1).equals(of(Action.VOID, 64, "minecraft:cobblestone")),
                server(p).toString()));
        step(2, mc -> {
            check("filters: Escape leads back to the row first", mc.screen.keyPressed(256, 0, 0) && mc.screen instanceof MagnetScreen
                    && menu(mc).devPanel().devOpened() < 0, "closed or still open");
            mouse(mc, menu(mc).devPanel().devFilter(1), menu(mc).devPanel().devFilter(0), 0);
        });
        onServer(5, p -> check("filters: dragged to the front it comes first", server(p).equals(
                row(of(Action.VOID, 64, "minecraft:cobblestone"), of(Action.TAKE, 0, "minecraft:bone"))), server(p).toString()));
        step(2, mc -> {
            check("filters: and dragging opened nothing", menu(mc).devPanel().devOpened() < 0, "opened");
            mouse(mc, menu(mc).devPanel().devFilter(0), menu(mc).devPanel().devFilter(0), 1);
        });
        step(10, mc -> shot("filters-paused"));
        onServer(2, p -> check("filters: a right click pauses it and keeps what is in it", server(p).filters().getFirst()
                .equals(of(Action.VOID, 64, "minecraft:cobblestone").paused(true)), server(p).toString()));
        step(2, mc -> menu(mc).devPanel().devOpen(0));
        step(2, mc -> click(mc, "foxstweaks.filter.pause"));
        onServer(2, p -> check("filters: the button on its page starts it again", !server(p).filters().getFirst().paused(), "paused"));
        step(2, mc -> {
            menu(mc).devPanel().devOpen(1);
            menu(mc).devPanel().devType("#minecraft:logs");
            menu(mc).devPanel().devType("@ae2");
            menu(mc).devPanel().devType("no_such_thing");
        });
        step(3, mc -> {
            shot("filters-typed");
            check("filters: a typed line that means nothing is refused", menu(mc).devPanel().devNotice().equals(say("filter.refused.invalid")),
                    menu(mc).devPanel().devNotice());
            menu(mc).devPanel().devType("#minecraft:logs");
            check("filters: one that is there already as well", menu(mc).devPanel().devNotice().equals(say("filter.refused.listed")),
                    menu(mc).devPanel().devNotice());
        });
        onServer(5, p -> check("filters: a tag and a mod beside the item", server(p).filters().get(1).equals(
                of(Action.TAKE, 0, "minecraft:bone", "#minecraft:logs", "@ae2")), server(p).toString()));
        entrySteps();
        step(2, mc -> menu(mc).devPanel().devOpen(-1));
        for (int i = 0; i < 2; i++) {
            step(2, mc -> clickStart(mc, say("filter.rest", "")));
            step(2, mc -> clickStart(mc, say("filter.full", "")));
        }
        step(2, mc -> click(mc, "foxstweaks.magnet.follow"));
        step(5, mc -> shot("filters-others"));
        onServer(5, p -> check("filters: two clicks each lead Others to Leave and No room to Void", server(p).rest().action() == Action.LEAVE
                && server(p).full() == FilterList.Full.VOID && !MagnetHandler.findEquipped(p).get(FoxsTweaksComponents.MAGNET.get()).flags().follow(),
                server(p).toString()));
        step(2, mc -> {
            clickStart(mc, say("filter.rest", ""));
            clickStart(mc, say("filter.full", ""));
            click(mc, "foxstweaks.magnet.follow");
        });
        onServer(5, p -> check("filters: and one more leads back to the start", server(p).rest().action() == Action.TAKE
                && server(p).full() == FilterList.Full.LEAVE, server(p).toString()));
        // Without an open filter: Shift makes a new one of it, dragged onto a slot it goes in there.
        step(2, mc -> {
            int before = menu(mc).devSettings().filters().filters().size();
            menu(mc).devPanel().clickInventory(0, false);
            check("filters: a plain click without an open filter only says how", menu(mc).devSettings().filters().filters().size() == before
                    && menu(mc).devPanel().devNotice().equals(say("filter.hint.row")), menu(mc).devPanel().devNotice());
            menu(mc).devPanel().clickInventory(0, true);
            check("filters: with Shift it goes into the first empty slot", menu(mc).devSettings().filters().filters().size() == before + 1
                    && menu(mc).devPanel().devOpened() < 0, menu(mc).devSettings().filters().toString());
            mouse(mc, menu(mc).devPanel().devSlot(1), menu(mc).devPanel().devFilter(before), 0);
            check("filters: and dragged onto a slot it goes in there", menu(mc).devSettings().filters().filters().getLast()
                    .equals(of(Action.TAKE, 0, "minecraft:cobblestone", "minecraft:bone")), menu(mc).devSettings().filters().toString());
            menu(mc).devPanel().devOpen(before);
            click(mc, "foxstweaks.filter.clear");
        });
        // A number half typed when the page is left.
        step(2, mc -> {
            menu(mc).devPanel().devOpen(0);
            mouse(mc, menu(mc).devPanel().devEntry(0), menu(mc).devPanel().devEntry(0), 0);
            menu(mc).devPanel().devHalf("77");
            menu(mc).devPanel().devOpen(-1);
        });
        onServer(5, p -> check("filters: a typed number is kept when the panel is closed", server(p).filters().getFirst().rules().getFirst().amount() == 77, server(p).toString()));
        step(2, mc -> {
            menu(mc).devPanel().devOpen(0);
            click(mc, "foxstweaks.filter.clear");
        });
        step(2, mc -> {
            check("filters: Clear leads back to the row", menu(mc).devPanel().devOpened() < 0, "still open");
            menu(mc).devPanel().devOpen(1);
            menu(mc).devPanel().clickInventory(0, false);
            menu(mc).devPanel().clickInventory(0, false);
            menu(mc).devPanel().devOpen(-1);
        });
        onServer(5, p -> check("filters: one cleared, and one that was emptied is gone", server(p).filters().size() == 1
                && server(p).filters().getFirst().rules().size() == 2, server(p).toString()));
        wheelSteps();
        // More than the grid shows: the wheel on the bar leads to the rest.
        onServer(2, p -> {
            set(p, s -> s.withFilters(row(full())));
            MagnetNetwork.sendState(p, true, false);
        });
        step(10, mc -> {
            menu(mc).devPanel().devOpen(0);
            double[] at = menu(mc).devPanel().devEntry(0), bar = menu(mc).devPanel().devBar();
            mc.screen.mouseScrolled(at[0], at[1], 0, -1);
            check("filters: the wheel over an entry does not scroll", menu(mc).devPanel().devScroll() == 0, "row " + menu(mc).devPanel().devScroll());
            for (int i = 0; i < 9; i++)
                mc.screen.mouseScrolled(bar[0], bar[1], 0, -1);
            check("filters: on the bar it scrolls to the last entries", menu(mc).devPanel().devScroll() == 2, "row " + menu(mc).devPanel().devScroll());
            mouse(mc, menu(mc).devPanel().devEntry(53), menu(mc).devPanel().devEntry(53), 1);
        });
        onServer(5, p -> check("filters: and a right click there takes out that one", server(p).filters().getFirst().rules()
                .equals(full().rules().subList(0, 53)), server(p).toString()));
        step(2, mc -> menu(mc).devPanel().devOpen(-1));
    }

    /** The number of an entry as the screen has it. */
    private static int number(Minecraft mc, int filter, int entry) {
        return menu(mc).devSettings().filters().filters().get(filter).rules().get(entry).amount();
    }

    /** The wheel over that place, sideways or not, as if the key for that step was held. */
    private static void wheel(Minecraft mc, double[] at, int by, int way, boolean sideways) {
        FilterPanel.devHold(by == 1 ? 0 : by);
        mc.screen.mouseScrolled(at[0], at[1], sideways ? way : 0, sideways ? 0 : way);
        FilterPanel.devHold(0);
    }

    /** The wheel sets numbers: over an entry, over a slot with one entry, and in the entry's menu; - and + take the same steps. */
    private static void wheelSteps() {
        onServer(2, p -> {
            set(p, s -> s.withFilters(row(MagnetRulesCheck.numbers(of(Action.TAKE, 0, "minecraft:bone", "minecraft:cobblestone"), 5, 0),
                    of(Action.VOID, 0, "minecraft:torch"), of(Action.LEAVE, 3, "minecraft:stick"))));
            MagnetNetwork.sendState(p, true, false);
        });
        step(10, mc -> {
            menu(mc).devPanel().devOpen(0);
            double[] bone = menu(mc).devPanel().devEntry(0);
            List<Integer> seen = new ArrayList<>();
            // Shift comes as a sideways wheel on some systems.
            for (int[] turn : new int[][] {{1, 1, 0}, {1, -1, 0}, {16, 1, 1}, {64, 1, 0}, {1, 1, 0}, {16, -1, 1}, {16, -1, 0}, {64, -1, 0}, {1, -1, 0}}) {
                wheel(mc, bone, turn[0], turn[1], turn[2] == 1);
                seen.add(number(mc, 0, 0));
            }
            check("wheel: steps of 1, and to the next 16 or 64, down to none", seen.equals(List.of(6, 5, 16, 64, 65, 64, 48, 0, 0)), seen.toString());
            check("wheel: only the entry under it", number(mc, 0, 1) == 0, "cobblestone " + number(mc, 0, 1));
            for (int i = 0; i < 3; i++)
                wheel(mc, bone, 64, 1, false);
            var was = menu(mc).devSettings().filters();
            wheel(mc, menu(mc).devPanel().devEntry(9), 1, 1, false);
            wheel(mc, menu(mc).devPanel().devFilter(0), 1, 1, false);
            wheel(mc, menu(mc).devPanel().devFilter(2), 1, 1, false);
            wheel(mc, menu(mc).devPanel().devFilter(5), 1, 1, false);
            check("wheel: nothing over an empty cell, an empty slot, one with two entries or a filter that leaves", menu(mc).devSettings().filters().equals(was),
                    menu(mc).devSettings().filters().toString());
            wheel(mc, menu(mc).devPanel().devFilter(1), 16, 1, true);
            check("wheel: over a slot with one entry it is that one's number", number(mc, 1, 0) == 16, number(mc, 1, 0) + "");
            TagBusCheck.mouseTo(mc, bone[0], bone[1]);
        });
        onServer(10, p -> check("wheel: the server has the numbers", server(p).equals(row(
                MagnetRulesCheck.numbers(of(Action.TAKE, 0, "minecraft:bone", "minecraft:cobblestone"), 192, 0), of(Action.VOID, 16, "minecraft:torch"),
                of(Action.LEAVE, 3, "minecraft:stick"))), server(p).toString()));
        step(5, mc -> {
            shot("wheel-entry");
            TagBusCheck.mouseTo(mc, 1, 1);
            mouse(mc, menu(mc).devPanel().devEntry(1), menu(mc).devPanel().devEntry(1), 0);
        });
        step(3, mc -> {
            double[][] at = menu(mc).devPanel().devStepper();
            List<Integer> seen = new ArrayList<>();
            for (int[] press : new int[][] {{1, 2}, {16, 2}, {64, 2}, {16, 0}, {1, 0}, {64, 0}}) {
                FilterPanel.devHold(press[0] == 1 ? 0 : press[0]);
                FoxKit.POPOVERS.click(mc.screen, at[press[1]][0], at[press[1]][1]);
                seen.add(number(mc, 0, 1));
            }
            FilterPanel.devHold(16);
            FoxKit.POPOVERS.open(mc.screen).mouseScrolled(at[1][0], at[1][1], 1, 0);
            seen.add(number(mc, 0, 1));
            FilterPanel.devHold(0);
            check("menu: - and + and the wheel take the same steps", seen.equals(List.of(1, 16, 64, 48, 47, 0, 16)), seen.toString());
            // Typed and not confirmed, then turned into its tag: both count.
            menu(mc).devPanel().devHalf("99");
            clickIn(mc, say("filter.all_of", "#c:cobblestones"));
        });
        onServer(5, p -> check("menu: a number typed last goes along when the entry becomes its tag", server(p).filters().getFirst().rules().get(1)
                .equals(Rule.of("minecraft:cobblestone").matching(Rule.By.TAG, "c:cobblestones").counted(99)), server(p).toString()));
        step(2, mc -> menu(mc).devPanel().devOpen(2));
        step(3, mc -> mouse(mc, menu(mc).devPanel().devEntry(0), menu(mc).devPanel().devEntry(0), 0));
        step(3, mc -> {
            shot("entry-menu-leave");
            check("menu: no number where nothing is counted", FoxKit.POPOVERS.open(mc.screen).childWidgets().stream()
                    .noneMatch(w -> w.getClass().getSimpleName().equals("Stepper")), "there is one");
            FoxKit.POPOVERS.click(mc.screen, 2, 2);
        });
    }

    private static List<Rule> entries(ServerPlayer p) {
        return server(p).filters().get(1).rules();
    }

    /** The menu of an entry: from the item to its tag and mod and back, with conditions for this one alone. The bone is the first of three. */
    private static void entrySteps() {
        Rule bone = Rule.of("minecraft:bone"), wanted = bone.enchanted(Rule.Tri.YES).worn(Rule.UNUSED).named("old");
        step(2, mc -> mouse(mc, menu(mc).devPanel().devEntry(0), menu(mc).devPanel().devEntry(0), 0));
        step(5, mc -> {
            shot("entry-menu");
            clickIn(mc, say("filter.conditions"));
        });
        step(2, mc -> clickIn(mc, say("filter.enchanted.0")));
        step(2, mc -> clickIn(mc, say("filter.durability.any")));
        step(2, mc -> {
            clickIn(mc, say("filter.name"));
            TagBusCheck.type(mc, "old");
        });
        step(5, mc -> {
            shot("entry-conditions");
            check("entries: typing a name closes nothing", FoxKit.POPOVERS.open(mc.screen) != null, "closed");
        });
        onServer(5, p -> check("entries: conditions are for this entry alone", entries(p).equals(List.of(wanted, Rule.parse("#minecraft:logs"), Rule.parse("@ae2"))),
                entries(p).toString()));
        step(2, mc -> clickIn(mc, say("filter.done")));
        step(2, mc -> clickIn(mc, say("filter.all_of", "#c:bones")));
        onServer(5, p -> check("entries: turned into its tag, conditions kept", entries(p).getFirst().equals(wanted.matching(Rule.By.TAG, "c:bones")),
                entries(p).toString()));
        step(2, mc -> {
            check("entries: a pick closes the menu", FoxKit.POPOVERS.open(mc.screen) == null, "open");
            mouse(mc, menu(mc).devPanel().devEntry(0), menu(mc).devPanel().devEntry(0), 0);
        });
        step(2, mc -> clickIn(mc, say("filter.all_of", "@minecraft")));
        onServer(5, p -> check("entries: and into its mod", entries(p).getFirst().equals(wanted.matching(Rule.By.MOD, "minecraft")), entries(p).toString()));
        step(2, mc -> mouse(mc, menu(mc).devPanel().devEntry(0), menu(mc).devPanel().devEntry(0), 0));
        step(2, mc -> clickIn(mc, say("filter.by.item")));
        onServer(5, p -> check("entries: and back into the item it was", entries(p).getFirst().equals(wanted), entries(p).toString()));
        step(2, mc -> mouse(mc, menu(mc).devPanel().devEntry(0), menu(mc).devPanel().devEntry(0), 0));
        step(2, mc -> clickIn(mc, say("filter.conditions")));
        step(2, mc -> clickIn(mc, say("filter.data.any")));
        onServer(5, p -> check("entries: exact data comes from the carried item", entries(p).getFirst().data().equals(
                Optional.of(new ItemStack(Items.BONE).getComponentsPatch())), entries(p).toString()));
        step(2, mc -> {
            FoxKit.POPOVERS.click(mc.screen, 2, 2);
            check("entries: a click beside it closes the menu only", FoxKit.POPOVERS.open(mc.screen) == null && menu(mc).devPanel().devOpened() == 1, "not so");
            mouse(mc, menu(mc).devPanel().devEntry(1), menu(mc).devPanel().devEntry(1), 0);
        });
        step(5, mc -> {
            shot("entry-menu-typed");
            clickIn(mc, say("filter.remove"));
        });
        onServer(5, p -> check("entries: Remove takes out that one", entries(p).size() == 2 && entries(p).get(1).equals(Rule.parse("@ae2")), entries(p).toString()));
    }

    /** Press at one place and let go at another. */
    private static void mouse(Minecraft mc, double[] from, double[] to, int button) {
        mc.screen.mouseClicked(from[0], from[1], button);
        mc.screen.mouseReleased(to[0], to[1], button);
    }

    private static final String PART = System.getProperty("foxstweaks.magnetPart", System.getenv("MAGNET_PART"));
    private static final boolean STAR = "star".equals(PART), GUI = STAR || "gui".equals(PART);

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
            farZones(p);
        });
        gallery();
        if (!STAR) {
            layoutSteps();
            onServer(5, p -> {
                reset(p);
                p.getInventory().add(new ItemStack(Items.COBBLESTONE, 12));
            });
            inventorySteps();
            step(2, mc -> mc.setScreen(null));
            hudSteps();
            tooltipShots();
            return;
        }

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

    /** Zones far away, more than the list shows at once. */
    private static void farZones(ServerPlayer p) {
        for (int i = 0; i < 7; i++)
            MagnetZones.get(p.server).add(MagnetZones.Zone.of(p.getUUID(), p.level().dimension(),
                    home.offset(30 + i * 1000, 0, -30000), home.offset(36 + i * 1000, 2, -29990), i % 2 == 0));
    }

    private static void noZones(ServerPlayer p) {
        var zones = MagnetZones.get(p.server);
        zones.visibleTo(p.getUUID()).forEach(z -> zones.remove(z, p.getUUID(), true));
    }

    /** Both screens as someone would have set them up, linked to a network: pictures named show-*, in the light and the dark look. */
    private static void gallery() {
        onServer(5, MagnetCheck::buildNetwork);
        onServer(80, p -> {
            before = MagnetHandler.findEquipped(p).get(FoxsTweaksComponents.MAGNET.get());
            MagnetHandler.findEquipped(p).set(FoxsTweaksComponents.MAGNET_LINK.get(), GlobalPos.of(p.level().dimension(), wap));
            set(p, s -> s.withRange(12).withFilters(row(of(Action.VOID, 64, "#c:cobblestones"),
                    MagnetRulesCheck.numbers(of(Action.AE2, 0, "#c:ingots", "#c:gems", "#c:raw_materials", "minecraft:redstone", "minecraft:coal"), 64, 0, 0, 256, 1500),
                    of(Action.TAKE, 32, "minecraft:torch"), of(Action.LEAVE, 0, "minecraft:rotten_flesh", "minecraft:poisonous_potato"),
                    of(Action.AE2, 0, "@ae2").paused(true)).withFull(FilterList.Full.AE2)));
            noZones(p);
            var zones = MagnetZones.get(p.server);
            zones.add(MagnetZones.Zone.of(p.getUUID(), p.level().dimension(), home.offset(8, -1, 8), home.offset(20, 5, 16), false).named("Mob farm"));
            zones.add(MagnetZones.Zone.of(p.getUUID(), p.level().dimension(), home.offset(-30, -1, 8), home.offset(-20, 5, 16), true).named("Altar"));
            zones.add(MagnetZones.Zone.of(p.getUUID(), p.level().dimension(), home.offset(30, -1, -40), home.offset(36, 5, -30), false));

            p.level().setBlockAndUpdate(bin.above().west(),
                    BuiltInRegistries.BLOCK.get(ResourceLocation.parse("pneumaticcraft:small_tank")).defaultBlockState());
            var held = new ItemStack(MagnetBlocks.ITEM_COLLECTOR_ITEM.get());
            appeng.api.features.GridLinkables.get(held.getItem()).link(held, GlobalPos.of(p.level().dimension(), wap));
            held.set(FoxsTweaksComponents.STORED_XP.get(), 1700);
            collector(p).applyComponentsFromItemStack(held);
            p.setExperienceLevels(12);
        });

        for (Look look : List.of(new Look("light", 1920, 1080, 4, false), new Look("dark", 1920, 1080, 4, true))) {
            String name = "show-" + look.name() + "-";
            onServer(5, p -> {
                p.teleportTo(p.serverLevel(), home.getX() + 0.5, home.getY(), home.getZ() + 0.5, -45, 12);
                MagnetNetwork.sendState(p, true, false);
            });
            look(look);
            if (STAR)
                galleryMagnetar(name);
            else
                galleryMagnet(name);
        }

        onServer(5, p -> {
            set(p, s -> before);
            noZones(p);
            farZones(p);
            p.level().setBlockAndUpdate(bin.above().west(), Blocks.AIR.defaultBlockState());
            collector(p).setFilters(FilterList.MAGNETAR);
            collector(p).setXp(dev.watdafawx.foxstweaks.magnet.CollectorXp.Settings.NONE);
            p.teleportTo(p.serverLevel(), home.getX() + 0.5, home.getY(), home.getZ() + 0.5, 0, 0);
            MagnetNetwork.sendState(p, true, false);
        });
        step(10, mc -> {
        });
    }

    private static void galleryMagnet(String name) {
        step(10, mc -> fits(name + "magnet-main"));
        step(2, mc -> menu(mc).devPanel().devOpen(1));
        step(5, mc -> fits(name + "magnet-filter"));
        entryShots(name + "magnet", mc -> menu(mc).devPanel());
        step(2, mc -> menu(mc).devSide(true));
        step(5, mc -> fits(name + "magnet-both-panels"));
        step(2, mc -> menu(mc).devPanel().devOpen(-1));
        step(5, mc -> fits(name + "magnet-zones"));
        step(2, mc -> {
            menu(mc).devSide(false);
            int[] w = menu(mc).devPanels().getFirst();
            FoxKit.POPOVERS.click(mc.screen, w[0] + 125, w[1] + 11);
        });
        step(5, mc -> {
            shot(name + "magnet-look-menu");
            FoxKit.POPOVERS.click(mc.screen, 2, 2);
        });
        step(3, mc -> TagBusCheck.mouseTo(mc, menu(mc).devPanel().devFilter(1)[0], menu(mc).devPanel().devFilter(1)[1]));
        step(10, mc -> shot(name + "magnet-filter-tooltip"));
        hover(name + "magnet-switch-tooltip", "magnet.instant");
        step(3, mc -> {
            TagBusCheck.mouseTo(mc, 1, 1);
            click(mc, "foxstweaks.magnet.hud.edit");
        });
        step(10, mc -> {
            shot(name + "magnet-hud-editor");
            mc.setScreen(null);
        });
    }

    /** What an entry of the open filter says, and its menu. */
    private static void entryShots(String name, Function<Minecraft, FilterPanel> panel) {
        step(3, mc -> TagBusCheck.mouseTo(mc, panel.apply(mc).devEntry(0)[0], panel.apply(mc).devEntry(0)[1]));
        step(10, mc -> {
            shot(name + "-entry-tooltip");
            TagBusCheck.mouseTo(mc, 1, 1);
            mouse(mc, panel.apply(mc).devEntry(0), panel.apply(mc).devEntry(0), 0);
        });
        step(5, mc -> {
            popoverFits(name + "-entry-menu");
            FoxKit.POPOVERS.click(mc.screen, 2, 2);
        });
    }

    private static void galleryMagnetar(String name) {
        onServer(5, p -> {
            p.teleportTo(p.serverLevel(), bin.getX() + 0.5, bin.getY() + 1, bin.getZ() + 5.5, 180, 20);
            collector(p).setFilters(star(MagnetRulesCheck.numbers(of(Action.TAKE, 0, "minecraft:diamond", "minecraft:emerald"), 1024, 0).to(Dest.EAST), of(Action.AE2, 0, "#c:ingots"),
                    of(Action.VOID, 256, "#c:cobblestones").to(Dest.MOUNTED), of(Action.LEAVE, 0, "@ae2"))
                    .withRest(MagnetFilter.of(Action.TAKE).to(Dest.DOWN)));
            collector(p).setXp(collector(p).xp().settings().collecting(true).as(Optional.of(ResourceLocation.parse("sophisticatedcore:xp_still")))
                    .to(Optional.of(Dest.WEST)));
            collector(p).xp().stored(1700);
        });
        onServer(20, p -> MagnetNetwork.openMagnetBlocker(p, bin.above()));
        step(20, mc -> fits(name + "magnetar-main"));
        step(2, mc -> filters(mc).devPanel().devOpen(0));
        step(5, mc -> fits(name + "magnetar-filter"));
        entryShots(name + "magnetar", mc -> filters(mc).devPanel());
        step(2, mc -> filters(mc).devSide(true));
        step(5, mc -> fits(name + "magnetar-both-panels"));
        step(2, mc -> filters(mc).devPanel().devOpen(-1));
        step(5, mc -> fits(name + "magnetar-outputs"));
        step(3, mc -> {
            var face = widget(mc, say("sides.right", say("item_collector.side.east")), false).orElseThrow();
            TagBusCheck.mouseTo(mc, face.getX() + 12, face.getY() + 12);
        });
        step(10, mc -> shot(name + "magnetar-output-tooltip"));
        step(2, mc -> {
            TagBusCheck.mouseTo(mc, 1, 1);
            mc.setScreen(null);
        });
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
            FoxKit.PREFS.saveThemeMode(io.github.watdafawx.foxui.GuiKitTheme.Mode.AUTO);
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

    private static MagnetFilter full() {
        return MagnetFilter.of(Action.TAKE).withRules(BuiltInRegistries.ITEM.stream().filter(i -> i != Items.AIR).limit(54)
                .map(i -> Rule.of(BuiltInRegistries.ITEM.getKey(i).toString())).toList());
    }

    /** One of each kind, for the looks: an item with an amount, a tag, a void one that keeps some, a paused mod, an old one, a full one. */
    private static List<MagnetFilter> kinds() {
        return List.of(MagnetRulesCheck.numbers(of(Action.TAKE, 0, "minecraft:cobblestone", "minecraft:diamond_pickaxe"), 256, 1), of(Action.AE2, 64, "#c:ingots"),
                of(Action.VOID, 100_000, "minecraft:rotten_flesh"),
                MagnetFilter.of(Action.LEAVE, Rule.parse("@minecraft").named("Keepsake").enchanted(Rule.Tri.YES)).paused(true),
                of(Action.AE2, 0, "minecraft:diamond", "minecraft:emerald", "minecraft:coal").still(true), full());
    }

    /** The magnet's window with every kind of filter open and with its zones, in every look. */
    private static void layoutSteps() {
        onServer(2, p -> {
            before = MagnetHandler.findEquipped(p).get(FoxsTweaksComponents.MAGNET.get());
            set(p, s -> s.withFilters(row(kinds().toArray(MagnetFilter[]::new)).withFull(FilterList.Full.VOID)));
            MagnetNetwork.sendState(p, true, false);
        });

        for (Look look : LOOKS) {
            String name = "gui-" + look.name();
            look(look);
            panelSteps(name, mc -> menu(mc).devPanel());
            step(2, mc -> menu(mc).devSide(true));
            step(4, mc -> fits(name + "-zones"));
            step(2, mc -> menu(mc).devOpenZone(0));
            step(4, mc -> fits(name + "-zone"));
            bothSteps(name);
        }

        look(LOOKS.getFirst());
        zoneSteps();
        // More than fit, as settings from before can make: a second page of them.
        onServer(2, p -> {
            var many = new ArrayList<>(kinds());
            for (int i = 0; i < 8; i++)
                many.add(of(Action.LEAVE, i, "minecraft:diamond", "minecraft:stick"));
            set(p, s -> s.withFilters(FilterList.MAGNET.withFilters(many)));
            MagnetNetwork.sendState(p, true, false);
        });
        step(10, mc -> menu(mc).devPanel().devOpen(-1));
        step(4, mc -> {
            fits("gui-pages-1");
            click(mc, "foxstweaks.filter.page.on");
        });
        step(4, mc -> {
            check("filters: the arrow leads to the next nine", menu(mc).devPanel().devPage() == 1, "page " + menu(mc).devPanel().devPage());
            fits("gui-pages-2");
            double[] at = menu(mc).devPanel().devFilter(0);
            mc.screen.mouseScrolled(at[0], at[1], 0, 1);
            check("filters: and the wheel back", menu(mc).devPanel().devPage() == 0, "page " + menu(mc).devPanel().devPage());
        });
        onServer(2, p -> {
            check("filters: looking through the pages changes nothing", server(p).filters().size() == 14, server(p).toString());
            set(p, s -> before);
            MagnetNetwork.sendState(p, true, false);
        });
        step(10, mc -> menu(mc).devPanel().devOpen(-1));
    }

    /** Both panels at once where there is room, else one in place of the other. The one at the right is open. */
    private static void bothSteps(String name) {
        step(2, mc -> {
            var window = (MagnetWindow) mc.screen;
            window.devPanel().devOpen(0);
            boolean room = mc.screen.width >= 430;
            check(name + ": a filter " + (room ? "opens beside the other panel" : "takes the other panel's place"), window.devSideOpen() == room
                    && window.devPanel().devOpened() == 0, "side " + window.devSideOpen() + ", filter " + window.devPanel().devOpened());
        });
        step(4, mc -> fits(name + "-both"));
        step(2, mc -> {
            var window = (MagnetWindow) mc.screen;
            window.devSide(true);
            check(name + ": and the other way round", window.devPanel().devOpened() == (mc.screen.width >= 430 ? 0 : -1), "filter " + window.devPanel().devOpened());
            window.devPanel().devOpen(-1);
            window.devSide(false);
        });
    }

    /** The window of either device with the six {@link #kinds}, the panel of each, and the menu of entries in the corners of the grid. */
    private static void panelSteps(String name, Function<Minecraft, FilterPanel> panel) {
        step(2, mc -> panel.apply(mc).devOpen(-1));
        step(4, mc -> fits(name + "-front"));
        for (int i = 0; i < 6; i++) {
            int index = i;
            step(2, mc -> panel.apply(mc).devOpen(index));
            step(4, mc -> fits(name + "-filter-" + (index + 1)));
        }
        // The last one is full, and has entries in every corner.
        for (int i = 0; i < 4; i++) {
            int corner = i;
            step(2, mc -> {
                double[] at = panel.apply(mc).devEntry(corner % 2 * 5 + corner / 2 * (panel.apply(mc).devRows() - 1) * 6);
                mouse(mc, at, at, 0);
            });
            step(4, mc -> popoverFits(name + "-menu-" + corner));
            step(2, mc -> clickIn(mc, say("filter.conditions")));
            step(4, mc -> {
                popoverFits(name + "-conditions-" + corner);
                FoxKit.POPOVERS.click(mc.screen, 2, 2);
            });
        }
        // A pickaxe: more tags than the menu shows at once.
        step(2, mc -> panel.apply(mc).devOpen(0));
        step(2, mc -> mouse(mc, panel.apply(mc).devEntry(1), panel.apply(mc).devEntry(1), 0));
        step(4, mc -> {
            popoverFits(name + "-menu-tags");
            FoxKit.POPOVERS.click(mc.screen, 2, 2);
            panel.apply(mc).devOpen(-1);
        });
    }

    private static FilterList filter;

    /** The same for the Magnetar and its outputs. */
    private static void collectorLayoutSteps() {
        onServer(2, p -> {
            filter = collector(p).filters();
            var kinds = new ArrayList<>(kinds());
            kinds.set(4, of(Action.TAKE, 0, "minecraft:diamond", "minecraft:emerald", "minecraft:coal").to(Dest.EAST));
            collector(p).setFilters(star(kinds.toArray(MagnetFilter[]::new)).withFull(FilterList.Full.VOID));
        });
        // The window reads them from the block, which the client only has at the end of the tick.
        onServer(3, p -> MagnetNetwork.openMagnetBlocker(p, bin.above()));

        for (Look look : LOOKS) {
            String name = "collector-" + look.name();
            look(look);
            panelSteps(name, mc -> filters(mc).devPanel());
            step(2, mc -> filters(mc).devSizes());
            step(4, mc -> {
                popoverFits(name + "-areas");
                FoxKit.POPOVERS.click(mc.screen, 2, 2);
                filters(mc).devSide(true);
            });
            step(4, mc -> {
                fits(name + "-outputs");
                clickStart(mc, say("magnetar.xp.fluid", ""));
            });
            step(4, mc -> {
                popoverFits(name + "-fluids");
                FoxKit.POPOVERS.click(mc.screen, 2, 2);
            });
            bothSteps(name);
        }

        look(LOOKS.getFirst());
        levelSteps();
        onServer(5, p -> {
            collector(p).setFilters(filter);
            var brim = new ItemStack(MagnetBlocks.ITEM_COLLECTOR_ITEM.get());
            brim.set(FoxsTweaksComponents.STORED_XP.get(), Integer.MAX_VALUE);
            collector(p).applyComponentsFromItemStack(brim);
        });
        step(20, mc -> {
            shot("collector-xp-full");
            check("magnetar: a full buffer says that XP is voided, tank or not", filters(mc).devXpState().equals("voiding"), filters(mc).devXpState());
        });
        areaSteps();
    }

    /** Store and Retrieve by their buttons. */
    private static void levelSteps() {
        int[] was = new int[1];
        onServer(5, p -> {
            p.setExperienceLevels(20);
            p.setExperiencePoints(0);
            was[0] = collector(p).xp().points();
        });
        step(5, mc -> click(mc, "foxstweaks.magnetar.xp.store"));
        onServer(10, p -> check("levels: the button stores one", p.experienceLevel == 19 && collector(p).xp().points() - was[0] == 57,
                p.experienceLevel + ", stored " + (collector(p).xp().points() - was[0])));
        step(5, mc -> {
            shot("collector-xp-stored");
            click(mc, "foxstweaks.magnetar.xp.retrieve");
        });
        onServer(10, p -> check("levels: and the other one gives it back", p.experienceLevel == 20 && collector(p).xp().points() == was[0],
                p.experienceLevel + ", stored " + (collector(p).xp().points() - was[0])));
        step(2, mc -> {
            filters(mc).devSide(true);
            click(mc, "foxstweaks.magnetar.xp.extra.void");
        });
        onServer(5, p -> check("levels: what happens to extra XP reaches the server", !collector(p).xp().settings().voids(), "still voids"));
        step(2, mc -> {
            click(mc, "foxstweaks.magnetar.xp.extra.keep");
            filters(mc).devSide(false);
        });
    }

    private static List<MagnetZones.Zone> near(ServerPlayer p) {
        return MagnetZones.get(p.server).visibleTo(p.getUUID()).stream()
                .filter(z -> z.min().closerThan(p.blockPosition(), 200)).toList();
    }

    /** Zones: made around the player, named, shaped in the world, for everyone, marked by corners, removed. */
    private static void zoneSteps() {
        step(2, mc -> {
            menu(mc).devSide(true);
            mc.player.setYRot(0);
            mc.player.setXRot(0);
        });
        hover("zone-around", "magnet.zone.around");
        step(5, mc -> {
            check("zones: the box shows while the button is pointed at", menu(mc).devPicked() != null, "nothing");
            click(mc, "foxstweaks.magnet.zone.around");
            TagBusCheck.mouseTo(mc, 1, 1);
        });
        onServer(5, p -> check("zones: around me", near(p).size() == 1 && near(p).getFirst().size().equals("17x17x17"), near(p).toString()));
        step(3, mc -> {
            check("zones: the list stays", menu(mc).devZone() == null, "a page");
            menu(mc).devOpenZone(0);
        });
        step(3, mc -> {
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
        // The same button in the list: the nearest zone is the first.
        step(3, mc -> menu(mc).devOpenZone(-1));
        step(3, mc -> click(mc, "foxstweaks.magnet.zone.everyone"));
        onServer(5, p -> check("zones: and in the list only me again", near(p).size() == 1 && !near(p).getFirst().everyone(), near(p).toString()));
        step(3, mc -> click(mc, "foxstweaks.magnet.zone.remove"));
        onServer(5, p -> check("zones: the bin removes it", near(p).isEmpty(), near(p).toString()));
        step(3, mc -> click(mc, "foxstweaks.magnet.zone.mark"));
        step(5, mc -> {
            check("zones: marking closes the menu", mc.screen == null, "screen " + mc.screen);
            MagnetBlockerPicker.corner(mc.player.blockPosition().offset(-3, -1, 6));
            MagnetBlockerPicker.corner(mc.player.blockPosition().offset(3, -1, 11));
        });
        step(5, mc -> {
            check("zones: the menu comes back with the list", mc.screen instanceof MagnetScreen m && m.devSideOpen() && m.devZone() == null,
                    "screen " + mc.screen);
            menu(mc).devOpenZone(0);
        });
        step(3, mc -> click(mc, "foxstweaks.magnet.zone.adjust"));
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

    /** The Magnetar's switches, numbers, ready-made areas, moving the window. */
    private static void areaSteps() {
        for (String key : List.of("magnetar.own", "magnetar.shape.box", "magnetar.shape.cylinder"))
            step(3, mc -> click(mc, "foxstweaks." + key));
        step(3, mc -> filters(mc).devSizes());
        step(3, mc -> {
            clickIn(mc, say("magnet_blocker.preset.small"));
            FoxKit.POPOVERS.click(mc.screen, 2, 2);
        });
        onServer(5, p -> check("magnetar: shape, size and the owner's magnet", collector(p).area().ownerPasses() && collector(p).area().shape() == MagnetBlocker.Shape.SPHERE
                && collector(p).area().size().equals(new Vec3i(7, 5, 7)), String.valueOf(collector(p).area())));
        for (String key : List.of("magnetar.shape.sphere", "magnetar.magnets", "magnet.power"))
            step(3, mc -> click(mc, "foxstweaks." + key));
        onServer(5, p -> {
            MagnetBlocker d = collector(p).area();
            check("magnetar: size, mode and power buttons reach the server", d != null && d.size().equals(new Vec3i(7, 5, 7)) && !d.enabled()
                    && !d.magnets() && d.ownerPasses(),
                    String.valueOf(d));
        });
        step(3, mc -> click(mc, "foxstweaks.magnet.power"));
        step(3, mc -> filters(mc).devSteppers());
        onServer(5, p -> {
            MagnetBlocker d = collector(p).area();
            check("magnetar: numbers step, type and clamp", d.enabled() && d.size().getX() == 8 && d.size().getY() == 11
                    && d.offset().getY() == 0, d.toString());
        });
        // Once through the redstone modes and back, a picture of each.
        for (int i = 0; i < 4; i++) {
            step(3, mc -> click(mc, "foxstweaks.magnetar.redstone." + filters(mc).devRedstoneMode()));
            step(6, mc -> shot("magnetar-redstone-" + filters(mc).devRedstoneMode()));
        }
        onServer(2, p -> check("magnetar: four clicks lead round the redstone modes", collector(p).area().redstone() == MagnetBlocker.Redstone.IGNORED,
                collector(p).area().redstone().toString()));
        step(3, mc -> filters(mc).devSizes());
        step(3, mc -> {
            clickIn(mc, say("magnet_blocker.preset.small"));
            FoxKit.POPOVERS.click(mc.screen, 2, 2);
        });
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
                mc.screen instanceof MagnetarScreen, "screen " + mc.screen));
        step(3, mc -> click(mc, "foxstweaks.magnetar.mark"));
        step(5, mc -> {
            check("magnetar: marking closes the window", mc.screen == null, "screen " + mc.screen);
            MagnetBlockerPicker.corner(bin.above().offset(-3, -1, -2));
            MagnetBlockerPicker.corner(bin.above().offset(5, -1, 4));
        });
        step(5, mc -> check("magnetar: the window comes back after marking",
                mc.screen instanceof MagnetarScreen, "screen " + mc.screen));
        sideSteps();
        if (PART != null) {
            step(2, mc -> filters(mc).devPanel().devOpen(0));
            viewerDrag("magnetar-viewer", p -> collector(p).filters().filters().getFirst().rules());
        }
        step(2, mc -> mc.setScreen(null));
    }

    /** The unfolded block: the middle faces the player, and clicks go through what a face can take. */
    private static void sideSteps() {
        MagnetFilter stone = of(Action.TAKE, 0, "minecraft:stone").to(Dest.MOUNTED), rest = MagnetFilter.of(Action.TAKE).to(Dest.MOUNTED);
        onServer(5, p -> {
            collector(p).setFilters(star(stone).withRest(rest));
            collector(p).setXp(dev.watdafawx.foxstweaks.magnet.CollectorXp.Settings.NONE.collecting(true));
        });
        onServer(3, p -> MagnetNetwork.openMagnetBlocker(p, bin.above()));
        step(2, mc -> mc.player.setYRot(180));
        step(5, mc -> {
            filters(mc).devSide(true);
            filters(mc).devPanel().devOpen(0);
            var front = widget(mc, say("sides.front", say("item_collector.side.south")), false);
            var east = widget(mc, say("sides.right", say("item_collector.side.east")), false);
            check("outputs: facing north, the middle is the south side and east is on the right", front.isPresent() && east.isPresent()
                    && east.get().getX() > front.get().getX() && east.get().getY() == front.get().getY(), front + " " + east);
        });

        String[] signs = {"1", "O", "XP", "1 O XP", ""};
        for (int i = 0; i < signs.length; i++) {
            int turn = i;
            step(3, mc -> {
                clickFace(mc, say("sides.right", say("item_collector.side.east")));
                check("outputs: click " + (turn + 1) + " on a face puts \"" + signs[turn] + "\" on it", filters(mc).devOn(Dest.EAST).equals(signs[turn]),
                        filters(mc).devOn(Dest.EAST));
            });
            step(3, mc -> shot("outputs-east-" + (turn + 1)));
            onServer(3, p -> {
                var f = collector(p).filters();
                var xp = collector(p).xp().settings();
                boolean first = turn == 0 || turn == 3, others = turn == 1 || turn == 3, points = turn == 2 || turn == 3;
                check("outputs: and the server has it, the others where they were (" + (turn + 1) + ")", f.filters().equals(List.of(first ? stone.to(Dest.EAST) : stone))
                        && f.rest().equals(others ? rest.to(Dest.EAST) : rest) && xp.to().equals(points ? Optional.of(Dest.EAST) : Optional.empty())
                        && xp.fluid().isPresent() == points, f + " " + xp);
            });
        }

        String[] network = {"1", "O", "1 O", ""};
        for (int i = 0; i < network.length; i++) {
            int turn = i;
            step(3, mc -> {
                clickFace(mc, say("outputs.ae2"));
                check("outputs: click " + (turn + 1) + " on AE2, which takes no XP", filters(mc).devOn(Dest.ME).equals(network[turn]), filters(mc).devOn(Dest.ME));
            });
            onServer(5, p -> check("outputs: and the server has that (" + (turn + 1) + ")",
                    collector(p).filters().filters().getFirst().action() == (turn == 0 || turn == 2 ? Action.AE2 : Action.TAKE)
                            && collector(p).filters().rest().action() == (turn == 1 || turn == 2 ? Action.AE2 : Action.TAKE), collector(p).filters().toString()));
        }

        // What is on a face leaves it when it is put on another.
        step(3, mc -> clickFace(mc, say("sides.right", say("item_collector.side.east"))));
        step(3, mc -> clickFace(mc, say("item_collector.side.down")));
        onServer(5, p -> {
            check("outputs: one filter has one face", collector(p).filters().filters().getFirst().equals(stone.to(Dest.DOWN)), collector(p).filters().toString());
            collector(p).setFilters(star(of(Action.TAKE, 0, "minecraft:stone")));
            MagnetNetwork.openMagnetBlocker(p, bin.above());
        });
        step(5, mc -> {
        });
    }

    private static void clickFace(Minecraft mc, String label) {
        var found = mc.screen.children().stream().filter(c -> c.getClass().getSimpleName().equals("Face")).map(c -> (net.minecraft.client.gui.components.AbstractWidget) c)
                .filter(w -> w.getMessage().getString().equals(label)).findFirst();
        check("face \"" + label + "\" is there", found.isPresent(), "none");
        found.ifPresent(b -> FoxKit.POPOVERS.click(mc.screen, b.getX() + 12, b.getY() + 12));
    }

    private static Optional<net.minecraft.client.gui.components.AbstractWidget> widget(Minecraft mc, String label, boolean starts) {
        return mc.screen.children().stream().filter(c -> c instanceof net.minecraft.client.gui.components.AbstractWidget w && w.active
                && (starts ? w.getMessage().getString().startsWith(label) : w.getMessage().getString().equals(label)))
                .map(c -> (net.minecraft.client.gui.components.AbstractWidget) c).findFirst();
    }

    /** Clicks the first widget whose label starts with that. */
    private static void clickStart(Minecraft mc, String label) {
        var found = widget(mc, label, true);
        check("button \"" + label + "...\" is there", found.isPresent(), "none");
        found.ifPresent(b -> FoxKit.POPOVERS.click(mc.screen, b.getX() + 5, b.getY() + 7));
    }

    private static void click(Minecraft mc, String key) {
        String label = net.minecraft.client.resources.language.I18n.get(key);
        var found = widget(mc, label, false);
        check("button \"" + label + "\" is there", found.isPresent(), "none");
        found.ifPresent(b -> FoxKit.POPOVERS.click(mc.screen, b.getX() + 5, b.getY() + 7));
    }

    /** Clicks a widget of the open popover whose name starts with that text, the way a player's click arrives. */
    private static void clickIn(Minecraft mc, String name) {
        var pop = FoxKit.POPOVERS.open(mc.screen);
        var found = pop == null ? Optional.<net.minecraft.client.gui.components.AbstractWidget>empty()
                : pop.childWidgets().stream().filter(w -> w.getMessage().getString().startsWith(name)).findFirst();
        check("popover: \"" + name + "\" is there", found.isPresent(), pop == null ? "no popover" : "none");
        found.ifPresent(w -> FoxKit.POPOVERS.click(mc.screen, w.getX() + 9, w.getY() + 9));
    }

    private static String say(String key, Object... args) {
        return net.minecraft.client.resources.language.I18n.get("foxstweaks." + key, args);
    }

    /** A shot of the open popover, and: it is on the screen, nothing in it overlaps or sticks out, all but plain text buttons explain themselves. */
    private static void popoverFits(String name) {
        var mc = Minecraft.getInstance();
        shot(name);
        var pop = FoxKit.POPOVERS.open(mc.screen);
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
            if (a.getTooltip() == null && !(a instanceof io.github.watdafawx.foxui.KitScrollbar) && a.getClass() != io.github.watdafawx.foxui.KitButton.class)
                wrong.add("no tooltip: " + a.getMessage().getString());
            for (var b : kids.subList(i + 1, kids.size()))
                if (a.getX() < b.getX() + b.getWidth() && b.getX() < a.getX() + a.getWidth() && a.getY() < b.getY() + b.getHeight()
                        && b.getY() < a.getY() + a.getHeight())
                    wrong.add("overlap: " + a.getMessage().getString() + " and " + b.getMessage().getString());
        }
        if (mc.screen instanceof MagnetWindow window)
            wrong.addAll(window.devCut().stream().map(s -> "label cut: " + s).toList());
        check(name + ": the popover fits", wrong.isEmpty(), String.join("; ", wrong));
    }

    private static MagnetarScreen filters(Minecraft mc) {
        return (MagnetarScreen) mc.screen;
    }

    /** A shot, and: every widget and slot area is inside one of the panels, on nothing else, and wide enough for its label. */
    private static void fits(String name) {
        var mc = Minecraft.getInstance();
        shot(name);
        var screen = mc.screen;
        var window = (MagnetWindow) screen;
        var panels = window.devPanels();
        var wrong = new ArrayList<String>();
        var areas = new ArrayList<int[]>();
        var names = new ArrayList<String>();

        if (panels.getFirst()[2] != 176)
            wrong.add("window " + panels.getFirst()[2] + " wide");
        wrong.addAll(window.devCut().stream().map(s -> "label cut: " + s).toList());
        if (raw(screen))
            wrong.add("a text without a translation");
        for (int i = 0; i < panels.size(); i++) {
            int[] w = panels.get(i);
            if (w[0] < 0 || w[1] < 0 || w[0] + w[2] > screen.width || w[1] + w[3] > screen.height)
                wrong.add("panel " + java.util.Arrays.toString(w) + " leaves the " + screen.width + "x" + screen.height + " screen");
            for (int[] b : panels.subList(i + 1, panels.size()))
                if (over(w, b))
                    wrong.add("panels overlap: " + java.util.Arrays.toString(w) + " and " + java.util.Arrays.toString(b));
        }

        for (var child : screen.children())
            if (child instanceof net.minecraft.client.gui.components.AbstractWidget a && a.visible) {
                areas.add(new int[] {a.getX(), a.getY(), a.getWidth(), a.getHeight()});
                String label = a.getMessage().getString();
                names.add(label.strip());
                // A face of the net writes its tooltip once it is pointed at.
                if ((a instanceof net.minecraft.client.gui.components.AbstractButton || a instanceof io.github.watdafawx.foxui.KitSlider)
                        && a.getTooltip() == null && !a.getClass().getSimpleName().equals("Face"))
                    wrong.add("no tooltip: " + label);
                if (a.getClass() == io.github.watdafawx.foxui.KitButton.class && mc.font.width(label) > a.getWidth() - 6)
                    wrong.add("label cut: " + label.strip() + " " + mc.font.width(label) + " in " + (a.getWidth() - 6));
            }

        for (int[] area : window.devPanel().devAreas()) {
            areas.add(area);
            names.add("slots");
        }

        for (int i = 0; i < areas.size(); i++) {
            int[] a = areas.get(i);
            if (panels.stream().noneMatch(w -> a[0] >= w[0] + 5 && a[1] >= w[1] + 3 && a[0] + a[2] <= w[0] + w[2] - 5 && a[1] + a[3] <= w[1] + w[3] - 5))
                wrong.add("in no panel: " + names.get(i) + " " + java.util.Arrays.toString(a));
            for (int j = i + 1; j < areas.size(); j++)
                if (over(a, areas.get(j)))
                    wrong.add("overlap: " + names.get(i) + " and " + names.get(j));
        }

        check(name + ": everything fits its panel (" + panels.size() + ")", wrong.isEmpty(), String.join("; ", wrong) + " panels "
                + panels.stream().map(java.util.Arrays::toString).toList());
    }

    private static boolean over(int[] a, int[] b) {
        return a[0] < b[0] + b[2] && b[0] < a[0] + a[2] && a[1] < b[1] + b[3] && b[1] < a[1] + a[3];
    }

    /** A key shown instead of its text. */
    private static boolean raw(net.minecraft.client.gui.screens.Screen screen) {
        return screen.children().stream().filter(c -> c instanceof net.minecraft.client.gui.components.AbstractWidget)
                .anyMatch(c -> ((net.minecraft.client.gui.components.AbstractWidget) c).getMessage().getString().contains("foxstweaks."));
    }

    private static MagnetScreen menu(Minecraft mc) {
        if (!(mc.screen instanceof MagnetScreen s))
            throw new IllegalStateException("magnet menu not open: " + mc.screen);
        return s;
    }

    static void set(ServerPlayer p, Function<MagnetSettings, MagnetSettings> change) {
        ItemStack magnet = MagnetHandler.findEquipped(p);
        magnet.set(FoxsTweaksComponents.MAGNET.get(),
                change.apply(magnet.getOrDefault(FoxsTweaksComponents.MAGNET.get(), MagnetSettings.DEFAULT)));
    }

    static void reset(ServerPlayer p) {
        p.getInventory().clearContent();
        p.serverLevel().getEntitiesOfClass(ItemEntity.class, new AABB(home).inflate(40)).forEach(ItemEntity::discard);
    }

    static void fill(ServerPlayer p) {
        for (int i = 0; i < 36; i++)
            p.getInventory().items.set(i, new ItemStack(Items.BEDROCK, 64));
        p.getInventory().offhand.set(0, new ItemStack(Items.BEDROCK, 64));
    }

    /** A drop {@code distance} blocks east of the start, with the usual half-second delay. */
    static void drop(ServerPlayer p, Item item, int count, int distance) {
        ItemEntity entity = new ItemEntity(p.level(), home.getX() + 0.5 + distance, home.getY() + 0.3, home.getZ() + 0.5,
                new ItemStack(item, count), 0, 0, 0);
        entity.setDefaultPickUpDelay();
        p.level().addFreshEntity(entity);
    }

    /** Like {@link #drop}, but thrown by the player a moment ago. */
    static void thrown(ServerPlayer p, Item item, int count, int distance) {
        ItemEntity entity = new ItemEntity(p.level(), home.getX() + 0.5 + distance, home.getY() + 0.3, home.getZ() + 0.5,
                new ItemStack(item, count), 0, 0, 0);
        entity.setThrower(p);
        entity.setPickUpDelay(40);
        p.level().addFreshEntity(entity);
    }

    private static List<ItemEntity> entities(ServerPlayer p, Item item) {
        return p.serverLevel().getEntitiesOfClass(ItemEntity.class, new AABB(home).inflate(40), e -> e.getItem().is(item));
    }

    static int onGround(ServerPlayer p, Item item) {
        return entities(p, item).stream().mapToInt(e -> e.getItem().getCount()).sum();
    }

    static int count(ServerPlayer p, Item item) {
        return p.getInventory().countItem(item);
    }

    static Item ae(String path) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("ae2", path));
    }

    /** Creative cell, a drive with an item cell and a wireless access point: the smallest network there is. */
    static void buildNetwork(ServerPlayer p) {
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

    static long inNetwork(ServerPlayer p, Item item) {
        var grid = ((appeng.api.implementations.blockentities.IWirelessAccessPoint) p.level().getBlockEntity(wap)).getGrid();
        return grid.getStorageService().getInventory().getAvailableStacks().get(appeng.api.stacks.AEItemKey.of(item));
    }

    static void shot(String name) {
        var mc = Minecraft.getInstance();
        tooltips(name);
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), msg -> {
        });
    }

    static void info(String line) {
        REPORT.add("INFO " + line);
    }

    static void check(String name, boolean ok, String why) {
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
