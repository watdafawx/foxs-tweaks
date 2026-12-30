package dev.watdafawx.foxstweaks.client.wires;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;

import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.platform.InputConstants;

import dev.watdafawx.foxstweaks.client.FoxsTweaksKeys;
import dev.watdafawx.foxstweaks.FoxsTweaks;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.WireNetwork;
import dev.watdafawx.foxstweaks.wires.WireView;
import dev.watdafawx.foxstweaks.wires.WireWheel;
import dev.watdafawx.foxstweaks.wires.node.WireToolItem;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The Wire Tool in the player's hand. The right button belongs to {@link WirePull}, the left one takes off what the crosshair is on, a link
 * or a node, once per press. Below the crosshair a line says what is there and what the buttons do; while the tool collects or sends, a
 * banner says so. Results come from the server as action bar messages.
 */
public final class WireHandClient {
    private static final int BANNER = 0xFFFFD45E, BANNER_TEXT = 0xFF15171C;

    private static WireView.Hand hand = new WireView.Hand(Optional.empty());
    /** What the links made while collecting or sending carry. Only this side changes it; the server is told. Null: Auto. */
    private static @Nullable Kind kind;
    /** Set by a press of the button. The game repeats a held one. */
    private static boolean freshUse, freshAttack;

    static void init(IEventBus modBus) {
        WireNetwork.onHand = value -> {
            // The server starts with Auto as well.
            if (value.held().isEmpty() || hand.held().isEmpty())
                kind = null;

            hand = value;
        };
        WireNetwork.onLinks = WireLines::receive;
        WireNetwork.onStates = WireLines::receive;
        WireNetwork.onMenu = WireWheelScreen::receive;
        modBus.addListener((RegisterGuiLayersEvent event) -> event.registerAbove(VanillaGuiLayers.OVERLAY_MESSAGE,
                ResourceLocation.fromNamespaceAndPath(FoxsTweaks.MODID, "wire_tool"), WireHandClient::draw));
        NeoForge.EVENT_BUS.addListener(WireLines::render);
        NeoForge.EVENT_BUS.addListener(WireHandClient::scroll);
        NeoForge.EVENT_BUS.addListener(WireHandClient::click);
        NeoForge.EVENT_BUS.addListener((RenderFrameEvent.Pre event) -> WirePull.frame(event.getPartialTick().getGameTimeDeltaPartialTick(false)));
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
            WirePull.cancel();
            WireLines.receive(WireView.Links.NONE);
        });
    }

    private static void pressed(InputConstants.Key key) {
        var options = Minecraft.getInstance().options;
        freshUse |= options.keyUse.getKey().equals(key);

        if (!options.keyAttack.getKey().equals(key))
            return;

        // Here and not with the click, which the game leaves out for a moment after a miss.
        if (WirePull.holding())
            WirePull.turnRound();
        else
            freshAttack = true;
    }

    private static void click(InputEvent.InteractionKeyMappingTriggered event) {
        var mc = Minecraft.getInstance();

        if (mc.player == null || mc.player.isSpectator() || !(mc.player.getItemInHand(event.getHand()).getItem() instanceof WireToolItem) || !event.isUseItem() && !event.isAttack())
            return;

        if (event.isAttack()) {
            var line = freshAttack && !WirePull.holding() ? WireLines.aimed() : null;

            // On a node's block the game's own click goes to the server, on anything alive too.
            if (freshAttack && !WirePull.holding() && line == null && mc.hitResult != null && mc.hitResult.getType() != HitResult.Type.MISS) {
                freshAttack = false;
                return;
            }

            if (line != null) {
                PacketDistributor.sendToServer(new WireWheel.Act(line, WireWheel.Action.REMOVE, ""));
                mc.player.swing(event.getHand());
            }

            freshAttack = false;
        } else {
            if (freshUse && !WirePull.holding())
                WirePull.press(event.getHand());

            freshUse = false;
        }

        event.setSwingHand(false);
        event.setCanceled(true);
    }

    /** While pulling, and while collecting or sending, the wheel picks what the link carries. Else it is the hotbar's. */
    private static void scroll(InputEvent.MouseScrollingEvent event) {
        var way = event.getScrollDeltaY() != 0 ? event.getScrollDeltaY() : event.getScrollDeltaX();
        var player = Minecraft.getInstance().player;
        var pulls = WirePull.holding();

        if (player == null || way == 0 || !pulls && (hand.held().isEmpty() || !WireView.holdsTool(player)))
            return;

        event.setCanceled(true);
        // A pull offers souls only when one of its ends has some.
        var all = Kind.usable().stream().filter(k -> !pulls || k != Kind.SOUL || WirePull.souls()).toList();
        var at = Math.floorMod(all.indexOf(pulls ? WirePull.kind() : kind) + 1 + (way < 0 ? 1 : -1), all.size() + 1);
        var next = at == 0 ? null : all.get(at - 1);

        if (pulls) {
            WirePull.kind(next);
            return;
        }

        kind = next;
        PacketDistributor.sendToServer(new WireView.Choose(Optional.ofNullable(kind)));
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

    private static Component carries(@Nullable Kind what) {
        return text("state.kind", what == null ? text("word.auto") : word(what)).withStyle(ChatFormatting.WHITE);
    }

    private static Component word(Kind what) {
        return text("word." + WireLook.lower(what)).withStyle(s -> s.withColor(WireChart.KIND[what.ordinal()]));
    }

    private static Component name(BlockPos pos) {
        return Minecraft.getInstance().level.getBlockState(pos).getBlock().getName();
    }

    /** What is under the crosshair and what the buttons do now, or null without the tool in hand. */
    public static @Nullable Component state() {
        var mc = Minecraft.getInstance();

        if (mc.player == null || !WireView.holdsTool(mc.player))
            return null;

        var pull = WirePull.going();

        if (pull != null)
            return pulling(pull);

        var held = hand.held().orElse(null);
        var net = held != null ? WiresClient.network(held.network()) : WiresClient.current();
        var line = net == null ? text("no_network") : Component.literal(net.name()).withStyle(s -> s.withColor(net.color().getTextColor()));

        if (held != null)
            return line.append(dot()).append(carries(kind)).append(dot()).append(text("hint.scroll").withStyle(ChatFormatting.GRAY));

        var link = WireLines.aimedLine();

        if (link != null) {
            line.append(dot()).append(text("aimed.link", word(link.kind())).withStyle(ChatFormatting.WHITE));
            var says = WireLook.now(link);

            if (says != null)
                line.append(dot()).append(says);

            return line.append(dot()).append(text("hint.link").withStyle(ChatFormatting.GRAY));
        }

        var hit = aimed();
        var box = hit == null ? null : WireLines.boxAt(hit.getBlockPos());

        if (box != null)
            line.append(dot()).append(aimedText(box));

        return line.append(dot()).append(text(box != null ? "hint.node" : "hint").withStyle(ChatFormatting.GRAY));
    }

    private static Component pulling(WirePull pull) {
        var ends = pull.ends();
        var from = ends.many();
        var to = ends.one();
        var many = from.isEmpty() ? text("nothing") : from.size() == 1 ? name(from.getFirst().pos()) : text("state.many", from.size(), name(from.getFirst().pos()));
        var other = to == null ? text("nothing") : name(to.pos());
        return text("state.pull", ends.back() ? other : many, ends.back() ? many : other).withStyle(s -> s.withColor(WireChart.PULL)).append(dot()).append(carries(pull.carries()))
                .append(dot())
                .append(text("hint.pull", FoxsTweaksKeys.WIRE_GROUP.getTranslatedKeyMessage(), FoxsTweaksKeys.WIRE_AREA.getTranslatedKeyMessage()).withStyle(ChatFormatting.GRAY));
    }

    private static Component dot() {
        return Component.literal(" \u00b7 ").withStyle(ChatFormatting.GRAY);
    }

    /** What the node under the crosshair does. */
    private static Component aimedText(int box) {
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

    /** What the banner says, or null while the tool neither collects nor sends. */
    public static @Nullable Component banner() {
        var player = Minecraft.getInstance().player;
        return player == null || !WireView.holdsTool(player) ? null : hand.held().map(h -> text(h.sends() ? "banner.sends" : "banner.takes", h.name())).orElse(null);
    }

    private static List<FormattedCharSequence> said = List.of();
    private static long saidIn;
    private static int saidWidth;
    private static @Nullable Object saidOf, saidAt;

    /** {@link #state} in lines. Putting it together takes longer than drawing it, so it is only done once a tick, and when the crosshair finds something else. */
    private static List<FormattedCharSequence> said(Minecraft mc, int width) {
        var now = mc.level.getGameTime();
        var of = WireLines.aimedLine();
        var hit = aimed();
        var at = hit == null ? null : hit.getBlockPos();

        if (said.isEmpty() || saidIn != now || saidWidth != width || saidOf != of || !java.util.Objects.equals(saidAt, at) || WirePull.going() != null) {
            said = mc.font.split(state(), Math.max(100, width - 16));
            saidIn = now;
            saidWidth = width;
            saidOf = of;
            saidAt = at;
        }

        return said;
    }

    private static void draw(GuiGraphics g, DeltaTracker delta) {
        var mc = Minecraft.getInstance();

        if (mc.screen instanceof WiresScreen || mc.player == null || !WireView.holdsTool(mc.player))
            return;

        WireLines.drawLabels(g);
        var banner = banner();

        if (banner != null) {
            var lines = mc.font.split(banner, Math.max(100, g.guiWidth() - 40));
            var width = lines.stream().mapToInt(mc.font::width).max().orElse(0) + 20;
            int x = (g.guiWidth() - width) / 2, y = 22, height = lines.size() * 10 + 10;
            g.fill(x - 1, y - 1, x + width + 1, y + height + 1, BANNER_TEXT);
            g.fill(x, y, x + width, y + height, BANNER);

            for (var i = 0; i < lines.size(); i++)
                g.drawString(mc.font, lines.get(i), (g.guiWidth() - mc.font.width(lines.get(i))) / 2, y + 6 + i * 10, BANNER_TEXT, false);
        }

        // The wheel says all of it itself.
        if (mc.screen instanceof WireWheelScreen)
            return;

        // One line above the action bar, wherever hearts and armour push that.
        var lines = said(mc, g.guiWidth());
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
