package dev.watdafawx.foxstweaks.client.dev;

import static dev.watdafawx.foxstweaks.client.dev.MagnetUi.*;
import static dev.watdafawx.foxstweaks.dev.MagnetWorld.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.client.MagnetBlockerPicker;
import dev.watdafawx.foxstweaks.client.MagnetarScreen;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.magnet.CollectorXp;
import dev.watdafawx.foxstweaks.magnet.FilterList;
import dev.watdafawx.foxstweaks.magnet.ItemCollectorBlockEntity;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocker;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocks;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Action;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Dest;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter;
import dev.watdafawx.foxstweaks.magnet.MagnetHeadBlockEntity;
import dev.watdafawx.foxstweaks.magnet.MagnetMenu;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.capabilities.Capabilities;

/**
 * Dev-only check of the Magnetar's window, {@code runMagnetarUiCheck} on rig: filters, Outputs, levels, area and shaping it, in every look,
 * and what only a client can tell about the block: its field, the magnet that turns, the tank as tooltips see it.
 */
final class MagnetarUiCheck {
    private static FilterList filter;

    private MagnetarUiCheck() {
    }

    static void steps() {
        gallery(MagnetarUiCheck::galleryMagnetar);
        step(2, mc -> mc.player.closeContainer());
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
        clientSteps();
        worldSteps();
    }

    /** What only a client has: a click in the inventory below the filters, and the buffer as tooltips and pipes' screens ask for it there. */
    private static void clientSteps() {
        onServer(5, p -> {
            p.getInventory().setItem(0, new ItemStack(Items.DIAMOND_PICKAXE));
            collector(p).setFilters(star(of(Action.TAKE, 0, "minecraft:stone")));
            collector(p).setXp(CollectorXp.Settings.NONE);
            collector(p).xp().stored(107_000_000);
        });
        onServer(5, p -> MagnetNetwork.openMagnetBlocker(p, bin.above()));
        step(15, mc -> {
            check("collector: its screen opens, a container with the player's 36 slots", mc.screen instanceof MagnetarScreen
                    && mc.screen instanceof AbstractContainerScreen<?> s && s.getMenu() instanceof MagnetMenu && s.getMenu().slots.size() == 36, "screen " + mc.screen);
            filters(mc).devPanel().devOpen(1);
            filters(mc).devShift(0);
        });
        onServer(12, p -> check("collector: a click in the inventory makes a filter that stores it", collector(p).filters().filters().size() == 2
                && collector(p).filters().filters().get(1).matches(new ItemStack(Items.DIAMOND_PICKAXE))
                && collector(p).filters().filters().get(1).action() == Action.TAKE, collector(p).filters().toString()));
        step(2, mc -> TagBusCheck.mouseTo(mc, filters(mc).devPanel().devSlot(0)[0], filters(mc).devPanel().devSlot(0)[1]));
        step(5, mc -> mc.screen.keyPressed(mc.options.keyHotbarSlots[7].getKey().getValue(), 0, 0));
        onServer(5, p -> check("collector: a number key moves the item under the mouse", p.containerMenu instanceof MagnetMenu
                && p.getInventory().getItem(7).is(Items.DIAMOND_PICKAXE) && p.getInventory().getItem(0).isEmpty(), p.getInventory().getItem(7).toString()));
        step(2, mc -> mouse(mc, filters(mc).devPanel().devSlot(7), filters(mc).devPanel().devSlot(7), 0));
        step(7, mc -> {
            int[] w = filters(mc).panels().getFirst();
            mc.screen.mouseClicked(w[0] + 100, w[1] + 4, 0);
            mc.screen.mouseDragged(w[0] + 60, w[1] + 4, 0, -40, 0);
            mc.screen.mouseReleased(1, mc.screen.height - 2, 0);
            check("collector: dragging the window throws nothing out", held(mc).equals("minecraft:diamond_pickaxe"), held(mc));
            mouse(mc, new double[] {w[0] + 60, w[1] + 4}, new double[] {w[0] + 60, w[1] + 4}, 1);
            mouse(mc, filters(mc).devPanel().devSlot(7), filters(mc).devPanel().devSlot(7), 0);
        });
        step(25, mc -> {
            var c = (ItemCollectorBlockEntity) mc.level.getBlockEntity(bin.above());
            var seen = mc.level.getCapability(Capabilities.FluidHandler.BLOCK, bin.above(), Direction.UP);
            check("tank: the client sees the same amount", c.xp().points() == 107_000_000 && seen.getFluidInTank(0).getAmount() == 107_000_000L * CollectorXp.rate(c.xp().fluid()), c.xp().points() + " " + seen.getFluidInTank(0));
            mc.player.closeContainer();
        });
    }

