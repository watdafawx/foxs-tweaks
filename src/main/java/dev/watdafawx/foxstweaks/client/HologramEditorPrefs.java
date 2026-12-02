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
 * Client-side hologram editor preferences (editor GUI scale and the like) and the player's own saved looks. Kept in {@code config/foxstweaks-hologram-editor.nbt}, outside the mod config on purpose: it is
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
    /**
     * Auto-fit by default in a real game; dev runs keep the game's scale, because the in-game checks assert text fit at
     * GUI 2, 3 and 4 and set those through the vanilla option.
     */
    private static int guiScale = net.neoforged.fml.loading.FMLLoader.isProduction() ? HologramEditorScale.AUTO : 0;
    /** Editor font choice; only meaningful while {@link #uiFontSet}, else {@link #defaultUiFont} decides. */
    private static int uiFont;
    /** True once the player (or a check) picked a font: an explicit choice always beats the default. */
    private static boolean uiFontSet;
    private static int uiFontSize = 1;
    /** Timeline strip height in GUI pixels; 0 = the default (smallest) height. */
    private static int tlHeight;
    private static final List<Look> looks = new ArrayList<>();
    private static final List<Blueprint> blueprints = new ArrayList<>();
    /** Most blueprints kept; saving another drops the oldest. */
    public static final int MAX_BLUEPRINTS = 24;

    /** A saved hologram: a name and the spec tag of its content (no id, no position, no attachment). */
    public record Blueprint(String name, CompoundTag tag) {
    }

    /**
     * The font used when nobody chose one: Smooth in a real game (the Minecraft bitmap font is hard to read at the
     * editor's small sizes), the game's own font in dev runs so the in-game checks keep measuring against it. Same
     * pattern as the editor GUI scale's auto mode.
     */
    public static int defaultUiFont(boolean production) {
        return production ? 1 : 0;
    }

    private HologramEditorPrefs() {
    }

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("foxstweaks-hologram-editor.nbt");
    }

    /** The editor's own GUI scale: {@link HologramEditorScale#AUTO} fits the window, 0 follows the game, 1-4 is fixed. */
    public static int guiScale() {
        load();
        return guiScale;
    }

    public static void setGuiScale(int scale) {
        load();
        int v = Math.max(HologramEditorScale.AUTO, Math.min(HologramEditorScale.MAX, scale));
        if (guiScale != v) {
            guiScale = v;
            save();
        }
    }

    /** Editor UI font: 0 Minecraft, 1 Smooth, 2 Unicode ({@link HologramUiFont}). */
    public static int uiFont() {
        return resolveUiFont(net.neoforged.fml.loading.FMLLoader.isProduction());
    }

    /** The font for a given environment: a saved choice always wins, else {@link #defaultUiFont}. */
    public static int resolveUiFont(boolean production) {
        load();
        return uiFontSet ? uiFont : defaultUiFont(production);
    }

    /** Dev checks: forget the player's font choice, so the environment default decides again (not saved). */
    public static void devForgetUiFont() {
        load();
        uiFontSet = false;
        HologramUiFont.clear();
    }

    /** Size of the Smooth font: 0 small, 1 normal, 2 large. */
    public static int uiFontSize() {
        load();
        return uiFontSize;
    }

    public static void setUiFont(int font, int size) {
        load();
        int f = Math.max(0, Math.min(HologramUiFont.NAMES.length - 1, font));
        int z = Math.max(0, Math.min(HologramUiFont.SIZES.length - 1, size));
        if (!uiFontSet || f != uiFont || z != uiFontSize) {
            uiFont = f;
            uiFontSet = true;
            uiFontSize = z;
            HologramUiFont.clear();
            save();
        }
    }

    /** The timeline strip's height the player dragged it to; 0 = the default. The Creator clamps it to what fits. */
    public static int tlHeight() {
        load();
        return tlHeight;
    }

    public static void setTlHeight(int height) {
        load();
        int v = Math.max(0, Math.min(4000, height));
        if (tlHeight != v) {
            tlHeight = v;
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

    public static List<Blueprint> blueprints() {
        load();
        return List.copyOf(blueprints);
    }

    /** Saves a blueprint; returns the name it got. An empty name becomes "Blueprint n". */
    public static String addBlueprint(String name, CompoundTag tag) {
        load();
        String n = name == null ? "" : name.strip();
        if (n.isEmpty()) {
            int next = 1;
            for (Blueprint b : blueprints) {
                if (b.name().startsWith("Blueprint "))
                    next = Math.max(next, parseOr(b.name().substring(10), 0) + 1);
            }
            n = "Blueprint " + next;
        }
        if (n.length() > 32)
            n = n.substring(0, 32);
        if (blueprints.size() >= MAX_BLUEPRINTS)
            blueprints.remove(0);
        blueprints.add(new Blueprint(n, tag.copy()));
        save();
        return n;
    }

    public static void removeBlueprint(int index) {
        load();
        if (index >= 0 && index < blueprints.size()) {
            blueprints.remove(index);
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
            // "editorScale" (1.83.0) replaced "guiScale": an old file always held 0 ("follow the game") even for
            // players who never chose it, so only a fixed scale someone picked carries over.
            if (root.contains("editorScale"))
                guiScale = Math.max(HologramEditorScale.AUTO, Math.min(HologramEditorScale.MAX, root.getInt("editorScale")));
            else if (root.getInt("guiScale") > 0)
                guiScale = Math.min(HologramEditorScale.MAX, root.getInt("guiScale"));
            if (root.contains("uiFont")) {
                uiFont = Math.max(0, Math.min(HologramUiFont.NAMES.length - 1, root.getInt("uiFont")));
                // Files before 1.85.0 always wrote uiFont, even for players who never chose: only the flag, or a value
                // other than the old default 0, counts as a choice.
                uiFontSet = root.getBoolean("uiFontSet") || uiFont != 0;
            }
            if (root.contains("uiFontSize"))
                uiFontSize = Math.max(0, Math.min(HologramUiFont.SIZES.length - 1, root.getInt("uiFontSize")));
            if (root.contains("tlHeight"))
                tlHeight = Math.max(0, Math.min(4000, root.getInt("tlHeight")));
            ListTag list = root.getList("looks", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size() && looks.size() < MAX_LOOKS; i++) {
                CompoundTag t = list.getCompound(i);
                looks.add(new Look(t.getString("name"),
                        HologramEffect.listFromTag(t.getList("effects", Tag.TAG_COMPOUND))));
            }
            ListTag bps = root.getList("blueprints", Tag.TAG_COMPOUND);
            for (int i = 0; i < bps.size() && blueprints.size() < MAX_BLUEPRINTS; i++) {
                CompoundTag t = bps.getCompound(i);
                if (t.contains("spec", Tag.TAG_COMPOUND))
                    blueprints.add(new Blueprint(t.getString("name"), t.getCompound("spec")));
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not read {}: {}", f, e.toString());
        }
    }

    private static void save() {
        CompoundTag root = new CompoundTag();
        root.putInt("editorScale", guiScale);
        if (uiFontSet) {
            root.putInt("uiFont", uiFont);
            root.putBoolean("uiFontSet", true);
        }
        root.putInt("uiFontSize", uiFontSize);
        root.putInt("tlHeight", tlHeight);
        ListTag list = new ListTag();
        for (Look l : looks) {
            CompoundTag t = new CompoundTag();
            t.putString("name", l.name());
            t.put("effects", HologramEffect.listToTag(l.effects()));
            list.add(t);
        }
        root.put("looks", list);
        ListTag bps = new ListTag();
        for (Blueprint b : blueprints) {
            CompoundTag t = new CompoundTag();
            t.putString("name", b.name());
            t.put("spec", b.tag());
            bps.add(t);
        }
        root.put("blueprints", bps);
        try {
            NbtIo.write(root, file());
        } catch (IOException e) {
            LOGGER.warn("Could not write {}: {}", file(), e.toString());
        }
    }
}
