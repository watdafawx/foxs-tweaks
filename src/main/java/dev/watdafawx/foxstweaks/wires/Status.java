package dev.watdafawx.foxstweaks.wires;

/** Why a wire did or did not move something the last time the engine looked. Not saved. {@code PAUSED}: a linked end is out of reach. */
public enum Status {
    IDLE, MOVING, NOTHING_TO_MOVE, FULL, UNLOADED, OFF, PAUSED
}
