package dev.watdafawx.foxstweaks.client.effects;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.platform.InputConstants;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.client.FoxsTweaksKeys;
import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Entry;
import dev.watdafawx.foxstweaks.client.effects.EffectTracker.Look;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.EffectRenderingInventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.extensions.common.IClientMobEffectExtensions;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;

/**
 * "Effects": replaces vanilla's status effect list and HUD icons. Reads the client's own effects only, so it works on any
 * server. {@link EffectTracker} decides what each effect is, {@link EffectsHud} and {@link EffectsPanel} show it.
 */
public final class EffectsClient {
    private static final EffectTracker TRACKER = new EffectTracker();
    private static final Map<String, Long> DOT_SINCE = new HashMap<>();
    private static final long DOT_IN_MS = 200, DOT_OUT_MS = 350;
    /** Dots that are over and only fade out now, with the moment they ended. */
    private static final Map<String, Fading> FADING = new HashMap<>();
    private static LocalPlayer player;

    private record Fading(Entry entry, long since) {
    }

    private EffectsClient() {
    }

    public static void init(IEventBus modBus) {
        // Wrapped instead of cancelling RenderGuiLayerEvent.Pre: JourneyMap draws its minimap from this layer's Pre and Post
        // events, so a cancelled event would take the minimap away with the icons.
        modBus.addListener((RegisterGuiLayersEvent e) -> {
            e.wrapLayer(VanillaGuiLayers.EFFECTS, vanilla -> (g, delta) -> {
                if (!on())
                    vanilla.render(g, delta);
            });
            // Its own layer, because JourneyMap and FTB Chunks also shift whatever the vanilla one draws.
            e.registerAbove(VanillaGuiLayers.EFFECTS, ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "effects"),
                    EffectsHud::render);
        });
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> tick());
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> {
            TRACKER.clear();
            DOT_SINCE.clear();
            FADING.clear();
            player = null;
            EffectFilter.showAll = false;
        });
        // A key mapping only counts clicks in the world, so inventory screens listen for the key themselves.
        NeoForge.EVENT_BUS.addListener((ScreenEvent.KeyPressed.Post e) -> {
            if (on() && e.getScreen() instanceof EffectRenderingInventoryScreen<?>
                    && FoxsTweaksKeys.EFFECTS_SHOW_ALL.isActiveAndMatches(InputConstants.getKey(e.getKeyCode(), e.getScanCode())))
                toggleShowAll();
        });
        EffectsPanel.init();
    }

    public static boolean on() {
        return ClientConfig.SPEC.isLoaded() && ClientConfig.EFFECTS_ENABLED.get();
    }

    public static EffectTracker tracker() {
        return TRACKER;
    }

    private static void tick() {
        var mc = Minecraft.getInstance();

        if (mc.player == null || mc.level == null || mc.isPaused())
            return;

        while (FoxsTweaksKeys.EFFECTS_SHOW_ALL.consumeClick())
            if (on())
                toggleShowAll();

        List<EffectTracker.Seen> seen = new ArrayList<>();

        for (MobEffectInstance effect : mc.player.getActiveEffects().stream().sorted().toList()) {
            var key = effect.getEffect().unwrapKey();

            if (key.isPresent())
                seen.add(new EffectTracker.Seen(key.get().location().toString(), effect, effect.getDuration(), effect.getAmplifier(),
                        effect.getEffect().value().getCategory() == MobEffectCategory.HARMFUL));
        }

        var before = TRACKER.dots();
        TRACKER.observe(seen, player != null && player != mc.player);
        player = mc.player;

        for (Entry e : before)
            if (e.look == Look.NONE)
                FADING.put(e.id, new Fading(e, Util.getMillis()));

        var dots = TRACKER.dots();
        DOT_SINCE.keySet().removeIf(id -> dots.stream().noneMatch(e -> e.id.equals(id)));

        for (Entry e : dots) {
            DOT_SINCE.putIfAbsent(e.id, Util.getMillis());
            FADING.remove(e.id);
        }

        FADING.values().removeIf(f -> Util.getMillis() - f.since > DOT_OUT_MS || f.entry.look != Look.NONE);
    }

    // ---- what each surface shows

    /** The dots of now, and the ones fading out. */
    public static List<Entry> dots(boolean hud) {
        List<Entry> out = new ArrayList<>(TRACKER.dots());

        for (Fading f : FADING.values())
            if (!out.contains(f.entry))
                out.add(f.entry);

        out.removeIf(e -> hud ? !onHud(e) : !inInventory(e));
        return out;
    }

    static float dotAlpha(Entry e) {
        if (!EffectsDraw.animate())
            return 1;

        Fading f = FADING.get(e.id);
        long now = Util.getMillis();
        return f != null ? 1 - Mth.clamp((now - f.since) / (float) DOT_OUT_MS, 0, 1)
                : Mth.clamp((now - DOT_SINCE.getOrDefault(e.id, now)) / (float) DOT_IN_MS, 0, 1);
    }

    public static List<Entry> kept(boolean hud) {
        return TRACKER.kept().stream().filter(e -> hud ? onHud(e) : inInventory(e)).toList();
    }

    public static List<Entry> countdowns(boolean hud) {
        return TRACKER.countdowns().stream().filter(e -> hud ? onHud(e) : inInventory(e)).toList();
    }

    private static boolean inInventory(Entry e) {
        if (e.token instanceof MobEffectInstance effect && !IClientMobEffectExtensions.of(effect).isVisibleInInventory(effect))
            return false;

        return EffectFilter.PANEL.shows(e);
    }

    private static boolean onHud(Entry e) {
        if (e.token instanceof MobEffectInstance effect
                && (!effect.showIcon() || !IClientMobEffectExtensions.of(effect).isVisibleInGui(effect)))
            return false;

        return EffectFilter.HUD.shows(e);
    }

    // ---- pins and hides

    static boolean pinned(Entry e) {
        return !e.harmful && ClientConfig.EFFECTS_PINNED.get().contains(e.id);
    }

    /** Filtered off the HUD in some way, which the panel marks. */
    static EffectFilter.Mode onHudMode(Entry e) {
        return e.harmful ? EffectFilter.Mode.SHOW : EffectFilter.HUD.mode(e.id);
    }

    static void togglePin(Entry e) {
        boolean pin = !pinned(e);
        EffectFilter.put(ClientConfig.EFFECTS_PINNED, e.id, pin);

        if (pin)
            EffectFilter.HUD.set(e.id, EffectFilter.Mode.SHOW);

        ClientConfig.SPEC.save();
    }

    /** Whether there is anything at all, filtered or not: the panel stays up then, for its cog. */
    static boolean any() {
        return !TRACKER.kept().isEmpty() || !TRACKER.countdowns().isEmpty();
    }

    private static void toggleShowAll() {
        EffectFilter.showAll = !EffectFilter.showAll;
        var player = Minecraft.getInstance().player;

        if (player != null)
            player.displayClientMessage(Component.translatable("foxstweaks.effects.show_all." + (EffectFilter.showAll ? "on" : "off")), true);
    }
}
