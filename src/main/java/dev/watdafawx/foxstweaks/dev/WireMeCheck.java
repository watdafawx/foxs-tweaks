package dev.watdafawx.foxstweaks.dev;

import net.neoforged.fml.ModList;
import appeng.core.definitions.AEBlocks;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import appeng.api.features.GridLinkables;
import dev.watdafawx.foxstweaks.FoxsTweaksComponents;
import dev.watdafawx.foxstweaks.ServerConfig;
import dev.watdafawx.foxstweaks.wires.Kind;
import dev.watdafawx.foxstweaks.wires.Status;
import dev.watdafawx.foxstweaks.wires.Tier;
import dev.watdafawx.foxstweaks.wires.Upgrade;
import dev.watdafawx.foxstweaks.wires.Wire;
import dev.watdafawx.foxstweaks.wires.WireAmounts;
import dev.watdafawx.foxstweaks.wires.WireEdit;
import dev.watdafawx.foxstweaks.wires.WireFilter;
import dev.watdafawx.foxstweaks.wires.WireManage.Op;
import dev.watdafawx.foxstweaks.wires.WireHand;
import dev.watdafawx.foxstweaks.wires.WireNet;
import dev.watdafawx.foxstweaks.wires.WireNetwork;
import dev.watdafawx.foxstweaks.wires.WireStore;
import dev.watdafawx.foxstweaks.wires.WireWheel;
import dev.watdafawx.foxstweaks.wires.me.MeLink;
import dev.watdafawx.foxstweaks.wires.me.WireOrders;
import dev.watdafawx.foxstweaks.wires.node.WireNodeEntity;
import dev.watdafawx.foxstweaks.wires.node.WireNodePlacement;
import dev.watdafawx.foxstweaks.wires.node.WireNodes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.IOUtilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Dev-only headless check of wires and AE2, {@code runWiresMeCheck} (run-wires-me/mods: AE2 and GuideME): a real network with patterns and
 * crafting CPUs ({@link MeWorkshop}), clicks through the game's own handlers, and a count of every item after each way it can go wrong.
 * Writes {@code foxstweaks-wires-me-check.txt}. Its last line is "done": without it the run broke off.
 */
public final class WireMeCheck {
    /** Runs an action, then waits until something is so. Without a name nothing is reported unless the wait runs out. */
    private record Step(String name, int most, Runnable action, BooleanSupplier until, Supplier<Object> detail) {
    }

    private static final int CHUNK = 63;
    private final Item nodeItem = WireNodes.WIRE_NODE_ITEM.get();

    private final List<Step> steps = new ArrayList<>();
    private final List<String> report = new ArrayList<>();
    private final BlockPos base = new BlockPos(CHUNK * 16 + 2, 236, CHUNK * 16 + 2);
    private final Set<String> heard = new HashSet<>();
    private MinecraftServer server;
    private ServerLevel level;
    private WireStore store;
    private MeWorkshop me;
    private ScriptedPlayer anna, ben;
    private WireNet net;
    private boolean claimed, acted;
    private int next, waited, number, wire;

    public static void install() {
        // Made with the server: the items are not registered yet.
        NeoForge.EVENT_BUS.addListener((ServerAboutToStartEvent start) -> {
            var check = new WireMeCheck();
            NeoForge.EVENT_BUS.addListener(check::tick);
            NeoForge.EVENT_BUS.addListener((PlayerInteractEvent.RightClickBlock event) -> event.setCanceled(check.claimed || event.isCanceled()));
        });
    }

    private void tick(ServerTickEvent.Post event) {
        if (server == null) {
            server = event.getServer();
            level = server.overworld();
            store = WireStore.get(server);
            script();
        }

        for (var who : java.util.Arrays.asList(anna, ben))
            if (who != null) {
                who.stay();
                heard(who);
            }

        if (next == steps.size()) {
            finish();
            return;
        }

        var step = steps.get(next);

        try {
            if (!acted) {
                acted = true;
                waited = 0;
                step.action.run();
            }

            var there = step.until.getAsBoolean();

            if (!there && ++waited < step.most)
                return;

            if (step.name != null || !there)
                check(step.name == null ? "wait " + next : step.name, there, step.detail.get());
        } catch (Throwable t) {
            t.printStackTrace();
            report.add("FAIL step " + next + " " + step.name + ": " + t);
        }

        next++;
        acted = false;
    }

    private void finish() {
        report.add("done");

        try {
            Files.write(Path.of("foxstweaks-wires-me-check.txt"), report);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        } finally {
            next = -1;
            server.halt(false);
        }
    }

    private void act(Runnable action) {
        steps.add(new Step(null, 1, action, () -> true, () -> ""));
    }

    private void await(String name, int most, BooleanSupplier until, Supplier<Object> detail) {
        steps.add(new Step(name, most, () -> {
        }, until, detail));
    }

    private void pause(int ticks) {
        var end = new int[1];
        steps.add(new Step(null, ticks + 5, () -> end[0] = server.getTickCount() + ticks, () -> server.getTickCount() >= end[0], () -> ""));
    }

    private void check(String name, boolean ok, Object detail) {
        report.add((ok ? "PASS " : "FAIL ") + name + (ok ? "" : " (" + detail + ")"));
    }

    // ---- what players do and are told

    private BlockPos pos(int i) {
        return base.offset(i % 7 * 2, 0, 4 + i / 7 * 2);
    }

    private BlockPos block(int i, Block block) {
        if (level.getBlockEntity(pos(i)) instanceof Container c)
            c.clearContent();

        level.setBlockAndUpdate(pos(i), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos(i), block.defaultBlockState());
        return pos(i);
    }

    private Container chest(int i) {
        return (Container) level.getBlockEntity(pos(i));
    }

    private WireNodeEntity node(BlockPos pos) {
        return WireNodePlacement.findAt(level, pos);
    }

    private WireNodeEntity node(int i) {
        return node(pos(i));
    }

    private ScriptedPlayer join(String name) {
        var who = new ScriptedPlayer(server, name);
        who.player.setGameMode(GameType.SURVIVAL);
        who.player.setNoGravity(true);
        who.player.setInvulnerable(true);
        who.player.setPos(Vec3.atCenterOf(pos(3)).add(0, 1, 0));
        return who;
    }

    private ItemStack tool(boolean linked) {
        var tool = new ItemStack(WireNodes.WIRE_TOOL_ITEM.get());

        if (linked)
            tool.set(FoxsTweaksComponents.WIRE_TOOL_LINK.get(), GlobalPos.of(Level.OVERWORLD, me.point));

        return tool;
    }

    /** A tool in the hand, so many Wire Nodes, and nothing else. */
    private void equip(ScriptedPlayer who, boolean linked, int nodes) {
        who.player.getInventory().clearContent();
        who.player.setItemInHand(InteractionHand.MAIN_HAND, tool(linked));

        if (nodes > 0)
            who.player.getInventory().setItem(20, new ItemStack(nodeItem, nodes));
    }

