package dev.watdafawx.foxstweaks.datawb;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.datawb.compat.BotanyPotsMissing;
import dev.watdafawx.foxstweaks.datawb.compat.BotanyPotsWorkbench;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * Data Workbench channel (registrar "1", optional). One request type with an action code and a JSON body, one reply
 * type carrying JSON ({@code kind}: {@code inspect} or {@code preview}). The client handler is reached by name only
 * inside the lambda, so a dedicated server never loads the screen class.
 */
public final class DataWorkbenchNetwork {
    private static final Logger LOG = LogUtils.getLogger();
    public static final int INSPECT = 0;
    public static final int PREVIEW = 1;
    public static final int SAVE_CROP = 2;
    public static final int DELETE = 3;
    public static final int RECIPE_LIST = 4;
    public static final int RECIPE_GET = 5;
    public static final int SAVE_RECIPE = 6;
    public static final int REMOVE_RECIPE = 7;
    public static final int UNDO_RECIPE = 8;
    public static final int MISSING_LIST = 9;
    public static final int FIX_MISSING = 10;
    public static final int BROKEN_LIST = 11;
    public static final int BROKEN_DETAIL = 12;
    public static final int BROKEN_FIX = 13;
    public static final int RELOAD = 14;
    /** Most crops one Fix all writes; a bigger batch is refused rather than half written. */
    private static final int MAX_FIX = 2000;
    private static final long INSPECT_GAP_MS = 250;
    private static final Map<UUID, Long> LAST_INSPECT = new ConcurrentHashMap<>();

    private DataWorkbenchNetwork() {
    }

