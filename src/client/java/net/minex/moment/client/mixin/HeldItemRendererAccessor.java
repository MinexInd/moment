package net.minex.moment.client.mixin;

//? if >=26.3 {
/*import net.minecraft.client.player.FirstPersonHandsAndItems;*/
//? } else {
import net.minecraft.client.renderer.ItemInHandRenderer;
//? }
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Exposes held-item stacks and equip progress fields for exact attack-cooldown capture and replay. */
//? if >=26.3 {
/*@Mixin(FirstPersonHandsAndItems.class)*/
//? } else {
@Mixin(ItemInHandRenderer.class)
//? }
public interface HeldItemRendererAccessor {
	@Accessor("mainHandHeight")
	float moment$getEquipProgressMainHand();

	@Accessor("mainHandHeight")
	void moment$setEquipProgressMainHand(float value);

	@Accessor("oMainHandHeight")
	float moment$getLastEquipProgressMainHand();

	@Accessor("oMainHandHeight")
	void moment$setLastEquipProgressMainHand(float value);

	@Accessor("offHandHeight")
	float moment$getEquipProgressOffHand();

	@Accessor("offHandHeight")
	void moment$setEquipProgressOffHand(float value);

	@Accessor("oOffHandHeight")
	float moment$getLastEquipProgressOffHand();

	@Accessor("oOffHandHeight")
	void moment$setLastEquipProgressOffHand(float value);

	@Accessor("mainHandItem")
	ItemStack moment$getMainHand();

	@Accessor("mainHandItem")
	void moment$setMainHand(ItemStack stack);

	@Accessor("offHandItem")
	ItemStack moment$getOffHand();

	@Accessor("offHandItem")
	void moment$setOffHand(ItemStack stack);
}
