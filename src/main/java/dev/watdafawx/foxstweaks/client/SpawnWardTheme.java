package dev.watdafawx.foxstweaks.client;

import java.io.IOException;
import java.io.InputStreamReader;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;

/**
 * Colours for the Spawn Ward screen, taken from whatever resource packs are active, so it follows light and dark mode with
 * them (AE2 Darkmode re-skins vanilla's popup panel, buttons and text fields, and ships its own text colours in AE2's
 * {@code screens/common/palette.json}). With AE2 the panel is AE2's own (light by default) and the text follows its palette;
 * without AE2 it is vanilla's dark popup with light text.
 */
record SpawnWardTheme(int text, int muted, boolean dark, boolean ae2) {
    private static final ResourceLocation PALETTE = ResourceLocation.fromNamespaceAndPath("ae2", "screens/common/palette.json");
    /** No AE2: vanilla's popup panel, which is dark in every vanilla look. */
    private static final SpawnWardTheme VANILLA = new SpawnWardTheme(0xFFE0E0E0, 0xFFA0A0A0, true, false);

    static SpawnWardTheme load() {
        var res = Minecraft.getInstance().getResourceManager().getResource(PALETTE);
        if (res.isEmpty())
            return VANILLA;
        try (var in = new InputStreamReader(res.get().open(), java.nio.charset.StandardCharsets.UTF_8)) {
            JsonObject palette = JsonParser.parseReader(in).getAsJsonObject().getAsJsonObject("palette");
            int text = parse(palette, "DEFAULT_TEXT_COLOR", VANILLA.text());
            int muted = parse(palette, "MUTED_TEXT_COLOR", VANILLA.muted());
            double luma = (0.299 * ((text >> 16) & 255) + 0.587 * ((text >> 8) & 255) + 0.114 * (text & 255)) / 255.0;
            return new SpawnWardTheme(text, muted, luma > 0.6, true);
        } catch (IOException | RuntimeException e) {
            return VANILLA;
        }
    }

    private static int parse(JsonObject palette, String key, int fallback) {
        if (!palette.has(key))
            return fallback;
        String s = palette.get(key).getAsString().trim();
        if (s.startsWith("#"))
            s = s.substring(1);
        try {
            long v = Long.parseLong(s, 16);
            return (int) (s.length() <= 6 ? 0xFF000000L | v : v);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
