package dev.watdafawx.foxstweaks.client.search;

import org.jetbrains.annotations.Nullable;

/** Every {@code EditBox}, through {@code EditBoxSearchAssistMixin}: the correction it currently offers. */
public interface DidYouMeanBox {
    /** The whole query with its misspelled words fixed, or null when there is nothing to offer. */
    @Nullable String foxstweaks$didYouMean();
}
