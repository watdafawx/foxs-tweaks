package dev.watdafawx.foxstweaks.client.asset;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import dev.watdafawx.foxstweaks.hologram.model.jar.AssetSource;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;

/**
 * The running game's resources as a {@link dev.watdafawx.foxstweaks.hologram.model.jar.JarSource} fallback: vanilla's
 * parent models and textures, NeoForge's, and those of every installed mod and resource pack. It only answers
 * {@link #read}; listing stays with the jar being browsed.
 */
public final class GameAssetSource implements AssetSource {
    private static final int MAX_BYTES = 16 * 1024 * 1024;

    @Override
    public byte[] read(String namespace, String path) throws IOException {
        ResourceLocation id = ResourceLocation.tryBuild(namespace, path);
        if (id == null)
            return null;
        // Reading a resource off the render thread is what the game's own model loading does during a reload.
        Optional<Resource> resource = Minecraft.getInstance().getResourceManager().getResource(id);
        if (resource.isEmpty())
            return null;
        try (InputStream in = resource.get().open()) {
            byte[] bytes = in.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES)
                throw new IOException(id + " is too large");
            return bytes;
        }
    }

    @Override
    public List<String> list(String namespace, String prefix, String suffix) {
        return List.of();
    }

    @Override
    public Set<String> namespaces() {
        return Set.of();
    }

    @Override
    public void close() {
    }
}
