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
import dev.watdafawx.foxstweaks.datawb.feature.FeatureContext;
import dev.watdafawx.foxstweaks.datawb.feature.WorkbenchFeatures;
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
    public static final int MARKET_LIST = 15;
    public static final int MARKET_ADD = 16;
    public static final int MARKET_REMOVE = 17;
    public static final int TAG_LIST = 18;
    public static final int TAG_ITEM = 19;
    public static final int TAG_MEMBERS = 20;
    public static final int TAG_SAVE = 21;
    public static final int TAG_UNDO = 22;
    public static final int TAG_REPLACE = 23;
    /** A plug-in editor ({@code datawb/feature}): body {@code feature} picks it. */
    public static final int FEATURE = 24;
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
                case MARKET_LIST -> marketReply(player, body(request), null, true);
                case MARKET_ADD -> marketAdd(player, request);
                case MARKET_REMOVE -> marketRemove(player, request);
                case TAG_LIST -> tagReply(player, withMode(body(request), "list"), null, true);
                case TAG_ITEM -> tagReply(player, withMode(body(request), "item"), null, false);
                case TAG_MEMBERS -> tagReply(player, withMode(body(request), "tag"), null, false);
                case TAG_SAVE, TAG_UNDO -> tagEdit(player, request);
                case TAG_REPLACE -> tagReplace(player, request);
                case FEATURE -> feature(player, request);
                default -> {
                }
            }
        } catch (RuntimeException e) {
            LOG.error("Data Workbench: request {} failed", request.action(), e);
            reply(player, request.stack(), false, "Failed: " + e.getMessage());
        }
    }

    private static void feature(ServerPlayer player, Request request) {
        JsonObject body = body(request);
        String id = text(body, "feature");
        var feature = WorkbenchFeatures.get(id);

        if (feature == null)
            return;

        var ctx = new FeatureContext(player, id, body, request.stack());

        try {
            feature.handle(ctx);
        } catch (java.io.IOException e) {
            LOG.error("Data Workbench: {} file error", id, e);
            ctx.message(false, "File error (see server log)");
        } catch (Exception e) {
            LOG.error("Data Workbench: {} request failed", id, e);
            ctx.message(false, "Failed: " + e.getMessage());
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
        boolean all = body.has("all") && body.get("all").getAsBoolean();
        var dataItems = BotanyPotsMissing.componentCropItems(level);

        for (var item : items) {
            String itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).toString();
            ItemStack stack = item.getDefaultInstance();

            try {
                if (!BotanyPotsMissing.stillMissing(level, item))
                    continue;

                // Rows marked "own data" / "own hook": a crop keyed by the item id would be wrong, so never write one.
                String own = BotanyPotsMissing.ownReason(item, dataItems);

                if (own != null) {
                    if (!all)
                        failed.add(itemId + " (" + ("data".equals(own) ? "needs per-stack data" : "has its own crop hook") + ")");

                    continue;
                }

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

    public static void send(ServerPlayer player, JsonObject json) {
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
    public static void afterWrite(ServerPlayer player, JsonObject body, java.util.function.BiConsumer<Boolean, String> done) {
        var server = player.server;

        if (body.has("reload") && body.get("reload").isJsonPrimitive() && !body.get("reload").getAsBoolean()) {
            pendingFor = server.getRecipeManager();
            remind(player);
            done.accept(true, "; not reloaded yet, run /reload (or Reload now) to apply it");
            return;
        }

        // Edits that arrive while a reload is pending (or running) share the next one instead of each paying for
        // its own: a reload in a big pack takes long, and a burst of edits (a few tags, a recipe, a crop) is common.
        reloadWaiters.add(e -> {
            if (e == null)
                pendingFor = null;

            if (!player.hasDisconnected())
                done.accept(e == null, e == null ? " and reloaded" : ", but the reload failed (see server log)");
        });
        scheduleBatchedReload(server);
    }

    // Server thread only.
    private static final java.util.List<java.util.function.Consumer<Throwable>> reloadWaiters = new java.util.ArrayList<>();
    private static boolean reloadScheduled;

    private static void scheduleBatchedReload(net.minecraft.server.MinecraftServer server) {
        if (reloadScheduled)
            return;

        reloadScheduled = true;
        // The debounce window: more edits can join until it closes.
        java.util.concurrent.CompletableFuture.delayedExecutor(1500, java.util.concurrent.TimeUnit.MILLISECONDS, server)
                .execute(() -> runBatchedReload(server));
    }

    private static void runBatchedReload(net.minecraft.server.MinecraftServer server) {
        if (DataWorkbench.isReloading()) {
            // An edit written during a running reload may have missed it: wait, then reload again for the batch.
            java.util.concurrent.CompletableFuture.delayedExecutor(1000, java.util.concurrent.TimeUnit.MILLISECONDS, server)
                    .execute(() -> runBatchedReload(server));
            return;
        }

        reloadScheduled = false;
        var batch = new java.util.ArrayList<>(reloadWaiters);
        reloadWaiters.clear();

        if (batch.isEmpty())
            return;

        DataWorkbench.reload(server).whenComplete((v, e) -> server.execute(() -> batch.forEach(w -> w.accept(e))));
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

    // ---- market ----

    private static final Map<UUID, Long> LAST_MARKET = new ConcurrentHashMap<>();

    /**
     * The market list for the body's {@code mode} (unsold / sold) and {@code query}, plus the outcome of a write when
     * {@code outcome} is set. A plain list request is rate limited to one a second; a refused one is answered with
     * {@code limited: true} so the screen can ask again instead of waiting for ever.
     */
    private static void marketReply(ServerPlayer player, JsonObject body, JsonObject outcome, boolean limited) {
        if (limited) {
            long now = System.currentTimeMillis();
            Long last = LAST_MARKET.put(player.getUUID(), now);

            if (last != null && now - last < 1000) {
                JsonObject out = new JsonObject();
                out.addProperty("kind", "market");
                out.addProperty("limited", true);
                send(player, out);
                return;
            }
        }

        JsonObject out;

        if (!MarketWorkbench.available()) {
            out = new JsonObject();
            out.addProperty("kind", "market");
            out.addProperty("error", "Farming for Blockheads is not installed on the server.");
        }
        else
            out = MarketWorkbench.list(player.server, text(body, "mode"), text(body, "query"), anyQuery(body));

        out.addProperty("permitted", DataWorkbench.mayEdit(player));
        DataWorkbench.addTargets(out);

        if (outcome != null)
            outcome.entrySet().forEach(e -> out.add(e.getKey(), e.getValue()));

        send(player, out);
    }

    /**
     * The Any scope's search from a market body ({@code scope: "any"}, {@code query}, {@code extra}: ids the client matched by
     * display name, {@code limit}, {@code first}), or null for the Plants scope.
     */
    private static MarketWorkbench.AnyQuery anyQuery(JsonObject body) {
        if (!"any".equals(text(body, "scope")))
            return null;

        java.util.Set<net.minecraft.world.item.Item> extra = new java.util.HashSet<>();

        if (body.has("extra") && body.get("extra").isJsonArray())
            for (var e : body.getAsJsonArray("extra")) {
                if (extra.size() >= 400)
                    break;

                ResourceLocation id = e.isJsonPrimitive() ? ResourceLocation.tryParse(e.getAsString()) : null;

                if (id != null && net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(id))
                    extra.add(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(id));
            }

        int limit = body.has("limit") && body.get("limit").isJsonPrimitive() ? body.get("limit").getAsInt() : MarketWorkbench.PAGE;
        ResourceLocation firstId = ResourceLocation.tryParse(text(body, "first"));
        net.minecraft.world.item.Item first = firstId != null && net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(firstId)
                ? net.minecraft.core.registries.BuiltInRegistries.ITEM.get(firstId) : null;
        return new MarketWorkbench.AnyQuery(text(body, "query"), extra, Math.max(1, Math.min(MarketWorkbench.MAX_LIMIT, limit)), first);
    }

    private static void marketFail(ServerPlayer player, JsonObject body, String message) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", false);
        o.addProperty("message", message);
        marketReply(player, body, o, false);
    }

    /** The checks every market write shares; the target, or null after telling the player why not. */
    private static DataWorkbench.Target marketWriteTarget(ServerPlayer player, JsonObject body) {
        if (!MarketWorkbench.available()) {
            marketFail(player, body, "Farming for Blockheads is not installed.");
            return null;
        }

        if (!DataWorkbench.mayEdit(player)) {
            marketFail(player, body, "You need permission level " + ServerConfig.dataWorkbenchPermission() + " to save files.");
            return null;
        }

        if (DataWorkbench.isReloading()) {
            marketFail(player, body, "A reload is still running; try again in a moment.");
            return null;
        }

        DataWorkbench.Target target = DataWorkbench.Target.byId(text(body, "target"));

        if (target == null || !target.available()) {
            marketFail(player, body, "That output is not available here.");
            return null;
        }

        return target;
    }

    /**
     * Body {@code {target, items: [ids] | all: true + query, category ("auto" or ns:path), payment (item id), count}}.
     * The recipe JSON is built here, decoded with {@code Recipe.CODEC} and written once per item at
     * {@code foxstweaks:workbench/market/<ns>/<path>}; one reload at the end.
     */
    private static void marketAdd(ServerPlayer player, Request request) {
        JsonObject body = body(request);
        DataWorkbench.Target target = marketWriteTarget(player, body);

        if (target == null)
            return;

        var server = player.server;
        String category = text(body, "category");

        if (category.isEmpty() || category.equals("auto"))
            category = null;
        else if (!MarketWorkbench.validCategory(category)) {
            marketFail(player, body, "Bad category: " + category);
            return;
        }

        ResourceLocation payment = ResourceLocation.tryParse(text(body, "payment").isEmpty() ? "minecraft:emerald" : text(body, "payment"));

        if (payment == null || !net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(payment)) {
            marketFail(player, body, "Unknown payment item: " + text(body, "payment"));
            return;
        }

        int count = body.has("count") && body.get("count").isJsonPrimitive() ? body.get("count").getAsInt() : 1;

        if (count < 1 || count > MarketWorkbench.MAX_COUNT) {
            marketFail(player, body, "The price must be 1 to " + MarketWorkbench.MAX_COUNT + " items.");
            return;
        }

        java.util.List<net.minecraft.world.item.Item> items = new java.util.ArrayList<>();

        if (body.has("all") && body.get("all").isJsonPrimitive() && body.get("all").getAsBoolean())
            {
            var any = anyQuery(body);
            items.addAll(any == null ? MarketWorkbench.unsold(server, text(body, "query")) : MarketWorkbench.unsoldAny(server, any));
        }
        else if (body.has("items") && body.get("items").isJsonArray()) {
            for (var e : body.getAsJsonArray("items")) {
                ResourceLocation id = e.isJsonPrimitive() ? ResourceLocation.tryParse(e.getAsString()) : null;

                if (id != null && net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(id))
                    items.add(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(id));
            }
        }

        if (items.isEmpty()) {
            marketFail(player, body, "Nothing to add.");
            return;
        }

        if (items.size() > MAX_FIX) {
            marketFail(player, body, items.size() + " items is too many for one batch (max " + MAX_FIX + "); filter the list first.");
            return;
        }

        MarketWorkbench.AddResult result;

        try {
            result = MarketWorkbench.add(server, target, items, category, payment, count);
        } catch (Exception e) {
            LOG.error("Data Workbench: adding to the market failed", e);
            marketFail(player, body, "File error (see server log).");
            return;
        }

        int written = result.written();
        java.util.List<String> failed = result.failed();
        String what = "Added " + written + " item" + (written == 1 ? "" : "s") + " to the market (" + target.label + ")";
        String fails = failed.isEmpty() ? "" : "; " + failed.size() + " skipped: " + String.join(", ", failed.subList(0, Math.min(5, failed.size())))
                + (failed.size() > 5 ? ", ..." : "");

        if (!failed.isEmpty())
            LOG.warn("Data Workbench: market add skipped {}", failed);

        if (written == 0) {
            marketFail(player, body, "Nothing written" + (fails.isEmpty() ? " (already sold?)" : fails) + ".");
            return;
        }

        LOG.info("Data Workbench: {} by {}", what, player.getGameProfile().getName());
        afterWrite(player, body, (ok, tail) -> {
            JsonObject o = new JsonObject();
            o.addProperty("ok", ok && failed.isEmpty());
            o.addProperty("fixed", written);
            o.addProperty("message", what + tail + fails + ".");
            marketReply(player, body, o, false);
        });
    }

    /**
     * Body {@code {target, ids: [recipe ids]}}. A file of ours is deleted; any other market recipe gets a recipe file
     * at its own id holding a {@code neoforge:false} condition, which replaces it.
     */
    private static void marketRemove(ServerPlayer player, Request request) {
        JsonObject body = body(request);
        DataWorkbench.Target target = marketWriteTarget(player, body);

        if (target == null)
            return;

        java.util.List<ResourceLocation> ids = new java.util.ArrayList<>();

        if (body.has("ids") && body.get("ids").isJsonArray())
            for (var e : body.getAsJsonArray("ids")) {
                ResourceLocation id = e.isJsonPrimitive() ? ResourceLocation.tryParse(e.getAsString()) : null;

                if (id != null)
                    ids.add(id);
            }

        if (ids.isEmpty() || ids.size() > 200) {
            marketFail(player, body, ids.isEmpty() ? "Nothing to remove." : "Too many to remove at once.");
            return;
        }

        int done;

        try {
            done = MarketWorkbench.remove(player.server, target, ids);
        } catch (Exception e) {
            LOG.error("Data Workbench: removing from the market failed", e);
            marketFail(player, body, "File error (see server log).");
            return;
        }

        if (done == 0) {
            marketFail(player, body, "Those are not market recipes (any more).");
            return;
        }

        String what = "Removed " + done + " item" + (done == 1 ? "" : "s") + " from the market (" + target.label + ")";
        LOG.info("Data Workbench: {} by {}", what, player.getGameProfile().getName());
        afterWrite(player, body, (ok, tail) -> {
            JsonObject o = new JsonObject();
            o.addProperty("ok", ok);
            o.addProperty("removed", done);
            o.addProperty("message", what + tail + ".");
            marketReply(player, body, o, false);
        });
    }

    // ---- tags ----

    private static final Map<UUID, Long> LAST_TAGS = new ConcurrentHashMap<>();

    private static JsonObject withMode(JsonObject body, String mode) {
        body.addProperty("mode", mode);
        return body;
    }

    private static String registryOf(JsonObject body) {
        String r = text(body, "registry");
        return r.isEmpty() ? TagWorkbench.REGISTRY_ITEM : r;
    }

    /** A tag id as typed: an optional leading # is dropped. Null when it is not a valid id. */
    private static ResourceLocation tagId(String text) {
        String t = text.trim();
        ResourceLocation rl = ResourceLocation.tryParse(t.startsWith("#") ? t.substring(1) : t);
        return rl == null || rl.getPath().isBlank() ? null : rl;
    }

    private static JsonObject tagError(String kind, String message) {
        JsonObject out = new JsonObject();
        out.addProperty("kind", kind);
        out.addProperty("error", message);
        return out;
    }

    /**
     * Body {@code {mode: list|tag|item, registry, query | tag | item + tag (the target)}}, plus the outcome of a write
     * when {@code outcome} is set. The tag list is rate limited to one a second (the reply is {@code limited: true}
     * so the screen asks again); the detail views are cheap enough to answer every time.
     */
    private static void tagReply(ServerPlayer player, JsonObject body, JsonObject outcome, boolean limited) {
        String mode = text(body, "mode");
        String registry = registryOf(body);

        if (limited) {
            long now = System.currentTimeMillis();
            Long last = LAST_TAGS.put(player.getUUID(), now);

            if (last != null && now - last < 1000) {
                JsonObject out = new JsonObject();
                out.addProperty("kind", "tags");
                out.addProperty("limited", true);
                send(player, out);
                return;
            }
        }

        JsonObject out;
        String kind = mode.equals("list") ? "tags" : mode.equals("item") ? "tagItem" : "tagMembers";

        if (!TagWorkbench.supported(registry))
            out = tagError(kind, "Unknown registry: " + registry + ".");
        else if (mode.equals("list"))
            out = TagWorkbench.list(player.server, registry, text(body, "query"));
        else if (mode.equals("item")) {
            ResourceLocation id = ResourceLocation.tryParse(text(body, "item"));
            ResourceLocation target = text(body, "tag").isBlank() ? null : tagId(text(body, "tag"));

            if (id == null || !TagWorkbench.exists(registry, id))
                out = tagError(kind, "Unknown " + registry + ": " + text(body, "item"));
            else
                out = TagWorkbench.forItem(player.server, registry, id, target, checkedIds(body));
        }
        else {
            ResourceLocation tag = tagId(text(body, "tag"));
            out = tag == null ? tagError(kind, "Bad tag id: " + text(body, "tag")) : TagWorkbench.forTag(player.server, registry, tag, checkedIds(body));
        }

        out.addProperty("permitted", DataWorkbench.mayEdit(player));
        DataWorkbench.addTargets(out);

        if (outcome != null)
            outcome.entrySet().forEach(e -> out.add(e.getKey(), e.getValue()));

        send(player, out);
    }

    /** What the player has checked in the Tags tab (the smart tag picks are scored over it); at most 40 ids, unknown ones are ignored later. */
    private static java.util.Set<ResourceLocation> checkedIds(JsonObject body) {
        java.util.Set<ResourceLocation> out = new java.util.LinkedHashSet<>();

        for (ResourceLocation id : idList(body, "checked")) {
            if (out.size() >= 40)
                break;

            out.add(id);
        }

        return out;
    }

    private static void tagFail(ServerPlayer player, JsonObject body, String message) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", false);
        o.addProperty("message", message);
        tagReply(player, body, o, false);
    }

    private static java.util.List<ResourceLocation> idList(JsonObject body, String key) {
        java.util.List<ResourceLocation> out = new java.util.ArrayList<>();

        if (body.has(key) && body.get(key).isJsonArray())
            for (var e : body.getAsJsonArray(key)) {
                ResourceLocation id = e.isJsonPrimitive() ? ResourceLocation.tryParse(e.getAsString()) : null;

                if (id != null)
                    out.add(id);
            }

        return out;
    }

    /** The {@code #ns:tag} entries of a list (tag references, without the {@code #}). */
    private static java.util.List<String> refList(JsonObject body, String key) {
        java.util.List<String> out = new java.util.ArrayList<>();

        if (body.has(key) && body.get(key).isJsonArray())
            for (var e : body.getAsJsonArray(key))
                if (e.isJsonPrimitive() && e.getAsString().startsWith("#") && ResourceLocation.tryParse(e.getAsString().substring(1)) != null)
                    out.add(e.getAsString().substring(1));

        return out;
    }

    /**
     * Save: body {@code {registry, tag, add: [ids], remove: [ids or #tags], replace, target, mode, item?}}. Undo: the same minus
     * the lists. The file is built here from validated ids and the reply is the tag's (or the item's) fresh view.
     */
    private static void tagEdit(ServerPlayer player, Request request) {
        JsonObject body = body(request);
        boolean undo = request.action() == TAG_UNDO;

        if (!"item".equals(text(body, "mode")))
            body.addProperty("mode", "tag");

        String registry = registryOf(body);

        if (!TagWorkbench.supported(registry)) {
            tagFail(player, body, "Unknown registry: " + registry + ".");
            return;
        }

        if (!DataWorkbench.mayEdit(player)) {
            tagFail(player, body, "You need permission level " + ServerConfig.dataWorkbenchPermission() + " to save files.");
            return;
        }

        if (DataWorkbench.isReloading()) {
            tagFail(player, body, "A reload is still running; try again in a moment.");
            return;
        }

        DataWorkbench.Target target = DataWorkbench.Target.byId(text(body, "target"));

        if (target == null || !target.available()) {
            tagFail(player, body, "That output is not available here.");
            return;
        }

        ResourceLocation tag = tagId(text(body, "tag"));

        if (tag == null) {
            tagFail(player, body, "Bad tag id: " + text(body, "tag") + " (like c:crops/coffee).");
            return;
        }

        body.addProperty("tag", tag.toString());
        var server = player.server;
        String where = tag + " (" + target.label + ")";
        String what;
        java.util.List<String> skipped = java.util.List.of();

        try {
            if (undo) {
                boolean[] marker = {false};

                if (TagWorkbench.undo(server, registry, tag, target, marker) == 0) {
                    tagFail(player, body, "No tag file of ours for " + tag + " (or it is already empty).");
                    return;
                }

                what = "Undid our edit of tag " + tag + (marker[0] ? " (kept as an empty tag so the reload clears it)" : "");
            }
            else {
                java.util.List<ResourceLocation> add = idList(body, "add");
                java.util.List<ResourceLocation> remove = idList(body, "remove");
                java.util.List<String> removeRefs = refList(body, "remove");

                if (add.isEmpty() && remove.isEmpty() && removeRefs.isEmpty()) {
                    tagFail(player, body, "Nothing to add or remove.");
                    return;
                }

                if (add.size() > TagWorkbench.MAX_IDS || remove.size() > TagWorkbench.MAX_IDS) {
                    tagFail(player, body, "Too many at once (max " + TagWorkbench.MAX_IDS + " each).");
                    return;
                }

                boolean replace = body.has("replace") && body.get("replace").isJsonPrimitive() && body.get("replace").getAsBoolean();
                TagWorkbench.SaveResult r = TagWorkbench.save(server, target, registry, tag, add, remove, removeRefs, replace);
                skipped = r.skipped();
                String fails = skipped.isEmpty() ? "" : "; " + skipped.size() + " skipped: " + String.join(", ", skipped.subList(0, Math.min(3, skipped.size())))
                        + (skipped.size() > 3 ? ", ..." : "");

                if (r.added() + r.removed() == 0 && !r.deleted() && !r.emptied()) {
                    tagFail(player, body, "Nothing changed" + fails + ".");
                    return;
                }

                java.util.List<String> parts = new java.util.ArrayList<>();

                if (r.added() > 0)
                    parts.add("added " + r.added());

                if (r.removed() > 0)
                    parts.add("removed " + r.removed());

                what = "Tag " + where + ": " + String.join(", ", parts) + (r.deleted() ? " (file now empty, deleted)" : r.emptied() ? " (tag now empty)" : "") + fails;
            }
        } catch (IllegalStateException e) {
            tagFail(player, body, e.getMessage());
            return;
        } catch (Exception e) {
            LOG.error("Data Workbench: writing tag {} failed", tag, e);
            tagFail(player, body, "File error (see server log).");
            return;
        }

        if (!skipped.isEmpty())
            LOG.warn("Data Workbench: tag {} skipped {}", tag, skipped);

        LOG.info("Data Workbench: {} by {}", what, player.getGameProfile().getName());
        String message = what;
        afterWrite(player, body, (ok, tail) -> {
            JsonObject o = new JsonObject();
            o.addProperty("ok", ok);
            o.addProperty("saved", true);
            o.addProperty("message", message + tail + ".");
            tagReply(player, body, o, false);
        });
    }

    /**
     * Replace in recipes: body {@code {registry: item, tag, all: true | items: [ids], preview, target, mode, item?}}. The
     * items must be live members of the tag. A preview only counts ({@code repPreview}); otherwise every matching recipe
     * is written as an override at its own id (so Undo per recipe works) and the game reloads once.
     */
    private static void tagReplace(ServerPlayer player, Request request) {
        JsonObject body = body(request);

        if (!"item".equals(text(body, "mode")))
            body.addProperty("mode", "tag");

        if (!TagWorkbench.REGISTRY_ITEM.equals(registryOf(body))) {
            tagFail(player, body, "Recipes name items, so Replace in recipes works on item tags only.");
            return;
        }

        if (!DataWorkbench.mayEdit(player)) {
            tagFail(player, body, "You need permission level " + ServerConfig.dataWorkbenchPermission() + " to save files.");
            return;
        }

        if (DataWorkbench.isReloading()) {
            tagFail(player, body, "A reload is still running; try again in a moment.");
            return;
        }

        DataWorkbench.Target target = DataWorkbench.Target.byId(text(body, "target"));

        if (target == null || !target.available()) {
            tagFail(player, body, "That output is not available here.");
            return;
        }

        ResourceLocation tag = tagId(text(body, "tag"));

        if (tag == null) {
            tagFail(player, body, "Bad tag id: " + text(body, "tag") + " (like c:crops/coffee).");
            return;
        }

        body.addProperty("tag", tag.toString());
        var server = player.server;
        boolean preview = body.has("preview") && body.get("preview").isJsonPrimitive() && body.get("preview").getAsBoolean();
        java.util.Set<ResourceLocation> members = TagWorkbench.memberIds(server, TagWorkbench.REGISTRY_ITEM, tag);
        java.util.Set<ResourceLocation> items = new java.util.LinkedHashSet<>();

        if (body.has("all") && body.get("all").isJsonPrimitive() && body.get("all").getAsBoolean())
            items.addAll(members);
        else
            for (ResourceLocation id : idList(body, "items"))
                if (members.contains(id))
                    items.add(id);

        if (items.isEmpty()) {
            tagFail(player, body, "The tag has no members in the game yet: add items and let it reload first.");
            return;
        }

        if (items.size() > TagWorkbench.MAX_IDS) {
            tagFail(player, body, "The tag has " + items.size() + " members, too many to swap in recipes (max " + TagWorkbench.MAX_IDS + ").");
            return;
        }

        TagReplace.Plan plan = TagReplace.plan(server, tag, items);
        String notes = (plan.failed() > 0 ? "; " + plan.failed() + " left out (the rewrite does not decode)" : "")
                + (plan.selfResult() > 0 ? "; " + plan.selfResult() + " left out (they make one of the items)" : "")
                + (plan.matched() - plan.failed() > TagReplace.CAP ? "; only the first " + TagReplace.CAP + " are done now, run it again for the rest" : "");

        if (preview) {
            JsonObject o = new JsonObject();
            o.addProperty("ok", true);
            o.addProperty("repPreview", plan.ids().size());
            o.addProperty("message", plan.ids().isEmpty() ? "No recipe names these items" + notes + "."
                    : plan.ids().size() + " recipe" + (plan.ids().size() == 1 ? "" : "s") + " will change to take #" + tag + notes + ". Click again to confirm.");
            tagReply(player, body, o, false);
            return;
        }

        if (plan.ids().isEmpty()) {
            tagFail(player, body, "No recipe names these items" + notes + ".");
            return;
        }

        int written = 0;

        for (int i = 0; i < plan.ids().size(); i++) {
            try {
                RecipeWorkbench.save(server, target, plan.ids().get(i), plan.json().get(i));
                written++;
            } catch (Exception e) {
                LOG.error("Data Workbench: replacing in recipe {} failed", plan.ids().get(i), e);
            }
        }

        if (written == 0) {
            tagFail(player, body, "File error (see server log).");
            return;
        }

        String what = "Replaced the items with #" + tag + " in " + written + " recipe" + (written == 1 ? "" : "s") + " (" + target.label + ")";
        LOG.info("Data Workbench: {} by {}", what, player.getGameProfile().getName());
        int count = written;
        afterWrite(player, body, (ok, tail) -> {
            JsonObject o = new JsonObject();
            o.addProperty("ok", ok);
            o.addProperty("repDone", count);
            o.addProperty("message", what + tail + notes + ".");
            tagReply(player, body, o, false);
        });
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
