package dev.watdafawx.foxstweaks.client;

import java.util.LinkedHashSet;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.ClientConfig;
import net.minecraft.resources.ResourceLocation;

/**
 * What the Attribute Dial remembers between openings: starred attributes, the last attribute selected, "hide unchanged" and
 * "bookmarked only". Stored in the client config; held in memory too so a dev run without a loaded config still behaves.
 */
public final class AttributeDialPrefs {
    private static final Set<String> bookmarks = new LinkedHashSet<>();
    private static String last = "";
    private static boolean hideUnchanged;
    private static boolean bookmarkedOnly;
    private static boolean loaded;

    private AttributeDialPrefs() {
    }

    /** Pulls the config values in once per game session (and again after {@link #reload()}). */
    private static void ensureLoaded() {
        if (loaded || !ClientConfig.SPEC.isLoaded())
            return;

        loaded = true;
        bookmarks.clear();
        bookmarks.addAll(ClientConfig.DIAL_BOOKMARKS.get());
        last = ClientConfig.DIAL_LAST_ATTRIBUTE.get();
        hideUnchanged = ClientConfig.DIAL_HIDE_UNCHANGED.get();
        bookmarkedOnly = ClientConfig.DIAL_BOOKMARKED_ONLY.get();
    }

    /** Forget the in-memory copy so the next read comes from the config file (used by the dev check). */
    public static void reload() {
        loaded = false;
    }

    public static boolean isBookmarked(ResourceLocation id) {
        ensureLoaded();
        return bookmarks.contains(id.toString());
    }

    public static boolean hasBookmarks() {
        ensureLoaded();
        return !bookmarks.isEmpty();
    }

    /** @return the new state */
    public static boolean toggleBookmark(ResourceLocation id) {
        ensureLoaded();
        String key = id.toString();
        boolean now = !bookmarks.remove(key);
        if (now)
            bookmarks.add(key);
        return now;
    }

    public static @Nullable ResourceLocation last() {
        ensureLoaded();
        return last.isEmpty() ? null : ResourceLocation.tryParse(last);
    }

    public static void setLast(@Nullable ResourceLocation id) {
        ensureLoaded();
        last = id == null ? "" : id.toString();
    }

    public static boolean hideUnchanged() {
        ensureLoaded();
        return hideUnchanged;
    }

    public static void setHideUnchanged(boolean value) {
        ensureLoaded();
        hideUnchanged = value;
    }

    public static boolean bookmarkedOnly() {
        ensureLoaded();
        return bookmarkedOnly;
    }

    public static void setBookmarkedOnly(boolean value) {
        ensureLoaded();
        bookmarkedOnly = value;
    }

    /** Writes the memory copy to the config file. Cheap enough to call when a screen closes. */
    public static void save() {
        if (!ClientConfig.SPEC.isLoaded())
            return;

        ClientConfig.DIAL_BOOKMARKS.set(java.util.List.copyOf(bookmarks));
        ClientConfig.DIAL_LAST_ATTRIBUTE.set(last);
        ClientConfig.DIAL_HIDE_UNCHANGED.set(hideUnchanged);
        ClientConfig.DIAL_BOOKMARKED_ONLY.set(bookmarkedOnly);
        ClientConfig.SPEC.save();
    }
}
