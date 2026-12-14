package dev.watdafawx.foxstweaks.hologram.model.jar;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/**
 * The assets of one mod jar (and of the jars nested in its {@code META-INF/jarjar}), with an optional fallback for
 * what it does not ship itself, normally vanilla's.
 */
public final class JarSource implements AssetSource {
    private static final int MAX_ENTRY_BYTES = 16 * 1024 * 1024;
    private static final int MAX_NESTED_BYTES = 64 * 1024 * 1024;

    private final ZipFile zip;
    private final AssetSource fallback;
    /** {@code assets/...} files of nested jars, which cannot be read in place, by name. */
    private final TreeMap<String, byte[]> nested = new TreeMap<>();
    private final TreeSet<String> names = new TreeSet<>();

    /** The fallback stays open when this source closes: the caller owns it. */
    public JarSource(Path jar, AssetSource fallback) throws IOException {
        this.zip = new ZipFile(jar.toFile());
        this.fallback = fallback;
        try {
            index();
        } catch (IOException | RuntimeException e) {
            this.zip.close();
            throw e;
        }
    }

    private void index() throws IOException {
        int nestedBytes = 0;
        for (ZipEntry entry : Collections.list(this.zip.entries())) {
            String name = entry.getName();
            if (entry.isDirectory())
                continue;
            if (name.startsWith("assets/")) {
                this.names.add(name);
            } else if (name.startsWith("META-INF/jarjar/") && name.endsWith(".jar")) {
                try (ZipInputStream in = new ZipInputStream(this.zip.getInputStream(entry))) {
                    for (ZipEntry inner = in.getNextEntry(); inner != null; inner = in.getNextEntry()) {
                        String innerName = inner.getName();
                        if (inner.isDirectory() || !innerName.startsWith("assets/"))
                            continue;
                        byte[] bytes = readCapped(in, innerName);
                        nestedBytes += bytes.length;
                        if (nestedBytes > MAX_NESTED_BYTES)
                            return;
                        this.nested.put(innerName, bytes);
                        this.names.add(innerName);
                    }
                }
            }
        }
    }

    private static byte[] readCapped(InputStream in, String name) throws IOException {
        byte[] bytes = in.readNBytes(MAX_ENTRY_BYTES + 1);
        if (bytes.length > MAX_ENTRY_BYTES)
            throw new IOException(name + " is too large");
        return bytes;
    }

    @Override
    public byte[] read(String namespace, String path) throws IOException {
        String name = "assets/" + namespace + "/" + path;
        ZipEntry entry = this.zip.getEntry(name);
        if (entry != null) {
            try (InputStream in = this.zip.getInputStream(entry)) {
                return readCapped(in, name);
            }
        }
        byte[] bytes = this.nested.get(name);
        if (bytes != null)
            return bytes;
        return this.fallback == null ? null : this.fallback.read(namespace, path);
    }

    @Override
    public List<String> list(String namespace, String prefix, String suffix) {
        String root = "assets/" + namespace + "/";
        String from = root + prefix;
        List<String> out = new ArrayList<>();
        for (String name : this.names.tailSet(from)) {
            if (!name.startsWith(from))
                break;
            if (name.endsWith(suffix))
                out.add(name.substring(root.length()));
        }
        return out;
    }

    @Override
    public Set<String> namespaces() {
        Set<String> out = new TreeSet<>();
        for (String name : this.names) {
            int slash = name.indexOf('/', 7);
            if (slash > 7)
                out.add(name.substring(7, slash));
        }
        return out;
    }

    @Override
    public void close() throws IOException {
        this.nested.clear();
        this.names.clear();
        this.zip.close();
    }
}
