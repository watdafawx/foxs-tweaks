package dev.watdafawx.foxstweaks.wires;

/**
 * Why a wire did or did not move something the last time the engine looked. Not saved. {@code PAUSED}: a linked end is out of reach. The
 * last row is about wires with "craft when out" ({@link Wire#craft}); {@code STOCKED}: the target has as much as it should.
 */
public enum Status {
    IDLE, MOVING, NOTHING_TO_MOVE, FULL, UNLOADED, OFF, PAUSED,
    STOCKED, CRAFTING, NO_PATTERN, MISSING, NO_CPU, CPU_BUSY, CANCELLED
}
