package dev.watdafawx.foxstweaks.client.dev;

import net.minecraft.client.Minecraft;
import net.neoforged.fml.ModList;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Dev-only: the shader-pack "setups" the hologram dev checks run under. "plain" is Iris off (or no Iris at all, which is
 * how the Sodium-only and vanilla runs go); every file in the run dir's {@code shaderpacks/} is one more setup. Iris
 * classes sit in a nested class so nothing here loads them unless Iris is installed.
 */
final class IrisSetups {
    static boolean irisLoaded() {
        return ModList.get().isLoaded("iris");
    }

    static boolean sodiumLoaded() {
        return ModList.get().isLoaded("sodium");
    }

    /** Pack file names found in the run dir, sorted. Empty without Iris. */
    static List<String> packs() {
        List<String> found = new ArrayList<>();
        if (!irisLoaded())
            return found;
        Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve("shaderpacks");
        try (var s = Files.list(dir)) {
            s.map(p -> p.getFileName().toString()).filter(n -> !n.endsWith(".txt")).sorted().forEach(found::add);
        } catch (IOException ignored) {
        }
        return found;
    }

    /** Short file-name-safe tag for screenshots. */
    static String tag(String pack) {
        String t = pack.replaceAll("[^A-Za-z0-9]+", "-").toLowerCase(Locale.ROOT);
        return t.length() > 24 ? t.substring(0, 24) : t;
    }

    /** Switches to {@code pack}; null on success, else the failure. */
    @Nullable
    static String use(String pack) {
        return Iris.use(pack);
    }

    /** Shaders off; null on success. */
    @Nullable
    static String disable() {
        return Iris.disable();
    }

    static String packName() {
        return Iris.name();
    }

    static boolean shadersActive() {
        return dev.watdafawx.foxstweaks.client.compat.IrisState.shadersActive();
    }

    private static final class Iris {
        @Nullable
        static String use(String name) {
            try {
                var cfg = net.irisshaders.iris.Iris.getIrisConfig();
                cfg.setShaderPackName(name);
                cfg.setShadersEnabled(true);
                cfg.save();
                net.irisshaders.iris.Iris.reload();
                return null;
            } catch (Throwable t) {
                return t.toString();
            }
        }

        @Nullable
        static String disable() {
            try {
                net.irisshaders.iris.api.v0.IrisApi.getInstance().getConfig().setShadersEnabledAndApply(false);
                return null;
            } catch (Throwable t) {
                return t.toString();
            }
        }

        static String name() {
            try {
                return net.irisshaders.iris.Iris.getCurrentPackName();
            } catch (Throwable t) {
                return "? " + t;
            }
        }
    }

    private IrisSetups() {
    }
}
