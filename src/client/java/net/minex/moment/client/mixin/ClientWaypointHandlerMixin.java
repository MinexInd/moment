package net.minex.moment.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import net.minecraft.client.waypoints.ClientWaypointManager;
import net.minecraft.world.waypoints.TrackedWaypoint;

/**
 * A replay clip can start after a waypoint's track packet, so an update arrives for an
 * entry the client never had; vanilla dereferences the missing map entry and disconnects
 * with an NPE. Drop updates for unknown waypoints instead.
 */
@Mixin(ClientWaypointManager.class)
public abstract class ClientWaypointHandlerMixin {
	@Shadow
	private Map<?, ?> waypoints;

	@Inject(method = "updateWaypoint(Lnet/minecraft/world/waypoints/TrackedWaypoint;)V", at = @At("HEAD"), cancellable = true)
	private void moment$skipUnknownWaypointUpdate(TrackedWaypoint waypoint, CallbackInfo ci) {
		if (!waypoints.containsKey(waypoint.id())) {
			ci.cancel();
		}
	}
}
