package dev.watdafawx.foxstweaks.client.infuser;

import dev.watdafawx.foxstweaks.client.compat.InfuserApothRecipes;
import dev.watdafawx.foxstweaks.infuser.InfuserApothNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.jetbrains.annotations.Nullable;

/**
 * Recipe viewer "+" on an infusion recipe while an Infuser is open, shared by the JEI and EMI handlers. The server does
 * the work ({@code InfuserApothServer#fill}): sliders to the recipe's minimums, input into the slot, infusion mode on.
 */
public final class InfuserFill {
    private InfuserFill() {
    }

    /** Why the fill cannot happen, or null when it can. */
    @Nullable
    public static Component check(AbstractContainerMenu menu, Object recipe) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.getConnection() == null
                || !mc.getConnection().hasChannel(InfuserApothNetwork.Fill.TYPE))
            return Component.translatable("foxstweaks.infuser.noServer");
        if (InfuserApothRecipes.idOf(mc.level, recipe) == null)
            return Component.translatable("foxstweaks.infuser.noRecipe");
        if (!InfuserApothRecipes.hasInput(mc.player, menu.getSlot(0).getItem(), recipe))
            return Component.translatable("foxstweaks.infuser.noInput");

        return null;
    }

    public static boolean fill(AbstractContainerMenu menu, Object recipe) {
        if (check(menu, recipe) != null)
            return false;

        var mc = Minecraft.getInstance();
        var id = InfuserApothRecipes.idOf(mc.level, recipe);
        int[] min = InfuserApothRecipes.minimums(recipe);
        // Show the new values at once; the server's sync follows with the clamped ones.
        dev.watdafawx.foxstweaks.infuser.InfuserSyncState.echo(menu.containerId, true, min[0], min[1], min[2]);
        InfuserClient.send(new InfuserApothNetwork.Fill(menu.containerId, id));
        return true;
    }
}