    private void fillUp(ScriptedPlayer who) {
        for (var i = 0; i < 36; i++)
            if (who.player.getInventory().getItem(i).isEmpty())
                who.player.getInventory().setItem(i, new ItemStack(Items.DIRT, 64));

        who.player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.DIRT, 64));
    }

    private static int has(ScriptedPlayer who, Item item) {
        return who.player.getInventory().countItem(item);
    }

    private String right(ScriptedPlayer who, BlockPos pos, boolean shift) {
        who.player.setPos(Vec3.atCenterOf(pos).add(0, 1, 0));
        who.player.setShiftKeyDown(shift);
        said(who);
        who.player.gameMode.useItemOn(who.player, level, who.player.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
        return said(who);
    }

    /** A node on that block and nothing else: "Collect" of the menu, and out of it again. Returns what was said to the first. */
    private String put(ScriptedPlayer who, BlockPos pos) {
        who.player.setPos(Vec3.atCenterOf(pos).add(0, 1, 0));
        who.player.setShiftKeyDown(false);
        said(who);
        WireHand.handle(who.player, new WireWheel.Act(new WireWheel.Target.Block(new WireWheel.Spot(pos, Direction.UP)), WireWheel.Action.COLLECT, ""));
        var said = said(who);
        who.player.gameMode.useItem(who.player, level, who.player.getMainHandItem(), InteractionHand.MAIN_HAND);
        said(who);
        return said;
    }

    private String right(int i) {
        return put(anna, pos(i));
    }

    private String undo() {
        said(anna);
        WireHand.handle(anna.player, new WireWheel.Act(new WireWheel.Target.Floor(), WireWheel.Action.UNDO, ""));
        return said(anna);
    }

    private String pull(int from, int to, Kind kind) {
        anna.player.setPos(Vec3.atCenterOf(pos(from)).add(0, 1, 0));
        said(anna);
        WireHand.handle(anna.player, new WireWheel.Pull(List.of(new WireWheel.Spot(pos(from), Direction.UP)), new WireWheel.Spot(pos(to), Direction.UP), false, Optional.ofNullable(kind)));
        return said(anna);
    }

    private String left(int i) {
        anna.player.setPos(Vec3.atCenterOf(pos(i)).add(0, 1, 0));
        anna.player.setShiftKeyDown(false);
        said(anna);
        anna.player.gameMode.handleBlockBreakAction(pos(i), Action.START_DESTROY_BLOCK, Direction.UP, level.getMaxBuildHeight(), 0);
        return said(anna);
    }

    /** The keys of everything said to a player since the last time, in the action bar and the chart, with those of its parts. */
    private String said(ScriptedPlayer who) {
        var text = new StringBuilder();
        who.take(ClientboundSystemChatPacket.class).forEach(p -> keys(p.content(), text));
        who.take(WireNetwork.Notice.class).forEach(n -> keys(n.text(), text));
        return text.toString().replace("foxstweaks.wires.", "");
    }

    /** What comes on its own, between the clicks. */
    private void heard(ScriptedPlayer who) {
        for (var key : said(who).split(" "))
            heard.add(key);
    }

    private static void keys(Component text, StringBuilder into) {
        if (text.getContents() instanceof TranslatableContents t) {
            into.append(t.getKey()).append(' ');

            // A key nobody translated is a message nobody can read.
            if (t.getKey().startsWith("foxstweaks.") && !Language.getInstance().has(t.getKey()))
                into.append("UNTRANSLATED ");

            for (var arg : t.getArgs())
                if (arg instanceof Component c)
                    keys(c, into);
        }

        text.getSiblings().forEach(s -> keys(s, into));
    }

    private void edit(ScriptedPlayer who, WireEdit edit) {
        WireNetwork.handle(who.player, ScriptedPlayer.sent(WireNetwork.Edit.CODEC, new WireNetwork.Edit(net.id, ++number, edit)));
    }

    private void manage(ScriptedPlayer who, Op op, String text) {
        WireNetwork.handle(who.player, ScriptedPlayer.sent(WireNetwork.Manage.CODEC, new WireNetwork.Manage(net.id, ++number, op, text, Optional.<UUID>empty(), true)));
    }

    // ---- counting

    private int placed() {
        return level.getEntitiesOfClass(WireNodeEntity.class, new AABB(base).inflate(20)).size();
    }

    private int ground(Item item) {
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(base).inflate(40)).stream().filter(e -> e.getItem().is(item)).mapToInt(e -> e.getItem().getCount()).sum();
    }

    /** All Wire Nodes there are, as items and on blocks. */
    private long nodes() {
        return me.count(nodeItem) + placed() + ground(nodeItem) + (anna == null ? 0 : has(anna, nodeItem)) + (ben == null ? 0 : has(ben, nodeItem));
    }

    private void bare() {
        level.getEntitiesOfClass(WireNodeEntity.class, new AABB(base).inflate(20)).forEach(n -> {
            net.graph.removeNode(n.getUUID());
            n.discard();
        });
        level.getEntitiesOfClass(ItemEntity.class, new AABB(base).inflate(40)).forEach(ItemEntity::discard);
        me.hold(nodeItem, 0);
        me.hold(Items.COBBLESTONE, 0);
    }

    private int orders() {
        return WireOrders.count(anna.player);
    }

    // ---- the script

    private void script() {
        act(() -> {
            WiresCheck.rates(true);
            // All waits are counted in ticks, and nothing here needs real time.
            server.tickRateManager().setTickRate(100);
            level.setChunkForced(CHUNK, CHUNK, true);
            level.getChunk(CHUNK, CHUNK);
            List.copyOf(store.nets()).forEach(store::delete);
            level.getEntitiesOfClass(WireNodeEntity.class, new AABB(base).inflate(20)).forEach(WireNodeEntity::discard);
            me = new MeWorkshop(level, base);
            me.build();

            for (var i = 0; i < 28; i++)
                block(i, i < 21 ? Blocks.CHEST : Blocks.AIR);
        });
        await("the ME network runs: power, access point, pattern provider, two CPUs", 200, () -> me.ready(), () -> "not ready");
        act(() -> {
            anna = join("Anna");
            ben = join("Ben");
        });
        // Orders wait a moment after a player joined.
        await(null, 100, () -> anna.player.tickCount > 45, () -> anna.player.tickCount);
        linking();
        fromInventoryAndStorage();
        autocraft();
        failures();
        interrupted();
        restart();
        upgrades();
        crafting();
        craftingFails();
        craftingRestart();
        fluids();

        if (ModList.get().isLoaded("appflux"))
            flux();

        act(() -> {
            List.copyOf(store.nets()).forEach(store::delete);
            check("no message lacks its text", heard.stream().noneMatch(k -> k.contains("UNTRANSLATED")), heard);
            WiresCheck.rates(false);
            anna.leave();
            ben.leave();
            level.setChunkForced(CHUNK, CHUNK, false);
        });
    }

    private void linking() {
        act(() -> {
            var handler = GridLinkables.get(WireNodes.WIRE_TOOL_ITEM.get());
            var stack = tool(false);
            var slot = handler != null && handler.canLink(stack);

            if (slot)
                handler.link(stack, GlobalPos.of(Level.OVERWORLD, me.point));

            check("the slot of an access point takes and links the tool", slot && MeLink.of(stack) != null && !handler.canLink(new ItemStack(Items.STICK)), handler);

            if (slot)
                handler.unlink(stack);

            check("and unlinks it", MeLink.of(stack) == null, stack);
            equip(anna, false, 0);
            var said = right(0);
            check("not linked: only that there is no Wire Node", said.equals("no_node_item ") && node(0) == null, said);
            claimed = true;
            right(anna, me.point, false);
            claimed = false;
            check("no link where a claim forbids it", MeLink.of(anna.player.getMainHandItem()) == null, "linked");
            anna.player.setGameMode(GameType.ADVENTURE);
            said = right(anna, me.point, false);
            anna.player.setGameMode(GameType.SURVIVAL);
            check("nor in adventure mode", MeLink.of(anna.player.getMainHandItem()) == null, said);
            said = right(anna, me.point, false);
            check("a click on an access point links", said.startsWith("me.linked") && me.point.equals(MeLink.of(anna.player.getMainHandItem()).pos()), said);
            check("the tooltip says so", key(MeLink.tip(anna.player.getMainHandItem())).endsWith("tip.linked") && key(MeLink.tip(tool(false))).endsWith("tip.none"), "");
            said = right(anna, me.point, true);
            check("Shift+click takes the link off", said.startsWith("me.unlinked") && MeLink.of(anna.player.getMainHandItem()) == null, said);
            check("and says when there is none", right(anna, me.point, true).startsWith("me.not_linked"), "");
            equip(anna, true, 0);
            net = store.current(anna.player);
        });
        act(() -> {
            bare();
            me.hold(nodeItem, 5);
            block(20, Blocks.CHEST);
            var there = anna.player.position();
            anna.player.setPos(there.add(60, 0, 0));
            var far = MeLink.find(anna.player);
            check("out of range of the access point", far.store() == null && key(far.why()).endsWith("why.range"), far.why());
            anna.player.setPos(Vec3.atCenterOf(me.point).add(12, 0, 0));
            check("in its range", MeLink.find(anna.player).store() != null, "");
            anna.player.setPos(there);
            equip(anna, true, 0);
            anna.player.getMainHandItem().set(FoxsTweaksComponents.WIRE_TOOL_LINK.get(), GlobalPos.of(Level.NETHER, me.point));
            check("an access point in another dimension that is not there", key(MeLink.find(anna.player).why()).endsWith("why.gone"), "");
            equip(anna, true, 0);
            anna.player.teleportTo(server.getLevel(Level.NETHER), 0, 100, 0, 0, 0);
            var away = MeLink.find(anna.player);
            check("a player in another dimension is out of range", away.store() == null && key(away.why()).endsWith("why.range"), away.why());
            anna.player.teleportTo(level, there.x, there.y, there.z, 0, 0);
            me.point(false);
            var said = right(0);
            check("no access point: says why, takes nothing", said.contains("no_node_item") && said.contains("me.why.gone") && node(0) == null && me.count(nodeItem) == 5, said);
            me.point(true);
            me.power(false);
        });
        pause(5);
        act(() -> {
            var said = right(0);
            check("no power: says why, takes nothing", said.contains("me.why.power") && node(0) == null, said);
            me.power(true);
        });
        await("and all is there again with power", 200, () -> me.ready() && me.count(nodeItem) == 5, () -> me.count(nodeItem));
    }

    private static String key(Component text) {
        return text != null && text.getContents() instanceof TranslatableContents t ? t.getKey() : "";
    }

    private void fromInventoryAndStorage() {
        act(() -> {
            // The world is kept between runs, and what an earlier one dropped would be counted.
            level.getEntitiesOfClass(ItemEntity.class, new AABB(base).inflate(40)).forEach(e -> e.discard());
            equip(anna, true, 1);
            var said = right(0);
            check("a node from the inventory first", said.isEmpty(), said);
            check("which leaves the storage alone", node(0) != null && has(anna, nodeItem) == 0 && me.count(nodeItem) == 5, me.count(nodeItem));
            said = right(1);
            check("then from the storage", node(1) != null && me.count(nodeItem) == 4 && has(anna, nodeItem) == 0, said);
            right(1);
            check("a block with a node takes no second", placed() == 2 && me.count(nodeItem) == 4, placed());
            block(21, Blocks.STONE);
            said = right(21);
            check("a block without storage takes none", said.contains("no_capability") && me.count(nodeItem) == 4, said);
            claimed = true;
            right(2);
            claimed = false;
            check("a claim forbids it, none is taken", node(2) == null && me.count(nodeItem) == 4, "");
            anna.player.setGameMode(GameType.CREATIVE);
            right(2);
            anna.player.setGameMode(GameType.SURVIVAL);
            check("free in creative", node(2) != null && me.count(nodeItem) == 4, me.count(nodeItem));
            node(2).discard();
            net.graph.removeNode(node(2) == null ? UUID.randomUUID() : node(2).getUUID());
            left(1);
            check("a removed node goes to the inventory", node(1) == null && has(anna, nodeItem) == 1 && me.count(nodeItem) == 4, "");
            equip(anna, true, 0);
            fillUp(anna);
            left(0);
            check("with a full inventory into the storage", node(0) == null && me.count(nodeItem) == 5 && ground(nodeItem) == 0 && has(anna, nodeItem) == 0, me.count(nodeItem) + " " + ground(nodeItem));
            equip(anna, false, 1);
            right(0);
            fillUp(anna);
            left(0);
            check("without a link on the ground, as before", node(0) == null && ground(nodeItem) == 1 && me.count(nodeItem) == 5, ground(nodeItem));
            bare();
        });
    }

    private ItemStack nodePattern() {
        return MeWorkshop.process(Items.COBBLESTONE, 1, nodeItem, 1);
    }

    private void autocraft() {
        act(() -> {
            bare();
            equip(anna, true, 0);
            me.patterns(me.craft("foxstweaks:wire_node", null, Items.COPPER_INGOT, null, Items.COPPER_INGOT, Items.REDSTONE, Items.COPPER_INGOT, null, Items.COPPER_INGOT, null));
            me.hold(Items.COPPER_INGOT, 8);
            me.hold(Items.REDSTONE, 2);
        });
        await(null, 40, () -> me.knows(nodeItem), () -> "no pattern");
        act(() -> {
            var said = right(3);
            check("none anywhere: it is crafted", said.startsWith("me.crafting ") && orders() == 1 && node(3) == null, said);
            said = right(3);
            check("a second click orders no second", said.startsWith("me.already") && orders() == 1, said);
        });
        await("the assembler makes it and it is placed", 400, () -> node(3) != null && orders() == 0, () -> "orders " + orders() + ", ME " + me.count(nodeItem));
        act(() -> {
            check("one craft of four: one placed, three in the storage", me.count(nodeItem) == 3 && me.count(Items.COPPER_INGOT) == 4 && me.count(Items.REDSTONE) == 1 && nodes() == 4,
                    me.count(nodeItem) + ", copper " + me.count(Items.COPPER_INGOT));
            check("in the network it was meant for", net.id.equals(node(3).network()), node(3).network());
        });
        pause(5);
        act(() -> check("and the player is told", heard.contains("me.placed"), heard));

        // ---- and goes on with what the click was for
        act(() -> {
            bare();
            me.patterns(nodePattern());
            me.hold(Items.COBBLESTONE, 2);
        });
        await(null, 40, () -> me.knows(nodeItem), () -> "no pattern");
        act(() -> {
            var said = pull(4, 5, Kind.ITEM);
            check("a pull between two blocks without nodes orders both", said.startsWith("me.crafting ") && orders() == 2 && node(4) == null && node(5) == null, said + orders());
        });
        await(null, 300, () -> me.pushed(Items.COBBLESTONE) == 2, () -> me.pushed(Items.COBBLESTONE));
        act(() -> me.work(Items.COBBLESTONE, nodeItem));
        await("both are placed", 300, () -> node(4) != null && node(5) != null && orders() == 0, () -> orders() + " " + me.count(nodeItem));
        await("and then linked, once", 40, () -> net.graph.wires().values().stream().filter(w -> w.from() == box(4) && w.to() == box(5) && w.kind() == Kind.ITEM).count() == 1,
                () -> net.graph.wires().values());
        act(() -> {
            bare();
            me.patterns(nodePattern());
            me.hold(Items.COBBLESTONE, 2);
        });
        await(null, 40, () -> me.knows(nodeItem), () -> "no pattern");
        act(() -> {
            pull(4, 5, null);
            check("(ordered)", orders() == 2, orders());
            undo();
            check("Undo calls orders of a pull off", orders() == 0, orders());
        });
        pause(40);
        act(() -> {
            me.work(Items.COBBLESTONE, nodeItem);
        });
        pause(40);
        act(() -> check("and nothing is placed afterwards", node(4) == null && node(5) == null && net.graph.wires().isEmpty(), node(4) + " " + net.graph.wires().values()));
        act(() -> {
            bare();
            equip(anna, true, 0);
            me.hold(nodeItem, 2);
            pull(4, 5, null);
            check("from the storage at once", node(4) != null && node(5) != null && net.graph.wires().size() == 1 && me.count(nodeItem) == 0, me.count(nodeItem));
            undo();
            check("Undo of that loses none", node(4) == null && node(5) == null && has(anna, nodeItem) + me.count(nodeItem) == 2, has(anna, nodeItem) + " " + me.count(nodeItem));
        });
    }

    private int box(int i) {
        return node(i) == null ? -1 : net.graph.boxOf(node(i).getUUID()).id();
    }

    private void failures() {
        act(() -> {
            bare();
            equip(anna, true, 0);
            me.patterns();
        });
        await(null, 40, () -> !me.knows(nodeItem), () -> "still a pattern");
        act(() -> {
            var said = right(6);
            check("no pattern: said at once", said.startsWith("no_node_item me.no_pattern") && orders() == 0, said);
            me.patterns(nodePattern());
        });
        await(null, 40, () -> me.knows(nodeItem), () -> "no pattern");
        act(() -> {
            heard.clear();
            right(6);
        });
        await("missing ingredients: says which", 200, () -> heard.contains("me.fail.missing_what") && heard.contains("block.minecraft.cobblestone"), () -> heard);
        act(() -> {
            check("and the order is over", orders() == 0 && node(6) == null && me.busy() == 0, orders());
            ServerConfig.WIRES_AUTOCRAFT.set(false);
            me.hold(Items.COBBLESTONE, 1);
            var said = right(6);
            check("a server can switch crafting off", said.equals("no_node_item ") && orders() == 0, said);
            me.hold(nodeItem, 1);
            right(6);
            check("but not taking from the storage", node(6) != null && me.count(nodeItem) == 0, me.count(nodeItem));
            ServerConfig.WIRES_AUTOCRAFT.set(true);
            me.cpus(false);
        });
        pause(5);
        act(() -> {
            var said = right(7);
            check("no crafting CPU: said at once", said.startsWith("me.fail.no_cpu") && orders() == 0, said);
            me.cpus(true);
        });
        await(null, 100, () -> me.ready(), () -> "not ready");

        // ---- all CPUs busy
        act(() -> {
            bare();
            me.patterns(nodePattern(), MeWorkshop.process(Items.SAND, 1, Items.GLASS, 1));
            me.hold(Items.SAND, 2);
            me.hold(Items.COBBLESTONE, 1);
        });
        await(null, 40, () -> me.knows(Items.GLASS), () -> "no pattern");
        act(() -> me.occupy(Items.GLASS));
        await(null, 100, () -> me.occupied(), () -> me.busy());
        act(() -> {
            var said = right(7);
            check("busy CPUs: the order waits", said.startsWith("me.queued") && orders() == 1, said);
        });
        pause(60);
        act(() -> {
            check("and nothing is started meanwhile", orders() == 1 && me.count(Items.COBBLESTONE) == 1, me.count(Items.COBBLESTONE));
            me.cancelJobs();
        });
        await("then it is crafted", 300, () -> me.pushed(Items.COBBLESTONE) == 1, () -> me.pushed(Items.COBBLESTONE));
        act(() -> me.work(Items.COBBLESTONE, nodeItem));
        await("and placed", 200, () -> node(7) != null && orders() == 0 && nodes() == 1, () -> nodes());
        act(() -> {
            me.hold(Items.SAND, 2);
            me.occupy(Items.GLASS);
        });
        await(null, 100, () -> me.occupied(), () -> me.busy());
        act(() -> {
            right(8);
            me.hold(nodeItem, 1);
        });
        await("one that turns up in the storage serves a waiting order", 200, () -> node(8) != null && me.count(nodeItem) == 0 && orders() == 0, () -> me.count(nodeItem));
        act(() -> {
            right(9);
            var said = left(9);
            check("a left click on the block calls a waiting order off", said.startsWith("me.cancelled") && orders() == 0, said);
            me.cancelJobs();
        });
    }

    /** One order whose job hangs in the machine until something happened, and the item it then made. */
    private void whileCrafting(String name, int i, Runnable happens, BooleanSupplier end, Supplier<Object> detail) {
        started(i);
        act(() -> {
            happens.run();
            me.work(Items.COBBLESTONE, nodeItem);
        });
        await(name, 400, end, detail);
        act(() -> check("... no Wire Node lost or made up", nodes() == 1, "ME " + me.count(nodeItem) + ", placed " + placed() + ", ground " + ground(nodeItem)));
    }

    private void started(int i) {
        act(() -> {
            bare();
            equip(anna, true, 0);
            block(i, Blocks.CHEST);
            me.patterns(nodePattern());
            me.hold(Items.COBBLESTONE, 1);
            heard.clear();
        });
        await(null, 40, () -> me.knows(nodeItem), () -> "no pattern");
        act(() -> right(i));
        await(null, 200, () -> me.pushed(Items.COBBLESTONE) == 1, () -> me.pushed(Items.COBBLESTONE) + ", orders " + orders());
        // The order has noticed that its job runs.
        pause(10);
    }

    private boolean kept(String why) {
        return orders() == 0 && me.count(nodeItem) == 1 && placed() == 0 && heard.contains(why) && heard.contains("me.in_storage");
    }

    private Supplier<Object> state() {
        return () -> "orders " + orders() + ", ME " + me.count(nodeItem) + ", placed " + placed() + ", heard " + heard;
    }

    private void interrupted() {
        whileCrafting("the block is gone: the item stays in the storage", 10, () -> block(10, Blocks.AIR), () -> kept("no_capability"), state());
        whileCrafting("a claim came up", 10, () -> claimed = true, () -> kept("hand.not_allowed"), state());
        act(() -> claimed = false);
        whileCrafting("the network was deleted", 10, () -> store.delete(net), () -> kept("gone"), state());
        act(() -> net = store.current(anna.player));
        whileCrafting("the player went into another dimension", 10, () -> anna.player.teleportTo(server.getLevel(Level.NETHER), 0, 100, 0, 0, 0), () -> kept("me.why.range"), state());
        act(() -> anna.player.teleportTo(level, base.getX(), base.getY() + 1, base.getZ(), 0, 0));
        whileCrafting("the player lost the link: it is still placed", 10, () -> equip(anna, false, 0), () -> node(10) != null && orders() == 0, state());
        whileCrafting("the job is cancelled in a terminal", 10, () -> {
            me.cancelJobs();
            // The machine has the ingredient already, so it comes out all the same.
        }, () -> orders() == 0 && heard.contains("me.fail.cancelled") && me.count(nodeItem) == 1, state());
        started(10);
        act(() -> {
            var said = left(10);
            check("a left click calls a running order off", said.startsWith("me.cancelled") && orders() == 0, said);
            me.work(Items.COBBLESTONE, nodeItem);
        });
        pause(30);
        act(() -> check("and the item goes into the storage", me.count(nodeItem) == 1 && placed() == 0 && nodes() == 1, state().get()));
        started(10);
        act(() -> {
            ben.player.getInventory().clearContent();
            net.members.put(ben.id(), "Ben");
            equip(ben, false, 1);
            store.use(ben.player, net);
            put(ben, pos(10));
            check("someone else placed one meanwhile", node(10) != null, "no");
            me.work(Items.COBBLESTONE, nodeItem);
        });
        await("the item stays in the storage then", 200, () -> orders() == 0 && me.count(nodeItem) == 1 && placed() == 1 && heard.contains("already_exists"), state());

        // ---- the player leaves
        started(10);
        act(() -> {
            anna.leave();
            anna = null;
            me.work(Items.COBBLESTONE, nodeItem);
        });
        pause(40);
        act(() -> {
            check("logged out: it waits in the storage", me.count(nodeItem) == 1 && node(10) == null, me.count(nodeItem));
            anna = join("Anna");
        });
        await("and is placed when they are back", 400, () -> node(10) != null && orders() == 0 && nodes() == 1, state());
        act(() -> {
            bare();
            equip(anna, true, 0);
            me.hold(Items.SAND, 2);
            me.hold(Items.COBBLESTONE, 1);
            me.patterns(nodePattern(), MeWorkshop.process(Items.SAND, 1, Items.GLASS, 1));
        });
        await(null, 40, () -> me.knows(Items.GLASS) && me.knows(nodeItem), () -> "no pattern");
        act(() -> me.occupy(Items.GLASS));
        await(null, 100, () -> me.occupied(), () -> me.busy());
        act(() -> {
            right(11);
            anna.leave();
            anna = join("Anna");
            check("an order that waits for a CPU is off when they leave", orders() == 0, orders());
            me.cancelJobs();
        });
        await(null, 100, () -> anna.player.tickCount > 45, () -> anna.player.tickCount);
        act(() -> check("and used nothing up", me.count(Items.COBBLESTONE) == 1 && me.count(nodeItem) == 0, me.count(Items.COBBLESTONE)));
    }

    /** Everything about it is written to disk and read again: our files, and AE2's blocks with their jobs. */
    private void reload() {
        act(() -> {
            anna.leave();
            ben.leave();
            anna = ben = null;
            level.setChunkForced(CHUNK, CHUNK, false);
        });
        await(null, 600, () -> !level.hasChunk(CHUNK, CHUNK), () -> "still loaded");
        pause(10);
        act(() -> {
            try {
                server.saveEverything(true, true, true);
                IOUtilities.waitUntilIOWorkerComplete();
                var cache = DimensionDataStorage.class.getDeclaredField("cache");
                cache.setAccessible(true);
                var all = (Map<?, ?>) cache.get(level.getDataStorage());
                check("orders and jobs were saved", all.remove("foxstweaks_wire_orders") != null & all.remove("foxstweaks_wire_crafts") != null, all.keySet());
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }

            level.setChunkForced(CHUNK, CHUNK, true);
            level.getChunk(CHUNK, CHUNK);
        });
        await(null, 200, () -> me.ready() && me.busy() > 0, () -> "not ready, busy " + me.busy());
        act(() -> {
            anna = join("Anna");
            ben = join("Ben");
        });
    }

    private void restart() {
        started(10);
        reload();
        pause(60);
        act(() -> {
            check("after a restart the order still waits for its job", orders() == 1 && node(10) == null, orders());
            me.work(Items.COBBLESTONE, nodeItem);
        });
        await("and is placed when that is done", 200, () -> node(10) != null && orders() == 0 && nodes() == 1, state());
    }

    // ---- upgrades

    private static Item upgrade(Tier tier) {
        return tier.icon().getItem();
    }

    private long upgrades(Tier tier) {
        var on = net.upgrade().filter(u -> u.tier() == tier).map(WireMeCheck::size).orElse(0);

        for (var w : net.graph.wires().values())
            on += w.upgrade().filter(u -> u.tier() == tier).map(WireMeCheck::size).orElse(0);

        return on + me.count(upgrade(tier)) + has(anna, upgrade(tier)) + ground(upgrade(tier));
    }

    private static int size(Upgrade upgrade) {
        return upgrade.paid().values().stream().mapToInt(i -> i).sum();
    }

    private Tier tier() {
        return net.graph.wires().get(wire).tier();
    }

    private void upgrades() {
        var iron = upgrade(Tier.IRON);
        var gold = upgrade(Tier.GOLD);
        act(() -> {
            bare();
            equip(anna, true, 2);
            store.use(anna.player, net);
            right(12);
            right(13);
            wire = net.graph.addWire(box(12), box(13), Kind.ITEM).id();
            me.patterns(MeWorkshop.process(Items.COAL, 1, gold, 1));
            me.hold(iron, 3);
            anna.player.getInventory().setItem(5, new ItemStack(iron));
            edit(anna, WireEdit.upgrade(wire, Tier.IRON));
            check("an upgrade from the inventory first", tier() == Tier.IRON && has(anna, iron) == 0 && me.count(iron) == 3, tier());
            edit(anna, WireEdit.upgrade(wire, Tier.BASIC));
            check("taken off: into the inventory", tier() == Tier.BASIC && has(anna, iron) == 1, has(anna, iron));
            anna.player.getInventory().setItem(5, ItemStack.EMPTY);
            anna.player.getInventory().clearOrCountMatchingItems(s -> s.is(iron), -1, anna.player.inventoryMenu.getCraftSlots());
            edit(anna, WireEdit.upgrade(wire, Tier.IRON));
            check("then from the storage", tier() == Tier.IRON && me.count(iron) == 2, me.count(iron));
            fillUp(anna);
            edit(anna, WireEdit.upgrade(wire, Tier.BASIC));
            check("taken off with a full inventory: into the storage", tier() == Tier.BASIC && me.count(iron) == 3 && ground(iron) == 0, me.count(iron));
            equip(anna, true, 0);
            edit(anna, WireEdit.upgrade(wire, Tier.DIAMOND));
            var said = said(anna);
            check("no pattern for an upgrade", said.contains("needs_upgrade") && said.contains("me.no_pattern") && orders() == 0, said);
            me.hold(Items.COAL, 1);
        });
        await(null, 40, () -> me.knows(gold), () -> "no pattern");
        act(() -> {
            edit(anna, WireEdit.upgrade(wire, Tier.IRON));
            said(anna);
            edit(ben, WireEdit.upgrade(wire, Tier.GOLD));
            check("only the player with the link orders", said(ben).contains("needs_upgrade") && WireOrders.count(ben.player) == 0, "");
            edit(anna, WireEdit.upgrade(wire, Tier.GOLD));
            var said = said(anna);
            check("else it is crafted", said.startsWith("me.crafting ") && orders() == 1 && tier() == Tier.IRON, said);
        });
        await(null, 200, () -> me.pushed(Items.COAL) == 1, () -> me.pushed(Items.COAL));
        act(() -> me.work(Items.COAL, gold));
        await("and put on; the old one comes back", 200, () -> tier() == Tier.GOLD && orders() == 0 && has(anna, iron) == 1 && upgrades(Tier.GOLD) == 1 && upgrades(Tier.IRON) == 3,
                () -> tier() + ", iron " + upgrades(Tier.IRON) + ", gold " + upgrades(Tier.GOLD));

        // ---- for the whole network, which costs three here: one in the inventory, one in the storage, one crafted
        act(() -> {
            ServerConfig.WIRES_NETWORK_UPGRADE_COST.set(3);
            me.hold(Items.COAL, 1);
            me.hold(gold, 1);
            anna.player.getInventory().setItem(6, new ItemStack(gold));
            manage(anna, Op.UPGRADE, "GOLD");
            var said = said(anna);
            check("for a network only what is missing is crafted", said.startsWith("me.crafting ") && net.tier() == Tier.BASIC && has(anna, gold) == 1 && me.count(gold) == 1, said);
        });
        await(null, 200, () -> me.pushed(Items.COAL) == 1, () -> me.pushed(Items.COAL));
        act(() -> me.work(Items.COAL, gold));
        await("and then all three are paid", 200, () -> net.tier() == Tier.GOLD && orders() == 0 && has(anna, gold) == 0 && me.count(gold) == 0 && upgrades(Tier.GOLD) == 4,
                () -> net.tier() + ", gold " + upgrades(Tier.GOLD) + " " + heard);
        act(() -> {
            fillUp(anna);
            manage(anna, Op.UPGRADE, "BASIC");
            check("exactly those come back", net.tier() == Tier.BASIC && upgrades(Tier.GOLD) == 4 && ground(gold) == 0, upgrades(Tier.GOLD));
            equip(anna, true, 0);
            me.hold(gold, 1);
            me.hold(Items.COAL, 2);
            me.hold(Items.SAND, 2);
            me.patterns(MeWorkshop.process(Items.COAL, 1, gold, 1), MeWorkshop.process(Items.SAND, 1, Items.GLASS, 1));
        });
        await(null, 40, () -> me.knows(Items.GLASS) && me.knows(gold), () -> "no pattern");
        act(() -> me.occupy(Items.GLASS));
        await(null, 100, () -> me.occupied(), () -> me.busy());
        act(() -> manage(anna, Op.UPGRADE, "GOLD"));
        pause(60);
        act(() -> {
            check("a waiting order does not take a part for the whole", orders() == 1 && net.tier() == Tier.BASIC && me.count(gold) == 1, orders());
            me.cancelJobs();
        });
        await(null, 300, () -> me.pushed(Items.COAL) == 2, () -> me.pushed(Items.COAL));
        act(() -> me.work(Items.COAL, gold));
        await("and is paid once the rest is made", 200, () -> net.tier() == Tier.GOLD && orders() == 0 && me.count(gold) == 0, () -> net.tier() + " " + me.count(gold));
        act(() -> {
            ServerConfig.WIRES_NETWORK_UPGRADE_COST.set(1);
            manage(anna, Op.UPGRADE, "BASIC");
            me.hold(gold, 0);
            equip(anna, true, 0);
            edit(anna, WireEdit.upgrade(wire, Tier.BASIC));
            equip(anna, true, 0);
        });

        // ---- and what comes between
        upgradeWhile("the wire is gone: the upgrade stays in the storage", () -> edit(anna, WireEdit.disconnect(wire)), "me.wire_gone");
        act(() -> wire = net.graph.addWire(box(12), box(13), Kind.ITEM).id());
        upgradeWhile("it has that level already", () -> {
            anna.player.getInventory().setItem(6, new ItemStack(gold));
            net.graph.upgrade(wire, Optional.of(new Upgrade(Tier.GOLD, Map.of("foxstweaks:wire_upgrade_gold", 1))));
            anna.player.getInventory().setItem(6, ItemStack.EMPTY);
        }, "hand.tier.has");
        act(() -> {
            net.graph.takeRefunds();
            net.graph.upgrade(wire, Optional.empty());
            net.graph.takeRefunds();
        });
        act(() -> {
            // A member orders, and then is none any more.
            equip(ben, true, 0);
            net.members.put(ben.id(), "Ben");
            me.hold(gold, 0);
            me.hold(Items.COAL, 1);
            heard.clear();
            edit(ben, WireEdit.upgrade(wire, Tier.GOLD));
        });
        await(null, 200, () -> me.pushed(Items.COAL) == 1, () -> me.pushed(Items.COAL));
        act(() -> {
            net.members.clear();
            me.work(Items.COAL, gold);
        });
        await("no rights any more: it stays in the storage", 200, () -> WireOrders.count(ben.player) == 0 && tier() == Tier.BASIC && me.count(gold) == 1 && heard.contains("no_access"),
                () -> heard);
        act(() -> me.hold(gold, 0));
    }

    private void upgradeWhile(String name, Runnable happens, String why) {
        var gold = upgrade(Tier.GOLD);
        act(() -> {
            me.hold(gold, 0);
            me.hold(Items.COAL, 1);
            heard.clear();
            edit(anna, WireEdit.upgrade(wire, Tier.GOLD));
        });
        await(null, 200, () -> me.pushed(Items.COAL) == 1, () -> me.pushed(Items.COAL));
        pause(6);
        act(() -> {
            happens.run();
            me.work(Items.COAL, gold);
        });
        await(name, 200, () -> orders() == 0 && me.count(gold) == 1 && heard.contains(why) && heard.contains("me.in_storage"), () -> orders() + " " + me.count(gold) + " " + heard);
    }

    // ---- wires that craft

    private Status status() {
        return store.status(net.id).get(wire);
    }

    private void set(java.util.function.UnaryOperator<Wire> change) {
        edit(anna, WireEdit.update(change.apply(net.graph.wires().get(wire))));
    }

    private Wire with(Wire w, List<String> filter, boolean deny, long craft) {
        return w.withFilter(WireFilter.of(filter), deny).withCraft(craft);
    }

    /** All bricks and what they are made of, wherever. */
    private long clay() {
        return me.count(Items.BRICK) + me.count(Items.CLAY_BALL) + me.pushed(Items.CLAY_BALL) + chest(14).countItem(Items.BRICK) + ground(Items.BRICK);
    }

    private void crafting() {
        act(() -> {
            bare();
            equip(anna, true, 2);
            put(anna, me.face);
            right(14);
            var from = net.graph.boxOf(node(me.face).getUUID()).id();
            check("a node on an interface is an ME storage", net.graph.nodes().get(node(me.face).getUUID()).storageNetwork(), "");
            wire = net.graph.addWire(from, box(14), Kind.ITEM).id();
            me.patterns(MeWorkshop.process(Items.CLAY_BALL, 1, Items.BRICK, 1));
            me.hold(Items.CLAY_BALL, 100);
        });
        await(null, 40, () -> me.knows(Items.BRICK), () -> "no pattern");
        act(() -> {
            set(w -> with(w, List.of("minecraft:brick"), false, 10));
            check("the option arrives", net.graph.wires().get(wire).craft() == 10 && net.graph.wires().get(wire).crafts(), net.graph.wires().get(wire));
        });
        await("a wire with \"craft when out\" orders what the chest lacks", 200, () -> me.awaited(Items.BRICK) == 10 && status() == Status.CRAFTING,
                () -> me.awaited(Items.BRICK) + " " + status());
        pause(100);
        act(() -> {
            check("one job, however long it takes", me.awaited(Items.BRICK) == 10 && me.busy() == 1 && me.pushed(Items.CLAY_BALL) == 10, me.awaited(Items.BRICK) + " " + me.busy());
            me.work(Items.CLAY_BALL, Items.BRICK);
        });
        await("they arrive, and it says the target has enough", 200, () -> chest(14).countItem(Items.BRICK) == 10 && status() == Status.STOCKED, () -> status());
        pause(60);
        act(() -> {
            check("then nothing more is made", me.busy() == 0 && clay() == 100 && me.count(Items.BRICK) == 0, me.busy() + " " + clay());
            chest(14).removeItem(0, 3);
        });
        await("what is taken out is made again, and no more", 200, () -> me.pushed(Items.CLAY_BALL) == 3, () -> me.pushed(Items.CLAY_BALL));
        act(() -> me.work(Items.CLAY_BALL, Items.BRICK));
        await(null, 200, () -> chest(14).countItem(Items.BRICK) == 10, () -> chest(14).countItem(Items.BRICK));
        act(() -> {
            check("all accounted for", clay() == 97, clay());
            me.hold(Items.BRICK, 50);
        });
        pause(40);
        act(() -> {
            check("a full storage does not overfill the target", chest(14).countItem(Items.BRICK) == 10 && me.count(Items.BRICK) == 50, chest(14).countItem(Items.BRICK));
            chest(14).removeItem(0, 4);
        });
        await("it takes from the storage first", 100, () -> chest(14).countItem(Items.BRICK) == 10 && me.count(Items.BRICK) == 46 && me.busy() == 0, () -> me.count(Items.BRICK));
        act(() -> set(w -> with(w, List.of("minecraft:brick"), false, 60)));
        await("with too few there: moves those, crafts the rest", 200, () -> chest(14).countItem(Items.BRICK) == 56 && me.awaited(Items.BRICK) == 4,
                () -> chest(14).countItem(Items.BRICK) + " " + me.awaited(Items.BRICK));
        act(() -> me.work(Items.CLAY_BALL, Items.BRICK));
        await(null, 100, () -> chest(14).countItem(Items.BRICK) == 60, () -> chest(14).countItem(Items.BRICK));

        // ---- when it does not craft
        act(() -> {
            chest(14).clearContent();
            me.hold(Items.BRICK, 0);
            set(w -> with(w, List.of("minecraft:brick"), true, 10));
        });
        pause(40);
        act(() -> {
            check("not with \"all but these\"", me.busy() == 0, me.busy());
            set(w -> with(w, List.of(), false, 10));
        });
        pause(40);
        act(() -> {
            check("not without a list", me.busy() == 0, me.busy());
            set(w -> with(w, List.of("#c:bricks"), false, 10));
        });
        pause(40);
        act(() -> {
            check("not for a tag", me.busy() == 0, me.busy());
            me.hold(Items.BRICK, 30);
        });
        await("but it stocks what a tag has", 100, () -> chest(14).countItem(Items.BRICK) == 10 && me.count(Items.BRICK) == 20, () -> chest(14).countItem(Items.BRICK));
        act(() -> {
            chest(14).clearContent();
            me.hold(Items.BRICK, 0);
            ServerConfig.WIRES_AUTOCRAFT.set(false);
            set(w -> with(w, List.of("minecraft:brick"), false, 10));
        });
        pause(40);
        act(() -> {
            check("not when the server switched it off", me.busy() == 0, me.busy());
            ServerConfig.WIRES_AUTOCRAFT.set(true);

            for (var i = 0; i < 27; i++)
                chest(14).setItem(i, new ItemStack(Items.DIRT, 64));
        });
        pause(60);
        act(() -> {
            check("not for a chest without room", me.busy() == 0, me.busy());
            chest(14).clearContent();
            set(w -> with(w, List.of("minecraft:brick"), false, Long.MAX_VALUE));
            check("no senseless amounts", net.graph.wires().get(wire).craft() <= WireAmounts.MOST, net.graph.wires().get(wire).craft());
            set(w -> with(w, List.of("minecraft:brick"), false, -5));
            check("nor negative ones", net.graph.wires().get(wire).craft() == 0, net.graph.wires().get(wire).craft());
        });

        // ---- amounts of the entries
        act(() -> {
            me.hold(Items.BRICK, 0);
            me.hold(Items.CLAY_BALL, 50);
            me.hold(Items.OAK_PLANKS, 10);
            set(w -> w.withCraft(40).withFilter(new WireFilter(List.of(List.of(new WireFilter.Entry("#minecraft:planks", WireFilter.Entry.UNSET, 3)),
                    List.of(new WireFilter.Entry("minecraft:brick", 2, 6)))), false));
        });
        await("an entry's own amounts are what is ordered: its stock, and what it keeps in the storage", 200, () -> me.awaited(Items.BRICK) == 8 && me.pushed(Items.CLAY_BALL) == 8,
                () -> me.awaited(Items.BRICK) + " " + status());
        act(() -> me.work(Items.CLAY_BALL, Items.BRICK));
        await("and what arrives", 200, () -> chest(14).countItem(Items.BRICK) == 6 && me.count(Items.BRICK) == 2 && status() == Status.STOCKED, () -> chest(14).countItem(Items.BRICK) + " " + status());
        act(() -> check("a tag's goes for what it covers", chest(14).countItem(Items.OAK_PLANKS) == 3 && me.count(Items.OAK_PLANKS) == 7 && me.busy() == 0, chest(14).countItem(Items.OAK_PLANKS)));
        act(() -> {
            set(w -> with(w, List.of("minecraft:brick"), false, 0));
            chest(14).clearContent();
            me.hold(Items.OAK_PLANKS, 0);
        });
    }

    private Component lacking() {
        return store.missing(net.id).get(wire);
    }

    private void craftingFails() {
        act(() -> {
            me.cancelJobs();
            me.work(Items.CLAY_BALL, Items.BRICK);
            me.hold(Items.BRICK, 0);
            chest(14).clearContent();
            me.hold(Items.CLAY_BALL, 0);
            set(w -> with(w, List.of("minecraft:brick"), false, 10));
        });
        await("missing ingredients: the wire says which", 200, () -> status() == Status.MISSING && key(lacking()).equals("item.minecraft.clay_ball"), () -> status() + " " + lacking());
        act(() -> me.hold(Items.CLAY_BALL, 4));
        pause(60);
        act(() -> check("it does not ask again at once", me.busy() == 0 && status() == Status.MISSING, status()));
        await("but after a pause, and makes as many as it can", 300, () -> me.awaited(Items.BRICK) == 4 && status() == Status.CRAFTING, () -> me.awaited(Items.BRICK) + " " + status());
        act(() -> {
            me.work(Items.CLAY_BALL, Items.BRICK);
            me.patterns();
        });
        await("no pattern: says so", 300, () -> chest(14).countItem(Items.BRICK) == 4 && status() == Status.NO_PATTERN, () -> status());
        act(() -> {
            me.hold(Items.CLAY_BALL, 20);
            me.patterns(MeWorkshop.process(Items.CLAY_BALL, 1, Items.BRICK, 1));
            me.cpus(false);
        });
        await("no crafting CPU: says so", 200, () -> status() == Status.NO_CPU, () -> status());
        act(() -> me.cpus(true));
        await("and goes on by itself when there is one", 300, () -> me.awaited(Items.BRICK) == 6, () -> status());
        act(() -> me.cancelJobs());
        await("cancelled in a terminal: says so and waits", 100, () -> status() == Status.CANCELLED && me.busy() == 0, () -> status());
        act(() -> {
            me.work(Items.CLAY_BALL, Items.BRICK);
            me.hold(Items.BRICK, 0);
            chest(14).clearContent();
            me.hold(Items.SAND, 2);
            me.patterns(MeWorkshop.process(Items.CLAY_BALL, 1, Items.BRICK, 1), MeWorkshop.process(Items.SAND, 1, Items.GLASS, 1));
        });
        await(null, 40, () -> me.knows(Items.GLASS), () -> "no pattern");
        act(() -> me.occupy(Items.GLASS));
        await(null, 100, () -> me.occupied(), () -> me.busy());
        act(() -> set(w -> with(w, List.of("minecraft:brick"), false, 5)));
        await("busy CPUs: says so, a change of the wire asks again at once", 60, () -> status() == Status.CPU_BUSY, () -> status());
        act(() -> me.cancelJobs());
        await("and orders when one is free", 300, () -> me.awaited(Items.BRICK) == 5, () -> status());

        // ---- the wire goes while its job runs
        act(() -> {
            edit(anna, WireEdit.disconnect(wire));
            me.work(Items.CLAY_BALL, Items.BRICK);
        });
        pause(30);
        act(() -> {
            check("a deleted wire's job ends in the storage", me.count(Items.BRICK) == 5 && me.busy() == 0 && chest(14).isEmpty(), me.count(Items.BRICK));
            me.hold(Items.BRICK, 0);
            wire = net.graph.addWire(net.graph.boxOf(node(me.face).getUUID()).id(), box(14), Kind.ITEM).id();
            me.hold(Items.SAND, 8);
            me.hold(Items.CLAY_BALL, 8);
            set(w -> with(w, List.of("minecraft:brick", "minecraft:glass"), false, 8));
        });
        await("two things on one wire: a job each", 300, () -> me.awaited(Items.BRICK) == 8 && me.awaited(Items.GLASS) == 8 && me.busy() == 2,
                () -> me.awaited(Items.BRICK) + " " + me.awaited(Items.GLASS));
        act(() -> {
            me.cancelJobs();
            edit(anna, WireEdit.disconnect(wire));
            ((Container) level.getBlockEntity(me.machine)).clearContent();
            me.hold(Items.SAND, 0);
        });
    }

    private void craftingRestart() {
        act(() -> {
            chest(14).clearContent();
            me.hold(Items.BRICK, 0);
            me.hold(Items.CLAY_BALL, 50);
            wire = net.graph.addWire(net.graph.boxOf(node(me.face).getUUID()).id(), box(14), Kind.ITEM).id();
            set(w -> with(w, List.of("minecraft:brick"), false, 10));
        });
        await(null, 200, () -> me.pushed(Items.CLAY_BALL) == 10, () -> me.pushed(Items.CLAY_BALL));
        pause(20);
        reload();
        pause(100);
        act(() -> {
            check("after a restart the wire knows its job and orders no second", me.awaited(Items.BRICK) == 10 && me.busy() == 1 && me.pushed(Items.CLAY_BALL) == 10 && status() == Status.CRAFTING,
                    me.awaited(Items.BRICK) + " " + me.busy() + " " + status());
            me.work(Items.CLAY_BALL, Items.BRICK);
        });
        await("and stocks the chest when it is done", 200, () -> chest(14).countItem(Items.BRICK) == 10 && status() == Status.STOCKED && me.busy() == 0 && clay() == 50,
                () -> clay() + " " + status());
    }

    private void flux() {
        act(() -> {
            me.fluxCell();
            block(17, AEBlocks.ENERGY_ACCEPTOR.block());
            equip(anna, true, 1);
            right(17);
            me.holdPower(1_000_000);
            wire = net.graph.addWire(net.graph.boxOf(node(me.face).getUUID()).id(), box(17), Kind.ENERGY).id();
        });
        await("power leaves an ME storage with Applied Flux", 100, () -> me.storedPower() < 1_000_000, () -> me.storedPower() + " " + status());
        act(() -> store.apply(net, WireEdit.disconnect(wire)));
    }

    private void fluids() {
        act(() -> {
            block(15, Blocks.CAULDRON);
            equip(anna, true, 1);
            right(15);
            me.hold(Items.ICE, 5);
            me.patterns(MeWorkshop.process(Items.ICE, 1, Fluids.WATER, 1000));
            wire = net.graph.addWire(net.graph.boxOf(node(me.face).getUUID()).id(), box(15), Kind.FLUID).id();
            set(w -> with(w, List.of("minecraft:water"), false, 1000));
        });
        await("a fluid is crafted too", 300, () -> me.awaited(Fluids.WATER) == 1000 && me.pushed(Items.ICE) == 1, () -> me.awaited(Fluids.WATER) + " " + status());
        act(() -> me.work(Items.ICE, Fluids.WATER, 1000));
        await("and fills the cauldron, once", 200, () -> level.getBlockState(pos(15)).is(Blocks.WATER_CAULDRON) && level.getBlockState(pos(15)).getValue(LayeredCauldronBlock.LEVEL) == 3
                && status() == Status.STOCKED, () -> level.getBlockState(pos(15)) + " " + status());
        pause(40);
        act(() -> {
            check("no second bucket", me.count(Items.ICE) == 4 && me.count(Fluids.WATER) == 0 && me.busy() == 0, me.count(Items.ICE));
            var energy = new Wire(1, 1, 2, Kind.ENERGY, List.of("minecraft:brick"), false, 0, 0, dev.watdafawx.foxstweaks.wires.Split.PRIORITY, true, Optional.empty(), Optional.empty())
                    .withCraft(10);
            check("power is never crafted", !energy.crafts() || !energy.kind().craftable(), energy);
        });
    }
}
