package dev.watdafawx.foxstweaks.client.dev;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import com.mojang.logging.LogUtils;

import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.networking.security.IActionSource;
import appeng.api.config.Actionable;
import appeng.api.parts.PartHelper;
import appeng.api.stacks.AEItemKey;
import appeng.api.storage.StorageCells;
import appeng.api.upgrades.IUpgradeableObject;
import appeng.api.upgrades.Upgrades;
import appeng.api.util.AEColor;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import appeng.core.definitions.AEParts;
import appeng.items.storage.ViewCellItem;
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.client.tagbus.TagBusEditorScreen;
import dev.watdafawx.foxstweaks.tagcard.TagCardFilter;
import dev.watdafawx.foxstweaks.tagcard.TagCards;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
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
 * Dev-only check of the Tag Card; {@code build.bat runTagCardCheck} (game dir {@code run-tagcard/}, AE2 + GuideME). Builds
 * three little ME networks (export, import, storage bus) with a card in the bus, checks cells and view cells directly,
 * then edits a card through its real editor. Writes {@code foxstweaks-tagcard-check.txt} and quits.
 */
public final class TagCardCheck {
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final List<String> REPORT = new ArrayList<>();
    private static final Item[] MIXED = {Items.IRON_INGOT, Items.GOLD_INGOT, Items.NETHERITE_INGOT, Items.DIAMOND, Items.DIRT};
    private static boolean requested, finished;
    private static int tick, step, failures, dragged;
    private static BlockPos base;
    private static final java.util.Set<String> ICONS = new java.util.LinkedHashSet<>();

    public static void install() {
        NeoForge.EVENT_BUS.addListener(TagCardCheck::onTick);
    }

    private static void onTick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();

        if (finished)
            return;

        mc.options.pauseOnLostFocus = false;

        if (!requested && mc.getOverlay() == null && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            requested = true;
            mc.options.getSoundSourceOptionInstance(net.minecraft.sounds.SoundSource.MASTER).set(0.0);
            var rules = new GameRules();
            rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
            mc.createWorldOpenFlows().createFreshLevel("tagcard_" + System.currentTimeMillis(),
                    new LevelSettings("tagcard", GameType.CREATIVE, false, Difficulty.PEACEFUL, true, rules, WorldDataConfiguration.DEFAULT),
                    new WorldOptions(1L, false, false),
                    access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                    mc.screen);
        }

        if (mc.player == null || mc.level == null)
            return;

