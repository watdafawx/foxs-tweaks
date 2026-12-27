package dev.watdafawx.foxstweaks.wires.me;

import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import net.minecraft.network.chat.Component;

/**
 * One thing the ME network is asked to craft. What comes out always goes into the ME storage, as with a job started at a terminal: so
 * whatever happens to who asked for it, it cannot get lost.
 */
public interface MeCraft {
    enum State {
        CALCULATING, RUNNING,
        /** The job is over and was not cancelled. The items are in the storage, unless someone took them already. */
        DONE,
        NO_PATTERN, MISSING, NO_CPU, CPU_BUSY, CANCELLED, OFFLINE;

        public boolean working() {
            return this == CALCULATING || this == RUNNING;
        }

        public boolean failed() {
            return !working() && this != DONE;
        }
    }

    /** Goes one step further and says how it stands. Not to be called again after it is over. */
    State tick();

    /** AE2's id of the running job, for finding it again after a restart. */
    @Nullable UUID job();

    /** What is missing, for {@code MISSING}. */
    @Nullable Component missing();

    /** Nobody waits for it any more. A job that is running goes on, into the storage. */
    void drop();
}
