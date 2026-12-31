package dev.watdafawx.foxstweaks.client.settings;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.ServerConfig;
import net.minecraft.locale.Language;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.ModConfigSpec.ConfigValue;
import net.neoforged.neoforge.common.ModConfigSpec.ValueSpec;
import net.neoforged.neoforge.common.TranslatableEnum;

/**
 * One value of the three config files, with what the settings screen says about it. What it is and which values it takes comes
 * from the {@link ModConfigSpec} itself; whom it is for, which mods it needs and when it starts working from {@link SettingsCatalogue}.
 */
public final class Setting {
    /** The config files, by their real names. */
    public enum File {
        COMMON(Config.SPEC), CLIENT(ClientConfig.SPEC), SERVER(ServerConfig.SPEC);

        public final ModConfigSpec spec;

        File(ModConfigSpec spec) {
            this.spec = spec;
        }

        public String fileName() {
            return "foxstweaks-" + name().toLowerCase(Locale.ROOT) + ".toml";
        }
    }

    /** Whom a change reaches. */
    public enum Scope { YOU, WORLD, BOTH }

    /** When a change starts working. */
    public enum When { NOW, GAME, WORLD, EMI, RESOURCES }

    /** What the value is edited with. */
    public enum Kind { SWITCH, CHOICE, WHOLE, DECIMAL, TEXT, LIST }

    /** A mod this setting is about. {@code marker} is a class of it, for the mods whose id is not certain. */
    record Mod(String name, String id, String marker) {
        boolean here() {
            return ModList.get().isLoaded(id)
                    || !marker.isEmpty() && Setting.class.getClassLoader().getResource(marker) != null;
        }
    }

    private static final Pattern GENERATED = Pattern.compile("^ (Default|Range): .*|^Allowed Values: .*");
    private static final Pattern SENTENCE = Pattern.compile("^.*?[.:](?= [A-Z']|$)");
    /** Values that are text in the file but take only these, in the order the menu shows them. */
    private static final List<String> PLACEMENTS = List.of("bottomCenter", "flank", "topLeft", "topCenter", "topRight", "bottomLeft", "bottomRight");
    private static final List<String> OUTPUTS = List.of("auto", "kubejs", "openloader", "paxi", "world");

    public final String key;
    public final File file;
    public final ConfigValue<?> value;
    public final ValueSpec spec;
    public final Kind kind;
    Scope scope;
    When when = When.NOW;
    final List<Mod> mods = new ArrayList<>();
    private List<Mod> missing;

    Setting(String key, File file, ConfigValue<?> value) {
        this.key = key;
        this.file = file;
        this.value = value;
        this.spec = value.getSpec();
        Object fallback = value.getDefault();
        this.kind = fallback instanceof Boolean ? Kind.SWITCH
                : fallback instanceof List ? Kind.LIST
                : fallback instanceof Double ? Kind.DECIMAL
                : fallback instanceof Number ? Kind.WHOLE
                : fallback instanceof Enum || !choices().isEmpty() ? Kind.CHOICE : Kind.TEXT;
    }

    /** The last part of its path, which is what its label in the lang file is called. */
    public String name() {
        return value.getPath().getLast();
    }

    public String path() {
        return String.join(".", value.getPath());
    }

    private static String translated(String key, String fallback) {
        return Language.getInstance().getOrDefault(key, fallback);
    }

    public String labelKey() {
        return FoxsTweaks.MODID + ".configuration." + name();
    }

    public String label() {
        return translated(labelKey(), name());
    }

    /** The whole help text, without the lines NeoForge adds to it. */
    public String help() {
        String text = translated(labelKey() + ".tooltip", "");

        if (text.isEmpty() && spec.getComment() != null)
            text = Arrays.stream(spec.getComment().split("\r?\n"))
                    .filter(line -> !GENERATED.matcher(line).matches()).collect(Collectors.joining("\n"));

        return text.strip();
    }

    /** The first sentence of the help. A warning ("CLIENT: ...") is kept whole. */
    public String summary() {
        String text = help();

        if (text.isEmpty())
            return "";

        if (text.matches("(?s)^[A-Z]+: .*"))
            return text.replace('\n', ' ');

        text = text.split(":\\s{2,}")[0]
                .replaceFirst("^(EMI Slim|Bookshelf of the Raven|Data Workbench|Tick Monitor|Attribute dial): *", "")
                .replaceAll("\\s+", " ").strip();
        var found = SENTENCE.matcher(text);
        String first = (found.find() ? found.group() : text).replaceFirst(":$", ".");

        if (!first.matches(".*[.!?]$"))
            first += ".";

        return Character.toUpperCase(first.charAt(0)) + first.substring(1);
    }

    // ---- values

    public Object fallback() {
        return value.getDefault();
    }

    /** All values of a choice, in menu order; empty for everything else. */
    public List<Object> choices() {
        if (value.getDefault() instanceof Enum<?> e)
            return List.of((Object[]) e.getDeclaringClass().getEnumConstants());

        return switch (key) {
            case "perfOverlayPlacement" -> List.copyOf(PLACEMENTS);
            case "dataWorkbenchOutput" -> List.copyOf(OUTPUTS);
            default -> List.of();
        };
    }

    public boolean ranged() {
        return spec.getRange() != null;
    }

    public Number min() {
        return (Number) spec.getRange().getMin();
    }

    public Number max() {
        return (Number) spec.getRange().getMax();
    }

    /** A value as the player reads it. */
    public String show(Object v) {
        return switch (v) {
            case Boolean on -> text(on ? "on" : "off");
            case List<?> list -> list.isEmpty() ? text("empty")
                    : list.size() == 1 ? text("entry") : text("entries").replace("%s", Integer.toString(list.size()));
            case Double d -> decimal(d);
            case Number n -> String.format(Locale.ROOT, "%,d", n.longValue()).replace(',', ' ');
            case TranslatableEnum e -> e.getTranslatedName().getString();
            default -> v.toString().isEmpty() ? text("empty")
                    : translated("foxstweaks.settings.option." + key + "." + v.toString().toLowerCase(Locale.ROOT), v.toString());
        };
    }

    static String text(String key) {
        return translated("foxstweaks.settings." + key, key);
    }

    static String decimal(double d) {
        String s = String.format(Locale.ROOT, "%.2f", d);
        return s.contains(".") ? s.replaceFirst("\\.?0+$", "") : s;
    }

    /** The number typed, in the type the file keeps, or null when it is none or not allowed. */
    public Object parse(String typed) {
        try {
            String plain = typed.replace(" ", "");
            Object v = switch (fallback()) {
                case Integer i -> Integer.valueOf(plain);
                case Long l -> Long.valueOf(plain);
                default -> Double.valueOf(plain.replace(',', '.'));
            };
            return spec.test(v) ? v : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** {@code n} brought into the range, in the type the file keeps. */
    public Object number(double n) {
        double in = ranged() ? Math.max(min().doubleValue(), Math.min(max().doubleValue(), n)) : n;
        return switch (fallback()) {
            case Integer i -> (int) Math.round(in);
            case Long l -> Math.round(in);
            default -> Math.round(in * 100) / 100.0;
        };
    }

    // ---- mods

    /** The mods it needs that are not installed. */
    List<Mod> missing() {
        if (missing == null)
            missing = mods.stream().filter(m -> !m.here()).toList();

        return missing;
    }

    public boolean usable() {
        return missing().isEmpty();
    }

    /** "AE2 + EMI" for what is missing. */
    public String missingNames() {
        return missing().stream().map(Mod::name).collect(Collectors.joining(" + "));
    }
}
