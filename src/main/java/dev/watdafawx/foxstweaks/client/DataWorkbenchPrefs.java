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
 * The Data Workbench's own client settings, in {@code config/foxstweaks-datawb.properties}: per-player taste, not a
 * pack setting, so it stays out of the mod config (same reasoning as {@link HologramEditorPrefs}).
 */
public final class DataWorkbenchPrefs {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Highest fixed scale offered; the window still caps it to what fits, like the vanilla option. */
    public static final int MAX_SCALE = 6;

    private static boolean loaded;
    /** {@link HologramEditorScale#AUTO} fits the window, 0 follows the game, 1..{@link #MAX_SCALE} is fixed. */
    private static int guiScale = HologramEditorScale.AUTO;
    private static String look = "vanilla";
    /** Item ids of the grid's pinned (right-click) and recently picked items. */
    private static final java.util.List<String> PINS = new java.util.ArrayList<>();
    private static final java.util.List<String> RECENTS = new java.util.ArrayList<>();
    private static final int RECENT_MAX = 24;

    private DataWorkbenchPrefs() {
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("foxstweaks-datawb.properties");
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

    public static String look() {
        load();
        return look;
    }

    public static void setLook(String id) {
        load();
        look = id;
        save();
    }

    public static java.util.List<String> pins() {
        load();
        return PINS;
    }

    public static java.util.List<String> recents() {
        load();
        return RECENTS;
    }

    public static void togglePin(String id) {
        load();

        if (!PINS.remove(id))
            PINS.add(id);

        save();
    }

    public static void addRecent(String id) {
        load();
        RECENTS.remove(id);
        RECENTS.add(0, id);

        while (RECENTS.size() > RECENT_MAX)
            RECENTS.remove(RECENTS.size() - 1);

        save();
    }

    private static void ids(java.util.List<String> into, String csv) {
        for (String id : csv.split(","))
            if (!id.isBlank())
                into.add(id.trim());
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
            look = p.getProperty("look", "vanilla").trim();
            ids(PINS, p.getProperty("pins", ""));
            ids(RECENTS, p.getProperty("recents", ""));
            guiScale = Math.max(HologramEditorScale.AUTO, Math.min(MAX_SCALE, Integer.parseInt(p.getProperty("guiScale", Integer.toString(HologramEditorScale.AUTO)).trim())));
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Data Workbench settings unreadable, using defaults: {}", e.toString());
        }
    }

    private static void save() {
        Properties p = new Properties();
        p.setProperty("guiScale", Integer.toString(guiScale));
        p.setProperty("look", look);
        p.setProperty("pins", String.join(",", PINS));
        p.setProperty("recents", String.join(",", RECENTS));

        try (Writer w = Files.newBufferedWriter(file(), StandardCharsets.UTF_8)) {
            p.store(w, "Fox's Tweaks Data Workbench: guiScale -1 = fit the window, 0 = the game's, 1-" + MAX_SCALE + " = fixed");
        } catch (IOException e) {
            LOGGER.warn("Could not save Data Workbench settings: {}", e.toString());
        }
    }
}
