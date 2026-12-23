package dev.watdafawx.foxstweaks.client.dev;

import dev.watdafawx.foxstweaks.client.kit.FoxKit;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.ClientConfig.SpawnWardThemeMode;
import dev.watdafawx.foxstweaks.FoxsTweaksItems;
import dev.watdafawx.foxstweaks.anchor.OpenAnchorGuiPayload;
import dev.watdafawx.foxstweaks.anchor.SpawnDummyEvents;
import dev.watdafawx.foxstweaks.attribute.AttributeDial;
import dev.watdafawx.foxstweaks.client.AttributeDialClient;
import dev.watdafawx.foxstweaks.client.AttributeDialScreen;
import dev.watdafawx.foxstweaks.client.DataWorkbenchScreen;
import dev.watdafawx.foxstweaks.client.EntityMonitorScreen;
import dev.watdafawx.foxstweaks.client.HologramAssetScreen;
import dev.watdafawx.foxstweaks.client.HologramAudioScreen;
import dev.watdafawx.foxstweaks.client.HologramAudioSettingsScreen;
import dev.watdafawx.foxstweaks.client.HologramCreatorScreen;
import dev.watdafawx.foxstweaks.client.HologramNearbyScreen;
import dev.watdafawx.foxstweaks.client.HologramPickerScreen;
import dev.watdafawx.foxstweaks.client.HologramScreen;
import dev.watdafawx.foxstweaks.client.HologramSkyMaskScreen;
import dev.watdafawx.foxstweaks.client.HologramTrimScreen;
import dev.watdafawx.foxstweaks.client.PerfOverlayScreen;
import dev.watdafawx.foxstweaks.client.SpawnAnchorScreen;
import dev.watdafawx.foxstweaks.client.ToggleScreen;
import dev.watdafawx.foxstweaks.client.asset.HologramAssetFit;
import dev.watdafawx.foxstweaks.client.asset.HologramAssetImport;
import dev.watdafawx.foxstweaks.client.datawb.RecipeStudioScreen;
import dev.watdafawx.foxstweaks.client.perf.FpsProfiler;
import dev.watdafawx.foxstweaks.client.perf.FpsReportScreen;
import dev.watdafawx.foxstweaks.client.tagbus.TagBusEditorScreen;
import dev.watdafawx.foxstweaks.client.tagbus.TagBusScreenAccess;
import dev.watdafawx.foxstweaks.client.terraform.BiomeWandScreen;
import dev.watdafawx.foxstweaks.client.terraform.FlattenWandScreen;
import dev.watdafawx.foxstweaks.enchant.EnchantToggle;
import dev.watdafawx.foxstweaks.hologram.HologramAudioMod;
import dev.watdafawx.foxstweaks.hologram.HologramOpenPayload;
import dev.watdafawx.foxstweaks.hologram.HologramSpec;
import dev.watdafawx.foxstweaks.hologram.Holograms;
import dev.watdafawx.foxstweaks.hologram.asset.AssetLimits;
import dev.watdafawx.foxstweaks.terraform.BiomeWandConfig;
import dev.watdafawx.foxstweaks.terraform.BiomeWandItem;
import dev.watdafawx.foxstweaks.terraform.FlattenWandConfig;
import dev.watdafawx.foxstweaks.terraform.FlattenWandItem;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Dev-only preview & smoke check for the five GUI-kit restyled screens ({@link AttributeDialScreen},
 * {@link SpawnAnchorScreen}, {@link ToggleScreen}, {@link FlattenWandScreen}, {@link BiomeWandScreen}).
 *
 * <p>Run on rig via {@code build.bat runGuiKitPreview -Pbefore} (Step 0 baseline shots) and
 * {@code build.bat runGuiKitPreview} (LIGHT & DARK after shots + scale 2/3 layout bounds checks).
 * Writes {@code run-guikit/foxstweaks-guikit-check.txt} and screenshots into {@code run-guikit/screenshots/}.
 */
public final class GuiKitPreviewCheck {
    private static final Logger LOG = LogUtils.getLogger();
    private static final ResourceLocation REACH = BuiltInRegistries.ATTRIBUTE.getKey(Attributes.BLOCK_INTERACTION_RANGE.value());
    private static final ResourceLocation DAMAGE = BuiltInRegistries.ATTRIBUTE.getKey(Attributes.ATTACK_DAMAGE.value());
    private static final ResourceLocation MENDING = Enchantments.MENDING.location();
    private static final ResourceLocation GEAR_MOD_1 = ResourceLocation.fromNamespaceAndPath("foxstweaks", "guikit/reach");
    private static final ResourceLocation GEAR_MOD_2 = ResourceLocation.fromNamespaceAndPath("foxstweaks", "guikit/dmg");
    private static final ResourceLocation GEAR_MOD_3 = ResourceLocation.fromNamespaceAndPath("foxstweaks", "guikit/hp");
    private static final ResourceLocation GEAR_MOD_4 = ResourceLocation.fromNamespaceAndPath("foxstweaks", "guikit/armor");

    private record Step(int waitTicks, Runnable run) {
    }

    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> REPORT = new ArrayList<>();
    private static int failures;
    private static boolean worldRequested;
    private static int tick;
    private static int nextAt;
    private static int index;
    private static int anchorDummyId;
    private static HologramSpec previewHologram;
    private static HologramScreen previewHoloEditor;
    private static DataWorkbenchScreen previewWorkbench;

    public static void install() {
        NeoForge.EVENT_BUS.addListener(GuiKitPreviewCheck::onTick);
        scenarios(Boolean.getBoolean("foxstweaks.guiKitPreview.before"));
    }

