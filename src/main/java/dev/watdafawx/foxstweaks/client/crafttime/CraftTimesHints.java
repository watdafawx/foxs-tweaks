package dev.watdafawx.foxstweaks.client.crafttime;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AmountFormat;
import appeng.client.gui.AEBaseScreen;
import appeng.client.gui.me.common.MEStorageScreen;
import appeng.client.gui.me.common.RepoSlot;
import appeng.client.gui.widgets.Scrollbar;
import dev.watdafawx.foxstweaks.crafttime.CraftTimes;
import dev.watdafawx.foxstweaks.crafttime.EcoStatus;
import dev.watdafawx.foxstweaks.crafttime.Guard;
import dev.watdafawx.foxstweaks.crafttime.Hints;
import dev.watdafawx.foxstweaks.crafttime.Hints.Sum;
import dev.watdafawx.foxstweaks.crafttime.Report.State;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ContainerScreenEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

/**
 * Times outside the items of a job: in the CPU list of the crafting status, below the tooltip of what a terminal can craft, and in ME
 * Requester's rows. As everywhere here the screens are only read, and what is clicked stays theirs.
 */
public final class CraftTimesHints {
    private static final String REQUESTER = "com.almostreliable.merequester.client.abstraction.AbstractRequesterScreen";
    /** How long an answer is good for, in milliseconds. */
    private static final int GOOD = 1000;
    /** AE2's CPU list: six buttons, which start here in it. */
    private static final int CPU_X = 8, CPU_Y = 19, CPU_ROWS = 6;
    /** In each button the item starts here; the time ends just before it. */
    private static final int CPU_ICON = 55;
    /** ME Requester's rows: their height, and where in a row the item and the bar with its state are. */
    private static final int ROW = 19, ITEM_X = 27, BAR_X = 47, BAR_Y = 15, BAR_W = 118;

    /** A place on the screen. {@code text} is null where there is only something to read under the mouse. */
    public record Box(Rect2i at, @Nullable String text, boolean stuck, int right, int bottom, List<Component> words) {
    }

    private static Hints.@Nullable Cpus cpus;
    private static final Map<AEKey, Hints.Item> KNOWN = new HashMap<>();
    private static final Map<AEKey, Long> ASKED = new HashMap<>();

    private CraftTimesHints() {
    }

