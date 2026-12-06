package dev.watdafawx.foxstweaks.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.watdafawx.foxstweaks.infuser.InfuserHooks;
import dev.watdafawx.foxstweaks.infuser.InfuserMenuAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.level.Level;

/**
 * Enchanting Infuser's menu, for the Apothic Enchanting integration ({@code infuser/}, {@code compat/InfuserApothServer}).
 * Targets by string, so without the Infuser Mixin skips it (the config is {@code required: false}). Against
 * Enchanting Infuser 21.1.4.
 *
 * <ul>
 *   <li>Exposes the private container, level access and player ({@link InfuserMenuAccess}).</li>
 *   <li>{@code slotsChanged} HEAD: sends our state to the player <em>before</em> the Infuser sends its enchantment list,
 *       so the client knows the treasure/extra flags when it rebuilds that list.</li>
 *   <li>{@code initializeEnchantmentMaps}: marks the menu whose list is being built, for the
 *       {@code ModEnchantmentHelper} hook (a static helper that is not told which infuser it serves).</li>
 * </ul>
 */
@Mixin(targets = "fuzs.enchantinginfuser.world.inventory.InfuserMenu", remap = false)
public abstract class InfuserMenuMixin implements InfuserMenuAccess {
    @Shadow(remap = false)
    @Final
    private Container enchantSlots;

    @Shadow(remap = false)
    @Final
    private ContainerLevelAccess levelAccess;

    @Shadow(remap = false)
    @Final
    private Player player;

    @Shadow(remap = false)
    public abstract int getEnchantingCost();

    @Override
    public Container foxstweaks$container() {
        return enchantSlots;
    }

    @Override
    public ContainerLevelAccess foxstweaks$access() {
        return levelAccess;
    }

    @Override
    public Player foxstweaks$player() {
        return player;
    }

    @Override
    public int foxstweaks$enchantingCost() {
        return getEnchantingCost();
    }

    @Inject(method = "clickMenuButton", at = @At("RETURN"), cancellable = true, remap = false)
    private void foxstweaks$infuseOnEnchantButton(Player clicker, int id, CallbackInfoReturnable<Boolean> cir) {
        if (id != 0 || cir.getReturnValue())
            return;

        if (clicker instanceof ServerPlayer serverPlayer) {
            if (InfuserHooks.tryInfuse(serverPlayer, this))
                cir.setReturnValue(true);
        } else if (InfuserHooks.clientCanInfuse) {
            var bulk = InfuserHooks.clientBulkInfuse;
            if (bulk != null && bulk.test(((AbstractContainerMenu) (Object) this).containerId))
                return;
            // Returning true on the client lets InfuserScreen forward handleInventoryButtonClick(containerId, 0).
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "getAvailablePower", at = @At("HEAD"), cancellable = true, remap = false)
    private void foxstweaks$eternaPower(Level level, BlockPos pos, CallbackInfoReturnable<Integer> cir) {
        int power = InfuserHooks.availablePower(this);
        if (power >= 0)
            cir.setReturnValue(power);
    }

    @Inject(method = "slotsChanged", at = @At("HEAD"), remap = false)
    private void foxstweaks$sync(Container container, CallbackInfo ci) {
        if (container == enchantSlots && player instanceof ServerPlayer serverPlayer)
            InfuserHooks.slotsChanged(serverPlayer, this);
    }

    @Inject(method = "initializeEnchantmentMaps", at = @At("HEAD"), remap = false)
    private void foxstweaks$beginList(Level level, CallbackInfo ci) {
        InfuserHooks.beginList((AbstractContainerMenu) (Object) this);
    }

    @Inject(method = "initializeEnchantmentMaps", at = @At("RETURN"), remap = false)
    private void foxstweaks$endList(Level level, CallbackInfo ci) {
        InfuserHooks.endList();
    }
}