    private static void scenarios(boolean beforeMode) {
        // ---- Setup world, window 1920x1080, GUI scale 3, fake player state ----
        add(40, () -> {
            Minecraft mc = Minecraft.getInstance();
            try {
                mc.getWindow().setWindowed(1920, 1080);
            } catch (Throwable ignored) {
            }
            mc.options.guiScale().set(3);
            mc.options.hideGui = false;
            mc.options.tutorialStep = net.minecraft.client.tutorial.TutorialSteps.NONE;
            mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
            mc.resizeDisplay();

            anchorDummyId = onServer(p -> {
                ServerLevel level = p.serverLevel();
                level.setDayTime(6000);
                p.setGameMode(GameType.CREATIVE);
                p.teleportTo(level, 0.5, -60.0, 4.5, 0f, 15f);

                // 1) Attribute Dial fake gear + active dials
                p.getAttribute(Attributes.BLOCK_INTERACTION_RANGE).addOrUpdateTransientModifier(
                        new AttributeModifier(GEAR_MOD_1, 100.0, AttributeModifier.Operation.ADD_VALUE));
                p.getAttribute(Attributes.ATTACK_DAMAGE).addOrUpdateTransientModifier(
                        new AttributeModifier(GEAR_MOD_2, 24.0, AttributeModifier.Operation.ADD_VALUE));
                p.getAttribute(Attributes.MAX_HEALTH).addOrUpdateTransientModifier(
                        new AttributeModifier(GEAR_MOD_3, 20.0, AttributeModifier.Operation.ADD_VALUE));
                p.getAttribute(Attributes.ARMOR).addOrUpdateTransientModifier(
                        new AttributeModifier(GEAR_MOD_4, 12.0, AttributeModifier.Operation.ADD_VALUE));
                AttributeDial.set(p, REACH, 0.50);
                AttributeDial.set(p, DAMAGE, 0.75);

                // 2) Spawn Anchor dummy near the player
                ArmorStand dummy = EntityType.ARMOR_STAND.create(level);
                dummy.moveTo(0.5, -60.0, 8.5, 180f, 0f);
                dummy.setShowArms(true);
                dummy.setInvulnerable(true);
                SpawnDummyEvents.initDummy(level, dummy, "guikit_anchor", true, 2, p);
                level.addFreshEntity(dummy);

                // 3) Enchanted gear for ToggleScreen
                var reg = p.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
                ItemStack sword = new ItemStack(Items.NETHERITE_SWORD);
                sword.set(DataComponents.CUSTOM_NAME, Component.literal("Dawnbreaker"));
                sword.enchant(reg.getOrThrow(Enchantments.SHARPNESS), 5);
                sword.enchant(reg.getOrThrow(Enchantments.UNBREAKING), 3);
                sword.enchant(reg.getOrThrow(Enchantments.MENDING), 1);
                sword.enchant(reg.getOrThrow(Enchantments.FIRE_ASPECT), 2);
                sword.enchant(reg.getOrThrow(Enchantments.LOOTING), 3);
                sword.enchant(reg.getOrThrow(Enchantments.SWEEPING_EDGE), 3);
                EnchantToggle.setEnabled(sword, p.registryAccess(), MENDING, false);
                p.setItemSlot(EquipmentSlot.MAINHAND, sword);

                ItemStack pick = new ItemStack(Items.NETHERITE_PICKAXE);
                pick.enchant(reg.getOrThrow(Enchantments.EFFICIENCY), 5);
                pick.enchant(reg.getOrThrow(Enchantments.FORTUNE), 3);
                pick.enchant(reg.getOrThrow(Enchantments.UNBREAKING), 3);
                pick.enchant(reg.getOrThrow(Enchantments.SILK_TOUCH), 1);
                EnchantToggle.setEnabled(pick, p.registryAccess(), Enchantments.SILK_TOUCH.location(), false);
                p.setItemSlot(EquipmentSlot.OFFHAND, pick);

                ItemStack helm = new ItemStack(Items.NETHERITE_HELMET);
                helm.enchant(reg.getOrThrow(Enchantments.PROTECTION), 4);
                helm.enchant(reg.getOrThrow(Enchantments.RESPIRATION), 3);
                helm.enchant(reg.getOrThrow(Enchantments.AQUA_AFFINITY), 1);
                p.setItemSlot(EquipmentSlot.HEAD, helm);

                // 4) World state for Tick Monitor, FPS Report and Hologram screens
                for (int i = 0; i < 16; i++) {
                    level.setBlockAndUpdate(new BlockPos(-4 + (i % 8) * 2, -60, 10 + (i / 8) * 2), Blocks.CHEST.defaultBlockState());
                    level.setBlockAndUpdate(new BlockPos(-4 + (i % 8) * 2, -60, 14 + (i / 8) * 2), Blocks.HOPPER.defaultBlockState());
                }
                for (int i = 0; i < 4; i++) {
                    var pig = EntityType.PIG.create(level);
                    if (pig != null) {
                        pig.moveTo(-2.5 + i * 2.0, -60.0, 9.5, 0f, 0f);
                        level.addFreshEntity(pig);
                    }
                }
                p.server.getCommands().performPrefixedCommand(
                        p.createCommandSourceStack().withPermission(4),
                        "foxstweaks hologram add minecraft:amethyst_block");
                p.server.getCommands().performPrefixedCommand(
                        p.createCommandSourceStack().withPermission(4),
                        "foxstweaks hologram add minecraft:diamond_block");
                var holos = Holograms.list(level);
                if (!holos.isEmpty())
                    previewHologram = holos.get(0);

                return dummy.getId();
            });
            FpsProfiler.start(1, false);
        });

        // ==== 1. AttributeDialScreen ====
        if (beforeMode) {
            add(15, () -> Minecraft.getInstance().setScreen(new AttributeDialScreen(null)));
            add(15, () -> {
                var mc = Minecraft.getInstance();
                check("AttributeDialScreen opened", mc.screen instanceof AttributeDialScreen, String.valueOf(mc.screen));
                if (mc.screen instanceof AttributeDialScreen s) {
                    s.devScrollTo(REACH);
                    var pt = s.devRowPoint(REACH);
                    if (pt != null)
                        s.mouseClicked(pt[0], pt[1], 0);
                }
            });
            add(6, () -> {
                shot("attribute-dial-before.png");
                if (Minecraft.getInstance().screen instanceof AttributeDialScreen s) {
                    check("AttributeDialScreen has preset chips", s.devChips().size() == 5, "chips=" + s.devChips().size());
                    Button chip = s.devChips().get(1);
                    s.mouseClicked(chip.getX() + chip.getWidth() / 2.0, chip.getY() + chip.getHeight() / 2.0, 0);
                }
            });
            add(10, () -> {
                Double r = onServer(p -> AttributeDial.ratios(p).get(REACH));
                check("AttributeDialScreen 25% chip responded", r != null && Math.abs(r - 0.25) < 0.01, "ratio=" + r);
                Minecraft.getInstance().setScreen(null);
            });
        } else {
            add(15, () -> {
                setTheme(SpawnWardThemeMode.LIGHT);
                Minecraft.getInstance().setScreen(new AttributeDialScreen(null));
            });
            add(15, () -> {
                var mc = Minecraft.getInstance();
                check("AttributeDialScreen opened (LIGHT)", mc.screen instanceof AttributeDialScreen, String.valueOf(mc.screen));
                if (mc.screen instanceof AttributeDialScreen s) {
                    s.devScrollTo(REACH);
                    var pt = s.devRowPoint(REACH);
                    if (pt != null)
                        s.mouseClicked(pt[0], pt[1], 0);
                    checkWidgetsInBounds("AttributeDialScreen scale 3", s);
                }
            });
            add(6, () -> {
                shot("attribute-dial-after-light.png");
                setScale(2);
            });
            add(6, () -> {
                if (Minecraft.getInstance().screen instanceof AttributeDialScreen s)
                    checkWidgetsInBounds("AttributeDialScreen scale 2", s);
                setScale(3);
                setTheme(SpawnWardThemeMode.DARK);
                Minecraft.getInstance().setScreen(new AttributeDialScreen(null));
            });
            add(15, () -> {
                if (Minecraft.getInstance().screen instanceof AttributeDialScreen s) {
                    s.devScrollTo(REACH);
                    var pt = s.devRowPoint(REACH);
                    if (pt != null)
                        s.mouseClicked(pt[0], pt[1], 0);
                }
            });
            add(6, () -> {
                shot("attribute-dial-after-dark.png");
                if (Minecraft.getInstance().screen instanceof AttributeDialScreen s) {
                    check("AttributeDialScreen has preset chips", s.devChips().size() == 5, "chips=" + s.devChips().size());
                    Button chip = s.devChips().get(1);
                    s.mouseClicked(chip.getX() + chip.getWidth() / 2.0, chip.getY() + chip.getHeight() / 2.0, 0);
                }
            });
            add(10, () -> {
                Double r = onServer(p -> AttributeDial.ratios(p).get(REACH));
                check("AttributeDialScreen 25% chip responded", r != null && Math.abs(r - 0.25) < 0.01, "ratio=" + r);
                Minecraft.getInstance().setScreen(null);
            });
        }

        // ==== 2. SpawnAnchorScreen ====
        Runnable openAnchor = () -> SpawnAnchorScreen.open(new OpenAnchorGuiPayload(
                anchorDummyId, true, 2, 4, 128, 64, -240, "minecraft:overworld", "pinnacle", false, "Fox", false));
        if (beforeMode) {
            add(10, openAnchor);
            add(10, () -> {
                var mc = Minecraft.getInstance();
                check("SpawnAnchorScreen opened", mc.screen instanceof SpawnAnchorScreen, String.valueOf(mc.screen));
                shot("spawn-anchor-before.png");
                check("SpawnAnchorScreen name button clicked", clickButtonIndex(4), "index 4 failed");
            });
            add(10, () -> {
                boolean hidden = onServer(p -> SpawnDummyEvents.hidesName(findDummy(p.serverLevel())));
                check("SpawnAnchorScreen name toggle responded on server", hidden, "hidden=" + hidden);
                Minecraft.getInstance().setScreen(null);
            });
        } else {
            add(10, () -> {
                setTheme(SpawnWardThemeMode.LIGHT);
                openAnchor.run();
            });
            add(10, () -> {
                var mc = Minecraft.getInstance();
                check("SpawnAnchorScreen opened (LIGHT)", mc.screen instanceof SpawnAnchorScreen, String.valueOf(mc.screen));
                checkWidgetsInBounds("SpawnAnchorScreen scale 3", mc.screen);
                shot("spawn-anchor-after-light.png");
                setScale(2);
            });
            add(6, () -> {
                checkWidgetsInBounds("SpawnAnchorScreen scale 2", Minecraft.getInstance().screen);
                setScale(3);
                setTheme(SpawnWardThemeMode.DARK);
                openAnchor.run();
            });
            add(10, () -> {
                shot("spawn-anchor-after-dark.png");
                check("SpawnAnchorScreen name button clicked", clickButtonIndex(4), "index 4 failed");
            });
            add(10, () -> {
                boolean hidden = onServer(p -> SpawnDummyEvents.hidesName(findDummy(p.serverLevel())));
                check("SpawnAnchorScreen name toggle responded on server", hidden, "hidden=" + hidden);
                Minecraft.getInstance().setScreen(null);
            });
        }

        // ==== 3. ToggleScreen ====
        Runnable openToggle = () -> Minecraft.getInstance().setScreen(new ToggleScreen(EquipmentSlot.MAINHAND));
        if (beforeMode) {
            add(10, openToggle);
            add(10, () -> {
                var mc = Minecraft.getInstance();
                check("ToggleScreen opened", mc.screen instanceof ToggleScreen, String.valueOf(mc.screen));
                if (mc.screen instanceof ToggleScreen ts) {
                    int[] pt = ts.centerOfRow(MENDING);
                    check("ToggleScreen lists Mending row", pt != null, "Mending row missing");
                    if (pt != null)
                        ts.forcedMouse = pt;
                }
            });
            add(6, () -> {
                shot("toggle-before.png");
                if (Minecraft.getInstance().screen instanceof ToggleScreen ts) {
                    int[] pt = ts.centerOfRow(MENDING);
                    if (pt != null)
                        ts.mouseClicked(pt[0], pt[1], 0);
                }
            });
            add(12, () -> {
                int lvl = onServer(p -> {
                    var reg = p.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
                    return EnchantmentHelper.getTagEnchantmentLevel(reg.getOrThrow(Enchantments.MENDING), p.getMainHandItem());
                });
                check("ToggleScreen click re-enabled Mending on server", lvl == 1, "level=" + lvl);
                Minecraft.getInstance().setScreen(null);
            });
        } else {
            add(10, () -> {
                setTheme(SpawnWardThemeMode.LIGHT);
                openToggle.run();
            });
            add(10, () -> {
                var mc = Minecraft.getInstance();
                check("ToggleScreen opened (LIGHT)", mc.screen instanceof ToggleScreen, String.valueOf(mc.screen));
                if (mc.screen instanceof ToggleScreen ts) {
                    int[] pt = ts.centerOfRow(MENDING);
                    check("ToggleScreen lists Mending row", pt != null, "Mending row missing");
                    if (pt != null)
                        ts.forcedMouse = pt;
                    checkWidgetsInBounds("ToggleScreen scale 3", ts);
                }
            });
            add(6, () -> {
                shot("toggle-after-light.png");
                setScale(2);
            });
            add(6, () -> {
                checkWidgetsInBounds("ToggleScreen scale 2", Minecraft.getInstance().screen);
                setScale(3);
                setTheme(SpawnWardThemeMode.DARK);
                openToggle.run();
            });
            add(10, () -> {
                if (Minecraft.getInstance().screen instanceof ToggleScreen ts) {
                    int[] pt = ts.centerOfRow(MENDING);
                    if (pt != null)
                        ts.forcedMouse = pt;
                }
            });
            add(6, () -> {
                shot("toggle-after-dark.png");
                if (Minecraft.getInstance().screen instanceof ToggleScreen ts) {
                    int[] pt = ts.centerOfRow(MENDING);
                    if (pt != null)
                        ts.mouseClicked(pt[0], pt[1], 0);
                }
            });
            add(12, () -> {
                int lvl = onServer(p -> {
                    var reg = p.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
                    return EnchantmentHelper.getTagEnchantmentLevel(reg.getOrThrow(Enchantments.MENDING), p.getMainHandItem());
                });
                check("ToggleScreen click re-enabled Mending on server", lvl == 1, "level=" + lvl);
                Minecraft.getInstance().setScreen(null);
            });
        }

        // ==== 4. FlattenWandScreen ====
        Runnable prepFlatten = () -> onServer(p -> {
            ItemStack wand = new ItemStack(FoxsTweaksItems.TERRAIN_FLATTENER.get());
            FlattenWandConfig cfg = FlattenWandConfig.DEFAULT
                    .withMode(FlattenWandConfig.Mode.BRUSH)
                    .withRadius(18)
                    .withTargetYMode(FlattenWandConfig.TargetYMode.CUSTOM)
                    .withCustomY(64)
                    .withFlatness(0.65F)
                    .withSmoothness(0.50F)
                    .withFeather(0.35F)
                    .withNaturalNoise(0.35F)
                    .withTreeMode(FlattenWandConfig.TreeMode.REPLANT)
                    .withWaterMode(FlattenWandConfig.WaterMode.LEVEL)
                    .withNaturalOnly(true)
                    .withProtectBlockEntities(true)
                    .withInstantStamp(false)
                    .withPositions(Optional.of(new BlockPos(10, -60, 10)), Optional.empty());
            FlattenWandItem.setConfig(wand, cfg);
            p.setItemInHand(InteractionHand.MAIN_HAND, wand);
            return null;
        });
        Runnable openFlatten = () -> {
            var mc = Minecraft.getInstance();
            mc.setScreen(new FlattenWandScreen(InteractionHand.MAIN_HAND, mc.player.getMainHandItem()));
        };
        if (beforeMode) {
            add(10, prepFlatten);
            add(10, openFlatten);
            add(10, () -> {
                var mc = Minecraft.getInstance();
                check("FlattenWandScreen opened", mc.screen instanceof FlattenWandScreen, String.valueOf(mc.screen));
                shot("flatten-wand-before.png");
                boolean clicked = clickWidgetMatching(w -> w.getMessage().getString().equals("Box"));
                check("FlattenWandScreen Box button clicked", clicked, "Box widget not found");
                var afterCfg = FlattenWandItem.getConfig(mc.player.getMainHandItem());
                check("FlattenWandScreen switched mode to BOX", afterCfg.mode() == FlattenWandConfig.Mode.BOX, String.valueOf(afterCfg.mode()));
                mc.setScreen(null);
            });
        } else {
            add(10, prepFlatten);
            add(10, () -> {
                setTheme(SpawnWardThemeMode.LIGHT);
                openFlatten.run();
            });
            add(10, () -> {
                var mc = Minecraft.getInstance();
                check("FlattenWandScreen opened (LIGHT)", mc.screen instanceof FlattenWandScreen, String.valueOf(mc.screen));
                checkWidgetsInBounds("FlattenWandScreen scale 3", mc.screen);
                shot("flatten-wand-after-light.png");
                setScale(2);
            });
            add(6, () -> {
                checkWidgetsInBounds("FlattenWandScreen scale 2", Minecraft.getInstance().screen);
                setScale(3);
                setTheme(SpawnWardThemeMode.DARK);
                openFlatten.run();
            });
            add(10, () -> {
                var mc = Minecraft.getInstance();
                shot("flatten-wand-after-dark.png");
                boolean clicked = clickWidgetMatching(w -> w.getMessage().getString().equals("Box"));
                check("FlattenWandScreen Box button clicked", clicked, "Box widget not found");
                var afterCfg = FlattenWandItem.getConfig(mc.player.getMainHandItem());
                check("FlattenWandScreen switched mode to BOX", afterCfg.mode() == FlattenWandConfig.Mode.BOX, String.valueOf(afterCfg.mode()));
                mc.setScreen(null);
            });
        }

        // ==== 5. BiomeWandScreen ====
        Runnable prepBiome = () -> onServer(p -> {
            ItemStack wand = new ItemStack(FoxsTweaksItems.BIOME_WAND.get());
            BiomeWandConfig cfg = BiomeWandConfig.DEFAULT
                    .withMode(BiomeWandConfig.Mode.BRUSH)
                    .withTargetBiome(ResourceLocation.withDefaultNamespace("cherry_grove"))
                    .withBrushRadius(24)
                    .withHeightMode(BiomeWandConfig.HeightMode.SLICE)
                    .withSliceY(-16, 128)
                    .withExactEdges(true)
                    .withClearSnow(true)
                    .withPositions(Optional.of(new BlockPos(10, -60, 10)), Optional.empty());
            BiomeWandItem.setConfig(wand, cfg);
            p.setItemInHand(InteractionHand.MAIN_HAND, wand);
            return null;
        });
        Runnable openBiome = () -> {
            var mc = Minecraft.getInstance();
            mc.setScreen(new BiomeWandScreen(InteractionHand.MAIN_HAND, mc.player.getMainHandItem()));
        };
        if (beforeMode) {
            add(10, prepBiome);
            add(10, openBiome);
            add(10, () -> {
                var mc = Minecraft.getInstance();
                check("BiomeWandScreen opened", mc.screen instanceof BiomeWandScreen, String.valueOf(mc.screen));
                shot("biome-wand-before.png");
                boolean clicked = clickWidgetMatching(w -> w.getMessage().getString().contains("Exact Edges"));
                check("BiomeWandScreen Exact Edges button clicked", clicked, "Exact Edges widget not found");
                var afterCfg = BiomeWandItem.getConfig(mc.player.getMainHandItem());
                check("BiomeWandScreen toggled exactEdges to false", !afterCfg.exactEdges(), String.valueOf(afterCfg.exactEdges()));
                mc.setScreen(null);
            });
        } else {
            add(10, prepBiome);
            add(10, () -> {
                setTheme(SpawnWardThemeMode.LIGHT);
                openBiome.run();
            });
            add(10, () -> {
                var mc = Minecraft.getInstance();
                check("BiomeWandScreen opened (LIGHT)", mc.screen instanceof BiomeWandScreen, String.valueOf(mc.screen));
                checkWidgetsInBounds("BiomeWandScreen scale 3", mc.screen);
                shot("biome-wand-after-light.png");
                setScale(2);
            });
            add(6, () -> {
                checkWidgetsInBounds("BiomeWandScreen scale 2", Minecraft.getInstance().screen);
                setScale(3);
                setTheme(SpawnWardThemeMode.DARK);
                openBiome.run();
            });
            add(10, () -> {
                var mc = Minecraft.getInstance();
                shot("biome-wand-after-dark.png");
                boolean clicked = clickWidgetMatching(w -> w.getMessage().getString().contains("Exact Edges"));
                check("BiomeWandScreen Exact Edges button clicked", clicked, "Exact Edges widget not found");
                var afterCfg = BiomeWandItem.getConfig(mc.player.getMainHandItem());
                check("BiomeWandScreen toggled exactEdges to false", !afterCfg.exactEdges(), String.valueOf(afterCfg.exactEdges()));
                setTheme(SpawnWardThemeMode.AUTO);
                mc.setScreen(null);
            });
        }

        if (!beforeMode) {
            cogSteps("attribute-dial", () -> Minecraft.getInstance().setScreen(new AttributeDialScreen(null)), 10);
            cogSteps("spawn-anchor", openAnchor, 10);
            cogSteps("toggle", openToggle, 10);
            cogSteps("flatten-wand", () -> Minecraft.getInstance().setScreen(new FlattenWandScreen(InteractionHand.MAIN_HAND, new ItemStack(FoxsTweaksItems.TERRAIN_FLATTENER.get()))), 10);
            cogSteps("biome-wand", () -> Minecraft.getInstance().setScreen(new BiomeWandScreen(InteractionHand.MAIN_HAND, new ItemStack(FoxsTweaksItems.BIOME_WAND.get()))), 10);
        }

        // ==== 6. EntityMonitorScreen (Item 1) ====
        previewScreen(beforeMode, "entity-monitor",
                () -> Minecraft.getInstance().setScreen(new EntityMonitorScreen(null, 0)), 22);

        // ==== 7. FpsReportScreen & PerfOverlayScreen (Item 2) ====
        previewScreen(beforeMode, "fps-report",
                () -> Minecraft.getInstance().setScreen(new FpsReportScreen()), 12);
        previewScreen(beforeMode, "perf-overlay",
                () -> Minecraft.getInstance().setScreen(new PerfOverlayScreen(null)), 12);

        // ==== 8. TagBusEditorScreen (Item 4) ====
        previewScreen(beforeMode, "tag-bus-editor",
                () -> Minecraft.getInstance().setScreen(new TagBusEditorScreen(null, fakeTagBus())), 14);

        // ==== 9. Small Hologram screens (Item 5) ====
        previewScreen(beforeMode, "hologram-audio", () -> {
            ensureHoloEditor();
            List<HologramAudioMod> mods = new ArrayList<>();
            mods.add(new HologramAudioMod(
                    HologramAudioMod.Param.SCALE,
                    HologramAudioMod.Source.MUSIC,
                    HologramAudioMod.Signal.BASS,
                    0.45F, 1.0F, 0.05F, 0.25F, 0.0F, Float.NaN, Float.NaN));
            Minecraft.getInstance().setScreen(new HologramAudioScreen(
                    null, previewHoloEditor, "Amethyst Block",
                    () -> mods, next -> { mods.clear(); mods.addAll(next); },
                    List.of(HologramAudioMod.Param.SCALE, HologramAudioMod.Param.BRIGHT, HologramAudioMod.Param.HUE),
                    HologramAudioMod.Param.SCALE, 1.0F, null));
        }, 12);
        previewScreen(beforeMode, "hologram-audio-settings",
                () -> Minecraft.getInstance().setScreen(new HologramAudioSettingsScreen(null)), 12);
        previewScreen(beforeMode, "hologram-nearby",
                () -> Minecraft.getInstance().setScreen(new HologramNearbyScreen()), 14);
        previewScreen(beforeMode, "hologram-sky-mask",
                () -> Minecraft.getInstance().setScreen(new HologramSkyMaskScreen(null, "", 1.5F, s -> {})), 12);
        previewScreen(beforeMode, "hologram-trim",
                () -> Minecraft.getInstance().setScreen(new HologramTrimScreen(fakeTrimRequest(), null, null)), 12);

        // ==== 10. DataWorkbenchScreen & RecipeStudioScreen (Item 6) ====
        previewScreen(beforeMode, "data-workbench", () -> {
            previewWorkbench = new DataWorkbenchScreen(new ItemStack(Items.DIAMOND_SWORD), null);
            Minecraft.getInstance().setScreen(previewWorkbench);
            // Rail shot: the cursor rests on the 6th plate of the rail (hover lift).
            previewWorkbench.children().stream().filter(c -> c instanceof io.github.watdafawx.foxui.KitRailButton).skip(5).findFirst()
                    .ifPresent(c -> DataWorkbenchScreen.devHover(((io.github.watdafawx.foxui.KitRailButton) c).getX() + 8,
                            ((io.github.watdafawx.foxui.KitRailButton) c).getY() + 6));
        }, 16);
        add(1, () -> DataWorkbenchScreen.devHover(-1, -1));
        previewScreen(beforeMode, "recipe-studio", () -> {
            if (previewWorkbench == null)
                previewWorkbench = new DataWorkbenchScreen(new ItemStack(Items.DIAMOND_SWORD), null);
            var recipe = JsonParser.parseString(
                    "{\"type\":\"minecraft:crafting_shaped\",\"pattern\":[\" # \",\" # \",\" | \"],"
                            + "\"key\":{\"#\":{\"item\":\"minecraft:diamond\"},\"|\":{\"item\":\"minecraft:stick\"}},"
                            + "\"result\":{\"id\":\"minecraft:diamond_sword\",\"count\":1}}").getAsJsonObject();
            Minecraft.getInstance().setScreen(new RecipeStudioScreen(previewWorkbench, "minecraft:diamond_sword", recipe));
        }, 14);

        // ==== 11. Main Hologram screens (Item 7) ====
        previewScreen(beforeMode, "hologram-screen", () -> {
            ensureHoloEditor();
            Minecraft.getInstance().setScreen(previewHoloEditor);
        }, 14);
        previewScreen(beforeMode, "hologram-picker", () -> {
            ensureHoloEditor();
            Minecraft.getInstance().setScreen(new HologramPickerScreen(previewHoloEditor, HologramScreen.PICK_BLOCKS, null));
        }, 16);
        previewScreen(beforeMode, "hologram-asset", () -> {
            ensureHoloEditor();
            Minecraft.getInstance().setScreen(new HologramAssetScreen(previewHoloEditor, null, ""));
        }, 14);
        previewScreen(beforeMode, "hologram-creator", () -> {
            ensureHoloEditor();
            Minecraft.getInstance().setScreen(new HologramCreatorScreen(previewHoloEditor));
        }, 16);

        if (!beforeMode) {
            // A shadowless field on a real screen still shows the "Did you mean" line.
            add(6, () -> {
                ensureHoloEditor();
                Minecraft.getInstance().setScreen(new HologramPickerScreen(previewHoloEditor, HologramScreen.PICK_BLOCKS, null));
            });
            add(16, () -> {
                var s = Minecraft.getInstance().screen;
                var box = s.children().stream().filter(c -> c instanceof io.github.watdafawx.foxui.PlainEditBox)
                        .map(c -> (AbstractWidget) c).findFirst().orElseThrow();
                RealInput.click(box);
                RealInput.type("diamnod");
                check("picker search corrects diamnod", box instanceof dev.watdafawx.foxstweaks.client.search.DidYouMeanBox d
                        && "diamond".equals(d.foxstweaks$didYouMean()), "none");
            });
            add(4, () -> {
                shot("picker-did-you-mean.png");
                Minecraft.getInstance().setScreen(null);
            });
        }

        // ==== 12. Kit component showcase: look in both themes, then drive each widget ====
        previewScreen(beforeMode, "kit-showcase", () -> {
            var sc = new KitShowcaseScreen();
            Minecraft.getInstance().setScreen(sc);
            // Rail shot: the cursor rests on the 4th plate of the icon rail, so one plate shows its hover lift.
            var hover = sc.railButtons[3];
            KitShowcaseScreen.devMouseX = hover.getX() + hover.getWidth() / 2;
            KitShowcaseScreen.devMouseY = hover.getY() + hover.getHeight() / 2;
        }, 24);
        if (!beforeMode) {
            // Popovers open on the showcase, looked at in both themes.
            previewScreen(false, "kit-popover-menu", () -> {
                var sc = new KitShowcaseScreen();
                Minecraft.getInstance().setScreen(sc);
                sc.menuPop.open(sc.menuTrigger, io.github.watdafawx.foxui.KitPopover.Side.BELOW, sc.width, sc.height);
            }, 24);
            previewScreen(false, "kit-popover-options", () -> {
                var sc = new KitShowcaseScreen();
                Minecraft.getInstance().setScreen(sc);
                sc.optionsPop.open(sc.optionsTrigger, io.github.watdafawx.foxui.KitPopover.Side.BELOW, sc.width, sc.height);
            }, 24);
        }
        if (!beforeMode) {
            add(6, () -> {
                setTheme(SpawnWardThemeMode.LIGHT);
                Minecraft.getInstance().setScreen(new KitShowcaseScreen());
            });
            add(8, () -> {
                var mc = Minecraft.getInstance();
                if (!(mc.screen instanceof KitShowcaseScreen s)) {
                    check("kit showcase opened", false, "screen=" + mc.screen);
                    return;
                }
                // Switch and checkbox flip on click, and a disabled one ignores the click.
                boolean sw = s.switchOff.isOn();
                click(s, s.switchOff);
                check("switch flips on click", s.switchOff.isOn() != sw, "still " + s.switchOff.isOn());
                boolean dis = s.switchDisabled.isOn();
                click(s, s.switchDisabled);
                check("disabled switch ignores click", s.switchDisabled.isOn() == dis, "flipped");
                boolean cb = s.boxOff.isChecked();
                click(s, s.boxOff);
                check("checkbox flips on click", s.boxOff.isChecked() != cb, "still " + s.boxOff.isChecked());
                click(s, s.boxDisabled);
                check("disabled checkbox ignores click", s.boxDisabled.isChecked(), "flipped");

                // Handle slider: click at the right end then the left end.
                int ty = s.trackSlider.getY() + s.trackSlider.getHeight() / 2;
                s.mouseClicked(s.trackSlider.getX() + s.trackSlider.getWidth() - 40, ty, 0);
                s.mouseReleased(s.trackSlider.getX() + s.trackSlider.getWidth() - 40, ty, 0);
                int hi = s.trackSlider.value();
                s.mouseClicked(s.trackSlider.getX() + 44, ty, 0);
                s.mouseReleased(s.trackSlider.getX() + 44, ty, 0);
                int lo = s.trackSlider.value();
                check("handle slider spans its range", hi >= 95 && lo <= 5, "hi=" + hi + " lo=" + lo);

                // Scrollbar: drag the thumb to the bottom, then wheel back up, both bars stay in step.
                var bar = s.bigBar;
                double mx = bar.getX() + bar.getWidth() / 2.0;
                s.mouseClicked(mx, bar.getY() + 7, 0);
                s.mouseDragged(mx, bar.getY() + bar.getHeight() + 40, 0, 0, 40);
                s.mouseReleased(mx, bar.getY() + bar.getHeight() + 40, 0);
                check("scrollbar drag reaches the end", bar.value() == 18 && s.listScroll == 18, "value=" + bar.value() + " list=" + s.listScroll);
                check("small scrollbar follows", s.smallBar.value() == bar.value(), "small=" + s.smallBar.value());
                s.mouseScrolled(mx, bar.getY() + 20, 0, 3);
                check("wheel scrolls the bar", bar.value() == 18 - 1, "value=" + bar.value());

                // Icon button and toggle button.
                int before = s.iconClicks;
                clickWidgetMatching(w -> w instanceof io.github.watdafawx.foxui.KitIconButton);
                check("icon button fires", s.iconClicks == before + 1, "clicks=" + s.iconClicks);
                clickWidgetMatching(w -> w instanceof io.github.watdafawx.foxui.KitToggleButton);
                check("toggle button flips", s.toggled, "toggled=" + s.toggled);
                int rails = s.railClicks;
                clickWidgetMatching(w -> w == s.railButtons[4]);
                check("rail plate fires and takes the selection", s.railClicks == rails + 1 && s.railSelected == 4
                        && s.railButtons[4].isSelected() && !s.railButtons[2].isSelected(), "clicks=" + s.railClicks + " sel=" + s.railSelected);
                clickWidgetMatching(w -> w == s.railButtons[6]);
                check("a disabled rail plate ignores the click", s.railClicks == rails + 1, "clicks=" + s.railClicks);
                checkWidgetsInBounds("kit-showcase", s);

                // Popover: opens at its trigger, is modal, closes on outside click / Esc / trigger / item, and keeps on screen.
                click(s, s.menuTrigger);
                check("popover opens from its trigger", s.menuPop.isOpen(), "closed");
                check("popover sits below its trigger", s.menuPop.getY() >= s.menuTrigger.getY() + s.menuTrigger.getHeight(), "y=" + s.menuPop.getY());
                check("popover stays on screen", s.menuPop.getX() >= 0 && s.menuPop.getY() >= 0
                        && s.menuPop.getX() + s.menuPop.getWidth() <= s.width && s.menuPop.getY() + s.menuPop.getHeight() <= s.height, "off screen");
                int icons = s.iconClicks;
                var icon = s.children().stream().filter(c -> c instanceof io.github.watdafawx.foxui.KitIconButton)
                        .map(c -> (AbstractWidget) c).findFirst().orElseThrow();
                click(s, icon);
                check("click outside closes the popover", !s.menuPop.isOpen(), "still open");
                check("click outside does not reach the widget beneath", s.iconClicks == icons, "icon fired");
                click(s, s.menuTrigger);
                click(s, s.menuTrigger);
                check("trigger press while open closes it", !s.menuPop.isOpen(), "still open");
                click(s, s.menuTrigger);
                FoxKit.POPOVERS.keyPressed(s, 256, 0, 0);
                check("Esc closes the popover, not the screen", !s.menuPop.isOpen() && mc.screen == s, "open=" + s.menuPop.isOpen() + " screen=" + mc.screen);
                click(s, s.menuTrigger);
                int picks = s.menuPicks;
                click(s, s.menuPop.childWidgets().get(1));
                check("menu item runs its action", s.menuPicks == picks + 1, "picks=" + s.menuPicks);
                check("menu item closes the popover", !s.menuPop.isOpen(), "still open");
                click(s, s.optionsTrigger);
                var popSw = (io.github.watdafawx.foxui.KitSwitch) s.optionsPop.childWidgets().get(0);
                boolean swBefore = popSw.isOn();
                click(s, popSw);
                check("popover child switch works", popSw.isOn() != swBefore, "still " + popSw.isOn());
                check("popover stays open after a child click", s.optionsPop.isOpen(), "closed");
                s.optionsPop.close();
                // Placement: flips when the preferred side is off screen, and clamps along the edge.
                s.menuPop.open(40, s.height - 12, 40, 12, io.github.watdafawx.foxui.KitPopover.Side.BELOW, s.width, s.height);
                check("popover flips above near the bottom edge", s.menuPop.side() == io.github.watdafawx.foxui.KitPopover.Side.ABOVE
                        && s.menuPop.getY() + s.menuPop.getHeight() <= s.height, "side=" + s.menuPop.side());
                s.menuPop.close();
                s.menuPop.open(s.width - 6, 40, 6, 12, io.github.watdafawx.foxui.KitPopover.Side.BELOW, s.width, s.height);
                check("popover slides in from the right edge", s.menuPop.getX() + s.menuPop.getWidth() <= s.width, "x=" + s.menuPop.getX());
                s.menuPop.close();
                mc.setScreen(null);
            });
        }

        // ---- Finish and write report ----
        add(8, () -> {
            setTheme(SpawnWardThemeMode.AUTO);
            Minecraft.getInstance().setScreen(null);
            log("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));
            try {
                Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-guikit-check.txt"), REPORT);
            } catch (IOException e) {
                LOG.error("report", e);
            }
            Minecraft.getInstance().stop();
        });
    }

    private static void previewScreen(boolean beforeMode, String slug, Runnable open, int settleTicks) {
        if (beforeMode) {
            add(8, open);
            add(settleTicks, () -> {
                var mc = Minecraft.getInstance();
                check(slug + " opened", mc.screen != null, "screen is null");
                shot(slug + "-before.png");
                mc.setScreen(null);
            });
        } else {
            add(8, () -> {
                setTheme(SpawnWardThemeMode.LIGHT);
                open.run();
            });
            add(settleTicks, () -> {
                var mc = Minecraft.getInstance();
                check(slug + " opened (LIGHT)", mc.screen != null, "screen is null");
                checkWidgetsInBounds(slug + " LIGHT", mc.screen);
                shot(slug + "-after-light.png");
                setTheme(SpawnWardThemeMode.DARK);
                open.run();
            });
            add(settleTicks, () -> {
                var mc = Minecraft.getInstance();
                check(slug + " opened (DARK)", mc.screen != null, "screen is null");
                checkWidgetsInBounds(slug + " DARK", mc.screen);
                shot(slug + "-after-dark.png");
                mc.setScreen(null);
            });
            cogSteps(slug, open, settleTicks);
        }
    }

    private static int cogScaleBefore;

    /** The display cog of a screen, through real clicks: popover, theme, glass, this screen's scale and its reopening. Skips a screen without one. */
    private static void cogSteps(String slug, Runnable open, int settleTicks) {
        add(4, () -> {
            setTheme(SpawnWardThemeMode.DARK);
            open.run();
        });
        add(settleTicks, () -> {
            var menu = cogMenu();
            if (menu == null)
                return;
            cogScaleBefore = menu.devScaleSlider().value();
            RealInput.click(menu.devTrigger());
            check(slug + " cog opens its popover", menu.popover.isOpen(), "closed");
        });
        add(3, () -> {
            var menu = cogMenu();
            if (menu == null)
                return;
            shot(slug + "-cog.png");
            RealInput.click(menu.devThemeButtons().get(0));
            check(slug + " Light is saved", ClientConfig.SPAWN_WARD_THEME.get() == SpawnWardThemeMode.LIGHT, String.valueOf(ClientConfig.SPAWN_WARD_THEME.get()));
            RealInput.click(menu.devGlass());
            check(slug + " glass is saved", ClientConfig.GUI_GLASS.get(), "off");
            check(slug + " popover stays open", menu.popover.isOpen(), "closed");
        });
        add(3, () -> {
            var menu = cogMenu();
            if (menu == null)
                return;
            shot(slug + "-cog-light-glass.png");
            menu.devSetScaleStep(io.github.watdafawx.foxui.KitDisplayMenu.stepOf(2));
        });
        add(4, () -> {
            var mc = Minecraft.getInstance();
            var menu = cogMenu();
            if (menu == null)
                return;
            check(slug + " runs at its own scale 2", (int) mc.getWindow().getGuiScale() == 2 && mc.options.guiScale().get() == 3, "window " + mc.getWindow().getGuiScale());
            var cog = menu.devTrigger();
            check(slug + " popover reopened next to the cog", menu.popover.isOpen() && (menu.popover.getY() >= cog.getY() + cog.getHeight() || menu.popover.getY() + menu.popover.getHeight() <= cog.getY())
                    && cog.getX() + cog.getWidth() / 2 >= menu.popover.getX() && cog.getX() + cog.getWidth() / 2 <= menu.popover.getX() + menu.popover.getWidth(),
                    "open=" + menu.popover.isOpen() + " popover " + menu.popover.getX() + "," + menu.popover.getY() + " cog " + cog.getX() + "," + cog.getY());
            shot(slug + "-cog-scale2.png");
            var before = mc.screen;
            RealInput.click(2, before.height - 2);
            check(slug + " outside click closes only the popover", !menu.popover.isOpen() && mc.screen == before, "open=" + menu.popover.isOpen() + " screen=" + mc.screen);
            mc.setScreen(null);
        });
        add(3, () -> {
            var mc = Minecraft.getInstance();
            check(slug + " game scale back after closing", (int) mc.getWindow().getGuiScale() == 3, "window " + mc.getWindow().getGuiScale());
            open.run();
        });
        add(settleTicks, () -> {
            var mc = Minecraft.getInstance();
            var menu = cogMenu();
            if (menu != null) {
                check(slug + " opens again at its own scale 2", (int) mc.getWindow().getGuiScale() == 2, "window " + mc.getWindow().getGuiScale());
                check(slug + " popover stays closed", !menu.popover.isOpen(), "open");
                menu.devSetScaleStep(cogScaleBefore);
            }
            FoxKit.PREFS.saveGlass(false);
            mc.setScreen(null);
        });
    }

    private static io.github.watdafawx.foxui.KitDisplayMenu cogMenu() {
        return FoxKit.POPOVERS.menu(Minecraft.getInstance().screen);
    }

    private static void ensureHoloEditor() {
        if (previewHologram == null) {
            previewHologram = onServer(p -> {
                var list = Holograms.list(p.serverLevel());
                return list.isEmpty() ? null : list.get(0);
            });
        }
        if (previewHologram != null) {
            previewHoloEditor = new HologramScreen(new HologramOpenPayload(previewHologram, 64, false));
        }
    }

    private static TagBusScreenAccess fakeTagBus() {
        final String[] white = { "c:ingots/iron & !c:nuggets | minecraft:logs" };
        final String[] black = { "c:dusts/redstone" };
        return new TagBusScreenAccess() {
            @Override
            public String foxstweaks$filter(boolean w) {
                return w ? white[0] : black[0];
            }

            @Override
            public void foxstweaks$setFilter(boolean w, String text) {
                if (w)
                    white[0] = text;
                else
                    black[0] = text;
            }

            @Override
            public boolean foxstweaks$exportBus() {
                return false;
            }
        };
    }

    private static HologramAssetImport.TrimRequest fakeTrimRequest() {
        List<BufferedImage> frames = new ArrayList<>();
        List<Integer> delays = new ArrayList<>();
        Color[] cols = { new Color(46, 134, 222), new Color(16, 172, 132), new Color(238, 82, 83) };
        for (int i = 0; i < 12; i++) {
            BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
            var g = img.createGraphics();
            g.setColor(cols[i / 4]);
            g.fillRect(0, 0, 64, 64);
            g.setColor(Color.WHITE);
            g.fillRect(8 + i * 3, 24, 16, 16);
            g.dispose();
            frames.add(img);
            delays.add(1000);
        }
        var anim = new HologramAssetFit.DecodedAnimation(frames, delays, 64, 64, 12_000, false);
        return new HologramAssetImport.TrimRequest(
                "preview_clip.gif", "clips", new byte[0], false, anim, 12_000,
                AssetLimits.current(), new dev.watdafawx.foxstweaks.client.asset.HologramAssets.UploadListener() {
                    @Override public void progress(int percent, String stage) {}
                    @Override public void done(boolean ok, String message) {}
                });
    }

    private static void setTheme(SpawnWardThemeMode mode) {
        if (ClientConfig.SPEC.isLoaded()) {
            ClientConfig.SPAWN_WARD_THEME.set(mode);
            ClientConfig.SPAWN_WARD_THEME.save();
        }
    }

    private static void setScale(int scale) {
        var mc = Minecraft.getInstance();
        mc.options.guiScale().set(scale);
        mc.resizeDisplay();
    }

    private static void checkWidgetsInBounds(String label, Screen screen) {
        if (screen == null) {
            check(label + " widgets in bounds", false, "screen is null");
            return;
        }
        List<String> clipped = new ArrayList<>();
        for (var child : screen.children()) {
            if (child instanceof AbstractWidget w && w.visible) {
                if (w.getX() < 0 || w.getY() < 0 || w.getX() + w.getWidth() > screen.width || w.getY() + w.getHeight() > screen.height) {
                    clipped.add(w.getMessage().getString() + "@(" + w.getX() + "," + w.getY() + "," + w.getWidth() + "x" + w.getHeight()
                            + " vs " + screen.width + "x" + screen.height + ")");
                }
            }
        }
        check(label + " widgets fit without clipping", clipped.isEmpty(), String.join("; ", clipped));

        // An icon button (the display cog) never overlaps a neighbouring widget (the Asset screen's search box ran under it once).
        List<String> overlaps = new ArrayList<>();
        var widgets = screen.children().stream().filter(c -> c instanceof AbstractWidget w && w.visible).map(c -> (AbstractWidget) c).toList();
        for (var a : widgets) {
            if (!(a instanceof io.github.watdafawx.foxui.KitIconButton))
                continue;
            for (var b : widgets) {
                if (a != b && a.getX() < b.getX() + b.getWidth() && b.getX() < a.getX() + a.getWidth()
                        && a.getY() < b.getY() + b.getHeight() && b.getY() < a.getY() + a.getHeight())
                    overlaps.add("icon@(" + a.getX() + "," + a.getY() + "," + a.getWidth() + "x" + a.getHeight() + ") vs " + b.getMessage().getString()
                            + "@(" + b.getX() + "," + b.getY() + "," + b.getWidth() + "x" + b.getHeight() + ")");
            }
        }
        check(label + " icon buttons overlap nothing", overlaps.isEmpty(), String.join("; ", overlaps));
    }

    private static boolean clickButtonIndex(int buttonIndex) {
        var mc = Minecraft.getInstance();
        if (!(mc.screen instanceof Screen screen))
            return false;
        var buttons = new ArrayList<Button>();
        for (var child : screen.children())
            if (child instanceof Button b)
                buttons.add(b);
        if (buttonIndex >= buttons.size())
            return false;
        var b = buttons.get(buttonIndex);
        return screen.mouseClicked(b.getX() + b.getWidth() / 2.0, b.getY() + b.getHeight() / 2.0, 0);
    }

    private static void click(Screen screen, AbstractWidget w) {
        FoxKit.POPOVERS.click(screen, w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0);
    }

    private static boolean clickWidgetMatching(Predicate<AbstractWidget> pred) {
        var mc = Minecraft.getInstance();
        if (!(mc.screen instanceof Screen screen))
            return false;
        for (var child : screen.children()) {
            if (child instanceof AbstractWidget w && w.visible && w.active && pred.test(w)) {
                return screen.mouseClicked(w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0, 0);
            }
        }
        return false;
    }

    private static ArmorStand findDummy(ServerLevel level) {
        return level.getEntitiesOfClass(ArmorStand.class, new AABB(-10, -64, -10, 10, -50, 20))
                .stream().filter(a -> a.getId() == anchorDummyId).findFirst().orElseThrow();
    }

    private static void shot(String name) {
        var mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), msg -> {
        });
    }

    private static void add(int waitTicks, Runnable run) {
        STEPS.add(new Step(waitTicks, run));
    }

    private static <T> T onServer(Function<ServerPlayer, T> fn) {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        return server.submit(() -> fn.apply(server.getPlayerList().getPlayer(mc.player.getUUID()))).join();
    }

    private static void log(String line) {
        LOG.info("GuiKitPreviewCheck {}", line);
        REPORT.add(line);
    }

    private static void check(String name, boolean ok, String detail) {
        if (!ok)
            failures++;
        log((ok ? "PASS " : "FAIL ") + name + (ok ? "" : "  -> " + detail));
    }

    private static void onTick(ClientTickEvent.Post e) {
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
            LOG.error("GuiKitPreviewCheck crashed", t);
            check("no exception", false, t.toString());
            index = STEPS.size() - 1;
            nextAt = tick;
            return;
        }
        if (index < STEPS.size())
            nextAt = tick + STEPS.get(index).waitTicks;
    }

    private static void createWorld(Minecraft mc) {
        var world = "foxstweaks-guikit";
        Path dir = mc.gameDirectory.toPath().resolve("saves").resolve(world);
        if (Files.exists(dir)) {
            try (var walk = Files.walk(dir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            } catch (IOException ignored) {
            }
        }
        var settings = new LevelSettings(world, GameType.CREATIVE, false, Difficulty.NORMAL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
        mc.createWorldOpenFlows().createFreshLevel(world, settings, new WorldOptions(0L, false, false),
                access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                new TitleScreen());
    }

    private GuiKitPreviewCheck() {
    }
}
