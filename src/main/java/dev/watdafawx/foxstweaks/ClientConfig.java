package dev.watdafawx.foxstweaks;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Per-player, client-only settings. Written to {@code config/foxstweaks-client.toml} on first run. */
public final class ClientConfig {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    // ---- toolbox ----
    static {
        BUILDER.push("toolbox");
    }

    public static final ModConfigSpec.BooleanValue LARGE_TOOLBOX_ROWS = BUILDER
            .comment(
                    "How the Large Toolbox's screen arranges its compartments. false: Create's circle, two pages",
                    "you scroll between. true: two rows of eight. The toggle button in the screen flips this and",
                    "remembers it, so this is only needed to set it by hand.")
            .define("largeToolboxRows", false);

    static {
        BUILDER.pop();
    }

    public static final ModConfigSpec SPEC = BUILDER.build();

    private ClientConfig() {
    }
}
