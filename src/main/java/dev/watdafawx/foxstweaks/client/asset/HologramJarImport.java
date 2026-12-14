package dev.watdafawx.foxstweaks.client.asset;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;

import dev.watdafawx.foxstweaks.hologram.model.ModelData;
import dev.watdafawx.foxstweaks.hologram.model.jar.JarImporter;
import dev.watdafawx.foxstweaks.hologram.model.jar.JarImporters;
import dev.watdafawx.foxstweaks.hologram.model.jar.JarSource;
import net.minecraft.client.Minecraft;

/**
 * One mod jar open for the library's jar browser. Everything that touches the jar (indexing, listing, building)
 * runs on this browser's own worker thread, one task at a time, so {@link #close} can never pull the zip out from
 * under a build. The jar is only read as a zip, never loaded as code; closing drops every byte it held.
 */
public final class HologramJarImport {
    /** What one importer offers from this jar. */
    public record Category(JarImporter importer, List<JarImporter.Entry> entries) {
        public String label() {
            return this.importer.category();
        }
    }

    /** A built model, ready to upload. */
    public record Built(byte[] bytes, String animation, List<String> warnings, int triangles) {
    }

    /** The server refuses uploads that begin closer together than this; we keep a whole second. */
    private static final long UPLOAD_GAP_MS = 1000;
    private static long lastUpload;

    private final ExecutorService worker;
    private final String name;
    private JarSource source;
    private List<Category> categories = List.of();
    private volatile boolean closed;

    private HologramJarImport(Path jar) {
        String file = jar.getFileName().toString();
        this.name = file.toLowerCase(Locale.ROOT).endsWith(".jar") ? file.substring(0, file.length() - 4) : file;
        this.worker = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "FoxsTweaks jar import");
            t.setDaemon(true);
            return t;
        });
    }

    /** Opens and lists {@code jar} off the render thread; exactly one callback runs, on the client thread. */
    public static HologramJarImport open(Path jar, Consumer<HologramJarImport> ready, Consumer<String> failed) {
        HologramJarImport browser = new HologramJarImport(jar);
        browser.run(() -> {
            JarSource source = new JarSource(jar, new GameAssetSource());
            browser.source = source;
            List<Category> out = new ArrayList<>();
            for (JarImporter importer : JarImporters.ALL) {
                try {
                    List<JarImporter.Entry> entries = importer.list(source);
                    if (!entries.isEmpty())
                        out.add(new Category(importer, List.copyOf(entries)));
                } catch (IOException | RuntimeException e) {
                    // One importer failing on an odd jar should not hide what the others found.
                }
            }
            browser.categories = List.copyOf(out);
            Minecraft.getInstance().execute(() -> {
                if (!browser.closed)
                    ready.accept(browser);
            });
        }, failed);
        return browser;
    }

    public String name() {
        return this.name;
    }

    /** Set before {@code ready} runs, never changed after. */
    public List<Category> categories() {
        return this.categories;
    }

    /** Builds one entry off the render thread; one callback runs on the client thread unless the jar closed first. */
    public void build(Category category, JarImporter.Entry entry, String variant, int tint, Consumer<Built> done,
                      Consumer<String> failed) {
        run(() -> {
            JarImporter.Result result = category.importer().build(this.source, entry, variant, tint);
            ModelData model = result.model();
            byte[] bytes = model.encode();
            Built built = new Built(bytes, result.animation(), result.warnings(), model.triangleCount());
            Minecraft.getInstance().execute(() -> {
                if (!this.closed)
                    done.accept(built);
            });
        }, failed);
    }

    private interface Task {
        void run() throws Exception;
    }

    private void run(Task task, Consumer<String> failed) {
        try {
            this.worker.execute(() -> {
                if (this.closed)
                    return;
                try {
                    task.run();
                } catch (Exception | OutOfMemoryError e) {
                    String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                    Minecraft.getInstance().execute(() -> {
                        if (!this.closed)
                            failed.accept(message);
                    });
                }
            });
        } catch (RejectedExecutionException e) {
            failed.accept("The jar is closed");
        }
    }

    /** Releases the jar after any task in flight; callbacks still queued are dropped. Safe to call twice. */
    public void close() {
        if (this.closed)
            return;
        this.closed = true;
        this.worker.execute(() -> {
            JarSource s = this.source;
            this.source = null;
            this.categories = List.of();
            if (s != null) {
                try {
                    s.close();
                } catch (IOException ignored) {
                    // nothing left to do with it
                }
            }
        });
        this.worker.shutdown();
    }

    /** Milliseconds until the next upload may begin. */
    public static long uploadWait() {
        return Math.max(0, lastUpload + UPLOAD_GAP_MS - System.currentTimeMillis());
    }

    public static void uploaded() {
        lastUpload = System.currentTimeMillis();
    }
}
