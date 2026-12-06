package dev.watdafawx.foxstweaks.infuser;

import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;

/**
 * Duck interface on Enchanting Infuser's {@code InfuserMenu} (see {@code mixin/InfuserMenuMixin}). Lets our code reach
 * the menu's private container, level access and player without a compile dependency on the Infuser.
 */
public interface InfuserMenuAccess {
    Container foxstweaks$container();

    ContainerLevelAccess foxstweaks$access();

    Player foxstweaks$player();

    int foxstweaks$enchantingCost();
}
