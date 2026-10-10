package net.minex.moment.client.mixin;

import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.ElytraFlightController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Allows replay playback to synchronize item-use, swing, leaning, and elytra wing state cleanly. */
@Mixin(LivingEntity.class)
public interface LivingEntityReplayAccessor {
	@Accessor("itemUseTimeLeft")
	void moment$setItemUseTimeLeft(int ticks);

	@Accessor("lastHandSwingProgress")
	void moment$setLastHandSwingProgress(float swing);

	@Accessor("leaningPitch")
	void moment$setLeaningPitch(float pitch);

	@Accessor("lastLeaningPitch")
	void moment$setLastLeaningPitch(float pitch);

	@Accessor("glidingTicks")
	void moment$setGlidingTicks(int ticks);

	@Accessor("elytraFlightController")
	ElytraFlightController moment$getElytraFlightController();

	@Accessor("ticksSinceLastAttack")
	int moment$getTicksSinceLastAttack();

	@Accessor("ticksSinceLastAttack")
	void moment$setTicksSinceLastAttack(int ticks);

	@Accessor("ticksSinceHandEquipping")
	int moment$getTicksSinceHandEquipping();

	@Accessor("ticksSinceHandEquipping")
	void moment$setTicksSinceHandEquipping(int ticks);
}
