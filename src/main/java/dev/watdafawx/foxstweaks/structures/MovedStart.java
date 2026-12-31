package dev.watdafawx.foxstweaks.structures;

/** Implemented on {@code StructureStart}: how many chunks a start stands away from the chunk that holds it, saved with it. */
public interface MovedStart {
    void foxstweaks$setMoved(int chunksX, int chunksZ);

    int foxstweaks$movedX();

    int foxstweaks$movedZ();
}
