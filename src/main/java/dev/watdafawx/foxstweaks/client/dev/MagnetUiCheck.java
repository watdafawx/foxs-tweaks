package dev.watdafawx.foxstweaks.client.dev;

import static dev.watdafawx.foxstweaks.client.dev.MagnetUi.*;
import static dev.watdafawx.foxstweaks.dev.MagnetWorld.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.FoxsTweaksItems;
import dev.watdafawx.foxstweaks.client.FilterPanel;
import dev.watdafawx.foxstweaks.client.MagnetBlockerPicker;
import dev.watdafawx.foxstweaks.client.MagnetHud;
import dev.watdafawx.foxstweaks.client.MagnetHudScreen;
import dev.watdafawx.foxstweaks.client.MagnetScreen;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.magnet.FilterList;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Action;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter;
import dev.watdafawx.foxstweaks.magnet.MagnetHandler;
import dev.watdafawx.foxstweaks.magnet.MagnetMenu;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import dev.watdafawx.foxstweaks.magnet.MagnetSettings;
import dev.watdafawx.foxstweaks.magnet.MagnetZones;
import dev.watdafawx.foxstweaks.magnet.Rule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Dev-only check of the magnet's window, {@code runMagnetUiCheck} on rig: filters and their entries by mouse and wheel, zones, tooltips, the
 * HUD icon and its editor, in every look.
 */
final class MagnetUiCheck {
    private static MagnetSettings before;

    private MagnetUiCheck() {
    }

    static void steps() {
        gallery(MagnetUiCheck::galleryMagnet);
        layoutSteps();
        onServer(5, p -> {
            reset(p);
            p.getInventory().add(new ItemStack(Items.COBBLESTONE, 12));
        });
        inventorySteps();
        containerSteps();
        step(2, mc -> mc.player.closeContainer());
        hudSteps();
        tooltipShots();
        keySteps();
    }

