package dev.watdafawx.foxstweaks.wires;

/**
 * Why a wire did or did not move something the last time the engine looked. Not saved. {@code PAUSED}: a linked end is out of reach. {@code SLOT_GONE}:
 * a chosen slot is not there any more ({@link SlotRules}), said also while the others go on working. The
 * last row is about wires with "craft when out" ({@link Wire#craft}); {@code STOCKED}: the target has as much as it should.
 */
public enum Status {
    IDLE, MOVING, NOTHING_TO_MOVE, FULL, UNLOADED, OFF, PAUSED, SLOT_GONE,
    STOCKED, CRAFTING, NO_PATTERN, MISSING, NO_CPU, CPU_BUSY, CANCELLED
}
