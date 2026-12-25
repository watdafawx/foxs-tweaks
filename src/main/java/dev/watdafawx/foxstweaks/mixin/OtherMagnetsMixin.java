package dev.watdafawx.foxstweaks.mixin;

import java.util.List;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;

import dev.watdafawx.foxstweaks.magnet.MagnetHold;

/**
 * Takes held items and orbs ({@link MagnetHold}) out of what other mods' magnets find. Most honour the
 * {@code PreventRemoteMovement} tag themselves; these do not (or only for items, not XP). One mixin for all: each has one
 * tick method that asks the level what is nearby. String targets and {@code require = 0}: any of them may be absent.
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
        "net.p3pp3rf1y.sophisticatedcore.upgrades.magnet.MagnetUpgradeWrapper"
}, remap = false)
public abstract class OtherMagnetsMixin {
    private static final String LEVEL = "Lnet/minecraft/world/level/Level;";
    private static final String BOX = "Lnet/minecraft/world/phys/AABB;";
    private static final String TEST = "Ljava/util/function/Predicate;)Ljava/util/List;";

    @ModifyExpressionValue(method = {"tickServer", "curioTick", "pickupXpOrbs", "inventoryUpdate"}, require = 0,
            at = @At(value = "INVOKE", target = LEVEL + "getEntitiesOfClass(Ljava/lang/Class;" + BOX + TEST))
    private List<Object> foxstweaks$ofClass(List<Object> found) {
        return MagnetHold.free(found);
    }

    @ModifyExpressionValue(method = {"applyEffectTick", "updateMagnet", "inventoryUpdate"}, require = 0,
            at = @At(value = "INVOKE", target = LEVEL + "getEntitiesOfClass(Ljava/lang/Class;" + BOX + ")Ljava/util/List;"))
    private List<Object> foxstweaks$ofClassAll(List<Object> found) {
        return MagnetHold.free(found);
    }

    @ModifyExpressionValue(method = {"onTickWhenActive", "tick"}, require = 0,
            at = @At(value = "INVOKE", target = LEVEL + "getEntities(Lnet/minecraft/world/entity/Entity;" + BOX + TEST))
    private List<Object> foxstweaks$entities(List<Object> found) {
        return MagnetHold.free(found);
    }

    @ModifyExpressionValue(method = "inventoryUpdate", require = 0,
            at = @At(value = "INVOKE", target = LEVEL + "getEntities(Lnet/minecraft/world/level/entity/EntityTypeTest;" + BOX + TEST))
    private List<Object> foxstweaks$byType(List<Object> found) {
        return MagnetHold.free(found);
    }
}
