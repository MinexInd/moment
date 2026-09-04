package net.minex.moment;

import net.fabricmc.api.ModInitializer;

import net.minecraft.util.Identifier;
import net.minex.moment.capture.ClientboundCapture;

public class Moment implements ModInitializer {
	public static final String MOD_ID = "moment";

	@Override
	public void onInitialize() {
		ClientboundCapture.recoverOrphanedRecordingsOnce();
	}

	public static Identifier id(String path) {
		return Identifier.of(MOD_ID, path);
	}
}
