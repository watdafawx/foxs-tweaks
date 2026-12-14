package dev.watdafawx.foxstweaks.client;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import dev.watdafawx.foxstweaks.client.asset.HologramAssets;
import dev.watdafawx.foxstweaks.hologram.HologramLayer;
import dev.watdafawx.foxstweaks.hologram.HologramLight;
import dev.watdafawx.foxstweaks.hologram.HologramNetwork;
import dev.watdafawx.foxstweaks.hologram.HologramStates;
import dev.watdafawx.foxstweaks.hologram.asset.AssetFrames;
import dev.watdafawx.foxstweaks.hologram.asset.AssetLimits;
import dev.watdafawx.foxstweaks.hologram.asset.AssetPayload;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * The Creator's "Freeze to model": bakes block parts ({@link HologramBlockBaker}), uploads the models one at a time and
 * only then, in one undo step, turns each part whose upload the server accepted into a MODEL part.
 */
final class HologramFreeze {
    /** Uploads are started at most once a second, so a late refusal of one cannot be taken for the next one's. */
    private static final long UPLOAD_GAP_MS = 1100L;
    private static final int MAX_ATTEMPTS = 8;

    /** The editor with a run under way. A run whose editor was closed (or lost its server) blocks nobody else. */
    private static HologramScreen busy;
    private static long lastUpload;

    private final HologramScreen editor;
    private final Consumer<String> toast;
    private final ClientLevel level = Minecraft.getInstance().level;
    private final List<Item> items = new ArrayList<>();
    /** Model hash to asset id, for every upload the server accepted. Equal blocks are sent once. */
    private final Map<String, String> accepted = new HashMap<>();
    private final List<String> problems = new ArrayList<>();
    private int attempts;

    private record Item(HologramLayer source, String blockName, byte[] bytes, String hash, List<String> leftOut) {
    }

    private HologramFreeze(HologramScreen editor, Consumer<String> toast) {
        this.editor = editor;
        this.toast = toast;
    }

    static boolean running(HologramScreen editor) {
        return busy == editor;
    }

    /** Freezes the BLOCK parts among {@code uids}; everything else in the list is ignored. */
    static void start(HologramScreen editor, List<String> uids, Consumer<String> toast) {
        if (running(editor)) {
            toast.accept("Already freezing");
            return;
        }
        if (!HologramAssets.available()) {
            toast.accept("This server can't store models");
            return;
        }
        HologramFreeze job = new HologramFreeze(editor, toast);
        job.bake(uids);
        if (job.items.isEmpty()) {
            job.report(0);
            return;
        }
        busy = editor;
        toast.accept("Freezing: uploading " + (job.items.size() == 1 ? "the model" : job.items.size() + " models") + "…");
        job.upload(0);
    }

    private void bake(List<String> uids) {
        List<HologramLayer> layers = this.editor.creatorLayers();
        int room = HologramNetwork.MAX_MODEL_LAYERS - models(layers);
        int over = 0;
        for (int i = 0; i < layers.size(); i++) {
            HologramLayer layer = layers.get(i);
            if (layer.kind() != HologramLayer.Kind.BLOCK || !uids.contains(layer.uid()))
                continue;
            if (this.items.size() >= room) {
                over++;
                continue;
            }
            var result = HologramBlockBaker.bake(this.editor.creatorId(), i, this.editor.creatorPos(), layer);
            if (result.model() == null) {
                this.problems.add(layer.shortName() + ": " + result.problem());
                continue;
            }
            try {
                byte[] bytes = result.model().encode();
                if (bytes.length > AssetLimits.MAX_BYTES)
                    throw new IOException("The model is too large");
                var state = HologramStates.resolve(layer.id(), layer.props());
                this.items.add(new Item(layer, state.getBlock().getName().getString(), bytes, AssetFrames.hash(bytes),
                        result.leftOut()));
            } catch (IOException e) {
                this.problems.add(layer.shortName() + ": " + e.getMessage());
            }
        }
        if (over > 0)
            this.problems.add((over == 1 ? "1 block was" : over + " blocks were") + " skipped: a hologram holds at most "
                    + HologramNetwork.MAX_MODEL_LAYERS + " model parts");
    }

    private static int models(List<HologramLayer> layers) {
        int count = 0;
        for (HologramLayer layer : layers)
            if (layer.kind() == HologramLayer.Kind.MODEL)
                count++;
        return count;
    }

    private boolean abandoned() {
        return this.editor.creatorClosed() || Minecraft.getInstance().level != this.level;
    }

