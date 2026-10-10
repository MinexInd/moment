package net.minex.moment.client.mixin;

import net.minecraft.entity.LimbAnimator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Exposes LimbAnimator speed and progress fields for exact replay playback synchronization. */
@Mixin(LimbAnimator.class)
public interface LimbAnimatorAccessor {
	@Accessor("lastSpeed")
	float moment$getLastSpeed();

	@Accessor("lastSpeed")
	void moment$setLastSpeed(float speed);

	@Accessor("speed")
	void moment$setSpeed(float speed);

	@Accessor("animationProgress")
	void moment$setAnimationProgress(float progress);
}
