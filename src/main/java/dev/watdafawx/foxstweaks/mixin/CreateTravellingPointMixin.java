package dev.watdafawx.foxstweaks.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.trains.graph.TrackEdge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Guards Create's {@code TravellingPoint#travel} against a null reverse {@link TrackEdge} when a
 * client's {@code TrackGraph} has a half-synced or asymmetric connection (e.g. multiplayer track
 * edits near a reversing or approaching train), which otherwise crashes the client tick with an NPE
 * in {@code CarriageSyncData#approach}.
 */
@Mixin(targets = "com.simibubi.create.content.trains.entity.TravellingPoint", remap = false)
public abstract class CreateTravellingPointMixin {
    @WrapOperation(
            method = "travel(Lcom/simibubi/create/content/trains/graph/TrackGraph;DLcom/simibubi/create/content/trains/entity/TravellingPoint$ITrackSelector;Lcom/simibubi/create/content/trains/entity/TravellingPoint$IEdgePointListener;Lcom/simibubi/create/content/trains/entity/TravellingPoint$ITurnListener;Lcom/simibubi/create/content/trains/entity/TravellingPoint$IPortalListener;)D",
            require = 0,
            at = @At(value = "INVOKE",
                    target = "Lcom/simibubi/create/content/trains/graph/TrackEdge;canTravelTo(Lcom/simibubi/create/content/trains/graph/TrackEdge;)Z")
    )
    private boolean foxstweaks$guardNullEdge(TrackEdge instance, TrackEdge other, Operation<Boolean> original) {
        if (instance == null || other == null) {
            return false;
        }
        return original.call(instance, other);
    }
}
