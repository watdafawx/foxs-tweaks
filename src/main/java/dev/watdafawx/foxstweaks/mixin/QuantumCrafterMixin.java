package dev.watdafawx.foxstweaks.mixin;

import java.util.List;

import appeng.api.crafting.IPatternDetails.IInput;
import appeng.api.inventories.InternalInventory;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.ticking.TickRateModulation;
import appeng.api.stacks.GenericStack;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.api.upgrades.MachineUpgradesChanged;
import appeng.blockentity.grid.AENetworkedPoweredBlockEntity;
import appeng.core.definitions.AEItems;
import appeng.util.inv.AppEngInternalInventory;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.watdafawx.foxstweaks.quantum.QuantumCrafter;
import dev.watdafawx.foxstweaks.quantum.QuantumCrafters;
import dev.watdafawx.foxstweaks.quantum.QuantumOrders;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import net.pedroksl.advanced_ae.common.entities.QuantumCrafterEntity.CraftingJob;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * AdvancedAE's Quantum Crafter with AE2's Crafting Card: a sixth upgrade slot and {@link QuantumOrders} beside its own logic, which stays
 * as it is without the card. Everything is {@code require = 0} and {@link QuantumCrafters} looks whether it went in before it offers the
 * card, so another AdvancedAE costs the feature and not the game.
 */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.entities.QuantumCrafterEntity", remap = false)
public abstract class QuantumCrafterMixin implements QuantumCrafter {
    @Shadow
    @Final
    private IUpgradeInventory upgrades;
    @Shadow
    @Final
    private AppEngInternalInventory patternInv;
    @Shadow
    @Final
    private AppEngInternalInventory outputInv;
    @Shadow
    @Final
    private List<CraftingJob> craftingJobs;
    @Shadow
    @Final
    private List<Boolean> invalidPatternSlots;
    @Shadow
    @Final
    private List<Boolean> enabledPatternSlots;
    @Unique
    private QuantumOrders foxstweaks$orders;

    @Shadow
    private boolean isEnabled() {
        throw new AssertionError();
    }

    @Shadow
    private boolean hasAvailableOutputStorage(CraftingJob job) {
        throw new AssertionError();
    }

    @Shadow
    private int maximumCraftableAmount(CraftingJob job) {
        throw new AssertionError();
    }

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE",
            target = "Lappeng/api/upgrades/UpgradeInventories;forMachine(Lnet/minecraft/world/level/ItemLike;ILappeng/api/upgrades/MachineUpgradesChanged;)Lappeng/api/upgrades/IUpgradeInventory;"),
            require = 0)
    private IUpgradeInventory foxstweaks$sixthSlot(ItemLike machine, int slots, MachineUpgradesChanged changed, Operation<IUpgradeInventory> original) {
        if (!QuantumCrafters.sixthSlot())
            return original.call(machine, slots, changed);

        return original.call(machine, slots + 1, (MachineUpgradesChanged) () -> {
            changed.onUpgradesChanged();
            foxstweaks$orders().cardsChanged();
        });
    }

    @Inject(method = "<init>", at = @At("RETURN"), require = 0)
    private void foxstweaks$addOrders(CallbackInfo ci) {
        if (QuantumCrafters.sixthSlot())
            ((AENetworkedPoweredBlockEntity) (Object) this).getMainNode().addService(ICraftingRequester.class, foxstweaks$orders());
    }

    @Inject(method = "tickingRequest", at = @At("RETURN"), require = 0)
    private void foxstweaks$order(IGridNode node, int ticks, CallbackInfoReturnable<TickRateModulation> cir) {
        foxstweaks$orders().tick();
    }

    @WrapOperation(method = {"maximumCraftableAmount", "performCraft"}, at = @At(value = "INVOKE",
            target = "Lappeng/api/crafting/IPatternDetails$IInput;getPossibleInputs()[Lappeng/api/stacks/GenericStack;"), require = 0)
    private GenericStack[] foxstweaks$usableFirst(IInput input, Operation<GenericStack[]> original, @Local(argsOnly = true) CraftingJob job) {
        return foxstweaks$orders().usableFirst(job, input, original.call(input));
    }

    @Inject(method = "maximumCraftableAmount", at = @At("RETURN"), cancellable = true, require = 0)
    private void foxstweaks$turns(CraftingJob job, CallbackInfoReturnable<Integer> cir) {
        var most = cir.getReturnValueI();
        var allowed = foxstweaks$orders().allowed(job, most);

        if (allowed != most)
            cir.setReturnValue(allowed);
    }

    @Inject(method = "performCraft", at = @At("HEAD"), require = 0)
    private void foxstweaks$count(CraftingJob job, int times, CallbackInfo ci) {
        foxstweaks$orders().crafted(job, times);
    }

    /** Broken or taken down with a wrench; not called when its chunk unloads. */
    @Inject(method = "addAdditionalDrops", at = @At("HEAD"), require = 0)
    private void foxstweaks$gone(Level level, BlockPos pos, List<ItemStack> drops, CallbackInfo ci) {
        foxstweaks$orders().cancel();
    }

    @Inject(method = "saveAdditional", at = @At("TAIL"), require = 0)
    private void foxstweaks$save(CompoundTag data, HolderLookup.Provider registries, CallbackInfo ci) {
        foxstweaks$orders().save(data, registries);
    }

    @Inject(method = "loadTag", at = @At("TAIL"), require = 0)
    private void foxstweaks$load(CompoundTag data, HolderLookup.Provider registries, CallbackInfo ci) {
        if (QuantumCrafters.sixthSlot())
            foxstweaks$orders().load(data, registries);
    }

    @Override
    public QuantumOrders foxstweaks$orders() {
        if (foxstweaks$orders == null)
            foxstweaks$orders = new QuantumOrders((AENetworkedPoweredBlockEntity) (Object) this, this);

        return foxstweaks$orders;
    }

    @Override
    public InternalInventory foxstweaks$patterns() {
        return patternInv;
    }

    @Override
    public InternalInventory foxstweaks$output() {
        return outputInv;
    }

    @Override
    public List<CraftingJob> foxstweaks$jobs() {
        return craftingJobs;
    }

    @Override
    public boolean foxstweaks$valid(int slot) {
        return craftingJobs.get(slot) != null && craftingJobs.get(slot).pattern != null && !invalidPatternSlots.get(slot);
    }

    @Override
    public boolean foxstweaks$enabled(int slot) {
        return enabledPatternSlots.get(slot);
    }

    @Override
    public boolean foxstweaks$running() {
        return isEnabled();
    }

    @Override
    public boolean foxstweaks$hasCard() {
        return upgrades.isInstalled(AEItems.CRAFTING_CARD);
    }

    @Override
    public boolean foxstweaks$hasRoom(CraftingJob job) {
        return hasAvailableOutputStorage(job);
    }

    @Override
    public int foxstweaks$most(CraftingJob job) {
        return maximumCraftableAmount(job);
    }
}
