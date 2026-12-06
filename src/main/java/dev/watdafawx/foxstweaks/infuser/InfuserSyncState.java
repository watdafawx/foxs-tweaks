package dev.watdafawx.foxstweaks.infuser;

import org.jetbrains.annotations.Nullable;

/**
 * Client copy of the last {@link InfuserApothNetwork.Sync} the server sent. Lives in common code (no client class) so
 * the common enchantment-list hook ({@link InfuserHooks}) can read it while the client rebuilds an infuser's list.
 * One open container at a time, so one slot is enough; a sync for another container id is ignored by readers.
 */
public final class InfuserSyncState {
    private static volatile InfuserApothNetwork.Sync last;
    /** Bumped on every sync so the screen can tell a fresh one from the one it already drew. */
    private static volatile int version;

    private InfuserSyncState() {
    }

    public static void accept(InfuserApothNetwork.Sync sync) {
        last = sync;
        version++;
    }

    @Nullable
    public static InfuserApothNetwork.Sync get(int containerId) {
        var sync = last;
        return sync != null && sync.containerId() == containerId ? sync : null;
    }

    public static int version() {
        return version;
    }

    /** Local echo of a slider change, so the screen does not snap back while the server's answer is on its way. */
    public static void echo(int containerId, boolean infusion, int eterna, int quanta, int arcana) {
        var sync = get(containerId);
        if (sync != null)
            accept(sync.withStored(infusion, eterna, quanta, arcana));
    }

    public static void clear() {
        last = null;
        version++;
    }
}