        try {
            run(mc, tick++);
        } catch (Throwable t) {
            LOG.error("tag card check failed in step {}", step, t);
            check("no exception", false, t.toString());
            finish(mc);
        }
    }

    private static void run(Minecraft mc, int t) throws Exception {
        if (t == 60)
            server(mc, (level, player) -> build(level, player));
        else if (t == 500) {
            server(mc, (level, player) -> verifyBuses(level));
            server(mc, (level, player) -> verifyCells());
            server(mc, (level, player) -> {
                check("recipe loaded", level.getRecipeManager()
                        .byKey(ResourceLocation.fromNamespaceAndPath("foxstweaks", "tag_card")).isPresent(), "");
                player.getInventory().clearContent();
                player.getInventory().selected = 0;
                player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(TagCards.TAG_CARD.get()));
                player.getInventory().add(new ItemStack(Items.IRON_INGOT));
                player.getInventory().add(new ItemStack(Items.EMERALD));
                player.getInventory().add(new ItemStack(Items.OAK_LOG));
            });
        } else if (t == 520) {
            mc.player.getInventory().selected = 0;
            mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
        } else if (t == 550) {
            check("right-click opens the editor", mc.screen instanceof TagBusEditorScreen, String.valueOf(mc.screen));
            type(mc, "c:ingots | c:gems");
        } else if (t == 590)
            shot(mc, "tagcard-editor");
        else if (t == 600)
            mc.screen.onClose();
        else if (t == 620) {
            check("editor closes to the game", mc.screen == null, String.valueOf(mc.screen));
            server(mc, (level, player) -> {
                var saved = player.getMainHandItem().get(FoxsTweaksComponents.TAG_CARD_FILTER.get());
                check("expression saved on the server's card", saved != null && saved.include().equals("c:ingots | c:gems"),
                        String.valueOf(saved));
            });
        } else if (t == 630)
            mc.setScreen(new InventoryScreen(mc.player));
        else if (t == 640) {
            var screen = (AbstractContainerScreen<?>) mc.screen;
            var window = mc.getWindow();
            // Hover the card so the screenshot carries its tooltip.
            var slot = screen.getMenu().slots.stream().filter(s -> s.getItem().is(TagCards.TAG_CARD.get())).findFirst();

            if (slot.isPresent())
                org.lwjgl.glfw.GLFW.glfwSetCursorPos(window.getWindow(),
                        (screen.getGuiLeft() + slot.get().x + 8) * window.getGuiScale(),
                        (screen.getGuiTop() + slot.get().y + 8) * window.getGuiScale());
        } else if (t == 670)
            shot(mc, "tagcard-tooltip");
        else if (t == 680) {
            mc.player.closeContainer();
            server(mc, (level, player) -> {
                // A blank card and one iron slot: AE2's own behaviour until something is picked.
                prepareSlots(level);
                // Stand in front of the export bus network and open its screen.
                BlockPos bus = base.offset(2, 0, 0);
                player.teleportTo(level, bus.getX() + 0.5, bus.getY(), bus.getZ() + 2.5, 180f, 20f);
                var part = PartHelper.getPart(AEParts.EXPORT_BUS.get(), level, bus, Direction.NORTH);
                appeng.menu.MenuOpener.open(appeng.menu.implementations.IOBusMenu.EXPORT_TYPE, player,
                        appeng.menu.locator.MenuLocators.forPart(part));
            });
        } else if (t == 740) {
            check("export bus screen open", mc.screen instanceof AbstractContainerScreen<?>, String.valueOf(mc.screen));
            shot(mc, "tagcard-exportbus");
            server(mc, (level, player) -> check("blank card: only the slot item goes out",
                    names(exportChest(level)).equals("iron_ingot"), names(exportChest(level))));
        } else if (t == 750)
            moveTo(mc, configSlot(mc));
        else if (t == 760)
            scroll(mc, -1);
        else if (t == 765)
            scroll(mc, -1);
        else if (t == 780) {
            var pick = installed(mc).picks().get("minecraft:iron_ingot");
            check("wheel on the filter slot picks a tag", pick != null && !pick.term().isEmpty(), String.valueOf(pick));
            shot(mc, "tagcard-slot-tooltip");
            var lines = net.minecraft.client.gui.screens.Screen.getTooltipFromItem(mc, configSlot(mc).getItem()).stream()
                    .map(net.minecraft.network.chat.Component::getString).toList();
            check("the slot's tooltip lists the choices", lines.stream().anyMatch(l -> l.contains("#c:ingots")), String.valueOf(lines));
        } else if (t >= 790 && t < 830) {
            // Keep scrolling until the broad tag is the chosen one.
            var pick = installed(mc).picks().get("minecraft:iron_ingot");

            if (t % 4 == 0 && (pick == null || !pick.term().equals("c:ingots")))
                scroll(mc, -1);
        } else if (t == 900) {
            check("picked #c:ingots", "c:ingots".equals(installed(mc).picks().get("minecraft:iron_ingot").term()),
                    String.valueOf(installed(mc).picks()));
            server(mc, (level, player) -> {
                var saved = busCard(level).get(FoxsTweaksComponents.TAG_CARD_FILTER.get());
                check("pick reached the server's card", saved != null && saved.picks().containsKey("minecraft:iron_ingot"),
                        String.valueOf(saved));
                check("the bus now exports by the picked tag", names(exportChest(level)).contains("gold_ingot"),
                        names(exportChest(level)));
                check("but still nothing untagged", !names(exportChest(level)).contains("diamond"), names(exportChest(level)));
            });
            shot(mc, "tagcard-picked");
            ICONS.clear();
            ICONS.add(ghost(mc));
        } else if (t == 909) {
            move(mc, 4, 4);
        } else if (t == 930 || t == 950) {
            ICONS.add(ghost(mc));
            shot(mc, "tagcard-ghost-" + t);
        } else if (t == 955) {
            check("the ghost icon cycles through the tag", ICONS.size() > 1, String.valueOf(ICONS));
            check("the slot itself keeps its item", configSlot(mc).getItem().is(Items.IRON_INGOT), "");
            moveTo(mc, configSlot(mc));
        } else if (t == 960)
            button(mc, 1);
        else if (t == 970) {
            var pick = installed(mc).picks().get("minecraft:iron_ingot");
            check("right-click excludes", pick != null && pick.exclude() && pick.term().equals("c:ingots"), String.valueOf(pick));
            check("and leaves the slot filled", configSlot(mc).hasItem(), "");
            button(mc, 1);
        } else if (t == 980)
            clickButton(mc, "foxstweaks.tagcard.any");
        else if (t == 990) {
            check("any/all button", installed(mc).matchAll(), String.valueOf(installed(mc)));
            clickButton(mc, "foxstweaks.tagbus.button");
        } else if (t == 1010) {
            check("Editor button opens the card's editor", mc.screen instanceof TagBusEditorScreen, String.valueOf(mc.screen));
            mc.screen.onClose();
        } else if (t == 1020) {
            check("and Done returns to the bus", mc.screen instanceof AbstractContainerScreen<?>, String.valueOf(mc.screen));

            if (RecipeDrag.viewer() == null)
                finish(mc);

            RecipeDrag.reset();
        } else if (t > 1040 && dragged == 0) {
            var slot = configSlot(mc, 1);
            var screen = (AbstractContainerScreen<?>) mc.screen;

            if (RecipeDrag.tick(mc, screen.getGuiLeft() + slot.x + 8, screen.getGuiTop() + slot.y + 8))
                dragged = t;
            else if (t > 1300) {
                check("the recipe viewer offers an item to drag", RecipeDrag.item != null, "");
                finish(mc);
            }
        } else if (dragged > 0 && t == dragged + 20) {
            var held = configSlot(mc, 1).getItem();
            var id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(held.getItem()).toString();
            check("real " + RecipeDrag.viewer() + " drag fills an AE2 filter slot with the card in",
                    !held.isEmpty() && id.equals(RecipeDrag.item), RecipeDrag.item + " vs " + id);
            shot(mc, "tagcard-drag");
            server(mc, (level, player) -> {
                var key = ((appeng.helpers.IConfigInvHost) exportBus(level)).getConfig().getKey(1);
                check("and the server's bus has it", key != null && key.getId().toString().equals(RecipeDrag.item),
                        String.valueOf(key));
            });
        } else if (dragged > 0 && t == dragged + 40)
            finish(mc);
    }

    private static String ghost(Minecraft mc) {
        var slot = configSlot(mc);
        return dev.watdafawx.foxstweaks.client.TagGhostIcons.icon.apply(slot, slot.getItem()).getItem().toString();
    }

    private static Container exportChest(ServerLevel level) {
        return (Container) level.getBlockEntity(base.offset(2, 0, 0).north());
    }

    private static Object exportBus(ServerLevel level) {
        return PartHelper.getPart(AEParts.EXPORT_BUS.get(), level, base.offset(2, 0, 0), Direction.NORTH);
    }

    private static ItemStack busCard(ServerLevel level) {
        return ((IUpgradeableObject) exportBus(level)).getUpgrades().getStackInSlot(0);
    }

    private static void prepareSlots(ServerLevel level) {
        var upgrades = ((IUpgradeableObject) exportBus(level)).getUpgrades();
        upgrades.extractItem(0, 1, false);
        upgrades.addItems(new ItemStack(TagCards.TAG_CARD.get()));
        ((appeng.helpers.IConfigInvHost) exportBus(level)).getConfig()
                .setStack(0, new appeng.api.stacks.GenericStack(AEItemKey.of(Items.IRON_INGOT), 1));
        exportChest(level).clearContent();
        var grid = ((IInWorldGridNodeHost) level.getBlockEntity(base.offset(1, 0, 0))).getGridNode(Direction.UP).getGrid();

        for (var item : MIXED)
            grid.getStorageService().getInventory().insert(AEItemKey.of(item), 8, Actionable.MODULATE, IActionSource.empty());
    }

    private static net.minecraft.world.inventory.Slot configSlot(Minecraft mc) {
        return configSlot(mc, 0);
    }

    private static net.minecraft.world.inventory.Slot configSlot(Minecraft mc, int index) {
        var menu = (appeng.menu.AEBaseMenu) ((AbstractContainerScreen<?>) mc.screen).getMenu();
        return menu.getSlots(appeng.menu.SlotSemantics.CONFIG).get(index);
    }

    private static TagCardFilter installed(Minecraft mc) {
        var menu = ((AbstractContainerScreen<?>) mc.screen).getMenu();
        return TagCards.cardSlot(menu).getItem().getOrDefault(FoxsTweaksComponents.TAG_CARD_FILTER.get(), TagCardFilter.EMPTY);
    }

    private static void moveTo(Minecraft mc, net.minecraft.world.inventory.Slot slot) throws Exception {
        var screen = (AbstractContainerScreen<?>) mc.screen;
        move(mc, screen.getGuiLeft() + slot.x + 8, screen.getGuiTop() + slot.y + 8);
    }

    /** Real input, through the handlers GLFW itself calls. */
    private static void move(Minecraft mc, double x, double y) throws Exception {
        var window = mc.getWindow();
        var method = net.minecraft.client.MouseHandler.class.getDeclaredMethod("onMove", long.class, double.class, double.class);
        method.setAccessible(true);
        method.invoke(mc.mouseHandler, window.getWindow(), x * window.getScreenWidth() / window.getGuiScaledWidth(),
                y * window.getScreenHeight() / window.getGuiScaledHeight());
    }

    private static void scroll(Minecraft mc, int delta) throws Exception {
        var method = net.minecraft.client.MouseHandler.class.getDeclaredMethod("onScroll", long.class, double.class, double.class);
        method.setAccessible(true);
        method.invoke(mc.mouseHandler, mc.getWindow().getWindow(), 0.0, (double) delta);
    }

    private static void button(Minecraft mc, int button) throws Exception {
        var method = net.minecraft.client.MouseHandler.class.getDeclaredMethod("onPress", long.class, int.class, int.class, int.class);
        method.setAccessible(true);

        for (int action = 1; action >= 0; action--)
            method.invoke(mc.mouseHandler, mc.getWindow().getWindow(), button, action, 0);
    }

    private static void clickButton(Minecraft mc, String key) throws Exception {
        var text = net.minecraft.client.resources.language.I18n.get(key);

        for (var child : mc.screen.children())
            if (child instanceof net.minecraft.client.gui.components.AbstractWidget w && w.visible
                    && w.getMessage().getString().equals(text)) {
                move(mc, w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0);
                button(mc, 0);
                return;
            }

        check("button " + text + " found", false, "");
    }

    private interface OnServer {
        void run(ServerLevel level, ServerPlayer player) throws Exception;
    }

    private static void server(Minecraft mc, OnServer task) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> {
            try {
                task.run(server.overworld(), server.getPlayerList().getPlayers().get(0));
            } catch (Throwable t) {
                LOG.error("tag card check: server task failed", t);
                check("server task", false, t.toString());
            }
        });
    }

    private static ItemStack card(String include, String exclude) {
        var stack = new ItemStack(TagCards.TAG_CARD.get());
        stack.set(FoxsTweaksComponents.TAG_CARD_FILTER.get(), new TagCardFilter(include, exclude));
        return stack;
    }

    private static ItemStack cell(ItemStack... upgrades) {
        var cell = AEItems.ITEM_CELL_64K.stack();
        var slots = AEItems.ITEM_CELL_64K.get().getUpgrades(cell);

        for (var card : upgrades)
            slots.addItems(card);

        return cell;
    }

    /** energy cell | drive | cable with a bus on its north face | chest, along x, one network per z row. */
    private static void build(ServerLevel level, ServerPlayer player) {
        base = player.blockPosition().offset(3, 0, 3);
        var parts = List.of(AEParts.EXPORT_BUS, AEParts.IMPORT_BUS, AEParts.STORAGE_BUS);

        for (int row = 0; row < 3; row++) {
            BlockPos energy = base.offset(0, 0, row * 4), drive = energy.east(), cable = drive.east();
            level.setBlockAndUpdate(energy, AEBlocks.CREATIVE_ENERGY_CELL.block().defaultBlockState());
            level.setBlockAndUpdate(drive, AEBlocks.DRIVE.block().defaultBlockState());
            level.setBlockAndUpdate(cable.north(), Blocks.CHEST.defaultBlockState());
            PartHelper.setPart(level, cable, null, player, AEParts.GLASS_CABLE.item(AEColor.TRANSPARENT));
            var bus = PartHelper.setPart(level, cable, Direction.NORTH, player, parts.get(row).get());
            var left = ((IUpgradeableObject) bus).getUpgrades().addItems(card("c:ingots", "c:ingots/netherite"));
            check(parts.get(row).id().getPath() + " takes the card", left.isEmpty(), left.toString());

            var disk = cell();

            if (row == 0) {
                var inv = StorageCells.getCellInventory(disk, null);

                for (var item : MIXED)
                    inv.insert(AEItemKey.of(item), 8, Actionable.MODULATE, IActionSource.empty());

                inv.persist();
            } else {
                var chest = (Container) level.getBlockEntity(cable.north());

                for (int i = 0; i < MIXED.length; i++)
                    chest.setItem(i, new ItemStack(MIXED[i], 8));
            }

            // The storage bus network has no drive cell, so all it sees comes through the bus.
            if (row != 2)
                ((DriveBlockEntity) level.getBlockEntity(drive)).getInternalInventory().setItemDirect(0, disk);
        }
    }

    private static void verifyBuses(ServerLevel level) {
        var chest = (Container) level.getBlockEntity(base.offset(2, 0, 0).north());
        check("export bus sends only the tagged items", names(chest).equals("gold_ingot,iron_ingot"), names(chest));

        var source = (Container) level.getBlockEntity(base.offset(2, 0, 4).north());
        check("import bus leaves what the card keeps out", names(source).equals("diamond,dirt,netherite_ingot"), names(source));
        check("import bus moved the tagged items into the network", stored(level, base.offset(1, 0, 4)).equals("gold_ingot,iron_ingot"),
                stored(level, base.offset(1, 0, 4)));

        var seen = stored(level, base.offset(1, 0, 8));
        check("storage bus shows only the tagged items", seen.equals("gold_ingot,iron_ingot"), seen);
        var grid = ((IInWorldGridNodeHost) level.getBlockEntity(base.offset(1, 0, 8))).getGridNode(Direction.UP).getGrid();
        var inventory = grid.getStorageService().getInventory();
        long iron = inventory.insert(AEItemKey.of(Items.IRON_INGOT), 1, Actionable.SIMULATE, IActionSource.empty());
        long dirt = inventory.insert(AEItemKey.of(Items.DIRT), 1, Actionable.SIMULATE, IActionSource.empty());
        check("storage bus accepts tagged, refuses others", iron == 1 && dirt == 0, iron + "/" + dirt);
    }

    private static String stored(ServerLevel level, BlockPos drive) {
        var grid = ((IInWorldGridNodeHost) level.getBlockEntity(drive)).getGridNode(Direction.UP).getGrid();
        var out = new ArrayList<String>();

        for (var entry : grid.getStorageService().getInventory().getAvailableStacks())
            out.add(((AEItemKey) entry.getKey()).getId().getPath());

        return String.join(",", out.stream().sorted().toList());
    }

    private static String names(Container container) {
        var out = new java.util.TreeSet<String>();

        for (int i = 0; i < container.getContainerSize(); i++)
            if (!container.getItem(i).isEmpty())
                out.add(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(container.getItem(i).getItem()).getPath());

        return String.join(",", out);
    }

    private static void verifyCells() {
        cellTakes("blank card changes nothing", cell(card("", "")), "iron_ingot,gold_ingot,netherite_ingot,diamond,dirt");
        cellTakes("include + exclude", cell(card("c:ingots", "c:ingots/netherite")), "iron_ingot,gold_ingot");
        cellTakes("exclude only", cell(card("", "c:ingots")), "diamond,dirt");
        cellTakes("broken expression lets nothing in", cell(card("c:ingots &", "")), "");
        cellTakes("inverter flips the card", cell(card("c:ingots", ""), AEItems.INVERTER_CARD.stack()), "diamond,dirt");
        cellTakes("equal distribution still takes every match",
                cell(card("c:ingots", ""), AEItems.EQUAL_DISTRIBUTION_CARD.stack()), "iron_ingot,gold_ingot,netherite_ingot");

        var view = AEItems.VIEW_CELL.stack();
        ((ViewCellItem) view.getItem()).getUpgrades(view).addItems(card("c:gems", ""));
        var filter = ViewCellItem.createItemFilter(List.of(view));
        check("view cell filters the terminal", filter != null
                && filter.matchesFilter(AEItemKey.of(Items.DIAMOND), appeng.api.config.IncludeExclude.WHITELIST)
                && !filter.matchesFilter(AEItemKey.of(Items.DIRT), appeng.api.config.IncludeExclude.WHITELIST), String.valueOf(filter));

        Supplier<Item> portable = () -> AEItems.PORTABLE_ITEM_CELL1K.asItem();
        check("registered for portable cells", Upgrades.getMaxInstallable(TagCards.TAG_CARD.get(), portable.get()) == 1, "");
        check("not for the matter cannon", Upgrades.getMaxInstallable(TagCards.TAG_CARD.get(), AEItems.MATTER_CANNON.asItem()) == 0, "");
    }

    private static void cellTakes(String name, ItemStack disk, String expected) {
        var inv = StorageCells.getCellInventory(disk, null);
        var took = new ArrayList<String>();

        for (var item : MIXED)
            if (inv.insert(AEItemKey.of(item), 1, Actionable.SIMULATE, IActionSource.empty()) > 0)
                took.add(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).getPath());

        check("cell: " + name, String.join(",", took).equals(expected), String.join(",", took));
    }

    private static void type(Minecraft mc, String text) {
        for (char c : text.toCharArray())
            mc.screen.charTyped(c, 0);
    }

    private static void shot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), m -> {
        });
    }

    private static synchronized void check(String name, boolean ok, String detail) {
        if (!ok)
            failures++;

        REPORT.add((ok ? "PASS " : "FAIL ") + name + (ok || detail.isEmpty() ? "" : " - got: " + detail));
    }

    private static void finish(Minecraft mc) {
        finished = true;
        REPORT.add(failures == 0 ? "ALL PASS" : failures + " FAILED");

        try {
            Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-tagcard-check.txt"), REPORT);
        } catch (Exception e) {
            LOG.error("could not write the tag card report", e);
        }

        mc.stop();
    }
}
