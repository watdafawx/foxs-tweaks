package dev.watdafawx.foxstweaks.client.settings;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import dev.watdafawx.foxstweaks.client.settings.Setting.File;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.common.ModConfigSpec.ConfigValue;

/**
 * The values as one opening of {@link SettingsScreen} sees them. A change works at once; the files are written when the screen closes
 * ({@link #save}). Until then each change is also kept here: a save of the same file, by another screen or by the theme menu, makes
 * FML read the file again about a second later, which throws away whatever was set in between.
 */
final class SettingsSession {
    private final Map<Setting, Object> pending = new LinkedHashMap<>();
    private final Map<Setting, Object> before = new HashMap<>();

    SettingsSession() {
        for (Setting s : SettingsCatalogue.settings())
            before.put(s, get(s));
    }

    Object get(Setting s) {
        Object kept = pending.get(s);
        return kept != null ? kept : s.file.spec.isLoaded() ? s.value.get() : s.fallback();
    }

    boolean on(Setting s) {
        return get(s) instanceof Boolean on && on;
    }

    double number(Setting s) {
        return ((Number) get(s)).doubleValue();
    }

    /** Sets it unless it may not be changed now or the file would not take it. */
    boolean set(Setting s, Object v) {
        if (locked(s) || !s.file.spec.isLoaded() || !s.spec.test(v))
            return false;

        Object copy = v instanceof List<?> list ? new ArrayList<>(list) : v;
        pending.put(s, copy);
        write(s.value, copy);
        return true;
    }

    @SuppressWarnings("unchecked")
    private static <T> void write(ConfigValue<T> value, Object v) {
        value.set((T) v);
    }

    /** Something else set these and saved them: what was changed here before no longer counts. */
    void forget(List<Setting> settings) {
        settings.forEach(pending::remove);
    }

    /** Writes the files that changed. */
    void save() {
        var files = EnumSet.noneOf(File.class);

        pending.forEach((s, v) -> {
            // The world may be gone by now, and its file with it
            if (!s.file.spec.isLoaded())
                return;

            write(s.value, v);
            files.add(s.file);
        });
        pending.clear();
        files.forEach(f -> f.spec.save());
    }

    // ---- what changed

    boolean custom(Setting s) {
        return !Objects.equals(get(s), s.fallback());
    }

    /** Changed since the screen was opened. */
    boolean changed(Setting s) {
        return !Objects.equals(get(s), before.get(s));
    }

    Object before(Setting s) {
        return before.get(s);
    }

    // ---- who may

    boolean locked(Setting s) {
        return s.file == File.SERVER && !ownsWorld();
    }

    /** In a world of this game that nobody else can join: NeoForge forbids editing the world file otherwise. */
    static boolean ownsWorld() {
        var server = Minecraft.getInstance().getSingleplayerServer();
        return server != null && !server.isPublished() && File.SERVER.spec.isLoaded();
    }

    static boolean onServer() {
        var mc = Minecraft.getInstance();
        return mc.level != null && !mc.hasSingleplayerServer();
    }

    /** Why the settings of the world file cannot be changed now. */
    static String lockReason() {
        var mc = Minecraft.getInstance();
        return Setting.text(mc.level == null ? "lock.no_world" : mc.hasSingleplayerServer() ? "lock.lan" : "lock.server");
    }
}
