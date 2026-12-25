package dev.watdafawx.foxstweaks.mixin;

import appeng.util.prioritylist.IPartitionList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Invoker;

@Pseudo
@Mixin(targets = "appeng.parts.automation.IOBusPart", remap = false)
public interface Ae2TagCardIoBusInvoker {
    @Invoker("getFilter")
    IPartitionList foxstweaks$getFilter();
}
