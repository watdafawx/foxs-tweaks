package dev.watdafawx.foxstweaks.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import org.lwjgl.glfw.GLFW;

// Bus.MOD is deprecated-for-removal in newer NeoForge, but it is the correct API on 21.1 and
// keeps key registration off the dedicated server without hand-rolling a Dist check.
@SuppressWarnings("removal")
@EventBusSubscriber(modid = FoxsTweaks.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class FoxsTweaksKeys {
    public static final String CATEGORY = "key.categories." + FoxsTweaks.MODID;

    /**
     * Left Control by default, rebindable in Options -> Controls. Deliberately not Shift: Relics
     * claims Left Shift for opening its description screen, and Apotheosis hides affix detail
     * behind the normal tooltip, which is the collision this whole feature exists to sidestep.
     */
    public static final KeyMapping SHOW_AFFIX_INFO = new KeyMapping(
            "key." + FoxsTweaks.MODID + ".show_affix_info",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_LEFT_CONTROL,
            CATEGORY);

    /** Opens the held item's tooltip as a clickable affix-toggle overlay (see {@code client.ToggleKeyHandler}). Unbound by default - no vanilla key is free that wouldn't surprise someone. */
    public static final KeyMapping TOGGLE_AFFIXES = new KeyMapping(
            "key." + FoxsTweaks.MODID + ".toggle_affixes",
            InputConstants.Type.KEYSYM,
            InputConstants.UNKNOWN.getValue(),
            CATEGORY);

    /** Uses the Temporal Pouch in its Curios slot on the looked-at block (see {@code client.TemporalPouchKeyHandler}). Unbound by default. */
    public static final KeyMapping USE_TEMPORAL_POUCH = new KeyMapping(
            "key." + FoxsTweaks.MODID + ".use_temporal_pouch",
            InputConstants.Type.KEYSYM,
            InputConstants.UNKNOWN.getValue(),
            CATEGORY);

    /** Opens Relics' description screen for the relic under the cursor (see {@code relics.client.RelicQuickOpenHandler}). Unbound by default. */
    public static final KeyMapping OPEN_RELIC = new KeyMapping(
            "key." + FoxsTweaks.MODID + ".open_relic",
            InputConstants.Type.KEYSYM,
            InputConstants.UNKNOWN.getValue(),
            CATEGORY);

    /** Toggles shrinking with a Shrink "Shrinking Device" from the inventory (see {@code client.ShrinkKeyHandler}). Unbound by default. */
    public static final KeyMapping TOGGLE_SHRINK = new KeyMapping(
            "key." + FoxsTweaks.MODID + ".toggle_shrink",
            InputConstants.Type.KEYSYM,
            InputConstants.UNKNOWN.getValue(),
            CATEGORY);

    /** Opens the attribute dial (see {@code client.AttributeDialScreen}). Unbound by default. */
    public static final KeyMapping OPEN_ATTRIBUTE_DIAL = new KeyMapping(
            "key." + FoxsTweaks.MODID + ".open_attribute_dial",
            InputConstants.Type.KEYSYM,
            InputConstants.UNKNOWN.getValue(),
            CATEGORY);

    /** Opens the Fox's Tweaks settings screen (see {@code client.ConfigScreenKeys}). Unbound by default. */
    public static final KeyMapping OPEN_CONFIG = new KeyMapping(
            "key." + FoxsTweaks.MODID + ".open_config",
            InputConstants.Type.KEYSYM,
            InputConstants.UNKNOWN.getValue(),
            CATEGORY);

    /** Toggles the compact pinned performance mini-HUD (see {@code perf.ClientPerfTracker}). Unbound by default. */
    public static final KeyMapping TOGGLE_PERF_HUD = new KeyMapping(
            "key." + FoxsTweaks.MODID + ".toggle_perf_hud",
            InputConstants.Type.KEYSYM,
            InputConstants.UNKNOWN.getValue(),
            CATEGORY);

    /**
     * Moves the Tab performance cards (see {@code client.PerfOverlayMover}): pressed while the Tab overlay is
     * up it cycles the placement presets, pressed otherwise it opens the drag-to-place screen. Unbound by
     * default - there is no free vanilla key that would not surprise someone.
     */
    public static final KeyMapping MOVE_PERF_OVERLAY = new KeyMapping(
            "key." + FoxsTweaks.MODID + ".move_perf_overlay",
            InputConstants.Type.KEYSYM,
            InputConstants.UNKNOWN.getValue(),
            CATEGORY);

    /** Opens the FPS hotspot report from the last {@code /foxstweaks fps} scan (see {@code client.perf.FpsReportScreen}). Unbound by default. */
    public static final KeyMapping OPEN_FPS_REPORT = new KeyMapping(
            "key." + FoxsTweaks.MODID + ".open_fps_report",
            InputConstants.Type.KEYSYM,
            InputConstants.UNKNOWN.getValue(),
            CATEGORY);

    /** Opens the nearby & player-attached hologram picker (see {@code client.HologramNearbyScreen}). Unbound by default. */
    public static final KeyMapping OPEN_HOLOGRAMS = new KeyMapping(
            "key." + FoxsTweaks.MODID + ".open_holograms",
            InputConstants.Type.KEYSYM,
            InputConstants.UNKNOWN.getValue(),
            CATEGORY);

    /** Opens the Data Workbench for the held or hovered item. Unbound by default. */
    public static final KeyMapping OPEN_DATA_WORKBENCH = new KeyMapping(
            "key." + FoxsTweaks.MODID + ".open_data_workbench",
            InputConstants.Type.KEYSYM,
            InputConstants.UNKNOWN.getValue(),
            CATEGORY);

    /** Opens the Entity Monitor (entity tick cost, where, remove). Unbound by default. */
    public static final KeyMapping OPEN_ENTITY_MONITOR = new KeyMapping(
            "key." + FoxsTweaks.MODID + ".open_entity_monitor",
            InputConstants.Type.KEYSYM,
            InputConstants.UNKNOWN.getValue(),
            CATEGORY);

    /** Undoes the last Terrain Flattener or Biome Changer Wand edit. Unbound by default (Shift+Left-Click and Ctrl+Z also work while holding a wand). */
    public static final KeyMapping TERRAFORM_UNDO = new KeyMapping(
            "key." + FoxsTweaks.MODID + ".terraform_undo",
            InputConstants.Type.KEYSYM,
            InputConstants.UNKNOWN.getValue(),
            CATEGORY);

    /** Switches the item magnet on or off; with Shift it opens the magnet's menu. Unbound by default. */
    public static final KeyMapping MAGNET = new KeyMapping(
            "key." + FoxsTweaks.MODID + ".magnet",
            InputConstants.Type.KEYSYM,
            InputConstants.UNKNOWN.getValue(),
            CATEGORY);

    /** Shows every filtered effect, on the HUD and in inventories, until pressed again. Unbound by default. */
    public static final KeyMapping EFFECTS_SHOW_ALL = new KeyMapping(
            "key." + FoxsTweaks.MODID + ".effects_show_all",
            InputConstants.Type.KEYSYM,
            InputConstants.UNKNOWN.getValue(),
            CATEGORY);

    /** Steps through when Wire Node frames show: always, while holding a wire item, never. Unbound by default. */
    public static final KeyMapping WIRE_FRAMES = new KeyMapping(
            "key." + FoxsTweaks.MODID + ".wire_frames",
            InputConstants.Type.KEYSYM,
            InputConstants.UNKNOWN.getValue(),
            CATEGORY);

    /** Held while pulling a link with the Wire Tool: the touching blocks of the same sort come along. */
    public static final KeyMapping WIRE_GROUP = new KeyMapping(
            "key." + FoxsTweaks.MODID + ".wire_group",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_LEFT_CONTROL,
            CATEGORY);

    /** Held while pulling: every block of the same sort nearby comes along. */
    public static final KeyMapping WIRE_AREA = new KeyMapping(
            "key." + FoxsTweaks.MODID + ".wire_area",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_LEFT_ALT,
            CATEGORY);

    /** Dev checks hold the two Wire Tool keys with these. */
    public static boolean devWireGroupHeld, devWireAreaHeld;

    @SubscribeEvent
    public static void onRegisterKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(OPEN_DATA_WORKBENCH);
        event.register(OPEN_ENTITY_MONITOR);
        event.register(OPEN_FPS_REPORT);
        event.register(OPEN_HOLOGRAMS);
        event.register(OPEN_RELIC);
        event.register(SHOW_AFFIX_INFO);
        event.register(TOGGLE_AFFIXES);
        event.register(USE_TEMPORAL_POUCH);
        event.register(TOGGLE_SHRINK);
        event.register(OPEN_CONFIG);
        event.register(OPEN_ATTRIBUTE_DIAL);
        event.register(TOGGLE_PERF_HUD);
        event.register(MOVE_PERF_OVERLAY);
        event.register(TERRAFORM_UNDO);
        event.register(MAGNET);
        event.register(EFFECTS_SHOW_ALL);
        event.register(WIRE_FRAMES);
        event.register(WIRE_GROUP);
        event.register(WIRE_AREA);
    }

    /**
     * Whether the binding is currently held.
     *
     * <p>{@link KeyMapping#isDown()} stays false while a screen is open, and a tooltip only exists
     * while a screen is open, so the device has to be polled directly.
     */
    /** Dev checks hold the key with this: the real state comes straight from GLFW. */
    public static boolean devAffixInfoHeld;

    public static boolean isShowAffixInfoHeld() {
        return devAffixInfoHeld || isHeld(SHOW_AFFIX_INFO);
    }

    /** Asks the device, so it does not matter what else is bound to that key. */
    public static boolean isHeld(KeyMapping mapping) {
        InputConstants.Key key = mapping.getKey();

        if (key.getValue() == InputConstants.UNKNOWN.getValue())
            return false;

        long window = Minecraft.getInstance().getWindow().getWindow();

        return switch (key.getType()) {
            case KEYSYM -> InputConstants.isKeyDown(window, key.getValue());
            case MOUSE -> GLFW.glfwGetMouseButton(window, key.getValue()) == GLFW.GLFW_PRESS;
            default -> false;
        };
    }
}
