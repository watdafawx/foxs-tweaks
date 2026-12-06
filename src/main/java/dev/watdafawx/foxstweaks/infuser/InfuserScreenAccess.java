package dev.watdafawx.foxstweaks.infuser;

/**
 * Duck interface on Enchanting Infuser's {@code InfuserScreen} (see {@code mixin/InfuserScreenMixin}). Client only.
 */
public interface InfuserScreenAccess {
    /** Rebuilds the enchantment list from the menu. */
    void foxstweaks$refreshList();
}
