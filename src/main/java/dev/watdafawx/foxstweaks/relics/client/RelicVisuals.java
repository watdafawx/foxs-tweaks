package dev.watdafawx.foxstweaks.relics.client;

import dev.watdafawx.foxstweaks.Config;
import dev.watdafawx.foxstweaks.relics.RelicParticles;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import top.theillusivec4.curios.api.CuriosApi;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Client-side visual suppression checks for Relics' non-particle effects (wings/halo layer,
 * full-screen post-processing shaders, Midnight Mantle sky overlay, and global relic particles).
 *
 * <p>Loaded lazily only when Relics' own client classes execute, so packs without Relics never load
 * this class.
 */
public final class RelicVisuals {
    private static final ResourceLocation RING_OF_SEVEN_DEADLY_SINS =
            ResourceLocation.fromNamespaceAndPath("relics", "ring_of_the_seven_deadly_sins");
    private static final ResourceLocation GLITCHY_MANTLE =
            ResourceLocation.fromNamespaceAndPath("relics", "glitchy_mantle");

    private RelicVisuals() {
    }

    public static boolean shouldHideWings(@Nullable LivingEntity entity) {
        if (Config.enabled(Config.HIDE_RELIC_WINGS))
            return true;
        return entity != null
                && Config.enabled(Config.RELIC_PARTICLE_TOGGLE)
                && hasHiddenEquippedRelic(entity, RING_OF_SEVEN_DEADLY_SINS);
    }

    public static boolean shouldHidePostEffect(@Nullable Object postEffect) {
        if (Config.enabled(Config.HIDE_RELIC_POST_EFFECTS))
            return true;
        if (postEffect == null || !Config.enabled(Config.RELIC_PARTICLE_TOGGLE))
            return false;
        var player = Minecraft.getInstance().player;
        if (player == null)
            return false;
        String simple = postEffect.getClass().getSimpleName();
        if ("SevenDeadlySinsPostEffect".equals(simple))
            return hasHiddenEquippedRelic(player, RING_OF_SEVEN_DEADLY_SINS);
        if ("GlitchPostEffect".equals(simple) || "EntityGlitchPostEffect".equals(simple))
            return hasHiddenEquippedRelic(player, GLITCHY_MANTLE);
        return false;
    }

    public static boolean shouldHideMidnightSky(@Nullable List<ItemStack> stacks) {
        if (Config.enabled(Config.HIDE_RELIC_POST_EFFECTS))
            return true;
        if (!Config.enabled(Config.RELIC_PARTICLE_TOGGLE) || stacks == null || stacks.isEmpty())
            return false;
        for (ItemStack stack : stacks) {
            if (!RelicParticles.isHidden(stack))
                return false;
        }
        return true;
    }

    public static boolean shouldHideRelicParticlePacket() {
        return Config.enabled(Config.HIDE_ALL_RELIC_PARTICLES);
    }

    private static boolean hasHiddenEquippedRelic(LivingEntity entity, ResourceLocation targetId) {
        if (matchesHidden(entity.getMainHandItem(), targetId) || matchesHidden(entity.getOffhandItem(), targetId))
            return true;
        for (ItemStack armor : entity.getArmorSlots()) {
            if (matchesHidden(armor, targetId))
                return true;
        }
        if (ModList.get().isLoaded("curios")) {
            return hasHiddenInCurios(entity, targetId);
        }
        return false;
    }

    private static boolean hasHiddenInCurios(LivingEntity entity, ResourceLocation targetId) {
        var opt = CuriosApi.getCuriosInventory(entity);
        if (opt.isEmpty())
            return false;
        var equipped = opt.get().getEquippedCurios();
        int slots = equipped.getSlots();
        for (int i = 0; i < slots; i++) {
            if (matchesHidden(equipped.getStackInSlot(i), targetId))
                return true;
        }
        return false;
    }

    private static boolean matchesHidden(ItemStack stack, ResourceLocation targetId) {
        if (stack.isEmpty() || !RelicParticles.isHidden(stack))
            return false;
        return targetId.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }
}
