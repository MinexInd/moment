package net.minex.moment.client.mixin;

import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Exposes ChatScreen's text input field so live chat drafting can be captured and replayed. */
@Mixin(ChatScreen.class)
public interface ChatScreenAccessor {
	@Accessor("chatField")
	TextFieldWidget moment$getChatField();
}
