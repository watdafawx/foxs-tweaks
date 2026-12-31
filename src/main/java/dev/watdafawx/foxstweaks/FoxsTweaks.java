package dev.watdafawx.foxstweaks;

import dev.watdafawx.foxstweaks.gag.TemporalPouchCurio;
import dev.watdafawx.foxstweaks.gag.TemporalPouchNetwork;
import dev.watdafawx.foxstweaks.relics.RelicsIntegration;
import dev.watdafawx.foxstweaks.storage.NearbyItemsNetwork;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

/**
 * Quality-of-life tweaks for gear mods, as a set of independent optional integrations.
 *
 * <p><b>Relics</b> ({@link RelicsIntegration}) - constellation research completes on pickup, and an
 * auto-solve button sits next to the hint button on the research screen.
 *
 * <p><b>Apotheosis</b> ({@code client.AffixTooltipHandler}) - a second tooltip listing affixes and
 * gem sockets, shown while a key is held. {@code client.ToggleKeyHandler} additionally lets any
 * affix on the held item be switched off and back on ({@code enchant.ToggleNetwork}).
 *
 * <p>Neither parent mod is required. The Relics half is wired up here rather than through
 * {@code @EventBusSubscriber} because FML loads annotated classes unconditionally, which would
 * throw {@link NoClassDefFoundError} on a pack without Relics. The Apotheosis half needs no such
 * care: it hangs off vanilla tooltip events and only reaches Apotheosis classes behind a check.
 */
@Mod(FoxsTweaks.MODID)
public class FoxsTweaks {
    public static final String MODID = "foxstweaks";

    public static final String RELICS = "relics";
    public static final String APOTHEOSIS = "apotheosis";
    public static final String POINT_BLANK = "pointblank";
    public static final String ARS_NOUVEAU = "ars_nouveau";
    public static final String GAG = "gag";
    public static final String CURIOS = "curios";

