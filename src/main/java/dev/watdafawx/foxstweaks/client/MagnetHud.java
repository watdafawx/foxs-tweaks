package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.ClientConfig.MagnetHudAnimation;
import dev.watdafawx.foxstweaks.ClientConfig.MagnetHudSpot;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.magnet.MagnetNetwork;
import net.minecraft.Util;
import net.minecraft.client.AttackIndicatorStatus;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;

/**
 * The HUD icon that says what the magnet is doing. The server decides the state ({@link MagnetNetwork.Hud}), so a server
 * without this mod simply means no icon. {@link MagnetHudScreen} moves it.
 */
public final class MagnetHud {
    /** The square the icon is drawn in, before scaling. */
    public static final int SIZE = 20;

    private static final ResourceLocation STILL = texture("gui/magnet_hud");
    private static final ResourceLocation OFF = texture("item/magnet_off");
    /**
     * A copy of the item's four frames (a spark flying into the poles), without its .mcmeta: in a modpack the animated
     * item texture was loaded as a single 16x16 frame, so sampling it as a 16x64 sheet stretched four rows over the icon.
     */
    private static final ResourceLocation FRAMES = texture("gui/magnet_hud_frames");
    private static final long FRAME_MS = 140, IDLE_EVERY_MS = 4000;

    private static int state = MagnetNetwork.HUD_HIDDEN;

    private MagnetHud() {
    }

