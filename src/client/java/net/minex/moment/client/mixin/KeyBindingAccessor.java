package net.minex.moment.client.mixin;

import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Exposes KeyBinding#boundKey so freecam reads custom key layouts like ESDF even inside Screens. */
@Mixin(KeyBinding.class)
public interface KeyBindingAccessor {
	@Accessor("boundKey")
	InputUtil.Key moment$getBoundKey();
}
