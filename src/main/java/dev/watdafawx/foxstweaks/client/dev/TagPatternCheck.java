package dev.watdafawx.foxstweaks.client.dev;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Future;

import com.mojang.logging.LogUtils;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.IActionSource;
import appeng.api.parts.PartHelper;
import appeng.api.util.AEColor;
import appeng.client.gui.me.items.PatternEncodingTermScreen;
import appeng.core.definitions.AEParts;
import appeng.menu.MenuOpener;
import appeng.menu.SlotSemantics;
import appeng.menu.locator.MenuLocators;
import appeng.menu.me.items.PatternEncodingTermMenu;
import appeng.parts.encoding.EncodingMode;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.api.storage.StorageCells;
import appeng.blockentity.crafting.PatternProviderBlockEntity;
import appeng.blockentity.storage.DriveBlockEntity;
import appeng.core.definitions.AEBlocks;
import appeng.core.definitions.AEItems;
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.client.tagpattern.TagPatternScreen;
import dev.watdafawx.foxstweaks.tagpattern.TagPatternExpander;
import dev.watdafawx.foxstweaks.tagpattern.TagPatternRule;
import dev.watdafawx.foxstweaks.tagpattern.TagPatternRule.Mode;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import appeng.api.ids.AEComponents;
import appeng.api.implementations.items.IAEItemPowerStorage;
import appeng.parts.encoding.PatternEncodingLogic;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.fml.ModList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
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
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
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
 * Dev-only check of Tag Patterns; {@code build.bat runTagPatternCheck} (game dir {@code run-tagpattern/}: AE2, ExtendedAE,
 * AdvancedAE, JEI). Runs real AE2 crafts from one Tag Pattern, checks the other providers, then edits one in its screen.
 * Writes {@code foxstweaks-tagpattern-check.txt} and quits.
 */