    /** The key's way to the menu, a drag from JEI or EMI, and what is seen of zones and of the item outside of it. */
    private static void keySteps() {
        onServer(5, p -> {
            reset(p);
            noZones(p);
            set(p, s -> s.withFilters(row(of(Action.AE2, 0, "minecraft:diamond"))));
            p.getInventory().add(new ItemStack(Items.COBBLESTONE, 12));
        });
        step(10, mc -> PacketDistributor.sendToServer(new MagnetNetwork.Key(true)));
        step(15, mc -> {
            check("Shift + key opens the menu", mc.screen instanceof MagnetScreen, "screen " + mc.screen);
            menu(mc).devPanel().devOpen(1);
        });
        step(5, mc -> menu(mc).devShift(0));
        step(10, mc -> shot("key-added"));
        onServer(2, p -> check("Shift-clicking an inventory item puts it in the open filter, to be taken", server(p).filters().size() == 2
                && server(p).filters().get(1).equals(of(Action.TAKE, 0, "minecraft:cobblestone")), server(p).toString()));
        viewerDrag("magnet-viewer", p -> server(p).filters().get(1).rules());
        onServer(2, p -> {
            var zones = MagnetZones.get(p.server);
            var at = p.blockPosition();
            zones.add(MagnetZones.Zone.of(p.getUUID(), p.level().dimension(), at.offset(3, 0, 3), at.offset(6, 2, 6), true));
            zones.add(MagnetZones.Zone.of(p.getUUID(), p.level().dimension(), at.offset(10, 0, 0), at.offset(14, 2, 4), false));
            MagnetNetwork.sendState(p, false, false);
        });
        step(5, mc -> {
            mc.player.closeContainer();
            dev.watdafawx.foxstweaks.client.MagnetClient.devShowOutlines(true);
            mc.player.setYRot(-45);
            mc.player.setXRot(25);
        });
        step(20, mc -> shot("world-outlines"));
        onServer(5, p -> {
            p.getInventory().setItem(1, new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get()));
            ItemStack off = new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get());
            off.set(FoxsTweaksComponents.MAGNET.get(), MagnetSettings.DEFAULT.withFlags(MagnetSettings.DEFAULT.flags().toggled(0)));
            p.getInventory().setItem(2, off);
        });
        step(5, mc -> mc.setScreen(new InventoryScreen(mc.player)));
        step(10, mc -> shot("world-inventory"));
        step(5, mc -> {
            mc.player.closeContainer();
            dev.watdafawx.foxstweaks.client.MagnetClient.devShowOutlines(false);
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
            int[] w = menu(mc).panels().getFirst();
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
            mc.player.closeContainer();
        });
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
            check("filters: a click picks an item up and adds nothing yet", held(mc).equals("minecraft:bone")
                    && menu(mc).devSettings().filters().filters().getFirst().rules().isEmpty(), held(mc));
        });
        // Further apart than a double click, which would gather the item instead.
        step(7, mc -> {
            mouse(mc, menu(mc).devPanel().devEntry(0), menu(mc).devPanel().devEntry(0), 0);
            check("filters: naming it on the grid leaves it on the mouse", held(mc).equals("minecraft:bone"), held(mc));
            mouse(mc, menu(mc).devPanel().devSlot(1), menu(mc).devPanel().devSlot(1), 0);
            check("filters: and a click on its slot puts it back", held(mc).isEmpty(), held(mc));
        });
        onServer(5, p -> check("filters: put on the grid it goes in, and the item stays where it was", server(p).equals(row(of(Action.TAKE, 0, "minecraft:bone")))
                && p.getInventory().getItem(1).getCount() == 5 && p.containerMenu.getCarried().isEmpty(), server(p).toString()));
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
        step(2, mc -> {
            menu(mc).devPanel().devFocusTyping();
            menu(mc).devPanel().devTyping("#log");
        });
        step(3, mc -> {
            shot("filters-suggest-tag");
            var found = menu(mc).devPanel().devFound();
            check("filters: a typed # lists tags that hold it", found.contains("#minecraft:logs") && found.stream().allMatch(v -> v.startsWith("#")),
                    found.toString());
            menu(mc).devPanel().devTyping("@mine");
        });
        step(3, mc -> {
            shot("filters-suggest-mod");
            check("filters: a typed @ lists mods", menu(mc).devPanel().devFound().contains("@minecraft"), menu(mc).devPanel().devFound().toString());
            mc.screen.keyPressed(258, 0, 0);
            check("filters: Tab fills the line, and the list is gone", menu(mc).devPanel().devFound().isEmpty(), menu(mc).devPanel().devFound().toString());
            menu(mc).devPanel().devTyping("");
            mc.screen.setFocused(null);
        });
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
            press(mc, 0, 0);
            check("filters: a plain click without an open filter only picks it up", menu(mc).devSettings().filters().filters().size() == before
                    && held(mc).equals("minecraft:cobblestone"), held(mc));
        });
        step(7, mc -> {
            press(mc, 0, 0);
            check("filters: and a second click puts it back", held(mc).isEmpty(), held(mc));
            int before = menu(mc).devSettings().filters().filters().size();
            menu(mc).devShift(0);
            check("filters: with Shift it goes into the first empty slot", menu(mc).devSettings().filters().filters().size() == before + 1
                    && menu(mc).devPanel().devOpened() < 0, menu(mc).devSettings().filters().toString());
            mouse(mc, menu(mc).devPanel().devSlot(1), menu(mc).devPanel().devFilter(before), 0);
            check("filters: and dragged onto a slot it goes in there", menu(mc).devSettings().filters().filters().getLast()
                    .equals(of(Action.TAKE, 0, "minecraft:cobblestone", "minecraft:bone")), menu(mc).devSettings().filters().toString());
            menu(mc).devPanel().devOpen(before);
            click(mc, "foxstweaks.filter.clear");
        });
        // The game's own keys over a slot.
        step(2, mc -> {
            double[] at = menu(mc).devPanel().devSlot(1);
            TagBusCheck.mouseTo(mc, at[0], at[1]);
        });
        step(5, mc -> mc.screen.keyPressed(mc.options.keyDrop.getKey().getValue(), 0, 0));
        onServer(5, p -> check("inventory: the drop key throws one of the item under the mouse", p.getInventory().getItem(1).getCount() == 4,
                p.getInventory().getItem(1).toString()));
        step(2, mc -> mc.screen.keyPressed(mc.options.keyHotbarSlots[8].getKey().getValue(), 0, 0));
        onServer(5, p -> check("inventory: a number key swaps it to that place", p.getInventory().getItem(8).is(Items.BONE)
                && p.getInventory().getItem(1).isEmpty(), p.getInventory().getItem(8).toString()));
        step(2, mc -> mc.screen.keyPressed(mc.options.keyHotbarSlots[8].getKey().getValue(), 0, 0));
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
            menu(mc).devShift(0);
            mouse(mc, menu(mc).devPanel().devEntry(0), menu(mc).devPanel().devEntry(0), 1);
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

    private static void press(Minecraft mc, int slot, int button) {
        mouse(mc, menu(mc).devPanel().devSlot(slot), menu(mc).devPanel().devSlot(slot), button);
    }

    private static int count(ServerPlayer p, int slot) {
        return p.getInventory().getItem(slot).getCount();
    }

    /** What a player threw, by the game's event: the Magnetar near by picks it up at once. */
    private static final List<ItemStack> THROWN = java.util.Collections.synchronizedList(new ArrayList<>());

    /** That the window is a container like any other: its slots are the game's, on both sides, and its panels are part of it. */
    private static void containerSteps() {
        onServer(2, p -> {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.item.ItemTossEvent e) -> {
                // The client fires it too, for its own prediction.
                if (!e.getEntity().level().isClientSide)
                    THROWN.add(e.getEntity().getItem().copy());
            });
            p.getInventory().clearContent();
            p.getInventory().setItem(0, new ItemStack(Items.COBBLESTONE, 12));
            p.getInventory().setItem(20, new ItemStack(Items.COBBLESTONE, 3));
            p.getInventory().setItem(21, new ItemStack(Items.COBBLESTONE, 4));
            p.getInventory().setItem(5, new ItemStack(Items.BONE, 5));
            set(p, s -> s.withFilters(row(of(Action.TAKE, 0, "minecraft:torch"))).withFlags(s.flags().toggled(0)));
            MagnetNetwork.sendState(p, true, false);
        });
        step(10, mc -> check("container: the window is a container screen over the magnet's menu", mc.screen instanceof AbstractContainerScreen<?> s
                && s.getMenu() instanceof MagnetMenu && mc.player.containerMenu == s.getMenu() && s.getMenu().slots.size() == 36, "screen " + mc.screen));
        onServer(1, p -> check("container: and the server has the same menu open", p.containerMenu instanceof MagnetMenu, p.containerMenu.toString()));
        step(2, mc -> {
            menu(mc).devSide(true);
            menu(mc).devPanel().devOpen(0);
            press(mc, 0, 1);
            check("container: a right click takes half", mc.player.containerMenu.getCarried().getCount() == 6, mc.player.containerMenu.getCarried().toString());
        });
        // Bare spots of the three panels: the title line of the filter's, the window's lower edge, below the zones.
        step(7, mc -> {
            for (int[] w : menu(mc).panels()) {
                double[] spot = {w[0] + 3, w[1] + w[3] - 3};
                mouse(mc, spot, spot, 0);
                mouse(mc, spot, spot, 1);
            }
        });
        onServer(5, p -> check("container: clicks on the window and both panels keep what is carried", p.containerMenu.getCarried().getCount() == 6
                && THROWN.isEmpty(), p.containerMenu.getCarried() + " " + THROWN));
        step(2, mc -> {
            double[] a = menu(mc).devPanel().devSlot(30), b = menu(mc).devPanel().devSlot(31), c = menu(mc).devPanel().devSlot(32);
            mc.screen.mouseClicked(a[0], a[1], 0);
            for (double[] at : List.of(a, b, c))
                mc.screen.mouseDragged(at[0], at[1], 0, 18, 0);
            mc.screen.mouseReleased(c[0], c[1], 0);
        });
        onServer(5, p -> check("container: a drag over three slots spreads the stack", count(p, 30) == 2 && count(p, 31) == 2 && count(p, 32) == 2
                && p.containerMenu.getCarried().isEmpty(), count(p, 30) + " " + count(p, 31) + " " + count(p, 32)));
        step(7, mc -> {
            press(mc, 0, 0);
            press(mc, 0, 0);
        });
        onServer(5, p -> check("container: a double click gathers the rest", p.containerMenu.getCarried().getCount() == 19, p.containerMenu.getCarried().toString()));
        step(7, mc -> mouse(mc, new double[] {3, mc.screen.height - 3}, new double[] {3, mc.screen.height - 3}, 0));
        onServer(5, p -> check("container: a click beside all of it throws it out", p.containerMenu.getCarried().isEmpty() && THROWN.size() == 1
                && THROWN.getFirst().is(Items.COBBLESTONE) && THROWN.getFirst().getCount() == 19, p.containerMenu.getCarried() + " " + THROWN));
        step(2, mc -> TagBusCheck.mouseTo(mc, menu(mc).devPanel().devSlot(5)[0], menu(mc).devPanel().devSlot(5)[1]));
        step(5, mc -> {
            check("container: the slot under the mouse is the game's own", menu(mc).getSlotUnderMouse() != null
                    && menu(mc).getSlotUnderMouse().getItem().is(Items.BONE), String.valueOf(menu(mc).getSlotUnderMouse()));
            shot("container-tooltip");
            mc.screen.keyPressed(mc.options.keySwapOffhand.getKey().getValue(), 0, 0);
        });
        onServer(5, p -> check("container: the off hand key takes it there", p.getOffhandItem().is(Items.BONE) && p.getInventory().getItem(5).isEmpty(),
                p.getOffhandItem().toString()));
        step(2, mc -> mc.screen.keyPressed(mc.options.keySwapOffhand.getKey().getValue(), 0, 0));
        step(5, mc -> {
            menu(mc).devPanel().devFocusTyping();
            mc.screen.keyPressed(mc.options.keyDrop.getKey().getValue(), 0, 0);
            mc.screen.keyPressed(mc.options.keyInventory.getKey().getValue(), 0, 0);
            mc.screen.setFocused(null);
        });
        onServer(5, p -> check("container: keys typed into the line are no slot keys, and close nothing", count(p, 5) == 5
                && p.containerMenu instanceof MagnetMenu, count(p, 5) + " " + p.containerMenu));
        step(2, mc -> menu(mc).devShift(5));
        onServer(5, p -> check("container: Shift names the item in the open filter and moves nothing", count(p, 5) == 5
                && server(p).filters().getFirst().equals(of(Action.TAKE, 0, "minecraft:torch", "minecraft:bone")), server(p).toString()));
        // The one in the hand is what is being set.
        onServer(2, p -> {
            p.getInventory().setItem(p.getInventory().selected, new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get()));
            MagnetNetwork.sendState(p, true, true);
        });
        step(10, mc -> {
            int hand = mc.player.getInventory().selected;
            press(mc, hand, 0);
            check("container: the magnet in hand stays there", mc.player.containerMenu.getCarried().isEmpty(), held(mc));
            menu(mc).devPanel().devOpen(0);
            TagBusCheck.mouseTo(mc, menu(mc).devPanel().devSlot(5)[0], menu(mc).devPanel().devSlot(5)[1]);
        });
        step(5, mc -> mc.screen.keyPressed(mc.options.keyHotbarSlots[mc.player.getInventory().selected].getKey().getValue(), 0, 0));
        onServer(5, p -> check("container: nor does a number key take it away", p.getMainHandItem().is(FoxsTweaksItems.ITEM_MAGNET.get()) && count(p, 5) == 5,
                p.getMainHandItem().toString()));
        if (net.neoforged.fml.ModList.get().isLoaded("inventoryprofilesnext")) {
            onServer(2, p -> {
                p.getInventory().setItem(13, new ItemStack(Items.COBBLESTONE, 3));
                p.getInventory().setItem(31, new ItemStack(Items.COBBLESTONE, 4));
                p.getInventory().setItem(22, new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get()));
            });
            step(10, mc -> {
                shot("container-ipn");
                dev.watdafawx.foxstweaks.client.compat.IpnBridge.devSort(menu(mc));
            });
            onServer(20, p -> check("container: Inventory Profiles Next sorts it, without a loss", p.containerMenu.getCarried().isEmpty()
                    && p.getInventory().items.stream().anyMatch(s -> s.is(Items.COBBLESTONE) && s.getCount() == 7)
                    && p.getMainHandItem().is(FoxsTweaksItems.ITEM_MAGNET.get()) && p.getInventory().countItem(FoxsTweaksItems.ITEM_MAGNET.get()) == 2,
                    p.containerMenu.getCarried() + " " + p.getInventory().items));
            onServer(2, p -> p.getInventory().items.replaceAll(s -> s == p.getMainHandItem() ? s : ItemStack.EMPTY));
        }
        onServer(2, p -> p.getInventory().setItem(p.getInventory().selected, ItemStack.EMPTY));
        step(10, mc -> check("container: and once it is gone its window closes", mc.screen == null, "screen " + mc.screen));
        onServer(2, p -> {
            p.getInventory().setItem(0, new ItemStack(Items.COBBLESTONE, 12));
            MagnetNetwork.sendState(p, true, false);
        });
        step(10, mc -> press(mc, 0, 0));
        step(5, mc -> mc.screen.keyPressed(256, 0, 0));
        onServer(5, p -> {
            check("container: closing it puts back what was carried", p.containerMenu == p.inventoryMenu && p.inventoryMenu.getCarried().isEmpty()
                    && p.getInventory().countItem(Items.COBBLESTONE) == 12, p.containerMenu + ", " + p.getInventory().countItem(Items.COBBLESTONE));
            set(p, s -> s.withFlags(s.flags().toggled(0)));
        });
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
            set(p, s -> s.withFilters(row(numbers(of(Action.TAKE, 0, "minecraft:bone", "minecraft:cobblestone"), 5, 0),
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
                numbers(of(Action.TAKE, 0, "minecraft:bone", "minecraft:cobblestone"), 192, 0), of(Action.VOID, 16, "minecraft:torch"),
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
        // One with more tags than the menu shows at once.
        step(2, mc -> menu(mc).devPanel().devType("minecraft:diamond_leggings"));
        step(5, mc -> mouse(mc, menu(mc).devPanel().devEntry(2), menu(mc).devPanel().devEntry(2), 0));
        step(5, mc -> {
            popoverFits("entry-menu-tags");
            clickIn(mc, say("filter.remove"));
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
        step(10, mc -> check("zones: the menu comes back to the page", mc.screen instanceof MagnetScreen m && m.devSideOpen() && m.devZone() != null,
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
        step(10, mc -> {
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

    private static void hudSteps() {
        onServer(5, p -> {
            reset(p);
            p.teleportTo(p.serverLevel(), home.getX() + 0.5, home.getY(), home.getZ() - 19.5, -90, 10);
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            wear(p, new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get()));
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
            wear(p, new ItemStack(FoxsTweaksItems.ITEM_MAGNET.get()));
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
        step(5, mc -> mc.player.closeContainer());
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

    /** Screenshots of tooltips as a player sees them, with the cursor resting on the button. */
    private static void tooltipShots() {
        step(5, mc -> {
            mc.player.closeContainer();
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
        step(3, mc -> mc.player.closeContainer());
    }
}
