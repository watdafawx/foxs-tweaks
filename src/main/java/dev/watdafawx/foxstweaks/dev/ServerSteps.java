package dev.watdafawx.foxstweaks.dev;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ServerboundChunkBatchReceivedPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.connection.ConnectionType;

/**
 * Runs a check on a dedicated server, with no window: steps one after another, each so many ticks after the last, around a
 * {@link ScriptedPlayer} who ticks like a connected one (picks up items, wears curios) and is an operator. The server does not wait
 * between ticks, so a wait costs next to nothing. At the end it writes the report and stops the server.
 * How to move a check over: docs/agents/headless-checks.md.
 */
final class ServerSteps {
    private static final Logger LOG = LogUtils.getLogger();
    /** Chunks around the player that must tick before the first step. */
    private static final int READY = 6;

    /** With {@code until} it is over as soon as that is so, at the latest after {@code ticks}, and says so in the report if it has a name. */
    private record Step(int ticks, Consumer<ServerPlayer> action, BooleanSupplier until, String name, Supplier<Object> found) {
    }

    private final CheckReport report;
    private final String file;
    private final List<Step> steps = new ArrayList<>();
    private ScriptedPlayer who;
    private int next, wait;
    private boolean ready;

    ServerSteps(CheckReport report, String file) {
        this.report = report;
        this.file = file;
    }

    /** Something to do or look at, that many ticks after the step before. */
    void then(int ticks, Consumer<ServerPlayer> action) {
        steps.add(new Step(ticks, action, null, null, null));
    }

    /** Waits until something is so, for no more ticks than that; {@code found} says what was so instead. Without a name it only reports a failure. */
    void until(String name, int most, BooleanSupplier until, Supplier<Object> found) {
        steps.add(new Step(most, p -> {
        }, until, name, found));
    }

    /** What the player's client sends, through the bytes it travels as and the server's own handler. */
    void send(int ticks, Supplier<CustomPacketPayload> payload) {
        then(ticks, p -> {
            var bytes = bytes(p);
            ServerboundCustomPayloadPacket.STREAM_CODEC.encode(bytes, new ServerboundCustomPayloadPacket(payload.get()));
            p.connection.handleCustomPayload(ServerboundCustomPayloadPacket.STREAM_CODEC.decode(bytes));
        });
    }

    /** What the server sent the player of that type since this was last asked, oldest first, read back from its bytes. */
    <T extends CustomPacketPayload> List<T> told(Class<T> type) {
        return who.take(type).stream().map(payload -> {
            var bytes = bytes(who.player);
            ClientboundCustomPayloadPacket.GAMEPLAY_STREAM_CODEC.encode(bytes, new ClientboundCustomPayloadPacket(payload));
            return type.cast(ClientboundCustomPayloadPacket.GAMEPLAY_STREAM_CODEC.decode(bytes).payload());
        }).toList();
    }

    private static RegistryFriendlyByteBuf bytes(ServerPlayer p) {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), p.registryAccess(), ConnectionType.NEOFORGE);
    }

    /** Call it once, with all the steps in. */
    void start() {
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent event) -> {
            var server = event.getServer();
            server.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
            who = new ScriptedPlayer(server, "Dev");
            server.getPlayerList().op(who.player.getGameProfile());
            wait = steps.getFirst().ticks();
        });
        // The player first and the steps last, so that a step sees what every handler made of this tick.
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, (ServerTickEvent.Post event) -> live());
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, (ServerTickEvent.Post event) -> tick());
    }

    /** What the server does for each real connection every tick. */
    private void live() {
        if (who == null)
            return;

        who.stay();
        who.player.connection.handleChunkBatchReceived(new ServerboundChunkBatchReceivedPacket(64));
        who.player.connection.tick();
    }

    private boolean around() {
        var at = who.player.chunkPosition();
        for (int x = -READY; x <= READY; x++)
            for (int z = -READY; z <= READY; z++)
                if (!who.player.serverLevel().isPositionEntityTicking(new net.minecraft.world.level.ChunkPos(at.x + x, at.z + z).getWorldPosition()))
                    return false;

        return true;
    }

    private void tick() {
        if (who == null || next >= steps.size())
            return;

        if (!ready) {
            if (!around())
                return;

            ready = true;
            who.player.server.tickRateManager().requestGameToSprint(Integer.MAX_VALUE);
        }

        var current = steps.get(next);
        var last = --wait <= 0;

        if (!last && current.until() == null)
            return;

        int step = next;
        try {
            if (current.until() != null) {
                var so = current.until().getAsBoolean();

                if (!so && !last)
                    return;
                if (!so || current.name() != null)
                    report.check(current.name() == null ? "step " + step + " got there" : current.name(), so, String.valueOf(current.found().get()));
            }

            current.action().accept(who.player);
        } catch (Throwable t) {
            LOG.error("Step {}", step, t);
            report.check("step " + step + " without exception", false, t.toString());
        }

        next++;

        if (next < steps.size()) {
            wait = steps.get(next).ticks();
            return;
        }

        report.write(Path.of(file));
        who.player.server.halt(false);
    }
}