public final class TagPatternCheck {
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();
    private static final List<String> REPORT = new ArrayList<>();
    private static boolean requested, finished;
    private static int tick, failures;
    private static BlockPos base;
    private static Future<ICraftingPlan> stripPlan, plankPlan;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(TagPatternCheck::onTick);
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
            mc.createWorldOpenFlows().createFreshLevel("tagpattern_" + System.currentTimeMillis(),
                    new LevelSettings("tagpattern", GameType.CREATIVE, false, Difficulty.PEACEFUL, true, rules, WorldDataConfiguration.DEFAULT),
                    new WorldOptions(1L, false, false),
                    access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                    mc.screen);
        }

        if (mc.player == null || mc.level == null) {
            // Kicked back to the menus mid-check: report that instead of sitting there.
            if (tick > 0) {
                check("still in the world at tick " + tick, false, String.valueOf(mc.screen));
                finish(mc);
            }

            return;
        }

        try {
            run(mc, tick++);
        } catch (Throwable t) {
            LOG.error("tag pattern check failed at tick {}", tick, t);
            check("no exception", false, t.toString());
            finish(mc);
        }
    }

    private static void run(Minecraft mc, int t) throws Exception {
        if (t == 60)
            server(mc, TagPatternCheck::build);
        else if (t == 160)
            server(mc, (level, player) -> providers(level));
        else if (t == 260)
            server(mc, (level, player) -> {
                stripPlan = plan(level, 0, Items.STRIPPED_SPRUCE_LOG, 3);
                plankPlan = plan(level, 1, Items.BIRCH_PLANKS, 8);
            });
        else if (t == 360)
            server(mc, (level, player) -> {
                submit(level, 0, stripPlan, "processing craft");
                submit(level, 1, plankPlan, "crafting craft");
            });
        else if (t == 560)
            server(mc, (level, player) -> {
                var chest = (Container) level.getBlockEntity(provider(0).north());
                check("the machine got the exact log asked for", contents(chest).equals("spruce_log x3"), contents(chest));
                long planks = stored(level, 1, Items.BIRCH_PLANKS);
                check("the assembler made birch planks from the tag pattern", planks >= 8, "stored " + planks);
                check("from birch logs only", stored(level, 1, Items.BIRCH_LOG) == 62 && stored(level, 1, Items.OAK_LOG) == 64,
                        stored(level, 1, Items.BIRCH_LOG) + "/" + stored(level, 1, Items.OAK_LOG));
                rules(level);
                player.getInventory().clearContent();
                player.getInventory().selected = 0;
                player.setItemInHand(InteractionHand.MAIN_HAND, processing(Items.MANGROVE_LOG, Items.STRIPPED_MANGROVE_LOG));
            });
        else if (t == 600)
            mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
        else if (t == 620) {
            check("right-click opens the editor", mc.screen instanceof TagPatternScreen, String.valueOf(mc.screen));
            move(mc, 4, 4);
        } else if (t == 640)
            shot(mc, "tagpattern-editor");
        else if (t == 650)
            // Over the tag button: one step on, then back.
            move(mc, mc.screen.width / 2.0, (mc.screen.height - 222) / 2.0 + 48);
        else if (t == 653)
            shot(mc, "tagpattern-tag-tooltip");
        else if (t == 655)
            scroll(mc, -1);
        else if (t == 665)
            shot(mc, "tagpattern-tag-scrolled");
        else if (t == 670)
            scroll(mc, 1);
        else if (t == 675)
            // Untick the first row.
            move(mc, (mc.screen.width - 304) / 2.0 + 16, (mc.screen.height - 222) / 2.0 + 89);
        else if (t == 680)
            button(mc, 0);
        else if (t == 682) {
            // Drag the corner out, then all the way back so the later clicks land as before.
            var screen = mc.screen;
            double cornerX = (screen.width + 304) / 2.0 - 4, cornerY = (screen.height + 222) / 2.0 - 4;
            screen.mouseClicked(cornerX, cornerY, 0);
            screen.mouseDragged(cornerX + 60, cornerY + 40, 0, 60, 40);
            screen.mouseReleased(cornerX + 60, cornerY + 40, 0);
        } else if (t == 686) {
            var screen = mc.screen;
            shot(mc, "tagpattern-resized");
            int wide = dev.watdafawx.foxstweaks.ClientConfig.TAG_PATTERN_WIDTH.get();
            int rows = dev.watdafawx.foxstweaks.ClientConfig.TAG_PATTERN_ROWS.get();
            check("dragging the corner resizes the editor", wide > 304 && rows > 5, wide + " wide, " + rows + " rows");
            double cornerX = (screen.width + wide) / 2.0 - 4, cornerY = (screen.height + 132 + rows * 18) / 2.0 - 4;
            screen.mouseClicked(cornerX, cornerY, 0);
            screen.mouseDragged(0, 0, 0, -cornerX, -cornerY);
            screen.mouseReleased(0, 0, 0);
        } else if (t == 687) {
            // "20 without a match" under the list jumps to those items.
            var spot = ((TagPatternScreen) mc.screen).devMissSpot();
            move(mc, spot[0], spot[1]);
        } else if (t == 688)
            shot(mc, "tagpattern-misses-hover");
        else if (t == 689)
            button(mc, 0);
        else if (t == 693) {
            shot(mc, "tagpattern-misses");
            check("the count jumps to the items without a match", ((TagPatternScreen) mc.screen).devFirstMiss() == 0,
                    "first row is miss " + ((TagPatternScreen) mc.screen).devFirstMiss());
            for (int i = 0; i < 40; i++)
                scroll(mc, 1); // one row a notch: back to the top
        } else if (t == 695) {
            shot(mc, "tagpattern-unticked");
            press(mc, "foxstweaks.tagpattern.save");
        } else if (t == 710) {
            check("save closes the editor", mc.screen == null, String.valueOf(mc.screen));
            server(mc, (level, player) -> {
                var rule = player.getMainHandItem().get(FoxsTweaksComponents.TAG_PATTERN.get());
                check("rule saved on the server's pattern", rule != null && rule.tag().equals("minecraft:logs")
                        && rule.excluded().size() == 1, String.valueOf(rule));
            });
        } else if (t == 720)
            mc.setScreen(new InventoryScreen(mc.player));
        else if (t == 730) {
            var screen = (AbstractContainerScreen<?>) mc.screen;
            var slot = screen.getMenu().slots.stream().filter(s -> s.getItem().has(FoxsTweaksComponents.TAG_PATTERN.get())).findFirst()
                    .orElseThrow();
            move(mc, screen.getGuiLeft() + slot.x + 8, screen.getGuiTop() + slot.y + 8);
        } else if (t == 750) {
            shot(mc, "tagpattern-tooltip");
            var lines = net.minecraft.client.gui.screens.Screen.getTooltipFromItem(mc, mc.player.getMainHandItem()).stream()
                    .map(net.minecraft.network.chat.Component::getString).toList();
            check("tooltip says what it covers", lines.stream().anyMatch(l -> l.startsWith("Tag Pattern: #minecraft:logs")),
                    String.valueOf(lines));
        } else if (t == 760) {
            mc.player.closeContainer();
            server(mc, (level, player) -> player.setItemInHand(InteractionHand.MAIN_HAND, planks()));
        } else if (t == 780)
            mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
        else if (t == 790)
            move(mc, 4, 4);
        else if (t == 800) {
            check("crafting patterns open it too", mc.screen instanceof TagPatternScreen, String.valueOf(mc.screen));
            shot(mc, "tagpattern-crafting");
        } else if (t == 810) {
            mc.screen.onClose();
            server(mc, TagPatternCheck::placeTerminal);
        } else if (t == 840)
            server(mc, TagPatternCheck::openTerminal);
        else if (t == 850) {
            move(mc, 4, 4);
        } else if (t == 870) {
            shot(mc, "tagpattern-terminal");
            var button = hash(mc);
            check("the encoding terminal has the # button", button != null, String.valueOf(mc.screen));
            move(mc, button.getX() + 4, button.getY() + 4);
        } else if (t == 890)
            shot(mc, "tagpattern-terminal-hover");
        else if (t == 895)
            button(mc, 0);
        else if (t == 940) {
            check("# encodes and opens the editor", mc.screen instanceof TagPatternScreen, String.valueOf(mc.screen));
            move(mc, 4, 4);
        } else if (t == 960) {
            shot(mc, "tagpattern-from-terminal");
            press(mc, "foxstweaks.tagpattern.save");
        } else if (t == 990) {
            check("save returns to the terminal", mc.screen instanceof PatternEncodingTermScreen<?>, String.valueOf(mc.screen));
            server(mc, (level, player) -> {
                var encoded = ((PatternEncodingTermMenu) player.containerMenu).getSlots(SlotSemantics.ENCODED_PATTERN).getFirst().getItem();
                var rule = encoded.get(FoxsTweaksComponents.TAG_PATTERN.get());
                check("the terminal's pattern is now a tag pattern", rule != null && rule.tag().equals("minecraft:logs"),
                        encoded + " " + rule);
            });
        } else if (t == 1010)
            // Re-encoding through the button keeps the rule that was there.
            button(mc, 0);
        else if (t == 1000)
            move(mc, hash(mc).getX() + 4, hash(mc).getY() + 4);
        else if (t == 1050) {
            check("# again opens it again", mc.screen instanceof TagPatternScreen, String.valueOf(mc.screen));
            mc.screen.onClose();
        } else if (t == 1070)
            ((PatternEncodingTermMenu) mc.player.containerMenu).setMode(EncodingMode.PROCESSING);
        else if (t == 1090)
            move(mc, hash(mc).getX() + 4, hash(mc).getY() + 4);
        else if (t == 1110) {
            shot(mc, "tagpattern-terminal-processing");
            button(mc, 0);
        } else if (t == 1160) {
            check("# works in processing mode", mc.screen instanceof TagPatternScreen, String.valueOf(mc.screen));
            move(mc, 4, 4);
        } else if (t == 1180) {
            shot(mc, "tagpattern-from-processing");
            press(mc, "foxstweaks.tagpattern.save");
        } else if (t == 1200)
            server(mc, (level, player) -> {
                var encoded = ((PatternEncodingTermMenu) player.containerMenu).getSlots(SlotSemantics.ENCODED_PATTERN).getFirst().getItem();
                check("and makes a processing tag pattern", AEItems.PROCESSING_PATTERN.is(encoded)
                        && encoded.has(FoxsTweaksComponents.TAG_PATTERN.get()), encoded.toString());
            });
        else if (t == 1210) {
            mc.screen.onClose();
            server(mc, (level, player) -> player.setItemInHand(InteractionHand.MAIN_HAND, cables()));
        } else if (t == 1240)
            mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
        else if (t == 1250)
            move(mc, 4, 4);
        else if (t == 1270) {
            shot(mc, "tagpattern-dye-default");
            press(mc, "foxstweaks.tagpattern.save");
        } else if (t == 1290)
            server(mc, (level, player) -> {
                var rule = player.getMainHandItem().get(FoxsTweaksComponents.TAG_PATTERN.get());
                check("cables + dye starts on the dye", rule != null && rule.item().equals("minecraft:red_dye")
                        && rule.tag().equals("c:dyes"), String.valueOf(rule));
                check("and covers all sixteen colours", rule != null
                        && TagPatternExpander.patterns(player.getMainHandItem(), rule, level).size() == 16, "");
            });
        else if (t == 1300 && ModList.get().isLoaded("wcwt"))
            server(mc, TagPatternCheck::giveWcwt);
        else if (t == 1340 && ModList.get().isLoaded("wcwt"))
            mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
        else if ((t == 1360 || t == 1370 || t == 1380) && ModList.get().isLoaded("wcwt")) {
            int step = (t - 1360) / 10;
            server(mc, (level, player) -> fillWcwt(player, step));
        }
        else if (t == 1390 && ModList.get().isLoaded("wcwt")) {
            // WCWT puts its first-time tutorial over the terminal.
            if (mc.screen != null && mc.screen.getClass().getName().endsWith("WcwtPracticeGuideScreen"))
                mc.screen.onClose();
        } else if (t == 1400 && ModList.get().isLoaded("wcwt")) {
            var hash = mc.screen == null ? null : hash(mc);
            check("WCWT has the # button", hash != null, String.valueOf(mc.screen));
            shot(mc, "tagpattern-wcwt");

            if (hash != null)
                hash.onPress();
        } else if (t == 1440 && ModList.get().isLoaded("wcwt")) {
            check("WCWT: # opens the editor", mc.screen instanceof TagPatternScreen, String.valueOf(mc.screen));
            shot(mc, "tagpattern-wcwt-editor");

            if (mc.screen instanceof TagPatternScreen)
                press(mc, "foxstweaks.tagpattern.save");
        } else if (t == 1470 && ModList.get().isLoaded("wcwt"))
            server(mc, (level, player) -> {
                var found = player.containerMenu.slots.stream().map(s -> s.getItem())
                        .filter(s -> s.has(FoxsTweaksComponents.TAG_PATTERN.get())).map(String::valueOf).toList();
                check("WCWT keeps the tag pattern, not uploaded", !found.isEmpty(), found.toString());
            });
        else if (t == 1480) {
            mc.setScreen(null);
            bigPack(mc);
            finish(mc);
        }
    }

    /** A linked, charged WCWT in the hand, and an access point on the terminal's cable. */
    private static void giveWcwt(ServerLevel level, ServerPlayer player) {
        player.closeContainer();
        BlockPos point = base.offset(0, 2, 0);
        level.setBlockAndUpdate(point, AEBlocks.WIRELESS_ACCESS_POINT.block().defaultBlockState()
                .setValue(BlockStateProperties.FACING, Direction.UP));
        var item = BuiltInRegistries.ITEM.get(ResourceLocation.parse("wcwt:wireless_comprehensive_work_terminal"));
        var stack = new ItemStack(item);
        stack.set(AEComponents.WIRELESS_LINK_TARGET, GlobalPos.of(level.dimension(), point));
        ((IAEItemPowerStorage) item).injectAEPower(stack, 1_000_000_000, Actionable.MODULATE);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
    }

    /**
     * Processing "oak log -> stripped oak log" with blank patterns, set straight into the terminal's own logic. One
     * change a time: WCWT writes each into the held item's tag, and several in a tick race the packet that sends it.
     */
    private static void fillWcwt(ServerPlayer player, int step) {
        try {
            var menu = player.containerMenu;
            var field = menu.getClass().getDeclaredField("patternEncodingLogic");
            field.setAccessible(true);
            var logic = (PatternEncodingLogic) field.get(menu);

            if (step == 0) {
                menu.getClass().getMethod("setPatternEncodingMode", EncodingMode.class).invoke(menu, EncodingMode.PROCESSING);
                logic.getBlankPatternInv().addItems(AEItems.BLANK_PATTERN.stack(4));
            } else if (step == 1) {
                logic.getEncodedInputInv().setStack(0, one(Items.OAK_LOG));
            } else {
                logic.getEncodedOutputInv().setStack(0, one(Items.STRIPPED_OAK_LOG));
            }
        } catch (ReflectiveOperationException e) {
            check("WCWT menu as expected", false, e.toString());
        }
    }

    /** As many crafting recipes as a big pack has: opening the editor must not search them once per tagged item. */
    private static void bigPack(Minecraft mc) {
        var manager = mc.level.getRecipeManager();
        var all = new ArrayList<RecipeHolder<?>>();

        // Ahead of the real ones, so that every search has to pass them.
        for (int i = 0; i < 50_000; i++)
            all.add(new RecipeHolder<>(ResourceLocation.fromNamespaceAndPath("foxstweaks", "dummy_" + i),
                    new ShapelessRecipe("", CraftingBookCategory.MISC, new ItemStack(Items.BEDROCK),
                            NonNullList.of(Ingredient.EMPTY, Ingredient.of(Items.BARRIER)))));

        all.addAll(manager.getRecipes());
        manager.replaceRecipes(all);
        // Patterns no earlier step used: their answers must not be cached already.
        opens(mc, "crafting", planks(Items.BIRCH_LOG, Items.BIRCH_PLANKS));
        opens(mc, "processing", processing(Items.RAW_COPPER, Items.COPPER_INGOT));
    }

    private static void opens(Minecraft mc, String name, ItemStack pattern) {
        long started = System.nanoTime();
        mc.setScreen(new TagPatternScreen(() -> pattern, rule -> {
        }, null));
        long ms = (System.nanoTime() - started) / 1_000_000;
        check("opens quickly with 50,000 recipes: " + name, ms < 100, ms + " ms");
        mc.setScreen(null);
    }

    private static AbstractButton hash(Minecraft mc) {
        return mc.screen.children().stream().filter(c -> c instanceof AbstractButton b && b.visible
                && b.getMessage().getString().equals("#")).map(c -> (AbstractButton) c).findFirst().orElse(null);
    }

    /** A pattern encoding terminal on the first network, set to processing "oak log -> stripped oak log". */
    private static void placeTerminal(ServerLevel level, ServerPlayer player) {
        BlockPos cable = base.offset(0, 1, 0);
        PartHelper.setPart(level, cable, null, player, AEParts.GLASS_CABLE.item(AEColor.TRANSPARENT));
        PartHelper.setPart(level, cable, Direction.NORTH, player, AEParts.PATTERN_ENCODING_TERMINAL.get());
        player.teleportTo(level, cable.getX() + 0.5, cable.getY() - 1, cable.getZ() - 1.5, 0f, 0f);
    }

    private static void openTerminal(ServerLevel level, ServerPlayer player) {
        BlockPos cable = base.offset(0, 1, 0);
        var part = PartHelper.getPart(AEParts.PATTERN_ENCODING_TERMINAL.get(), level, cable, Direction.NORTH);
        MenuOpener.open(PatternEncodingTermMenu.TYPE, player, MenuLocators.forPart(part));
        var menu = (PatternEncodingTermMenu) player.containerMenu;
        menu.getSlots(SlotSemantics.BLANK_PATTERN).getFirst().set(AEItems.BLANK_PATTERN.stack(4));
        menu.setMode(EncodingMode.PROCESSING);
        menu.getProcessingInputSlots()[0].set(new ItemStack(Items.OAK_LOG));
        menu.getProcessingOutputSlots()[0].set(new ItemStack(Items.STRIPPED_OAK_LOG));
    }

    // --- patterns ---

    private static GenericStack one(Item item) {
        return new GenericStack(AEItemKey.of(item), 1);
    }

    private static ItemStack processing(Item in, Item out) {
        return PatternDetailsHelper.encodeProcessingPattern(List.of(one(in)), List.of(one(out)));
    }

    private static ItemStack tagged(ItemStack pattern, Item item, String tag, Mode mode, String... excluded) {
        pattern.set(FoxsTweaksComponents.TAG_PATTERN.get(),
                new TagPatternRule(BuiltInRegistries.ITEM.getKey(item).toString(), tag, mode, List.of(excluded)));
        return pattern;
    }

    /** Eight fluix smart cables round a red dye. */
    private static ItemStack cables() {
        var cable = AEParts.SMART_CABLE.item(AEColor.TRANSPARENT).asItem();
        var grid = new ItemStack[9];

        for (int i = 0; i < 9; i++)
            grid[i] = new ItemStack(i == 4 ? Items.RED_DYE : cable);

        var level = Minecraft.getInstance().getSingleplayerServer().overworld();
        var recipe = level.getRecipeManager()
                .getRecipeFor(RecipeType.CRAFTING, CraftingInput.of(3, 3, java.util.Arrays.asList(grid)), level).orElseThrow();
        return PatternDetailsHelper.encodeCraftingPattern(recipe, grid,
                recipe.value().getResultItem(level.registryAccess()).copy(), false, false);
    }

    private static ItemStack planks() {
        return planks(Items.OAK_LOG, Items.OAK_PLANKS);
    }

    private static ItemStack planks(Item log, Item planks) {
        var grid = new ItemStack[9];
        java.util.Arrays.fill(grid, ItemStack.EMPTY);
        grid[0] = new ItemStack(log);
        var level = Minecraft.getInstance().getSingleplayerServer().overworld();
        var recipe = level.getRecipeManager()
                .getRecipeFor(RecipeType.CRAFTING, CraftingInput.of(3, 3, java.util.Arrays.asList(grid)), level).orElseThrow();
        return PatternDetailsHelper.encodeCraftingPattern(recipe, grid, new ItemStack(planks, 4), false, false);
    }

    private static void rules(ServerLevel level) {
        rule(level, "auto reads stripping off the example", tagged(processing(Items.MANGROVE_LOG, Items.STRIPPED_MANGROVE_LOG),
                Items.MANGROVE_LOG, "minecraft:logs", Mode.AUTO), Mode.AXE, "stripped_spruce_log", "stripped_crimson_stem");
        rule(level, "auto follows smelting recipes", tagged(processing(Items.RAW_IRON, Items.IRON_INGOT),
                Items.RAW_IRON, "c:raw_materials", Mode.AUTO), Mode.RECIPE, "gold_ingot", "copper_ingot");
        rule(level, "matching names", tagged(processing(Items.IRON_INGOT, Items.IRON_NUGGET),
                Items.IRON_INGOT, "c:ingots", Mode.NAME), Mode.NAME, "gold_nugget");
        rule(level, "same output for all", tagged(processing(Items.OAK_LOG, Items.CHARCOAL),
                Items.OAK_LOG, "minecraft:logs_that_burn", Mode.SAME), Mode.SAME, "charcoal");
        var skipping = tagged(processing(Items.OAK_LOG, Items.STRIPPED_OAK_LOG), Items.OAK_LOG, "minecraft:logs", Mode.AUTO,
                "minecraft:spruce_log");
        var made = TagPatternExpander.patterns(skipping, skipping.get(FoxsTweaksComponents.TAG_PATTERN.get()), level).stream()
                .map(p -> output(PatternDetailsHelper.decodePattern(p, level))).toList();
        check("unticked items are left out", made.contains("stripped_oak_log") && !made.contains("stripped_spruce_log"),
                String.valueOf(made));
    }

    private static void rule(ServerLevel level, String name, ItemStack stack, Mode expected, String... outputs) {
        var result = TagPatternExpander.expand(stack, stack.get(FoxsTweaksComponents.TAG_PATTERN.get()), level);
        var made = result.entries().stream().map(e -> BuiltInRegistries.ITEM.getKey(e.output().getItem()).getPath()).toList();
        check(name, result.used() == expected && made.containsAll(List.of(outputs)), result.used() + " " + made);
    }

    private static String output(IPatternDetails details) {
        return ((AEItemKey) details.getOutputs().getFirst().what()).getId().getPath();
    }

    // --- world ---

    private static BlockPos drive(int row) {
        return base.offset(1, 0, row * 4);
    }

    private static BlockPos provider(int row) {
        return base.offset(3, 0, row * 4);
    }

    /** energy cell | drive | crafting storage | pattern provider, with a chest (row 0) or an assembler (row 1) north. */
    private static void build(ServerLevel level, ServerPlayer player) {
        base = player.blockPosition().offset(3, 0, 3);

        for (int row = 0; row < 2; row++) {
            level.setBlockAndUpdate(base.offset(0, 0, row * 4), AEBlocks.CREATIVE_ENERGY_CELL.block().defaultBlockState());
            level.setBlockAndUpdate(drive(row), AEBlocks.DRIVE.block().defaultBlockState());
            level.setBlockAndUpdate(base.offset(2, 0, row * 4), AEBlocks.CRAFTING_STORAGE_4K.block().defaultBlockState());
            level.setBlockAndUpdate(provider(row), AEBlocks.PATTERN_PROVIDER.block().defaultBlockState());
            level.setBlockAndUpdate(provider(row).north(), row == 0 ? Blocks.CHEST.defaultBlockState()
                    : AEBlocks.MOLECULAR_ASSEMBLER.block().defaultBlockState());

            var disk = AEItems.ITEM_CELL_64K.stack();
            var inv = StorageCells.getCellInventory(disk, null);

            for (var item : new Item[] {Items.OAK_LOG, Items.BIRCH_LOG, Items.SPRUCE_LOG})
                inv.insert(AEItemKey.of(item), 64, Actionable.MODULATE, IActionSource.empty());

            inv.persist();
            ((DriveBlockEntity) level.getBlockEntity(drive(row))).getInternalInventory().setItemDirect(0, disk);
        }
    }

    private static void providers(ServerLevel level) {
        var strip = tagged(processing(Items.OAK_LOG, Items.STRIPPED_OAK_LOG), Items.OAK_LOG, "minecraft:logs", Mode.AUTO);
        var planks = tagged(planks(), Items.OAK_LOG, "minecraft:logs", Mode.AUTO);

        for (int row = 0; row < 2; row++) {
            var logic = ((PatternProviderBlockEntity) level.getBlockEntity(provider(row))).getLogic();
            logic.getPatternInv().addItems(row == 0 ? strip.copy() : planks.copy());
            var outputs = logic.getAvailablePatterns().stream().map(TagPatternCheck::output).distinct().toList();
            check("AE2 provider: one slot, many patterns (" + (row == 0 ? "processing" : "crafting") + ")",
                    outputs.size() >= 8 && outputs.contains(row == 0 ? "stripped_spruce_log" : "birch_planks"),
                    String.valueOf(outputs));
        }

        other(level, "advanced_ae:adv_pattern_provider", base.offset(0, 0, 10), strip.copy());
        other(level, "extendedae:assembler_matrix_pattern", base.offset(4, 0, 10), planks.copy());
    }

    /** Providers that are not AE2's own class, reached by reflection so this compiles without their mods. */
    private static void other(ServerLevel level, String id, BlockPos pos, ItemStack pattern) {
        var block = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(id));

        if (block.isEmpty()) {
            check(id + " installed", false, "missing from run-tagpattern/mods");
            return;
        }

        level.setBlockAndUpdate(pos, block.get().defaultBlockState());

        try {
            Object holder = level.getBlockEntity(pos);
            var matrix = id.startsWith("extendedae");

            if (!matrix)
                holder = holder.getClass().getMethod("getLogic").invoke(holder);

            var slots = holder.getClass().getMethod(matrix ? "getPatternInventory" : "getPatternInv").invoke(holder);
            ((appeng.api.inventories.InternalInventory) slots).addItems(pattern);

            if (matrix)
                holder.getClass().getMethod("updatePatterns").invoke(holder);

            var patterns = (List<?>) holder.getClass().getMethod("getAvailablePatterns").invoke(holder);
            check(id + ": one slot, many patterns", patterns.size() >= 8, String.valueOf(patterns.size()));
        } catch (ReflectiveOperationException e) {
            check(id, false, e.toString());
        }
    }

    private static appeng.api.networking.IGrid grid(ServerLevel level, int row) {
        return ((IInWorldGridNodeHost) level.getBlockEntity(drive(row))).getGridNode(net.minecraft.core.Direction.UP).getGrid();
    }

    private static Future<ICraftingPlan> plan(ServerLevel level, int row, Item item, int amount) {
        var source = IActionSource.ofMachine((IActionHost) level.getBlockEntity(drive(row)));
        return grid(level, row).getCraftingService().beginCraftingCalculation(level, () -> source, AEItemKey.of(item), amount,
                CalculationStrategy.REPORT_MISSING_ITEMS);
    }

    private static void submit(ServerLevel level, int row, Future<ICraftingPlan> future, String name) {
        try {
            var plan = future.get();
            var source = IActionSource.ofMachine((IActionHost) level.getBlockEntity(drive(row)));
            var result = grid(level, row).getCraftingService().submitJob(plan, null, null, false, source);
            check(name + " is planned and accepted", result.successful(),
                    result.errorCode() + " missing " + plan.missingItems());
        } catch (Exception e) {
            check(name, false, e.toString());
        }
    }

    private static long stored(ServerLevel level, int row, Item item) {
        return grid(level, row).getStorageService().getInventory().getAvailableStacks().get(AEItemKey.of(item));
    }

    private static String contents(Container container) {
        var out = new ArrayList<String>();

        for (int i = 0; i < container.getContainerSize(); i++) {
            var stack = container.getItem(i);

            if (!stack.isEmpty())
                out.add(BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath() + " x" + stack.getCount());
        }

        return String.join(",", out);
    }

    // --- harness ---

    private interface OnServer {
        void run(ServerLevel level, ServerPlayer player);
    }

    private static void server(Minecraft mc, OnServer task) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> {
            try {
                task.run(server.overworld(), server.getPlayerList().getPlayers().get(0));
            } catch (Throwable t) {
                LOG.error("tag pattern check: server task failed", t);
                check("server task", false, t.toString());
            }
        });
    }

    private static void press(Minecraft mc, String key) {
        var label = net.minecraft.network.chat.Component.translatable(key).getString();
        var button = mc.screen.children().stream().filter(c -> c instanceof AbstractButton b
                && b.getMessage().getString().equals(label)).map(c -> (AbstractButton) c).findFirst().orElseThrow();
        button.onPress();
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
            Files.write(mc.gameDirectory.toPath().resolve("foxstweaks-tagpattern-check.txt"), REPORT);
        } catch (Exception e) {
            LOG.error("could not write the tag pattern report", e);
        }

        mc.stop();
    }
}
