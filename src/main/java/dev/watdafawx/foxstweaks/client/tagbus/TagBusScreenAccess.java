package dev.watdafawx.foxstweaks.client.tagbus;

/**
 * What {@code mixin/ExtendedAeTagBusScreenMixin} adds to ExtendedAE's Tag Storage Bus and Tag Export Bus screens. Only
 * plain Java types cross this line, so nothing outside the mixin ever loads an ExtendedAE class; a screen implements it
 * only when the mixin applied, which is the whole "is ExtendedAE here" check.
 */
public interface TagBusScreenAccess {
    /** The vanilla box's current text: the whitelist ({@code white}) or blacklist box. */
    String foxstweaks$filter(boolean white);

    /**
     * Sets the vanilla box through its own {@code setValue}, which filters, trims to 1024 and fires the box's responder
     * - ExtendedAE's own {@code CEAEGenericPacket("set", text, white)} to the server menu.
     */
    void foxstweaks$setFilter(boolean white, String text);

    /** True on the export bus screen. */
    boolean foxstweaks$exportBus();

    /** True when the target is a Tag Card rather than a bus, which changes the editor's wording. */
    default boolean foxstweaks$card() {
        return false;
    }
}
