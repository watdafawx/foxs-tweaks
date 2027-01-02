package dev.watdafawx.foxstweaks.dev;

import static dev.watdafawx.foxstweaks.dev.MagnetWorld.*;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.FoxsTweaksItems;
import dev.watdafawx.foxstweaks.magnet.CollectorXp;
import dev.watdafawx.foxstweaks.magnet.FilterList;
import dev.watdafawx.foxstweaks.magnet.ItemCollectorBlockEntity;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocker;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocks;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Action;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Dest;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter;
import dev.watdafawx.foxstweaks.magnet.MagnetHandler;
import dev.watdafawx.foxstweaks.magnet.MagnetMenu;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import dev.watdafawx.foxstweaks.magnet.MagnetSettings;
import dev.watdafawx.foxstweaks.magnet.MagnetZones;
import dev.watdafawx.foxstweaks.magnet.Rule;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.payload.AdvancedOpenScreenPayload;

/**
 * Dev-only headless check of what the item magnet and the Magnetar do ({@code magnet/*}): {@code runMagnetCheck}. Items are dropped around a
 * survival player with the magnet in the charm slot, and other mods' magnets are tried against the field. It runs with the mods of
 * {@code run-magnet/mods}, without the two that need a window. What filters decide is in {@link MagnetRulesCheck}, the screens and
 * what is drawn in {@code client/dev/Magnet*Check}. Writes {@code run-magnet-server/foxstweaks-magnet-check.txt}.
 */
public final class MagnetCheck {
    private static final ServerSteps STEPS = new ServerSteps(MagnetWorld.REPORT, "foxstweaks-magnet-check.txt");
    /** Server ticks timed since {@code timed} was set to 0, for the first ten of them. */
    private static int timed = 10;
    private static long tickStart, spent;
    private static final long[][] TIMES = new long[4][5];
    private static int tickOf;
    private static final Function<ServerPlayer, CollectorXp> XP = p -> collector(p).xp();

    private MagnetCheck() {
    }

    private static void onServer(int ticks, Consumer<ServerPlayer> action) {
        STEPS.then(ticks, action);
    }

    public static void install() {
        onServer(1, MagnetWorld::begin);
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
        onServer(5, MagnetWorld::buildNetwork);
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
        if (ModList.get().isLoaded("aeinfinitybooster"))
            boosterSteps();
        menuSteps();
        onServer(5, p -> {
            var zones = MagnetZones.get(p.server);
            zones.visibleTo(p.getUUID()).forEach(z -> zones.remove(z, p.getUUID(), false));
            reset(p);
            p.teleportTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5);
            p.getInventory().clearContent();
            wear(p, new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get()));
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
        STEPS.start();
    }

