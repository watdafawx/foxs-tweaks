package dev.watdafawx.foxstweaks.client;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.client.settings.SettingsScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

/**
 * What the Mods list "Config" button and {@link FoxsTweaksKeys#OPEN_CONFIG} open: {@link SettingsScreen}. NeoForge's generated
 * {@link ConfigurationScreen} over the same files is still there ({@link #generated}), one press away in its display menu. Labels of
 * both come from {@code foxstweaks.configuration.<key>} in the lang file; help falls back to each value's config comment.
 */
@EventBusSubscriber(modid = FoxsTweaks.MODID, value = Dist.CLIENT)
public class ConfigScreenKeys {
    /** Called from the mod constructor on the client only. */
    public static void registerScreen(ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigScreenKeys::create);
    }

    private static Screen create(ModContainer container, Screen parent) {
        return new SettingsScreen(parent);
    }

    /** NeoForge's own screen, a plain list of every value. */
    public static Screen generated(Screen parent) {
        var container = ModList.get().getModContainerById(FoxsTweaks.MODID).orElseThrow();
        return new ConfigurationScreen(container, parent, FoxConfigSection::new);
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();

        while (FoxsTweaksKeys.OPEN_CONFIG.consumeClick()) {
            if (mc.screen != null)
                continue;

            mc.setScreen(new SettingsScreen(null));
        }
    }
}
