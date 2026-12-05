package dev.watdafawx.foxstweaks.client;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import com.mojang.logging.LogUtils;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

/**
 * The Entity Monitor's own client settings, in {@code config/foxstweaks-entitymon.properties}: per-player taste, not a
 * pack setting, so it stays out of the mod config (same reasoning as {@link HologramEditorPrefs}).
 */
public final class EntityMonitorPrefs {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Highest fixed scale offered; the window still caps it to what fits, like the vanilla option. */
    public static final int MAX_SCALE = 6;

    private static boolean loaded;
    /** {@link HologramEditorScale#AUTO} fits the window, 0 follows the game, 1..{@link #MAX_SCALE} is fixed. */
    private static int guiScale;

    private EntityMonitorPrefs() {
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("foxstweaks-entitymon.properties");
    }

    public static int guiScale() {
        load();
        return guiScale;
    }

    public static void setGuiScale(int scale) {
        load();
        int v = Math.max(HologramEditorScale.AUTO, Math.min(MAX_SCALE, scale));

        if (v != guiScale) {
            guiScale = v;
            save();
        }
    }

    private static void load() {
        if (loaded)
            return;

        loaded = true;
        Path f = file();

        if (!Files.isRegularFile(f))
            return;

        try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
            Properties p = new Properties();
            p.load(r);
            guiScale = Math.max(HologramEditorScale.AUTO, Math.min(MAX_SCALE, Integer.parseInt(p.getProperty("guiScale", "0").trim())));
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Entity Monitor settings unreadable, using defaults: {}", e.toString());
        }
    }

    private static void save() {
        Properties p = new Properties();
        p.setProperty("guiScale", Integer.toString(guiScale));

        try (Writer w = Files.newBufferedWriter(file(), StandardCharsets.UTF_8)) {
            p.store(w, "Fox's Tweaks Entity Monitor: guiScale -1 = fit the window, 0 = the game's, 1-" + MAX_SCALE + " = fixed");
        } catch (IOException e) {
            LOGGER.warn("Could not save Entity Monitor settings: {}", e.toString());
        }
    }
}
