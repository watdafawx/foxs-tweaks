package dev.watdafawx.foxstweaks.client.wires;

import mekanism.api.chemical.Chemical;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.TextureAtlas;

/** Mekanism draws a chemical as a tinted sprite, like a fluid. Only reached for a wire of chemicals, so only with Mekanism. */
final class ChemicalIcon {
    static void draw(GuiGraphics g, Object type, int x, int y) {
        var chemical = (Chemical) type;
        var sprite = Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS).apply(chemical.getIcon());
        var tint = chemical.getTint();
        g.blit(x, y, 0, 16, 16, sprite, (tint >> 16 & 0xFF) / 255F, (tint >> 8 & 0xFF) / 255F, (tint & 0xFF) / 255F, 1);
    }

    private ChemicalIcon() {
    }
}