    /** What a client would open from what the server sent it. */
    private static List<MagnetMenu> opened(ServerPlayer p) {
        return STEPS.told(AdvancedOpenScreenPayload.class).stream().map(open -> (MagnetMenu) open.menuType().create(open.windowId(), p.getInventory(),
                new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(open.additionalData()), p.registryAccess(), ConnectionType.NEOFORGE))).toList();
    }

    /** The key's way to the menu, whose slots are the inventory's but for the magnet itself, and a zone sent back from it. */
    private static void menuSteps() {
        onServer(5, p -> opened(p));
        STEPS.send(10, () -> new MagnetNetwork.Key(true));
        onServer(2, p -> {
            var told = opened(p);
            check("menu: Shift + key opens it with the settings", told.size() == 1 && p.containerMenu instanceof MagnetMenu && !told.getFirst().magnet.held()
                    && told.getFirst().magnet.settings().equals(MagnetHandler.findEquipped(p).get(FoxsTweaksComponents.MAGNET.get())), told.toString());
        });
        onServer(2, p -> {
            int hand = p.getInventory().selected, hotbar = 27 + hand, other = (hand + 1) % 9;
            ItemStack was = p.getMainHandItem().copy(), next = p.getInventory().getItem(other).copy();
            p.getInventory().setItem(hand, new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get()));
            p.getInventory().setItem(other, new ItemStack(Items.STICK, 3));
            MagnetNetwork.sendState(p, true, true);
            var menu = p.containerMenu;
            menu.clicked(hotbar, 0, ClickType.PICKUP, p);
            menu.clicked(hotbar, 1, ClickType.THROW, p);
            menu.clicked(hotbar, other, ClickType.SWAP, p);
            menu.clicked(27 + other, hand, ClickType.SWAP, p);
            check("menu: the magnet in hand cannot be taken out of it", p.getMainHandItem().is(FoxsTweaksItems.ITEM_MAGNET.get()) && menu.getCarried().isEmpty()
                    && p.getInventory().getItem(other).getCount() == 3 && opened(p).getLast().magnet.held(), p.getMainHandItem() + ", on the mouse " + menu.getCarried());
            menu.clicked(27 + other, 0, ClickType.QUICK_MOVE, p);
            check("menu: Shift moves nothing", p.getInventory().getItem(other).getCount() == 3, p.getInventory().getItem(other).toString());
            menu.clicked(27 + other, 0, ClickType.PICKUP, p);
            check("menu: any other item can be picked up", menu.getCarried().is(Items.STICK), menu.getCarried().toString());
            p.closeContainer();
            check("menu: closing puts it back", p.getInventory().countItem(Items.STICK) >= 3 && p.containerMenu == p.inventoryMenu, p.containerMenu.toString());
            p.getInventory().clearOrCountMatchingItems(s -> s.is(Items.STICK), -1, p.inventoryMenu.getCraftSlots());
            p.getInventory().setItem(hand, was);
            p.getInventory().setItem(other, next);
            MagnetNetwork.sendState(p, true, true);
            check("menu: it stays while there is a magnet to set", p.containerMenu.stillValid(p), "invalid");
            p.closeContainer();
            STEPS.told(MagnetNetwork.State.class);
        });
        STEPS.send(2, () -> new MagnetNetwork.EditZone(false, false, new MagnetZones.Zone(new java.util.UUID(1, 1), net.minecraft.world.level.Level.OVERWORLD,
                home.offset(10, 0, 0), home.offset(14, 2, 4), false, "Farm", 0)));
        onServer(2, p -> {
            var zones = MagnetZones.get(p.server).visibleTo(p.getUUID());
            var told = STEPS.told(MagnetNetwork.State.class);
            check("menu: a new zone belongs to who sent it, and comes back", zones.size() == 1 && zones.getFirst().owner().equals(p.getUUID())
                    && zones.getFirst().name().equals("Farm") && told.size() == 1 && told.getFirst().zones().equals(zones),
                    zones + " " + told);
            var data = MagnetZones.get(p.server);
            var first = zones.getFirst();
            data.add(MagnetZones.Zone.of(p.getUUID(), p.level().dimension(), first.min(), first.max(), false));
            // A change is the zone taken out and put back: its number has to come with it.
            data.remove(first, p.getUUID(), false);
            data.add(first.forEveryone(true));
            var numbers = data.visibleTo(p.getUUID()).stream().map(z -> z.number() + (z.everyone() ? "!" : "")).sorted().toList();
            check("zones: numbered, and a changed one keeps its number", first.number() == 1 && numbers.equals(List.of("1!", "2")), numbers.toString());
            data.visibleTo(p.getUUID()).forEach(z -> data.remove(z, p.getUUID(), false));
        });
    }

    private static int hud = MagnetNetwork.HUD_HIDDEN;

    /** What the HUD icon is told to show. That it shows it is in {@code MagnetUiCheck}. */
    private static void hud(int ticks, String name, int state) {
        onServer(ticks, p -> {
            STEPS.told(MagnetNetwork.Hud.class).forEach(h -> hud = h.state());
            check("hud: " + name, hud == state, "state " + hud);
        });
    }

    private static void hudSteps() {
        onServer(5, p -> {
            reset(p);
            p.teleportTo(p.serverLevel(), home.getX() + 0.5, home.getY(), home.getZ() - 19.5, -90, 10);
            wear(p, new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get()));
        });
        hud(30, "on", MagnetNetwork.HUD_ON);
        for (int i = 0; i < 5; i++)
            onServer(8, p -> {
                ItemEntity item = new ItemEntity(p.level(), p.getX() + 7, p.getY() + 0.3, p.getZ(), new ItemStack(Items.IRON_NUGGET), 0, 0, 0);
                item.setDefaultPickUpDelay();
                p.level().addFreshEntity(item);
            });
        hud(8, "pulling", MagnetNetwork.HUD_WORKING);
        hud(80, "on again", MagnetNetwork.HUD_ON);
        onServer(2, p -> set(p, s -> s.withFlags(s.flags().toggled(MagnetSettings.Flags.ENABLED))));
        hud(10, "off", MagnetNetwork.HUD_OFF);
        onServer(2, p -> {
            set(p, s -> s.withFlags(s.flags().toggled(MagnetSettings.Flags.ENABLED).toggled(4)));
            p.setShiftKeyDown(true);
        });
        hud(10, "sneak", MagnetNetwork.HUD_SNEAK);
        onServer(2, p -> {
            p.setShiftKeyDown(false);
            MagnetZones.get(p.server).add(MagnetZones.Zone.of(p.getUUID(), p.level().dimension(),
                    p.blockPosition().offset(-3, -3, -3), p.blockPosition().offset(3, 3, 3), false));
        });
        hud(10, "blocked", MagnetNetwork.HUD_BLOCKED);
        onServer(2, p -> {
            var zones = MagnetZones.get(p.server);
            zones.visibleTo(p.getUUID()).forEach(z -> zones.remove(z, p.getUUID(), false));
            wear(p, ItemStack.EMPTY);
        });
        hud(10, "hidden", MagnetNetwork.HUD_HIDDEN);
    }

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
                info("instant, 2000 drops, " + (way < 2 ? "room for all" : "full inventory") + ", "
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
        });
        onServer(5, p -> {
            p.level().setBlockAndUpdate(bin.above(), Blocks.AIR.defaultBlockState());
            check("magnetar: breaking it removes the field",
                    !MagnetZones.get(p.server).blocked(p.level(), bin.above().getCenter(), p.getUUID()), "still blocked");
        });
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
            info("clumps: " + net.neoforged.fml.ModList.get().isLoaded("clumps"));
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
            info("xp: 4 orbs lie as " + orbs(p).size() + " entities");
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
}
