package net.minex.moment.client.mixin;

import net.minecraft.client.entity.ClientAvatarState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Allows smooth cape/render-state updates during replay interpolation. */
@Mixin(ClientAvatarState.class)
public interface ClientPlayerLikeStateAccessor {
	@Accessor("xCloak")
	double moment$getX();

	@Accessor("xCloak")
	void moment$setX(double x);

	@Accessor("yCloak")
	double moment$getY();

	@Accessor("yCloak")
	void moment$setY(double y);

	@Accessor("zCloak")
	double moment$getZ();

	@Accessor("zCloak")
	void moment$setZ(double z);

	@Accessor("xCloakO")
	void moment$setLastX(double lastX);

	@Accessor("yCloakO")
	void moment$setLastY(double lastY);

	@Accessor("zCloakO")
	void moment$setLastZ(double lastZ);

	@Accessor("deltaMovementOnPreviousTick")
	void moment$setVelocity(Vec3 velocity);

	@Accessor("bob")
	float moment$getMovement();

	@Accessor("bob")
	void moment$setMovement(float movement);

	@Accessor("bobO")
	void moment$setLastMovement(float lastMovement);

	@Accessor("walkDist")
	float moment$getDistanceMoved();

	@Accessor("walkDist")
	void moment$setDistanceMoved(float distanceMoved);

	@Accessor("walkDistO")
	void moment$setLastDistanceMoved(float lastDistanceMoved);
}
