package dev.watdafawx.foxstweaks.structures;

import java.util.List;

import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;

/**
 * Where one structure start stands: its piece boxes, which tier it ranks in and whether it is scenery.
 * The sizes are those the design was measured with: width of the start's own box (inflated when the structure adapts terrain).
 */
record Footprint(BoundingBox[] pieces, BoundingBox bounds, BoundingBox box, Tier tier, boolean decoration) {
    /** Order matters: a lower ordinal outranks a higher one. */
    enum Tier {
        LANDMARK, SMALL, UNDERGROUND
    }

    private static final int LANDMARK_WIDTH = 48;
    private static final int DECORATION_WIDTH = 4;
    /** Shared blocks below this are a touching corner, not a visible clash. */
    private static final long SIGNIFICANT = 64;

    static Footprint of(StructureStart start) {
        List<StructurePiece> list = start.getPieces();
        BoundingBox[] pieces = new BoundingBox[list.size()];
        for (int i = 0; i < pieces.length; i++)
            pieces[i] = list.get(i).getBoundingBox();

        BoundingBox bounds = BoundingBox.encapsulatingBoxes(List.of(pieces)).orElseThrow();
        BoundingBox box = start.getBoundingBox();
        int width = Math.max(box.getXSpan(), box.getZSpan());

        Tier tier = start.getStructure().step() != GenerationStep.Decoration.SURFACE_STRUCTURES ? Tier.UNDERGROUND
                : width >= LANDMARK_WIDTH ? Tier.LANDMARK : Tier.SMALL;

        return new Footprint(pieces, bounds, box, tier, pieces.length == 1 && width <= DECORATION_WIDTH);
    }

    boolean clashes(Footprint other) {
        if (!bounds.intersects(other.bounds))
            return false;

        long volume = 0;
        for (BoundingBox a : pieces) {
            if (!a.intersects(other.bounds))
                continue;

            for (BoundingBox b : other.pieces) {
                long x = Math.min(a.maxX(), b.maxX()) - Math.max(a.minX(), b.minX()) + 1;
                long y = Math.min(a.maxY(), b.maxY()) - Math.max(a.minY(), b.minY()) + 1;
                long z = Math.min(a.maxZ(), b.maxZ()) - Math.max(a.minZ(), b.minZ()) + 1;
                if (x <= 0 || y <= 0 || z <= 0)
                    continue;

                volume += x * y * z;
                if (volume >= SIGNIFICANT)
                    return true;
            }
        }

        return false;
    }
}
