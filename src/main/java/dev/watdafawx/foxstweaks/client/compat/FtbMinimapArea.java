package dev.watdafawx.foxstweaks.client.compat;

import dev.ftb.mods.ftbchunks.client.FTBChunksClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Rect2i;

/** Where FTB Chunks draws its minimap; the sums are those of its {@code FTBChunksClient#renderHud}. Only loaded with FTB Chunks. */
public final class FtbMinimapArea {
    private FtbMinimapArea() {
    }

    public static Rect2i get() {
        if (!FTBChunksClientConfig.MINIMAP_ENABLED.get() || FTBChunksClientConfig.MINIMAP_VISIBILITY.get() == 0)
            return null;

        var window = Minecraft.getInstance().getWindow();
        int width = window.getGuiScaledWidth(), height = window.getGuiScaledHeight();
        double size = FTBChunksClientConfig.MINIMAP_SCALE.get();
        int side = (int) (64 * (FTBChunksClientConfig.MINIMAP_PROPORTIONAL.get() ? width / 10F / 64F * size : size * 4 / window.getGuiScale()));
        var position = FTBChunksClientConfig.MINIMAP_POSITION.get();
        int x = position.getX(width, side), y = position.getY(height, side);

        if (FTBChunksClientConfig.MINIMAP_POSITION_OFFSET_CONDITION.get().test(position)) {
            int dx = FTBChunksClientConfig.MINIMAP_OFFSET_X.get(), dy = FTBChunksClientConfig.MINIMAP_OFFSET_Y.get();
            x += position.posX == 0 ? dx : -dx;
            y += position.posY > 1 ? -dy : dy;
        }

        return new Rect2i(x, y, side, side);
    }
}
