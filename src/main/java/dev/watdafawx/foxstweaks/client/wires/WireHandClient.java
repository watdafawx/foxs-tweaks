package dev.watdafawx.foxstweaks.client.wires;

import java.util.HashSet;
import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.platform.InputConstants;

import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.WireNetwork;
import dev.watdafawx.foxstweaks.wires.WireView;
import dev.watdafawx.foxstweaks.wires.node.WireNodeItem;
import dev.watdafawx.foxstweaks.wires.node.WireToolItem;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The Wire Tool in the player's hand: Shift+scroll, one action per press of a button, and the line above the action bar that always says
 * which network, which held node, which direction and which kind. Results of clicks come from the server as action bar messages.
 */
public final class WireHandClient {
    private static WireView.Hand hand = new WireView.Hand(Optional.empty());
    /** Only this side changes it; the server is told. Null: Auto. */
    private static @Nullable Kind kind;
    /** Set by a press of the button. The game repeats a held button, which would place, open the chart, or turn the direction again. */
    private static boolean freshUse, freshAttack;

    static void init(IEventBus modBus) {
        WireNetwork.onHand = value -> hand = value;
        WireNetwork.onLinks = WireLines::receive;
        modBus.addListener((RegisterGuiLayersEvent event) -> event.registerAbove(VanillaGuiLayers.OVERLAY_MESSAGE,
                ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "wire_tool"), WireHandClient::draw));
        NeoForge.EVENT_BUS.addListener(WireLines::render);
        NeoForge.EVENT_BUS.addListener(WireHandClient::scroll);
        NeoForge.EVENT_BUS.addListener(WireHandClient::click);
        NeoForge.EVENT_BUS.addListener((InputEvent.MouseButton.Pre event) -> {
            if (event.getAction() == InputConstants.PRESS)
                pressed(InputConstants.Type.MOUSE.getOrCreate(event.getButton()));
        });
        NeoForge.EVENT_BUS.addListener((InputEvent.Key event) -> {
            if (event.getAction() == InputConstants.PRESS)
                pressed(InputConstants.getKey(event.getKey(), event.getScanCode()));
        });
        // Also for what presses keys without these events, like a controller mod.
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Pre event) -> {
            var options = Minecraft.getInstance().options;
            freshUse |= !options.keyUse.isDown();
            freshAttack |= !options.keyAttack.isDown();
        });
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            hand = new WireView.Hand(Optional.empty());
            kind = null;
            WireLines.receive(WireView.Links.NONE);
        });
    }

    private static void pressed(InputConstants.Key key) {
        var options = Minecraft.getInstance().options;
        freshUse |= options.keyUse.getKey().equals(key);
        freshAttack |= options.keyAttack.getKey().equals(key);
    }

    private static void click(InputEvent.InteractionKeyMappingTriggered event) {
        var player = Minecraft.getInstance().player;

        if (player == null || !(player.getItemInHand(event.getHand()).getItem() instanceof WireToolItem) || !event.isUseItem() && !event.isAttack())
            return;

        if (event.isUseItem() ? freshUse : freshAttack) {
            if (event.isUseItem())
                freshUse = false;
            else
                freshAttack = false;

            return;
        }

        event.setSwingHand(false);
        event.setCanceled(true);
    }

    private static void scroll(InputEvent.MouseScrollingEvent event) {
        var player = Minecraft.getInstance().player;
        var way = event.getScrollDeltaY() != 0 ? event.getScrollDeltaY() : event.getScrollDeltaX();

        if (player == null || way == 0 || player.isSpectator() || !player.isShiftKeyDown() || !(player.getMainHandItem().getItem() instanceof WireToolItem)
                || !Minecraft.getInstance().getConnection().hasChannel(WireView.Choose.TYPE))
            return;

        var all = Kind.usable();
        var at = Math.floorMod(all.indexOf(kind) + 1 + (way < 0 ? 1 : -1), all.size() + 1);
        kind = at == 0 ? null : all.get(at - 1);
        PacketDistributor.sendToServer(new WireView.Choose(Optional.ofNullable(kind)));
        event.setCanceled(true);
    }

    static Optional<WireView.Held> held() {
        return hand.held();
    }

    static @Nullable Kind kind() {
        return kind;
    }

    /** The block under the crosshair, or null. */
    static @Nullable BlockHitResult aimed() {
        return Minecraft.getInstance().hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK ? hit : null;
    }

    // ---- the line

    private static MutableComponent text(String key, Object... args) {
        return Component.translatable("foxstweaks.wires.hand." + key, args);
    }

    /** The whole state in one line, or null without the tool in hand. */
    public static @Nullable Component state() {
        var mc = Minecraft.getInstance();

        if (mc.player == null || !WireView.holdsTool(mc.player))
            return null;

        var held = hand.held().orElse(null);
        var net = held != null ? WiresClient.network(held.network()) : WiresClient.current();
        var line = net == null ? text("no_network") : Component.literal(net.name()).withStyle(s -> s.withColor(net.color().getTextColor()));
        line.append(dot()).append(held == null ? aimedText() : text(held.sends() ? "state.sends" : "state.takes", held.name()).withStyle(s -> s.withColor(WireChart.PULL)));
        line.append(dot()).append(text("state.kind", kind == null ? text("word.auto")
                : text("word." + WireLook.lower(kind)).withStyle(s -> s.withColor(WireChart.KIND[kind.ordinal()]))).withStyle(ChatFormatting.WHITE));
        var only = mc.player.getMainHandItem().getItem() instanceof WireToolItem ? mc.player.getOffhandItem() : ItemStack.EMPTY;

        var tier = Tier.of(only);

        if (held != null && tier != null)
            line.append(dot()).append(text("state.tier", tier.title()).withStyle(s -> s.withColor(WireLook.color(tier))));
        else if (held != null && (kind == null || kind.filterable()) && !only.isEmpty() && !(only.getItem() instanceof WireNodeItem))
            line.append(dot()).append(text("state.only", only.getHoverName()).withStyle(ChatFormatting.WHITE));

        return line;
    }

    private static Component dot() {
        return Component.literal(" \u00b7 ").withStyle(ChatFormatting.GRAY);
    }

    /** With nothing held: what the node under the crosshair does. */
    private static Component aimedText() {
        var hit = aimed();
        var box = hit == null ? null : WireLines.boxAt(hit.getBlockPos());

        if (box == null)
            return text("state.none").withStyle(ChatFormatting.WHITE);

        var to = new HashSet<Integer>();
        var from = new HashSet<Integer>();

        for (var line : WireLines.links().lines()) {
            if (line.from() == box)
                to.add(line.to());

            if (line.to() == box)
                from.add(line.from());
        }

        var key = to.isEmpty() ? from.isEmpty() ? "aimed.none" : "aimed.in" : from.isEmpty() ? "aimed.out" : "aimed.both";
        return (key.equals("aimed.in") ? text(key, from.size()) : text(key, to.size(), from.size())).withStyle(ChatFormatting.WHITE);
    }

    private static void draw(GuiGraphics g, DeltaTracker delta) {
        var mc = Minecraft.getInstance();
        var state = mc.screen instanceof WiresScreen ? null : state();

        if (state != null)
            WireLines.drawLabels(g);

        if (state == null)
            return;

        // One line above the action bar, wherever hearts and armour push that.
        var lines = mc.font.split(state, Math.max(100, g.guiWidth() - 16));
        var y = g.guiHeight() - Math.max(Math.max(mc.gui.leftHeight, mc.gui.rightHeight) + 9, 68) - 4 - 13;

        for (var i = lines.size() - 1; i >= 0; i--, y -= 11) {
            var width = mc.font.width(lines.get(i));
            var x = (g.guiWidth() - width) / 2;
            g.fill(x - 4, y - 2, x + width + 4, y + 9, 0x90101218);
            g.drawString(mc.font, lines.get(i), x, y, 0xFFFFFFFF);
        }
    }

    private WireHandClient() {
    }
}
