package dev.watdafawx.foxstweaks.tagpattern;

import java.util.Optional;

import appeng.api.crafting.PatternDetailsHelper;
import appeng.menu.AEBaseMenu;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Tag Patterns: one encoded AE2 pattern that stands for every item of a tag. Only loaded with AE2 installed. */
public final class TagPatterns {
    /**
     * The editor's save: sets, or with an empty rule removes, the rule. With a negative {@code containerId} on the pattern
     * held in {@code slot} (an {@link InteractionHand}), else on the one in that slot of the open AE2 terminal.
     */
    public record Save(int containerId, int slot, Optional<TagPatternRule> rule) implements CustomPacketPayload {
        public static final Type<Save> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "tag_pattern_save"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Save> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Save::containerId,
                ByteBufCodecs.VAR_INT, Save::slot,
                ByteBufCodecs.optional(TagPatternRule.STREAM_CODEC), Save::rule, Save::new);

        @Override
        public Type<Save> type() {
            return TYPE;
        }
    }

    private TagPatterns() {
    }

    public static void init(IEventBus modBus) {
        modBus.addListener(TagPatterns::register);

        if (FMLEnvironment.dist.isClient())
            dev.watdafawx.foxstweaks.client.tagpattern.TagPatternClient.init(modBus);
    }

    private static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("3").optional().playToServer(Save.TYPE, Save.CODEC, (payload, context) -> {
            var player = context.player();

            if (payload.containerId() < 0) {
                var hand = payload.slot() == 1 ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
                apply(player.getItemInHand(hand), payload.rule());
                return;
            }

            // Any AE2 menu: AE2's encoding terminals, and WCWT, which keeps new patterns in a cache of its own.
            if (!(player.containerMenu instanceof AEBaseMenu menu) || menu.containerId != payload.containerId()
                    || !menu.stillValid(player) || payload.slot() < 0 || payload.slot() >= menu.slots.size())
                return;

            var slot = menu.slots.get(payload.slot());

            if (!slot.mayPickup(player))
                return;

            var stack = slot.getItem().copy();

            if (apply(stack, payload.rule()))
                slot.set(stack);
        });
    }

    private static boolean apply(ItemStack stack, Optional<TagPatternRule> rule) {
        if (!PatternDetailsHelper.isEncodedPattern(stack))
            return false;

        if (rule.isPresent())
            stack.set(FoxsTweaksComponents.TAG_PATTERN, rule.get());
        else
            stack.remove(FoxsTweaksComponents.TAG_PATTERN);

        return true;
    }
}
