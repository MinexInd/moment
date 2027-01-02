package net.minex.moment.client.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Exposes KeyBinding#boundKey so freecam reads custom key layouts like ESDF even inside Screens. */
@Mixin(KeyMapping.class)
public interface KeyBindingAccessor {
	@Accessor("key")
	InputConstants.Key moment$getBoundKey();
}