    public FoxsTweaks(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
        container.registerConfig(ModConfig.Type.SERVER, ServerConfig.SPEC);
        container.registerConfig(ModConfig.Type.CLIENT, ClientConfig.SPEC);

        // Registered unconditionally - an unused optional channel costs nothing, and both the
        // Point Blank printer and TACZ's gunsmith table may want to send on it.
        modBus.addListener(NearbyItemsNetwork::register);
        modBus.addListener(dev.watdafawx.foxstweaks.enchant.ToggleNetwork::register);
        modBus.addListener(TemporalPouchNetwork::register);
        modBus.addListener(dev.watdafawx.foxstweaks.magnet.MagnetNetwork::register);
        modBus.addListener((FMLCommonSetupEvent event) -> event.enqueueWork(dev.watdafawx.foxstweaks.magnet.MagnetNetwork::commonSetup));
        modBus.addListener(dev.watdafawx.foxstweaks.relics.AutoLevelNetwork::register);
        modBus.addListener(dev.watdafawx.foxstweaks.relics.RelicParticlesNetwork::register);
        modBus.addListener(dev.watdafawx.foxstweaks.shrink.ShrinkNetwork::register);
        modBus.addListener(dev.watdafawx.foxstweaks.datawb.DataWorkbenchNetwork::register);
        modBus.addListener(dev.watdafawx.foxstweaks.datawb.feature.TooltipSync::register);
        dev.watdafawx.foxstweaks.datawb.feature.TooltipSync.install();
        modBus.addListener(dev.watdafawx.foxstweaks.entitymon.EntityMonitorNetwork::register);
        modBus.addListener(dev.watdafawx.foxstweaks.attribute.AttributeDialNetwork::register);
        dev.watdafawx.foxstweaks.attribute.AttributeDial.ATTACHMENTS.register(modBus);
        modBus.addListener(dev.watdafawx.foxstweaks.perf.PerfNetwork::register);
        modBus.addListener(dev.watdafawx.foxstweaks.anchor.AnchorNetwork::register);
        modBus.addListener(dev.watdafawx.foxstweaks.hologram.HologramNetwork::register);
        modBus.addListener(dev.watdafawx.foxstweaks.hologram.HologramLooksNetwork::register);
        modBus.addListener(dev.watdafawx.foxstweaks.terraform.TerraformNetwork::register);
        dev.watdafawx.foxstweaks.terraform.TerraformNetwork.initEvents();
        dev.watdafawx.foxstweaks.datawb.feature.TradeApply.init();

        FoxsTweaksComponents.COMPONENTS.register(modBus);
        FoxsTweaksItems.init(modBus);
        dev.watdafawx.foxstweaks.magnet.MagnetBlocks.init(modBus);

        dev.watdafawx.foxstweaks.wires.Wires.init(modBus);

        // Structures that do not generate into each other. Vanilla classes only; off unless the world wants it.
        dev.watdafawx.foxstweaks.structures.StructureOverlap.init();
        if (!FMLEnvironment.production && Boolean.getBoolean("foxstweaks.structureOverlapCheck"))
            dev.watdafawx.foxstweaks.dev.StructureOverlapCheck.install();

        // Overworld copy: datapack dimension + portals made of a vanilla frame block and vanilla portal blocks.
        dev.watdafawx.foxstweaks.dimension.OverworldCopyEvents.init(modBus);

        if (FMLEnvironment.dist.isClient())
            modBus.addListener(dev.watdafawx.foxstweaks.client.PortalTint::register);

        // Hologram rendering + editor. Client only; the server half lives in `hologram/Holograms`.
        if (FMLEnvironment.dist.isClient()) {
            dev.watdafawx.foxstweaks.client.HologramClient.init();
            modBus.addListener(dev.watdafawx.foxstweaks.client.HologramStructureMesh::registerReload);
            modBus.addListener(dev.watdafawx.foxstweaks.client.HologramScreenFx::registerShaders);
            modBus.addListener(dev.watdafawx.foxstweaks.client.HologramLightFx::registerShaders);
            dev.watdafawx.foxstweaks.client.HologramLooks.init(modBus);
            dev.watdafawx.foxstweaks.client.terraform.TerraformClient.init();
            dev.watdafawx.foxstweaks.client.MagnetHud.init(modBus);
            dev.watdafawx.foxstweaks.client.effects.EffectsClient.init(modBus);

            if (ModList.get().isLoaded("jeed"))
                modBus.addListener((net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent e) -> e.enqueueWork(dev.watdafawx.foxstweaks.client.compat.EffectsJeed::init));
        }

        // Settings screen (Mods list "Config" button + hotkey).
        if (FMLEnvironment.dist.isClient())
            dev.watdafawx.foxstweaks.client.ConfigScreenKeys.registerScreen(container);
        if (!FMLEnvironment.production && Boolean.getBoolean("foxstweaks.settingsCheck"))
            dev.watdafawx.foxstweaks.dev.SettingsCheck.install();
        if (!FMLEnvironment.production && FMLEnvironment.dist.isClient() && Boolean.getBoolean("foxstweaks.settingsShot"))
            dev.watdafawx.foxstweaks.client.dev.SettingsShot.install();

        if (TemporalPouchNetwork.isAvailable())
            modBus.addListener((FMLCommonSetupEvent event) -> event.enqueueWork(TemporalPouchCurio::register));

        if (ModList.get().isLoaded(RELICS))
            RelicsIntegration.init();

        // Tag Card (AE2 upgrade card filtering by tag expression).
        if (ModList.get().isLoaded("ae2")) {
            dev.watdafawx.foxstweaks.tagcard.TagCards.init(modBus);
            dev.watdafawx.foxstweaks.tagpattern.TagPatterns.init(modBus);
        }

        // Crafting times: watches AE2's autocrafting through a grid service, shows it beside AE2's screens. No mixins.
        if (ModList.get().isLoaded("ae2")) {
            dev.watdafawx.foxstweaks.crafttime.CraftTimes.init(modBus);

            if (FMLEnvironment.dist.isClient())
                dev.watdafawx.foxstweaks.client.crafttime.CraftTimesClient.init();
            if (!FMLEnvironment.production && Boolean.getBoolean("foxstweaks.craftTimesCheck"))
                dev.watdafawx.foxstweaks.dev.CraftTimesCheck.install();
            if (!FMLEnvironment.production && FMLEnvironment.dist.isClient() && Boolean.getBoolean("foxstweaks.craftTimesShot"))
                dev.watdafawx.foxstweaks.client.dev.CraftTimesShot.install();

            if (!FMLEnvironment.production && FMLEnvironment.dist.isClient() && Boolean.getBoolean("foxstweaks.ritualShot"))
                dev.watdafawx.foxstweaks.client.dev.RitualShot.install();
            if (!FMLEnvironment.production && FMLEnvironment.dist.isClient() && Boolean.getBoolean("foxstweaks.ritualModsShot"))
                dev.watdafawx.foxstweaks.client.dev.RitualModsShot.install();
        }

        // Fox's screens on top of Logistics Networks: what goes where. Its types stay behind this check.
        if (ModList.get().isLoaded("logisticsnetworks")) {
            dev.watdafawx.foxstweaks.lnet.LnetNetwork.init(modBus);

            if (FMLEnvironment.dist.isClient())
                dev.watdafawx.foxstweaks.client.lnet.LnetClient.install();

            if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.lnetCheck"))
                dev.watdafawx.foxstweaks.client.dev.LnetCheck.install();
        }

        // ME Variant Crafter (AE2 block-variant autocrafting). Only loads AE2 classes when AE2 is installed.
        if (ModList.get().isLoaded("ae2"))
            dev.watdafawx.foxstweaks.ae2variant.Ae2VariantIntegration.init(modBus);

        // Pattern providers craft on ritual altars.
        if (ModList.get().isLoaded("ae2")) {
            dev.watdafawx.foxstweaks.ritual.Rituals.init(modBus);

            if (!FMLEnvironment.production && Boolean.getBoolean("foxstweaks.ritualCheck"))
                dev.watdafawx.foxstweaks.dev.RitualCheck.install();
        }

        // AE2's Crafting Card in AdvancedAE's Quantum Crafter. The mixin on the crafter only loads with it.
        if (ModList.get().isLoaded("advanced_ae")) {
            dev.watdafawx.foxstweaks.quantum.QuantumCrafters.init(modBus);

            if (FMLEnvironment.dist.isClient())
                dev.watdafawx.foxstweaks.client.quantum.QuantumCrafterClient.install(modBus);
            if (!FMLEnvironment.production && System.getProperty("foxstweaks.quantumCrafterCheck") != null)
                dev.watdafawx.foxstweaks.dev.QuantumCrafterCheck.install(System.getProperty("foxstweaks.quantumCrafterCheck"));
            if (!FMLEnvironment.production && FMLEnvironment.dist.isClient() && Boolean.getBoolean("foxstweaks.quantumCrafterUiCheck"))
                dev.watdafawx.foxstweaks.client.dev.QuantumCrafterUiCheck.install();
        }

        // Large Toolbox: Create's toolbox with sixteen compartments and a circle/rows screen. Needs Create's art; imports none of its classes.
        if (ModList.get().isLoaded("create"))
            dev.watdafawx.foxstweaks.toolbox.LargeToolbox.init(modBus);

        // Spawn Ward: one block that is a Mega Torch, a Dread Lamp or both over a box set in its screen. Uses TorchMaster's species lists.
        dev.watdafawx.foxstweaks.spawnward.RainShield.init(modBus);
        if (ModList.get().isLoaded("torchmaster"))
            dev.watdafawx.foxstweaks.spawnward.SpawnWard.init(modBus);

        // Bookshelf of the Raven: one shelf with Eterna/Quanta/Arcana sliders. Its block implements an Apothic interface,
        // so nothing under raven/ may load without that mod.
        if (ModList.get().isLoaded("apothic_enchanting")) {
            dev.watdafawx.foxstweaks.raven.RavenShelf.init(modBus);

            // Dev-only check and video recorder; `build.bat runRavenShelfCheck` sets the property.
            if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.ravenShelfCheck"))
                dev.watdafawx.foxstweaks.client.dev.RavenShelfCheck.install();
        }

        // Create contraption holograms (auto-capture on assemble, live transform, bake on disassemble).
        if (ModList.get().isLoaded("create"))
            dev.watdafawx.foxstweaks.compat.CreateHologramCompat.init();

        // Rebuild Distant Horizons' LODs for blocks that change. Client only; client/compat imports DH's API.
        if (FMLEnvironment.dist.isClient() && ModList.get().isLoaded("distanthorizons"))
            dev.watdafawx.foxstweaks.client.DhRefreshQueue.init();

        if (FMLEnvironment.dist.isClient() && ModList.get().isLoaded("jei"))
            dev.watdafawx.foxstweaks.client.compat.JeiStackSharing.init();

        // Dev-only check of that against a real dedicated server; `build.bat runDhRefreshCheck` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.dhRoomShot"))
            dev.watdafawx.foxstweaks.client.dev.DhRoomShot.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.dhRefreshCheck"))
            dev.watdafawx.foxstweaks.client.dev.DhRefreshCheck.install();

        // FTB sidebar clicks on owo-lib screens (Accessories). Client only; imports FTB types.
        if (FMLEnvironment.dist.isClient() && ModList.get().isLoaded("ftblibrary"))
            dev.watdafawx.foxstweaks.client.compat.FtbSidebarRelease.init();

        // IPN buttons in FTB Library's sidebar. Client only; IpnSidebar imports FTB and IPN types.
        if (FMLEnvironment.dist.isClient() && ModList.get().isLoaded("ftblibrary") && ModList.get().isLoaded("inventoryprofilesnext"))
            dev.watdafawx.foxstweaks.client.compat.IpnSidebar.init(modBus);
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.ipnCheck"))
            dev.watdafawx.foxstweaks.client.dev.IpnSidebarCheck.install();

        // ExtendedAE machines' upgrade cards on ExtendedAE Plus' super machines (EAE+ needs ExtendedAE and AE2).
        if (ModList.get().isLoaded("extendedae_plus"))
            dev.watdafawx.foxstweaks.compat.SuperMachineCards.init(modBus);

        // Any machine that takes AE2's Acceleration Card takes InsaneAE's too. After SuperMachineCards.
        if (ModList.get().isLoaded("ae2"))
            dev.watdafawx.foxstweaks.compat.AccelCards.init(modBus);
        if (!FMLEnvironment.production && Boolean.getBoolean("foxstweaks.accelCheck"))
            dev.watdafawx.foxstweaks.dev.AccelCheck.install();
        if (!FMLEnvironment.production && Boolean.getBoolean("foxstweaks.accelAll"))
            dev.watdafawx.foxstweaks.dev.AccelAllCheck.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.accelGuiCheck"))
            dev.watdafawx.foxstweaks.client.dev.AccelGuiCheck.install();

        // Tag expression editor on ExtendedAE's tag buses. Client only; touches ExtendedAE only through the screen mixin.
        if (FMLEnvironment.dist.isClient() && ModList.get().isLoaded("extendedae"))
            dev.watdafawx.foxstweaks.client.tagbus.TagBusClient.init();

        // Enchanting Infuser x Apothic Enchanting (infusion mode, stat sliders, JEI/EMI fill) and Mekanism tools in the
        // Infuser. The attachment and channel are plain data, registered always; the mixins target by string. The
        // client UI imports Apothic types, so it only loads with both mods.
        dev.watdafawx.foxstweaks.infuser.InfuserApoth.ATTACHMENTS.register(modBus);
        modBus.addListener(dev.watdafawx.foxstweaks.infuser.InfuserApothNetwork::register);
        if (FMLEnvironment.dist.isClient() && ModList.get().isLoaded("enchantinginfuser") && ModList.get().isLoaded("apothic_enchanting"))
            dev.watdafawx.foxstweaks.client.infuser.InfuserClient.init();
        if (ModList.get().isLoaded("infuserapothcompat") && ModList.get().isLoaded("apothic_enchanting"))
            dev.watdafawx.foxstweaks.compat.InfuserApothServer.warnOldMod();

        // Dev-only check of the Infuser integration; `build.bat runInfuserCheck` (and the jei/bare/noei variants) set it.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && System.getProperty("foxstweaks.infuserCheck") != null)
            dev.watdafawx.foxstweaks.client.dev.InfuserCheck.install(System.getProperty("foxstweaks.infuserCheck"));

        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.tagPatternCheck") && ModList.get().isLoaded("ae2"))
            dev.watdafawx.foxstweaks.client.dev.TagPatternCheck.install();

        // Dev-only check of the Tag Card; `build.bat runTagCardCheck` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.tagCardCheck") && ModList.get().isLoaded("ae2"))
            dev.watdafawx.foxstweaks.client.dev.TagCardCheck.install();

        // Dev-only end-to-end check of the tag bus editor; `build.bat runTagBusCheck` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.tagBusCheck") && ModList.get().isLoaded("extendedae"))
            dev.watdafawx.foxstweaks.client.dev.TagBusCheck.install();

        // Dev-only check of the super machine cards and InsaneAE boost; `build.bat runSuperMachineCheck` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.superMachineCheck") && ModList.get().isLoaded("ae2"))
            dev.watdafawx.foxstweaks.client.dev.SuperMachineCheck.install();

        // Dev-only parity check for the TACZ model fast path; `build.bat taczCheck` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.taczCheck") && ModList.get().isLoaded("tacz"))
            dev.watdafawx.foxstweaks.client.dev.TaczModelCheck.install();

        // Dev-only screenshot of the Relics auto-level toggle; `build.bat relicsShot` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.relicsShot") && ModList.get().isLoaded(RELICS))
            dev.watdafawx.foxstweaks.client.dev.RelicsShot.install();

        // Dev-only check of the overworld-copy portals; `build.bat runPortalShot` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.portalShot"))
            dev.watdafawx.foxstweaks.client.dev.PortalShot.install();

        // Dev-only check of the toggle overlay; `build.bat runToggleShot` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.toggleShot"))
            dev.watdafawx.foxstweaks.client.dev.ToggleShot.install();

        // Dev-only check for EMI Slim; `build.bat runEmiSlimCheck` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.emiSlimCheck") && ModList.get().isLoaded("emi"))
            dev.watdafawx.foxstweaks.client.dev.EmiSlimCheck.install();

        // Dev-only check for the search box assist; `build.bat runSearchAssistCheck` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.searchAssistCheck"))
            dev.watdafawx.foxstweaks.client.dev.SearchAssistCheck.install();

        // Dev-only check of the search assist inside EMI / JEI / AE2; `build.bat runSearch{Emi,Jei,Ae2}Check` sets the mode.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && System.getProperty("foxstweaks.searchModsCheck") != null)
            dev.watdafawx.foxstweaks.client.dev.SearchAssistModsCheck.install(System.getProperty("foxstweaks.searchModsCheck"));

        // Dev-only check for the Kaleidoscope Grilling skewer cache; `build.bat runGrillingCheck` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.grillingCheck") && ModList.get().isLoaded("kaleidoscope_grilling"))
            dev.watdafawx.foxstweaks.client.dev.GrillingCheck.install();

        // Dev-only check for Functional Storage drawer display culling; `build.bat runDrawerCullingCheck` sets it.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.drawerCullingCheck") && ModList.get().isLoaded("functionalstorage"))
            dev.watdafawx.foxstweaks.client.dev.DrawerCullingCheck.install();

        // Dev-only end-to-end check of the Data Workbench; `build.bat runDataWorkbenchCheck` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.dataWorkbenchCheck") && ModList.get().isLoaded("botanypots"))
            dev.watdafawx.foxstweaks.client.dev.DataWorkbenchCheck.install();

        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.tooltipCheck"))
            dev.watdafawx.foxstweaks.client.dev.TooltipCheck.install();

        // Dev-only end-to-end check of the trade editor; `build.bat runTradesCheck` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.tradesCheck"))
            dev.watdafawx.foxstweaks.client.dev.TradesCheck.install();

        // Dev-only check of the Data Workbench's Loot tab; `build.bat runLootCheck` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.lootCheck"))
            dev.watdafawx.foxstweaks.client.dev.LootCheck.install();

        // Dev-only check of the recipe studio (visual editor, templates, removal rules); `gradlew runRecipeStudioCheck`.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.recipeStudioCheck"))
            dev.watdafawx.foxstweaks.client.dev.RecipeStudioCheck.install();

        // Dev-only check of the attribute dial screen; `build.bat runAttributeDialCheck` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.attributeDialCheck"))
            dev.watdafawx.foxstweaks.client.dev.AttributeDialCheck.install();

        // Dev-only end-to-end check of the Biome Changer & Terrain Flattener wands; `build.bat runTerraformCheck`.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.terraformCheck"))
            dev.watdafawx.foxstweaks.client.dev.TerraformCheck.install();

        // Dev-only check of the Shrink hotkey and settings key; `build.bat runShrinkCheck` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.shrinkCheck") && ModList.get().isLoaded("shrink") && ModList.get().isLoaded(CURIOS))
            dev.watdafawx.foxstweaks.client.dev.ShrinkCheck.install();

        // Dev-only check + screenshots of the Tab performance overlay and mini-HUD; `build.bat runPerfShot` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.perfShot"))
            dev.watdafawx.foxstweaks.client.dev.PerfShot.install();

        // Dev-only end-to-end check of the FPS hotspot tools; `build.bat runFpsCheck` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.fpsCheck"))
            dev.watdafawx.foxstweaks.client.dev.FpsCheck.install();

        // Dev-only end-to-end check of virtual spawn anchors; `build.bat runAnchorCheck` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.anchorCheck"))
            dev.watdafawx.foxstweaks.client.dev.AnchorCheck.install();

        // Dev-only check of the Spawn Ward screen; `build.bat runSpawnWardCheck` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.spawnWardCheck") && ModList.get().isLoaded("torchmaster"))
            dev.watdafawx.foxstweaks.client.dev.SpawnWardCheck.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.rainShieldShot"))
            dev.watdafawx.foxstweaks.client.dev.RainShieldShot.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.spawnWardOutlineCheck") && ModList.get().isLoaded("torchmaster"))
            dev.watdafawx.foxstweaks.client.dev.SpawnWardOutlineCheck.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.guiKitPreview"))
            dev.watdafawx.foxstweaks.client.dev.GuiKitPreviewCheck.install();

        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.effectsCheck"))
            dev.watdafawx.foxstweaks.client.dev.EffectsCheck.install();

        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && dev.watdafawx.foxstweaks.client.dev.Dev1080p.wanted())
            dev.watdafawx.foxstweaks.client.dev.Dev1080p.install();

        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramAssetCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramAssetCheck.install();

        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramEntityAnimCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramEntityAnimCheck.install();

        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.createHologramCheck") && ModList.get().isLoaded("create"))
            dev.watdafawx.foxstweaks.client.dev.CreateHologramCheck.install();

        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.largeToolboxCheck") && ModList.get().isLoaded("create"))
            dev.watdafawx.foxstweaks.client.dev.LargeToolboxCheck.install();

