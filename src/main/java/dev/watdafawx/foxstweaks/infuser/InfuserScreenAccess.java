package dev.watdafawx.foxstweaks.infuser;

/**
 * Duck interface on Enchanting Infuser's {@code InfuserScreen} (see {@code mixin/InfuserScreenMixin}). Client only.
 */
public interface InfuserScreenAccess {
    /** Rebuilds the enchantment list from the menu. */
    void foxstweaks$refreshList();

    /** Hides and detaches the enchantment list, the search box and the enchant/repair buttons (infusion mode). */
    void foxstweaks$hideEnchanting();
}
