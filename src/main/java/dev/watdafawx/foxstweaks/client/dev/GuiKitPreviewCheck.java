package dev.watdafawx.foxstweaks.client.dev;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.ClientConfig.SpawnWardThemeMode;
import dev.watdafawx.foxstweaks.FoxsTweaksItems;
import dev.watdafawx.foxstweaks.anchor.OpenAnchorGuiPayload;
import dev.watdafawx.foxstweaks.anchor.SpawnDummyEvents;
import dev.watdafawx.foxstweaks.attribute.AttributeDial;
import dev.watdafawx.foxstweaks.client.AttributeDialClient;
import dev.watdafawx.foxstweaks.client.AttributeDialScreen;
import dev.watdafawx.foxstweaks.client.SpawnAnchorScreen;
import dev.watdafawx.foxstweaks.client.ToggleScreen;
import dev.watdafawx.foxstweaks.client.terraform.BiomeWandScreen;
import dev.watdafawx.foxstweaks.client.terraform.FlattenWandScreen;
import dev.watdafawx.foxstweaks.enchant.EnchantToggle;
import dev.watdafawx.foxstweaks.terraform.BiomeWandConfig;
import dev.watdafawx.foxstweaks.terraform.BiomeWandItem;
import dev.watdafawx.foxstweaks.terraform.FlattenWandConfig;
import dev.watdafawx.foxstweaks.terraform.FlattenWandItem;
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

                return dummy.getId();
            });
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

        // ---- Finish and write report ----
        add(8, () -> {
            log("done: " + (failures == 0 ? "ALL PASS" : failures + " FAILURE(S)"));
            try {
                Files.write(Minecraft.getInstance().gameDirectory.toPath().resolve("foxstweaks-guikit-check.txt"), REPORT);
            } catch (IOException e) {
                LOG.error("report", e);
            }
            Minecraft.getInstance().stop();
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