        // Dev-only end-to-end check of holograms; `build.bat runHologramCheck` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramCheck.install();

        // Dev-only check of the simple hologram editor; `build.bat runHologramCreatorCheck` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramCreatorCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramCreatorCheck.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramSimpleCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramSimpleCheck.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramFurnitureCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramFurnitureCheck.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramTimelineCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramTimelineCheck.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramTimeline2Check"))
            dev.watdafawx.foxstweaks.client.dev.HologramTimeline2Check.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramTimeline3Check"))
            dev.watdafawx.foxstweaks.client.dev.HologramTimeline3Check.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramTimeline4Check"))
            dev.watdafawx.foxstweaks.client.dev.HologramTimeline4Check.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramGroupsCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramGroupsCheck.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramSimpleMoreCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramSimpleMoreCheck.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramTypedCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramTypedCheck.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramSimpleDCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramSimpleDCheck.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramSimpleECheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramSimpleECheck.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramSimpleFCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramSimpleFCheck.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramSimpleGCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramSimpleGCheck.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramSimpleICheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramSimpleICheck.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramSimpleKCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramSimpleKCheck.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramTabsCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramTabsCheck.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramSimpleHCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramSimpleHCheck.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramSimpleJCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramSimpleJCheck.install();
        // Dev-only check of player-attached holograms; `build.bat runHologramAttachCheck` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramAttachCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramAttachCheck.install();
        // Dev-only check of music-reactive holograms; `build.bat runHologramAudioCheck` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramAudioCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramAudioCheck.install();

        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramTextCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramTextCheck.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramModelCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramModelCheck.install();
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramJarCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramJarCheck.install();
        // Dev-only check of IMAGE hologram layers; `build.bat runHologramImageCheck`.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramImageCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramImageCheck.install();
        // Dev-only check of hologram part cropping; `build.bat runHologramCropCheck`.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramCropCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramCropCheck.install();
        // Dev-only check of the 32x size limit and screen-effect layers; `build.bat runHologramLensCheck`.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && (Boolean.getBoolean("foxstweaks.hologramLensCheck")
                || Boolean.getBoolean("foxstweaks.hologramLensIrisCheck")))
            dev.watdafawx.foxstweaks.client.dev.HologramLensCheck.install();
        // Dev-only check of holograms behind glass/water; `build.bat runHologramGlassCheck`.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramGlassCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramGlassCheck.install();
        // Dev-only check of light-emitting hologram parts; `build.bat runHologramLightCheck`.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramLightCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramLightCheck.install();
        // Dev-only check of in-game picture/animation trimming and the restyled library; `build.bat runHologramTrimCheck`.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramTrimCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramTrimCheck.install();

        // Dev-only interactive QA driver (qa-cmd.txt); `build.bat runHologramQa` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramQa"))
            dev.watdafawx.foxstweaks.client.dev.HologramQaDev.install();

        // Dev-only end-to-end check of hologram grab mode; `build.bat runHologramGrabCheck` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramGrabCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramGrabCheck.install();

        // Dev-only end-to-end check and benchmark of hologram structure grab; `build.bat runHologramStructureCheck`.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.hologramStructureCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramStructureCheck.install();

        // Dev-only check of the hologram asset browser; `build.bat runHologramPickerCheck` sets the property.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production
                && Boolean.getBoolean("foxstweaks.hologramPickerCheck"))
            dev.watdafawx.foxstweaks.client.dev.HologramPickerCheck.install();

        // Dev-only check that an anchor carries its owner's Apotheosis world tier; `build.bat runAnchorTierCheck`.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.anchorTierCheck"))
            dev.watdafawx.foxstweaks.client.dev.AnchorTierCheck.install();

        // Dev-only AE2 texture check of the GUI kit showcase; `build.bat runKitAe2Shot` (run-ward has AE2 and the dark pack).
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.kitAe2Shot") && ModList.get().isLoaded("ae2"))
            dev.watdafawx.foxstweaks.client.dev.KitShowcaseAe2Shot.install();

        // Dev-only check of the settings screen's sections; `build.bat runConfigCheck`.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.configCheck"))
            dev.watdafawx.foxstweaks.client.dev.ConfigScreenCheck.install();

        // Dev-only check + screenshots of the ME Variant Crafter; `build.bat runVariantCrafterCheck`.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production
                && Boolean.getBoolean("foxstweaks.variantCrafterCheck") && ModList.get().isLoaded("ae2"))
            dev.watdafawx.foxstweaks.ae2variant.client.dev.VariantCrafterCheck.install();

        // Dev-only headless checks of the item magnet and the Magnetar; `runMagnetCheck` and `runMagnetRulesCheck` set the properties.
        if (!FMLEnvironment.production && Boolean.getBoolean("foxstweaks.magnetCheck"))
            dev.watdafawx.foxstweaks.dev.MagnetCheck.install();
        if (!FMLEnvironment.production && Boolean.getBoolean("foxstweaks.magnetRulesCheck"))
            dev.watdafawx.foxstweaks.dev.MagnetRulesCheck.install();

        // Dev-only checks of their screens; `runMagnetUiCheck`, `runMagnetarUiCheck` and `runMagnetFilterShow` say which.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && System.getProperty("foxstweaks.magnetUi") != null)
            dev.watdafawx.foxstweaks.client.dev.MagnetUi.install();

        // Dev-only: stays open on a screen while tools/live.ps1 swaps changed code into it.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && System.getProperty("foxstweaks.live") != null)
            dev.watdafawx.foxstweaks.client.dev.LiveReload.install();

        // Dev-only end-to-end check of the Tick Monitor; `build.bat runTickMonitorCheck`.
        if (FMLEnvironment.dist.isClient() && !FMLEnvironment.production && Boolean.getBoolean("foxstweaks.tickMonitorCheck"))
            dev.watdafawx.foxstweaks.client.dev.TickMonitorCheck.install();
    }
}
