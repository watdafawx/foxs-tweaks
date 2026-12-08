package dev.watdafawx.foxstweaks.hologram;

import java.util.List;
import java.util.Map;

/** Skybox settings are ordinary layer props so they travel with holograms and their previews. */
public final class HologramSkybox {
    public static final String PANORAMA = "skyasset", END_PANORAMA = "skyendasset";
    public static final List<String> PANORAMAS = List.of(PANORAMA, END_PANORAMA);

    public record Slider(String key, String label, float initial, float min, float max, float step, String tooltip) {
        public float read(Map<String, String> props) {
            try {
                float value = Float.parseFloat(props.getOrDefault(key, Float.toString(initial)));
                return Float.isFinite(value) ? Math.clamp(value, min, max) : initial;
            } catch (NumberFormatException e) {
                return initial;
            }
        }
    }

    public static final Slider WIDTH = new Slider("skywidth", "Width", 6, 0.5F, 32, 0.25F, "Opening width or dome diameter in blocks.");
    public static final Slider HEIGHT = new Slider("skyheight", "Height", 4, 0.5F, 32, 0.25F, "Opening height in blocks.");
    public static final Slider OPACITY = new Slider("skyopacity", "Opacity", 1, 0, 1, 0.05F, "How strongly the sky replaces the background.");
    public static final Slider FEATHER = new Slider("skyfeather", "Edge fade", 0.2F, 0, 1, 0.02F, "Softens the opening edge or the transition as you leave a dome.");
    public static final Slider CLOUDS = new Slider("skyclouds", "Edge clouds", 0.55F, 0, 1, 0.05F, "Cloud coverage around the edge.");
    public static final Slider DRIFT = new Slider("skydrift", "Cloud drift", 0.25F, 0, 2, 0.05F, "How fast the clouds drift.");
    public static final Slider YAW = new Slider("skyyaw", "Sky rotation", 0, 0, 360, 5, "Turns the panorama without rotating the opening.");
    public static final Slider TIME = new Slider("skytime", "Local time", 6000, 0, 23999, 100, "Frozen sky time in Minecraft ticks.");
    public static final Slider START = new Slider("skystart", "Start time", 6000, 0, 23999, 100, "Minecraft ticks. 6000 is noon, 12000 is sunset and 18000 is midnight.");
    public static final Slider END = new Slider("skyend", "End time", 18000, 0, 23999, 100, "Minecraft ticks. A lower end time wraps through midnight.");
    public static final Slider PERIOD = new Slider("skyperiod", "Loop seconds", 60, 1, 300, 1, "Time for a full there-and-back loop.");

    public static float radius(HologramLayer layer) {
        float halfWidth = WIDTH.read(layer.props()) * 0.5F;
        return "dome".equals(layer.id()) ? halfWidth
                : (float) Math.hypot(halfWidth, HEIGHT.read(layer.props()) * 0.5F);
    }

    private HologramSkybox() {
    }
}
