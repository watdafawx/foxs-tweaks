package dev.watdafawx.foxstweaks.client.wires;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import dev.watdafawx.foxstweaks.ClientConfig;
import dev.watdafawx.foxstweaks.client.FoxsTweaksKeys;
import dev.watdafawx.foxstweaks.wires.WireNetwork;
import dev.watdafawx.foxstweaks.wires.WireNetwork.Networks;
import dev.watdafawx.foxstweaks.wires.WireSnapshot;
import dev.watdafawx.foxstweaks.wires.node.WireNodeItem;
import dev.watdafawx.foxstweaks.wires.node.WireToolItem;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/** The client half outside the chart: opens it, knows the player's networks, and decides when node frames show. */
public final class WiresClient {
    private static Networks networks = new Networks(List.of(), Optional.empty());

    public static void init(IEventBus modBus) {
        WireNetwork.onSnapshot = WiresClient::receive;
        WireNetwork.onNetworks = value -> {
            networks = value;

            if (chart() instanceof WiresScreen screen)
                screen.networksChanged();
        };
        WireNetwork.onNotice = WiresClient::notice;
        WireHandClient.init(modBus);
        WireNetwork.onBoxes = (network, boxes) -> {
            if (chart() instanceof WiresScreen screen)
                screen.boxes(network, boxes);
        };
        WireNetwork.onSlots = slots -> {
            if (chart() instanceof WiresScreen screen)
                screen.slots(slots);
        };
        WireNetwork.onPicking = WirePick::receive;
        WirePick.init();
        WireNetwork.onStored = levels -> {
            if (chart() instanceof WiresScreen screen)
                screen.stored(levels);
        };
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> networks = new Networks(List.of(), Optional.empty()));
        NeoForge.EVENT_BUS.addListener(WiresClient::tooltip);
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> {
            while (FoxsTweaksKeys.WIRE_FRAMES.consumeClick())
                if (Minecraft.getInstance().player != null)
                    notice(nextFrames());
        });
    }

    /** The open chart, also below the window with a wire's settings. */
    static @Nullable WiresScreen chart() {
        return switch (Minecraft.getInstance().screen) {
            case WiresScreen chart -> chart;
            case WireSettingsScreen settings -> settings.devChart();
            case null, default -> null;
        };
    }

    private static void receive(WireSnapshot snapshot) {
        var mc = Minecraft.getInstance();

        if (chart() instanceof WiresScreen screen)
            screen.update(snapshot);
        else if (snapshot.open())
            mc.setScreen(new WiresScreen(snapshot));
    }

    private static void notice(Component text) {
        var mc = Minecraft.getInstance();

        if (chart() instanceof WiresScreen screen)
            screen.notice(text);
        else if (mc.player != null)
            mc.player.displayClientMessage(text, true);
    }

    /** The networks this player may edit. */
    public static List<Networks.Entry> networks() {
        return networks.all();
    }

    public static @Nullable Networks.Entry network(@Nullable UUID id) {
        for (var entry : networks.all())
            if (entry.id().equals(id))
                return entry;

        return null;
    }

    /** The one the player's wire items work with, or null. */
    static @Nullable Networks.Entry current() {
        return network(networks.current().orElse(null));
    }

    // ---- frames

    public static ClientConfig.WireFrames frames() {
        return ClientConfig.SPEC.isLoaded() ? ClientConfig.WIRE_FRAMES.get() : ClientConfig.WireFrames.HOLDING;
    }

    /** Steps to the next setting and says which it is. */
    static Component nextFrames() {
        var all = ClientConfig.WireFrames.values();
        ClientConfig.WIRE_FRAMES.set(all[(frames().ordinal() + 1) % all.length]);
        ClientConfig.WIRE_FRAMES.save();
        return framesText();
    }

    static Component framesText() {
        return Component.translatable("foxstweaks.wires.frames", frames().getTranslatedName());
    }

    /** @param hidden the node's own switch: then its frame needs a wire item in hand */
    public static boolean showsFrame(Player player, boolean hidden) {
        return switch (frames()) {
            case NEVER -> false;
            case ALWAYS -> !hidden || holding(player);
            case HOLDING -> holding(player);
        };
    }

    private static boolean holding(Player player) {
        return isWireItem(player.getMainHandItem()) || isWireItem(player.getOffhandItem());
    }

    private static boolean isWireItem(ItemStack stack) {
        return stack.getItem() instanceof WireToolItem || stack.getItem() instanceof WireNodeItem;
    }

    /** Which network a wire item works with. */
    private static void tooltip(ItemTooltipEvent event) {
        var current = isWireItem(event.getItemStack()) ? network(networks.current().orElse(null)) : null;

        if (current != null)
            event.getToolTip().add(1, Component.translatable("foxstweaks.wires.carries",
                    Component.literal(current.name()).withStyle(s -> s.withColor(current.color().getTextColor()))).withStyle(ChatFormatting.GRAY));
    }

    private WiresClient() {
    }
}
