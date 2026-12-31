package dev.watdafawx.foxstweaks.dev;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import dev.watdafawx.foxstweaks.client.settings.Setting;
import dev.watdafawx.foxstweaks.client.settings.SettingsCatalogue;
import net.minecraft.locale.Language;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/**
 * Dev-only headless check of {@link SettingsCatalogue}: every value of the three config files is on the settings screen exactly once,
 * and everything said about it has its text. {@code build.bat runSettingsCheck}, no mods; writes {@code foxstweaks-settings-check.txt}.
 */
public final class SettingsCheck {
    private static final String FILE = "foxstweaks-settings-check.txt";

    private SettingsCheck() {
    }

    public static void install() {
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> {
            var report = new CheckReport("settings");
            try {
                run(report);
            } catch (Throwable t) {
                report.check("no exception", false, t.toString());
            }
            report.write(Path.of(FILE));
            e.getServer().halt(false);
        });
    }

    private static void run(CheckReport report) {
        var settings = SettingsCatalogue.settings();
        Map<Setting, Integer> times = new HashMap<>();
        SettingsCatalogue.all().forEach(f -> f.settings().forEach(s -> times.merge(s, 1, Integer::sum)));
        var wrong = settings.stream().filter(s -> times.getOrDefault(s, 0) != 1).map(Setting::path).toList();

        report.info(settings.size() + " settings in " + SettingsCatalogue.all().size() + " features");
        report.check("every config value is on the screen exactly once", wrong.isEmpty() && times.size() == settings.size(), wrong.toString());
        report.check("the catalogue and the config files agree", SettingsCatalogue.faults().isEmpty(), SettingsCatalogue.faults().toString());

        List<String> silent = new ArrayList<>(), odd = new ArrayList<>();
        for (Setting s : settings) {
            text(s.labelKey(), silent);
            if (s.summary().isEmpty())
                silent.add("help of " + s.path());
            if (!s.spec.test(s.fallback()))
                odd.add(s.path() + " does not take its own default");
            if (s.kind == Setting.Kind.CHOICE && !s.choices().contains(s.fallback()))
                odd.add(s.path() + " has a default that is not in its menu");
            for (Object choice : s.choices()) {
                if (!s.spec.test(choice))
                    odd.add(s.path() + " does not take " + choice);
                if (s.show(choice).equals(choice.toString()) && choice.toString().matches("[A-Z_]{2,}"))
                    silent.add("option " + choice + " of " + s.path());
            }
        }
        for (var scope : Setting.Scope.values())
            text("foxstweaks.settings.scope." + scope.name().toLowerCase(), silent);
        for (var when : Setting.When.values())
            text("foxstweaks.settings.works." + when.name().toLowerCase(), silent);
        for (String category : SettingsCatalogue.CATEGORIES)
            text("foxstweaks.settings.category." + category, silent);
        for (var feature : SettingsCatalogue.all()) {
            text("foxstweaks.settings.feature." + feature.id, silent);
            text("foxstweaks.settings.feature." + feature.id + ".about", silent);
            feature.links.forEach(l -> text("foxstweaks.settings.link." + l, silent));
            feature.groups.forEach(g -> text("foxstweaks.settings.group." + g.title(), silent));
            if (!SettingsCatalogue.CATEGORIES.contains(feature.category))
                odd.add(feature.id + " is in no category");
        }
        report.check("every label, help and option has a text", silent.isEmpty(), silent.toString());
        report.check("every value takes what its control offers", odd.isEmpty(), odd.toString());
    }

    private static void text(String key, List<String> missing) {
        if (!Language.getInstance().has(key))
            missing.add(key);
    }
}
