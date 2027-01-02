package net.minex.moment.client.mixin;

import net.minecraft.world.entity.WalkAnimationState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Exposes LimbAnimator speed and progress fields for exact replay playback synchronization. */
@Mixin(WalkAnimationState.class)
public interface LimbAnimatorAccessor {
	@Accessor("speedOld")
	float moment$getLastSpeed();

	@Accessor("speedOld")
	void moment$setLastSpeed(float speed);

	@Accessor("speed")
	void moment$setSpeed(float speed);

	@Accessor("position")
	void moment$setAnimationProgress(float progress);
}
