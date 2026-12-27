package dev.watdafawx.foxstweaks.client.kit;

import dev.watdafawx.foxstweaks.ClientConfig;
import io.github.watdafawx.foxui.GuiKitTheme;
import io.github.watdafawx.foxui.KitBackdrop;
import io.github.watdafawx.foxui.KitPopovers;
import io.github.watdafawx.foxui.KitPreferences;
import io.github.watdafawx.foxui.KitScale;
import io.github.watdafawx.foxui.KitScaleBinding;
import io.github.watdafawx.foxui.KitScalePrefs;
import io.github.watdafawx.foxui.KitScaled;
import io.github.watdafawx.foxui.KitWindowDrag;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.PostChain;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

/**
 * This mod's side of Fox UI: where the GUI choices are stored, and the screen events routed into the shared popovers and
 * per-screen GUI scale. Everything else (popover, display cog, scale swap) is Fox UI's.
 */
public final class FoxKit {
    public static final KitPopovers POPOVERS = new KitPopovers();

    /** Screens without a prefs class of their own: one file, one key per screen. */
    private static final KitScalePrefs SCALES = new KitScalePrefs(
            FMLPaths.CONFIGDIR.get().resolve("foxstweaks-screen-scale.properties"),
            "Fox's Tweaks: GUI scale per screen (0 = game, -1 = auto, n = fixed)");

    /** Theme and glass live in the client config, under the names they had before Fox UI owned the menu. */
    public static final KitPreferences PREFS = new KitPreferences() {
        @Override
        public GuiKitTheme.Mode themeMode() {
            return ClientConfig.SPEC.isLoaded() ? GuiKitTheme.Mode.valueOf(ClientConfig.SPAWN_WARD_THEME.get().name()) : GuiKitTheme.Mode.AUTO;
        }

        @Override
        public void saveThemeMode(GuiKitTheme.Mode mode) {
            if (!ClientConfig.SPEC.isLoaded())
                return;

            ClientConfig.SPAWN_WARD_THEME.set(ClientConfig.SpawnWardThemeMode.valueOf(mode.name()));
            ClientConfig.SPAWN_WARD_THEME.save();
        }

        @Override
        public boolean glass() {
            return ClientConfig.SPEC.isLoaded() && ClientConfig.GUI_GLASS.get();
        }

        @Override
        public void saveGlass(boolean glass) {
            if (!ClientConfig.SPEC.isLoaded())
                return;

            ClientConfig.GUI_GLASS.set(glass);
            ClientConfig.GUI_GLASS.save();
        }

        @Override
        public int glassBlur() {
            return ClientConfig.SPEC.isLoaded() ? ClientConfig.GUI_GLASS_BLUR.get() : 0;
        }

        @Override
        public void saveGlassBlur(int percent) {
            if (!ClientConfig.SPEC.isLoaded())
                return;

            ClientConfig.GUI_GLASS_BLUR.set(percent);
            ClientConfig.GUI_GLASS_BLUR.save();
        }

        @Override
        public int scale(String key) {
            return SCALES.get(key);
        }

        @Override
        public void saveScale(String key, int saved) {
            SCALES.set(key, saved);
        }
    };

    /** The game's menu blur, which {@code GameRenderer} keeps private. */
    public interface BlurSource {
        @Nullable PostChain foxstweaks$blurEffect();
    }

    private static boolean installed;

    private FoxKit() {
    }

    /**
     * Blurs the world behind a Frosted Glass screen, as strongly as the Blur slider says. {@link KitScaled} screens get it by
     * themselves, unless they answer {@code blursWorld()} with false; any other screen calls this first in {@code renderBackground}.
     */
    public static void frost(GuiGraphics g, float partialTick) {
        var mc = Minecraft.getInstance();

        if (mc.level != null && PREFS.glass() && mc.gameRenderer instanceof BlurSource source)
            KitBackdrop.blur(g, source.foxstweaks$blurEffect(), partialTick, KitBackdrop.strength(PREFS));
    }

