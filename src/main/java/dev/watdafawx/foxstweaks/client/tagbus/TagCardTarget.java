package dev.watdafawx.foxstweaks.client.tagbus;

import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.tagcard.TagCardFilter;
import dev.watdafawx.foxstweaks.tagcard.TagCardNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.neoforged.neoforge.network.PacketDistributor;

/** The tag editor pointed at a Tag Card in the player's hand instead of an ExtendedAE bus screen. */
public final class TagCardTarget implements TagBusScreenAccess {
    private final InteractionHand hand;

    private TagCardTarget(InteractionHand hand) {
        this.hand = hand;
    }

    public static void open(InteractionHand hand) {
        Minecraft.getInstance().setScreen(new TagBusEditorScreen(null, new TagCardTarget(hand)));
    }

    private TagCardFilter filter() {
        return Minecraft.getInstance().player.getItemInHand(hand)
                .getOrDefault(FoxsTweaksComponents.TAG_CARD_FILTER, TagCardFilter.EMPTY);
    }

    @Override
    public String foxstweaks$filter(boolean white) {
        return white ? filter().include() : filter().exclude();
    }

    @Override
    public void foxstweaks$setFilter(boolean white, String text) {
        var old = filter();
        var now = white ? old.withExpressions(text, old.exclude()) : old.withExpressions(old.include(), text);
        Minecraft.getInstance().player.getItemInHand(hand).set(FoxsTweaksComponents.TAG_CARD_FILTER, now);
        PacketDistributor.sendToServer(new TagCardNetwork.Save(hand == InteractionHand.OFF_HAND, now));
    }

    @Override
    public boolean foxstweaks$exportBus() {
        return false;
    }

    @Override
    public boolean foxstweaks$card() {
        return true;
    }
}
