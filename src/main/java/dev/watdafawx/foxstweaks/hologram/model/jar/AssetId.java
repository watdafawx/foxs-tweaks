package dev.watdafawx.foxstweaks.hologram.model.jar;

/** A resource id without Minecraft's {@code ResourceLocation}, so this package runs in a bare JVM. */
public record AssetId(String namespace, String path) {
    /** {@code "ns:path"}; a missing namespace means {@code minecraft}, as in model files. */
    public static AssetId parse(String id) {
        int colon = id.indexOf(':');
        return colon < 0 ? new AssetId("minecraft", id) : new AssetId(id.substring(0, colon), id.substring(colon + 1));
    }

    @Override
    public String toString() {
        return this.namespace + ":" + this.path;
    }
}