    /** Whether vanilla has to leave its own menu blur out: one of our glass screens is open, and its slider decides. */
    public static boolean ownsBlur() {
        var mc = Minecraft.getInstance();
        return mc.level != null && mc.screen != null && PREFS.glass() && (mc.screen instanceof KitScaled || KitBackdrop.isBlurred());
    }

    /** A panel the player can drag, kept in the same file as the screen scales. */
    public static KitWindowDrag windowDrag(String key) {
        return new KitWindowDrag(SCALES, key);
    }

    /** The Spawn Ward and Rain Shield screen keeps its scale in the client config instead of the file. */
    public static KitScaleBinding spawnWardScale(int fitW, int fitH) {
        return KitScaleBinding.of(() -> ClientConfig.SPEC.isLoaded() ? ClientConfig.SPAWN_WARD_GUI_SCALE.get() : KitScale.GAME, scale -> {
            if (!ClientConfig.SPEC.isLoaded())
                return;

            ClientConfig.SPAWN_WARD_GUI_SCALE.set(scale);
            ClientConfig.SPAWN_WARD_GUI_SCALE.save();
        }, (w, h) -> KitScale.autoScale(w, h, fitW, fitH), KitScaleBinding.DEFAULT_MAX);
    }

    public static void init() {
        if (installed)
            return;

        installed = true;
        var bus = NeoForge.EVENT_BUS;
        bus.addListener((ScreenEvent.Opening e) -> KitScale.onOpening(e.getNewScreen()));
        bus.addListener((ClientTickEvent.Post e) -> KitScale.onTick());

        // A screen being (re)built drops its old popovers, its init() attaches fresh ones; a closed one would stay in memory.
        bus.addListener((ScreenEvent.Init.Pre e) -> POPOVERS.forget(e.getScreen()));
        bus.addListener((ScreenEvent.Closing e) -> POPOVERS.forget(e.getScreen()));
        bus.addListener((RenderFrameEvent.Pre e) -> KitBackdrop.beginFrame());
        bus.addListener((ScreenEvent.Render.Pre e) -> {
            if (e.getScreen() instanceof KitScaled screen && screen.blursWorld())
                frost(e.getGuiGraphics(), e.getPartialTick());
        });
        bus.addListener((ScreenEvent.Render.Post e) ->
                POPOVERS.render(e.getScreen(), e.getGuiGraphics(), e.getMouseX(), e.getMouseY(), e.getPartialTick()));

        // Releases and drags go in even with no popover open: Fox UI also takes the release of the click that closed one.
        bus.addListener((ScreenEvent.MouseButtonPressed.Pre e) -> {
            if (POPOVERS.mouseClicked(e.getScreen(), e.getMouseX(), e.getMouseY(), e.getButton()))
                e.setCanceled(true);
        });
        bus.addListener((ScreenEvent.MouseButtonReleased.Pre e) -> {
            if (POPOVERS.mouseReleased(e.getScreen(), e.getMouseX(), e.getMouseY(), e.getButton()))
                e.setCanceled(true);
        });
        bus.addListener((ScreenEvent.MouseDragged.Pre e) -> {
            if (POPOVERS.mouseDragged(e.getScreen(), e.getMouseX(), e.getMouseY(), e.getMouseButton(), e.getDragX(), e.getDragY()))
                e.setCanceled(true);
        });
        bus.addListener((ScreenEvent.MouseScrolled.Pre e) -> {
            if (POPOVERS.mouseScrolled(e.getScreen(), e.getMouseX(), e.getMouseY(), e.getScrollDeltaX(), e.getScrollDeltaY()))
                e.setCanceled(true);
        });
        bus.addListener((ScreenEvent.KeyPressed.Pre e) -> {
            if (POPOVERS.keyPressed(e.getScreen(), e.getKeyCode(), e.getScanCode(), e.getModifiers()))
                e.setCanceled(true);
        });
        bus.addListener((ScreenEvent.CharacterTyped.Pre e) -> {
            if (POPOVERS.charTyped(e.getScreen(), e.getCodePoint(), e.getModifiers()))
                e.setCanceled(true);
        });
    }
}
