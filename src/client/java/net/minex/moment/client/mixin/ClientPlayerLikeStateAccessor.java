package net.minex.moment.client.mixin;

import net.minecraft.client.network.ClientPlayerLikeState;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Allows smooth cape/render-state updates during replay interpolation. */
@Mixin(ClientPlayerLikeState.class)
public interface ClientPlayerLikeStateAccessor {
	@Accessor("x")
	double moment$getX();

	@Accessor("x")
	void moment$setX(double x);

	@Accessor("y")
	double moment$getY();

	@Accessor("y")
	void moment$setY(double y);

	@Accessor("z")
	double moment$getZ();

	@Accessor("z")
	void moment$setZ(double z);

	@Accessor("lastX")
	void moment$setLastX(double lastX);

	@Accessor("lastY")
	void moment$setLastY(double lastY);

	@Accessor("lastZ")
	void moment$setLastZ(double lastZ);

	@Accessor("velocity")
	void moment$setVelocity(Vec3d velocity);

	@Accessor("movement")
	float moment$getMovement();

	@Accessor("movement")
	void moment$setMovement(float movement);

	@Accessor("lastMovement")
	void moment$setLastMovement(float lastMovement);

	@Accessor("distanceMoved")
	float moment$getDistanceMoved();

	@Accessor("distanceMoved")
	void moment$setDistanceMoved(float distanceMoved);

	@Accessor("lastDistanceMoved")
	void moment$setLastDistanceMoved(float lastDistanceMoved);
}
