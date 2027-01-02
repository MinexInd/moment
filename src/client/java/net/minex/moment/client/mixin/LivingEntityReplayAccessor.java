package net.minex.moment.client.mixin;

import net.minecraft.world.entity.ElytraAnimationState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Allows replay playback to synchronize item-use, swing, leaning, and elytra wing state cleanly. */
@Mixin(LivingEntity.class)
public interface LivingEntityReplayAccessor {
	@Accessor("useItemRemaining")
	void moment$setItemUseTimeLeft(int ticks);

	//? if <26.3 {
	@Accessor("oAttackAnim")
	void moment$setLastHandSwingProgress(float swing);
	//? }

	@Accessor("swimAmount")
	void moment$setLeaningPitch(float pitch);

	@Accessor("swimAmountO")
	void moment$setLastLeaningPitch(float pitch);

	@Accessor("fallFlyTicks")
	void moment$setGlidingTicks(int ticks);

	@Accessor("elytraAnimationState")
	ElytraAnimationState moment$getElytraFlightController();

	@Accessor("attackStrengthTicker")
	int moment$getTicksSinceLastAttack();

	@Accessor("attackStrengthTicker")
	void moment$setTicksSinceLastAttack(int ticks);

	//? if >=1.21.11 {
	@Accessor("itemSwapTicker")
	int moment$getTicksSinceHandEquipping();

	@Accessor("itemSwapTicker")
	void moment$setTicksSinceHandEquipping(int ticks);
	//? }
}
