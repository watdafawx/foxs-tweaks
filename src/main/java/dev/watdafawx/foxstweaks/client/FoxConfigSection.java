package dev.watdafawx.foxstweaks.client;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.electronwill.nightconfig.core.UnmodifiableConfig;

import dev.watdafawx.foxstweaks.client.effects.EffectsHudScreen;
import dev.watdafawx.foxstweaks.client.effects.EffectsLookScreen;
import dev.watdafawx.foxstweaks.client.effects.EffectsScreen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;

/** NeoForge's config section with our own buttons in it, for settings that are placed by hand rather than typed. */
public class FoxConfigSection extends ConfigurationScreen.ConfigurationSectionScreen {
    private static final String EFFECTS = "effects";

    public FoxConfigSection(ConfigurationScreen parent, ModConfig.Type type, ModConfig config, Component title) {
        super(parent, type, config, title);
    }

    private FoxConfigSection(Context context, Screen parent, Map<String, Object> specs, String key, Set<? extends UnmodifiableConfig.Entry> entries,
            Component title) {
        super(context, parent, specs, key, entries, title);
    }

    @Override
    protected Element createSection(String key, UnmodifiableConfig subconfig, UnmodifiableConfig subsection) {
        var made = super.createSection(key, subconfig, subsection);

        // Only the section that gets buttons needs to be ours; NeoForge builds the rest itself.
        if (made == null || !EFFECTS.equals(key) || !context.keylist().isEmpty())
            return made;

        var button = Button.builder(made.widget().getMessage(), b -> minecraft.setScreen(section(key, subconfig, subsection)))
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(made.tooltip())).width(Button.DEFAULT_WIDTH).build();
        return new Element(made.name(), made.tooltip(), button, false);
    }

    private Screen section(String key, UnmodifiableConfig subconfig, UnmodifiableConfig subsection) {
        if (!(sectionCache.get(key) instanceof FoxConfigSection))
            sectionCache.put(key, new FoxConfigSection(context, this, subconfig.valueMap(), key, subsection.entrySet(), getTranslationComponent(key)));

        return ((FoxConfigSection) sectionCache.get(key)).rebuild();
    }

    @Override
    protected Collection<? extends Element> createSyntheticValues() {
        if (!context.keylist().equals(List.of(EFFECTS)))
            return List.of();

        return List.of(link("looks", b -> minecraft.setScreen(new EffectsLookScreen(this))),
                link("edithud", b -> minecraft.setScreen(new EffectsHudScreen(this))),
                link("open", b -> minecraft.setScreen(new EffectsScreen(this))));
    }

    private static Element link(String key, Button.OnPress press) {
        var name = Component.translatable("foxstweaks.effects.config." + key);
        var tip = Component.translatable("foxstweaks.effects.config." + key + ".tip");
        return new Element(name, tip, Button.builder(Component.translatable("foxstweaks.effects.config.button"), press)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(tip)).width(Button.DEFAULT_WIDTH).build(), false);
    }
}
