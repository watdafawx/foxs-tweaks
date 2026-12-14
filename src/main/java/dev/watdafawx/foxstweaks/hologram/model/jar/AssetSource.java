package dev.watdafawx.foxstweaks.hologram.model.jar;

import java.io.Closeable;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;

/**
 * Where a mod's asset files are read from. Nothing is loaded as code: a jar is only ever read as a zip, so closing
 * the source releases everything it held.
 */
public interface AssetSource extends Closeable {
    /** The bytes of {@code assets/<namespace>/<path>}, or null when nobody has it. */
    byte[] read(String namespace, String path) throws IOException;

    /**
     * Paths relative to {@code assets/<namespace>/} that start with {@code prefix} and end with {@code suffix}, from
     * the source itself (not its fallback), sorted.
     */
    List<String> list(String namespace, String prefix, String suffix);

    /** The namespaces the source itself ships. */
    Set<String> namespaces();

    /** The parsed JSON object at that path, or null when the file is missing. */
    default JsonObject json(String namespace, String path) throws IOException {
        byte[] bytes = read(namespace, path);
        if (bytes == null)
            return null;
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (text.startsWith("﻿"))
            text = text.substring(1);
        try {
            // Like the game's GsonHelper: lenient, and only the first value counts, so a stray brace at the end of
            // a file that works in game does not lose the model here.
            JsonReader reader = new JsonReader(new StringReader(text));
            reader.setLenient(true);
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IOException(namespace + ":" + path + " is not a JSON object");
        }
    }
}