    private void upload(int index) {
        if (abandoned()) {
            finish();
            return;
        }
        while (index < this.items.size() && this.accepted.containsKey(this.items.get(index).hash()))
            index++;
        if (index >= this.items.size()) {
            finish();
            return;
        }
        int at = index;
        long wait = lastUpload + UPLOAD_GAP_MS - System.currentTimeMillis();
        if (wait > 0) {
            later(wait, () -> upload(at));
            return;
        }
        Item item = this.items.get(at);
        String path = item.source().id().replace(':', '_').replace('/', '_').toLowerCase(Locale.ROOT);
        try {
            HologramAssets.uploadBytes("Frozen/" + path, item.bytes(), AssetPayload.MODE_MODEL,
                    new HologramAssets.UploadListener() {
                        @Override
                        public void progress(int percent, String stage) {
                        }

                        @Override
                        public void done(boolean ok, String message) {
                            HologramFreeze.this.uploaded(at, ok, message);
                        }
                    });
            lastUpload = System.currentTimeMillis();
        } catch (IOException e) {
            // Another upload holds the channel.
            retry(at, e.getMessage());
        }
    }

    private void uploaded(int index, boolean ok, String message) {
        if (ok) {
            this.accepted.put(this.items.get(index).hash(), message);
            this.attempts = 0;
            upload(index + 1);
            return;
        }
        String low = message == null ? "" : message.toLowerCase(Locale.ROOT);
        if (low.contains("rate limit") || low.contains("in progress")) {
            retry(index, message);
            return;
        }
        // Permission, quota, disconnect: the next one would be refused the same way.
        this.problems.add("Upload refused: " + message);
        finish();
    }

    private void retry(int index, String why) {
        if (++this.attempts >= MAX_ATTEMPTS) {
            this.problems.add("Upload failed: " + why);
            finish();
            return;
        }
        later(UPLOAD_GAP_MS, () -> upload(index));
    }

    private static void later(long millis, Runnable action) {
        CompletableFuture.delayedExecutor(millis, TimeUnit.MILLISECONDS)
                .execute(() -> Minecraft.getInstance().execute(action));
    }

    /** Swaps in every accepted model, as one undo step. */
    private void finish() {
        if (busy == this.editor)
            busy = null;
        if (abandoned()) {
            chat("Freeze to model: the editor was closed first, so the hologram was not changed", ChatFormatting.YELLOW);
            return;
        }
        int done = 0;
        for (Item item : this.items) {
            String asset = this.accepted.get(item.hash());
            if (asset == null)
                continue;
            List<HologramLayer> layers = this.editor.creatorLayers();
            int index = indexOf(layers, item.source());
            if (index < 0 || models(layers) >= HologramNetwork.MAX_MODEL_LAYERS) {
                this.problems.add(item.source().shortName() + ": changed while uploading, so it was left as a block");
                continue;
            }
            if (done == 0)
                this.editor.creatorPushUndo();
            this.editor.creatorUpdateLayerOnly(index, layer -> frozen(layer, asset, item.blockName()));
            done++;
        }
        report(done);
    }

    /** The part with {@code source}'s uid, if it still shows the block that was baked. */
    private static int indexOf(List<HologramLayer> layers, HologramLayer source) {
        for (int i = 0; i < layers.size(); i++) {
            HologramLayer layer = layers.get(i);
            if (layer.uid().equals(source.uid()))
                return layer.kind() == HologramLayer.Kind.BLOCK && layer.id().equals(source.id())
                        && layer.props().equals(source.props()) && layer.data().equals(source.data()) ? i : -1;
        }
        return -1;
    }

    /** Same part (place, motion, effects, group, timeline tracks), new content. Only the light settings stay in props. */
    private static HologramLayer frozen(HologramLayer layer, String asset, String blockName) {
        HologramLayer out = layer.withContent(HologramLayer.Kind.MODEL, asset, HologramLight.pick(layer.props()),
                new CompoundTag());
        return out.name().isEmpty() ? out.withName(blockName) : out;
    }

    /** A short line in the editor; what was left out or failed goes to chat, where it can be read later. */
    private void report(int done) {
        List<String> notes = new ArrayList<>(this.problems);
        if (done > 0)
            for (Item item : this.items)
                if (!item.leftOut().isEmpty() && this.accepted.containsKey(item.hash()))
                    notes.add(item.blockName() + ", left out: " + String.join("; ", item.leftOut()));
        for (String note : notes)
            chat("Freeze to model: " + note, ChatFormatting.YELLOW);

        if (done > 0)
            this.toast.accept("Frozen to model" + (notes.isEmpty() ? " (Ctrl+Z undoes)" : "; some things differ, see chat"));
        else if (!this.problems.isEmpty())
            this.toast.accept(this.problems.get(0));
        else
            this.toast.accept("No block to freeze");
    }

    private static void chat(String text, ChatFormatting colour) {
        var player = Minecraft.getInstance().player;
        if (player != null)
            player.displayClientMessage(Component.literal(text).withStyle(colour), false);
    }
}
