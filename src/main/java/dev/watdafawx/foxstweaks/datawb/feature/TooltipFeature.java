package dev.watdafawx.foxstweaks.datawb.feature;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import net.minecraft.server.MinecraftServer;
import net.neoforged.fml.loading.FMLPaths;

final class TooltipFeature implements WorkbenchFeature {
    private static MinecraftServer loadedFor;
    private static List<TooltipRules.Rule> rules = List.of();
    static List<TooltipRules.Rule> rules(MinecraftServer server) throws Exception {
        if (loadedFor != server) {
            Path file = file();
            if (Files.exists(file) && Files.size(file) > 800000) throw new IllegalArgumentException("Tooltip rules file is too large.");
            rules = Files.exists(file) ? TooltipRules.parse(Files.readString(file)) : List.of();
            loadedFor = server;
        }
        return rules;
    }
    static void clear() { loadedFor = null; rules = List.of(); }
    public static Path file() { return FMLPaths.CONFIGDIR.get().resolve("foxstweaks-tooltips.json"); }
    @Override public void handle(FeatureContext ctx) throws Exception {
        var server = ctx.player().server;
        var next = new ArrayList<>(rules(server));
        String action = TooltipRules.text(ctx.body(), "action");
        if (!action.equals("list")) {
            if (!ctx.checkWrite()) return;
            if (!action.equals("save") && !action.equals("delete")) throw new IllegalArgumentException("Unknown tooltip action.");
            String key = TooltipRules.text(ctx.body(), "key");
            TooltipRules.Rule rule = action.equals("save") ? TooltipRules.read(ctx.body()) : null;
            if (rule != null) key = rule.key();
            String selected = key;
            String old = TooltipRules.text(ctx.body(), "oldKey");
            next.removeIf(r -> r.key().equals(selected) || (rule != null && r.key().equals(old)));
            if (rule != null) next.add(rule);
            next.sort(Comparator.comparing(TooltipRules.Rule::key));
            String json = TooltipRules.json(next).toString();
            if (next.size() > 1000 || json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 800000)
                throw new IllegalArgumentException("Tooltip rules file is full.");
            Path tmp = file().resolveSibling("foxstweaks-tooltips.json.tmp");
            try {
                Files.writeString(tmp, json);
                try { Files.move(tmp, file(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
                catch (AtomicMoveNotSupportedException e) { Files.move(tmp, file(), StandardCopyOption.REPLACE_EXISTING); }
            } finally { Files.deleteIfExists(tmp); }
            rules = List.copyOf(next);
            for (var p : server.getPlayerList().getPlayers()) TooltipSync.send(p);
        }
        JsonObject out = new JsonObject();
        out.add("rules", TooltipRules.json(rules));
        out.addProperty("ok", true);
        out.addProperty("message", action.equals("list") ? "Tooltip rules loaded." : "Tooltip rules applied; no reload needed.");
        ctx.reply(out);
    }
}