    static void init() {
        CraftTimes.clientHints(told -> cpus = told, told -> {
            if (Minecraft.getInstance().screen instanceof AbstractContainerScreen<?> s && s.getMenu().containerId == told.menu())
                for (var item : told.items())
                    KNOWN.put(item.what(), item);
        });
        var bus = NeoForge.EVENT_BUS;
        bus.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> forget());
        bus.addListener((ScreenEvent.Closing e) -> forget());
        bus.addListener((ClientTickEvent.Post e) -> Guard.run(Guard.Part.HINTS, CraftTimesHints::ask));
        bus.addListener((ContainerScreenEvent.Render.Foreground e) -> {
            var screen = e.getContainerScreen();
            var g = e.getGuiGraphics();
            g.pose().pushPose();
            g.pose().translate(-screen.getGuiLeft(), -screen.getGuiTop(), 0);

            for (var box : boxes(screen))
                if (box.text != null)
                    CraftTimesCells.label(g, box.text, box.right, box.bottom, true, box.stuck, CraftTimesCells.ink(screen));

            g.pose().popPose();
        });
        bus.addListener((ScreenEvent.Render.Post e) -> {
            if (CraftTimesCells.theirs == null)
                return;

            for (var box : boxes(e.getScreen()))
                if (!box.words.isEmpty() && box.at.contains(e.getMouseX(), e.getMouseY())) {
                    Guard.run(Guard.Part.HINTS, () -> CraftTimesCells.tooltip(e.getScreen(), e.getGuiGraphics(), box.words, CraftTimesCells.theirs));
                    return;
                }
        });
    }

    private static void forget() {
        cpus = null;
        KNOWN.clear();
        ASKED.clear();
    }

    /** All there is to show on that screen now. */
    public static List<Box> boxes(@Nullable Screen screen) {
        var boxes = new ArrayList<Box>();

        if (screen instanceof AbstractContainerScreen<?> s) {
            if (cpus != null && cpus.menu() == s.getMenu().containerId)
                Guard.run(Guard.Part.CPUS, () -> cpus(s, boxes));
            if (!KNOWN.isEmpty())
                Guard.run(Guard.Part.HINTS, () -> items(s, boxes));
        }
        return boxes;
    }

    // ---- the CPUs

    private static void cpus(AbstractContainerScreen<?> screen, List<Box> boxes) {
        var sums = new HashMap<Integer, Sum>();
        for (var cpu : cpus.cpus())
            sums.put(cpu.serial(), cpu.sum());

        if (sums.isEmpty())
            return;

        if (EcoStatus.panel(screen.getMenu()) instanceof Object panel) {
            CraftTimesAddons.ecoCpus(screen.getMenu(), panel, (serial, x, y) -> cpu(boxes, sums.get(serial), x, y));
            return;
        }

        // AE2's list, or AdvancedAE's copy of it.
        if (!(screen instanceof AEBaseScreen<?>) || !(((Map<?, ?>) EcoStatus.get(EcoStatus.get(screen, "widgets"), "compositeWidgets")).get("selectCpuList") instanceof Object list))
            return;

        var at = (Rect2i) EcoStatus.get(list, "bounds");
        var from = ((Scrollbar) EcoStatus.get(list, "scrollbar")).getCurrentScroll();
        var all = (List<?>) EcoStatus.call(EcoStatus.get(screen.getMenu(), "cpuList"), "cpus");

        for (var i = 0; i < CPU_ROWS && from + i < all.size(); i++)
            cpu(boxes, sums.get((Integer) EcoStatus.call(all.get(from + i), "serial")), screen.getGuiLeft() + at.getX() + CPU_X,
                    screen.getGuiTop() + at.getY() + CPU_Y + i * (CraftTimesCells.H + 1));
    }

    private static void cpu(List<Box> boxes, @Nullable Sum sum, int x, int y) {
        if (sum != null)
            boxes.add(new Box(new Rect2i(x, y, CraftTimesCells.W, CraftTimesCells.H), text(sum), sum.state() == State.SLOW, x + CPU_ICON - 1, y + CraftTimesCells.H - 2, words(sum)));
    }

    private static String text(Sum sum) {
        return switch (sum.state()) {
            case SLOW -> Component.translatable("foxstweaks.crafttime.stuck").getString();
            case SUSPENDED -> Component.translatable("foxstweaks.crafttime.paused").getString();
            default -> sum.total() < 0 ? "?" : (sum.unknown() > 0 ? "\u2265" : "") + CraftTimesClient.time(sum.total());
        };
    }

    private static List<Component> words(Sum sum) {
        var words = new ArrayList<Component>();

        switch (sum.state()) {
            case SLOW -> {
                words.add(Component.translatable("foxstweaks.crafttime.stuck").withColor(CraftTimesClient.onDark(State.SLOW) & 0xFFFFFF));
                words.add(grey("foxstweaks.crafttime.tip.cpu"));
            }
            case SUSPENDED -> words.add(Component.translatable("foxstweaks.crafttime.state.suspended"));
            default -> {
                words.add(sum.total() < 0 ? grey("foxstweaks.crafttime.learning") : Component.translatable("foxstweaks.crafttime.tip.time", CraftTimesClient.time(sum.total())));
                if (sum.total() >= 0 && sum.unknown() > 0)
                    words.add(grey("foxstweaks.crafttime.tip.unknown", sum.unknown()));
            }
        }
        return words;
    }

    // ---- items

    private interface Asked {
        void row(AEKey what, long batch, boolean making, int y);
    }

    /** The rows of ME Requester's screens, on the block and in the terminals. False for another screen. */
    private static boolean rows(AbstractContainerScreen<?> screen, Asked each) {
        Class<?> type = screen.getClass();
        while (type != null && !type.getName().equals(REQUESTER))
            type = type.getSuperclass();

        if (type == null)
            return false;

        var lines = (List<?>) EcoStatus.get(screen, "lines");
        int from = ((Scrollbar) EcoStatus.get(screen, "scrollbar")).getCurrentScroll(), rows = (int) EcoStatus.get(screen, "rowAmount");

        for (var i = 0; i < rows && from + i < lines.size(); i++)
            // In a terminal there are lines with the requesters' names between them.
            if (!(lines.get(from + i) instanceof String) && EcoStatus.call(lines.get(from + i), "getKey") instanceof AEKey key)
                each.row(key, (long) EcoStatus.call(lines.get(from + i), "getBatch"), ((Enum<?>) EcoStatus.call(lines.get(from + i), "getClientStatus")).name().equals("LINK"),
                        screen.getGuiTop() + (i + 1) * ROW + 1);

        return true;
    }

    /** What a terminal would craft if it were clicked. */
    private static @Nullable AEKey craftable(AbstractContainerScreen<?> screen) {
        return screen instanceof MEStorageScreen<?> && screen.getMenu().getCarried().isEmpty() && screen.getSlotUnderMouse() instanceof RepoSlot slot && slot.isCraftable()
                ? slot.getEntry().getWhat() : null;
    }

    private static void ask() {
        var player = Minecraft.getInstance().player;

        if (player == null || !(Minecraft.getInstance().screen instanceof AEBaseScreen<?> screen) || !player.connection.hasChannel(Hints.Ask.TYPE))
            return;

        var now = Util.getMillis();
        var keys = new ArrayList<AEKey>();

        if (!rows(screen, (what, batch, making, y) -> want(keys, what, now)))
            want(keys, craftable(screen), now);
        if (!keys.isEmpty())
            PacketDistributor.sendToServer(new Hints.Ask(screen.getMenu().containerId, keys));
    }

    private static void want(List<AEKey> keys, @Nullable AEKey what, long now) {
        if (what != null && keys.size() < Hints.MOST && now - ASKED.getOrDefault(what, now - GOOD) >= GOOD) {
            ASKED.put(what, now);
            keys.add(what);
        }
    }

    private static void items(AbstractContainerScreen<?> screen, List<Box> boxes) {
        if (rows(screen, (what, batch, making, y) -> row(screen, boxes, what, batch, making, y)))
            return;

        if (craftable(screen) instanceof AEKey what && KNOWN.get(what) instanceof Hints.Item item) {
            var slot = screen.getSlotUnderMouse();
            boxes.add(new Box(new Rect2i(screen.getGuiLeft() + slot.x - 1, screen.getGuiTop() + slot.y - 1, 18, 18), null, false, 0, 0, terminal(item)));
        }
    }

    private static List<Component> terminal(Hints.Item item) {
        var words = new ArrayList<Component>();
        for (var making : item.making())
            words.add(making(item, making));

        if (item.each() >= 0) {
            long one = item.what().getAmountPerUnit(), many = item.what() instanceof AEItemKey ? 64 : 16 * one;
            words.add(Component.translatable("foxstweaks.crafttime.tip.each", amount(item, one), CraftTimesClient.time(item.ticks(one)), amount(item, many),
                    CraftTimesClient.time(item.ticks(many))));
            words.add(grey("foxstweaks.crafttime.tip.alone"));
        }
        if (item.lastTicks() > 0)
            words.add(grey("foxstweaks.crafttime.tip.last_all", amount(item, item.lastAmount()), CraftTimesClient.time(item.lastTicks())));

        return words;
    }

    private static void row(AbstractContainerScreen<?> screen, List<Box> boxes, AEKey what, long batch, boolean making, int y) {
        var item = KNOWN.get(what);
        if (item == null)
            return;

        // Two requesters can want the same: the job of this one's size is most likely its own.
        var job = !making ? null : item.making().stream().filter(m -> m.amount() == batch).findFirst().orElse(item.making().isEmpty() ? null : item.making().getFirst());
        var words = new ArrayList<Component>();

        if (job != null)
            words.addAll(words(job.sum()));
        else if (item.each() >= 0)
            words.add(Component.translatable("foxstweaks.crafttime.tip.batch", amount(item, batch), CraftTimesClient.time(item.ticks(batch))));
        else
            words.add(grey("foxstweaks.crafttime.tip.no_time"));

        if (job == null && item.each() >= 0)
            words.add(grey("foxstweaks.crafttime.tip.alone"));
        if (item.lastTicks() > 0)
            words.add(grey("foxstweaks.crafttime.tip.last_all", amount(item, item.lastAmount()), CraftTimesClient.time(item.lastTicks())));

        int x = screen.getGuiLeft() + ITEM_X;
        boxes.add(new Box(new Rect2i(x - 1, y, 18, 18), job == null ? null : text(job.sum()), job != null && job.sum().state() == State.SLOW, x + 16, y + 17, words));
        // Where ME Requester says what the request is doing.
        boxes.add(new Box(new Rect2i(screen.getGuiLeft() + BAR_X, y + BAR_Y, BAR_W, 2), null, false, 0, 0, words));
    }

    private static Component making(Hints.Item item, Hints.Making making) {
        var sum = making.sum();
        var amount = amount(item, making.amount());

        return switch (sum.state()) {
            case SLOW -> Component.translatable("foxstweaks.crafttime.making.stuck", amount).withColor(CraftTimesClient.onDark(State.SLOW) & 0xFFFFFF);
            case SUSPENDED -> Component.translatable("foxstweaks.crafttime.making.suspended", amount);
            default -> sum.total() < 0 ? Component.translatable("foxstweaks.crafttime.making", amount)
                    : Component.translatable("foxstweaks.crafttime.making.time", amount, (sum.unknown() > 0 ? "\u2265 " : "") + CraftTimesClient.time(sum.total()));
        };
    }

    private static String amount(Hints.Item item, long amount) {
        return item.what().formatAmount(amount, AmountFormat.FULL);
    }

    private static Component grey(String key, Object... with) {
        return Component.translatable(key, with).withStyle(ChatFormatting.GRAY);
    }

    /** For the dev check. */
    public static Hints.@Nullable Item known(AEKey what) {
        return KNOWN.get(what);
    }
}
