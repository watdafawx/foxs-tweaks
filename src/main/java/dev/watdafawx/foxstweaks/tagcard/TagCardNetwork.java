package dev.watdafawx.foxstweaks.tagcard;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** The editor's save: writes the expressions onto the card the player is holding. */
public final class TagCardNetwork {
    public record Save(boolean offhand, TagCardFilter filter) implements CustomPacketPayload {
        public static final Type<Save> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "tag_card_save"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Save> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, Save::offhand, TagCardFilter.STREAM_CODEC, Save::filter, Save::new);

        @Override
        public Type<Save> type() {
            return TYPE;
        }
    }

    /** A change made on a device's screen: written to the Tag Card in that menu's upgrade slots. */
    public record Installed(int containerId, TagCardFilter filter) implements CustomPacketPayload {
        public static final Type<Installed> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "tag_card_installed"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Installed> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Installed::containerId, TagCardFilter.STREAM_CODEC, Installed::filter, Installed::new);

        @Override
        public Type<Installed> type() {
            return TYPE;
        }
    }

    private TagCardNetwork() {
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("2").optional().playToServer(Installed.TYPE, Installed.CODEC, (payload, context) -> {
            var menu = context.player().containerMenu;

            if (menu.containerId != payload.containerId() || !menu.stillValid(context.player()))
                return;

            var slot = TagCards.cardSlot(menu);

            if (slot != null) {
                var card = slot.getItem().copy();
                card.set(FoxsTweaksComponents.TAG_CARD_FILTER, payload.filter());
                // Through the slot, so the device notices and rebuilds its filter.
                slot.set(card);
            }
        });
        event.registrar("2").optional().playToServer(Save.TYPE, Save.CODEC, (payload, context) -> {
            var stack = context.player().getItemInHand(payload.offhand() ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);

            if (stack.is(TagCards.TAG_CARD.get()))
                stack.set(FoxsTweaksComponents.TAG_CARD_FILTER, payload.filter());
        });
    }
}
