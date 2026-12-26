package dev.watdafawx.foxstweaks.client.effects;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Works out, from nothing but the remaining times the client sees, which effects something keeps refreshing and which will
 * really end. Holds no Minecraft type and reads no clock, so {@code client/dev/EffectsCheck} can feed it made-up timelines.
 *
 * <p>The server never says why an effect is there. What it does send is a new instance each time an effect is topped up, and
 * the remaining time then jumps up instead of falling by one a tick. {@link #TOPS_FOR_KEPT} of those before it ran out means
 * gear, a beacon or the like is holding it.
 */
public final class EffectTracker {
    /** An effect this short (2.5 s) is over before a card about it could be read. */
    public static final int SHORT = 50;
    /** How long a dot stays, at least: 1.5 s. */
    public static final int DOT_TICKS = 30;
    /** Top-ups further apart than this (35 s) are someone drinking potions, not gear. */
    public static final int MAX_INTERVAL = 700;
    /** A hidden countdown comes back once it is this close to its end: 30 s. */
    public static final int RUNNING_OUT = 600;
    public static final int TOPS_FOR_KEPT = 2;
    public static final int INFINITE = -1;

    /** How an effect is shown. */
    public enum Look {
        /** Not shown; only its history is kept for a moment. */
        NONE,
        /** A short one-off: a dot beside the ring that moves nothing. */
        DOT,
        /** A card with a burning fuse. */
        COUNTDOWN,
        /** A segment of the ring. */
        KEPT
    }

    /** One effect as the client holds it this tick. {@code token} changes identity with every packet about the effect. */
    public record Seen(String id, Object token, int left, int amplifier, boolean harmful) {
    }

    public static final class Entry {
        public final String id;
        /** Place in the ring, given once per session, so a returning effect takes its old place and nothing shuffles. */
        public final int order;
        public Object token;
        public int left;
        /** The time it was last given, for the length of the fuse. */
        public int full;
        public int amplifier;
        public boolean harmful;
        public Look look = Look.NONE;
        /** Was in the ring since it was last applied afresh. */
        public boolean wasKept;
        /** Ticks since it is shown the way it is now. */
        public int shownFor;
        /** Something is refreshing it right now; for a harmful one that means a card without a fuse. */
        public boolean steady;

        private int packet;
        private long startedAt, lastTop, goneAt = -1, shownAt;
        private int tops;
        private final int[] intervals = new int[4];

        private Entry(String id, int order) {
            this.id = id;
            this.order = order;
        }

        /** The slowest of the last few refreshes, in ticks: one late refresh must not look like the end. */
        public int interval() {
            int slowest = 1;

            for (int i : intervals)
                slowest = Math.max(slowest, i);

            return slowest;
        }

        public boolean present() {
            return goneAt < 0;
        }

        public boolean infinite() {
            return left == INFINITE;
        }

        private boolean isShort() {
            return !infinite() && full <= SHORT;
        }

        /** Long enough for several refreshes of a short effect to be missed. */
        private int linger() {
            return 3 * interval() + 20;
        }
    }

    private final Map<String, Entry> entries = new HashMap<>();
    private final Map<String, Integer> places = new HashMap<>();
    private long now;

    public void clear() {
        entries.clear();
        places.clear();
    }

    /**
     * One tick.
     *
     * @param resent the server just sent everything again (new dimension, respawn), so new instances mean nothing
     */
    public void observe(List<Seen> seen, boolean resent) {
        now++;

        for (Seen s : seen) {
            Entry e = entries.get(s.id());

            if (e == null) {
                e = new Entry(s.id(), places.computeIfAbsent(s.id(), k -> places.size()));
                entries.put(s.id(), e);
                start(e, s);
            }
            else if (!e.present()) {
                long gap = now - e.goneAt;
                boolean again = gap <= 5 || e.look == Look.KEPT || e.steady
                        || e.isShort() && now - e.lastTop <= Math.max(100, e.linger());

                if (again)
                    refresh(e, s);
                else
                    start(e, s);
            }
            else if (s.token() != e.token) {
                if (!resent && s.left() != INFINITE && !e.infinite() && s.left() >= e.left && !isSync(e, s))
                    refresh(e, s);
                else if (s.amplifier() != e.amplifier || s.left() > e.left || s.left() == INFINITE)
                    e.full = s.left();

                e.packet = s.left();
            }

            e.token = s.token();
            e.left = s.left();
            e.amplifier = s.amplifier();
            e.harmful = s.harmful();
            e.goneAt = -1;
        }

        for (Entry e : entries.values()) {
            if (e.present() && seen.stream().noneMatch(s -> s.id().equals(e.id)))
                e.goneAt = now;

            Look was = e.look;
            decide(e);
            e.shownFor = e.look == was ? e.shownFor + 1 : 0;
        }

        entries.values().removeIf(e -> e.look == Look.NONE && !e.present() && now - e.goneAt > Math.max(200, e.linger()));
    }

    /** The server repeats an effect's time every 600 ticks. On a slow server that is a small jump up, but no refresh. */
    private static boolean isSync(Entry e, Seen s) {
        int rest = s.left() % 600;
        return (rest == 0 || rest >= 597) && s.left() < e.packet - 3;
    }

    private void start(Entry e, Seen s) {
        e.startedAt = now;
        e.lastTop = now;
        e.tops = 0;
        e.wasKept = false;
        e.steady = false;
        e.full = s.left();
        e.packet = s.left();
        java.util.Arrays.fill(e.intervals, 0);
    }

    private void refresh(Entry e, Seen s) {
        int since = (int) (now - e.lastTop);

        if (since > MAX_INTERVAL) {
            start(e, s);
            return;
        }

        e.intervals[e.tops % e.intervals.length] = since;
        e.tops++;
        e.lastTop = now;
        e.full = s.left();
        e.packet = s.left();
    }

    private void decide(Entry e) {
        long since = now - e.lastTop;
        boolean topped = e.tops >= TOPS_FOR_KEPT;
        int interval = e.interval();
        // A long one is given up as soon as a refresh is clearly overdue, so its countdown can be seen.
        int patience = e.isShort() ? e.linger() : interval + Math.clamp(interval, 50, 100);

        if (e.present()) {
            e.steady = e.infinite() || topped && since <= patience;

            if (e.steady)
                show(e, e.harmful ? Look.COUNTDOWN : Look.KEPT);
            else if (e.isShort() && !topped)
                show(e, Look.DOT);
            else if (!e.isShort() || e.look == Look.NONE)
                show(e, Look.COUNTDOWN);
            // else: a short one whose refreshes stopped stays as it is for its last moment

            return;
        }

        long until = switch (e.look) {
            case NONE -> -1;
            // Came a second time: a third is likely, and the dot blinking in between would be worse than one that lingers.
            case DOT -> Math.max(e.shownAt + DOT_TICKS, e.tops > 0 ? e.lastTop + 2 * interval + 10 : e.goneAt);
            // Taken away with time left on it: the gear came off. Ran out: the next refresh may still come.
            default -> e.steady ? e.left > SHORT ? e.goneAt + 20 : e.lastTop + e.linger() : e.goneAt - 1;
        };

        if (now > until)
            e.look = Look.NONE;
    }

    private void show(Entry e, Look look) {
        if (e.look == Look.NONE)
            e.shownAt = now;

        e.look = look;

        if (look == Look.KEPT)
            e.wasKept = true;
    }

    public Entry get(String id) {
        return entries.get(id);
    }

    /** The ring, in its lasting order. */
    public List<Entry> kept() {
        return with(Look.KEPT, Comparator.comparingInt(e -> e.order));
    }

    /** Harmful first, then whatever ends soonest. */
    public List<Entry> countdowns() {
        return with(Look.COUNTDOWN, Comparator.<Entry>comparingInt(e -> e.harmful ? 0 : 1)
                .thenComparingInt(e -> e.steady || e.infinite() ? Integer.MAX_VALUE : e.left).thenComparingInt(e -> e.order));
    }

    public List<Entry> dots() {
        return with(Look.DOT, Comparator.comparingLong(e -> e.shownAt));
    }

    private List<Entry> with(Look look, Comparator<Entry> by) {
        List<Entry> out = new ArrayList<>();

        for (Entry e : entries.values())
            if (e.look == look)
                out.add(e);

        out.sort(by);
        return out;
    }

    /** Whether a hidden effect stays off the HUD: not once it is really going to end. */
    public static boolean staysHidden(Entry e) {
        return !e.harmful && (e.look != Look.COUNTDOWN || !e.wasKept && !e.infinite() && e.left > RUNNING_OUT);
    }
}