    public record Request(int action, ItemStack stack, String json) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "workbench_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Request::action,
                ItemStack.OPTIONAL_STREAM_CODEC, Request::stack,
                ByteBufCodecs.stringUtf8(262144), Request::json,
                Request::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record Reply(String json) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "workbench_reply"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Reply> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1 << 20), Reply::json,
                Reply::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();
        registrar.playToServer(Request.TYPE, Request.CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                try {
                    handle(player, payload);
                } catch (Throwable t) {
                    // enqueueWork swallows anything thrown into its future, so log it here.
                    LOG.error("Data Workbench: request {} crashed", payload.action(), t);
                }
            }
        }));
        registrar.playToClient(Reply.TYPE, Reply.CODEC, (payload, context) ->
                context.enqueueWork(() -> {
                    try {
                        dev.watdafawx.foxstweaks.client.DataWorkbenchScreen.receive(payload.json());
                    } catch (Throwable t) {
                        LOG.error("Data Workbench: reply failed on the client", t);
                    }
                }));
    }

    private static void handle(ServerPlayer player, Request request) {
        if (!ServerConfig.dataWorkbenchEnabled()) {
            JsonObject off = new JsonObject();
            off.addProperty("kind", "inspect");
            off.addProperty("enabled", false);
            send(player, off);
            return;
        }

        try {
            switch (request.action()) {
                case INSPECT -> {
                    long now = System.currentTimeMillis();
                    Long last = LAST_INSPECT.put(player.getUUID(), now);

                    if (last != null && now - last < INSPECT_GAP_MS)
                        return;

                    send(player, DataWorkbench.inspect(player, request.stack()));
                }
                case PREVIEW -> preview(player, request);
                case SAVE_CROP, DELETE -> edit(player, request);
                case RECIPE_LIST -> recipeList(player, request);
                case RECIPE_GET -> recipeGet(player, request);
                case SAVE_RECIPE, REMOVE_RECIPE, UNDO_RECIPE -> recipeEdit(player, request);
                case MISSING_LIST -> missingReply(player, null, true);
                case FIX_MISSING -> fixMissing(player, request);
                case BROKEN_LIST -> brokenList(player, body(request), null);
                case BROKEN_DETAIL -> brokenDetail(player, request);
                case BROKEN_FIX -> brokenFix(player, request);
                case RELOAD -> reloadNow(player);
                default -> {
                }
            }
        } catch (RuntimeException e) {
            LOG.error("Data Workbench: request {} failed", request.action(), e);
            reply(player, request.stack(), false, "Failed: " + e.getMessage());
        }
    }

    private static void preview(ServerPlayer player, Request request) {
        if (!ModList.get().isLoaded("botanypots"))
            return;

        JsonObject body = JsonParser.parseString(request.json()).getAsJsonObject();
        JsonObject out = new JsonObject();
        out.addProperty("kind", "preview");
        String block = body.has("block") ? body.get("block").getAsString() : "";
        out.addProperty("block", block);
        var drops = BotanyPotsWorkbench.previewDrops(player.serverLevel(), block);

        if (drops != null)
            out.add("drops", drops);
        else
            out.addProperty("error", "Unknown block: " + block);

        send(player, out);
    }

    private static void edit(ServerPlayer player, Request request) {
        if (!DataWorkbench.mayEdit(player)) {
            reply(player, request.stack(), false, "You need permission level " + ServerConfig.dataWorkbenchPermission() + " to save files.");
            return;
        }

        if (DataWorkbench.isReloading()) {
            reply(player, request.stack(), false, "A reload is still running; try again in a moment.");
            return;
        }

        JsonObject body = body(request);
        DataWorkbench.Target target = DataWorkbench.Target.byId(body.has("target") ? body.get("target").getAsString() : "");
        ResourceLocation id = body.has("id") ? ResourceLocation.tryParse(body.get("id").getAsString()) : null;

        if (target == null || !target.available()) {
            reply(player, request.stack(), false, "That output is not available here.");
            return;
        }

        if (id == null) {
            reply(player, request.stack(), false, "Bad recipe id.");
            return;
        }

        var server = player.server;
        String what;

        try {
            if (request.action() == SAVE_CROP) {
                if (!ModList.get().isLoaded("botanypots")) {
                    reply(player, request.stack(), false, "Botany Pots is not installed.");
                    return;
                }

                JsonObject recipe = body.getAsJsonObject("recipe");
                String problem = BotanyPotsWorkbench.validate(player.serverLevel(), recipe, request.stack());

                if (problem != null) {
                    reply(player, request.stack(), false, "Not saved: " + problem);
                    return;
                }

                DataWorkbench.writeRecipe(server, target, id, recipe);
                what = "Saved " + DataWorkbench.display(server, DataWorkbench.recipeFile(server, target, id));
            }
            else {
                if (!DataWorkbench.deleteRecipe(server, target, id)) {
                    reply(player, request.stack(), false, "No file for " + id + " in " + target.label + ".");
                    return;
                }

                what = "Deleted " + DataWorkbench.display(server, DataWorkbench.recipeFile(server, target, id));
            }
        } catch (Exception e) {
            LOG.error("Data Workbench: writing {} failed", id, e);
            reply(player, request.stack(), false, "File error (see server log).");
            return;
        }

        LOG.info("Data Workbench: {} by {}", what, player.getGameProfile().getName());
        ItemStack stack = request.stack().copy();
        afterWrite(player, body, (ok, tail) -> reply(player, stack, ok, what + tail + "."));
    }

    // ---- missing crops ----

    private static final Map<UUID, Long> LAST_SCAN = new ConcurrentHashMap<>();

    /** The missing list, plus the outcome of a fix when {@code message} is set. A plain list request is rate limited. */
    private static void missingReply(ServerPlayer player, JsonObject outcome, boolean limited) {
        if (limited) {
            long now = System.currentTimeMillis();
            Long last = LAST_SCAN.put(player.getUUID(), now);

            if (last != null && now - last < 1000)
                return;
        }

        JsonObject out;

        if (!ModList.get().isLoaded("botanypots")) {
            out = new JsonObject();
            out.addProperty("kind", "missing");
            out.addProperty("error", "Botany Pots is not installed on the server.");
        }
        else
            out = BotanyPotsMissing.list(player.serverLevel());

        out.addProperty("permitted", DataWorkbench.mayEdit(player));
        DataWorkbench.addTargets(out);

        if (outcome != null)
            outcome.entrySet().forEach(e -> out.add(e.getKey(), e.getValue()));

        send(player, out);
    }

    private static void missingFail(ServerPlayer player, String message) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", false);
        o.addProperty("message", message);
        missingReply(player, o, false);
    }

    /**
     * Body {@code {target, items: [ids]}} or {@code {target, all: true, saplings}}. The server regenerates every crop
     * itself (nothing from the client is written), skips items that stopped being missing, writes each at our own id
     * ({@link BotanyPotsWorkbench#newCropId}) and reloads once.
     */
    private static void fixMissing(ServerPlayer player, Request request) {
        if (!ModList.get().isLoaded("botanypots")) {
            missingFail(player, "Botany Pots is not installed.");
            return;
        }

        if (!DataWorkbench.mayEdit(player)) {
            missingFail(player, "You need permission level " + ServerConfig.dataWorkbenchPermission() + " to save files.");
            return;
        }

        if (DataWorkbench.isReloading()) {
            missingFail(player, "A reload is still running; try again in a moment.");
            return;
        }

        JsonObject body = body(request);
        DataWorkbench.Target target = DataWorkbench.Target.byId(text(body, "target"));

        if (target == null || !target.available()) {
            missingFail(player, "That output is not available here.");
            return;
        }

        var level = player.serverLevel();
        java.util.List<net.minecraft.world.item.Item> items = new java.util.ArrayList<>();

        if (body.has("all") && body.get("all").getAsBoolean()) {
            boolean saplings = body.has("saplings") && body.get("saplings").getAsBoolean();

            for (var item : BotanyPotsMissing.scan(level).keySet())
                if (saplings || !BotanyPotsMissing.isSapling(item))
                    items.add(item);
        }
        else if (body.has("items") && body.get("items").isJsonArray()) {
            for (var e : body.getAsJsonArray("items")) {
                ResourceLocation id = e.isJsonPrimitive() ? ResourceLocation.tryParse(e.getAsString()) : null;

                if (id != null && net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(id))
                    items.add(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(id));
            }
        }

        if (items.isEmpty()) {
            missingFail(player, "Nothing to fix.");
            return;
        }

        if (items.size() > MAX_FIX) {
            missingFail(player, items.size() + " crops is too many for one batch (max " + MAX_FIX + "); filter the list first.");
            return;
        }

        var server = player.server;
        int written = 0;
        java.util.List<String> failed = new java.util.ArrayList<>();

        for (var item : items) {
            String itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).toString();
            ItemStack stack = item.getDefaultInstance();

            try {
                if (!BotanyPotsMissing.stillMissing(level, item))
                    continue;

                JsonObject recipe = BotanyPotsMissing.generate(level, stack);

                if (recipe == null) {
                    failed.add(itemId + " (no generator)");
                    continue;
                }

                String problem = BotanyPotsWorkbench.validate(level, recipe, stack);

                if (problem != null) {
                    failed.add(itemId + " (" + problem + ")");
                    continue;
                }

                DataWorkbench.writeRecipe(server, target, BotanyPotsWorkbench.newCropId(stack), recipe);
                written++;
            } catch (Exception e) {
                LOG.error("Data Workbench: fixing {} failed", itemId, e);
                failed.add(itemId + " (file error, see server log)");
            }
        }

        String what = "Added " + written + " crop" + (written == 1 ? "" : "s") + " (" + target.label + ")";
        String fails = failed.isEmpty() ? "" : "; " + failed.size() + " skipped: " + String.join(", ", failed.subList(0, Math.min(5, failed.size())))
                + (failed.size() > 5 ? ", ..." : "");

        if (!failed.isEmpty())
            LOG.warn("Data Workbench: missing-crop fix skipped {}", failed);

        if (written == 0) {
            missingFail(player, "Nothing written" + fails);
            return;
        }

        LOG.info("Data Workbench: {} by {}", what, player.getGameProfile().getName());
        int count = written;
        afterWrite(player, body, (ok, tail) -> {
            JsonObject o = new JsonObject();
            o.addProperty("ok", ok && failed.isEmpty());
            o.addProperty("fixed", count);
            o.addProperty("message", what + tail + fails + ".");
            missingReply(player, o, false);
        });
    }

    // ---- recipes ----

    private static JsonObject body(Request request) {
        try {
            var el = JsonParser.parseString(request.json());
            return el.isJsonObject() ? el.getAsJsonObject() : new JsonObject();
        } catch (RuntimeException e) {
            return new JsonObject();
        }
    }

    private static String text(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    private static void recipeList(ServerPlayer player, Request request) {
        JsonObject body = body(request);
        String mode = text(body, "mode");

        if (!java.util.List.of("item", "search", "changed", "added", "removed").contains(mode))
            mode = "search";

        JsonObject out = RecipeWorkbench.list(player.server, mode, text(body, "query"), request.stack());
        out.addProperty("permitted", DataWorkbench.mayEdit(player));
        DataWorkbench.addTargets(out);
        send(player, out);
    }

    private static void recipeGet(ServerPlayer player, Request request) {
        ResourceLocation id = ResourceLocation.tryParse(text(body(request), "id"));

        if (id == null)
            return;

        JsonObject out = RecipeWorkbench.detail(player.server, id);
        out.addProperty("permitted", DataWorkbench.mayEdit(player));
        DataWorkbench.addTargets(out);
        send(player, out);
    }

    private static void recipeReply(ServerPlayer player, ResourceLocation id, boolean ok, String message) {
        JsonObject out = id == null ? new JsonObject() : RecipeWorkbench.detail(player.server, id);
        out.addProperty("kind", "recipe");
        out.addProperty("permitted", DataWorkbench.mayEdit(player));
        DataWorkbench.addTargets(out);
        out.addProperty("ok", ok);
        out.addProperty("message", message);
        send(player, out);
    }

    private static void recipeEdit(ServerPlayer player, Request request) {
        JsonObject body = body(request);
        ResourceLocation id = ResourceLocation.tryParse(text(body, "id"));

        if (!DataWorkbench.mayEdit(player)) {
            recipeReply(player, id, false, "You need permission level " + ServerConfig.dataWorkbenchPermission() + " to save files.");
            return;
        }

        if (DataWorkbench.isReloading()) {
            recipeReply(player, id, false, "A reload is still running; try again in a moment.");
            return;
        }

        DataWorkbench.Target target = DataWorkbench.Target.byId(text(body, "target"));

        if (target == null || !target.available()) {
            recipeReply(player, id, false, "That output is not available here.");
            return;
        }

        if (id == null || id.getPath().isBlank()) {
            recipeReply(player, null, false, "Bad recipe id.");
            return;
        }

        var server = player.server;
        String what;

        try {
            switch (request.action()) {
                case SAVE_RECIPE -> {
                    if (!body.has("recipe") || !body.get("recipe").isJsonObject()) {
                        recipeReply(player, id, false, "Not saved: the recipe is not a JSON object.");
                        return;
                    }

                    JsonObject recipe = body.getAsJsonObject("recipe");
                    String problem = RecipeWorkbench.validate(server, recipe);

                    if (problem != null) {
                        recipeReply(player, id, false, "Not saved: " + problem);
                        return;
                    }

                    RecipeWorkbench.save(server, target, id, recipe);
                    what = "Saved " + id + " (" + target.label + ")";
                }
                case REMOVE_RECIPE -> {
                    RecipeWorkbench.remove(server, target, id);
                    what = "Removed " + id + " (" + target.label + ")";
                }
                default -> {
                    if (!RecipeWorkbench.undo(server, target, id)) {
                        recipeReply(player, id, false, "No edit of " + id + " in " + target.label + ".");
                        return;
                    }

                    what = "Undid the edit of " + id + " (" + target.label + ")";
                }
            }
        } catch (Exception e) {
            LOG.error("Data Workbench: writing recipe {} failed", id, e);
            recipeReply(player, id, false, "File error (see server log).");
            return;
        }

        // A datapack file loses to any script that changes the same id after load.
        String origin = RecipeWorkbench.origin(server, id);
        String warn = target != DataWorkbench.Target.KUBEJS && request.action() != UNDO_RECIPE
                && (origin.equals("changed") || origin.equals("added") || !RecipeWorkbench.scriptHits(id.toString()).isEmpty())
                ? " A KubeJS script also touches this recipe and may override a datapack file; the KubeJS output wins over scripts."
                : "";

        LOG.info("Data Workbench: {} by {}", what, player.getGameProfile().getName());
        afterWrite(player, body, (ok, tail) -> recipeReply(player, id, ok, what + tail + "." + (ok ? warn : "")));
    }

    private static void reply(ServerPlayer player, ItemStack stack, boolean ok, String message) {
        JsonObject out = DataWorkbench.inspect(player, stack);
        out.addProperty("ok", ok);
        out.addProperty("message", message);
        send(player, out);
    }

    private static void send(ServerPlayer player, JsonObject json) {
        json.addProperty("unreloaded", unreloaded(player.server));
        PacketDistributor.sendToPlayer(player, new Reply(DataWorkbench.compact(json)));
    }

    // ---- reload or remind ----

    /** The recipe manager live when a change was written without reloading; any reload replaces it. */
    private static volatile Object pendingFor;

    /** True while a change written by the workbench waits for a reload (ours or a plain /reload). */
    static boolean unreloaded(net.minecraft.server.MinecraftServer server) {
        return pendingFor != null && pendingFor == server.getRecipeManager();
    }

    /**
     * Every write ends here. Body {@code "reload": false} (the screen's "Reload: later") skips the reload, marks the
     * change as waiting and posts a clickable /reload line in chat; otherwise it reloads like /reload. {@code done}
     * gets (ok, tail) where tail completes "Saved X" into a sentence (no full stop).
     */
    private static void afterWrite(ServerPlayer player, JsonObject body, java.util.function.BiConsumer<Boolean, String> done) {
        var server = player.server;

        if (body.has("reload") && body.get("reload").isJsonPrimitive() && !body.get("reload").getAsBoolean()) {
            pendingFor = server.getRecipeManager();
            remind(player);
            done.accept(true, "; not reloaded yet, run /reload (or Reload now) to apply it");
            return;
        }

        DataWorkbench.reload(server).whenComplete((v, e) -> server.execute(() -> {
            if (e == null)
                pendingFor = null;

            if (!player.hasDisconnected())
                done.accept(e == null, e == null ? " and reloaded" : ", but the reload failed (see server log)");
        }));
    }

    /** A chat line with a clickable /reload, so the reminder survives closing the screen. */
    private static void remind(ServerPlayer player) {
        var click = net.minecraft.network.chat.Component.literal("[/reload]").withStyle(s -> s
                .withColor(net.minecraft.ChatFormatting.GREEN)
                .withUnderlined(true)
                .withClickEvent(new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND, "/reload"))
                .withHoverEvent(new net.minecraft.network.chat.HoverEvent(net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT,
                        net.minecraft.network.chat.Component.literal("Reload data packs and scripts now"))));
        player.sendSystemMessage(net.minecraft.network.chat.Component.literal("[Data Workbench] Changes saved but not applied yet. Click ")
                .withStyle(net.minecraft.ChatFormatting.GOLD).append(click)
                .append(net.minecraft.network.chat.Component.literal(" or run /reload when you are done.").withStyle(net.minecraft.ChatFormatting.GOLD)));
    }

    private static void reloadNow(ServerPlayer player) {
        JsonObject out = new JsonObject();
        out.addProperty("kind", "reload");

        if (!DataWorkbench.mayEdit(player)) {
            out.addProperty("ok", false);
            out.addProperty("message", "You need permission level " + ServerConfig.dataWorkbenchPermission() + " to reload.");
            send(player, out);
            return;
        }

        if (DataWorkbench.isReloading()) {
            out.addProperty("ok", false);
            out.addProperty("message", "A reload is already running.");
            send(player, out);
            return;
        }

        var server = player.server;
        LOG.info("Data Workbench: reload by {}", player.getGameProfile().getName());
        DataWorkbench.reload(server).whenComplete((v, e) -> server.execute(() -> {
            if (e == null)
                pendingFor = null;

            if (player.hasDisconnected())
                return;

            out.addProperty("ok", e == null);
            out.addProperty("message", e == null ? "Reloaded." : "The reload failed (see server log).");
            send(player, out);
        }));
    }

    // ---- broken recipes ----

    /** The broken list, plus a fix outcome when {@code outcome} is set. Not rate limited: the scan is cached per reload. */
    private static void brokenList(ServerPlayer player, JsonObject body, JsonObject outcome) {
        JsonObject out = BrokenRecipes.list(player.server, text(body, "query"));
        out.addProperty("permitted", DataWorkbench.mayEdit(player));
        DataWorkbench.addTargets(out);

        if (outcome != null)
            outcome.entrySet().forEach(e -> out.add(e.getKey(), e.getValue()));

        send(player, out);
    }

    private static void brokenFail(ServerPlayer player, JsonObject body, String message) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", false);
        o.addProperty("message", message);
        brokenList(player, body, o);
    }

    private static void brokenDetail(ServerPlayer player, Request request) {
        ResourceLocation id = ResourceLocation.tryParse(text(body(request), "id"));

        if (id == null)
            return;

        JsonObject out = BrokenRecipes.detail(player.server, id);
        out.addProperty("permitted", DataWorkbench.mayEdit(player));
        DataWorkbench.addTargets(out);
        send(player, out);
    }

    /**
     * Body {@code {target, id, fix}} (fix = repair / mod / disable) or {@code {target, all: true, query}} (best fix of
     * every listed recipe that has one other than disabling). The server rebuilds each fix from the file it scanned.
     */
    private static void brokenFix(ServerPlayer player, Request request) {
        JsonObject body = body(request);

        if (!DataWorkbench.mayEdit(player)) {
            brokenFail(player, body, "You need permission level " + ServerConfig.dataWorkbenchPermission() + " to save files.");
            return;
        }

        if (DataWorkbench.isReloading()) {
            brokenFail(player, body, "A reload is still running; try again in a moment.");
            return;
        }

        DataWorkbench.Target target = DataWorkbench.Target.byId(text(body, "target"));

        if (target == null || !target.available()) {
            brokenFail(player, body, "That output is not available here.");
            return;
        }

        var server = player.server;
        boolean all = body.has("all") && body.get("all").isJsonPrimitive() && body.get("all").getAsBoolean();
        java.util.List<ResourceLocation> ids = all ? BrokenRecipes.ids(server, text(body, "query")) : new java.util.ArrayList<>();
        String kind = all ? "best" : text(body, "fix");

        if (!all && body.has("ids") && body.get("ids").isJsonArray()) {
            kind = "best";

            for (var e : body.getAsJsonArray("ids")) {
                ResourceLocation id = e.isJsonPrimitive() ? ResourceLocation.tryParse(e.getAsString()) : null;

                if (id != null)
                    ids.add(id);
            }

            all = true;
        }
        else if (!all) {
            ResourceLocation id = ResourceLocation.tryParse(text(body, "id"));

            if (id != null)
                ids.add(id);
        }

        if (ids.isEmpty()) {
            brokenFail(player, body, "Nothing to fix.");
            return;
        }

        if (ids.size() > MAX_FIX) {
            brokenFail(player, body, ids.size() + " recipes is too many for one batch (max " + MAX_FIX + "); filter the list first.");
            return;
        }

        int written = 0;
        int skipped = 0;

        for (ResourceLocation id : ids) {
            BrokenRecipes.Fix fix = BrokenRecipes.fixFor(server, id, kind);

            if (fix == null) {
                skipped++;
                continue;
            }

            try {
                BrokenRecipes.write(server, target, id, fix);
                written++;
            } catch (Exception e) {
                LOG.error("Data Workbench: fixing recipe {} failed", id, e);
                skipped++;
            }
        }

        if (written == 0) {
            brokenFail(player, body, all ? "No recipe here has a fix other than disabling it." : "No such fix for that recipe (any more).");
            return;
        }

        String what = (all ? "Fixed " + written + " recipe" + (written == 1 ? "" : "s") : "Fixed " + ids.get(0)) + " (" + target.label + ")";
        String skips = skipped == 0 ? "" : "; " + skipped + " left as they are (no fix, or only Disable)";
        LOG.info("Data Workbench: {} by {}", what, player.getGameProfile().getName());
        int count = written;
        afterWrite(player, body, (ok, tail) -> {
            JsonObject o = new JsonObject();
            o.addProperty("ok", ok);
            o.addProperty("fixed", count);
            o.addProperty("message", what + tail + skips + ".");
            brokenList(player, body, o);
        });
    }
}
