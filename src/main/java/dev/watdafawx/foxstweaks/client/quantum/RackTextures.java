package dev.watdafawx.foxstweaks.client.quantum;

import java.io.IOException;
import java.util.EnumMap;
import java.util.Map;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;

/** The moving pictures under the items: AdvancedAE's and AE2's own block textures in the rack's colours, made anew when resource packs change. */
enum RackTextures {
    /** The crafter's running face at slot size, dark purple to the light one of the rack. */
    GRID("advanced_ae:textures/block/quantum_crafter_grid_on.png", 2, 0),
    CIRCUIT("ae2:textures/block/controller_lights.png", 25, 0x9C6F86),
    ASSEMBLER("ae2:textures/block/molecular_assembler_lights.png", 3, 0xA08C78);

    private record Sheet(ResourceLocation id, int frames) {
    }

    private static final Logger LOG = LogUtils.getLogger();
    private static final int SIZE = 16;
    private static final int GRID_BASE = 0x8672C4, GRID_LINE = 0xA995E4, GRID_LIGHT = 0xFFFFFF;
    /** Filled when first drawn. No frames: the picture is missing, the slot is plain. */
    private static final Map<RackTextures, Sheet> SHEETS = new EnumMap<>(RackTextures.class);

    private final ResourceLocation source;
    private final int ticks, colour;

    RackTextures(String source, int ticks, int colour) {
        this.source = ResourceLocation.parse(source);
        this.ticks = ticks;
        this.colour = colour;
    }

    static void reload() {
        SHEETS.clear();
    }

    void draw(GuiGraphics graphics, int x, int y, long t) {
        var sheet = SHEETS.computeIfAbsent(this, RackTextures::load);

        if (sheet.frames == 0)
            return;

        RenderSystem.enableBlend();
        graphics.blit(sheet.id, x, y, 0, t / ticks % sheet.frames * SIZE, SIZE, SIZE, SIZE, SIZE * sheet.frames);
        RenderSystem.disableBlend();
    }

    private Sheet load() {
        var id = ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "quantum_rack/" + name().toLowerCase(java.util.Locale.ROOT));
        var mc = Minecraft.getInstance();

        try (var in = mc.getResourceManager().open(source); var image = NativeImage.read(in)) {
            var frames = image.getHeight() / image.getWidth();
            mc.getTextureManager().register(id, new DynamicTexture(this == GRID ? grid(image, frames) : tinted(image)));
            return new Sheet(id, frames);
        } catch (IOException | RuntimeException e) {
            LOG.warn("Quantum Crafter: no picture from {}: {}", source, e.toString());
            return new Sheet(id, 0);
        }
    }

    /** One colour, the texture's own transparency. */
    private NativeImage tinted(NativeImage from) {
        var to = new NativeImage(from.getWidth(), from.getHeight(), false);

        for (var y = 0; y < from.getHeight(); y++)
            for (var x = 0; x < from.getWidth(); x++)
                to.setPixelRGBA(x, y, from.getPixelRGBA(x, y) & 0xFF000000 | abgr(colour));

        return to;
    }

    /** Sorted by brightness, so that a resource pack's own colours land in the right one of the three. */
    private static NativeImage grid(NativeImage from, int frames) {
        var to = new NativeImage(SIZE, SIZE * frames, false);
        var step = Math.max(1, from.getWidth() / SIZE);

        for (var y = 0; y < SIZE * frames; y++)
            for (var x = 0; x < SIZE; x++) {
                var rim = x == 0 || x == SIZE - 1 || y % SIZE == 0 || y % SIZE == SIZE - 1;
                var pixel = GRID_BASE;

                if (!rim)
                    pixel = light(from, x, y, step) ? GRID_LIGHT : brightness(at(from, x, y, 0, 0, step)) > 70 ? GRID_LINE : GRID_BASE;

                to.setPixelRGBA(x, y, 0xFF000000 | abgr(pixel));
            }

        return to;
    }

    private static int at(NativeImage from, int x, int y, int dx, int dy, int step) {
        return from.getPixelRGBA(Math.min(from.getWidth() - 1, x * from.getWidth() / SIZE + dx), Math.min(from.getHeight() - 1, y * from.getWidth() / SIZE + dy));
    }

    /** One of the running lights anywhere in the pixels that become one: they are finer than a slot can show. */
    private static boolean light(NativeImage from, int x, int y, int step) {
        for (var dy = 0; dy < step; dy++)
            for (var dx = 0; dx < step; dx++) {
                var pixel = at(from, x, y, dx, dy, step);

                if (Math.min(pixel & 0xFF, Math.min(pixel >> 8 & 0xFF, pixel >> 16 & 0xFF)) >= 0xB0)
                    return true;
            }

        return false;
    }

    private static int brightness(int abgr) {
        return ((abgr & 0xFF) * 54 + (abgr >> 8 & 0xFF) * 183 + (abgr >> 16 & 0xFF) * 19) >> 8;
    }

    private static int abgr(int rgb) {
        return rgb >> 16 & 0xFF | rgb & 0xFF00 | (rgb & 0xFF) << 16;
    }
}
