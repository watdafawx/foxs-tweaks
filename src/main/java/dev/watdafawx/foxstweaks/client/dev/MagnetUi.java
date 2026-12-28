package dev.watdafawx.foxstweaks.client.dev;

import static dev.watdafawx.foxstweaks.dev.MagnetWorld.*;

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
import dev.watdafawx.foxstweaks.client.FilterPanel;
import dev.watdafawx.foxstweaks.client.MagnetScreen;
import dev.watdafawx.foxstweaks.client.MagnetWindow;
import dev.watdafawx.foxstweaks.client.MagnetarScreen;
import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import dev.watdafawx.foxstweaks.magnet.CollectorXp;
import dev.watdafawx.foxstweaks.magnet.FilterList;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocker;
import dev.watdafawx.foxstweaks.magnet.MagnetBlocks;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter.Action;
import dev.watdafawx.foxstweaks.magnet.MagnetFilter;
import dev.watdafawx.foxstweaks.magnet.MagnetHandler;
import dev.watdafawx.foxstweaks.dev.MagnetWorld;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import dev.watdafawx.foxstweaks.magnet.MagnetSettings;
import dev.watdafawx.foxstweaks.magnet.MagnetZones;
import dev.watdafawx.foxstweaks.magnet.Rule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * What the checks of the magnet's and the Magnetar's screens share: steps on the client's ticks in a flat world, the mouse, looks
 * (light, dark, GUI scale 4, 320x240), pictures, and {@link #fits}, which fails on anything cut, overlapping or outside its panel. On rig, game dir
 * {@code run-magnet/}. {@link MagnetUiCheck} is the magnet, {@link MagnetarUiCheck} the Magnetar, {@link MagnetShow} a demo. What the two devices
 * do is checked without a window: {@code dev/MagnetCheck}, {@code dev/MagnetRulesCheck}.
 */
public final class MagnetUi {
    private static final Logger LOG = LogUtils.getLogger();
    /** The part of this window's run: magnet, magnetar, show or live-* (build.gradle). */
    private static final String PART = System.getProperty("foxstweaks.magnetUi", "");

    private record Step(int ticks, Consumer<Minecraft> action) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static int index, wait = 80;
    private static boolean worldRequested;

    private static boolean dragged;
    private static String favorite;
    private static final java.util.Set<String> listed = new java.util.HashSet<>();
    private static net.minecraft.client.gui.screens.Screen typingOn;

    private static final String DARK_PACK = "file/AE2-darkmode-1.4.zip";
    static final List<Look> LOOKS = List.of(new Look("light", 1920, 1080, 3, false), new Look("dark", 1920, 1080, 3, true),
            // 1080p at scale 4, and the smallest screen the game lays itself out for (320 x 240).
            new Look("scale4", 1920, 1080, 4, true), new Look("small", 1280, 960, 4, false));

    private MagnetUi() {
    }

    public static void install() {
        onServer(1, MagnetWorld::begin);

        if (PART.startsWith("live-")) {
            live(PART.equals("live-magnetar"));
            NeoForge.EVENT_BUS.addListener(MagnetUi::onTick);
            return;
        }

        if (PART.equals("show")) {
            MagnetShow.steps();
        } else {
            NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ToastAddEvent e) -> e.setCanceled(true));
            onServer(20, MagnetUi::furnish);
            if (PART.equals("magnetar"))
                MagnetarUiCheck.steps();
            else
                MagnetUiCheck.steps();
        }

        step(10, MagnetUi::finish);
        NeoForge.EVENT_BUS.addListener(MagnetUi::onTick);
    }

    /** For tools/live.ps1: one of the two screens with something in it, and there it stays. */
    private static void live(boolean magnetar) {
        onServer(20, MagnetUi::furnish);
        onServer(5, p -> {
            var filters = List.of(of(Action.VOID, 64, "#c:cobblestones"), of(Action.TAKE, 32, "minecraft:torch", "minecraft:diamond"), of(Action.AE2, 0, "@ae2").paused(true));
            set(p, s -> s.withFilters(FilterList.MAGNET.withFilters(filters)));
            collector(p).setFilters(FilterList.MAGNETAR.withFilters(filters));
            if (magnetar)
                p.teleportTo(p.serverLevel(), bin.getX() + 0.5, bin.getY() + 1, bin.getZ() + 4.5, 180, 25);
        });
        Consumer<ServerPlayer> open = p -> {
            if (magnetar)
                MagnetNetwork.openMagnetBlocker(p, bin.above());
            else
                MagnetNetwork.sendState(p, true, false);
        };
        onServer(20, open);
        step(20, mc -> LiveReload.install(() -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> open.accept(server.getPlayerList().getPlayers().getFirst()));
        }));
    }

    /** Things to carry, a chest with a Magnetar on it, and zones. */
    private static void furnish(ServerPlayer p) {
        var bag = p.getInventory();
        var items = List.of(Items.DIAMOND_PICKAXE, Items.COBBLESTONE, Items.TORCH, Items.CHEST, Items.IRON_INGOT, Items.BREAD);
        for (int i = 0; i < 24; i++)
            bag.setItem(i * 3 % 36, new ItemStack(items.get(i % items.size()), i % 6 == 0 ? 1 : 5 + i));
        bin = home.offset(-7, 0, 0);
        p.level().setBlockAndUpdate(bin, Blocks.CHEST.defaultBlockState());
        p.level().setBlockAndUpdate(bin.above().east(), Blocks.BARREL.defaultBlockState());
        p.level().setBlockAndUpdate(bin.above(), MagnetBlocks.ITEM_COLLECTOR.get().defaultBlockState());
        farZones(p);
    }
    static void step(int ticks, Consumer<Minecraft> action) {
        STEPS.add(new Step(ticks, action));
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

    /** With JEI or EMI in run-magnet/mods: a real drag from its list onto the open screen's filter adds an entry. */
    static void viewerDrag(String name, java.util.function.Function<ServerPlayer, List<Rule>> rules) {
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

    /** Zones far away, more than the list shows at once. */
    static void farZones(ServerPlayer p) {
        for (int i = 0; i < 7; i++)
            MagnetZones.get(p.server).add(MagnetZones.Zone.of(p.getUUID(), p.level().dimension(),
                    home.offset(30 + i * 1000, 0, -30000), home.offset(36 + i * 1000, 2, -29990), i % 2 == 0));
    }

    static void noZones(ServerPlayer p) {
        var zones = MagnetZones.get(p.server);
        zones.visibleTo(p.getUUID()).forEach(z -> zones.remove(z, p.getUUID(), true));
    }

    /** Both screens as someone would have set them up, linked to a network: pictures named show-*, in the light and the dark look. */
    static void gallery(Consumer<String> device) {
        MagnetSettings[] before = new MagnetSettings[1];
        onServer(5, MagnetWorld::buildNetwork);
        onServer(80, p -> {
            before[0] = MagnetHandler.findEquipped(p).get(FoxsTweaksComponents.MAGNET.get());
            MagnetHandler.findEquipped(p).set(FoxsTweaksComponents.MAGNET_LINK.get(), GlobalPos.of(p.level().dimension(), wap));
            set(p, s -> s.withRange(12).withFilters(row(of(Action.VOID, 64, "#c:cobblestones"),
                    numbers(of(Action.AE2, 0, "#c:ingots", "#c:gems", "#c:raw_materials", "minecraft:redstone", "minecraft:coal"), 64, 0, 0, 256, 1500),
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
            device.accept(name);
        }

        onServer(5, p -> {
            set(p, s -> before[0]);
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

    /** What an entry of the open filter says, and its menu. */
    static void entryShots(String name, Function<Minecraft, FilterPanel> panel) {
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

    /** How the filter screens are looked at: a name for the shots, the window, the GUI scale and AE2's dark pack or not. */
    record Look(String name, int w, int h, int scale, boolean dark) {
    }

    static void look(Look look) {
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
            info("look " + look.name() + ": " + mc.screen.width + "x" + mc.screen.height);
        });
    }

    static MagnetFilter full() {
        return MagnetFilter.of(Action.TAKE).withRules(BuiltInRegistries.ITEM.stream().filter(i -> i != Items.AIR).limit(54)
                .map(i -> Rule.of(BuiltInRegistries.ITEM.getKey(i).toString())).toList());
    }

    /** One of each kind, for the looks: an item with an amount, a tag, a void one that keeps some, a paused mod, an old one, a full one. */
    static List<MagnetFilter> kinds() {
        return List.of(numbers(of(Action.TAKE, 0, "minecraft:cobblestone", "minecraft:diamond_pickaxe"), 256, 1), of(Action.AE2, 64, "#c:ingots"),
                of(Action.VOID, 100_000, "minecraft:rotten_flesh"),
                MagnetFilter.of(Action.LEAVE, Rule.parse("@minecraft").named("Keepsake").enchanted(Rule.Tri.YES)).paused(true),
                of(Action.AE2, 0, "minecraft:diamond", "minecraft:emerald", "minecraft:coal").still(true), full());
    }

    /** Both panels at once where there is room, else one in place of the other. The one at the right is open. */
    static void bothSteps(String name) {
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
    static void panelSteps(String name, Function<Minecraft, FilterPanel> panel) {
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

    /** Press at one place and let go at another. */
    static void mouse(Minecraft mc, double[] from, double[] to, int button) {
        mc.screen.mouseClicked(from[0], from[1], button);
        mc.screen.mouseReleased(to[0], to[1], button);
    }

    /** Every button on a magnet screen explains itself. Buttons with no label (the theme menu) are left out. */
    static void tooltips(String name) {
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

            info("" + name + " buttons without a tooltip: " + missing);
        } catch (ReflectiveOperationException e) {
            check("tooltips readable", false, e.toString());
        }
    }

    /** Rests the cursor on the widget with that label, then takes a shot. */
    static void hover(String shot, String labelKey, Object... args) {
        step(5, mc -> {
            var found = widget(mc, say(labelKey, args), args.length > 0);
            check(shot + ": button found", found.isPresent(), "none");
            found.ifPresent(b -> TagBusCheck.mouseTo(mc, b.getX() + Math.min(40, b.getWidth() * 0.6), b.getY() + b.getHeight() * 0.6));
        });
        step(10, mc -> shot(shot));
    }

    static Optional<net.minecraft.client.gui.components.AbstractWidget> widget(Minecraft mc, String label, boolean starts) {
        return mc.screen.children().stream().filter(c -> c instanceof net.minecraft.client.gui.components.AbstractWidget w && w.active
                && (starts ? w.getMessage().getString().startsWith(label) : w.getMessage().getString().equals(label)))
                .map(c -> (net.minecraft.client.gui.components.AbstractWidget) c).findFirst();
    }

    /** Clicks the first widget whose label starts with that. */
    static void clickStart(Minecraft mc, String label) {
        var found = widget(mc, label, true);
        check("button \"" + label + "...\" is there", found.isPresent(), "none");
        found.ifPresent(b -> FoxKit.POPOVERS.click(mc.screen, b.getX() + 5, b.getY() + 7));
    }

    static void click(Minecraft mc, String key) {
        String label = net.minecraft.client.resources.language.I18n.get(key);
        var found = widget(mc, label, false);
        check("button \"" + label + "\" is there", found.isPresent(), "none");
        found.ifPresent(b -> FoxKit.POPOVERS.click(mc.screen, b.getX() + 5, b.getY() + 7));
    }

    /** Clicks a widget of the open popover whose name starts with that text, the way a player's click arrives. */
    static void clickIn(Minecraft mc, String name) {
        var pop = FoxKit.POPOVERS.open(mc.screen);
        var found = pop == null ? Optional.<net.minecraft.client.gui.components.AbstractWidget>empty()
                : pop.childWidgets().stream().filter(w -> w.getMessage().getString().startsWith(name)).findFirst();
        check("popover: \"" + name + "\" is there", found.isPresent(), pop == null ? "no popover" : "none");
        found.ifPresent(w -> FoxKit.POPOVERS.click(mc.screen, w.getX() + 9, w.getY() + 9));
    }

    static String say(String key, Object... args) {
        return net.minecraft.client.resources.language.I18n.get("foxstweaks." + key, args);
    }

    /** A shot of the open popover, and: it is on the screen, nothing in it overlaps or sticks out, all but plain text buttons explain themselves. */
    static void popoverFits(String name) {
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

    static MagnetarScreen filters(Minecraft mc) {
        return (MagnetarScreen) mc.screen;
    }

    /** A shot, and: every widget and slot area is inside one of the panels, on nothing else, and wide enough for its label. */
    static void fits(String name) {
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

    static boolean over(int[] a, int[] b) {
        return a[0] < b[0] + b[2] && b[0] < a[0] + a[2] && a[1] < b[1] + b[3] && b[1] < a[1] + a[3];
    }

    /** A key shown instead of its text. */
    static boolean raw(net.minecraft.client.gui.screens.Screen screen) {
        return screen.children().stream().filter(c -> c instanceof net.minecraft.client.gui.components.AbstractWidget)
                .anyMatch(c -> ((net.minecraft.client.gui.components.AbstractWidget) c).getMessage().getString().contains("foxstweaks."));
    }

    static MagnetScreen menu(Minecraft mc) {
        if (!(mc.screen instanceof MagnetScreen s))
            throw new IllegalStateException("magnet menu not open: " + mc.screen);
        return s;
    }

    static void shot(String name) {
        var mc = Minecraft.getInstance();
        tooltips(name);
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), msg -> {
        });
    }

    static void finish(Minecraft mc) {
        REPORT.write(mc.gameDirectory.toPath().resolve("foxstweaks-" + PART + "-ui-check.txt"));
        mc.stop();
    }

    static void onTick(ClientTickEvent.Post e) {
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

        var action = STEPS.get(index++).action();
        try {
            action.accept(mc);
        } catch (Throwable t) {
            check("step " + index + " no exception", false, t.toString());
            LOG.error("Magnet check crashed", t);
            finish(mc);
            index = STEPS.size();
        }

        if (index < STEPS.size())
            wait = STEPS.get(index).ticks();
    }

    static void createWorld(Minecraft mc) {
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

    static MagnetBlocker serverArea(Minecraft mc) {
        return MagnetZones.get(mc.getSingleplayerServer()).blocker(GlobalPos.of(mc.level.dimension(), post));
    }
}
