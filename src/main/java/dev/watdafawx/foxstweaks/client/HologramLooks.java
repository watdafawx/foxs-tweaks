package dev.watdafawx.foxstweaks.client;

import com.mojang.logging.LogUtils;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.hologram.HologramLookStore;
import dev.watdafawx.foxstweaks.hologram.HologramLookStore.Look;
import dev.watdafawx.foxstweaks.hologram.HologramLookStore.Source;
import dev.watdafawx.foxstweaks.hologram.HologramTextMarkup;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * The client's list of text looks: the mod's own ({@code assets/foxstweaks/looks}, read through the resource manager so a
 * resource pack can replace or add some), {@code config/foxstweaks/looks/*.json}, and the looks the server sent on join.
 * The merged list is installed into {@link HologramLookStore}, which {@code HologramText} reads. Reloads with the resource
 * packs (F3+T), on the Creator's reload button, after a save, and when the server's looks arrive or are dropped.
 */
public final class HologramLooks {
    private static final Logger LOG = LogUtils.getLogger();

    /** The looks the connected server sent; empty when not connected or the server sent none. */
    private static volatile List<Look> server = List.of();

    private HologramLooks() {
    }

    public static void init(IEventBus modBus) {
        modBus.addListener((RegisterClientReloadListenersEvent e) ->
                e.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener) HologramLooks::reload));
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> {
            if (!server.isEmpty()) {
                server = List.of();
                reload();
            }
        });
    }

    /** Re-reads everything with the game's current resource manager. */
    public static void reload() {
        reload(Minecraft.getInstance().getResourceManager());
    }

    public static void reload(ResourceManager manager) {
        List<Look> builtIn = readBuiltIn(manager);
        if (builtIn.isEmpty()) {
            LOG.warn("[Fox's Tweaks] No built-in looks through the resource manager; using the ones in the jar");
            builtIn = HologramLookStore.readClasspath();
        }
        List<Look> merged = HologramLookStore.merge(builtIn, HologramLookStore.readFolder(HologramLookStore.folder(), Source.CONFIG), server);
        HologramLookStore.install(merged);
        HologramTextRenderer.clear(); // look thumbnails and baked text may have come from the old definitions
    }

    /** What the server sent when we joined. */
    public static void acceptServer(List<Look> looks) {
        server = List.copyOf(looks);
        reload();
    }

    /** Number of looks the connected server sent that are in the list. */
    public static int serverCount() {
        return server.size();
    }

    private static List<Look> readBuiltIn(ResourceManager manager) {
        List<Look> out = new ArrayList<>();
        try {
            List<String> order = new ArrayList<>();
            var orderRes = manager.getResource(id("_order"));
            if (orderRes.isPresent()) {
                try (BufferedReader r = orderRes.get().openAsReader()) {
                    order.addAll(HologramLookStore.parseOrder(r.lines().collect(Collectors.joining("\n"))));
                }
            }
            // Looks a resource pack adds without listing them come after the listed ones, by name.
            TreeSet<String> extra = new TreeSet<>();
            for (ResourceLocation rl : manager.listResources("looks", l -> l.getNamespace().equals(FoxsTweaks.MODID)
                    && l.getPath().endsWith(".json")).keySet()) {
                String file = rl.getPath().substring("looks/".length(), rl.getPath().length() - 5);
                if (!file.startsWith("_") && !file.contains("/") && !order.contains(file))
                    extra.add(file);
            }
            order.addAll(extra);
            Map<String, Look> byName = new LinkedHashMap<>();
            for (String name : order) {
                var res = manager.getResource(id(name));
                if (res.isEmpty()) {
                    LOG.warn("[Fox's Tweaks] Look '{}' is listed in _order.json but has no file", name);
                    continue;
                }
                try (BufferedReader r = res.get().openAsReader()) {
                    Look look = HologramLookStore.parse(name, r.lines().collect(Collectors.joining("\n")), Source.BUILT_IN);
                    if (look != null)
                        byName.put(look.name(), look);
                } catch (Exception e) {
                    LOG.warn("[Fox's Tweaks] Cannot read look '{}' ({}): {}", name, res.get().sourcePackId(), e.toString());
                }
            }
            out.addAll(byName.values());
        } catch (IOException | RuntimeException e) {
            LOG.warn("[Fox's Tweaks] Cannot read the built-in looks", e);
        }
        return out;
    }

    private static ResourceLocation id(String name) {
        return ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "looks/" + name + ".json");
    }

    // ------------------------------------------------------------------ saving

    /**
     * Writes {@code props} (a layer's style, never its text) as a new look in the config folder and reloads. The name is
     * the first word of {@code text} (numbered when taken, so no look is ever replaced). Returns the name.
     */
    public static String save(String text, Map<String, String> props) throws IOException {
        String plain = HologramTextMarkup.strip(text == null ? "" : text).replace("\n", " ").trim();
        String first = plain.isEmpty() ? "look" : plain.split("\s+")[0];
        String name = HologramLookStore.freeName(first);
        Map<String, String> style = new LinkedHashMap<>(props);
        style.remove("pre");
        HologramLookStore.save(new Look(name, style, "", Source.CONFIG));
        reload();
        return name;
    }
}
