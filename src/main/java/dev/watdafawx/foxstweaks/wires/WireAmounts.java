package dev.watdafawx.foxstweaks.wires;

/**
 * "Keep in source" and "Stock in target": of a wire, and of a filter entry that has its own.
 *
 * @param keep  leave at least this many of each thing in the source box as a whole
 * @param stock fill the target box as a whole up to this many of each thing, and no further
 */
public record WireAmounts(long keep, long stock) {
    /** 10T. More does not fit the fields of the screen, and sums of it stay far from the end of a long. */
    public static final long MOST = 10_000_000_000_000L;

    /**
     * What becomes of them when a wire is turned round. The only place that decides it, for a wire and for its entries alike: each number
     * stays with its block, so they swap. "Not set" swaps like any other. Both have the same range, so twice is as before.
     *
     * @param stocks whether that wire can stock at all, see {@link Wire#canStock}. Else a number moved there would count for nothing, so
     *               both stay where they are
     */
    WireAmounts reversed(boolean stocks) {
        return stocks ? new WireAmounts(stock, keep) : this;
    }
}