    private static ResourceLocation texture(String path) {
        return ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "textures/" + path + ".png");
    }

    public static void init(IEventBus modBus) {
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> state = MagnetNetwork.HUD_HIDDEN);
        modBus.addListener((RegisterGuiLayersEvent e) -> e.registerAbove(VanillaGuiLayers.HOTBAR,
                ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "magnet_hud"), MagnetHud::render));
    }

    public static void receive(int next) {
        state = next;
    }

    /** For client/dev/MagnetCheck. */
    public static int devState() {
        return state;
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();

        if (state == MagnetNetwork.HUD_HIDDEN || !ClientConfig.MAGNET_HUD.get() || mc.options.hideGui
                || mc.screen instanceof MagnetHudScreen)
            return;

        float scale = scale();
        int size = Math.round(SIZE * scale);
        MagnetHudSpot spot = ClientConfig.MAGNET_HUD_SPOT.get();
        int x = Mth.clamp(baseX(spot, g.guiWidth(), size) + ClientConfig.MAGNET_HUD_X.get(), 0, g.guiWidth() - size);
        int y = Mth.clamp(baseY(spot, g.guiHeight(), size) + ClientConfig.MAGNET_HUD_Y.get(), 0, g.guiHeight() - size);
        draw(g, x, y, scale, state);
    }

    public static float scale() {
        return ClientConfig.MAGNET_HUD_SCALE.get() / 100F;
    }

    public static int baseX(MagnetHudSpot spot, int width, int size) {
        return switch (spot) {
            case LEFT_OF_HOTBAR -> width / 2 - 91 - 4 - size - (offhandOnLeft(true) ? 29 : 0);
            case RIGHT_OF_HOTBAR -> width / 2 + 91 + 4 + (offhandOnLeft(false) ? 29 : 0) + attackIndicatorWidth();
            case ABOVE_HOTBAR, TOP_CENTER -> (width - size) / 2;
            case TOP_LEFT, MIDDLE_LEFT, BOTTOM_LEFT -> 4;
            case TOP_RIGHT, MIDDLE_RIGHT, BOTTOM_RIGHT -> width - size - 4;
        };
    }

    public static int baseY(MagnetHudSpot spot, int height, int size) {
        return switch (spot) {
            case LEFT_OF_HOTBAR, RIGHT_OF_HOTBAR -> height - size - 1;
            case ABOVE_HOTBAR -> height - size - 62;
            case TOP_LEFT, TOP_CENTER, TOP_RIGHT -> 4;
            case MIDDLE_LEFT, MIDDLE_RIGHT -> (height - size) / 2;
            case BOTTOM_LEFT, BOTTOM_RIGHT -> height - size - 4;
        };
    }

    /** Whether the offhand slot is showing on the asked side of the hotbar. */
    private static boolean offhandOnLeft(boolean left) {
        var player = Minecraft.getInstance().player;
        return player != null && !player.getOffhandItem().isEmpty() && (player.getMainArm() == HumanoidArm.RIGHT) == left;
    }

    private static int attackIndicatorWidth() {
        var mc = Minecraft.getInstance();
        return mc.options.attackIndicator().get() == AttackIndicatorStatus.HOTBAR && mc.player != null
                && mc.player.getMainArm() == HumanoidArm.RIGHT ? 22 : 0;
    }

    static void draw(GuiGraphics g, int x, int y, float scale, int state) {
        MagnetHudAnimation animation = ClientConfig.MAGNET_HUD_ANIMATION.get();
        long now = Util.getMillis();
        boolean pulling = state == MagnetNetwork.HUD_WORKING && animation != MagnetHudAnimation.OFF;

        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);

        // Off by default: a square backing reads as an inventory slot.
        if (ClientConfig.MAGNET_HUD_BACKGROUND.get()) {
            g.fill(1, 0, SIZE - 1, SIZE, 0x90101018);
            g.fill(0, 1, 1, SIZE - 1, 0x90101018);
            g.fill(SIZE - 1, 1, SIZE, SIZE - 1, 0x90101018);
        }

        boolean dim = state == MagnetNetwork.HUD_OFF;
        long idle = now % IDLE_EVERY_MS;

        if (pulling)
            frame(g, (int) (now / FRAME_MS % 4));
        else if (state == MagnetNetwork.HUD_ON && animation == MagnetHudAnimation.ALWAYS && idle < FRAME_MS * 4)
            frame(g, (int) (idle / FRAME_MS));
        else
            g.blit(dim ? OFF : STILL, 2, 2, 0, 0, 16, 16, 16, 16);

        if (pulling)
            field(g, (now % (FRAME_MS * 4)) / (float) (FRAME_MS * 4));

        badge(g, state);
        g.pose().popPose();
    }

    private static void frame(GuiGraphics g, int frame) {
        g.blit(FRAMES, 2, 2, 0, frame * 16, 16, 16, 16, 64);
    }

    /** A curved field line closing in on the poles, {@code t} from 0 (far) to 1 (at the magnet). */
    private static void field(GuiGraphics g, float t) {
        float radius = 10 - 5 * t;
        int colour = ((int) (90 + 160 * t) << 24) | 0x4FD8FF;

        g.pose().pushPose();
        g.pose().translate(0, 0, 10);

        // The upper right quarter, where the magnet's mouth faces.
        for (int degrees = 15; degrees <= 75; degrees += 10) {
            int x = Math.round(10 + radius * Mth.cos(degrees * Mth.DEG_TO_RAD));
            int y = Math.round(10 - radius * Mth.sin(degrees * Mth.DEG_TO_RAD));
            g.fill(x, y, x + 1, y + 1, colour);
        }

        g.pose().popPose();
    }

    /** A 7x7 badge in the bottom right corner; on and pulling need none. */
    private static void badge(GuiGraphics g, int state) {
        String[] art = switch (state) {
            case MagnetNetwork.HUD_OFF -> new String[] {"#...#", "##.##", ".###.", "##.##", "#...#"};
            case MagnetNetwork.HUD_BLOCKED -> new String[] {".###.", ".#.#.", "#####", "##.##", "#####"};
            case MagnetNetwork.HUD_SNEAK -> new String[] {"##.##", "##.##", "##.##", "##.##", "##.##"};
            default -> null;
        };

        if (art == null)
            return;

        int colour = state == MagnetNetwork.HUD_OFF ? 0xFFFF5555 : 0xFFFFB52E;
        int left = SIZE - 6, top = SIZE - art.length - 1;

        g.pose().pushPose();
        g.pose().translate(0, 0, 10);
        g.fill(left - 1, top - 1, left + 6, top + art.length + 1, 0xE0101018);

        for (int row = 0; row < art.length; row++)
            for (int col = 0; col < 5; col++)
                if (art[row].charAt(col) == '#')
                    g.fill(left + col, top + row, left + col + 1, top + row + 1, colour);

        g.pose().popPose();
    }
}
