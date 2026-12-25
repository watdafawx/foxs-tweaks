package dev.watdafawx.foxstweaks.mixin;

import java.util.List;
import java.util.function.Predicate;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import dev.watdafawx.foxstweaks.magnet.MagnetHold;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;

/**
 * Filters what other mods' magnets find ({@link MagnetHold#free}): nothing while the holder stands in a blocked area,
 * and never a held item. One mixin for all: each has a method that asks the level what is in a box around the holder.
 * String targets and {@code require = 0}: any of them may be absent.
 */
@Pseudo
@Mixin(targets = {
        "mekanism.common.content.gear.mekasuit.ModuleMagneticAttractionUnit",
        "com.enderio.enderio.content.tools.ElectromagnetItem",
        "artifacts.effect.MagnetismMobEffect",
        "com.leclowndu93150.modular_angelring.modules.MagnetModule",
        "it.hurts.shatterbyte.reliquified_artifacts.items.charm.UniversalAttractorItem",
        "com.supermartijn642.simplemagnets.MagnetItem",
        "com.brandon3055.draconicevolution.items.tools.Magnet",
        "net.p3pp3rf1y.sophisticatedcore.upgrades.magnet.MagnetUpgradeWrapper",
        "de.ellpeck.actuallyadditions.mod.items.ItemMagnetRing",
        "reliquary.item.FortuneCoinItem",
        "net.silentchaos512.gear.gear.trait.effect.ItemMagnetTraitEffect",
        "me.desht.pneumaticcraft.common.pneumatic_armor.handlers.MagnetHandler"
}, remap = false)
public abstract class OtherMagnetsMixin {
    private static final String LEVEL = "Lnet/minecraft/world/level/Level;";
    private static final String BOX = "Lnet/minecraft/world/phys/AABB;";
    private static final String TEST = "Ljava/util/function/Predicate;)Ljava/util/List;";

    @WrapOperation(method = {"tickServer", "curioTick", "pickupXpOrbs", "pickupItems", "inventoryUpdate", "tickMagnet", "tick"},
            require = 0, at = @At(value = "INVOKE", target = LEVEL + "getEntitiesOfClass(Ljava/lang/Class;" + BOX + TEST))
    private List<Object> foxstweaks$ofClass(Level level, Class<?> type, AABB box, Predicate<?> test,
            Operation<List<Object>> original) {
        return MagnetHold.free(level, box, original.call(level, type, box, test));
    }

    @WrapOperation(method = {"applyEffectTick", "updateMagnet", "inventoryUpdate", "inventoryTick", "scanForEntitiesInRange",
            "pickupItems", "pickupXp"}, require = 0,
            at = @At(value = "INVOKE", target = LEVEL + "getEntitiesOfClass(Ljava/lang/Class;" + BOX + ")Ljava/util/List;"))
    private List<Object> foxstweaks$ofClassAll(Level level, Class<?> type, AABB box, Operation<List<Object>> original) {
        return MagnetHold.free(level, box, original.call(level, type, box));
    }

    @WrapOperation(method = {"onTickWhenActive", "tick"}, require = 0,
            at = @At(value = "INVOKE", target = LEVEL + "getEntities(Lnet/minecraft/world/entity/Entity;" + BOX + TEST))
    private List<Object> foxstweaks$entities(Level level, Entity except, AABB box, Predicate<?> test,
            Operation<List<Object>> original) {
        return MagnetHold.free(level, box, original.call(level, except, box, test));
    }

    @WrapOperation(method = "inventoryUpdate", require = 0,
            at = @At(value = "INVOKE", target = LEVEL + "getEntities(Lnet/minecraft/world/level/entity/EntityTypeTest;" + BOX + TEST))
    private List<Object> foxstweaks$byType(Level level, EntityTypeTest<?, ?> type, AABB box, Predicate<?> test,
            Operation<List<Object>> original) {
        return MagnetHold.free(level, box, original.call(level, type, box, test));
    }
}
