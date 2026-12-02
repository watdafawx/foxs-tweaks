package dev.watdafawx.foxstweaks.client;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.hologram.HologramEffect;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Client-side hologram editor preferences: which editor opens first (Creator or Studio) and the player's own
 * saved looks. Kept in {@code config/foxstweaks-hologram-editor.nbt}, outside the mod config on purpose: it is
 * per-player taste, not a setting anyone would edit by hand, and a look is an effect list, which NBT already
 * round-trips through {@link HologramEffect#listToTag}.
 */
public final class HologramEditorPrefs {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final int MAX_LOOKS = 12;

    /** A saved look: a name and the full effect list (FX and motion) it applies. */
    public record Look(String name, List<HologramEffect> effects) {
    }

    private static boolean loaded;
    private static boolean startInCreator = true;
    /** Simple editor (start cards, one bottom bar) instead of the full Creator panels. */
    private static boolean simpleEditor = true;
    private static int guiScale;
    private static final List<Look> looks = new ArrayList<>();

    private HologramEditorPrefs() {
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("foxstweaks-hologram-editor.nbt");
    }

    /**
     * The full editor's dev checks drive {@link HologramScreen} directly; opening the Creator first would put a
     * different screen in front of them. Their system properties pin the old behaviour.
     */
    private static boolean devPinsStudio() {
        return Boolean.getBoolean("foxstweaks.hologramCheck")
                || Boolean.getBoolean("foxstweaks.hologramPickerCheck")
                || Boolean.getBoolean("foxstweaks.hologramGrabCheck")
                || Boolean.getBoolean("foxstweaks.hologramStructureCheck");
    }

    public static boolean startInCreator() {
        load();
        return startInCreator && !devPinsStudio();
    }

    public static void setStartInCreator(boolean creator) {
        load();
        if (startInCreator != creator) {
            startInCreator = creator;
            save();
        }
    }

    /**
     * The simple editor is the default. Every older dev check drives the full Creator panels, so any
     * {@code foxstweaks.*Check} property pins the full one, except the simple editor's own check.
     */
    public static boolean simpleEditor() {
        load();
        if (Boolean.getBoolean("foxstweaks.hologramSimpleCheck") || Boolean.getBoolean("foxstweaks.hologramTimelineCheck")
                || Boolean.getBoolean("foxstweaks.hologramGroupsCheck")
                || Boolean.getBoolean("foxstweaks.hologramSimpleMoreCheck")
                || Boolean.getBoolean("foxstweaks.hologramTypedCheck")
                || Boolean.getBoolean("foxstweaks.hologramSimpleDCheck")
                || Boolean.getBoolean("foxstweaks.hologramSimpleECheck")
                || Boolean.getBoolean("foxstweaks.hologramSimpleFCheck")
                || Boolean.getBoolean("foxstweaks.hologramSimpleGCheck")
                || Boolean.getBoolean("foxstweaks.hologramSimpleHCheck")
                || Boolean.getBoolean("foxstweaks.hologramTimeline2Check")
                || Boolean.getBoolean("foxstweaks.hologramTimeline3Check"))
            return simpleEditor;
        for (String key : System.getProperties().stringPropertyNames())
            if (key.startsWith("foxstweaks.") && key.endsWith("Check") && Boolean.getBoolean(key))
                return false;
        return simpleEditor;
    }

    public static void setSimpleEditor(boolean simple) {
        load();
        if (simpleEditor != simple) {
            simpleEditor = simple;
            save();
        }
    }

    /** The editor's own GUI scale: 0 follows the game, 1-4 is fixed. */
    public static int guiScale() {
        load();
        return guiScale;
    }

    public static void setGuiScale(int scale) {
        load();
        int v = Math.max(0, Math.min(HologramEditorScale.MAX, scale));
        if (guiScale != v) {
            guiScale = v;
            save();
        }
    }

    public static List<Look> looks() {
        load();
        return List.copyOf(looks);
    }

    public static void addLook(List<HologramEffect> effects) {
        load();
        if (looks.size() >= MAX_LOOKS)
            looks.remove(0);
        int n = 1;
        for (Look l : looks) {
            if (l.name().startsWith("Look "))
                n = Math.max(n, parseOr(l.name().substring(5), 0) + 1);
        }
        looks.add(new Look("Look " + n, List.copyOf(effects)));
        save();
    }

    public static void removeLook(int index) {
        load();
        if (index >= 0 && index < looks.size()) {
            looks.remove(index);
            save();
        }
    }

    private static int parseOr(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static void load() {
        if (loaded)
            return;
        loaded = true;
        Path f = file();
        if (!Files.isRegularFile(f))
            return;
        try {
            CompoundTag root = NbtIo.read(f);
            if (root == null)
                return;
            if (root.contains("startInCreator"))
                startInCreator = root.getBoolean("startInCreator");
            if (root.contains("simpleEditor"))
                simpleEditor = root.getBoolean("simpleEditor");
            if (root.contains("guiScale"))
                guiScale = Math.max(0, Math.min(HologramEditorScale.MAX, root.getInt("guiScale")));
            ListTag list = root.getList("looks", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size() && looks.size() < MAX_LOOKS; i++) {
                CompoundTag t = list.getCompound(i);
                looks.add(new Look(t.getString("name"),
                        HologramEffect.listFromTag(t.getList("effects", Tag.TAG_COMPOUND))));
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not read {}: {}", f, e.toString());
        }
    }

    private static void save() {
        CompoundTag root = new CompoundTag();
        root.putBoolean("startInCreator", startInCreator);
        root.putInt("guiScale", guiScale);
        root.putBoolean("simpleEditor", simpleEditor);
        ListTag list = new ListTag();
        for (Look l : looks) {
            CompoundTag t = new CompoundTag();
            t.putString("name", l.name());
            t.put("effects", HologramEffect.listToTag(l.effects()));
            list.add(t);
        }
        root.put("looks", list);
        try {
            NbtIo.write(root, file());
        } catch (IOException e) {
            LOGGER.warn("Could not write {}: {}", file(), e.toString());
        }
    }
}
