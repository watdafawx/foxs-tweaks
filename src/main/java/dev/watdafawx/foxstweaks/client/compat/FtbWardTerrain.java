package dev.watdafawx.foxstweaks.client.compat;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.ftb.mods.ftbchunks.client.map.MapDimension;
import dev.ftb.mods.ftblibrary.icon.Color4I;
import dev.ftb.mods.ftblibrary.math.XZ;
import dev.ftb.mods.ftblibrary.ui.GuiHelper;
import net.minecraft.client.gui.GuiGraphics;

/** Read existing FTB map tiles only. Never open a claim screen or change claims. */
public final class FtbWardTerrain {
    public static boolean draw(GuiGraphics gg, int rx, int rz, int x, int y, int w, int h) {
        var dimension = MapDimension.getCurrent().orElse(null);
        if (dimension == null) return false;
        var region = dimension.getRegions().get(XZ.of(rx, rz));
        if (region == null) return false;
        int texture = region.getRenderedMapImageTextureId();
        if (!region.isMapImageLoaded()) return false;
        gg.flush();
        RenderSystem.setShaderTexture(0, texture);
        GuiHelper.drawTexturedRect(gg, x, y, w, h, Color4I.WHITE, 0, 0, 1, 1);
        return true;
    }
}
