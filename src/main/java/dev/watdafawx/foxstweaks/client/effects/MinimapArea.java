package dev.watdafawx.foxstweaks.client.effects;

import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.client.compat.FtbMinimapArea;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Rect2i;
import net.neoforged.fml.ModList;

/**
 * Where the minimap is, in GUI pixels, so the effects HUD can stand beside it. JourneyMap's and Xaero's are not in their
 * APIs, so those are read by name; a version where that fails counts as "there is a map, but nobody knows where".
 */
public final class MinimapArea {
    /** {@code area} is null when no minimap shows; {@code known} is false when one may show somewhere unreadable. */
    public record Found(Rect2i area, boolean known) {
    }

    private static Found last = new Found(null, true);
    private static long readAt = -1000;
    private static boolean warned;

    private MinimapArea() {
    }

    public static Found find() {
        long now = net.minecraft.Util.getMillis();

        // Minimaps move when their owner's settings change, not every frame.
        if (now - readAt < 250)
            return last;

        readAt = now;

        try {
            last = read();
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            if (!warned)
                LogUtils.getLogger().info("The effects HUD cannot read the minimap's position and goes top left: {}", e.toString());

            warned = true;
            last = new Found(null, false);
        }

        return last;
    }

    private static Found read() throws ReflectiveOperationException {
        Rect2i area = null;

        if (ModList.get().isLoaded("journeymap"))
            area = journeyMap();

        if (area == null && ModList.get().isLoaded("ftbchunks"))
            area = FtbMinimapArea.get();

        if (area == null && (ModList.get().isLoaded("xaerominimap") || ModList.get().isLoaded("xaerominimapfair")))
            area = xaero();

        return new Found(area, true);
    }

    private static Rect2i journeyMap() throws ReflectiveOperationException {
        var type = Class.forName("journeymap.client.ui.UIManager");
        Object ui = type.getField("INSTANCE").get(null);

        if (!(boolean) type.getMethod("isMiniMapEnabled").invoke(ui))
            return null;

        Object map = type.getMethod("getMiniMap").invoke(ui);
        Object vars = map.getClass().getMethod("getDisplayVars").invoke(map);

        // Not laid out yet: the first frames of a world.
        if (vars == null)
            return null;

        double scale = Minecraft.getInstance().getWindow().getGuiScale();
        int margin = number(vars, "marginX");
        int x = number(vars, "textureX") - margin, width = number(vars, "minimapWidth") + 2 * margin;
        return new Rect2i((int) (x / scale), (int) (number(vars, "textureY") / scale), (int) Math.ceil(width / scale),
                (int) Math.ceil(number(vars, "minimapHeight") / scale));
    }

    private static int number(Object of, String field) throws ReflectiveOperationException {
        return of.getClass().getField(field).getInt(of);
    }

    private static Rect2i xaero() throws ReflectiveOperationException {
        Object module = Class.forName("xaero.hud.minimap.BuiltInHudModules").getField("MINIMAP").get(null);
        Object session = module.getClass().getMethod("getCurrentSession").invoke(module);

        if (session == null || !(boolean) session.getClass().getMethod("isActive").invoke(session))
            return null;

        var window = Minecraft.getInstance().getWindow();
        double scale = window.getGuiScale();
        var type = session.getClass();
        return new Rect2i((int) type.getMethod("getEffectiveX", int.class, double.class).invoke(session, window.getGuiScaledWidth(), scale),
                (int) type.getMethod("getEffectiveY", int.class, double.class).invoke(session, window.getGuiScaledHeight(), scale),
                (int) type.getMethod("getWidth", double.class).invoke(session, scale),
                (int) type.getMethod("getHeight", double.class).invoke(session, scale));
    }
}