    /** The field and the magnet on top, drawn in the world. */
    private static void worldSteps() {
        onServer(5, p -> {
            reset(p);
            post = home.offset(6, 0, 0);
            p.level().setBlockAndUpdate(post, MagnetBlocks.ITEM_COLLECTOR.get().defaultBlockState());
            field(p, d -> new MagnetBlocker(d.at(), p.getUUID(), "Dev", new Vec3i(11, 5, 9), new Vec3i(1, 2, 0), MagnetBlocker.Shape.BOX, true, MagnetBlocker.Redstone.LOW, false, false, true,
                    false));
            drop(p, Items.DIAMOND, 1, 8);
            drop(p, Items.APPLE, 1, 9);
        });
        step(5, mc -> {
            dev.watdafawx.foxstweaks.client.MagnetClient.devPin(serverArea(mc));
            mc.options.hideGui = true;
        });
        onServer(5, p -> {
            p.getAbilities().mayfly = true;
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            p.teleportTo(p.serverLevel(), home.getX() - 4.0, home.getY() + 4.0, home.getZ() + 11.0, -132, 20);
        });
        step(30, mc -> shot("world-field"));
        onServer(5, p -> p.teleportTo(p.serverLevel(), post.getX() + 0.5, post.getY() + 0.0, post.getZ() - 1.6, 0, 26));
        step(40, mc -> {
            var head = (MagnetHeadBlockEntity) mc.level.getBlockEntity(post);
            float off = head == null ? 999 : Math.abs(Mth.wrapDegrees(head.yaw - head.yawTowards(mc.player.getEyePosition())));
            check("blocking: the magnet turns to the player", off < 8, "off by " + off);
        });
        onServer(5, p -> {
            field(p, d -> d.shaped(MagnetBlocker.Shape.SPHERE).area(new Vec3i(11, 11, 11), Vec3i.ZERO));
            p.teleportTo(p.serverLevel(), home.getX() - 6.0, home.getY() + 6.0, home.getZ() + 12.0, -131, 22);
        });
        step(5, mc -> dev.watdafawx.foxstweaks.client.MagnetClient.devPin(serverArea(mc)));
        step(30, mc -> shot("world-sphere"));
        onServer(2, p -> {
            BlockPos side = bin.offset(0, 0, -2);
            p.level().setBlockAndUpdate(side, Blocks.CHEST.defaultBlockState());
            p.level().setBlockAndUpdate(side.east(), MagnetBlocks.ITEM_COLLECTOR.get().defaultBlockState()
                    .setValue(dev.watdafawx.foxstweaks.magnet.ItemCollectorBlock.FACING, Direction.WEST));
            p.teleportTo(p.serverLevel(), bin.getX() - 1.5, bin.getY() + 1.0, bin.getZ() + 2.0, -135, 30);
        });
        step(45, mc -> {
            shot("world-block");
            mc.options.hideGui = false;
        });
    }
    private static void galleryMagnetar(String name) {
        onServer(5, p -> {
            p.teleportTo(p.serverLevel(), bin.getX() + 0.5, bin.getY() + 1, bin.getZ() + 5.5, 180, 20);
            collector(p).setFilters(star(numbers(of(Action.TAKE, 0, "minecraft:diamond", "minecraft:emerald"), 1024, 0).to(Dest.EAST), of(Action.AE2, 0, "#c:ingots"),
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
            mc.player.closeContainer();
        });
    }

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
        step(10, mc -> check("magnetar: its window comes back after shaping",
                mc.screen instanceof MagnetarScreen, "screen " + mc.screen));
        step(3, mc -> click(mc, "foxstweaks.magnetar.mark"));
        step(5, mc -> {
            check("magnetar: marking closes the window", mc.screen == null, "screen " + mc.screen);
            MagnetBlockerPicker.corner(bin.above().offset(-3, -1, -2));
            MagnetBlockerPicker.corner(bin.above().offset(5, -1, 4));
        });
        step(10, mc -> check("magnetar: the window comes back after marking",
                mc.screen instanceof MagnetarScreen, "screen " + mc.screen));
        sideSteps();
        step(2, mc -> filters(mc).devPanel().devOpen(0));
        viewerDrag("magnetar-viewer", p -> collector(p).filters().filters().getFirst().rules());
        step(2, mc -> mc.player.closeContainer());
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
}
