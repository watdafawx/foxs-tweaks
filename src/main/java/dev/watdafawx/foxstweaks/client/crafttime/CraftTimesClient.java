package dev.watdafawx.foxstweaks.client.crafttime;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

import appeng.api.stacks.AEKey;
import dev.watdafawx.foxstweaks.crafttime.CraftTimes;
import dev.watdafawx.foxstweaks.crafttime.Guard;
import dev.watdafawx.foxstweaks.crafttime.Report;
import dev.watdafawx.foxstweaks.crafttime.Report.Click;
import dev.watdafawx.foxstweaks.crafttime.Report.Spot;
import dev.watdafawx.foxstweaks.crafttime.Report.State;
import io.github.watdafawx.foxui.GuiKitTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/** What the server told about the open crafting screen, and the outlines it lists. */
public final class CraftTimesClient {
    static @Nullable Report report;
    static List<Spot> spots = List.of();

    private CraftTimesClient() {
    }

    public static void init() {
        CraftTimes.client(told -> {
            report = told;
        }, told -> Guard.run(Guard.Part.WORLD, () -> {
            spots = told.spots();

            if (told.fresh())
                CraftTimesBar.note(found());
        }));
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> {
            report = null;
            spots = List.of();
        });
        CraftTimesBar.init();
        CraftTimesCells.init();
        CraftTimesHints.init();
        CraftTimesWorld.init();
    }

    /** For the dev check. */
    public static @Nullable Report report() {
        return report;
    }

    public static List<Spot> spots() {
        return spots;
    }

    /** How many were outlined and how far off the nearest is. */
    private static Component found() {
        var player = Minecraft.getInstance().player;

        if (spots.isEmpty() || player == null)
            return Component.translatable("foxstweaks.crafttime.found.none");

        var here = spots.stream().filter(s -> s.level().equals(player.level().dimension().location())).toList();
        if (here.isEmpty())
            return Component.translatable("foxstweaks.crafttime.found.elsewhere", spots.size(), spots.getFirst().level().toString());

        var near = Math.sqrt(here.stream().mapToDouble(s -> s.pos().distToCenterSqr(player.position())).min().orElse(0));
        return Component.translatable("foxstweaks.crafttime.found", spots.size(), (int) Math.round(near));
    }

    static void click(Click.What what, @Nullable AEKey key) {
        var player = Minecraft.getInstance().player;

        if (player != null && player.connection.hasChannel(Click.TYPE))
            PacketDistributor.sendToServer(new Click(player.containerMenu.containerId, what, Optional.ofNullable(key)));
    }

    /** Rounded as coarsely as a guess deserves. */
    public static String time(long ticks) {
        var s = Math.max(1, Math.round(ticks / 20.0));

        if (s < 60)
            return s + "s";
        if (s < 600)
            return clock(s / 5 * 5, "m", 60, "s");
        if (s < 86_400)
            return clock(s / 60, "h", 60, "m");

        return clock(s / 3600, "d", 24, "h");
    }

    private static String clock(long small, String bigUnit, int per, String unit) {
        if (small < per)
            return small + unit;

        return small % per == 0 ? small / per + bigUnit : String.format(Locale.ROOT, "%d%s %02d%s", small / per, bigUnit, small % per, unit);
    }

    static String name(State state) {
        return state.name().toLowerCase(Locale.ROOT);
    }

    /** Never the only sign of a state: words or a "!" say it too. */
    static int color(State state) {
        return 0xFF000000 | switch (state) {
            case WORKING -> 0x3FB95F;
            case BUSY -> 0xE0A030;
            case SLOW, MISSING, NO_PATTERN, NO_POWER -> 0xE5484D;
            case PLANNED -> 0x4C9BE8;
            case QUEUED, AFTER, SUSPENDED -> 0x8A8FA3;
        };
    }

    /** For words on the tooltips and labels. */
    static int onDark(State state) {
        return GuiKitTheme.ensureContrast(color(state), 0xFF141420, 4.5);
    }
}
