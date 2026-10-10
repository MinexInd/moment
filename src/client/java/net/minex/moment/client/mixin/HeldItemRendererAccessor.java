package net.minex.moment.client.mixin;

import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Exposes HeldItemRenderer item stacks and equip progress fields for exact attack-cooldown capture and replay. */
@Mixin(HeldItemRenderer.class)
public interface HeldItemRendererAccessor {
	@Accessor("equipProgressMainHand")
	float moment$getEquipProgressMainHand();

	@Accessor("equipProgressMainHand")
	void moment$setEquipProgressMainHand(float value);

	@Accessor("lastEquipProgressMainHand")
	float moment$getLastEquipProgressMainHand();

	@Accessor("lastEquipProgressMainHand")
	void moment$setLastEquipProgressMainHand(float value);

	@Accessor("equipProgressOffHand")
	float moment$getEquipProgressOffHand();

	@Accessor("equipProgressOffHand")
	void moment$setEquipProgressOffHand(float value);

	@Accessor("lastEquipProgressOffHand")
	float moment$getLastEquipProgressOffHand();

	@Accessor("lastEquipProgressOffHand")
	void moment$setLastEquipProgressOffHand(float value);

	@Accessor("mainHand")
	ItemStack moment$getMainHand();

	@Accessor("mainHand")
	void moment$setMainHand(ItemStack stack);

	@Accessor("offHand")
	ItemStack moment$getOffHand();

	@Accessor("offHand")
	void moment$setOffHand(ItemStack stack);
}
